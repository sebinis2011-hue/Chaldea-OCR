package dev.chaldea.ocr.paddle

import com.paddle.ocr.postprocess.CTCDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CTCDecoderTest {
    @Test
    fun collapsesAdjacentRepeatsButKeepsRepeatsSeparatedByBlank() {
        val probabilities = floatArrayOf(
            0.01f, 0.90f, 0.05f, 0.04f,
            0.02f, 0.80f, 0.10f, 0.08f,
            0.95f, 0.02f, 0.02f, 0.01f,
            0.03f, 0.70f, 0.20f, 0.07f,
            0.02f, 0.05f, 0.08f, 0.85f,
        )

        val decoded = CTCDecoder.decode(
            output = probabilities,
            shape = longArrayOf(1, 5, 4),
            characterList = listOf("A", "B", " "),
        )

        assertEquals("AA ", decoded.single().first)
        assertEquals((0.90f + 0.70f + 0.85f) / 3f, decoded.single().second, 0.0001f)
    }

    @Test
    fun rejectsTensorLengthThatDoesNotMatchShape() {
        assertThrows(IllegalArgumentException::class.java) {
            CTCDecoder.decode(
                output = floatArrayOf(0.1f, 0.9f, 0.0f),
                shape = longArrayOf(1, 2, 3),
                characterList = listOf("A", "B"),
            )
        }
    }

    @Test
    fun rejectsDictionaryClassCountMismatch() {
        assertThrows(IllegalArgumentException::class.java) {
            CTCDecoder.decode(
                output = FloatArray(4),
                shape = longArrayOf(1, 2, 2),
                characterList = listOf("A", "B"),
            )
        }
    }

    @Test
    fun rejectsInvalidOutputDimensions() {
        assertThrows(IllegalArgumentException::class.java) {
            CTCDecoder.decode(
                output = FloatArray(4),
                shape = longArrayOf(1, 2),
                characterList = listOf("A"),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            CTCDecoder.decode(
                output = FloatArray(4),
                shape = longArrayOf(1, 0, 2),
                characterList = listOf("A"),
            )
        }
    }
}
