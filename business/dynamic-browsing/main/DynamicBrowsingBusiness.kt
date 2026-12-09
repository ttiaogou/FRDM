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
import java.util.UUID

/** No content fingerprint or historical deduplication: only the current viewport cursor. */
internal class FeedCursor {
    private var shape: FeedShape? = null
    private var nextSlot = 0
    private var bottomVersion: Long? = null
    private var bottomAt = 0L

    fun select(feed: DynamicFeed): DynamicCard? {
        if (shape != feed.shape) newViewport(feed)
        return feed.cards.firstOrNull { it.slot >= nextSlot }
    }

    fun returned(feed: DynamicFeed, slot: Int) {
        if (shape == feed.shape) nextSlot = slot + 1 else newViewport(feed)
    }

    fun newViewport(feed: DynamicFeed) {
        shape = feed.shape
        nextSlot = 0
        bottomVersion = null
    }

    fun atBottom(feed: DynamicFeed, page: PageSnapshot): Boolean {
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
    private val createDetail: ((PageSnapshot) -> Boolean, (PageSnapshot) -> List<ScreenBounds>?) -> DynamicDetailTransaction =
        { source, locate -> createDynamicDetailTransaction(runtime, null, null, source, locate) }
) : RuntimeBusiness {
    override val id = "dynamic-browsing"
    override val needsPageText = true
    private var owner: OperationLease? = null
    private var cursor = FeedCursor()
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
        if (owner !== lease) {
            owner = lease
            cursor = FeedCursor()
            pending = null
            selection = null
        }
        val feed = DynamicFeed.read(page) ?: return ListStep.Waiting
        pending?.let { action ->
            val status = action.status ?: return ListStep.Waiting
            if (!action.drained || page.version <= action.version) return ListStep.Waiting
            when {
                status == GestureStatus.NOT_DISPATCHED -> Unit
                action.shape != feed.shape -> cursor.newViewport(feed)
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
            pending = null
        }
        val card = cursor.select(feed)
        if (card != null) {
            // Always deliver the newest safe geometry. Parent must authorize a child with this exact page.
            return ListStep.Selected(page, card).also { selection = it }
        }
        selection = null
        if (cursor.atBottom(feed, page)) {
            ended = page.generation
            if (runtime.release(lease, RuntimeRoundOutcome.COMPLETE)) return ListStep.Complete
            ended = null
            return ListStep.Waiting
        }
        if (feed.loading || feed.forward == false || !feed.scrollable) return ListStep.Waiting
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

    /** Only a completed child with a verified return to the real feed consumes the slot. */
    @Synchronized internal fun acceptReturned(lease: OperationLease, chosen: ListStep.Selected,
                                               result: ChildResult, page: PageSnapshot): Boolean {
        if (owner !== lease || selection !== chosen || !runtime.isCurrent(lease) ||
            !runtime.isPageCurrent(lease, page) || result.status != ChildResult.Status.COMPLETED ||
            !result.returnedToParent) return false
        val feed = DynamicFeed.read(page) ?: return false
        cursor.returned(feed, chosen.card.slot)
        selection = null
        return true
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
            if (result.status == ChildResult.Status.COMPLETED) {
                if (!acceptReturned(lease, active.chosen, result, page)) return null
            } else if (!runtime.release(lease, RuntimeRoundOutcome.DEFERRED)) return null
            flight = null
            return 500L
        }
        return when (val next = advance(lease)) {
            ListStep.Scrolling, ListStep.Complete -> 500L
            ListStep.Waiting -> null
            is ListStep.Selected -> {
                val feed = DynamicFeed.read(next.page) ?: return null
                val child = createDetail(
                    DynamicFeed::matches,
                    { page ->
                        val current = DynamicFeed.read(page)
                        when {
                            current == null -> emptyList()
                            current.shape != feed.shape -> null
                            else -> current.cards.singleOrNull { it.slot == next.card.slot }?.safeRegions.orEmpty()
                        }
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
