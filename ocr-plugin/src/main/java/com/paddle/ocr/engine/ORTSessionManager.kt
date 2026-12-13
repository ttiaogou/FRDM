// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
// Licensed under the Apache License, Version 2.0.
package com.paddle.ocr.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.os.SystemClock
import com.freedom.ocr.plugin.runtime.OcrPluginDiagnosticRelay as Log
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

    internal fun <T> withInferenceDeadline(
        requestId: String,
        deadline: OcrInferenceDeadline,
        run: () -> T,
    ): T {
        check(activeRequest == null) { "OCR engine already has an inference owner" }
        val options = OrtSession.RunOptions()
        val armedElapsed = SystemClock.elapsedRealtime()
        val armedUptime = SystemClock.uptimeMillis()
        val initial = deadline.snapshot()
        val scope = RequestScope(requestId, options, deadline)
        val dueAt = initial.softDeadlineAtMs
        try {
            deadline.setTerminationHandler {
                val signalStartedElapsed = SystemClock.elapsedRealtime()
                val signalStartedUptime = SystemClock.uptimeMillis()
                val state = deadline.snapshot()
                // Preserve the actual start before entering a possibly blocked native signal.
                // Only the existing nonblocking request pipe is used here, not logcat or
                // a new worker. The hard watchdog remains independent of this call.
                Log.deadlineSignalStarting(requestId) {
                    "OCR_INFERENCE_DEADLINE requestId=$requestId;phase=TERMINATION_SIGNAL_START;" +
                        "softDueElapsedMs=${state.softDeadlineAtMs};hardDueElapsedMs=${state.hardDeadlineAtMs};" +
                        "signalStartedElapsedMs=$signalStartedElapsed;signalStartedUptimeMs=$signalStartedUptime;" +
                        "lateMs=${(signalStartedElapsed - state.softDeadlineAtMs).coerceAtLeast(0L)};" +
                        "armedElapsedMs=$armedElapsed;armedUptimeMs=$armedUptime"
                }
                val termination = runCatching { options.setTerminate(true) }
                val signalExitedElapsed = SystemClock.elapsedRealtime()
                val signalExitedUptime = SystemClock.uptimeMillis()
                runCatching {
                    Log
                        .w("FreedomOcrEngine", "OCR_INFERENCE_DEADLINE requestId=$requestId;phase=TERMINATION_SIGNAL;totalBudgetMs=${deadline.totalBudgetMs};noProgressBudgetMs=${deadline.noProgressBudgetMs};softDueElapsedMs=${state.softDeadlineAtMs};hardDueElapsedMs=${state.hardDeadlineAtMs};signalStartedElapsedMs=$signalStartedElapsed;signalStartedUptimeMs=$signalStartedUptime;signalExitedElapsedMs=$signalExitedElapsed;signalExitedUptimeMs=$signalExitedUptime;signalDurationMs=${(signalExitedElapsed - signalStartedElapsed).coerceAtLeast(0L)};lateMs=${(signalStartedElapsed - state.softDeadlineAtMs).coerceAtLeast(0L)};armedElapsedMs=$armedElapsed;armedUptimeMs=$armedUptime;accepted=${termination.isSuccess};type=${termination.exceptionOrNull()?.javaClass?.simpleName ?: "NONE"}")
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
                Log
                    .i("FreedomOcrEngine", "OCR_INFERENCE_DEADLINE requestId=$requestId;phase=WATCHDOG_ARMED;startedElapsedMs=${initial.startedAtMs};softDueElapsedMs=${initial.softDeadlineAtMs};hardDueElapsedMs=${initial.hardDeadlineAtMs};totalBudgetMs=${deadline.totalBudgetMs};noProgressBudgetMs=${deadline.noProgressBudgetMs};exitGraceMs=${deadline.exitGraceMs};armedElapsedMs=$armedElapsed;armedUptimeMs=$armedUptime")
                val result = run()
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
                deadline.retire()
                watchdog.cancel(false)
            }
        } catch (failure: Throwable) {
            primaryFailure = failure
            throw failure
        } finally {
            deadline.retire()
            activeRequest = null
            closeOcrNativeResource("RUN_OPTIONS", primaryFailure) { options.close() }
            Log
                .i("FreedomOcrEngine", "OCR_INFERENCE_DEADLINE requestId=$requestId;phase=REQUEST_EXITED;durationMs=${SystemClock.elapsedRealtime() - initial.startedAtMs};status=${deadline.snapshot().status}")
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
            val detBytes = timedLoadStage("DETECTION_FILE_READ") { readModel(detModel) }
            val recBytes = timedLoadStage("RECOGNITION_FILE_READ") { readModel(recModel) }
            try {
                timedLoadStage("DETECTION_SESSION_CREATE") { detSession = ortEnv.createSession(detBytes, opts) }
            } catch (t: Throwable) {
                throw OCRError.ModelLoadFailed("detection", t)
            }
            try {
                timedLoadStage("RECOGNITION_SESSION_CREATE") { recSession = ortEnv.createSession(recBytes, opts) }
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
            coldLoadTimeMs = SystemClock.elapsedRealtime() - loadStart
        } catch (failure: Throwable) {
            primaryFailure = failure
            throw failure
        } finally {
            closeOcrNativeResource("SESSION_OPTIONS", primaryFailure) { opts.close() }
        }
    }

    private inline fun <T> timedLoadStage(
        stage: String,
        action: () -> T
    ): T {
        val started = SystemClock.elapsedRealtime()
        Log.i("FreedomOcrEngine", "OCR_MODEL_LOAD stage=$stage;phase=START")
        return try {
            action().also {
                Log.i("FreedomOcrEngine", "OCR_MODEL_LOAD stage=$stage;success=true;durationMs=${SystemClock.elapsedRealtime() - started}")
            }
        } catch (failure: Throwable) {
            Log
                .w("FreedomOcrEngine", "OCR_MODEL_LOAD stage=$stage;success=false;durationMs=${SystemClock.elapsedRealtime() - started};type=${failure.javaClass.simpleName}")
            throw failure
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
        val tensor = try {
            OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(input), shape)
        } catch (t: Throwable) {
            throw OCRError.InferenceFailed(modelName, t)
        }
        // Own the result before leaving the native run boundary. Input cleanup or
        // diagnostics may fail after session.run has already returned a result.
        var ownedResult: OrtSession.Result? = null
        var resultFailure: Throwable? = null
        val output = try {
            var runFailure: Throwable? = null
            try {
                try {
                    scope.deadline.checkActive()
                    val nativeStartedAt = SystemClock.elapsedRealtime()
                    Log.i("FreedomOcrEngine", "OCR_NATIVE_RUN requestId=${scope.requestId};model=$modelName;phase=START")
                    try {
                        ownedResult = session.run(mapOf(inputName to tensor), scope.options)
                    } finally {
                        Log
                            .i("FreedomOcrEngine", "OCR_NATIVE_RUN requestId=${scope.requestId};model=$modelName;phase=EXITED;durationMs=${SystemClock.elapsedRealtime() - nativeStartedAt}")
                    }
                } catch (t: Throwable) {
                    scope.deadline.checkActive()
                    throw OCRError.InferenceFailed(modelName, t)
                }
            } catch (failure: Throwable) {
                runFailure = failure
                throw failure
            } finally {
                closeOcrNativeResource("INPUT_TENSOR", runFailure) { tensor.close() }
            }
            try {
                scope.deadline.checkActive()
                val outputName = session.outputNames.iterator().next()
                val ortValue = checkNotNull(ownedResult)
                    .get(outputName)
                    .orElseThrow { Exception("No output tensor found") }
                val outputTensor = ortValue as? OnnxTensor
                    ?: throw Exception("Output is not an ONNX tensor")
                Pair(copyFloatBuffer(outputTensor.floatBuffer), outputTensor.info.shape)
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
                closeOcrNativeResource("INFERENCE_RESULT", resultFailure) { result.close() }
            }
        }
        scope.deadline.checkActive()
        val progressSequence = ++scope.progressSequence
        check(scope.deadline.recordCompletedProgress(progressSequence, modelName)) {
            "Completed OCR progress sequence was not monotonic"
        }
        val state = scope.deadline.snapshot()
        Log
            .i("FreedomOcrEngine", "OCR_INFERENCE_PROGRESS requestId=${scope.requestId};sequence=$progressSequence;stage=$modelName;lastProgressElapsedMs=${state.lastProgressAtMs};softDueElapsedMs=${state.softDeadlineAtMs};hardDueElapsedMs=${state.hardDeadlineAtMs}")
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
