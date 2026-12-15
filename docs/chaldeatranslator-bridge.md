# ChaldeaTranslator bridge

This bridge connects the Chaldea-OCR result model to the local ChaldeaTranslator HTTP API.

## Data flow

Android Bitmap -> local OcrEngine.recognize(...) -> OcrResult (text + original-image pixel bounds) -> ChaldeaTranslatorClient.translate(...) -> POST /v1/translate/ocr -> translations paired with original region geometry.

The bridge does not implement OCR and does not send the Bitmap or screenshot. It sends only recognized region text, confidence when available, image dimensions, engine ID, and pixel bounds.

## Android usage

Start ChaldeaTranslator on the same Android device using its Termux launcher. Keep its API bound to loopback (127.0.0.1).

```kotlin
// Run from Dispatchers.IO or another worker thread, never the main thread.
val ocrResult = ocrEngine.recognize(OcrInput(bitmap))
val translator = ChaldeaTranslatorClient(
    ChaldeaTranslatorClient.Config(
        apiKey = apiKeyFromSecureLocalStorage,
        baseUrl = "http://127.0.0.1:8000",
        context = "Escena de Fate/Grand Order",
        character = "Ishtar",
    )
)
val translated = translator.translate(ocrResult)
translated.regions.forEach { region ->
    // region.translation is paired with region.bounds in original bitmap pixels.
}
```

`apiKeyFromSecureLocalStorage` is a placeholder. The consuming application must supply the key without hard-coding it in source, assets, or version control. Never log the key or include it in crash reports.

## Contract and limits

- Endpoint: POST /v1/translate/ocr.
- Authentication: X-API-Key.
- Maximum batch: 32 regions, matching the translator API.
- Response regions are matched by request-local IDs; source text and original bounds are checked before returning.
- Region order is preserved.
- Requests are synchronous; call from a worker thread.
- Default connection/read timeouts are 5 seconds / 120 seconds.
- The source screenshot is never uploaded.
- The consuming app needs Android internet permission. If its target SDK blocks local cleartext HTTP, allow cleartext only for loopback in its network security policy. Do not expose the translator server on the LAN or public internet.

## Current project limitation

Chaldea-OCR currently defines the OCR API/data models but does not yet include a recognition engine or Japanese language data. A real image-to-translation demonstration remains blocked until an OCR engine adapter is selected, licensed, integrated, and tested on-device.