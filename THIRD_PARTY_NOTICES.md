# Third-party notices and license inventory

This file tracks code, native libraries, models, and other third-party materials independently. A dependency's license does not automatically determine the license of its trained data.

## Experimental OCR stack

| Component | Version | License | Status / notes |
|---|---:|---|---|
| Tesseract4Android | 4.9.0 | Apache-2.0 | Experimental Gradle dependency; wrapper |
| Tesseract OCR | 5.5.1 | Apache-2.0 | Native OCR engine bundled by the wrapper |
| Leptonica | 1.85.0 | BSD-2-Clause | Native image processing dependency |
| libjpeg | 9f | IJG notice | Native image codec; verify exact bundled notice |
| libpng | 1.6.48 | libpng/zlib | Native image codec; verify exact bundled notice |
| tessdata_fast `eng` | Not pinned | Apache-2.0 | Not bundled; host app supplies model |
| tessdata_fast `jpn` | Not pinned | Apache-2.0 | Not bundled; host app supplies model |
| tessdata_fast `jpn_vert` | Not pinned | Apache-2.0 | Optional evaluation model; not bundled |

Upstream references:
- https://github.com/adaptech-cz/Tesseract4Android/tree/4.9.0
- https://github.com/tesseract-ocr/tesseract
- https://github.com/DanBloomberg/leptonica
- https://github.com/tesseract-ocr/tessdata_fast

## Redistribution gate

Before publishing a binary release, capture the exact transitive dependency graph, inspect the AAR's native ABI contents, include each required license/notice in the distribution, and pin the exact model repository commit plus SHA-256 for every model offered to users.

No traineddata files are bundled in this repository. The host app must obtain and store models separately. Do not infer a model license from the license of its runtime or training framework.
