package com.freedom.adapters.social.momo

import android.graphics.Rect
import android.text.Spanned
import android.text.style.ClickableSpan
import com.freedom.core.accessibility.api.ScreenRect
import java.security.MessageDigest
import android.view.accessibility.AccessibilityNodeInfo
import java.util.ArrayDeque
import java.util.Locale

/**
 * Selects only a visible Momo card whose accessibility tree has a recognizable
 * social-card structure. Live rooms, advertisements and unknown card types are
 * rejected conservatively. The caller owns and must recycle SelectionResult.node.
 */
object MomoDynamicCardSelector {

    data class SelectionResult(
        val node: AccessibilityNodeInfo?,
        val inspectedCardCount: Int,
        val skippedLiveStreamCount: Int,
        val skippedAdvertisementCount: Int,
        val skippedUnknownCount: Int,
        val reason: String,
        val safeBounds: ScreenRect? = null,
        val targetFingerprint: String = ""
    )

    private data class CardContentInspection(
        val isLiveStream: Boolean,
        val isAdvertisement: Boolean,
        val hasKnownNormalStructure: Boolean,
        val safeBounds: ScreenRect? = null,
        val targetFingerprint: String = ""
    )

    private val liveRoomMarkers = listOf(
        "正在直播",
        "直播中",
        "直播间",
        "进入直播间",
        "直播回放",
        "主播开播",
        "开播中"
    )

    // These are positive UI signals observed on normal Momo social cards.
    // A generic text/image payload alone is not enough to authorize a click.
    private val socialActionMarkers = listOf(
        "打招呼",
        "评论",
        "点赞",
        "回复",
        "分享",
        "查看全文",
        "展开全文",
        "私信"
    )

    private val genericTextMarkers = setOf(
        "打招呼", "评论", "点赞", "赞", "回复", "分享", "查看全文", "展开全文",
        "私信", "更多", "收起", "展开", "全部", "图片", "视频", "动态"
    )

    private const val MAX_CONTENT_NODES_PER_CARD = 180
    private const val MAX_FEED_MARKER_NODES = 700

    /** Returns an owned node copy; the caller must recycle [SelectionResult.node]. */
    fun select(
        scrollNode: AccessibilityNodeInfo,
        minWidthPx: Int,
        minHeightPx: Int
    ): SelectionResult {
        val listBounds = Rect()
        runCatching { scrollNode.getBoundsInScreen(listBounds) }
        if (listBounds.isEmpty) {
            return SelectionResult(null, 0, 0, 0, 0, "动态列表边界不可用")
        }

        // Some app versions expose a small ad badge as a sibling of the clickable
        // card container. Collect visible ad-label bounds from the list as a second
        // independent signal, then associate only labels geometrically inside a card.
        val adBadgeBounds = collectAdvertisementBadgeBounds(scrollNode, listBounds)

        val childCount = runCatching { scrollNode.childCount }.getOrDefault(0)
        var inspected = 0
        var skippedLive = 0
        var skippedAds = 0
        var skippedUnknown = 0
        var bestNode: AccessibilityNodeInfo? = null
        var bestTop = Int.MAX_VALUE
        var bestArea = 0L
        var bestSafeBounds: ScreenRect? = null
        var bestFingerprint = ""

        for (index in 0 until childCount) {
            val child = runCatching { scrollNode.getChild(index) }.getOrNull() ?: continue
            try {
                val visible = runCatching { child.isVisibleToUser }.getOrDefault(false)
                val clickable = runCatching { child.isClickable }.getOrDefault(false)
                val enabled = runCatching { child.isEnabled }.getOrDefault(false)
                val editable = runCatching { child.isEditable }.getOrDefault(false)
                if (!visible || !clickable || !enabled || editable) continue

                val bounds = Rect()
                runCatching { child.getBoundsInScreen(bounds) }
                if (bounds.isEmpty || bounds.width() < minWidthPx || bounds.height() < minHeightPx) continue
                if (!listBounds.contains(bounds)) continue

                inspected++
                val content = inspectCardContent(child, index)
                if (content.isLiveStream) {
                    skippedLive++
                    continue
                }

                val hasNearbyAdBadge = adBadgeBounds.any { badge ->
                    val expandedCard = Rect(bounds).apply { inset(-12, -12) }
                    Rect.intersects(expandedCard, badge)
                }
                if (content.isAdvertisement || hasNearbyAdBadge) {
                    skippedAds++
                    continue
                }

                if (!content.hasKnownNormalStructure || content.safeBounds == null ||
                    content.targetFingerprint.isBlank()) {
                    skippedUnknown++
                    continue
                }

                val area = bounds.width().toLong() * bounds.height().toLong()
                if (bounds.top < bestTop || (bounds.top == bestTop && area > bestArea)) {
                    runCatching { bestNode?.recycle() }
                    bestNode = AccessibilityNodeInfo.obtain(child)
                    bestTop = bounds.top
                    bestArea = area
                    bestSafeBounds = content.safeBounds
                    bestFingerprint = content.targetFingerprint
                }
            } finally {
                runCatching { child.recycle() }
            }
        }

        val reason = when {
            bestNode != null -> "已找到普通候选及独立复核的正文安全区域；未命中原广告或直播标记"
            inspected == 0 -> "列表中没有满足尺寸、可见性和可点击条件的完整卡片"
            skippedAds + skippedLive + skippedUnknown == inspected ->
                "所有候选均为广告、直播或无法确认类型的卡片，已全部跳过"
            else -> "没有候选同时满足普通社交卡片结构和安全点击条件，未执行点击"
        }

        return SelectionResult(
            node = bestNode,
            inspectedCardCount = inspected,
            skippedLiveStreamCount = skippedLive,
            skippedAdvertisementCount = skippedAds,
            skippedUnknownCount = skippedUnknown,
            reason = reason,
            safeBounds = bestSafeBounds,
            targetFingerprint = bestFingerprint
        )
    }

    /** Snapshot-local facts, never retained Android handles. Text is hashed, not logged. */
    internal data class CardNodeFact(
        val path: List<Int>,
        val kind: String,
        val bounds: ScreenRect,
        val visible: Boolean = true,
        val enabled: Boolean = true,
        val clickable: Boolean = false,
        val otherInteraction: Boolean = false,
        val childCount: Int = 0,
        val bodyText: Boolean = false
    )

    private fun ScreenRect.contains(other: ScreenRect): Boolean =
        !isEmpty && !other.isEmpty && left <= other.left && top <= other.top &&
            right >= other.right && bottom >= other.bottom

    private fun CardNodeFact.isDescendantOf(parent: CardNodeFact): Boolean =
        path.size > parent.path.size && path.take(parent.path.size) == parent.path

    private fun subtract(rect: ScreenRect, blocker: ScreenRect): List<ScreenRect> {
        val left = maxOf(rect.left, blocker.left)
        val top = maxOf(rect.top, blocker.top)
        val right = minOf(rect.right, blocker.right)
        val bottom = minOf(rect.bottom, blocker.bottom)
        if (left >= right || top >= bottom) return listOf(rect)
        return listOf(
            ScreenRect(rect.left, rect.top, rect.right, top),
            ScreenRect(rect.left, bottom, rect.right, rect.bottom),
            ScreenRect(rect.left, top, left, bottom),
            ScreenRect(right, top, rect.right, bottom)
        ).filterNot { it.isEmpty }
    }

    /**
     * This is a tap-target contract, not a new ad/live/card classifier. The observed normal
     * social row contains a sibling author header, content group and interaction row. Only the
     * wide, labeled, clickable first body leaf is admitted; no whitespace/media-only fallback.
     * Other descendants, including unlabelled interactive controls, cannot become tap targets.
     */
    internal fun safeBodyBounds(facts: List<CardNodeFact>, complete: Boolean): ScreenRect? {
        if (!complete) return null
        val root = facts.singleOrNull { it.path.isEmpty() } ?: return null
        if (!root.visible || !root.enabled || !root.clickable || root.bounds.isEmpty) return null
        val visible = facts.filter { it.visible && !it.bounds.isEmpty }
        fun children(parent: CardNodeFact) = visible.filter {
            it.path.size == parent.path.size + 1 && it.isDescendantOf(parent)
        }.sortedBy { it.path.last() }
        fun wide(node: CardNodeFact) = node.bounds.width >= root.bounds.width * .65f
        fun authorHeader(node: CardNodeFact): Boolean {
            if (node.kind != "ViewGroup" || !wide(node)) return false
            val descendants = visible.filter { it.isDescendantOf(node) }
            val avatars = descendants.filter { it.kind == "ImageView" && it.bounds.width > 0 }
            return descendants.any { it.kind == "TextView" && it.clickable } &&
                avatars.any { image -> descendants.any { owner ->
                    owner.clickable && image.isDescendantOf(owner) && owner.bounds.contains(image.bounds)
                } || image.clickable }
        }
        fun interactionRow(node: CardNodeFact): Boolean =
            node.kind == "ViewGroup" && wide(node) && visible.any { shell ->
                (shell == node || shell.isDescendantOf(node)) &&
                    children(shell).count { it.clickable && it.enabled } >= 3
            }
        val bodies = visible.filter { parent ->
            parent.kind == "ViewGroup" && wide(parent) && root.bounds.contains(parent.bounds)
        }.flatMap { shell ->
            val siblings = children(shell)
            siblings.mapNotNull { body ->
                if (body.kind != "ViewGroup" || !wide(body) ||
                    siblings.none { it.bounds.bottom <= body.bounds.top && authorHeader(it) } ||
                    siblings.none { it.bounds.top >= body.bounds.bottom && interactionRow(it) }
                ) return@mapNotNull null
                children(body).firstOrNull()?.takeIf {
                    it.path.last() == 0 && it.kind in setOf("View", "TextView") &&
                        it.clickable && it.enabled && !it.otherInteraction &&
                        it.bodyText && it.childCount == 0 && wide(it) &&
                        body.bounds.contains(it.bounds) && root.bounds.contains(it.bounds)
                }
            }
        }.distinctBy { it.path }
        val body = bodies.singleOrNull() ?: return null
        // Subtract every other visible non-ancestor node, not just named controls.
        // Ancestors only define the containing card/body; siblings and overlays may intercept.
        var regions = listOf(body.bounds)
        for (blocker in visible) {
            if (blocker.path == body.path || body.isDescendantOf(blocker)) continue
            regions = regions.flatMap { subtract(it, blocker.bounds) }
            // Bound geometric work; never fall back to the whole card.
            if (regions.size > MAX_CONTENT_NODES_PER_CARD || regions.isEmpty()) return null
        }
        return regions.filter { it.width > 1 && it.height > 1 }
            .maxByOrNull { it.width.toLong() * it.height.toLong() }
    }

    private fun inspectCardContent(card: AccessibilityNodeInfo, cardIndex: Int): CardContentInspection {
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, List<Int>>>()
        queue.add(AccessibilityNodeInfo.obtain(card) to emptyList())
        val facts = ArrayList<CardNodeFact>()
        val digest = MessageDigest.getInstance("SHA-256")
        val deadline = System.nanoTime() + 350_000_000L
        var visited = 0
        var complete = true
        var hasVisibleContentText = false
        var hasVisibleMedia = false
        var hasSocialAction = false
        var isLiveStream = false
        var isAdvertisement = false
        val cardWindow = card.windowId
        val cardPackage = card.packageName?.toString()
        try {
            while (queue.isNotEmpty() && visited < MAX_CONTENT_NODES_PER_CARD &&
                System.nanoTime() < deadline) {
                val (node, path) = queue.removeFirst()
                visited++
                try {
                    if (node.windowId != cardWindow || node.packageName?.toString() != cardPackage) {
                        complete = false
                        break
                    }
                    val bounds = Rect()
                    node.getBoundsInScreen(bounds)
                    val visible = node.isVisibleToUser
                    val textValue = node.text
                    val text = textValue?.toString().orEmpty()
                    val description = node.contentDescription?.toString().orEmpty()
                    val kind = node.className?.toString().orEmpty().substringAfterLast('.')
                    val childCount = node.childCount
                    val hasSpans = textValue is Spanned &&
                        textValue.getSpans(0, textValue.length, ClickableSpan::class.java).isNotEmpty()
                    val otherInteraction = node.isEditable || node.isLongClickable ||
                        node.isContextClickable || node.isCheckable || node.isScrollable || hasSpans
                    val bodyLabel = sequenceOf(text, description).any { value ->
                        isMeaningfulCardText(value) && !isSocialActionText(value) &&
                            value.trim() !in setOf("看直播", "去聊天室", "地点", "定位", "关注", "加入")
                    }
                    val fact = CardNodeFact(path, kind,
                        ScreenRect(bounds.left, bounds.top, bounds.right, bounds.bottom),
                        visible, node.isEnabled, node.isClickable, otherInteraction, childCount, bodyLabel)
                    facts += fact
                    // The value is used only to reject stale geometry/content at real dispatch.
                    digest.update((fact.toString() + "\u0000" + node.viewIdResourceName.orEmpty() +
                        "\u0000" + text + "\u0000" + description + "\u0001").toByteArray(Charsets.UTF_8))
                    if (visible) {
                        isAdvertisement = isAdvertisement || containsAdvertisementMarker(text) ||
                            containsAdvertisementMarker(description)
                        isLiveStream = isLiveStream || containsLiveRoomMarker(text) ||
                            containsLiveRoomMarker(description)
                        hasSocialAction = hasSocialAction || isSocialActionText(text) ||
                            isSocialActionText(description)
                        hasVisibleContentText = hasVisibleContentText || isMeaningfulCardText(text) ||
                            isMeaningfulCardText(description)
                        hasVisibleMedia = hasVisibleMedia || isVisibleMediaNode(kind, node)
                    }
                    if (isAdvertisement || isLiveStream) break
                    for (index in 0 until childCount) {
                        if (visited + queue.size >= MAX_CONTENT_NODES_PER_CARD ||
                            System.nanoTime() >= deadline) {
                            complete = false
                            break
                        }
                        val child = node.getChild(index)
                        if (child == null) { complete = false; continue }
                        queue.add(child to (path + index))
                    }
                } finally {
                    runCatching { node.recycle() }
                }
            }
        } catch (_: Exception) {
            complete = false
        } finally {
            if (queue.isNotEmpty()) complete = false
            while (queue.isNotEmpty()) runCatching { queue.removeFirst().first.recycle() }
        }
        val normal = hasSocialAction && (hasVisibleContentText || hasVisibleMedia)
        val safe = if (normal && !isAdvertisement && !isLiveStream) safeBodyBounds(facts, complete) else null
        val fingerprint = if (safe == null) "" else cardIndex.toString() + ":" +
            digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return CardContentInspection(isLiveStream, isAdvertisement, normal, safe, fingerprint)
    }

    private fun collectAdvertisementBadgeBounds(
        scrollNode: AccessibilityNodeInfo,
        listBounds: Rect
    ): List<Rect> {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(AccessibilityNodeInfo.obtain(scrollNode))
        val badges = ArrayList<Rect>()
        var visited = 0

        try {
            while (queue.isNotEmpty() && visited < MAX_FEED_MARKER_NODES) {
                val node = queue.removeFirst()
                visited++
                try {
                    if (runCatching { node.isVisibleToUser }.getOrDefault(false)) {
                        val text = runCatching { node.text?.toString().orEmpty() }.getOrDefault("")
                        val description = runCatching {
                            node.contentDescription?.toString().orEmpty()
                        }.getOrDefault("")
                        if (containsAdvertisementMarker(text) || containsAdvertisementMarker(description)) {
                            val bounds = Rect()
                            runCatching { node.getBoundsInScreen(bounds) }
                            val smallBadge = !bounds.isEmpty &&
                                bounds.width() <= (listBounds.width() * 0.78f).toInt() &&
                                bounds.height() <= (listBounds.height() * 0.34f).toInt() &&
                                Rect.intersects(listBounds, bounds)
                            if (smallBadge) badges.add(bounds)
                        }
                    }

                    val childCount = runCatching { node.childCount }.getOrDefault(0)
                    for (index in 0 until childCount) {
                        if (visited + queue.size >= MAX_FEED_MARKER_NODES) break
                        val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
                        queue.add(child)
                    }
                } finally {
                    runCatching { node.recycle() }
                }
            }
        } finally {
            while (queue.isNotEmpty()) {
                runCatching { queue.removeFirst().recycle() }
            }
        }
        return badges
    }

    private fun isSocialActionText(rawValue: String): Boolean {
        val value = rawValue.lowercase(Locale.ROOT).replace(Regex("\\s+"), "").trim()
        if (value.isBlank()) return false
        return socialActionMarkers.any { value.contains(it.lowercase(Locale.ROOT)) }
    }

    private fun isMeaningfulCardText(rawValue: String): Boolean {
        val value = rawValue.trim()
        if (value.length < 2) return false
        val compact = value.lowercase(Locale.ROOT).replace(Regex("\\s+"), "")
        if (compact.isBlank() || compact.all { it.isDigit() }) return false
        if (genericTextMarkers.any { compact == it.lowercase(Locale.ROOT) }) return false
        if (containsAdvertisementMarker(value) || containsLiveRoomMarker(value)) return false
        return true
    }

    private fun isVisibleMediaNode(className: String, node: AccessibilityNodeInfo): Boolean {
        val simpleName = className.substringAfterLast('.')
        if (simpleName != "ImageView" && simpleName != "SurfaceView" && simpleName != "TextureView") {
            return false
        }
        val bounds = Rect()
        runCatching { node.getBoundsInScreen(bounds) }
        return !bounds.isEmpty
    }

    private fun containsAdvertisementMarker(rawValue: String): Boolean {
        val value = rawValue.lowercase(Locale.ROOT).trim()
        if (value.isBlank()) return false
        val compact = value.replace(Regex("\\s+"), "")
        val chineseMarkers = listOf(
            "广告", "推广", "赞助", "商业合作", "品牌合作", "广告推广", "推广内容", "广告位"
        )
        if (chineseMarkers.any { compact.contains(it) }) return true
        return Regex("\\b(ad|ads|advertisement|sponsored|promoted)\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(value)
    }

    private fun containsLiveRoomMarker(rawValue: String): Boolean {
        val value = rawValue.lowercase(Locale.ROOT).trim()
        if (value.isBlank()) return false

        val compact = value.replace(Regex("\\s+"), "")
        if (liveRoomMarkers.any { compact.contains(it.lowercase(Locale.ROOT)) }) return true

        // Catch standalone badges such as "直播" or "LIVE" without rejecting
        // ordinary post text that merely discusses livestreaming in general.
        if (compact == "直播" || compact == "live" || compact == "livenow" || compact == "livestream") {
            return true
        }
        val spacedEnglish = value.replace(Regex("\\s+"), " ")
        return spacedEnglish == "live room" || spacedEnglish == "live now" ||
            spacedEnglish == "live stream"
    }
}
