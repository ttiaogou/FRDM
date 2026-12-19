package com.freedom.transactions.dynamic

import com.freedom.runtimelog.RuntimeLog


import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import com.freedom.transactions.page.PageTree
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
import com.freedom.transactions.profile.ProfileVisitTransaction
import com.freedom.transactions.profile.personalDynamicSelected
import com.freedom.transactions.profile.profileAboutSelected
import com.freedom.transactions.profile.personalDynamicTab
import com.freedom.transactions.profile.profileAboutTab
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
        fun matches(page: AccessibilityNodeInfo): Boolean =
            personalDynamicSelected(page) == true

        fun read(page: AccessibilityNodeInfo, preferSwipe: Boolean = false): PersonalFeed? =
            if (matches(page)) PageTree.read(page)?.use { readConfirmed(it, preferSwipe) } else null

        fun readConfirmed(tree: PageTree, preferSwipe: Boolean): PersonalFeed? {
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
                    for (node in nodes.walk(list)) {
                        if (!node.isVisibleToUser || visible.none { it.intersection(node.bounds) != null }) continue
                        when (node.kind()) {
                            "TextView" -> if (!node.protectedText() && nodes.path(node).none { it.protectedText() }) {
                                val label = node.text?.toString()?.trim()?.takeIf { it.isNotBlank() }
                                    ?: node.contentDescription?.toString()?.trim().orEmpty()
                                if (node.viewIdResourceName == "$MOMO:id/loading_more_text" && label == "已加载全部" ||
                                    label == "双向关注后可查看更多动态") return@use PersonalFeed(emptyList(), null, true)
                            }
                        }
                    }
                    val scroll = visible.maxByOrNull { it.width().toLong() * it.height() }
                    if (preferSwipe && scroll != null) return@use PersonalFeed(emptyList(), scroll, false)
                    val regions = nodes.children(list).filter { it.isVisibleToUser && it.isEnabled }.flatMap { row ->
                        dynamicContentRegions(row).flatMap { region ->
                            visible.mapNotNull { it.intersection(region)?.intersection(row.bounds) }
                        }
                    }.filter { it.width() > 2 && it.height() > 2 }.distinct()
                    PersonalFeed(regions, scroll, false)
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
    fun remaining(now: Long, total: Long): Long? = start?.let { (total - elapsed(now)).coerceAtLeast(0L) }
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
    private val createDetail: ((AccessibilityNodeInfo, Rect) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val random: Random = Random.Default,
    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean
) {
    private val time = ListActiveTime()
    private var readingDurationMs: Long? = null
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

    private fun <T : Any> awaitControl(read: (AccessibilityNodeInfo) -> T?): Pair<AccessibilityNodeInfo, T> {
        while (!interrupted()) {
            val boundary = currentChange()
            val page = readRoot()
            if (page != null) {
                val value = read(page)
                if (value != null) return page to value
                roots.remove(page)
                page.recycle()
            }
            if (!awaitChange(boundary, null)) break
        }
        throw InterruptedException()
    }

    private fun report(reason: String, nature: String) {
        if (nature == "FAULT") RuntimeLog.fault("个人动态", "事务结果", reason, service)
        else RuntimeLog.normal("个人动态", "事务结果", reason)
    }

    private fun sourceMatches(page: AccessibilityNodeInfo): Boolean =
        page.windowId == windowId && PersonalFeed.matches(page)

    private fun feed(page: AccessibilityNodeInfo, preferSwipe: Boolean = false): PersonalFeed? =
        if (page.windowId == windowId) PersonalFeed.read(page, preferSwipe) else null

    fun execute(): ProfileVisitTransaction.VisitResult {
        try {
            if (interrupted()) return cancel()
            while (true) {
                val advanced = advance { return it }
                if (interrupted()) return cancel()
                if (!advanced) {
                    val reason = failureReason ?: "PERSONAL_DYNAMIC_EXECUTION_UNCONFIRMED"
                    report(reason, "FAULT")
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
            val (page, tab) = awaitControl { root ->
                if (root.windowId == windowId) personalDynamicTab(root)?.takeIf { it.selected || it.bounds != null }
                else null
            }
            if (!tab.selected) {
                RuntimeLog.normal("个人动态", "入口目标", "个人动态入口已识别")
                val status = gestureTool.tap(service, page, checkNotNull(tab.bounds)) { fresh ->
                    if (fresh.windowId == windowId) personalDynamicTab(fresh)?.takeUnless { it.selected }?.bounds
                    else null
                }
                if (status != GestureStatus.COMPLETED) {
                    failureReason = "PERSONAL_DYNAMIC_ENTRY_" + status.name
                    return false
                }
            }
            roots.remove(page)
            page.recycle()
            readingDurationMs = personalListReadingTime(count)
            RuntimeLog.normal("个人动态", "阅读开始", "count=$count")
        }
        val total = checkNotNull(readingDurationMs)
        val observed = currentChange()
        if (time.elapsed(clock()) >= total) {
            time.pause(clock())
            finish()?.let { done(it) }
            return false
        }
        val preferSwipe = random.nextInt(100) < 70
        val page = readRoot()
        val selected = page?.takeIf { it.windowId == windowId }?.let(::personalDynamicSelected)
        if (selected != true) {
            if (!entering && page?.windowId == windowId && profileAboutSelected(page) == true) {
                time.pause(clock())
                report("PERSONAL_DYNAMIC_UNEXPECTED_PARENT", "FAULT")
                done(ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.FAILED, true,
                    "PERSONAL_DYNAMIC_UNEXPECTED_PARENT"))
            }
            if (page != null) {
                roots.remove(page)
                page.recycle()
            }
            val remaining = time.remaining(clock(), total)
            if ((remaining == null || remaining > 0L) && awaitChange(observed, remaining)) return true
            if (interrupted() || time.elapsed(clock()) < total) throw InterruptedException()
            time.pause(clock())
            finish()?.let { done(it) }
            return false
        }
        checkNotNull(page)
        time.resume(clock())
        val list = PageTree.read(page)?.use { PersonalFeed.readConfirmed(it, preferSwipe) }
        run {
            if (time.elapsed(clock()) >= total || list?.end == true) {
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
                if (interrupted() || time.elapsed(clock()) < total) throw InterruptedException()
                time.pause(clock())
                finish()?.let { done(it) }
                return false
            }
            val scrollRegion = list.scroll
            val canClick = list.regions.isNotEmpty()
            if (canClick && (!preferSwipe || scrollRegion == null)) {
                RuntimeLog.normal("个人动态", "详情目标", "可用内容区域已识别")
                val detail = createDetail({ root, _ -> sourceMatches(root) }, { feed(it)?.regions.orEmpty() })
                time.pause(clock())
                roots.remove(page)
                page.recycle()
                val returned = detail.execute() ?: return false
                if (!returned.returnedToParent) {
                    if (returned.status != DynamicDetailTransaction.Result.Status.CANCELLED) RuntimeLog.fault("个人动态", "详情结果", "childReturnResult=false; reason=${returned.reason}", service)
                    done(ProfileVisitTransaction.VisitResult(
                        if (returned.status == DynamicDetailTransaction.Result.Status.CANCELLED)
                            ProfileVisitTransaction.Status.CANCELLED else ProfileVisitTransaction.Status.UNKNOWN,
                        false, returned.reason))
                }
                return true
            }
            val region = scrollRegion ?: return false
            val status = gestureTool.swipeUp(service, page, region, "personal-dynamic-list-scroll") { fresh ->
                feed(fresh, preferSwipe = true)?.takeUnless { it.end }?.scroll
            }
            if (status == GestureStatus.COMPLETED) {
                return true
            }
            failureReason = "PERSONAL_DYNAMIC_SCROLL_" + status.name
            roots.remove(page)
            page.recycle()
        }
        return false
    }

    private fun finish(): ProfileVisitTransaction.VisitResult? {
        if (interrupted()) throw InterruptedException()
        val (current, destination) = awaitControl { root ->
            if (root.windowId == windowId) profileAboutTab(root)?.takeIf { it.selected || it.bounds != null }
            else null
        }
        if (destination.selected) {
            return ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.COMPLETED, true)
        }
        val status = gestureTool.tap(service, current, checkNotNull(destination.bounds)) { fresh ->
            if (fresh.windowId == windowId) profileAboutTab(fresh)?.takeUnless { it.selected }?.bounds
            else null
        }
        if (status != GestureStatus.COMPLETED) {
            report("PERSONAL_DYNAMIC_RETURN_" + status.name, "FAULT")
            return null
        }
        RuntimeLog.normal("个人动态", "事务结果", "PERSONAL_DYNAMIC_RETURN_ACTION_COMPLETED")
        return ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.COMPLETED, true)
    }
}
