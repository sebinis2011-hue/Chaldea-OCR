#!/usr/bin/env python3
"""Compute coverage-aware character error rate from normalized OCR JSON."""
from __future__ import annotations

import argparse
import json
from pathlib import Path
from typing import Any


def edit_distance(a: str, b: str) -> int:
    previous = list(range(len(b) + 1))
    for i, char_a in enumerate(a, 1):
        current = [i]
        for j, char_b in enumerate(b, 1):
            current.append(min(
                current[-1] + 1,
                previous[j] + 1,
                previous[j - 1] + (char_a != char_b),
            ))
        previous = current
    return previous[-1]


def normalize(text: str) -> str:
    # Whitespace layout varies between OCR engines; compare character content.
    return "".join(text.split())


def _image_key(value: str) -> str:
    return Path(value.replace("\\", "/")).name


def evaluate(ground_truth: list[dict[str, Any]], results: list[dict[str, Any]]) -> dict[str, Any]:
    """Score every reference image; missing/failed predictions count as deletions."""
    by_name: dict[str, dict[str, Any]] = {}
    duplicate_names: set[str] = set()
    for result in results:
        name = _image_key(str(result.get("image", "")))
        if name in by_name:
            duplicate_names.add(name)
        by_name[name] = result
    if duplicate_names:
        raise ValueError(
            "Duplicate image basenames in OCR results: " + ", ".join(sorted(duplicate_names))
        )

    total_edits = 0
    total_chars = 0
    matched = 0
    exact = 0
    rows = []

    for reference in ground_truth:
        name = _image_key(str(reference["image"]))
        expected = normalize("".join(reference.get("lines", [])))
        total_chars += len(expected)
        prediction = by_name.get(name)

        if prediction is None or prediction.get("error"):
            # A missing image is not silently removed from the denominator.
            edits = len(expected)
            actual = ""
            status = "MISSING" if prediction is None else "ERROR"
        else:
            actual = normalize("".join(
                line.get("text", "") for line in prediction.get("lines", [])
            ))
            edits = edit_distance(expected, actual)
            matched += 1
            status = "OK"

        total_edits += edits
        is_exact = status == "OK" and expected == actual
        exact += int(is_exact)
        rows.append({
            "image": name,
            "status": status,
            "expected": expected,
            "actual": actual,
            "edits": edits,
            "reference_chars": len(expected),
            "cer": edits / max(1, len(expected)),
            "exact_match": is_exact,
        })

    return {
        "rows": rows,
        "matched": matched,
        "total": len(ground_truth),
        "coverage": matched / max(1, len(ground_truth)),
        "exact_matches": exact,
        "total_edits": total_edits,
        "total_chars": total_chars,
        "cer": total_edits / max(1, total_chars),
    }


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--ground-truth", required=True)
    parser.add_argument("--results", required=True)
    args = parser.parse_args()

    ground_truth = json.loads(Path(args.ground_truth).read_text(encoding="utf-8"))
    results = json.loads(Path(args.results).read_text(encoding="utf-8"))
    report = evaluate(ground_truth, results)

    for row in report["rows"]:
        print(
            f'{row["image"]}: {row["status"]} CER={row["cer"]:.4f} '
            f'expected={row["expected"]!r} actual={row["actual"]!r}'
        )
    print(
        f'SUMMARY: matched={report["matched"]}/{report["total"]} '
        f'coverage={report["coverage"]:.4f} '
        f'exact={report["exact_matches"]}/{report["total"]} '
        f'CER={report["cer"]:.4f}'
    )
    print(
        "Note: missing/failed predictions count as deletions. "
        "Synthetic-fixture CER validates the harness only; it is not real FGO accuracy."
    )


if __name__ == "__main__":
    main()
