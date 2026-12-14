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

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc
import kotlin.math.ceil

data class RecPreprocessResult(
    val tensorData: FloatArray,
    val shape: LongArray,
)

object RecPreprocessor {
    private const val FIXED_HEIGHT = 48
    private const val MIN_TENSOR_WIDTH = 160
    private const val MAX_IMG_W = 3200

    /**
     * PP-OCRv6_small_rec's inference.yml declares BGR input and dynamic widths
     * beginning at 160. Keep the source BGR channel order and pad narrow crops
     * with normalized zero rather than stretching their glyphs.
     */
    fun preprocessBatch(crops: List<Mat>): RecPreprocessResult {
        require(crops.isNotEmpty()) { "Recognition batch cannot be empty." }

        val resizedMats = mutableListOf<Mat>()
        val floatMats = mutableListOf<Mat>()
        val paddedMats = mutableListOf<Mat>()

        try {
            for (crop in crops) {
                require(!crop.empty()) { "Recognition crop cannot be empty." }
                val aspectRatio = crop.cols().toDouble() / crop.rows().coerceAtLeast(1)
                val resizedWidth = ceil(FIXED_HEIGHT * aspectRatio)
                    .toInt()
                    .coerceIn(1, MAX_IMG_W)
                val resized = Mat()
                try {
                    // Keep BGR: the official PP-OCRv6 recognition YAML specifies img_mode: BGR.
                    Imgproc.resize(
                        crop,
                        resized,
                        Size(resizedWidth.toDouble(), FIXED_HEIGHT.toDouble()),
                        0.0,
                        0.0,
                        Imgproc.INTER_LINEAR,
                    )
                    resizedMats.add(resized)
                } catch (error: Throwable) {
                    resized.release()
                    throw error
                }
            }

            val resizedIterator = resizedMats.iterator()
            while (resizedIterator.hasNext()) {
                val resized = resizedIterator.next()
                resizedIterator.remove()
                val normalized = Mat(resized.rows(), resized.cols(), CvType.CV_32FC3)
                try {
                    resized.convertTo(normalized, CvType.CV_32F)
                    Core.divide(normalized, Scalar(127.5, 127.5, 127.5), normalized)
                    Core.subtract(normalized, Scalar(1.0, 1.0, 1.0), normalized)
                    floatMats.add(normalized)
                } catch (error: Throwable) {
                    normalized.release()
                    throw error
                } finally {
                    resized.release()
                }
            }

            val maxWidth = maxOf(MIN_TENSOR_WIDTH, floatMats.maxOf { it.cols() })
            val floatIterator = floatMats.iterator()
            while (floatIterator.hasNext()) {
                val normalized = floatIterator.next()
                floatIterator.remove()
                if (normalized.cols() == maxWidth) {
                    paddedMats.add(normalized)
                } else {
                    val padded = Mat(
                        FIXED_HEIGHT,
                        maxWidth,
                        CvType.CV_32FC3,
                        Scalar(0.0, 0.0, 0.0),
                    )
                    try {
                        val roi = padded.submat(0, FIXED_HEIGHT, 0, normalized.cols())
                        try {
                            normalized.copyTo(roi)
                        } finally {
                            roi.release()
                        }
                        paddedMats.add(padded)
                    } catch (error: Throwable) {
                        padded.release()
                        throw error
                    } finally {
                        normalized.release()
                    }
                }
            }

            val batchSize = paddedMats.size
            val channelSize = FIXED_HEIGHT * maxWidth
            val tensorData = FloatArray(batchSize * 3 * channelSize)
            val paddedIterator = paddedMats.iterator()
            var batchIndex = 0
            while (paddedIterator.hasNext()) {
                val padded = paddedIterator.next()
                paddedIterator.remove()
                val channels = mutableListOf<Mat>()
                try {
                    Core.split(padded, channels)
                    check(channels.size == 3) { "Expected a three-channel recognition crop." }
                    for (channelIndex in 0..2) {
                        val buffer = FloatArray(channelSize)
                        val channel = channels[channelIndex]
                        val copiedBytes = channel.get(0, 0, buffer)
                        // OpenCV Java Mat.get(float[]) reports bytes copied, not float elements.
                        val expectedBytes = buffer.size * java.lang.Float.BYTES
                        check(copiedBytes == expectedBytes) {
                            "Could not read the complete recognition tensor channel: " +
                                "copied=$copiedBytes bytes, expected=$expectedBytes, " +
                                "shape=${channel.rows()}x${channel.cols()}, type=${channel.type()}."
                        }
                        System.arraycopy(
                            buffer,
                            0,
                            tensorData,
                            (batchIndex * 3 + channelIndex) * channelSize,
                            channelSize,
                        )
                    }
                } finally {
                    channels.forEach { it.release() }
                    padded.release()
                }
                batchIndex++
            }

            return RecPreprocessResult(
                tensorData = tensorData,
                shape = longArrayOf(
                    batchSize.toLong(),
                    3,
                    FIXED_HEIGHT.toLong(),
                    maxWidth.toLong(),
                ),
            )
        } finally {
            resizedMats.forEach { it.release() }
            floatMats.forEach { it.release() }
            paddedMats.forEach { it.release() }
        }
    }
}
