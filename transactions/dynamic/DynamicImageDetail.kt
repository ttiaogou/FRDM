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

internal fun ReadingSurface.imageCountUnknown() = images == null || images <= 0

internal fun ReadingSurface.imageReadingPlan(random: Random) =
    ReadingPolicy.imagePlan(images, position, random)

internal fun ReadingSurface.atImageBoundary(direction: ImageDirection): Boolean {
    val pos = position
    return images == 1 || (pos != null &&
        (pos.total == 1 || (direction == ImageDirection.LEFT && pos.current == pos.total) ||
            (direction != ImageDirection.LEFT && pos.current == 1)))
}

internal fun swipeImage(service: AccessibilityService, gestureTool: GestureApi,
                        page: AccessibilityNodeInfo, viewport: Rect, direction: ImageDirection): GestureStatus? {
    val coordinates = gestureTool.coordinates() ?: return null
    val paging = if (direction == ImageDirection.LEFT) HorizontalPagingDirection.LEFT else HorizontalPagingDirection.RIGHT
    val request = GestureIntentRequest(UUID.randomUUID().toString(),
        GestureIntent.HorizontalPagingSwipe(ScreenRect(viewport.left, viewport.top, viewport.right, viewport.bottom), paging),
        GestureExecutionContext(coordinates), "dynamic-horizontal")
    return gestureTool.submitDirect(service, page, request)
}

internal fun ReadingSurface.imageCommentTarget(
    phase: ReadingKind?, wanted: Boolean, attempted: Boolean
): Rect? = commentControl.takeIf { phase == ReadingKind.IMAGE && wanted && !attempted }
