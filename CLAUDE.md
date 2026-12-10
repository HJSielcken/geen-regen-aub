# Notes for working on this repository

## The app and the web page stay the same

Geen regen aub has two front ends: the Android app (`android/`) and the web page (`web/`, served by the
relay). They show the same things and look the same. **Every feature or change of look goes into both**,
in the same pull request where you can; if one of them can't have it (a widget, a notification), say so
in the pull request.

- Put the logic in the shared Kotlin, `android/core/domain/src/commonMain` (Kotlin Multiplatform, no
  `java.*`, use `kotlin.time`), so both run the same code: the verdict and headline, the rain graph's
  scale and curve, the weather words, the wind colours (`WindScale`). The web page reaches it through
  `web/bridge` (`@JsExport` functions, then `pnpm bridge` in `web/`).
- Only drawing is written twice: Compose in the app, Preact + CSS in `web/src`. Keep the same order of
  sections, the same Dutch words, the same colours (`GeenRegenColors` in `android/core/ui` and the
  variables in `web/src/styles.css`, `web/src/colors.ts`).
- The relay's API (`docs/api.md`) serves both; the web page signs in with `WEB_PASSWORD` instead of the
  app's shared secret.

## Checks

- Android: `./gradlew :core:domain:test testDebugUnitTest :app:lintDebug` in `android/`.
- Shared Kotlin without the Android SDK: `./gradlew -PwebOnly=true :core:domain:test :web-bridge:jsNodeProductionLibraryDistribution`.
- Web: `pnpm bridge && pnpm build` in `web/`.
- Relay: `ruff check . && ruff format --check . && pytest -q` in `relay/`.
