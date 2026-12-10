"""Minimal client for the KNMI Open Data API.

Docs: https://developer.dataplatform.knmi.nl/open-data-api
Every request carries the API key in the Authorization header.
"""

from __future__ import annotations

from dataclasses import dataclass

import httpx

from .config import Settings


class KnmiError(RuntimeError):
    pass


@dataclass(frozen=True)
class KnmiFile:
    filename: str
    size: int | None
    created: str | None


class KnmiClient:
    def __init__(self, settings: Settings, client: httpx.Client | None = None):
        if not settings.knmi_api_key:
            raise KnmiError("KNMI_API_KEY is not set")
        self._settings = settings
        self._client = client or httpx.Client(timeout=20.0)

    def _dataset_url(self, dataset: str | None = None, version: str | None = None) -> str:
        """The radar dataset from the settings, or another KNMI dataset."""
        s = self._settings
        dataset = dataset or s.knmi_dataset
        version = version or (s.knmi_dataset_version if dataset == s.knmi_dataset else "1.0")
        return f"{s.knmi_base_url}/datasets/{dataset}/versions/{version}"

    def _get(self, url: str, params: dict | None = None) -> dict:
        try:
            response = self._client.get(url, params=params, headers={"Authorization": self._settings.knmi_api_key})
        except httpx.HTTPError as error:
            raise KnmiError(f"KNMI request failed: {error}") from error
        if response.status_code in (401, 403):
            raise KnmiError(f"KNMI rejected the API key (HTTP {response.status_code})")
        if response.status_code == 429:
            raise KnmiError("KNMI rate limit reached (HTTP 429)")
        if response.is_error:
            raise KnmiError(f"KNMI request failed: HTTP {response.status_code} {response.text[:200]}")
        return response.json()

    def latest_files(self, count: int = 1, dataset: str | None = None, version: str | None = None) -> list[KnmiFile]:
        """Newest files of the configured dataset (or `dataset`), newest first."""
        data = self._get(
            f"{self._dataset_url(dataset, version)}/files",
            params={"maxKeys": count, "orderBy": "created", "sorting": "desc"},
        )
        return [
            KnmiFile(filename=f["filename"], size=f.get("size"), created=f.get("created"))
            for f in data.get("files", [])
        ]

    def download_url(self, filename: str, dataset: str | None = None, version: str | None = None) -> str:
        """A short-lived URL to download one file."""
        data = self._get(f"{self._dataset_url(dataset, version)}/files/{filename}/url")
        return data["temporaryDownloadUrl"]

    def download(self, filename: str, dataset: str | None = None, version: str | None = None) -> bytes:
        """The file's content. The temporary URL is pre-signed, so it gets no Authorization header."""
        url = self.download_url(filename, dataset, version)
        try:
            response = self._client.get(url, timeout=60.0)
        except httpx.HTTPError as error:
            raise KnmiError(f"Downloading {filename} failed: {error}") from error
        if response.is_error:
            raise KnmiError(f"Downloading {filename} failed: HTTP {response.status_code}")
        return response.content
