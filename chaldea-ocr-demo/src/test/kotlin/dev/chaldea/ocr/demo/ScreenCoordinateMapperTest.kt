package dev.chaldea.ocr.demo

import dev.chaldea.ocr.TextBounds
import dev.chaldea.ocr.TextRegion
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenCoordinateMapperTest {
    @Test fun mapsRoiCoordinatesIntoFullScreenCoordinates() {
        val mapped = ScreenCoordinateMapper.toScreen(
            listOf(TextRegion("こんにちは", TextBounds(10, 20, 110, 50), 0.9f, "ja")),
            roiLeft = 40,
            roiTop = 900,
            screenWidth = 480,
            screenHeight = 1080,
        )
        assertEquals(TextBounds(50, 920, 150, 950), mapped.single().bounds)
        assertEquals("こんにちは", mapped.single().text)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBoundsOutsideScreen() {
        ScreenCoordinateMapper.toScreen(
            listOf(TextRegion("x", TextBounds(0, 0, 50, 20))),
            roiLeft = 40,
            roiTop = 900,
            screenWidth = 80,
            screenHeight = 910,
        )
    }
}
