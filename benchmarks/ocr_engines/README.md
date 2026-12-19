# OCR engine comparison: MeikiOCR vs PP-OCRv6 Manga

This benchmark is an isolated experiment. It does not replace the Android OCR engine, change shipped models, or merge anything into the stable branch.

## Candidates

1. **MeikiOCR**: game-rendered Japanese text. Upstream: https://github.com/rtr46/meikiocr
2. **PP-OCRv6 Manga v0.3**: Japanese/Chinese manga and illustration text. Upstream: https://huggingface.co/Kellenok/PP-OCRv6_manga
3. Existing Chaldea-OCR engine: baseline, using the same images and device conditions where possible.

## Why this comparison is split

The two candidates expose different strengths. MeikiOCR is the domain-specific game-text candidate; PP-OCRv6 Manga is a compact illustration/manga OCR pipeline. We must compare detection and recognition separately as well as end-to-end output.

## Fixture policy

- `user_fgo_dialogue.png`: private user-supplied FGO screenshot. Keep local; do not commit or upload it.
- `meiki_demo_example.jpg`: optional smoke-test image downloaded from the MeikiOCR project's own demo Space. It is not a held-out benchmark and must not be used to claim general accuracy. Check upstream image rights before redistribution.
- Synthetic dialogue fixtures: generated locally by `make_synthetic_fixtures.py`; their exact ground truth is stored beside each image. These validate the harness, not real-game accuracy.
- For a real held-out set, use screenshots captured by the user from FGO JP/NA, with their own transcription. Keep them private unless the user explicitly chooses otherwise.

Do not use story walkthroughs, event script dumps, or future event footage. This benchmark is designed to be spoiler-free.

## Run

Python 3.10+ is recommended for the external benchmark environment. The Android app remains Kotlin/ONNX Runtime.

```bash
python -m venv .venv
. .venv/bin/activate
pip install -r requirements.txt
python benchmarks/ocr_engines/download_public_smoke.py
python benchmarks/ocr_engines/make_synthetic_fixtures.py
```

### MeikiOCR

```bash
pip install meikiocr
python benchmarks/ocr_engines/run_meiki.py --input benchmarks/ocr_engines/fixtures --output benchmarks/ocr_engines/results/meiki.json
```

### PP-OCRv6 Manga

Download the ONNX FP16 files from the upstream model card:
- `det/manga_det.onnx`
- `rec/manga_rec.onnx`
- `ppocrv6_dict.txt`

Use the upstream inference example and export its result to the normalized JSON schema below. Do not substitute a generic PP-OCR model: it must be the Manga v0.3 checkpoint. Record exact model SHA-256 values and inference settings.

### Normalized result schema

```json
{
  "image": "fixture-name.png",
  "engine": "meikiocr",
  "elapsed_ms": 0,
  "peak_memory_mb": null,
  "lines": [
    {"text": "recognized line", "confidence": null, "bbox": [0, 0, 1, 1]}
  ]
}
```

Coordinates are pixel coordinates in the original image. Confidence may be null when the engine does not expose a comparable score.

## Metrics

- CER: character error rate, computed against exact ground truth.
- Detection recall/precision: only when ground-truth boxes are annotated.
- Line ordering: exact sequence order and line-level match.
- UI leakage: percentage of UI labels incorrectly included as dialogue.
- Speaker/dialogue separation: measured by the FGO layout layer, not by raw OCR.
- Latency: median and p95 after one warm-up; report CPU/GPU provider.
- Peak RSS: measured separately on desktop and on the target Vivo ARM64 phone.
- Thermal drift: repeat the same batch after sustained inference.

Do not compare one model's GPU timing against another model's CPU timing. Do not report CER on synthetic fixtures as real-world quality.

## Required report

For each engine include commit/model revision, model hashes, quantization, runtime version, device, execution provider, image dimensions, settings, CER, latency median/p95, peak RSS, and failures. A result without this metadata is not reproducible.

## Current status

Harness specification and smoke-fixture downloader are being added. Actual model execution and the Android/Vivo comparison remain pending. No model has been selected as the winner.

## Executable adapters

The benchmark scripts are intentionally outside the Android app:

```bash
python benchmarks/ocr_engines/run_meiki.py --input benchmarks/ocr_engines/fixtures --output benchmarks/ocr_engines/results/meiki.json
```

For PP-OCRv6 Manga, download the upstream example and run:

```bash
hf download Kellenok/PP-OCRv6_manga examples/onnx_openvino.py --local-dir benchmarks/ocr_engines/upstream_ppocrv6
python benchmarks/ocr_engines/run_ppocrv6.py --input benchmarks/ocr_engines/fixtures --upstream-script benchmarks/ocr_engines/upstream_ppocrv6/examples/onnx_openvino.py --output benchmarks/ocr_engines/results/ppocrv6.json
```

Score against synthetic ground truth:

```bash
python benchmarks/ocr_engines/score_cer.py --ground-truth benchmarks/ocr_engines/fixtures/synthetic/ground_truth.json --results benchmarks/ocr_engines/results/meiki.json
```

The PP-OCRv6 adapter parses the upstream example's printed line text. Bounding boxes are incomplete in this first adapter; detection metrics require exporting the full polygons from the upstream example. Its per-image process startup includes runtime/model loading and is therefore a smoke benchmark, not a fair latency comparison. For fair latency, use a persistent in-process runner and report warm-up separately.
