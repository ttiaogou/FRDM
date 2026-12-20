package com.freedom.transactions.dynamic

import com.freedom.transactions.page.NodeUnavailable
import com.freedom.runtimelog.RuntimeLog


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
import com.freedom.transactions.page.selectedMainTab
import com.freedom.transactions.page.bounds
import com.freedom.transactions.page.protectedText
import com.freedom.gesture.api.*
import com.freedom.transactions.profile.ProfileVisitTransaction
import com.freedom.transactions.profile.ProfileSurface
import com.freedom.transactions.profile.personalDynamicTab
import com.freedom.transactions.profile.profileAboutTab
import com.freedom.transactions.profile.profileShell
import com.freedom.transactions.profile.profileTabSelection
import kotlin.math.ln
import kotlin.math.roundToLong
import kotlin.random.Random


/** Only the selected personal-feed list and its required local evidence. */
internal class PersonalFeed(
    val regions: List<Rect>,
    val scroll: Rect?,
    val end: Boolean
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

        fun read(page: AccessibilityNodeInfo, preferSwipe: Boolean = false): PersonalFeed? =
            source(page)?.use { readConfirmed(it, preferSwipe) }

        fun readConfirmed(surface: ProfileSurface, preferSwipe: Boolean): PersonalFeed? {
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
                    for (node in nodes.walk(list)) {
                        if (!node.isVisibleToUser || visible.none { it.intersection(node.bounds) != null }) continue
                        when (node.kind()) {
                            "TextView" -> if (!node.protectedText() && nodes.path(node).none { it.protectedText() }) {
                                val label = node.text?.toString()?.trim()?.takeIf { it.isNotBlank() }
                                    ?: node.contentDescription?.toString()?.trim().orEmpty()
                                if (node.viewIdResourceName == "$MOMO:id/loading_more_text" && label == "已加载全部" ||
                                    label == "双向关注后可查看更多动态") end = true
                            }
                        }
                        if (end) return@use PersonalFeed(emptyList(), null, true)
                    }
                    val scroll = visible.maxByOrNull { it.width().toLong() * it.height() }
                    if (preferSwipe && scroll != null) return@use PersonalFeed(emptyList(), scroll, false)
                    val regions = nodes.children(list).filter { it.isVisibleToUser && it.isEnabled }.flatMap { row ->
                        dynamicContentRegions(row).flatMap { region ->
                            visible.mapNotNull { it.intersection(region)?.intersection(row.bounds) }
                        }
                    }.filter { it.width() > 2 && it.height() > 2 }.distinct()
                    PersonalFeed(regions, scroll, end)
                }
            } catch (_: NodeUnavailable) { null }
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
    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean,
    private val departureConfirmed: (AccessibilityNodeInfo) -> Boolean
) {
    private val time = ListActiveTime()
    private var readingDurationMs: Long? = null
    private var failureReason: String? = null

    private fun interrupted() = Thread.currentThread().isInterrupted

    private val roots = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    private fun AccessibilityNodeInfo?.owned(): AccessibilityNodeInfo? = also { if (it != null) roots.add(it) }

    private inline fun <T : Any> awaitControl(onEnded: (String) -> Nothing, read: (AccessibilityNodeInfo) -> T?): Pair<AccessibilityNodeInfo, T> {
        while (!interrupted()) {
            val boundary = currentChange()
            val page = service.rootInActiveWindow.owned()
            if (page != null) {
                val otherApplication = page.packageName?.toString()?.let { it != MOMO } == true
                val usable = !otherApplication && nativeActive(page)
                if (usable) {
                    val value = read(page)
                    if (value != null) return page to value
                }
                val departed = otherApplication || (usable && scopedSurface(page)?.use { true } != true &&
                    (selectedMainTab(page) != null || departureConfirmed(page)))
                roots.remove(page)
                page.recycle()
                if (departed) {
                    report("PAGE_DEPARTED", "NORMAL")
                    onEnded("PAGE_DEPARTED")
                }
            }
            if (!awaitChange(boundary, null)) break
        }
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        RuntimeLog.normal("个人动态", "事务结果", "WAIT_ENDED")
        onEnded("WAIT_ENDED")
    }

    private fun report(reason: String, nature: String) {
        if (nature == "FAULT") RuntimeLog.fault("个人动态", "事务结果", reason, service)
        else RuntimeLog.normal("个人动态", "事务结果", reason)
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

    private fun sourceMatches(page: AccessibilityNodeInfo): Boolean =
        page.windowId == windowId && PersonalFeed.matches(page)

    private fun feed(page: AccessibilityNodeInfo, preferSwipe: Boolean = false): PersonalFeed? =
        if (page.windowId == windowId) PersonalFeed.read(page, preferSwipe) else null

    fun execute(): ProfileVisitTransaction.VisitResult? {
        try {
            if (interrupted()) return cancel()
            while (true) {
                val advanced = advance { return it }
                if (interrupted()) return cancel()
                if (!advanced) {
                    val reason = failureReason ?: "PERSONAL_DYNAMIC_EXECUTION_UNCONFIRMED"
                    if (failureReason == null) report(reason, "FAULT")
                    else report(reason, "NORMAL")
                    return ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.UNKNOWN, false, reason)
                }
                roots.forEach { it.recycle() }
                roots.clear()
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
        RuntimeLog.normal("个人动态", "事务结果", "INTERRUPTED")
        return ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.CANCELLED, false, "INTERRUPTED")
    }

    private inline fun advance(done: (ProfileVisitTransaction.VisitResult) -> Nothing): Boolean {
        if (interrupted()) return false
        val entering = readingDurationMs == null
        if (entering) {
            val (page, tab) = awaitControl({ reason -> done(ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.CANCELLED, false, reason)) }) { root ->
                parentSurface(root)?.use(::personalDynamicTab)?.takeIf { it.bounds != null && !it.selected }
            }
            RuntimeLog.normal("个人动态", "入口目标", "个人动态入口已识别")
            val status = gestureTool.tap(service, page, checkNotNull(tab.bounds))
            roots.remove(page)
            page.recycle()
            if (status != GestureStatus.COMPLETED) {
                failureReason = "PERSONAL_DYNAMIC_ENTRY_" + status.name
                return false
            }
            readingDurationMs = personalListReadingTime(count)
            RuntimeLog.normal("个人动态", "阅读开始", "count=$count")
        }
        val observed = currentChange()
        val preferSwipe = random.nextInt(100) < 70
        val (page, surface) = awaitControl({ reason -> done(ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.CANCELLED, false, reason)) }) { root ->
            scopedSurface(root)?.let { candidate ->
                if (profileTabSelection(candidate) == true || (!entering && profileTabSelection(candidate) == false && origin(candidate))) candidate
                else { candidate.close(); null }
            }
        }
        val (selectedTab, returnedToProfile, list) = surface.use {
            val selected = profileTabSelection(it)
            Triple(selected, selected == false && origin(it),
                if (selected == true) PersonalFeed.readConfirmed(it, preferSwipe) else null)
        }
        run {
            if (selectedTab != true) {
                time.pause(clock())
                if (returnedToProfile) {
                    // A verified return to the original profile is an interrupted visit,
                    // not an unknown page or a successful reading round.
                    if (!interrupted()) {
                        report("PERSONAL_DYNAMIC_UNEXPECTED_PARENT", "FAULT")
                        done(ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.FAILED, true,
                            "PERSONAL_DYNAMIC_UNEXPECTED_PARENT"))
                    }
                }
                return false
            }
            // The confirmed personal-list page owns this active time, not its local
            // scroll/card geometry. Temporary absence of that geometry cannot stop
            // the clock or veto the independently due return.
            time.resume(clock())
            val total = checkNotNull(readingDurationMs)
            val elapsed = time.elapsed(clock())
            if (elapsed >= total || list?.end == true) {
                time.pause(clock())
                roots.remove(page)
                page.recycle()
                finish()?.let { done(it) }
                return false
            }
            if (list == null || (list.scroll == null && list.regions.isEmpty())) {
                roots.remove(page)
                page.recycle()
                val remaining = (total - time.elapsed(clock())).coerceAtLeast(0L)
                if (remaining > 0L && awaitChange(observed, remaining)) return true
                if (interrupted()) throw InterruptedException()
                if (time.elapsed(clock()) < total) {
                    report("WAIT_ENDED", "NORMAL")
                    done(ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.CANCELLED, false, "WAIT_ENDED"))
                }
                time.pause(clock())
                finish()?.let { done(it) }
                return false
            }
            val scrollRegion = list.scroll
            val canClick = list.regions.isNotEmpty()
            if (canClick && (!preferSwipe || scrollRegion == null)) {
                RuntimeLog.normal("个人动态", "详情目标", "可用内容区域已识别")
                val detail = createDetail(::sourceMatches, { feed(it)?.regions.orEmpty() })
                time.pause(clock())
                roots.remove(page)
                page.recycle()
                val returned = detail.execute { fresh ->
                    selectedMainTab(fresh) != null || parentSurface(fresh)?.use { true } == true || departureConfirmed(fresh)
                } ?: return false
                if (!returned.returnedToParent) {
                    RuntimeLog.normal("个人动态", "详情结果", "childReturnResult=false; status=${returned.status}; reason=${returned.reason}")
                    done(ProfileVisitTransaction.VisitResult(
                        if (returned.status == DynamicDetailTransaction.Result.Status.CANCELLED)
                            ProfileVisitTransaction.Status.CANCELLED else if (returned.status == DynamicDetailTransaction.Result.Status.COMPLETED)
                            ProfileVisitTransaction.Status.COMPLETED else if (returned.status == DynamicDetailTransaction.Result.Status.FAILED)
                            ProfileVisitTransaction.Status.FAILED else ProfileVisitTransaction.Status.UNKNOWN,
                        false, returned.reason))
                }
                return true
            }
            val region = scrollRegion ?: return false
            val status = gestureTool.swipeUp(service, page, region, "personal-dynamic-list-scroll")
            if (status == GestureStatus.COMPLETED) {
                return true
            }
            failureReason = "PERSONAL_DYNAMIC_SCROLL_" + status.name
            roots.remove(page)
            page.recycle()
            finish()?.let { done(it) }
        }
        return false
    }

    private fun finish(): ProfileVisitTransaction.VisitResult? {
        if (interrupted()) throw InterruptedException()
        val (current, destination) = awaitControl({ reason -> return ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.CANCELLED, false, reason) }) { root ->
            scopedSurface(root)?.use {
                when (profileTabSelection(it)) {
                    false -> if (origin(it)) true to null else null
                    true -> profileAboutTab(it)?.let { bounds -> false to bounds }
                    null -> null
                }
            }
        }
        if (destination.first) {
            val reason = failureReason
            return ProfileVisitTransaction.VisitResult(
                if (reason == null) ProfileVisitTransaction.Status.COMPLETED else ProfileVisitTransaction.Status.FAILED,
                true, reason)
        }
        val target = checkNotNull(destination.second)
        val status = gestureTool.tap(service, current, target)
        if (status != GestureStatus.COMPLETED) {
            val reason = "PERSONAL_DYNAMIC_RETURN_" + status.name
            report(reason, "NORMAL")
            return ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.UNKNOWN, false,
                failureReason ?: "PERSONAL_DYNAMIC_EXECUTION_UNCONFIRMED")
        }
        val reason = failureReason
        RuntimeLog.normal("个人动态", "事务结果", "PERSONAL_DYNAMIC_RETURN_ACTION_COMPLETED")
        return ProfileVisitTransaction.VisitResult(
            if (reason == null) ProfileVisitTransaction.Status.COMPLETED else ProfileVisitTransaction.Status.FAILED,
            true, reason)
    }
}
