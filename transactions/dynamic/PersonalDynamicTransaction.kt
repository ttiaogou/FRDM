package com.freedom.transactions.dynamic

import com.freedom.observation.api.Observation
import com.freedom.observation.event.*

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import com.freedom.transactions.page.valid
import com.freedom.transactions.page.intersection
import com.freedom.transactions.page.subtract
import com.freedom.transactions.page.kind
import com.freedom.transactions.page.visibleRegion
import com.freedom.transactions.page.usable
import com.freedom.transactions.page.id
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.transactions.page.MOMO
import com.freedom.transactions.page.nativeActive
import com.freedom.transactions.page.bounds
import com.freedom.transactions.page.protectedText
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.GestureApi
import com.freedom.reading.ListReadingAction
import com.freedom.reading.ListReadingPlan
import com.freedom.reading.ReadingPolicy
import com.freedom.transactions.profile.ProfileVisitTransaction
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.profile.ProfileSurface
import com.freedom.transactions.profile.personalDynamicTab
import com.freedom.transactions.profile.profileAboutTab
import com.freedom.transactions.profile.profileShell
import com.freedom.transactions.profile.profileTabSelection
import java.util.UUID
import kotlin.math.ln
import kotlin.math.roundToLong
import kotlin.random.Random

private const val LIST_SWIPE_MS = 1800L
private const val LIST_CLICK_MS = 1000L

/** Only the selected personal-feed list and its required local evidence. */
internal class PersonalFeed(
    val regions: List<Rect>,
    val scroll: Rect?,
    val end: Boolean,
    val loading: Boolean
) {
    companion object {
        private fun source(page: AccessibilityNodeInfo): ProfileSurface? {
            val surface = profileShell(page) ?: return null
            var retained = false
            try {
                if (profileTabSelection(surface) != true) return null
                retained = true
                return surface
            } finally { if (!retained) surface.close() }
        }

        fun matches(page: AccessibilityNodeInfo): Boolean = source(page)?.use { true } == true

        fun read(page: AccessibilityNodeInfo): PersonalFeed? = source(page)?.use(::readConfirmed)

        fun readConfirmed(surface: ProfileSurface): PersonalFeed? {
            val tree = surface.tree
            val pager = surface.pager ?: return null
            return try {
                DynamicNodes(tree.root).use { nodes ->
                    fun AccessibilityNodeInfo.kind() = className?.toString()?.substringAfterLast('.')
                    // Nested media lists cannot own the profile tab. Stop descending at each
                    // actual list, then check the unique visible outer list.
                    val list = nodes.walk(pager.node) { it.kind() != "RecyclerView" }.singleOrNull {
                        it != pager.node && it.kind() == "RecyclerView" && it.isVisibleToUser &&
                            it.isEnabled && pager.node.bounds.intersection(it.bounds) != null
                    } ?: return@use null
                    val viewport = list.bounds.intersection(pager.node.bounds)?.intersection(tree.window) ?: return@use null
                    val outside = dynamicObstacles(tree.root, list, viewport) ?: return@use null
                    val visible = outside.fold(listOf(viewport)) { regions, cut -> regions.flatMap { it.subtract(cut) } }
                    var end = false
                    var loading = false
                    for (node in nodes.walk(list)) {
                        if (!node.isVisibleToUser || visible.none { it.intersection(node.bounds) != null }) continue
                        when (node.kind()) {
                            "ProgressBar" -> loading = true
                            "TextView" -> if (!node.protectedText() && nodes.path(node).none { it.protectedText() }) {
                                val label = node.text?.toString()?.trim()?.takeIf { it.isNotBlank() }
                                    ?: node.contentDescription?.toString()?.trim().orEmpty()
                                if (node.viewIdResourceName == "$MOMO:id/loading_more_text" && label == "已加载全部" ||
                                    label == "双向关注后可查看更多动态") end = true
                            }
                        }
                        if (end) return@use PersonalFeed(emptyList(), null, true, loading)
                    }
                    if (loading) return@use PersonalFeed(emptyList(), null, false, true)
                    val regions = nodes.children(list).filter { it.isVisibleToUser && it.isEnabled }.flatMap { row ->
                        dynamicContentRegions(row).flatMap { region ->
                            visible.mapNotNull { it.intersection(region)?.intersection(row.bounds) }
                        }
                    }.filter { it.width() > 2 && it.height() > 2 }.distinct()
                    PersonalFeed(regions, visible.maxByOrNull { it.width().toLong() * it.height() }, end, loading)
                }
            } catch (_: DynamicNodes.Unavailable) { null }
        }
    }
}

/** Monotonic active-list budget. The detail transaction owns its own clock. */
internal class ListActiveTime {
    private var accumulated = 0L
    private var start: Long? = null
    fun resume(now: Long) { if (start == null) start = now }
    fun pause(now: Long) { accumulated = elapsed(now); start = null }
    fun elapsed(now: Long): Long = accumulated + (start?.let { (now - it).coerceAtLeast(0L) } ?: 0L)
}

/** Personal dynamic count is a business-specific time basis, not a public algorithm input. */
internal fun personalListReadingTime(count: Int): Long {
    require(count > 10)
    return (10_000.0 + 8_000.0 * ln(count / 10.0)).roundToLong()
}

/** A profile-owned visit; never a registered main business. */
internal class PersonalDynamicTransaction(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val count: Int,
    private val windowId: Int,
    private val origin: (ProfileSurface) -> Boolean,
    private val createDetail: ((AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val random: Random = Random.Default,
    private val navigationPause: (Long) -> Unit = { Thread.sleep(it) },
    private val observation: Observation? = null,
    private val observationOrigin: RoundOrigin? = null
) {
    private val id = "personal-dynamic-" + UUID.randomUUID()
    private var completed: ProfileVisitTransaction.VisitResult? = null
    private val actionConsumer = TransactionAction(service, gestureTool, origin = { id }, observation = observation, observationOrigin = observationOrigin)
    private val entry = ActionStep()
    private val back = ActionStep()
    private val time = ListActiveTime()
    private var plan: ListReadingPlan? = null
    private var index = 0
    private var scroll: ActionStep? = null
    private var ending = false
    private var failureReason: String? = null

    private fun active(live: () -> Boolean) = !Thread.currentThread().isInterrupted && live()

    private val roots = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    private fun AccessibilityNodeInfo?.owned(): AccessibilityNodeInfo? = also { if (it != null) roots.add(it) }

    @Suppress("DEPRECATION")
    private fun readRoot(live: () -> Boolean): AccessibilityNodeInfo? {
        if (!active(live)) return null
        val root = service.rootInActiveWindow ?: return null
        var kept = false
        try {
            if (!active(live) || !nativeActive(root)) return null
            kept = true
            return root.owned()
        } finally { if (!kept) root.recycle() }
    }

    /** This profile child owns its page samples and return confirmation. */
    private fun confirmed(live: () -> Boolean, accept: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val page = readRoot(live) ?: return null
        if (!accept(page)) {
            roots.remove(page)
            page.recycle()
            return null
        }
        return page
    }

    private fun settledTransition(live: () -> Boolean,
                                  source: (AccessibilityNodeInfo) -> Boolean,
                                  destination: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val page = readRoot(live) ?: return null
        if (source(page) == destination(page)) {
            roots.remove(page)
            page.recycle()
            return null
        }
        return page
    }

    private fun returnToComponent(live: () -> Boolean, step: ActionStep,
                                  side: (AccessibilityNodeInfo) -> Boolean?,
                                  control: (AccessibilityNodeInfo) -> Rect?): AccessibilityNodeInfo? {
        if (!active(live)) return null
        val page = readRoot(live) ?: return null
        val state = side(page)
        if (state == null) {
            roots.remove(page)
            page.recycle()
            return null
        }
        if (step.submitted || state) {
            if (state) {
                actionConsumer.clearReturnCheckpoint(step)
                return page
            }
            if (step.submitted && step.status == null) return null
            actionConsumer.clearReturnCheckpoint(step)
        }
        val target = control(page) ?: return null
        if (actionConsumer.tap(live, page, target, step) { fresh -> if (side(fresh) == false) control(fresh) else null } ==
            GestureStatus.NOT_DISPATCHED) return null
        val arrived = confirmed(live) { side(it) == true } ?: return null
        if (!active(live)) return null
        actionConsumer.clearReturnCheckpoint(step)
        return arrived
    }

    private fun report(reason: String, nature: String) {
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.profile", observationOrigin, id,
                reason, nature == "FAULT"), occurredAtNanos = System.nanoTime())
        } }
    }

    private fun scopedSurface(page: AccessibilityNodeInfo): ProfileSurface? =
        if (page.windowId == windowId) profileShell(page) else null

    // A positive profile identity does not prove that its about tab is selected.
    // An unknown selection is neither a return nor a source.
    private fun parentSurface(page: AccessibilityNodeInfo): ProfileSurface? {
        val surface = scopedSurface(page) ?: return null
        var retained = false
        try {
            if (profileTabSelection(surface) != false || !origin(surface)) return null
            retained = true
            return surface
        } finally { if (!retained) surface.close() }
    }

    private fun parentMatches(page: AccessibilityNodeInfo): Boolean = parentSurface(page)?.use { true } == true

    private fun sourceMatches(page: AccessibilityNodeInfo): Boolean =
        page.windowId == windowId && PersonalFeed.matches(page)

    private fun feed(page: AccessibilityNodeInfo): PersonalFeed? =
        if (page.windowId == windowId) PersonalFeed.read(page) else null

    fun execute(live: () -> Boolean): ProfileVisitTransaction.VisitResult? {
        try {
            completed = null
            if (!active(live)) return cancel()
            while (true) {
                val wait = advance(live)
                if (!active(live)) return cancel()
                if (completed != null) return completed
                if (wait == null) {
                    val reason = failureReason ?: "PERSONAL_DYNAMIC_EXECUTION_UNCONFIRMED"
                    report(reason, "FAULT")
                    return ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.UNKNOWN, false, reason)
                }
                roots.forEach { it.recycle() }
                roots.clear()
                if (wait != null) navigationPause(wait)
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return cancel()
        } finally {
            actionConsumer.retire(entry)
            actionConsumer.retire(back)
            scroll?.let(actionConsumer::retire)
            roots.forEach { it.recycle() }
            roots.clear()
        }
    }

    private fun cancel(): ProfileVisitTransaction.VisitResult {
        actionConsumer.retire(entry)
        actionConsumer.retire(back)
        scroll?.let(actionConsumer::retire)
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.profile", observationOrigin, id,
                "STOPPED", false, result = ObservationResult.CANCELLED), occurredAtNanos = System.nanoTime())
        } }
        return ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.CANCELLED, false, "STOPPED")
            .also { completed = it }
    }

    private fun advance(live: () -> Boolean): Long? {
        if (!active(live)) return null
        if (ending) { finish(live); return null }
        var confirmedEntry: AccessibilityNodeInfo? = null
        if (plan == null) {
            if (!entry.submitted) {
                var page = readRoot(live) ?: return null
                var confirmedParent: AccessibilityNodeInfo? = null
                var tab = parentSurface(page)?.use(::personalDynamicTab)
                if (tab == null || tab.bounds == null || tab.selected) {
                    // Recheck the actual parent using the existing navigation confirmation.
                    page = confirmed({ active(live) }, ::parentMatches).owned() ?: return null
                    confirmedParent = page
                    tab = parentSurface(page)?.use(::personalDynamicTab)
                }
                if (tab == null || tab.bounds == null || tab.selected) {
                    report("PERSONAL_DYNAMIC_ENTRY_UNAVAILABLE", "FAULT")
                    failureReason = "PERSONAL_DYNAMIC_ENTRY_UNAVAILABLE"
                    ending = true
                    finish(live, confirmedParent)
                    return null
                }
                val status = actionConsumer.tap({ active(live) }, page, tab.bounds, entry) { fresh ->
                    parentSurface(fresh)?.use(::personalDynamicTab)
                        ?.takeUnless { it.selected }?.bounds
                }
                if (status == GestureStatus.NOT_DISPATCHED) return null
            }
            val arrived = settledTransition({ active(live) }, ::parentMatches, ::sourceMatches).owned() ?: return null
            actionConsumer.retire(entry)
            if (parentMatches(arrived)) {
                val status = entry.status ?: GestureStatus.UNKNOWN
                failureReason = "PERSONAL_DYNAMIC_ENTRY_${status.name}_NO_PROGRESS"
                report("PERSONAL_DYNAMIC_ENTRY_NO_PROGRESS",
                    if (status == GestureStatus.CANCELLED) "NORMAL" else "FAULT")
                ending = true
                finish(live, arrived)
                return null
            }
            plan = ReadingPolicy.listPlan(personalListReadingTime(count), LIST_SWIPE_MS, LIST_CLICK_MS, random)
            confirmedEntry = arrived
        }
        // A confirmed child return can supply the same current parent evidence.
        // Post-scroll and other independent observations retain their original contract.
        val page = confirmedEntry?.takeIf { active(live) && nativeActive(it) } ?: readRoot(live)
        val surface = page?.let(::scopedSurface)
        try {
            val selectedTab = surface?.let(::profileTabSelection)
            if (page == null || surface == null || selectedTab != true) {
                time.pause(clock())
                if (page != null && surface != null && selectedTab == false && origin(surface)) {
                    // A verified return to the original profile is an interrupted visit,
                    // not an unknown page or a successful reading round.
                    val returned = confirmed({ active(live) }, ::parentMatches).owned() ?: return null
                    if (nativeActive(returned) && active(live)) {
                        observation?.let { archive -> runCatching {
                            archive.submit(ObservationRecord.fromTransaction("transactions.profile", observationOrigin, id,
                                "PERSONAL_DYNAMIC_RETURN_CONFIRMED", false, result = ObservationResult.SUCCESS)
                                .copy(attributes = mapOf("visit_status" to "FAILED",
                                    "visit_reason" to "PERSONAL_DYNAMIC_UNEXPECTED_PARENT")),
                                occurredAtNanos = System.nanoTime())
                        } }
                        completed = ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.FAILED, true,
                            "PERSONAL_DYNAMIC_UNEXPECTED_PARENT")
                    }
                }
                return null
            }
            // The confirmed personal-list page owns this active time, not its local
            // scroll/card geometry. Temporary absence of that geometry cannot stop
            // the clock or veto the independently due return.
            time.resume(clock())
            scroll?.let {
                // A fresh current page is required after the already reserved physical action.
                if (it.status == null && it.submitted) return null
                if (it.status != GestureStatus.NOT_DISPATCHED) index++
                actionConsumer.retire(it)
                scroll = null
            }
            val current = checkNotNull(plan)
            val elapsed = time.elapsed(clock())
            val list = PersonalFeed.readConfirmed(surface)
            if (elapsed >= current.totalMs || list?.end == true) {
                time.pause(clock())
                ending = true
                finish(live)
                return null
            }
            if (list == null || list.loading) return current.totalMs - elapsed
            // Superseded slots expire; never catch up missed actions beyond their time.
            while (index + 1 < current.actions.size &&
                elapsed >= current.actions[index + 1].timing.startOffsetMs) index++
            val action = current.actions.getOrNull(index) ?: return current.totalMs - elapsed
            if (elapsed < action.timing.startOffsetMs) return action.timing.startOffsetMs - elapsed
            // The plan provides preference, not permission. Use the current safe regions
            // and the actual action's existing allowance within the original active-list budget.
            val remaining = current.totalMs - elapsed
            val scrollRegion = list.scroll?.takeIf { remaining >= LIST_SWIPE_MS }
            val canClick = list.regions.isNotEmpty() && remaining >= LIST_CLICK_MS
            if (canClick && (action.action == ListReadingAction.CLICK || scrollRegion == null)) {
                // Any current safe content region is eligible for this random reading slot.
                // Missing geometry is temporary unavailability, never a changed fixed target.
                val detail = createDetail(::sourceMatches, { feed(it)?.regions.orEmpty() })
                time.pause(clock())
                val returned = detail.execute { active(live) } ?: return null
                if (!returned.returnedToParent) {
                    completed = ProfileVisitTransaction.VisitResult(
                        if (returned.status == DynamicDetailTransaction.Result.Status.CANCELLED)
                            ProfileVisitTransaction.Status.CANCELLED else ProfileVisitTransaction.Status.UNKNOWN,
                        false, returned.reason)
                    return null
                }
                val fresh = readRoot(live) ?: return null
                if (!sourceMatches(fresh)) return null
                index++
                return 0L
            }
            val region = scrollRegion ?: run {
                if (remaining >= LIST_SWIPE_MS && list.scroll == null && list.regions.isEmpty())
                    report("PERSONAL_DYNAMIC_ACTION_REGION_UNAVAILABLE", "FAULT")
                return null
            }
            val step = ActionStep()
            val status = actionConsumer.swipeUp({ active(live) }, page, region, step, "personal-dynamic-list-scroll") { fresh ->
                feed(fresh)?.takeUnless { it.loading || it.end }?.scroll
            }
            if (status != GestureStatus.NOT_DISPATCHED) {
                scroll = step
                return if (step.status != null) 0L else null
            }
            actionConsumer.retire(step)
        } finally { surface?.close() }
        return null
    }

    private fun finish(live: () -> Boolean, confirmedParent: AccessibilityNodeInfo? = null) {
        // A parent already independently confirmed in this invocation needs no second pair.
        // If it is no longer current, the existing ending path re-observes on the next step.
        val page = if (confirmedParent != null) {
            confirmedParent.takeIf { active(live) && nativeActive(it) }
        } else returnToComponent(
            live, back, { fresh ->
                if (sourceMatches(fresh)) true
                else if (parentMatches(fresh)) false
                else null
            }, control = { fresh -> profileShell(fresh)?.use(::profileAboutTab) }
        ).owned()
        if (page == null) return
        val reason = failureReason
        val status = if (reason == null) ProfileVisitTransaction.Status.COMPLETED else ProfileVisitTransaction.Status.FAILED
        if (nativeActive(page) && active(live)) {
            observation?.let { archive -> runCatching {
                archive.submit(ObservationRecord.fromTransaction("transactions.profile", observationOrigin, id,
                    "PERSONAL_DYNAMIC_RETURN_CONFIRMED", false, result = ObservationResult.SUCCESS)
                    .copy(attributes = mapOf("visit_status" to status.name) +
                        (reason?.let { mapOf("visit_reason" to it) } ?: emptyMap())),
                    occurredAtNanos = System.nanoTime())
            } }
            completed = ProfileVisitTransaction.VisitResult(status, true, reason)
        }
    }
}
