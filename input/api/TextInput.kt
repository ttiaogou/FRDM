package com.freedom.input.api

import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.EditorOperation
import com.freedom.accessibility.api.EditorOutcome
import com.freedom.accessibility.api.EditorTarget
import com.freedom.accessibility.api.ReadRejection
import com.freedom.input.execution.InputExecution
import com.freedom.runtime.api.OperationAuthorization
import com.freedom.runtime.api.PageSnapshot
import com.freedom.runtime.api.EditorRuntime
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

/** Last verified prefix length is historical evidence, not proof that it is still visible. */
data class InputResult(
    val status: InputStatus,
    val confirmedUtf16Length: Int = 0,
    val attemptedSegments: Int = 0,
    val lastWriteUnverified: Boolean = false,
    /** Source-confirmed execution fault, independent of the caller's retry decision. */
    val faultConfirmed: Boolean = false
)

/** Independent text input. Caller supplies current conversation identity and an editor selector;
 * it never supplies a platform writer, lease factory, raw node, or a sending action. */
class TextInput(
    private val runtime: EditorRuntime,
    private val onSegmentConfirmed: ((String, String, Int, Int, Int) -> Unit)? = null,
    private val onResult: ((String, String, Int, InputResult) -> Unit)? = null,
    private val onStarted: ((String, String, Int) -> Unit)? = null
) {
    private val execution = InputExecution<Request>(::access)

    private class Request(
        val authorization: OperationAuthorization,
        val select: (PageSnapshot) -> EditorTarget?,
        val cancelled: () -> Boolean
    ) {
        var binding: Triple<String, Int, Pair<String, String>>? = null
    }

    /** Off-main synchronous operation. The selector must confirm the same authorized conversation
     * on EACH fresh page, not merely the editor ID. A nonempty expectedPrefix is allowed only
     * when the calling transaction has established that this exact prefix belongs to its own input.
     * A focused editor can be prepared by the caller
     * through existing authorized physical gestures if required by the target app. */
    fun enter(
        authorization: OperationAuthorization,
        text: String,
        expectedPrefix: String = "",
        seed: Long? = null,
        isCancelled: () -> Boolean = { false },
        selectEditor: (PageSnapshot) -> EditorTarget?
    ): InputResult {
        val request = Request(authorization, selectEditor, isCancelled)
        if (onSegmentConfirmed == null && onResult == null && onStarted == null) {
            return execution.enter(request, expectedPrefix, text, seed, isCancelled = isCancelled)
        }
        // An invocation identity is diagnostic only; it neither grants nor rechecks write authority.
        val scope = authorization.diagnosticWaitScope
        val requestId = UUID.randomUUID().toString()
        return execution.enter(request, expectedPrefix, text, seed,
            onStarted = { onStarted?.invoke(scope, requestId, text.length) },
            onSegmentConfirmed = { confirmed, attempted ->
                onSegmentConfirmed?.invoke(scope, requestId, text.length, confirmed, attempted)
            },
            isCancelled = isCancelled
        ).also { result ->
            runCatching { onResult?.invoke(scope, requestId, text.length, result) }
        }
    }

    /** Final comparison on the exact supplied current page, with no write or refresh. */
    fun matches(
        authorization: OperationAuthorization,
        page: PageSnapshot,
        target: EditorTarget,
        expected: String
    ): Boolean =
        (runtime.operateEditor(authorization, page, target, EditorOperation.Read) as? EditorOutcome.Text)?.value == expected &&
            runtime.isPageCurrent(authorization, page)

    private fun access(
        request: Request,
        operation: EditorOperation
    ): EditorOutcome {
        fun reject(reason: EditorOutcome.Reason) = EditorOutcome.Rejected(reason)
        if (request.cancelled() || !runtime.isCurrent(request.authorization))
            return reject(EditorOutcome.Reason.CANCELLED)
        val page = when (val fresh = runtime.refreshPage()) {
            is AccessibilityReadResult.Success -> fresh.value
            is AccessibilityReadResult.Partial -> fresh.value.takeIf {
                fresh.reason == ReadRejection.BUDGET_FIELD &&
                    it.partialReason == fresh.reason &&
                    it.sampledRevisionsUnchanged == true &&
                    runtime.isPageCurrent(request.authorization, it)
            } ?: return reject(EditorOutcome.Reason.UNAVAILABLE)
            is AccessibilityReadResult.Rejected -> return reject(
                when (fresh.reason) {
                    ReadRejection.BUSY -> EditorOutcome.Reason.BUSY
                    ReadRejection.STALE, ReadRejection.NO_WINDOW, ReadRejection.NOT_TARGET -> EditorOutcome.Reason.TARGET_LOST
                    ReadRejection.NOT_AUTHORIZED, ReadRejection.DISCONNECTED -> EditorOutcome.Reason.CANCELLED
                    else -> EditorOutcome.Reason.UNAVAILABLE
                }
            )
        }
        if (page.generation != request.authorization.generation)
            return reject(EditorOutcome.Reason.TARGET_LOST)
        val target = request.select(page) ?: return reject(
            if (page.partialReason != null) EditorOutcome.Reason.UNAVAILABLE
            else EditorOutcome.Reason.TARGET_LOST
        )
        val binding = Triple(page.window.packageName, page.window.windowId, target.viewId to target.className)
        val original = request.binding
        if (original != null && original != binding) return reject(EditorOutcome.Reason.TARGET_LOST)
        request.binding = binding
        if (request.cancelled()) return reject(EditorOutcome.Reason.CANCELLED)
        return runtime.operateEditor(request.authorization, page, target, operation)
    }
}
