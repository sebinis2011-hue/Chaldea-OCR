#!/usr/bin/env python3
"""Run MeikiOCR over an image or fixture directory and emit normalized JSON."""
from __future__ import annotations
import argparse, json, time
from pathlib import Path
import cv2
from meikiocr import MeikiOCR

def main():
    p = argparse.ArgumentParser()
    p.add_argument("--input", required=True)
    p.add_argument("--output", required=True)
    args = p.parse_args()
    source = Path(args.input)
    images = [source] if source.is_file() else sorted(
        x for x in source.rglob("*") if x.suffix.lower() in {".png", ".jpg", ".jpeg", ".webp"}
    )
    engine = MeikiOCR()
    records = []
    for path in images:
        image = cv2.imread(str(path), cv2.IMREAD_COLOR)
        if image is None:
            continue
        start = time.perf_counter()
        raw = engine.run_ocr(image, punct_conf_factor=0.2)
        elapsed = (time.perf_counter() - start) * 1000
        lines = []
        for line in raw:
            chars = line.get("chars", [])
            boxes = [c.get("bbox") for c in chars if c.get("bbox")]
            bbox = None
            if boxes:
                bbox = [min(b[0] for b in boxes), min(b[1] for b in boxes),
                        max(b[2] for b in boxes), max(b[3] for b in boxes)]
            lines.append({"text": line.get("text", ""), "confidence": line.get("confidence"),
                          "bbox": bbox})
        records.append({"image": str(path), "engine": "meikiocr", "elapsed_ms": elapsed,
                        "peak_memory_mb": None, "lines": lines})
    Path(args.output).parent.mkdir(parents=True, exist_ok=True)
    Path(args.output).write_text(json.dumps(records, ensure_ascii=False, indent=2), encoding="utf-8")

if __name__ == "__main__":
    main()
