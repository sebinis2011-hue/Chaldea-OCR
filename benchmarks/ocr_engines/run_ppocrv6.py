#!/usr/bin/env python3
"""Run the pinned PP-OCRv6 Manga upstream example over one image or a folder."""
from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
import time
from pathlib import Path

LINE = re.compile(
    r"^Line\\s+\\d+\\s+at\\s+\\((\\d+),\\s*(\\d+),\\s*(\\d+),\\s*(\\d+)\\):\\s*(.*)$"
)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", required=True)
    parser.add_argument("--upstream-script", required=True)
    parser.add_argument("--output", required=True)
    args = parser.parse_args()

    source = Path(args.input)
    images = [source] if source.is_file() else sorted(
        item for item in source.rglob("*")
        if item.suffix.lower() in {".png", ".jpg", ".jpeg", ".webp"}
    )
    records = []
    for image in images:
        started = time.perf_counter()
        proc = subprocess.run(
            [sys.executable, args.upstream_script, str(image)],
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
        )
        elapsed = (time.perf_counter() - started) * 1000
        if proc.returncode:
            records.append({
                "image": str(image),
                "engine": "pp-ocrv6-manga-v0.3",
                "elapsed_ms": elapsed,
                "peak_memory_mb": None,
                "error": proc.stderr[-3000:] or f"upstream_exit_{proc.returncode}",
                "lines": [],
            })
            continue

        lines = []
        for row in proc.stdout.splitlines():
            match = LINE.match(row.strip())
            if not match:
                continue
            x1, y1, x2, y2, text = match.groups()
            lines.append({
                "text": text,
                "confidence": None,
                "bbox": [int(x1), int(y1), int(x2), int(y2)],
            })
        records.append({
            "image": str(image),
            "engine": "pp-ocrv6-manga-v0.3",
            "elapsed_ms": elapsed,
            "peak_memory_mb": None,
            "lines": lines,
            "stderr": proc.stderr[-1000:] if proc.stderr else None,
        })

    output = Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(records, ensure_ascii=False, indent=2), encoding="utf-8")


if __name__ == "__main__":
    main()
