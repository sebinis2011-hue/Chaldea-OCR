package dev.chaldea.ocr.paddle

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.chaldea.ocr.OcrInput
import dev.chaldea.ocr.OcrOptions
import dev.chaldea.ocr.OcrWritingDirection
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end smoke test: loads the real PP-OCRv6 ONNX files and runs
 * detection + recognition on a Japanese bitmap inside the Android runtime.
 */
@RunWith(AndroidJUnit4::class)
class PaddleOcrEngineInstrumentedTest {
    @Test
    fun runsJapaneseDetectionAndRecognitionWithOfficialPpOcrV6SmallModels() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val modelRoot = File(context.cacheDir, "paddle-ppocrv6-small-smoke")
        val bitmap = japaneseTextBitmap()

        copyAsset("models/det/inference.onnx", File(modelRoot, "det/inference.onnx"))
        copyAsset("models/rec/inference.onnx", File(modelRoot, "rec/inference.onnx"))
        copyAsset("models/rec/inference.yml", File(modelRoot, "rec/inference.yml"))

        val engine = PaddleOcrEngine(PaddleModelFiles(modelRoot))
        try {
            val result = engine.recognize(
                OcrInput(bitmap),
                OcrOptions(
                    languageTags = listOf("ja"),
                    maxRegions = 32,
                    writingDirection = OcrWritingDirection.HORIZONTAL,
                ),
            )

            assertTrue("Expected the PaddleOCR adapter identifier", result.engineId.startsWith("paddleocr-android-ppocrv6"))
            assertFalse("PaddleOCR ran but detected no text regions", result.regions.isEmpty())
            val recognized = result.regions.joinToString("") { it.text }.filterNot(Char::isWhitespace)
            assertTrue(
                "Expected Japanese text in the OCR output, got: $recognized",
                recognized.contains("こんにちは") || recognized.contains("世界"),
            )
            result.regions.forEach { region ->
                assertTrue(region.bounds.left >= 0)
                assertTrue(region.bounds.top >= 0)
                assertTrue(region.bounds.right <= bitmap.width)
                assertTrue(region.bounds.bottom <= bitmap.height)
                val confidence = region.confidence
                assertTrue(confidence == null || confidence in 0f..1f)
            }
        } finally {
            engine.close()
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

    private fun japaneseTextBitmap(): Bitmap {
        val bitmap = Bitmap.createBitmap(1200, 240, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 96f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        canvas.drawText("こんにちは世界", 40f, 155f, paint)
        return bitmap
    }
}
