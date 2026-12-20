package com.freedom.transactions.dynamic

import com.freedom.transactions.dynamic.DynamicDetailTransaction.Result
import com.freedom.transactions.dynamic.DynamicDetailTransaction.Result.Status

import com.freedom.transactions.page.bounds
import com.freedom.transactions.page.intersection
import com.freedom.transactions.page.visibleRegion
import com.freedom.transactions.page.PageTree
import com.freedom.transactions.page.Entry
import com.freedom.transactions.page.safeViewport
import com.freedom.transactions.page.protectedText
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.reading.ImagePosition
import com.freedom.reading.ImageDirection
import com.freedom.reading.ReadingPolicy
import com.freedom.reading.ReadingContent
import com.freedom.reading.Richness
import com.freedom.runtimelog.RuntimeLog
import com.freedom.transactions.page.activeBounds
import com.freedom.transactions.page.NodeUnavailable
import com.freedom.transactions.page.MOMO
import com.freedom.transactions.page.selectedMainTab
import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.GestureExecutionContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.HorizontalPagingDirection
import com.freedom.gesture.api.*
import java.util.UUID
import kotlin.random.Random

private val imageIndex = Regex("""^(\d+)\s*/\s*(\d+)$""")

private fun imagePosition(label: String): Pair<ImagePosition?, Int?> {
    val match = imageIndex.matchEntire(label)
    val current = match?.groupValues?.get(1)?.toIntOrNull()
    val total = match?.groupValues?.get(2)?.toIntOrNull()
    return (if (current != null && total != null && current in 1..total) ImagePosition(current, total) else null) to total
}

private fun PageTree.commentTotal() = find("include_feed_tv_comment")?.singleOrNull()?.label()?.let {
    if (it == "评论") 0 else it.toIntOrNull()?.takeIf { n -> n >= 0 }
}

internal fun isImageDetail(root: AccessibilityNodeInfo): Boolean = PageTree.read(root)?.use { tree ->
    (tree.find("include_feed_tv_index") ?: throw NodeUnavailable()).size == 1 ||
        (tree.find("include_feed_comment_container") ?: throw NodeUnavailable()).singleOrNull { it.kind == "LinearLayout" }
            ?.let(tree::usable) == true
} ?: false

private fun PageTree.imageBody(): List<ReadingTextSample> =
    (find("include_feed_text") ?: throw NodeUnavailable()).singleOrNull()?.let { entry ->
        entry.node.takeIf { it.visibleRegion() && !it.isEditable && !it.isPassword }?.bounds?.intersection(window)
            ?.let { ReadingTextSample(it, entry.text()?.takeIf(String::isNotBlank)) }
    }?.let { listOf(it) }.orEmpty()

private fun commentSamples(rows: Sequence<Entry>, region: Rect?, input: List<Rect>) = rows
    .filter { it.id == "tv_comment_content" && it.kind == "TextView" && it.node.visibleRegion() &&
        !it.node.isPassword && !it.node.isClickable && !it.node.isFocusable &&
        it.node.actionList.none { action -> action.id == AccessibilityNodeInfo.ACTION_SET_TEXT } }
    .mapNotNull { entry ->
        val bounds = region?.intersection(entry.node.bounds) ?: return@mapNotNull null
        if (input.any { it.intersection(bounds) != null } ||
            entry.parents.any { it.protectedText() || it.viewIdResourceName == "$MOMO:id/feed_comment_input_layout" }) return@mapNotNull null
        ReadingTextSample(bounds, entry.text()?.takeIf(String::isNotBlank))
    }.distinctBy { it.bounds }.toList()

private fun swipeImage(service: AccessibilityService, gestureTool: GestureApi,
                        page: AccessibilityNodeInfo, viewport: Rect, direction: ImageDirection): GestureStatus? {
    val coordinates = gestureTool.coordinates() ?: return null
    val paging = if (direction == ImageDirection.LEFT) HorizontalPagingDirection.LEFT else HorizontalPagingDirection.RIGHT
    val request = GestureIntentRequest(UUID.randomUUID().toString(),
        GestureIntent.HorizontalPagingSwipe(ScreenRect(viewport.left, viewport.top, viewport.right, viewport.bottom), paging),
        GestureExecutionContext(coordinates), "dynamic-horizontal")
    return gestureTool.submitDirect(service, page, request)
}


// The caller has already entered an image. Image and comment reading are
// consecutive calls; their budgets and action counts never escape this visit.
internal fun executeImageDetail(
    service: AccessibilityService,
    gestureTool: GestureApi,
    text: DynamicText,
    sourceMatches: (AccessibilityNodeInfo) -> Boolean,
    departureConfirmed: ((AccessibilityNodeInfo) -> Boolean)?,
    clock: () -> Long,
    random: Random,
    navigationPause: (Long) -> Unit,
    currentChange: () -> Long,
    awaitChange: (Long, Long?) -> Boolean
): Result {
    fun fault(reason: String): Result {
        RuntimeLog.fault("动态详情", "事务结果", reason, service)
        return Result(Status.UNKNOWN, false, reason)
    }

    fun scopeLeft(returned: Boolean): Result {
        RuntimeLog.normal("动态详情", "事务结果", "DYNAMIC_SCOPE_LEFT")
        return Result(Status.COMPLETED, returned, "DYNAMIC_SCOPE_LEFT")
    }

    fun waitForChange(boundary: Long, reason: String): Boolean {
        RuntimeLog.normal("动态详情", "节点等待", reason)
        val changed = awaitChange(boundary, null)
        if (!changed && Thread.currentThread().isInterrupted) throw InterruptedException()
        return changed
    }

    fun confirmReturn(): Result {
        while (!Thread.currentThread().isInterrupted) {
            val observed = currentChange()
            val root = service.rootInActiveWindow
            try {
                if (root != null) {
                    if (root.packageName?.toString()?.let { it != MOMO } == true) return scopeLeft(false)
                    if (activeBounds(root) != null) {
                        if (sourceMatches(root)) {
                            if (Thread.currentThread().isInterrupted) throw InterruptedException()
                            RuntimeLog.normal("动态详情", "事务结果", "DETAIL_RETURN_CONFIRMED")
                            return Result(Status.COMPLETED, true)
                        }
                        if (selectedMainTab(root) != null || departureConfirmed?.invoke(root) == true)
                            return scopeLeft(false)
                    }
                }
            } finally { root?.recycle() }
            if (!waitForChange(observed, "SOURCE_RETURN_UNCONFIRMED"))
                return Result(Status.CANCELLED, false, "WAIT_ENDED")
        }
        return Result(Status.CANCELLED, false, "INTERRUPTED")
    }

    var imagePlan: com.freedom.reading.ImageReadingPlan? = null
    var readComments = false
    var deadline = 0L
    var next = 0L
    var completed = 0
    while (!Thread.currentThread().isInterrupted) {
        val pause = minOf(next, deadline) - clock()
        if (imagePlan != null && pause > 0L) { navigationPause(pause); continue }
        val observed = currentChange()
        val page = service.rootInActiveWindow
        var released = false
        try {
            if (page != null && page.packageName?.toString()?.let { it != MOMO } == true) return scopeLeft(false)
            val tree = page?.let { PageTree.read(it) }
            if (page != null && tree != null) try {
                if (sourceMatches(page)) return scopeLeft(true)
                val index = (tree.find("include_feed_tv_index") ?: throw NodeUnavailable()).singleOrNull()
                val close = (tree.find("include_feed_img_close") ?: throw NodeUnavailable()).singleOrNull { it.kind == "ImageView" }
                    ?.takeIf(tree::usable)?.node?.bounds
                val comment = (tree.find("include_feed_comment_container") ?: throw NodeUnavailable()).singleOrNull { it.kind == "LinearLayout" }
                    ?.takeIf(tree::usable)?.node?.bounds
                if (index != null || close != null || comment != null) {
                    val (position, total) = imagePosition(index?.label().orEmpty())
                    val unknown = total == null || total <= 0
                    if (!unknown && imagePlan == null) {
                        val body = tree.imageBody()
                        val native = DynamicText.nativeCounts(body, emptyList())
                        val facts = ReadingContent(native.first, native.second, total, tree.commentTotal(),
                            tree.find("include_feed_tv_like")?.singleOrNull()?.label()?.toIntOrNull()?.takeIf { it >= 0 })
                        val richness = ReadingPolicy.assess(facts)
                        val started = clock()
                        val plan = ReadingPolicy.imagePlan(total, position, random) ?: return fault("DYNAMIC_EXECUTION_UNCONFIRMED")
                        deadline = started + plan.totalMs
                        next = started + plan.totalMs / plan.targetImages
                        readComments = richness.readComments
                        RuntimeLog.normal("动态详情", "阅读计划", "kind=IMAGE; budgetMs=${plan.totalMs}; planned=${plan.targetImages - 1}; direction=${plan.direction}; position=$position")
                        val maximum = DynamicText.maximumCounts(body, emptyList(), native)
                        if (richness.readComments != ReadingPolicy.assess(facts.copy(bodyCharacters = maximum.first, commentCharacters = maximum.second)).readComments) {
                            val counts = text.captureCounts(service, page, body, emptyList(), native, deadline, clock) { root ->
                                try { PageTree.read(root)?.use { actual ->
                                    val actualIndex = actual.find("include_feed_tv_index")?.singleOrNull()
                                    actualIndex != null && imagePosition(actualIndex.label()).first == position && actual.imageBody() == body
                                } == true } catch (_: NodeUnavailable) { false }
                            }
                            if (clock() < deadline) readComments = readComments || ReadingPolicy.assess(facts.copy(bodyCharacters = counts.first, commentCharacters = counts.second)).readComments
                        }
                        imagePlan = plan
                        continue
                    } else {
                        val plan = imagePlan
                        if (Thread.currentThread().isInterrupted) return Result(Status.CANCELLED, false, "INTERRUPTED")
                        if (unknown || plan == null || completed >= plan.targetImages - 1 || total == 1 ||
                            position?.let { it.current == if (plan.direction == ImageDirection.LEFT) it.total else 1 } == true) {
                            if (!unknown && readComments && comment != null) {
                                val status = gestureTool.tap(service, page, comment)
                                if (status != GestureStatus.COMPLETED) return Result(Status.UNKNOWN, false, "DYNAMIC_COMMENT_ENTRY_" + status.name)
                                break
                            }
                            if (close != null) {
                                val status = gestureTool.tap(service, page, close)
                                if (status != GestureStatus.COMPLETED) return Result(Status.UNKNOWN, false, "DYNAMIC_RETURN_" + status.name)
                                tree.close(); page.recycle(); released = true
                            return confirmReturn()
                            }
                        } else {
                            val pager = (tree.find("viewpager") ?: throw NodeUnavailable()).singleOrNull { it.kind == "ViewPager" }
                                ?.node?.takeIf { it.visibleRegion() && it.isEnabled }?.bounds?.intersection(tree.window)
                            val obstacles = listOf("include_feed_top" to "FrameLayout", "image_info_view" to null, "include_feed_function_layout" to "LinearLayout")
                                .mapNotNull { (id, kind) -> (tree.find(id) ?: throw NodeUnavailable()).singleOrNull { kind == null || it.kind == kind }
                                    ?.node?.takeIf { it.visibleRegion() }?.bounds }
                            val viewport = safeViewport(pager, obstacles)
                            if (viewport != null) {
                                val now = clock()
                                next = now + (deadline - now).coerceAtLeast(0L) / (plan.targetImages - 1 - completed)
                                val status = swipeImage(service, gestureTool, page, viewport, plan.direction) ?: return fault("DYNAMIC_IMAGE_COORDINATES_UNAVAILABLE")
                                if (status != GestureStatus.COMPLETED) return Result(Status.UNKNOWN, false, "DYNAMIC_HORIZONTAL_" + status.name)
                                completed++
                                RuntimeLog.normal("动态详情", "动作推进", "direction=${plan.direction}; completed=$completed; planned=${plan.targetImages - 1}")
                                continue
                            }
                        }
                    }
                } else if (selectedMainTab(page) != null || departureConfirmed?.invoke(page) == true) return scopeLeft(false)
            } finally { if (!released) tree.close() }
        } catch (_: NodeUnavailable) { } finally { if (!released) page?.recycle() }
        if (!waitForChange(observed, "READING_NODE_UNAVAILABLE")) return Result(Status.CANCELLED, false, "WAIT_ENDED")
    }

    var plan: com.freedom.reading.ReadingPlan? = null
    var started = 0L
    var commentNext = 0L
    var swipes = 0
    while (!Thread.currentThread().isInterrupted) {
        val pause = commentNext - clock()
        if (plan != null && pause > 0L) { navigationPause(pause); continue }
        val observed = currentChange()
        val page = service.rootInActiveWindow
        var released = false
        try {
            if (page != null && page.packageName?.toString()?.let { it != MOMO } == true) return scopeLeft(false)
            val tree = page?.let { PageTree.read(it) }
            if (page != null && tree != null) try {
                if (sourceMatches(page)) return scopeLeft(true)
                val list = (tree.find("list_view_feed_comment") ?: throw NodeUnavailable()).singleOrNull { it.kind == "RecyclerView" }
                if (list != null) {
                    val input = (tree.find("feed_comment_input_layout") ?: throw NodeUnavailable()).filter { it.node.visibleRegion() }.map { it.node.bounds }
                    val region = safeViewport(list.node.takeIf { it.visibleRegion() }?.bounds?.intersection(tree.window), input)
                    fun terminal(entry: Entry) = entry.node.visibleRegion() && entry.label() in setOf("没有更多评论了", "暂无评论")
                    val end = list.node.visibleRegion() && list.node.isEnabled && list.node.actionList.none { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }
                    if (plan == null) {
                        val rows = tree.walk(list).toList()
                        val samples = commentSamples(rows.asSequence(), region, input)
                        val native = DynamicText.nativeCounts(emptyList(), samples)
                        val (position, total) = imagePosition(tree.find("include_feed_tv_index")?.singleOrNull()?.label().orEmpty())
                        val facts = ReadingContent(native.first, native.second, total, rows.firstNotNullOfOrNull { commentCount(it.label()) } ?: tree.commentTotal(),
                            tree.find("include_feed_tv_like")?.singleOrNull()?.label()?.toIntOrNull()?.takeIf { it >= 0 })
                        val richness = ReadingPolicy.assess(facts)
                        started = clock()
                        var initial = ReadingPolicy.verticalPlan(richness, random)
                        RuntimeLog.normal("动态详情", "阅读计划", "kind=IMAGE_COMMENTS; budgetMs=${initial.totalMs}; planned=${initial.swipeCount}")
                        val maximum = DynamicText.maximumCounts(emptyList(), samples, native)
                        if (richness.tier == Richness.RICH && ReadingPolicy.assess(facts.copy(bodyCharacters = maximum.first, commentCharacters = maximum.second)).tier == Richness.VERY_RICH) {
                            val counts = text.captureCounts(service, page, emptyList(), samples, native, started + initial.totalMs, clock) { root ->
                                try { PageTree.read(root)?.use { actual ->
                                    val actualList = actual.find("list_view_feed_comment")?.singleOrNull { it.kind == "RecyclerView" } ?: return@use false
                                    val actualInput = actual.find("feed_comment_input_layout")?.filter { it.node.visibleRegion() }?.map { it.node.bounds } ?: return@use false
                                    val actualRegion = safeViewport(actualList.node.takeIf { it.visibleRegion() }?.bounds?.intersection(actual.window), actualInput)
                                    imagePosition(actual.find("include_feed_tv_index")?.singleOrNull()?.label().orEmpty()).first == position &&
                                        commentSamples(actual.walk(actualList), actualRegion, actualInput) == samples
                                } == true } catch (_: NodeUnavailable) { false }
                            }
                            val richer = ReadingPolicy.assess(facts.copy(bodyCharacters = counts.first, commentCharacters = counts.second))
                            val elapsed = clock() - started
                            if (elapsed < initial.totalMs && richer.tier > richness.tier) {
                                val extension = ReadingPolicy.extendVerticalPlan(richer, initial.totalMs, elapsed, 0, initial.swipeCount, random)
                                initial = if (end || rows.any(::terminal)) extension.copy(swipeCount = 0) else extension
                            }
                        }
                        plan = initial
                        commentNext = started + initial.totalMs / (initial.swipeCount + 1)
                        continue
                    }
                    val actual = requireNotNull(plan)
                    if (Thread.currentThread().isInterrupted) return Result(Status.CANCELLED, false, "INTERRUPTED")
                    if (swipes >= actual.swipeCount || end || tree.walk(list).any(::terminal)) {
                        val close = (tree.find("include_feed_img_close") ?: throw NodeUnavailable()).singleOrNull { it.kind == "ImageView" }
                            ?.takeIf(tree::usable)?.node?.bounds
                        if (close != null) {
                            val status = gestureTool.tap(service, page, close)
                            if (status != GestureStatus.COMPLETED) return Result(Status.UNKNOWN, false, "DYNAMIC_RETURN_" + status.name)
                            tree.close(); page.recycle(); released = true
                                return confirmReturn()
                        }
                    } else if (region != null && list.node.isEnabled) {
                        val now = clock()
                        commentNext = now + (started + actual.totalMs - now).coerceAtLeast(0L) / (actual.swipeCount - swipes)
                        val status = gestureTool.swipeUp(service, page, region, "dynamic-vertical")
                        if (status != GestureStatus.COMPLETED) return Result(Status.UNKNOWN, false, "DYNAMIC_VERTICAL_" + status.name)
                        swipes++
                        RuntimeLog.normal("动态详情", "动作推进", "direction=UP; completed=$swipes; planned=${actual.swipeCount}")
                        continue
                    }
                } else if (selectedMainTab(page) != null || departureConfirmed?.invoke(page) == true) return scopeLeft(false)
            } finally { if (!released) tree.close() }
        } catch (_: NodeUnavailable) { } finally { if (!released) page?.recycle() }
        if (!waitForChange(observed, "READING_NODE_UNAVAILABLE")) return Result(Status.CANCELLED, false, "WAIT_ENDED")
    }
    return Result(Status.CANCELLED, false, "INTERRUPTED")
}
