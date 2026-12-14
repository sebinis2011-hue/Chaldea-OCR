package dev.chaldea.ocr.paddle

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.chaldea.ocr.OcrInput
import dev.chaldea.ocr.OcrOptions
import dev.chaldea.ocr.OcrException
import dev.chaldea.ocr.OcrErrorCode
import dev.chaldea.ocr.OcrWritingDirection
import dev.chaldea.ocr.TextBounds
import dev.chaldea.ocr.TextRegion
import java.io.File
import java.text.Normalizer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Data-driven evaluation of PP-OCRv6 Small against a human-annotated FGO JP
 * screenshot. The seven navigation labels remain a provisional text-recognition
 * gate; region metrics and annotated-region CER are reported independently.
 */
@RunWith(AndroidJUnit4::class)
class FgoJpScreenshotInstrumentedTest {
    private data class Annotation(
        val id: String,
        val text: String,
        val category: String,
        val bounds: TextBounds,
    )

    private data class Evaluation(
        val exactTargetMatches: Int,
        val targetCount: Int,
        val regionTruePositives: Int,
        val regionFalsePositives: Int,
        val regionFalseNegatives: Int,
        val cer: Double,
        val matchedIds: List<String>,
    ) {
        val precision: Double
            get() = ratio(regionTruePositives, regionTruePositives + regionFalsePositives)
        val recall: Double
            get() = ratio(regionTruePositives, regionTruePositives + regionFalseNegatives)

        private fun ratio(numerator: Int, denominator: Int): Double =
            if (denominator == 0) 0.0 else numerator.toDouble() / denominator
    }

    @Test
    fun evaluatesRealFgoJpScreenshotAgainstHumanAnnotations() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val modelRoot = File(context.cacheDir, "paddle-ppocrv6-small-fgo")
        val bitmap = instrumentation.context.assets.open("fixtures/fgo-jp-terminal.jpg").use {
            BitmapFactory.decodeStream(it)
        } ?: error("Could not decode FGO JP screenshot fixture")

        var engine: PaddleOcrEngine? = null
        try {
            val manifest = instrumentation.context.assets.open("fixtures/fgo-jp-terminal.json").bufferedReader().use {
                JSONObject(it.readText())
            }
            assertEquals("Fixture annotations must remain human-reviewed", "human_visual_provisional_not_OCR_verified", manifest.getString("annotation_status"))
            val annotations = readAnnotations(manifest)
            assertEquals("Fixture must retain all seven navigation targets", 7, annotations.count { it.id.startsWith("nav_") })
            assertEquals("Fixture width does not match its annotation manifest", bitmap.width, manifest.getInt("image_width"))
            assertEquals("Fixture height does not match its annotation manifest", bitmap.height, manifest.getInt("image_height"))

            copyAsset("models/det/inference.onnx", File(modelRoot, "det/inference.onnx"))
            copyAsset("models/rec/inference.onnx", File(modelRoot, "rec/inference.onnx"))
            copyAsset("models/rec/inference.yml", File(modelRoot, "rec/inference.yml"))

            val activeEngine = PaddleOcrEngine(PaddleModelFiles(modelRoot), numThreads = 2)
            engine = activeEngine
            val result = activeEngine.recognize(
                OcrInput(bitmap),
                OcrOptions(languageTags = listOf("ja"), maxRegions = 256),
            )

            val evaluation = evaluate(annotations, result.regions)
            Log.i(
                "ChaldeaOCR-FGO",
                "engine=PaddleOCR-PP-OCRv6-small; fixture=${manifest.optString("sample_id")}; " +
                    "source=${bitmap.width}x${bitmap.height}; predictions=${result.regions.size}; " +
                    "targetExact=${evaluation.exactTargetMatches}/${evaluation.targetCount}; " +
                    "regionTP=${evaluation.regionTruePositives}; " +
                    "regionFP=${evaluation.regionFalsePositives}; " +
                    "regionFN=${evaluation.regionFalseNegatives}; " +
                    "regionPrecision=${"%.4f".format(java.util.Locale.ROOT, evaluation.precision)}; " +
                    "regionRecall=${"%.4f".format(java.util.Locale.ROOT, evaluation.recall)}; " +
                    "annotatedRegionCER=${"%.4f".format(java.util.Locale.ROOT, evaluation.cer)}; " +
                    "matchedIds=${evaluation.matchedIds.joinToString(",")}; " +
                    "elapsedMs=${result.processingTimeMillis}; " +
                    "raw=${result.regions.joinToString(" | ") { it.text }}",
            )

            // Keep the existing 5/7 provisional recognition gate. This metric is
            // text-only and deliberately separate from IoU-based region metrics.
            assertTrue(
                "PP-OCRv6 Small recognized only ${evaluation.exactTargetMatches}/${evaluation.targetCount} " +
                    "target navigation labels from the real FGO JP screenshot.",
                evaluation.exactTargetMatches >= 5,
            )

            val verticalError = assertThrows(OcrException::class.java) {
                activeEngine.recognize(
                    OcrInput(bitmap),
                    OcrOptions(
                        languageTags = listOf("ja"),
                        writingDirection = OcrWritingDirection.VERTICAL,
                    ),
                )
            }
            assertEquals(OcrErrorCode.INVALID_INPUT, verticalError.code)
        } finally {
            engine?.close()
            bitmap.recycle()
            modelRoot.deleteRecursively()
        }
    }

    @Test
    fun scoringUsesUnicodeCodePointsAndIntersectionOverUnion() {
        assertEquals(1.0 / 3.0, characterErrorRate("日本語", "日本誤"), 0.000001)
        assertEquals(0.0, characterErrorRate("日本語", "日本語"), 0.0)
        assertEquals(
            1.0,
            intersectionOverUnion(TextBounds(10, 10, 30, 30), TextBounds(10, 10, 30, 30)),
            0.0,
        )
        assertEquals(
            0.0,
            intersectionOverUnion(TextBounds(0, 0, 10, 10), TextBounds(20, 20, 30, 30)),
            0.0,
        )
    }

    private fun readAnnotations(manifest: JSONObject): List<Annotation> {
        val source = manifest.getJSONArray("annotations")
        return (0 until source.length()).map { index ->
            val item = source.getJSONObject(index)
            val bbox = item.getJSONArray("bbox")
            require(bbox.length() == 4) { "Annotation ${item.optString("id")} must use xywh bbox" }
            val x = bbox.getInt(0)
            val y = bbox.getInt(1)
            val width = bbox.getInt(2)
            val height = bbox.getInt(3)
            Annotation(
                id = item.getString("id"),
                text = item.getString("text"),
                category = item.optString("category", "unclassified"),
                bounds = TextBounds(x, y, x + width, y + height),
            )
        }
    }

    private fun evaluate(
        annotations: List<Annotation>,
        predictions: List<TextRegion>,
    ): Evaluation {
        val targetAnnotations = annotations.filter { it.id.startsWith("nav_") }
        val predictedText = normalize(predictions.joinToString("") { it.text })
        val targetTextHits = targetAnnotations.count { normalize(it.text) in predictedText }

        // Associate each human region with at most one OCR region. IoU >= 0.50
        // defines a detection TP; IoU >= 0.10 is only a loose text-to-region
        // association for CER so slightly shifted boxes still expose text quality.
        val available = predictions.indices.toMutableSet()
        val associated = mutableMapOf<String, Int>()
        var truePositives = 0

        for (annotation in annotations.sortedWith(compareBy<Annotation> { it.bounds.top }.thenBy { it.bounds.left })) {
            val best = available
                .map { index -> index to intersectionOverUnion(annotation.bounds, predictions[index].bounds) }
                .maxByOrNull { it.second }
            if (best != null && best.second >= 0.10) {
                associated[annotation.id] = best.first
                available.remove(best.first)
                if (best.second >= 0.50) truePositives++
            } else {
            }
        }

        val orderedAnnotations = annotations.sortedWith(
            compareBy<Annotation> { it.bounds.top }.thenBy { it.bounds.left },
        )
        val expectedForCer = normalize(orderedAnnotations.joinToString("") { it.text })
        val observedForCer = buildString {
            orderedAnnotations.forEach { annotation ->
                associated[annotation.id]?.let { append(predictions[it].text) }
            }
            // Unmatched OCR regions count as insertions, not silently discarded noise.
            available.sortedBy { predictions[it].bounds.top * 10000 + predictions[it].bounds.left }
                .forEach { append(predictions[it].text) }
        }.let(::normalize)
        val cer = characterErrorRate(expectedForCer, observedForCer)

        val matchedIds = targetAnnotations.filter { annotation ->
            associated[annotation.id]?.let { normalize(annotation.text) == normalize(predictions[it].text) } == true
        }.map { it.id }

        return Evaluation(
            exactTargetMatches = targetTextHits,
            targetCount = targetAnnotations.size,
            regionTruePositives = truePositives,
            regionFalsePositives = predictions.size - truePositives,
            regionFalseNegatives = annotations.size - truePositives,
            cer = cer,
            matchedIds = matchedIds,
        )
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC).filterNot(Char::isWhitespace)

    private fun intersectionOverUnion(a: TextBounds, b: TextBounds): Double {
        val left = maxOf(a.left, b.left)
        val top = maxOf(a.top, b.top)
        val right = minOf(a.right, b.right)
        val bottom = minOf(a.bottom, b.bottom)
        val intersection = (right - left).coerceAtLeast(0).toLong() *
            (bottom - top).coerceAtLeast(0).toLong()
        if (intersection == 0L) return 0.0
        val union = a.width.toLong() * a.height + b.width.toLong() * b.height - intersection
        return if (union <= 0L) 0.0 else intersection.toDouble() / union.toDouble()
    }

    /** CER over Unicode code points, so supplementary characters count once. */
    private fun characterErrorRate(expected: String, actual: String): Double {
        val reference = expected.codePoints().toArray()
        val hypothesis = actual.codePoints().toArray()
        if (reference.isEmpty()) return if (hypothesis.isEmpty()) 0.0 else 1.0
        var previous = IntArray(hypothesis.size + 1) { it }
        for (i in reference.indices) {
            val current = IntArray(hypothesis.size + 1)
            current[0] = i + 1
            for (j in hypothesis.indices) {
                val substitution = if (reference[i] == hypothesis[j]) 0 else 1
                current[j + 1] = minOf(
                    previous[j + 1] + 1,
                    current[j] + 1,
                    previous[j] + substitution,
                )
            }
            previous = current
        }
        return previous[hypothesis.size].toDouble() / reference.size.toDouble()
    }

    private fun copyAsset(assetPath: String, destination: File) {
        destination.parentFile?.mkdirs()
        InstrumentationRegistry.getInstrumentation().context.assets.open(assetPath).use { input ->
            destination.outputStream().use { output -> input.copyTo(output) }
        }
        check(destination.isFile && destination.length() > 0L) {
            "Missing or empty instrumentation model asset: $assetPath"
        }
    }
}
