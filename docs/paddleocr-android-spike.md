# PaddleOCR Android integration spike

Status: research and integration design only. No PaddleOCR runtime or model is integrated by this change.

## Decision

Evaluate the official PaddleOCR Android SDK as an optional second engine for Japanese FGO screenshots. Keep the existing Tesseract adapter unchanged. Do not select a default engine until both engines run against the same versioned screenshot corpus on the target physical device.

The initial candidate is PP-OCRv6 Small (detection + recognition), with Tiny retained as a lower-memory fallback candidate. Medium is not the first target for a mid-range Android device.

## Upstream implementation reviewed

- Repository: https://github.com/PaddlePaddle/PaddleOCR
- Reviewed upstream commit: `5cf92330404ea5860077b488557bdce2268e980e`
- Android deployment guide: https://www.paddleocr.ai/latest/en/version3.x/inference_deployment/cross_platform/android_deployment.html
- SDK module: `deploy/ppocr-android/ppocr-sdk`
- License: Apache-2.0 (retain upstream copyright and license notices if source files are copied).

The upstream SDK implements text detection + text recognition using ONNX Runtime and OpenCV, exposes Bitmap and byte-array recognition, returns quadrilateral boxes, text and confidence, and reports per-stage timing. It separates the SDK from its Compose demo and documents source-module and AAR integration.

## Compatibility findings

The upstream Android example currently documents:

| Component | Upstream version / requirement |
|---|---|
| Android minSdk | 26 |
| JDK | 17 |
| ONNX Runtime Android | 1.21.1 |
| OpenCV Android | 4.5.3 |
| Kotlin | 2.1.0 |
| Coroutines Android | 1.9.0 |

Chaldea-OCR currently declares minSdk 23. Do not silently raise the core library's minimum SDK. Preferred design is a separate optional `:chaldea-ocr-paddle` Android library module with minSdk 26, depending on the core API. This lets existing Tesseract/core consumers retain API 23 compatibility while Paddle users opt into the newer engine.

The target Vivo V2436 runs Android 16 and is above API 26, but this does not establish ABI compatibility, successful native library loading, memory use, or inference performance on that device. Validate ARM64 native dependencies on physical hardware.

## Important model-loading blocker

The upstream SDK's public factory accepts model paths as Android asset paths. Its current ONNX session manager reads models through `context.assets.open(...)`, and the recognition dictionary parser also reads `inference.yml` from assets.

That is not sufficient for Chaldea-OCR's desired import-once model workflow, where users can import model files into app-private storage without rebuilding the APK.

Before integration, fork/adapt the upstream loader behind a small model-source abstraction that supports:
- app-private filesystem files (preferred);
- packaged assets for tests/demo only;
- validation of all required files before initializing sessions;
- model metadata and SHA-256 verification;
- explicit release of ONNX sessions and native resources.

Do not copy model weights into Git or the library AAR. Model files should be user-provided or downloaded from a documented upstream source after an explicit user action. Record the exact model source, version, hash, and license independently from the runtime license.

## Proposed module boundary

```text
:chaldea-ocr                 Core API + existing Tesseract adapter (minSdk 23)
        ^
        |
:chaldea-ocr-paddle          Optional Paddle adapter (minSdk 26)
        |
        +-- ONNX Runtime Android
        +-- OpenCV Android
        +-- PaddleOCR detection/recognition implementation
        +-- filesystem model provider
```

The optional module must implement the existing engine-independent `OcrEngine` contract and map Paddle quadrilateral points to `TextBounds` in original input-image coordinates. It must preserve the public BCP-47 language hints (`ja`, `en`) and must not expose Paddle classes in the core API.

The upstream SDK currently owns its model loading, inference and post-processing. Keep the first adapter thin; only fork the minimum upstream files needed for filesystem-backed model loading and cancellation/lifecycle integration. Preserve Apache-2.0 notices for all copied source.

## Risks to resolve before coding the adapter

1. **Japanese model suitability:** confirm that the selected PP-OCRv6 Small recognition weights and dictionary actually include Japanese characters. The general PP-OCRv6 documentation lists Japanese among supported languages, but that is not proof that every downloadable Android model package is the multilingual variant.
2. **Model package provenance:** pin official model URLs/revisions, SHA-256 values and license notices. Do not guess Hugging Face/BOS asset filenames.
3. **Cancellation:** upstream public `recognize` currently does not accept Android `CancellationSignal`. Add cooperative checks around detection/recognition and document that an in-flight ONNX call may not be interruptible.
4. **Memory:** detection bitmaps, OpenCV Mats, tensor arrays and ONNX sessions can create substantial native/heap pressure. Bound image dimensions and serialize calls per engine instance.
5. **Coordinates:** validate quadrilateral ordering, clipping and mapping to original bitmap pixels.
6. **Vertical Japanese:** do not claim vertical-layout support until FGO vertical samples and reading order are tested.
7. **Licensing:** review ONNX Runtime, OpenCV, PaddleOCR source, model weights and every transitive native library independently.

## Benchmark gate

Use the existing five FGO JP screenshots and the existing 48 curated ground-truth labels. Keep the original and 2x Tesseract results unchanged.

Compare:
- Tesseract original and 2x;
- PP-OCRv6 Small on original images;
- PP-OCRv6 Tiny if Small exceeds the memory/latency budget.

Report exact-match label accuracy only as a legacy comparison metric. Add Japanese character error rate (CER), detection precision/recall and box overlap once ground-truth text and quadrilaterals are available. Record device model, Android version, model hashes, cold-load time, warm latency, peak memory, and failures.

No accuracy or performance claim is accepted from the upstream vendor benchmark as a substitute for FGO screenshots on the target device.

## Acceptance criteria

- [ ] Optional module builds without changing core minSdk 23.
- [ ] No model weights are committed or bundled in the library.
- [ ] App-private model import, validation, persistence and cleanup work.
- [ ] Missing/corrupt model files produce typed errors.
- [ ] Japanese and English recognition smoke tests pass on emulator.
- [ ] ARM64 native libraries load and recognize text on a physical Android device.
- [ ] Results map to the core `TextRegion` contract and original-image coordinates.
- [ ] Cancellation, serialization and release lifecycle are tested.
- [ ] Five-image FGO benchmark is reported against Tesseract baseline.
- [ ] All source, runtime and model licenses/notices are documented.

## Current outcome

This spike establishes a reviewed upstream revision, dependency versions, compatibility boundary and the model-import blocker. It intentionally does not add a non-functional adapter stub or claim that PaddleOCR has improved Chaldea-OCR accuracy. The next code change should implement the optional module and filesystem-backed model provider, then run CI before opening it to device benchmarking.
