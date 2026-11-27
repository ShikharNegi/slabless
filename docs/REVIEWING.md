# Reviewing Slabless

A short guide for someone reviewing the code, especially the pre-grade (the condition estimate from a phone
video). `CLAUDE.md` is the full project notebook: every design decision with the recordings it was tuned on.
This page is the map.

## Build and test

You need JDK 17 and the Android SDK (Android Studio brings both). No emulator or phone is needed for the tests.

```bash
./gradlew testDebugUnitTest          # all unit tests: JVM + Robolectric, OpenCV loaded from the desktop build
./gradlew lintDebug
./gradlew assembleDebug -PphoneOnly  # installable test build for 64-bit ARM phones
./gradlew testDebugUnitTest -Pscreenshots   # screenshots of the screens -> app/build/outputs/roborazzi/
```

## Where the pre-grade lives

The image code is in `app/src/main/java/app/slabless/grading/`: plain Kotlin on OpenCV's Java API, with no
Android classes, so all of it runs in JVM tests. The Android side (camera, video decoding, storage, background
work) is in `data/grading/` and the screens in `ui/grades/`.

| Step | File | Notes |
|---|---|---|
| Recording guidance | `grading/TiltGuide.kt`, `ui/grades/TiltSensor.kt` | 8 tilt directions from the gravity sensor; "too far" limit |
| Video → frames | `data/grading/VideoDecoder.kt` | MediaCodec, one pass, ≤ 60 frames per side |
| Card outline per frame | `grading/CardDetector.kt` | Canny per channel, Hough line families, true 63:88 check, colour-mask outlines |
| Edge correction | `grading/EdgeRefiner.kt` | colour profile across each side; table grain and playmat seams |
| Per-side analysis | `grading/SideAnalyzer.kt` | keeps the best views, runs the checks below at the end |
| Outline agreement | `grading/OutlineAgreement.kt`, `grading/PrintAlign.kt` | SIFT + RANSAC between views |
| Centering | `grading/Centering.kt` | border end per side, consensus of 12 views |
| Glare-free picture | `grading/GlareRemover.kt` | ECC-aligned frames, weighted fill |
| Surface marks | `grading/SurfaceCheck.kt` | what changes with the light, across frames |
| Close-up placement | `grading/CloseUpMatcher.kt`, `grading/CloseUpRegistration.kt` | print match + card edges |
| Close-up flaws | `grading/FlawMapper.kt`, `grading/CreaseFinder.kt` | whitening, chips, scratches; fold lines |
| Grade | `grading/GradeEstimator.kt` | rules, no model; 1–10 per spot, category, range |

Tests for each are under `app/src/test/java/app/slabless/grading/`. Most use synthetic cards
(`SyntheticCard.kt`); the thresholds were tuned on real recordings that aren't in the repository (they're large
and show copyrighted card art).

## Ground rules

- No creature names, logos or artwork in the code, assets, docs or tests: test cards use made-up names.
- The app never says whether a card is worth grading. It shows the estimate and its reasons.
- Everything runs on the phone; only price lookups use the network.

## Giving feedback

Comments on specific lines are easiest as a GitHub issue or a review comment on a commit. Questions the owner
would most like a view on are on the overview page that came with the invite.
