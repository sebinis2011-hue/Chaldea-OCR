package dev.chaldea.ocr

/**
 * Adapter contract implemented by local OCR engines.
 *
 * Recognition is a blocking operation. Callers must execute it off the Android main
 * thread. Implementations must not upload the input image or recognized text.
 */
interface OcrEngine : AutoCloseable {
    val engineId: String

    fun recognize(
        input: OcrInput,
        options: OcrOptions = OcrOptions(),
    ): OcrResult

    override fun close() = Unit
}
