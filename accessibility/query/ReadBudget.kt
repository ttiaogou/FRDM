package com.freedom.accessibility.query

import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.ReadRejection
import com.freedom.accessibility.api.CapturePurpose
import java.util.concurrent.atomic.AtomicBoolean

/** Process-wide bounded admission, including reconnects. One business read,
 * one business screenshot, one fault screenshot and one fault tree read may be in flight independently.
 * The same platform capture implementation serves both; no queue or retry. */
internal class QueryAdmission {
    private val business = AtomicBoolean(false)
    private val screenshot = AtomicBoolean(false)
    private val faultScreenshot = AtomicBoolean(false)
    private val faultNodes = AtomicBoolean(false)

    fun <T> run(
        screenshotRequest: Boolean = false,
        purpose: CapturePurpose = CapturePurpose.BUSINESS,
        block: () -> AccessibilityReadResult<T>
    ): AccessibilityReadResult<T> {
        val busy = when {
            !screenshotRequest && purpose == CapturePurpose.FAULT_EVIDENCE -> faultNodes
            !screenshotRequest -> business
            purpose == CapturePurpose.FAULT_EVIDENCE -> faultScreenshot
            else -> screenshot
        }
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
