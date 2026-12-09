package com.freedom.business.nearbybrowse

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ReadRejection
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.WindowSnapshot
import com.freedom.runtime.api.PageSnapshot
import com.freedom.runtime.api.RuntimeGeneration
import org.junit.Test

class NearbyPageTest {
    private val screen = ScreenBounds(0, 0, 720, 1600)
    private val viewport = ScreenBounds(0, 156, 720, 1486)

    private fun node(
        kind: String,
        id: String? = null,
        text: String? = null,
        selected: Boolean = false,
        bounds: ScreenBounds = screen,
        visible: Boolean = true,
        truncated: Boolean = false,
        children: List<NodeSnapshot> = emptyList()
    ) = NodeSnapshot(kind, id?.let { "com.immomo.momo:id/$it" }, text, null, bounds,
        visible, false, children, truncated, selected = selected)

    private fun tab(label: String, active: Boolean) = node("ActionBar\$Tab", selected = active,
        children = listOf(node("RelativeLayout", children = listOf(
            node("ViewGroup", "tab_title_scale_layout", children = listOf(
                node("TextView", "tab_title", label, selected = active)
            ))
        ))))

    // Admission-only projection of the identical home/tab/list ancestry in all four
    // supplied nearby trees. Person payload is deliberately not retained.
    private fun nearby(
        active: String = "附近",
        mainSelected: Boolean = true,
        rows: List<NodeSnapshot> = emptyList(),
        listPresent: Boolean = true,
        popup: Boolean = false
    ): NodeSnapshot {
        val tabs = node("HorizontalScrollView", "tablayout_id", children = listOf(
            node("ViewGroup", children = listOf("动态", "附近", "AI小陌").map { tab(it, it == active) })
        ))
        val appBar = node("LinearLayout", "appbar_id", children = listOf(
            node("RelativeLayout", children = listOf(tabs))
        ))
        val list = node("RecyclerView", bounds = viewport, children = rows)
        val listRoot = node("FrameLayout", "view_root", children = listOf(
            node("FrameLayout", children = listOf(node("ViewGroup",
                children = if (listPresent) listOf(list) else emptyList())))
        ))
        val offscreen = node("FrameLayout", bounds = ScreenBounds(0, 0, 0, 1486), visible = false,
            children = listOf(node("RecyclerView", visible = false)))
        val pager = node("ViewPager", "pagertabcontent", children = listOf(offscreen, listRoot))
        val home = node("ViewGroup", "home_page_layout", children = listOf(pager, appBar) +
            if (popup) listOf(node("FrameLayout", children = listOf(node("TextView", text = "帮我找"))))
            else emptyList())
        val bottom = node("FrameLayout", "maintab_bottom_container", children = listOf(
            node("LinearLayout", "tabwidget", children = listOf(
                node("FrameLayout", "maintab_layout_nearby", selected = mainSelected)
            ))
        ))
        return node("FrameLayout", children = listOf(home, bottom))
    }

    // Both supplied child pages use the personal root and its own pager, not the home shell.
    private fun personal(dynamicSelected: Boolean) = node("FrameLayout", children = listOf(
        node("ImageView", "personal_root_image"),
        node("ViewGroup", "root_layout", children = listOf(
            node("LinearLayout", "appbar_layout", children = listOf(
                node("HorizontalScrollView", "tabs", children = listOf(
                    node("TextView", "tv_tab_title", "关于他", selected = !dynamicSelected),
                    node("TextView", "tv_tab_title", "动态18", selected = dynamicSelected)
                ))
            )),
            node("ViewPager", "pagertabcontent", children = listOf(node("RecyclerView")))
        ))
    ))

    private fun page(root: NodeSnapshot, pkg: String = "com.immomo.momo",
                     active: Boolean = true, partial: ReadRejection? = null) =
        PageSnapshot(1, RuntimeGeneration(1), 1, 1,
            WindowSnapshot(1, pkg, 1, screen, active, active), 1000, root, 1, partial)

    @Test fun nearbyEntryIgnoresRowsAndAdvertisement() {
        val business = createNearbyBrowseBusiness()
        val row = node("FrameLayout", children = listOf(node("ViewGroup")))
        val live = node("FrameLayout", children = listOf(node("TextView", text = "直播")))
        val room = node("FrameLayout", children = listOf(node("TextView", text = "聊天室")))
        for (root in listOf(nearby(), nearby(rows = listOf(row)),
                nearby(rows = listOf(row, live)), nearby(rows = listOf(row, room)), nearby(popup = true))) {
            check(business.admissionRejection(page(root)) == null)
        }
        check(business.needsPageText)
        check(business.id == "nearby-browse")
    }

    @Test fun otherMainTabsAndMissingListCannotAdmit() {
        val business = createNearbyBrowseBusiness()
        for (root in listOf(nearby(active = "动态"), nearby(active = "AI小陌"),
                nearby(mainSelected = false), nearby(listPresent = false))) {
            check(business.admissionRejection(page(root)) != null)
        }
    }

    @Test fun coldStartOnPersonalPagesCannotAdmit() {
        val business = createNearbyBrowseBusiness()
        check(business.admissionRejection(page(personal(false))) != null)
        check(business.admissionRejection(page(personal(true))) != null)
    }

    @Test fun incompleteOrForeignEvidenceCannotAdmit() {
        val business = createNearbyBrowseBusiness()
        val root = nearby()
        check(business.admissionRejection(page(root, pkg = "other.app")) != null)
        check(business.admissionRejection(page(root, active = false)) != null)
        check(business.admissionRejection(page(root, partial = ReadRejection.BUDGET_NODES)) != null)
        check(business.admissionRejection(page(node("FrameLayout", truncated = true,
            children = listOf(root)))) != null)
    }
}
