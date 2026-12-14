package dev.chaldea.ocr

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
 * The screenshot is copied from testdata by android-ci.yml into test assets.
 * This validates actual screenshot OCR, not only synthetic text rendered by Canvas.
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
        val bitmap = instrumentation.context.assets.open("fixtures/fgo-jp-terminal.jpg").use {
            BitmapFactory.decodeStream(it)
        } ?: error("Could not decode FGO JP screenshot fixture")
        val engine = TesseractOcrEngine(tessdata, defaultLanguageTag = "ja")

        try {
            val result = engine.recognize(
                OcrInput(bitmap),
                OcrOptions(
                    languageTags = listOf("ja"),
                    maxRegions = 256,
                    writingDirection = OcrWritingDirection.AUTO,
                ),
            )
            val recognized = result.regions.joinToString("") { it.text }
                .filterNot(Char::isWhitespace)
            val expected = listOf("ターミナル", "編成", "強化", "召喚", "ショップ", "フレンド", "マイルーム")
            val matched = expected.filter(recognized::contains)

            Log.i(
                "ChaldeaOCR-FGO",
                "fixture=${bitmap.width}x${bitmap.height}; " +
                    "regions=${result.regions.size}; matched=${matched.size}/${expected.size}; " +
                    "recognized=$recognized; elapsedMs=${result.processingTimeMillis}",
            )

            assertTrue(
                "Tesseract found only ${matched.size}/${expected.size} expected FGO JP navigation labels. " +
                    "Recognized text: $recognized",
                matched.size >= 3,
            )
            assertTrue(result.regions.isNotEmpty())
            result.regions.forEach { region ->
                assertTrue(region.bounds.right <= bitmap.width)
                assertTrue(region.bounds.bottom <= bitmap.height)
            }
        } finally {
            engine.close()
            bitmap.recycle()
            tessdata.parentFile?.deleteRecursively()
        }
    }
}
