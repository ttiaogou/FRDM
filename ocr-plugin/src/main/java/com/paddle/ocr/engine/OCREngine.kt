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

import android.content.Context
import android.graphics.Bitmap
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.model.ModelConfig
import com.paddle.ocr.model.OCRError
import com.paddle.ocr.model.OCRResult
import com.paddle.ocr.postprocess.BoxSorter
import com.paddle.ocr.postprocess.QuadTextCrop
import com.paddle.ocr.util.BitmapUtils

class OCREngine(
    context: Context,
    private val config: PaddleOCRConfig,
    engineConfig: EngineConfig,
    detModelAsset: String = "models/det/inference.onnx",
    recModelAsset: String = "models/rec/inference.onnx",
    recConfigAsset: String = "models/rec/inference.yml",
) {
    private val ortManager = ORTSessionManager(context, engineConfig)
    private val detectionEngine: DetectionEngine
    private val recognitionEngine: RecognitionEngine
    val coldLoadTimeMs: Long get() = ortManager.coldLoadTimeMs

    init {
        val configured = try {
            ortManager.loadModels(detModelAsset, recModelAsset)
            val recModelConfig = ModelConfig.parse(context, recConfigAsset)
            recModelConfig
        } catch (t: Throwable) {
            try {
                ortManager.release()
            } catch (cleanup: OcrNativeCleanupFailure) {
                cleanup.addSuppressed(t)
                throw cleanup
            }
            throw t
        }
        detectionEngine = DetectionEngine(ortManager, config)
        recognitionEngine = RecognitionEngine(ortManager, configured.characterList)
    }

    // Freedom adaptation: only the request's detection resize limit changes here.
    fun run(
        bitmap: Bitmap,
        detMaxSideLimit: Int? = null,
        requestId: String = "sdk-bitmap",
        inferenceStartedAtMs: Long? = null
    ): OCREngineResult =
        run(
            bitmap, detMaxSideLimit, requestId,
            OcrInferenceDeadline(
                android.os.SystemClock::elapsedRealtime,
                startedAtMs = inferenceStartedAtMs ?: android.os.SystemClock.elapsedRealtime(),
            )
        )

    internal fun run(
        bitmap: Bitmap,
        detMaxSideLimit: Int?,
        requestId: String,
        inferenceDeadline: OcrInferenceDeadline,
    ): OCREngineResult =
        ortManager.withInferenceDeadline(requestId, inferenceDeadline) {
            val srcMat = BitmapUtils.bitmapToBGRMat(bitmap)
            runWithOwnedMat(srcMat, detMaxSideLimit ?: config.detMaxSideLimit)
        }

    fun run(imageBytes: ByteArray): OCREngineResult =
        ortManager.withInferenceDeadline("sdk-bytes") {
            val srcMat = BitmapUtils.imdecodeBGR(imageBytes)
            if (srcMat.empty()) {
                closeOcrNativeResource("SOURCE_MAT") { srcMat.release() }
                throw OCRError.InvalidImage()
            }
            runWithOwnedMat(srcMat)
        }

    private fun runWithOwnedMat(
        srcMat: org.opencv.core.Mat,
        detMaxSideLimit: Int = config.detMaxSideLimit,
    ): OCREngineResult {
        var primaryFailure: Throwable? = null
        return try {
            ortManager.checkInferenceDeadline()
            run(srcMat, detMaxSideLimit)
        } catch (failure: Throwable) {
            primaryFailure = failure
            throw failure
        } finally {
            closeOcrNativeResource("SOURCE_MAT", primaryFailure) { srcMat.release() }
        }
    }

    private fun run(
        srcMat: org.opencv.core.Mat,
        detMaxSideLimit: Int
    ): OCREngineResult {
        val totalStart = System.currentTimeMillis()
        val detResult = detectionEngine.detect(srcMat, detMaxSideLimit)
        ortManager.checkInferenceDeadline()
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
        val sortedBoxes = BoxSorter.sortInReadingOrder(boxes)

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
            ortManager.checkInferenceDeadline()
            val batchCrops = mutableListOf<org.opencv.core.Mat>()
            val batchBoxIndices = mutableListOf<Int>()
            var next = i
            while (next < sortedBoxes.size && batchCrops.size < batchSize) {
                val crop = QuadTextCrop.crop(srcMat, sortedBoxes[next])
                if (crop.rows() > 0 && crop.cols() > 0) {
                    batchCrops.add(crop)
                    batchBoxIndices.add(next)
                } else {
                    closeOcrNativeResource("EMPTY_RECOGNITION_CROP") { crop.release() }
                }
                next++
            }

            var batchFailure: Throwable? = null
            try {
                ortManager.checkInferenceDeadline()
                if (batchCrops.isNotEmpty()) {
                    val batchResult = recognitionEngine.recognize(batchCrops)
                    ortManager.checkInferenceDeadline()
                    totalRecPreMs += batchResult.preprocessMs
                    totalRecInfMs += batchResult.inferenceMs
                    totalRecPostMs += batchResult.postprocessMs
                    totalRecMs += batchResult.timeMs
                    recInputShapes.add(batchResult.inputShape)
                    if (batchSize == 1) {
                        perLineRecMs.add(batchResult.timeMs)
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
            } catch (failure: Throwable) {
                batchFailure = failure
                throw failure
            } finally {
                var cleanupFailure: OcrNativeCleanupFailure? = null
                batchCrops.forEachIndexed { index, crop ->
                    try {
                        closeOcrNativeResource("RECOGNITION_CROP_$index", batchFailure) { crop.release() }
                    } catch (failure: OcrNativeCleanupFailure) {
                        if (cleanupFailure == null) cleanupFailure = failure else cleanupFailure?.addSuppressed(failure)
                    }
                }
                cleanupFailure?.let { throw it }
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
