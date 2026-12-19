#!/usr/bin/env python3
"""Run the upstream PP-OCRv6 Manga ONNX/OpenVINO example over a fixture folder.

Download examples/onnx_openvino.py from the pinned upstream revision first.
This intentionally delegates detection, DB post-processing and CTC decoding
to the upstream implementation instead of silently substituting another OCR.
"""
from __future__ import annotations
import argparse, json, re, subprocess, sys, time
from pathlib import Path

LINE = re.compile(r"^Line\\s+\\d+\\s+at\\s+\\((\\d+),\\s*(\\d+)\\):\\s*(.*)$")

def main():
    p = argparse.ArgumentParser()
    p.add_argument("--input", required=True)
    p.add_argument("--upstream-script", required=True)
    p.add_argument("--output", required=True)
    args = p.parse_args()
    source = Path(args.input)
    images = [source] if source.is_file() else sorted(
        x for x in source.rglob("*") if x.suffix.lower() in {".png", ".jpg", ".jpeg", ".webp"}
    )
    records = []
    for image in images:
        start = time.perf_counter()
        proc = subprocess.run([sys.executable, args.upstream_script, str(image)],
                              capture_output=True, text=True, encoding="utf-8", errors="replace")
        elapsed = (time.perf_counter() - start) * 1000
        if proc.returncode:
            records.append({"image": str(image), "engine": "pp-ocrv6-manga-v0.3",
                            "elapsed_ms": elapsed, "error": proc.stderr[-3000:], "lines": []})
            continue
        lines = []
        for row in proc.stdout.splitlines():
            m = LINE.match(row.strip())
            if m:
                x, y, text = m.groups()
                lines.append({"text": text, "confidence": None, "bbox": [int(x), int(y), None, None]})
        records.append({"image": str(image), "engine": "pp-ocrv6-manga-v0.3",
                        "elapsed_ms": elapsed, "peak_memory_mb": None, "lines": lines})
    Path(args.output).parent.mkdir(parents=True, exist_ok=True)
    Path(args.output).write_text(json.dumps(records, ensure_ascii=False, indent=2), encoding="utf-8")

if __name__ == "__main__":
    main()
