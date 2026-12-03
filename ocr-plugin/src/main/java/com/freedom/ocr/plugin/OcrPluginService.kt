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
import org.autojs.plugin.common.api.PluginCapabilityKeys
import org.autojs.plugin.common.api.PluginInfo
import org.autojs.plugin.paddle.ocr.api.IOcrPlugin
import org.autojs.plugin.paddle.ocr.api.OcrOptions
import org.autojs.plugin.paddle.ocr.api.OcrPluginContract
import org.autojs.plugin.paddle.ocr.api.OcrPerformanceDiagnostics
import org.autojs.plugin.paddle.ocr.api.OcrResult
import org.autojs.plugin.paddle.ocr.api.PaddleOcrPluginCapabilityKeys
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ScheduledThreadPoolExecutor
import com.paddle.ocr.model.OCRResult as PaddleResult

/**
 * Standalone OCR process. Its exported service speaks the AutoJs6 Paddle OCR AIDL contract;
 * the former Freedom JSON contract remains available as a compatibility action during migration.
 */
class OcrPluginService : Service() {
    private val modelManager by lazy { OcrModelManager(this) }
    private val engineHolder by lazy { OcrEngineHolder(this) }
    private val engineLock = Any()
    // Lifecycle callbacks only invalidate old release requests and enqueue cleanup.
    private val lifecycleGeneration = AtomicLong(0L)
    private val lifecycleReleaseScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Limit live decoded images without holding the engine lifecycle lock during FD reads.
    private val imageRequestLock = Any()
    private val requestSequence = AtomicLong(0L)
    private val preferences by lazy { getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE) }

    private val autoJsBinder = object : IOcrPlugin.Stub() {
        override fun getInfo(): PluginInfo = createPluginInfo()

        override fun recognizeText(
            imageFd: ParcelFileDescriptor,
            options: OcrOptions,
        ): MutableList<String> = detect(imageFd, options).map { it.text.orEmpty() }.toMutableList()

        override fun detect(
            imageFd: ParcelFileDescriptor,
            options: OcrOptions,
        ): MutableList<OcrResult> = synchronized(imageRequestLock) {
            val requestId = options.extras
                ?.getString(OcrPluginContract.EXTRA_DIAGNOSTIC_REQUEST_ID)
                ?.takeIf { it.isNotBlank() }
                ?: nextRequestId("aidl")
            Log.withRequest(requestId, options.extras) {
                val requestStartedAt = SystemClock.elapsedRealtime()
                logStage(requestId, "REQUEST_RECEIVED", "cpuThreads=${options.cpuThreadNum};detLongSize=${options.detLongSize}")
                val decodeStartedAt = SystemClock.elapsedRealtime()
                val bitmap = traceStage(
                    requestId,
                    "IMAGE_DECODE",
                    "raw=${options.extras?.getBoolean(org.autojs.plugin.paddle.ocr.api.PaddleOcrOptionExtraKeys.RAW_IMAGE, false) == true}",
                ) { OcrImageFdDecoder.decode(imageFd, options.extras) }
                try {
                    val timings = mutableMapOf(
                        OcrPluginContract.EXTRA_IMAGE_DECODE_TIME_MS to (SystemClock.elapsedRealtime() - decodeStartedAt)
                    )
                    logStage(requestId, "IMAGE_DECODED", "width=${bitmap.width};height=${bitmap.height};config=${bitmap.config};byteCount=${bitmap.byteCount}")
                    val runResult = recognizeBitmap(bitmap, options, requestId, timings)
                    val performance = performanceExtras(runResult, timings)
                    val results = runResult.results.map { item ->
                        item.toPluginResult().apply {
                            extras?.putAll(performance)
                        }
                    }.toMutableList()
                    // Empty results have no OcrResult.extras carrier; log the same evidence locally.
                    val requestMs = SystemClock.elapsedRealtime() - requestStartedAt
                    logStage(requestId, "REQUEST_PERFORMANCE",
                        "durationMs=$requestMs;slow=${requestMs >= OcrPerformanceDiagnostics.SLOW_REQUEST_MS};" +
                            OcrPerformanceDiagnostics.formatFields(
                                { key -> performance.takeIf { it.containsKey(key) }?.getLong(key) },
                                { key -> performance.getString(key) }
                            ))
                    logStage(requestId, "REQUEST_SUCCESS", "results=${results.size};totalTimeMs=${runResult.totalTimeMs}")
                    return@withRequest results
                } catch (failure: Throwable) {
                    logFailure(requestId, "REQUEST", failure, SystemClock.elapsedRealtime() - requestStartedAt)
                    when {
                        failure is OcrInferenceTimeout -> {
                            // Stable IllegalStateException signal; the AIDL/Parcelable layout is unchanged.
                            throw IllegalStateException(failure.message ?: OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL)
                        }
                        failure is OcrColdLoadTimeout ->
                            throw IllegalStateException(OcrPluginContract.COLD_LOAD_TIMEOUT_SIGNAL)
                        failure is OcrNativeCleanupFailure ->
                            throw IllegalStateException(OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL)
                        failure is IllegalArgumentException ->
                            throw IllegalStateException(OcrPluginContract.INPUT_INVALID_SIGNAL)
                        failure is IllegalStateException && failure.message?.let { it in setOf(
                            OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL,
                            OcrPluginContract.INFERENCE_TOTAL_TIMEOUT_SIGNAL,
                            OcrPluginContract.INFERENCE_NO_PROGRESS_SIGNAL,
                            OcrPluginContract.HOST_REQUEST_TIMEOUT_SIGNAL,
                            OcrPluginContract.NATIVE_EXIT_TIMEOUT_SIGNAL,
                            OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL,
                            OcrPluginContract.COLD_LOAD_TIMEOUT_SIGNAL,
                            OcrPluginContract.WATCHDOG_FAILURE_SIGNAL,
                            OcrPluginContract.INPUT_INVALID_SIGNAL,
                        ) } == true -> throw failure
                        else -> throw failure
                    }
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                    logStage(requestId, "BITMAP_RELEASED")
                }
            }
        }
    }

    /** Compatibility binder retained so already-installed pre-migration Freedom builds can still connect. */
    private val legacyBinder = object : com.freedom.ocr.ipc.IOcrPluginService.Stub() {
        override fun getPluginInfo(): String = JSONObject()
            .put("pluginId", packageName)
            .put("pluginVersion", BuildConfig.VERSION_NAME)
            .put("pluginVersionCode", BuildConfig.VERSION_CODE)
            .put("protocolVersion", LEGACY_PROTOCOL_VERSION)
            .put("minHostVersionCode", 1)
            .put("maxHostVersionCode", Int.MAX_VALUE)
            .put("engine", "PaddleOCR-Android-ONNX")
            .put("supportedModels", JSONArray(modelManager.cachedSupportedModelIds().toList()))
            .toString()

        override fun getStatus(): String = runCatching {
            val selected = selectedModelId()
            val statuses = JSONArray()
            modelManager.cachedSupportedModelIds().forEach { modelId ->
                val state = modelManager.status(modelId, selected)
                statuses.put(
                    JSONObject()
                        .put("modelId", state.modelId)
                        .put("version", state.version ?: JSONObject.NULL)
                        .put("installed", state.installed)
                        .put("selected", state.selected)
                        .put("sizeBytes", state.totalBytes)
                )
            }
            JSONObject()
                .put("ok", true)
                .put("pluginVersion", BuildConfig.VERSION_NAME)
                .put("protocolVersion", LEGACY_PROTOCOL_VERSION)
                .put("engineLoaded", engineHolder.isLoaded)
                .put("selectedModelId", selected ?: JSONObject.NULL)
                .put("models", statuses)
                .toString()
        }.getOrElse { errorPayload(it) }

        override fun ensureModelInstalled(modelId: String): String = runCatching {
            val files = modelManager.ensureInstalled(modelId)
            if (selectedModelId().isNullOrBlank()) {
                preferences.edit().putString(KEY_SELECTED_MODEL, modelId).apply()
            }
            JSONObject()
                .put("ok", true)
                .put("modelId", files.modelId)
                .put("version", files.version)
                .put("sizeBytes", files.detectionModel.length() + files.recognitionModel.length() + files.recognitionConfig.length())
                .toString()
        }.getOrElse { errorPayload(it) }

        override fun selectModel(modelId: String): String = runCatching {
            val status = modelManager.status(modelId, selectedModelId())
            check(status.installed) { "模型尚未安装：$modelId" }
            synchronized(engineLock) {
                if (selectedModelId() != modelId) releaseEngineWithRecovery("MODEL_SWITCH")
                preferences.edit().putString(KEY_SELECTED_MODEL, modelId).apply()
            }
            JSONObject().put("ok", true).put("selectedModelId", modelId).toString()
        }.getOrElse { errorPayload(it) }

        override fun recognize(imageFileDescriptor: ParcelFileDescriptor): String = runCatching {
            synchronized(imageRequestLock) {
                val requestId = nextRequestId("legacy")
                logStage(requestId, "REQUEST_RECEIVED", "contract=legacy")
                val bitmap = traceStage(requestId, "IMAGE_DECODE") {
                    OcrImageFdDecoder.decode(imageFileDescriptor, null)
                }
                try {
                    val options = defaultOptions(bitmap)
                    val result = recognizeBitmap(bitmap, options, requestId)
                    result.toLegacyJson(selectedModelId() ?: DEFAULT_MODEL_ID).toString()
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                    logStage(requestId, "BITMAP_RELEASED")
                }
            }
        }.getOrElse { errorPayload(it) }

        override fun releaseEngine() {
            synchronized(engineLock) { releaseEngineWithRecovery("EXPLICIT") }
        }
    }

    override fun onBind(intent: Intent?): IBinder {
        lifecycleGeneration.incrementAndGet()
        return if (intent?.action == OcrPluginContract.ACTION_OCR) autoJsBinder else legacyBinder
    }

    override fun onRebind(intent: Intent?) {
        lifecycleGeneration.incrementAndGet()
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
        val token = lifecycleGeneration.incrementAndGet()
        val expectedCreation = engineHolder.currentCreationCount
        val requestId = nextRequestId("lifecycle")
        lifecycleReleaseScope.launch {
            try {
                synchronized(engineLock) {
                    if (token != lifecycleGeneration.get() ||
                        expectedCreation != engineHolder.currentCreationCount
                    ) {
                        logStage(requestId, "ENGINE_RELEASE_SKIPPED", "reason=$reason;cause=STALE_LIFECYCLE_OR_ENGINE_GENERATION")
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
        withColdLoadRecovery(nextRequestId("release")) {
            engineHolder.release(reason)
        }
    }

    private fun createPluginInfo(): PluginInfo {
        return PluginInfo().apply {
            name = "Paddle OCR (PP-OCRv6 Small)"
            description = "基于 PaddleOCR 与 ONNX Runtime 的独立文字识别插件。模型在插件私有目录按需下载。"
            instruction = "安装并启用后，Freedom 会通过 OCR 插件接口调用该引擎。"
            author = "Freedom / PaddlePaddle"
            collaborators = arrayOf("PaddlePaddle", "AutoJs6 plugin API")
            versionName = BuildConfig.VERSION_NAME
            versionCode = BuildConfig.VERSION_CODE.toLong()
            versionDate = null
            id = PLUGIN_ID
            engine = OcrPluginContract.ENGINE_PADDLE
            variant = "v6-small"
            supportedAbis = Build.SUPPORTED_ABIS
            capabilities = Bundle().apply {
                putLong(PluginCapabilityKeys.REQUIRES_HOST_VERSION, 1L)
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
        if (hostDeadlineElapsedMs - requestNow <= OcrInferenceDeadline.EXIT_GRACE_MS) throw OcrInferenceTimeout(OcrInferenceTimeoutKind.HOST_REQUEST)
        val lockWaitStartedAt = SystemClock.elapsedRealtime()
        logStage(requestId, "ENGINE_LOCK_WAIT_START")
        synchronized(engineLock) {
            check(!PROCESS_QUARANTINED.get()) { "OCR plugin process is quarantined" }
            if (SystemClock.elapsedRealtime() >= hostDeadlineElapsedMs) throw OcrInferenceTimeout(OcrInferenceTimeoutKind.HOST_REQUEST)
            return Log.withEngineRequest(requestId) {
                val lockWaitMs = SystemClock.elapsedRealtime() - lockWaitStartedAt
                timings?.put(OcrPluginContract.EXTRA_ENGINE_LOCK_WAIT_MS, lockWaitMs)
                logStage(requestId, "ENGINE_LOCK_ACQUIRED", "waitMs=$lockWaitMs")
                val acquisition = withColdLoadRecovery(requestId) {
                    val modelId = selectedModelId() ?: DEFAULT_MODEL_ID
                    val modelStartedAt = SystemClock.elapsedRealtime()
                    val files = traceStage(requestId, "MODEL_PREPARE", "modelId=$modelId") {
                        modelManager.ensureInstalled(modelId)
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
                if (hostDeadlineElapsedMs - inferenceStartedAt <= OcrInferenceDeadline.EXIT_GRACE_MS) throw OcrInferenceTimeout(OcrInferenceTimeoutKind.HOST_REQUEST)
                val inferenceDeadline = OcrInferenceDeadline(
                    SystemClock::elapsedRealtime,
                    startedAtMs = inferenceStartedAt,
                    hostDeadlineElapsedMs = hostDeadlineElapsedMs,
                )
                // The hard guard observes the same state as the ONNX watchdog.
                val (recovery, hardWatchdog) = armRecoveryWatchdog(
                    requestId, inferenceStartedAt, OcrEngineRecoveryGuard.Phase.INFERENCE, inferenceDeadline,
                )
                try {
                    return@withEngineRequest traceStage(requestId, "INFERENCE", "image=${bitmap.width}x${bitmap.height}") {
                        runBlocking(Dispatchers.IO) {
                            acquisition.engine.recognizeWithDeadline(bitmap, acquisition.detMaxSideLimit, requestId, inferenceDeadline)
                        }
                    }.let { result ->
                        timings?.put(OcrPluginContract.EXTRA_INFERENCE_WALL_TIME_MS, SystemClock.elapsedRealtime() - inferenceStartedAt)
                        // SDK coldLoadTimeMs is the engine's lifetime initial load time, not per-request.
                        result.copy(coldLoadTimeMs = if (acquisition.cacheHit) 0L else result.coldLoadTimeMs)
                    }
                } catch (cleanup: OcrNativeCleanupFailure) {
                    // A failed Native close leaves ownership uncertain. Do not retry closing
                    // those objects or let this engine serve a subsequent request.
                    try {
                        logStage(requestId, "ENGINE_CLEANUP_FAILED", "resource=${cleanup.resource};nextAction=PROCESS_RESTART")
                    } finally {
                        recovery.escalateReleaseFailure()
                    }
                    throw IllegalStateException(OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL)
                } catch (timeout: OcrInferenceTimeout) {
                    // The synchronous engine call has returned (including its RunOptions cleanup).
                    // Keep engineLock and the hard watchdog until the unhealthy engine is retired.
                    logStage(requestId, "ENGINE_ISOLATION_START", "reason=INFERENCE_TIMEOUT;creationCount=${acquisition.creationCount}")
                    val released = runCatching { engineHolder.isolateAfterTimeout(acquisition) }.getOrDefault(false)
                    logStage(requestId, "ENGINE_ISOLATION_END", "released=$released;nextAction=${if (released) "REBUILD_ON_FRESH_REQUEST" else "PROCESS_RESTART"}")
                    if (!released) recovery.escalateReleaseFailure()
                    throw timeout
                } finally {
                    val safeExit = try { recovery.finish() } finally { hardWatchdog.cancel(false) }
                    if (!safeExit) throw IllegalStateException(recoveryFailureSignal(recovery.failureReason()))
                }
            }
        }
    }

    /** Called under engineLock, before model file preparation or native engine acquisition.
     * Retire the cold token before starting a fresh, independently timed hot inference.
     */
    private fun <T> withColdLoadRecovery(requestId: String, acquire: () -> T): T {
        val startedAt = SystemClock.elapsedRealtime()
        val (recovery, coldWatchdog) = armRecoveryWatchdog(
            requestId, startedAt, OcrEngineRecoveryGuard.Phase.COLD_LOAD,
        )
        try {
            logStage(requestId, "COLD_LOAD_GUARD_ARMED", "budgetMs=${OcrEngineRecoveryGuard.COLD_LOAD_BUDGET_MS}")
            return acquire()
        } catch (cleanup: OcrNativeCleanupFailure) {
            logStage(requestId, "ENGINE_CLEANUP_FAILED", "resource=${cleanup.resource};nextAction=PROCESS_RESTART")
            recovery.escalateReleaseFailure()
            throw IllegalStateException(OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL)
        } finally {
            val safeExit = try { recovery.finish() } finally { coldWatchdog.cancel(false) }
            if (!safeExit) throw IllegalStateException(recoveryFailureSignal(recovery.failureReason()))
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
        val recovery = OcrEngineRecoveryGuard(startedAt, SystemClock::elapsedRealtime, { reason ->
            restartOcrPluginProcess(requestId, reason, phase, inferenceDeadline?.snapshot()?.hardDeadlineAtMs ?: dueAt, armedElapsed, armedUptime)
        }, phase, inferenceDeadline)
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
            // The isolation callback records the failure type and due/actual times before exit.
            recovery.escalateWatchdogFailure("WATCHDOG_SCHEDULE_FAILED_${failure.javaClass.simpleName}")
            throw IllegalStateException(OcrPluginContract.WATCHDOG_FAILURE_SIGNAL)
        }
        return try {
            logStage(requestId, "RECOVERY_WATCHDOG_ARMED",
                "guardPhase=$phase;budgetMs=$budgetMs;dueElapsedMs=$dueAt;armedElapsedMs=$armedElapsed;armedUptimeMs=$armedUptime")
            recovery to watchdog
        } catch (failure: Throwable) {
            watchdog.cancel(false)
            throw failure
        }
    }

    private class OcrColdLoadTimeout : IllegalStateException(OcrPluginContract.COLD_LOAD_TIMEOUT_SIGNAL)

    private fun recoveryFailureSignal(reason: String?): String = when {
        reason?.startsWith("WATCHDOG_") == true -> OcrPluginContract.WATCHDOG_FAILURE_SIGNAL
        reason == "ENGINE_RELEASE_FAILED" -> OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL
        reason == "COLD_LOAD_DEADLINE_EXPIRED" -> OcrPluginContract.COLD_LOAD_TIMEOUT_SIGNAL
        reason == "EXIT_GRACE_EXPIRED" -> OcrPluginContract.NATIVE_EXIT_TIMEOUT_SIGNAL
        else -> OcrPluginContract.WATCHDOG_FAILURE_SIGNAL
    }

    private fun restartOcrPluginProcess(
        requestId: String, reason: String, guardPhase: OcrEngineRecoveryGuard.Phase,
        dueAt: Long, armedElapsed: Long, armedUptime: Long,
    ) {
        PROCESS_QUARANTINED.set(true)
        try {
            val actualElapsed = SystemClock.elapsedRealtime()
            val actualUptime = SystemClock.uptimeMillis()
            Log.e(LOG_TAG, "OCR_ENGINE_RECOVERY requestId=$requestId;phase=PROCESS_RESTART;reason=$reason;pid=${android.os.Process.myPid()};guardPhase=$guardPhase;dueElapsedMs=$dueAt;actualElapsedMs=$actualElapsed;lateMs=${(actualElapsed - dueAt).coerceAtLeast(0L)};armedElapsedMs=$armedElapsed;armedUptimeMs=$armedUptime;actualUptimeMs=$actualUptime;thread=${Thread.currentThread().name}")
        } finally {
            // This service belongs to the independently installed OCR APK, never the host.
            // Do not close any live native objects and do not kill another process.
            android.os.Process.killProcess(android.os.Process.myPid())
        }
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

    private fun nextRequestId(source: String): String =
        "$source-${android.os.Process.myPid()}-${requestSequence.incrementAndGet()}"

    private fun logStage(requestId: String, stage: String, details: String = "") {
        Log.i(
            LOG_TAG,
            "OCR_STAGE stage=$stage;requestId=$requestId;pid=${android.os.Process.myPid()};" +
                "thread=${Thread.currentThread().name};$details",
        )
    }

    private fun logFailure(requestId: String, stage: String, failure: Throwable, durationMs: Long? = null) {
        val duration = durationMs?.let { ";durationMs=$it" }.orEmpty()
        Log.e(
            LOG_TAG,
            "OCR_STAGE stage=${stage}_FAILED;requestId=$requestId;pid=${android.os.Process.myPid()};" +
                "thread=${Thread.currentThread().name}$duration;type=${failure.javaClass.simpleName};" +
                "message=${failure.message ?: "无异常消息"}",
            failure,
        )
    }

    private fun defaultOptions(bitmap: android.graphics.Bitmap) = OcrOptions().apply {
        cpuThreadNum = 2
        detLongSize = maxOf(bitmap.width, bitmap.height)
        scoreThreshold = 0f
        extras = Bundle()
    }

    /** Copy existing SDK measurements only; never inspect recognized text for diagnostics. */
    private fun performanceExtras(runResult: OCRRunResult, timings: Map<String, Long>): Bundle =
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
            putString(OcrPluginContract.EXTRA_DET_INPUT_SHAPE,
                OcrPerformanceDiagnostics.formatShape(runResult.detInputShape))
            putString(OcrPluginContract.EXTRA_REC_INPUT_SHAPES,
                OcrPerformanceDiagnostics.formatShapes(runResult.recInputShapes))
            putString(OcrPluginContract.EXTRA_PER_LINE_REC_MS,
                OcrPerformanceDiagnostics.formatLineTimes(runResult.perLineRecMs))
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
                    this@toPluginResult.box.points.flatMap { point -> listOf(point.x, point.y) }.toFloatArray(),
                )
            }
        }
    }

    private fun OCRRunResult.toLegacyJson(modelId: String): JSONObject {
        val lines = JSONArray()
        results.forEach { item ->
            val points = JSONArray()
            item.box.points.forEach { point ->
                points.put(JSONArray().put(point.x.toDouble()).put(point.y.toDouble()))
            }
            lines.put(
                JSONObject()
                    .put("text", item.text)
                    .put("confidence", item.confidence.toDouble())
                    .put("points", points)
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("modelId", modelId)
            .put("detectionTimeMs", detectionTimeMs)
            .put("recognitionTimeMs", recognitionTimeMs)
            .put("totalTimeMs", totalTimeMs)
            .put("lines", lines)
    }

    private fun selectedModelId(): String? = preferences.getString(KEY_SELECTED_MODEL, null)

    private fun errorPayload(failure: Throwable): String = JSONObject()
        .put("ok", false)
        .put("message", failure.message ?: failure.javaClass.simpleName)
        .put("errorType", failure.javaClass.simpleName)
        .toString()

    companion object {
        private val PROCESS_QUARANTINED = AtomicBoolean(false)
        private val RECOVERY_WATCHDOG = ScheduledThreadPoolExecutor(1) { runnable ->
            Thread(runnable, "Freedom-OCR-Recovery").apply { isDaemon = true }
        }.apply { removeOnCancelPolicy = true }
        private const val LOG_TAG = "FreedomOcrPlugin"
        private const val PLUGIN_ID = "freedom-paddle-ocr-pp-ocrv6-small"
        private const val LEGACY_PROTOCOL_VERSION = 1
        const val DEFAULT_MODEL_ID = "ppocrv6_small"
        private const val PREFERENCES_NAME = "ocr_plugin_settings"
        private const val KEY_SELECTED_MODEL = "selected_model_id"
    }
}
