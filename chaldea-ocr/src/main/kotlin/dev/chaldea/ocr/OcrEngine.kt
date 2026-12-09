package dev.chaldea.ocr

/**
 * Adapter contract implemented by local OCR engines.
 *
 * Recognition is a blocking operation. Callers must execute it off the Android main
 * thread. Implementations must not upload the input image or recognized text.
 *
 * Implementations must:
 * - call [OcrInput.requireUsable] before reading bitmap pixels;
 * - return the original input dimensions in [OcrResult];
 * - map every detected box back to the original input-image coordinate space;
 * - return no more than [OcrOptions.maxRegions] regions;
 * - keep native resources owned by the adapter and release them in [close].
 *
 * Unless an implementation explicitly documents thread safety, callers must not invoke
 * [recognize] concurrently on the same engine instance or call [close] during recognition.
 *
 * Cancellation is not part of this first API revision. Long-running adapters must document
 * this limitation; cancellable recognition is a required design task before continuous
 * frame processing is introduced.
 */
interface OcrEngine : AutoCloseable {
    val engineId: String

    fun recognize(
        input: OcrInput,
        options: OcrOptions = OcrOptions(),
    ): OcrResult

    override fun close() = Unit
}
