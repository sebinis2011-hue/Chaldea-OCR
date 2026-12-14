package dev.chaldea.ocr

import android.os.CancellationSignal
import com.googlecode.tesseract.android.ResultIterator
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.util.Locale

/**
 * Experimental Tesseract 5 adapter.
 *
 * The caller supplies an app-private directory named "tessdata" containing
 * the selected .traineddata file. No network access or model download occurs.
 *
 * One engine instance serializes recognition and language changes. Callers
 * must still run [recognize] off the Android main thread.
 */
class TesseractOcrEngine(
    private val tessdataDirectory: File,
    defaultLanguageTag: String = OcrLanguageTags.JAPANESE,
) : OcrEngine {
    override val engineId: String = "tesseract4android-4.9.0"

    private val defaultModel = modelFor(defaultLanguageTag)
    private var api: TessBaseAPI? = null
    private var loadedModel: String? = null
    private var closed = false

    @Synchronized
    override fun recognize(
        input: OcrInput,
        options: OcrOptions,
        cancellationSignal: CancellationSignal?,
    ): OcrResult {
        checkOpen()
        try {
            throwIfOcrCancelled(cancellationSignal)
            input.requireUsable()

            val model = selectedModel(options)
            val trainedData = File(tessdataDirectory, "$model.traineddata")
            if (!trainedData.isFile || trainedData.length() <= 0L) {
                throw OcrException(
                    OcrErrorCode.MISSING_LANGUAGE_DATA,
                    "Missing or empty Tesseract model: ${trainedData.name}",
                )
            }

            val engine = ensureInitialized(model)
            val startedAt = System.nanoTime()
            val regions = input.acquireCpuBitmap().use { lease ->
                throwIfOcrCancelled(cancellationSignal)
                val listener = CancellationSignal.OnCancelListener {
                    // Tesseract4Android documents stop() as interrupting getHOCRText(),
                    // not getUTF8Text(). Keep this callback independent of this monitor:
                    // recognize() is synchronized while native recognition is running.
                    try {
                        engine.stop()
                    } catch (_: Exception) {
                        // Best-effort interruption; fatal JVM errors are not swallowed.
                    }
                }
                cancellationSignal?.setOnCancelListener(listener)
                try {
                    // setOnCancelListener invokes the listener immediately if the
                    // signal was cancelled between the earlier checkpoint and here.
                    throwIfOcrCancelled(cancellationSignal)
                    engine.setPageSegMode(pageSegmentationMode(options))
                    engine.setImage(lease.bitmap)
                    throwIfOcrCancelled(cancellationSignal)

                    // getHOCRText() triggers recognition through Tesseract's
                    // interruptible ETEXT_DESC path. The result iterator then supplies
                    // the structured word text, bounds and confidence.
                    val hocr = engine.getHOCRText(0)
                    throwIfOcrCancelled(cancellationSignal)
                    if (hocr.isNullOrBlank()) {
                        emptyList()
                    } else {
                        collectWordRegions(
                            engine.getResultIterator(),
                            input.width,
                            input.height,
                            options.maxRegions,
                            cancellationSignal,
                        )
                    }
                } finally {
                    cancellationSignal?.setOnCancelListener(null)
                }
            }

            throwIfOcrCancelled(cancellationSignal)
            return OcrResult(
                imageWidth = input.width,
                imageHeight = input.height,
                regions = regions,
                engineId = engineId,
                processingTimeMillis = ((System.nanoTime() - startedAt) / 1_000_000L).coerceAtLeast(0L),
            )
        } catch (error: OcrException) {
            throw error
        } catch (error: IllegalStateException) {
            throw OcrException(OcrErrorCode.INVALID_INPUT, "Tesseract could not use the supplied image.", error)
        } catch (error: RuntimeException) {
            throwIfOcrCancelled(cancellationSignal)
            throw OcrException(OcrErrorCode.RECOGNITION_FAILED, "Tesseract recognition failed.", error)
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        val current = api
        api = null
        loadedModel = null
        current?.recycle()
    }

    private fun checkOpen() {
        if (closed) {
            throw OcrException(OcrErrorCode.ENGINE_CLOSED, "Tesseract engine is closed.")
        }
    }

    private fun selectedModel(options: OcrOptions): String {
        if (options.languageTags.size > 1) {
            throw OcrException(
                OcrErrorCode.INVALID_INPUT,
                "Select one language profile per recognition call (ja or en); mixed-language OCR is not enabled in this experiment.",
            )
        }
        val languageTag = options.languageTags.singleOrNull()
        val baseModel = languageTag?.let(::modelFor) ?: defaultModel
        if (options.writingDirection == OcrWritingDirection.VERTICAL) {
            if (baseModel != "jpn") {
                throw OcrException(
                    OcrErrorCode.INVALID_INPUT,
                    "Vertical Tesseract mode is currently supported only for Japanese (ja).",
                )
            }
            return "jpn_vert"
        }
        return baseModel
    }

    private fun ensureInitialized(model: String): TessBaseAPI {
        val existing = api
        if (existing != null && loadedModel == model) return existing

        val dataParent = tessdataDirectory.absoluteFile.parentFile
            ?: throw OcrException(OcrErrorCode.ENGINE_INITIALIZATION_FAILED, "Invalid tessdata directory.")
        if (!tessdataDirectory.isDirectory) {
            throw OcrException(
                OcrErrorCode.MISSING_LANGUAGE_DATA,
                "Tesseract data directory does not exist: ${tessdataDirectory.absolutePath}",
            )
        }

        val engine = existing ?: try {
            TessBaseAPI()
        } catch (error: RuntimeException) {
            throw OcrException(OcrErrorCode.ENGINE_INITIALIZATION_FAILED, "Could not create Tesseract native engine.", error)
        }

        val initialized = try {
            engine.init(dataParent.absolutePath.trimEnd(File.separatorChar) + File.separator, model, TessBaseAPI.OEM_LSTM_ONLY)
        } catch (error: Throwable) {
            discardEngine(engine)
            if (error is RuntimeException) {
                throw OcrException(
                    OcrErrorCode.ENGINE_INITIALIZATION_FAILED,
                    "Could not initialize Tesseract model '$model'.",
                    error,
                )
            }
            throw error
        }
        if (!initialized) {
            discardEngine(engine)
            throw OcrException(
                OcrErrorCode.ENGINE_INITIALIZATION_FAILED,
                "Tesseract rejected model '$model'. Check model version and tessdata directory.",
            )
        }

        api = engine
        loadedModel = model
        return engine
    }

    /**
     * A failed Init may leave native state unsuitable for another language switch.
     * Dispose of it and create a fresh TessBaseAPI on the next request.
     */
    private fun discardEngine(engine: TessBaseAPI) {
        if (api === engine) {
            api = null
            loadedModel = null
        }
        try {
            engine.recycle()
        } catch (_: Exception) {
            // Keep the original initialization failure; do not swallow fatal JVM errors.
        }
    }

    private fun collectWordRegions(
        iterator: ResultIterator?,
        imageWidth: Int,
        imageHeight: Int,
        maxRegions: Int,
        cancellationSignal: CancellationSignal?,
    ): List<TextRegion> {
        if (iterator == null) return emptyList()
        val output = ArrayList<TextRegion>()
        try {
            iterator.begin()
            do {
                throwIfOcrCancelled(cancellationSignal)
                val word = iterator.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD)?.trim().orEmpty()
                val rect = iterator.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_WORD)
                if (word.isNotEmpty() && rect != null) {
                    val left = rect.left.coerceIn(0, imageWidth)
                    val top = rect.top.coerceIn(0, imageHeight)
                    val right = rect.right.coerceIn(0, imageWidth)
                    val bottom = rect.bottom.coerceIn(0, imageHeight)
                    if (right > left && bottom > top) {
                        val confidence = iterator.confidence(TessBaseAPI.PageIteratorLevel.RIL_WORD)
                        output += TextRegion(
                            text = word,
                            bounds = TextBounds(left, top, right, bottom),
                            confidence = confidence.takeIf { it.isFinite() }?.div(100f)?.coerceIn(0f, 1f),
                            languageTag = if (loadedModel == "jpn" || loadedModel == "jpn_vert") "ja" else "en",
                        )
                    }
                }
            } while (output.size < maxRegions && iterator.next(TessBaseAPI.PageIteratorLevel.RIL_WORD))
        } finally {
            iterator.delete()
        }
        return output
    }

    private fun pageSegmentationMode(options: OcrOptions): Int =
        when (options.writingDirection) {
            OcrWritingDirection.VERTICAL -> TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK_VERT_TEXT
            OcrWritingDirection.HORIZONTAL -> TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK
            OcrWritingDirection.AUTO -> TessBaseAPI.PageSegMode.PSM_AUTO
        }

    private fun modelFor(languageTag: String): String {
        val language = Locale.forLanguageTag(languageTag).language.lowercase(Locale.ROOT)
        return when (language) {
            "ja" -> "jpn"
            "en" -> "eng"
            else -> throw OcrException(
                OcrErrorCode.INVALID_INPUT,
                "Unsupported Tesseract language '$languageTag'. Supported profiles are ja and en.",
            )
        }
    }
}
