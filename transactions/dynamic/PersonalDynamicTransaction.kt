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
import com.freedom.gesture.api.*
import com.freedom.reading.ListReadingAction
import com.freedom.reading.ListReadingPlan
import com.freedom.reading.ReadingPolicy
import com.freedom.transactions.profile.ProfileVisitTransaction
import com.freedom.gesture.api.ActionStep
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
            val pager = tree.find("pagertabcontent")?.singleOrNull {
                it.kind == "ViewPager" && it.node.isVisibleToUser && it.node.bounds.valid()
            } ?: return null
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
    private val observationOrigin: RoundOrigin? = null,
    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean
) {
    private val id = "personal-dynamic-" + UUID.randomUUID()
    private val time = ListActiveTime()
    private var plan: ListReadingPlan? = null
    private var index = 0
    private var failureReason: String? = null

    private fun interrupted() = Thread.currentThread().isInterrupted

    private val roots = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    private fun AccessibilityNodeInfo?.owned(): AccessibilityNodeInfo? = also { if (it != null) roots.add(it) }

    @Suppress("DEPRECATION")
    private fun readRoot(): AccessibilityNodeInfo? {
        if (interrupted()) return null
        val root = service.rootInActiveWindow ?: return null
        var kept = false
        try {
            if (interrupted() || !nativeActive(root)) return null
            kept = true
            return root.owned()
        } finally { if (!kept) root.recycle() }
    }

    private fun awaitPage(after: Long, accept: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        var boundary = after
        while (!interrupted()) {
            val observed = currentChange()
            val page = readRoot()
            if (page != null) {
                if (accept(page)) return page
                roots.remove(page)
                page.recycle()
            }
            if (observed != boundary) {
                boundary = observed
                continue
            }
            if (!awaitChange(boundary, null)) break
            boundary = currentChange()
        }
        throw InterruptedException()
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

    fun execute(): ProfileVisitTransaction.VisitResult? {
        try {
            if (interrupted()) return cancel()
            while (true) {
                val wait = advance { return it }
                if (interrupted()) return cancel()
                if (wait == null) {
                    val reason = failureReason ?: "PERSONAL_DYNAMIC_EXECUTION_UNCONFIRMED"
                    report(reason, "FAULT")
                    return ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.UNKNOWN, false, reason)
                }
                roots.forEach { it.recycle() }
                roots.clear()
                navigationPause(wait)
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return cancel()
        } finally {
            roots.forEach { it.recycle() }
            roots.clear()
        }
    }

    private fun cancel(): ProfileVisitTransaction.VisitResult {
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.profile", observationOrigin, id,
                "INTERRUPTED", false, result = ObservationResult.CANCELLED), occurredAtNanos = System.nanoTime())
        } }
        return ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.CANCELLED, false, "INTERRUPTED")
    }

    private inline fun advance(done: (ProfileVisitTransaction.VisitResult) -> Nothing): Long? {
        if (interrupted()) return null
        var confirmedEntry: AccessibilityNodeInfo? = null
        if (plan == null) {
            val page = readRoot() ?: return null
            val tab = parentSurface(page)?.use(::personalDynamicTab)
            if (tab == null || tab.bounds == null || tab.selected) {
                failureReason = "PERSONAL_DYNAMIC_ENTRY_UNAVAILABLE"
                report(checkNotNull(failureReason), "FAULT")
                if (parentMatches(page)) {
                    done(ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.FAILED, true, failureReason))
                }
                return null
            }
            val boundary = currentChange()
            val step = ActionStep()
            val status = try {
                gestureTool.tap(service, page, tab.bounds, step) { fresh ->
                    parentSurface(fresh)?.use(::personalDynamicTab)?.takeUnless { it.selected }?.bounds
                }
            } catch (e: InterruptedException) {
                gestureTool.retire(step)
                throw e
            }
            if (status != GestureStatus.COMPLETED) {
                failureReason = "PERSONAL_DYNAMIC_ENTRY_" + status.name
                return null
            }
            val arrived = awaitPage(boundary, ::sourceMatches)
            plan = ReadingPolicy.listPlan(personalListReadingTime(count), LIST_SWIPE_MS, LIST_CLICK_MS, random)
            confirmedEntry = arrived
        }
        // A confirmed child return can supply the same current parent evidence.
        // Post-scroll and other independent observations retain their original contract.
        val page = confirmedEntry?.takeIf { !interrupted() && nativeActive(it) } ?: readRoot()
        val surface = page?.let(::scopedSurface)
        try {
            val selectedTab = surface?.let(::profileTabSelection)
            if (page == null || surface == null || selectedTab != true) {
                time.pause(clock())
                if (page != null && surface != null && selectedTab == false && origin(surface)) {
                    // A verified return to the original profile is an interrupted visit,
                    // not an unknown page or a successful reading round.
                    if (!interrupted()) {
                        observation?.let { archive -> runCatching {
                            archive.submit(ObservationRecord.fromTransaction("transactions.profile", observationOrigin, id,
                                "PERSONAL_DYNAMIC_RETURN_CONFIRMED", false, result = ObservationResult.SUCCESS)
                                .copy(attributes = mapOf("visit_status" to "FAILED",
                                    "visit_reason" to "PERSONAL_DYNAMIC_UNEXPECTED_PARENT")),
                                occurredAtNanos = System.nanoTime())
                        } }
                        done(ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.FAILED, true,
                            "PERSONAL_DYNAMIC_UNEXPECTED_PARENT"))
                    }
                }
                return null
            }
            // The confirmed personal-list page owns this active time, not its local
            // scroll/card geometry. Temporary absence of that geometry cannot stop
            // the clock or veto the independently due return.
            time.resume(clock())
            val current = checkNotNull(plan)
            val elapsed = time.elapsed(clock())
            val list = PersonalFeed.readConfirmed(surface)
            if (elapsed >= current.totalMs || list?.end == true) {
                time.pause(clock())
                finish()?.let { done(it) }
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
                val returned = detail.execute() ?: return null
                if (!returned.returnedToParent) {
                    done(ProfileVisitTransaction.VisitResult(
                        if (returned.status == DynamicDetailTransaction.Result.Status.CANCELLED)
                            ProfileVisitTransaction.Status.CANCELLED else ProfileVisitTransaction.Status.UNKNOWN,
                        false, returned.reason))
                }
                index++
                return 0L
            }
            val region = scrollRegion ?: return current.totalMs - elapsed
            val step = ActionStep()
            val status = try {
                gestureTool.swipeUp(service, page, region, step, "personal-dynamic-list-scroll") { fresh ->
                    feed(fresh)?.takeUnless { it.loading || it.end }?.scroll
                }
            } catch (e: InterruptedException) {
                gestureTool.retire(step)
                throw e
            }
            if (status == GestureStatus.COMPLETED) {
                index++
                return 0L
            }
            failureReason = "PERSONAL_DYNAMIC_SCROLL_" + status.name
            finish()?.let { done(it) }
        } finally { surface?.close() }
        return null
    }

    private fun finish(): ProfileVisitTransaction.VisitResult? {
        if (interrupted()) throw InterruptedException()
        val current = readRoot() ?: return null
        val page = if (parentMatches(current)) current else {
            if (!sourceMatches(current)) return null
            val target = profileShell(current)?.use(::profileAboutTab) ?: run {
                report("PERSONAL_DYNAMIC_RETURN_CONTROL_UNAVAILABLE", "FAULT")
                return null
            }
            val boundary = currentChange()
            val step = ActionStep()
            val status = try {
                gestureTool.tap(service, current, target, step) { fresh ->
                    if (sourceMatches(fresh)) profileShell(fresh)?.use(::profileAboutTab) else null
                }
            } catch (e: InterruptedException) {
                gestureTool.retire(step)
                throw e
            }
            if (status != GestureStatus.COMPLETED) {
                report("PERSONAL_DYNAMIC_RETURN_" + status.name, "FAULT")
                return null
            }
            awaitPage(boundary, ::parentMatches)
        }
        val reason = failureReason
        val status = if (reason == null) ProfileVisitTransaction.Status.COMPLETED else ProfileVisitTransaction.Status.FAILED
        if (nativeActive(page) && !interrupted()) {
            observation?.let { archive -> runCatching {
                archive.submit(ObservationRecord.fromTransaction("transactions.profile", observationOrigin, id,
                    "PERSONAL_DYNAMIC_RETURN_CONFIRMED", false, result = ObservationResult.SUCCESS)
                    .copy(attributes = mapOf("visit_status" to status.name) +
                        (reason?.let { mapOf("visit_reason" to it) } ?: emptyMap())),
                    occurredAtNanos = System.nanoTime())
            } }
            return ProfileVisitTransaction.VisitResult(status, true, reason)
        }
        return null
    }
}
