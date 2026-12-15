package com.freedom.business.dynamicbrowsing

import com.freedom.accessibility.api.*
import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ReadRejection
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.WindowSnapshot
import com.freedom.core.accessibility.gesture.GestureCoordinateContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.GestureApi
import com.freedom.gesture.api.GestureListener
import com.freedom.gesture.api.GestureRequestGuard
import com.freedom.gesture.api.GestureResult
import com.freedom.transactions.dynamic.DynamicDetailTransaction
import com.freedom.gesture.api.GestureStatus
import com.freedom.ocr.OcrRecognition
import android.os.Looper
import org.junit.Before
import org.junit.After
import org.junit.Test
import org.mockito.MockedStatic
import org.mockito.Mockito
import java.lang.reflect.Proxy
import com.freedom.reading.ListReadingAction
import com.freedom.reading.ListReadingPlan
import com.freedom.reading.ReadingPolicy
import kotlin.random.Random
import com.freedom.transactions.dynamic.valid

class DynamicFeedTest {
    // Only Android's thread identity is simulated. Production execute and its guards still run.
    private var workerLooper: MockedStatic<Looper>? = null

    @Before fun bindWorkerLooper() {
        val main = Mockito.mock(Looper::class.java)
        val platform = Mockito.mockStatic(Looper::class.java)
        workerLooper = platform
        platform.`when`<Looper> { Looper.getMainLooper() }.thenReturn(main)
        platform.`when`<Looper?> { Looper.myLooper() }.thenReturn(null)
    }

    @After fun releaseWorkerLooper() {
        workerLooper?.close()
    }

    private val window = ScreenBounds(0, 0, 720, 1600)

    private fun snapshot(root: NodeSnapshot, version: Long = 1, at: Long = 1_000,
                         bounds: ScreenBounds = window, partial: ReadRejection? = null): PageSnapshot {
        val status = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
            AccessibilityTarget("com.immomo.momo"), 1, 1, true, windowRevision = version)
        return PageSnapshot(WindowSnapshot(1, "com.immomo.momo", 1, bounds, true, true),
            root, version, at, status, status, partial)
    }

    private fun fixture(name: String): NodeSnapshot {
        val rows = checkNotNull(javaClass.getResourceAsStream("/$name.tsv")).bufferedReader().use { it.readLines() }
        var index = 0
        fun parse(): NodeSnapshot {
            val fields = rows[index++].split('\t', limit = 6)
            val depth = fields[0].toInt()
            val (l, t, r, b) = fields[3].split(',').map(String::toInt)
            val flags = fields[4]
            val children = mutableListOf<NodeSnapshot>()
            while (index < rows.size && rows[index].substringBefore('\t').toInt() > depth) children += parse()
            return NodeSnapshot(fields[1].ifBlank { null }, fields[2].ifBlank { null }, fields[5].ifBlank { null }, null,
                ScreenBounds(l, t, r, b), 'v' in flags, 'c' in flags, children, false,
                editable = 'i' in flags, enabled = 'e' in flags, longClickable = 'l' in flags,
                scrollable = 'r' in flags, selected = 's' in flags, canScrollForward = 'f' in flags,
                canScrollBackward = 'b' in flags, hasClickAction = 'a' in flags)
        }
        return parse().also { check(index == rows.size) }
    }

    private fun NodeSnapshot.copyNode(
        children: List<NodeSnapshot> = this.children, text: String? = this.text,
        bounds: ScreenBounds = this.bounds, selected: Boolean = this.selected,
        forward: Boolean? = this.canScrollForward, scrollable: Boolean = this.scrollable,
        editable: Boolean = this.editable, visible: Boolean = this.visibleToUser,
        enabled: Boolean = this.enabled, clickable: Boolean = this.clickable
    ) = NodeSnapshot(className, viewId, text, contentDescription, bounds, visible, clickable, children,
        truncated, editable, enabled, password, longClickable, scrollable, selected, forward, canScrollBackward,
        focusable, hasClickAction)

    private fun NodeSnapshot.transform(f: (NodeSnapshot) -> NodeSnapshot): NodeSnapshot =
        f(copyNode(children = children.map { it.transform(f) }))

    private fun NodeSnapshot.isList() = className?.endsWith("RecyclerView") == true && visibleToUser && bounds.valid()

    @Test fun realFeedAndMixedRowsUsePositiveStructure() {
        val feed = checkNotNull(DynamicFeed.read(snapshot(fixture("feed"))))
        check(feed.cards.map { it.slot } == listOf(0, 1))
        check(feed.cards[0].safeRegions == listOf(ScreenBounds(30, 302, 690, 343),
            ScreenBounds(30, 359, 246, 575), ScreenBounds(252, 359, 468, 575),
            ScreenBounds(30, 580, 246, 796), ScreenBounds(252, 580, 468, 796)))
        val reduced = fixture("feed").transform { n ->
            when {
                n.kindForTest("ViewGroup") && n.bounds == ScreenBounds(0, 186, 720, 286) ->
                    n.copyNode(children = emptyList())
                n.bounds == ScreenBounds(0, 156, 720, 957) ||
                    n.bounds.top == 859 && n.bounds.bottom == 939 -> n.copyNode(clickable = false)
                else -> n
            }
        }
        check(DynamicFeed.read(snapshot(reduced))?.cards == feed.cards)
        val withoutInteractions = reduced.transform { n ->
            if (n.kindForTest("ViewGroup") && n.bounds == ScreenBounds(0, 859, 720, 939))
                n.copyNode(children = emptyList()) else n
        }
        check(DynamicFeed.read(snapshot(withoutInteractions))?.cards?.map { it.slot } == listOf(1))
        val ad = checkNotNull(DynamicFeed.read(snapshot(fixture("mixed-ad"))))
        check(ad.cards.map { it.slot } == listOf(2))
        val room = checkNotNull(DynamicFeed.read(snapshot(fixture("mixed-room"))))
        check(room.cards.map { it.slot } == listOf(2))
        for (card in room.cards) for (region in card.safeRegions) check(region.intersect(room.viewport) == region)
    }

    @Test fun admissionDoesNotRequireTextCardsOrScrollability() {
        val empty = fixture("feed").transform {
            when {
                it.isList() -> it.copyNode(children = emptyList(), forward = false, scrollable = false)
                else -> it.copyNode(text = null)
            }
        }
        val feed = checkNotNull(DynamicFeed.read(snapshot(empty)))
        check(feed.cards.isEmpty())
        check(DynamicFeed.matches(snapshot(empty)))
        check(feed.scrollRegion != null)
        val nested = fixture("feed").transform { n ->
            if (n.isList()) n.copyNode(children = n.children + NodeSnapshot(
                "androidx.recyclerview.widget.RecyclerView", null, null, null, n.bounds,
                true, false, emptyList(), false, enabled = true, scrollable = true
            )) else n
        }
        check(DynamicFeed.read(snapshot(nested)) != null)
        val textless = fixture("feed").transform { it.copyNode(text = null) }
        check(DynamicFeed.read(snapshot(textless))?.cards?.size == 2)
        val wrongTab = fixture("feed").transform {
            if (it.viewId?.endsWith("/tab_title") == true) it.copyNode(selected = it.text == "附近") else it
        }
        check(DynamicFeed.read(snapshot(wrongTab)) == null)
        check(DynamicFeed.nearbySelected(snapshot(wrongTab)))
        check(DynamicFeed.read(snapshot(fixture("feed"), partial = ReadRejection.BUDGET_NODES)) == null)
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
            return snapshot(copy(root, -1), partial = ReadRejection.BUDGET_FIELD)

        }
        val raw = fixture("feed")
        val local = sampled(raw, { false })
        check(DynamicFeed.matches(local) && DynamicFeed.read(local) != null)
        // Preserve identity proof for the selected card, not for the whole swipe viewport.
        val original = checkNotNull(DynamicFeed.read(snapshot(raw)))
        val first = original.cards.first()
        val second = original.cards.last()
        val firstLabel = ScreenBounds(126, 196, 306, 237)
        val secondLabel = ScreenBounds(126, 997, 350, 1038)
        val missingSecond = sampled(raw, { it.clickable && it.bounds == secondLabel })
        val missingFirst = sampled(raw, { it.clickable && it.bounds == firstLabel })
        val missingBoth = sampled(raw, { it.clickable && it.bounds in listOf(firstLabel, secondLabel) })
        val secondCut = checkNotNull(DynamicFeed.read(missingSecond))
        val firstCut = checkNotNull(DynamicFeed.read(missingFirst))
        val bothCut = checkNotNull(DynamicFeed.read(missingBoth))
        check(listOf(secondCut, firstCut, bothCut).all { it.scrollRegion == original.scrollRegion })
        check(secondCut.cards == listOf(first) && firstCut.cards == listOf(second))
        check(bothCut.cards.isEmpty())
        check(secondCut.regionsFor(first, original.shape) == first.safeRegions)
        check(firstCut.regionsFor(second, original.shape) == second.safeRegions)
        check(firstCut.regionsFor(first, original.shape)?.isNotEmpty() != true)
        check(secondCut.regionsFor(second, original.shape)?.isNotEmpty() != true)
        val changed = raw.transform {
            if (it.clickable && it.bounds == firstLabel) it.copyNode(text = "changed-identity") else it
        }
        val changedFirst = checkNotNull(DynamicFeed.read(sampled(changed, { it.clickable && it.bounds == secondLabel })))
        check(changedFirst.regionsFor(first, original.shape) == null)
        // The real business and its fresh target locator both consume the legal swipe region.
        val h = FeedHarness(missingBoth)
        val seed = seedFor(ListReadingAction.SWIPE)
        val swipePlan = homePlan(seed)
        val scrollBusiness = DynamicBrowsingBusiness(h.platform, h.gesture, clock = { h.now }, factClock = { h.page.capturedAtMillis }, random = Random(seed), observe = h.observe)
        check(scrollBusiness.advance(h.live, h.page) == ListStep.Waiting)
        h.now = 1_000L + swipePlan.actions.first().timing.startOffsetMs
        check(scrollBusiness.advance(h.live, h.page) == ListStep.Scrolling)
        check(h.requests.single().intent is GestureIntent.VerticalSwipe)
        val swipe = h.requests.single().intent as GestureIntent.VerticalSwipe
        check(swipe.viewport.let { ScreenBounds(it.left, it.top, it.right, it.bottom) } == original.scrollRegion)
        check(h.permits(missingBoth.copy(version = 2)))
        check(h.permits(missingSecond.copy(version = 3)))
        val classOutside = sampled(raw, { false }, unrelatedClass = true)
        check(DynamicFeed.matches(classOutside) && DynamicFeed.read(classOutside) != null)
        val classPager = sampled(raw, { it.viewId?.endsWith("/pagertabcontent") == true }, classCut = true)
        check(!DynamicFeed.matches(classPager))
        val classList = sampled(raw, { it.isList() }, classCut = true)
        check(DynamicFeed.matches(classList) && DynamicFeed.read(classList) == null)
        check(!DynamicFeed.matches(sampled(raw, { it.selected && it.viewId?.endsWith("/tab_title") == true }, classCut = true)))
        val foreign = sampled(wrongTab, { false })
        check(!DynamicFeed.matches(foreign) && DynamicFeed.nearbySelected(foreign))
        val partialTitle = sampled(raw, { it.selected && it.viewId?.endsWith("/tab_title") == true })
        check(!DynamicFeed.matches(partialTitle) && !DynamicFeed.nearbySelected(partialTitle))
        check(!DynamicFeed.matches(sampled(raw, { false }, unknown = true)))
        check(!DynamicFeed.matches(local.copy(finishedStatus = local.finishedStatus.copy(windowRevision = 2L))))
        val business = DynamicBrowsingBusiness(unused(AccessibilityClient::class.java), unused(GestureApi::class.java))
        check(business.admissionRejection(local) == null)
        check(business.admissionRejection(foreign) == "DYNAMIC_HOME_UNCONFIRMED")
        check(business.admissionRejection(partialTitle) == "ADMISSION_EVIDENCE_UNKNOWN")
    }

    @Test fun homeIdentityDoesNotDependOnNavigationOrListUsability() {
        val raw = fixture("feed")
        val disabled = raw.transform { node ->
            if (node.viewId?.substringAfterLast('/') in setOf("appbar_id", "tablayout_id",
                    "maintab_bottom_container", "maintab_layout_nearby", "tab_title"))
                node.copyNode(visible = false, enabled = false, bounds = ScreenBounds(0, 0, 0, 0))
            else node
        }
        check(DynamicFeed.matches(snapshot(disabled)))
        val hiddenList = disabled.transform { node ->
            if (node.isList()) node.copyNode(visible = false, enabled = false) else node
        }
        check(DynamicFeed.matches(snapshot(hiddenList)))
        check(DynamicFeed.read(snapshot(hiddenList)) == null)
        val wrong = disabled.transform { node ->
            if (node.viewId?.endsWith("/tab_title") == true)
                node.copyNode(selected = node.text == "附近") else node
        }
        check(!DynamicFeed.matches(snapshot(wrong)))
        check(DynamicFeed.nearbySelected(snapshot(wrong)))
        check(!DynamicFeed.matches(snapshot(fixture("video"))))
        check(!DynamicFeed.matches(snapshot(raw, partial = ReadRejection.BUDGET_NODES)))
    }

    @Test fun positiveRegionsExcludeIndependentControlsAndScaleWithEvidence() {
        val raw = fixture("feed")
        val overlay = NodeSnapshot("android.widget.FrameLayout", null, null, null,
            ScreenBounds(200, 300, 500, 450), true, true, emptyList(), false, enabled = true)
        val covered = raw.copyNode(children = raw.children + overlay)
        val feed = checkNotNull(DynamicFeed.read(snapshot(covered)))
        check(feed.cards.first().safeRegions.none { it.intersect(overlay.bounds) != null })
        check(feed.cards.first().safeRegions.isNotEmpty())
        val nonTarget = raw.transform { n ->
            if (n.bounds == ScreenBounds(30, 359, 246, 575) && n.kindForTest("FrameLayout"))
                n.copyNode(clickable = false) else n
        }
        check(DynamicFeed.read(snapshot(nonTarget))?.cards?.first()?.safeRegions?.none {
            it.intersect(ScreenBounds(30, 359, 246, 575)) != null
        } == true)
        val all = overlay.copyNode(bounds = window)
        check(DynamicFeed.read(snapshot(raw.copyNode(children = raw.children + all)))?.cards?.isEmpty() == true)
        val scaled = raw.transform { n -> n.copyNode(bounds = n.bounds.let {
            ScreenBounds(it.left * 2, it.top * 2, it.right * 2, it.bottom * 2)
        }) }
        val larger = checkNotNull(DynamicFeed.read(snapshot(scaled, bounds = ScreenBounds(0, 0, 1440, 3200))))
        check(larger.cards.first().safeRegions.first() == ScreenBounds(60, 604, 1380, 686))
        val textOnly = raw.transform { n ->
            if (n.kindForTest("ViewGroup") && n.bounds == ScreenBounds(0, 302, 720, 796)) {
                n.copyNode(children = n.children.take(1))
            } else n
        }
        check(DynamicFeed.read(snapshot(textOnly))?.cards?.first()?.safeRegions == listOf(ScreenBounds(30, 302, 690, 343)))
    }

    @Test fun selectedRowReconfirmationIgnoresOtherRowsButNeverSubstitutesTarget() {
        val raw = fixture("feed")
        val original = checkNotNull(DynamicFeed.read(snapshot(raw)))
        val selected = original.cards.first()

        fun changedRow(slot: Int): DynamicFeed {
            val changed = raw.transform { node ->
                if (node.isList()) node.copyNode(children = node.children.mapIndexed { i, row ->
                    if (i == slot) row.copyNode(bounds = row.bounds.let {
                        ScreenBounds(it.left, it.top, it.right, it.bottom - 1)
                    }) else row
                }) else node
            }
            return checkNotNull(DynamicFeed.read(snapshot(changed, 2)))
        }

        val otherChanged = changedRow(1)
        check(otherChanged.shape != original.shape)
        check(otherChanged.regionsFor(selected, original.shape) == selected.safeRegions)
        val targetChanged = changedRow(selected.slot)
        check(targetChanged.regionsFor(selected, original.shape) == null)

        val cover = NodeSnapshot("android.widget.FrameLayout", null, null, null,
            window, true, true, emptyList(), false, enabled = true)
        val covered = checkNotNull(DynamicFeed.read(snapshot(raw.copyNode(children = raw.children + cover), 3)))
        check(covered.regionsFor(selected, original.shape) == emptyList<ScreenBounds>())
        check(targetChanged.copy(loading = true).regionsFor(selected, original.shape) == emptyList<ScreenBounds>())
    }

    private fun homePlan(seed: Int): ListReadingPlan {
        val random = Random(seed)
        return ReadingPolicy.listPlan(random.nextLong(120_000L, 300_001L), 1800L, 1000L, random)
    }

    private fun seedFor(vararg firstActions: ListReadingAction): Int =
        (0..1000).first { seed ->
            homePlan(seed).actions.take(firstActions.size).map { it.action } == firstActions.toList()
        }

    @Test fun scheduledClicksRequireReturnAndMayRevisitSameVisibleCard() {
        val h = FeedHarness(snapshot(fixture("mixed-ad")))
        val seed = seedFor(ListReadingAction.CLICK, ListReadingAction.CLICK)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.platform, h.gesture, clock = { h.now }, factClock = { h.page.capturedAtMillis }, random = Random(seed), observe = h.observe)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        check(h.reads == 0) // Entry is supplied; no physical read to discover it.
        h.now = 1_000L + plan.actions[0].timing.startOffsetMs
        val first = business.advance(h.live, h.page) as ListStep.Selected
        check(h.reads == 0) // Scheduled decision consumes the supplied fact.
        check(first.card.slot == 2)
        check(first.shape == checkNotNull(DynamicFeed.read(first.page)).shape)
        check(!business.acceptReturned(h.live, first, DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.FAILED, false), h.page))
        check(business.acceptReturned(h.live, first, DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.COMPLETED, true), h.page))
        check(!business.acceptReturned(h.live, first, DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.COMPLETED, true), h.page))
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        h.now = 1_000L + plan.actions[1].timing.startOffsetMs
        val second = business.advance(h.live, h.page) as ListStep.Selected
        check(second.card == first.card)
        // A failed but actually returned detail consumes a time slot, not a successful read.
        check(business.acceptReturned(h.live, second, DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.FAILED, true), h.page))
        check(h.completed == 0 && h.requests.isEmpty())
    }

    private fun <T> unused(type: Class<T>): T = type.cast(
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
            error("Unexpected admission dependency: ${method.name}")
        })

    /** Detached platform facts and actual request listeners; no business controller. */
    private class FeedHarness(var page: PageSnapshot) {
        val live = { true }
        val requests = mutableListOf<GestureIntentRequest>()
        var now = 1_000L
        var completed = 0
        val observe: (String, String, String?) -> Unit = { reason, _, _ ->
            if (reason == "ROUND_COMPLETE") completed++
        }
        var refresh: (() -> PageSnapshot)? = null
        fun fact(): PageSnapshot {
            refresh?.invoke()?.let { page = it }
            return page
        }
        var reads = 0
        val factDemands = mutableListOf<Long>()
        var onSubmit: ((GestureIntentRequest) -> Unit)? = null
        private val listeners = mutableMapOf<String, GestureListener>()
        private val guards = mutableMapOf<String, GestureRequestGuard>()
        val platform = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader, arrayOf(AccessibilityClient::class.java)) { _, method, args ->
            when (method.name) {
                "status" -> page.finishedStatus
                "requirePageFact" -> { factDemands += (args[0] as Long); null }
                "readPage", "receivePageFact" -> {
                    reads++
                    refresh?.invoke()?.let { page = it }
                    page.partialReason?.let { AccessibilityReadResult.Partial(page, it) } ?: AccessibilityReadResult.Success(page)
                }
                "validateActionWindow" -> AccessibilityReadResult.Success(null)
                else -> error("Unexpected feed platform call: ${method.name}")
            }
        } as AccessibilityClient
        private fun area(request: GestureIntentRequest) = when (val intent = request.intent) {
            is GestureIntent.Tap -> intent.targetBounds
            is GestureIntent.VerticalSwipe -> intent.viewport
            else -> error("Unexpected feed gesture")
        }
        val gesture = object : GestureApi {
            override fun coordinates() = GestureCoordinateContext(0, 720, 1600, 1f, 0)
            override fun submit(request: GestureIntentRequest, guard: GestureRequestGuard,
                                listener: GestureListener): Boolean {
                requests += request
                guards[request.id] = guard
                listeners[request.id] = listener
                if (guard.dispatchIfAllowed(request, area(request), 0) { mark -> mark(); true })
                    onSubmit?.invoke(request)
                else receipt(request.id, GestureStatus.NOT_DISPATCHED)
                return true
            }
            override fun cancel(id: String) = false
            override fun close() = Unit
        }
        fun permits(candidate: PageSnapshot): Boolean {
            val request = requests.last()
            val before = page
            page = candidate
            return try {
                checkNotNull(guards[request.id]).dispatchIfAllowed(request, area(request), 0) { mark -> mark(); true }
            } finally { page = before }
        }
        fun receipt(id: String, status: GestureStatus, drain: Boolean = true, reportedId: String = id) {
            checkNotNull(listeners[id]).onResult(GestureResult(reportedId, status))
            if (drain) drained(id)
        }
        fun drained(id: String) { checkNotNull(listeners.remove(id)).onDrained(id); guards.remove(id) }
    }

    @Test fun directScrollWaitsForReceiptAndFreshViewport() {
        val root = fixture("feed").transform {
            if (it.isList()) it.copyNode(forward = false, scrollable = false) else it
        }
        val h = FeedHarness(snapshot(root))
        val seed = seedFor(ListReadingAction.SWIPE, ListReadingAction.CLICK)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.platform, h.gesture, clock = { h.now }, factClock = { h.page.capturedAtMillis }, random = Random(seed), observe = h.observe)
        check(business.admissionRejection(h.page) == null)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        h.now = 1_000L + plan.actions[0].timing.startOffsetMs
        check(business.advance(h.live, h.page) == ListStep.Scrolling)
        val request = h.requests.single()
        check((request.intent as GestureIntent.VerticalSwipe).direction == VerticalSwipeDirection.UP)
        val region = checkNotNull(DynamicFeed.read(h.page)?.scrollRegion)
        val swipe = request.intent as GestureIntent.VerticalSwipe
        check(swipe.viewport.let { ScreenBounds(it.left, it.top, it.right, it.bottom) } == region)
        check(h.permits(snapshot(root, 2)))
        check(h.permits(snapshot(fixture("feed"), 3)))
        val disabled = root.transform { if (it.isList()) it.copyNode(enabled = false) else it }
        check(!h.permits(snapshot(disabled, 4)))
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        h.receipt(request.id, GestureStatus.COMPLETED, drain = false, reportedId = "wrong")
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        h.receipt(request.id, GestureStatus.COMPLETED)
        val readsBefore = h.reads
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        check(h.factDemands == listOf(1L) && h.reads == readsBefore)
        h.page = snapshot(fixture("mixed-ad"), 2, 2_000)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        h.now = 1_000L + plan.actions[1].timing.startOffsetMs
        check((business.advance(h.live, h.page) as ListStep.Selected).card.slot == 2)
        check(h.requests.size == 1)
    }

    @Test fun settledScrollUsesCurrentUnchangedViewportForNextSlot() {
        val root = fixture("feed")
        val h = FeedHarness(snapshot(root))
        val seed = seedFor(ListReadingAction.SWIPE, ListReadingAction.CLICK)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.platform, h.gesture, clock = { h.now }, factClock = { h.page.capturedAtMillis }, random = Random(seed), observe = h.observe)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        h.now = 1_000L + plan.actions[0].timing.startOffsetMs
        check(business.advance(h.live, h.page) == ListStep.Scrolling)
        val request = h.requests.single()
        h.receipt(request.id, GestureStatus.COMPLETED)
        h.page = snapshot(root, 2, 2_000)
        h.now = 1_000L + plan.actions[1].timing.startOffsetMs
        // No changed geometry or second stable snapshot is needed for a new legal slot.
        val readsBefore = h.reads
        check(business.advance(h.live, h.page) is ListStep.Selected)
        check(h.reads == readsBefore)
        check(h.requests.size == 1 && h.completed == 0)
    }

    @Test fun expiredRootWaitsForPhysicalDrainButNotFeedProgress() {
        val root = fixture("feed")
        val unavailable = root.transform { if (it.isList()) it.copyNode(visible = false) else it }
        val h = FeedHarness(snapshot(root))
        val seed = seedFor(ListReadingAction.SWIPE)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.platform, h.gesture, clock = { h.now }, factClock = { h.page.capturedAtMillis }, random = Random(seed), observe = h.observe)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        h.now = 1_000L + plan.actions.first().timing.startOffsetMs
        check(business.advance(h.live, h.page) == ListStep.Scrolling)
        val request = h.requests.single()
        val version = h.page.version
        h.now = 1_000L + plan.totalMs
        h.page = snapshot(unavailable, 2, 2_000)
        check(DynamicFeed.matches(h.page) && DynamicFeed.read(h.page) == null)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        h.receipt(request.id, GestureStatus.UNKNOWN, drain = false)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        h.drained(request.id)
        // The root page is current and the old physical slot is drained.
        // Missing list geometry cannot veto the independently due closing navigation.
        check(business.advance(h.live, h.page) == ListStep.Finishing)
        check(h.requests.size == 1 && h.completed == 0)
    }

    @Test fun temporarilyUnavailableScrollDoesNotConsumeSlotOrCompleteVisit() {
        val root = fixture("feed")
        // Preserve the original wait/retry protection when neither operation is legal.
        val unavailable = root.transform {
            if (it.isList()) it.copyNode(children = emptyList(), enabled = false) else it
        }
        val h = FeedHarness(snapshot(unavailable))
        val seed = seedFor(ListReadingAction.SWIPE)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.platform, h.gesture, clock = { h.now }, factClock = { h.page.capturedAtMillis }, random = Random(seed), observe = h.observe)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        h.now = 1_000L + plan.actions.first().timing.startOffsetMs
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        h.page = snapshot(unavailable, 2, 2_000)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        h.page = snapshot(unavailable, 3, 3_000)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        check(h.completed == 0 && h.requests.isEmpty())
        // The same still-due action may run when the live list has a usable region.
        h.page = snapshot(root, 4, 4_000)
        check(business.advance(h.live, h.page) == ListStep.Scrolling)
        check(h.completed == 0 && h.requests.size == 1)
    }

    @Test fun unscrollableFeedSelectsLegalCardAtSwipeSlot() {
        val root = fixture("mixed-ad").transform {
            if (it.isList()) it.copyNode(enabled = false) else it
        }
        val h = FeedHarness(snapshot(root))
        val seed = seedFor(ListReadingAction.SWIPE, ListReadingAction.CLICK)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.platform, h.gesture, clock = { h.now }, factClock = { h.page.capturedAtMillis }, random = Random(seed), observe = h.observe)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        h.now = 1_000L + plan.actions.first().timing.startOffsetMs
        val selected = business.advance(h.live, h.page) as ListStep.Selected
        check(selected.card.slot == 2 && h.requests.isEmpty())
        check(!business.acceptReturned(h.live, selected, DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.FAILED, false), h.page))
        check(business.acceptReturned(h.live, selected, DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.FAILED, true), h.page))
        check(business.advance(h.live, h.page) == ListStep.Waiting && h.completed == 0)
        h.now = 1_000L + plan.actions[1].timing.startOffsetMs
        check((business.advance(h.live, h.page) as ListStep.Selected).card.slot == 2)
    }

    // Derived from the existing mixed advertising/live-room fixtures by removing
    // their known legal dynamic row, not by inventing a new content recognizer.
    private fun nonDynamicRowsOnly(name: String): NodeSnapshot = fixture(name).transform {
        if (it.isList() && it.bounds == ScreenBounds(0, 156, 720, 1486))
            it.copyNode(children = it.children.filterIndexed { index, _ -> index != 2 })
        else it
    }

    @Test fun nonDynamicRowsUseSwipeAtClickSlot() {
        for (name in listOf("mixed-ad", "mixed-room")) {
            val root = nonDynamicRowsOnly(name)
            val h = FeedHarness(snapshot(root))
            val feed = checkNotNull(DynamicFeed.read(h.page))
            check(feed.cards.isEmpty() && feed.scrollRegion != null)
            val seed = seedFor(ListReadingAction.CLICK, ListReadingAction.CLICK)
            val plan = homePlan(seed)
            val business = DynamicBrowsingBusiness(h.platform, h.gesture, clock = { h.now }, factClock = { h.page.capturedAtMillis }, random = Random(seed), observe = h.observe)
            check(business.advance(h.live, h.page) == ListStep.Waiting)
            h.now = 1_000L + plan.actions.first().timing.startOffsetMs
            check(business.advance(h.live, h.page) == ListStep.Scrolling)
            val request = h.requests.single()
            check((request.intent as GestureIntent.VerticalSwipe).direction == VerticalSwipeDirection.UP)
            check(business.advance(h.live, h.page) == ListStep.Waiting)
            h.receipt(request.id, GestureStatus.COMPLETED)
            h.page = snapshot(fixture("mixed-ad"), 2, 2_000)
            h.now = 1_000L + plan.actions[1].timing.startOffsetMs
            check((business.advance(h.live, h.page) as ListStep.Selected).card.slot == 2)
            check(h.requests.size == 1 && h.completed == 0)
        }
    }

    @Test fun substitutedSwipeDoesNotExceedOriginalRoundBudget() {
        val h = FeedHarness(snapshot(nonDynamicRowsOnly("mixed-room")))
        val seed = (0..1000).first {
            val plan = homePlan(it)
            plan.actions.lastOrNull()?.let { last ->
                last.action == ListReadingAction.CLICK && last.timing.startOffsetMs <= plan.totalMs - 1500L
            } == true
        }
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.platform, h.gesture, clock = { h.now }, factClock = { h.page.capturedAtMillis }, random = Random(seed), observe = h.observe)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        h.now = 1_000L + plan.totalMs - 1500L
        // The due click is impossible; a swipe needs the original 1800ms allowance.
        check(business.advance(h.live, h.page) == ListStep.Waiting && h.requests.isEmpty())
        h.now = 1_000L + plan.totalMs
        check(business.advance(h.live, h.page) == ListStep.Finishing && h.completed == 0)
    }

    @Test fun incidentViewportReplayUsesAvailableCardAfterSettledSwipe() {
        val before = fixture("incident-feed-before")
        val after = fixture("incident-feed-after")
        val h = FeedHarness(snapshot(before))
        val initial = checkNotNull(DynamicFeed.read(h.page))
        check(initial.scrollRegion != null && initial.cards.isNotEmpty())
        val final = checkNotNull(DynamicFeed.read(snapshot(after, 2, 2_000)))
        check(final.scrollRegion != null && final.cards.map { it.slot } == listOf(1))
        check(initial.shape != final.shape && !initial.loading && !final.loading)
        val seed = seedFor(ListReadingAction.SWIPE, ListReadingAction.SWIPE, ListReadingAction.CLICK)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.platform, h.gesture, clock = { h.now }, factClock = { h.page.capturedAtMillis }, random = Random(seed), observe = h.observe)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        h.now = 1_000L + plan.actions[0].timing.startOffsetMs
        check(business.advance(h.live, h.page) == ListStep.Scrolling)
        val swipe = h.requests.single()
        h.page = snapshot(after, 2, 2_000)
        h.now = 1_000L + plan.actions[1].timing.startOffsetMs
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        h.receipt(swipe.id, GestureStatus.COMPLETED)
        check(business.advance(h.live, h.page) == ListStep.Scrolling)
        check(h.requests.size == 2 && h.completed == 0)
        val second = h.requests.last()
        check((second.intent as GestureIntent.VerticalSwipe).direction == VerticalSwipeDirection.UP)
        val nextViewport = (second.intent as GestureIntent.VerticalSwipe).viewport
        check(nextViewport.let { ScreenBounds(it.left, it.top, it.right, it.bottom) } == final.scrollRegion)
        check(h.permits(snapshot(after, 3, 3_000)))
        h.receipt(second.id, GestureStatus.COMPLETED)
        h.now = 1_000L + plan.actions[2].timing.startOffsetMs
        h.page = snapshot(after, 3, 3_000)
        val selected = business.advance(h.live, h.page) as ListStep.Selected
        check(selected.card.slot == 1 && selected.card.safeRegions == final.cards.single().safeRegions)
        // A returned local failure is consumed, not promoted to success.
        check(!business.acceptReturned(h.live, selected, DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.FAILED, false), h.page))
        check(business.acceptReturned(h.live, selected, DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.FAILED, true), h.page))
        h.now = 1_000L + plan.totalMs
        check(business.advance(h.live, h.page) == ListStep.Finishing)
        check(h.requests.size == 2 && h.completed == 0)
    }

    @Test fun incidentViewportWithNoHistoryUsesSameCurrentCardAndExpires() {
        val root = fixture("incident-feed-after")
        val h = FeedHarness(snapshot(root))
        val seed = seedFor(ListReadingAction.SWIPE, ListReadingAction.CLICK)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.platform, h.gesture, clock = { h.now }, factClock = { h.page.capturedAtMillis }, random = Random(seed), observe = h.observe)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        h.now = 1_000L + plan.actions.first().timing.startOffsetMs
        check(business.advance(h.live, h.page) == ListStep.Scrolling)
        val swipe = h.requests.single()
        check((swipe.intent as GestureIntent.VerticalSwipe).direction == VerticalSwipeDirection.UP)
        h.receipt(swipe.id, GestureStatus.COMPLETED)
        h.page = snapshot(root, 2, 2_000)
        h.now = 1_000L + plan.actions[1].timing.startOffsetMs
        check((business.advance(h.live, h.page) as ListStep.Selected).card.slot == 1)
        h.now = 1_000L + plan.totalMs
        check(business.advance(h.live, h.page) == ListStep.Finishing)
        // The export omits the tab container's class (the observation class-code
        // filter excludes the dollar character. Do not fabricate a missing class or receipt.
        check(DynamicFeed.nearbyControl(h.page) == null)
        check(h.requests.size == 1 && h.completed == 0)
    }

    private fun nearbyPage(root: NodeSnapshot): NodeSnapshot = root.transform {
        if (it.viewId?.endsWith("/tab_title") == true) it.copyNode(selected = it.text == "附近") else it
    }

    @Test fun nearbyNavigationUsesCurrentUnobstructedTab() {
        val root = fixture("feed")
        val source = snapshot(root)
        check(DynamicFeed.nearbyControl(source) == ScreenBounds(126, 56, 242, 156))
        check(!DynamicFeed.nearbySelected(source))
        val nonClickable = root.transform { node ->
            if (node.className?.endsWith("ActionBar\$Tab") == true && !node.selected)
                node.copyNode(clickable = false) else node
        }
        check(DynamicFeed.nearbyControl(snapshot(nonClickable)) == DynamicFeed.nearbyControl(source))
        val destination = snapshot(nearbyPage(root))
        check(DynamicFeed.nearbySelected(destination) && !DynamicFeed.matches(destination))
        check(DynamicFeed.nearbyControl(destination) == null)
        val hidden = root.transform {
            if (it.viewId?.endsWith("/tab_title") == true && it.text == "附近") it.copyNode(visible = false) else it
        }
        check(DynamicFeed.matches(snapshot(hidden)) && DynamicFeed.nearbyControl(snapshot(hidden)) == null)
        val cover = NodeSnapshot("android.widget.FrameLayout", null, null, null,
            ScreenBounds(126, 56, 242, 156), true, true, emptyList(), false, enabled = true)
        check(DynamicFeed.nearbyControl(snapshot(root.copyNode(children = root.children + cover))) == null)
        check(!DynamicFeed.nearbySelected(snapshot(nearbyPage(root), partial = ReadRejection.BUDGET_NODES)))
    }

    @Test fun unknownPageKeepsRoundButSelectedOtherCategoryEndsItAndFreshEntryRestarts() {
        val root = fixture("feed")
        val h = FeedHarness(snapshot(root))
        val facts = mutableListOf<String>()
        val business = DynamicBrowsingBusiness(h.platform, h.gesture, clock = { h.now },
            factClock = { h.page.capturedAtMillis }, random = Random(seedFor(ListReadingAction.SWIPE)),
            observe = { reason, _, _ -> facts += reason })
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        check(facts == listOf("ROUND_STARTED"))
        val unknown = NodeSnapshot("android.widget.FrameLayout", null, null, null,
            h.page.window.bounds, true, false, emptyList(), false)
        h.page = snapshot(unknown, 2, 1600)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        check(facts == listOf("ROUND_STARTED"))
        h.page = snapshot(nearbyPage(root), 3, 2200)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        check(facts == listOf("ROUND_STARTED", "ROUND_DEFERRED"))
        h.page = snapshot(root, 4, 2800)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        check(facts == listOf("ROUND_STARTED", "ROUND_DEFERRED", "ROUND_STARTED"))
        check(h.requests.isEmpty())
    }

    @Test fun completedVisitDoesNotImmediatelyReadmit() {
        val root = fixture("feed").transform {
            if (it.isList()) it.copyNode(children = emptyList(), enabled = false) else it
        }
        val h = FeedHarness(snapshot(root))
        val seed = seedFor(ListReadingAction.SWIPE)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.platform, h.gesture, clock = { h.now }, factClock = { h.page.capturedAtMillis }, random = Random(seed), observe = h.observe)
        check(business.advance(h.live, h.page) == ListStep.Waiting)
        h.page = snapshot(root, 2, 1_600)
        h.now = 1_000L + plan.actions.first().timing.startOffsetMs
        check(business.advance(h.live, h.page) == ListStep.Waiting && h.completed == 0)
        // Unavailable scrolling does not shorten the chosen root budget.
        h.now = 1_000L + plan.totalMs - 1
        check(business.advance(h.live, h.page) == ListStep.Waiting && h.completed == 0)
        h.now++
        check(business.advance(h.live, h.page) == ListStep.Finishing && h.completed == 0)
        var sequence = 2L
        var nearby = false
        h.refresh = { snapshot(if (nearby) nearbyPage(root) else root, ++sequence, sequence * 600) }
        h.onSubmit = { request ->
            val tap = request.intent as GestureIntent.Tap
            check(tap.targetBounds.let { ScreenBounds(it.left, it.top, it.right, it.bottom) } ==
                DynamicFeed.nearbyControl(h.page))
            h.receipt(request.id, GestureStatus.COMPLETED)
        }
        // A successful physical receipt without arrival must not release the root.
        business.execute(h.fact(), h.live)
        check(h.requests.size == 1 && h.completed == 0)
        check(!DynamicFeed.nearbySelected(h.page))
        nearby = true
        h.page = checkNotNull(h.refresh).invoke()
        business.execute(h.fact(), h.live)
        check(h.completed == 1 && h.requests.size == 1)
        check(business.admissionRejection(h.page) != null)
        check(business.admissionRejection(snapshot(root)) == null)
    }

    /** Real list and detail implementations, using only direct platform/tool fixtures. */
    @Test fun directVideoChildReturnsAndCompletesRound() {
        val feed = fixture("feed").transform { if (it.isList()) it.copyNode(forward = false) else it }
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
        val counted = CountedChildren(feed.children)
        NodeSnapshot::class.java.getDeclaredField("children").apply { isAccessible = true }.set(feed, counted)
        val first = snapshot(feed)
        val initialWalks = counted.traversals
        val expected = checkNotNull(DynamicFeed.read(first))
        val oneReadWalks = counted.traversals - initialWalks
        check(oneReadWalks > 0)
        check(DynamicFeed.read(first) == expected)
        check(counted.traversals - initialWalks == 2 * oneReadWalks)
        val h = FeedHarness(first)
        var sequence = 1L
        var inVideo = false
        var inNearby = false
        var navigationTaps = 0
        var childCalls = 0
        var returns = 0
        var taps = 0
        var selectionStart = 0
        h.refresh = { snapshot(if (inVideo) fixture("video") else if (inNearby) nearbyPage(feed) else feed,
            ++sequence, sequence * 600) }
        h.onSubmit = { request ->
            val tap = request.intent as GestureIntent.Tap
            val target = tap.targetBounds.let { ScreenBounds(it.left, it.top, it.right, it.bottom) }
            if (returns == childCalls && childCalls == 1) {
                check(!inVideo && !inNearby && target == DynamicFeed.nearbyControl(h.page))
                navigationTaps++
                inNearby = true
            } else {
                if (inVideo) check(target == ScreenBounds(30, 70, 102, 142))
                else check(checkNotNull(DynamicFeed.read(h.page)).cards.any { target in it.safeRegions })
                taps++
                inVideo = !inVideo
            }
            h.receipt(request.id, GestureStatus.COMPLETED)
        }
        val ocr = unused(OcrRecognition::class.java)
        val seed = seedFor(ListReadingAction.CLICK)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.platform, h.gesture, clock = { h.now }, factClock = { h.page.capturedAtMillis }, random = Random(seed),
            observe = h.observe, createDetail = { _, source, locate ->
                check(!inVideo)
                check(counted.traversals - selectionStart == oneReadWalks)
                childCalls++
                val child = com.freedom.transactions.dynamic.createDynamicDetailTransaction(
                    h.platform, h.gesture, h.platform, ocr, source, locate)
                object : DynamicDetailTransaction {
                    override fun execute(live: () -> Boolean): DynamicDetailTransaction.Step =
                        child.execute(live).also { step ->
                            step.result?.let {
                                check(it == DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.COMPLETED, true))
                                returns++
                            }
                        }
                }
            })
        check(business.admissionRejection(snapshot(fixture("video"))) != null)
        check(business.admissionRejection(first) == null)
        business.execute(h.fact(), h.live)
        check(childCalls == 0)
        h.now = 1_000L + plan.actions.first().timing.startOffsetMs
        selectionStart = counted.traversals
        business.execute(h.fact(), h.live)
        check(inVideo && childCalls == 1 && h.completed == 0)
        h.now = 1_000L + plan.totalMs + 60_000L
        repeat(32) { if (h.completed == 0) business.execute(h.fact(), h.live) }
        check(h.completed == 1 && childCalls == 1 && returns == 1 && taps == 2 && navigationTaps == 1)
        check(business.admissionRejection(h.page) == "DYNAMIC_HOME_UNCONFIRMED")
    }

    private fun NodeSnapshot.kindForTest(name: String) = className?.substringAfterLast('.') == name

    @Test fun passiveEntryDoesNotReadOrStartWorkerUntilCurrentStructureMatches() {
        val first = snapshot(fixture("feed"))
        val caller = Thread.currentThread()
        val workerEntered = java.util.concurrent.CountDownLatch(1)
        val reads = java.util.concurrent.atomic.AtomicInteger()
        var closed = false
        lateinit var receiver: PageFactObserver
        val platform = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
            arrayOf(AccessibilityClient::class.java)) { _, method, args ->
            when (method.name) {
                "subscribePageFacts" -> {
                    receiver = args[0] as PageFactObserver
                    AccessibilityReadResult.Success(AutoCloseable { closed = true })
                }
                "status" -> if (Thread.currentThread() === caller) first.finishedStatus else {
                    // Prove that the local worker was actually created, then make its
                    // initial fact stale before it can run a task or call Android Looper.
                    workerEntered.countDown()
                    first.finishedStatus.copy(windowRevision = first.finishedStatus.windowRevision + 1)
                }
                "readPage" -> { reads.incrementAndGet(); error("Idle entry must not collect nodes") }
                else -> error("Unexpected platform call: ${method.name}")
            }
        } as AccessibilityClient
        val business = DynamicBrowsingBusiness(platform, unused(GestureApi::class.java))
        check(business.admissionRejection(first) == null)
        val unrelated = first.copy(nodes = NodeSnapshot("android.widget.FrameLayout", null, null, null,
            first.window.bounds, true, false, emptyList(), false))
        check(business.admissionRejection(unrelated) != null)
        // Missing entry evidence is not departure; a selected foreign root is.
        check(!business.departureConfirmed(unrelated))
        val otherTab = NodeSnapshot("android.widget.FrameLayout",
            "com.immomo.momo:id/maintab_layout_chat", null, null, first.window.bounds,
            true, false, emptyList(), false, selected = true)
        val rootNav = NodeSnapshot("android.widget.FrameLayout",
            "com.immomo.momo:id/maintab_bottom_container", null, null, first.window.bounds,
            true, false, listOf(otherTab), false)
        check(business.departureConfirmed(first.copy(nodes = rootNav)))
        check(!business.departureConfirmed(first.copy(nodes = rootNav,
            finishedStatus = first.finishedStatus.copy(windowRevision = first.finishedStatus.windowRevision + 1))))
        val subscription = business.start { true }
        try {
            receiver.onFact(AccessibilityReadResult.Success(unrelated))
            receiver.onFact(AccessibilityReadResult.Partial(first.copy(partialReason = ReadRejection.STALE), ReadRejection.STALE))
            receiver.onFact(AccessibilityReadResult.Rejected(ReadRejection.BUSY))
            check(!workerEntered.await(100, java.util.concurrent.TimeUnit.MILLISECONDS))
            check(reads.get() == 0)
            receiver.onFact(AccessibilityReadResult.Success(first))
            check(workerEntered.await(3, java.util.concurrent.TimeUnit.SECONDS))
            check(reads.get() == 0)
        } finally {
            subscription.close()
        }
        check(closed)
    }

}
