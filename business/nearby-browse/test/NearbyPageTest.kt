package com.freedom.business.nearbybrowse

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ReadRejection
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.WindowSnapshot
import com.freedom.runtime.api.PageSnapshot
import com.freedom.runtime.api.RuntimeGeneration
import com.freedom.runtime.api.PublicRuntime
import java.lang.reflect.Proxy
import org.junit.Test

class NearbyPageTest {
    private val screen = ScreenBounds(0, 0, 720, 1600)
    private val viewport = ScreenBounds(0, 156, 720, 1486)

    private fun runtime() = Proxy.newProxyInstance(PublicRuntime::class.java.classLoader,
        arrayOf(PublicRuntime::class.java)) { _, _, _ -> error("Admission must not invoke runtime") } as PublicRuntime

    private fun node(
        kind: String,
        id: String? = null,
        text: String? = null,
        selected: Boolean = false,
        bounds: ScreenBounds = screen,
        visible: Boolean = true,
        truncated: Boolean = false,
        clickable: Boolean = false,
        enabled: Boolean = true,
        children: List<NodeSnapshot> = emptyList()
    ) = NodeSnapshot(kind, id?.let { "com.immomo.momo:id/$it" }, text, null, bounds,
        visible, clickable, children, truncated, enabled = enabled, selected = selected)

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
                children = if (listPresent) listOf(list) else emptyList())) +
                if (popup) listOf(advertisement()) else emptyList())
        ))
        val offscreen = node("FrameLayout", bounds = ScreenBounds(0, 0, 0, 1486), visible = false,
            children = listOf(node("RecyclerView", visible = false)))
        val pager = node("ViewPager", "pagertabcontent", children = listOf(offscreen, listRoot))
        val home = node("ViewGroup", "home_page_layout", children = listOf(pager, appBar))
        val bottom = node("FrameLayout", "maintab_bottom_container", children = listOf(
            node("LinearLayout", "tabwidget", children = listOf(
                node("FrameLayout", "maintab_layout_nearby", selected = mainSelected)
            ))
        ))
        return node("FrameLayout", children = listOf(home, bottom))
    }

    private fun advertisement(closeEnabled: Boolean = true): NodeSnapshot {
        val area = ScreenBounds(30, 1310, 690, 1456)
        val close = ScreenBounds(620, 1353, 680, 1413)
        return node("FrameLayout", bounds = area, children = listOf(
            node("FrameLayout", bounds = area, clickable = true, children = listOf(
                node("ImageView", bounds = area),
                node("ViewGroup", bounds = ScreenBounds(30, 1310, 610, 1456), children = listOf(
                    node("ImageView", bounds = ScreenBounds(50, 1333, 150, 1433)),
                    node("ViewGroup", bounds = ScreenBounds(166, 1340, 466, 1425), children = listOf(
                        node("TextView", text = "还没有找合适的？"),
                        node("TextView", text = "小陌按你的偏好找人")
                    )),
                    node("TextView", text = "帮我找", clickable = true,
                        bounds = ScreenBounds(466, 1353, 610, 1413))
                )),
                node("FrameLayout", bounds = close, clickable = true, enabled = closeEnabled,
                    children = listOf(node("ImageView", bounds = ScreenBounds(634, 1367, 666, 1399))))
            ))
        ))
    }

    // Anonymous geometry and structural projection from the four actual supplied lists.
    private fun person(top: Int, bottom: Int, extended: Boolean = false): NodeSnapshot {
        val area = ScreenBounds(0, top, 720, bottom)
        val bodyBottom = if (extended) minOf(top + 176, bottom) else bottom
        val body = ScreenBounds(30, top, 690, bodyBottom)
        val avatar = node("FrameLayout", bounds = ScreenBounds(30, top, 189, bodyBottom),
            children = listOf(node("ImageView", bounds = ScreenBounds(30, top, 189, bodyBottom), clickable = true)))
        val info = node("ViewGroup", bounds = ScreenBounds(194, top, 690, bodyBottom),
            children = listOf(node("TextView"), node("TextView")))
        return node("FrameLayout", bounds = area, clickable = true, children = listOf(
            node("ViewGroup", bounds = area, clickable = true,
                children = listOf(node("FrameLayout", bounds = body, children = listOf(avatar, info))) +
                    if (extended) listOf(node("ViewGroup", bounds = ScreenBounds(194, bodyBottom, 720, bottom)))
                    else emptyList())
        ))
    }

    @Test fun positivePersonStructureKeepsEntireProfileBody() {
        val pure = listOf(person(156,175), person(175,514,true), person(514,690),
            person(690,866), person(866,1042), person(1042,1218), person(1218,1394), person(1394,1486))
        val live = listOf(person(156,195), person(195,534,true), person(534,710),
            person(710,886), person(886,1062), person(1062,1401,true), person(1401,1486,true))
        val room = listOf(person(156,322), person(322,498), person(498,674),
            person(674,1013,true), person(1013,1189), person(1189,1365), person(1365,1486))
        val popupRows = listOf(person(156,347,true), person(347,523), person(523,699),
            person(699,1038,true), person(1038,1214), person(1214,1486,true))
        val samples = listOf(pure to listOf(514 to 690, 690 to 866, 866 to 1042, 1042 to 1218, 1218 to 1394),
            live to listOf(534 to 710, 710 to 886, 886 to 1062),
            room to listOf(322 to 498, 498 to 674, 1013 to 1189, 1189 to 1365),
            popupRows to listOf(347 to 523, 523 to 699, 1038 to 1214))
        for ((rows, expected) in samples) {
            val content = checkNotNull(NearbyPage.read(page(nearby(rows = rows))))
            check(content.viewport == viewport)
            check(content.people == expected.map { (top, bottom) -> ScreenBounds(30, top, 690, bottom) })
        }
        val popup = checkNotNull(NearbyPage.read(page(nearby(rows = popupRows, popup = true))))
        check(popup.people.isEmpty())
        check(popup.advertisement?.close == ScreenBounds(620, 1353, 680, 1413))
    }

    @Test fun advertisementRequiresIndependentCloseAndActualDisappearance() {
        val raw = nearby(popup = true)
        val close = checkNotNull(NearbyPage.advertisement(page(raw)))
        check(close.close == ScreenBounds(620, 1353, 680, 1413))
        check(NearbyPage.advertisement(page(nearby())) == null)
        val malformed = node("FrameLayout", children = listOf(node("TextView", text = "帮我找")))
        val row = person(347,523)
        check(NearbyPage.advertisement(page(nearby(rows = listOf(row, malformed)))) == null)
        check(NearbyPage.advertisement(page(raw, partial = ReadRejection.BUDGET_NODES)) == null)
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
        val business = createNearbyBrowseBusiness(runtime())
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
        val business = createNearbyBrowseBusiness(runtime())
        for (root in listOf(nearby(active = "动态"), nearby(active = "AI小陌"),
                nearby(mainSelected = false), nearby(listPresent = false))) {
            check(business.admissionRejection(page(root)) != null)
        }
    }

    @Test fun coldStartOnPersonalPagesCannotAdmit() {
        val business = createNearbyBrowseBusiness(runtime())
        check(business.admissionRejection(page(personal(false))) != null)
        check(business.admissionRejection(page(personal(true))) != null)
    }

    @Test fun incompleteOrForeignEvidenceCannotAdmit() {
        val business = createNearbyBrowseBusiness(runtime())
        val root = nearby()
        check(business.admissionRejection(page(root, pkg = "other.app")) != null)
        check(business.admissionRejection(page(root, active = false)) != null)
        check(business.admissionRejection(page(root, partial = ReadRejection.BUDGET_NODES)) != null)
        check(business.admissionRejection(page(node("FrameLayout", truncated = true,
            children = listOf(root)))) != null)
    }
}
