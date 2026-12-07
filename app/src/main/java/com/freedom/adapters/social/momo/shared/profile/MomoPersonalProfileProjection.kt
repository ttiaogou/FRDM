package com.freedom.adapters.social.momo.shared.profile

import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.shared.personalvisit.NearbyPage

private fun ScreenRect.intersection(other: ScreenRect): ScreenRect? {
    val left = maxOf(left, other.left)
    val top = maxOf(top, other.top)
    val right = minOf(right, other.right)
    val bottom = minOf(bottom, other.bottom)
    return if (right > left && bottom > top) ScreenRect(left, top, right, bottom) else null
}

internal object MomoPersonalProfileProjection {
    data class NearbyNode(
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

    private val nearbyDynamicCount = Regex("动态\\s*([0-9]+)")

    /**
     * One read-only personal-profile projection for nearby, private-chat and greetings visits.
     * Page structure does not depend on a platform ID, nickname, Activity or dynamic count.
     * The tab is an optional action target, not the authority that identifies the visit.
     */
    internal data class PersonalProfileProjection(
        val page: NearbyPage.Profile, val appBar: NearbyNode, val tabs: NearbyNode
    )

    fun projectPersonalProfile(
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

}
