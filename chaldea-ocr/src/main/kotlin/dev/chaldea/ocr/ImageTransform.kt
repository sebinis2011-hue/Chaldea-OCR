package dev.chaldea.ocr

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.round

/**
 * A 2D affine transform mapping source-image coordinates into processed-image
 * coordinates:
 *
 * x' = a*x + c*y + tx
 * y' = b*x + d*y + ty
 *
 * Use [inverse] to map OCR bounds from a resized/cropped/rotated image back
 * into the original image coordinate space promised by [OcrResult]. For rotations,
 * include a translation that keeps the transformed image inside a positive canvas;
 * [TextBounds] intentionally rejects negative coordinates.
 */
data class ImageTransform(
    val a: Double,
    val b: Double,
    val c: Double,
    val d: Double,
    val tx: Double,
    val ty: Double,
) {
    init {
        require(listOf(a, b, c, d, tx, ty).all { it.isFinite() }) {
            "Transform coefficients must be finite."
        }
        val determinant = a * d - b * c
        require(determinant.isFinite() && determinant != 0.0) {
            "Transform must be invertible."
        }
    }

    fun mapPoint(x: Double, y: Double): Pair<Double, Double> =
        (a * x + c * y + tx) to (b * x + d * y + ty)

    /** Maps an axis-aligned rectangle and rounds outward to retain all covered pixels. */
    fun mapBounds(bounds: TextBounds): TextBounds {
        val points = listOf(
            mapPoint(bounds.left.toDouble(), bounds.top.toDouble()),
            mapPoint(bounds.right.toDouble(), bounds.top.toDouble()),
            mapPoint(bounds.left.toDouble(), bounds.bottom.toDouble()),
            mapPoint(bounds.right.toDouble(), bounds.bottom.toDouble()),
        )
        fun snap(value: Double): Double {
            val nearestInteger = round(value)
            return if (kotlin.math.abs(value - nearestInteger) < 1e-9) nearestInteger else value
        }
        val minX = floor(snap(points.minOf { it.first })).toInt()
        val minY = floor(snap(points.minOf { it.second })).toInt()
        val maxX = ceil(snap(points.maxOf { it.first })).toInt()
        val maxY = ceil(snap(points.maxOf { it.second })).toInt()
        return TextBounds(minX, minY, maxX, maxY)
    }

    fun inverse(): ImageTransform {
        val determinant = a * d - b * c
        val ia = d / determinant
        val ib = -b / determinant
        val ic = -c / determinant
        val id = a / determinant
        return ImageTransform(
            a = ia,
            b = ib,
            c = ic,
            d = id,
            tx = -(ia * tx + ic * ty),
            ty = -(ib * tx + id * ty),
        )
    }

    companion object {
        val IDENTITY = ImageTransform(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)

        fun scale(x: Double, y: Double = x): ImageTransform =
            ImageTransform(x, 0.0, 0.0, y, 0.0, 0.0).also {
                require(x > 0.0 && y > 0.0) { "Scale factors must be positive." }
            }

        /** Translate source coordinates, e.g. by (-cropLeft, -cropTop) after cropping. */
        fun translation(x: Double, y: Double): ImageTransform =
            ImageTransform(1.0, 0.0, 0.0, 1.0, x, y)

        /** Rotation around the origin; supply translation to move the result into the image canvas. */
        fun rotationDegrees(
            degrees: Double,
            translateX: Double = 0.0,
            translateY: Double = 0.0,
        ): ImageTransform {
            require(degrees.isFinite()) { "Rotation must be finite." }
            val radians = Math.toRadians(degrees)
            val cosine = cos(radians)
            val sine = sin(radians)
            return ImageTransform(cosine, sine, -sine, cosine, translateX, translateY)
        }
    }
}
