package com.freedom.input.api

import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.input.execution.InputExecution

enum class InputStatus {
    COMPLETE,
    INVALID_REQUEST,
    NOT_WRITTEN,
    PARTIAL,
    TARGET_LOST,
    CONTENT_CONFLICT,
    CANCELLED,
    UNKNOWN,
    READ_UNAVAILABLE
}

/** Last verified prefix length is historical evidence, not proof that it is still visible. */
data class InputResult(
    val status: InputStatus,
    val confirmedUtf16Length: Int = 0,
    val attemptedSegments: Int = 0,
    val lastWriteUnverified: Boolean = false
)

/** Independent input tool. The task selects the actual editor in its own conversation.
 * The caller owns the node for the entire synchronous invocation and selects the editor before invoking the tool. No page acquisition or sending. */
class TextInput {
    private val execution = InputExecution()

    /** Off-main. A nonempty prefix must belong to the calling task's own draft; an empty editor starts from zero. */
    fun enter(
        target: AccessibilityNodeInfo,
        text: String,
        expectedPrefix: String = "",
        seed: Long? = null
    ): InputResult = execution.enter(target, expectedPrefix, text, seed)

    /** Compare actual editor contents; no write or page lookup. */
    fun matches(
        target: AccessibilityNodeInfo,
        expected: String
    ): Boolean = execution.matches(target, expected)
}
