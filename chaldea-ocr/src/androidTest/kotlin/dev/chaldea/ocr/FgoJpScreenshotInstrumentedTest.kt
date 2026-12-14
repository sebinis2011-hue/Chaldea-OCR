package dev.chaldea.ocr

import android.graphics.BitmapFactory
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.text.Normalizer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Diagnostic Tesseract baseline on the same human-annotated FGO JP screenshot
 * used by PP-OCRv6 Small. It reports comparable text, CER, and box metrics
 * without imposing a pass threshold on an engine that currently performs poorly.
 */
@RunWith(AndroidJUnit4::class)
class FgoJpScreenshotInstrumentedTest {
    private data class Annotation(val id: String, val text: String, val bounds: TextBounds)

    @Test
    fun reportsTesseractAgainstSharedHumanAnnotations() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val root = File(instrumentation.targetContext.cacheDir, "fgo-jp-fixture")
        val tessdata = File(root, "tessdata")
        var bitmap: android.graphics.Bitmap? = null
        var engine: TesseractOcrEngine? = null

        try {
            check(tessdata.mkdirs() || tessdata.isDirectory)
            instrumentation.context.assets.open("tessdata/jpn.traineddata").use { input ->
                File(tessdata, "jpn.traineddata").outputStream().use(input::copyTo)
            }
            val manifest = instrumentation.context.assets.open("fixtures/fgo-jp-terminal.json").bufferedReader().use {
                JSONObject(it.readText())
            }
            assertEquals("human_visual_provisional_not_OCR_verified", manifest.getString("annotation_status"))
            val annotations = readAnnotations(manifest)
            assertEquals(7, annotations.count { it.id.startsWith("nav_") })

            val screenshot = instrumentation.context.assets.open("fixtures/fgo-jp-terminal.jpg").use {
                BitmapFactory.decodeStream(it)
            } ?: error("Could not decode FGO JP screenshot fixture")
            bitmap = screenshot
            assertEquals(screenshot.width, manifest.getInt("image_width"))
            assertEquals(screenshot.height, manifest.getInt("image_height"))

            val activeEngine = TesseractOcrEngine(tessdata, defaultLanguageTag = "ja")
            engine = activeEngine
            val result = activeEngine.recognize(
                OcrInput(screenshot),
                OcrOptions(
                    languageTags = listOf("ja"),
                    maxRegions = 256,
                    writingDirection = OcrWritingDirection.AUTO,
                ),
            )
            val score = evaluate(annotations, result.regions)
            Log.i(
                "ChaldeaOCR-FGO",
                "engine=Tesseract4Android-4.9.0; fixture=${manifest.optString("sample_id")}; " +
                    "source=${screenshot.width}x${screenshot.height}; predictions=${result.regions.size}; " +
                    "targetExact=${score.targetHits}/${score.targetCount}; " +
                    "regionTP=${score.tp}; regionFP=${score.fp}; regionFN=${score.fn}; " +
                    "regionPrecision=${"%.4f".format(java.util.Locale.ROOT, score.precision)}; " +
                    "regionRecall=${"%.4f".format(java.util.Locale.ROOT, score.recall)}; " +
                    "annotatedRegionCER=${"%.4f".format(java.util.Locale.ROOT, score.cer)}; " +
                    "elapsedMs=${result.processingTimeMillis}; " +
                    "raw=${result.regions.joinToString(" | ") { it.text }}",
            )
            // Diagnostic only: Tesseract is retained as a comparison baseline.
        } finally {
            engine?.close()
            bitmap?.recycle()
            root.deleteRecursively()
        }
    }

    private data class Score(
        val targetHits: Int,
        val targetCount: Int,
        val tp: Int,
        val fp: Int,
        val fn: Int,
        val cer: Double,
    ) {
        val precision: Double get() = if (tp + fp == 0) 0.0 else tp.toDouble() / (tp + fp)
        val recall: Double get() = if (tp + fn == 0) 0.0 else tp.toDouble() / (tp + fn)
    }

    private fun readAnnotations(manifest: JSONObject): List<Annotation> {
        val source = manifest.getJSONArray("annotations")
        return (0 until source.length()).map { index ->
            val item = source.getJSONObject(index)
            val box = item.getJSONArray("bbox")
            require(box.length() == 4)
            val x = box.getInt(0)
            val y = box.getInt(1)
            Annotation(
                item.getString("id"),
                item.getString("text"),
                TextBounds(x, y, x + box.getInt(2), y + box.getInt(3)),
            )
        }
    }

    private fun evaluate(annotations: List<Annotation>, predictions: List<TextRegion>): Score {
        val target = annotations.filter { it.id.startsWith("nav_") }
        val allText = normalize(predictions.joinToString("") { it.text })
        val hits = target.count { normalize(it.text) in allText }
        val remaining = predictions.indices.toMutableSet()
        val pairs = mutableMapOf<String, Int>()
        var tp = 0
        for (annotation in annotations.sortedWith(compareBy<Annotation> { it.bounds.top }.thenBy { it.bounds.left })) {
            val best = remaining.map { it to iou(annotation.bounds, predictions[it].bounds) }
                .maxByOrNull { it.second }
            if (best != null && best.second >= 0.10) {
                pairs[annotation.id] = best.first
                remaining.remove(best.first)
                if (best.second >= 0.50) tp++
            }
        }
        val ordered = annotations.sortedWith(compareBy<Annotation> { it.bounds.top }.thenBy { it.bounds.left })
        val expected = normalize(ordered.joinToString("") { it.text })
        val observed = buildString {
            ordered.forEach { pairs[it.id]?.let { index -> append(predictions[index].text) } }
            remaining.sortedBy { predictions[it].bounds.top * 10000 + predictions[it].bounds.left }
                .forEach { append(predictions[it].text) }
        }.let(::normalize)
        return Score(hits, target.size, tp, predictions.size - tp, annotations.size - tp, cer(expected, observed))
    }

    private fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKC).filterNot(Char::isWhitespace)

    private fun iou(a: TextBounds, b: TextBounds): Double {
        val width = (minOf(a.right, b.right) - maxOf(a.left, b.left)).coerceAtLeast(0)
        val height = (minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)).coerceAtLeast(0)
        val intersection = width.toLong() * height
        if (intersection == 0L) return 0.0
        val union = a.width.toLong() * a.height + b.width.toLong() * b.height - intersection
        return intersection.toDouble() / union.toDouble()
    }

    private fun cer(expected: String, actual: String): Double {
        val a = expected.codePoints().toArray()
        val b = actual.codePoints().toArray()
        if (a.isEmpty()) return if (b.isEmpty()) 0.0 else 1.0
        var previous = IntArray(b.size + 1) { it }
        for (i in a.indices) {
            val current = IntArray(b.size + 1)
            current[0] = i + 1
            for (j in b.indices) {
                val cost = if (a[i] == b[j]) 0 else 1
                current[j + 1] = minOf(previous[j + 1] + 1, current[j] + 1, previous[j] + cost)
            }
            previous = current
        }
        return previous[b.size].toDouble() / a.size
    }
}
