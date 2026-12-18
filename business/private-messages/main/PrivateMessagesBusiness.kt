package com.freedom.business.privatemessages

import com.freedom.observation.api.Observation
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationResult
import com.freedom.observation.event.ObservationCorrelation
import com.freedom.observation.event.RoundOrigin
import com.freedom.observation.event.ObservationCyclePhase

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.conversation.api.ConversationVisits
import com.freedom.conversation.api.ConversationScope
import com.freedom.conversation.api.ConversationDataException
import com.freedom.conversation.api.PrivateReplyFollowUps
import com.freedom.conversation.api.VisitCheckpoint
import com.freedom.conversation.api.Unread
import com.freedom.transactions.conversation.ConversationEntry
import com.freedom.transactions.conversation.ConversationTransaction
import com.freedom.transactions.message.MessageMode
import com.freedom.transactions.message.MessageRequest
import com.freedom.transactions.message.MessageTarget
import com.freedom.transactions.message.MessageTransaction
import com.freedom.transactions.message.MessageOutcome
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.*
import com.freedom.gesture.api.*
import com.freedom.gesture.api.ActionStep
import com.freedom.transactions.page.selectedMainTab
import com.freedom.transactions.page.nativeActive
import java.util.UUID

/** Selected row and its durable visit intent have one owner: this traversal. */
internal class SessionSelection(
    val hint: RowHint,
    val unread: Unread,
    var visit: VisitCheckpoint?,
    val historical: Boolean
) {
    val taskId = visit?.taskId ?: UUID.randomUUID().toString()
    val newVisit = visit == null
}

internal enum class FactNature { NORMAL, FAULT }

internal sealed interface Decision {
    data class Wait(
        val reason: String
    ) : Decision

    data class Scroll(
        val direction: VerticalSwipeDirection,
        val bounds: Rect
    ) : Decision

    data object Select : Decision

    data class HistoryExhausted(
        val absent: List<VisitCheckpoint>
    ) : Decision

    data class Deferred(val reason: String, val nature: FactNature = FactNature.NORMAL) : Decision

    data object Done : Decision
}

private fun scrollDecision(
    inbox: Inbox,
    direction: VerticalSwipeDirection
): Decision {
    val available = if (direction == VerticalSwipeDirection.UP) inbox.forward
    else inbox.backward
    val b = inbox.scrollRegion ?: return Decision.Deferred("SCROLL_REGION_UNAVAILABLE")
    return if (available != false) Decision.Scroll(direction, b)
    else Decision.Deferred("SCROLL_CAPABILITY_UNCONFIRMED")
}

internal class Traversal {
    private enum class Phase { SEEK_READ_BOUNDARY, SCAN_UP, HISTORY_DOWN, DONE }

    private var phase = Phase.SEEK_READ_BOUNDARY

    var deferred = false
        private set
    var selection: SessionSelection? = null
        private set

    fun defer() { deferred = true }

    private fun select(row: InboxRow, visit: VisitCheckpoint?, historical: Boolean = false): Decision.Select {
        selection = SessionSelection(row.hint, row.badge.status, visit, historical)
        return Decision.Select
    }

    fun returned(hint: RowHint): Boolean {
        val current = selection ?: return false
        if (current.hint != hint) return false
        selection = null
        return true
    }

    fun next(
        inbox: Inbox,
        history: List<VisitCheckpoint> = emptyList()
    ): Decision {
        if (selection != null) return Decision.Wait("CHILD_RETURN_PENDING")
        if (phase == Phase.DONE) return Decision.Done
        if (phase == Phase.HISTORY_DOWN) return historical(inbox, history)
        if (phase == Phase.SEEK_READ_BOUNDARY) {
            if (!inbox.readBoundary && !inbox.bottom)
                return scrollDecision(inbox, VerticalSwipeDirection.UP)
            phase = Phase.SCAN_UP
        }

        val candidate = inbox.rows.asReversed().firstOrNull {
            it.full && it.target != null && it.badge.status == Unread.UNREAD &&
                it.hint !in inbox.duplicates
        }
        if (candidate != null) {
            val old = history.filter {
                it.rowKey == candidate.hint.rowKey &&
                    it.nameKey == candidate.hint.nameKey
            }
            if (old.size > 1) {
                return Decision.Deferred("VISIT_HINT_AMBIGUOUS")
            }
            return select(candidate, old.singleOrNull())
        }
        // A local unread/identity/target problem defers only that row, not the rest of the list.
        if (inbox.rows.any { it.full && it.badge.status == Unread.UNREAD }) defer()
        if (inbox.top) {
            if (history.isNotEmpty()) {
                phase = Phase.HISTORY_DOWN
                return historical(inbox, history)
            }
            phase = Phase.DONE
            return Decision.Done
        }
        return scrollDecision(inbox, VerticalSwipeDirection.DOWN)
    }

    /** Runs only after ordinary unread traversal has independently reached the top.
     * No nickname or row digest is ever promoted to a platform ID. */
    private fun historical(
        inbox: Inbox,
        history: List<VisitCheckpoint>
    ): Decision {
        val remaining = history
        if (remaining.isEmpty()) {
            phase = Phase.DONE;
            return Decision.Done
        }
        val duplicates = inbox.duplicates
        if (inbox.anonymous || !inbox.hasFullRow) return Decision.Deferred("HISTORY_ROWS_UNAVAILABLE")
        for (row in inbox.rows) {
            if (!row.full || row.target == null || row.badge.status == Unread.UNKNOWN || row.hint in duplicates) {
                if (remaining.any { it.nameKey == row.hint.nameKey }) return Decision.Deferred("HISTORY_ROW_UNAVAILABLE")
                continue
            }
            val matches = remaining.filter { v ->
                v.nameKey == row.hint.nameKey &&
                    (v.rowKey == row.hint.rowKey || v.contactId != null)
            }
            if (matches.size > 1) return Decision.Deferred("VISIT_HINT_AMBIGUOUS")
            val v = matches.singleOrNull() ?: continue
            // Same-name fallback is allowed only for an already verified contact. The
            // detail transaction captures and compares that contact ID from the list avatar before entry.
            val candidates = inbox.rows.filter { r ->
                r.hint.nameKey == v.nameKey &&
                    (r.hint.rowKey == v.rowKey || v.contactId != null)
            }
            if (candidates.size != 1) return Decision.Deferred("VISIT_HINT_AMBIGUOUS")
            return select(row, v, true)
        }
        if (inbox.bottom) {
            phase = Phase.DONE
            val absent = remaining
            return Decision.HistoryExhausted(absent)
        }
        return scrollDecision(inbox, VerticalSwipeDirection.UP)
    }


}

/** One private inbox worker step, driven by this business's real facts and user lifetime. */
class PrivateMessagesBusiness(
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val data: ConversationVisits,
    private val createConversation: (String, ConversationEntry) -> ConversationTransaction,
    private val createMessage: (String, MessageTarget) -> MessageTransaction,
    private val observation: Observation?,
    private val followUps: PrivateReplyFollowUps
) {
    private val configuration = PrivateReplyConfiguration(service)

    private fun reconcileFollowUps(scope: ConversationScope, settings: PrivateReplyConfiguration.Settings): PrivateReplyFollowUps.Progress {
        val saved = followUps.privateReplyProgress(scope)
        val withdrawImage = settings.image == 0 &&
            saved.image == PrivateReplyFollowUps.Status.PENDING && saved.imageAttempt == null
        val withdrawInterception = settings.interception == 0 &&
            saved.interception == PrivateReplyFollowUps.Status.PENDING
        val progress = if (withdrawImage || withdrawInterception)
            followUps.withdrawPrivateFollowUps(scope, withdrawImage, withdrawInterception)
        else saved
        val imageDue = settings.image > 0 && progress.count >= settings.image &&
            progress.image == PrivateReplyFollowUps.Status.NOT_DUE &&
            progress.interception != PrivateReplyFollowUps.Status.COMPLETED
        val interceptionDue = settings.interception > 0 &&
            progress.count >= settings.interception &&
            progress.interception == PrivateReplyFollowUps.Status.NOT_DUE &&
            progress.image != PrivateReplyFollowUps.Status.PENDING
        return if (imageDue || interceptionDue)
            followUps.armPrivateFollowUps(scope, imageDue, interceptionDue)
        else progress
    }
    private val id = "private-messages"
    @Volatile private var roundIdentity: String? = null

    /** Positive departure, not absence of an entry or a child-page fingerprint. */
    internal fun departureConfirmed(page: AccessibilityNodeInfo): Boolean {
        if (!nativeActive(page)) return false
        if (selectedMainTab(page)?.let { it != "maintab_layout_chat" } == true) return true
        var reason = ""
        Inbox.matches(page) { reason = it }
        return reason == "INBOX_OTHER_TAB_CONFIRMED"
    }


    /** Read at the actual local decision. */
    @Suppress("DEPRECATION")
    fun execute() {
        while (true) {
            var page: AccessibilityNodeInfo? = null
            try {
                val root = service.rootInActiveWindow ?: return
                page = root
                if (root.packageName?.toString() != "com.immomo.momo" ||
                    roundIdentity != null && departureConfirmed(root)) {
                    if (roundIdentity != null) stopRound("ROUND_DEFERRED")
                    return
                }
                if (!nativeActive(root)) return
                if (roundIdentity == null) {
                    pending = null
                    val rejection = admissionRejection(root)
                    if (rejection != null) return
                    traversal = Traversal()
                    roundIdentity = UUID.randomUUID().toString()
                    report("ROUND_STARTED", phase = ObservationCyclePhase.START)
                }
                val progressed = drive(root)
                if (roundIdentity == null) return
                if (progressed) continue
                return
            } finally {
                page?.recycle()
            }
        }
    }

    private fun report(reason: String, nature: FactNature = FactNature.NORMAL,
                       phase: ObservationCyclePhase = ObservationCyclePhase.STEP) {
        val round = roundIdentity
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromBusiness("private-messages", round,
                reason, phase, nature == FactNature.FAULT), occurredAtNanos = System.nanoTime())
        } }
    }

    fun admissionRejection(page: AccessibilityNodeInfo): String? {
        var reason = "INBOX_ANCHOR_STRUCTURE"
        return if (Inbox.matches(page) { reason = it }) null else reason
    }

    private var traversal: Traversal? = null

    private class Flight(
        val selection: SessionSelection,
        val child: ConversationTransaction,
        var request: MessageRequest
    ) {
        var receipt: Boolean? = null
        var message: MessageTransaction? = null
        var outcome: MessageOutcome? = null
        var followUp: PrivateFollowUpTransaction? = null
        var target: MessageTarget? = null
    }

    private fun executeFollowUps(visit: Flight, target: MessageTarget, settings: PrivateReplyConfiguration.Settings?): PrivateFollowUpResult? {
        val scope = target.scope
        val store = followUps
        repeat(2) {
            val child = visit.followUp ?: run {
                if (settings == null) return null
                val progress = reconcileFollowUps(scope, settings)
                val image = progress.image == PrivateReplyFollowUps.Status.PENDING
                if (image) {
                    if (settings.image == 0 && progress.imageAttempt == null) return null
                    if (progress.imageAttempt == null && settings.resources.size != 1)
                        return PrivateFollowUpResult(PrivateFollowUpResult.Status.FAILED, true, "IMAGE_RESOURCE_COUNT_UNAVAILABLE")
                } else if (progress.interception != PrivateReplyFollowUps.Status.PENDING ||
                    settings.interception == 0) return null
                val page = service.rootInActiveWindow
                val confirmed = try {
                    page != null && nativeActive(page) && target.parentMatches(page)
                } finally { page?.recycle() }
                if (!confirmed)
                    return PrivateFollowUpResult(PrivateFollowUpResult.Status.FAILED, false, "FOLLOW_UP_SOURCE_UNCONFIRMED")
                val origin = RoundOrigin(id, checkNotNull(roundIdentity), null)
                val next = if (image) ImageSendTransaction(service, gesture, progress.imageAttempt,
                    { store.reservePrivateImage(scope, it) }, { store.releasePrivateImage(scope, it) },
                    target::parentMatches, observation, origin)
                else InterceptionTransaction(service, gesture, target::parentMatches, observation, origin)
                next.also { visit.followUp = it }
            }
            val receipt = child.executeWorker()
            if (!receipt.finished) return receipt
            visit.followUp = null
            val image = child is ImageSendTransaction
            val checkpoint = (child as? ImageSendTransaction)?.checkpoint
            if (receipt.status != PrivateFollowUpResult.Status.COMPLETED || !receipt.returnedToParent) {
                if (image && (settings == null || settings.interception > 0) &&
                    (receipt.status == PrivateFollowUpResult.Status.UNKNOWN || checkpoint != null)) {
                    try {
                        store.withdrawPrivateFollowUps(scope, image = false, interception = true)
                    } catch (_: ConversationDataException) {
                        return receipt.copy(reason = "IMAGE_INTERCEPTION_CANCEL_UNCONFIRMED")
                    }
                }
                return receipt
            }
            val recorded = try {
                store.completePrivateFollowUp(scope, image, checkpoint)
            } catch (_: ConversationDataException) { false }
            if (!recorded)
                return PrivateFollowUpResult(PrivateFollowUpResult.Status.FAILED, true, "FOLLOW_UP_RECORD_UNCONFIRMED")
        }
        return null
    }

    private fun finishFollowUpFailure(visit: Flight, result: PrivateFollowUpResult): Boolean? {
        if (!result.finished) return null
        visit.outcome = when (result.status) {
            PrivateFollowUpResult.Status.UNKNOWN -> MessageOutcome.SEND_UNKNOWN
            PrivateFollowUpResult.Status.CANCELLED -> MessageOutcome.CANCELLED
            else -> MessageOutcome.FAILED
        }
        report(result.reason, FactNature.FAULT)
        if (!result.returnedToParent) {
            val page = service.rootInActiveWindow
            val returned = try {
                page != null && nativeActive(page) &&
                    (visit.target?.parentMatches(page) == true || Inbox.matches(page))
            } finally { page?.recycle() }
            if (!returned) {
                report("FOLLOW_UP_RETURN_UNCONFIRMED", FactNature.FAULT)
                return false
            }
        }
        return finishMessageVisit(visit)
    }

    private fun finishMessageVisit(visit: Flight): Boolean? {
        val target = visit.target
        if (target != null && visit.outcome in setOf(MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED)) {
            val settings = configuration.read()
            if (settings == null) report("FOLLOW_UP_CONFIGURATION_UNAVAILABLE", FactNature.FAULT)
            val result = executeFollowUps(visit, target, settings)
            if (result != null) return finishFollowUpFailure(visit, result)
            if (settings != null && settings.interception > 0 &&
                followUps.privateReplyProgress(target.scope).interception == PrivateReplyFollowUps.Status.PENDING)
                return null
        }
        // Follow-ups are finished; a pending list return must not re-enter them.
        visit.target = null
        val returned = visit.child.returnToList()
        if (returned == false) report("CONVERSATION_RETURN_UNCONFIRMED", FactNature.FAULT)
        return returned
    }

    private fun advanceVisit(visit: Flight): Boolean {
        visit.receipt = visitConversation(visit) ?: return false
        return true
    }

    private fun visitConversation(visit: Flight): Boolean? = try {
        executeVisit(visit)
    } catch (failure: ConversationDataException) {
        val image = visit.followUp as? ImageSendTransaction
        visit.followUp = null
        val reason = "FOLLOW_UP_DATA_${failure.code}"
        val status = if (image?.checkpoint != null)
            PrivateFollowUpResult.Status.UNKNOWN else PrivateFollowUpResult.Status.FAILED
        finishFollowUpFailure(visit, PrivateFollowUpResult(status, false, reason))
    }

    private fun executeVisit(visit: Flight): Boolean? {
        val child = visit.child
        if (visit.outcome != null)
            return finishMessageVisit(visit)
        val message = visit.message ?: run {
            val target = visit.target ?: run {
                val (target, failure) = child.enter()
                if (failure != null) {
                    if (!failure.finished) return null
                    visit.outcome = MessageOutcome.valueOf(failure.outcome.name)
                    return failure.returnedToParent
                }
                (target ?: return null).also { visit.target = it }
            }
            val settings = configuration.read()
            val followUp = executeFollowUps(visit, target, settings)
            if (followUp != null) return finishFollowUpFailure(visit, followUp)
            val progress = followUps.privateReplyProgress(target.scope)
            when (progress.interception) {
                PrivateReplyFollowUps.Status.COMPLETED -> {
                    if (visit.request.taskId in progress.unresolvedTextTaskIds)
                        visit.request = MessageRequest(visit.request.taskId, visit.request.mode,
                            resumeOnly = true, readOnlyRecovery = true)
                    else {
                        visit.outcome = MessageOutcome.NO_REPLY
                        return finishMessageVisit(visit)
                    }
                }
                PrivateReplyFollowUps.Status.PENDING ->
                    if (settings != null && settings.interception > 0) return null
                PrivateReplyFollowUps.Status.NOT_DUE -> Unit
            }
            createMessage(checkNotNull(roundIdentity), target).also { visit.message = it }
        }
        val result = message.execute(visit.request)
        if (!result.finished) return null
        visit.outcome = result.outcome
        visit.message = null
        if (!result.returnedToParent) return false
        return finishMessageVisit(visit)
    }

    private var flight: Flight? = null

    private fun list(page: AccessibilityNodeInfo) = Inbox.read(page)

    private fun visits() = data.pendingVisits(id, "com.immomo.momo")

    /** Existing scroll checkpoint: physical receipt and fresh viewport evidence are separate. */
    internal class Pending(
        val position: List<Pair<RowHint, Rect>>,
        val direction: VerticalSwipeDirection
    ) {
        val action = ActionStep()
        val status: GestureStatus? get() = action.status
        /** Called after the exact physical request drains and a fresh page is read. */
        fun check(inbox: Inbox): Decision.Deferred? {
            val edge = if (direction == VerticalSwipeDirection.UP) inbox.bottom else inbox.top
            if (status == GestureStatus.NOT_DISPATCHED || position != inbox.position || edge) return null
            // The drained action and actual post-action viewport show no progress.
            // End this round without calling the action successful or replaying it.
            return Decision.Deferred("SCROLL_NO_PROGRESS",
                nature = if (status == GestureStatus.CANCELLED) FactNature.NORMAL else FactNature.FAULT)
        }
    }

    @Volatile private var pending: Pending? = null

    private fun stopRound(reason: String = "ROUND_ABORTED", nature: FactNature = FactNature.NORMAL) {
        if (roundIdentity != null) report(reason, nature, phase = when (reason) {
            "ROUND_COMPLETE" -> ObservationCyclePhase.COMPLETE
            "ROUND_DEFERRED" -> ObservationCyclePhase.DEFERRED
            else -> ObservationCyclePhase.ABORT
        })
        roundIdentity = null
        flight = null
        try {
            pending?.let { gesture.retire(it.action) }
        } finally {
            pending = null
            traversal = null
        }
    }

    private fun settleScroll(inbox: Inbox): Decision? {
        val p = pending ?: return null
        if (p.status == null || (p.status != GestureStatus.NOT_DISPATCHED &&
                p.action.resultNotBeforeMillis < 0L)) return Decision.Wait("SCROLL_RECEIPT_PENDING")
        val result = p.check(inbox)
        pending = null
        return result
    }

    private fun submitScroll(inbox: Inbox, next: Decision.Scroll): Boolean {
        val page = inbox.page
        if (!nativeActive(page) || pending != null) return false
        val coordinates = gesture.coordinates() ?: return false
        val b = next.bounds
        val action = UUID.randomUUID().toString()
        val p = Pending(inbox.position, next.direction)
        pending = p
        val request = GestureIntentRequest(action,
            GestureIntent.VerticalSwipe(ScreenRect(b.left, b.top, b.right, b.bottom), next.direction, 520L),
            GestureExecutionContext(coordinates), "private-list-scroll")
        val status = gesture.submitDirect(service, page, request, p.action) { fresh ->
            list(fresh)?.let { scrollDecision(it, next.direction) as? Decision.Scroll }?.bounds
        }
        if (status == GestureStatus.NOT_DISPATCHED) pending = null
        return pending === p && p.status != null && p.status != GestureStatus.NOT_DISPATCHED
    }

    /** Do not retain old nodes/coordinates. Reuse the already parsed current snapshot. */
    private fun locateSelectedRow(current: SessionSelection, inbox: Inbox): InboxRow? {
        // The selected immutable row identity is bound to this direct child invocation.
        // Do not read the mutable traversal from the gesture dispatch thread.
        return inbox.rows.singleOrNull { it.hint == current.hint }
            ?.takeIf {
                it.full && it.target != null && it.badge.status == current.unread &&
                    (current.historical || it.badge.status == Unread.UNREAD)
            }
    }

    private fun finishRound(inbox: Inbox, reason: String? = null,
                            nature: FactNature = FactNature.NORMAL): Boolean {
        val traversal = checkNotNull(this.traversal)
        if (reason != null) traversal.defer()
        if (!nativeActive(inbox.page)) return false
        if (reason != null) report(reason, nature)
        val complete = !traversal.deferred && runCatching { visits().isEmpty() }.getOrDefault(false)
        // End the round after its result is recorded below.
        report(if (complete) "ROUND_COMPLETE" else "ROUND_DEFERRED",
            phase = if (complete) ObservationCyclePhase.COMPLETE else ObservationCyclePhase.DEFERRED)
        roundIdentity = null
        this.traversal = null
        return false
    }

    /** The inbox owns its traversal, the selected child, and the actual terminal result. */
    private fun drive(first: AccessibilityNodeInfo? = null): Boolean {
        try {
            val traversal = checkNotNull(this.traversal)
            val visiting = flight
            if (visiting != null && first?.let(::departureConfirmed) == true) {
                stopRound("ROUND_DEFERRED")
                return false
            }
            if (visiting != null) {
                if (visiting.receipt == null) return advanceVisit(visiting)
                val receipt = checkNotNull(visiting.receipt)
                val page = first?.takeIf { nativeActive(it) }
                if (page == null && receipt) return false
                if (page == null || !Inbox.matches(page) || !nativeActive(page)) {
                    if (!receipt || page?.let(::departureConfirmed) == true) {
                        // No inbox proof: defer this round and retain the durable visit.
                        stopRound("ROUND_DEFERRED")
                    }
                    return false
                }
                val taskId = checkNotNull(visiting.selection.visit).taskId
                val completedVisit = receipt &&
                    visiting.outcome in setOf(MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED, MessageOutcome.NO_REPLY)
                val cleared = completedVisit && runCatching {
                    val actual = visits().singleOrNull { it.taskId == taskId }
                    actual == null || data.clearVisit(actual, completed = true)
                }.getOrDefault(false)
                if (!cleared) {
                    stopRound("ROUND_DEFERRED")
                    return false
                }
                if (!nativeActive(page) || !traversal.returned(visiting.selection.hint)) return false
                if (visiting.selection.historical) observation?.let { archive -> runCatching {
                    archive.submit(ObservationRecord.fromBusiness(id, roundIdentity,
                        "HISTORICAL_VISIT_RECHECKED", ObservationCyclePhase.STEP, false).copy(
                        eventType = "RECOVERY_RESULT", cycle = null, stage = "HISTORY_VISIT",
                        correlation = ObservationCorrelation(taskId = roundIdentity, traceId = taskId),
                        result = if (cleared) ObservationResult.SUCCESS else ObservationResult.UNKNOWN,
                        attributes = mapOf("original_stage" to "VISIT_INCOMPLETE", "recovery_target" to "HISTORICAL_VISIT",
                            "checkpoint_state" to if (cleared) "CLEARED" else "RETAINED_OR_UNCONFIRMED",
                            "recovery_outcome" to (visiting.outcome?.name ?: "CANCELLED"))), occurredAtNanos = System.nanoTime())
                } }
                flight = null
                return true
            }

            val page = first?.takeIf { nativeActive(it) } ?: return false
            val inbox = list(page) ?: run {
                if (departureConfirmed(page)) {
                    stopRound("ROUND_DEFERRED")
                }
                return false
            }
            when (val settled = settleScroll(inbox)) {
                is Decision.Wait -> return false
                is Decision.Deferred -> return finishRound(inbox, settled.reason, settled.nature)
                else -> Unit
            }
            val history = try { visits() } catch (_: RuntimeException) {
                return finishRound(inbox, "VISITS_UNAVAILABLE")
            }
            if (traversal.selection == null) {
                when (val next = traversal.next(inbox, history)) {
                    is Decision.Wait -> return false
                    is Decision.Deferred -> return finishRound(inbox, next.reason, next.nature)
                    is Decision.Scroll -> return submitScroll(inbox, next)
                    is Decision.HistoryExhausted -> {
                        for (visit in next.absent) {
                            if (!nativeActive(page)) {
                                traversal.defer()
                                break
                            }
                            // A retained obligation defers this round, not the cleanup
                            // of other independently absent locators.
                            val cleared = runCatching { data.clearVisit(visit) }.getOrDefault(false)
                            if (!cleared) traversal.defer()
                            observation?.let { archive -> runCatching {
                                archive.submit(ObservationRecord.fromBusiness(id, roundIdentity,
                                    "HISTORICAL_VISIT_ABSENT", ObservationCyclePhase.STEP, false).copy(
                                    eventType = "RECOVERY_RESULT", cycle = null, stage = "HISTORY_DOWN",
                                    correlation = ObservationCorrelation(taskId = roundIdentity, traceId = visit.taskId),
                                    result = if (cleared) ObservationResult.SUCCESS else ObservationResult.UNKNOWN,
                                    attributes = mapOf("original_stage" to "VISIT_INCOMPLETE", "recovery_target" to "HISTORICAL_VISIT",
                                        "checkpoint_state" to if (cleared) "CLEARED" else "RETAINED_OR_UNCONFIRMED",
                                        "recovery_outcome" to "LOCATOR_ABSENT")),
                                    occurredAtNanos = System.nanoTime())
                            } }
                        }
                        return finishRound(inbox)
                    }
                    Decision.Done -> return finishRound(inbox)
                    Decision.Select -> Unit
                }
            }
            val selected = checkNotNull(traversal.selection)
            if (locateSelectedRow(selected, inbox) == null) {
                // Retract only a never-dispatched new intent; failure keeps the record.
                if (selected.newVisit) {
                    val saved = history.singleOrNull { it.taskId == selected.taskId }
                    if (saved != null && saved.contactId == null)
                        runCatching { data.clearVisit(saved) }
                }
                stopRound("ROUND_DEFERRED")
                return false
            }
            val visit = try {
                selected.visit ?: data.rememberVisit(
                    VisitCheckpoint(id, "com.immomo.momo", selected.taskId, selected.hint.nameKey, selected.hint.rowKey)
                ).also { selected.visit = it }
            } catch (_: RuntimeException) {
                stopRound("ROUND_DEFERRED")
                return false
            }
            if (!nativeActive(page)) return false
            val resumeOnly = selected.historical && visit.rowKey != selected.hint.rowKey
            val request = MessageRequest(
                visit.replyTaskId ?: visit.taskId,
                MessageMode.Generated(includeHistory = true),
                resumeOnly
            )
            val child = try {
                // A changed historical row must recapture the expected ID; a local name hit
                // must not replace an already bound visit or choose between visible same-name rows.
                val matched = if (resumeOnly || !inbox.uniqueNickname(selected.hint.name)) null
                else data.lookupContactId(visit.platform, selected.hint.name)
                    ?.takeIf { visit.contactId == null || visit.contactId == it }
                if (matched != null) data.bindVisit(visit, matched)
                val entry = ConversationEntry(
                    selected.hint.name, visit.contactId,
                    { Inbox.matches(it) },
                    { freshPage -> Inbox.selection(freshPage) { candidate ->
                        if (matched == null || candidate.uniqueNickname(selected.hint.name))
                            locateSelectedRow(selected, candidate) else null
                    } },
                    true,
                    { contact ->
                        data.bindVisit(visit, contact)
                        data.rememberIdentity(visit.platform, selected.hint.name, contact)
                    },
                    matchedContactId = matched
                )
                createConversation(checkNotNull(roundIdentity), entry)
            } catch (_: RuntimeException) {
                stopRound("ROUND_DEFERRED")
                return false
            }
            val started = Flight(selected, child, request)
            flight = started
            return advanceVisit(started)
        } catch (_: RuntimeException) {
            report("PRIVATE_EXECUTION_UNCONFIRMED", FactNature.FAULT)
            return false
        }
    }

}
