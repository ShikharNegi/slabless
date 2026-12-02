"""Copies the Play Store graphics drawn by StoreGraphicsTest into docs/play-store/graphics/.

Draw them first:  ./gradlew testDebugUnitTest -Pscreenshots --tests "app.slabless.ui.store.*"
Then:             python scripts/store_graphics.py

Play wants screenshots and the feature graphic as 24-bit PNG (no transparency), so the alpha channel is dropped;
the icon may keep it (32-bit PNG). Sizes are checked against Play's rules.
"""
import sys
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "app" / "build" / "outputs" / "roborazzi" / "store"
TARGET = ROOT / "docs" / "play-store" / "graphics"

EXPECTED = {
    "icon-512.png": (512, 512),
    "feature-graphic.png": (1024, 500),
    "screenshot-1-home.png": (1080, 1920),
    "screenshot-2-collection.png": (1080, 1920),
    "screenshot-3-card-page.png": (1080, 1920),
    "screenshot-4-pre-grade.png": (1080, 1920),
    "screenshot-5-result.png": (1080, 1920),
    "screenshot-6-settings.png": (1080, 1920),
    "screenshot-7-sets.png": (1080, 1920),
    "screenshot-8-trade.png": (1080, 1920),
}


def main() -> int:
    missing = [name for name in EXPECTED if not (SOURCE / name).exists()]
    if missing:
        print("Not drawn yet (run the test with -Pscreenshots first):", ", ".join(missing))
        return 1
    TARGET.mkdir(parents=True, exist_ok=True)
    for name, size in EXPECTED.items():
        image = Image.open(SOURCE / name)
        if image.size != size:
            print(f"{name}: {image.size}, expected {size}")
            return 1
        if name != "icon-512.png":
            image = image.convert("RGB")
        out = TARGET / name
        image.save(out, optimize=True)
        print(f"{out.relative_to(ROOT)}  {size[0]}x{size[1]}  {out.stat().st_size // 1024} KB")
    return 0


if __name__ == "__main__":
    sys.exit(main())
