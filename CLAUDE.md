# Slabless

A free Android app for trading card collectors (Pokémon TCG first). No
subscriptions, no accounts, everything on-device. The owner is a Java/Spring
Boot backend developer who is new to Android: briefly explain
Android-specific decisions when making them.

## Stack
- Kotlin, Jetpack Compose, Material 3, single activity, MVVM
- Room (SQLite) for the collection, DataStore for settings
- CameraX, Google ML Kit text recognition (on-device)
- OpenCV for image processing (later phases)
- Retrofit/OkHttp + kotlinx.serialization
- Hilt for DI, coroutines/Flow throughout
- Min SDK 26, Gradle version catalog (`gradle/libs.versions.toml`)

## Rules
- Never use Pokémon names, logos or artwork in the app UI, assets, theme
  names or store text. Card names that come from API data are fine to
  display. (This also applies to code, comments and docs in this repo.)
- All text must meet WCAG 4.5:1 contrast in every theme.
- Everything works offline except price lookups.
- Write unit tests for DAOs, repositories and theme loading.
- Commit after each working step with a clear message.

## Roadmap (for context)
1. Collection: cards with name, set, number, rarity, image URL, quantity,
   condition, purchase price, date added, latest price, plus a price
   history table.
2. Scan: camera, then OCR the collector number (e.g. "125/197") and card
   name, then look it up on the TCGdex API, show matches, confirm and
   add to the collection.
3. Prices: Cardmarket EUR prices from TCGdex as the primary price,
   TCGplayer (USD) as secondary. Cache responses, refresh at most once a day
   per card, and keep request volume low (TCGdex publishes no hard limit).
4. Pre-grade: a 10s tilt video recorded to cacheDir, sharpest frames picked,
   card detected and perspective-warped, then centering ratio, a glare-free
   composite, a multi-frame surface-flaw map and corner/edge whitening
   detection. Keep only small result images (<1 MB total) and delete the
   video in a finally block, plus a cleanup of stale scan_*.mp4 files on app
   start. Results are an estimated range ("8–9") with reasons, never an
   official grade.
5. Themes picker in Settings. Structure the code so fun themes could become
   a one-time unlock later, but don't build any payments now.

## Themes
Each theme is a set of colour tokens: background, surface, border, text,
mutedText, primary (button fills), onPrimary, accent (text, icons, active
tab), success, warning. They live in `app/src/main/assets/themes.json`, are
loaded at startup, mapped to a Material 3 ColorScheme, and the chosen theme
ID (plus a System/Light/Dark appearance) is saved in DataStore. Each fun
theme has a light and a dark variant unless noted. If a colour fails
contrast as text, a darker/lighter text shade is used (explicit
`textOverrides` in the JSON, otherwise derived automatically in OKLCH). A
theme's warning colour must not clash with its own accent (OKLCH hue
distance >= 30°). `ThemeCatalogTest` enforces all of this for every variant.

Base theme: **Classic** (light + dark; warning changed from amber to red so it
no longer clashes with the amber accent).

Fun themes, shown in the picker as number + name + colour swatches. Each one's
colours match the creature with that National Dex number:
- #258 Tidepool: light blue, orange, navy; crimson warning (distinct from the
  orange accent)
- #025 Spark: electric yellow, cheek red, warm cream
- #006 Ember: flame orange, wing teal, charcoal
- #094 Phantom: purple, red, near-black (dark only)
- #001 Sprout: teal green, deep green, pale mint
- #197 Moonlight: gold, yellow, pure black (dark only, OLED-friendly)
- #133 Fluff: brown, cream, warm beige
- #384 Skyward: emerald, yellow, black (dark only)

## Card data API
TCGdex (`https://api.tcgdex.net/v2/en/...`): free, open source, no API key.
It replaced PokemonTCG.io, which is deprecated (keys stop working 1 March
2027) and whose suggested successor, Scrydex, is paid. Each card response
includes Cardmarket (EUR) and TCGplayer (USD) prices; sets include
`cardCount.official` (the printed total in "125/197") and
`abbreviation.official` (set code). Some cards have no price.

## Architecture
Package `app.slabless` (single `app` module), layered then by feature:

```
app/src/main/java/app/slabless/
  SlablessApp.kt        @HiltAndroidApp application
  MainActivity.kt       single activity; splash screen held until theme is loaded
  di/                   Hilt modules (database, DataStore, dispatchers, theme catalog)
  data/db/              Room database, entities, DAOs, converters
  data/settings/        SettingsRepository (DataStore)
  data/collection/      CollectionRepository
  theme/                theme JSON model, loader, contrast math, M3 mapping, SlablessTheme
  ui/navigation/        NavHost + bottom bar (Home, Collection, Grades, Settings)
  ui/home|collection|grades|settings/   screens + ViewModels
```

Data model (Room, schema JSON exported to `app/schemas/`):
- `cards`: one row per printing (TCGdex id, e.g. `sv03.5-025`, as PK), plus denormalised
  latest price and `price_updated_at`.
- `collection_items`: owned copies (card_id, quantity, condition,
  purchase price, date_added).
- `price_history`: one row per card/source/day (unique index).
- Money is stored as `Long` cents plus a currency code; never floating point.

Fun-theme gating goes through `ThemeEntitlements` (everything unlocked
today).

## Commands
- Build: `./gradlew assembleDebug`
- Unit tests (JVM + Robolectric, no emulator needed): `./gradlew testDebugUnitTest`
- Lint: `./gradlew lintDebug`
- Screenshots of Home in every theme + Settings (Robolectric/Roborazzi, no emulator):
  `./gradlew testDebugUnitTest -Pscreenshots` → `app/build/outputs/roborazzi/`
