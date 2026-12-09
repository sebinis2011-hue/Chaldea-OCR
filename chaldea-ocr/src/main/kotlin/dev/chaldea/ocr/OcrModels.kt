package dev.chaldea.ocr

import java.util.ArrayList
import java.util.Collections

/**
 * Rectangle in pixels relative to the original input image.
 * Right and bottom are exclusive, matching Android's common rectangle convention.
 *
 * OCR regions must have a non-zero area. Bounds are validated against the image
 * dimensions when they are placed in an [OcrResult].
 */
data class TextBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    init {
        require(left >= 0 && top >= 0) { "Bounds cannot start outside the image." }
        require(right > left && bottom > top) { "Bounds must have positive width and height." }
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
        require(confidence == null || confidence.isFinite() && confidence in 0f..1f) {
            "Confidence must be a finite value between 0.0 and 1.0."
        }
        require(languageTag == null || languageTag.isNotBlank()) {
            "languageTag cannot be blank."
        }
    }
}

/**
 * Options shared by OCR engine adapters.
 *
 * The language list is defensively copied and exposed as an unmodifiable snapshot,
 * so caller mutations cannot silently change an in-flight request.
 */
class OcrOptions(
    languageTags: List<String> = emptyList(),
    val maxRegions: Int = 256,
    val preferAccurateRecognition: Boolean = false,
) {
    val languageTags: List<String> =
        Collections.unmodifiableList(ArrayList(languageTags))

    init {
        require(maxRegions > 0) { "maxRegions must be greater than zero." }
        require(this.languageTags.none { it.isBlank() }) {
            "Language tags cannot be blank."
        }
    }
}

/**
 * Structured OCR output. Every region uses the original input image coordinate space.
 *
 * The region list is defensively copied and exposed as an unmodifiable snapshot.
 */
class OcrResult(
    val imageWidth: Int,
    val imageHeight: Int,
    regions: List<TextRegion>,
    val engineId: String,
    val processingTimeMillis: Long? = null,
) {
    val regions: List<TextRegion> =
        Collections.unmodifiableList(ArrayList(regions))

    init {
        require(imageWidth > 0 && imageHeight > 0) { "Image dimensions must be positive." }
        require(engineId.isNotBlank()) { "engineId cannot be blank." }
        require(processingTimeMillis == null || processingTimeMillis >= 0) {
            "Processing time cannot be negative."
        }
        require(this.regions.all {
            it.bounds.right <= imageWidth && it.bounds.bottom <= imageHeight
        }) { "Every text region must fit inside the original image." }
    }
}
