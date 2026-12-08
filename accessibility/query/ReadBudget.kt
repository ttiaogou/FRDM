package com.freedom.accessibility.query

import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.ReadRejection
import java.util.concurrent.atomic.AtomicBoolean

/** No waiting queue: one platform query for the entire process, including reconnects. */
internal class QueryAdmission {
    private val busy = AtomicBoolean(false)

    fun <T> run(block: () -> AccessibilityReadResult<T>): AccessibilityReadResult<T> {
        if (!busy.compareAndSet(false, true)) return AccessibilityReadResult.Rejected(ReadRejection.BUSY)
        return try {
            block()
        } finally {
            busy.set(false)
        }
    }
}

/** Counts attempts, not just successfully returned children; the clock is monotonic. */
internal class ReadBudget(
    private val maxNodes: Int = 1000,
    private val maxDepth: Int = 32,
    private val maxNanos: Long = 50_000_000L,
    private val clock: () -> Long = System::nanoTime
) {
    init {
        require(maxNodes > 0 && maxDepth > 0 && maxNanos > 0)
    }

    private val start = clock()
    private var attempts = 0
    var reason: ReadRejection? = null
        private set

    fun mark(reason: ReadRejection) {
        if (this.reason == null || reason == ReadRejection.BUDGET_EXCEEDED) this.reason = reason
    }

    fun timeAvailable(): Boolean {
        if (clock() - start < maxNanos) return true
        mark(ReadRejection.BUDGET_EXCEEDED)
        return false
    }

    fun visit(depth: Int): Boolean {
        if (depth >= maxDepth || attempts >= maxNodes || !timeAvailable()) {
            mark(ReadRejection.BUDGET_EXCEEDED)
            return false
        }
        attempts++
        return true
    }

    fun <T> result(value: T): AccessibilityReadResult<T> {
        timeAvailable()
        return reason?.let { AccessibilityReadResult.Partial(value, it) } ?: AccessibilityReadResult.Success(value)
    }
}
