#!/usr/bin/env python3
"""Run MeikiOCR and preserve character-level confidence in normalized JSON."""
from __future__ import annotations

import argparse
import json
import time
from pathlib import Path
import resource

import cv2
from meikiocr import MeikiOCR


def peak_rss_mb() -> float:
    """Return process peak RSS in MiB (Linux CI reports ru_maxrss in KiB)."""
    value = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss
    # macOS reports bytes; Linux and the GitHub Ubuntu runner report KiB.
    import sys
    return value / (1024 * 1024 if sys.platform == "darwin" else 1024)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", required=True)
    parser.add_argument("--output", required=True)
    args = parser.parse_args()

    source = Path(args.input)
    images = [source] if source.is_file() else sorted(
        item for item in source.rglob("*")
        if item.suffix.lower() in {".png", ".jpg", ".jpeg", ".webp"}
    )
    engine = MeikiOCR()
    records = []

    for path in images:
        image = cv2.imread(str(path), cv2.IMREAD_COLOR)
        if image is None:
            records.append({
                "image": str(path),
                "engine": "meikiocr",
                "elapsed_ms": 0,
                "peak_memory_mb": peak_rss_mb(),
                "error": "image_decode_failed",
                "lines": [],
            })
            continue

        start = time.perf_counter()
        try:
            raw = engine.run_ocr(image, punct_conf_factor=0.2)
            elapsed = (time.perf_counter() - start) * 1000
            lines = []
            for line in raw:
                chars = line.get("chars", [])
                boxes = [char.get("bbox") for char in chars if char.get("bbox")]
                bbox = None
                if boxes:
                    bbox = [
                        min(box[0] for box in boxes),
                        min(box[1] for box in boxes),
                        max(box[2] for box in boxes),
                        max(box[3] for box in boxes),
                    ]
                char_confidences = [
                    float(char["conf"])
                    for char in chars
                    if isinstance(char.get("conf"), (int, float))
                ]
                confidence = (
                    sum(char_confidences) / len(char_confidences)
                    if char_confidences else None
                )
                lines.append({
                    "text": line.get("text", ""),
                    "confidence": confidence,
                    "char_confidences": char_confidences,
                    "bbox": bbox,
                    "is_vertical": bool(line.get("is_vertical", False)),
                })
            records.append({
                "image": str(path),
                "engine": "meikiocr",
                "elapsed_ms": elapsed,
                "peak_memory_mb": peak_rss_mb(),
                "image_width": int(image.shape[1]),
                "image_height": int(image.shape[0]),
                "lines": lines,
            })
        except Exception as error:  # Keep a failed sample visible in batch reports.
            records.append({
                "image": str(path),
                "engine": "meikiocr",
                "elapsed_ms": (time.perf_counter() - start) * 1000,
                "peak_memory_mb": peak_rss_mb(),
                "error": f"{type(error).__name__}: {error}",
                "lines": [],
            })

    output = Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(
        json.dumps(records, ensure_ascii=False, indent=2),
        encoding="utf-8",
    )


if __name__ == "__main__":
    main()
