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

package com.paddle.ocr

data class PaddleOCRConfig(
    val detImgMode: String = "BGR",
    val detLimitSideLen: Int = 64,
    val detLimitType: String = "min",
    val detMaxSideLimit: Int = 4000,
    val detThresh: Float = 0.2f,
    val detBoxThresh: Float = 0.45f,
    val detUnclipRatio: Float = 1.4f,
    val detMaxCandidates: Int = 3000,
    val detUseDilation: Boolean = false,
    val detScoreMode: String = "fast",
    val detBoxType: String = "quad",
    val recScoreThresh: Float = 0.0f,
    val recBatchSize: Int = 1,
) {
    init {
        require(detImgMode.equals("BGR", ignoreCase = true) ||
            detImgMode.equals("RGB", ignoreCase = true)) {
            "detImgMode must be BGR or RGB."
        }
        require(detLimitSideLen > 0) { "detLimitSideLen must be positive." }
        require(detLimitType.lowercase() in setOf("min", "max", "resize_long")) {
            "Unsupported detLimitType: $detLimitType"
        }
        require(detMaxSideLimit >= 32) { "detMaxSideLimit must be at least 32." }
        require(detThresh.isFinite() && detThresh in 0f..1f) {
            "detThresh must be finite and between 0 and 1."
        }
        require(detBoxThresh.isFinite() && detBoxThresh in 0f..1f) {
            "detBoxThresh must be finite and between 0 and 1."
        }
        require(detUnclipRatio.isFinite() && detUnclipRatio > 0f) {
            "detUnclipRatio must be finite and positive."
        }
        require(detMaxCandidates > 0) { "detMaxCandidates must be positive." }
        require(detScoreMode.lowercase() in setOf("fast", "slow")) {
            "detScoreMode must be fast or slow."
        }
        require(detBoxType == "quad") { "Only quad detector boxes are supported." }
        require(recScoreThresh.isFinite() && recScoreThresh in 0f..1f) {
            "recScoreThresh must be finite and between 0 and 1."
        }
        require(recBatchSize > 0) { "recBatchSize must be positive." }
    }
}
