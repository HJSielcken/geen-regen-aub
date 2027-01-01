from datetime import timedelta

from fastapi.testclient import TestClient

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


def sign_in(c: TestClient, password: str, headers: dict[str, str]):
    return c.post("/web/login", json={"password": password}, headers=headers | {"X-Forwarded-Proto": "https"})


def test_guesses_count_per_real_visitor_behind_the_proxy():
    """Cloudflare's address in X-Forwarded-For is the same for many visitors; X-Real-IP tells them apart."""
    c = TestClient(client().app, client=("172.20.0.1", 50000))

    def from_proxy(visitor: str, made_up: str):
        return {"X-Real-IP": visitor, "X-Forwarded-For": f"{made_up}, {visitor}, 172.68.10.10"}

    for n in range(MAX_FAILURES):
        assert sign_in(c, "nope", from_proxy("198.51.100.7", f"203.0.113.{n}")).status_code == 401
    assert sign_in(c, "regenjas", from_proxy("198.51.100.7", "203.0.113.99")).status_code == 429

    # Someone else can still sign in, and the proxy is trusted about https too.
    response = sign_in(c, "regenjas", from_proxy("198.51.100.8", "203.0.113.99"))
    assert response.status_code == 200
    assert "secure" in response.headers["set-cookie"].lower()


def test_without_x_real_ip_a_made_up_forwarded_address_does_not_help():
    c = TestClient(client().app, client=("172.20.0.1", 50000))
    for n in range(MAX_FAILURES):
        assert sign_in(c, "nope", {"X-Forwarded-For": f"203.0.113.{n}, 198.51.100.7"}).status_code == 401
    assert sign_in(c, "regenjas", {"X-Forwarded-For": "203.0.113.99, 198.51.100.7"}).status_code == 429


def test_a_visitor_who_skips_the_proxy_cannot_make_up_an_address():
    c = TestClient(client().app, client=("198.51.100.7", 50000))
    for n in range(MAX_FAILURES):
        assert sign_in(c, "nope", {"X-Real-IP": f"203.0.113.{n}"}).status_code == 401
    assert sign_in(c, "regenjas", {"X-Real-IP": "203.0.113.99"}).status_code == 429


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
