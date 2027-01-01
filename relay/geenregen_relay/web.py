"""The web app (../web): its sign-in and its files.

The browser can't keep the app's shared secret, so the web page signs in with a password
(WEB_PASSWORD) instead. A correct password gets a signed cookie that the /v1 endpoints accept
in place of the X-Geenregen-Key header. Without WEB_PASSWORD the web app is off: no page, no sign-in.
"""

from __future__ import annotations

import hashlib
import hmac
import logging
import time
from pathlib import Path

from fastapi import APIRouter, FastAPI, HTTPException, Request, Response
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel

from .config import Settings
from .limits import SlidingWindow, client_key

log = logging.getLogger("geenregen_relay")

COOKIE = "geenregen_web"
COOKIE_DAYS = 90
# Wrong passwords allowed per client per window, against guessing.
MAX_FAILURES = 5
FAILURE_WINDOW_SECONDS = 300


class Login(BaseModel):
    password: str


class WebAuth:
    def __init__(self, settings: Settings, clock=time.time):
        self.password = settings.web_password
        # The key depends on the password too, so a new password signs everyone out.
        self._key = hashlib.sha256(f"web\0{settings.shared_secret}\0{settings.web_password}".encode()).digest()
        self._clock = clock
        self._attempts = SlidingWindow(MAX_FAILURES, FAILURE_WINDOW_SECONDS, clock)

    @property
    def enabled(self) -> bool:
        return bool(self.password)

    def _sign(self, expires: int) -> str:
        return hmac.new(self._key, str(expires).encode(), hashlib.sha256).hexdigest()

    def cookie_value(self) -> str:
        expires = int(self._clock()) + COOKIE_DAYS * 86400
        return f"{expires}.{self._sign(expires)}"

    def is_signed_in(self, cookie: str | None) -> bool:
        if not self.enabled or not cookie or "." not in cookie:
            return False
        expires, signature = cookie.split(".", 1)
        if not expires.isdigit() or int(expires) < self._clock():
            return False
        return hmac.compare_digest(signature, self._sign(int(expires)))

    def check_password(self, client: str, password: str) -> bool:
        # Counted before the check, so that many guesses at the same moment don't slip through.
        if not self._attempts.take(client):
            raise HTTPException(status_code=429, detail="Too many wrong passwords; try again in a few minutes")
        if hmac.compare_digest(password.encode(), self.password.encode()):
            self._attempts.clear(client)
            return True
        log.warning("Wrong web password from %s", client)
        return False


def web_router(auth: WebAuth) -> APIRouter:
    router = APIRouter(prefix="/web")

    def require_enabled() -> None:
        if not auth.enabled:
            raise HTTPException(status_code=404, detail="The web app is off (WEB_PASSWORD is not set)")

    @router.get("/session")
    def session(request: Request) -> dict:
        require_enabled()
        return {"signed_in": auth.is_signed_in(request.cookies.get(COOKIE))}

    @router.post("/login")
    def login(body: Login, request: Request, response: Response) -> dict:
        require_enabled()
        client = client_key(request.client.host if request.client else None)
        if not auth.check_password(client, body.password):
            raise HTTPException(status_code=401, detail="Wrong password")
        response.set_cookie(
            COOKIE,
            auth.cookie_value(),
            max_age=COOKIE_DAYS * 86400,
            httponly=True,
            secure=request.url.scheme == "https",
            samesite="strict",
        )
        return {"signed_in": True}

    @router.post("/logout")
    def logout(response: Response) -> dict:
        response.delete_cookie(COOKIE)
        return {"signed_in": False}

    return router


def mount_web_app(app: FastAPI, auth: WebAuth, web_dir: str) -> None:
    """Serves the built page at / when the web app is on and its files are there (the Docker image has them)."""
    if auth.enabled and web_dir and (Path(web_dir) / "index.html").is_file():
        app.mount("/", StaticFiles(directory=web_dir, html=True), name="web")
