package com.freedom.transactions.dynamic

import com.freedom.transactions.dynamic.DynamicDetailTransaction.Result
import com.freedom.transactions.dynamic.DynamicDetailTransaction.Result.Status

import com.freedom.transactions.page.PageTree
import com.freedom.transactions.page.Entry
import com.freedom.transactions.page.usable
import com.freedom.transactions.page.walkNodes
import com.freedom.transactions.page.overlappingControls
import com.freedom.transactions.page.interactionControl
import java.util.Collections
import java.util.IdentityHashMap
import com.freedom.transactions.page.NodeUnavailable
import com.freedom.runtimelog.RuntimeLog


import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import com.freedom.transactions.page.protectedText
import com.freedom.transactions.page.MOMO
import com.freedom.transactions.page.intersection
import com.freedom.transactions.page.subtract
import com.freedom.transactions.page.kind
import com.freedom.transactions.page.bounds
import com.freedom.transactions.page.visibleRegion
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.gesture.api.*
import com.freedom.reading.Richness
import com.freedom.reading.ReadingContent
import com.freedom.reading.ReadingPolicy
import kotlin.random.Random

/** Select and calculate one actual card's entry regions, without a cross-visit card credential. */
@Suppress("DEPRECATION")
private fun dynamicEntryRegions(page: AccessibilityNodeInfo, random: Random): List<Rect>? {
    val tree = PageTree.read(page) ?: return emptyList()
    var selected: List<Rect>? = null
    var count = 0
    return try {
        val pager = (tree.find("pagertabcontent") ?: return emptyList()).singleOrNull {
            it.kind == "ViewPager" && it.node.visibleRegion()
        } ?: return null
        val list = tree.walk(pager) { it.node.isVisibleToUser && !it.node.kind("RecyclerView") }.singleOrNull {
            it.kind == "RecyclerView" && it.node.visibleRegion() && it.node.bounds.intersection(pager.node.bounds) != null
        } ?: return null
        for (entry in tree.walk(list) { it === list }.drop(1)) {
            val node = entry.node
            if (!node.kind("FrameLayout") || !node.usable() || node.protectedText()) continue
            val viewport = entry.parents.fold(node.bounds.intersection(tree.window)) { region, parent ->
                region?.intersection(parent.bounds)
            } ?: continue
            val regions = dynamicContentRegions(node).mapNotNull { it.intersection(viewport) }
            if (regions.isEmpty()) continue
            val outside = overlappingControls(page, node, viewport) ?: return emptyList()
            val safe = regions.flatMap { region ->
                outside.fold(listOf(region)) { areas, cut -> areas.flatMap { it.subtract(cut) } }
            }.filter { it.width() > 2 && it.height() > 2 }.distinct()
            if (safe.isNotEmpty() && random.nextInt(++count) == 0) selected = safe
        }
        selected
    } catch (_: NodeUnavailable) { emptyList() }
    finally { tree.close() }
}

/** Actual content controls of one dynamic card; shared by home and personal dynamic entry. */
@Suppress("DEPRECATION")
internal fun dynamicContentRegions(row: AccessibilityNodeInfo): List<Rect> {
    if (!row.kind("FrameLayout")) return emptyList()
    val owned = Collections.newSetFromMap(IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    fun child(parent: AccessibilityNodeInfo, index: Int): AccessibilityNodeInfo =
        (parent.getChild(index) ?: throw NodeUnavailable()).also {
            owned.add(it)
            if (it.packageName?.toString() != row.packageName?.toString() || it.windowId != row.windowId) throw NodeUnavailable()
        }
    fun AccessibilityNodeInfo.children() = (0 until childCount).map { child(this, it) }
    fun AccessibilityNodeInfo.nodes() = walkNodes(this, { it }, { true }, { it.childCount }, child = ::child)
    fun interactions(n: AccessibilityNodeInfo): Boolean = n.kind("ViewGroup") && n.children().any { wrapper ->
        if (!wrapper.kind("FrameLayout")) false else {
            var labeled = 0
            var imageOnly = false
            for (action in wrapper.children()) {
                var image = false
                var text = false
                for (node in action.nodes()) {
                    image = image || node.kind("ImageView")
                    text = text || node.kind("TextView")
                    if (image && text) break
                }
                if (image && text) labeled++
                if (image && !text) imageOnly = true
            }
            labeled >= 2 && imageOnly
        }
    }
    return try {
        val body = row.nodes().firstNotNullOfOrNull { n ->
            if (!n.kind("ViewGroup")) null else n.children().let { children ->
                children.getOrNull(1)?.takeIf { children.size >= 3 && children.drop(2).any(::interactions) }
            }
        } ?: return emptyList()
        if (!body.kind("ViewGroup") || !body.usable()) return emptyList()
        val content = walkNodes(Entry(body, emptyList()), { it.node }, { true }, { it.node.childCount }) { parent, index ->
            Entry(child(parent.node, index), parent.parents + parent.node)
        }.drop(1).toList()
        val targets = content.filter { entry ->
            val node = entry.node
            node.usable() && node.isClickable && !node.isEditable && !node.isPassword &&
                ((entry.parents.lastOrNull() == body && (entry.kind == "View" || entry.kind == "TextView")) ||
                    ((entry.kind == "FrameLayout" || entry.kind == "ViewGroup") &&
                        content.any { it.childOf(entry) && (it.kind == "ImageView" || it.kind == "TextureView" || it.kind == "SurfaceView") }))
        }
        targets.flatMap { target ->
            val region = target.node.bounds.intersection(body.bounds) ?: return@flatMap emptyList()
            val blocked = content.asSequence().filter { entry ->
                entry.below(target) && entry.node.visibleRegion() && entry.node.interactionControl() &&
                    targets.none { it.node == entry.node }
            }
            blocked.fold(listOf(region)) { areas, entry -> areas.flatMap { it.subtract(entry.node.bounds) } }
        }
    } catch (_: NodeUnavailable) { emptyList() }
    finally { owned.forEach { if (it !== row) it.recycle() } }
}

/** Confirms the detail surface after an entry tap attempt, or attempts a dynamic-home entry first. */
interface DynamicDetailTransaction {
    data class Result(val status: Status, val returnedToParent: Boolean, val reason: String? = null) {
        enum class Status { COMPLETED, FAILED, UNKNOWN, CANCELLED }
    }
    fun execute(entryTapAttempted: Boolean = false, parentMatches: (AccessibilityNodeInfo) -> Boolean): Result
}

fun createDynamicDetailTransaction(
    service: AccessibilityService,
    gestureTool: GestureApi,
    ocr: com.freedom.ocr.OcrRecognition?,
    currentChange: () -> Long,
    awaitChange: (Long, Long?) -> Boolean
): DynamicDetailTransaction = DynamicReadingTransaction(service, gestureTool, DynamicText(ocr), currentChange, awaitChange)

/** One detail visit. Physical action ownership stays in the gesture tool. */
internal class DynamicReadingTransaction(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val text: DynamicText,
    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val random: Random = Random.Default,
    private val navigationPause: (Long) -> Unit = { Thread.sleep(it) }
) : DynamicDetailTransaction {

    private fun failed(reason: String, parentConfirmed: Boolean): Result {
        RuntimeLog.fault("动态详情", "事务结果", reason)
        return Result(Status.FAILED, parentConfirmed, reason)
    }

    private fun departed(page: AccessibilityNodeInfo): Boolean {
        if (com.freedom.transactions.page.selectedMainTab(page) != null) return true
        val tree = PageTree.read(page) ?: return false
        return com.freedom.transactions.profile.ProfileSurface(tree).use { surface ->
            com.freedom.transactions.profile.profileTabSelection(surface) != null
        }
    }

    private fun returnToParent(
        page: AccessibilityNodeInfo,
        close: Rect,
        parentMatches: (AccessibilityNodeInfo) -> Boolean,
        readingFailure: String? = null
    ): Result {
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        var after = currentChange()
        val status = gestureTool.tap(service, page, close)
        if (status == GestureStatus.COMPLETED)
            RuntimeLog.normal("动态详情", "返回动作", "DETAIL_RETURN_ACTION_COMPLETED")
        else
            RuntimeLog.fault("动态详情", "返回动作", "DYNAMIC_RETURN_" + status.name)
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        val confirmationDeadline = clock() + 800L
        var confirmed = false
        while (!Thread.currentThread().isInterrupted) {
            val current = service.rootInActiveWindow
            try {
                if (current != null) {
                    if (current.packageName?.toString() != MOMO) break
                    if (parentMatches(current)) {
                        confirmed = true
                        break
                    }
                    if (departed(current)) break
                }
            } finally { current?.recycle() }
            if (status != GestureStatus.COMPLETED) break
            val remaining = confirmationDeadline - clock()
            if (remaining <= 0L || !awaitChange(after, remaining)) break
            after = currentChange()
        }
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        val reason = readingFailure ?: if (!confirmed) "DETAIL_PARENT_UNCONFIRMED" else null
        if (!confirmed) RuntimeLog.fault("动态详情", "返回结果", "DETAIL_PARENT_UNCONFIRMED")
        return Result(if (reason == null) Status.COMPLETED else Status.FAILED, confirmed, reason)
    }

    private fun finishReadingFailure(
        reason: String,
        page: AccessibilityNodeInfo?,
        entered: ReadingKind,
        parentMatches: (AccessibilityNodeInfo) -> Boolean,
        mayReturn: Boolean
    ): Result {
        RuntimeLog.fault("动态详情", "事务结果", reason)
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        if (page == null || page.packageName?.toString() != MOMO)
            return Result(Status.FAILED, false, reason)
        if (parentMatches(page)) return Result(Status.FAILED, true, reason)
        if (!mayReturn || departed(page)) return Result(Status.FAILED, false, reason)
        val close = DynamicReadingPage.read(page, entered, facts = false, returnOnly = true)?.close
            ?: return Result(Status.FAILED, false, reason)
        return returnToParent(page, close, parentMatches, readingFailure = reason)
    }

    override fun execute(entryTapAttempted: Boolean, parentMatches: (AccessibilityNodeInfo) -> Boolean): Result {
        var entered: ReadingKind? = null
        var started = 0L
        var deadline = 0L
        var since = 0L
        var interval = 0L
        var planned = 0
        var completed = 0
        var facts: ReadingContent? = null
        try {
            if (!entryTapAttempted) {
                val entry = service.rootInActiveWindow ?: return failed("ROOT_UNAVAILABLE", parentConfirmed = false)
                try {
                    if (entry.packageName?.toString() != MOMO) return detailScopeLeft(false)
                    val targets = dynamicEntryRegions(entry, random)
                    if (targets == null) {
                        RuntimeLog.normal("动态详情", "事务结果", "ENTRY_TARGET_UNAVAILABLE")
                        return Result(Status.COMPLETED, parentMatches(entry), "ENTRY_TARGET_UNAVAILABLE")
                    }
                    if (targets.isEmpty()) return failed("ENTRY_REGION_UNAVAILABLE", parentConfirmed = parentMatches(entry))
                    RuntimeLog.normal("动态详情", "入口目标", "内容区域已识别")
                    val status = gestureTool.tap(service, entry, targets.random(random))
                    if (status != GestureStatus.COMPLETED)
                        RuntimeLog.normal("动态详情", "入口动作结果", status.name)
                } finally { entry.recycle() }
            }
            while (!Thread.currentThread().isInterrupted) {
                val boundary = currentChange()
                val page = service.rootInActiveWindow ?: return failed("ROOT_UNAVAILABLE", parentConfirmed = false)
                var released = false
                fun release() { if (!released) { page.recycle(); released = true } }
                try {
                    if (page.packageName?.toString() != MOMO) return detailScopeLeft(false)
                    val returnOnly = facts != null && (completed >= planned || clock() >= deadline)
                    if (returnOnly && entered == ReadingKind.ORDINARY) {
                        if (parentMatches(page)) return detailScopeLeft(true)
                        if (departed(page)) return detailScopeLeft(false)
                    }
                    val surface = DynamicReadingPage.read(page, entered, facts = facts == null, returnOnly = returnOnly)
                    if (surface == null) {
                        if (!returnOnly || entered != ReadingKind.ORDINARY) {
                            val kind = entered
                            if (kind == null) return failed("DETAIL_ENTRY_UNCONFIRMED", parentConfirmed = parentMatches(page))
                            if (returnOnly) return failed("DETAIL_RETURN_SURFACE_UNCONFIRMED", parentConfirmed = parentMatches(page))
                            return finishReadingFailure("DETAIL_READING_SURFACE_LOST", page, kind, parentMatches, mayReturn = true)
                        }
                        release()
                        if (!awaitChange(boundary, null)) return Result(Status.CANCELLED, false, "DETAIL_WAIT_ENDED")
                        continue
                    }
                    if (entered == null) {
                        entered = surface.kind
                        if (entered == ReadingKind.IMAGE) {
                            release()
                            return executeImageDetail(service, gestureTool, text, clock, random, navigationPause)
                        }
                    }
                    if (surface.kind != ReadingKind.VIDEO && surface.kind != ReadingKind.LOCATION && facts == null) {
                        val native = DynamicText.nativeCounts(surface.body, surface.comments)
                        val content = ReadingContent(native.first, native.second, surface.images, surface.commentCount, surface.likes)
                        val richness = ReadingPolicy.assess(content)
                        if (Thread.currentThread().isInterrupted) return Result(Status.CANCELLED, false, "INTERRUPTED")
                        facts = content
                        started = clock()
                        val plan = ReadingPolicy.verticalPlan(richness, random)
                        deadline = started + plan.totalMs
                        planned = plan.swipeCount
                        since = started
                        interval = (deadline - started) / (planned + 1)
                        RuntimeLog.normal("动态详情", "阅读事实", "kind=${surface.kind}; body=${native.first}; comments=${native.second}; images=${surface.images}; commentCount=${surface.commentCount}; likes=${surface.likes}")
                        RuntimeLog.normal("动态详情", "阅读计划", "kind=$entered; budgetMs=${deadline - started}; planned=$planned")
                        val maximum = DynamicText.maximumCounts(surface.body, surface.comments, native)
                        val upper = ReadingPolicy.assess(content.copy(bodyCharacters = maximum.first, commentCharacters = maximum.second))
                        if (surface.viewport != null && richness.tier == Richness.RICH && upper.tier == Richness.VERY_RICH) {
                            val counts = text.captureCounts(service, page, surface.body, surface.comments, native, deadline, clock)
                            val richer = ReadingPolicy.assess(content.copy(bodyCharacters = counts.first, commentCharacters = counts.second))
                            val elapsed = clock() - started
                            if (richer.tier > richness.tier && elapsed < deadline - started) {
                                val extension = ReadingPolicy.extendVerticalPlan(richer, deadline - started, elapsed, completed, planned - completed, random)
                                deadline = started + extension.totalMs
                                planned = completed + if (surface.bottom) 0 else extension.swipeCount
                                interval = (deadline - since).coerceAtLeast(0L) / (planned - completed + 1)
                                RuntimeLog.normal("动态详情", "阅读计划补充", "budgetMs=${deadline - started}; completed=$completed; planned=$planned; elapsedMs=$elapsed")
                            }
                            continue
                        }
                    }
                    if (Thread.currentThread().isInterrupted) return Result(Status.CANCELLED, false, "INTERRUPTED")
                    val actualNow = clock()
                    val remaining = minOf(interval - (actualNow - since), deadline - actualNow)
                    val readingEnded = actualNow >= deadline || (completed < planned && surface.viewport == null)
                    if (surface.kind != ReadingKind.VIDEO && surface.kind != ReadingKind.LOCATION && !readingEnded && remaining > 0L) {
                        RuntimeLog.normal("动态详情", "阅读停留", "kind=$entered; completed=$completed; planned=$planned; elapsedMs=${actualNow - started}; remainingMs=$remaining")
                        release()
                        navigationPause(remaining)
                        continue
                    }
                    if (surface.kind == ReadingKind.VIDEO || surface.kind == ReadingKind.LOCATION || surface.bottom || completed >= planned || readingEnded) {
                        val reason = when {
                            surface.kind == ReadingKind.LOCATION -> "LOCATION_SKIP"
                            surface.kind == ReadingKind.VIDEO -> "VIDEO"
                            actualNow >= deadline -> "BUDGET_ENDED"
                            surface.bottom -> "BOTTOM"
                            completed >= planned -> "PLAN_COMPLETED"
                            else -> "VIEWPORT_UNAVAILABLE"
                        }
                        if (surface.kind != ReadingKind.VIDEO && surface.kind != ReadingKind.LOCATION)
                            RuntimeLog.normal("动态详情", "阅读阶段结束", "kind=$entered; completed=$completed; planned=$planned; reason=$reason; elapsedMs=${actualNow - started}; budgetMs=${deadline - started}")
                        if (!returnOnly && entered == ReadingKind.ORDINARY) {
                            if (parentMatches(page)) return detailScopeLeft(true)
                            if (departed(page)) return detailScopeLeft(false)
                        }
                        val close = surface.close
                        if (close != null) return returnToParent(page, close, parentMatches)
                        release()
                        var after = boundary
                        while (awaitChange(after, null)) {
                            after = currentChange()
                            val current = service.rootInActiveWindow ?: continue
                            try {
                                if (current.packageName?.toString() != MOMO) return detailScopeLeft(false)
                                if (parentMatches(current)) return detailScopeLeft(true)
                                if (departed(current)) return detailScopeLeft(false)
                                val returning = DynamicReadingPage.read(current, entered, facts = false, returnOnly = true)
                                if (returning == null) {
                                    if (entered != ReadingKind.ORDINARY) return failed("DETAIL_RETURN_SURFACE_UNCONFIRMED", parentConfirmed = parentMatches(current))
                                    continue
                                }
                                val target = returning.close ?: continue
                                return returnToParent(current, target, parentMatches)
                            } finally { current.recycle() }
                        }
                        return Result(Status.CANCELLED, false, "DETAIL_WAIT_ENDED")
                    }
                    val viewport = checkNotNull(surface.viewport)
                    since = clock()
                    interval = (deadline - since).coerceAtLeast(0L) / (planned - completed)
                    val status = gestureTool.swipeUp(service, page, viewport, "dynamic-vertical")
                    if (status != GestureStatus.COMPLETED) {
                        release()
                        val current = service.rootInActiveWindow
                        return try {
                            finishReadingFailure("DYNAMIC_VERTICAL_" + status.name, current, checkNotNull(entered),
                                parentMatches, mayReturn = status != GestureStatus.UNKNOWN)
                        } finally { current?.recycle() }
                    }
                    completed++
                    RuntimeLog.normal("动态详情", "动作推进", "direction=UP; completed=$completed; planned=$planned; actionElapsedMs=${clock() - since}; elapsedMs=${clock() - started}")
                } finally { release() }
            }
            return Result(Status.CANCELLED, false, "INTERRUPTED")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            RuntimeLog.normal("动态详情", "事务结果", "INTERRUPTED")
            return Result(Status.CANCELLED, false, "INTERRUPTED")
        }
    }
}

private fun detailScopeLeft(returned: Boolean): Result {
    RuntimeLog.normal("动态详情", "事务结果", "DYNAMIC_SCOPE_LEFT")
    return Result(Status.COMPLETED, returned, "DYNAMIC_SCOPE_LEFT")
}
