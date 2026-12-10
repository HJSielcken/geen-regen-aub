"""What falls: rain, sleet, snow or hail, per radar grid cell and per time step.

Two more KNMI open datasets, fetched with the same API key as the radar:

- `10-minute-in-situ-meteorological-observations` (NetCDF): temperature and humidity at about 50
  KNMI stations. From them the wet-bulb temperature is worked out per station and spread over the
  radar grid (inverse distance weighting). Wet-bulb temperature is the usual rain/snow divider:
  falling snow cools the air around it to the wet-bulb temperature, so it survives down to about
  1 °C wet-bulb.
- `radar_hail_warning_5min` (KNMI HDF5, the same 1 km grid as the rain): the probability of hail
  in percent, from echo tops above the freezing level, measured every 5 minutes. It is a
  measurement, not a forecast; forecast steps get hail where heavy rain is forecast close to a
  cell that has hail now, with the allowed distance growing with lead time (a hail storm moves).

Both are optional: without them every wet cell counts as rain, as before.
"""

from __future__ import annotations

import io
import re
from dataclasses import dataclass
from datetime import UTC, datetime, timedelta

import h5py
import numpy as np
from pyproj import Proj

from .radar import Grid, RadarFormatError, _number, _read_grid, _text, km_per_unit, parse_knmi_time

RAIN, SLEET, SNOW, HAIL = 0, 1, 2, 3
NAMES = ("rain", "sleet", "snow", "hail")

# Wet-bulb temperature (°C) below which precipitation counts as snow, and below which as sleet.
SNOW_BELOW = 1.0
SLEET_BELOW = 2.0
# Hail probability (%) from which a cell counts as hail.
HAIL_FROM = 50.0
# Forecast steps: hail where at least this much is forecast (mm/h) near a cell with hail now ...
HAIL_MIN_MM = 5.0
# ... within this many km at +0, growing by HAIL_KM_PER_MINUTE per minute of lead time, at most HAIL_MAX_KM.
HAIL_NEAR_KM = 3
HAIL_KM_PER_MINUTE = 0.5
HAIL_MAX_KM = 40
# Station observations older than this are not used for snow and sleet.
STATIONS_MAX_AGE = timedelta(hours=1)

_EPOCH_1950 = datetime(1950, 1, 1, tzinfo=UTC)


def wet_bulb(temp_c, rh_percent):
    """Wet-bulb temperature (°C) from air temperature and relative humidity (Stull 2011)."""
    t = np.asarray(temp_c, dtype=np.float64)
    rh = np.clip(np.asarray(rh_percent, dtype=np.float64), 5.0, 99.0)
    return (
        t * np.arctan(0.151977 * np.sqrt(rh + 8.313659))
        + np.arctan(t + rh)
        - np.arctan(rh - 1.676331)
        + 0.00391838 * rh**1.5 * np.arctan(0.023101 * rh)
        - 4.686035
    )


# --- Station observations -----------------------------------------------------------------------


@dataclass(frozen=True)
class Stations:
    time: datetime
    lat: np.ndarray
    lon: np.ndarray
    wet_bulb: np.ndarray  # °C per station


def decode_stations(filename: str, content: bytes) -> Stations:
    """Decode one KNMI 10-minute observations NetCDF file; keeps stations with temperature and humidity."""
    try:
        with h5py.File(io.BytesIO(content), "r") as nc:
            lat = np.asarray(nc["lat"][()], dtype=np.float64).ravel()
            lon = np.asarray(nc["lon"][()], dtype=np.float64).ravel()
            ta = np.asarray(nc["ta"][()], dtype=np.float64).reshape(len(lat), -1)[:, -1]
            rh = np.asarray(nc["rh"][()], dtype=np.float64).reshape(len(lat), -1)[:, -1]
            seconds = float(np.asarray(nc["time"][()]).ravel()[-1])
    except (OSError, KeyError, ValueError) as error:
        raise RadarFormatError(f"{filename}: not a KNMI observations file ({error})") from error
    # The file also holds the Caribbean Netherlands (Bonaire, Saba, ...); keep the North Sea area.
    near = (lat > 47.0) & (lat < 58.0) & (lon > -3.0) & (lon < 14.0)
    ok = near & np.isfinite(lat) & np.isfinite(lon) & np.isfinite(ta) & np.isfinite(rh)
    if not ok.any():
        raise RadarFormatError(f"{filename}: no station has temperature and humidity")
    return Stations(
        time=_EPOCH_1950 + timedelta(seconds=seconds),
        lat=lat[ok],
        lon=lon[ok],
        wet_bulb=wet_bulb(ta[ok], rh[ok]),
    )


def _grid_lonlat(grid: Grid) -> tuple[np.ndarray, np.ndarray]:
    """Lon/lat of every cell centre of the grid, each (rows, columns)."""
    axis = km_per_unit(grid.proj4)
    cols, rows = np.meshgrid(np.arange(grid.columns) + 0.5, np.arange(grid.rows) + 0.5)
    x = (cols + grid.column_offset) * grid.pixel_size_x / axis
    y = (rows + grid.row_offset) * grid.pixel_size_y / axis
    lon, lat = Proj(grid.proj4)(x, y, inverse=True)
    return np.asarray(lon), np.asarray(lat)


def wet_bulb_field(grid: Grid, stations: Stations) -> np.ndarray:
    """Wet-bulb temperature per grid cell (float32), inverse distance weighted from the stations."""
    lon, lat = _grid_lonlat(grid)
    coslat = np.cos(np.radians(52.0))
    total = np.zeros(lon.shape, dtype=np.float64)
    weights = np.zeros(lon.shape, dtype=np.float64)
    for s_lat, s_lon, value in zip(stations.lat, stations.lon, stations.wet_bulb, strict=True):
        # Squared distance in km, flat-earth is plenty at this scale; +1 km² avoids dividing by 0.
        d2 = ((lat - s_lat) * 111.2) ** 2 + ((lon - s_lon) * 111.2 * coslat) ** 2 + 1.0
        w = 1.0 / d2
        total += w * value
        weights += w
    return (total / weights).astype(np.float32)


# --- Hail ---------------------------------------------------------------------------------------


@dataclass(frozen=True)
class HailMap:
    time: datetime
    grid: Grid
    probability: np.ndarray  # float32 percent per cell, 0 where unknown


def _filename_time(filename: str) -> datetime | None:
    match = re.search(r"(\d{12})", filename)
    if not match:
        return None
    return datetime.strptime(match.group(1), "%Y%m%d%H%M").replace(tzinfo=UTC)


def decode_hail(filename: str, content: bytes) -> HailMap:
    """Decode one radar_hail_warning_5min file: `image1` holds the hail probability in percent."""
    try:
        with h5py.File(io.BytesIO(content), "r") as h5:
            grid = _read_grid(h5)
            image = h5["image1"]
            raw = np.asarray(image["image_data"][()])
            cal = image["calibration"].attrs if "calibration" in image else {}
            formula = re.search(
                r"GEO\s*=\s*([-+0-9.eE]+)\s*\*\s*PV\s*\+\s*([-+0-9.eE]+)",
                _text(cal.get("calibration_formulas", "GEO = 1.0 * PV + 0.0")),
            )
            if not formula:
                raise RadarFormatError(f"{filename}: cannot read the calibration formula")
            out_of_image = int(_number(cal["calibration_out_of_image"])) if "calibration_out_of_image" in cal else None
            when = None
            for attrs in (image.attrs, h5["overview"].attrs if "overview" in h5 else {}):
                for key in ("image_datetime_valid", "product_datetime_end"):
                    if key in attrs:
                        when = parse_knmi_time(attrs[key])
                        break
                if when:
                    break
    except (OSError, KeyError) as error:
        raise RadarFormatError(f"{filename}: not a KNMI hail file ({error})") from error
    when = when or _filename_time(filename)
    if when is None:
        raise RadarFormatError(f"{filename}: no time in the file or its name")
    percent = float(formula.group(1)) * raw.astype(np.float32) + float(formula.group(2))
    # 0 is flagged "missing" but in practice means no echo, so no hail; 255 is outside the radar range.
    if out_of_image is not None:
        percent[raw == out_of_image] = 0.0
    percent = np.clip(percent, 0.0, 100.0).astype(np.float32)
    return HailMap(time=when, grid=grid, probability=percent)


def on_grid(hail: HailMap, grid: Grid) -> np.ndarray:
    """The hail probability on `grid` (they are the same 1 km grid today; resampled if not)."""
    if hail.grid == grid:
        return hail.probability
    lon, lat = _grid_lonlat(grid)
    src = hail.grid
    x, y = Proj(src.proj4)(lon, lat)
    axis = km_per_unit(src.proj4)
    col = np.floor(x * axis / src.pixel_size_x - src.column_offset).astype(np.int64)
    row = np.floor(y * axis / src.pixel_size_y - src.row_offset).astype(np.int64)
    inside = (row >= 0) & (row < src.rows) & (col >= 0) & (col < src.columns)
    out = np.zeros((grid.rows, grid.columns), dtype=np.float32)
    out[inside] = hail.probability[row[inside], col[inside]]
    return out


def hail_distance(probability: np.ndarray, max_cells: int = HAIL_MAX_KM) -> np.ndarray:
    """Distance in cells (chessboard) to the nearest cell with hail; max_cells + 1 when farther."""
    mask = probability >= HAIL_FROM
    dist = np.full(mask.shape, max_cells + 1, dtype=np.uint8)
    dist[mask] = 0
    if not mask.any():
        return dist
    grown = mask.copy()
    for d in range(1, max_cells + 1):
        g = grown.copy()
        g[1:, :] |= grown[:-1, :]
        g[:-1, :] |= grown[1:, :]
        g2 = g.copy()
        g2[:, 1:] |= g[:, :-1]
        g2[:, :-1] |= g[:, 1:]
        dist[g2 & ~grown] = d
        grown = g2
    return dist


def hail_reach(lead_minutes: float) -> float:
    """How far (km, which is cells) from hail now a forecast step may still get hail."""
    return min(HAIL_MAX_KM, HAIL_NEAR_KM + HAIL_KM_PER_MINUTE * max(0.0, lead_minutes))


# --- Putting it together ------------------------------------------------------------------------


@dataclass(frozen=True)
class PrecipFields:
    """Everything needed to tell what falls, on one radar grid. Either part may be missing."""

    wet_bulb: np.ndarray | None  # °C per cell
    hail_now: np.ndarray | None  # hail probability (%) per cell at hail_now_time
    hail_now_time: datetime | None
    hail_dist: np.ndarray | None  # cells to the nearest cell with hail at hail_now_time

    def _reach(self, time: datetime) -> float | None:
        """Allowed distance to hail now, in cells; None before the measurement (no hail known)."""
        if self.hail_now_time is None or time < self.hail_now_time:
            return None
        return hail_reach((time - self.hail_now_time).total_seconds() / 60)

    def hail_mask(self, time: datetime, mm: np.ndarray) -> np.ndarray:
        """True where hail falls at `time`; `mm` is the rain rate per grid cell at that time."""
        reach = self._reach(time)
        if reach is None or self.hail_dist is None:
            return np.zeros(mm.shape, dtype=bool)
        if time == self.hail_now_time:
            return (self.hail_now >= HAIL_FROM) & (mm >= 0.1)
        return (self.hail_dist <= reach) & (mm >= HAIL_MIN_MM)

    def hail_point(self, time: datetime, mm: float, row: int, col: int) -> bool:
        """hail_mask for one cell."""
        reach = self._reach(time)
        if reach is None or self.hail_dist is None:
            return False
        if time == self.hail_now_time:
            return bool(self.hail_now[row, col] >= HAIL_FROM and mm >= 0.1)
        return bool(self.hail_dist[row, col] <= reach and mm >= HAIL_MIN_MM)


def classify(wet_bulb, hail):
    """Precipitation type per cell from wet-bulb temperature (None = unknown, so rain) and a hail mask."""
    shape = np.shape(hail)
    out = np.full(shape, RAIN, dtype=np.uint8)
    if wet_bulb is not None:
        out[wet_bulb < SLEET_BELOW] = SLEET
        out[wet_bulb < SNOW_BELOW] = SNOW
    out[np.asarray(hail, dtype=bool)] = HAIL
    return out
