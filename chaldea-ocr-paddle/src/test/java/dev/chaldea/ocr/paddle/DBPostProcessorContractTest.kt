package dev.chaldea.ocr.paddle

import com.paddle.ocr.postprocess.DBPostProcessor
import org.junit.Assert.assertThrows
import org.junit.Test

class DBPostProcessorContractTest {
    @Test
    fun rejectsWrongRankBeforeAllocatingNativeMats() {
        assertThrows(IllegalArgumentException::class.java) {
            DBPostProcessor.process(
                pred = FloatArray(4),
                predShape = longArrayOf(1, 1, 2),
                thresh = 0.3f,
                boxThresh = 0.6f,
                unclipRatio = 1.5f,
                maxCandidates = 10,
                useDilation = false,
                scoreMode = "fast",
                boxType = "quad",
                originalH = 10,
                originalW = 10,
            )
        }
    }

    @Test
    fun rejectsUnsupportedBatchOrChannelShape() {
        assertThrows(IllegalArgumentException::class.java) {
            DBPostProcessor.process(
                pred = FloatArray(8),
                predShape = longArrayOf(2, 1, 2, 2),
                thresh = 0.3f,
                boxThresh = 0.6f,
                unclipRatio = 1.5f,
                maxCandidates = 10,
                useDilation = false,
                scoreMode = "fast",
                boxType = "quad",
                originalH = 10,
                originalW = 10,
            )
        }
    }

    @Test
    fun rejectsProbabilityMapLengthMismatch() {
        assertThrows(IllegalArgumentException::class.java) {
            DBPostProcessor.process(
                pred = FloatArray(3),
                predShape = longArrayOf(1, 1, 2, 2),
                thresh = 0.3f,
                boxThresh = 0.6f,
                unclipRatio = 1.5f,
                maxCandidates = 10,
                useDilation = false,
                scoreMode = "fast",
                boxType = "quad",
                originalH = 10,
                originalW = 10,
            )
        }
    }
}
