package dev.chaldea.ocr.mlkit

import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import dev.chaldea.ocr.OcrEngine
import dev.chaldea.ocr.OcrInput
import dev.chaldea.ocr.OcrOptions
import dev.chaldea.ocr.OcrResult
import dev.chaldea.ocr.TextBounds
import dev.chaldea.ocr.TextRegion

/**
 * Optional bundled Japanese-script OCR adapter backed by ML Kit Text Recognition v2.
 *
 * The Japanese model is packaged with the consuming app, so recognition does not
 * require a model download at runtime. Recognition is synchronous at this adapter
 * boundary: callers must invoke it from a worker thread, never the Android main thread.
 *
 * ML Kit's Japanese recognizer does not expose per-line confidence scores; confidence
 * is therefore null rather than fabricated.
 */
class MlKitJapaneseOcrEngine : OcrEngine {
    override val engineId: String = "mlkit-japanese-v2"

    private val recognizer = TextRecognition.getClient(
        JapaneseTextRecognizerOptions.Builder().build()
    )

    override fun recognize(input: OcrInput, options: OcrOptions): OcrResult {
        input.requireUsable()
        require(options.languageTags.isEmpty() ||
            options.languageTags.any { it.equals("ja", ignoreCase = true) || it.startsWith("ja-", ignoreCase = true) }
        ) { "MlKitJapaneseOcrEngine only supports Japanese script." }

        val image = InputImage.fromBitmap(input.bitmap, 0)
        val recognized = try {
            Tasks.await(recognizer.process(image))
        } catch (e: Exception) {
            throw IllegalStateException("Japanese OCR recognition failed.", e.cause ?: e)
        }

        val regions = ArrayList<TextRegion>()
        for (block in recognized.textBlocks) {
            for (line in block.lines) {
                val text = line.text.trim()
                if (text.isEmpty()) continue
                val raw = line.boundingBox ?: continue
                val clipped = Rect(raw)
                if (!clipped.intersect(0, 0, input.width, input.height)) continue
                if (clipped.width() <= 0 || clipped.height() <= 0) continue

                regions += TextRegion(
                    text = text,
                    bounds = TextBounds(
                        left = clipped.left,
                        top = clipped.top,
                        right = clipped.right,
                        bottom = clipped.bottom,
                    ),
                    confidence = null,
                    languageTag = "ja",
                )
                if (regions.size >= options.maxRegions) break
            }
            if (regions.size >= options.maxRegions) break
        }

        input.requireUsable()
        return OcrResult(
            imageWidth = input.width,
            imageHeight = input.height,
            regions = regions,
            engineId = engineId,
        )
    }

    override fun close() {
        recognizer.close()
    }
}
