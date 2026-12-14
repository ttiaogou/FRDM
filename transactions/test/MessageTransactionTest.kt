package com.freedom.transactions.message

import com.freedom.accessibility.api.*
import com.freedom.ai.api.AiMessage
import com.freedom.ai.api.AiReplyGenerator
import com.freedom.ai.api.AiRole
import com.freedom.ai.api.AiResult
import com.freedom.ai.api.AiMetadata
import com.freedom.ai.api.AiProvider
import com.freedom.input.api.TextInput
import com.freedom.ocr.OcrRecognition
import com.freedom.runtime.control.PublicRuntimeImpl
import java.util.concurrent.atomic.AtomicReference
import com.freedom.conversation.api.*
import com.freedom.message.api.MessageParser
import com.freedom.message.api.ProjectionStatus
import com.freedom.runtime.api.*
import com.freedom.transactions.conversation.ImageAlbumPage
import org.junit.Assert.*
import org.junit.Test

class MessageTransactionTest {
    private fun row(id: String?, text: String, index: Int, direction: Direction = Direction.OUTGOING,
                    quality: Quality = Quality.VERIFIED, kind: Kind = Kind.TEXT,
                    revision: String = messageHash(text)) =
        MessageEvidence("batch", index, "visual-$index", revision, id, direction, "same-root",
            kind, quality, text, text, 1000L)
    private fun baseline(vararg rows: MessageEvidence) = SendBaseline(rows.map {
        BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision)
    })

    @Test fun sendConfirmationRequiresNewStableOutgoingAfterExactTail() {
        val a = row("a", "你好", 0, Direction.INCOMING)
        val b = row("b", "回复", 1)
        val sent = row("c", "回复", 2)
        assertSame(sent, newOutgoing(baseline(a, b), listOf(a, b, sent), messageHash("回复")))
        assertSame(sent, newOutgoing(baseline(a, b), listOf(b, sent), messageHash("回复")))
        assertNull(newOutgoing(baseline(a, b), listOf(a, b), messageHash("回复")))
        assertNull(newOutgoing(baseline(a, b), listOf(sent), messageHash("回复")))
        val x = row("x", "新来信", 2, Direction.INCOMING)
        val reply = row("c", "回复", 3)
        val y = row("y", "秒回", 4, Direction.INCOMING)
        assertSame(reply, newOutgoing(baseline(a, b), listOf(a, b, x, reply, y), messageHash("回复")))
        assertSame(reply, newOutgoing(baseline(a, b), listOf(b, x, reply, y), messageHash("回复")))
        assertSame(sent, newOutgoing(baseline(a, b), listOf(a, b, sent, y), messageHash("回复")))
        assertNull(newOutgoing(baseline(a, b), listOf(b, x, reply, row("z", "外部发送", 5)), messageHash("回复")))
        assertNull(newOutgoing(baseline(a, b), listOf(b, x, reply, a), messageHash("回复")))
        assertNull(newOutgoing(baseline(a, b), listOf(x, reply), messageHash("回复")))
        assertNull(newOutgoing(baseline(), listOf(sent, y), messageHash("回复")))
        val lowScore = MessageEvidence("batch", 2, "visual-2", messageHash("回复"), "c",
            Direction.OUTGOING, "same-root", Kind.TEXT, Quality.VERIFIED, "回复", "回复", 1000L,
            null, ProjectionCoverage.COMPLETE, 0.50f)
        assertNull(newOutgoing(baseline(a, b), listOf(a, b, lowScore), messageHash("回复")))
    }

    @Test fun unrelatedNativeIncomingCorrectionDoesNotInvalidateTheNecessarySendBoundary() {
        fun chat(vararg contents: Pair<String, Boolean>): PageSnapshot {
            val rows = contents.mapIndexed { i, (text, incoming) ->
                val y = 120 + i * 100
                val box = ScreenBounds(0, y, 1000, y + 80)
                val body = node("message_tv_layouttextview", ScreenBounds(110, y + 10, 280, y + 60),
                    "android.widget.TextView", label = text)
                val payload = node("message_layout_messagecontainer", ScreenBounds(100, y + 5, 290, y + 70),
                    "android.widget.RelativeLayout", listOf(body))
                val content = node("message_content_layout", box, "android.widget.RelativeLayout", listOf(payload))
                val avatar = node(if (incoming) "message_iv_avatar_container" else "message_layout_avatarcontainer",
                    ScreenBounds(10, y + 5, 70, y + 65), "android.widget.RelativeLayout")
                node("message_root", box, "android.widget.RelativeLayout", listOf(content, avatar))
            }
            val list = node("message_chat_recycler_view", ScreenBounds(0, 100, 1000, 900),
                "androidx.recyclerview.widget.RecyclerView", rows)
            val toolbar = node("chat_toolbar_avatar", ScreenBounds(0, 0, 60, 80), "android.widget.ImageView")
            return page(listOf(toolbar, list))
        }
        val old = MessageParser.parse(chat("前锚" to false, "旧历史" to true, "本批目标" to true))
        val corrected = MessageParser.parse(chat("前锚" to false, "历史修订" to true, "本批目标" to true,
            "新来信" to true))
        val target = setOf(old.rows.last().rowIndex)
        assertTrue(sendBoundaryCurrent(old, corrected, target, false))
        assertFalse(sendBoundaryCurrent(old, corrected, setOf(old.rows[1].rowIndex), false))
        assertFalse(sendBoundaryCurrent(old, MessageParser.parse(chat("外部变化" to false,
            "历史修订" to true, "本批目标" to true)), target, false))
        assertFalse(sendBoundaryCurrent(old, MessageParser.parse(chat("前锚" to false,
            "历史修订" to true, "目标修订" to true)), target, false))
        assertFalse(sendBoundaryCurrent(old, MessageParser.parse(chat("前锚" to false,
            "历史修订" to true, "本批目标" to true, "竞争发送" to false)), target, false))
        val a = row("a", "前锚", 0)
        val b = row("b", "旧历史", 1, Direction.INCOMING)
        val c = row("c", "本批目标", 2, Direction.INCOMING)
        val changed = row("b", "历史修订", 1, Direction.INCOMING)
        val sent = row("sent", "回", 3)
        // Receipt comparison consumes the data owner's already admitted stable IDs.
        val saved = baseline(a, b, c)
        assertSame(sent, newOutgoing(saved, listOf(a, changed, c, sent), messageHash("回")))
        assertNull(newOutgoing(saved, listOf(a, row("different", "历史修订", 1, Direction.INCOMING), c, sent),
            messageHash("回")))
        assertNull(newOutgoing(saved, listOf(a, changed, row("c", "目标修订", 2, Direction.INCOMING), sent),
            messageHash("回")))
        assertNull(newOutgoing(saved, listOf(a, row("b", "历史修订", 1), c, sent), messageHash("回")))
    }

    @Test fun verifiedOcrWrapOnlyJoinsIndependentCompleteLines() {
        fun line(i: Int, value: String, status: ProjectionStatus = ProjectionStatus.COMPLETE) =
            com.freedom.message.api.OcrLineEvidence(i, ScreenBounds(0, i * 20, 100, i * 20 + 18), 0.95f,
                emptyList(), status, emptyList(), value, 0.95f)
        val raw = "今天晚上\n有时间吗"
        val lines = listOf(line(0, "今天晚上"), line(1, "有时间吗"))
        val proof = com.freedom.message.api.MessageOcrEvidence(lines, emptyList(), null)
        val joined = checkNotNull(verifiedWrappedText(raw, raw, proof))
        assertEquals("今天晚上有时间吗", joined)
        assertNull(verifiedWrappedText(raw, raw, null))
        assertNull(verifiedWrappedText(raw, "今天晚上", proof))
        val bad = com.freedom.message.api.MessageOcrEvidence(listOf(lines[0], line(1, "有时间吗", ProjectionStatus.PARTIAL)), emptyList(), null)
        assertNull(verifiedWrappedText(raw, raw, bad))
        val a = row("a", "前文", 0)
        val sent = row("new", raw, 1)
        assertNull(newOutgoing(baseline(a), listOf(a, sent), messageHash(joined)))
        assertSame(sent, newOutgoing(baseline(a), listOf(a, sent), messageHash(joined), mapOf(1 to joined)))
        assertNull(newOutgoing(baseline(a), listOf(a, sent), messageHash("今天晚上 有时间吗"), mapOf(1 to joined)))
        assertNull(newOutgoing(baseline(a), listOf(a, row("new", raw, 1, quality = Quality.PARTIAL)), messageHash(joined), mapOf(1 to joined)))
        assertNull(newOutgoing(baseline(a), listOf(a, row("a", raw, 1)), messageHash(joined), mapOf(1 to joined)))
    }

    @Test fun sameTextIsNotConfirmationWithoutStableIdentityAndExactRevision() {
        val a = row("a", "前文", 0)
        val original = baseline(a)
        assertNull(newOutgoing(original, listOf(a, row(null, "回复", 1)), messageHash("回复")))
        assertNull(newOutgoing(original, listOf(a, row("a", "回复", 1)), messageHash("回复")))
        assertNull(newOutgoing(original, listOf(row("a", "变更", 0), row("new", "回复", 1)), messageHash("回复")))
        assertNull(newOutgoing(original, listOf(a, row("new", "回复", 1), row("later", "回复", 2)), messageHash("回复")))
    }

    @Test fun unverifiedIncomingMediaAndWrongTextCannotConfirmSend() {
        val a = row("a", "前文", 0)
        val original = baseline(a)
        val cases = listOf(row("new", "回复", 1, Direction.INCOMING),
            row("new", "回复", 1, quality = Quality.PARTIAL), row("new", "回复", 1, kind = Kind.IMAGE),
            row("new", "别的", 1))
        cases.forEach { assertNull(newOutgoing(original, listOf(a, it), messageHash("回复"))) }
        assertNotNull(newOutgoing(baseline(), listOf(row("new", "👋", 0, kind = Kind.EMOJI)), messageHash("👋")))
    }

    private val window = ScreenBounds(0, 0, 1000, 1000)
    private val editor = ScreenBounds(10, 910, 800, 980)
    private val button = ScreenBounds(820, 910, 990, 980)
    private fun node(id: String, bounds: ScreenBounds, type: String, children: List<NodeSnapshot> = emptyList(),
                     label: String? = null, clickable: Boolean = false, editable: Boolean = false,
                     enabled: Boolean = true, password: Boolean = false) =
        NodeSnapshot(type, "com.immomo.momo:id/$id", label, null, bounds, true, clickable, children,
            false, editable, enabled, password)
    private fun composer(children: List<NodeSnapshot>) = node("editor_layout", ScreenBounds(0, 900, 1000, 1000),
        "android.widget.LinearLayout", children)
    private fun page(children: List<NodeSnapshot>) = PageSnapshot(1, RuntimeGeneration(1), 1, 1,
        WindowSnapshot(1, "com.immomo.momo", 1, window, true, true), 1000,
        node("root", window, "android.widget.FrameLayout", children), 1)
    private fun input(password: Boolean = false) = node("message_ed_msgeditor", editor,
        "android.widget.EditText", editable = true, password = password)
    private fun send(label: String? = null, enabled: Boolean = true, bounds: ScreenBounds = button) =
        node("message_btn_sendtext", bounds, "android.widget.Button", label = label, clickable = true, enabled = enabled)

    // Record actual child indices and field coverage as the platform snapshot does.
    private fun fieldSample(
        page: PageSnapshot,
        omittedId: String,
        unknownId: String? = null,
        missingChildId: String? = null,
        classCut: String? = null
    ): PageSnapshot {
        fun sampled(node: NodeSnapshot, index: Int): NodeSnapshot {
            val id = node.viewId?.substringAfterLast('/')
            val clipped = id == omittedId
            val classOmitted = classCut != null && id == classCut
            val missing = id == missingChildId
            val children = node.children.mapIndexed { childIndex, child -> sampled(child, childIndex) }
            val field = if (node.editable || node.password) NodeSnapshot.FieldRead.SUPPRESSED
                else NodeSnapshot.FieldRead.COMPLETE
            val gaps = if (missing) listOf(NodeSnapshot.ChildGap(
                children.size, children.size + 1, ReadRejection.NODE_UNAVAILABLE
            )) else emptyList()
            return NodeSnapshot(node.className, node.viewId, node.text, node.contentDescription,
                node.bounds, node.visibleToUser, node.clickable, children,
                clipped || classOmitted || missing || children.any { it.truncated },
                editable = node.editable, enabled = node.enabled, password = node.password,
                scrollable = node.scrollable, canScrollForward = node.canScrollForward,
                canScrollBackward = node.canScrollBackward,
                originalChildCount = children.size + if (missing) 1 else 0,
                indexInParent = index, classNameRead = if (classOmitted) NodeSnapshot.FieldRead.TRUNCATED
                    else NodeSnapshot.FieldRead.COMPLETE,
                viewIdRead = if (id == unknownId) NodeSnapshot.FieldRead.UNKNOWN else NodeSnapshot.FieldRead.COMPLETE,
                textRead = if (clipped) NodeSnapshot.FieldRead.TRUNCATED else field,
                contentDescriptionRead = field, childGaps = gaps)
        }
        return page.copy(nodes = sampled(page.nodes, -1), partialReason = ReadRejection.BUDGET_FIELD,
            windowRevisionAfterCapture = page.windowRevision, windowRevisionAtDeliveryCheck = page.windowRevision)
    }

    @Test fun generationUsesCurrentAuthorizationNotCurrentConversationPage() {
        val initial = page(listOf(composer(listOf(input(), send()))))
        val source = object : AccessibilityClient {
            @Volatile var state = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
                AccessibilityTarget(initial.window.packageName), 1, 1, true, 1)
            @Volatile var unavailable = false
            @Volatile var shown = initial.nodes

            override fun status() = state
            override fun subscribe(observer: AccessibilityObserver): AccessibilityReadResult<AutoCloseable> =
                AccessibilityReadResult.Success(AutoCloseable {})
            override fun eventStats(): AccessibilityReadResult<EventDeliveryStats> = error("not used")
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> =
                if (unavailable) AccessibilityReadResult.Rejected(ReadRejection.NOT_TARGET)
                else AccessibilityReadResult.Success(initial.window)
            override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                                      onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> =
                AccessibilityReadResult.Success(shown)
            override fun validateActionWindow(expected: WindowSnapshot, area: ScreenBounds,
                includeText: Boolean?): AccessibilityReadResult<NodeSnapshot?> =
                error("generation must not write")
        }
        fun <T> unused(type: Class<T>): T = type.cast(java.lang.reflect.Proxy.newProxyInstance(
            type.classLoader, arrayOf(type)
        ) { _, method, _ -> error("Unexpected dependency access: " + method.name) })
        PublicRuntimeImpl(source).use { runtime ->
            val pageSeen = AtomicReference<PageSnapshot?>()
            val admitted = AtomicReference<OperationLease?>()
            val root = object : RuntimeBusiness {
                override val id = "generation-root"
                override fun admissionRejection(page: PageSnapshot): String? = null
                override fun execute(lease: OperationLease): Long? {
                    admitted.compareAndSet(null, lease)
                    return null
                }
                override fun onPage(snapshot: PageSnapshot) { pageSeen.set(snapshot) }
            }
            // Script only the transaction's refresh results; real runtime owns authorization.
            val reads = java.util.ArrayDeque<AccessibilityReadResult<PageSnapshot>>()
            val samplingWaits = mutableListOf<Long>()
            val facts = mutableListOf<MessageFact>()
            var frameTesting = false
            val scriptedRuntime = object : PublicRuntime by runtime {
                override fun requestPage(authorization: OperationAuthorization, demand: PageDemand): AccessibilityReadResult<PageSnapshot> = reads.removeFirst()
            }
            val target = object : MessageTarget {
                override val scope = ConversationScope("momo", "peer")
                override fun matches(page: PageSnapshot): Boolean = error("generation must not check a page")
                override fun prove(page: PageSnapshot): ConversationProof? {
                    check(frameTesting) { "generation must not read a page" }
                    return when (page.version) {
                        10001L -> null
                        10002L -> ConversationProof(scope, true, false)
                        else -> ConversationProof(scope, true, true)
                    }
                }
            }
            val transaction = MessageTransactionImpl(
                scriptedRuntime, runtime, TextInput(runtime), AiReplyGenerator { error("not used") },
                unused(ConversationReplies::class.java), unused(OcrRecognition::class.java), target,
                samplingPause = { delay ->
                    assertTrue(delay in 500L..700L)
                    samplingWaits += delay
                }, observe = { fact -> facts.add(fact) }
            )
            assertTrue(runtime.register(root))
            runtime.start()
            val deadline = System.nanoTime() + 5_000_000_000L
            while ((pageSeen.get() == null || admitted.get() == null) && System.nanoTime() < deadline)
                Thread.sleep(10)
            val auth = checkNotNull(runtime.authorizeChild(checkNotNull(admitted.get()),
                checkNotNull(pageSeen.get()).version, transaction) { _, _ -> })
            val before = (runtime.requestPage(auth, PageDemand.Independent()) as AccessibilityReadResult.Success).value
            val request = transaction.generationRequest(auth, "task", listOf(AiMessage(AiRole.USER, "stored text")), setOf(0))
            assertTrue(request.isCurrent())
            assertEquals("stored text", request.messages.single().text)
            assertEquals(setOf(0), request.replyTargetIndices)
            assertEquals(auth.diagnosticWaitScope, request.diagnosticScope?.invoke())

            // A changed page or a temporarily absent target invalidates UI evidence,
            // not the still-owned generation request.
            source.shown = page(emptyList()).nodes
            source.state = source.state.copy(windowRevision = 2)
            runtime.requestPage(auth, PageDemand.Independent())
            assertFalse(runtime.isPageCurrent(auth, before))
            assertTrue(runtime.isCurrent(auth))
            assertTrue(request.isCurrent())
            source.unavailable = true
            source.state = source.state.copy(windowRevision = 3)
            runtime.requestPage(auth, PageDemand.Independent())
            assertTrue(runtime.isCurrent(auth))
            assertTrue(request.isCurrent())

            // Exercise the actual private frame loop, without weakening the public
            // worker entry or inventing Android screenshot/OCR behavior in this JVM test.
            frameTesting = true
            val frame = MessageTransactionImpl::class.java.declaredMethods.single {
                it.name == "frame" && it.parameterCount == 9
            }.apply { isAccessible = true }
            fun beforeInput() = frame.invoke(transaction, auth, "task", "BEFORE_INPUT",
                null, null, false, null, null, null)
            reads.add(AccessibilityReadResult.Rejected(ReadRejection.NOT_TARGET))
            reads.add(AccessibilityReadResult.Success(before.copy(version = 10001L)))
            reads.add(AccessibilityReadResult.Success(before.copy(version = 10002L)))
            assertNull(beforeInput())
            assertTrue(reads.isEmpty())
            assertEquals(listOf("FRAME_READ_NOT_TARGET", "FRAME_TARGET_UNPROVEN", "FRAME_NOT_LATEST"),
                facts.map { it.reason })
            assertEquals(listOf(1, 2, 3), facts.map { it.frameAttempt })
            assertEquals(listOf(null, 10001L, 10002L), facts.map { it.pageVersion })
            assertEquals(2, samplingWaits.size)
            assertTrue(facts.all { it.outcome == null && it.framePhase == "BEFORE_INPUT" &&
                it.taskDigest == messageHash("task") && it.transactionId == messageHash(auth.token) })

            // The same genuine old page object is now stale; target proof alone cannot
            // make it current. No parser, data owner or input dependency may be entered.
            facts.clear()
            repeat(3) { reads.add(AccessibilityReadResult.Success(before)) }
            assertNull(beforeInput())
            assertTrue(reads.isEmpty())
            assertEquals(List(3) { "FRAME_STALE_BEFORE_PARSE" }, facts.map { it.reason })
            assertEquals(listOf(1, 2, 3), facts.map { it.frameAttempt })
            assertEquals(4, samplingWaits.size)

            // Actual stop/revocation invalidates the original authorization and stops
            // the real frame loop before it requests another platform read.
            runtime.stop()
            assertFalse(request.isCurrent())
            assertFalse(runtime.isPageCurrent(auth, before))
            facts.clear()
            assertNull(beforeInput())
            assertTrue(reads.isEmpty())
            assertEquals(listOf("FRAME_AUTH_NOT_CURRENT"), facts.map { it.reason })
            assertEquals(listOf(1), facts.map { it.frameAttempt })
            assertEquals(4, samplingWaits.size)
        }
    }

    @Test fun originalDraftResumesThroughActualWorkerAndParentReceiptAfterRestart() {
        verifyOriginalDraftRecovery(includeHistory = true)
        verifyOriginalDraftRecovery(includeHistory = false)
    }

    @Test fun generatedDraftSurvivesDecorationChangesWithoutRepeatedModelClaimOrAlignment() {
        verifyOriginalDraftRecovery(includeHistory = true, generateFirst = true)
        verifyOriginalDraftRecovery(includeHistory = false, generateFirst = true)
        verifyOriginalDraftRecovery(includeHistory = true, generateFirst = true, deferGenerated = true)
        verifyOriginalDraftRecovery(includeHistory = false, generateFirst = true, deferGenerated = true)
        verifyOriginalDraftRecovery(includeHistory = true, generateFirst = true, reportFacts = false)
        verifyOriginalDraftRecovery(includeHistory = true, generateFirst = true, reportFacts = false, reportUi = true)
        verifyOriginalDraftRecovery(includeHistory = true, generateFirst = true, reportUi = true)
    }

    @Test fun actualMessageWorkerUsesStablePartialComposerThroughInputAndIndependentReceipt() {
        val rootDigest = "a".repeat(64)
        val leafDigest = "b".repeat(64)
        fun fact(outcome: MessageOutcome?, reason: String) = MessageFact(
            outcome, reason, rootDigest, 7, leafDigest,
            "private-messages/7/$rootDigest/$leafDigest"
        )
        val frameEvidence = listOf("FRAME_READY", "FRAME_REUSED", "FRAME_MESSAGES_REUSED",
            "FRAME_MESSAGES_ALIGNED", "OCR_REUSED", "OCR_REUSED_PARTIAL")
        assertTrue(frameEvidence.all { fact(null, it).normalProgressEvidence })
        assertFalse(fact(null, "FRAME_STALE_AFTER_ALIGN").normalProgressEvidence)
        assertTrue(fact(MessageOutcome.SENT, "SEND_CONFIRMED").normalProgressEvidence)
        assertTrue(fact(MessageOutcome.ALREADY_COMPLETED, "DURABLE_COMPLETION").normalProgressEvidence)
        assertFalse(fact(MessageOutcome.SEND_UNKNOWN, "SEND_NOT_CONFIRMED").normalProgressEvidence)
        verifyOriginalDraftRecovery(includeHistory = true, generateFirst = true, partialFields = true)
    }

    @Test fun fixedMessageWorkerReturnsToParentAndDoesNotCreateTaskWithoutComposer() {
        verifyOriginalDraftRecovery(includeHistory = true, generateFirst = true,
            reportFacts = false, fixedMode = true)
    }

    @Test fun fixedSendDistinguishesUnacceptedAndUnknownSubmission() {
        for (mode in listOf("BUSY", "UNKNOWN_UNCONFIRMED", "UNKNOWN_CONFIRMED")) {
            verifyOriginalDraftRecovery(includeHistory = true, generateFirst = true,
                reportFacts = true, fixedMode = true, submissionMode = mode)
        }
    }

    @Test fun interleavedIncomingDoesNotInvalidateDraftOrHideReceipt() {
        verifyOriginalDraftRecovery(includeHistory = true, generateFirst = true, interleaved = true)
    }

    @Test fun unknownPrivateSendRecoveredFromAnotherVisitKeepsOriginalCountAfterAbsentScan() {
        verifyOriginalDraftRecovery(includeHistory = true, generateFirst = true,
            submissionMode = "UNKNOWN_UNCONFIRMED", absentUnknownRecovery = true)
    }

    private fun verifyOriginalDraftRecovery(
        includeHistory: Boolean,
        generateFirst: Boolean = false,
        deferGenerated: Boolean = false,
        partialFields: Boolean = false,
        reportFacts: Boolean = true,
        reportUi: Boolean = false,
        fixedMode: Boolean = false,
        submissionMode: String = "ACCEPTED",
        interleaved: Boolean = false,
        absentUnknownRecovery: Boolean = false
    ) {
        // JVM-only storage substitute for the real data owner. The owner's
        // persistence/codec failure contract remains in ConversationDataTest.
        val storageType = Class.forName("com.freedom.conversation.storage.ConversationStorage")
        val stateType = Class.forName("com.freedom.conversation.storage.State")
        var disk = stateType.getDeclaredConstructor().newInstance()
        val storage = java.lang.reflect.Proxy.newProxyInstance(storageType.classLoader, arrayOf(storageType)) {
            _, method, args ->
            when (method.name) {
                "load" -> disk
                "save" -> { disk = checkNotNull(args[0]); null }
                else -> error("Unexpected storage access: " + method.name)
            }
        }
        val dataFacts = mutableListOf<DataFact>()
        val constructor = ConversationData::class.java.declaredConstructors.single {
            it.parameterCount == 3 && it.parameterTypes.firstOrNull() == storageType
        }.apply { isAccessible = true }
        fun restart(): ConversationData {
            val clock: () -> Long = System::currentTimeMillis
            val observe: (DataFact) -> Unit = { dataFacts += it }
            return constructor.newInstance(storage, clock, if (fixedMode) null else observe) as ConversationData
        }
        val scope = ConversationScope("momo", "peer")
        fun message(y: Int, text: String, incoming: Boolean): NodeSnapshot {
            val box = ScreenBounds(0, y, 1000, y + 80)
            val body = node("message_tv_layouttextview", ScreenBounds(110, y + 10, 280, y + 60),
                "android.widget.TextView", label = text)
            val payload = node("message_layout_messagecontainer", ScreenBounds(100, y + 5, 290, y + 70),
                "android.widget.RelativeLayout", listOf(body))
            val content = node("message_content_layout", box, "android.widget.RelativeLayout", listOf(payload))
            val avatar = node(if (incoming) "message_iv_avatar_container" else "message_layout_avatarcontainer",
                ScreenBounds(10, y + 5, 70, y + 65), "android.widget.RelativeLayout")
            return node("message_root", box, "android.widget.RelativeLayout", listOf(content, avatar))
        }
        var additionalIncoming = false
        fun chat(hasEditor: Boolean, sent: Boolean = false, decorated: Boolean = false,
                 partial: Boolean = partialFields, continued: Boolean = false): PageSnapshot {
            val rows = listOf(message(120, "来信", true)) +
                (if (additionalIncoming) listOf(message(220, "新来信", true)) else emptyList()) +
                (if (sent) listOf(message(if (additionalIncoming) 320 else 220, "回", false)) else emptyList()) +
                (if (sent && interleaved) listOf(message(420, "秒回", true)) else emptyList()) +
                (if (continued) listOf(message(520, "续", false)) else emptyList())
            val list = node("message_chat_recycler_view", ScreenBounds(0, 100, 1000, 900),
                "androidx.recyclerview.widget.RecyclerView", rows)
            val toolbar = node("chat_toolbar_avatar", ScreenBounds(0, 0, 60, 80), "android.widget.ImageView")
            val full = page(listOf(toolbar, list) +
                (if (hasEditor) listOf(composer(listOf(input(), send()))) else emptyList()) +
                (if (decorated) listOf(node("easteregg_view", ScreenBounds(900, 10, 980, 70),
                    "android.widget.ImageView")) else emptyList()) +
                (if (partial) listOf(node("unrelated_caption", ScreenBounds(700, 10, 890, 70),
                    "android.widget.TextView", label = "prefix")) else emptyList()))
            return if (partial) fieldSample(full, "unrelated_caption", classCut = "unrelated_caption") else full
        }
        val proof = ConversationProof(scope, true, true)
        if (interleaved) {
            val before = MessageParser.parse(chat(true))
            additionalIncoming = true
            assertTrue(sendBoundaryCurrent(before, MessageParser.parse(chat(true)), setOf(0), false))
            assertFalse(sendBoundaryCurrent(before, MessageParser.parse(chat(true, sent = true)), setOf(0), false))
            additionalIncoming = false
        }
        val first = restart()
        if (!generateFirst) {
            val raw = checkNotNull(bindObservation(MessageParser.parse(chat(true)), proof, scope,
                "original", System.currentTimeMillis()))
            val admitted = checkNotNull(first.reconcileLatest(scope, raw, 1))
            val incoming = admitted.rows.single()
            first.enqueue(ReplyRequest(scope, "original", listOf(BaselineRow(checkNotNull(incoming.stableMessageId), incoming.contentRevision))))
            val claimed = first.claim(scope, "original").task
            first.prepare(scope, "original", checkNotNull(claimed.claimId), listOf("回"),
                baseline(incoming), checkNotNull(first.draftBasis(scope, "original", baseline(incoming))), ReplyTask.Generation.REMOTE)
            first.failBeforeDispatch(scope, "original", checkNotNull(claimed.claimId))
        }
        val recoveryVisit = if (fixedMode) null else first.bindVisit(first.rememberVisit(VisitCheckpoint(if (absentUnknownRecovery) "private-messages" else "parent", scope.platform,
            if (generateFirst) "original" else "visit",
            messageHash("peer"), messageHash("row"), 1)), scope.contactId)

        val initial = chat(generateFirst, decorated = generateFirst, partial = false)
        val source = object : AccessibilityClient {
            @Volatile var state = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
                AccessibilityTarget(initial.window.packageName), 1, 1, true, 1)
            @Volatile var shown = initial
            var editorAccess: ((EditorOperation, EditorDispatchGuard) -> EditorOutcome)? = null
            override fun accessEditor(window: WindowSnapshot, target: EditorTarget, operation: EditorOperation,
                                      guard: EditorDispatchGuard): EditorOutcome =
                checkNotNull(editorAccess).invoke(operation, guard)
            override fun status() = state
            override fun subscribe(observer: AccessibilityObserver): AccessibilityReadResult<AutoCloseable> =
                AccessibilityReadResult.Success(AutoCloseable {})
            override fun eventStats(): AccessibilityReadResult<EventDeliveryStats> = error("not used")
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> =
                AccessibilityReadResult.Success(initial.window)
            override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                                      onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> {
                val snapshot = shown
                return snapshot.partialReason?.let {
                    AccessibilityReadResult.Partial(snapshot.nodes, it, queryStage = "TREE_TRAVERSAL")
                } ?: AccessibilityReadResult.Success(snapshot.nodes)
            }
            override fun validateActionWindow(expected: WindowSnapshot, area: ScreenBounds,
                includeText: Boolean?): AccessibilityReadResult<NodeSnapshot?> =
                error("physical dispatch is not used in JVM test")
            fun display(snapshot: PageSnapshot) {
                shown = snapshot
                state = state.copy(windowRevision = state.windowRevision + 1)
            }
        }
        PublicRuntimeImpl(source).use { runtime ->
            val lease = AtomicReference<OperationLease?>()
            val root = object : RuntimeBusiness {
                override val id = "recovery-root"
                override fun admissionRejection(page: PageSnapshot): String? = null
                override fun execute(auth: OperationLease): Long? {
                    lease.compareAndSet(null, auth)
                    return null
                }
            }
            assertTrue(runtime.register(root))
            runtime.start()
            val deadline = System.nanoTime() + 5_000_000_000L
            while (lease.get() == null && System.nanoTime() < deadline) Thread.sleep(10)
            var parent = checkNotNull(lease.get())
            val facts = mutableListOf<MessageFact>()
            val visualFacts = mutableListOf<MessageFact>()
            val samplingWaits = mutableListOf<Long>()
            val consumed = mutableListOf<Pair<ChildResult, MessageResult>>()
            val writes = mutableListOf<String>()
            var typed = ""
            var sends = 0
            var modelCalls = 0
            var revisionDuringReuse = false
            lateinit var transaction: MessageTransactionImpl
            val actions = object : PublicRuntime by runtime {
                override fun gestureCoordinates(authorization: OperationAuthorization, evidence: PageSnapshot) =
                    com.freedom.core.accessibility.gesture.GestureCoordinateContext(0, 1000, 1000, 1f, 0)
                override fun submitAction(authorization: OperationAuthorization, pageVersion: Long,
                                          request: com.freedom.core.accessibility.gesture.GestureIntentRequest,
                                          expectedDraft: Pair<EditorTarget, String>?,
                                          locateTarget: (PageSnapshot) -> ScreenBounds?): ActionResult {
                    check(runtime.isCurrent(authorization) && typed == if (interleaved && sends == 1) "续" else "回")
                    val current = checkNotNull(pageOrNull(runtime.requestPage(authorization, PageDemand.Existing)))
                    val actual = checkNotNull(locateTarget(current))
                    val target = (request.intent as com.freedom.core.accessibility.gesture.GestureIntent.Tap).targetBounds
                    assertEquals(ScreenBounds(target.left, target.top, target.right, target.bottom), actual)
                    assertEquals(MomoComposer.resolve(current)?.editor, expectedDraft?.first)
                    assertEquals(typed, expectedDraft?.second)
                    if (submissionMode == "BUSY") return ActionResult.Rejected(ActionResult.Reason.ACTION_CHANNEL_BUSY)
                    if (submissionMode == "UNKNOWN_UNCONFIRMED") {
                        transaction.onActionResult(RuntimeActionReceipt(authorization, pageVersion,
                            com.freedom.gesture.api.GestureResult(request.id, com.freedom.gesture.api.GestureStatus.UNKNOWN)))
                        return ActionResult.SubmissionUnknown(request.id)
                    }
                    sends++
                    typed = ""
                    source.display(chat(true, sent = true, continued = interleaved && sends == 2))
                    transaction.onActionResult(RuntimeActionReceipt(authorization, pageVersion,
                        com.freedom.gesture.api.GestureResult(request.id,
                            if (submissionMode == "UNKNOWN_CONFIRMED") com.freedom.gesture.api.GestureStatus.UNKNOWN
                            else com.freedom.gesture.api.GestureStatus.COMPLETED)))
                    return if (submissionMode == "UNKNOWN_CONFIRMED") ActionResult.SubmissionUnknown(request.id)
                        else ActionResult.Submitted(request.id)
                }
            }
            val editorRuntime = object : EditorRuntime by runtime {
                override fun operateEditor(authorization: OperationAuthorization, evidence: PageSnapshot,
                                           target: EditorTarget, operation: EditorOperation): EditorOutcome {
                    check(runtime.isPageCurrent(authorization, evidence))
                    return when (operation) {
                        EditorOperation.Read -> EditorOutcome.Text(typed)
                        is EditorOperation.Replace -> {
                            check(typed == operation.expected)
                            typed = operation.replacement
                            writes += typed
                            EditorOutcome.Accepted
                        }
                    }
                }
            }
            var actualEditorCalls = 0
            source.editorAccess = { operation, guard ->
                actualEditorCalls++
                guard.execute {
                    when (operation) {
                        EditorOperation.Read -> EditorOutcome.Text(typed)
                        is EditorOperation.Replace -> {
                            check(typed == operation.expected)
                            typed = operation.replacement
                            writes += typed
                            EditorOutcome.Accepted
                        }
                    }
                }
            }
            val target = object : MessageTarget {
                override val scope = proof.scope
                override fun matches(page: PageSnapshot) = page.window.windowId == initial.window.windowId
                override fun prove(page: PageSnapshot) = proof.takeIf { matches(page) }?.let {
                    ConversationProof(it.scope, it.directChat, it.atLatest, MessageParser.chatPageStructure(page))
                }
            }
            val ocr = java.lang.reflect.Proxy.newProxyInstance(OcrRecognition::class.java.classLoader,
                arrayOf(OcrRecognition::class.java)) { _, _, _ -> error("native rows must not invoke OCR") } as OcrRecognition
            val worker = MessageTransactionImpl::class.java.declaredMethods.single {
                it.name == "executeWorker" && it.parameterCount == 2
            }.apply { isAccessible = true }
            fun invoke(data: ConversationData, taskId: String, resumeOnly: Boolean,
                       readOnlyRecovery: Boolean = false): Pair<ChildAuthorization, MessageResult> {
                // The real data owner returns authoritative results. Simulate a page
                // change after successful persistence or positive continuation reuse,
                // independently of whether any observation fact is emitted.
                var preparedThisInvocation = false
                val replies = object : ConversationReplies by data {
                    override fun prepare(
                        scope: ConversationScope,
                        taskId: String,
                        claimId: String,
                        segments: List<String>,
                        baseline: SendBaseline?,
                        projection: String?,
                        generation: ReplyTask.Generation?
                    ): ReplyTask {
                        val result = data.prepare(scope, taskId, claimId, segments, baseline, projection, generation)
                        if (generateFirst && !fixedMode && modelCalls == 1) {
                            preparedThisInvocation = true
                            assertEquals(TaskState.EXECUTING, result.state)
                            assertEquals(result.segments, checkNotNull(data.task(scope, taskId)).segments)
                            additionalIncoming = interleaved
                            source.display(chat(!deferGenerated))
                        }
                        return result
                    }

                    override fun reconcileLatest(
                        scope: ConversationScope,
                        evidence: List<MessageEvidence>,
                        unreadCount: Int?,
                        latestIncomingRowIndex: Int?,
                        replyRequested: Boolean,
                        admitted: LatestObservation?,
                        replyTaskId: String?
                    ): LatestObservation? {
                        val result = data.reconcileLatest(scope, evidence, unreadCount,
                            latestIncomingRowIndex, replyRequested, admitted, replyTaskId)
                        if (preparedThisInvocation && !revisionDuringReuse && result?.reused == true) {
                            assertNotNull(admitted)
                            revisionDuringReuse = true
                            source.display(chat(!deferGenerated, decorated = true))
                        }
                        return result
                    }
                }
                transaction = MessageTransactionImpl(actions, runtime,
                    TextInput(if (partialFields || fixedMode) runtime else editorRuntime),
                    AiReplyGenerator { request ->
                        modelCalls++
                        check(generateFirst && !fixedMode && (modelCalls == 1 || interleaved && modelCalls == 2)) {
                            "fixed or saved draft must not generate"
                        }
                        assertTrue(request.isCurrent())
                        if (modelCalls == 1) {
                            assertEquals(listOf("来信"), request.messages.map { it.text })
                            assertEquals(setOf(0), request.replyTargetIndices)
                        } else {
                            assertEquals(listOf("来信", "新来信", "回", "秒回"), request.messages.map { it.text })
                            assertEquals(setOf(1, 3), request.replyTargetIndices)
                        }
                        val ctor = AiResult.Decision::class.java.declaredConstructors.single { it.parameterCount == 6 }
                            .apply { isAccessible = true }
                        ctor.newInstance("REPLY", null, if (modelCalls == 1) "回" else "续",
                            AiMetadata(AiProvider.CUSTOM, "fixture"), 1, false) as AiResult.Decision
                    }, replies, ocr, target,
                    uiSink = if (reportUi) ({ fact ->
                        visualFacts += fact
                        error("Optional UI consumer failed")
                    }) else null,
                    samplingPause = { delay ->
                        assertTrue(delay in 500L..700L)
                        samplingWaits += delay
                    },
                    observe = if (reportFacts) ({ fact -> facts += fact }) else null)
                // The fixture can change content while the real passive capture is in flight.
                // A detached stale observation is not authority for the next child.
                val sampled = runtime.requestPage(parent, PageDemand.Independent())
                val fresh = if (sampled is AccessibilityReadResult.Partial && sampled.reason == ReadRejection.STALE) {
                    assertTrue(sampled.value.windowRevision < source.state.windowRevision)
                    runtime.requestPage(parent, PageDemand.Independent())
                } else sampled
                assertTrue("Expected a complete current page before child authorization: $fresh",
                    fresh is AccessibilityReadResult.Success)
                val current = (fresh as AccessibilityReadResult.Success).value
                assertEquals(source.state.windowRevision, current.windowRevision)
                assertTrue(runtime.isPageCurrent(parent, current))
                val auth = checkNotNull(runtime.authorizeChild(parent, current.version, transaction) { owner, result ->
                    consumed += result to checkNotNull(transaction.resultFor(owner))
                })
                val mode = if (fixedMode) MessageMode.Fixed("回") else MessageMode.Generated(1, includeHistory)
                return auth to (worker.invoke(transaction, auth,
                    MessageRequest(taskId, mode, resumeOnly, readOnlyRecovery)) as MessageResult)
            }

            if (fixedMode) {
                val data = restart()
                val (auth, result) = invoke(data, "fixed-send", false)
                if (submissionMode != "ACCEPTED") {
                    val persisted = restart()
                    val task = checkNotNull(persisted.task(scope, "fixed-send"))
                    assertEquals(0, modelCalls)
                    assertEquals(listOf("回"), writes)
                    when (submissionMode) {
                        "BUSY" -> {
                            assertEquals(MessageOutcome.RETRYABLE, result.outcome)
                            assertEquals("SUBMISSION_ACTION_CHANNEL_BUSY", result.reason)
                            assertEquals(0, sends)
                            assertEquals(TaskState.FAILED, task.state)
                            assertEquals(SegmentState.PREPARED, task.segments.single().state)
                            assertNull(persisted.unresolvedDispatch(scope, "fixed-send"))
                            assertFalse(facts.any { it.framePhase == "AFTER_SEND" })
                        }
                        "UNKNOWN_UNCONFIRMED" -> {
                            assertEquals(MessageOutcome.SEND_UNKNOWN, result.outcome)
                            assertEquals(0, sends)
                            assertEquals(TaskState.SEND_UNKNOWN, task.state)
                            assertNotNull(persisted.unresolvedDispatch(scope, "fixed-send"))
                            assertTrue(samplingWaits.size >= 2)
                            assertEquals(setOf(1, 2, 3), facts.filter { it.framePhase == "AFTER_SEND" }
                                .mapNotNull { it.receiptSample }.toSet())
                            // The intercepted parent's exact unknown task uses the
                            // actual read-only worker; no new draft or dispatch.
                            assertTrue(result.returnedToParent)
                            val beforeWrites = writes.toList()
                            val (_, unresolved) = invoke(persisted, "fixed-send", true, readOnlyRecovery = true)
                            assertEquals(MessageOutcome.SEND_UNKNOWN, unresolved.outcome)
                            assertEquals(beforeWrites, writes)
                            assertEquals(0, sends)
                            assertEquals(0, modelCalls)
                            assertTrue(unresolved.returnedToParent)
                            assertNotNull(restart().unresolvedDispatch(scope, "fixed-send"))
                            source.display(chat(true, sent = true))
                            typed = ""
                            val (_, verified) = invoke(restart(), "fixed-send", true, readOnlyRecovery = true)
                            assertEquals(MessageOutcome.SENT, verified.outcome)
                            assertEquals("RECOVERY_CONFIRMED", verified.reason)
                            assertTrue(verified.returnedToParent)
                            assertEquals(beforeWrites, writes)
                            assertEquals(0, sends)
                            assertEquals(0, modelCalls)
                            assertEquals(TaskState.COMPLETED, restart().task(scope, "fixed-send")!!.state)
                        }
                        "UNKNOWN_CONFIRMED" -> {
                            assertEquals(MessageOutcome.SENT, result.outcome)
                            assertEquals(1, sends)
                            assertEquals(1, result.confirmedSegments)
                            assertEquals(TaskState.COMPLETED, task.state)
                            assertTrue(facts.any { it.framePhase == "AFTER_SEND" &&
                                it.receiptSample == 2 && it.reason == "FRAME_READY" })
                            assertTrue(samplingWaits.isNotEmpty())
                            val receipts = facts.filter { it.framePhase == "AFTER_SEND" && it.reason == "FRAME_READY" }
                            assertEquals(listOf(1, 2), receipts.map { it.receiptSample })
                            assertEquals(2, receipts.mapNotNull { it.pageVersion }.distinct().size)
                        }
                    }
                    return
                }
                assertEquals(MessageOutcome.SENT, result.outcome)
                assertEquals(1, result.confirmedSegments)
                assertTrue(result.returnedToParent)
                assertFalse(runtime.isCurrent(auth))
                assertTrue(runtime.isCurrent(parent))
                assertEquals(ChildResult.Status.COMPLETED, consumed.single().first.status)
                assertEquals(MessageOutcome.SENT, consumed.single().second.outcome)
                assertEquals(listOf("回"), writes)
                assertEquals(1, sends)
                assertEquals(0, modelCalls)
                assertTrue(actualEditorCalls > 0)
                assertEquals(TaskState.COMPLETED, data.task(scope, "fixed-send")!!.state)
                assertEquals(TaskState.COMPLETED, restart().task(scope, "fixed-send")!!.state)

                val editorCallsBeforeRefusal = actualEditorCalls
                source.display(chat(false, sent = true))
                val (refusedAuth, refused) = invoke(data, "fixed-no-composer", false)
                assertEquals(MessageOutcome.RETRYABLE, refused.outcome)
                assertEquals("COMPOSER_UNAVAILABLE", refused.reason)
                assertEquals(0, refused.confirmedSegments)
                assertTrue(refused.returnedToParent)
                assertFalse(runtime.isCurrent(refusedAuth))
                assertTrue(runtime.isCurrent(parent))
                assertEquals(2, consumed.size)
                assertEquals(ChildResult.Status.FAILED, consumed.last().first.status)
                assertEquals(MessageOutcome.RETRYABLE, consumed.last().second.outcome)
                assertEquals(refused.reason, consumed.last().second.reason)
                assertEquals(listOf("回"), writes)
                assertEquals(1, sends)
                assertEquals(0, modelCalls)
                assertEquals(editorCallsBeforeRefusal, actualEditorCalls)
                assertNull(data.task(scope, "fixed-no-composer"))
                val restored = restart()
                assertNull(restored.task(scope, "fixed-no-composer"))
                assertEquals(TaskState.COMPLETED, restored.task(scope, "fixed-send")!!.state)
                assertTrue(facts.isEmpty())
                assertTrue(visualFacts.isEmpty())
                assertTrue(dataFacts.isEmpty())
                return
            }

            val visit = checkNotNull(recoveryVisit)
            if (generateFirst && !deferGenerated) {
                val data = restart()
                val (_, completed) = invoke(data, visit.taskId, false)
                if (absentUnknownRecovery) {
                    assertEquals(MessageOutcome.SEND_UNKNOWN, completed.outcome)
                    assertTrue(completed.returnedToParent)
                    assertEquals(TaskState.SEND_UNKNOWN, data.task(scope, visit.taskId)!!.state)
                    assertEquals(0, data.privateReplyProgress(scope).count)
                    assertFalse(data.hasPendingReply(scope, visit.taskId))
                    val saved = restart()
                    assertFalse(saved.clearVisit(visit))
                    assertEquals(listOf(visit), saved.pendingVisits("private-messages", scope.platform))
                    // An independently admitted greeting later opens the same
                    // contact. The real worker consumes the old unknown ticket.
                    val newcomer = saved.bindVisit(saved.rememberVisit(VisitCheckpoint("received-greetings",
                        scope.platform, "later-visit", messageHash("peer"), messageHash("later"), 1)), scope.contactId)
                    runtime.stop()
                    lease.set(null)
                    source.display(chat(true, sent = true))
                    typed = ""
                    runtime.start()
                    val deadline = System.nanoTime() + 5_000_000_000L
                    while (lease.get() == null && System.nanoTime() < deadline) Thread.sleep(10)
                    parent = checkNotNull(lease.get())
                    val durable = restart()
                    val (_, checked) = invoke(durable, newcomer.taskId, false)
                    assertEquals(MessageOutcome.RETRYABLE, checked.outcome)
                    assertEquals("PREVIOUS_SEND_RECHECKED", checked.reason)
                    assertTrue(checked.returnedToParent)
                    assertEquals(TaskState.COMPLETED, durable.task(scope, visit.taskId)!!.state)
                    assertEquals(1, durable.privateReplyProgress(scope).count)
                    assertNull(durable.task(scope, newcomer.taskId))
                    assertEquals(listOf("回"), writes)
                    assertEquals(1, modelCalls)
                    assertEquals(0, sends)
                    assertEquals(1, dataFacts.count { it.kind == DataFactKind.SEND_CONFIRMED })
                    val (_, replay) = invoke(durable, visit.taskId, true)
                    assertEquals(MessageOutcome.ALREADY_COMPLETED, replay.outcome)
                    assertEquals(1, durable.privateReplyProgress(scope).count)
                    assertTrue(durable.clearVisit(visit, completed = true))
                    assertEquals(listOf(newcomer), restart().pendingVisits("received-greetings", scope.platform))
                    return
                }
                assertEquals(MessageOutcome.SENT, completed.outcome)
                assertTrue(completed.returnedToParent)
                assertEquals(ChildResult.Status.COMPLETED, consumed.single().first.status)
                assertEquals(1, modelCalls)
                assertEquals(1, sends)
                assertEquals(listOf("回"), writes)
                if (partialFields) {
                    assertTrue(actualEditorCalls > 0)
                    assertEquals(ReadRejection.BUDGET_FIELD, source.shown.partialReason)
                }
                assertEquals(1, dataFacts.count { it.kind == DataFactKind.TASK_CLAIMED })
                assertEquals(1, dataFacts.count { it.kind == DataFactKind.DRAFT_PREPARED })
                assertEquals(1, dataFacts.count { it.kind == DataFactKind.SEND_CONFIRMED })
                if (!interleaved) assertTrue(revisionDuringReuse)
                assertEquals(TaskState.COMPLETED, data.task(scope, visit.taskId)!!.state)
                assertEquals(ReplyTask.Generation.REMOTE, data.task(scope, visit.taskId)!!.generation)
                assertEquals(1, data.task(scope, visit.taskId)!!.completedReplyTargets.size)
                if (reportFacts) {
                    assertEquals(0, facts.count { it.reason.startsWith("OCR_REQUEST_") })
                    val preWrite = facts.filter { it.framePhase in setOf("BEFORE_INPUT", "BEFORE_SEND") }
                    if (interleaved) {
                        assertTrue(preWrite.any { it.reason == "FRAME_MESSAGES_ALIGNED" })
                    } else {
                        assertTrue(preWrite.any { it.reason == "FRAME_STALE_AFTER_ALIGN" })
                        assertTrue(preWrite.count { it.reason == "FRAME_MESSAGES_REUSED" } >= 2)
                        assertEquals(0, preWrite.count { it.reason == "FRAME_MESSAGES_ALIGNED" })
                    }
                    assertTrue(facts.any { it.framePhase == "AFTER_SEND" && it.receiptSample == 2 && it.reason == "FRAME_READY" })
                    assertTrue(facts.filter { it.reason == "FRAME_MESSAGES_REUSED" }.all { it.normalProgressEvidence })
                    assertTrue(facts.any { it.outcome == MessageOutcome.SENT && it.normalProgressEvidence })
                } else {
                    assertTrue(facts.isEmpty())
                }
                if (reportUi) {
                    assertTrue(visualFacts.isNotEmpty())
                    assertTrue(visualFacts.all { it.normalProgressEvidence })
                    assertTrue(visualFacts.any { it.reason == "FRAME_MESSAGES_REUSED" })
                    assertTrue(visualFacts.any { it.outcome == MessageOutcome.SENT })
                    if (reportFacts) {
                        assertEquals(facts.filter { it.normalProgressEvidence }.map { it.reason }, visualFacts.map { it.reason })
                    } else {
                        assertTrue(visualFacts.all {
                            it.framePhase == null && it.frameAttempt == null && it.receiptSample == null &&
                                it.pageVersion == null && it.windowId == null && it.rowIndex == null
                        })
                    }
                } else {
                    assertTrue(visualFacts.isEmpty())
                }
                if (interleaved) {
                    assertTrue(data.clearVisit(visit, completed = true))
                    assertTrue(data.pendingVisits("parent", scope.platform).isNotEmpty())
                    assertTrue(data.hasPendingReply(scope, visit.taskId))
                    assertTrue(restart().hasPendingReply(scope, visit.taskId))
                    val firstTargets = data.task(scope, visit.taskId)!!.completedReplyTargets
                    // New root admission after restart; the same visit supplies the
                    // original canonical task, not a new unread hint or a new visit.
                    runtime.stop()
                    lease.set(null)
                    val restored = restart()
                    runtime.start()
                    val restartDeadline = System.nanoTime() + 5_000_000_000L
                    while (lease.get() == null && System.nanoTime() < restartDeadline) Thread.sleep(10)
                    parent = checkNotNull(lease.get())
                    val saved = restored.pendingVisits("parent", scope.platform).single()
                    val (_, next) = invoke(restored, saved.replyTaskId ?: saved.taskId, true)
                    assertEquals(MessageOutcome.SENT, next.outcome)
                    assertTrue(next.returnedToParent)
                    assertEquals(2, modelCalls)
                    assertEquals(2, sends)
                    assertEquals(listOf("回", "续"), writes)
                    val rebound = restored.pendingVisits("parent", scope.platform).single()
                    assertEquals(visit.taskId, rebound.taskId)
                    val nextTaskId = checkNotNull(rebound.replyTaskId)
                    assertNotEquals(visit.taskId, nextTaskId)
                    val nextTask = checkNotNull(restored.task(scope, nextTaskId))
                    assertEquals(TaskState.COMPLETED, nextTask.state)
                    assertEquals(2, nextTask.completedReplyTargets.size)
                    assertTrue(nextTask.completedReplyTargets.none { it in firstTargets })
                    assertEquals(firstTargets, restored.task(scope, visit.taskId)!!.completedReplyTargets)
                    assertTrue(restored.clearVisit(rebound, completed = true))
                    val durable = restart()
                    assertTrue(durable.pendingVisits("parent", scope.platform).isEmpty())
                    val (_, replay) = invoke(durable, nextTaskId, true)
                    assertEquals(MessageOutcome.ALREADY_COMPLETED, replay.outcome)
                    assertTrue(replay.returnedToParent)
                    assertEquals(2, modelCalls)
                    assertEquals(2, sends)
                } else {
                    assertTrue(data.clearVisit(visit))
                    assertTrue(data.pendingVisits("parent", scope.platform).isEmpty())
                }
                return
            }

            // A new visit resolves to the old failed task. The unavailable local
            // editor may defer that operation, but must keep the canonical draft.
            val data = restart()
            val (oldAuth, deferred) = invoke(data, visit.taskId, false)
            assertEquals("COMPOSER_UNAVAILABLE", deferred.reason)
            assertTrue(deferred.returnedToParent)
            assertEquals(ChildResult.Status.FAILED, consumed.single().first.status)
            assertEquals(deferred.reason, consumed.single().second.reason)
            val pending = data.pendingVisits("parent", scope.platform).single()
            assertEquals("original", pending.replyTaskId ?: pending.taskId)
            assertEquals(TaskState.FAILED, data.task(scope, "original")!!.state)
            if (!generateFirst) {
                assertEquals("original", pending.replyTaskId)
                assertNull(data.task(scope, visit.taskId))
            } else {
                assertEquals(1, modelCalls)
                assertEquals(1, dataFacts.count { it.kind == DataFactKind.TASK_CLAIMED })
                assertEquals(1, dataFacts.count { it.kind == DataFactKind.DRAFT_PREPARED })
                assertTrue(facts.any { it.framePhase == "BEFORE_INPUT" && it.reason == "FRAME_STALE_AFTER_ALIGN" })
                assertEquals(0, facts.count { it.framePhase == "BEFORE_INPUT" && it.reason == "FRAME_MESSAGES_ALIGNED" })
            }
            assertTrue(writes.isEmpty())
            assertEquals(0, sends)
            assertFalse(runtime.isCurrent(oldAuth))

            // A full list scan that cannot find this locator must not detach
            // the admitted, recoverable saved draft before the next visit.
            assertFalse(data.clearVisit(pending))
            assertEquals(listOf(pending), restart().pendingVisits("parent", scope.platform))
            // Another legitimate authorization, with current composer evidence.
            // Use the original durable association after a simulated restart.
            runtime.stop()
            lease.set(null)
            source.display(chat(true))
            val restored = restart()
            runtime.start()
            val restartDeadline = System.nanoTime() + 5_000_000_000L
            while (lease.get() == null && System.nanoTime() < restartDeadline) Thread.sleep(10)
            parent = checkNotNull(lease.get())
            val (newAuth, completed) = invoke(restored, pending.replyTaskId ?: pending.taskId, true)
            assertNotEquals(oldAuth.token, newAuth.token)
            assertNotEquals(oldAuth.generation, newAuth.generation)
            assertEquals(MessageOutcome.SENT, completed.outcome)
            assertTrue(completed.returnedToParent)
            assertEquals(ChildResult.Status.COMPLETED, consumed.last().first.status)
            assertEquals(MessageOutcome.SENT, consumed.last().second.outcome)
            assertEquals(listOf("回"), writes)
            assertEquals(1, sends)
            assertEquals(if (generateFirst) 1 else 0, modelCalls)
            assertEquals(TaskState.COMPLETED, restored.task(scope, "original")!!.state)
            assertEquals(1, dataFacts.count { it.kind == DataFactKind.DRAFT_PREPARED })
            assertEquals(1, dataFacts.count { it.kind == DataFactKind.SEND_CONFIRMED })
            assertTrue(restored.clearVisit(pending))
            assertTrue(restored.pendingVisits("parent", scope.platform).isEmpty())
            val (_, already) = invoke(restored, "original", true)
            assertEquals(MessageOutcome.ALREADY_COMPLETED, already.outcome)
            assertTrue(already.returnedToParent)
            assertEquals(1, sends)
            assertEquals(if (generateFirst) 1 else 0, modelCalls)
            assertEquals(ChildResult.Status.COMPLETED, consumed.last().first.status)
            assertTrue(facts.any { it.framePhase == "DRAFT_RECOVERY" && it.reason == "FRAME_READY" })
            assertTrue(facts.any { it.framePhase == "AFTER_SEND" && it.receiptSample == 2 && it.reason == "FRAME_READY" })
            assertTrue(facts.any { it.outcome == MessageOutcome.ALREADY_COMPLETED && it.normalProgressEvidence })
        }
    }

    @Test fun actualComposerRequiresUniqueSiblingButtonWithCorrectTypeAndBounds() {
        val ready = page(listOf(composer(listOf(input(), send()))))
        val control = MomoComposer.resolve(ready)!!
        assertEquals(editor, control.editor.bounds)
        assertEquals(button, control.send)
        assertNull(MomoComposer.resolve(page(listOf(composer(listOf(input())), send())))!!.send)
        assertNull(MomoComposer.resolve(page(listOf(composer(listOf(input(), send(), send())))))!!.send)
        assertNull(MomoComposer.resolve(page(listOf(composer(listOf(input(), send("删除"))))))!!.send)
        assertNull(MomoComposer.resolve(page(listOf(composer(listOf(input(), send(enabled = false))))))!!.send)
        assertNull(MomoComposer.resolve(page(listOf(composer(listOf(input(), send(bounds = editor))))))!!.send)
    }

    @Test fun composerUsesOnlyProvenFieldOmissionsAndRequiresActualSendLabel() {
        val other = node("unrelated_caption", ScreenBounds(700, 10, 890, 70),
            "android.widget.TextView", label = "prefix")
        val full = page(listOf(composer(listOf(input(), send("发送"))), other))
        val sampled = fieldSample(full, "unrelated_caption")
        val controls = checkNotNull(MomoComposer.resolve(sampled))
        assertEquals(editor, controls.editor.bounds)
        assertEquals(button, controls.send)
        val classLimited = checkNotNull(MomoComposer.resolve(fieldSample(full, "absent", classCut = "unrelated_caption")))
        assertEquals(editor, classLimited.editor.bounds)
        assertEquals(button, classLimited.send)
        assertNull(MomoComposer.resolve(fieldSample(full, "absent", classCut = "message_ed_msgeditor")))
        assertNull(checkNotNull(MomoComposer.resolve(fieldSample(full, "absent", classCut = "message_btn_sendtext"))).send)
        val unknownLabel = checkNotNull(MomoComposer.resolve(fieldSample(full, "message_btn_sendtext")))
        assertEquals(editor, unknownLabel.editor.bounds)
        assertNull(unknownLabel.send)
        assertNull(MomoComposer.resolve(fieldSample(full, "unrelated_caption", unknownId = "unrelated_caption")))
        assertNull(MomoComposer.resolve(fieldSample(full, "unrelated_caption", missingChildId = "unrelated_caption")))
        assertNull(MomoComposer.resolve(sampled.copy(windowRevisionAtDeliveryCheck = sampled.windowRevision + 1)))
        assertNull(MomoComposer.resolve(fieldSample(
            page(listOf(composer(listOf(input(), input(), send())), other)), "unrelated_caption")))
    }

    @Test fun passwordOrMultipleEditorsAndWrongWindowNeverQualify() {
        assertNull(MomoComposer.resolve(page(listOf(composer(listOf(input(password = true), send()))))))
        assertNull(MomoComposer.resolve(page(listOf(composer(listOf(input(), input(), send()))))))
        val good = page(listOf(composer(listOf(input(), send()))))
        assertNull(MomoComposer.resolve(good.copy(window = good.window.copy(packageName = "example.other"))))
        assertNull(MomoComposer.resolve(good.copy(window = good.window.copy(isActive = false))))
    }

    private fun partial(id: String, text: String, index: Int, raw: String = "e你好",
                        direction: Direction = Direction.INCOMING) =
        MessageEvidence("batch", index, "visual-$index", messageHash(raw), id, direction, "same-root",
            Kind.TEXT, Quality.PARTIAL, raw, text, 1000L, null, ProjectionCoverage.PARTIAL, 0.91f)

    @Test fun latestReliablePartialTextCanReplyDespiteEarlierUnreadMediaOrUnqualifiedContent() {
        val old = row("old", "未知", 0, Direction.INCOMING, Quality.PARTIAL)
        val media = row("media", "图片", 1, Direction.INCOMING, Quality.NOT_TEXT, Kind.IMAGE)
        val latest = partial("latest", "你好", 2)
        assertEquals(listOf(latest), replyTargets(listOf(old, media, latest)))
        assertEquals(listOf(latest), replyTargets(listOf(old, media, latest, row("new", "未知", 3,
            Direction.INCOMING, Quality.PARTIAL))))
        val failedOcr = MessageEvidence("batch", 4, "visual-4", messageHash(""), "failed",
            Direction.INCOMING, "same-root", Kind.UNKNOWN, Quality.UNRESOLVED, null, null, 1000L)
        assertEquals(listOf(latest), replyTargets(listOf(old, media, latest, failedOcr)))
        val admittedWithoutScore = MessageEvidence("batch", 5, "visual-5", messageHash("©™😊"), "admitted",
            Direction.INCOMING, "same-root", Kind.TEXT, Quality.PARTIAL, "©™😊", "©™", 1000L,
            null, ProjectionCoverage.PARTIAL, null)
        assertEquals(listOf(latest, admittedWithoutScore), replyTargets(listOf(latest, failedOcr, admittedWithoutScore)))
        assertEquals("©™", admittedWithoutScore.qualifiedText())
        assertFalse(allUnreadNonText(listOf(failedOcr), 1))
        assertFalse(allUnreadNonText(listOf(media, failedOcr), 2))
        assertFalse(allUnreadNonText(emptyList(), 1))
        assertTrue(replyTargets(listOf(old, media, partial("latest", "你好", 2, direction = Direction.UNKNOWN))).isEmpty())
        val visual = row("visual", "图片", 3, Direction.INCOMING, Quality.NOT_TEXT, Kind.IMAGE)
        assertEquals(listOf(latest), replyTargets(listOf(old, media, latest, visual)))
        assertTrue(replyTargets(listOf(visual)).isEmpty())
        val emoji = row("emoji", "😊", 4, Direction.INCOMING, Quality.NOT_TEXT, Kind.EMOJI)
        assertTrue(allUnreadNonText(listOf(visual, emoji), 2))
        assertFalse(allUnreadNonText(listOf(visual, emoji), 3))
        assertFalse(allUnreadNonText(listOf(latest, emoji), 2))
        assertEquals(listOf(latest), replyTargets(listOf(latest, emoji)))
        val outgoing = row("other", "你好", 3, Direction.OUTGOING)
        assertTrue(replyTargets(listOf(old, media, latest, outgoing)).isEmpty())
    }

    @Test fun numberlessUnreadUsesOnlyTheVerifiedLatestIncomingPreview() {
        val old = row("old", "旧消息", 0, Direction.INCOMING)
        val reply = row("reply", "旧回复", 1)
        val latest = row("latest", "你好", 2, Direction.INCOMING)
        assertSame(latest, previewIncoming(listOf(old, reply, latest), "你好"))
        assertNull(previewIncoming(listOf(old, reply, latest), "旧消息"))
        assertNull(previewIncoming(listOf(old, reply, latest), null))
        assertNull(previewIncoming(listOf(old, reply, latest), "你好…"))
        assertNull(previewIncoming(listOf(old, reply, latest, row("out", "你好", 3)), "你好"))
        assertNull(previewIncoming(listOf(old, partial("latest", "你好", 2)), "你好"))
        val mixedPreview = partial("mixed-preview", "你好", 2, raw = "你好😊")
        assertSame(mixedPreview, previewIncoming(listOf(old, mixedPreview), "你好😊"))
        assertNull(previewIncoming(listOf(old, mixedPreview), "你好"))
        assertNull(previewIncoming(listOf(old, row("unusable", "你好😊", 2,
            Direction.INCOMING, Quality.PARTIAL)), "你好😊"))
        assertNull(previewIncoming(listOf(row("other", "你好", 0, Direction.UNKNOWN)), "你好"))
        val emoji = row("emoji", "😊", 3, Direction.INCOMING, Quality.NOT_TEXT, Kind.EMOJI)
        assertSame(emoji, previewIncoming(listOf(old, latest, emoji), "😊"))
        assertNull(previewIncoming(listOf(old, latest, emoji), "偷笑"))
        assertNull(MessageMode.Generated(null, false, "你好").unreadCount)
        assertEquals(49, MessageMode.Generated(49, true).unreadCount)
    }

    @Test fun changedProjectionCannotReuseModelDraftAndPartialTextCannotConfirmSend() {
        val first = partial("m1", "你好", 0)
        // Frozen-target projection checks now belong to ConversationDataTest.
        val outgoing = partial("new", "回复", 1, raw = "回复", direction = Direction.OUTGOING)
        assertNull(newOutgoing(baseline(first), listOf(first, outgoing), messageHash("回复")))
        assertNotNull(newOutgoing(baseline(first), listOf(first, row("new", "回复", 1)), messageHash("回复")))
    }


    @Test fun directionUncertaintyCutsOffOnlyUnprovenPrefix() {
        fun message(y: Int, label: String, knownDirection: Boolean): NodeSnapshot {
            val box = ScreenBounds(0, y, 1000, y + 80)
            val body = node("message_tv_layouttextview", ScreenBounds(110, y + 10, 280, y + 60),
                "android.widget.TextView", label = label)
            val payload = node("message_layout_messagecontainer", ScreenBounds(100, y + 5, 290, y + 70),
                "android.widget.RelativeLayout", listOf(body))
            val content = node("message_content_layout", box, "android.widget.RelativeLayout", listOf(payload))
            val avatar = node("message_iv_avatar_container", ScreenBounds(10, y + 5, 70, y + 65),
                "android.widget.RelativeLayout")
            return node("message_root", box, "android.widget.RelativeLayout",
                if (knownDirection) listOf(content, avatar) else listOf(content))
        }
        fun observe(knownDirection: Boolean, latestKnown: Boolean = true) = MessageParser.parse(page(listOf(
            node("chat_toolbar_avatar", ScreenBounds(0, 0, 60, 80), "android.widget.ImageView"),
            node("message_chat_recycler_view", ScreenBounds(0, 100, 1000, 900),
                "androidx.recyclerview.widget.RecyclerView", listOf(
                    message(120, "旧消息", true), message(220, "方向未知", knownDirection),
                    node("message_tv_noticemessage", ScreenBounds(300, 300, 700, 315),
                        "android.widget.TextView", label = "撤回了一条消息"),
                    message(320, "新消息一", true), message(420, "新消息二", latestKnown)
                ))
        )))
        val scope = ConversationScope("momo", "account", "contact", "chat")
        val proof = ConversationProof(scope, true, true)
        val uncertain = observe(false)
        assertEquals(com.freedom.message.api.MessageDirection.UNKNOWN, uncertain.rows[1].direction)
        assertEquals(listOf(2, 3), uncertain.structurallyProvenSuffix.map { it.rowIndex })
        assertEquals(listOf("新消息一", "新消息二"),
            bindObservation(uncertain, proof, scope, "batch", 1000L)!!.map { it.rawText })
        val complete = observe(true)
        assertEquals(listOf("旧消息", "方向未知", "新消息一", "新消息二"), complete.rows.map { it.rawText })
        assertEquals(complete.rows, complete.structurallyProvenSuffix)
        assertEquals(4, bindObservation(complete, proof, scope, "batch", 1000L)!!.size)
        val rejection = mutableListOf<String>()
        val unprovenTail = observe(true, false)
        assertTrue(unprovenTail.structurallyProvenSuffix.isEmpty())
        assertNull(bindObservation(unprovenTail, proof, scope, "batch", 1000L) { rejection += it })
        assertEquals(listOf("BIND_UNPROVEN_SUFFIX"), rejection)
    }

    @Test fun actualParserProjectionReachesTransactionDataWithoutReinterpretingRawText() {
        val raw = "🅰️你好😊"
        val rowBox = ScreenBounds(0, 120, 1000, 200)
        val body = node("message_tv_layouttextview", ScreenBounds(110, 130, 280, 180),
            "android.widget.TextView", label = raw)
        val payload = node("message_layout_messagecontainer", ScreenBounds(100, 125, 290, 190),
            "android.widget.RelativeLayout", listOf(body))
        val content = node("message_content_layout", rowBox,
            "android.widget.RelativeLayout", listOf(payload))
        val avatar = node("message_iv_avatar_container", ScreenBounds(10, 125, 70, 185),
            "android.widget.RelativeLayout")
        val row = node("message_root", rowBox, "android.widget.RelativeLayout", listOf(content, avatar))
        val list = node("message_chat_recycler_view", ScreenBounds(0, 100, 1000, 900),
            "androidx.recyclerview.widget.RecyclerView", listOf(row))
        val toolbar = node("chat_toolbar_avatar", ScreenBounds(0, 0, 60, 80), "android.widget.ImageView")
        val observed = MessageParser.parse(page(listOf(toolbar, list)))
        assertTrue(observed.structureComplete)
        val item = observed.rows.single()
        assertEquals(ProjectionStatus.PARTIAL, item.projectionStatus)
        val scope = ConversationScope("momo", "account", "contact", "chat")
        val proof = ConversationProof(scope, true, true)
        val bound = bindObservation(observed, proof, scope, "batch", 1000L)!!.single()
        assertNull(bound.stableMessageId)
        assertEquals(raw, bound.rawText)
        assertEquals(item.contentRevision, bound.contentRevision)
        assertEquals(Quality.VERIFIED, bound.quality)
        assertEquals(ProjectionCoverage.PARTIAL, bound.projectionCoverage)
        assertNull(bound.projectionConfidence)
        assertEquals("A你好", bound.qualifiedText())
        val punctuation = this.row("punctuation", "？？？", 0, Direction.INCOMING)
        assertEquals("？？？", punctuation.qualifiedText())
        assertEquals(listOf(punctuation), replyTargets(listOf(punctuation)))
        assertTrue(replyTargets(listOf(bound)).isEmpty()) // local identity must be assigned by the data owner
        val rejections = mutableListOf<String>()
        assertNull(bindObservation(observed, ConversationProof(scope, false, true), scope, "batch", 1000L) {
            rejections += it
        })
        assertNull(bindObservation(observed, ConversationProof(scope, true, false), scope, "batch", 1000L) {
            rejections += it
        })
        assertNull(bindObservation(observed, ConversationProof(
            ConversationScope("momo", "account", "wrong", "chat"), true, true), scope, "batch", 1000L) {
            rejections += it
        })
        assertEquals(listOf("BIND_NOT_DIRECT_CHAT", "BIND_NOT_LATEST", "BIND_SCOPE_MISMATCH"), rejections)

        // Synthetic reproduction of the reported ordering, using the actual
        // node parser and transaction adapter. No claim of a real device OCR read.
        fun message(y: Int, label: String?, incoming: Boolean): NodeSnapshot {
            val box = ScreenBounds(0, y, 1000, y + 80)
            val bodyNode = node("message_tv_layouttextview", ScreenBounds(110, y + 10, 280, y + 60),
                "android.widget.TextView", label = label)
            val payloadNode = node("message_layout_messagecontainer", ScreenBounds(100, y + 5, 290, y + 70),
                "android.widget.RelativeLayout", listOf(bodyNode))
            val contentNode = node("message_content_layout", box, "android.widget.RelativeLayout", listOf(payloadNode))
            val avatarNode = node(if (incoming) "message_iv_avatar_container" else "message_layout_avatarcontainer",
                ScreenBounds(10, y + 5, 70, y + 65), "android.widget.RelativeLayout")
            return node("message_root", box, "android.widget.RelativeLayout", listOf(contentNode, avatarNode))
        }
        val dynamicCard = node("dynamic_card", ScreenBounds(0, 440, 1000, 540), "android.widget.LinearLayout",
            listOf(node("message_tv_noticemessage", ScreenBounds(0, 440, 1000, 460),
                "android.widget.TextView", label = "发布了动态"),
                node("message_video", ScreenBounds(100, 465, 400, 530), "android.widget.ImageView")))
        val combined = MessageParser.parse(page(listOf(toolbar,
            node("message_chat_recycler_view", ScreenBounds(0, 100, 1000, 900),
                "androidx.recyclerview.widget.RecyclerView", listOf(
                    message(120, "旧回复", false), message(220, "本🈷️有空吗", true),
                    message(320, "😊", true), dynamicCard)))))
        val combinedBound = bindObservation(combined, proof, scope, "combined", 1000L)!!
        assertEquals(3, combinedBound.size)
        assertEquals(listOf(Direction.OUTGOING, Direction.INCOMING, Direction.INCOMING),
            combinedBound.map { it.direction })
        assertEquals(listOf("旧回复", "本月有空吗", null), combinedBound.map { it.qualifiedText() })
        assertEquals(Quality.NOT_TEXT, combinedBound.last().quality)
        val punctuationIncoming = this.row("punctuation-incoming", "？？？", 1, Direction.INCOMING)
        val tailEmoji = this.row("emoji-tail", "😊", 2, Direction.INCOMING, Quality.NOT_TEXT, Kind.EMOJI)
        assertEquals(listOf(punctuationIncoming), replyTargets(listOf(punctuationIncoming, tailEmoji)))
        assertTrue(allUnreadNonText(listOf(tailEmoji), 1))
    }

    @Test fun freedomAlbumRequiresSingleSelectionAndDoesNotRequireComposer() {
        fun album(title: String, count: String, duplicates: Boolean = false): PageSnapshot {
            val heading = node("tab_title", ScreenBounds(100, 0, 400, 80), "android.widget.TextView", label = title)
            val pick = node("iv_item_select", ScreenBounds(100, 100, 160, 160), "android.view.View", clickable = true)
            val finish = node("finish", ScreenBounds(800, 0, 990, 80), "android.widget.TextView",
                label = count, clickable = true)
            return page(listOf(heading, pick, finish) + if (duplicates) listOf(pick) else emptyList())
        }
        assertNotNull(ImageAlbumPage.select(album("Freedom", "发送"), true))
        assertNull(ImageAlbumPage.select(album("Freedom", "发送(1)"), true))
        assertNull(ImageAlbumPage.select(album("Freedom", "发送", true), true))
        assertNotNull(ImageAlbumPage.send(album("Freedom", "发送（1）")))
        assertNull(ImageAlbumPage.send(album("Freedom", "发送(2)")))
        assertNull(ImageAlbumPage.send(album("相机", "发送(1)")))
        val name = node("diretory_name", ScreenBounds(20, 100, 180, 140), "android.widget.TextView", label = "Freedom")
        assertEquals(name.bounds, ImageAlbumPage.directory(page(listOf(name))))
        assertNull(ImageAlbumPage.directory(page(listOf(name, name))))
    }

    @Test fun imageAppendProofRequiresNewExactOutgoingAndLocalStatus() {
        fun raw(id: String?, type: String, bounds: ScreenBounds, children: List<NodeSnapshot> = emptyList(),
                text: String? = null, click: Boolean = false, row: Int? = null, count: Int? = null,
                focus: Boolean? = null, action: Boolean? = null) =
            NodeSnapshot("android.widget.$type", id?.let { "com.immomo.momo:id/$it" }, text, null, bounds,
                true, click, children, false, enabled = true, rowCount = count, rowIndex = row,
                rowSpan = row?.let { 1 }, columnIndex = row?.let { 0 }, columnSpan = row?.let { 1 },
                focusable = focus, hasClickAction = action)
        fun message(i: Int, image: Boolean, incoming: Boolean = false, failed: Boolean = false,
                    direct: Boolean = false, sending: Boolean = false, unknown: Boolean = false,
                    conflict: Boolean = false, text: String = "原消息"): NodeSnapshot {
            val top = 100 + 180 * i
            val row = ScreenBounds(0, top, 1000, top + 170)
            val content = ScreenBounds(80, top + 5, 900, top + 165)
            val bubble = ScreenBounds(120, top + 10, 640, top + 155)
            val avatar = raw(if (incoming) "message_iv_avatar_container" else "message_layout_avatarcontainer",
                "RelativeLayout", ScreenBounds(910, top + 5, 980, top + 75))
            val body = raw(if (image) "image_content" else "message_tv_layouttextview",
                if (image) "ImageView" else "TextView", bubble, text = if (image) null else text, click = image)
            val progress = raw("progress_text", "TextView", ScreenBounds(140, top + 30, 230, top + 60), text = "37%")
            val bodies = listOf(body) + if (sending || conflict) listOf(progress) else emptyList()
            val container = raw("message_layout_messagecontainer", "FrameLayout", bubble, bodies)
            val iconBox = ScreenBounds(650, top + 20, 730, top + 100)
            val icon = raw("iv_message_status", "ImageView", iconBox, click = failed, focus = failed, action = failed)
            val animation = raw("iv_message_status_svga", "ImageView", iconBox)
            val status = raw("message_status_view", "FrameLayout", iconBox, when {
                sending -> emptyList()
                unknown -> listOf(icon)
                else -> listOf(icon, animation)
            })
            val payload = raw("message_content_layout", "RelativeLayout", content,
                (if (direct) bodies else listOf(container)) + if (image) listOf(status) else emptyList())
            return raw("message_root", "RelativeLayout", row, listOf(avatar, payload), row = i)
        }
        fun chat(count: Int, vararg rows: NodeSnapshot): PageSnapshot {
            val list = NodeSnapshot("androidx.recyclerview.widget.RecyclerView",
                "com.immomo.momo:id/message_chat_recycler_view", null, null, ScreenBounds(0, 90, 1000, 900),
                true, false, rows.toList(), false, enabled = true, rowCount = count)
            val avatar = raw("chat_toolbar_avatar", "ImageView", ScreenBounds(900, 0, 980, 70), click = true)
            return page(listOf(avatar, list))
        }
        fun notice(i: Int): NodeSnapshot {
            val top = 100 + 180 * i
            val box = ScreenBounds(0, top, 1000, top + 170)
            return raw(null, "LinearLayout", box, listOf(
                raw("message_tv_noticemessage", "TextView", box, text = "提示")), row = i)
        }
        val old = message(0, false)
        val baseline = checkNotNull(ImageSendEvidence.baseline(chat(1, old)))
        assertNull(ImageSendEvidence.appended(chat(1, old), baseline))
        assertNull(ImageSendEvidence.appended(chat(2, old, message(1, true, incoming = true)), baseline))
        assertEquals(ImageSendEvidence.Status.SUCCESS,
            ImageSendEvidence.appended(chat(2, old, message(1, true)), baseline)?.status)
        assertEquals(ImageSendEvidence.Status.FAILED,
            ImageSendEvidence.appended(chat(2, old, message(1, true, failed = true)), baseline)?.status)
        assertNull(ImageSendEvidence.appended(chat(3, old, message(2, true)), baseline))
        assertNull(ImageSendEvidence.appended(chat(3, old, message(1, true), message(2, true)), baseline))
        // Captured PP-DEV layout: direct ImageView, no composer/emotes or messagecontainer.
        assertEquals(ImageSendEvidence.Status.SUCCESS,
            ImageSendEvidence.appended(chat(2, old, message(1, true, direct = true)), baseline)?.status)
        assertEquals(ImageSendEvidence.Status.FAILED,
            ImageSendEvidence.appended(chat(2, old, message(1, true, direct = true, failed = true)), baseline)?.status)
        assertEquals(ImageSendEvidence.Status.SENDING,
            ImageSendEvidence.appended(chat(2, old, message(1, true, direct = true, sending = true)), baseline)?.status)
        assertEquals(ImageSendEvidence.Status.UNKNOWN,
            ImageSendEvidence.appended(chat(2, old, message(1, true, direct = true, unknown = true)), baseline)?.status)
        assertNull(ImageSendEvidence.appended(chat(2, old, message(1, true, direct = true, conflict = true)), baseline))
        assertNull(ImageSendEvidence.appended(chat(3, message(0, false, text = "历史变化"), message(1, true)), baseline))
        assertNull(ImageSendEvidence.appended(chat(3, old, message(1, true), message(1, false)), baseline))
        assertEquals(1, ImageSendEvidence.appended(chat(3, old, message(1, true), notice(2)), baseline)?.index)
        val withNotice = checkNotNull(ImageSendEvidence.baseline(chat(2, old, notice(1))))
        assertEquals(1, withNotice.start)
        assertEquals(1, ImageSendEvidence.appended(chat(3, old, message(1, true), notice(2)), withNotice)?.index)
        assertEquals(2, ImageSendEvidence.appended(chat(4, old, message(1, true, incoming = true, direct = true),
            message(2, true, direct = true), message(3, false, incoming = true)), baseline)?.index)
        val noRows = checkNotNull(ImageSendEvidence.baseline(chat(30)))
        assertEquals(30, noRows.count)
        val restored = checkNotNull(ImageSendEvidence.restore(ImageSendEvidence.checkpoint("text-boundary", baseline)))
        assertEquals(ImageSendEvidence.Status.SUCCESS,
            ImageSendEvidence.appended(chat(2, old, message(1, true)), restored)?.status)
        assertNull(ImageSendEvidence.appended(chat(2, message(0, false, text = "替换正文"), message(1, true)), restored))
        assertNull(ImageSendEvidence.appended(chat(2, message(1, true)), restored))
        assertEquals(2, ImageSendEvidence.appended(chat(4, old,
            message(1, true, incoming = true), message(2, true), message(3, false, incoming = true)), restored)?.index)
        val mediaBaseline = checkNotNull(ImageSendEvidence.baseline(chat(1, message(0, true))))
        val mediaRestored = checkNotNull(ImageSendEvidence.restore(ImageSendEvidence.checkpoint("media-boundary", mediaBaseline)))
        // Same-kind media has no distinguishing content revision; a replacement
        // cannot be accepted just because its row structure and digest match.
        assertNull(ImageSendEvidence.appended(chat(2, message(0, true, direct = true), message(1, true)), mediaRestored))
        assertNull(ImageSendEvidence.appended(chat(2, message(0, true), message(1, true)), mediaBaseline))
    }

    @Test fun imageRetryDialogRequiresExactOwnedControlsAndNoConflictingOverlay() {
        val screen = ScreenBounds(0, 0, 1000, 1000)
        val panel = ScreenBounds(100, 300, 900, 700)
        val confirm = ScreenBounds(550, 580, 850, 650)
        fun button(id: String, label: String, box: ScreenBounds, action: Boolean = true) =
            NodeSnapshot("android.widget.Button", id, label, null, box, true, true, emptyList(), false,
                enabled = true, hasClickAction = action)
        fun dialog(label: String = "重发该消息？", duplicate: Boolean = false, extra: Boolean = false,
                   action: Boolean = true): PageSnapshot {
            val body = NodeSnapshot("android.widget.TextView", "android:id/message", label, null,
                ScreenBounds(200, 420, 800, 480), true, false, emptyList(), false, enabled = true)
            val ok = button("android:id/button1", "确认", confirm, action)
            val buttons = node("buttons", ScreenBounds(150, 550, 870, 680), "android.widget.LinearLayout",
                listOf(button("android:id/button2", "取消", ScreenBounds(150, 580, 450, 650)), ok) +
                    if (duplicate) listOf(ok) else emptyList())
            val root = node("parentPanel", panel, "androidx.appcompat.widget.LinearLayoutCompat", listOf(
                node("alertTitle", ScreenBounds(200, 330, 800, 390), "android.widget.TextView", label = "提示"), body, buttons))
            val initial = page(listOf(root) + if (extra) listOf(node("ad", screen, "android.widget.TextView", label = "广告")) else emptyList())
            return initial
        }
        assertEquals(confirm, ImageSendEvidence.retryConfirm(dialog()))
        assertNull(ImageSendEvidence.retryConfirm(dialog("删除该消息？")))
        assertNull(ImageSendEvidence.retryConfirm(dialog(duplicate = true)))
        assertNull(ImageSendEvidence.retryConfirm(dialog(extra = true)))
        assertNull(ImageSendEvidence.retryConfirm(dialog(action = false)))
        assertNull(ImageSendEvidence.retryConfirm(dialog().copy(partialReason = ReadRejection.BUDGET_NODES)))
    }

    @Test fun imageAttemptCheckpointRetainsOnlyBoundaryAcrossRestart() {
        val boundary = ImageSendEvidence.Boundary(com.freedom.message.api.MessageDirection.OUTGOING,
            com.freedom.message.api.MessageKind.TEXT, messageHash("原消息"))
        val baseline = ImageSendEvidence.Baseline(8, 7, boundary)
        val checkpoint = ImageSendEvidence.checkpoint("child-id", baseline)
        assertEquals(baseline, ImageSendEvidence.restore(checkpoint))
        assertFalse(checkpoint.contains("原消息"))
        assertNull(ImageSendEvidence.restore("bad"))
        assertNull(ImageSendEvidence.restore("id|1|2|||"))
        assertEquals(ImageSendEvidence.Baseline(0, 0, null),
            ImageSendEvidence.restore(ImageSendEvidence.checkpoint("empty", ImageSendEvidence.Baseline(0, 0, null))))
    }

}
