package dev.chaldea.ocr.paddle

import android.os.CancellationSignal
import android.os.OperationCanceledException
import dev.chaldea.ocr.OcrEngine
import dev.chaldea.ocr.OcrErrorCode
import dev.chaldea.ocr.OcrException
import dev.chaldea.ocr.OcrInput
import dev.chaldea.ocr.OcrOptions
import dev.chaldea.ocr.OcrResult
import dev.chaldea.ocr.TextBounds
import dev.chaldea.ocr.TextRegion
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.engine.OCREngine
import org.opencv.android.OpenCVLoader

/**
 * Optional PP-OCRv6 Android adapter. Run recognize() off the main thread.
 * An in-flight ONNX Runtime call cannot be forcibly interrupted; cancellation
 * is checked between preprocessing, ONNX inference, postprocessing, and crop batches.
 */
class PaddleOcrEngine(
    modelFiles: PaddleModelFiles,
    private val numThreads: Int = 2,
) : OcrEngine {
    override val engineId: String = "paddleocr-android-ppocrv6-onnx-5cf9233"
    private val engine: OCREngine
    private var closed = false

    init {
        try {
            modelFiles.validate()
            // initLocal() loads the native library bundled in the official OpenCV Maven AAR.
            check(OpenCVLoader.initLocal()) { "OpenCV native runtime failed to initialize." }
            engine = OCREngine(
                modelFiles.directory,
                PaddleOCRConfig(),
                EngineConfig(numThreads = numThreads.coerceIn(1, 4)),
            )
        } catch (t: Exception) {
            throw OcrException(OcrErrorCode.ENGINE_INITIALIZATION_FAILED, "Could not initialize PaddleOCR. Verify model files and native dependencies.", t)
        }
    }

    @Synchronized
    override fun recognize(
        input: OcrInput,
        options: OcrOptions,
        cancellationSignal: CancellationSignal?,
    ): OcrResult {
        if (closed) throw OcrException(OcrErrorCode.ENGINE_CLOSED, "PaddleOCR engine is closed.")
        try {
            cancellationSignal?.throwIfCanceled()
            input.requireUsable()
            if (options.languageTags.size > 1) {
                throw OcrException(OcrErrorCode.INVALID_INPUT, "Use one language hint per recognition call.")
            }
            if (options.writingDirection == dev.chaldea.ocr.OcrWritingDirection.VERTICAL) {
                throw OcrException(
                    OcrErrorCode.INVALID_INPUT,
                    "PP-OCRv6 Small in this adapter has no Japanese vertical-text orientation model. " +
                        "Use the Tesseract adapter with the pinned jpn_vert model for vertical writing.",
                )
            }
            val started = System.nanoTime()
            val run = input.acquireCpuBitmap().use { lease ->
                cancellationSignal?.throwIfCanceled()
                engine.run(lease.bitmap, options.maxRegions, options.writingDirection) {
                    cancellationSignal?.throwIfCanceled()
                }
            }
            cancellationSignal?.throwIfCanceled()
            val regions = run.results.asSequence().mapNotNull { item ->
                val xs = item.box.points.map { it.x }
                val ys = item.box.points.map { it.y }
                val left = kotlin.math.floor(xs.minOrNull() ?: return@mapNotNull null).toInt().coerceIn(0, input.width)
                val top = kotlin.math.floor(ys.minOrNull() ?: return@mapNotNull null).toInt().coerceIn(0, input.height)
                val right = kotlin.math.ceil(xs.maxOrNull() ?: return@mapNotNull null).toInt().coerceIn(0, input.width)
                val bottom = kotlin.math.ceil(ys.maxOrNull() ?: return@mapNotNull null).toInt().coerceIn(0, input.height)
                if (right <= left || bottom <= top || item.text.isBlank()) null else TextRegion(
                    text = item.text,
                    bounds = TextBounds(left, top, right, bottom),
                    confidence = item.confidence.takeIf { it.isFinite() }?.coerceIn(0f, 1f),
                    // PP-OCRv6 Small uses one multilingual dictionary; a caller hint
                    // does not prove which language this particular region contains.
                    languageTag = null,
                )
            }.toList()
            return OcrResult(
                imageWidth = input.width,
                imageHeight = input.height,
                regions = regions,
                engineId = engineId,
                processingTimeMillis = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(0L),
            )
        } catch (e: OcrException) {
            throw e
        } catch (e: OperationCanceledException) {
            throw OcrException(OcrErrorCode.CANCELLED, "PaddleOCR recognition was cancelled.", e)
        } catch (t: Exception) {
            if (cancellationSignal?.isCanceled == true) {
                throw OcrException(OcrErrorCode.CANCELLED, "PaddleOCR recognition was cancelled.", t)
            }
            throw OcrException(OcrErrorCode.RECOGNITION_FAILED, "PaddleOCR recognition failed.", t)
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        try {
            engine.release()
        } catch (_: Exception) {
            // Best-effort native cleanup; fatal JVM errors must still propagate.
        }
    }
}
