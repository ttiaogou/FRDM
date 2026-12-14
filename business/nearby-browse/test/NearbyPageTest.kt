package com.freedom.business.nearbybrowse

import com.freedom.runtime.api.PageDemand
import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ReadRejection
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.WindowSnapshot
import com.freedom.runtime.api.PageSnapshot
import com.freedom.runtime.api.RuntimeGeneration
import com.freedom.runtime.api.RuntimeFactNature
import com.freedom.runtime.api.PublicRuntime
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.runtime.api.OperationLease
import com.freedom.runtime.api.ChildAuthorization
import com.freedom.runtime.api.ChildResult
import com.freedom.runtime.api.RuntimeActionReceipt
import com.freedom.runtime.api.ActionResult
import com.freedom.core.accessibility.gesture.GestureCoordinateContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.GestureResult
import com.freedom.transactions.profile.ProfileVisitTransaction
import kotlin.random.Random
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
        scrollable: Boolean = false,
        children: List<NodeSnapshot> = emptyList(),
        forward: Boolean? = null
    ) = NodeSnapshot(kind, id?.let { "com.immomo.momo:id/$it" }, text, null, bounds,
        visible, clickable, children, truncated, enabled = enabled, selected = selected,
        scrollable = scrollable, canScrollForward = forward)

    private fun tab(label: String, active: Boolean, clickable: Boolean = true) = node("ActionBar\$Tab", selected = active, clickable = clickable,
        bounds = when (label) {
            "动态" -> ScreenBounds(10, 56, 126, 156)
            "附近" -> ScreenBounds(126, 56, 242, 156)
            else -> ScreenBounds(242, 56, 395, 156)
        },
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
        popup: Boolean = false,
        forward: Boolean? = null,
        scrollable: Boolean = true,
        listVisible: Boolean = true,
        listBounds: ScreenBounds = viewport,
        popupCloseEnabled: Boolean = true,
        popupOffsetY: Int = 0,
        popupTextAvailable: Boolean = true,
        listEnabled: Boolean = true,
        navigationClickable: Boolean = true,
        popupCloseClickable: Boolean = true
    ): NodeSnapshot {
        val tabs = node("HorizontalScrollView", "tablayout_id", children = listOf(
            node("ViewGroup", children = listOf("动态", "附近", "AI小陌").map { tab(it, it == active, navigationClickable) })
        ))
        val appBar = node("LinearLayout", "appbar_id", children = listOf(
            node("RelativeLayout", children = listOf(tabs))
        ))
        val list = node("RecyclerView", bounds = listBounds, scrollable = scrollable,
            visible = listVisible, enabled = listEnabled, children = rows, forward = forward)
        val listRoot = node("FrameLayout", "view_root", children = listOf(
            node("FrameLayout", children = listOf(node("ViewGroup",
                children = if (listPresent) listOf(list) else emptyList())) +
                if (popup) listOf(advertisement(popupCloseEnabled, popupOffsetY, popupTextAvailable, popupCloseClickable)) else emptyList())
        ))
        val offscreen = node("FrameLayout", bounds = ScreenBounds(0, 0, 0, 1486), visible = false,
            children = listOf(node("RecyclerView", visible = false)))
        val pager = node("ViewPager", "pagertabcontent", children = listOf(offscreen, listRoot))
        val home = node("ViewGroup", "home_page_layout", children = listOf(pager, appBar))
        val bottom = node("FrameLayout", "maintab_bottom_container", children = listOf(
            node("LinearLayout", "tabwidget", children = listOf(
                node("FrameLayout", "maintab_layout_nearby", selected = mainSelected, clickable = navigationClickable,
                    bounds = ScreenBounds(0, 1486, 144, 1600), children = listOf(
                        node("TextView", "tab_item_tv_label", "首页", selected = mainSelected)
                    ))
            ))
        ))
        return node("FrameLayout", children = listOf(home, bottom))
    }

    private fun advertisement(
        closeEnabled: Boolean = true,
        offsetY: Int = 0,
        textAvailable: Boolean = true,
        closeClickable: Boolean = true
    ): NodeSnapshot {
        fun at(left: Int, top: Int, right: Int, bottom: Int) =
            ScreenBounds(left, top + offsetY, right, bottom + offsetY)
        val area = at(30, 1310, 690, 1456)
        val close = at(620, 1353, 680, 1413)
        return node("FrameLayout", bounds = area, children = listOf(
            node("FrameLayout", bounds = area, clickable = true, children = listOf(
                node("ImageView", bounds = area),
                node("ViewGroup", bounds = at(30, 1310, 610, 1456), children = listOf(
                    node("ImageView", bounds = at(50, 1333, 150, 1433)),
                    node("ViewGroup", bounds = at(166, 1340, 466, 1425), children = listOf(
                        node("TextView", text = "还没有找合适的？".takeIf { textAvailable }),
                        node("TextView", text = "小陌按你的偏好找人".takeIf { textAvailable })
                    )),
                    node("TextView", text = "帮我找".takeIf { textAvailable }, clickable = true,
                        bounds = at(466, 1353, 610, 1413))
                )),
                node("FrameLayout", bounds = close, clickable = closeClickable, enabled = closeEnabled,
                    children = listOf(node("ImageView", bounds = at(634, 1367, 666, 1399))))
            ))
        ))
    }

    // Anonymous geometry and structural projection from the four actual supplied lists.
    private fun person(top: Int, bottom: Int, extended: Boolean = false, clickable: Boolean = true): NodeSnapshot {
        val area = ScreenBounds(0, top, 720, bottom)
        val bodyBottom = if (extended) minOf(top + 176, bottom) else bottom
        val body = ScreenBounds(30, top, 690, bodyBottom)
        val avatar = node("FrameLayout", bounds = ScreenBounds(30, top, 189, bodyBottom),
            children = listOf(node("ImageView", bounds = ScreenBounds(30, top, 189, bodyBottom), clickable = true)))
        val info = node("ViewGroup", bounds = ScreenBounds(194, top, 690, bodyBottom),
            children = listOf(node("TextView", text = "匿名样本"), node("TextView", text = "资料")) )
        return node("FrameLayout", bounds = area, clickable = clickable, children = listOf(
            node("ViewGroup", bounds = area, clickable = clickable,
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
            val root = nearby(rows = rows)
            // Count actual traversals of the detached root; no production instrumentation.
            class CountedChildren(private val original: List<NodeSnapshot>) : AbstractList<NodeSnapshot>() {
                var traversals = 0
                    private set
                override val size get() = original.size
                override fun get(index: Int) = original[index]
                override fun iterator(): Iterator<NodeSnapshot> {
                    traversals++
                    return original.iterator()
                }
            }
            val counted = CountedChildren(root.children)
            NodeSnapshot::class.java.getDeclaredField("children").apply { isAccessible = true }.set(root, counted)
            val sample = page(root)
            val scope = checkNotNull(NearbyPage.listScope(sample))
            val content = checkNotNull(scope.read())
            check(content.viewport == viewport)
            check(content.people == expected.map { (top, bottom) -> ScreenBounds(30, top, 690, bottom) })
            val preparationWalks = counted.traversals
            check(preparationWalks > 0)
            val targets = content.targets()
            check(targets.map { it.bounds } == content.people)
            check(targets.all { it.labels == listOf("匿名样本", "资料") })
            check(counted.traversals == preparationWalks)
            // Positive control: the separate target check traverses its supplied sample.
            check(NearbyPage.target(sample, targets.first().bounds) == targets.first())
            check(counted.traversals > preparationWalks)
            val next = page(nearby(rows = rows)).copy(version = sample.version + 1)
            check(NearbyPage.target(next, targets.first().bounds) == targets.first())
        }
        val unmarked = page(nearby(rows = listOf(person(347,523, clickable = false),
            person(523,862, extended = true, clickable = false))))
        val unmarkedContent = checkNotNull(NearbyPage.read(unmarked))
        check(unmarkedContent.people == listOf(ScreenBounds(30,347,690,523)))
        check(unmarkedContent.targets().single() == NearbyPage.target(unmarked, unmarkedContent.people.single()))
        check(unmarkedContent.targets().single().labels == listOf("匿名样本", "资料"))
        val popup = checkNotNull(NearbyPage.read(page(nearby(rows = popupRows, popup = true))))
        check(popup.people == listOf(ScreenBounds(30, 347, 690, 523), ScreenBounds(30, 523, 690, 699),
            ScreenBounds(30, 1038, 690, 1214)))
        check(popup.advertisement?.close == ScreenBounds(620, 1353, 680, 1413))
        check(popup.advertisement?.bounds == ScreenBounds(30, 1310, 690, 1456))
        check(popup.scrollRegion == ScreenBounds(0, 156, 720, 1310))
    }

    @Test fun advertisementRequiresIndependentCloseAndActualDisappearance() {
        val raw = nearby(popup = true)
        val close = checkNotNull(NearbyPage.advertisement(page(raw)))
        check(close.close == ScreenBounds(620, 1353, 680, 1413))
        check(NearbyPage.advertisement(page(nearby(popup = true, popupCloseClickable = false))) == close)
        val disabledClose = NearbyPage.advertisement(page(nearby(popup = true,
            popupCloseEnabled = false, popupCloseClickable = false)))
        check(disabledClose?.close == null && disabledClose?.bounds == close.bounds)
        check(NearbyPage.advertisement(page(nearby())) == null)
        val malformed = node("FrameLayout", children = listOf(node("TextView", text = "帮我找")))
        val row = person(347,523)
        check(NearbyPage.advertisement(page(nearby(rows = listOf(row, malformed)))) == null)
        check(NearbyPage.advertisement(page(raw, partial = ReadRejection.BUDGET_NODES)) == null)
    }

    @Test fun popupGeometryRestrictsOnlyVerifiedLocalRegions() {
        val rows = listOf(person(347,523), person(1200,1400), person(1320,1430))
        val initial = page(nearby(rows = rows, popup = true, popupCloseEnabled = false))
        val content = checkNotNull(NearbyPage.read(initial))
        val bounds = ScreenBounds(30,347,690,523)
        check(content.people == listOf(bounds))
        val ad = checkNotNull(content.advertisement)
        check(ad.close == null && ad.bounds == ScreenBounds(30,1310,690,1456))
        check(content.scrollRegion == ScreenBounds(0,156,720,1310))
        check(content.scrollRegion?.intersect(checkNotNull(ad.bounds)) == null)
        check(content.targets() == listOf(checkNotNull(NearbyPage.target(initial, bounds))))
        // A second raw body at the same geometry is ambiguous even if the other
        // row is ineligible; don't turn the geometry into a person identity.
        val valid = person(347, 523)
        val invalid = node("FrameLayout", bounds = valid.bounds, enabled = false, children = valid.children)
        val ambiguous = page(nearby(rows = listOf(valid, invalid)))
        val ambiguousContent = checkNotNull(NearbyPage.read(ambiguous))
        check(ambiguousContent.people == listOf(bounds))
        check(ambiguousContent.targets().isEmpty() && NearbyPage.target(ambiguous, bounds) == null)
        val duplicate = page(nearby(rows = listOf(valid, person(347,523, clickable = false))))
        check(NearbyPage.target(duplicate, bounds) == null)
        val moved = page(nearby(rows = rows, popup = true, popupOffsetY = -960))
        check(NearbyPage.target(moved, bounds) == null)
        val unknown = page(nearby(rows = rows, popup = true, popupTextAvailable = false))
        val uncertain = checkNotNull(NearbyPage.read(unknown))
        check(uncertain.advertisement != null && uncertain.advertisement.bounds == null)
        check(uncertain.people.isEmpty() && uncertain.scrollRegion == null && uncertain.targets().isEmpty())
        check(NearbyPage.dynamicControl(unknown) == null)
        check(NearbyPage.dynamicControl(initial) == ScreenBounds(10,56,126,156))
        check(NearbyPage.dynamicControl(page(nearby(navigationClickable = false))) == ScreenBounds(10,56,126,156))
        check(NearbyPage.dynamicControl(page(nearby(popup = true, popupOffsetY = -1260,
            navigationClickable = false))) == null)
        val top = page(nearby(popup = true, popupOffsetY = -1260))
        check(NearbyPage.dynamicControl(top) == null)
        val home = page(nearby(active = "动态", popup = true, popupOffsetY = 100))
        check(NearbyPage.homeControl(home) == null)
        check(NearbyPage.homeControl(page(nearby(active = "动态", popup = true))) ==
            ScreenBounds(0,1486,144,1600))
        check(NearbyPage.homeControl(page(nearby(active = "动态", navigationClickable = false))) ==
            ScreenBounds(0,1486,144,1600))
        check(NearbyPage.homeControl(page(nearby(active = "动态", popup = true, popupOffsetY = 100,
            navigationClickable = false))) == null)
    }

    @Test fun popupCloseFailureAllowsSafeVisitAfterPhysicalDrain() {
        val root = nearby(rows = listOf(person(347,523)), popup = true, forward = false, listEnabled = false)
        var snapshot = page(root)
        val lease = OperationLease::class.java.getDeclaredConstructor(String::class.java,
            RuntimeGeneration::class.java, String::class.java).newInstance("nearby-browse", snapshot.generation, "popup-test")
        var auth: ChildAuthorization? = null
        var callback: ((ChildAuthorization, ChildResult) -> Unit)? = null
        var target: ((PageSnapshot) -> ScreenBounds?)? = null
        val requests = mutableListOf<GestureIntentRequest>()
        val facts = mutableListOf<String>()
        var grants = 0
        var now = 0L
        val runtime = Proxy.newProxyInstance(PublicRuntime::class.java.classLoader,
            arrayOf(PublicRuntime::class.java)) { _, method, args ->
            when (method.name) {
                "isCurrent" -> args[0] === (auth ?: lease)
                "isPageCurrent" -> args[0] === (auth ?: lease) && args[1] === snapshot
                "requestPage" -> {
                    val demand = args[1] as PageDemand
                    val existing = snapshot.takeIf { args[0] === (auth ?: lease) }
                    if (demand !is PageDemand.Independent && existing != null) {
                        existing.partialReason?.let { AccessibilityReadResult.Partial(existing, it, queryStage = existing.queryStage) }
                            ?: AccessibilityReadResult.Success(existing)
                    } else if (demand === PageDemand.Existing) AccessibilityReadResult.Rejected(ReadRejection.STALE)
                    else AccessibilityReadResult.Success(snapshot)
                }
                "gestureCoordinates" -> GestureCoordinateContext(0, 720, 1600, 1f, 0)
                "submitAction", "submitClosingNavigation" -> {
                    check(args[0] === lease && args[1] == snapshot.version)
                    val request = args[2] as GestureIntentRequest
                    requests += request
                    ActionResult.Submitted(request.id)
                }
                "reportPageFact" -> {
                    check(args[0] === lease && args[2] == RuntimeFactNature.ANOMALY)
                    facts += args[1] as String
                    Unit
                }
                "authorizeChild" -> {
                    check(args[0] === lease && args[1] == snapshot.version && auth == null)
                    val child = args[2] as ProfileVisitTransaction
                    @Suppress("UNCHECKED_CAST")
                    val consumer = args[3] as (ChildAuthorization, ChildResult) -> Unit
                    callback = consumer
                    grants++
                    ChildAuthorization::class.java.getDeclaredConstructor(String::class.java, String::class.java,
                        RuntimeGeneration::class.java, String::class.java, String::class.java, String::class.java)
                        .newInstance(lease.token, child.id, lease.generation, lease.businessId, "popup-child", lease.rootTaskId)
                        .also { auth = it }
                }
                else -> error("Unexpected runtime call: ${method.name}")
            }
        } as PublicRuntime
        val business = NearbyBrowseBusiness(runtime, { _, locate ->
            target = locate
            object : ProfileVisitTransaction {
                override val id = "test-profile"
                override fun advance(auth: ChildAuthorization) = Unit
            }
        }, Random(1), { now })
        business.execute(lease)
        val close = requests.single()
        check(close.description == "nearby-ad-close" && close.intent is GestureIntent.Tap)
        val tap = close.intent as GestureIntent.Tap
        check(tap.targetBounds.left == 620 && tap.targetBounds.top == 1353 &&
            tap.targetBounds.right == 680 && tap.targetBounds.bottom == 1413)
        business.onActionResult(RuntimeActionReceipt(lease, snapshot.version,
            GestureResult(close.id, GestureStatus.UNKNOWN)))
        snapshot = page(root).copy(version = 2L)
        business.execute(lease)
        check(grants == 0 && requests.size == 1)
        business.onActionChannelReleased("wrong")
        business.execute(lease)
        check(grants == 0 && requests.size == 1)
        business.onActionChannelReleased(close.id)
        business.execute(lease)
        check(grants == 1 && requests.size == 1)
        check(facts == listOf("NEARBY_AD_STILL_PRESENT_AFTER_CLOSE"))
        check(target?.invoke(snapshot) == ScreenBounds(30,347,690,523))
        check(target?.invoke(page(nearby(rows = listOf(person(347,523)),
            popup = true, popupOffsetY = -960))) == null)
        val child = checkNotNull(auth)
        now = 800_000L
        business.execute(lease)
        check(requests.size == 1)
        auth = null
        checkNotNull(callback)(child, ChildResult(ChildResult.Status.FAILED, true, "LOCAL_FAILURE"))
        snapshot = page(root).copy(version = 3L)
        business.execute(lease)
        business.execute(lease)
        check(requests.size == 2 && grants == 1 && requests.last().description == "nearby-close-dynamic")
    }

    @Test fun popupDisappearanceOrUnavailableCloseAllowsScroll() {
        for (closeEnabled in listOf(false, true)) {
            var snapshot = page(nearby(popup = true, popupCloseEnabled = closeEnabled))
            val lease = OperationLease::class.java.getDeclaredConstructor(String::class.java,
                RuntimeGeneration::class.java, String::class.java).newInstance("nearby-browse", snapshot.generation, "popup-scroll")
            val requests = mutableListOf<GestureIntentRequest>()
            val runtime = Proxy.newProxyInstance(PublicRuntime::class.java.classLoader,
                arrayOf(PublicRuntime::class.java)) { _, method, args ->
                when (method.name) {
                    "isCurrent" -> args[0] === lease
                    "isPageCurrent" -> args[0] === lease && args[1] === snapshot
                    "requestPage" -> {
                        val demand = args[1] as PageDemand
                        val existing = snapshot.takeIf { args[0] === lease }
                        if (demand !is PageDemand.Independent && existing != null) {
                            existing.partialReason?.let { AccessibilityReadResult.Partial(existing, it, queryStage = existing.queryStage) }
                                ?: AccessibilityReadResult.Success(existing)
                        } else if (demand === PageDemand.Existing) AccessibilityReadResult.Rejected(ReadRejection.STALE)
                        else AccessibilityReadResult.Success(snapshot)
                    }
                    "gestureCoordinates" -> GestureCoordinateContext(0, 720, 1600, 1f, 0)
                    "submitAction" -> {
                        requests += args[2] as GestureIntentRequest
                        ActionResult.Submitted(requests.last().id)
                    }
                    else -> error("Unexpected runtime call: ${method.name}")
                }
            } as PublicRuntime
            val business = NearbyBrowseBusiness(runtime, { _, _ -> error("No profile target") },
                Random(42), { 0L })
            business.execute(lease)
            if (closeEnabled) {
                val close = requests.single()
                check(close.description == "nearby-ad-close")
                business.onActionResult(RuntimeActionReceipt(lease, snapshot.version,
                    GestureResult(close.id, GestureStatus.COMPLETED)))
                snapshot = page(nearby()).copy(version = 2L)
                check(NearbyPage.advertisement(snapshot) == null)
                business.execute(lease)
                check(requests.size == 2)
            } else {
                check(requests.size == 1)
            }
            val swipe = requests.last().intent as GestureIntent.VerticalSwipe
            check(swipe.viewport.left == 0 && swipe.viewport.top == 156 &&
                swipe.viewport.right == 720 && swipe.viewport.bottom == if (closeEnabled) 1486 else 1310)
        }
    }

    @Test fun popupCloseDoesNotOwnTheRoundDeadline() {
        for (status in listOf(GestureStatus.COMPLETED, GestureStatus.NOT_DISPATCHED, GestureStatus.UNKNOWN)) {
            var snapshot = page(nearby(popup = true))
            val lease = OperationLease::class.java.getDeclaredConstructor(String::class.java,
                RuntimeGeneration::class.java, String::class.java).newInstance("nearby-browse", snapshot.generation, "popup-deadline")
            var now = 0L
            val requests = mutableListOf<GestureIntentRequest>()
            val facts = mutableListOf<String>()
            val runtime = Proxy.newProxyInstance(PublicRuntime::class.java.classLoader,
                arrayOf(PublicRuntime::class.java)) { _, method, args ->
                when (method.name) {
                    "isCurrent" -> args[0] === lease
                    "isPageCurrent" -> args[0] === lease && args[1] === snapshot
                    "requestPage" -> {
                        val demand = args[1] as PageDemand
                        val existing = snapshot.takeIf { args[0] === lease }
                        if (demand !is PageDemand.Independent && existing != null) {
                            existing.partialReason?.let { AccessibilityReadResult.Partial(existing, it, queryStage = existing.queryStage) }
                                ?: AccessibilityReadResult.Success(existing)
                        } else if (demand === PageDemand.Existing) AccessibilityReadResult.Rejected(ReadRejection.STALE)
                        else AccessibilityReadResult.Success(snapshot)
                    }
                    "gestureCoordinates" -> GestureCoordinateContext(0, 720, 1600, 1f, 0)
                    "submitAction", "submitClosingNavigation" -> {
                        requests += args[2] as GestureIntentRequest
                        ActionResult.Submitted(requests.last().id)
                    }
                    "reportPageFact" -> { facts += args[1] as String; Unit }
                    else -> error("Unexpected runtime call: ${method.name}")
                }
            } as PublicRuntime
            val business = NearbyBrowseBusiness(runtime, { _, _ -> error("No visit after expiry") },
                Random(42), { now })
            business.execute(lease)
            val close = requests.single()
            now = 800_000L
            business.execute(lease)
            check(requests.size == 1)
            business.onActionResult(RuntimeActionReceipt(lease, snapshot.version, GestureResult(close.id, status)))
            snapshot = page(nearby(popup = true, popupTextAvailable = false)).copy(version = 2L)
            business.execute(lease)
            check(requests.size == 1)
            if (status == GestureStatus.UNKNOWN) {
                check(facts.isEmpty())
                business.onActionChannelReleased(close.id)
                business.execute(lease)
                check(requests.size == 1)
            }
            check(facts.single() == if (status == GestureStatus.NOT_DISPATCHED)
                "NEARBY_AD_CLOSE_NOT_DISPATCHED" else "NEARBY_AD_CLOSE_UNCONFIRMED")
            snapshot = page(nearby(popup = true, popupOffsetY = -1260)).copy(version = 3L)
            business.execute(lease)
            check(requests.size == 1)
            snapshot = page(nearby(popup = true)).copy(version = 4L)
            business.execute(lease)
            check(requests.size == 2 && requests.last().description == "nearby-close-dynamic")
        }
    }

    @Test fun oneSwipeOneChildAndRealReturnBeforeNextSwipe() = verifyVisit(false)

    @Test fun totalStayExpiresInsideChildWithoutAbortingIt() = verifyVisit(true)

    @Test fun settledFailedSwipeDoesNotVetoCurrentProfile() {
        for (status in listOf(GestureStatus.CANCELLED, GestureStatus.UNKNOWN, GestureStatus.NOT_DISPATCHED)) {
            verifyVisit(false, status)
        }
    }

    @Test fun unavailableForwardSwipeAllowsCurrentProfile() {
        verifyVisit(false, forward = false)
        verifyVisit(false, forward = false, listEnabled = false)
    }

    private fun verifyVisit(
        expireDuringChild: Boolean,
        status: GestureStatus = GestureStatus.COMPLETED,
        forward: Boolean? = null,
        listEnabled: Boolean = true
    ) {
        val root = nearby(rows = listOf(person(347,523)), forward = forward, listEnabled = listEnabled)
        val initial = page(root)
        val lease = OperationLease::class.java.getDeclaredConstructor(String::class.java,
            RuntimeGeneration::class.java, String::class.java).newInstance("nearby-browse", initial.generation, "root-test")
        var snapshot = initial
        var sequence = initial.version
        var auth: ChildAuthorization? = null
        var callback: ((ChildAuthorization, ChildResult) -> Unit)? = null
        val requests = mutableListOf<GestureIntentRequest>()
        var advances = 0
        var grants = 0
        var now = 0L
        var endingFacts = 0
        var target: ((PageSnapshot) -> ScreenBounds?)? = null
        val runtime = Proxy.newProxyInstance(PublicRuntime::class.java.classLoader,
            arrayOf(PublicRuntime::class.java)) { _, method, args ->
            when (method.name) {
                "isCurrent" -> args[0] === (auth ?: lease)
                "isPageCurrent" -> args[0] === (auth ?: lease) && args[1] === snapshot
                "requestPage" -> {
                    val demand = args[1] as PageDemand
                    val existing = snapshot.takeIf { args[0] === (auth ?: lease) }
                    if (demand !is PageDemand.Independent && existing != null) {
                        existing.partialReason?.let { AccessibilityReadResult.Partial(existing, it, queryStage = existing.queryStage) }
                            ?: AccessibilityReadResult.Success(existing)
                    } else if (demand === PageDemand.Existing) AccessibilityReadResult.Rejected(ReadRejection.STALE)
                    else AccessibilityReadResult.Success(snapshot)
                }
                "gestureCoordinates" -> GestureCoordinateContext(0, 720, 1600, 1f, 0)
                "reportPageFact" -> {
                    check(args[0] === lease && args[2] == RuntimeFactNature.ANOMALY)
                    endingFacts++
                    Unit
                }
                "submitAction", "submitClosingNavigation" -> {
                    check(args[0] === lease && args[1] == snapshot.version)
                    val request = args[2] as GestureIntentRequest
                    requests += request
                    ActionResult.Submitted(request.id)
                }
                "authorizeChild" -> {
                    check(args[0] === lease && args[1] == snapshot.version && auth == null)
                    val child = args[2] as ProfileVisitTransaction
                    @Suppress("UNCHECKED_CAST")
                    val consumer = args[3] as (ChildAuthorization, ChildResult) -> Unit
                    callback = consumer
                    grants++
                    ChildAuthorization::class.java.getDeclaredConstructor(String::class.java, String::class.java,
                        RuntimeGeneration::class.java, String::class.java, String::class.java, String::class.java)
                        .newInstance(lease.token, child.id, lease.generation, lease.businessId, "child-$grants", lease.rootTaskId)
                        .also { auth = it }
                }
                else -> error("Unexpected runtime call: ${method.name}")
            }
        } as PublicRuntime
        val business = NearbyBrowseBusiness(runtime, { source, locate ->
            check(source(snapshot))
            target = locate
            object : ProfileVisitTransaction {
                override val id = "test-profile"
                override fun advance(auth: ChildAuthorization) { advances++ }
            }
        }, Random(1), { now })
        business.execute(lease)
        val beforeVisitRequests = if (listEnabled) 1 else 0
        if (listEnabled) {
            check(requests.size == 1 && requests[0].intent is GestureIntent.VerticalSwipe)
            business.execute(lease)
            check(grants == 0)
            business.onActionResult(RuntimeActionReceipt(lease, snapshot.version, GestureResult("wrong", GestureStatus.COMPLETED)))
            business.execute(lease)
            check(grants == 0)
            business.onActionResult(RuntimeActionReceipt(lease, snapshot.version, GestureResult(requests[0].id, status)))
            business.execute(lease)
            check(grants == 0)
            snapshot = initial.copy(version = ++sequence, capturedAtMillis = sequence * 600)
            if (status == GestureStatus.UNKNOWN) {
                business.execute(lease)
                check(grants == 0 && requests.size == 1)
                business.onActionChannelReleased("wrong")
                business.execute(lease)
                check(grants == 0 && requests.size == 1)
                business.onActionChannelReleased(requests.single().id)
            }
            business.execute(lease)
        }
        check(grants == 1 && advances == 1 && requests.size == beforeVisitRequests)
        check(target?.invoke(snapshot) == ScreenBounds(30,347,690,523))
        check(target?.invoke(page(nearby(rows = listOf(person(523,699))))) == null)
        if (expireDuringChild) now = 800_000L
        business.execute(lease)
        check(advances == 2 && requests.size == beforeVisitRequests && endingFacts == 0)
        val child = checkNotNull(auth)
        auth = null
        checkNotNull(callback)(child, ChildResult(ChildResult.Status.COMPLETED, true))
        snapshot = page(personal(false)).copy(version = ++sequence)
        business.execute(lease)
        check(requests.size == beforeVisitRequests)
        snapshot = page(nearby(rows = listOf(person(347,523)))).copy(version = ++sequence)
        business.execute(lease)
        business.execute(lease)
        if (expireDuringChild) {
            business.execute(lease)
            check(requests.size == beforeVisitRequests + 1 && grants == 1 && endingFacts == 0)
            check(requests.last().intent is GestureIntent.Tap)
        } else {
            check(requests.size == beforeVisitRequests + 1 && endingFacts == 0)
            check(requests.last().intent is GestureIntent.VerticalSwipe)
        }
    }

    @Test fun currentOuterListControlsForwardScrollWithoutChangingAdmission() {
        for (forward in listOf(true, false, null)) {
            val snapshot = page(nearby(rows = listOf(person(347,523)), forward = forward))
            val content = checkNotNull(NearbyPage.read(snapshot))
            check(NearbyPage.matches(snapshot) && content.people.isNotEmpty())
            check(content.scrollRegion == viewport)
        }
        val unmarked = page(nearby(scrollable = false, forward = false))
        check(NearbyPage.matches(unmarked) && NearbyPage.read(unmarked)?.scrollRegion == viewport)
        val disabled = page(nearby(listEnabled = false, scrollable = true, forward = true))
        check(NearbyPage.matches(disabled) && NearbyPage.read(disabled)?.scrollRegion == null)
        val hidden = page(nearby(listVisible = false, forward = true))
        check(NearbyPage.read(hidden) == null)
        val invalid = page(nearby(listBounds = ScreenBounds(0, 156, 0, 1486), forward = true))
        check(NearbyPage.read(invalid) == null)
        val nested = node("RecyclerView", bounds = ScreenBounds(30, 350, 690, 520),
            scrollable = true, forward = true)
        val unmarkedOuter = page(nearby(rows = listOf(nested), forward = false))
        check(NearbyPage.read(unmarkedOuter)?.scrollRegion == viewport)
        val blocked = page(nearby(rows = listOf(nested), listEnabled = false, forward = false))
        check(NearbyPage.read(blocked)?.scrollRegion == null)
    }

    @Test fun noProfileTargetUsesCurrentScrollOrWaitsUntilDeadline() {
        var snapshot = page(nearby(forward = true))
        val lease = OperationLease::class.java.getDeclaredConstructor(String::class.java,
            RuntimeGeneration::class.java, String::class.java).newInstance("nearby-browse", snapshot.generation, "no-target-test")
        var now = 0L
        val requests = mutableListOf<GestureIntentRequest>()
        val runtime = Proxy.newProxyInstance(PublicRuntime::class.java.classLoader,
            arrayOf(PublicRuntime::class.java)) { _, method, args ->
            when (method.name) {
                "isCurrent" -> args[0] === lease
                "isPageCurrent" -> args[0] === lease && args[1] === snapshot
                "requestPage" -> {
                    val demand = args[1] as PageDemand
                    val existing = snapshot.takeIf { args[0] === lease }
                    if (demand !is PageDemand.Independent && existing != null) {
                        existing.partialReason?.let { AccessibilityReadResult.Partial(existing, it, queryStage = existing.queryStage) }
                            ?: AccessibilityReadResult.Success(existing)
                    } else if (demand === PageDemand.Existing) AccessibilityReadResult.Rejected(ReadRejection.STALE)
                    else AccessibilityReadResult.Success(snapshot)
                }
                "gestureCoordinates" -> GestureCoordinateContext(0, 720, 1600, 1f, 0)
                "submitAction", "submitClosingNavigation" -> {
                    val request = args[2] as GestureIntentRequest
                    requests += request
                    ActionResult.Submitted(request.id)
                }
                else -> error("Unexpected runtime call: ${method.name}")
            }
        } as PublicRuntime
        val seed = 42
        val budget = Random(seed).nextLong(600L, 801L) * 1_000L
        val business = NearbyBrowseBusiness(runtime, { _, _ -> error("No valid profile target") },
            Random(seed), { now })
        business.execute(lease)
        check(requests.size == 1 && requests.last().intent is GestureIntent.VerticalSwipe)
        business.onActionResult(RuntimeActionReceipt(lease, snapshot.version,
            GestureResult(requests.last().id, GestureStatus.CANCELLED)))
        snapshot = snapshot.copy(version = 2L)
        business.execute(lease)
        check(requests.size == 2 && requests.last().intent is GestureIntent.VerticalSwipe)
        business.onActionResult(RuntimeActionReceipt(lease, snapshot.version,
            GestureResult(requests.last().id, GestureStatus.COMPLETED)))
        snapshot = page(nearby(forward = false, listEnabled = false)).copy(version = 3L)
        business.execute(lease)
        now = budget - 1L
        business.execute(lease)
        check(requests.size == 2)
        now = budget
        business.execute(lease)
        check(requests.size == 3 && requests.last().intent is GestureIntent.Tap)
    }

    @Test fun expiryWhileSwipePendingPreventsNewProfileAuthorization() {
        val initial = page(nearby(rows = listOf(person(347,523))))
        val lease = OperationLease::class.java.getDeclaredConstructor(String::class.java,
            RuntimeGeneration::class.java, String::class.java).newInstance("nearby-browse", initial.generation, "time-test")
        var snapshot = initial
        var now = 0L
        var facts = 0
        val requests = mutableListOf<GestureIntentRequest>()
        val runtime = Proxy.newProxyInstance(PublicRuntime::class.java.classLoader,
            arrayOf(PublicRuntime::class.java)) { _, method, args ->
            when (method.name) {
                "isCurrent" -> args[0] === lease
                "isPageCurrent" -> args[0] === lease && args[1] === snapshot
                "requestPage" -> {
                    val demand = args[1] as PageDemand
                    val existing = snapshot.takeIf { args[0] === lease }
                    if (demand !is PageDemand.Independent && existing != null) {
                        existing.partialReason?.let { AccessibilityReadResult.Partial(existing, it, queryStage = existing.queryStage) }
                            ?: AccessibilityReadResult.Success(existing)
                    } else if (demand === PageDemand.Existing) AccessibilityReadResult.Rejected(ReadRejection.STALE)
                    else AccessibilityReadResult.Success(snapshot)
                }
                "gestureCoordinates" -> GestureCoordinateContext(0, 720, 1600, 1f, 0)
                "submitAction", "submitClosingNavigation" -> {
                    val request = args[2] as GestureIntentRequest
                    requests += request
                    ActionResult.Submitted(request.id)
                }
                "reportPageFact" -> { facts++; Unit }
                else -> error("Unexpected runtime call: ${method.name}")
            }
        } as PublicRuntime
        val seed = 42
        val budget = Random(seed).nextLong(600L, 801L) * 1_000L
        check(budget in 600_000L..800_000L)
        val business = NearbyBrowseBusiness(runtime, { _, _ -> error("No new visit after deadline") },
            Random(seed), { now })
        business.execute(lease)
        now = budget - 1L
        business.execute(lease)
        check(requests.size == 1 && facts == 0)
        now = budget
        business.execute(lease)
        check(facts == 0) // In-flight action has not settled.
        business.onActionResult(RuntimeActionReceipt(lease, snapshot.version,
            GestureResult(requests.single().id, GestureStatus.COMPLETED)))
        snapshot = initial.copy(version = 2L)
        business.execute(lease)
        business.execute(lease)
        check(requests.size == 2 && facts == 0 && requests.last().intent is GestureIntent.Tap)
        val first = requests.last()
        business.onActionResult(RuntimeActionReceipt(lease, snapshot.version,
            GestureResult(first.id, GestureStatus.COMPLETED)))
        business.execute(lease)
        check(requests.size == 2)
        snapshot = page(nearby(active = "动态")).copy(version = 3L)
        business.execute(lease)
        check(requests.size == 3)
        val second = requests.last().intent as GestureIntent.DoubleTap
        check(second.targetBounds.left == 0 && second.targetBounds.top == 1486 &&
            second.targetBounds.right == 144 && second.targetBounds.bottom == 1600)
        business.execute(lease)
        check(requests.size == 3)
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
        val business = createNearbyBrowseBusiness(runtime()) { _, _ -> error("Admission must not construct a child") }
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
        val business = createNearbyBrowseBusiness(runtime()) { _, _ -> error("Admission must not construct a child") }
        for (root in listOf(nearby(active = "动态"), nearby(active = "AI小陌"),
                nearby(mainSelected = false), nearby(listPresent = false))) {
            check(business.admissionRejection(page(root)) != null)
        }
    }

    @Test fun coldStartOnPersonalPagesCannotAdmit() {
        val business = createNearbyBrowseBusiness(runtime()) { _, _ -> error("Admission must not construct a child") }
        check(business.admissionRejection(page(personal(false))) != null)
        check(business.admissionRejection(page(personal(true))) != null)
    }

    @Test fun incompleteOrForeignEvidenceCannotAdmit() {
        val business = createNearbyBrowseBusiness(runtime()) { _, _ -> error("Admission must not construct a child") }
        val root = nearby()
        check(business.admissionRejection(page(root, pkg = "other.app")) != null)
        check(business.admissionRejection(page(root, active = false)) != null)
        check(business.admissionRejection(page(root, partial = ReadRejection.BUDGET_NODES)) != null)
        check(business.admissionRejection(page(node("FrameLayout", truncated = true,
            children = listOf(root)))) != null)
        fun sampled(root: NodeSnapshot, cut: (NodeSnapshot) -> Boolean, unknown: Boolean = false,
                    classCut: Boolean = false, unrelatedClass: Boolean = false): PageSnapshot {
            val field = NodeSnapshot.FieldRead.COMPLETE
            fun copy(n: NodeSnapshot, index: Int): NodeSnapshot {
                val children = n.children.mapIndexed { i, child -> copy(child, i) }.toMutableList()
                if (index == -1) children += NodeSnapshot("android.widget.TextView", "unrelated", "prefix", null,
                    ScreenBounds(0, 0, 1, 1), false, false, emptyList(), true,
                    originalChildCount = 0, indexInParent = children.size,
                    classNameRead = if (unrelatedClass) NodeSnapshot.FieldRead.TRUNCATED else field,
                    viewIdRead = if (unknown) NodeSnapshot.FieldRead.UNKNOWN else field,
                    textRead = if (unrelatedClass) field else NodeSnapshot.FieldRead.TRUNCATED, contentDescriptionRead = field)
                val omitted = cut(n)
                val protected = n.editable || n.password
                return NodeSnapshot(n.className, n.viewId, n.text.takeUnless { protected },
                    n.contentDescription.takeUnless { protected }, n.bounds, n.visibleToUser, n.clickable,
                    children, omitted || children.any { it.truncated }, editable = n.editable,
                    enabled = n.enabled, password = n.password, longClickable = n.longClickable,
                    scrollable = n.scrollable, selected = n.selected, canScrollForward = n.canScrollForward,
                    canScrollBackward = n.canScrollBackward, focusable = n.focusable, hasClickAction = n.hasClickAction,
                    originalChildCount = children.size, indexInParent = index,
                    classNameRead = if (omitted && classCut) NodeSnapshot.FieldRead.TRUNCATED else field, viewIdRead = field,
                    textRead = if (protected) NodeSnapshot.FieldRead.SUPPRESSED
                        else if (omitted && !classCut) NodeSnapshot.FieldRead.TRUNCATED else field,
                    contentDescriptionRead = if (protected) NodeSnapshot.FieldRead.SUPPRESSED else field)
            }
            return page(copy(root, -1), partial = ReadRejection.BUDGET_FIELD)
                .copy(windowRevisionAfterCapture = 1L, windowRevisionAtDeliveryCheck = 1L)
        }
        val local = sampled(root, { false })
        check(business.admissionRejection(local) == null && NearbyPage.read(local) != null)
        val classOutside = sampled(root, { false }, unrelatedClass = true)
        check(business.admissionRejection(classOutside) == null && NearbyPage.read(classOutside) != null)
        val classList = sampled(root, { it.className?.substringAfterLast('.') == "RecyclerView" &&
            it.bounds == viewport && it.visibleToUser }, classCut = true)
        check(!NearbyPage.matches(classList))
        val peopleRoot = nearby(rows = listOf(person(200, 400)))
        val completePerson = checkNotNull(NearbyPage.read(sampled(peopleRoot, { false })))
        check(completePerson.people.size == 1)
        val classRow = sampled(peopleRoot, { it.className?.substringAfterLast('.') == "TextView" &&
            it.text == "匿名样本" }, classCut = true)
        check(NearbyPage.matches(classRow) && NearbyPage.read(classRow) == null)
        check(NearbyPage.target(classRow, completePerson.people.single()) == null)
        check(!NearbyPage.matches(sampled(root, { it.selected && it.viewId?.endsWith("/tab_title") == true }, classCut = true)))
        check(business.admissionRejection(sampled(nearby(active = "动态"), { false })) == "NEARBY_HOME_UNCONFIRMED")
        val unknownTitle = sampled(root, { it.selected && it.viewId?.endsWith("/tab_title") == true })
        check(business.admissionRejection(unknownTitle) == com.freedom.runtime.api.RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN)
        check(business.admissionRejection(sampled(root, { false }, unknown = true)) ==
            com.freedom.runtime.api.RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN)
        check(business.admissionRejection(local.copy(windowRevisionAtDeliveryCheck = 2L)) ==
            com.freedom.runtime.api.RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN)
        val unknownAd = sampled(nearby(popup = true), { it.text == "帮我找" })
        check(NearbyPage.matches(unknownAd))
        check(NearbyPage.advertisement(unknownAd)?.close == null)
        check(NearbyPage.read(unknownAd)?.scrollRegion == null)
        check(NearbyPage.dynamicControl(unknownAd) == null)
    }
}
