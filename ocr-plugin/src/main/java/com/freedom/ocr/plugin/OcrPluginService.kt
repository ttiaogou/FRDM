package com.freedom.ocr.plugin

import android.app.Service
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import com.freedom.ocr.plugin.runtime.OcrPluginDiagnosticRelay as Log
import com.freedom.ocr.plugin.model.OcrModelManager
import com.freedom.ocr.plugin.runtime.OcrEngineHolder
import com.freedom.ocr.plugin.runtime.OcrEngineRecoveryGuard
import com.freedom.ocr.plugin.runtime.OcrImageFdDecoder
import com.paddle.ocr.model.OCRRunResult
import com.paddle.ocr.engine.OcrInferenceTimeout
import com.paddle.ocr.engine.OcrInferenceTimeoutKind
import com.paddle.ocr.engine.OcrInferenceDeadline
import com.paddle.ocr.engine.OcrNativeCleanupFailure
import com.paddle.ocr.engine.scheduleElapsedDeadlineWatchdog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import com.freedom.ocr.api.common.PluginInfo
import com.freedom.ocr.api.IOcrPlugin
import com.freedom.ocr.api.OcrOptions
import com.freedom.ocr.api.OcrPluginContract
import com.freedom.ocr.api.OcrPerformanceDiagnostics
import com.freedom.ocr.api.OcrResult
import com.freedom.ocr.api.PaddleOcrPluginCapabilityKeys
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.io.File
import com.paddle.ocr.model.OCRResult as PaddleResult

/** AIDL requests never queue behind image decode or native inference. */
internal class OcrPluginRequestSlot {
    private val occupied = AtomicBoolean(false)

    fun tryEnter(): Boolean = occupied.compareAndSet(false, true)

    fun leave() {
        check(occupied.compareAndSet(true, false)) { "OCR request slot was not owned" }
    }
}

/** The current service binding epoch, shared by request admission and lifecycle release. */
internal class OcrPluginLifecycle {
    class Epoch(val bound: Boolean)

    private val current = AtomicReference(Epoch(false))

    fun bind() {
        current.set(Epoch(true))
    }

    fun retire(): Epoch = Epoch(false).also { current.set(it) }

    fun requestEpoch(): Epoch? = current.get().takeIf { it.bound }

    fun isCurrent(epoch: Epoch): Boolean = current.get() === epoch
}

/**
 * Standalone OCR process. Its only exported OCR protocol is the shared Freedom v1 AIDL.
 */
class OcrPluginService : Service() {
    private val modelManager by lazy { OcrModelManager(this) }
    private val engineHolder by lazy { OcrEngineHolder(this) }
    // Each service instance retires only its own engine; the process owns physical admission.
    private val lifecycle = OcrPluginLifecycle()
    private val lifecycleReleaseScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val requestSequence = AtomicLong(0L)

    private val binder = object : IOcrPlugin.Stub() {
        override fun getInfo(): PluginInfo = createPluginInfo()

        override fun recognizeText(
            imageFd: ParcelFileDescriptor,
            options: OcrOptions,
        ): MutableList<String> =
            detectInternal(imageFd, options, includeResultPerformance = false).map { it.text.orEmpty() }.toMutableList()

        override fun detect(
            imageFd: ParcelFileDescriptor,
            options: OcrOptions,
        ): MutableList<OcrResult> = detectInternal(
            imageFd, options,
            includeResultPerformance = options.extras?.getBoolean(OcrPluginContract.EXTRA_INCLUDE_RESULT_PERFORMANCE, true) ?: true,
        )

        private fun detectInternal(
            imageFd: ParcelFileDescriptor,
            options: OcrOptions,
            includeResultPerformance: Boolean,
        ): MutableList<OcrResult> {
            val epoch = lifecycle.requestEpoch()
            if (epoch == null || !requestSlot.tryEnter()) {
                runCatching { imageFd.close() }
                Log.closeRejectedRequest(options.extras)
                throw IllegalStateException(OcrPluginContract.REQUEST_BUSY_SIGNAL)
            }
            try {
                val requestId = options.extras
                    ?.getString(OcrPluginContract.EXTRA_DIAGNOSTIC_REQUEST_ID)
                    ?.takeIf { it.isNotBlank() }
                    ?: nextRequestId("aidl")
                val results = Log.withRequest(requestId, options.extras) {
                    val requestStartedAt = SystemClock.elapsedRealtime()
                    logStage(requestId, "REQUEST_RECEIVED", "cpuThreads=${options.cpuThreadNum};detLongSize=${options.detLongSize}")
                    val decodeStartedAt = SystemClock.elapsedRealtime()
                    val bitmap = traceStage(
                        requestId,
                        "IMAGE_DECODE",
                        "raw=${options.extras?.getBoolean(com.freedom.ocr.api.PaddleOcrOptionExtraKeys.RAW_IMAGE, false) == true}",
                    ) { OcrImageFdDecoder.decode(imageFd, options.extras) }
                    try {
                        val timings = mutableMapOf(
                            OcrPluginContract.EXTRA_IMAGE_DECODE_TIME_MS to (SystemClock.elapsedRealtime() - decodeStartedAt)
                        )
                        logStage(requestId, "IMAGE_DECODED", "width=${bitmap.width};height=${bitmap.height};config=${bitmap.config};byteCount=${bitmap.byteCount}")
                        val runResult = recognizeBitmap(bitmap, options, requestId, epoch, timings)
                        val performance = performanceExtras(runResult, timings)
                        val results = runResult.results
                            .mapIndexed { index, item ->
                                item.toPluginResult().apply {
                                    // Request metrics belong to the first result only; each row retains its own quad.
                                    if (includeResultPerformance && index == 0) extras?.putAll(performance)
                                }
                            }.toMutableList()
                        // Empty results have no OcrResult.extras carrier; log the same evidence locally.
                        val requestMs = SystemClock.elapsedRealtime() - requestStartedAt
                        logStage(
                            requestId, "REQUEST_PERFORMANCE",
                            "durationMs=$requestMs;slow=${requestMs >= OcrPerformanceDiagnostics.SLOW_REQUEST_MS};" +
                                OcrPerformanceDiagnostics.formatFields(
                                    { key -> performance.takeIf { it.containsKey(key) }?.getLong(key) },
                                    { key -> performance.getString(key) }
                                )
                        )
                        logStage(requestId, "REQUEST_SUCCESS", "results=${results.size};totalTimeMs=${runResult.totalTimeMs}")
                        return@withRequest results
                    } catch (failure: Throwable) {
                        logFailure(requestId, "REQUEST", failure, SystemClock.elapsedRealtime() - requestStartedAt)
                        when {
                            failure is OcrInferenceTimeout -> {
                                // Stable IllegalStateException signal; the AIDL/Parcelable layout is unchanged.
                                throw IllegalStateException(failure.message ?: OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL)
                            }
                            failure is OcrNativeCleanupFailure ->
                                throw IllegalStateException(OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL)
                            failure is IllegalArgumentException ->
                                throw IllegalStateException(OcrPluginContract.INPUT_INVALID_SIGNAL)
                            else -> throw failure
                        }
                    } finally {
                        if (!bitmap.isRecycled) bitmap.recycle()
                        logStage(requestId, "BITMAP_RELEASED")
                    }
                }
                resetProcessExitBudgetAfterSuccess(requestId)
                return results
            } finally {
                requestSlot.leave()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? {
        if (intent?.action != OcrPluginContract.ACTION_OCR) return null
        lifecycle.bind()
        return binder
    }

    override fun onRebind(intent: Intent?) {
        lifecycle.bind()
        super.onRebind(intent)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        scheduleLifecycleRelease("UNBIND")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        scheduleLifecycleRelease("DESTROY")
        super.onDestroy()
    }

    /** Must not wait on engineLock or native cleanup from Android's main lifecycle thread. */
    private fun scheduleLifecycleRelease(reason: String) {
        val token = lifecycle.retire()
        val requestId = nextRequestId("lifecycle")
        lifecycleReleaseScope.launch {
            try {
                synchronized(engineLock) {
                    if (!lifecycle.isCurrent(token)) {
                        logStage(requestId, "ENGINE_RELEASE_SKIPPED", "reason=$reason;cause=STALE_LIFECYCLE")
                        return@synchronized
                    }
                    if (ENGINE_FAILURE.get() != null) {
                        logStage(requestId, "ENGINE_RELEASE_SKIPPED", "reason=$reason;cause=UNSAFE_ENGINE_STATE")
                        return@synchronized
                    }
                    releaseEngineWithRecovery(reason)
                }
            } catch (failure: Throwable) {
                logFailure(requestId, "LIFECYCLE_ENGINE_RELEASE", failure)
            }
        }
    }

    /** Called with engineLock held by an IPC worker or the lifecycle cleanup dispatcher. */
    private fun releaseEngineWithRecovery(reason: String) {
        withColdLoadRecovery(nextRequestId("release"), retireLateResult = { true }) {
            engineHolder.release(reason)
        }
    }

    private fun createPluginInfo(): PluginInfo {
        return PluginInfo().apply {
            name = "Paddle OCR (PP-OCRv6 Small)"
            description = "基于 PaddleOCR 与 ONNX Runtime 的独立文字识别插件。模型内置于 APK，首次使用时离线校验和提取。"
            instruction = "安装并启用后，Freedom 会通过 OCR 插件接口调用该引擎。"
            author = "Freedom / PaddlePaddle"
            versionName = BuildConfig.VERSION_NAME
            versionCode = BuildConfig.VERSION_CODE.toLong()
            versionDate = null
            id = PLUGIN_ID
            engine = OcrPluginContract.ENGINE_PADDLE
            variant = "v6-small"
            supportedAbis = Build.SUPPORTED_ABIS
            capabilities = Bundle().apply {
                putInt(OcrPluginContract.CAPABILITY_PROTOCOL_VERSION, OcrPluginContract.PROTOCOL_VERSION)
                putBoolean(OcrPluginContract.CAPABILITY_DIAGNOSTIC_PIPE, true)
                putBoolean(PaddleOcrPluginCapabilityKeys.SUPPORTS_RAW_IMAGE, true)
                putString(PaddleOcrPluginCapabilityKeys.MODEL_PROFILE, "PP-OCRv6 Small")
                putBoolean(PaddleOcrPluginCapabilityKeys.RECOMMENDED_FOR_MOBILE_DEFAULT, true)
                putBoolean(PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_DETECTION, true)
                putBoolean(PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_RECOGNITION, true)
                putBoolean(PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXTLINE_ORIENTATION_CLASSIFICATION, false)
            }
        }
    }

    private fun recognizeBitmap(
        bitmap: android.graphics.Bitmap,
        options: OcrOptions,
        requestId: String,
        epoch: OcrPluginLifecycle.Epoch,
        timings: MutableMap<String, Long>? = null,
    ): OCRRunResult {
        val requestNow = SystemClock.elapsedRealtime()
        val requestedHostDeadline = options.extras
            ?.takeIf { it.containsKey(OcrPluginContract.EXTRA_HOST_REQUEST_DEADLINE_ELAPSED_MS) }
            ?.getLong(OcrPluginContract.EXTRA_HOST_REQUEST_DEADLINE_ELAPSED_MS)
        val hostDeadlineElapsedMs = minOf(
            requestedHostDeadline?.takeIf { it > 0L } ?: (requestNow + OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS),
            requestNow + OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS,
        )
        if (hostDeadlineElapsedMs - requestNow <=
            OcrInferenceDeadline.EXIT_GRACE_MS
        ) throw OcrInferenceTimeout(OcrInferenceTimeoutKind.HOST_REQUEST)
        val lockWaitStartedAt = SystemClock.elapsedRealtime()
        logStage(requestId, "ENGINE_LOCK_WAIT_START")
        synchronized(engineLock) {
            // A request decoded before unbind must not load or reuse an engine after retirement.
            if (!lifecycle.isCurrent(epoch)) throw IllegalStateException(OcrPluginContract.REQUEST_BUSY_SIGNAL)
            ENGINE_FAILURE.get()?.let { failure ->
                throw IllegalStateException(recoveryFailureSignal(failure.reason))
            }
            if (SystemClock.elapsedRealtime() >= hostDeadlineElapsedMs) throw OcrInferenceTimeout(OcrInferenceTimeoutKind.HOST_REQUEST)
            return Log.withEngineRequest(requestId) {
                val lockWaitMs = SystemClock.elapsedRealtime() - lockWaitStartedAt
                timings?.put(OcrPluginContract.EXTRA_ENGINE_LOCK_WAIT_MS, lockWaitMs)
                logStage(requestId, "ENGINE_LOCK_ACQUIRED", "waitMs=$lockWaitMs")
                val acquisition = withColdLoadRecovery(requestId, retireLateResult = { acquired ->
                    retireTimedOutAcquisition(requestId, acquired, "COLD_LOAD_TIMEOUT")
                }) {
                    val modelStartedAt = SystemClock.elapsedRealtime()
                    val files = traceStage(requestId, "MODEL_PREPARE", "modelId=${OcrModelManager.MODEL_ID}") {
                        modelManager.ensureInstalled()
                    }
                    timings?.put(OcrPluginContract.EXTRA_MODEL_PREPARE_TIME_MS, SystemClock.elapsedRealtime() - modelStartedAt)
                    val engineStartedAt = SystemClock.elapsedRealtime()
                    val acquired = traceStage(requestId, "ENGINE_ACQUIRE", "modelId=${files.modelId};version=${files.version}") {
                        engineHolder.get(files, options)
                    }
                    timings?.put(OcrPluginContract.EXTRA_ENGINE_ACQUIRE_TIME_MS, SystemClock.elapsedRealtime() - engineStartedAt)
                    acquired
                }
                timings?.put(OcrPluginContract.EXTRA_ENGINE_CACHE_HIT, if (acquisition.cacheHit) 1L else 0L)
                timings?.put(OcrPluginContract.EXTRA_ENGINE_CREATE_COUNT, acquisition.creationCount)
                timings?.put(OcrPluginContract.EXTRA_DET_MAX_SIDE_LIMIT, acquisition.detMaxSideLimit.toLong())
                logStage(requestId, "ENGINE_REUSE", "cacheHit=${acquisition.cacheHit};creationCount=${acquisition.creationCount};detMaxSideLimit=${acquisition.detMaxSideLimit}")
                val inferenceStartedAt = SystemClock.elapsedRealtime()
                if (hostDeadlineElapsedMs - inferenceStartedAt <=
                    OcrInferenceDeadline.EXIT_GRACE_MS
                ) throw OcrInferenceTimeout(OcrInferenceTimeoutKind.HOST_REQUEST)
                val inferenceDeadline = OcrInferenceDeadline(
                    SystemClock::elapsedRealtime,
                    startedAtMs = inferenceStartedAt,
                    hostDeadlineElapsedMs = hostDeadlineElapsedMs,
                )
                // The hard guard observes the same state as the ONNX watchdog.
                val (recovery, hardWatchdog) = armRecoveryWatchdog(
                    requestId, inferenceStartedAt, OcrEngineRecoveryGuard.Phase.INFERENCE, inferenceDeadline,
                )
                var retireAfterHardExit: (() -> Boolean)? = null
                try {
                    return@withEngineRequest traceStage(requestId, "INFERENCE", "image=${bitmap.width}x${bitmap.height}") {
                        runBlocking(Dispatchers.IO) {
                            acquisition.engine.recognizeWithDeadline(bitmap, acquisition.detMaxSideLimit, requestId, inferenceDeadline)
                        }.also {
                            // The native pipeline and its cancellation/cleanup have returned.
                            retireAfterHardExit = { retireTimedOutAcquisition(requestId, acquisition, "INFERENCE_TIMEOUT") }
                        }
                    }.let { result ->
                        timings?.put(OcrPluginContract.EXTRA_INFERENCE_WALL_TIME_MS, SystemClock.elapsedRealtime() - inferenceStartedAt)
                        // SDK coldLoadTimeMs is the engine's lifetime initial load time, not per-request.
                        result.copy(coldLoadTimeMs = if (acquisition.cacheHit) 0L else result.coldLoadTimeMs)
                    }
                } catch (cleanup: OcrNativeCleanupFailure) {
                    // A failed Native close leaves ownership uncertain. Do not retry closing
                    // those objects or let this engine serve a subsequent request.
                    retireAfterHardExit = null
                    try {
                        logStage(requestId, "ENGINE_CLEANUP_FAILED", "resource=${cleanup.resource};nextAction=ENGINE_ISOLATED")
                    } finally {
                        recovery.escalateReleaseFailure()
                    }
                    throw IllegalStateException(OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL)
                } catch (timeout: OcrInferenceTimeout) {
                    // The synchronous engine call has returned (including its RunOptions cleanup).
                    // Keep engineLock and the hard watchdog until the unhealthy engine is retired.
                    retireAfterHardExit = null
                    val released = retireTimedOutAcquisition(requestId, acquisition, "INFERENCE_TIMEOUT")
                    if (released) retireAfterHardExit = { true } else recovery.escalateReleaseFailure()
                    throw timeout
                } finally {
                    finishRecovery(requestId, recovery, hardWatchdog, retireAfterHardExit)
                }
            }
        }
    }

    private fun retireTimedOutAcquisition(
        requestId: String,
        acquisition: OcrEngineHolder.Acquisition,
        reason: String,
    ): Boolean {
        logStage(requestId, "ENGINE_ISOLATION_START", "reason=$reason;creationCount=${acquisition.creationCount}")
        val released = runCatching { engineHolder.retireTimedOutAcquisition(acquisition, reason) }.getOrDefault(false)
        logStage(requestId, "ENGINE_ISOLATION_END", "released=$released")
        return released
    }

    /** The original request still fails after hard escalation, even when the next request is safe. */
    private fun finishRecovery(
        requestId: String,
        recovery: OcrEngineRecoveryGuard,
        watchdog: java.util.concurrent.ScheduledFuture<*>,
        retireAfterHardExit: (() -> Boolean)?,
    ) {
        val safeExit = try {
            recovery.finish(retireAfterHardExit)
        } finally {
            watchdog.cancel(false)
        }
        if (!safeExit) {
            if (ENGINE_FAILURE.get() == null) {
                logStage(requestId, "ENGINE_RECOVERY_READY", "reason=${recovery.failureReason()};nextAction=REBUILD_ON_FRESH_REQUEST")
            }
            throw IllegalStateException(recoveryFailureSignal(recovery.failureReason()))
        }
    }

    /** Called under engineLock, before model file preparation or native engine acquisition.
     * Retire the cold token before starting a fresh, independently timed hot inference.
     */
    private fun <T> withColdLoadRecovery(
        requestId: String,
        retireLateResult: (T) -> Boolean,
        acquire: () -> T
    ): T {
        val startedAt = SystemClock.elapsedRealtime()
        val (recovery, coldWatchdog) = armRecoveryWatchdog(
            requestId, startedAt, OcrEngineRecoveryGuard.Phase.COLD_LOAD,
        )
        var retireAfterHardExit: (() -> Boolean)? = null
        try {
            logStage(requestId, "COLD_LOAD_GUARD_ARMED", "budgetMs=${OcrEngineRecoveryGuard.COLD_LOAD_BUDGET_MS}")
            return acquire().also { acquired ->
                retireAfterHardExit = { retireLateResult(acquired) }
            }
        } catch (cleanup: OcrNativeCleanupFailure) {
            try {
                logStage(requestId, "ENGINE_CLEANUP_FAILED", "resource=${cleanup.resource};nextAction=ENGINE_ISOLATED")
            } finally {
                recovery.escalateReleaseFailure()
            }
            throw IllegalStateException(OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL)
        } finally {
            finishRecovery(requestId, recovery, coldWatchdog, retireAfterHardExit)
        }
    }

    private fun armRecoveryWatchdog(
        requestId: String,
        startedAt: Long,
        phase: OcrEngineRecoveryGuard.Phase,
        inferenceDeadline: OcrInferenceDeadline? = null,
    ): Pair<OcrEngineRecoveryGuard, java.util.concurrent.ScheduledFuture<*>> {
        val budgetMs = if (phase == OcrEngineRecoveryGuard.Phase.COLD_LOAD)
            OcrEngineRecoveryGuard.COLD_LOAD_BUDGET_MS else OcrEngineRecoveryGuard.HARD_EXIT_BUDGET_MS
        val armedElapsed = SystemClock.elapsedRealtime()
        val armedUptime = SystemClock.uptimeMillis()
        val dueAt = inferenceDeadline?.hardDeadlineAtMs() ?: (startedAt + budgetMs)
        val recovery = OcrEngineRecoveryGuard(ENGINE_FAILURE, startedAt, SystemClock::elapsedRealtime, { reason ->
            reportEngineFailure(requestId, reason, phase, inferenceDeadline?.snapshot()?.hardDeadlineAtMs ?: dueAt, armedElapsed, armedUptime)
        }, phase, inferenceDeadline, onQuarantined = { fault ->
            scheduleQuarantinedProcessExit(requestId, fault)
        })
        val watchdog = try {
            scheduleElapsedDeadlineWatchdog(
                RECOVERY_WATCHDOG, SystemClock::elapsedRealtime, dueAt,
                recheckBeforeDue = inferenceDeadline != null,
                onFailure = { failure ->
                    recovery.escalateWatchdogFailure("WATCHDOG_TASK_FAILED_${failure.javaClass.simpleName}")
                },
            ) { recovery.escalateIfDue() }
        } catch (failure: Throwable) {
            // Without the hard watchdog, continuing acquisition or inference is unsafe.
            // If the recovery executor itself cannot schedule, retain quarantine.
            recovery.escalateWatchdogFailure("WATCHDOG_SCHEDULE_FAILED_${failure.javaClass.simpleName}")
            throw IllegalStateException(OcrPluginContract.WATCHDOG_FAILURE_SIGNAL)
        }
        return try {
            logStage(
                requestId, "RECOVERY_WATCHDOG_ARMED",
                "guardPhase=$phase;budgetMs=$budgetMs;dueElapsedMs=$dueAt;armedElapsedMs=$armedElapsed;armedUptimeMs=$armedUptime"
            )
            recovery to watchdog
        } catch (failure: Throwable) {
            watchdog.cancel(false)
            throw failure
        }
    }

    // One attempt per continuous failure episode, persisted in plugin-private storage.
    // No recognition path reads this marker as an admission or connection condition.
    private fun processExitMarker(): File = File(noBackupFilesDir, "ocr-recovery-exit")

    private fun resetProcessExitBudgetAfterSuccess(requestId: String) {
        val reset = runCatching {
            synchronized(processExitBudgetLock) {
                val marker = processExitMarker()
                if (ENGINE_FAILURE.get() == null && marker.exists()) marker.delete() else true
            }
        }.getOrDefault(false)
        if (!reset) logStage(requestId, "PROCESS_EXIT_BUDGET_RESET_FAILED")
    }

    private fun scheduleQuarantinedProcessExit(requestId: String, fault: OcrEngineRecoveryGuard.Failure) {
        try {
            RECOVERY_WATCHDOG.schedule(
                { exitQuarantinedProcess(requestId, fault) },
                OcrEngineRecoveryGuard.PROCESS_EXIT_GRACE_MS, TimeUnit.MILLISECONDS,
            )
        } catch (failure: RuntimeException) {
            logStage(requestId, "PROCESS_EXIT_SKIPPED", "reason=RECOVERY_SCHEDULING_FAILED")
        }
    }

    /** The only authorized process exit. Never take engineLock or touch native resources here. */
    private fun exitQuarantinedProcess(requestId: String, fault: OcrEngineRecoveryGuard.Failure) {
        val claimed = synchronized(processExitBudgetLock) {
            OcrEngineRecoveryGuard.claimProcessExit(ENGINE_FAILURE, fault, releaseUnusedExit = {
                if (!runCatching { processExitMarker().delete() }.getOrDefault(false)) {
                    logStage(requestId, "PROCESS_EXIT_BUDGET_RESET_FAILED", "reason=UNUSED_RESERVATION")
                }
            }) {
                // Atomic creation survives process recreation. Any storage failure denies exit.
                runCatching { processExitMarker().createNewFile() }.getOrDefault(false)
            }
        }
        if (!claimed) {
            if (ENGINE_FAILURE.get() === fault) {
                logStage(requestId, "PROCESS_EXIT_SKIPPED", "reason=EXIT_BUDGET_UNAVAILABLE")
            }
            return
        }
        // Preserve the original failure reason; actual death is observed by Binder, not inferred.
        try {
            logStage(requestId, "PROCESS_EXIT_CLAIMED", "reason=${fault.reason}")
        } finally {
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    private fun recoveryFailureSignal(reason: String?): String =
        when {
            reason?.startsWith("WATCHDOG_") == true -> OcrPluginContract.WATCHDOG_FAILURE_SIGNAL
            reason == "ENGINE_RELEASE_FAILED" -> OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL
            reason == "COLD_LOAD_DEADLINE_EXPIRED" -> OcrPluginContract.COLD_LOAD_TIMEOUT_SIGNAL
            reason == "EXIT_GRACE_EXPIRED" -> OcrPluginContract.NATIVE_EXIT_TIMEOUT_SIGNAL
            else -> OcrPluginContract.WATCHDOG_FAILURE_SIGNAL
        }

    private fun reportEngineFailure(
        requestId: String,
        reason: String,
        guardPhase: OcrEngineRecoveryGuard.Phase,
        dueAt: Long,
        armedElapsed: Long,
        armedUptime: Long,
    ) {
        // The guard has already published process quarantine before reporting.
        // A separate bounded exit decision may act only on the same unresolved fault.
        val actualElapsed = SystemClock.elapsedRealtime()
        val actualUptime = SystemClock.uptimeMillis()
        Log.e(LOG_TAG, "OCR_ENGINE_RECOVERY requestId=$requestId;phase=ENGINE_ISOLATED;reason=$reason;pid=${android.os.Process.myPid()};guardPhase=$guardPhase;dueElapsedMs=$dueAt;actualElapsedMs=$actualElapsed;lateMs=${(actualElapsed - dueAt).coerceAtLeast(0L)};armedElapsedMs=$armedElapsed;armedUptimeMs=$armedUptime;actualUptimeMs=$actualUptime;thread=${Thread.currentThread().name}")
    }

    private inline fun <T> traceStage(
        requestId: String,
        stage: String,
        details: String = "",
        block: () -> T,
    ): T {
        val startedAt = SystemClock.elapsedRealtime()
        logStage(requestId, "${stage}_START", details)
        return try {
            block().also {
                logStage(requestId, "${stage}_SUCCESS", "durationMs=${SystemClock.elapsedRealtime() - startedAt};$details")
            }
        } catch (failure: Throwable) {
            logFailure(requestId, stage, failure, SystemClock.elapsedRealtime() - startedAt)
            throw failure
        }
    }

    private fun nextRequestId(source: String): String = "$source-${android.os.Process.myPid()}-${requestSequence.incrementAndGet()}"

    private fun logStage(
        requestId: String,
        stage: String,
        details: String = ""
    ) {
        Log.i(
            LOG_TAG,
            "OCR_STAGE stage=$stage;requestId=$requestId;pid=${android.os.Process.myPid()};" +
                "thread=${Thread.currentThread().name};$details",
        )
    }

    private fun logFailure(
        requestId: String,
        stage: String,
        failure: Throwable,
        durationMs: Long? = null
    ) {
        val duration = durationMs?.let { ";durationMs=$it" }.orEmpty()
        Log.e(
            LOG_TAG,
            "OCR_STAGE stage=${stage}_FAILED;requestId=$requestId;pid=${android.os.Process.myPid()};" +
                "thread=${Thread.currentThread().name}$duration;type=${failure.javaClass.simpleName};" +
                "message=${failure.message ?: "无异常消息"}",
            failure,
        )
    }

    /** Copy existing SDK measurements only; never inspect recognized text for diagnostics. */
    private fun performanceExtras(
        runResult: OCRRunResult,
        timings: Map<String, Long>
    ): Bundle =
        Bundle().apply {
            timings.forEach { (key, value) -> putLong(key, value) }
            putLong(OcrPluginContract.EXTRA_DETECTION_TIME_MS, runResult.detectionTimeMs)
            putLong(OcrPluginContract.EXTRA_RECOGNITION_TIME_MS, runResult.recognitionTimeMs)
            putLong(OcrPluginContract.EXTRA_TOTAL_TIME_MS, runResult.totalTimeMs)
            putLong(OcrPluginContract.EXTRA_COLD_LOAD_TIME_MS, runResult.coldLoadTimeMs)
            putLong(OcrPluginContract.EXTRA_DET_PREPROCESS_MS, runResult.detPreprocessMs)
            putLong(OcrPluginContract.EXTRA_DET_INFERENCE_MS, runResult.detInferenceMs)
            putLong(OcrPluginContract.EXTRA_DET_POSTPROCESS_MS, runResult.detPostprocessMs)
            putLong(OcrPluginContract.EXTRA_REC_PREPROCESS_MS, runResult.recPreprocessMs)
            putLong(OcrPluginContract.EXTRA_REC_INFERENCE_MS, runResult.recInferenceMs)
            putLong(OcrPluginContract.EXTRA_REC_POSTPROCESS_MS, runResult.recPostprocessMs)
            putLong(OcrPluginContract.EXTRA_PIPELINE_OVERHEAD_MS, runResult.pipelineOverheadMs)
            putLong(OcrPluginContract.EXTRA_LINE_COUNT, runResult.lineCount.toLong())
            putString(
                OcrPluginContract.EXTRA_DET_INPUT_SHAPE,
                OcrPerformanceDiagnostics.formatShape(runResult.detInputShape)
            )
            putString(
                OcrPluginContract.EXTRA_REC_INPUT_SHAPES,
                OcrPerformanceDiagnostics.formatShapes(runResult.recInputShapes)
            )
            putString(
                OcrPluginContract.EXTRA_PER_LINE_REC_MS,
                OcrPerformanceDiagnostics.formatLineTimes(runResult.perLineRecMs)
            )
        }

    private fun PaddleResult.toPluginResult(): OcrResult {
        val xs = box.points.map { it.x }
        val ys = box.points.map { it.y }
        return OcrResult().apply {
            text = this@toPluginResult.text
            confidence = this@toPluginResult.confidence
            bounds = Rect(
                xs.minOrNull()?.toInt() ?: 0,
                ys.minOrNull()?.toInt() ?: 0,
                xs.maxOrNull()?.toInt() ?: 0,
                ys.maxOrNull()?.toInt() ?: 0,
            )
            extras = Bundle().apply {
                putFloatArray(
                    OcrPluginContract.EXTRA_QUAD,
                    this@toPluginResult
                        .box.points
                        .flatMap { point -> listOf(point.x, point.y) }
                        .toFloatArray(),
                )
            }
        }
    }

    companion object {
        // Old and new service instances can overlap while asynchronous teardown drains.
        // Share the existing physical slot and engine lock, including model preparation.
        private val requestSlot = OcrPluginRequestSlot()
        private val engineLock = Any()
        private val ENGINE_FAILURE = AtomicReference<OcrEngineRecoveryGuard.Failure?>(null)
        private val processExitBudgetLock = Any()
        private val RECOVERY_WATCHDOG = ScheduledThreadPoolExecutor(1) { runnable ->
            Thread(runnable, "Freedom-OCR-Recovery").apply { isDaemon = true }
        }.apply { removeOnCancelPolicy = true }
        private const val LOG_TAG = "FreedomOcrPlugin"
        private const val PLUGIN_ID = "freedom-paddle-ocr-pp-ocrv6-small"
    }
}
