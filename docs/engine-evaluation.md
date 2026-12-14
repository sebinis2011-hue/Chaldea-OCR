# OCR engine evaluation — Japanese and English game text

Status: Tesseract4Android 4.9.0 and PP-OCRv6 Small are integrated as experimental adapters on the feature branch. Neither is approved for production use. Tesseract is currently a diagnostic comparison for FGO JP UI; PP-OCRv6 Small is the leading candidate based on one real screenshot, but still requires broader corpus and physical-device validation.

## Initial language requirements

| Game target | Public language hint | Tesseract model | Writing direction |
|---|---|---|---|
| FGO JP | `ja` | `jpn`; test `jpn_vert` explicitly if vertical samples need it | Auto / horizontal / vertical |
| FGO NA | `en` | `eng` | Auto / horizontal |

The public API uses BCP-47 tags and `OcrWritingDirection`. It does not expose Tesseract model filenames. The adapter maps `ja` to `jpn` and `en` to `eng`.

## Experimental Android adapter

- Wrapper: Tesseract4Android `4.9.0`, pinned as `cz.adaptech.tesseract4android:tesseract4android:4.9.0`; upstream publishes this artifact through JitPack, so the repository is explicitly configured in `settings.gradle.kts`.
- Native OCR: Tesseract `5.5.1`.
- Variant: Standard single-threaded build, not OpenMP.
- Wrapper minimum Android version: API 21; Chaldea-OCR remains API 23.
- Wrapper license: Apache-2.0.
- Upstream sources: https://github.com/adaptech-cz/Tesseract4Android/tree/4.9.0

The adapter is serialized per engine instance, uses LSTM-only mode, returns word-level boxes, maps confidence to 0..1, and supports cooperative cancellation through Tesseract's stop operation. Recognition is blocking and must run off the Android main thread.

This integration is an engineering proof of concept, not an accuracy claim. Build and runtime compatibility must be verified by CI and device testing before approval.

## Language data

Official model source: https://github.com/tesseract-ocr/tessdata_fast

- `eng.traineddata`: English for FGO NA.
- `jpn.traineddata`: Japanese baseline for FGO JP.
- `jpn_vert.traineddata`: the separate vertical-writing model selected explicitly when the caller requests `OcrWritingDirection.VERTICAL`; horizontal Japanese continues to use `jpn`.

The official tessdata_fast repository is Apache-2.0. The adapter does not rely on implicit secondary-model loading: an explicit vertical request initializes `jpn_vert` directly. Keep both model files in the app-private tessdata directory when vertical Japanese is required.

Models are deliberately not bundled and are not downloaded by the adapter. The host app must place the selected files in an app-private directory named `tessdata`. The adapter checks for a non-empty model file and reports `MISSING_LANGUAGE_DATA` when absent.

### Reproducible CI smoke-test fixtures

The Android instrumentation workflow downloads the English, Japanese, and Japanese-vertical models needed for the recognition smoke tests from the immutable `tessdata_fast` commit `87416418657359cb625c412a48b6e1d6d41c29bd`. It verifies SHA-256 before the test APK is built. The downloaded files live only in the CI workspace and are excluded from Git; they are not packaged in the library AAR.

| Model | SHA-256 |
|---|---|
| `eng.traineddata` | `7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2` |
| `jpn.traineddata` | `1f5de9236d2e85f5fdf4b3c500f2d4926f8d9449f28f5394472d9e8d83b91b4d` |
| `jpn_vert.traineddata` | `bf1e2640954691797e2dc14f38533e601b59ee37958698ae0f0b81dc6f09c71b` |

The tests render controlled English and Japanese text into Android bitmaps, run the actual native engine, and assert recognized text plus valid word bounds. This is a runtime smoke test, not a representative FGO screenshot accuracy benchmark.

Example layout:

```text
<app-private-files>/
└── tessdata/
    ├── eng.traineddata
    └── jpn.traineddata
```

Select one language profile per call. The experimental adapter intentionally rejects multiple simultaneous language tags; automatic JP/NA language detection is not implemented yet.

Example host-app setup (run recognition on a worker thread):

```kotlin
val jpEngine = TesseractOcrEngine(File(context.filesDir, "tessdata"), defaultLanguageTag = "ja")
val naEngine = TesseractOcrEngine(File(context.filesDir, "tessdata"), defaultLanguageTag = "en")

val jpResult = jpEngine.recognize(input, OcrOptions(languageTags = listOf("ja")))
val naResult = naEngine.recognize(input, OcrOptions(languageTags = listOf("en")))
```

Do not keep both engine instances initialized simultaneously on memory-constrained devices; close the inactive engine. A single instance can switch profiles on demand, at the cost of reinitializing the model.


## Dependency and license review

Tesseract4Android's wrapper and Tesseract OCR are Apache-2.0. Its release also includes Leptonica 1.85.0, libjpeg v9f, and libpng 1.6.48. Leptonica is BSD-2-Clause; libjpeg and libpng carry their own notices. The final redistribution review must inspect the exact source notices and native AAR contents before any bundled release.

No language model is copied into this repository. Model license and hash must be recorded separately when the project chooses a pinned tessdata_fast commit.

## Benchmark corpus

Create separate, versioned fixtures for each target:

### Japanese (FGO JP)
- Horizontal dialogue box.
- Vertical text if present in the supported game UI.
- Small kana, dakuten/handakuten, punctuation, ellipses, and mixed Latin/Japanese strings.
- Name labels separately from dialogue.
- Text over artwork and low-contrast backgrounds.

### English (FGO NA)
- Dialogue with uppercase/lowercase, punctuation, apostrophes, and ellipses.
- Character-name labels.
- UI labels and small text.
- Text over artwork and low-contrast backgrounds.

For every fixture, store expected text and ground-truth bounding boxes. Normalize Unicode consistently for scoring, but preserve raw OCR output for debugging.

## Acceptance measurements

Compare candidate engines and model variants on the same device and fixtures:

- Character error rate (CER), separately for Japanese and English.
- Region detection precision/recall and bounding-box overlap.
- Median and p95 latency per frame.
- Peak Java heap and native memory.
- CPU utilization, thermal behavior, and battery impact during repeated frames.
- AAR/APK size, installed model storage, and supported ABIs.
- Initialization time and language-switching cost.

Do not declare an engine "good" based on a few hand-picked screenshots. Publish corpus version, device, OS, engine/model hashes, settings, and known failures with every benchmark.

## Implemented screenshot-scoring protocol

The Android instrumentation tests for both Tesseract and PP-OCRv6 Small now read the same JSON annotation manifest staged by CI. The seven navigation targets are selected by their stable `nav_*` annotation IDs; expected text and bounding boxes are no longer duplicated in either engine test.

The test reports three independent signals:

- **Navigation exact-label hits:** each expected navigation string is searched in the normalized OCR output. The provisional CI gate remains at least 5 of 7. This preserves continuity with the earlier baseline, but it is a text-only hit metric and does not prove correct localization.
- **Region precision/recall:** predicted regions are associated one-to-one with human annotations. A region is a true positive only at IoU >= 0.50; precision is TP / all predicted regions and recall is TP / all annotated regions. A weakly overlapping prediction can be associated for CER bookkeeping at IoU >= 0.10, but it does not count as a detection true positive.
- **Annotated-region CER:** expected annotation text is compared with the associated OCR region text in approximate top-to-bottom, left-to-right order. Unicode is normalized with NFKC and whitespace is removed; edit distance is calculated over Unicode code points. Unmatched expected regions count as deletions and unmatched OCR regions count as insertions.

CER is currently an **annotated-region CER**, not a full-page transcription score: only text covered by the human annotation manifest participates. It is useful for tracking the current fixture, but a broader corpus must annotate dialogue, battle, event, and other screen types before general accuracy claims are appropriate. The IoU thresholds and reading-order heuristic are explicit benchmark conventions and may be refined only with versioned evaluation changes, not to make a failing engine appear better.

The workflow copies the screenshot and JSON manifest into both engines' instrumentation assets. Each test checks image dimensions against the manifest before inference, then logs engine, fixture ID, prediction count, exact navigation hits, TP/FP/FN, precision, recall, annotated-region CER, latency, and raw recognized text. Tesseract remains diagnostic and has no accuracy pass threshold; the Paddle test retains the provisional 5/7 text-hit gate.

## Decision gate

Tesseract4Android remains experimental until it:
1. Builds on the supported Android baseline.
2. Passes native library loading and recognition tests on physical ARM64 Android.
3. Recognizes both Japanese and English using the intended profiles.
4. Produces useful bounding boxes in original-image coordinates.
5. Meets measured memory and latency budgets on a modest physical device.
6. Passes full transitive license, ABI, and native-binary review.

If it fails the game-font or small-text accuracy gate, compare another engine rather than silently lowering the acceptance criteria.


## Latest negative results — 2026-12-14

The most recent completed Android emulator run on PR #6 produced two important Tesseract failures:

- The real FGO JP Terminal fixture recognized **0 of 7** target navigation labels. The raw outputs include substantial kana/kanji substitutions and omissions even after per-label cropping and 5× scaling. Tesseract remains a useful English/synthetic baseline, but it is not currently acceptable as the FGO JP UI engine.
- The vertical synthetic Japanese fixture expected `日本語の練習`, but the model returned `日本謝の久習`. Vertical Japanese remains experimental and this test must stay visible until its model/preprocessing or fixture is improved.

The earlier CI run revealed a Paddle preprocessing bug: OpenCV Java `Mat.get(float[])` reports bytes copied, while the adapter compared the result with the number of float elements. The check was corrected to use the byte count. The latest completed Android CI run for PR #6 head `10f1d463` then completed Paddle inference and reported 5/7 target navigation labels on the shared FGO JP screenshot. Tesseract reported 0/7 on that fixture. The Paddle gate is currently a provisional minimum of 5/7; this does not establish broad Japanese OCR accuracy.

These results are a single-fixture comparison, not a universal engine ranking. Keep Paddle experimental, retain Tesseract as a diagnostic baseline, and do not claim production readiness until a larger labeled corpus and physical-device measurements are available.
