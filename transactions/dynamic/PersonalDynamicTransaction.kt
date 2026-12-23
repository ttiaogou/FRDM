package com.freedom.transactions.dynamic

import com.freedom.transactions.page.NodeUnavailable
import com.freedom.transactions.page.Entry
import com.freedom.runtimelog.RuntimeLog


import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import com.freedom.transactions.page.safeViewport
import com.freedom.transactions.page.valid
import com.freedom.transactions.page.kind
import com.freedom.transactions.page.id
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.transactions.page.MOMO
import com.freedom.transactions.page.selectedMainTab
import com.freedom.transactions.page.bounds
import com.freedom.gesture.api.*
import com.freedom.transactions.profile.ProfileVisitTransaction
import com.freedom.transactions.profile.ProfileSurface
import com.freedom.transactions.profile.personalDynamicTab
import com.freedom.transactions.page.PageTree
import com.freedom.transactions.profile.profileTabSelection
import kotlin.math.ln
import kotlin.math.roundToLong
import kotlin.random.Random


/** Native content coordinates of the personal feed, without reconstructed regions. */
internal class PersonalFeed(val regions: List<Rect>) {
    companion object {
        fun read(surface: ProfileSurface): PersonalFeed? {
            val tree = surface.tree
            val pagers = tree.find("pagertabcontent") ?: return null
            return try {
                val regions = pagers.asSequence()
                    .filter { it.kind == "ViewPager" && it.node.isVisibleToUser }
                    .flatMap { pager ->
                        tree.walk(pager) { it.kind != "RecyclerView" }
                            .filter { it.kind == "RecyclerView" && it.node.isVisibleToUser && it.node.isEnabled }
                    }
                    .flatMap { list ->
                        tree.walk(list) { it === list }.drop(1)
                            .filter { it.kind == "FrameLayout" && it.node.isVisibleToUser && it.node.isEnabled }
                    }
                    .flatMap { row -> contentRegions(tree, row).asSequence() }
                    .distinct().toList()
                PersonalFeed(regions)
            } catch (_: NodeUnavailable) { null }
        }

        private fun contentRegions(tree: PageTree, row: Entry): List<Rect> {
            // The native card's content section follows its header, independently of its action bar.
            val card = tree.walk(row) { it.kind == "FrameLayout" }
                .firstOrNull { it.kind == "ViewGroup" } ?: return emptyList()
            val sections = tree.walk(card) { it === card }.drop(1).take(2).toList()
            if (sections.firstOrNull()?.kind != "ViewGroup") return emptyList()
            val body = sections.getOrNull(1)?.takeIf { it.kind == "ViewGroup" } ?: return emptyList()
            val content = tree.walk(body).drop(1).toList()
            return content.filter { entry ->
                val node = entry.node
                node.isVisibleToUser && node.isEnabled && node.isClickable &&
                    !node.isEditable && !node.isPassword && node.bounds.valid() &&
                    ((entry.childOf(body) && (entry.kind == "View" || entry.kind == "TextView")) ||
                        ((entry.kind == "FrameLayout" || entry.kind == "ViewGroup") &&
                            content.any { it.childOf(entry) &&
                                (it.kind == "ImageView" || it.kind == "TextureView" || it.kind == "SurfaceView") }))
            }.map { it.node.bounds }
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
    return (10_000.0 + 8_000.0 * ln(count / 10.0)).roundToLong()
}

/** A profile-owned visit; never a registered main business. */
internal class PersonalDynamicTransaction(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val count: Int,
    private val createDetail: () -> DynamicDetailTransaction,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val random: Random = Random.Default
) {
    private val time = ListActiveTime()
    private var readingDurationMs: Long? = null

    private fun interrupted() = Thread.currentThread().isInterrupted

    private val roots = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    private fun AccessibilityNodeInfo?.owned(): AccessibilityNodeInfo? = also { if (it != null) roots.add(it) }

    private inline fun <T : Any> readControl(onEnded: (String) -> Nothing, read: (AccessibilityNodeInfo) -> T?): Pair<AccessibilityNodeInfo, T> {
        if (interrupted()) throw InterruptedException()
        run {
            val page = service.rootInActiveWindow.owned()
            if (page != null) {
                val otherApplication = page.packageName?.toString()?.let { it != MOMO } == true
                val usable = page.packageName?.toString() == MOMO
                if (usable) {
                    val value = read(page)
                    if (value != null) return page to value
                }
                val departed = otherApplication || (usable && selectedMainTab(page) != null)
                roots.remove(page)
                page.recycle()
                if (departed) {
                    report("PAGE_DEPARTED", "NORMAL")
                    onEnded("PAGE_DEPARTED")
                }
            }
        }
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        report("CONTROL_UNAVAILABLE", "FAULT")
        onEnded("CONTROL_UNAVAILABLE")
    }

    private fun report(reason: String, nature: String) {
        if (nature == "FAULT") RuntimeLog.fault("个人动态", "事务结果", reason)
        else RuntimeLog.normal("个人动态", "事务结果", reason)
    }

    fun execute(): ProfileVisitTransaction.VisitResult {
        try {
            if (interrupted()) return cancel()
            while (true) {
                val advanced = advance { return it }
                if (interrupted()) return cancel()
                if (!advanced) {
                    val reason = "PERSONAL_DYNAMIC_EXECUTION_UNCONFIRMED"
                    report(reason, "FAULT")
                    return ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.UNKNOWN, reason)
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
        return ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.CANCELLED, "INTERRUPTED")
    }

    @Suppress("DEPRECATION")
    private fun bottomActions(page: AccessibilityNodeInfo): List<Rect> {
        val nodes = page.findAccessibilityNodeInfosByViewId("$MOMO:id/profile_layout_start_chat")
        return try {
            nodes.filter { it.isVisibleToUser }.map { it.bounds }.filter { it.valid() }
        } finally { nodes.forEach { if (it !== page) it.recycle() } }
    }

    @Suppress("DEPRECATION")
    private fun listEnded(page: AccessibilityNodeInfo): Boolean {
        val nodes = page.findAccessibilityNodeInfosByText("已加载全部") +
            page.findAccessibilityNodeInfosByText("双向关注后可查看更多动态")
        return try {
            nodes.any {
                it.isVisibleToUser && ((it.id("loading_more_text") && it.text?.toString()?.trim() == "已加载全部") ||
                    it.text?.toString()?.trim() == "双向关注后可查看更多动态")
            }
        } finally { nodes.forEach { if (it !== page) it.recycle() } }
    }

    private inline fun advance(done: (ProfileVisitTransaction.VisitResult) -> Nothing): Boolean {
        if (interrupted()) return false
        val entering = readingDurationMs == null
        var (page, surface) = readControl({ reason -> done(ProfileVisitTransaction.VisitResult(if (reason == "PAGE_DEPARTED") ProfileVisitTransaction.Status.CANCELLED else ProfileVisitTransaction.Status.FAILED, reason)) }) { root ->
            PageTree.read(root)?.let(::ProfileSurface)
        }
        if (entering) {
            val tab = try {
                personalDynamicTab(surface)
            } catch (failure: Throwable) {
                surface.close()
                throw failure
            }
            if (tab == null || (!tab.selected && tab.bounds == null)) {
                surface.close()
                report("CONTROL_UNAVAILABLE", "FAULT")
                done(ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.FAILED, "CONTROL_UNAVAILABLE"))
            }
            if (!tab.selected) {
                surface.close()
                RuntimeLog.normal("个人动态", "入口目标", "个人动态入口已识别")
                val status = gestureTool.tap(service, page, checkNotNull(tab.bounds))
                if (status != GestureStatus.COMPLETED)
                    RuntimeLog.normal("个人动态", "入口动作结果", status.name)
                if (interrupted()) throw InterruptedException()
                roots.remove(page)
                page.recycle()
                val current = readControl({ reason -> done(ProfileVisitTransaction.VisitResult(if (reason == "PAGE_DEPARTED") ProfileVisitTransaction.Status.CANCELLED else ProfileVisitTransaction.Status.FAILED, reason)) }) { root ->
                    PageTree.read(root)?.let(::ProfileSurface)
                }
                page = current.first
                surface = current.second
            }
        }
        val preferSwipe = random.nextInt(100) < 70
        val window = surface.tree.window
        val list = surface.use {
            if (interrupted()) throw InterruptedException()
            val selected = profileTabSelection(it)
            if (selected != true) {
                val departed = (!entering && selected == false) || selectedMainTab(page) != null
                val reason = if (departed) "PAGE_DEPARTED" else if (entering)
                    "PERSONAL_DYNAMIC_ENTRY_UNCONFIRMED" else "CONTROL_UNAVAILABLE"
                report(reason, if (departed) "NORMAL" else "FAULT")
                done(ProfileVisitTransaction.VisitResult(if (departed) ProfileVisitTransaction.Status.CANCELLED else ProfileVisitTransaction.Status.FAILED, reason))
            }
            if (entering) {
                readingDurationMs = personalListReadingTime(count)
                RuntimeLog.normal("个人动态", "阅读开始", "count=$count")
            }
            time.resume(clock())
            val total = checkNotNull(readingDurationMs)
            val elapsed = time.elapsed(clock())
            if (elapsed >= total || listEnded(page)) {
                time.pause(clock())
                if (interrupted()) throw InterruptedException()
                RuntimeLog.normal("个人动态", "事务结果", "PERSONAL_DYNAMIC_READING_COMPLETED")
                done(ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.COMPLETED))
            }
            if (preferSwipe) null else PersonalFeed.read(it)
        }
        run {
            if (list != null && list.regions.isNotEmpty()) {
                RuntimeLog.normal("个人动态", "详情目标", "可用内容区域已识别")
                time.pause(clock())
                val status = gestureTool.tap(service, page, list.regions.random(random))
                if (status != GestureStatus.COMPLETED)
                    RuntimeLog.normal("个人动态", "入口动作结果", status.name)
                if (interrupted()) throw InterruptedException()
                roots.remove(page)
                page.recycle()
                val returned = createDetail().execute { current ->
                    PageTree.read(current)?.let(::ProfileSurface)?.use { profileTabSelection(it) == true } == true
                }
                if (interrupted()) throw InterruptedException()
                if (!returned.returnedToParent) {
                    done(ProfileVisitTransaction.VisitResult(
                        if (returned.status == DynamicDetailTransaction.Result.Status.CANCELLED)
                            ProfileVisitTransaction.Status.CANCELLED else if (returned.status == DynamicDetailTransaction.Result.Status.COMPLETED)
                            ProfileVisitTransaction.Status.FAILED else if (returned.status == DynamicDetailTransaction.Result.Status.FAILED)
                            ProfileVisitTransaction.Status.FAILED else ProfileVisitTransaction.Status.UNKNOWN,
                        returned.reason))
                }
                return true
            }
            val region = safeViewport(window, bottomActions(page)) ?: return false
            val status = gestureTool.swipeUp(service, page, region, "personal-dynamic-list-scroll")
            if (status == GestureStatus.COMPLETED) {
                return true
            }
            if (interrupted()) throw InterruptedException()
            val reason = "PERSONAL_DYNAMIC_SCROLL_" + status.name
            report(reason, "FAULT")
            done(ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.FAILED, reason))
        }
        return false
    }

}
