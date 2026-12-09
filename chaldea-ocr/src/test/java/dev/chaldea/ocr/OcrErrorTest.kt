package dev.chaldea.ocr

import org.junit.Assert.assertEquals
import org.junit.Test

class OcrErrorTest {
    @Test
    fun exceptionExposesStableErrorCode() {
        val cause = IllegalStateException("native failure")
        val error = OcrException(
            OcrErrorCode.ENGINE_INITIALIZATION_FAILED,
            "Could not initialize OCR engine.",
            cause,
        )

        assertEquals(OcrErrorCode.ENGINE_INITIALIZATION_FAILED, error.code)
        assertEquals(cause, error.cause)
    }
}
