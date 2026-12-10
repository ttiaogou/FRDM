package com.freedom.accessibility.query

import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.ReadRejection
import com.freedom.accessibility.api.QueryStage
import com.freedom.accessibility.api.CapturePurpose
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/** Process-wide bounded admission, including reconnects. Business reads/editor queries,
 * business screenshots, fault screenshots and fault trees have independent single-in-flight slots.
 * A caller deadline never releases an unfinished physical query or permits a retry queue. */
internal class QueryAdmission(private val waitMillis: Long = 1500L) {
    private val business = AtomicBoolean(false)
    private val screenshot = AtomicBoolean(false)
    private val faultScreenshot = AtomicBoolean(false)
    private val faultNodes = AtomicBoolean(false)
    // Process lifetime, at most one admitted invocation. One queue cell only permits
    // handoff after the previous physical call has already completed.
    private val worker = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue<Runnable>(1)) { task ->
        Thread(task, "accessibility-query").apply { isDaemon = true }
    }

    init {
        require(waitMillis > 0)
    }

    fun <T> run(
        screenshotRequest: Boolean = false,
        purpose: CapturePurpose = CapturePurpose.BUSINESS,
        block: (() -> Boolean) -> AccessibilityReadResult<T>
    ): AccessibilityReadResult<T> {
        // Fault reads already run on the independent bounded evidence workers.
        // Never send them through the business deadline worker.
        if (screenshotRequest || purpose == CapturePurpose.FAULT_EVIDENCE) {
            val slot = when {
                !screenshotRequest -> faultNodes
                purpose == CapturePurpose.FAULT_EVIDENCE -> faultScreenshot
                else -> screenshot
            }
            if (!slot.compareAndSet(false, true)) return AccessibilityReadResult.Rejected(ReadRejection.BUSY)
            return try {
                block { true }
            } finally {
                slot.set(false)
            }
        }
        if (!business.compareAndSet(false, true)) return AccessibilityReadResult.Rejected(ReadRejection.BUSY)
        val start = System.nanoTime()
        val limit = TimeUnit.MILLISECONDS.toNanos(waitMillis)
        val abandoned = AtomicBoolean(false)
        fun remaining() = limit - (System.nanoTime() - start)
        fun current() = !abandoned.get() && remaining() > 0L
        fun expired() = AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME,
            queryStage = QueryStage.WAIT_DEADLINE.name)
        val task = FutureTask<AccessibilityReadResult<T>> {
            try {
                if (current()) block(::current) else expired()
            } finally {
                // Only this physical invocation can release the process-wide slot.
                business.set(false)
            }
        }
        try {
            worker.execute(task)
        } catch (failure: RuntimeException) {
            business.set(false)
            throw failure
        }
        return try {
            val result = task.get(remaining().coerceAtLeast(0L), TimeUnit.NANOSECONDS)
            if (current()) result else expired()
        } catch (_: TimeoutException) {
            expired()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            AccessibilityReadResult.Rejected(ReadRejection.STALE, queryStage = QueryStage.WAIT_INTERRUPTED.name)
        } catch (failure: ExecutionException) {
            throw (failure.cause ?: failure)
        } finally {
            // Do not cancel the FutureTask: its actual platform cleanup owns the slot.
            abandoned.set(true)
        }
    }
}

/** Counts attempts, not just successfully returned children; the clock is monotonic. */
internal class ReadBudget(
    private val maxNodes: Int = 1000,
    private val maxDepth: Int = 32,
    private val maxNanos: Long = 50_000_000L,
    private val clock: () -> Long = System::nanoTime,
    private val detailed: Boolean = false
) {
    init {
        require(maxNodes > 0 && maxDepth > 0 && maxNanos > 0)
    }

    private val start = clock()
    private var attempts = 0
    var reason: ReadRejection? = null
        private set
    var issueCount: Int = 0
        private set

    fun mark(reason: ReadRejection) {
        issueCount++
        if (this.reason == null || reason == ReadRejection.BUDGET_EXCEEDED) this.reason = reason
    }

    private fun exceed(reason: ReadRejection) {
        mark(if (detailed) reason else ReadRejection.BUDGET_EXCEEDED)
    }

    fun field(value: CharSequence?): String? {
        if (value == null) return null
        if (value.length > MAX_FIELD_CHARS) exceed(ReadRejection.BUDGET_FIELD)
        return value.subSequence(0, minOf(value.length, MAX_FIELD_CHARS)).toString()
    }

    fun timeAvailable(): Boolean {
        if (clock() - start < maxNanos) return true
        exceed(ReadRejection.BUDGET_TIME)
        return false
    }

    fun visit(depth: Int): Boolean {
        if (depth >= maxDepth) {
            exceed(ReadRejection.BUDGET_DEPTH)
            return false
        }
        if (attempts >= maxNodes) {
            exceed(ReadRejection.BUDGET_NODES)
            return false
        }
        if (!timeAvailable()) return false
        attempts++
        return true
    }

    fun <T> result(value: T): AccessibilityReadResult<T> {
        timeAvailable()
        return reason?.let { AccessibilityReadResult.Partial(value, it) } ?: AccessibilityReadResult.Success(value)
    }

    companion object {
        private const val MAX_FIELD_CHARS = 4096

        // Whole-tree reads have a distinct bounded budget; lightweight window and editor
        // queries keep their existing limits. A completed traversal returns immediately.
        fun fullTree(clock: () -> Long = System::nanoTime) =
            ReadBudget(maxNodes = 5000, maxDepth = 64, maxNanos = 1_500_000_000L,
                clock = clock, detailed = true)
    }
}
