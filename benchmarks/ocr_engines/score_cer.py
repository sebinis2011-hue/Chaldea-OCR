#!/usr/bin/env python3
"""Compute character error rate from fixture ground_truth.json and normalized OCR JSON."""
from __future__ import annotations
import argparse, json
from pathlib import Path

def edit_distance(a: str, b: str) -> int:
    prev = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        cur = [i]
        for j, cb in enumerate(b, 1):
            cur.append(min(cur[-1] + 1, prev[j] + 1, prev[j-1] + (ca != cb)))
        prev = cur
    return prev[-1]

def normalize(s: str) -> str:
    return "".join(s.split())

def main():
    p = argparse.ArgumentParser()
    p.add_argument("--ground-truth", required=True)
    p.add_argument("--results", required=True)
    args = p.parse_args()
    gt = json.loads(Path(args.ground_truth).read_text(encoding="utf-8"))
    results = json.loads(Path(args.results).read_text(encoding="utf-8"))
    truth = {x["image"]: "".join(x.get("lines", [])) for x in gt}
    by_name = {Path(x["image"]).name: x for x in results}
    total_edits = total_chars = matched = 0
    for name, expected in truth.items():
        result = by_name.get(name)
        if not result or result.get("error"):
            print(f"{name}: MISSING/ERROR")
            continue
        actual = "".join(line.get("text", "") for line in result.get("lines", []))
        expected, actual = normalize(expected), normalize(actual)
        edits = edit_distance(expected, actual)
        total_edits += edits
        total_chars += len(expected)
        matched += 1
        print(f"{name}: CER={edits / max(1, len(expected)):.4f} expected={expected!r} actual={actual!r}")
    print(f"SUMMARY: matched={matched}/{len(truth)} CER={total_edits / max(1,total_chars):.4f}")
    print("Note: synthetic-fixture CER validates the harness only; it is not real FGO accuracy.")

if __name__ == "__main__":
    main()
