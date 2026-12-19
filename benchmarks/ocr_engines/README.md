# OCR engine comparison: MeikiOCR vs PP-OCRv6 Manga

This benchmark is an isolated experiment. It does not replace the Android OCR engine, change shipped models, or merge anything into the stable branch.

## Candidates

1. **MeikiOCR**: game-rendered Japanese text. Upstream: https://github.com/rtr46/meikiocr
2. **PP-OCRv6 Manga v0.3**: Japanese/Chinese manga and illustration text. Upstream: https://huggingface.co/Kellenok/PP-OCRv6_manga
3. Existing Chaldea-OCR engine: baseline, using the same images and device conditions where possible.

## What the upstream evidence actually says

PP-OCRv6 Manga v0.3 publishes a compact FP16 ONNX pipeline: detector 0.92 MB and recognizer 10.71 MB, with a 19,053-symbol dictionary covering JIS X 0208 levels 1 and 2. The model card reports end-to-end CER of 5.98% on manga, 2.74% on webtoons and 14.92% on illustrations. Illustration detector recall is 89.22%. These are upstream results, not Chaldea-OCR measurements and not a promise of equivalent accuracy on game CG. The optional language model is explicitly experimental and not recommended for production.

The gap between manga and illustration results matters: Chaldea-OCR must not label the Manga model a universal illustration solution. We will report results by scene category.

## Why this comparison is split

MeikiOCR is the game-rendered text candidate; PP-OCRv6 Manga is the manga/illustration candidate. Compare detection and recognition separately as well as end-to-end output. A strong recognizer cannot recover text that its detector never finds.

## Fixture policy

- Private user FGO screenshots: keep local; do not commit or upload them.
- The MeikiOCR demo image is a public upstream smoke fixture only, not a held-out benchmark. Its source and SHA-256 are recorded locally. Verify image rights before redistribution.
- Synthetic dialogue fixtures validate the benchmark harness, not real-game accuracy.
- A real held-out set should use screenshots captured by the user with manual transcription. Split by game and scene, not random crops from the same screenshot.

Do not use story walkthroughs, event script dumps, or future event footage. This benchmark is designed to be spoiler-free.

## Run

Python 3.10+ is recommended for the external benchmark environment. The Android app remains Kotlin/ONNX Runtime.

```bash
python -m venv .venv
. .venv/bin/activate
pip install -r benchmarks/ocr_engines/requirements.txt
python benchmarks/ocr_engines/download_public_smoke.py
python benchmarks/ocr_engines/make_synthetic_fixtures.py
```

### MeikiOCR

```bash
pip install meikiocr==0.3.5
python benchmarks/ocr_engines/run_meiki.py \
  --input benchmarks/ocr_engines/fixtures/meiki_demo_example.jpg \
  --output benchmarks/ocr_engines/results/meiki.json
```

The adapter preserves per-character confidence, derives a line mean without discarding the character scores, records image dimensions, elapsed time and process peak RSS. A failed image is retained as an error record.

### PP-OCRv6 Manga v0.3

The real-engine smoke workflow downloads the upstream ONNX/OpenVINO example from immutable source revision `d65838996a00ef6b1c73ca3a700d7a8c5fbbef8a`, patches only two things (pin the model snapshot revision and print complete axis-aligned text bounds), installs OpenVINO and runs the actual FP16 detector + recognizer on CPU.

Manual equivalent:

```bash
python benchmarks/ocr_engines/prepare_ppocrv6_manga.py \
  --output benchmarks/ocr_engines/upstream_ppocrv6/onnx_openvino.py
pip install openvino opencv-python-headless numpy pyclipper huggingface_hub
python benchmarks/ocr_engines/run_ppocrv6.py \
  --input benchmarks/ocr_engines/fixtures/meiki_demo_example.jpg \
  --upstream-script benchmarks/ocr_engines/upstream_ppocrv6/onnx_openvino.py \
  --output benchmarks/ocr_engines/results/ppocrv6-manga.json
```

The current wrapper starts a fresh process for each image, so elapsed time includes model download/cache lookup, runtime initialization and model loading. It is a real-inference smoke test, not a fair latency benchmark. Peak RSS is left null rather than reported incorrectly. A persistent in-process runner and per-child memory measurement are required for fair throughput/RAM comparisons.

## Normalized result schema

```json
{
  "image": "fixture-name.png",
  "engine": "meikiocr",
  "elapsed_ms": 0,
  "peak_memory_mb": null,
  "lines": [
    {
      "text": "recognized line",
      "confidence": null,
      "char_confidences": [],
      "bbox": [0, 0, 1, 1]
    }
  ]
}
```

Coordinates are pixel coordinates in the original image. Confidence may be null when the engine does not expose a comparable score. Keep raw engine scores and calibrate them per model; do not compare raw confidence values across engines.

## Metrics and anti-cheating rules

- CER: character error rate against exact manual ground truth.
- Coverage: fraction of reference images successfully processed.
- Missing or failed images count as deletions in aggregate CER. They are not silently removed from the denominator.
- Duplicate result basenames are rejected to prevent accidental image collisions.
- Detection precision/recall: only when ground-truth boxes are annotated.
- Line ordering: exact sequence and line-level match.
- UI leakage: percentage of UI labels incorrectly included as dialogue.
- Speaker/dialogue separation: measured by the layout layer, not raw OCR.
- Latency: median and p95 after warm-up; report CPU/GPU provider.
- Peak RSS, model size, temperature and sustained thermal drift: measured separately on desktop and target Vivo ARM64 device.

Do not compare one model's GPU timing against another model's CPU timing. Do not report synthetic CER as real FGO accuracy. Do not let a high-accuracy subset hide failed images.

## Required report

For each engine include commit/model revision, model hashes, quantization, runtime version, device, execution provider, image dimensions, settings, CER, coverage, exact-match rate, latency median/p95, peak RSS and failure count. Results without this metadata are not reproducible.

## Architecture direction

- **GAME_UI_DIALOGUE**: MeikiOCR first for rendered game text.
- **ILLUSTRATION_MANGA**: Manga v0.3 first for manga/anime-style artwork.
- **MIXED_SCENE**: one detector first, second engine only on uncovered or low-confidence regions.
- **VERTICAL_TEXT**: explicit orientation and Japanese reading order. Do not infer column order from X coordinate alone.
- **VIDEO**: sample on scene/text changes and deduplicate stable text across frames.

The router must preserve every region, including uncertain detections, with source engine, raw confidence, geometry and orientation. The router should be explainable and lightweight before introducing a separate classifier.

## Current validation boundary

- MeikiOCR: real upstream demo-image inference has succeeded in CI. This confirms the adapter and runtime execute, not general OCR accuracy.
- PP-OCRv6 Manga v0.3: a real ONNX/OpenVINO smoke workflow has been added; result pending.
- CER harness: unit tests now cover missing images, failed predictions, duplicate names, path normalization and exact matches. Synthetic self-test remains harness validation only.
- Android ARM64: not yet tested on the target Vivo.
- No model is selected as the winner and no production engine has been replaced.
