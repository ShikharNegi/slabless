# Pending

What's still to do, in one place. Finished items are removed (their details are in `CLAUDE.md` and the git
history). Updated with every change that adds or finishes an item (see the rule in `CLAUDE.md`).
Last tidied: 1 Dec 2026.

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

### Whole app

- [ ] **Tablets and foldables:** pages stretch to full width; the guidelines want a capped content width and a side
      navigation rail on wide screens. Needs a mockup.
- [ ] Maybe: a **"Select" button** on Collection (multi-select is long-press only), a **Stop** action on the
      "Analysing" notification, **app shortcuts** (long-press the icon: Scan a card, Pre-grade).
- [ ] Lint: 6 "use the KTX function" suggestions in `ui/grades/share/PreGradeReport.kt`.

## Showcase (for the resume)

- [ ] **README pictures:** 4–6 phone screenshots with real cards (collection, scan, card page, a pre-grade result)
      and a short screen recording of a pre-grade. The owner takes them; they go in `docs/` and the README.
- [ ] **Walk through the code:** tours in `docs/code-tour/`, one part at a time, so every design decision can be
      explained in an interview. Done: the Home "Last pre-grade" card. Next: the scan flow, then the pre-grade pipeline.
- [ ] **Try the exercises** at the end of each tour (small changes to make yourself; Claude reviews them).
- [ ] **A write-up of one hard problem** (how glare is removed, or how the surface check tells a scratch from print),
      as a blog post or a page in `docs/`.

## Before publishing

Drafts for the Play Console are in `docs/play-store/`, with placeholders like `[YOUR NAME]`.

- [ ] **Owner: review the drafts**, fill in the placeholders, and decide the open Data safety question (declare the
      card lookups sent to TCGdex as shared search history: recommended).
- [ ] **Owner: record the screen video** Play asks for with the foreground-service declaration (an Android 15+ phone,
      a detailed check; steps in `docs/play-store/app-content.md`), then fill in the declaration (`mediaProcessing`).
- [ ] **Owner: make the repository public** (GitHub → Settings → General → Danger Zone → Change visibility). Ready:
      history checked (no videos, card pictures or secrets; only the test signing key, on purpose), an all-rights-
      reserved note in the README, the theme wording softened, commits from now on as Shikhar Singh Negi
      <slablessapp@gmail.com>. Older commits keep the previous address (owner: going forward only). Optional: a new
      test signing key (test builds would need one reinstall).
- [ ] **Owner: turn on Pages** (Settings → Pages → Source: "GitHub Actions"), then run the "Privacy policy page"
      workflow once (Actions tab): the policy is then at https://shikharnegi.github.io/slabless/privacy/, the URL for
      the Play Console. Name, email and date are filled in (2 Dec 2026).
- [ ] **Store graphics:** feature graphic and screenshots without trademarked names or card artwork.
- [ ] Check what a new personal developer account needs before production (closed test with testers).
- [ ] **Owner: back up the upload key** (`C:\Users\shikh\keys\slabless-upload.jks` and its password) somewhere off
      this PC. Created Dec 2 (CN=Slabless, Dublin IE, valid to 2054); `bundleRelease` now signs with it (SHA-256
      96:FC:EE:F4:…:E7:FA:12).
- [ ] **Owner: try the release build on the phone** (installed Dec 2 with `installRelease -PdebugSignedRelease`): R8
      problems only show at run time. Found and fixed at the first start: R8 had removed ML Kit's component
      constructors, so text recognition (scanning, card linking) never started; keep rules added in
      `app/proguard-rules.pro`. Still to check by hand: scanning, collection and card page, quick and detailed
      pre-grade with sharing, photo check, backup export and restore, themes.
- [ ] **"Support Slabless" tips** (no paywall, nothing locked): voluntary one-time tips through Google Play Billing,
      e.g. under Settings. Needs a mockup, a Play payments profile and a Play test track. Before taking money: check
      the card pictures and names (IP) and TCGdex's and the price sources' terms.

## Ideas, not planned

- Optional "buy" links to Cardmarket/TCGplayer on the card page (affiliate programs, if their terms allow).
