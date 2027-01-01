# Relay

A small server between the KNMI Data Platform and the app. It downloads each new radar nowcast once
and answers the phone with a tiny JSON forecast for one point. It runs as a Docker container on
BrooklynServer and is reachable at `https://geenregenaub.theharmen.org` through Nginx Proxy Manager.

## Endpoints

| Endpoint | Auth | Purpose |
| --- | --- | --- |
| `GET /healthz` | none | Health check: whether the KNMI key and shared secret are configured (never their values) |
| `GET /v1/rain?lat=&lon=` | `X-Geenregen-Key` header | 2-hour nowcast for a point; the JSON contract is in [docs/api.md](../docs/api.md) |
| `GET /v1/radar` | `X-Geenregen-Key` header | Animated radar map frames: the past hour measured plus the 2-hour forecast, as transparent PNGs |
| `GET /v1/radar/{id}.png` | `X-Geenregen-Key` header | One map frame |

Coordinates are rounded to about 1 km and points outside the Netherlands are refused.

## How it works

- A background thread asks KNMI every minute (`KNMI_POLL_SECONDS`) for the newest `radar_forecast`
  2.0 file. Only when its name changed does it download and decode it, so each file (one every
  5 minutes) is fetched once, however many phones ask. That is about 84 KNMI requests an hour.
- The decoder reads the grid, projection and calibration from the HDF5 file itself and answers each
  request with 25 values (now to +2 hours, every 5 minutes) for the pixel holding the point.
- If the newest KNMI forecast is older than 20 minutes (KNMI files arrive some minutes after their radar time), or the point is outside the radar image, the
  relay asks Open-Meteo instead (cached per point for 5 minutes). If that fails too, it serves the
  old KNMI forecast marked `"stale": true`, up to 2 hours old; after that it answers 503.
- The wind map (`GET /v1/wind`) asks Open-Meteo for the hourly 10 m wind on a 0.5° grid of 589
  points (Netherlands and around) in one request, only when someone opens the wind map and the last
  answer is over 2 hours old. Open-Meteo counts each point as a call, so that stays under about
  7,000 of its 10,000 free calls a day.
- Run a single uvicorn worker (the default here): each worker would poll KNMI on its own.

To check the key and the decoding on the server against a real file:

```sh
docker compose run --rm relay python -m geenregen_relay.check_knmi
```

## Run on BrooklynServer

```sh
git clone https://github.com/HJSielcken/geen-regen-aub.git
cd geen-regen-aub/relay
cp .env.example .env
# fill in KNMI_API_KEY (see ../docs/knmi-api-key.md) and a shared secret:
openssl rand -hex 32    # paste the output after RELAY_SHARED_SECRET=
docker compose pull
docker compose up -d
curl http://localhost:8093/healthz
```

CI builds the image and pushes it to `ghcr.io/hjsielcken/geenregen-relay` (tags `latest` and
`sha-<commit>`) on every merge to `main` that touches `relay/`. Update the server with:

```sh
git pull && docker compose pull && docker compose up -d
```

To update automatically, add a cron job on the server (here every 15 minutes):

```sh
*/15 * * * * cd /path/to/geen-regen-aub/relay && docker compose pull -q && docker compose up -d
```

`docker compose up -d` only recreates the container when the pulled image changed. To roll back,
set `image:` in `docker-compose.yaml` to an older `sha-...` tag. `docker compose up -d --build`
still builds the image from source instead.

## Web app

The image also serves the web app (`../web`) at `/`. It's off until you set a password in `.env`:

```sh
WEB_PASSWORD=pick-something-long
```

Then `docker compose pull && docker compose up -d` and open https://geenregenaub.theharmen.org/. Signing in gives the
browser a cookie (90 days) that the `/v1` endpoints accept instead of the shared secret, which never
reaches the browser. Five wrong passwords lock a client out for five minutes; a new password signs
everyone out.

## Nginx Proxy Manager

Add a proxy host (needed from milestone 2, harmless now):

- Domain: `geenregenaub.theharmen.org` (with a DNS record pointing at your server)
- Scheme `http`, forward host: the server's LAN IP (or `geenregen-relay` if NPM shares a Docker
  network with the container), forward port `8093` (or `8080` when forwarding to `geenregen-relay` over a shared Docker network)
- SSL tab: request a Let's Encrypt certificate, enable Force SSL and HTTP/2

The limits below count per visitor, so the relay needs the visitor's address. It reads it from the `X-Real-IP` header that
Nginx Proxy Manager sends, and believes that only from private addresses (`TRUSTED_PROXIES` in `.env`). Behind Cloudflare,
Nginx Proxy Manager must take the address from Cloudflare's header; by default it doesn't. Put this in the proxy host's
Advanced tab, unless your custom Nginx configuration already has it:

```nginx
real_ip_header CF-Connecting-IP;
```

To check it, type a wrong password on the web page and look for your own address in
`docker compose logs relay | grep "Wrong web password"`.

Don't forward port 8093 on the router: that would go around Cloudflare, HTTPS and fail2ban.

Then `curl https://geenregenaub.theharmen.org/healthz` should answer `{"status":"ok",...}`.

## The shared secret

The relay URL is public, so every `/v1` request must carry `X-Geenregen-Key: <RELAY_SHARED_SECRET>`.
Give the app the same value at build time (see [android/README.md](../android/README.md)).
Without a configured secret the relay refuses all `/v1` requests.

## Limits

The shared secret is in every copy of the app, so it doesn't keep strangers out. These limits do the rest
(`geenregen_relay/limits.py`, `forecast.py` and `web.py`):

| What | Limit | Answer |
| --- | --- | --- |
| Requests | 300 a minute per visitor (`/healthz` doesn't count) | 429 |
| Size of a request | 16 KB | 413 |
| Wrong passwords | 5 per 5 minutes per visitor | 429 |
| Open-Meteo calls for the backup rain forecast | 60 an hour per visitor, 2,000 a day together | the old KNMI forecast, or 503 |

A visitor is an IPv4 address or an IPv6 /64 network. `docker-compose.yaml` runs the container read-only, without Linux
capabilities and with at most 1 GB of memory. It can still reach your home network; blocking that takes a firewall rule on
the server.

## Error reports

Set `SENTRY_DSN` in `.env` to the DSN of the Sentry project `theharmen/geen-regen-aub-relay` and
restart the container. Errors and failed requests then show up in Sentry; empty turns it off.

## Develop

```sh
pip install -r requirements-dev.txt
ruff check . && ruff format --check .
pytest
KNMI_API_KEY=... RELAY_SHARED_SECRET=dev uvicorn geenregen_relay.main:app --reload --port 8080
```
