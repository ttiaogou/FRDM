package com.freedom.transactions.navigation

import com.freedom.accessibility.api.*
import com.freedom.transactions.page.*
import com.freedom.transactions.conversation.chatBackControl
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.runtime.api.*
import com.freedom.transactions.profile.*
import com.freedom.transactions.conversation.ConversationEntry
import com.freedom.transactions.conversation.ConversationOutcome
import com.freedom.transactions.conversation.ConversationResult
import com.freedom.transactions.conversation.createConversationTransaction
import com.freedom.transactions.message.MessageMode
import com.freedom.transactions.message.MessageRequest
import com.freedom.conversation.api.ConversationScope
import com.freedom.conversation.api.ConversationDataException
import com.freedom.conversation.api.DataError
import com.freedom.conversation.api.PrivateReplyFollowUps
import com.freedom.transactions.conversation.InterceptionTransaction
import com.freedom.transactions.conversation.ImageSendTransaction
import com.freedom.transactions.message.ImageSendEvidence
import com.freedom.transactions.conversation.chatSurface
import com.freedom.transactions.conversation.matchesOrigin
import com.freedom.transactions.conversation.matchesMessageTarget
import com.freedom.transactions.conversation.nextPrivateFollowUp
import com.freedom.gesture.api.*
import com.freedom.core.accessibility.gesture.GestureCoordinateContext
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.runtime.control.PublicRuntimeImpl
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test

class PublicTransactionTest {
    private val screen = ScreenBounds(0, 0, 400, 800)
    private fun node(id: String, kind: String, bounds: ScreenBounds = screen, text: String? = null,
                     click: Boolean = false, long: Boolean = false, scroll: Boolean = false,
                     children: List<NodeSnapshot> = emptyList(), selected: Boolean = false,
                     editable: Boolean = false, forward: Boolean? = null, backward: Boolean? = null,
                     className: String = "android.widget.$kind") = NodeSnapshot(
        className, if (id.isBlank()) null else "$MOMO:id/$id", text, null, bounds, true,
        click, children, false, editable = editable, enabled = true, longClickable = long, scrollable = scroll,
        selected = selected, canScrollForward = forward, canScrollBackward = backward)
    private fun page(root: NodeSnapshot) = PageSnapshot(1, RuntimeGeneration(1), 1, 1,
        WindowSnapshot(1, MOMO, 1, screen, true, true), 1, root, 1)
    private fun profile(vararg fields: NodeSnapshot, scroll: Boolean = true): PageSnapshot {
        val back = node("iv_back", "ImageView", ScreenBounds(10, 10, 50, 60), click = true)
        val header = node("collapsingToolbarLayout", "FrameLayout", children = listOf(
            node("toolbar_id", "ViewGroup", children = listOf(node("rl_toolbar", "RelativeLayout", children = listOf(back))))))
        val bar = node("appbar_layout", "LinearLayout", children = listOf(header, node("tabs", "HorizontalScrollView")))
        val list = node("", "RecyclerView", ScreenBounds(0, 240, 400, 800), scroll = scroll,
            children = fields.toList())
        val root = node("root_layout", "ViewGroup", children = listOf(bar,
            node("pagertabcontent", "ViewPager", children = listOf(list))))
        return page(node("", "FrameLayout", children = listOf(root)))
    }

    @Test fun cachedEntryCannotReplaceAnAlreadyBoundContact() {
        val match = ConversationEntry("目标", null, { true }, { null }, true, {}, "12345678")
        assertEquals("12345678", match.matchedContactId)
        val same = ConversationEntry("目标", "12345678", { true }, { null }, true, {}, "12345678")
        assertEquals("12345678", same.matchedContactId)
        assertTrue(runCatching {
            ConversationEntry("目标", "87654321", { true }, { null }, true, {}, "12345678")
        }.isFailure)
        assertTrue(runCatching {
            ConversationEntry("目标", null, { true }, { null }, true, {}, " ")
        }.isFailure)
    }

    @Test fun profileEntryUsesOwnedListAvatarWithoutConversationMessages() {
        val avatar = node("chatlist_item_iv_face", "FrameLayout", ScreenBounds(10, 210, 60, 260))
        val other = node("chatlist_item_iv_face", "FrameLayout", ScreenBounds(10, 310, 60, 360), click = true)
        val row = node("item_layout", "FrameLayout", ScreenBounds(0, 200, 400, 280),
            children = listOf(avatar))
        val otherRow = node("item_layout", "FrameLayout", ScreenBounds(0, 300, 400, 380), click = true,
            children = listOf(other))
        val source = page(node("", "FrameLayout", children = listOf(row, otherRow)))
        var locations = 0
        val entry = ConversationEntry("目标", null, { true }, {
            locations++
            ConversationEntry.Selection(row, avatar)
        }, true, {})
        assertNull(chatSurface(source))
        assertEquals(avatar.bounds, entry.avatarBounds(source))
        assertEquals(1, locations)
        assertEquals(row.bounds, entry.entryBounds(source, checkNotNull(PageTree.read(source, requireText = false))))
        assertEquals(2, locations)
        val narrow = ScreenBounds(70, 220, 380, 260)
        val greeting = ConversationEntry("目标", null, { true }, {
            ConversationEntry.Selection(row, region = narrow)
        }, false, {})
        assertEquals(narrow, greeting.entryBounds(source, checkNotNull(PageTree.read(source, requireText = false))))
        assertNull(greeting.avatarBounds(source))
        val outside = ConversationEntry("目标", null, { true }, {
            ConversationEntry.Selection(row, region = otherRow.bounds)
        }, false, {})
        assertNull(outside.entryBounds(source, checkNotNull(PageTree.read(source, requireText = false))))
        val wrong = ConversationEntry("目标", null, { true }, { ConversationEntry.Selection(row, other) }, true, {})
        assertNull(wrong.avatarBounds(source))
        val absent = ConversationEntry("目标", null, { true }, { ConversationEntry.Selection(row) }, true, {})
        assertNull(absent.avatarBounds(source))
        assertNull(entry.avatarBounds(source.copy(partialReason = ReadRejection.BUDGET_NODES)))
        assertNull(entry.avatarBounds(page(node("", "FrameLayout", children = listOf(otherRow)))))
    }

    @Test fun profileIdRequiresRealLabelOrObservedNameIconHierarchy() {
        val number = node("name", "TextView", ScreenBounds(20, 300, 160, 330), "12345678")
        assertNull(profileId(checkNotNull(profileSurface(profile(number)))).value)
        val icon = node("icon", "ImageView", ScreenBounds(160, 300, 190, 330))
        val parent = node("", "LinearLayout", ScreenBounds(0, 280, 400, 350), click = true, long = true,
            children = listOf(number, icon))
        assertEquals("12345678", profileId(checkNotNull(profileSurface(profile(parent)))).value)
        val untrusted = node("", "LinearLayout", ScreenBounds(0, 280, 400, 350), click = true,
            children = listOf(number, icon))
        assertNull(profileId(checkNotNull(profileSurface(profile(untrusted)))).value)
        val labelled = node("label", "TextView", ScreenBounds(20, 370, 200, 400), "陌陌号：87654321")
        val conflict = profileId(checkNotNull(profileSurface(profile(parent, labelled))))
        assertTrue(conflict.conflict)
        assertNull(conflict.value)
    }

    @Test fun capturedProfileIdentityAndDynamicCompletionRemainIndependent() {
        val captured = ProfileResult(ProfileOutcome.CAPTURED, "12345678")
        assertEquals(ChildResult.Status.COMPLETED, captured.completion().status)
        for (status in listOf(ChildResult.Status.FAILED, ChildResult.Status.CANCELLED, ChildResult.Status.UNKNOWN)) {
            val dynamic = ChildResult(status, true, "DYNAMIC_RESULT")
            val result = ProfileResult(ProfileOutcome.CAPTURED, "12345678", dynamicResult = dynamic)
            assertEquals(ProfileOutcome.CAPTURED, result.outcome)
            assertEquals("12345678", result.contactId)
            assertSame(dynamic, result.dynamicResult)
            assertEquals(ChildResult.Status.FAILED, result.completion().status)
            assertEquals("PROFILE_DYNAMICS_" + status.name, result.completion().reason)
        }
        val success = ProfileResult(ProfileOutcome.CAPTURED, "12345678",
            dynamicResult = ChildResult(ChildResult.Status.COMPLETED, true))
        assertEquals(ChildResult.Status.COMPLETED, success.completion().status)
        assertEquals(ChildResult.Status.FAILED, ProfileResult(ProfileOutcome.CONFLICT).completion().status)
    }

    @Test fun profileFingerprintDoesNotDependOnIdAndScrollExcludesFixedActions() {
        val fixed = node("", "TextView", ScreenBounds(20, 620, 180, 660), "对话")
        val surface = checkNotNull(profileSurface(profile(fixed)))
        assertNull(profileId(surface).value)
        assertEquals(ScreenBounds(0, 240, 400, 620), profileViewport(surface))
        assertEquals(profileViewport(surface), profileViewport(checkNotNull(profileSurface(profile(fixed, scroll = false)))))
        assertNull(profileSurface(page(node("pagertabcontent", "ViewPager"))))
    }

    @Test fun returnControlsRequirePageContextAndUniqueClickableTarget() {
        val profile = checkNotNull(PageTree.read(profile()))
        assertEquals(ScreenBounds(10, 10, 50, 60), profileBackControl(profile))
        assertNull(chatBackControl(profile))
        val flattened = page(node("", "FrameLayout", children = listOf(
            node("appbar_layout", "LinearLayout"),
            node("tabs", "HorizontalScrollView"),
            node("iv_back", "ImageView", ScreenBounds(10, 10, 50, 60))
        )))
        assertNotNull(profileSurface(flattened))
        assertEquals(ScreenBounds(10, 10, 50, 60), profileBackControl(checkNotNull(PageTree.read(flattened))))
        val wrong = node("iv_back", "ImageView", ScreenBounds(10, 10, 50, 60), click = true)
        assertNull(profileBackControl(checkNotNull(PageTree.read(page(node("", "FrameLayout", children = listOf(wrong)))))))
        val button = node("", "ImageButton", ScreenBounds(10, 10, 50, 60))
        val chat = page(node("appbar_id", "FrameLayout", children = listOf(
            node("toolbar_id", "ViewGroup", children = listOf(button)))))
        assertEquals(button.bounds, chatBackControl(checkNotNull(PageTree.read(chat))))
        val flatChat = page(node("toolbar_id", "ViewGroup", children = listOf(button)))
        assertEquals(button.bounds, chatBackControl(checkNotNull(PageTree.read(flatChat))))
        val two = page(node("appbar_id", "FrameLayout", children = listOf(
            node("toolbar_id", "ViewGroup", children = listOf(button, button)))))
        assertNull(chatBackControl(checkNotNull(PageTree.read(two))))
    }

    @Test fun completeLargePageRetainsNavigationAndComposerEvidence() {
        var deep = node("", "View")
        repeat(40) { deep = node("", "FrameLayout", children = listOf(deep)) }
        val back = node("", "ImageButton", ScreenBounds(10, 10, 50, 60), click = true)
        val header = node("appbar_id", "FrameLayout", children = listOf(
            node("toolbar_id", "ViewGroup", children = listOf(back))))
        val editor = node("message_ed_msgeditor", "EditText", ScreenBounds(20, 700, 300, 760), editable = true)
        val send = node("message_btn_sendtext", "Button", ScreenBounds(310, 700, 390, 760), click = true)
        val composer = node("editor_layout", "LinearLayout", children = listOf(editor, send))
        val large = page(node("", "FrameLayout", children = listOf(header, composer, deep) +
            List(1200) { node("", "View") }))
        assertEquals(back.bounds, chatBackControl(checkNotNull(PageTree.read(large))))
        assertEquals(send.bounds, com.freedom.transactions.message.MomoComposer.resolve(large)?.send)
        val partial = large.copy(partialReason = ReadRejection.BUDGET_DEPTH)
        assertNull(PageTree.read(partial))
        assertNull(com.freedom.transactions.message.MomoComposer.resolve(partial))
    }

    @Test fun inboxWorkspaceIgnoresOnlyProvenExcludedBranchOmissions() {
        fun sampled(id: String, kind: String, index: Int, children: List<NodeSnapshot> = emptyList(),
                    count: Int = children.size, truncated: Boolean = false, editable: Boolean = false,
                    gaps: List<NodeSnapshot.ChildGap> = emptyList(), text: String? = null,
                    selected: Boolean = false, click: Boolean = false): NodeSnapshot =
            NodeSnapshot("android.widget.$kind", "$MOMO:id/$id", text, null, screen, true,
                click, children, truncated, editable = editable, enabled = true, selected = selected,
                originalChildCount = count, indexInParent = index,
                classNameRead = NodeSnapshot.FieldRead.COMPLETE, viewIdRead = NodeSnapshot.FieldRead.COMPLETE,
                textRead = if (editable) NodeSnapshot.FieldRead.SUPPRESSED else NodeSnapshot.FieldRead.COMPLETE,
                contentDescriptionRead = if (editable) NodeSnapshot.FieldRead.SUPPRESSED else NodeSnapshot.FieldRead.COMPLETE,
                childGaps = gaps)
        val list = sampled("recyclerview", "RecyclerView", 0)
        val pager = sampled("pagertabcontent", "ViewPager", 0, listOf(list))
        val bottom = sampled("maintab_layout_chat", "FrameLayout", 1, selected = true, click = true)
        val gap = listOf(NodeSnapshot.ChildGap(0, 1, ReadRejection.NODE_UNAVAILABLE))
        val excluded = sampled("editor", "EditText", 2, count = 1, truncated = true, editable = true, gaps = gap)
        fun partial(children: List<NodeSnapshot>) = page(sampled("root", "FrameLayout", -1, children,
            truncated = true)).copy(partialReason = ReadRejection.NODE_UNAVAILABLE,
            windowRevisionAfterCapture = 1L, windowRevisionAtDeliveryCheck = 1L)
        val snapshot = partial(listOf(pager, bottom, excluded))
        val workspace = checkNotNull(messageInboxWorkspace(snapshot))
        assertSame(list, workspace.first)
        assertFalse(workspace.second.any { it.first === excluded })
        assertNull(messageInboxWorkspace(snapshot.copy(windowRevisionAtDeliveryCheck = 2L)))
        assertNull(messageInboxWorkspace(snapshot.copy(windowRevisionAfterCapture = null,
            windowRevisionAtDeliveryCheck = null)))
        assertNull(messageInboxWorkspace(snapshot.copy(partialReason = ReadRejection.STALE)))
        val arbitrary = sampled("other", "FrameLayout", 2, count = 1, truncated = true, gaps = gap)
        assertNull(messageInboxWorkspace(partial(listOf(pager, bottom, arbitrary))))
        val rowGap = sampled("editor", "EditText", 0, count = 1, truncated = true, editable = true, gaps = gap)
        val incompleteList = sampled("recyclerview", "RecyclerView", 0, listOf(rowGap), truncated = true)
        val incompletePager = sampled("pagertabcontent", "ViewPager", 0, listOf(incompleteList), truncated = true)
        assertNull(messageInboxWorkspace(partial(listOf(incompletePager, bottom, excluded))))
        val duplicate = sampled("pagertabcontent", "ViewPager", 3, listOf(
            sampled("recyclerview", "RecyclerView", 0)))
        assertNull(messageInboxWorkspace(partial(listOf(pager, bottom, excluded, duplicate))))
        val greeting = sampled("tablayout_id", "FrameLayout", 3, listOf(
            sampled("tab_title", "TextView", 0, text = "招呼", selected = true)))
        assertNull(messageInboxWorkspace(partial(listOf(pager, bottom, excluded, greeting))))
    }

    @Test fun pageTreePreservesOnlyProvenExcludedDescendantOmissions() {
        fun sampled(id: String, kind: String, index: Int, children: List<NodeSnapshot> = emptyList(),
                    count: Int = children.size, truncated: Boolean = false, editable: Boolean = false,
                    password: Boolean = false, gaps: List<NodeSnapshot.ChildGap> = emptyList(),
                    text: String? = null, bounds: ScreenBounds = screen, click: Boolean = false,
                    idRead: NodeSnapshot.FieldRead = NodeSnapshot.FieldRead.COMPLETE,
                    textRead: NodeSnapshot.FieldRead = if (editable || password) NodeSnapshot.FieldRead.SUPPRESSED
                        else NodeSnapshot.FieldRead.COMPLETE): NodeSnapshot =
            NodeSnapshot("android.widget.$kind", "$MOMO:id/$id", text, null, bounds, true, click,
                children, truncated, editable = editable, enabled = true, password = password,
                originalChildCount = count, indexInParent = index,
                classNameRead = NodeSnapshot.FieldRead.COMPLETE, viewIdRead = idRead,
                textRead = textRead,
                contentDescriptionRead = if (editable || password) NodeSnapshot.FieldRead.SUPPRESSED else NodeSnapshot.FieldRead.COMPLETE,
                childGaps = gaps)
        val bar = sampled("appbar_layout", "LinearLayout", 0)
        val tabs = sampled("tabs", "HorizontalScrollView", 1)
        val back = sampled("iv_back", "ImageView", 2, bounds = ScreenBounds(10, 10, 50, 60), click = true)
        val identity = sampled("tv_user_id", "TextView", 3, text = "12345678")
        val gap = listOf(NodeSnapshot.ChildGap(0, 1, ReadRejection.NODE_UNAVAILABLE))
        val editor = sampled("editor", "EditText", 4, count = 1, truncated = true, editable = true, gaps = gap)
        fun partial(excluded: NodeSnapshot, extra: List<NodeSnapshot> = emptyList()) =
            page(sampled("root", "FrameLayout", -1, listOf(bar, tabs, back, identity, excluded) + extra,
                truncated = true)).copy(partialReason = ReadRejection.NODE_UNAVAILABLE,
                    windowRevisionAfterCapture = 1L, windowRevisionAtDeliveryCheck = 1L)

        val snapshot = partial(editor)
        val surface = checkNotNull(profileSurface(snapshot))
        assertEquals(back.bounds, profileBackControl(surface.tree))
        assertEquals("12345678", profileId(surface).value)
        val offWindow = sampled("decoration", "TextView", 5, truncated = true, text = "prefix",
            bounds = ScreenBounds(-10, 20, 50, 60), textRead = NodeSnapshot.FieldRead.TRUNCATED)
        assertEquals("12345678", profileId(checkNotNull(profileSurface(partial(editor, listOf(offWindow))))).value)
        val relevant = sampled("decoration", "TextView", 5, truncated = true, text = "prefix",
            bounds = ScreenBounds(10, 20, 50, 60), textRead = NodeSnapshot.FieldRead.TRUNCATED)
        assertNull(profileSurface(partial(editor, listOf(relevant))))
        assertNotNull(profileSurface(partial(editor, listOf(relevant)), requireText = false))
        val geometryOnly = checkNotNull(profileShell(partial(editor, listOf(relevant)), requireText = false))
        assertSame(geometryOnly, profileSurface(geometryOnly, requireText = false))
        assertNull(profileSurface(geometryOnly))
        val originalShell = checkNotNull(profileShell(snapshot, requireText = false))
        assertSame(originalShell, profileSurface(originalShell))
        assertEquals("12345678", profileId(originalShell).value)
        val editorEntry = surface.tree.entries.single { it.node === editor }
        assertFalse(surface.tree.usable(editorEntry))
        val protected = sampled("password", "EditText", 4, count = 1, truncated = true, password = true, gaps = gap)
        val protectedTree = checkNotNull(PageTree.read(partial(protected)))
        assertFalse(protectedTree.entries.any { it.node === protected })

        val ordinary = sampled("other", "FrameLayout", 4, count = 1, truncated = true, gaps = gap)
        assertNull(PageTree.read(partial(ordinary)))
        val unknownGap = sampled("editor", "EditText", 4, count = 1, truncated = true, editable = true)
        assertNull(PageTree.read(partial(unknownGap)))
        val unknownId = sampled("editor", "EditText", 4, count = 1, truncated = true, editable = true,
            gaps = gap, idRead = NodeSnapshot.FieldRead.UNKNOWN)
        assertNull(PageTree.read(partial(unknownId)))
        val staleGap = sampled("editor", "EditText", 4, count = 1, truncated = true, editable = true,
            gaps = listOf(NodeSnapshot.ChildGap(0, 1, ReadRejection.STALE)))
        assertNull(PageTree.read(partial(staleGap)))
        assertNull(PageTree.read(snapshot.copy(windowRevisionAtDeliveryCheck = 2L)))
        assertNull(PageTree.read(snapshot.copy(windowRevisionAfterCapture = null, windowRevisionAtDeliveryCheck = null)))
        assertNull(PageTree.read(snapshot.copy(partialReason = ReadRejection.STALE)))

        val duplicate = sampled("iv_back", "ImageView", 5, bounds = back.bounds, click = true)
        assertNull(profileBackControl(checkNotNull(PageTree.read(partial(editor, listOf(duplicate))))))
        val conflictingId = sampled("tv_user_id", "TextView", 5, text = "87654321")
        val conflict = profileId(checkNotNull(profileSurface(partial(editor, listOf(conflictingId)))))
        assertTrue(conflict.conflict)
        assertNull(conflict.value)
        val foreign = sampled("knock_web_mk_container", "FrameLayout", 5)
        assertNull(profileSurface(partial(editor, listOf(foreign))))
    }

    @Test fun onlyExplicitNotDispatchedReopensAnActionStep() {
        val step = ActionStep()
        step.reserve()
        step.settle(GestureStatus.UNKNOWN)
        assertTrue(step.submitted)
        step.settle(GestureStatus.CANCELLED)
        assertTrue(step.submitted)
        step.settle(GestureStatus.NOT_DISPATCHED)
        assertFalse(step.submitted)
        step.reserve()
        step.settle(GestureStatus.COMPLETED)
        assertTrue(step.submitted)
    }

    @Test fun ambiguousSubmissionKeepsActionReservedUntilVerifiedReturnRecovery() {
        val step = ActionStep()
        step.reserve()
        assertEquals(GestureStatus.NOT_DISPATCHED, step.reject(ActionStep.Reason.ACTION_CHANNEL_BUSY))
        assertFalse(step.submitted)
        step.reserve()
        step.settle(GestureStatus.UNKNOWN)
        assertTrue(step.submitted)
        step.reset()
        assertFalse(step.submitted)
        step.reserve()
        assertEquals(GestureStatus.NOT_DISPATCHED, step.reject(ActionStep.Reason.STALE_PAGE))
        assertFalse(step.submitted)
    }

    @Test fun transactionActionKeepsExactLateReceiptAndRetiresOnlyLocalCheckpoint() {
        val status = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
            AccessibilityTarget(MOMO), 1, 1, true, windowRevision = 1)
        val evidence = com.freedom.accessibility.api.PageSnapshot(
            WindowSnapshot(1, MOMO, 1, screen, true, true), node("", "FrameLayout"),
            1, 1, status, status)
        val fresh = evidence.copy(version = 2)
        var actualStatus = status
        var actualPage = fresh
        var windowAllowed = true
        var taskCurrent = true
        val waits = mutableListOf<TransactionAction.WaitFact>()
        val submitted = mutableListOf<String>()
        val cancelled = mutableListOf<String>()
        val listeners = mutableMapOf<String, GestureListener>()
        val guards = mutableMapOf<String, GestureRequestGuard>()
        val platform = java.lang.reflect.Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
            arrayOf(AccessibilityClient::class.java)) { _, method, args ->
            when (method.name) {
                "status" -> actualStatus
                "readPage" -> AccessibilityReadResult.Success(actualPage)
                "validateActionWindow" -> {
                    assertEquals(evidence.window, args[0])
                    assertNull(args[2])
                    if (windowAllowed) AccessibilityReadResult.Success(null)
                    else AccessibilityReadResult.Rejected(ReadRejection.STALE)
                }
                else -> error("Unexpected platform call: " + method.name)
            }
        } as AccessibilityClient
        val rect = com.freedom.core.accessibility.api.ScreenRect(10, 10, 50, 60)
        fun request(id: String) = GestureIntentRequest(id, GestureIntent.Tap(rect, rect, 90L),
            com.freedom.core.accessibility.gesture.GestureExecutionContext(GestureCoordinateContext(0, 400, 800, 1f, 0)))
        val late = ActionStep()
        val current = ActionStep()
        val tool = object : GestureApi {
            override fun submit(request: GestureIntentRequest, guard: GestureRequestGuard,
                                listener: GestureListener): Boolean {
                submitted += request.id
                listeners[request.id] = listener
                guards[request.id] = guard
                if (request.id == "retired") Thread.currentThread().interrupt()
                if (request.id == "next") {
                    listeners.getValue("late").onResult(GestureResult(request.id, GestureStatus.CANCELLED))
                    assertEquals(GestureStatus.COMPLETED, late.status)
                    listener.onResult(GestureResult("wrong", GestureStatus.COMPLETED))
                    assertNull(current.status)
                    assertTrue(guard.dispatchIfAllowed(request, rect, 0) { true })
                    listener.onResult(GestureResult(request.id, GestureStatus.COMPLETED))
                    listener.onResult(GestureResult(request.id, GestureStatus.CANCELLED))
                }
                if (request.id.startsWith("denied")) {
                    assertFalse(guard.dispatchIfAllowed(request, rect, 0) { error("Unsafe dispatch") })
                    listener.onResult(GestureResult(request.id, GestureStatus.NOT_DISPATCHED, "platform_guard_denied"))
                }
                return true
            }
            override fun cancel(id: String): Boolean { cancelled += id; return true }
            override fun close() = Unit
        }
        val consumer = TransactionAction(platform, tool) { waits += it }
        val live = { taskCurrent }
        assertEquals(GestureStatus.UNKNOWN, consumer.submit(live, evidence, request("late"), late) { screen })
        assertTrue(late.submitted)
        assertNull("A local timeout is not a physical receipt", late.status)
        assertEquals(listOf(true to "AWAIT_ACTION_RECEIPT", false to "ACTION_RECEIPT_TIMEOUT"),
            waits.map { it.started to it.reason })
        assertTrue(waits.all { it.limitMs == 8000L && it.actionId == "late" })
        assertTrue(waits.last().faultConfirmed)
        listeners.getValue("late").onResult(GestureResult("wrong", GestureStatus.COMPLETED))
        assertNull(late.status)
        consumer.retire(current)
        listeners.getValue("late").onResult(GestureResult("late", GestureStatus.COMPLETED))
        assertEquals(GestureStatus.COMPLETED, late.status)
        consumer.retire(late)
        assertEquals(GestureStatus.COMPLETED, consumer.submit(live, evidence, request("next"), current) {
            assertSame(fresh, it)
            screen
        })
        assertEquals(listOf("late", "next"), submitted)
        assertEquals(GestureStatus.COMPLETED, current.status)
        assertEquals(2, waits.size)
        assertTrue(current.submitted)
        consumer.clearReturnCheckpoint(current)
        assertFalse(current.submitted)
        listeners.getValue("next").onResult(GestureResult("next", GestureStatus.COMPLETED))
        assertNull(current.status)
        val retired = ActionStep()
        try {
            consumer.submit(live, evidence, request("retired"), retired) { screen }
            fail("Expected interrupted receipt wait")
        } catch (_: InterruptedException) {
            assertTrue(retired.submitted)
            assertNull(retired.status)
        } finally {
            Thread.interrupted()
        }
        consumer.retire(retired)
        listeners.getValue("retired").onResult(GestureResult("retired", GestureStatus.NOT_DISPATCHED))
        assertTrue("Retirement is local, not proof of non-dispatch", retired.submitted)
        assertNull(retired.status)
        assertTrue(cancelled.contains("retired"))

        // Real new page, changed target, draft and window-obstruction boundaries.
        fun denied(id: String, reason: ActionStep.Reason, draft: ((com.freedom.accessibility.api.PageSnapshot) -> Boolean)? = null,
                   locator: (com.freedom.accessibility.api.PageSnapshot) -> ScreenBounds?) {
            val step = ActionStep()
            assertEquals(GestureStatus.NOT_DISPATCHED, consumer.submit(live, evidence, request(id),
                step, draft, locator))
            assertEquals(reason, step.rejection)
            assertFalse(step.submitted)
            assertEquals("platform_guard_denied", step.receipt?.reason)
        }
        denied("denied-target", ActionStep.Reason.TARGET_CHANGED) { ScreenBounds(100, 100, 200, 200) }
        denied("denied-draft", ActionStep.Reason.DRAFT_CHANGED, { false }) { screen }
        windowAllowed = false
        denied("denied-window", ActionStep.Reason.WINDOW_REJECTED) { screen }
        windowAllowed = true
        actualPage = fresh.copy(finishedStatus = status.copy(windowRevision = 2))
        denied("denied-stale", ActionStep.Reason.STALE_PAGE) { screen }
        actualPage = fresh
        taskCurrent = false
        val stopped = ActionStep()
        assertEquals(GestureStatus.NOT_DISPATCHED, consumer.submit(live, evidence, request("stopped"), stopped) { screen })
        assertFalse(stopped.submitted)
        assertFalse(submitted.contains("stopped"))
        assertFalse(guards.getValue("retired").dispatchIfAllowed(request("retired"), rect, 0) { error("Retired dispatch") })
    }

    @Test fun builtInReturnParsesPreparationOnceAndRechecksFreshControlIndependently() {
        for (chat in listOf(true, false)) {
            val locate: (PageTree) -> ScreenBounds? = if (chat) ::chatBackControl else ::profileBackControl
            val originalBounds = ScreenBounds(10, 10, 50, 60)
            val changedBounds = ScreenBounds(20, 20, 55, 65)
            class CountedChildren(private val nodes: List<NodeSnapshot>) : AbstractList<NodeSnapshot>() {
                var traversals = 0
                    private set
                override val size get() = nodes.size
                override fun get(index: Int) = nodes[index]
                override fun iterator(): Iterator<NodeSnapshot> {
                    traversals++
                    return nodes.iterator()
                }
            }
            fun sample(bounds: List<ScreenBounds>, version: Long): Pair<PageSnapshot, CountedChildren> {
                val controls = bounds.map { region ->
                    if (chat) node("back", "ImageButton", region, click = true)
                    else node("iv_back", "ImageView", region, click = true)
                }
                val branch = if (chat) node("toolbar_id", "ViewGroup", children = controls)
                    else node("rl_toolbar", "RelativeLayout", children = controls)
                val root = node("root", "FrameLayout", children = listOf(branch))
                // NodeSnapshot copies constructor lists. Install a read-only counting
                // list over the already detached children only in this JVM fixture.
                val counted = CountedChildren(root.children)
                val field = NodeSnapshot::class.java.getDeclaredField("children")
                field.isAccessible = true
                field.set(root, counted)
                assertSame(counted, root.children)
                assertEquals(0, counted.traversals)
                return page(root).copy(version = version) to counted
            }
            // Positive control: the counter detects the old two-walk behavior.
            val (probe, probeReads) = sample(listOf(originalBounds), 1)
            assertNotNull(PageTree.read(probe, requireText = false))
            assertNotNull(PageTree.read(probe, requireText = false))
            assertEquals(2, probeReads.traversals)
            for ((initialBounds, freshBounds) in listOf(
                listOf(originalBounds) to listOf(originalBounds),
                listOf(originalBounds) to listOf(changedBounds),
                listOf(originalBounds) to emptyList(),
                listOf(originalBounds) to listOf(originalBounds, changedBounds),
                listOf(originalBounds, changedBounds) to listOf(originalBounds)
            )) {
                val (initial, initialReads) = sample(initialBounds, 1)
                val (fresh, freshReads) = sample(freshBounds, 2)
                val auth = OperationLease::class.java.getDeclaredConstructor(String::class.java,
                    RuntimeGeneration::class.java, String::class.java)
                    .newInstance("return-test", initial.generation, "return-test")
                var submissions = 0
                val facts = mutableListOf<String>()
                val gateway = java.lang.reflect.Proxy.newProxyInstance(PublicRuntime::class.java.classLoader,
                    arrayOf(PublicRuntime::class.java)) { _, method, args ->
                    when (method.name) {
                        "isCurrent" -> args[0] === auth
                        "requestPage" -> if (args[0] === auth) AccessibilityReadResult.Success(initial)
                            else AccessibilityReadResult.Rejected(ReadRejection.STALE)
                        "isPageCurrent" -> args[0] === auth && args[1] === initial
                        "gestureCoordinates" -> GestureCoordinateContext(0, 400, 800, 1f, 0)
                        "submitAction" -> {
                            submissions++
                            assertEquals(initial.version, args[1])
                            val request = args[2] as GestureIntentRequest
                            val tap = request.intent as GestureIntent.Tap
                            assertEquals(originalBounds.left, tap.targetBounds.left)
                            assertEquals(originalBounds.right, tap.targetBounds.right)
                            @Suppress("UNCHECKED_CAST")
                            val locate = args[4] as (PageSnapshot) -> ScreenBounds?
                            // Exercise the actual fresh locator, not a cached preparation tree.
                            assertEquals(freshBounds.singleOrNull(), locate(fresh))
                            ActionResult.Rejected(ActionResult.Reason.STALE_PAGE)
                        }
                        "reportPageFact" -> { facts += args[1] as String; Unit }
                        else -> error("Unexpected return call: " + method.name)
                    }
                } as PublicRuntime
                val nav = Navigation(gateway, TransactionAction(gateway))
                assertNull(nav.returnToComponent(auth, ActionStep(), { true }, { false },
                    { _, tree -> locate(tree) },
                    { fresh -> PageTree.read(fresh, requireText = false)?.let(locate) }))
                assertEquals("One structural traversal during preparation", 1, initialReads.traversals)
                val expectedSubmissions = if (initialBounds.size == 1) 1 else 0
                assertEquals(expectedSubmissions, submissions)
                assertEquals("Each submitted request evaluates its fresh sample separately",
                    expectedSubmissions, freshReads.traversals)
                assertEquals(if (expectedSubmissions == 0) listOf("RETURN_CONTROL_UNAVAILABLE") else emptyList<String>(), facts)
            }
        }
    }

    @Test fun navigationReadPreservesLastActualFailureWithoutPromotingPartial() {
        val initial = profile()
        val source = object : AccessibilityClient {
            override fun status() = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
                AccessibilityTarget(MOMO), 1, 1, true, 1)
            override fun subscribe(observer: AccessibilityObserver): AccessibilityReadResult<AutoCloseable> =
                AccessibilityReadResult.Success(AutoCloseable {})
            override fun eventStats(): AccessibilityReadResult<EventDeliveryStats> = error("not used")
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> = AccessibilityReadResult.Success(initial.window)
            override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                                      onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> =
                AccessibilityReadResult.Success(initial.nodes)
            override fun validateActionWindow(expected: WindowSnapshot, area: ScreenBounds,
                includeText: Boolean?): AccessibilityReadResult<NodeSnapshot?> =
                error("Read must not dispatch")
        }
        PublicRuntimeImpl(source).use { runtime ->
            val lease = AtomicReference<OperationLease?>()
            val facts = java.util.concurrent.CopyOnWriteArrayList<RuntimeFact>()
            runtime.installRuntimeFactSink { facts += it }
            val business = object : RuntimeBusiness {
                override val id = "reader"
                override fun admissionRejection(page: PageSnapshot): String? = null
                override fun execute(authorization: OperationLease): Long? {
                    lease.compareAndSet(null, authorization)
                    return null
                }
            }
            assertTrue(runtime.register(business))
            runtime.start()
            val deadline = System.nanoTime() + 5_000_000_000L
            while (lease.get() == null && System.nanoTime() < deadline) Thread.sleep(10)
            val auth = checkNotNull(lease.get())
            val current = checkNotNull(pageOrNull(runtime.requestPage(auth, PageDemand.Existing)))
            val failures = listOf(
                AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME, queryStage = "WAIT_DEADLINE"),
                AccessibilityReadResult.Rejected(ReadRejection.BUSY, queryStage = "ADMISSION"),
                AccessibilityReadResult.Partial(current.copy(partialReason = ReadRejection.BUDGET_NODES),
                    ReadRejection.BUDGET_NODES, queryStage = "TREE_TRAVERSAL"),
                AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME, queryStage = "PAGE_CAPTURE_WAIT_DEADLINE"),
                AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME, queryStage = "PAGE_CAPTURE_WAIT_DEADLINE")
            )
            var reads = 0
            val gateway = object : PublicRuntime by runtime {
                override fun requestPage(authorization: OperationAuthorization, demand: PageDemand): AccessibilityReadResult<PageSnapshot> = failures[reads++]
            }
            assertNull(Navigation(gateway, TransactionAction(gateway)).read(auth) { error("Partial/rejected read is not a confirmed page") })
            assertEquals(5, reads)
            val issue = facts.single { it.kind == RuntimeFactKind.PAGE_ISSUE &&
                it.reason == "PAGE_READ_REJECTED_BUDGET_TIME_PAGE_CAPTURE_WAIT_DEADLINE" }
            assertFalse(issue.faultConfirmed)
            assertFalse(facts.any { it.kind == RuntimeFactKind.PAGE_ISSUE &&
                it.reason == "PAGE_MATCH_UNCONFIRMED" })
            assertSame(current, pageOrNull(runtime.requestPage(auth, PageDemand.Existing)))
            assertTrue(runtime.isCurrent(auth))
        }
    }

    @Test fun navigationConsumesScopedProfileFactWithoutGrantingPartialAuthority() {
        fun sampled(id: String, kind: String, index: Int, children: List<NodeSnapshot> = emptyList(),
                    count: Int = children.size, truncated: Boolean = false, editable: Boolean = false,
                    text: String? = null, gaps: List<NodeSnapshot.ChildGap> = emptyList()) =
            NodeSnapshot("android.widget.$kind", "$MOMO:id/$id", text, null, screen, true, false,
                children, truncated, editable = editable, enabled = true,
                originalChildCount = count, indexInParent = index,
                classNameRead = NodeSnapshot.FieldRead.COMPLETE, viewIdRead = NodeSnapshot.FieldRead.COMPLETE,
                textRead = if (editable) NodeSnapshot.FieldRead.SUPPRESSED else NodeSnapshot.FieldRead.COMPLETE,
                contentDescriptionRead = if (editable) NodeSnapshot.FieldRead.SUPPRESSED else NodeSnapshot.FieldRead.COMPLETE,
                childGaps = gaps)
        val initial = profile()
        val root = sampled("root", "FrameLayout", -1, children = listOf(
            sampled("appbar_layout", "LinearLayout", 0),
            sampled("tabs", "HorizontalScrollView", 1),
            sampled("iv_back", "ImageView", 2),
            sampled("tv_user_id", "TextView", 3, text = "12345678"),
            sampled("editor", "EditText", 4, count = 1, truncated = true, editable = true,
                gaps = listOf(NodeSnapshot.ChildGap(0, 1, ReadRejection.NODE_UNAVAILABLE)))
        ), truncated = true)
        val source = object : AccessibilityClient {
            @Volatile var partial = false
            override fun status() = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
                AccessibilityTarget(MOMO), 1, 1, true, 1)
            override fun subscribe(observer: AccessibilityObserver): AccessibilityReadResult<AutoCloseable> =
                AccessibilityReadResult.Success(AutoCloseable {})
            override fun eventStats(): AccessibilityReadResult<EventDeliveryStats> = error("not used")
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> = AccessibilityReadResult.Success(initial.window)
            override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                                      onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> =
                if (partial) AccessibilityReadResult.Partial(root, ReadRejection.NODE_UNAVAILABLE,
                    queryStage = "TREE_TRAVERSAL") else AccessibilityReadResult.Success(initial.nodes)
            override fun validateActionWindow(expected: WindowSnapshot, area: ScreenBounds,
                includeText: Boolean?): AccessibilityReadResult<NodeSnapshot?> =
                error("Read-only fact must not dispatch")
        }
        PublicRuntimeImpl(source).use { runtime ->
            val lease = AtomicReference<OperationLease?>()
            val business = object : RuntimeBusiness {
                override val id = "reader"
                override fun admissionRejection(page: PageSnapshot): String? =
                    if (page.partialReason == null) null else RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN
                override fun execute(authorization: OperationLease): Long? {
                    lease.compareAndSet(null, authorization)
                    return 60_000L
                }
            }
            assertTrue(runtime.register(business))
            runtime.start()
            val deadline = System.nanoTime() + 5_000_000_000L
            while (lease.get() == null && System.nanoTime() < deadline) Thread.sleep(10)
            val auth = checkNotNull(lease.get())
            val previous = checkNotNull(pageOrNull(runtime.requestPage(auth, PageDemand.Existing)))
            source.partial = true
            var observed: PageSnapshot? = null
            val result = Navigation(runtime, TransactionAction(runtime)).readFact(auth) { sample ->
                observed = sample
                if (sample.version <= previous.version || sample.window != previous.window) null
                else profileSurface(sample)?.let(::profileId)
            }
            assertEquals("12345678", checkNotNull(result).value)
            assertFalse(result.conflict)
            val sampledPage = checkNotNull(observed)
            assertSame(root, sampledPage.nodes)
            assertEquals(ReadRejection.NODE_UNAVAILABLE, sampledPage.partialReason)
            assertEquals(true, sampledPage.sampledRevisionsUnchanged)
            assertFalse(runtime.isPageCurrent(auth, sampledPage))
            assertNull(runtime.authorizeChild(auth, sampledPage.version, object : RuntimeTransaction {
                override val id = "unconfirmed"
            }) { _, _ -> })
            assertTrue(runtime.isCurrent(auth))
        }
    }

    @Test fun selectedRowGeometryDoesNotRequireUnrelatedText() {
        val complete = NodeSnapshot.FieldRead.COMPLETE
        fun sampled(id: String, kind: String, index: Int, b: ScreenBounds = screen,
                    children: List<NodeSnapshot> = emptyList(), truncated: Boolean = false,
                    click: Boolean = false, textRead: NodeSnapshot.FieldRead = complete): NodeSnapshot =
            NodeSnapshot("android.widget.$kind", "$MOMO:id/$id", null, null, b, true,
                click, children, truncated, enabled = true, originalChildCount = children.size,
                indexInParent = index, classNameRead = complete, viewIdRead = complete,
                textRead = textRead, contentDescriptionRead = complete)
        val avatar = sampled("chatlist_item_iv_face", "FrameLayout", 0, ScreenBounds(10, 210, 60, 260), click = true)
        val row = sampled("item_layout", "FrameLayout", 0, ScreenBounds(0, 200, 400, 280), listOf(avatar), click = true)
        val other = sampled("other", "TextView", 1, truncated = true, textRead = NodeSnapshot.FieldRead.TRUNCATED)
        val snapshot = page(sampled("root", "FrameLayout", -1, children = listOf(row, other), truncated = true))
            .copy(partialReason = ReadRejection.BUDGET_FIELD, windowRevisionAfterCapture = 1L, windowRevisionAtDeliveryCheck = 1L)
        val selected = ConversationEntry("目标", null, { true }, { ConversationEntry.Selection(row, avatar) }, true, {})
        assertEquals(avatar.bounds, selected.avatarBounds(snapshot))
        assertNull(PageTree.read(snapshot))
        assertNull(selected.avatarBounds(snapshot.copy(windowRevisionAtDeliveryCheck = 2L)))
        val foreign = ConversationEntry("目标", null, { true }, { ConversationEntry.Selection(row, other) }, true, {})
        assertNull(foreign.avatarBounds(snapshot))
    }

    private fun navigationSamples(
        samples: List<PageSnapshot>,
        revokeAfter: Int? = null,
        realPause: Boolean = false,
        run: (Navigation, OperationLease) -> PageSnapshot?
    ): Pair<PageSnapshot?, Int> {
        val auth = OperationLease::class.java.getDeclaredConstructor(String::class.java,
            RuntimeGeneration::class.java, String::class.java)
            .newInstance("navigation-samples", samples.first().generation, "navigation-samples")
        var reads = 0
        var current: PageSnapshot? = null
        fun owns(value: Any?) = value === auth && (revokeAfter == null || reads < revokeAfter)
        val gateway = java.lang.reflect.Proxy.newProxyInstance(PublicRuntime::class.java.classLoader,
            arrayOf(PublicRuntime::class.java)) { _, method, args ->
            when (method.name) {
                "isCurrent" -> owns(args[0])
                "isPageCurrent" -> owns(args[0]) && args[1] === current
                "requestPage" -> {
                    current = samples.getOrNull(reads++)
                    current?.let { AccessibilityReadResult.Success(it) }
                        ?: AccessibilityReadResult.Rejected(ReadRejection.BUSY)
                }
                "reportPageFact" -> Unit
                else -> error("Unexpected navigation sample call: ${method.name}")
            }
        } as PublicRuntime
        val waits = mutableListOf<Long>()
        val navigation = if (realPause) Navigation(gateway, TransactionAction(gateway))
            else Navigation(gateway, TransactionAction(gateway)) { delay ->
                assertTrue(delay in 500L..700L)
                waits += delay
            }
        val result = run(navigation, auth)
        if (!realPause && revokeAfter == null) assertEquals((reads - 1).coerceAtLeast(0), waits.size)
        return result to reads
    }

    @Test fun navigationSettlesChangingSideWithinOriginalBudget() {
        val source = profile()
        val destination = page(node("", "FrameLayout", children = listOf(
            node("chat_user_name", "TextView", ScreenBounds(60, 10, 280, 60), "目标"),
            node("message_ed_msgeditor", "EditText", ScreenBounds(20, 700, 330, 760), editable = true)
        )))
        val unknown = page(node("unknown", "FrameLayout"))
        val from: (PageSnapshot) -> Boolean = { profileSurface(it) != null }
        val to: (PageSnapshot) -> Boolean = { chatSurface(it) != null }
        assertTrue(from(source) && !to(source))
        assertTrue(to(destination) && !from(destination))
        assertFalse(from(unknown) || to(unknown))
        fun sample(value: PageSnapshot, version: Long, at: Long = version * 600L) =
            value.copy(version = version, capturedAtMillis = at)
        val a = sample(source, 1)
        val b = sample(destination, 2)
        val b2 = sample(destination, 3)
        fun settle(samples: List<PageSnapshot>, revokeAfter: Int? = null) =
            navigationSamples(samples, revokeAfter) { nav, auth -> nav.settledTransition(auth, from, to) }
        val (arrived, arrivalReads) = settle(listOf(a, b, b2))
        assertSame(b2, arrived)
        assertEquals(3, arrivalReads)
        val a2 = sample(source, 2)
        val (unchanged, unchangedReads) = settle(listOf(a, a2))
        assertSame(a2, unchanged)
        assertEquals(2, unchangedReads)
        for (samples in listOf(
            listOf(a, b),
            listOf(a, b, sample(source, 3)),
            listOf(a, b, b),
            listOf(a, b, sample(destination, 3, b.capturedAtMillis + 100L)),
            listOf(a, b, sample(unknown, 3), sample(destination, 4)),
            listOf(a, b, b2.copy(window = b2.window.copy(windowId = 2))),
            listOf(a, b, b2.copy(connectionGeneration = b2.connectionGeneration + 1))
        )) {
            val (unconfirmed, reads) = settle(samples)
            assertNull(unconfirmed)
            assertEquals("One initial read and at most five confirmation reads", 6, reads)
        }
        assertNull(settle(listOf(a, b, b2), revokeAfter = 2).first)
        val late = sample(destination, 4)
        val (recovered, recoveredReads) = settle(listOf(a, b, sample(unknown, 3), late, sample(destination, 5)))
        assertEquals(5L, recovered?.version)
        assertEquals(5, recoveredReads)
        val (badFirst, badFirstReads) = navigationSamples(listOf(a, b, b2)) { nav, auth ->
            nav.confirmed(auth, a, to)
        }
        assertNull(badFirst)
        assertEquals(0, badFirstReads)

        // Keep a real production-default cancellation check: interruption after the
        // first sample must abort the actual wait before another observation.
        var sideCalls = 0
        val interrupted = try {
            runCatching {
                navigationSamples(listOf(a, b, b2), realPause = true) { nav, auth ->
                    nav.settledTransition(auth, { page ->
                        if (++sideCalls == 2) Thread.currentThread().interrupt()
                        from(page)
                    }, to)
                }
            }.exceptionOrNull()
        } finally {
            Thread.interrupted()
        }
        assertTrue(interrupted is InterruptedException)
        assertEquals(2, sideCalls)
    }

    @Test fun unsubmittedReturnReusesCurrentDestinationOnlyAsFirstSample() {
        val destination = page(node("", "FrameLayout", children = listOf(
            node("chat_user_name", "TextView", ScreenBounds(60, 10, 280, 60), "目标"),
            node("message_ed_msgeditor", "EditText", ScreenBounds(20, 700, 330, 760), editable = true)
        ))).copy(version = 1, capturedAtMillis = 600)
        val next = destination.copy(version = 2, capturedAtMillis = 1100)
        fun confirm(samples: List<PageSnapshot>) = navigationSamples(samples) { nav, auth ->
            val step = ActionStep()
            val returned = nav.returnToComponent(auth, step, { profileSurface(it) != null }, { chatSurface(it) != null }) {
                error("A destination sample must never locate or dispatch a return")
            }
            assertFalse(step.submitted)
            returned
        }
        val (arrived, reads) = confirm(listOf(destination, next, next.copy(version = 3, capturedAtMillis = 1700)))
        assertSame(next, arrived)
        assertEquals("Existing first sample and one independent confirmation", 2, reads)
        for (samples in listOf(
            listOf(destination),
            listOf(destination, next.copy(version = destination.version)),
            listOf(destination, next.copy(capturedAtMillis = 1099)),
            listOf(destination, next.copy(window = next.window.copy(windowId = next.window.windowId + 1))),
            listOf(destination, next.copy(connectionGeneration = next.connectionGeneration + 1))
        )) {
            val (unconfirmed, attempts) = confirm(samples)
            assertNull(unconfirmed)
            assertEquals("Existing first sample and at most five confirmation reads", 6, attempts)
        }
    }

    @Test fun reservedReturnAcceptsStableDestinationWithoutAnotherDispatch() {
        val source = profile().copy(version = 1, capturedAtMillis = 600)
        val destination = page(node("", "FrameLayout", children = listOf(
            node("chat_user_name", "TextView", ScreenBounds(60, 10, 280, 60), "目标"),
            node("message_ed_msgeditor", "EditText", ScreenBounds(20, 700, 330, 760), editable = true)
        ))).copy(version = 2, capturedAtMillis = 1200)
        val final = destination.copy(version = 3, capturedAtMillis = 1800)
        for (status in listOf(GestureStatus.COMPLETED, GestureStatus.UNKNOWN)) {
            val step = ActionStep().apply { reserve(); settle(status) }
            val (returned, reads) = navigationSamples(listOf(source, destination, final)) { nav, auth ->
                nav.returnToComponent(auth, step, { profileSurface(it) != null }, { chatSurface(it) != null }) {
                    error("Confirmed arrival must not locate or dispatch another return")
                }
            }
            assertSame(final, returned)
            assertEquals(3, reads)
            assertFalse(step.submitted)
            assertNull(step.status)
        }
    }

    @Test fun unknownReturnReceiptRecoversThroughRealRuntimeAndFreshPageControl() {
        verifyReturnRecovery(GestureStatus.UNKNOWN)
    }

    @Test fun completedReturnWithoutProgressReportsFaultAndRetainsRecovery() {
        verifyReturnRecovery(GestureStatus.COMPLETED, asynchronous = true)
    }

    private fun verifyReturnRecovery(firstStatus: GestureStatus, asynchronous: Boolean = false) {
        val initial = profile()
        val destination = page(node("", "FrameLayout", children = listOf(
            node("chat_user_name", "TextView", ScreenBounds(60, 10, 280, 60), "目标"),
            node("message_ed_msgeditor", "EditText", ScreenBounds(20, 700, 330, 760), editable = true)
        )))
        val source = object : AccessibilityClient {
            @Volatile var shown = initial.nodes
            @Volatile var state = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
                AccessibilityTarget(MOMO), 1, 1, true, 1)
            override fun status() = state
            override fun subscribe(observer: AccessibilityObserver): AccessibilityReadResult<AutoCloseable> =
                AccessibilityReadResult.Success(AutoCloseable {})
            override fun eventStats(): AccessibilityReadResult<EventDeliveryStats> = error("not used")
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> = AccessibilityReadResult.Success(initial.window)
            override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                                      onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> =
                AccessibilityReadResult.Success(shown)
            override fun validateActionWindow(expected: WindowSnapshot, area: ScreenBounds,
                includeText: Boolean?): AccessibilityReadResult<NodeSnapshot?> =
                AccessibilityReadResult.Success(shown.takeIf { includeText != null })
        }
        PublicRuntimeImpl(source).use { runtime ->
            val facts = java.util.concurrent.CopyOnWriteArrayList<RuntimeFact>()
            val waitStarted = java.util.concurrent.LinkedBlockingQueue<RuntimeFact>()
            runtime.installRuntimeFactSink {
                facts += it
                if (it.kind == RuntimeFactKind.WAIT_STARTED) waitStarted.add(it)
            }
            var rejectNext = true
            val gateway = object : PublicRuntime by runtime {
                override fun submitAction(authorization: OperationAuthorization, pageVersion: Long,
                    request: GestureIntentRequest, expectedDraft: Pair<EditorTarget, String>?,
                    locateTarget: (PageSnapshot) -> ScreenBounds?): ActionResult {
                    if (rejectNext) {
                        rejectNext = false
                        return ActionResult.Rejected(ActionResult.Reason.ACTION_CHANNEL_BUSY)
                    }
                    return runtime.submitAction(authorization, pageVersion, request, expectedDraft, locateTarget)
                }
            }
            val actionConsumer = TransactionAction(gateway)
            val nav = Navigation(gateway, actionConsumer)
            val requests = mutableListOf<GestureIntentRequest>()
            val api = object : GestureApi {
                override fun coordinates() = GestureCoordinateContext(0, 400, 800, 1f, 0)
                override fun submit(request: GestureIntentRequest, listener: GestureListener): Boolean {
                    val target = (request.intent as GestureIntent.Tap).targetBounds
                    if (!runtime.gestureGuard(1).dispatchIfAllowed(request, target, 0) { markAttempted -> markAttempted(); true }) return false
                    requests += request
                    if (requests.size == 2) {
                        source.shown = destination.nodes
                        source.state = source.state.copy(windowRevision = 2)
                    }
                    val status = if (requests.size == 1) firstStatus else GestureStatus.UNKNOWN
                    if (asynchronous) {
                        Thread {
                            if (waitStarted.poll(5, java.util.concurrent.TimeUnit.SECONDS) != null) {
                                listener.onResult(GestureResult(request.id, status))
                                listener.onDrained(request.id)
                            }
                        }.apply { isDaemon = true; start() }
                    } else {
                        listener.onResult(GestureResult(request.id, status))
                        listener.onDrained(request.id)
                        // A received result remains authoritative even if submit then throws.
                        error("submission return unavailable")
                    }
                    return true
                }
                override fun cancel(id: String) = false
                override fun close() = Unit
            }
            val admitted = java.util.concurrent.atomic.AtomicReference<OperationLease?>()
            val parent = object : RuntimeBusiness {
                override val id = "root"
                override fun admissionRejection(page: PageSnapshot): String? = null
                override fun execute(lease: OperationLease): Long? {
                    admitted.compareAndSet(null, lease)
                    return null
                }
            }
            val child = object : RuntimeTransaction {
                override val id = "returning-profile"
                override fun onActionResult(receipt: RuntimeActionReceipt) = actionConsumer.receipt(receipt)
            }
            runtime.bindGestureHost(1, api)
            assertTrue(runtime.register(parent))
            runtime.start()
            val deadline = System.nanoTime() + 5_000_000_000L
            while (admitted.get() == null && System.nanoTime() < deadline) Thread.sleep(10)
            val root = checkNotNull(admitted.get())
            val existing = checkNotNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing)))
            val auth = checkNotNull(runtime.authorizeChild(root, existing.version, child) { _, _ -> })
            val from: (PageSnapshot) -> Boolean = { profileSurface(it) != null }
            val to: (PageSnapshot) -> Boolean = { chatSurface(it) != null }
            val current = checkNotNull(nav.read(auth, from))
            // Reusing the current source for preparation must not perform another observation.
            assertSame(current, nav.readExistingOrFresh(auth, from))
            val independentlyConfirmed = checkNotNull(nav.confirmed(auth, current, from))
            assertTrue(independentlyConfirmed.version > current.version)
            assertTrue(independentlyConfirmed.capturedAtMillis >= current.capturedAtMillis + 500L)
            val back = checkNotNull(profileBackControl(checkNotNull(PageTree.read(independentlyConfirmed))))
            val step = ActionStep()
            assertEquals(GestureStatus.NOT_DISPATCHED, actionConsumer.tap(auth, independentlyConfirmed, back, step) { fresh ->
                PageTree.read(fresh)?.let(::profileBackControl)
            })
            assertFalse(step.submitted)
            assertEquals(ActionResult.Reason.ACTION_CHANNEL_BUSY, step.rejection)
            assertTrue(requests.isEmpty())
            assertFalse(facts.any { it.kind == RuntimeFactKind.WAIT_STARTED || it.kind == RuntimeFactKind.WAIT_ENDED })
            assertEquals(firstStatus, actionConsumer.tap(auth, independentlyConfirmed, back, step) { fresh ->
                PageTree.read(fresh)?.let(::profileBackControl)
            })
            assertTrue(step.submitted)
            assertTrue(from(checkNotNull(nav.settledTransition(auth, from, to))))
            assertEquals(1, requests.size)
            assertFalse(runtime.isCurrent(root))
            val returned = checkNotNull(nav.returnToComponent(auth, step, from, to,
                { _, tree -> profileBackControl(tree) },
                { fresh -> PageTree.read(fresh, requireText = false)?.let(::profileBackControl) }))
            assertTrue(to(returned))
            assertFalse(step.submitted)
            assertNull(step.status)
            assertEquals(2, requests.size)
            assertNotEquals(requests[0].id, requests[1].id)
            val starts = facts.filter { it.kind == RuntimeFactKind.WAIT_STARTED }
            val ends = facts.filter { it.kind == RuntimeFactKind.WAIT_ENDED }
            val expectedWaits = if (asynchronous) 2 else 0
            assertEquals(expectedWaits, starts.size)
            assertEquals(expectedWaits, ends.size)
            assertEquals(expectedWaits, starts.map { it.waitRequestId }.distinct().size)
            for ((index, pair) in starts.zip(ends).withIndex()) {
                val (start, end) = pair
                assertEquals(8000L, start.waitLimitMs)
                assertEquals("TRANSACTION_ACTION_RECEIPT", start.waitObject)
                assertEquals(start.waitRequestId, end.waitRequestId)
                assertEquals(start.actionId, end.actionId)
                assertEquals(start.transactionId, end.transactionId)
                assertEquals(if (index == 0 && firstStatus == GestureStatus.COMPLETED)
                    RuntimeFactOutcome.SUCCESS else RuntimeFactOutcome.UNKNOWN, end.outcome)
                assertFalse(end.faultConfirmed)
            }
            val faults = facts.filter { it.kind == RuntimeFactKind.PAGE_FAULT && it.reason == "RETURN_NO_PROGRESS" }
            assertEquals(if (firstStatus == GestureStatus.COMPLETED) 1 else 0, faults.size)
            faults.forEach {
                assertTrue(it.faultConfirmed)
                assertEquals(root.rootTaskId, it.taskId)
                assertNotNull(it.faultContext)
            }
            assertTrue(runtime.completeChild(auth, returned.version, ChildResult(ChildResult.Status.COMPLETED, true)))
            assertTrue(runtime.isCurrent(root))
        }
    }

    @Test fun chatIdentityIsIndependentOfComposerAndActualLatestEvidence() {
        fun chat(forward: Boolean?, title: String = "目标", text: String = "原消息") : PageSnapshot {
            val header = node("appbar_id", "FrameLayout", children = listOf(node("toolbar_id", "ViewGroup",
                children = listOf(node("chat_user_name", "TextView", ScreenBounds(60, 10, 280, 60), title)))))
            val body = node("message_tv_layouttextview", "TextView", ScreenBounds(100, 120, 300, 160), text)
            val payload = node("message_layout_messagecontainer", "RelativeLayout", ScreenBounds(90, 110, 310, 170),
                children = listOf(body))
            val content = node("message_content_layout", "RelativeLayout", ScreenBounds(0, 100, 400, 180),
                children = listOf(payload))
            val incoming = node("message_iv_avatar_container", "RelativeLayout", ScreenBounds(10, 110, 70, 170),
                children = listOf(node("message_iv_userphoto", "ImageView", ScreenBounds(12, 112, 68, 168), click = true)))
            val message = node("message_root", "RelativeLayout", ScreenBounds(0, 100, 400, 180),
                children = listOf(content, incoming))
            val list = node("message_chat_recycler_view", "RecyclerView", ScreenBounds(0, 80, 400, 680),
                scroll = true, forward = forward, backward = true, className = "androidx.recyclerview.widget.RecyclerView",
                children = listOf(message))
            val editor = node("editor_layout", "LinearLayout", children = listOf(
                node("message_ed_msgeditor", "EditText", ScreenBounds(20, 700, 330, 760), editable = true),
                node("message_btn_openemotes", "ImageView", ScreenBounds(340, 700, 380, 760))))
            return page(node("", "FrameLayout", children = listOf(header, list, editor)))
        }
        assertEquals("目标", checkNotNull(chatSurface(chat(false))).title)
        assertTrue(checkNotNull(chatSurface(chat(false))).atLatest)
        assertFalse(checkNotNull(chatSurface(chat(true))).atLatest)
        assertFalse(checkNotNull(chatSurface(chat(null))).atLatest)
        assertNull(checkNotNull(chatSurface(chat(false, ""))).title)
        val title = node("chat_user_name", "TextView", ScreenBounds(60, 10, 280, 60), "目标")
        val editor = node("message_ed_msgeditor", "EditText", ScreenBounds(20, 700, 330, 760), editable = true)
        val editorOnly = page(node("", "FrameLayout", children = listOf(title, editor)))
        assertEquals("目标", checkNotNull(chatSurface(editorOnly)).title)
        assertFalse(checkNotNull(chatSurface(editorOnly)).atLatest)
        val list = node("message_chat_recycler_view", "RecyclerView", ScreenBounds(0, 80, 400, 680),
            scroll = true, forward = false, backward = true, className = "androidx.recyclerview.widget.RecyclerView")
        val avatar = node("chat_toolbar_avatar", "ImageView", ScreenBounds(10, 10, 50, 60))
        val noComposer = page(node("", "FrameLayout", children = listOf(title, avatar, list)))
        val surface = checkNotNull(chatSurface(noComposer))
        assertTrue(surface.atLatest)
        assertTrue(surface.matchesOrigin("目标", 1, setOf("old-message")))
        assertFalse(surface.matchesOrigin("另一个人", 1, setOf("old-message")))
        assertFalse(surface.matchesOrigin("目标", 2, setOf("old-message")))
        assertTrue(surface.matchesOrigin("目标", null, emptySet()))
        // Ordinary message changes do not revoke an established same-window target.
        // Neither a different title nor a different window proves a write.
        assertTrue(surface.matchesMessageTarget("目标", 1))
        val originalPage = chat(false)
        class CountedChatChildren(private val backingNodes: List<NodeSnapshot>) : AbstractList<NodeSnapshot>() {
            var traversals = 0
                private set
            override val size get() = backingNodes.size
            override fun get(index: Int) = backingNodes[index]
            override fun iterator(): Iterator<NodeSnapshot> {
                traversals++
                return backingNodes.iterator()
            }
        }
        val countedChat = CountedChatChildren(originalPage.nodes.children)
        NodeSnapshot::class.java.getDeclaredField("children").apply { isAccessible = true }
            .set(originalPage.nodes, countedChat)
        val beforeChat = countedChat.traversals
        val original = checkNotNull(chatSurface(originalPage))
        assertEquals(beforeChat + 1, countedChat.traversals)
        assertTrue(original.anchors.isNotEmpty())
        assertEquals(beforeChat + 1, countedChat.traversals)
        assertEquals(ScreenBounds(12, 112, 68, 168), original.peerAvatar())
        fun partialChat(omitBody: Boolean): PageSnapshot {
            val full = chat(false)
            fun sampled(n: NodeSnapshot, index: Int): NodeSnapshot {
                val children = n.children.mapIndexed { i, child -> sampled(child, i) }.toMutableList()
                val field = NodeSnapshot.FieldRead.COMPLETE
                if (index == -1) children += NodeSnapshot("android.widget.TextView", "$MOMO:id/other",
                    "prefix", null, screen, true, false, emptyList(), true,
                    originalChildCount = 0, indexInParent = children.size,
                    classNameRead = field, viewIdRead = field, textRead = NodeSnapshot.FieldRead.TRUNCATED,
                    contentDescriptionRead = field)
                val omitted = omitBody && n.viewId == "$MOMO:id/message_tv_layouttextview"
                val protected = n.editable || n.password
                return NodeSnapshot(n.className, n.viewId, n.text.takeUnless { protected },
                    n.contentDescription.takeUnless { protected }, n.bounds, n.visibleToUser, n.clickable,
                    children, omitted || children.any { it.truncated }, editable = n.editable,
                    enabled = n.enabled, password = n.password, scrollable = n.scrollable,
                    canScrollForward = n.canScrollForward, canScrollBackward = n.canScrollBackward,
                    originalChildCount = children.size, indexInParent = index,
                    classNameRead = field, viewIdRead = field,
                    textRead = if (protected) NodeSnapshot.FieldRead.SUPPRESSED
                        else if (omitted) NodeSnapshot.FieldRead.TRUNCATED else field,
                    contentDescriptionRead = if (protected) NodeSnapshot.FieldRead.SUPPRESSED else field)
            }
            return full.copy(nodes = sampled(full.nodes, -1), partialReason = ReadRejection.BUDGET_FIELD,
                windowRevisionAfterCapture = full.windowRevision, windowRevisionAtDeliveryCheck = full.windowRevision)
        }
        val partial = partialChat(false)
        assertEquals(original.peerAvatar(), checkNotNull(chatSurface(partial)).peerAvatar())
        assertNull(checkNotNull(chatSurface(partialChat(true))).peerAvatar())
        assertNull(chatSurface(partial.copy(windowRevisionAtDeliveryCheck = 2L)))
        val changed = checkNotNull(chatSurface(chat(false, text = "新消息")))
        assertTrue(original.anchors.isNotEmpty())
        assertTrue(changed.anchors.isNotEmpty())
        assertTrue(original.anchors.intersect(changed.anchors).isEmpty())
        assertTrue(changed.matchesMessageTarget("目标", original.windowId))
        val scrolled = checkNotNull(chatSurface(chat(true, text = "历史消息")))
        assertTrue(scrolled.matchesMessageTarget("目标", original.windowId))
        assertFalse(scrolled.atLatest) // same contact is not proof of latest content
        assertFalse(changed.matchesOrigin("目标", 2, original.anchors))
        assertFalse(surface.matchesMessageTarget("目标", 2))
        assertFalse(surface.matchesMessageTarget("另一个人", 1))
        assertFalse(checkNotNull(chatSurface(chat(false, "另一个人"))).matchesMessageTarget("目标", 1))
        val duplicateTitle = page(node("", "FrameLayout", children = listOf(title, title, editor)))
        assertNull(checkNotNull(chatSurface(duplicateTitle)).title)
        val duplicateList = page(node("", "FrameLayout", children = listOf(title, avatar, list, list)))
        assertFalse(checkNotNull(chatSurface(duplicateList)).atLatest)
        assertNull(chatSurface(noComposer.copy(partialReason = ReadRejection.BUDGET_NODES)))
        assertNull(chatSurface(page(node("", "FrameLayout", children = listOf(title)))))
        assertNull(chatSurface(profile()))
    }

    @Test fun interceptionUsesOnlyOwnedSwitchAndLiveDismissRegion() {
        val title = node("tv_title", "TextView", ScreenBounds(0, 400, 400, 450), "拦截消息")
        fun switch(checked: Boolean?) = NodeSnapshot("android.widget.CompoundButton", "$MOMO:id/btn_switch",
            null, null, ScreenBounds(320, 470, 380, 520), true, true, emptyList(), false,
            enabled = true, checkable = true, checked = checked)
        fun popup(checked: Boolean?) = page(node("", "FrameLayout", children = listOf(title, switch(checked))))
        val policy = com.freedom.transactions.conversation.InterceptionPage
        assertEquals(switch(false).bounds, policy.offSwitch(popup(false)))
        assertNull(policy.offSwitch(popup(true)))
        assertNull(policy.offSwitch(popup(null)))
        assertEquals(ScreenBounds(0, 0, 400, 400), policy.dismiss(popup(true)))
        assertNull(policy.dismiss(popup(false)))
        assertNull(policy.offSwitch(page(node("", "FrameLayout", children = listOf(switch(false))))))
    }

    @Test fun privateFollowUpOrderUsesOnlyPendingEnabledChildren() {
        val pending = com.freedom.conversation.api.PrivateReplyFollowUps.Status.PENDING
        val completed = com.freedom.conversation.api.PrivateReplyFollowUps.Status.COMPLETED
        val both = com.freedom.conversation.api.PrivateReplyFollowUps.Progress(3, pending, pending)
        val image = com.freedom.transactions.conversation.PrivateFollowUpAction.IMAGE
        val intercept = com.freedom.transactions.conversation.PrivateFollowUpAction.INTERCEPTION
        assertEquals(image, nextPrivateFollowUp(both, 3, 3))
        assertEquals(intercept, nextPrivateFollowUp(both.copy(image = completed), 3, 3))
        assertNull(nextPrivateFollowUp(both, 0, 3))
        assertEquals(image, nextPrivateFollowUp(both.copy(imageAttempt = "historical"), 0, 3))
        assertNull(nextPrivateFollowUp(both.copy(image = completed), 3, 0))
        assertNull(nextPrivateFollowUp(both.copy(image = completed, interception = completed), 3, 3))
        val notDue = com.freedom.conversation.api.PrivateReplyFollowUps.Status.NOT_DUE
        assertEquals(image, nextPrivateFollowUp(both.copy(interception = notDue), 3, 5))
        assertEquals(image, nextPrivateFollowUp(both.copy(interception = notDue), 3, 0))
        assertEquals(intercept, nextPrivateFollowUp(both.copy(image = notDue), 0, 3))
        assertNull(nextPrivateFollowUp(both.copy(image = completed, interception = notDue), 3, 5))
        assertNull(nextPrivateFollowUp(both.copy(image = notDue, interception = notDue), 3, 3))

        // The direct parent sees the host's configured count, not just the one
        // selected picture visible in the album. A pending durable count is enough
        // to reconstruct missing intent, but not to authorize an invalid resource.
        for (resourceCount in listOf(0, 2)) {
            val evidence = profile()
            val auth = ChildAuthorization::class.java.getDeclaredConstructor(
                String::class.java, String::class.java, RuntimeGeneration::class.java,
                String::class.java, String::class.java, String::class.java)
                .newInstance("parent", "conversation", evidence.generation, "test", "child", "root")
            var progress = PrivateReplyFollowUps.Progress(count = 3)
            var arms = 0
            val data = java.lang.reflect.Proxy.newProxyInstance(PrivateReplyFollowUps::class.java.classLoader,
                arrayOf(PrivateReplyFollowUps::class.java)) { _, method, args ->
                when (method.name) {
                    "privateReplyProgress" -> progress
                    "armPrivateFollowUps" -> {
                        assertEquals(true, args[1])
                        assertEquals(true, args[2])
                        arms++
                        progress = both
                        progress
                    }
                    else -> error("Unexpected data call: " + method.name)
                }
            } as PrivateReplyFollowUps
            val gateway = java.lang.reflect.Proxy.newProxyInstance(PublicRuntime::class.java.classLoader,
                arrayOf(PublicRuntime::class.java)) { _, method, _ ->
                error("Invalid resource count must not reach runtime: " + method.name)
            } as PublicRuntime
            val config = ConversationEntry.FollowUps(data, 3, 3, resourceCount) { _, _, _, _ ->
                error("No visual read")
            }
            val conversation = createConversationTransaction(gateway,
                ConversationEntry("目标", null, { false }, { null }, true, {}),
                MessageRequest("resource-count", MessageMode.Fixed("unused")),
                { error("No message child") }, config)
            val advance = conversation.javaClass.getDeclaredMethod("advanceFollowUps",
                ChildAuthorization::class.java, ConversationScope::class.java, ConversationEntry.FollowUps::class.java)
                .apply { isAccessible = true }
            val result = advance.invoke(conversation, auth, ConversationScope(MOMO, "12345678"), config) as ConversationResult
            assertEquals(ConversationOutcome.FAILED, result.outcome)
            assertEquals("IMAGE_RESOURCE_COUNT_UNAVAILABLE", result.reason)
            assertEquals(1, arms)
            assertEquals(both, progress)
        }
    }


    /** Script only platform facts. Real transaction, Navigation, authorization, gesture guard,
     * receipt/drain, fresh page confirmation and completeChild all remain production code.
     * Invoke the leaf's internal worker directly; the production conversation parent owns the Android Looper entry check. */
    private fun replayFollowUp(
        initial: PageSnapshot,
        steps: List<Pair<ScreenBounds, PageSnapshot>>,
        expected: ChildResult.Status,
        create: (PublicRuntime) -> RuntimeTransaction,
        beforeTap: (Int) -> Unit = {},
        expectedReturn: Boolean = true,
        recordFailure: (() -> Boolean)? = null,
        tapStatus: (Int) -> GestureStatus = { GestureStatus.COMPLETED },
        followUpAfterImage: List<Pair<ScreenBounds, PageSnapshot>> = emptyList()
    ): ChildResult {
        val script = steps + followUpAfterImage
        val combined = followUpAfterImage.isNotEmpty()
        require(!combined || recordFailure != null && expected == ChildResult.Status.COMPLETED && expectedReturn)
        val source = object : AccessibilityClient {
            @Volatile var shown = initial
            @Volatile var state = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
                AccessibilityTarget(MOMO), 1, 1, true, 1)
            override fun status() = state
            override fun subscribe(observer: AccessibilityObserver): AccessibilityReadResult<AutoCloseable> =
                AccessibilityReadResult.Success(AutoCloseable {})
            override fun eventStats(): AccessibilityReadResult<EventDeliveryStats> = error("not used")
            override fun activeWindow() = AccessibilityReadResult.Success(shown.window)
            override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> =
                AccessibilityReadResult.Success(shown.nodes)
            override fun validateActionWindow(expected: WindowSnapshot, area: ScreenBounds,
                includeText: Boolean?): AccessibilityReadResult<NodeSnapshot?> =
                AccessibilityReadResult.Success(shown.nodes.takeIf { includeText != null })
            fun display(page: PageSnapshot) {
                shown = page
                state = state.copy(windowRevision = state.windowRevision + 1)
            }
        }
        PublicRuntimeImpl(source).use { runtime ->
            val admitted = AtomicReference<OperationLease?>()
            val parent = object : RuntimeBusiness {
                override val id = "follow-up-parent"
                override val needsPageText = true
                override fun admissionRejection(page: PageSnapshot): String? = null
                override fun execute(lease: OperationLease): Long? {
                    admitted.compareAndSet(null, lease)
                    return null
                }
            }
            val requests = mutableListOf<GestureIntentRequest>()
            val host = object : GestureApi {
                override fun coordinates() = GestureCoordinateContext(0, 400, 800, 1f, 0)
                override fun submit(request: GestureIntentRequest, listener: GestureListener): Boolean {
                    val target = (request.intent as GestureIntent.Tap).targetBounds
                    if (!runtime.gestureGuard(1).dispatchIfAllowed(request, target, 0) { attempted -> attempted(); true }) return false
                    val index = requests.size
                    check(index < script.size) { "Unexpected extra gesture" }
                    val expectedBounds = script[index].first
                    assertEquals(com.freedom.core.accessibility.api.ScreenRect(expectedBounds.left, expectedBounds.top,
                        expectedBounds.right, expectedBounds.bottom), target)
                    beforeTap(index)
                    requests += request
                    source.display(script[index].second)
                    listener.onResult(GestureResult(request.id, tapStatus(index)))
                    listener.onDrained(request.id)
                    return true
                }
                override fun cancel(id: String) = false
                override fun close() = Unit
            }
            runtime.bindGestureHost(1, host)
            assertTrue(runtime.register(parent))
            runtime.start()
            val deadline = System.nanoTime() + 5_000_000_000L
            while (admitted.get() == null && System.nanoTime() < deadline) Thread.sleep(10)
            val lease = checkNotNull(admitted.get())
            val child = create(runtime)
            val consumed = mutableListOf<ChildResult>()
            val scope = ConversationScope(MOMO, "12345678")
            var recordCalls = 0
            var withdrawals = 0
            var progress = PrivateReplyFollowUps.Progress(3, PrivateReplyFollowUps.Status.PENDING,
                PrivateReplyFollowUps.Status.PENDING, (child as? ImageSendTransaction)?.checkpoint)
            val recordedOrder = mutableListOf<Boolean>()
            // The actual conversation parent is placed at its child-result boundary.
            // Only the incoming platform facts and persistence rejection are scripted;
            // no fabricated leaf result or alternate consumer is used.
            val config = recordFailure?.let { failRecord ->
                ConversationEntry.FollowUps(object : PrivateReplyFollowUps {
                    override fun privateReplyProgress(scope: ConversationScope): PrivateReplyFollowUps.Progress =
                        if (combined) progress else error("An already authorized child needs no new admission")
                    override fun armPrivateFollowUps(scope: ConversationScope, imageDue: Boolean,
                        interceptionDue: Boolean): PrivateReplyFollowUps.Progress = error("No re-arm")
                    override fun withdrawPrivateFollowUps(scope: ConversationScope, image: Boolean,
                        interception: Boolean): PrivateReplyFollowUps.Progress {
                        assertEquals(ConversationScope(MOMO, "12345678"), scope)
                        assertFalse(image)
                        assertTrue(interception)
                        assertTrue(child is ImageSendTransaction)
                        withdrawals++
                        return PrivateReplyFollowUps.Progress(3, PrivateReplyFollowUps.Status.PENDING,
                            PrivateReplyFollowUps.Status.NOT_DUE, (child as ImageSendTransaction).checkpoint)
                    }
                    override fun reservePrivateImage(scope: ConversationScope, checkpoint: String) = error("No new reservation")
                    override fun releasePrivateImage(scope: ConversationScope, checkpoint: String) = error("No release")
                    override fun completePrivateFollowUp(scope: ConversationScope, image: Boolean, checkpoint: String?): Boolean {
                        assertEquals(ConversationScope(MOMO, "12345678"), scope)
                        if (combined) {
                            if (image) {
                                assertTrue(child is ImageSendTransaction)
                                assertEquals((child as ImageSendTransaction).checkpoint, checkpoint)
                                assertNotNull(checkpoint)
                                assertEquals(PrivateReplyFollowUps.Status.PENDING, progress.image)
                            } else {
                                assertNull(checkpoint)
                                assertEquals(PrivateReplyFollowUps.Status.COMPLETED, progress.image)
                                assertEquals(PrivateReplyFollowUps.Status.PENDING, progress.interception)
                            }
                            assertTrue(failRecord())
                            recordedOrder += image
                            progress = if (image) progress.copy(image = PrivateReplyFollowUps.Status.COMPLETED,
                                imageAttempt = null) else progress.copy(interception = PrivateReplyFollowUps.Status.COMPLETED)
                            recordCalls++
                            return true
                        }
                        assertEquals(child is ImageSendTransaction, image)
                        assertEquals((child as? ImageSendTransaction)?.checkpoint, checkpoint)
                        recordCalls++
                        return failRecord()
                    }
                }, 1, 1, 1, { _, _, _, _ -> error("No new image read") })
            }
            val conversation = config?.let {
                createConversationTransaction(runtime,
                    ConversationEntry("目标", null, { false }, { null }, true, {}, "12345678"),
                    MessageRequest("record-test", MessageMode.Fixed("unused")),
                    { error("No message child") }, it)
            }
            val conversationAuth = conversation?.let {
                val existing = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
                checkNotNull(runtime.authorizeChild(lease, existing.version, it) { _, _ ->
                    error("This boundary test does not execute the outer conversation return")
                })
            }
            val directParent = conversationAuth ?: lease
            fun setField(name: String, value: Any?) {
                checkNotNull(conversation).javaClass.getDeclaredField(name).apply { isAccessible = true }
                    .set(conversation, value)
            }
            if (combined) {
                // This fixture starts at a verified original chat, not at the list entry.
                // Establish that prior local entry fact before allowing the real next-child decision.
                setField("chatWindow", initial.window.windowId)
                setField("originalAnchors", emptySet<String>())
                val entry = checkNotNull(conversation).javaClass.getDeclaredField("entry")
                    .apply { isAccessible = true }.get(conversation) as ActionStep
                entry.reserve()
                entry.settle(GestureStatus.COMPLETED)
            }
            val parentPage = checkNotNull(pageOrNull(runtime.requestPage(directParent, PageDemand.Existing)))
            val auth = checkNotNull(runtime.authorizeChild(directParent, parentPage.version, child) { owner, result ->
                assertEquals(child.id, owner.owner)
                consumed += result
                if (conversation != null) setField("followUpReceipt", result)
            })
            if (conversation != null) {
                setField("followUpChild", child)
                setField("followUpAuth", auth)
                assertFalse(runtime.isCurrent(conversationAuth!!))
            }
            assertFalse(runtime.isCurrent(lease))
            fun executeChild(): ChildResult = when (child) {
                is ImageSendTransaction -> child.executeWorker(auth)
                is InterceptionTransaction -> child.executeWorker(auth)
                else -> error("Unexpected follow-up child")
            }
            var result = executeChild()
            repeat(3) {
                if (runtime.isCurrent(auth)) result = executeChild()
            }
            assertEquals(expected, result.status)
            assertEquals("Actual parent-page return: " + result.reason, expectedReturn, result.returnedToParent)
            assertEquals(steps.size, requests.size)
            assertEquals(requests.size, requests.map { it.id }.distinct().size)
            assertEquals(result, consumed.single())
            assertFalse(runtime.isCurrent(auth))
            assertTrue(runtime.isCurrent(directParent))
            assertEquals(result, executeChild())
            assertEquals(steps.size, requests.size)
            assertEquals(1, consumed.size)
            if (conversation != null) {
                assertFalse(runtime.isCurrent(lease))
                val advance = conversation.javaClass.getDeclaredMethod("advanceFollowUps",
                    ChildAuthorization::class.java, ConversationScope::class.java, ConversationEntry.FollowUps::class.java)
                    .apply { isAccessible = true }
                val next = advance.invoke(conversation, conversationAuth, scope, config) as ConversationResult?
                if (combined) {
                    if (next != null) {
                        assertEquals(ConversationOutcome.RETRYABLE, next.outcome)
                        assertEquals(listOf(true), recordedOrder)
                        val sibling = conversation.javaClass.getDeclaredField("followUpChild")
                            .apply { isAccessible = true }.get(conversation) as InterceptionTransaction
                        val siblingAuth = conversation.javaClass.getDeclaredField("followUpAuth")
                            .apply { isAccessible = true }.get(conversation) as ChildAuthorization
                        assertTrue(runtime.isCurrent(siblingAuth))
                        assertFalse(runtime.isCurrent(directParent))
                        assertFalse(runtime.isCurrent(auth))
                        var siblingResult = sibling.executeWorker(siblingAuth)
                        repeat(3) {
                            if (runtime.isCurrent(siblingAuth)) siblingResult = sibling.executeWorker(siblingAuth)
                        }
                        assertEquals(ChildResult.Status.COMPLETED, siblingResult.status)
                        assertTrue(siblingResult.returnedToParent)
                        assertTrue(runtime.isCurrent(directParent))
                        assertFalse(runtime.isCurrent(siblingAuth))
                        assertNull(advance.invoke(conversation, conversationAuth, scope, config))
                    }
                    assertEquals(listOf(true, false), recordedOrder)
                    assertEquals(2, recordCalls)
                    assertEquals(0, withdrawals)
                    assertEquals(PrivateReplyFollowUps.Status.COMPLETED, progress.image)
                    assertEquals(PrivateReplyFollowUps.Status.COMPLETED, progress.interception)
                    assertNull(progress.imageAttempt)
                    assertEquals(script.size, requests.size)
                    assertEquals(script.size, requests.map { it.id }.distinct().size)
                    assertTrue(runtime.isCurrent(directParent))
                    assertFalse(runtime.isCurrent(lease))
                    for (field in listOf("followUpChild", "followUpAuth", "followUpReceipt"))
                        assertNull(conversation.javaClass.getDeclaredField(field).apply { isAccessible = true }.get(conversation))
                    return result
                }
                val outcome = checkNotNull(next)
                if (expected == ChildResult.Status.COMPLETED) {
                    assertEquals(ConversationOutcome.FAILED, outcome.outcome)
                    assertEquals("FOLLOW_UP_RECORD_UNCONFIRMED", outcome.reason)
                    assertEquals(1, recordCalls)
                } else {
                    assertEquals(if (expected == ChildResult.Status.UNKNOWN) ConversationOutcome.SEND_UNKNOWN
                        else ConversationOutcome.FAILED, outcome.outcome)
                    assertEquals(result.reason, outcome.reason)
                    assertEquals(0, recordCalls)
                }
                assertEquals(if (child is ImageSendTransaction &&
                    (expected == ChildResult.Status.UNKNOWN ||
                        expected != ChildResult.Status.COMPLETED && child.checkpoint != null)) 1 else 0, withdrawals)
                assertTrue(runtime.isCurrent(directParent))
                assertEquals(steps.size, requests.size)
                for (field in listOf("followUpChild", "followUpAuth")) {
                    assertNull(conversation.javaClass.getDeclaredField(field).apply { isAccessible = true }.get(conversation))
                }
                assertEquals(result.takeUnless { it.returnedToParent },
                    conversation.javaClass.getDeclaredField("followUpReceipt").apply { isAccessible = true }.get(conversation))
            }
            return result
        }
    }

    @Test fun interceptionFiveActionsReturnAndAlreadyOnNeverToggles() {
        val avatar = node("chat_toolbar_avatar", "ImageView", ScreenBounds(330, 10, 390, 70))
        val title = node("chat_user_name", "TextView", ScreenBounds(100, 10, 300, 70), "目标")
        val chat = page(node("", "FrameLayout", children = listOf(title, avatar)))
        val missingAvatar = page(node("", "FrameLayout", children = listOf(title)))
        val back = node("", "ImageButton", ScreenBounds(10, 15, 60, 65), click = true)
        fun settings(on: Boolean, hasBack: Boolean = true) = page(node("", "FrameLayout", children = listOf(
            node("", "LinearLayout", ScreenBounds(0, 0, 400, 80), children = if (hasBack) listOf(back) else emptyList()),
            node("setting_layout_harass", "LinearLayout", ScreenBounds(0, 200, 400, 280),
                children = listOf(node("tv_harass_status", "TextView", ScreenBounds(280, 210, 380, 260),
                    if (on) "已开启" else "")))))).let { it.copy(window = it.window.copy(windowId = 2)) }
        val popupTitle = node("tv_title", "TextView", ScreenBounds(0, 400, 400, 450), "拦截消息")
        val switchBounds = ScreenBounds(320, 470, 380, 520)
        fun popup(checked: Boolean) = page(node("", "FrameLayout", children = listOf(popupTitle,
            NodeSnapshot("android.widget.CompoundButton", "$MOMO:id/btn_switch", null, null,
                switchBounds, true, true, emptyList(), false, enabled = true,
                checkable = true, checked = checked)))).let { it.copy(window = it.window.copy(windowId = 3)) }
        val parentMatches: (PageSnapshot) -> Boolean = { p ->
            p.window.windowId == 1 && p.nodes.children.any { it.viewId == title.viewId }
        }
        val row = ScreenBounds(0, 200, 400, 280)
        replayFollowUp(chat, listOf(avatar.bounds to settings(false), row to popup(false),
            switchBounds to popup(true), ScreenBounds(0, 0, 400, 400) to settings(true),
            back.bounds to chat), ChildResult.Status.COMPLETED, { InterceptionTransaction(it, parentMatches) })
        replayFollowUp(chat, listOf(avatar.bounds to settings(true), back.bounds to chat),
            ChildResult.Status.COMPLETED, { InterceptionTransaction(it, parentMatches) })
        val absent = replayFollowUp(missingAvatar, emptyList(), ChildResult.Status.FAILED,
            { InterceptionTransaction(it, parentMatches) })
        assertEquals("INTERCEPTION_ENTRY_UNAVAILABLE", absent.reason)
        val unchanged = replayFollowUp(chat, listOf(avatar.bounds to chat), ChildResult.Status.FAILED,
            { InterceptionTransaction(it, parentMatches) })
        assertEquals("INTERCEPTION_OPEN_NO_PROGRESS", unchanged.reason)
        val settingsUnchanged = settings(false)
        val returnedFailure = replayFollowUp(chat, listOf(avatar.bounds to settingsUnchanged,
            row to settingsUnchanged, back.bounds to chat), ChildResult.Status.FAILED,
            { InterceptionTransaction(it, parentMatches) })
        assertEquals("INTERCEPTION_CONTROL_NO_PROGRESS", returnedFailure.reason)
        val withoutBack = settings(false, hasBack = false)
        val notReturned = replayFollowUp(chat, listOf(avatar.bounds to withoutBack, row to withoutBack),
            ChildResult.Status.FAILED, { InterceptionTransaction(it, parentMatches) }, expectedReturn = false)
        assertEquals("INTERCEPTION_CONTROL_NO_PROGRESS", notReturned.reason)
        replayFollowUp(chat, listOf(avatar.bounds to withoutBack, row to withoutBack),
            ChildResult.Status.FAILED, { InterceptionTransaction(it, parentMatches) },
            expectedReturn = false, recordFailure = { error("Failure must not be recorded as success") })
        replayFollowUp(chat, listOf(avatar.bounds to settings(true), back.bounds to chat),
            ChildResult.Status.COMPLETED, { InterceptionTransaction(it, parentMatches) },
            recordFailure = { false })
        replayFollowUp(chat, listOf(avatar.bounds to settings(true), back.bounds to chat),
            ChildResult.Status.COMPLETED, { InterceptionTransaction(it, parentMatches) },
            recordFailure = { throw ConversationDataException(DataError.STORAGE_FAILED) })
        val missingReturn = settings(true, hasBack = false)
        val missing = replayFollowUp(chat, listOf(avatar.bounds to missingReturn), ChildResult.Status.UNKNOWN,
            { InterceptionTransaction(it, parentMatches) }, expectedReturn = false)
        assertEquals("INTERCEPTION_RETURN_UNCONFIRMED", missing.reason)
        val unchangedReturn = settings(true)
        val stuck = replayFollowUp(chat, listOf(avatar.bounds to unchangedReturn, back.bounds to unchangedReturn),
            ChildResult.Status.UNKNOWN, { InterceptionTransaction(it, parentMatches) }, expectedReturn = false)
        assertEquals("INTERCEPTION_RETURN_UNCONFIRMED", stuck.reason)
    }

    @Test fun imageFiveActionsReserveBeforeSendAndReturnOnlyProvenResult() {
        val entry = node("message_btn_selectpic", "ImageView", ScreenBounds(310, 720, 380, 780))
        val title = node("chat_user_name", "TextView", ScreenBounds(100, 10, 300, 70), "目标")
        fun raw(id: String, type: String, bounds: ScreenBounds, children: List<NodeSnapshot> = emptyList(),
                click: Boolean = false, row: Int? = null, focus: Boolean? = null, action: Boolean? = null) =
            NodeSnapshot("android.widget.$type", "$MOMO:id/$id", null, null, bounds, true, click,
                children, false, enabled = true, rowIndex = row, rowSpan = row?.let { 1 },
                columnIndex = row?.let { 0 }, columnSpan = row?.let { 1 }, focusable = focus, hasClickAction = action)
        fun image(failed: Boolean): NodeSnapshot {
            val avatar = raw("message_layout_avatarcontainer", "RelativeLayout", ScreenBounds(360, 110, 395, 160))
            val bubble = ScreenBounds(60, 115, 250, 260)
            val icon = ScreenBounds(270, 135, 310, 185)
            val container = raw("message_layout_messagecontainer", "FrameLayout", bubble,
                listOf(raw("image_content", "ImageView", bubble, click = true)))
            val status = raw("message_status_view", "FrameLayout", icon, listOf(
                raw("iv_message_status", "ImageView", icon, click = failed, focus = failed, action = failed),
                raw("iv_message_status_svga", "ImageView", icon)))
            val content = raw("message_content_layout", "RelativeLayout", ScreenBounds(40, 105, 350, 270),
                listOf(container, status))
            return raw("message_root", "RelativeLayout", ScreenBounds(0, 100, 400, 280),
                listOf(avatar, content), row = 0)
        }
        fun chat(sent: Boolean = false, offline: Boolean = false, failed: Boolean = offline): PageSnapshot {
            val rows = if (sent) listOf(image(failed)) else emptyList()
            val list = NodeSnapshot("androidx.recyclerview.widget.RecyclerView", "$MOMO:id/message_chat_recycler_view",
                null, null, ScreenBounds(0, 90, 400, 700), true, false, rows, false,
                enabled = true, rowCount = rows.size)
            val extra = if (offline) listOf(node("toptip_text", "TextView", ScreenBounds(0, 75, 400, 90),
                "当前没有网络，通讯已断开")) else emptyList()
            // Reproduce the already admitted original chat without composer or emotes.
            // The shared message parser requires the actual toolbar/list chat evidence.
            val avatar = node("chat_toolbar_avatar", "ImageView", ScreenBounds(330, 10, 390, 70), click = true)
            return page(node("", "FrameLayout", children = listOf(title, avatar, entry, list) + extra))
        }
        val selector = node("tab_title", "TextView", ScreenBounds(80, 10, 260, 70), "相册", click = true)
        val directory = node("diretory_name", "TextView", ScreenBounds(20, 120, 160, 175), "Freedom")
        val pick = node("iv_item_select", "View", ScreenBounds(120, 170, 180, 230), click = true,
            className = "android.view.View")
        val finish = ScreenBounds(300, 10, 390, 70)
        fun surface(id: Int, vararg children: NodeSnapshot): PageSnapshot =
            page(node("", "FrameLayout", children = children.toList())).let { it.copy(window = it.window.copy(windowId = id)) }
        fun album(selected: Boolean) = surface(2, node("tab_title", "TextView", selector.bounds, "Freedom", click = true),
            pick, node("finish", "TextView", finish, if (selected) "发送(1)" else "发送", click = selected))
        val initial = chat()
        val sent = chat(true)
        val parentMatches: (PageSnapshot) -> Boolean = { p ->
            p.window.windowId == 1 && p.nodes.children.any { it.viewId == title.viewId }
        }
        assertEquals(ImageSendEvidence.Status.SUCCESS,
            ImageSendEvidence.appended(sent, checkNotNull(ImageSendEvidence.baseline(initial)))?.status)
        var checkpoint: String? = null
        replayFollowUp(initial, listOf(entry.bounds to surface(2, selector), selector.bounds to surface(3, directory),
            directory.bounds to album(false), pick.bounds to album(true), finish to sent),
            ChildResult.Status.COMPLETED, { runtime ->
                ImageSendTransaction(runtime, { _, _, _, _ -> error("Node-confirmed result requires no screenshot") },
                    null, { check(checkpoint == null); checkpoint = it; true },
                    { error("Confirmed dispatch must not release reservation") }, parentMatches)
            }, { index -> if (index == 4) assertNotNull(checkpoint) else assertNull(checkpoint) })
        val saved = checkNotNull(checkpoint)
        val failed = chat(sent = true, failed = true)
        val icon = ScreenBounds(270, 135, 310, 185)
        val confirm = ScreenBounds(220, 480, 350, 530)
        fun dialogButton(id: String, label: String, bounds: ScreenBounds) =
            NodeSnapshot("android.widget.Button", id, label, null, bounds, true, true, emptyList(), false,
                enabled = true, hasClickAction = true)
        val dialog = surface(4, node("parentPanel", "LinearLayoutCompat", ScreenBounds(40, 250, 360, 560),
            className = "androidx.appcompat.widget.LinearLayoutCompat", children = listOf(
                node("alertTitle", "TextView", ScreenBounds(60, 270, 340, 320), "提示"),
                NodeSnapshot("android.widget.TextView", "android:id/message", "重发该消息？", null,
                    ScreenBounds(60, 340, 340, 400), true, false, emptyList(), false, enabled = true),
                node("buttons", "LinearLayout", ScreenBounds(50, 450, 355, 550), children = listOf(
                    dialogButton("android:id/button2", "取消", ScreenBounds(60, 480, 190, 530)),
                    dialogButton("android:id/button1", "确认", confirm))))))
        assertEquals(confirm, ImageSendEvidence.retryConfirm(dialog))
        val firstSend = listOf(entry.bounds to surface(2, selector), selector.bounds to surface(3, directory),
            directory.bounds to album(false), pick.bounds to album(true), finish to failed)
        fun retryChild(runtime: PublicRuntime) = ImageSendTransaction(runtime,
            { _, _, _, _ -> error("No visual request for confirmed row") }, null, { true },
            { error("Possible dispatch must retain reservation") }, parentMatches)
        replayFollowUp(initial, firstSend + listOf(icon to dialog, confirm to sent),
            ChildResult.Status.COMPLETED, ::retryChild)
        val exhausted = replayFollowUp(initial, firstSend + listOf(icon to dialog, confirm to failed),
            ChildResult.Status.UNKNOWN, ::retryChild)
        assertEquals("IMAGE_RETRY_EXHAUSTED", exhausted.reason)
        val unconfirmed = replayFollowUp(initial, firstSend, ChildResult.Status.UNKNOWN, ::retryChild,
            tapStatus = { if (it == 4) GestureStatus.UNKNOWN else GestureStatus.COMPLETED })
        assertEquals("IMAGE_RETRY_SEND_UNCONFIRMED", unconfirmed.reason)
        val unchanged = replayFollowUp(initial, listOf(entry.bounds to initial), ChildResult.Status.FAILED,
            { runtime -> ImageSendTransaction(runtime, { _, _, _, _ -> error("No image status read") },
                null, { error("No image reservation") }, { error("No image release") }, parentMatches) })
        assertEquals("IMAGE_OPEN_NO_PROGRESS", unchanged.reason)
        val emptyAlbum = surface(2, node("tab_title", "TextView", selector.bounds, "Freedom", click = true),
            node("finish", "TextView", finish, "发送"))
        val missing = replayFollowUp(initial, listOf(entry.bounds to surface(2, selector),
            selector.bounds to surface(3, directory), directory.bounds to emptyAlbum),
            ChildResult.Status.UNKNOWN, { runtime ->
                ImageSendTransaction(runtime, { _, _, _, _ -> error("No image status read") },
                    null, { error("No image reservation") }, { error("No image release") }, parentMatches)
            }, expectedReturn = false)
        assertEquals("SELECTION_UNCONFIRMED", missing.reason)
        val reserveRejected = replayFollowUp(initial, listOf(entry.bounds to surface(2, selector),
            selector.bounds to surface(3, directory), directory.bounds to album(false), pick.bounds to album(true)),
            ChildResult.Status.FAILED, { runtime ->
                ImageSendTransaction(runtime, { _, _, _, _ -> error("No image status read") },
                    null, { false }, { error("Unproved reservation must not be cleared") }, parentMatches)
            }, expectedReturn = false)
        assertEquals("IMAGE_RESERVATION_UNCONFIRMED", reserveRejected.reason)
        // Restart with pending image: only existing row evidence may be examined. No album
        // entry, new send, or retry click is allowed for an offline or unproved result.
        fun restore(runtime: PublicRuntime) = ImageSendTransaction(runtime,
            { _, _, _, _ -> error("No visual request for these node facts") }, saved,
            { error("Restored attempt must not reserve again") }, { error("Restored attempt must not release") }, parentMatches)
        val restoredFailed = replayFollowUp(failed, emptyList(), ChildResult.Status.UNKNOWN, ::restore)
        assertEquals("IMAGE_RETRY_SEND_UNCONFIRMED", restoredFailed.reason)
        val offline = replayFollowUp(chat(true, true), emptyList(), ChildResult.Status.UNKNOWN, ::restore)
        assertEquals("IMAGE_OFFLINE", offline.reason)
        val unknown = replayFollowUp(initial, emptyList(), ChildResult.Status.UNKNOWN, ::restore)
        assertEquals("IMAGE_RESULT_UNKNOWN", unknown.reason)
        replayFollowUp(initial, emptyList(), ChildResult.Status.UNKNOWN, ::restore,
            recordFailure = { error("Unknown image must not be recorded as completed") })
        replayFollowUp(sent, emptyList(), ChildResult.Status.COMPLETED, ::restore)
        replayFollowUp(sent, emptyList(), ChildResult.Status.COMPLETED, ::restore,
            recordFailure = { false })
        // Real next-child authorization and interception after a confirmed image,
        // both for the current send and for a read-only historical confirmation.
        val settingsBack = node("", "ImageButton", ScreenBounds(10, 15, 60, 65), click = true)
        val settingsOn = surface(2,
            node("", "LinearLayout", ScreenBounds(0, 0, 400, 80), children = listOf(settingsBack)),
            node("setting_layout_harass", "LinearLayout", ScreenBounds(0, 200, 400, 280), click = true,
                children = listOf(node("tv_harass_status", "TextView", ScreenBounds(280, 210, 380, 260), "已开启"))))
        val interceptionSteps = listOf(ScreenBounds(330, 10, 390, 70) to settingsOn, settingsBack.bounds to sent)
        replayFollowUp(sent, emptyList(), ChildResult.Status.COMPLETED, ::restore,
            recordFailure = { true }, followUpAfterImage = interceptionSteps)
        replayFollowUp(initial, firstSend.dropLast(1) + (finish to sent),
            ChildResult.Status.COMPLETED, ::retryChild, recordFailure = { true },
            followUpAfterImage = interceptionSteps)
        assertEquals(saved, checkpoint)
    }

}
