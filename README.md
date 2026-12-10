# Chaldea OCR

**Offline-first OCR for Android, designed for games and visual text.**

Chaldea OCR is an independent Android OCR library intended to recognize text in images and return structured results, including text regions and their coordinates. Its first target is Japanese and English text in games, with Spanish and additional languages considered as the project matures.

The library is designed to run locally on the device. A network connection or paid hosted API must not be required for core recognition.

## Project status

**Experimental Tesseract adapter; not production-ready.** The feature/tesseract-jp-en-poc branch integrates Tesseract4Android 4.9.0 and includes instrumented smoke tests using pinned official tessdata_fast models. The tests exercise synthetic English and Japanese text, word bounds, language switching, missing models, closed-engine behavior, and pre-cancelled requests.

Passing compilation or emulator smoke tests does not establish accuracy on real game screenshots or performance on physical ARM64 devices. The adapter remains experimental until it is benchmarked with representative FGO JP/NA captures and tested on physical Android hardware.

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
- Experimental Tesseract4Android 4.9.0 adapter using Tesseract 5.5.1.
- Language hints use BCP-47 tags (ja, en) mapped to jpn and eng.
- Japanese writing direction can be hinted as automatic, horizontal, or vertical; vertical recognition has not yet been validated against a dedicated vertical Japanese model.
- Word-level text, bounding boxes, and confidence are returned from Tesseract's result iterator.
- Recognition uses Tesseract4Android's interruptible hOCR recognition path so TessBaseAPI.stop() can interrupt the native recognition operation.
- Typed errors, cancellation checkpoints, affine coordinate transforms, and scoped CPU-readable Bitmap access are implemented provisionally.
- Instrumented smoke tests download pinned model fixtures in CI; model files are not committed or bundled in the library.
- GitHub Actions builds debug/release variants and runs emulator instrumentation tests.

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