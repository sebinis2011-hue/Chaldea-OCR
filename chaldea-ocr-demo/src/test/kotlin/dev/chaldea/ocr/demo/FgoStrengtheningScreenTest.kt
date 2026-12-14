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
    fun classifiesStrengtheningScreenLabelsAsUi() {
        val labels = listOf(
            TextRegion("強化", TextBounds(1330, 0, 1430, 55)),
            TextRegion("サーヴァント強化", TextBounds(1050, 105, 1360, 165)),
            TextRegion("サーヴァントスキル強化", TextBounds(1040, 245, 1390, 310)),
            TextRegion("概念礼装強化＆進化", TextBounds(1040, 390, 1390, 455)),
            TextRegion("霊基再臨（サーヴァント進化）", TextBounds(1020, 535, 1390, 600)),
            TextRegion("閉じる", TextBounds(110, 8, 215, 52)),
            TextRegion("ヘルプ", TextBounds(140, 610, 220, 650)),
            TextRegion("MENU", TextBounds(1280, 610, 1440, 680)),
            TextRegion("113", TextBounds(1370, 230, 1410, 270)),
            TextRegion("133", TextBounds(750, 565, 810, 615)),
        )
        val result = OcrResult(1608, 720, labels, "fgo-strengthening-ui-reference")

        val groups = GameTextLayout.group(result).associateBy { it.kind }

        assertEquals(labels, groups[GameTextKind.UI]?.regions)
        assertEquals(labels.size, groups.values.sumOf { it.regions.size })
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
