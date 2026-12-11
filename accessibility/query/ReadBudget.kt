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
import java.util.concurrent.atomic.AtomicReference

/** Process-wide bounded admission, including reconnects. Business reads/editor queries,
 * business screenshots, fault screenshots and fault trees have independent single-in-flight slots.
 * A caller deadline never releases an unfinished physical query or permits a retry queue. */
internal class QueryAdmission(private val waitMillis: Long = 1500L) {
    private enum class WaitState { WAITING, TIMED_OUT, ABANDONED }
    private class BusinessQuery {
        val waitState = AtomicReference(WaitState.WAITING)
    }
    private val business = AtomicReference<BusinessQuery?>(null)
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
        val slot = when {
            !screenshotRequest && purpose == CapturePurpose.FAULT_EVIDENCE -> faultNodes
            !screenshotRequest -> null
            purpose == CapturePurpose.FAULT_EVIDENCE -> faultScreenshot
            else -> screenshot
        }
        if (slot != null) {
            if (!slot.compareAndSet(false, true)) return AccessibilityReadResult.Rejected(ReadRejection.BUSY)
            return try {
                block { true }
            } finally {
                slot.set(false)
            }
        }
        val invocation = BusinessQuery()
        val occupied = business.getAndUpdate { it ?: invocation }
        if (occupied != null) {
            val expiredOwner = occupied.waitState.get() == WaitState.TIMED_OUT && business.get() === occupied
            return AccessibilityReadResult.Rejected(ReadRejection.BUSY,
                queryStage = QueryStage.TIMED_OUT_SLOT_OCCUPIED.name.takeIf { expiredOwner })
        }
        val start = System.nanoTime()
        val limit = TimeUnit.MILLISECONDS.toNanos(waitMillis)
        fun remaining() = limit - (System.nanoTime() - start)
        fun current() = invocation.waitState.get() == WaitState.WAITING && remaining() > 0L
        fun expired() = AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME,
            queryStage = QueryStage.WAIT_DEADLINE.name)
        fun callerExpired(): AccessibilityReadResult.Rejected {
            invocation.waitState.set(WaitState.TIMED_OUT)
            return expired()
        }
        val task = FutureTask<AccessibilityReadResult<T>> {
            try {
                if (current()) block(::current) else expired()
            } finally {
                // Only this physical invocation can release the process-wide slot.
                business.compareAndSet(invocation, null)
            }
        }
        try {
            worker.execute(task)
        } catch (failure: RuntimeException) {
            business.compareAndSet(invocation, null)
            throw failure
        }
        return try {
            val result = task.get(remaining().coerceAtLeast(0L), TimeUnit.NANOSECONDS)
            if (current()) result else callerExpired()
        } catch (_: TimeoutException) {
            callerExpired()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            AccessibilityReadResult.Rejected(ReadRejection.STALE, queryStage = QueryStage.WAIT_INTERRUPTED.name)
        } catch (failure: ExecutionException) {
            throw (failure.cause ?: failure)
        } finally {
            // Do not cancel the FutureTask: its actual platform cleanup owns the slot.
            invocation.waitState.compareAndSet(WaitState.WAITING, WaitState.ABANDONED)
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
