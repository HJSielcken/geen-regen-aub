import json
from datetime import timedelta
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from uvicorn.middleware.proxy_headers import ProxyHeadersMiddleware

from geenregen_relay.app import create_app
from geenregen_relay.config import Settings
from geenregen_relay.forecast import ForecastService
from geenregen_relay.web import COOKIE, MAX_FAILURES

from .knmi_fixture import ISSUED
from .test_forecast import FakeOpenMeteo


def client(password: str = "regenjas", web_dir: str = "") -> TestClient:
    settings = Settings(knmi_api_key="knmi", shared_secret="s3cret", web_password=password, web_dir=web_dir)
    service = ForecastService(settings, open_meteo=FakeOpenMeteo(), clock=lambda: ISSUED + timedelta(minutes=2))
    return TestClient(create_app(settings, service=service, background=False))


RAIN = ("/v1/rain", {"lat": 52.09, "lon": 5.12})


def test_signing_in_opens_the_api_for_the_browser():
    c = client()
    assert c.get(RAIN[0], params=RAIN[1]).status_code == 401
    assert c.get("/web/session").json() == {"signed_in": False}

    response = c.post("/web/login", json={"password": "regenjas"})
    assert response.status_code == 200
    assert "httponly" in response.headers["set-cookie"].lower()
    assert c.get("/web/session").json() == {"signed_in": True}
    assert c.get(RAIN[0], params=RAIN[1]).status_code == 200

    c.post("/web/logout")
    assert c.get(RAIN[0], params=RAIN[1]).status_code == 401


def test_wrong_password_is_refused_and_guessing_is_limited():
    c = client()
    for _ in range(MAX_FAILURES):
        assert c.post("/web/login", json={"password": "nope"}).status_code == 401
    assert c.post("/web/login", json={"password": "regenjas"}).status_code == 429


RELAY = Path(__file__).parent.parent
# The published image (with the web page) comes from the one in the repository root.
DOCKERFILES = {"root": RELAY.parent / "Dockerfile", "relay": RELAY / "Dockerfile"}


def behind_the_proxy(dockerfile: Path) -> TestClient:
    """The app as the image starts it: with the trusted proxies of the Dockerfile, reached through a Docker gateway."""
    lines = dockerfile.read_text().splitlines()
    command = json.loads(next(line for line in lines if line.startswith("CMD ")).removeprefix("CMD "))
    trusted = command[command.index("--forwarded-allow-ips") + 1]
    return TestClient(ProxyHeadersMiddleware(client().app, trusted_hosts=trusted), client=("172.20.0.1", 50000))


@pytest.mark.parametrize("dockerfile", DOCKERFILES.values(), ids=DOCKERFILES.keys())
def test_a_made_up_address_does_not_give_more_guesses(dockerfile):
    c = behind_the_proxy(dockerfile)

    def sign_in(password: str, visitor: str, made_up: str):
        # The proxies in front add the address they saw after what the visitor sent.
        headers = {"X-Forwarded-For": f"{made_up}, {visitor}, {visitor}", "X-Forwarded-Proto": "https"}
        return c.post("/web/login", json={"password": password}, headers=headers)

    for n in range(MAX_FAILURES):
        assert sign_in("nope", "198.51.100.7", f"203.0.113.{n}").status_code == 401
    assert sign_in("regenjas", "198.51.100.7", "203.0.113.99").status_code == 429

    # Someone else can still sign in, and the proxy is trusted about https too.
    response = sign_in("regenjas", "198.51.100.8", "203.0.113.99")
    assert response.status_code == 200
    assert "secure" in response.headers["set-cookie"].lower()


def test_a_forged_or_old_cookie_is_refused():
    c = client()
    c.cookies.set(COOKIE, "99999999999.deadbeef")
    assert c.get(RAIN[0], params=RAIN[1]).status_code == 401
    # A cookie signed before the password changed no longer works.
    c = client()
    c.post("/web/login", json={"password": "regenjas"})
    cookie = c.cookies.get(COOKIE)
    assert cookie
    other = client(password="paraplu")
    other.cookies.set(COOKIE, cookie)
    assert other.get(RAIN[0], params=RAIN[1]).status_code == 401


def test_web_app_is_off_without_a_password(tmp_path):
    (tmp_path / "index.html").write_text("<!doctype html><title>Geen regen aub</title>")
    c = client(password="", web_dir=str(tmp_path))
    assert c.get("/web/session").status_code == 404
    assert c.post("/web/login", json={"password": ""}).status_code == 404
    assert c.get("/").status_code == 404


def test_serves_the_page_with_the_api_still_first(tmp_path):
    (tmp_path / "index.html").write_text("<!doctype html><title>Geen regen aub</title>")
    c = client(web_dir=str(tmp_path))
    assert "Geen regen aub" in c.get("/").text
    assert c.get("/healthz").json()["status"] == "ok"
    assert c.get(RAIN[0], params=RAIN[1]).status_code == 401
