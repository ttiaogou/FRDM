package com.freedom.transactions.dynamic

import com.freedom.transactions.dynamic.DynamicDetailTransaction.Result
import com.freedom.transactions.dynamic.DynamicDetailTransaction.Result.Status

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

internal fun ReadingNodes.readImageDetail(entered: Boolean = false, facts: Boolean = true): ReadingSurface? {
    val pager = named("viewpager", "ViewPager")
    val close = named("include_feed_img_close", "ImageView")?.safe(w)
    if (if (entered) pager != null || close != null else pager != null && find("imagebrowser_iv_switcher", pager).any {
            it.kind("ViewSwitcher") && it.children().any { child -> child.kind("ImageView") }
        }) {
        // Only these image labels supply index/count facts. Other text
        // does not decide the image identity, close control or viewport.
        val indexNode = named("include_feed_tv_index")
        val countNode = if (facts) named("include_feed_tv_comment") else null
        val likeNode = if (facts) named("include_feed_tv_like") else null
        val bodyNode = if (facts) named("include_feed_text") else null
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
            val end = listNodes.any { it.visibleRegion() && it.label() in setOf("没有更多评论了", "暂无评论") } ||
                (list?.visibleRegion() == true && list.isEnabled && list.actionList.none { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD })
            if (!facts) return ReadingSurface(ReadingKind.IMAGE_COMMENTS, close, region, end, position, images = total)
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
            val headerCount = listNodes.firstNotNullOfOrNull { commentCount(it.label()) }
            return ReadingSurface(ReadingKind.IMAGE_COMMENTS, close, region,
                end, position,
                comments = commentSamples, images = total, commentCount = headerCount ?: count,
                likes = like, progress = projection(listNodes, readingRegion))
        }
        val top = named("include_feed_top", "FrameLayout")
        val functions = named("include_feed_function_layout", "LinearLayout")
        val exclusions = listOfNotNull(top, info, functions).filter { it.visibleRegion() }.map { it.bounds }
        val viewport = safeViewport(pager?.takeIf { it.visibleRegion() && it.isEnabled }?.bounds?.intersection(w),
            exclusions)
        val body = bodyNode?.let { textSamples(listOf(it), it.bounds.intersection(w)) }.orEmpty()
        val comment = named("include_feed_comment_container", "LinearLayout")?.safe(w)
        return ReadingSurface(ReadingKind.IMAGE, close, viewport, position = position, commentControl = comment,
            body = body, images = total, commentCount = count, likes = like)
    }

    return null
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

    fun confirm(after: Long, comments: Boolean): Result? {
        var boundary = after
        val reason = if (comments) "COMMENT_ENTRY_UNCONFIRMED" else "SOURCE_RETURN_UNCONFIRMED"
        while (!Thread.currentThread().isInterrupted) {
            val observed = currentChange()
            val root = service.rootInActiveWindow
            try {
                if (root != null) {
                    if (root.packageName?.toString()?.let { it != MOMO } == true) return scopeLeft(false)
                    if (activeBounds(root) != null) {
                        if (sourceMatches(root)) {
                            if (comments) return scopeLeft(true)
                            if (Thread.currentThread().isInterrupted) throw InterruptedException()
                            RuntimeLog.normal("动态详情", "事务结果", "DETAIL_RETURN_CONFIRMED")
                            return Result(Status.COMPLETED, true)
                        }
                        if (comments && DynamicReadingPage.read(root, ReadingKind.IMAGE, facts = false)?.kind == ReadingKind.IMAGE_COMMENTS)
                            return null
                        if (selectedMainTab(root) != null || departureConfirmed?.invoke(root) == true)
                            return scopeLeft(false)
                    }
                }
            } finally { root?.recycle() }
            if (observed != boundary) {
                boundary = observed
                continue
            }
            if (!waitForChange(boundary, reason))
                return Result(Status.CANCELLED, false, "WAIT_ENDED")
            boundary = currentChange()
        }
        return Result(Status.CANCELLED, false, "INTERRUPTED")
    }

    // Null is only the successful transition from image to comments.
    fun readStage(kind: ReadingKind): Result? {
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
                    return waitForChange(boundary, reason)
                }
                try {
                    if (page == null) {
                        if (!waitFor("ROOT_UNAVAILABLE")) return Result(Status.CANCELLED, false, "WAIT_ENDED")
                        continue
                    }
                    if (page.packageName?.toString()?.let { it != MOMO } == true) return scopeLeft(false)
                    if (activeBounds(page) == null) {
                        if (!waitFor("ACTIVE_BOUNDS_UNAVAILABLE")) return Result(Status.CANCELLED, false, "WAIT_ENDED")
                        continue
                    }
                    if (sourceMatches(page)) return scopeLeft(true)
                    val surface = DynamicReadingPage.read(page, kind, facts = content == null)
                    if (surface == null) {
                        if (selectedMainTab(page) != null || departureConfirmed?.invoke(page) == true)
                            return scopeLeft(false)
                        if (!waitFor("DETAIL_SURFACE_UNCONFIRMED")) return Result(Status.CANCELLED, false, "WAIT_ENDED")
                        continue
                    }
                    fun finish(target: Rect): Result {
                        retire()
                        if (Thread.currentThread().isInterrupted) throw InterruptedException()
                        val before = currentChange()
                        val status = gestureTool.tap(service, page, target)
                        if (status != GestureStatus.COMPLETED)
                            return Result(Status.UNKNOWN, false, "DYNAMIC_RETURN_" + status.name)
                        release()
                        return confirm(before, comments = false)
                            ?: fault("DYNAMIC_EXECUTION_UNCONFIRMED")
                    }
                    if ((surface.kind == ReadingKind.IMAGE && surface.imageCountUnknown()) ||
                        (kind == ReadingKind.IMAGE_COMMENTS && surface.kind == ReadingKind.IMAGE)) {
                        val close = surface.close
                        if (close == null) {
                            if (!waitFor("RETURN_CONTROL_UNAVAILABLE")) return Result(Status.CANCELLED, false, "WAIT_ENDED")
                            continue
                        }
                        if (surface.imageCountUnknown()) RuntimeLog.normal("动态详情", "阅读阶段结束", "IMAGE_COUNT_UNKNOWN")
                        return finish(close)
                    }
                    if (surface.kind != kind) {
                        // The existing comment surface may be reached by a manual transition.
                        return if (surface.kind == ReadingKind.IMAGE_COMMENTS) null else scopeLeft(false)
                    }
                    if (content == null) {
                        val native = DynamicText.nativeCounts(surface.body, surface.comments)
                        val facts = ReadingContent(native.first, native.second, surface.images, surface.commentCount, surface.likes)
                        val richness = ReadingPolicy.assess(facts)
                        content = facts
                        initial = richness
                        if (Thread.currentThread().isInterrupted) return Result(Status.CANCELLED, false, "INTERRUPTED")
                        started = clock()
                        if (kind == ReadingKind.IMAGE) {
                            readComments = richness.readComments
                            val plan = ReadingPolicy.imagePlan(surface.images, surface.position, random) ?: return fault("DYNAMIC_EXECUTION_UNCONFIRMED")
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
                    if (Thread.currentThread().isInterrupted) return Result(Status.CANCELLED, false, "INTERRUPTED")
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
                            if (!waitFor("RETURN_CONTROL_UNAVAILABLE")) return Result(Status.CANCELLED, false, "WAIT_ENDED")
                            continue
                        }
                        if (atBoundary) RuntimeLog.normal("动态详情", "图片边界", "position=${surface.position}; images=${surface.images}; direction=$horizontal; completed=$completed; planned=$planned")
                        RuntimeLog.normal("动态详情", "阅读阶段结束", "kind=$kind; completed=$completed; planned=$planned; bottom=${surface.bottom}; elapsedMs=${actualNow - started}; budgetMs=${deadline - started}")
                        if (comment != null) {
                            val before = currentChange()
                            val status = gestureTool.tap(service, page, comment)
                            if (status != GestureStatus.COMPLETED) return Result(Status.UNKNOWN, false, "DYNAMIC_COMMENT_ENTRY_" + status.name)
                            release()
                            confirm(before, comments = true)?.let { return it }
                            return null
                        }
                        return finish(requireNotNull(surface.close))
                    }
                    val viewport = surface.viewport
                    if (viewport == null) {
                        if (!waitFor("READING_VIEWPORT_UNAVAILABLE")) return Result(Status.CANCELLED, false, "WAIT_ENDED")
                        continue
                    }
                    since = clock()
                    interval = (deadline - since).coerceAtLeast(0L) / (planned - completed)
                    val status = if (horizontal != null) swipeImage(service, gestureTool, page, viewport, horizontal)
                        else gestureTool.swipeUp(service, page, viewport, "dynamic-vertical")
                    val action = if (horizontal != null) "HORIZONTAL" else "VERTICAL"
                    if (status == null) return fault("DYNAMIC_IMAGE_COORDINATES_UNAVAILABLE")
                    if (status != GestureStatus.COMPLETED) return Result(Status.UNKNOWN, false, "DYNAMIC_${action}_" + status.name)
                    completed++
                    RuntimeLog.normal("动态详情", "动作推进", "direction=${horizontal ?: "UP"}; completed=$completed; planned=$planned; actionElapsedMs=${clock() - since}; elapsedMs=${clock() - started}")
                } finally { release() }
            }
            return Result(Status.CANCELLED, false, "INTERRUPTED")
        } finally { retire() }
    }
    return readStage(ReadingKind.IMAGE) ?: readStage(ReadingKind.IMAGE_COMMENTS)
        ?: fault("DYNAMIC_EXECUTION_UNCONFIRMED")
}
