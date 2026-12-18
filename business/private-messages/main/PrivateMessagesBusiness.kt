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
    val b = inbox.scrollRegion ?: return Decision.Deferred("SCROLL_REGION_UNAVAILABLE")
    return Decision.Scroll(direction, b)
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

    fun clearSelection() { selection = null }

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
            val v = matches.singleOrNull() ?: run {
                if (remaining.any { it.nameKey == row.hint.nameKey }) return Decision.Deferred("HISTORY_IDENTITY_UNCONFIRMED")
                null
            } ?: continue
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

    internal fun departureConfirmed(page: AccessibilityNodeInfo): Boolean =
        selectedMainTab(page)?.let { it != "maintab_layout_chat" } == true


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

    private fun executeFollowUps(target: MessageTarget, settings: PrivateReplyConfiguration.Settings?): PrivateFollowUpResult? {
        val scope = target.scope
        val store = followUps
        repeat(2) {
            val child = run {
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
                next
            }
            val receipt = try { child.executeWorker() } catch (failure: ConversationDataException) {
                val status = if ((child as? ImageSendTransaction)?.checkpoint != null)
                    PrivateFollowUpResult.Status.UNKNOWN else PrivateFollowUpResult.Status.FAILED
                return PrivateFollowUpResult(status, false, "FOLLOW_UP_DATA_${failure.code}")
            }
            if (!receipt.finished) return receipt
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

    private fun executeVisit(child: ConversationTransaction, initialRequest: MessageRequest): Pair<MessageOutcome, Boolean>? {
        val (target, failure) = child.enter()
        if (failure != null) {
            if (!failure.finished) return null
            return MessageOutcome.valueOf(failure.outcome.name) to failure.returnedToParent
        }
        target ?: return null
        fun returnToList(outcome: MessageOutcome): Pair<MessageOutcome, Boolean>? {
            val returned = child.returnToList() ?: return null
            if (!returned) report("CONVERSATION_RETURN_UNCONFIRMED", FactNature.FAULT)
            return outcome to returned
        }
        fun followUpFailure(result: PrivateFollowUpResult): Pair<MessageOutcome, Boolean>? {
            if (!result.finished) return null
            report(result.reason, FactNature.FAULT)
            val outcome = when (result.status) {
                PrivateFollowUpResult.Status.UNKNOWN -> MessageOutcome.SEND_UNKNOWN
                PrivateFollowUpResult.Status.CANCELLED -> MessageOutcome.CANCELLED
                else -> MessageOutcome.FAILED
            }
            if (!result.returnedToParent) return outcome to false
            return returnToList(outcome)
        }
        val settings = configuration.read()
        executeFollowUps(target, settings)?.let { return followUpFailure(it) }
        val progress = followUps.privateReplyProgress(target.scope)
        var request = initialRequest
        when (progress.interception) {
            PrivateReplyFollowUps.Status.COMPLETED -> {
                if (request.taskId in progress.unresolvedTextTaskIds)
                    request = MessageRequest(request.taskId, request.mode, resumeOnly = true, readOnlyRecovery = true)
                else return returnToList(MessageOutcome.NO_REPLY)
            }
            PrivateReplyFollowUps.Status.PENDING ->
                if (settings != null && settings.interception > 0) return null
            PrivateReplyFollowUps.Status.NOT_DUE -> Unit
        }
        val result = createMessage(checkNotNull(roundIdentity), target).execute(request)
        if (!result.finished) return null
        if (!result.returnedToParent) return result.outcome to false
        if (result.outcome in setOf(MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED)) {
            val latest = configuration.read()
            if (latest == null) report("FOLLOW_UP_CONFIGURATION_UNAVAILABLE", FactNature.FAULT)
            executeFollowUps(target, latest)?.let { return followUpFailure(it) }
            if (latest != null && latest.interception > 0 &&
                followUps.privateReplyProgress(target.scope).interception == PrivateReplyFollowUps.Status.PENDING)
                return null
        }
        return returnToList(result.outcome)
    }

    private fun list(page: AccessibilityNodeInfo) = Inbox.read(page)

    private fun visits() = data.pendingVisits(id, "com.immomo.momo")

    private fun stopRound(reason: String = "ROUND_ABORTED", nature: FactNature = FactNature.NORMAL) {
        if (roundIdentity != null) report(reason, nature, phase = when (reason) {
            "ROUND_COMPLETE" -> ObservationCyclePhase.COMPLETE
            "ROUND_DEFERRED" -> ObservationCyclePhase.DEFERRED
            else -> ObservationCyclePhase.ABORT
        })
        roundIdentity = null
        traversal = null
    }

    private fun submitScroll(inbox: Inbox, next: Decision.Scroll): Boolean {
        val coordinates = gesture.coordinates() ?: return false
        val b = next.bounds
        val request = GestureIntentRequest(UUID.randomUUID().toString(),
            GestureIntent.VerticalSwipe(ScreenRect(b.left, b.top, b.right, b.bottom), next.direction, 520L),
            GestureExecutionContext(coordinates), "private-list-scroll")
        val step = ActionStep()
        val status = try {
            gesture.submitDirect(service, inbox.page, request, step) { fresh ->
                list(fresh)?.scrollRegion
            }
        } finally {
            gesture.retire(step)
        }
        if (status != GestureStatus.COMPLETED) {
            report("SCROLL_ACTION_${status.name}", FactNature.FAULT)
            return false
        }
        report("SCROLL_ACTION_COMPLETED")
        return true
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
            val page = first?.takeIf { nativeActive(it) } ?: return false
            val inbox = list(page) ?: run {
                if (departureConfirmed(page)) {
                    stopRound("ROUND_DEFERRED")
                }
                return false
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
            val result = executeVisit(child, request)
            if (result == null) {
                stopRound("ROUND_DEFERRED")
                return false
            }
            val (outcome, returned) = result
            val completedVisit = returned &&
                outcome in setOf(MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED, MessageOutcome.NO_REPLY)
            val cleared = completedVisit && runCatching {
                val actual = visits().singleOrNull { it.taskId == visit.taskId }
                actual == null || data.clearVisit(actual, completed = true)
            }.getOrDefault(false)
            traversal.clearSelection()
            if (selected.historical) observation?.let { archive -> runCatching {
                archive.submit(ObservationRecord.fromBusiness(id, roundIdentity,
                    "HISTORICAL_VISIT_RECHECKED", ObservationCyclePhase.STEP, false).copy(
                    eventType = "RECOVERY_RESULT", cycle = null, stage = "HISTORY_VISIT",
                    correlation = ObservationCorrelation(taskId = roundIdentity, traceId = visit.taskId),
                    result = if (cleared) ObservationResult.SUCCESS else ObservationResult.UNKNOWN,
                    attributes = mapOf("original_stage" to "VISIT_INCOMPLETE", "recovery_target" to "HISTORICAL_VISIT",
                        "checkpoint_state" to if (cleared) "CLEARED" else "RETAINED_OR_UNCONFIRMED",
                        "recovery_outcome" to outcome.name)), occurredAtNanos = System.nanoTime())
            } }
            if (!cleared) {
                stopRound("ROUND_DEFERRED")
                return false
            }
            return true
        } catch (_: RuntimeException) {
            report("PRIVATE_EXECUTION_UNCONFIRMED", FactNature.FAULT)
            stopRound("ROUND_DEFERRED")
            return false
        }
    }

}
