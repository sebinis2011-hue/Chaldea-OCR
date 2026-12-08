package dev.chaldea.ocr

/**
 * Rectangle in pixels relative to the original input image.
 * Right and bottom are exclusive, matching Android's common rectangle convention.
 */
data class TextBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    init {
        require(left >= 0 && top >= 0) { "Bounds cannot start outside the image." }
        require(right >= left && bottom >= top) { "Bounds must not have negative dimensions." }
    }

    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/** One recognized text region. Confidence is null when the engine does not provide it. */
data class TextRegion(
    val text: String,
    val bounds: TextBounds,
    val confidence: Float? = null,
    val languageTag: String? = null,
) {
    init {
        require(confidence == null || confidence in 0f..1f) {
            "Confidence must be between 0.0 and 1.0."
        }
    }
}

/** Options shared by OCR engine adapters. Engine-specific options should stay in adapters. */
data class OcrOptions(
    val languageTags: List<String> = emptyList(),
    val maxRegions: Int = 256,
    val preferAccurateRecognition: Boolean = false,
) {
    init {
        require(maxRegions > 0) { "maxRegions must be greater than zero." }
        require(languageTags.none { it.isBlank() }) { "Language tags cannot be blank." }
    }
}

/** Structured OCR output. Every region uses the original input image coordinate space. */
data class OcrResult(
    val imageWidth: Int,
    val imageHeight: Int,
    val regions: List<TextRegion>,
    val engineId: String,
    val processingTimeMillis: Long? = null,
) {
    init {
        require(imageWidth > 0 && imageHeight > 0) { "Image dimensions must be positive." }
        require(engineId.isNotBlank()) { "engineId cannot be blank." }
        require(processingTimeMillis == null || processingTimeMillis >= 0) {
            "Processing time cannot be negative."
        }
        require(regions.all {
            it.bounds.right <= imageWidth && it.bounds.bottom <= imageHeight
        }) { "Every text region must fit inside the original image." }
    }
}
