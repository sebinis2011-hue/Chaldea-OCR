# Chaldea OCR

**Offline-first OCR and local translation for Android games.**

Chaldea OCR is evolving into a single Android application for Japanese/English game text recognition and Spanish translation. The experimental OCR pipeline currently uses PP-OCRv6 Small on-device and has a bridge to the separate ChaldeaTranslator runtime.

## Android standalone direction

The active standalone effort is in [the standalone Android runtime plan](docs/standalone-android-runtime.md). The target is one APK that imports a GGUF model and runs translation in-process through llama.cpp Android native libraries. The final Android app should not require Termux, Python, FastAPI, a localhost server, or a separately started terminal process.

**Important: this is a migration in progress, not yet delivered.** The current demo still calls the ChaldeaTranslator HTTP API at 127.0.0.1:8000 and therefore still needs the existing Termux runtime. Do not treat this planning branch as a working standalone APK.

## Current OCR and translation prototype

- PP-OCRv6 Small recognizes Japanese text on-device.
- The demo can send recognized text regions and coordinates to the local ChaldeaTranslator API.
- Screenshots remain on-device.
- The current HTTP integration requires the separate local translator runtime.
- FGO screenshot accuracy, physical-device performance, and continuous overlay behavior remain under evaluation.

## Documentation

- [Standalone Android runtime plan](docs/standalone-android-runtime.md)
- [ChaldeaTranslator integration](docs/chaldea-translator-integration.md)
- [Architecture](docs/architecture.md)
- [Roadmap](docs/roadmap.md)
- [Preflight audit](docs/preflight-audit.md)

## Licensing

Original project code and third-party OCR/inference dependencies retain their respective licenses. Review model and dependency terms before redistribution.
