"""Builds the public privacy-policy web page from docs/play-store/privacy-policy.md.

Google Play needs the privacy policy at a public URL. The Markdown file stays the one copy to edit; this turns it into
a self-contained HTML page (no scripts, no external files) for any static host, e.g. GitHub Pages in a small public
repository.

    python scripts/build_privacy_page.py [--out DIR] [--draft]

Writes DIR/privacy/index.html and a small DIR/index.html pointing to it (default DIR: build/site). Refuses while placeholders such as [YOUR NAME] are left in the
policy, unless --draft (then they are highlighted, for a preview that must not be published).

Only the Markdown the policy uses is understood: # and ## headings, paragraphs, "- " lists (indented continuation
lines), **bold**, _italic_, `code` and [links](https://...).
"""
import argparse
import html
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "docs" / "play-store" / "privacy-policy.md"
PLACEHOLDER = re.compile(r"\[(?:[A-Z][A-Z ]+)\](?!\()")

PAGE = """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Slabless privacy policy</title>
<style>
:root{{--bg:#FFFFFF;--text:#1A1C1F;--muted:#4D525A;--accent:#1F6FB0;--line:#E3E5E8;--mark:#FFE58A}}
@media (prefers-color-scheme: dark){{:root{{--bg:#0E0F11;--text:#F2F1EC;--muted:#B4B7BD;--accent:#7CC0F2;--line:#2A2D32;--mark:#6B5200}}}}
html{{background:var(--bg)}}
body{{margin:0 auto;max-width:720px;padding:32px 20px 64px;color:var(--text);font:16px/1.6 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif}}
h1{{font-size:28px;line-height:1.25;margin:0 0 8px}}
h2{{font-size:20px;margin:36px 0 8px;padding-top:16px;border-top:1px solid var(--line)}}
p,ul{{margin:0 0 14px}}
li{{margin:0 0 6px}}
a{{color:var(--accent)}}
em{{color:var(--muted)}}
code{{font-family:ui-monospace,Consolas,monospace;font-size:14px}}
mark{{background:var(--mark);color:inherit;padding:0 3px;border-radius:3px}}
</style>
</head>
<body>
{body}
</body>
</html>
"""


def inline(text: str, draft: bool) -> str:
    out = html.escape(text, quote=False)
    out = re.sub(r"`([^`]+)`", r"<code>\1</code>", out)
    out = re.sub(r"\*\*([^*]+)\*\*", r"<strong>\1</strong>", out)
    out = re.sub(r"(?<![\w/])_([^_]+)_(?!\w)", r"<em>\1</em>", out)
    out = re.sub(r"\[([^\]]+)\]\((https?://[^)\s]+)\)", lambda m: f'<a href="{html.escape(m.group(2))}">{m.group(1)}</a>', out)
    if draft:
        out = PLACEHOLDER.sub(lambda m: f"<mark>{m.group(0)}</mark>", out)
    return out


def convert(markdown: str, draft: bool) -> str:
    blocks: list[str] = []
    paragraph: list[str] = []
    items: list[list[str]] = []

    def flush() -> None:
        if paragraph:
            blocks.append(f"<p>{inline(' '.join(paragraph), draft)}</p>")
            paragraph.clear()
        if items:
            blocks.append("<ul>\n" + "\n".join(f"<li>{inline(' '.join(i), draft)}</li>" for i in items) + "\n</ul>")
            items.clear()

    for raw in markdown.splitlines():
        line = raw.rstrip()
        if not line.strip():
            flush()
        elif line.startswith("## "):
            flush()
            blocks.append(f"<h2>{inline(line[3:], draft)}</h2>")
        elif line.startswith("# "):
            flush()
            blocks.append(f"<h1>{inline(line[2:], draft)}</h1>")
        elif line.startswith("- "):
            if paragraph:
                flush()
            items.append([line[2:].strip()])
        elif items and raw.startswith("  "):
            items[-1].append(line.strip())
        else:
            if items:
                flush()
            paragraph.append(line.strip())
    flush()
    return "\n".join(blocks)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--out", default=str(ROOT / "build" / "site"))
    parser.add_argument("--draft", action="store_true", help="build even with placeholders left (preview only)")
    args = parser.parse_args()

    markdown = SOURCE.read_text(encoding="utf-8")
    left = sorted(set(PLACEHOLDER.findall(markdown)))
    if left and not args.draft:
        print("Fill these in docs/play-store/privacy-policy.md first: " + ", ".join(left), file=sys.stderr)
        return 1
    page = PAGE.format(body=convert(markdown, args.draft))
    target = Path(args.out) / "privacy" / "index.html"
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(page, encoding="utf-8", newline="\n")
    home = PAGE.format(body='<h1>Slabless</h1>\n<p>A free Android app for trading card collectors.</p>\n'
                            '<p><a href="privacy/">Privacy policy</a></p>').replace("Slabless privacy policy", "Slabless")
    (Path(args.out) / "index.html").write_text(home, encoding="utf-8", newline="\n")
    print(f"Wrote {target}" + (" (DRAFT: placeholders left, don't publish)" if left else ""))
    return 0


if __name__ == "__main__":
    sys.exit(main())
