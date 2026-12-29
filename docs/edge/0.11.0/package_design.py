"""Assemble the portable offline concept and its supporting files without touching Android."""
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED
import argparse
import hashlib
import re

here = Path(__file__).resolve().parent
parser = argparse.ArgumentParser()
parser.add_argument("output", type=Path)
args = parser.parse_args()
dst = args.output.resolve()
if dst == here or here in dst.parents:
    raise SystemExit("Choose an output folder outside the source design directory.")
dst.mkdir(parents=True, exist_ok=True)
page = (here / "review.html").read_text(encoding="utf8")
for f in ["navigation.js", "review.js", "review.css"]:
    content = (here / f).read_text(encoding="utf8")
    if f.endswith(".css"):
        tag, text = f'<link rel="stylesheet" href="{f}">', f"<style>{content}</style>"
    else:
        tag, text = f'<script src="{f}"></script>', f"<script>{content}</script>"
    if page.count(tag) != 1:
        raise ValueError(f)
    page = page.replace(tag, text)
if ' src="' in page or ' href="' in page:
    raise ValueError("Standalone preview must be self-contained")
preview = dst / "NullXoid-Edge-0.11.0.html"
preview.write_bytes(page.encode("utf8"))
files = {preview.name: preview.read_bytes()}
for pat in ("*.md", "*.html", "*.js", "*.css", "*.cjs", "*.py", "previews/*.png"):
    for p in sorted(here.glob(pat)):
        relative = p.relative_to(here).as_posix()
        raw = p.read_bytes()
        if p.suffix == ".md":
            for url in re.findall(r"\]\(([^)]+)\)", raw.decode("utf8")):
                if url.startswith("../../../edge/"):
                    raw = raw.replace(url.encode(), ("https://github.com/NullXoid/NullXoidAndroid/tree/"
                        "1c1662942aa8d88f962073715006414050b6798c/" + url[9:]).encode())
        files[relative] = raw
for filename, data in files.items():
    if filename.endswith(".md"):
        for url in re.findall(r"\]\(([^)]+)\)", data.decode("utf8")):
            if not url.startswith("https://") and url not in files:
                raise ValueError(f"Missing link {url} in {filename}")
files["SHA256SUMS"] = "".join(hashlib.sha256(data).hexdigest() + "  " + name + "\n"
                            for name, data in sorted(files.items())).encode()
archive = dst / "NullXoid-Edge-0.11.0-design.zip"
with ZipFile(archive, "w", compression=ZIP_DEFLATED) as z:
    for name, data in sorted(files.items()):
        z.writestr(name, data)
with ZipFile(archive) as z:
    if z.testzip() or any(z.read(n) != data for n, data in files.items()):
        raise ValueError("Bundle verification failed")
print(preview, archive, len(files), "verified files", sep="\n")
