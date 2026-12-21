package com.freedom.transactions.dynamic

import com.freedom.transactions.page.overlappingControls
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
import com.freedom.transactions.page.selectedMainTab
import com.freedom.transactions.page.bounds
import com.freedom.transactions.page.protectedText
import com.freedom.gesture.api.*
import com.freedom.transactions.profile.ProfileVisitTransaction
import com.freedom.transactions.profile.ProfileSurface
import com.freedom.transactions.profile.personalDynamicTab
import com.freedom.transactions.profile.profileAboutTab
import com.freedom.transactions.page.PageTree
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
        fun readConfirmed(surface: ProfileSurface, preferSwipe: Boolean, swipeRequired: Boolean): PersonalFeed? {
            val tree = surface.tree
            val pager = tree.find("pagertabcontent")?.singleOrNull {
                it.kind == "ViewPager" && it.node.isVisibleToUser && it.node.bounds.valid()
            } ?: return null
            return try {
                val listEntry = tree.walk(pager) { !it.node.kind("RecyclerView") }.singleOrNull {
                    it.node != pager.node && it.node.kind("RecyclerView") && it.node.isVisibleToUser &&
                        it.node.isEnabled && pager.node.bounds.intersection(it.node.bounds) != null
                } ?: return null
                val list = listEntry.node
                val viewport = list.bounds.intersection(pager.node.bounds)?.intersection(tree.window) ?: return null
                val outside = overlappingControls(tree.root, list, viewport) ?: return null
                val visible = outside.fold(listOf(viewport)) { regions, cut -> regions.flatMap { it.subtract(cut) } }
                for (entry in tree.walk(listEntry)) {
                    val node = entry.node
                    if (!node.isVisibleToUser || visible.none { it.intersection(node.bounds) != null } ||
                        !node.kind("TextView") || node.protectedText() || entry.parents.any { it.protectedText() }) continue
                    val label = node.text?.toString()?.trim()?.takeIf { it.isNotBlank() }
                        ?: node.contentDescription?.toString()?.trim().orEmpty()
                    if (node.id("loading_more_text") && label == "已加载全部" || label == "双向关注后可查看更多动态")
                        return PersonalFeed(emptyList(), null, true)
                }
                val scroll = visible.maxByOrNull { it.width().toLong() * it.height() }
                if (swipeRequired || preferSwipe && scroll != null) return PersonalFeed(emptyList(), scroll, false)
                val regions = tree.walk(listEntry) { it === listEntry }.drop(1).map { it.node }
                    .filter { it.isVisibleToUser && it.isEnabled }.flatMap { row ->
                        dynamicContentRegions(row).mapNotNull { it.intersection(row.bounds) }
                            .flatMap { region -> visible.mapNotNull { it.intersection(region) } }
                    }.filter { it.width() > 2 && it.height() > 2 }.distinct().toList()
                PersonalFeed(regions, scroll, false)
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
    private var swipeAfterDetail = false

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

    private fun parentSurface(page: AccessibilityNodeInfo): ProfileSurface? {
        val surface = PageTree.read(page)?.let(::ProfileSurface) ?: return null
        if (profileTabSelection(surface) == false) return surface
        surface.close()
        return null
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
            val (page, tab) = readControl({ reason -> done(ProfileVisitTransaction.VisitResult(if (reason == "CONTROL_UNAVAILABLE") ProfileVisitTransaction.Status.FAILED else ProfileVisitTransaction.Status.CANCELLED, false, reason)) }) { root ->
                parentSurface(root)?.use(::personalDynamicTab)?.takeIf { it.bounds != null && !it.selected }
            }
            RuntimeLog.normal("个人动态", "入口目标", "个人动态入口已识别")
            val status = gestureTool.tap(service, page, checkNotNull(tab.bounds))
            if (status != GestureStatus.COMPLETED) {
                val reason = "PERSONAL_DYNAMIC_ENTRY_" + status.name
                done(ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.FAILED, false, reason))
            }
            roots.remove(page)
            page.recycle()
            readingDurationMs = personalListReadingTime(count)
            RuntimeLog.normal("个人动态", "阅读开始", "count=$count")
        }
        val preferSwipe = swipeAfterDetail || random.nextInt(100) < 70
        val (page, facts) = readControl({ reason -> done(ProfileVisitTransaction.VisitResult(if (reason == "CONTROL_UNAVAILABLE") ProfileVisitTransaction.Status.FAILED else ProfileVisitTransaction.Status.CANCELLED, false, reason)) }) { root ->
            PageTree.read(root)?.let(::ProfileSurface)?.use { surface ->
                when (profileTabSelection(surface)) {
                    true -> Triple(true, false, PersonalFeed.readConfirmed(surface, preferSwipe, swipeAfterDetail))
                    false -> if (!entering) Triple(false, true, null) else null
                    null -> null
                }
            }
        }
        val (selectedTab, returnedToProfile, list) = facts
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
            // scroll/card geometry. A due return takes priority over further reading actions.
            time.resume(clock())
            val total = checkNotNull(readingDurationMs)
            val elapsed = time.elapsed(clock())
            if (elapsed >= total || list?.end == true) {
                time.pause(clock())
                roots.remove(page)
                page.recycle()
                done(finish())
            }
            if (list == null || (list.scroll == null && list.regions.isEmpty())) {
                val reason = "PERSONAL_DYNAMIC_ACTION_TARGET_UNAVAILABLE"
                report(reason, "FAULT")
                done(ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.FAILED, false, reason))
            }
            val scrollRegion = list.scroll
            if (list.regions.isNotEmpty() && (!preferSwipe || scrollRegion == null)) {
                RuntimeLog.normal("个人动态", "详情目标", "可用内容区域已识别")
                time.pause(clock())
                val status = gestureTool.tap(service, page, list.regions.random(random))
                if (status != GestureStatus.COMPLETED) {
                    done(ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.FAILED, false, "DYNAMIC_ENTRY_" + status.name))
                }
                roots.remove(page)
                page.recycle()
                val returned = createDetail().execute(alreadyEntered = true)
                if (!returned.returnedToParent || returned.status != DynamicDetailTransaction.Result.Status.COMPLETED) {
                    done(ProfileVisitTransaction.VisitResult(
                        if (returned.status == DynamicDetailTransaction.Result.Status.CANCELLED)
                            ProfileVisitTransaction.Status.CANCELLED else if (returned.status == DynamicDetailTransaction.Result.Status.COMPLETED)
                            ProfileVisitTransaction.Status.FAILED else if (returned.status == DynamicDetailTransaction.Result.Status.FAILED)
                            ProfileVisitTransaction.Status.FAILED else ProfileVisitTransaction.Status.UNKNOWN,
                        false, returned.reason))
                }
                swipeAfterDetail = true
                return true
            }
            val region = scrollRegion ?: return false
            val status = gestureTool.swipeUp(service, page, region, "personal-dynamic-list-scroll")
            if (status == GestureStatus.COMPLETED) {
                swipeAfterDetail = false
                return true
            }
            val reason = "PERSONAL_DYNAMIC_SCROLL_" + status.name
            done(ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.FAILED, false, reason))
        }
        return false
    }

    private fun finish(): ProfileVisitTransaction.VisitResult {
        if (interrupted()) throw InterruptedException()
        val current = service.rootInActiveWindow.owned()
        val target = current?.takeIf { it.packageName?.toString() == MOMO }
            ?.let(::profileAboutTab)
        if (current == null || target == null) {
            report("PERSONAL_DYNAMIC_RETURN_CONTROL_UNAVAILABLE", "FAULT")
            return ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.FAILED, false, "PERSONAL_DYNAMIC_RETURN_CONTROL_UNAVAILABLE")
        }
        val status = gestureTool.tap(service, current, target)
        if (status != GestureStatus.COMPLETED) {
            val reason = "PERSONAL_DYNAMIC_RETURN_" + status.name
            return ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.FAILED, false, reason)
        }
        RuntimeLog.normal("个人动态", "事务结果", "PERSONAL_DYNAMIC_RETURN_ACTION_COMPLETED")
        return ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.COMPLETED, true)
    }
}
