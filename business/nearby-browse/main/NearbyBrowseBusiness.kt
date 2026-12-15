package com.freedom.business.nearbybrowse

import com.freedom.accessibility.api.*
import com.freedom.gesture.api.GestureApi
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import java.util.concurrent.atomic.AtomicBoolean
import android.os.Looper
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.GestureExecutionContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.GestureStatus
import com.freedom.transactions.profile.ProfileVisitTransaction
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.random.Random

fun createNearbyBrowseBusiness(
    accessibility: AccessibilityClient,
    gesture: GestureApi,
    createProfile: (String, (PageSnapshot) -> Boolean, (PageSnapshot) -> ScreenBounds?) -> ProfileVisitTransaction,
    live: () -> Boolean,
    observe: ((String, String, String?) -> Unit)? = null,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null
): AutoCloseable = NearbyBrowseBusiness(accessibility, gesture, createProfile, observe = observe, observeAction = observeAction).start(live)

/** Owns the original list, advertisement, profile visit and local budget. */
internal class NearbyBrowseBusiness(
    private val accessibility: AccessibilityClient,
    private val gesture: GestureApi,
    private val createProfile: (String, (PageSnapshot) -> Boolean, (PageSnapshot) -> ScreenBounds?) -> ProfileVisitTransaction,
    private val random: Random = Random.Default,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val observe: ((String, String, String?) -> Unit)? = null,
    private val observeAction: ((TransactionAction.Fact) -> Unit)? = null
) {
    private val busy = AtomicBoolean(false)
    private var readDeferred = false
    private var roundIdentity: String? = null
    @Volatile private var scope: AccessibilityStatus? = null
    private val actionConsumer = TransactionAction(accessibility, gesture, origin = { roundIdentity }, observeAction = observeAction)

    private fun usable(status: AccessibilityStatus) =
        status.authorization == AccessibilityAuthorization.GRANTED && status.bound &&
            status.initialized && status.configurationApplied

    private fun active(live: () -> Boolean) = live() && !Thread.currentThread().isInterrupted &&
        scope?.let { old ->
            val now = accessibility.status()
            usable(now) && old.copy(windowRevision = now.windowRevision,
                windowTopologyRevision = now.windowTopologyRevision) == now
        } == true

    private fun current(live: () -> Boolean, page: PageSnapshot) =
        active(live) && page.isCurrent(accessibility.status())

    private fun readPage(): PageSnapshot? {
        val page = when (val read = accessibility.readPage(includeText = true)) {
            is AccessibilityReadResult.Success -> read.value
            is AccessibilityReadResult.Partial -> read.value.takeIf {
                it.partialReason == read.reason && read.reason.isLocalTreeLimitation() && it.sampledRevisionsUnchanged
            }.also { if (it == null && read.reason == ReadRejection.STALE) readDeferred = true }
            is AccessibilityReadResult.Rejected -> {
                readDeferred = read.reason == ReadRejection.BUSY || read.reason == ReadRejection.STALE
                if (read.reason == ReadRejection.NOT_TARGET && read.queryStage == "ROOT_IDENTITY" &&
                    scope != null) stopRound("ROUND_DEFERRED")
                null
            }
        } ?: return null
        val current = page.isCurrent(accessibility.status())
        if (!current) readDeferred = true
        return page.takeIf { current }
    }

    private fun report(reason: String, nature: String = "NORMAL") {
        observe?.let { sink -> runCatching { sink(reason, nature, roundIdentity) } }
    }

    private class PendingAction(val version: Long, val action: ActionStep = ActionStep()) {
        val status: GestureStatus? get() = action.status
    }

    private class Visit(val child: ProfileVisitTransaction) {
        var result: ProfileVisitTransaction.Result? = null
    }

    private var deadline = 0L
    private var endingStep = 0
    private var endingAction: PendingAction? = null
    private var closing: PendingAction? = null
    private var closeAttempted = false
    private var swipe: PendingAction? = null
    private var preferProfile = false
    private var visit: Visit? = null

    fun admissionRejection(page: PageSnapshot): String? = when {
        NearbyPage.matches(page) -> null
        NearbyPage.dynamicSelected(page) -> "NEARBY_HOME_UNCONFIRMED"
        page.partialReason != null &&
            (page.sampledRevisionsUnchanged != true ||
                page.nodes.viewIdPresence("com.immomo.momo:id/home_page_layout") != false) ->
            "ADMISSION_EVIDENCE_UNKNOWN"
        else -> "NEARBY_HOME_UNCONFIRMED"
    }

    private fun stopRound(reason: String = "ROUND_ABORTED") {
        if (roundIdentity != null) report(reason)
        roundIdentity = null
        scope = null
        visit?.child?.execute { false }
        visit = null
        listOfNotNull(endingAction, closing, swipe).forEach { actionConsumer.retire(it.action) }
        endingAction = null
        closing = null
        swipe = null
        endingStep = 0
        preferProfile = false
        closeAttempted = false
    }

    /** Independent subscription and worker; no node relay or cross-business wakeup. */
    fun start(live: () -> Boolean): AutoCloseable {
        val enabled = AtomicBoolean(true)
        val wake = ArrayBlockingQueue<Unit>(1)
        fun current() = enabled.get() && live()
        val worker = Thread({
            var subscription: AutoCloseable? = null
            var connection: Long? = null
            try {
                while (current()) {
                    val status = accessibility.status()
                    if (subscription == null || connection != status.connectionGeneration) {
                        subscription?.close()
                        subscription = null
                        val result = accessibility.subscribe(object : AccessibilityObserver {
                            override fun onEvent(event: NormalizedAccessibilityEvent) {
                                if (current()) wake.offer(Unit)
                            }
                        })
                        if (result !is AccessibilityReadResult.Success) {
                            wake.poll(500L, TimeUnit.MILLISECONDS)
                            continue
                        }
                        subscription = result.value
                        connection = status.connectionGeneration
                    }
                    readDeferred = false
                    val delay = execute(::current)
                    if (!current()) break
                    if (delay != null && scope != null) Thread.sleep(delay.coerceAtLeast(1L))
                    else if (delay != null || readDeferred)
                        wake.poll(delay?.coerceAtLeast(1L) ?: 500L, TimeUnit.MILLISECONDS)
                    else wake.take()
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (_: RuntimeException) {
                report("BUSINESS_WORKER_EXCEPTION", "FAULT")
            } finally {
                subscription?.close()
                execute { false }
            }
        }, "nearby-browse-worker").apply { isDaemon = true }
        worker.start()
        return AutoCloseable {
            enabled.set(false)
            worker.interrupt()
        }
    }

    fun execute(live: () -> Boolean): Long? {
        if (Looper.myLooper() == Looper.getMainLooper() || !busy.compareAndSet(false, true)) return null
        try {
            if (!live() || Thread.currentThread().isInterrupted) { stopRound(); return null }
            if (scope != null && !active(live)) stopRound()
            if (!usable(accessibility.status())) return null
            var first: PageSnapshot? = null
            if (scope == null) {
                if (!actionConsumer.isDrained()) return 500L
                first = readPage() ?: return null
                if (admissionRejection(first) != null) return null
                scope = first.finishedStatus
                roundIdentity = UUID.randomUUID().toString()
                report("ROUND_STARTED")
                deadline = clock() + random.nextLong(600L, 801L) * 1_000L
            }
            val next = drive(live, first)
            if (scope != null && !active(live)) stopRound()
            return if (scope != null) next ?: 500L else null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            stopRound()
            return null
        } finally {
            busy.set(false)
        }
    }

    private fun drive(live: () -> Boolean, first: PageSnapshot?): Long? {
        if (!active(live)) return null
        val active = visit
        if (active != null) {
            if (active.result == null) {
                val result = active.child.execute { active(live) }
                if (!result.finished) return 500L
                active.result = result
            }
            val receipt = checkNotNull(active.result)
            if (!receipt.returnedToParent) {
                stopRound("ROUND_DEFERRED")
                return null
            }
            val page = currentList(live) ?: return null
            if (!NearbyPage.matches(page)) {
                if (page.partialReason == null) { stopRound("ROUND_DEFERRED") }
                return null
            }
            // A failed but actually returned child ends this visit, not the main business.
            visit = null
            preferProfile = false
            return random.nextLong(500, 701)
        }

        if (endingStep != 0 || endingAction != null) return finish(live)
        val page = first ?: currentList(live) ?: return null
        val scope = NearbyPage.listScope(page) ?: run {
            if (NearbyPage.dynamicSelected(page) || page.partialReason == null) {
                stopRound("ROUND_DEFERRED")
            }
            return null
        }
        swipe?.let { action ->
            if (action.status == null || !actionConsumer.isDrained() || page.version <= action.version) return null
            swipe = null
            // The attempt is settled, not necessarily dispatched or successful.
            // Re-evaluate current targets; no historical swipe result grants or denies a visit.
            preferProfile = true
        }

        val content = scope.read()
        val ad = if (content != null) content.advertisement else scope.advertisement()
        closing?.let { action ->
            val status = action.status ?: return null
            if (!actionConsumer.isDrained() || page.version <= action.version) return null
            closing = null
            when {
                status == GestureStatus.NOT_DISPATCHED ->
                    report("NEARBY_AD_CLOSE_NOT_DISPATCHED", "ANOMALY")
                ad != null && ad.bounds == null ->
                    report("NEARBY_AD_CLOSE_UNCONFIRMED", "ANOMALY")
                ad != null ->
                    report("NEARBY_AD_STILL_PRESENT_AFTER_CLOSE", "ANOMALY")
                // The current complete page no longer contains the known component.
                // Its observed absence is not a successful physical receipt.
                else -> Unit
            }
        }
        if (ad == null) closeAttempted = false

        // Only an unresolved physical action or an active child delays the original deadline.
        if (clock() >= deadline) {
            preferProfile = false
            return finish(live)
        }

        val close = ad?.close
        if (close != null && !closeAttempted) {
            val coordinates = gesture.coordinates() ?: return null
            val actionId = UUID.randomUUID().toString()
            val rect = ScreenRect(close.left, close.top, close.right, close.bottom)
            closeAttempted = true
            val checkpoint = PendingAction(page.version)
            closing = checkpoint
            val request = GestureIntentRequest(actionId, GestureIntent.Tap(rect, rect, 90L),
                GestureExecutionContext(coordinates), "nearby-ad-close")
            actionConsumer.submit({ active(live) }, page, request, checkpoint.action,
                awaitReceipt = false) { fresh -> NearbyPage.advertisement(fresh)?.takeIf { it == ad }?.close }
            return random.nextLong(500, 701)
        }

        content ?: return null
        val region = content.scrollRegion
        val target = if (preferProfile || region == null)
            content.targets().randomOrNull(random)
        else null
        if (target != null) {
            val child = createProfile(checkNotNull(roundIdentity), NearbyPage::matches) { fresh ->
                target.bounds.takeIf { NearbyPage.target(fresh, it) == target }
            }
            val started = Visit(child)
            visit = started
            val result = child.execute { active(live) }
            if (result.finished) started.result = result
            return 500L
        }

        if (region == null) return null
        val coordinates = gesture.coordinates() ?: return null
        val id = UUID.randomUUID().toString()
        val checkpoint = PendingAction(page.version)
        swipe = checkpoint
        val request = GestureIntentRequest(
            id, GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom),
                VerticalSwipeDirection.UP, 520L),
            GestureExecutionContext(coordinates), "nearby-list-scroll"
        )
        val submitted = actionConsumer.submit({ active(live) }, page, request, checkpoint.action,
            awaitReceipt = false) { fresh -> NearbyPage.read(fresh)?.scrollRegion }
        if (submitted == GestureStatus.NOT_DISPATCHED) preferProfile = true
        return random.nextLong(500, 701)
    }

    private fun finish(live: () -> Boolean): Long? {
        if (!active(live) || !actionConsumer.isDrained()) return null
        val page = currentList(live) ?: return null
        endingAction?.let { action ->
            val status = action.status ?: return null
            if (page.version <= action.version) return null
            if (status == GestureStatus.NOT_DISPATCHED) endingAction = null
            else if (status != GestureStatus.COMPLETED) {
                stopRound("ROUND_DEFERRED")
                return null
            } else if (endingStep == 0 && NearbyPage.dynamicSelected(page)) {
                endingAction = null
                endingStep = 1
            } else if (endingStep == 1 && NearbyPage.dynamicSelected(page)) {
                // The original destination contract is dynamic selected. Do not claim that
                // the double tap physically changed content; it has its own settled receipt.
                endingAction = null
                stopRound("ROUND_COMPLETE")
                return null
            } else {
                if (page.partialReason == null) { stopRound("ROUND_DEFERRED") }
                return null
            }
        }
        val target = if (endingStep == 0) NearbyPage.dynamicControl(page) else NearbyPage.homeControl(page)
        if (target == null) return null
        val coordinate = gesture.coordinates() ?: return null
        val rect = ScreenRect(target.left, target.top, target.right, target.bottom)
        val intent = if (endingStep == 0) GestureIntent.Tap(rect, rect, 90L)
            else GestureIntent.DoubleTap(rect, rect, 90L, 150L)
        val actionId = UUID.randomUUID().toString()
        val checkpoint = PendingAction(page.version)
        endingAction = checkpoint
        val request = GestureIntentRequest(actionId, intent, GestureExecutionContext(coordinate),
            if (endingStep == 0) "nearby-close-dynamic" else "nearby-close-home")
        val locator = if (endingStep == 0) NearbyPage::dynamicControl else NearbyPage::homeControl
        actionConsumer.submit({ active(live) }, page, request, checkpoint.action,
            awaitReceipt = false, locateTarget = locator)
        return random.nextLong(500, 701)
    }

    private fun currentList(live: () -> Boolean): PageSnapshot? =
        readPage()?.takeIf { current(live, it) }
}
