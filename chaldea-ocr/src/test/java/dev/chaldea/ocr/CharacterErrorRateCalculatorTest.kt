package dev.chaldea.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CharacterErrorRateCalculatorTest {
    @Test
    fun identicalTextHasZeroErrorRate() {
        val result = CharacterErrorRateCalculator.calculate("こんにちは", "こんにちは")

        assertEquals(0, result.editDistance)
        assertEquals(5, result.referenceCharacterCount)
        assertEquals(0.0, result.rate!!, 0.0)
    }

    @Test
    fun countsInsertionDeletionAndSubstitution() {
        val insertion = CharacterErrorRateCalculator.calculate("猫", "黒猫")
        val deletion = CharacterErrorRateCalculator.calculate("黒猫", "猫")
        val substitution = CharacterErrorRateCalculator.calculate("猫です", "犬です")

        assertEquals(1, insertion.editDistance)
        assertEquals(1.0 / 1.0, insertion.rate!!, 0.0)
        assertEquals(1, deletion.editDistance)
        assertEquals(0.5, deletion.rate!!, 0.0)
        assertEquals(1, substitution.editDistance)
        assertEquals(1.0 / 3.0, substitution.rate!!, 0.000001)
    }

    @Test
    fun normalizesCanonicallyEquivalentUnicodeToNfc() {
        val composed = "が"
        val decomposed = "か\u3099"

        val result = CharacterErrorRateCalculator.calculate(composed, decomposed)

        assertEquals(0, result.editDistance)
        assertEquals(1, result.referenceCharacterCount)
        assertEquals(0.0, result.rate!!, 0.0)
    }

    @Test
    fun countsSupplementaryCharactersAsOneCodePoint() {
        val result = CharacterErrorRateCalculator.calculate("A😀B", "A😃B")

        assertEquals(1, result.editDistance)
        assertEquals(3, result.referenceCharacterCount)
        assertEquals(1.0 / 3.0, result.rate!!, 0.000001)
    }

    @Test
    fun emptyReferenceDoesNotProduceMisleadingScore() {
        val bothEmpty = CharacterErrorRateCalculator.calculate("", "")
        val hypothesisOnly = CharacterErrorRateCalculator.calculate("", "文字")

        assertEquals(0, bothEmpty.editDistance)
        assertNull(bothEmpty.rate)
        assertNull(bothEmpty.percentage)
        assertEquals(2, hypothesisOnly.editDistance)
        assertNull(hypothesisOnly.rate)
    }

    @Test
    fun preservesWhitespaceAndPunctuation() {
        val result = CharacterErrorRateCalculator.calculate("はい。", "はい")

        assertEquals(1, result.editDistance)
        assertEquals(3, result.referenceCharacterCount)
    }
}
