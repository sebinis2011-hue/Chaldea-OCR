# Architecture

## Design objective

Expose a small Android library API that accepts an image and returns structured OCR results. The first milestone is still-image recognition; continuous screen processing is a later integration concern.

## Current implementation status

The repository currently contains an Android library module and a provisional Kotlin API/data-model foundation:
- `OcrInput` wraps a caller-owned Android `Bitmap`.
- `TextBounds` represents a non-empty rectangle in original-image pixel coordinates, with exclusive right/bottom edges.
- `TextRegion` represents recognized text, bounds, and optional confidence/language metadata.
- `OcrOptions` contains BCP-47 language hints, a preferred writing direction, and a maximum region count. Japanese (`ja`) and English (`en`) are first-class language constants. Language tags are defensively copied and exposed as an unmodifiable snapshot.
- `OcrErrorCode` and `OcrException` provide engine-independent failure categories.
- `OcrEngine.recognize` accepts an Android `CancellationSignal`; adapters can use `throwIfOcrCancelled` at safe checkpoints.
- `ImageTransform` maps OCR bounds between processed and original image coordinate spaces.
- `OcrInput.acquireCpuBitmap` borrows software bitmaps and copies hardware-backed bitmaps into a scoped CPU-readable lease.
- `OcrResult` contains image dimensions, regions, engine identifier, and optional processing time. Regions are defensively copied and exposed as an unmodifiable snapshot.

Experimental OCR adapters are now present behind the provisional API:
- `chaldea-ocr` contains a Tesseract4Android 4.9.0 adapter with Japanese (`jpn`) and English (`eng`) model selection, word-level bounds, cooperative cancellation, and serialized access to each native engine instance.
- `chaldea-ocr-paddle` contains a separate PaddleOCR/ONNX Runtime adapter using the pinned PP-OCRv6-small detection and recognition models.
- Android instrumentation tests cover synthetic Japanese/English recognition, model switching, typed failures, and a real FGO JP screenshot fixture.

These integrations are experimental, not production-approved. Earlier synthetic recognition tests passed, but they did not prove accuracy on real FGO screens. Both adapters receive the same FGO JP screenshot fixture. In the latest completed Android CI run for PR #6 head `10f1d463`, Tesseract recognized 0/7 target labels and PP-OCRv6 Small recognized 5/7, meeting Paddle's current provisional 5-of-7 gate. Tesseract's vertical Japanese smoke test passed. This is one screenshot-level comparison, not a general accuracy benchmark; Paddle remains experimental and physical-device validation is outstanding.

Recent code-level corrections include preserving the recognition model's declared BGR channel order, padding narrow recognition tensors to the model's supported dynamic width, retaining ONNX SessionOptions until their sessions close, enforcing maxRegions before crop recognition, validating detector/CTC tensor shapes, and releasing OpenCV Mats on exceptional paths. Paddle cancellation is checked between preprocessing, inference, postprocessing, and crop batches, but an ONNX call already in progress cannot be interrupted. These are code changes, not yet validated results. Physical ARM64 testing and a representative screenshot corpus remain required.

The API is not a stable v1 contract. `OcrOptions` and `OcrResult` are regular classes (not data classes) so they can enforce defensive collection snapshots; their final equality/copy semantics remain an API design decision.

## Processing pipeline

```text
Android image
    |
Input validation and coordinate-space definition
    |
Optional image pre-processing
    |
OCR engine adapter
    |
Text and region post-processing
    |
Structured OCR result
```

## Coordinate contract

Bounding boxes must use a documented coordinate space tied to the original input image. If preprocessing resizes, crops, rotates, or deskews an image, the adapter or post-processing layer must map coordinates back to the original image space.

Coordinates must not silently mix screen pixels, bitmap pixels, and normalized coordinates. The current affine transform utility has unit tests for identity, scaling, translation/cropping, and right-angle rotation. Add clipping and end-to-end adapter tests before enabling preprocessing in an engine.

## Engine isolation

Application-facing code must not depend directly on a specific OCR vendor's classes. Engine-specific code belongs behind adapters. This allows the project to compare engines and replace one without breaking consumers.

Each adapter must:
- call `OcrInput.requireUsable()` before reading pixels;
- check cancellation before expensive work and between processing stages;
- return the original input dimensions;
- map every box to original-image coordinates;
- honor `OcrOptions.maxRegions`;
- report its own stable `engineId`;
- keep native resources scoped to the adapter and release them in `close()`;
- document thread-safety and unsupported image formats;
- explicitly handle hardware-backed bitmaps, using `acquireCpuBitmap()` or returning a typed unsupported-input error;
- avoid network transmission of images or recognized text.

## Runtime constraints

- Recognition is blocking in the current API; callers must execute it off the Android main thread.
- Callers retain Bitmap ownership and must not mutate/recycle it until recognition returns.
- `OcrInput.requireUsable()` detects recycling and dimension changes, but cannot lock the bitmap or detect pixel mutations.
- Hardware-backed bitmaps are GPU-memory-only; CPU OCR must use the scoped software copy supplied by `acquireCpuBitmap()`.
- Unless an adapter documents thread safety, one engine instance must not be used concurrently or closed during recognition.
- Cancellation is cooperative through Android `CancellationSignal`; each adapter must check it between expensive stages.
- Image dimensions and memory use must be bounded by adapters.
- Repeated frames must not create unbounded queues.
- Continuous recognition belongs in a separate scheduling layer, not inside a single-image OCR call.

## Japanese and English game text

The initial game profiles are Japanese (`ja`) for FGO JP and English (`en`) for FGO NA. Language hints are BCP-47 tags, while each engine adapter maps them to its own model identifiers. Tesseract maps horizontal `ja` to `jpn`, explicit vertical `ja` to the separate pinned `jpn_vert` model, and `en` to `eng`. Keep engine-specific identifiers out of the public API.

Japanese game text needs separate evaluation for horizontal and vertical writing. Recognition and reading order are different problems: a recognizer can identify characters while returning dialogue columns in the wrong order. The Paddle adapter is currently horizontal-first and rejects an explicit vertical-writing request because it has no dedicated Japanese vertical orientation pipeline. Tesseract's vertical mode is covered by a new instrumented test using `jpn_vert`, but remains unvalidated until CI passes. Future result metadata may need region grouping and reading-order hints; add those only after a representative test corpus defines the behavior.

## Errors and diagnostics

The provisional API defines `OcrErrorCode` values for invalid input, unsupported image formats, missing language data, engine initialization failure, recognition failure, closed engine state, and cancellation. `OcrException` carries the stable code and optional cause. Engine adapters must translate expected engine/runtime failures into these categories; the library currently has no adapter to validate that mapping end to end. Diagnostics must not include screenshot contents or recognized text by default.

## Privacy

Core OCR processing is local. The library must not upload images or recognized text. Any future optional network feature would require explicit documentation and opt-in.

## Build and compatibility

- Android library plugin (AGP) 9.4.1.
- Gradle 9.6.0 pinned in the checked-in Wrapper.
- The distribution SHA-256 is pinned in `gradle/wrapper/gradle-wrapper.properties`.
- JDK/Java target 17.
- compileSdk 36.
- minSdk 23.
- AAR metadata declares `minCompileSdk = 23` because the current public API does not rely on newer compile-time Android APIs.
- Kotlin is compiled through AGP 9 built-in Kotlin support; do not add the legacy `org.jetbrains.kotlin.android` plugin.
- CI uses `gradle/actions/setup-gradle@v4` to validate the checked-in Wrapper JAR and invokes build tasks through `./gradlew`.

The Wrapper distribution URL and checksum must be reviewed together whenever Gradle is upgraded. See [Gradle Wrapper provenance](gradle-wrapper.md).

API compatibility validation has a tooling gap: the standard Kotlin Binary Compatibility Validator currently does not register Android library API tasks for AGP 9 built-in Kotlin (see [issue #312](https://github.com/Kotlin/binary-compatibility-validator/issues/312)). Do not add it and assume coverage exists. Re-evaluate compatible tooling before the API is declared stable.

## References

See [preflight audit](preflight-audit.md) for current gaps, engine-specific risks, licensing decisions, and release acceptance gates.
