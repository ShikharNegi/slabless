"""Builds the card-finder benchmark's labelling page (docs/ideas/ml-card-finder.md).

One row per recording with three of its frames; the owner picks what the card is in, what kind of card it is and
what it lies on. "Save labels" downloads labels.tsv, to put next to the page (the benchmark's folder).

    python scripts/finder_bench_labels.py F:/Slabless/finder-bench
"""
import html
import sys
from pathlib import Path

QUESTIONS = {
    "holder": ["bare", "penny sleeve", "top loader", "slab", "other"],
    "card": ["regular", "holo (not full art)", "full art", "e-Card layout", "back"],
    "surface": ["plain mat", "red mat", "wood", "patterned mat", "other"],
}


def main(bench: Path) -> None:
    frames = bench / "frames"
    known = {}
    old = bench / "labels.tsv"
    if old.exists():
        rows = old.read_text(encoding="utf-8").splitlines()
        head = rows[0].split("\t")
        for r in rows[1:]:
            v = dict(zip(head, r.split("\t")))
            known[v["video"]] = v
    rows = []
    for d in sorted(p for p in frames.iterdir() if p.is_dir()):
        pics = sorted(d.glob("f*.jpg"))
        if not pics:
            continue
        pick = [pics[0], pics[len(pics) // 2], pics[-1]]
        imgs = "".join(f'<img src="frames/{d.name}/{p.name}" loading="lazy">' for p in pick)
        cells = []
        for q, options in QUESTIONS.items():
            chosen = known.get(d.name, {}).get(q) or ("back" if q == "card" and "_back" in d.name else "")
            opts = "".join(
                f'<label><input type="radio" name="{d.name}:{q}" value="{html.escape(o)}"'
                f'{" checked" if o == chosen else ""}> {html.escape(o)}</label>'
                for o in options
            )
            cells.append(f"<td><b>{q}</b>{opts}</td>")
        rows.append(f'<tr data-video="{d.name}"><td class="id">{d.name}<br>{len(pics)} frames</td><td>{imgs}</td>{"".join(cells)}</tr>')
    page = f"""<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><title>Card finder: labels</title>
<style>
body {{ font: 15px/1.4 system-ui, sans-serif; margin: 24px; color: #13212b; background: #f4f8fb; }}
table {{ border-collapse: collapse; }} td {{ border-top: 1px solid #c9d6e0; padding: 10px; vertical-align: top; }}
td.id {{ font-family: monospace; font-size: 12px; color: #3c5466; }}
img {{ height: 160px; margin-right: 6px; border-radius: 4px; }}
label {{ display: block; white-space: nowrap; }} b {{ display: block; margin-bottom: 4px; }}
button {{ font: inherit; padding: 10px 18px; border-radius: 10px; border: 0; background: #1f6fb2; color: #fff;
  position: sticky; top: 10px; }}
</style></head><body>
<h1>Card finder: what's in each recording</h1>
<p>For each recording: what the card is in, what kind of card it is, and what it lies on. Then Save labels and put
the downloaded <code>labels.tsv</code> in this folder (next to this page).</p>
<button onclick="save()">Save labels</button>
<table>{"".join(rows)}</table>
<script>
function save() {{
  const qs = {list(QUESTIONS)};
  let out = "video\\t" + qs.join("\\t") + "\\n";
  for (const tr of document.querySelectorAll("tr[data-video]")) {{
    const v = tr.dataset.video;
    out += v + "\\t" + qs.map(q => (document.querySelector(`input[name="${{v}}:${{q}}"]:checked`) || {{}}).value || "").join("\\t") + "\\n";
  }}
  const a = document.createElement("a");
  a.href = URL.createObjectURL(new Blob([out], {{type: "text/tab-separated-values"}}));
  a.download = "labels.tsv"; a.click();
}}
</script></body></html>"""
    (bench / "labels.html").write_text(page, encoding="utf-8")
    print(f"{len(rows)} recordings -> {bench / 'labels.html'}")


if __name__ == "__main__":
    main(Path(sys.argv[1] if len(sys.argv) > 1 else "build/finder-bench"))
