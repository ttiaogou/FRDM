package com.freedom.accessibility.query

import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.ReadRejection
import com.freedom.accessibility.api.NodeSnapshot.FieldRead
import com.freedom.accessibility.api.QueryStage
import com.freedom.accessibility.api.QueryOperation
import com.freedom.accessibility.api.CapturePurpose
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/** Process-wide bounded admission, including reconnects. Observation queries and
 * action/editor queries have independent single-in-flight physical lifetimes.
 * Business screenshots, fault screenshots and fault trees retain their own slots.
 * A caller deadline never releases an unfinished physical query or permits a retry queue. */
internal class QueryAdmission(
    private val waitMillis: Long = 1500L,
    private val clock: () -> Long = System::nanoTime
) {
    private class QueryLane(name: String) {
        val occupied = AtomicBoolean(false)
        // One queue cell only permits handoff after the previous physical call completed.
        val worker = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
            ArrayBlockingQueue<Runnable>(1)) { task ->
            Thread(task, name).apply { isDaemon = true }
        }
    }

    private val observation = QueryLane("accessibility-query")
    private val action = QueryLane("accessibility-action-query")
    private val screenshot = AtomicBoolean(false)
    private val faultScreenshot = AtomicBoolean(false)
    private val faultNodes = AtomicBoolean(false)

    init {
        require(waitMillis > 0)
    }

    fun <T> run(
        screenshotRequest: Boolean = false,
        purpose: CapturePurpose = CapturePurpose.BUSINESS,
        operation: QueryOperation? = null,
        block: (() -> Boolean) -> AccessibilityReadResult<T>
    ): AccessibilityReadResult<T> {
        // Fault reads already run on the independent bounded evidence workers.
        // Never send them through the business deadline worker.
        val lane = if (!screenshotRequest && purpose == CapturePurpose.BUSINESS) {
            when (operation) {
                QueryOperation.ACTION_WINDOW, QueryOperation.EDITOR -> action
                else -> observation
            }
        } else null
        val slot = when {
            !screenshotRequest && purpose == CapturePurpose.FAULT_EVIDENCE -> faultNodes
            lane != null -> lane.occupied
            purpose == CapturePurpose.FAULT_EVIDENCE -> faultScreenshot
            else -> screenshot
        }
        if (!slot.compareAndSet(false, true)) return AccessibilityReadResult.Rejected(ReadRejection.BUSY)
        if (lane == null) {
            return try {
                block { true }
            } finally {
                slot.set(false)
            }
        }
        val start = clock()
        val limit = TimeUnit.MILLISECONDS.toNanos(waitMillis)
        val abandoned = AtomicBoolean(false)
        fun remaining() = limit - (clock() - start)
        fun current() = !abandoned.get() && remaining() > 0L
        fun expired() = AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME,
            queryStage = QueryStage.WAIT_DEADLINE.name)
        val task = FutureTask<AccessibilityReadResult<T>> {
            try {
                if (!current()) expired()
                else {
                    val result = block(::current)
                    // Certify completion at the producer, not when the waiting caller
                    // later gets CPU time. Truly late work still cannot be delivered.
                    if (current()) result else expired()
                }
            } finally {
                // Only this physical invocation can release the process-wide slot.
                slot.set(false)
            }
        }
        try {
            lane.worker.execute(task)
        } catch (failure: RuntimeException) {
            slot.set(false)
            throw failure
        }
        return try {
            task.get(remaining().coerceAtLeast(0L), TimeUnit.NANOSECONDS)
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
    private val maxNanos: Long? = 50_000_000L,
    private val clock: () -> Long = System::nanoTime,
    private val detailed: Boolean = false
) {
    init {
        require(maxNodes > 0 && maxDepth > 0 && (maxNanos == null || maxNanos > 0))
    }

    // Business whole-tree reads already have an enclosing admission deadline.
    // Only a reader without that deadline starts its own traversal clock.
    private val start = if (maxNanos != null) clock() else 0L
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

    fun field(omission: FieldRead? = null, read: () -> CharSequence?): Pair<String?, FieldRead> {
        if (omission != null) return null to omission
        val value = read() ?: return null to FieldRead.COMPLETE
        val truncated = value.length > MAX_FIELD_CHARS
        if (truncated) exceed(ReadRejection.BUDGET_FIELD)
        val captured = value.subSequence(0, minOf(value.length, MAX_FIELD_CHARS)).toString()
        return captured to if (truncated) FieldRead.TRUNCATED else FieldRead.COMPLETE
    }

    fun timeAvailable(): Boolean {
        if (maxNanos == null || clock() - start < maxNanos) return true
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

        // Fault trees retain their own time budget. Business trees consume the
        // enclosing query deadline instead of starting a later, unreachable timer.
        fun fullTree(
            maxNanos: Long? = 1_500_000_000L,
            clock: () -> Long = System::nanoTime
        ) = ReadBudget(maxNodes = 5000, maxDepth = 64, maxNanos = maxNanos,
            clock = clock, detailed = true)
    }
}
