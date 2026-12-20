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
 * The caller selects a fresh owned editor for each step. The tool releases it after use. No page acquisition or sending by the input tool. */
class TextInput {
    private val execution = InputExecution()

    /** Off-main. A nonempty prefix must belong to the calling task's own draft; an empty editor starts from zero. */
    fun enter(
        acquireEditor: () -> AccessibilityNodeInfo?,
        text: String,
        onProgress: (String) -> Unit = {},
        onSetTextFalse: (AccessibilityNodeInfo, InputWriteFailure) -> Unit = { _, _ -> }
    ): InputResult = execution.enter(acquireEditor, text, onProgress, onSetTextFalse)
}
