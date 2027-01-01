"""Settings, read from environment variables (see .env.example)."""

from __future__ import annotations

import os
from dataclasses import dataclass


@dataclass(frozen=True)
class Settings:
    knmi_api_key: str
    shared_secret: str
    knmi_dataset: str = "radar_forecast"
    knmi_dataset_version: str = "2.0"
    knmi_base_url: str = "https://api.dataplatform.knmi.nl/open-data/v1"
    open_meteo_url: str = "https://api.open-meteo.com/v1/forecast"
    # How often the relay asks KNMI whether a new radar file exists.
    poll_seconds: int = 60
    # The web app's password; empty turns the web app off. See web.py.
    web_password: str = ""
    # The built web page (web/dist); the Docker image puts it here.
    web_dir: str = "/app/web"
    # The reverse proxies whose X-Real-IP and X-Forwarded-For are believed: Docker's gateway and the home network.
    # Never "*": then visitors can make up their address and get around the limits that count per address.
    trusted_proxies: str = "172.16.0.0/12,192.168.0.0/16"

    @classmethod
    def from_env(cls, env: dict[str, str] | None = None) -> Settings:
        env = dict(os.environ) if env is None else env
        return cls(
            knmi_api_key=env.get("KNMI_API_KEY", "").strip(),
            shared_secret=env.get("RELAY_SHARED_SECRET", "").strip(),
            knmi_dataset=env.get("KNMI_DATASET", cls.knmi_dataset),
            knmi_dataset_version=env.get("KNMI_DATASET_VERSION", cls.knmi_dataset_version),
            knmi_base_url=env.get("KNMI_BASE_URL", cls.knmi_base_url).rstrip("/"),
            open_meteo_url=env.get("OPEN_METEO_URL", cls.open_meteo_url),
            poll_seconds=max(15, int(env.get("KNMI_POLL_SECONDS", cls.poll_seconds))),
            web_password=env.get("WEB_PASSWORD", "").strip(),
            web_dir=env.get("WEB_DIR", cls.web_dir),
            trusted_proxies=env.get("TRUSTED_PROXIES", "").strip() or cls.trusted_proxies,
        )
