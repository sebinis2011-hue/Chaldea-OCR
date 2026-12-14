package dev.chaldea.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.CancellationSignal
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TesseractOcrEngineInstrumentedTest {
    @Test
    fun recognizesEnglishWithPinnedOfficialModelAndReturnsWordBounds() {
        val root = modelDirectory()
        val bitmap = textBitmap("HELLO WORLD")
        val engine = TesseractOcrEngine(root, defaultLanguageTag = "en")

        try {
            val result = engine.recognize(
                OcrInput(bitmap),
                OcrOptions(languageTags = listOf("en"), writingDirection = OcrWritingDirection.HORIZONTAL),
            )
            val recognized = result.regions.joinToString("") { it.text }.filterNot(Char::isWhitespace).uppercase()
            assertTrue("Expected HELLO WORLD, got: $recognized", recognized.contains("HELLO") && recognized.contains("WORLD"))
            assertFalse("Expected word-level boxes", result.regions.isEmpty())
            result.regions.forEach { region ->
                assertTrue(region.bounds.right <= bitmap.width)
                assertTrue(region.bounds.bottom <= bitmap.height)
                assertTrue(region.confidence == null || region.confidence in 0f..1f)
            }
        } finally {
            engine.close()
            bitmap.recycle()
            root.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun recognizesJapaneseWithPinnedOfficialModelAndReturnsWordBounds() {
        val root = modelDirectory()
        val bitmap = textBitmap("こんにちは世界")
        val engine = TesseractOcrEngine(root, defaultLanguageTag = "ja")

        try {
            val result = engine.recognize(
                OcrInput(bitmap),
                OcrOptions(languageTags = listOf("ja"), writingDirection = OcrWritingDirection.HORIZONTAL),
            )
            val recognized = result.regions.joinToString("") { it.text }.filterNot(Char::isWhitespace)
            assertTrue("Expected Japanese text, got: $recognized", recognized.contains("こんにちは") || recognized.contains("世界"))
            assertFalse("Expected at least one Japanese text region", result.regions.isEmpty())
            result.regions.forEach { region ->
                assertTrue(region.bounds.right <= bitmap.width)
                assertTrue(region.bounds.bottom <= bitmap.height)
            }
        } finally {
            engine.close()
            bitmap.recycle()
            root.parentFile?.deleteRecursively()
        }
    }


    @Test
    fun recognizesVerticalJapaneseWithPinnedVerticalModelAndSegmentationMode() {
        val root = modelDirectory()
        val bitmap = verticalTextBitmap("日本語の練習")
        val engine = TesseractOcrEngine(root, defaultLanguageTag = "ja")

        try {
            val result = engine.recognize(
                OcrInput(bitmap),
                OcrOptions(
                    languageTags = listOf("ja"),
                    writingDirection = OcrWritingDirection.VERTICAL,
                ),
            )
            val recognized = result.regions.joinToString("") { it.text }
                .filterNot(Char::isWhitespace)
            val expected = "日本語の練習"
            val errorRate = characterErrorRate(expected, recognized)
            assertTrue(
                "Vertical Japanese character error rate was ${"%.3f".format(errorRate)}; " +
                    "expected <= 0.34, got: $recognized",
                errorRate <= 0.34,
            )
            assertFalse("Expected at least one vertical Japanese text region", result.regions.isEmpty())
        } finally {
            engine.close()
            bitmap.recycle()
            root.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun oneEngineCanSwitchBetweenEnglishAndJapaneseModels() {
        val root = modelDirectory()
        val engine = TesseractOcrEngine(root, defaultLanguageTag = "en")
        val englishBitmap = textBitmap("HELLO WORLD")
        val japaneseBitmap = textBitmap("こんにちは世界")

        try {
            val english = engine.recognize(
                OcrInput(englishBitmap),
                OcrOptions(languageTags = listOf("en"), writingDirection = OcrWritingDirection.HORIZONTAL),
            )
            val japanese = engine.recognize(
                OcrInput(japaneseBitmap),
                OcrOptions(languageTags = listOf("ja"), writingDirection = OcrWritingDirection.HORIZONTAL),
            )
            val englishText = english.regions.joinToString("") { it.text }.filterNot(Char::isWhitespace).uppercase()
            val japaneseText = japanese.regions.joinToString("") { it.text }.filterNot(Char::isWhitespace)
            assertTrue("Expected English recognition after model switch, got: $englishText", englishText.contains("HELLO"))
            assertTrue("Expected Japanese recognition after model switch, got: $japaneseText", japaneseText.contains("こんにちは") || japaneseText.contains("世界"))
        } finally {
            engine.close()
            englishBitmap.recycle()
            japaneseBitmap.recycle()
            root.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun alreadyCancelledSignalReturnsTypedCancellationFailure() {
        val root = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "ocr-cancelled")
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val engine = TesseractOcrEngine(File(root, "tessdata"))
        val cancellationSignal = CancellationSignal().apply { cancel() }

        try {
            val error = assertThrows(OcrException::class.java) {
                engine.recognize(OcrInput(bitmap), cancellationSignal = cancellationSignal)
            }
            assertEquals(OcrErrorCode.CANCELLED, error.code)
        } finally {
            engine.close()
            bitmap.recycle()
            root.deleteRecursively()
        }
    }

    @Test
    fun missingSelectedModelReturnsTypedFailureBeforeNativeInitialization() {
        val root = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "ocr-no-model")
        val tessdata = File(root, "tessdata")
        tessdata.mkdirs()
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val engine = TesseractOcrEngine(tessdata, defaultLanguageTag = "ja")

        try {
            val error = assertThrows(OcrException::class.java) {
                engine.recognize(OcrInput(bitmap))
            }
            assertEquals(OcrErrorCode.MISSING_LANGUAGE_DATA, error.code)
        } finally {
            engine.close()
            bitmap.recycle()
            root.deleteRecursively()
        }
    }

    @Test
    fun closedEngineReturnsTypedFailure() {
        val root = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "ocr-closed")
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val engine = TesseractOcrEngine(File(root, "tessdata"))
        engine.close()

        try {
            val error = assertThrows(OcrException::class.java) {
                engine.recognize(OcrInput(bitmap), cancellationSignal = CancellationSignal())
            }
            assertEquals(OcrErrorCode.ENGINE_CLOSED, error.code)
        } finally {
            bitmap.recycle()
            root.deleteRecursively()
        }
    }

    @Test
    fun unsupportedDefaultLanguageIsRejected() {
        val error = assertThrows(OcrException::class.java) {
            TesseractOcrEngine(File("tessdata"), defaultLanguageTag = "es")
        }
        assertEquals(OcrErrorCode.INVALID_INPUT, error.code)
    }

    private fun modelDirectory(): File {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val root = File(instrumentation.targetContext.cacheDir, "ocr-real-model-test")
        val tessdata = File(root, "tessdata")
        tessdata.mkdirs()
        listOf("eng", "jpn", "jpn_vert").forEach { language ->
            val target = File(tessdata, "$language.traineddata")
            instrumentation.context.assets.open("tessdata/$language.traineddata").use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }
        return tessdata
    }


    private fun characterErrorRate(expected: String, actual: String): Double {
        if (expected.isEmpty()) return if (actual.isEmpty()) 0.0 else 1.0
        val previous = IntArray(actual.length + 1) { it }
        val current = IntArray(actual.length + 1)
        for (i in expected.indices) {
            current[0] = i + 1
            for (j in actual.indices) {
                val substitution = if (expected[i] == actual[j]) 0 else 1
                current[j + 1] = minOf(
                    current[j] + 1,
                    previous[j + 1] + 1,
                    previous[j] + substitution,
                )
            }
            for (j in previous.indices) previous[j] = current[j]
        }
        return previous[actual.length].toDouble() / expected.length
    }

    private fun verticalTextBitmap(text: String): Bitmap {
        val bitmap = Bitmap.createBitmap(420, 900, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 76f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        text.forEachIndexed { index, character ->
            canvas.drawText(character.toString(), 150f, 100f + index * 112f, paint)
        }
        return bitmap
    }

    private fun textBitmap(text: String): Bitmap {
        val bitmap = Bitmap.createBitmap(1200, 240, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 96f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        canvas.drawText(text, 40f, 155f, paint)
        return bitmap
    }
}
