# Preflight audit — current repository

Date: 2026-12-14  
Scope: current feature branch before selecting or integrating an OCR engine.

This is a preventive engineering audit, not a claim that the library is production-ready. Findings are separated into confirmed repository gaps, mitigated issues, and risks that require an engine or device experiment.

## Executive status

- The Android library project builds on GitHub Actions; the last completed run before the current expanded CI changes passed.
- The repository now contains experimental Tesseract4Android and PaddleOCR/ONNX Runtime adapters behind the shared API. Neither engine is approved for production use.
- The current feature branch adds BCP-47 language hints for Japanese and English, writing-direction hints, typed errors, cooperative cancellation, affine coordinate transforms, and scoped CPU Bitmap access.
- Android instrumentation tests cover input lifecycle, cancellation mapping, synthetic Japanese/English Tesseract recognition, model switching, PaddleOCR execution, and a real FGO JP screenshot. Synthetic tests have passed in prior runs; the real screenshot test failed on the first whole-strip strategy and is being reworked to test annotated per-label crops.
- Tesseract Japanese/English model assets and PP-OCRv6-small ONNX assets are staged by CI for instrumentation; the demo app is built. Model storage, runtime performance, and accuracy still need device-level validation.
- CI now runs the Gradle `check` lifecycle and debug/release assembly; the latest workflow revision is still being validated.
- Feature-branch CI runs instrumentation on an API 35 emulator. The latest shell-script fix has triggered new push and PR runs; both are in progress. Physical-device validation remains outstanding.
- No accuracy, latency, memory, battery, APK-size, or ABI claims are established.

## Confirmed findings and mitigations

| Priority | Area | Finding | Status / required action |
|---|---|---|---|
| P1 | OCR accuracy | Experimental Tesseract and PaddleOCR adapters are integrated, but real FGO JP UI accuracy is not established. The first full-strip Tesseract test recognized only one unrelated glyph. | Open. Compare segmentation modes on individual annotated labels and broaden the screenshot corpus; do not use synthetic-text success as a proxy for game UI accuracy. |
| P1 | API lifecycle | Recognition remains blocking; cooperative cancellation is now represented by Android CancellationSignal and typed CANCELLED errors. | Partially implemented. Validate cancellation behavior in each adapter before continuous-frame processing. |
| P1 | Bitmap ownership | Caller-owned Bitmap may be recycled or reconfigured during recognition. | Partially mitigated. `OcrInput.requireUsable()` detects recycling and dimension changes. It cannot lock the bitmap or detect pixel mutation; caller must keep it unchanged and alive for the whole call. |
| P1 | Hardware Bitmap | `Bitmap.Config.HARDWARE` pixels cannot be read using `getPixel()`/`getPixels()`; it is GPU-memory-only and immutable. | Open adapter requirement. A CPU OCR adapter must explicitly copy/convert it to a software bitmap or reject it with a typed error. Include this in engine tests and memory benchmarks. |
| P1 | Licensing strategy | Original source is GPL-3.0, while the project is intended to be reusable by other Android applications. GPL linking/distribution implications may be incompatible with some proprietary consumers. | Open. Decide GPL-vs-LGPL-vs-permissive strategy before v1. Do not silently change the license. |
| P2 | Coordinate transforms | Results promise original-image coordinates. | Partially implemented: affine transforms and inverse mapping tests now exist. Add clipping and end-to-end adapter tests before preprocessing is enabled. |
| P2 | Japanese layout | Result model does not represent writing direction, columns, ruby/furigana, or reading order. | Open. Add metadata only after representative horizontal and vertical screenshot tests establish requirements. |
| P2 | API errors | Typed OcrErrorCode/OcrException categories now exist. | Implemented provisionally. Ensure adapters map native failures consistently and never leak raw engine exceptions as the public contract. |
| P2 | Concurrency | Engine interface does not define thread safety. | Contract documented: one call at a time per instance unless adapter documents otherwise; add adapter lifecycle tests. |
| P2 | Tests | Model tests and initial Android instrumentation tests now exist on the feature branch. | Pending CI validation. Adapter, sample-app, and physical-device tests remain open. |
| P2 | Reproducibility | The feature branch now includes Gradle Wrapper scripts/JAR and pins the Gradle 9.6.0 distribution SHA-256. | Implemented provisionally. CI validates the Wrapper JAR through `gradle/actions/setup-gradle@v4` and invokes builds through `./gradlew`; the first complete build and emulator run after correcting the distribution URL are pending. A clean local contributor build is still required. |
| P2 | Collection mutability | Read-only Kotlin `List` can still be backed by a mutable list supplied by a caller. | Mitigated in `OcrOptions` and `OcrResult`: constructor inputs are defensively copied and exposed through unmodifiable snapshots. Add equivalent protection to future collection properties. |
| P2 | API compatibility checks | Common Kotlin Binary Compatibility Validator (BCV) does not currently register Android library tasks with AGP 9 built-in Kotlin. Kotlin's built-in `abiValidation` DSL is also unavailable through the AGP 9 Android library Kotlin extension in the reported setup. | Open tooling gap. Do not add BCV and assume it works: issue #312 documents the missing tasks. Re-evaluate API validation tooling when AGP/Kotlin support changes; meanwhile keep API changes deliberate and test consumer compilation. |
| P2 | Consumer compile SDK | AGP 9 may require library consumers to use the same or higher compile SDK unless AAR metadata sets a lower minimum. | Mitigated in Gradle config: `aarMetadata.minCompileSdk = 23`, because the current public API only references platform APIs available below API 23. Revisit if future code/resources require newer platform APIs. |
| P2 | Repository status | The GitHub repository is currently private. | Keep private until the maintainer explicitly chooses to publish it; do not change visibility automatically. |
| P3 | Provisional API ergonomics | `OcrOptions` and `OcrResult` were changed from data classes to regular classes to guarantee defensive snapshots. This removes generated `copy`, `componentN`, and data-class equality behavior. | Intentional while API is pre-v1. Decide final equality/copy semantics before declaring the public API stable. |

## Engine candidate assessment

Tesseract4Android (adaptech-cz) remains an experimental engine candidate, not a final engine decision. PaddleOCR/ONNX Runtime is also integrated as a separate experimental candidate. Its current 4.9.0 release is based on Tesseract 5.5.1, uses an Apache-2.0 wrapper license, supports Android API 21+, and offers single-threaded Standard and OpenMP variants. Its documentation states that TessBaseAPI is not thread-safe and language data must be placed in an app-readable `tessdata` directory. Start with the Standard variant on the low/mid-range device target and benchmark before considering OpenMP.

The official Tesseract `tessdata_fast` repository provides `jpn`, `jpn_vert`, and `eng` models. The repository documentation says `jpn` loads `jpn_vert` as a secondary model in the normal setup, but explicit vertical-mode testing is still required. Keep the initial runtime profiles separate: JP uses Japanese models; NA uses English. Only load `jpn+eng` when mixed-script UI genuinely requires it, because multi-language recognition can cost more memory and time and may affect recognition.

Neither engine nor model is approved for production until the same screenshot corpus compares accuracy, latency, memory, APK size, model storage, and ABI coverage.

## Engine-specific risks to test (not yet defects in current code)

### Japanese game screenshots

Game dialogue is not equivalent to clean book scans. Likely failure sources include:
- very small glyphs, low-resolution captures, anti-aliasing, gradients, outlines, shadows, and decorative fonts;
- punctuation, dakuten/handakuten, small kana, ellipses, and short isolated strings;
- horizontal dialogue versus vertical text, multi-column ordering, mixed-direction UI, and text over artwork;
- character-name labels and dialogue boxes that should be grouped separately.

A 2025 study of game-text OCR reported that layout and resolution materially affected results; low-resolution images lost dakuten or characters, and variable layouts made region detection a major source of errors. Treat this as evidence to build a game-specific corpus, not as a benchmark for this library.

### Tesseract candidate

Tesseract is a candidate, not a decision. Its official documentation describes image scaling, binarization, noise, skew, borders, and page segmentation as quality factors. Japanese horizontal and vertical cases need separate fixtures; the official ecosystem provides `jpn` and `jpn_vert` model paths. Never assume that changing the language code alone solves layout or reading order.

Before approving a wrapper/model combination, record exact versions/commits, ABI coverage, native dependencies, model hashes, license texts, and redistribution terms. Test the actual Android wrapper, not just desktop Tesseract.

### Memory and throughput

A 12-megapixel ARGB_8888 bitmap is roughly 48 MB before temporary buffers and native copies. Hardware bitmaps avoid application/native pixel heap but require explicit handling for CPU OCR. Android guidance warns that parallel bitmap decoding and high-frequency frame loops can cause native-heap spikes. Any future frame pipeline must bound concurrency and queues, reuse buffers where safe, and measure memory/thermal behavior on low- and mid-range devices.

## Required acceptance gates before v1

1. Complete CI build and Android instrumentation tests using the checked-in Gradle Wrapper, then verify a clean local contributor build.
2. Publish a minimal sample app that consumes the library as a project dependency.
3. Define typed errors, cancellation, thread-safety, bitmap ownership, and engine close semantics.
4. Add coordinate-transform tests covering crop, scale, rotation, and inverse mapping.
5. Create a permission-safe Japanese game screenshot corpus with ground-truth text and boxes.
6. Measure character error rate (CER), word error rate where meaningful, region recall/precision, latency, peak memory, APK size, and battery/thermal impact.
7. Verify engine, wrapper, native runtime, and every model/data license independently.
8. Test at least one physical Android device plus supported emulator/ABI configurations.
9. Document known failures and supported writing directions; do not promise perfect OCR.
10. Establish a reliable public API compatibility check once compatible tooling exists for AGP 9 built-in Kotlin.

## Research references

- [Android Gradle Plugin 9 built-in Kotlin migration](https://developer.android.com/build/migrate-to-built-in-kotlin)
- [Android Gradle Plugin and Gradle compatibility](https://developer.android.com/build/releases/about-agp)
- [Kotlin API predictability: avoid mutable state](https://kotlinlang.org/docs/api-guidelines-predictability.html)
- [Kotlin binary compatibility guidelines](https://kotlinlang.org/docs/api-guidelines-backward-compatibility.html)
- [BCV issue #312: Android library tasks missing with AGP 9 built-in Kotlin](https://github.com/Kotlin/binary-compatibility-validator/issues/312)
- [Android Bitmap API: hardware pixels cannot be read with getPixels](https://developer.android.com/reference/android/graphics/Bitmap)
- [Android AAR minCompileSdk metadata](https://developer.android.com/build/publish-library/prep-lib-release)
- [Android bitmap memory guidance](https://developer.android.com/topic/performance/memory/guide/bitmaps)
- [Tesseract user manual and license](https://tesseract-ocr.github.io/tessdoc/)
- [Tesseract: improving OCR quality](https://tesseract-ocr.github.io/tessdoc/ImproveQuality.html)
- [Tesseract model repository](https://github.com/tesseract-ocr/tessdata_fast)
- [Game text OCR performance study (2025, Japanese)](https://www.anlp.jp/proceedings/annual_meeting/2025/pdf_dir/Q1-17.pdf)
- [GNU GPL FAQ: linking and libraries](https://www.gnu.org/licenses/gpl-faq.html)
- [Android ML Kit Japanese OCR reference (comparison only)](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)

## Current code changes from this audit

The model validation rejects zero-area boxes, non-finite confidence values, blank language tags, invalid region limits, and invalid result metadata. `OcrOptions.languageTags` and `OcrResult.regions` use defensive copies and unmodifiable list wrappers. `OcrInput.requireUsable()` checks recycling and dimension changes. AAR metadata now declares consumer `minCompileSdk = 23`. The engine contract documents bitmap ownership, single-instance concurrency expectations, maximum region count, and cooperative cancellation. The feature-branch CI run for the final PR head must pass before these additions are considered validated. The checked-in Wrapper distribution URL was corrected in commit `c915d943`.
