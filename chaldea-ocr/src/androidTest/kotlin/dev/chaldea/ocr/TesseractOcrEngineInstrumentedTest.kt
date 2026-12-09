package dev.chaldea.ocr

import android.graphics.Bitmap
import android.os.CancellationSignal
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TesseractOcrEngineInstrumentedTest {
    @Test
    fun missingSelectedModelReturnsTypedFailureBeforeNativeInitialization() {
        val root = File(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "ocr-no-model")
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
        val root = File(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "ocr-closed")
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
}
