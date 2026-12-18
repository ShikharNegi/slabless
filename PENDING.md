# Pending

What's still to do, in one place. Finished items are removed (their details are in `CLAUDE.md` and the git
history). Updated with every change that adds or finishes an item (see the rule in `CLAUDE.md`).
Last tidied: 2 Dec 2026.

## Waiting on the owner
- [ ] Look over the new default theme (logo blue + orange, light and dark) and #700 Ribbon on the phone.

- [ ] **Worn-corner card, full result:** re-graded on the spare (video6, Dec 5): the big bottom-right chip was found
      but the small bottom-left fleck wasn't; now fixed (back corners 10 / 10 / 9 / 7 from that recording). Pre-grade it
      once more on the spare with this build and say whether the result feels right. The main phone (Play build) gets
      the fixes with the next Play upload.
- [ ] **Scan the full-art cards again** with this build (Dec 6 fixes from the debug scan log; second round, Dec 6
      evening: anniversary reprints read with a misread total and a full-art card whose number found another card): the 119/086
      SIR should now be found, the 115/084 SIR should come up as itself, the Classic Collection 57/111 card should
      offer the 30th reprint, and other sets' "57/111" cards should be gone. Try a few more SIR/IR cards
      and send `Android/data/app.slabless/files/debug-scans/` again if any are wrong (the log's NOTE lines show how
      each candidate scored and why).
- [ ] **Scan text, labelled real lines** (Dec 17–18, local only: card names keep it out of the repo):
      `F:/Slabless/scan-frames/labels/` (README there) holds every distinct OCR line of the owner's debug scan logs
      with what it is (name, HP, attack, rule box, junk ...), labelled by a script against TCGdex plus the local model.
      `ZzNameGuesser` (not committed) replays those frames through the name guesser; `ZzScanCorpus` takes `ZZ_STRIP=1`
      to replay the logged readings as today's guesser would clean them. After new debug scans: rerun
      `tools/build_blocks.py`, `fetch_cards.py`, `label.py run`, `label.py merge` there. Next ideas: use the labelled
      roles to test the attack/HP evidence the scorer reads, and the number line misreads.
- [ ] **Scan scoring, next steps** (agreed Dec 6): (3) a test run over a few hundred TCGdex card pictures shown to the
      scanner, to measure how often the right card wins (harness written, not committed: `ZzCardPictureBench`, an
      instrumented test started with `adb shell am instrument`, never `connectedAndroidTest`, which uninstalls the app
      and its data; results in the app's `files/scan-bench/`); (4) replay corpus of the owner's logged scans
      (`F:/Slabless/Test Videos/scan-corpus/cases.tsv`: log, the phone's LOOKUP time, right card; `ZzScanCorpus`, not
      committed, TCGdex answers kept in `http/`, compared with the last run). Dec 7: 66 of 68 right (alone or in Pick
      version); the 2 misses are lookups made just after switching cards, scored with the previous card's text (the
      text window keeps 5 s): clear it when the number read changes? (5) picture comparison when the text can't decide.
      Picture test on older cards (Dec 7, 150 cards, 3 per set, series base…xy): 89% right (86% alone); with a steady
      number 99% (102 cards); the misses are all cards whose number was never read (48, 60% right). Fixed (Dec 7): the
      name guess on old layouts, and name-only lookups narrowed by the HP read. Re-run on the same 150: 94% right (was
      89%), no-number cards 84% (was 68%), 7 fixed, none broken. Left (8): old promos whose small number is never
      read (DP10, BW46, plain "31"), a rules line taken for the name ("Baby … counts as a Basic …"), misread numbers
      ("6/109" for 68/109, "29/212" for 79/112), a "M …" mega name read glued ("MVelvetail"-style).
      Large picture test (Dec 7, 1,000 cards on the spare phone, weighted to sv/swsh/sm/me, every era in; two disjoint
      halves by card id: tuning seed 11 / check seed 12, `ZzCardPictureBench` args `half`, `perSeries`, `tag`): 96% right
      in both halves (91% alone, 4% Pick version), 2.8% wrong, 0.9% not found. Number read steadily (753): 99% right
      (sv, me, swsh, xy, bw 100%; older base..hgss 97%). No steady number (247): 87%. Single confident answers wrong:
      17 of 933, and in every wrong answer the right card was never a candidate (right answers' lead over the next is
      ≥ 1.5), so `CONFIDENT`/`KEEP_MARGIN`/`MIN_SCORE` alone change nothing. Repeating failure kinds:
      (a) a misread or shortened number ("5/64" for 51/64, "062/103" for 067) finds another printing with the same name
      and that number in a set with another printed total; name 3 + number 3 = exactly 6 = `CONFIDENT`, so no further
      search (8 of 37 misses). TCGdex can filter `cards?name=…&set.cardCount.official=eq:T` (checked: one request gives
      the name's printing in the sets printing that total). (b) no number read and a name with many printings: only
      ~8–10 get scored, the right one isn't among them, one is picked by name alone, or a same-text reprint wins
      (~11). (c) letters glued before the name with no number ("AEGAMVelvetail", "BASIG …") → not found (~5).
      One-offs: a rules line or illustrator line taken for the name (4), POP sets all printing "/17", a promo
      read "RAPID". Bench run on the phone: `files/scan-bench/` (report-tune/check.tsv, scores-*.txt, misses-*/; the
      first run's files end in 0). Fixed (Dec 7) all three: (a) not confident when the best card's set prints another total,
      then the name searched by printed total; (b) no number and nothing but the name fits → every printing of the name
      as pictures (Pick version grid, mockup approved); (c) glued capitals / a junk first word cut off the name. Tuning
      half 96% → 98% (12 fixed, 1 broken), check half 96% → 98% (8 fixed, 1 broken); owner's 68 real scans 66 → 67
      right, none broken. The 2 broken, both one-offs: a shiny vault card with 3 other printings of the same text (only
      those 3 fetched), and a category label ("… Tool") read as the name, where the new spelling now stops the name
      search at another card. Left: Waiting → Pick (`MatchPicker`) still shows a long list as rows, not pictures; a
      same-text reprint with no number read still wins alone (3 of 1,000).
      Owner's top-loader scans (Dec 7 evening, `scans-dec7` in the corpus): glare off the loader hides the number line.
      Fixed: a tap reused the previous card's number (read as it left the frame) for the next card: now only when the
      name read with it agrees (`withRecentNumber`); an "i" read as "l" in a name that found nothing is tried with one l
      swapped at a time. Corpus now 70 cases, 68 right; the 1,000-card halves unchanged (98% each). The "l" case now
      finds the name but answers the regular printing for the special illustration rare: same name, HP and attacks,
      no number read (the same-text kind above; showing every printing whenever a no-number winner has same-text
      siblings would fix it, at the cost of a pick list for those scans). Request volume: replaying ~60
      scans in a row made TCGdex answer 503 to everything for a few minutes (Dec 6); the low-score fallbacks add name
      searches, so watch for "waiting" rows when scanning fast, and cache card details for the session if it shows.
      A full-art card whose number is never read (a short-named ex SIR in the 30th set) still offers every printing of its name
      in that set: the illustrator, when read, is the only text that tells them apart. Also: tray retries, waiting
      scans and the pre-grade card link don't pass the text read yet (they score by number and name only).
- [ ] **Slab video** (a friend's ACE-graded card in its slab): quick check (Detailed off), front and back, then upload
      the debug videos (`scan_*.mp4`, `.txt`, `_motion.csv`) as `card-videos26-slab` with a screenshot of the ACE
      report's grades. Needed for slab mode (below) and the first comparison with a professional centering grade.
- [ ] **Pre-grade against real grades:** pre-grade each card of the next submission (detailed check), then compare
      with the grades that come back; also pre-grade one card 5 times to see how much the estimate moves. A few
      cards are pre-graded; their grades come back after a card show (Dec 1). Dec 14: waiting for a card show to be
      announced to submit.
- [ ] **Re-record the knife-scratch card** (card-videos19/24) with the tilt dial: earlier recordings missed scratch B
      or C depending on which directions were tilted (a scratch only shines when the light crosses it at the right
      angle). With all 8 directions both should score.
- [ ] **Photos for "corners and edges from a photo"** (below): a few cards photographed from straight above at full
      resolution, one damaged card if possible, plus a detailed check of the same cards.
- [ ] **Re-scan the Pitch Black card (089/084)** that read as "089/080": the scanner should now find it by name and
      number; also re-run its pre-grade (or the link's "Find the card") and check it links straight to it.
- [ ] **Card linking offline:** pre-grade a card with no connection; it should link once you're back online.
- [x] **New app icon:** (owner, Dec 13: done) home screen, app drawer, splash, and with Android's themed icons on; say if a launcher's shape
      (circle, squircle) clips the card.
- [x] **Backup with pictures:** (owner, Dec 13: done) export with pictures, restore it, check a pre-grade still has its pictures.
- [ ] **Folded corners:** tell me if a crease is reported that isn't there, or a clearly visible fold isn't flagged
      (keep that recording).
- [x] **Decided (owner, Dec 13): keep it as it is.** Debug builds (the S24) record with stabilisation off at 150 Mbit/s
      (Settings → Debug, default on); Play builds always use the phone's usual video. Both work for the owner.

## App work
- [x] **Offline: a set page's card you don't own couldn't be added** (owner, Dec 9: "You're offline"). Now stored from the
      set's card list (name, number, picture, no prices) so the page opens and + adds it; prices and versions come with the
      next refresh online. The copy stays "Variant not set" until changed with ⋮.
- [x] **Classic Collection reprints show their original's picture** (owner, Dec 9), named "(reprint)".
- [x] **30th Celebration's page shows its Classic Collection at the end** (owner, Dec 10).
- [x] **Full-art fronts: centering from the print** (Dec 11; see CLAUDE.md "Full-art centering"). Over the owner's 4
      cards on a dark and a light mat the two now agree within 3 points (top/bottom had differed by up to 18).
- [ ] **Owner: pre-grade a full-art card on the S24 with this build**, online and linked to its card; a few seconds after
      it's linked (Detailed check: after its close-ups are analysed) the lines should sit on the printed border. Pre-grades made before can't be measured again.
      Limit: a picture whose outline was off by several mm still shows the card cut off.
- [x] **"Update available" on Home and "What's new" after an update** (owner, Dec 11). Version raised to 0.3.0 (code 4).
- [ ] **Owner: check the update banner** on the S26 at the release after 0.3.0 (Play only shows it for a newer version
      than the one installed, and 0.3.0 is the first that asks).
- [x] **Owner: before uploading 0.3.0**, check the Data safety form in Play Console against
      `docs/play-store/data-safety.md` covers the update check (Play: device metadata, app version).
- [x] **Picking the card comes first on the pre-grade report**, with why it matters for full-art cards, and Grades says "Pick your card" (owner, Dec 11).
- [x] **Pre-grade report: why a corner or edge lost points is said in its own section** (owner, Dec 11), not at the top.
- [ ] **TCGdex: the 30th's B/G/R cards' pictures are missing on their server** (the list points to them, 404): tell
      TCGdex with the MEP pictures; the app shows its empty frame meanwhile.
- [ ] **Owner: check the 30th Classic Collection on the S24**: open the set (pictures fill in over ~30 s the first time),
      then a card page; say if any shows the wrong original. MEP promos and the Mega Evolution Energies still have no
      pictures (TCGdex has none, no permitted source): name tiles or TCGplayer pictures still to decide.
- [ ] **Owner: check it on the S24**: flight mode → Collection → Sets → a set → a card you don't own → +.
- [x] **Owner: try the binder widget on the S24** (Dec 13: works, prices and Top Loaders too) (Dec 13): long-press the home screen → Widgets → Slabless, add the
      small and the wide one, pick a binder and 30 s; check the cards flip, prices on/off, a tap opens the card, Edit,
      and how it looks in a dark theme. Widgets can only be checked on a phone.
- [x] **Owner: check the screen transitions on the S24** (Dec 13: look good) (Dec 11): opening a screen slides it in from the right, Back
      slides it out, the back swipe drags it right, tabs fade through (Dec 13 fix after the owner's screen recording:
      the swipe still shrank the screen, tab fades were abrupt). Was: **Back/forward screen transitions look wonky** (owner, Dec 9): going back to a previous screen animates
      oddly. Fixed: Android's default 700 ms cross-fade of see-through screens.
- [x] Play Store graphics regenerated (Dec 9) in the default theme and the new look (floating bar, grid Collection).
- [x] Owner uploaded the 8 new screenshots to the Play listing (Dec 14).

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
- [ ] **Thin tip whitening** (a sliver along the rounded corner's curve, under 0.8 mm²) still isn't flagged: the rim
      rule drops it, because clean corners' rims read the same (0.3–0.54 mm² on video1–4). Bigger white corners are.
- [ ] **Holo confetti and glare speckle** still read as small persistent marks in the close-ups (a colour rule there
      risks missing whitening on blue backs).
- [ ] **Fewer frames in the bottom close-ups** (video3/4: 5–6 of 15 lined up, and the bottom-right matched the print
      in none): enough to grade, worth a look.
- [ ] **Older recordings** (card-videos8–25) aren't on this PC, so the Nov 30 close-up changes weren't re-checked on
      them; if they're still somewhere, put them in `F:\Slabless\Test Videos`. Also needed to re-check the Dec 8 surface
      print rule (along-print only): card-videos19's back scratch still found, c14 back damage, clean backs c16/c17
      still clean.
- [ ] **A tester's feedback (voice note, Dec 8): get their pre-grades first** (share → Full report (PDF), plus
      which build). Nothing to replay without videos: a Play build keeps none.
      - Card in a sleeve: the outline went round the sleeve, not the card. Owner (Dec 9): no sleeve detection, set the
        expectation instead: the tutorial's first step now says to take the card out of its sleeve or top loader.
      - Same card out of the sleeve: the back always came out 10. Looked into Dec 9 (no tester files, so the owner's
        12 pre-grades on the S24): it's the back's centering. Backs are allowed up to 75/25 for a 10 (grading
        convention), and every back measured 51–56% (lines checked on the saved back pictures: on the border's inner
        edge, right). The back's corners and edges are only graded in a Detailed check (owner's: back corners 7–8 in 5
        of 7); in a quick check the back gives only centering (10) and Surface (9). Not a bug. Possible: say on the
        result page that backs are allowed up to 75/25, and that a quick check doesn't look at corners and edges.
      - Some cards: left/right centering looked wrong. The card is the 30th's reprint of an e-Card-era card. Checked
        Dec 8 (owner ran the tester's photo through Check a photo on the S24, pre-grade 12): the app measured what's
        printed (front L 7.25 / R 3.20 / T 3.10 / B 6.50 mm; by eye on the saved picture ≈7 / 3.2 / 3.4 / 8). The
        layout itself is lopsided: the e-Reader dot-code strip widens the left and bottom borders, so "69/31" is the
        design, not a miscut. Collectors judge these by the top and right borders against the official template
        (forum, not grader policy).
- [x] **e-Card layout centering** (built Dec 8, mockup approved; see CLAUDE.md "e-Card layout fronts"). The tester's
      card reads 52/48 · 50/50 (Front 10) instead of 70/30 · 68/32.
- [x] **Owner: re-check the tester's e-Card card** on the S24 (Dec 9: works). Not covered: the era's
      trainer/energy layouts and other dot-code layouts.
- [ ] **Tester feedback, still open:**
      - A small dent on the back of two cards wasn't found. Expected today (shallow dents score at noise level, the
        page says so and points to Add a flaw), but check whether those pre-grades had a back surface check at all.
- [ ] **Owner: try "Remember this spot" on the S24** (built Dec 8, mockup approved): answer Not a flaw on the
      recurring back spots once (≈12,39 / 21,53 / 7.5,81 mm or turned round), tap Remember, then pre-grade another back:
      those marks should show under "Seen before". Check that a real crease (card 8's back, 39.6,35.5 mm) isn't on a
      remembered spot; re-record it so it can be replayed (`video7` holds only card 11's back).
- [ ] **Remembered back spots aren't in backups** (DataStore only): add them to the backup file if the owner wants them
      to move to a new phone.
- [ ] **Owner: look at the surface marks on the worn card's back** (video5/video6, the same card): with the Dec 8 rule
      they flag 42,35 / 44,62 / 54,31 mm (video5) and 6,5 / 45,40 / 49,9 / 44,62 mm (video6). Real wear or print?
      The 44,62 one shows in both recordings.
- [ ] **Centering on full-art cards whose art matches the border** (Dec 3, Pitch Black 089/084 front on a dark
      mat, `scan_1796326583907_front`): top read 4.0 mm (frames 3.9–4.8), real ≈2.5 mm (L 2.8, R 2.5, B 2.7 are
      right), so top/bottom showed 59/41. The light silver-white art along most of the top is within ~10 ΔE of the
      silver border, so only the right third (dark art) shows the border's end (pieces at 2.5 mm, 9 of 28); the
      rest end on the name text (4.6–4.8) or deep in the art, and the median of the pieces lands on those. "Earliest
      group of pieces" fixed it in 2 of 3 views but moved video1's bottom (copyright line in the border) 2.0 → 1.5,
      so nothing was changed. Ideas: a side whose pieces have no majority (largest group < ~40%) flagged as unclear
      like the outline check (needs a stored flag), or a lasting-change rule (text in a border returns to the
      border's colour). Needs card-videos8–25 to check against (above). Meanwhile Adjust lines is the fix.
- [ ] **"Record again" right after a failed close-up**, instead of finding out at the end.
- [ ] **Live check at 4K:** the S26 records 4K without the camera's "card in the frame / edges seen" check (CameraX
      lowers the video to 720p with the extra stream). Idea: run it on preview snapshots instead.
- [ ] Maybe: **"N to check" on Grades rows** for pre-grades with unanswered possible marks.
- [ ] Maybe: an **ML first step for finding the card** on busy surfaces (and recognising cards by picture): write-up
      in `docs/ideas/ml-card-finder.md` (Dec 13). Owner chose approach 4 (the model labels, the rules measure). Baseline
      measured (section 9: backs 98% of frames, fronts 74%, full-art holo fronts the gap).
      Labels done and 2 top-loader + 2 penny-sleeve recordings added (Dec 13): all 4 fail the outline check (finder
      jumps between holder and card edge). First label model (section 10, Dec 14): 30/32 right but confounded
      by the red mat. With 4 sleeved/bare pairs (40 recordings): the model finds top loaders only; the outline check
      flags all 7 holders and no bare card on the red mat (but 3 bare full-art fronts elsewhere). Owner: parked (not worth it for now).
    - Printing by picture (`docs/ideas/ml-card-finder.md` section 11, Dec 14): SIFT against TCGdex's small pictures
      picked the right printing 19/19 where TCGdex has a picture (one frame enough); a Classic Collection reprint
      without a picture lost to its original. The anniversary stamp separates them (section 12): a steady yellow spot the original's
      picture lacks, 5/5 reprint recordings, 0/19 false; only one reprint card tested (**owner:** a few more reprints,
      ideally with an original, would confirm it). On the scan screen's own frames (section 14, 19 lookups): right card first in all 11 where it was offered with a picture,
      and a poor match caught a lookup that answered the previous card. Built (Dec 14, `PictureMatch`).
- [x] Owner scanned with the picture check (Dec 14, S24): "much better accuracy", fast enough, reads cards in penny
      sleeves in a binder in bad light. Log: 13 checks, 5 printings picked by picture, 0.19–0.39 s each (one 0.96 s with
      a first download, one over 2.5 s and skipped), nothing held back as doubtful.
- [ ] **Owner, when convenient:** scan an MEP promo and an anniversary reprint with this build (both should still ask
      for the version).
- [x] **Tell anniversary reprints from their originals while scanning** (planned with the owner for Dec 15; built
      Dec 15, `StampCheck`, docs/ideas/ml-card-finder.md section 15). Tested on the frames already saved (9 reprint
      frames of 7 cards, 19 of other cards): the stamp found on 6 of 9 (6 of 7 cards), never on another card. Built **one way**: stamp
      seen → the reprint is chosen; not seen → Pick version as before. Changed from the plan ("clearly none → the
      original"): on one frame glare or a yellow border next to the stamp hides it, so that would have added a third of
      reprints as their original (3 of 9 frames).
- [x] **Owner scanned anniversary reprints with this build** (Dec 15, S24): all four picked by their stamp, including
      the one stamped beside a yellow border that the saved frames had missed (yellow 23.7–29 mm², threshold 20;
      0.26–0.91 s per check). Not tried: an original of a reprinted card (should still ask, never come up as the
      reprint), a reprint with glare over its stamp.
- [x] **Owner: upload 0.4.0 (version code 5)** (uploaded Dec 15; looks good on the S26 from Play) to closed testing: `D:/Slabless-release/slabless-0.4.0-5.aab`. Release
      notes = `RELEASES` in `WhatsNew.kt` (`Release.playNotes`): picture check, anniversary stamp, binder widget,
      screen transitions.
- [x] Two-half cards ("… LEGEND", the 30th reprints 019/020) weren't found at all (Dec 15): the app took a line of sideways attack
      text for the name. Replayed on ~21,000 logged frames: only that card's frames change, and each of its readings now finds the
      four printings on TCGdex, each reprint paired with its own half. A turned second read (the first plan) wasn't needed.
- [x] Owner scanned the right half on the S24 (Dec 15, 15:29): found, all four printings offered, the half told by its picture
      (126 points against 15), original and reprint of that half first. The owner checked the card: the right half has **no
      anniversary stamp**, so reprint or original is always picked by hand for it; nothing to fix.
- [ ] The left half is tested with made-up data only (the owner has just the right half): check it if a tester has one.
- [x] **Cards in German, French, Spanish, Italian and Portuguese** (owner, Dec 15; mockup approved and built Dec 17): the language is
      read from the card's text, kept per copy, shown as a small "DE" and correctable in review and on the card page.
- [ ] **Owner or testers: scan real cards in those languages** on the S24 build: only simulated readings were tested (150 cards:
      149 found, 144 with the right language). Full-art cards and old layouts are the likely weak spots; pull the debug scans.
- [ ] Other languages, not done: pre-grades read a card's number and name without its language (a foreign name may end in "pick
      which card"); 93 cards TCGdex lists in French only have no English entry, so they aren't found; the card picture is
      always the English one; there's one price for all languages (TCGdex has no price per language).
- [ ] **Japanese cards** (branch `lang/japanese`, Dec 18): lookup (`JapaneseLookup`, "ja@" ids), the bundled Japanese
      reader (`ReaderChoice`: one frame in 8 tried in Japanese, all frames once kana is seen; +2 MB of models) and the
      name guesser's Japanese labels. **S24 test, Dec 18** (`F:/Slabless/scan-frames/s24-dec18-ja2`): 6 of the 7 photo
      cards found at once by set code + number; the 7th offered 3 sets (the previous card's misread code was still in
      the text window: fixed, 00a603f, installed on the S24, not re-scanned). Japanese reader ~100 ms a frame (probe
      ~57 ms) on the S24. The set code box reads badly ("JM6", "OL" for M1L: handled). Rescan of all 7: all found.
      Pictures (no TCGdex ones for M1L / M6): English printing's picture where there is one (the 4 M1L cards), else the
      scan's camera frame (the 3 M6 cards: they need scanning once more, the earlier frames weren't kept). Left: merge
      to main once the owner is happy; waiting scans retried without the text lose the set code (number only: every
      set printing that total is offered); online search by a Japanese name; check that the trade picture and the PDF
      draw Japanese names (Inter has no Japanese letters; Android should fall back to a system font).
- [ ] Seen in the same S24 log (02:33, not Japanese): a German "Mega Glurak ex" read by name only (no number) came out
      "not found" six times in a row. Worth a look with the European-language lookup.
- [ ] **Simplified Chinese cards** (owner has some, set CSV10C): TCGdex lists zh-cn sets but no cards in them (Dec 18), so
      they can't be looked up. Owner to decide: manual entry (name typed, own photo, no price) or wait for TCGdex.
- [ ] Pre-grade link of anniversary reprints (any, not just halves): with the number read it links to the **original** (TCGdex
      numbers the reprint 019, the card prints 99/102: `pickByNameAndNumber`), and with only the name it asks. Needs the reprint
      offered beside the original, or the picture + stamp check on the pre-grade's front.
- [ ] Found while testing: two reprint frames (a reprint stamped at the left border) came from lookups that didn't
      offer the reprint at all, only the original, so the stamp couldn't pick it. Worth checking why `ClassicReprints`
      missed them (scans-dec6b, frames 1796591700677/702903).
- [ ] Picture check, not built yet: matching more than 40 candidates (name-only lookups); telling the original from its
      reprint when no stamp is seen (would need several clean frames, or knowing where the stamp sits).
    - Holo glint vs flaw by the light's colour (section 13, Dec 14): not usable on the phone's answered marks (it
      would have dismissed the one confirmed crease); the knife-scratch recordings agree: a real scratch on dark
      border reads coloured, and holo areas give no marks to remove. Dropped. Next if wanted: try it on scan-screen frames, then build it in the scan
      lookup (mockup first if the Pick screen changes).
- [ ] Maybe: **checking busy print** in the surface check (since Dec 8 it covers 42–65% of backs and 28–43% of fronts
      on the test recordings; holo and strong print outlines are still left out). Research, not promised.
- [ ] Proposed, not decided: **combined close-up pictures** for Corners/Edges/Findings (must fit the 1 MB budget).

### Dec 2: set progress, value over time, trade sheet, set-name search, Trade button, Grades search

- [x] Owner tried all six on the phone (Dec 2): everything looks good.

### Card data

- [x] **Links to the price sources' listings** (owner, Dec 6; built Dec 9, mockup A): Prices card on the card page.
      Both links opened the right product on the S24. Old notes:
      TCGdex gives each printing's Cardmarket `idProduct` and TCGplayer `productId`; `tcgplayer.com/product/<id>`
      works, Cardmarket's id link couldn't be checked from the PC (bot check). Mockup Dec 9 (claude.ai/artifact/8Jv6z3gES2RgDWPLhA8F8r):
      A = a Prices card on the card page (per printing, a tappable row per source), B = buttons in the ⋮ sheet. Waiting
      for the owner's pick, then a phone check of both links.

- [ ] **Owner: send TCGdex the MEP scans** (optional): TCGdex has no picture for any of the 112 MEP Black Star Promos
      (Dec 2026). Their FAQ (tcgdex.dev/faq) says pictures go through their Discord. Once added, they replace your own
      pictures in the app by themselves.

### Whole app

- [ ] **Tablets and foldables:** pages stretch to full width; the guidelines want a capped content width and a side
      navigation rail on wide screens. Needs a mockup.
- [ ] Maybe: a **"Select" button** on Collection (multi-select is long-press only), a **Stop** action on the
      "Analysing" notification, **app shortcuts** (long-press the icon: Scan a card, Pre-grade).
- [x] **Owner: try the new trade picture** (Dec 13: done) with 1, 2 and a few cards (HAVE and WANT), Story and Post, and share one
      to check the card pictures look sharp.
- [ ] Maybe: **smaller install** (feedback, Dec 4: ~45 MB installed, ~20 MB download): a slimmer OpenCV build. Not
      before launch; see `docs/feedback.md`.
- [ ] Lint: 6 "use the KTX function" suggestions in `ui/grades/share/PreGradeReport.kt`.
- [x] **Unit tests on Windows**: the 19 that always failed (`MigrationTest`, DataStore) pass.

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

- [x] Play Console set up Dec 3: app created (`app.slabless`, "Slabless: Card Collection", en-GB, Tools), content
      rating (Everyone / PEGI 3), target audience 13+, data safety (ML Kit diagnostics + device ID collected for
      analytics; card lookups as in-app search history shared with TCGdex), no ads / ad ID / financial features,
      foreground-service declaration (media processing, screen video on Drive), listing text and the eight
      screenshots uploaded, closed-testing release 0.1.0 (version code 1) sent for review.
- [ ] **Owner: closed test** (Dec 13: 12 testers in, day 7 of 14). When Google approves the release, send the opt-in link (Closed testing → Testers) to
      testers. Production needs 12+ testers opted in for 14 days in a row (new personal account); fewer can start
      now. Ideas: card groups, collectors' communities, tester-swap groups. Add testers' countries to the track (only
      India and Ireland were set). Then "Apply for production" (asks how testing went and what changed).
- [ ] Each new upload needs a higher `versionCode` (`app/build.gradle.kts`).
- [x] **Owner: upload 0.3.0 (version code 4)** (on the S26 from Play, Dec 11) to closed testing: `D:/Slabless-release/slabless-0.3.0-4.aab` (Dec 11, main at
      c43367d, upload key). Includes everything in 0.2.0.
- [x] **Owner: upload 0.2.0 (version code 3)** to closed testing: `D:/Slabless-release/slabless-0.2.0-3.aab` (Dec 9,
      main at 3779d71, upload key; the new look checked on the S24 by the owner). It includes everything in 0.1.1.
- [x] (Superseded by 0.2.0 if not uploaded yet) **Owner: upload 0.1.1 (version code 2)** to closed testing: `build/play/slabless-0.1.1-code2.aab` (Dec 7, from
      main at the scanner fixes; signed with the upload key). Release notes idea: "Better card scanning: misread
      numbers, cards in top loaders, and a picture list when only the name can be read." Phones: the S24 Ultra
      keeps debug builds (adb), the S26 Ultra only Play builds: once Google delivers 0.1.1, scan a few cards on the S26
      (the release build's camera/ML Kit path).
- [x] Upload key backed up off this PC by the owner (Dec 3). Created Dec 2 (CN=Slabless, Dublin IE, valid to 2054);
      `bundleRelease` signs with it (SHA-256 96:FC:EE:F4:…:E7:FA:12).
- [ ] **"Support Slabless" tips** (no paywall, nothing locked): voluntary one-time tips through Google Play Billing,
      e.g. under Settings. Needs a mockup, a Play payments profile and a Play test track. Before taking money: check
      the card pictures and names (IP) and TCGdex's and the price sources' terms.

## Ideas, not planned

- Optional "buy" links to Cardmarket/TCGplayer on the card page (affiliate programs, if their terms allow).
