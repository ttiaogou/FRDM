package com.freedom.ocr.plugin

import android.app.Service
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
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
            detectInternal(imageFd, options).map { it.text.orEmpty() }.toMutableList()

        override fun detect(
            imageFd: ParcelFileDescriptor,
            options: OcrOptions,
        ): MutableList<OcrResult> = detectInternal(imageFd, options)

        private fun detectInternal(
            imageFd: ParcelFileDescriptor,
            options: OcrOptions,
        ): MutableList<OcrResult> {
            val epoch = lifecycle.requestEpoch()
            if (epoch == null || !requestSlot.tryEnter()) {
                runCatching { imageFd.close() }
                throw IllegalStateException(OcrPluginContract.REQUEST_BUSY_SIGNAL)
            }
            try {
                val requestId = nextRequestId("aidl")
                val hostRequestId = options.extras?.getString(OcrPluginContract.EXTRA_HOST_REQUEST_ID)
                runCatching {
                    Log.i(LOG_TAG, "OCR_REQUEST_LINK requestId=$requestId;hostRequestId=${hostRequestId ?: "UNAVAILABLE"};elapsedMs=${SystemClock.elapsedRealtime()}")
                }
                val bitmap = OcrImageFdDecoder.decode(imageFd, options.extras)
                val results = try {
                    val runResult = recognizeBitmap(bitmap, options, requestId, epoch)
                    runResult.results.map { it.toPluginResult() }.toMutableList()
                } catch (failure: Throwable) {
                    logFailure(requestId, "REQUEST", failure)
                    when {
                        failure is OcrInferenceTimeout ->
                            throw IllegalStateException(failure.message ?: OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL)
                        failure is OcrNativeCleanupFailure ->
                            throw IllegalStateException(OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL)
                        failure is IllegalArgumentException ->
                            throw IllegalStateException(OcrPluginContract.INPUT_INVALID_SIGNAL)
                        else -> throw failure
                    }
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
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
                        return@synchronized
                    }
                    if (ENGINE_FAILURE.get() != null) {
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
        synchronized(engineLock) {
            // A request decoded before unbind must not load or reuse an engine after retirement.
            if (!lifecycle.isCurrent(epoch)) throw IllegalStateException(OcrPluginContract.REQUEST_BUSY_SIGNAL)
            ENGINE_FAILURE.get()?.let { failure ->
                throw IllegalStateException(recoveryFailureSignal(failure.reason))
            }
            if (SystemClock.elapsedRealtime() >= hostDeadlineElapsedMs) throw OcrInferenceTimeout(OcrInferenceTimeoutKind.HOST_REQUEST)
            val acquisition = withColdLoadRecovery(requestId, retireLateResult = { acquired ->
                retireTimedOutAcquisition(acquired, "COLD_LOAD_TIMEOUT")
            }) {
                val files = modelManager.ensureInstalled()
                engineHolder.get(files, options)
            }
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
                return runBlocking(Dispatchers.IO) {
                    acquisition.engine.recognizeWithDeadline(bitmap, acquisition.detMaxSideLimit, requestId, inferenceDeadline)
                }.also {
                    // The native pipeline and its cancellation/cleanup have returned.
                    retireAfterHardExit = { retireTimedOutAcquisition(acquisition, "INFERENCE_TIMEOUT") }
                }
            } catch (cleanup: OcrNativeCleanupFailure) {
                // A failed Native close leaves ownership uncertain. Do not retry closing
                // those objects or let this engine serve a subsequent request.
                retireAfterHardExit = null
                try {
                    Log.e(LOG_TAG, "ENGINE_CLEANUP_FAILED;requestId=$requestId;resource=${cleanup.resource};nextAction=ENGINE_ISOLATED")
                } finally {
                    recovery.escalateReleaseFailure()
                }
                throw IllegalStateException(OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL)
            } catch (timeout: OcrInferenceTimeout) {
                // The synchronous engine call has returned (including its RunOptions cleanup).
                // Keep engineLock and the hard watchdog until the unhealthy engine is retired.
                retireAfterHardExit = null
                runCatching { Log.i(LOG_TAG, "OCR_RECOVERY_FACT requestId=$requestId;stage=NATIVE_TIMEOUT_RETURN;elapsedMs=${SystemClock.elapsedRealtime()};uptimeMs=${SystemClock.uptimeMillis()};${inferenceDeadline.traceFacts()}") }
                val released = retireTimedOutAcquisition(acquisition, "INFERENCE_TIMEOUT")
                runCatching { Log.i(LOG_TAG, "OCR_RECOVERY_FACT requestId=$requestId;stage=ENGINE_RETIRE_RETURN;released=$released;elapsedMs=${SystemClock.elapsedRealtime()};uptimeMs=${SystemClock.uptimeMillis()}") }
                if (released) retireAfterHardExit = { true } else recovery.escalateReleaseFailure()
                throw timeout
            } finally {
                try {
                    finishRecovery(recovery, hardWatchdog, retireAfterHardExit)
                } finally {
                    runCatching { Log.i(LOG_TAG, "OCR_RECOVERY_FACT requestId=$requestId;stage=RECOVERY_FINISH;reason=${recovery.failureReason()};elapsedMs=${SystemClock.elapsedRealtime()};uptimeMs=${SystemClock.uptimeMillis()};${inferenceDeadline.traceFacts()}") }
                }
            }
        }
    }

    private fun retireTimedOutAcquisition(
        acquisition: OcrEngineHolder.Acquisition,
        reason: String,
    ): Boolean {
        return runCatching { engineHolder.retireTimedOutAcquisition(acquisition, reason) }.getOrDefault(false)
    }

    /** The original request still fails after hard escalation, even when the next request is safe. */
    private fun finishRecovery(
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
            return acquire().also { acquired ->
                retireAfterHardExit = { retireLateResult(acquired) }
            }
        } catch (cleanup: OcrNativeCleanupFailure) {
            try {
                Log.e(LOG_TAG, "ENGINE_CLEANUP_FAILED;requestId=$requestId;resource=${cleanup.resource};nextAction=ENGINE_ISOLATED")
            } finally {
                recovery.escalateReleaseFailure()
            }
            throw IllegalStateException(OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL)
        } finally {
            finishRecovery(recovery, coldWatchdog, retireAfterHardExit)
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
        val dueAt = inferenceDeadline?.hardDeadlineAtMs() ?: (startedAt + budgetMs)
        val recovery = OcrEngineRecoveryGuard(ENGINE_FAILURE, startedAt, SystemClock::elapsedRealtime, { reason ->
            runCatching {
                Log.i(LOG_TAG, "OCR_RECOVERY_FACT requestId=$requestId;phase=$phase;stage=ESCALATED;reason=$reason;elapsedMs=${SystemClock.elapsedRealtime()};uptimeMs=${SystemClock.uptimeMillis()};initialDueMs=$dueAt;${inferenceDeadline?.traceFacts().orEmpty()}")
            }
            reportEngineFailure(requestId, reason, phase)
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
        return recovery to watchdog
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
        if (!reset) Log.e(LOG_TAG, "PROCESS_EXIT_BUDGET_RESET_FAILED;requestId=$requestId")
    }

    private fun scheduleQuarantinedProcessExit(requestId: String, fault: OcrEngineRecoveryGuard.Failure) {
        try {
            RECOVERY_WATCHDOG.schedule(
                { exitQuarantinedProcess(requestId, fault) },
                OcrEngineRecoveryGuard.PROCESS_EXIT_GRACE_MS, TimeUnit.MILLISECONDS,
            )
        } catch (failure: RuntimeException) {
            Log.e(LOG_TAG, "PROCESS_EXIT_SKIPPED;requestId=$requestId;reason=RECOVERY_SCHEDULING_FAILED")
        }
    }

    /** The only authorized process exit. Never take engineLock or touch native resources here. */
    private fun exitQuarantinedProcess(requestId: String, fault: OcrEngineRecoveryGuard.Failure) {
        val claimed = synchronized(processExitBudgetLock) {
            OcrEngineRecoveryGuard.claimProcessExit(ENGINE_FAILURE, fault, releaseUnusedExit = {
                if (!runCatching { processExitMarker().delete() }.getOrDefault(false)) {
                    Log.e(LOG_TAG, "PROCESS_EXIT_BUDGET_RESET_FAILED;requestId=$requestId;reason=UNUSED_RESERVATION")
                }
            }) {
                // Atomic creation survives process recreation. Any storage failure denies exit.
                runCatching { processExitMarker().createNewFile() }.getOrDefault(false)
            }
        }
        if (!claimed) {
            if (ENGINE_FAILURE.get() === fault) {
                Log.e(LOG_TAG, "PROCESS_EXIT_SKIPPED;requestId=$requestId;reason=EXIT_BUDGET_UNAVAILABLE")
            }
            return
        }
        // Preserve the original failure reason; actual death is observed by Binder, not inferred.
        android.os.Process.killProcess(android.os.Process.myPid())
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
    ) {
        Log.e(LOG_TAG, "OCR_ENGINE_RECOVERY requestId=$requestId;reason=$reason;guardPhase=$guardPhase")
    }

    private fun nextRequestId(source: String): String = "$source-${android.os.Process.myPid()}-${requestSequence.incrementAndGet()}"

    private fun logFailure(
        requestId: String,
        stage: String,
        failure: Throwable,
    ) {
        Log.e(
            LOG_TAG,
            "OCR_FAILURE stage=$stage;requestId=$requestId;type=${failure.javaClass.simpleName};" +
                "message=${failure.message ?: "无异常消息"}",
            failure,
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
