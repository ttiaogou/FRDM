package com.freedom.adapters.social.momo

import com.freedom.adapters.social.momo.shared.read.MomoChatMessageDirectionPolicy
import com.freedom.adapters.social.momo.shared.read.MomoChatMessageLayoutNodeEvidence
import com.freedom.adapters.social.momo.shared.session.MomoChatListSessionPolicy
import com.freedom.adapters.social.momo.shared.reply.MomoComposerSendState
import com.freedom.adapters.social.momo.shared.reply.MomoDraftInputController
import com.freedom.adapters.social.momo.shared.reply.MomoSendControlEligibility

import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsEntryViewportEvidence

import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsAvatarTargetPolicy

import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsCardDeckFacts

import com.freedom.features.shared.popup.PopupEvidence

import com.freedom.adapters.social.momo.shared.popup.MomoPopupSafetyRetryPolicy

import com.freedom.adapters.social.momo.shared.popup.MomoPopupScanDepthPolicy

import com.freedom.adapters.social.momo.shared.popup.MomoPopupCandidatePolicy

import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsNavigationEvidencePolicy

import com.freedom.adapters.social.momo.shared.navigation.MomoNavigationTargetEvidence

import com.freedom.adapters.social.momo.shared.navigation.MomoNavigationEvidenceInspector

import com.freedom.adapters.social.momo.shared.navigation.MomoCompletionBackRetryGate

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
import com.freedom.core.runtime.PageRuntimeLifecycle
import com.freedom.core.runtime.PageRuntimeSessionState
import com.freedom.core.runtime.UiWriteAuthorization
import com.freedom.core.runtime.UiWriteScope
import com.freedom.features.aireply.domain.message.*
import com.freedom.features.aireply.application.message.ChatMessageCandidate
import com.freedom.features.aireply.domain.message.ChatMessageDirection
import com.freedom.core.accessibility.api.NodeTarget
import com.freedom.features.aireply.ports.ChatListCandidateSnapshot
import com.freedom.features.aireply.ports.ChatNodeTextSource
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ChatSessionManagementPolicy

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

/** Adapter-level evidence tests shared by the private-message child flows. */
class MomoPrivateFollowUpRecoveryTest {
    // PP accepted component regressions, retained in the existing protection file.
    private fun imageResultSnapshot(f: Fixture, count: Int, rows: List<Pair<Int, String>>,
                                    canScrollForward: Boolean = false, title: String = "与测试对话"): AccessibilityTreeSnapshot {
        val window = f.original
        val pkg = f.pkg
        val bounds = ScreenRect(0, 0, 720, 1359)
        fun node(path: List<Int>, id: String, cls: String, text: String? = null, children: Int = 0,
                 clickable: Boolean = false) = AccessibilityNodeSnapshot(
            path = NodePath(path), className = cls, viewId = if (id.isEmpty()) "" else "$pkg:id/$id",
            text = text, contentDescription = null, bounds = bounds,
            visible = true, enabled = true, checkable = false, checked = false, clickable = clickable,
            longClickable = false, scrollable = false, editable = false, selected = false, focused = false,
            childCount = children, packageName = pkg, windowId = window.windowId, focusable = clickable,
            actions = if (clickable) listOf(AccessibilityActionSnapshot(16)) else emptyList()
        )
        val nodes = mutableListOf(
            node(emptyList(), "", "android.widget.FrameLayout", children = 4),
            node(listOf(0), MomoChatPageContract.MESSAGE_LIST_VIEW_ID.substringAfterLast('/'),
                MomoChatPageContract.MESSAGE_LIST_CLASS_NAME, children = rows.size).copy(
                collection = AccessibilityCollectionSnapshot(count, 1, false),
                scrollable = true, actions = if (canScrollForward) listOf(AccessibilityActionSnapshot(4096)) else emptyList()
            ),
            node(listOf(1), "chat_user_name", "android.widget.TextView", title),
            node(listOf(2), "message_ed_msgeditor", "android.widget.EditText"),
            node(listOf(3), "message_btn_openemotes", "android.widget.ImageView")
        )
        for ((position, entry) in rows.withIndex()) {
            val (index, kind) = entry
            val path = listOf(0, position)
            val item = AccessibilityCollectionItemSnapshot(index, 1, 0, 1, false, false)
            if (kind == "notice") {
                nodes += node(path, "", "android.widget.LinearLayout", children = 1).copy(collectionItem = item)
                nodes += node(path + 0, "message_tv_noticemessage", "android.widget.TextView")
                continue
            }
            nodes += node(path, "message_root", "android.widget.RelativeLayout", children = 2).copy(collectionItem = item)
            nodes += node(path + 0, if (kind.startsWith("peer")) "message_iv_avatar_container"
                else "message_layout_avatarcontainer", "android.widget.RelativeLayout")
            val content = path + 1
            val isImage = kind in setOf("image", "peer-image", "failed-image", "sending-image", "unknown-image")
            nodes += node(content, "message_content_layout", "android.widget.LinearLayout", children = if (isImage) 2 else 1)
            if (!isImage) {
                nodes += node(content + 0, "message_tv_layouttextview", "android.view.View", kind)
                continue
            }
            nodes += node(content + 0, "image_content", "android.widget.ImageView", clickable = true)
            val status = content + 1
            nodes += node(status, "message_status_view", "android.widget.FrameLayout",
                children = if (kind == "sending-image") 0 else if (kind == "unknown-image") 1 else 2)
            if (kind == "sending-image") {
                nodes += node(content + 2, "progress_text", "android.widget.TextView", "50%")
            } else {
                nodes += node(status + 0, "iv_message_status", "android.widget.ImageView",
                    clickable = kind == "failed-image")
                if (kind != "unknown-image") nodes += node(status + 1, "iv_message_status_svga", "android.widget.ImageView")
            }
        }
        return AccessibilityTreeSnapshot(window, nodes, nodes.size, false, textCapture = NodeTextCapture.EPHEMERAL)
    }

    @Test fun queuedDirectoryTapRetainsExactSourceUntilSettledAndReadyWakesOnlyDeferredAdmission() {
        val f = Fixture()
        f.checkpointAccepted = true
        f.child.stage = PrivateFollowUpStage.WAIT_DIRECTORY
        var callback: ((GestureExecutionStatus) -> Unit)? = null
        f.controller.submitPrivateFollowUpStep(f.child, PrivateFollowUpStage.WAIT_FREEDOM) {
            callback = it
            assertTrue(f.child.observesImageStage(PrivateFollowUpStage.WAIT_DIRECTORY))
            assertTrue(f.child.observesImageStage(PrivateFollowUpStage.WAIT_FREEDOM))
            assertFalse(f.child.observesImageStage(PrivateFollowUpStage.WAIT_SELECTION))
            GestureSubmission.ACCEPTED
        }
        assertTrue(f.child.inFlight)
        assertFalse(f.controller.onPageRouteReady())
        requireNotNull(callback)(GestureExecutionStatus.DEFERRED)
        assertFalse(f.child.inFlight)
        assertEquals(PrivateFollowUpStage.WAIT_DIRECTORY, f.child.stage)
        assertFalse(f.child.observesImageStage(PrivateFollowUpStage.WAIT_FREEDOM))
        assertTrue(f.child.image.navigationAdmissionNotBefore > f.now)
        assertTrue(f.controller.onPageRouteReady())
        assertEquals(0L, f.child.image.navigationAdmissionNotBefore)
        assertFalse(f.controller.onPageRouteReady())

        f.controller.submitPrivateFollowUpStep(f.child, PrivateFollowUpStage.WAIT_FREEDOM) {
            callback = it
            GestureSubmission.ACCEPTED
        }
        requireNotNull(callback)(GestureExecutionStatus.COMPLETED)
        assertFalse(f.child.observesImageStage(PrivateFollowUpStage.WAIT_DIRECTORY))
        assertTrue(f.child.observesImageStage(PrivateFollowUpStage.WAIT_FREEDOM))
        assertFalse(f.controller.onPageRouteReady())
    }

    @Test fun readOnlyReadyWakeCannotAuthorizeWriteWhenBoundAuthorityIsLost() {
        val f = Fixture()
        f.checkpointAccepted = true
        f.child.stage = PrivateFollowUpStage.WAIT_DIRECTORY
        f.controller.submitPrivateFollowUpStep(f.child, PrivateFollowUpStage.WAIT_FREEDOM) {
            GestureSubmission.DEFERRED_NOT_READY
        }
        assertEquals(PrivateFollowUpStage.WAIT_DIRECTORY, f.child.stage)
        f.writeAllowed = false
        assertTrue(f.controller.onPageRouteReady())
        var writes = 0
        f.controller.submitPrivateFollowUpStep(f.child, PrivateFollowUpStage.WAIT_FREEDOM) {
            writes++
            GestureSubmission.ACCEPTED
        }
        assertEquals(0, writes)
        assertEquals(PrivateFollowUpStage.WAIT_DIRECTORY, f.child.stage)
        assertFalse(f.child.inFlight)
        assertTrue(f.anomalies.contains("PAGE_WRITE_LEASE_WAIT"))
    }

    @Test fun readyDoesNotRetireCheckpointFailureOrUncertainGestureWait() {
        val f = Fixture()
        f.child.stage = PrivateFollowUpStage.WAIT_DIRECTORY
        f.controller.submitPrivateFollowUpStep(f.child, PrivateFollowUpStage.WAIT_FREEDOM) {
            error("checkpoint failure must not submit")
        }
        assertTrue(f.child.image.navigationAdmissionNotBefore > f.now)
        assertFalse(f.controller.onPageRouteReady())
        f.checkpointAccepted = true
        f.now += 3000L
        f.controller.submitPrivateFollowUpStep(f.child, PrivateFollowUpStage.WAIT_FREEDOM) {
            GestureSubmission.REJECTED
        }
        assertFalse(f.controller.onPageRouteReady())
        assertFalse(f.child.observesImageStage(PrivateFollowUpStage.WAIT_DIRECTORY))
    }

    @Test fun interceptionDeferredControlWakesOnReadyButStillRequiresFreshAuthorityAndCheckpoint() {
        val f = Fixture(interception = true)
        f.checkpointAccepted = true
        val child = f.child
        child.stage = PrivateFollowUpStage.INTERCEPTION_OPEN_CONTROL
        child.interceptionState.interceptionLastAction = Action.OPEN_CONTROL
        var submissions = 0
        f.controller.submitPrivateFollowUpStep(child, PrivateFollowUpStage.INTERCEPTION_TAP_SWITCH) {
            submissions++
            GestureSubmission.DEFERRED_NOT_READY
        }
        assertEquals(PrivateFollowUpStage.INTERCEPTION_OPEN_CONTROL, child.stage)
        assertTrue(child.interceptionState.interceptionRetryNotBefore > f.now)
        assertTrue(f.anomalies.contains("UNKNOWN_INTERCEPTION_ADMISSION_TARGET"))
        assertTrue(f.controller.onPageRouteReady())
        assertEquals(0L, child.interceptionState.interceptionRetryNotBefore)
        assertEquals(1, submissions) // READY has no write side effect.
        assertFalse(f.controller.onPageRouteReady())
        f.writeAllowed = false
        f.controller.submitPrivateFollowUpStep(child, PrivateFollowUpStage.INTERCEPTION_TAP_SWITCH) {
            error("READY cannot grant a write")
        }
        f.writeAllowed = true
        f.checkpointAccepted = false
        f.controller.submitPrivateFollowUpStep(child, PrivateFollowUpStage.INTERCEPTION_TAP_SWITCH) {
            error("READY cannot bypass persistence")
        }
        assertFalse(f.controller.onPageRouteReady())
        f.checkpointAccepted = true
        f.now += 3000L
        f.controller.submitPrivateFollowUpStep(child, PrivateFollowUpStage.INTERCEPTION_TAP_SWITCH) {
            submissions++
            GestureSubmission.ACCEPTED
        }
        assertEquals(2, submissions)
        assertTrue(child.inFlight)
    }

    @Test fun interceptionPredispatchCancelledBackWakesAndPreservesVerifiedOn() {
        val f = Fixture(interception = true)
        f.checkpointAccepted = true
        val child = f.child
        child.stage = PrivateFollowUpStage.INTERCEPTION_BACK
        child.interceptionState.switchVerifiedOn = true
        child.interceptionState.interceptionLastAction = Action.BACK
        var callback: ((GestureExecutionStatus) -> Unit)? = null
        f.controller.submitPrivateFollowUpStep(child, PrivateFollowUpStage.INTERCEPTION_RETURN) {
            callback = it
            GestureSubmission.ACCEPTED
        }
        val stale = requireNotNull(callback)
        val cancellation = com.freedom.core.accessibility.gesture.GestureExecutionResult(
            "back", GestureExecutionStatus.CANCELLED,
            "page transition before platform dispatch",
            dispatchFact = com.freedom.core.accessibility.api.ActionDispatchFact.NOT_DISPATCHED
        )
        assertEquals(com.freedom.core.accessibility.api.ActionDispatchFact.NOT_DISPATCHED, cancellation.dispatchFact)
        stale(GestureExecutionStatus.DEFERRED)
        assertEquals(PrivateFollowUpStage.INTERCEPTION_BACK, child.stage)
        assertTrue(f.controller.onPageRouteReady())
        assertTrue(child.interceptionState.switchVerifiedOn)
        assertEquals(Action.BACK, MomoInterceptionRecoveryPolicy.reconcile(Page.SETTINGS_ON, true).action)
        f.controller.submitPrivateFollowUpStep(child, PrivateFollowUpStage.INTERCEPTION_RETURN) {
            callback = it
            GestureSubmission.ACCEPTED
        }
        stale(GestureExecutionStatus.DEFERRED) // Old ticket must not release the new attempt.
        assertTrue(child.inFlight)
        requireNotNull(callback)(GestureExecutionStatus.COMPLETED)
        assertFalse(f.controller.onPageRouteReady())
        assertTrue(child.interceptionState.switchVerifiedOn)
        assertEquals(Action.COMPLETE, MomoInterceptionRecoveryPolicy.reconcile(Page.ORIGINAL_CHAT, true).action)
    }

    @Test fun interceptionReadyRaceNeverRetiresUnknownOrCompletedGestureBackoff() {
        val f = Fixture(interception = true)
        f.checkpointAccepted = true
        val child = f.child
        child.stage = PrivateFollowUpStage.INTERCEPTION_BACK
        child.interceptionState.switchVerifiedOn = true
        val cancel = com.freedom.core.accessibility.gesture.GestureExecutionResult(
            "back", GestureExecutionStatus.CANCELLED,
            "cancellation_requested=accessibility_window_or_activity_transition;submittedPageGeneration=25;currentPageGeneration=26;platform_result=CANCELLED;platform_reason=android_gesture_cancelled")
        assertEquals(com.freedom.core.accessibility.api.ActionDispatchFact.UNKNOWN, cancel.dispatchFact)
        assertEquals(com.freedom.core.accessibility.api.ActionDispatchFact.UNKNOWN, cancel.copy(reason = "page change").dispatchFact)
        var callback: ((GestureExecutionStatus) -> Unit)? = null
        f.controller.submitPrivateFollowUpStep(child, PrivateFollowUpStage.INTERCEPTION_RETURN) {
            callback = it
            GestureSubmission.ACCEPTED
        }
        assertFalse(f.controller.onPageRouteReady()) // Still in flight.
        requireNotNull(callback)(cancel.status)
        assertTrue(child.interceptionState.interceptionRetryNotBefore > f.now)
        assertFalse(f.controller.onPageRouteReady())
        assertTrue(f.anomalies.contains("UNKNOWN_INTERCEPTION_READY_RESULT_RECHECK_REQUIRED"))
        assertTrue(child.interceptionState.switchVerifiedOn)
        f.now += 3000L
        child.stage = PrivateFollowUpStage.INTERCEPTION_BACK
        f.controller.submitPrivateFollowUpStep(child, PrivateFollowUpStage.INTERCEPTION_RETURN) {
            callback = it
            GestureSubmission.ACCEPTED
        }
        assertFalse(f.controller.onPageRouteReady())
        requireNotNull(callback)(GestureExecutionStatus.DEFERRED)
        assertEquals(0L, child.interceptionState.interceptionRetryNotBefore)
        assertEquals(PrivateFollowUpStage.INTERCEPTION_BACK, child.stage)
        assertTrue(child.interceptionState.switchVerifiedOn)
    }

    @Test fun provenUnsubmittedSendReturnsToVerifiedSelectionInsteadOfWaitingForAnImpossibleReceipt() {
        val f = Fixture()
        f.checkpointAccepted = true
        f.child.stage = PrivateFollowUpStage.WAIT_SELECTION
        f.controller.submitPrivateFollowUpStep(f.child, PrivateFollowUpStage.WAIT_SEND_RESULT) { _ ->
            GestureSubmission.DEFERRED_NOT_READY
        }
        assertEquals(PrivateFollowUpStage.WAIT_SELECTION, f.child.stage)
        assertFalse(f.child.inFlight)
        assertNull(f.child.image.sendAttempt)
        assertEquals(PrivateChatFollowUpProgress.ACTIVE, f.controller.progress())
        assertEquals(0, f.opens)
    }

    @Test fun imageAppendProofAcceptsNoticeAndConcurrentMessagesWithoutRequiringListTail() {
        val f = Fixture()
        val before = imageResultSnapshot(f, 42, listOf(40 to "image", 41 to "prior-text"))
        val baseline = requireNotNull(MomoImageSendEvidenceInspector.baseline(before, f.target, f.child.id))
        assertEquals(42, baseline.appendStart)
        val incident = imageResultSnapshot(f, 44, listOf(40 to "image", 41 to "prior-text", 42 to "image", 43 to "notice"))
        val proof = requireNotNull(MomoImageSendEvidenceInspector.newImage(incident, baseline, f.target))
        assertEquals(42, proof.rowIndex)
        assertEquals(MomoImageSendResult.SUCCESS, proof.nodeResult)

        val concurrent = imageResultSnapshot(f, 47, listOf(41 to "prior-text", 42 to "peer-text",
            43 to "peer-image", 44 to "image", 45 to "peer-text"), canScrollForward = true)
        val concurrentProof = requireNotNull(MomoImageSendEvidenceInspector.newImage(concurrent, baseline, f.target))
        assertEquals(44, concurrentProof.rowIndex)
        assertEquals(MomoImageSendResult.SUCCESS, concurrentProof.nodeResult)

        val beforeNotice = imageResultSnapshot(f, 43, listOf(41 to "prior-text", 42 to "notice"))
        val noticeBaseline = requireNotNull(MomoImageSendEvidenceInspector.baseline(beforeNotice, f.target, f.child.id))
        assertEquals(42, noticeBaseline.appendStart)
        assertEquals(42, MomoImageSendEvidenceInspector.newImage(incident, noticeBaseline, f.target)?.rowIndex)
    }

    @Test fun imageRejectionReportsTheActualFailedPredicateWithoutChangingTheVerdict() {
        val f = Fixture()
        val before = imageResultSnapshot(f, 42, listOf(40 to "image", 41 to "prior-text"))
        val baseline = requireNotNull(MomoImageSendEvidenceInspector.baseline(before, f.target, f.child.id))
        fun reject(snapshot: AccessibilityTreeSnapshot, expected: String) {
            val reasons = mutableListOf<String>()
            assertNull(MomoImageSendEvidenceInspector.newImage(snapshot, baseline, f.target) { reasons += it })
            assertEquals(listOf(expected), reasons)
        }
        reject(imageResultSnapshot(f, 42, listOf(40 to "image", 41 to "prior-text")),
            "UNKNOWN_IMAGE_APPEND_BOUNDARY")
        reject(imageResultSnapshot(f, 44, listOf(41 to "prior-text", 42 to "peer-image", 43 to "notice")),
            "UNKNOWN_IMAGE_NO_NEW_OUTGOING_CANDIDATE")
        reject(imageResultSnapshot(f, 44, listOf(41 to "prior-text", 42 to "image", 43 to "unknown-image")),
            "UNKNOWN_IMAGE_MULTIPLE_CANDIDATES")
        reject(imageResultSnapshot(f, 45, listOf(41 to "prior-text", 44 to "image")),
            "UNKNOWN_IMAGE_APPEND_GAP")
        reject(imageResultSnapshot(f, 44, listOf(41 to "different-old-row", 42 to "image")),
            "UNKNOWN_IMAGE_PRECEDING_EVIDENCE_CONFLICT")
        reject(imageResultSnapshot(f, 44, listOf(41 to "prior-text", 42 to "image"), title = "另一个对话"),
            "UNKNOWN_IMAGE_TITLE_MISMATCH")
        val after = imageResultSnapshot(f, 44, listOf(41 to "prior-text", 42 to "image", 43 to "notice"))
        reject(after.copy(nodes = after.nodes.filterNot { it.viewId.endsWith("/iv_message_status") }),
            "UNKNOWN_IMAGE_STATUS_NODE")
        reject(after.copy(truncated = true), "UNKNOWN_IMAGE_SNAPSHOT_OR_WINDOW")
        val reasons = mutableListOf<String>()
        assertEquals(MomoImageSendResult.SUCCESS,
            MomoImageSendEvidenceInspector.newImage(after, baseline, f.target) { reasons += it }?.nodeResult)
        assertTrue(reasons.isEmpty())
    }

    @Test fun imageAppendProofRejectsHistoricalAmbiguousAndIncompleteCandidates() {
        val f = Fixture()
        val before = imageResultSnapshot(f, 42, listOf(40 to "image", 41 to "prior-text"))
        val baseline = requireNotNull(MomoImageSendEvidenceInspector.baseline(before, f.target, f.child.id))
        fun proof(count: Int, vararg rows: Pair<Int, String>) = MomoImageSendEvidenceInspector.newImage(
            imageResultSnapshot(f, count, rows.toList(), canScrollForward = true), baseline, f.target)
        assertNull(proof(44, 40 to "image", 41 to "prior-text", 42 to "peer-image", 43 to "notice"))
        assertNull(proof(44, 41 to "prior-text", 42 to "image", 43 to "unknown-image"))
        assertNull(proof(44, 41 to "different-old-row", 42 to "image", 43 to "notice"))
        assertNull(proof(45, 41 to "prior-text", 44 to "image"))
        assertNull(proof(42, 40 to "image", 41 to "prior-text"))
        assertNull(proof(44, 41 to "prior-text", 42 to "image", 42 to "peer-text"))
        assertEquals(MomoImageSendResult.FAILED, proof(44, 41 to "prior-text", 42 to "failed-image", 43 to "notice")?.nodeResult)
        assertEquals(MomoImageSendResult.SENDING, proof(44, 41 to "prior-text", 42 to "sending-image", 43 to "notice")?.nodeResult)
        assertEquals(MomoImageSendResult.UNKNOWN, proof(44, 41 to "prior-text", 42 to "unknown-image", 43 to "notice")?.nodeResult)
        val after = imageResultSnapshot(f, 44, listOf(41 to "prior-text", 42 to "image", 43 to "notice"))
        assertNull(MomoImageSendEvidenceInspector.newImage(after.copy(truncated = true), baseline, f.target))
        assertNull(MomoImageSendEvidenceInspector.newImage(after.copy(window = f.original.copy(windowId = 999)), baseline, f.target))
        assertNull(MomoImageSendEvidenceInspector.newImage(
            imageResultSnapshot(f, 44, listOf(41 to "prior-text", 42 to "image"), title = "另一个对话"), baseline, f.target))
    }

    private class Fixture(interception: Boolean = false) {
        val pkg = "com.immomo.momo"
        val original = WindowRef(pkg, "ChatActivity", 6L, 2104)
        var live: WindowRef? = original
        var now = 1000L
        var checkpointAccepted = false
        var writeAllowed = true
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
            { writeAllowed && it == lease && task.isCurrent(lease) },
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
            assertTrue(controller.beginPrivateFollowUp(target, "original-child", interception,
                { checkpointAccepted }, { task.isCurrent(lease) }))
        }
        val child get() = requireNotNull(controller.current())
        fun observe() = controller.observe({ true }, image::observe, { error("unexpected interception") })
    }

    @Test fun textSendWithoutActivityRequiresExactCommandWindowLeaseAndFreshTarget() {
        for (taskId in listOf("AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS")) {
            val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
            val lease = requireNotNull(tasks.tryAcquire(taskId, 1L))
            val original = WindowRef("com.immomo.momo", "", 43L, 3725)
            var live: WindowRef? = original
            var targetCurrent = true
            var authorized = true
            val permit = MomoAlbumGesturePermit("momo-send-1", original, { live },
                { authorized && tasks.isCurrent(lease) }, commandId = "momo-send-1",
                targetStillCurrent = { targetCurrent }, transactionChildAction = true,
                textSendLease = lease)
            val readiness = com.freedom.core.runtime.TargetAppReadinessController(foregroundQuietPeriodMs = 0L)
            fun evaluate(commandId: String?, detail: Boolean = true, mode: RunMode = RunMode.AI_REPLY,
                         overlay: String? = null): com.freedom.core.runtime.TargetAppReadinessStatus {
                val window = live ?: original.copy(windowId = -1)
                val bound = permit.matchesCommand(commandId) && permit.permitsTextSend(
                    mode, window.packageName, window.windowId, window.activityClass, detail)
                return readiness.evaluate(com.freedom.core.runtime.TargetAppReadinessEvidence(
                    targetPackage = original.packageName, foregroundPackage = window.packageName,
                    activityClass = window.activityClass, runMode = mode, windowId = window.windowId,
                    pageGeneration = window.generation, activeWindowAvailable = live != null,
                    blockingReason = overlay, businessPageReady = detail,
                    transactionChildWindowConfirmed = bound), 100L).status
            }
            val ready = com.freedom.core.runtime.TargetAppReadinessStatus.READY
            val starting = com.freedom.core.runtime.TargetAppReadinessStatus.STARTING
            assertEquals(starting, evaluate(null))
            assertEquals(starting, evaluate("momo-send-2"))
            assertEquals(starting, evaluate("momo-send-1", detail = false))
            assertEquals(ready, evaluate("momo-send-1"))
            assertEquals(starting, evaluate(null)) // READY is not a transferable permission.
            assertEquals(starting, evaluate("momo-send-1", mode = RunMode.ACCOUNT_BROWSE))
            assertEquals(com.freedom.core.runtime.TargetAppReadinessStatus.BLOCKED,
                evaluate("momo-send-1", overlay = "blocking overlay"))
            targetCurrent = false // edited composer, moved/ambiguous button, or different title
            assertEquals(starting, evaluate("momo-send-1"))
            targetCurrent = true
            live = original.copy(generation = 44L)
            assertEquals(starting, evaluate("momo-send-1"))
            live = original.copy(windowId = 3726)
            assertEquals(starting, evaluate("momo-send-1"))
            live = original
            authorized = false
            assertEquals(starting, evaluate("momo-send-1"))
            authorized = true
            assertEquals(ready, evaluate("momo-send-1"))
            assertTrue(permit.claimTextSendFault())
            assertFalse(permit.claimTextSendFault())
            val media = MomoAlbumGesturePermit("media", original, { live }, { true },
                targetStillCurrent = { true }, transactionChildAction = true)
            assertFalse(media.permitsTextSend(RunMode.AI_REPLY, original.packageName,
                original.windowId, original.activityClass, true))
        }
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
            val after = snapshot(original.copy(activityClass = "", generation = 4L), 2)
            assertNotNull(MomoImageSendEvidenceInspector.newImage(after, baseline, target))
            assertNull(MomoImageSendEvidenceInspector.newImage(snapshot(original.copy(windowId = 8), 2), baseline, target))
            assertNull(MomoImageSendEvidenceInspector.newImage(snapshot(original.copy(generation = 0L), 2), baseline, target))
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
    fun currentFreedomNameTargetDoesNotReuseWholeRowBounds() {
        val name = ScreenRect(40, 35, 95, 55)
        val updated = nodes.map {
            if (it.viewId.endsWith(":id/diretory_name")) it.copy(bounds = name) else it
        }
        val targetEvidence = MomoAlbumDirectoryInspector.resolveFreedomName(snapshot.copy(nodes = updated), target)
        org.junit.Assert.assertEquals(name, targetEvidence?.nameBounds)
        org.junit.Assert.assertEquals(1, targetEvidence?.imageCount)
        val duplicate = updated + updated[4].copy(path = NodePath(listOf(0, 0, 0, 2)))
        org.junit.Assert.assertNull(MomoAlbumDirectoryInspector.resolveFreedomName(snapshot.copy(nodes = duplicate), target))
        val zeroCount = MomoAlbumDirectoryInspector.resolveFreedomName(
            snapshot.copy(nodes = updated.map { if (it.viewId.endsWith(":id/image_count")) it.copy(text = "0张") else it }),
            target
        )
        org.junit.Assert.assertEquals(0, zeroCount?.imageCount)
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
        MomoImageEntryPolicy.ENTRY_ID,
        "android.widget.ImageView", pkg, true, true, true, 10, 20, 40, 50
    )

    @Test fun acceptsUniqueValidEntry() {
        assertEquals(entry, MomoImageEntryPolicy.resolveOwned(pkg, listOf(entry)))
    }

    @Test fun ownedChatEntryDoesNotRequireFunctionLayout() {
        assertEquals(entry, MomoImageEntryPolicy.resolveOwned(pkg, listOf(entry)))
        assertNull(MomoImageEntryPolicy.resolveOwned(pkg, listOf(entry, entry)))
        assertNull(MomoImageEntryPolicy.resolveOwned(pkg, listOf(entry.copy(clickable = false))))
        assertNull(MomoImageEntryPolicy.resolveOwned(pkg, listOf(entry.copy(packageName = "other"))))
    }

    @Test fun rejectsMissingOrAmbiguousEntry() {
        assertNull(MomoImageEntryPolicy.resolveOwned(pkg, emptyList()))
        assertNull(MomoImageEntryPolicy.resolveOwned(pkg, listOf(entry, entry)))
    }

    @Test fun rejectsWrongPackageOrUnavailableEntry() {
        listOf(entry.copy(visible = false),
            entry.copy(enabled = false), entry.copy(clickable = false),
            entry.copy(right = entry.left), entry.copy(packageName = "other"),
            entry.copy(className = "android.widget.Button"), entry.copy(viewId = "other")
        ).forEach { assertNull(MomoImageEntryPolicy.resolveOwned(pkg, listOf(it))) }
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
        // The original appended row is still independently identified when another
        // row has arrived. Count growth alone neither invalidates nor confirms it.
        val extraCount = failed.copy(nodes = failed.nodes.map {
            if (it.viewId.endsWith(":id/message_chat_recycler_view"))
                it.copy(collection = AccessibilityCollectionSnapshot(32, 1, false)) else it
        })
        val proof = requireNotNull(MomoImageSendEvidenceInspector.newImage(extraCount, baseline, target))
        assertEquals(MomoImageSendResult.FAILED, proof.nodeResult)
        assertEquals(30, proof.rowIndex)
        assertEquals(32, proof.rowCount)
        // A count that excludes the new row cannot be used as append proof.
        assertNull(MomoImageSendEvidenceInspector.newImage(failed.copy(nodes = failed.nodes.map {
            if (it.viewId.endsWith(":id/message_chat_recycler_view"))
                it.copy(collection = AccessibilityCollectionSnapshot(30, 1, false)) else it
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


    private fun isExpectedGreetingsDeck(activityClass: String?, inherited: Boolean, viewId: String): Boolean =
        MomoReceivedGreetingsCardDeckFacts.classify(activityClass, inherited, viewId).insideExpectedContent

    private fun scoreDeckCandidate(
        activityClass: String?, insideExpectedSayHiCardDeck: Boolean, viewId: String,
        dismissable: Boolean, dialogClass: Boolean, centeredOverlay: Boolean
    ): Int {
        val facts = MomoReceivedGreetingsCardDeckFacts.classify(activityClass, insideExpectedSayHiCardDeck, viewId)
        return MomoPopupCandidatePolicy.candidateScore(
            facts.insideExpectedContent, facts.knownExpectedStructure, dismissable, dialogClass, centeredOverlay
        )
    }

    private fun expectedCandidateSuppressed(
        activityClass: String?, insideExpectedSayHiCardDeck: Boolean, viewId: String,
        dismissable: Boolean, centeredOverlay: Boolean, dialogClass: Boolean
    ): Boolean {
        val facts = MomoReceivedGreetingsCardDeckFacts.classify(activityClass, insideExpectedSayHiCardDeck, viewId)
        return MomoPopupCandidatePolicy.isExpectedContentCandidateSuppressed(
            facts.insideExpectedContent, facts.knownExpectedStructure, dismissable, centeredOverlay, dialogClass
        )
    }

    @Test
    fun ordinaryAndSafetyInspectionSharePopupGeometryCueAndCloseFacts() {
        assertTrue(MomoPopupCandidatePolicy.isDialogLikeClassName("android.app.AlertDialog"))
        assertTrue(MomoPopupCandidatePolicy.isDialogLikeClassName("android.widget.PopupWindow"))
        assertFalse(MomoPopupCandidatePolicy.isDialogLikeClassName("android.widget.FrameLayout"))
        assertTrue(MomoPopupCandidatePolicy.isCenteredOverlay(100, 400, 700, 1200, 800, 1600))
        assertFalse(MomoPopupCandidatePolicy.isCenteredOverlay(5, 20, 300, 200, 800, 1600))
        assertEquals(100, MomoPopupCandidatePolicy.structuralCandidateScore(true, true, true))
        assertEquals(90, MomoPopupCandidatePolicy.structuralCandidateScore(false, true, true))
        assertEquals(20, MomoPopupCandidatePolicy.structuralCandidateScore(false, false, true))
        assertTrue(MomoPopupCandidatePolicy.hasCriticalCue(listOf("确认是否删除该账户")))
        assertTrue(MomoPopupCandidatePolicy.hasAdvertisingCue(listOf("推广下载")))
        assertTrue(MomoPopupCandidatePolicy.hasPopupContentCue(listOf("系统提示")))
        assertTrue(MomoPopupCandidatePolicy.isSafeCloseControl("关闭", ""))
        assertFalse(MomoPopupCandidatePolicy.isSafeCloseControl("允许", "com.immomo.momo:id/close"))
        assertEquals(0, scoreDeckCandidate(
            activityClass = cardActivity,
            insideExpectedSayHiCardDeck = true,
            viewId = "com.immomo.momo:id/slideStackView",
            dismissable = false,
            dialogClass = false,
            centeredOverlay = true
        ))
    }

    @Test
    fun recognizesOnlyTheProfileCardSlideStackAsExpectedDeck() {
        assertTrue(
            isExpectedGreetingsDeck(
                activityClass = cardActivity,
                inherited = false,
                viewId = com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsCardDeckFacts.STACK_VIEW_ID
            )
        )
        assertFalse(
            isExpectedGreetingsDeck(
                activityClass = MomoSayHiPageContract.LIST_ACTIVITY,
                inherited = false,
                viewId = com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsCardDeckFacts.STACK_VIEW_ID
            )
        )
        assertFalse(
            isExpectedGreetingsDeck(
                activityClass = cardActivity,
                inherited = false,
                viewId = "com.immomo.momo:id/view_container"
            )
        )
    }

    @Test
    fun centeredCardLayersAndTheirContentAreNotCountedAsSeparatePopups() {
        val insideDeck = isExpectedGreetingsDeck(
            activityClass = cardActivity,
            inherited = true,
            viewId = "com.immomo.momo:id/slidecard_layout"
        )

        assertEquals(
            0,
            scoreDeckCandidate(
                cardActivity, insideDeck, "com.immomo.momo:id/slidecard_layout",
                dismissable = false, dialogClass = false, centeredOverlay = true
            )
        )
        assertEquals(
            0,
            scoreDeckCandidate(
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
            val insideDeck = isExpectedGreetingsDeck(
                activityClass = cardActivity,
                inherited = true,
                viewId = viewId
            )
            val score = scoreDeckCandidate(
                activityClass = cardActivity,
                insideExpectedSayHiCardDeck = insideDeck,
                viewId = viewId,
                dismissable = false,
                dialogClass = false,
                centeredOverlay = true
            )
            if (score > 0) candidates++
            if (score == 0 && expectedCandidateSuppressed(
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
            scoreDeckCandidate(
                cardActivity, insideDeck, "", 
                dismissable = false, dialogClass = true, centeredOverlay = true
            )
        )
        assertEquals(
            100,
            scoreDeckCandidate(
                cardActivity, insideDeck, "com.immomo.momo:id/unknown_overlay",
                dismissable = true, dialogClass = false, centeredOverlay = false
            )
        )
    }

    @Test
    fun realOverlaysOutsideExpectedDeckKeepTheirExistingScores() {
        assertEquals(
            100,
            scoreDeckCandidate(
                cardActivity, false, "com.immomo.momo:id/external_dialog",
                dismissable = true, dialogClass = false, centeredOverlay = true
            )
        )
        assertEquals(
            90,
            scoreDeckCandidate(
                cardActivity, false, "com.immomo.momo:id/external_dialog",
                dismissable = false, dialogClass = true, centeredOverlay = true
            )
        )
        assertEquals(
            20,
            scoreDeckCandidate(
                MomoSayHiPageContract.LIST_ACTIVITY, false, "",
                dismissable = false, dialogClass = false, centeredOverlay = true
            )
        )
    }

    @Test
    fun expectedDeckSuppressionDoesNotHideExplicitModalSemantics() {
        assertTrue(
            expectedCandidateSuppressed(
                cardActivity, true, "com.immomo.momo:id/slidecard_layout",
                dismissable = false, centeredOverlay = true, dialogClass = false
            )
        )
        assertFalse(
            expectedCandidateSuppressed(
                cardActivity, true, "", 
                dismissable = false, centeredOverlay = true, dialogClass = true
            )
        )
        assertFalse(
            expectedCandidateSuppressed(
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


/**
 * User-accepted 150757-156 trace. Replays normalized page/proof inputs into real
 * policy and write authority, not raw device nodes or Android gestures.
 */
class DeviceAcceptedInterceptionTraceTest {
    @Test fun rejectedControlAndCancelledReturnKeepOneParentAndProveOnBeforeCompletion() {
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val generation = 41L
        val lease = requireNotNull(tasks.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", generation))
        var route = PageRuntimeSessionState(generation, lease.taskId, RunMode.AI_REPLY,
            PageRuntimeLifecycle.READY, 1L)
        val gate = UiWriteAuthorization(tasks, { generation }, { RunMode.AI_REPLY }, { route })
        var verifiedOn = false
        val actions = mutableListOf<Action>()
        fun observe(page: Page, expected: Action, on: Boolean) {
            val decision = MomoInterceptionRecoveryPolicy.reconcile(page, verifiedOn)
            assertEquals(page.name, expected, decision.action)
            assertEquals(page.name, on, decision.verifiedOn)
            verifiedOn = decision.verifiedOn
            actions += decision.action
            assertTrue(tasks.isCurrent(lease))
        }
        var writes = 0
        fun acceptedWrite() {
            assertEquals(writes + 1, gate.withBoundAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE, lease) { ++writes })
        }
        observe(Page.ORIGINAL_CHAT, Action.OPEN_SETTINGS, false)
        acceptedWrite()
        observe(Page.SETTINGS_OFF, Action.OPEN_CONTROL, false)
        // A rejected control admission is not proof of a new page or a switch result.
        route = route.copy(lifecycle = PageRuntimeLifecycle.UNCLASSIFIED, routeRevision = 2L)
        assertNull(gate.withBoundAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE, lease) { ++writes })
        observe(Page.UNKNOWN, Action.WAIT, false)
        assertEquals(1, writes)
        route = route.copy(lifecycle = PageRuntimeLifecycle.READY, routeRevision = 3L)
        observe(Page.SETTINGS_OFF, Action.OPEN_CONTROL, false)
        acceptedWrite()
        observe(Page.POPUP_OFF, Action.ENABLE, false)
        acceptedWrite()
        observe(Page.POPUP_ON, Action.DISMISS, true)
        acceptedWrite()
        observe(Page.SETTINGS_ON, Action.BACK, true)
        acceptedWrite()
        // The first return was cancelled. Neither this nor an unknown page
        // may retire the child, repeat enable, or lose its confirmed ON proof.
        observe(Page.SETTINGS_ON, Action.BACK, true)
        acceptedWrite()
        route = route.copy(lifecycle = PageRuntimeLifecycle.UNCLASSIFIED, routeRevision = 4L)
        observe(Page.UNKNOWN, Action.WAIT, true)
        assertNull(gate.withBoundAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE, lease) { ++writes })
        route = route.copy(lifecycle = PageRuntimeLifecycle.READY, routeRevision = 5L)
        observe(Page.ORIGINAL_CHAT, Action.COMPLETE, true)
        assertEquals(listOf(Action.OPEN_SETTINGS, Action.OPEN_CONTROL, Action.WAIT,
            Action.OPEN_CONTROL, Action.ENABLE, Action.DISMISS, Action.BACK,
            Action.BACK, Action.WAIT, Action.COMPLETE), actions)
        assertEquals(1, actions.count { it == Action.ENABLE })
        assertEquals(1, actions.count { it == Action.COMPLETE })
        assertEquals(6, writes)
        assertTrue(tasks.isCurrent(lease))
    }
}

class M01D2APositiveMessageOwnershipTest {
    private val bounds = ScreenRect(0, 100, 720, 200)
    private fun node(path: List<Int>, id: String, clazz: String, vararg trail: String) =
        MomoChatMessageLayoutNodeEvidence(id, clazz, path, trail.toList())
    private val wrapper = node(emptyList(), "", "LinearLayout", "")
    private val root = node(emptyList(), "message_root", "RelativeLayout", "message_root")
    private val content = node(listOf(0), "message_content_layout", "LinearLayout",
        "message_root", "message_content_layout")
    private val body = node(listOf(0, 0), "message_tv_layouttextview", "View",
        "message_root", "message_content_layout", "message_tv_layouttextview")
    private val avatar = node(listOf(1), "message_iv_avatar_container", "RelativeLayout",
        "message_root", "message_iv_avatar_container")

    private fun classify(nodes: List<MomoChatMessageLayoutNodeEvidence>, complete: Boolean = true,
        formal: List<MomoChatMessageLayoutNodeEvidence> = emptyList(), index: Int = 0,
        fullyVisible: Boolean = true) =
        MomoChatRowCandidatePolicy.classifyCollectedRow(index, bounds, nodes, formal, complete,
            rowFullyVisible = fullyVisible)

    @Test fun arbitraryCompleteAuxiliaryTreesRequireNoSubtypeRecognition() {
        for (id in listOf("future_card_v1", "new_social_panel", "other_promotional_item", "custom_banner")) {
            val panel = node(listOf(0), id, "FrameLayout", "", id)
            val label = node(listOf(0, 0), "text_label", "TextView", "", id, "text_label")
            val image = node(listOf(0, 1), "preview_image", "ImageView", "", id, "preview_image")
            val row = classify(listOf(wrapper, panel, label, image))
            assertEquals(ChatMessageRowKind.NON_MESSAGE, row.kind)
            assertEquals(ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP, row.reason)
            assertTrue(row.isConfirmedNonMessage)
            assertNull(row.contentType)
            assertNull(row.direction)
        }
    }

    @Test fun realTextOwnershipExistsBeforeOcrAndDoesNotRequireAuxiliaryLabels() {
        val row = classify(listOf(root, content, body, avatar), formal = listOf(body))
        assertEquals(ChatMessageRowKind.CHAT_MESSAGE, row.kind)
        assertEquals(ChatMessageRowReason.FORMAL_MESSAGE_BODY, row.reason)
        assertEquals(ChatMessageDirection.INCOMING, row.direction)
        assertEquals(ChatMessageType.UNKNOWN, row.contentType)
        assertEquals(MessageContentQuality.UNVERIFIED, row.contentQuality)
        assertFalse(row.isConfirmedNonMessage)
    }

    @Test fun potentialMessageOrFailedObservationCannotBeDismissedAsAuxiliary() {
        val orphan = node(listOf(0, 0), "label", "View", "", "missing_parent", "label")
        val standaloneAvatar = node(listOf(0), "message_iv_avatar_container",
            "RelativeLayout", "", "message_iv_avatar_container")
        val standaloneContent = node(listOf(0), "message_content_layout",
            "LinearLayout", "", "message_content_layout")
        val cases = listOf(
            // Shared chrome alone cannot establish ownership; incomplete visibility
            // cannot establish its absence either.
            classify(listOf(root, content, avatar), fullyVisible = false),
            classify(listOf(wrapper, standaloneAvatar), fullyVisible = false),
            classify(listOf(wrapper, standaloneContent), fullyVisible = false),
            classify(listOf(wrapper, orphan)),
            classify(listOf(wrapper, wrapper)),
            classify(listOf(wrapper), complete = false),
            classify(emptyList())
        )
        for (completeChrome in listOf(listOf(root, content, avatar),
            listOf(wrapper, standaloneAvatar), listOf(wrapper, standaloneContent))) {
            assertTrue(classify(completeChrome).isConfirmedNonMessage)
        }
        for (row in cases) {
            assertEquals(ChatMessageRowKind.UNKNOWN, row.kind)
            assertFalse(row.isConfirmedNonMessage)
        }
    }

    @Test fun ocrCannotPromoteAnUnrelatedAuxiliaryRowToMessage() {
        val row = classify(listOf(wrapper, node(listOf(0), "future_card", "TextView", "", "future_card")))
        assertTrue(row.isConfirmedNonMessage)
        val message = ChatMessage("synthetic", ChatMessageDirection.INCOMING, ChatMessageType.TEXT,
            "synthetic text", bounds, DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, observationRowIndex = 0)
        val target = ChatMessageOcrTarget(0, bounds, bounds, null, null)
        assertEquals(row, MomoChatRowCandidatePolicy.mergeOcrClassifications(
            listOf(row), listOf(message), listOf(target), emptyMap()).single())
    }
}

class M01DDynamicAuxiliaryCardTest {
    // Redacted structural projection of the device archive:
    // Freedom-运行诊断与会话采集-20261129-005655-499.zip
    // samples/20261129-005530-76740237/node_trees/page_012.json
    // SHA256 666305d55f0b25a66d098fcf5e120cb44eeadc978449f55a51b7b51835a96801
    // Original row-relative paths, resource entries and classes; no chat text, identity or screenshot.
    private val dynamicFixture = """
        -|-|LinearLayout
        0|message_tv_timestamp|TextView
        1|message_tv_noticemessage|TextView
        2|message_layout_messagecontainer|LinearLayout
        2/0|-|ViewGroup
        2/0/0|svga_like|ImageView
        2/0/1|-|FrameLayout
        2/0/1/0|layout_parent|LinearLayout
        2/0/1/0/0|view_content|View
        2/0/1/0/1|feed_time_site_parent|LinearLayout
        2/0/1/0/2|card_view|FrameLayout
        2/0/1/0/1/0|feed_time_site|TextView
        2/0/1/0/2/0|-|RelativeLayout
        2/0/1/0/2/0/0|img_pics|ViewPager
        2/0/1/0/2/0/1|view_top_bg|View
        2/0/1/0/2/0/2|view_bottom_bg|View
        2/0/1/0/2/0/3|option_layout|LinearLayout
        2/0/1/0/2/0/0/0|-|FrameLayout
        2/0/1/0/2/0/3/0|layout_msg|ImageView
        2/0/1/0/2/0/3/1|layout_like|ImageView
        2/0/1/0/2/0/0/0/0|-|FrameLayout
        2/0/1/0/2/0/0/0/0/0|bg_view|View
        2/0/1/0/2/0/0/0/0/1|imageview|ImageView
    """.trimIndent()

    // Same relative structure, actual row bounds from the two device observations.
    private val beforeManualScroll = ScreenRect(0, 304, 720, 989) // page_009/010 row 1
    private val raw = listOf(
        ScreenRect(0, 293, 720, 431), ScreenRect(0, 431, 720, 551),
        ScreenRect(0, 551, 720, 622), ScreenRect(0, 622, 720, 1307),
        ScreenRect(0, 1307, 720, 1359))
    private val listBounds = ScreenRect(0, 293, 720, 1359)

    private fun nodes(fixture: String): List<MomoChatMessageLayoutNodeEvidence> {
        val fields = fixture.trim().lines().filter(String::isNotBlank).map { line ->
            val (path, id, clazz) = line.trim().split('|')
            Triple(if (path == "-") emptyList() else path.split('/').map(String::toInt),
                if (id == "-") "" else "com.immomo.momo:id/$id", clazz)
        }
        val ids = fields.associate { (path, id, _) -> path to id }
        return fields.map { (path, id, clazz) ->
            MomoChatMessageLayoutNodeEvidence(id, clazz, path,
                (0..path.size).map { depth -> ids.getValue(path.take(depth)) })
        }
    }

    private val dynamicNodes = nodes(dynamicFixture)
    private fun classify(
        evidence: List<MomoChatMessageLayoutNodeEvidence> = dynamicNodes,
        complete: Boolean = true,
        index: Int = 3,
        bounds: ScreenRect = raw[3],
        candidate: ChatMessageCandidate? = null,
        target: ChatMessageOcrTarget? = null,
        fullyVisible: Boolean = true
    ) = MomoChatRowCandidatePolicy.classifyCollectedRow(index, bounds, evidence,
        evidence.filter { MomoChatRowCandidatePolicy.isFormalTextContainer(it.viewId) },
        complete, candidate, target, rowFullyVisible = fullyVisible)

    @Test fun capturedFeedIsAuxiliaryBeforeAndAfterManualScroll() {
        for (row in listOf(classify(), classify(index = 1, bounds = beforeManualScroll))) {
            assertEquals(ChatMessageRowKind.NON_MESSAGE, row.kind)
            assertEquals(ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP, row.reason)
            assertTrue(row.isConfirmedNonMessage)
            assertNull(row.contentType)
            assertNull(row.contentQuality)
            assertNull(row.direction)
        }
        // Node enumeration order is not evidence of a different card.
        assertEquals(classify(), classify(dynamicNodes.reversed()))
    }

    @Test fun auxiliarySubtypeChangesDoNotBlockButIncompleteObservationRemainsUnknown() {
        val like = dynamicNodes.single { it.viewId.endsWith("/layout_like") }
        val content = dynamicNodes.single { it.viewId.endsWith("/view_content") }
        val options = dynamicNodes.single { it.viewId.endsWith("/option_layout") }
        // A different auxiliary subtype is still a fully observed non-message.
        for (evidence in listOf(dynamicNodes - like, dynamicNodes - content,
            dynamicNodes.map { if (it == like) it.copy(className = "TextView") else it })) {
            val row = classify(evidence)
            assertEquals(ChatMessageRowKind.NON_MESSAGE, row.kind)
            assertEquals(ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP, row.reason)
            assertTrue(row.isConfirmedNonMessage)
            assertNull(row.contentType)
        }
        // Orphan paths, duplicate nodes and inconsistent ancestry remain observation failures.
        val incomplete = listOf(
            dynamicNodes - options,
            dynamicNodes + like,
            dynamicNodes.map { if (it == like) it.copy(viewIdTrail = it.viewIdTrail.dropLast(1)) else it },
            dynamicNodes.map { if (it == content) it.copy(viewId = "unrecognized_body") else it }
        )
        for (evidence in incomplete) {
            val row = classify(evidence)
            assertEquals(ChatMessageRowKind.UNKNOWN, row.kind)
            assertFalse(row.isConfirmedNonMessage)
        }
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(complete = false).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(bounds = ScreenRect(0, 0, 0, 0)).kind)
    }

    @Test fun arbitraryAuxiliarySiblingIsIgnoredButMessageEvidenceCannotBeHidden() {
        val unknown = MomoChatMessageLayoutNodeEvidence("unknown_payload", "View",
            listOf(3), listOf("", "unknown_payload"))
        assertEquals(ChatMessageRowKind.NON_MESSAGE, classify(dynamicNodes + unknown).kind)
        assertTrue(classify(dynamicNodes + unknown).isConfirmedNonMessage)
        val body = unknown.copy(viewId = "message_tv_layouttextview",
            viewIdTrail = listOf("", "message_tv_layouttextview"))
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(dynamicNodes + body).kind)
        val media = unknown.copy(viewId = "message_image", viewIdTrail = listOf("", "message_image"))
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(dynamicNodes + media).kind)
        val wrapped = dynamicNodes.map {
            it.copy(path = listOf(0) + it.path, viewIdTrail = listOf("message_root") + it.viewIdTrail)
        } + MomoChatMessageLayoutNodeEvidence("message_root", "RelativeLayout", emptyList(), listOf("message_root"))
        assertTrue(classify(wrapped).isConfirmedNonMessage)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(wrapped, fullyVisible = false).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(wrapped, complete = false).kind)
        val candidate = ChatMessageCandidate(3, raw[3], null, raw[3], null,
            typeHint = ChatMessageType.DYNAMIC_CARD, contentQuality = MessageContentQuality.UNVERIFIED)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(candidate = candidate).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(
            target = ChatMessageOcrTarget(3, raw[3], raw[3], null, null)).kind)
    }

    // Actual page_012 row 0/1 structure (including original differing child indices).
    private fun textRowFixture(index: Int): List<MomoChatMessageLayoutNodeEvidence> {
        val avatar = if (index == 0) 1 else 0
        val content = avatar + 1
        return nodes(buildString {
            appendLine("-|message_root|RelativeLayout")
            if (index == 0) appendLine("0|message_tv_timestamp|TextView")
            appendLine("$avatar|message_iv_avatar_container|RelativeLayout")
            appendLine("$avatar/0|message_iv_userphoto|ImageView")
            appendLine("$content|message_content_layout|LinearLayout")
            appendLine("$content/0|message_layout_rightcontainer|RelativeLayout")
            appendLine("$content/0/0|message_layout_bubble_anim|FrameLayout")
            appendLine("$content/0/1|message_layout_messagecontainer|LinearLayout")
            appendLine("$content/0/1/0|-|RelativeLayout")
            appendLine("$content/0/1/0/0|message_tv_layouttextview|View")
            appendLine("$content/1|message_status_view|FrameLayout")
            appendLine("$content/1/0|iv_message_status_svga|ImageView")
            appendLine("$content/1/1|iv_message_status|ImageView")
        })
    }

    @Test fun capturedFiveRowSequenceKeepsLatestTextAndPhysicalSendProofSeparate() {
        val notice = nodes("-|-|LinearLayout\n0|message_tv_noticemessage|TextView")
        val rows = listOf(
            classify(textRowFixture(0), index = 0, bounds = raw[0]),
            classify(textRowFixture(1), index = 1, bounds = raw[1]),
            classify(notice, index = 2, bounds = raw[2]),
            classify(),
            classify(notice, index = 4, bounds = raw[4])
        )
        assertEquals(listOf(ChatMessageRowKind.CHAT_MESSAGE, ChatMessageRowKind.CHAT_MESSAGE,
            ChatMessageRowKind.NON_MESSAGE, ChatMessageRowKind.NON_MESSAGE, ChatMessageRowKind.NON_MESSAGE),
            rows.map { it.kind })
        // Synthetic verified OCR payloads for the original two message slots; no real chat text.
        val messages = (0..1).map { index ->
            ChatMessage("fixture-$index", ChatMessageDirection.INCOMING, ChatMessageType.TEXT,
                "fixture text $index", raw[index], DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                observationRowIndex = index)
        }
        val targets = (0..1).map { ChatMessageOcrTarget(it, raw[it], raw[it], null, null) }
        val enriched = MomoChatRowCandidatePolicy.mergeOcrClassifications(
            rows, messages, targets, emptyMap())
        val complete = mapOf(1 to raw[1])
        val effectiveTail = ChatMessageBatch.resolveCompleteEffectiveTail(enriched, 4, complete, listBounds, true)
        assertEquals(raw[1], effectiveTail)
        val batch = ChatMessageBatch(MessageReadStatus.SUCCESS, "fixture-window", messages,
            5, 2, false, 1L, ocrAttempted = true, ocrTargets = targets,
            rowClassifications = enriched, completeEffectiveTailRowBounds = effectiveTail)
        assertTrue(batch.isLatestEffectiveMessage(messages[1]))
        assertFalse(batch.isLatestEffectiveMessage(messages[0]))
        assertEquals(listOf(messages[1], messages[0]), batch.effectiveMessagesBottomToTop)
        assertNull(batch.completeTailRowBounds)
        val unknown = enriched.map { if (it.rowIndex == 3) it.copy(
            kind = ChatMessageRowKind.UNKNOWN, reason = ChatMessageRowReason.UNRECOGNIZED_STRUCTURE) else it }
        assertFalse(batch.copy(rowClassifications = unknown).isLatestEffectiveMessage(messages[1]))
        assertNull(ChatMessageBatch.resolveCompleteEffectiveTail(unknown, 4, complete, listBounds, true))
    }
}

/** 回放用户提供的两份详情节点树；只保留结构，不包含昵称或消息文本。 */
class MomoCapturedTextContainerReplayTest {
    @Test fun capturedFormalBodiesKeepTheirOriginalDirectionEvidence() {
        run {
            val bodyId = "com.immomo.momo:id/message_tv_layouttextview"
            val trail = listOf("com.immomo.momo:id/message_root", "com.immomo.momo:id/message_content_layout", "com.immomo.momo:id/message_layout_leftcontainer", "com.immomo.momo:id/message_layout_messagecontainer", "", "com.immomo.momo:id/message_tv_layouttextview")
            val nodes = listOf(
                MomoChatMessageLayoutNodeEvidence("com.immomo.momo:id/message_root", "relativelayout", emptyList(), listOf("com.immomo.momo:id/message_root")),
                MomoChatMessageLayoutNodeEvidence("com.immomo.momo:id/message_layout_avatarcontainer", "relativelayout", listOf(2), listOf("com.immomo.momo:id/message_root", "com.immomo.momo:id/message_layout_avatarcontainer"))
            )
            assertTrue(MomoChatTextContainerPolicy.isBodyText(bodyId, trail))
            val result = MomoChatMessageDirectionPolicy.resolveForBody(listOf(1, 1, 1, 0, 0), trail, nodes)
            assertEquals(ChatMessageDirection.OUTGOING, result.direction)
        }
        run {
            val bodyId = "com.immomo.momo:id/message_tv_layouttextview"
            val trail = listOf("com.immomo.momo:id/message_root", "com.immomo.momo:id/message_content_layout", "com.immomo.momo:id/message_layout_rightcontainer", "com.immomo.momo:id/message_layout_messagecontainer", "", "com.immomo.momo:id/message_tv_layouttextview")
            val nodes = listOf(
                MomoChatMessageLayoutNodeEvidence("com.immomo.momo:id/message_root", "relativelayout", emptyList(), listOf("com.immomo.momo:id/message_root")),
                MomoChatMessageLayoutNodeEvidence("com.immomo.momo:id/message_iv_avatar_container", "relativelayout", listOf(0), listOf("com.immomo.momo:id/message_root", "com.immomo.momo:id/message_iv_avatar_container"))
            )
            assertTrue(MomoChatTextContainerPolicy.isBodyText(bodyId, trail))
            val result = MomoChatMessageDirectionPolicy.resolveForBody(listOf(1, 0, 1, 0, 0), trail, nodes)
            assertEquals(ChatMessageDirection.INCOMING, result.direction)
        }
        run {
            val bodyId = "com.immomo.momo:id/message_tv_layouttextview"
            val trail = listOf("com.immomo.momo:id/message_root", "com.immomo.momo:id/message_content_layout", "com.immomo.momo:id/message_layout_rightcontainer", "com.immomo.momo:id/message_layout_messagecontainer", "", "com.immomo.momo:id/message_tv_layouttextview")
            val nodes = listOf(
                MomoChatMessageLayoutNodeEvidence("com.immomo.momo:id/message_root", "relativelayout", emptyList(), listOf("com.immomo.momo:id/message_root")),
                MomoChatMessageLayoutNodeEvidence("com.immomo.momo:id/message_iv_avatar_container", "relativelayout", listOf(1), listOf("com.immomo.momo:id/message_root", "com.immomo.momo:id/message_iv_avatar_container"))
            )
            assertTrue(MomoChatTextContainerPolicy.isBodyText(bodyId, trail))
            val result = MomoChatMessageDirectionPolicy.resolveForBody(listOf(2, 0, 1, 0, 0), trail, nodes)
            assertEquals(ChatMessageDirection.INCOMING, result.direction)
        }
    }

    @Test fun capturedNonTextRowsContainNoFormalTextContainers() {
        val rows = listOf(
            listOf("com.immomo.momo:id/message_root", "com.immomo.momo:id/message_end_view", "com.immomo.momo:id/message_layout_top_container", "com.immomo.momo:id/message_content_layout", "com.immomo.momo:id/message_status_view", "com.immomo.momo:id/iv_message_status_svga", "com.immomo.momo:id/iv_message_status", "com.immomo.momo:id/message_layout_leftcontainer", "com.immomo.momo:id/message_layout_bubble_anim", "com.immomo.momo:id/message_layout_messagecontainer", "com.immomo.momo:id/message_gifview", "com.immomo.momo:id/message_layout_avatarcontainer", "com.immomo.momo:id/message_iv_userphoto", "com.immomo.momo:id/message_layout_tail", "com.immomo.momo:id/message_tv_tail"),
            listOf("com.immomo.momo:id/message_root", "com.immomo.momo:id/message_layout_top_container", "com.immomo.momo:id/message_iv_avatar_container", "com.immomo.momo:id/message_iv_userphoto", "com.immomo.momo:id/message_content_layout", "com.immomo.momo:id/message_layout_rightcontainer", "com.immomo.momo:id/message_layout_bubble_anim", "com.immomo.momo:id/message_layout_messagecontainer", "com.immomo.momo:id/rlRoot", "com.immomo.momo:id/root_relative_layout", "com.immomo.momo:id/mgs_show_web", "myCanvas", "com.immomo.momo:id/game_content", "com.immomo.momo:id/game_content", "com.immomo.momo:id/im_bg_cover_root", "com.immomo.momo:id/im_bg_cover", "com.immomo.momo:id/rl_show_default", "com.immomo.momo:id/im_header_icon", "com.immomo.momo:id/tv_tips", "com.immomo.momo:id/tv_desc", "com.immomo.momo:id/rd_tv_show", "com.immomo.momo:id/tv_loading_tips", "com.immomo.momo:id/tv_show", "com.immomo.momo:id/message_status_view", "com.immomo.momo:id/iv_message_status_svga", "com.immomo.momo:id/iv_message_status"),
            listOf("com.immomo.momo:id/message_tv_timestamp", "com.immomo.momo:id/message_tv_noticemessage", "com.immomo.momo:id/message_layout_messagecontainer", "com.immomo.momo:id/svga_like", "com.immomo.momo:id/layout_parent", "com.immomo.momo:id/view_content", "com.immomo.momo:id/feed_time_site_parent", "com.immomo.momo:id/feed_time_site", "com.immomo.momo:id/card_view", "com.immomo.momo:id/option_layout", "com.immomo.momo:id/layout_msg", "com.immomo.momo:id/layout_like"),
            listOf("com.immomo.momo:id/message_root", "com.immomo.momo:id/message_layout_top_container", "com.immomo.momo:id/message_iv_avatar_container", "com.immomo.momo:id/message_iv_userphoto", "com.immomo.momo:id/message_content_layout", "com.immomo.momo:id/message_layout_rightcontainer", "com.immomo.momo:id/message_layout_bubble_anim", "com.immomo.momo:id/message_layout_messagecontainer", "com.immomo.momo:id/rlRoot", "com.immomo.momo:id/root_relative_layout", "com.immomo.momo:id/mgs_show_web", "myCanvas", "com.immomo.momo:id/game_content", "com.immomo.momo:id/game_content", "com.immomo.momo:id/im_bg_cover_root", "com.immomo.momo:id/im_bg_cover", "com.immomo.momo:id/rl_show_default", "com.immomo.momo:id/im_header_icon", "com.immomo.momo:id/tv_tips", "com.immomo.momo:id/tv_desc", "com.immomo.momo:id/rd_tv_show", "com.immomo.momo:id/tv_loading_tips", "com.immomo.momo:id/tv_show", "com.immomo.momo:id/message_status_view", "com.immomo.momo:id/iv_message_status_svga", "com.immomo.momo:id/iv_message_status"),
            listOf("com.immomo.momo:id/message_tv_timestamp", "com.immomo.momo:id/message_tv_noticemessage", "com.immomo.momo:id/message_layout_messagecontainer", "com.immomo.momo:id/svga_like", "com.immomo.momo:id/layout_parent", "com.immomo.momo:id/view_content", "com.immomo.momo:id/feed_time_site_parent", "com.immomo.momo:id/feed_time_site", "com.immomo.momo:id/card_view", "com.immomo.momo:id/img_pics", "com.immomo.momo:id/bg_view", "com.immomo.momo:id/imageview", "com.immomo.momo:id/view_top_bg", "com.immomo.momo:id/view_bottom_bg", "com.immomo.momo:id/option_layout", "com.immomo.momo:id/layout_msg", "com.immomo.momo:id/layout_like")
        )
        assertEquals(5, rows.size)
        rows.forEach { row -> assertFalse(row.any(MomoChatRowCandidatePolicy::isFormalTextContainer)) }
    }
}

class MomoChatRowCandidatePolicyTest {
    @Test
    fun embeddedGameGreetingCardIsNotAChatMessageRow() {
        val ids = listOf(
            "com.immomo.momo:id/message_layout_messagecontainer",
            "com.immomo.momo:id/mgs_show_web",
            "com.immomo.momo:id/game_content",
            "com.immomo.momo:id/rd_tv_show",
            "com.immomo.momo:id/tv_show"
        )

        assertFalse(MomoChatRowCandidatePolicy.hasMessageRowAnchor(ids))
        assertFalse(
            MomoChatRowCandidatePolicy.isMessageBodyText(
                "com.immomo.momo:id/tv_show",
                ids
            )
        )
    }

    @Test
    fun canonicalMomoMessageRootIsRecognized() {
        val ids = listOf(
            "com.immomo.momo:id/message_root",
            "com.immomo.momo:id/message_iv_avatar_container",
            "com.immomo.momo:id/message_content_layout",
            "com.immomo.momo:id/message_layout_rightcontainer",
            "com.immomo.momo:id/message_layout_messagecontainer"
        )

        assertTrue(MomoChatRowCandidatePolicy.hasMessageRowAnchor(ids))
        assertTrue(
            MomoChatRowCandidatePolicy.isMessageBodyText(
                "com.immomo.momo:id/chat_message_text",
                ids
            )
        )
    }

    @Test
    fun knownMomoMessageBodyViewIsRecognizedWithoutExposedText() {
        assertTrue(
            MomoChatRowCandidatePolicy.hasMessageRowAnchor(
                listOf("com.immomo.momo:id/message_tv_layouttextview")
            )
        )
        assertTrue(
            MomoChatRowCandidatePolicy.isMessageBodyText(
                "com.immomo.momo:id/message_tv_layouttextview",
                emptyList()
            )
        )
    }

    @Test
    fun timestampAndCenteredNoticeAreNotMessageBodyText() {
        val containers = listOf("com.immomo.momo:id/message_content_layout")
        assertFalse(
            MomoChatRowCandidatePolicy.isMessageBodyText(
                "com.immomo.momo:id/message_tv_timestamp",
                containers
            )
        )
        assertFalse(
            MomoChatRowCandidatePolicy.isMessageBodyText(
                "com.immomo.momo:id/message_tv_noticemessage",
                containers
            )
        )
    }
}

class MomoChatRowClassificationTest {
    private val bounds = ScreenRect(0, 703, 720, 919)
    private fun node(path: List<Int>, id: String, clazz: String, vararg trail: String) =
        MomoChatMessageLayoutNodeEvidence(id, clazz, path, trail.toList())

    private val root = node(emptyList(), "message_root", "RelativeLayout", "message_root")
    private val body = node(listOf(2, 0, 0), "message_tv_layouttextview", "View",
        "message_root", "message_content_layout", "message_layout_rightcontainer", "message_tv_layouttextview")
    private val avatar = node(listOf(1), "message_iv_avatar_container", "RelativeLayout",
        "message_root", "message_iv_avatar_container")
    private val timestamp = node(listOf(0), "message_tv_timestamp", "TextView",
        "message_root", "message_tv_timestamp")



    @Test fun positivelyClassifiedMediaIsChatNotSystemUi() {
        val media = ChatMessageCandidate(4, bounds, null, bounds, null,
            typeHint = ChatMessageType.IMAGE, explicitDirectionHint = ChatMessageDirection.OUTGOING,
            explicitDirectionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            contentQuality = MessageContentQuality.UNVERIFIED)
        val mediaBody = node(listOf(2, 0, 0), "message_image", "ImageView", "message_root",
            "message_content_layout", "message_layout_messagecontainer", "message_image")
        val row = MomoChatRowCandidatePolicy.classifyCollectedRow(4, bounds,
            listOf(root, mediaBody), emptyList(), true, media)
        assertEquals(ChatMessageRowKind.UNKNOWN, MomoChatRowCandidatePolicy.classifyCollectedRow(
            4, bounds, listOf(root), emptyList(), true, media).kind)
        assertEquals(ChatMessageRowKind.CHAT_MESSAGE, row.kind)
        assertEquals(ChatMessageType.IMAGE, row.contentType)
        assertEquals(ChatMessageDirection.OUTGOING, row.direction)
    }

    @Test fun capturedNoticeTimeAndEmbeddedGameCardShareGenericNonMessageOwnership() {
        val wrapper = node(emptyList(), "", "LinearLayout", "")
        val notice = node(listOf(0), "message_tv_noticemessage", "TextView", "", "message_tv_noticemessage")
        val time = node(listOf(0), "message_tv_timestamp", "TextView", "", "message_tv_timestamp")
        val container = node(listOf(1), "message_layout_messagecontainer", "LinearLayout", "", "message_layout_messagecontainer")
        val web = node(listOf(1, 0), "mgs_show_web", "FrameLayout", "", "message_layout_messagecontainer", "mgs_show_web")
        val webView = node(listOf(1, 0, 0), "", "WebView", "", "message_layout_messagecontainer", "mgs_show_web", "")
        val game = node(listOf(1, 1), "game_content", "FrameLayout", "", "message_layout_messagecontainer", "game_content")
        fun classify(nodes: List<MomoChatMessageLayoutNodeEvidence>, complete: Boolean = true) =
            MomoChatRowCandidatePolicy.classifyCollectedRow(6, bounds, nodes, emptyList(), complete,
                rowFullyVisible = true)
        assertEquals(ChatMessageRowKind.NON_MESSAGE, classify(listOf(wrapper, notice)).kind)
        assertEquals(ChatMessageRowKind.NON_MESSAGE, classify(listOf(wrapper, time)).kind)
        val card = classify(listOf(wrapper, time, container, web, webView, game))
        assertEquals(ChatMessageRowKind.NON_MESSAGE, card.kind)
        assertEquals(ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP, card.reason)
        assertTrue(card.isConfirmedNonMessage)
        assertNull(card.direction)
        assertNull(card.contentType)
        assertNull(card.contentQuality)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(listOf(wrapper, webView)).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(listOf(wrapper, time, container, web, webView, game), false).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(listOf(wrapper, notice, webView)).kind)
        val unrecognizedSibling = node(listOf(2), "unknown_payload", "View", "", "unknown_payload")
        val genericAuxiliary = classify(listOf(wrapper, time, container, web, webView, game, unrecognizedSibling))
        assertEquals(ChatMessageRowKind.NON_MESSAGE, genericAuxiliary.kind)
        assertEquals(ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP, genericAuxiliary.reason)
        assertTrue(genericAuxiliary.isConfirmedNonMessage)
    }

    @Test fun capturedEmbeddedPresentationUsesRendererEvidenceNotCardSubtype() {
        // Redacted shape from page_018: message shell + one web renderer and its
        // display cover/default chrome. No actual card text, contact ID or screenshot.
        val ids = listOf("message_root", "message_content_layout", "message_layout_rightcontainer",
            "message_layout_messagecontainer", "rlRoot", "root_relative_layout", "mgs_show_web")
        val classes = listOf("RelativeLayout", "LinearLayout", "RelativeLayout",
            "LinearLayout", "RelativeLayout", "RelativeLayout", "FrameLayout")
        val path = listOf(2, 0, 1, 0, 0, 0)
        val branch = ids.indices.map { depth ->
            node(path.take(depth), ids[depth], classes[depth], *ids.take(depth + 1).toTypedArray())
        }
        val web = node(path + 0, "", "WebView", *(ids + "").toTypedArray())
        val cover = node(path.dropLast(1) + 1, "im_bg_cover_root", "FrameLayout",
            *(ids.dropLast(1) + "im_bg_cover_root").toTypedArray())
        val fallback = node(path.dropLast(1) + 2, "rl_show_default", "RelativeLayout",
            *(ids.dropLast(1) + "rl_show_default").toTypedArray())
        val nodes = branch + listOf(avatar, web, cover, fallback)
        fun classify(observed: List<MomoChatMessageLayoutNodeEvidence> = nodes,
            complete: Boolean = true, visible: Boolean = true) =
            MomoChatRowCandidatePolicy.classifyCollectedRow(3, ScreenRect(0, 711, 720, 954), observed, emptyList(),
                complete, rowFullyVisible = visible)

        val presentation = classify()
        assertTrue(presentation.isConfirmedNonMessage)
        assertNull(presentation.contentType)
        assertNull(presentation.direction)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(visible = false).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(complete = false).kind)
        // An actually incomplete scan must fail closed. A complete observation of
        // a different presentation shape does not require the old renderer children.
        for (variant in listOf(nodes - web, nodes - cover, nodes - fallback)) {
            assertEquals(ChatMessageRowKind.UNKNOWN, classify(variant, complete = false).kind)
            assertTrue(classify(variant).isConfirmedNonMessage)
        }
        // Missing an ancestor is intrinsically inconsistent even when the caller
        // reported completion.
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(nodes - branch[4]).kind)
        val extra = node(path.take(3) + 1, "unrecognized_payload", "View",
            *(ids.take(4) + "unrecognized_payload").toTypedArray())
        assertTrue(classify(nodes + extra).isConfirmedNonMessage)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(nodes + extra, complete = false).kind)
        val formal = node(path.take(3) + 1, "message_tv_layouttextview", "View",
            *(ids.take(4) + "message_tv_layouttextview").toTypedArray())
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(nodes + formal).kind)
        val media = node(path.take(3) + 1, "message_image", "ImageView",
            *(ids.take(4) + "message_image").toTypedArray())
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(nodes + media).kind)

        // Use the real classification + OCR merge + effective-sequence consumer,
        // not a hand-authored NON_MESSAGE result for the presentation.
        val olderBounds = ScreenRect(0, 369, 720, 489)
        val latestBounds = ScreenRect(0, 552, 720, 711)
        val outgoingAvatar = node(listOf(1), "message_layout_avatarcontainer", "RelativeLayout",
            "message_root", "message_layout_avatarcontainer")
        val outgoingBody = body.copy(viewIdTrail = body.viewIdTrail.map {
            if (it == "message_layout_rightcontainer") "message_layout_leftcontainer" else it
        })
        val olderRow = MomoChatRowCandidatePolicy.classifyCollectedRow(1, olderBounds,
            listOf(root, outgoingBody, outgoingAvatar), listOf(outgoingBody), true)
        val latestRow = MomoChatRowCandidatePolicy.classifyCollectedRow(2, latestBounds,
            listOf(root, body, avatar), listOf(body), true)
        val older = ChatMessage("own", ChatMessageDirection.OUTGOING, ChatMessageType.TEXT,
            "已发文本", olderBounds, DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            MessageContentQuality.VERIFIED, observationRowIndex = 1)
        val latest = ChatMessage("incoming", ChatMessageDirection.INCOMING, ChatMessageType.TEXT,
            "对方文字", latestBounds, DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            MessageContentQuality.VERIFIED, observationRowIndex = 2)
        val targets = listOf(ChatMessageOcrTarget(1, olderBounds, olderBounds, null, null),
            ChatMessageOcrTarget(2, latestBounds, latestBounds, null, null))
        val wrapper = node(emptyList(), "", "LinearLayout", "")
        val time = node(listOf(0), "message_tv_timestamp", "TextView", "", "message_tv_timestamp")
        val notice = node(listOf(1), "message_tv_noticemessage", "TextView", "", "message_tv_noticemessage")
        val cardBody = node(listOf(2), "message_layout_messagecontainer", "LinearLayout", "", "message_layout_messagecontainer")
        val auxiliary = MomoChatRowCandidatePolicy.classifyCollectedRow(4,
            ScreenRect(0, 954, 720, 1359), listOf(wrapper, time, notice, cardBody), emptyList(), true,
            rowFullyVisible = true)
        assertTrue(auxiliary.isConfirmedNonMessage)
        val rows = MomoChatRowCandidatePolicy.mergeOcrClassifications(
            listOf(olderRow, latestRow, presentation, auxiliary), listOf(older, latest), targets, emptyMap())
        val batch = ChatMessageBatch(MessageReadStatus.SUCCESS, "window", listOf(older, latest),
            4, 2, false, 1L, ocrTargets = targets, ocrAttempted = true,
            rowClassifications = rows)
        assertTrue(batch.hasResolvedEffectiveTailOwnership())
        assertTrue(batch.isLatestEffectiveMessage(latest))
        assertTrue(batch.areConsecutiveEffectiveMessages(latest, older))
        assertEquals(listOf(latest, older), batch.aiInputMessagesBottomToTop)
        assertFalse(batch.copy(rowClassifications = rows.map {
            if (it.rowIndex == 3) classify(nodes - web, complete = false) else it
        }).isLatestEffectiveMessage(latest))
        assertFalse(batch.copy(rowClassifications = rows.map {
            if (it.rowIndex == 3) classify(nodes + formal) else it
        }).isLatestEffectiveMessage(latest))
        assertTrue(batch.copy(rowClassifications = rows.map {
            if (it.rowIndex == 3) classify(nodes - web) else it
        }).isLatestEffectiveMessage(latest))
    }

    @Test fun incompleteOrUnanchoredBodyCannotBecomeKnownNonMessage() {
        fun classify(nodes: List<MomoChatMessageLayoutNodeEvidence>, complete: Boolean) =
            MomoChatRowCandidatePolicy.classifyCollectedRow(4, bounds, nodes, listOf(body), complete)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(listOf(root, body, avatar), false).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(listOf(body, avatar), true).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(listOf(root, root, body, avatar), true).kind)
        val noDirection = classify(listOf(root, body), true)
        // The existing body ancestor direction hint is retained without any new heuristic.
        assertEquals(ChatMessageDirection.INCOMING, noDirection.direction)
    }


}

class MomoCompletionBackRetryGateTest {
    @Test
    fun acceptedBackRequiresTimeoutAndTwoFreshSpacedSourceSamples() {
        val gate = MomoCompletionBackRetryGate(8_000L)
        gate.onSubmitted(100L)
        assertFalse(gate.mayRetry("list:1", 8_099L))
        assertFalse(gate.mayRetry("list:1", 8_100L))
        assertFalse(gate.mayRetry("list:1", 8_200L))
        assertTrue(gate.mayRetry("list:1", 8_700L))
        gate.onSubmitted(8_700L)
        assertFalse(gate.mayRetry("list:1", 9_200L))
    }

    @Test
    fun changedWindowMissingEvidenceAndUserInteractionInvalidateSamples() {
        val gate = MomoCompletionBackRetryGate(8_000L)
        gate.onSubmitted(0L)
        assertFalse(gate.mayRetry("list:1", 8_000L))
        assertFalse(gate.mayRetry("list:2", 8_500L))
        gate.invalidateSamples()
        assertFalse(gate.mayRetry("list:2", 9_000L))
        assertFalse(gate.mayRetry(null, 9_500L))
        assertFalse(gate.mayRetry("list:2", 10_000L))
        assertTrue(gate.mayRetry("list:2", 10_500L))
        gate.reset()
        assertFalse(gate.mayRetry("list:2", 20_000L))
    }
}

class R04HelperConvergenceTest {
    @Test fun sharedGeometryKeepsInclusiveEdgesAndRejectsEmptyBounds() {
        val policy = MomoReceivedGreetingsAvatarTargetPolicy
        val outer = ScreenRect(10, 20, 100, 200)
        assertTrue(policy.contains(outer, outer))
        assertTrue(policy.contains(outer, ScreenRect(10, 20, 20, 30)))
        assertFalse(policy.contains(outer, ScreenRect(9, 20, 20, 30)))
        assertFalse(policy.contains(outer, ScreenRect(10, 20, 10, 30)))
        assertFalse(policy.contains(ScreenRect(0, 0, 0, 0), outer))
        assertTrue(policy.isWithin(NodePath(listOf(0, 2)), NodePath(listOf(0))))
        assertTrue(policy.isWithin(NodePath(listOf(0)), NodePath(listOf(0))))
        assertTrue(policy.isWithin(NodePath(listOf(0)), NodePath(emptyList())))
        assertFalse(policy.isWithin(NodePath(listOf(0)), NodePath(listOf(0, 2))))
        assertFalse(policy.isWithin(NodePath(listOf(0, 2)), NodePath(listOf(0, 3))))
    }

    @Test fun diagnosticFormattingKeepsExactFieldsOrderAndLimit() {
        val inspector = MomoNavigationEvidenceInspector(
            entryLabelTokens = MomoReceivedGreetingsNavigationEvidencePolicy.entryLabelTokens,
            relatedLabelTokens = MomoReceivedGreetingsNavigationEvidencePolicy.relatedLabelTokens,
            toggleLabelTokens = MomoInterceptionRecoveryPolicy.navigationToggleLabelTokens
        )
        val evidence = MomoNavigationTargetEvidence(
            path = listOf(0, 2), className = "android.widget.TextView", viewId = "fixture:id/title",
            bounds = ScreenRect(10, 20, 30, 40), visible = true, enabled = true,
            clickable = false, checkable = false, checked = false)
        val expected = "path=0/2;class=TextView;id=fixture:id/title;bounds=10,20,30,40;" +
            "clickable=false;enabled=true;checkable=false;checked=false;clickAncestor=NONE;" +
            "clickAncestorId=;clickAncestorClass=NONE;listLabel=false;interceptRelated=false"
        assertEquals("NONE", inspector.describeNavigationCandidates(emptyList(), 8))
        assertEquals(expected, inspector.describeNavigationCandidates(List(9) { evidence }, 1))
        assertEquals(List(8) { expected }.joinToString(";"), inspector.describeNavigationCandidates(List(9) { evidence }, 8))
    }
}

/** R04: fixed original policy outcomes, including rejected evidence and opaque keys. */
class R04MomoReadOnlyMigrationTest {
    @Test fun titleNormalizationAndAnchorHashKeepOriginalExactSemantics() {
        val policy = com.freedom.adapters.social.momo.shared.profile.MomoIdentityAnchorPolicy
        assertEquals("", policy.normalizeIdentityDisplayName(null))
        assertEquals("é A", policy.normalizeIdentityDisplayName("  e\u0301\t A  "))
        assertEquals("é A", policy.extractChatPeerName(" 与e\u0301\t A对话 "))
        assertEquals("", policy.extractChatPeerName("é A"))
        assertEquals("", policy.extractChatPeerName("与对话"))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            policy.sha256IdentityAnchor("abc"))
        assertNotEquals(policy.sha256IdentityAnchor("abc"), policy.sha256IdentityAnchor(" abc "))
    }

    @Test fun windowGenerationAndTreeWindowIdKeepOriginalIdentityRules() {
        val policy = MomoWindowPageFingerprint
        val window = WindowRef("fixture", "A", 7L, 21)
        assertTrue(policy.sameMomoWindowGeneration(window, window.copy(activityClass = "B")))
        assertFalse(policy.sameMomoWindowGeneration(window, window.copy(generation = 8L)))
        assertFalse(policy.sameMomoWindowGeneration(window, window.copy(windowId = 22)))
        assertFalse(policy.sameMomoWindowGeneration(window, window.copy(packageName = "other")))
        assertEquals("fixture|21|7", policy.sayHiWindowStabilityKey(window))
        val tree = AccessibilityTreeSnapshot(window, emptyList(), 0, false, windowId = 22)
        assertEquals("fixture|22|7", policy.sayHiWindowStabilityKey(tree))
    }

    @Test fun placeholderSnapshotsKeepOriginalKindAndEmptyEvidence() {
        val greetings = MomoChatPageContract.receivedGreetingsListChatPagePlaceholder("fixture")
        assertEquals(ChatPageSnapshot("fixture", MomoSayHiPageContract.LIST_ACTIVITY,
            ChatPageKind.NON_CHAT, 0, 0, 0, 0, 0, false, null, null), greetings)
        val unknown = MomoChatPageContract.unknownChatPageSnapshot("OtherActivity")
        assertEquals(ChatPageSnapshot("", "OtherActivity", ChatPageKind.UNKNOWN,
            0, 0, 0, 0, 0, false, null, null), unknown)
    }

    @Test fun viewportEvidenceKeepsGeometryAndRejectsIncompleteOrForeignSnapshots() {
        val window = WindowRef("fixture", "A", 7L, 21)
        val bounds = ScreenRect(0, 100, 720, 240)
        val row = ChatListCandidateSnapshot(
            rowIndex = 0, rowTarget = NodeTarget(window, NodePath(listOf(0))),
            rowBounds = bounds, rowVisibleToUser = true, intersectsViewport = true,
            fullyInsideViewport = true, rowBoundsValid = true,
            avatarBounds = null, avatarPath = null,
            nameText = "Fixture", nameSource = ChatNodeTextSource.NODE_TEXT,
            nameNodePath = NodePath(listOf(0, 1)), nameBounds = bounds,
            nameNodeVisibleToUser = true, nameBoundsIntersectViewport = true,
            nameBoundsFullyInsideViewport = true, nameBoundsValid = true,
            previewText = null, previewSource = ChatNodeTextSource.NONE, previewNodePath = null,
            previewBounds = null, previewNodeVisibleToUser = false,
            previewBoundsIntersectViewport = false, previewBoundsFullyInsideViewport = false,
            previewBoundsValid = false, timestampText = null, timestampSource = ChatNodeTextSource.NONE,
            timestampNodePath = null, timestampBounds = null, timestampNodeVisibleToUser = false)
        val viewport = ScreenRect(0, 0, 720, 1600)
        val snapshot = ChatPageSnapshot("fixture", "A", ChatPageKind.CHAT_LIST,
            1, 0, 0, 0, 0, true, null, null,
            chatListViewport = viewport, chatListCandidates = listOf(row),
            windowGeneration = 7L, chatListCollectionRowCount = 3,
            chatListVisibleCollectionRows = listOf(1), chatListCanScrollForward = true,
            chatListCanScrollBackward = true)
        val key = ChatSessionManagementPolicy.stableSessionKey(row)
        assertTrue(key.isNotBlank())
        val policy = MomoReceivedGreetingsEntryViewportEvidence
        assertEquals("fixture|windowId=21|generation=7|$viewport|3:1:1:true:true|$key@0,100,720,240",
            policy.receivedGreetingsEntrySearchViewportFingerprint(snapshot))
        for (invalid in listOf(snapshot.copy(chatListExtractionTruncated = true),
            snapshot.copy(chatListInvalidRowBoundsCount = 1),
            snapshot.copy(chatListViewport = null), snapshot.copy(windowGeneration = 8L),
            snapshot.copy(packageName = "other"), snapshot.copy(chatListCandidates = emptyList()))) {
            assertEquals("", policy.receivedGreetingsEntrySearchViewportFingerprint(invalid))
        }
    }
}

class R08MomoNodeReadFallbacksTest {
    @Test fun booleanPreservesSuccessfulValueAndFallsBackOnFailure() {
        var reads = 0
        assertTrue(momoReadBooleanOrFalse { reads++; true })
        assertFalse(momoReadBooleanOrFalse { reads++; false })
        assertFalse(momoReadBooleanOrFalse { reads++; error("read failed") })
        assertEquals(3, reads)
    }

    @Test fun integerPreservesZeroNegativeAndPositiveValuesAndFallsBackOnFailure() {
        assertEquals(0, momoReadIntOrZero { 0 })
        assertEquals(-1, momoReadIntOrZero { -1 })
        assertEquals(7, momoReadIntOrZero { 7 })
        assertEquals(0, momoReadIntOrZero { error("read failed") })
    }

    @Test fun nullNodeAndReadFailureStayNullWithoutRetry() {
        var reads = 0
        assertNull(momoReadNodeOrNull { reads++; null })
        assertNull(momoReadNodeOrNull { reads++; error("read failed") })
        assertEquals(2, reads)
    }
}




