package com.freedom.features.accountbrowse.ports

import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef

/** Platform-neutral page identity used by AccountBrowse policies and recovery logic. */
data class BrowsePageEvidence(
    val packageName: String,
    val activityClass: String,
    val pageKind: BrowsePageKind,
    val fingerprint: String,
    val confidence: Int,
    val reason: String,
    val nodeCount: Int = 0,
    val windowAvailable: Boolean = true,
    val windowId: Int? = null,
    val windowSessionKey: String? = null,
    /** Fresh window for a verified non-content location page. */
    val locationWindow: WindowRef? = null,
    /** Window observed with this positive classification. Carries no write permission. */
    val observedWindow: WindowRef? = null,
    /** Current physical obstruction that caused an already-known page identity to be retained. */
    val obstructionEvidence: BrowsePageObstructionEvidence? = null
)

/** Structural source of a retained-page obstruction; diagnostic reason text is never consulted. */
data class BrowsePageObstructionEvidence(
    val source: Source,
    val blockingWindowId: Int? = null
) {
    enum class Source { SAME_WINDOW_POPUP, DIALOG_WINDOW }
}

enum class BrowsePageKind {
    UNKNOWN,
    HOME,
    DYNAMIC_FEED,
    DETAIL,
    IMAGE_VIEWER,
    VIDEO_VIEWER,
    LOCATION_FEED,
    OTHER;

    /** All confirmed dynamic content uses the same detail lifecycle; image paging stays image-only. */
    val isDynamicContent: Boolean
        get() = this == DETAIL || this == IMAGE_VIEWER || this == VIDEO_VIEWER

    /** Confirmed location and full-screen video pages return without a reading dwell. */
    fun readingDwellMs(chooseDwell: () -> Long): Long =
        if (this == LOCATION_FEED || this == VIDEO_VIEWER) 0L else chooseDwell()
}

data class DynamicTabEvidence(
    /** Bounds of the visible tab label used as the preferred tap point. */
    val bounds: ScreenRect?,
    /** Bounds of the verified clickable ancestor; it is evidence only, never an action handle. */
    val targetBounds: ScreenRect?,
    val selected: Boolean,
    val selectionKnown: Boolean,
    val homeTabBounds: ScreenRect?,
    /** Bounds of the verified clickable Home ancestor. */
    val homeTabTargetBounds: ScreenRect?,
    val homeSelected: Boolean,
    val homeSelectionKnown: Boolean,
    val contentTop: Int?,
    val reason: String,
    /** Exact active-window snapshot from which all navigation bounds were read. */
    val targetWindow: WindowRef? = null
)

data class PopupEvidence(
    val signature: String,
    val critical: Boolean,
    /** Read-only component identity; no semantic action is authorized by this evidence. */
    val containerTarget: com.freedom.core.accessibility.api.NodeTarget?,
    val closeTarget: com.freedom.core.accessibility.api.NodeTarget?,
    /** Bounds of the visible close label/icon; preferred tap location. */
    val closeBounds: ScreenRect?,
    /** Bounds of its verified clickable ancestor; geometry evidence only. */
    val closeTargetBounds: ScreenRect?,
    val description: String,
    val targetWindow: WindowRef? = null
) {
    fun hasSafePhysicalClose(): Boolean {
        val window = targetWindow ?: return false
        val container = containerTarget ?: return false
        val close = closeTarget ?: return false
        val labelBounds = closeBounds ?: return false
        val targetBounds = closeTargetBounds ?: return false
        val parentPath = container.path.childIndices
        val closePath = close.path.childIndices
        return !critical && signature.isNotBlank() && window.packageName.isNotBlank() &&
            window.windowId >= 0 && window.generation >= 0L &&
            container.window == window && close.window == window &&
            closePath.size > parentPath.size && closePath.take(parentPath.size) == parentPath &&
            !labelBounds.isEmpty && !targetBounds.isEmpty &&
            maxOf(labelBounds.left, targetBounds.left) < minOf(labelBounds.right, targetBounds.right) &&
            maxOf(labelBounds.top, targetBounds.top) < minOf(labelBounds.bottom, targetBounds.bottom)
    }

    fun matchesSafePhysicalClose(fresh: PopupEvidence): Boolean =
        hasSafePhysicalClose() && fresh.hasSafePhysicalClose() &&
            signature == fresh.signature && targetWindow == fresh.targetWindow &&
            containerTarget == fresh.containerTarget && closeTarget == fresh.closeTarget &&
            closeBounds == fresh.closeBounds && closeTargetBounds == fresh.closeTargetBounds
}

data class FeedEvidence(
    val ready: Boolean,
    val fingerprint: String,
    val visibleCardCount: Int,
    /** Read-only evidence that the scrollable feed container is visible. */
    val scrollBounds: ScreenRect?,
    val reason: String
)

data class FeedCardCandidate(
    /** Visible card geometry used to calculate a safe coordinate tap. */
    val bounds: ScreenRect,
    val fingerprint: String,
    /** Exact target window from which [bounds] were captured. */
    val targetWindow: WindowRef? = null,
    /** A usable rectangle in the visible ordinary card after independent interaction regions are removed. */
    val safeTapBounds: ScreenRect? = null
)

/** Diagnostic stages only; never an alternative card admission or retry policy. */
enum class FeedCardAdmissionStage {
    STRUCTURE_UNCONFIRMED, SAFE_REGION_INSUFFICIENT, SCAN_INCOMPLETE,
    PRE_DISPATCH_INVALIDATED, NO_ELIGIBLE_CONTAINER, FEED_NOT_READY
}

data class FeedSelectionResult(
    val candidate: FeedCardCandidate?,
    val inspectedCount: Int,
    val unconfirmedCount: Int,
    val incompleteCount: Int,
    val noSafeRegionCount: Int,
    val reason: String,
    val sourceFingerprint: String = "",
    val sourceSnapshot: String = "",
    val scanIncomplete: Boolean = false,
    val candidateInvalidated: Boolean = false,
    val observationWindow: WindowRef? = null
) {
    fun blockedStages(): Set<FeedCardAdmissionStage> = buildSet {
        if (candidate != null && candidate.safeTapBounds != null && !candidateInvalidated) return@buildSet
        if (unconfirmedCount > 0) add(FeedCardAdmissionStage.STRUCTURE_UNCONFIRMED)
        if (noSafeRegionCount > 0 || (candidate != null && candidate.safeTapBounds == null))
            add(FeedCardAdmissionStage.SAFE_REGION_INSUFFICIENT)
        if (scanIncomplete || incompleteCount > 0) add(FeedCardAdmissionStage.SCAN_INCOMPLETE)
        if (candidateInvalidated) add(FeedCardAdmissionStage.PRE_DISPATCH_INVALIDATED)
        if (isEmpty()) add(FeedCardAdmissionStage.NO_ELIGIBLE_CONTAINER)
    }
}

/** Operational timing estimate for AccountBrowse scheduling; geometry policy remains in Runtime. */
data class FeedGestureProfile(
    val durationMillis: Long
)

data class FeedGesturePlan(
    /** Fresh semantic viewport only. The pipeline creates the final physical path. */
    val bounds: ScreenRect,
    val className: String,
    val profile: FeedGestureProfile,
    /** Exact window snapshot from which [bounds] was read. */
    val targetWindow: WindowRef
)

data class DetailEvidence(
    val isFeedPage: Boolean,
    val identityConfirmed: Boolean,
    val fingerprint: String,
    val reason: String,
    val nodeCount: Int = 0
)

/** Binds a short-lived read to the caller's confirmed visit and current window generation. */
data class BrowseContentRequest(
    val pageKind: BrowsePageKind,
    val fingerprint: String,
    val window: WindowRef,
    val runGeneration: Long,
    val visitId: Long
)

enum class BrowseContentUnavailable {
    WINDOW_CHANGED, INDEPENDENT_DIALOG, IDENTITY_UNCONFIRMED, SCAN_INCOMPLETE, NODE_READ_FAILED,
    FOREIGN_NODE, CHILD_UNAVAILABLE, NODE_LIMIT, TIME_LIMIT, DEPTH_LIMIT, CONTENT_LOADING,
    STRUCTURE_UNCONFIRMED, UNSAFE_VIEWPORT, OBSERVED_WINDOW_MISSING
}

sealed interface BrowseContentCount {
    data class Known(val value: Int) : BrowseContentCount {
        init { require(value >= 0) }
    }

    enum class Unknown : BrowseContentCount { MISSING, AMBIGUOUS, INVALID }
}

enum class ImageCommentOverlay { OPEN, CLOSED, UNKNOWN }

/** A complete scan may still contain missing or ambiguous individual metrics. */
sealed interface BrowseContentEvidence {
    data object Unsupported : BrowseContentEvidence
    data class Unknown(
        val reason: BrowseContentUnavailable,
        val visitedNodes: Int? = null,
        val elapsedMs: Long? = null
    ) : BrowseContentEvidence

    data class Detail(
        val request: BrowseContentRequest,
        val viewport: ScreenRect,
        val bodyNodes: Int,
        val commentNodes: Int,
        val commentCount: BrowseContentCount,
        val canContinue: Boolean,
        val endVisible: Boolean,
        val contentSignature: String,
        val incompleteReason: BrowseContentUnavailable? = null
    ) : BrowseContentEvidence

    data class Image(
        val request: BrowseContentRequest,
        val index: ImageIndexReadResult,
        val likes: BrowseContentCount,
        val comments: BrowseContentCount,
        val overlay: ImageCommentOverlay,
        val commentViewport: ScreenRect?,
        val commentEntry: ScreenRect?,
        val overlayCanScroll: Boolean,
        val overlayContentSignature: String?,
        val overlayVisibleCommentNodes: Int = 0,
        val overlayEndVisible: Boolean = false,
        val incompleteReason: BrowseContentUnavailable? = null
    ) : BrowseContentEvidence
}

/**
 * Application-owned port. A social adapter reads a bounded active-window snapshot internally,
 * then supplies platform-neutral evidence, verified screen bounds, and only the semantic locator
 * required for ACTION_DISMISS. Raw Android nodes/text never pass through AccountBrowse. AccountBrowse
 * retains all policies, deadlines, retry limits and state transitions.
 */
interface SocialBrowsePort {
    val detailActivityClass: String
    fun supportsTargetPackage(packageName: String): Boolean
    fun isMainActivity(activityClass: String): Boolean
    fun isDetailActivity(activityClass: String): Boolean
    fun isImageBrowserActivity(activityClass: String): Boolean
    fun isVideoViewerActivity(activityClass: String): Boolean = false
    fun inspectPage(): BrowsePageEvidence
    fun inspectDynamicTab(): DynamicTabEvidence
    fun inspectPopup(): PopupEvidence?
    /** Fresh, complete safety proof for this exact close target only; not business readiness. */
    fun isSafePopupCloseCurrent(expected: PopupEvidence): Boolean = false
    /** Read-only evidence for a foreground system/other-app window; never returns action targets. */
    fun inspectExternalPopup(): PopupEvidence?
    fun inspectFeed(): FeedEvidence
    fun loadFeedGestureProfile(): FeedGestureProfile
    fun planFeedGesture(profile: FeedGestureProfile): FeedGesturePlan?
    /** Capture either the full active window or only the verified, scrollable feed list. */
    fun captureVisibleFeedSnapshot(listOnly: Boolean): String
    fun selectVisibleFeedCard(
        minimumWidthPx: Int,
        minimumHeightPx: Int
    ): FeedSelectionResult
    fun inspectDetail(expectedFingerprint: String): DetailEvidence
    /** Optional fresh business evidence, independent of page identity and BACK eligibility. */
    fun readImageIndex(expectedFingerprint: String): ImageIndexReadResult =
        ImageIndexReadResult.Unavailable(ImageIndexUnavailableReason.NOT_SUPPORTED)
    /** Positive physical obstruction for pending image paging only, independent of optional content.
     * Window identity and write authorization remain with the existing page and gateway gates. */
    fun hasImageNavigationObstruction(page: BrowsePageEvidence): Boolean = false
    /** Structural observation for an already started image-comment transaction.
     * No payload or global write authority is implied by this read. */
    fun readImageCommentStructure(request: BrowseContentRequest): BrowseContentEvidence =
        BrowseContentEvidence.Unsupported
    /** Content evidence never confers UI operation permission. */
    fun readBrowseContent(request: BrowseContentRequest): BrowseContentEvidence =
        BrowseContentEvidence.Unsupported
}
