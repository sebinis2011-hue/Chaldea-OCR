# Optional PaddleOCR engine

This Android API 26+ module adapts the official PaddleOCR Android PP-OCRv6 SDK. The core module remains API 23.

## OpenCV runtime

The adapter uses the official OpenCV Android AAR from Maven Central:

- Dependency: `org.opencv:opencv:5.1.0`
- Native initialization: `OpenCVLoader.initLocal()`
- License: Apache-2.0

This replaces the previous QuickBird OpenCV fork. The Android CI checks the OpenCV 5.1.0 AAR for both `arm64-v8a` and `x86_64`, and verifies that every ELF load segment has at least 16 KB alignment. The emulator test covers x86_64; physical ARM64 device validation is still required.

## Japanese-capable test model

The Android instrumentation smoke test uses official **PP-OCRv6-small** ONNX models. PaddleOCR's documentation identifies the small recognition model as multilingual, including Japanese. The tiny recognition model is not used for this test.

| File | Pinned model repository revision | SHA-256 |
|---|---|---|
| `det/inference.onnx` | `PaddlePaddle/PP-OCRv6_small_det_onnx@28fe5895c24fd108c19eb3e8479f4ab385fbfc62` | `d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e` |
| `rec/inference.onnx` | `PaddlePaddle/PP-OCRv6_small_rec_onnx@b8f84f0b80c529de40b4fbb3544b84fa7233a513` | `5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634` |
| `rec/inference.yml` | `PaddlePaddle/PP-OCRv6_small_rec_onnx@b8f84f0b80c529de40b4fbb3544b84fa7233a513` | `ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1` |

The model repositories declare Apache-2.0. CI downloads these immutable revisions and verifies the SHA-256 of each file before running instrumentation tests. Test weights are temporary CI assets and are not committed or bundled into the library. The optional `:chaldea-ocr-demo` test app downloads the same pinned files on first launch into app-private storage and verifies each SHA-256 before inference; the library itself never downloads models.

## Host-app model contract

Supply an app-private model directory containing:
- `det/inference.onnx`
- `rec/inference.onnx`
- `rec/inference.yml`

The adapter validates the pinned SHA-256 values by default through `PaddleModelFiles`. An explicit hash map is required to evaluate a different model revision; passing an empty map deliberately disables integrity checks.

Run recognition off the main thread. Calls on one engine instance are serialized. Cancellation cannot interrupt an ONNX inference already in progress; it is checked between preprocessing, ONNX inference, postprocessing, and crop batches.

## Validation

The Android instrumentation test loads the pinned PP-OCRv6-small weights into ONNX Runtime, renders Japanese text into a bitmap, executes the complete detection + recognition pipeline, and asserts Japanese output plus valid bounds and confidence values. It also runs the same real FGO JP screenshot used by the Tesseract fixture and applies the same minimum 3-of-7 navigation-label gate. This is an emulator accuracy regression gate, not a broad accuracy benchmark or a substitute for testing on a physical ARM64 device.

## Writing direction limitation

This adapter is intended for horizontal Japanese/English UI and dialogue. The default AUTO mode uses a crop-aspect heuristic for rotated text; it is not a Japanese vertical-writing classifier. Explicit `OcrWritingDirection.VERTICAL` is rejected rather than silently returning unreliable column order. For upright vertical Japanese, use the Tesseract adapter with `jpn_vert` and `PSM_SINGLE_BLOCK_VERT_TEXT`, and evaluate the result on representative FGO screens.

Upstream source: PaddlePaddle/PaddleOCR commit `5cf92330404ea5860077b488557bdce2268e980e`. Source files retain Apache-2.0 headers; see UPSTREAM_LICENSE_APACHE_2.0.
