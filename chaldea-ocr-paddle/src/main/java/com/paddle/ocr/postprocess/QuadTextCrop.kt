// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package com.paddle.ocr.postprocess

import com.paddle.ocr.model.OCRBox
import dev.chaldea.ocr.OcrWritingDirection
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.geometry.Geometry
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot
import kotlin.math.max

object QuadTextCrop {
    private const val VERTICAL_CROP_RATIO = 1.5

    fun crop(
        src: Mat,
        box: OCRBox,
        writingDirection: OcrWritingDirection = OcrWritingDirection.AUTO,
    ): Mat {
        require(!src.empty()) { "Cannot crop text from an empty image." }
        require(box.points.size == 4) { "Text box must contain four points." }

        val rectInput = MatOfPoint2f()
        val boundingBox = try {
            rectInput.fromList(box.points.map { Point(it.x.toDouble(), it.y.toDouble()) })
            Geometry.minAreaRect(rectInput)
        } finally {
            rectInput.release()
        }

        val boxPoints = Array(4) { Point() }
        boundingBox.points(boxPoints)
        val ordered = QuadGeometry.orderMinAreaRectPoints(boxPoints)

        val widthTop = hypot(ordered[0].x - ordered[1].x, ordered[0].y - ordered[1].y)
        val widthBottom = hypot(ordered[2].x - ordered[3].x, ordered[2].y - ordered[3].y)
        val heightLeft = hypot(ordered[0].x - ordered[3].x, ordered[0].y - ordered[3].y)
        val heightRight = hypot(ordered[1].x - ordered[2].x, ordered[1].y - ordered[2].y)
        val destinationWidth = max(widthTop, widthBottom).toInt().coerceAtLeast(1)
        val destinationHeight = max(heightLeft, heightRight).toInt().coerceAtLeast(1)

        val sourcePoints = MatOfPoint2f()
        var destinationPoints: MatOfPoint2f? = null
        val transform = try {
            val destinationPointsMat = MatOfPoint2f()
            destinationPoints = destinationPointsMat
            sourcePoints.fromList(ordered)
            destinationPointsMat.fromList(
                listOf(
                    Point(0.0, 0.0),
                    Point(destinationWidth.toDouble(), 0.0),
                    Point(destinationWidth.toDouble(), destinationHeight.toDouble()),
                    Point(0.0, destinationHeight.toDouble()),
                )
            )
            Geometry.getPerspectiveTransform(sourcePoints, destinationPointsMat)
        } finally {
            sourcePoints.release()
            destinationPoints?.release()
        }

        val destination = try {
            Mat(destinationHeight, destinationWidth, CvType.CV_8UC3)
        } catch (error: Throwable) {
            transform.release()
            throw error
        }
        try {
            Imgproc.warpPerspective(
                src,
                destination,
                transform,
                Size(destinationWidth.toDouble(), destinationHeight.toDouble()),
                Imgproc.INTER_CUBIC,
                Core.BORDER_REPLICATE,
            )
        } catch (error: Throwable) {
            destination.release()
            throw error
        } finally {
            transform.release()
        }

        val verticalRatio = destination.rows().toDouble() / destination.cols()
        val shouldRotate = destination.rows() > destination.cols() && when (writingDirection) {
            OcrWritingDirection.VERTICAL -> true
            OcrWritingDirection.HORIZONTAL -> false
            OcrWritingDirection.AUTO -> verticalRatio >= VERTICAL_CROP_RATIO
        }
        if (shouldRotate) {
            val rotated = Mat()
            try {
                Core.rotate(destination, rotated, Core.ROTATE_90_COUNTERCLOCKWISE)
                return rotated
            } catch (error: Throwable) {
                rotated.release()
                throw error
            } finally {
                destination.release()
            }
        }
        return destination
    }
}
