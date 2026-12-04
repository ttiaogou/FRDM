package com.freedom.adapters.social.momo

import com.freedom.core.runtime.PageRuntimeLifecycle
import com.freedom.core.runtime.PageRuntimeSessionState
import com.freedom.core.runtime.RunMode
import com.freedom.core.runtime.UiWriteAuthorization
import com.freedom.core.runtime.UiWriteScope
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

/** Adapter-level evidence tests shared by the private-message child flows. */
class MomoPrivateFollowUpRecoveryTest {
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
            "accessibility_window_or_activity_transition;submittedPageGeneration=25;currentPageGeneration=26")
        assertEquals(GestureExecutionStatus.DEFERRED, MomoInterceptionRecoveryPolicy.admissionStatus(cancellation))
        stale(MomoInterceptionRecoveryPolicy.admissionStatus(cancellation))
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
        assertEquals(GestureExecutionStatus.CANCELLED, MomoInterceptionRecoveryPolicy.admissionStatus(cancel))
        assertEquals(GestureExecutionStatus.CANCELLED, MomoInterceptionRecoveryPolicy.admissionStatus(cancel.copy(reason = "android_gesture_cancelled")))
        var callback: ((GestureExecutionStatus) -> Unit)? = null
        f.controller.submitPrivateFollowUpStep(child, PrivateFollowUpStage.INTERCEPTION_RETURN) {
            callback = it
            GestureSubmission.ACCEPTED
        }
        assertFalse(f.controller.onPageRouteReady()) // Still in flight.
        requireNotNull(callback)(MomoInterceptionRecoveryPolicy.admissionStatus(cancel))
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

    /** Sanitized structural replay of the device's message list; no real message content. */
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
