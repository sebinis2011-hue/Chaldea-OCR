# PaddleOCR Android integration

Status: optional Android module and filesystem-backed model loading implemented; validation pending.

## Implemented

- Optional `:chaldea-ocr-paddle` module with minSdk 26; core `:chaldea-ocr` remains minSdk 23.
- Adapted PaddlePaddle/PaddleOCR Android SDK Kotlin sources from commit `5cf92330404ea5860077b488557bdce2268e980e`; source headers and Apache-2.0 license retained.
- Changed ONNX model and recognition dictionary loading from APK assets to app-private files.
- Added required-file validation and optional SHA-256 verification.
- Added `PaddleOcrEngine` implementing core `OcrEngine`, including confidence and quadrilateral-to-rectangle coordinate mapping.
- CI now builds/checks the optional module.
- No model weights are committed or automatically downloaded.

## Model package

Required files under the supplied model directory:
- `det/inference.onnx`
- `rec/inference.onnx`
- `rec/inference.yml`

Official PP-OCRv6 documentation describes one multilingual model for Japanese and English. This is not a substitute for verifying that the exact Android model package imported by the host app is the official multilingual variant. The app must record model provenance, hashes and license.

## Known limitations

- Cancellation is checked before and after the SDK pipeline; an in-flight ONNX Runtime call cannot be forcibly interrupted.
- Vertical Japanese reading order has not been verified.
- No FGO screenshot benchmark or physical ARM64 device test has been run.
- OpenCV initialization, native ABI loading and Gradle dependency resolution still require CI/device verification.

## Acceptance checklist

- [x] Optional module without changing core minSdk 23.
- [x] File-backed model loading and optional SHA-256 validation.
- [x] Core engine adapter and coordinate mapping.
- [x] CI build/check tasks configured.
- [ ] CI passes.
- [ ] Emulator smoke test.
- [ ] ARM64 Vivo V2436 test.
- [ ] Five-image FGO comparison against Tesseract.
- [ ] Model and transitive native dependency redistribution review.
