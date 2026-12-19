#!/usr/bin/env python3
"""Download the upstream MeikiOCR demo image for a smoke test only.

This image is not a held-out benchmark and must not be redistributed without
checking its rights. The script records its source and SHA-256 locally.
"""
from __future__ import annotations
import argparse, hashlib, json, urllib.request
from pathlib import Path

URL = "https://huggingface.co/spaces/rtr46/meikiocr/resolve/main/example.jpg"

def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", default="benchmarks/ocr_engines/fixtures/meiki_demo_example.jpg")
    args = parser.parse_args()
    target = Path(args.output)
    target.parent.mkdir(parents=True, exist_ok=True)
    request = urllib.request.Request(URL, headers={"User-Agent": "ChaldeaOCR-benchmark/0.1"})
    with urllib.request.urlopen(request, timeout=60) as response:
        data = response.read()
    target.write_bytes(data)
    digest = hashlib.sha256(data).hexdigest()
    meta = {
        "file": target.name,
        "source": URL,
        "purpose": "smoke-test-only; not held-out evaluation data",
        "sha256": digest,
        "redistribution": "not assumed; verify upstream image rights before redistribution",
    }
    target.with_suffix(target.suffix + ".source.json").write_text(
        json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8"
    )
    print(json.dumps(meta, ensure_ascii=False, indent=2))

if __name__ == "__main__":
    main()
