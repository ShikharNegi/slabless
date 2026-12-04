# Feedback

Feedback from testers, friends and the owner, with an honest opinion on each. Newest first. When an item turns into
work, it moves to `PENDING.md` (and is marked here); when it's decided against, the reason stays here.

Status: **open** (not decided), **planned** (in `PENDING.md`), **done**, **won't do** (reason given).

---

## 4 Dec 2026

### App size: "around 45 MB, can this be reduced?"

**Status:** open, not a priority before launch.

**What the 45 MB is.** That's the installed size, not the download. Measured on the 0.1.0 release bundle (arm64 phone):

| Part | Download (compressed) | Installed (unpacked) |
|---|---|---|
| OpenCV (`libopencv_java4.so`) | 9.8 MB | 24.7 MB |
| ML Kit text recognition (`libmlkit_google_ocr_pipeline.so` + models) | ~5.5 MB | ~12.5 MB |
| App code (dex), fonts, pictures, the rest | ~6 MB | ~8 MB |

So a phone downloads roughly 20 MB, and Android unpacks the native libraries on install, which is where the rest comes
from. The other phone types' libraries (41 MB in the bundle) are never downloaded: Play sends each phone only its own.

**Opinion: partly agree.** Smaller is always nicer, but 45 MB is ordinary for a camera + image-processing app (most
card scanners are 50–150 MB), and nobody has said it stopped them installing. Three real options, biggest win first:

1. **A slimmer OpenCV build** with only the parts the pre-grade uses (core, image processing, features for SIFT,
   calib3d for the homographies, video for ECC). Could take OpenCV from ~25 MB to roughly 10–12 MB installed. Cost: a
   custom native build (Android NDK, CMake) that has to be redone on every OpenCV update, and a risk of missing a
   function that only shows up at run time on a phone. A day or two of fiddly work.
2. **ML Kit from Google Play services** instead of bundled: saves ~12 MB installed / ~5 MB download. Cost: the text
   model is downloaded by Play services the first time it's needed, so a brand-new install with no connection can't
   scan until it has been online once. That goes against "everything works offline". I'd **not** do this one.
3. **Ask Android to keep the libraries compressed** (`useLegacyPackaging`): the installed size drops, the download
   grows, and the app starts a little slower. Mostly moves the number around; not worth it.

My suggestion: leave it for now; if size comes up again from real testers (or from the store page's size label), do
option 1.

### Trade picture with one card: "the image is small and looks awkward, can it be dynamic?"

**Status:** done (Dec 4; mockup approved with HAVE and WANT side by side when that gives bigger cards).

**Why it looks that way.** The picture always lays cards out in a fixed grid, 4 per row on a Story and 5 on a Post
(`TradePicture.Metrics`), so a single card is a ~210 px tile in the top-left corner of a 1080 × 1920 picture, with
most of the picture empty gradient.

**Opinion: agree, and it's the more noticeable of the two.** The trade picture is something people post publicly,
so it's also the app's advertising; one or two cards is probably the most common case ("anyone want this pull?").
Suggested rule (picked by the number of cards on the picture, and the same column count for both sections so they
line up):

| Cards | Story (9:16) | Post (4:5) |
|---|---|---|
| 1 | 1 large card, centred, ~60% of the width | 1 large card, ~45% |
| 2 | 2 side by side | 2 side by side |
| 3–4 | 2 per row | 3 per row (4 → 2 × 2) |
| 5–9 | 3 per row | 4 per row |
| more | 4 per row (today's) | 5 per row (today's) |

Plus: rows centred when a row isn't full, and the whole block centred in the space between the header and the footer
when it doesn't fill the picture (today it sits at the top). Text sizes grow with the tile, within limits, so the name
on a big card isn't tiny. With pictures off the tiles are text-only, so the big-tile step matters less there; a
single text tile could just be wider.

The layout code is already pure (`paginate`) and tested by drawing PNGs (`TradePictureTest`), so this is a contained
change. TCGdex's large card pictures are ~600 px wide, so a single card drawn ~650 px wide still looks sharp (the
picture would have to load the large version, not the small one).
