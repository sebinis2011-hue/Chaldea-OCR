# Chaldea OCR

**Offline-first OCR for Android, designed for games and visual text.**

Chaldea OCR is an independent Android OCR library intended to recognize text in images and return structured results, including text regions and their coordinates. Its first target is Japanese and English text in games, with Spanish and additional languages considered as the project matures.

The library is designed to run locally on the device. A network connection or paid hosted API must not be required for core recognition.

## Project status

**Experimental Tesseract and PaddleOCR adapters; not production-ready.** The current feature branch contains Tesseract4Android 4.9.0 and PP-OCRv6 Small through ONNX Runtime. CI pins model revisions and checks their hashes. Tests now include synthetic Japanese/English inputs, Tesseract vertical Japanese, and the same real FGO JP screenshot for both OCR engines.

The real FGO screenshot is a narrow regression fixture, not proof of general game-text accuracy. In the latest completed Android CI run for PR #6 (head `10f1d463`), PP-OCRv6 Small recognized 5/7 target navigation labels and passed its instrumentation test; Tesseract recognized 0/7 labels and remains diagnostic for this FGO UI. The Tesseract vertical Japanese smoke test passed in that run. These results establish an initial comparison on one screenshot only. No physical ARM64 benchmark has yet established latency, peak memory, battery impact, or production readiness.


## ChaldeaTranslator bridge

The demo app now includes an optional local bridge to ChaldeaTranslator:
- PP-OCRv6 recognizes the selected screenshot on-device.
- The demo sends at most 32 non-empty text regions, their confidence, and original-image bounding boxes to ChaldeaTranslator's local `POST /v1/translate/ocr` endpoint.
- The screenshot itself is never uploaded.
- Translations are displayed beside their source text and coordinates.
- The API key is stored in the demo app's private preferences. Cleartext HTTP is permitted only for loopback hosts.

This is an end-to-end screenshot-to-translation prototype, not yet a floating overlay or continuous screen capture. See [the integration guide](docs/chaldea-translator-integration.md) for setup and limitations. The Translator API changes are maintained in the separate [ChaldeaTranslator repository](https://github.com/sebinis2011-hue/Chaldeatranslator).

## Goals

- Run OCR locally on Android.
- Return recognized text with bounding boxes and confidence where available.
- Support Japanese game dialogue (FGO JP) and English game text (FGO NA) as the initial language targets.
- Keep OCR engines replaceable behind a stable library interface.
- Work on a broad range of Android devices, including modest hardware.
- Provide a documented integration path for independent Android applications.
- Maintain transparent dependency and model licensing.

## Non-goals for the first release

- Training a general-purpose OCR model from scratch.
- Requiring cloud services, accounts, or paid API keys.
- Promising perfect recognition for every game, font, or screen.
- Reconstructing the original game background when drawing translated text.
- Continuous video/frame recognition before cancellation, scheduling, and memory limits are validated.

## Current implementation

- Android library module: :chaldea-ocr.
- Minimum Android SDK: 23.
- Compile SDK: 36.
- Java target: 17.
- Public model/API: OcrInput, TextBounds, TextRegion, OcrOptions, OcrResult, and OcrEngine.
- Experimental Tesseract4Android 4.9.0 adapter using Tesseract 5.5.1, with pinned `eng`, `jpn`, and `jpn_vert` test models.
- Experimental PaddleOCR adapter using official PP-OCRv6 Small ONNX detection and recognition models, ONNX Runtime 1.21.1, and OpenCV 5.1.0.
- Language hints use BCP-47 tags; Tesseract maps `ja`/`en` to `jpn`/`eng`. Paddle uses its multilingual model and does not falsely label a caller hint as detected language.
- Tesseract has horizontal and vertical segmentation profiles. Paddle is intended for horizontal UI/dialogue; explicit vertical writing is rejected until a dedicated orientation pipeline is validated.
- Both engines return text regions, original-image bounds, and confidence where available.
- Typed errors, cancellation checkpoints, affine coordinate transforms, scoped CPU-readable Bitmap access, model SHA-256 validation, and per-engine resource cleanup are implemented provisionally.
- CI stages pinned models and the same real FGO JP screenshot for both engines. The latest completed PR #6 run reports 0/7 exact navigation labels for Tesseract and 5/7 for PP-OCRv6 Small; Paddle's current provisional gate is 5 of 7. Tesseract remains a diagnostic comparison for this FGO fixture.
- GitHub Actions builds debug/release variants and runs emulator instrumentation tests. The latest PR head's required checks passed; physical-device validation and a broader labeled corpus are still required.

See the preflight audit (docs/preflight-audit.md) for confirmed gaps, foreseeable failure modes, and acceptance gates.

## Planned architecture

1. **Input** — Android image/frame input and image metadata.
2. **Pre-processing** — optional crop, resize, rotation, and contrast operations.
3. **Detection and recognition** — replaceable local OCR engine adapters.
4. **Post-processing** — text normalization and optional region grouping.
5. **Result API** — text, recognizer metadata, confidence when provided, and image-space bounding boxes.

The first implementation favors a small, testable API over a large feature set.

## Repository layout

- docs/architecture.md — architectural principles and data flow.
- docs/roadmap.md — staged development plan.
- docs/preflight-audit.md — current findings and preventive checks.
- docs/engine-evaluation.md — Japanese/English engine candidates and benchmark gates.
- docs/gradle-wrapper.md — Gradle Wrapper provenance and verification.
- CONTRIBUTING.md — contribution and testing expectations.
- THIRD_PARTY_NOTICES.md — dependency and model license inventory.

## Licensing

The intended license for original project code is **GNU GPL v3.0**; the repository includes the complete LICENSE file. Third-party engines, libraries, and model files retain their own licenses and notices. The project license does not automatically change the license of separately distributed model weights.

**Important library-distribution decision still open:** GPL-3.0 can impose copyleft obligations on applications that distribute a combined work linking the library. Before v1, decide whether GPL-3.0 is intentional for all downstream consumers or whether LGPL/permissive licensing better matches the goal of broad Android-library reuse. Do not change the license without an explicit maintainer decision.

## Development principles

- Offline-first.
- Android-first.
- Small, reviewable changes.
- Tests before performance claims.
- No unverified license or compatibility claims.
- No mandatory paid infrastructure.