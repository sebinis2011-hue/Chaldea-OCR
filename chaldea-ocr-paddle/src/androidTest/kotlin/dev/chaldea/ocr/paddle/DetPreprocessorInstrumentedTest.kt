package dev.chaldea.ocr.paddle

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.paddle.ocr.preprocess.DetPreprocessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.android.OpenCVLoader
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar

@RunWith(AndroidJUnit4::class)
class DetPreprocessorInstrumentedTest {
    @Test
    fun readsAllDetectorFloatChannelsAndPreservesBgrNormalization() {
        assertTrue("OpenCV native runtime failed to initialize", OpenCVLoader.initLocal())
        val source = Mat(20, 40, CvType.CV_8UC3, Scalar(255.0, 128.0, 0.0))
        try {
            val result = DetPreprocessor.preprocess(
                source = source,
                limitSideLen = 32,
                limitType = "min",
                maxSideLimit = 256,
                imgMode = "BGR",
            )

            assertEquals(1L, result.shape[0])
            assertEquals(3L, result.shape[1])
            assertEquals(32L, result.shape[2])
            assertEquals(64L, result.shape[3])

            val planeSize = 32 * 64
            val expectedBlue = (1.0f - 0.485f) / 0.229f
            val expectedGreen = (128.0f / 255.0f - 0.456f) / 0.224f
            val expectedRed = (0.0f - 0.406f) / 0.225f
            assertEquals(expectedBlue, result.tensorData[0], 0.0001f)
            assertEquals(expectedGreen, result.tensorData[planeSize], 0.0001f)
            assertEquals(expectedRed, result.tensorData[planeSize * 2], 0.0001f)
            assertTrue(result.tensorData.all(Float::isFinite))
        } finally {
            source.release()
        }
    }
}
