package com.freedom.input.api

import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.input.execution.InputExecution
import java.util.UUID

enum class InputStatus {
    COMPLETE,
    INVALID_REQUEST,
    BUSY,
    NOT_WRITTEN,
    PARTIAL,
    TARGET_LOST,
    CONTENT_CONFLICT,
    CANCELLED,
    UNKNOWN,
    READ_UNAVAILABLE
}

internal object InputFactNature {
    const val NORMAL = "NORMAL"
    const val ANOMALY = "ANOMALY"
    const val FAULT = "FAULT"
}

/** Last verified prefix length is historical evidence, not proof that it is still visible. */
data class InputResult(
    val status: InputStatus,
    val confirmedUtf16Length: Int = 0,
    val attemptedSegments: Int = 0,
    val lastWriteUnverified: Boolean = false,
    /** Nature is assigned by the input operation that owns the result. */
    val nature: String = InputFactNature.NORMAL
)

/** Independent input tool. The task selects the actual editor in its own conversation.
 * The caller owns the node for the entire synchronous invocation and must cancel
 * when its conversation or user run is no longer valid. No page acquisition or sending. */
class TextInput(
    private val onSegmentConfirmed: ((String, String, Int, Int, Int) -> Unit)? = null,
    private val onResult: ((String, String, Int, InputResult) -> Unit)? = null,
    private val onStarted: ((String, String, Int) -> Unit)? = null
) {
    private val execution = InputExecution()

    /** Off-main. A nonempty prefix must belong to the calling task's own draft. */
    fun enter(
        target: AccessibilityNodeInfo,
        text: String,
        expectedPrefix: String = "",
        seed: Long? = null,
        diagnosticScope: String,
        isCancelled: () -> Boolean
    ): InputResult {
        if (onSegmentConfirmed == null && onResult == null && onStarted == null) {
            return execution.enter(target, expectedPrefix, text, seed, isCancelled = isCancelled)
        }
        val scope = diagnosticScope
        val requestId = UUID.randomUUID().toString()
        return execution.enter(target, expectedPrefix, text, seed,
            onStarted = onStarted?.let { sink -> { sink(scope, requestId, text.length) } },
            onSegmentConfirmed = onSegmentConfirmed?.let { sink ->
                { confirmed, attempted -> sink(scope, requestId, text.length, confirmed, attempted) }
            },
            isCancelled = isCancelled
        ).also { result ->
            onResult?.let { sink -> runCatching { sink(scope, requestId, text.length, result) } }
        }
    }

    /** Compare actual editor contents; no write or page lookup. */
    fun matches(
        target: AccessibilityNodeInfo,
        expected: String,
        isCancelled: () -> Boolean
    ): Boolean = execution.matches(target, expected, isCancelled)
}
