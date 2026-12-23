// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
// Licensed under the Apache License, Version 2.0.
package com.paddle.ocr.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.os.SystemClock
import android.util.Log
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.model.OCRError
import java.io.File
import java.nio.FloatBuffer
import java.util.concurrent.ScheduledThreadPoolExecutor

/** PaddleOCR ONNX session manager with support for app-private external model files. */
class ORTSessionManager(
    private val config: EngineConfig,
) {
    private var env: OrtEnvironment? = null
    private var detSession: OrtSession? = null
    private var recSession: OrtSession? = null
    private var detInputName: String = "x"
    private var recInputName: String = "x"

    // Accessed by the synchronous inference owner only. The watchdog holds its own token/options.
    private data class RequestScope(
        val requestId: String,
        val options: OrtSession.RunOptions,
        val deadline: OcrInferenceDeadline,
        var progressSequence: Long = 0L,
    )

    private var activeRequest: RequestScope? = null

    private fun trace(requestId: String, stage: String, detail: String = "") {
        runCatching { Log.i("FreedomOcrEngine", "OCR_NATIVE_STAGE requestId=$requestId;stage=$stage;elapsedMs=${SystemClock.elapsedRealtime()};uptimeMs=${SystemClock.uptimeMillis()};$detail") }
    }

    private inline fun <T> traced(requestId: String, stage: String, block: () -> T): T {
        trace(requestId, "${stage}_BEGIN")
        try {
            val result = block()
            trace(requestId, "${stage}_END")
            return result
        } catch (failure: Throwable) {
            trace(requestId, "${stage}_FAILED", "type=${failure.javaClass.simpleName}")
            throw failure
        }
    }

    internal fun <T> withInferenceDeadline(
        requestId: String,
        deadline: OcrInferenceDeadline,
        run: () -> T,
    ): T {
        check(activeRequest == null) { "OCR engine already has an inference owner" }
        val options = OrtSession.RunOptions()
        val initial = deadline.snapshot()
        val scope = RequestScope(requestId, options, deadline)
        val dueAt = initial.softDeadlineAtMs
        try {
            deadline.setTerminationHandler {
                runCatching { trace(requestId, "TERMINATION_CLAIMED", deadline.traceFacts()) }
                runCatching { traced(requestId, "TERMINATE") { options.setTerminate(true) } }.onFailure { failure ->
                    runCatching { Log.e("FreedomOcrEngine", "OCR termination signal failed;requestId=$requestId", failure) }
                }
            }
        } catch (failure: Throwable) {
            closeOcrNativeResource("RUN_OPTIONS", failure) { options.close() }
            throw failure
        }
        activeRequest = scope
        var primaryFailure: Throwable? = null
        try {
            val watchdog = try {
                scheduleElapsedDeadlineWatchdog(
                    DEADLINE_WATCHDOG,
                    SystemClock::elapsedRealtime,
                    dueAt,
                    recheckBeforeDue = true,
                    onFailure = { failure ->
                        runCatching {
                            Log
                                .e("FreedomOcrEngine", "OCR_INFERENCE_DEADLINE requestId=$requestId;phase=WATCHDOG_TASK_FAILED;dueElapsedMs=$dueAt;actualElapsedMs=${SystemClock.elapsedRealtime()};type=${failure.javaClass.simpleName}")
                        }
                    },
                ) {
                    deadline.requestTerminationIfDue()
                }
            } catch (failure: Throwable) {
                runCatching {
                    Log
                        .e("FreedomOcrEngine", "OCR_INFERENCE_DEADLINE requestId=$requestId;phase=WATCHDOG_SCHEDULE_FAILED;dueElapsedMs=$dueAt;actualElapsedMs=${SystemClock.elapsedRealtime()};type=${failure.javaClass.simpleName}")
                }
                throw failure
            }
            try {
                val result = traced(requestId, "PIPELINE") { run() }
                // A late success must never publish even if native code ignored termination.
                deadline.complete()
                return result
            } catch (failure: Throwable) {
                // An uncertain Native cleanup requires process isolation even if also timed out.
                if (failure is OcrNativeCleanupFailure) throw failure
                // Preserve a typed timeout rather than reporting it as an ordinary retryable error.
                deadline.checkActive()
                throw failure
            } finally {
                // This executes only after the synchronous pipeline actually exits.
                traced(requestId, "DEADLINE_RETIRE") { deadline.retire() }
                watchdog.cancel(false)
            }
        } catch (failure: Throwable) {
            primaryFailure = failure
            throw failure
        } finally {
            traced(requestId, "FINAL_DEADLINE_RETIRE") { deadline.retire() }
            activeRequest = null
            closeOcrNativeResource("RUN_OPTIONS", primaryFailure) { traced(requestId, "RUN_OPTIONS_CLOSE") { options.close() } }
        }
    }

    internal fun checkInferenceDeadline() {
        checkNotNull(activeRequest) { "OCR inference requires a request deadline" }.deadline.checkActive()
    }

    var coldLoadTimeMs: Long = 0
        private set

    fun loadModels(
        detModel: File,
        recModel: File
    ) {
        val loadStart = SystemClock.elapsedRealtime()
        env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions()
        var primaryFailure: Throwable? = null
        try {
            opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            opts.setIntraOpNumThreads(config.numThreads)
            val ortEnv = env ?: throw OCRError.ModelLoadFailed("OCR", Exception("Environment not initialized"))
            val detBytes = readModel(detModel)
            val recBytes = readModel(recModel)
            try {
                detSession = ortEnv.createSession(detBytes, opts)
            } catch (t: Throwable) {
                throw OCRError.ModelLoadFailed("detection", t)
            }
            try {
                recSession = ortEnv.createSession(recBytes, opts)
            } catch (t: Throwable) {
                val modelFailure = OCRError.ModelLoadFailed("recognition", t)
                val detection = detSession
                detSession = null
                if (detection != null) closeOcrNativeResource("DETECTION_SESSION", modelFailure) { detection.close() }
                throw modelFailure
            }
            detInputName = try {
                detSession!!.inputNames.iterator().next()
            } catch (t: Throwable) {
                throw OCRError.ModelLoadFailed("detection", t)
            }
            recInputName = try {
                recSession!!.inputNames.iterator().next()
            } catch (t: Throwable) {
                throw OCRError.ModelLoadFailed("recognition", t)
            }
            runCatching {
                listOf("detection" to detSession, "recognition" to recSession).forEach { (model, session) ->
                    session?.inputInfo?.forEach { (name, node) ->
                        val info = node.info as? ai.onnxruntime.TensorInfo
                        Log.i("FreedomOcrEngine", "OCR_MODEL_INPUT model=$model;name=$name;shape=${info?.shape?.contentToString()};type=${info?.type}")
                    }
                }
            }
            coldLoadTimeMs = SystemClock.elapsedRealtime() - loadStart
        } catch (failure: Throwable) {
            primaryFailure = failure
            throw failure
        } finally {
            closeOcrNativeResource("SESSION_OPTIONS", primaryFailure) { opts.close() }
        }
    }

    fun runDetection(
        input: FloatArray,
        shape: LongArray
    ): Pair<FloatArray, LongArray> {
        val session = detSession
            ?: throw OCRError.ModelLoadFailed("detection", Exception("Session not initialized"))
        val ortEnv = env
            ?: throw OCRError.ModelLoadFailed("detection", Exception("Environment not initialized"))
        return runSession(ortEnv, session, detInputName, input, shape, "detection")
    }

    fun runRecognition(
        input: FloatArray,
        shape: LongArray
    ): Pair<FloatArray, LongArray> {
        val session = recSession
            ?: throw OCRError.ModelLoadFailed("recognition", Exception("Session not initialized"))
        val ortEnv = env
            ?: throw OCRError.ModelLoadFailed("recognition", Exception("Environment not initialized"))
        return runSession(ortEnv, session, recInputName, input, shape, "recognition")
    }

    fun release() {
        val detection = detSession
        val recognition = recSession
        // Clear ownership before close: an unknown native state must never be retried.
        detSession = null
        recSession = null
        env = null
        var cleanupFailure: OcrNativeCleanupFailure? = null

        fun closeSession(
            name: String,
            session: OrtSession?
        ) {
            if (session == null) return
            try {
                closeOcrNativeResource(name) { session.close() }
            } catch (failure: OcrNativeCleanupFailure) {
                if (cleanupFailure == null) cleanupFailure = failure else cleanupFailure?.addSuppressed(failure)
            }
        }
        closeSession("DETECTION_SESSION", detection)
        closeSession("RECOGNITION_SESSION", recognition)
        cleanupFailure?.let { throw it }
    }

    /** The plugin model manager supplies the verified private model file. */
    private fun readModel(file: File): ByteArray {
        return try {
            file.readBytes()
        } catch (t: Throwable) {
            throw OCRError.ModelNotFound(file.absolutePath, t)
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
        val scope = checkNotNull(activeRequest) { "Native inference requires a request deadline" }
        scope.deadline.checkActive()
        runCatching {
            trace(scope.requestId, "INPUT", "model=$modelName;sequence=${scope.progressSequence + 1};shape=${shape.contentToString()};elementCount=${input.size};type=FLOAT")
        }
        val tensor = try {
            traced(scope.requestId, "${modelName}_TENSOR_CREATE") { OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(input), shape) }
        } catch (t: Throwable) {
            throw OCRError.InferenceFailed(modelName, t)
        }
        // Own the result before leaving the native run boundary. Tensor cleanup may
        // fail after session.run has already returned a result.
        var ownedResult: OrtSession.Result? = null
        var resultFailure: Throwable? = null
        val output = try {
            var runFailure: Throwable? = null
            try {
                try {
                    scope.deadline.checkActive()
                    traced(scope.requestId, "${modelName}_RUN") { ownedResult = session.run(mapOf(inputName to tensor), scope.options) }
                } catch (t: Throwable) {
                    scope.deadline.checkActive()
                    throw OCRError.InferenceFailed(modelName, t)
                }
            } catch (failure: Throwable) {
                runFailure = failure
                throw failure
            } finally {
                closeOcrNativeResource("INPUT_TENSOR", runFailure) { traced(scope.requestId, "${modelName}_TENSOR_CLOSE") { tensor.close() } }
            }
            try {
                scope.deadline.checkActive()
                val outputName = session.outputNames.iterator().next()
                val ortValue = checkNotNull(ownedResult)
                    .get(outputName)
                    .orElseThrow { Exception("No output tensor found") }
                val outputTensor = ortValue as? OnnxTensor
                    ?: throw Exception("Output is not an ONNX tensor")
                traced(scope.requestId, "${modelName}_OUTPUT_READ") { Pair(copyFloatBuffer(outputTensor.floatBuffer), outputTensor.info.shape) }
                    .also { scope.deadline.checkActive() }
            } catch (t: Throwable) {
                scope.deadline.checkActive()
                throw OCRError.InferenceFailed(modelName, t)
            }
        } catch (failure: Throwable) {
            resultFailure = failure
            throw failure
        } finally {
            ownedResult?.let { result ->
                closeOcrNativeResource("INFERENCE_RESULT", resultFailure) { traced(scope.requestId, "${modelName}_RESULT_CLOSE") { result.close() } }
            }
        }
        scope.deadline.checkActive()
        val progressSequence = ++scope.progressSequence
        check(scope.deadline.recordCompletedProgress(progressSequence, modelName)) {
            "Completed OCR progress sequence was not monotonic"
        }
        runCatching { trace(scope.requestId, "PROGRESS", "model=$modelName;${scope.deadline.traceFacts()}") }
        return output
    }

    companion object {
        // One lightweight watchdog, not another inference worker; cancelled tasks are removed.
        private val DEADLINE_WATCHDOG = ScheduledThreadPoolExecutor(1) { runnable ->
            Thread(runnable, "Freedom-OCR-Deadline").apply { isDaemon = true }
        }.apply { removeOnCancelPolicy = true }
    }

    private fun copyFloatBuffer(buffer: FloatBuffer): FloatArray {
        val duplicate = buffer.duplicate()
        duplicate.rewind()
        val output = FloatArray(duplicate.remaining())
        duplicate.get(output)
        return output
    }
}
