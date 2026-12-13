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

import android.graphics.Bitmap
import com.paddle.ocr.engine.OCREngine
import com.paddle.ocr.engine.OCREngineResult
import com.paddle.ocr.model.OCRRunResult
import com.paddle.ocr.model.OCRError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class PaddleOCR private constructor(
    private val engine: OCREngine,
) {
    companion object {
        suspend fun create(
            config: PaddleOCRConfig,
            engineConfig: EngineConfig,
            detModel: File,
            recModel: File,
            recConfig: File,
        ): PaddleOCR {
            return withContext(Dispatchers.IO) {
                val engine = OCREngine(config, engineConfig, detModel, recModel, recConfig)
                PaddleOCR(engine)
            }
        }
    }

    internal suspend fun recognizeWithDeadline(
        bitmap: Bitmap,
        detMaxSideLimit: Int,
        requestId: String,
        inferenceDeadline: com.paddle.ocr.engine.OcrInferenceDeadline,
    ): OCRRunResult {
        if (bitmap.width == 0 || bitmap.height == 0) throw OCRError.InvalidImage()
        return recognizeResult { engine.run(bitmap, detMaxSideLimit, requestId, inferenceDeadline) }
    }

    private suspend fun recognizeResult(runEngine: () -> OCREngineResult): OCRRunResult {
        return withContext(Dispatchers.IO) {
            val result = runEngine()
            OCRRunResult(
                results = result.results,
                detectionTimeMs = result.detectionTimeMs,
                recognitionTimeMs = result.recognitionTimeMs,
                totalTimeMs = result.totalTimeMs,
                lineCount = result.lineCount,
                detPreprocessMs = result.detPreprocessMs,
                detInferenceMs = result.detInferenceMs,
                detPostprocessMs = result.detPostprocessMs,
                recPreprocessMs = result.recPreprocessMs,
                recInferenceMs = result.recInferenceMs,
                recPostprocessMs = result.recPostprocessMs,
                pipelineOverheadMs = result.pipelineOverheadMs,
                coldLoadTimeMs = result.coldLoadTimeMs,
                detInputShape = result.detInputShape,
                recInputShapes = result.recInputShapes,
                perLineRecMs = result.perLineRecMs,
            )
        }
    }

    suspend fun release() {
        withContext(Dispatchers.IO) {
            engine.release()
        }
    }
}
