# Web app

The rain radar in the browser: the verdict ("Regen over 25 min") and 2-hour graph, the animated KNMI
radar map, and the weather now, the next hours and the coming days. Vite + Preact + TypeScript, with
MapLibre GL JS over OpenFreeMap like the app.

## Shared Kotlin

The rain logic is the app's own Kotlin, not a copy: `android/core/domain` is a Kotlin Multiplatform
module (JVM for the app, JavaScript for this page), and `bridge/` (Gradle project `:web-bridge`)
exports a small JavaScript-friendly surface over it (`rainSummary`, `smoothPath`, `rainFraction`,
`weatherText`, `windDirection`, …) as an ES module with TypeScript types. It's the same setup as
Sonarverse's `web/bridge`.

Put new shared logic in `android/core/domain/src/commonMain` (no `java.*`; use `kotlin.time`), export
what the page needs in `bridge/src/jsMain`, and run `pnpm bridge`.

## Run it

```sh
cd web
pnpm install
pnpm bridge        # compiles the shared Kotlin (needs a JDK)
pnpm dev           # http://localhost:5173, /v1 and /web go to RELAY_URL (default http://localhost:8080)
```

For a local relay: `cd relay && RELAY_SHARED_SECRET=x WEB_PASSWORD=test KNMI_API_KEY=… uvicorn geenregen_relay.main:app --port 8080`.

## Deploy

Nothing separate: the relay's Docker image builds this page and serves it (see `relay/README.md`,
"Web app"). The page signs in with `WEB_PASSWORD`; the app's shared secret never reaches the browser.

## Demo build

`pnpm build --mode demo --base ./` builds the page with made-up rain, radar, wind and weather
(`src/demo.ts`), signed in and without a relay, so it can be tried anywhere. The real build never
includes it. Pick what it shows with `?demo=`: `straks`, `gaatje` (the default), `tweemaal`, `droog`,
`avond`, `miezer`, `nat`, `sneeuw`, `hagel` or `oud`.

The weather icons in `src/icons/` are the app's own, turned into SVG by `python3 scripts/vector2svg.py`
(run it again when the app's drawables change).
