package com.paddle.ocr.engine

import org.autojs.plugin.paddle.ocr.api.OcrPluginContract
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

internal class OcrInferenceTimeout : IllegalStateException(OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL)

/** A Native resource with unknown cleanup state must not be used by a subsequent request. */
internal class OcrNativeCleanupFailure(val resource: String, cause: Throwable) :
    IllegalStateException("OCR Native cleanup failed: $resource", cause)

internal fun closeOcrNativeResource(resource: String, close: () -> Unit) {
    try {
        close()
    } catch (failure: Throwable) {
        throw OcrNativeCleanupFailure(resource, failure)
    }
}

/**
 * One image, one monotonic deadline. Only the owner may retire this token, after all native
 * work returns. The watchdog may request termination but must never close native resources.
 */
internal class OcrInferenceDeadline(
    private val nowMs: () -> Long,
    private val terminate: () -> Unit,
    private val budgetMs: Long = HOT_INFERENCE_BUDGET_MS,
    private val startedAtMs: Long = nowMs(),
) {
    init { require(budgetMs > 0L) }
    private var terminationClaimed = false
    private var retired = false
    private val terminationExited = CountDownLatch(1)

    fun requestTerminationIfDue(): Boolean {
        synchronized(this) {
            if (retired || terminationClaimed || nowMs() - startedAtMs < budgetMs) return false
            terminationClaimed = true
        }
        // Native termination may itself stall. Publish the claim before calling it,
        // never hold the deadline state monitor across the external call.
        try {
            terminate()
        } finally {
            terminationExited.countDown()
        }
        return true
    }

    @Synchronized
    fun checkActive() {
        if (terminationClaimed) throw OcrInferenceTimeout()
        check(!retired) { "OCR inference deadline already retired" }
        // The inference owner only checks between native calls. A late owner must
        // reject its result, not start another potentially blocking Native call.
        if (nowMs() - startedAtMs >= budgetMs) throw OcrInferenceTimeout()
    }

    @Synchronized
    fun complete() {
        checkActive()
        retired = true
    }

    fun retire() {
        val mustAwaitTermination = synchronized(this) {
            retired = true
            terminationClaimed
        }
        if (!mustAwaitTermination) return

        // RunOptions cannot be closed while the claimed termination may still use
        // them. Wait outside the state monitor; the service's independent hard
        // watchdog remains armed until the inference owner and cleanup exit.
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

    companion object {
        const val HOT_INFERENCE_BUDGET_MS = 5_000L
    }
}

/**
 * The executor's delay clock may stop in deep sleep while elapsedRealtime advances.
 * Recheck the absolute elapsed deadline on the existing executor, only while a phase
 * is live. This cannot wake a suspended process or guarantee real-time scheduling.
 * Each caller retains its own token, executor and cancellation responsibility.
 */
internal fun scheduleElapsedDeadlineWatchdog(
    executor: ScheduledExecutorService,
    nowMs: () -> Long,
    dueAtMs: Long,
    onDue: () -> Unit,
): ScheduledFuture<*> {
    val initialDelay = (dueAtMs - nowMs()).coerceIn(0L, ELAPSED_DEADLINE_RECHECK_MS)
    return executor.scheduleWithFixedDelay({
        if (nowMs() >= dueAtMs) onDue()
    }, initialDelay, ELAPSED_DEADLINE_RECHECK_MS, TimeUnit.MILLISECONDS)
}

private const val ELAPSED_DEADLINE_RECHECK_MS = 250L
