package com.freedom.transactions.dynamic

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

class DynamicReadingTest {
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
        editable: Boolean = this.editable
    ) = NodeSnapshot(className, viewId, text, contentDescription, bounds, visibleToUser, clickable, children,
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

    /** The real child and shared return consume a controlled runtime capability; no platform actions. */
    private inner class DetailHarness(private val detail: String, private val captureDelay: Long = 0L) {
        var now = 1_000L
        private var sequence = 0L
        private var scene = "feed"
        private var evidence: PageSnapshot? = null
        private fun atOrigin(page: PageSnapshot): Boolean {
            fun hasHome(n: NodeSnapshot): Boolean =
                n.viewId == "com.immomo.momo:id/home_page_layout" || n.children.any(::hasHome)
            return hasHome(page.nodes)
        }
        var active = true
        var outcome: ChildResult? = null
        val requests = mutableListOf<GestureIntentRequest>()
        lateinit var child: DynamicReadingTransaction
        lateinit var auth: ChildAuthorization
        val runtime = Proxy.newProxyInstance(PublicRuntime::class.java.classLoader, arrayOf(PublicRuntime::class.java)) { _, method, args ->
            when (method.name) {
                "isCurrent" -> active && args[0] === auth
                "isPageCurrent" -> active && args[0] === auth && args[1] === evidence
                "refreshPage" -> {
                    val page = snapshot(fixture(scene), ++sequence, now)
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
                "reportPageFault" -> Unit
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
            child = DynamicReadingTransaction(runtime, text, ::atOrigin,
                { page -> if (atOrigin(page)) listOf(ScreenBounds(30, 302, 690, 343)) else emptyList() },
                clock = { now }, random = Random(7))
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

    @Test fun nativeTextUsesNoCaptureOrOcrAndUnknownDoesNotBecomeZero() {
        val h = DetailHarness("video")
        val page = snapshot(fixture("image-comments"))
        val samples = listOf(ReadingTextSample(ScreenBounds(0, 0, 10, 10), "文字123"))
        val capture = Proxy.newProxyInstance(CaptureRuntime::class.java.classLoader,
            arrayOf(CaptureRuntime::class.java)) { _, _, _ -> error("Native text must not capture") } as CaptureRuntime
        val ocr = Proxy.newProxyInstance(OcrRecognition::class.java.classLoader,
            arrayOf(OcrRecognition::class.java)) { _, _, _ -> error("Native text must not recognize") } as OcrRecognition
        val adapter = DynamicText(capture, ocr, elapsedMs = { error("Native text needs no OCR deadline") })
        check(adapter.count(h.auth, page, samples, emptyList()) == (5 to null))
        val unavailable = listOf(ReadingTextSample(ScreenBounds(0, 0, 10, 10), null))
        check(DynamicText().count(h.auth, page, unavailable, samples) == (null to 5))
    }


    private fun profileSnapshot(label: String, selected: Boolean, terminal: String? = null, outside: Boolean = false): PageSnapshot {
        fun node(kind: String, bounds: ScreenBounds, id: String? = null, text: String? = null,
                 children: List<NodeSnapshot> = emptyList(), click: Boolean = false, active: Boolean = false) =
            NodeSnapshot("android.widget." + kind, id?.let { "com.immomo.momo:id/" + it },
                text, null, bounds, true, click, children, false, enabled = true, selected = active)
        fun tab(title: String, bounds: ScreenBounds, active: Boolean) =
            node("ActionBar\$Tab", bounds, children = listOf(
                node("TextView", bounds, "tv_tab_title", title, active = active)
            ), click = true, active = active)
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
        check(com.freedom.transactions.profile.personalDynamicTab(invalid) == null)
        val list = checkNotNull(PersonalFeed.read(profileSnapshot("动态18", true)))
        check(list.regions.isNotEmpty() && list.scroll != null && !list.end)
        check(list.regions.contains(ScreenBounds(30, 302, 690, 343)))
        for (marker in listOf("已加载全部", "双向关注后可查看更多动态")) {
            check(PersonalFeed.read(profileSnapshot("动态18", true, marker))?.end == true)
            check(PersonalFeed.read(profileSnapshot("动态18", true, marker, outside = true))?.end == false)
        }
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
