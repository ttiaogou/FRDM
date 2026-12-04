package com.freedom.adapters.social.momo

import android.graphics.Rect
import android.text.Spanned
import android.text.style.ClickableSpan
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.core.accessibility.api.ScreenRect
import java.security.MessageDigest
import java.util.ArrayDeque

/**
 * Positive ordinary-dynamic structure only. Other card types have no classification here.
 * Geometry is a separate contract: the visible card minus independent interactions.
 * The caller owns and must recycle SelectionResult.node.
 */
object MomoDynamicCardSelector {

    data class SelectionResult(
        val node: AccessibilityNodeInfo?,
        val inspectedCardCount: Int,
        val unconfirmedCount: Int,
        val incompleteCount: Int,
        val noSafeRegionCount: Int,
        val reason: String,
        val safeBounds: ScreenRect? = null,
        val targetFingerprint: String = "",
        val scanIncomplete: Boolean = false
    )

    private data class CardContentInspection(
        val complete: Boolean,
        val ordinaryConfirmed: Boolean,
        val safeBounds: ScreenRect? = null,
        val targetFingerprint: String = ""
    )

    private const val MAX_CONTENT_NODES_PER_CARD = 180

    /** Returns an owned node copy; the caller must recycle [SelectionResult.node]. */
    fun select(
        scrollNode: AccessibilityNodeInfo,
        minWidthPx: Int,
        minHeightPx: Int
    ): SelectionResult {
        val listBounds = Rect()
        runCatching { scrollNode.getBoundsInScreen(listBounds) }
        if (listBounds.isEmpty) return SelectionResult(null, 0, 0, 0, 0, "动态列表边界不可用",
            scanIncomplete = true)
        var scanIncomplete = false
        val childCount = runCatching { scrollNode.childCount }.getOrElse {
            scanIncomplete = true
            0
        }
        var inspected = 0
        var unconfirmed = 0
        var incomplete = 0
        var noSafeRegion = 0
        var bestNode: AccessibilityNodeInfo? = null
        var bestTop = Int.MAX_VALUE
        var bestArea = 0L
        var bestSafeBounds: ScreenRect? = null
        var bestFingerprint = ""

        for (index in 0 until childCount) {
            val child = runCatching { scrollNode.getChild(index) }.getOrNull() ?: run {
                scanIncomplete = true
                null
            }
            if (child == null) continue
            try {
                if (!child.isVisibleToUser || !child.isClickable || !child.isEnabled || child.isEditable ||
                    child.windowId != scrollNode.windowId || child.packageName?.toString() != scrollNode.packageName?.toString()
                ) continue
                val bounds = Rect()
                child.getBoundsInScreen(bounds)
                if (bounds.isEmpty || bounds.width() < minWidthPx || bounds.height() < minHeightPx) continue
                if (!listBounds.contains(bounds)) continue

                inspected++
                val content = inspectCardContent(child, index)
                when {
                    !content.complete -> { incomplete++; continue }
                    !content.ordinaryConfirmed -> { unconfirmed++; continue }
                    content.safeBounds == null || content.targetFingerprint.isBlank() -> { noSafeRegion++; continue }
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
            bestNode != null -> "已正向确认普通动态及扣除独立交互后的安全区域"
            inspected == 0 -> "没有满足原尺寸及可见性条件的候选"
            else -> "当前没有具备普通动态正向证据及有效安全区域的候选"
        }
        return SelectionResult(bestNode, inspected, unconfirmed, incomplete, noSafeRegion,
            reason, bestSafeBounds, bestFingerprint, scanIncomplete)
    }

    /** Snapshot-local facts, never retained Android handles. */
    internal data class CardNodeFact(
        val path: List<Int>,
        val kind: String,
        val bounds: ScreenRect,
        val visible: Boolean = true,
        val enabled: Boolean = true,
        val clickable: Boolean = false,
        val otherInteraction: Boolean = false,
        val childCount: Int = 0
    )

    private data class OrdinaryStructure(val root: CardNodeFact, val shell: CardNodeFact, val interactionGroup: CardNodeFact)

    private fun children(facts: List<CardNodeFact>, parent: CardNodeFact): List<CardNodeFact> =
        facts.filter { it.path.size == parent.path.size + 1 && it.path.dropLast(1) == parent.path }

    private fun CardNodeFact.isDescendantOf(parent: CardNodeFact): Boolean =
        path.size > parent.path.size && path.take(parent.path.size) == parent.path

    /** Only positive ordinary-card evidence. The footer's shape survives missing text and clipping. */
    private fun ordinaryStructure(facts: List<CardNodeFact>, complete: Boolean): OrdinaryStructure? {
        if (!complete) return null
        val root = facts.singleOrNull { it.path.isEmpty() } ?: return null
        if (root.kind != "FrameLayout" || !root.visible || !root.enabled || !root.clickable || root.bounds.isEmpty) return null
        val shells = children(facts, root).filter { it.kind == "FrameLayout" && !it.clickable }
            .flatMap { children(facts, it).filter { node -> node.kind == "ViewGroup" && !node.clickable } }
        val matches = shells.flatMap { shell ->
            val groups = children(facts, shell).filter { it.kind == "ViewGroup" && !it.clickable }
            groups.flatMap { group ->
                if (groups.count { it != group } < 2) emptyList() else
                    children(facts, group).filter { it.kind == "FrameLayout" && !it.clickable }.mapNotNull { bar ->
                        val actions = children(facts, bar).filter { it.clickable && it.enabled }
                        val labeled = actions.count { slot ->
                            slot.kind == "ViewGroup" && children(facts, slot).let { items ->
                                items.any { it.kind == "ImageView" } && items.any { it.kind == "TextView" }
                            }
                        }
                        val framed = actions.count { slot ->
                            slot.kind == "FrameLayout" && facts.any { it.kind == "ImageView" && it.isDescendantOf(slot) }
                        }
                        if (labeled >= 2 && framed >= 2) OrdinaryStructure(root, shell, group) else null
                    }
            }
        }
        return matches.singleOrNull()
    }

    internal fun isOrdinaryDynamic(facts: List<CardNodeFact>, complete: Boolean): Boolean =
        ordinaryStructure(facts, complete) != null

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

    /** A media entry belongs to the ordinary card's body, not merely to an ImageView.
     * The observed layout has a separate author branch, content branch and action bar;
     * the content grid contains passive rows and clickable tiles with a full-tile poster.
     * The poster may open an image or video; no media-type or text classification is needed.
     * Unknown structures stay subject to the existing independent-interaction subtraction.
     */
    private fun confirmedMediaEntries(facts: List<CardNodeFact>, structure: OrdinaryStructure): Set<CardNodeFact> {
        fun CardNodeFact.passiveGroup() = kind == "ViewGroup" && enabled && !clickable && !otherInteraction
        fun ScreenRect.contains(other: ScreenRect) = !isEmpty && !other.isEmpty &&
            left <= other.left && top <= other.top && right >= other.right && bottom >= other.bottom
        val groups = children(facts, structure.shell).filter { it.passiveGroup() }
        val author = groups.singleOrNull { group ->
            val parts = children(facts, group)
            parts.any { avatar -> avatar.kind == "FrameLayout" && avatar.clickable &&
                children(facts, avatar).any { it.kind == "ImageView" } } &&
                parts.any { identity -> identity.kind == "ViewGroup" &&
                    facts.any { it.kind == "TextView" && it.clickable && it.isDescendantOf(identity) } }
        } ?: return emptySet()
        // Relative branch order, not a fixed child index; clipped header/footer facts can
        // still establish ownership, but only visible and contained tiles can be admitted.
        val body = groups.filter { group -> group.path.last() > author.path.last() &&
            group.path.last() < structure.interactionGroup.path.last() }
        return buildSet {
            for (content in body) {
                for (grid in children(facts, content).filter { it.passiveGroup() }) {
                    val rows = children(facts, grid)
                    if (rows.isEmpty() || rows.any { !it.passiveGroup() }) continue
                    for (row in rows) {
                        for (tile in children(facts, row)) {
                            if (tile.kind != "FrameLayout" || !tile.visible || !tile.enabled ||
                                !tile.clickable || tile.otherInteraction ||
                                !structure.root.bounds.contains(tile.bounds) || !content.bounds.contains(tile.bounds) ||
                                !grid.bounds.contains(tile.bounds) || !row.bounds.contains(tile.bounds)) continue
                            val poster = children(facts, tile).singleOrNull { image ->
                                image.kind == "ImageView" && image.visible && image.enabled &&
                                    !image.clickable && !image.otherInteraction && image.childCount == 0 &&
                                    image.bounds == tile.bounds
                            } ?: continue
                            // Only the proven tile is exempt, never all descendants. An independent
                            // overlay inside the tile still subtracts its own area below.
                            if (children(facts, tile).any { it != poster && !it.clickable && !it.otherInteraction }) continue
                            add(tile)
                        }
                    }
                }
            }
        }
    }

    /** Card-sized entry minus independent non-browse interactions. */
    internal fun safeCardRegions(facts: List<CardNodeFact>, complete: Boolean): List<ScreenRect> {
        val structure = ordinaryStructure(facts, complete) ?: return emptyList()
        // In the observed ordinary layout a bare content View is itself an ordinary entry,
        // not a separate author/action control. No text, width, first-index or leaf constraint.
        // If there are several possible entry surfaces, do not guess their meaning; subtract
        // their independent clickable regions while leaving the remainder of the card usable.
        val entrySurfaces = children(facts, structure.shell)
            .filter { it.kind == "ViewGroup" && it != structure.interactionGroup && !it.clickable }
            .flatMap { group -> children(facts, group).filter { it.kind == "View" && it.clickable && !it.otherInteraction } }
        val ordinaryEntry = entrySurfaces.singleOrNull()
        val mediaEntries = confirmedMediaEntries(facts, structure)
        var regions = listOf(structure.root.bounds)
        for (blocker in facts) {
            if (blocker.path.isEmpty() || !blocker.visible || blocker.bounds.isEmpty ||
                (!blocker.clickable && !blocker.otherInteraction) || blocker == ordinaryEntry || blocker in mediaEntries) continue
            // An independently interactive descendant, even if disabled or unnamed, is not
            // part of the ordinary entry region. Non-interactive layout/content is retained.
            regions = regions.flatMap { subtract(it, blocker.bounds) }
            if (regions.size > MAX_CONTENT_NODES_PER_CARD || regions.isEmpty()) return emptyList()
        }
        return regions.filter { it.width > 1 && it.height > 1 }
    }

    internal fun safeCardBounds(facts: List<CardNodeFact>, complete: Boolean): ScreenRect? =
        safeCardRegions(facts, complete).maxByOrNull { it.width.toLong() * it.height.toLong() }

    private fun inspectCardContent(card: AccessibilityNodeInfo, cardIndex: Int): CardContentInspection {
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, List<Int>>>()
        queue.add(AccessibilityNodeInfo.obtain(card) to emptyList())
        val facts = ArrayList<CardNodeFact>()
        val digest = MessageDigest.getInstance("SHA-256")
        val deadline = System.nanoTime() + 350_000_000L
        var visited = 0
        var complete = true
        val cardWindow = card.windowId
        val cardPackage = card.packageName?.toString()
        try {
            while (queue.isNotEmpty() && visited < MAX_CONTENT_NODES_PER_CARD && System.nanoTime() < deadline) {
                val (node, path) = queue.removeFirst()
                visited++
                try {
                    if (node.windowId != cardWindow || node.packageName?.toString() != cardPackage) {
                        complete = false
                        break
                    }
                    val bounds = Rect()
                    node.getBoundsInScreen(bounds)
                    val textValue = node.text
                    val childCount = node.childCount
                    val hasSpans = textValue is Spanned &&
                        textValue.getSpans(0, textValue.length, ClickableSpan::class.java).isNotEmpty()
                    val actions = node.actionList.map { it.id }
                    val clickable = node.isClickable || AccessibilityNodeInfo.ACTION_CLICK in actions
                    val longClick = node.isLongClickable || AccessibilityNodeInfo.ACTION_LONG_CLICK in actions
                    // A normal content View declares both CLICK and LONG_CLICK in the real feed.
                    // The existing gesture is a single tap: a co-located long press is not a
                    // separate tap destination. Long-click-only nodes and other actions remain blocked.
                    val otherInteraction = node.isEditable || node.isContextClickable ||
                        node.isCheckable || node.isScrollable || hasSpans || (longClick && !clickable)
                    val fact = CardNodeFact(path, node.className?.toString().orEmpty().substringAfterLast('.'),
                        ScreenRect(bounds.left, bounds.top, bounds.right, bounds.bottom),
                        node.isVisibleToUser, node.isEnabled, clickable, otherInteraction, childCount)
                    facts += fact
                    // Text and description are only transient identity evidence for final dispatch;
                    // no content keyword participates in ordinary-card recognition or admission.
                    digest.update((fact.toString() + "\u0000" + node.viewIdResourceName.orEmpty() +
                        "\u0000" + textValue?.toString().orEmpty() + "\u0000" +
                        node.contentDescription?.toString().orEmpty() + "\u0001").toByteArray(Charsets.UTF_8))
                    for (index in 0 until childCount) {
                        if (visited + queue.size >= MAX_CONTENT_NODES_PER_CARD || System.nanoTime() >= deadline) {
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
        val ordinary = isOrdinaryDynamic(facts, complete)
        val safe = if (ordinary) safeCardBounds(facts, complete) else null
        val fingerprint = if (safe == null) "" else cardIndex.toString() + ":" +
            digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return CardContentInspection(complete, ordinary, safe, fingerprint)
    }
}
