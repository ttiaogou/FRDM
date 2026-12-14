package com.freedom.transactions.action

import com.freedom.accessibility.api.EditorTarget
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.*
import com.freedom.gesture.api.GestureStatus
import com.freedom.accessibility.api.PageSnapshot
import com.freedom.runtime.api.*
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** One caller-owned action checkpoint. Submitted is a local reservation, not physical dispatch. Unknown submission is never proof of non-dispatch. */
internal class ActionStep {
    @Volatile var submitted = false
        private set

    @Volatile var status: GestureStatus? = null
        private set

    var rejection: ActionResult.Reason? = null
        private set

    fun reserve() {
        submitted = true
        status = null
        rejection = null
    }

    fun settle(value: GestureStatus) {
        status = value
        if (value == GestureStatus.NOT_DISPATCHED) submitted = false
    }

    fun reject(reason: ActionResult.Reason): GestureStatus {
        rejection = reason
        settle(GestureStatus.NOT_DISPATCHED)
        return GestureStatus.NOT_DISPATCHED
    }

    /** Reset only the local checkpoint after independent return evidence. */
    fun reset() {
        submitted = false
        status = null
        rejection = null
    }
}

/** Per-transaction consumption of the existing runtime submission and exact receipt.
 * No independent authority, execution queue or physical release. */
internal class TransactionAction(private val runtime: PublicRuntime) {
    private class Pending(
        val auth: OperationAuthorization,
        val pageVersion: Long,
        val id: String,
        val step: ActionStep
    ) {
        val result = CompletableFuture<GestureStatus>()
    }

    private var pending: Pending? = null

    @Synchronized fun receipt(receipt: RuntimeActionReceipt) {
        val p = pending ?: return
        if (receipt.authorization === p.auth &&
            receipt.pageVersion == p.pageVersion &&
            receipt.result.id == p.id
        ) {
            // Consume the first exact receipt, including one arriving after the local wait.
            pending = null
            p.step.settle(receipt.result.status)
            p.result.complete(receipt.result.status)
        }
    }

    /** The owner no longer consumes this checkpoint; other pending steps remain untouched. */
    @Synchronized fun retire(step: ActionStep) {
        if (pending?.step === step) pending = null
    }

    /** Navigation decides from independent page evidence; runtime still owns the channel. */
    @Synchronized fun clearReturnCheckpoint(step: ActionStep): GestureStatus? {
        val status = step.status
        retire(step)
        step.reset()
        return status
    }

    private fun active(auth: OperationAuthorization) =
        !Thread.currentThread().isInterrupted && runtime.isCurrent(auth)

    fun tap(
        auth: OperationAuthorization,
        page: PageSnapshot,
        target: ScreenBounds,
        step: ActionStep,
        locateTarget: (PageSnapshot) -> ScreenBounds?
    ): GestureStatus {
        if (page.window.bounds.intersect(target) != target) return GestureStatus.NOT_DISPATCHED
        val rect = ScreenRect(target.left, target.top, target.right, target.bottom)
        return perform(
            auth, page, GestureIntent.Tap(rect, rect, 90L),
            step, "transaction-tap", locateTarget
        )
    }

    fun swipeUp(
        auth: OperationAuthorization,
        page: PageSnapshot,
        viewport: ScreenBounds,
        step: ActionStep,
        description: String = "profile-id-scroll",
        locateTarget: (PageSnapshot) -> ScreenBounds?
    ): GestureStatus {
        if (page.window.bounds.intersect(viewport) != viewport) return GestureStatus.NOT_DISPATCHED
        val rect = ScreenRect(viewport.left, viewport.top, viewport.right, viewport.bottom)
        return perform(
            auth, page, GestureIntent.VerticalSwipe(rect, VerticalSwipeDirection.UP, 520L),
            step, description, locateTarget
        )
    }

    private fun perform(
        auth: OperationAuthorization,
        page: PageSnapshot,
        intent: GestureIntent,
        step: ActionStep,
        description: String,
        locateTarget: (PageSnapshot) -> ScreenBounds?
    ): GestureStatus {
        if (step.submitted) return step.status ?: GestureStatus.UNKNOWN
        if (!active(auth) || !runtime.isPageCurrent(auth, page)) return GestureStatus.NOT_DISPATCHED
        val coordinate = runtime.gestureCoordinates(auth, page) ?: return GestureStatus.NOT_DISPATCHED
        return submit(
            auth, page,
            GestureIntentRequest(UUID.randomUUID().toString(), intent, GestureExecutionContext(coordinate), description),
            step, locateTarget = locateTarget
        )
    }

    /** Consume one action receipt; the runtime remains the only submission authority. */
    fun submit(
        auth: OperationAuthorization,
        page: PageSnapshot,
        request: GestureIntentRequest,
        step: ActionStep,
        expectedDraft: Pair<EditorTarget, String>? = null,
        locateTarget: (PageSnapshot) -> ScreenBounds?
    ): GestureStatus {
        val p = synchronized(this) {
            if (step.submitted) return step.status ?: GestureStatus.UNKNOWN
            Pending(auth, page.version, request.id, step).also {
                pending = it
                step.reserve()
            }
        }
        try {
            when (val submitted = runtime.submitAction(auth, page.version, request, expectedDraft, locateTarget)) {
                is ActionResult.Rejected -> return synchronized(this) {
                    if (p.result.isDone) p.result.getNow(GestureStatus.UNKNOWN)
                    else step.reject(submitted.reason)
                }
                is ActionResult.Submitted, is ActionResult.SubmissionUnknown -> Unit
            }
            if (p.result.isDone) return p.result.getNow(GestureStatus.UNKNOWN)
            // The caller's receipt wait is distinct from the engine callback budget.
            val limitMs = TimeUnit.SECONDS.toMillis(8)
            val waitId = { "transaction-action-receipt/${request.id}" }
            runtime.reportWaitFact(auth, waitId, RuntimeFactKind.WAIT_STARTED,
                { "AWAIT_ACTION_RECEIPT" to RuntimeFactOutcome.UNKNOWN }, waitObject = "TRANSACTION_ACTION_RECEIPT",
                waitLimitMs = limitMs, actionId = request.id)
            var received: GestureStatus? = null
            var endReason = "WAIT_ABORTED"
            return try {
                p.result.get(limitMs, TimeUnit.MILLISECONDS).also { received = it }
            } catch (_: TimeoutException) {
                endReason = "ACTION_RECEIPT_TIMEOUT"
                if (active(auth)) runtime.reportPageFact(auth, "ACTION_RECEIPT_TIMEOUT", RuntimeFactNature.FAULT)
                GestureStatus.UNKNOWN
            } catch (interrupted: InterruptedException) {
                endReason = "INTERRUPTED"
                throw interrupted
            } finally {
                runtime.reportWaitFact(auth, waitId, RuntimeFactKind.WAIT_ENDED, {
                    val status = received
                    val outcome = when (status) {
                        GestureStatus.COMPLETED -> RuntimeFactOutcome.SUCCESS
                        GestureStatus.CANCELLED -> RuntimeFactOutcome.CANCELLED
                        GestureStatus.UNKNOWN -> RuntimeFactOutcome.UNKNOWN
                        null -> if (endReason == "INTERRUPTED") RuntimeFactOutcome.CANCELLED else RuntimeFactOutcome.UNKNOWN
                        else -> RuntimeFactOutcome.FAILURE
                    }
                    (status?.name ?: endReason) to outcome
                }, actionId = request.id)
            }
        } finally {
            // Preserve late receipts only for their exact action/authorization.
            synchronized(this) {
                if (pending === p && (p.result.isDone || !step.submitted)) pending = null
            }
        }
    }

}
