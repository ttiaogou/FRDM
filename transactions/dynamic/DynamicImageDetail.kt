package com.freedom.transactions.dynamic

import com.freedom.transactions.page.kind
import com.freedom.transactions.page.bounds
import com.freedom.transactions.page.intersection
import com.freedom.transactions.page.visibleRegion
import com.freedom.transactions.page.id
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.reading.ImagePosition
import com.freedom.reading.ImageDirection
import com.freedom.reading.ReadingPolicy
import com.freedom.reading.ReadingContent
import com.freedom.reading.ContentRichness
import com.freedom.reading.Richness
import com.freedom.runtimelog.RuntimeLog
import com.freedom.transactions.page.activeBounds
import com.freedom.transactions.page.MOMO
import com.freedom.transactions.page.selectedMainTab
import java.util.concurrent.FutureTask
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

internal fun ReadingNodes.readImageDetail(): ReadingSurface? {
    val pager = named("viewpager", "ViewPager")
    if (pager != null && find("imagebrowser_iv_switcher", pager).any {
            it.kind("ViewSwitcher") && it.children().any { child -> child.kind("ImageView") }
        }) {
        val close = named("include_feed_img_close", "ImageView")?.safe(w)
        // Only these image labels supply index/count facts. Other text
        // does not decide the image identity, close control or viewport.
        val indexNode = named("include_feed_tv_index")
        val countNode = named("include_feed_tv_comment")
        val likeNode = named("include_feed_tv_like")
        val bodyNode = named("include_feed_text")
        val match = imageIndex.matchEntire(indexNode?.label().orEmpty())
        val current = match?.groupValues?.get(1)?.toIntOrNull()
        val total = match?.groupValues?.get(2)?.toIntOrNull()
        val position = if (current != null && total != null && current in 1..total) ImagePosition(current, total) else null
        val count = countNode?.label()?.let {
            if (it == "评论") 0 else it.toIntOrNull()?.takeIf { n -> n >= 0 }
        }
        val like = likeNode?.label()?.toIntOrNull()?.takeIf { it >= 0 }
        val info = named("image_info_view")
        // The comment container also exists while collapsed. Its displayed
        // panel state, unlike image identity, is a geometric UI-state fact.
        val overlay = named("comment_layout", "FrameLayout")?.takeIf { it.visibleRegion() && it.bounds.intersection(w) != null }
        if (overlay != null) {
            val list = named("list_view_feed_comment", "RecyclerView", overlay)
            val listNodes = list?.walk()?.toList().orEmpty()
            val input = find("feed_comment_input_layout", overlay).singleOrNull { it.visibleRegion() }
            val readingRegion = safeViewport(list?.takeIf { it.visibleRegion() }?.bounds?.intersection(w)?.intersection(overlay.bounds),
                listOfNotNull(input?.bounds))
            val region = readingRegion.takeIf { list?.isEnabled == true }
            // The platform can mark rendered comment TextViews isEditable. Only the
            // confirmed comment row's body qualifies for a read-only visual sample.
            // Actual input fields and protected native text remain excluded.
            val bodies = listNodes.asSequence().filter { it.id("view_comment_info") && it.kind("LinearLayout") &&
                it.visibleRegion() && it.walk().any { child -> child.id("iv_comment_photo") && child.kind("ImageView") }
            }.flatMap { row ->
                row.children().asSequence().filter { it.kind("LinearLayout") && !it.isEditable && !it.isPassword }
                    .filter { column -> column.walk().any { it.id("tv_comment_name") } &&
                        column.children().any { it.id("tv_comment_time") } }
                    .flatMap { it.children().asSequence() }
                    .filter { it.id("tv_comment_content") && it.kind("TextView") && it.visibleRegion() &&
                        !it.isPassword && !it.isClickable && it.isFocusable != true }
            }.toList()
            val commentSamples = if (input == null) emptyList() else bodies.mapNotNull { node ->
                val bounds = readingRegion?.intersection(node.bounds) ?: return@mapNotNull null
                if (input.bounds.intersection(bounds) != null) return@mapNotNull null
                ReadingTextSample(bounds, safeText(node)?.takeIf { !node.isEditable && it.isNotBlank() })
            }.distinctBy { it.bounds }
            val end = listNodes.any { it.visibleRegion() && it.label() in setOf("没有更多评论了", "暂无评论") }
            val headerCount = listNodes.firstNotNullOfOrNull { commentCount(it.label()) }
            return ReadingSurface(ReadingKind.IMAGE_COMMENTS, close, region,
                end || (list?.visibleRegion() == true && list.isEnabled && list.actionList.none { action -> action.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }), position,
                comments = commentSamples, images = total, commentCount = headerCount ?: count,
                likes = like, progress = projection(listNodes, readingRegion))
        }
        val top = named("include_feed_top", "FrameLayout")
        val functions = named("include_feed_function_layout", "LinearLayout")
        val exclusions = listOfNotNull(top, info, functions).filter { it.visibleRegion() }.map { it.bounds }
        val viewport = safeViewport(pager.takeIf { it.visibleRegion() && it.isEnabled }?.bounds?.intersection(w),
            exclusions)
        val body = bodyNode?.let { textSamples(listOf(it), it.bounds.intersection(w)) }.orEmpty()
        val comment = named("include_feed_comment_container", "LinearLayout")?.safe(w)
        return ReadingSurface(ReadingKind.IMAGE, close, viewport, position = position, commentControl = comment,
            body = body, images = total, commentCount = count, likes = like)
    }

    return null
}

private fun ReadingSurface.imageCountUnknown() = images == null || images <= 0

private fun ReadingSurface.imageReadingPlan(random: Random) =
    ReadingPolicy.imagePlan(images, position, random)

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
): DynamicDetailTransaction.Result {
    fun cancelled(reason: String) = DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.CANCELLED, false, reason)
    fun unknown(reason: String, fault: Boolean = false): DynamicDetailTransaction.Result {
        if (fault) RuntimeLog.fault("动态详情", "事务结果", reason, service)
        return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.UNKNOWN, false, reason)
    }

    // Null is only the successful transition from image to comments.
    fun readStage(kind: ReadingKind): DynamicDetailTransaction.Result? {
        var content: ReadingContent? = null
        var initial: ContentRichness? = null
        var future: FutureTask<Pair<Int?, Int?>>? = null
        var started = 0L
        var deadline = 0L
        var since = 0L
        var interval = 0L
        var planned = 0
        var completed = 0
        var direction: ImageDirection? = null
        var readComments = false
        fun retire() { future?.cancel(true); future = null }
        try {
            while (!Thread.currentThread().isInterrupted) {
                if (future != null && clock() >= deadline) retire()
                val boundary = currentChange()
                val page = service.rootInActiveWindow
                var released = false
                fun release() { if (!released) { page?.recycle(); released = true } }
                fun waitFor(reason: String): Boolean {
                    release()
                    RuntimeLog.normal("动态详情", "节点等待", reason)
                    val changed = awaitChange(boundary, null)
                    if (!changed && Thread.currentThread().isInterrupted) throw InterruptedException()
                    return changed
                }
                try {
                    if (page == null) {
                        if (!waitFor("ROOT_UNAVAILABLE")) return cancelled("WAIT_ENDED")
                        continue
                    }
                    if (page.packageName?.toString()?.let { it != MOMO } == true) return detailScopeLeft(false)
                    if (activeBounds(page) == null) {
                        if (!waitFor("ACTIVE_BOUNDS_UNAVAILABLE")) return cancelled("WAIT_ENDED")
                        continue
                    }
                    if (sourceMatches(page)) return detailScopeLeft(true)
                    val surface = DynamicReadingPage.read(page)
                    if (surface == null || !detailOwns(ReadingKind.IMAGE, surface)) {
                        if (surface != null || selectedMainTab(page) != null || departureConfirmed?.invoke(page) == true)
                            return detailScopeLeft(false)
                        if (!waitFor("DETAIL_SURFACE_UNCONFIRMED")) return cancelled("WAIT_ENDED")
                        continue
                    }
                    fun finish(target: Rect): DynamicDetailTransaction.Result {
                        retire()
                        return finishDetail(service, gestureTool, page, target, sourceMatches, ReadingKind.IMAGE,
                            departureConfirmed, currentChange, awaitChange, ::release)
                    }
                    if ((surface.kind == ReadingKind.IMAGE && surface.imageCountUnknown()) ||
                        (kind == ReadingKind.IMAGE_COMMENTS && surface.kind == ReadingKind.IMAGE)) {
                        val close = surface.close
                        if (close == null) {
                            if (!waitFor("RETURN_CONTROL_UNAVAILABLE")) return cancelled("WAIT_ENDED")
                            continue
                        }
                        if (surface.imageCountUnknown()) RuntimeLog.normal("动态详情", "阅读阶段结束", "IMAGE_COUNT_UNKNOWN")
                        return finish(close)
                    }
                    if (surface.kind != kind) {
                        // The existing comment surface may be reached by a manual transition.
                        return if (surface.kind == ReadingKind.IMAGE_COMMENTS) null else detailScopeLeft(false)
                    }
                    if (content == null) {
                        val native = DynamicText.nativeCounts(surface.body, surface.comments)
                        val facts = ReadingContent(native.first, native.second, surface.images, surface.commentCount, surface.likes)
                        val richness = ReadingPolicy.assess(facts)
                        content = facts
                        initial = richness
                        if (Thread.currentThread().isInterrupted) return cancelled("INTERRUPTED")
                        started = clock()
                        if (kind == ReadingKind.IMAGE) {
                            readComments = richness.readComments
                            val plan = surface.imageReadingPlan(random) ?: return unknown("DYNAMIC_EXECUTION_UNCONFIRMED", true)
                            planned = plan.targetImages - 1
                            direction = plan.direction
                            deadline = started + plan.totalMs
                        } else {
                            val plan = ReadingPolicy.verticalPlan(richness, random)
                            planned = plan.swipeCount
                            deadline = started + plan.totalMs
                        }
                        since = started
                        interval = (deadline - started) / (planned + 1)
                        RuntimeLog.normal("动态详情", "阅读事实", "kind=$kind; body=${native.first}; comments=${native.second}; images=${surface.images}; commentCount=${surface.commentCount}; likes=${surface.likes}")
                        RuntimeLog.normal("动态详情", "阅读计划", "kind=$kind; budgetMs=${deadline - started}; planned=$planned; direction=$direction; position=${surface.position}")
                        val maximum = DynamicText.maximumCounts(surface.body, surface.comments, native)
                        val upper = ReadingPolicy.assess(facts.copy(bodyCharacters = maximum.first, commentCharacters = maximum.second))
                        val useful = if (kind == ReadingKind.IMAGE) richness.readComments != upper.readComments
                            else richness.tier == Richness.RICH && upper.tier == Richness.VERY_RICH
                        if (useful) future = startDetailAuxiliary(service, text, clock, page, surface, native, deadline)
                    }
                    val task = future
                    val now = clock()
                    if (task != null && task.isDone && now < deadline) {
                        future = null
                        val counts = completedDetailCounts(service, clock, deadline, task)
                        val facts = content
                        val original = initial
                        if (counts != null && facts != null && original != null) {
                            val richness = ReadingPolicy.assess(facts.copy(bodyCharacters = counts.first, commentCharacters = counts.second))
                            if (kind == ReadingKind.IMAGE) readComments = readComments || richness.readComments
                            else if (richness.tier > original.tier) {
                                val elapsed = (clock() - started).coerceAtLeast(now - started)
                                if (elapsed < deadline - started) {
                                    val plan = ReadingPolicy.extendVerticalPlan(richness, deadline - started, elapsed, completed, planned - completed, random)
                                    deadline = started + plan.totalMs
                                    planned = completed + if (surface.bottom) 0 else plan.swipeCount
                                    interval = (deadline - since).coerceAtLeast(0L) / (planned - completed + 1)
                                    RuntimeLog.normal("动态详情", "阅读计划补充", "budgetMs=${deadline - started}; completed=$completed; planned=$planned; elapsedMs=${now - started}")
                                }
                            }
                        }
                    }
                    if (Thread.currentThread().isInterrupted) return cancelled("INTERRUPTED")
                    val actualNow = clock()
                    val remaining = minOf(interval - (actualNow - since), deadline - actualNow)
                    if (remaining > 0L) {
                        RuntimeLog.normal("动态详情", "阅读停留", "kind=$kind; completed=$completed; planned=$planned; elapsedMs=${actualNow - started}; remainingMs=$remaining")
                        release()
                        navigationPause(remaining)
                        continue
                    }
                    val horizontal = direction
                    val atBoundary = !surface.bottom && horizontal != null && completed < planned && surface.atImageBoundary(horizontal)
                    if (surface.bottom || completed >= planned || atBoundary) {
                        retire()
                        val comment = if (kind == ReadingKind.IMAGE && readComments) surface.commentControl else null
                        if (comment == null && surface.close == null) {
                            if (!waitFor("RETURN_CONTROL_UNAVAILABLE")) return cancelled("WAIT_ENDED")
                            continue
                        }
                        if (atBoundary) RuntimeLog.normal("动态详情", "图片边界", "position=${surface.position}; images=${surface.images}; direction=$horizontal; completed=$completed; planned=$planned")
                        RuntimeLog.normal("动态详情", "阅读阶段结束", "kind=$kind; completed=$completed; planned=$planned; bottom=${surface.bottom}; elapsedMs=${actualNow - started}; budgetMs=${deadline - started}")
                        if (comment != null) {
                            val before = currentChange()
                            val status = gestureTool.tap(service, page, comment)
                            if (status != GestureStatus.COMPLETED) return unknown("DYNAMIC_COMMENT_ENTRY_" + status.name)
                            release()
                            awaitDetailPage(service, sourceMatches, ReadingKind.IMAGE, departureConfirmed, currentChange, awaitChange,
                                before, "COMMENT_ENTRY_UNCONFIRMED") { _, actual -> actual?.kind == ReadingKind.IMAGE_COMMENTS }?.let { return it }
                            return null
                        }
                        return finish(requireNotNull(surface.close))
                    }
                    val viewport = surface.viewport
                    if (viewport == null) {
                        if (!waitFor("READING_VIEWPORT_UNAVAILABLE")) return cancelled("WAIT_ENDED")
                        continue
                    }
                    since = clock()
                    interval = (deadline - since).coerceAtLeast(0L) / (planned - completed)
                    val status = if (horizontal != null) swipeImage(service, gestureTool, page, viewport, horizontal)
                        else swipeDetailVertical(service, gestureTool, page, viewport)
                    val action = if (horizontal != null) "HORIZONTAL" else "VERTICAL"
                    if (status == null) return unknown(if (horizontal != null) "DYNAMIC_IMAGE_COORDINATES_UNAVAILABLE" else "DYNAMIC_VERTICAL_COORDINATES_UNAVAILABLE", true)
                    if (status != GestureStatus.COMPLETED) return unknown("DYNAMIC_${action}_" + status.name)
                    completed++
                    RuntimeLog.normal("动态详情", "动作推进", "direction=${horizontal ?: "UP"}; completed=$completed; planned=$planned; actionElapsedMs=${clock() - since}; elapsedMs=${clock() - started}")
                } finally { release() }
            }
            return cancelled("INTERRUPTED")
        } finally { retire() }
    }
    return readStage(ReadingKind.IMAGE) ?: readStage(ReadingKind.IMAGE_COMMENTS)
        ?: unknown("DYNAMIC_EXECUTION_UNCONFIRMED", true)
}
