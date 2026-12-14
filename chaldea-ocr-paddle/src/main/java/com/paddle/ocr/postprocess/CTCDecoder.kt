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

object CTCDecoder {
    private const val BLANK_IDX = 0

    fun decode(
        output: FloatArray,
        shape: LongArray,
        characterList: List<String>,
    ): List<Pair<String, Float>> {
        require(shape.size == 3) { "CTC output must have [batch, time, classes] dimensions." }
        require(shape.all { it > 0L && it <= Int.MAX_VALUE.toLong() }) {
            "CTC output dimensions must be positive and fit in an Int."
        }
        require(characterList.isNotEmpty()) { "CTC character dictionary cannot be empty." }

        val batchSize = shape[0].toInt()
        val timeSteps = shape[1].toInt()
        val numClasses = shape[2].toInt()
        require(numClasses == characterList.size + 1) {
            "CTC output has $numClasses classes, but dictionary plus blank requires ${characterList.size + 1}."
        }
        val expectedValues = batchSize.toLong() * timeSteps.toLong() * numClasses.toLong()
        require(expectedValues <= Int.MAX_VALUE && output.size.toLong() == expectedValues) {
            "CTC output contains ${output.size} values, expected $expectedValues."
        }

        val results = ArrayList<Pair<String, Float>>(batchSize)
        for (batchIndex in 0 until batchSize) {
            val baseOffset = batchIndex * timeSteps * numClasses
            val indices = IntArray(timeSteps)
            val probabilities = FloatArray(timeSteps)

            for (timeIndex in 0 until timeSteps) {
                val offset = baseOffset + timeIndex * numClasses
                var maxIndex = 0
                var maxValue = output[offset]
                for (classIndex in 1 until numClasses) {
                    val value = output[offset + classIndex]
                    if (value > maxValue) {
                        maxValue = value
                        maxIndex = classIndex
                    }
                }
                indices[timeIndex] = maxIndex
                probabilities[timeIndex] = maxValue
            }

            val keptProbabilities = ArrayList<Float>()
            val text = StringBuilder()
            var previousIndex = -1
            for (timeIndex in 0 until timeSteps) {
                val index = indices[timeIndex]
                if (index != BLANK_IDX && index != previousIndex) {
                    val characterIndex = index - 1
                    text.append(characterList[characterIndex])
                    keptProbabilities.add(probabilities[timeIndex])
                }
                previousIndex = index
            }

            val confidence = if (keptProbabilities.isNotEmpty()) {
                keptProbabilities.average().toFloat()
            } else {
                0f
            }
            results.add(text.toString() to confidence)
        }
        return results
    }
}
