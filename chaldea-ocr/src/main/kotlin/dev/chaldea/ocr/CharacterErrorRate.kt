package dev.chaldea.ocr

import java.text.Normalizer

/**
 * Deterministic character-level comparison between an OCR hypothesis and a
 * manually reviewed reference transcription.
 *
 * Both strings are normalized to Unicode NFC and compared as Unicode code
 * points, not UTF-16 code units. Whitespace and punctuation are preserved:
 * callers must prepare both strings with the same explicit policy.
 */
data class CharacterErrorRate(
    val editDistance: Int,
    val referenceCharacterCount: Int,
    val hypothesisCharacterCount: Int,
) {
    /** Null when the reference is empty, because CER would have a zero denominator. */
    val rate: Double?
        get() = if (referenceCharacterCount == 0) null
        else editDistance.toDouble() / referenceCharacterCount

    /** CER expressed as a percentage, or null when no reference characters exist. */
    val percentage: Double?
        get() = rate?.times(100.0)
}

/**
 * Computes character error rate (CER) using Levenshtein distance.
 *
 * The reference must be an independently reviewed transcription of the text
 * visible in the source image. An empty reference yields a null rate rather
 * than a fabricated zero or infinity.
 */
object CharacterErrorRateCalculator {
    fun calculate(reference: String, hypothesis: String): CharacterErrorRate {
        val referencePoints = normalizedCodePoints(reference)
        val hypothesisPoints = normalizedCodePoints(hypothesis)
        val distance = levenshteinDistance(referencePoints, hypothesisPoints)

        return CharacterErrorRate(
            editDistance = distance,
            referenceCharacterCount = referencePoints.size,
            hypothesisCharacterCount = hypothesisPoints.size,
        )
    }

    private fun normalizedCodePoints(value: String): IntArray =
        Normalizer.normalize(value, Normalizer.Form.NFC).codePoints().toArray()

    private fun levenshteinDistance(reference: IntArray, hypothesis: IntArray): Int {
        if (reference.isEmpty()) return hypothesis.size
        if (hypothesis.isEmpty()) return reference.size

        // Keep the working row as short as possible to reduce allocations.
        val (longer, shorter) =
            if (reference.size >= hypothesis.size) reference to hypothesis
            else hypothesis to reference

        var previous = IntArray(shorter.size + 1) { it }
        var current = IntArray(shorter.size + 1)

        for (row in 1..longer.size) {
            current[0] = row
            for (column in 1..shorter.size) {
                val substitutionCost =
                    if (longer[row - 1] == shorter[column - 1]) 0 else 1
                current[column] = minOf(
                    previous[column] + 1,
                    current[column - 1] + 1,
                    previous[column - 1] + substitutionCost,
                )
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[shorter.size]
    }
}
