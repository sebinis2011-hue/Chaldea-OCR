package dev.chaldea.ocr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real FGO JP screenshot regression fixture.
 *
 * The full screenshot is retained as source data. OCR is run on an enlarged
 * crop of the bottom navigation because the labels occupy a small fraction
 * of a 1608x720 game screenshot.
 */
@RunWith(AndroidJUnit4::class)
class FgoJpScreenshotInstrumentedTest {
    @Test
    fun recognizesNavigationLabelsFromRealFgoJpScreenshot() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val tessdata = File(context.cacheDir, "fgo-jp-fixture/tessdata")
        check(tessdata.mkdirs() || tessdata.isDirectory)

        instrumentation.context.assets.open("tessdata/jpn.traineddata").use { input ->
            File(tessdata, "jpn.traineddata").outputStream().use(input::copyTo)
        }
        val source = instrumentation.context.assets.open("fixtures/fgo-jp-terminal.jpg").use {
            BitmapFactory.decodeStream(it)
        } ?: error("Could not decode FGO JP screenshot fixture")

        // The bottom navigation occupies the final ~140 px of the source image.
        val cropTop = (source.height - 140).coerceAtLeast(0)
        val crop = Bitmap.createBitmap(source, 0, cropTop, source.width, source.height - cropTop)
        val enlarged = Bitmap.createScaledBitmap(crop, crop.width * 3, crop.height * 3, true)
        val engine = TesseractOcrEngine(tessdata, defaultLanguageTag = "ja")

        try {
            val result = engine.recognize(
                OcrInput(enlarged),
                OcrOptions(
                    languageTags = listOf("ja"),
                    maxRegions = 256,
                    writingDirection = OcrWritingDirection.HORIZONTAL,
                ),
            )
            val recognized = result.regions.joinToString("") { it.text }
                .filterNot(Char::isWhitespace)
            val expected = listOf("ターミナル", "編成", "強化", "召喚", "ショップ", "フレンド", "マイルーム")
            val matched = expected.filter(recognized::contains)

            Log.i(
                "ChaldeaOCR-FGO",
                "source=${source.width}x${source.height}; crop=${crop.width}x${crop.height}; " +
                    "ocr=${enlarged.width}x${enlarged.height}; regions=${result.regions.size}; " +
                    "matched=${matched.size}/${expected.size}; recognized=$recognized; " +
                    "elapsedMs=${result.processingTimeMillis}",
            )

            assertTrue(
                "Tesseract found only ${matched.size}/${expected.size} expected FGO JP navigation labels. " +
                    "Recognized text: $recognized",
                matched.size >= 3,
            )
            assertTrue(result.regions.isNotEmpty())
            result.regions.forEach { region ->
                assertTrue(region.bounds.right <= enlarged.width)
                assertTrue(region.bounds.bottom <= enlarged.height)
            }
        } finally {
            engine.close()
            enlarged.recycle()
            crop.recycle()
            source.recycle()
            tessdata.parentFile?.deleteRecursively()
        }
    }
}
