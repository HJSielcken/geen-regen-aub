# Relay API contract (v1)

This is the contract between the relay (`relay/`) and the Android app (`android/`). The app codes
against this document. Changes to it are announced and land in a separate pull request; fields are
only ever **added** within v1, never renamed or removed.

Base URL: `https://geenregenaub.theharmen.org`

## Authentication

Every `/v1` request carries the shared secret:

```
X-Geenregen-Key: <RELAY_SHARED_SECRET>
```

## `GET /v1/rain?lat=<lat>&lon=<lon>`

The 2-hour precipitation nowcast for one point.

| Parameter | Type | Rules |
| --- | --- | --- |
| `lat` | decimal degrees, WGS84 | 49.3 to 55.9 |
| `lon` | decimal degrees, WGS84 | 0.0 to 10.9 |

The relay rounds the point to 0.01° (about 1 km) before doing anything with it, and echoes the
rounded point back. Apps may round before sending too, which also makes caching better.

### 200 OK

```json
{
  "point": { "lat": 52.09, "lon": 5.12 },
  "source": "knmi",
  "issued_at": "2026-11-02T21:00:00Z",
  "generated_at": "2026-11-02T21:03:12Z",
  "interval_minutes": 5,
  "unit": "mm/h",
  "series": [
    { "time": "2026-11-02T21:00:00Z", "mm_per_hour": 0.0 },
    { "time": "2026-11-02T21:05:00Z", "mm_per_hour": 0.4 },
    { "time": "2026-11-02T21:10:00Z", "mm_per_hour": 1.8 }
  ],
  "summary": {
    "raining_now": false,
    "rain_starts_at": "2026-11-02T21:05:00Z",
    "rain_ends_at": "2026-11-02T21:45:00Z",
    "max_mm_per_hour": 3.6,
    "total_mm": 1.2
  },
  "stale": false,
  "attribution": "Radardata: KNMI, CC BY 4.0"
}
```

(The `series` above is shortened; a real response always has 25 entries.)

| Field | Type | Meaning |
| --- | --- | --- |
| `point` | object | The rounded point the forecast is for. |
| `source` | `"knmi"` or `"open-meteo"` | Where the numbers came from. `open-meteo` is the fallback when KNMI is unavailable; it is coarser (model data, 15-minute steps spread over three 5-minute entries). New values may be added later; treat unknown values like `open-meteo`. |
| `issued_at` | ISO 8601 UTC string | Time of the radar image the nowcast starts from. Equals `series[0].time`. |
| `generated_at` | ISO 8601 UTC string | When the relay built this answer. |
| `interval_minutes` | integer | Always `5` in v1. |
| `unit` | string | Always `"mm/h"` in v1. |
| `series` | array | Exactly 25 entries, 5 minutes apart, from `issued_at` to `issued_at` + 120 min, oldest first. |
| `series[].time` | ISO 8601 UTC string | The moment the value applies to. |
| `series[].mm_per_hour` | number ≥ 0 | Precipitation intensity, rounded to 0.1. KNMI's 5-minute amounts are converted to an hourly rate (× 12). |
| `series[].type` | `"rain"`, `"sleet"`, `"snow"`, `"hail"`, `null`, or absent | What falls (added in v1.1). `null` when the step is dry. Absent when the relay cannot tell (no station or hail data, or `source` is `open-meteo`): treat that as rain. See "Precipitation type" below. |
| `summary.raining_now` | boolean | `series[0].mm_per_hour >= 0.1`. |
| `summary.rain_starts_at` | string or `null` | First `time` with `mm_per_hour >= 0.1` (equals `issued_at` when it rains now); `null` if no rain in the next 2 hours. |
| `summary.rain_ends_at` | string or `null` | First `time` after `rain_starts_at` with `mm_per_hour < 0.1`; `null` if there is no rain, or it does not stop within 2 hours. |
| `summary.max_mm_per_hour` | number | Highest value in `series`. |
| `summary.total_mm` | number | Expected total amount over the 2 hours, rounded to 0.1. |
| `stale` | boolean | `true` when the relay could not get a fresh forecast and serves the newest one it has, which may be older than 15 minutes. The app can show "last updated at …" from `issued_at`. |
| `attribution` | string | Show this text near the radar data (KNMI's CC BY 4.0 licence). For Open-Meteo it is `"Weather data: Open-Meteo.com, CC BY 4.0"`. |

All times are UTC with a `Z` suffix; the app converts to local time.

### Precipitation type

- **Snow and sleet** come from the wet-bulb temperature, worked out from temperature and humidity at
  the KNMI stations ([10-minute in-situ observations](https://dataplatform.knmi.nl/dataset/10-minute-in-situ-meteorological-observations-1-0),
  CC BY 4.0) and spread over the radar grid. Below 1 °C wet-bulb it is snow, below 2 °C sleet, else
  rain. The newest observation is used for all 25 steps.
- **Hail** comes from KNMI's [radar hail probability](https://dataplatform.knmi.nl/dataset/radar-hail-warning-5min-1-0)
  (CC BY 4.0, every 5 minutes): a cell has hail from 50 %. That is a measurement; forecast steps get
  hail where at least 5 mm/h is forecast within 3 km of hail now, plus 0.5 km per minute ahead (at
  most 40 km).

Suggested intensity bands for the app (not part of the response):

| Band | mm/h |
| --- | --- |
| dry | < 0.1 |
| light | 0.1 to 2.5 |
| moderate | 2.5 to 10 |
| heavy | ≥ 10 |

### Caching headers

A 200 carries `Cache-Control: max-age=<seconds>` until the next KNMI file is expected (at most 300).
Polling more often than that returns the same answer.

### Errors

Error bodies are FastAPI's shape: `{"detail": ...}`. The app should key on the status code only.

| Status | When | What the app does |
| --- | --- | --- |
| 401 | Missing or wrong `X-Geenregen-Key` | Configuration error; show a message, do not retry. |
| 422 | `lat`/`lon` missing, not a number, or outside the box above | Show "outside the Netherlands". |
| 429 | More than 300 requests in a minute from one address | Retry after at least 1 minute (`Retry-After`). |
| 503 | Relay not configured, or neither KNMI nor Open-Meteo answered and nothing is cached | Retry later (back off, at least 1 minute). |
| 5xx other | Relay bug or proxy trouble | Retry later. |

## `GET /v1/radar`

Frames for the animated radar map: the past hour as measured (the +0 frame of each earlier KNMI
file the relay saw) and then the current 2-hour forecast, oldest first.

### 200 OK

```json
{
  "issued_at": "2026-11-02T21:00:00Z",
  "bounds": { "north": 55.97357, "south": 48.89527, "east": 10.85645, "west": 0.0 },
  "width": 2100,
  "height": 2252,
  "interval_minutes": 5,
  "frames": [
    { "time": "2026-11-02T20:55:00Z", "kind": "observed", "url": "/v1/radar/202611022055-202611022055.png" },
    { "time": "2026-11-02T21:00:00Z", "kind": "observed", "url": "/v1/radar/202611022100-202611022100.png" },
    { "time": "2026-11-02T21:05:00Z", "kind": "forecast", "url": "/v1/radar/202611022100-202611022105.png" }
  ],
  "legend": [ { "min_mm_per_hour": 0.1, "color": "#8db8f596" } ],
  "type_legend": { "rain": ["#8db8f596"], "sleet": ["#fac8e1a0"], "snow": ["#e4e8fccd"], "hail": ["#ffec6edc"] },
  "attribution": "Radardata: KNMI, CC BY 4.0"
}
```

- Each frame is a transparent PNG in **Web Mercator**, to be stretched linearly between `bounds`
  (top-left = north/west, bottom-right = south/east), e.g. a MapLibre `ImageSource`.
- Frames are 3 pixels per 1 km radar cell across; the rain field is smoothed and interpolated
  before it is cut into the legend's classes, so bands have smooth edges. Draw them with linear
  resampling.
- `kind` is `observed` for measured rain (the past hour and the current +0 step), `forecast` after.
- `legend` lists the rain colour classes from light to heavy; `color` is `#rrggbbaa`.
- `type_legend` (added in v1.1) gives the colours of the same classes (same `min_mm_per_hour`, same
  order) for each precipitation type: the frames draw sleet, snow and hail in their own colours.
- `Cache-Control: max-age=60`. 503 when there is no KNMI file yet or the newest is over 2 hours old
  (the map has no Open-Meteo fallback).

## `GET /v1/radar/{id}.png`

One frame from the list above (use its `url`). A frame id names one KNMI file and one time, so the
picture never changes: `Cache-Control: max-age=86400, immutable`. 404 once it has expired (frames
older than an hour are dropped).

## `GET /v1/wind`

The wind forecast on a regular grid, for the animated wind map. The relay asks Open-Meteo's hourly
10 m wind for every grid point in one request and shares the answer for up to 2 hours.

### 200 OK

```json
{
  "generated_at": "2026-12-10T17:00:12Z",
  "bounds": { "north": 57.0, "south": 48.0, "east": 13.0, "west": -2.0 },
  "nx": 31,
  "ny": 19,
  "interval_minutes": 60,
  "unit": "m/s",
  "frames": [
    { "time": "2026-12-10T17:00:00Z", "u": [7.1, 6.9], "v": [7.1, 7.4], "gust": [16.2, 15.8] }
  ],
  "attribution": "Weather data: Open-Meteo.com, CC BY 4.0"
}
```

- The grid points sit on `bounds` and every `(east - west) / (nx - 1)` degrees in between (0.5°),
  in plain latitude/longitude. `u` and `v` hold `nx * ny` values each, row by row from north to
  south, and west to east within a row: index `row * nx + col` is at
  `north - row * step`, `west + col * step`.
- `u` is the eastward and `v` the northward wind in m/s (so a south-westerly wind has both
  positive), 10 m above the ground, rounded to 0.1. `gust` (added later, may be missing) holds the
  strongest gusts in m/s at the same points.
- `frames` are hourly, from the current hour up to a day ahead, oldest first.
- `Cache-Control: max-age=600`. 503 when Open-Meteo has not answered and nothing younger than
  12 hours is cached.

## `GET /healthz`

No authentication. Returns `{"status": "ok", ...}` with booleans about the configuration, never
secret values. For Docker and Nginx Proxy Manager; the app does not need it.
