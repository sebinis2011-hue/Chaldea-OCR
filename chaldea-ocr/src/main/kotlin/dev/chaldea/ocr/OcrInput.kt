package dev.chaldea.ocr

import android.graphics.Bitmap

/**
 * An image supplied to an OCR engine.
 *
 * Chaldea OCR does not take ownership of the bitmap and does not recycle it.
 * The caller must not mutate or recycle the bitmap until [OcrEngine.recognize]
 * has returned. This avoids an implicit full-size bitmap copy and its memory cost.
 */
class OcrInput(
    val bitmap: Bitmap,
) {
    val width: Int
    val height: Int

    init {
        require(!bitmap.isRecycled) { "OCR input bitmap has already been recycled." }
        width = bitmap.width
        height = bitmap.height
        require(width > 0 && height > 0) { "OCR input dimensions must be positive." }
    }

    /**
     * Call immediately before reading pixels. This detects recycling and dimension
     * changes, but does not lock the bitmap or detect pixel mutations.
     *
     * The caller must keep the bitmap unchanged and alive for the full recognition call.
     */
    fun requireUsable() {
        check(!bitmap.isRecycled) { "OCR input bitmap was recycled before recognition completed." }
        check(bitmap.width == width && bitmap.height == height) {
            "OCR input bitmap dimensions changed after OcrInput was created."
        }
    }
}
