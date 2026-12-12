package com.freedom.business.dynamicbrowsing

import com.freedom.accessibility.api.AccessibilityReadResult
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
import com.freedom.runtime.api.RuntimeRoundOutcome
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.transactions.dynamic.DynamicDetailTransaction
import com.freedom.transactions.dynamic.createDynamicDetailTransaction
import com.freedom.transactions.navigation.createComponentReturn
import com.freedom.reading.ListReadingAction
import com.freedom.reading.ListReadingPlan
import com.freedom.reading.ReadingPolicy
import java.util.UUID
import kotlin.random.Random

private const val LIST_SWIPE_MS = 1800L
private const val LIST_CLICK_MS = 1000L

internal sealed interface ListStep {
    data class Selected(val page: PageSnapshot, val card: DynamicCard) : ListStep
    data object Scrolling : ListStep
    data object Finishing : ListStep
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
    private var plan: ListReadingPlan? = null
    private var started = 0L
    private var index = 0
    @Volatile private var ending: OperationLease? = null
    @Volatile private var exitNavigation = createComponentReturn(runtime)
    private var selection: ListStep.Selected? = null

    private class Flight(val root: OperationLease, val owner: ChildAuthorization,
                         val chosen: ListStep.Selected?, val child: DynamicDetailTransaction) {
        @Volatile var result: ChildResult? = null
    }
    private var flight: Flight? = null

    private class Pending(val owner: OperationLease, val version: Long, val actionId: String) {
        var status: GestureStatus? = null
        var drained = false
    }
    private var pending: Pending? = null

    override fun admissionRejection(page: PageSnapshot): String? = when {
        DynamicFeed.matches(page) -> null
        DynamicFeed.nearbySelected(page) -> "DYNAMIC_HOME_UNCONFIRMED"
        page.partialReason != null &&
            (page.sampledRevisionsUnchanged != true ||
                page.nodes.viewIdPresence("com.immomo.momo:id/home_page_layout") != false) ->
            RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN
        else -> "DYNAMIC_HOME_UNCONFIRMED"
    }

    override fun roundOutcomeOnHandoff(
        lease: OperationLease,
        destination: PageSnapshot,
        isDestinationCurrent: () -> Boolean
    ): RuntimeRoundOutcome? =
        if (ending === lease && DynamicFeed.nearbySelected(destination) &&
            isDestinationCurrent()) RuntimeRoundOutcome.COMPLETE else null

    @Synchronized override fun onActionResult(receipt: RuntimeActionReceipt) {
        exitNavigation.onActionResult(receipt)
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
        val page = (if (owner !== lease) runtime.currentPage(lease) else null)
            ?: fresh() ?: return ListStep.Waiting
        return advance(lease, page)
    }

    private fun fresh() = when (val result = runtime.refreshPage()) {
        is AccessibilityReadResult.Success -> result.value
        is AccessibilityReadResult.Partial -> result.value
        is AccessibilityReadResult.Rejected -> null
    }

    @Synchronized private fun advance(lease: OperationLease, page: PageSnapshot): ListStep {
        if (!runtime.isCurrent(lease) || !runtime.isPageCurrent(lease, page)) return ListStep.Waiting
        if (!DynamicFeed.matches(page)) return ListStep.Waiting
        if (owner !== lease) {
            owner = lease
            ending = null
            exitNavigation = createComponentReturn(runtime)
            plan = ReadingPolicy.listPlan(random.nextLong(120_000L, 300_001L), LIST_SWIPE_MS, LIST_CLICK_MS, random)
            started = clock()
            index = 0
            pending = null
            selection = null
        }
        val current = checkNotNull(plan)
        pending?.let { action ->
            val status = action.status ?: return ListStep.Waiting
            if (!action.drained || page.version <= action.version) return ListStep.Waiting
            // A settled, dispatched action occupies its scheduled slot, not a successful
            // reading result. The next decision uses the current page, without requiring
            // movement or a second stable viewport observation of the previous action.
            if (status != GestureStatus.NOT_DISPATCHED) index++
            pending = null
        }
        selection = null
        val elapsed = (clock() - started).coerceAtLeast(0L)
        // The root budget includes detail visits. No new reading action starts at expiry.
        if (elapsed >= current.totalMs) {
            ending = lease
            return ListStep.Finishing
        }
        val feed = DynamicFeed.read(page) ?: return ListStep.Waiting
        if (feed.loading) return ListStep.Waiting
        while (index + 1 < current.actions.size &&
            elapsed >= current.actions[index + 1].timing.startOffsetMs) index++
        val action = current.actions.getOrNull(index) ?: return ListStep.Waiting
        if (elapsed < action.timing.startOffsetMs) return ListStep.Waiting
        // The scheduled preference applies when both actions are available. A missing
        // local capability excludes only its own action; an alternative must fit the
        // original round budget using its own serial gesture allowance.
        val remaining = current.totalMs - elapsed
        fun scrollTarget(candidate: DynamicFeed) = candidate.scrollRegion?.takeIf {
            !candidate.loading && candidate.scrollable && candidate.forward != false
        }
        val scrollRegion = scrollTarget(feed)?.takeIf { remaining >= LIST_SWIPE_MS }
        val canClick = feed.cards.isNotEmpty() && remaining >= LIST_CLICK_MS
        if (canClick && (action.action == ListReadingAction.CLICK || scrollRegion == null)) {
            // Random current card; the shared detail chooses a safe region and reconfirms it.
            val card = feed.cards.random(random)
            return ListStep.Selected(page, card).also { selection = it }
        }
        val region = scrollRegion ?: return ListStep.Waiting
        val coordinates = runtime.gestureCoordinates(lease, page) ?: return ListStep.Waiting
        val actionId = UUID.randomUUID().toString()
        pending = Pending(lease, page.version, actionId)
        val request = GestureIntentRequest(
            actionId,
            GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom),
                VerticalSwipeDirection.UP, 520L),
            GestureExecutionContext(coordinates), "dynamic-list-scroll"
        )
        val result = runtime.submitAction(lease, page.version, request) { fresh ->
            DynamicFeed.read(fresh)?.let(::scrollTarget)
        }
        return when (result) {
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

    /** The existing navigation owns dispatch/receipt/arrival, not the next business. */
    private fun finish(lease: OperationLease): Long? {
        val arrived = exitNavigation.returnTo(
            lease, DynamicFeed::matches, DynamicFeed::nearbySelected, DynamicFeed::nearbyControl
        )
        // A registered destination may already have caused the runtime's normal handoff.
        // Until nearby is registered, release only after the actual destination is confirmed.
        if (arrived != null && runtime.isPageCurrent(lease, arrived)) {
            runtime.release(lease, RuntimeRoundOutcome.COMPLETE)
        }
        return null
    }

    /**
     * Test-only visit: the explicit user chooses any multi-image card from the
     * admitted dynamic feed. No normal list action or automatic entry tap.
     */
    private fun executeCalibration(lease: OperationLease): Long? {
        val active = flight
        if (active?.root === lease) {
            val result = active.result ?: return active.child.execute(active.owner)
            if (!runtime.isCurrent(lease)) return null
            val completed = result.status == ChildResult.Status.COMPLETED && result.returnedToParent
            if (completed) {
                val page = fresh() ?: return null
                if (!runtime.isPageCurrent(lease, page) || !DynamicFeed.matches(page)) return null
            }
            if (runtime.release(lease, if (completed) RuntimeRoundOutcome.COMPLETE else RuntimeRoundOutcome.DEFERRED))
                flight = null
            return null
        }
        if (!runtime.isCurrent(lease)) return null
        flight = null
        val page = runtime.currentPage(lease)
            ?: fresh() ?: return null
        if (!DynamicFeed.matches(page) || !runtime.isPageCurrent(lease, page)) return null
        val child = createDetail(DynamicFeed::matches) { emptyList() }
        var holder: Flight? = null
        val auth = runtime.authorizeChild(lease, page.version, child) { owner, result ->
            val current = checkNotNull(holder)
            check(owner === current.owner)
            current.result = result
        } ?: return null
        flight = Flight(lease, auth, null, child).also { holder = it }
        return child.execute(auth)
    }

    override fun execute(lease: OperationLease): Long? {
        if (lease.businessId != id || Thread.currentThread().isInterrupted) return null
        if (lease.scopedRun) return executeCalibration(lease)
        val active = flight
        if (active != null && active.root !== lease) {
            if (!runtime.isCurrent(lease)) return null
            flight = null
        } else if (active != null) {
            if (active.result == null || !runtime.isCurrent(lease)) return active.child.execute(active.owner)
            val result = active.result ?: return null
            val page = fresh() ?: return null
            if (!result.returnedToParent || !runtime.isPageCurrent(lease, page) || !DynamicFeed.matches(page)) return null
            if (!acceptReturned(lease, checkNotNull(active.chosen), result, page)) return null
            flight = null
            return nextWake(lease) ?: 1L
        }
        if (ending === lease) return finish(lease)
        return when (val next = advance(lease)) {
            ListStep.Scrolling -> 500L
            ListStep.Finishing -> finish(lease)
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
