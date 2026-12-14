package com.freedom.input.api

import com.freedom.accessibility.api.AccessibilityClient
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.EditorDispatchGuard
import com.freedom.accessibility.api.PageSnapshot
import com.freedom.accessibility.api.EditorOperation
import com.freedom.accessibility.api.EditorOutcome
import com.freedom.accessibility.api.EditorTarget
import com.freedom.accessibility.api.ReadRejection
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
    val nature: String = InputFactNature.NORMAL,
    val readReason: ReadRejection? = null,
    val queryStage: String? = null
)

/** Independent text input. Caller supplies current conversation identity and an editor selector;
 * it never supplies a platform writer, raw node, or a sending action. */
class TextInput(
    private val accessibility: AccessibilityClient,
    private val onSegmentConfirmed: ((String, String, Int, Int, Int) -> Unit)? = null,
    private val onResult: ((String, String, Int, InputResult) -> Unit)? = null,
    private val onStarted: ((String, String, Int) -> Unit)? = null
) {
    private val execution = InputExecution<Request>(::access)

    private class Request(
        val select: (PageSnapshot) -> EditorTarget?,
        val cancelled: () -> Boolean
    ) {
        var binding: Triple<String, Int, Pair<String, String>>? = null
        var page: PageSnapshot? = null
    }

    /** Off-main synchronous operation. The selector must confirm the same conversation
     * on EACH fresh page, not merely the editor ID. A nonempty expectedPrefix is allowed only
     * when the calling transaction has established that this exact prefix belongs to its own input.
     * A focused editor can be prepared by the caller
     * through existing physical gestures if required by the target app. */
    fun enter(
        text: String,
        expectedPrefix: String = "",
        seed: Long? = null,
        diagnosticScope: String,
        isCancelled: () -> Boolean,
        selectEditor: (PageSnapshot) -> EditorTarget?
    ): InputResult {
        val request = Request(selectEditor, isCancelled)
        if (onSegmentConfirmed == null && onResult == null && onStarted == null) {
            return execution.enter(request, expectedPrefix, text, seed, isCancelled = isCancelled)
        }
        // An invocation identity is diagnostic only; it neither grants nor rechecks write authority.
        val scope = diagnosticScope
        val requestId = UUID.randomUUID().toString()
        return execution.enter(request, expectedPrefix, text, seed,
            onStarted = onStarted?.let { sink -> { sink(scope, requestId, text.length) } },
            onSegmentConfirmed = onSegmentConfirmed?.let { sink ->
                { confirmed, attempted -> sink(scope, requestId, text.length, confirmed, attempted) }
            },
            isCancelled = isCancelled
        ).also { result ->
            onResult?.let { sink -> runCatching { sink(scope, requestId, text.length, result) } }
        }
    }

    /** Final comparison on the exact supplied current page, with no write or refresh. */
    fun matches(
        page: PageSnapshot,
        target: EditorTarget,
        expected: String,
        isCancelled: () -> Boolean
    ): Boolean =
        (operate(page, target, EditorOperation.Read, isCancelled) as? EditorOutcome.Text)?.value == expected &&
            !isCancelled() && page.isCurrent(accessibility.status())

    private fun operate(
        page: PageSnapshot,
        target: EditorTarget,
        operation: EditorOperation,
        isCancelled: () -> Boolean
    ): EditorOutcome {
        fun rejected(): EditorOutcome.Rejected? = when {
            isCancelled() -> EditorOutcome.Rejected(EditorOutcome.Reason.CANCELLED)
            !page.isCurrent(accessibility.status()) -> EditorOutcome.Rejected(
                EditorOutcome.Reason.UNAVAILABLE, readReason = ReadRejection.STALE)
            else -> null
        }
        rejected()?.let { return it }
        return accessibility.accessEditor(page.window, target, operation, EditorDispatchGuard { dispatch ->
            rejected() ?: dispatch()
        })
    }

    private fun access(
        request: Request,
        operation: EditorOperation
    ): EditorOutcome {
        fun reject(reason: EditorOutcome.Reason) = EditorOutcome.Rejected(reason)
        if (request.cancelled()) return reject(EditorOutcome.Reason.CANCELLED)
        val previous = request.page
        val fresh = if (operation is EditorOperation.Replace && previous != null &&
            previous.isCurrent(accessibility.status())) AccessibilityReadResult.Success(previous)
        else accessibility.readPage(includeText = true)
        val page = when (fresh) {
            is AccessibilityReadResult.Success -> fresh.value
            is AccessibilityReadResult.Partial -> fresh.value.takeIf {
                fresh.reason == ReadRejection.BUDGET_FIELD &&
                    it.partialReason == fresh.reason &&
                    it.sampledRevisionsUnchanged == true &&
                    it.isCurrent(accessibility.status())
            } ?: return EditorOutcome.Rejected(EditorOutcome.Reason.UNAVAILABLE,
                readReason = fresh.reason, queryStage = fresh.queryStage)
            is AccessibilityReadResult.Rejected -> return EditorOutcome.Rejected(
                when {
                    request.cancelled() ||
                        fresh.queryStage == "WAIT_INTERRUPTED" ||
                        fresh.reason in setOf(ReadRejection.NOT_AUTHORIZED, ReadRejection.AUTHORIZATION_UNKNOWN,
                            ReadRejection.DISCONNECTED) -> EditorOutcome.Reason.CANCELLED
                    fresh.reason == ReadRejection.BUSY -> EditorOutcome.Reason.BUSY
                    fresh.reason in setOf(ReadRejection.NO_WINDOW, ReadRejection.NOT_TARGET) ->
                        EditorOutcome.Reason.TARGET_LOST
                    else -> EditorOutcome.Reason.UNAVAILABLE
                },
                readReason = fresh.reason, queryStage = fresh.queryStage
            )
        }
        if (previous != null && (page.sampledStatus.connectionGeneration != previous.sampledStatus.connectionGeneration ||
                page.sampledStatus.configurationGeneration != previous.sampledStatus.configurationGeneration))
            return reject(EditorOutcome.Reason.CANCELLED)
        val target = request.select(page) ?: return EditorOutcome.Rejected(
            if (page.partialReason != null) EditorOutcome.Reason.UNAVAILABLE
            else EditorOutcome.Reason.TARGET_LOST,
            readReason = page.partialReason,
            queryStage = (fresh as? AccessibilityReadResult.Partial)?.queryStage
        )
        val binding = Triple(page.window.packageName, page.window.windowId, target.viewId to target.className)
        val original = request.binding
        if (original != null && original != binding) return reject(EditorOutcome.Reason.TARGET_LOST)
        request.binding = binding
        request.page = page
        return operate(page, target, operation, request.cancelled)
    }
}
