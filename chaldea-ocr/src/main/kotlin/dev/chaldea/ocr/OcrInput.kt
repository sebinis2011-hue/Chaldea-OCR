package dev.chaldea.ocr

import android.graphics.Bitmap

/**
 * An image supplied to an OCR engine.
 *
 * The bitmap is treated as read-only by Chaldea OCR. The caller retains ownership
 * and is responsible for its lifecycle.
 */
data class OcrInput(
    val bitmap: Bitmap,
) {
    val width: Int get() = bitmap.width
    val height: Int get() = bitmap.height

    init {
        require(!bitmap.isRecycled) { "OCR input bitmap has already been recycled." }
        require(bitmap.width > 0 && bitmap.height > 0) { "OCR input dimensions must be positive." }
    }
}
