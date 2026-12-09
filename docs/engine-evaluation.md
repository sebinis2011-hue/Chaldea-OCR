# OCR engine evaluation — Japanese and English game text

Status: evaluation plan; no engine dependency has been added to the library.

## Initial language requirements

| Game target | Public language hint | Candidate Tesseract model | Writing direction |
|---|---|---|---|
| FGO JP | `ja` | `jpn`; test `jpn_vert` explicitly for vertical text | Auto / horizontal / vertical |
| FGO NA | `en` | `eng` | Auto / horizontal |

The public API uses BCP-47 tags and `OcrWritingDirection`. It must not expose Tesseract model filenames. The adapter owns the mapping from public language tags and direction hints to engine-specific model names.

## Leading proof-of-concept candidate: Tesseract4Android

Repository: https://github.com/adaptech-cz/Tesseract4Android

The latest release inspected for this evaluation is 4.9.0. Its release notes state that it updates Tesseract to 5.5.1. The wrapper is Apache-2.0, supports Android API 21+, and offers Standard (single-threaded) and OpenMP variants. Its README says the Java/JNI API is not thread-safe for concurrent calls on one `TessBaseAPI` instance. It requires language data files in a readable `tessdata` directory, which for modern Android should be app-private storage.

**Initial experiment choice:** evaluate the Standard variant first. Do not select OpenMP until measurements on modest Android devices show that it improves latency without unacceptable CPU, memory, thermal, or battery costs.

This is a candidate, not an approved dependency. Before integration, pin the exact release, inspect its packaged ABIs and native binaries, verify all transitive licenses, and compile a minimal Android adapter against the current AGP/Gradle baseline.

## Candidate language data

Official repository: https://github.com/tesseract-ocr/tessdata_fast

- `eng.traineddata`: English for FGO NA.
- `jpn.traineddata`: Japanese baseline for FGO JP.
- `jpn_vert.traineddata`: explicit vertical-writing experiment for Japanese.

The official model repository documents that the Japanese model normally loads the vertical model as a secondary model, but this behavior must be tested with the actual Android wrapper and game screenshots. Do not assume that a general page segmentation mode solves dialogue-column ordering.

The tessdata_fast repository and Tesseract engine use Apache-2.0 licensing. The exact model files and dependency notices must still be recorded by commit/hash when selected.

## Loading and storage policy

The core library must not require a network connection. The future engine integration should support:

1. A user/app-provided model directory.
2. Optional first-party model downloads with explicit user consent, integrity hashes, and resumable storage.
3. Bundled models only when APK size and redistribution terms are acceptable.

Never download an unverified `.traineddata` file or silently fetch models in the background. Store models in app-private storage, validate expected file size and SHA-256, and expose missing-model failures as `OcrErrorCode.MISSING_LANGUAGE_DATA`.

For FGO JP and NA, prefer loading only the selected language profile rather than loading `jpn+eng` together by default. Tesseract documentation notes that loading multiple languages increases processing work; mixed-language mode should be tested only for screenshots that actually mix Japanese and English.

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

Do not declare an engine "good" based on a few hand-picked screenshots. Publish the corpus version, device, OS, engine/model hashes, settings, and known failures with every benchmark.

## Decision gate

Tesseract4Android becomes the first integrated engine only if it:

1. Builds and runs on the supported Android baseline.
2. Recognizes both Japanese and English using the intended language profiles.
3. Produces useful bounding boxes in original-image coordinates.
4. Meets the project’s measured memory and latency budget on at least one modest physical Android device.
5. Passes license, ABI, and dependency review.

If it fails the game-font or small-text accuracy gate, compare another engine rather than silently lowering the acceptance criteria.
