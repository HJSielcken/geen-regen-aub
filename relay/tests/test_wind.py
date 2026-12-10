import json
from datetime import UTC, datetime, timedelta

import httpx
import pytest
from fastapi.testclient import TestClient

from geenregen_relay.app import SECRET_HEADER, create_app
from geenregen_relay.config import Settings
from geenregen_relay.forecast import ForecastService
from geenregen_relay.wind import OpenMeteoWind, WindError, WindService, body, grid_points, to_uv

from .test_forecast import FakeOpenMeteo

NOW = datetime(2026, 12, 10, 17, 40, tzinfo=UTC)
HOUR0 = datetime(2026, 12, 10, 17, tzinfo=UTC)


class FakeOpenMeteoWind:
    """Answers the multi-location request: wind from the south-west, 10 m/s everywhere."""

    def __init__(self, status: int = 200):
        self.status = status
        self.requests: list[httpx.Request] = []

    def handler(self, request: httpx.Request) -> httpx.Response:
        self.requests.append(request)
        if self.status != 200:
            return httpx.Response(self.status, text="nope")
        form = dict(httpx.QueryParams(request.content.decode()))
        lats = form["latitude"].split(",")
        hours = int(form["forecast_hours"])
        times = [int((HOUR0 + timedelta(hours=h)).timestamp()) for h in range(hours)]
        location = {
            "hourly": {
                "time": times,
                "wind_speed_10m": [10.0] * hours,
                "wind_direction_10m": [225] * hours,
                "wind_gusts_10m": [16.0] * hours,
            }
        }
        return httpx.Response(200, json=[location] * len(lats))

    def source(self) -> OpenMeteoWind:
        transport = httpx.MockTransport(self.handler)
        return OpenMeteoWind("https://om.test/v1/forecast", client=httpx.Client(transport=transport))


def test_grid_runs_north_to_south_west_to_east():
    nx, ny, points = grid_points()
    assert (nx, ny) == (31, 19)
    assert len(points) <= 1000  # Open-Meteo's limit for one request
    assert points[0] == (57.0, -2.0)
    assert points[1] == (57.0, -1.5)
    assert points[nx] == (56.5, -2.0)
    assert points[-1] == (48.0, 13.0)


def test_direction_is_where_the_wind_comes_from():
    u, v = to_uv(10, 270)  # westerly: blows towards the east
    assert u == pytest.approx(10) and v == pytest.approx(0, abs=1e-9)
    u, v = to_uv(10, 0)  # northerly: blows towards the south
    assert u == pytest.approx(0, abs=1e-9) and v == pytest.approx(-10)


def test_fetch_converts_and_is_shared():
    fake = FakeOpenMeteoWind()
    service = WindService(fake.source(), clock=lambda: NOW)
    grid = service.grid()
    assert grid.times[0] == HOUR0
    assert grid.u[0][0] == pytest.approx(7.1) and grid.v[0][0] == pytest.approx(7.1)
    service.grid()
    assert len(fake.requests) == 1


def test_refetches_when_old_and_backs_off_after_failure():
    fake = FakeOpenMeteoWind()
    now = [NOW]
    service = WindService(fake.source(), clock=lambda: now[0])
    service.grid()
    now[0] = NOW + timedelta(hours=3)
    fake.status = 500
    assert service.grid().fetched_at == NOW  # stale but served
    assert service.last_error and "HTTP 500" in service.last_error
    service.grid()
    assert len(fake.requests) == 2  # no new request while backing off


def test_no_data_raises():
    service = WindService(FakeOpenMeteoWind(status=500).source(), clock=lambda: NOW)
    with pytest.raises(WindError):
        service.grid()


def test_body_starts_at_the_current_hour():
    service = WindService(FakeOpenMeteoWind().source(), clock=lambda: NOW)
    grid = service.grid()
    answer = body(grid, NOW + timedelta(hours=2, minutes=5))
    assert answer["frames"][0]["time"] == "2026-12-10T19:00:00Z"
    assert len(answer["frames"][0]["u"]) == answer["nx"] * answer["ny"]
    assert answer["frames"][0]["gust"][0] == 16.0
    assert answer["bounds"] == {"north": 57.0, "south": 48.0, "east": 13.0, "west": -2.0}
    assert "Open-Meteo" in answer["attribution"]
    json.dumps(answer)


def app_client(wind: WindService) -> TestClient:
    settings = Settings(knmi_api_key="k", shared_secret="s3cret")
    service = ForecastService(settings, open_meteo=FakeOpenMeteo())
    return TestClient(create_app(settings, service=service, background=False, wind=wind))


def test_endpoint_needs_the_secret_and_answers():
    client = app_client(WindService(FakeOpenMeteoWind().source(), clock=lambda: NOW))
    assert client.get("/v1/wind").status_code == 401
    response = client.get("/v1/wind", headers={SECRET_HEADER: "s3cret"})
    assert response.status_code == 200
    assert response.headers["Cache-Control"] == "max-age=600"
    assert response.json()["nx"] == 31


def test_endpoint_503_without_data():
    client = app_client(WindService(FakeOpenMeteoWind(status=502).source(), clock=lambda: NOW))
    assert client.get("/v1/wind", headers={SECRET_HEADER: "s3cret"}).status_code == 503
