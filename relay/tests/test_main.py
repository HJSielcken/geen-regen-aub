import importlib
import sys

import sentry_sdk


def test_main_starts_with_sentry(monkeypatch):
    """The Sentry options in main.py are ones the installed sentry-sdk accepts."""
    monkeypatch.setenv("SENTRY_DSN", "https://key@o1.ingest.sentry.io/1")
    monkeypatch.setenv("SENTRY_AGENT_HINTS", "0")
    sys.modules.pop("geenregen_relay.main", None)
    try:
        main = importlib.import_module("geenregen_relay.main")
        assert main.app is not None
        assert sentry_sdk.get_client().is_active()
    finally:
        sentry_sdk.init()  # No DSN: turns Sentry off again for the other tests.
        sys.modules.pop("geenregen_relay.main", None)
