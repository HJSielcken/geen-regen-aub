from datetime import timedelta

import pytest
from fastapi.testclient import TestClient

from geenregen_relay import forecast
from geenregen_relay.app import SECRET_HEADER
from geenregen_relay.config import Settings
from geenregen_relay.forecast import ForecastService, NoForecast
from geenregen_relay.limits import MAX_BODY_BYTES, REQUESTS_PER_MINUTE, SlidingWindow, client_key

from .knmi_fixture import ISSUED
from .test_app import client
from .test_forecast import FakeOpenMeteo


def test_client_key_groups_an_ipv6_network():
    assert client_key("198.51.100.7") == client_key("::ffff:198.51.100.7") == "198.51.100.7"
    assert client_key("2001:db8:1:2::1") == client_key("2001:db8:1:2:ffff::9") == "2001:db8:1:2::/64"
    assert client_key("2001:db8:1:3::1") != client_key("2001:db8:1:2::1")
    assert client_key(None) == client_key("nonsense") == "?"


def test_sliding_window_lets_requests_through_again_later():
    now = [0.0]
    window = SlidingWindow(2, 60, lambda: now[0])
    assert [window.take("a"), window.take("a"), window.take("a")] == [True, True, False]
    assert window.take("b")
    now[0] = 60.0
    assert window.take("a")


def test_too_many_requests_are_refused_but_health_checks_are_not():
    c = client()
    for _ in range(REQUESTS_PER_MINUTE):
        assert c.get("/v1/radar").status_code == 401
    response = c.get("/v1/radar", headers={SECRET_HEADER: "s3cret"})
    assert response.status_code == 429
    assert response.headers["Retry-After"] == "60"
    assert c.get("/healthz").status_code == 200
    assert TestClient(c.app, client=("198.51.100.8", 1)).get("/v1/radar").status_code == 401


@pytest.mark.parametrize("chunked", [False, True])
def test_a_large_body_is_refused(chunked):
    def chunks():
        for _ in range(100):
            yield b"a" * 1024

    c = client()
    assert c.post("/web/login", content=chunks() if chunked else b"a" * (MAX_BODY_BYTES + 1)).status_code == 413


def test_one_visitor_cannot_use_up_open_meteo(monkeypatch):
    monkeypatch.setattr(forecast, "OPEN_METEO_CALLS_PER_CLIENT_PER_HOUR", 2)
    monkeypatch.setattr(forecast, "OPEN_METEO_CALLS_PER_DAY", 3)
    source = FakeOpenMeteo()
    service = ForecastService(
        Settings(knmi_api_key="", shared_secret="s"), open_meteo=source, clock=lambda: ISSUED + timedelta(minutes=2)
    )
    service.forecast(52.01, 5.0, "a")
    service.forecast(52.02, 5.0, "a")
    with pytest.raises(NoForecast):
        service.forecast(52.03, 5.0, "a")
    service.forecast(52.02, 5.0, "a")  # a place asked before still comes from the cache
    service.forecast(52.04, 5.0, "b")
    with pytest.raises(NoForecast):  # the limit for everyone together
        service.forecast(52.05, 5.0, "b")
    assert source.calls == 3
