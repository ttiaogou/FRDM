package com.freedom.business.privatemessages

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.*
import com.freedom.gesture.api.GestureStatus
import com.freedom.runtime.api.*
import java.util.UUID

/** The list badge is not the number of proven formal incoming chat messages. */
class SessionSelection internal constructor(internal val hint: RowHint, val unreadCount: Int?,
                                            val fire: Boolean) {
    val peerName get() = hint.name
}
sealed interface PrivateMessagesStep {
    data class Waiting(val reason: String) : PrivateMessagesStep
    data class Scrolling(val direction: VerticalSwipeDirection) : PrivateMessagesStep
    data class Selected(val selection: SessionSelection) : PrivateMessagesStep
    data object RoundComplete : PrivateMessagesStep
}
internal sealed interface Decision {
    data class Wait(val reason: String) : Decision
    data class Scroll(val direction: VerticalSwipeDirection, val bounds: ScreenBounds) : Decision
    data class Select(val row: InboxRow) : Decision
    data object Done : Decision
}

internal class Traversal {
    private enum class Phase { SEEK_READ_BOUNDARY, SCAN_UP, DONE }
    private var phase = Phase.SEEK_READ_BOUNDARY
    private class Mark(val kind: String, val scope: List<Any>, val signature: List<Any?>,
                       val version: Long, val millis: Long)
    private var mark: Mark? = null
    private val observed = HashSet<RowHint>()
    private val unresolved = HashSet<RowHint>()
    private val attempted = HashSet<RowHint>()
    private var selected: RowHint? = null
    private fun scope(inbox: Inbox): List<Any> = listOf(inbox.page.generation,
        inbox.page.connectionGeneration, inbox.page.configurationGeneration, inbox.page.window)
    private fun stable(inbox: Inbox, kind: String): Boolean {
        val old = mark
        val page = inbox.page
        if (old == null || old.kind != kind || old.scope != scope(inbox) || old.signature != inbox.signature) {
            mark = Mark(kind, scope(inbox), inbox.signature, page.version, page.capturedAtMillis)
            return false
        }
        if (page.version <= old.version || page.capturedAtMillis - old.millis < 500L) return false
        mark = null
        return true
    }
    fun reposition() {
        phase = Phase.SEEK_READ_BOUNDARY
        observed.clear(); unresolved.clear(); mark = null
    }
    fun returned(hint: RowHint): Boolean {
        if (selected != hint) return false
        attempted += hint
        selected = null
        mark = null
        return true
    }
    fun next(inbox: Inbox): Decision {
        if (selected != null) return Decision.Wait("CHILD_RETURN_PENDING")
        if (phase == Phase.DONE) return Decision.Done
        if (!inbox.admits) return Decision.Wait("LIST_USER_EVIDENCE_UNAVAILABLE")
        if (phase == Phase.SEEK_READ_BOUNDARY) {
            val boundary = when {
                inbox.allRead -> "READ_PAGE"
                inbox.bottom -> "PHYSICAL_BOTTOM"
                else -> null
            }
            if (boundary != null) {
                if (!stable(inbox, boundary)) return Decision.Wait("BOUNDARY_CONFIRMATION_PENDING")
                phase = Phase.SCAN_UP
            } else {
                mark = null
                return scroll(inbox, VerticalSwipeDirection.UP)
            }
        }
        if (observed.size + unresolved.size + attempted.size >= 4096)
            return Decision.Wait("ROUND_EVIDENCE_LIMIT")
        val duplicates = inbox.duplicates
        for (row in inbox.rows) {
            if (row.hint in duplicates) {
                unresolved += row.hint
            } else if (row.full && row.badge.status != Unread.UNKNOWN) {
                observed += row.hint
                unresolved.remove(row.hint)
            } else if (row.hint !in observed || row.full) {
                unresolved += row.hint
            }
        }
        val candidate = inbox.rows.asReversed().firstOrNull {
            it.full && it.target != null && it.badge.status == Unread.UNREAD &&
                it.hint !in duplicates && it.hint !in attempted
        }
        if (candidate != null) {
            mark = null
            selected = candidate.hint
            return Decision.Select(candidate)
        }
        if (inbox.anonymous) return Decision.Wait("UNRESOLVED_LIST_STRUCTURE")
        if (inbox.rows.any { it.full && it.badge.status == Unread.UNREAD && it.hint !in attempted })
            return Decision.Wait("UNREAD_ROW_NOT_ACTIONABLE")
        if (inbox.top) {
            if (unresolved.isNotEmpty()) return Decision.Wait("UNRESOLVED_UNREAD_EVIDENCE")
            if (!stable(inbox, "PHYSICAL_TOP")) return Decision.Wait("TOP_CONFIRMATION_PENDING")
            phase = Phase.DONE
            return Decision.Done
        }
        mark = null
        return scroll(inbox, VerticalSwipeDirection.DOWN)
    }

    private fun scroll(inbox: Inbox, direction: VerticalSwipeDirection): Decision {
        val available = if (direction == VerticalSwipeDirection.UP) inbox.list.canScrollForward
            else inbox.list.canScrollBackward
        val b = inbox.scrollRegion ?: return Decision.Wait("SCROLL_REGION_UNAVAILABLE")
        return if (available == true || available == null && inbox.list.scrollable) Decision.Scroll(direction, b)
            else Decision.Wait("SCROLL_CAPABILITY_UNCONFIRMED")
    }
}

/** PM-02 exposes the admitted list step. PM-03/04 supply the process driver and child execution.
 * No private scheduler, platform node actions, or persistent identity. */
class PrivateMessagesBusiness(private val runtime: PublicRuntime) : RuntimeBusiness {
    override val id = "private-messages"
    override val needsPageText = true
    override fun canAdmit(page: PageSnapshot) = Inbox.read(page)?.admits == true
    override fun onPage(snapshot: PageSnapshot) = Unit

    private var lease: OperationLease? = null
    private var traversal = Traversal()
    private var selection: SessionSelection? = null
    private class Pending(val lease: OperationLease, val pageVersion: Long, val actionId: String,
                          val position: List<Pair<RowHint, ScreenBounds>>, val direction: VerticalSwipeDirection) {
        var status: GestureStatus? = null
        var drained = false
    }
    private var pending: Pending? = null

    @Synchronized override fun onActionResult(receipt: RuntimeActionReceipt) {
        val p = pending ?: return
        if (receipt.authorization === p.lease && receipt.pageVersion == p.pageVersion &&
            receipt.result.id == p.actionId) {
            p.status = receipt.result.status
            if (receipt.result.status != GestureStatus.UNKNOWN) p.drained = true
        }
    }
    @Synchronized override fun onActionChannelReleased(actionId: String) {
        pending?.takeIf { it.actionId == actionId }?.drained = true
    }

    /** Called on the process worker with the runtime's current immutable page evidence. */
    @Synchronized fun advance(auth: OperationLease, page: PageSnapshot): PrivateMessagesStep {
        if (auth.businessId != id || auth.generation != page.generation ||
            !runtime.isCurrent(auth) || !runtime.isPageCurrent(auth, page))
            return PrivateMessagesStep.Waiting("CURRENT_AUTHORIZATION_REQUIRED")
        if (lease !== auth) {
            lease = auth; traversal = Traversal(); pending = null; selection = null
        }
        val inbox = Inbox.read(page)?.takeIf { it.admits }
            ?: return PrivateMessagesStep.Waiting("LIST_UNCONFIRMED")
        pending?.let { p ->
            if (!p.drained || p.status == null || page.version <= p.pageVersion)
                return PrivateMessagesStep.Waiting("SCROLL_RESULT_PENDING")
            val edge = if (p.direction == VerticalSwipeDirection.UP) inbox.bottom else inbox.top
            if (p.status != GestureStatus.NOT_DISPATCHED && p.position == inbox.position && !edge)
                return PrivateMessagesStep.Waiting("SCROLL_NO_PROGRESS_RECHECK")
            pending = null
            if (p.status != GestureStatus.NOT_DISPATCHED && p.position != inbox.position &&
                p.position.none { old -> inbox.position.any { it.first == old.first } }) {
                traversal.reposition()
                return PrivateMessagesStep.Waiting("VIEWPORT_CONTINUITY_LOST")
            }
        }
        selection?.let { return PrivateMessagesStep.Selected(it) }
        return when (val next = traversal.next(inbox)) {
            is Decision.Wait -> PrivateMessagesStep.Waiting(next.reason)
            is Decision.Select -> {
                val result = SessionSelection(next.row.hint, next.row.badge.count, next.row.fire)
                selection = result
                PrivateMessagesStep.Selected(result)
            }
            is Decision.Scroll -> {
                val coordinates = runtime.gestureCoordinates(auth, page)
                    ?: return PrivateMessagesStep.Waiting("GESTURE_COORDINATES_UNAVAILABLE")
                val b = next.bounds
                val action = UUID.randomUUID().toString()
                pending = Pending(auth, page.version, action, inbox.position, next.direction)
                val request = GestureIntentRequest(action,
                    GestureIntent.VerticalSwipe(ScreenRect(b.left, b.top, b.right, b.bottom), next.direction, 520L),
                    GestureExecutionContext(coordinates), "private-list-scroll")
                when (runtime.submitAction(auth, page.version, request)) {
                    is ActionResult.Submitted -> PrivateMessagesStep.Scrolling(next.direction)
                    is ActionResult.Rejected -> {
                        pending = null
                        PrivateMessagesStep.Waiting("SCROLL_NOT_DISPATCHED")
                    }
                }
            }
            Decision.Done -> PrivateMessagesStep.RoundComplete
        }
    }

    /** Relocate the selected row from new evidence; do not retain its old node/coordinates. */
    @Synchronized fun locateSelectedRow(current: SessionSelection, page: PageSnapshot): NodeSnapshot? {
        if (selection !== current) return null
        val inbox = Inbox.read(page)?.takeIf { it.admits } ?: return null
        return inbox.rows.singleOrNull { it.hint == current.hint && it.full &&
            it.badge.status == Unread.UNREAD && it.badge.count == current.unreadCount }?.target
    }

    /** PM-03 calls this only after consuming the direct child's confirmed return. */
    @Synchronized fun returned(auth: OperationLease, current: SessionSelection, page: PageSnapshot): Boolean {
        if (lease !== auth || selection !== current || !runtime.isCurrent(auth) ||
            !runtime.isPageCurrent(auth, page) || Inbox.read(page)?.admits != true) return false
        if (!traversal.returned(current.hint)) return false
        selection = null
        return true
    }

    @Synchronized fun newRound(auth: OperationLease): Boolean {
        if (lease !== auth || pending != null || selection != null || !runtime.isCurrent(auth)) return false
        traversal = Traversal()
        return true
    }
}
