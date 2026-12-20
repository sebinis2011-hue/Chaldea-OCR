# Live FGO translation: capture, dialogue blocks, screen coordinates and overlay

## End-to-end flow

1. Android asks for the special overlay permission, then asks for MediaProjection consent.
2. `ScreenCaptureService` captures the screen with `ImageReader.acquireLatestImage()`.
3. A luminance grid checks the lower dialogue ROI. Unchanged frames do not allocate a Bitmap or invoke OCR.
4. The changed ROI is passed to PP-OCRv6 Small. The latest-wins queue retains at most one pending Bitmap.
5. `DialogueBlockAssembler` joins OCR fragments into visual lines and adjacent dialogue paragraphs. It preserves uncertain text rather than dropping it.
6. ROI-relative rectangles are offset by `roiLeft` and `roiTop`, producing `OcrResult` bounds in full-screen pixel coordinates.
7. New dialogue blocks are fingerprinted and debounced for 500 ms. Duplicate text is not sent again.
8. `ChaldeaTranslatorClient.translateDetailed` sends grouped text and full-screen bounds only to the local translator API, not screenshots.
9. The foreground service displays translated blocks in a draggable floating panel with pause and hide controls.

## Overlay feedback protection

The capture ROI begins at 58% of screen height. The overlay is initially placed at the top and its drag range is clamped so its bottom edge remains above the ROI. This prevents the translated text from being re-read as source Japanese by the current ROI OCR pipeline.

## Privacy and platform behavior

- MediaProjection remains user-consented and can be stopped by Android.
- The app requests `SYSTEM_ALERT_WINDOW` only to show the translation panel.
- Images remain in memory and are not uploaded. Only OCR text and its rectangles are sent to `127.0.0.1:8000`.
- HTTP remains restricted to loopback by the translator client.
- Protected `FLAG_SECURE` surfaces may not be capturable. This implementation does not bypass that protection.

## Current limits

- The dialogue grouping is geometry-based, not an ML semantic speaker/dialogue classifier. Some UI labels may be grouped with dialogue and require FGO corpus tuning.
- The ROI is a provisional lower-screen region. Portrait/landscape and FGO dialogue layouts need physical validation.
- OCR remains horizontal Japanese. Vertical text and CG lettering are not handled by this live path.
- The floating panel shows translated text in a compact panel; it does not yet paint per-line replacement text exactly over the original dialogue rectangle.
- Translation quality and latency depend on the local ChaldeaTranslator model and Termux API availability.

## Device acceptance

Run on the Vivo V2436 / Android 16: grant/revoke both permissions; start/stop 20 times; test portrait and landscape; test multi-line Japanese dialogue and speaker labels; confirm overlay stays outside the ROI; verify no repeat translation while static; change dialogue rapidly to verify latest-wins behavior; test local API unavailable/recovery; run 15/30 minute soak and record PSS/RSS, CPU, thermal status, battery and errors. No device pass is claimed until these steps are completed.