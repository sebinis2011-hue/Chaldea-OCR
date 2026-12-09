# Architecture

## Design objective

Expose a small Android library API that accepts an image and returns structured OCR results. The first milestone is still-image recognition; continuous screen processing is a later integration concern.

## Current implementation status

The repository currently contains an Android library module and an initial Kotlin API/data-model skeleton:
- `OcrInput` wraps a caller-owned Android `Bitmap`.
- `TextBounds` represents a non-empty rectangle in original-image pixel coordinates, with exclusive right/bottom edges.
- `TextRegion` represents recognized text, bounds, and optional confidence/language metadata.
- `OcrOptions` contains BCP-47 language hints, a preferred writing direction, and a maximum region count. Japanese (`ja`) and English (`en`) are first-class language constants. Language tags are defensively copied and exposed as an unmodifiable snapshot.
- `OcrErrorCode` and `OcrException` provide stable engine-independent failure categories.
- `OcrEngine.recognize` accepts an Android `CancellationSignal`; adapters can use `throwIfOcrCancelled` at safe checkpoints.
- `ImageTransform` maps OCR bounds between processed and original image coordinate spaces.
- `OcrInput.acquireCpuBitmap` borrows software bitmaps and safely copies hardware-backed bitmaps into a scoped CPU-readable lease.
- `OcrResult` contains image dimensions, regions, engine identifier, and optional processing time. Regions are defensively copied and exposed as an unmodifiable snapshot.
- `OcrEngine` is a blocking adapter interface.

No OCR engine, language model, native runtime, or preprocessing pipeline is integrated. Cancellation is represented in the provisional API contract, but no engine adapter exists yet to validate cooperative cancellation end to end. The API is still provisional and must not be treated as a stable v1 contract. `OcrOptions` and `OcrResult` are regular classes (not data classes) so they can enforce defensive collection snapshots; their final equality/copy semantics remain an API design decision.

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

Coordinates must not silently mix screen pixels, bitmap pixels, and normalized coordinates. Coordinate transforms need explicit tests before preprocessing is added.

## Engine isolation

Application-facing code must not depend directly on a specific OCR vendor's classes. Engine-specific code belongs behind adapters. This allows the project to compare engines and replace one without breaking consumers.

Each adapter must:
- call `OcrInput.requireUsable()` before reading pixels;
- return the original input dimensions;
- map every box to original-image coordinates;
- honor `OcrOptions.maxRegions`;
- report its own stable `engineId`;
- keep native resources scoped to the adapter and release them in `close()`;
- document thread-safety and unsupported image formats;
- explicitly handle hardware-backed bitmaps: convert to a CPU-readable software bitmap where appropriate, or return a typed unsupported-input error;
- avoid network transmission of images or recognized text.

## Runtime constraints

- Recognition is blocking in the current API; callers must execute it off the Android main thread.
- Callers retain Bitmap ownership and must not mutate/recycle it until recognition returns.
- `OcrInput.requireUsable()` detects recycling and dimension changes, but cannot lock the bitmap or detect pixel mutations.
- Android `Bitmap.Config.HARDWARE` is GPU-memory-only; `getPixel()` and `getPixels()` throw for it. A CPU OCR adapter must account for this.
- Unless an adapter documents thread safety, one engine instance must not be used concurrently or closed during recognition.
- Cancellation is cooperative through Android `CancellationSignal`; each adapter must check it between expensive stages.
- Image dimensions and memory use must be bounded by adapters.
- Repeated frames must not create unbounded queues.
- Continuous recognition belongs in a separate scheduling layer, not inside a single-image OCR call.

## Japanese and English game text

The initial game profiles are Japanese (`ja`) for FGO JP and English (`en`) for FGO NA. Language hints are BCP-47 tags, while each engine adapter maps them to its own model identifiers. For a Tesseract adapter, the expected mapping is `ja` to `jpn` (and `jpn_vert` for an explicit vertical-writing mode), and `en` to `eng`. Keep engine-specific identifiers out of the public API.

Japanese game text needs separate evaluation for horizontal and vertical writing. Recognition and reading order are different problems: a recognizer can identify characters while returning dialogue columns in the wrong order. Future result metadata may need writing direction, region grouping, and reading-order hints. Add those only after a representative test corpus defines the behavior.

## Errors and diagnostics

A typed error model is not implemented. Before a public engine adapter is released, define stable failure categories for invalid input, unsupported image format, hardware-backed input that cannot be read, missing language data, engine initialization failure, recognition failure, and closed engine state. Diagnostics must not include screenshot contents or recognized text by default.

## Privacy

Core OCR processing is local. The library must not upload images or recognized text. Any future optional network feature would require explicit documentation and opt-in.

## Build and compatibility

- Android library plugin (AGP) 9.4.1.
- Gradle 9.6.0 in CI.
- JDK/Java target 17.
- compileSdk 36.
- minSdk 23.
- AAR metadata declares `minCompileSdk = 23` because the current public API does not rely on newer compile-time Android APIs.
- Kotlin is compiled through AGP 9 built-in Kotlin support; do not add the legacy `org.jetbrains.kotlin.android` plugin.

The CI workflow currently installs Gradle rather than using a checked-in Gradle Wrapper. Add a verified wrapper before documenting a reproducible local build for contributors.

API compatibility validation has a tooling gap: the standard Kotlin Binary Compatibility Validator currently does not register Android library API tasks for AGP 9 built-in Kotlin (see [issue #312](https://github.com/Kotlin/binary-compatibility-validator/issues/312)). Do not add it and assume coverage exists. Re-evaluate compatible tooling before the API is declared stable.

## References

See [preflight audit](preflight-audit.md) for current gaps, engine-specific risks, licensing decisions, and release acceptance gates.
