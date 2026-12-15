# Standalone Android runtime: remove the Termux dependency

## Decision

Chaldea OCR + ChaldeaTranslator should become one installable Android application. Termux, the Python virtual environment, FastAPI, and the separately launched llama.cpp server are legacy/development execution paths, not runtime dependencies of the final APK.

The first supported target is arm64-v8a Android. Keep OCR and translation behind interfaces so UI code is not coupled to native inference.

## Target architecture

Chaldea Android app:
- Capture / image picker / optional future screen overlay.
- OCR pipeline: existing PP-OCRv6 Small Android adapter (ONNX Runtime + OpenCV).
- Translation pipeline in Kotlin: Fate glossary, terminology validation, Index-Translate prompt rules ported from Python.
- LocalInferenceEngine interface backed by llama.cpp Android native libraries (JNI / NDK).
- Model manager for user-imported GGUF files stored privately by the app.

Translation becomes a direct in-process call. No localhost HTTP, API authentication, Uvicorn, shell script, or external terminal app is needed.

## Model handling

- Import GGUF through Android Storage Access Framework (ACTION_OPEN_DOCUMENT).
- Copy into app-private storage through a temporary file, validate size and GGUF metadata, then atomically rename.
- Persist selected model ID and private path across restarts.
- Do not bundle the 2B GGUF in the APK: it is large and model licensing/distribution is separate.
- Do not silently download a model. Offer explicit import and storage estimates.
- Keep Index Translate 2B Q4_K_M as the initial recommended model; preserve the project's exclusion of Qwen.

## Native inference

Use the official llama.cpp Android integration as the implementation reference, not a spawned CLI process. Build/package the native runtime with Android NDK/CMake and expose a small Kotlin API:
- loadModel(path, contextSize, threadCount)
- translate(prompt, maxTokens, cancellation)
- unloadModel()
- getRuntimeInfo()

Pin an upstream llama.cpp revision, build arm64-v8a first, and do not assume Vulkan/OpenCL support. CPU inference is the baseline; GPU backends are separate experiments. Native calls run on a worker dispatcher and support cancellation and resource cleanup.

## Porting the translator

Move the behavior, not the Python web server:
1. Port core/prompts.py prompt construction and glossary/fate.json lookup to Kotlin.
2. Port relevant rules from core/validator.py and retain regression fixtures.
3. Preserve dialogue, narration, thought, and ability content types.
4. Preserve context, character hints, token limits, Index-Translate formatting constraints, and Fate terminology.
5. Replace LlamaCppServerEngine HTTP calls with LocalInferenceEngine calls.
6. Reuse the OCR batch data contract internally so translations retain region IDs and original image bounds. No API key is needed in the standalone path.

FastAPI can remain an optional desktop/development adapter, but it must not be required by Android.

## Android lifecycle and UX

- Use a foreground service only for user-started long-running inference or screen translation, with a visible notification and explicit stop action.
- Request screen-capture permission only when the user enables live translation. Never capture silently.
- Keep OCR/translation off the main thread; bound concurrency and batch size.
- Persist model selection, glossary version, language/game profile, and UI settings.
- Show model loading, memory pressure, cancellation, and inference errors.
- A floating overlay is a later stage; first deliver reliable image-picker OCR + local translation without Termux.

## Device constraints and acceptance gates

The target is a modest ARM64 Android phone with about 7.3 GiB RAM. The 2B Q4 model plus OCR/native libraries can create memory pressure. Model loading alone does not prove sustained stability.

Before the standalone path is called complete, CI and device testing must establish:
- APK builds with native arm64 library and no Termux/Python/localhost requirement.
- GGUF import, selection persistence, app restart, unload/reload.
- Japanese/English prompt translation with terminology parity against Python.
- OCR -> local translation -> original-coordinate result end-to-end.
- Cancellation, repeated translations, background/foreground transitions, and low-memory behavior without crashes.
- Cold/warm latency, peak memory, and thermal behavior measured on a physical arm64 phone.

## Migration strategy

1. Add Kotlin translation core and regression tests while retaining the existing demo.
2. Add pinned llama.cpp Android native module and CPU-only arm64 smoke test.
3. Port prompt/glossary/validator behavior and run parity fixtures against Python.
4. Replace demo HTTP client with in-process translator.
5. Add GGUF import and persistent model management.
6. Remove Termux setup from the Android user's path; retain it only as optional developer/legacy route.
7. Add foreground/live-screen translation only after still-image inference is stable.

## Non-goals for the first standalone milestone

- No remote translation service or paid API.
- No required Termux installation.
- No required root access.
- No automatic GGUF download.
- No promise of GPU acceleration on every Android chipset.
- No continuous screen capture until battery, thermal, and memory behavior are measured.
