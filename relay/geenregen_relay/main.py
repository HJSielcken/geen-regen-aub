"""ASGI entry point: `uvicorn geenregen_relay.main:app`."""

import os

import sentry_sdk

from .app import create_app

# Errors go to the Sentry project theharmen/geen-regen-aub-relay when SENTRY_DSN is set in .env.
if dsn := os.environ.get("SENTRY_DSN", "").strip():
    # No IP addresses, user details or cookies (sentry-sdk 3's replacement for send_default_pii=False).
    sentry_sdk.init(
        dsn=dsn,
        environment=os.environ.get("SENTRY_ENVIRONMENT", "production"),
        data_collection={"user_info": False, "cookies": {"mode": "off"}},
    )

app = create_app()
