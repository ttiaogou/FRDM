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

/** Last verified UTF-16 prefix length from initial or final readback, not intermediate write progress. */
data class InputResult(
    val status: InputStatus,
    val confirmedUtf16Length: Int = 0,
    val detail: String? = null
)

/** Native false receipt at the failed write; accepted prefix is not a readback. */
data class InputWriteFailure(
    val chunkNumber: Int,
    val chunkCount: Int,
    val acceptedPrefixLength: Int,
    val attemptedPrefixLength: Int,
    val draftLength: Int,
    val confirmedUtf16Length: Int,
    val actionStartElapsedMs: Long,
    val actionReturnElapsedMs: Long
)

/** Independent input tool. The task selects the actual editor in its own conversation.
 * The caller owns the node for the entire synchronous invocation and selects the editor before invoking the tool. No page acquisition or sending. */
class TextInput {
    private val execution = InputExecution()

    /** Off-main. A nonempty prefix must belong to the calling task's own draft; an empty editor starts from zero. */
    fun enter(
        target: AccessibilityNodeInfo,
        text: String,
        onProgress: (String) -> Unit = {},
        onSetTextFalse: (InputWriteFailure) -> Unit = {}
    ): InputResult = execution.enter(target, text, onProgress, onSetTextFalse)
}
