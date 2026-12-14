package dev.chaldea.ocr.paddle

import android.graphics.PointF
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.paddle.ocr.model.OCRBox
import com.paddle.ocr.preprocess.RecPreprocessor
import com.paddle.ocr.postprocess.QuadTextCrop
import dev.chaldea.ocr.OcrWritingDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.android.OpenCVLoader
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar

@RunWith(AndroidJUnit4::class)
class RecPreprocessorInstrumentedTest {
    @Test
    fun keepsOfficialBgrChannelOrderAndPadsNarrowCropsToSupportedWidth() {
        assertTrue("OpenCV native runtime failed to initialize", OpenCVLoader.initLocal())
        val crop = Mat(10, 10, CvType.CV_8UC3, Scalar(0.0, 0.0, 255.0))
        try {
            val result = RecPreprocessor.preprocessBatch(listOf(crop))
            assertEquals(1L, result.shape[0])
            assertEquals(3L, result.shape[1])
            assertEquals(48L, result.shape[2])
            assertEquals(160L, result.shape[3])

            val channelSize = 48 * 160
            // Input is BGR (0, 0, 255). After (pixel / 127.5) - 1:
            // B=-1, G=-1, R=+1. An accidental BGR->RGB swap fails this check.
            assertEquals(-1f, result.tensorData[0], 0.0001f)
            assertEquals(-1f, result.tensorData[channelSize], 0.0001f)
            assertEquals(1f, result.tensorData[channelSize * 2], 0.0001f)
        } finally {
            crop.release()
        }
    }

    @Test
    fun horizontalHintDoesNotRotateTallCropButVerticalHintDoes() {
        assertTrue("OpenCV native runtime failed to initialize", OpenCVLoader.initLocal())
        val image = Mat(220, 160, CvType.CV_8UC3, Scalar(0.0, 0.0, 0.0))
        val box = OCRBox(
            listOf(
                PointF(50f, 20f),
                PointF(100f, 20f),
                PointF(100f, 190f),
                PointF(50f, 190f),
            ),
        )
        var horizontal: Mat? = null
        var vertical: Mat? = null
        try {
            val horizontalCrop = QuadTextCrop.crop(image, box, OcrWritingDirection.HORIZONTAL)
            horizontal = horizontalCrop
            val verticalCrop = QuadTextCrop.crop(image, box, OcrWritingDirection.VERTICAL)
            vertical = verticalCrop
            assertTrue(horizontalCrop.rows() > horizontalCrop.cols())
            assertTrue(verticalCrop.cols() > verticalCrop.rows())
        } finally {
            horizontal?.release()
            vertical?.release()
            image.release()
        }
    }
}
