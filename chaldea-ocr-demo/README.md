# Chaldea OCR device test app

This small Android app exercises the optional PaddleOCR adapter on a physical device.

## Use

1. Install the APK produced by the GitHub Actions artifact `chaldea-ocr-device-test`.
2. Open **Chaldea OCR Test** while connected to the internet. On first launch it downloads the pinned PP-OCRv6-small detector, Japanese-capable recognizer and dictionary into the app's private storage.
3. The app verifies all three SHA-256 hashes before enabling image selection.
4. Tap **Elegir captura de FGO**, select a screenshot, and wait for local OCR.
5. The result shows recognized text, region count, processing time and image-space bounding boxes.

The first model download requires internet and several model files. After that, image recognition runs locally. Images are opened through Android's document picker and are not uploaded by this app. Models remain in the app's private storage; uninstalling the app removes them.

## Scope

- Android API 26+.
- Japanese horizontal-text smoke testing with PP-OCRv6-small.
- Intended for physical-device diagnostics, not a production OCR UI.
- Does not measure end-to-end translation accuracy or validate vertical Japanese layout.
