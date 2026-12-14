# A machine-learning first step: finding the card, and recognising it

*Idea write-up, Dec 13 2026. Nothing here is built or decided yet.*

## In one paragraph

Today every step that finds a card in a picture is hand-written image processing: edges, straight lines,
colours, and many rules on top. It is precise when it works, and it fails in known places: busy holo art, wood
grain, playmats with seams, sleeves and slabs. The idea is to add a **small trained model that looks at the whole
picture and says roughly where the card is**. The existing code then does the exact measuring, as it does now.
The model would make finding the card more reliable. It would not replace the precise part, because a model of a
size that runs on a phone can't place an edge to 0.1 mm. The same "find the card first" step would also open the
door to **recognising a card by its picture**, alongside today's reading of its text.

---

## 1. How it works today

### Finding the card (pre-grade, photo check, live check)

`CardDetector` (in `grading/`, OpenCV only) does this for every frame:

1. It finds edges in each colour channel. Dark-blue backs on dark mats differ in colour only.
2. It finds straight lines (Hough), ranks them by length × colour contrast across them, and joins broken pieces.
3. It tries pairs of parallel lines and keeps outlines with the card's real 63:88 shape, corrected for perspective.
4. It pushes each side out to the card's real edge (`isCardEdge`), rejecting pattern lines that run past the corners.
5. For busy cards it adds extra candidates:
   - the strongest perpendicular line pairs;
   - colour-mask outlines (`maskCandidates`: what isn't the table's colour), snapped onto edges.

After that, more hand-written steps make it precise:

- `EdgeRefiner` and its far pass settle each side to the colour change.
- `OutlineAgreement` lines the frames up by their print and drops frames whose outline disagrees.
- `CloseUpRegistration` does the same job for close-ups.

**Where it struggles**, from the recordings:

| Situation | What happened |
|---|---|
| Busy full-art holo (card-videos25) | Card found in 14 of 55 frames, though it was whole and sharp in most. 1,500 line segments, and the sides lost out. The extra candidates raised it to 27–29. |
| Wooden table (card-videos8–14) | Outlines landed on grain lines 3–9 mm out. 25–50% of front views agreed. |
| Red playmat with a stitched seam (card-videos22) | The right side was put on the mat's edge, 9–11 mm out, in half the frames. |
| Card in a sleeve (tester) | The outline went round the sleeve. |
| Slabbed card (friend's ACE slab) | The slab's inner holder was taken for the card. |
| Table edge parallel to the card, floor a similar colour | Known gap in the close-ups. |

Each fix so far has been a new rule. The rules work, but every one is tuned on a handful of recordings, and each
new surface can need another. This is the main argument for a learned step.

### Recognising the card (scanner)

The scanner reads text with ML Kit: the collector number ("125/197"), the name, attacks, HP and illustrator. It
then looks those up on TCGdex and scores every candidate on what was read (`CardScorer`). Most of the complicated
cases in `CLAUDE.md` exist because **the text can't be read**:

- the number is lost on busy full-art cards;
- the set code is glued onto the number;
- the printed total is misread;
- the name has junk attached;
- older layouts print the HP before the name.

When nothing usable is read, the user picks from pictures (Pick version).

---

## 2. The idea: a model proposes, the existing code measures

```
camera frame ──► small model (~320 px) ──► rough card outline (± a few mm) + "is it in a sleeve / slab?"
                                                │
                                                ▼
             existing CardDetector checks, EdgeRefiner, OutlineAgreement ──► exact edges (± 0.1 mm)
```

The model would be **one more candidate source** inside `CardDetector`, just like `maskCandidates` is now. Its
outline goes through the same checks: 63:88 shape, clear edges, colour across each side. A wrong guess from the
model is caught exactly as a wrong guess from the lines is caught today. If the model finds nothing, everything
works as it does now. That makes it safe to add and easy to compare: run the recordings with it on and off.

### What kind of model

The usual choices, for this job:

| Kind | What it outputs | Fit here |
|---|---|---|
| **Segmentation** (a "card / not card" mask per pixel; small U-Net or DeepLab-style) | A mask; the outline is its 4 sides | Good. Easy to train. The mask's sides feed straight into the existing snapping. |
| **Corner keypoints** (4 points, with a heat map per corner) | The 4 corners directly | Good. Also natural for slabs: the card's corners inside the case. |
| **Object detection** (a box around the card) | An upright box | Weak. It loses the card's angle, and the classic code already finds roughly where the card is. |
| ML Kit's generic object detection | "an object" plus a box | Not precise enough, and it doesn't know cards. |
| Google's ML Kit Document Scanner | Document corners, but as a full scanning screen | It is its own camera screen, not a step we can run on our video frames. |

**Recommendation:** a small segmentation model with an extra "sleeve / top loader / slab / bare card" label, ~1–3
million parameters, at 256–320 px. A corner-keypoint head can come later for slabs.

### How it would run on the phone

- **OpenCV's `dnn` module** (checked: it's in the OpenCV 4.14 Android library the app already ships). It runs an
  ONNX model on the CPU.
  - No new dependency.
  - The same code runs in the JVM unit tests (desktop OpenCV), so the model can be tested on the recordings like
    everything else in `grading/`.
  - A small model at 320 px should take roughly 20–80 ms per frame on the CPU. To measure on the S24.
- **LiteRT (TensorFlow Lite)**, the alternative.
  - Faster on the phone's GPU or NPU.
  - Adds ~1–3 MB and a second set of code paths that the JVM tests can't run.
  - Only worth it if the live check needs it.

### Training data, without collecting thousands of photos

1. **Synthetic pictures.** Card-shaped pictures are pasted onto random table photos with random perspective,
   blur, glare spots, sleeves (a slightly larger see-through rectangle), slabs (a thick frame with a label strip)
   and holo-like noise. The answer is known exactly, so there is no hand-labelling.
   - For the card faces, the repository already has `AbstractCards` (invented card art, used for the store
     graphics). It's safer than real card pictures; see licensing below.
2. **Your own recordings.** The debug builds already keep frames (`debug-videos/`, `debug-scans/`). In every frame
   where the outline check agreed (most frames on plain surfaces), the classic code's outline *is* the label. So
   the hundreds of frames on this PC label themselves.
3. **A held-back test set** of the hard cases above (c25, the wooden-table fronts, c22, the sleeve and the slab
   once recorded), never trained on, to judge the model honestly.

Training is done once on the PC in Python (PyTorch). The result is exported as one `.onnx` file in `assets/`.
Retraining is only needed when a new kind of failure turns up.

---

## 3. Advantages

- **Fewer frames lost on busy cards and surfaces.** A model looks at the whole shape at once and isn't drowned by
  1,500 line segments. More usable frames means:
  - better centering consensus;
  - better glare removal (it needs at least 6 lined-up frames);
  - a better surface check.
- **Sleeves and slabs can be told apart**, which hand-written rules can't easily do:
  - "Take the card out of its sleeve" could become an actual on-screen warning while recording;
  - slab mode gets the card's corners inside the case, not the holder's.
- **Fewer special rules over time.** A new surface means adding examples and retraining, not writing a new rule
  and re-checking every old recording against it.
- **A faster live check.** One model call at 320 px instead of the full line search could make
  `LiveCoverageAnalyzer` lighter. That might help with the 4K problem: today the S26 drops the live check to keep 4K.
- **Reusable for the photo check** and the card-picture flow ("A picture for …"), which use the same detector.

## 4. Disadvantages and risks

- **Not precise enough on its own.** At 320 px a whole card is ~250 px tall, so a pixel is about 0.35 mm. Masks are
  usually 1–2 px off at the edges, so ±0.5–1 mm. Centering needs ±0.1 mm, so the classic refinement must stay. This
  is by design, but it means the model adds code rather than removing much.
- **Harder to debug.** When a rule fails you can see why. When a model fails you can only add examples and
  retrain. The safety net is that its outline still goes through the same checks.
- **Domain gap.** A model trained mostly on synthetic pictures can be thrown by real glare, motion blur or
  surfaces it hasn't seen. Mixing in your real frames is what closes the gap, so the debug recordings stay
  important.
- **App size.** A 1–3 M-parameter model is 1–6 MB (half that as float16). The app is ~45 MB installed, and a tester
  already asked for smaller.
- **Licences.**
  - The popular YOLO models (Ultralytics) are AGPL-3.0, which doesn't suit a closed app. Use your own small U-Net
    trained from scratch, or Apache-licensed backbones (MobileNet).
  - Training on real card pictures from TCGdex raises an IP question (the naming/artwork rule). The model doesn't
    contain the pictures, but synthetic `AbstractCards` faces plus your own photos avoid the question entirely.
- **A new skill to look after.** Python, PyTorch, and exporting to ONNX are a new toolchain next to Gradle. It's
  well documented, and a good resume line, but it is more to maintain.
- **Time.** A first version is likely 1–2 weeks of work:
  - data generator: 2–3 days;
  - training and export: 2 days;
  - wiring into `CardDetector` and tests: 2 days;
  - comparison on the recordings: 1–2 days.
  More if the first model isn't good enough.

## 5. Would it help?

**Yes for finding the card, with a measurable bar.** What decides it is the recordings already on this PC. Before
any training, run the classic detector over every frame and count how often it finds an outline that the outline
check accepts, per surface. If plain surfaces are already ~95%+ and only holo / wood / mat / sleeve / slab fail,
those cases are exactly what the model is for. "Worth keeping" could mean:

- frames with the card on c25-type cards up from ~50% to 90%;
- no wooden-table front flagged as unreliable;
- sleeves and slabs labelled correctly;
- no recording measuring worse than today.

The biggest single win is probably **slabs and sleeves**. Today the plan for slab mode is more hand-written rules,
and those cases are where a learned step is clearly better.

---

## 6. Could it help recognise cards? Yes, as an extra clue

Once the card is found and flattened (which the model makes more reliable), its **picture** can be compared with
the pictures of known cards. This is "image retrieval".

### How

1. Flatten the card to a fixed size, and use the art window and the overall layout.
2. Turn it into a short fingerprint:
   - **Simple, no training:** a perceptual hash (a 64-bit summary of the picture's shape at 32×32 px). It's a few
     lines with OpenCV, but weak on glare and holo.
   - **Better:** an embedding from a small image model (MobileNet-sized, ~128 numbers per card) that puts pictures
     of the same card close together even under glare and angle.
3. Compare it with a **fingerprint index** of every card's picture.
   - ~20,000 cards × 128 numbers as bytes is ~2.5 MB, small enough to keep on the phone.
   - It's made on the PC from TCGdex's pictures, and refreshed when sets come out, for example as a file the app
     downloads weekly like the set list.

### Where it would help

- **Full-art cards where the number isn't read.** Today that falls back to a name search and often to Pick
  version. A picture match would usually name the exact card straight away.
- **As one more score in `CardScorer`** (say "picture matches: 3", next to name 3 and number 3), so a misread
  number can't win over a clear picture match.
- **Sorting the Pick version pictures** so the closest-looking one comes first.
- **Cards whose text OCR finds hard:** old layouts, foil text, other languages. The art is the same in every
  language.
- **Linking a pre-grade to its card** (`PreGradeCardLinker`). The flattened, glare-free picture is exactly what
  retrieval wants.

### Where it would not help

- **Same art, different printing.**
  - Holo vs reverse holo, stamps: a variant pick, which the app already handles.
  - The anniversary reprints with the original's art (Classic Collection): these tie today too and stay together
    for the user to pick.
  - Text and set symbol still decide these.
- **Offline, for brand-new sets** until the index is refreshed. Text reading still works there.
- **Cost:**
  - building the index means downloading every card picture once (~20,000 images). Check with TCGdex first; the
    roadmap says to keep request volume low;
  - hosting a derived index needs the same IP care as above;
  - recognising cards this way runs a second model during scanning.

**Recommendation:** treat recognition as a *second* project, after the card finder. Start with the picture match as
an extra clue, not a replacement for reading text. Text gives the exact printing; the picture rescues the cases
where text fails.

---

## 6b. Combining both: how they'd work together

The plan above is already a mix: the model guesses roughly, the classic code measures exactly. There are several
ways to wire them together, and they can be used together:

| Way | How | Good for |
|---|---|---|
| **Model proposes, classic measures** | The model's outline is one more candidate; the classic checks and refinement decide | Precision stays classic; nothing gets worse when the model is wrong |
| **Classic first, model as backup** | The model only runs on frames where the classic code finds no outline, or one the outline check rejects | Easy cards cost nothing extra; the model only works where today fails (c25, wood, seams) |
| **Cross-check** | Both run; where they agree, the frame is trusted more; where they disagree, try the other's outline through the checks, or flag the frame | Catching the "outline on a grain line 5 mm out" case, which passes today's checks but not the model's |
| **Model decides, classic measures** | The model answers questions rules can't (sleeve? slab? full-art? e-Card layout?); the classic code picks the matching rules | Sleeve warning, slab mode, centering rules per layout |
| **Text and picture together** (recognition) | OCR and the picture match each add points in `CardScorer` | Text names the exact printing; the picture rescues unreadable text |

**Recommended mix:**
- classic first;
- the model as backup and cross-check on the frames that need it;
- the model's labels (sleeve, slab, card type) on every recording, since they're cheap and rules can't give them;
- for scanning, text plus picture in one score.

This keeps today's precision and explainability (every grade still comes from measured edges, with reasons), adds
the model's robustness only where the rules fail, and keeps the extra time small, because most frames on a plain
surface never need the model. Each part can also be measured on its own against the recordings, so we keep what
helps and drop what doesn't.

## 7. Other ideas this opens up (later, maybe)

- **Glare masks** learned rather than set by brightness thresholds, for the glare-free picture and the surface check.
- **"Is this a real flaw?"** A classifier trained on your answers ("Not a flaw", "Remember this spot", confirmed
  flaws) to rank possible surface marks.
  - It needs a few hundred answered marks first.
  - It must stay explainable: the app shows reasons, never a black-box grade.
- **Live guidance:** "Card in a sleeve", "Too much glare on the left", "Move closer", while recording.
- **Card-type detection** (full-art, e-Card layout, trainer) to pick the right centering rules automatically,
  instead of `ECardLayout`'s hand-made test.

## 8. A sensible order

1. **Measure first (½ day, no ML).** Run the classic detector over all frames on this PC and tabulate the success
   rate per surface. This decides whether a model is worth it.
2. **Prototype in the scratchpad.**
   - Synthetic data generator plus a tiny U-Net.
   - Judge on the held-back hard cases.
   - Stop here if it doesn't clearly beat the classic candidates.
3. **Wire it in as a candidate source** in `CardDetector`, through OpenCV `dnn`, with a debug switch, and compare
   the recordings on and off (the usual "on all N recordings: X → Y" check).
4. **Sleeve and slab labels**: the sleeve warning while recording, and slab mode, once the slab video exists.
5. **Recognition by picture**, as a separate project:
   - check with TCGdex about the picture downloads;
   - perceptual hash as a quick trial;
   - then an embedding, as a scorer clue.

## 9. Today's baseline (Dec 13)

The benchmark is `FinderBenchmark` (an opt-in unit test) plus `scripts/finder_bench_labels.py`. It runs every
full-card recording on this PC through the finder and the side analysis exactly as the phone does: frames come from
ffmpeg, turned upright from the video's rotation tag. It writes the results to `F:/Slabless/finder-bench/today/`,
and every frame at 320 px to `frames/`: the input a model would see. As a check, its "frames with the card" match
the counts in the phone's own debug notes (for example 19 of 57 on both). Later builds find a few more than the older
builds that recorded them.

```
SLABLESS_BENCH_VIDEOS="F:/Slabless/Test Videos;F:/Slabless/recordings" SLABLESS_BENCH_OUT="F:/Slabless/finder-bench" \
  ./gradlew testDebugUnitTest --tests "app.slabless.grading.FinderBenchmark" --rerun
```

28 recordings: 22 fronts, 6 backs, all on plain dark mats.

| | Frames with the card found | Recordings found in under half their frames | Outline check failed |
|---|---|---|---|
| Backs (6) | 328 / 333 = **98%** | 0 | 0 |
| Fronts (22) | 866 / 1,172 = **74%** | 3 | 3 |

- The losses are almost all on the **full-art holo fronts recorded Dec 10–12**. Three recordings found the card in
  only 13 of 53, 19 of 57 and 26 of 59 frames.
- Three fronts failed the outline check: 4/12, 4/12 and 7/12 views agreeing. Their centering is left out of the
  estimate today.
- No border was measured as zero. Centering per recording is in `videos.tsv`, for later comparisons (there is no
  hand-measured truth, so changes are judged against today).
- Finder time: ~75–235 ms per frame on the PC, at ≤1280 px.
- Some "not found" frames are honest: the card is partly out of the picture while the phone moves. The labels and
  a look at `frames/` will separate those.

**By the owner's labels** (`labels.tsv`, Dec 13; every recording is a bare card: no sleeves or top loaders yet):

| Label | Recordings | Frames found | Outline check failed |
|---|---|---|---|
| Back | 6 | 98% | 0 |
| Regular front | 3 | 97% | 0 |
| Full-art front (a few are holo but not full art: no label for that yet) | 19 | 70% | 3 |
| Plain mat | 5 | 90% | 0 |
| Wood | 2 | 100% | 0 |
| Other surface (the back of a poster) | 9 | 81% | 1 |
| Patterned mat (the back of a mouse pad) | 12 | 70% | 2 |

The card matters more than the surface: full-art fronts lose about a third of their frames on any surface. The
two overlap, though (most patterned-mat recordings are full-art), so the surface's own share can't be separated
with these recordings.

**Cards in top loaders** (Dec 13, two quick fronts on the red mat; run `holders/`): the card was found in 31 of 56
and 40 of 57 frames, and both **failed the outline check**: 2 and 3 of 12 views agreeing, with outlines up to ~10 mm
apart. The finder jumps between the top loader's edge and the card's own edge, and the phone's saved view framed
the whole top loader. Today these recordings get no centering. This is the case approach 4's "in a top loader"
label is for: the rules can then look for the card's edge inside the holder's, or the app can ask for the card to be
taken out.

**Cards in penny sleeves** (Dec 13, two full-art fronts on the red mat; run `sleeves/`): the card was found in 51 of
53 and 21 of 60 frames, and both **failed the outline check** too: 7 and 5 of 12 views agreeing. The sleeve's edges
sit only a millimetre or two from the card's, so some views took one and some the other; the saved views show the
sleeve's open top above the card. So all four recordings in a holder lose their centering today, while bare cards on
the same mat don't. That is the clearest case for the labels.

**What this means for the model:** on plain mats the rules already work for backs. The gap is busy full-art
fronts, which is exactly where a model would help. The labels approach (4) can't be scored yet: none of these
recordings has a sleeve, top loader or slab. That needs a few new quick recordings (below). Surfaces per the owner's labels
above.

**Next for you:**
1. Open `F:/Slabless/finder-bench/labels.html`, pick the answers for each recording (about 5 minutes), click Save
   labels, and put `labels.tsv` in that folder.
2. Record a few **quick** pre-grades (Detailed check off) on the S24, for the labels to be tested on:
   - 2–3 cards in penny sleeves;
   - 2–3 in top loaders;
   - 1–2 full-art holo cards;
   - one on a wooden table or a patterned mat if you have one.

## 10. First label model (Dec 14): "in a holder" vs "bare"

**Setup.** This is a feasibility test, not a product model.
- Features from a pretrained image model (MobileNetV3, ImageNet weights, kept frozen), plus a simple logistic
  regression on top. Code: `F:/Slabless/ml/holder_probe.py`, run on the CPU in a venv at `F:/Slabless/ml-venv`
  (nothing added to the app or the repo's build).
- Input: the benchmark's new `crops/` (around the card found, ≤384 px). In the whole-frame thumbnails a sleeve's
  edge is only 1–2 px.
- Tested by leaving one recording out at a time, training on the other 31, and calling each recording by the mean
  over its frames.

**Result: 30 of 32 recordings right, but the red mat explains most of it.**

| Recording | Truth | Model (colour) | Model (black and white) | Today's outline check |
|---|---|---|---|---|
| Top loader 1 | holder | 0.96 ✔ | 0.93 ✔ | failed ✔ |
| Top loader 2 | holder | 0.95 ✔ | 0.96 ✔ | failed ✔ |
| Sleeve 1 | holder | 0.36 ✘ | 0.28 ✘ | failed ✔ |
| Sleeve 2 | holder | 0.89 ✔ | 0.57 ✔ | failed ✔ |
| Bare holo front on the red mat (video6) | bare | 0.82 ✘ | 0.86 ✘ | passed ✔ |
| 27 other bare recordings | bare | all ≤ 0.12 ✔ | all ≤ 0.09 ✔ | 3 full-art fronts failed ✘ |

- Every recording on the red mat scored high, holder or not, and the only bare front on it was called a holder.
  Black and white didn't help, so it isn't only the colour: the mat's look (stitching, texture) is enough. The model
  learned "red mat" at least as much as "holder". Holding out one recording at a time can't catch this, because all
  four holders share the mat.
- Top loaders look easy: their thick, shiny frame is very visible in the crops. Sleeves are harder: one sleeve
  scored 0.28–0.36.
- Today's rule (outline check failed) flags all 4 holders but also 3 bare full-art fronts. Taking "rule failed AND
  model says holder" would have caught 3 of 4 with no false alarm, but with the mat confound that number means
  little yet. (Superseded by the four pairs below: the rule alone has no false alarm on the red mat, and the model
missed a sleeve at 0.03.)

**What's needed to tell:** bare recordings on the red mat, ideally **the same four cards taken out of their sleeves
and top loaders** (quick check, Detailed off), and holders on another surface (a sleeve and a top loader on the
mouse pad or poster back). With those, the same test shows whether the model sees the holder or the mat.

**Matched pair (Dec 14, red mat): the same full-art card sleeved, then bare.** Retrained with both added
(34 recordings): sleeved 0.82, bare **0.70, called a holder** (black and white: 0.57 vs 0.66, the bare one higher).
The model can't tell this pair apart; it sees the mat. Today's outline check can: sleeved 6/12 views agree
(flagged), bare 11/12 (passed), and the edge refiner moved a side in 33 of 46 sleeved frames vs 6 of 43 bare. The
other three cards' pairs were lost (with Detailed check on, the debug folder's last 12 videos were all close-ups but
two); they need re-recording with Detailed off.

**All four pairs (Dec 14, red mat, 40 recordings).** Three more cards, each bare and sleeved (one in sleeve + top
loader), all full art.

| | Model (colour) | Model (black and white) | Outline check (views agreeing) | Share of frames where the edge refiner moved a side |
|---|---|---|---|---|
| Top loaders (3) | 3/3 ✔ (0.98–1.00) | 3/3 ✔ | 3/3 flagged (2–3 of 12) | 48–85% |
| Sleeves (4) | 3/4 (one 0.03) | 2/4 | 4/4 flagged (5–7 of 12) | 43–80% |
| Bare on the red mat (6, one a back) | 2/6 (four fronts called holders, 0.63–0.79) | 2/6 | 6/6 passed (10–12 of 12) | 0–14% |
| Bare elsewhere (27) | 27/27 | 27/27 | 24/27 (3 full-art fronts flagged) | 0–75% (full-art fronts up to 75%) |
| All 40 | 35/40 | 33/40 | 37/40 | |

**Verdict for now:** the model reliably spots top loaders and little else. For sleeves and bare cards on the same mat
it can't tell them apart. Today's code already does better on this data: the outline check flags every holder,
and on the red mat it raises no false alarm. The edge refiner's share separates them on the red mat, but not elsewhere:
busy full-art fronts on other surfaces reach 32–75%, as high as the holders (43–85%). Requiring both (outline failed
and refiner ≥ 40%) would drop 2 of the 3 false alarms but leave one sleeve (43%) on the line. So a "this card seems to
be in a sleeve or top loader" hint could be built from the outline check without any model, at the cost of
sometimes saying it about a bare full-art card. A label model would need many more recordings across mats, cards and
lighting to be worth it, and that's a bigger project than the hint.

## 11. Picking the printing by picture (Dec 14)

**Question:** when the text read finds the right name but several printings, can the camera picture pick the right one?
**Method:** no ML, the same SIFT print matching the close-ups already use. For each of 24 benchmark recordings whose
card is known (the app's pre-grade link made just after each recording, matched by time; two
matched wrongly and were corrected by eye; the 1000+ inlier counts confirm the rest), every printing of its name was fetched from TCGdex (3–38 printings,
the mobile game's left out, as in the app), with TCGdex's small pictures (the ones the Pick version grid shows). They
were ranked by SIFT + RANSAC inliers against the benchmark's card crops (≤384 px). Script: `F:/Slabless/ml/printing_match.py`.

| | Right printing first |
|---|---|
| Cards with a TCGdex picture (19 recordings, 7 cards, sleeves and top loaders included) | **19/19**, from 8 frames or from 1 |
| Margin over the next printing | 1 frame: ≥ 4.9× the inliers; 8 frames: ~10× |
| A Classic Collection reprint (5 recordings, one card) | 0/5: TCGdex has no picture of the reprint, so the same-art original won |

- The art tells printings apart easily: a different illustration shares almost no matched points.
- The one failure is the case the app also gets wrong. The fish card is the anniversary reprint (stamp at the right).
  The app linked it to the original 2 of 3 times, and the owner picked the reprint by hand once. Neither text nor
  picture can separate them when the reprint has no picture, and the stamp is small. So the picture match must never
  override when that can happen: the wrong card won by ~50× (1146 vs 20 inliers), so no margin can spot it. Pictures
  missing among the candidates is common: 2–6 per name here, and all MEP promos.
- Not covered at all: variants of one card (normal / holo / reverse holo; TCGdex has one picture per card), and a
  name read wrongly (the right card must be among the candidates the text found).
- Cost on a phone: one SIFT pass on the frame, plus one per candidate picture (small: 245×342). An estimate, not measured on a phone: a few hundred
  ms for 30 candidates, and the pictures are already loaded for the Pick grid.

**Not tested yet:** cards with the same art but a different set (non-anniversary reprints), and whether the frames
the scan screen uses (lower resolution, no card crop) match as well.

**Shape of the feature (not built):** after a lookup with several candidates, match the last good frame against
their pictures. Link the winner straight away only when **every** candidate has a picture and one clearly wins (e.g.
≥3× the next and enough inliers). Otherwise only sort the Pick grid by the score, best first.

## 12. Telling an anniversary reprint from its original by its stamp (Dec 14)

Classic Collection reprints carry a small yellow anniversary stamp that the original doesn't have, and TCGdex has
no pictures of the reprints. The test needs no logo picture stored (the asset rule): it compares the camera frames
with the **original's** picture and looks for a yellow spot the original lacks.
**Method** (`F:/Slabless/ml/stamp_check.py`): 16 benchmark crops per recording, each lined up onto TCGdex's large
picture of the original by SIFT + homography and gain-matched per Lab channel. Per pixel, the median difference over
frames is taken (glare and holo sparkle move, print doesn't). Spots that differ ≥25 more than their 9 mm
surroundings are kept, and each spot gets "how much more yellow than the original" (Lab b*).

| | Most yellowed steady spot vs the original |
|---|---|
| The reprint (5 recordings, compared with the same-art original) | **+64 to +80**, at the stamp (50–57 mm across, 46–52 mm down), 9–12 mm² |
| 19 recordings compared with their own printing | at most +13 |

- 5/5 found, 0/19 false, with a wide gap. Holo print never matches TCGdex's flat picture, so plain "differs" spots of
  10–15 mm² showed up on every card; it's the yellow that separates them.
- **Only one reprint card tested.** It would miss a stamp printed on a yellow part of the art (no b* gain), and it
  needs the frames to line up (it did on all 24, sleeves and top loaders included).
- **How it fits the picture match:** when the best printing has a Classic Collection reprint (`ClassicReprints`),
  check its picture for a new yellow spot. Found → the reprint; none → the original. Not found either way (too few
  frames lined up) → keep Pick version.
- **Superseded on scan frames: see section 15.** Built one way only (stamp → the reprint, else Pick version): on a
  single frame "none" doesn't mean the original.

## 13. "Holo glint or flaw?" by the colour of the light (Dec 14): not usable yet

**Idea:** holo foil catches the torch coloured; a scratch reflects it white. FlawMapper already uses this on
close-ups ("foil": chroma ≥ 25 in its brightest frame and ≥ its usual chroma − 5).
**Data:** the S24's 35 pre-grades with a surface check: 27 possible marks with crops, 16 answered (15 Not a flaw,
1 confirmed crease). Script: `F:/Slabless/ml/mark_colour.py`.

- **The colour mostly measures the ink, not the light.** The confirmed crease was the most "coloured" answered mark
  (chroma 26 vs 14 around it, on orange print), and one front "not a flaw" sits on saturated print (85 vs 89).
  FlawMapper's rule would have **dismissed the one real flaw** and cleared almost none of the false marks.
- 11 of the 15 false marks are on backs, where swirl streaks and a scratch both reflect white. No colour rule can
  help there (the remembered back spots handle those).
- "Light added over the glare-free picture" was tried instead. It failed because the saved picture doesn't line up
  with the crops on today's sleeve/top-loader recordings. The marks catching the most light there are alignment
  errors, not glints. Print already at full brightness (orange) also hides a white line's added light.
- **No real scratch is in the data.** The knife-scratch recordings (card-videos19/24) are the only known positives;
  they aren't on F: or in the debug folder.

**With the knife-scratch recordings** (GitHub releases card-videos19/24, run through the app's surface check by
`FinderBenchmark` with `SLABLESS_BENCH_SURFACE=1`; clean holo fronts card-videos16/17 for comparison). Whiteness =
how evenly the added light covers red, green and blue (1 = white):

| Mark | What it is (by eye) | Whiteness |
|---|---|---|
| c24 front, both recordings, (35, 28) mm | the knife scratch across the art | 0.97, 0.98 |
| c19 back, on the light print | a clear scratch | 0.93 |
| c19 back, bottom-right corner, on the dark-blue border | a scratch | 0.30 (0.30–0.69 per crop) |
| c19 back, bottom-left corner, dark border | unclear | 0.01 |
| c19 back, swirl streak | known false spot | 0.94 |
| c19 front, on holo art | unclear (no line visible) | 0.51 |
| c16, c17 clean holo fronts | no marks at all (holo areas aren't checked) | – |

- Clear scratches on light print read white, as expected. But so does the back's swirl streak (false), and a real
  scratch on the dark-blue border read only 0.30, because dark saturated ink colours what little light comes back.
  A "coloured = not a flaw" cut-off there would drop a real scratch.
- No holo glint mark appeared at all: the surface check already leaves holo areas out as too busy, so there is
  nothing for the rule to remove on fronts today.

**Verdict:** don't extend the colour rule to the full-card surface check. A fair test needs
recordings of real scratches on holo fronts, plus clean holo fronts, and per-frame colour measured from the frame
stack (as FlawMapper does), not from the saved crops.

## 14. The picture match on the scan screen's own frames (Dec 14)

The debug scan log saves a camera frame at each lookup (whole frame, card ~¼ of it, not cropped) and lists the
lookup's candidates with their text scores. Each lookup with a frame (within 2 s), from five sessions
(Dec 6–11; S24 debug-scans and `D:\Slabless Videos\scans-dec6b/6c/7`), was ranked by SIFT inliers against TCGdex's
small pictures. Script: `F:/Slabless/ml/scan_frames_match.py`; contact sheets in `F:/Slabless/scan-frames/*/match/`.

| Lookups (19 with a frame; dec6c repeats two of dec6b's, counted once) | What the picture match did |
|---|---|
| 9: right card among the candidates, with a picture, sharp frame | right card first, 147–380 inliers (where there was a next card: ≤ 46) |
| 2: the same card, blurrier frames | right card, but only 71 |
| 4: text misread the name, right card not offered (the same card, 4 lookups) | best wrong card 11–76: "none of these fits" |
| 1: the frame shows the next card, but the lookup answered the previous one (text from the last 5 s) | 7: caught |
| 1: same art, two set numbers (a trainer card's two printings) + two other arts | the two same-art printings tie (135 vs 128), the other arts drop out |
| 2: MEP promos | no picture on TCGdex, nothing to compare |

- Works on scan frames as well as on pre-grade recordings: the right card stands out when its picture exists.
- It also spots **wrong results**: a lookup whose best candidate matches the frame poorly (< ~30, while right cards
  score ≥ 147 on sharp frames) shows a different card or the wrong candidates. The blurry right-card frames (71)
  overlap the misread cases (≤ 76), so "poor match" should mean "check this one" or "retry on the next frame",
  not "wrong".
- Same-art printings still tie, so the number (and the anniversary stamp, section 12) has to decide them.

**Proposed feature (needs your go-ahead; mockup if the tray/Pick screens change):**
1. After each lookup, match the frame against the candidates that have a picture (≤ ~40, the Pick grid's pictures).
2. Several candidates, all with a picture, one clearly ahead (≥ 3× the next and ≥ 100 inliers) → treat it as the
   only match. Otherwise sort Pick version by the picture score.
3. The best match is poor (< ~30) → don't add it to the tray; wait for the next frame (the card has changed, or the
   text was misread).
4. Classic Collection reprint in play → the stamp check (section 12).

## 15. The anniversary stamp on single scan frames (Dec 15): built, one way only

**Question:** does the stamp test of section 12 work on the scan screen's single frames, with no median over 16
frames to remove glare and holo sparkle? **Data:** the saved frames of `scans-dec6b/6c/6e/7` and the S24's Dec 14
debug scans, each with the lookup just before it (≤ 10 s); 28 distinct frames where the best candidate matched the
frame (≥ 100 points). By eye: **9 frames show a Classic Collection reprint** (7 cards, each with its yellow stamp;
one of them, stamped at the left border, the lookup hadn't paired with a reprint), 19 show other cards. Scripts:
`stamp_frames.py`, `stamp_v2.py` (scratchpad; frames lined up on TCGdex's small picture, scaled to 5 px/mm).

| Test (single frame) | Reprint frames found | Other cards' highest |
|---|---|---|
| Section 12's rule: spot differing ≥ 25 above its 9 mm surroundings, b* gain | +38 to +118 (one +5) | **+127** (stamps elsewhere), and +50 to +65 on gold-sparkle borders and foil (no stamp) |
| **Solid saturated yellow the original's picture lacks** (camera colours as they are: L ≥ 110, a* within ±30, b* ≥ +40; the picture's own yellow, b* ≥ +25, grown by 1 mm, doesn't count; opened by 1.5 mm) | stamps 26–96 mm², 6.6–12.2 × 7.4–15 mm, on 6 of 9 frames (6 of 7 cards) | 15 mm² at most (3.8 × 5.8 mm) |
| Same, colours matched to the picture first (mean/spread, or median offset) | 5 of 9 | 21–23 mm² (7.6 × 6.6 mm on a holo card): worse |

- **Rule built** (`StampCheck`): a patch ≥ 20 mm², each side 6–16 mm, with ≥ 100 points lining the frame up (a wrong
  fit read 36–40) → stamp. 6 of 9 reprint frames (6 of 7 cards), 0 of 19 others. The Kotlin port gives the same numbers on the same
  frames, also through the camera's half-size colour planes (`StampCheckBenchmark`); 20–260 ms per check on a PC.
- **The two misses**, and why "no stamp seen" can't mean "the original": glare over the stamp (the fish card's second
  frame: purple glare across the right half, nothing found), and a stamp beside the original's **yellow border**
  (both frames of one card: the border's yellow, grown by 1 mm, swallows most of the stamp; 12 mm² and 0). Older
  originals often have yellow borders. Measuring glare didn't help (the share of the card far off the picture is
  0.09–0.54 on clean frames too). So the check is **one way**: stamp → the reprint is picked; anything else → Pick
  version, as before. Planned was also "clearly none → the original"; on one frame that would add about a third of
  reprints as their original (3 of 9 frames).
- **Not tested:** a scan of an original of a reprinted card (the real case for a false stamp; the 20 other cards are
  each compared with their own picture), a stamp on yellow art, Celebrations reprints (only 30th ones were scanned).
  The margin is small (26 vs 15 mm²) and set on the same frames it was scored on.

## Decisions for you

- Is a ~2–5 MB larger app acceptable for this?
- Train only on invented card faces and your own photos, or ask TCGdex about using their pictures (needed for
  recognition, optional for finding)?
- Start with step 1 (measuring) now, or wait for more recordings, the slab video especially?
