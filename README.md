# Chaldea OCR

**Offline-first OCR for Android, designed for games and visual text.**

Chaldea OCR is an independent Android OCR library intended to recognize text in images and return structured results, including text regions and their coordinates. Its first target is Japanese and English text in games, with Spanish and additional languages considered as the project matures.

The core API remains engine-agnostic. An optional `:chaldea-ocr-mlkit` module provides bundled Japanese Text Recognition v2, and a separate bridge can send recognized text (never screenshots) to a local ChaldeaTranslator instance.

## Project status

**Early prototype.** The repository contains the core OCR API, an optional bundled Japanese ML Kit adapter, and a ChaldeaTranslator HTTP bridge. CI builds both Android library modules. Real-world accuracy, performance, and continuous screen capture still require device testing.

## Modules

- `:chaldea-ocr` — engine-neutral input, options, result, and engine contracts.
- `:chaldea-ocr-mlkit` — optional bundled Japanese OCR engine. The model is packaged with the app rather than downloaded on first use.
- `ChaldeaTranslatorClient` — posts OCR text regions to the local translator API and preserves original image coordinates.

## Data flow

Android image -> local Japanese OCR -> structured text regions -> local ChaldeaTranslator -> Spanish translations paired with original coordinates.

The screenshot itself is not uploaded to the translator service.

## Build

The Android CI workflow checks and builds the core and optional ML Kit modules with JDK 17, Android SDK 36, and Gradle 9.6.

## Documentation

- [Architecture](docs/architecture.md)
- [Roadmap](docs/roadmap.md)
- [Preflight audit](docs/preflight-audit.md)
- [ChaldeaTranslator integration](docs/chaldeatranslator-bridge.md)
- [Contributing](CONTRIBUTING.md)
- [Third-party notices](THIRD_PARTY_NOTICES.md)

## Licensing

Original project code is intended to use GNU GPL v3.0. Third-party engines, SDKs, and model files retain their own licenses and terms. In particular, the optional ML Kit dependency is not relicensed by this repository. Review third-party terms before distributing an application.
