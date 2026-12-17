# Slabless

[![Tests](https://github.com/ShikharNegi/slabless/actions/workflows/tests.yml/badge.svg)](https://github.com/ShikharNegi/slabless/actions/workflows/tests.yml)

A free Android app for trading card collectors. Scan your cards into a collection, follow what
they're worth, and check a card's condition before you decide whether to send it for grading.

No accounts, no subscriptions, no ads. Everything is stored on your phone, and everything except
price lookups works offline.

## Features

- **Batch scanning.** Point the camera at one card after another. The collector number (e.g.
  `125/197`) and name are read on the phone with ML Kit, and each card is added to a tray by
  itself. A second copy of the same card counts as ×2. At the end you set condition, binder,
  variant, quantity and price paid, then add the whole batch at once. Cards scanned offline wait in
  the tray and are looked up when you're back online. The camera picture is compared with each
  printing's picture to pick the right one, and anniversary reprints are told apart by their stamp.
- **Six languages.** English, German, French, Spanish, Italian and Portuguese cards: the app works out
  the language from the card's text and keeps it with each copy.
- **Search** by name, number, set name or a mix (`greninja 100`, `100/086`, `TG12`).
- **Collection** grouped by card, with variants (holo, reverse holo, stamps…), condition, price
  paid, and named, coloured **binders**.
- **Prices** from Cardmarket (EUR) as the main price and TCGplayer (USD) as the second, refreshed
  at most once a day per card, with a 30/90-day price chart, and your **collection's value over time**.
- **Set progress:** how complete each set is, and which numbers you're missing.
- **Trade sheet:** pick the cards you'd trade and the ones you're looking for, and share them as a bright
  picture sized for a story or a post.
- **Binder widget** for the home screen: cards from a binder of your choice, changing every 30 seconds to once
  a day, with or without prices.
- **Pre-grade (estimate).** Record a short tilt video of each side (a dial shows which ways you've
  tilted the phone, and recording stops by itself once it has all of them); the app finds the card, measures
  centering, builds a glare-free picture, checks corners and edges, and looks for lines on the card's
  face that catch the light as it tilts (possible scratches, dents or creases, which you confirm or
  dismiss; shallow dents can be missed, so you can add them by hand). An optional detailed check
  adds close-ups of each corner (whitening, chips, scratches and crease lines across the border), analysed in the background (with a notification when it's ready, if
  you allow it), so you don't have to wait on the screen. The result is an estimated range on the 1–10 scale ("8–9") with
  the reasons behind it; you can add or dismiss flaws by hand and share a summary image or a PDF
  report. It is an estimate only, never an official grade. The card's number is read from the video
  to link the pre-grade to the card (and to your copy of it, if you own several), so each card's page
  lists its pre-grades.
- **Check a photo.** No time for a video? Pick a photo from your gallery: the app measures centering
  and finds the card, and shows the corners and edges for you to look at (they're only graded from a video).
- **Themes** (light and dark, plus fun themes), **backup and restore** (one file, with or without pre-grade pictures), CSV export for
  spreadsheets, and optional vibration feedback while scanning.

## Privacy

- No account and no analytics. Camera frames and tilt videos are processed on the phone; videos are
  deleted after analysis (if a background analysis fails, its videos are kept on the phone for 2 days so
  it can be tried again). Notifications are local: only about your own pre-grades.
- The only server the app talks to is [TCGdex](https://tcgdex.dev), for card details, prices and
  pictures.

## Building

You need Android Studio (recent), or JDK 17+ with the Android SDK (compile SDK 37). The app runs on
Android 8.0 (API 26) and newer.

```bash
./gradlew assembleDebug        # debug APK (add -PphoneOnly for a smaller one for 64-bit ARM phones)
./gradlew testDebugUnitTest    # unit tests (JVM + Robolectric, no emulator needed)
./gradlew lintDebug            # lint
./gradlew assembleRelease      # release build (checks the R8 rules)
```

Screenshots of the screens in every theme (Robolectric + Roborazzi, no emulator):

```bash
./gradlew testDebugUnitTest -Pscreenshots
```

They're written to `app/build/outputs/roborazzi/`. The camera, OCR and recording parts can only
be tried on a real phone.

## Tech

Kotlin, Jetpack Compose with Material 3, a single activity and MVVM. Room for the collection,
DataStore for settings, Hilt for dependency injection and coroutines/Flow throughout. CameraX and
ML Kit text recognition for scanning, OpenCV for the pre-grade image work, and Retrofit/OkHttp
with kotlinx.serialization for TCGdex.

```
app/src/main/java/app/slabless/
  data/        Room database, repositories, TCGdex client, backups, scan tray, price refresh
  scan/        reading the collector number and name from camera text (plain Kotlin)
  grading/     pre-grade image pipeline on OpenCV's Java API (runs in JVM tests)
  theme/       theme colours, contrast checks, Material 3 mapping
  ui/          Compose screens and ViewModels, by feature
```

`CLAUDE.md` has the detailed design notes: the data model, the scan and pre-grade pipelines, and
what has been tuned on real recordings.

## Card data

Card details, prices and pictures come from [TCGdex](https://tcgdex.dev), a free, open-source
card database. Some cards, such as new promos, have no picture there yet; until it's added you
can use your own (a photo, straightened by the app, or the picture from a pre-grade of the card),
kept on your phone only.

## Licence

© 2026 Shikhar Singh Negi. All rights reserved. The source is public so it can be read and reviewed; no licence is
granted to copy, modify or redistribute it. Contact: slablessapp@gmail.com.

## Disclaimer

Slabless is an independent project. It is not affiliated with or endorsed by any card game
publisher, grading company, Cardmarket or TCGplayer. Pre-grade results are estimates for your own
use, not grades.
