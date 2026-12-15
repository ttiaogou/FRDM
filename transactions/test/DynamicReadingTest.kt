package com.freedom.transactions.dynamic

import com.freedom.runtime.api.pageOrNull
import com.freedom.runtime.api.PageDemand
import com.freedom.accessibility.api.AccessibilityClient
import com.freedom.accessibility.api.AccessibilityAuthorization
import com.freedom.accessibility.api.AccessibilityStatus
import com.freedom.accessibility.api.AccessibilityTarget
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ReadRejection
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.WindowSnapshot
import com.freedom.core.accessibility.gesture.GestureCoordinateContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.HorizontalPagingDirection
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.GestureApi
import com.freedom.gesture.api.GestureListener
import com.freedom.gesture.api.GestureRequestGuard
import com.freedom.gesture.api.GestureResult
import com.freedom.gesture.api.GestureStatus
import com.freedom.runtime.api.ActionResult
import com.freedom.runtime.api.ChildAuthorization
import com.freedom.runtime.api.ChildResult
import com.freedom.runtime.api.OperationLease
import com.freedom.accessibility.api.PageSnapshot
import com.freedom.runtime.api.PublicRuntime
import com.freedom.ocr.OcrRecognition
import com.freedom.runtime.api.RuntimeActionReceipt
import com.freedom.runtime.api.RuntimeRoundOutcome
import com.freedom.runtime.api.RuntimeGeneration
import com.freedom.runtime.api.RuntimeFactNature
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.concurrent.Executor
import com.freedom.reading.ReadingContent
import com.freedom.reading.Richness
import kotlin.random.Random
import com.freedom.reading.ListReadingAction
import com.freedom.reading.ReadingPolicy

class DynamicReadingTest {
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
        enabled: Boolean = this.enabled, clickable: Boolean = this.clickable
    ) = NodeSnapshot(className, viewId, text, contentDescription, bounds, visible, clickable, children,
        truncated, editable, enabled, password, longClickable, scrollable, selected, forward, canScrollBackward,
        focusable, hasClickAction)

    private fun NodeSnapshot.transform(f: (NodeSnapshot) -> NodeSnapshot): NodeSnapshot =
        f(copyNode(children = children.map { it.transform(f) }))

    private fun NodeSnapshot.isList() = className?.endsWith("RecyclerView") == true && visibleToUser && bounds.valid()

    @Test fun ordinaryDetailsRetainIdentityAfterScrollAndDetectRealEnd() {
        val empty = checkNotNull(DynamicReadingPage.read(snapshot(fixture("detail-empty"))))
        check(empty.kind == ReadingKind.ORDINARY && empty.bottom && empty.commentCount == 0)
        val few = checkNotNull(DynamicReadingPage.read(snapshot(fixture("detail-few"))))
        check(few.kind == ReadingKind.ORDINARY && few.bottom && few.commentCount == 2)
        val manySample = snapshot(fixture("detail-many"))
        val many = checkNotNull(DynamicReadingPage.read(manySample))
        check(DynamicReadingPage.read(manySample.copy(version = 2)) == many)
        check(many.kind == ReadingKind.ORDINARY && !many.bottom && many.commentCount == 51)
        check(many.images == 9 && many.body.isNotEmpty() && many.body.any { it.text == null })
        val unmarked = fixture("detail-many").transform { node ->
            if (node.isList()) node.copyNode(scrollable = false, forward = false) else node
        }
        check(many.viewport != null)
        check(DynamicReadingPage.read(snapshot(unmarked)) == many)
        val disabled = unmarked.transform { node ->
            if (node.isList()) node.copyNode(enabled = false) else node
        }
        check(DynamicReadingPage.read(snapshot(disabled))?.let {
            it.kind == ReadingKind.ORDINARY && !it.bottom && it.viewport == null
        } == true)
        val text = checkNotNull(DynamicReadingPage.read(snapshot(fixture("detail-text"))))
        check(text.kind == ReadingKind.ORDINARY && text.commentCount == 131)
        val scrolled = checkNotNull(DynamicReadingPage.read(snapshot(fixture("detail-scrolled"))))
        check(scrolled.kind == ReadingKind.ORDINARY && !scrolled.bottom)
        val bottom = checkNotNull(DynamicReadingPage.read(snapshot(fixture("detail-bottom"))))
        check(bottom.kind == ReadingKind.ORDINARY && bottom.bottom && bottom.close == scrolled.close)
        for (name in listOf("detail-empty", "detail-few", "detail-bottom")) {
            val marked = fixture(name).transform { node ->
                if (node.isList()) node.copyNode(forward = true, scrollable = false) else node
            }
            check(DynamicReadingPage.read(snapshot(marked))?.bottom == true)
        }
        check(many.close == ScreenBounds(30, 72, 92, 144))
        val unmarkedClose = fixture("detail-many").transform { node ->
            if (node.bounds == many.close) node.copyNode(clickable = false) else node
        }
        check(DynamicReadingPage.read(snapshot(unmarkedClose)) == many)
        val protectedClose = unmarkedClose.transform { node ->
            if (node.bounds == many.close) node.copyNode(editable = true) else node
        }
        check(DynamicReadingPage.read(snapshot(protectedClose)) == many.copy(close = null))
        check(DynamicReadingPage.read(snapshot(fixture("feed"))) == null)
    }

    @Test fun imageCommentAndVideoContainersUseTheirOwnControls() {
        val image = checkNotNull(DynamicReadingPage.read(snapshot(fixture("image-rich"))))
        check(image.kind == ReadingKind.IMAGE && image.position?.current == 8 && image.position?.total == 9)
        check(image.commentCount == 129 && image.commentControl != null)
        val unmarkedImage = fixture("image-rich").transform { node ->
            when (node.viewId?.substringAfterLast('/')) {
                "viewpager" -> node.copyNode(scrollable = false, forward = false)
                "include_feed_img_close", "include_feed_comment_container" -> node.copyNode(clickable = false)
                else -> node
            }
        }
        check(image.viewport != null)
        check(DynamicReadingPage.read(snapshot(unmarkedImage)) == image)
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
        val unmarkedComments = fixture("image-comments").transform { node ->
            if (node.viewId?.endsWith("/list_view_feed_comment") == true)
                node.copyNode(scrollable = false) else node
        }
        check(comments.viewport != null && !comments.bottom)
        check(DynamicReadingPage.read(snapshot(unmarkedComments)) == comments)
        val boundary = unmarkedComments.transform { node ->
            if (node.viewId?.endsWith("/list_view_feed_comment") == true)
                node.copyNode(forward = false) else node
        }
        check(DynamicReadingPage.read(snapshot(boundary)) == comments.copy(bottom = true))
        val disabledComments = unmarkedComments.transform { node ->
            if (node.viewId?.endsWith("/list_view_feed_comment") == true)
                node.copyNode(enabled = false) else node
        }
        check(DynamicReadingPage.read(snapshot(disabledComments))?.viewport == null)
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
        val unmarkedVideo = fixture("video").transform { node ->
            if (node.bounds == video.close) node.copyNode(clickable = false) else node
        }
        check(DynamicReadingPage.read(snapshot(unmarkedVideo)) == video)
        val disabledVideo = unmarkedVideo.transform { node ->
            if (node.bounds == video.close) node.copyNode(enabled = false) else node
        }
        check(DynamicReadingPage.read(snapshot(disabledVideo)) == video.copy(close = null))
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
    @Test fun fieldLimitedDetailConsumesOwnGeometryAndRejectsMissingRelevantEvidence() {
        val field = NodeSnapshot.FieldRead.COMPLETE
        fun sampled(name: String, cut: String?, unknownStructure: Boolean = false): PageSnapshot {
            val root = fixture(name)
            fun copy(n: NodeSnapshot, index: Int): NodeSnapshot {
                val children = n.children.mapIndexed { i, child -> copy(child, i) }.toMutableList()
                if (index == -1) children += NodeSnapshot("TextView", "unrelated", "prefix", null,
                    ScreenBounds(0, 0, 1, 1), false, false, emptyList(), true,
                    originalChildCount = 0, indexInParent = children.size,
                    classNameRead = field, viewIdRead = if (unknownStructure) NodeSnapshot.FieldRead.UNKNOWN else field,
                    textRead = NodeSnapshot.FieldRead.TRUNCATED, contentDescriptionRead = field)
                val protected = n.editable || n.password
                val omitted = cut != null && n.viewId?.endsWith("/" + cut) == true
                val textRead = if (protected) NodeSnapshot.FieldRead.SUPPRESSED
                    else if (omitted) NodeSnapshot.FieldRead.TRUNCATED else field
                return NodeSnapshot(n.className, n.viewId, n.text.takeUnless { protected },
                    n.contentDescription.takeUnless { protected }, n.bounds, n.visibleToUser,
                    n.clickable, children, omitted || children.any { it.truncated },
                    editable = n.editable, enabled = n.enabled, password = n.password,
                    longClickable = n.longClickable, scrollable = n.scrollable, selected = n.selected,
                    canScrollForward = n.canScrollForward, canScrollBackward = n.canScrollBackward,
                    focusable = n.focusable, hasClickAction = n.hasClickAction,
                    originalChildCount = children.size, indexInParent = index,
                    classNameRead = field, viewIdRead = field, textRead = textRead,
                    contentDescriptionRead = if (protected) NodeSnapshot.FieldRead.SUPPRESSED else field)
            }
            return snapshot(copy(root, -1), partial = ReadRejection.BUDGET_FIELD)
        }
        val video = sampled("video", null)
        check(DynamicReadingPage.read(video)?.close == ScreenBounds(30, 70, 102, 142))
        val image = checkNotNull(DynamicReadingPage.read(sampled("image-rich", null)))
        check(image.position?.current == 8 && image.position?.total == 9)
        check(image.commentCount == 129 && image.commentControl != null)
        val missingIndex = sampled("image-rich", "include_feed_tv_index")
        val limited = checkNotNull(DynamicReadingPage.read(missingIndex))
        check(limited.kind == ReadingKind.IMAGE && limited.close == image.close)
        check(!limited.readingEvidenceComplete && limited.position == null && limited.viewport == null &&
            limited.commentControl == null && limited.body.isEmpty() && limited.comments.isEmpty() &&
            limited.progress.isEmpty())
        check(DynamicReadingPage.read(sampled("video", null, unknownStructure = true)) == null)
        check(DynamicReadingPage.read(video.copy(finishedStatus = video.finishedStatus.copy(windowRevision = 2L))) == null)

        // Exercise the actual detail transaction's refresh and return path;
        // the existing harness binds the exact current observation per action.
        val h = DetailHarness("video")
        h.modifyDetail = { video.nodes }
        h.partialDetail = true
        h.advance()
        h.advance()
        check(h.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
        check(h.requests.size == 2 && h.requests.all { it.intent is GestureIntent.Tap })

        // Missing index is not a missing page. Before content preparation it
        // cannot start a plan, and after preparation it cannot veto expiry/return.
        val imageVisit = DetailHarness("image-rich")
        imageVisit.modifyDetail = { missingIndex.nodes }
        imageVisit.partialDetail = true
        imageVisit.advance()
        check(imageVisit.child.confirmsScopedPage(missingIndex))
        imageVisit.advance()
        check(imageVisit.outcome == null && imageVisit.requests.size == 1)
        check("DYNAMIC_READING_EVIDENCE_UNAVAILABLE" in imageVisit.faults)
        check(imageVisit.confirmedFaults.isEmpty())
        imageVisit.modifyDetail = { it }
        imageVisit.partialDetail = false
        imageVisit.advance()
        imageVisit.now += 20_000
        imageVisit.modifyDetail = { missingIndex.nodes }
        imageVisit.partialDetail = true
        imageVisit.advance()
        check(imageVisit.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
        check(imageVisit.requests.size == 2 && imageVisit.requests.all { it.intent is GestureIntent.Tap })
    }

    private inner class DetailHarness(private val detail: String, private val captureDelay: Long = 0L) {
        var now = 1_000L
        // Navigation wait advances only the fixture's independent observation clock.
        private var navigationElapsed = 0L
        private var sequence = 0L
        val reads: Long get() = sequence
        private var scene = "feed"
        private var revision = 1L
        private var evidence: PageSnapshot? = null
        var firstDetailVersion: Long? = null
            private set
        val originChecks = mutableMapOf<Long, Int>()
        private fun atOrigin(page: PageSnapshot): Boolean {
            originChecks[page.version] = (originChecks[page.version] ?: 0) + 1
            fun hasHome(n: NodeSnapshot): Boolean =
                n.viewId == "com.immomo.momo:id/home_page_layout" || n.children.any(::hasHome)
            return hasHome(page.nodes)
        }
        var active = true
        var entryArrives = true
        var commentArrives = true
        var targetRegions: List<ScreenBounds>? = listOf(ScreenBounds(30, 302, 690, 343))
        var locateOverride: (() -> List<ScreenBounds>?)? = null
        var pendingEntry = false
        var entryReceipt = GestureStatus.COMPLETED
        var foreignPage = false
        var outcome: ChildResult? = null
        var modifyDetail: (NodeSnapshot) -> NodeSnapshot = { it }
        var partialDetail = false
        val faults = mutableListOf<String>()
        val confirmedFaults = mutableListOf<String>()
        val faultActions = mutableListOf<Pair<String, String?>>()
        val requests = mutableListOf<GestureIntentRequest>()
        var swipeStatus = GestureStatus.COMPLETED
        var rejectSwipe = false
        var invalidateDuringCapture = false
        var captureCalls = 0
        var queuedAuxiliary: Runnable? = null
        fun runAuxiliary() {
            val task = checkNotNull(queuedAuxiliary)
            queuedAuxiliary = null
            task.run()
        }
        lateinit var child: DynamicReadingTransaction
        lateinit var auth: ChildAuthorization
        val runtime = Proxy.newProxyInstance(PublicRuntime::class.java.classLoader, arrayOf(PublicRuntime::class.java)) { _, method, args ->
            when (method.name) {
                "isCurrent" -> active && args[0] === auth
                "completeChild" -> {
                    check(args[0] === auth && args[1] == evidence?.version && scene == "feed")
                    outcome = args[2] as ChildResult
                    active = false
                    true
                }
                "reportPageFact" -> {
                    faults += args[1] as String
                    if (args[2] == RuntimeFactNature.FAULT) {
                        confirmedFaults += args[1] as String
                        faultActions += (args[1] as String) to (args[3] as String?)
                    }
                    Unit
                }
                "reportWaitFact" -> Unit
                else -> error("Unexpected detail runtime call")
            }
        } as PublicRuntime

        private fun status() = snapshot(fixture("feed"), version = revision).finishedStatus
        private val platform = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
            arrayOf(AccessibilityClient::class.java)) { _, method, args ->
            when (method.name) {
                "status" -> status()
                "readPage" -> {
                    if (pendingEntry || !active) AccessibilityReadResult.Rejected(ReadRejection.BUSY)
                    else {
                        val raw = fixture(scene)
                        val partial = partialDetail && scene != "feed" && !foreignPage
                        val page = snapshot(if (foreignPage) NodeSnapshot("FrameLayout", null, null, null,
                            window, true, false, emptyList(), false)
                            else if (scene == "feed") raw else modifyDetail(raw), ++sequence,
                            now + navigationElapsed, partial = if (partial) ReadRejection.BUDGET_FIELD else null)
                            .copy(sampledStatus = status(), finishedStatus = status())
                        evidence = page
                        if (scene != "feed" && firstDetailVersion == null) firstDetailVersion = page.version
                        if (partial) AccessibilityReadResult.Partial(page, ReadRejection.BUDGET_FIELD)
                        else AccessibilityReadResult.Success(page)
                    }
                }
                "validateActionWindow" -> {
                    check(args[0] == evidence?.window && args[2] == null)
                    AccessibilityReadResult.Success(null)
                }
                else -> error("Unexpected detail platform call: " + method.name)
            }
        } as AccessibilityClient

        private val gesture = object : GestureApi {
            override fun coordinates() = GestureCoordinateContext(0, 720, 1600, 1f, 0)
            override fun submit(request: GestureIntentRequest, guard: GestureRequestGuard, listener: GestureListener): Boolean {
                requests += request
                val intent = request.intent
                val swipe = intent is GestureIntent.HorizontalPagingSwipe || intent is GestureIntent.VerticalSwipe
                if (swipe && rejectSwipe) return false
                val area = when (intent) {
                    is GestureIntent.Tap -> intent.targetBounds
                    is GestureIntent.VerticalSwipe -> intent.viewport
                    is GestureIntent.HorizontalPagingSwipe -> intent.viewport
                    else -> error("Unexpected gesture intent")
                }
                val allowed = guard.dispatchIfAllowed(request, area, 0) { mark -> mark(); true }
                if (!allowed) {
                    listener.onResult(GestureResult(request.id, GestureStatus.NOT_DISPATCHED))
                    return true
                }
                val status = if (swipe) swipeStatus else entryReceipt
                if (intent is GestureIntent.Tap && status != GestureStatus.NOT_DISPATCHED) {
                    val source = evidence?.let(DynamicReadingPage::read)
                    val next = when {
                        scene == "feed" -> if (entryArrives) detail else "feed"
                        source?.commentControl?.let {
                            intent.targetBounds.left == it.left && intent.targetBounds.top == it.top &&
                                intent.targetBounds.right == it.right && intent.targetBounds.bottom == it.bottom
                        } == true -> if (commentArrives) "image-comments" else scene
                        source?.close?.let {
                            intent.targetBounds.left == it.left && intent.targetBounds.top == it.top &&
                                intent.targetBounds.right == it.right && intent.targetBounds.bottom == it.bottom
                        } == true -> "feed"
                        else -> error("Unexpected component click")
                    }
                    if (next != scene) { scene = next; revision++; evidence = null }
                }
                listener.onResult(GestureResult(request.id, status))
                listener.onDrained(request.id)
                return true
            }
            override fun cancel(id: String) = true
            override fun close() = Unit
        }

        init {
            val text = if (captureDelay == 0L) DynamicText() else {
                val capture = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
                    arrayOf(AccessibilityClient::class.java)) { _, method, args ->
                    when (method.name) {
                        "status" -> status()
                        "captureWindow" -> {
                            @Suppress("UNCHECKED_CAST")
                            val current = args[5] as () -> Boolean
                            if (!current()) AccessibilityReadResult.Rejected(ReadRejection.STALE)
                            else {
                                val page = checkNotNull(evidence)
                                check(args[0] == page.window && args[1] == page.finishedStatus)
                                captureCalls++
                                now += captureDelay
                                if (invalidateDuringCapture) { revision++; evidence = null }
                                AccessibilityReadResult.Rejected(ReadRejection.BUSY)
                            }
                        }
                        else -> error("Unexpected capture call")
                    }
                } as AccessibilityClient
                val ocr = Proxy.newProxyInstance(OcrRecognition::class.java.classLoader,
                    arrayOf(OcrRecognition::class.java)) { _, _, _ -> error("Rejected capture must not recognize") } as OcrRecognition
                DynamicText(capture, ocr, elapsedMs = { now }, executor = Executor {
                    check(queuedAuxiliary == null)
                    queuedAuxiliary = it
                })
            }
            child = DynamicReadingTransaction(runtime, platform, gesture, text, ::atOrigin,
                { page -> if (atOrigin(page)) {
                    val override = locateOverride
                    if (override == null) targetRegions else override()
                } else emptyList() },
                clock = { now }, random = Random(7), navigationPause = { delay ->
                    check(delay in 500L..700L)
                    navigationElapsed += delay
                })
            auth = ChildAuthorization::class.java.getDeclaredConstructor(String::class.java, String::class.java,
                RuntimeGeneration::class.java, String::class.java, String::class.java, String::class.java)
                .newInstance("root", child.id, RuntimeGeneration(1), "other-authorized-business", "child", "task")
        }

        fun advance() = child.execute(auth)
    }

    @Test fun videoReturnsWithoutReadingAndExpiredBudgetNeverSubmitsAnotherSwipe() {
        val video = DetailHarness("video")
        video.advance()
        video.advance()
        check(video.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
        check(video.requests.size == 2 && video.requests.all { it.intent is GestureIntent.Tap })
        // The entered detail sample is classified once in execute and once in
        // return preparation. Rechecking its side and locating close must not
        // restart the source classifier or parse the same detail again.
        check(video.originChecks[checkNotNull(video.firstDetailVersion)] == 2)
        check(video.reads >= 4L)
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

    @Test fun commentEntryNoProgressRequiresCompletedReceiptAndSameImage() {
        for (status in listOf(GestureStatus.COMPLETED, GestureStatus.UNKNOWN, GestureStatus.CANCELLED)) {
            val h = DetailHarness("image-rich")
            h.commentArrives = false
            h.advance()
            h.advance()
            h.now += 60_000L
            h.entryReceipt = status
            h.advance()
            check(h.requests.size == 2 && h.outcome == null)
            h.advance()
            check(h.confirmedFaults.isEmpty() && h.requests.size == 2)
            h.now += 600L
            h.advance()
            check(h.requests.size == 3 && h.requests.all { it.intent is GestureIntent.Tap })
            check(h.outcome == if (status == GestureStatus.COMPLETED)
                ChildResult(ChildResult.Status.FAILED, true, "DYNAMIC_COMMENT_ENTRY_NO_PROGRESS")
            else ChildResult(ChildResult.Status.UNKNOWN, true, "DYNAMIC_COMMENT_ENTRY_RESULT_UNCONFIRMED"))
            check(h.confirmedFaults == if (status == GestureStatus.COMPLETED)
                listOf("DYNAMIC_COMMENT_ENTRY_NO_PROGRESS") else emptyList<String>())
        }
    }

    @Test fun commentEntryDifferentFirstImageCannotConfirmOriginalImageNoProgress() {
        val h = DetailHarness("image-rich")
        h.commentArrives = false
        h.advance()
        h.advance()
        h.now += 60_000L
        h.advance()
        check(h.requests.size == 2 && h.outcome == null)
        h.modifyDetail = { root -> root.transform { node ->
            if (node.viewId?.endsWith("/include_feed_tv_index") == true) node.copyNode(text = "1/9") else node
        } }
        h.advance()
        check(h.requests.size == 2 && h.confirmedFaults.isEmpty())
        h.modifyDetail = { it }
        h.now += 600L
        h.advance()
        check(h.requests.size == 3 && h.outcome ==
            ChildResult(ChildResult.Status.UNKNOWN, true, "DYNAMIC_COMMENT_ENTRY_RESULT_UNCONFIRMED"))
        check(h.confirmedFaults.isEmpty())
    }

    @Test fun commentImageMismatchReturnsWithoutReadingOrWaitingForOldIndex() {
        val h = DetailHarness("image-rich")
        h.advance()
        h.advance()
        h.now += 60_000L
        h.advance()
        check(h.requests.size == 2 && h.outcome == null)
        // The comment surface is confirmed, but its index differs from the entry image.
        h.modifyDetail = { root -> root.transform { node ->
            if (node.viewId?.endsWith("/include_feed_tv_index") == true) node.copyNode(text = "1/9") else node
        } }
        h.advance()
        check(h.requests.size == 3 && h.requests.all { it.intent is GestureIntent.Tap })
        check(h.outcome == ChildResult(ChildResult.Status.FAILED, true, "DYNAMIC_COMMENT_ENTRY_UNCONFIRMED"))
        check(h.confirmedFaults.isEmpty())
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

    private fun DetailHarness.startAtFirstImage() {
        modifyDetail = { root -> root.transform { node ->
            if (node.viewId?.endsWith("/include_feed_tv_index") == true) node.copyNode(text = "1/9")
            else if (node.viewId?.endsWith("/include_feed_tv_comment") == true) node.copyNode(text = "评论")
            else node
        } }
        advance()
    }

    private fun DetailHarness.swipes() = requests.filter { it.intent is GestureIntent.HorizontalPagingSwipe }

    private fun DetailHarness.advanceUntilSwipes(count: Int) {
        repeat(100) {
            if (swipes().size >= count) return
            now += advance() ?: 500L
        }
        check(swipes().size >= count)
    }

    @Test fun undispatchedReadingActionRetainsCurrentTimeSlot() {
        for (reject in listOf(false, true)) {
            val h = DetailHarness("image-rich")
            h.startAtFirstImage()
            h.rejectSwipe = reject
            h.swipeStatus = GestureStatus.NOT_DISPATCHED
            h.advanceUntilSwipes(1)
            h.rejectSwipe = false
            h.swipeStatus = GestureStatus.COMPLETED
            // A rejected submission and a NOT_DISPATCHED receipt both retain
            // the current slot. The fake clock stays inside that same slot.
            repeat(2) { if (h.swipes().size == 1) h.advance() }
            check(h.swipes().size == 2)
            check(h.confirmedFaults.isEmpty())
            h.now += 60_000L
            h.advance()
            check(h.swipes().size == 2)
        }
    }

    @Test fun unchangedImageDoesNotInvalidateLaterScheduledTurns() {
        val h = DetailHarness("image-rich")
        h.startAtFirstImage()
        h.advanceUntilSwipes(1)
        // The runtime returns COMPLETED, but all fresh snapshots still say 1/9.
        h.advanceUntilSwipes(2)
        val turns = h.swipes().map { it.intent as GestureIntent.HorizontalPagingSwipe }
        check(turns.size == 2 && turns[0].direction == turns[1].direction)
        check(h.confirmedFaults == listOf("DYNAMIC_HORIZONTAL_NO_PROGRESS"))
        check(h.faultActions == listOf("DYNAMIC_HORIZONTAL_NO_PROGRESS" to h.swipes().first().id))
        check(h.faultActions.single().second != h.swipes().last().id)
        h.now += 60_000L
        h.advance()
        check(h.swipes().size == 2)
        check(h.outcome == ChildResult(ChildResult.Status.FAILED, true, "DYNAMIC_HORIZONTAL_NO_PROGRESS"))
    }

    @Test fun expiredUnconfirmedHorizontalResultIsNotSuccessOrConfirmedFault() {
        val h = DetailHarness("image-rich")
        h.startAtFirstImage()
        h.advanceUntilSwipes(1)
        h.now += 60_000L
        h.advance()
        check(h.swipes().size == 1)
        check(h.confirmedFaults.isEmpty())
        check(h.outcome == ChildResult(ChildResult.Status.UNKNOWN, true,
            "DYNAMIC_HORIZONTAL_RESULT_UNCONFIRMED"))
    }

    @Test fun confirmedAdjacentHorizontalResultStillCompletesAfterExpiry() {
        val h = DetailHarness("image-rich")
        var position = 1
        h.modifyDetail = { root -> root.transform { node ->
            if (node.viewId?.endsWith("/include_feed_tv_index") == true) node.copyNode(text = "$position/9")
            else if (node.viewId?.endsWith("/include_feed_tv_comment") == true) node.copyNode(text = "评论")
            else node
        } }
        h.advance()
        h.advanceUntilSwipes(1)
        position = 2
        h.now += 60_000L
        h.advance()
        check(h.swipes().size == 1 && h.confirmedFaults.isEmpty())
        check(h.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
    }

    @Test fun imageReadingKeepsEntryDirectionAndStopsAtLiveBoundary() {
        for ((entry, terminal, direction) in listOf(
            Triple(2, 9, HorizontalPagingDirection.LEFT),
            Triple(9, 1, HorizontalPagingDirection.RIGHT)
        )) {
            val h = DetailHarness("image-rich")
            var current = entry
            h.modifyDetail = { root -> root.transform { node ->
                if (node.viewId?.endsWith("/include_feed_tv_index") == true) node.copyNode(text = "$current/9")
                else if (node.viewId?.endsWith("/include_feed_tv_comment") == true) node.copyNode(text = "评论")
                else node
            } }
            h.advance()
            h.advanceUntilSwipes(1)
            check((h.swipes().single().intent as GestureIntent.HorizontalPagingSwipe).direction == direction)
            // The live index unexpectedly reaches the end; never reverse or cross it.
            current = terminal
            repeat(100) {
                if (h.outcome == null) h.now += h.advance() ?: 500L
            }
            check(h.swipes().size == 1)
            check(h.confirmedFaults.isEmpty())
            check(h.outcome == ChildResult(ChildResult.Status.UNKNOWN, true, "DYNAMIC_HORIZONTAL_RESULT_UNCONFIRMED"))
        }
    }

    @Test fun changedTargetReportsFailureWithoutDispatchAndTemporaryAbsenceDoesNotFail() {
        val recovering = DetailHarness("video")
        var reads = 0
        recovering.locateOverride = {
            if (reads++ == 0) emptyList() else recovering.targetRegions
        }
        recovering.advance()
        check(recovering.requests.size == 1 && recovering.outcome == null && reads >= 2)
        recovering.advance()
        check(recovering.outcome == ChildResult(ChildResult.Status.COMPLETED, true))

        val h = DetailHarness("video")
        h.targetRegions = null
        h.advance()
        check(h.requests.isEmpty())
        check(h.outcome == ChildResult(ChildResult.Status.FAILED, true, "DYNAMIC_ENTRY_TARGET_CHANGED"))
    }

    @Test fun persistentDetailEntryAbsenceReturnsOnlyConfirmedParent() {
        val unavailable = DetailHarness("video")
        unavailable.targetRegions = emptyList()
        unavailable.advance()
        check(unavailable.requests.isEmpty())
        check(unavailable.outcome == ChildResult(ChildResult.Status.FAILED, true, "DYNAMIC_ENTRY_TARGET_UNAVAILABLE"))
        check(unavailable.reads == 2L) // Initial parent and independent recheck, no duplicate return pair.
        check(unavailable.confirmedFaults.isEmpty())

        val unknown = DetailHarness("video")
        unknown.targetRegions = emptyList()
        unknown.foreignPage = true
        unknown.advance()
        check(unknown.outcome == null && unknown.requests.isEmpty())
        unknown.active = false
        unknown.foreignPage = false
        unknown.advance()
        check(unknown.outcome == null && unknown.requests.isEmpty())

        val unresolved = DetailHarness("video")
        unresolved.entryArrives = false
        unresolved.entryReceipt = GestureStatus.UNKNOWN
        unresolved.advance()
        unresolved.pendingEntry = true
        unresolved.targetRegions = emptyList()
        unresolved.advance()
        check(unresolved.requests.size == 1 && unresolved.outcome == null)
        unresolved.pendingEntry = false
        unresolved.advance()
        check(unresolved.outcome == null)
        unresolved.now += 600L
        unresolved.advance()
        check(unresolved.requests.size == 1)
        check(unresolved.outcome == ChildResult(ChildResult.Status.FAILED, true,
            "DYNAMIC_ENTRY_TARGET_UNAVAILABLE_AFTER_ACTION"))
    }

    @Test fun completedEntryWithoutArrivalPreservesActualFailureReason() {
        val h = DetailHarness("video")
        h.entryArrives = false
        h.advance()
        h.advance()
        check(h.requests.size == 1 && h.outcome == null)
        h.now += 600L
        h.advance()
        check(h.requests.size == 1)
        check(h.outcome == ChildResult(ChildResult.Status.FAILED, true, "DYNAMIC_ENTRY_COMPLETED_NO_PROGRESS"))
        check("DYNAMIC_ENTRY_NO_PROGRESS" in h.faults)
    }

    @Test fun settledEntryReturnsLocalFailureWhenOldTargetGeometryDisappears() {
        val h = DetailHarness("video")
        h.entryArrives = false
        h.advance()
        h.targetRegions = emptyList()
        h.advance()
        check(h.requests.size == 1 && h.outcome == null)
        h.now += 600L
        h.advance()
        check(h.requests.size == 1)
        check(h.outcome == ChildResult(ChildResult.Status.FAILED, true, "DYNAMIC_ENTRY_TARGET_UNAVAILABLE_AFTER_ACTION"))
        check(h.confirmedFaults.isEmpty())
    }

    @Test fun imageReadingDoesNotWaitForOcrWhenCommentDecisionCannotChange() {
        // Real image fixture: missing body text, known image position and either
        // observed no comments or enough native count evidence to read comments.
        for (commentLabel in listOf("评论", "129")) {
            val h = DetailHarness("image-rich", captureDelay = 60_001L)
            h.modifyDetail = { root -> root.transform { node ->
                if (node.viewId == "com.immomo.momo:id/include_feed_tv_comment")
                    node.copyNode(text = commentLabel) else node
            } }
            val surface = checkNotNull(DynamicReadingPage.read(snapshot(h.modifyDetail(fixture("image-rich")))))
            check(surface.position != null && surface.body.any { it.text == null })
            h.advance()
            h.advance()
            check(h.captureCalls == 0 && h.now == 1_000L && h.outcome == null)
            check(h.queuedAuxiliary == null && h.requests.size == 1)
        }
    }

    @Test fun imageReadingRetainsOcrWhenCommentDecisionCanChange() {
        val h = DetailHarness("image-rich", captureDelay = 60_001L)
        h.modifyDetail = { root -> root.transform { node ->
            if (node.viewId == "com.immomo.momo:id/include_feed_tv_comment")
                node.copyNode(text = "1") else node
        } }
        h.advance()
        h.advance()
        check(h.queuedAuxiliary != null && h.captureCalls == 0 && h.now == 1_000L)
        check(h.requests.size == 1 && h.outcome == null)
        h.runAuxiliary()
        check(h.captureCalls > 0 && h.now > 60_000L)
        h.advance()
        check(h.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
        check(h.requests.size == 2)
    }

    private fun DetailHarness.richDetail() {
        modifyDetail = { root -> root.transform { node ->
            if (node.bounds == ScreenBounds(30, 174, 690, 252))
                node.copyNode(text = "字".repeat(20)) else node
        } }
        val surface = checkNotNull(DynamicReadingPage.read(snapshot(modifyDetail(fixture("detail-many")))))
        val native = DynamicText.nativeCounts(surface.body, surface.comments)
        val maximum = DynamicText.maximumCounts(surface.body, surface.comments, native)
        val content = ReadingContent(native.first, native.second, surface.images, surface.commentCount, surface.likes)
        check(ReadingPolicy.assess(content).tier == Richness.RICH)
        check(ReadingPolicy.assess(content.copy(bodyCharacters = maximum.first,
            commentCharacters = maximum.second)).tier == Richness.VERY_RICH)
    }

    @Test fun ocrPreparationDoesNotConsumeApprovedReadingInterval() {
        val h = DetailHarness("detail-many", captureDelay = 60_001L)
        h.richDetail()
        h.advance()
        h.advance()
        // Original contract: auxiliary work cannot take away reading dwell.
        // Approved change: it also cannot postpone the initial reading clock.
        check(h.now == 1_000L && h.queuedAuxiliary != null && h.captureCalls == 0)
        check(h.outcome == null && h.requests.size == 1)
        h.now += 10_000L
        h.advance()
        check(h.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
        check(h.requests.size == 2)
        h.runAuxiliary()
        check(h.captureCalls == 0 && h.requests.size == 2)
    }

    @Test fun detachedReadingPreparationSurvivesContentInvalidationWithoutAuthorizingOldPage() {
        val h = DetailHarness("detail-many", captureDelay = 1L)
        h.richDetail()
        h.advance()
        h.invalidateDuringCapture = true
        h.advance()
        check(h.queuedAuxiliary != null && h.requests.size == 1 && h.outcome == null)
        h.runAuxiliary()
        check(h.captureCalls > 0 && h.requests.size == 1)
        val prepared = h.captureCalls

        // An unknown surface cannot consume auxiliary evidence to issue an action.
        h.foreignPage = true
        h.advance()
        check(h.requests.size == 1 && h.captureCalls == prepared && h.outcome == null)

        // A fresh owned detail retains its original clock, without resubmission.
        h.foreignPage = false
        h.now += 10_000L
        h.advance()
        check(h.captureCalls == prepared && h.queuedAuxiliary == null)
        check(h.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
        check(h.requests.size == 2)
    }

    @Test fun moderateAndMaximumRichnessDoNotStartAuxiliaryRecognition() {
        for (expected in listOf(Richness.SIMPLE, Richness.MODERATE, Richness.VERY_RICH)) {
            val fixtureName = if (expected == Richness.SIMPLE) "detail-empty" else "detail-many"
            val h = DetailHarness(fixtureName, captureDelay = 60_001L)
            if (expected == Richness.VERY_RICH) h.modifyDetail = { root -> root.transform { node ->
                when (node.bounds) {
                    ScreenBounds(30, 174, 690, 252) -> node.copyNode(text = "字".repeat(300))
                    ScreenBounds(121, 1229, 592, 1310) -> node.copyNode(text = "字".repeat(200))
                    else -> node
                }
            } }
            val surface = checkNotNull(DynamicReadingPage.read(snapshot(h.modifyDetail(fixture(fixtureName)))))
            val native = DynamicText.nativeCounts(surface.body, surface.comments)
            val tier = ReadingPolicy.assess(ReadingContent(native.first, native.second,
                surface.images, surface.commentCount, surface.likes)).tier
            check(tier == expected)
            h.advance()
            h.advance()
            check(h.queuedAuxiliary == null && h.captureCalls == 0 && h.now == 1_000L)
        }
    }

    @Test fun revokedVisitCannotSubmitQueuedAuxiliaryWork() {
        val h = DetailHarness("detail-many", captureDelay = 1L)
        h.richDetail()
        h.advance()
        h.advance()
        check(h.queuedAuxiliary != null)
        h.active = false
        // No next invocation is required for the worker to check authorization.
        h.runAuxiliary()
        check(h.captureCalls == 0 && h.requests.size == 1 && h.outcome == null)
    }

    @Test fun captureRejectionStaysWithSourceAndDoesNotPoisonOtherCrops() {
        val page = snapshot(fixture("image-comments"))
        val missing = listOf(
            ReadingTextSample(ScreenBounds(0, 0, 10, 10), null),
            ReadingTextSample(ScreenBounds(10, 0, 20, 10), null)
        )
        val failures = mutableListOf<String>()
        var captures = 0
        val capture = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
            arrayOf(AccessibilityClient::class.java)) { _, method, args ->
            when (method.name) {
                "status" -> page.finishedStatus
                "captureWindow" -> {
                    check(args[0] == page.window && args[1] == page.finishedStatus)
                    @Suppress("UNCHECKED_CAST")
                    val current = args[5] as () -> Boolean
                    check(current())
                    check(args[2] == missing[captures].bounds)
                    captures++
                    AccessibilityReadResult.Rejected(if (captures == 1) ReadRejection.BUSY else ReadRejection.STALE)
                }
                else -> error("Unexpected capture method: " + method.name)
            }
        } as AccessibilityClient
        val ocr = Proxy.newProxyInstance(OcrRecognition::class.java.classLoader,
            arrayOf(OcrRecognition::class.java)) { _, _, _ -> error("No valid image was acquired") } as OcrRecognition
        check(DynamicText(capture, ocr, elapsedMs = { 0L }).count(
            page, missing, emptyList(), deadline = 10_000L, current = { true }, diagnosticScope = { "test" }) { failures += it } == (null to null))
        check(captures == 2)
        check(failures.isEmpty()) // The adapter must not publish duplicate source rejections.
    }

    @Test fun auxiliaryDeadlineAndRevocationPreserveNativeCountsAndSuppressLateFailures() {
        val page = snapshot(fixture("image-comments"))
        val nativeSample = ReadingTextSample(ScreenBounds(0, 0, 10, 10), "文字123")
        val missing = ReadingTextSample(ScreenBounds(10, 0, 20, 10), null)
        val body = listOf(nativeSample, missing, missing)
        val comments = listOf(missing)
        for (boundary in listOf("CURRENT", "EXPIRED", "REVOKED", "STALE")) {
            var now = 100L
            var current = true
            var samePage = true
            var captures = 0
            var queued: Runnable? = null
            val failures = mutableListOf<String>()
            val capture = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
                arrayOf(AccessibilityClient::class.java)) { _, method, args ->
                when (method.name) {
                    "captureWindow" -> {
                        check(args[0] == page.window && args[1] == page.finishedStatus)
                        @Suppress("UNCHECKED_CAST")
                        val stillCurrent = args[5] as () -> Boolean
                        check(stillCurrent() == (current && samePage && now < 200L))
                        captures++
                        if (captures == 1) when (boundary) {
                            "EXPIRED" -> now = 200L
                            "REVOKED" -> current = false
                            "STALE" -> samePage = false
                        }
                        // Independent adapter exception, not an already reported source rejection.
                        throw IllegalStateException("capture invocation failed")
                    }
                    "status" -> if (samePage) page.finishedStatus else
                        page.finishedStatus.copy(windowRevision = page.finishedStatus.windowRevision + 1)
                    else -> error("Unexpected capture method: " + method.name)
                }
            } as AccessibilityClient
            val ocr = Proxy.newProxyInstance(OcrRecognition::class.java.classLoader,
                arrayOf(OcrRecognition::class.java)) { _, _, _ -> error("No captured image may be recognized") } as OcrRecognition
            val adapter = DynamicText(capture, ocr, elapsedMs = { now }, executor = Executor {
                check(queued == null)
                queued = it
            })
            val native = DynamicText.nativeCounts(body, comments)
            check(native == (5 to null))
            check(adapter.start(page, body, comments, native, 0L, { current }, { "test" }, failures::add) == null)
            check(queued == null && captures == 0)
            val task = checkNotNull(adapter.start(page, body, comments, native, 100L,
                { current }, { "test" }, failures::add))
            check(captures == 0)
            checkNotNull(queued).run()
            check(task.get() == native)
            when (boundary) {
                "CURRENT" -> check(captures == 3 && failures == List(3) { "DYNAMIC_CAPTURE_PLATFORM_ERROR" })
                "EXPIRED", "REVOKED" -> check(captures == 1 && failures.isEmpty())
                // Page identity only filters adapter reporting; the capture
                // provider retains ownership of source validation.
                "STALE" -> check(captures == 3 && failures.isEmpty())
            }
        }
    }

    @Test fun nativeTextUsesNoCaptureOrOcrAndUnknownDoesNotBecomeZero() {
        val page = snapshot(fixture("image-comments"))
        val samples = listOf(ReadingTextSample(ScreenBounds(0, 0, 10, 10), "文字123"))
        val capture = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
            arrayOf(AccessibilityClient::class.java)) { _, _, _ -> error("Native text must not capture") } as AccessibilityClient
        val ocr = Proxy.newProxyInstance(OcrRecognition::class.java.classLoader,
            arrayOf(OcrRecognition::class.java)) { _, _, _ -> error("Native text must not recognize") } as OcrRecognition
        val adapter = DynamicText(capture, ocr, elapsedMs = { error("Native text needs no OCR deadline") })
        check(adapter.count(page, samples, emptyList(), deadline = 10_000L, current = { true }, diagnosticScope = { "test" }) { error(it) } == (5 to null))
        val mixed = listOf(ReadingTextSample(ScreenBounds(0, 0, 10, 10), "本🈷️🈚️空😊"))
        check(adapter.count(page, mixed, emptyList(), deadline = 10_000L, current = { true }, diagnosticScope = { "test" }) { error(it) } == (4 to null))
        check(DynamicText.characters("😊1️⃣") == 0)
        check(DynamicText.characters("🆗") == 2)
        val unavailable = listOf(ReadingTextSample(ScreenBounds(0, 0, 10, 10), null))
        val failures = mutableListOf<String>()
        check(DynamicText().count(page, unavailable, samples, deadline = 10_000L, current = { true }, diagnosticScope = { "test" }) { failures += it } == (null to 5))
        check(failures == listOf("DYNAMIC_CAPTURE_UNAVAILABLE"))
    }

    private fun profileSnapshot(label: String, selected: Boolean, terminal: String? = null,
                                outside: Boolean = false, tabClickable: Boolean = true): PageSnapshot {
        fun node(kind: String, bounds: ScreenBounds, id: String? = null, text: String? = null,
                 children: List<NodeSnapshot> = emptyList(), click: Boolean = false, active: Boolean = false) =
            NodeSnapshot("android.widget." + kind, id?.let { "com.immomo.momo:id/" + it },
                text, null, bounds, true, click, children, false, enabled = true, selected = active)
        fun tab(title: String, bounds: ScreenBounds, active: Boolean) =
            node("ActionBar\$Tab", bounds, children = listOf(
                node("TextView", bounds, "tv_tab_title", title, active = active)
            ), click = tabClickable, active = active)
        val tabs = node("HorizontalScrollView", ScreenBounds(0, 56, 720, 156), "tabs", children = listOf(
            tab("关于他", ScreenBounds(0, 56, 360, 156), !selected),
            tab(label, ScreenBounds(360, 56, 720, 156), selected)
        ))
        fun nodes(n: NodeSnapshot): Sequence<NodeSnapshot> = sequence {
            yield(n)
            n.children.forEach { yieldAll(nodes(it)) }
        }
        val original = nodes(fixture("feed")).first { it.isList() }
        val marker = terminal?.let {
            node("TextView", ScreenBounds(40, 1300, 680, 1350),
                if (it == "已加载全部") "loading_more_text" else null, it)
        }
        val feed = original.copyNode(children = original.children + listOfNotNull(marker?.takeUnless { outside }))
        val hidden = original.copyNode(bounds = ScreenBounds(720, 156, 720, 1486), children = emptyList())
        val pager = node("ViewPager", ScreenBounds(0, 156, 720, 1486), "pagertabcontent", children = listOf(hidden, feed))
        return snapshot(node("FrameLayout", window, children = listOf(
            node("ImageView", window, "personal_root_image"),
            node("LinearLayout", ScreenBounds(0, 0, 720, 156), "appbar_layout", children = listOf(tabs)),
            pager
        ) + listOfNotNull(marker?.takeIf { outside })))
    }

    @Test fun personalTabCountAndTerminalMarkersAreScopedToTheActualList() {
        for ((label, count) in listOf("动态" to 0, "动态10" to 10, "动态 18" to 18)) {
            val page = profileSnapshot(label, false)
            val shell = checkNotNull(com.freedom.transactions.profile.profileSurface(page))
            val tab = checkNotNull(com.freedom.transactions.profile.personalDynamicTab(shell))
            check(tab.count == count && !tab.selected)
            check(tab.bounds == ScreenBounds(360, 56, 720, 156))
            check(PersonalFeed.read(page) == null)
        }
        val invalid = checkNotNull(com.freedom.transactions.profile.profileShell(profileSnapshot("动态未知", false)))
        check(checkNotNull(com.freedom.transactions.profile.personalDynamicTab(invalid)).let {
            it.count == null && it.bounds == ScreenBounds(360, 56, 720, 156) && !it.selected
        })
        check(com.freedom.transactions.profile.profileTabSelection(invalid) == false)
        // An actual selected dynamic tab identifies this page even when its
        // count is unavailable; the original parent still owns count eligibility.
        val unknownCount = profileSnapshot("动态未知", true)
        val unknownCountShell = checkNotNull(com.freedom.transactions.profile.profileShell(unknownCount))
        check(checkNotNull(com.freedom.transactions.profile.personalDynamicTab(unknownCountShell)).let {
            it.count == null && it.selected
        })
        check(com.freedom.transactions.profile.profileTabSelection(unknownCountShell) == true)
        check(PersonalFeed.matches(unknownCount))
        check(PersonalFeed.read(unknownCount)?.regions?.isNotEmpty() == true)
        val sample = profileSnapshot("动态18", true)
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
        val counted = CountedChildren(sample.nodes.children)
        NodeSnapshot::class.java.getDeclaredField("children").apply { isAccessible = true }.set(sample.nodes, counted)
        val before = counted.traversals
        val list = checkNotNull(PersonalFeed.read(sample))
        val singleRead = counted.traversals - before
        check(singleRead > 0)
        val prepared = checkNotNull(com.freedom.transactions.profile.profileShell(sample, requireText = false))
        check(com.freedom.transactions.profile.profileTabSelection(prepared) == true)
        val reused = checkNotNull(PersonalFeed.readConfirmed(prepared))
        check(reused.regions == list.regions && reused.scroll == list.scroll &&
            reused.end == list.end && reused.loading == list.loading)
        check(counted.traversals - before == 2 * singleRead)
        val extra = counted.traversals
        check(PersonalFeed.matches(sample))
        check(PersonalFeed.read(sample) != null)
        check(counted.traversals - extra > singleRead)
        check(list.regions.isNotEmpty() && list.scroll != null && !list.end)
        check(list.regions.contains(ScreenBounds(30, 302, 690, 343)))
        val selectedButNotClickable = profileSnapshot("动态18", true, tabClickable = false)
        // Return preparation reuses the proven tree of the same page; the fresh
        // locator independently parses its own sample with the original conditions.
        val preparedTree = checkNotNull(com.freedom.transactions.page.PageTree.read(
            selectedButNotClickable, requireText = false))
        val preparedShell = checkNotNull(com.freedom.transactions.profile.profileShell(
            preparedTree, requireText = false))
        check(preparedShell.tree === preparedTree)
        val freshShell = checkNotNull(com.freedom.transactions.profile.profileShell(
            selectedButNotClickable, requireText = false))
        check(freshShell.tree !== preparedTree)
        check(com.freedom.transactions.profile.profileAboutTab(preparedShell) == ScreenBounds(0, 56, 360, 156))
        check(com.freedom.transactions.profile.profileAboutTab(preparedShell) ==
            com.freedom.transactions.profile.profileAboutTab(freshShell))
        val moved = selectedButNotClickable.copy(nodes = selectedButNotClickable.nodes.transform {
            if (it.text == "关于他") it.copyNode(text = "未知") else it
        }, version = selectedButNotClickable.version + 1)
        check(com.freedom.transactions.profile.profileShell(moved, requireText = false)
            ?.let { com.freedom.transactions.profile.profileAboutTab(it) } == null)
        val selectedTab = checkNotNull(com.freedom.transactions.profile.personalDynamicTab(
            checkNotNull(com.freedom.transactions.profile.profileShell(selectedButNotClickable))
        ))
        check(selectedTab.selected && selectedTab.count == 18 && selectedTab.bounds == ScreenBounds(360, 56, 720, 156))
        check(com.freedom.transactions.profile.profileTabSelection(preparedShell) == true)
        for (selection in listOf(false, true)) {
            val uncertain = selectedButNotClickable.copy(nodes = selectedButNotClickable.nodes.transform { node ->
                if (node.className?.endsWith("Tab") == true ||
                    node.viewId == "com.immomo.momo:id/tv_tab_title") node.copyNode(selected = selection)
                else node
            })
            val shell = checkNotNull(com.freedom.transactions.profile.profileShell(uncertain))
            check(com.freedom.transactions.profile.profileTabSelection(shell) == null)
            check(!PersonalFeed.matches(uncertain))
            check(PersonalFeed.read(uncertain) == null)
        }
        val conflictingUntitled = selectedButNotClickable.copy(nodes = selectedButNotClickable.nodes.transform { node ->
            if (node.className?.endsWith("Tab") == true && node.children.any { it.text == "关于他" })
                node.copyNode(children = emptyList(), selected = true)
            else node
        })
        check(com.freedom.transactions.profile.profileTabSelection(checkNotNull(
            com.freedom.transactions.profile.profileShell(conflictingUntitled))) == null)
        check(!PersonalFeed.matches(conflictingUntitled))
        check(PersonalFeed.read(selectedButNotClickable)?.regions?.isNotEmpty() == true)
        for (marker in listOf("已加载全部", "双向关注后可查看更多动态")) {
            check(PersonalFeed.read(profileSnapshot("动态18", true, marker))?.end == true)
            check(PersonalFeed.read(profileSnapshot("动态18", true, marker, outside = true))?.end == false)
        }
    }

    @Test fun personalListSeparatesFilteredIdentityFromRawGeometryCoverage() {
        val omission = NodeSnapshot.ChildGap(0, 1, ReadRejection.NODE_UNAVAILABLE)
        val obstacleBounds = ScreenBounds(0, 200, 720, 260)
        fun excluded(index: Int, visible: Boolean) = NodeSnapshot(
            "android.widget.EditText", null, null, null, obstacleBounds, visible, false,
            emptyList(), true, editable = true, enabled = true,
            originalChildCount = 1, indexInParent = index,
            classNameRead = NodeSnapshot.FieldRead.COMPLETE, viewIdRead = NodeSnapshot.FieldRead.COMPLETE,
            textRead = NodeSnapshot.FieldRead.SUPPRESSED, contentDescriptionRead = NodeSnapshot.FieldRead.SUPPRESSED,
            childGaps = listOf(omission))

        fun sampled(insideList: Boolean, visible: Boolean, truncateSelectedTitle: Boolean = false): PageSnapshot {
            val original = profileSnapshot("动态18", true)
            fun copy(node: NodeSnapshot, index: Int): NodeSnapshot {
                val children = node.children.mapIndexed { i, child -> copy(child, i) }.toMutableList()
                if ((insideList && node.isList()) || (!insideList && index == -1))
                    children += excluded(children.size, visible)
                val protected = node.editable || node.password
                val titleCut = truncateSelectedTitle && node.viewId == "com.immomo.momo:id/tv_tab_title" &&
                    node.selected
                val textRead = if (protected) NodeSnapshot.FieldRead.SUPPRESSED
                    else if (titleCut) NodeSnapshot.FieldRead.TRUNCATED else NodeSnapshot.FieldRead.COMPLETE
                return NodeSnapshot(node.className, node.viewId, node.text.takeUnless { protected },
                    node.contentDescription.takeUnless { protected }, node.bounds, node.visibleToUser,
                    node.clickable, children, titleCut || children.any { it.truncated },
                    editable = node.editable, enabled = node.enabled, password = node.password,
                    longClickable = node.longClickable, scrollable = node.scrollable, selected = node.selected,
                    canScrollForward = node.canScrollForward, canScrollBackward = node.canScrollBackward,
                    focusable = node.focusable, hasClickAction = node.hasClickAction,
                    originalChildCount = children.size, indexInParent = index,
                    classNameRead = NodeSnapshot.FieldRead.COMPLETE, viewIdRead = NodeSnapshot.FieldRead.COMPLETE,
                    textRead = textRead, contentDescriptionRead = textRead)
            }
            return original.copy(nodes = copy(original.nodes, -1), partialReason = ReadRejection.NODE_UNAVAILABLE,
                finishedStatus = original.sampledStatus)
        }

        val original = profileSnapshot("动态18", true)
        val originalFeed = checkNotNull(PersonalFeed.read(original))
        val reduced = original.copy(nodes = original.nodes.transform { n ->
            when {
                n.className?.endsWith(".ViewGroup") == true && n.bounds == ScreenBounds(0, 186, 720, 286) ->
                    n.copyNode(children = emptyList())
                n.bounds == ScreenBounds(0, 156, 720, 957) ||
                    n.bounds.top == 859 && n.bounds.bottom == 939 -> n.copyNode(clickable = false)
                else -> n
            }
        })
        check(PersonalFeed.read(reduced)?.regions == originalFeed.regions)
        val cut = sampled(insideList = false, visible = true)
        check(PersonalFeed.matches(cut))
        val titleCut = sampled(insideList = false, visible = true, truncateSelectedTitle = true)
        val uncertainShell = checkNotNull(com.freedom.transactions.profile.profileShell(titleCut, requireText = false))
        check(com.freedom.transactions.profile.profileTabSelection(uncertainShell) == null)
        check(!PersonalFeed.matches(titleCut) && PersonalFeed.read(titleCut) == null)
        val safe = checkNotNull(PersonalFeed.read(cut))
        check(safe.regions.isNotEmpty())
        val scroll = checkNotNull(safe.scroll)
        check(safe.regions.none { it.intersect(obstacleBounds) != null })
        check(scroll.intersect(obstacleBounds) == null)

        // The original raw walker cannot terminate at a hidden control, so a
        // missing descendant there cannot prove the absence of an obstacle.
        val unknownOutside = sampled(insideList = false, visible = false)
        check(PersonalFeed.matches(unknownOutside))
        check(PersonalFeed.read(unknownOutside) == null)

        // Even a visible excluded branch inside the actual list belongs to the
        // raw row/region search. Identity does not make this geometry complete.
        val unknownInside = sampled(insideList = true, visible = true)
        check(PersonalFeed.matches(unknownInside))
        check(PersonalFeed.read(unknownInside) == null)
    }

    @Test fun actualDynamicChildUsesCurrentPartialSourceThroughRuntime() {
        val original = profileSnapshot("动态18", true)
        val field = NodeSnapshot.FieldRead.COMPLETE
        val omitted = ScreenBounds(0, 200, 720, 260)
        fun sample(node: NodeSnapshot, index: Int): NodeSnapshot {
            val children = node.children.mapIndexed { i, child -> sample(child, i) }.toMutableList()
            if (index == -1) children += NodeSnapshot("android.widget.EditText", null, null, null,
                omitted, true, false, emptyList(), true, editable = true,
                originalChildCount = 1, indexInParent = children.size,
                classNameRead = field, viewIdRead = field,
                textRead = NodeSnapshot.FieldRead.SUPPRESSED,
                contentDescriptionRead = NodeSnapshot.FieldRead.SUPPRESSED,
                childGaps = listOf(NodeSnapshot.ChildGap(0, 1, ReadRejection.NODE_UNAVAILABLE)))
            val protected = node.editable || node.password
            val textRead = if (protected) NodeSnapshot.FieldRead.SUPPRESSED else field
            return NodeSnapshot(node.className, node.viewId, node.text.takeUnless { protected },
                node.contentDescription.takeUnless { protected }, node.bounds, node.visibleToUser,
                node.clickable, children, children.any { it.truncated },
                editable = node.editable, enabled = node.enabled, password = node.password,
                longClickable = node.longClickable, scrollable = node.scrollable, selected = node.selected,
                canScrollForward = node.canScrollForward, canScrollBackward = node.canScrollBackward,
                focusable = node.focusable, hasClickAction = node.hasClickAction,
                originalChildCount = children.size, indexInParent = index,
                classNameRead = field, viewIdRead = field,
                textRead = textRead, contentDescriptionRead = textRead)
        }
        val partialRoot = sample(original.nodes, -1)
        val source = object : com.freedom.accessibility.api.AccessibilityClient {
            @Volatile var state = com.freedom.accessibility.api.AccessibilityStatus(
                com.freedom.accessibility.api.AccessibilityAuthorization.GRANTED, true, true, 0,
                com.freedom.accessibility.api.AccessibilityTarget(original.window.packageName), 1, 1, true, 1)
            private var version = 0L
            override fun readPage(includeText: Boolean): AccessibilityReadResult<PageSnapshot> {
                val current = state
                val page = original.copy(version = ++version, sampledStatus = current, finishedStatus = current,
                    nodes = if (current.windowRevision == 2L) partialRoot else original.nodes,
                    partialReason = if (current.windowRevision == 2L) ReadRejection.NODE_UNAVAILABLE else null)
                return page.partialReason?.let { AccessibilityReadResult.Partial(page, it) } ?: AccessibilityReadResult.Success(page)
            }
            override fun status() = state
            override fun subscribe(observer: com.freedom.accessibility.api.AccessibilityObserver): AccessibilityReadResult<AutoCloseable> =
                AccessibilityReadResult.Success(AutoCloseable {})
            override fun eventStats(): AccessibilityReadResult<com.freedom.accessibility.api.EventDeliveryStats> = error("not used")
            override fun activeWindow() = AccessibilityReadResult.Success(original.window)
            override fun nodeSnapshot(windowId: Int?, includeText: Boolean,
                                      purpose: com.freedom.accessibility.api.CapturePurpose,
                                      onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> =
                if (state.windowRevision == 2L) AccessibilityReadResult.Partial(partialRoot, ReadRejection.NODE_UNAVAILABLE,
                    queryStage = "TREE_TRAVERSAL") else AccessibilityReadResult.Success(original.nodes)
            override fun validateActionWindow(expected: WindowSnapshot, area: ScreenBounds,
                includeText: Boolean?): AccessibilityReadResult<NodeSnapshot?> =
                if (includeText == null) AccessibilityReadResult.Success(null)
                else nodeSnapshot(expected.windowId, includeText,
                    com.freedom.accessibility.api.CapturePurpose.BUSINESS, null)
        }
        com.freedom.runtime.control.PublicRuntimeImpl(source).use { runtime ->
            val admitted = java.util.concurrent.atomic.AtomicReference<OperationLease?>()
            val requests = mutableListOf<GestureIntentRequest>()
            val host = object : com.freedom.gesture.api.GestureApi {
                override fun coordinates() = GestureCoordinateContext(0, 720, 1600, 1f, 0)
                override fun submit(request: GestureIntentRequest, guard: GestureRequestGuard, listener: GestureListener): Boolean {
                    val target = (request.intent as GestureIntent.Tap).targetBounds
                    if (!guard.dispatchIfAllowed(request, target, 0) { markAttempted -> markAttempted(); true }) return false
                    requests += request
                    listener.onResult(GestureResult(request.id, GestureStatus.COMPLETED))
                    listener.onDrained(request.id)
                    return true
                }
                override fun cancel(id: String) = false
                override fun close() = Unit
            }
            val parent = object : com.freedom.runtime.api.RuntimeBusiness {
                override val id = "parent"
                // Match the real text-consuming parent; granting the child must not change capture mode.
                override val needsPageText = true
                override fun admissionRejection(page: PageSnapshot): String? =
                    if (page.partialReason == null && PersonalFeed.matches(page)) null
                    else com.freedom.runtime.api.RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN
                override fun execute(lease: OperationLease): Long? {
                    admitted.compareAndSet(null, lease)
                    return 60_000L
                }
            }
            check(runtime.register(parent))
            runtime.start()
            val deadline = System.nanoTime() + 5_000_000_000L
            while (admitted.get() == null && System.nanoTime() < deadline) Thread.sleep(10)
            val root = checkNotNull(admitted.get())
            val initial = checkNotNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing)))
            var consumed: PageSnapshot? = null
            val child = DynamicReadingTransaction(runtime, source, host, DynamicText(), PersonalFeed::matches,
                { page ->
                    consumed = page
                    PersonalFeed.read(page)?.regions
                }, random = Random(1))
            val auth = checkNotNull(runtime.authorizeChild(root, initial.version, child) { _, _ -> })
            // A single source revision selects both the content and its capture identity.
            source.state = source.state.copy(windowRevision = 2)
            val delay = child.execute(auth)
            check(delay == 250L) { "Expected submitted entry, delay=$delay, requests=${requests.size}, consumedRevision=${consumed?.sampledStatus?.windowRevision}, partial=${consumed?.partialReason}" }
            val observed = checkNotNull(consumed)
            check(observed.partialReason == ReadRejection.NODE_UNAVAILABLE)
            check(observed.nodes === partialRoot)
            check(requests.size == 1)
            check(!runtime.isCurrent(root))
            check(runtime.isCurrent(auth))
        }
    }

    private inner class PersonalHarness(firstAction: ListReadingAction, lastAction: ListReadingAction? = null) {
        private val seed = (0..1000).first {
            val actions = ReadingPolicy.listPlan(personalListReadingTime(18), 1800L, 1000L, Random(it)).actions
            actions.firstOrNull()?.action == firstAction && (lastAction == null || actions.lastOrNull()?.action == lastAction)
        }
        val plan = ReadingPolicy.listPlan(personalListReadingTime(18), 1800L, 1000L, Random(seed))
        var now = 1000L
        private var navigationElapsed = 0L
        var selected = false
        var entryStatus = GestureStatus.COMPLETED
        var swipeStatus = GestureStatus.COMPLETED
        var rejectSwipe = false
        var unmarkedScroll = false
        var entryLabel = "动态18"
        var blockContent = false
        var hideList = false
        var blockEntry = false
        var entryMissingSamples = 0
        var unknownPage = false
        // null = original fixture; false = no selected tab; true = conflicting tabs.
        var ambiguousSelection: Boolean? = null
        var parentSamples = 0
        var blockCurrent = false
        var rejectChild = false
        var rejectCompletion = false
        var invalidateOnEntryFailure = false
        var grants = 0
        var outcome: ChildResult? = null
        var locate: ((PageSnapshot) -> List<ScreenBounds>?)? = null
        var sourceMatches: ((PageSnapshot) -> Boolean)? = null
        var callback: ((ChildAuthorization, ChildResult) -> Unit)? = null
        var detailAuth: ChildAuthorization? = null
        private var version = 0L
        var reads = 0
            private set
        private var currentPage: PageSnapshot? = null
        val requests = mutableListOf<GestureIntentRequest>()
        val faults = mutableListOf<String>()
        lateinit var visit: PersonalDynamicTransaction
        lateinit var auth: ChildAuthorization
        private fun authorization(id: String) = ChildAuthorization::class.java.getDeclaredConstructor(
            String::class.java, String::class.java, RuntimeGeneration::class.java,
            String::class.java, String::class.java, String::class.java
        ).newInstance("root", id, RuntimeGeneration(1), "greetings", id, "task")
        fun page(): PageSnapshot {
            val blocked = blockEntry || entryMissingSamples > 0
            if (entryMissingSamples > 0) entryMissingSamples--
            val observedSelected = if (parentSamples > 0) {
                parentSamples--
                false
            } else selected
            val root = profileSnapshot(entryLabel, observedSelected).nodes.transform { node ->
                if (node.isList()) {
                    when {
                        hideList -> node.copyNode(visible = false)
                        else -> node.copyNode(
                            children = if (blockContent) emptyList() else node.children,
                            scrollable = !unmarkedScroll, forward = !unmarkedScroll
                        )
                    }
                } else if (ambiguousSelection != null && (node.className?.endsWith("Tab") == true ||
                    node.viewId == "com.immomo.momo:id/tv_tab_title")) {
                    node.copyNode(selected = checkNotNull(ambiguousSelection))
                } else if (blocked && node.className?.endsWith("Tab") == true &&
                    node.children.any { it.text == entryLabel }) {
                    node.copyNode(enabled = false)
                } else node
            }
            return snapshot(if (unknownPage) root.copyNode(children = emptyList()) else root, ++version,
                now + navigationElapsed)
        }
        val runtime = Proxy.newProxyInstance(PublicRuntime::class.java.classLoader,
            arrayOf(PublicRuntime::class.java)) { _, method, args ->
            when (method.name) {
                "isCurrent" -> outcome == null && args[0] === (detailAuth ?: auth)
                "isPageCurrent" -> !blockCurrent && outcome == null && args[0] === (detailAuth ?: auth) && args[1] === currentPage
                "requestPage" -> {
                    val demand = args[1] as PageDemand
                    val existing = currentPage.takeIf { !blockCurrent && outcome == null && args[0] === (detailAuth ?: auth) }
                    if (demand !is PageDemand.Independent && existing != null) {
                        existing.partialReason?.let { AccessibilityReadResult.Partial(existing, it) }
                            ?: AccessibilityReadResult.Success(existing)
                    } else if (demand === PageDemand.Existing) AccessibilityReadResult.Rejected(ReadRejection.STALE)
                    else {
                        reads++
                        AccessibilityReadResult.Success(page().also { currentPage = it })
                    }
                }
                "gestureCoordinates" -> GestureCoordinateContext(0, 720, 1600, 1f, 0)
                "submitAction" -> {
                    check(args[0] === auth && args[1] == currentPage?.version)
                    val request = args[2] as GestureIntentRequest
                    requests += request
                    val tap = request.intent is GestureIntent.Tap
                    if (!tap && rejectSwipe) ActionResult.Rejected(ActionResult.Reason.NOT_AVAILABLE)
                    else {
                        val status = if (tap) entryStatus else swipeStatus
                        if (tap && status == GestureStatus.COMPLETED) selected = !selected
                        visit.onActionResult(RuntimeActionReceipt(auth, args[1] as Long,
                            GestureResult(request.id, status)))
                        ActionResult.Submitted(request.id)
                    }
                }
                "authorizeChild" -> {
                    check(args[0] === auth && args[1] == currentPage?.version)
                    if (rejectChild) null else {
                        val detail = args[2] as DynamicDetailTransaction
                        @Suppress("UNCHECKED_CAST")
                        val result = args[3] as (ChildAuthorization, ChildResult) -> Unit
                        callback = result
                        grants++
                        authorization(detail.id).also { detailAuth = it }
                    }
                }
                "completeChild" -> {
                    check(args[0] === auth && args[1] == currentPage?.version && !selected)
                    if (rejectCompletion) false else {
                        outcome = args[2] as ChildResult
                        true
                    }
                }
                "reportPageFact" -> {
                    if (args[2] == RuntimeFactNature.FAULT) faults += args[1] as String
                    if (invalidateOnEntryFailure && args[1] == "PERSONAL_DYNAMIC_ENTRY_NO_PROGRESS") currentPage = null
                    Unit
                }
                "reportWaitFact" -> Unit
                else -> error("Unexpected personal runtime call: ${method.name}")
            }
        } as PublicRuntime
        init {
            visit = PersonalDynamicTransaction(runtime, 18, 1,
                { com.freedom.transactions.profile.profileSurface(it) != null },
                { source, regions ->
                    sourceMatches = source
                    locate = regions
                    object : DynamicDetailTransaction {
                        override val id = "test-detail"
                        override fun execute(auth: ChildAuthorization): Long? = null
                    }
                }, clock = { now }, random = Random(seed), navigationPause = { delay ->
                    check(delay in 500L..700L)
                    navigationElapsed += delay
                })
            auth = authorization(visit.id)
        }
        fun advance() = visit.execute(auth)
        fun firstDue() { now = 1000L + plan.actions.first().timing.startOffsetMs }
        fun swipes() = requests.count { it.intent is GestureIntent.VerticalSwipe }
    }

    @Test fun personalEntryMissingControlRechecksAndReturnsLocalFailure() {
        val recovering = PersonalHarness(ListReadingAction.SWIPE)
        recovering.entryLabel = "动态未知"
        recovering.entryMissingSamples = 1
        recovering.advance()
        check(recovering.selected && recovering.requests.size == 1 && recovering.outcome == null)

        val unavailable = PersonalHarness(ListReadingAction.SWIPE)
        unavailable.blockEntry = true
        unavailable.advance()
        check(unavailable.requests.isEmpty() && !unavailable.selected)
        check(unavailable.outcome == ChildResult(ChildResult.Status.FAILED, true,
            "PERSONAL_DYNAMIC_ENTRY_UNAVAILABLE"))
        check(unavailable.reads == 2) // The existing stable parent evidence is sufficient.
        check(unavailable.faults.isEmpty())

        val noProgress = PersonalHarness(ListReadingAction.SWIPE)
        noProgress.entryLabel = "动态10"
        noProgress.entryStatus = GestureStatus.CANCELLED
        noProgress.advance()
        val failed = ChildResult(ChildResult.Status.FAILED, true, "PERSONAL_DYNAMIC_ENTRY_CANCELLED_NO_PROGRESS")
        check(noProgress.outcome == failed && noProgress.requests.size == 1 && noProgress.reads == 3)

        val stale = PersonalHarness(ListReadingAction.SWIPE)
        stale.entryStatus = GestureStatus.CANCELLED
        stale.invalidateOnEntryFailure = true
        stale.advance()
        check(stale.outcome == null && stale.requests.size == 1 && stale.reads == 3)
        stale.advance()
        check(stale.outcome == failed && stale.requests.size == 1 && stale.reads == 5)

        val blocked = PersonalHarness(ListReadingAction.SWIPE)
        blocked.entryStatus = GestureStatus.CANCELLED
        blocked.rejectCompletion = true
        blocked.advance()
        check(blocked.outcome == null && blocked.requests.size == 1 && blocked.reads == 3)
        blocked.rejectCompletion = false
        blocked.advance()
        // The still-current parent supplies the first sample; one fresh confirmation is still required.
        check(blocked.outcome == failed && blocked.requests.size == 1 && blocked.reads == 4)
    }

    @Test fun personalEntryAndUndispatchedSwipeRetainTheirScheduledOpportunity() {
        for (reject in listOf(false, true)) {
            val h = PersonalHarness(ListReadingAction.SWIPE)
            h.entryStatus = GestureStatus.NOT_DISPATCHED
            h.advance()
            check(!h.selected && h.outcome == null && h.requests.size == 1)
            h.entryStatus = GestureStatus.COMPLETED
            h.advance()
            check(h.selected && h.outcome == null && h.requests.size == 2)
            h.firstDue()
            h.hideList = true
            h.advance()
            check(h.swipes() == 0 && h.grants == 0)
            h.hideList = false
            h.unmarkedScroll = true
            h.rejectSwipe = reject
            h.swipeStatus = GestureStatus.NOT_DISPATCHED
            h.advance()
            check(h.swipes() == 1)
            h.rejectSwipe = false
            h.swipeStatus = GestureStatus.COMPLETED
            h.advance()
            check(h.swipes() == 2)
            h.advance()
            check(h.swipes() == 2 && h.faults.isEmpty())
            h.now = 1000L + h.plan.totalMs
            h.advance()
            check(h.swipes() == 2 && h.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
        }
    }

    @Test fun personalClickWaitsForLiveRegionsAndChildResultWithoutConsumingSlot() {
        val h = PersonalHarness(ListReadingAction.CLICK)
        h.advance()
        h.firstDue()
        h.hideList = true
        h.advance()
        check(h.grants == 0 && h.swipes() == 0)
        h.hideList = false
        h.rejectChild = true
        h.advance()
        check(h.grants == 0)
        h.rejectChild = false
        h.advance()
        check(h.grants == 1)
        h.hideList = true
        val temporary = h.page()
        check(checkNotNull(h.sourceMatches)(temporary))
        check(checkNotNull(h.locate)(temporary) == emptyList<ScreenBounds>())
        h.advance()
        check(h.grants == 1)
        h.hideList = false
        val restored = h.page()
        check(checkNotNull(h.locate)(restored)?.isNotEmpty() == true)
        // A long detail visit must not consume the parent list's active reading budget.
        h.now += h.plan.totalMs + 60_000L
        h.advance()
        check(h.grants == 1 && h.outcome == null)
        val owner = checkNotNull(h.detailAuth)
        h.detailAuth = null
        checkNotNull(h.callback)(owner, ChildResult(ChildResult.Status.COMPLETED, true))
        h.unknownPage = true
        h.advance()
        check(h.grants == 1 && h.outcome == null)
        h.unknownPage = false
        h.advance()
        check(h.grants == 1 && h.selected && h.outcome == null)
        // Exhaust only the remaining list time, then verify the real parent-return path.
        h.now += h.plan.totalMs - h.plan.actions.first().timing.startOffsetMs
        h.advance()
        check(h.grants == 1 && !h.selected)
        check(h.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
    }

    @Test fun personalListUsesOnlyAvailableActionWithoutAddingSlots() {
        val swipe = PersonalHarness(ListReadingAction.CLICK)
        swipe.advance()
        // One source read and two independent arrival samples, without a third arrival read.
        check(swipe.reads == 3)
        swipe.firstDue()
        swipe.blockContent = true
        swipe.advance()
        check(swipe.swipes() == 1 && swipe.grants == 0)
        swipe.advance()
        check(swipe.swipes() == 1 && swipe.grants == 0)
        swipe.now = 1000L + swipe.plan.totalMs
        val beforeReturn = swipe.reads
        swipe.advance()
        check(swipe.swipes() == 1 && swipe.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
        // Current list sample supplies initial return control; two fresh destination samples remain.
        check(swipe.reads - beforeReturn == 3)

        val click = PersonalHarness(ListReadingAction.CLICK)
        click.advance()
        click.firstDue()
        click.unmarkedScroll = true
        click.advance()
        check(click.grants == 1 && click.swipes() == 0)
        click.advance()
        check(click.grants == 1 && click.outcome == null)
        val owner = checkNotNull(click.detailAuth)
        click.detailAuth = null
        checkNotNull(click.callback)(owner, ChildResult(ChildResult.Status.FAILED, true, "LOCAL_DETAIL_FAILURE"))
        click.advance()
        check(click.grants == 1 && click.selected && click.outcome == null)
        click.now = 1000L + click.plan.totalMs
        click.advance()
        check(click.grants == 1 && !click.selected)
        check(click.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
    }

    @Test fun personalListUsesActualActionBudgetNearExpiry() {
        val swipe = PersonalHarness(ListReadingAction.CLICK)
        swipe.advance()
        swipe.blockContent = true
        swipe.now = 1000L + swipe.plan.totalMs - 1000L
        swipe.advance()
        check(swipe.swipes() == 0 && swipe.grants == 0 && swipe.outcome == null)
        swipe.now += 1000L
        swipe.advance()
        check(swipe.outcome == ChildResult(ChildResult.Status.COMPLETED, true))

        val click = PersonalHarness(ListReadingAction.SWIPE, lastAction = ListReadingAction.SWIPE)
        click.advance()
        click.now = 1000L + click.plan.totalMs - 1000L
        check(click.plan.actions.last().let { it.action == ListReadingAction.SWIPE &&
            it.timing.startOffsetMs <= click.plan.totalMs - 1000L })
        click.advance()
        check(click.grants == 1 && click.swipes() == 0)

        val tooLate = PersonalHarness(ListReadingAction.SWIPE)
        tooLate.advance()
        tooLate.unmarkedScroll = true
        tooLate.now = 1000L + tooLate.plan.totalMs - 999L
        tooLate.advance()
        check(tooLate.grants == 0 && tooLate.swipes() == 0 && tooLate.outcome == null)
        tooLate.now += 999L
        tooLate.advance()
        check(tooLate.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
    }

    @Test fun confirmedPersonalListExpiresWithoutLocalListGeometry() {
        val h = PersonalHarness(ListReadingAction.SWIPE)
        h.advance()
        check(h.selected && h.outcome == null)
        h.hideList = true
        val current = h.page()
        check(PersonalFeed.matches(current) && PersonalFeed.read(current) == null)
        h.firstDue()
        h.advance()
        check(h.selected && h.swipes() == 0 && h.grants == 0 && h.outcome == null)
        h.now = 1000L + h.plan.totalMs - 1
        h.advance()
        check(h.selected && h.outcome == null)
        h.now++
        h.advance()
        check(!h.selected && h.swipes() == 0 && h.grants == 0)
        check(h.requests.size == 2)
        check(h.outcome == ChildResult(ChildResult.Status.COMPLETED, true))
    }

    @Test fun personalUnexpectedParentReturnsFailureOnlyAfterPhysicalDrain() {
        val h = PersonalHarness(ListReadingAction.SWIPE)
        h.advance()
        check(h.selected && h.outcome == null)
        val submitted = h.requests.size
        h.selected = false
        h.blockCurrent = true
        h.advance()
        check(h.outcome == null && h.requests.size == submitted)
        h.blockCurrent = false
        h.advance()
        check(h.outcome == ChildResult(ChildResult.Status.FAILED, true,
            "PERSONAL_DYNAMIC_UNEXPECTED_PARENT"))
        check(h.requests.size == submitted && h.grants == 0 && h.faults.isEmpty())
    }

    @Test fun personalUnknownOrTransientParentDoesNotEndVisit() {
        val h = PersonalHarness(ListReadingAction.SWIPE)
        h.advance()
        check(h.selected && h.outcome == null)
        val submitted = h.requests.size
        h.unknownPage = true
        h.advance()
        check(h.outcome == null && h.requests.size == submitted)
        h.unknownPage = false
        // The profile shell remains present. Loss of selection or two selected
        // titles is not a returned parent, even with a complete snapshot.
        for (selection in listOf(false, true)) {
            h.ambiguousSelection = selection
            val uncertain = h.page()
            check(!h.visit.confirmsScopedPage(uncertain))
            h.advance()
            check(h.outcome == null && h.requests.size == submitted && h.grants == 0)
        }
        h.ambiguousSelection = null
        h.parentSamples = 1
        h.advance()
        check(h.outcome == null && h.requests.size == submitted && h.selected)
        // Re-establish the active-list clock before advancing to the original due slot.
        h.advance()
        h.firstDue()
        h.advance()
        check(h.swipes() == 1 && h.outcome == null)
    }

    @Test fun personalListBudgetIsLogarithmic() {
        val counts = listOf(11, 20, 50, 100, 500, 1000)
        val expected = listOf(10762L, 15545L, 22876L, 28421L, 41296L, 46841L)
        for ((count, budget) in counts.zip(expected)) {
            check(kotlin.math.abs(personalListReadingTime(count) - budget) <= 1)
        }
        check(runCatching { personalListReadingTime(10) }.isFailure)
    }

    @Test fun personalListTimeDoesNotConsumeDetailOrUnconfirmedPageTime() {
        val time = ListActiveTime()
        time.resume(1000)
        time.pause(3000)
        check(time.elapsed(9000) == 2000L)
        time.resume(9000)
        time.resume(10000)
        check(time.elapsed(12000) == 5000L)
        time.pause(12000)
        time.pause(15000)
        check(time.elapsed(20000) == 5000L)
    }
}
