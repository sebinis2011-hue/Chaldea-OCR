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
    fun boundsRejectZeroAreaAndInvertedCoordinates() {
        assertThrows(IllegalArgumentException::class.java) {
            TextBounds(10, 10, 10, 20)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TextBounds(10, 10, 20, 10)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TextBounds(20, 10, 10, 20)
        }
    }

    @Test
    fun boundsRejectNegativeOrigin() {
        assertThrows(IllegalArgumentException::class.java) {
            TextBounds(-1, 0, 1, 1)
        }
    }

    @Test
    fun confidenceMustBeFiniteAndWithinZeroAndOne() {
        assertThrows(IllegalArgumentException::class.java) {
            TextRegion("invalid", TextBounds(0, 0, 1, 1), confidence = 1.1f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TextRegion("invalid", TextBounds(0, 0, 1, 1), confidence = Float.NaN)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TextRegion("invalid", TextBounds(0, 0, 1, 1), confidence = Float.POSITIVE_INFINITY)
        }
    }

    @Test
    fun languageTagCannotBeBlank() {
        assertThrows(IllegalArgumentException::class.java) {
            TextRegion("text", TextBounds(0, 0, 1, 1), languageTag = " ")
        }
    }

    @Test
    fun languageHintsSupportJapaneseAndEnglishBcp47Tags() {
        val options = OcrOptions(languageTags = listOf(
            OcrLanguageTags.JAPANESE,
            "ja-JP",
            OcrLanguageTags.ENGLISH,
            "en-US",
        ))
        assertEquals(listOf("ja", "ja-JP", "en", "en-US"), options.languageTags)
    }

    @Test
    fun writingDirectionCanBeSelectedForJapaneseGameText() {
        assertEquals(
            OcrWritingDirection.AUTO,
            OcrOptions().writingDirection,
        )
        assertEquals(
            OcrWritingDirection.VERTICAL,
            OcrOptions(
                languageTags = listOf(OcrLanguageTags.JAPANESE),
                writingDirection = OcrWritingDirection.VERTICAL,
            ).writingDirection,
        )
        assertEquals(
            OcrWritingDirection.HORIZONTAL,
            OcrOptions(
                languageTags = listOf(OcrLanguageTags.ENGLISH),
                writingDirection = OcrWritingDirection.HORIZONTAL,
            ).writingDirection,
        )
    }

    @Test
    fun languageHintsRejectMalformedTags() {
        assertThrows(IllegalArgumentException::class.java) {
            OcrOptions(languageTags = listOf("not a language tag"))
        }
    }

    @Test
    fun optionsRejectInvalidRegionLimitAndBlankLanguage() {
        assertThrows(IllegalArgumentException::class.java) {
            OcrOptions(maxRegions = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            OcrOptions(languageTags = listOf("ja", " "))
        }
    }

    @Test
    fun optionsDefensivelyCopyAndProtectLanguageTags() {
        val source = mutableListOf("ja")
        val options = OcrOptions(languageTags = source)

        source.add("en")

        assertEquals(listOf("ja"), options.languageTags)
        assertThrows(UnsupportedOperationException::class.java) {
            (options.languageTags as MutableList<String>).add("fr")
        }
    }

    @Test
    fun resultDefensivelyCopiesAndProtectsRegions() {
        val source = mutableListOf(TextRegion("hello", TextBounds(0, 0, 5, 5)))
        val result = OcrResult(
            imageWidth = 10,
            imageHeight = 10,
            regions = source,
            engineId = "test",
        )

        source.clear()

        assertEquals(1, result.regions.size)
        assertThrows(UnsupportedOperationException::class.java) {
            (result.regions as MutableList<TextRegion>).clear()
        }
    }

    @Test
    fun resultRejectsRegionsOutsideOriginalImage() {
        assertThrows(IllegalArgumentException::class.java) {
            OcrResult(
                imageWidth = 100,
                imageHeight = 100,
                regions = listOf(TextRegion("outside", TextBounds(90, 90, 110, 110))),
                engineId = "test",
            )
        }
    }

    @Test
    fun resultAcceptsRegionTouchingBottomRightImageEdge() {
        val result = OcrResult(
            imageWidth = 100,
            imageHeight = 80,
            regions = listOf(TextRegion("edge", TextBounds(90, 70, 100, 80))),
            engineId = "test",
        )

        assertEquals(1, result.regions.size)
    }

    @Test
    fun resultRejectsInvalidMetadata() {
        assertThrows(IllegalArgumentException::class.java) {
            OcrResult(0, 100, emptyList(), "test")
        }
        assertThrows(IllegalArgumentException::class.java) {
            OcrResult(100, 100, emptyList(), " ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            OcrResult(100, 100, emptyList(), "test", processingTimeMillis = -1)
        }
    }
}
