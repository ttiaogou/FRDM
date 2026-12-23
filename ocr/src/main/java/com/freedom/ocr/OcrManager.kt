package com.freedom.ocr

import com.freedom.runtimelog.RuntimeLog


import android.app.Activity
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
import com.freedom.ocr.api.OcrOptions
import com.freedom.ocr.api.OcrPluginContract
import com.freedom.ocr.api.OcrResult
import com.freedom.ocr.api.PaddleOcrOptionExtraKeys
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/** One line-level OCR observation returned by an installed OCR engine plugin. */
data class OcrLineResult(
    val text: String,
    val confidence: Float,
    val points: List<Pair<Float, Float>>,
)

/** Exact typed Binder signals; never infer failure categories from arbitrary exception text. */
internal fun ocrPluginFailureKindFromRemoteSignal(message: String?): OcrPluginFailureKind? =
    OcrPluginFailureKind.BUSY_DEFERRED.takeIf {
        message?.trimEnd()?.endsWith(OcrPluginContract.REQUEST_BUSY_SIGNAL) == true
    }

internal fun ocrPluginFailureKindFromSignal(failure: Exception): OcrPluginFailureKind? {
    if (failure is RemoteException) {
        // Binder marshals the service's IllegalStateException with its remote stack-frame text.
        return ocrPluginFailureKindFromRemoteSignal(failure.message)
    }
    val message = (failure as? IllegalStateException)?.message ?: return null
    return when (message) {
        OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL -> OcrPluginFailureKind.OCR_TIMEOUT
        OcrPluginContract.INFERENCE_TOTAL_TIMEOUT_SIGNAL -> OcrPluginFailureKind.OCR_TOTAL_BUDGET_EXHAUSTED
        OcrPluginContract.INFERENCE_NO_PROGRESS_SIGNAL -> OcrPluginFailureKind.OCR_NO_PROGRESS
        OcrPluginContract.HOST_REQUEST_TIMEOUT_SIGNAL -> OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT
        OcrPluginContract.NATIVE_EXIT_TIMEOUT_SIGNAL -> OcrPluginFailureKind.OCR_NATIVE_EXIT_TIMEOUT
        OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL -> OcrPluginFailureKind.OCR_CLEANUP_FAILED
        OcrPluginContract.COLD_LOAD_TIMEOUT_SIGNAL -> OcrPluginFailureKind.OCR_COLD_LOAD_TIMEOUT
        OcrPluginContract.WATCHDOG_FAILURE_SIGNAL -> OcrPluginFailureKind.OCR_WATCHDOG_FAILED
        OcrPluginContract.INPUT_INVALID_SIGNAL -> OcrPluginFailureKind.OCR_INPUT_INVALID
        OcrPluginContract.REQUEST_BUSY_SIGNAL -> OcrPluginFailureKind.BUSY_DEFERRED
        else -> null
    }
}

private fun Exception.asOcrPluginException(): OcrPluginException {
    if (this is OcrPluginException) return this
    if (this is DeadObjectException) return OcrPluginException(
        "OCR 插件 Binder 对端进程已死亡：${message ?: javaClass.simpleName}",
        this,
        OcrPluginFailureKind.BINDER_DIED,
    )
    ocrPluginFailureKindFromSignal(this)?.let { kind ->
        return OcrPluginException("OCR 插件返回稳定运行信号：$kind", this, kind)
    }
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

/** Cancellation of a caller never changes an actual physical failure into a healthy reply. */
internal fun ocrPhysicalFailureAfterCancellation(failure: Exception): OcrPluginFailureKind? =
    if (failure is CancellationException || failure is InterruptedException) null
    else failure.asOcrPluginException().failureKind.takeUnless {
        it == OcrPluginFailureKind.REQUEST_CANCELLED || it == OcrPluginFailureKind.REQUEST_INVALIDATED
    }

/** Shared host-side input contract for recognition and the FD writer's final boundary check. */
internal fun isOcrImageWithinBudget(
    width: Int,
    height: Int,
    allocationByteCount: Int,
    isRecycled: Boolean,
): Boolean =
    !isRecycled &&
        width in 1..OcrPluginContract.MAX_IMAGE_DIMENSION &&
        height in 1..OcrPluginContract.MAX_IMAGE_DIMENSION &&
        width.toLong() * height.toLong() * 4L <= OcrPluginContract.MAX_IMAGE_BYTES &&
        allocationByteCount.toLong() in 0L..OcrPluginContract.MAX_IMAGE_BYTES

internal fun isOcrRecognitionOptionsSupported(
    cpuThreadNum: Int,
    detLongSize: Int,
    scoreThreshold: Float
): Boolean =
    cpuThreadNum in 1..8 &&
        detLongSize in 1..OcrPluginContract.MAX_IMAGE_DIMENSION &&
        scoreThreshold.isFinite() &&
        scoreThreshold in 0f..1f

/** Single-use recognition identity. Cancellation before admission cannot retire another request. */
class OcrRequestCancellation {
    private val state = AtomicInteger(0) // 0: new; 1: claimed; 2: cancelled
    internal val isCancelled: Boolean get() = state.get() == 2
    private val cancelled = CompletableFuture<Unit>()
    internal fun wakeOnCancellation(): CompletableFuture<Unit> = cancelled

    internal fun claim() {
        if (!state.compareAndSet(0, 1)) {
            if (isCancelled) throw OcrRequestCancelledException()
            throw IllegalArgumentException("OCR cancellation token already used")
        }
    }

    internal fun cancel(): Boolean {
        val claimed = state.getAndSet(2) == 1
        cancelled.complete(Unit)
        return claimed
    }

    internal fun cancelAgainst(active: OcrRequestCancellation?): Boolean = cancel() && active === this
}

/** The existing serial operation slot is transferable to its physical request owner.
 * No queued recognition, no release on a caller timeout, and no Future.cancel on IPC. */
internal class OcrOperationGate {
    private val permit = Semaphore(1, true)

    fun acquire(waitMs: Long): Boolean = permit.tryAcquire(waitMs, TimeUnit.MILLISECONDS)

    fun release() = permit.release()

    /** The caller transfers its acquired slot only if thread startup succeeds. */
    fun <T> launchOwned(block: () -> T): CompletableFuture<T> {
        val completion = CompletableFuture<T>()
        thread(start = true, isDaemon = true, name = "Freedom-OCR-PhysicalRequest") {
            val result = runCatching(block)
            release()
            result.fold({ completion.complete(it) }, { completion.completeExceptionally(it) })
        }
        return completion
    }
}

private fun requireOcrCallerCurrent(
    cancellation: OcrRequestCancellation,
    deadlineElapsedMs: Long,
    nowElapsedMs: () -> Long
) {
    if (Thread.currentThread().isInterrupted) cancellation.cancel()
    if (cancellation.isCancelled) throw OcrRequestCancelledException()
    if (nowElapsedMs() >= deadlineElapsedMs) {
        throw OcrPluginException("OCR 宿主请求期限已到", failureKind = OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT)
    }
}

/** A handshake has its own physical slot but shares the same wait and lease-transfer contract. */
internal fun <T> OcrOperationGate.awaitHandshake(
    deadlineElapsedMs: Long,
    nowElapsedMs: () -> Long,
    acquireLease: () -> Closeable?,
    call: () -> T,
): T {
    val cancellation = OcrRequestCancellation().apply { claim() }
    requireOcrCallerCurrent(cancellation, deadlineElapsedMs, nowElapsedMs)
    try {
        if (!acquire(0L)) {
            throw OcrPluginException("OCR 物理握手仍在执行", failureKind = OcrPluginFailureKind.BUSY_DEFERRED)
        }
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        throw OcrRequestCancelledException()
    }
    var lease: Closeable? = null
    var transferred = false
    try {
        requireOcrCallerCurrent(cancellation, deadlineElapsedMs, nowElapsedMs)
        val physicalLease = acquireLease()
            ?: throw OcrPluginException("OCR 握手代理已退休", failureKind = OcrPluginFailureKind.BINDER_DIED)
        lease = physicalLease
        val physical = launchOwned {
            physicalLease.use {
                requireOcrCallerCurrent(cancellation, deadlineElapsedMs, nowElapsedMs)
                call()
            }
        }
        transferred = true
        return awaitOcrOperation(physical, cancellation, deadlineElapsedMs, nowElapsedMs)
    } finally {
        if (!transferred) {
            try { lease?.close() } finally { release() }
        }
    }
}

/** Caller completion is independent of the physical worker and never retires its slot. */
internal fun <T> awaitOcrOperation(
    physical: CompletableFuture<T>,
    cancellation: OcrRequestCancellation,
    deadlineElapsedMs: Long,
    nowElapsedMs: () -> Long
): T {
    try {
        requireOcrCallerCurrent(cancellation, deadlineElapsedMs, nowElapsedMs)
        val remaining = (deadlineElapsedMs - nowElapsedMs()).coerceAtLeast(0L)
        CompletableFuture.anyOf(physical, cancellation.wakeOnCancellation()).get(remaining, TimeUnit.MILLISECONDS)
        requireOcrCallerCurrent(cancellation, deadlineElapsedMs, nowElapsedMs)
        return physical.get()
    } catch (_: InterruptedException) {
        cancellation.cancel()
        Thread.currentThread().interrupt()
        throw OcrRequestCancelledException()
    } catch (_: TimeoutException) {
        requireOcrCallerCurrent(cancellation, deadlineElapsedMs, nowElapsedMs)
        throw OcrPluginException("OCR 宿主请求期限已到", failureKind = OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT)
    } catch (failure: ExecutionException) {
        requireOcrCallerCurrent(cancellation, deadlineElapsedMs, nowElapsedMs)
        throw (failure.cause ?: failure)
    }
}

/**
 * Freedom's sole OCR entry point and owner of the process-wide plugin Binder connection.
 */
/** Recognition callers never obtain plugin discovery, configuration or binding control. */
interface OcrRecognition {
    fun recognize(
        bitmap: Bitmap,
        requestedOptions: OcrOptions? = null,
        requestDeadlineElapsedMs: Long? = null,
        cancellation: OcrRequestCancellation? = null,
    ): List<OcrLineResult>
}

/** User-directed management reads system package facts and the connection owner's read-only status. */
interface OcrManagement : OcrRecognition {
    fun cancelRequest(cancellation: OcrRequestCancellation)

    fun preflight(): InstalledOcrPlugin

    fun installedPluginVersionCode(packageName: String): Long?

    fun canUninstallPlugin(packageName: String): Boolean

    /** Read the live connection owner's state; never creates or probes a connection. */
    fun connectionStatus(): OcrConnectionStatus

    /** Page-lifetime invalidation only; read connectionStatus() on a worker for current facts. */
    fun observeConnectionChanges(listener: () -> Unit): Closeable
}

class OcrManager private constructor(
    context: android.content.Context,
) : Closeable, OcrManagement {
    private val host = OcrPluginHost(context.applicationContext)
    private val lock = Any()

    // Existing connection owner: retirement revokes all in-flight publication attempts.
    private var bindingEpoch = 0L
    private var connectionOperationId: String? = null
    private var connectionOperationEpoch = -1L
    private var connectionRecoveryThread: Thread? = null
    private var managerClosed = false
    // Only the connection owner records a failed establishment/recovery, never an OCR result.
    private var connectionFailed = false
    private val activeRequestLock = Any()
    private var activeRequestGeneration = 0L
    private var activeCancellation: OcrRequestCancellation? = null

    /** Serializes startup preflight and OCR requests so one request cannot invalidate another's state. */
    private val operationGate = OcrOperationGate()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var connectionListener: (() -> Unit)? = null
    private val connectionChanged = Runnable {
        val listener = synchronized(lock) { connectionListener }
        listener?.invoke()
    }

    override fun observeConnectionChanges(listener: () -> Unit): Closeable {
        synchronized(lock) { connectionListener = listener }
        return Closeable {
            synchronized(lock) {
                if (connectionListener === listener) {
                    connectionListener = null
                    mainHandler.removeCallbacks(connectionChanged)
                }
            }
        }
    }

    /** Caller holds lock. Coalesce UI invalidations, never run a UI callback on a connection worker. */
    private fun notifyConnectionChangedLocked() {
        if (connectionListener == null) return
        mainHandler.removeCallbacks(connectionChanged)
        mainHandler.post(connectionChanged)
    }
    private var backgroundPreflightStarted = false
    private var backgroundPreflightThread: Thread? = null
    private val requestSequence = AtomicLong(0L)


    @Volatile
    private var activePlugin: BoundOcrPlugin? = null

    @Volatile
    private var activeRequestId: String? = null

    /** Once per process, at first foreground startup; does not grant business admission. */
fun startBackgroundPreflight(activity: Activity) {
        synchronized(lock) {
            if (backgroundPreflightStarted) return
            backgroundPreflightStarted = true
            try {
                host.activateStartupPlugin(activity)
            } catch (failure: Exception) {
                val kind = failure.asOcrPluginException().failureKind
                if (kind != OcrPluginFailureKind.REQUEST_CANCELLED && activePlugin == null && connectionOperationId == null) {
                    connectionFailed = true
                    notifyConnectionChangedLocked()
                }
                return
            }
            val worker = Thread({
                try {
                    runCatching { preflight() }
                } finally {
                    synchronized(lock) {
                        if (backgroundPreflightThread === Thread.currentThread()) {
                            backgroundPreflightThread = null
                        }
                    }
                }
            }, "Freedom-OCR-Background-Preflight").apply {
                isDaemon = true
            }
            backgroundPreflightThread = worker
            worker.start()
        }
    }

    /**
     * Performs a real Binder + PluginInfo handshake and retains that exact connection for OCR.
     * Must be called from a worker thread; the Android ServiceConnection callback is delivered on
     * the main thread and this method waits for it.
     */
override fun preflight(): InstalledOcrPlugin {
        val startup = synchronized(lock) { backgroundPreflightThread === Thread.currentThread() }
        val deadline = SystemClock.elapsedRealtime() + OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS
        try {
            if (!operationGate.acquire((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L))) {
                throw OcrPluginException("OCR 物理操作仍在执行", failureKind = OcrPluginFailureKind.BUSY_DEFERRED)
            }
        } catch (failure: Exception) {
            if (failure is InterruptedException) Thread.currentThread().interrupt()
            throw failure
        }
        try {
            if (startup) {
                try {
                    Thread.sleep(400L)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw OcrRequestCancelledException()
                }
            }
            val plugin = getOrBindPlugin(recoveryDeadlineElapsedMs = deadline) {
                if (Thread.currentThread().isInterrupted) throw OcrRequestCancelledException()
                if (SystemClock.elapsedRealtime() >= deadline) {
                    throw OcrPluginException("OCR 预检期限已到", failureKind = OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT)
                }
            }
            synchronized(lock) {
                val proxy = plugin.currentProxy()
                if (activePlugin !== plugin || proxy == null || !plugin.isProxyVerified(proxy)) {
                    throw OcrPluginException("OCR 预检连接已失效", failureKind = OcrPluginFailureKind.SERVICE_DISCONNECTED)
                }
            }
            return plugin.descriptor
        } catch (failure: Exception) {
            throw failure.asOcrPluginException()
        } finally {
            operationGate.release()
        }
    }

    /**
     * Synchronous recognition result for callers, with an independently bounded wait.
     * The physical request owns detached encoded pixels, the original serial slot and
     * the Binder lease until its actual exit; cancellation does not free them early.
     */
override fun recognize(
        bitmap: Bitmap,
        requestedOptions: OcrOptions?,
        requestDeadlineElapsedMs: Long?,
        cancellation: OcrRequestCancellation?,
    ): List<OcrLineResult> {
        val receivedAt = SystemClock.elapsedRealtime()
        val hostDeadlineElapsedMs = minOf(
            requestDeadlineElapsedMs ?: (receivedAt + OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS),
            receivedAt + OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS
        )
        val requestId = "ocr-${requestSequence.incrementAndGet()}"
        val token = cancellation ?: OcrRequestCancellation()
        var ownsSlot = false
        var evidenceImage: BoundedImageBuffer? = null
        try {
            token.claim()
            requireOcrCallerCurrent(token, hostDeadlineElapsedMs, SystemClock::elapsedRealtime)
            if (!operationGate.acquire(0L)) {
                throw OcrPluginException("OCR 物理请求仍在执行", failureKind = OcrPluginFailureKind.BUSY_DEFERRED)
            }
            ownsSlot = true
            requireOcrCallerCurrent(token, hostDeadlineElapsedMs, SystemClock::elapsedRealtime)
            if (!isOcrImageWithinBudget(bitmap.width, bitmap.height, bitmap.allocationByteCount, bitmap.isRecycled)) {
                throw OcrPluginException("OCR 输入图片无效或超出传输预算", failureKind = OcrPluginFailureKind.OCR_INPUT_INVALID)
            }
            val cpuThreadNum = requestedOptions?.cpuThreadNum?.takeIf { it > 0 } ?: 2
            val detLongSize = requestedOptions?.detLongSize?.takeIf { it > 0 } ?: maxOf(bitmap.width, bitmap.height)
            val scoreThreshold = requestedOptions?.scoreThreshold ?: 0f
            if (!isOcrRecognitionOptionsSupported(cpuThreadNum, detLongSize, scoreThreshold)) {
                throw OcrPluginException("OCR 识别参数超出支持范围", failureKind = OcrPluginFailureKind.OCR_INPUT_INVALID)
            }
            val options = OcrOptions().apply {
                this.cpuThreadNum = cpuThreadNum
                this.useSlim = requestedOptions?.useSlim ?: false
                this.useOpenCL = requestedOptions?.useOpenCL ?: false
                this.detLongSize = detLongSize
                this.scoreThreshold = scoreThreshold
                this.extras = Bundle().apply {
                    putString(PaddleOcrOptionExtraKeys.IMAGE_FORMAT, "png")
                    putInt(PaddleOcrOptionExtraKeys.IMAGE_QUALITY, 100)
                    putString(OcrPluginContract.EXTRA_HOST_REQUEST_ID, requestId)
                    putLong(OcrPluginContract.EXTRA_HOST_REQUEST_DEADLINE_ELAPSED_MS, hostDeadlineElapsedMs)
                }
            }
            val encoded = try {
                BoundedImageBuffer().also {
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "Bitmap.compress 返回失败" }
                }
            } catch (failure: Exception) {
                throw OcrPluginException("创建 OCR 图片传输数据失败", failure, OcrPluginFailureKind.IMAGE_TRANSFER_FAILED)
            }
            evidenceImage = encoded
            requireOcrCallerCurrent(token, hostDeadlineElapsedMs, SystemClock::elapsedRealtime)
            val physical = operationGate.launchOwned {
                recognizeOwned(encoded, options, requestId, hostDeadlineElapsedMs, token)
            }
            ownsSlot = false
            val lines = awaitOcrOperation(physical, token, hostDeadlineElapsedMs, SystemClock::elapsedRealtime)
            runCatching { encoded.recordResult(requestId, lines) }
            return lines
        } catch (failure: Exception) {
            if (failure is InterruptedException) {
                token.cancel()
                Thread.currentThread().interrupt()
                throw OcrRequestCancelledException()
            }
            val kind = (failure as? OcrPluginException)?.failureKind
            if (failure !is CancellationException && kind !in setOf(OcrPluginFailureKind.REQUEST_CANCELLED, OcrPluginFailureKind.REQUEST_INVALIDATED, OcrPluginFailureKind.BUSY_DEFERRED)) {
                if (ownsSlot) {
                    operationGate.release()
                    ownsSlot = false
                }
                val reason = "${kind ?: failure.javaClass.simpleName}"
                val image = evidenceImage
                if (image == null) RuntimeLog.fault("OCR", "识别结果", reason)
                else runCatching { image.recordFailure(requestId, reason) }
            }
            throw failure
        } finally {
            if (ownsSlot) operationGate.release()
        }
    }

private fun recognizeOwned(
        encoded: BoundedImageBuffer,
        options: OcrOptions,
        requestId: String,
        hostDeadlineElapsedMs: Long,
        cancellation: OcrRequestCancellation,
    ): List<OcrLineResult> {
        var requestGeneration = -1L
        fun requireCurrentRead() {
            if (cancellation.isCancelled || Thread.currentThread().isInterrupted) throw OcrRequestCancelledException()
            if (requestGeneration >= 0L && !isActiveRequestGeneration(requestGeneration)) {
                throw OcrRequestInvalidatedException()
            }
            if (SystemClock.elapsedRealtime() >= hostDeadlineElapsedMs) {
                throw OcrPluginException("OCR 宿主请求期限已到", failureKind = OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT)
            }
        }
        try {
            requireCurrentRead()
            requestGeneration = synchronized(activeRequestLock) {
                activeRequestGeneration++
                activeRequestId = requestId
                activeCancellation = cancellation
                activeRequestGeneration
            }
            var phase = RequestPhase.BIND
            var requestPlugin: BoundOcrPlugin? = null
            var requestProxy: OcrBinderSnapshot? = null
            var requestBindingEpoch = -1L
            try {
                requireCurrentRead()
                val plugin = getOrBindPlugin(
                    recoveryDeadlineElapsedMs = hostDeadlineElapsedMs,
                    requestGeneration = requestGeneration,
                    checkCurrent = ::requireCurrentRead,
                )
                requestPlugin = plugin
                requestBindingEpoch = synchronized(lock) { bindingEpoch }
                requireCurrentRead()
                phase = RequestPhase.RECOGNIZE
                synchronized(activeRequestLock) {
                    if (cancellation.isCancelled) throw OcrRequestCancelledException()
                    if (!isActiveRequestGeneration(requestGeneration) || !isActiveBinding(plugin, requestBindingEpoch)) {
                        throw OcrRequestInvalidatedException()
                    }
                }

                val callProxy = plugin.currentProxy()
                if (callProxy == null || !plugin.isProxyVerified(callProxy)) {
                    throw OcrPluginException("OCR Binder 代理尚未验证或已退休", failureKind = OcrPluginFailureKind.BINDER_DIED)
                }
                requestProxy = callProxy
                val transfer = try {
                    createImagePipe(encoded)
                } catch (failure: Exception) {
                    throw OcrPluginException(
                        "创建 OCR 图片传输管道失败：${failure.message ?: failure.javaClass.simpleName}",
                        failure,
                        OcrPluginFailureKind.IMAGE_TRANSFER_FAILED,
                    )
                }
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
                var detectFailure: Throwable? = null
                val result = try {
                    requireCurrentRead()
                    val reply = callProxy.service.detect(transfer.readEnd, options)
                    reply.also {
                        requireCurrentRead()
                        if (!plugin.isProxyCurrent(callProxy) || !isActiveBinding(plugin, requestBindingEpoch)) {
                            throw OcrPluginException("OCR 响应来自已退休 Binder 代理", failureKind = OcrPluginFailureKind.BINDER_DIED)
                        }
                    }
                } catch (failure: Throwable) {
                    detectFailure = failure
                    throw failure
                } finally {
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
                val completedProxy = requestProxy ?: throw OcrPluginException(
                    "OCR 请求完成时缺少经过验证的 Binder 代理",
                    failureKind = OcrPluginFailureKind.BINDER_DIED,
                )
                if (requestPlugin !== plugin || !plugin.isProxyCurrent(completedProxy) ||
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
                requireCurrentRead()
                val lines = result.mapNotNull(::toLineResult)
                requireCurrentRead()
                val resultAccepted = synchronized(activeRequestLock) {
                    !cancellation.isCancelled && activeRequestGeneration == requestGeneration &&
                        activeRequestId == requestId && SystemClock.elapsedRealtime() < hostDeadlineElapsedMs &&
                        plugin.isProxyCurrent(callProxy) && isActiveBinding(plugin, requestBindingEpoch)
                }
                if (!resultAccepted) {
                    requireCurrentRead()
                    throw CancellationException("OCR_RESULT_GENERATION_RETIRED")
                }
                return lines
            } catch (caught: Exception) {
                val failure = when {
                    cancellation.isCancelled || Thread.currentThread().isInterrupted -> OcrRequestCancelledException()
                    !isActiveRequestGeneration(requestGeneration) -> OcrRequestInvalidatedException()
                    else -> caught
                }
                if (failure is CancellationException) {
                    val physicalFailure = ocrPhysicalFailureAfterCancellation(caught)
                    synchronized(activeRequestLock) {
                        if (activeRequestGeneration == requestGeneration && activeRequestId == requestId &&
                            physicalFailure != null
                        ) {
                            recoverLostRequestProxy(requestPlugin, requestBindingEpoch, requestProxy)
                        }
                    }
                    throw failure
                }
                val typed = if (SystemClock.elapsedRealtime() >= hostDeadlineElapsedMs &&
                    ocrPluginFailureKindFromSignal(failure) == null
                ) {
                    OcrPluginException("OCR 宿主请求期限已到", failureKind = OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT)
                } else failure.asOcrPluginException()
                if (phase == RequestPhase.RECOGNIZE && typed.failureKind.isRetryableOcrConnectionBindFailure()) {
                    recoverLostRequestProxy(requestPlugin, requestBindingEpoch, requestProxy)
                }
                throw typed
            }
        } finally {
            synchronized(activeRequestLock) {
                if (activeRequestId == requestId) {
                    activeRequestId = null
                    activeCancellation = null
                }
            }
        }
    }

    /**
     * Cancel only this recognition identity. A queued or completed request cannot retire another
     * caller's Binder. The existing physical operation slot and call lease remain held until exit.
     */
    override fun cancelRequest(cancellation: OcrRequestCancellation) {
        synchronized(activeRequestLock) {
            if (!cancellation.cancelAgainst(activeCancellation)) return
            activeRequestGeneration++
        }
    }

    override fun installedPluginVersionCode(packageName: String): Long? = host.installedVersionCode(packageName)

    override fun canUninstallPlugin(packageName: String): Boolean = host.canUninstall(packageName)

    override fun connectionStatus(): OcrConnectionStatus {
        val currentPlugin = synchronized(lock) { activePlugin }
        val proxy = currentPlugin?.currentProxy()
        val healthy = currentPlugin != null && proxy != null && currentPlugin.isConnectionCurrent() &&
            currentPlugin.isProxyCurrent(proxy) && currentPlugin.isProxyVerified(proxy) &&
            host.cachedBindingFailure(currentPlugin) == null
        return synchronized(lock) {
            ocrConnectionStatusFromFacts(
                closed = managerClosed,
                operationActive = connectionOperationId != null,
                recoveryActive = connectionRecoveryThread != null,
                hasBinding = activePlugin != null,
                bindingHealthy = healthy && activePlugin === currentPlugin,
                connectionFailed = connectionFailed,
            )
        }
    }

    override fun close() {
        synchronized(activeRequestLock) { activeRequestGeneration++ }
        val previous = synchronized(lock) {
            managerClosed = true
            backgroundPreflightStarted = true
            backgroundPreflightThread?.interrupt()
            retireBindingLocked()
        }
        runCatching { previous?.close() }
    }

    private fun isActiveRequestGeneration(generation: Long): Boolean =
        synchronized(activeRequestLock) { activeRequestGeneration == generation }

    private fun isActiveBinding(
        plugin: BoundOcrPlugin,
        expectedEpoch: Long
    ): Boolean = synchronized(lock) { bindingEpoch == expectedEpoch && activePlugin === plugin }

    private fun installConnectionLossListener(plugin: BoundOcrPlugin, expectedEpoch: Long) {
        plugin.setConnectionLostListener { failure, lostProxyGeneration ->
            requestConnectionRecovery(plugin, expectedEpoch, failure, lostProxyGeneration)
        }
    }

    /** A request can report loss of its own proxy, not a later proxy or a native failure as a connection failure. */
    private fun recoverLostRequestProxy(plugin: BoundOcrPlugin?, epoch: Long, proxy: OcrBinderSnapshot?) {
        if (plugin == null || proxy == null) return
        // Once the proxy generation advances, the binding's own loss callback owns recovery.
        if (plugin.currentProxyGeneration != proxy.proxyGeneration || plugin.currentProxy() != null) return
        requestConnectionRecovery(plugin, epoch, OcrPluginFailureKind.BINDER_DIED, proxy.proxyGeneration)
    }

    private fun requestConnectionRecovery(
        plugin: BoundOcrPlugin,
        expectedEpoch: Long,
        failure: OcrPluginFailureKind,
        previousProxyGeneration: Long,
    ) {
        if (!failure.isRetryableOcrConnectionBindFailure()) {
            val retired = synchronized(lock) {
                if (managerClosed || bindingEpoch != expectedEpoch || activePlugin !== plugin ||
                    connectionOperationId != null || !plugin.isConnectionGenerationCurrent(previousProxyGeneration)) return
                connectionFailed = true
                retireBindingLocked()
            }
            runCatching { retired?.close() }
            return
        }
        val recoveryId = "ocr-recovery-${requestSequence.incrementAndGet()}"
        val worker = synchronized(lock) {
            if (managerClosed || bindingEpoch != expectedEpoch || activePlugin !== plugin ||
                connectionOperationId != null || !plugin.isConnectionGenerationCurrent(previousProxyGeneration)) {
                return
            }
            connectionOperationId = recoveryId
            connectionOperationEpoch = expectedEpoch
            Thread({ recoverConnection(plugin, expectedEpoch, recoveryId, previousProxyGeneration) }, "Freedom-OCR-Connection-Recovery").apply {
                isDaemon = true
                connectionRecoveryThread = this
            }.also { notifyConnectionChangedLocked() }
        }
        if (!isCurrentConnectionRecovery(recoveryId, expectedEpoch)) return
        worker.start()
    }

    private fun isCurrentConnectionRecovery(recoveryId: String, expectedEpoch: Long): Boolean =
        synchronized(lock) {
            !managerClosed && connectionOperationId == recoveryId &&
                connectionOperationEpoch == expectedEpoch && bindingEpoch == expectedEpoch
        }

    private fun recoverConnection(
        previous: BoundOcrPlugin,
        initialEpoch: Long,
        recoveryId: String,
        previousProxyGeneration: Long,
    ) {
        val deadline = SystemClock.elapsedRealtime() + OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS
        var epoch = initialEpoch
        try {
            if (previous.isRegistrationCurrent()) {
                val reconnected = host.awaitVerifiedReconnect(previous, previousProxyGeneration, deadline)
                if (reconnected != null && isCurrentConnectionRecovery(recoveryId, epoch) &&
                    isActiveBinding(previous, epoch) && host.cachedBindingFailure(previous) == null &&
                    previous.isProxyVerified(reconnected)
                ) {
                    requireCurrentConnectionRecovery(recoveryId, epoch, deadline)
                    return
                }
            }
            val retired = synchronized(lock) {
                if (managerClosed || connectionOperationId != recoveryId || bindingEpoch != epoch || activePlugin !== previous) {
                    throw OcrRequestInvalidatedException()
                }
                val old = retireBindingLocked(invalidateRecovery = false)
                epoch = bindingEpoch
                connectionOperationEpoch = epoch
                old
            }
            runCatching { retired?.close() }
            requireCurrentConnectionRecovery(recoveryId, epoch, deadline)
            bindAndPublishPlugin(
                recoveryId, epoch, deadline,
                checkCurrent = { requireCurrentConnectionRecovery(recoveryId, epoch, deadline) },
            )
        } catch (_: Exception) {
            val retired = synchronized(lock) {
                if (managerClosed || connectionOperationId != recoveryId || connectionOperationEpoch != bindingEpoch) return
                connectionFailed = true
                retireBindingLocked()
            }
            runCatching { retired?.close() }
        } finally {
            val connectionToWatch = synchronized(lock) {
                if (connectionOperationId == recoveryId) {
                    connectionOperationId = null
                    connectionOperationEpoch = -1L
                    if (connectionRecoveryThread === Thread.currentThread()) connectionRecoveryThread = null
                    notifyConnectionChangedLocked()
                    activePlugin?.let { it to bindingEpoch }
                } else null
            }
            connectionToWatch?.let { (plugin, epoch) -> installConnectionLossListener(plugin, epoch) }
        }
    }

    /** The sole bind, validation, publication and failed-publication retirement path. */
    private fun bindAndPublishPlugin(
        operationId: String,
        expectedEpoch: Long,
        deadlineElapsedMs: Long,
        checkCurrent: () -> Unit,
    ): BoundOcrPlugin {
        val selected = host.bindPlugin(deadlineElapsedMs = deadlineElapsedMs, checkCurrent = checkCurrent)
        val admissionFailure = try {
            checkCurrent()
            host.cachedBindingFailure(selected)
        } catch (failure: Throwable) {
            selected.close()
            throw failure
        }
        val proxy = selected.currentProxy()
        val publicationFailure = synchronized(lock) {
            when {
                managerClosed || connectionOperationId != operationId ||
                    connectionOperationEpoch != expectedEpoch || bindingEpoch != expectedEpoch -> OcrRequestInvalidatedException()
                SystemClock.elapsedRealtime() >= deadlineElapsedMs ->
                    OcrPluginException("OCR 连接发布期限已到", failureKind = OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT)
                admissionFailure != null -> OcrPluginException("OCR 连接发布前验证失败", failureKind = admissionFailure)
                proxy == null || !selected.isProxyCurrent(proxy) || !selected.isProxyVerified(proxy) ->
                    OcrPluginException("OCR Binder 尚未完成身份核验", failureKind = OcrPluginFailureKind.BINDER_DIED)
                else -> {
                    activePlugin = selected
                    connectionFailed = false
                    null
                }
            }
        }
        if (publicationFailure != null) {
            selected.close()
            throw publicationFailure
        }
        if (!isActiveBinding(selected, expectedEpoch) || selected.currentProxy()?.let {
                selected.isProxyCurrent(it) && selected.isProxyVerified(it)
            } != true
        ) {
            val retired = synchronized(lock) {
                if (connectionOperationId == operationId && bindingEpoch == expectedEpoch && activePlugin === selected) {
                    retireBindingLocked(invalidateRecovery = false).also { connectionOperationEpoch = bindingEpoch }
                } else null
            }
            runCatching { retired?.close() }
            throw OcrPluginException("OCR 连接在发布后立即失效", failureKind = OcrPluginFailureKind.BINDER_DIED)
        }
        return selected
    }

    private fun requireCurrentConnectionRecovery(recoveryId: String, expectedEpoch: Long, deadline: Long) {
        if (!isCurrentConnectionRecovery(recoveryId, expectedEpoch)) throw OcrRequestInvalidatedException()
        if (Thread.currentThread().isInterrupted) throw OcrRequestCancelledException()
        if (SystemClock.elapsedRealtime() >= deadline) {
            throw OcrPluginException("OCR 有限连接恢复预算耗尽", failureKind = OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT)
        }
    }

    private fun getOrBindPlugin(
        recoveryDeadlineElapsedMs: Long = SystemClock.elapsedRealtime() + OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS,
        requestGeneration: Long? = null,
        checkCurrent: () -> Unit = {},
    ): BoundOcrPlugin {
        val snapshot = synchronized(activeRequestLock) {
            if (requestGeneration != null && !isActiveRequestGeneration(requestGeneration)) throw OcrRequestInvalidatedException()
            synchronized(lock) { Triple(bindingEpoch, activePlugin, connectionOperationId) }
        }
        val epoch = snapshot.first
        val cached = snapshot.second
        val recoveryId = snapshot.third
        fun retired() = OcrPluginException("OCR 连接尝试已退休", failureKind = OcrPluginFailureKind.SERVICE_DISCONNECTED)
        if (recoveryId != null) {
            throw OcrPluginException("OCR 连接操作正在进行；本次请求未排队", failureKind = OcrPluginFailureKind.BUSY_DEFERRED)
        }
        if (cached != null) {
            val generation = cached.currentProxyGeneration
            val proxy = cached.currentProxy()
            if (proxy == null) {
                requestConnectionRecovery(cached, epoch, OcrPluginFailureKind.BINDER_DIED, generation)
                throw OcrPluginException("OCR 插件连接已断开；本次请求未排队", failureKind = OcrPluginFailureKind.BUSY_DEFERRED)
            }
            val currentFailure = host.cachedBindingFailure(cached)
            val valid = currentFailure == null && cached.isProxyCurrent(proxy) && cached.isProxyVerified(proxy)
            synchronized(lock) {
                if (bindingEpoch != epoch || activePlugin !== cached || !cached.isConnectionGenerationCurrent(proxy.proxyGeneration)) throw retired()
                if (connectionOperationId != null) {
                    throw OcrPluginException("OCR 连接操作正在进行；本次请求未排队", failureKind = OcrPluginFailureKind.BUSY_DEFERRED)
                }
            }
            if (valid) return cached
            val failure = currentFailure ?: OcrPluginFailureKind.BINDER_DIED
            requestConnectionRecovery(cached, epoch, failure, proxy.proxyGeneration)
            if (!failure.isRetryableOcrConnectionBindFailure()) throw OcrPluginException("OCR 当前连接条件不成立", failureKind = failure)
            throw OcrPluginException("OCR 插件连接已失效；本次请求未排队", failureKind = OcrPluginFailureKind.BUSY_DEFERRED)
        }
        val owner = "ocr-bind-${requestSequence.incrementAndGet()}"
        val claimed = synchronized(lock) {
            if (managerClosed || bindingEpoch != epoch || activePlugin != null || connectionOperationId != null) false
            else {
                connectionOperationId = owner
                connectionOperationEpoch = epoch
                notifyConnectionChangedLocked()
                true
            }
        }
        if (!claimed) throw OcrPluginException("OCR 连接已由其他操作接管；本次请求未排队", failureKind = OcrPluginFailureKind.BUSY_DEFERRED)
        return bindForRequest(owner, epoch, recoveryDeadlineElapsedMs, checkCurrent)
    }

    private fun bindForRequest(
        ownerId: String,
        epoch: Long,
        deadlineElapsedMs: Long,
        checkCurrent: () -> Unit,
    ): BoundOcrPlugin {
        try {
            val selected = bindAndPublishPlugin(ownerId, epoch, deadlineElapsedMs, checkCurrent)
            val published = synchronized(lock) {
                if (connectionOperationId != ownerId || connectionOperationEpoch != epoch ||
                    bindingEpoch != epoch || activePlugin !== selected
                ) false
                else {
                    connectionOperationId = null
                    connectionOperationEpoch = -1L
                    notifyConnectionChangedLocked()
                    true
                }
            }
            if (!published) throw OcrRequestInvalidatedException()
            installConnectionLossListener(selected, epoch)
            return selected
        } catch (failure: Exception) {
            synchronized(lock) {
                if (!managerClosed && connectionOperationId == ownerId && connectionOperationEpoch == bindingEpoch &&
                    failure !is CancellationException && failure !is InterruptedException &&
                    (failure as? OcrPluginException)?.failureKind !in setOf(
                        OcrPluginFailureKind.REQUEST_CANCELLED, OcrPluginFailureKind.REQUEST_INVALIDATED,
                        OcrPluginFailureKind.BUSY_DEFERRED,
                    )
                ) connectionFailed = true
            }
            throw failure
        } finally {
            synchronized(lock) {
                if (connectionOperationId == ownerId) {
                    connectionOperationId = null
                    connectionOperationEpoch = -1L
                    notifyConnectionChangedLocked()
                }
            }
        }
    }

    /** Caller holds the connection lock; close the detached registration outside the lock. */
    private fun retireBindingLocked(invalidateRecovery: Boolean = true): BoundOcrPlugin? {
        bindingEpoch++
        if (invalidateRecovery) {
            connectionOperationId = null
            connectionOperationEpoch = -1L
            connectionRecoveryThread?.takeIf { it !== Thread.currentThread() }?.interrupt()
            connectionRecoveryThread = null
        }
        return activePlugin.also {
            activePlugin = null
            notifyConnectionChangedLocked()
        }
    }

    private fun toLineResult(result: OcrResult): OcrLineResult? {
        val text = result.text.orEmpty()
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

    private fun createImagePipe(encoded: BoundedImageBuffer): EncodedImagePipe {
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

        override fun write(
            bytes: ByteArray,
            offset: Int,
            length: Int
        ) {
            require(length >= 0 && length <= OcrPluginContract.MAX_IMAGE_BYTES - size()) {
                "OCR 编码图片超过大小限制"
            }
            super.write(bytes, offset, length)
        }

        fun recordResult(requestId: String, lines: List<OcrLineResult>) {
            // Detach only result metadata; encoded pixels are already immutable here.
            val facts = lines.map { it.copy(points = it.points.toList()) }
            RuntimeLog.image("OCR", "识别结果", false, buf, count) {
                org.json.JSONObject().put("requestId", requestId)
                    .put("lines", org.json.JSONArray().apply {
                        facts.forEach { line ->
                            put(org.json.JSONObject().put("text", line.text)
                                .put("confidence", if (line.confidence.isFinite()) line.confidence.toDouble() else line.confidence.toString())
                                .put("points", org.json.JSONArray().apply {
                                    line.points.forEach { (x, y) ->
                                        put(org.json.JSONArray()
                                            .put(if (x.isFinite()) x.toDouble() else x.toString())
                                            .put(if (y.isFinite()) y.toDouble() else y.toString()))
                                    }
                                }))
                        }
                    }).toString()
            }
        }

        fun recordFailure(requestId: String, reason: String) {
            RuntimeLog.image("OCR", "识别结果", true, buf, count) {
                org.json.JSONObject().put("requestId", requestId).put("failure", reason).toString()
            }
        }

        // A stalled consumer must not keep a blocking pipe writer alive.
        fun writeToPipe(destination: ParcelFileDescriptor) {
            val fd = destination.fileDescriptor
            Os.fcntlInt(
                fd, OsConstants.F_SETFL,
                Os.fcntlInt(fd, OsConstants.F_GETFL, 0) or OsConstants.O_NONBLOCK
            )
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
                check(
                    (
                        poll.revents.toInt() and
                            (OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL)
                    ) == 0
                ) {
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
        private val sharedLock = Any()

        @Volatile private var sharedInstance: OcrManager? = null

        /** One host owner is shared by OCR management, preflight, and image recognition. */
        fun shared(context: android.content.Context): OcrManager {
            sharedInstance?.let { return it }
            return synchronized(sharedLock) {
                sharedInstance ?: OcrManager(context.applicationContext)
                    .also { sharedInstance = it }
            }
        }
    }
}
