package dev.chaldea.ocr.paddle

import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCRConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PaddleOCRConfigTest {
    @Test
    fun acceptsDocumentedDefaults() {
        val config = PaddleOCRConfig()
        assertEquals("BGR", config.detImgMode)
        assertEquals(64, config.detLimitSideLen)
        assertEquals(0.2f, config.detThresh, 0.0001f)
        assertEquals(0.45f, config.detBoxThresh, 0.0001f)
        assertEquals(1.4f, config.detUnclipRatio, 0.0001f)
        assertEquals(3000, config.detMaxCandidates)
        assertEquals(1, config.recBatchSize)
        assertEquals(4, EngineConfig().numThreads)
    }

    @Test
    fun rejectsInvalidThresholdsAndDimensions() {
        assertThrows(IllegalArgumentException::class.java) {
            PaddleOCRConfig(detThresh = Float.NaN)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PaddleOCRConfig(detBoxThresh = 1.1f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PaddleOCRConfig(detLimitSideLen = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PaddleOCRConfig(detMaxCandidates = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PaddleOCRConfig(recBatchSize = 0)
        }
    }

    @Test
    fun rejectsUnsupportedPipelineModes() {
        assertThrows(IllegalArgumentException::class.java) {
            PaddleOCRConfig(detImgMode = "GRAY")
        }
        assertThrows(IllegalArgumentException::class.java) {
            PaddleOCRConfig(detLimitType = "unknown")
        }
        assertThrows(IllegalArgumentException::class.java) {
            PaddleOCRConfig(detScoreMode = "unknown")
        }
        assertThrows(IllegalArgumentException::class.java) {
            PaddleOCRConfig(detBoxType = "poly")
        }
    }

    @Test
    fun limitsThreadCountToBoundNativeMemoryPressure() {
        assertThrows(IllegalArgumentException::class.java) {
            EngineConfig(numThreads = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            EngineConfig(numThreads = 8)
        }
    }
}
