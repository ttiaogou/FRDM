package com.freedom.business.dynamicbrowsing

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
import com.freedom.runtime.api.PageSnapshot
import com.freedom.runtime.api.PublicRuntime
import com.freedom.runtime.api.CaptureRuntime
import com.freedom.ocr.OcrRecognition
import com.freedom.runtime.api.RuntimeActionReceipt
import com.freedom.runtime.api.RuntimeRoundOutcome
import com.freedom.runtime.api.RuntimeGeneration
import org.junit.Test
import java.lang.reflect.Proxy
import kotlin.random.Random

class DynamicFeedTest {
    private val window = ScreenBounds(0, 0, 720, 1600)

    private fun snapshot(root: NodeSnapshot, version: Long = 1, at: Long = 1_000,
                         bounds: ScreenBounds = window, partial: ReadRejection? = null) = PageSnapshot(
        version, RuntimeGeneration(1), 1, 1,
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
            return NodeSnapshot(fields[1], fields[2].ifBlank { null }, fields[5].ifBlank { null }, null,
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
        enabled: Boolean = this.enabled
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
        val cursor = FeedCursor()
        check(cursor.select(feed) == null)
        check(!cursor.atBottom(feed, snapshot(empty)))
        check(!cursor.atBottom(feed, snapshot(empty, 2, 2_000)))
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
        check(DynamicFeed.confirmedDeparture(snapshot(wrongTab)))
        check(DynamicFeed.read(snapshot(fixture("feed"), partial = ReadRejection.BUDGET_NODES)) == null)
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
        check(DynamicFeed.confirmedDeparture(snapshot(wrong)))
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

    @Test fun cursorAdvancesOnlyAfterReturnAndDoesNotDeduplicateNewViewport() {
        val feed = checkNotNull(DynamicFeed.read(snapshot(fixture("feed"))))
        val cursor = FeedCursor()
        val first = checkNotNull(cursor.select(feed))
        check(cursor.select(feed) == first)
        cursor.returned(feed, first.slot)
        val second = checkNotNull(cursor.select(feed))
        check(second.slot == 1)
        cursor.returned(feed, second.slot)
        check(cursor.select(feed) == null)
        // A confirmed new viewport may have repeated cards; every visible card is eligible again.
        cursor.newViewport(feed)
        check(cursor.select(feed) == first)
    }

    @Test fun endRequiresFreshStableForwardEvidenceAndNonemptyList() {
        val raw = fixture("feed")
        val bottom = raw.transform { if (it.isList()) it.copyNode(forward = false) else it }
        val page = snapshot(bottom)
        val feed = checkNotNull(DynamicFeed.read(page))
        val cursor = FeedCursor()
        cursor.select(feed)
        check(!cursor.atBottom(feed, page))
        check(!cursor.atBottom(feed, snapshot(bottom, 2, 1_100)))
        check(cursor.atBottom(feed, snapshot(bottom, 3, 1_500)))
        val unknown = raw.transform { if (it.isList()) it.copyNode(forward = null) else it }
        val unconfirmed = checkNotNull(DynamicFeed.read(snapshot(unknown)))
        check(!cursor.atBottom(unconfirmed, snapshot(unknown, 4, 2_000)))
        val loading = feed.copy(loading = true)
        check(!cursor.atBottom(loading, snapshot(bottom, 5, 3_000)))
    }

    /** Test only: issue a detached fake lease and observe the real business API calls.
     * The process runtime's actual authorization and dispatch are verified at DB-04. */
    private class RuntimeHarness(var page: PageSnapshot) {
        val lease = OperationLease::class.java.getDeclaredConstructor(String::class.java,
            RuntimeGeneration::class.java, String::class.java).newInstance("dynamic-browsing", page.generation, "test-lease")
        val requests = mutableListOf<GestureIntentRequest>()
        var released = 0
        val runtime = Proxy.newProxyInstance(PublicRuntime::class.java.classLoader, arrayOf(PublicRuntime::class.java)) { _, method, args ->
            when (method.name) {
                "refreshPage" -> AccessibilityReadResult.Success(page)
                "isCurrent" -> args[0] === lease && released == 0
                "isPageCurrent" -> args[0] === lease && args[1] === page && released == 0
                "gestureCoordinates" -> GestureCoordinateContext(0, 720, 1600, 1f, 0)
                "submitAction" -> {
                    check(args[0] === lease && args[1] == page.version)
                    val request = args[2] as GestureIntentRequest
                    requests += request
                    ActionResult.Submitted(request.id)
                }
                "release" -> {
                    check(args[0] === lease && args[1] == RuntimeRoundOutcome.COMPLETE)
                    released++
                    true
                }
                else -> error("Unexpected runtime call: ${method.name}")
            }
        } as PublicRuntime
    }

    @Test fun authorizedScrollWaitsForReceiptAndFreshViewport() {
        val root = fixture("feed")
        val h = RuntimeHarness(snapshot(root))
        val business = DynamicBrowsingBusiness(h.runtime)
        check(business.admissionRejection(h.page) == null)
        for (slot in 0..1) {
            val selected = business.advance(h.lease) as ListStep.Selected
            check(selected.card.slot == slot)
            check(!business.acceptReturned(h.lease, selected, ChildResult(ChildResult.Status.FAILED, false), h.page))
            check(business.acceptReturned(h.lease, selected, ChildResult(ChildResult.Status.COMPLETED, true), h.page))
        }
        check(business.advance(h.lease) == ListStep.Scrolling)
        val request = h.requests.single()
        check((request.intent as GestureIntent.VerticalSwipe).direction == VerticalSwipeDirection.UP)
        check(business.advance(h.lease) == ListStep.Waiting)
        business.onActionResult(RuntimeActionReceipt(h.lease, h.page.version, GestureResult("wrong", GestureStatus.COMPLETED)))
        check(business.advance(h.lease) == ListStep.Waiting)
        business.onActionResult(RuntimeActionReceipt(h.lease, h.page.version, GestureResult(request.id, GestureStatus.COMPLETED)))
        check(business.advance(h.lease) == ListStep.Waiting)
        h.page = snapshot(fixture("mixed-ad"), 2, 2_000)
        check((business.advance(h.lease) as ListStep.Selected).card.slot == 2)
        check(h.requests.size == 1)
    }

    @Test fun completedVisitDoesNotImmediatelyReadmit() {
        val root = fixture("feed").transform { if (it.isList()) it.copyNode(forward = false) else it }
        val h = RuntimeHarness(snapshot(root))
        val business = DynamicBrowsingBusiness(h.runtime)
        for (slot in 0..1) {
            val selected = business.advance(h.lease) as ListStep.Selected
            check(selected.card.slot == slot)
            check(business.acceptReturned(h.lease, selected, ChildResult(ChildResult.Status.COMPLETED, true), h.page))
        }
        check(business.advance(h.lease) == ListStep.Waiting)
        h.page = snapshot(root, 2, 1_600)
        check(business.advance(h.lease) == ListStep.Complete && h.released == 1)
        check(business.admissionRejection(h.page) != null)
        check(h.requests.isEmpty())
        business.onPage(snapshot(root.transform {
            if (it.viewId?.endsWith("/tab_title") == true) it.copyNode(selected = it.text == "附近") else it
        }))
        check(business.admissionRejection(h.page) == null)
    }

    /** Real root and detail implementations, with a controlled runtime and actual fixture transitions. */
    @Test fun rootAuthorizesVideoChildReturnsAndCompletesRound() {
        val feed = fixture("feed").transform { if (it.isList()) it.copyNode(forward = false) else it }
        val first = snapshot(feed)
        val lease = OperationLease::class.java.getDeclaredConstructor(String::class.java,
            RuntimeGeneration::class.java, String::class.java).newInstance("dynamic-browsing", first.generation, "root-test")
        var sequence = 1L
        var page = first
        var inVideo = false
        var released = false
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
                "refreshPage" -> {
                    sequence++
                    page = snapshot(if (inVideo) fixture("video") else feed, sequence, sequence * 600)
                    AccessibilityReadResult.Success(page)
                }
                "authorizeChild" -> {
                    check(auth == null && args[0] === lease && args[1] == page.version && !inVideo)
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
                    check(auth != null && owns(args[0]) && args[1] == page.version)
                    val request = args[2] as GestureIntentRequest
                    val tap = request.intent as GestureIntent.Tap
                    val target = tap.targetBounds.let { bounds ->
                        ScreenBounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
                    }
                    if (inVideo) {
                        check(target == DynamicReadingPage.read(page)?.close)
                    } else {
                        val card = checkNotNull(DynamicFeed.read(page)).cards[returns]
                        check(target in card.safeRegions)
                    }
                    taps++
                    inVideo = !inVideo
                    checkNotNull(child).onActionResult(RuntimeActionReceipt(checkNotNull(auth), page.version,
                        GestureResult(request.id, GestureStatus.COMPLETED)))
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
                    check(!inVideo && returns == grants)
                    released = true
                    true
                }
                else -> error("Unexpected closure runtime call: ${method.name}")
            }
        } as PublicRuntime
        val capture = Proxy.newProxyInstance(CaptureRuntime::class.java.classLoader,
            arrayOf(CaptureRuntime::class.java)) { _, _, _ -> error("Video must not capture") } as CaptureRuntime
        val ocr = Proxy.newProxyInstance(OcrRecognition::class.java.classLoader,
            arrayOf(OcrRecognition::class.java)) { _, _, _ -> error("Video must not recognize") } as OcrRecognition
        val business = createDynamicBrowsingBusiness(runtime, capture, ocr)
        check(business.automatic && business.id == "dynamic-browsing")
        check(business.admissionRejection(snapshot(fixture("video"))) != null)
        check(business.admissionRejection(first) == null)
        repeat(32) {
            if (!released) business.execute(lease)
        }
        check(released && grants == 2 && returns == 2 && taps == 4)
        check(business.admissionRejection(page) == "ADMISSION_IDLE")
    }

    private fun NodeSnapshot.kindForTest(name: String) = className?.substringAfterLast('.') == name

    @Test fun ordinaryDetailsRetainIdentityAfterScrollAndDetectRealEnd() {
        val empty = checkNotNull(DynamicReadingPage.read(snapshot(fixture("detail-empty"))))
        check(empty.kind == ReadingKind.ORDINARY && empty.bottom && empty.commentCount == 0)
        val few = checkNotNull(DynamicReadingPage.read(snapshot(fixture("detail-few"))))
        check(few.kind == ReadingKind.ORDINARY && few.bottom && few.commentCount == 2)
        val many = checkNotNull(DynamicReadingPage.read(snapshot(fixture("detail-many"))))
        check(many.kind == ReadingKind.ORDINARY && !many.bottom && many.commentCount == 51)
        check(many.images == 9 && many.body.isNotEmpty() && many.body.any { it.text == null })
        val text = checkNotNull(DynamicReadingPage.read(snapshot(fixture("detail-text"))))
        check(text.kind == ReadingKind.ORDINARY && text.commentCount == 131)
        val scrolled = checkNotNull(DynamicReadingPage.read(snapshot(fixture("detail-scrolled"))))
        check(scrolled.kind == ReadingKind.ORDINARY && !scrolled.bottom)
        val bottom = checkNotNull(DynamicReadingPage.read(snapshot(fixture("detail-bottom"))))
        check(bottom.kind == ReadingKind.ORDINARY && bottom.bottom && bottom.close == scrolled.close)
        check(many.close == ScreenBounds(30, 72, 92, 144))
        check(DynamicReadingPage.read(snapshot(fixture("feed"))) == null)
    }

    @Test fun imageCommentAndVideoContainersUseTheirOwnControls() {
        val image = checkNotNull(DynamicReadingPage.read(snapshot(fixture("image-rich"))))
        check(image.kind == ReadingKind.IMAGE && image.position?.current == 8 && image.position?.total == 9)
        check(image.commentCount == 129 && image.commentControl != null)
        val empty = checkNotNull(DynamicReadingPage.read(snapshot(fixture("image-empty"))))
        check(empty.kind == ReadingKind.IMAGE && empty.commentCount == 0)
        val single = fixture("image-empty").transform {
            if (it.viewId?.endsWith("/include_feed_tv_index") == true) it.copyNode(text = "1/1") else it
        }
        check(DynamicReadingPage.read(snapshot(single))?.position?.total == 1)
        val comments = checkNotNull(DynamicReadingPage.read(snapshot(fixture("image-comments"))))
        check(comments.kind == ReadingKind.IMAGE_COMMENTS && comments.close == image.close)
        check(comments.comments.isNotEmpty() && comments.commentCount == 129 && comments.commentControl == null)
        check((comments.viewport?.bottom ?: 1600) <= 1469)
        check(comments.comments.all { it.text == null && it.bounds.bottom <= 1469 })
        val redacted = fixture("image-comments").transform {
            if (it.editable) it.copyNode(text = null) else it
        }
        val visualOnly = checkNotNull(DynamicReadingPage.read(snapshot(redacted)))
        check(visualOnly.comments == comments.comments)
        val nativeFixture = fixture("image-comments").transform {
            if (it.viewId?.endsWith("/tv_comment_content") == true)
                it.copyNode(text = "原生文字123", editable = false) else it
        }
        val native = checkNotNull(DynamicReadingPage.read(snapshot(nativeFixture)))
        check(native.comments.isNotEmpty() && native.comments.all { it.text == "原生文字123" })
        check(visualOnly.comments.none { it.bounds.intersect(ScreenBounds(0, 1469, 720, 1600)) != null })
        val video = checkNotNull(DynamicReadingPage.read(snapshot(fixture("video"))))
        check(video.kind == ReadingKind.VIDEO && video.close == ScreenBounds(30, 70, 102, 142))
        check(video.viewport == null && video.body.isEmpty())
    }

    @Test fun detailIdentitySurvivesUnavailableControlsAndRejectsBareContainers() {
        val image = fixture("image-rich")
        val hiddenControls = image.transform { node ->
            if (node.viewId?.substringAfterLast('/') in setOf("include_feed_top", "include_feed_img_close",
                    "include_feed_tv_index", "include_feed_function_layout", "include_feed_comment_container"))
                node.copyNode(visible = false, enabled = false, bounds = ScreenBounds(0, 0, 0, 0))
            else node
        }
        val surface = checkNotNull(DynamicReadingPage.read(snapshot(hiddenControls)))
        check(surface.kind == ReadingKind.IMAGE && surface.close == null && surface.commentControl == null)
        check(surface.position?.current == 8 && surface.viewport != null)
        val noSwipe = hiddenControls.transform { node ->
            if (node.viewId?.endsWith("/viewpager") == true) node.copyNode(enabled = false) else node
        }
        check(DynamicReadingPage.read(snapshot(noSwipe))?.let { it.kind == ReadingKind.IMAGE && it.viewport == null } == true)
        val video = fixture("video").transform { node ->
            if (node.viewId?.endsWith("/lua_global_media_view") == true)
                node.copyNode(visible = false, enabled = false, bounds = ScreenBounds(0, 0, 0, 0))
            else node
        }
        check(DynamicReadingPage.read(snapshot(video))?.kind == ReadingKind.VIDEO)
        val ordinary = fixture("detail-many").transform { node ->
            if (node.bounds == ScreenBounds(30, 72, 92, 144))
                node.copyNode(visible = false, enabled = false, bounds = ScreenBounds(0, 0, 0, 0))
            else node
        }
        check(DynamicReadingPage.read(snapshot(ordinary))?.let { it.kind == ReadingKind.ORDINARY && it.close == null } == true)
        val bare = image.transform { node ->
            if (node.viewId?.endsWith("/imagebrowser_iv_switcher") == true) node.copyNode(children = emptyList()) else node
        }
        check(DynamicReadingPage.read(snapshot(bare)) == null)
        check(DynamicReadingPage.read(snapshot(image, partial = ReadRejection.BUDGET_NODES)) == null)
    }

    /** The real child and shared return consume a controlled runtime capability; no platform actions. */
    private inner class DetailHarness(private val detail: String, private val captureDelay: Long = 0L) {
        var now = 1_000L
        private var sequence = 0L
        private var scene = "feed"
        private var evidence: PageSnapshot? = null
        private val origin = checkNotNull(DynamicFeed.read(snapshot(fixture("feed"))))
        var active = true
        var outcome: ChildResult? = null
        var modifyDetail: (NodeSnapshot) -> NodeSnapshot = { it }
        val faults = mutableListOf<String>()
        val requests = mutableListOf<GestureIntentRequest>()
        lateinit var child: DynamicReadingTransaction
        lateinit var auth: ChildAuthorization
        val runtime = Proxy.newProxyInstance(PublicRuntime::class.java.classLoader, arrayOf(PublicRuntime::class.java)) { _, method, args ->
            when (method.name) {
                "isCurrent" -> active && args[0] === auth
                "isPageCurrent" -> active && args[0] === auth && args[1] === evidence
                "refreshPage" -> {
                    val raw = fixture(scene)
                    val page = snapshot(if (scene == "feed") raw else modifyDetail(raw), ++sequence, now)
                    evidence = page
                    AccessibilityReadResult.Success(page)
                }
                "gestureCoordinates" -> GestureCoordinateContext(0, 720, 1600, 1f, 0)
                "submitAction" -> {
                    check(active && args[0] === auth && args[1] == evidence?.version)
                    val request = args[2] as GestureIntentRequest
                    requests += request
                    val intent = request.intent
                    if (intent is GestureIntent.Tap) {
                        val source = evidence?.let(DynamicReadingPage::read)
                        scene = when {
                            scene == "feed" -> detail
                            source?.commentControl?.let {
                                intent.targetBounds.left == it.left && intent.targetBounds.top == it.top &&
                                    intent.targetBounds.right == it.right && intent.targetBounds.bottom == it.bottom
                            } == true -> "image-comments"
                            source?.close?.let {
                                intent.targetBounds.left == it.left && intent.targetBounds.top == it.top &&
                                    intent.targetBounds.right == it.right && intent.targetBounds.bottom == it.bottom
                            } == true -> "feed"
                            else -> error("Unexpected component click")
                        }
                    }
                    child.onActionResult(RuntimeActionReceipt(auth, args[1] as Long, GestureResult(request.id, GestureStatus.COMPLETED)))
                    ActionResult.Submitted(request.id)
                }
                "completeChild" -> {
                    check(args[0] === auth && args[1] == evidence?.version && scene == "feed")
                    outcome = args[2] as ChildResult
                    active = false
                    true
                }
                "reportPageFault" -> { faults += args[1] as String; Unit }
                else -> error("Unexpected detail runtime call")
            }
        } as PublicRuntime

        init {
            val text = if (captureDelay == 0L) DynamicText() else {
                val capture = Proxy.newProxyInstance(CaptureRuntime::class.java.classLoader,
                    arrayOf(CaptureRuntime::class.java)) { _, method, args ->
                    when (method.name) {
                        "isPageCurrent" -> active && args[0] === auth && args[1] === evidence
                        "capturePage" -> {
                            now += captureDelay
                            AccessibilityReadResult.Rejected(ReadRejection.BUSY)
                        }
                        else -> error("Unexpected capture call")
                    }
                } as CaptureRuntime
                val ocr = Proxy.newProxyInstance(OcrRecognition::class.java.classLoader,
                    arrayOf(OcrRecognition::class.java)) { _, _, _ -> error("Rejected capture must not recognize") } as OcrRecognition
                DynamicText(capture, ocr, elapsedMs = { now })
            }
            child = DynamicReadingTransaction(runtime, text, origin.shape, origin.cards.first().slot,
                clock = { now }, random = Random(7))
            auth = ChildAuthorization::class.java.getDeclaredConstructor(String::class.java, String::class.java,
                RuntimeGeneration::class.java, String::class.java, String::class.java, String::class.java)
                .newInstance("root", child.id, RuntimeGeneration(1), "dynamic-browsing", "child", "task")
        }

        fun advance() = child.execute(auth)
    }

    @Test fun videoReturnsWithoutReadingAndExpiredBudgetNeverSubmitsAnotherSwipe() {
        val video = DetailHarness("video")
        video.advance()
        video.advance()
        check(video.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
        check(video.requests.size == 2 && video.requests.all { it.intent is GestureIntent.Tap })
        val normal = DetailHarness("detail-many")
        normal.advance()
        normal.advance()
        normal.now += 20_000
        normal.advance()
        check(normal.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
        check(normal.requests.size == 2 && normal.requests.all { it.intent is GestureIntent.Tap })
        val cancelled = DetailHarness("video")
        cancelled.active = false
        cancelled.advance()
        check(cancelled.requests.isEmpty() && cancelled.outcome == null)
    }

    @Test fun richImageOpensCommentOnceAndReturnsDirectlyFromOverlay() {
        val rich = DetailHarness("image-rich")
        rich.advance()
        rich.advance()
        rich.now += 60_000
        rich.advance()
        rich.advance()
        rich.now += 20_000
        rich.advance()
        check(rich.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
        check(rich.requests.size == 3 && rich.requests.all { it.intent is GestureIntent.Tap })
        val noComments = DetailHarness("image-empty")
        noComments.advance()
        noComments.advance()
        noComments.now += 60_000
        noComments.advance()
        check(noComments.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
        check(noComments.requests.size == 2)
    }

    @Test fun imageTransactionKeepsIdentityWhileToolbarTemporarilyUnavailable() {
        val h = DetailHarness("image-rich")
        h.advance()
        h.modifyDetail = { root -> root.transform { node ->
            if (node.viewId?.substringAfterLast('/') in setOf("include_feed_top", "include_feed_img_close",
                    "include_feed_tv_index")) node.copyNode(visible = false, enabled = false,
                bounds = ScreenBounds(0, 0, 0, 0)) else node
        } }
        h.advance()
        check(h.faults.all { it == "DYNAMIC_CAPTURE_UNAVAILABLE" } && h.outcome == null)
        h.modifyDetail = { it }
        h.now += 60_000
        h.advance()
        h.advance()
        h.now += 20_000
        h.advance()
        check(h.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
        check(h.faults.all { it == "DYNAMIC_CAPTURE_UNAVAILABLE" })
    }

    @Test fun ocrPreparationDoesNotConsumeApprovedReadingInterval() {
        val h = DetailHarness("detail-many", captureDelay = 60_001L)
        h.advance()
        h.advance()
        check(h.now > 60_000L && h.outcome == null && h.requests.size == 1)
        h.now += 60_000L
        h.advance()
        check(h.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
        check(h.requests.size == 2)
    }

    @Test fun captureRejectionIsReportedIndependentlyAndDoesNotPoisonOtherCrops() {
        val h = DetailHarness("video")
        val page = snapshot(fixture("image-comments"))
        val missing = listOf(
            ReadingTextSample(ScreenBounds(0, 0, 10, 10), null),
            ReadingTextSample(ScreenBounds(10, 0, 20, 10), null)
        )
        val failures = mutableListOf<String>()
        var captures = 0
        val capture = Proxy.newProxyInstance(CaptureRuntime::class.java.classLoader,
            arrayOf(CaptureRuntime::class.java)) { _, method, _ ->
            check(method.name == "capturePage")
            captures++
            AccessibilityReadResult.Rejected(if (captures == 1) ReadRejection.BUSY else ReadRejection.STALE)
        } as CaptureRuntime
        val ocr = Proxy.newProxyInstance(OcrRecognition::class.java.classLoader,
            arrayOf(OcrRecognition::class.java)) { _, _, _ -> error("No valid image was acquired") } as OcrRecognition
        check(DynamicText(capture, ocr, elapsedMs = { 0L }).count(
            h.auth, page, missing, emptyList()) { failures += it } == (null to null))
        check(captures == 2)
        check(failures == listOf("DYNAMIC_CAPTURE_BUSY", "DYNAMIC_CAPTURE_STALE"))
    }

    @Test fun nativeTextUsesNoCaptureOrOcrAndUnknownDoesNotBecomeZero() {
        val h = DetailHarness("video")
        val page = snapshot(fixture("image-comments"))
        val samples = listOf(ReadingTextSample(ScreenBounds(0, 0, 10, 10), "文字123"))
        val capture = Proxy.newProxyInstance(CaptureRuntime::class.java.classLoader,
            arrayOf(CaptureRuntime::class.java)) { _, _, _ -> error("Native text must not capture") } as CaptureRuntime
        val ocr = Proxy.newProxyInstance(OcrRecognition::class.java.classLoader,
            arrayOf(OcrRecognition::class.java)) { _, _, _ -> error("Native text must not recognize") } as OcrRecognition
        val adapter = DynamicText(capture, ocr, elapsedMs = { error("Native text needs no OCR deadline") })
        check(adapter.count(h.auth, page, samples, emptyList()) { error(it) } == (5 to null))
        val unavailable = listOf(ReadingTextSample(ScreenBounds(0, 0, 10, 10), null))
        val failures = mutableListOf<String>()
        check(DynamicText().count(h.auth, page, unavailable, samples) { failures += it } == (null to 5))
        check(failures == listOf("DYNAMIC_CAPTURE_UNAVAILABLE"))
    }

}
