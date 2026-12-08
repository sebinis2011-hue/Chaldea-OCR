# Architecture

## Design objective

Expose a small Android library API that accepts an image and returns structured OCR results. The first milestone is still-image recognition; continuous screen processing is a later integration concern.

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

## Core API concepts

The public API should eventually represent:

- **OcrInput** — image data plus dimensions and coordinate-space metadata.
- **TextRegion** — recognized string, bounding rectangle, and optional confidence.
- **OcrResult** — ordered regions, image dimensions, engine identifier, and processing metadata.
- **OcrOptions** — language hints and bounded processing options.
- **OcrEngine** — engine abstraction with explicit lifecycle and cancellation.
- **OcrError** — typed, documented failure states.

These are conceptual names, not finalized Kotlin declarations. They must be reviewed against the selected OCR engine before implementation.

## Coordinate contract

Bounding boxes must use a documented coordinate space tied to the original input image. If pre-processing resizes or crops an image, the adapter or post-processing layer must map coordinates back to the original image space.

Coordinates must not silently mix screen pixels, bitmap pixels, and normalized coordinates.

## Engine isolation

Application-facing code must not depend directly on a specific OCR vendor's classes. Engine-specific code belongs behind adapters. This allows the project to compare engines and replace one without breaking consumers.

## Runtime constraints

- Recognition must not block the Android main thread.
- Work should be cancellable.
- Image dimensions and memory use must be bounded.
- Repeated frames should not create unbounded queues.
- Continuous recognition should be implemented by a separate scheduling layer, not hidden inside a single-image OCR call.

## Privacy

Core OCR processing is local. The library must not upload images or recognized text. Any future optional network feature would require explicit documentation and opt-in.

## Compatibility

The minimum Android version, Kotlin API surface, image formats, and ABI support are not set yet. They will be selected after a minimal build and device compatibility review.
