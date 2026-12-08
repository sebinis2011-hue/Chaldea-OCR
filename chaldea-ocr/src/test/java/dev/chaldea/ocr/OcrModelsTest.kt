package dev.chaldea.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OcrModelsTest {
    @Test
    fun boundsExposeExpectedDimensions() {
        val bounds = TextBounds(left = 10, top = 20, right = 110, bottom = 70)

        assertEquals(100, bounds.width)
        assertEquals(50, bounds.height)
    }

    @Test
    fun confidenceMustBeWithinZeroAndOne() {
        assertThrows(IllegalArgumentException::class.java) {
            TextRegion("invalid", TextBounds(0, 0, 1, 1), confidence = 1.1f)
        }
    }

    @Test
    fun resultRejectsRegionsOutsideOriginalImage() {
        assertThrows(IllegalArgumentException::class.java) {
            OcrResult(
                imageWidth = 100,
                imageHeight = 100,
                regions = listOf(
                    TextRegion("outside", TextBounds(90, 90, 110, 110)),
                ),
                engineId = "test",
            )
        }
    }
}
