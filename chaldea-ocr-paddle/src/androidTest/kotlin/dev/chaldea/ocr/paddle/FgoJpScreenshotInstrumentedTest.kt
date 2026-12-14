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
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs PP-OCRv6 Small against the exact same real FGO JP screenshot used by
 * the Tesseract regression test. This is an accuracy gate, not a synthetic
 * smoke test: the provisional acceptance threshold is 5 of 7 navigation labels.
 */
@RunWith(AndroidJUnit4::class)
class FgoJpScreenshotInstrumentedTest {
    private data class Label(val id: String, val text: String)

    @Test
    fun recognizesNavigationLabelsFromRealFgoJpScreenshot() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val modelRoot = File(context.cacheDir, "paddle-ppocrv6-small-fgo")
        val bitmap = instrumentation.context.assets.open("fixtures/fgo-jp-terminal.jpg").use {
            BitmapFactory.decodeStream(it)
        } ?: error("Could not decode FGO JP screenshot fixture")

        var engine: PaddleOcrEngine? = null
        try {
            copyAsset("models/det/inference.onnx", File(modelRoot, "det/inference.onnx"))
            copyAsset("models/rec/inference.onnx", File(modelRoot, "rec/inference.onnx"))
            copyAsset("models/rec/inference.yml", File(modelRoot, "rec/inference.yml"))

            val labels = listOf(
                Label("terminal", "ターミナル"),
                Label("formation", "編成"),
                Label("strengthening", "強化"),
                Label("summon", "召喚"),
                Label("shop", "ショップ"),
                Label("friends", "フレンド＆フォロー"),
                Label("myroom", "マイルーム"),
            )
            val activeEngine = PaddleOcrEngine(PaddleModelFiles(modelRoot), numThreads = 2)
            engine = activeEngine
            val result = activeEngine.recognize(
                OcrInput(bitmap),
                OcrOptions(languageTags = listOf("ja"), maxRegions = 256),
            )
            val recognized = result.regions.joinToString("") { it.text }
                .filterNot(Char::isWhitespace)
            val matches = labels.filter { it.text in recognized }

            Log.i(
                "ChaldeaOCR-FGO",
                "engine=PaddleOCR-PP-OCRv6-small; scope=full-image; " +
                    "source=${bitmap.width}x${bitmap.height}; regions=${result.regions.size}; " +
                    "matched=${matches.size}/${labels.size}; " +
                    "ids=${matches.joinToString(",") { it.id }}; " +
                    "recognized=$recognized; elapsedMs=${result.processingTimeMillis}",
            )
            assertTrue(
                "PP-OCRv6 Small recognized only ${matches.size}/${labels.size} " +
                    "navigation labels from the real FGO JP screenshot. " +
                    "See ChaldeaOCR-FGO log for raw output and latency.",
                matches.size >= 5,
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
