package com.freedom.business.dynamicbrowsing

import com.freedom.accessibility.api.PageDemand
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ReadRejection
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.WindowSnapshot
import com.freedom.core.accessibility.gesture.GestureCoordinateContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.GestureResult
import com.freedom.gesture.api.GestureStatus
import com.freedom.runtime.api.ActionResult
import com.freedom.runtime.api.ChildAuthorization
import com.freedom.runtime.api.ChildResult
import com.freedom.runtime.api.OperationLease
import com.freedom.accessibility.api.PageSnapshot
import com.freedom.runtime.api.PublicRuntime
import com.freedom.runtime.api.CaptureRuntime
import com.freedom.ocr.OcrRecognition
import com.freedom.runtime.api.RuntimeActionReceipt
import com.freedom.runtime.api.RuntimeRoundOutcome
import com.freedom.runtime.api.RuntimeGeneration
import org.junit.Test
import java.lang.reflect.Proxy
import com.freedom.reading.ListReadingAction
import com.freedom.reading.ListReadingPlan
import com.freedom.reading.ReadingPolicy
import kotlin.random.Random
import com.freedom.transactions.dynamic.valid

class DynamicFeedTest {
    private val window = ScreenBounds(0, 0, 720, 1600)

    private fun snapshot(root: NodeSnapshot, version: Long = 1, at: Long = 1_000,
                         bounds: ScreenBounds = window, partial: ReadRejection? = null) = PageSnapshot(
        version, 1L, 1, 1,
        WindowSnapshot(1, "com.immomo.momo", 1, bounds, true, true), at, root, version, partial
    )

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
                .copy(windowRevisionAfterCapture = 1L, windowRevisionAtDeliveryCheck = 1L)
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
        val h = RuntimeHarness(missingBoth)
        val seed = seedFor(ListReadingAction.SWIPE)
        val swipePlan = homePlan(seed)
        val scrollBusiness = DynamicBrowsingBusiness(h.runtime, clock = { h.now }, random = Random(seed))
        check(scrollBusiness.advance(h.lease) == ListStep.Waiting)
        h.now = 1_000L + swipePlan.actions.first().timing.startOffsetMs
        check(scrollBusiness.advance(h.lease) == ListStep.Scrolling)
        check(h.requests.single().intent is GestureIntent.VerticalSwipe)
        val locator = checkNotNull(h.locateTarget)
        check(locator(missingBoth.copy(version = 2)) == original.scrollRegion)
        check(locator(missingSecond.copy(version = 3)) == original.scrollRegion)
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
        check(!DynamicFeed.matches(local.copy(windowRevisionAtDeliveryCheck = 2L)))
        val runtime = Proxy.newProxyInstance(PublicRuntime::class.java.classLoader,
            arrayOf(PublicRuntime::class.java)) { _, _, _ -> error("Admission must not call runtime") } as PublicRuntime
        val business = DynamicBrowsingBusiness(runtime)
        check(business.admissionRejection(local) == null)
        check(business.admissionRejection(foreign) == "DYNAMIC_HOME_UNCONFIRMED")
        check(business.admissionRejection(partialTitle) == com.freedom.runtime.api.RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN)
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
        val h = RuntimeHarness(snapshot(fixture("mixed-ad")))
        val seed = seedFor(ListReadingAction.CLICK, ListReadingAction.CLICK)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.runtime, clock = { h.now }, random = Random(seed))
        check(business.advance(h.lease) == ListStep.Waiting)
        check(h.refreshCalls == 0)
        h.now = 1_000L + plan.actions[0].timing.startOffsetMs
        val first = business.advance(h.lease) as ListStep.Selected
        check(h.refreshCalls == 1)
        check(first.card.slot == 2)
        check(first.shape == checkNotNull(DynamicFeed.read(first.page)).shape)
        check(!business.acceptReturned(h.lease, first, ChildResult(ChildResult.Status.FAILED, false), h.page))
        check(business.acceptReturned(h.lease, first, ChildResult(ChildResult.Status.COMPLETED, true), h.page))
        check(!business.acceptReturned(h.lease, first, ChildResult(ChildResult.Status.COMPLETED, true), h.page))
        check(business.advance(h.lease) == ListStep.Waiting)
        h.now = 1_000L + plan.actions[1].timing.startOffsetMs
        val second = business.advance(h.lease) as ListStep.Selected
        check(second.card == first.card)
        // A failed but actually returned detail consumes a time slot, not a successful read.
        check(business.acceptReturned(h.lease, second, ChildResult(ChildResult.Status.FAILED, true), h.page))
        check(h.released == 0 && h.requests.isEmpty())
    }

    /** Test only: issue a detached fake lease and observe the real business API calls.
     * The process runtime's actual authorization and dispatch are verified at DB-04. */
    private class RuntimeHarness(var page: PageSnapshot) {
        val lease = OperationLease::class.java.getDeclaredConstructor(String::class.java,
            RuntimeGeneration::class.java, String::class.java).newInstance("dynamic-browsing", RuntimeGeneration(page.generation), "test-lease")
        val requests = mutableListOf<GestureIntentRequest>()
        var now = 1_000L
        var released = 0
        var refresh: (() -> PageSnapshot)? = null
        var refreshCalls = 0
        var onSubmit: ((GestureIntentRequest) -> Unit)? = null
        var locateTarget: ((PageSnapshot) -> ScreenBounds?)? = null
        val runtime = Proxy.newProxyInstance(PublicRuntime::class.java.classLoader, arrayOf(PublicRuntime::class.java)) { _, method, args ->
            when (method.name) {
                "requestPage" -> {
                    val demand = args[1] as PageDemand
                    val existing = page.takeIf { args[0] === lease && released == 0 }
                    if (demand !is PageDemand.Independent && existing != null) {
                        existing.partialReason?.let { AccessibilityReadResult.Partial(existing, it, queryStage = existing.queryStage) }
                            ?: AccessibilityReadResult.Success(existing)
                    } else if (demand === PageDemand.Existing) AccessibilityReadResult.Rejected(ReadRejection.STALE)
                    else {
                        refreshCalls++
                        AccessibilityReadResult.Success((refresh?.invoke() ?: page).also { page = it })
                    }
                }
                "isCurrent" -> args[0] === lease && released == 0
                "isPageCurrent" -> args[0] === lease && args[1] === page && released == 0
                "gestureCoordinates" -> GestureCoordinateContext(0, 720, 1600, 1f, 0)
                "submitAction" -> {
                    check(args[0] === lease && args[1] == page.version)
                    val request = args[2] as GestureIntentRequest
                    requests += request
                    @Suppress("UNCHECKED_CAST")
                    val locator = args[4] as (PageSnapshot) -> ScreenBounds?
                    locateTarget = locator
                    onSubmit?.invoke(request)
                    ActionResult.Submitted(request.id)
                }
                "release" -> {
                    check(args[0] === lease && args[1] == RuntimeRoundOutcome.COMPLETE)
                    released++
                    true
                }
                "reportPageFact", "reportWaitFact" -> Unit
                else -> error("Unexpected runtime call: ${method.name}")
            }
        } as PublicRuntime
    }

    @Test fun authorizedScrollWaitsForReceiptAndFreshViewport() {
        val root = fixture("feed").transform {
            if (it.isList()) it.copyNode(forward = false, scrollable = false) else it
        }
        val h = RuntimeHarness(snapshot(root))
        val seed = seedFor(ListReadingAction.SWIPE, ListReadingAction.CLICK)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.runtime, clock = { h.now }, random = Random(seed))
        check(business.admissionRejection(h.page) == null)
        check(business.advance(h.lease) == ListStep.Waiting)
        h.now = 1_000L + plan.actions[0].timing.startOffsetMs
        check(business.advance(h.lease) == ListStep.Scrolling)
        val request = h.requests.single()
        check((request.intent as GestureIntent.VerticalSwipe).direction == VerticalSwipeDirection.UP)
        val locator = checkNotNull(h.locateTarget)
        val region = checkNotNull(DynamicFeed.read(h.page)?.scrollRegion)
        check(locator(snapshot(root, 2)) == region)
        check(locator(snapshot(fixture("feed"), 3)) == region)
        val disabled = root.transform { if (it.isList()) it.copyNode(enabled = false) else it }
        check(locator(snapshot(disabled, 4)) == null)
        check(business.advance(h.lease) == ListStep.Waiting)
        business.onActionResult(RuntimeActionReceipt(h.lease, h.page.version, GestureResult("wrong", GestureStatus.COMPLETED)))
        check(business.advance(h.lease) == ListStep.Waiting)
        business.onActionResult(RuntimeActionReceipt(h.lease, h.page.version, GestureResult(request.id, GestureStatus.COMPLETED)))
        check(business.advance(h.lease) == ListStep.Waiting)
        h.page = snapshot(fixture("mixed-ad"), 2, 2_000)
        check(business.advance(h.lease) == ListStep.Waiting)
        h.now = 1_000L + plan.actions[1].timing.startOffsetMs
        check((business.advance(h.lease) as ListStep.Selected).card.slot == 2)
        check(h.requests.size == 1)
    }

    @Test fun settledScrollUsesCurrentUnchangedViewportForNextSlot() {
        val root = fixture("feed")
        val h = RuntimeHarness(snapshot(root))
        val seed = seedFor(ListReadingAction.SWIPE, ListReadingAction.CLICK)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.runtime, clock = { h.now }, random = Random(seed))
        check(business.advance(h.lease) == ListStep.Waiting)
        h.now = 1_000L + plan.actions[0].timing.startOffsetMs
        check(business.advance(h.lease) == ListStep.Scrolling)
        val request = h.requests.single()
        business.onActionResult(RuntimeActionReceipt(h.lease, h.page.version,
            GestureResult(request.id, GestureStatus.COMPLETED)))
        h.page = snapshot(root, 2, 2_000)
        h.now = 1_000L + plan.actions[1].timing.startOffsetMs
        // No changed geometry or second stable snapshot is needed for a new legal slot.
        check(business.advance(h.lease) is ListStep.Selected)
        check(h.requests.size == 1 && h.released == 0)
    }

    @Test fun expiredRootWaitsForPhysicalDrainButNotFeedProgress() {
        val root = fixture("feed")
        val unavailable = root.transform { if (it.isList()) it.copyNode(visible = false) else it }
        val h = RuntimeHarness(snapshot(root))
        val seed = seedFor(ListReadingAction.SWIPE)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.runtime, clock = { h.now }, random = Random(seed))
        check(business.advance(h.lease) == ListStep.Waiting)
        h.now = 1_000L + plan.actions.first().timing.startOffsetMs
        check(business.advance(h.lease) == ListStep.Scrolling)
        val request = h.requests.single()
        val version = h.page.version
        h.now = 1_000L + plan.totalMs
        h.page = snapshot(unavailable, 2, 2_000)
        check(DynamicFeed.matches(h.page) && DynamicFeed.read(h.page) == null)
        check(business.advance(h.lease) == ListStep.Waiting)
        business.onActionResult(RuntimeActionReceipt(h.lease, version,
            GestureResult(request.id, GestureStatus.UNKNOWN)))
        check(business.advance(h.lease) == ListStep.Waiting)
        business.onActionChannelReleased(request.id)
        // The root page is current and the old physical slot is drained.
        // Missing list geometry cannot veto the independently due closing navigation.
        check(business.advance(h.lease) == ListStep.Finishing)
        check(h.requests.size == 1 && h.released == 0)
    }

    @Test fun temporarilyUnavailableScrollDoesNotConsumeSlotOrCompleteVisit() {
        val root = fixture("feed")
        // Preserve the original wait/retry protection when neither operation is legal.
        val unavailable = root.transform {
            if (it.isList()) it.copyNode(children = emptyList(), enabled = false) else it
        }
        val h = RuntimeHarness(snapshot(unavailable))
        val seed = seedFor(ListReadingAction.SWIPE)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.runtime, clock = { h.now }, random = Random(seed))
        check(business.advance(h.lease) == ListStep.Waiting)
        h.now = 1_000L + plan.actions.first().timing.startOffsetMs
        check(business.advance(h.lease) == ListStep.Waiting)
        h.page = snapshot(unavailable, 2, 2_000)
        check(business.advance(h.lease) == ListStep.Waiting)
        h.page = snapshot(unavailable, 3, 3_000)
        check(business.advance(h.lease) == ListStep.Waiting)
        check(h.released == 0 && h.requests.isEmpty())
        // The same still-due action may run when the live list has a usable region.
        h.page = snapshot(root, 4, 4_000)
        check(business.advance(h.lease) == ListStep.Scrolling)
        check(h.released == 0 && h.requests.size == 1)
    }

    @Test fun unscrollableFeedSelectsLegalCardAtSwipeSlot() {
        val root = fixture("mixed-ad").transform {
            if (it.isList()) it.copyNode(enabled = false) else it
        }
        val h = RuntimeHarness(snapshot(root))
        val seed = seedFor(ListReadingAction.SWIPE, ListReadingAction.CLICK)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.runtime, clock = { h.now }, random = Random(seed))
        check(business.advance(h.lease) == ListStep.Waiting)
        h.now = 1_000L + plan.actions.first().timing.startOffsetMs
        val selected = business.advance(h.lease) as ListStep.Selected
        check(selected.card.slot == 2 && h.requests.isEmpty())
        check(!business.acceptReturned(h.lease, selected, ChildResult(ChildResult.Status.FAILED, false), h.page))
        check(business.acceptReturned(h.lease, selected, ChildResult(ChildResult.Status.FAILED, true), h.page))
        check(business.advance(h.lease) == ListStep.Waiting && h.released == 0)
        h.now = 1_000L + plan.actions[1].timing.startOffsetMs
        check((business.advance(h.lease) as ListStep.Selected).card.slot == 2)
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
            val h = RuntimeHarness(snapshot(root))
            val feed = checkNotNull(DynamicFeed.read(h.page))
            check(feed.cards.isEmpty() && feed.scrollRegion != null)
            val seed = seedFor(ListReadingAction.CLICK, ListReadingAction.CLICK)
            val plan = homePlan(seed)
            val business = DynamicBrowsingBusiness(h.runtime, clock = { h.now }, random = Random(seed))
            check(business.advance(h.lease) == ListStep.Waiting)
            h.now = 1_000L + plan.actions.first().timing.startOffsetMs
            check(business.advance(h.lease) == ListStep.Scrolling)
            val request = h.requests.single()
            check((request.intent as GestureIntent.VerticalSwipe).direction == VerticalSwipeDirection.UP)
            check(business.advance(h.lease) == ListStep.Waiting)
            business.onActionResult(RuntimeActionReceipt(h.lease, h.page.version,
                GestureResult(request.id, GestureStatus.COMPLETED)))
            h.page = snapshot(fixture("mixed-ad"), 2, 2_000)
            h.now = 1_000L + plan.actions[1].timing.startOffsetMs
            check((business.advance(h.lease) as ListStep.Selected).card.slot == 2)
            check(h.requests.size == 1 && h.released == 0)
        }
    }

    @Test fun substitutedSwipeDoesNotExceedOriginalRoundBudget() {
        val h = RuntimeHarness(snapshot(nonDynamicRowsOnly("mixed-room")))
        val seed = (0..1000).first {
            val plan = homePlan(it)
            plan.actions.lastOrNull()?.let { last ->
                last.action == ListReadingAction.CLICK && last.timing.startOffsetMs <= plan.totalMs - 1500L
            } == true
        }
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.runtime, clock = { h.now }, random = Random(seed))
        check(business.advance(h.lease) == ListStep.Waiting)
        h.now = 1_000L + plan.totalMs - 1500L
        // The due click is impossible; a swipe needs the original 1800ms allowance.
        check(business.advance(h.lease) == ListStep.Waiting && h.requests.isEmpty())
        h.now = 1_000L + plan.totalMs
        check(business.advance(h.lease) == ListStep.Finishing && h.released == 0)
    }

    @Test fun incidentViewportReplayUsesAvailableCardAfterSettledSwipe() {
        val before = fixture("incident-feed-before")
        val after = fixture("incident-feed-after")
        val h = RuntimeHarness(snapshot(before))
        val initial = checkNotNull(DynamicFeed.read(h.page))
        check(initial.scrollRegion != null && initial.cards.isNotEmpty())
        val final = checkNotNull(DynamicFeed.read(snapshot(after, 2, 2_000)))
        check(final.scrollRegion != null && final.cards.map { it.slot } == listOf(1))
        check(initial.shape != final.shape && !initial.loading && !final.loading)
        val seed = seedFor(ListReadingAction.SWIPE, ListReadingAction.SWIPE, ListReadingAction.CLICK)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.runtime, clock = { h.now }, random = Random(seed))
        check(business.advance(h.lease) == ListStep.Waiting)
        h.now = 1_000L + plan.actions[0].timing.startOffsetMs
        check(business.advance(h.lease) == ListStep.Scrolling)
        val swipe = h.requests.single()
        h.page = snapshot(after, 2, 2_000)
        h.now = 1_000L + plan.actions[1].timing.startOffsetMs
        check(business.advance(h.lease) == ListStep.Waiting)
        business.onActionResult(RuntimeActionReceipt(h.lease, 1, GestureResult(swipe.id, GestureStatus.COMPLETED)))
        check(business.advance(h.lease) == ListStep.Scrolling)
        check(h.requests.size == 2 && h.released == 0)
        val second = h.requests.last()
        check((second.intent as GestureIntent.VerticalSwipe).direction == VerticalSwipeDirection.UP)
        check(checkNotNull(h.locateTarget)(snapshot(after, 3, 3_000)) == final.scrollRegion)
        business.onActionResult(RuntimeActionReceipt(h.lease, 2, GestureResult(second.id, GestureStatus.COMPLETED)))
        h.now = 1_000L + plan.actions[2].timing.startOffsetMs
        h.page = snapshot(after, 3, 3_000)
        val selected = business.advance(h.lease) as ListStep.Selected
        check(selected.card.slot == 1 && selected.card.safeRegions == final.cards.single().safeRegions)
        // A returned local failure is consumed, not promoted to success.
        check(!business.acceptReturned(h.lease, selected, ChildResult(ChildResult.Status.FAILED, false), h.page))
        check(business.acceptReturned(h.lease, selected, ChildResult(ChildResult.Status.FAILED, true), h.page))
        h.now = 1_000L + plan.totalMs
        check(business.advance(h.lease) == ListStep.Finishing)
        check(h.requests.size == 2 && h.released == 0)
    }

    @Test fun incidentViewportWithNoHistoryUsesSameCurrentCardAndExpires() {
        val root = fixture("incident-feed-after")
        val h = RuntimeHarness(snapshot(root))
        val seed = seedFor(ListReadingAction.SWIPE, ListReadingAction.CLICK)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.runtime, clock = { h.now }, random = Random(seed))
        check(business.advance(h.lease) == ListStep.Waiting)
        h.now = 1_000L + plan.actions.first().timing.startOffsetMs
        check(business.advance(h.lease) == ListStep.Scrolling)
        val swipe = h.requests.single()
        check((swipe.intent as GestureIntent.VerticalSwipe).direction == VerticalSwipeDirection.UP)
        business.onActionResult(RuntimeActionReceipt(h.lease, 1, GestureResult(swipe.id, GestureStatus.COMPLETED)))
        h.page = snapshot(root, 2, 2_000)
        h.now = 1_000L + plan.actions[1].timing.startOffsetMs
        check((business.advance(h.lease) as ListStep.Selected).card.slot == 1)
        h.now = 1_000L + plan.totalMs
        check(business.advance(h.lease) == ListStep.Finishing)
        // The export omits the tab container's class (the observation class-code
        // filter excludes the dollar character. Do not fabricate a missing class or receipt.
        check(DynamicFeed.nearbyControl(h.page) == null)
        check(h.requests.size == 1 && h.released == 0)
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

    @Test fun completedVisitDoesNotImmediatelyReadmit() {
        val root = fixture("feed").transform {
            if (it.isList()) it.copyNode(children = emptyList(), enabled = false) else it
        }
        val h = RuntimeHarness(snapshot(root))
        val seed = seedFor(ListReadingAction.SWIPE)
        val plan = homePlan(seed)
        val business = DynamicBrowsingBusiness(h.runtime, clock = { h.now }, random = Random(seed))
        check(business.advance(h.lease) == ListStep.Waiting)
        h.page = snapshot(root, 2, 1_600)
        h.now = 1_000L + plan.actions.first().timing.startOffsetMs
        check(business.advance(h.lease) == ListStep.Waiting && h.released == 0)
        // Unavailable scrolling does not shorten the chosen root budget.
        h.now = 1_000L + plan.totalMs - 1
        check(business.advance(h.lease) == ListStep.Waiting && h.released == 0)
        h.now++
        check(business.advance(h.lease) == ListStep.Finishing && h.released == 0)
        var sequence = 2L
        var nearby = false
        h.refresh = { snapshot(if (nearby) nearbyPage(root) else root, ++sequence, sequence * 600) }
        h.onSubmit = { request ->
            val tap = request.intent as GestureIntent.Tap
            check(tap.targetBounds.let { ScreenBounds(it.left, it.top, it.right, it.bottom) } ==
                DynamicFeed.nearbyControl(h.page))
            business.onActionResult(RuntimeActionReceipt(h.lease, h.page.version,
                GestureResult(request.id, GestureStatus.COMPLETED)))
        }
        // A successful physical receipt without arrival must not release the root.
        business.execute(h.lease)
        check(h.requests.size == 1 && h.released == 0)
        check(business.roundOutcomeOnHandoff(h.lease, h.page) { h.runtime.isPageCurrent(h.lease, h.page) } == null)
        nearby = true
        h.page = checkNotNull(h.refresh).invoke()
        check(business.roundOutcomeOnHandoff(h.lease, h.page) { h.runtime.isPageCurrent(h.lease, h.page) } == RuntimeRoundOutcome.COMPLETE)
        check(business.roundOutcomeOnHandoff(h.lease, h.page) { false } == null)
        business.execute(h.lease)
        check(h.released == 1 && h.requests.size == 1)
        check(business.admissionRejection(h.page) != null)
        check(business.admissionRejection(snapshot(root)) == null)
    }

    /** Real root and detail implementations, with a controlled runtime and actual fixture transitions. */
    @Test fun rootAuthorizesVideoChildReturnsAndCompletesRound() {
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
        var selectionStart = 0
        val lease = OperationLease::class.java.getDeclaredConstructor(String::class.java,
            RuntimeGeneration::class.java, String::class.java).newInstance("dynamic-browsing", RuntimeGeneration(first.generation), "root-test")
        var sequence = 1L
        var now = 1_000L
        var page = first
        var inVideo = false
        var inNearby = false
        var released = false
        var navigationTaps = 0
        lateinit var business: DynamicBrowsingBusiness
        var auth: ChildAuthorization? = null
        var child: com.freedom.runtime.api.RuntimeTransaction? = null
        var callback: ((ChildAuthorization, ChildResult) -> Unit)? = null
        var grants = 0
        var returns = 0
        var taps = 0
        fun owns(value: Any?) = !released && (auth?.let { value === it } ?: (value === lease))
        val runtime = Proxy.newProxyInstance(PublicRuntime::class.java.classLoader, arrayOf(PublicRuntime::class.java)) { _, method, args ->
            when (method.name) {
                "isCurrent" -> owns(args[0])
                "isPageCurrent" -> owns(args[0]) && args[1] === page
                "requestPage" -> {
                    val demand = args[1] as PageDemand
                    val existing = page.takeIf { owns(args[0]) }
                    if (demand !is PageDemand.Independent && existing != null) {
                        existing.partialReason?.let { AccessibilityReadResult.Partial(existing, it, queryStage = existing.queryStage) }
                            ?: AccessibilityReadResult.Success(existing)
                    } else if (demand === PageDemand.Existing) AccessibilityReadResult.Rejected(ReadRejection.STALE)
                    else {
                        sequence++
                        page = snapshot(if (inVideo) fixture("video") else if (inNearby) nearbyPage(feed) else feed, sequence, sequence * 600)
                        AccessibilityReadResult.Success(page)
                    }
                }
                "authorizeChild" -> {
                    check(auth == null && args[0] === lease && args[1] == page.version && !inVideo)
                    // The real root must not parse the selected sample again before child authorization.
                    check(counted.traversals - selectionStart == oneReadWalks)
                    val next = args[2] as com.freedom.runtime.api.RuntimeTransaction
                    child = next
                    @Suppress("UNCHECKED_CAST")
                    val result = args[3] as (ChildAuthorization, ChildResult) -> Unit
                    callback = result
                    grants++
                    ChildAuthorization::class.java.getDeclaredConstructor(String::class.java, String::class.java,
                        RuntimeGeneration::class.java, String::class.java, String::class.java, String::class.java)
                        .newInstance(lease.token, next.id, lease.generation, lease.businessId, "child-$grants", lease.rootTaskId)
                        .also { auth = it }
                }
                "gestureCoordinates" -> {
                    check(owns(args[0]) && args[1] === page)
                    GestureCoordinateContext(0, 720, 1600, 1f, 0)
                }
                "submitAction" -> {
                    check(owns(args[0]) && args[1] == page.version)
                    val request = args[2] as GestureIntentRequest
                    val tap = request.intent as GestureIntent.Tap
                    val target = tap.targetBounds.let { bounds ->
                        ScreenBounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
                    }
                    if (auth == null) {
                        check(!inVideo && !inNearby && returns == grants && grants == 1)
                        check(target == DynamicFeed.nearbyControl(page))
                        navigationTaps++
                        inNearby = true
                        business.onActionResult(RuntimeActionReceipt(lease, page.version,
                            GestureResult(request.id, GestureStatus.COMPLETED)))
                    } else {
                        if (inVideo) {
                            check(target == ScreenBounds(30, 70, 102, 142))
                        } else {
                            val cards = checkNotNull(DynamicFeed.read(page)).cards
                            check(cards.any { target in it.safeRegions })
                        }
                        taps++
                        inVideo = !inVideo
                        checkNotNull(child).onActionResult(RuntimeActionReceipt(checkNotNull(auth), page.version,
                            GestureResult(request.id, GestureStatus.COMPLETED)))
                    }
                    ActionResult.Submitted(request.id)
                }
                "completeChild" -> {
                    val owner = checkNotNull(auth)
                    check(args[0] === owner && args[1] == page.version && !inVideo)
                    val result = args[2] as ChildResult
                    check(result == ChildResult(ChildResult.Status.COMPLETED, true))
                    returns++
                    val notify = checkNotNull(callback)
                    auth = null
                    child = null
                    callback = null
                    notify(owner, result)
                    true
                }
                "release" -> {
                    check(auth == null && args[0] === lease && args[1] == RuntimeRoundOutcome.COMPLETE)
                    check(!inVideo && inNearby && returns == grants && DynamicFeed.nearbySelected(page))
                    released = true
                    true
                }
                "reportWaitFact" -> Unit
                else -> error("Unexpected closure runtime call: ${method.name}")
            }
        } as PublicRuntime
        val capture = Proxy.newProxyInstance(CaptureRuntime::class.java.classLoader,
            arrayOf(CaptureRuntime::class.java)) { _, _, _ -> error("Video must not capture") } as CaptureRuntime
        val ocr = Proxy.newProxyInstance(OcrRecognition::class.java.classLoader,
            arrayOf(OcrRecognition::class.java)) { _, _, _ -> error("Video must not recognize") } as OcrRecognition
        val registered = createDynamicBrowsingBusiness(runtime, capture, ocr)
        check(registered.automatic && registered.id == "dynamic-browsing")
        val seed = seedFor(ListReadingAction.CLICK)
        val plan = homePlan(seed)
        business = DynamicBrowsingBusiness(runtime, clock = { now }, random = Random(seed)) { source, locate ->
            com.freedom.transactions.dynamic.createDynamicDetailTransaction(runtime, capture, ocr, source, locate)
        }
        check(business.admissionRejection(snapshot(fixture("video"))) != null)
        check(business.admissionRejection(first) == null)
        business.execute(lease)
        check(grants == 0)
        now = 1_000L + plan.actions.first().timing.startOffsetMs
        selectionStart = counted.traversals
        business.execute(lease)
        check(inVideo && grants == 1 && !released)
        // Root expires while the authorized detail owns the page. It still returns normally.
        now = 1_000L + plan.totalMs + 60_000L
        repeat(32) {
            if (!released) business.execute(lease)
        }
        check(released && grants == 1 && returns == 1 && taps == 2 && navigationTaps == 1)
        check(business.admissionRejection(page) == "DYNAMIC_HOME_UNCONFIRMED")
    }

    private fun NodeSnapshot.kindForTest(name: String) = className?.substringAfterLast('.') == name
}
