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
