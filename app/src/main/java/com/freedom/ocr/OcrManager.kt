package com.freedom.ocr

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.DeadObjectException
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import com.freedom.data.RunDiagnosticsManager
import com.freedom.core.logging.BusinessCycleOrigin
import com.freedom.core.logging.OcrObservationContext
import org.autojs.plugin.paddle.ocr.api.OcrOptions
import org.autojs.plugin.paddle.ocr.api.OcrPluginContract
import org.autojs.plugin.paddle.ocr.api.OcrPerformanceDiagnostics
import org.autojs.plugin.paddle.ocr.api.OcrSlowCallObservation
import org.autojs.plugin.paddle.ocr.api.OcrResult
import org.autojs.plugin.paddle.ocr.api.PaddleOcrOptionExtraKeys
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/** One line-level OCR observation returned by an installed OCR engine plugin. */
data class OcrLineResult(
    val text: String,
    val confidence: Float,
    val points: List<Pair<Float, Float>>,
)

/** Exact typed Binder signals; never infer failure categories from arbitrary exception text. */
internal fun ocrPluginFailureKindFromSignal(failure: Exception): OcrPluginFailureKind? {
    if (failure !is IllegalStateException) return null
    return when (failure.message) {
        OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL -> OcrPluginFailureKind.OCR_TIMEOUT
        OcrPluginContract.INFERENCE_TOTAL_TIMEOUT_SIGNAL -> OcrPluginFailureKind.OCR_TOTAL_BUDGET_EXHAUSTED
        OcrPluginContract.INFERENCE_NO_PROGRESS_SIGNAL -> OcrPluginFailureKind.OCR_NO_PROGRESS
        OcrPluginContract.HOST_REQUEST_TIMEOUT_SIGNAL -> OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT
        OcrPluginContract.NATIVE_EXIT_TIMEOUT_SIGNAL -> OcrPluginFailureKind.OCR_NATIVE_EXIT_TIMEOUT
        OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL -> OcrPluginFailureKind.OCR_CLEANUP_FAILED
        OcrPluginContract.COLD_LOAD_TIMEOUT_SIGNAL -> OcrPluginFailureKind.OCR_COLD_LOAD_TIMEOUT
        OcrPluginContract.WATCHDOG_FAILURE_SIGNAL -> OcrPluginFailureKind.OCR_WATCHDOG_FAILED
        OcrPluginContract.INPUT_INVALID_SIGNAL -> OcrPluginFailureKind.OCR_INPUT_INVALID
        else -> null
    }
}

internal fun isNativeInferenceTimeoutSignal(failure: Exception): Boolean =
    ocrPluginFailureKindFromSignal(failure) in setOf(
        OcrPluginFailureKind.OCR_TIMEOUT,
        OcrPluginFailureKind.OCR_TOTAL_BUDGET_EXHAUSTED,
        OcrPluginFailureKind.OCR_NO_PROGRESS,
        OcrPluginFailureKind.OCR_NATIVE_EXIT_TIMEOUT,
    )

internal fun isColdLoadTimeoutSignal(failure: Exception): Boolean =
    failure is IllegalStateException && failure.message == OcrPluginContract.COLD_LOAD_TIMEOUT_SIGNAL

/** Only source facts can select a diagnostic run; never query the active run at callback time. */
internal fun resolveOcrDiagnosticOrigin(observation: OcrObservationContext?,
                                        fallback: BusinessCycleOrigin?): BusinessCycleOrigin? =
    observation?.let { source ->
        source.cycleOrigin?.takeIf {
            it.runId == source.runId && it.taskId == source.taskId &&
                it.runGeneration == source.runGeneration
        } ?: BusinessCycleOrigin(source.runId, source.taskId, source.runGeneration, null)
    } ?: fallback

/** Bounded diagnostic metadata only; neither an active OCR request nor a lease owner.
 * Evicted and unknown identities deliberately remain unbound, never borrowed from a current run.
 */
internal class OcrDiagnosticOriginIndex(private val limit: Int = 64) {
    private val origins = LinkedHashMap<String, BusinessCycleOrigin>()
    init { require(limit > 0) }

    @Synchronized fun remember(requestId: String, origin: BusinessCycleOrigin?) {
        if (origin?.runId == null || requestId in origins) return
        origins[requestId] = origin
        if (origins.size > limit) origins.remove(origins.keys.first())
    }

    @Synchronized fun find(requestId: String?): BusinessCycleOrigin? =
        if (requestId == null) null else origins[requestId]
}

/**
 * Freedom's OCR entry point and owner of the process-wide plugin Binder connection.
 * Startup preflight and real OCR calls share this instance so preflight does not immediately unbind
 * a healthy service and force the first message to perform a second, potentially refused bind.
 */
class OcrManager(context: android.content.Context) : Closeable {
    private val host = OcrPluginHost(context.applicationContext)
    private val diagnostics by lazy { RunDiagnosticsManager.get(context.applicationContext) }
    private val lock = Any()
    // Existing connection owner: retirement revokes all in-flight publication attempts.
    private var bindingEpoch = 0L
    private var pendingRecoveryRegistrationGeneration: Long? = null
    private var pendingRecoveryProxyGeneration: Long? = null
    private val activeRequestLock = Any()
    private var activeRequestGeneration = 0L
    /** Serializes startup preflight and OCR requests so one request cannot invalidate another's state. */
    private val operationLock = ReentrantLock(true)
    private val idleHandler = Handler(Looper.getMainLooper())
    private val diagnosticListeners = CopyOnWriteArrayList<(BusinessCycleOrigin?, String) -> Unit>()
    private val diagnosticOrigins = OcrDiagnosticOriginIndex()
    private val testIdByRequestId = ConcurrentHashMap<String, String>()
    private var idleUnbindRunnable: Runnable? = null
    private val requestSequence = AtomicLong(0L)

    private val stateMachine = OcrLifecycleStateMachine(
        nowElapsedRealtimeMs = SystemClock::elapsedRealtime,
        onTransition = { transition ->
            emitDiagnostic(
                "OCR 状态机[${transition.previous}->${transition.current}]：" +
                    "requestId=${transition.requestId};attempt=${transition.attempt};" +
                    "package=${transition.packageName ?: "UNKNOWN"};" +
                    "elapsedMs=${transition.atElapsedRealtimeMs};reason=${transition.reason}"
            )
        },
    )

    @Volatile
    private var activePlugin: BoundOcrPlugin? = null
    @Volatile
    private var activeRequestId: String? = null

    fun addDiagnosticListener(listener: (String) -> Unit): Closeable =
        addScopedDiagnosticListener { _, message -> listener(message) }

    /** Same relay; consumers which persist logs must use original request provenance. */
    internal fun addScopedDiagnosticListener(listener: (BusinessCycleOrigin?, String) -> Unit): Closeable {
        diagnosticListeners += listener
        return Closeable { diagnosticListeners -= listener }
    }

    fun currentState(): OcrLifecycleState = stateMachine.current()

    /**
     * Performs a real Binder + PluginInfo handshake and retains that exact connection for OCR.
     * Must be called from a worker thread; the Android ServiceConnection callback is delivered on
     * the main thread and this method waits for it.
     */
    fun preflight(
        allowActivityWake: () -> Boolean = { false },
        standaloneTestId: String? = null,
        diagnosticOrigin: BusinessCycleOrigin? = null
    ): InstalledOcrPlugin = operationLock.withLock {
        val requestId = "preflight-${requestSequence.incrementAndGet()}"
        standaloneTestId?.let { testIdByRequestId[requestId] = it }
        if (standaloneTestId == null) diagnosticOrigins.remember(requestId, diagnosticOrigin)
        try {
            if (activePlugin == null) {
                transition(OcrLifecycleState.DISCOVERING, requestId, reason = "启动预检：查询 OCR 服务目录")
            } else {
                emitDiagnostic("OCR_PREFLIGHT_CACHED_BINDING_CHECK requestId=$requestId;ready=false")
            }
            val plugin = getOrBindPlugin(requestId, 1, allowActivityWake)
            transition(OcrLifecycleState.SERVICE_READY, requestId, packageName = plugin.descriptor.packageName, reason = "Binder 已连接且 PluginInfo 已验证")
            scheduleIdleUnbind()
            val descriptor = plugin.descriptor
            testIdByRequestId.remove(requestId)
            return@withLock descriptor
        } catch (failure: Exception) {
            val typed = failure.asOcrPluginException()
            val state = when (typed.failureKind) {
                OcrPluginFailureKind.PLUGIN_NOT_INSTALLED,
                OcrPluginFailureKind.SERVICE_NOT_DISCOVERED,
                OcrPluginFailureKind.PLUGIN_DISABLED,
                OcrPluginFailureKind.PERMISSION_DENIED,
                OcrPluginFailureKind.PROTOCOL_INCOMPATIBLE -> typed.failureKind.toLifecycleState()
                else -> OcrLifecycleState.BIND_FAILED
            }
            transition(state, requestId, reason = typed.message ?: typed.javaClass.simpleName)
            releaseBinding()
            testIdByRequestId.remove(requestId)
            throw typed
        }
    }

    fun recognize(
        bitmap: Bitmap,
        modelId: String? = null,
        observation: com.freedom.core.logging.OcrObservationContext? = null,
        standaloneTest: Boolean = false,
        isRequestCurrent: () -> Boolean = { true },
        standaloneTestId: String? = null
    ): List<OcrLineResult> = recognize(bitmap, modelId, observation, standaloneTest, null, isRequestCurrent, standaloneTestId)

    fun recognize(
        bitmap: Bitmap,
        modelId: String? = null,
        observation: com.freedom.core.logging.OcrObservationContext? = null,
        standaloneTest: Boolean = false,
        requestDeadlineElapsedMs: Long?,
        isRequestCurrent: () -> Boolean = { true },
        standaloneTestId: String? = null,
        diagnosticOrigin: BusinessCycleOrigin? = null
    ): List<OcrLineResult> = operationLock.withLock {
        val requestStartedAt = SystemClock.elapsedRealtime()
        val hostDeadlineElapsedMs = minOf(requestDeadlineElapsedMs ?: (requestStartedAt + OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS), requestStartedAt + OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS)
        var requestGeneration = -1L
        fun requireCurrentRead() {
            if (Thread.currentThread().isInterrupted) throw OcrRequestCancelledException()
            if (!isRequestCurrent() || (requestGeneration >= 0L && !isActiveRequestGeneration(requestGeneration))) {
                throw OcrRequestInvalidatedException()
            }
            if (SystemClock.elapsedRealtime() >= hostDeadlineElapsedMs) {
                throw OcrPluginException("OCR 宿主请求期限已到", failureKind = OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT)
            }
        }
        requireCurrentRead()
        require(modelId.isNullOrBlank()) {
            "模型配置由 OCR 插件自身提供；请在 OCR 插件管理中安装或切换模型配置对应的插件。"
        }
        if (bitmap.isRecycled ||
            bitmap.width !in 1..OcrPluginContract.MAX_IMAGE_DIMENSION ||
            bitmap.height !in 1..OcrPluginContract.MAX_IMAGE_DIMENSION ||
            bitmap.width.toLong() * bitmap.height.toLong() * 4L > OcrPluginContract.MAX_IMAGE_BYTES ||
            bitmap.allocationByteCount > OcrPluginContract.MAX_IMAGE_BYTES
        ) {
            throw OcrPluginException("OCR 输入图片无效或超出传输预算", failureKind = OcrPluginFailureKind.OCR_INPUT_INVALID)
        }
        val requestId = "ocr-${requestSequence.incrementAndGet()}"
        standaloneTestId?.let { testIdByRequestId[requestId] = it }
        // Explicit independent tests have an isolated OCR test transaction, never borrow a
        // coincidentally active business run's ID for plugin evidence.
        val sourceOrigin = if (standaloneTest || standaloneTestId != null) null
            else resolveOcrDiagnosticOrigin(observation, diagnosticOrigin)
        val diagnosticRunId = sourceOrigin?.runId
        diagnosticOrigins.remember(requestId, sourceOrigin)
        var attemptsUsed = 0
        var requestOutcome = "FAILED"
        val options = OcrOptions().apply {
            cpuThreadNum = 2
            useSlim = false
            useOpenCL = false
            detLongSize = maxOf(bitmap.width, bitmap.height)
            scoreThreshold = 0f
            extras = Bundle().apply {
                putString(PaddleOcrOptionExtraKeys.IMAGE_FORMAT, "png")
                putInt(PaddleOcrOptionExtraKeys.IMAGE_QUALITY, 100)
                putString(OcrPluginContract.EXTRA_DIAGNOSTIC_REQUEST_ID, requestId)
                putLong(OcrPluginContract.EXTRA_HOST_REQUEST_DEADLINE_ELAPSED_MS, hostDeadlineElapsedMs)
            }
        }
        emitDiagnostic("OCR 请求开始：requestId=$requestId;bitmap=${bitmap.width}x${bitmap.height}")
        requestGeneration = synchronized(activeRequestLock) {
            activeRequestGeneration++
            activeRequestId = requestId
            activeRequestGeneration
        }
        var lastFailure: OcrPluginException? = null

        try {
        for (attempt in 1..MAX_REQUEST_ATTEMPTS) {
            attemptsUsed = attempt
            var phase = RequestPhase.BIND
            var requestPlugin: BoundOcrPlugin? = null
            var requestProxy: OcrBinderSnapshot? = null
            var requestBindingEpoch = -1L
            try {
                requireCurrentRead()
                if (activePlugin == null) {
                    transition(
                        OcrLifecycleState.DISCOVERING,
                        requestId,
                        attempt,
                        reason = "OCR 请求开始：发现并验证可用插件服务",
                    )
                }
                // Plugin discovery owns its bounded bind/wake retry. This outer request loop is
                // reserved for a transient failure after a valid service connection is established.
                val plugin = getOrBindPlugin(
                    requestId,
                    attempt,
                    recoveryDeadlineElapsedMs = hostDeadlineElapsedMs,
                    requestGeneration = requestGeneration,
                )
                requestPlugin = plugin
                requestBindingEpoch = synchronized(lock) { bindingEpoch }
                if (stateMachine.current() == OcrLifecycleState.OCR_TIMEOUT) {
                    throw OcrPluginException("OCR 请求在插件连接阶段已超时", failureKind = OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT)
                }
                requireCurrentRead()
                phase = RequestPhase.RECOGNIZE
                transition(
                    OcrLifecycleState.SERVICE_READY,
                    requestId,
                    attempt,
                    plugin.descriptor.packageName,
                    "复用已验证 Binder 连接，准备执行 OCR",
                )
                transition(
                    OcrLifecycleState.OCR_RUNNING,
                    requestId,
                    attempt,
                    plugin.descriptor.packageName,
                    "开始传输当前消息裁剪图",
                )

                val callProxy = plugin.currentProxy()
                    if (callProxy == null || !plugin.isProxyVerified(callProxy)) {
                        throw OcrPluginException("OCR Binder 代理尚未验证或已退休", failureKind = OcrPluginFailureKind.BINDER_DIED)
                    }
                    requestProxy = callProxy
                    val transfer = try {
                    createImagePipe(bitmap)
                } catch (failure: Exception) {
                    throw OcrPluginException(
                        "创建 OCR 图片传输管道失败：${failure.message ?: failure.javaClass.simpleName}",
                        failure,
                        OcrPluginFailureKind.IMAGE_TRANSFER_FAILED,
                    )
                }
                emitDiagnostic(
                    "OCR_CLIENT_IMAGE_PIPE_CREATED requestId=$requestId;attempt=$attempt;" +
                        "elapsedMs=${SystemClock.elapsedRealtime()}"
                )
                var detectFailure: Throwable? = null
                val binderCallStartedAt = SystemClock.elapsedRealtime()
                emitDiagnostic(
                    "OCR_CLIENT_BINDER_CALL_START requestId=$requestId;attempt=$attempt;" +
                        "package=${plugin.descriptor.packageName};image=${bitmap.width}x${bitmap.height}"
                )
                val slowObservation = OcrSlowCallObservation(binderCallStartedAt)
                val slowWarning = Runnable {
                    slowObservation.claimSlowWarning(SystemClock.elapsedRealtime())?.let { elapsed ->
                        emitDiagnostic("OCR_CLIENT_SLOW_REQUEST requestId=$requestId;attempt=$attempt;" +
                            "phase=BINDER_IN_FLIGHT;durationMs=$elapsed;thresholdMs=${OcrPerformanceDiagnostics.SLOW_REQUEST_MS};diagnosticOnly=true")
                    }
                }
                // Observe the existing call only: no extra worker, Binder call, cancellation or retry.
                idleHandler.postDelayed(slowWarning, OcrPerformanceDiagnostics.SLOW_REQUEST_MS)
                val diagnosticChannel = runCatching {
                    val supported = plugin.descriptor.info.capabilities?.getBoolean(OcrPluginContract.CAPABILITY_DIAGNOSTIC_PIPE) == true
                    if (diagnosticRunId != null) {
                        OcrPluginDiagnosticChannel.open(diagnostics, diagnosticRunId, requestId, attempt, supported, observation)
                    } else if (diagnosticListeners.isNotEmpty()) {
                        OcrPluginDiagnosticChannel.open(supported) { level, message ->
                            emitDiagnostic("OCR_PLUGIN_DIAGNOSTIC requestId=$requestId;attempt=$attempt;level=${level.name};$message")
                        }
                    } else null
                }.getOrNull()
                val callLease = plugin.acquireCallLease(callProxy) ?: run {
                    val staleProxy = OcrPluginException(
                        "OCR Binder 代理已退休，拒绝发起新请求",
                        failureKind = OcrPluginFailureKind.BINDER_DIED,
                    )
                    try {
                        transfer.finish()
                    } catch (cleanup: Throwable) {
                        staleProxy.addSuppressed(cleanup)
                    }
                    throw staleProxy
                }
                val result = try {
                    requireCurrentRead()
                    diagnosticChannel?.let {
                        runCatching { options.extras?.putParcelable(OcrPluginContract.EXTRA_DIAGNOSTIC_WRITE_FD, it.writeEnd) }
                    }
                    run {
                        // Keep the static recovery contract anchored to this exact leased proxy.
                        val plugin = callProxy
                        plugin.service.detect(transfer.readEnd, options)
                    }.also {
                        requireCurrentRead()
                        if (!plugin.isProxyCurrent(callProxy) || !isActiveBinding(plugin, requestBindingEpoch)) {
                            throw OcrPluginException("OCR 响应来自已退休 Binder 代理", failureKind = OcrPluginFailureKind.BINDER_DIED)
                        }
                        slowObservation.finish()
                        idleHandler.removeCallbacks(slowWarning)
                        emitDiagnostic(
                            "OCR_CLIENT_BINDER_CALL_SUCCESS requestId=$requestId;attempt=$attempt;" +
                                "durationMs=${SystemClock.elapsedRealtime() - binderCallStartedAt};results=${it.size}"
                        )
                        val extras = it.firstOrNull()?.extras
                        emitDiagnostic("OCR_CLIENT_PLUGIN_TIMINGS requestId=$requestId;attempt=$attempt;" +
                            "metricsCarrier=${if (extras == null) "UNAVAILABLE" else "RESULT_EXTRAS"};" +
                            OcrPerformanceDiagnostics.formatFields(
                                { key -> runCatching { extras?.takeIf { bundle -> bundle.containsKey(key) }?.getLong(key) }.getOrNull() },
                                { key -> runCatching { extras?.getString(key) }.getOrNull() }
                            ))
                    }
                } catch (failure: Throwable) {
                    slowObservation.finish()
                    idleHandler.removeCallbacks(slowWarning)
                    detectFailure = failure
                    val failureDetail = "OCR_CLIENT_BINDER_CALL_FAILED requestId=$requestId;attempt=$attempt;" +
                        "durationMs=${SystemClock.elapsedRealtime() - binderCallStartedAt};type=${failure.javaClass.simpleName}"
                    if (observation != null) {
                        runCatching {
                            diagnostics.recordInputForRun(observation.runId, observation.input(
                                "OCR_CLIENT_BINDER_CALL_FAILED", com.freedom.core.logging.RunLogLevel.ERROR,
                                "OcrManager", failureDetail, "$requestId-attempt-$attempt"
                            ).copy(result = "FAILED", errorType = failure.javaClass.simpleName))
                        }
                    } else emitDiagnostic("$failureDetail;message=${failure.message ?: "无异常消息"}")
                    throw failure
                } finally {
                    slowObservation.finish()
                    idleHandler.removeCallbacks(slowWarning)
                    runCatching { options.extras?.remove(OcrPluginContract.EXTRA_DIAGNOSTIC_WRITE_FD) }
                    runCatching { diagnosticChannel?.close() }
                    try {
                        transfer.finish()
                    } catch (finishFailure: Throwable) {
                        val primary = detectFailure
                        if (primary != null) primary.addSuppressed(finishFailure) else throw finishFailure
                    } finally {
                        callLease.close()
                    }
                }
                requireCurrentRead()
                if (requestPlugin !== plugin || requestProxy == null ||
                    !plugin.isProxyCurrent(requireNotNull(requestProxy)) ||
                    !isActiveBinding(plugin, requestBindingEpoch)
                ) {
                    throw OcrPluginException("OCR 结果的 Binder 或请求代次已退休", failureKind = OcrPluginFailureKind.BINDER_DIED)
                }
                transfer.failure.get()?.let {
                    throw OcrPluginException(
                        "OCR 图片传输失败：${it.message ?: it.javaClass.simpleName}",
                        it,
                        OcrPluginFailureKind.IMAGE_TRANSFER_FAILED,
                    )
                }
                if (stateMachine.current() == OcrLifecycleState.OCR_TIMEOUT) {
                    throw OcrPluginException("OCR 请求已超时；丢弃迟到的插件结果", failureKind = OcrPluginFailureKind.OCR_TIMEOUT)
                }
                requireCurrentRead()
                val lines = result.mapNotNull(::toLineResult)
                requireCurrentRead()
                val resultAccepted = synchronized(activeRequestLock) {
                    if (activeRequestGeneration != requestGeneration || activeRequestId != requestId ||
                        stateMachine.current() == OcrLifecycleState.OCR_TIMEOUT ||
                        !plugin.isProxyCurrent(callProxy) ||
                        !isActiveBinding(plugin, requestBindingEpoch)
                    ) {
                        false
                    } else {
                        if (lines.isEmpty()) {
                            transition(
                                OcrLifecycleState.OCR_EMPTY_RESULT,
                                requestId,
                                attempt,
                                plugin.descriptor.packageName,
                                "插件调用成功，但本张图片没有返回有效文本行",
                            )
                        } else {
                            transition(
                                OcrLifecycleState.OCR_SUCCESS,
                                requestId,
                                attempt,
                                plugin.descriptor.packageName,
                                "插件成功返回 ${lines.size} 条文字行",
                            )
                        }
                        true
                    }
                }
                if (!resultAccepted) {
                    if (stateMachine.current() == OcrLifecycleState.OCR_TIMEOUT) {
                        throw OcrPluginException("OCR 请求已超时；拒绝发布迟到结果", failureKind = OcrPluginFailureKind.OCR_TIMEOUT)
                    }
                    throw CancellationException("OCR_RESULT_GENERATION_RETIRED")
                }
                val recoveryCompleted = synchronized(lock) {
                    if (pendingRecoveryRegistrationGeneration == callProxy.registrationGeneration &&
                        pendingRecoveryProxyGeneration == callProxy.proxyGeneration &&
                        activePlugin === plugin && bindingEpoch == requestBindingEpoch
                    ) {
                        pendingRecoveryRegistrationGeneration = null
                        pendingRecoveryProxyGeneration = null
                        true
                    } else false
                }
                if (recoveryCompleted) {
                    emitDiagnostic("OCR_BINDER_RECOVERY requestId=$requestId;attempt=$attempt;stage=ENGINE_ESTABLISHED;" +
                        "registrationGeneration=${callProxy.registrationGeneration};proxyGeneration=${callProxy.proxyGeneration};" +
                        "requestGeneration=$requestGeneration;proof=COMPLETED_FRESH_OCR_CALL")
                    emitDiagnostic("OCR_BINDER_RECOVERY requestId=$requestId;attempt=$attempt;stage=FRESH_OCR_REQUEST_SUCCEEDED;" +
                        "requestGeneration=$requestGeneration;results=${result.size};textLines=${lines.size};empty=${lines.isEmpty()}")
                }
                requestOutcome = if (lines.isEmpty()) "EMPTY_RESULT" else "SUCCESS"
                return@withLock lines
            } catch (failure: Exception) {
                if (failure is CancellationException) {
                    val cancellationKind = when (failure) {
                        is OcrRequestCancelledException -> OcrPluginFailureKind.REQUEST_CANCELLED
                        else -> OcrPluginFailureKind.REQUEST_INVALIDATED
                    }
                    requestOutcome = cancellationKind.name
                    if (stateMachine.current() != OcrLifecycleState.OCR_TIMEOUT) {
                        // Cancellation is not a plugin failure; retain a healthy binding.
                        if (activePlugin != null) {
                            transition(OcrLifecycleState.SERVICE_READY, requestId, attempt,
                                activePlugin?.descriptor?.packageName, "OCR_READ_INVALIDATED")
                        } else {
                            transition(OcrLifecycleState.IDLE, requestId, attempt, reason = "OCR_READ_INVALIDATED")
                        }
                    }
                    emitDiagnostic("OCR_CLIENT_READ_INVALIDATED requestId=$requestId;attempt=$attempt;kind=$cancellationKind;nextRequest=false")
                    throw failure
                }
                val typed = if (SystemClock.elapsedRealtime() >= hostDeadlineElapsedMs) {
                    OcrPluginException("OCR 宿主请求期限已到", failureKind = OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT)
                } else failure.asOcrPluginException()
                lastFailure = typed
                val alreadyTimedOut = stateMachine.current() == OcrLifecycleState.OCR_TIMEOUT
                requestOutcome = if (alreadyTimedOut || typed.failureKind.isOcrTimeoutKind())
                    "TIMEOUT_${typed.failureKind.name}" else typed.failureKind.name
                val nextState = typed.failureKind.toLifecycleState()
                if (!alreadyTimedOut) {
                    transition(
                        nextState,
                        requestId,
                        attempt,
                        activePlugin?.descriptor?.packageName,
                        "${typed.failureKind}：${typed.message ?: typed.javaClass.simpleName}",
                    )
                } else {
                    emitDiagnostic("OCR 超时后收到迟到故障：requestId=$requestId;failure=${typed.failureKind};不再重试")
                }
                var reconnectVerified = false
                val failedPlugin = requestPlugin
                val failedProxy = requestProxy
                if (phase == RequestPhase.RECOGNIZE &&
                    typed.failureKind in setOf(OcrPluginFailureKind.BINDER_DIED, OcrPluginFailureKind.SERVICE_DISCONNECTED) &&
                    failedPlugin != null && failedProxy != null &&
                    isActiveRequestGeneration(requestGeneration) &&
                    stateMachine.current() != OcrLifecycleState.OCR_TIMEOUT
                ) {
                    val remainingMs = hostDeadlineElapsedMs - SystemClock.elapsedRealtime()
                    val reconnected = host.awaitVerifiedReconnect(
                        failedPlugin,
                        failedProxy.proxyGeneration,
                        remainingMs,
                        { message -> emitDiagnostic(message, requestId) },
                    )
                    if (reconnected != null &&
                        isActiveRequestGeneration(requestGeneration) &&
                        isActiveBinding(failedPlugin, requestBindingEpoch)
                    ) {
                        rememberVerifiedRecovery(failedPlugin, reconnected, requestId, attempt, requestGeneration)
                        reconnectVerified = true
                    }
                }
                if (!reconnectVerified) releaseBinding()

                if (phase == RequestPhase.RECOGNIZE && typed.failureKind.requiresFreshOcrObservation()) {
                    emitDiagnostic("OCR_CLIENT_ENGINE_CHANNEL_RETIRED requestId=$requestId;attempt=$attempt;" +
                        "failure=${typed.failureKind};nextAction=FRESH_OBSERVATION;replay=false")
                    throw typed
                }
                if (!alreadyTimedOut && isRequestCurrent() && phase == RequestPhase.RECOGNIZE &&
                    attempt < MAX_REQUEST_ATTEMPTS && typed.failureKind.isRetryable()) {
                    emitDiagnostic(
                        "OCR 自动恢复：requestId=$requestId;attempt=$attempt;" +
                            "failure=${typed.failureKind};delayMs=$REQUEST_RETRY_DELAY_MS;重新发现并绑定"
                    )
                    val retryRemainingMs = hostDeadlineElapsedMs - SystemClock.elapsedRealtime()
                    if (retryRemainingMs <= 0L) {
                        throw OcrPluginException("OCR 宿主请求期限已到", failureKind = OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT)
                    }
                    SystemClock.sleep(minOf(REQUEST_RETRY_DELAY_MS.toLong(), retryRemainingMs))
                    requireCurrentRead()
                    continue
                }
                throw typed
            }
        }
        throw lastFailure ?: OcrPluginException("OCR 请求未执行", failureKind = OcrPluginFailureKind.UNKNOWN)
        } finally {
            synchronized(activeRequestLock) {
                if (activeRequestId == requestId) activeRequestId = null
            }
            val requestMs = SystemClock.elapsedRealtime() - requestStartedAt
            emitDiagnostic("OCR_CLIENT_REQUEST_FINISHED requestId=$requestId;attempts=$attemptsUsed;" +
                "outcome=$requestOutcome;durationMs=$requestMs;" +
                "slow=${requestMs >= OcrPerformanceDiagnostics.SLOW_REQUEST_MS};diagnosticOnly=true")
            scheduleIdleUnbind()
            testIdByRequestId.remove(requestId)
        }
    }

    /**
     * Called by the screenshot batch guard when its bounded wait expires. The synchronous AIDL
     * transaction cannot be forcibly interrupted by the caller, but the timed-out connection is
     * retired immediately and no late result is accepted for the completed request.
     */
    fun markTimedOut(reason: String) {
        val timedOutRequestId = synchronized(activeRequestLock) {
            val requestId = activeRequestId
            val current = stateMachine.current()
            if (requestId != null && current in setOf(
                    OcrLifecycleState.DISCOVERING,
                    OcrLifecycleState.BINDING,
                    OcrLifecycleState.SERVICE_READY,
                    OcrLifecycleState.OCR_RUNNING,
                )) {
                activeRequestGeneration++
                transition(
                    OcrLifecycleState.OCR_TIMEOUT,
                    requestId,
                    packageName = activePlugin?.descriptor?.packageName,
                    reason = reason,
                )
                requestId
            } else {
                null
            }
        } ?: return

        // Unbind/release the old service connection so a later request must rediscover and
        // re-validate a fresh plugin connection. This does not promise to abort an in-flight
        // synchronous Binder transaction; the batch admission gate isolates that worker until exit.
        releaseBinding()
        emitDiagnostic("OCR 超时连接已隔离：requestId=$timedOutRequestId;lateResult=discard;workerMayStillBeBlocked=true")
    }

    fun discoverInstalledPlugins(): List<InstalledOcrPlugin> = host.discoverInstalled()

    fun setPluginEnabled(packageName: String, enabled: Boolean) = host.setEnabled(packageName, enabled)

    fun installedPluginVersionCode(packageName: String): Long? = host.installedVersionCode(packageName)

    /** Schedule release after the current session detaches; keep the connection reusable meanwhile. */
    fun releaseWhenIdle() = scheduleIdleUnbind()

    override fun close() {
        synchronized(activeRequestLock) { activeRequestGeneration++ }
        synchronized(lock) {
            idleUnbindRunnable?.let(idleHandler::removeCallbacks)
            idleUnbindRunnable = null
        }
        releaseBinding()
        transition(
            OcrLifecycleState.IDLE,
            requestId = "close-${requestSequence.incrementAndGet()}",
            reason = "OCR 管理器关闭并释放 Binder 连接",
        )
    }

    private fun isActiveRequestGeneration(generation: Long): Boolean =
        synchronized(activeRequestLock) { activeRequestGeneration == generation }

    private fun isActiveBinding(plugin: BoundOcrPlugin, expectedEpoch: Long): Boolean =
        synchronized(lock) { bindingEpoch == expectedEpoch && activePlugin === plugin }

    private fun rememberVerifiedRecovery(
        plugin: BoundOcrPlugin,
        proxy: OcrBinderSnapshot,
        requestId: String,
        attempt: Int,
        requestGeneration: Long? = null,
    ) {
        val recorded = synchronized(lock) {
            if (activePlugin !== plugin || !plugin.isProxyVerified(proxy)) false else {
                pendingRecoveryRegistrationGeneration = proxy.registrationGeneration
                pendingRecoveryProxyGeneration = proxy.proxyGeneration
                true
            }
        }
        if (recorded) {
            emitDiagnostic("OCR_BINDER_RECOVERY requestId=$requestId;attempt=$attempt;stage=BINDER_VERIFIED;" +
                "registrationGeneration=${proxy.registrationGeneration};proxyGeneration=${proxy.proxyGeneration};" +
                "sourceRequestGeneration=${requestGeneration ?: "NONE"};nextAction=FRESH_OCR_REQUEST")
        }
    }

    private fun getOrBindPlugin(
        requestId: String,
        attempt: Int,
        allowActivityWake: () -> Boolean = { false },
        recoveryDeadlineElapsedMs: Long = SystemClock.elapsedRealtime() + OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS,
        requestGeneration: Long? = null,
    ): BoundOcrPlugin {
        // operationLock serializes callers. This short lock owns only the live
        // connection slot, never discovery, PackageManager, ping or Binder waits.
        val (epoch, cached) = synchronized(lock) {
            idleUnbindRunnable?.let(idleHandler::removeCallbacks)
            idleUnbindRunnable = null
            bindingEpoch to activePlugin
        }
        fun retired(): OcrPluginException =
            OcrPluginException("OCR 连接尝试已退休",
                failureKind = if (stateMachine.current() == OcrLifecycleState.OCR_TIMEOUT)
                    OcrPluginFailureKind.OCR_TIMEOUT else OcrPluginFailureKind.SERVICE_DISCONNECTED)
        if (cached != null) {
            var proxy = cached.currentProxy()
            var reconnected = false
            if (proxy == null && cached.isRegistrationCurrent()) {
                val remainingMs = recoveryDeadlineElapsedMs - SystemClock.elapsedRealtime()
                proxy = host.awaitVerifiedReconnect(
                    cached,
                    cached.currentProxyGeneration,
                    remainingMs,
                    { message -> emitDiagnostic(message, requestId) },
                )
                reconnected = proxy != null
            }
            var admissionFailure: OcrPluginFailureKind? = null
            if (proxy == null) {
                admissionFailure = host.cachedBindingFailure(cached)
            } else {
                if (!cached.isProxyVerified(proxy)) {
                    val verificationFailure = host.verifyCurrentProxy(cached, proxy, { message -> emitDiagnostic(message, requestId) })
                    admissionFailure = verificationFailure?.failureKind
                    if (verificationFailure == null) reconnected = true
                }
                if (admissionFailure == null) admissionFailure = host.cachedBindingFailure(cached)
            }
            val valid = proxy != null && admissionFailure == null &&
                cached.isProxyCurrent(proxy) && cached.isProxyVerified(proxy)
            val retained = synchronized(lock) {
                if (bindingEpoch != epoch || activePlugin !== cached ||
                    stateMachine.current() == OcrLifecycleState.OCR_TIMEOUT) throw retired()
                if (!valid) activePlugin = null
                valid
            }
            if (retained) {
                val currentProxy = requireNotNull(proxy)
                if (reconnected) rememberVerifiedRecovery(cached, currentProxy, requestId, attempt, requestGeneration)
                emitDiagnostic("OCR Binder 复用：package=${cached.descriptor.packageName};registrationGeneration=${currentProxy.registrationGeneration};proxyGeneration=${currentProxy.proxyGeneration};verified=true", requestId)
                return cached
            }
            emitDiagnostic("OCR Binder 缓存验证失败：package=${cached.descriptor.packageName};reason=${admissionFailure ?: OcrPluginFailureKind.BINDER_DIED};丢弃旧连接并重新发现", requestId)
            runCatching { cached.close() }
        }
        val selected = host.selectDefault(
            allowActivityWake = { synchronized(lock) { bindingEpoch == epoch } && allowActivityWake() },
            onEvent = { event ->
                // A late discovery callback cannot reset a retired request's timeout state.
                synchronized(activeRequestLock) {
                    synchronized(lock) {
                        if (bindingEpoch == epoch && stateMachine.current() != OcrLifecycleState.OCR_TIMEOUT) {
                            when (event.stage) {
                                OcrPluginHostStage.DISCOVERY_STARTED -> transition(
                                    OcrLifecycleState.DISCOVERING, requestId, attempt, event.packageName,
                                    "第 ${event.attempt} 轮发现 OCR 服务",
                                )
                                OcrPluginHostStage.BIND_STARTED -> transition(
                                    OcrLifecycleState.BINDING, requestId, attempt, event.packageName,
                                    "正在绑定 ${event.componentName ?: "OCR Service"}",
                                )
                                OcrPluginHostStage.BIND_REJECTED -> transition(
                                    OcrLifecycleState.BIND_FAILED, requestId, attempt, event.packageName,
                                    event.detail,
                                )
                                // A host discovery event is evidence, not publication of a current connection.
                                OcrPluginHostStage.PLUGIN_INFO_VERIFIED,
                                OcrPluginHostStage.CANDIDATES_FOUND,
                                OcrPluginHostStage.BIND_CONNECTED,
                                OcrPluginHostStage.WAKE_RESULT -> Unit
                            }
                        }
                    }
                }
                emitDiagnostic(
                        "OCR_HOST[${event.stage}]：attempt=${event.attempt};" +
                            "package=${event.packageName ?: "UNKNOWN"};" +
                            "component=${event.componentName ?: "NONE"};detail=${event.detail}",
                        requestId
                    )
                },
            onDiagnostic = { message -> emitDiagnostic(message, requestId) },
        )
        val admissionFailure = host.cachedBindingFailure(selected)
        val selectedProxy = selected.currentProxy()
        val alive = selectedProxy != null && selected.isProxyCurrent(selectedProxy) &&
            selected.isProxyVerified(selectedProxy)
        val publicationFailure = synchronized(lock) {
            when {
                bindingEpoch != epoch || stateMachine.current() == OcrLifecycleState.OCR_TIMEOUT -> retired()
                admissionFailure != null -> OcrPluginException(
                    "OCR Binder 发布前插件安装或服务验证失败", failureKind = admissionFailure)
                !alive -> OcrPluginException(
                    "OCR Binder 在连接发布前失效", failureKind = OcrPluginFailureKind.BINDER_DIED)
                else -> { activePlugin = selected; null }
            }
        }
        if (publicationFailure != null) {
            runCatching { selected.close() }
            throw publicationFailure
        }
        return selected
    }

    private fun scheduleIdleUnbind() {
        synchronized(lock) {
            idleUnbindRunnable?.let(idleHandler::removeCallbacks)
            val taskRef = AtomicReference<Runnable?>()
            val task = Runnable {
                val previous = synchronized(lock) idleUnbind@{
                    if (idleUnbindRunnable !== taskRef.get()) return@idleUnbind null
                    bindingEpoch++
                    pendingRecoveryRegistrationGeneration = null
                    pendingRecoveryProxyGeneration = null
                    activePlugin.also { activePlugin = null; idleUnbindRunnable = null }
                }
                if (previous != null) {
                    runCatching { previous.close() }
                    emitDiagnostic("OCR Binder 空闲释放：package=${previous.descriptor.packageName};idleMs=$IDLE_UNBIND_DELAY_MS")
                }
            }
            taskRef.set(task)
            idleUnbindRunnable = task
            idleHandler.postDelayed(task, IDLE_UNBIND_DELAY_MS)
        }
    }

    private fun releaseBinding() {
        val previous = synchronized(lock) {
            idleUnbindRunnable?.let(idleHandler::removeCallbacks)
            idleUnbindRunnable = null
            bindingEpoch++
            pendingRecoveryRegistrationGeneration = null
            pendingRecoveryProxyGeneration = null
            activePlugin.also { activePlugin = null }
        }
        runCatching { previous?.close() }
    }

    private fun transition(
        next: OcrLifecycleState,
        requestId: String,
        attempt: Int = 1,
        packageName: String? = null,
        reason: String,
    ) {
        val accepted = stateMachine.transition(next, requestId, attempt, packageName, reason)
        if (!accepted) {
            emitDiagnostic(
                "OCR 状态转换被拒绝：from=${stateMachine.current()};to=$next;" +
                    "requestId=$requestId;attempt=$attempt;reason=$reason"
            )
        }
    }

    private fun emitDiagnostic(message: String, originalRequestId: String? = null) {
        val explicitRequestId = Regex("(?:^|[;； :：])requestId=([A-Za-z0-9_.-]+)(?=$|[;； ])")
            .find(message)?.groupValues?.getOrNull(1)
        // Binding callbacks retain their registration/request context. An unscoped
        // process or idle event must never borrow a newer independent test's identity.
        val requestId = originalRequestId ?: explicitRequestId
        val testId = requestId?.let(testIdByRequestId::get)
        val scopedMessage = if (originalRequestId != null && explicitRequestId != originalRequestId)
            "$message;requestId=$originalRequestId" else message
        val delivered = if (testId == null || scopedMessage.contains("testId=$testId"))
            scopedMessage else "$scopedMessage;testId=$testId"
        if (testId != null) {
            val eventType = Regex("^[A-Z][A-Z0-9_]{1,80}").find(message)?.value ?: "OCR_DIAGNOSTIC"
            val level = when {
                Regex("FAILED|FAILURE|ERROR|TIMEOUT|REJECTED|DROPPED|失效|失败|拒绝").containsMatchIn(message) -> "ERROR"
                Regex("WARN|SLOW|DELAY").containsMatchIn(message) -> "WARN"
                else -> "INFO"
            }
            val attempt = Regex("(?:^|[; ])attempt=(\\d+)").find(message)?.groupValues?.getOrNull(1)?.toIntOrNull()
            runCatching {
                diagnostics.recordOcrTestEvent(testId, requestId, attempt, eventType, level, scopedMessage)
            }
        }
        val source = if (testId == null) diagnosticOrigins.find(requestId) else null
        diagnosticListeners.forEach { listener -> runCatching { listener(source, delivered) } }
    }

    private fun Exception.asOcrPluginException(): OcrPluginException {
        if (this is OcrPluginException) return this
        if (this is DeadObjectException) return OcrPluginException(
            "OCR 插件 Binder 对端进程已死亡：${message ?: javaClass.simpleName}",
            this,
            OcrPluginFailureKind.BINDER_DIED,
        )
        if (this is RemoteException) return OcrPluginException(
            "OCR 插件远程调用结果未知：${message ?: javaClass.simpleName}",
            this,
            OcrPluginFailureKind.REMOTE_CALL_FAILED,
        )
        if (this is SecurityException) return OcrPluginException(
            "OCR 插件调用权限被拒绝：${message ?: javaClass.simpleName}",
            this,
            OcrPluginFailureKind.PERMISSION_DENIED,
        )
        ocrPluginFailureKindFromSignal(this)?.let { kind ->
            return OcrPluginException("OCR 插件返回稳定故障信号：$kind", this, kind)
        }
        if (this is IllegalArgumentException) return OcrPluginException(
            "OCR 输入或传输参数不合法：${message ?: javaClass.simpleName}",
            this,
            OcrPluginFailureKind.OCR_INPUT_INVALID,
        )
        return OcrPluginException(
            "OCR 插件调用结果未知：${message ?: javaClass.simpleName}",
            this,
            OcrPluginFailureKind.UNKNOWN,
        )
    }

    private fun toLineResult(result: OcrResult): OcrLineResult? {
        val text = result.text?.trim().orEmpty()
        if (text.isBlank()) return null
        val quad = result.extras?.getFloatArray(OcrPluginContract.EXTRA_QUAD)
        val points = if (quad != null && quad.size >= 8) {
            (0 until 4).map { index -> quad[index * 2] to quad[index * 2 + 1] }
        } else {
            val bounds = result.bounds ?: Rect()
            listOf(
                bounds.left.toFloat() to bounds.top.toFloat(),
                bounds.right.toFloat() to bounds.top.toFloat(),
                bounds.right.toFloat() to bounds.bottom.toFloat(),
                bounds.left.toFloat() to bounds.bottom.toFloat(),
            )
        }
        return OcrLineResult(text, result.confidence, points)
    }

    private fun createImagePipe(bitmap: Bitmap): EncodedImagePipe {
        require(!bitmap.isRecycled &&
            bitmap.width in 1..OcrPluginContract.MAX_IMAGE_DIMENSION &&
            bitmap.height in 1..OcrPluginContract.MAX_IMAGE_DIMENSION &&
            bitmap.width.toLong() * bitmap.height.toLong() * 4L <= OcrPluginContract.MAX_IMAGE_BYTES &&
            bitmap.allocationByteCount <= OcrPluginContract.MAX_IMAGE_BYTES
        ) { "OCR 图片超出输入预算" }
        // Encode while the calling batch still owns the bitmap. A timed-out pipe
        // writer can never access an image recycled by that batch.
        val encoded = BoundedImageBuffer()
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, encoded)) { "Bitmap.compress 返回失败" }
        val descriptors = ParcelFileDescriptor.createPipe()
        val failure = AtomicReference<Throwable?>(null)
        try {
            val writer = thread(start = true, isDaemon = true, name = "Freedom-OCR-ImagePipe") {
                try {
                    descriptors[1].use { destination ->
                        encoded.writeToPipe(destination)
                    }
                } catch (error: Throwable) {
                    failure.set(error)
                }
            }
            return EncodedImagePipe(descriptors[0], writer, failure)
        } catch (error: Throwable) {
            runCatching { descriptors[0].close() }
            runCatching { descriptors[1].close() }
            throw error
        }
    }

    private class BoundedImageBuffer : ByteArrayOutputStream() {
        override fun write(value: Int) {
            require(size() < OcrPluginContract.MAX_IMAGE_BYTES) { "OCR 编码图片超过大小限制" }
            super.write(value)
        }

        override fun write(bytes: ByteArray, offset: Int, length: Int) {
            require(length >= 0 && length <= OcrPluginContract.MAX_IMAGE_BYTES - size()) {
                "OCR 编码图片超过大小限制"
            }
            super.write(bytes, offset, length)
        }

        // A stalled consumer must not keep a blocking pipe writer alive.
        fun writeToPipe(destination: ParcelFileDescriptor) {
            val fd = destination.fileDescriptor
            Os.fcntlInt(fd, OsConstants.F_SETFL,
                Os.fcntlInt(fd, OsConstants.F_GETFL, 0) or OsConstants.O_NONBLOCK)
            val deadline = SystemClock.elapsedRealtime() + OcrPluginContract.MAX_IMAGE_READ_MS
            var offset = 0
            while (offset < count) {
                check(!Thread.currentThread().isInterrupted) { "OCR 图片传输已取消" }
                val remaining = deadline - SystemClock.elapsedRealtime()
                check(remaining > 0L) { "OCR 图片传输超时" }
                val poll = StructPollfd().apply {
                    this.fd = fd
                    events = OsConstants.POLLOUT.toShort()
                }
                if (Os.poll(arrayOf(poll), minOf(remaining, 100L).toInt()) == 0) continue
                check((poll.revents.toInt() and
                    (OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL)) == 0) {
                    "OCR 图片读取端已关闭"
                }
                try {
                    val written = Os.write(fd, buf, offset, minOf(count - offset, 64 * 1024))
                    check(written > 0) { "OCR 图片传输无进展" }
                    offset += written
                } catch (error: ErrnoException) {
                    if (error.errno != OsConstants.EAGAIN && error.errno != OsConstants.EINTR) throw error
                }
            }
        }
    }

    private class EncodedImagePipe(
        val readEnd: ParcelFileDescriptor,
        private val writer: Thread,
        val failure: AtomicReference<Throwable?>,
    ) {
        fun finish() {
            runCatching { readEnd.close() }
            writer.join(5_000L)
            if (writer.isAlive) {
                writer.interrupt()
                throw OcrPluginException("OCR 图片传输线程未能及时结束", failureKind = OcrPluginFailureKind.IMAGE_TRANSFER_FAILED)
            }
        }
    }

    private enum class RequestPhase { BIND, RECOGNIZE }

    companion object {
        private const val IDLE_UNBIND_DELAY_MS = 5 * 60_000L
        private const val REQUEST_RETRY_DELAY_MS = 500L
        private const val MAX_REQUEST_ATTEMPTS = 2
        private val sharedLock = Any()
        @Volatile private var sharedInstance: OcrManager? = null
        private val startupPreflightStarted = AtomicBoolean(false)

        /** Process-wide manager shared by startup preflight and the Momo OCR processor. */
        fun shared(context: android.content.Context): OcrManager {
            sharedInstance?.let { return it }
            return synchronized(sharedLock) {
                sharedInstance ?: OcrManager(context.applicationContext).also { sharedInstance = it }
            }
        }

        /** Starts one non-blocking process-start warm-up; task execution never depends on it. */
        fun startBackgroundPreflight(context: android.content.Context) {
            if (!startupPreflightStarted.compareAndSet(false, true)) return
            val manager = shared(context.applicationContext)
            Thread({
                // Startup warm-up is opportunistic; the task-level precheck owns recovery and
                // will emit diagnostics through the normal active-run listener.
                runCatching { manager.preflight() }
            }, "Freedom-OCR-Background-Preflight").apply {
                isDaemon = true
                start()
            }
        }
    }
}
