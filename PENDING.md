# Pending

What's still to do, in one place. Finished items are removed (their details are in `CLAUDE.md` and the git
history). Updated with every change that adds or finishes an item (see the rule in `CLAUDE.md`).
Last tidied: 2 Dec 2026.

## Waiting on the owner

- [ ] **Slab video** (a friend's ACE-graded card in its slab): quick check (Detailed off), front and back, then upload
      the debug videos (`scan_*.mp4`, `.txt`, `_motion.csv`) as `card-videos26-slab` with a screenshot of the ACE
      report's grades. Needed for slab mode (below) and the first comparison with a professional centering grade.
- [ ] **Pre-grade against real grades:** pre-grade each card of the next submission (detailed check), then compare
      with the grades that come back; also pre-grade one card 5 times to see how much the estimate moves. A few
      cards are pre-graded; their grades come back after a card show (Dec 1).
- [ ] **Re-record the knife-scratch card** (card-videos19/24) with the tilt dial: earlier recordings missed scratch B
      or C depending on which directions were tilted (a scratch only shines when the light crosses it at the right
      angle). With all 8 directions both should score.
- [ ] **Photos for "corners and edges from a photo"** (below): a few cards photographed from straight above at full
      resolution, one damaged card if possible, plus a detailed check of the same cards.
- [ ] **Card linking offline:** pre-grade a card with no connection; it should link once you're back online.
- [ ] **New app icon:** home screen, app drawer, splash, and with Android's themed icons on; say if a launcher's shape
      (circle, squircle) clips the card.
- [ ] **Backup with pictures:** export with pictures, restore it, check a pre-grade still has its pictures.
- [ ] **Folded corners:** tell me if a crease is reported that isn't there, or a clearly visible fold isn't flagged
      (keep that recording).
- [ ] **Decide:** switch the debug builds' default back to the phone's usual video? Stabilisation off + 150 Mbit/s
      (3× the file) showed no clear gain in the experiment (card-videos23/24). The switch in Settings → Debug stays.

## App work

### Pre-grade

- [ ] **Slab mode:** the card finder takes the slab's inner holder for the card. After the slab video: find the card
      inside the holder (centering only through the case).
- [ ] **Corners and edges from a photo?** Tested on 243 single frames of the video1–4 close-ups against the
      multi-frame result: corners matched in 96%, but 20% of single frames flagged an edge mark the video ruled out
      (glare, foil, the copyright line), and three photos together barely helped. Creases can't be judged from a
      photo. Possible: grade corners from a photo (low confidence), keep edges as crops. Waits on real photos (above).
- [ ] **Bends aren't detected.** The shape prototype (scratchpad `bend/`) measures a folded corner's ~1 mm rise on
      card-videos23; every card also has ~1 mm of natural curl. Next, if wanted: a "possible bend" finding, maybe a
      3D view (mockup first). The fit takes ~1.5 min/side in Python on a PC, so it needs work to run on a phone. The
      motion log (debug builds) could give each frame's real tilt for it.
- [ ] **A very sharp, straight fold line** can score too close to chance to be flagged; leaving its neighbourhood out
      of the chance level let false folds through. Waits on a recording of such a fold.
- [ ] **Creases that don't cross a border** (across the middle, or stopping inside the border) aren't looked for.
- [ ] **Surface check tuning** once there are more recordings: false marks per side (card backs flag a few printed
      spots) and the threshold (score 4).
- [ ] **Shallow dents** aren't found (they score like noise). Idea: join the 2 mm line pieces into longer curves.
- [ ] **Holo confetti and glare speckle** still read as small persistent marks in the close-ups (a colour rule there
      risks missing whitening on blue backs).
- [ ] **Fewer frames in the bottom close-ups** (video3/4: 5–6 of 15 lined up, and the bottom-right matched the print
      in none): enough to grade, worth a look.
- [ ] **Older recordings** (card-videos8–25) aren't on this PC, so the Nov 30 close-up changes weren't re-checked on
      them; if they're still somewhere, put them in `D:\Slabless Videos`.
- [ ] **"Record again" right after a failed close-up**, instead of finding out at the end.
- [ ] **Live check at 4K:** the S26 records 4K without the camera's "card in the frame / edges seen" check (CameraX
      lowers the video to 720p with the extra stream). Idea: run it on preview snapshots instead.
- [ ] Maybe: **"N to check" on Grades rows** for pre-grades with unanswered possible marks.
- [ ] Maybe: an **ML first step for finding the card** on busy surfaces.
- [ ] Maybe: **checking busy print** in the surface check (today it covers ~10% of most cards). Research, not promised.
- [ ] Proposed, not decided: **combined close-up pictures** for Corners/Edges/Findings (must fit the 1 MB budget).

### Approved Dec 2 (mockups): set progress, collection value over time, trade sheet

- [ ] **Owner: try set progress on the phone:** Collection → the third view button (By set), open a set, try All /
      Have / Missing and a missing card; also the set line on a card page.
- [ ] **Owner: try the value line on the phone:** Home's value card (30-day line), tap it for the Collection value
      page; the line fills in as daily prices build up. "vs last week" no longer counts a newly added card as a gain.
- [ ] **Owner: try the trade sheet on the phone:** Collection → the Trade button; add cards with
      From collection (binder chips, Tick the whole binder) and by long-pressing cards in Collection → Add to trade
      sheet; Find a card for Looking for, and "Looking for" on a card page; change colours, Story/Post, pictures and
      prices; Share picture (and with many cards, several pictures) to a chat or story app. Check the card pictures
      appear on the picture (they're loaded through the image cache; offline they're plain grey cards).

### Asked Dec 2 (owner, after trying Collection)

- [ ] **Owner: try search with a set name on the phone:** a card name plus a word of its set's name or its code, in
      either order, e.g. name + "chaos" or "30th" + name (also with a number). The first time, each set's list is one
      extra request.
- [ ] **Search on Grades:** mockup on the canvas (page "Grades search + trade button") to approve; open question:
      should it also match the reasons ("whitening", "crease")?
- [ ] **Owner: check the new Trade button on the phone:** Collection, beside the title: "Trade" with a count of the
      cards on the sheet (option A, approved Dec 2).

### Card data

- [ ] **Owner: send TCGdex the MEP scans** (optional): TCGdex has no picture for any of the 112 MEP Black Star Promos
      (Dec 2026). Their FAQ (tcgdex.dev/faq) says pictures go through their Discord. Once added, they replace your own
      pictures in the app by themselves.

### Whole app

- [ ] **Tablets and foldables:** pages stretch to full width; the guidelines want a capped content width and a side
      navigation rail on wide screens. Needs a mockup.
- [ ] Maybe: a **"Select" button** on Collection (multi-select is long-press only), a **Stop** action on the
      "Analysing" notification, **app shortcuts** (long-press the icon: Scan a card, Pre-grade).
- [ ] Lint: 6 "use the KTX function" suggestions in `ui/grades/share/PreGradeReport.kt`.
- [ ] **`MigrationTest` fails on this Windows PC** (all of them, also before v16): Room's `MigrationTestHelper`
      refuses the full database path Robolectric gives it ("This driver is configured to open a database named …").
      Worth a fix (or a check that it passes elsewhere) so the migration tests run again.
- [ ] **3 DataStore tests fail on this PC** (`SettingsRepositoryTest`, `ThemeRepositoryTest`; also before Dec 2's
      changes): "Unable to rename … test.preferences_pb.tmp", a Windows file-locking problem in the tests' DataStore.

## Showcase (for the resume)

- [ ] **README pictures:** 4–6 phone screenshots with real cards (collection, scan, card page, a pre-grade result)
      and a short screen recording of a pre-grade. The owner takes them; they go in `docs/` and the README.
- [ ] **Walk through the code:** tours in `docs/code-tour/`, one part at a time, so every design decision can be
      explained in an interview. Done: the Home "Last pre-grade" card. Next: the scan flow, then the pre-grade pipeline.
- [ ] **Try the exercises** at the end of each tour (small changes to make yourself; Claude reviews them).
- [ ] **A write-up of one hard problem** (how glare is removed, or how the surface check tells a scratch from print),
      as a blog post or a page in `docs/`.

## Before publishing

Drafts for the Play Console are in `docs/play-store/` (name, contact and date filled in). Done Dec 2: the repository
is public, the privacy policy is live at https://shikharnegi.github.io/slabless/privacy/, the upload key signs
`bundleRelease`, and the release build passed a full check on the S26 (after keeping ML Kit's registrars from R8).

- [ ] **Owner: review the drafts** and decide the open Data safety question (declare the
      card lookups sent to TCGdex as shared search history: recommended).
- [ ] **Owner: record the screen video** Play asks for with the foreground-service declaration (an Android 15+ phone,
      a detailed check; steps in `docs/play-store/app-content.md`), then fill in the declaration (`mediaProcessing`).
- [ ] **Owner: look over the store graphics** in `docs/play-store/graphics/` (icon, feature graphic, six screenshots)
      and upload them with the listing. Redraw after visible app changes (`docs/play-store/store-listing.md`).
- [ ] Check what a new personal developer account needs before production (closed test with testers).
- [ ] **Owner: back up the upload key** (`C:\Users\shikh\keys\slabless-upload.jks` and its password) somewhere off
      this PC. Created Dec 2 (CN=Slabless, Dublin IE, valid to 2054); `bundleRelease` now signs with it (SHA-256
      96:FC:EE:F4:…:E7:FA:12).
- [ ] **"Support Slabless" tips** (no paywall, nothing locked): voluntary one-time tips through Google Play Billing,
      e.g. under Settings. Needs a mockup, a Play payments profile and a Play test track. Before taking money: check
      the card pictures and names (IP) and TCGdex's and the price sources' terms.

## Ideas, not planned

- Optional "buy" links to Cardmarket/TCGplayer on the card page (affiliate programs, if their terms allow).
