package dev.chaldea.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ImageTransformTest {
    @Test
    fun identityLeavesBoundsUnchanged() {
        val bounds = TextBounds(10, 20, 50, 60)
        assertEquals(bounds, ImageTransform.IDENTITY.mapBounds(bounds))
    }

    @Test
    fun scaleAndInverseRestoreBounds() {
        val original = TextBounds(10, 20, 30, 40)
        val scale = ImageTransform.scale(2.0)
        val processed = scale.mapBounds(original)

        assertEquals(TextBounds(20, 40, 60, 80), processed)
        assertEquals(original, scale.inverse().mapBounds(processed))
    }

    @Test
    fun translationAndInverseRestoreBounds() {
        val original = TextBounds(20, 30, 40, 50)
        val cropTransform = ImageTransform.translation(-10.0, -15.0)
        val cropped = cropTransform.mapBounds(original)

        assertEquals(TextBounds(10, 15, 30, 35), cropped)
        assertEquals(original, cropTransform.inverse().mapBounds(cropped))
    }

    @Test
    fun rotationMapsAllFourCorners() {
        val original = TextBounds(0, 0, 10, 20)
        val rotation = ImageTransform.rotationDegrees(90.0, translateX = 20.0)
        val rotated = rotation.mapBounds(original)

        assertEquals(TextBounds(0, 0, 20, 10), rotated)
        assertEquals(original, rotation.inverse().mapBounds(rotated))
    }

    @Test
    fun singularAndNonFiniteTransformsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            ImageTransform(1.0, 2.0, 2.0, 4.0, 0.0, 0.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ImageTransform(Double.NaN, 0.0, 0.0, 1.0, 0.0, 0.0)
        }
    }
}
