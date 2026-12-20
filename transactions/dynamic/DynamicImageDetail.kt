package com.freedom.transactions.dynamic

import com.freedom.transactions.dynamic.DynamicDetailTransaction.Result
import com.freedom.transactions.dynamic.DynamicDetailTransaction.Result.Status

import com.freedom.transactions.page.kind
import com.freedom.transactions.page.bounds
import com.freedom.transactions.page.intersection
import com.freedom.transactions.page.visibleRegion
import com.freedom.transactions.page.id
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

internal fun readImageDetail(root: AccessibilityNodeInfo): ReadingSurface? {
    val nodes = ReadingNodes(root, activeBounds(root) ?: return null)
    return try { nodes.readImageDetail(entered = true) }
    catch (_: NodeUnavailable) { null }
    finally { nodes.release() }
}

internal fun ReadingNodes.readImageDetail(entered: Boolean = false): ReadingSurface? {
    val pager = named("viewpager", "ViewPager")
    val close = named("include_feed_img_close", "ImageView")?.safe(w)
    val indexNode = named("include_feed_tv_index")
    val comment = named("include_feed_comment_container", "LinearLayout")?.safe(w)
    if (indexNode != null || comment != null || (entered && close != null)) {
        val match = imageIndex.matchEntire(indexNode?.label().orEmpty())
        val current = match?.groupValues?.get(1)?.toIntOrNull()
        val total = match?.groupValues?.get(2)?.toIntOrNull()
        val position = if (current != null && total != null && current in 1..total) ImagePosition(current, total) else null
        val count = named("include_feed_tv_comment")?.label()?.let {
            if (it == "评论") 0 else it.toIntOrNull()?.takeIf { n -> n >= 0 }
        }
        val like = named("include_feed_tv_like")?.label()?.toIntOrNull()?.takeIf { it >= 0 }
        val info = named("image_info_view")
        val top = named("include_feed_top", "FrameLayout")
        val functions = named("include_feed_function_layout", "LinearLayout")
        val exclusions = listOfNotNull(top, info, functions).filter { it.visibleRegion() }.map { it.bounds }
        val viewport = safeViewport(pager?.takeIf { it.visibleRegion() && it.isEnabled }?.bounds?.intersection(w),
            exclusions)
        val body = named("include_feed_text")?.let { textSamples(listOf(it), it.bounds.intersection(w)) }.orEmpty()
        return ReadingSurface(ReadingKind.IMAGE, close, viewport, position = position, commentControl = comment,
            body = body, images = total, commentCount = count, likes = like)
    }

    return null
}

private fun readCommentFacts(root: AccessibilityNodeInfo): ReadingSurface? {
    val nodes = ReadingNodes(root, activeBounds(root) ?: return null)
    return with(nodes) {
        try {
            val list = named("list_view_feed_comment", "RecyclerView") ?: return null
            val input = find("feed_comment_input_layout").filter { it.visibleRegion() }.map { it.bounds }
            val region = safeViewport(list.takeIf { it.visibleRegion() }?.bounds?.intersection(w), input)
            val rows = list.walk().toList()
            val samples = rows.asSequence()
                .filter { it.id("tv_comment_content") && it.kind("TextView") && it.visibleRegion() &&
                    !it.isPassword && !it.isClickable && !it.isFocusable &&
                    it.actionList.none { action -> action.id == AccessibilityNodeInfo.ACTION_SET_TEXT } }
                .mapNotNull { node ->
                    val bounds = region?.intersection(node.bounds) ?: return@mapNotNull null
                    if (input.any { it.intersection(bounds) != null } ||
                        path(node).dropLast(1).any { it.protectedText() || it.id("feed_comment_input_layout") }) return@mapNotNull null
                    ReadingTextSample(bounds, safeText(node)?.takeIf { it.isNotBlank() })
                }.distinctBy { it.bounds }.toList()
            val count = rows.firstNotNullOfOrNull { commentCount(it.label()) }
                ?: named("include_feed_tv_comment")?.label()?.let { if (it == "评论") 0 else it.toIntOrNull()?.takeIf { n -> n >= 0 } }
            val index = imageIndex.matchEntire(named("include_feed_tv_index")?.label().orEmpty())
            val current = index?.groupValues?.get(1)?.toIntOrNull()
            val total = index?.groupValues?.get(2)?.toIntOrNull()
            val position = if (current != null && total != null && current in 1..total) ImagePosition(current, total) else null
            val likes = named("include_feed_tv_like")?.label()?.toIntOrNull()?.takeIf { it >= 0 }
            val bottom = rows.any { it.visibleRegion() && it.label() in setOf("没有更多评论了", "暂无评论") } ||
                (list.visibleRegion() && list.isEnabled && list.actionList.none { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD })
            ReadingSurface(ReadingKind.IMAGE_COMMENTS, named("include_feed_img_close", "ImageView")?.safe(w),
                region.takeIf { list.isEnabled }, bottom, position, comments = samples,
                images = total, commentCount = count, likes = likes, progress = projection(rows, region))
        } catch (_: NodeUnavailable) { null }
        finally { release() }
    }
}

private fun ReadingSurface.imageCountUnknown() = images == null || images <= 0

private fun ReadingSurface.atImageBoundary(direction: ImageDirection): Boolean {
    val pos = position
    return images == 1 || (pos != null &&
        (pos.total == 1 || (direction == ImageDirection.LEFT && pos.current == pos.total) ||
            (direction != ImageDirection.LEFT && pos.current == 1)))
}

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
        val observed = currentChange()
        val page = service.rootInActiveWindow
        var released = false
        var pause = 0L
        try {
            if (page != null) {
                if (page.packageName?.toString()?.let { it != MOMO } == true) return scopeLeft(false)
                if (activeBounds(page) != null && sourceMatches(page)) return scopeLeft(true)
                val surface = readImageDetail(page)
                if (surface != null) {
                    if (!surface.imageCountUnknown() && imagePlan == null) {
                        val native = DynamicText.nativeCounts(surface.body, surface.comments)
                        val facts = ReadingContent(native.first, native.second, surface.images, surface.commentCount, surface.likes)
                        val richness = ReadingPolicy.assess(facts)
                        val started = clock()
                        val plan = ReadingPolicy.imagePlan(surface.images, surface.position, random) ?: return fault("DYNAMIC_EXECUTION_UNCONFIRMED")
                        imagePlan = plan
                        deadline = started + plan.totalMs
                        next = started + plan.totalMs / plan.targetImages
                        readComments = richness.readComments
                        RuntimeLog.normal("动态详情", "阅读计划", "kind=IMAGE; budgetMs=${plan.totalMs}; planned=${plan.targetImages - 1}; direction=${plan.direction}; position=${surface.position}")
                        val maximum = DynamicText.maximumCounts(surface.body, surface.comments, native)
                        if (richness.readComments != ReadingPolicy.assess(facts.copy(bodyCharacters = maximum.first, commentCharacters = maximum.second)).readComments) {
                            val counts = text.captureCounts(service, page, surface, native, deadline, clock, ::readImageDetail)
                            if (clock() < deadline) readComments = readComments || ReadingPolicy.assess(facts.copy(bodyCharacters = counts.first, commentCharacters = counts.second)).readComments
                            continue
                        }
                    }
                    val plan = imagePlan
                    if (Thread.currentThread().isInterrupted) return Result(Status.CANCELLED, false, "INTERRUPTED")
                    pause = if (surface.imageCountUnknown()) 0L else (minOf(next, deadline) - clock()).coerceAtLeast(0L)
                    if (pause == 0L) {
                        if (surface.imageCountUnknown() || plan == null || completed >= plan.targetImages - 1 || surface.atImageBoundary(plan.direction)) {
                            val comment = surface.commentControl.takeIf { !surface.imageCountUnknown() && readComments }
                            if (comment != null) {
                                val status = gestureTool.tap(service, page, comment)
                                if (status != GestureStatus.COMPLETED) return Result(Status.UNKNOWN, false, "DYNAMIC_COMMENT_ENTRY_" + status.name)
                                break
                            }
                            surface.close?.let { close ->
                                val status = gestureTool.tap(service, page, close)
                                if (status != GestureStatus.COMPLETED) return Result(Status.UNKNOWN, false, "DYNAMIC_RETURN_" + status.name)
                                page.recycle()
                                released = true
                                return confirmReturn()
                            }
                        } else if (surface.viewport != null) {
                            val now = clock()
                            next = now + (deadline - now).coerceAtLeast(0L) / (plan.targetImages - 1 - completed)
                            val status = swipeImage(service, gestureTool, page, surface.viewport, plan.direction)
                                ?: return fault("DYNAMIC_IMAGE_COORDINATES_UNAVAILABLE")
                            if (status != GestureStatus.COMPLETED) return Result(Status.UNKNOWN, false, "DYNAMIC_HORIZONTAL_" + status.name)
                            completed++
                            RuntimeLog.normal("动态详情", "动作推进", "direction=${plan.direction}; completed=$completed; planned=${plan.targetImages - 1}")
                            continue
                        }
                    }
                } else if (activeBounds(page) != null && (selectedMainTab(page) != null || departureConfirmed?.invoke(page) == true)) return scopeLeft(false)
            }
        } finally { if (!released) page?.recycle() }
        if (pause > 0L) navigationPause(pause)
        else if (!waitForChange(observed, "READING_NODE_UNAVAILABLE")) return Result(Status.CANCELLED, false, "WAIT_ENDED")
    }

    var plan: com.freedom.reading.ReadingPlan? = null
    var started = 0L
    var commentNext = 0L
    var swipes = 0
    while (!Thread.currentThread().isInterrupted) {
        val observed = currentChange()
        val page = service.rootInActiveWindow
        var released = false
        var pause = 0L
        try {
            if (page != null) {
                if (page.packageName?.toString()?.let { it != MOMO } == true) return scopeLeft(false)
                if (activeBounds(page) != null && sourceMatches(page)) return scopeLeft(true)
                val surface = readCommentFacts(page)
                if (surface != null) {
                    if (plan == null) {
                        val native = DynamicText.nativeCounts(surface.body, surface.comments)
                        val facts = ReadingContent(native.first, native.second, surface.images, surface.commentCount, surface.likes)
                        val richness = ReadingPolicy.assess(facts)
                        started = clock()
                        val initial = ReadingPolicy.verticalPlan(richness, random)
                        plan = initial
                        commentNext = started + initial.totalMs / (initial.swipeCount + 1)
                        RuntimeLog.normal("动态详情", "阅读计划", "kind=IMAGE_COMMENTS; budgetMs=${initial.totalMs}; planned=${initial.swipeCount}")
                        val maximum = DynamicText.maximumCounts(surface.body, surface.comments, native)
                        if (richness.tier == Richness.RICH && ReadingPolicy.assess(facts.copy(bodyCharacters = maximum.first, commentCharacters = maximum.second)).tier == Richness.VERY_RICH) {
                            val counts = text.captureCounts(service, page, surface, native, started + initial.totalMs, clock, ::readCommentFacts)
                            val richer = ReadingPolicy.assess(facts.copy(bodyCharacters = counts.first, commentCharacters = counts.second))
                            val elapsed = clock() - started
                            if (elapsed < initial.totalMs && richer.tier > richness.tier) {
                                val extension = ReadingPolicy.extendVerticalPlan(richer, initial.totalMs, elapsed, 0, initial.swipeCount, random)
                                plan = if (surface.bottom) extension.copy(swipeCount = 0) else extension
                                commentNext = started + requireNotNull(plan).totalMs / (requireNotNull(plan).swipeCount + 1)
                            }
                            continue
                        }
                    }
                    val actual = requireNotNull(plan)
                    if (Thread.currentThread().isInterrupted) return Result(Status.CANCELLED, false, "INTERRUPTED")
                    val end = started + actual.totalMs
                    pause = (minOf(commentNext, end) - clock()).coerceAtLeast(0L)
                    if (pause == 0L) {
                        if (surface.bottom || swipes >= actual.swipeCount) {
                            surface.close?.let { close ->
                                val status = gestureTool.tap(service, page, close)
                                if (status != GestureStatus.COMPLETED) return Result(Status.UNKNOWN, false, "DYNAMIC_RETURN_" + status.name)
                                page.recycle()
                                released = true
                                return confirmReturn()
                            }
                        } else if (surface.viewport != null) {
                            val now = clock()
                            commentNext = now + (end - now).coerceAtLeast(0L) / (actual.swipeCount - swipes)
                            val status = gestureTool.swipeUp(service, page, surface.viewport, "dynamic-vertical")
                            if (status != GestureStatus.COMPLETED) return Result(Status.UNKNOWN, false, "DYNAMIC_VERTICAL_" + status.name)
                            swipes++
                            RuntimeLog.normal("动态详情", "动作推进", "direction=UP; completed=$swipes; planned=${actual.swipeCount}")
                            continue
                        }
                    }
                } else if (activeBounds(page) != null && (selectedMainTab(page) != null || departureConfirmed?.invoke(page) == true)) return scopeLeft(false)
            }
        } finally { if (!released) page?.recycle() }
        if (pause > 0L) navigationPause(pause)
        else if (!waitForChange(observed, "READING_NODE_UNAVAILABLE")) return Result(Status.CANCELLED, false, "WAIT_ENDED")
    }
    return Result(Status.CANCELLED, false, "INTERRUPTED")
}
