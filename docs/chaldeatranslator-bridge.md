# ChaldeaTranslator + Japanese OCR integration

This repository contains an optional bundled Japanese OCR adapter and a separate HTTP bridge to a local ChaldeaTranslator instance.

## End-to-end data flow

Android Bitmap -> MlKitJapaneseOcrEngine (bundled Japanese model, on-device) -> OcrResult (recognized lines + image-space pixel bounds) -> ChaldeaTranslatorClient -> POST http://127.0.0.1:8000/v1/translate/ocr -> translated lines paired with original bounds.

The screenshot and Bitmap are never sent to ChaldeaTranslator. Only OCR text, confidence when available, dimensions, engine ID, and bounding boxes are sent.

## Offline model and dependency

The optional :chaldea-ocr-mlkit module uses the bundled dependency com.google.mlkit:text-recognition-japanese:16.0.1. The model is packaged with the consuming app and does not need a first-run model download. Google documents an app-size increase of roughly 4 MB per script and architecture. See https://developers.google.com/ml-kit/vision/text-recognition/v2/android.

ML Kit is a Google-provided dependency with its own terms; this repository's GPL license does not relicense it. Review those terms before distributing an application.

## Usage

Run both operations on background dispatchers/threads. Keep the local translator service running on the same Android device.

```kotlin
val ocrEngine = MlKitJapaneseOcrEngine()
try {
    val ocrResult = withContext(Dispatchers.Default) {
        ocrEngine.recognize(OcrInput(bitmap), OcrOptions(languageTags = listOf("ja")))
    }
    val translator = ChaldeaTranslatorClient(
        ChaldeaTranslatorClient.Config(
            apiKey = keyFromAppSecureStorage,
            baseUrl = "http://127.0.0.1:8000",
            context = "Escena de Fate/Grand Order",
        )
    )
    val translated = withContext(Dispatchers.IO) {
        translator.translate(ocrResult)
    }
} finally {
    ocrEngine.close()
}
```

The consuming application supplies the API key at runtime. Do not hard-code it, commit it, or write it to logs.

## Current limits

- The Japanese adapter emits one region per recognized ML Kit line.
- ML Kit does not expose line confidence here; confidence remains null rather than fabricated.
- The bridge accepts up to 32 regions per batch.
- Recognition and translation are synchronous at their adapter boundaries and must run off the main thread.
- Real-world FGO accuracy, device performance, vertical text quality, furigana handling, and game-specific text grouping still need validation against a representative screenshot corpus.
- Continuous frame OCR is not implemented.
