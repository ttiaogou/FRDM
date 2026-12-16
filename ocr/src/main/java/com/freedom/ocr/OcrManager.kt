package com.freedom.ocr

import com.freedom.observation.api.Observation
import com.freedom.observation.event.*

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
import com.freedom.ocr.api.OcrPerformanceDiagnostics
import com.freedom.ocr.api.OcrResult
import com.freedom.ocr.api.PaddleOcrOptionExtraKeys
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.time.Instant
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

/** Minimal, privacy-safe diagnostic fact emitted to Main's existing observation sink. */
data class OcrDiagnosticEvent(
    val code: String,
    val requestId: String?,
    val attempt: Int?,
    val phase: String?,
    val result: String,
    val failureKind: OcrPluginFailureKind?,
    val elapsedMs: Long?,
    val correlationId: String?,
    val level: String,
    val receivedRecords: Int? = null,
    val droppedRecords: Int? = null,
    val performanceFields: Map<String, String> = emptyMap(),
    val pluginRequestOffsetMs: Long? = null,
    val hostFacts: Map<String, String> = emptyMap(),
    val diagnosticScope: String? = null,
    val nature: String = "NORMAL",
    val waitLimitMs: Long? = null,
)

internal fun ocrDiagnosticNature(
    code: String,
    failureKind: OcrPluginFailureKind?,
    droppedRecords: Int?,
    faultConfirmed: Boolean
): String = when {
    faultConfirmed -> "FAULT"
    code == "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_DRAIN_INCOMPLETE" ||
        code == "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_END" && (droppedRecords ?: 0) > 0 -> "FAULT"
    code == "OCR_CLIENT_REQUEST_FINISHED" && failureKind in setOf(
        OcrPluginFailureKind.BIND_REJECTED,
        OcrPluginFailureKind.OCR_CLEANUP_FAILED,
        OcrPluginFailureKind.OCR_WATCHDOG_FAILED
    ) -> "FAULT"
    else -> "NORMAL"
}

internal fun ocrDiagnosticOutcome(outcome: String): String =
    when {
        outcome == "EMPTY_RESULT" -> "EMPTY"
        outcome == "FAILED" -> "FAILURE"
        outcome == "REQUEST_CANCELLED" -> "CANCELLED"
        outcome == "REQUEST_INVALIDATED" -> "INVALIDATED"
        outcome.startsWith("TIMEOUT_") -> "TIMEOUT"
        else -> OcrPluginFailureKind.entries.firstOrNull { it.name == outcome }?.let {
            if (it.isOcrTimeoutKind()) "TIMEOUT" else "FAILURE"
        } ?: outcome
    }

/** The pipe is owned by the host request, not by identity strings supplied by its peer. */
internal fun OcrDiagnosticEvent.forRequest(
    requestId: String,
    attempt: Int,
    correlationId: String?,
    diagnosticScope: String? = null
) = copy(requestId = requestId, attempt = attempt, correlationId = correlationId, diagnosticScope = diagnosticScope)

/** Decode the existing bounded textual diagnostic wire/host callbacks only at their boundary. */
internal fun ocrDiagnosticEventFromMessage(
    message: String,
    originalRequestId: String? = null,
    originalAttempt: Int? = null,
    correlationId: String? = null,
    levelOverride: String? = null,
    receivedRecordsOverride: Int? = null,
    droppedRecordsOverride: Int? = null,
    trustedHostCallback: Boolean = false,
): OcrDiagnosticEvent {
    val code = Regex("^[A-Z][A-Z0-9_]{1,80}").find(message)?.value ?: "OCR_HOST_DIAGNOSTIC"
    val requestId = originalRequestId ?: Regex("(?:^|[;； :：])requestId=([A-Za-z0-9_.-]{1,96})(?=$|[;； ])")
        .find(message)
        ?.groupValues
        ?.getOrNull(1)
    val attempt = originalAttempt ?: Regex("(?:^|[; ])attempt=(\\d+)")
        .find(message)
        ?.groupValues
        ?.getOrNull(1)
        ?.toIntOrNull()
        ?.takeIf { it > 0 }
    val phase = Regex("(?:^|[; ])(?:phase|stage)=([A-Z][A-Z0-9_]{0,48})(?=$|[; ])")
        .find(message)
        ?.groupValues
        ?.getOrNull(1)
    val failureToken = Regex("(?:^|[; ])(?:failure|failureKind|kind)=([A-Z][A-Z0-9_]{1,64})(?=$|[; ])")
        .find(message)
        ?.groupValues
        ?.getOrNull(1)
    val reportedOutcome = Regex("(?:^|[; ])(?:outcome|status)=([A-Z_]{1,64})(?=$|[; ])").find(message)?.groupValues?.getOrNull(1)
    val failureKind = (failureToken ?: reportedOutcome?.removePrefix("TIMEOUT_"))?.let { token ->
        OcrPluginFailureKind.entries.firstOrNull { it.name == token }
    }
    val elapsedMs = Regex("(?:^|[; ])(?:durationMs|elapsedMs|pluginElapsedMs)=([0-9]{1,12})(?=$|[; ])")
        .find(message)
        ?.groupValues
        ?.getOrNull(1)
        ?.toLongOrNull()
    val hostFacts = if (trustedHostCallback) ocrHostDiagnosticFacts(code, message) else emptyMap()
    val outcome = ocrDiagnosticOutcome(
        reportedOutcome ?: when {
            code == "OCR_BIND_RESULT" && hostFacts["bind_accepted"] == "false" -> "FAILURE"
            code == "OCR_BIND_RESULT" && hostFacts["bind_accepted"] == "true" -> "SUCCESS"
            code == "OCR_BIND_UNBIND" && hostFacts["unbind_succeeded"] == "false" -> "FAILURE"
            code == "OCR_BIND_UNBIND" && hostFacts["unbind_succeeded"] == "true" -> "SUCCESS"
            failureKind != null -> failureKind.name
            phase?.endsWith("_FAILED") == true || levelOverride == "ERROR" -> "FAILURE"
            code.contains("EMPTY") -> "EMPTY"
            code.contains("CANCEL") -> "CANCELLED"
            code.contains("INVALIDAT") -> "INVALIDATED"
            code.contains("TIMEOUT") -> "TIMEOUT"
            code.contains("SUCCESS") || code.contains("VERIFIED") || phase == "REQUEST_SUCCESS" -> "SUCCESS"
            code.contains("FAILED") || code.contains("FAILURE") || code.contains("REJECTED") -> "FAILURE"
            else -> "INFO"
        }
    )
    val level = levelOverride ?: when {
        outcome == "FAILURE" || outcome == "TIMEOUT" || code.contains("REJECTED") -> "ERROR"
        code.contains("WARN") || code.contains("SLOW") || code.contains("DELAY") -> "WARN"
        else -> "INFO"
    }
    val received = Regex("(?:^|[; ])received=(\\d+)(?=$|[; ])")
        .find(message)
        ?.groupValues
        ?.getOrNull(1)
        ?.toIntOrNull()
    val dropped = Regex("(?:^|[; ])(?:dropped|rejected)=(\\d+)(?=$|[; ])")
        .find(message)
        ?.groupValues
        ?.getOrNull(1)
        ?.toIntOrNull()
    // The stable plugin wire also carries performance for empty results, which have no extras.
    val performance = if (code == "OCR_STAGE" && phase == "REQUEST_PERFORMANCE") {
        val fields = message
            .split(';')
            .mapNotNull { item ->
                val pair = item.split('=', limit = 2)
                if (pair.size == 2) pair[0] to pair[1] else null
            }.toMap()
        val numericLabels = OcrPerformanceDiagnostics.numericFields.associate { (label, key) -> key to label }
        val seriesLabels = OcrPerformanceDiagnostics.seriesFields.associate { (label, key) -> key to label }
        OcrPerformanceDiagnostics.fields(
            { key -> fields[numericLabels[key]]?.toLongOrNull() },
            { key -> fields[seriesLabels[key]] },
        ) + ("metricsCarrier" to "DIAGNOSTIC_PIPE")
    } else if (!trustedHostCallback) ocrPluginDeadlineFields(code, phase, message) else emptyMap()
    return OcrDiagnosticEvent(
        code = code,
        requestId = requestId,
        attempt = attempt,
        phase = phase,
        result = outcome,
        failureKind = failureKind ?: if (code == "OCR_BIND_RESULT" && hostFacts["bind_accepted"] == "false")
            OcrPluginFailureKind.BIND_REJECTED else null,
        elapsedMs = elapsedMs,
        correlationId = correlationId,
        level = level,
        receivedRecords = receivedRecordsOverride ?: received,
        droppedRecords = droppedRecordsOverride ?: dropped,
        performanceFields = performance,
        hostFacts = hostFacts,
        nature = ocrDiagnosticNature(code, failureKind, droppedRecordsOverride ?: dropped, false),
    )
}

/** Preserve the existing plugin's deadline evidence on the bounded diagnostic field path.
 * Absolute monotonic clocks are typed as ms-prefixed values, not phone-like free text.
 * No raw plugin message, exception text, or plugin-supplied request identity is retained. */
private fun ocrPluginDeadlineFields(
    code: String,
    phase: String?,
    message: String
): Map<String, String> {
    val fields = when {
        code == "OCR_INFERENCE_DEADLINE" && phase == "WATCHDOG_ARMED" -> listOf(
            "startedElapsedMs", "softDueElapsedMs", "hardDueElapsedMs", "totalBudgetMs",
            "noProgressBudgetMs", "exitGraceMs", "armedElapsedMs", "armedUptimeMs"
        )
        code == "OCR_INFERENCE_DEADLINE" && phase == "TERMINATION_SIGNAL_START" -> listOf(
            "softDueElapsedMs", "hardDueElapsedMs", "signalStartedElapsedMs",
            "signalStartedUptimeMs", "lateMs", "armedElapsedMs", "armedUptimeMs"
        )
        code == "OCR_INFERENCE_DEADLINE" && phase == "TERMINATION_SIGNAL" -> listOf(
            "totalBudgetMs", "noProgressBudgetMs", "softDueElapsedMs", "hardDueElapsedMs",
            "signalStartedElapsedMs", "signalStartedUptimeMs", "signalExitedElapsedMs",
            "signalExitedUptimeMs", "signalDurationMs", "lateMs", "armedElapsedMs", "armedUptimeMs"
        )
        code == "OCR_INFERENCE_DEADLINE" &&
            phase in setOf("WATCHDOG_TASK_FAILED", "WATCHDOG_SCHEDULE_FAILED") ->
            listOf("dueElapsedMs", "actualElapsedMs")
        code == "OCR_INFERENCE_PROGRESS" ->
            listOf("lastProgressElapsedMs", "softDueElapsedMs", "hardDueElapsedMs")
        code == "OCR_STAGE" && phase == "RECOVERY_WATCHDOG_ARMED" ->
            listOf("budgetMs", "dueElapsedMs", "armedElapsedMs", "armedUptimeMs")
        code == "OCR_ENGINE_RECOVERY" && phase == "ENGINE_ISOLATED" ->
            listOf("dueElapsedMs", "actualElapsedMs", "lateMs", "armedElapsedMs", "armedUptimeMs", "actualUptimeMs")
        else -> return emptyMap()
    }
    fun read(key: String): String? =
        Regex("(?:^|[; ])" + key + "=([A-Za-z0-9_]{1,32})(?=$|[; ])")
            .find(message.substringBefore(";message="))?.groupValues?.getOrNull(1)
    return buildMap {
        for (key in fields) {
            read(key)?.takeIf { it.all(Char::isDigit) }?.toLongOrNull()
                ?.takeIf { it >= 0L }?.let { put(key, "ms" + it) }
        }
        if (code == "OCR_INFERENCE_DEADLINE" && phase == "TERMINATION_SIGNAL") {
            read("accepted")?.takeIf { it == "true" || it == "false" }?.let { put("accepted", it) }
        }
        if (code == "OCR_INFERENCE_PROGRESS") {
            read("sequence")?.toLongOrNull()?.takeIf { it > 0 }?.let { put("sequence", "n" + it) }
        }
        if (code == "OCR_ENGINE_RECOVERY" || code == "OCR_STAGE") {
            read("guardPhase")?.takeIf { it in setOf("INFERENCE", "COLD_LOAD") }?.let { put("guardPhase", it) }
        }
    }
}

/** Retain only typed host-produced facts, never raw diagnostic or plugin-provided text. */
internal fun ocrHostDiagnosticFacts(
    code: String,
    message: String
): Map<String, String> =
    buildMap {
        fun read(key: String): String? =
            Regex("(?:^|[; ])" + key + "=([A-Za-z0-9_./:-]{1,96})(?=$|[; ])")
                .find(message)
                ?.groupValues
                ?.getOrNull(1)

        fun bool(
            key: String,
            output: String
        ) {
            read(key)?.takeIf { it == "true" || it == "false" }?.let { put(output, it) }
        }
        // Version/UID/generation identifiers are lossless typed values, not free-text numbers.
        fun identity(key: String, output: String, prefix: String, minimum: Long = 0L) {
            read(key)?.takeIf { it.all(Char::isDigit) }?.toLongOrNull()?.takeIf { it >= minimum }
                ?.let { put(output, prefix + it) }
        }

        fun registration() = identity("registrationGeneration", "registration_generation", "g", 1L)
        fun proxy() = identity("proxyGeneration", "proxy_generation", "g")
        fun component() {
            read("component")?.takeIf {
                it == "$FREEDOM_OCR_PACKAGE/.OcrPluginService" ||
                    it == "$FREEDOM_OCR_PACKAGE/$FREEDOM_OCR_PACKAGE.OcrPluginService"
            }?.let { put("service_component", it) }
        }

        when (code) {
            "OCR_BIND_ATTEMPT" -> {
                bool("exported", "service_exported")
                bool("serviceEnabled", "service_enabled")
                bool("packageEnabled", "package_enabled")
                bool("stopped", "package_stopped")
                component()
                registration()
                identity("versionCode", "apk_version_code", "v")
                read("lastUpdateTime")?.takeIf { it.all(Char::isDigit) }?.toLongOrNull()
                    ?.takeIf { it in 1L..253402300799999L }
                    ?.let { put("apk_last_update_utc", Instant.ofEpochMilli(it).toString()) }
                identity("uid", "service_uid", "uid")
                read("process")?.takeIf { it == FREEDOM_OCR_PACKAGE || it == "DEFAULT" }
                    ?.let { put("service_process", it) }
                read("permission")?.takeIf { it == OcrPluginContract.HOST_PERMISSION || it == "NONE" }
                    ?.let { put("service_permission", it) }
            }
            "OCR_BIND_RESULT" -> {
                bool("accepted", "bind_accepted")
                component()
                registration()
            }
            "OCR_BIND_CALLBACK_CONNECTED" -> {
                bool("alive", "binder_alive")
                component()
                registration()
            }
            "OCR_BIND_CALLBACK_DISCONNECTED", "OCR_BIND_CALLBACK_DIED",
            "OCR_BIND_CALLBACK_NULL_BINDING", "OCR_BIND_CALLBACK_NULL", "OCR_BIND_CALLBACK_REJECTED",
            "OCR_BINDER_DIED" -> {
                component()
                registration()
            }
            "OCR_BIND_UNBIND" -> {
                bool("success", "unbind_succeeded")
                registration()
            }
            "OCR_BINDER_CONNECTED", "OCR_BINDER_PROXY_RETIRED",
            "OCR_BINDER_RECONNECT_WAIT", "OCR_BINDER_RECONNECT_END",
            "OCR_BINDER_RECONNECT_REJECTED", "OCR_BINDER_RECONNECT_VERIFIED",
            "OCR_BINDER_RECOVERY" -> {
                component()
                registration()
                proxy()
                identity("previousProxyGeneration", "previous_proxy_generation", "g")
                read("reason")?.takeIf { it in setOf("BINDER_DIED", "SERVICE_DISCONNECTED") }
                    ?.let { put("proxy_retirement_reason", it) }
            }
            "OCR_PLUGIN_COMPATIBILITY_VERIFIED", "OCR_PLUGIN_COMPATIBILITY_REJECTED" -> {
                component()
                identity("pluginVersionCode", "plugin_version_code", "v")
            }
            else -> Unit
        }
    }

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
        correlationId: String? = null,
        requestDeadlineElapsedMs: Long? = null,
        cancellation: OcrRequestCancellation? = null,
        diagnosticScope: (() -> String)? = null,
    ): List<OcrLineResult>
}

/** User-directed management reads system package facts and the connection owner's read-only status. */
interface OcrManagement : OcrRecognition {
    fun cancelRequest(cancellation: OcrRequestCancellation)

    fun preflight(
        correlationId: String? = null,
    ): InstalledOcrPlugin

    fun installedPluginVersionCode(packageName: String): Long?

    fun canUninstallPlugin(packageName: String): Boolean

    /** Read the live connection owner's state; never creates or probes a connection. */
    fun connectionStatus(): OcrConnectionStatus

    /** Page-lifetime invalidation only; read connectionStatus() on a worker for current facts. */
    fun observeConnectionChanges(listener: () -> Unit): Closeable
}

class OcrManager private constructor(
    context: android.content.Context,
    private val uiSink: ((OcrDiagnosticEvent) -> Unit)?,
    private val observation: Observation?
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
            val requestId = if (observation != null) "startup-${requestSequence.incrementAndGet()}" else null
            try {
                host.activateStartupPlugin(activity)
                if (requestId != null) emitFact(null, "OCR_STARTUP_ACTIVATION_REQUESTED", requestId, phase = "BIND")
            } catch (failure: Exception) {
                val kind = failure.asOcrPluginException().failureKind
                if (kind != OcrPluginFailureKind.REQUEST_CANCELLED && activePlugin == null && connectionOperationId == null) {
                    connectionFailed = true
                    notifyConnectionChangedLocked()
                }
                if (requestId != null) {
                    emitFact(null, "OCR_STARTUP_ACTIVATION_FAILED", requestId, phase = "BIND",
                        result = ocrDiagnosticOutcome(kind.name), failureKind = kind)
                }
                return
            }
            val worker = Thread({
                try {
                    runCatching { preflight(correlationId = requestId) }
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
    override fun preflight(correlationId: String?): InstalledOcrPlugin {
        // Preserve the original startup-only activation settle inside the serial slot.
        val startup = synchronized(lock) { backgroundPreflightThread === Thread.currentThread() }
        val requestId = "preflight-${requestSequence.incrementAndGet()}"
        val origin = if (observation != null) safeOrigin(correlationId, null) else null
        val deadline = SystemClock.elapsedRealtime() + OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS
        try {
            if (!operationGate.acquire((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L))) {
                throw OcrPluginException("OCR 物理操作仍在执行", failureKind = OcrPluginFailureKind.BUSY_DEFERRED)
            }
        } catch (failure: Exception) {
            if (observation != null) {
                val kind = if (failure is InterruptedException) OcrPluginFailureKind.REQUEST_CANCELLED
                    else failure.asOcrPluginException().failureKind
                emitFact(origin, "OCR_PREFLIGHT_FINISHED", requestId, phase = "BIND",
                    result = ocrDiagnosticOutcome(kind.name), failureKind = kind)
            }
            if (failure is InterruptedException) Thread.currentThread().interrupt()
            throw failure
        }
        try {
            if (startup) {
                try {
                    Thread.sleep(400L)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    emitFact(origin, "OCR_PREFLIGHT_FINISHED", requestId, phase = "BIND",
                        result = "CANCELLED", failureKind = OcrPluginFailureKind.REQUEST_CANCELLED)
                    throw OcrRequestCancelledException()
                }
            }
            try {
                if (activePlugin == null) {
                    emitFact(origin, "OCR_HOST_PHASE", requestId, phase = "DISCOVERING")
                } else {
                    emitFact(origin, "OCR_PREFLIGHT_CACHED_BINDING_CHECK", requestId, phase = "BIND")
                }
                val plugin = getOrBindPlugin(origin, requestId, 1, recoveryDeadlineElapsedMs = deadline, checkCurrent = {
                    if (Thread.currentThread().isInterrupted) throw OcrRequestCancelledException()
                    if (SystemClock.elapsedRealtime() >= deadline) {
                        throw OcrPluginException("OCR 预检期限已到", failureKind = OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT)
                    }
                })
                synchronized(lock) {
                    val proxy = plugin.currentProxy()
                    if (activePlugin !== plugin || proxy == null || !plugin.isProxyVerified(proxy)) {
                        throw OcrPluginException("OCR 预检连接已失效", failureKind = OcrPluginFailureKind.SERVICE_DISCONNECTED)
                    }
                    emitFact(origin, "OCR_HOST_PHASE", requestId, phase = "SERVICE_READY")
                }
                val descriptor = plugin.descriptor
                emitFact(origin, "OCR_PREFLIGHT_FINISHED", requestId, phase = "BIND", result = "SUCCESS")
                return descriptor
            } catch (failure: Exception) {
                val typed = failure.asOcrPluginException()
                if (observation != null) emitFact(origin,
                    "OCR_PREFLIGHT_FINISHED", requestId, phase = "BIND",
                    result = ocrDiagnosticOutcome(typed.failureKind.name), failureKind = typed.failureKind
                )
                throw typed
            }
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
        correlationId: String?,
        requestDeadlineElapsedMs: Long?,
        cancellation: OcrRequestCancellation?,
        diagnosticScope: (() -> String)?,
    ): List<OcrLineResult> {
        val receivedAt = SystemClock.elapsedRealtime()
        val hostDeadlineElapsedMs = minOf(
            requestDeadlineElapsedMs ?: (receivedAt + OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS),
            receivedAt + OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS
        )
        val requestId = "ocr-${requestSequence.incrementAndGet()}"
        val origin = safeOrigin(correlationId, if (uiSink != null || observation != null) {
            runCatching { diagnosticScope?.invoke() }.getOrNull()
        } else null)
        val token = cancellation ?: OcrRequestCancellation()
        val requestAttempt = 1.takeIf { uiSink != null || observation != null }
        var ownsSlot = false
        var requestOutcome = "FAILURE"
        var requestFailureKind: OcrPluginFailureKind? = null
        emitFact(origin, "OCR_CLIENT_REQUEST_STARTED", requestId)
        if (observation != null) emitFact(origin, "OCR_CLIENT_REQUEST_BUDGET", requestId,
            waitLimitMs = (hostDeadlineElapsedMs - receivedAt).coerceAtLeast(0L))
        try {
            token.claim()
            requireOcrCallerCurrent(token, hostDeadlineElapsedMs, SystemClock::elapsedRealtime)
            // A physically unfinished request is local OCR unavailability, not a
            // reason to queue another business driver behind it.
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
                    putBoolean(OcrPluginContract.EXTRA_INCLUDE_RESULT_PERFORMANCE, observation != null)
                    if (observation != null) putString(OcrPluginContract.EXTRA_DIAGNOSTIC_REQUEST_ID, requestId)
                    putLong(OcrPluginContract.EXTRA_HOST_REQUEST_DEADLINE_ELAPSED_MS, hostDeadlineElapsedMs)
                }
            }
            // The caller still owns its bitmap during encoding; the worker receives
            // only detached, bounded bytes, so cancellation permits caller recycling.
            val encoded = try {
                BoundedImageBuffer().also {
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "Bitmap.compress 返回失败" }
                }
            } catch (failure: Exception) {
                throw OcrPluginException("创建 OCR 图片传输数据失败", failure, OcrPluginFailureKind.IMAGE_TRANSFER_FAILED)
            }
            requireOcrCallerCurrent(token, hostDeadlineElapsedMs, SystemClock::elapsedRealtime)
            val physical = operationGate.launchOwned {
                recognizeOwned(encoded, options, origin, requestId, receivedAt, hostDeadlineElapsedMs, token, requestAttempt)
            }
            ownsSlot = false
            val lines = awaitOcrOperation(physical, token, hostDeadlineElapsedMs, SystemClock::elapsedRealtime)
            if (requestAttempt != null) requestOutcome = if (lines.isEmpty()) "EMPTY" else "SUCCESS"
            return lines
        } catch (failure: Exception) {
            if (requestAttempt != null) {
                val kind = when (failure) {
                    is InterruptedException, is OcrRequestCancelledException -> OcrPluginFailureKind.REQUEST_CANCELLED
                    is CancellationException -> OcrPluginFailureKind.REQUEST_INVALIDATED
                    else -> failure.asOcrPluginException().failureKind
                }
                requestFailureKind = kind
                requestOutcome = ocrDiagnosticOutcome(kind.name)
            }
            if (failure is InterruptedException) {
                token.cancel()
                Thread.currentThread().interrupt()
                throw OcrRequestCancelledException()
            }
            throw failure
        } finally {
            if (ownsSlot) operationGate.release()
            if (uiSink != null || observation != null) emitFact(
                origin, "OCR_CLIENT_REQUEST_FINISHED", requestId, requestAttempt,
                result = requestOutcome, failureKind = requestFailureKind,
                elapsedMs = if (observation != null) SystemClock.elapsedRealtime() - receivedAt else null,
                faultConfirmed = requestFailureKind?.let { kind ->
                    requestOutcome in setOf("FAILURE", "TIMEOUT") &&
                        (kind.isOcrTimeoutKind() || kind in setOf(
                            OcrPluginFailureKind.BINDER_DIED, OcrPluginFailureKind.REMOTE_CALL_FAILED,
                            OcrPluginFailureKind.SERVICE_DISCONNECTED, OcrPluginFailureKind.IMAGE_TRANSFER_FAILED,
                            OcrPluginFailureKind.BIND_TIMEOUT
                        ))
                } == true)
        }
    }

    private fun recognizeOwned(
        encoded: BoundedImageBuffer,
        options: OcrOptions,
        origin: Pair<String?, String?>?,
        requestId: String,
        receivedAt: Long,
        hostDeadlineElapsedMs: Long,
        cancellation: OcrRequestCancellation,
        requestAttempt: Int?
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
        var requestOutcome = "FAILURE"
        var requestFailureKind: OcrPluginFailureKind? = null
        try {
            requireCurrentRead()
            requestGeneration = synchronized(activeRequestLock) {
                activeRequestGeneration++
                activeRequestId = requestId
                activeCancellation = cancellation
                activeRequestGeneration
            }
            val attempt = 1
            var phase = RequestPhase.BIND
            var requestPlugin: BoundOcrPlugin? = null
            var requestProxy: OcrBinderSnapshot? = null
            var requestBindingEpoch = -1L
            try {
                requireCurrentRead()
                if (activePlugin == null) {
                    emitFact(origin, "OCR_HOST_PHASE", requestId, attempt, phase = "DISCOVERING")
                }
                val plugin = getOrBindPlugin(origin,
                    requestId,
                    attempt,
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
                    emitFact(origin, "OCR_HOST_PHASE", requestId, attempt, phase = "SERVICE_READY")
                    emitFact(origin, "OCR_HOST_PHASE", requestId, attempt, phase = "OCR_RUNNING")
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
                emitFact(origin, "OCR_CLIENT_IMAGE_PIPE_CREATED", requestId, attempt, "IMAGE_TRANSFER")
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
                val binderCallStartedAt = if (observation == null) null else SystemClock.elapsedRealtime()
                emitFact(origin, "OCR_CLIENT_BINDER_CALL_START", requestId, attempt, "BINDER_IN_FLIGHT")
                val diagnosticChannel = if (binderCallStartedAt == null) null else runCatching {
                    val supported = plugin.descriptor.info.capabilities
                        ?.getBoolean(OcrPluginContract.CAPABILITY_DIAGNOSTIC_PIPE) == true
                    OcrPluginDiagnosticChannel.open(supported, binderCallStartedAt) { event ->
                        publishDiagnostic(event.forRequest(requestId, attempt, origin?.first, origin?.second))
                    }
                }.getOrNull()
                val result = try {
                    requireCurrentRead()
                    diagnosticChannel?.let {
                        runCatching { options.extras?.putParcelable(OcrPluginContract.EXTRA_DIAGNOSTIC_WRITE_FD, it.writeEnd) }
                    }
                    // The call uses exactly the leased, verified proxy.
                    val reply = callProxy.service.detect(transfer.readEnd, options)
                    reply.also {
                        requireCurrentRead()
                        if (!plugin.isProxyCurrent(callProxy) || !isActiveBinding(plugin, requestBindingEpoch)) {
                            throw OcrPluginException("OCR 响应来自已退休 Binder 代理", failureKind = OcrPluginFailureKind.BINDER_DIED)
                        }
                        emitFact(origin,
                            "OCR_CLIENT_BINDER_CALL_SUCCESS", requestId, attempt, "BINDER_IN_FLIGHT",
                            result = "SUCCESS", elapsedMs = binderCallStartedAt?.let { SystemClock.elapsedRealtime() - it }
                        )
                        // Result extras and the pipe carry independent transport evidence.
                        // Without a sink (or a result extras carrier), there is nothing to report here.
                        if (observation != null) runCatching {
                            val extras = it.firstOrNull()?.extras ?: return@runCatching
                            val metrics = OcrPerformanceDiagnostics.fields(
                                { key ->
                                    runCatching {
                                        extras.takeIf { bundle -> bundle.containsKey(key) }?.getLong(key)
                                    }.getOrNull()
                                },
                                { key -> runCatching { extras.getString(key) }.getOrNull() },
                            ) + ("metricsCarrier" to "RESULT_EXTRAS")
                            emitFact(origin,
                                "OCR_CLIENT_PLUGIN_TIMINGS", requestId, attempt, "REQUEST_PERFORMANCE",
                                performanceFields = metrics
                            )
                        }
                    }
                } catch (failure: Throwable) {
                    detectFailure = failure
                    if (observation != null) {
                        val kind = (failure as? Exception)?.let {
                            when (it) {
                                is OcrRequestCancelledException -> OcrPluginFailureKind.REQUEST_CANCELLED
                                is CancellationException -> OcrPluginFailureKind.REQUEST_INVALIDATED
                                else -> it.asOcrPluginException().failureKind
                            }
                        }
                        emitFact(origin,
                            "OCR_CLIENT_BINDER_CALL_FAILED", requestId, attempt, "BINDER_IN_FLIGHT",
                            result = kind?.let { ocrDiagnosticOutcome(it.name) } ?: "FAILURE",
                            failureKind = kind, elapsedMs = binderCallStartedAt?.let { SystemClock.elapsedRealtime() - it }
                        )
                    }
                    throw failure
                } finally {
                    runCatching { options.extras?.remove(OcrPluginContract.EXTRA_DIAGNOSTIC_WRITE_FD) }
                    runCatching { diagnosticChannel?.finishAsync(mainHandler) }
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
                if (requestPlugin !== plugin ||
                    !plugin.isProxyCurrent(completedProxy) ||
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
                host.cachedBindingFailure(plugin)?.let { failure ->
                    throw OcrPluginException("OCR 插件在结果发布前已失效", failureKind = failure)
                }
                val resultAccepted = synchronized(activeRequestLock) {
                    if (cancellation.isCancelled ||
                        activeRequestGeneration != requestGeneration ||
                        activeRequestId != requestId ||
                        SystemClock.elapsedRealtime() >= hostDeadlineElapsedMs ||
                        !plugin.isProxyCurrent(callProxy) ||
                        !isActiveBinding(plugin, requestBindingEpoch)
                    ) {
                        false
                    } else {
                        emitFact(origin, "OCR_HOST_PHASE", requestId, attempt,
                            phase = if (lines.isEmpty()) "OCR_EMPTY_RESULT" else "OCR_SUCCESS",
                            result = if (lines.isEmpty()) "EMPTY" else "SUCCESS")
                        true
                    }
                }
                if (!resultAccepted) {
                    requireCurrentRead()
                    throw CancellationException("OCR_RESULT_GENERATION_RETIRED")
                }
                if (observation != null) {
                    requestFailureKind = null
                    requestOutcome = if (lines.isEmpty()) "EMPTY" else "SUCCESS"
                }
                return lines
            } catch (caught: Exception) {
                val failure = when {
                    cancellation.isCancelled || Thread.currentThread().isInterrupted -> OcrRequestCancelledException()
                    !isActiveRequestGeneration(requestGeneration) -> OcrRequestInvalidatedException()
                    else -> caught
                }
                if (failure is CancellationException) {
                    val cancellationKind = when (failure) {
                        is OcrRequestCancelledException -> OcrPluginFailureKind.REQUEST_CANCELLED
                        else -> OcrPluginFailureKind.REQUEST_INVALIDATED
                    }
                    val physicalFailure = ocrPhysicalFailureAfterCancellation(caught)
                    if (observation != null) {
                        requestFailureKind = physicalFailure ?: cancellationKind
                        requestOutcome = ocrDiagnosticOutcome((physicalFailure ?: cancellationKind).name)
                    }
                    // A cancelled caller cannot report this later physical failure.
                    // Use the same confirmed failure kinds as the existing caller boundary.
                    if (physicalFailure != null &&
                        (physicalFailure.isOcrTimeoutKind() || physicalFailure in setOf(
                            OcrPluginFailureKind.BINDER_DIED, OcrPluginFailureKind.REMOTE_CALL_FAILED,
                            OcrPluginFailureKind.SERVICE_DISCONNECTED, OcrPluginFailureKind.IMAGE_TRANSFER_FAILED,
                            OcrPluginFailureKind.BIND_TIMEOUT, OcrPluginFailureKind.BIND_REJECTED,
                            OcrPluginFailureKind.OCR_CLEANUP_FAILED, OcrPluginFailureKind.OCR_WATCHDOG_FAILED
                        ))) {
                        emitFact(origin, "OCR_HOST_PHASE", requestId, attempt, phase.name,
                            result = ocrDiagnosticOutcome(physicalFailure.name), failureKind = physicalFailure,
                            faultConfirmed = true)
                    }
                    // The caller has left, but this worker still owns the serial physical slot.
                    // A late failure may request recovery only if this exact binding and proxy
                    // generation still owns the live connection slot. Never replay the input.
                    synchronized(activeRequestLock) {
                        if (activeRequestGeneration == requestGeneration && activeRequestId == requestId &&
                            physicalFailure != null) {
                            recoverLostRequestProxy(requestPlugin, requestBindingEpoch, requestProxy)
                        }
                    }
                    emitFact(origin,
                        "OCR_CLIENT_READ_INVALIDATED", requestId, attempt,
                        result = ocrDiagnosticOutcome(cancellationKind.name), failureKind = cancellationKind
                    )
                    throw failure
                }
                // Keep an explicit native failure even if the independent caller budget
                // has elapsed. Its own wait result is already determined at the host boundary.
                val typed = if (SystemClock.elapsedRealtime() >= hostDeadlineElapsedMs &&
                    ocrPluginFailureKindFromSignal(failure) == null) {
                    OcrPluginException("OCR 宿主请求期限已到", failureKind = OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT)
                } else failure.asOcrPluginException()
                if (observation != null) {
                    requestFailureKind = typed.failureKind
                    requestOutcome = if (typed.failureKind.isOcrTimeoutKind())
                        "TIMEOUT" else ocrDiagnosticOutcome(typed.failureKind.name)
                }
                if (observation != null && typed.failureKind != OcrPluginFailureKind.BUSY_DEFERRED) {
                    emitFact(origin, "OCR_HOST_PHASE", requestId, attempt, phase.name,
                        result = ocrDiagnosticOutcome(typed.failureKind.name), failureKind = typed.failureKind)
                }
                if (phase == RequestPhase.RECOGNIZE && typed.failureKind.isRetryableOcrConnectionBindFailure()) {
                    recoverLostRequestProxy(requestPlugin, requestBindingEpoch, requestProxy)
                }

                throw typed
            }
        } catch (failure: Exception) {
            // Pre-admission rejection belongs to the same received request.
            if (observation != null && requestGeneration < 0L) {
                val kind = when (failure) {
                    is OcrRequestCancelledException -> OcrPluginFailureKind.REQUEST_CANCELLED
                    is CancellationException -> OcrPluginFailureKind.REQUEST_INVALIDATED
                    else -> failure.asOcrPluginException().failureKind
                }
                requestFailureKind = kind
                requestOutcome = ocrDiagnosticOutcome(kind.name)
            }
            throw failure
        } finally {
            synchronized(activeRequestLock) {
                if (activeRequestId == requestId) {
                    activeRequestId = null
                    activeCancellation = null
                }
            }
            if (observation != null) emitFact(origin, "OCR_CLIENT_PHYSICAL_REQUEST_FINISHED", requestId,
                requestAttempt, result = requestOutcome,
                failureKind = requestFailureKind, elapsedMs = SystemClock.elapsedRealtime() - receivedAt)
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
            activeRequestId?.let { requestId ->
                emitFact(null, "OCR_REQUEST_CANCELLED", requestId, result = "CANCELLED",
                    failureKind = OcrPluginFailureKind.REQUEST_CANCELLED)
            }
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
        if (observation != null) emitFact(null, "OCR_MANAGER_CLOSED", "close-${requestSequence.incrementAndGet()}")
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
                emitFact(null, "OCR_HOST_PHASE", "ocr-connection-${requestSequence.incrementAndGet()}",
                    phase = "BIND_FAILED", result = ocrDiagnosticOutcome(failure.name), failureKind = failure)
                retireBindingLocked()
            }
            runCatching { retired?.close() }
            emitDiagnostic(null, "OCR_BINDER_RECOVERY stage=STOPPED;failure=$failure;reason=PERMANENT_CONNECTION_CONDITION")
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
            Thread({ recoverConnection(plugin, expectedEpoch, recoveryId, failure, previousProxyGeneration) }, "Freedom-OCR-Connection-Recovery").apply {
                isDaemon = true
                connectionRecoveryThread = this
            }.also { notifyConnectionChangedLocked() }
        }
        emitDiagnostic(null, "OCR_BINDER_RECOVERY requestId=$recoveryId;stage=STARTED;failure=$failure;mode=ONE_FINITE_FLOW")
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
        failure: OcrPluginFailureKind,
        previousProxyGeneration: Long,
    ) {
        val deadline = SystemClock.elapsedRealtime() + OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS
        var epoch = initialEpoch
        try {
            if (previous.isRegistrationCurrent()) {
                val reconnected = host.awaitVerifiedReconnect(
                    previous,
                    previousProxyGeneration,
                    deadline,
                    diagnosticReporter(null, recoveryId),
                )
                if (reconnected != null && isCurrentConnectionRecovery(recoveryId, epoch) &&
                    isActiveBinding(previous, epoch) && host.cachedBindingFailure(previous) == null &&
                    previous.isProxyVerified(reconnected)
                ) {
                    requireCurrentConnectionRecovery(recoveryId, epoch, deadline)
                    emitFact(null, "OCR_HOST_PHASE", recoveryId, phase = "SERVICE_READY")
                    emitDiagnostic(null, "OCR_BINDER_RECOVERY requestId=$recoveryId;stage=BINDER_VERIFIED;mode=ANDROID_RECONNECT;registrationGeneration=${reconnected.registrationGeneration};proxyGeneration=${reconnected.proxyGeneration}")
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
            emitFact(null, "OCR_HOST_PHASE", recoveryId, phase = "DISCOVERING")
            val selected = bindAndPublishPlugin(
                recoveryId,
                epoch,
                deadlineElapsedMs = deadline,
                checkCurrent = { requireCurrentConnectionRecovery(recoveryId, epoch, deadline) },
                onEvent = { event ->
                    if (isCurrentConnectionRecovery(recoveryId, epoch)) {
                        if (event.stage == OcrPluginHostStage.BIND_STARTED) {
                            emitFact(null, "OCR_HOST_BIND_STARTED", recoveryId, event.attempt, event.stage.name)
                        }
                    }
                },
                onDiagnostic = diagnosticReporter(null, recoveryId),
            )
            emitFact(null, "OCR_HOST_PHASE", recoveryId, phase = "SERVICE_READY")
            val recoveredProxy = requireNotNull(selected.currentProxy())
            emitDiagnostic(null, "OCR_BINDER_RECOVERY requestId=$recoveryId;stage=BINDER_VERIFIED;mode=FINITE_REBIND;registrationGeneration=${recoveredProxy.registrationGeneration};proxyGeneration=${recoveredProxy.proxyGeneration}")
        } catch (caught: Exception) {
            val typed = caught.asOcrPluginException()
            val retired = synchronized(lock) {
                // Publication failure may have advanced the epoch while preserving this operation.
                if (managerClosed || connectionOperationId != recoveryId || connectionOperationEpoch != bindingEpoch) return
                connectionFailed = true
                retireBindingLocked()
            }
            runCatching { retired?.close() }
            emitFact(null, "OCR_HOST_PHASE", recoveryId, phase = "BIND_FAILED",
                result = ocrDiagnosticOutcome(typed.failureKind.name), failureKind = typed.failureKind)
            emitDiagnostic(null, "OCR_BINDER_RECOVERY requestId=$recoveryId;stage=STOPPED;source=$failure;result=${typed.failureKind}")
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
        onEvent: (OcrPluginHostEvent) -> Unit,
        onDiagnostic: ((String) -> Unit)?,
    ): BoundOcrPlugin {
        val selected = host.bindPlugin(
            deadlineElapsedMs = deadlineElapsedMs,
            checkCurrent = checkCurrent,
            onEvent = onEvent,
            onDiagnostic = onDiagnostic,
        )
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

    private fun getOrBindPlugin(origin: Pair<String?, String?>?,
        requestId: String,
        attempt: Int,
        recoveryDeadlineElapsedMs: Long = SystemClock.elapsedRealtime() + OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS,
        requestGeneration: Long? = null,
        checkCurrent: () -> Unit = {},
    ): BoundOcrPlugin {
        // The operation gate serializes physical calls. This short lock owns only the live
        // connection slot, never discovery, PackageManager, ping or Binder waits.
        val snapshot = synchronized(activeRequestLock) {
            if (requestGeneration != null && !isActiveRequestGeneration(requestGeneration)) {
                throw OcrRequestInvalidatedException()
            }
            synchronized(lock) {
                Triple(bindingEpoch, activePlugin, connectionOperationId)
            }
        }
        val epoch = snapshot.first
        val cached = snapshot.second
        val recoveryId = snapshot.third

        fun retired(): OcrPluginException =
            OcrPluginException(
                "OCR 连接尝试已退休",
                failureKind = OcrPluginFailureKind.SERVICE_DISCONNECTED
            )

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
            val valid = currentFailure == null &&
                cached.isProxyCurrent(proxy) &&
                cached.isProxyVerified(proxy)
            synchronized(lock) {
                if (bindingEpoch != epoch || activePlugin !== cached ||
                    !cached.isConnectionGenerationCurrent(proxy.proxyGeneration)) throw retired()
                if (connectionOperationId != null) {
                    throw OcrPluginException("OCR 连接操作正在进行；本次请求未排队", failureKind = OcrPluginFailureKind.BUSY_DEFERRED)
                }
            }
            if (valid) {
                if (observation != null) emitDiagnostic(origin, "OCR Binder 复用：package=${cached.descriptor.packageName};registrationGeneration=${proxy.registrationGeneration};proxyGeneration=${proxy.proxyGeneration};verified=true", requestId)
                return cached
            }
            val failure = currentFailure ?: OcrPluginFailureKind.BINDER_DIED
            requestConnectionRecovery(cached, epoch, failure, proxy.proxyGeneration)
            if (!failure.isRetryableOcrConnectionBindFailure()) {
                throw OcrPluginException("OCR 当前连接条件不成立", failureKind = failure)
            }
            throw OcrPluginException("OCR 插件连接已失效；本次请求未排队", failureKind = OcrPluginFailureKind.BUSY_DEFERRED)
        }
        val owner = "ocr-bind-${requestSequence.incrementAndGet()}"
        val claimed = synchronized(lock) {
            if (managerClosed || bindingEpoch != epoch || activePlugin != null) false
            else if (connectionOperationId != null) false
            else {
                connectionOperationId = owner
                connectionOperationEpoch = epoch
                notifyConnectionChangedLocked()
                true
            }
        }
        if (!claimed) {
            throw OcrPluginException("OCR 连接已由其他操作接管；本次请求未排队", failureKind = OcrPluginFailureKind.BUSY_DEFERRED)
        }
        return bindForRequest(origin, requestId, attempt, owner, epoch, recoveryDeadlineElapsedMs, checkCurrent)
    }

    private fun bindForRequest(
        origin: Pair<String?, String?>?,
        requestId: String,
        attempt: Int,
        ownerId: String,
        epoch: Long,
        deadlineElapsedMs: Long,
        checkCurrent: () -> Unit,
    ): BoundOcrPlugin {
        try {
            val selected = bindAndPublishPlugin(
                ownerId,
                epoch,
                deadlineElapsedMs,
                checkCurrent,
                onEvent = { event ->
                    if (observation != null) emitFact(origin,
                        "OCR_HOST_${event.stage.name}", requestId, event.attempt, event.stage.name,
                        result = if (event.stage == OcrPluginHostStage.BIND_REJECTED) "FAILURE" else "INFO"
                    )
                },
                onDiagnostic = diagnosticReporter(origin, requestId),
            )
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
                ) {
                    connectionFailed = true
                }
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

    private fun safeOrigin(correlationId: String?, diagnosticScope: String?): Pair<String?, String?>? =
        if (uiSink == null && observation == null) null else
            correlationId?.takeIf { it.matches(Regex("[A-Za-z0-9._-]{1,96}")) } to diagnosticScope

    private fun emitFact(
        origin: Pair<String?, String?>?,
        code: String,
        requestId: String,
        attempt: Int? = null,
        phase: String? = null,
        result: String = "INFO",
        failureKind: OcrPluginFailureKind? = null,
        elapsedMs: Long? = null,
        level: String = if (result == "FAILURE" || result == "TIMEOUT") "ERROR" else "INFO",
        performanceFields: Map<String, String> = emptyMap(),
        faultConfirmed: Boolean = false,
        waitLimitMs: Long? = null,
    ) {
        val visual = uiSink.takeIf { code == "OCR_CLIENT_REQUEST_FINISHED" }
        if (visual == null && observation == null) return
        val event = OcrDiagnosticEvent(
                code, requestId, attempt, phase, result,
                failureKind, elapsedMs, origin?.first, level,
                performanceFields = performanceFields, diagnosticScope = origin?.second,
                nature = ocrDiagnosticNature(code, failureKind, null, faultConfirmed),
                waitLimitMs = waitLimitMs
            )
        publishDiagnostic(event)
        visual?.let { runCatching { it(event) } }
    }

    private fun diagnosticReporter(origin: Pair<String?, String?>?, requestId: String): ((String) -> Unit)? =
        if (observation == null) null else { message -> emitDiagnostic(origin, message, requestId) }

    private fun emitDiagnostic(
        origin: Pair<String?, String?>?,
        message: String,
        originalRequestId: String? = null
    ) {
        if (observation == null) return
        val event = ocrDiagnosticEventFromMessage(message, originalRequestId = originalRequestId, trustedHostCallback = true)
        // Existing bounded host diagnostic callbacks retain their own request identity.
        publishDiagnostic(event.copy(correlationId = origin?.first, diagnosticScope = origin?.second))
    }

    private fun publishDiagnostic(event: OcrDiagnosticEvent) {
        observation?.let { archive -> runCatching {
            val occurredAt = System.nanoTime()
            ocrObservationRecords(event).forEach { record ->
                archive.submit(record, occurredAtNanos = occurredAt)
            }
        } }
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
        fun shared(
            context: android.content.Context,
            uiSink: ((OcrDiagnosticEvent) -> Unit)? = null,
            observation: Observation? = null
        ): OcrManager {
            sharedInstance?.let { return it }
            return synchronized(sharedLock) {
                sharedInstance ?: OcrManager(context.applicationContext, uiSink, observation)
                    .also { sharedInstance = it }
            }
        }
    }
}

private fun ocrMessageOrigin(event: OcrDiagnosticEvent): ObservationCorrelation? {
    // Connection/configuration and page identities are platform facts, not user run generations.
    val parts = event.correlationId?.split('-') ?: return null
    if (parts.size != 5 || parts[0] != "message") return null
    val connection = parts[1].toLongOrNull()?.takeIf { it >= 0 } ?: return null
    val configuration = parts[2].toLongOrNull()?.takeIf { it >= 0 } ?: return null
    val page = parts[3].toLongOrNull()?.takeIf { it > 0 } ?: return null
    val row = parts[4].toIntOrNull()?.takeIf { it >= 0 } ?: return null
    val origin = parseRoundScope(event.diagnosticScope)
    return ObservationCorrelation(runId = origin?.correlation?.runId, generation = origin?.generation,
        taskId = origin?.taskId, transactionId = origin?.transactionId, pageIdentity = "page-$page",
        traceId = "message-$connection-$configuration-$page-$row")
}

private fun ocrObservationRecords(event: OcrDiagnosticEvent): List<ObservationRecord> {
    val messageOrigin = ocrMessageOrigin(event)
    val roundOrigin = parseRoundScope(event.diagnosticScope, messageOrigin?.generation)
    return ocrObservationRecords(event, roundOrigin, messageOrigin)
}

private fun ocrObservationRecords(
    event: OcrDiagnosticEvent,
    roundOrigin: RoundOrigin?,
    messageOrigin: ObservationCorrelation?
): List<ObservationRecord> = ObservationRecord.fromOcr(
        code = event.code,
        requestId = event.requestId,
        attempt = event.attempt,
        phase = event.phase,
        sourceResult = event.result,
        failureKind = event.failureKind?.name,
        elapsedMs = event.elapsedMs,
        correlationId = event.correlationId,
        sourceLevel = event.level,
        receivedRecords = event.receivedRecords,
        droppedRecords = event.droppedRecords,
        pluginRequestOffsetMs = event.pluginRequestOffsetMs,
        hostFacts = event.hostFacts,
        diagnosticScoped = event.diagnosticScope != null,
        messageOrigin = messageOrigin,
        roundCorrelation = roundOrigin?.correlation,
        roundCycle = roundOrigin?.cycle,
        nature = if (event.nature == "FAULT") ObservationNature.FAULT else ObservationNature.NORMAL,
        waitLimitMs = event.waitLimitMs,
        performanceFields = event.performanceFields,
    )
