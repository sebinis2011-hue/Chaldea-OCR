# Chaldea OCR device test app

This Android app exercises the optional PaddleOCR adapter and the local translation runtime on a physical device.

## Use

1. Install the APK produced by the GitHub Actions artifact `chaldea-ocr-device-test`.
2. Open **Chaldea OCR Test** while connected to the internet. On first launch it downloads the pinned PP-OCRv6-small detector, Japanese-capable recognizer and dictionary into the app's private storage.
3. The app verifies all three SHA-256 hashes before enabling image selection.
4. Tap **Elegir captura de FGO**, select a screenshot, and wait for local OCR.
5. Import your own GGUF model with **Importar modelo GGUF**. The model is copied to app-private storage and is not downloaded by the app.
6. Tap **Traducir texto reconocido** to run local Index-Translate-compatible inference through llama.cpp.
7. Tap **Revisar fidelidad OCR y traducción** to open the comparison workspace:
   - Original screenshot preview.
   - OCR output.
   - Editable Japanese reference transcription.
   - Generated Spanish translation.
   - Editable independent Spanish reference translation.
   - CER calculation and discrepancy classification.
8. Export a JSON review explicitly through Android's document picker if you want to keep or share the report.

## Fidelity review

CER uses Unicode NFC normalization and Levenshtein distance over Unicode code points. The Japanese OCR comparison is character-based. WER is intentionally unavailable until a Japanese tokenizer and version are selected. Translation semantics are reviewed manually against an independent reference; the app does not invent an automatic quality score.

The JSON export includes the image SHA-256, OCR and translation texts, reference texts, CER fields and reviewer notes. It does not attach the screenshot or transmit data over the network.

## Scope and limitations

- Android API 26+.
- PP-OCRv6-small is used for horizontal Japanese/English test screenshots.
- The original selected image is copied to app-private storage (maximum 32 MiB) for the review preview and SHA-256 identity. The OCR bitmap is downsampled to a maximum dimension of 4096 pixels.
- Review references are editable in the review screen. They are exported only when the user chooses a destination.
- No automated semantic translation score, Japanese WER, continuous overlay or background capture is included.
- This remains a device-test app, not a production translation UI.

The first OCR model download requires internet. OCR and translation inference run locally after the required model files are available.
