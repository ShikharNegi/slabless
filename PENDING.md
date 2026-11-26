# Pending

Everything still to do, in one place. Updated with every change that adds or finishes an item
(see the rule in `CLAUDE.md`). Last updated: 26 Nov 2026.

## Waiting on the owner (recordings and checks)

- [x] **Clean card with the new build** (card-videos20, plain mat): no possible marks on either side. Same
      card on wood (card-videos21): none either, and both sides got the "edges hard to find" warning.
- [ ] **Record with the motion log, and both video settings** (new debug build): Settings → Debug →
      "Pre-grade video for analysis" (stabilisation off, ~150 Mbit/s instead of ~60). Record each card twice,
      once with the switch on and once off: the folded card (card-videos22's) and a flat card with known marks
      (card-videos19's knife scratch and pressed dents), front only, detailed check on, same mat. Upload as
      usual: the notes say which setting each used, and `_motion.csv` files come with the full-card videos.
      Then compare: outline agreement, surface check (scratch score vs noise, dents), the card-shape bow and
      the folded corner's height, close-up line-up.
- [ ] **Card linking on the phone** (reading the number can only be checked on a real phone): a
      few pre-grades of cards with a clear number, a holo/glary one, and one offline. Does it link the
      right card? If the number isn't read, note the card (set, where the number is printed).
      So far: card-videos22 (holo, 006/128) found and linked to the only copy.
- [ ] **A naturally damaged card** (a scratch, dent or crease you didn't make), detailed check on:
      does the surface check find real-world damage?
- [x] **Timing on the S26:** each side 14–16 s (was 13.5 s; the surface check's part is 1–2.5 s). The
      ~1.5 minutes is the detailed check's 8 close-ups in the background, 8–12 s each: fine as it is
      (owner), since it runs in the background.
- [ ] **4K test set on different surfaces** (plain mat, wood, patterned mat), to re-check card finding and
      centering on 4K footage.
- [ ] **Pre-grade against real grades:** before the next grading submission, pre-grade each card (detailed
      check), then compare with the grades that come back. Also pre-grade one card 5 times to see how much
      the estimate moves. Even 10–20 cards say more than further tuning.

## App work

### Pre-grade

- [x] **Card edge taken from the mat's edge** (card-videos22): the edge search now looks further in when a
      side has only mat inside it; c22's 11 mm misreads are gone, c12 back / c17 back / c19 front agree
      more, nothing worse on c8–c19. Crops of a side whose edges were hard to find say they may be off.
      c22's front is still "edges hard to find" (views 1–4 mm apart), most likely because of the bend (below).
- [ ] **Bends aren't detected at all** (card-videos22's front, folded at the top-right corner). Prototype
      (scratchpad `bend/`: `shape.py`, `mesh.py`, viewer `card-shape.html`): the card's shape from the tilt
      video. It finds the right place (c22's top-right corner rises; flat c16/c17/c19 stay level after taking
      off a ~1 mm bow every card shows) but not the right size: 3.8 mm measured, about 1 mm real (owner's side
      photos). The height scales with the assumed camera (focal 1150→5.3 mm, 1600→2.9, 2200→1.2) while the
      fit barely changes: with ±20–30° of tilt, "higher" and "tilted more" look alike. Next idea: record the
      phone's rotation from the motion sensor with each video, which fixes the tilt and so the height (and
      likely the bow). Until then a bend can only be flagged as "this area isn't level with the rest".
      Owner: more bent/warped and flat cards on the same mat.
- [ ] **Surface check tuning**, once the recordings above exist: false marks per side (card backs flag a
      few printed spots), and the threshold (score 4).
- [ ] **Shallow dents** aren't found (they score like noise). Idea: join the 2 mm line pieces into longer
      curves. Not promised to work.
- [ ] **"Record again" right after a failed close-up**, instead of finding out at the end.
- [ ] **Holo confetti and glare speckle** still read as small persistent marks in the close-ups
      (a colour rule there risks missing whitening on blue backs).
- [ ] **Live check at 4K:** the S26 falls back to a fixed 10 s recording without auto-stop or tilt ticks,
      because CameraX lowers the video to 720p with the live check's extra stream. Idea: run the live check
      on preview snapshots instead.
- [x] **Link a pre-grade to a card:** the front's number is read while recording, looked up once online,
      linked straight away when one card fits (several: you pick; not read: you search), and to your copy
      (picked by itself when you own one). The card page lists all its pre-grades with a chip on each copy.
- [x] **Home "Last pre-grade" card:** the newest pre-grade (range, centering, main reason; analysing,
      failed and NEW states), tap opens it, "See all" opens Grades.
- [x] **Pre-grades on the card page:** listed newest first, with "Pre-grade it again".
- [ ] **Phone tilt from the motion sensor:** logged with each full-card recording in debug builds
      (`MotionLog`, 200 Hz game rotation vector + gyroscope, `<video>_motion.csv`). Next: use it in the shape
      prototype (match its timing to the video, then fix each frame's rotation from it) for real heights in
      the bend check (above); later re-try the reflection map with it.
- [ ] Maybe: **"N to check" on Grades rows** for pre-grades with unanswered possible marks.
- [ ] Maybe: an **ML first step for finding the card** on busy surfaces.
- [ ] Proposed, not decided: **combined close-up pictures** for Corners/Edges/Findings (would have to fit
      the 1 MB picture budget).

### Small

- [ ] Lint: 6 "use the KTX function" suggestions in `ui/grades/share/PreGradeReport.kt`.

## Showcase (for the resume)

- [x] **Tests on GitHub:** unit tests and lint run on every push (`.github/workflows/tests.yml`), with a
      badge in the README.
- [ ] **README pictures:** 4–6 screenshots from the phone with real cards (collection, scan, card page, a
      pre-grade result) and a short screen recording of a pre-grade. The owner takes them; they go in
      `docs/` and the README.
- [ ] **Walk through the code:** one part at a time, as tours in `docs/code-tour/`, so every design decision
      can be explained in an interview. Done: 1, the Home "Last pre-grade" card (database to screen).
      Next suggested: the scan flow, then the pre-grade pipeline.
- [ ] **Try the exercises** at the end of each tour (small changes to make yourself; Claude reviews them).
- [ ] **A write-up of one hard problem** (how the glare is removed, or how the surface check tells a
      scratch from print), as a blog post or a page in `docs/`.

## Before publishing

- [ ] Play Console: declare the foreground-service types (dataSync, mediaProcessing) used by the
      background analysis.
- [ ] Privacy policy page (Play requires one; the app uses the camera and stores everything on the phone,
      and only talks to TCGdex).
- [ ] Store listing and screenshots without trademarked names or artwork (same rule as the app).
- [ ] Check what a new personal developer account needs before production (closed test with testers).
- [ ] **"Support Slabless" option** (owner's decision: no paywall, nothing locked). Voluntary one-time tips
      through Google Play Billing (a few amounts, they unlock nothing, a thank-you note), e.g. under
      Settings. Needs a mockup first, a Play payments profile, and testing on a Play test track (billing
      can't be tried in a local build). It's the one part of the app besides price lookups that needs the
      internet. Before taking money: check the card pictures and names (IP) and TCGdex's and the price
      sources' terms.
- [ ] Release signing key, kept safe (losing it means you can't update the app).

## Ideas, not planned

- Optional "buy" links to Cardmarket/TCGplayer on the card page (affiliate programs, if their terms allow).
