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

package com.paddle.ocr.engine

import java.io.File
import android.graphics.Bitmap
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.model.ModelConfig
import com.paddle.ocr.model.OCRError
import com.paddle.ocr.model.OCRResult
import com.paddle.ocr.postprocess.BoxSorter
import com.paddle.ocr.postprocess.QuadTextCrop
import com.paddle.ocr.util.BitmapUtils
import dev.chaldea.ocr.OcrWritingDirection

class OCREngine(
    modelDirectory: File,
    private val config: PaddleOCRConfig,
    engineConfig: EngineConfig,
) {
    private val ortManager = ORTSessionManager(engineConfig)
    private val detectionEngine: DetectionEngine
    private val recognitionEngine: RecognitionEngine
    val coldLoadTimeMs: Long get() = ortManager.coldLoadTimeMs

    init {
        val configured = try {
            ortManager.loadModels(File(modelDirectory, "det/inference.onnx"), File(modelDirectory, "rec/inference.onnx"))
            val recModelConfig = ModelConfig.parse(File(modelDirectory, "rec/inference.yml"))
            recModelConfig
        } catch (error: Throwable) {
            try {
                ortManager.release()
            } catch (cleanup: Throwable) {
                error.addSuppressed(cleanup)
            }
            throw error
        }
        detectionEngine = DetectionEngine(ortManager, config)
        recognitionEngine = RecognitionEngine(ortManager, configured.characterList)
    }

    fun run(
        bitmap: Bitmap,
        maxRegions: Int = Int.MAX_VALUE,
        writingDirection: OcrWritingDirection = OcrWritingDirection.AUTO,
        cancellationCheck: () -> Unit = {},
    ): OCREngineResult {
        require(maxRegions > 0) { "maxRegions must be greater than zero." }
        val srcMat = BitmapUtils.bitmapToBGRMat(bitmap)
        return runWithOwnedMat(srcMat, maxRegions, writingDirection, cancellationCheck)
    }

    fun run(
        imageBytes: ByteArray,
        maxRegions: Int = Int.MAX_VALUE,
        writingDirection: OcrWritingDirection = OcrWritingDirection.AUTO,
        cancellationCheck: () -> Unit = {},
    ): OCREngineResult {
        require(maxRegions > 0) { "maxRegions must be greater than zero." }
        val srcMat = BitmapUtils.imdecodeBGR(imageBytes)
        if (srcMat.empty()) {
            srcMat.release()
            throw OCRError.InvalidImage()
        }
        return runWithOwnedMat(srcMat, maxRegions, writingDirection, cancellationCheck)
    }

    private fun runWithOwnedMat(
        srcMat: org.opencv.core.Mat,
        maxRegions: Int,
        writingDirection: OcrWritingDirection,
        cancellationCheck: () -> Unit,
    ): OCREngineResult {
        return try {
            run(srcMat, maxRegions, writingDirection, cancellationCheck)
        } finally {
            srcMat.release()
        }
    }

    private fun run(
        srcMat: org.opencv.core.Mat,
        maxRegions: Int,
        writingDirection: OcrWritingDirection,
        cancellationCheck: () -> Unit,
    ): OCREngineResult {
        val totalStart = System.currentTimeMillis()
        cancellationCheck()
        val detResult = detectionEngine.detect(srcMat, cancellationCheck)
        cancellationCheck()
        val boxes = detResult.boxes

        if (boxes.isEmpty()) {
            val elapsed = System.currentTimeMillis() - totalStart
            return OCREngineResult(
                results = emptyList(),
                detectionTimeMs = detResult.timeMs,
                recognitionTimeMs = 0,
                totalTimeMs = elapsed,
                lineCount = 0,
                detPreprocessMs = detResult.preprocessMs,
                detInferenceMs = detResult.inferenceMs,
                detPostprocessMs = detResult.postprocessMs,
                detInputShape = detResult.inputShape,
                coldLoadTimeMs = ortManager.coldLoadTimeMs,
            )
        }

        // 2. Sort boxes
        // Bound crop creation and recognition work before it reaches ONNX.
        val sortedBoxes = BoxSorter.sortInReadingOrder(boxes).take(maxRegions)

        // 3. Crop and recognize text regions
        var totalRecPreMs = 0L
        var totalRecInfMs = 0L
        var totalRecPostMs = 0L
        var totalRecMs = 0L
        val allResults = mutableListOf<OCRResult>()
        val recInputShapes = mutableListOf<List<Int>>()
        val perLineRecMs = mutableListOf<Long>()
        val batchSize = config.recBatchSize.coerceAtLeast(1)

        var i = 0
        while (i < sortedBoxes.size) {
            val batchCrops = mutableListOf<org.opencv.core.Mat>()
            val batchBoxIndices = mutableListOf<Int>()
            var next = i
            try {
                while (next < sortedBoxes.size && batchCrops.size < batchSize) {
                    cancellationCheck()
                    val crop = QuadTextCrop.crop(srcMat, sortedBoxes[next], writingDirection)
                    if (crop.rows() > 0 && crop.cols() > 0) {
                        batchCrops.add(crop)
                        batchBoxIndices.add(next)
                    } else {
                        crop.release()
                    }
                    next++
                }

                if (batchCrops.isNotEmpty()) {
                    val batchResult = recognitionEngine.recognize(batchCrops, cancellationCheck)
                    totalRecPreMs += batchResult.preprocessMs
                    totalRecInfMs += batchResult.inferenceMs
                    totalRecPostMs += batchResult.postprocessMs
                    totalRecMs += batchResult.timeMs
                    recInputShapes.add(batchResult.inputShape)
                    if (batchSize == 1) {
                        perLineRecMs.add(batchResult.timeMs)
                    }

                    if (batchResult.texts.size != batchBoxIndices.size) {
                        throw OCRError.InferenceFailed(
                            "recognition",
                            IllegalStateException(
                                "Recognizer returned ${batchResult.texts.size} texts for " +
                                    "${batchBoxIndices.size} crops.",
                            ),
                        )
                    }

                    for (j in batchResult.texts.indices) {
                        val boxIdx = batchBoxIndices[j]
                        val (text, confidence) = batchResult.texts[j]
                        if (confidence >= config.recScoreThresh) {
                            allResults.add(
                                OCRResult(
                                    box = sortedBoxes[boxIdx],
                                    text = text,
                                    confidence = confidence,
                                )
                            )
                        }
                    }
                }
            } finally {
                batchCrops.forEach { it.release() }
            }
            i = next
        }

        val totalElapsed = System.currentTimeMillis() - totalStart
        val pipelineOverhead = totalElapsed - detResult.timeMs - totalRecMs

        return OCREngineResult(
            results = allResults,
            detectionTimeMs = detResult.timeMs,
            recognitionTimeMs = totalRecMs,
            totalTimeMs = totalElapsed,
            lineCount = allResults.size,
            detPreprocessMs = detResult.preprocessMs,
            detInferenceMs = detResult.inferenceMs,
            detPostprocessMs = detResult.postprocessMs,
            recPreprocessMs = totalRecPreMs,
            recInferenceMs = totalRecInfMs,
            recPostprocessMs = totalRecPostMs,
            pipelineOverheadMs = pipelineOverhead,
            coldLoadTimeMs = ortManager.coldLoadTimeMs,
            detInputShape = detResult.inputShape,
            recInputShapes = recInputShapes,
            perLineRecMs = perLineRecMs,
        )
    }

    fun release() {
        ortManager.release()
    }
}
