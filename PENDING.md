# Pending

Everything still to do, in one place. Updated with every change that adds or finishes an item
(see the rule in `CLAUDE.md`). Last updated: 1 Dec 2026.

## Waiting on the owner (recordings and checks)

- [x] **Clean card with the new build** (card-videos20, plain mat): no possible marks on either side. Same
      card on wood (card-videos21): none either, and both sides got the "edges hard to find" warning.
- [x] **Recorded with the motion log, both video settings** (card-videos23 folded card, card-videos24
      knife-scratch card). Findings below (bend check, video settings, surface check frame rate).
- [x] **Which spots on the knife-scratch card are real:** between the eyes (B) and just above "Scratch" (C)
      are both knife lines; the top-left of the artwork (A) is not.
- [x] **Card linking on the phone** (reading the number can only be checked on a real phone): a
      few pre-grades of cards with a clear number, a holo/glary one, and one offline. Does it link the
      right card? If the number isn't read, note the card (set, where the number is printed).
      So far: card-videos22 (holo, 006/128) found and linked to the only copy; card-videos25 (full-art holo)
      linked, and its name shows right since the glued "ex" fix (owner confirmed). Still to try: one offline.
      Nov 28: a full-art holo (card 100 of 86) was linked to another set's card 100 (number misread as "of 88");
      fixed: a clearly read name now overrules a number whose card has a different name. **Owner:** pre-grade
      it again with the next build (or tap Change on that result to fix the old link).
      Owner (Dec 1): working online. Offline linking not tried yet (see the item below).
- [ ] **Owner: card linking offline**: pre-grade a card with no connection; it should link once you are back online.
- [x] **A naturally damaged card** (a scratch, dent or crease you didn't make), detailed check on:
      does the surface check find real-world damage?
      Owner (Dec 1): checked with a non-holo card; it picked out the scratches.
- [x] **Timing on the S26:** each side 14–16 s (was 13.5 s; the surface check's part is 1–2.5 s). The
      ~1.5 minutes is the detailed check's 8 close-ups in the background, 8–12 s each: fine as it is
      (owner), since it runs in the background.
- [ ] **A professionally graded card in its slab** (a friend's ACE-graded card, Saturday): quick check (Detailed off),
      front and back, then upload the debug videos (`scan_*.mp4`, `.txt`, `_motion.csv`) as `card-videos26-slab`
      with a screenshot of the ACE report's grades. First test of centering against a professional grade, and of
      finding the card inside a slab (corners/edges/surface can't be trusted through the case).
- [x] **4K test set on different surfaces** (plain mat, wood, patterned mat), to re-check card finding and
      centering on 4K footage.
      Skipped (owner, Dec 1): the app already asks for a plain, untextured surface.
- [ ] **Pre-grade against real grades:** before the next grading submission, pre-grade each card (detailed
      check), then compare with the grades that come back. Also pre-grade one card 5 times to see how much
      the estimate moves. Even 10–20 cards say more than further tuning.
      Owner (Dec 1): a few cards meant for submission are pre-graded; the grades come back after a card show.

## App work

### Pre-grade

- [x] **Card edge taken from the mat's edge** (card-videos22): the edge search now looks further in when a
      side has only mat inside it; c22's 11 mm misreads are gone, c12 back / c17 back / c19 front agree
      more, nothing worse on c8–c19. Crops of a side whose edges were hard to find say they may be off.
      c22's front is still "edges hard to find" (views 1–4 mm apart), most likely because of the bend (below).
- [ ] **Bends aren't detected at all** (card-videos22's front, folded at the top-right corner). The shape
      prototype (scratchpad `bend/`: `shape.py`, `mesh.py`, `motion_align.py`, viewer `card-shape.html`) now
      measures it right on card-videos23: the corner rises ~1 mm above the card's own curl (owner's side photos:
      ~1 mm). The ~1 mm "bow" every card showed is real curl: it turns over with the card (fronts: ends up;
      backs c16/c18/c19: middle up). The motion log agrees with the video's tilts within 1–6% (0.2–0.9°), so
      the video alone gets the heights; the log stays as a check. card-videos22's 3.8 mm is unexplained (bad
      outlines in that recording at the time). Next, if wanted: a "possible bend" finding in the app (a corner
      or area rising clearly above the card's smooth curl), then maybe the 3D view (mockup first). Porting the
      fit to Kotlin: ~1.5 min/side in Python on a PC today, so it needs work to run on a phone.
- [x] **Corner creases are flagged** (owner: the fold lines at the folded corners should count on their own).
      `CreaseFinder` finds a fold line crossing the border in most close-up frames and grades the corner as a
      light crease (6). Found on card-videos23's and card-videos24's folded corners (and on card-videos24's card in
      card-videos8/14), nothing on the other 76 close-ups. **Owner: check** that a folded corner shows "a crease
      line across the border" on the result page, and tell me about any crease it reports that isn't there.
- [ ] **A very sharp, straight fold line** lights up many nearby test lines in each frame, which raises the
      "chance" level it's judged against (a clean drawn line scored 0.5 above chance where real folds score
      0.6–0.8). Leaving the line's own neighbourhood out of that level let two non-folds through on the
      recordings (a glossy pebbled back, a frame's edge), so it stays as is until there's a recording of such a
      fold. **Owner:** if a clearly visible fold isn't flagged, keep that recording.
- [ ] **Creases that don't cross a border** (a fold across the middle of the card, or one that stops inside
      the border) aren't looked for: only crossings of the border band in corner close-ups are.
- [x] **Tilt guidance from the motion sensor** (approved mockup): a dial with 8 directions fills as the phone
      leans ~10° each way, stops by itself when all are done (at least 6 s, at most 30 s), works at 4K.
      **Owner: try it** (front and back): does the dot move the way you lean, is ~10° easy to reach without the
      card leaving the outline, and does it stop by itself? Can only be checked on a real phone.
- [x] **Tilt dial for the corner close-ups** (approved mockup): 4 directions at ~3°, "too far" past ~8° (orange ring,
      double buzz), moves on by itself when all 4 are done (3–8 s); the full-card dial warns past ~25°.
      **Owner: try it**: are 3° and 8° right (too easy, too fiddly)? Debug builds now log the tilt during close-ups
      too, so recordings tell me the angles you actually use.
- [x] **Zoomable result pictures** (approved mockup): centering pictures, Corners/Edges crops and Surface pictures open
      full screen, pinch/double-tap up to 5×, lines on/off, corner chips. **Owner: try it** on the phone (gestures can
      only be checked there).
- [x] **card-videos25** (full-art holo on the red mat, first recording with the tilt dial): every direction covered at
      11–13° on both sides, nothing near "too far"; the card was found in only 14 of 55 front frames (busy art):
      fixed in the detector (27–29), see CLAUDE.md. Close-ups all lined up, no false creases. The surface check covers
      only ~2% of a full-art holo front (all of it "busy"), as before for holo.
- [x] **Friend's review**: overview page, test build (`assembleDebug -PphoneOnly`) and `docs/REVIEWING.md` shared;
      feedback received (Nov 29): go ahead and merge the new look.
- [x] **Owner: feel the vibration** (Settings → Feedback → Vibration on): a short click for each tilt direction
      (diagonals too), a stronger one when the 8th fills, nothing extra when recording then stops; also scanning
      (card found / saved for later / not found). It now drives the motor directly, so it should work even with
      the phone's touch vibration off. Say if any is too weak or too strong.
      Owner (Dec 1): working as expected.
- [ ] **Surface check misses scratches the tilt didn't light up.** On the knife-scratch card (B, C real; A not):
      card-videos19 scores A 5.5–6.9, B 1.3–2.1, C 4.0–5.4; card-videos24 A 0–1.1, B 4.2–6.3, C 1.7–4.6 (5, 6 and
      15 fps alike, so more frames isn't the fix). A scratch only shines when the torch's reflection crosses it at
      the right angle for its direction, and each recording covered only some tilt directions (c19 right/top/left/
      bottom; c24 bottom-right/bottom/bottom-left/left; none toward top-left or top-right), because the live
      check that asks for each side is off at 4K on the S26 (fixed 10 s, no guidance). A (c19 only) was probably
      dust or a hair at the time. Fix built: tilt guidance from the motion sensor (above). **Owner:** re-record
      the knife-scratch card with it so the scores of B and C can be compared.
- [ ] **Video settings experiment: no clear gain.** Stabilisation off + 150 Mbit/s (3× the file) vs the usual
      video: same curl and corner height, same outline agreement on the flat card (worse on the folded one: 11 vs
      12 of 12 views; fine glare alignment 10 vs 30 of 46), scratch scores mixed (phone 3.9 vs 2.9, offline 4.9
      vs 5.6), close-ups mixed (55 vs 43 frames lined up on one card, 49 vs 53 on the other), gyro agreement no
      better. Proposed: switch the debug default back to the usual video (keep the switch).
- [x] **The surface check covers ~10% of most cards** (owner, video4: a plain non-holo card, "it did not scan the surface
      at all"). It ran, but it leaves out everything within 0.8 mm of printed detail and every "busy" area, because
      misaligned print there looks like scratches; on a card with textured art and a mottled background that leaves
      ~10% (video1: 6–7% of a holo front and of a back). The result page hatches the rest and says "Nothing caught the
      light in the plain parts", which reads as not scanned. Owner's choice: say how much was checked. The section and
      the PDF now say "Checked 10% of the front. The rest is busy print or close to the edge, …". Owner (Dec 1): the
      surface check worked on a non-holo card. Checking busy print itself stays an open idea (research, not promised).
- [ ] **Surface check tuning**, once the recordings above exist: false marks per side (card backs flag a
      few printed spots), and the threshold (score 4).
- [ ] **Shallow dents** aren't found (they score like noise). Idea: join the 2 mm line pieces into longer
      curves. Not promised to work.
- [x] **Corners "–" after a detailed check** (video1, Nov 30: all 8 corners "couldn't be lined up" though the
      pictures were clear). The close-up tilt dial rocks the phone, so the corner moves across the frame; the line-up
      only kept frames close together (2–5 of 9–11), and the front's scale (29–36 px/mm, filmed a little further away)
      was below the accepted range. Now print-placed frames are kept wherever they are, the range starts at 25, and
      ~16 frames are taken from each ~3 s close-up. Offline on video1: 13–16 frames per corner, all corners graded.
- [x] **Corners graded on the phone** (video3, Dec 1, build 2245847): all 8 corners lined up and graded.
- [x] **The copyright line read as a scratch** (video3, owner): the text in the front's silver bottom border shines
      at some tilts, so it looked like a light-catching scratch (17 × 1 mm, ~3–4 points off the bottom edge). An
      angle mark running along the edge over steady printed detail is now taken as print.
- [x] **Corners and edges on the phone** (owner, Dec 1, build d2d2554): corner and edge detection worked. Tell me if a
      real scratch along printed text is ever missed (the print rule can't tell those apart).
- [ ] **Fewer frames in the bottom close-ups** (video3: 5 of 15 lined up for both bottom corners, and the bottom-right
      matched the print in none): enough to grade, but worth a look with the next recording.
- [ ] **Older recordings** (card-videos8–25) aren't on this PC, so the close-up change couldn't be re-checked on them;
      if they're still somewhere, put them back in `D:\Slabless Videos` and I'll compare.
- [x] **Done and Close did nothing on the analysing screen** (owner, Dec 1): started from the Grades tab, switching to
      Grades saved that tab's screens (the analysing screen among them) and put them straight back. The screen is now
      closed first (`leaveAnalysis`, tested with the app's routes: from Grades, from Home, from a notification).
- [ ] **"Record again" right after a failed close-up**, instead of finding out at the end.
- [ ] **Holo confetti and glare speckle** still read as small persistent marks in the close-ups
      (a colour rule there risks missing whitening on blue backs).
- [ ] **Live check at 4K:** the S26 records 4K without the camera live check (CameraX lowers the video to
      720p with its extra stream). Tilt, auto-stop and ticks now come from the motion sensor; what's still
      missing there is the "card in the frame / edges seen" check. Idea: run it on preview snapshots instead.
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

### Look

- [x] **Whole-app refresh** (approved mockup): Inter + JetBrains Mono, quieter colours, the slab label for grades, flat
      lists, a 3-column theme grid. Merged into `main` after the friend's review (Nov 29).
- [x] **Owner: try it on the phone** (text size, the theme grid, the slab labels on Home, Grades, the card page and the
      result page). Screens the mockup didn't cover (scan, search, pre-grade recording, sheets) only picked up the new
      fonts, buttons and corners; say if any looks out of place.
      Owner (Dec 1): everything looks good.
- [ ] **Owner: check the new app icon** (Open slab, blue/orange/white) on the home screen, in the app drawer, on
      the splash screen and with Android's themed icons on (wallpaper colours). Different launchers cut the icon to
      different shapes (circle, squircle): say if the card gets clipped anywhere.
- [x] **Owner: watch the launch animation** (close the app fully, then open it; Android 12+): the card should sit in
      the case for a moment, then pop out. It keeps the launch screen up ~0.85 s (0.4 s in the case, owner asked for a longer hold); say if that feels slow, too fast or
      gets cut off.
      Owner (Dec 1): looks good.

### Your data

- [x] **Backups with pictures** (approved mockup): Export asks "Collection and pictures" (a zip, the default) or
      "Collection only" (the JSON), with the size of each. Restore takes either, and puts pre-grade pictures back.
- [ ] **Owner: try a backup with pictures** on the phone: export with pictures, then restore it, and check a
      pre-grade still has its pictures. (Pictures lost in the Nov 28 reinstall can't come back: that backup had none.)

### Check a photo

- [x] **Check a photo** (approved mockup): gallery photo(s) → centering, card link, corner/edge crops to look at.
- [x] **"Couldn't open the front photo"** (owner, Dec 1, S26): Android's older decoder returned nothing for the photo
      (most likely a HEIF or HDR photo). Photos are now read with `ImageDecoder` (JPEG, HEIF, AVIF; the turn applied),
      HDR pixels converted to 8-bit, the old decoder kept as the fallback.
- [x] **Owner: try it** with a few photos (straight above, plain surface; also one at an angle and one in a sleeve) and
      say how the centering compares with a video check of the same card.
      Owner (Dec 1): photos open now. If one ever doesn't, the phone's log names its file type (tag `PhotoBitmaps`).
      Owner (Dec 1): working so far.
- [x] **"Use photos instead" on the pre-grade camera** (approved mockup): a pill under the front's instructions, and a
      button under "Allow camera" when camera access is refused; from a card page the photo check is linked to that card.
- [x] **Owner: try it**: the pill on the camera screen (does it sit clear of the outline on your phone?), and refusing
      camera access once to see the other screen.
      Owner (Dec 1): the camera screen looks good.
- [ ] **Corners and edges from a photo?** Tested (Dec 1) on 243 single frames of the video1–4 close-ups (one frame =
      one photo: one light, no tilt) against the app's multi-frame result for the same corner. All four cards are
      clean. Corners: same grade in 96% (4 frames gave 9 instead of 10, 5 missed a small mark the video found).
      Edges: 20% of single frames flagged a mark the video ruled out (glare, foil sparkle, the copyright line), which
      would cost that edge 1–2 points; three photos together agreed only slightly more often (76% vs 74%). Creases
      can't be judged from a photo. Limits: frames decoded at half detail on the PC, video frames have motion blur
      a photo doesn't, and no damaged card, so missed damage is untested. Possible next step: grade corners from a
      photo (low confidence) and keep edges as crops to look at. **Owner:** to test it properly, photos of a few
      cards (straight above, full resolution, one damaged card if you have one) plus a detailed check of the same
      cards.
- [x] **Sharing a photo check** uses the video report's pages (sub-grades, method); it should say "from a photo" and
      leave out what wasn't graded.
      Owner (Dec 1): looks good as it is.
- [ ] **Cards in a slab** (friend's ACE slab): the card finder takes the case's inner holder for the card. After
      Saturday's video: look for the card inside the holder (centering only through the case).

### Small

- [x] **Collection as a grid** (approved mockup): List / Grid switch on the Collection tab, remembered; 3 pictures per
      row with name, value and ×N.
- [x] **Owner: try the grid** with your real collection (pictures, long names, cards without a picture yet, selecting
      by long-press).
      Owner (Dec 1): looks good so far.
- [x] **Android design guidelines review** (Dec 1): mostly followed. Fixed: at Android's largest text size the
      Collection header squeezed its title (Sort and List / Grid now have their own row) and the camera screen's
      instructions and buttons covered the outline and cut off text (overlay text now grows only to 115%, the photo
      pill wraps, the Detailed check switch keeps its room); List / Grid buttons and binder colour swatches are now
      48 dp touch targets.
- [x] **Camera controls in the top bar** (approved mockup): How to scan and the torch moved to the top bar, the
      front's instructions are shorter, and only Detailed check and Record sit under the outline. At normal text size
      nothing covers the outline on an S26-size screen (before, the Detailed check panel covered its bottom edge); at
      the largest text size the edges just touch.
- [x] **New camera screen tried** (owner, Dec 1): the help icon is easy to find and the torch is where expected.
- [ ] **Tablets and foldables:** pages stretch to full width; the guidelines want a capped content width and a side
      navigation rail on wide screens. Needs a mockup.
- [ ] Maybe: a **"Select" button** on Collection (multi-select is long-press only; TalkBack has the action), a
      **Stop** action on the "Analysing" notification, **app shortcuts** (long-press the icon: Scan a card, Pre-grade).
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

Drafts for the Play Console are in `docs/play-store/` (privacy policy, store listing, Data safety answers, content
rating, permissions and foreground-service declarations), with placeholders like `[YOUR NAME]` for the owner.

- [ ] **Owner: review the drafts** in `docs/play-store/`, fill in the placeholders, and decide the one open Data
      safety question (declare the card lookups sent to TCGdex as shared search history: recommended).
- [x] **Foreground service type:** `dataSync` dropped (meant for data transfers). `mediaProcessing` on Android 15+;
      on Android 14 and older the analysis is ordinary WorkManager work (no ongoing notification, "ready" still comes).
- [ ] **Owner: record the short screen video** Play asks for with the foreground-service declaration (an Android 15+
      phone, a detailed check; steps in `docs/play-store/app-content.md`).
- [ ] **Host the privacy policy** at a public URL (GitHub Pages from `/docs` is the simplest).

- [ ] Play Console: fill in the foreground-service declaration (`mediaProcessing` only) from
      `docs/play-store/app-content.md`.
- [x] Privacy policy drafted (`docs/play-store/privacy-policy.md`): on-device data, TCGdex requests, ML Kit usage
      metrics, Android's own backup.
- [ ] Store listing drafted (`docs/play-store/store-listing.md`); still to make: feature graphic and screenshots
      without trademarked names or card artwork (same rule as the app).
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
