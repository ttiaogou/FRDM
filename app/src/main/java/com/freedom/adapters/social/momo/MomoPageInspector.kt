package com.freedom.adapters.social.momo

import com.freedom.features.nearbybrowse.NearbyPage
import com.freedom.features.nearbybrowse.NearbyListDecision
import com.freedom.features.nearbybrowse.NearbyDynamicEndReason
import com.freedom.features.nearbybrowse.NearbyDynamicProgress
import android.content.Context
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.adapters.social.momo.DetailPageIdentityInspection
import com.freedom.adapters.social.momo.DynamicTabInspection
import com.freedom.adapters.social.momo.DynamicTabRowEvidence
import com.freedom.adapters.social.momo.FeedReadinessInspection
import com.freedom.adapters.social.momo.HomeBottomNavEvidence
import com.freedom.adapters.social.momo.PageFingerprint
import com.freedom.adapters.social.momo.TabLabelEvidence
import com.freedom.features.accountbrowse.ports.BrowseContentCount
import com.freedom.features.accountbrowse.ports.BrowseContentEvidence
import com.freedom.features.accountbrowse.ports.BrowseContentRequest
import com.freedom.features.accountbrowse.ports.BrowseContentUnavailable
import com.freedom.features.accountbrowse.ports.BrowsePageKind
import com.freedom.features.accountbrowse.ports.ImageCommentOverlay
import com.freedom.features.accountbrowse.ports.ImageIndexReadResult
import java.security.MessageDigest
import java.util.ArrayDeque

/**
 * Reads Momo page structure and returns evidence only.
 *
 * This component does not click, scroll, navigate, schedule work, or mutate the
 * account-browse state machine. The service remains responsible for deciding
 * what action to take from the inspection results.
 */
internal class MomoPageInspector(
    private val context: Context,
    private val dp: (Int) -> Int,
    private val config: Config
) {
    internal data class Config(
        val targetPackage: String,
        val homeNavLabels: Set<String>,
        val homeTabLabel: String,
        val homeNavLowerBandRatio: Float,
        val dynamicTabLabels: Set<String>,
        val dynamicTabLabel: String,
        val nearbyTabLabel: String,
        val aiTabLabel: String,
        val dynamicTabUpperBandRatio: Float,
        val dynamicTabRowToleranceDp: Int,
        val dynamicTabContentGapDp: Int,
        val pageFingerprintMaxNodes: Int,
        val fingerprintSizeBucketPx: Int,
        val minListWidthRatio: Float,
        val minListHeightRatio: Float,
        val maxNodeScanDurationMs: Long = 350L,
        val maxNodeScanDepth: Int = 32
    ) {
        init {
            require(maxNodeScanDurationMs in 1L..2_000L)
            require(maxNodeScanDepth in 1..64)
        }
    }

    private fun scanDeadlineNanos(): Long = System.nanoTime() + config.maxNodeScanDurationMs * 1_000_000L

    private data class PageNodeFact(
        val path: List<Int>,
        val ancestors: List<String>,
        val id: String,
        val className: String,
        val text: String,
        val visible: Boolean,
        val selected: Boolean,
        val clickable: Boolean,
        val scrollable: Boolean,
        val bounds: Rect,
        val rowIndex: Int? = null,
        val collectionRowCount: Int? = null,
        val canScrollForward: Boolean? = null
    )

    private data class PageNodeScan(
        val nodes: List<PageNodeFact>, val truncated: Boolean,
        val failure: BrowseContentUnavailable?, val visitedNodes: Int, val elapsedMs: Long
    )

    /** One bounded snapshot-local walk. Facts contain no live Android node handles. */
    private fun scanPageFacts(
        root: AccessibilityNodeInfo,
        pruneDynamicContentLists: Boolean = false,
        pruneDynamicDetailPayload: Boolean = false,
        contentRequest: BrowseContentRequest? = null,
        nearbyWindow: com.freedom.core.accessibility.api.WindowRef? = null
    ): PageNodeScan {
        val strictWindow = contentRequest?.window ?: nearbyWindow
        fun <T> read(fallback: T, operation: () -> T): T =
            if (strictWindow != null) operation() else runCatching(operation).getOrDefault(fallback)

        val queue = ArrayDeque<Triple<AccessibilityNodeInfo, List<Int>, List<String>>>()
        queue.add(Triple(AccessibilityNodeInfo.obtain(root), emptyList(), emptyList()))
        val facts = ArrayList<PageNodeFact>()
        val started = System.nanoTime()
        // Content observation owns its limits. Fingerprint configuration remains unchanged.
        val maxNodes = if (contentRequest == null) config.pageFingerprintMaxNodes else CONTENT_MAX_NODES
        val maxDepth = if (contentRequest == null) config.maxNodeScanDepth else CONTENT_MAX_DEPTH
        val deadline = if (contentRequest == null) scanDeadlineNanos() else started + CONTENT_MAX_DURATION_NS
        var failure: BrowseContentUnavailable? = null
        var visited = 0
        var truncated = false
        try {
            while (queue.isNotEmpty() && visited < maxNodes &&
                System.nanoTime() < deadline
            ) {
                val (node, path, ancestors) = queue.removeFirst()
                visited++
                try {
                    if (strictWindow != null) {
                        val nodeFailure = when {
                            node.windowId != strictWindow.windowId && path.isEmpty() ->
                                BrowseContentUnavailable.WINDOW_CHANGED
                            node.windowId != strictWindow.windowId ||
                                node.packageName?.toString() != strictWindow.packageName ->
                                BrowseContentUnavailable.FOREIGN_NODE
                            else -> null
                        }
                        if (nodeFailure != null) {
                            failure = failure ?: nodeFailure
                            truncated = true
                            if (path.isEmpty()) break
                            // A foreign child is not a changed active window. Never retain
                            // its payload, but continue collecting independent siblings.
                            continue
                        }
                    }
                    val rawId = read("") { node.viewIdResourceName.orEmpty() }
                    val contentId = strictWindow?.let { window ->
                        rawId.takeIf { it.startsWith("${window.packageName}:id/") }
                            ?.substringAfterLast('/').orEmpty()
                    }
                    val id = contentId ?: rawId.substringAfterLast('/').substringAfterLast(':')
                    val className = if (nearbyWindow != null)
                        read("") { node.className?.toString().orEmpty().substringAfterLast('.') }
                    else runCatching { node.className?.toString().orEmpty().substringAfterLast('.') }
                        .getOrDefault("")
                    val bounds = Rect()
                    if (strictWindow != null) node.getBoundsInScreen(bounds)
                    else runCatching { node.getBoundsInScreen(bounds) }
                    facts += PageNodeFact(
                        path = path,
                        ancestors = ancestors,
                        id = id,
                        className = className,
                        text = if (nearbyWindow == null)
                            read("") { node.text?.toString()?.trim().orEmpty() }
                        else nearbyNodeLabel(id, className,
                            "pagertabcontent" in ancestors && "view_root" in ancestors,
                            insidePersonalPager = "root_layout" in ancestors && "pagertabcontent" in ancestors) {
                            read("") { node.text?.toString()?.trim().orEmpty() }
                        },
                        visible = read(false) { node.isVisibleToUser } &&
                            bounds.width() > 0 && bounds.height() > 0,
                        selected = runCatching { node.isSelected || node.isChecked }.getOrDefault(false),
                        clickable = read(false) { node.isClickable && node.isEnabled },
                        scrollable = read(false) { node.isScrollable },
                        bounds = Rect(bounds),
                        rowIndex = if (nearbyWindow != null && className == "FrameLayout" &&
                            "pagertabcontent" in ancestors) node.collectionItemInfo?.rowIndex?.takeIf { it >= 0 } else null,
                        collectionRowCount = if (nearbyWindow != null && className == "RecyclerView")
                            node.collectionInfo?.rowCount?.takeIf { it >= 0 } else null,
                        // Use the existing guarded boolean-only action capability projection.
                        canScrollForward = if (nearbyWindow != null && className == "RecyclerView") {
                            val listNode = node
                            val scrollCapabilities = runCatching {
                                listNode.actionList.let { actions ->
                                    Pair(
                                        actions.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD },
                                        actions.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD }
                                    )
                                }
                            }.getOrNull()
                            requireNotNull(scrollCapabilities).first
                        } else null
                    )
                    // The hidden, collapsed image comment sheet is not reading content.
                    // Keep its own fact, skip only its proven empty hidden subtree.
                    if (contentRequest?.pageKind == BrowsePageKind.IMAGE_VIEWER &&
                        id in setOf("comment_layout", "list_view_feed_comment") &&
                        !facts.last().visible && bounds.isEmpty
                    ) continue
                    if (nearbyWindow != null && !facts.last().visible && path.isNotEmpty()) continue
                    val childCount = read(0) { node.childCount }
                    val isDynamicFeedList = pruneDynamicContentLists && className == "RecyclerView" &&
                        ancestors.contains("pagertabcontent") && bounds.width() >=
                        context.resources.displayMetrics.widthPixels * config.minListWidthRatio &&
                        bounds.height() >= context.resources.displayMetrics.heightPixels * config.minListHeightRatio
                    val isDynamicDetailList = pruneDynamicDetailPayload && className == "RecyclerView" &&
                        bounds.width() >= context.resources.displayMetrics.widthPixels * 0.88f &&
                        bounds.height() >= context.resources.displayMetrics.heightPixels * 0.55f &&
                        bounds.top < context.resources.displayMetrics.heightPixels * 0.22f
                    if (path.size >= maxDepth && childCount > 0) {
                        truncated = true
                        failure = failure ?: BrowseContentUnavailable.DEPTH_LIMIT
                    } else if (!isDynamicFeedList) {
                        // The detail's first RecyclerView child contains the post/action row in
                        // the observed layout. Later children are volatile comments and payload;
                        // do not traverse them for page identity.
                        val childRange = if (isDynamicDetailList) 0 until minOf(childCount, 1) else 0 until childCount
                        for (i in childRange) {
                            val timeExhausted = System.nanoTime() >= deadline
                            if (timeExhausted || visited + queue.size >= maxNodes) {
                                truncated = true
                                failure = failure ?: if (timeExhausted) BrowseContentUnavailable.TIME_LIMIT
                                    else BrowseContentUnavailable.NODE_LIMIT
                                break
                            }
                            val child = if (strictWindow != null) {
                                node.getChild(i)
                            } else runCatching { node.getChild(i) }.getOrNull()
                            if (child == null) {
                                if (strictWindow == null) continue
                                failure = failure ?: BrowseContentUnavailable.CHILD_UNAVAILABLE
                                truncated = true
                                continue
                            }
                            queue.add(Triple(child, path + i, ancestors + listOf(id).filter(String::isNotBlank)))
                        }
                    }
                } catch (failureFromPlatform: RuntimeException) {
                    if (strictWindow == null) throw failureFromPlatform
                    failure = failure ?: BrowseContentUnavailable.NODE_READ_FAILED
                    truncated = true
                    if (path.isEmpty()) break
                } finally {
                    runCatching { node.recycle() }
                }
            }
        } finally {
            if (queue.isNotEmpty() || System.nanoTime() >= deadline || visited >= maxNodes) {
                truncated = true
            }
            while (queue.isNotEmpty()) runCatching { queue.removeFirst().first.recycle() }
        }
        if (truncated && failure == null) {
            failure = when {
                System.nanoTime() >= deadline -> BrowseContentUnavailable.TIME_LIMIT
                visited >= maxNodes -> BrowseContentUnavailable.NODE_LIMIT
                else -> BrowseContentUnavailable.SCAN_INCOMPLETE
            }
        }
        return PageNodeScan(facts, truncated, failure, visited, (System.nanoTime() - started) / 1_000_000L)
    }

    private fun PageNodeFact.isInside(id: String): Boolean = ancestors.any { it == id }
    private fun List<Int>.isDescendantOf(ancestor: List<Int>): Boolean =
        size > ancestor.size && take(ancestor.size) == ancestor

    fun hasMomoHomePageNavigationFingerprint(root: AccessibilityNodeInfo): Boolean {
        val scan = scanPageFacts(root)
        if (scan.truncated) return false
        val nodes = scan.nodes.filter { it.visible }
        fun id(name: String) = nodes.filter { it.id == name }
        val home = id("home_page_layout").singleOrNull() ?: return false
        val appbar = id("appbar_id").singleOrNull { it.path.isDescendantOf(home.path) } ?: return false
        val tabs = id("tablayout_id").singleOrNull { it.path.isDescendantOf(appbar.path) } ?: return false
        val bottom = id("maintab_bottom_container").singleOrNull() ?: return false
        val widget = id("tabwidget").singleOrNull { it.path.isDescendantOf(bottom.path) } ?: return false
        val nearby = id("maintab_layout_nearby").singleOrNull {
            it.path.size == widget.path.size + 1 && it.path.isDescendantOf(widget.path) && it.selected
        }
        return tabs.path.isNotEmpty() && nearby != null
    }

    /**
     * Dynamic feed has independent, page-local identification routes. The top-tab route survives
     * when publish controls are transiently hidden; the publish/list/home-nav route survives when
     * a toast or new-message banner obscures the Dynamic tab label. A known different selected
     * tab is not overridden by the fallback route (that is a real navigation signal, not occlusion).
     */
    private fun dynamicFeedFingerprintPath(root: AccessibilityNodeInfo): String? {
        val scan = scanPageFacts(root, pruneDynamicContentLists = true)
        if (scan.truncated) return null
        val nodes = scan.nodes.filter { it.visible }
        fun id(name: String) = nodes.filter { it.id == name }
        val home = id("home_page_layout").singleOrNull() ?: return null
        val appbar = id("appbar_id").singleOrNull { it.path.isDescendantOf(home.path) } ?: return null
        val tabs = id("tablayout_id").singleOrNull { it.path.isDescendantOf(appbar.path) }
        val pager = id("pagertabcontent").singleOrNull { it.path.isDescendantOf(home.path) }
        val feedList = pager != null && nodes.any {
            it.className == "RecyclerView" && it.scrollable && it.path.isDescendantOf(pager.path) &&
                it.bounds.width() >= context.resources.displayMetrics.widthPixels * config.minListWidthRatio &&
                it.bounds.height() >= context.resources.displayMetrics.heightPixels * config.minListHeightRatio
        }

        val dynamicTab = tabs?.let { tabContainer ->
            nodes.singleOrNull {
                it.id == "tab_title" && it.className == "TextView" && it.text == config.dynamicTabLabel &&
                    it.path.isDescendantOf(tabContainer.path)
            }
        }
        val selectedOtherTab = tabs?.let { tabContainer ->
            nodes.any {
                it.id == "tab_title" && it.className == "TextView" && it.selected &&
                    it.text in setOf(config.nearbyTabLabel, config.aiTabLabel) &&
                    it.path.isDescendantOf(tabContainer.path)
            }
        } == true
        val topTabPath = dynamicTab?.selected == true

        val publish = id("btn_publish").singleOrNull {
            it.clickable && it.path.isDescendantOf(appbar.path)
        }
        val publishLabel = publish?.let { button ->
            nodes.any { it.id == "tv_publish" && it.className == "TextView" && it.path.isDescendantOf(button.path) }
        } == true
        val publishShell = publish != null && publishLabel &&
            publish.path.isDescendantOf(appbar.path) && appbar.path.isDescendantOf(home.path)
        val paths = buildList {
            // Primary: selected Dynamic tab plus the actual feed RecyclerView under the same Pager.
            add(MomoFingerprintPath("DYNAMIC_TAB_AND_FEED", listOf(tabs != null, topTabPath, feedList)))
            // Backup: a page-local publish control in Home's appbar. This path intentionally does
            // not also require the tab label, list visibility or bottom nav; those may be covered.
            // A positively observed Nearby/AI tab selection still vetoes this fallback.
            add(MomoFingerprintPath("HOME_APPBAR_PUBLISH_ENTRY", listOf(publishShell, !selectedOtherTab)))
        }
        return MomoAlternativeFingerprintPolicy.firstMatch(paths)
    }

    /** The observed location page has a distinct title/header and a place-information first row.
     * This is a recovery-only page, not a normal post or a general feed route. */
    fun hasLocationFeedFingerprint(root: AccessibilityNodeInfo): Boolean = inspectLocationEvidence(root) != null

    fun inspectLocationReturnSlot(root: AccessibilityNodeInfo): ScreenRect? =
        inspectLocationEvidence(root)?.returnSlot

    private data class LocationEvidence(val returnSlot: ScreenRect?)

    private fun inspectLocationEvidence(root: AccessibilityNodeInfo): LocationEvidence? {
        if (root.packageName?.toString() != config.targetPackage) return null
        val scan = scanPageFacts(root, pruneDynamicDetailPayload = true)
        if (scan.truncated) return null
        val nodes = scan.nodes.filter { it.visible }
        val width = context.resources.displayMetrics.widthPixels
        val height = context.resources.displayMetrics.heightPixels
        if (width <= 0 || height <= 0) return null
        fun children(node: PageNodeFact) = nodes.filter {
            it.path.size == node.path.size + 1 && it.path.isDescendantOf(node.path)
        }
        val title = nodes.singleOrNull { it.className == "TextView" && it.text.trim() == "地点动态" &&
            it.bounds.top < height * .10f && !it.clickable } ?: return null
        val header = nodes.singleOrNull { group ->
            group.className == "ViewGroup" && group.bounds.width() >= width * .90f &&
                children(group).let { items ->
                    MomoDynamicDetailFingerprintPolicy.locationHeaderMatches(
                        childCount = items.size,
                        titlePresent = title in items,
                        clickableImages = items.count { it.className == "ImageView" && it.clickable },
                        leftReturn = items.any { it.className == "ImageView" && it.clickable && it.bounds.right <= title.bounds.left },
                        rightAction = items.any { it.className == "ImageView" && it.clickable && it.bounds.left >= title.bounds.right }
                    )
                }
        } ?: return null
        val headerFrame = nodes.singleOrNull { it.className == "FrameLayout" &&
            children(it).contains(header) && it.bounds.width() >= width * .90f } ?: return null
        val content = nodes.singleOrNull { it.className == "ViewGroup" &&
            it.path.dropLast(1) == headerFrame.path.dropLast(1) &&
            kotlin.math.abs(it.bounds.top - headerFrame.bounds.bottom) <= height * .03f
        } ?: return null
        val list = children(content).singleOrNull { it.className == "RecyclerView" &&
            it.bounds.width() >= width * .88f && it.bounds.height() >= height * .55f
        } ?: return null
        val place = children(list).singleOrNull { it.path.last() == 0 &&
            it.className == "FrameLayout" && it.clickable && it.bounds.width() >= width * .88f
        } ?: return null
        val section = children(place).singleOrNull { it.className == "ViewGroup" } ?: return null
        val info = children(section).singleOrNull { it.path.last() == 0 && it.className == "FrameLayout" }
            ?: return null
        // Place title/address row and directional icon are distinct from an author header.
        val confirmed = children(info).any { it.className == "ImageView" } &&
            children(info).any { group ->
                group.className == "ViewGroup" && children(group).any { it.className == "TextView" && !it.clickable } &&
                    children(group).any { address ->
                        address.className == "ViewGroup" &&
                            children(address).any { it.className == "ImageView" } &&
                            children(address).any { it.className == "TextView" && !it.clickable }
                    }
            }
        if (!confirmed) return null
        val returnSlots = children(header).filter {
            it.className == "ImageView" && it.clickable && it.bounds.right <= title.bounds.left
        }
        // Keep the page fingerprint independent of whether the return slot is unique.
        return LocationEvidence(
            returnSlots.singleOrNull()?.bounds?.let { ScreenRect(it.left, it.top, it.right, it.bottom) }
        )

    }

    private data class DynamicDetailAnchors(
        val authorAvatarEntry: Boolean,
        val followAction: Boolean,
        val overflowAction: Boolean,
        val fixedBottomCommentAction: Boolean,
        val mainContentList: Boolean,
        val headerControlsShareShell: Boolean,
        val commentActionOutsideContentList: Boolean,
        val matchedPath: String?,
        val signature: String,
        val returnSlot: ScreenRect?
    ) {
        val complete: Boolean get() = matchedPath != null
    }

    /**
     * Preserve the original primary and author/list alternate routes. A third route uses
     * the unique main content list and its external comment launcher in one page shell,
     * without any top header dependency. Comment placement and author badges are not identity.
     * Post text, media count, comments, and playback state are excluded from page identity.
     */
    private fun inspectDynamicDetailAnchors(root: AccessibilityNodeInfo): Pair<DynamicDetailAnchors?, Boolean> {
        val scan = scanPageFacts(root, pruneDynamicDetailPayload = true)
        if (scan.truncated) return null to true
        val nodes = scan.nodes.filter { it.visible }
        val width = context.resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val height = context.resources.displayMetrics.heightPixels.coerceAtLeast(1)
        fun PageNodeFact.inBand(xMin: Float, xMax: Float, yMin: Float, yMax: Float): Boolean {
            val cx = bounds.centerX().toFloat() / width
            val cy = bounds.centerY().toFloat() / height
            return cx in xMin..xMax && cy in yMin..yMax
        }
        fun PageNodeFact.isDescendantOf(ancestor: PageNodeFact): Boolean =
            path.size > ancestor.path.size && path.take(ancestor.path.size) == ancestor.path
        fun PageNodeFact.containsDescendant(
            predicate: (PageNodeFact) -> Boolean
        ): Boolean = nodes.any { it.isDescendantOf(this) && predicate(it) }

        // The author avatar is a clickable profile entry containing its image node; the image itself
        // may also be clickable on the observed Momo build, so its own click flag is not identity.
        val avatarEntries = nodes.filter { container ->
            container.className in setOf("FrameLayout", "ViewGroup") && container.clickable &&
                container.inBand(.09f, .32f, .02f, .15f) &&
                container.containsDescendant { it.className == "ImageView" &&
                    container.bounds.contains(it.bounds) && it.inBand(.10f, .30f, .025f, .14f) }
        }
        // The label may switch between 关注/已关注. Identify its stable clickable slot, not its text.
        val followActions = nodes.filter {
            it.className == "TextView" && it.clickable && it.inBand(.62f, .85f, .025f, .13f)
        }
        val overflowActions = nodes.filter {
            it.className == "ImageView" && it.clickable && it.inBand(.84f, 1f, .025f, .13f)
        }

        // One compact full-width FrameLayout must own all three top controls. A username label or
        // back button is intentionally not required because neither is part of the four-point set.
        val headerShellCandidates = nodes.filter { candidate ->
            candidate.className == "FrameLayout" &&
                candidate.bounds.width() >= width * .90f &&
                candidate.bounds.height() in (height * .045f).toInt()..(height * .12f).toInt() &&
                candidate.bounds.top <= height * .08f &&
                avatarEntries.any { it.isDescendantOf(candidate) } &&
                followActions.any { it.isDescendantOf(candidate) } &&
                overflowActions.any { it.isDescendantOf(candidate) }
        }
        val headerShell = headerShellCandidates.maxByOrNull { it.path.size }
        // Nested wrapper candidates around the same header are expected. Disjoint header shells
        // are not: they make the three controls ambiguous and therefore fail closed.
        val headerShellHierarchyUnambiguous = headerShell != null && headerShellCandidates.all { candidate ->
            candidate.path.take(headerShell.path.size) == headerShell.path ||
                headerShell.path.take(candidate.path.size) == candidate.path
        }
        val authorAvatarEntry = headerShell != null &&
            avatarEntries.count { it.isDescendantOf(headerShell) } == 1
        val followAction = headerShell != null &&
            followActions.count { it.isDescendantOf(headerShell) } == 1
        val overflowAction = headerShell != null &&
            overflowActions.count { it.isDescendantOf(headerShell) } == 1
        val headerControlsShareShell = headerShellHierarchyUnambiguous &&
            authorAvatarEntry && followAction && overflowAction

        // The main dynamic content must be one unambiguous, screen-sized RecyclerView.
        val mainContentCandidates = nodes.filter {
            it.className == "RecyclerView" && it.bounds.width() >= width * .88f &&
                it.bounds.height() >= height * .55f && it.bounds.top < height * .22f
        }
        val mainContent = mainContentCandidates.singleOrNull()
        val mainContentList = mainContent != null

        fun PageNodeFact.structure() = MomoDetailStructureNode(
            path, className, ScreenRect(bounds.left, bounds.top, bounds.right, bounds.bottom),
            clickable, text
        )
        val structure = nodes.map { it.structure() }
        val mainStructure = mainContent?.structure()
        val floatingCommentCandidates = if (mainStructure == null) emptyList() else
            MomoDynamicDetailFingerprintPolicy.findCommentLaunchers(structure, mainStructure, width, height)
        val floatingCommentAction = floatingCommentCandidates.size == 1
        val commentActionOutsideContentList = floatingCommentAction && mainStructure != null
        val contentCommentShell = if (mainStructure != null && floatingCommentAction) {
            MomoDynamicDetailFingerprintPolicy.sharesContentCommentShell(
                structure, mainStructure, floatingCommentCandidates.single(), width, height
            )
        } else false

        // Device detail trees show the compact author header and main RecyclerView under
        // sibling wrappers of the same full-page shell, even after the comment launcher moves.
        // Validate the actual back slot, author name block (two text lines, not their values),
        // and at least one unambiguous right-hand action. No generic header/list-only fallback.
        val backEntries = nodes.filter {
            it.className == "ImageView" && it.clickable && it.inBand(.03f, .12f, .025f, .13f)
        }
        val authorNameBlocks = nodes.filter { candidate ->
            candidate.className == "ViewGroup" && candidate.clickable &&
                candidate.inBand(.33f, .58f, .025f, .13f) &&
                candidate.bounds.width() in (width * .25f).toInt()..(width * .55f).toInt() &&
                candidate.bounds.height() in (height * .025f).toInt()..(height * .08f).toInt() &&
                MomoDynamicDetailFingerprintPolicy.hasAuthorNameRows(candidate.structure(), structure)
        }
        val alternateHeaders = nodes.filter { candidate ->
            candidate.className == "FrameLayout" &&
                candidate.bounds.width() >= width * .90f &&
                candidate.bounds.height() in (height * .045f).toInt()..(height * .12f).toInt() &&
                candidate.bounds.top <= height * .08f &&
                backEntries.count { it.isDescendantOf(candidate) } == 1 &&
                authorNameBlocks.count { it.isDescendantOf(candidate) } == 1 &&
                followActions.count { it.isDescendantOf(candidate) } <= 1 &&
                overflowActions.count { it.isDescendantOf(candidate) } <= 1 &&
                (followActions.any { it.isDescendantOf(candidate) } ||
                    overflowActions.any { it.isDescendantOf(candidate) })
        }
        val alternateHeader = alternateHeaders.maxByOrNull { it.path.size }
        val alternateShellConfirmed = if (alternateHeader != null && mainContent != null &&
            alternateHeaders.all { it.path.take(alternateHeader.path.size) == alternateHeader.path ||
                alternateHeader.path.take(it.path.size) == it.path } &&
            kotlin.math.abs(mainContent.bounds.top - alternateHeader.bounds.bottom) <= height * .03f
        ) {
            val common = alternateHeader.path.zip(mainContent.path)
                .takeWhile { (left, right) -> left == right }.map { it.first }
            val headerDepth = alternateHeader.path.size - common.size
            val contentDepth = mainContent.path.size - common.size
            headerDepth in 1..2 && contentDepth in 1..2 &&
                nodes.any { it.path == common && it.className == "FrameLayout" &&
                    it.bounds.width() >= width * .90f && it.bounds.height() >= height * .80f }
        } else false

        val signals = MomoDynamicDetailFingerprintSignals(
            packageMatches = true,
            snapshotComplete = true,
            authorAvatarEntry = authorAvatarEntry,
            followAction = followAction,
            overflowAction = overflowAction,
            mainContentList = mainContentList,
            fixedBottomCommentAction = floatingCommentAction,
            headerControlsShareShell = headerControlsShareShell,
            commentActionOutsideContentList = commentActionOutsideContentList,
            alternateAuthorHeaderAndContentShell = alternateShellConfirmed,
            alternateContentAndCommentShell = contentCommentShell
        )
        val matchedPath = MomoDynamicDetailFingerprintPolicy.matchedPath(signals)
        val signature = if (matchedPath != null) {
            "momo-dynamic-detail-v3"
        } else {
            "momo-dynamic-detail-incomplete"
        }
        return DynamicDetailAnchors(
            authorAvatarEntry = authorAvatarEntry,
            followAction = followAction,
            overflowAction = overflowAction,
            fixedBottomCommentAction = floatingCommentAction,
            mainContentList = mainContentList,
            headerControlsShareShell = headerControlsShareShell,
            commentActionOutsideContentList = commentActionOutsideContentList,
            matchedPath = matchedPath,
            signature = signature,
            returnSlot = backEntries.singleOrNull {
                alternateHeader != null && alternateShellConfirmed && it.isDescendantOf(alternateHeader)
            }?.bounds?.let { ScreenRect(it.left, it.top, it.right, it.bottom) }
        ) to false
    }

    fun inspectHomeBottomNav(root: AccessibilityNodeInfo): HomeBottomNavEvidence? {
        val lowerBandTop = (
            context.resources.displayMetrics.heightPixels * config.homeNavLowerBandRatio
        ).toInt()
        val rowTolerance = maxOf(
            dp(config.dynamicTabRowToleranceDp),
            (context.resources.displayMetrics.heightPixels * 0.04f).toInt()
        )
        val labels = ArrayList<TabLabelEvidence>()
        val queue = ArrayDeque<Triple<AccessibilityNodeInfo, Boolean, Int>>()
        queue.add(Triple(AccessibilityNodeInfo.obtain(root), false, 0))
        val deadlineNanos = scanDeadlineNanos()
        var visited = 0
        var scanTruncated = false
        try {
            while (queue.isNotEmpty() && visited < config.pageFingerprintMaxNodes && System.nanoTime() < deadlineNanos) {
                val (node, selectedInPath, depth) = queue.removeFirst()
                visited++
                try {
                    val selected = selectedInPath || node.isSelected || node.isChecked
                    val bounds = Rect()
                    runCatching { node.getBoundsInScreen(bounds) }
                    val text = runCatching { node.text?.toString()?.trim().orEmpty() }.getOrDefault("")
                    val description = runCatching { node.contentDescription?.toString()?.trim().orEmpty() }
                        .getOrDefault("")
                    val label = when {
                        text in config.homeNavLabels -> text
                        description in config.homeNavLabels -> description
                        else -> ""
                    }
                    if (label.isNotEmpty() && node.isVisibleToUser && bounds.width() > 0 &&
                        bounds.height() > 0 && bounds.centerY() >= lowerBandTop
                    ) {
                        labels.add(TabLabelEvidence(label, Rect(bounds), selected))
                    }
                    val childCount = runCatching { node.childCount }.getOrDefault(0)
                    if (depth >= config.maxNodeScanDepth && childCount > 0) scanTruncated = true
                    else for (index in 0 until childCount) {
                        if (System.nanoTime() >= deadlineNanos) { scanTruncated = true; break }
                        if (visited + queue.size >= config.pageFingerprintMaxNodes) { scanTruncated = true; break }
                        val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
                        queue.add(Triple(child, selected, depth + 1))
                    }
                } finally {
                    runCatching { node.recycle() }
                }
            }
        } finally {
            if (queue.isNotEmpty() || System.nanoTime() >= deadlineNanos) scanTruncated = true
            while (queue.isNotEmpty()) runCatching { queue.removeFirst().first.recycle() }
        }
        if (scanTruncated) return null

        val homeLabels = labels.filter { it.label == config.homeTabLabel }
        for (home in homeLabels) {
            val peerLabels = labels.filter {
                it.label != config.homeTabLabel &&
                    kotlin.math.abs(it.bounds.centerY() - home.bounds.centerY()) <= rowTolerance
            }
            if (peerLabels.isEmpty()) continue
            val selectedLabels = (listOf(home) + peerLabels).filter { it.selected }.map { it.label }.distinct()
            val selectionKnown = selectedLabels.size == 1
            val homeSelected = selectionKnown && selectedLabels.single() == config.homeTabLabel
            return HomeBottomNavEvidence(
                homeBounds = Rect(home.bounds),
                homeSelected = homeSelected,
                selectionKnown = selectionKnown,
                diagnostic = if (selectionKnown) {
                    "底部导航选中项=${selectedLabels.single()}"
                } else {
                    "底部导航存在，但选中状态未能唯一确认"
                }
            )
        }
        return null
    }

    fun isMomoDynamicFeedPage(root: AccessibilityNodeInfo): Boolean =
        inspectMomoFeedReadiness(root).fingerprint != null

    /**
     * Momo's target feed is the top-level Home page's inner "动态" tab.
     * The bottom navigation's "首页" is a different navigation level and must not
     * be used as the feed-tab marker. We identify the top tab row by its visible
     * labels (动态 / 附近 / AI小陌), then validate a visible list below that row.
     */
    fun inspectMomoFeedReadiness(root: AccessibilityNodeInfo): FeedReadinessInspection {
        val deadlineNanos = scanDeadlineNanos()
        val packageName = runCatching { root.packageName?.toString().orEmpty() }.getOrDefault("")
        if (packageName != config.targetPackage) {
            return FeedReadinessInspection(null, "当前窗口不是陌陌：$packageName")
        }

        val tabInspection = inspectDynamicTabRow(root, deadlineNanos)
        val tabEvidence = tabInspection.evidence
        if (tabEvidence?.selectionKnown == true && !tabEvidence.dynamicSelected) {
            return FeedReadinessInspection(null, "已确认其他首页标签处于选中状态；不使用动态页备用指纹覆盖真实导航")
        }
        val matchedPath = dynamicFeedFingerprintPath(root)
            ?: return FeedReadinessInspection(
                null,
                "动态页主指纹与同页面备用指纹均未匹配；主路径=${tabInspection.reason}"
            )

        // The primary path uses the tab row's contentTop. When that row is temporarily obscured,
        // use the pager-scoped list as the fallback anchor rather than failing on the missing label.
        val contentTop = tabEvidence?.contentTop ?: 0
        val listNode = findVisibleFeedContainer(
            root = root,
            contentTop = contentTop,
            deadlineNanos = deadlineNanos,
            requirePagerAncestor = true
        ) ?: return FeedReadinessInspection(null, "动态页指纹=$matchedPath，但 Pager 内的可见滚动列表尚未稳定")

        return try {
            val bounds = Rect()
            listNode.getBoundsInScreen(bounds)
            val metrics = context.resources.displayMetrics
            val minWidth = (metrics.widthPixels * config.minListWidthRatio).toInt()
            val minHeight = (metrics.heightPixels * config.minListHeightRatio).toInt()
            val visibleContentTop = maxOf(bounds.top, contentTop)
            val visibleContentHeight = bounds.bottom - visibleContentTop
            if (!listNode.isVisibleToUser || bounds.width() < minWidth || visibleContentHeight < minHeight) {
                return FeedReadinessInspection(null, "动态页指纹=$matchedPath，但列表可见区域尺寸不足")
            }

            val contentBounds = Rect(bounds).apply { top = visibleContentTop }
            var visibleChildren = 0
            val childCount = runCatching { listNode.childCount }.getOrDefault(0)
            for (index in 0 until minOf(childCount, 64)) {
                if (System.nanoTime() >= deadlineNanos) {
                    return FeedReadinessInspection(null, "动态页列表子节点扫描超过时间预算；稍后重新获取快照")
                }
                val child = runCatching { listNode.getChild(index) }.getOrNull() ?: continue
                try {
                    val childBounds = Rect()
                    child.getBoundsInScreen(childBounds)
                    if (child.isVisibleToUser && childBounds.width() > 0 && childBounds.height() > 0 &&
                        Rect.intersects(contentBounds, childBounds)
                    ) visibleChildren++
                } finally { runCatching { child.recycle() } }
            }
            val className = listNode.className?.toString().orEmpty().substringAfterLast('.')
            FeedReadinessInspection(
                PageFingerprint("momo-dynamic-feed-v2", visibleChildren),
                "动态列表通过备用路径=$matchedPath；列表=$className；当前可见项目=$visibleChildren"
            )
        } finally {
            runCatching { listNode.recycle() }
        }
    }

    /**
     * Locate the upper horizontal tab row. Resource IDs are deliberately not required:
     * Momo versions may expose different IDs or omit IDs from accessibility nodes.
     * If another tab is selected, its state and the Dynamic label bounds are both retained
     * so the caller can actively click Dynamic. If selection semantics are unavailable,
     * the same-row navigation labels provide a bounded structural fallback.
     */
    fun inspectDynamicTabRow(
        root: AccessibilityNodeInfo,
        deadlineNanos: Long = scanDeadlineNanos()
    ): DynamicTabInspection {
        val metrics = context.resources.displayMetrics
        val upperBandBottom = (metrics.heightPixels * config.dynamicTabUpperBandRatio).toInt()
        val rowTolerance = maxOf(
            dp(config.dynamicTabRowToleranceDp),
            (metrics.heightPixels * 0.04f).toInt()
        )
        val labels = ArrayList<TabLabelEvidence>()
        val queue = ArrayDeque<Triple<AccessibilityNodeInfo, Boolean, Int>>()
        queue.add(Triple(AccessibilityNodeInfo.obtain(root), false, 0))
        var visited = 0
        var scanTruncated = false

        try {
            while (queue.isNotEmpty() && visited < config.pageFingerprintMaxNodes && System.nanoTime() < deadlineNanos) {
                val (node, selectedInPath, depth) = queue.removeFirst()
                visited++
                try {
                    val selected = selectedInPath || node.isSelected || node.isChecked
                    val bounds = Rect()
                    runCatching { node.getBoundsInScreen(bounds) }
                    val text = runCatching { node.text?.toString()?.trim().orEmpty() }.getOrDefault("")
                    val description = runCatching { node.contentDescription?.toString()?.trim().orEmpty() }
                        .getOrDefault("")
                    val label = when {
                        text in config.dynamicTabLabels -> text
                        description in config.dynamicTabLabels -> description
                        else -> ""
                    }
                    if (label.isNotEmpty() && node.isVisibleToUser && bounds.width() > 0 &&
                        bounds.height() > 0 && bounds.top >= 0 && bounds.centerY() <= upperBandBottom
                    ) {
                        labels.add(TabLabelEvidence(label, Rect(bounds), selected))
                    }

                    val childCount = runCatching { node.childCount }.getOrDefault(0)
                    if (depth >= config.maxNodeScanDepth && childCount > 0) scanTruncated = true
                    else for (index in 0 until childCount) {
                        if (System.nanoTime() >= deadlineNanos) { scanTruncated = true; break }
                        if (visited + queue.size >= config.pageFingerprintMaxNodes) { scanTruncated = true; break }
                        val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
                        queue.add(Triple(child, selected, depth + 1))
                    }
                } finally {
                    runCatching { node.recycle() }
                }
            }
        } finally {
            if (queue.isNotEmpty() || System.nanoTime() >= deadlineNanos) scanTruncated = true
            while (queue.isNotEmpty()) runCatching { queue.removeFirst().first.recycle() }
        }
        if (scanTruncated) return DynamicTabInspection(null, "节点检索达到时间、深度或节点预算，当前结果不作为有效定位证据")

        val dynamicLabels = labels.filter { it.label == config.dynamicTabLabel }
        val nearbyLabels = labels.filter { it.label == config.nearbyTabLabel }
        val aiLabels = labels.filter { it.label == config.aiTabLabel }
        if (dynamicLabels.isEmpty()) {
            return DynamicTabInspection(null, "屏幕顶部区域没有识别到‘动态’标签")
        }

        var bestRow: List<TabLabelEvidence>? = null
        var bestScore = -1
        for (dynamic in dynamicLabels) {
            val sameRowNearby = nearbyLabels.filter {
                kotlin.math.abs(it.bounds.centerY() - dynamic.bounds.centerY()) <= rowTolerance &&
                    it.bounds.centerX() > dynamic.bounds.centerX()
            }.minByOrNull { kotlin.math.abs(it.bounds.centerY() - dynamic.bounds.centerY()) }
            val sameRowAi = aiLabels.filter {
                kotlin.math.abs(it.bounds.centerY() - dynamic.bounds.centerY()) <= rowTolerance &&
                    it.bounds.centerX() > dynamic.bounds.centerX()
            }.minByOrNull { kotlin.math.abs(it.bounds.centerY() - dynamic.bounds.centerY()) }

            // The photo shows these three labels in one horizontal row. Requiring at least
            // one neighbor avoids matching unrelated "动态" text elsewhere in the page.
            if (sameRowNearby != null || sameRowAi != null) {
                val row = listOfNotNull(dynamic, sameRowNearby, sameRowAi)
                val score = (if (sameRowNearby != null) 1 else 0) + (if (sameRowAi != null) 1 else 0)
                if (score > bestScore) {
                    bestRow = row
                    bestScore = score
                }
            }
        }

        val row = bestRow ?: return DynamicTabInspection(
            null,
            "识别到顶部‘动态’，但未找到同一行的‘附近’或‘AI小陌’标签，无法确认是首页顶部导航"
        )
        val dynamic = row.first { it.label == config.dynamicTabLabel }
        val selectedLabels = row.filter { it.selected }.map { it.label }.distinct()
        val selectionKnown = selectedLabels.size == 1
        val dynamicSelected = selectionKnown && selectedLabels.single() == config.dynamicTabLabel

        val rowBottom = row.maxOf { it.bounds.bottom }
        val contentTop = rowBottom + dp(config.dynamicTabContentGapDp)
        val selectionDescription = when {
            dynamicSelected -> "顶部‘动态’标签已选中"
            selectionKnown -> "顶部导航当前选中项为‘${selectedLabels.single()}’；可以主动切换到‘动态’"
            selectedLabels.size > 1 -> "Tab选中状态存在祖先节点歧义，按顶部标签行结构识别"
            else -> "无障碍节点未暴露Tab选中状态，按‘动态/附近/AI小陌’同排结构识别"
        }
        val neighborDescription = if (bestScore == 2) "附近与AI小陌同排" else "附近或AI小陌同排"
        return DynamicTabInspection(
            DynamicTabRowEvidence(
                contentTop = contentTop,
                diagnostic = "$selectionDescription，$neighborDescription",
                dynamicBounds = Rect(dynamic.bounds),
                dynamicSelected = dynamicSelected,
                selectionKnown = selectionKnown
            ),
            ""
        )
    }

    /** Finds a visible list-like container below the confirmed top Dynamic-tab row. */
    fun findVisibleFeedContainer(
        root: AccessibilityNodeInfo,
        contentTop: Int,
        deadlineNanos: Long = scanDeadlineNanos(),
        requirePagerAncestor: Boolean = false
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<Triple<AccessibilityNodeInfo, Int, List<String>>>()
        queue.add(Triple(AccessibilityNodeInfo.obtain(root), 0, emptyList()))
        var scanTruncated = false
        val metrics = context.resources.displayMetrics
        val minWidth = (metrics.widthPixels * config.minListWidthRatio).toInt()
        val minHeight = (metrics.heightPixels * config.minListHeightRatio).toInt()
        var bestNode: AccessibilityNodeInfo? = null
        var bestArea = 0L
        var visited = 0
        try {
            while (queue.isNotEmpty() && visited < config.pageFingerprintMaxNodes && System.nanoTime() < deadlineNanos) {
                val (node, depth, ancestors) = queue.removeFirst()
                visited++
                try {
                    val bounds = Rect()
                    runCatching { node.getBoundsInScreen(bounds) }
                    val visibleTop = maxOf(bounds.top, contentTop)
                    val visibleHeight = bounds.bottom - visibleTop
                    val className = node.className?.toString().orEmpty()
                    val isListLike = className.endsWith("RecyclerView") ||
                        className.endsWith("ListView") || className.endsWith("AbsListView") ||
                        className.endsWith("ScrollView") || className.endsWith("NestedScrollView") ||
                        className.endsWith("WebView")
                    val localId = runCatching { node.viewIdResourceName.orEmpty().substringAfterLast('/').substringAfterLast(':') }
                        .getOrDefault("")
                    val pagerScoped = !requirePagerAncestor || "pagertabcontent" in ancestors
                    if (node.isVisibleToUser && isListLike && pagerScoped && bounds.width() >= minWidth &&
                        visibleHeight >= minHeight
                    ) {
                        val area = bounds.width().toLong() * visibleHeight.toLong()
                        if (area > bestArea) {
                            runCatching { bestNode?.recycle() }
                            bestNode = AccessibilityNodeInfo.obtain(node)
                            bestArea = area
                        }
                    }

                    val childCount = runCatching { node.childCount }.getOrDefault(0)
                    val isLargeVisibleList = isListLike && node.isVisibleToUser &&
                        bounds.width() >= minWidth && visibleHeight >= minHeight
                    if (depth >= config.maxNodeScanDepth && childCount > 0) scanTruncated = true
                    else if (!isLargeVisibleList) for (index in 0 until childCount) {
                        if (System.nanoTime() >= deadlineNanos) { scanTruncated = true; break }
                        if (visited + queue.size >= config.pageFingerprintMaxNodes) { scanTruncated = true; break }
                        val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
                        queue.add(Triple(child, depth + 1, ancestors + listOf(localId).filter(String::isNotBlank)))
                    }
                } finally {
                    runCatching { node.recycle() }
                }
            }
        } finally {
            if (queue.isNotEmpty() || System.nanoTime() >= deadlineNanos) scanTruncated = true
            while (queue.isNotEmpty()) runCatching { queue.removeFirst().first.recycle() }
        }
        if (scanTruncated) {
            runCatching { bestNode?.recycle() }
            return null
        }
        return bestNode
    }

    fun countVisibleDirectChildren(container: AccessibilityNodeInfo): Int {
        var visible = 0
        val count = runCatching { container.childCount }.getOrDefault(0)
        for (index in 0 until count) {
            val child = runCatching { container.getChild(index) }.getOrNull() ?: continue
            try {
                if (runCatching { child.isVisibleToUser }.getOrDefault(false)) visible += 1
            } finally {
                runCatching { child.recycle() }
            }
        }
        return visible
    }

    fun pageFingerprint(root: AccessibilityNodeInfo): PageFingerprint {
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(AccessibilityNodeInfo.obtain(root) to 0)
        val structure = ArrayList<String>()
        val deadlineNanos = scanDeadlineNanos()
        var visibleCount = 0
        var visited = 0
        var timeBudgetExceeded = false
        var depthBudgetExceeded = false
        var nodeBudgetExceeded = false
        try {
            while (queue.isNotEmpty() && visited < config.pageFingerprintMaxNodes && System.nanoTime() < deadlineNanos) {
                val (node, depth) = queue.removeFirst()
                visited++
                try {
                    if (node.isVisibleToUser) {
                        visibleCount++
                        val className = node.className?.toString().orEmpty().substringAfterLast('.')
                        val viewId = runCatching { node.viewIdResourceName.orEmpty() }.getOrDefault("")
                        val bounds = Rect()
                        runCatching { node.getBoundsInScreen(bounds) }
                        structure.add(
                            "$depth:$className:$viewId:${node.isClickable}:${node.isScrollable}:" +
                                "${bounds.width() / config.fingerprintSizeBucketPx}:${bounds.height() / config.fingerprintSizeBucketPx}"
                        )
                    }
                    val childCount = runCatching { node.childCount }.getOrDefault(0)
                    if (depth >= config.maxNodeScanDepth && childCount > 0) depthBudgetExceeded = true
                    else for (index in 0 until childCount) {
                        if (System.nanoTime() >= deadlineNanos) { timeBudgetExceeded = true; break }
                        if (visited + queue.size >= config.pageFingerprintMaxNodes) break
                        val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
                        queue.add(child to depth + 1)
                    }
                } finally {
                    runCatching { node.recycle() }
                }
            }
        } finally {
            if (queue.isNotEmpty()) {
                if (System.nanoTime() >= deadlineNanos) timeBudgetExceeded = true
                else if (visited >= config.pageFingerprintMaxNodes) nodeBudgetExceeded = true
            }
            while (queue.isNotEmpty()) runCatching { queue.removeFirst().first.recycle() }
        }
        return PageFingerprint(
            signature = "$visibleCount:${structure.joinToString("|").hashCode()}",
            nodeCount = visibleCount,
            truncated = nodeBudgetExceeded || timeBudgetExceeded || depthBudgetExceeded,
            timeBudgetExceeded = timeBudgetExceeded,
            depthBudgetExceeded = depthBudgetExceeded,
            elapsedBudgetMs = config.maxNodeScanDurationMs,
            nodeBudgetExceeded = nodeBudgetExceeded
        )
    }

    /** Full-screen video uses its own structural signature, never the ordinary detail signature. */
    private fun inspectVideoViewerIdentity(
        root: AccessibilityNodeInfo,
        currentActivity: String
    ): DetailPageIdentityInspection {
        val scan = scanPageFacts(root)
        val nodes = scan.nodes.filter { it.visible }
        val width = context.resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val height = context.resources.displayMetrics.heightPixels.coerceAtLeast(1)
        fun PageNodeFact.topSlot(): Boolean =
            bounds.top >= 0 && bounds.bottom <= height * .15f &&
                bounds.left >= 0 && bounds.right <= width
        val media = nodes.filter {
            it.id == "lua_global_media_view" && it.className == "RelativeLayout" &&
                it.bounds.width() >= width * .90f && it.bounds.height() >= height * .75f &&
                it.bounds.top <= height * .10f
        }.size == 1
        val tabs = nodes.filter { container ->
            container.id == "tab_title_scale_layout_lua" && container.className == "ViewGroup" &&
                container.topSlot() && container.bounds.left >= width * .08f &&
                container.bounds.right <= width * .65f &&
                nodes.count { it.id == "tab_title_lua" && it.className == "TextView" &&
                    it.path.isDescendantOf(container.path) && container.bounds.contains(it.bounds) } == 1
        }.sortedBy { it.bounds.left }
        val pairedTabs = tabs.size == 2 && tabs[0].bounds.right <= tabs[1].bounds.left &&
            kotlin.math.abs(tabs[0].bounds.centerY() - tabs[1].bounds.centerY()) <= height * .02f &&
            tabs[0].path.zip(tabs[1].path).takeWhile { (a, b) -> a == b }.size >=
                minOf(tabs[0].path.size, tabs[1].path.size) - 4
        val publish = nodes.filter { container ->
            container.id == "root_btn" && container.className == "FrameLayout" &&
                container.topSlot() && container.bounds.left >= width * .80f &&
                nodes.count { it.id == "img_publish_state" && it.className == "ImageView" &&
                    it.path.isDescendantOf(container.path) && container.bounds.contains(it.bounds) } == 1
        }.size == 1
        val matchedPath = MomoDynamicDetailFingerprintPolicy.videoMatchedPath(
            MomoVideoViewerFingerprintSignals(
                packageMatches = runCatching { root.packageName?.toString() }.getOrNull() == config.targetPackage,
                snapshotComplete = !scan.truncated,
                videoActivityMatches = currentActivity == MomoAppDescriptor.FEED_VIDEO_VIEWER_ACTIVITY_CLASS,
                conflictingHome = hasMomoHomePageNavigationFingerprint(root),
                fullScreenMedia = media, pairedTopTabs = pairedTabs, topPublishEntry = publish
            )
        )
        val confirmed = matchedPath != null
        return DetailPageIdentityInspection(
            isFeedPage = false, identityConfirmed = confirmed,
            fingerprint = PageFingerprint(if (confirmed) "momo-video-viewer-v1" else "momo-video-viewer-incomplete",
                listOf(media, pairedTabs, publish).count { it }, truncated = scan.truncated),
            reason = if (confirmed) "全屏视频结构指纹确认；路径=$matchedPath"
                else "全屏视频结构指纹未确认；media=$media；tabs=$pairedTabs；publish=$publish；truncated=${scan.truncated}",
            videoViewer = confirmed
        )
    }

    /** Candidate nomination only; never a fingerprint or write authorization. */
    private fun hasVisibleVideoMediaCandidate(root: AccessibilityNodeInfo): Boolean {
        val viewId = "${config.targetPackage}:id/lua_global_media_view"
        val nodes = runCatching { root.findAccessibilityNodeInfosByViewId(viewId).orEmpty() }
            .getOrDefault(emptyList())
        return try {
            nodes.size <= 8 && nodes.count { node ->
                runCatching {
                    node.viewIdResourceName == viewId && node.isVisibleToUser &&
                        node.packageName?.toString() == config.targetPackage &&
                        node.windowId == root.windowId
                }.getOrDefault(false)
            } == 1
        } finally {
            nodes.forEach { node -> runCatching { node.recycle() } }
        }
    }

    /** Structure-based dynamic content identity; an Activity alone never confirms a page. */
    fun inspectDetailReturnSlot(root: AccessibilityNodeInfo): ScreenRect? =
        inspectDynamicDetailAnchors(root).first?.returnSlot

    fun inspectCurrentDynamicDetailIdentity(
        root: AccessibilityNodeInfo,
        currentActivity: String = ""
    ): DetailPageIdentityInspection {
        val packageName = runCatching { root.packageName?.toString().orEmpty() }.getOrDefault("")
        val feedPage = isMomoDynamicFeedPage(root)
        val hintedVideo = if (packageName == config.targetPackage && !feedPage &&
            currentActivity == MomoAppDescriptor.FEED_VIDEO_VIEWER_ACTIVITY_CLASS
        ) inspectVideoViewerIdentity(root, currentActivity) else null
        if (hintedVideo?.identityConfirmed == true) return hintedVideo
        val (anchors, truncated) = inspectDynamicDetailAnchors(root)
        val alternateMatched = anchors?.matchedPath in setOf(
            "BACK_AUTHOR_HEADER_AND_SIBLING_CONTENT_LIST", "CONTENT_LIST_AND_EXTERNAL_COMMENT_SHELL"
        )
        val conflictingHome = alternateMatched && hasMomoHomePageNavigationFingerprint(root)
        val conflictingLocation = alternateMatched && !conflictingHome && hasLocationFeedFingerprint(root)
        val complete = anchors?.complete == true && !conflictingHome && !conflictingLocation
        val signature = anchors?.signature ?: "dynamic-detail:incomplete"
        val fingerprint = PageFingerprint(
            signature = signature,
            nodeCount = anchors?.let { 4 } ?: 0,
            truncated = truncated
        )
        val confirmed = packageName == config.targetPackage && !feedPage && complete && !truncated
        // The ordinary detail, feed and location surfaces take precedence over an
        // uncorroborated Activity hint. A media-ID lookup only nominates a complete scan.
        if (!confirmed && packageName == config.targetPackage && !feedPage && !truncated &&
            hintedVideo == null && hasVisibleVideoMediaCandidate(root) &&
            !hasLocationFeedFingerprint(root)
        ) {
            val structuralVideo = inspectVideoViewerIdentity(root, currentActivity)
            if (structuralVideo.identityConfirmed) return structuralVideo
        }
        if (!confirmed && hintedVideo != null) return hintedVideo
        val reason = when {
            packageName != config.targetPackage -> "当前窗口包名不是陌陌：$packageName"
            feedPage -> "当前页面已经识别为动态列表"
            truncated -> "动态详情结构指纹扫描不完整，需要重新获取完整快照"
            conflictingHome -> "动态详情备用指纹与首页结构冲突；保持只读重检"
            conflictingLocation -> "动态详情备用指纹与地点动态结构冲突；保持只读重检"
            complete -> "动态详情结构指纹确认；路径=${anchors?.matchedPath}；Activity=${currentActivity.ifBlank { "未知" }}（仅辅助诊断）"
            else -> "动态详情结构指纹不完整：${anchors?.signature ?: "未获取到锚点"}"
        }
        return DetailPageIdentityInspection(feedPage, confirmed, fingerprint, reason)
    }

    /**
     * Targeted lookup for a physically visible comment sheet. Unlike reading evidence,
     * it needs no counts, payload, title, footer or complete tree. A positive match
     * only vetoes underlying image actions; it never grants write authority.
     */
    fun hasVisibleImageCommentObstruction(root: AccessibilityNodeInfo): Boolean {
        val packageName = root.packageName?.toString().orEmpty()
        val windowId = root.windowId
        if (packageName != config.targetPackage || windowId < 0) return false
        val rootBounds = Rect()
        root.getBoundsInScreen(rootBounds)
        for (id in listOf("comment_layout", "list_view_feed_comment")) {
            val viewId = "$packageName:id/$id"
            val nodes = runCatching { root.findAccessibilityNodeInfosByViewId(viewId).orEmpty() }
                .getOrDefault(emptyList())
            try {
                if (nodes.any { node ->
                    runCatching {
                        val bounds = Rect()
                        node.getBoundsInScreen(bounds)
                        node.viewIdResourceName == viewId && node.windowId == windowId &&
                            node.packageName?.toString() == packageName &&
                            isVisibleCommentObstruction(node.isVisibleToUser,
                                ScreenRect(bounds.left, bounds.top, bounds.right, bounds.bottom),
                                ScreenRect(rootBounds.left, rootBounds.top, rootBounds.right, rootBounds.bottom))
                    }.getOrDefault(false)
                }) return true
            } finally {
                nodes.forEach { runCatching { it.recycle() } }
            }
        }
        return false
    }

    /** Targeted structural read for an owned sheet, independent of optional payload.
     * Each child lookup is scoped to the verified sheet root. Relative fact paths
     * represent only the proven container ancestry, not persisted platform paths. */
    fun readImageCommentStructure(root: AccessibilityNodeInfo, request: BrowseContentRequest): BrowseContentEvidence {
        val unknown = BrowseContentEvidence.Unknown(BrowseContentUnavailable.STRUCTURE_UNCONFIRMED)
        if (request.pageKind != BrowsePageKind.IMAGE_VIEWER) return BrowseContentEvidence.Unsupported
        val handles = java.util.Collections.newSetFromMap(
            java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
        val deadline = System.nanoTime() + CONTENT_MAX_DURATION_NS
        return try {
            if (root.windowId != request.window.windowId ||
                root.packageName?.toString() != request.window.packageName)
                return BrowseContentEvidence.Unknown(BrowseContentUnavailable.WINDOW_CHANGED)
            val metrics = context.resources.displayMetrics
            val display = ScreenRect(0, 0, metrics.widthPixels, metrics.heightPixels)
            fun bounds(node: AccessibilityNodeInfo): ScreenRect {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                return ScreenRect(rect.left, rect.top, rect.right, rect.bottom)
            }
            val rootBounds = bounds(root)
            if (!root.isVisibleToUser || rootBounds.isEmpty) return unknown
            fun visible(scope: AccessibilityNodeInfo, id: String): List<AccessibilityNodeInfo> {
                check(System.nanoTime() < deadline)
                val fullId = "${request.window.packageName}:id/$id"
                val nodes = scope.findAccessibilityNodeInfosByViewId(fullId).orEmpty()
                handles.addAll(nodes.filter { it !== root })
                check(nodes.size <= 8 && System.nanoTime() < deadline)
                // Do not accept a foreign or stale view as physical evidence.
                check(nodes.all { it.viewIdResourceName == fullId &&
                    it.windowId == request.window.windowId &&
                    it.packageName?.toString() == request.window.packageName })
                return nodes.filter { it.isVisibleToUser && !bounds(it).isEmpty }
            }
            fun fact(node: AccessibilityNodeInfo, path: List<Int>, id: String, text: String = "") =
                ContentNode(path, id, node.className?.toString().orEmpty().substringAfterLast('.'),
                    text, bounds(node), visible = true)
            val index = visible(root, "include_feed_tv_index").singleOrNull() ?: return unknown
            val facts = mutableListOf(fact(root, emptyList(), ""),
                fact(index, listOf(0), "include_feed_tv_index", index.text?.toString().orEmpty()))
            val sheets = visible(root, "comment_layout")
            val lists = visible(root, "list_view_feed_comment")
            if (sheets.isNotEmpty() || lists.isNotEmpty()) {
                val sheet = sheets.singleOrNull() ?: return unknown
                val list = lists.singleOrNull() ?: return unknown
                val nestedList = visible(sheet, "list_view_feed_comment").singleOrNull() ?: return unknown
                if (nestedList != list || bounds(nestedList) != bounds(list)) return unknown
                val title = visible(sheet, "comment_title_icon").singleOrNull() ?: return unknown
                val input = visible(sheet, "feed_comment_input_layout").singleOrNull() ?: return unknown
                facts += fact(sheet, listOf(1), "comment_layout")
                facts += fact(nestedList, listOf(1, 0), "list_view_feed_comment")
                facts += fact(title, listOf(1, 1), "comment_title_icon")
                facts += fact(input, listOf(1, 2), "feed_comment_input_layout")
            }
            // The same structural parser proves viewport and index; structural
            // reads deliberately report unknown counts and no scrollable payload.
            if (System.nanoTime() >= deadline)
                BrowseContentEvidence.Unknown(BrowseContentUnavailable.TIME_LIMIT)
            else parseBrowseContent(request, display, facts, complete = true)
        } catch (_: RuntimeException) {
            BrowseContentEvidence.Unknown(BrowseContentUnavailable.NODE_READ_FAILED)
        } finally {
            handles.forEach { runCatching { it.recycle() } }
        }
    }

    /** A bounded content read that preserves only facts supported by the current root. */
    fun readBrowseContent(root: AccessibilityNodeInfo, request: BrowseContentRequest): BrowseContentEvidence {
        val scan = scanPageFacts(root, contentRequest = request)
        if (scan.nodes.none { it.path.isEmpty() }) {
            return BrowseContentEvidence.Unknown(
                scan.failure ?: BrowseContentUnavailable.STRUCTURE_UNCONFIRMED, scan.visitedNodes, scan.elapsedMs
            )
        }
        val metrics = context.resources.displayMetrics
        val evidence = parseBrowseContent(
            request,
            ScreenRect(0, 0, metrics.widthPixels, metrics.heightPixels),
            scan.nodes.map {
                ContentNode(
                    it.path, it.id, it.className, it.text,
                    ScreenRect(it.bounds.left, it.bounds.top, it.bounds.right, it.bounds.bottom),
                    it.visible, it.clickable, it.scrollable
                )
            },
            complete = !scan.truncated,
            incompleteReason = scan.failure
        )
        return if (evidence is BrowseContentEvidence.Unknown)
            evidence.copy(visitedNodes = scan.visitedNodes, elapsedMs = scan.elapsedMs)
        else evidence
    }

    fun inspectNearbyPage(root: AccessibilityNodeInfo,
                          window: com.freedom.core.accessibility.api.WindowRef): NearbyPage? {
        val scan = scanPageFacts(root, nearbyWindow = window)
        if (scan.truncated || scan.failure != null) return null
        val metrics = context.resources.displayMetrics
        return projectNearbyPage(
            ScreenRect(0, 0, metrics.widthPixels, metrics.heightPixels),
            scan.nodes.map {
                NearbyNode(it.path, it.id, it.className, it.text,
                    ScreenRect(it.bounds.left, it.bounds.top, it.bounds.right, it.bounds.bottom),
                    it.visible, it.selected, it.clickable, it.rowIndex, it.collectionRowCount, it.canScrollForward)
            }
        )
    }

    internal data class NearbyNode(
        val path: List<Int>, val id: String, val kind: String, val label: String,
        val bounds: ScreenRect, val visible: Boolean = true, val selected: Boolean = false,
        val clickable: Boolean = false,
        val rowIndex: Int? = null,
        val collectionRowCount: Int? = null,
        val canScrollForward: Boolean? = null
    ) {
        fun below(other: NearbyNode) = path.size > other.path.size && path.take(other.path.size) == other.path
        fun childOf(other: NearbyNode) = path.size == other.path.size + 1 && below(other)
    }

    internal data class ContentNode(
        val path: List<Int>,
        val id: String,
        val kind: String,
        val text: String,
        val bounds: ScreenRect,
        val visible: Boolean = true,
        val clickable: Boolean = false,
        val scrollable: Boolean = false
    ) {
        fun below(parent: ContentNode): Boolean =
            path.size > parent.path.size && path.take(parent.path.size) == parent.path
    }

    companion object {
        private const val CONTENT_MAX_NODES = 500
        private const val CONTENT_MAX_DEPTH = 32
        private const val CONTENT_MAX_DURATION_NS = 350_000_000L

        private val NEARBY_TEXT_IDS = setOf("tab_title", "tv_tab_title", "loading_more_text")
        private val NEARBY_UNSAFE_ENTRY_LABELS = setOf("直播", "聊天室")
        private const val NEARBY_MUTUAL_FOLLOW_END = "双向关注后可查看更多动态"
        private val NEARBY_LOADING_LABELS = setOf("加载中", "正在加载", "加载中…", "加载中...")

        // Only retain the existing structural labels or exact entry badges.
        // No nickname, description or other user text survives the nearby scan.
        internal fun nearbyNodeLabel(id: String, kind: String, insidePager: Boolean,
                                     insidePersonalPager: Boolean = false,
                                     readText: () -> String): String = when {
            id in NEARBY_TEXT_IDS -> readText()
            insidePersonalPager && !insidePager && kind == "TextView" ->
                readText().takeIf { it == NEARBY_MUTUAL_FOLLOW_END || it in NEARBY_LOADING_LABELS }.orEmpty()
            insidePager && kind == "TextView" ->
                readText().takeIf { it in NEARBY_UNSAFE_ENTRY_LABELS }.orEmpty()
            else -> ""
        }
        private val nearbyDynamicCount = Regex("动态\\s*([0-9]+)")

        /**
         * One read-only personal-profile projection for nearby, private-chat and greetings visits.
         * Page structure does not depend on a platform ID, nickname, Activity or dynamic count.
         * The tab is an optional action target, not the authority that identifies the visit.
         */
        private data class PersonalProfileProjection(
            val page: NearbyPage.Profile, val appBar: NearbyNode, val tabs: NearbyNode
        )

        private fun projectPersonalProfile(
            display: ScreenRect, visible: List<NearbyNode>
        ): PersonalProfileProjection? {
            if (visible.any { it.id in setOf("home_page_layout", "bg_click_intercept_view", "knock_web_mk_container") })
                return null
            val root = visible.singleOrNull { it.id == "root_layout" && it.kind == "ViewGroup" } ?: return null
            val appBar = visible.singleOrNull {
                it.id == "appbar_layout" && it.kind == "LinearLayout" && it.below(root)
            } ?: return null
            val pager = visible.singleOrNull {
                it.id == "pagertabcontent" && it.kind == "ViewPager" && it.below(root) && !it.below(appBar)
            } ?: return null
            val tabs = visible.singleOrNull {
                it.id == "tabs" && it.kind == "HorizontalScrollView" && it.below(appBar)
            } ?: return null
            // The three observed profile layouts share the background sibling. After the
            // collapsible header has moved, the exact profile toolbar/back hierarchy is an
            // independent structural alternative. Neither uses visible profile data.
            val background = visible.singleOrNull {
                it.id == "personal_root_image" && it.kind == "ImageView" &&
                    it.path != root.path && it.path.dropLast(1) == root.path.dropLast(1)
            }
            val collapsing = visible.singleOrNull {
                it.id == "collapsingToolbarLayout" && it.kind == "FrameLayout" && it.below(appBar)
            }
            val toolbar = collapsing?.let { header -> visible.singleOrNull {
                it.id == "toolbar_id" && it.kind == "ViewGroup" && it.below(header)
            } }
            val toolbarContent = toolbar?.let { bar -> visible.singleOrNull {
                it.id == "rl_toolbar" && it.kind == "RelativeLayout" && it.childOf(bar)
            } }
            val back = toolbarContent?.let { bar -> visible.singleOrNull {
                it.id == "iv_back" && it.kind == "ImageView" && it.childOf(bar)
            } }
            if (background == null && back == null) return null
            // Pager membership is independent of the tab payload; no fixed screen coordinates.
            if (pager.bounds.intersection(root.bounds) == null) return null
            val labels = visible.filter {
                it.below(tabs) && it.id == "tv_tab_title" && it.kind == "TextView" && it.label.startsWith("动态")
            }
            if (labels.size > 1) return null
            val label = labels.singleOrNull()
            val tab = label?.let { title ->
                visible.filter { it.below(tabs) && it.kind.endsWith("Tab") && title.below(it) }
                    .singleOrNull()
            }
            val count = label?.let { nearbyDynamicCount.matchEntire(it.label)?.groupValues?.get(1)?.toIntOrNull() }
            val selected = label?.selected == true || tab?.selected == true
            return PersonalProfileProjection(
                NearbyPage.Profile(count, tab?.takeIf { it.clickable }?.bounds?.intersection(display), selected),
                appBar, tabs
            )
        }

        /** Project the already acquired identity tree through exactly the same layout logic. */
        internal fun projectIdentityProfile(display: ScreenRect, tree: AccessibilityTreeSnapshot): NearbyPage.Profile? {
            if (tree.truncated) return null
            val visible = tree.nodes.map {
                val id = it.viewId.substringAfterLast('/')
                NearbyNode(it.path.childIndices, id, it.className.substringAfterLast('.'),
                    if (id == "tv_tab_title") it.text?.trim().orEmpty() else "",
                    it.bounds, it.visible, it.selected, it.enabled && it.clickable)
            }.filter { it.visible && it.bounds.intersection(display) != null }
            return projectPersonalProfile(display, visible)?.page?.takeUnless { it.selected }
        }

        internal fun projectNearbyPage(display: ScreenRect, nodes: List<NearbyNode>): NearbyPage? {
            val visible = nodes.filter { it.visible && it.bounds.intersection(display) != null }
            if (visible.any { it.id in setOf("bg_click_intercept_view", "knock_web_mk_container") }) return null
            fun descendants(node: NearbyNode) = visible.filter { it.below(node) }
            val home = visible.singleOrNull { it.id == "home_page_layout" }
            if (home != null) {
                val homeNodes = descendants(home)
                val appBar = homeNodes.singleOrNull { it.id == "appbar_id" } ?: return null
                val tabs = descendants(appBar).singleOrNull { it.id == "tablayout_id" } ?: return null
                val active = descendants(tabs).singleOrNull { it.id == "tab_title" && it.label == "附近" }
                    ?: return null
                if (!active.selected && homeNodes.none { it.selected && it.kind.endsWith("Tab") && active.below(it) }) return null
                val pager = homeNodes.singleOrNull { it.id == "pagertabcontent" } ?: return null
                val list = descendants(pager).singleOrNull { candidate ->
                    candidate.kind == "RecyclerView" &&
                        homeNodes.any { it.id == "view_root" && it.below(pager) && candidate.below(it) }
                } ?: return null
                val viewport = list.bounds.intersection(pager.bounds)?.intersection(display) ?: return null
                var positiveRows = 0
                var unsafeEntryRows = 0
                var clippedRows = 0
                var noSafeTargetRows = 0
                val targets = descendants(list).filter { it.childOf(list) && it.kind == "FrameLayout" && it.clickable }
                    .mapNotNull { row ->
                        val shell = descendants(row).singleOrNull {
                            it.childOf(row) && it.kind == "ViewGroup" && it.clickable
                        } ?: return@mapNotNull null
                        val info = descendants(shell).firstOrNull { base ->
                            base.childOf(shell) && base.kind == "FrameLayout" &&
                                descendants(base).any { it.kind == "ImageView" }
                        } ?: return@mapNotNull null
                        val textGroup = descendants(info).singleOrNull { group ->
                            group.childOf(info) && group.kind == "ViewGroup" &&
                                descendants(group).count { it.kind == "TextView" } >= 2
                        } ?: return@mapNotNull null
                        // User recognition above is unchanged. A live/room badge makes the
                        // entire recognized row an unsafe navigation target, not just the badge.
                        // Viewport-edge rows may hide such a badge in clipped descendants.
                        positiveRows++
                        if (nodes.any { it.below(row) && it.kind == "TextView" &&
                                it.label in NEARBY_UNSAFE_ENTRY_LABELS }) {
                            unsafeEntryRows++
                            return@mapNotNull null
                        }
                        if (row.bounds.top <= viewport.top || row.bounds.bottom >= viewport.bottom) {
                            clippedRows++
                            return@mapNotNull null
                        }

                        // Ordinary age/gender icons and independent media are not entry badges.
                        // Choose one actual non-clickable text region, not the whole info block.
                        descendants(textGroup).asSequence()
                            .filter { it.kind == "TextView" && !it.clickable }
                            .mapNotNull { label ->
                                label.bounds.intersection(textGroup.bounds)?.intersection(row.bounds)
                                    ?.intersection(viewport)?.takeUnless { area ->
                                        visible.any { it.clickable && it != row && it != shell &&
                                            !row.below(it) && it.bounds.intersection(area) != null }
                                    }
                            }
                            .maxByOrNull { it.width.toLong() * it.height }
                            .also { if (it == null) noSafeTargetRows++ }
                    }
                return NearbyPage.ListPage(viewport, targets,
                    NearbyListDecision(positiveRows, unsafeEntryRows, clippedRows, noSafeTargetRows))
            }
            val profile = projectPersonalProfile(display, visible) ?: return null
            if (!profile.page.selected) return profile.page
            val appBar = profile.appBar
            val tabs = profile.tabs
            val list = visible.singleOrNull {
                it.kind == "RecyclerView" && !it.below(appBar) && it.bounds.top >= tabs.bounds.bottom
            } ?: return null
            val viewport = list.bounds.intersection(display) ?: return null
            val listNodes = descendants(list)
            val directRows = listNodes.filter { it.childOf(list) }
            val mutualEnd = listNodes.count { footer ->
                footer.kind == "TextView" && footer.label == NEARBY_MUTUAL_FOLLOW_END &&
                    footer.bounds.intersection(viewport) != null &&
                    directRows.any { row ->
                        row.kind == "FrameLayout" &&
                            listNodes.filter { it.childOf(row) }.singleOrNull()?.let { group ->
                                group.kind == "ViewGroup" && footer.childOf(group) &&
                                    listNodes.count { it.childOf(group) } == 1
                            } == true
                    }
            } == 1
            val loadedEnd = listNodes.count { footer ->
                footer.id == "loading_more_text" && footer.kind == "TextView" && footer.label == "已加载全部" &&
                    directRows.any { it.kind == "LinearLayout" && footer.childOf(it) } &&
                    footer.bounds.intersection(viewport) != null
            } == 1
            val end = when {
                mutualEnd -> NearbyDynamicEndReason.MUTUAL_FOLLOW_REQUIRED
                loadedEnd -> NearbyDynamicEndReason.LOADED_ALL
                else -> null
            }
            val progress = list.canScrollForward?.let { forward ->
                // Real personal posts have a FrameLayout row and a nested FrameLayout;
                // the two footer structures above are not post rows. Collection indices
                // survive RecyclerView view recycling and are local to this visit.
                val postRows = directRows.filter { row ->
                    row.kind == "FrameLayout" && row.clickable &&
                        row.bounds.intersection(viewport) != null &&
                        listNodes.any { it.childOf(row) && it.kind == "FrameLayout" }
                }
                val indexedRows = postRows.mapNotNull { row ->
                    val index = row.rowIndex?.takeIf {
                        it >= 0 && (list.collectionRowCount == null || it < list.collectionRowCount)
                    } ?: return@mapNotNull null
                    row.bounds.intersection(viewport)?.let { index to it }
                }
                val rows = indexedRows.toMap()
                val loading = listNodes.any { marker ->
                    marker.bounds.intersection(viewport) != null &&
                        postRows.none { marker == it || marker.below(it) } &&
                        (marker.kind == "ProgressBar" || marker.label in NEARBY_LOADING_LABELS ||
                            (marker.id == "loading_more_text" && marker.label != "已加载全部"))
                }
                NearbyDynamicProgress(rows, list.collectionRowCount, forward, loading,
                    postRows.isNotEmpty() && rows.size == postRows.size)
            }
            return NearbyPage.Dynamic(viewport, end != null, end, progress)
        }

        private val decimalCount = Regex("[0-9]+")
        private val commentTitle = Regex("全部评论(?:[(]([0-9]+)[)]|（([0-9]+)）)")

        internal fun isVisibleCommentObstruction(visible: Boolean, bounds: ScreenRect, root: ScreenRect): Boolean =
            visible && !bounds.isEmpty && !root.isEmpty && bounds.intersection(root) != null

        internal fun parseBrowseContent(
            request: BrowseContentRequest,
            display: ScreenRect,
            nodes: List<ContentNode>,
            complete: Boolean,
            incompleteReason: BrowseContentUnavailable? = null
        ): BrowseContentEvidence {
            val partial = if (complete) null else incompleteReason ?: BrowseContentUnavailable.SCAN_INCOMPLETE
            if (partial == BrowseContentUnavailable.WINDOW_CHANGED) return BrowseContentEvidence.Unknown(partial)
            val root = nodes.singleOrNull { it.path.isEmpty() && it.visible }
                ?: return BrowseContentEvidence.Unknown(BrowseContentUnavailable.STRUCTURE_UNCONFIRMED)
            val windowBounds = display.intersection(root.bounds)
                ?: return BrowseContentEvidence.Unknown(BrowseContentUnavailable.UNSAFE_VIEWPORT)
            val visible = nodes.filter { it.visible && it.bounds.intersection(windowBounds) != null }
            return when (request.pageKind) {
                BrowsePageKind.DETAIL -> parseDetail(request, display, windowBounds, visible, partial)
                BrowsePageKind.IMAGE_VIEWER -> parseImage(request, windowBounds, visible).let { image ->
                    val index = image.index
                    if (partial == null) image else image.copy(
                        index = if (index is ImageIndexReadResult.Confirmed) index.copy(viewport = null) else index,
                        overlay = ImageCommentOverlay.UNKNOWN, commentViewport = null,
                        commentEntry = null, overlayCanScroll = false, overlayEndVisible = false,
                        overlayContentSignature = null, incompleteReason = partial
                    )
                }
                else -> BrowseContentEvidence.Unsupported
            }
        }

        private fun parseDetail(
            request: BrowseContentRequest,
            display: ScreenRect,
            windowBounds: ScreenRect,
            visible: List<ContentNode>,
            incompleteReason: BrowseContentUnavailable?
        ): BrowseContentEvidence {
            val unknown = BrowseContentEvidence.Unknown(incompleteReason ?: BrowseContentUnavailable.STRUCTURE_UNCONFIRMED)
            val list = visible.singleOrNull {
                it.kind == "RecyclerView" && it.bounds.width >= display.width * .88f &&
                    it.bounds.height >= display.height * .55f && it.bounds.top < display.height * .22f
            } ?: return unknown
            val structure = visible.map { MomoDetailStructureNode(it.path, it.kind, it.bounds, it.clickable, it.text) }
            val main = structure.single { it.path == list.path }
            val launcher = MomoDynamicDetailFingerprintPolicy.findCommentLaunchers(
                structure, main, display.width, display.height
            ).singleOrNull()
            val listBounds = list.bounds.intersection(windowBounds)
                ?: return BrowseContentEvidence.Unknown(BrowseContentUnavailable.UNSAFE_VIEWPORT)
            val viewport = if (launcher != null && listBounds.intersection(launcher.bounds) != null) {
                listBounds.copy(bottom = minOf(listBounds.bottom, launcher.bounds.top))
            } else listBounds
            if (viewport.isEmpty) return BrowseContentEvidence.Unknown(BrowseContentUnavailable.UNSAFE_VIEWPORT)

            val inList = visible.filter { it.below(list) && it.bounds.intersection(viewport) != null }
            val loadingNodes = inList.filter { it.kind == "ProgressBar" || it.text == "正在加载评论" }
            val loading = loadingNodes.isNotEmpty()
            val rows = inList.filter { it.path.size == list.path.size + 1 }.sortedBy { it.path.last() }
            fun ContentNode.row(): ContentNode? = rows.singleOrNull { it.path == path || below(it) }
            val titles = inList.filter { it.text.startsWith("全部评论") && it.row() != null }
            val ends = inList.filter { it.text in setOf("暂无评论", "没有更多评论了") && it.row() != null }
            // Exclude any nested recommendation list and its containing row from reading evidence.
            val nestedRows = inList.filter { it.kind == "RecyclerView" && it.id != "rv_follow_comment" }
                .mapNotNull { it.row() }.toSet()
            val headerRow = titles.singleOrNull()?.row()
            val endRows = ends.mapNotNull { it.row() }.toSet()
            val commentRows = rows.filter { row ->
                row !in nestedRows && row !in endRows && row != headerRow &&
                    (headerRow == null || row.path.last() > headerRow.path.last()) &&
                    (inList.any { node ->
                        (node == row || node.below(row)) && node.id in setOf("view_comment_info", "tv_comment_content")
                    } || isAnonymousDetailCommentRow(row, inList, headerRow != null))
            }.toSet()
            val first = rows.firstOrNull { it.path.last() == 0 }
            val body = first?.takeUnless {
                it in nestedRows || it in endRows || it in commentRows || it == headerRow || it in loadingNodes
            }
            val bodyNodes = inList.filter { body != null && (it == body || it.below(body)) }
            val commentNodes = inList.filter { node -> commentRows.any { node == it || node.below(it) } }
            if (bodyNodes.isEmpty() && commentNodes.isEmpty() && ends.isEmpty()) {
                return if (loading) BrowseContentEvidence.Unknown(BrowseContentUnavailable.CONTENT_LOADING) else unknown
            }
            val count = when {
                titles.size > 1 -> BrowseContentCount.Unknown.AMBIGUOUS
                titles.size == 1 -> commentTitle.matchEntire(titles.single().text)
                    ?.groupValues?.drop(1)?.firstOrNull(String::isNotEmpty)?.let(::numericCount) ?: BrowseContentCount.Unknown.INVALID
                !loading && incompleteReason == null && ends.count { it.text == "暂无评论" } == 1 && commentNodes.isEmpty() -> BrowseContentCount.Known(0)
                else -> BrowseContentCount.Unknown.MISSING
            }
            val safeViewport = incompleteReason == null && launcher != null
            val clippedBody = body?.bounds?.bottom?.let { it > viewport.bottom } == true
            val unfinishedComments = ends.isEmpty() && nestedRows.isEmpty() && titles.size <= 1 &&
                (commentNodes.isNotEmpty() || (count as? BrowseContentCount.Known)?.value?.let { it > 0 } == true)
            return BrowseContentEvidence.Detail(
                request, if (safeViewport) viewport else ScreenRect(0, 0, 0, 0),
                bodyNodes.size, commentNodes.size, count,
                safeViewport && !loading && list.scrollable && (clippedBody || unfinishedComments),
                !loading && incompleteReason == null && ends.isNotEmpty(),
                signature(request, bodyNodes + commentNodes),
                incompleteReason ?: when {
                    loading -> BrowseContentUnavailable.CONTENT_LOADING
                    !safeViewport -> BrowseContentUnavailable.UNSAFE_VIEWPORT
                    else -> null
                }
            )
        }

        /**
         * The ordinary detail RecyclerView uses anonymous custom views, unlike the image
         * comment sheet. Confirm a local comment shell instead of assuming every row after
         * the title is a comment. A reply footer plus a body proves the row even after the
         * title/name scrolls out of view; a clipped first screen may use the confirmed
         * title and the avatar/name/body sibling structure instead.
         */
        private fun isAnonymousDetailCommentRow(
            row: ContentNode,
            inList: List<ContentNode>,
            afterCommentTitle: Boolean
        ): Boolean {
            if (row.kind != "FrameLayout" || !row.clickable) return false
            val descendants = inList.filter { it.below(row) }
            fun children(parent: ContentNode) = descendants.filter {
                it.path.size == parent.path.size + 1 && it.below(parent)
            }
            return descendants.any { shell ->
                if (shell.kind != "FrameLayout") return@any false
                val siblings = children(shell)
                siblings.any content@{ content ->
                    if (content.kind != "ViewGroup" || !content.clickable) return@content false
                    val parts = children(content)
                    val body = parts.any { it.kind == "View" || (it.kind == "TextView" && !it.clickable) }
                    val replyFooter = parts.any { footer ->
                        footer.kind == "ViewGroup" && children(footer).any {
                            it.kind == "TextView" && it.text.endsWith(" · 回复")
                        }
                    }
                    val name = parts.any { nameGroup ->
                        nameGroup.kind == "ViewGroup" && children(nameGroup).any {
                            it.kind == "TextView" && it.clickable && it.text.isNotBlank()
                        }
                    }
                    val avatar = siblings.any { avatarGroup ->
                        avatarGroup.kind == "FrameLayout" && avatarGroup.bounds.right <= content.bounds.left &&
                            children(avatarGroup).any { it.kind == "ImageView" && it.clickable }
                    }
                    val action = siblings.any { actionGroup ->
                        actionGroup.kind == "ViewGroup" && actionGroup.clickable &&
                            actionGroup.bounds.left >= content.bounds.right &&
                            children(actionGroup).any { it.kind == "ImageView" }
                    }
                    // No generic title-only or index-only admission; require a body/footer
                    // or a title-associated, independently structured clipped comment row.
                    (body && replyFooter) || (afterCommentTitle && avatar && name && action)
                }
            }
        }

        private fun parseImage(
            request: BrowseContentRequest,
            windowBounds: ScreenRect,
            visible: List<ContentNode>
        ): BrowseContentEvidence.Image {
            val parsedIndex = ImageIndexReadResult.fromVisibleLabels(
                visible.filter { it.id == "include_feed_tv_index" }.map { it.text },
                request.fingerprint, request.window
            )
            val index = if (parsedIndex is ImageIndexReadResult.Confirmed)
                parsedIndex.copy(viewport = windowBounds) else parsedIndex
            val likeContainers = visible.filter { it.id == "include_feed_like_container" }
            val switchers = visible.filter { node ->
                node.id == "include_feed_like_switcher" && likeContainers.any(node::below)
            }
            val likeLabels = visible.filter { node ->
                node.text.isNotEmpty() && switchers.any { node.below(it) && node.bounds.intersection(it.bounds) != null }
            }
            val entrances = visible.filter { it.id == "include_feed_comment_container" }
            val commentLabels = visible.filter { node ->
                node.id == "include_feed_tv_comment" &&
                    entrances.any { node.below(it) && node.bounds.intersection(it.bounds) != null }
            }
            val roots = visible.filter { it.id == "comment_layout" }
            val lists = visible.filter { it.id == "list_view_feed_comment" }
            val overlayRoot = roots.singleOrNull()
            val list = lists.singleOrNull()?.takeIf { overlayRoot != null && it.below(overlayRoot) }
            val title = visible.singleOrNull {
                overlayRoot != null && it.id == "comment_title_icon" && it.below(overlayRoot)
            }
            val input = visible.singleOrNull {
                overlayRoot != null && it.id == "feed_comment_input_layout" && it.below(overlayRoot)
            }
            val body = visible.filter { node ->
                list != null && node.below(list) &&
                    (node.id in setOf("section_title", "view_comment_info", "tv_comment_content", "rv_follow_comment") ||
                        node.text in setOf("没有更多评论了", "暂无评论"))
            }
            // Opening/closing requires structural sheet proof, not successful payload
            // collection. A loading or empty sheet must still be safely closable.
            val relationProven = overlayRoot != null && overlayRoot.kind == "FrameLayout" &&
                list != null && list.kind == "RecyclerView" && title != null && input != null &&
                title.bounds.bottom < input.bounds.top &&
                list.bounds.intersection(overlayRoot.bounds) != null &&
                title.bounds.intersection(overlayRoot.bounds) != null &&
                input.bounds.intersection(overlayRoot.bounds) != null
            val overlay = when {
                roots.isEmpty() && lists.isEmpty() -> ImageCommentOverlay.CLOSED
                relationProven -> ImageCommentOverlay.OPEN
                else -> ImageCommentOverlay.UNKNOWN
            }
            val viewport = if (relationProven && list != null && title != null && input != null && overlayRoot != null) {
                list.bounds.intersection(windowBounds)?.intersection(overlayRoot.bounds)?.let {
                    it.copy(top = maxOf(it.top, title.bounds.bottom), bottom = minOf(it.bottom, input.bounds.top))
                }?.takeUnless { it.isEmpty }
            } else null
            val clipped = viewport?.let { safe -> body.filter { it.bounds.intersection(safe) != null } }.orEmpty()
            val loading = viewport != null && list != null && visible.any {
                it.below(list) && it.bounds.intersection(viewport) != null &&
                    (it.kind == "ProgressBar" || it.text == "正在加载评论")
            }
            val commentPayload = if (loading) emptyList() else clipped.filter { it.id == "tv_comment_content" }
            val endVisible = !loading && clipped.any { it.text in setOf("没有更多评论了", "暂无评论") }
            val entryNode = entrances.singleOrNull()?.takeIf { it.clickable }
            val entry = entryNode?.bounds
                ?.intersection(windowBounds)?.takeIf { overlay == ImageCommentOverlay.CLOSED && commentLabels.size == 1 &&
                    index is ImageIndexReadResult.Confirmed }
            val conflictingAction = entry != null && entryNode != null && visible.any { node ->
                val actionSibling = node != entryNode && node.clickable &&
                    node.path.dropLast(1) == entryNode.path.dropLast(1)
                (actionSibling || node.id in setOf("include_feed_like_container", "include_feed_send_container",
                    "feed_comment_input_layout")) && node.bounds.intersection(entry) != null
            }
            return BrowseContentEvidence.Image(
                request = request,
                index = index,
                likes = countLabels(likeLabels, likeContainers.size > 1 || switchers.size > 1),
                comments = countLabels(commentLabels, entrances.size > 1, unnumbered = "评论"),
                overlay = overlay,
                commentViewport = viewport,
                commentEntry = entry.takeUnless { conflictingAction },
                overlayCanScroll = viewport != null && list?.scrollable == true &&
                    commentPayload.isNotEmpty() && !endVisible,
                // Only visible comment payload and row geometry; likes, sort, timestamps
                // and underlying photo changes cannot simulate comment-list progress.
                overlayContentSignature = viewport?.takeIf { commentPayload.isNotEmpty() || endVisible }?.let {
                    signature(request, clipped.filter { node ->
                        node.id in setOf("view_comment_info", "tv_comment_content", "rv_follow_comment") ||
                            node.text in setOf("没有更多评论了", "暂无评论")
                    })
                },
                overlayVisibleCommentNodes = commentPayload.size,
                overlayEndVisible = endVisible
            )
        }

        private fun countLabels(
            labels: List<ContentNode>,
            conflictingContainers: Boolean,
            unnumbered: String? = null
        ): BrowseContentCount = when {
            conflictingContainers || labels.size > 1 -> BrowseContentCount.Unknown.AMBIGUOUS
            labels.isEmpty() || labels.single().text == unnumbered -> BrowseContentCount.Unknown.MISSING
            else -> numericCount(labels.single().text)
        }

        private fun numericCount(text: String): BrowseContentCount =
            text.takeIf(decimalCount::matches)?.toIntOrNull()?.let { BrowseContentCount.Known(it) }
                ?: BrowseContentCount.Unknown.INVALID

        private fun signature(request: BrowseContentRequest, nodes: List<ContentNode>): String {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update("${request.runGeneration}/${request.visitId}/${request.window.generation}".toByteArray())
            nodes.forEach { node ->
                val label = node.text.take(256)
                // Only identified metadata is volatile. Anonymous numeric or
                // time-shaped message text can itself be the actual payload.
                if (node.id.contains("like", ignoreCase = true) ||
                    node.id.contains("time", ignoreCase = true)
                ) return@forEach
                digest.update(0.toByte())
                digest.update("${node.kind}/${node.id}/${node.bounds}/$label".toByteArray())
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        private fun ScreenRect.intersection(other: ScreenRect): ScreenRect? = ScreenRect(
            maxOf(left, other.left), maxOf(top, other.top),
            minOf(right, other.right), minOf(bottom, other.bottom)
        ).takeUnless { it.isEmpty }
    }
}
