"""Limits that keep one visitor from using up the server or the weather sources' quotas.

The relay's key is in every copy of the app, so it doesn't keep strangers out. These limits apply to everyone.
"""

from __future__ import annotations

import ipaddress
import threading
import time
from collections import OrderedDict, deque
from collections.abc import Callable

from starlette.responses import JSONResponse
from starlette.types import ASGIApp, Message, Receive, Scope, Send
from uvicorn.middleware.proxy_headers import ProxyHeadersMiddleware

# Opening the radar map takes about 40 requests at once; this leaves room for several phones on one address.
REQUESTS_PER_MINUTE = 300
# The only request with a body is the sign-in.
MAX_BODY_BYTES = 16 * 1024
# Addresses remembered per limit; the one seen longest ago is forgotten first.
MAX_CLIENTS = 10_000


def client_key(host: str | None) -> str:
    """What the limits count per: the IPv4 address, or the /64 network of an IPv6 address (one home or phone)."""
    try:
        address = ipaddress.ip_address(host or "")
    except ValueError:
        return "?"
    if address.version == 6:
        if address.ipv4_mapped:
            return str(address.ipv4_mapped)
        return str(ipaddress.ip_network((int(address) >> 64 << 64, 64)))
    return str(address)


class SlidingWindow:
    """At most `limit` events per key in any `seconds`. Safe to use from several threads."""

    def __init__(self, limit: int, seconds: float, clock: Callable[[], float] = time.monotonic):
        self._limit = limit
        self._seconds = seconds
        self._clock = clock
        self._events: OrderedDict[str, deque[float]] = OrderedDict()
        self._lock = threading.Lock()

    def take(self, key: str) -> bool:
        """Counts one event, unless the key is at its limit: then False."""
        now = self._clock()
        with self._lock:
            events = self._events.setdefault(key, deque())
            self._events.move_to_end(key)
            while len(self._events) > MAX_CLIENTS:
                self._events.popitem(last=False)
            while events and events[0] <= now - self._seconds:
                events.popleft()
            if len(events) >= self._limit:
                return False
            events.append(now)
            return True

    def clear(self, key: str) -> None:
        with self._lock:
            self._events.pop(key, None)


class VisitorAddress:
    """Puts the visitor's address in scope["client"] instead of the reverse proxy's.

    Nginx Proxy Manager sends it in X-Real-IP. Without that header X-Forwarded-For is used, read from the right, where
    proxies add the address they saw. Both count only when the connection comes from one of the `trusted` proxies:
    anyone else can make them up.
    """

    def __init__(self, app: ASGIApp, trusted: str):
        self._forwarded = ProxyHeadersMiddleware(app, trusted_hosts=trusted)

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] == "http" and scope.get("client") and scope["client"][0] in self._forwarded.trusted_hosts:
            real = [value for name, value in scope["headers"] if name == b"x-real-ip"]
            address = real[0].decode("latin1").strip() if len(real) == 1 else ""
            if client_key(address) != "?":
                # ProxyHeadersMiddleware then works out both the address and https from the headers as usual.
                others = [(name, value) for name, value in scope["headers"] if name != b"x-forwarded-for"]
                scope["headers"] = [*others, (b"x-forwarded-for", address.encode())]
        await self._forwarded(scope, receive, send)


class RequestLimits:
    """Answers 429 to a visitor with too many requests and 413 to a request that is too large."""

    def __init__(self, app: ASGIApp, per_minute: int = REQUESTS_PER_MINUTE, max_body: int = MAX_BODY_BYTES):
        self._app = app
        self._requests = SlidingWindow(per_minute, 60)
        self._max_body = max_body

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        # Docker's health check and uptime monitors must always get through.
        if scope["type"] != "http" or scope["path"] == "/healthz":
            await self._app(scope, receive, send)
            return
        client = scope.get("client")
        if not self._requests.take(client_key(client[0] if client else None)):
            answer = JSONResponse({"detail": "Too many requests"}, status_code=429, headers={"Retry-After": "60"})
            await answer(scope, receive, send)
            return

        # Read the body here, before the app does, and stop as soon as it is too large.
        messages: deque[Message] = deque()
        if any(name in (b"content-length", b"transfer-encoding") for name, _ in scope["headers"]):
            size, more = 0, True
            while more:
                message = await receive()
                messages.append(message)
                size += len(message.get("body", b""))
                more = message.get("more_body", False)
                if size > self._max_body:
                    answer = JSONResponse(
                        {"detail": "Request too large"}, status_code=413, headers={"Connection": "close"}
                    )
                    await answer(scope, receive, send)
                    return

        async def replay() -> Message:
            return messages.popleft() if messages else await receive()

        await self._app(scope, replay, send)
