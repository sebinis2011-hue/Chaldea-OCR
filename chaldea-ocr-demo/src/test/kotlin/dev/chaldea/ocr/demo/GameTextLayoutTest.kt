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
    fun classifiesEnglishDialogueInTheLowerDialogueArea() {
        val dialogue = TextRegion(
            "Not a great sign when one of the real Charles's knights is laughing at you.",
            TextBounds(39, 330, 900, 410),
        )
        val result = OcrResult(1000, 600, listOf(dialogue), "test")

        assertEquals(GameTextKind.DIALOGUE, GameTextLayout.group(result).single().kind)
    }

    @Test
    fun classifiesEnglishFgoMenuLabelsAsUi() {
        val menu = TextRegion("Summon", TextBounds(800, 20, 950, 65))
        val result = OcrResult(1000, 600, listOf(menu), "test")

        assertEquals(GameTextKind.UI, GameTextLayout.group(result).single().kind)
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

    @Test
    fun doesNotClassifySingleLatinOrKanaCharactersAsNoise() {
        val latin = TextRegion("I", TextBounds(100, 580, 115, 620))
        val kana = TextRegion("あ", TextBounds(130, 580, 150, 620))
        val result = OcrResult(1000, 700, listOf(latin, kana), "test")

        val groups = GameTextLayout.group(result).associateBy { it.kind }

        assertEquals(listOf(latin, kana), groups[GameTextKind.OTHER]?.regions)
    }

    @Test
    fun doesNotClassifyACommonWordContainingTheKanjiForOriginAsALocation() {
        val text = TextRegion("原因はまだ分からない", TextBounds(200, 250, 600, 290))
        val result = OcrResult(1000, 700, listOf(text), "test")

        assertEquals(GameTextKind.OTHER, GameTextLayout.group(result).single().kind)
    }

    @Test
    fun recognizesUnknownSpeakerPlateAboveFgoDialogue() {
        val speaker = TextRegion("???", TextBounds(200, 482, 300, 520))
        val result = OcrResult(1536, 688, listOf(speaker), "test")

        assertEquals(GameTextKind.SPEAKER, GameTextLayout.group(result).single().kind)
    }

    @Test
    fun recognizesJapaneseDialogueInFgoEventPanel() {
        val dialogue = TextRegion("――人を羨んだコトはあるか？", TextBounds(250, 558, 770, 594))
        val result = OcrResult(1536, 688, listOf(dialogue), "test")

        assertEquals(GameTextKind.DIALOGUE, GameTextLayout.group(result).single().kind)
    }

    @Test
    fun keepsFgoDialogueControlsOutOfTheDialogueGroup() {
        val log = TextRegion("LOG", TextBounds(1300, 520, 1340, 550))
        val auto = TextRegion("AUTO", TextBounds(1300, 570, 1350, 600))
        val skip = TextRegion("SKIP", TextBounds(1230, 15, 1350, 55))
        val result = OcrResult(1536, 688, listOf(log, auto, skip), "test")

        val groups = GameTextLayout.group(result).associateBy { it.kind }

        assertEquals(listOf(log, auto, skip), groups[GameTextKind.UI]?.regions)
        assertEquals(null, groups[GameTextKind.DIALOGUE])
    }
}
