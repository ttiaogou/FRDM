package com.freedom.message

import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.CaptureStage
import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ReadRejection
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.WindowSnapshot
import com.freedom.message.api.*
import com.freedom.message.momo.MessageVisualOcr
import com.freedom.message.separation.ContentSeparation
import com.freedom.ocr.OcrLineResult
import com.freedom.ocr.ContentSemantics
import com.freedom.accessibility.api.AccessibilityClient
import com.freedom.accessibility.api.AccessibilityAuthorization
import com.freedom.accessibility.api.AccessibilityStatus
import com.freedom.accessibility.api.AccessibilityTarget
import com.freedom.accessibility.api.CapturePurpose
import com.freedom.accessibility.api.PageSnapshot
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class MessageParserTest {
    private val full = ScreenBounds(0, 0, 1000, 1000)
    private val listBounds = ScreenBounds(0, 100, 1000, 900)
    private fun node(id: String, box: ScreenBounds, cls: String = "android.widget.RelativeLayout",
                     text: String? = null, children: List<NodeSnapshot> = emptyList(),
                     visible: Boolean = true, truncated: Boolean = false,
                     clickable: Boolean = false, password: Boolean = false) =
        NodeSnapshot(cls, if (id.isEmpty()) null else "com.immomo.momo:id/$id", text, null, box,
            visible, clickable, children, truncated, enabled = true, password = password)
    private fun page(rows: List<NodeSnapshot>, version: Long = 1, extra: List<NodeSnapshot> = emptyList(),
                     packageName: String = "com.immomo.momo", partial: ReadRejection? = null,
                     listClass: String = "androidx.recyclerview.widget.RecyclerView"): PageSnapshot {
        val list = node("message_chat_recycler_view", listBounds, listClass, children = rows)
        val avatar = node("chat_toolbar_avatar", ScreenBounds(0, 0, 60, 80), "android.widget.ImageView")
        val root = node("", full, children = listOf(avatar, list) + extra)
        val status = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
            AccessibilityTarget(packageName), 1, 1, true, windowRevision = version)
        return PageSnapshot(WindowSnapshot(1, packageName, 1, full, true, true), root,
            version, version * 100L, status, status, partial)
    }
    private fun row(y: Int = 120, text: String? = "你好", hint: String = "",
                    marks: List<String> = listOf("message_iv_avatar_container"), x: Int = 100,
                    id: String = "message_tv_layouttextview", bodyWidth: Int = 200,
                    inner: List<NodeSnapshot>? = null, extra: List<NodeSnapshot> = emptyList()): NodeSnapshot {
        val bounds = ScreenBounds(0, y, 1000, y + 80)
        val bodyBounds = ScreenBounds(x, y + 10, x + bodyWidth, y + 60)
        val body = node(id, bodyBounds, "android.widget.TextView", text)
        val payloadBounds = ScreenBounds((x - 10).coerceAtLeast(0), y + 2, (x + bodyWidth + 10).coerceAtMost(1000), y + 70)
        val payload = node("message_layout_messagecontainer", payloadBounds, children = inner ?: listOf(body))
        val content = node("message_content_layout", bounds, children = listOf(node(hint, bounds, children = listOf(payload))))
        val avatars = marks.map { node(it, ScreenBounds(10, y + 5, 70, y + 65)) }
        return node("message_root", bounds, children = listOf(content) + avatars + extra)
    }

    @Test fun screenshotFailureKeepsOriginalReasonAndNeverInventsRecognizedText() {
        val native = MessageParser.parse(page(listOf(row(text = null), row(220))))
        val candidates = native.rows.filter { it.status == RowStatus.OCR_REQUIRED && it.ocrRegion != null }
        assertEquals(1, candidates.size)
        val rejection = AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR,
            captureStage = CaptureStage.PLATFORM_CALLBACK, screenshotErrorCode = 6)
        val failed = MessageVisualOcr.captureFailed(native, candidates, rejection, true)
        assertSame(rejection, failed.captureFailure)
        assertEquals(OcrBatchStatus.FAILED, failed.ocrStatus)
        assertEquals(ObservationStatus.PARTIAL, failed.status)
        assertTrue(failed.structureComplete)
        assertNull(failed.rows.first().textProjection)
        assertEquals(OcrFailure.CAPTURE_UNAVAILABLE, failed.rows.first().ocrEvidence?.executionFailure)
        assertSame(native.rows.last(), failed.rows.last())
        val stale = MessageVisualOcr.captureFailed(native, candidates, rejection, false)
        assertSame(rejection, stale.captureFailure)
        assertEquals(OcrBatchStatus.STALE, stale.ocrStatus)
        assertTrue(stale.rows.isEmpty())
        assertFalse(stale.structureComplete)
        assertNull(native.captureFailure)

        // Exercise the actual direct screenshot entry without constructing a fake successful image.
        val sample = page(listOf(row(text = null)))
        val region = ScreenBounds(10, 120, 30, 140)
        var captures = 0
        var stopped = false
        var status = sample.finishedStatus
        val platform = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
            arrayOf(AccessibilityClient::class.java)) { _, method, args ->
            when (method.name) {
                "status" -> status
                "captureWindow" -> {
                    captures++
                    assertEquals(sample.window, args[0])
                    assertEquals(sample.finishedStatus, args[1])
                    assertEquals(region, args[2])
                    assertEquals(CapturePurpose.BUSINESS, args[3])
                    @Suppress("UNCHECKED_CAST")
                    val current = args[5] as () -> Boolean
                    assertTrue(current())
                    stopped = true
                    assertFalse(current())
                    rejection
                }
                else -> throw AssertionError(method.name)
            }
        } as AccessibilityClient
        assertEquals(MessageParser.ImageStatus.UNKNOWN,
            MessageParser.imageStatus(sample, platform, region, true) { !stopped })
        assertEquals(1, captures)
        assertEquals(MessageParser.ImageStatus.UNKNOWN,
            MessageParser.imageStatus(sample, platform, region, true) { !stopped })
        stopped = false
        status = status.copy(windowRevision = status.windowRevision + 1)
        assertEquals(MessageParser.ImageStatus.UNKNOWN,
            MessageParser.imageStatus(sample, platform, region, true) { !stopped })
        assertEquals(1, captures)
    }

    @Test fun rejectsWrongApplicationDuplicateListAndPartialObservation() {
        assertEquals(ObservationStatus.NOT_CHAT, MessageParser.parse(page(listOf(row()), packageName = "com.example.other")).status)
        val duplicate = node("message_chat_recycler_view", listBounds, "androidx.recyclerview.widget.RecyclerView")
        assertEquals(ObservationStatus.NO_UNIQUE_LIST, MessageParser.parse(page(listOf(row()), extra = listOf(duplicate))).status)
        assertEquals(ObservationStatus.NO_UNIQUE_LIST, MessageParser.parse(page(listOf(row()), listClass = "example.RecyclerView")).status)
        assertEquals(ObservationStatus.TRUNCATED, MessageParser.parse(page(listOf(row()), partial = ReadRejection.BUDGET_EXCEEDED)).status)
        assertEquals(ObservationStatus.COMPLETE, MessageParser.parse(page(emptyList())).status)
    }

    @Test fun fieldLimitedChatKeepsIdentitySeparateFromMessageRange() {
        val title = node("chat_user_name", ScreenBounds(100, 0, 500, 90), "android.widget.TextView", "名称")
        val unrelated = node("decoration", ScreenBounds(0, 910, 1000, 990), "android.widget.TextView", "前缀")
        val original = page(listOf(row()), extra = listOf(title, unrelated))
        val field = NodeSnapshot.FieldRead.COMPLETE
        fun sample(cut: String, unknownId: Boolean = false, classCut: Boolean = false): PageSnapshot {
            fun copy(n: NodeSnapshot, index: Int): NodeSnapshot {
                val children = n.children.mapIndexed { i, child -> copy(child, i) }
                val omitted = n.viewId == "com.immomo.momo:id/" + cut
                return NodeSnapshot(n.className, n.viewId, n.text, n.contentDescription, n.bounds,
                    n.visibleToUser, n.clickable, children, omitted || children.any { it.truncated },
                    enabled = n.enabled, originalChildCount = children.size, indexInParent = index,
                    classNameRead = if (omitted && classCut) NodeSnapshot.FieldRead.TRUNCATED else field,
                    viewIdRead = if (omitted && unknownId) NodeSnapshot.FieldRead.UNKNOWN else field,
                    textRead = if (omitted && !classCut) NodeSnapshot.FieldRead.TRUNCATED else field,
                    contentDescriptionRead = field)
            }
            return original.copy(nodes = copy(original.nodes, -1), partialReason = ReadRejection.BUDGET_FIELD,
                finishedStatus = original.sampledStatus)
        }
        val good = sample("decoration")
        class CountedChildren(private val backingNodes: List<NodeSnapshot>) : AbstractList<NodeSnapshot>() {
            var traversals = 0
                private set
            override val size get() = backingNodes.size
            override fun get(index: Int) = backingNodes[index]
            override fun iterator(): Iterator<NodeSnapshot> {
                traversals++
                return backingNodes.iterator()
            }
        }
        val counted = CountedChildren(good.nodes.children)
        NodeSnapshot::class.java.getDeclaredField("children").apply { isAccessible = true }.set(good.nodes, counted)
        val start = counted.traversals
        val structure = checkNotNull(MessageParser.chatPageStructure(good))
        assertEquals("名称", structure.title)
        assertEquals(start + 1, counted.traversals)
        val messages = MessageParser.parse(good, structure)
        assertEquals(start + 1, counted.traversals)
        assertEquals(ObservationStatus.COMPLETE, messages.status)
        assertEquals("你好", messages.rows.single().textProjection)
        // Positive control: independent structure and row reads still each scan.
        val before = counted.traversals
        assertNotNull(MessageParser.chatPageStructure(good))
        val independent = MessageParser.parse(good)
        assertEquals(before + 2, counted.traversals)
        assertEquals(independent.id, messages.id)
        assertEquals(independent.rows.map { it.contentRevision }, messages.rows.map { it.contentRevision })
        // Even identical metadata on another snapshot cannot consume the old scan.
        val fresh = MessageParser.parse(good.copy(), structure)
        assertEquals(before + 3, counted.traversals)
        assertEquals(independent.rows.map { it.contentRevision }, fresh.rows.map { it.contentRevision })
        val classLimited = sample("decoration", classCut = true)
        assertEquals("名称", MessageParser.chatPageStructure(classLimited)?.title)
        assertEquals("你好", MessageParser.parse(classLimited).rows.single().textProjection)
        assertNull(MessageParser.chatPageStructure(sample("chat_user_name", classCut = true))?.title)
        assertEquals(ObservationStatus.TRUNCATED, MessageParser.parse(sample("message_tv_layouttextview", classCut = true)).status)
        assertEquals(ObservationStatus.TRUNCATED, MessageParser.parse(sample("message_chat_recycler_view", classCut = true)).status)
        val bodyCut = sample("message_tv_layouttextview")
        val bodyStructure = checkNotNull(MessageParser.chatPageStructure(bodyCut))
        assertEquals("名称", bodyStructure.title)
        assertEquals(ObservationStatus.TRUNCATED, MessageParser.parse(bodyCut).status)
        assertTrue(MessageParser.parse(bodyCut).rows.isEmpty())
        assertEquals(ObservationStatus.TRUNCATED, MessageParser.parse(bodyCut, bodyStructure).status)
        assertEquals(ObservationStatus.TRUNCATED, MessageParser.parse(bodyCut, structure).status)
        assertNull(MessageParser.chatPageStructure(sample("chat_user_name"))?.title)
        assertNull(MessageParser.chatPageStructure(sample("decoration", unknownId = true)))
        assertEquals(ObservationStatus.TRUNCATED, MessageParser.parse(
            good.copy(finishedStatus = good.finishedStatus.copy(windowRevision = good.sampledStatus.windowRevision + 1))).status)
    }

    @Test fun completeLargeChatPageIsNotTruncatedAgainByTheParser() {
        var deep = node("", full, visible = false)
        repeat(40) { deep = node("", full, children = listOf(deep), visible = false) }
        val extra = List(1100) { node("", full, visible = false) } + deep
        val parsed = MessageParser.parse(page(listOf(row()), extra = extra))
        assertEquals(ObservationStatus.COMPLETE, parsed.status)
        assertEquals("你好", parsed.rows.single().textProjection)
        assertEquals(ObservationStatus.TRUNCATED, MessageParser.parse(
            page(listOf(row()), extra = extra, partial = ReadRejection.BUDGET_TIME)).status)
    }

    @Test fun usesFourPageStructureCandidatesNotAnActivityName() {
        val edit = node("message_ed_msgeditor", ScreenBounds(20, 920, 700, 990), "android.widget.EditText")
        val title = node("chat_user_name", ScreenBounds(100, 0, 500, 90), "android.widget.TextView", "名称")
        val gallery = node("message_editor_gallery", ScreenBounds(0, 910, 1000, 1000),
            children = listOf(node("message_layout_editor_text", ScreenBounds(0, 910, 1000, 1000), children = listOf(edit))))
        val bottom = node("paper_single_chat_bottom_container", ScreenBounds(0, 910, 1000, 1000))
        val original = page(emptyList())
        val list = original.nodes.children[1]
        fun withNodes(nodes: List<NodeSnapshot>) = original.copy(nodes = node("", full, children = nodes))
        assertTrue(MessageParser.parse(withNodes(listOf(title, edit, list))).chatCandidate)
        assertTrue(MessageParser.parse(withNodes(listOf(original.nodes.children[0], list))).chatCandidate)
        assertTrue(MessageParser.parse(withNodes(listOf(list, gallery))).chatCandidate)
        val fourth = MessageParser.parse(withNodes(listOf(bottom, gallery)))
        assertTrue(fourth.chatCandidate)
        assertEquals(ObservationStatus.NO_UNIQUE_LIST, fourth.status)
        assertFalse(MessageParser.parse(withNodes(listOf(list))).chatCandidate)
    }

    @Test fun keepsFormalTextEvenWhenItEqualsAControlLabelAndExcludesAuxiliary() {
        val a = node("tv_tips", ScreenBounds(0, 220, 1000, 250), "android.widget.TextView", "发送")
        val b = node("message_tv_noticemessage", ScreenBounds(0, 260, 1000, 290), "android.widget.TextView", "你们已经成为好友")
        val r = MessageParser.parse(page(listOf(row(text = "发送"), a, b)))
        assertEquals(ObservationStatus.COMPLETE, r.status)
        assertEquals(listOf(MessageKind.TEXT), r.rows.map { it.kind })
        assertEquals("发送", r.rows.single().textProjection)
        assertEquals(0, r.rows.single().rowIndex)
    }

    @Test fun sameRootAvatarIsTheOnlyDirectionAuthority() {
        val r = MessageParser.parse(page(listOf(row(), row(220, marks = emptyList(), hint = "message_layout_leftcontainer"),
            row(320, marks = emptyList(), hint = "message_layout_rightcontainer"),
            row(420, marks = listOf("message_layout_avatarcontainer"), hint = "message_layout_rightcontainer"))))
        assertEquals(listOf(MessageDirection.INCOMING, MessageDirection.UNKNOWN, MessageDirection.UNKNOWN,
            MessageDirection.OUTGOING), r.rows.map { it.direction })
        assertEquals(DirectionEvidence.SAME_ROOT_AVATAR, r.rows[0].directionEvidence)
        assertEquals(DirectionEvidence.AMBIGUOUS, r.rows[1].directionEvidence)
        assertEquals(DirectionEvidence.SAME_ROOT_AVATAR, r.rows[3].directionEvidence)
        assertNull(r.rows[1].textProjection)
        assertNull(r.rows[2].textProjection)
    }

    @Test fun conflictingAvatarIdsAndMultipleRootsStayUnknown() {
        val independent = row(marks = listOf("message_iv_avatar_container"), hint = "message_layout_leftcontainer")
        val multiple = row(220, marks = listOf("message_iv_avatar_container", "message_layout_avatarcontainer"))
        val second = node("message_root", ScreenBounds(0, 320, 1000, 400))
        val roots = row(320, extra = listOf(second))
        val r = MessageParser.parse(page(listOf(independent, multiple, roots)))
        assertEquals(ObservationStatus.PARTIAL, r.status)
        assertEquals(MessageDirection.INCOMING, r.rows.first().direction)
        assertEquals("你好", r.rows.first().textProjection)
        assertTrue(r.rows.drop(1).all { it.direction == MessageDirection.UNKNOWN && it.textProjection == null })
        assertEquals(RowStatus.UNRESOLVED, r.rows.last().status)
        assertFalse(r.structureComplete)
    }

    @Test fun missingAvatarContainerNeverUsesGeometryOrImageHints() {
        val middle = row(220, marks = emptyList(), x = 400)
        val outgoing = row(320, marks = emptyList(), x = 700)
        val avatar = node("message_avatar", ScreenBounds(900, 425, 950, 480), "android.widget.ImageView")
        val conflict = row(420, marks = emptyList(), extra = listOf(avatar))
        val r = MessageParser.parse(page(listOf(row(marks = emptyList()), middle, outgoing, conflict)))
        assertTrue(r.rows.all { it.direction == MessageDirection.UNKNOWN &&
            it.directionEvidence == DirectionEvidence.AMBIGUOUS && it.textProjection == null })
        assertFalse(r.structureComplete)
    }

    @Test fun nativeTextAndEmojiPreserveOriginalAndUnknownGraphicsNeverBecomeText() {
        val raw = "你好👩🏽‍🚀e\u0301🇨🇳"
        val r = MessageParser.parse(page(listOf(row(text = raw), row(220, "1️⃣"), row(320, "你好\uFFFC"))))
        val first = r.rows[0]
        assertEquals(raw, first.rawText)
        assertEquals(raw, first.tokens.joinToString("") { it.value })
        assertEquals("你好e\u0301", first.textProjection)
        assertTrue(first.tokens.any { it.kind == TokenKind.EMOJI && it.value == "👩🏽‍🚀" })
        assertEquals(MessageKind.EMOJI, r.rows[1].kind)
        assertNull(r.rows[1].textProjection)
        assertEquals(ContentQuality.VERIFIED, r.rows[2].quality)
        assertEquals(ProjectionStatus.PARTIAL, r.rows[2].projectionStatus)
        assertEquals("你好", r.rows[2].textProjection)
        assertEquals(ContentQuality.NOT_TEXT, r.rows[1].quality)
    }

    @Test fun classifiesScopedMediaWithoutReadingItsDecorationAsMessageText() {
        val image = node("message_image", ScreenBounds(110, 130, 280, 180), "android.widget.ImageView")
        val nestedImage = node("message_image", ScreenBounds(110, 230, 280, 280), "android.widget.ImageView")
        val presentation = node("unseen_presentation_type", ScreenBounds(100, 225, 300, 290), children = listOf(nestedImage))
        val outside = node("message_image", ScreenBounds(110, 330, 280, 380), "android.widget.ImageView")
        val r = MessageParser.parse(page(listOf(row(text = null, inner = listOf(image)),
            row(220, text = null, inner = listOf(presentation)), row(320, text = null, inner = emptyList(), extra = listOf(outside)))))
        assertEquals(ObservationStatus.COMPLETE, r.status)
        assertEquals(MessageKind.IMAGE, r.rows.single().kind)
        assertNull(r.rows.single().textProjection)
        assertNull(r.rows.single().ocrRegion)
    }

    @Test fun missingTextCreatesBoundedScreenCropAndDoesNotFakeOcrResult() {
        val r = MessageParser.parse(page(listOf(row(text = null))))
        val item = r.rows.single()
        assertEquals(ObservationStatus.OCR_REQUIRED, r.status)
        assertEquals(RowStatus.OCR_REQUIRED, item.status)
        assertEquals(ScreenBounds(92, 122, 308, 188), item.ocrRegion)
        assertNull(item.rawText); assertNull(item.textProjection)
        val missingId = MessageParser.parse(page(listOf(row(text = "未证实", hint = "message_layout_rightcontainer", id = ""))))
        assertEquals(RowStatus.OCR_REQUIRED, missingId.rows.single().status)
        assertNull(missingId.rows.single().rawText)
        // Parser proves all rows; the existing execution budget belongs only to the OCR adapter.
        val many = MessageParser.parse(page(List(21) { row(120 + it * 30, text = null) }))
        assertTrue(many.structureComplete)
        assertEquals(21, many.rows.count { it.status == RowStatus.OCR_REQUIRED })
    }

    @Test fun unverifiedBodyAliasesCannotAdmitNativeText() {
        for (id in listOf("message_text", "msg_text", "chat_content", "bubble_text")) {
            val ordinary = MessageParser.parse(page(listOf(row(text = "未经证明", id = id))))
            assertTrue(ordinary.rows.isEmpty())
            val structured = MessageParser.parse(page(listOf(row(text = "未经证明",
                hint = "message_layout_rightcontainer", id = id))))
            val candidate = structured.rows.single()
            assertEquals(RowStatus.OCR_REQUIRED, candidate.status)
            assertNull(candidate.rawText)
            assertNull(candidate.textProjection)
            assertNotNull(candidate.ocrRegion)
        }
        assertEquals("你好", MessageParser.parse(page(listOf(row()))).rows.single().textProjection)
    }

    @Test fun identityDoesNotDependOnTextRevisionOrFollowingRow() {
        val first = MessageParser.parse(page(listOf(row(text = "甲")))).rows.single()
        val second = MessageParser.parse(page(listOf(row(text = "乙"), row(220, "甲")), version = 2))
        assertEquals(first.visualIdentity, second.rows[0].visualIdentity)
        assertNotEquals(first.contentRevision, second.rows[0].contentRevision)
        assertNotEquals(first.visualIdentity, second.rows[1].visualIdentity)
        assertEquals(2L, second.id.version)
        val ordered = MessageParser.parse(page(listOf(row(320), row(120), row(220))))
        assertEquals(listOf(120, 220, 320), ordered.rows.map { it.rowBounds.top })
    }

    @Test fun nestedFormalBodyUsesOnlyUnambiguousStructuralEvidence() {
        val leaf = node("", ScreenBounds(110, 130, 280, 180), "android.widget.TextView", "正文")
        val wrapper = node("message_tv_layouttextview", ScreenBounds(100, 125, 300, 185),
            children = listOf(leaf))
        val result = MessageParser.parse(page(listOf(row(inner = listOf(wrapper))))).rows.single()
        assertEquals("正文", result.rawText)
        assertEquals(RowStatus.CONFIRMED, result.status)
        val other = node("", ScreenBounds(115, 140, 285, 185), "android.widget.TextView", "正文")
        val ambiguous = node("message_tv_layouttextview", ScreenBounds(100, 125, 300, 185),
            children = listOf(leaf, other))
        val conflict = MessageParser.parse(page(listOf(row(inner = listOf(ambiguous))))).rows.single()
        assertEquals(ContentQuality.AMBIGUOUS, conflict.quality)
        assertNull(conflict.textProjection)
    }

    @Test fun clippingAndRowBudgetCannotProduceAConfirmedBody() {
        val clipped = MessageParser.parse(page(listOf(row(850))))
        assertEquals(RowStatus.UNRESOLVED, clipped.rows.single().status)
        // The retired row-count gate is not a sampling budget. An actual
        // incomplete node read must still fail closed, even for visible rows.
        for (reason in listOf(ReadRejection.BUDGET_NODES, ReadRejection.BUDGET_DEPTH,
            ReadRejection.BUDGET_TIME)) {
            val incomplete = MessageParser.parse(page(listOf(row()), partial = reason))
            assertEquals(ObservationStatus.TRUNCATED, incomplete.status)
            assertFalse(incomplete.structureComplete)
            assertTrue(incomplete.rows.isEmpty())
        }
        val missing = MessageParser.parse(page(listOf(row(),
            node("message_root", ScreenBounds(0, 220, 1000, 300), truncated = true))))
        assertEquals(ObservationStatus.TRUNCATED, missing.status)
        assertFalse(missing.structureComplete)
        assertTrue(missing.rows.isEmpty())
        val nodes = List(64) { node("", ScreenBounds(0, 120, 50, 180)) }
        val oversized = MessageParser.parse(page(listOf(row(extra = nodes))))
        assertEquals(RowStatus.CONFIRMED, oversized.rows.single().status)
        assertEquals("你好", oversized.rows.single().textProjection)
        assertEquals(MessageParser.parse(page(listOf(row()))).rows.single().visualIdentity,
            oversized.rows.single().visualIdentity)
        var deepBody = node("message_tv_layouttextview", ScreenBounds(110, 130, 280, 180),
            "android.widget.TextView", "你好")
        repeat(32) { deepBody = node("", ScreenBounds(100, 125, 300, 185), children = listOf(deepBody)) }
        val deep = MessageParser.parse(page(listOf(row(inner = listOf(deepBody)))))
        assertEquals(RowStatus.UNRESOLVED, deep.rows.single().status)
        val body = node("message_tv_layouttextview", ScreenBounds(100, 125, 300, 185),
            children = List(65) { node("", ScreenBounds(110, 130, 280, 180), "android.widget.TextView", "正文") })
        val largeBody = MessageParser.parse(page(listOf(row(inner = listOf(body)))))
        assertEquals(RowStatus.UNRESOLVED, largeBody.rows.single().status)
    }

    private fun pixels(w: Int = 80, h: Int = 40, color: Int = 0xffffffff.toInt(),
                       spots: List<ScreenBounds> = emptyList()) =
        ContentSeparation.Pixels(w, h, IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            if (spots.any { x >= it.left && x < it.right && y >= it.top && y < it.bottom })
                0xffff9900.toInt() else color
        })
    private fun line(text: String, box: ScreenBounds, score: Float = 0.9f) =
        OcrLineResult(text, score, listOf(box.left.toFloat() to box.top.toFloat(),
            box.right.toFloat() to box.top.toFloat(), box.right.toFloat() to box.bottom.toFloat(),
            box.left.toFloat() to box.bottom.toFloat()))

    @Test fun screenshotCoordinatesScaleAndClampWithoutGuessingForeignBounds() {
        assertEquals(ScreenBounds(15, 30, 51, 90), MessageVisualOcr.pixelRegion(
            ScreenBounds(100, 200, 300, 400), 300, 600, ScreenBounds(110, 210, 134, 230)))
        assertNull(MessageVisualOcr.pixelRegion(ScreenBounds(0, 0, 100, 100), 200, 200, ScreenBounds(-1, 0, 20, 20)))
        assertNull(MessageVisualOcr.pixelRegion(ScreenBounds(0, 0, 100, 100), 100, 100, ScreenBounds(0, 0, 7, 20)))
    }

    @Test fun colorRegionsUseMeasuredBackgroundAndEightConnectedMerge() {
        val background = pixels(color = 0xff1a9ef0.toInt())
        assertTrue(ContentSeparation.detect(background).regions.isEmpty())
        val spots = listOf(ScreenBounds(8, 8, 16, 16), ScreenBounds(18, 9, 26, 17))
        assertEquals(listOf(ScreenBounds(8, 8, 26, 17)), ContentSeparation.detect(pixels(spots = spots)).regions)
    }

    @Test fun ordinaryInkUsesSingleReadAndLateGraphicStillRequiresEvidence() {
        val w = 80
        val h = 40
        val gray = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            if (x in 6..25 && y in 8..25) 0xff333333.toInt() else 0xffeeeeee.toInt()
        }
        val lineBox = ScreenBounds(4, 4, 74, 35)
        var calls = 0
        val plain = ContentSeparation.project(ContentSeparation.Pixels(w, h, gray),
            listOf(line("你好", lineBox))) { calls++; null }
        assertEquals(0, calls)
        assertEquals("你好", plain.text)
        assertEquals(ContentQuality.VERIFIED, plain.quality)
        assertEquals(ProjectionStatus.COMPLETE, plain.status)
        assertTrue(plain.evidence.visualRegions.isEmpty())
        assertEquals(plain.raw, plain.tokens.joinToString("") { it.value })
        // A later pixel component must not be missed just because the prefix is clean.
        val mixed = gray.copyOf()
        for (y in 15..29) for (x in 58..71) mixed[y * w + x] = 0xffff9900.toInt()
        val image = ContentSeparation.Pixels(w, h, mixed)
        assertEquals(listOf(ScreenBounds(58, 15, 72, 30)), ContentSeparation.detect(image).regions)
        val unresolved = ContentSeparation.project(image, listOf(line("你好", lineBox)))
        assertNull(unresolved.text)
        assertNotEquals(ContentQuality.VERIFIED, unresolved.quality)
    }

    @Test fun completeOcrReuseRequiresExactFreshPixelsAndScope() {
        val scope = Any()
        fun scoped(page: PageSnapshot) = MessageParser.parse(page).inRecognitionScope(scope)
        // Synthetic non-message decoration removal: the node tree and revision change,
        // while the message row remains the same. Pixels still require their own proof.
        val decoration = node("easteregg_view", ScreenBounds(900, 10, 980, 70),
            "android.widget.ImageView")
        val first = scoped(page(listOf(row(text = null)), extra = listOf(decoration)))
        val fresh = scoped(page(listOf(row(text = null)), version = 2))
        assertNotEquals(first.id.revision, fresh.id.revision)
        assertEquals(first.id.windowId, fresh.id.windowId)
        assertEquals(first.rows.single().visualIdentity, fresh.rows.single().visualIdentity)
        assertEquals(first.rows.single().ocrRegion, fresh.rows.single().ocrRegion)
        val image = pixels()
        val fingerprint = MessageVisualOcr.cropDigest(image, true)
        val result = ContentSeparation.project(image, listOf(line("你好", ScreenBounds(4, 4, 70, 20))))
        val recognized = MessageVisualOcr.update(first.rows.single(), result, fingerprint)
        fun previous(candidate: MessageRow = recognized, id: MessageObservationId = first.id,
                     recognitionScope: Any? = scope) =
            MessageObservation(id, true, ObservationStatus.COMPLETE, first.listBounds,
                listOf(candidate), OcrBatchStatus.COMPLETE, recognitionScope = recognitionScope)
        val reasons = mutableListOf<String>()
        fun reuse(old: MessageObservation? = previous(), hash: String = fingerprint,
                  current: MessageObservation = fresh) =
            MessageVisualOcr.reusableProjection(current, current.rows.last(), old, hash) { reasons += it }

        val reused = checkNotNull(reuse())
        assertTrue(reasons.isEmpty())
        assertEquals("你好", reused.text)
        assertSame(result.evidence, reused.evidence)
        assertEquals(ProjectionStatus.COMPLETE, reused.status)
        assertNull(reuse(null))
        assertEquals("OCR_REUSE_NO_PREVIOUS", reasons.last())
        assertNull(reuse(current = first))
        assertEquals("OCR_REUSE_NOT_NEWER", reasons.last())
        val changed = ContentSeparation.Pixels(image.width, image.height, image.values.copyOf().also {
            it[it.lastIndex] = 0xff000000.toInt()
        })
        assertNull(reuse(hash = MessageVisualOcr.cropDigest(changed, true)))
        assertEquals("OCR_REUSE_PIXELS_CHANGED", reasons.last())
        assertNull(reuse(hash = MessageVisualOcr.cropDigest(image, false)))
        assertEquals("OCR_REUSE_PIXELS_CHANGED", reasons.last())
        assertNull(reuse(hash = MessageVisualOcr.cropDigest(pixels(w = 40, h = 80), true)))
        assertNull(reuse(previous(recognitionScope = Any())))
        assertEquals("OCR_REUSE_SCOPE_CHANGED", reasons.last())
        assertNull(reuse(previous(recognitionScope = null)))
        assertEquals("OCR_REUSE_SCOPE_CHANGED", reasons.last())
        assertNull(reuse(current = MessageParser.parse(page(listOf(row(text = null)), version = 2))))
        assertEquals("OCR_REUSE_SCOPE_CHANGED", reasons.last())
        for (id in listOf(first.id.copy(connection = 9),
            first.id.copy(configuration = 9), first.id.copy(windowId = 9))) {
            assertNull(reuse(previous(id = id)))
            assertEquals("OCR_REUSE_SCOPE_CHANGED", reasons.last())
        }
        val moved = scoped(page(listOf(row(y = 220, text = null)), version = 2))
        assertNotEquals(first.rows.single().visualIdentity, moved.rows.single().visualIdentity)
        assertNotEquals(first.rows.single().ocrRegion, moved.rows.single().ocrRegion)
        assertSame(result.evidence, checkNotNull(reuse(current = moved)).evidence)
        val shifted = scoped(page(listOf(row(text = "新行"), row(y = 320, text = null)), version = 2))
        val shiftedRow = shifted.rows.last()
        assertNotEquals(recognized.rowIndex, shiftedRow.rowIndex)
        assertNotEquals(recognized.visualIdentity, shiftedRow.visualIdentity)
        assertNotEquals(recognized.ocrRegion, shiftedRow.ocrRegion)
        var shiftedCalls = 0
        val shiftedProjection = MessageVisualOcr.projectCurrent(shifted, shiftedRow, previous(), fingerprint,
            onFact = { reasons += it }) {
            shiftedCalls++
            result
        }
        assertEquals(0, shiftedCalls)
        assertEquals("OCR_REUSED", reasons.last())
        val shiftedResult = MessageVisualOcr.update(shiftedRow, shiftedProjection, fingerprint)
        assertSame(result.evidence, shiftedResult.ocrEvidence)
        assertEquals(shiftedRow.rowIndex, shiftedResult.rowIndex)
        assertEquals(shiftedRow.visualIdentity, shiftedResult.visualIdentity)
        assertEquals(shiftedRow.ocrRegion, shiftedResult.ocrRegion)
        assertSame(result, MessageVisualOcr.projectCurrent(shifted, shiftedRow, previous(),
            MessageVisualOcr.cropDigest(changed, true), onFact = { reasons += it }) {
            shiftedCalls++
            result
        })
        assertEquals(1, shiftedCalls)
        val twoRows = scoped(page(listOf(row(text = null), row(y = 220, text = null))))
        val ambiguous = MessageObservation(twoRows.id, true, ObservationStatus.COMPLETE, twoRows.listBounds,
            twoRows.rows.map { MessageVisualOcr.update(it, result, fingerprint) }, OcrBatchStatus.COMPLETE,
            recognitionScope = scope)
        assertNull(reuse(ambiguous, current = shifted))
        assertEquals("OCR_REUSE_AMBIGUOUS_ROW", reasons.last())
        val unproven = scoped(page(listOf(row(text = null, marks = emptyList())), version = 2))
        assertNull(reuse(current = unproven))
        assertEquals("OCR_REUSE_STRUCTURE_UNPROVEN", reasons.last())
        val outgoing = scoped(page(listOf(row(text = null,
            marks = listOf("message_layout_avatarcontainer"))), version = 2))
        assertNull(reuse(current = outgoing))
        assertEquals("OCR_REUSE_LOCAL_EVIDENCE_UNPROVEN", reasons.last())
        // Receipt sampling may reuse fresh matched incoming pixels, never a previous outgoing result.
        var receiptOcrCalls = 0
        MessageVisualOcr.projectCurrent(fresh, fresh.rows.single(), previous(), fingerprint,
            onFact = null, reuseIncomingOnly = true) { receiptOcrCalls++; result }
        assertEquals(0, receiptOcrCalls)
        val previousOutgoing = previous(MessageVisualOcr.update(outgoing.rows.single(), result, fingerprint))
        MessageVisualOcr.projectCurrent(outgoing, outgoing.rows.single(), previousOutgoing, fingerprint,
            onFact = null, reuseIncomingOnly = true) { receiptOcrCalls++; result }
        assertEquals(1, receiptOcrCalls)
        // The fixed pre-dispatch sample supplies the boundary, never a previous
        // receipt sample. Older outgoing rows can reuse exact pixels only
        // before a uniquely identified native text anchor.
        val oldOutgoing = row(text = null, marks = listOf("message_layout_avatarcontainer"))
        val nativeAnchor = row(y = 220, text = "唯一尾锚")
        val oldNative = scoped(page(listOf(oldOutgoing, nativeAnchor)))
        val currentNative = scoped(page(listOf(oldOutgoing, nativeAnchor,
            row(y = 320, text = null, marks = listOf("message_layout_avatarcontainer"))), version = 2))
        val prefix = MessageVisualOcr.oldReceiptPrefix(currentNative, oldNative)
        assertEquals(setOf(currentNative.rows.first().rowIndex), prefix)
        assertTrue(MessageVisualOcr.oldReceiptPrefix(currentNative, oldNative.inRecognitionScope(Any())).isEmpty())
        val recognizedOld = MessageObservation(oldNative.id, true, ObservationStatus.COMPLETE,
            oldNative.listBounds, listOf(MessageVisualOcr.update(oldNative.rows.first(), result, fingerprint),
                oldNative.rows.last()), OcrBatchStatus.COMPLETE, recognitionScope = scope)
        var reusedReceipt = false
        val oldRow = currentNative.rows.first()
        MessageVisualOcr.projectCurrent(currentNative, oldRow, recognizedOld, fingerprint,
            onFact = null, reuseIncomingOnly = oldRow.rowIndex !in prefix, onReuse = { reusedReceipt = true }) {
            receiptOcrCalls++; result
        }
        assertTrue(reusedReceipt)
        assertEquals(1, receiptOcrCalls)
        val newRow = currentNative.rows.last()
        reusedReceipt = false
        MessageVisualOcr.projectCurrent(currentNative, newRow, recognizedOld, fingerprint,
            onFact = null, reuseIncomingOnly = newRow.rowIndex !in prefix, onReuse = { reusedReceipt = true }) {
            receiptOcrCalls++; result
        }
        assertFalse(reusedReceipt)
        assertEquals(2, receiptOcrCalls)
        assertTrue(MessageVisualOcr.update(oldRow, result, fingerprint, recognitionReused = true).recognitionReused)
        assertFalse(MessageVisualOcr.update(newRow, result, fingerprint).recognitionReused)
        val repeatedAnchor = scoped(page(listOf(oldOutgoing, nativeAnchor,
            row(y = 320, text = "唯一尾锚")), version = 2))
        assertTrue(MessageVisualOcr.oldReceiptPrefix(repeatedAnchor, oldNative).isEmpty())
        assertTrue(MessageVisualOcr.oldReceiptPrefix(currentNative, null).isEmpty())
        assertTrue(MessageVisualOcr.oldReceiptPrefix(currentNative, first).isEmpty())
        assertTrue(MessageVisualOcr.oldReceiptPrefix(oldNative, currentNative).isEmpty())
        val unresolved = MessageVisualOcr.update(first.rows.single(),
            ContentSeparation.failed(OcrFailure.RECOGNITION_FAILED), fingerprint)
        assertNull(reuse(previous(unresolved)))
        val partial = MessageVisualOcr.update(first.rows.single(),
            ContentSeparation.project(image, listOf(line("😊你好", ScreenBounds(4, 4, 70, 20)))), fingerprint)
        assertSame(partial.ocrEvidence, checkNotNull(reuse(previous(partial))).evidence)
        assertEquals(ProjectionStatus.PARTIAL, partial.projectionStatus)
        val movedPartial = checkNotNull(reuse(previous(partial), current = shifted))
        assertEquals(ProjectionStatus.PARTIAL, movedPartial.status)
        assertSame(partial.ocrEvidence, movedPartial.evidence)
        assertNotNull(partial.textProjection)
        val partialEvidence = checkNotNull(partial.ocrEvidence)
        assertNull(partialEvidence.executionFailure)
        val noText = MessageVisualOcr.update(first.rows.single(),
            ContentSeparation.project(image, emptyList()), fingerprint)
        assertEquals(ProjectionStatus.NONE, noText.projectionStatus)
        var recognitionCalls = 0
        fun project(old: MessageObservation?, hash: String) =
            MessageVisualOcr.projectCurrent(fresh, fresh.rows.single(), old, hash,
                onFact = { reasons += it }) {
                recognitionCalls++
                result
            }

        // Actual production branch: no recognizer invocation when the
        // independently captured current pixels and valid local evidence still agree.
        val same = project(previous(partial), fingerprint)
        assertEquals(0, recognitionCalls)
        assertEquals("OCR_REUSED_PARTIAL", reasons.last())
        assertEquals(partial.rawText, same.raw)
        assertEquals(partial.textProjection, same.text)
        assertEquals(partial.quality, same.quality)
        assertEquals(ProjectionStatus.PARTIAL, same.status)
        assertSame(partialEvidence, same.evidence)
        assertSame(result, project(previous(partial), MessageVisualOcr.cropDigest(changed, true)))
        assertEquals(1, recognitionCalls)
        assertSame(result, project(previous(noText), fingerprint))
        assertEquals(2, recognitionCalls)
        assertSame(result, project(previous(unresolved), fingerprint))
        assertEquals(3, recognitionCalls)
        // Independent receipt samples do not inherit the previous projection.
        assertSame(result, project(null, fingerprint))
        assertEquals(4, recognitionCalls)

        // A completed new OCR observation can supply the next round even if
        // the operation page was invalidated afterwards. The next crop must
        // independently prove identical pixels, direction and scope.
        val roundTwo = MessageObservation(fresh.id, true, ObservationStatus.COMPLETE,
            fresh.listBounds, listOf(MessageVisualOcr.update(fresh.rows.single(), result, fingerprint)),
            OcrBatchStatus.COMPLETE, recognitionScope = scope)
        val roundThree = scoped(page(listOf(row(text = null)), version = 3))
        var retryCalls = 0
        val continued = MessageVisualOcr.projectCurrent(roundThree, roundThree.rows.single(),
            roundTwo, fingerprint, onFact = { reasons += it }) {
            retryCalls++
            result
        }
        assertEquals(0, retryCalls)
        assertEquals("OCR_REUSED", reasons.last())
        assertSame(result.evidence, continued.evidence)
        val withoutReport = MessageVisualOcr.projectCurrent(roundThree, roundThree.rows.single(),
            roundTwo, fingerprint, onFact = null) {
            retryCalls++
            result
        }
        assertEquals(0, retryCalls)
        assertSame(continued.evidence, withoutReport.evidence)
        assertEquals(continued.text, withoutReport.text)
        assertEquals(continued.status, withoutReport.status)
        assertSame(result, MessageVisualOcr.projectCurrent(roundThree, roundThree.rows.single(),
            roundTwo, MessageVisualOcr.cropDigest(changed, true), onFact = null) {
            retryCalls++
            result
        })
        assertEquals(1, retryCalls)
        val stale = MessageObservation(fresh.id, true, ObservationStatus.STALE,
            fresh.listBounds, emptyList(), OcrBatchStatus.STALE, recognitionScope = scope)
        assertNull(MessageVisualOcr.reusableProjection(roundThree, roundThree.rows.single(), stale, fingerprint))
    }

    @Test fun ocrLineGeometryAndTokenReconstructionAreRequired() {
        val good = ContentSeparation.project(pixels(), listOf(
            line("第二行", ScreenBounds(5, 24, 55, 35)), line("第一行", ScreenBounds(4, 4, 60, 18))))
        assertEquals(ProjectionStatus.COMPLETE, good.status)
        assertEquals(ContentQuality.VERIFIED, good.quality)
        assertEquals("第一行\n第二行", good.text)
        assertEquals(good.raw, good.tokens.joinToString("") { it.value })
        val invalid = ContentSeparation.project(pixels(), listOf(line("错误", ScreenBounds(-1, 0, 20, 20))))
        assertEquals(OcrFailure.INVALID_RESULT, invalid.evidence.failure)
        assertNull(invalid.text)
    }

    @Test fun unknownGraphicCannotBecomeTextAndOtherLinesRemainPartial() {
        val p = pixels(spots = listOf(ScreenBounds(12, 4, 24, 16)))
        val result = ContentSeparation.project(p, listOf(line("误识别", ScreenBounds(3, 2, 70, 20)),
            line("真实文字", ScreenBounds(3, 25, 70, 39))))
        assertEquals("真实文字", result.text)
        assertEquals(ProjectionStatus.PARTIAL, result.status)
        assertEquals(ContentQuality.AMBIGUOUS, result.quality)
        assertEquals(result.raw, result.tokens.joinToString("") { it.value })
        assertTrue(result.tokens.any { it.kind == TokenKind.UNKNOWN && !it.verified })
        val empty = ContentSeparation.project(p, emptyList())
        assertEquals(OcrFailure.NO_TEXT, empty.evidence.failure)
        assertNull(empty.text)
    }

    @Test fun edgeIsolationIsBoundedDisjointExactAndNeverUpgradesOriginalQuality() {
        val p = pixels(spots = listOf(ScreenBounds(4, 8, 16, 24)))
        val calls = mutableListOf<ScreenBounds>()
        val raw = listOf(line("你好", ScreenBounds(4, 6, 70, 30)))
        val result = ContentSeparation.project(p, raw) { area ->
            calls += area
            if (area.left == 18) listOf(line("你好", ScreenBounds(4, 7, 40, 28), 0.80f)) else null
        }
        assertEquals(2, calls.size)
        assertEquals(calls[0].left, calls[1].right)
        assertEquals("你好", result.text)
        assertEquals(ProjectionStatus.PARTIAL, result.status)
        assertEquals(ContentQuality.AMBIGUOUS, result.quality)
        assertTrue(result.tokens.any { it.kind == TokenKind.UNKNOWN })
        val rejected = ContentSeparation.project(p, raw) { area ->
            if (area.left == 18) listOf(line("不同", ScreenBounds(4, 7, 40, 28), 0.79f)) else null
        }
        assertNull(rejected.text)
    }

    @Test fun lowConfidenceSymbolsAndUnicodeEmojiAreNotVerifiedOcrText() {
        val low = ContentSeparation.project(pixels(), listOf(line("?", ScreenBounds(4, 4, 20, 20), 0.41f)))
        assertEquals("?", low.text)
        val emoji = ContentSeparation.project(pixels(), listOf(line("👩‍🚀", ScreenBounds(4, 4, 20, 20))))
        assertEquals(MessageKind.EMOJI, emoji.kind)
        assertEquals(ContentQuality.NOT_TEXT, emoji.quality)
        assertNull(emoji.text)
        assertFalse(emoji.tokens.single().verified)
        val native = MessageParser.parse(page(listOf(row(text = null)))).rows.single()
        assertEquals(RowStatus.CONFIRMED, MessageVisualOcr.update(native, emoji).status)
        val colored = ContentSeparation.project(pixels(spots = listOf(ScreenBounds(4, 4, 20, 20))),
            listOf(line("😊", ScreenBounds(4, 4, 20, 20))))
        assertEquals(ContentQuality.NOT_TEXT, colored.quality)
        assertNull(colored.text)
    }

    @Test fun arbitraryNonMessagePresentationsDoNotBlockEffectiveMessages() {
        val dynamic = node("publish_dynamic", ScreenBounds(110, 230, 280, 280), children = emptyList())
        val game = node("game_content", ScreenBounds(110, 330, 280, 380), children = emptyList())
        val label = node("brand_new_title", ScreenBounds(110, 430, 280, 480), "android.widget.TextView", "推荐内容")
        val unknown = node("new_presentation_2026", ScreenBounds(100, 425, 300, 490), children = listOf(label))
        val bare = node("unknown_presentation", ScreenBounds(0, 520, 1000, 580), "android.widget.TextView", "新内容")
        val result = MessageParser.parse(page(listOf(row(text = "甲"), row(220, inner = listOf(dynamic)),
            row(320, inner = listOf(game)), row(420, inner = listOf(unknown)), bare, row(620, text = "乙"))))
        assertEquals(ObservationStatus.COMPLETE, result.status)
        assertTrue(result.structureComplete)
        assertEquals(listOf("甲", "乙"), result.rows.map { it.textProjection })
        assertEquals(listOf(0, 1), result.rows.map { it.rowIndex })
        val clean = MessageParser.parse(page(listOf(row(text = "甲"), row(620, text = "乙"))))
        assertEquals(clean.rows.map { it.visualIdentity }, result.rows.map { it.visualIdentity })

        // A large, clipped, unfamiliar non-message slot (even with a reused media ID)
        // and many such slots must not be mistaken for message evidence.
        val complex = node("new_card", ScreenBounds(0, 200, 1000, 910),
            children = List(70) {
                node("message_image", ScreenBounds(0, 230, 80, 280), "android.widget.ImageView")
            })
        val noisy = MessageParser.parse(page(listOf(row(text = "甲"), complex) +
            List(55) { node("new_widget_$it", ScreenBounds(0, 300, 1000, 350)) } +
            row(620, text = "乙")))
        assertEquals(ObservationStatus.COMPLETE, noisy.status)
        assertEquals(clean.rows.map { it.visualIdentity }, noisy.rows.map { it.visualIdentity })
        assertEquals(listOf("甲", "乙"), noisy.rows.map { it.textProjection })
        assertTrue(noisy.rows.all { it.ocrRegion == null })
        val incomplete = node("new_presentation_2026", ScreenBounds(0, 420, 1000, 490), truncated = true)
        assertFalse(MessageParser.parse(page(listOf(row(), incomplete))).structureComplete)
    }

    @Test fun completeMessageRangeIsNotTruncatedAtFortyEightRows() {
        // A larger valid viewport fixture, not overlapping or clipped fake rows.
        val window = ScreenBounds(0, 0, 1000, 4300)
        val list = ScreenBounds(0, 100, 1000, 4200)
        val rows = List(50) { i -> row(120 + i * 80, text = "消息" + i) }
        val root = node("", window, children = listOf(
            node("chat_toolbar_avatar", ScreenBounds(0, 0, 60, 80), "android.widget.ImageView"),
            node("message_chat_recycler_view", list, "androidx.recyclerview.widget.RecyclerView", children = rows)
        ))
        val sample = page(emptyList()).let {
            it.copy(window = it.window.copy(bounds = window), nodes = root)
        }
        val result = MessageParser.parse(sample)
        assertEquals(ObservationStatus.COMPLETE, result.status)
        assertTrue(result.structureComplete)
        assertEquals((0 until 50).toList(), result.rows.map { it.rowIndex })
        assertEquals((0 until 50).map { "消息" + it }, result.rows.map { it.textProjection })
        assertTrue(result.rows.all { it.structureConfirmed && it.direction == MessageDirection.INCOMING })
        assertEquals(50, result.rows.map { it.visualIdentity }.distinct().size)
    }

    @Test fun textBearingUnicodeLabelsRemainTextWithoutChangingRawGraphemes() {
        val raw = "🆗你好😊🅰️"
        val result = MessageParser.parse(page(listOf(row(text = raw)))).rows.single()
        assertEquals(raw, result.rawText)
        assertEquals(raw, result.tokens.joinToString("") { it.value })
        assertEquals("OK你好A", result.textProjection)
        assertTrue(result.tokens.any { it.kind == TokenKind.EMOJI && it.value == "😊" })
        assertEquals("AB", ContentSeparation.project(pixels(), listOf(
            line("🆎", ScreenBounds(4, 4, 20, 20)))).text)
        val encoded = MessageParser.parse(page(listOf(row(text = "🈶 吗")))).rows.single()
        assertEquals("🈶 吗", encoded.rawText)
        assertEquals("有 吗", encoded.textProjection)
        val mixed = "本🈷️🈚️空😊"
        assertEquals("本月无空", ContentSemantics.text(mixed))
        assertEquals("你好", ContentSemantics.text("你\u200B好"))
        assertEquals("你好", ContentSemantics.text("你\r好"))
        assertEquals("？？？", ContentSemantics.text("？？？"))
        // Unicode presentation facts, not a claim about the OCR model dictionary.
        val textSymbols = "©™✂∑⌘‼"
        assertEquals(textSymbols, ContentSemantics.text(textSymbols))
        assertEquals(textSymbols, MessageParser.parse(page(listOf(row(text = textSymbols)))).rows.single().textProjection)
        assertEquals("©", ContentSemantics.text("©\uFE0E"))
        assertEquals("©", MessageParser.parse(page(listOf(row(text = "©\uFE0E")))).rows.single().textProjection)
        assertEquals("", ContentSemantics.text("©\uFE0F😊👩‍🚀🇨🇳"))
        assertEquals("A", ContentSemantics.text("🅰️"))
        assertEquals("你好", MessageParser.parse(page(listOf(row(text = "你\u200B好")))).rows.single().textProjection)
        assertEquals(listOf(ContentSemantics.Kind.TEXT, ContentSemantics.Kind.TEXT_LABEL,
            ContentSemantics.Kind.TEXT_LABEL, ContentSemantics.Kind.TEXT, ContentSemantics.Kind.EMOJI),
            ContentSemantics.split(mixed).map { it.kind })
        assertEquals("本月无空", MessageParser.parse(page(listOf(row(text = mixed)))).rows.single().textProjection)
        assertEquals("本月无空", ContentSeparation.project(pixels(), listOf(line(mixed,
            ScreenBounds(4, 4, 70, 20), 0.5f))).text)
    }

    @Test fun independentlyVerifiedLeadingAndTrailingGraphicsKeepTheirOrderAndGap() {
        for (leading in listOf(true, false)) {
            val spot = if (leading) ScreenBounds(4, 8, 16, 24) else ScreenBounds(58, 8, 70, 24)
            val calls = mutableListOf<ScreenBounds>()
            val result = ContentSeparation.project(pixels(spots = listOf(spot)),
                listOf(line("你好", ScreenBounds(4, 6, 70, 30)))) { crop ->
                calls += crop
                if (leading && crop.left == 18) listOf(line("你好", ScreenBounds(4, 7, 40, 28), 0.8f))
                else if (!leading && crop.right == 56) listOf(line("你好", ScreenBounds(8, 7, 40, 28), 0.8f))
                else null
            }
            assertEquals(2, calls.size)
            assertEquals("你好", result.text)
            assertEquals("你好", result.tokens.joinToString("") { it.value })
            assertEquals(TokenKind.UNKNOWN, (if (leading) result.tokens.first() else result.tokens.last()).kind)
            assertEquals(ContentQuality.AMBIGUOUS, result.quality)
            assertEquals(ProjectionStatus.PARTIAL, result.status)
        }
    }

    @Test fun isolatedTextCanOmitAnExplicitEdgeEmojiButNotAnUnprovenOcrCharacter() {
        val p = pixels(spots = listOf(ScreenBounds(4, 8, 16, 24)))
        fun project(raw: String) = ContentSeparation.project(p, listOf(line(raw, ScreenBounds(4, 6, 70, 30)))) { crop ->
            if (crop.left == 18) listOf(line("你好", ScreenBounds(4, 7, 40, 28))) else null
        }
        val known = project("😊你好")
        assertEquals("你好", known.text)
        assertEquals("😊你好", known.tokens.joinToString("") { it.value })
        assertNull(project("e你好").text)
        assertEquals("你好", project("你😊好").text)
        var reads = 0
        val explicit = ContentSeparation.project(p,
            listOf(line("你😊好", ScreenBounds(4, 6, 70, 30), 0.1f))) { reads++; null }
        assertEquals("你好", explicit.text)
        assertEquals(0, reads)
        assertEquals(ProjectionStatus.PARTIAL, explicit.status)
        assertEquals("你😊好", explicit.tokens.joinToString("") { it.value })
        assertTrue(explicit.tokens.any { it.kind == TokenKind.EMOJI && !it.verified })
    }

    @Test fun separatedComponentsMustShareOneEdgeBandAndAllBeRepresented() {
        val adjacent = listOf(ScreenBounds(4, 8, 12, 24), ScreenBounds(16, 8, 24, 24))
        var reads = 0
        fun run(spots: List<ScreenBounds>) = ContentSeparation.project(pixels(spots = spots),
            listOf(line("你好", ScreenBounds(4, 6, 70, 30)))) { crop ->
            reads++
            if (crop.left == 26) listOf(line("你好", ScreenBounds(4, 7, 40, 28))) else null
        }
        assertEquals("你好", run(adjacent).text)
        assertEquals(2, reads)
        reads = 0
        assertNull(run(listOf(adjacent.first(), ScreenBounds(35, 8, 43, 24))).text)
        assertEquals(0, reads)
        assertNull(run(listOf(adjacent.first(), ScreenBounds(58, 8, 70, 24))).text)
        assertEquals(0, reads)
    }

    @Test fun regionReadOutsideOriginalLineOrColorRegionCannotCertifyText() {
        val p = pixels(spots = listOf(ScreenBounds(4, 8, 16, 24)))
        val result = ContentSeparation.project(p, listOf(line("你好", ScreenBounds(4, 6, 70, 30)))) { crop ->
            if (crop.left == 18) listOf(line("你好", ScreenBounds(4, 0, 40, 40))) else null
        }
        assertNull(result.text)
        val invalid = ContentSeparation.project(p, listOf(line("A你好", ScreenBounds(4, 6, 70, 30)))) { crop ->
            if (crop.left == 18) listOf(line("你好", ScreenBounds(4, 7, 40, 28)))
            else listOf(line("A", ScreenBounds(0, 0, 4, 4)))
        }
        assertNull(invalid.text)
    }

    @Test fun corroboratedColoredTextUsesIndependentReadsAndKeepsOriginalRawQuality() {
        val p = pixels(spots = listOf(ScreenBounds(4, 8, 16, 24)))
        val result = ContentSeparation.project(p, listOf(line("🅰️你号", ScreenBounds(4, 6, 70, 30)))) { crop ->
            if (crop.left == 18) listOf(line("你好", ScreenBounds(4, 7, 40, 28)))
            else listOf(line("A", ScreenBounds(4, 8, 16, 24)))
        }
        assertEquals("A你好", result.text)
        assertEquals("🅰️你号", result.raw)
        assertEquals(result.raw, result.tokens.joinToString("") { it.value })
        assertEquals(ContentQuality.AMBIGUOUS, result.quality)
        assertEquals(ProjectionStatus.PARTIAL, result.status)
        assertTrue(result.tokens.none { it.verified })
    }

    @Test fun ordinaryOcrTextRetainsEngineOutputAndActualLineConfidence() {
        val box = ScreenBounds(4, 4, 70, 20)
        for (score in listOf(0f, 0.41f, 0.42f, 0.43f, 0.79f)) {
            val result = ContentSeparation.project(pixels(), listOf(line("你好", box, score)))
            assertEquals("你好", result.raw)
            assertEquals("你好", result.text)
            assertEquals(ContentQuality.VERIFIED, result.quality)
            assertEquals(ProjectionStatus.COMPLETE, result.status)
            assertNull(result.evidence.failure)
            assertNull(result.evidence.executionFailure)
            assertEquals(score, result.evidence.projectionConfidence!!, 0f)
            assertEquals(score, result.evidence.lines.single().confidence, 0f)
        }
        val result = ContentSeparation.project(pixels(), listOf(line("你好", box, 0.80f)))
        assertEquals("你好", result.text)
        assertEquals(ContentQuality.VERIFIED, result.quality)
        assertEquals(ProjectionStatus.COMPLETE, result.status)
        assertEquals(0.80f, result.evidence.projectionConfidence!!, 0f)
        assertEquals(listOf(0), result.evidence.includedLineIndices)
        assertTrue(result.evidence.excludedLineIndices.isEmpty())
    }

    @Test fun ordinaryMultilineTextRetainsEachLineAndOriginalScore() {
        val p = pixels(h = 80)
        val result = ContentSeparation.project(p, listOf(
            line("可靠甲", ScreenBounds(4, 3, 70, 18), 0.99f),
            line("错误候选", ScreenBounds(4, 24, 70, 39), 0.50f),
            line("可靠乙", ScreenBounds(4, 47, 70, 62), 0.81f)))
        assertEquals("可靠甲\n错误候选\n可靠乙", result.raw)
        assertEquals(result.raw, result.text)
        assertEquals(ContentQuality.VERIFIED, result.quality)
        assertEquals(ProjectionStatus.COMPLETE, result.status)
        assertEquals(listOf(0, 1, 2), result.evidence.includedLineIndices)
        assertTrue(result.evidence.excludedLineIndices.isEmpty())
        assertEquals(0.50f, result.evidence.projectionConfidence!!, 0f)
        assertEquals(0.50f, result.evidence.lines[1].confidence, 0f)
        assertEquals("错误候选", result.evidence.lines[1].projectedText)
        assertNull(result.evidence.executionFailure)
    }

    @Test fun knownSymbolsAndUnknownCharactersUseOnlySharedClassification() {
        val box = ScreenBounds(4, 4, 70, 20)
        for ((raw, body) in listOf("？？？" to "？？？", "…" to "…", "1️⃣2️⃣" to null, "2️⃣3" to "3",
            "你好\uFFFC" to "你好", "你好\uFFFD" to "你好", "\uE001" to null, "\u0378" to null,
            "[表情/图形未识别]你好" to "[表情/图形未识别]你好",
            "你好[标点/符号待确认]" to "你好[标点/符号待确认]",
            "[图形/符号内容待确认]" to "[图形/符号内容待确认]")) {
            val result = ContentSeparation.project(pixels(), listOf(line(raw, box, 0.99f)))
            assertEquals(raw, result.raw)
            assertEquals(body, result.text)
            assertTrue(result.tokens.filter { it.kind != TokenKind.TEXT }.none { it.verified })
        }
        val native = MessageParser.parse(page(listOf(row(text = "你好\uFFFC")))).rows.single()
        assertEquals("你好", native.textProjection)
        assertEquals(ProjectionStatus.PARTIAL, native.projectionStatus)
        assertEquals("你好\uFFFC", native.tokens.joinToString("") { it.value })
        assertEquals(ContentSemantics.Kind.UNKNOWN, ContentSemantics.split("\uFFFC").single().kind)
        assertEquals(ContentSemantics.Kind.UNKNOWN, ContentSemantics.split("\u0378").single().kind)
        assertEquals(TokenKind.UNKNOWN, native.tokens.last().kind)
        assertEquals(MessageKind.UNKNOWN, ContentSeparation.project(pixels(), emptyList()).kind)
        assertEquals(MessageKind.UNKNOWN, ContentSeparation.project(pixels(), listOf(line("\uE001", box))).kind)
        assertEquals("你好？", ContentSeparation.project(pixels(), listOf(line("你好？", box))).text)
    }

    @Test fun nativeAndOcrProjectionCoverageIsIndependentFromRawQuality() {
        val native = MessageParser.parse(page(listOf(row(text = "😊你好")))).rows.single()
        assertEquals(ContentQuality.VERIFIED, native.quality)
        assertEquals(ProjectionStatus.PARTIAL, native.projectionStatus)
        assertEquals("你好", native.textProjection)
        assertNull(native.projectionConfidence)
        val direct = MessageParser.parse(page(listOf(row(text = "你好")))).rows.single()
        assertEquals(ProjectionStatus.COMPLETE, direct.projectionStatus)
        assertNull(direct.projectionConfidence)
        val ocr = ContentSeparation.project(pixels(), listOf(line("😊你好", ScreenBounds(4, 4, 70, 20), 0.92f)))
        assertEquals(ContentQuality.AMBIGUOUS, ocr.quality)
        assertEquals(ProjectionStatus.PARTIAL, ocr.status)
        assertEquals("你好", ocr.text)
        assertEquals(0.92f, ocr.evidence.projectionConfidence!!, 0f)
        assertEquals(listOf(0), ocr.evidence.includedLineIndices)
        assertTrue(ocr.evidence.excludedLineIndices.isEmpty())
    }

    @Test fun isolatedOrdinaryTextRetainsEngineScoresWithoutConfidenceAdmission() {
        val p = pixels(spots = listOf(ScreenBounds(4, 8, 16, 24)))
        val first = listOf(line("你好", ScreenBounds(4, 6, 70, 30), 0.60f))
        val projection = ContentSeparation.project(p, first) { crop ->
            if (crop.left == 18) listOf(line("你好", ScreenBounds(4, 7, 40, 28), 0.88f)) else null
        }
        assertEquals("你好", projection.text)
        assertEquals(ProjectionStatus.PARTIAL, projection.status)
        assertEquals(ContentQuality.AMBIGUOUS, projection.quality)
        assertEquals(0.60f, projection.evidence.lines.single().confidence, 0f)
        assertEquals(0.88f, projection.evidence.projectionConfidence!!, 0f)
        assertTrue(projection.tokens.none { it.verified })
        val weak = ContentSeparation.project(p, first) { crop ->
            if (crop.left == 18) listOf(line("你好", ScreenBounds(4, 7, 40, 28), 0.79f)) else null
        }
        assertEquals("你好", weak.text)
        assertEquals(0.79f, weak.evidence.projectionConfidence!!, 0f)
        val lowFirst = ContentSeparation.project(p,
            listOf(line("你好", ScreenBounds(4, 6, 70, 30), 0.1f))) { crop ->
            if (crop.left == 18) listOf(line("你好", ScreenBounds(4, 7, 40, 28), 0.35f)) else null
        }
        assertEquals("你好", lowFirst.text)
        assertEquals(0.35f, lowFirst.evidence.projectionConfidence!!, 0f)
        val punctuation = ContentSeparation.project(p,
            listOf(line("？", ScreenBounds(4, 6, 70, 30), 0.1f))) { crop ->
            if (crop.left == 18) listOf(line("？", ScreenBounds(4, 7, 40, 28), 0.35f)) else null
        }
        assertEquals("？", punctuation.text)
    }

    @Test fun independentRegionalCorrectionUsesMinimumOfAllSupportingScores() {
        val p = pixels(spots = listOf(ScreenBounds(4, 8, 16, 24)))
        val result = ContentSeparation.project(p, listOf(line("🅰️你号", ScreenBounds(4, 6, 70, 30), 0.85f))) { crop ->
            if (crop.left == 18) listOf(line("你好", ScreenBounds(4, 7, 40, 28), 0.98f))
            else listOf(line("A", ScreenBounds(4, 8, 16, 24), 0.81f))
        }
        assertEquals("A你好", result.text)
        assertEquals("🅰️你号", result.raw)
        assertEquals(0.81f, result.evidence.projectionConfidence!!, 0f)
        assertEquals(ProjectionStatus.PARTIAL, result.status)
        assertEquals(ContentQuality.AMBIGUOUS, result.quality)
    }

    @Test fun noTextAndContentUncertaintyRemainDistinctFromRegionalExecutionFailure() {
        val p = pixels(spots = listOf(ScreenBounds(4, 8, 16, 24)))
        val raw = listOf(line("你好", ScreenBounds(4, 6, 70, 30)))
        val empty = ContentSeparation.project(p, emptyList())
        assertEquals(OcrFailure.NO_TEXT, empty.evidence.failure)
        assertNull(empty.evidence.executionFailure)
        val ambiguous = ContentSeparation.project(p, raw) { null }
        assertEquals(OcrFailure.AMBIGUOUS, ambiguous.evidence.failure)
        assertNull(ambiguous.evidence.executionFailure)
        val broken = ContentSeparation.project(p, raw) { throw IllegalStateException("plugin failed") }
        assertEquals(OcrFailure.RECOGNITION_FAILED, broken.evidence.executionFailure)
        assertEquals("你好", broken.raw)
        assertNull(broken.text)
        val partial = ContentSeparation.project(p, raw) { crop ->
            if (crop.left == 18) listOf(line("你好", ScreenBounds(4, 7, 40, 28)))
            else throw IllegalStateException("second read failed")
        }
        assertEquals("你好", partial.text)
        assertEquals(ProjectionStatus.PARTIAL, partial.status)
        assertEquals(OcrFailure.RECOGNITION_FAILED, partial.evidence.executionFailure)
        assertEquals(ContentQuality.AMBIGUOUS, partial.quality)
    }

    @Test fun structuralObservationSurvivesContentUncertaintyButNotUnknownRowOwnership() {
        val native = MessageParser.parse(page(listOf(row(text = null), row(220, text = "你好"))))
        assertTrue(native.structureComplete)
        assertEquals(native.rows, native.structurallyProvenSuffix)
        assertEquals(listOf(0), MessageVisualOcr.recognitionCandidates(native).map { it.rowIndex })
        val candidate = native.rows.first()
        val result = ContentSeparation.project(pixels(), emptyList())
        val unresolved = MessageVisualOcr.update(candidate, result)
        assertTrue(unresolved.structureConfirmed)
        assertEquals(RowStatus.UNRESOLVED, unresolved.status)
        assertNull(unresolved.textProjection)
        val observation = MessageObservation(native.id, true, ObservationStatus.PARTIAL,
            native.listBounds, listOf(unresolved, native.rows.last()), OcrBatchStatus.COMPLETE)
        assertTrue(observation.structureComplete)
        assertEquals(observation.rows, observation.structurallyProvenSuffix)
        val partial = ContentSeparation.project(pixels(), listOf(
            line("😊你好", ScreenBounds(4, 4, 70, 20), 0.50f)))
        val resolved = MessageVisualOcr.update(candidate, partial)
        assertEquals(RowStatus.CONFIRMED, resolved.status)
        assertEquals(ProjectionStatus.PARTIAL, resolved.projectionStatus)
        assertEquals("你好", resolved.textProjection)
        val bad = MessageParser.parse(page(listOf(row(marks = listOf("message_iv_avatar_container",
            "message_layout_avatarcontainer")))))
        assertFalse(bad.structureComplete)
        assertTrue(bad.structurallyProvenSuffix.isEmpty())
        val mixed = MessageParser.parse(page(listOf(
            row(text = null), row(220, marks = emptyList()), row(320, text = null),
            row(420, marks = emptyList()), row(520, text = null), row(620))))
        assertEquals(6, mixed.rows.size)
        assertEquals(listOf(0, 2, 4), mixed.rows.filter { it.status == RowStatus.OCR_REQUIRED }.map { it.rowIndex })
        assertEquals(listOf(4, 5), mixed.structurallyProvenSuffix.map { it.rowIndex })
        assertEquals(listOf(4), MessageVisualOcr.recognitionCandidates(mixed).map { it.rowIndex })
        val nativeSuffix = MessageParser.parse(page(listOf(
            row(text = null), row(220, marks = emptyList()), row(320))))
        assertEquals(listOf(2), nativeSuffix.structurallyProvenSuffix.map { it.rowIndex })
        assertTrue(MessageVisualOcr.recognitionCandidates(nativeSuffix).isEmpty())
        val unprovenTail = MessageParser.parse(page(listOf(row(text = null), row(850))))
        assertFalse(unprovenTail.structureComplete)
        assertTrue(unprovenTail.structurallyProvenSuffix.isEmpty())
        assertTrue(MessageVisualOcr.recognitionCandidates(unprovenTail).isEmpty())
        assertFalse(MessageParser.parse(page(listOf(row(850)))).structureComplete)
        assertFalse(MessageObservation(native.id, true, ObservationStatus.STALE, native.listBounds,
            native.rows, OcrBatchStatus.STALE).structureComplete)
    }


    @Test fun highlightedFlatAndGradientSurfacesExcludeMeasuredDarkAndLightAntialiasing() {
        for (gradient in listOf(false, true)) for (ink in listOf(0, 255)) {
            val w = 80; val h = 40
            val values = IntArray(w * h) { i ->
                val x = i % w; val y = i / w
                val change = if (gradient) x * 40 / (w - 1) else 0
                val bg = intArrayOf(25 + change, 120 + change, 205 + change)
                val coverage = when {
                    x in 12..27 && y in 12..24 -> 4
                    x in 10..29 && y in 10..26 -> 1
                    else -> 0
                }
                val channels = bg.map { (it * (4 - coverage) + ink * coverage + 2) / 4 }
                0xff000000.toInt() or (channels[0] shl 16) or (channels[1] shl 8) or channels[2]
            }
            val p = ContentSeparation.Pixels(w, h, values)
            val detected = ContentSeparation.detect(p)
            assertFalse(detected.ambiguous)
            assertTrue(detected.regions.isEmpty())
            val read = listOf(line("你好", ScreenBounds(4, 4, 70, 30)))
            var calls = 0
            val result = ContentSeparation.project(p, read) { calls++; null }
            assertEquals("你好", result.text)
            assertEquals(ContentQuality.VERIFIED, result.quality)
            assertEquals(0, calls)
        }
    }

    @Test fun highlightSurfaceDoesNotHideIndependentColoredGraphicOrUnprovenPatch() {
        val w = 80; val h = 40
        val values = IntArray(w * h) { i ->
            val x = i % w; val change = x * 30 / (w - 1)
            0xff000000.toInt() or ((20 + change) shl 16) or ((120 + change) shl 8) or (210 + change)
        }
        for (y in 8..23) for (x in 4..15) values[y * w + x] = 0xffff9900.toInt()
        val p = ContentSeparation.Pixels(w, h, values)
        assertEquals(listOf(ScreenBounds(4, 8, 16, 24)), ContentSeparation.detect(p).regions)
        assertFalse(ContentSeparation.detect(p).ambiguous)
        val semantic = ContentSeparation.project(p, listOf(line("有吗", ScreenBounds(4, 6, 70, 30)))) { crop ->
            if (crop.left == 18) listOf(line("吗", ScreenBounds(4, 7, 40, 28)))
            else listOf(line("有", ScreenBounds(4, 8, 16, 24)))
        }
        assertEquals("有吗", semantic.text)
        assertEquals("有吗", semantic.raw)
        // An interior patch inconsistent with the measured surface is not silently masked.
        val patch = IntArray(w * h) { 0xff1a9ef0.toInt() }
        for (y in 6..33) for (x in 8..71) patch[y * w + x] = 0xfff9cb30.toInt()
        val unproven = ContentSeparation.Pixels(w, h, patch)
        assertTrue(ContentSeparation.detect(unproven).ambiguous ||
            ContentSeparation.detect(unproven).regions.isNotEmpty())
        assertNull(ContentSeparation.project(unproven, listOf(line("你好", ScreenBounds(4, 4, 74, 35)))).text)
    }

    @Test fun coloredWordsArePreservedByExactIndependentCompositionAtEitherEdge() {
        for (leading in listOf(true, false)) for (score in listOf(0.60f, 0.95f)) {
            val spot = if (leading) ScreenBounds(4, 8, 16, 24) else ScreenBounds(58, 8, 70, 24)
            val raw = if (leading) "有 吗" else "吗 有"
            val p = pixels(spots = listOf(spot))
            val calls = mutableListOf<ScreenBounds>()
            val result = ContentSeparation.project(p, listOf(line(raw, ScreenBounds(4, 6, 70, 30), score))) { crop ->
                calls += crop
                if (leading && crop.left == 18) listOf(line("吗", ScreenBounds(4, 7, 40, 28), 0.92f))
                else if (!leading && crop.right == 56) listOf(line("吗", ScreenBounds(8, 7, 40, 28), 0.92f))
                else if (leading) listOf(line("有", ScreenBounds(4, 8, 16, 24), 0.91f))
                else listOf(line("有", ScreenBounds(2, 8, 14, 24), 0.91f))
            }
            assertEquals(raw, result.raw)
            assertEquals(raw, result.text)
            assertEquals(0.91f, result.evidence.projectionConfidence!!, 0f)
            assertEquals(ContentQuality.AMBIGUOUS, result.quality)
            assertEquals(ProjectionStatus.PARTIAL, result.status)
            assertEquals(2, calls.size)
        }
    }

    @Test fun coloredTextConflictOrMissingEvidenceCannotDeleteOrDuplicateOriginalWords() {
        val p = pixels(spots = listOf(ScreenBounds(4, 8, 16, 24)))
        fun read(plain: String, colored: String?, confidence: Float = 0.95f) =
            ContentSeparation.project(p, listOf(line("有吗", ScreenBounds(4, 6, 70, 30)))) { crop ->
                if (crop.left == 18) listOf(line(plain, ScreenBounds(4, 7, 40, 28)))
                else colored?.let { listOf(line(it, ScreenBounds(4, 8, 16, 24), confidence)) }
            }
        assertEquals("有吗", read("吗", "有").text)
        assertNull(read("吗", null).text)
        assertNull(read("吗", "无").text)
        assertNull(read("吗", "有", 0.79f).text)
        assertNull(read("有吗", "有").text)
        assertNull(read("吗", "口").text)
        assertNull(read("呢", "有").text)
        assertEquals("有吗", read("吗", "无").raw)
        val encoded = ContentSeparation.project(p, listOf(line("🈶吗", ScreenBounds(4, 6, 70, 30)))) { crop ->
            if (crop.left == 18) listOf(line("吗", ScreenBounds(4, 7, 40, 28)))
            else listOf(line("😂", ScreenBounds(4, 8, 16, 24)))
        }
        assertNull(encoded.text)
        assertEquals("🈶吗", encoded.raw)
        val corroborated = ContentSeparation.project(p, listOf(line("🈶 吗", ScreenBounds(4, 6, 70, 30)))) { crop ->
            if (crop.left == 18) listOf(line("吗", ScreenBounds(4, 7, 40, 28)))
            else listOf(line("有", ScreenBounds(4, 8, 16, 24)))
        }
        assertEquals("🈶 吗", corroborated.raw)
        assertEquals("有 吗", corroborated.text)
    }

    @Test fun edgeCharacterRemovalRequiresPositiveNontextEvidenceAndFullGraphicCoverage() {
        for (leading in listOf(true, false)) {
            val p = pixels(spots = listOf(if (leading) ScreenBounds(4, 8, 16, 24) else ScreenBounds(58, 8, 70, 24)))
            val raw = if (leading) "口你好" else "你好口"
            fun run(label: String?, full: Boolean = true) = ContentSeparation.project(p,
                listOf(line(raw, ScreenBounds(4, 6, 70, 30)))) { crop ->
                if (leading && crop.left == 18) listOf(line("你好", ScreenBounds(4, 7, 40, 28)))
                else if (!leading && crop.right == 56) listOf(line("你好", ScreenBounds(8, 7, 40, 28)))
                else label?.let {
                    listOf(line(it, if (leading) {
                        if (full) ScreenBounds(4, 8, 16, 24) else ScreenBounds(4, 8, 8, 12)
                    } else {
                        if (full) ScreenBounds(2, 8, 14, 24) else ScreenBounds(2, 8, 6, 12)
                    }, 0.96f))
                }
            }
            val corrected = run("😂")
            assertEquals("你好", corrected.text)
            assertEquals(raw, corrected.raw)
            assertEquals(ContentQuality.AMBIGUOUS, corrected.quality)
            assertEquals(ProjectionStatus.PARTIAL, corrected.status)
            assertTrue(corrected.tokens.none { it.verified })
            assertNull(run(null).text)
            assertNull(run("😂", false).text)
            assertNull(run("？").text)
        }
    }

    @Test fun imageStatusColorsRequirePositiveConsistentEvidence() {
        fun pixels(rgb: Int) = IntArray(100) { rgb }
        assertEquals(MessageParser.ImageStatus.SUCCESS, MessageVisualOcr.classifyImageStatus(pixels(0x00e89020), false))
        assertEquals(MessageParser.ImageStatus.SUCCESS, MessageVisualOcr.classifyImageStatus(pixels(0x0020ba40), false))
        assertEquals(MessageParser.ImageStatus.FAILED, MessageVisualOcr.classifyImageStatus(pixels(0x00e02080), true))
        assertEquals(MessageParser.ImageStatus.UNKNOWN, MessageVisualOcr.classifyImageStatus(pixels(0x00e89020), true))
        assertEquals(MessageParser.ImageStatus.UNKNOWN, MessageVisualOcr.classifyImageStatus(pixels(0x00808080), false))
        assertEquals(MessageParser.ImageStatus.UNKNOWN, MessageVisualOcr.classifyImageStatus(
            IntArray(100) { if (it < 50) 0x00e89020 else 0x00e02080 }, false))
    }

}
