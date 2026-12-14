# Third-party notices and license inventory

This file tracks code, native libraries, models, and other third-party materials independently. A dependency's license does not automatically determine the license of its trained data.

## Experimental OCR stack

| Component | Version | License | Status / notes |
|---|---:|---|---|
| Tesseract4Android | 4.9.0 | Apache-2.0 | Experimental Gradle dependency; Android wrapper |
| Tesseract OCR | 5.5.1 | Apache-2.0 | Native OCR engine bundled by the wrapper |
| Leptonica | 1.85.0 | BSD-2-Clause | Native image processing dependency |
| libjpeg | 9f | IJG notice | Native image codec; verify exact bundled notice before binary distribution |
| libpng | 1.6.48 | libpng/zlib | Native image codec; verify exact bundled notice before binary distribution |
| tessdata_fast eng | Commit 87416418657359cb625c412a48b6e1d6d41c29bd | Apache-2.0 | CI-only smoke-test fixture; not bundled in the library |
| tessdata_fast jpn | Commit 87416418657359cb625c412a48b6e1d6d41c29bd | Apache-2.0 | CI-only smoke-test fixture; not bundled in the library |
| tessdata_fast jpn_vert | Not pinned | Apache-2.0 | Not currently used; vertical Japanese model evaluation remains future work |

### CI model integrity

The workflow downloads the English and Japanese smoke-test models from the same immutable tessdata_fast commit and verifies their SHA-256 before running Android instrumentation tests:

| File | SHA-256 |
|---|---|
| eng.traineddata | 7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2 |
| jpn.traineddata | 1f5de9236d2e85f5fdf4b3c500f2d4926f8d9449f28f5394472d9e8d83b91b4d |

These files are downloaded into the Android test assets directory at CI runtime and are ignored by Git. They are not shipped in the library artifact. A consuming application must provide the required traineddata files in its private tessdata directory.

Upstream references:
- https://github.com/adaptech-cz/Tesseract4Android/tree/4.9.0
- https://github.com/tesseract-ocr/tesseract
- https://github.com/tesseract-ocr/leptonica
- https://github.com/tesseract-ocr/tessdata_fast/tree/87416418657359cb625c412a48b6e1d6d41c29bd

## Redistribution gate

Before publishing a binary release, capture the exact transitive dependency graph, inspect the AAR's native ABI contents, include each required license/notice in the distribution, and pin the exact model repository commit plus SHA-256 for every model offered to users.

No traineddata files are bundled in this repository. The host app must obtain and store models separately. Do not infer a model license from the license of its runtime or training framework.
## Optional PaddleOCR Android engine

| Component | Version / revision | License | Status |
|---|---|---|---|
| PaddleOCR Android SDK source | Commit 5cf92330404ea5860077b488557bdce2268e980e | Apache-2.0 | Adapted source; upstream headers retained; full license at chaldea-ocr-paddle/UPSTREAM_LICENSE_APACHE_2.0 |
| ONNX Runtime Android | 1.21.1 | MIT | Runtime dependency of optional module |
| OpenCV Android (official Maven Central AAR) | 5.1.0 | Apache-2.0 | Runtime dependency of optional module; native ABI and ELF alignment checked in CI |
| kotlinx-coroutines-android | 1.9.0 | Apache-2.0 | Runtime dependency of optional module |
| PP-OCRv6-small det/rec weights and inference.yml | Pinned Hugging Face revisions in chaldea-ocr-paddle/README.md | Apache-2.0 as declared by the model repositories | Not bundled in the library; demo app downloads them on first launch and verifies SHA-256 |

The Paddle module and demo app are optional and minSdk 26. The core and Tesseract module remain minSdk 23. The demo app downloads the pinned PP-OCRv6-small files into its private storage on first launch, verifies their SHA-256 values, and then performs OCR locally. Before distributing an AAR/APK, inspect the resolved dependency graph and native libraries, preserve all applicable notices, and record the exact model package source, SHA-256 values and model license.