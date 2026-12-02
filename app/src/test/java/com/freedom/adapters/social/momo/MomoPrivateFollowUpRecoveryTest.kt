package com.freedom.adapters.social.momo

import com.freedom.core.accessibility.api.*
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import com.freedom.features.aireply.ports.ChatDraftInputTarget
import com.freedom.features.aireply.ports.PrivateChatFollowUpProgress
import com.freedom.adapters.social.momo.MomoInterceptionRecoveryPolicy.Action
import com.freedom.adapters.social.momo.MomoInterceptionRecoveryPolicy.Page
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test
import com.freedom.core.runtime.*
import com.freedom.features.aireply.ports.*
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.NodeTextCapture
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.freedom.core.runtime.RunMode
import org.junit.Assert.assertEquals

/** Adapter-level evidence tests shared by the private-message child flows. */
class MomoPrivateFollowUpRecoveryTest {
    private class Fixture {
        val pkg = "com.immomo.momo"
        val original = WindowRef(pkg, "ChatActivity", 6L, 2104)
        var live: WindowRef? = original
        var now = 1000L
        var checkpointAccepted = false
        var opens = 0
        val callbacks = mutableListOf<(GestureExecutionStatus) -> Unit>()
        val anomalies = mutableListOf<String>()
        val task = TaskCoordinator(UiOperationOwnershipCoordinator())
        val lease = requireNotNull(task.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", 1L))
        val target = ChatDraftInputTarget(pkg, original.activityClass, "window", "conversation", "session",
            NodeTarget(original, NodePath(listOf(1))), "与测试对话", lease)
        val gateway = Proxy.newProxyInstance(AccessibilityGateway::class.java.classLoader,
            arrayOf(AccessibilityGateway::class.java)) { _, method, _ ->
            if (method.name == "currentGestureWindow") live else error("Unexpected gateway call: ${method.name}")
        } as AccessibilityGateway
        val controller = MomoPrivateFollowUpController(gateway, pkg, {},
            { it == lease && task.isCurrent(lease) },
            { t, id, _ -> MomoImageSendBaseline(id, t.nodeTarget.window, t.conversationIdentityKey, lease, 1) },
            { _, reason -> anomalies += reason }, { now })
        val image = MomoImageSendTransactionController(
            accessibilityGateway = gateway, targetPackage = pkg, onLog = {},
            followUpCurrent = controller::followUpCurrent,
            originalPrivateFollowUpChat = { live == original },
            followUpWait = controller::followUpWait, followUpTerminal = controller::followUpTerminal,
            submitPrivateFollowUpStep = controller::submitPrivateFollowUpStep,
            openImageAlbum = { _, _, _, callback ->
                opens++
                callbacks += callback
                GestureSubmission.ACCEPTED
            },
            openImageAlbumDirectory = { _, _, _, _, _ -> error("unexpected directory") },
            inspectFreedomDirectory = { null }, currentAlbumSelectorConfirmed = { false },
            openFreedomAlbum = { _, _, _, _, _ -> error("unexpected freedom") },
            selectFreedomImage = { _, _, _, _, _, _ -> error("unexpected selection") },
            sendFreedomImage = { _, _, _, _, _, _, _ -> error("unexpected send") },
            freshMediaSnapshot = { null },
            submitImageRetryOpen = { _, _ -> error("unexpected retry") },
            submitImageRetryConfirm = { _, _ -> error("unexpected retry") },
            inspectImageSendResult = { _, _, _, _, _ -> error("unexpected proof") },
            nowUptimeMs = { now }
        )
        init {
            assertTrue(controller.beginPrivateFollowUp(target, "original-child", false,
                { checkpointAccepted }, { task.isCurrent(lease) }))
        }
        val child get() = requireNotNull(controller.current())
        fun observe() = controller.observe({ true }, image::observe, { error("unexpected interception") })
    }

    @Test fun checkpointFailureAndTimeoutRetainChildAndRetryOnlyAfterSourceProof() {
        val f = Fixture()
        f.observe()
        assertEquals(0, f.opens)
        f.now += 46_000L
        f.checkpointAccepted = true
        f.observe()
        assertEquals(1, f.opens)
        assertTrue(f.anomalies.contains("STAGE_OBSERVATION_TIMEOUT"))
        f.callbacks[0](GestureExecutionStatus.CANCELLED)
        f.live = null
        f.now += 46_000L
        f.observe()
        assertEquals(PrivateChatFollowUpProgress.ACTIVE, f.controller.progress())
        assertEquals(1, f.opens)
        f.live = f.original
        f.observe()
        assertEquals(PrivateFollowUpStage.WAIT_ALBUM, f.child.stage)
        f.now += 500L
        f.observe()
        assertEquals(PrivateFollowUpStage.OPEN_ALBUM, f.child.stage)
        f.observe()
        assertEquals(2, f.opens)
        assertTrue(f.child.inFlight)
        f.callbacks[0](GestureExecutionStatus.CANCELLED)
        assertTrue(f.child.inFlight)
        f.callbacks[1](GestureExecutionStatus.DEFERRED)
        assertFalse(f.child.inFlight)
        assertEquals(PrivateFollowUpStage.OPEN_ALBUM, f.child.stage)
    }

    @Test fun ambiguousSendDoesNotReopenAlbumEvenAfterTimeout() {
        val f = Fixture()
        f.checkpointAccepted = true
        f.child.stage = PrivateFollowUpStage.WAIT_SELECTION
        var sends = 0
        f.controller.submitPrivateFollowUpStep(f.child, PrivateFollowUpStage.WAIT_SEND_RESULT) {
            sends++
            GestureSubmission.REJECTED
        }
        repeat(3) {
            f.now += 46_000L
            f.observe()
            assertEquals(PrivateFollowUpStage.WAIT_SEND_RESULT, f.child.stage)
            assertEquals(PrivateChatFollowUpProgress.ACTIVE, f.controller.progress())
        }
        assertEquals(1, sends)
        assertEquals(0, f.opens)
    }

    @Test fun selectionRecoveryRequiresPositiveZeroAndInterceptionKeepsVerifiedOn() {
        val pkg = "com.immomo.momo"
        val window = WindowRef(pkg, "AlbumActivity", 10L, 3)
        fun node(id: String, cls: String, index: Int, text: String? = null) = AccessibilityNodeSnapshot(
            path = NodePath(listOf(index)), className = cls, viewId = "$pkg:id/$id",
            text = text, contentDescription = null, bounds = ScreenRect(10, 10, 150, 100),
            visible = true, enabled = true, checkable = false, checked = false, clickable = true,
            longClickable = false, scrollable = false, editable = false, selected = false, focused = false,
            childCount = 0, packageName = pkg, windowId = window.windowId)
        val title = node("tab_title", "android.widget.TextView", 0, "Freedom")
        val select = node("iv_item_select", "android.view.View", 1)
        val finish = node("finish", "android.widget.TextView", 2, "发送")
        fun snapshot(nodes: List<AccessibilityNodeSnapshot>) =
            AccessibilityTreeSnapshot(window, nodes, nodes.size, false, textCapture = NodeTextCapture.EPHEMERAL)
        assertNotNull(MomoFreedomAlbumInspector.ownedUnselectedTarget(snapshot(listOf(title, select, finish)), pkg))
        assertNull(MomoFreedomAlbumInspector.ownedUnselectedTarget(snapshot(listOf(title, select)), pkg))
        assertNull(MomoFreedomAlbumInspector.ownedUnselectedTarget(snapshot(listOf(title, select, finish.copy(text = "发送(1)"))), pkg))
        assertNull(MomoFreedomAlbumInspector.ownedUnselectedTarget(snapshot(listOf(title, select, finish.copy(text = "发送(2)"))), pkg))
        assertNull(MomoFreedomAlbumInspector.ownedUnselectedTarget(snapshot(listOf(title, select, finish)).copy(truncated = true), pkg))
        with(MomoInterceptionRecoveryPolicy) {
            assertEquals(Action.ENABLE, reconcile(Page.POPUP_OFF, false).action)
            assertEquals(Action.WAIT, reconcile(Page.UNKNOWN, false).action)
            val on = reconcile(Page.POPUP_ON, false)
            assertEquals(Action.DISMISS, on.action)
            assertTrue(reconcile(Page.POPUP_STATE_UNKNOWN, on.verifiedOn).verifiedOn)
            assertEquals(Action.BACK, reconcile(Page.SETTINGS_ON, true).action)
            assertEquals(Action.COMPLETE, reconcile(Page.ORIGINAL_CHAT, true).action)
        }
    }

    // Focused component protection; the existing golden closure and its assertions remain intact.
    @Test
    fun userEditDuringFocusIsPreserved() = LiveComposerFixture().userEditDuringFocusIsPreserved()

    @Test
    fun permissionRevokedBetweenFocusAndWriteNeverMutatesComposer() = LiveComposerFixture().permissionRevokedBetweenFocusAndWriteNeverMutatesComposer()

    @Test
    fun greetingCallbackCannotReuseLeaseAfterTaskSwitchDuringFocus() = LiveComposerFixture().greetingCallbackCannotReuseLeaseAfterTaskSwitchDuringFocus()

    private class LiveComposerFixture {
        private class Field(var text: String = "") : MomoDraftInputController.Field {
            var focused = true
            var acceptsWrite = true
            var writes = 0
            var onFocus: () -> Unit = {}
            override fun readText() = text
            override fun focus(): Boolean { onFocus(); return focused }
            override fun setText(text: String): Boolean {
                writes++
                if (acceptsWrite) this.text = text
                return acceptsWrite
            }
        }
        // 故意使用旧窗口、无效标题元数据和不存在的路径；当前正确输入框仍应可写。

        private val target = ChatDraftInputTarget("old", "oldActivity", "", "", "",
            NodeTarget(WindowRef("old", "oldActivity", -10, -1), NodePath(listOf(99))))

        fun userEditDuringFocusIsPreserved() {
            val field = Field()
            field.onFocus = { field.text = "人工输入" }
            val controller = MomoDraftInputController { operation -> operation(field) }
            assertEquals(ChatDraftInputStatus.INPUT_NOT_EMPTY, controller.writeDraft(target, "", "草稿").status)
            assertEquals("人工输入", field.text)
            assertEquals(0, field.writes)
        }

        fun permissionRevokedBetweenFocusAndWriteNeverMutatesComposer() {
            val field = Field()
            var authorized = true
            val controller = MomoDraftInputController { operation ->
                operation(object : MomoDraftInputController.Field {
                    override fun readText() = field.text
                    override fun focus(): Boolean {
                        authorized = false
                        return true
                    }
                    override fun setText(text: String): Boolean {
                        if (!authorized) return false
                        field.text = text
                        return true
                    }
                })
            }
            assertEquals(ChatDraftInputStatus.ACTION_REJECTED, controller.writeDraft(target, "", "草稿").status)
            assertEquals("", field.text)
        }

        fun greetingCallbackCannotReuseLeaseAfterTaskSwitchDuringFocus() {
            val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
            val privateLease = requireNotNull(tasks.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", 2L))
            val greetingsLease = requireNotNull(tasks.transfer(privateLease, "AI_REPLY_RECEIVED_GREETINGS"))
            val gate = UiWriteAuthorization(tasks, { 2L }, { RunMode.AI_REPLY })
            val field = Field()
            val controller = MomoDraftInputController { operation ->
                operation(object : MomoDraftInputController.Field {
                    override fun readText() = field.text
                    override fun focus(): Boolean {
                        val focused = gate.withBoundAuthorizedWrite(UiWriteScope.VERIFIED_GREETING_COMPOSER, greetingsLease) {
                            true
                        } ?: false
                        if (focused) tasks.transfer(greetingsLease, "AI_REPLY_PRIVATE_MESSAGES")
                        return focused
                    }
                    override fun setText(text: String): Boolean =
                        gate.withBoundAuthorizedWrite(UiWriteScope.VERIFIED_GREETING_COMPOSER, greetingsLease) {
                            field.text = text
                            true
                        } ?: false
                })
            }
            assertEquals(ChatDraftInputStatus.ACTION_REJECTED, controller.writeDraft(target, "", "草稿").status)
            assertEquals("", field.text)
        }
    }

    @Test
    fun newOutgoingImageMustBeNewTailOfOriginalChat() = MediaProofFixture().newOutgoingImageMustBeNewTailOfOriginalChat()

    @Test
    fun retryConfirmationNeedsExactDialogAndUniqueControls() = MediaProofFixture().retryConfirmationNeedsExactDialogAndUniqueControls()

    private class MediaProofFixture {
        private val pkg = "com.immomo.momo"

        private val original = WindowRef(pkg, MomoChatPageContract.CHAT_DETAIL_ACTIVITY, 1L, 7)

        private val lease = TaskCoordinator(UiOperationOwnershipCoordinator()).tryAcquire("AI_REPLY_PRIVATE_MESSAGES", 1L)!!

        private val target = ChatDraftInputTarget(pkg, original.activityClass, "window", "conversation", "session",
            NodeTarget(original, NodePath(listOf(1))), "与测试对话", lease)

        private val screen = ScreenRect(0, 0, 720, 1600)

        private val listBounds = ScreenRect(0, 168, 720, 1359)

        private val rowBounds = ScreenRect(0, 959, 720, 1359)

        private val contentBounds = ScreenRect(243, 1029, 625, 1359)

        private val statusBounds = ScreenRect(252, 1311, 284, 1343)

        fun newOutgoingImageMustBeNewTailOfOriginalChat() {
            val before = snapshot(original, 1)
            val baseline = MomoImageSendEvidenceInspector.baseline(before, target, "media-1")!!
            assertNull(MomoImageSendEvidenceInspector.newImage(before, baseline, target))
            val after = snapshot(original.copy(generation = 4L), 2)
            assertNotNull(MomoImageSendEvidenceInspector.newImage(after, baseline, target))
            assertNull(MomoImageSendEvidenceInspector.newImage(snapshot(original.copy(windowId = 8), 2), baseline, target))
            assertNull(MomoImageSendEvidenceInspector.newImage(snapshot(original, 3), baseline, target))
            assertNull(MomoImageSendEvidenceInspector.newImage(after.copy(nodes = after.nodes.map {
                if (it.viewId.endsWith(":id/message_layout_avatarcontainer")) it.copy(viewId = "$pkg:id/message_iv_avatar_container") else it
            }), baseline, target))
        }

        fun retryConfirmationNeedsExactDialogAndUniqueControls() {
            val window = original.copy(windowId = 9, generation = 5L)
            fun dialogNode(id: String, cls: String, path: List<Int>, text: String? = null,
                           button: Boolean = false) = AccessibilityNodeSnapshot(
                NodePath(path), cls, id, text, null, screen, true, true,
                false, false, button, false, false, false, false, false, 0,
                pkg, window.windowId, actions = if (button) listOf(AccessibilityActionSnapshot(16)) else emptyList()
            )
            val nodes = listOf(
                dialogNode("", "android.widget.FrameLayout", emptyList()),
                dialogNode("$pkg:id/parentPanel", "androidx.appcompat.widget.LinearLayoutCompat", listOf(0)),
                dialogNode("$pkg:id/alertTitle", "android.widget.TextView", listOf(0, 0), "提示"),
                dialogNode("android:id/message", "android.widget.TextView", listOf(0, 1), "重发该消息？"),
                dialogNode("android:id/button2", "android.widget.Button", listOf(0, 2, 0), "取消", true),
                dialogNode("android:id/button1", "android.widget.Button", listOf(0, 2, 1), "确认", true)
            )
            val dialog = AccessibilityTreeSnapshot(window, nodes, nodes.size, false, textCapture = NodeTextCapture.EPHEMERAL)
            assertNotNull(MomoImageSendEvidenceInspector.retryConfirmation(dialog))
            assertNull(MomoImageSendEvidenceInspector.retryConfirmation(dialog.copy(nodes = nodes.map {
                if (it.viewId == "android:id/message") it.copy(text = "删除该消息？") else it
            })))
            assertNull(MomoImageSendEvidenceInspector.retryConfirmation(dialog.copy(nodes = nodes + nodes.last().copy(path = NodePath(listOf(0, 3))))))
            assertNull(MomoImageSendEvidenceInspector.retryConfirmation(dialog.copy(truncated = true)))
        }

        private fun snapshot(window: WindowRef, count: Int): AccessibilityTreeSnapshot {
            fun node(id: String, cls: String, path: List<Int>, bounds: ScreenRect,
                     text: String? = null, clickable: Boolean = false) = AccessibilityNodeSnapshot(
                path = NodePath(path), className = cls, viewId = "$pkg:id/$id", text = text, contentDescription = null,
                bounds = bounds, visible = true, enabled = true, checkable = false, checked = false,
                clickable = clickable, longClickable = false, scrollable = false, editable = false,
                selected = false, focused = false, childCount = 0, packageName = pkg, windowId = window.windowId
            )
            val nodes = listOf(
                node("root", "android.widget.FrameLayout", emptyList(), screen),
                node("chat_user_name", "android.widget.TextView", listOf(0), ScreenRect(100, 70, 400, 120), "与测试对话"),
                node("message_ed_msgeditor", "android.widget.EditText", listOf(1), ScreenRect(100, 1360, 400, 1420)),
                node("message_btn_openemotes", "android.widget.ImageView", listOf(2), ScreenRect(410, 1360, 450, 1420)),
                node("message_chat_recycler_view", MomoChatPageContract.MESSAGE_LIST_CLASS_NAME, listOf(3), listBounds)
                    .copy(collection = AccessibilityCollectionSnapshot(count, 1, false)),
                node("message_root", "android.widget.RelativeLayout", listOf(3, 0), rowBounds)
                    .copy(collectionItem = AccessibilityCollectionItemSnapshot(count - 1, 1, 0, 1, false, false)),
                node("message_layout_avatarcontainer", "android.widget.RelativeLayout", listOf(3, 0, 0), ScreenRect(616, 1029, 706, 1119)),
                node("message_content_layout", "android.widget.LinearLayout", listOf(3, 0, 1), contentBounds),
                node("image_content", "android.widget.ImageView", listOf(3, 0, 1, 0), ScreenRect(299, 1044, 611, 1344), clickable = true),
                node("message_status_view", "android.widget.FrameLayout", listOf(3, 0, 1, 1), ScreenRect(243, 1302, 293, 1352)),
                node("iv_message_status", "android.widget.ImageView", listOf(3, 0, 1, 1, 0), statusBounds)
            )
            return AccessibilityTreeSnapshot(window, nodes, nodes.size, false, textCapture = NodeTextCapture.EPHEMERAL)
        }
    }
}

class MomoAlbumArrivalInspectorTest {
    private val anchors = mapOf("tv_navigation" to 1, "tab_title" to 1, "finish" to 1, "rl_recycler" to 1)
    @Test fun requiresCompleteUniqueAlbumShell() {
        assertTrue(MomoAlbumArrivalInspector.matches("com.immomo.momo", anchors))
        assertFalse(MomoAlbumArrivalInspector.matches("com.immomo.momo", anchors - "finish"))
        assertFalse(MomoAlbumArrivalInspector.matches("com.immomo.momo", anchors + ("tab_title" to 2)))
        assertFalse(MomoAlbumArrivalInspector.matches("other", anchors))
    }
}

class MomoAlbumDirectoryInspectorTest {
    private val target = "com.immomo.momo"
    private val window = WindowRef(target, "", generation = 3, windowId = 7)
    private val nodes = listOf(
        node("recycler_layout", "FrameLayout", emptyList()),
        node("recycler_view", "RecyclerView", listOf(0)).copy(scrollable = true),
        node("", "RelativeLayout", listOf(0, 0)).copy(clickable = true),
        node("", "LinearLayout", listOf(0, 0, 0)),
        node("diretory_name", "TextView", listOf(0, 0, 0, 0)).copy(text = "Freedom"),
        node("image_count", "TextView", listOf(0, 0, 0, 1)).copy(text = "1张")
    )
    private val snapshot = AccessibilityTreeSnapshot(
        window, nodes, nodes.size, false, textCapture = NodeTextCapture.EPHEMERAL
    )

    @Test
    fun waitsForUnifiedWindowGenerationWithoutRequiringChildActivity() {
        val album = WindowRef(target, "AlbumActivity", generation = 2, windowId = 6)
        val earlyRoot = WindowRef(target, "", generation = album.generation, windowId = window.windowId)
        assertFalse(MomoAlbumDirectoryInspector.isNewDirectoryWindow(album, earlyRoot, target))
        assertTrue(MomoAlbumDirectoryInspector.isNewDirectoryWindow(album, window, target))
        assertFalse(MomoAlbumDirectoryInspector.isNewDirectoryWindow(album, window.copy(windowId = album.windowId), target))
        assertFalse(MomoAlbumDirectoryInspector.isNewDirectoryWindow(album, window.copy(packageName = "other"), target))
    }

    @Test
    fun confirmsDropdownFromUniqueListAndDirectoryRow() {
        assertTrue(MomoAlbumDirectoryInspector.isConfirmed(snapshot, target))
    }

    @Test
    fun rejectsTruncationAmbiguityOrDirectoryFromAnotherWindow() {
        val otherWindowRow = nodes.dropLast(1) + nodes.last().copy(windowId = 8)
        val duplicateList = nodes + nodes[1].copy(path = NodePath(listOf(1)))
        assertFalse(MomoAlbumDirectoryInspector.isConfirmed(snapshot.copy(truncated = true), target))
        assertFalse(MomoAlbumDirectoryInspector.isConfirmed(snapshot.copy(nodes = duplicateList), target))
        assertFalse(MomoAlbumDirectoryInspector.isConfirmed(snapshot.copy(nodes = otherWindowRow), target))
    }

    @Test
    fun freedomNameNotWholeRowIsTheTapTarget() {
        val name = ScreenRect(40, 35, 95, 55)
        val updated = nodes.map {
            if (it.viewId.endsWith(":id/diretory_name")) it.copy(bounds = name) else it
        }
        val targetEvidence = MomoAlbumDirectoryInspector.resolveFreedom(snapshot.copy(nodes = updated), target)
        org.junit.Assert.assertEquals(name, targetEvidence?.nameBounds)
        org.junit.Assert.assertEquals(1, targetEvidence?.imageCount)
        val duplicate = updated + updated[4].copy(path = NodePath(listOf(0, 0, 0, 2)))
        org.junit.Assert.assertNull(MomoAlbumDirectoryInspector.resolveFreedom(snapshot.copy(nodes = duplicate), target))
        org.junit.Assert.assertNull(MomoAlbumDirectoryInspector.resolveFreedom(
            snapshot.copy(nodes = updated.map { if (it.viewId.endsWith(":id/image_count")) it.copy(text = "0张") else it }), target))
    }

    @Test
    fun ownedChildFindsUniqueFreedomNameWithoutActivityOrDirectoryFingerprint() {
        val name = nodes[4].copy(viewId = "", text = "freedom", path = NodePath(listOf(4)))
        val simple = snapshot.copy(nodes = listOf(name))
        val found = MomoAlbumDirectoryInspector.resolveFreedomName(simple, target)
        org.junit.Assert.assertEquals(name.bounds, found?.nameBounds)
        org.junit.Assert.assertNull(found?.imageCount)
        org.junit.Assert.assertFalse(MomoAlbumDirectoryInspector.isConfirmed(simple, target))
        org.junit.Assert.assertNull(MomoAlbumDirectoryInspector.resolveFreedomName(
            simple.copy(nodes = listOf(name, name.copy(path = NodePath(listOf(5))))), target))
        org.junit.Assert.assertNull(MomoAlbumDirectoryInspector.resolveFreedomName(
            simple.copy(nodes = listOf(name.copy(windowId = 8))), target))
        org.junit.Assert.assertNull(MomoAlbumDirectoryInspector.resolveFreedomName(
            simple.copy(nodes = listOf(name.copy(visible = false))), target))
        org.junit.Assert.assertNull(MomoAlbumDirectoryInspector.resolveFreedomName(
            simple.copy(truncated = true), target))
    }

    private fun node(id: String, type: String, path: List<Int>) = AccessibilityNodeSnapshot(
        path = NodePath(path),
        className = if (type == "RecyclerView") "androidx.recyclerview.widget.RecyclerView"
            else "android.widget.$type",
        viewId = if (id.isEmpty()) "" else "$target:id/$id",
        text = null,
        contentDescription = null,
        bounds = ScreenRect(10, 10, 150, 100),
        visible = true,
        enabled = true,
        checkable = false,
        checked = false,
        clickable = false,
        longClickable = false,
        scrollable = false,
        editable = false,
        selected = false,
        focused = false,
        childCount = 0,
        packageName = target,
        windowId = window.windowId
    )
}

class MomoAlbumGesturePermitTest {
    private val album = WindowRef("com.immomo.momo", "AlbumActivity", 10L, 3)

    @Test
    fun onlyExactCommandCanUseThePermit() {
        val permit = MomoAlbumGesturePermit("media-1", album, { album }, { true }, "selector-1")
        assertTrue(permit.matchesCommand("selector-1"))
        assertFalse(permit.matchesCommand("media-1"))
        assertFalse(permit.matchesCommand("other-gesture"))
        assertFalse(permit.matchesCommand(null))
    }

    @Test
    fun freshTargetEvidenceIsExplicitAndFailsClosed() {
        var current = true
        val permit = MomoAlbumGesturePermit("media-1", album, { album }, { true }, "selector-1", { current })
        assertTrue(permit.confirmsCurrentTarget())
        current = false
        assertFalse(permit.confirmsCurrentTarget())
        assertFalse(MomoAlbumGesturePermit("media-1", album, { album }, { true }).confirmsCurrentTarget())
    }

    @Test
    fun directoryPermitBindsActualBlankActivityWindowAndFreshTarget() {
        val child = WindowRef(album.packageName, "", 11L, 4)
        var live = child
        var owns = true
        var target = true
        val permit = MomoAlbumGesturePermit("media-1", child, { live }, { owns },
            "freedom-name", { target }, transactionChildAction = true)
        assertTrue(permit.transactionChildAction)
        assertTrue(permit.matchesCommand("freedom-name"))
        assertFalse(permit.matchesCommand("selector"))
        assertTrue(permit.permits(RunMode.AI_REPLY, child.packageName, child.windowId, ""))
        assertTrue(permit.confirmsCurrentTarget())
        target = false
        assertFalse(permit.confirmsCurrentTarget())
        target = true
        live = child.copy(generation = 12L)
        assertFalse(permit.permits(RunMode.AI_REPLY, child.packageName, child.windowId, ""))
        live = child
        owns = false
        assertFalse(permit.permits(RunMode.AI_REPLY, child.packageName, child.windowId, ""))
        assertFalse(MomoAlbumGesturePermit("media-1", child, { child }, { true }).transactionChildAction)
    }

    @Test
    fun staleWindowOwnerOrModeCannotDispatch() {
        var current = album
        var owns = true
        val permit = MomoAlbumGesturePermit("media-1", album, { current }, { owns }, "selector-1")
        fun allowed() = permit.permits(RunMode.AI_REPLY, album.packageName, album.windowId, album.activityClass)
        assertTrue(allowed())
        assertFalse(permit.permits(RunMode.ACCOUNT_BROWSE, album.packageName, album.windowId, album.activityClass))
        assertFalse(permit.permits(RunMode.AI_REPLY, album.packageName, 4, album.activityClass))
        assertFalse(permit.permits(RunMode.AI_REPLY, album.packageName, album.windowId, "OtherActivity"))
        current = album.copy(generation = 11L)
        assertFalse(allowed())
        current = album
        owns = false
        assertFalse(allowed())
    }
}

class MomoAlbumSelectorInspectorTest {
    @Test fun requiresUniqueUsableSelector() {
        fun resolve(title: String = "相册", titles: Int = 1, arrows: Int = 1,
                    hierarchy: Boolean = true, usable: Boolean = true, right: Int = 420) =
            MomoAlbumSelectorInspector.resolve(title, titles, arrows, hierarchy, usable, 315, 887, right, 975)
        assertEquals("相册", resolve()?.title)
        assertEquals("Freedom", resolve(title = "Freedom")?.title)
        assertNull(resolve(title = ""))
        assertNull(resolve(titles = 2))
        assertNull(resolve(arrows = 0))
        assertNull(resolve(hierarchy = false))
        assertNull(resolve(usable = false))
        assertNull(resolve(right = 315))
    }
}

class MomoDraftInputControllerTest {
    private class Field(var text: String = "") : MomoDraftInputController.Field {
        var focused = true
        var acceptsWrite = true
        var writes = 0
        var onFocus: () -> Unit = {}
        override fun readText() = text
        override fun focus(): Boolean { onFocus(); return focused }
        override fun setText(text: String): Boolean {
            writes++
            if (acceptsWrite) this.text = text
            return acceptsWrite
        }
    }
    // 故意使用旧窗口、无效标题元数据和不存在的路径；当前正确输入框仍应可写。
    private val target = ChatDraftInputTarget("old", "oldActivity", "", "", "",
        NodeTarget(WindowRef("old", "oldActivity", -10, -1), NodePath(listOf(99))))

    @Test fun correctLiveComposerWorksWithStaleMetadata() {
        val field = Field()
        val controller = MomoDraftInputController { operation -> operation(field) }
        assertEquals(ChatDraftInputStatus.WRITTEN, controller.writeDraft(target, "", "你好").status)
        assertEquals(ChatDraftInputStatus.VERIFIED, controller.verifyDraft(target, "你好").status)
        assertEquals("你好", field.text)
    }

    @Test fun focusReplacementUsesFreshComposer() {
        val before = Field(); val after = Field(); var current = before
        before.onFocus = { current = after }
        val controller = MomoDraftInputController { operation -> operation(current) }
        assertEquals(ChatDraftInputStatus.WRITTEN, controller.writeDraft(target, "", "新草稿").status)
        assertEquals(0, before.writes)
        assertEquals("新草稿", after.text)
    }



    @Test fun rejectedFocusNeverCallsSetText() {
        val field = Field()
        field.focused = false
        val controller = MomoDraftInputController { operation -> operation(field) }
        assertEquals(ChatDraftInputStatus.ACTION_REJECTED, controller.writeDraft(target, "", "草稿").status)
        assertEquals("", field.text)
        assertEquals(0, field.writes)
    }



    @Test fun validatedGreetingOwnerCanInputWithoutPrivateComposerScope() {
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val privateLease = requireNotNull(tasks.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", 1L))
        val greetingLease = requireNotNull(tasks.transfer(privateLease, "AI_REPLY_RECEIVED_GREETINGS"))
        val gate = UiWriteAuthorization(tasks, { 1L }, { RunMode.AI_REPLY })
        var liveChatMatches = true
        val field = Field()
        val controller = MomoDraftInputController { operation ->
            operation(object : MomoDraftInputController.Field {
                override fun readText() = field.text
                override fun focus(): Boolean = liveChatMatches &&
                    (gate.withBoundAuthorizedWrite(UiWriteScope.VERIFIED_GREETING_COMPOSER, greetingLease) { true } ?: false)
                override fun setText(text: String): Boolean {
                    if (!liveChatMatches) return false
                    return gate.withBoundAuthorizedWrite(UiWriteScope.VERIFIED_GREETING_COMPOSER, greetingLease) {
                        field.text = text
                        true
                    } ?: false
                }
            })
        }
        assertFalse(gate.permits(UiWriteScope.AI_COMPOSER))
        assertEquals(ChatDraftInputStatus.WRITTEN, controller.writeDraft(target, "", "你好").status)
        assertEquals("你好", field.text)
        liveChatMatches = false
        assertEquals(ChatDraftInputStatus.ACTION_REJECTED, controller.writeDraft(target, "你好", "你好呀").status)
        assertEquals("你好", field.text)
    }


    @Test fun noCorrectComposerReturnsFailureWithoutWrite() {
        val controller = MomoDraftInputController {
            ChatDraftInputResult(ChatDraftInputStatus.INPUT_NOT_FOUND, "CURRENT_WRITABLE_INPUT_NOT_FOUND")
        }
        assertEquals(ChatDraftInputStatus.INPUT_NOT_FOUND, controller.writeDraft(target, "", "草稿").status)
    }

    @Test fun rejectedWriteAndVerificationMismatchRemainFailures() {
        val field = Field(); field.acceptsWrite = false
        val controller = MomoDraftInputController { operation -> operation(field) }
        assertEquals(ChatDraftInputStatus.ACTION_REJECTED, controller.writeDraft(target, "", "草稿").status)
        assertEquals(ChatDraftInputStatus.TEXT_MISMATCH, controller.verifyDraft(target, "草稿").status)
    }
}

class MomoImageEntryPolicyTest {
    private val pkg = "com.immomo.momo"
    private val entry = MomoImageEntryEvidence(
        MomoImageEntryPolicy.ENTRY_ID, MomoImageEntryPolicy.PARENT_ID,
        "android.widget.ImageView", pkg, true, true, true, 10, 20, 40, 50
    )

    @Test fun acceptsUniqueValidEntry() {
        assertEquals(entry, MomoImageEntryPolicy.resolve(pkg, listOf(entry)))
    }

    @Test fun ownedChatEntryDoesNotRequireFunctionLayout() {
        val relocated = entry.copy(parentId = "")
        assertEquals(relocated, MomoImageEntryPolicy.resolveOwned(pkg, listOf(relocated)))
        assertNull(MomoImageEntryPolicy.resolveOwned(pkg, listOf(relocated, relocated)))
        assertNull(MomoImageEntryPolicy.resolveOwned(pkg, listOf(relocated.copy(clickable = false))))
        assertNull(MomoImageEntryPolicy.resolveOwned(pkg, listOf(relocated.copy(packageName = "other"))))
    }

    @Test fun rejectsMissingOrAmbiguousEntry() {
        assertNull(MomoImageEntryPolicy.resolve(pkg, emptyList()))
        assertNull(MomoImageEntryPolicy.resolve(pkg, listOf(entry, entry)))
    }

    @Test fun rejectsWrongHierarchyOrUnavailableEntry() {
        listOf(entry.copy(parentId = "other"), entry.copy(visible = false),
            entry.copy(enabled = false), entry.copy(clickable = false),
            entry.copy(right = entry.left), entry.copy(packageName = "other"),
            entry.copy(className = "android.widget.Button"), entry.copy(viewId = "other")
        ).forEach { assertNull(MomoImageEntryPolicy.resolve(pkg, listOf(it))) }
    }
}

class MomoImageSendEvidenceInspectorTest {
    private val pkg = "com.immomo.momo"
    private val original = WindowRef(pkg, MomoChatPageContract.CHAT_DETAIL_ACTIVITY, 1L, 7)
    private val lease = TaskCoordinator(UiOperationOwnershipCoordinator()).tryAcquire("AI_REPLY_PRIVATE_MESSAGES", 1L)!!
    private val target = ChatDraftInputTarget(pkg, original.activityClass, "window", "conversation", "session",
        NodeTarget(original, NodePath(listOf(1))), "与测试对话", lease)
    private val screen = ScreenRect(0, 0, 720, 1600)
    private val listBounds = ScreenRect(0, 168, 720, 1359)
    private val rowBounds = ScreenRect(0, 959, 720, 1359)
    private val contentBounds = ScreenRect(243, 1029, 625, 1359)
    private val statusBounds = ScreenRect(252, 1311, 284, 1343)


    @Test
    fun baselineOnlyNeedsOptionalCountNotComposerEmotesOrVisibleTail() {
        val before = snapshot(original, 1)
        val countOnly = before.copy(nodes = before.nodes.filter {
            it.viewId.endsWith(":id/message_chat_recycler_view")
        })
        val baseline = MomoImageSendEvidenceInspector.baseline(countOnly, target, "media-1")
        assertEquals(1, baseline?.rowCount)
        assertNull(MomoImageSendEvidenceInspector.baseline(countOnly.copy(nodes = emptyList()), target, "media-1"))
    }

    @Test
    fun orangeUnreadAndGreenReadAreSuccessOnlyWithNonClickableStatus() {
        val orange = IntArray(1024) { 0xFFFFA020.toInt() }
        val green = IntArray(1024) { 0xFF20BB60.toInt() }
        val pink = IntArray(1024) { 0xFFFF306A.toInt() }
        val grey = IntArray(1024) { 0xFFAAAAAA.toInt() }
        assertEquals(MomoImageSendResult.SUCCESS, MomoImageSendEvidenceInspector.classifyPixels(orange, false))
        assertEquals(MomoImageSendResult.SUCCESS, MomoImageSendEvidenceInspector.classifyPixels(green, false))
        assertEquals(MomoImageSendResult.UNKNOWN, MomoImageSendEvidenceInspector.classifyPixels(orange, true))
        assertEquals(MomoImageSendResult.FAILED, MomoImageSendEvidenceInspector.classifyPixels(pink, true))
        assertEquals(MomoImageSendResult.UNKNOWN, MomoImageSendEvidenceInspector.classifyPixels(pink, false))
        assertEquals(MomoImageSendResult.UNKNOWN, MomoImageSendEvidenceInspector.classifyPixels(grey, false))
    }

    @Test
    fun capturedNodeStatesDistinguishSuccessFailureAndSending() {
        val baseline = MomoImageSendEvidenceInspector.baseline(snapshot(original, 30), target, "media-1")!!
        val sent = statusSnapshot(false)
        val failed = statusSnapshot(true)
        val sending = statusSnapshot(null)
        assertEquals(MomoImageSendResult.SUCCESS, MomoImageSendEvidenceInspector.newImage(sent, baseline, target)?.nodeResult)
        assertEquals(MomoImageSendResult.FAILED, MomoImageSendEvidenceInspector.newImage(failed, baseline, target)?.nodeResult)
        assertEquals(MomoImageSendResult.SENDING, MomoImageSendEvidenceInspector.newImage(sending, baseline, target)?.nodeResult)
        assertNull(MomoImageSendEvidenceInspector.newImage(failed.copy(nodes = failed.nodes.map {
            if (it.viewId.endsWith(":id/iv_message_status")) it.copy(actions = emptyList()) else it
        }), baseline, target))
        assertNull(MomoImageSendEvidenceInspector.newImage(failed.copy(nodes = failed.nodes +
            sending.nodes.single { it.viewId.endsWith(":id/progress_text") }), baseline, target))
        assertNull(MomoImageSendEvidenceInspector.newImage(failed.copy(nodes = failed.nodes.map {
            if (it.viewId.endsWith(":id/message_chat_recycler_view"))
                it.copy(collection = AccessibilityCollectionSnapshot(32, 1, false)) else it
        }), baseline, target))
    }


    @Test
    fun offlineBannerIsSeparateFromSendResult() {
        val failed = statusSnapshot(true)
        val banner = failed.nodes.first().copy(path = NodePath(listOf(8)),
            viewId = "$pkg:id/toptip_text", className = "android.widget.TextView", text = "当前没有网络，通讯已断开")
        assertEquals(false, MomoImageSendEvidenceInspector.networkDisconnected(failed))
        assertEquals(true, MomoImageSendEvidenceInspector.networkDisconnected(failed.copy(nodes = failed.nodes + banner)))
    }

    private fun statusSnapshot(clickable: Boolean?): AccessibilityTreeSnapshot {
        val base = snapshot(original.copy(generation = 4L), 31)
        val status = base.nodes.single { it.viewId.endsWith(":id/iv_message_status") }
        val body = base.nodes.single { it.viewId.endsWith(":id/image_content") }
        val container = base.nodes.single { it.viewId.endsWith(":id/message_status_view") }
        val rows = base.nodes.filter { it != status }.map {
            if (it == container) it.copy(childCount = if (clickable == null) 0 else 2) else it
        }
        val extra = if (clickable == null) listOf(body.copy(
            path = NodePath(body.path.childIndices.dropLast(1) + 2),
            viewId = "$pkg:id/progress_text", className = "android.widget.TextView", text = "0%",
            clickable = false, bounds = ScreenRect(423, 1171, 486, 1217)
        )) else listOf(
            status.copy(path = NodePath(container.path.childIndices + 1),
                clickable = clickable, focusable = clickable,
                actions = if (clickable) listOf(AccessibilityActionSnapshot(16)) else emptyList()),
            status.copy(viewId = "$pkg:id/iv_message_status_svga", bounds = container.bounds)
        )
        return base.copy(nodes = rows + extra)
    }

    private fun snapshot(window: WindowRef, count: Int): AccessibilityTreeSnapshot {
        fun node(id: String, cls: String, path: List<Int>, bounds: ScreenRect,
                 text: String? = null, clickable: Boolean = false) = AccessibilityNodeSnapshot(
            path = NodePath(path), className = cls, viewId = "$pkg:id/$id", text = text, contentDescription = null,
            bounds = bounds, visible = true, enabled = true, checkable = false, checked = false,
            clickable = clickable, longClickable = false, scrollable = false, editable = false,
            selected = false, focused = false, childCount = 0, packageName = pkg, windowId = window.windowId
        )
        val nodes = listOf(
            node("root", "android.widget.FrameLayout", emptyList(), screen),
            node("chat_user_name", "android.widget.TextView", listOf(0), ScreenRect(100, 70, 400, 120), "与测试对话"),
            node("message_ed_msgeditor", "android.widget.EditText", listOf(1), ScreenRect(100, 1360, 400, 1420)),
            node("message_btn_openemotes", "android.widget.ImageView", listOf(2), ScreenRect(410, 1360, 450, 1420)),
            node("message_chat_recycler_view", MomoChatPageContract.MESSAGE_LIST_CLASS_NAME, listOf(3), listBounds)
                .copy(collection = AccessibilityCollectionSnapshot(count, 1, false)),
            node("message_root", "android.widget.RelativeLayout", listOf(3, 0), rowBounds)
                .copy(collectionItem = AccessibilityCollectionItemSnapshot(count - 1, 1, 0, 1, false, false)),
            node("message_layout_avatarcontainer", "android.widget.RelativeLayout", listOf(3, 0, 0), ScreenRect(616, 1029, 706, 1119)),
            node("message_content_layout", "android.widget.LinearLayout", listOf(3, 0, 1), contentBounds),
            node("image_content", "android.widget.ImageView", listOf(3, 0, 1, 0), ScreenRect(299, 1044, 611, 1344), clickable = true),
            node("message_status_view", "android.widget.FrameLayout", listOf(3, 0, 1, 1), ScreenRect(243, 1302, 293, 1352)),
            node("iv_message_status", "android.widget.ImageView", listOf(3, 0, 1, 1, 0), statusBounds)
        )
        return AccessibilityTreeSnapshot(window, nodes, nodes.size, false, textCapture = NodeTextCapture.EPHEMERAL)
    }
}

class MomoInterceptionRecoveryPolicyTest {
    private val policy = MomoInterceptionRecoveryPolicy

    @Test fun capturedSettingsStatusIsExact() {
        assertEquals(false, policy.settingsChecked(""))
        assertEquals(true, policy.settingsChecked("已开启"))
        assertNull(policy.settingsChecked("未开启"))
        assertNull(policy.settingsChecked("正在开启"))
    }

    @Test fun alreadyEnabledSettingsSkipsPopupAndToggle() {
        val result = policy.reconcile(Page.SETTINGS_ON, false)
        assertEquals(Action.BACK, result.action)
        assertTrue(result.verifiedOn)
    }

    @Test fun offAfterRejectedOrAmbiguousTapReacquiresInsteadOfTerminating() {
        assertEquals(Action.OPEN_SETTINGS, policy.reconcile(Page.ORIGINAL_CHAT, false).action)
        assertEquals(Action.OPEN_CONTROL, policy.reconcile(Page.SETTINGS_OFF, false).action)
        val result = policy.reconcile(Page.POPUP_OFF, false)
        assertEquals(Action.ENABLE, result.action)
        assertFalse(result.verifiedOn)
    }

    @Test fun positiveSwitchAndReturnNeverToggleAgain() {
        val popup = policy.reconcile(Page.POPUP_ON, false)
        assertEquals(Action.DISMISS, popup.action)
        val settings = policy.reconcile(Page.SETTINGS_ON, popup.verifiedOn)
        assertEquals(Action.BACK, settings.action)
        assertEquals(Action.COMPLETE, policy.reconcile(Page.ORIGINAL_CHAT, settings.verifiedOn).action)
    }

    @Test fun partialSettingsAndPopupEvidenceNeverAuthorizeMutation() {
        for (page in listOf(Page.SETTINGS_IDENTITY_UNCONFIRMED,
            Page.POPUP_SOURCE_UNCONFIRMED, Page.POPUP_STATE_UNKNOWN)) {
            assertEquals(Action.WAIT, policy.reconcile(page, false).action)
            assertFalse(policy.reconcile(page, false).verifiedOn)
            assertEquals(Action.WAIT, policy.reconcile(page, true).action)
            assertTrue(policy.reconcile(page, true).verifiedOn)
        }
    }

    @Test fun delayedSettingsAndRejectedToggleReconcileThroughOriginalChat() {
        var verifiedOn = false
        val sequence = listOf(
            Page.ORIGINAL_CHAT to Action.OPEN_SETTINGS,
            Page.UNKNOWN to Action.WAIT,
            Page.SETTINGS_IDENTITY_UNCONFIRMED to Action.WAIT,
            Page.SETTINGS_STATE_UNKNOWN to Action.OPEN_CONTROL,
            Page.SETTINGS_OFF to Action.OPEN_CONTROL,
            Page.POPUP_SOURCE_UNCONFIRMED to Action.WAIT,
            Page.POPUP_OFF to Action.ENABLE,
            Page.POPUP_STATE_UNKNOWN to Action.WAIT,
            Page.POPUP_OFF to Action.ENABLE,
            Page.POPUP_ON to Action.DISMISS,
            Page.UNKNOWN to Action.WAIT,
            Page.SETTINGS_ON to Action.BACK,
            Page.ORIGINAL_CHAT to Action.COMPLETE
        )
        for ((page, expected) in sequence) {
            val decision = policy.reconcile(page, verifiedOn)
            assertEquals("page=$page", expected, decision.action)
            verifiedOn = decision.verifiedOn
            if (expected == Action.COMPLETE) assertTrue(verifiedOn)
        }
    }

    @Test fun missingSettingsStatusOpensControlButNeverEnablesWithoutPopupProof() {
        val available = policy.reconcile(Page.SETTINGS_STATE_UNKNOWN, false)
        assertEquals(Action.OPEN_CONTROL, available.action)
        assertFalse(available.verifiedOn)
        assertEquals(Action.WAIT, policy.reconcile(Page.POPUP_SOURCE_UNCONFIRMED, available.verifiedOn).action)
        assertEquals(Action.WAIT, policy.reconcile(Page.POPUP_STATE_UNKNOWN, available.verifiedOn).action)
        val enabled = policy.reconcile(Page.POPUP_ON, available.verifiedOn)
        assertTrue(enabled.verifiedOn)
        assertEquals(Action.DISMISS, enabled.action)
        val back = policy.reconcile(Page.SETTINGS_STATE_UNKNOWN, enabled.verifiedOn)
        assertEquals(Action.BACK, back.action)
        assertTrue(back.verifiedOn)
        assertEquals(Action.COMPLETE, policy.reconcile(Page.ORIGINAL_CHAT, back.verifiedOn).action)
        assertFalse(policy.reconcile(Page.SETTINGS_OFF, back.verifiedOn).verifiedOn)
    }

    @Test fun unknownHoldsProofWithoutAuthorizingAnyGesture() {
        val waiting = policy.reconcile(Page.UNKNOWN, true)
        assertEquals(Action.WAIT, waiting.action)
        assertTrue(waiting.verifiedOn)
        assertEquals(Action.WAIT, policy.reconcile(Page.UNKNOWN, false).action)
        assertEquals(Action.ENABLE, policy.reconcile(Page.POPUP_OFF, waiting.verifiedOn).action)
        assertFalse(policy.reconcile(Page.POPUP_OFF, waiting.verifiedOn).verifiedOn)
    }
}

class MomoPopupCandidatePolicyTest {
    private val cardActivity = MomoSayHiPageContract.CARD_ACTIVITY

    @Test
    fun recognizesOnlyTheProfileCardSlideStackAsExpectedDeck() {
        assertTrue(
            MomoPopupCandidatePolicy.isInsideExpectedSayHiCardDeck(
                activityClass = cardActivity,
                inherited = false,
                viewId = MomoPopupCandidatePolicy.SAY_HI_CARD_STACK_VIEW_ID
            )
        )
        assertFalse(
            MomoPopupCandidatePolicy.isInsideExpectedSayHiCardDeck(
                activityClass = MomoSayHiPageContract.LIST_ACTIVITY,
                inherited = false,
                viewId = MomoPopupCandidatePolicy.SAY_HI_CARD_STACK_VIEW_ID
            )
        )
        assertFalse(
            MomoPopupCandidatePolicy.isInsideExpectedSayHiCardDeck(
                activityClass = cardActivity,
                inherited = false,
                viewId = "com.immomo.momo:id/view_container"
            )
        )
    }

    @Test
    fun centeredCardLayersAndTheirContentAreNotCountedAsSeparatePopups() {
        val insideDeck = MomoPopupCandidatePolicy.isInsideExpectedSayHiCardDeck(
            activityClass = cardActivity,
            inherited = true,
            viewId = "com.immomo.momo:id/slidecard_layout"
        )

        assertEquals(
            0,
            MomoPopupCandidatePolicy.candidateScore(
                cardActivity, insideDeck, "com.immomo.momo:id/slidecard_layout",
                dismissable = false, dialogClass = false, centeredOverlay = true
            )
        )
        assertEquals(
            0,
            MomoPopupCandidatePolicy.candidateScore(
                cardActivity, insideDeck, "", 
                dismissable = false, dialogClass = false, centeredOverlay = true
            )
        )
    }

    @Test
    fun multiplePreloadedCardLayersDoNotConsumeThePopupCandidateBudget() {
        val expectedDeckNodes = buildList {
            repeat(4) { add("com.immomo.momo:id/slidecard_layout") }
            repeat(4) { add("com.immomo.momo:id/slide_card_container") }
            repeat(4) { add("com.immomo.momo:id/rv_card_content") }
            repeat(20) { add("") } // nested centered content surfaces without their own ViewId
        }

        var candidates = 0
        var ignoredExpectedDeckCandidates = 0
        expectedDeckNodes.forEach { viewId ->
            val insideDeck = MomoPopupCandidatePolicy.isInsideExpectedSayHiCardDeck(
                activityClass = cardActivity,
                inherited = true,
                viewId = viewId
            )
            val score = MomoPopupCandidatePolicy.candidateScore(
                activityClass = cardActivity,
                insideExpectedSayHiCardDeck = insideDeck,
                viewId = viewId,
                dismissable = false,
                dialogClass = false,
                centeredOverlay = true
            )
            if (score > 0) candidates++
            if (score == 0 && MomoPopupCandidatePolicy.isExpectedDeckCandidateSuppressed(
                    activityClass = cardActivity,
                    insideExpectedSayHiCardDeck = insideDeck,
                    viewId = viewId,
                    dismissable = false,
                    centeredOverlay = true,
                    dialogClass = false
                )
            ) {
                ignoredExpectedDeckCandidates++
            }
        }

        assertEquals(0, candidates)
        assertEquals(32, ignoredExpectedDeckCandidates)
    }

    @Test
    fun dialogAndUnknownDismissableOverlayInsideDeckRemainVisibleToSafetyCheck() {
        val insideDeck = true
        assertEquals(
            90,
            MomoPopupCandidatePolicy.candidateScore(
                cardActivity, insideDeck, "", 
                dismissable = false, dialogClass = true, centeredOverlay = true
            )
        )
        assertEquals(
            100,
            MomoPopupCandidatePolicy.candidateScore(
                cardActivity, insideDeck, "com.immomo.momo:id/unknown_overlay",
                dismissable = true, dialogClass = false, centeredOverlay = false
            )
        )
    }

    @Test
    fun realOverlaysOutsideExpectedDeckKeepTheirExistingScores() {
        assertEquals(
            100,
            MomoPopupCandidatePolicy.candidateScore(
                cardActivity, false, "com.immomo.momo:id/external_dialog",
                dismissable = true, dialogClass = false, centeredOverlay = true
            )
        )
        assertEquals(
            90,
            MomoPopupCandidatePolicy.candidateScore(
                cardActivity, false, "com.immomo.momo:id/external_dialog",
                dismissable = false, dialogClass = true, centeredOverlay = true
            )
        )
        assertEquals(
            20,
            MomoPopupCandidatePolicy.candidateScore(
                MomoSayHiPageContract.LIST_ACTIVITY, false, "",
                dismissable = false, dialogClass = false, centeredOverlay = true
            )
        )
    }

    @Test
    fun expectedDeckSuppressionDoesNotHideExplicitModalSemantics() {
        assertTrue(
            MomoPopupCandidatePolicy.isExpectedDeckCandidateSuppressed(
                cardActivity, true, "com.immomo.momo:id/slidecard_layout",
                dismissable = false, centeredOverlay = true, dialogClass = false
            )
        )
        assertFalse(
            MomoPopupCandidatePolicy.isExpectedDeckCandidateSuppressed(
                cardActivity, true, "", 
                dismissable = false, centeredOverlay = true, dialogClass = true
            )
        )
        assertFalse(
            MomoPopupCandidatePolicy.isExpectedDeckCandidateSuppressed(
                MomoSayHiPageContract.LIST_ACTIVITY, true, "",
                dismissable = false, centeredOverlay = true, dialogClass = false
            )
        )
    }
    @Test
    fun knownChatInlineCardsDoNotConsumePopupCandidateBudget() {
        val activity = "com.immomo.momo.message.activity.ChatActivity"
        val cues = listOf("是否关注对方", "相遇成功", "聊天助手")
        cues.forEach { cue ->
            val inside = MomoPopupCandidatePolicy.isInsideKnownChatInlineCard(
                activityClass = activity,
                inherited = false,
                text = cue,
                description = ""
            )
            assertTrue(inside)
            assertEquals(
                0,
                MomoPopupCandidatePolicy.chatCandidateScore(
                    insideKnownInlineCard = inside,
                    dismissable = true,
                    explicitDismissControl = true,
                    dialogClass = false,
                    centeredOverlay = true
                )
            )
        }
    }

    @Test
    fun actualDialogSemanticsRemainCandidatesInsideInlineCards() {
        assertEquals(
            90,
            MomoPopupCandidatePolicy.chatCandidateScore(
                insideKnownInlineCard = true,
                dismissable = true,
                explicitDismissControl = true,
                dialogClass = true,
                centeredOverlay = true
            )
        )
    }

    @Test
    fun freedomFloatingOverlayIsRecognizedAsOwnedAndNotTargetPopup() {
        assertTrue(MomoPopupCandidatePolicy.isFreedomOwnedOverlayPackage("com.freedom"))
        assertTrue(MomoPopupCandidatePolicy.isFreedomOwnedOverlayPackage("com.freedom.debug"))
        assertFalse(MomoPopupCandidatePolicy.isFreedomOwnedOverlayPackage("com.immomo.momo"))
    }

    @Test
    fun inlineCardCuesAreScopedToChatActivityAndPropagateToDescendants() {
        assertFalse(
            MomoPopupCandidatePolicy.isInsideKnownChatInlineCard(
                activityClass = cardActivity,
                inherited = false,
                text = "聊天助手",
                description = ""
            )
        )
        assertTrue(
            MomoPopupCandidatePolicy.isInsideKnownChatInlineCard(
                activityClass = "com.immomo.momo.message.activity.ChatActivity",
                inherited = true,
                text = "刷新",
                description = ""
            )
        )
    }

}

class MomoPopupSafetyRetryPolicyTest {
    @Test
    fun incompleteSafetyInspectionRemainsRetryableAfterDiagnosticCounterCap() {
        val policy = MomoPopupSafetyRetryPolicy(maxIncompleteAttemptsPerWindow = 3)

        val first = policy.onIncomplete("MaintabActivity:698", 100L)
        val second = policy.onIncomplete("MaintabActivity:698", 500L)
        val third = policy.onIncomplete("MaintabActivity:698", 900L)

        assertEquals(1, first.number)
        assertTrue(first.retryable)
        assertEquals(2, second.number)
        assertTrue(second.retryable)
        assertEquals(3, third.number)
        assertTrue(third.retryable)
        val later = policy.onIncomplete("MaintabActivity:698", 1_300L)
        assertEquals(3, later.number)
        assertTrue(later.retryable)
    }

    @Test
    fun completeInspectionResetsRetryBudgetForSameWindow() {
        val policy = MomoPopupSafetyRetryPolicy(maxIncompleteAttemptsPerWindow = 3)
        policy.onIncomplete("MaintabActivity:698", 100L)
        policy.onIncomplete("MaintabActivity:698", 500L)

        policy.onComplete("MaintabActivity:698", 600L)
        val next = policy.onIncomplete("MaintabActivity:698", 700L)

        assertEquals(1, next.number)
        assertTrue(next.retryable)
    }

    @Test
    fun retrySequenceExpiresAfterIdleGapSoAnOldRunDoesNotConsumeNewRunBudget() {
        val policy = MomoPopupSafetyRetryPolicy(
            maxIncompleteAttemptsPerWindow = 3,
            retrySequenceWindowMs = 5_000L
        )
        policy.onIncomplete("MaintabActivity:698", 100L)
        policy.onIncomplete("MaintabActivity:698", 500L)

        val afterGap = policy.onIncomplete("MaintabActivity:698", 6_000L)

        assertEquals(1, afterGap.number)
        assertTrue(afterGap.retryable)
    }

    @Test
    fun newActivityOrWindowReceivesIndependentRetryBudget() {
        val policy = MomoPopupSafetyRetryPolicy(maxIncompleteAttemptsPerWindow = 3)
        repeat(3) { index -> policy.onIncomplete("MaintabActivity:698", 100L + index * 100L) }

        val activityChanged = policy.onIncomplete("NewSayHiCardActivity:707", 500L)
        assertEquals(1, activityChanged.number)
        assertTrue(activityChanged.retryable)

        val windowChanged = policy.onIncomplete("NewSayHiCardActivity:708", 600L)
        assertEquals(1, windowChanged.number)
        assertTrue(windowChanged.retryable)
    }
}

class MomoPopupScanDepthPolicyTest {
    @Test
    fun defaultDepthExceedsThePreviouslyFailingTwentyFourLevelBoundary() {
        assertEquals(48, MomoPopupScanDepthPolicy.DEFAULT_MAX_SCAN_DEPTH)
        assertFalse(MomoPopupScanDepthPolicy.mustStopAt(24, 1))
        assertFalse(MomoPopupScanDepthPolicy.mustStopAt(47, 1))
        assertTrue(MomoPopupScanDepthPolicy.mustStopAt(48, 1))
        assertFalse(MomoPopupScanDepthPolicy.mustStopAt(48, 0))
    }
}

class MomoSendControlEligibilityTest {
    private fun accepts(
        viewId: String? = MomoSendControlEligibility.TEXT_SEND_VIEW_ID,
        className: String? = "android.widget.Button",
        label: String = "发送",
        visible: Boolean = true,
        enabled: Boolean = true,
        clickable: Boolean = true,
        sharesEditorParent: Boolean = true
    ): Boolean = MomoSendControlEligibility.accepts(
        viewId, className, label, visible, enabled, clickable, sharesEditorParent
    )

    @Test fun composerObservationClassifiesEmptyReadyPendingAndChangedWithoutUsingButtonAsEmptyProof() {
        assertEquals(MomoComposerSendState.EMPTY_CONFIRMED,
            MomoSendControlEligibility.observeComposer("", "草稿", false, 0))
        assertEquals(MomoComposerSendState.EMPTY_CONFIRMED,
            MomoSendControlEligibility.observeComposer("请输入消息...", "草稿", true, 0))
        assertEquals(MomoComposerSendState.TEXT_PRESENT_SEND_READY,
            MomoSendControlEligibility.observeComposer("草稿", "草稿", false, 1))
        assertEquals(MomoComposerSendState.TEXT_PRESENT_BUTTON_PENDING,
            MomoSendControlEligibility.observeComposer("草稿", "草稿", false, 0))
        assertEquals(MomoComposerSendState.INPUT_CHANGED,
            MomoSendControlEligibility.observeComposer("人工修改", "草稿", false, 1))
        assertEquals(MomoComposerSendState.INPUT_STATE_UNKNOWN,
            MomoSendControlEligibility.observeComposer("草稿", "草稿", false, 2))
    }

    @Test fun exactSendButtonInCurrentComposerIsAccepted() {
        assertTrue(accepts())
        assertTrue(accepts(label = ""))
        assertTrue(accepts(label = "send"))
    }

    @Test fun sameViewIdOutsideCurrentComposerIsRejected() {
        assertFalse(accepts(sharesEditorParent = false))
        assertFalse(accepts(label = "", sharesEditorParent = false))
    }

    @Test fun wrongTypeOrNonSendLabelIsRejected() {
        assertFalse(accepts(className = "android.widget.ImageView"))
        assertFalse(accepts(label = "关注"))
    }

    @Test fun invisibleDisabledOrNonClickableNodesAreRejected() {
        assertFalse(accepts(visible = false))
        assertFalse(accepts(enabled = false))
        assertFalse(accepts(clickable = false))
    }

    @Test fun legacyButtonRequiresSendLabelAndNoUnknownUnlabeledControlIsAccepted() {
        val oldId = "com.immomo.momo:id/message_btn_send"
        assertTrue(accepts(viewId = oldId, sharesEditorParent = false))
        assertFalse(accepts(viewId = oldId, label = "", sharesEditorParent = false))
        assertFalse(accepts(viewId = "com.immomo.momo:id/topbar_button", label = "", sharesEditorParent = false))
    }
}
