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

## Current implementation status (15 December 2026)

The standalone branch now contains:
- A Kotlin translation library with Fate glossary parsing, four prompt profiles, and terminology/structure validation.
- A JNI wrapper and CMake target that fetches llama.cpp at pinned revision 372ff2a63e79e7fce862e68c36e3a9d1a5557a83.
- A CPU-only native GGUF load/generate/unload path, with a conservative 512–4096 context clamp and 1–4 thread clamp.
- A private GGUF importer that accepts a Storage Access Framework Uri, checks the GGUF magic header, copies the model into app-private storage, and persists the selected path.
- Android CI tasks that compile the translation module and its native library for arm64-v8a and x86_64.

This is implementation groundwork, not yet a finished standalone release. The demo screen now imports GGUF files and sends OCR regions directly to the in-process JNI engine; the old localhost HTTP client is no longer used by the screen. A polished model-management screen, full GGUF metadata validation, cancellation/background execution, and physical-phone runtime validation remain outstanding. Treat CI as the build gate, not as proof of real-device stability.

## Model handling

- Import GGUF through Android Storage Access Framework (ACTION_OPEN_DOCUMENT).
- Copy into app-private storage through a temporary file, check the GGUF magic header, then rename into place. Full metadata validation and crash-safe replacement remain follow-up work.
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
2. Add pinned llama.cpp Android native module and CPU-only arm64 build gate. The first JNI load/generate/unload implementation is now present; its smoke test is still pending.
3. Port prompt/glossary/validator behavior and run parity fixtures against Python.
4. Replace the demo HTTP call with the in-process translator. The current demo screen now calls the JNI engine directly; the unused legacy HTTP client is being retired.
5. Add GGUF import and persistent model selection. The storage/import foundation is now present; the user-facing model picker and lifecycle integration are still pending.
6. Remove Termux setup from the Android user's path; retain it only as optional developer/legacy route.
7. Add foreground/live-screen translation only after still-image inference is stable.

## Non-goals for the first standalone milestone

- No remote translation service or paid API.
- No required Termux installation.
- No required root access.
- No automatic GGUF download.
- No promise of GPU acceleration on every Android chipset.
- No continuous screen capture until battery, thermal, and memory behavior are measured.
