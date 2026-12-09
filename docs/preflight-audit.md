# Preflight audit — current repository

Date: 2026-12-09  
Scope: current `main` branch before selecting or integrating an OCR engine.

This is a preventive engineering audit, not a claim that the library is production-ready. Findings are separated into confirmed repository gaps and risks that require an engine or device experiment.

## Executive status

- The Android library project builds on GitHub Actions.
- The current code is an API skeleton and validated data-model prototype; it does not perform OCR.
- No OCR engine, Japanese model, native runtime, or sample consumer app is integrated.
- The current CI build is not equivalent to testing on a physical Android device.
- No accuracy, latency, memory, battery, APK-size, or ABI claims are established.

## Confirmed findings

| Priority | Area | Finding | Required action |
|---|---|---|---|
| P1 | OCR functionality | No OCR engine or language data is integrated. | Keep engine selection open until a repeatable Japanese screenshot benchmark compares candidates. |
| P1 | API lifecycle | Recognition is blocking; cancellation is not in the first API revision. | Keep continuous-frame processing out of scope until cancellation and lifecycle semantics are designed and tested. |
| P1 | Bitmap ownership | The caller owns the Bitmap. Recycling or mutating it during recognition can race with an adapter. | Caller must keep it unchanged and alive until recognition returns; adapters can call the public `OcrInput.requireUsable()` check before reading pixels. This check is not a lock. |
| P1 | Licensing strategy | Original source is GPL-3.0, while the project is intended to be reusable by other Android applications. GPL linking/distribution implications may be incompatible with some proprietary consumers. | Make an explicit GPL-vs-LGPL-vs-permissive licensing decision before publishing a stable library API. Do not silently change the license. |
| P2 | Coordinate transforms | Results promise original-image coordinates, but no preprocessing/rotation/crop transform utility exists yet. | Add tested forward/inverse transforms before introducing crop, resize, rotation, or deskewing in an adapter. |
| P2 | Japanese layout | The result model does not represent writing direction, columns, ruby/furigana, or reading order. | Add explicit layout metadata only after representative horizontal and vertical screenshot tests establish requirements. |
| P2 | API errors | There is no typed error model for unsupported formats, missing models, initialization failure, or native runtime failure. | Design typed failures before shipping an engine adapter. |
| P2 | Concurrency | The engine interface does not define thread safety. | Current contract says one call at a time per instance unless an adapter documents otherwise; test adapter lifecycle and close behavior. |
| P2 | Tests | Existing tests cover model invariants only; there are no Android instrumentation tests, adapter tests, sample-app tests, or real-device tests. | Expand unit tests, add adapter fixtures, and test on a physical device before claiming compatibility. |
| P2 | Reproducibility | CI installs a pinned Gradle version, but the repository has no Gradle Wrapper files. | Add a verified Gradle Wrapper before inviting outside contributors or documenting local build commands. |
| P2 | Collection mutability | Public data classes accept Kotlin List references; callers can pass mutable lists and mutate them after validation. | Decide whether API models need defensive immutable snapshots before freezing the public API. |
| P2 | Repository status | The GitHub repository is currently private. | Keep private until the maintainer explicitly chooses to publish it; do not change visibility automatically. |
| P3 | Documentation | Early planning text did not accurately describe the current code/build status. | Keep README, architecture, roadmap, and this audit synchronized. |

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

A 12-megapixel ARGB_8888 bitmap is roughly 48 MB before temporary buffers and native copies. Preprocessing can multiply peak memory. Any future frame pipeline must use bounded work, avoid unbounded queues, and measure memory/thermal behavior on low- and mid-range devices.

## Required acceptance gates before v1

1. Build and test on CI with a checked-in Gradle Wrapper.
2. Publish a minimal sample app that consumes the library as a project dependency.
3. Define typed errors, cancellation, thread-safety, bitmap ownership, and engine close semantics.
4. Add coordinate-transform tests covering crop, scale, rotation, and inverse mapping.
5. Create a permission-safe Japanese game screenshot corpus with ground-truth text and boxes.
6. Measure character error rate (CER), word error rate where meaningful, region recall/precision, latency, peak memory, APK size, and battery/thermal impact.
7. Verify engine, wrapper, native runtime, and every model/data license independently.
8. Test at least one physical Android device plus supported emulator/ABI configurations.
9. Document known failures and supported writing directions; do not promise perfect OCR.

## Research references

- [Android Gradle Plugin 9 built-in Kotlin migration](https://developer.android.com/build/migrate-to-built-in-kotlin)
- [Android Gradle Plugin and Gradle compatibility](https://developer.android.com/build/releases/about-agp)
- [Android bitmap memory guidance](https://developer.android.com/develop/ui/views/graphics)
- [Tesseract user manual and license](https://tesseract-ocr.github.io/tessdoc/)
- [Tesseract: improving OCR quality](https://tesseract-ocr.github.io/tessdoc/ImproveQuality.html)
- [Tesseract model repository](https://github.com/tesseract-ocr/tessdata_fast)
- [Game text OCR performance study (2025, Japanese)](https://www.anlp.jp/proceedings/annual_meeting/2025/pdf_dir/Q1-17.pdf)
- [GNU GPL FAQ: linking and libraries](https://www.gnu.org/licenses/gpl-faq.html)
- [Android ML Kit Japanese OCR reference (comparison only)](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)

## Current code changes from this audit

The current model validation rejects zero-area boxes, non-finite confidence values, blank language tags, invalid region limits, and invalid result metadata. The input and engine contracts state bitmap ownership, single-instance concurrency expectations, maximum region count, and the lack of cancellation. External adapters can call the public bitmap-liveness check. These changes still require the newest CI run to pass.
