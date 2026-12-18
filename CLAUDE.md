# Slabless

A free Android app for trading card collectors (Pokémon TCG first). No
subscriptions, no accounts, everything on-device. The owner is a Java/Spring
Boot backend developer who is new to Android: briefly explain
Android-specific decisions when making them.

## Stack
- Kotlin, Jetpack Compose, Material 3, single activity, MVVM
- Inter (text) and JetBrains Mono (figures) bundled in `res/font` (SIL OFL, licences in `assets/licenses`)
- Room (SQLite) for the collection, DataStore for settings
- CameraX, Google ML Kit text recognition (on-device)
- OpenCV for image processing (later phases)
- Retrofit/OkHttp + kotlinx.serialization
- Hilt for DI, coroutines/Flow throughout
- Haze (`dev.chrisbanes.haze` + `haze-blur`) for the floating bar's frosted glass (blur on Android 12+)
- Min SDK 26, Gradle version catalog (`gradle/libs.versions.toml`)

## Rules
- Never use Pokémon names, logos or artwork in the app UI, assets, theme
  names or store text. Card names that come from API data are fine to
  display. (This also applies to code, comments and docs in this repo.)
- All text must meet WCAG 4.5:1 contrast in every theme.
- Everything works offline except price lookups.
- Write unit tests for DAOs, repositories and theme loading.
- Commit after each working step with a clear message.
- Keep `PENDING.md` up to date: add new pending items (including things the owner is asked to
  record or check) and tick or remove finished ones, in the same commit as the change.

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
   a one-time unlock later, but don't build any payments now. (Owner, Nov 2026:
   no paywall after all, nothing gets locked; a voluntary tip option instead, see
   `PENDING.md`. `ThemeEntitlements` stays, with everything unlocked.)
6. Binders (done): users create named, coloured binders and sort copies into
   them; the main collection is the union of all binders plus Unsorted.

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

Base theme: **Slabless** (id still `classic`, so saved choices carry over; light + dark): the logo's colours, built
like the fun themes: blue (`brand_blue` #2B8FD6) buttons on a blue-tinted background, the logo's orange (#F28A2E) as
accent in both variants (light derives a darker orange for text), crimson warning. Until Dec 2026 it was an amber
"Classic"; #258 Tidepool was removed then because the default became its near twin (a saved Tidepool falls back to
the default).

Fun themes, shown in the picker as number + name + colour swatches, in number order (`ThemeCatalogTest`
checks it). Each palette was chosen by the owner (only colour values are stored: no artwork or names), made a little
more vivid, with the background, cards and borders tinted in the theme's colour (Nov 2026 retune: the old ones looked
dull):
- #001 Sprout: teal green, deep green
- #006 Ember: flame orange, wing teal, cream
- #007 Ripple: aqua blue, shell brown
- #025 Spark: electric yellow, cheek red, warm cream; amber-brown warning
- #094 Phantom: purple, pink-red (dark only); amber warning
- #133 Fluff: brown, dark brown, beige
- #150 Psyche: purple, muted violet, lavender grey
- #197 Moonlight: gold, red, pure black (dark only, OLED-friendly; only cards and lines tinted); orange warning
- #252 Canopy: lime green, pink-red; amber warning
- #257 Wildfire: red, gold, cream; violet warning (red is the main colour)
- #382 Abyss: deep indigo, pale yellow (dark only)
- #384 Skyward: emerald, orange, black (dark only)
- #448 Aura: blue, cream gold, charcoal
- #700 Ribbon: pink, ribbon blue, cream white; amber-brown warning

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
  data/collection/      CollectionRepository (owned copies, summary, prices)
  data/remote/          TCGdex Retrofit API + DTOs, exact-decimal price parsing
  data/cards/           SetRepository (weekly set list), CardLookupRepository (scan → matches)
  data/pending/         offline scan queue + WorkManager worker (resolves when online)
  data/batch/           ScanBatchRepository: the scan tray (scan → tray → review → add all)
  data/sets|value|trade/ set progress, collection value over time, the trade sheet
  scan/                 pure-Kotlin OCR parsing (collector number, name), CameraX/ML Kit analyzer
  grading/              pre-grade image pipeline on OpenCV's Java API only (no Android), JVM-testable;
                        `Parallel` runs per-frame work on a few threads
  data/grading/         pre-grade storage, video frame extraction, analyzer (deletes video in finally),
                        background close-up analysis (PreGradeAnalysisWorker) + notifications
  theme/                theme JSON model, loader, contrast math, M3 mapping, SlablessTheme
  ui/navigation/        NavHost + floating bottom bar (Home, Collection, Grades, Settings)
  ui/home|collection|cardpage|search|grades|settings|scan|pending|sets|value|trade/   screens + ViewModels
```

Card names: the stylised card-type mark after a name ("ex", "GX", "V", "VMAX", "VSTAR") is often read glued
on ("…ex"): `CardNameGuesser.tidy` splits it off (readings, the link text, search query), and the name lookup
tries the joined spelling when the split one finds nothing (`joined`), for names that really end that way. No
list of creature names is kept in the app (the naming rule): names only ever come from TCGdex.
`CardNameGuesser.stripReadJunk` (before `tidy`, Dec 18) drops what the reader glues around a name: a misread
BASIC/STAGE/VSTAR label in front ("VTAR …", "CASIS …", "ASIC…" glued), an LV.X mark ("w.X", " uX"), a card-type mark
misread as "K"/"@X"/"OX"/" eX" (dropped, not turned into "ex": the name search finds marked names too), HP with
junk after it ("280*") and a short last word with a digit ("wA4"); never leaves fewer than 3 letters. Measured on the
owner's frames with the local `ZzNameGuesser` (data on F:, see `PENDING.md`): exact names 68.8% → 74.9% of the
hand-checked cards' frames, nothing worse; the scan corpus (`ZZ_STRIP=1`) finds the same cards with clean readings.
Scan flow: camera frames → ML Kit OCR → `CollectorNumberParser`/`CardNameGuesser` →
`ScanStabilizer` (3 identical frames) → `CardLookupRepository`:
- "125/197": sets with printed total 197 (local `sets` table) → `sets/{id}/{number}`
- subset/promo ("TG12", "SWSH123"): `cards?localId=eq:…`; "SVP049"/"MEP…": promo set by bare number (MEP promos
  print a language code between prefix and number, "MEP EN 057": `CollectorNumberParser` allows one)
- number found nothing (no set prints that total, or no such card in it; "089/084" read as "089/080") and a name was
  read: `cards?name=like:…&localId=like:N` (also with stray end words dropped, `CardNameGuesser.searchName`), then
  sets whose printed total is one digit off (`oneDigitOff`) whose card N has a name that agrees (≥ 0.5)
- otherwise / no hit: `cards?name=like:…` (100 results, ranked by name then newest set: the set list's order, via
  `SetDao.idsInListOrder` = rowid, since TCGdex lists a common name's 40+ printings oldest first)
- number found a card but the read name clearly disagrees (`NameSimilarity` < 0.5; a total misread on holo print,
  "100/086" as "100/088" found another set's card 100): `cards?name=like:…&localId=like:N`; a card with that name
  and number wins, otherwise the number's card stays (the name may be the misread part)
Scoring by everything read (`CardScorer`, `ScanEvidence`): the camera's lines from the last 5 s
(`ScanEvidenceCollector` in `ScanViewModel`, fed by `CardTextAnalyzer.onLines`) go with each lookup, and every
candidate is scored: name 3, attacks/abilities read 3 (fraction), a trainer's opening text 2, HP 1, illustrator 1.5,
set code before the number 2, number 3 (or 2 when the read number is the end of the card's: a digit lost to the set
code), printed total 1. Phrases match with a few misread letters (≥ 0.8, edit distance to any part of a line; under 6
letters a whole word). Cards within `KEEP_MARGIN` (1) of the best are kept (several → Pick version). Best below
`CONFIDENT` (6), or in a set that doesn't print the total read (a misread "5/64" found another set's card 5 with the
same name: exactly 6), the name's printings in the sets printing that total (`cards?name=…&set.cardCount.official=eq:T`),
card N of sets whose printed total is one digit off, whatever its name (the 30th set's SIRs read
"/129" where TCGdex says 128, with the name garbled), and the set code are tried too (3-capital runs on the number's line, "JCRI19/086" → JCR/CRI →
`sets?abbreviation.official=eq:` → `cards?set.id=eq:…&localId=like:N`), and the name read (as read, tidied, then its longest word alone: "SAce …"
found another set's card 150 for a full-art card 156, Dec 6), then that word with 1–2 letters cut off
either end (a short name with its mark misread on: "ZapeX", "ZapR" for "Zap ex"; junk before it); the names guessed in the
frames before the lookup (`ScanEvidence.names`, most often read first) are tried the same way, until a name clearly fits.
The names found that best appear in the reading or the text read are searched on their own so all their printings come
back (within 0.15 of the best, up to 3, plus every name tied with the third, up to 5: "VelvetailOX" fits "… ex", "… EX"
and "… GX" equally; "… EX"/"… ex" are one search; on a tie, names without letters a reading can't hold ("… ex δ") come
first, then the longest: "VelvetailX" fits the plain name a little better than "… ex"). A two-word short name ("Zap ex")
counts as read when it appears squashed inside a line ("oAeZap eX"). A name's printings are ranked by how well their number fits a partly read one ("MEP05" → mep-057,
`numberFit`). A number one digit shorter than the total ("50/128") also tries the cards above the total that end in it
(150: special illustration rares; the first digit lost to the set code), at most 2 per set. With no number read, the
printings with the name and the HP read (`ScanEvidence.hpRead`, `cards?name=…&hp=eq:N`, up to 16) are fetched too:
a common name's newest 8 never include an old printing. Older layouts print "60 HP" and an energy symbol after the
name and "Basic Pokémon" beside it: `CardNameGuesser` drops HP figures anywhere, a lone small letter at the end and
capital labels one letter off ("EASIC"). Best below `MIN_SCORE` (2.75: a whole name alone is 3) → not found ("BASIC" read as "RASIG" found junk). Name
spellings also try the name without capitals read glued before it ("AEGAMVelvetail") or without a junk first word
("BASIG Zap"), and last one "l" at a time read as "i". No number read and best below `CONFIDENT`: every printing of the name (`cards?name=eq:…`, one request
per name, stored from the briefs without prices: `CardCache.storeBriefs`), the ones a clue besides the name fits first
(`LookupResult.Found.closest`; stored in `scan_batch.candidate_ids` before a "~" marker) → Pick version as pictures
(`PickByPictureContent`, mockup approved Dec 2026, also for any pick of more than 8; filter by set, code or number);
choosing one fetches its details (`CardLookup.completeDetails`). A Classic Collection reprint scores as its
original (it prints the original's number), so the two stay together. Scores go to the debug log (NOTE). Lookups
without text (tray retries, waiting scans, pre-grade link) work as before.
Picture check (Dec 14, `PictureMatch`, `CoilPictureCheck`; tests in docs/ideas/ml-card-finder.md sections 11/14): the
camera's newest frame that read text (its Y plane, `GrayFrame`, `CardTextAnalyzer.onPicture`) goes with each lookup,
and the candidates' own TCGdex small pictures (`imageSmallUrl` only: a reprint's stand-in is its original's art) are
loaded through Coil (≤ 40 candidates; one 2.5 s budget for loading and matching, over it the lookup goes on without
pictures; PC: frame ~80 ms, ~20 ms per picture) and scored by SIFT + RANSAC inliers against the frame (the right
card 147–380 on scan frames, another ≤ 46). Every candidate pictured and the best ≥ 100 and ≥ 3× the next → that
printing is chosen (the others stay offered on the tile) and its details fetched (`completeDetails`, as a pick by
hand). The tray merges a scan into a row with a printing chosen only when the scan chose that printing (`sameCard`):
two printings of one number are two rows, and an unpicked scan gets its own Pick-version row. Otherwise the candidates are sorted, best first, cards
without a picture right after it (each "~" group on its own). Every candidate pictured and the best < 30 → the frame
shows none of them (another card, or a misread name): `BatchScanOutcome.Doubtful`, nothing added, no banner, the
stabilizer and text reset but not `RepeatGuard`, so the card is read again; never on a tap, and never twice in a row
(`ScanViewModel.justDoubted`). Scores and time go to the debug log ("picture …").
Anniversary stamp (Dec 15, `StampCheck`; docs/ideas/ml-card-finder.md section 15): a reprint TCGdex has no picture of
shares its original's art, so the lookup says which candidates are reprints of which pictured original
(`LookupResult.Found.reprintOf`) and, when the frame clearly shows that original (≥ 100 points, 3× the next, every
other candidate pictured), the frame in colour (`GrayFrame.toBgr`: the camera's chroma planes, copied with the Y
plane) is lined up on the original's picture and searched for a solid patch of saturated yellow the picture lacks
(≥ 20 mm², sides 6–16 mm: the round stamp). Found → the reprint is picked (`PictureMatch.decide(…, stamped)`); not
found → Pick version as before (glare, or a stamp beside a yellow border, hides it), never "the original". No logo
picture is stored. Debug log: "stamp <reprint> on <original>: …".
Anniversary reprints (`ClassicReprints`): the "Classic Collection" sets (`SetDao.classicCollections`, by TCGdex set
name: Celebrations, 30th) reprint older cards with the original's number ("4/102") but TCGdex numbers them 001–030,
so a number lookup found only the original. Every lookup's cards (whichever way they were found: a misread total
goes through the name + number search) get their reprints added: same name, category,
illustrator, HP, attack names and effect text (`TcgdexCard` keeps these), from the classic sets' card lists
(`set_cards`, weekly) → several printings → Pick version. A few other printings with the same art match too (a
scan of "103/100" also offers the reprint); the number can't tell them apart (not the copyright line either: the
30th reprints keep the original's, "©2004"). Texts are compared by letters and digits only ("Absorption {GX}").
Cards in other languages (mockup approved Dec 2026; German, French, Spanish, Italian, Portuguese: `CardLanguage`). TCGdex
has the same ids, numbers, set ids, variants and prices in each (`TcgdexLanguages` = the API per language; only names and
texts differ, and not every card is listed), so a copy has a language and the card stays one card under its English name.
`LanguageDetector` tells the language on the phone from ordinary words on the card that only that language prints (at
least 2, twice as many as any other's), or the language box by the number. Measured: 0 of 23,421 logged English frames
and 0 of 1,178 English cards called foreign. English: the lookup as before, no extra request. Another language: the same
search on TCGdex in that language (`CardLookupRepository.inLanguage`, names and attacks score as printed), then the cards
are fetched in English for storing. Too little text (`checkLanguage`): English, unless the name read doesn't fit the card
found (or one word hints at a language); then the card is compared in the other languages and must score ≥ 1 better.
That costs 6 requests at once (A/B on 120 logged English readings with too little text: same cards found, none called
foreign, 17 asked); it matters for foreign cards with little text read (33 of 150 have only the name to go by). A failure
there never loses the card found.
150 simulated scans of real foreign cards (5% of letters misread, live TCGdex): right card 149, right language 144, the
rest taken for English. Real cards are still to be scanned. The tray keeps languages apart (`sameCard`), so do merges and
moves; review and the card page's ⋮ change it; waiting scans keep it. Printed names live in `card_names` (`CardNames`:
filled by lookups, language changes, and the daily price job for copies added offline); local search matches them, online
search tries the other languages one by one only when English finds nothing. `LanguageChip` marks everything not English.
Japanese cards (Dec 18, owner's cards from M1L / M6): not translations but TCGdex's own catalogue (`/v2/ja/`: other sets,
ids and Cardmarket prices, no English twin, mostly no pictures), so `CardLanguage.JAPANESE` is `ownCatalog` and left out
of `TRANSLATIONS` (the European language checks and searches never ask Japanese). Stored ids carry `TcgdexCatalog`'s
"ja@" ("ja@M1L-046", set "ja@M1L"; "@" because ids end up in file names, backups and routes): `PrefixedTcgdexApi` takes it
off requests and puts it on every id answered, and the injected `TcgdexApi` is a `RoutingTcgdexApi` (a card or set by a
"ja@" id goes to Japanese), so price refresh, card pages, set pages and details need no change. `SetDao.findByPrintedTotal`
leaves "ja@" sets out (they're stored for their cards' sets): an English "46/63" can't find a Japanese set. Kana read
(≥4) → `LanguageDetector` says Japanese (kanji alone doesn't: Chinese) → `JapaneseLookup`: the Japanese sets printing the
total read, narrowed by the set code read (printed in a box before the number, = TCGdex's set id; `sameCode` folds O/0,
I/L/1), then that number in each (no code: each set's card, M1L and M1S both print "/063"); no number: the name.
`NameSimilarity` keeps kana and kanji (sound marks dropped like accents); read lines are NFKC-folded (full-width
digits). A Japanese card's name is Japanese (TCGdex has no English one); copies of it can only be Japanese
(`CardLanguage.choicesFor`). Simplified Chinese cards (owner's CSV10C) can't be supported: TCGdex lists the zh-cn sets
but no cards in them (checked Dec 18).
Japanese pictures (Dec 18: TCGdex has none for the newest Japanese sets, M1L / M6; older ones like SV9 have them):
`JapanesePictures` borrows the English printing's (same art: `searchByArt` = same creature number (`dexId`), artist
and HP; several → the one on the same side of its set's printed total) into `reprint_pictures` / `stand_in_picture`
like an anniversary reprint, but the name stays ("(reprint)" only for English cards) and the card page says "English
printing's picture". Matched as Japanese cards are stored (`watch`, app start) and when a card page opens; not found →
asked again after a week (the English set may not be out). Fallback for any card with no picture at all (Japanese or
not, e.g. MEP promos): a scan that adds exactly one such card keeps the camera frame it was recognised in
(`ScanPictureKeeper` → `OwnCardPictures.fromScan`: the frame turned upright by its `rotationDegrees`, the card found
and straightened as for a photo) as its own picture, named "scan-…"; an English printing found later replaces a
"scan-…" picture, never one the user chose. The camera frame is 720p, so these are softer than TCGdex's.
Two-half cards ("… & … LEGEND", `TwoHalfCards`; two cards that make one picture, Dec 15): their text runs sideways. ML Kit reads
it anyway (no second, turned read needed: checked on the logged S24 frames), but a sideways line's box is as tall as the line is
long, so the name guesser took attack text for the name ("not found"). Now the words before LEGEND on any line are the name
(its decorated L is often lost: "EGEND"; "Pokémon LEGEND" in other cards' text is no name), part of the name scores by itself
(`partialScore`), and a misread one searches the whole type (~20 cards). Both halves have identical data in TCGdex, so a reprint is
paired with its original by half = its place among the set's cards of that name (`ClassicReprints.isReprintOf`; 019's attacks are
missing in TCGdex, so attacks are compared only when both have them). A read number settles the half, else the picture check.
The reprint's right half (020) has no anniversary stamp (owner's card), so it always ends in Pick version.
Full-art cards (debug scan log, Dec 6, owner's SIRs): newer cards print the set code and a language box just before
the number ("CRI EN 119/086"), read glued on ("CRI19/086", "PBLa g15/084"), often taking the first digit, and most
frames on busy art read no number at all. So: letters may touch a slashed number (the digits at the token's end are
the number); promo prefixes need a real digit and can't run into a word ("Smooth Coat" was promo "SM00"); a number
read shorter than its total may have lost a leading digit, so the name + number search also takes numbers ending in
what was read ("19" → 119) and keeps the ones in a set with that printed total; names read with junk glued on
("VelvetailCK") are also searched by the first 6 letters of their longest word (`stem`, with a number only, must
still resemble the name); number hits whose name disagrees are dropped when another agrees (4 sets print "57/111");
`ScanStabilizer` counts "5/084" and "05/084" as the same; a tap on the camera after name-only frames uses the number
read in the last 3 s, if the name read with it agrees (`withRecentNumber`: not the previous card's).
Debug scan log (`DebugScanLog`, debug builds only, started in `SlablessApp`): `Android/data/app.slabless/files/
debug-scans/scan-log.txt` (every change in the text read with each line's position, lookups and results) and
`frame_<ms>.jpg` (at each lookup and every 4 s while text is read, newest 60), for tuning on real cards.
Cards from the separate mobile game (TCGdex "tcgp" series) are always filtered out.
Candidates are cached in `cards`; ranking is name similarity, then newest set.
Batch scanning (mockup approved): every lookup result goes into the tray (`scan_batch`) instead of
an add form; the screen keeps scanning. `RepeatGuard` ignores the card just scanned until its number
has been out of view for 8 frames in a row, so it isn't added twice; shown again after that, its row
goes ×2 (same candidate set, or the same single printing). Several printings → added as "Pick version"
(`PickVersionContent`). Offline or TCGdex 5xx/429 → kept in the tray unlooked-up (same reading again
→ ×2) and retried after the next successful scan and when Review opens; not found then → taken out
with a message. The result pill over the camera hides after 5 s (`hiddenSeq` saved, so it doesn't
reappear after a visit to search). Tapping the camera picture = scan now (name-only readings never stabilise; tapping
while only the card just added is in view says so). Tap a tray tile → pick version / remove.
Review (`ScanReviewScreen`): condition and binder for all (new rows inherit the binder, and the
condition if all rows share one), per row variant / condition / −+ (− at 1 removes, with Undo) /
price paid, "split one off" when ×2+. "Add" (`addAll`, one transaction, oldest first) adds picked
rows via `addMatch` (merge rule applies), sends unpicked rows to `pending_scans` as READY with their
candidates and unlooked-up rows as PENDING (one entry per copy), empties the tray, closes the scan
screens and the shell shows "Added N cards" (`AppMessages`). "Search instead" removes the row and
opens search with name + number (`SearchRoute(query)`, searched straight away).
Pending scans: resolved by `ResolvePendingScansWorker`, then picked under Collection → Waiting
(`MatchPicker`).

Data model (Room, schema JSON exported to `app/schemas/`):
- `cards`: one row per printing (TCGdex id, e.g. `sv03.5-025`, as PK), plus denormalised
  latest price and `price_updated_at`.
- `collection_items`: owned copies (card_id, quantity, condition,
  purchase price, date_added).
- `price_history`: one row per card/source/day (unique index). Upsert is done as
  read-then-write in a transaction: `ON CONFLICT DO UPDATE` needs SQLite 3.24 but API 26
  ships 3.18.
- `sets` (v2): TCGdex set list + lazily fetched code/series/release date.
- `pending_scans` (v2): scans waiting for network or for the user's pick.
- `pre_grades` outline check (v10): views compared / agreeing per side, see the outline check under Status.
- `pre_grades` background analysis (v11): `status` READY/ANALYSING/FAILED (enum as text, default READY),
  `seen` (NEW badge), `analysis_done/total`, `analysis_started_at`. Only READY rows go into backups;
  restore replaces READY rows only (`deleteFinished`).
- `pre_grades.surface` (v12): the surface check's possible marks per side as JSON (`StoredSurface`: frames checked,
  marks in mm, a base64 63×88 one-mm grid of what wasn't checked, crop count); crops are `surface-<side>-<mark>-<n>.jpg`
  in the image folder (inside the 1 MB budget: written first, pictures get the rest). Answers live in `user_edits`
  (`StoredUserEdits.surface`: FLAW with type/severity, NOT_A_FLAW, UNSURE). Null = check not run (older rows).
  Backup v7 carries it (crops stay on the phone).
- `pre_grades` card link (v13): `link_status` (`CardLinkStatus`: WAITING, FOUND, CHOSEN, PICK, NOT_FOUND, UNREAD;
  null = older rows or link removed), what was read (`link_number/total/name`), `link_candidates` (ids, owned first)
  and `collection_item_id` (which copy; FK SET NULL). A pre-graded copy keeps its own row: `findMergeTarget` /
  `findIdentical` skip copies a pre-grade points at, `increment` on one adds a new row, moving one never merges it.
  Backup v8 carries the link and the copy (`BackupPreGrade.copyId`, `link`).
- `card_variants.cardmarket_product_id` / `tcgplayer_product_id` (v20): each printing's marketplace product numbers
  (TCGdex `thirdParty`, else the pricing block's `idProduct`/`productId`), filled by the next price refresh; not in
  backups. The card page's Prices card (`PricesCard`, `priceBlocks`, mockup A approved Dec 2026) lists each printing's
  Cardmarket trend and TCGplayer market price, a tap opening the listing (`PriceLinks`; Cardmarket's address needs its
  game folder, tried on the owner's phone).
- `reprint_pictures` + `cards`/`set_cards.stand_in_picture` (v21, owner Dec 9): Classic Collection reprints TCGdex has
  no picture of (all of 30th-c, Dec 2026) show their original printing's TCGdex picture, found once per card by
  `ReprintPictures` (the name's first word by the same artist, names compared by letters only since older sets write
  "Name-EX", else same name and HP; 28 of the 30th's 30 found (a two-part card and one whose artist differs don't); `ClassicReprints.sameCard`, else same HP and
  attack names; ≤8 detail requests, 300 ms apart) when a classic set's page or the card's page opens. Shown after
  TCGdex's own and the user's own picture; while shown, the name reads "Name (reprint)" (`CardEntity.displayName`,
  `reprintName`) and the card page says "Original printing's picture" with "Add yours". Not in backups.
- `cards.own_picture` (v15): the user's own picture where TCGdex has none (see Card pictures under Status).
- `set_cards` (v16): each set's card list from TCGdex (`sets/{id}` → `cards`: id, number, name, picture, order), for set
  progress; `sets.cards_fetched_at` says when it was loaded (refreshed weekly). Not in backups (reloaded on demand).
- `language` on `collection_items`, `scan_batch`, `pending_scans` (v22, `CardLanguage` name, default ENGLISH) and `card_names`
  (v22: a card's name per language; "" = not listed in it, so not asked again). Backup v14 carries both; the CSV has a
  language column (last).
- `trade_offers` / `trade_wants` (v17): the trade sheet. Offers = a copy row (`collection_item_id` PK, FK CASCADE) and
  how many of it; wants keep their own name/set code/number/picture (from search or a card page; `variant_id` "" = any
  version), so a card found online needn't be stored. Backup v11 carries both (offers by copy id); restoring a backup
  from before v11 keeps the phone's wants.
- `scan_batch` (v9): the scan tray, not in backups. Reading (number/total/name), `candidate_ids`
  (null = not looked up), `card_id` (null = version not picked), variant/quantity/condition/price
  paid/binder (FK SET NULL).
- `card_variants` (v3): printing variants per card (PK card_id + TCGdex variantId: the id
  repeats across cards), each with its own Cardmarket EUR / TCGplayer USD price.
  `collection_items.variant_id` and `price_history.variant_id` are "" for pre-v3 rows,
  which fall back to the card-level price. Value = each copy at its variant's price.
  Variant labels are built from API identifiers (`TcgdexVariants.label`); never hard-code
  pattern/stamp names. Price rules per variant are documented in `TcgdexVariants`. TCGdex's stand-in for a new
  set's printings (`variantId` "generated", no prices; Delta Reign, Dec 2026) is left out
  (`TcgdexVariants.PLACEHOLDER_ID`): such a card uses the card-level price like one without printing details, and
  `CardCache.store` drops a stored placeholder row and moves its copies to "" (tray rows to null).
- Adding a copy merges into an existing one with the same card + variant + condition + language when
  the new price paid is empty or identical (`CollectionDao.findMergeTarget`).
- `binders` (v5) + `collection_items.binder_id` (null = Unsorted, FK ON DELETE SET NULL:
  deleting a binder never deletes cards). Binder colours are keys into a fixed,
  theme-independent palette (`BinderColors`); dots always have an outline and the name
  next to them. Merging happens only within one binder; `moveCopies` splits a row when
  moving some copies and merges into an identical row (incl. price paid) in the target.
  `binders.cover_card_id` (v19, backup v13): the card shown on the binder's tile; null = automatic
  (`BinderCovers`: the binder's most valuable card in EUR, newest on a tie; a chosen card that left the binder falls
  back to automatic).
- Schema changes: bump the version, add a migration, extend `MigrationTest`. Exported
  schemas are also added to debug assets so Robolectric migration tests can read them.
- Money is stored as `Long` cents plus a currency code; never floating point.

Look (whole-app refresh, mockup approved Nov 2026): quiet chrome, one accent. Inter everywhere (weights 400–600,
no extra letter spacing; Inter's "tnum" widens hyphens, so it's off), `TextStyle.mono()` for prices, collector numbers, grades and measurements.
Shapes: `ControlShape` (10 dp) for buttons, search box, chips and segmented controls; `CardShape` 12; Material
shapes 8/10/12/16. Prices and links are text/muted colours, not the accent; the accent is for the primary button,
the active tab and the slab label. Signature: `GradeSlab` (a framed strip with "Est." and the range in figures, accent
frame for the latest/chosen result) wherever a grade range shows; the result page's estimate card is a large slab.
Lists are flat rows with hairlines (Your data, Sets), selection = a step lighter surface; Collection, Binders and
Grades are grids of pictures (mockup approved Dec 2026). "New" results get
`NewMark` (dot + "New"). Settings themes are a 3-column grid of `ThemeTile`s (a small card in the theme's colours;
a moon icon = dark only); the mockup's separate live preview was left out because the whole app repaints on a pick.
Logo "Open slab" (owner's pick from the logo canvas): a card stepping out of a grading case. Home-screen icon is fixed
(blue tile, white lines, orange label strip: `ic_launcher_*`, `brand_*` colours; the splash shows it on its blue tile);
the monochrome layer feeds Android 13+ themed icons. In the app `SlablessLogo` draws it in the theme's colours (text
lines, accent strip). Icons that swap with the theme were ruled out (launchers restart the app / drop shortcuts).
Floating bottom bar (mockup approved Dec 2026, "Option B" over a tinted-glass option): `FloatingNavBar`, a 68 dp bar
with 22 dp corners, 16 dp in from the sides and 12 dp above Android's navigation area, of clear frosted glass (no theme
tint: white-ish on light themes, smoky grey on dark ones, bright rim). Only the open tab has colour: a block in
`primary` with icon and label in `onPrimary`; the others use `text` (muted grey wasn't readable on glass). The screen
scrolls on under it: the shell's NavHost is the Haze source and the bar blurs it (Android 12+; older phones get a
more solid frost, no blur). The frost never drops below ~55% white / ~65% dark so labels keep 4.5:1 over anything.
Screens under the bar (the four tabs, Sets, Binders) add `LocalBottomBarSpace` as bottom content padding so their
last item scrolls fully above it; the snackbar sits above the bar.
Launch animation (Android 12+): the splash plays `splash_logo_animated.xml` (an animated vector: the case starts centred
with the card in it for 400 ms, then the card pops out to the logo's 14° with an overshoot while the case slides 4
units left to its logo place, both in 450 ms; `values-v31/themes.xml`). `MainActivity` keeps
the splash up until the theme is loaded and, on a fresh start on 12+, `SPLASH_POP_MS` (850 ms) has passed, so the move
isn't cut off. Older phones get the backported splash, which can't animate: they show the still logo.

Fun-theme gating goes through `ThemeEntitlements` (everything unlocked
today).

## Status
- Phase 1 (foundation, themes, Room schema, Home), Phase 2 (scan), collection editing and
  Phase 3 (prices) are done.
- Prices: `PriceRefreshWorker` (daily periodic WorkManager job, network + battery not low)
  and pull-to-refresh on Collection call `PriceRefreshRepository.refreshStale()`: owned
  cards checked >= 24 h ago, oldest first, one request at a time (400 ms apart, max 400
  per run), via `CardCache` (shared with scanning). History is written for owned variants
  only. Offline/5xx stops the run (worker retries with backoff); 404 marks the card checked.
- The card page shows a 30/90-day Cardmarket chart (`PriceChart`, plain Canvas, one line
  per owned variant) and Cardmarket 7-/30-day averages in the ⋮ sheet (`card_variants`, v4).
- Phase 4 (pre-grade) in progress. 4a done: Grades tab → record a tilt video per side
  (front, optional back; CameraX VideoCapture, no audio, torch on) to `cacheDir/scan_*.mp4`
  → `VideoFrames` (~6 fps, ≤1280 px) → `SideAnalyzer` (sharpest flattened views) →
  centering per side → `pre_grades` (v6, border widths in hundredths of a mm) + JPEGs under
  1 MB in `filesDir/pregrades/<imageKey>`. Video deleted in `PreGradeAnalyzer`'s finally;
  stale `scan_*.mp4` removed at app start. Result screen draws the measured border lines.
  `CardDetector` finds edges per colour channel (dark-blue backs on dark mats differ in colour
  only), checks the real (perspective-corrected, phone focal range) 63:88 ratio, counts
  only edges running across a side, ranks Hough lines by length × colour contrast across them
  (merging only lines of the same angle), joins the ends of the clearest parallel pairs to
  recover broken foil sides, always keeps the outermost clear lines (text rows can be stronger), and pushes sides out from the inner frame / art window / face edge to the card's
  edge (`isCardEdge`: calm band, or table colour beyond and card inside (Lab), compared along the side so
  glare spoils only part; pattern lines that run past the corners are rejected). Busy full-art holo cards
  (card-videos25: card found in 14 of 55 frames, though whole and sharp in most; the art plus a pebbled mat gave
  1,500 Hough segments and the sides lost out) get two more candidate sources: the two strongest perpendicular
  direction PAIRS besides the two strongest directions, and colour-mask outlines (`maskCandidates`: table = the
  up-to-3 main colours in the picture's outer 4% (k-means, each ≥12% of it, within 1.3× its 95th-percentile
  spread), card = the largest other patch's hull, at ≤640 px) snapped onto edges (`snapSides`: each side moved up
  to 4% of the diagonal, then each end ±8 px) before the usual checks. card-videos25 front 12 → 27–29 frames with
  the card, outlines agreeing 8 → 12 of 12; c16–c24 and wooden-table c8/c12/c14 equal or more frames, agreement
  equal or better (c22 front 5 → 4, flagged either way); ~15% more time per side. Centering is
  per side the consensus of all 12 kept frames (`CenteringMeasurer.consensus`: largest group of
  readings within ±0.2 mm, its mean; a faint border/art boundary missed in half the frames — silver
  holo border next to a light name bar — no longer drags it off as a median did) (border end = first colour change above a threshold set by
  how calm the border is: 12–22 ΔE, found on profiles averaged over 3 mm pieces of each side, so
  ~1 mm holo sparkle specks don't end the border early: card-videos15 60/40 front read as 50/50); the picture is the sharpest frame that agrees. Video is 4K
  where available, frames ≤1920 px (card found on a ≤1280 px copy, warped from full size).
  Tilt guidance (mockup approved): `TiltSensor` (gravity sensor, else a smoothed accelerometer, ~50 Hz, no
  permission) feeds `TiltGuide` (pure): lean = how far the screen's normal has swung from where it was at Record,
  toward the screen's right/top (remapped for screen rotation); 8 `TiltDirection`s (diagonals too, because a scratch
  only shines when the light crosses it at the right angle), each filled at ≥10° within 22.5° of it for 3 readings in
  a row. The recording screen shows `TiltDialPanel` (8 segments, next one dashed, a dot for the lean, inner ring =
  10°), the prompt names the nearest missing direction ("Last one: …", "Got every direction"), a tick per direction,
  and recording stops when all 8 are done (plus card/edges where the camera live check also runs), never before
  `MIN_GUIDED_MS` (6 s), at most 30 s. Works at 4K (no camera stream). Phones without the sensor keep the live
  check's own tilts or the fixed 10 s. Plans (`TiltPlan`): FULL_CARD 8 directions at 10°, too far past 25°;
  CLOSE_UP (mockup approved; owner had been tilting too far) 4 directions at 3°, too far past 8° (at 2× zoom a few
  degrees moves the corner across the frame; first guesses, debug builds log close-up tilt as `<video>_motion.csv`,
  moved with the video to the analysis folder and kept with the debug copy). Too far (1° hysteresis): orange ring
  and dot (`TOO_FAR_COLOR`), prompt "Too far: tilt back a little" with an orange border, a double buzz
  (`tooFarBuzz`, once per excursion). Close-ups move on by themselves once all 4 are done (`CLOSEUP_MIN_MS` 3 s,
  `CLOSEUP_MAX_MS` 8 s; without the sensor the fixed 5 s). Owner's recordings with the 4-side prompts leaned 12–24° toward the sides
  and 0–12° toward the diagonals.
  Recording stops by itself when enough is captured: `LiveCoverageAnalyzer` (CameraX
  ImageAnalysis, ~640×480 RGBA, latest frame only; at 1280×720 CameraX lowered the video to 720p on
  the owner's S24/S26 Ultra. After binding, `TiltCameraPreview` checks the video resolution CameraX
  picked; below 1080p on a phone that can record 1080p/4K it re-binds without the live check →
  fixed-length recording) runs the detector at ≤960 px and feeds
  `CoverageTracker` (card in 15 frames, each edge clearly seen 4×, tilted toward each side 2×;
  tilt = relative length difference of opposite sides, ≥ 0.06 away from the median of the
  recording so far, because phones are rarely held exactly parallel). Max 30 s, "Stop" ends early;
  phones that can't bind the extra stream fall back to a fixed 10 s. After recording,
  `VideoDecoder` (MediaCodec, decodes the video once in order; only kept frames are converted)
  feeds 3 analysis threads (`SideAnalyzer.offer` is thread-safe); at most 60 frames per video.
  `VideoFrames` (MediaMetadataRetriever, one seek per frame, slow) is the fallback.
  Background analysis (mockups approved): the full-card videos are still analysed in the flow (card
  found, centering, picture: needed to guide the close-ups); a detailed check's close-ups are no longer
  analysed in the ViewModel. At the end the flow calls `saveForAnalysis` (row ANALYSING, no estimate, close-up
  videos moved from cacheDir to `filesDir/pregrade-videos/<imageKey>/`, keeping their `scan_<time>_<side>_q<n>.mp4`
  names (debug copies are named after them; the start-up clean-up only looks in cacheDir)) and `PreGradeAnalysisQueue.enqueue` → `PreGradeAnalysisWorker`
  (WorkManager, unique per id, KEEP): foreground service with an ongoing notification (type
  mediaProcessing, Android 15+ only (`PreGradeNotifications.runsAsForegroundService`; older versions have no
  fitting type, dataSync was dropped for Play review, so there it is plain work with no ongoing notification);
  may be refused when started from the background, then it runs as plain work), close-ups one at a time (4K frames) via `CloseUpAnalyzer.analyze(video, quarter,
  centering, picture file)` (the side's saved m80 picture for print matching; the analyzer no longer
  deletes the video), progress written to the row, then `finishAnalysis` (findings, estimate, seen=false,
  videos deleted) and a "ready" notification (estimate + top reason; not while `PreGradeNotifications.watching`
  has the id, i.e. its progress screen is open). Failures: retried (30 s backoff) up to 3 attempts, then
  FAILED + "couldn't finish" notification, videos kept; Try again = `startAnalysis` + enqueue; after 2 days
  `expireFailed` (app start) deletes the videos and keeps the row as detailed-with-no-close-ups. App start
  also re-queues ANALYSING rows. Screens: `PreGradeAnalysingScreen` (route `PreGradeAnalysingRoute`; Done →
  Grades, Stay and watch, opens the result itself when READY, Try again/Delete when FAILED), Grades tiles
  (`GradeTile`, 2 per row, mockup approved Dec 2026: the saved front picture with the `GradeSlab` in its corner,
  accent frame on the latest; name + NEW, date, kind of check) "Analysing…" over the picture (close-ups done, minutes
  left from time per close-up so far) / "Couldn't finish" faded with Try again (Delete on the screen it opens). Opening a result marks it seen and clears its notification. Notification taps open
  `MainActivity` (singleTop, extra `PRE_GRADE_ID`) → shell → analysing route (→ result if done).
  Notification permission (Android 13+): asked once with `NotificationAskSheet` when Detailed check is first
  switched on (DataStore `notifications_asked`), then Android's prompt; "Not now" → results under Grades.
  Play Console will need the foreground-service type declaration (mediaProcessing).
  Debug builds keep copies of the last 12 tilt videos (`DebugVideos`) in
  `Android/data/app.slabless/files/debug-videos/` (`scan_<time>_<side>.mp4`, plus a `.txt` note
  starting with the phone model, the video's real size/fps/length and the camera set-up
  (`DebugVideos.recordingHeader`, `cameraSetup`), then decoder, frame counts, timing, centering and its per-frame readings, plus `_w0-2.jpg`, the
  flattened views centering was read from) for tuning on real footage; release builds keep none. Debug full-card
  recordings also log the phone's rotation (`MotionLog`: game rotation vector + gyroscope at 200 Hz, the most
  allowed without the high-sampling-rate permission, sensor clock, CameraX's Start event time) to
  `<video>_motion.csv`, kept with the copy, deleted with the video and by the start-up clean-up. Debug builds
  also have Settings → Debug → "Pre-grade video for analysis" (DataStore `debug_analysis_video`, default on;
  release builds always use the phone's usual video): `setVideoStabilizationEnabled(false)` and
  `setTargetVideoEncodingBitRate(150 Mbit/s)` (usual 4K ≈ 60), for comparing recordings both ways; the note's
  camera line says which, and the video line gives the real bitrate. Saved pictures are framed: card + 8 mm margin in `front-m80.jpg` (margin in the name; older
  `front-framed.jpg` = 4 mm, `front.jpg` = none), up to 1100 px.
  "Adjust lines" (`PreGradeAdjustScreen`, `EdgeLines`) lets the user drag/nudge the 4 edge and
  4 border lines; moving an edge re-crops the picture (`ResultImages.recrop`).
  Result screen also shows TAG-report-style Corners (12 mm crops) and Edges (strips with 3 mm
  of table, left/right turned so the edge is on top), cut from the saved picture at display
  time (`ReportCrops`, `CornersAndEdges.kt`); no scores yet. "Detailed check" switch (front
  Ready screen) adds 4 guided 5 s quarter close-ups after each side (`CloseUpReady/Recording`
  states, `QuarterGuide`, 2× zoom from the usual distance because phones can't focus closer
  than ~10 cm, 4K without the live-check stream, files `scan_<time>_<side>_q<1-4>.mp4`); each is
  analysed in the background by `CloseUpAnalyzer` (decoded at 4K, ~16 frames spread over the clip, lined up with
  `CloseUpRegistration` using the side's border widths, then `FlawMapper`; saving waits for these
  jobs). Marks are saved with the pre-grade (`pre_grades.close_ups`, v7, JSON `StoredCloseUps`) and
  written to the debug note. Agreed 4b plan: optional guided
  close-ups of the 4 quarters per side (live check, auto-stop), registered to the full card;
  grades on the 1–10 scale everywhere (owner's choice: the point is deciding whether a card
  is worth grading): each corner and edge gets a 1–10 sub-grade, then category sub-grades
  Centering / Corners / Edges / Surface (worst spot dominates; centering from the usual
  front ~55/45 → 10, ~60/40 → 9 rules, back looser), then an overall whole-number range
  ("8–9") set mostly by the weakest category, wider when confidence is lower (quick check
  vs detailed), with "what's holding it back" and the estimate-only warning. The app never advises
  whether a card is worth grading (owner's decision): it shows the estimate and its
  reasons, and the user decides. Agreed result-page layout (mockup approved): warning →
  card → estimated grade (range, most likely, 1–10 scale, confidence, "what's holding it
  back") → Sub-grades (4 tiles) → Centering → Corners → Edges → Surface → Findings (each
  with close-up and "Not a flaw") → linked card. Sub-grade tiles and "holding it back"
  lines jump to their section/finding; sections with nothing flagged fold to one line;
  Findings always shown.
  Print matching (`CloseUpMatcher`): each close-up frame is placed on the card by its print — SIFT at
  960 px long side (480 if that fails) against the side's saved glare-free picture (10 px/mm; the flow
  passes each close-up job its own clone, the analyzer releases it), features only from the part of the
  card the quarter can show, RANSAC homography, scored by correlation over the covered card (≥0.45, else
  no placement). No ECC refine: it cost ~2 s/frame and the edges give the precision. The placement is a
  hint to `CloseUpRegistration.locate`: of the edge pairs that pass its tests, the one nearest the print's
  corner (≤1.5 mm, ≤4°) wins instead of the outermost; none near it → the print's own placement
  (`Located.fromPrint`). No picture or no match → edges alone, as before. On all 72 recorded close-ups:
  923 → 1047 frames lined up, failed close-ups 1 → 0 (card-videos17 back bottom-right now analysed; it
  finds the white spot there), edge-found corners sit 0.1–0.5 mm (median) from the print's. The old rule
  had taken a wood grain line ~7 mm above the card for card-videos12's top edge (top close-ups mostly
  read wood, so "clean 9–10" was partly wood). The print's placement is relative to the saved picture's
  outline, so where that outline is off (wooden-table fronts) print-only frames inherit it. ~130 ms per
  frame on a PC.
  Close-up analysis: `CloseUpRegistration` (scans walk in from the frame's outer sides and record up to
  3 lasting colour changes each (table's own edge, card edge, border end); table variation = median of
  12 small patches along the outer sides; up to 5 candidate lines per edge (angle sweep ±25°, 4 px
  bins, deduped by position mid-frame), then the outermost pair that fits a card: square within 5°
  (tilted phone at 2× zoom shows ~4°), corner 5–45% in from the frame's sides (guide aims ~15–30%),
  a clear change across each edge (≥15 Lab), and the same table outside both (≤65: table edge →
  floor read 68–154). Fixed card-videos14's bottom-left close-ups (0 → 14 frames: the table's edge
  was taken for the card's) and card-videos12 back q4 (locked onto the table). Comparing colours
  just inside both edges, border widths behind them, or card just inside the corner all broke real
  close-ups (glare/holo/full-art borders, silver foil reflects the table, yellow cards on wood).
  Known gap: a table edge parallel to the card with a floor close to the table's colour. Frames kept
  (`agreeing`): with ≥3 frames placed by the print (`Located.byPrint`), those, wherever the corner sits (the
  close-up tilt dial rocks the phone: the corner moves up to ~20% of the frame; video1, Nov 30, S26: every corner
  of both sides was "–" because only 2–5 of 9–11 frames sat within 4% of each other, though all were within 0.3 mm
  of the print's corner; now 13–16 of ~16). Without the print: the largest group within 4% of the frame and 2° of
  one frame (not distance from the median: frames from the start/end, phone still moving, pulled it off). On card-videos8–15: 0 of 56
  close-ups fail (was 2), 740 frames lined up (was 709), estimates within ±1 (damaged c8 6–7 → 7–8); scale = border width in px (colour profile averaged along the edge, first strong
  step, so holo sparkle averages out) ÷ the width measured on the full-card video, ONE scale per
  close-up = median of all plausible readings (25–110 px/mm at 4K; was 35, video1 read 29–38 and the front lost
  its scale), or with fewer than 4 the median of the print match's scales; frames flattened to 30 px/mm
  with the corner at 2 mm, other corners mirrored into the same view). Two passes over the video
  (measure, then flatten) so 4K frames are never all in memory.
  `FlawMapper` (in the app, JVM-tested) takes those flattened frames and finds marks in the border
  band: per-frame top-hat, per-frame glare masks (wide blur, so small white chips aren't glare),
  per-pixel stacks from glare-free frames only (median = PERSISTENT marks, robust high − median =
  ANGLE marks), band ends 0.3 mm short of the measured border width, long runs along each edge
  removed, local normalisation, then rules: band-deep marks beside glare, or band-deep and ≥3 mm
  along the edge, are grain unless compact at the corner; ANGLE marks must be scratch-shaped;
  PERSISTENT marks running along the edge (≥2.5 mm, ≥3× longer than deep) without touching it are
  print (copyright line), since print doesn't change with tilt; small corner marks (<0.8 mm²)
  lying ≥60% on the rounded corner's rim (outer 0.8 mm of a 3 mm radius) are the cut edge's sheen;
  band-deep means ≥70% of the band; beside glare a mark needs ≥1 mm². "At the corner" = starts within
  1.5 mm of both edges, or on the rounded corner (within 1.5 mm of one edge and 3.5 mm of the other) when
  not band-deep (card-videos16 back: a white fleck 2 mm along, beside glare, was dropped as grain; c8–c15 unchanged). The square band's corner holds a
  little table outside the card's rounded corner (radius ~3.5 mm on all test cards, not 3): pixels
  there whose median colour matches the table (sampled 0.3–1.5 mm outside both edges, within 1.2× its
  85th-percentile spread, ≥8 ΔE) are left out (a pebbled red mat made a ~2 mm² "mark" at clean
  corners); worn/bent tips past the curve are white, not table-coloured, so they stay (c8/c14 corner
  whitening still found). Per frame, pixels within the top-hat's reach of the frame's uncovered
  (black) part don't count. Checked on card-videos8–15: clean c12/c13 8–9 → 9–10, c15 7–8 → 8–9,
  damaged c8 6–7 and c14 unchanged. Holo foil: an ANGLE mark whose light stays coloured when lit
  (chroma ≥25 in its brightest glare-free frame and ≥ its usual chroma −5) is foil or ink catching the
  light, not a scratch (a scratch reflects the torch white): removed card-videos12's 11 mm² "mark" on its
  holo confetti border and card-videos13's sheen. Printed text in a foil border (video1–3: the copyright line on a silver border, an ANGLE "scratch"
  17–21 mm long ~1 mm in from the bottom edge, which would have cost that edge ~3–4 points): an ANGLE mark shaped like
  a line along the edge, not touching it, with steady detail under it (`printDetail`: mean steady top-hat over its box,
  ≥3 band spreads above the band's usual; text 4.5–10.4, plain-border marks 1.3–1.6) is print, since a scratch on plain
  border hardly shows in the steady picture. A scratch running along printed text would be missed. With print matching + this rule: c8 7–8, c10/c13/c16/c17
  9–10, c14/c15 8–9 (unchanged); c12 9–10 → 8–9 (small persistent marks on the confetti border), c9 8–9 →
  7–8 (speckle marks on its glary back, now that more frames line up). Persistent holo/speckle marks are
  still task #29 (a colour rule there risks whitening on blue backs). Known: a sparkly holo border lit by the torch's hotspot in every
  frame can still read as a persistent mark (c15 front, 2.6 mm²). Checked against a clean
  card (card-video9: back 7 false marks → 4 tiny ones). Areas
  glared in nearly every frame are reported as unchecked. On the damaged test card (back) it finds
  the chip, fold whitening, both corner scratches and right-edge marks, with no left-edge false marks.
  `FlawMark.contrast` = mean of the mark above the band's median in MADs (threshold 8); long (≥5 mm)
  faint (<18) strips along an edge are dropped as grain.
  Wide whitening (Dec 2026, owner: a card's corners had big white spots, all graded 10): the 0.5 mm top-hat sees
  nothing of a patch wider than itself (synthetic 2 mm chip, 0.6 mm-deep worn tip, 6 × 0.7 mm edge strip: no
  candidate at all). A second steady map (`lighterThanBorder`) = each pixel's median brightness over glare-free frames
  minus the border's usual brightness at the same depth in from the outline (rounded corner included), one profile
  per edge; same rules as the fine map, plus the mark must come within `EDGE_TOUCH_MM` of the outline, measured from
  the rounded corner's curve there (`shallowest`; a label's light end in the border isn't wear, a fleck 0.4 mm in from
  the curve is a chip); a fine mark it overlaps counts once. A 2.5 mm top-hat was tried first and dropped:
  the flattened view shows only 2 mm of table, so on a light table the cut edge itself read as a mark. The rim rule
  still applies (clean corners' rims read 0.3–0.54 mm² here), so a tip sliver under 0.8 mm² isn't flagged. On the
  20 clean video1–4 close-ups every corner/edge grade is unchanged. Checked on the owner's worn card (video5, Dec 5,
  S24 Ultra, blue back on a dark mat): back corners 10 / 9 / 8 / 7 (top-left washed out by glare; the other three show
  white chips, the bottom-right one ~1.5 mm²), where they had been 9–10; its silver-bordered front shows no whitening
  and stays 10. `FlawMapper.onMap` (tests only) hands out each map for looking at. Small chips (video6, Dec 5, same card on a red mat): the bottom-left
  fleck read 0.21 mm² there (≈0.1–0.18 by eye in the median; video5's 1.34 had joined something beside it), under the
  0.25 mm² minimum and on the rim. A white-map spot at the corner of ≥0.1 mm², contrast ≥40, starting ≥0.1 mm inside
  the curve (`FLECK_*`; the rim's sheen straddles the curve, and no clean white spot starting inside it reached 20) is
  kept, and `GradeEstimator.severity` gives any mark of contrast ≥40 and ≥0.1 mm² at least 0.8 (one point: no kept mark
  on the clean close-ups reached 25). Back corners now 10 / 10 / 9 / 7 on video6; the other 30 close-ups unchanged.
  Crease lines (`CreaseFinder`, called at the end of `FlawMapper.map`, mark kind CREASE): a folded corner leaves a
  thin line from the cut edge across the border into the face; FlawMapper only saw it in broken specks. Per border
  band (top, then the side one transposed; table beyond the cut edge replaced by the card's first row so wood grain
  doesn't run in), each frame gets a 1.5 mm line filter at 12 angles; every straight crossing (0.3 mm in to the
  border's end ≤2.5 mm, 25°–155°, from 5.5 mm along, past the rounded corner) is a hit in a frame when ≥80% of it
  and ≥70% of its outer 1 mm are ≥6 typical spreads above the band's usual line strength (print rarely reaches the
  cut edge); a crease is a crossing seen in most frames (±0.5 mm, ±10°), ≥0.5 above what chance gives at that
  frame's hit rate (sparkle and glary pebbled backs hit everywhere). Graded as a light crease (6, like a hand-added
  one; depth can't be told), for the corner when it crosses within 15 mm of it, else for the edge; reasons say
  "a crease line across the border (N mm from the corner)". On all 80 close-ups of card-videos8–17, 23, 24: found
  on the folded corner of card-videos23's card and of card-videos24's (also in that card's card-videos8 and 14
  close-ups, so it was there then), nothing else. ~3 s per close-up on a PC.
  Scoring: `GradeEstimator` (pure Kotlin, tested) turns centering + close-up marks into 1–10
  corner/edge grades (marks starting within 4 mm of both edges = corner, else the nearer edge;
  by worst mark's severity = area × min(contrast, 40)/20 (stored marks without contrast count as
  area), ANGLE ×0.6; severity < 0.8 costs nothing; ≥3 marks of severity ≥0.8 on an edge −1).
  Validated on 5 cards (card-videos8 damaged → 6–7; clean card-video9/10/12/13 → 8–10), categories (worst spot;
  Surface: 9 once the surface check ran (`GradeEstimator.SURFACE_CHECKED`; a phone video can't rule out shallow
  dents, owner chose a grade over "–"), lowered by confirmed marks and hand-added surface flaws; null for rows
  without the check unless hand flaws; when 9 is the weakest, a reason says why), overall likely = weakest (+1 only when the mean of the
  others is ≥1.5 higher), range likely..likely+1 with close-ups, quick check (no close-ups) LOW
  confidence, likely ≤9 and range likely−2..likely; reasons sorted worst first (with the spot they
  are about). The estimate is recomputed from stored centering + marks whenever shown
  (`estimateOf`), and `grade_low/high/likely` are refreshed on save, "Adjust lines" and restore
  (`withEstimate`) for lists/Home. Backup format v4 carries the marks.
  Zoomable pictures (mockup approved): tapping a centering picture ("Tap to zoom" badge), a Corners/Edges crop or
  a Surface picture opens `PictureViewer` in a full-screen `Dialog` (`ZoomTarget`: side, focus rect, zoom, rings):
  the saved side picture on black, pinch/double-tap up to `MAX_ZOOM` 5× (the picture is ~10 px/mm), drag; the
  measured lines drawn thin at any zoom (switchable), corner chips (`CORNER_ZOOM` 3.5×; edge strips open at 2×),
  surface marks ringed. Pan/zoom maths is pure (`ViewerTransform`: pinch keeps the point under the fingers, the
  picture stays within the area between the top bar and bottom panel). Back/Close returns to the page.
  Result page (`PreGradeResultContent`, scrolling Column so anchors work): warning → name/date →
  estimate card (range, most likely, confidence; why a corner or edge is below 10
  is said under its crops instead: owner, Dec 11) → 4 sub-grade
  tiles (tap = jump) → Centering (per side, grade, Adjust lines) → Corners/Edges (crops with grades;
  fold to one line when nothing flagged) → Surface (`SurfaceSection`, below) → Findings (crop of the saved
  picture around each flagged corner/edge mark, `GradeEstimator.markInPicture`). After a detailed
  check, corners whose close-up couldn't be lined up show "–" with a note. While Surface has no
  grade (no surface check) the estimate card says it covers centering, corners and edges only.
  Hand edits (`pre_grades.user_edits`, v8, JSON `StoredUserEdits`; backup v5): "Add a flaw"
  (`AddFlawScreen`: tap the spot on the side picture, type scratch/dent/crease or bend/whitening or
  chip, light/clear) → `UserFlaw` placed by `UserFlaws.place` (≤4 mm from two edges = corner, ≤3 mm
  from one = edge, else surface), graded by `UserFlaws.grade` (crease 6/4, dent 7/5, scratch 8/6,
  whitening 9/7), lower of that and what was measured; surface flaws give Surface its grade (≥3 −1);
  "Not a flaw" on a finding stores a `DismissedMark` (face, close-up corner, mark position ±0.15 mm)
  that `GradeEstimator.estimate(..., dismissed)` leaves out; both undoable on the result page.
  Automatic surface detection (tried on close-ups, card-videos14): a light-catching scratch on a holo
  front was found; scratches on the matte back look like printed lines at every tilt and aren't
  separable from the design without a reference picture (not allowed). The full-card surface check
  below replaced this.
  While the user has to say which card it is (`CardLinkStatus.needsCard`: PICK, NOT_FOUND, UNREAD) the Card section sits
  above the estimate instead of at the end (owner, Dec 11), says why it matters while the front's views are kept
  (`centeringWaitsForCard`), and the Grades tile says "Pick your card".
  Card link (mockup approved; owner: link straight away when one card fits, and to your only copy): while the
  rest is recorded, `MlKitCardTextReader` (`CardTextReader`, faked in tests) runs ML Kit on the front's
  glare-free view enlarged 2× (digits are ~13 px at 10 px/mm), then the next 2 views, then the first upside down,
  through the scanner's `CardTextAnalyzer.toReading`. After saving, `PreGradeCardLinker.attachReading` stores it
  (nothing read = UNREAD) and `LinkPreGradeCardsWorker` (WorkManager, network required, APPEND_OR_REPLACE; also
  queued at app start while any is WAITING) looks it up with the scan's `CardLookup`: one card, or one whose
  name matches what was read (≥0.85 and 0.15 ahead of the next, `pickOne`), or the only one with both the read name
  (≥0.85) and number (`pickByNameAndNumber`) → FOUND (a lone card the read name
  contradicts, < 0.5, goes to PICK instead); several → PICK (owned first, then the read number); none →
  NOT_FOUND. Linking picks the copy when you own exactly one. Started from a card page ("Pre-grade it again",
  `PreGradeFlowRoute(cardId)`) the card is linked as CHOSEN and nothing is read. Result page: Card section at the
  end (`CardLinkSection`: linked card with Open card page / Change, Add to collection when not owned, "Which copy?"
  → `CopyChoices` sheet when you own 2+ (picking a ×2 row splits one off, `chooseCopy`); PICK list; WAITING /
  UNREAD / NOT_FOUND with Find the card); `LinkCardScreen` (route `LinkCardRoute(id, query)`, the app's search
  filled in with what was read; a found card is fetched via `ensureFresh` before linking; Remove the link). Card
  page: "Pre-grades" list (newest first, your photo, range, date, quick/detailed, which copy, "Earlier check of"
  when the copy was checked again; `CardPageViewModel.preGradesOf`) and a "Pre-graded 8–9" chip on each copy's
  row. OCR on the pre-grade picture can only be checked on a real phone.
  `EdgeRefiner` (after each warp in `SideAnalyzer.offer`): per side, colour profile across the edge
  averaged along its middle 60%, from 7.5 mm out to 4 mm in (table colour from 7.5–5.5 mm out, so
  a side 3–4 mm off — the border/art line taken for the edge — is still caught); the card starts at the outermost clear
  change (≥35% of the strongest) after which the colour stays away from the table's (a grain line
  comes back; inner border→art changes can be stronger). Sides ≥1 mm off are moved and the frame
  re-warped. Fixes table grain parallel to an edge taken for it (border read as 1.5 mm).
  Far pass (card-videos22: red playmat, stitched seam, black beyond its edge; the right side was put on the
  mat's edge ~9–11 mm out in half the frames, and the saved picture came from one of those): if the 1.2–5 mm
  just inside a side look like the table around the other sides (colour, brightness half-weighted: ≥80% within
  30, mean ≤24), clearly more than like the card's border seen on the other sides (≤0.5×), and table and border
  differ (≥20), the card's edge is the first lasting change further in (up to 15 mm) whose inside looks like
  that border. On c8–c19 nothing worse (c12 back 8→12 views agree, c17 back and c19 front 11→12); wooden-table
  borders the wood's colour don't trigger it. Corners/Edges crops of a side whose outline check failed say
  they may be off (`ReportContent.CROPS_MAY_BE_OFF`).
  Outline check (`OutlineAgreement`, in `SideAnalyzer.finish`): the views centering is read from are
  lined up with the best one by their print (SIFT inside the card, 1 mm in from the edge, half size,
  RANSAC homography); where each view's card corners land = how far its outline is from the others'.
  Largest group within 1 mm (ties → better-ranked views) is kept; views outside it are left out of
  centering. Fewer than 60% agreeing (≥6 lined up) = `OutlineCheck.unreliable`: stored per side
  (`pre_grades.front/back_outline_views/agree`, v10; backup v6), that side's centering is left out of the
  estimate (`SideInput.centeringDoubtful`; quick check with nothing else → no estimate) and the result
  page, list and share files say the edges were unclear; "Adjust lines" clears it (user confirmed).
  On the recordings: plain surfaces 92–100% agree, centering unchanged (≤0.02 mm); every recording up to
  card-videos14 was on a wooden table, where outlines sat on grain lines 3–9 mm out in many frames:
  c12 back 67% (cleaned), c8/c9/c12/c14 fronts 25–50% (flagged). Print matching lines up holo fronts
  (12/12) where ECC lost half. Synthetic tests need text-like print (`SyntheticCard.foil`): blurred
  noise gives SIFT nothing stable.
  Glare-free picture: `GlareRemover` keeps the chosen (sharpest agreeing) frame and blends a fill
  into its glare: weight ramps smoothly from 0 at the spot's usual (25th-percentile) brightness
  ×1.05 + 4 to 1 at ×1.25 + 15 (a hard cut-off left sharp-edged dark patches and white blobs when the
  torch glare sat in the same place in most frames, card-videos15 back). Fill = the other frames
  weighted by exp(−|brightness − target|/max(4, 0.06·usual)), target = the 25th percentile of the other
  frames' brightness there (not the darkest: card-videos18's holo right border got dark smears and dark
  bleed onto the face from slightly misaligned frames that were darkest there), each gain-matched to the
  reference (one exposure gain per frame from glare-free spots), so the least glared frames win and the
  fill has no seams. Frames: up to 24 views spread over the recording (`SideAnalyzer.spread`, thinned by
  halving), lined up on half-size copies: a start from the print (`PrintAlign`, shared with the outline
  check), then ECC homography, kept if its correlation is ≥ 0.8, else the print's own fit (moving holo
  glare steered ECC from "no movement" into wrong fits); frames whose corners would move > 2 mm are
  dropped; at least 6 frames (chosen included) or no fill. Non-framed inputs (tests) skip the print start.
  Print stays sharp away from glare (a full median softens it).
  Reflection-map prototype (scratchpad only, `rti_analyze.py`): every full-card frame flattened, lined
  up by ECC, per pixel the tilt at which it catches the torch (weighted by brightness above its median,
  tilt from the outline's side-length ratios) minus its smooth surroundings, printed edges masked.
  The damaged card-videos14 back's scratches show as lines the ordinary picture hides (the 20 mm one
  clearly above anything on clean backs), but fainter ones are as strong as false lines on clean
  backs (alignment residue at print edges, border edge, speckle); holo fronts lined up poorly (30/83).
  card-videos16 (S26 Ultra): even with a 640×480 analysis stream CameraX picked 720p video with the
  live check, so the fallback re-bound without it: 4K (3840×2160), fixed 10 s, no auto-stop or tilt ticks.
  Likely cause: Preview + VideoCapture + ImageAnalysis isn't a guaranteed stream combination at
  RECORD size; a live check from preview snapshots instead of an analysis stream would keep 4K.
  Found: full-card recordings up to card-videos15 were 720p (live-check stream at 1280×720 made
  CameraX lower the video; fixed, see the live check above); close-ups were 4K. Next: check new
  recordings are 4K, log motion-sensor tilt, re-record known damage + clean.
  Surface check (`SurfaceCheck`, shipped; mockup approved): dents and scratches show only in the few frames
  where the torch's bright spot sits next to them, so stacked pictures average them away. The side analysis
  keeps every frame with the card as a JPEG (q95, ≤64; `SideAnalyzer.spread`), lines them up with the chosen
  frame on `Parallel.threads` threads (`GlareRemover.Aligner`: print start + ECC, as before), fills glare from
  20 of them, then `SurfaceCheck.check` streams them (fine detail kept as 16-bit): per frame fine detail
  (σ 0.3 mm) minus the per-pixel median of it; what the print explains removed by a local least-squares fit
  (1 mm window, worked out at quarter size: the median detail, its blur, its x/y slopes = glare wash-out,
  motion blur, sub-pixel shifts); noise = max(typical frame's local level, own local level); 2 mm line filter
  at 12 angles (along minus across); per angle the sum over frames of what beats τ=1 (capped 3), neighbours
  ±15° half-weighted; score per 30 frames. Scored only ≥4.5 mm in from the edge, ≥0.3 mm from strong printed
  edges (gradient ≥200 in the glare-free picture: outlines, lettering), outside "busy" areas (typical-frame noise >
  2.5× the card's: holo), slivers < 1.5 mm opened away. Within 0.8 mm of weaker printed edges (gradient ≥60) only
  line responses running along the edge (its direction from the picture's structure tensor, ±15°) are left out
  (wash-out and line-up residue run along print; a scratch crossing it still counts; one running exactly along a
  printed edge is missed). Until Dec 8 all print ≥60 was left out with 0.8 mm around it: the back's mottled swirl
  background passes that, so it took ~75% of the back (backs 13–22% checked, fronts 3–30%). Now backs 42–65%,
  fronts 28–43% (video1/5/6 + spare-s24-nov23); marks the same places except video6 back +1; a synthetic line
  injected at 10 spots of the video1 back is found at 8 (was 4). Not yet re-checked on card-videos14/16/17/19.
  Lines parallel to the card's edge in the first 1.5 mm of the checked area (4.5–6 mm in) are ignored too
  (`edgeParallelMm`): the back's border inner edge left such lines on the S24 backs (video7, Dec 8). Still flagged on
  every standard back so far (old rule too): 2–3 spots on its soft white swirl streaks (phone coords ≈ 12,39 90°;
  21,53 45–60°; 7.5,81 45°, or the same turned 180°), scoring 5–16, as high as the owner's confirmed crease (card 8,
  39.6,35.5, 11.4). Tried and dropped: ignoring lines on printed lines of the typical frame (also hides a crease that
  shows in every frame), wider along-edge zones (finds 0–3 of 10 injected lines instead of 5–8). So instead the
  user's answers are remembered (mockup approved Dec 2026, `RememberedSpots`): after "Not a flaw" on a back mark whose
  spot isn't known, its row asks "Remember this spot?" (Remember / Only this card). Spots (centre, direction, cards,
  last day) are JSON in DataStore (`RememberedSpotsRepository`, key `remembered_back_spots`; not in backups). On save
  (`PreGradeRepository.newRow`, `rememberedAnswers`) a back mark within 1.5 mm and 20° of one, also with the card turned
  180°, gets a NOT_A_FLAW answer flagged `remembered`: shown unnumbered under "Seen before" with a dashed ring, left
  out of "to check", with "Check it anyway" (an answer there replaces it). Not a flaw again on a known spot counts it
  (`cards`). Fronts are never remembered. Settings → Your data → Remembered back spots (`RememberedSpotsScreen`) lists
  them with Forget / Forget all; forgetting doesn't touch saved pre-grades. Risk: a real flaw on a remembered spot
  starts uncounted. Marks: score ≥ 4 grown to 40% for length, ≥1.5 mm, shown in ≥3 frames, ≤4 per
  side, with up to 6 crops (14 mm, 140 px) of the frames they showed best in. On the recordings (6 fps, app
  pipeline): card-videos19's front line (a knife scratch the owner made) and back scratch 4.7 each, clean fronts c16/c17 nothing; backs flag
  some print spots (~4–5; same places on different cards), c14 front 13.8. The two shallow dents pressed into
  c19 score 2–2.6 (noise level): the page says shallow dents may not show and points to Add a flaw. Finish
  step ~6–11 s on a PC per side (line-up 2–5, fill 1–2, check 2–4.5); debug note logs the times and marks.
  Result page (`SurfaceSection`): title with "N to check" pill and grade; card picture(s) with unchecked
  1 mm cells hatched and numbered rings; per side "N possible marks" / grade / "9, nothing found"; rows:
  unanswered (crop, "Line, about N mm", where, frames, Check it / Not a flaw), FLAW (type, severity, "Lowers
  Surface to N", Change/Undo), NOT_A_FLAW/UNSURE (Undo, Check again). Check sheet (`CheckMarkContent`): best
  frame vs the glare-free picture of the spot, "Play the N frames", Scratch/Dent/Crease or bend + Light/Clear,
  Save as a flaw / Not a flaw / Not sure. Estimate card: "Surface: N possible marks to check". Shared files:
  `ReportContent.surfaceSummary`, method line, confirmed marks listed as "found in the video, confirmed by hand".
  Coverage (owner-approved wording, Dec 2026; numbers below are from before the Dec 8 print rule): busy print left ~10% checkable on most cards (video4, a plain non-holo
  card with textured art; video1 6–7%), and a mostly hatched picture read as "not scanned". The section and the PDF
  say "Checked N% of the front (and M% of the back). The rest is busy print or close to the edge, where a scratch can't
  be told from the picture" (+ ": look over the hatched parts yourself" on the page): `ReportContent.surfaceCoverage`,
  `checkedPercent` from the 1 mm grid.
  The scan tutorial's tilt step says to let the bright spot pass over the whole card.
  Prototypes (scratchpad): `glare_edge.py`/`ge_score.py` (15 px/mm, same idea); earlier attempts on stacked
  pictures and optical flow didn't separate marks from print.
  What's still to do is in `PENDING.md`.
- OpenCV: Android 4.x AAR in the app; `org.openpnp:opencv` (desktop) in unit tests, with
  the Android AAR excluded from unit-test runtime classpaths. Load natives in tests with
  `OpenCvTestSupport.load()`. Release builds ship ARM ABIs only (x86 is emulator-only).
- Full-art centering (`PrintCentering`, Dec 2026): a linked front numbered above its set's printed total is measured
  against TCGdex's official picture (never `largePicture`'s fallbacks). The front's views (up to 24 JPEGs) wait in
  `cacheDir/pregrade-views/<imageKey>` until the card is known; `LinkPreGradeCardsWorker` then runs
  `PreGradePrintCentering`: picture → view by SIFT, the official frame's inner edge (`frame`: a clear jump of the share
  of the side that isn't its colour; hand-read values matched within ~1 px, 0.1 mm) minus the card's cut edge
  (12 pieces per side, best-fit step, median of ≥ 4 views) = the border. Stored via `adjust()`: lines and picture
  moved, outline doubt cleared, views deleted (after any finished attempt, a hand adjustment or 2 days). Unsure → unchanged. While a
  detailed check's close-ups are analysed it waits (`PreGradeAnalysisWorker` schedules it at the end).
- e-Card layout fronts (`ECardLayout`, mockup approved Dec 2026): cards printed for the e-Reader (and their reprints) have
  a dot-code strip in the left border and a dot band along the bottom, so left/bottom are wider by design (catalogue
  pictures: L 6.6 / R 2.2 mm). Recognised on save when left − right is 2–7 mm and the left border's rows repeat
  (`stripScore`, autocorrelation of the row profile at 0.4–2.5 mm lags ≥ 0.35: catalogue fronts 0.81–0.88, the
  tester's photo 0.49, ordinary fronts ≤ 0.20); stored in `pre_grades.front_layout` (v18, `FrontLayout`; null = not
  looked at: `PreGradeRepository.checkLayout` looks at the saved picture when the result opens; backup v12). Graded
  centering (`frontCenteringGraded`) = left − 2.25, right + 2.25 mm, and top + 1.7 / bottom − 1.7 only when the
  bottom reads ≥ 1.5 mm wider than the top (most catalogue fronts' border measures to the dot band, ~2.3 mm).
  The measured borders stay stored and drawn. Result page: a note under the ratio with "Measure it as a usual card"
  / "Allow for the e-Reader strip" (`StoredUserEdits.layout`, the user's choice wins); PDF and summary picture say the
  e-Card layout was allowed for. Trainer/energy layouts of the era (right border as wide) aren't matched.
- Check a photo (mockup approved; Grades → "Check a photo instead", `PhotoCheckRoute(cardId)`/`PhotoCheckScreen`; also
  "Use photos instead · centering only" on the pre-grade camera (mockup approved Dec 2026: a pill under the front's
  instructions, above the outline; and under "Allow camera" when camera
  access is refused), which replaces the flow with the photo check and passes the flow's card: started from a card page,
  `PhotoChecker.check(…, cardId)` links that card as CHOSEN instead of reading the photo): front photo
  (+ optional back) from Android's photo picker (`PickVisualMedia`, no permission). `PhotoChecker`: `AndroidPhotoLoader`
  (BitmapFactory with a power-of-two reduction, EXIF turn applied, ≤1920 px like video frames; `PhotoLoader` faked in
  tests) → one-frame `SideAnalyzer` per side → `repository.save(..., fromPhoto = true)` → the front's view read with
  `CardTextReader` → `attachReading` (linked once online, as after a video). `pre_grades.from_photo` (v14, backup v9);
  `estimateOf` gives a photo check `centeringOnly()` (the centering grade alone as low = high = likely, LOW confidence,
  no overall grade). Result page: `PhotoEstimateCard` instead of the estimate card and tiles, corner/edge crops ungraded
  ("to look at yourself"), no Surface/Findings, "Pre-grade it with a video" (`PreGradeFlowRoute(cardId)`); the warning
  says "photo". Lists say "Photo check" / "Centering from a photo". One frame vs the video consensus on card-videos16/17
  (single frames): backs within 1–2 points, holo fronts 2–5 with an occasional bad frame (hence low confidence + Adjust
  lines). Slabbed cards: the card finder takes the case's inner holder for the card (friend's ACE slab); a slab mode is
  pending Saturday's video.
- Grades search (mockup approved Dec 2026): a search box on Grades once there are `GradeSearch.SHOW_FROM` (4)
  pre-grades, filtering on the phone as you type ("2 of 7 pre-grades", a line when nothing matches). Every word has to
  appear in the row's `searchText`, built in `GradesViewModel`: card name, set name/code, number (also without leading
  zeros), grade range, list date, kind of check and the estimate's reasons ("whitening", "crease"); case, accents and
  the range's dash don't matter (`GradeSearch`, pure, tested).
- Home "Last pre-grade" card: `PreGradeDao.observeLatest()` → `HomeViewModel` (combined with the collection
  flows) → `PreGradeWithCard.toHomeUi(estimate)` (pure: READY range/centering/top reason below 10/NEW,
  ANALYSING "…" + "N of M close-ups done", FAILED "Couldn't finish") → `LastPreGrade`; tap opens the result
  (or the analysing screen), "See all" opens Grades. Walk-through for the owner: `docs/code-tour/`.
- Pre-grade share (`ui/grades/share`): Share in the result top bar → "Summary image" (1080 px wide JPEG:
  card with centering lines, estimate, sub-grades, top 3 reasons) or "Full report (PDF)" (`ReportPages`,
  3 A4 pages drawn with `PdfDocument`: overview + centering; corners and edges; surface, findings, method,
  disclaimer); "Estimate only" on every page. Fixed light colours (text ≥ 4.5:1). Wording shared with the
  result page via `grading/ReportContent`. Files go to `cache/share/` (older than a day removed) and out
  through a `FileProvider` (`res/xml/share_paths.xml`) + ACTION_SEND chooser; nothing uploaded. Pages are
  tested by drawing them to bitmaps (`PreGradeReportTest`, PNGs in `build/outputs/roborazzi/share_*`);
  Robolectric has no PdfDocument. PDF crops are scaled to ≤ 2× their drawn size (a 3-page report was 1.9 MB before).
  `pre_grades.close_ups` is null for a quick check and kept (possibly with no quarters) after a detailed
  one, so "detailed but no close-up lined up" is known (`closeUpCorners()`); corner labels on the page
  and in the PDF come from `ReportContent.cornerGrades` (quick check: only hand-added grades, no "–").
- Collection: grouped by card; sort by recent, value, name or set (saved in DataStore). A grid only (mockup approved
  Dec 2026; the List view and its switch went, the old `collection_view` DataStore key is no longer read): 3 pictures
  per row (`CardTile`: picture, name, value, ×N on the picture when owned more than once; variant/condition/binder on
  the card page), rows of the same LazyColumn so search, binder chips and waiting scans stay above it; long-press
  selects. Header: title and totals, then Sort with two labelled outlined buttons, Sets and Trade (badge), in a
  FlowRow so they wrap at large text sizes. Tapping a card opens `CardPageScreen`.
- Set progress (mockup approved Dec 2026; `data/sets`, `ui/sets`): Collection's "Sets" button opens the
  sets list (`SetsScreen`, `SetsRoute(binderId, unsorted)`: starts with Collection's binder filter; its own copy of
  `CollectionViewModel`, which works out set rows only after `openAsSetsPage`): one row per set you own cards from (code, name, value, bar, "34 / 197 · 17%", "+2 above
  197"), filtered by the binder chips, sorted Most complete / Name / Newest set (`SetSort`, not saved). Counting rule
  (owner's pick): different numbers, any version; numbers outside 1..printed total (secret rares, subsets) are counted
  apart, so a set is complete without them; promos (no printed total) show a count. `SetProgress` (pure, tested) does
  the maths. Tap a set → `SetPageScreen` (`SetPageRoute(setId)`; also from the set line on a card page): progress card,
  All / Have / Missing, a 4-column grid of every card by number (yours in colour, ×N; missing faded with a dashed
  outline; tap opens the card page, which fetches an unowned card). A set with its own Classic Collection (TCGdex files
  it apart: "30th" → "30th-c", `SetProgress.classicOf`) shows it at the end of its page under its name, with its own
  count (`SetPageModel.classic`; All/Have/Missing count both). `SetProgressRepository.ensureCards` loads the list
  on first open (one request), weekly after; offline before that the page shows numbered slots 1..total.
- Collection value over time (mockup approved Dec 2026; `data/value`, `ui/value`): Home's value card draws a 30-day
  line (`ValueLine`, accent with a fading fill) and opens the Collection value page (`ValueRoute`): value, change over
  30 days / 90 days / 1 year, high/low, a dashed line where tracking started ("Prices tracked since …"), the five
  biggest moves per copy (rises first), and how it's worked out. Rule (owner's pick): the cards you own today at each
  day's Cardmarket EUR price, each printing at its own price; before a printing's first price it's held at that price,
  so adding cards never makes the line jump. `ValueHistory` (pure, tested) builds it from
  `PriceHistoryDao.observeOwnedSince` (entries after the period's start plus the last one before it) and
  `observeFirstOwnedDay`. Home's "vs last week" uses the same held-price rule (`CollectionDao.observeValueOnDay`) and
  shows only once prices go back a week: a card added this week used to count as a gain.
- Trade sheet (mockups approved Dec 2026, "sticker look", with card pictures; `data/trade`, `ui/trade`): Collection's
  labelled Trade button (beside the title, with a badge counting the cards on the sheet; the bare icon wasn't noticed) opens `TradeSheetScreen` (`TradeSheetRoute`): a live preview of the picture, 5 styles
  (`TradeStyle`: 160° gradient + HAVE/WANT sticker colours, white text ≥4.8:1, dark sticker text ≥9.29:1), Story 9:16 /
  Post 4:5 (`TradeSize`), title and note, "For trade" (copy rows, −/+ "N of M", ✕; "From collection" sheet with binder
  chips, Tick the whole binder and a search box (mockup approved Dec 2026, `PickerSearch`: every word in name, set,
  number with or without zeros, version, condition or binder; "N of M match", "Tick these N"; ticked cards stay
  ticked when filtered out, the button says how many aren't shown); also Collection's selection bar → Add to trade sheet, one copy per row) and "Looking
  for" (Find a card = `SearchRoute(forTrade = true)`, a tap adds the result; "Looking for" toggle on card pages), then
  switches for card pictures (on) and prices (off; Cardmarket EUR only, "a guide only" with the date). Look settings in
  DataStore (`SettingsRepository.tradeLook`). `TradePicture` draws 1080×1920 / 1080×1350 bitmaps on Android's Canvas
  (pure `paginate`: more cards than fit → several pictures, "1 of 2", sections "continued"). Few cards are drawn as big
  as fits (mockup approved Dec 2026, from feedback): `TradePicture.plan` tries 1..4 (Post 1..5) per row, the widest card
  that fits everything on one picture, capped at 60% (Post 42%) of the width; with HAVE and WANT also side by side, each
  in its half; the widest wins, never below today's tile (else today's grid and pages). Rows and the block are centred,
  text grows with the card (×1–1.9, not for text-only tiles), and big tiles load TCGdex's large pictures
  (`TradeFaces.withLargePictures`); `TradeFaces` maps the
  sheet (condition as NM/EX… beside a version); `TradeSharer` loads card pictures through Coil (software bitmaps),
  writes JPEGs to `cache/share/` and opens the share sheet (ACTION_SEND_MULTIPLE for several). "Made with Slabless"
  and the logo at the bottom. Tested by drawing to PNGs (`TradePictureTest`, `build/outputs/roborazzi/trade_*`).
- Card page (`ui/cardpage`): one page per card (not per copy). Total value of all copies,
  chart with a line per owned variant, and a row for every variant TCGdex lists with a
  −/+ stepper: + on an unowned variant adds Near mint, no price paid (merge rule applies);
  − to zero removes with Undo (app-shell snackbar via `RecentlyRemoved`); ⋮ edits
  variant/quantity/condition/price paid. Opening it calls `ensureFresh` (fetches the card
  if it came from search, refreshes prices older than a day).
- Manual add = search (`ui/search`, `CardSearchRepository`): reachable from the search box
  on Home and Collection and "Type it in" on the scan screen. `SearchQuery` splits the text
  into name + number in any order ("greninja 100", "100/086 greninja", "TG12"). Typing
  filters cards stored on the phone (offline; both parts must match); pressing Search queries
  TCGdex (name → one `cards?name=` request named via the local `sets` table; name + plain
  number → `cards?name=…&localId=like:N` filtered to exactly N, falling back to name only;
  number or name + full number → the scan lookup, name matches first). Name + a word or two of a set's name (start or
  end, each word the start of a word in the set name, ≥3 letters) or its code ("leafling ember", "crown leafling 7"):
  `SetNameMatch` picks up to 4 sets (newest first), their card lists (`set_cards`, loaded via
  `SetProgressRepository.ensureCards`, kept a week) are filtered by the name part (and plain number); the whole text is
  still searched as a name and those hits come first, since a set word can be part of a card's name.
- Backup (`data/backup`, Settings → Your data): versioned JSON (`BackupFile`, separate from
  Room entities; bump `CURRENT_VERSION` and map old versions when the DB changes) with
  copies, their cards/variants, price history and waiting scans; CSV export for
  spreadsheets. Files go through the system file picker (SAF Uris, no permissions).
  Export opens a choice (`ExportChoiceSheet`, mockup approved; sizes from `exportSizes()`): "Collection and pictures"
  (default) = a zip with `backup.json` + `pictures/<imageKey>/<file>` for each pre-grade's picture folder, or
  "Collection only" = the plain JSON. Reading sniffs the zip magic; zip pictures are staged in `cache/restore-pictures`
  (only plain `pictures/<key>/<file>` names, size caps) and copied into `filesDir/pregrades/` after the restore.
  Restore replaces the collection after saving a safety copy in `filesDir/backups`
  (last 3); "Undo" restores it. Android Auto Backup (`allowBackup`) also covers the DB.
- Binders UI: binder drop-down (default Unsorted, "New binder…") in the add form
  (`BinderField`, passed to forms as a `BinderSlot` so forms stay Hilt-free in tests);
  card page rows show their binder and ⋮ → "Move to binder…" (how many); Collection has
  binder filter chips with totals, a pinned "Binders" button (`ManageBindersScreen`, mockup approved Dec 2026: a
  2-column grid of tiles, each the cover card on a wash of the binder's colour with a colour strip, name with its dot,
  cards and value; tap = rename/recolour/delete sheet; ⋮ = Choose cover card, Rename or recolour, Move earlier/later),
  and long-press multi-select → "Move to binder". Choose cover card (`BinderCoverScreen`, `BinderCoverRoute`): the
  binder's cards (search box past 6), "Automatic · the most valuable card" (default), Use as cover.
- Vibration (`ui/components/Haptics.kt`): `LocalHaptics` provided by the app shell, `Buzz` TICK /
  CONFIRM / DOUBLE / REJECT played on the vibration motor (`MotorHaptics`: Android's predefined click /
  heavy click / double click on Android 10+, short waveforms before, `BuzzPattern`; VIBRATE permission, a
  normal one granted at install; view haptic feedback only on phones without a motor). It used to be
  `performHapticFeedback`, but that is touch feedback: muted when the phone's touch vibration is off, and the
  clock tick was too faint to notice while tilting. Played when Settings → Feedback → Vibration (DataStore
  `vibration`, default on) is on. Rules are pure functions: `scanBuzz` (card recognised = confirm, saved for
  later = double, not found/error = reject), `preGradeBuzz` (recording or close-up ended = confirm, card not
  found/failed = reject), `tiltBuzz` (a click per tilt direction done, diagonals included; confirm at once for
  the last one, and `recordingEndBuzz` then skips the recording-ended confirm so it isn't felt twice). Can
  only be felt on a real phone.
- Scan tutorial (`ui/grades/ScanTutorial.kt`, mockup approved): 4 steps (plain surface, torch does
  the lighting, fill the outline at 20–25 cm, tilt slowly in a circle) + a 5th when Detailed check
  is on (close-ups: rock gently, NOT hold still: light catching a scratch is what they look for).
  Shown automatically the first time a pre-grade starts (DataStore `pregrade_tutorial_seen`), skippable,
  reopened from the help icon ("How to scan") in the flow's top bar. Pictures are drawn with Canvas (no
  artwork). Screenshots: `ScanTutorialTest` with `-Pscreenshots`.
- Pre-grade camera layout (mockup approved Dec 2026): the outline is fixed (68% of the camera area's height or 80% of
  its width), leaving ~168 dp above and below it on an S26-size screen. `PreGradeTopBar` holds Close, How to scan (help
  icon) and the torch (greyed out while recording); above the outline the instructions (the front's shorter
  `FRONT_READY_TEXT`) and the photo pill; below it only Detailed check and Record. Text over the camera grows only to
  115% (`OVERLAY_MAX_FONT_SCALE`); at the largest text size the pill and the Detailed check panel just touch the outline.
- Which build is on the phone: debug builds carry `BuildConfig.GIT_COMMIT` (`git describe --always --dirty` at build
  time; empty in release). Settings → About ends with `versionLine` ("Version 0.1.0 · test build <commit>"), and every
  debug video note starts with "app: <version>, built from <commit>".
- Card pictures go through `CardPicture` (ui/components): TCGdex has no pictures for some sets yet (all
  of MEP promos, Nov 2026), so a placeholder ("No picture yet" on the card page) shows, also when
  loading fails; `CardCache` re-reads details with every price refresh, so a picture added later appears.
  Own pictures (mockup approved Dec 2026): where TCGdex has none, the user's own picture of the card is shown
  (`cards.own_picture`, v15: a file name under `filesDir/card-pictures/`, one per card, ~100–150 KB, 10 px/mm;
  "" = removed by the user). Card pictures are addressed as `CardEntity.smallPicture`/`largePicture` (TCGdex's URL,
  else `OwnPictureRef` "own-picture:<file>", which `CardPicture` turns into the file). `OwnCardPictures`:
  `adoptPreGradePictures` (app start, runs for the app's life) watches `observeCardsWantingPreGradePicture` and gives
  a card with no picture at all its newest linked pre-grade's front (`CardPictureCrop` cuts the 8 mm margin off);
  the card page's empty frame opens "A picture for …" (`OwnPictureFlow`: pre-grade picture, Take a photo (the camera
  app via `TakePicture` into `cache/camera/` (FileProvider); asks for the camera permission first, because a declared
  but ungranted CAMERA permission blocks it), Choose from your photos, Remove) → `prepare` (the photo check's
  one-frame `SideAnalyzer` finds and straightens the card) → "Use this picture?" → `use`. "Your picture · Change"
  under it on the card page only. `CardCache.store` clears the column once TCGdex has a picture; `cleanUp` (app start)
  deletes files nothing points at and forgets pictures whose file is gone. Backup v10 carries the name, zip backups
  the file (`card-pictures/<file>`).
- App updates (mockup approved Dec 2026; `ui/updates`): Home shows "Update available" when Google Play says a newer
  version is out (Play Core `app-update`, asked each time Home opens; only copies installed from Play, so never debug
  builds); Update opens the Play listing, Later hides it until the app restarts. After an update Home shows "What's
  new" once (`RELEASES` in `WhatsNew.kt`, last one seen in DataStore `whats_new_seen`; not on a fresh install); also
  Settings → About → What's new. Every new `versionCode` needs its `RELEASES` entry (`WhatsNewTest`); its `playNotes`
  go in Play Console's release notes.
- Screen transitions (`SlablessAppShell`, owner Dec 11): a screen opened slides in from the right over the last one, Back
  slides it out (the back swipe too: `predictivePop*`, whose default shrank the screen into a card); switching
  tabs is Material's fade-through (out 90 ms, in 210 ms growing from 92%). Destinations use `screen<T>` (a `composable<T>` on the theme's
  background, so the screen beneath doesn't show through while one slides).
- Binder widget (mockup approved Dec 2026; `widget/`): home-screen widgets in two sizes (`BinderWidgetProvider` small:
  picture, name, value; `BinderWidgetWideProvider`: binder, set and number too), each with its own settings
  (`BinderWidgetStore`, SharedPreferences per widget id: read synchronously by the home screen's adapter): whole
  collection / a binder / Unsorted, every 30 s / 1 min / 30 min / daily, prices (off by default). Fast intervals: the
  home screen flips an `AdapterViewFlipper` itself (the app isn't woken), through a random batch of 24
  (`BinderWidgetConfig.pick`, fixed per half hour, the shortest `updatePeriodMillis`); 30 min and daily show one card
  per period. Cards come from `BinderWidgetService` (`CollectionDao.widgetCards`, cards with no picture left out (owner), pictures through Coil at ≤420 px),
  in the app's theme on Android 12+; a tap opens the card page (`MainActivity` extra `card_id`). Setup:
  `BinderWidgetSetupActivity` (also the widget's Edit). Widgets refresh when the app is left (`MainActivity.onStop`).
  Lock screens: not possible for app widgets on phones (Android 16 has them on tablets only).
- `README.md` is the public overview (features, privacy, build commands); keep it in step with big
  features. No trademarked names in it (same rule as the app).
- Camera/OCR can only be verified on a real device (no emulator in CI/cloud sessions).

## Commands
- Build: `./gradlew assembleDebug` (`-PphoneOnly`: arm64 phones only, ~60 MB instead of ~220 MB, for handing to testers)
  Debug builds are signed with `app/debug.keystore` (checked in on purpose: every machine's test build updates the
  copy on a phone; Android refuses updates signed with another key). Release builds are signed with the owner's Play
  upload key when `slablessUpload{StoreFile,StorePassword,KeyAlias,KeyPassword}` are set in the user-level
  `~/.gradle/gradle.properties` (never in the repo), else unsigned; `-PdebugSignedRelease` signs a release build with
  the debug key to try it on a phone (`docs/play-store/release-signing.md`).
- Ship (tests, build, push to main, install on the S24): `python scripts/ship.py` (skill `ship-s24`). A hook
  (`scripts/guard_phone_install.py`, set up in `D:\Slabless\.claude\settings.local.json`) blocks installs anywhere else.
- Play bundle: `./gradlew bundleRelease` → `app/build/outputs/bundle/release/app-release.aab`.
- Privacy policy page: `python scripts/build_privacy_page.py` → `build/site/privacy/index.html` (refuses while
  placeholders are left; `--draft` to preview).
- Unit tests (JVM + Robolectric, no emulator needed): `./gradlew testDebugUnitTest`
- Lint: `./gradlew lintDebug`
- Release build (checks R8 rules): `./gradlew assembleRelease`
- Play Store graphics (`StoreGraphicsTest`, 8 screenshots, mockup approved Dec 2026: the real screens in a captioned phone frame, the
  default theme dark, floating bar (regenerated Dec 9), invented card names and `AbstractCards` pictures): `./gradlew testDebugUnitTest -Pscreenshots --tests
  "app.slabless.ui.store.*"`, then `python scripts/store_graphics.py` → `docs/play-store/graphics/` (24-bit PNGs)
- Copy the S24's debug recordings to `F:/Slabless/recordings` as they're made (the phone keeps the newest 12 videos):
  `python scripts/pull_recordings.py` (leave it running; `--once` for what's there now)
- Screenshots of Home in every theme + Settings (Robolectric/Roborazzi, no emulator):
  `./gradlew testDebugUnitTest -Pscreenshots` → `app/build/outputs/roborazzi/`
