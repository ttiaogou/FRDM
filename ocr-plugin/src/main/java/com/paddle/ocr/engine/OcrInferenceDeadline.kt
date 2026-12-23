package com.paddle.ocr.engine

import com.freedom.ocr.api.OcrPluginContract
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.min

internal enum class OcrInferenceTimeoutKind(
    val signal: String
) {
    TOTAL_BUDGET(OcrPluginContract.INFERENCE_TOTAL_TIMEOUT_SIGNAL),
    NO_PROGRESS(OcrPluginContract.INFERENCE_NO_PROGRESS_SIGNAL),
    HOST_REQUEST(OcrPluginContract.HOST_REQUEST_TIMEOUT_SIGNAL),
}

internal class OcrInferenceTimeout(
    val kind: OcrInferenceTimeoutKind = OcrInferenceTimeoutKind.NO_PROGRESS,
) : IllegalStateException(kind.signal)

/** A Native resource with unknown cleanup state must not be used by a subsequent request. */
internal class OcrNativeCleanupFailure(
    val resource: String,
    cause: Throwable
) : IllegalStateException("OCR Native cleanup failed: $resource", cause)

internal fun closeOcrNativeResource(
    resource: String,
    close: () -> Unit
) {
    try {
        close()
    } catch (failure: Throwable) {
        throw OcrNativeCleanupFailure(resource, failure)
    }
}

/** Preserve the operation failure while ensuring an uncertain native close remains fatal. */
internal fun closeOcrNativeResource(
    resource: String,
    primaryFailure: Throwable?,
    close: () -> Unit,
) {
    try {
        closeOcrNativeResource(resource, close)
    } catch (cleanupFailure: OcrNativeCleanupFailure) {
        primaryFailure?.let(cleanupFailure::addSuppressed)
        throw cleanupFailure
    }
}

/**
 * Ownership only for the resources acquired in one synchronous native operation.
 * A failed close is never retried; every remaining independent close is attempted.
 * A returned native object is transferred only after all temporary closes succeed.
 */
internal class OcrNativeResources {
    private class Owned(val value: Any, val name: String, val close: () -> Unit)
    private val owned = mutableListOf<Owned>()

    fun <T : Any> own(name: String, value: T, close: (T) -> Unit): T {
        owned.add(Owned(value, name) { close(value) })
        return value
    }

    fun release(value: Any) {
        val item = owned.removeAt(owned.indexOfLast { it.value === value })
        closeOcrNativeResource(item.name, item.close)
    }

    fun <T : Any> transfer(value: T): T {
        closeRemaining(except = value)
        owned.removeAt(owned.indexOfLast { it.value === value })
        return value
    }

    internal fun closeRemaining(primary: Throwable? = null, except: Any? = null) {
        var failure: OcrNativeCleanupFailure? = null
        for (index in owned.lastIndex downTo 0) {
            if (owned[index].value === except) continue
            val item = owned.removeAt(index)
            try {
                closeOcrNativeResource(item.name, item.close)
            } catch (cleanup: OcrNativeCleanupFailure) {
                if (failure == null) failure = cleanup else failure.addSuppressed(cleanup)
            }
        }
        failure?.let {
            primary?.let(it::addSuppressed)
            throw it
        }
    }
}

internal fun <T> withOcrNativeResources(block: OcrNativeResources.() -> T): T {
    val resources = OcrNativeResources()
    var failure: Throwable? = null
    try {
        return resources.block()
    } catch (primary: Throwable) {
        failure = primary
        throw primary
    } finally {
        resources.closeRemaining(failure)
    }
}

/**
 * The single monotonic deadline state for one image inference.
 *
 * A completed, strictly increasing progress sequence moves the soft deadline to
 * min(total deadline, progress time + no-progress budget). Once soft time expires,
 * the deadline freezes and the hard exit time is frozen-soft-time + exit grace.
 * The optional host deadline caps inference plus exit grace and can never extend
 * the plugin's own total budget.
 */
internal class OcrInferenceDeadline(
    private val nowMs: () -> Long,
    private var terminate: () -> Unit = {},
    val totalBudgetMs: Long = TOTAL_BUDGET_MS,
    val noProgressBudgetMs: Long = NO_PROGRESS_BUDGET_MS,
    val exitGraceMs: Long = EXIT_GRACE_MS,
    val startedAtMs: Long = nowMs(),
    private val hostDeadlineElapsedMs: Long? = null,
) {
    enum class Status { ACTIVE, TIMED_OUT, COMPLETED }

    data class Snapshot(
        val status: Status,
        val startedAtMs: Long,
        val lastProgressAtMs: Long,
        val lastProgressSequence: Long,
        val softDeadlineAtMs: Long,
        val hardDeadlineAtMs: Long,
    )

    init {
        require(totalBudgetMs > 0L)
        require(noProgressBudgetMs > 0L)
        require(exitGraceMs >= 0L)
    }

    private val localTotalDeadlineAtMs = saturatedAdd(startedAtMs, totalBudgetMs)
    private val hostSoftDeadlineAtMs = hostDeadlineElapsedMs?.let {
        (it - exitGraceMs).coerceAtLeast(startedAtMs)
    }
    private val totalDeadlineAtMs: Long = min(localTotalDeadlineAtMs, hostSoftDeadlineAtMs ?: Long.MAX_VALUE)
    private var timeoutKind: OcrInferenceTimeoutKind? = null
    private var status = Status.ACTIVE
    private var retired = false
    private var terminationClaimed = false
    private var lastProgressAtMs = startedAtMs
    private var lastProgressSequence = 0L
    private var softDeadlineAtMs = min(totalDeadlineAtMs, saturatedAdd(startedAtMs, noProgressBudgetMs))

    // Keep the existing elapsed-time guard shape while allowing completed stages to advance it.
    private var budgetMs = (softDeadlineAtMs - startedAtMs).coerceAtLeast(0L)
    private var frozenSoftDeadlineAtMs: Long? = null
    private val terminationExited = CountDownLatch(1)

    fun setTerminationHandler(handler: () -> Unit) =
        synchronized(this) {
            check(!terminationClaimed && !retired) { "OCR deadline termination handler is already retired" }
            terminate = handler
        }

    /** Returns false for duplicate or regressing progress; neither refreshes the deadline. */
    fun recordCompletedProgress(
        sequence: Long,
        stage: String
    ): Boolean {
        checkActive()
        require(stage.isNotBlank())
        return synchronized(this) {
            val now = nowMs()
            if (now - startedAtMs >= budgetMs) {
                freezeTimeoutLocked()
                throw timeoutExceptionLocked()
            }
            if (sequence <= lastProgressSequence) return@synchronized false
            lastProgressSequence = sequence
            lastProgressAtMs = now
            softDeadlineAtMs = min(totalDeadlineAtMs, saturatedAdd(lastProgressAtMs, noProgressBudgetMs))
            budgetMs = (softDeadlineAtMs - startedAtMs).coerceAtLeast(0L)
            true
        }
    }

    fun requestTerminationIfDue(): Boolean {
        val claimed = synchronized(this) {
            if (retired || terminationClaimed || nowMs() - startedAtMs < budgetMs) return false
            if (status == Status.ACTIVE) freezeTimeoutLocked()
            terminationClaimed = true
            true
        }
        if (!claimed) return false
        try {
            terminate()
        } finally {
            terminationExited.countDown()
        }
        return true
    }

    fun checkActive() {
        requestTerminationIfDue()
        synchronized(this) {
            if (terminationClaimed) throw timeoutExceptionLocked()
            if (nowMs() - startedAtMs >= budgetMs) {
                freezeTimeoutLocked()
                throw timeoutExceptionLocked()
            }
            if (status == Status.TIMED_OUT) throw timeoutExceptionLocked()
            check(status == Status.ACTIVE && !retired) { "OCR inference deadline already retired" }
        }
    }

    fun complete() {
        checkActive()
        synchronized(this) {
            if (nowMs() - startedAtMs >= budgetMs) {
                freezeTimeoutLocked()
                throw timeoutExceptionLocked()
            }
            status = Status.COMPLETED
            retired = true
        }
    }

    /** Current dynamic hard deadline; freezes the soft deadline if it has elapsed. */
    fun hardDeadlineAtMs(): Long? =
        synchronized(this) {
            if (status == Status.ACTIVE && nowMs() - startedAtMs >= budgetMs) freezeTimeoutLocked()
            when (status) {
                Status.ACTIVE -> saturatedAdd(softDeadlineAtMs, exitGraceMs)
                Status.TIMED_OUT -> frozenSoftDeadlineAtMs?.let { saturatedAdd(it, exitGraceMs) }
                // Completion retires soft cancellation, not the service-owned cleanup guard.
                Status.COMPLETED -> saturatedAdd(softDeadlineAtMs, exitGraceMs)
            }
        }

    /** Whether the independently scheduled hard guard must isolate the plugin process now. */
    fun isHardExitDue(): Boolean =
        synchronized(this) {
            if (status == Status.ACTIVE && nowMs() - startedAtMs >= budgetMs) freezeTimeoutLocked()
            if (status == Status.ACTIVE) return@synchronized false
            // The guard stays live until the service finishes native cleanup, even
            // after the inference owner has retired the soft termination signal.
            val hardDeadline = saturatedAdd(frozenSoftDeadlineAtMs ?: softDeadlineAtMs, exitGraceMs)
            nowMs() >= hardDeadline
        }

    // Diagnostic read only: unlike snapshot(), this must not freeze or advance the deadline.
    @Synchronized
    fun traceFacts(): String {
        val now = nowMs()
        val soft = frozenSoftDeadlineAtMs ?: softDeadlineAtMs
        val hard = saturatedAdd(soft, exitGraceMs)
        return "status=$status;lastProgressMs=$lastProgressAtMs;sequence=$lastProgressSequence;softMs=$soft;hardMs=$hard;actualMs=$now;softDeltaMs=${now - soft};hardDeltaMs=${now - hard};terminationClaimed=$terminationClaimed;retired=$retired"
    }

    @Synchronized
    fun snapshot(): Snapshot {
        if (status == Status.ACTIVE && nowMs() - startedAtMs >= budgetMs) freezeTimeoutLocked()
        val hardDeadline = when (status) {
            Status.ACTIVE -> saturatedAdd(softDeadlineAtMs, exitGraceMs)
            Status.TIMED_OUT -> frozenSoftDeadlineAtMs?.let { saturatedAdd(it, exitGraceMs) }
                ?: saturatedAdd(softDeadlineAtMs, exitGraceMs)
            Status.COMPLETED -> saturatedAdd(softDeadlineAtMs, exitGraceMs)
        }
        return Snapshot(status, startedAtMs, lastProgressAtMs, lastProgressSequence, softDeadlineAtMs, hardDeadline)
    }

    fun retire() {
        val mustAwaitTermination = synchronized(this) {
            retired = true
            terminationClaimed
        }
        if (!mustAwaitTermination) return
        var interrupted = false
        try {
            while (true) {
                try {
                    terminationExited.await()
                    break
                } catch (_: InterruptedException) {
                    interrupted = true
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
        }
    }

    private fun freezeTimeoutLocked() {
        if (status != Status.ACTIVE) return
        // Attribute expiry to the first effective cutoff, not the delayed time
        // at which a watchdog or owner eventually observes it.
        timeoutKind = when {
            hostSoftDeadlineAtMs != null &&
                hostSoftDeadlineAtMs <= localTotalDeadlineAtMs &&
                softDeadlineAtMs == hostSoftDeadlineAtMs -> OcrInferenceTimeoutKind.HOST_REQUEST
            softDeadlineAtMs == localTotalDeadlineAtMs -> OcrInferenceTimeoutKind.TOTAL_BUDGET
            else -> OcrInferenceTimeoutKind.NO_PROGRESS
        }
        frozenSoftDeadlineAtMs = softDeadlineAtMs
        status = Status.TIMED_OUT
    }

    private fun timeoutExceptionLocked(): OcrInferenceTimeout = OcrInferenceTimeout(timeoutKind ?: OcrInferenceTimeoutKind.NO_PROGRESS)

    companion object {
        const val TOTAL_BUDGET_MS = 30_000L
        const val HOT_INFERENCE_BUDGET_MS = 5_000L
        const val NO_PROGRESS_BUDGET_MS = 5_000L
        const val EXIT_GRACE_MS = 2_000L
    }
}

private fun saturatedAdd(
    left: Long,
    right: Long
): Long = if (right > 0L && left > Long.MAX_VALUE - right) Long.MAX_VALUE else left + right

/**
 * Recheck an absolute elapsed deadline on the existing executor. This cannot wake
 * a suspended process or guarantee real-time scheduling. Each caller retains its
 * own token, executor and cancellation responsibility.
 */
internal fun scheduleElapsedDeadlineWatchdog(
    executor: ScheduledExecutorService,
    nowMs: () -> Long,
    dueAtMs: Long,
    recheckBeforeDue: Boolean = false,
    onFailure: (Throwable) -> Unit = {},
    onDue: () -> Unit,
): ScheduledFuture<*> {
    val initialDelay = (dueAtMs - nowMs()).coerceIn(0L, ELAPSED_DEADLINE_RECHECK_MS)
    val task = Runnable {
        try {
            if (nowMs() >= dueAtMs) onDue() else if (recheckBeforeDue) onDue()
        } catch (failure: Throwable) {
            // ScheduledExecutorService suppresses all later runs when a periodic task throws.
            // Report best-effort and keep rechecking the same absolute deadline.
            runCatching { onFailure(failure) }
        }
    }
    return executor.scheduleWithFixedDelay(
        task,
        initialDelay,
        ELAPSED_DEADLINE_RECHECK_MS,
        TimeUnit.MILLISECONDS,
    )
}

private const val ELAPSED_DEADLINE_RECHECK_MS = 250L
