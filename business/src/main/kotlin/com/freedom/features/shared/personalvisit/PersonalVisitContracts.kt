package com.freedom.features.shared.personalvisit

import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef

sealed interface NearbyPage {
    data class ListPage(val viewport: ScreenRect, val userTargets: List<ScreenRect>,
                        val decision: NearbyListDecision? = null) : NearbyPage
    data class Profile(val count: Int?, val tab: ScreenRect?, val selected: Boolean) : NearbyPage
    data class Dynamic(val viewport: ScreenRect, val atBottom: Boolean,
                       val endReason: NearbyDynamicEndReason? =
                           if (atBottom) NearbyDynamicEndReason.LOADED_ALL else null,
                       val progress: NearbyDynamicProgress? = null) : NearbyPage
    /** Only an existing adapter-verified return component may make an unexpected entry writable. */
    data class Recovery(val source: NearbyRecoverySource?, val target: ScreenRect?) : NearbyPage
}

/** Counts from the same bounded projection; no user payload or new admission rule. */
data class NearbyListDecision(val positiveRows: Int, val unsafeEntryRows: Int,
                              val clippedRows: Int, val noSafeTargetRows: Int)

/** Current visit only: collection positions and clipped geometry, never post payload. */
data class NearbyDynamicProgress(
    val rows: Map<Int, ScreenRect>,
    val collectionRowCount: Int?,
    val canScrollForward: Boolean,
    val loading: Boolean,
    val complete: Boolean
) {
    /** A missing forward action alone is not proof of a settled list edge. */
    fun supportsScrollEnd(): Boolean =
        complete && !loading && !canScrollForward && collectionRowCount?.let { count ->
            count > 0 && rows.keys.maxOrNull()?.let { it >= count - 2 } == true
        } == true
}

enum class NearbyDynamicEndReason {
    MUTUAL_FOLLOW_REQUIRED, LOADED_ALL, SAMPLE_TARGET_REACHED, SCROLL_END_CONFIRMED
}

enum class NearbyRecoverySource { IMAGE, DETAIL, VIDEO, LOCATION }

data class NearbyObservation(
    val window: WindowRef, val page: NearbyPage,
    /** Adapter-resolved component evidence; business eligibility remains independent. */
    val returnBounds: ScreenRect? = null
)

enum class NearbyActionKind { LIST_SCROLL, USER_TAP, DYNAMIC_TAB, DYNAMIC_SCROLL, BACK }

data class NearbyAction(
    val id: String, val run: Long, val window: WindowRef, val kind: NearbyActionKind, val bounds: ScreenRect?,
    val dynamicBottom: Boolean = false,
    val recoverySource: NearbyRecoverySource? = null,
    val dynamicExitReason: NearbyDynamicEndReason? =
        if (dynamicBottom) NearbyDynamicEndReason.LOADED_ALL else null,
    val dynamicEvidence: NearbyPage.Dynamic? = null,
    /** Only the shared visit may propose the next physical exit after an observed profile return. */
    val profileExitAfterDynamic: Boolean = false
) {
    fun matches(snapshot: NearbyObservation): Boolean {
        if (snapshot.window != window) return false
        val page = snapshot.page
        return when (kind) {
            NearbyActionKind.LIST_SCROLL -> page is NearbyPage.ListPage && page.viewport == bounds
            NearbyActionKind.USER_TAP -> page is NearbyPage.ListPage && bounds in page.userTargets
            NearbyActionKind.DYNAMIC_TAB -> page is NearbyPage.Profile && !page.selected &&
                page.count?.let { it > 5 } == true && page.tab == bounds
            NearbyActionKind.DYNAMIC_SCROLL -> page is NearbyPage.Dynamic && !page.atBottom && page.viewport == bounds &&
                (dynamicEvidence == null || page == dynamicEvidence)
            NearbyActionKind.BACK -> if (recoverySource != null)
                page is NearbyPage.Recovery && page.source == recoverySource &&
                    bounds != null && !bounds.isEmpty && page.target == bounds && snapshot.returnBounds == bounds
                else if (dynamicBottom) page is NearbyPage.Dynamic && page.atBottom &&
                    page.endReason == dynamicExitReason
                else when (dynamicExitReason) {
                    NearbyDynamicEndReason.SAMPLE_TARGET_REACHED ->
                        page is NearbyPage.Dynamic && !page.atBottom
                    NearbyDynamicEndReason.SCROLL_END_CONFIRMED ->
                        page is NearbyPage.Dynamic && !page.atBottom && page == dynamicEvidence &&
                            page.progress?.supportsScrollEnd() == true
                    else -> page is NearbyPage.Profile && !page.selected &&
                        (profileExitAfterDynamic || (page.count ?: 0) <= 5)
                }
        }
    }
}
