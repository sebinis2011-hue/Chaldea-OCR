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

package com.paddle.ocr.preprocess

import android.graphics.Bitmap
import com.paddle.ocr.util.BitmapUtils
import com.paddle.ocr.util.ImageUtils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc

data class DetPreprocessResult(
    val tensorData: FloatArray,
    val shape: LongArray,
    val originalH: Int,
    val originalW: Int,
)

object DetPreprocessor {
    private val mean = doubleArrayOf(0.485, 0.456, 0.406)
    private val std = doubleArrayOf(0.229, 0.224, 0.225)
    private const val SCALE = 1.0 / 255.0

    fun preprocess(
        bitmap: Bitmap,
        limitSideLen: Int,
        limitType: String,
        maxSideLimit: Int,
        imgMode: String,
    ): DetPreprocessResult {
        val source = BitmapUtils.bitmapToBGRMat(bitmap)
        return try {
            preprocess(source, limitSideLen, limitType, maxSideLimit, imgMode)
        } finally {
            source.release()
        }
    }

    fun preprocess(
        source: Mat,
        limitSideLen: Int,
        limitType: String,
        maxSideLimit: Int,
        imgMode: String,
    ): DetPreprocessResult {
        require(!source.empty()) { "Detection input image cannot be empty." }
        val originalHeight = source.rows()
        val originalWidth = source.cols()
        require(imgMode.equals("BGR", ignoreCase = true) ||
            imgMode.equals("RGB", ignoreCase = true)) {
            "Unsupported detector image mode: $imgMode"
        }
        var convertedInput: Mat? = null
        val input = if (imgMode.equals("RGB", ignoreCase = true)) {
            val converted = Mat()
            try {
                Imgproc.cvtColor(source, converted, Imgproc.COLOR_BGR2RGB)
                convertedInput = converted
                converted
            } catch (error: Throwable) {
                converted.release()
                throw error
            }
        } else {
            source
        }
        var resized: Mat? = null
        val floatMat = Mat()
        val channels = mutableListOf<Mat>()

        try {
            resized = ImageUtils.resizeToMultipleOf32(
                input,
                limitSideLen,
                limitType,
                maxSideLimit,
            )
            val height = resized.rows()
            val width = resized.cols()
            resized.convertTo(floatMat, CvType.CV_32F)
            Core.split(floatMat, channels)
            check(channels.size == 3) { "Expected a three-channel detector input." }

            val channelSize = height * width
            val tensorData = FloatArray(3 * channelSize)
            for (channelIndex in 0..2) {
                val channel = channels[channelIndex]
                Core.multiply(channel, Scalar(SCALE), channel)
                Core.subtract(channel, Scalar(mean[channelIndex]), channel)
                Core.divide(channel, Scalar(std[channelIndex]), channel)

                val buffer = FloatArray(channelSize)
                val copiedBytes = channel.get(0, 0, buffer)
                // OpenCV Java Mat.get(float[]) returns bytes copied, not float elements.
                val expectedBytes = buffer.size * java.lang.Float.BYTES
                check(copiedBytes == expectedBytes) {
                    "Could not read the complete detector tensor channel: " +
                        "copied=$copiedBytes bytes, expected=$expectedBytes, " +
                        "shape=${channel.rows()}x${channel.cols()}, type=${channel.type()}."
                }
                System.arraycopy(buffer, 0, tensorData, channelIndex * channelSize, channelSize)
            }

            return DetPreprocessResult(
                tensorData = tensorData,
                shape = longArrayOf(1, 3, height.toLong(), width.toLong()),
                originalH = originalHeight,
                originalW = originalWidth,
            )
        } finally {
            convertedInput?.release()
            resized?.release()
            floatMat.release()
            channels.forEach { it.release() }
        }
    }
}
