# Chaldea OCR

**Offline-first OCR for Android, designed for games and visual text.**

Chaldea OCR is an independent Android OCR library intended to recognize text in images and return structured results, including text regions and their coordinates. Its first target is Japanese and English text in games, with Spanish and additional languages considered as the project matures.

The library is designed to run locally on the device. A network connection or paid hosted API must not be required for core recognition.

## Project status

**Early planning / architecture stage.** No OCR engine has been selected or integrated yet. APIs, performance targets, supported languages, and licensing are subject to validation.

## Goals

- Run OCR locally on Android.
- Return recognized text with bounding boxes and confidence where available.
- Support Japanese game dialogue as an initial use case.
- Keep OCR engines replaceable behind a stable library interface.
- Work on a broad range of Android devices, including modest hardware.
- Provide a documented integration path for independent Android applications.
- Maintain transparent dependency and model licensing.

## Non-goals for the first release

- Training a general-purpose OCR model from scratch.
- Requiring cloud services, accounts, or paid API keys.
- Promising perfect recognition for every game, font, or screen.
- Reconstructing the original game background when drawing translated text.

## Planned architecture

1. **Input** — Android image/frame input and image metadata.
2. **Pre-processing** — optional crop, resize, rotation, and contrast operations.
3. **Detection and recognition** — replaceable local OCR engine adapters.
4. **Post-processing** — text normalization and optional region grouping.
5. **Result API** — text, recognizer metadata, confidence when provided, and image-space bounding boxes.

The first implementation will favor a small, testable API over a large feature set.

## Repository layout

- `docs/architecture.md` — architectural principles and data flow.
- `docs/roadmap.md` — staged development plan.
- `CONTRIBUTING.md` — contribution and testing expectations.
- `THIRD_PARTY_NOTICES.md` — dependency and model license inventory.

## Licensing

The intended license for original project code is **GNU GPL v3.0**. Third-party engines, libraries, and model files retain their own licenses and notices. The project will not claim that the app's license automatically changes the license of separately distributed model weights.

The complete GPL-3.0 license text must be included before the first public source release.

## Development principles

- Offline-first.
- Android-first.
- Small, reviewable changes.
- Tests before performance claims.
- No unverified license or compatibility claims.
- No mandatory paid infrastructure.
