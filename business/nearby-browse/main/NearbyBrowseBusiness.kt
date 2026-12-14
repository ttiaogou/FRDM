package com.freedom.business.nearbybrowse

import com.freedom.accessibility.api.ScreenBounds
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.GestureExecutionContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.GestureStatus
import com.freedom.runtime.api.RuntimeFactNature
import com.freedom.runtime.api.ActionResult
import com.freedom.runtime.api.ChildAuthorization
import com.freedom.runtime.api.ChildResult
import com.freedom.runtime.api.OperationLease
import com.freedom.runtime.api.PageDemand
import com.freedom.runtime.api.pageOrNull
import com.freedom.runtime.api.PageSnapshot
import com.freedom.runtime.api.PublicRuntime
import com.freedom.runtime.api.RuntimeActionReceipt
import com.freedom.runtime.api.RuntimeBusiness
import com.freedom.transactions.profile.ProfileVisitTransaction
import java.util.UUID
import kotlin.random.Random

fun createNearbyBrowseBusiness(
    runtime: PublicRuntime,
    createProfile: ((PageSnapshot) -> Boolean, (PageSnapshot) -> ScreenBounds?) -> ProfileVisitTransaction
): RuntimeBusiness = NearbyBrowseBusiness(runtime, createProfile)

/** Prefer one swipe, then one authorized profile visit and verified return, using current available actions. */
internal class NearbyBrowseBusiness(
    private val runtime: PublicRuntime,
    private val createProfile: ((PageSnapshot) -> Boolean, (PageSnapshot) -> ScreenBounds?) -> ProfileVisitTransaction,
    private val random: Random = Random.Default,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L }
) : RuntimeBusiness {
    override val id = "nearby-browse"
    override val needsPageText = true

    private class PendingAction(val owner: OperationLease, val version: Long, val id: String) {
        @Volatile var status: GestureStatus? = null
        @Volatile var drained = false
    }

    private class Visit(val root: OperationLease, val auth: ChildAuthorization, val child: ProfileVisitTransaction) {
        @Volatile var result: ChildResult? = null
    }

    private var owner: OperationLease? = null
    private var deadline = 0L
    private var endingStep = 0
    @Volatile private var endingAction: PendingAction? = null
    @Volatile private var closing: PendingAction? = null
    private var closeAttempted = false
    @Volatile private var swipe: PendingAction? = null
    private var preferProfile = false
    private var visit: Visit? = null

    override fun admissionRejection(page: PageSnapshot): String? = when {
        NearbyPage.matches(page) -> null
        NearbyPage.dynamicSelected(page) -> "NEARBY_HOME_UNCONFIRMED"
        page.partialReason != null &&
            (page.sampledRevisionsUnchanged != true ||
                page.nodes.viewIdPresence("com.immomo.momo:id/home_page_layout") != false) ->
            RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN
        else -> "NEARBY_HOME_UNCONFIRMED"
    }

    override fun onActionResult(receipt: RuntimeActionReceipt) {
        val action = endingAction ?: closing ?: swipe ?: return
        if (receipt.authorization === action.owner && receipt.pageVersion == action.version &&
            receipt.result.id == action.id) {
            action.status = receipt.result.status
            if (receipt.result.status != GestureStatus.UNKNOWN) action.drained = true
        }
    }

    override fun onActionChannelReleased(actionId: String) {
        (endingAction ?: closing ?: swipe)?.takeIf { it.id == actionId }?.drained = true
    }

    override fun execute(lease: OperationLease): Long? {
        if (lease.businessId != id || Thread.currentThread().isInterrupted) return null
        val newlyAdmitted = owner !== lease
        if (newlyAdmitted) {
            if (!runtime.isCurrent(lease)) return null
            owner = lease
            deadline = clock() + random.nextLong(600L, 801L) * 1_000L
            endingStep = 0
            endingAction = null
            closing = null
            closeAttempted = false
            swipe = null
            visit = null
            preferProfile = false
        }
        val active = visit
        if (active != null) {
            if (active.root !== lease) return null
            if (active.result == null) {
                active.child.advance(active.auth)
                return 500L
            }
            val page = currentList(lease, reuseCurrent = true) ?: return null
            if (active.result?.returnedToParent != true || !NearbyPage.matches(page)) return null
            // A failed but actually returned child ends this visit, not the main business.
            visit = null
            preferProfile = false
            return random.nextLong(500, 701)
        }

        if (endingStep != 0 || endingAction != null) return finish(lease)
        val page = currentList(lease, reuseCurrent = newlyAdmitted) ?: return null
        swipe?.let { action ->
            if (action.status == null || !action.drained || page.version <= action.version) return null
            swipe = null
            // The attempt is settled, not necessarily dispatched or successful.
            // Re-evaluate current targets; no historical swipe result grants or denies a visit.
            preferProfile = true
        }

        val content = NearbyPage.read(page)
        val ad = if (content != null) content.advertisement else NearbyPage.advertisement(page)
        closing?.let { action ->
            val status = action.status ?: return null
            if (!action.drained || page.version <= action.version) return null
            closing = null
            when {
                status == GestureStatus.NOT_DISPATCHED ->
                    runtime.reportPageFact(lease, "NEARBY_AD_CLOSE_NOT_DISPATCHED", RuntimeFactNature.ANOMALY)
                ad != null && ad.bounds == null ->
                    runtime.reportPageFact(lease, "NEARBY_AD_CLOSE_UNCONFIRMED", RuntimeFactNature.ANOMALY)
                ad != null ->
                    runtime.reportPageFact(lease, "NEARBY_AD_STILL_PRESENT_AFTER_CLOSE", RuntimeFactNature.ANOMALY)
                // The current complete page no longer contains the known component.
                // Its observed absence is not a successful physical receipt.
                else -> Unit
            }
        }
        if (ad == null) closeAttempted = false

        // Only an unresolved physical action or an active child delays the original deadline.
        if (clock() >= deadline) {
            preferProfile = false
            return finish(lease)
        }

        val close = ad?.close
        if (close != null && !closeAttempted) {
            val coordinates = runtime.gestureCoordinates(lease, page) ?: return null
            val actionId = UUID.randomUUID().toString()
            val rect = ScreenRect(close.left, close.top, close.right, close.bottom)
            closeAttempted = true
            closing = PendingAction(lease, page.version, actionId)
            val request = GestureIntentRequest(actionId, GestureIntent.Tap(rect, rect, 90L),
                GestureExecutionContext(coordinates), "nearby-ad-close")
            val result = runtime.submitAction(lease, page.version, request) { fresh ->
                NearbyPage.advertisement(fresh)?.takeIf { it == ad }?.close
            }
            return when (result) {
                is ActionResult.Submitted -> random.nextLong(500, 701)
                is ActionResult.SubmissionUnknown -> null
                is ActionResult.Rejected -> {
                    closing = null
                    null
                }
            }
        }

        content ?: return null
        val region = content.scrollRegion
        val target = if (preferProfile || region == null)
            content.people.mapNotNull { NearbyPage.target(page, it) }.randomOrNull(random)
        else null
        if (target != null) {
            val child = createProfile(NearbyPage::matches) { fresh ->
                target.bounds.takeIf { NearbyPage.target(fresh, it) == target }
            }
            var holder: Visit? = null
            val auth = runtime.authorizeChild(lease, page.version, child) { returned, result ->
                val current = checkNotNull(holder)
                check(returned === current.auth && result.returnedToParent)
                current.result = result
            } ?: return null
            visit = Visit(lease, auth, child).also { holder = it }
            child.advance(auth)
            return 500L
        }

        if (region == null) return null
        val coordinates = runtime.gestureCoordinates(lease, page) ?: return null
        val id = UUID.randomUUID().toString()
        swipe = PendingAction(lease, page.version, id)
        val request = GestureIntentRequest(
            id, GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom),
                VerticalSwipeDirection.UP, 520L),
            GestureExecutionContext(coordinates), "nearby-list-scroll"
        )
        val submitted = runtime.submitAction(lease, page.version, request) { fresh ->
            NearbyPage.read(fresh)?.scrollRegion
        }
        return when (submitted) {
            is ActionResult.Submitted -> random.nextLong(500, 701)
            is ActionResult.SubmissionUnknown -> null
            is ActionResult.Rejected -> {
                swipe = null
                // No action was reserved; choose again on the next fresh page.
                preferProfile = true
                null
            }
        }
    }

    private fun finish(lease: OperationLease): Long? {
        if (!runtime.isCurrent(lease)) return null
        val demand = endingAction?.let { PageDemand.Independent(afterVersion = it.version) }
            ?: PageDemand.Independent()
        val page = pageOrNull(runtime.requestPage(lease, demand))?.takeIf { runtime.isPageCurrent(lease, it) } ?: return null
        endingAction?.let { action ->
            val status = action.status ?: return null
            if (!action.drained || page.version <= action.version) return null
            endingAction = null
            if (status == GestureStatus.COMPLETED) endingStep++
            else if (status != GestureStatus.NOT_DISPATCHED) {
                // No blind replay of an action whose physical outcome is uncertain.
                runtime.release(lease, com.freedom.runtime.api.RuntimeRoundOutcome.DEFERRED)
                return null
            }
        }
        if (endingStep >= 2) return null // runtime confirms destination and closes the root.
        val target = if (endingStep == 0) NearbyPage.dynamicControl(page) else NearbyPage.homeControl(page)
        if (target == null) return null
        val coordinate = runtime.gestureCoordinates(lease, page) ?: return null
        val rect = ScreenRect(target.left, target.top, target.right, target.bottom)
        val intent = if (endingStep == 0) GestureIntent.Tap(rect, rect, 90L)
            else GestureIntent.DoubleTap(rect, rect, 90L, 150L)
        val actionId = UUID.randomUUID().toString()
        endingAction = PendingAction(lease, page.version, actionId)
        val request = GestureIntentRequest(actionId, intent, GestureExecutionContext(coordinate),
            if (endingStep == 0) "nearby-close-dynamic" else "nearby-close-home")
        val result = runtime.submitClosingNavigation(
            lease, page.version, request, "dynamic-browsing",
            if (intent is GestureIntent.Tap) NearbyPage::dynamicControl else NearbyPage::homeControl,
            NearbyPage::homeControl
        )
        return when (result) {
            is ActionResult.Submitted -> random.nextLong(500, 701)
            is ActionResult.SubmissionUnknown -> null
            is ActionResult.Rejected -> {
                endingAction = null
                null
            }
        }
    }

    private fun currentList(lease: OperationLease, reuseCurrent: Boolean = false): PageSnapshot? {
        if (!runtime.isCurrent(lease)) return null
        val demand = (closing ?: swipe)?.let { PageDemand.Independent(afterVersion = it.version) }
            ?: if (reuseCurrent) PageDemand.Current else PageDemand.Independent()
        val page = pageOrNull(runtime.requestPage(lease, demand))
        return page?.takeIf { runtime.isPageCurrent(lease, it) && NearbyPage.matches(it) }
    }
}
