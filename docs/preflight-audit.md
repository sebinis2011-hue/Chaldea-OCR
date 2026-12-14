# Preflight audit — current repository

Date: 2026-12-14  
Scope: current feature branch after the dual-engine Japanese OCR implementation and code-level reliability audit.

This is a preventive engineering audit, not a claim that the library is production-ready. Findings are separated into confirmed repository gaps, mitigated issues, and risks that require an engine or device experiment.

## Executive status

- The repository contains two experimental adapters behind the shared API: Tesseract4Android 4.9.0 and PP-OCRv6 Small through ONNX Runtime 1.21.1/OpenCV 5.1.0.
- Both engines run against the same real FGO JP screenshot fixture. In the latest completed Android CI run for PR #6 head `10f1d463`, Tesseract recognized 0/7 target labels and PP-OCRv6 Small recognized 5/7, meeting Paddle's provisional 5-of-7 gate.
- Tesseract's vertical Japanese smoke test passed in that run. Its 0/7 FGO UI result means it should remain diagnostic rather than the primary Japanese game-UI candidate. One screenshot is not a representative OCR corpus.
- Recent reliability fixes address a BGR/RGB mismatch in the recognition preprocessor, ONNX SessionOptions lifetime, late maxRegions enforcement, CTC/detector tensor shape validation, OpenCV Mat cleanup, and cancellation checkpoints between Paddle pipeline stages.
- PP-OCRv6 Small is retained as the Japanese-capable mobile candidate. PP-OCRv6 Tiny is not selected because the official model documentation excludes Japanese from its 49-language tiny model.
- Tesseract CI now pins eng, jpn, and jpn_vert. A vertical Japanese instrumented test has been added; its result is pending.
- PaddleOCR explicitly rejects a vertical-writing request rather than pretending its horizontal recognizer has a validated Japanese vertical-text pipeline. Its AUTO mode uses a crop-aspect heuristic and is not a vertical-writing classifier.
- Paddle model files are pinned by default SHA-256 values in PaddleModelFiles; alternate revisions require an explicit hash map. The demo now reuses the loaded engine, bounds image decode dimensions, and serializes native cleanup after active worker tasks.
- The latest completed Android CI run for PR #6 head `10f1d463` passed the required checks and completed instrumentation. The emulator fixture reported PaddleOCR 5/7 and Tesseract 0/7 exact target labels. This does not establish physical-device performance, broad accuracy, memory, battery, or thermal behavior.
- PR #6 remains open, in Draft, and unmerged. The current CI checks are green, but corpus expansion, physical ARM64 validation, and the licensing decision remain open before production approval.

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


## Current code-level audit findings — 2026-12-14

The following issues were identified in the current feature branch and patched. Each item still requires the fresh CI run and, where noted, device validation.

| Priority | Confirmed issue | Correction added | Remaining proof |
|---|---|---|---|
| P1 | Recognition preprocessing converted BGR crops to RGB even though the pinned PP-OCRv6 Small recognition YAML declares BGR input. | Removed the channel swap; added an instrumented tensor-channel assertion. | CI instrumentation and same-image FGO comparison. |
| P1 | ONNX SessionOptions were closed immediately after creating sessions, rather than after those sessions were closed. | Retain options for the lifetime of both sessions; close sessions first and options last, including failed initialization cleanup. | Android instrumentation and repeated open/close stress test. |
| P1 | Paddle applied maxRegions after recognition, so it could process many crops that were later discarded. | Limit sorted boxes before crop creation and ONNX recognition. | Benchmark high-region screenshots and compare p95 latency/RAM. |
| P1 | Recognition result count was assumed to equal crop count; a mismatch could produce an out-of-range access and misassociate text with boxes. | Validate batch cardinality and fail with a typed recognition error. | Add a fake-session test if the pipeline is later made injectable. |
| P1 | CTC output shape/class count and detector probability-map shape were trusted without validation. | Validate ranks, dimensions, dictionary class count, and tensor lengths before decoding or allocating OpenCV maps. | Unit tests and real model inference in CI. |
| P1 | Tesseract's earlier test combined label matches across segmentation modes, allowing two weak modes to collectively pass. | Score each mode independently; the best single mode must meet the 3-of-7 gate. | Fresh emulator run and larger screenshot corpus. |
| P1 | Paddle had only a synthetic Japanese smoke test, not a real FGO comparison. | Added a PP-OCRv6 Small test using the exact same FGO JP screenshot and seven target labels. | CI result and physical ARM64 run. |
| P1 | OpenCV Mat instances in preprocessing, perspective crop, and DB score calculation could survive exceptional paths. | Added finally cleanup and resource ownership transfer in those paths; added preprocessing tests. | Repeated recognition stress test with native-heap monitoring. |
| P2 | Model integrity checks were optional by default, so a model directory could contain a different or damaged revision. | Pin the three official PP-OCRv6 Small model hashes as the default PaddleModelFiles contract. | Verify demo download and host-app import paths on device. |
| P2 | Paddle echoed a caller's language hint as if it had detected the language of each text region. | Return languageTag=null for the unified multilingual recognizer unless language is actually determined. | Consumer integration test. |
| P2 | Paddle's explicit vertical writing hint had no validated Japanese vertical-recognition pipeline. | Reject explicit VERTICAL requests with a typed input error; route that use case to Tesseract jpn_vert. | Tesseract vertical fixture must pass CI; broaden to real vertical game screens. |
| P2 | Paddle cancellation was checked only around the whole pipeline. | Add checks before/after detector and recognizer stages and between crop batches. In-flight ONNX inference remains non-interruptible. | Deterministic cancellation test and responsiveness benchmark. |
| P2 | The demo rebuilt ONNX sessions for every image and decoded arbitrary images without a dimension cap. | Reuse one engine on its worker thread, queue close after active tasks, and downsample only images exceeding 4096 px on the longest side. | Lifecycle rotation/background tests and memory benchmark. |
| P2 | Documentation did not reflect both engines or the new real-image tests; some Tesseract hashes were stale. | Updated project, architecture, engine, and preflight documentation; corrected Tesseract pins and added jpn_vert. | Review docs after CI results. |

### Research-backed model and preprocessing decisions

- Official PP-OCRv6 documentation states that the Small/Medium models cover Japanese among 50 languages; Tiny supports 49 languages and excludes Japanese. Keep Small as the candidate for Japanese UI, not Tiny.
- The pinned recognition model YAML declares img_mode: BGR and dynamic input widths beginning at 160. The adapter now preserves BGR and pads narrow crops to a supported width instead of swapping channels or stretching glyphs.
- The model's multilingual dictionary is broad, but a dictionary containing Japanese characters does not guarantee correct reading of every game font, small kana, punctuation, or FGO proper noun. Keep OCR transcription separate from Japanese morphology, glossary lookup, and Spanish translation.
- The official PP-OCRv6 model reports aggregate and category metrics, not a guarantee for FGO screenshots. Only the shared real-screenshot test and a broader labeled corpus can establish application-specific accuracy.
- For vertical Japanese, Tesseract provides a separate jpn_vert model. The Paddle adapter does not include a dedicated vertical orientation classifier and therefore rejects explicit vertical mode.

### Required next validation sequence

1. Run a fresh full Android CI on the current PR head after all commits have landed.
2. Fix compile, unit-test, instrumentation, checksum, or packaging failures without weakening accuracy thresholds.
3. Inspect both engines' logs on the exact same screenshot: per-label exact match, region count, raw text, latency, and model load time.
4. Add multiple FGO screenshots from dialogue, menu, battle, and event screens; calculate character error rate (CER), exact label accuracy, and region recall/precision.
5. Run on the target ARM64 phone and record cold/warm latency, peak Java heap, native heap, and battery/thermal behavior.
6. Only after the above, decide whether PP-OCRv6 Small should become the default engine or whether Tesseract remains the fallback.



## CI root-cause update — 2026-12-14, PR #6 head `01a793e`

The latest completed Android CI run (`49362856882`, push; `49362868141`, pull request) built the core, Paddle module, demo APK and AARs successfully and passed both 16 KB native alignment checks. The instrumentation stage failed for code/test reasons, not a Gradle compilation failure.

### Confirmed failures from the uploaded instrumentation XML and logcat

| Module / test | Result | Evidence |
|---|---|---|
| Tesseract real FGO JP navigation fixture | 0/7 labels | Per-label log shows Japanese menu strings misrecognized or missed in both PSM modes. |
| Tesseract vertical Japanese smoke test | Failed | Expected `日本語` or `練習`; actual output was `日本謝の久習`. |
| Paddle synthetic Japanese smoke test | Failed before detector inference | Detector preprocessing threw while copying a float channel from OpenCV Mat. |
| Paddle real FGO JP fixture | Failed before detector inference | Same detector preprocessing exception. |
| Paddle recognition preprocessing test | Failed | Same incorrect OpenCV Mat.get return-count assertion in the recognition tensor path. |

### Root cause fixed in this revision

OpenCV Java `Mat.get(row, col, float[])` returns the number of **bytes** copied, not the number of float elements. The detector and recognizer compared that return value with the float-array element count. For a `CV_32F` single-channel plane, a complete copy returns `array.size * 4`, so the old check rejected a successful copy and prevented PaddleOCR from reaching ONNX inference.

- Corrected both checks to validate the byte count using `java.lang.Float.BYTES`.
- Expanded the exception message to include copied bytes, expected bytes, shape and Mat type.
- Added an Android instrumentation test for detector tensor dimensions, BGR channel order, normalization and finite values.
- The existing recognition-preprocessor instrumentation test already asserts channel order and narrow-crop padding, and now exercises the corrected byte-count check.

This diagnosis is backed by the OpenCV Java binding and native implementation: `Mat.get(float[])` passes the float element count to JNI, while `mat_copy_data<T>` computes and returns `count * sizeof(T)` bytes. See [OpenCV Mat.java](https://github.com/opencv/opencv/blob/master/modules/core/misc/java/src/java/core%2BMat.java) and [OpenCV Mat.cpp](https://github.com/opencv/opencv/blob/5.x/modules/java/generator/src/cpp/Mat.cpp).

### Still open after the tensor-copy fix

1. Re-run the full instrumentation suite. The fix has been committed, but must not be called validated until a fresh emulator run passes.
2. Tesseract's FGO screenshot accuracy remains a demonstrated failure; do not promote Tesseract as the Japanese game UI engine.
3. Tesseract vertical Japanese remains a separate demonstrated synthetic-fixture failure. Keep vertical recognition experimental until the fixture or model profile is corrected without weakening its expected text.
4. Paddle's real FGO accuracy is unknown until detector preprocessing completes and the shared screenshot test emits its per-label recognition log.
5. The emulator log briefly reports `adb: device offline` during boot, but later instrumentation executes. Treat this as a transient emulator startup warning, not the root cause of the reported assertion and preprocessing failures.
6. No physical ARM64 performance, native-heap, thermal or battery measurement has been made.

Do not lower the provisional 5-of-7 PaddleOCR FGO gate or convert failed OCR assertions into success merely to make CI green. Expand the ground-truth corpus before treating this threshold as a meaningful quality target.
