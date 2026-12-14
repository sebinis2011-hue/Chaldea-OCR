package dev.chaldea.ocr.demo

import dev.chaldea.ocr.OcrResult
import dev.chaldea.ocr.TextBounds
import dev.chaldea.ocr.TextRegion
import org.junit.Assert.assertEquals
import org.junit.Test

class GameTextLayoutTest {
    @Test
    fun classifiesFgoUiAndBabyloniaLocations() {
        val ui = TextRegion("MENU", TextBounds(1400, 630, 1500, 670))
        val place = TextRegion("ウルク市街", TextBounds(500, 300, 680, 340))
        val result = OcrResult(1608, 720, listOf(ui, place), "test")

        val groups = GameTextLayout.group(result).associateBy { it.kind }

        assertEquals(listOf(ui), groups[GameTextKind.UI]?.regions)
        assertEquals(listOf(place), groups[GameTextKind.LOCATION]?.regions)
    }

    @Test
    fun keepsUncertainTextInsteadOfDiscardingIt() {
        val uncertain = TextRegion("謎の文字列", TextBounds(300, 250, 500, 290))
        val result = OcrResult(1608, 720, listOf(uncertain), "test")

        val groups = GameTextLayout.group(result)

        assertEquals(GameTextKind.OTHER, groups.single().kind)
        assertEquals(uncertain, groups.single().regions.single())
    }

    @Test
    fun classifiesLongJapaneseTextInLowerDialogueArea() {
        val dialogue = TextRegion("ここから先へ進みましょう", TextBounds(200, 570, 900, 630))
        val result = OcrResult(1608, 720, listOf(dialogue), "test")

        assertEquals(GameTextKind.DIALOGUE, GameTextLayout.group(result).single().kind)
    }
}
