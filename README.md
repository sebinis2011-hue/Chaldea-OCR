# Chaldea OCR

**OCR and local Spanish translation for Android games.**

Chaldea OCR combines on-device Japanese/English OCR with an in-process llama.cpp translator. The standalone branch is being built to remove Termux, Python, FastAPI, localhost HTTP, and the separately launched translation server from the Android user workflow.

## Standalone Android runtime

The current standalone branch now has:
- PP-OCRv6 Small recognition running on-device.
- Kotlin translation prompts, Fate glossary parsing, and terminology/output validation.
- An Android JNI runtime that loads and runs user-imported GGUF models through llama.cpp.
- GGUF import through Android's document picker, with the selected model stored in app-private storage.
- The demo screen wired to translate OCR regions locally without the old HTTP client or API-key dialog.

The model is not bundled in the APK. Import the Index-Translate 2B Q4_K_M GGUF model yourself. The first launch may need internet access to fetch the OCR model files; after they are present, OCR and translation inference run locally.

**Validation status:** this is still a draft migration branch. Android CI is building the native runtime, and physical-device testing on the target Vivo phone has not yet been completed. Do not treat the branch as a release APK until CI passes and model import, inference, memory use, and translation quality are tested on a real device.

## Documentation

- [Standalone Android runtime plan and status](docs/standalone-android-runtime.md)
- [ChaldeaTranslator integration](docs/chaldea-translator-integration.md)
- [Architecture](docs/architecture.md)
- [Roadmap](docs/roadmap.md)
- [Preflight audit](docs/preflight-audit.md)

## Licensing

Original project code and third-party OCR/inference dependencies retain their respective licenses. Review model and dependency terms before redistribution.
