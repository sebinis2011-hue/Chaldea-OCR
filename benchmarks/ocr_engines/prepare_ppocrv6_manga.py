#!/usr/bin/env python3
"""Fetch the upstream PP-OCRv6 Manga example at a pinned v0.3 source revision."""
from __future__ import annotations

import argparse
import hashlib
import json
import urllib.request
from pathlib import Path

REVISION = "d65838996a00ef6b1c73ca3a700d7a8c5fbbef8a"
SOURCE = (
    "https://huggingface.co/Kellenok/PP-OCRv6_manga/resolve/"
    + REVISION + "/examples/onnx_openvino.py"
)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", required=True)
    args = parser.parse_args()

    request = urllib.request.Request(
        SOURCE, headers={"User-Agent": "ChaldeaOCR-benchmark/0.1"}
    )
    with urllib.request.urlopen(request, timeout=60) as response:
        source = response.read().decode("utf-8")

    model_ref = '"Kellenok/PP-OCRv6_manga",'
    if source.count(model_ref) != 1:
        raise RuntimeError("Upstream snapshot_download call changed; refusing unsafe patch.")
    source = source.replace(
        model_ref,
        model_ref + '\n    revision="' + REVISION + '",',
        1,
    )

    # Preserve the upstream example's inference path but expose complete axis-aligned
    # bounds in its stdout so the normalized adapter can retain useful geometry.
    old = 'print(f"Line {i} at ({x1}, {y1}): {text}")'
    new = 'print(f"Line {i} at ({x1}, {y1}, {x2}, {y2}): {text}")'
    if source.count(old) != 1:
        raise RuntimeError("Upstream output line changed; refusing ambiguous patch.")
    source = source.replace(old, new, 1)

    target = Path(args.output)
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(source, encoding="utf-8")
    metadata = {
        "source": SOURCE,
        "revision": REVISION,
        "sha256": hashlib.sha256(source.encode("utf-8")).hexdigest(),
        "patches": [
            "pin snapshot_download to immutable source revision",
            "emit complete axis-aligned bounds for normalized output",
        ],
    }
    target.with_suffix(target.suffix + ".source.json").write_text(
        json.dumps(metadata, ensure_ascii=False, indent=2), encoding="utf-8"
    )
    print(json.dumps(metadata, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
