"""Check the bundled catalog against public model metadata at exact Hub revisions."""

import json
import re
import sys
from pathlib import Path
from urllib.error import URLError
from urllib.request import HTTPRedirectHandler, Request, build_opener


CATALOG = Path(__file__).resolve().parents[1] / "catalog" / "models.json"


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def verify(model, opener):
    repo, revision = model["repository"], model["revision"]
    if not re.fullmatch(r"litert-community/[A-Za-z0-9_-]+(?:\.[A-Za-z0-9_-]+)*", repo):
        raise ValueError("Unrecognized publisher or repository")
    if not re.fullmatch(r"[0-9a-f]{40}", revision):
        raise ValueError(f"Expected a full commit SHA for {repo}")
    # The public model-info API includes the LFS pointer's SHA-256 and logical
    # file size when blobs=true. No credential, model bytes or CDN are involved.
    url = f"https://huggingface.co/api/models/{repo}/revision/{revision}?blobs=true"
    req = Request(url, headers={"Accept": "application/json", "User-Agent": "NullXoidEdge/catalog-check"})
    with opener.open(req, timeout=30) as response:
        body = response.read(2 * 1024 * 1024 + 1)
    if len(body) > 2 * 1024 * 1024:
        raise ValueError("Unexpectedly large model-info response")
    info = json.loads(body)
    if info.get("id") != repo or info.get("sha") != revision:
        raise ValueError(f"Publisher or revision mismatch for {repo}")
    filename = model["filename"]
    matches = [file for file in info["siblings"] if file["rfilename"] == filename]
    if len(matches) != 1:
        raise ValueError(f"Missing or ambiguous artifact {repo}/{filename}")
    file = matches[0]
    pointer = file.get("lfs") or {}
    if file.get("size") != model["bytes"] or pointer.get("size") != model["bytes"]:
        raise ValueError(f"Published byte count differs for {repo}/{filename}")
    digest = model["sha256"]
    if not re.fullmatch(r"[0-9a-f]{64}", digest) or pointer.get("sha256") != digest:
        raise ValueError(f"Published SHA-256 differs for {repo}/{filename}")
    if (info.get("cardData") or {}).get("license") != model["license"]:
        raise ValueError(f"Published license differs for {repo}")
    print(f"PASS publisher metadata: {repo}@{revision} {filename} {model['bytes']} bytes sha256={digest}")


def main():
    catalog = json.loads(CATALOG.read_text(encoding="utf-8"))
    models = catalog["models"]
    if catalog["schemaVersion"] != 1 or not models or len({m["id"] for m in models}) != len(models):
        raise ValueError("Invalid catalog schema or duplicate model IDs")
    opener = build_opener(NoRedirect())
    for model in models:
        verify(model, opener)


if __name__ == "__main__":
    try:
        main()
    except (KeyError, ValueError, URLError, TimeoutError) as error:
        sys.exit(f"Catalog verification failed: {error}")
