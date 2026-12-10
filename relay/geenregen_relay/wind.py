"""Wind grid for the animated wind map (`GET /v1/wind`, see docs/api.md).

Open-Meteo's hourly 10 m wind forecast (free, no key, CC BY 4.0) is asked for a regular grid of
points over the Netherlands and its neighbours in one multi-location request. The relay turns speed
and direction into u/v components and keeps the answer for a while, so every phone shares one
request: the whole grid counts as one call per point against Open-Meteo's daily limit.
"""

from __future__ import annotations

import logging
import math
import threading
from collections.abc import Callable
from dataclasses import dataclass, field
from datetime import UTC, datetime, timedelta

import httpx

from .openmeteo import ATTRIBUTION

log = logging.getLogger("geenregen_relay")

# The grid: 0.5° steps (about 35 to 55 km) over the Low Countries and around.
NORTH, SOUTH = 57.0, 48.0
WEST, EAST = -2.0, 13.0
STEP = 0.5
HOURS = 25
# One fetch serves everyone this long; Open-Meteo's models update a few times a day.
FRESH_FOR = timedelta(hours=2)
# After a failed fetch, wait this long before asking again.
RETRY_AFTER = timedelta(minutes=5)
# Older than this, the grid is not served at all.
TOO_OLD = timedelta(hours=12)


class WindError(RuntimeError):
    pass


def grid_points() -> tuple[int, int, list[tuple[float, float]]]:
    """(columns, rows, points) with points row by row from north to south, west to east."""
    nx = round((EAST - WEST) / STEP) + 1
    ny = round((NORTH - SOUTH) / STEP) + 1
    points = [(round(NORTH - r * STEP, 2), round(WEST + c * STEP, 2)) for r in range(ny) for c in range(nx)]
    return nx, ny, points


def to_uv(speed: float, direction: float) -> tuple[float, float]:
    """Meteorological direction (where the wind comes from, degrees) to eastward/northward m/s."""
    rad = math.radians(direction)
    return -speed * math.sin(rad), -speed * math.cos(rad)


@dataclass(frozen=True)
class WindGrid:
    fetched_at: datetime
    times: list[datetime]
    nx: int
    ny: int
    # Per time: u and v, row by row from north to south, west to east.
    u: list[list[float]]
    v: list[list[float]]
    # Per time: gusts in m/s, same order; empty when Open-Meteo sent none.
    gust: list[list[float]] = field(default_factory=list)


class OpenMeteoWind:
    def __init__(self, url: str, client: httpx.Client | None = None):
        self._url = url
        self._client = client or httpx.Client(timeout=30.0)

    def fetch(self, now: datetime) -> WindGrid:
        nx, ny, points = grid_points()
        params = {
            "latitude": ",".join(f"{lat:g}" for lat, _ in points),
            "longitude": ",".join(f"{lon:g}" for _, lon in points),
            "hourly": "wind_speed_10m,wind_direction_10m,wind_gusts_10m",
            "wind_speed_unit": "ms",
            "forecast_hours": HOURS,
            "timezone": "GMT",
            "timeformat": "unixtime",
        }
        try:
            # Open-Meteo takes the long coordinate lists as a form; GET is the fallback.
            response = self._client.post(self._url, data=params)
            if response.status_code in (404, 405):
                response = self._client.get(self._url, params=params)
        except httpx.HTTPError as error:
            raise WindError(f"Open-Meteo wind request failed: {error}") from error
        if response.is_error:
            raise WindError(f"Open-Meteo wind request failed: HTTP {response.status_code}")
        try:
            body = response.json()
            if isinstance(body, dict):  # a single location comes back as an object
                body = [body]
            if len(body) != len(points):
                raise ValueError(f"{len(body)} locations for {len(points)} points")
            times = [datetime.fromtimestamp(t, UTC) for t in body[0]["hourly"]["time"]][:HOURS]
            us = [[0.0] * len(points) for _ in times]
            vs = [[0.0] * len(points) for _ in times]
            gs = [[0.0] * len(points) for _ in times]
            for p, location in enumerate(body):
                hourly = location["hourly"]
                for i, (s, d) in enumerate(zip(hourly["wind_speed_10m"], hourly["wind_direction_10m"], strict=True)):
                    if i >= len(times):
                        break
                    if s is None or d is None:
                        continue
                    u, v = to_uv(float(s), float(d))
                    us[i][p], vs[i][p] = round(u, 1), round(v, 1)
                for i, g in enumerate(hourly.get("wind_gusts_10m") or []):
                    if i < len(times) and g is not None:
                        gs[i][p] = round(float(g), 1)
        except (KeyError, TypeError, ValueError, IndexError) as error:
            raise WindError(f"Unexpected Open-Meteo wind answer: {error}") from error
        if not times:
            raise WindError("Open-Meteo returned no wind values")
        return WindGrid(fetched_at=now, times=times, nx=nx, ny=ny, u=us, v=vs, gust=gs)


class WindService:
    def __init__(self, source: OpenMeteoWind, clock: Callable[[], datetime] = lambda: datetime.now(UTC)):
        self._source = source
        self._clock = clock
        self._grid: WindGrid | None = None
        self._failed_at: datetime | None = None
        self._lock = threading.Lock()
        self.last_error: str | None = None

    def now(self) -> datetime:
        return self._clock()

    def grid(self) -> WindGrid:
        """The current grid, fetched when missing or older than FRESH_FOR. Raises WindError."""
        now = self._clock()
        with self._lock:
            grid = self._grid
            fresh = grid is not None and now - grid.fetched_at < FRESH_FOR
            backing_off = self._failed_at is not None and now - self._failed_at < RETRY_AFTER
            if not fresh and not backing_off:
                try:
                    grid = self._source.fetch(now)
                    self._grid, self._failed_at, self.last_error = grid, None, None
                except WindError as error:
                    log.warning("Wind refresh failed: %s", error)
                    self._failed_at = now
                    self.last_error = f"{now.astimezone(UTC):%Y-%m-%dT%H:%M:%SZ} {error}"
            if grid is None or now - grid.fetched_at > TOO_OLD:
                raise WindError(self.last_error or "No wind data yet")
            return grid


def body(grid: WindGrid, now: datetime) -> dict:
    """The /v1/wind answer: hours from the current one onwards."""
    hour = now.astimezone(UTC).replace(minute=0, second=0, microsecond=0)
    keep = [i for i, t in enumerate(grid.times) if t >= hour] or [len(grid.times) - 1]
    return {
        "generated_at": _iso(grid.fetched_at),
        "bounds": {"north": NORTH, "south": SOUTH, "east": EAST, "west": WEST},
        "nx": grid.nx,
        "ny": grid.ny,
        "interval_minutes": 60,
        "unit": "m/s",
        "frames": [_frame(grid, i) for i in keep],
        "attribution": ATTRIBUTION,
    }


def _frame(grid: WindGrid, i: int) -> dict:
    frame = {"time": _iso(grid.times[i]), "u": grid.u[i], "v": grid.v[i]}
    if grid.gust:
        frame["gust"] = grid.gust[i]
    return frame


def _iso(t: datetime) -> str:
    return t.astimezone(UTC).strftime("%Y-%m-%dT%H:%M:%SZ")
