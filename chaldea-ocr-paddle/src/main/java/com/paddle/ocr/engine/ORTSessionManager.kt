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

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.model.OCRError
import java.nio.FloatBuffer

class ORTSessionManager(
    private val config: EngineConfig,
) {
    private var env: OrtEnvironment? = null
    private var detSession: OrtSession? = null
    private var recSession: OrtSession? = null
    private var sessionOptions: OrtSession.SessionOptions? = null
    private var detInputName: String = "x"
    private var recInputName: String = "x"
    var coldLoadTimeMs: Long = 0
        private set

    fun loadModels(detModelFile: File, recModelFile: File) {
        check(detSession == null && recSession == null && sessionOptions == null) {
            "OCR models have already been loaded."
        }
        val loadStart = System.currentTimeMillis()
        val ortEnv = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(config.numThreads)
        }
        try {
            if (!detModelFile.isFile || detModelFile.length() <= 0L) {
                throw OCRError.ModelNotFound(detModelFile.absolutePath)
            }
            if (!recModelFile.isFile || recModelFile.length() <= 0L) {
                throw OCRError.ModelNotFound(recModelFile.absolutePath)
            }

            detSession = try {
                ortEnv.createSession(detModelFile.absolutePath, opts)
            } catch (error: Exception) {
                throw OCRError.ModelLoadFailed("detection", error)
            }
            recSession = try {
                ortEnv.createSession(recModelFile.absolutePath, opts)
            } catch (error: Exception) {
                throw OCRError.ModelLoadFailed("recognition", error)
            }

            detInputName = try {
                detSession!!.inputNames.first()
            } catch (error: Exception) {
                throw OCRError.ModelLoadFailed("detection", error)
            }
            recInputName = try {
                recSession!!.inputNames.first()
            } catch (error: Exception) {
                throw OCRError.ModelLoadFailed("recognition", error)
            }

            env = ortEnv
            // ONNX Runtime requires SessionOptions to remain open until every
            // session created from it has been closed. Retain it for release().
            sessionOptions = opts
            coldLoadTimeMs = System.currentTimeMillis() - loadStart
        } catch (error: Throwable) {
            try {
                detSession?.close()
            } catch (cleanup: Throwable) {
                error.addSuppressed(cleanup)
            } finally {
                detSession = null
            }
            try {
                recSession?.close()
            } catch (cleanup: Throwable) {
                error.addSuppressed(cleanup)
            } finally {
                recSession = null
            }
            try {
                opts.close()
            } catch (cleanup: Throwable) {
                error.addSuppressed(cleanup)
            }
            sessionOptions = null
            env = null
            throw error
        }
    }

    fun runDetection(input: FloatArray, shape: LongArray): Pair<FloatArray, LongArray> {
        val session = detSession
            ?: throw OCRError.ModelLoadFailed("detection", Exception("Session not initialized"))
        val ortEnv = env
            ?: throw OCRError.ModelLoadFailed("detection", Exception("Environment not initialized"))
        return runSession(ortEnv, session, detInputName, input, shape, "detection")
    }

    fun runRecognition(input: FloatArray, shape: LongArray): Pair<FloatArray, LongArray> {
        val session = recSession
            ?: throw OCRError.ModelLoadFailed("recognition", Exception("Session not initialized"))
        val ortEnv = env
            ?: throw OCRError.ModelLoadFailed("recognition", Exception("Environment not initialized"))
        return runSession(ortEnv, session, recInputName, input, shape, "recognition")
    }

    fun release() {
        val detection = detSession
        val recognition = recSession
        val options = sessionOptions
        detSession = null
        recSession = null
        sessionOptions = null
        env = null

        try {
            detection?.close()
        } finally {
            try {
                recognition?.close()
            } finally {
                // Must be last: SessionOptions owns resources used by its sessions.
                options?.close()
            }
        }
    }

    private fun runSession(
        ortEnv: OrtEnvironment,
        session: OrtSession,
        inputName: String,
        input: FloatArray,
        shape: LongArray,
        modelName: String,
    ): Pair<FloatArray, LongArray> {
        val tensor = try {
            OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(input), shape)
        } catch (error: Exception) {
            throw OCRError.InferenceFailed(modelName, error)
        }
        val result = try {
            try {
                session.run(mapOf(inputName to tensor))
            } catch (error: Exception) {
                throw OCRError.InferenceFailed(modelName, error)
            }
        } finally {
            tensor.close()
        }

        return try {
            try {
                val outputName = session.outputNames.first()
                val ortValue = result.get(outputName)
                    .orElseThrow { IllegalStateException("No output tensor found") }
                val outputTensor = ortValue as? OnnxTensor
                    ?: throw IllegalStateException("Output is not an ONNX tensor")
                Pair(copyFloatBuffer(outputTensor.floatBuffer), outputTensor.info.shape)
            } catch (error: Exception) {
                throw OCRError.InferenceFailed(modelName, error)
            }
        } finally {
            result.close()
        }
    }

    private fun copyFloatBuffer(buffer: FloatBuffer): FloatArray {
        val duplicate = buffer.duplicate()
        duplicate.rewind()
        val output = FloatArray(duplicate.remaining())
        duplicate.get(output)
        return output
    }
}
