# Architecture

## Design objective

Expose a small Android library API that accepts an image and returns structured OCR results. The first milestone is still-image recognition; continuous screen processing is a later integration concern.

## Current implementation status

The repository now contains three Android modules:

- `:chaldea-ocr`: engine-neutral Kotlin API and data model (minSdk 23).
- `:chaldea-ocr-tesseract`: optional Tesseract4Android adapter (minSdk 23).
- `:chaldea-ocr-paddle`: optional PP-OCRv6 Android adapter using ONNX Runtime and OpenCV (minSdk 26).
- `:chaldea-ocr-demo`: sample/validation application for exercising local engines.

The provisional API includes:
- `OcrInput` wrapping a caller-owned Android `Bitmap`.
- `TextBounds` using original-image pixel coordinates and exclusive right/bottom edges.
- `TextRegion` with recognized text, bounds, optional confidence and language metadata.
- `OcrOptions` with BCP-47 language hints, writing-direction preference and maximum region count.
- `OcrErrorCode` / `OcrException` for engine-independent failures.
- `OcrEngine.recognize` with cooperative Android `CancellationSignal` support.
- `ImageTransform` for mapping processed-image coordinates back to the original image.
- Scoped CPU-readable bitmap access for hardware-backed inputs.

The Paddle adapter loads PP-OCRv6-small detector, recognizer and dictionary files from an app-private directory. Model downloads are the host application's responsibility; the library does not download model weights. The Tesseract and Paddle adapters are optional engines behind the same provisional API.

**Validation status:** CI has compiled the modules, checked native-library alignment, verified pinned model downloads and packaged test artifacts. The most recent recorded workflow skipped the manual-dispatch Android instrumentation step. Therefore, this status does not establish successful end-to-end Japanese inference in that run. The Paddle instrumentation test exists, but it must be explicitly executed and its report inspected. No physical ARM64 Vivo validation or representative FGO JP/NA accuracy benchmark is claimed.

The API remains provisional, not a stable v1 contract. The repository still needs a clean local contributor build, instrumented validation, benchmark corpus, reading-order evaluation, and a downstream-consumer integration strategy.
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

The initial game profiles are Japanese (`ja`) for FGO JP and English (`en`) for FGO NA. Language hints are BCP-47 tags, while each engine adapter maps them to its own model identifiers. For the Tesseract proof-of-concept candidate, the expected mapping is `ja` to `jpn` (and `jpn_vert` for an explicit vertical-writing experiment), and `en` to `eng`. Keep engine-specific identifiers out of the public API.

Japanese game text needs separate evaluation for horizontal and vertical writing. Recognition and reading order are different problems: a recognizer can identify characters while returning dialogue columns in the wrong order. Future result metadata may need writing direction, region grouping, and reading-order hints. Add those only after a representative test corpus defines the behavior.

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
