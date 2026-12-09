package com.freedom.business.dynamicbrowsing

import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.ReadRejection
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.GestureExecutionContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.GestureStatus
import com.freedom.runtime.api.ActionResult
import com.freedom.ocr.OcrRecognition
import com.freedom.runtime.api.CaptureRuntime
import com.freedom.runtime.api.ChildAuthorization
import com.freedom.runtime.api.ChildResult
import com.freedom.runtime.api.OperationLease
import com.freedom.runtime.api.PageSnapshot
import com.freedom.runtime.api.PublicRuntime
import com.freedom.runtime.api.RuntimeActionReceipt
import com.freedom.runtime.api.RuntimeBusiness
import com.freedom.runtime.api.RuntimeGeneration
import com.freedom.runtime.api.RuntimeRoundOutcome
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.transactions.dynamic.DynamicDetailTransaction
import com.freedom.transactions.dynamic.createDynamicDetailTransaction
import com.freedom.reading.ListReadingAction
import com.freedom.reading.ListReadingPlan
import com.freedom.reading.ReadingPolicy
import java.util.UUID
import kotlin.random.Random

/** Fresh forward-boundary evidence only; no selected/visited card index. */
internal class FeedBottomEvidence {
    private var shape: FeedShape? = null
    private var bottomVersion: Long? = null
    private var bottomAt = 0L

    fun atBottom(feed: DynamicFeed, page: PageSnapshot): Boolean {
        if (shape != feed.shape) {
            shape = feed.shape
            bottomVersion = null
        }
        if (feed.forward != false || feed.loading || feed.shape.rows.isEmpty()) {
            bottomVersion = null
            return false
        }
        val first = bottomVersion
        if (first == null) {
            bottomVersion = page.version
            bottomAt = page.capturedAtMillis
            return false
        }
        return page.version > first && page.capturedAtMillis - bottomAt >= 500L
    }
}

internal sealed interface ListStep {
    data class Selected(val page: PageSnapshot, val card: DynamicCard) : ListStep
    data object Scrolling : ListStep
    data object Complete : ListStep
    data object Waiting : ListStep
}

/** Root feed selection and direct child authorization. Registered through the process host's existing runtime. */
fun createDynamicBrowsingBusiness(
    runtime: PublicRuntime,
    capture: CaptureRuntime,
    ocr: OcrRecognition
): RuntimeBusiness = DynamicBrowsingBusiness(runtime) { source, locate ->
    createDynamicDetailTransaction(runtime, capture, ocr, source, locate)
}

internal class DynamicBrowsingBusiness(
    private val runtime: PublicRuntime,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val random: Random = Random.Default,
    private val createDetail: ((PageSnapshot) -> Boolean, (PageSnapshot) -> List<ScreenBounds>?) -> DynamicDetailTransaction =
        { source, locate -> createDynamicDetailTransaction(runtime, null, null, source, locate) }
) : RuntimeBusiness {
    override val id = "dynamic-browsing"
    override val needsPageText = true
    private var owner: OperationLease? = null
    private var bottom = FeedBottomEvidence()
    private var plan: ListReadingPlan? = null
    private var started = 0L
    private var index = 0
    private var ended: RuntimeGeneration? = null
    private var selection: ListStep.Selected? = null

    private class Flight(val root: OperationLease, val owner: ChildAuthorization,
                         val chosen: ListStep.Selected, val child: DynamicDetailTransaction) {
        @Volatile var result: ChildResult? = null
    }
    private var flight: Flight? = null

    private class Pending(val owner: OperationLease, val version: Long, val actionId: String, val shape: FeedShape) {
        var status: GestureStatus? = null
        var drained = false
        var stableVersion: Long? = null
        var stableAt = 0L
    }
    private var pending: Pending? = null

    @Synchronized override fun admissionRejection(page: PageSnapshot): String? {
        observeVisit(page)
        if (ended == page.generation) return "ADMISSION_IDLE"
        return if (DynamicFeed.matches(page)) null else "DYNAMIC_HOME_UNCONFIRMED"
    }

    @Synchronized override fun onPage(snapshot: PageSnapshot) = observeVisit(snapshot)

    private fun observeVisit(page: PageSnapshot) {
        if (ended != null && (ended != page.generation || DynamicFeed.confirmedDeparture(page))) ended = null
    }

    @Synchronized override fun onPageUnavailable(reason: ReadRejection) {
        if (reason == ReadRejection.NOT_TARGET) ended = null
    }

    @Synchronized override fun onActionResult(receipt: RuntimeActionReceipt) {
        val action = pending ?: return
        if (receipt.authorization === action.owner && receipt.pageVersion == action.version &&
            receipt.result.id == action.actionId) {
            action.status = receipt.result.status
            if (receipt.result.status != GestureStatus.UNKNOWN) action.drained = true
        }
    }

    @Synchronized override fun onActionChannelReleased(actionId: String) {
        pending?.takeIf { it.actionId == actionId }?.drained = true
    }

    /** Runs only under an issued root authorization; the selected card is not clicked here. */
    internal fun advance(lease: OperationLease): ListStep {
        if (lease.businessId != id || !runtime.isCurrent(lease)) return ListStep.Waiting
        val page = (runtime.refreshPage() as? AccessibilityReadResult.Success)?.value ?: return ListStep.Waiting
        return advance(lease, page)
    }

    @Synchronized private fun advance(lease: OperationLease, page: PageSnapshot): ListStep {
        if (!runtime.isCurrent(lease) || !runtime.isPageCurrent(lease, page)) return ListStep.Waiting
        if (!DynamicFeed.matches(page)) return ListStep.Waiting
        if (owner !== lease) {
            owner = lease
            bottom = FeedBottomEvidence()
            plan = ReadingPolicy.listPlan(random.nextLong(120_000L, 300_001L), 1800L, 1000L, random)
            started = clock()
            index = 0
            pending = null
            selection = null
        }
        val current = checkNotNull(plan)
        val feed = DynamicFeed.read(page)
        pending?.let { action ->
            if (feed == null) return ListStep.Waiting
            val status = action.status ?: return ListStep.Waiting
            if (!action.drained || page.version <= action.version) return ListStep.Waiting
            when {
                status == GestureStatus.NOT_DISPATCHED -> Unit
                action.shape != feed.shape -> Unit
                feed.loading -> return ListStep.Waiting
                else -> {
                    val stable = action.stableVersion
                    if (stable == null) {
                        action.stableVersion = page.version
                        action.stableAt = page.capturedAtMillis
                        return ListStep.Waiting
                    }
                    if (page.version <= stable || page.capturedAtMillis - action.stableAt < 500L) return ListStep.Waiting
                    // Recompute from two fresh, stable viewport observations after the physical slot
                    // drains. No unknown action is replayed and unchanged geometry is not an end proof.
                }
            }
            if (status != GestureStatus.NOT_DISPATCHED) index++
            pending = null
        }
        selection = null
        val elapsed = (clock() - started).coerceAtLeast(0L)
        // The root budget includes detail visits. No new reading action starts at expiry.
        if (elapsed >= current.totalMs) {
            ended = page.generation
            if (runtime.release(lease, RuntimeRoundOutcome.COMPLETE)) return ListStep.Complete
            ended = null
            return ListStep.Waiting
        }
        if (feed == null) return ListStep.Waiting
        val atBottom = bottom.atBottom(feed, page)
        if (feed.loading) return ListStep.Waiting
        while (index + 1 < current.actions.size &&
            elapsed >= current.actions[index + 1].timing.startOffsetMs) index++
        val action = current.actions.getOrNull(index) ?: return ListStep.Waiting
        if (elapsed < action.timing.startOffsetMs) return ListStep.Waiting
        if (elapsed + action.timing.durationMs > current.totalMs) {
            index = current.actions.size
            return ListStep.Waiting
        }
        if (action.action == ListReadingAction.CLICK) {
            // Random current card; the shared detail chooses a safe region and reconfirms it.
            val card = feed.cards.randomOrNull(random) ?: return ListStep.Waiting
            return ListStep.Selected(page, card).also { selection = it }
        }
        if (atBottom) {
            // Proven unavailable forward movement; skip this opportunity, not a completed swipe.
            index++
            return ListStep.Waiting
        }
        if (feed.forward == false || !feed.scrollable) return ListStep.Waiting
        val region = feed.scrollRegion ?: return ListStep.Waiting
        val coordinates = runtime.gestureCoordinates(lease, page) ?: return ListStep.Waiting
        val actionId = UUID.randomUUID().toString()
        pending = Pending(lease, page.version, actionId, feed.shape)
        val request = GestureIntentRequest(
            actionId,
            GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom),
                VerticalSwipeDirection.UP, 520L),
            GestureExecutionContext(coordinates), "dynamic-list-scroll"
        )
        return when (val result = runtime.submitAction(lease, page.version, request)) {
            is ActionResult.Submitted -> ListStep.Scrolling
            is ActionResult.Rejected -> {
                // A submission exception may leave the runtime's physical action unresolved.
                if (result.reason != ActionResult.Reason.ACTION_PENDING) pending = null
                ListStep.Waiting
            }
        }
    }

    /** A verified returned visit occupies its scheduled slot, not a successful-read count. */
    @Synchronized internal fun acceptReturned(lease: OperationLease, chosen: ListStep.Selected,
                                               result: ChildResult, page: PageSnapshot): Boolean {
        if (owner !== lease || selection !== chosen || !runtime.isCurrent(lease) ||
            !runtime.isPageCurrent(lease, page) || !result.returnedToParent ||
            !DynamicFeed.matches(page)) return false
        index++
        selection = null
        return true
    }

    /** Use the existing runtime wakeup, never a second scheduler. */
    @Synchronized private fun nextWake(lease: OperationLease): Long? {
        if (owner !== lease || pending != null) return null
        val current = plan ?: return null
        val elapsed = (clock() - started).coerceAtLeast(0L)
        val remaining = current.totalMs - elapsed
        if (remaining <= 0) return null
        val due = current.actions.getOrNull(index)?.timing?.startOffsetMs ?: current.totalMs
        return minOf(remaining, if (due > elapsed) due - elapsed else 500L)
    }

    override fun execute(lease: OperationLease): Long? {
        if (lease.businessId != id || Thread.currentThread().isInterrupted) return null
        val active = flight
        if (active != null && active.root !== lease) {
            if (!runtime.isCurrent(lease)) return null
            flight = null
        } else if (active != null) {
            if (active.result == null || !runtime.isCurrent(lease)) return active.child.execute(active.owner)
            val result = active.result ?: return null
            val page = (runtime.refreshPage() as? AccessibilityReadResult.Success)?.value ?: return null
            if (!result.returnedToParent || !runtime.isPageCurrent(lease, page) || !DynamicFeed.matches(page)) return null
            if (!acceptReturned(lease, active.chosen, result, page)) return null
            flight = null
            return nextWake(lease) ?: 1L
        }
        return when (val next = advance(lease)) {
            ListStep.Scrolling, ListStep.Complete -> 500L
            ListStep.Waiting -> nextWake(lease)
            is ListStep.Selected -> {
                val feed = DynamicFeed.read(next.page) ?: return null
                val child = createDetail(
                    DynamicFeed::matches,
                    { page ->
                        val current = DynamicFeed.read(page)
                        if (current == null) emptyList()
                        else current.regionsFor(next.card, feed.shape)
                    }
                )
                var holder: Flight? = null
                val auth = runtime.authorizeChild(lease, next.page.version, child) { owner, result ->
                    val current = checkNotNull(holder)
                    check(owner === current.owner && result.returnedToParent)
                    current.result = result
                } ?: return null
                flight = Flight(lease, auth, next, child).also { holder = it }
                child.execute(auth)
            }
        }
    }
}
