package com.freedom.adapters.social.momo

import com.freedom.core.accessibility.api.ScreenRect

/** Snapshot-local structural anchors for the primary and alternate dynamic-detail paths. */
internal data class MomoDynamicDetailFingerprintSignals(
    val packageMatches: Boolean,
    val snapshotComplete: Boolean,
    val authorAvatarEntry: Boolean,
    val followAction: Boolean,
    val overflowAction: Boolean,
    val mainContentList: Boolean,
    val fixedBottomCommentAction: Boolean,
    /** Avatar, Follow and overflow must all belong to the same compact top header shell. */
    val headerControlsShareShell: Boolean,
    /** The fixed comment launcher must be a sibling/overlay outside the dynamic-content RecyclerView. */
    val commentActionOutsideContentList: Boolean,
    /** Independent of the floating comment launcher and its screen position. */
    val alternateAuthorHeaderAndContentShell: Boolean = false,
    /** Unique content list and external comment launcher in the same page shell, no header required. */
    val alternateContentAndCommentShell: Boolean = false
)

/** Structural video evidence; no Activity-only, media payload or playback-state identification. */
internal data class MomoVideoViewerFingerprintSignals(
    val packageMatches: Boolean,
    val snapshotComplete: Boolean,
    val videoActivityMatches: Boolean,
    val conflictingHome: Boolean,
    val fullScreenMedia: Boolean,
    val pairedTopTabs: Boolean,
    val topPublishEntry: Boolean
)

/** Visible immutable facts used by the existing inspector; no live node handles. */
internal data class MomoDetailStructureNode(
    val path: List<Int>,
    val kind: String,
    val bounds: ScreenRect,
    val clickable: Boolean = false,
    val text: String = ""
)

/** Ordered alternatives within each page kind. Payload and comment contents are not identity. */
internal object MomoDynamicDetailFingerprintPolicy {
    private fun MomoDetailStructureNode.isBelow(parent: MomoDetailStructureNode): Boolean =
        path.size > parent.path.size && path.take(parent.path.size) == parent.path

    private fun ScreenRect.contains(other: ScreenRect): Boolean =
        !isEmpty && !other.isEmpty && left <= other.left && top <= other.top &&
            right >= other.right && bottom >= other.bottom

    private fun children(nodes: List<MomoDetailStructureNode>, parent: MomoDetailStructureNode) =
        nodes.filter { it.path.size == parent.path.size + 1 && it.isBelow(parent) }

    /**
     * The upper name row and independent lower metadata label are the stable structure.
     * VIP/verification badges inside the upper row are not counted as separate lines.
     * Also accept the existing direct-name/direct-metadata layout.
     */
    fun hasAuthorNameRows(block: MomoDetailStructureNode, nodes: List<MomoDetailStructureNode>): Boolean {
        if (block.kind != "ViewGroup" || !block.clickable || block.bounds.isEmpty) return false
        val rows = children(nodes, block).filter { block.bounds.contains(it.bounds) }
        val metadata = rows.filter { it.kind == "TextView" && it.bounds.left == block.bounds.left }
        val pairs = metadata.flatMap { lower ->
            rows.filter { upper ->
                upper != lower && upper.bounds.left == lower.bounds.left &&
                    upper.bounds.bottom <= lower.bounds.top &&
                    when (upper.kind) {
                        "TextView" -> true
                        "ViewGroup" -> nodes.any { name ->
                            name.kind == "TextView" && name.isBelow(upper) &&
                                name.bounds.left == upper.bounds.left &&
                                upper.bounds.contains(name.bounds)
                        }
                        else -> false
                    }
            }.map { upper -> upper.path to lower.path }
        }
        return pairs.size == 1
    }

    /**
     * Identify the floating comment control from its contained icon/label branch,
     * external to the content list. The vertical position is deliberately not identity.
     * The observed recommendation panel can move it from 2112 to 1841 on a 2340px display.
     */
    fun findCommentLaunchers(
        nodes: List<MomoDetailStructureNode>, main: MomoDetailStructureNode,
        width: Int, height: Int
    ): List<MomoDetailStructureNode> {
        val display = ScreenRect(0, 0, width, height)
        return nodes.filter { candidate ->
            candidate.kind == "FrameLayout" && candidate.clickable &&
                candidate.path != main.path && !candidate.isBelow(main) && !main.isBelow(candidate) &&
                display.contains(candidate.bounds) &&
                candidate.bounds.width in (width * .18f).toInt()..(width * .38f).toInt() &&
                candidate.bounds.height in (height * .035f).toInt()..(height * .12f).toInt() &&
                candidate.bounds.right >= width * .90f &&
                children(nodes, candidate).count { row ->
                    row.kind == "ViewGroup" && candidate.bounds.contains(row.bounds) &&
                        children(nodes, row).let { items ->
                            val icon = items.singleOrNull { it.kind == "ImageView" }
                            val label = items.singleOrNull { it.kind == "TextView" && it.text == "评论" }
                            icon != null && label != null && row.bounds.contains(icon.bounds) &&
                                row.bounds.contains(label.bounds) && icon.bounds.right <= label.bounds.left &&
                                icon.bounds.top < label.bounds.bottom && label.bounds.top < icon.bounds.bottom
                        }
                } == 1
        }
    }

    /**
     * Header-independent backup: the comment launcher is a distinct direct sibling of
     * the main content wrapper under a unique full-page FrameLayout. Never match a
     * comment label inside an ordinary feed row, a nested recommendation list or a dialog.
     */
    fun sharesContentCommentShell(
        nodes: List<MomoDetailStructureNode>, main: MomoDetailStructureNode,
        launcher: MomoDetailStructureNode, width: Int, height: Int
    ): Boolean {
        if (main.kind != "RecyclerView" || launcher.kind != "FrameLayout" ||
            !launcher.clickable || main.bounds.width < width * .88f ||
            main.bounds.height < height * .55f ||
            launcher.path.isEmpty() || main.path.size < 2) return false
        val wrapper = nodes.singleOrNull { it.path == main.path.dropLast(1) } ?: return false
        val shell = nodes.singleOrNull { it.path == launcher.path.dropLast(1) } ?: return false
        return wrapper.kind == "ViewGroup" && wrapper.path.dropLast(1) == shell.path &&
            wrapper.path != launcher.path && shell.kind == "FrameLayout" &&
            shell.bounds.width >= width * .90f && shell.bounds.height >= height * .80f &&
            shell.bounds.contains(wrapper.bounds) && wrapper.bounds.contains(main.bounds) &&
            shell.bounds.contains(launcher.bounds) &&
            children(nodes, wrapper).count { it.kind == "RecyclerView" } == 1
    }

    fun matchedPath(signals: MomoDynamicDetailFingerprintSignals): String? {
        if (!signals.packageMatches || !signals.snapshotComplete) return null
        val complete = signals.authorAvatarEntry &&
            signals.followAction &&
            signals.overflowAction &&
            signals.fixedBottomCommentAction &&
            signals.mainContentList &&
            signals.headerControlsShareShell &&
            signals.commentActionOutsideContentList
        return MomoAlternativeFingerprintPolicy.firstMatch(listOf(
            MomoFingerprintPath("AUTHOR_HEADER_TRIO_AND_FIXED_BOTTOM_COMMENT", listOf(complete)),
            MomoFingerprintPath("BACK_AUTHOR_HEADER_AND_SIBLING_CONTENT_LIST",
                listOf(signals.alternateAuthorHeaderAndContentShell, signals.mainContentList)),
            MomoFingerprintPath("CONTENT_LIST_AND_EXTERNAL_COMMENT_SHELL",
                listOf(signals.mainContentList, signals.fixedBottomCommentAction,
                    signals.commentActionOutsideContentList, signals.alternateContentAndCommentShell))
        ))
    }

    fun isConfirmed(signals: MomoDynamicDetailFingerprintSignals): Boolean =
        matchedPath(signals) != null

    /** Both observed location headers retain a left return control and the page title. */
    fun locationHeaderMatches(
        childCount: Int, titlePresent: Boolean, clickableImages: Int,
        leftReturn: Boolean, rightAction: Boolean
    ): Boolean = titlePresent && leftReturn &&
        ((childCount == 3 && clickableImages == 2 && rightAction) ||
            (childCount == 2 && clickableImages == 1 && !rightAction))

    fun videoMatchedPath(signals: MomoVideoViewerFingerprintSignals): String? {
        if (!signals.packageMatches || !signals.snapshotComplete || signals.conflictingHome) return null
        // Missing or stale Activity is not identity. Require both independent
        // top-bar structures together with the unique full-screen media surface.
        if (!signals.videoActivityMatches) {
            return if (signals.fullScreenMedia && signals.pairedTopTabs && signals.topPublishEntry)
                "FULL_SCREEN_MEDIA_AND_BOTH_TOP_ANCHORS" else null
        }
        return MomoAlternativeFingerprintPolicy.firstMatch(listOf(
            MomoFingerprintPath("FULL_SCREEN_MEDIA_AND_PAIRED_TOP_TABS",
                listOf(signals.fullScreenMedia, signals.pairedTopTabs)),
            MomoFingerprintPath("FULL_SCREEN_MEDIA_AND_TOP_PUBLISH_ENTRY",
                listOf(signals.fullScreenMedia, signals.topPublishEntry))
        ))
    }
}
