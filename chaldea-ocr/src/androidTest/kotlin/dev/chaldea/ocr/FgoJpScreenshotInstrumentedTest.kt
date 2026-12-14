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
 * Each Tesseract segmentation mode is scored independently. Results from
 * different modes must not be combined to make a weak mode appear to pass.
 */
@RunWith(AndroidJUnit4::class)
class FgoJpScreenshotInstrumentedTest {
    private data class Label(
        val id: String,
        val text: String,
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
    )

    @Test
    fun recognizesNavigationLabelsFromRealFgoJpScreenshot() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val root = File(instrumentation.targetContext.cacheDir, "fgo-jp-fixture")
        val tessdata = File(root, "tessdata")
        var source: Bitmap? = null
        var engine: TesseractOcrEngine? = null

        try {
            check(tessdata.mkdirs() || tessdata.isDirectory)
            instrumentation.context.assets.open("tessdata/jpn.traineddata").use { input ->
                File(tessdata, "jpn.traineddata").outputStream().use(input::copyTo)
            }
            val screenshot = instrumentation.context.assets.open("fixtures/fgo-jp-terminal.jpg").use {
                BitmapFactory.decodeStream(it)
            } ?: error("Could not decode FGO JP screenshot fixture")
            source = screenshot
            val activeEngine = TesseractOcrEngine(tessdata, defaultLanguageTag = "ja")
            engine = activeEngine

            val labels = listOf(
                Label("terminal", "ターミナル", 234, 625, 111, 36),
                Label("formation", "編成", 430, 625, 76, 36),
                Label("strengthening", "強化", 593, 625, 81, 36),
                Label("summon", "召喚", 758, 625, 82, 36),
                Label("shop", "ショップ", 918, 625, 105, 36),
                Label("friends", "フレンド＆フォロー", 1055, 625, 169, 37),
                Label("myroom", "マイルーム", 1241, 625, 126, 37),
            )
            val modes = listOf(OcrWritingDirection.HORIZONTAL, OcrWritingDirection.AUTO)
            val matchesByMode = modes.associateWith { mutableSetOf<String>() }

            val cropTop = (screenshot.height - 140).coerceAtLeast(0)
            val strip = Bitmap.createBitmap(
                screenshot,
                0,
                cropTop,
                screenshot.width,
                screenshot.height - cropTop,
            )
            try {
                val enlargedStrip = Bitmap.createScaledBitmap(
                    strip,
                    strip.width * 3,
                    strip.height * 3,
                    true,
                )
                try {
                    for (mode in modes) {
                        val result = activeEngine.recognize(
                            OcrInput(enlargedStrip),
                            OcrOptions(
                                languageTags = listOf("ja"),
                                maxRegions = 256,
                                writingDirection = mode,
                            ),
                        )
                        val text = result.regions.joinToString("") { it.text }
                            .filterNot(Char::isWhitespace)
                        Log.i(
                            "ChaldeaOCR-FGO",
                            "scope=full-strip; mode=$mode; regions=${result.regions.size}; " +
                                "recognized=$text; elapsedMs=${result.processingTimeMillis}",
                        )
                    }
                } finally {
                    enlargedStrip.recycle()
                }
            } finally {
                strip.recycle()
            }

            for (label in labels) {
                val padding = 10
                val left = (label.x - padding).coerceAtLeast(0)
                val top = (label.y - padding).coerceAtLeast(0)
                val right = (label.x + label.width + padding).coerceAtMost(screenshot.width)
                val bottom = (label.y + label.height + padding).coerceAtMost(screenshot.height)
                val crop = Bitmap.createBitmap(screenshot, left, top, right - left, bottom - top)
                try {
                    val enlarged = Bitmap.createScaledBitmap(
                        crop,
                        crop.width * 5,
                        crop.height * 5,
                        true,
                    )
                    try {
                        for (mode in modes) {
                            val result = activeEngine.recognize(
                                OcrInput(enlarged),
                                OcrOptions(
                                    languageTags = listOf("ja"),
                                    maxRegions = 32,
                                    writingDirection = mode,
                                ),
                            )
                            val recognized = result.regions.joinToString("") { it.text }
                                .filterNot(Char::isWhitespace)
                            val matched = label.text in recognized
                            if (matched) matchesByMode.getValue(mode).add(label.id)
                            Log.i(
                                "ChaldeaOCR-FGO",
                                "scope=label; id=${label.id}; expected=${label.text}; mode=$mode; " +
                                    "matched=$matched; regions=${result.regions.size}; " +
                                    "recognized=$recognized; crop=${crop.width}x${crop.height}; " +
                                    "ocr=${enlarged.width}x${enlarged.height}; " +
                                    "elapsedMs=${result.processingTimeMillis}",
                            )
                        }
                    } finally {
                        enlarged.recycle()
                    }
                } finally {
                    crop.recycle()
                }
            }

            val bestMode = matchesByMode.maxBy { it.value.size }
            Log.i(
                "ChaldeaOCR-FGO",
                "summary=individual-labels; bestMode=${bestMode.key}; " +
                    "matched=${bestMode.value.size}/${labels.size}; " +
                    "allModes=${matchesByMode.entries.joinToString("; ") { "${it.key}=${it.value.size}" }}",
            )
            assertTrue(
                "Tesseract's best segmentation mode recognized only ${bestMode.value.size}/" +
                    "${labels.size} individually cropped FGO JP navigation labels.",
                bestMode.value.size >= 3,
            )
        } finally {
            engine?.close()
            source?.recycle()
            root.deleteRecursively()
        }
    }
}
