package com.freedom.features.aireply
import com.freedom.features.aireply.receivedgreetings.ReceivedGreetingsTaskFlowController
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRecord
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRepository

import com.freedom.features.aireply.integration.paired.AiReplyTaskOwnership
import com.freedom.features.aireply.integration.paired.AiReplyTaskSliceQuota
import com.freedom.features.aireply.shared.task.AiReplyTaskYieldReason

import com.freedom.features.aireply.shared.read.*
import com.freedom.features.aireply.shared.reply.*
import com.freedom.features.aireply.shared.session.*

import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.NodeTarget
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.features.aireply.ports.ChatListCandidateSnapshot
import com.freedom.features.aireply.ports.ChatNodeTextSource
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ChatSessionManagementPolicy
import com.freedom.features.aireply.ports.ChatUnreadStatus
import com.freedom.features.aireply.ai.*
import com.freedom.features.aireply.ports.ChatDraftInputPort
import com.freedom.features.aireply.ports.ChatDraftInputTarget
import com.freedom.features.aireply.ports.ChatDraftInputResult
import com.freedom.features.aireply.ports.ChatDraftInputStatus
import com.freedom.features.aireply.ports.ChatDraftSendPort
import java.util.concurrent.Executor
import com.freedom.features.aireply.domain.contact.ContactImageSendStatus
import com.freedom.features.aireply.domain.contact.ContactMessageLedger
import com.freedom.features.aireply.domain.contact.ContactPendingRecoveryAction
import com.freedom.features.aireply.domain.contact.ContactSendRecordStatus
import com.freedom.features.aireply.domain.contact.InMemoryContactMessageLedgerRepository
import com.freedom.features.aireply.domain.message.ChatMessage
import com.freedom.features.aireply.domain.message.ChatMessageBatch
import com.freedom.features.aireply.domain.message.ChatMessageDirection
import com.freedom.features.aireply.domain.message.ChatMessageType
import com.freedom.features.aireply.domain.message.ChatMessageRowClassification
import com.freedom.features.aireply.domain.message.ChatMessageRowKind
import com.freedom.features.aireply.domain.message.ChatMessageRowReason
import com.freedom.features.aireply.domain.message.DirectionEvidence
import com.freedom.features.aireply.domain.message.MessageContentQuality
import com.freedom.features.aireply.domain.message.MessageReadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.freedom.core.accessibility.api.GestureFeedbackIntent
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.accessibility.events.AccessibilityContentChange
import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.accessibility.events.AccessibilityEventType
import com.freedom.core.accessibility.events.AccessibilitySourceSnapshot
import com.freedom.core.accessibility.events.AccessibilityUiSignal
import com.freedom.core.accessibility.events.InputOrigin
import com.freedom.core.accessibility.events.InputOriginDecision
import com.freedom.core.accessibility.events.InputOriginEvidence
import com.freedom.core.accessibility.events.SelfNavigationTransition
import com.freedom.core.accessibility.gesture.GestureCoordinateContext
import com.freedom.core.accessibility.gesture.GestureExecutionContext
import com.freedom.core.accessibility.gesture.GestureExecutionListener
import com.freedom.core.accessibility.gesture.GestureExecutionResult
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.GestureKind
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.core.runtime.PageObservationCoordinator
import com.freedom.core.runtime.PageRuntimeLifecycle
import com.freedom.core.runtime.PageRuntimeSessionState
import com.freedom.core.runtime.RunMode
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TargetAppReadinessSnapshot
import com.freedom.core.runtime.TargetAppReadinessStatus
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.TaskScheduler
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import com.freedom.core.runtime.UiWriteAuthorization
import com.freedom.core.runtime.UiWriteScope
import com.freedom.features.aireply.domain.message.ChatMessageOcrTarget
import com.freedom.features.aireply.ports.ChatHeaderNodeDiagnostic
import com.freedom.features.aireply.ports.ChatListUnreadDiagnostics
import com.freedom.features.aireply.ports.ChatMessagePort
import com.freedom.features.aireply.ports.ChatPageNodeEvidence
import com.freedom.features.aireply.ports.ChatPagePort
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsPagePort
import com.freedom.features.aireply.createTestReceivedGreetingsTaskIntegration
import com.freedom.features.aireply.receivedgreetings.ReceivedGreetingsTaskController
import com.freedom.features.aireply.shared.task.TaskAdmissionFacts
import com.freedom.features.aireply.ports.ChatRegionSnapshot
import com.freedom.features.aireply.ports.ChatSessionManagementPort
import com.freedom.features.aireply.ports.ContactIdentityCaptureOutcome
import com.freedom.features.aireply.ports.ContactIdentityCaptureRequestResult
import com.freedom.features.aireply.ports.MessageWorkAreaNavigationOutcome
import com.freedom.features.aireply.ports.ObservedPrivateChatIdentityTarget
import com.freedom.features.aireply.ports.PrivateMessagesTraversalCheckpoint
import com.freedom.features.aireply.ports.PrivateMessagesTraversalCheckpointRepository
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsBackResult
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsPageArrivalStatus
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsTraversalStatus
import com.freedom.features.aireply.ports.SessionListNavigationTarget
import com.freedom.features.conversation.domain.contact.ContactIdentityConfidence
import com.freedom.features.conversation.domain.contact.ContactRowIdentity
import com.freedom.features.recovery.RecoveryScheduleRepository
import com.freedom.features.recovery.UnifiedRecoveryTransactionManager
import com.freedom.gesture.api.GestureApi
import org.junit.Assert.assertNull
import com.freedom.features.aireply.application.message.ChatMessageCandidate
import com.freedom.features.aireply.application.message.ChatMessageParser
import com.freedom.features.aireply.domain.message.ChatMessageIdentity
import com.freedom.features.aireply.domain.message.ChatMessageObservationIndex
import org.junit.Assert.assertNotEquals
import com.freedom.features.aireply.ai.VerifiedDraftHistory
import org.junit.Assert.assertSame
import com.freedom.features.conversation.domain.contact.*
import com.freedom.core.accessibility.api.*
import com.freedom.core.runtime.*
import com.freedom.features.aireply.domain.message.*
import com.freedom.features.aireply.ports.*
import com.freedom.features.aireply.policy.AiReplyPolicyRegistry
import com.freedom.features.aireply.policy.PolicyRegistry
import org.junit.Assert.*
import com.freedom.features.aireply.domain.contact.*
import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.query.*
import org.junit.Assert.assertNotSame
import com.freedom.features.recovery.RecoveryCheckpointRestoreSource
import com.freedom.features.recovery.RecoveryCheckpointVerificationResult
import com.freedom.features.recovery.RecoveryScheduleSnapshot
import com.freedom.features.recovery.RecoveryEventDispatcher
import com.freedom.features.recovery.RecoveryEventIdentity
import com.freedom.features.recovery.RecoveryTransactionEvent
import com.freedom.features.recovery.RecoveryTransactionState
import com.freedom.features.recovery.UnifiedRecoveryTransactionStateMachine
import com.freedom.features.aireply.ports.UnfinishedPrivateSessionDisposition
import com.freedom.features.aireply.domain.message.ChatMessageStructureEvidence
import com.freedom.features.recovery.RecoveryScheduler
import com.freedom.features.aireply.ports.UnfinishedPrivateSession

/** The single primary business entry for the private-message closure. */

private interface TestGestureApi : GestureApi {
    override fun cancelActive(commandId: String, reason: String): Boolean = false

    override fun captureContext(
        expectedWindow: WindowRef?,
        expectedCoordinates: GestureCoordinateContext?
    ): GestureExecutionContext =
        GestureExecutionContext(
            runGeneration = 0L,
            targetWindow = expectedWindow ?: WindowRef("com.immomo.momo", "MainActivity", 0L, 1),
            coordinateContext = expectedCoordinates ?: GestureCoordinateContext(
                displayId = 0,
                widthPixels = 1080,
                heightPixels = 1920,
                density = 3f,
                rotationDegrees = 0
            )
        )
}

private interface TestGestureApiWithCancellation : TestGestureApi

/** Existing feature fixtures explicitly supply READY; production always rechecks the live gateway. */

private fun testAndroidRecoveryReadiness(page: ChatPageSnapshot): TargetAppReadinessSnapshot {
    val window = page.inputFieldTarget?.window ?: page.messageListTarget?.window
        ?: page.sessionListNavigationTarget?.nodeTarget?.window
        ?: page.chatListCandidates.firstOrNull()?.rowTarget?.window
    return TargetAppReadinessSnapshot(
        status = TargetAppReadinessStatus.READY,
        targetPackage = "com.immomo.momo",
        foregroundPackage = "com.immomo.momo",
        activityClass = page.activityClass.ifBlank { window?.activityClass.orEmpty() },
        runMode = RunMode.AI_REPLY,
        windowId = window?.windowId ?: 116,
        pageGeneration = window?.generation ?: page.windowGeneration
    )
}

class AiReplyObservationRuntimeTest {

    @Test
    fun samePersistedCheckpointGetsOneIdAcrossUnknownReconnectAndRestart() {
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        val otherTask = "AI_REPLY_RECEIVED_GREETINGS"
        val stamp = 1_700_000_000_999L
        val id = AiReplyObservationRuntime.durableRecoveryCheckpointId(task, stamp, "PAGE_ROUTE_CHANGED")
        assertEquals(id, AiReplyObservationRuntime.durableRecoveryCheckpointId(task, stamp, "SERVICE_RECONNECT_CHECKPOINT"))
        assertEquals(id, AiReplyObservationRuntime.durableRecoveryCheckpointId(task, stamp, "PROCESS_RESTART_CHECKPOINT"))
        assertFalse(id == AiReplyObservationRuntime.durableRecoveryCheckpointId(task, stamp + 1L, "PROCESS_RESTART_CHECKPOINT"))
        assertFalse(id == AiReplyObservationRuntime.durableRecoveryCheckpointId(otherTask, stamp, "PROCESS_RESTART_CHECKPOINT"))
        assertFalse(
            AiReplyObservationRuntime.durableRecoveryCheckpointId(task, null, "UNKNOWN_PAGE") ==
                AiReplyObservationRuntime.durableRecoveryCheckpointId(task, null, "SERVICE_RECONNECT_CHECKPOINT")
        )
    }

    @Test
    fun serviceDisconnectPreservesDurableRecoveryPlansButExplicitRunStopClearsBoth() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort()
        var messageClears = 0
        var greetingsClears = 0
        val messageStore = object : RecoveryScheduleRepository {
            override fun load() = null
            override fun save(snapshot: com.freedom.features.recovery.RecoveryScheduleSnapshot) = Unit
            override fun clear() { messageClears++ }
        }
        val greetingsStore = object : RecoveryScheduleRepository {
            override fun load() = null
            override fun save(snapshot: com.freedom.features.recovery.RecoveryScheduleSnapshot) = Unit
            override fun clear() { greetingsClears++ }
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = {},
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            privateMessagesRecoveryScheduleRepository = messageStore,
            receivedGreetingsRecoveryScheduleRepository = greetingsStore
        )

        runtime.reset("无障碍服务断开连接")
        assertEquals(0, messageClears)
        assertEquals(0, greetingsClears)

        runtime.clearRecoverySchedulesAfterRunStop()
        assertEquals(1, messageClears)
        assertEquals(1, greetingsClears)
    }

    @Test
    fun pageSelectedStartupLoadsOnlyTheSelectedCheckpointAndRetriesConfigurationAndArchiveAdmission() {
        for (selected in listOf("AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS")) {
            val scheduler = SharedRuntimeTestScheduler()
            val port = FakeChatPort().apply { receivedGreetingsWorkflowEnabled = true }
            val logs = ArrayList<String>()
            val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
            var configFailure: String? = "MODEL_CONFIGURATION_NOT_READY"
            var privateLoads = 0
            var greetingLoads = 0
            val historical = UnfinishedPrivateSession("historical-source", "historical-title", null, "", 100L)
            val privateCheckpoint = PrivateMessagesTraversalTaskExecutor().checkpoint().copy(
                attemptedSessionKeys = setOf("previous-round"),
                unfinishedSessions = listOf(historical)
            )
            val greetingCheckpoint = MomoSayHiTraversalCheckpointRecord(
                processedRowKeys = setOf("retained-row"),
                processedContactIdHashes = emptySet(),
                deferredRows = emptyMap(),
                deferredReturnToTopActive = false,
                deferredReplayStarted = false
            )
            val privateRepo = object : PrivateMessagesTraversalCheckpointRepository {
                override fun load(nowEpochMs: Long): PrivateMessagesTraversalCheckpoint {
                    privateLoads++
                    return privateCheckpoint
                }
                override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) = Unit
                override fun clear() = error("must retain private checkpoint")
            }
            val greetingRepo = object : MomoSayHiTraversalCheckpointRepository {
                override fun load(nowEpochMs: Long): MomoSayHiTraversalCheckpointRecord {
                    greetingLoads++
                    return greetingCheckpoint
                }
                override fun save(checkpoint: MomoSayHiTraversalCheckpointRecord) = Unit
                override fun clear() = error("must retain greeting checkpoint")
            }
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler,
                sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port, chatMessagePort = port, chatSessionManagementPort = port,
                gesturePolicy = NoOpGestureApi, targetPackage = { "com.immomo.momo" },
                isAiReplyActive = { true }, onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L,
                draftStartupFailure = { configFailure },
                taskCoordinator = tasks, currentRunGeneration = { 9L },
                privateMessagesCheckpointRepository = privateRepo,
                receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, greetingRepo),
            )
            assertEquals(0, privateLoads)
            assertEquals(0, greetingLoads)
            assertFalse(runtime.preparePageSelectedStartup(selected))
            assertEquals(0, privateLoads + greetingLoads)
            configFailure = null
            port.sessionRunEnabled = false
            assertFalse(runtime.preparePageSelectedStartup(selected))
            assertEquals(0, privateLoads + greetingLoads)
            port.sessionRunEnabled = true
            assertTrue(runtime.preparePageSelectedStartup(selected))
            assertEquals(1, privateLoads) // Both routes preload durable private history; no competing lease.
            assertEquals(if (selected == "AI_REPLY_RECEIVED_GREETINGS") 1 else 0, greetingLoads)
            assertTrue(logs.any { it.contains("CHECKPOINT_LOADED") && it.contains("task=$selected") })
            assertNull(tasks.currentLease())
            assertEquals(0, port.receivedGreetingsIdleSteps)
            val privateMemory = privateVisitOwner(runtime).checkpoint()
            assertEquals(listOf(historical), privateMemory.unfinishedSessions)
            assertTrue(privateMemory.attemptedSessionKeys.isEmpty())
            assertNull(privateMemory.nextCursorKey)
            // Duplicate preparation must not reopen the archive or reload a checkpoint.
            assertTrue(runtime.preparePageSelectedStartup(selected))
            assertEquals(if (selected == "AI_REPLY_RECEIVED_GREETINGS") 2 else 1, privateLoads + greetingLoads)
        }
    }

    @Test
    fun unregisteredGreetingsCannotStartAndPrivateMessagesRemainAvailable() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            receivedGreetingsWorkflowEnabled = true
            sessionRunEnabled = true
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = {},
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        assertFalse(runtime.preparePageSelectedStartup(ReceivedGreetingsTaskController.TASK_ID))
        assertFalse(runtime.isReceivedGreetingsRecoveryPending())
        assertTrue(runtime.preparePageSelectedStartup("AI_REPLY_PRIVATE_MESSAGES"))
    }

    @Test
    fun revokedGreetingsLeaseDoesNotPreventFreshReadAndSchedulesRecoveryWithoutGesture() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            receivedGreetingsCheckpointFingerprint = "greetings-current-window"
            receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
            page = page.copy(pageKind = ChatPageKind.NON_CHAT, scannedNodeCount = 40)
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port, chatMessagePort = port, chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = NoOpGestureApi, targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true }, onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L,
            taskCoordinator = tasks, currentRunGeneration = { 5L },
        )
        assertTrue(runtime.preparePageSelectedStartup("AI_REPLY_RECEIVED_GREETINGS"))
        val flow = AiReplyObservationRuntime::class.java.getDeclaredField("receivedGreetingsTaskFlow")
            .apply { isAccessible = true }.get(runtime) as ReceivedGreetingsTaskFlowController
        assertTrue(flow.claimOwnership("test fixture: establish received-greetings lease before revocation"))
        flow.markStarted()
        assertTrue(flow.releaseOwnership("temporary lease loss"))
        val readsBefore = port.fullInspections
        val stepsBefore = port.receivedGreetingsIdleSteps
        runtime.requestPageRouteObservation()
        scheduler.runNextWithDelay(300L)
        assertTrue(port.fullInspections > readsBefore)
        assertEquals(stepsBefore, port.receivedGreetingsIdleSteps)
        assertNull(tasks.currentLease())
        assertTrue(logs.any { it.contains("LEASE_LOST_READ_ONLY") })
        assertTrue(scheduler.hasPendingDelay(500L))
    }

    @Test
    fun receivedGreetingsRestoredCheckpointRequiresSharedProofAndAdapterConfirmation() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
            receivedGreetingsCheckpointFingerprint = "greetings-current-window"
            receivedGreetingsRecoverySyncAccepted = true
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "NewSayHiSessionListActivity",
                pageKind = ChatPageKind.NON_CHAT,
                scannedNodeCount = 40,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = false,
                messageListTarget = null,
                inputFieldTarget = null
            )
        }
        val checkpoint = MomoSayHiTraversalCheckpointRecord(
            processedRowKeys = setOf("hashed-row"),
            processedContactIdHashes = setOf("hashed-contact"),
            deferredRows = emptyMap(),
            deferredReturnToTopActive = false,
            deferredReplayStarted = false
        )
        val repository = object : MomoSayHiTraversalCheckpointRepository {
            override fun load(nowEpochMs: Long): MomoSayHiTraversalCheckpointRecord? = checkpoint
            override fun save(checkpoint: MomoSayHiTraversalCheckpointRecord) = Unit
            override fun clear() = Unit
        }
        val ownership = TaskCoordinator(UiOperationOwnershipCoordinator())
        var pendingSend = false
        var retiredDrafts = 0
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = ownership,
            currentRunGeneration = { 12L },
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, repository),
            isSendConfirmationPending = { pendingSend },
            onDraftRuntimeReset = { retiredDrafts++; pendingSend = false }
        )
        assertTrue(runtime.preparePageSelectedStartup("AI_REPLY_RECEIVED_GREETINGS", resumeInterruptedRun = true))
        // The existing Momo adapter may report an unconfirmed page at the reconnect moment;
        // the new durable checkpoint path must still enter read-only verification.
        // An outstanding send may still exist while recovery samples are collected.
        // Do not retire that chat on the first sample, or grant a write route early.
        pendingSend = true
        val resetsBeforeProof = retiredDrafts
        scheduler.runNextWithDelay(0L)
        assertTrue(logs.any { it.contains("收到招呼通用检查点[VERIFYING]") })
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(0, port.receivedGreetingsIdleSteps)
        assertTrue(runtime.isReceivedGreetingsRecoveryPending())
        assertTrue(pendingSend)
        assertEquals(resetsBeforeProof, retiredDrafts)

        scheduler.runNextWithDelay(500L)
        scheduler.runNextWithDelay(0L)
        assertTrue(logs.any { it.contains("统一页面恢复[RECOVERY_VERIFIED]") })
        assertFalse(runtime.isReceivedGreetingsRecoveryPending())
        assertFalse(pendingSend)
        assertEquals(resetsBeforeProof + 1, retiredDrafts)
        assertTrue(logs.any { it.contains("OLD_CHAT_DRAFT_RETIRED") })
        assertEquals(1, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(1, port.receivedGreetingsIdleSteps)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", ownership.activeTaskId())
        assertEquals(setOf("hashed-row"), checkpoint.processedRowKeys)
    }

    @Test
    fun confirmedGreetingsArrivalEventCannotStarvePendingCheckpointVerification() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
            receivedGreetingsCheckpointFingerprint = "greetings-current-window"
            receivedGreetingsRecoverySyncAccepted = true
            manualGreetingsArrivalStatus = ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "NewSayHiSessionListActivity",
                pageKind = ChatPageKind.NON_CHAT,
                scannedNodeCount = 40,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = false,
                messageListTarget = null,
                inputFieldTarget = null,
                windowGeneration = 12L
            )
        }
        val checkpoint = MomoSayHiTraversalCheckpointRecord(
            processedRowKeys = setOf("hashed-row"),
            processedContactIdHashes = setOf("hashed-contact"),
            deferredRows = emptyMap(),
            deferredReturnToTopActive = false,
            deferredReplayStarted = false
        )
        val repository = object : MomoSayHiTraversalCheckpointRepository {
            override fun load(nowEpochMs: Long): MomoSayHiTraversalCheckpointRecord = checkpoint
            override fun save(checkpoint: MomoSayHiTraversalCheckpointRecord) = Unit
            override fun clear() = error("must retain the original checkpoint")
        }
        val ownership = TaskCoordinator(UiOperationOwnershipCoordinator())
        val logs = ArrayList<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = ownership,
            currentRunGeneration = { 12L },
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, repository),
        )
        assertTrue(runtime.preparePageSelectedStartup("AI_REPLY_RECEIVED_GREETINGS"))
        assertTrue(runtime.isReceivedGreetingsRecoveryPending())
        assertNull(ownership.currentLease())

        // A fresh event re-arms the ordinary arrival probe while the checkpoint is pending.
        // It must reach the recovery verifier rather than retry a rejected ordinary start.
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        scheduler.runNextWithDelay(300L)
        assertTrue(logs.any { it.contains("收到招呼通用检查点[VERIFYING]") })
        assertTrue(runtime.isReceivedGreetingsRecoveryPending())
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(0, port.receivedGreetingsIdleSteps)
        assertNull(ownership.currentLease())
        assertFalse(logs.any { it.contains("GREETING_LIST_ADMISSION_REJECTED") })

        scheduler.runNextWithDelay(500L)
        scheduler.runNextWithDelay(0L)
        assertTrue(logs.any { it.contains("统一页面恢复[RECOVERY_VERIFIED]") })
        assertFalse(runtime.isReceivedGreetingsRecoveryPending())
        assertEquals(1, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(1, port.receivedGreetingsIdleSteps)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", ownership.activeTaskId())
        assertTrue(logs.any { it.contains("GREETING_LIST_READY") && it.contains("source=RECOVERY_VERIFIED") })
        assertFalse(logs.any { it.contains("GREETING_LIST_ADMISSION_REJECTED") })
        assertEquals(setOf("hashed-row"), repository.load().processedRowKeys)
    }

    @Test
    fun processRestartWaitsForAndroidReadyBeforeTwoFreshCheckpointSnapshots() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        var androidStatus = TargetAppReadinessStatus.STARTING
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "MainActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480)
            )
        }
        val checkpoint = PrivateMessagesTraversalCheckpoint(
            attemptedSessionKeys = setOf("attempted-before-restart"),
            lockedUnreadSessionKeys = emptySet(),
            ambiguousSessionIdentityKeys = emptySet(),
            lastStableVisibleKeys = emptyList(),
            phase = SessionListTraversalPhase.POSITIONING_AT_BOTTOM.name,
            atTop = false,
            initialInboxPositionCheckCompleted = false,
            initialUnreadGateSwipeCompleted = false,
            lockedUnreadSetFinalized = false,
            normalInboxHadUnread = false,
            normalInboxUnreadStateUnknown = false
        )
        val repo = object : PrivateMessagesTraversalCheckpointRepository {
            override fun load(nowEpochMs: Long): PrivateMessagesTraversalCheckpoint = checkpoint
            override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) = Unit
            override fun clear() = Unit
        }
        val ownership = TaskCoordinator(UiOperationOwnershipCoordinator())
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            inspectAndroidRecoveryReadiness = { snapshot ->
                testAndroidRecoveryReadiness(snapshot).copy(status = androidStatus)
            },
            onLog = logs::add,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = ownership,
            currentRunGeneration = { 7L },
            privateMessagesCheckpointRepository = repo
        )
        startPrivateRunFixture(runtime)
        scheduler.runNextWithDelay(0L)
        assertTrue(logs.any { it.contains("ANDROID_READINESS_PENDING") && it.contains("STARTING") })
        assertFalse(logs.any { it.contains("RECOVERY_VERIFIED") })
        assertFalse(logs.any { it.contains("消息列表检查点恢复[CONTINUE]") })

        // Android only became READY after the first business observation; the first
        // eligible snapshot must start a NEW two-snapshot sequence.
        androidStatus = TargetAppReadinessStatus.READY
        scheduler.runNextWithDelay(500L)
        assertTrue(logs.any { it.contains("ANDROID_READINESS_CONFIRMED") })
        assertTrue(logs.any { it.contains("消息列表统一检查点[VERIFYING]") })
        assertFalse(logs.any { it.contains("RECOVERY_VERIFIED") })
        scheduler.runNextWithDelay(500L)
        scheduler.runNextWithDelay(0L)
        assertTrue(logs.any { it.contains("RECOVERY_EXECUTION_READY") })
        assertTrue(logs.any { it.contains("统一页面恢复[RECOVERY_VERIFIED]") })
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())
    }

    @Test
    fun serviceInterruptionSavesCurrentCheckpointOnceAndResetDoesNotDeleteIt() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply { sessionRunEnabled = true }
        val logs = ArrayList<String>()
        var saved: PrivateMessagesTraversalCheckpoint? = null
        var saveCount = 0
        val repo = object : PrivateMessagesTraversalCheckpointRepository {
            override fun load(nowEpochMs: Long): PrivateMessagesTraversalCheckpoint? = saved
            override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) {
                saved = checkpoint
                saveCount++
            }
            override fun clear() = Unit
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = TaskCoordinator(UiOperationOwnershipCoordinator()),
            currentRunGeneration = { 6L },
            privateMessagesCheckpointRepository = repo
        )
        startPrivateRunFixture(runtime)
        runtime.persistCheckpointBeforeServiceInterruption("SERVICE_INTERRUPTED")
        runtime.persistCheckpointBeforeServiceInterruption("SERVICE_DISCONNECTED")
        assertEquals(1, saveCount)
        assertTrue(logs.any { it.contains("SERVICE_BOUNDARY_CHECKPOINT_SAVED") })
        runtime.reset("无障碍服务中断")
        runtime.persistCheckpointBeforeServiceInterruption("SERVICE_DESTROYED")
        assertEquals(1, saveCount)
        assertTrue(saved != null)
    }


    @Test
    fun ordinaryPagePauseSavesProgressWithoutServiceRecoveryAndPreservesDurableRecord() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply { sessionRunEnabled = true }
        val logs = ArrayList<String>()
        var saved: PrivateMessagesTraversalCheckpoint? = null
        var saveCount = 0
        val repo = object : PrivateMessagesTraversalCheckpointRepository {
            override fun load(nowEpochMs: Long): PrivateMessagesTraversalCheckpoint? = saved
            override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) {
                saved = checkpoint
                saveCount++
            }
            override fun clear() = Unit
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = TaskCoordinator(UiOperationOwnershipCoordinator()),
            currentRunGeneration = { 6L },
            privateMessagesCheckpointRepository = repo
        )
        startPrivateRunFixture(runtime)
        runtime.persistTaskProgressBeforeExit("PAGE_SWITCH", serviceBoundary = false)
        assertEquals(1, saveCount)
        assertTrue(logs.any { it.contains("PAGE_PAUSE_CHECKPOINT_SAVED") })
        assertFalse(logs.any { it.contains("SERVICE_BOUNDARY_CHECKPOINT_SAVED") })
        runtime.reset("页面任务暂停", preservePendingRecovery = false)
        assertEquals(1, saveCount)
        assertTrue(saved != null)
    }

    @Test
    fun pagePauseRetiresRuntimeEvenWhenArchiveAndCleanupDiagnosticsFail() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply { sessionRunEnabled = true }
        val ownership = TaskCoordinator(UiOperationOwnershipCoordinator())
        val shared = PageObservationCoordinator(scheduler)
        var failDiagnostics = false
        var failedDiagnostics = 0
        var archiveAttempts = 0
        var saves = 0
        val archivePort = object : ChatSessionManagementPort by port {
            override fun finishSessionManagementAsync(
                expectedRunDirectory: String?,
                onComplete: (String?) -> Unit
            ) {
                archiveAttempts++
                assertEquals("test-run", expectedRunDirectory)
                onComplete(null)
            }
        }
        val checkpointRepo = object : PrivateMessagesTraversalCheckpointRepository {
            override fun load(nowEpochMs: Long): PrivateMessagesTraversalCheckpoint? = null
            override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) { saves++ }
            override fun clear() = Unit
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = shared,
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = archivePort,
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = { message ->
                if (failDiagnostics && (message.contains("CHECKPOINT_SAVED") ||
                        message.contains("运行时重置；原因=") ||
                        message.contains("ZIP 封装失败") ||
                        message.contains("异步封存失败") ||
                        message.contains("任务协调[RELEASED]"))) {
                    failedDiagnostics++
                    error("diagnostic sink unavailable")
                }
            },
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = ownership,
            currentRunGeneration = { 6L },
            privateMessagesCheckpointRepository = checkpointRepo
        )
        startPrivateRunFixture(runtime)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())
        assertTrue(scheduler.pendingCount() > 0)
        failDiagnostics = true
        runtime.persistTaskProgressBeforeExit("PAGE_SWITCH", serviceBoundary = false)
        runtime.reset("页面任务暂停", preservePendingRecovery = false)
        assertEquals(1, saves)
        assertEquals(1, archiveAttempts)
        assertEquals(1, scheduler.pendingCount())
        scheduler.runNext()
        assertTrue(failedDiagnostics >= 4)
        assertNull(ownership.currentLease())
        assertEquals(0, scheduler.pendingCount())

        // Repeating cleanup must not repackage the already retired archive.
        runtime.reset("重复清理", preservePendingRecovery = false)
        assertEquals(1, archiveAttempts)
        assertNull(ownership.currentLease())
        failDiagnostics = false
        startPrivateRunFixture(runtime)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())
    }

    private data class PreScrollPageRecoveryFixture(
        val scheduler: SharedRuntimeTestScheduler,
        val runtime: AiReplyObservationRuntime,
        val port: FakeChatPort,
        val listPage: ChatPageSnapshot,
        val logs: MutableList<String>,
        val ownership: TaskCoordinator,
        val checkpoint: () -> PrivateMessagesTraversalCheckpoint?,
        val dispatchedGestures: () -> Int
    )

    private fun preScrollPageRecoveryFixture(
        sendControlRecoveryPending: () -> Boolean = { false },
        greetingCheckpointRepository: MomoSayHiTraversalCheckpointRepository? = null,
        checkpointSaveAllowed: () -> Boolean = { true },
        foregroundQuietRemainingMs: () -> Long = { 0L }
    ): PreScrollPageRecoveryFixture {
        val scheduler = SharedRuntimeTestScheduler()
        val listPage = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(sessionCandidate(
                completeBoundaryEvidence = true, unreadStatus = ChatUnreadStatus.READ
            )),
            windowGeneration = 1L
        )
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            page = listPage
        }
        var saved: PrivateMessagesTraversalCheckpoint? = null
        val repository = object : PrivateMessagesTraversalCheckpointRepository {
            override fun load(nowEpochMs: Long): PrivateMessagesTraversalCheckpoint? = saved
            override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) {
                check(checkpointSaveAllowed()) { "injected checkpoint save failure" }
                saved = checkpoint
            }
            override fun clear() = Unit
        }
        val logs = mutableListOf<String>()
        val ownership = TaskCoordinator(UiOperationOwnershipCoordinator())
        var gestures = 0
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, greetingCheckpointRepository),
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest, callback: GestureExecutionListener
                ): GestureSubmission {
                    gestures++
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = ownership,
            currentRunGeneration = { 6L },
            privateMessagesCheckpointRepository = repository,
            isSendControlRecoveryPending = sendControlRecoveryPending,
            foregroundQuietRemainingMs = foregroundQuietRemainingMs
        )
        startPrivateRunFixture(runtime)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())
        return PreScrollPageRecoveryFixture(
            scheduler, runtime, port, listPage, logs, ownership, { saved }, { gestures }
        )
    }

    private fun invokePreScrollPageValidation(fixture: PreScrollPageRecoveryFixture) {
        val method = fixture.runtime.javaClass.getDeclaredMethod(
            "scrollSessionList", ChatPageSnapshot::class.java, Boolean::class.javaPrimitiveType!!
        ).apply { isAccessible = true }
        method.invoke(fixture.runtime, fixture.listPage, false)
    }

    private fun awaitPreScrollRecovery(fixture: PreScrollPageRecoveryFixture) {
        var steps = 0
        while (fixture.logs.none { it.contains("RECOVERY_EXECUTION_READY") } &&
            steps < 80 && fixture.scheduler.pendingCount() > 0
        ) {
            // A 0ms page read must run before the recurring 500ms+ recovery timer.
            fixture.scheduler.runNextShortestDelay()
            steps++
        }
        assertTrue(
            "Recovery not reached after $steps steps; pending=${fixture.scheduler.pendingCount()}; " +
                "recentLogs=${fixture.logs.takeLast(45)}",
            fixture.logs.any { it.contains("RECOVERY_EXECUTION_READY") }
        )
    }

    private fun desktopPage() = ChatPageSnapshot(
        packageName = "com.bbk.launcher2",
        activityClass = "com.bbk.launcher2.Launcher",
        pageKind = ChatPageKind.UNKNOWN,
        scannedNodeCount = 12,
        editableInputCount = 0,
        messageListCount = 0,
        sendActionCount = 0,
        messageRelatedViewIdCount = 0,
        hasChatTab = false,
        messageListTarget = null,
        inputFieldTarget = null
    )

    @Test
    fun p4RecoverablePrivatePauseUsesSharedCheckpointAndWaitsForFreshInboxProof() {
        val fixture = preScrollPageRecoveryFixture()
        fixture.port.page = desktopPage()
        invokePreScrollPageValidation(fixture)
        assertTrue(fixture.logs.any {
            it.contains("PAUSED_CHECKPOINT_SAVED") &&
                it.contains("MESSAGE_LIST_PRE_SCROLL_PAGE_IDENTITY_MISMATCH")
        })
        assertTrue(fixture.logs.any {
            it.contains("AI 私聊暂停分类[RETRYABLE]") &&
                it.contains("MESSAGE_LIST_PRE_SCROLL_PAGE_IDENTITY_MISMATCH")
        })
        assertTrue("Retryable pause must save the original traversal cursor", fixture.checkpoint() != null)
        assertEquals("No stale gesture can be submitted during a pause", 0, fixture.dispatchedGestures())
        fixture.port.page = fixture.listPage
        awaitPreScrollRecovery(fixture)
        assertTrue(fixture.logs.any { it.contains("RECOVERY_EXECUTION_READY") })
    }

    @Test
    fun p4UnassociatedViewportPreservesOriginalCheckpointBeforeSafeRescan() {
        val fixture = preScrollPageRecoveryFixture()
        cancelFixtureStartupObservation(fixture)
        val executor = privateVisitOwner(fixture.runtime)
        executor.initialInboxPositionCheckCompleted = true
        executor.initialUnreadGateSwipeCompleted = true
        executor.lockedUnreadSetFinalized = true
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.attemptedSessionKeys += "previously-processed"
        executor.lockedUnreadSessionKeys += "retained-pending"
        executor.recordVerifiedViewport(fixture.listPage)
        val oldKeys = executor.visibleSessionKeys(fixture.listPage)
        val fresh = fixture.listPage.copy(chatListCandidates = listOf(
            sessionCandidate(nameText = "Completely different viewport", completeBoundaryEvidence = true)
        ))
        fixture.port.page = fresh
        val handle = fixture.runtime.javaClass.getDeclaredMethod("handleSessionListPage", ChatPageSnapshot::class.java)
            .apply { isAccessible = true }
        handle.invoke(fixture.runtime, fresh)
        assertTrue(fixture.logs.any { it.contains("PAUSED_CHECKPOINT_SAVED") && it.contains("PRIVATE_LIST_POSITION_UNVERIFIED") })
        assertEquals(0, fixture.dispatchedGestures())
        val saved = requireNotNull(fixture.checkpoint())
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP.name, saved.phase)
        assertTrue(saved.lockedUnreadSetFinalized)
        assertEquals(setOf("previously-processed"), saved.attemptedSessionKeys)
        assertEquals(setOf("retained-pending"), saved.lockedUnreadSessionKeys)
        assertEquals(oldKeys, saved.lastStableVisibleKeys)
        awaitPreScrollRecovery(fixture)
        assertTrue(fixture.logs.any { it.contains("SAFE_RESCAN_REQUIRED") })
        val positioning = requireNotNull(fixture.checkpoint())
        assertTrue(positioning.scanContinuityRecoveryPending)
        assertEquals(SessionListTraversalPhase.POSITIONING_AT_BOTTOM.name, positioning.phase)
        assertEquals(oldKeys, positioning.lastStableVisibleKeys)
        assertEquals(setOf("previously-processed"), positioning.attemptedSessionKeys)
        assertTrue("Original pending work survives positioning", "retained-pending" in positioning.lockedUnreadSessionKeys)
    }

    @Test
    fun l07dRestoredReadBoundaryWaitsWithoutAnotherDownwardSearch() {
        val fixture = preScrollPageRecoveryFixture()
        cancelFixtureStartupObservation(fixture)
        val executor = privateVisitOwner(fixture.runtime)
        executor.initialInboxPositionCheckCompleted = true
        executor.initialUnreadGateSwipeCompleted = true
        executor.lockedUnreadSetFinalized = true
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.attemptedSessionKeys += "processed"
        executor.lockedUnreadSessionKeys += "offscreen-pending"
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = executor.checkpointRunGeneration, sendConfirmationId = "receipt", observedVisit = true, currentSessionKey = null)
        executor.beginScanContinuityRecovery()
        val handle = fixture.runtime.javaClass.getDeclaredMethod(
            "handleSessionListPage", ChatPageSnapshot::class.java
        ).apply { isAccessible = true }
        handle.invoke(fixture.runtime, fixture.listPage)
        assertTrue(fixture.logs.any { it.contains("UNREAD_BOUNDARY_CANDIDATE") })
        assertTrue(requireNotNull(fixture.checkpoint()).scanContinuityRecoveryPending)
        assertEquals(0, fixture.dispatchedGestures())
        handle.invoke(fixture.runtime, fixture.listPage)
        val saved = requireNotNull(fixture.checkpoint())
        assertFalse(saved.scanContinuityRecoveryPending)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP.name, saved.phase)
        assertEquals(setOf("processed"), saved.attemptedSessionKeys)
        assertEquals(setOf("offscreen-pending"), saved.lockedUnreadSessionKeys)
        assertEquals("receipt", saved.lastSuccessfulTaskId)
        assertTrue(fixture.logs.any { it.contains("SAFE_READ_ORIGIN_VERIFIED") })
        assertFalse(fixture.logs.any { it.contains("UNREAD_LOCKING") })
    }

    @Test
    fun l07dNamedPendingRowYieldsWithoutClaimingExhaustion() {
        val fixture = preScrollPageRecoveryFixture()
        cancelFixtureStartupObservation(fixture)
        fixture.port.receivedGreetingsWorkflowEnabled = true
        val executor = privateVisitOwner(fixture.runtime)
        val damaged = sessionCandidate(0, "Incomplete A", completeBoundaryEvidence = true, previewBoundsValid = false)
        val healthy = sessionCandidate(1, "Healthy B", ChatUnreadStatus.READ, true)
        val mixed = fixture.listPage.copy(chatListCandidates = listOf(damaged, healthy))
        fixture.port.page = mixed
        executor.initialInboxPositionCheckCompleted = true
        executor.initialUnreadGateSwipeCompleted = true
        executor.lockedUnreadSetFinalized = true
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.atTop = true
        assertTrue(executor.observeIncompleteUnreadEvidence(mixed))
        val pending = executor.unresolvedIncompleteUnreadKeys.toSet()
        val continueList = fixture.runtime.javaClass.getDeclaredMethod(
            "continueSessionListWithoutCandidate", ChatPageSnapshot::class.java
        ).apply { isAccessible = true }
        continueList.invoke(fixture.runtime, mixed)
        assertTrue(fixture.logs.any { it.contains("handoff=DEFERRED_WORK") })
        assertFalse(fixture.logs.any { it.contains("handoff=TRAVERSAL_EXHAUSTED") })
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
        assertEquals(pending, requireNotNull(fixture.checkpoint()).unresolvedIncompleteUnreadKeys)
        assertTrue(requireNotNull(fixture.checkpoint()).attemptedSessionKeys.isEmpty())
    }

    @Test
    fun p7IncompleteUnreadRowCheckpointsAndBlocksGesturesWithoutPermanentIdentityBlacklist() {
        val fixture = preScrollPageRecoveryFixture()
        // Full-size visible private row, but it lacks a readable identity; a confirmed
        // UNREAD badge alone must not turn it into an eligible, completed or ignored row.
        val incomplete = sessionCandidate(nameText = "", completeBoundaryEvidence = true)
        val altered = fixture.listPage.copy(chatListCandidates = listOf(incomplete))
        val handle = fixture.runtime.javaClass.getDeclaredMethod(
            "handleSessionListPage", ChatPageSnapshot::class.java
        ).apply { isAccessible = true }
        handle.invoke(fixture.runtime, altered)

        assertTrue(fixture.logs.any { it.contains("INCOMPLETE_UNREAD_RETRYABLE") })
        val rowDecision = fixture.logs.filter { it.contains("INCOMPLETE_UNREAD_RETRYABLE") ||
            it.contains("LIST_EVIDENCE_INSUFFICIENT") }
        assertEquals(1, rowDecision.size)
        assertTrue(rowDecision.single().contains("scope=LIST_EVIDENCE_INSUFFICIENT"))
        assertTrue(fixture.logs.any { it.contains("PRIVATE_INCOMPLETE_UNREAD_ROW") &&
            it.contains("PAUSED_CHECKPOINT_SAVED") })
        assertEquals(0, fixture.dispatchedGestures())
        val saved = requireNotNull(fixture.checkpoint())
        assertTrue(saved.unresolvedIncompleteUnreadKeys.isNotEmpty())
        assertTrue(saved.ambiguousSessionIdentityKeys.isEmpty())
        assertTrue(saved.attemptedSessionKeys.isEmpty())
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
    }

    @Test
    fun p0MixedListRetainsNamedAnomalyAndAllowsExistingStartupScroll() {
        val fixture = preScrollPageRecoveryFixture()
        val damaged = sessionCandidate(0, "Incomplete A", completeBoundaryEvidence = true,
            previewBoundsValid = false)
        val healthy = sessionCandidate(1, "Healthy B", completeBoundaryEvidence = true)
        val mixed = fixture.listPage.copy(chatListCandidates = listOf(damaged, healthy))
        fixture.port.page = mixed
        val handle = fixture.runtime.javaClass.getDeclaredMethod(
            "handleSessionListPage", ChatPageSnapshot::class.java
        ).apply { isAccessible = true }
        handle.invoke(fixture.runtime, mixed)

        assertTrue(fixture.logs.any { it.contains("ROW_SCOPED_BLOCK") })
        val rowDecision = fixture.logs.filter { it.contains("INCOMPLETE_UNREAD_RETRYABLE") ||
            it.contains("ROW_SCOPED_BLOCK") }
        assertEquals(1, rowDecision.size)
        assertTrue(rowDecision.single().contains("scope=ROW_SCOPED_BLOCK"))
        assertTrue(rowDecision.single().contains("unresolved=1"))
        assertFalse(fixture.logs.any { it.contains("PAUSED_CHECKPOINT_SAVED") &&
            it.contains("PRIVATE_INCOMPLETE_UNREAD_ROW") })
        assertEquals(1, fixture.dispatchedGestures())
        val saved = requireNotNull(fixture.checkpoint())
        assertEquals(1, saved.unresolvedIncompleteUnreadKeys.size)
        assertTrue(saved.attemptedSessionKeys.isEmpty())
        assertTrue(saved.ambiguousSessionIdentityKeys.isEmpty())
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
    }

    @Test
    fun p0PendingNamedAnomalyCannotCompletePrivateScanOrHandoff() {
        val fixture = preScrollPageRecoveryFixture()
        val executor = privateVisitOwner(fixture.runtime)
        val damaged = sessionCandidate(0, "Incomplete A", completeBoundaryEvidence = true,
            previewBoundsValid = false)
        executor.initialUnreadGateSwipeCompleted = true
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.atTop = true
        assertTrue(executor.observeIncompleteUnreadEvidence(
            fixture.listPage.copy(chatListCandidates = listOf(damaged))
        ))
        val handoff = fixture.runtime.javaClass.getDeclaredMethod(
            "requestGreetingsAfterPrivateTraversal", String::class.java, ChatPageSnapshot::class.java
        ).apply { isAccessible = true }
        handoff.invoke(fixture.runtime, "P0_PENDING_INCOMPLETE", fixture.listPage)

        assertTrue(fixture.logs.any { it.contains("HANDOFF_BLOCKED") })
        assertFalse(fixture.logs.any { it.contains("PAUSED_CHECKPOINT_SAVED") })
        assertTrue(requireNotNull(fixture.checkpoint()).unresolvedIncompleteUnreadKeys.isNotEmpty())
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
        assertEquals(0, fixture.dispatchedGestures())
    }

    @Test
    fun p5TopWithUnvisitedUnreadCannotHandoffAndKeepsOriginalRound() {
        val fixture = preScrollPageRecoveryFixture()
        cancelFixtureStartupObservation(fixture)
        val executor = privateVisitOwner(fixture.runtime)
        executor.initialInboxPositionCheckCompleted = true
        executor.initialUnreadGateSwipeCompleted = true
        executor.lockedUnreadSetFinalized = true
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.atTop = true
        executor.attemptedSessionKeys += "processed"
        executor.lockedUnreadSessionKeys += setOf("processed", "offscreen-pending")
        val handoff = fixture.runtime.javaClass.getDeclaredMethod(
            "requestGreetingsAfterPrivateTraversal", String::class.java, ChatPageSnapshot::class.java
        ).apply { isAccessible = true }
        handoff.invoke(fixture.runtime, "P5_PENDING_UNREAD", fixture.listPage)
        assertTrue(fixture.logs.any { it.contains("HANDOFF_BLOCKED") && it.contains("pendingUnread=1") })
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
        assertEquals(0, fixture.dispatchedGestures())
        val saved = requireNotNull(fixture.checkpoint())
        assertTrue(saved.lockedUnreadSetFinalized)
        assertEquals(setOf("processed", "offscreen-pending"), saved.lockedUnreadSessionKeys)
        assertEquals(setOf("processed"), saved.attemptedSessionKeys)
    }

    private fun invokeSafeSessionBoundaryHandoff(
        fixture: PreScrollPageRecoveryFixture,
        snapshot: ChatPageSnapshot = fixture.listPage
    ) {
        val handoffType = AiReplyTaskYieldReason::class.java
        val handoff = handoffType.enumConstants.single { (it as Enum<*>).name == "SAFE_SESSION_BOUNDARY" }
        val method = fixture.runtime.javaClass.getDeclaredMethod(
            "startReceivedGreetingsTask", String::class.java, ChatPageSnapshot::class.java, handoffType
        ).apply { isAccessible = true }
        method.invoke(fixture.runtime, "L01_SAFE_SESSION_BOUNDARY", snapshot, handoff)
    }

    @Test
    fun l01SafeHandoffPreservesIncompleteTraversalWithoutClaimingExhaustion() {
        val fixture = preScrollPageRecoveryFixture()
        cancelFixtureStartupObservation(fixture)
        fixture.port.receivedGreetingsWorkflowEnabled = true
        val executor = privateVisitOwner(fixture.runtime)
        executor.phase = SessionListTraversalPhase.POSITIONING_AT_BOTTOM
        executor.atTop = false
        executor.lockedUnreadSetFinalized = false
        executor.lockedUnreadSessionKeys += "offscreen-pending"
        executor.attemptedSessionKeys += "processed"
        executor.unresolvedUnknownUnreadKeys += "unknown-row"
        val damaged = sessionCandidate(0, "Incomplete A", completeBoundaryEvidence = true, previewBoundsValid = false)
        assertTrue(executor.observeIncompleteUnreadEvidence(
            fixture.listPage.copy(chatListCandidates = listOf(damaged))
        ))

        invokeSafeSessionBoundaryHandoff(fixture)

        val saved = requireNotNull(fixture.checkpoint())
        assertEquals(SessionListTraversalPhase.POSITIONING_AT_BOTTOM.name, saved.phase)
        assertFalse(saved.lockedUnreadSetFinalized)
        assertEquals(setOf("offscreen-pending"), saved.lockedUnreadSessionKeys)
        assertEquals(setOf("processed"), saved.attemptedSessionKeys)
        assertTrue("unknown-row" in saved.unresolvedUnknownUnreadKeys)
        assertTrue(saved.unresolvedIncompleteUnreadKeys.isNotEmpty())
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
        assertEquals(1, fixture.port.receivedGreetingsNavigationTaskStarts)
        assertTrue(fixture.logs.any { it.contains("handoff=SAFE_SESSION_BOUNDARY") })
        assertFalse(fixture.logs.any { it.contains("AI Reply 低频待机") })
    }

    @Test
    fun l01SafeHandoffRejectsUnknownSourceWithoutTransferringLease() {
        val fixture = preScrollPageRecoveryFixture()
        cancelFixtureStartupObservation(fixture)
        fixture.port.receivedGreetingsWorkflowEnabled = true
        invokeSafeSessionBoundaryHandoff(fixture, fixture.listPage.copy(pageKind = ChatPageKind.UNKNOWN))
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
        assertEquals(0, fixture.port.receivedGreetingsNavigationTaskStarts)
        assertEquals(0, fixture.dispatchedGestures())
        assertTrue(fixture.logs.any { it.contains("PRIVATE_SOURCE_UNVERIFIED") })
    }

    @Test
    fun l01SafeHandoffRejectsUnfinishedScrollWithoutTransferringLease() {
        val fixture = preScrollPageRecoveryFixture()
        cancelFixtureStartupObservation(fixture)
        fixture.port.receivedGreetingsWorkflowEnabled = true
        val executor = privateVisitOwner(fixture.runtime)
        executor.pendingScrollBaseline = listOf("pending-scroll")
        invokeSafeSessionBoundaryHandoff(fixture)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
        assertEquals(0, fixture.port.receivedGreetingsNavigationTaskStarts)
        assertEquals(0, fixture.dispatchedGestures())
        assertTrue(fixture.logs.any { it.contains("HANDOFF_BLOCKED") })
    }

    @Test
    fun pairedQuotaPrivateTwoVerifiedReceiptsYieldWithoutTraversalExhaustion() {
        val fixture = preScrollPageRecoveryFixture()
        cancelFixtureStartupObservation(fixture)
        fixture.port.receivedGreetingsWorkflowEnabled = true
        val pairedOwner = fixture.runtime.javaClass.getDeclaredField("taskOwnership").apply { isAccessible = true }
            .get(fixture.runtime)
        val pending = pairedOwner.javaClass.getDeclaredField("pendingPrivateQuotaReceipt").apply { isAccessible = true }
        val ready = pairedOwner.javaClass.getDeclaredField("privateQuotaReturnReady").apply { isAccessible = true }
        val boundary = fixture.runtime.javaClass.getDeclaredMethod("handlePrivateQuotaBoundary", ChatPageSnapshot::class.java)
            .apply { isAccessible = true }
        pending.set(pairedOwner, "first")
        ready.setBoolean(pairedOwner, false)
        assertEquals(false, boundary.invoke(fixture.runtime, fixture.listPage))
        assertFalse(fixture.logs.any { it.contains("PAIRED_QUOTA[COUNT] task=PRIVATE") })
        ready.setBoolean(pairedOwner, true)
        assertEquals(false, boundary.invoke(fixture.runtime, fixture.listPage))
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
        pending.set(pairedOwner, "first")
        ready.setBoolean(pairedOwner, true)
        assertEquals(false, boundary.invoke(fixture.runtime, fixture.listPage))
        pending.set(pairedOwner, "second")
        ready.setBoolean(pairedOwner, true)
        assertEquals(true, boundary.invoke(fixture.runtime, fixture.listPage))
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
        assertEquals(1, fixture.port.receivedGreetingsNavigationTaskStarts)
        assertEquals(2, fixture.logs.count { it.contains("PAIRED_QUOTA[COUNT] task=PRIVATE") })
    }

    private fun pairedOwner(fixture: PreScrollPageRecoveryFixture): AiReplyTaskOwnership =
        fixture.runtime.javaClass.getDeclaredField("taskOwnership").apply { isAccessible = true }
            .get(fixture.runtime) as AiReplyTaskOwnership

    private fun privateQuotaBoundary(fixture: PreScrollPageRecoveryFixture): Boolean =
        fixture.runtime.javaClass.getDeclaredMethod("handlePrivateQuotaBoundary", ChatPageSnapshot::class.java)
            .apply { isAccessible = true }.invoke(fixture.runtime, fixture.listPage) as Boolean

    @Test
    fun l10cDistinctParticipantsAndReceiptReplayAreIndependentAcrossSlices() {
        val quota = AiReplyTaskSliceQuota()
        assertTrue(quota.record("send-a", "contact-a"))
        assertFalse(quota.record("send-a", "contact-b"))
        assertFalse(quota.record("another-send-a", "contact-a"))
        assertEquals(1, quota.completed)
        assertTrue(quota.record("send-b", "contact-b"))
        assertTrue(quota.reached)
        assertFalse(quota.record("late-receipt", "contact-c"))
        assertEquals(2, quota.completed)
        quota.finishSlice()
        assertFalse(quota.record("send-a", "contact-a"))
        assertFalse(quota.record("another-send-a", "contact-a"))
        assertFalse(quota.record("late-receipt", "contact-c"))
        assertTrue(quota.record("fresh-send-a", "contact-a"))
        assertEquals(1, quota.completed)
        quota.resetRun()
        assertTrue(quota.record("send-a", "contact-a"))
        assertEquals(1, quota.completed)
    }

    @Test
    fun l10cReadyPrivateReceiptCannotBeOverwrittenAndCheckpointFailureKeepsQuota() {
        var allowSave = true
        val fixture = preScrollPageRecoveryFixture(checkpointSaveAllowed = { allowSave })
        cancelFixtureStartupObservation(fixture)
        fixture.port.receivedGreetingsWorkflowEnabled = true
        val owner = pairedOwner(fixture)
        owner.retainPrivateQuotaReceipt("a", "contact-a")
        owner.markPrivateQuotaReturnReady("wrong")
        assertFalse(privateQuotaBoundary(fixture))
        assertEquals(0, owner.privateSliceCompleted)
        owner.markPrivateQuotaReturnReady("a")
        owner.retainPrivateQuotaReceipt("a", "contact-a")
        owner.retainPrivateQuotaReceipt("unrelated", "contact-c")
        assertEquals("a", owner.pendingPrivateQuotaReceipt)
        assertTrue(owner.privateQuotaReturnReady)
        assertFalse(privateQuotaBoundary(fixture))
        assertEquals(1, owner.privateSliceCompleted)
        owner.retainPrivateQuotaReceipt("a-again", "contact-a")
        owner.markPrivateQuotaReturnReady("a-again")
        assertFalse(privateQuotaBoundary(fixture))
        assertEquals(1, owner.privateSliceCompleted)

        allowSave = false
        owner.retainPrivateQuotaReceipt("b", "contact-b")
        owner.markPrivateQuotaReturnReady("b")
        assertTrue(privateQuotaBoundary(fixture))
        assertEquals(2, owner.privateSliceCompleted)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
        assertEquals(0, fixture.port.receivedGreetingsNavigationTaskStarts)
        assertTrue(fixture.logs.any { it.contains("PRIVATE_CHECKPOINT_NOT_SAVED") })
        allowSave = true
        assertTrue(privateQuotaBoundary(fixture))
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
        assertEquals(0, owner.privateSliceCompleted)
        assertEquals(1, fixture.port.receivedGreetingsNavigationTaskStarts)
        assertEquals(2, fixture.logs.count { it.contains("PAIRED_QUOTA[COUNT] task=PRIVATE") })
    }

    @Test
    fun l10cSendControlRecoveryBlocksPrivateQuotaAndHandoffUntilResolved() {
        var pendingControl = true
        val fixture = preScrollPageRecoveryFixture(sendControlRecoveryPending = { pendingControl })
        cancelFixtureStartupObservation(fixture)
        fixture.port.receivedGreetingsWorkflowEnabled = true
        val owner = pairedOwner(fixture)
        assertTrue(owner.recordPrivateSliceReceipt("a"))
        owner.retainPrivateQuotaReceipt("b", "contact-b")
        owner.markPrivateQuotaReturnReady("b")
        assertTrue(privateQuotaBoundary(fixture))
        invokeSafeSessionBoundaryHandoff(fixture)
        assertEquals(1, owner.privateSliceCompleted)
        assertEquals("b", owner.pendingPrivateQuotaReceipt)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
        assertEquals(0, fixture.port.receivedGreetingsNavigationTaskStarts)
        pendingControl = false
        assertTrue(privateQuotaBoundary(fixture))
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
        assertEquals(0, owner.privateSliceCompleted)
        assertEquals(1, fixture.port.receivedGreetingsNavigationTaskStarts)
    }



    fun pairedQuotaGreetingsTwoVerifiedReceiptsReturnWithoutTraversalExhaustion() {
        val fixture = preScrollPageRecoveryFixture()
        cancelFixtureStartupObservation(fixture)
        val port = fixture.port
        val owner = pairedOwner(fixture)
        port.receivedGreetingsWorkflowEnabled = true
        port.provideMessageTabPositionEvidence = true
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
        port.pageAfterReceivedGreetingsReturn = fixture.listPage
        invokeSafeSessionBoundaryHandoff(fixture)
        port.page = fixture.listPage.copy(
            activityClass = "com.immomo.momo.newsayhi.NewSayHiListActivity",
            pageKind = ChatPageKind.NON_CHAT, hasChatTab = false, chatListCandidates = emptyList()
        )
        port.greetingVerifiedReturnReceipts = listOf("greeting-first")
        runUntil(fixture.scheduler, 40) { owner.greetingSliceCompleted >= 1 }
        assertTrue(fixture.logs.any { it.contains("PAIRED_QUOTA[COUNT] task=GREETINGS;completed=1/2") })
        assertEquals(1, owner.greetingSliceCompleted)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
        assertEquals(0, port.receivedGreetingsPriorityReturns)
        port.greetingVerifiedReturnReceipts = listOf("greeting-first", "greeting-second")
        runUntilLog(fixture.scheduler, fixture.logs, "PAIRED_QUOTA[YIELD] task=GREETINGS")
        assertEquals(2, owner.greetingSliceCompleted)
        assertEquals(ReceivedGreetingsTraversalStatus.SCANNING, port.receivedGreetingsTraversalStatusValue)
        assertEquals(2, fixture.logs.count { it.contains("PAIRED_QUOTA[COUNT] task=GREETINGS") })
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
        // Stop on the first inbox proof OR an impermissible early completion.
        // The adapter may acknowledge immediately; that must not replace sample two.
        val attemptsBeforeInboxProof = port.greetingReturnConfirmationAttempts
        runUntil(fixture.scheduler, 40) {
            fixture.logs.any { it.contains("跨任务交接[INBOX_VERIFYING]") } ||
                port.greetingReturnConfirmationAttempts > attemptsBeforeInboxProof ||
                fixture.ownership.activeTaskId() != "AI_REPLY_RECEIVED_GREETINGS"
        }
        assertEquals("First inbox sample must retain the greetings lease",
            "AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
        assertEquals("First inbox sample cannot authorize adapter return confirmation",
            attemptsBeforeInboxProof, port.greetingReturnConfirmationAttempts)
        assertEquals(0, port.receivedGreetingsConfirmedReturns)
        assertEquals(2, owner.greetingSliceCompleted)
        runUntil(fixture.scheduler, 40) { fixture.ownership.activeTaskId() == "AI_REPLY_PRIVATE_MESSAGES" }
        assertTrue(fixture.logs.any { it.contains("跨任务交接[PRIVATE_LEASE_TRANSFERRED]") })
        assertEquals(0, owner.greetingSliceCompleted)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
        assertEquals(1, port.receivedGreetingsPriorityReturns)
        assertEquals(1, port.receivedGreetingsConfirmedReturns)
        assertTrue(port.lastGreetingsReturnPreservedTraversal)
        assertFalse(fixture.logs.any { it.contains("AI Reply 低频待机") })
    }

    @Test
    fun l06FailedPrivateCheckpointSaveDoesNotTransferLeaseAndCanRetry() {
        var allowSave = true
        val fixture = preScrollPageRecoveryFixture(checkpointSaveAllowed = { allowSave })
        cancelFixtureStartupObservation(fixture)
        fixture.port.receivedGreetingsWorkflowEnabled = true
        val executor = privateVisitOwner(fixture.runtime)
        executor.lockedUnreadSessionKeys += "pending"
        executor.attemptedSessionKeys += "done"
        allowSave = false
        invokeSafeSessionBoundaryHandoff(fixture)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
        assertEquals(0, fixture.port.receivedGreetingsNavigationTaskStarts)
        assertEquals(0, fixture.dispatchedGestures())
        assertTrue(fixture.logs.any { it.contains("PRIVATE_CHECKPOINT_NOT_SAVED") })
        allowSave = true
        invokeSafeSessionBoundaryHandoff(fixture)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
        assertEquals(1, fixture.port.receivedGreetingsNavigationTaskStarts)
        assertEquals(setOf("pending"), requireNotNull(fixture.checkpoint()).lockedUnreadSessionKeys)
        assertEquals(setOf("done"), requireNotNull(fixture.checkpoint()).attemptedSessionKeys)
    }

    private fun assertGreetingReturnStillBlocked(fixture: PreScrollPageRecoveryFixture) {
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
        assertEquals(0, fixture.port.receivedGreetingsConfirmedReturns)
        assertEquals(0, fixture.dispatchedGestures())
    }

    @Test
    fun l06SafeBoundaryRoundTripPreservesPrivateCursorAndWaitsForAdapterAcknowledgement() {
        val fixture = preScrollPageRecoveryFixture()
        cancelFixtureStartupObservation(fixture)
        val port = fixture.port
        port.receivedGreetingsWorkflowEnabled = true
        port.provideMessageTabPositionEvidence = true
        port.pageAfterReceivedGreetingsReturn = fixture.listPage
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
        val executor = privateVisitOwner(fixture.runtime)
        executor.lockedUnreadSessionKeys += "offscreen-pending"
        executor.attemptedSessionKeys += "done"
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = executor.checkpointRunGeneration, sendConfirmationId = executor.checkpointLastSuccessfulTaskId, observedVisit = false, currentSessionKey = "offscreen-pending")
        invokeSafeSessionBoundaryHandoff(fixture)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
        val flow = fixture.runtime.javaClass.getDeclaredField("receivedGreetingsTaskFlow")
            .apply { isAccessible = true }.get(fixture.runtime) as ReceivedGreetingsTaskFlowController
        port.page = fixture.listPage.copy(
            activityClass = "com.immomo.momo.newsayhi.NewSayHiListActivity",
            pageKind = ChatPageKind.NON_CHAT, hasChatTab = false, chatListCandidates = emptyList()
        )
        // The quota is intentionally not installed: inject only the safe yield intent.
        assertTrue(flow.requestSafeHandoffReturn())
        port.greetingReturnConfirmationAccepted = false
        runUntil(fixture.scheduler, 40) { port.receivedGreetingsPriorityReturns > 0 }
        assertTrue(fixture.logs.any { it.contains("收到的招呼任务[BACK_SUBMITTED]") })
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
        assertEquals(1, port.receivedGreetingsPriorityReturns)
        runUntilLog(fixture.scheduler, fixture.logs, "跨任务交接[INBOX_VERIFYING]")
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
        runUntil(fixture.scheduler, 40) { port.greetingReturnConfirmationAttempts > 0 }
        assertGreetingReturnStillBlocked(fixture)

        port.greetingReturnConfirmationAccepted = true
        runUntil(fixture.scheduler, 40) { fixture.ownership.activeTaskId() == "AI_REPLY_PRIVATE_MESSAGES" }
        assertTrue(fixture.logs.any { it.contains("跨任务交接[PRIVATE_LEASE_TRANSFERRED]") })
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
        assertEquals(1, port.receivedGreetingsPriorityReturns)
        assertEquals(1, port.receivedGreetingsConfirmedReturns)
        assertTrue(port.lastGreetingsReturnPreservedTraversal)
        assertEquals(setOf("offscreen-pending"), executor.lockedUnreadSessionKeys)
        assertEquals(setOf("done"), executor.attemptedSessionKeys)
        assertEquals("offscreen-pending", executor.checkpointNextCursorKey)
        assertFalse(fixture.logs.any { it.contains("自主轮询[ROUND_STATE_REBUILT]") })
        assertFalse(fixture.logs.any { it.contains("AI Reply 低频待机") })
    }

    @Test
    fun l09SearchObservationHoldKeepsGreetingLeaseAndOriginalPrivateCursorUntilVerifiedReturn() {
        val fixture = preScrollPageRecoveryFixture()
        cancelFixtureStartupObservation(fixture)
        val port = fixture.port
        port.receivedGreetingsWorkflowEnabled = true
        port.provideMessageTabPositionEvidence = true
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.NAVIGATING
        port.receivedGreetingsIdleStepAccepted = false
        port.pageAfterReceivedGreetingsReturn = fixture.listPage
        val executor = privateVisitOwner(fixture.runtime)
        executor.lockedUnreadSessionKeys += "offscreen-pending"
        executor.attemptedSessionKeys += "done"
        executor.prepareConfirmedSendReturnCheckpoint(runGeneration = executor.checkpointRunGeneration, sendConfirmationId = executor.checkpointLastSuccessfulTaskId, observedVisit = false, currentSessionKey = "offscreen-pending")
        invokeSafeSessionBoundaryHandoff(fixture)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
        assertEquals(1, port.receivedGreetingsNavigationTaskStarts)
        assertEquals(1, port.receivedGreetingsIdleSteps)
        assertEquals("offscreen-pending", requireNotNull(fixture.checkpoint()).nextCursorKey)
        assertEquals(0, fixture.dispatchedGestures())
        assertEquals(0, port.receivedGreetingsPriorityReturns)
        assertTrue(fixture.logs.any { it.contains("收到的招呼自动恢复[RETRY]") })
        assertTrue(fixture.scheduler.hasPendingDelay(
            com.freedom.features.recovery.RecoveryScheduler.readOnlyRetryDelayMs(1)))

        // Adapter reports a fresh observation recovered the original navigation.
        port.receivedGreetingsIdleStepAccepted = true
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
        port.page = fixture.listPage.copy(
            activityClass = "com.immomo.momo.newsayhi.NewSayHiListActivity",
            pageKind = ChatPageKind.NON_CHAT, hasChatTab = false, chatListCandidates = emptyList()
        )
        val flow = fixture.runtime.javaClass.getDeclaredField("receivedGreetingsTaskFlow")
            .apply { isAccessible = true }.get(fixture.runtime) as ReceivedGreetingsTaskFlowController
        assertTrue(flow.requestSafeHandoffReturn())
        port.greetingReturnConfirmationAccepted = false
        runUntil(fixture.scheduler, 40) { port.greetingReturnConfirmationAttempts > 0 }
        assertGreetingReturnStillBlocked(fixture)
        port.greetingReturnConfirmationAccepted = true
        runUntil(fixture.scheduler, 40) { fixture.ownership.activeTaskId() == "AI_REPLY_PRIVATE_MESSAGES" }
        assertTrue(fixture.logs.any { it.contains("跨任务交接[PRIVATE_LEASE_TRANSFERRED]") })
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
        assertEquals(1, port.receivedGreetingsNavigationTaskStarts)
        assertEquals(1, port.receivedGreetingsPriorityReturns)
        assertEquals(1, port.receivedGreetingsConfirmedReturns)
        assertTrue(port.lastGreetingsReturnPreservedTraversal)
        assertEquals(setOf("offscreen-pending"), executor.lockedUnreadSessionKeys)
        assertEquals(setOf("done"), executor.attemptedSessionKeys)
        assertEquals("offscreen-pending", executor.checkpointNextCursorKey)
        assertFalse(fixture.logs.any { it.contains("自主轮询[ROUND_STATE_REBUILT]") })
    }

    @Test
    fun l09bEntryRetryRetainsAdmittedSourceAcrossUnknownAndFailedTap() {
        val fixture = preScrollPageRecoveryFixture()
        cancelFixtureStartupObservation(fixture)
        val port = fixture.port
        port.receivedGreetingsWorkflowEnabled = true
        port.provideMessageTabPositionEvidence = true
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.UNKNOWN
        port.receivedGreetingsIdleStepAccepted = false
        port.entryNavigationPending = true
        invokeSafeSessionBoundaryHandoff(fixture)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
        val owner = pageObservationOwner(fixture.runtime)
        owner.lastPageInspection = fixture.listPage.copy(pageKind = ChatPageKind.UNKNOWN)
        repeat(3) {
            assertTrue(fixture.runtime.isVerifiedGreetingsNavigationPending())
            assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
            assertEquals(0, port.receivedGreetingsPriorityReturns)
            assertEquals(0, fixture.dispatchedGestures())
        }
        // Only the entry phase protects this shared source; a different route must not
        // borrow the earlier admission after entry navigation is retired.
        port.entryNavigationPending = false
        assertFalse(fixture.runtime.isVerifiedGreetingsNavigationPending())
    }

    @Test
    fun p1RelocationTimerIsIntentOnlyAndReusesExistingScrollAfterFreshProof() {
        val fixture = preScrollPageRecoveryFixture()
        // The startup observation and the relocation timer both use 500ms. Isolate
        // the manually constructed top-of-list state from the fixture's startup probe.
        cancelFixtureStartupObservation(fixture)
        val executor = privateVisitOwner(fixture.runtime)
        val damaged = sessionCandidate(0, "Incomplete A", completeBoundaryEvidence = true,
            previewBoundsValid = false)
        val healthy = sessionCandidate(1, "Healthy B", ChatUnreadStatus.READ, true)
        val mixed = fixture.listPage.copy(chatListCandidates = listOf(damaged, healthy))
        fixture.port.page = mixed
        executor.initialInboxPositionCheckCompleted = true
        executor.initialUnreadGateSwipeCompleted = true
        executor.lockedUnreadSetFinalized = true
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.atTop = true
        assertTrue(executor.observeIncompleteUnreadEvidence(mixed))

        val continueList = fixture.runtime.javaClass.getDeclaredMethod(
            "continueSessionListWithoutCandidate", ChatPageSnapshot::class.java
        ).apply { isAccessible = true }
        continueList.invoke(fixture.runtime, mixed)
        continueList.invoke(fixture.runtime, mixed)
        assertEquals(1, fixture.logs.count { it.contains("RELOCATION_WAIT") })
        assertEquals(0, fixture.dispatchedGestures())
        val delay = com.freedom.features.recovery.RecoveryScheduler.readOnlyRetryDelayMs(1)
        fixture.scheduler.runNextWithDelay(delay)
        assertEquals("Timer alone cannot dispatch a gesture", 0, fixture.dispatchedGestures())
        assertFalse(fixture.logs.any { it.contains("RELOCATION_STARTED") })

        // Simulate the subsequent confirmed fresh list observation with no candidate.
        continueList.invoke(fixture.runtime, mixed)
        assertTrue(fixture.logs.any { it.contains("RELOCATION_STARTED") })
        assertEquals(1, fixture.dispatchedGestures())
        val saved = requireNotNull(fixture.checkpoint())
        assertTrue(saved.fullListPollingRoundRequired)
        assertTrue(saved.unresolvedIncompleteUnreadKeys.isNotEmpty())
        assertTrue(saved.attemptedSessionKeys.isEmpty())
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
    }

    private fun privateVisitOwner(runtime: AiReplyObservationRuntime): PrivateMessagesTraversalTaskExecutor =
        runtime.javaClass.getDeclaredField("privateMessagesTraversalTaskExecutor")
            .apply { isAccessible = true }.get(runtime) as PrivateMessagesTraversalTaskExecutor

    private fun pageObservationOwner(runtime: AiReplyObservationRuntime): MomoPageObservationCoordinator {
        val field = runtime.javaClass.getDeclaredField("pageObservationCoordinator\$delegate")
            .apply { isAccessible = true }
        return (field.get(runtime) as Lazy<*>).value as MomoPageObservationCoordinator
    }

    private fun cancelFixtureStartupObservation(fixture: PreScrollPageRecoveryFixture) {
        val owner = pageObservationOwner(fixture.runtime)
        owner.cancelExplicitInspectionHandle()
        owner.clearExplicitInspectionHandle()
    }

    @Test
    fun p6dKnownQuietWindowCoalescesPrivateScrollRequestsWithoutDispatch() {
        var quietRemaining = 5_000L
        val fixture = preScrollPageRecoveryFixture { quietRemaining }
        cancelFixtureStartupObservation(fixture)
        repeat(3) { invokePreScrollPageValidation(fixture) }
        assertEquals(0, fixture.dispatchedGestures())
        assertEquals(1, fixture.logs.count { it.contains("FOREGROUND_QUIET_WAIT") })
        assertTrue(fixture.scheduler.hasPendingDelay(400L))
        fixture.scheduler.runNextWithDelay(400L)
        assertEquals(0, fixture.dispatchedGestures())
        assertTrue(fixture.scheduler.hasPendingDelay(400L))
        quietRemaining = 0L
        fixture.scheduler.runNextWithDelay(400L)
        assertEquals(0, fixture.dispatchedGestures())
        assertTrue(fixture.logs.any { it.contains("AI 启动保护[REVERIFIED]") })
        assertTrue(fixture.scheduler.hasPendingDelay(300L))
    }

    @Test
    fun p6dImmediateFullObservationRetiresSupersededOrdinaryTimer() {
        val fixture = preScrollPageRecoveryFixture()
        cancelFixtureStartupObservation(fixture)
        val schedule = fixture.runtime.javaClass.getDeclaredMethod(
            "scheduleFullInspectionAfter", Long::class.javaPrimitiveType!!,
            AiReplyPageReadPurpose::class.java
        ).apply { isAccessible = true }
        schedule.invoke(fixture.runtime, 1234L, AiReplyPageReadPurpose.FULL_INSPECTION)
        assertTrue(fixture.scheduler.hasPendingDelay(1234L))
        val read = fixture.runtime.javaClass.getDeclaredMethod("runFullInspection").apply { isAccessible = true }
        read.invoke(fixture.runtime)
        assertFalse(fixture.scheduler.hasPendingDelay(1234L))
    }

    @Test
    fun p1RelocationCannotReuseExpiredWindowIntent() {
        val fixture = preScrollPageRecoveryFixture()
        cancelFixtureStartupObservation(fixture)
        val executor = privateVisitOwner(fixture.runtime)
        fun page(generation: Long) = fixture.listPage.copy(
            windowGeneration = generation,
            chatListCandidates = listOf(
                sessionCandidate(0, "Incomplete A", completeBoundaryEvidence = true,
                    windowGeneration = generation, previewBoundsValid = false),
                sessionCandidate(1, "Healthy B", ChatUnreadStatus.READ, true, generation)
            )
        )
        val original = page(1L)
        fixture.port.page = original
        executor.initialInboxPositionCheckCompleted = true
        executor.initialUnreadGateSwipeCompleted = true
        executor.lockedUnreadSetFinalized = true
        executor.phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
        executor.atTop = true
        assertTrue(executor.observeIncompleteUnreadEvidence(original))
        val continueList = fixture.runtime.javaClass.getDeclaredMethod(
            "continueSessionListWithoutCandidate", ChatPageSnapshot::class.java
        ).apply { isAccessible = true }
        continueList.invoke(fixture.runtime, original)
        fixture.scheduler.runNextWithDelay(
            com.freedom.features.recovery.RecoveryScheduler.readOnlyRetryDelayMs(1)
        )
        val replacement = page(2L)
        fixture.port.page = replacement
        continueList.invoke(fixture.runtime, replacement)
        assertEquals(0, fixture.dispatchedGestures())
        assertFalse(fixture.logs.any { it.contains("RELOCATION_STARTED") })
        assertEquals(2, fixture.logs.count { it.contains("RELOCATION_WAIT") })
        assertTrue(requireNotNull(fixture.checkpoint()).unresolvedIncompleteUnreadKeys.isNotEmpty())
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, executor.phase)
    }

    @Test
    fun p3RepeatedPrivateRecoveryRequestsKeepCheckpointAndOneInitialRetry() {
        val fixture = preScrollPageRecoveryFixture()
        cancelFixtureStartupObservation(fixture)
        val damaged = sessionCandidate(0, "Incomplete A", completeBoundaryEvidence = true,
            previewBoundsValid = false)
        val blocked = fixture.listPage.copy(chatListCandidates = listOf(damaged))
        fixture.port.page = blocked
        val handle = fixture.runtime.javaClass.getDeclaredMethod(
            "handleSessionListPage", ChatPageSnapshot::class.java
        ).apply { isAccessible = true }
        handle.invoke(fixture.runtime, blocked)
        val original = requireNotNull(fixture.checkpoint())
        val retry = fixture.runtime.javaClass.getDeclaredMethod(
            "recoverRetryablePrivateList", String::class.java
        ).apply { isAccessible = true }
        repeat(4) { retry.invoke(fixture.runtime, "PRIVATE_INCOMPLETE_UNREAD_ROW") }
        assertEquals(original, fixture.checkpoint())
        assertEquals(1, fixture.logs.count { it.contains("PAUSED_CHECKPOINT_SAVED") &&
            it.contains("PRIVATE_INCOMPLETE_UNREAD_ROW") })
        assertEquals(4, fixture.logs.count { it.contains("TRANSACTION_REUSED") })
        assertEquals(1, fixture.logs.count { it.contains("READ_ONLY_RETRY_RETAINED") })
        assertEquals(0, fixture.dispatchedGestures())
        assertFalse(fixture.logs.any { it.contains("RECOVERY_EXECUTION_READY") })
    }

    @Test
    fun p2OriginalIncompleteFaultKeepsSameRecoveryUntilFreshRepair() {
        val fixture = preScrollPageRecoveryFixture()
        cancelFixtureStartupObservation(fixture)
        val damaged = sessionCandidate(0, "Incomplete A", completeBoundaryEvidence = true,
            previewBoundsValid = false)
        val blocked = fixture.listPage.copy(chatListCandidates = listOf(damaged))
        fixture.port.page = blocked
        val handle = fixture.runtime.javaClass.getDeclaredMethod(
            "handleSessionListPage", ChatPageSnapshot::class.java
        ).apply { isAccessible = true }
        handle.invoke(fixture.runtime, blocked)
        val saved = requireNotNull(fixture.checkpoint())
        assertTrue(saved.unresolvedIncompleteUnreadKeys.isNotEmpty())
        var steps = 0
        while (fixture.logs.count { it.contains("ORIGINAL_FAULT_WAIT") } < 2 &&
            steps < 80 && fixture.scheduler.pendingCount() > 0
        ) {
            fixture.scheduler.runNextShortestDelay()
            steps++
        }
        assertTrue("Original fault wait not observed: ${fixture.logs.takeLast(25)}",
            fixture.logs.count { it.contains("ORIGINAL_FAULT_WAIT") } >= 2)
        assertEquals(1, fixture.logs.count { it.contains("PAUSED_CHECKPOINT_SAVED") &&
            it.contains("PRIVATE_INCOMPLETE_UNREAD_ROW") })
        assertFalse(fixture.logs.any { it.contains("RECOVERY_EXECUTION_READY") })
        assertEquals(saved.unresolvedIncompleteUnreadKeys, requireNotNull(fixture.checkpoint()).unresolvedIncompleteUnreadKeys)
        assertEquals(0, fixture.dispatchedGestures())

        fixture.port.page = fixture.listPage.copy(chatListCandidates = listOf(
            sessionCandidate(0, "Incomplete A", completeBoundaryEvidence = true)
        ))
        awaitPreScrollRecovery(fixture)
        assertTrue(fixture.logs.any { it.contains("ORIGINAL_FAULT_RECHECKED") &&
            it.contains("evidence=CLEARED") })
        assertTrue(requireNotNull(fixture.checkpoint()).unresolvedIncompleteUnreadKeys.isEmpty())
    }

    @Test
    fun p6TimedPollingWakeupSchedulesReadOnlyInspectionWithoutNewMessages() {
        val fixture = preScrollPageRecoveryFixture()
        val modeType = AiReplyTaskOwnership.PairWakeMode::class.java
        val mode = modeType.enumConstants.single { (it as Enum<*>).name == "REFRESH_PRIVATE" }
        val enterWait = fixture.runtime.javaClass.getDeclaredMethod(
            "enterPairIdle", String::class.java, modeType
        ).apply { isAccessible = true }
        enterWait.invoke(fixture.runtime, "P6_TIMER_ONLY", mode)
        val scheduleLog = fixture.logs.last { it.contains("AI Reply 低频待机：") }
        val waitSeconds = requireNotNull(
            Regex("低频待机：(\\d+) 秒后").find(scheduleLog)
        ).groupValues[1].toInt()
        assertTrue("Existing idle polling interval must remain 60-120 seconds",
            waitSeconds in 60..120)
        assertTrue(fixture.scheduler.hasPendingDelay(waitSeconds * 1_000L))
        assertEquals(0, fixture.dispatchedGestures())

        // No accessibility event or unread callback is delivered. The saved timer alone
        // must request a new, read-only inbox snapshot.
        fixture.scheduler.runNextWithDelay(waitSeconds * 1_000L)
        assertTrue(fixture.logs.any { it.contains("自主轮询[ROUND_DUE]") })
        assertTrue(fixture.scheduler.hasPendingDelay(0L))
        assertEquals(0, fixture.dispatchedGestures())
    }

    @Test
    fun l04SafeGreetingYieldRefreshesExhaustedPrivateWithoutPairIdle() {
        val fixture = preScrollPageRecoveryFixture()
        cancelFixtureStartupObservation(fixture)
        val privateReason = AiReplyTaskYieldReason::class.java
        val reason = privateReason.enumConstants.single { (it as Enum<*>).name == "TRAVERSAL_EXHAUSTED" }
        val method = fixture.runtime.javaClass.getDeclaredMethod(
            "schedulePairedContinuation", privateReason,
            AiReplyTaskYieldReason::class.java, Boolean::class.javaPrimitiveType!!
        ).apply { isAccessible = true }
        method.invoke(fixture.runtime, reason, AiReplyTaskYieldReason.SAFE_SESSION_BOUNDARY, false)
        assertTrue(fixture.scheduler.hasPendingDelay(0L))
        assertFalse(fixture.logs.any { it.contains("AI Reply 低频待机") })
        assertEquals(0, fixture.dispatchedGestures())
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
    }

    @Test
    fun l04BothDeferredWaitWithoutRetiringPrivateCursor() {
        val fixture = preScrollPageRecoveryFixture()
        cancelFixtureStartupObservation(fixture)
        val executor = privateVisitOwner(fixture.runtime)
        executor.lockedUnreadSessionKeys += "pending"
        executor.attemptedSessionKeys += "done"
        val privateReason = AiReplyTaskYieldReason::class.java
        val reason = privateReason.enumConstants.single { (it as Enum<*>).name == "DEFERRED_WORK" }
        val method = fixture.runtime.javaClass.getDeclaredMethod(
            "schedulePairedContinuation", privateReason,
            AiReplyTaskYieldReason::class.java, Boolean::class.javaPrimitiveType!!
        ).apply { isAccessible = true }
        method.invoke(fixture.runtime, reason, AiReplyTaskYieldReason.DEFERRED_WORK, false)
        assertTrue(fixture.logs.any { it.contains("低频待机") && it.contains("mode=RESUME_PRIVATE") })
        assertEquals(setOf("pending"), executor.lockedUnreadSessionKeys)
        assertEquals(setOf("done"), executor.attemptedSessionKeys)
        assertEquals(0, fixture.dispatchedGestures())
    }

    @Test
    fun p6TimedPollingCannotHandoffBeforeReadViewportIsConfirmed() {
        val fixture = preScrollPageRecoveryFixture()
        val executor = privateVisitOwner(fixture.runtime)

        // The timed round begins after the verified inbox wakeup in production.
        // Recreate an admitted round before any stable read-viewport boundary proof.
        executor.renewExhaustedPrivateSelection()
        executor.initialUnreadGateSwipeCompleted = true
        assertFalse(executor.incompleteUnreadRelocationActive)
        assertTrue(executor.lockedUnreadSessionKeys.isEmpty())
        assertFalse(executor.normalInboxHadUnread)

        val handoff = fixture.runtime.javaClass.getDeclaredMethod(
            "requestGreetingsAfterPrivateTraversal", String::class.java, ChatPageSnapshot::class.java
        ).apply { isAccessible = true }
        handoff.invoke(fixture.runtime, "P6_ONE_EMPTY_VIEWPORT", fixture.listPage)

        assertTrue("A timed round may not hand off before the boundary has been confirmed",
            fixture.logs.any { it.contains("PRIVATE_SCAN_NOT_COMPLETE_FOR_HANDOFF") })
        assertTrue(fixture.checkpoint()?.fullListPollingRoundRequired == false)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
        assertEquals(0, fixture.dispatchedGestures())
    }

    @Test
    fun p4IncompletePrivateScanDoesNotHandOffToGreetingsOrTerminate() {
        val fixture = preScrollPageRecoveryFixture()
        val beginGreetings = fixture.runtime.javaClass.getDeclaredMethod(
            "requestGreetingsAfterPrivateTraversal", String::class.java, ChatPageSnapshot::class.java
        ).apply { isAccessible = true }
        beginGreetings.invoke(fixture.runtime, "P4_INCOMPLETE_PRIVATE_SCAN", fixture.listPage)
        assertTrue(fixture.logs.any { it.contains("PRIVATE_SCAN_NOT_COMPLETE_FOR_HANDOFF") })
        assertTrue(fixture.logs.any { it.contains("PAUSED_CHECKPOINT_SAVED") &&
            it.contains("PRIVATE_SCAN_NOT_COMPLETE_FOR_HANDOFF") })
        assertTrue(fixture.checkpoint() != null)
        assertEquals("Incomplete private scan must not enter greetings", "AI_REPLY_PRIVATE_MESSAGES",
            fixture.ownership.activeTaskId())
        assertEquals(0, fixture.dispatchedGestures())
    }

    @Test
    fun p4ExplicitUserStopDoesNotRearmRecoverablePrivatePause() {
        val fixture = preScrollPageRecoveryFixture()
        fixture.port.page = desktopPage()
        invokePreScrollPageValidation(fixture)
        val savedPauses = fixture.logs.count { it.contains("PAUSED_CHECKPOINT_SAVED") }
        assertTrue(savedPauses > 0)
        fixture.runtime.reset("用户主动停止")
        val invoke = fixture.runtime.javaClass.getDeclaredMethod(
            "recoverRetryablePrivateList", String::class.java
        ).apply { isAccessible = true }
        invoke.invoke(fixture.runtime, "PRIVATE_STOPPED_CALLBACK")
        assertEquals(savedPauses, fixture.logs.count { it.contains("PAUSED_CHECKPOINT_SAVED") })
        assertEquals(0, fixture.dispatchedGestures())
        assertTrue(fixture.logs.none { it.contains("PRIVATE_STOPPED_CALLBACK") })
    }

    @Test
    fun preScrollDesktopReturnUsesCheckpointRecoveryWithoutOldGesture() {
        val fixture = preScrollPageRecoveryFixture()
        fixture.port.page = desktopPage()
        invokePreScrollPageValidation(fixture)
        assertTrue(fixture.logs.any {
            it.contains("PAUSED_CHECKPOINT_SAVED") &&
                it.contains("MESSAGE_LIST_PRE_SCROLL_PAGE_IDENTITY_MISMATCH")
        })
        assertTrue(fixture.checkpoint() != null)
        assertEquals(0, fixture.dispatchedGestures())

        // The launcher cannot authorize recovery or a previously queued list scroll.
        repeat(2) {
            if (fixture.scheduler.pendingCount() > 0) fixture.scheduler.runNextShortestDelay()
        }
        assertFalse(fixture.logs.any { it.contains("RECOVERY_EXECUTION_READY") })
        assertEquals(0, fixture.dispatchedGestures())

        fixture.port.page = fixture.listPage
        fixture.runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        awaitPreScrollRecovery(fixture)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
        assertTrue(fixture.logs.any {
            it.contains("统一页面恢复[RECOVERY_VERIFIED]") &&
                it.contains("AI_REPLY_PRIVATE_MESSAGES")
        })
    }

    @Test
    fun preScrollChatDetailDoesNotResumeUntilOriginalListIsVerified() {
        val fixture = preScrollPageRecoveryFixture()
        fixture.port.page = desktopPage()
        invokePreScrollPageValidation(fixture)
        assertTrue(fixture.checkpoint() != null)
        fixture.port.page = chatDetailSnapshot()
        repeat(3) {
            if (fixture.scheduler.pendingCount() > 0) fixture.scheduler.runNextShortestDelay()
        }
        assertFalse(fixture.logs.any { it.contains("RECOVERY_EXECUTION_READY") })
        assertEquals(0, fixture.dispatchedGestures())

        fixture.port.page = fixture.listPage
        fixture.runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        awaitPreScrollRecovery(fixture)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
    }

    @Test
    fun preScrollSnapshotReadFailureAlsoEntersReadOnlyCheckpointRecovery() {
        val fixture = preScrollPageRecoveryFixture()
        fixture.port.failNextInspection = true
        invokePreScrollPageValidation(fixture)
        assertTrue(fixture.logs.any {
            it.contains("PAUSED_CHECKPOINT_SAVED") &&
                it.contains("MESSAGE_LIST_PRE_SCROLL_SNAPSHOT_UNAVAILABLE")
        })
        assertTrue(fixture.checkpoint() != null)
        assertEquals(0, fixture.dispatchedGestures())

        awaitPreScrollRecovery(fixture)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
    }

    @Test
    fun r04dCancelledListScrollCanAdmitVerifiedDetailWithoutCompletingListRecovery() {
        val fixture = capturedScrollRecoveryFixture(observedDetail = true)
        val list = fixture.port.page
        fixture.listener.onResult(GestureExecutionResult(fixture.request.id, GestureExecutionStatus.CANCELLED))
        runUntilShortestDelay(fixture.scheduler, 40) {
            fixture.logs.any { it.contains("PAUSED_CHECKPOINT_SAVED") && it.contains("GESTURE_SCROLL_CANCELLED") }
        }
        fixture.port.page = chatDetailSnapshot()
        fixture.runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        runUntilShortestDelay(fixture.scheduler, 40) {
            fixture.logs.any { it.contains("OBSERVED_PRIVATE_RECOVERY_ROUTE_REBOUND") }
        }
        val original = requireNotNull(fixture.savedCheckpoint())
        assertNull(fixture.port.observedDetailTarget)
        assertEquals(0, fixture.port.messageReads)
        assertEquals(1, fixture.dispatchedGestures())
        assertEquals("AI_REPLY_CHAT_DETAIL",
            fixture.recoveryManager?.snapshot("AI_REPLY_PRIVATE_MESSAGES")?.routeId)
        runUntilShortestDelay(fixture.scheduler, 40) { fixture.port.observedDetailTarget != null }
        assertTrue(fixture.logs.any { it.contains("OBSERVED_PRIVATE_RECOVERY_DETAIL_READY") })
        assertNull(fixture.recoveryManager?.snapshot("AI_REPLY_PRIVATE_MESSAGES"))
        assertEquals(original, fixture.savedCheckpoint())
        assertEquals(1, fixture.dispatchedGestures())
        assertTrue(fixture.port.messageReads > 0)
        assertEquals(0, fixture.port.ocrAsyncReadRequests)
        assertEquals(0, fixture.port.persistedChatSamples)
        val preparationReads = fixture.port.messageReads
        assertFalse(fixture.logs.any { it.contains("RECOVERY_EXECUTION_READY") })

        // Leaving before identity confirmation must re-arm the original list fault.
        fixture.port.page = list
        fixture.runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        runUntilShortestDelay(fixture.scheduler, 80) {
            fixture.logs.any { it.contains("RECOVERY_EXECUTION_READY") && it.contains("目标路由=AI_REPLY_PRIVATE_MESSAGES") }
        }
        assertNull(fixture.port.observedDetailTarget)
        assertEquals(preparationReads, fixture.port.messageReads)
        assertEquals(0, fixture.port.ocrAsyncReadRequests)
        assertEquals(0, fixture.port.persistedChatSamples)
        assertTrue(fixture.logs.any { it.contains("GESTURE_SCROLL_CANCELLED") })
        fixture.runtime.reset("test stop")
    }



    @Test
    fun r04dLeavingBeforeSecondDetailSampleRebindsOriginalListWithoutIdentityCapture() {
        val fixture = capturedScrollRecoveryFixture(observedDetail = true)
        val list = fixture.port.page
        fixture.listener.onResult(GestureExecutionResult(fixture.request.id, GestureExecutionStatus.CANCELLED))
        runUntilShortestDelay(fixture.scheduler, 40) {
            fixture.logs.any { it.contains("PAUSED_CHECKPOINT_SAVED") && it.contains("GESTURE_SCROLL_CANCELLED") }
        }
        fixture.port.page = chatDetailSnapshot()
        fixture.runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        runUntilShortestDelay(fixture.scheduler, 40) {
            fixture.logs.any { it.contains("OBSERVED_PRIVATE_RECOVERY_ROUTE_REBOUND") }
        }
        val original = requireNotNull(fixture.savedCheckpoint())
        assertNull(fixture.port.observedDetailTarget)
        fixture.port.page = list
        fixture.runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        runUntilShortestDelay(fixture.scheduler, 40) {
            fixture.logs.any { it.contains("DETAIL_TO_LIST_ROUTE_REBOUND") }
        }
        assertEquals(original.nextCursorKey, fixture.savedCheckpoint()?.nextCursorKey)
        assertEquals(original.unfinishedSessions, fixture.savedCheckpoint()?.unfinishedSessions)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES",
            fixture.recoveryManager?.snapshot("AI_REPLY_PRIVATE_MESSAGES")?.routeId)
        assertFalse(fixture.logs.any { it.contains("OBSERVED_PRIVATE_RECOVERY_DETAIL_READY") })
        assertNull(fixture.port.observedDetailTarget)
        assertEquals(0, fixture.port.messageReads)
        assertEquals(1, fixture.dispatchedGestures())
        fixture.runtime.reset("test stop")
    }

    @Test
    fun cancelledRejectedAndFailedScrollsEnterCheckpointRecoveryInsteadOfTerminalPause() {
        for (status in listOf(
            GestureExecutionStatus.CANCELLED, GestureExecutionStatus.REJECTED,
            GestureExecutionStatus.FAILED
        )) {
            val fixture = capturedScrollRecoveryFixture()
            fixture.listener.onResult(GestureExecutionResult(fixture.request.id, status))
            runUntilLog(fixture.scheduler, fixture.logs, "GESTURE_RECOVERY_REQUESTED")
            assertTrue("No checkpoint after $status", fixture.savedCheckpoint() != null)
            assertTrue(fixture.logs.any {
                it.contains("PAUSED_CHECKPOINT_SAVED") && it.contains("GESTURE_SCROLL_")
            })
            assertEquals("A failed scroll must not be immediately replayed", 1, fixture.dispatchedGestures())
            assertFalse(fixture.logs.any { it.contains("达到恢复上限") })
        }
    }

    @Test
    fun p4CancelledScrollKeepsAutonomousRetryThroughPassiveEvents() {
        val fixture = capturedScrollRecoveryFixture()
        fixture.listener.onResult(GestureExecutionResult(fixture.request.id, GestureExecutionStatus.CANCELLED))
        runUntilLog(fixture.scheduler, fixture.logs, "GESTURE_RECOVERY_REQUESTED")
        val saved = requireNotNull(fixture.savedCheckpoint())
        assertTrue(fixture.scheduler.hasPendingDelay(180L))
        repeat(4) { fixture.runtime.schedule(event(AccessibilityEventType.WINDOW_CONTENT_CHANGED)) }
        assertTrue(fixture.scheduler.hasPendingDelay(180L))
        assertTrue(fixture.logs.any { it.contains("ACTIVE_RECHECK_RETAINED") })
        assertTrue(fixture.logs.any { it.contains("SCROLL_CANCELLED") && it.contains("次数=1") })
        assertEquals(saved, fixture.savedCheckpoint())
        assertEquals(1, fixture.dispatchedGestures())
        // The shared recovery timer posts its next backoff before the immediate
        // read-only callback. Execute by delay, not the legacy FIFO insertion order.
        runUntilShortestDelay(fixture.scheduler, 80) {
            fixture.logs.any { it.contains("RECOVERY_EXECUTION_READY") }
        }
        assertEquals(1, fixture.logs.count { it.contains("PAUSED_CHECKPOINT_SAVED") })
        // The original command remains cancelled; a later admitted action must be
        // a newly computed request from the recovered list, not a replay.
        assertTrue(fixture.logs.any { it.contains("统一页面恢复[RECOVERY_VERIFIED]") })
    }

    @Test
    fun p5ColdStartupCancelledFirstSwipeRecoversAndCompletesFreshSwipeWithoutAnyInputEvent() {
        // This fixture uses the public startup entry and scheduled reads only.
        // No accessibility event, touch callback, reflection or manual resume.
        val fixture = capturedScrollRecoveryFixture()
        assertEquals(1, fixture.dispatchedGestures())
        assertFalse(fixture.logs.any { it.contains("INITIALIZATION_COMPLETE") })
        fixture.listener.onResult(GestureExecutionResult(fixture.request.id, GestureExecutionStatus.CANCELLED))
        runUntilShortestDelay(fixture.scheduler, 80) {
            fixture.logs.any { it.contains("GESTURE_RECOVERY_REQUESTED") }
        }
        val original = requireNotNull(fixture.savedCheckpoint())
        // F03 admits the current viewport read-only before the first search swipe.
        // Admission does not certify movement, a READ boundary, or completed work.
        assertTrue(original.initialUnreadGateSwipeCompleted)
        assertFalse(original.lockedUnreadSetFinalized)
        assertFalse(original.atTop)
        assertEquals(SessionListTraversalPhase.SEEKING_UNREAD_BOUNDARY.name, original.phase)
        assertTrue(original.attemptedSessionKeys.isEmpty())
        assertEquals(VerticalSwipeDirection.UP, (fixture.request.intent as GestureIntent.VerticalSwipe).direction)
        assertEquals(1, fixture.dispatchedGestures())
        fixture.scheduler.runNextWithDelay(180L)
        assertFalse(fixture.logs.any { it.contains("RECOVERY_EXECUTION_READY") })
        assertEquals(1, fixture.dispatchedGestures())

        runUntilShortestDelay(fixture.scheduler, 80) {
            fixture.dispatchedGestures() > 1
        }
        assertTrue(fixture.logs.any { it.contains("RECOVERY_EXECUTION_READY") })
        assertEquals(1, fixture.logs.count { it.contains("PAUSED_CHECKPOINT_SAVED") })
        val replacement = requireNotNull(fixture.latestRequest())
        assertTrue(replacement.id != fixture.request.id)
        assertTrue(replacement.intent is GestureIntent.VerticalSwipe)
        assertEquals(VerticalSwipeDirection.UP, (replacement.intent as GestureIntent.VerticalSwipe).direction)
        assertFalse(requireNotNull(fixture.savedCheckpoint()).lockedUnreadSetFinalized)
        assertFalse(fixture.logs.any { it.contains("INITIALIZATION_COMPLETE") })

        // A stale completion cannot certify the first cancelled swipe.
        fixture.listener.onResult(GestureExecutionResult(fixture.request.id, GestureExecutionStatus.COMPLETED))
        runUntilShortestDelay(fixture.scheduler, 20) {
            fixture.logs.any { it.contains("已忽略过期自主滑动回调") }
        }
        assertFalse(fixture.logs.any { it.contains("INITIALIZATION_COMPLETE") })
        requireNotNull(fixture.latestListener()).onResult(
            GestureExecutionResult(replacement.id, GestureExecutionStatus.COMPLETED)
        )
        runUntilShortestDelay(fixture.scheduler, 40) {
            fixture.logs.any { it.contains("INITIALIZATION_COMPLETE") }
        }
        assertEquals(1, fixture.logs.count { it.contains("INITIALIZATION_COMPLETE") })
    }

    @Test
    fun p5ColdStartupIncompleteUnreadRemainsBlockedUntilAutonomousRepair() {
        val fixture = preScrollPageRecoveryFixture()
        val damaged = sessionCandidate(0, "Incomplete A", completeBoundaryEvidence = true,
            previewBoundsValid = false)
        fixture.port.page = fixture.listPage.copy(chatListCandidates = listOf(damaged))
        // Let the actual startup timer discover the anomaly; no private method calls.
        runUntilShortestDelay(fixture.scheduler, 80) {
            fixture.logs.count { it.contains("ORIGINAL_FAULT_WAIT") } >= 2
        }
        val original = requireNotNull(fixture.checkpoint())
        assertTrue(original.unresolvedIncompleteUnreadKeys.isNotEmpty())
        assertTrue(original.attemptedSessionKeys.isEmpty())
        assertEquals(0, fixture.dispatchedGestures())
        assertFalse(fixture.logs.any { it.contains("RECOVERY_EXECUTION_READY") })
        assertEquals(1, fixture.logs.count { it.contains("PAUSED_CHECKPOINT_SAVED") })

        // Model the accessibility tree repairing by itself, without signalling an event.
        fixture.port.page = fixture.listPage.copy(chatListCandidates = listOf(
            sessionCandidate(0, "Incomplete A", completeBoundaryEvidence = true)
        ))
        runUntilShortestDelay(fixture.scheduler, 80) { fixture.dispatchedGestures() > 0 }
        assertTrue(fixture.logs.any { it.contains("ORIGINAL_FAULT_RECHECKED") &&
            it.contains("evidence=CLEARED") })
        assertTrue(fixture.logs.any { it.contains("RECOVERY_EXECUTION_READY") })
        assertTrue(requireNotNull(fixture.checkpoint()).unresolvedIncompleteUnreadKeys.isEmpty())
        assertEquals(1, fixture.logs.count { it.contains("PAUSED_CHECKPOINT_SAVED") })
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", fixture.ownership.activeTaskId())
    }

    @Test
    fun windowTransitionDuringScrollInvalidatesOldGestureCallbackAndKeepsCheckpoint() {
        val fixture = capturedScrollRecoveryFixture()
        fixture.runtime.schedule(event(AccessibilityEventType.WINDOWS_CHANGED))
        assertTrue(fixture.logs.any {
            it.contains("GESTURE_RECOVERY_REQUESTED") && it.contains("GESTURE_WINDOW_CHANGED")
        })
        assertTrue(fixture.savedCheckpoint() != null)
        assertEquals(listOf(fixture.request.id), fixture.cancelledRequests)
        // A delayed completion from the old window must not be interpreted as a success.
        fixture.listener.onResult(
            GestureExecutionResult(fixture.request.id, GestureExecutionStatus.COMPLETED)
        )
        runUntilLog(fixture.scheduler, fixture.logs, "已忽略过期自主滑动回调")
        assertEquals(1, fixture.dispatchedGestures())
        assertFalse(fixture.logs.any { it.contains("首次向上准入滑动已完成") })
    }

    @Test
    fun restoredMessageListWaitsForSharedCheckpointVerificationBeforeExistingTraversal() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "MainActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480)
            )
        }
        val saved = PrivateMessagesTraversalCheckpoint(
            attemptedSessionKeys = setOf("already-attempted-hash"),
            lockedUnreadSessionKeys = emptySet(),
            ambiguousSessionIdentityKeys = emptySet(),
            lastStableVisibleKeys = emptyList(),
            phase = SessionListTraversalPhase.POSITIONING_AT_BOTTOM.name,
            atTop = false,
            initialInboxPositionCheckCompleted = false,
            initialUnreadGateSwipeCompleted = false,
            lockedUnreadSetFinalized = false,
            normalInboxHadUnread = false,
            normalInboxUnreadStateUnknown = false
        )
        val repository = object : PrivateMessagesTraversalCheckpointRepository {
            var current: PrivateMessagesTraversalCheckpoint? = saved
            override fun load(nowEpochMs: Long): PrivateMessagesTraversalCheckpoint? = current
            override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) { current = checkpoint }
            override fun clear() { current = null }
        }
        var gestures = 0
        val ownership = TaskCoordinator(UiOperationOwnershipCoordinator())
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    gestures++
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = ownership,
            currentRunGeneration = { 7L },
            privateMessagesCheckpointRepository = repository
        )
        startPrivateRunFixture(runtime)
        // P5: a task slot may already be reserved, but a matching self-navigation
        // attribution must not turn that reservation into permission to execute.
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())
        runtime.onSelfNavigationAttached(
            SelfNavigationTransition(
                actionId = "self-nav-before-checkpoint-verification",
                sourcePageGeneration = 0L,
                targetActivityClass = port.page.activityClass,
                targetPageGeneration = port.page.windowGeneration,
                targetWindowId = -1,
                transitionAtUptimeMs = 1L
            )
        )
        scheduler.runNextWithDelay(0L)
        assertTrue(logs.any { it.contains("SELF_NAVIGATION_NOT_PROOF") })
        assertFalse(logs.any { it.contains("SELF_NAVIGATION_CONSUMED") })
        assertTrue(logs.any { it.contains("消息列表统一检查点[VERIFYING]") })
        assertFalse(logs.any { it.contains("消息列表检查点恢复[CONTINUE]") })
        assertEquals(0, gestures)

        // P5: the reserved private-message lease must not authorize an old queued
        // scroll while the checkpoint is still waiting for its second fresh sample.
        val readsBeforeBlockedScroll = port.fullInspections
        val scrollMethod = runtime.javaClass.getDeclaredMethod(
            "scrollSessionList", ChatPageSnapshot::class.java, Boolean::class.javaPrimitiveType!!
        ).apply { isAccessible = true }
        scrollMethod.invoke(runtime, port.page, false)
        assertEquals(readsBeforeBlockedScroll, port.fullInspections)
        assertEquals(0, gestures)

        scheduler.runNextWithDelay(500L)
        scheduler.runNextWithDelay(0L)
        assertTrue(logs.any { it.contains("消息列表检查点恢复[CONTINUE]") })
        assertTrue(logs.any { it.contains("统一页面恢复[RECOVERY_VERIFIED]") })
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())
    }


    private data class CrossTaskRecoveryFixture(
        val runtime: AiReplyObservationRuntime,
        val scheduler: SharedRuntimeTestScheduler,
        val port: FakeChatPort,
        val ownership: TaskCoordinator,
        val manager: UnifiedRecoveryTransactionManager,
        val repository: PrivateMessagesTraversalCheckpointRepository,
        val originalCheckpoint: PrivateMessagesTraversalCheckpoint,
        val logs: MutableList<String>
    )

    private fun crossTaskRecoveryFixture(
        arrivalStatus: ReceivedGreetingsPageArrivalStatus = ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED,
        adapterConfirmation: Boolean = true,
        withHistory: Boolean = false
    ): CrossTaskRecoveryFixture {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = mutableListOf<String>()
        val original = PrivateMessagesTraversalCheckpoint(
            attemptedSessionKeys = setOf("processed-before-handoff"),
            lockedUnreadSessionKeys = emptySet(),
            ambiguousSessionIdentityKeys = emptySet(),
            lastStableVisibleKeys = emptyList(),
            phase = SessionListTraversalPhase.POSITIONING_AT_BOTTOM.name,
            atTop = false,
            initialInboxPositionCheckCompleted = false,
            initialUnreadGateSwipeCompleted = false,
            lockedUnreadSetFinalized = false,
            normalInboxHadUnread = false,
            normalInboxUnreadStateUnknown = false,
            unfinishedSessions = if (withHistory) listOf(UnfinishedPrivateSession("historical-source", "historical-title", null, "", 100L)) else emptyList()
        )
        val repository = object : PrivateMessagesTraversalCheckpointRepository {
            private var value = original
            override fun load(nowEpochMs: Long): PrivateMessagesTraversalCheckpoint = value
            override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) { value = checkpoint }
            override fun clear() = error("Cross-task handoff must never erase the private checkpoint")
        }
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
            receivedGreetingsCheckpointFingerprint = "sayhi-window-1110-generation-12"
            receivedGreetingsRecoverySyncAccepted = adapterConfirmation
            manualGreetingsArrivalStatus = arrivalStatus
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity",
                pageKind = ChatPageKind.NON_CHAT,
                scannedNodeCount = 144,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = false,
                messageListTarget = null,
                inputFieldTarget = null,
                windowGeneration = 12L
            )
        }
        val ownership = TaskCoordinator(UiOperationOwnershipCoordinator())
        val manager = UnifiedRecoveryTransactionManager({ 7L }, logs::add)
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = ownership,
            currentRunGeneration = { 7L },
            privateMessagesCheckpointRepository = repository,
            recoveryTransactionManager = manager
        )
        return CrossTaskRecoveryFixture(runtime, scheduler, port, ownership, manager, repository, original, logs)
    }

    @Test
    fun pendingPrivateCheckpointTransfersOnlyAfterIndependentGreetingsEvidenceAndKeepsPrimaryRecovery() {
        val fixture = crossTaskRecoveryFixture()
        val (runtime, scheduler, port, ownership, manager, repository, original, logs) = fixture
        startPrivateRunFixture(runtime)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())
        val originalRecovery = manager.snapshot("AI_REPLY_PRIVATE_MESSAGES")
        assertTrue(originalRecovery != null)

        scheduler.runNextWithDelay(0L)
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(0, port.receivedGreetingsIdleSteps)
        assertTrue(logs.any { it.contains("PRIVATE_TO_GREETINGS_VERIFYING") })
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())

        scheduler.runNextWithDelay(350L)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", ownership.activeTaskId())
        assertEquals(1, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(1, port.receivedGreetingsIdleSteps)
        assertTrue(logs.any { it.contains("PRIVATE_TO_GREETINGS_TRANSFERRED") })
        assertTrue(logs.any {
            it.contains("GREETING_LIST_READY") && it.contains("source=CROSS_TASK_VERIFIED")
        })
        assertFalse(logs.any { it.contains("PRIVATE_TO_GREETINGS_ROLLBACK") })
        assertEquals(original, repository.load())
        assertEquals(originalRecovery?.checkpointId, manager.snapshot("AI_REPLY_PRIVATE_MESSAGES")?.checkpointId)
        assertEquals(null, manager.snapshot("AI_REPLY_RECEIVED_GREETINGS"))
    }

    @Test
    fun greetingObservationRetryDoesNotAdvanceSuspendedPrivateRecovery() {
        val (runtime, scheduler, _, ownership, manager, repository, original, logs) =
            crossTaskRecoveryFixture()
        startPrivateRunFixture(runtime)
        scheduler.runNextWithDelay(0L)
        scheduler.runNextWithDelay(350L)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", ownership.activeTaskId())
        val lease = ownership.currentLease()
        val suspended = requireNotNull(manager.snapshot("AI_REPLY_PRIVATE_MESSAGES"))
        val before = logs.size
        val retryMethod = runtime.javaClass.declaredMethods.single {
            it.name == "scheduleReceivedGreetingsRecoveryRetry" && it.parameterCount == 2 &&
                it.parameterTypes[0] == String::class.java
        }.apply { isAccessible = true }
        val fullInspection = retryMethod.parameterTypes[1].enumConstants.single {
            (it as Enum<*>).name == "FULL_INSPECTION"
        }
        retryMethod.invoke(runtime, "temporary greeting page evidence", fullInspection)
        val retryLogs = logs.drop(before)
        assertTrue(retryLogs.any { it.contains("收到的招呼自动恢复[RETRY]") })
        assertFalse(retryLogs.any { it.contains("outcome=RetryScheduled") &&
            it.contains("taskId=AI_REPLY_PRIVATE_MESSAGES") })
        assertEquals(suspended, manager.snapshot("AI_REPLY_PRIVATE_MESSAGES"))
        assertNull(manager.snapshot("AI_REPLY_RECEIVED_GREETINGS"))
        assertEquals(original, repository.load())
        assertEquals(lease, ownership.currentLease())
        assertFalse(runtime.isReceivedGreetingsRecoveryPending())
    }

    @Test
    fun ordinaryArrivalEventDuringPrivateRecoveryUsesExistingVerifiedHandoff() {
        val (runtime, scheduler, port, ownership, manager, repository, original, logs) =
            crossTaskRecoveryFixture()
        startPrivateRunFixture(runtime)
        val originalRecoveryId = manager.snapshot("AI_REPLY_PRIVATE_MESSAGES")?.checkpointId
        assertTrue(originalRecoveryId != null)

        runtime.schedule(event(AccessibilityEventType.WINDOW_CONTENT_CHANGED))
        scheduler.runNextWithDelay(300L)
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(0, port.receivedGreetingsIdleSteps)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())
        assertTrue(logs.any { it.contains("PRIVATE_TO_GREETINGS_VERIFYING") })

        scheduler.runNextWithDelay(350L)
        assertEquals(1, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(1, port.receivedGreetingsIdleSteps)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", ownership.activeTaskId())
        assertTrue(logs.any { it.contains("PRIVATE_TO_GREETINGS_TRANSFERRED") })
        assertFalse(logs.any { it.contains("GREETING_LIST_ADMISSION_REJECTED") })
        assertEquals(original, repository.load())
        assertEquals(originalRecoveryId, manager.snapshot("AI_REPLY_PRIVATE_MESSAGES")?.checkpointId)
    }

    @Test
    fun failedCrossTaskStartUsesReadOnlyBackoffWithoutRepeatedLeaseRollbacks() {
        val (runtime, scheduler, port, ownership, manager, repository, original, logs) =
            crossTaskRecoveryFixture()
        port.beginCurrentListResult = false
        startPrivateRunFixture(runtime)
        val originalRecoveryId = manager.snapshot("AI_REPLY_PRIVATE_MESSAGES")?.checkpointId

        scheduler.runNextWithDelay(0L)
        scheduler.runNextWithDelay(350L)
        assertEquals(1, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(0, port.receivedGreetingsIdleSteps)
        assertEquals(null, ownership.activeTaskId())
        assertEquals(original, repository.load())
        assertEquals(originalRecoveryId, manager.snapshot("AI_REPLY_PRIVATE_MESSAGES")?.checkpointId)
        assertTrue(logs.any { it.contains("PRIVATE_TO_GREETINGS_ROLLBACK") })
        assertTrue(logs.any { it.contains("PRIVATE_TO_GREETINGS_READ_ONLY_WAIT") &&
            it.contains("reason=GREETING_START_FAILED") && it.contains("delayMs=500") })

        // Extra content events on the unchanged page are read-only; no lease churn.
        repeat(2) {
            runtime.schedule(event(AccessibilityEventType.WINDOW_CONTENT_CHANGED))
            scheduler.runNextWithDelay(300L)
        }
        assertEquals(1, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(originalRecoveryId, manager.snapshot("AI_REPLY_PRIVATE_MESSAGES")?.checkpointId)

        port.beginCurrentListResult = true
        scheduler.runNextWithDelay(500L)
        scheduler.runNextWithDelay(0L)
        scheduler.runNextWithDelay(350L)
        assertEquals(2, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", ownership.activeTaskId())
        assertEquals(original, repository.load())
        assertEquals(originalRecoveryId, manager.snapshot("AI_REPLY_PRIVATE_MESSAGES")?.checkpointId)
        assertTrue(logs.any { it.contains("PRIVATE_TO_GREETINGS_TRANSFERRED") })
    }

    @Test
    fun repeatedCrossTaskStartFailuresBackOffWithoutLosingPrivateCheckpointOrReplayingTask() {
        val (runtime, scheduler, port, ownership, manager, repository, original, logs) =
            crossTaskRecoveryFixture()
        port.beginCurrentListResult = false
        startPrivateRunFixture(runtime)
        val originalRecoveryId = manager.snapshot("AI_REPLY_PRIVATE_MESSAGES")?.checkpointId
        assertTrue(originalRecoveryId != null)
        fun assertOriginalPrivateRecoveryRetained() {
            assertEquals(originalRecoveryId, manager.snapshot("AI_REPLY_PRIVATE_MESSAGES")?.checkpointId)
            assertEquals(original, repository.load())
        }

        // Initial double-snapshot verification completes, but adapter start still rejects.
        scheduler.runNextWithDelay(0L)
        scheduler.runNextWithDelay(350L)
        assertEquals(1, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(0, port.receivedGreetingsIdleSteps)
        assertOriginalPrivateRecoveryRetained()

        // First read-only timer (500ms) permits a NEW two-snapshot verification.
        scheduler.runNextWithDelay(500L)
        scheduler.runNextWithDelay(0L)
        scheduler.runNextWithDelay(350L)
        assertEquals(2, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(0, port.receivedGreetingsIdleSteps)
        assertEquals(2, logs.count { it.contains("PRIVATE_TO_GREETINGS_ROLLBACK") })
        assertTrue(logs.any { it.contains("PRIVATE_TO_GREETINGS_READ_ONLY_WAIT") &&
            it.contains("attempt=2") && it.contains("delayMs=1000") })
        assertOriginalPrivateRecoveryRetained()
        assertEquals(null, ownership.activeTaskId())

        // More events on the unchanged page cannot bypass the queued 1000ms observation.
        runtime.schedule(event(AccessibilityEventType.WINDOW_CONTENT_CHANGED))
        scheduler.runNextWithDelay(300L)
        assertEquals(2, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(0, port.receivedGreetingsIdleSteps)

        port.beginCurrentListResult = true
        scheduler.runNextWithDelay(1_000L)
        scheduler.runNextWithDelay(0L)
        scheduler.runNextWithDelay(350L)
        assertEquals(3, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(1, port.receivedGreetingsIdleSteps)
        assertEquals(2, logs.count { it.contains("PRIVATE_TO_GREETINGS_ROLLBACK") })
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", ownership.activeTaskId())
        assertOriginalPrivateRecoveryRetained()
        assertTrue(logs.any { it.contains("PRIVATE_TO_GREETINGS_TRANSFERRED") })
    }

    @Test
    fun adapterAdmissionBlockKeepsPrivateLeaseAndRetriesOnlyAfterReadOnlyWait() {
        val (runtime, scheduler, port, ownership, manager, repository, original, logs) =
            crossTaskRecoveryFixture(adapterConfirmation = false)
        startPrivateRunFixture(runtime)
        scheduler.runNextWithDelay(0L)
        scheduler.runNextWithDelay(350L)
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())
        assertEquals(original, repository.load())
        assertTrue(manager.snapshot("AI_REPLY_PRIVATE_MESSAGES") != null)
        assertTrue(logs.any { it.contains("PRIVATE_TO_GREETINGS_READ_ONLY_WAIT") &&
            it.contains("reason=ADAPTER_ADMISSION_NOT_READY") })

        port.receivedGreetingsRecoverySyncAccepted = true
        scheduler.runNextWithDelay(500L)
        scheduler.runNextWithDelay(0L)
        scheduler.runNextWithDelay(350L)
        assertEquals(1, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", ownership.activeTaskId())
        assertTrue(logs.any { it.contains("PRIVATE_TO_GREETINGS_TRANSFERRED") })
        assertEquals(original, repository.load())
    }

    @Test
    fun incompleteOrUnsynchronizedGreetingsEvidenceCannotPreemptPendingPrivateRecovery() {
        listOf(
            ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING to true,
            ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED to false
        ).forEach { (arrival, adapterConfirmed) ->
            val (runtime, scheduler, port, ownership, manager, repository, original, logs) =
                crossTaskRecoveryFixture(arrival, adapterConfirmed)
            startPrivateRunFixture(runtime)
            scheduler.runNextWithDelay(0L)
            scheduler.runNextWithDelay(350L)
            assertEquals("AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())
            assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
            assertEquals(0, port.receivedGreetingsIdleSteps)
            assertEquals(original, repository.load())
            assertTrue(manager.snapshot("AI_REPLY_PRIVATE_MESSAGES") != null)
            assertFalse(logs.any { it.contains("PRIVATE_TO_GREETINGS_TRANSFERRED") })
        }
    }

    @Test
    fun completedGreetingsRearmsOriginalPrivateCheckpointAndRequiresFreshResumeProof() {
        val fixture = crossTaskRecoveryFixture()
        val (runtime, scheduler, port, ownership, manager, repository, original, logs) = fixture
        fun assertSingleReturnStillUnconfirmed() {
            assertEquals(1, port.receivedGreetingsPriorityReturns)
            assertEquals(0, port.receivedGreetingsConfirmedReturns)
            assertEquals("AI_REPLY_RECEIVED_GREETINGS", ownership.activeTaskId())
        }
        startPrivateRunFixture(runtime, resumeInterruptedRun = true)
        scheduler.runNextWithDelay(0L)
        scheduler.runNextWithDelay(350L)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", ownership.activeTaskId())

        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.COMPLETE
        runUntil(scheduler, 40) { port.receivedGreetingsPriorityReturns > 0 }
        assertTrue(logs.any { it.contains("收到的招呼任务[RETURN_PENDING]") })
        assertEquals(1, port.receivedGreetingsPriorityReturns)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", ownership.activeTaskId())
        assertEquals(0, port.receivedGreetingsConfirmedReturns)

        // A second observation of the unchanged source must not submit another BACK or
        // retire the traversal checkpoint before the independently confirmed destination.
        runUntilLog(scheduler, logs, "result=WAITING_FOR_PAGE_CONFIRMATION")
        assertSingleReturnStillUnconfirmed()

        // An empty/UNKNOWN observation during completion must preserve the return lifecycle,
        // not re-enter the list traversal or strand the original private checkpoint.
        port.failNextInspection = true
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        runUntilLog(scheduler, logs, "收到的招呼返回恢复[HOLD]")
        assertSingleReturnStillUnconfirmed()

        port.receivedGreetingsCheckpointFingerprint = null
        port.provideMessageTabPositionEvidence = true
        port.page = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(
                sessionCandidate(
                    unreadStatus = ChatUnreadStatus.READ,
                    completeBoundaryEvidence = true,
                    windowGeneration = 20L
                )
            ),
            screenBounds = ScreenRect(0, 0, 720, 1600),
            windowGeneration = 20L
        )
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        runUntilLog(scheduler, logs, "收到的招呼返回恢复[RESUMED]")
        assertEquals(0, port.receivedGreetingsConfirmedReturns)
        runUntilLog(scheduler, logs, "跨任务交接[INBOX_VERIFYING]")
        assertEquals(0, port.receivedGreetingsConfirmedReturns)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", ownership.activeTaskId())
        runUntil(scheduler, 40) { port.receivedGreetingsConfirmedReturns > 0 }
        assertTrue(logs.any { it.contains("跨任务恢复[PRIVATE_CHECKPOINT_REARMED]") })
        assertEquals(1, port.receivedGreetingsConfirmedReturns)
        assertEquals(null, ownership.activeTaskId())
        assertEquals(original, repository.load())
        assertTrue(manager.snapshot("AI_REPLY_PRIVATE_MESSAGES") != null)
        assertFalse(logs.any { it.contains("已从任务=AI_REPLY_PRIVATE_MESSAGES恢复任务=AI_REPLY_PRIVATE_MESSAGES") })

        // Force two distinct fresh page observations. The fake scheduler does not model
        // wall-clock priority: iterating runNext() can starve immediate page reads behind
        // recurring long-backoff observation tasks while keeping the source gate unchanged.
        repeat(6) {
            if (logs.none { it.contains("消息列表统一检查点[VERIFYING]") } &&
                scheduler.hasPendingDelay(0L)
            ) scheduler.runNextWithDelay(0L)
        }
        assertTrue("Private checkpoint must request a fresh first sample", logs.any {
            it.contains("消息列表统一检查点[VERIFYING]")
        })
        assertEquals(null, ownership.activeTaskId())
        repeat(4) {
            if (logs.none { it.contains("统一页面恢复[RECOVERY_VERIFIED]") }) {
                // A new content snapshot in the SAME window is independent evidence.
                // WINDOW_STATE_CHANGED intentionally invalidates the first sample; it must
                // be used only for the actual return transition, not each stable sample.
                runtime.schedule(event(AccessibilityEventType.WINDOW_CONTENT_CHANGED))
                scheduler.runNextWithDelay(300L)
            }
        }
        assertTrue(
            "Private task must only resume after second independent list proof; recent logs=${logs.takeLast(35)}",
            logs.any { it.contains("统一页面恢复[RECOVERY_VERIFIED]") }
        )
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())
        assertEquals(null, manager.snapshot("AI_REPLY_PRIVATE_MESSAGES"))
        // The checkpoint is identical while suspended and while rearming; AFTER verified
        // resumption the private inbox is allowed to advance and persist a new row/position.
        // Never lose or re-process the already-attempted identities from the original cursor.
        val resumedCheckpoint = repository.load()
        assertTrue(resumedCheckpoint != null)
        assertEquals(original.attemptedSessionKeys, resumedCheckpoint?.attemptedSessionKeys)
        assertEquals(original.lockedUnreadSessionKeys, resumedCheckpoint?.lockedUnreadSessionKeys)
        assertTrue(resumedCheckpoint!!.initialInboxPositionCheckCompleted)
        assertTrue(resumedCheckpoint.lastStableVisibleKeys.isNotEmpty())
        assertTrue(resumedCheckpoint.savedAtEpochMs >= original.savedAtEpochMs)
    }

    /**
     * Regression for the real-device message-tab -> dynamics -> message-tab path. AI Agent
     * must treat the dynamic surface as NON_CHAT; a private checkpoint stays dormant there,
     * and the return to the inbox must use two NEW same-window snapshots to resume.
     * This fixture does not claim that AI Agent should itself run AccountBrowse.
     */
    @Test
    fun dynamicsTabDoesNotResumePrivateCheckpointUntilFreshInboxReturn() {
        val fixture = crossTaskRecoveryFixture(withHistory = true)
        val (runtime, scheduler, port, ownership, manager, repository, original, logs) = fixture
        port.receivedGreetingsCheckpointFingerprint = null
        port.manualGreetingsArrivalStatus = ReceivedGreetingsPageArrivalStatus.NOT_TARGET
        port.page = port.page.copy(
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.NON_CHAT,
            windowGeneration = 12L
        )

        startPrivateRunFixture(runtime)
        val pending = manager.snapshot("AI_REPLY_PRIVATE_MESSAGES")
        assertTrue(pending != null)
        scheduler.runNextWithDelay(0L)
        assertTrue(logs.any { it.contains("消息列表统一检查点[ROUTE_WAIT]") })

        // Scroll/change events from the dynamics tab never grant the AI private/greetings task.
        repeat(2) {
            runtime.schedule(eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.UNKNOWN))
            scheduler.runNextWithDelay(300L)
        }
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(0, port.receivedGreetingsIdleSteps)
        assertEquals(0, port.messageReads)
        assertEquals(pending?.checkpointId, manager.snapshot("AI_REPLY_PRIVATE_MESSAGES")?.checkpointId)
        assertEquals(original, repository.load())
        assertFalse(logs.any { it.contains("统一页面恢复[RECOVERY_VERIFIED]") })

        port.page = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(sessionCandidate(
                unreadStatus = ChatUnreadStatus.READ,
                completeBoundaryEvidence = true,
                windowGeneration = 20L
            )),
            screenBounds = ScreenRect(0, 0, 720, 1600),
            windowGeneration = 20L
        )

        // Actual navigation invalidates any earlier window stability proof.
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        runUntilLog(scheduler, logs, "消息列表统一检查点[VERIFYING]")
        assertFalse(logs.any { it.contains("统一页面恢复[RECOVERY_VERIFIED]") })
        assertEquals(pending?.checkpointId, manager.snapshot("AI_REPLY_PRIVATE_MESSAGES")?.checkpointId)
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)

        repeat(4) {
            if (logs.none { it.contains("统一页面恢复[RECOVERY_VERIFIED]") }) {
                runtime.schedule(event(AccessibilityEventType.WINDOW_CONTENT_CHANGED))
                scheduler.runNextWithDelay(300L)
            }
        }
        assertTrue("Message list must resume only after two fresh inbox samples; logs=${logs.takeLast(30)}",
            logs.any { it.contains("统一页面恢复[RECOVERY_VERIFIED]") })
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())
        assertEquals(null, manager.snapshot("AI_REPLY_PRIVATE_MESSAGES"))
        assertTrue(repository.load()?.attemptedSessionKeys.orEmpty().isEmpty())
        assertEquals(original.unfinishedSessions, repository.load()?.unfinishedSessions)
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
    }

    /** A stale or coincidental route fingerprint is not a confirmed greetings-list arrival. */
    @Test
    fun dynamicsPageCannotStealPendingPrivateCheckpointWithUnconfirmedGreetingsAppearance() {
        val (runtime, scheduler, port, ownership, manager, repository, original, logs) =
            crossTaskRecoveryFixture(arrivalStatus = ReceivedGreetingsPageArrivalStatus.NOT_TARGET)
        port.page = port.page.copy(
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.NON_CHAT
        )
        // Mimic a stale positive route fingerprint: the independent list recognizer still
        // denies the page, so even two repeated observations may not transfer UI ownership.
        startPrivateRunFixture(runtime)
        scheduler.runNextWithDelay(0L)
        scheduler.runNextWithDelay(350L)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())
        assertTrue(manager.snapshot("AI_REPLY_PRIVATE_MESSAGES") != null)
        assertEquals(original, repository.load())
        assertEquals(0, port.receivedGreetingsIdleSteps)
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
        assertFalse(logs.any { it.contains("PRIVATE_TO_GREETINGS_TRANSFERRED") })
    }

    @Test
    fun manuallyOpenedReceivedGreetingsListTakesPriorityOverMessageTabRecovery() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.NON_CHAT,
                scannedNodeCount = 20,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = false,
                messageListTarget = null,
                inputFieldTarget = null
            )
            manualGreetingsArrivalStatus = ReceivedGreetingsPageArrivalStatus.WAITING_FOR_USER_NAVIGATION
            receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
        }
        var gestureCount = 0
        val logs = ArrayList<String>()
        val taskCoordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    gestureCount++
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = taskCoordinator,
            currentRunGeneration = { 5L }
        )

        startPrivateRunFixture(runtime)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", taskCoordinator.activeTaskId())
        runtime.schedule(eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.UNKNOWN))
        scheduler.runNextWithDelay(300L)

        assertEquals(1, port.manualGreetingsArrivalObservations)
        assertEquals(0, gestureCount)
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
        assertFalse("Stabilizing list is only read-only evidence, not an operation lease",
            logs.any { it.contains("GREETING_LIST_READY") })

        port.manualGreetingsArrivalStatuses = listOf(
            ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING,
            ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED
        )
        runtime.schedule(eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.UNKNOWN))
        scheduler.runNextWithDelay(300L)
        assertEquals(0, gestureCount)
        scheduler.runNextWithDelay(350L)

        assertEquals(0, gestureCount)
        assertEquals(1, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(1, port.receivedGreetingsIdleSteps)
        assertEquals(0, port.receivedGreetingsNavigationTaskStarts)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", taskCoordinator.activeTaskId())
        assertTrue(logs.any { it.contains("收到的招呼任务[STARTED]") })
        assertTrue(logs.any {
            it.contains("GREETING_LIST_READY") && it.contains("source=PAGE_OBSERVATION")
        })

        // Completion retains the task lease and requests the existing safe return path.
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.COMPLETE
        scheduler.runNextWithDelay(1_300L)
        assertEquals(1, port.receivedGreetingsPriorityReturns)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", taskCoordinator.activeTaskId())
        assertTrue(logs.any { it.contains("收到的招呼任务[RETURN_PENDING]") })
    }


    @Test
    fun confirmedGreetingsListRequiresAdapterRecheckBeforeRetainingTaskOwnership() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            manualGreetingsArrivalStatuses = listOf(
                ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING,
                ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED
            )
            receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
            beginCurrentListResult = false
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity",
                pageKind = ChatPageKind.NON_CHAT,
                scannedNodeCount = 20,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = false,
                messageListTarget = null,
                inputFieldTarget = null
            )
        }
        val taskCoordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        val rejected = mutableListOf<com.freedom.core.runtime.TaskLease>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = taskCoordinator,
            currentRunGeneration = { 5L },
            onPageTaskAdmissionRolledBack = { lease ->
                assertNull(taskCoordinator.currentLease())
                rejected += lease
            }
        )

        startPrivateRunFixture(runtime)
        runtime.schedule(eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.UNKNOWN))
        scheduler.runNextWithDelay(300L)
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
        assertFalse(logs.any { it.contains("GREETING_LIST_READY") })
        scheduler.runNextWithDelay(350L)

        assertEquals(1, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(0, port.receivedGreetingsIdleSteps)
        assertNull("Adapter rejected the current-window list proof; no usable UI lease remains",
            taskCoordinator.activeTaskId())
        assertFalse(logs.any { it.contains("GREETING_LIST_READY") })
        assertTrue(logs.any { it.contains("GREETING_LIST_ADMISSION_REJECTED reason=START_FAILED") })
        assertEquals(1, rejected.size)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", rejected.single().taskId)
        assertEquals(5L, rejected.single().runGeneration)
        assertFalse(taskCoordinator.isCurrent(rejected.single()))
    }

    /**
     * Reproduces the device trace: a manually confirmed greetings list is NON_CHAT,
     * the avatar tap opens a profile, then dialog.h advances the observed page generation.
     * The generic source ticket no longer matches; the exact adapter proof must preserve
     * the already-owned task so its existing safe profile BACK stage can run.
     */
    @Test
    fun verifiedGreetingAvatarProfileStaysInOwnedWorkflowAcrossDialogGeneration() {
        val result = runGreetingAvatarProfileRouteCase(
            profileVerified = true,
            stage = ReceivedGreetingsTraversalStatus.NAVIGATING
        )
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", result.owner)
        assertTrue(result.idleStepsAfterProfile > result.idleStepsBeforeProfile)
        assertTrue(result.logs.any { it.contains("IDENTITY_PROFILE_VERIFIED") })
        assertFalse(result.logs.any { it.contains("统一恢复[PAUSED_CHECKPOINT_SAVED]") })
    }

    @Test
    fun verifiedGreetingChatDetailRemainsInOwnedWorkflowAndStartsDraft() {
        runGreetingChatDetailRouteCase()
    }

    @Test
    fun dispatchedGreetingRowChatCandidateBeforeCallbackWaitsThenStartsDraft() {
        runGreetingChatDetailRouteCase(pendingArrival = true)
    }

    @Test
    fun dispatchedGreetingRowChatCandidateWithoutProofAtDeadlineUsesRecovery() {
        runGreetingChatDetailRouteCase(pendingArrival = true, expireArrival = true)
    }

    @Test
    fun pendingGreetingRowDoesNotHoldExplicitlyDifferentChatHeader() {
        runGreetingChatDetailRouteCase(pendingArrival = true, conflictingHeader = true)
    }

    @Test
    fun unboundGreetingRegionRefreshKeepsNavigationSourceUntilFreshBinding() {
        runGreetingChatDetailRouteCase(refreshBeforeBinding = true)
    }

    @Test
    fun unboundGreetingRegionRefreshCannotAdmitDifferentChat() {
        runGreetingChatDetailRouteCase(refreshBeforeBinding = true, conflictingHeaderAfterDeferral = true)
    }

    @Test
    fun greetingUnresolvedTailRechecksStructureBeforeOcrThenContinuesOriginalDraft() {
        runGreetingChatDetailRouteCase(unresolvedTailBeforeOcr = true)
    }

    private fun runGreetingChatDetailRouteCase(
        pendingArrival: Boolean = false,
        expireArrival: Boolean = false,
        conflictingHeader: Boolean = false,
        refreshBeforeBinding: Boolean = false,
        conflictingHeaderAfterDeferral: Boolean = false,
        unresolvedTailBeforeOcr: Boolean = false
    ) {
        val scheduler = SharedRuntimeTestScheduler()
        val listActivity = "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity"
        val verified = ContactRowIdentity(
            snapshotId = "greeting-avatar-proof",
            temporaryUserId = "greeting-row",
            contactId = "greeting-platform-id",
            confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
        )
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
            manualGreetingsArrivalStatuses = listOf(
                ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING,
                ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED
            )
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = listActivity,
                pageKind = ChatPageKind.NON_CHAT,
                scannedNodeCount = 32,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = false,
                messageListTarget = null,
                inputFieldTarget = null,
                windowGeneration = 12L
            )
        }
        val logs = ArrayList<String>()
        val owner = TaskCoordinator(UiOperationOwnershipCoordinator())
        var greetingDrafts = 0
        var privateDrafts = 0
        fun assertNoGreetingOcrOrDraft() {
            assertEquals(0, port.ocrAsyncReadRequests)
            assertEquals(0, greetingDrafts)
        }
        var pendingSend = false
        var draftPending = false
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(
                port, null,
                onGreetingDraftConversationObserved = { batch, _, identity, _, _ ->
                    greetingDrafts++
                    assertTrue(batch.ocrAttempted)
                    if (unresolvedTailBeforeOcr) assertRecoveredClassifiedOcrAdmission(batch)
                    assertEquals(verified, identity)
                    draftPending = true
                    true
                }
            ),
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            onDraftConversationObserved = { _, _, _, _ ->
                privateDrafts++
                true
            },
            taskCoordinator = owner,
            currentRunGeneration = { 5L },
            isSendConfirmationPending = { pendingSend },
            isConversationDraftPending = { draftPending }
        )

        startPrivateRunFixture(runtime)
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        scheduler.runNextWithDelay(300L)
        scheduler.runNextWithDelay(350L)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", owner.activeTaskId())

        // The adapter reports DETAIL_READY only after the selected row tap and fresh
        // chat-detail structure are both verified. The list fingerprint is absent here.
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.DETAIL_READY
        port.receivedGreetingsContactIdentity = verified
        port.receivedGreetingsRowKeyHash = "greeting-row-hash"
        port.receivedGreetingsDisplayName = "Sample Contact"
        port.simulateStructureThenOcr = true
        port.ocrDebugTextByRowIndex = mapOf(1 to "CURRENT_GREETING_OCR")
        val transitionalChat = chatDetailSnapshot(windowGeneration = 12L)
        val inputPath = requireNotNull(transitionalChat.inputFieldTarget).path.childIndices.joinToString("/")
        port.page = transitionalChat.copy(
            activityClass = listActivity,
            screenBounds = ScreenRect(0, 0, 720, 1489),
            structureEvidence = listOf(ChatPageNodeEvidence(
                path = inputPath, className = "android.widget.EditText", viewId = "composer",
                left = 888, top = 1389, right = 1296, bottom = 1489, childCount = 0,
                isEditable = true, isScrollable = false, isClickable = true,
                hasText = false, insideListCandidate = false, boundsValid = true,
                isVisibleToUser = true
            ))
        )
        if (pendingArrival) {
            val lease = requireNotNull(owner.currentLease())
            port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.NAVIGATING
            port.receivedGreetingsNavigationEvidencePending = true
            if (conflictingHeader) port.page = port.page.copy(chatTitleText = "与Different Contact对话")
            // Device sequence: new chat tree, stale list Activity, then click feedback
            // and terminal callback. The fresh candidate is not an accepted chat yet.
            runtime.schedule(event(AccessibilityEventType.WINDOW_CONTENT_CHANGED))
            scheduler.runNextWithDelay(300L)
            assertNoGreetingOcrOrDraft()
            assertFalse(logs.any { it.contains("GREETING_CHAT_BINDING_CREATED") })
            if (conflictingHeader) {
                assertTrue(runtime.isReceivedGreetingsRecoveryPending())
                assertFalse(logs.any { it.contains("TRANSITION_EVIDENCE_WAIT") })
                return
            }
            assertTrue(logs.any {
                it.contains("TRANSITION_EVIDENCE_WAIT") && it.contains("CHAT_DETAIL_CANDIDATE")
            })
            assertEquals(lease, owner.currentLease())
            assertFalse(runtime.isReceivedGreetingsRecoveryPending())
            port.receivedGreetingsNavigationEvidencePending = false
            if (expireArrival) {
                scheduler.runNextWithDelay(750L)
                assertTrue(runtime.isReceivedGreetingsRecoveryPending())
                assertTrue(logs.any {
                    it.contains("统一恢复[PAUSED_CHECKPOINT_SAVED]") && it.contains("PAGE_ROUTE_CHANGED")
                })
                assertNoGreetingOcrOrDraft()
                return
            }
            port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.DETAIL_READY
        }
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        scheduler.runNextWithDelay(300L)
        assertTrue(logs.any { it.contains("CHAT_LOCATORS_OFFSCREEN") })
        assertFalse(logs.any { it.contains("GREETING_CHAT_BINDING_CREATED") })
        assertNoGreetingOcrOrDraft()

        val leaseBeforeBinding = requireNotNull(owner.currentLease())
        if (refreshBeforeBinding) {
            // Device 231347-653, seq 2951-2977: initial admission deferred, then
            // the real region callback observes obsolete locator paths before binding.
            val originalRegionResult = port.regionResult
            port.regionResult = ChatRegionSnapshot(true, 0, 0, 0, 0, false)
            port.page = chatDetailSnapshot()
            val preBindingRefresh = runtime.javaClass.getDeclaredMethod("runRegionRefresh").apply {
                isAccessible = true
            }
            repeat(2) { preBindingRefresh.invoke(runtime) }
            assertEquals(leaseBeforeBinding, owner.currentLease())
            assertFalse(runtime.isReceivedGreetingsRecoveryPending())
            assertFalse(logs.any { it.contains("GREETING_CHAT_BINDING_CREATED") })
            assertNoGreetingOcrOrDraft()
            assertEquals(0, privateDrafts)
            port.regionResult = originalRegionResult
        }

        if (unresolvedTailBeforeOcr) port.classifiedTailKind = ChatMessageRowKind.UNKNOWN
        port.page = chatDetailSnapshot().let {
            if (conflictingHeaderAfterDeferral) it.copy(chatTitleText = "与Different Contact对话") else it
        }
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        scheduler.runNextWithDelay(300L)
        if (conflictingHeaderAfterDeferral) {
            assertTrue(runtime.isReceivedGreetingsRecoveryPending())
            assertFalse(logs.any { it.contains("GREETING_CHAT_BINDING_CREATED") })
            assertNoGreetingOcrOrDraft()
            assertEquals(0, privateDrafts)
            return
        }
        var ocrRequestsBeforeTailResolution = 0
        if (unresolvedTailBeforeOcr) {
            runUntil(scheduler, 40) { logs.any { it.contains("MESSAGE_TAIL_STRUCTURE_RECHECK") } }
            val reads = port.messageReads
            runUntil(scheduler, 40) { port.messageReads > reads }
            // A confirmed body may be read while the later row is unresolved; no draft or credit.
            assertTrue(port.ocrAsyncReadRequests > 0)
            ocrRequestsBeforeTailResolution = port.ocrAsyncReadRequests
            assertEquals(0, greetingDrafts)
            assertEquals(0, port.persistedChatSamples)
            assertEquals(0, port.greetingDetailCompletionCalls)
            assertEquals(leaseBeforeBinding, owner.currentLease())
            assertTrue(logs.any { it.contains("AI_MESSAGE_ADMISSION_EVIDENCE") &&
                it.contains("2:UNKNOWN/UNRECOGNIZED_STRUCTURE") })
            port.classifiedTailKind = ChatMessageRowKind.NON_MESSAGE
        }
        runUntil(scheduler, 40) { greetingDrafts == 1 }
        if (refreshBeforeBinding) {
            assertEquals(leaseBeforeBinding, owner.currentLease())
            assertEquals(1, logs.count { it.contains("GREETING_CHAT_BINDING_CREATED") })
        }
        assertEquals(ocrRequestsBeforeTailResolution + 1, port.ocrAsyncReadRequests)

        assertEquals(1, greetingDrafts)
        assertEquals(0, privateDrafts)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", owner.activeTaskId())
        assertEquals(1, port.persistedChatSamples)
        assertTrue(logs.any { it.contains("CHAT_DETAIL_VERIFIED") })
        assertFalse(logs.any { it.contains("统一恢复[PAUSED_CHECKPOINT_SAVED]") })
        assertFalse(logs.any { it.contains("收到招呼通用检查点[ROUTE_WAIT]") })

        // Reproduce the composer/scroll refresh from the device log: the cached
        // paths are cleared, but the next full read confirms the original binding.
        val bindingCount = logs.count { it.contains("GREETING_CHAT_BINDING_CREATED") }
        val originalLease = requireNotNull(owner.currentLease())
        val route = PageRuntimeSessionState(
            5L, originalLease.taskId, RunMode.AI_REPLY, PageRuntimeLifecycle.READY, 1L
        )
        val authorization = UiWriteAuthorization(owner, { 5L }, { RunMode.AI_REPLY }, {
            route.takeUnless { runtime.isReceivedGreetingsRecoveryPending() }
        })
        var platformWrites = 0
        assertEquals(1, authorization.withBoundAuthorizedWrite(
            UiWriteScope.VERIFIED_GREETING_COMPOSER, originalLease
        ) { ++platformWrites })
        val refresh = runtime.javaClass.getDeclaredMethod("runRegionRefresh").apply {
            isAccessible = true
        }
        val inspect = runtime.javaClass.getDeclaredMethod("runFullInspection").apply {
            isAccessible = true
        }
        // An input/scroll content event during the draft must not launch another OCR.
        val readsDuringDraft = port.ocrAsyncReadRequests
        refresh.invoke(runtime)
        assertEquals(readsDuringDraft, port.ocrAsyncReadRequests)
        assertEquals(1, greetingDrafts)
        port.regionResult = ChatRegionSnapshot(true, 0, 0, 0, 0, false)
        refresh.invoke(runtime)
        assertTrue(logs.any { it.contains("聊天区域定位已失效") })
        inspect.invoke(runtime)
        assertTrue(logs.any { it.contains("CHAT_DETAIL_REVALIDATED") })
        assertFalse(logs.any { it.contains("统一恢复[PAUSED_CHECKPOINT_SAVED]") })
        assertFalse(logs.any { it.contains("收到招呼通用检查点[ROUTE_WAIT]") })
        assertEquals(bindingCount, logs.count { it.contains("GREETING_CHAT_BINDING_CREATED") })
        assertEquals(originalLease, owner.currentLease())

        // A different window generation is NOT the same bound conversation.
        // Keep the pre-existing recovery path instead of suppressing all detail changes.
        pendingSend = true
        port.page = chatDetailSnapshot(windowGeneration = 2L)
        inspect.invoke(runtime)
        assertTrue(logs.any {
            it.contains("统一恢复[PAUSED_CHECKPOINT_SAVED]") && it.contains("PAGE_ROUTE_CHANGED")
        })
        assertEquals(bindingCount, logs.count { it.contains("GREETING_CHAT_BINDING_CREATED") })
        // The original task slot is still reserved, but neither composer mutation
        // nor delayed gesture dispatch may cross the final platform write gate.
        assertTrue(runtime.isReceivedGreetingsRecoveryPending())
        assertEquals(originalLease, owner.currentLease())
        assertFalse(authorization.permitsBound(UiWriteScope.VERIFIED_GREETING_COMPOSER, originalLease))
        assertNull(authorization.withBoundAuthorizedWrite(
            UiWriteScope.VERIFIED_GREETING_COMPOSER, originalLease
        ) { ++platformWrites })
        assertNull(authorization.withAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE) { ++platformWrites })
        assertEquals(1, platformWrites)
        val readsBeforeCompletion = port.ocrAsyncReadRequests
        runtime.onSendConfirmationObservationRequested()
        assertTrue(logs.any { it.contains("RECOVERY_READ_ONLY_WAIT") })
        assertTrue(pendingSend)
        assertEquals(readsBeforeCompletion, port.ocrAsyncReadRequests)
    }

    @Test
    fun unverifiedOrNonNavigatingGreetingProfileMustKeepRouteRecoveryGate() {
        listOf(
            false to ReceivedGreetingsTraversalStatus.NAVIGATING,
            true to ReceivedGreetingsTraversalStatus.SCANNING
        ).forEach { (profileVerified, stage) ->
            val result = runGreetingAvatarProfileRouteCase(profileVerified, stage)
            assertEquals("AI_REPLY_RECEIVED_GREETINGS", result.owner)
            assertEquals(result.idleStepsBeforeProfile, result.idleStepsAfterProfile)
            assertFalse(result.logs.any { it.contains("IDENTITY_PROFILE_VERIFIED") })
            assertTrue(result.logs.any {
                it.contains("统一恢复[PAUSED_CHECKPOINT_SAVED]") && it.contains("PAGE_ROUTE_CHANGED")
            })
        }
    }

    @Test
    fun greetingAvatarArrivalBeforeActivityEvidenceWaitsReadOnlyThenUsesExistingProfileFlow() {
        val result = runGreetingAvatarProfileRouteCase(
            profileVerified = false,
            stage = ReceivedGreetingsTraversalStatus.NAVIGATING,
            resolvePendingArrival = true
        )
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", result.owner)
        assertTrue(result.logs.any { it.contains("TRANSITION_EVIDENCE_WAIT") })
        assertTrue(result.logs.any { it.contains("IDENTITY_PROFILE_VERIFIED") })
        assertTrue(result.idleStepsAfterProfile > result.idleStepsBeforeProfile)
        assertFalse(result.logs.any { it.contains("统一恢复[PAUSED_CHECKPOINT_SAVED]") })
    }

    @Test
    fun greetingAvatarArrivalWithoutProofAfterOriginalDeadlineUsesRouteRecovery() {
        val result = runGreetingAvatarProfileRouteCase(
            profileVerified = false,
            stage = ReceivedGreetingsTraversalStatus.NAVIGATING,
            resolvePendingArrival = false
        )
        assertTrue(result.logs.any { it.contains("TRANSITION_EVIDENCE_WAIT") })
        assertEquals(result.idleStepsBeforeProfile, result.idleStepsAfterProfile)
        assertFalse(result.logs.any { it.contains("IDENTITY_PROFILE_VERIFIED") })
        assertTrue(result.logs.any {
            it.contains("统一恢复[PAUSED_CHECKPOINT_SAVED]") && it.contains("PAGE_ROUTE_CHANGED")
        })
    }

    private data class GreetingProfileRouteCaseResult(
        val owner: String?,
        val idleStepsBeforeProfile: Int,
        val idleStepsAfterProfile: Int,
        val logs: List<String>
    )

    private fun runGreetingAvatarProfileRouteCase(
        profileVerified: Boolean,
        stage: ReceivedGreetingsTraversalStatus,
        resolvePendingArrival: Boolean? = null
    ): GreetingProfileRouteCaseResult {
        val scheduler = SharedRuntimeTestScheduler()
        val listActivity = "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity"
        val profileActivity = "com.immomo.momo.personalprofile.presentation.activity.PersonalProfileActivityK"
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = listActivity,
                pageKind = ChatPageKind.NON_CHAT,
                scannedNodeCount = 32,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = false,
                messageListTarget = null,
                inputFieldTarget = null,
                windowGeneration = 12L
            )
            manualGreetingsArrivalStatuses = listOf(
                ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING,
                ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED
            )
            receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
        }
        val logs = mutableListOf<String>()
        val owner = TaskCoordinator(UiOperationOwnershipCoordinator())
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = owner,
            currentRunGeneration = { 5L }
        )
        startPrivateRunFixture(runtime)
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        scheduler.runNextWithDelay(300L)
        scheduler.runNextWithDelay(350L)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", owner.activeTaskId())
        val idleBefore = port.receivedGreetingsIdleSteps

        port.receivedGreetingsIdentityProfileProof = profileVerified
        port.receivedGreetingsTraversalStatusValue = stage
        if (resolvePendingArrival != null) {
            // Device log: the new profile root is visible before Activity/generation and
            // navigation attribution catch up. The adapter's original deadline is still live.
            val originalLease = requireNotNull(owner.currentLease())
            port.receivedGreetingsNavigationEvidencePending = true
            port.page = port.page.copy(
                activityClass = "com.immomo.momo.message.activity.ChatActivity",
                pageKind = ChatPageKind.NON_CHAT,
                scannedNodeCount = 198,
                windowGeneration = 12L
            )
            runtime.schedule(event(AccessibilityEventType.WINDOW_CONTENT_CHANGED))
            scheduler.runNextWithDelay(300L)
            assertTrue(logs.any { it.contains("TRANSITION_EVIDENCE_WAIT") })
            assertEquals(idleBefore, port.receivedGreetingsIdleSteps)
            assertEquals(originalLease, owner.currentLease())
            assertFalse(runtime.isReceivedGreetingsRecoveryPending())
            assertEquals(0, port.ocrAsyncReadRequests)

            // Simulate the adapter's existing deadline/confirmation decision, not a new clock.
            port.receivedGreetingsNavigationEvidencePending = false
            if (!resolvePendingArrival) {
                scheduler.runNextWithDelay(750L)
                return GreetingProfileRouteCaseResult(
                    owner.activeTaskId(), idleBefore, port.receivedGreetingsIdleSteps, logs
                )
            }
            port.receivedGreetingsIdentityProfileProof = true
        }
        port.page = port.page.copy(
            activityClass = profileActivity,
            pageKind = ChatPageKind.NON_CHAT,
            scannedNodeCount = 170,
            windowGeneration = 14L
        )
        runtime.onSelfNavigationAttached(
            SelfNavigationTransition(
                actionId = "verified-avatar-gesture",
                sourcePageGeneration = 12L,
                targetActivityClass = profileActivity,
                targetPageGeneration = 13L,
                targetWindowId = 1113,
                transitionAtUptimeMs = 1_000L
            )
        )
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        scheduler.runNextWithDelay(300L)
        return GreetingProfileRouteCaseResult(
            owner = owner.activeTaskId(),
            idleStepsBeforeProfile = idleBefore,
            idleStepsAfterProfile = port.receivedGreetingsIdleSteps,
            logs = logs
        )
    }

    @Test
    fun manuallyOpenedReceivedGreetingsListCanStartWithoutLegacyMessageTabGuard() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity",
                pageKind = ChatPageKind.NON_CHAT,
                scannedNodeCount = 24,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = false,
                messageListTarget = null,
                inputFieldTarget = null
            )
            manualGreetingsArrivalStatuses = listOf(
                ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING,
                ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED
            )
            receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
        }
        var gestures = 0
        val logs = ArrayList<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    gestures++
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        runtime.schedule(
            eventWithOrigin(AccessibilityEventType.VIEW_CLICKED, InputOrigin.PHYSICAL_USER)
                .copy(signals = setOf(AccessibilityUiSignal.CHAT_NAVIGATION))
        )
        scheduler.runNextWithDelay(300L) // A debounced fresh page snapshot probes the manual arrival.

        assertEquals(1, port.manualGreetingsArrivalObservations)
        assertTrue(scheduler.hasPendingDelay(350L))
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(0, gestures)
        scheduler.runNextWithDelay(350L) // A second fresh same-window list snapshot confirms arrival.

        assertEquals(1, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(1, port.receivedGreetingsIdleSteps)
        assertEquals(0, port.receivedGreetingsNavigationTaskStarts)
        assertEquals(0, gestures)
        assertTrue(logs.any { it.contains("收到的招呼任务[STARTED]") })
    }

    @Test
    fun pageSelectedGreetingsStartupRunsFirstTraversalWithoutAnotherTargetEvent() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            verifiedMessageWorkAreaNavigationSupported = true
            receivedGreetingsWorkflowEnabled = true
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity",
                pageKind = ChatPageKind.NON_CHAT,
                scannedNodeCount = 24,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = false,
                messageListTarget = null,
                inputFieldTarget = null
            )
            manualGreetingsArrivalStatuses = listOf(
                ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING,
                ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED
            )
            receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
        }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        var gestures = 0
        val logs = ArrayList<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    gestures++
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = tasks, currentRunGeneration = { 1L },
        )

        assertTrue(runtime.preparePageSelectedStartup("AI_REPLY_RECEIVED_GREETINGS"))
        assertNull(tasks.currentLease())
        runtime.requestPageRouteObservation()
        scheduler.runNextWithDelay(300L) // A debounced fresh page snapshot probes the manual arrival.

        assertEquals(1, port.manualGreetingsArrivalObservations)
        assertTrue(scheduler.hasPendingDelay(350L))
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(0, gestures)
        scheduler.runNextWithDelay(350L) // A second fresh same-window list snapshot confirms arrival.

        assertEquals(1, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(1, port.receivedGreetingsIdleSteps)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", tasks.activeTaskId())
        assertEquals(0, port.messageWorkAreaEntryAttempts)
        assertEquals(0, port.receivedGreetingsNavigationTaskStarts)
        assertEquals(0, gestures)
        assertTrue(logs.any { it.contains("收到的招呼任务[STARTED]") })
    }

    @Test
    fun confirmedGreetingsListWaitsForFreshAndroidReadyBeforeFirstTraversal() {
        for (pageSelected in listOf(true)) {
            val scheduler = SharedRuntimeTestScheduler()
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                verifiedMessageWorkAreaNavigationSupported = true
                receivedGreetingsWorkflowEnabled = true
                page = ChatPageSnapshot(
                    packageName = "com.immomo.momo",
                    activityClass = "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity",
                    pageKind = ChatPageKind.NON_CHAT,
                    scannedNodeCount = 24,
                    editableInputCount = 0,
                    messageListCount = 0,
                    sendActionCount = 0,
                    messageRelatedViewIdCount = 0,
                    hasChatTab = false,
                    messageListTarget = null,
                    inputFieldTarget = null,
                    windowGeneration = 7L
                )
                manualGreetingsArrivalStatus = ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED
                receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
            }
            val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
            val logs = ArrayList<String>()
            var readinessStatus = TargetAppReadinessStatus.STARTING
            var staleGeneration = false
            var readinessReads = 0
            fun assertFirstTraversalStillBlocked(reason: String) {
                assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
                assertEquals(0, port.receivedGreetingsIdleSteps)
                assertNull(tasks.currentLease())
                assertTrue(logs.any { it.contains("GREETING_FIRST_ACTION_READINESS_WAIT reason=$reason") })
                assertTrue(scheduler.hasPendingDelay(500L))
            }
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler,
                sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port,
                chatMessagePort = port,
                chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = NoOpGestureApi,
                targetPackage = { "com.immomo.momo" },
                isAiReplyActive = { true },
                onLog = logs::add,
                inspectAndroidRecoveryReadiness = { page ->
                    readinessReads++
                    testAndroidRecoveryReadiness(page).copy(
                        status = readinessStatus,
                        pageGeneration = if (staleGeneration) 6L else page.windowGeneration
                    )
                },
                fullInspectionDebounceMs = 300L,
                regionRefreshDebounceMs = 500L,
                taskCoordinator = tasks,
                currentRunGeneration = { 1L },
            )

            assertTrue(runtime.preparePageSelectedStartup("AI_REPLY_RECEIVED_GREETINGS"))
            runtime.requestPageRouteObservation()
            scheduler.runNextWithDelay(300L)

            assertFirstTraversalStillBlocked("ANDROID_STARTING")

            // READY from the wrong window generation is not fresh execution evidence.
            readinessStatus = TargetAppReadinessStatus.READY
            staleGeneration = true
            scheduler.runNextWithDelay(500L)
            assertFirstTraversalStillBlocked("WINDOW_GENERATION_CHANGED")

            // No new accessibility event is required; the existing read-only scheduler
            // must obtain fresh list evidence and enter the original start path once.
            staleGeneration = false
            scheduler.runNextWithDelay(500L)
            assertEquals(3, readinessReads)
            assertEquals(3, port.manualGreetingsArrivalObservations)
            assertEquals(1, port.receivedGreetingsCurrentListStartAttempts)
            assertEquals(1, port.receivedGreetingsIdleSteps)
            assertEquals("AI_REPLY_RECEIVED_GREETINGS", tasks.activeTaskId())
            assertEquals(0, port.receivedGreetingsNavigationTaskStarts)
            assertFalse(logs.any { it.contains("PAUSED_CHECKPOINT_SAVED") })
        }
    }

    @Test
    fun receivedGreetingsWatcherAcceptsPageChangeEventsRegardlessOfInputOrigin() {
        InputOrigin.values().forEach { origin ->
            val scheduler = SharedRuntimeTestScheduler()
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                receivedGreetingsWorkflowEnabled = true
                page = ChatPageSnapshot(
                    packageName = "com.immomo.momo",
                    activityClass = "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity",
                    pageKind = ChatPageKind.NON_CHAT,
                    scannedNodeCount = 24,
                    editableInputCount = 0,
                    messageListCount = 0,
                    sendActionCount = 0,
                    messageRelatedViewIdCount = 0,
                    hasChatTab = false,
                    messageListTarget = null,
                    inputFieldTarget = null
                )
                manualGreetingsArrivalStatuses = listOf(
                    ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING,
                    ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED
                )
                receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
            }
            val logs = ArrayList<String>()
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler,
                sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port,
                chatMessagePort = port,
                chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = NoOpGestureApi,
                targetPackage = { "com.immomo.momo" },
                isAiReplyActive = { true },
                onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L,
                regionRefreshDebounceMs = 500L,
                chooseRandomInt = { minimum, _ -> minimum }
            )

        startPrivateRunFixture(runtime)
            runtime.schedule(eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, origin))
            scheduler.runNextWithDelay(300L)

            assertEquals("First read-only probe must run for $origin", 1, port.manualGreetingsArrivalObservations)
            assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
            assertTrue(scheduler.hasPendingDelay(350L))

            scheduler.runNextWithDelay(350L)

            assertEquals("Stable list must start the task for $origin", 1, port.receivedGreetingsCurrentListStartAttempts)
            assertEquals(1, port.receivedGreetingsIdleSteps)
            assertTrue(logs.any { it.contains("收到的招呼任务[STARTED]") })
        }
    }

    @Test
    fun lowFrequencyFallbackCanDiscoverAndStartTheListWithoutAnotherPageEvent() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            manualGreetingsArrivalStatuses = listOf(
                ReceivedGreetingsPageArrivalStatus.NOT_TARGET,
                ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING,
                ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED
            )
            receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
        }
        val logs = ArrayList<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            chooseRandomInt = { minimum, _ -> minimum }
        )

        startPrivateRunFixture(runtime)
        runtime.schedule(eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.UNKNOWN))
        scheduler.runNextWithDelay(300L)

        assertEquals(1, port.manualGreetingsArrivalObservations)
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
        assertTrue(scheduler.hasPendingDelay(60_000L))

        // No further accessibility event is delivered. The low-frequency watchdog requests a fresh read-only probe.
        scheduler.runNextWithDelay(60_000L)
        scheduler.runNextWithDelay(300L)

        assertEquals(2, port.manualGreetingsArrivalObservations)
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
        assertTrue(scheduler.hasPendingDelay(350L))

        scheduler.runNextWithDelay(350L)

        assertEquals(3, port.manualGreetingsArrivalObservations)
        assertEquals(1, port.receivedGreetingsCurrentListStartAttempts)
        assertEquals(1, port.receivedGreetingsIdleSteps)
        assertTrue(logs.any { it.contains("收到的招呼页面观察[LOW_FREQUENCY_CHECK]") })
        assertTrue(logs.any { it.contains("收到的招呼任务[STARTED]") })
    }

    @Test
    fun repeatedUnknownAndSelfInjectedPageEventsAreCoalescedIntoOneReadOnlyProbe() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            manualGreetingsArrivalStatus = ReceivedGreetingsPageArrivalStatus.NOT_TARGET
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = {},
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            chooseRandomInt = { minimum, _ -> minimum }
        )

        startPrivateRunFixture(runtime)
        runtime.schedule(eventWithOrigin(AccessibilityEventType.VIEW_CLICKED, InputOrigin.UNKNOWN))
        runtime.schedule(eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.SELF_INJECTED))
        runtime.schedule(eventWithOrigin(AccessibilityEventType.WINDOW_CONTENT_CHANGED, InputOrigin.UNKNOWN))

        scheduler.runNextWithDelay(300L)

        assertEquals(1, port.manualGreetingsArrivalObservations)
        assertTrue(scheduler.hasPendingDelay(60_000L))
    }

    @Test
    fun physicalPageScrollDoesNotDisableTheStructureSelectedPrivateTask() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.PHYSICAL_USER),
            eventWithOrigin(AccessibilityEventType.WINDOW_CONTENT_CHANGED, InputOrigin.UNKNOWN)
            )
        )
    }

    @Test
    fun physicalTouchDoesNotYieldPrivateTaskOwnership() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_CLICKED, InputOrigin.PHYSICAL_USER),
            eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.PHYSICAL_USER)
            )
        )
    }

    

    @Test
    fun unknownSignalsDoNotHoldPageTaskInManualResumeState() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_SELECTED, InputOrigin.UNKNOWN),
            eventWithOrigin(AccessibilityEventType.WINDOW_CONTENT_CHANGED, InputOrigin.UNKNOWN)
            )
        )
    }

    @Test
    fun pageTaskOwnershipIsUnaffectedByPhysicalInteractionProvenance() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_CLICKED, InputOrigin.PHYSICAL_USER),
            eventWithOrigin(AccessibilityEventType.VIEW_SELECTED, InputOrigin.PHYSICAL_USER)
            )
        )
    }

    @Test
    fun recognizedInboxPageReacquiresLeaseAfterAnIntermediatePageTransition() {
        val scheduler = SharedRuntimeTestScheduler()
        val inbox = ordinaryInboxWithDefaultCandidate()
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            page = inbox
            manualGreetingsArrivalStatus = ReceivedGreetingsPageArrivalStatus.INTERMEDIATE_PAGE
        }
        val ownership = TaskCoordinator(UiOperationOwnershipCoordinator())
        val routeLogs = ArrayList<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = routeLogs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = ownership,
            currentRunGeneration = { 5L }
        )

        startPrivateRunFixture(runtime)
        markPrivateStartupReadyForDownstreamFixture(runtime)
        runtime.schedule(event(AccessibilityEventType.VIEW_CLICKED))
        scheduler.runNextWithDelay(300L)
        assertNull(ownership.activeTaskId())

        // An unknown result after an observed transition does not restore private ownership.
        port.manualGreetingsArrivalStatus = ReceivedGreetingsPageArrivalStatus.UNKNOWN
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        scheduler.runNextWithDelay(300L)
        assertNull(ownership.activeTaskId())

        // The lease returns only after both the ordinary inbox and the greetings observer
        // independently confirm that the transition has ended.
        port.manualGreetingsArrivalStatus = ReceivedGreetingsPageArrivalStatus.NOT_TARGET
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        var attempts = 0
        while (ownership.activeTaskId() == null && attempts++ < 10 && scheduler.pendingCount() > 0) {
            scheduler.runNextShortestDelay()
        }

        assertEquals("expected fresh inbox lease; logs=${routeLogs.takeLast(20)}", "AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())
    }

    @Test
    fun unknownPageArrivalResultDoesNotReleaseARecognizedInboxTaskLease() {
        val scheduler = SharedRuntimeTestScheduler()
        val inbox = ordinaryInboxWithDefaultCandidate()
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            page = inbox
            manualGreetingsArrivalStatus = ReceivedGreetingsPageArrivalStatus.UNKNOWN
        }
        val ownership = TaskCoordinator(UiOperationOwnershipCoordinator())
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = {},
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = ownership,
            currentRunGeneration = { 5L }
        )

        startPrivateRunFixture(runtime)
        runtime.schedule(event(AccessibilityEventType.VIEW_CLICKED))
        scheduler.runNextWithDelay(300L)

        assertEquals("AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())
    }

    @Test
    fun startupSearchesReadBoundaryFromCurrentViewportWithoutTopPositioning() {
        val scheduler = SharedRuntimeTestScheduler()
        val inbox = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(sessionCandidate(
                unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.UNREAD,
                completeBoundaryEvidence = true
            )),
            windowGeneration = 1L
        )
        val port = FakeChatPort().apply {
            provideMessageTabPositionEvidence = true
            sessionRunEnabled = true
            page = inbox
        }
        val logs = mutableListOf<String>()
        val submittedCommands = mutableListOf<GestureIntentRequest>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                    submittedCommands += command
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        runUntil(scheduler, 60) {
            submittedCommands.any {
                (it.intent as? GestureIntent.VerticalSwipe)?.direction == VerticalSwipeDirection.UP
            }
        }

        val directions = submittedCommands.mapNotNull {
            (it.intent as? GestureIntent.VerticalSwipe)?.direction
        }
        val firstUpwardSwipe = directions.indexOfFirst { it == VerticalSwipeDirection.UP }
        assertEquals("首个列表滑动必须直接搜索已读边界", 0, firstUpwardSwipe)
        assertTrue(directions.none { it == VerticalSwipeDirection.DOWN })
        assertFalse(logs.any { it.contains("启动顶部定位") })
        assertTrue(logs.any { it.contains("启动准入[UNREAD_LOCKING]") })
    }

    @Test
    fun r04aSelectedPrivateStartupCannotClaimAnUnownedDetailPage() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            verifiedMessageWorkAreaNavigationSupported = true
            observedDetailIdentityEnabled = true
            receivedGreetingsWorkflowEnabled = true
            sessionRunEnabled = true
            manualGreetingsArrivalStatus = ReceivedGreetingsPageArrivalStatus.NOT_TARGET
            page = chatDetailSnapshot()
        }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val logs = mutableListOf<String>()
        val submitted = mutableListOf<GestureIntentRequest>()
        var active = true
        var readinessAllowed = false
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                    submitted += command
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { active },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = { snapshot ->
                val ready = testAndroidRecoveryReadiness(snapshot)
                if (readinessAllowed) ready else ready.copy(status = TargetAppReadinessStatus.UNKNOWN)
            },
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = tasks, currentRunGeneration = { 1L },
        )

        // Selecting the parent task does not authorize a cold-start child page.
        runtime.requestPageRouteObservation()
        assertNull(tasks.currentLease())
        assertTrue(runtime.preparePageSelectedStartup("AI_REPLY_PRIVATE_MESSAGES"))
        runtime.requestPageRouteObservation()
        repeat(20) { if (scheduler.pendingCount() > 0) scheduler.runNextShortestDelay() }
        assertNull(tasks.currentLease())
        readinessAllowed = true
        port.page = chatDetailSnapshot(2L)
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        repeat(20) { if (scheduler.pendingCount() > 0) scheduler.runNextShortestDelay() }
        assertNull(tasks.currentLease())
        assertFalse(logs.any { it.contains("PRIVATE_STARTUP_DETAIL_OWNERSHIP_RESTORED") })
        assertTrue(submitted.isEmpty())
        assertEquals(0, port.messageReads)
        assertEquals(0, port.messageWorkAreaEntryAttempts)
        assertFalse(logs.any { it.contains("AI 启动导航[CONFIRMED]") })

        // Region refresh cannot convert the lease into an unbound business read.
        runtime.schedule(event(AccessibilityEventType.VIEW_SCROLLED))
        repeat(4) { if (scheduler.pendingCount() > 0) scheduler.runNextShortestDelay() }
        assertEquals(0, port.messageReads)
        assertTrue(submitted.isEmpty())
        active = false
        runtime.reset("test stop")
        assertNull(tasks.currentLease())
        assertTrue(submitted.isEmpty())
    }

    @Test
    fun r04bObservedDetailUsesRealWindowIdentityAndSharedMessageAdmissionWithoutSend() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            verifiedMessageWorkAreaNavigationSupported = true
            receivedGreetingsWorkflowEnabled = true
            sessionRunEnabled = true
            manualGreetingsArrivalStatus = ReceivedGreetingsPageArrivalStatus.NOT_TARGET
            observedDetailIdentityEnabled = true
            simulateStructureThenOcr = true
            ocrDebugTextByRowIndex = mapOf(1 to "PRIVATE_CHAT_BODY_SENTINEL")
            page = chatDetailSnapshot()
        }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val logs = mutableListOf<String>()
        var draftCalls = 0
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission =
                    error("Observed detail preflight must not submit traversal/send gestures")
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            onDraftConversationObserved = { _, _, _, _ -> draftCalls++; true },
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = tasks, currentRunGeneration = { 1L },
        )
        assertTrue(runtime.preparePageSelectedStartup("AI_REPLY_PRIVATE_MESSAGES"))
        startPrivateRunFixture(runtime)
        runtime.requestPageRouteObservation()
        runUntilShortestDelay(scheduler, 30) { port.observedDetailTarget != null }
        val target = requireNotNull(port.observedDetailTarget)
        assertEquals(port.page.messageListTarget?.window, target.sourceWindow())
        assertTrue(target.snapshot.chatListCandidates.isEmpty())
        assertEquals(port.page.messageListTarget?.window,
            target.copy(snapshot = target.snapshot.copy(inputFieldTarget = null)).sourceWindow())
        assertNull(target.copy(snapshot = target.snapshot.copy(pageKind = ChatPageKind.CHAT_LIST)).sourceWindow())
        assertEquals(0, port.messageReads)
        assertEquals(0, draftCalls)

        // An identity alone cannot admit reading without the original profile return receipt.
        port.observedDetailOutcome = ContactIdentityCaptureOutcome.completed(ContactRowIdentity(
            snapshotId = "observed-detail-test", temporaryUserId = "observed-visit",
            contactId = "verified-platform-id", confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
        ))
        repeat(2) { if (scheduler.pendingCount() > 0) scheduler.runNextShortestDelay() }
        assertEquals(0, port.messageReads)
        // A legacy row receipt cannot authorize this detail-origin visit.
        port.pendingIdentityReturnReinspection = true
        repeat(2) { if (scheduler.pendingCount() > 0) scheduler.runNextShortestDelay() }
        assertEquals(0, port.messageReads)
        port.observedDetailReturnPending = true
        port.page = chatDetailSnapshot(2L)
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        runUntilShortestDelay(scheduler, 40) { logs.any { it.contains("OBSERVED_PRIVATE_BUSINESS_STATUS") } }
        assertTrue(logs.any { it.contains("OBSERVED_PRIVATE_CHAT_IDENTITY_VERIFIED") })
        assertTrue(port.messageReads > 0)
        assertTrue(port.ocrAsyncReadRequests > 0)
        assertEquals(0, draftCalls)
        assertEquals(0, port.messageWorkAreaEntryAttempts)
        assertFalse(port.observedDetailReturnPending)
        assertTrue(port.pendingIdentityReturnReinspection)

        runtime.reset("test stop")
        assertNull(tasks.currentLease())
        assertNull(port.observedDetailTarget)
    }

    fun r04cObservedVisitPersistsExactRequestBeforeSharedDraftAndConfirmation() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            verifiedMessageWorkAreaNavigationSupported = true
            receivedGreetingsWorkflowEnabled = true
            sessionRunEnabled = true
            manualGreetingsArrivalStatus = ReceivedGreetingsPageArrivalStatus.NOT_TARGET
            observedDetailIdentityEnabled = true
            page = chatDetailSnapshot()
        }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val logs = mutableListOf<String>()
        val requestKey = "a".repeat(64)
        var saved: PrivateMessagesTraversalCheckpoint? = null
        val repository = object : PrivateMessagesTraversalCheckpointRepository {
            override fun load(nowEpochMs: Long) = saved
            override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) { saved = checkpoint }
            override fun clear() { saved = null }
        }
        var draftCalls = 0
        var pendingSend = false
        var receiptReturned = false
        var settledVisit: UnfinishedPrivateSession? = null
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission =
                    error("No traversal/send gesture may originate from the observation runtime")
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            privateMessagesCheckpointRepository = repository,
            observedPrivateJournalAdmitted = { _, _, _, _ -> true },
            privateReplyRequestKey = { _, _ -> requestKey },
            isConversationDraftPending = { pendingSend },
            isSendConfirmationPending = { pendingSend },
            onDraftConversationObserved = { batch, _, identity, _ ->
                val message = batch.messages.single()
                assertEquals(ChatMessageDirection.INCOMING, message.direction)
                assertEquals("PRIVATE_CHAT_BODY_SENTINEL", message.content)
                assertEquals("verified-platform-id", identity?.contactId)
                assertEquals(requestKey, saved?.unfinishedSessions?.singleOrNull()?.replyRequestKey)
                draftCalls++
                pendingSend = true
                true
            },
            privateSettledVisitReceiptMatches = { visit, receipt ->
                visit == settledVisit && receipt == "verified-send-receipt"
            },
            onRecoveredPrivateSendTransaction = { _, _, openedAt, recoveredKey ->
                if (pendingSend) {
                    assertEquals(openedAt, saved?.unfinishedSessions?.singleOrNull()?.openedAtMillis)
                    assertEquals(requestKey, recoveredKey)
                    settledVisit = requireNotNull(saved).unfinishedSessions.single()
                    pendingSend = false
                    receiptReturned = true
                    com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome(
                        com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED, "verified-send-receipt"
                    )
                } else com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome(
                    com.freedom.features.aireply.shared.reply.SendConfirmationResult.NOT_PENDING
                )
            },
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = tasks, currentRunGeneration = { 1L },
        )
        assertTrue(runtime.preparePageSelectedStartup("AI_REPLY_PRIVATE_MESSAGES"))
        startPrivateRunFixture(runtime)
        runtime.requestPageRouteObservation()
        runUntilShortestDelay(scheduler, 30) { port.observedDetailTarget != null }
        port.observedDetailOutcome = ContactIdentityCaptureOutcome.completed(ContactRowIdentity(
            snapshotId = "observed-detail-test", temporaryUserId = "observed-visit",
            contactId = "verified-platform-id", confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
        ))
        port.observedDetailReturnPending = true
        port.page = chatDetailSnapshot(2L)
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        runUntilShortestDelay(scheduler, 40) { draftCalls == 1 }
        val before = requireNotNull(saved)
        assertEquals(1, before.unfinishedSessions.size)
        assertEquals(0, port.navigateBackCalls)
        assertEquals(0, port.messageWorkAreaEntryAttempts)
        runtime.onSendConfirmationObservationRequested()
        runUntilShortestDelay(scheduler, 40) { receiptReturned }
        assertEquals(1, draftCalls)
        assertEquals(before.unfinishedSessions, requireNotNull(saved).unfinishedSessions)
        assertTrue(logs.any { it.contains("PRIVATE_COMPLETION RETURN_PENDING") })
        assertEquals(before.nextCursorKey, saved?.nextCursorKey)
        assertEquals(before.lockedUnreadSessionKeys, saved?.lockedUnreadSessionKeys)
        assertEquals("verified-send-receipt", saved?.lastSuccessfulTaskId)
        val quotaOwner = runtime.javaClass.getDeclaredField("taskOwnership").apply { isAccessible = true }
            .get(runtime) as AiReplyTaskOwnership
        assertEquals("verified-send-receipt", quotaOwner.pendingPrivateQuotaReceipt)
        assertTrue(quotaOwner.privateQuotaReturnReady)
        assertEquals(0, quotaOwner.privateSliceCompleted)
        assertFalse(logs.any { it.contains("PAIRED_QUOTA[COUNT] task=PRIVATE") })
        // A real BACK followed by independently recovered inbox evidence must count
        // the observed visit once without inventing an unread row or replaying the send.
        port.provideMessageTabPositionEvidence = true
        port.pageAfterBack = ChatPageSnapshot(
            packageName = "com.immomo.momo", activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST, scannedNodeCount = 80,
            editableInputCount = 0, messageListCount = 0, sendActionCount = 0,
            messageRelatedViewIdCount = 0, hasChatTab = true,
            messageListTarget = null, inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(sessionCandidate(completeBoundaryEvidence = true,
                unreadStatus = ChatUnreadStatus.READ, windowGeneration = 3L)), windowGeneration = 3L
        )
        runUntilShortestDelay(scheduler, 80) { port.navigateBackCalls == 1 }
        assertEquals(0, quotaOwner.privateSliceCompleted)
        runtime.onUnmatchedNavigationObserved(port.page.activityClass)
        val inspect = runtime.javaClass.getDeclaredMethod("runFullInspection").apply { isAccessible = true }
        repeat(8) {
            if (logs.none { it.contains("AI 启动导航[INBOX_ALREADY_VISIBLE]") }) inspect.invoke(runtime)
        }
        assertTrue(logs.any { it.contains("AI 私聊发送返回[INBOX_RECOVERY_VERIFIED]") })
        assertTrue(logs.any { it.contains("AI 启动导航[INBOX_ALREADY_VISIBLE]") })
        assertEquals(0, quotaOwner.privateSliceCompleted)
        assertTrue(quotaOwner.privateQuotaReturnReady)
        // Full page inspection is not the startup owner's scheduled stability sample.
        // Execute the real remaining two scheduled samples; never fake workAreaConfirmed.
        runUntilLog(scheduler, logs, "AI 启动导航[STABILITY_SAMPLE]")
        assertEquals(0, quotaOwner.privateSliceCompleted)
        runUntilLog(scheduler, logs, "AI 启动导航[CONFIRMED]")
        runUntil(scheduler, 40) { quotaOwner.privateSliceCompleted >= 1 }
        assertTrue(logs.any { it.contains("PAIRED_QUOTA[COUNT] task=PRIVATE") })
        assertTrue(logs.indexOfFirst { it.contains("AI 启动导航[CONFIRMED]") } <
            logs.indexOfFirst { it.contains("PAIRED_QUOTA[COUNT] task=PRIVATE") })
        assertEquals("Verified inbox must settle the observed reply; recent logs=${logs.takeLast(30)}",
            1, quotaOwner.privateSliceCompleted)
        assertEquals(1, logs.count { it.contains("PAIRED_QUOTA[COUNT] task=PRIVATE") })
        assertEquals(1, draftCalls)
        assertNull(quotaOwner.pendingPrivateQuotaReceipt)
        assertTrue(requireNotNull(saved).unfinishedSessions.isEmpty())
        assertTrue(logs.any { it.contains("PRIVATE_COMPLETION RETURN_VERIFIED") })
        runtime.reset("test stop")
        assertNull(tasks.currentLease())
    }

    fun m04dObservedPrivateFollowUpsFinishInOrderBeforeTraversalCompletion() {
        assertM04dPrivateFollowUp(imageConfirmed = true)
    }

    @Test
    fun m04dUnknownImageDoesNotToggleOrCompleteVisit() {
        assertM04dPrivateFollowUp(imageConfirmed = false)
    }

    @Test
    fun l07bInterceptionContinuesAfterQuietWaitAndUnconfirmedTerminal() {
        assertM04dPrivateFollowUp(imageConfirmed = true, retryInterception = true)
    }

    @Test
    fun l07bRepeatedFollowUpObservationExceptionsUseBoundedSharedBackoff() {
        assertM04dPrivateFollowUp(imageConfirmed = true, interceptionOnly = true,
            verifyObservationBackoff = true)
    }

    @Test
    fun l07bRejectedFollowUpRetryScheduleIsDiagnosedAndRetainsCheckpoint() {
        assertM04dPrivateFollowUp(imageConfirmed = true, interceptionOnly = true,
            rejectFollowUpRetrySchedule = true)
    }

    @Test
    fun l07eConfirmedVisitRetriesChildAdmissionAndCompletionCheckpointBeforeBack() {
        assertM04dPrivateFollowUp(imageConfirmed = true, retryCompletion = true)
    }

    @Test
    fun l07fCombinedChildRecoveryRejectsWrongReturnAndPreservesSingleSend() {
        assertM04dPrivateFollowUp(imageConfirmed = true, retryInterception = true,
            retryCompletion = true, verifyWrongReturn = true)
    }

    @Test
    fun deviceAcceptedInterceptionOnlySettlesOneReplyAfterOriginalChatAndInboxReturn() {
        assertM04dPrivateFollowUp(imageConfirmed = true, interceptionOnly = true)
    }

    @Test
    fun imageOnlyFollowUpNeverStartsDisabledInterception() {
        assertM04dPrivateFollowUp(imageConfirmed = true, interceptionThreshold = 0)
    }

    @Test
    fun imageDueBeforeInterceptionDoesNotTriggerLaterThresholdEarly() {
        assertM04dPrivateFollowUp(imageConfirmed = true, interceptionThreshold = 2)
    }

    @Test
    fun interceptionDueBeforeImageDoesNotWaitForLaterImageThreshold() {
        assertM04dPrivateFollowUp(imageConfirmed = true, interceptionOnly = true, imageThreshold = 2)
    }

    private fun assertM04dPrivateFollowUp(
        imageConfirmed: Boolean,
        retryInterception: Boolean = false,
        retryCompletion: Boolean = false,
        verifyWrongReturn: Boolean = false,
        interceptionOnly: Boolean = false,
        imageThreshold: Int = if (interceptionOnly) 0 else 1,
        interceptionThreshold: Int = 1,
        verifyObservationBackoff: Boolean = false,
        rejectFollowUpRetrySchedule: Boolean = false
    ) {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            verifiedMessageWorkAreaNavigationSupported = true
            receivedGreetingsWorkflowEnabled = true
            sessionRunEnabled = true
            manualGreetingsArrivalStatus = ReceivedGreetingsPageArrivalStatus.NOT_TARGET
            observedDetailIdentityEnabled = true
            page = chatDetailSnapshot()
        }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val logs = mutableListOf<String>()
        val diagnosticInputs = mutableListOf<RunDiagnosticInput>()
        val requestKey = "a".repeat(64)
        var saved: PrivateMessagesTraversalCheckpoint? = null
        var failCompletionSave = false
        var completionSaveFailures = 0
        val repository = object : PrivateMessagesTraversalCheckpointRepository {
            override fun load(nowEpochMs: Long) = saved
            override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) {
                if (failCompletionSave && checkpoint.lastSuccessfulTaskId == "verified-send-receipt") {
                    failCompletionSave = false
                    completionSaveFailures++
                    error("temporary completion checkpoint failure")
                }
                saved = checkpoint
            }
            override fun clear() { saved = null }
        }
        var draftCalls = 0
        var pendingSend = false
        var receiptReturned = false
        var settledVisit: UnfinishedPrivateSession? = null
        val ledgerRepo = com.freedom.features.aireply.domain.contact.InMemoryContactMessageLedgerRepository()
        val actions = mutableListOf<Boolean>()
        val rejectedAdmissions = mutableSetOf<Boolean>()
        var result: Boolean? = null
        var observations = 0
        var transientObservationFailures = 0
        val transactionIds = mutableListOf<String>()
        val media = object : com.freedom.features.aireply.ports.PrivateChatFollowUpPort {
            private var state = com.freedom.features.aireply.ports.PrivateChatFollowUpProgress.IDLE
            private var verified = false
            override fun beginPrivateFollowUp(
                target: com.freedom.features.aireply.ports.ChatDraftInputTarget,
                transactionId: String, interception: Boolean,
                beforeStep: (com.freedom.features.aireply.domain.contact.ContactFollowUpStep) -> Boolean,
                ownsTransaction: () -> Boolean
            ): Boolean {
                assertEquals(tasks.currentLease(), target.taskLease)
                assertTrue(ownsTransaction())
                if (retryCompletion && rejectedAdmissions.add(interception)) return false
                actions += interception
                transactionIds += transactionId
                assertTrue(beforeStep(if (interception)
                    com.freedom.features.aireply.domain.contact.ContactFollowUpStep.INTERCEPTION_SWITCH
                    else com.freedom.features.aireply.domain.contact.ContactFollowUpStep.IMAGE_SEND))
                assertTrue(ledgerRepo.loadAll().single().followUpCheckpoint?.reconciliationRequired == true)
                state = com.freedom.features.aireply.ports.PrivateChatFollowUpProgress.ACTIVE
                return true
            }
            override fun progress() = state
            override fun privateFollowUpSucceeded() = verified
            override fun observe() {
                observations++
                if (transientObservationFailures > 0) {
                    transientObservationFailures--
                    if (rejectFollowUpRetrySchedule) scheduler.rejectNextSchedule = true
                    error("temporary observation failure")
                }
                result?.let {
                    verified = it
                    result = null
                    state = com.freedom.features.aireply.ports.PrivateChatFollowUpProgress.TERMINAL
                }
            }
            override fun abort(reason: String) {
                verified = false
                state = com.freedom.features.aireply.ports.PrivateChatFollowUpProgress.TERMINAL
            }
            override fun reset(reason: String) {
                verified = false
                state = com.freedom.features.aireply.ports.PrivateChatFollowUpProgress.IDLE
            }
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission =
                    error("No traversal/send gesture may originate from the observation runtime")
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            onDiagnosticLog = diagnosticInputs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            privateMessagesCheckpointRepository = repository,
            contactMessageLedgerRepository = ledgerRepo,
            imageSendThreshold = { imageThreshold },
            messageInterceptionThreshold = { interceptionThreshold },
            privateImageResourceCount = { 1 },
            privateChatFollowUpPort = media,
            observedPrivateJournalAdmitted = { _, _, _, _ -> true },
            privateReplyRequestKey = { _, _ -> requestKey },
            isConversationDraftPending = { pendingSend },
            isSendConfirmationPending = { pendingSend },
            onDraftConversationObserved = { _, _, identity, _ ->
                assertEquals("verified-platform-id", identity?.contactId)
                assertEquals(requestKey, saved?.unfinishedSessions?.singleOrNull()?.replyRequestKey)
                draftCalls++
                pendingSend = true
                true
            },
            privateSettledVisitReceiptMatches = { visit, receipt ->
                visit == settledVisit && receipt == "verified-send-receipt"
            },
            onRecoveredPrivateSendTransaction = { _, _, openedAt, recoveredKey ->
                if (pendingSend) {
                    assertEquals(openedAt, saved?.unfinishedSessions?.singleOrNull()?.openedAtMillis)
                    assertEquals(requestKey, recoveredKey)
                    settledVisit = requireNotNull(saved).unfinishedSessions.single()
                    pendingSend = false
                    receiptReturned = true
                    com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome(
                        com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED, "verified-send-receipt"
                    )
                } else com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome(
                    com.freedom.features.aireply.shared.reply.SendConfirmationResult.NOT_PENDING
                )
            },
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = tasks, currentRunGeneration = { 1L },
        )
        assertTrue(runtime.preparePageSelectedStartup("AI_REPLY_PRIVATE_MESSAGES"))
        startPrivateRunFixture(runtime)
        runtime.requestPageRouteObservation()
        runUntilShortestDelay(scheduler, 30) { port.observedDetailTarget != null }
        port.observedDetailOutcome = ContactIdentityCaptureOutcome.completed(ContactRowIdentity(
            snapshotId = "observed-detail-test", temporaryUserId = "observed-visit",
            contactId = "verified-platform-id", confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
        ))
        port.observedDetailReturnPending = true
        port.page = chatDetailSnapshot(2L)
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        runUntilShortestDelay(scheduler, 40) { draftCalls == 1 }
        val before = requireNotNull(saved)
        assertEquals(1, before.unfinishedSessions.size)
        assertEquals(0, port.navigateBackCalls)
        assertEquals(0, port.messageWorkAreaEntryAttempts)
        runtime.onSendConfirmationObservationRequested()
        runUntilShortestDelay(scheduler, 40) { receiptReturned }
        if (interceptionOnly) {
            // 150757-156: text confirmation -> interception only -> verified
            // original chat -> ledger completion -> inbox -> one quota credit.
            // The platform child result is a controlled boundary, not a real device tap.
            val quota = runtime.javaClass.getDeclaredField("taskOwnership").apply { isAccessible = true }
                .get(runtime) as AiReplyTaskOwnership
            val lease = tasks.currentLease()
            assertEquals(listOf(true), actions)
            assertEquals("verified-send-receipt", quota.pendingPrivateQuotaReceipt)
            assertFalse(quota.privateQuotaReturnReady)
            assertEquals(0, quota.privateSliceCompleted)
            assertEquals(0, port.navigateBackCalls)
            assertEquals(1, ledgerRepo.loadAll().single().confirmedTextCount)
            assertEquals(com.freedom.features.aireply.domain.contact.ContactPendingRecoveryAction.ENABLE_INTERCEPTION,
                ledgerRepo.loadAll().single().pendingRecoveryAction)
            assertEquals(com.freedom.features.aireply.domain.contact.ContactImageSendStatus.NOT_DUE,
                ledgerRepo.loadAll().single().imageStatus)
            // Transient child observation failure and unconfirmed terminal must retry
            // the existing transaction without another AI draft, text send or quota.
            transientObservationFailures = if (verifyObservationBackoff) 7 else 1
            runUntilLog(scheduler, logs, "PRIVATE_FOLLOW_UP OBSERVATION_RETRY")
            val retryDiagnostic = diagnosticInputs.last { it.eventType == "PRIVATE_FOLLOW_UP_OBSERVATION_RETRY" }
            assertEquals("AI_REPLY_PRIVATE_MESSAGES", retryDiagnostic.taskId)
            assertEquals(transactionIds.single(), retryDiagnostic.actionId)
            assertEquals(transactionIds.single(), retryDiagnostic.traceId)
            assertEquals(1L, retryDiagnostic.requestGeneration)
            assertEquals("OBSERVE_EXCEPTION", retryDiagnostic.reason)
            if (rejectFollowUpRetrySchedule) {
                assertEquals("SCHEDULE_REJECTED_EVENT_RECHECK_ACCEPTED", retryDiagnostic.result)
                assertEquals(1, requireNotNull(saved).unfinishedSessions.size)
                assertEquals(ContactPendingRecoveryAction.ENABLE_INTERCEPTION,
                    ledgerRepo.loadAll().single().pendingRecoveryAction)
                assertTrue(logs.any {
                    it.contains("PRIVATE_FOLLOW_UP RETRY_SCHEDULE;result=REJECTED;eventRecheck=ACCEPTED")
                })
                assertTrue(scheduler.pendingCount() > 0)
                assertEquals(1, draftCalls)
                assertEquals(listOf(true), actions)
                runtime.reset("test stop")
                assertNull(tasks.currentLease())
                return
            } else assertEquals("SCHEDULE_ACCEPTED", retryDiagnostic.result)
            if (verifyObservationBackoff) {
                assertTrue(
                    logs.last { it.contains("PRIVATE_FOLLOW_UP OBSERVATION_RETRY") }.contains("delayMs=500")
                )
                val retryDelays = mutableListOf<Long>()
                repeat(6) {
                    val observationsBefore = observations
                    runUntilShortestDelay(scheduler, 20) { observations > observationsBefore }
                    val retryLog = logs.last { it.contains("PRIVATE_FOLLOW_UP OBSERVATION_RETRY") }
                    val delay = Regex("delayMs=(\\d+)").find(retryLog)?.groupValues?.get(1)?.toLong()
                    retryDelays += requireNotNull(delay)
                }
                assertEquals(listOf(1_000L, 2_000L, 5_000L, 10_000L, 30_000L, 30_000L), retryDelays)
            }
            val transaction = transactionIds.single()
            result = false
            runUntilShortestDelay(scheduler, 40) { actions.size == 2 }
            assertEquals(listOf(true, true), actions)
            assertEquals(transaction, transactionIds.last())
            assertEquals(lease, tasks.currentLease())
            assertEquals(1, draftCalls)
            assertEquals(0, port.navigateBackCalls)
            assertEquals(0, quota.privateSliceCompleted)
            assertFalse(quota.privateQuotaReturnReady)

            val original = port.page
            port.page = original.copy(chatTitleText = "Different contact")
            result = true
            runUntilLog(scheduler, logs, "PRIVATE_FOLLOW_UP RETURN_NOT_CONFIRMED")
            assertEquals(0, port.navigateBackCalls)
            assertEquals(0, quota.privateSliceCompleted)
            assertEquals(com.freedom.features.aireply.domain.contact.ContactPendingRecoveryAction.ENABLE_INTERCEPTION,
                ledgerRepo.loadAll().single().pendingRecoveryAction)
            port.page = original
            runUntilShortestDelay(scheduler, 40) { saved?.lastSuccessfulTaskId == "verified-send-receipt" && logs.any { it.contains("PRIVATE_COMPLETION RETURN_PENDING") } }
            assertEquals(com.freedom.features.aireply.domain.contact.ContactInterceptionStatus.ENABLED,
                ledgerRepo.loadAll().single().interceptionStatus)
            assertEquals(com.freedom.features.aireply.domain.contact.ContactPendingRecoveryAction.NONE,
                ledgerRepo.loadAll().single().pendingRecoveryAction)
            assertEquals(1, ledgerRepo.loadAll().single().confirmedTextCount)
            assertEquals("verified-send-receipt", saved?.lastSuccessfulTaskId)
             assertEquals(before.unfinishedSessions, requireNotNull(saved).unfinishedSessions)
            assertEquals(before.nextCursorKey, saved?.nextCursorKey)
            assertTrue(quota.privateQuotaReturnReady)
            assertEquals(0, quota.privateSliceCompleted)

            port.provideMessageTabPositionEvidence = true
            port.pageAfterBack = ChatPageSnapshot(
                packageName = "com.immomo.momo", activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST, scannedNodeCount = 80,
                editableInputCount = 0, messageListCount = 0, sendActionCount = 0,
                messageRelatedViewIdCount = 0, hasChatTab = true,
                messageListTarget = null, inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(sessionCandidate(completeBoundaryEvidence = true,
                    unreadStatus = ChatUnreadStatus.READ, windowGeneration = 3L)), windowGeneration = 3L
            )
            runUntilShortestDelay(scheduler, 80) { port.navigateBackCalls == 1 }
            assertEquals(0, quota.privateSliceCompleted)
            runtime.onUnmatchedNavigationObserved(port.page.activityClass)
            val inspect = runtime.javaClass.getDeclaredMethod("runFullInspection").apply { isAccessible = true }
            repeat(8) {
                if (logs.none { it.contains("AI 启动导航[INBOX_ALREADY_VISIBLE]") }) inspect.invoke(runtime)
            }
            assertTrue(logs.any { it.contains("AI 私聊发送返回[INBOX_RECOVERY_VERIFIED]") })
            assertEquals(0, quota.privateSliceCompleted)
            runUntilLog(scheduler, logs, "AI 启动导航[CONFIRMED]")
            runUntil(scheduler, 40) { quota.privateSliceCompleted >= 1 }
            assertTrue(logs.any { it.contains("PAIRED_QUOTA[COUNT] task=PRIVATE") })
            assertEquals(1, quota.privateSliceCompleted)
            assertEquals(1, logs.count { it.contains("PAIRED_QUOTA[COUNT] task=PRIVATE") })
            assertEquals(1, draftCalls)
            assertEquals(1, port.navigateBackCalls)
            assertNull(quota.pendingPrivateQuotaReceipt)
            assertTrue(requireNotNull(saved).unfinishedSessions.isEmpty())
            assertTrue(logs.any { it.contains("PRIVATE_COMPLETION RETURN_VERIFIED") })
            runtime.reset("test stop")
            assertNull(tasks.currentLease())
            return
        }
        if (retryCompletion) {
            assertEquals(0, port.navigateBackCalls)
            assertTrue(actions.isEmpty())
            runUntilShortestDelay(scheduler, 40) { actions == listOf(false) }
        }
        assertEquals(listOf(false), actions)
        assertEquals(1, draftCalls)
        assertEquals(1, requireNotNull(saved).unfinishedSessions.size)
        assertEquals(0, port.navigateBackCalls)
        result = imageConfirmed
        if (interceptionThreshold != 1) {
            assertTrue(imageConfirmed)
            runUntilShortestDelay(scheduler, 40) { saved?.lastSuccessfulTaskId == "verified-send-receipt" && logs.any { it.contains("PRIVATE_COMPLETION RETURN_PENDING") } }
            val state = ledgerRepo.loadAll().single()
            assertEquals(listOf(false), actions)
            assertEquals(1, state.confirmedTextCount)
            assertEquals(com.freedom.features.aireply.domain.contact.ContactImageSendStatus.SENT_CONFIRMED, state.imageStatus)
            assertEquals(com.freedom.features.aireply.domain.contact.ContactInterceptionStatus.NOT_DUE, state.interceptionStatus)
            assertEquals(com.freedom.features.aireply.domain.contact.ContactPendingRecoveryAction.NONE, state.pendingRecoveryAction)
            assertFalse(logs.any { it.contains("PRIVATE_FOLLOW_UP BEGIN;action=ENABLE_INTERCEPTION") })
            assertEquals("verified-send-receipt", saved?.lastSuccessfulTaskId)
             assertEquals(before.unfinishedSessions, requireNotNull(saved).unfinishedSessions)
            assertEquals(before.nextCursorKey, saved?.nextCursorKey)
            assertEquals(1, draftCalls)
            runtime.reset("test stop")
            assertNull(tasks.currentLease())
            return
        }
        runUntilShortestDelay(scheduler, 30) {
            actions.size == 2 || logs.any { it.contains("PRIVATE_FOLLOW_UP RESULT_UNCONFIRMED") }
        }
        if (!imageConfirmed) {
            assertEquals(listOf(false), actions)
            assertEquals(1, requireNotNull(saved).unfinishedSessions.size)
            assertEquals(0, port.navigateBackCalls)
            assertEquals(com.freedom.features.aireply.domain.contact.ContactPendingRecoveryAction.SEND_IMAGE,
                ledgerRepo.loadAll().single().pendingRecoveryAction)
        } else {
            assertEquals(listOf(false, true), actions)
            assertTrue(logs.any { it.contains("PRIVATE_FOLLOW_UP BEGIN;action=SEND_IMAGE") })
            assertTrue(logs.any { it.contains("PRIVATE_FOLLOW_UP CONFIRMED;action=SEND_IMAGE") })
            assertTrue(logs.any { it.contains("PRIVATE_FOLLOW_UP BEGIN;action=ENABLE_INTERCEPTION") })
            assertEquals(1, requireNotNull(saved).unfinishedSessions.size)
            assertEquals(0, port.navigateBackCalls)
            assertEquals(com.freedom.features.aireply.domain.contact.ContactImageSendStatus.SENT_CONFIRMED,
                ledgerRepo.loadAll().single().imageStatus)
            if (retryInterception) {
                val beforeWait = observations
                transientObservationFailures = 1
                // No accessibility event is necessary for the retry after a transient read failure.
                runUntilShortestDelay(scheduler, 30) { observations >= beforeWait + 2 }
                assertTrue(logs.any { it.contains("PRIVATE_FOLLOW_UP OBSERVATION_RETRY") })
                assertEquals(listOf(false, true), actions)
                val lease = tasks.currentLease()
                val transactionId = transactionIds.last()
                result = false
                runUntilShortestDelay(scheduler, 40) { actions.size == 3 }
                assertEquals(listOf(false, true, true), actions)
                assertEquals(transactionId, transactionIds.last())
                assertEquals(lease, tasks.currentLease())
                assertEquals(1, draftCalls)
                assertEquals(0, port.navigateBackCalls)
                assertTrue(logs.any { it.contains("INTERCEPTION_RECONCILE_RESTART") })
            }
            if (retryCompletion) failCompletionSave = true
            if (verifyWrongReturn) {
                val original = port.page
                val lease = tasks.currentLease()
                port.page = original.copy(chatTitleText = "Different contact")
                result = true
                runUntilShortestDelay(scheduler, 30) {
                    logs.any { it.contains("PRIVATE_FOLLOW_UP RETURN_NOT_CONFIRMED") }
                }
                assertEquals(0, port.navigateBackCalls)
                assertEquals(1, requireNotNull(saved).unfinishedSessions.size)
                assertEquals(0, completionSaveFailures)
                assertEquals(lease, tasks.currentLease())
                assertEquals(com.freedom.features.aireply.domain.contact.ContactPendingRecoveryAction.ENABLE_INTERCEPTION,
                    ledgerRepo.loadAll().single().pendingRecoveryAction)
                // Only the original chat may retire the child. No new gesture,
                // draft or adapter begin should be necessary after it reappears.
                port.page = original
            } else result = true
            if (retryCompletion) {
                runUntilShortestDelay(scheduler, 30) { completionSaveFailures == 1 }
                assertEquals(0, port.navigateBackCalls)
                assertEquals(1, requireNotNull(saved).unfinishedSessions.size)
                assertTrue(logs.any { it.contains("PRIVATE_COMPLETION CHECKPOINT_RETRY") })
            }
            runUntilShortestDelay(scheduler, 30) { saved?.lastSuccessfulTaskId == "verified-send-receipt" && logs.any { it.contains("PRIVATE_COMPLETION RETURN_PENDING") } }
            assertTrue(logs.any { it.contains("PRIVATE_FOLLOW_UP CONFIRMED;action=ENABLE_INTERCEPTION") })
            assertEquals(com.freedom.features.aireply.domain.contact.ContactInterceptionStatus.ENABLED,
                ledgerRepo.loadAll().single().interceptionStatus)
            assertEquals(com.freedom.features.aireply.domain.contact.ContactPendingRecoveryAction.NONE,
                ledgerRepo.loadAll().single().pendingRecoveryAction)
            assertEquals(before.nextCursorKey, saved?.nextCursorKey)
            assertEquals("verified-send-receipt", saved?.lastSuccessfulTaskId)
             assertEquals(before.unfinishedSessions, requireNotNull(saved).unfinishedSessions)
            if (retryCompletion) {
                assertEquals(setOf(false, true), rejectedAdmissions)
                assertEquals(if (retryInterception) listOf(false, true, true) else listOf(false, true), actions)
                assertEquals(1, ledgerRepo.loadAll().single().confirmedTextCount)
                val returned = ChatPageSnapshot(
                    packageName = "com.immomo.momo", activityClass = "MaintabActivity",
                    pageKind = ChatPageKind.CHAT_LIST, scannedNodeCount = 80,
                    editableInputCount = 0, messageListCount = 0, sendActionCount = 0,
                    messageRelatedViewIdCount = 0, hasChatTab = true,
                    messageListTarget = null, inputFieldTarget = null,
                    chatListViewport = ScreenRect(0, 120, 720, 1480),
                    chatListCandidates = listOf(sessionCandidate(completeBoundaryEvidence = true,
                        unreadStatus = ChatUnreadStatus.READ)), windowGeneration = 1L
                )
                port.pageAfterBack = returned
                runUntilShortestDelay(scheduler, 40) { port.navigateBackCalls > 0 }
                assertEquals(1, port.navigateBackCalls)
                assertEquals(ChatPageKind.CHAT_LIST, port.page.pageKind)
                assertEquals("AI_REPLY_PRIVATE_MESSAGES", tasks.currentLease()?.taskId)
                assertFalse(logs.any { it.contains("PAIRED_QUOTA[COUNT] task=PRIVATE") })
            }
        }
        assertEquals(1, draftCalls)
        runtime.reset("test stop")
        assertNull(tasks.currentLease())
    }

    @Test
    fun r03e3ObservedUnknownKeepsReadOnlyBackoffAndCompletesWithoutPageRecovery() {
        assertR03e3ObservedUnknown()
    }

    @Test
    fun r03e3UnknownWithChangedLiveChatStillRequestsOriginalPageRecovery() {
        assertR03e3ObservedUnknown(changeChat = true)
    }

    @Test
    fun r03e3UserStopCancelsProofOnlyRetry() {
        assertR03e3ObservedUnknown(stopAfterUnknown = true)
    }

    private fun assertR03e3ObservedUnknown(changeChat: Boolean = false, stopAfterUnknown: Boolean = false) {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            verifiedMessageWorkAreaNavigationSupported = true
            receivedGreetingsWorkflowEnabled = true
            sessionRunEnabled = true
            manualGreetingsArrivalStatus = ReceivedGreetingsPageArrivalStatus.NOT_TARGET
            observedDetailIdentityEnabled = true
            simulateStructureThenOcr = true
            ocrDebugTextByRowIndex = mapOf(1 to "PRIVATE_CHAT_BODY_SENTINEL")
            page = chatDetailSnapshot()
        }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val logs = mutableListOf<String>()
        val requestKey = "a".repeat(64)
        var saved: PrivateMessagesTraversalCheckpoint? = null
        val repository = object : PrivateMessagesTraversalCheckpointRepository {
            override fun load(nowEpochMs: Long) = saved
            override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) { saved = checkpoint }
            override fun clear() { saved = null }
        }
        var draftCalls = 0
        var pendingSend = false
        var receiptReturned = false
        var confirmationCalls = 0
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission =
                    error("No traversal/send gesture may originate from the observation runtime")
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            privateMessagesCheckpointRepository = repository,
            observedPrivateJournalAdmitted = { _, _, _, _ -> true },
            privateReplyRequestKey = { _, _ -> requestKey },
            isConversationDraftPending = { pendingSend },
            isSendConfirmationPending = { pendingSend },
            onDraftConversationObserved = { _, _, identity, _ ->
                assertEquals("verified-platform-id", identity?.contactId)
                assertEquals(requestKey, saved?.unfinishedSessions?.singleOrNull()?.replyRequestKey)
                draftCalls++
                pendingSend = true
                true
            },
            onRecoveredPrivateSendTransaction = { _, _, openedAt, _ ->
                if (pendingSend) {
                    assertEquals(openedAt, saved?.unfinishedSessions?.singleOrNull()?.openedAtMillis)
                    confirmationCalls++
                    if (confirmationCalls <= 2) {
                        // Change the real surface after OCR validation, during the
                        // external matcher callback; the old snapshot is not sufficient.
                        if (changeChat) port.page = port.page.copy(chatTitleText = "与Another Contact对话")
                        com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome(
                            com.freedom.features.aireply.shared.reply.SendConfirmationResult.UNKNOWN
                        )
                    } else {
                        pendingSend = false
                        receiptReturned = true
                        com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome(
                            com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED, "verified-send-receipt"
                        )
                    }
                } else com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome(
                    com.freedom.features.aireply.shared.reply.SendConfirmationResult.NOT_PENDING
                )
            },
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = tasks, currentRunGeneration = { 1L },
        )
        assertTrue(runtime.preparePageSelectedStartup("AI_REPLY_PRIVATE_MESSAGES"))
        startPrivateRunFixture(runtime)
        runtime.requestPageRouteObservation()
        runUntilShortestDelay(scheduler, 30) { port.observedDetailTarget != null }
        port.observedDetailOutcome = ContactIdentityCaptureOutcome.completed(ContactRowIdentity(
            snapshotId = "observed-detail-test", temporaryUserId = "observed-visit",
            contactId = "verified-platform-id", confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
        ))
        port.observedDetailReturnPending = true
        port.page = chatDetailSnapshot(2L)
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        runUntilShortestDelay(scheduler, 40) { draftCalls == 1 }
        val before = requireNotNull(saved)
        assertEquals(1, before.unfinishedSessions.size)
        assertEquals(0, port.navigateBackCalls)
        assertEquals(0, port.messageWorkAreaEntryAttempts)
        val beforeUnknown = logs.size
        val beforeReads = port.ocrAsyncReadRequests
        runtime.onSendConfirmationObservationRequested()
        if (changeChat) {
            runUntilShortestDelay(scheduler, 80) {
                logs.drop(beforeUnknown).any { it.contains("PAUSED_CHECKPOINT_SAVED") &&
                    it.contains("SEND_CONFIRMATION_UNKNOWN") }
            }
            assertFalse(logs.drop(beforeUnknown).any { it.contains("UNKNOWN_PROOF_ONLY") })
            assertEquals(1, confirmationCalls)
            assertEquals(1, draftCalls)
            assertTrue(pendingSend)
            assertEquals(0, port.navigateBackCalls)
            assertFalse(receiptReturned)
            runtime.reset("test stop")
            assertNull(tasks.currentLease())
            return
        }
        runUntilShortestDelay(scheduler, 80) {
            logs.drop(beforeUnknown).any { it.contains("UNKNOWN_PROOF_ONLY") }
        }
        assertTrue(scheduler.hasPendingDelay(500L))
        assertEquals(1, confirmationCalls)
        assertEquals(before.unfinishedSessions, saved?.unfinishedSessions)
        assertEquals(0, port.navigateBackCalls)
        if (stopAfterUnknown) {
            runtime.reset("user stopped")
            assertFalse(scheduler.hasPendingDelay(500L))
            assertNull(tasks.currentLease())
            assertEquals(1, confirmationCalls)
            assertFalse(receiptReturned)
            return
        }
        runUntilShortestDelay(scheduler, 80) {
            logs.drop(beforeUnknown).any { it.contains("reason=SEND_CONFIRMATION_EVIDENCE_UNAVAILABLE") &&
                it.contains("attempt=2") && it.contains("delayMs=1000") }
        }
        assertTrue(scheduler.hasPendingDelay(1_000L))
        assertEquals(2, confirmationCalls)
        assertTrue(port.ocrAsyncReadRequests > beforeReads)
        assertEquals(0, port.navigateBackCalls)
        assertFalse(logs.drop(beforeUnknown).any { it.contains("PAUSED_CHECKPOINT_SAVED") ||
            it.contains("AI 发送恢复[RECOVERY_VERIFIED]") })
        // SharedRuntimeTestScheduler orders relative delays, not absolute deadlines. A periodic
        // shorter observation can starve a queued 1000ms task in this fixture.
        // Advance the already asserted proof-only timer explicitly, then drain
        // its fresh page/OCR callbacks without injecting a new observation.
        val readsBeforeThirdProof = port.ocrAsyncReadRequests
        scheduler.runNextWithDelay(1_000L)
        runUntilShortestDelay(scheduler, 80) { receiptReturned }
        assertTrue(port.ocrAsyncReadRequests > readsBeforeThirdProof)
        assertFalse(logs.drop(beforeUnknown).any { it.contains("PAUSED_CHECKPOINT_SAVED") ||
            it.contains("AI 发送恢复[RECOVERY_VERIFIED]") })
        assertEquals(3, confirmationCalls)
        assertEquals(1, draftCalls)
        assertEquals(before.unfinishedSessions, requireNotNull(saved).unfinishedSessions)
        assertTrue(logs.any { it.contains("PRIVATE_COMPLETION RETURN_PENDING") })
        assertEquals(0, port.navigateBackCalls)
        assertEquals(before.nextCursorKey, saved?.nextCursorKey)
        assertEquals(before.lockedUnreadSessionKeys, saved?.lockedUnreadSessionKeys)
        assertEquals("verified-send-receipt", saved?.lastSuccessfulTaskId)
        runtime.reset("test stop")
        assertNull(tasks.currentLease())
    }

    @Test
    fun pageSelectedPrivateStartupRunsOriginalWorkAreaProofBeforeFirstGesture() {
        val scheduler = SharedRuntimeTestScheduler()
        val inbox = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(sessionCandidate(
                unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.UNREAD,
                completeBoundaryEvidence = true
            )),
            windowGeneration = 1L
        )
        val port = FakeChatPort().apply {
            provideMessageTabPositionEvidence = true
            verifiedMessageWorkAreaNavigationSupported = true
            receivedGreetingsWorkflowEnabled = true
            sessionRunEnabled = true
            page = inbox
        }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val logs = mutableListOf<String>()
        val submittedCommands = mutableListOf<GestureIntentRequest>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                    assertTrue(logs.any { it.contains("AI 启动导航[CONFIRMED]") })
                    assertEquals("AI_REPLY_PRIVATE_MESSAGES", tasks.activeTaskId())
                    submittedCommands += command
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = tasks, currentRunGeneration = { 1L },
        )

        assertTrue(runtime.preparePageSelectedStartup("AI_REPLY_PRIVATE_MESSAGES"))
        assertNull(tasks.currentLease())
        runtime.requestPageRouteObservation()
        // No target event or presentation refresh is required to start.
        runUntilShortestDelay(scheduler, 20) { logs.any { it.contains("AI 启动导航[INBOX_ALREADY_VISIBLE]") } }
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", tasks.activeTaskId())
        assertTrue(submittedCommands.isEmpty())
        // A second route observation must not restart the original verification.
        runtime.requestPageRouteObservation()
        runUntilShortestDelay(scheduler, 80) {
            submittedCommands.any {
                (it.intent as? GestureIntent.VerticalSwipe)?.direction == VerticalSwipeDirection.UP
            }
        }

        val directions = submittedCommands.mapNotNull {
            (it.intent as? GestureIntent.VerticalSwipe)?.direction
        }
        val firstUpwardSwipe = directions.indexOfFirst { it == VerticalSwipeDirection.UP }
        assertEquals("首个列表滑动必须直接搜索已读边界", 0, firstUpwardSwipe)
        assertTrue(directions.none { it == VerticalSwipeDirection.DOWN })
        assertEquals(1, logs.count { it.contains("AI 启动导航[WAITING]") })
        assertEquals(0, port.messageWorkAreaEntryAttempts)
        assertFalse(logs.any { it.contains("启动顶部定位") })
        assertTrue(logs.any { it.contains("启动准入[UNREAD_LOCKING]") })
    }

    @Test
    fun startupUnknownUnreadStateIsCheckedInCurrentViewportWithoutProbeSwipe() {
        val scheduler = SharedRuntimeTestScheduler()
        val inbox = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(sessionCandidate(
                unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.UNKNOWN,
                completeBoundaryEvidence = true
            )),
            windowGeneration = 1L
        )
        val port = FakeChatPort().apply {
            provideMessageTabPositionEvidence = true
            sessionRunEnabled = true
            page = inbox
        }
        val logs = mutableListOf<String>()
        val submittedCommands = mutableListOf<GestureIntentRequest>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                    submittedCommands += command
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        runUntilLog(scheduler, logs, "AI Reply 启动准入[UNREAD_STATE_UNKNOWN]")

        val directions = submittedCommands.mapNotNull {
            (it.intent as? GestureIntent.VerticalSwipe)?.direction
        }
        assertTrue("UNKNOWN 不得授权任何探测滑动", directions.isEmpty())
        assertFalse(logs.any { it.contains("启动顶部定位") })
        assertTrue(logs.any { it.contains("当前已确认列表视口存在 UNKNOWN") })
        assertFalse(scheduler.hasPendingDelay(1_200L))
        assertFalse(scheduler.hasPendingDelay(30_000L))
    }

    @Test
    fun startupNoUnreadConfirmsReadViewportWithoutAdmissionSwipe() {
        val scheduler = SharedRuntimeTestScheduler()
        val inbox = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(sessionCandidate(
                unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.READ,
                completeBoundaryEvidence = true
            )),
            windowGeneration = 1L
        )
        val port = FakeChatPort().apply {
            provideMessageTabPositionEvidence = true
            sessionRunEnabled = true
            page = inbox
        }
        val logs = mutableListOf<String>()
        val submittedCommands = mutableListOf<GestureIntentRequest>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                    submittedCommands += command
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        runUntilLog(scheduler, logs, "AI Reply 启动准入[UNREAD_BOUNDARY_CONFIRMED]")

        val directions = submittedCommands.mapNotNull {
            (it.intent as? GestureIntent.VerticalSwipe)?.direction
        }
        // A READ viewport is a scan origin, not a completion proof. No gesture
        // was required to establish it, and exhaustion remains unverified.
        assertEquals(emptyList<VerticalSwipeDirection>(), directions)
        assertFalse(logs.any { it.contains("NO_UNREAD_AT_CONFIRMED_TOP") })
        assertFalse(logs.any { it.contains("底部边界经延迟独立快照复核通过") })
    }

    @Test
    fun startupWaitsForMainActivityThenVerifiesMessageTabBeforeUnreadAdmission() {
        val scheduler = SharedRuntimeTestScheduler()
        val splash = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.SplashActivity",
            pageKind = ChatPageKind.UNKNOWN,
            scannedNodeCount = 12,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = false,
            messageListTarget = null,
            inputFieldTarget = null,
            windowGeneration = 4L
        )
        val mainFeed = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.NON_CHAT,
            scannedNodeCount = 60,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            screenBounds = ScreenRect(0, 0, 720, 1600),
            sessionListNavigationTarget = testNavigationTarget(
                "com.immomo.momo.maintab.MaintabActivity",
                generation = 5L
            ),
            windowGeneration = 5L
        )
        val inbox = mainFeed.copy(
            pageKind = ChatPageKind.CHAT_LIST,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(
                sessionCandidate(
                    unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.READ,
                    completeBoundaryEvidence = true,
                    windowGeneration = 5L
                )
            )
        )
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            verifiedMessageWorkAreaNavigationSupported = true
            provideMessageTabPositionEvidence = true
            page = splash
            pageAfterMessageWorkAreaEntry = inbox
        }
        val logs = mutableListOf<String>()
        val gestures = mutableListOf<GestureKind>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                    gestures += command.kind
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        assertTrue(logs.any { it.contains("AI 启动导航[RETRY]") })
        assertEquals("Activity 尚未就绪时不得暂停，也不得提交手势", 0, gestures.size)

        // The application finishes initializing and exposes the main-tab host.
        port.page = mainFeed
        scheduler.runNextWithDelay(400L)
        assertEquals(1, port.messageWorkAreaEntryAttempts)
        assertTrue(logs.any { it.contains("AI 启动导航[TAP_SUBMITTED]") })
        assertTrue("点击后必须等待新鲜快照和位置验证", gestures.isEmpty())

        scheduler.runNextWithDelay(900L)
        assertTrue(logs.any { it.contains("AI 启动导航[POSITION_CONFIRMED]") })
        assertTrue("位置验证后仍须等待连续稳定快照", gestures.isEmpty())

        scheduler.runNextWithDelay(300L)
        assertTrue(gestures.isEmpty())
        scheduler.runNextWithDelay(300L)

        assertTrue(logs.any { it.contains("AI 启动导航[CONFIRMED]") })
        runUntilLog(scheduler, logs, "AI Reply 启动准入[UNREAD_BOUNDARY_CONFIRMED]")
        assertTrue("已读边界确认无需任何探测手势", gestures.isEmpty())
        assertFalse(logs.any { it.contains("NO_UNREAD_AT_CONFIRMED_TOP") })
    }


    @Test
    fun p4StartupRecoveryReverifiesThreeSamplesWithoutRefundingUnconfirmedTap() {
        val scheduler = SharedRuntimeTestScheduler()
        val feed = feedWithMessageTabAtGenerationFive()
        val inbox = feed.copy(
            pageKind = ChatPageKind.CHAT_LIST,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(sessionCandidate(completeBoundaryEvidence = true, windowGeneration = 5L))
        )
        val port = FakeChatPort().apply {
            page = feed
            provideMessageTabPositionEvidence = true
            captureMessageWorkAreaGestureOutcome = true
        }
        val logs = mutableListOf<String>()
        var confirmations = 0
        val coordinator = AiReplyStartupReadinessCoordinator(
            scheduler = scheduler,
            chatPagePort = port,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            isSessionRunStarted = { true },
            inspectFreshPageSnapshot = port::inspectChatPage,
            isMessageViewportPositionedAgainstTab = { _, _, _ -> true },
            hasRelevantMessageStructureDelta = { _, _, _, _ -> true },
            onConfirmed = { confirmations++ },
            onTimedOut = {},
            onLog = logs::add
        )
        coordinator.resetForRun(sessionStarted = true)
        coordinator.beginVerification()
        assertEquals(1, port.messageWorkAreaEntryAttempts)
        coordinator.suspendForPageRecovery()
        assertFalse(scheduler.hasPendingDelay(900L))
        port.messageWorkAreaOutcomeCallbacks[0](MessageWorkAreaNavigationOutcome.DEFERRED_NOT_DISPATCHED)
        assertTrue(coordinator.resumeAfterPageRecovery())
        assertEquals(1, port.messageWorkAreaEntryAttempts)
        assertFalse(coordinator.workAreaConfirmed)
        port.page = inbox
        scheduler.runNextWithDelay(400L)
        assertEquals(0, confirmations)
        scheduler.runNextWithDelay(300L)
        assertEquals(0, confirmations)
        scheduler.runNextWithDelay(300L)
        assertEquals(1, confirmations)
        assertTrue(coordinator.workAreaConfirmed)
        assertEquals(1, port.messageWorkAreaEntryAttempts)
    }

    @Test
    fun startupQuietWaitDoesNotSubmitMessageTabGestureUntilExistingGateOpens() {
        val scheduler = SharedRuntimeTestScheduler()
        val feed = feedWithMessageTabAtGenerationFive()
        val port = FakeChatPort().apply {
            page = feed
            provideMessageTabPositionEvidence = true
            captureMessageWorkAreaGestureOutcome = true
        }
        val logs = mutableListOf<String>()
        var quietRemaining = 5_000L
        val coordinator = AiReplyStartupReadinessCoordinator(
            scheduler = scheduler,
            chatPagePort = port,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            isSessionRunStarted = { true },
            inspectFreshPageSnapshot = port::inspectChatPage,
            isMessageViewportPositionedAgainstTab = { _, _, _ -> true },
            hasRelevantMessageStructureDelta = { _, _, _, _ -> true },
            onConfirmed = {},
            onTimedOut = {},
            onLog = logs::add,
            foregroundQuietRemainingMs = { quietRemaining }
        )
        coordinator.resetForRun(sessionStarted = true)
        coordinator.beginVerification()
        assertEquals(0, port.messageWorkAreaEntryAttempts)
        scheduler.runNextWithDelay(400L)
        assertEquals(0, port.messageWorkAreaEntryAttempts)
        assertTrue(scheduler.hasPendingDelay(400L))
        quietRemaining = 0L
        scheduler.runNextWithDelay(400L)
        assertEquals(1, port.messageWorkAreaEntryAttempts)
        assertTrue(scheduler.hasPendingDelay(900L))
    }

    @Test
    fun deferredMessageTabGestureDoesNotConsumeTapLimitOrAcceptOldCallback() {
        val scheduler = SharedRuntimeTestScheduler()
        val feed = feedWithMessageTabAtGenerationFive()
        val port = FakeChatPort().apply {
            page = feed
            provideMessageTabPositionEvidence = true
            captureMessageWorkAreaGestureOutcome = true
        }
        val logs = mutableListOf<String>()
        val coordinator = AiReplyStartupReadinessCoordinator(
            scheduler = scheduler,
            chatPagePort = port,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            isSessionRunStarted = { true },
            inspectFreshPageSnapshot = port::inspectChatPage,
            isMessageViewportPositionedAgainstTab = { _, _, _ -> true },
            hasRelevantMessageStructureDelta = { _, _, _, _ -> true },
            onConfirmed = {},
            onTimedOut = {},
            onLog = logs::add
        )
        coordinator.resetForRun(sessionStarted = true)
        coordinator.beginVerification()
        assertEquals(1, port.messageWorkAreaEntryAttempts)
        assertTrue(scheduler.hasPendingDelay(900L))

        port.messageWorkAreaOutcomeCallbacks[0](MessageWorkAreaNavigationOutcome.DEFERRED_NOT_DISPATCHED)
        assertTrue(logs.any { it.contains("GESTURE_DEFERRED") })
        assertTrue(scheduler.hasPendingDelay(400L))
        scheduler.runNextWithDelay(400L)
        assertEquals("未派发的点击不应耗尽一次导航额度", 2, port.messageWorkAreaEntryAttempts)

        // An old callback cannot invalidate the new attempt's pending confirmation.
        port.messageWorkAreaOutcomeCallbacks[0](MessageWorkAreaNavigationOutcome.DEFERRED_NOT_DISPATCHED)
        assertTrue(scheduler.hasPendingDelay(900L))
        port.messageWorkAreaOutcomeCallbacks[1](MessageWorkAreaNavigationOutcome.UNCONFIRMED)
        scheduler.runNextWithDelay(900L)
        scheduler.runNextWithDelay(400L)
        assertEquals("结果不确定的点击仍应保留一次点击上限", 2, port.messageWorkAreaEntryAttempts)
    }

    @Test
    fun unknownEventsDoNotAccumulateIntoTaskArbitration() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.UNKNOWN),
            eventWithOrigin(AccessibilityEventType.VIEW_CLICKED, InputOrigin.UNKNOWN),
            eventWithOrigin(AccessibilityEventType.VIEW_LONG_CLICKED, InputOrigin.UNKNOWN)
            )
        )
    }

    

    

    @Test
    fun unknownClickDuringStartupDoesNotDeferPageReadiness() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_CLICKED, InputOrigin.UNKNOWN),
            eventWithOrigin(AccessibilityEventType.VIEW_CLICKED, InputOrigin.UNKNOWN)
            )
        )
    }

    @Test
    fun unknownStartupPageEventsDoNotCreateLegacyHold() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_TEXT_CHANGED, InputOrigin.UNKNOWN),
            eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.UNKNOWN)
            )
        )
    }

    @Test
    fun unknownClickDoesNotControlStartupPageEligibility() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_CLICKED, InputOrigin.UNKNOWN)
            )
        )
    }

    @Test
    fun threeUnknownClicksDoNotTriggerTaskProtection() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_CLICKED, InputOrigin.UNKNOWN),
            eventWithOrigin(AccessibilityEventType.VIEW_CLICKED, InputOrigin.UNKNOWN),
            eventWithOrigin(AccessibilityEventType.VIEW_CLICKED, InputOrigin.UNKNOWN)
            )
        )
    }

    @Test
    fun singleUnknownScrollDoesNotChangeTaskOwnership() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.UNKNOWN)
            )
        )
    }

    @Test
    fun pageStructureObservationDoesNotDependOnMessageTabRecoveryGuard() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.UNKNOWN),
            eventWithOrigin(AccessibilityEventType.WINDOW_CONTENT_CHANGED, InputOrigin.UNKNOWN)
            )
        )
    }

    @Test
    fun changedPageContextIsHandledByFreshPageInspection() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.PHYSICAL_USER),
            eventWithOrigin(AccessibilityEventType.WINDOW_STATE_CHANGED, InputOrigin.UNKNOWN)
            )
        )
    }

    @Test
    fun missingPageEvidenceDoesNotCreateAnInteractionArbitrationState() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.UNKNOWN),
            eventWithOrigin(AccessibilityEventType.VIEW_SELECTED, InputOrigin.UNKNOWN)
            )
        )
    }

    @Test
    fun physicalScrollNeverExecutesNavigationGesture() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.PHYSICAL_USER)
            )
        )
    }

    @Test
    fun externalInjectedClickDoesNotChangeTaskOwnership() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_CLICKED, InputOrigin.EXTERNAL_INJECTED)
            )
        )
    }

    @Test
    fun externalInjectedNonClickDoesNotChangeTaskOwnership() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.EXTERNAL_INJECTED)
            )
        )
    }

    @Test
    fun returningToInboxIsResolvedByPageStructureOnly() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.WINDOW_STATE_CHANGED, InputOrigin.PHYSICAL_USER),
            eventWithOrigin(AccessibilityEventType.VIEW_CLICKED, InputOrigin.UNKNOWN)
            )
        )
    }

    @Test
    fun delayedScrollEventDoesNotTriggerInteractionArbitration() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.UNKNOWN),
            eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.SELF_INJECTED)
            )
        )
    }

    @Test
    fun unavailableSafeSwipeViewportIsRecomputedUntilAFreshGestureCanBeSubmitted() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(
            unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.READ
        )
        val viewport = ScreenRect(0, 120, 720, 1480)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = viewport,
                chatListCandidates = listOf(candidate)
            )
            // Simulate the floating control temporarily covering too much of the list, then
            // disappearing. The runtime must reacquire and resolve again rather than pause.
            sessionSwipeViewportResults = List<ScreenRect?>(9) { null } + viewport
        }
        val logs = ArrayList<String>()
        var pendingGestureListener: GestureExecutionListener? = null
        var pendingGestureRequest: GestureIntentRequest? = null
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    pendingGestureRequest = command
                    pendingGestureListener = listener
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        runUntil(scheduler, 40) { pendingGestureListener != null }

        assertEquals(10, port.sessionSwipeViewportResolutions)
        assertTrue(pendingGestureRequest?.intent is GestureIntent.VerticalSwipe)
        assertEquals(
            viewport,
            (pendingGestureRequest?.intent as GestureIntent.VerticalSwipe).viewport
        )
        assertTrue(logs.any { it.contains("SAFE_VIEWPORT_RETRY") && it.contains("不暂停遍历") })
        assertTrue(logs.any { it.contains("SAFE_VIEWPORT_RECALCULATE") })
        assertTrue(logs.any { it.contains("第 9 次重新采集；5000ms 后重新计算") })
        assertFalse(logs.any { it.contains("已暂停：排除 mf_view") })
        assertFalse(logs.any { it.contains("AI 会话管理已暂停：") })
    }

    @Test
    fun manualClickDoesNotCreateASecondTaskPreemptionPath() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_CLICKED, InputOrigin.PHYSICAL_USER),
            eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.SELF_INJECTED)
            )
        )
    }

    @Test
    fun clickLikeEventsNeverCreateManualTaskPreemption() {
        assertLegacySignalsDoNotControlPageSelectedTask(
            listOf(
            eventWithOrigin(AccessibilityEventType.VIEW_CLICKED, InputOrigin.PHYSICAL_USER),
            eventWithOrigin(AccessibilityEventType.VIEW_LONG_CLICKED, InputOrigin.PHYSICAL_USER),
            eventWithOrigin(AccessibilityEventType.VIEW_CONTEXT_CLICKED, InputOrigin.PHYSICAL_USER),
            eventWithOrigin(AccessibilityEventType.VIEW_SELECTED, InputOrigin.PHYSICAL_USER)
            )
        )
    }

    @Test
    fun messageTabPositionFingerprintIgnoresLiveRowsButTracksNavigationAndViewportGeometry() {
        val messageTab = SessionListNavigationTarget(
            nodeTarget = NodeTarget(
                window = WindowRef("com.immomo.momo", "com.immomo.momo.maintab.MaintabActivity", 1L, 41),
                path = NodePath(listOf(0, 2, 1)),
                expectedViewId = "com.immomo.momo:id/maintab_layout_chat",
                expectedClassName = "android.widget.FrameLayout"
            ),
            bounds = ScreenRect(288, 1486, 432, 1600)
        )
        val base = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 156, 720, 1486),
            screenBounds = ScreenRect(0, 0, 720, 1600),
            sessionListNavigationTarget = messageTab
        )
        val changedMessageRows = base.copy(
            chatListCandidates = listOf(sessionCandidate(nameText = "Different Contact")),
            chatListUnreadDiagnostics = ChatListUnreadDiagnostics(statusNewNodeCount = 4)
        )
        val movedViewport = base.copy(chatListViewport = ScreenRect(0, 180, 720, 1486))
        val movedMessageTab = base.copy(
            sessionListNavigationTarget = messageTab.copy(bounds = ScreenRect(288, 1470, 432, 1600))
        )

        val anotherBottomTab = base.copy(
            pageKind = ChatPageKind.NON_CHAT,
            chatListViewport = null
        )

        assertEquals(base.messageTabContextPositionKey(), anotherBottomTab.messageTabContextPositionKey())
        assertEquals(base.messageTabPositionKey(), changedMessageRows.messageTabPositionKey())
        assertFalse(base.messageTabPositionKey() == movedViewport.messageTabPositionKey())
        assertFalse(base.messageTabPositionKey() == movedMessageTab.messageTabPositionKey())
        assertEquals(null, anotherBottomTab.messageTabPositionKey())
    }

    @Test
    fun chatPageStableKeyIncludesWindowGeneration() {
        assertFalse(
            chatDetailSnapshot(windowGeneration = 1L).stableKey() ==
                chatDetailSnapshot(windowGeneration = 2L).stableKey()
        )
    }

    @Test
    fun chatPageStableKeyExcludesUnreadAuditCounters() {
        val base = chatDetailSnapshot(windowGeneration = 1L)
        val withAuditCounters = base.copy(
            chatListUnreadDiagnostics = ChatListUnreadDiagnostics(
                statusNewNodeCount = 2,
                statusNewUnknownCount = 2,
                statusNewNonNumericValueCount = 2
            )
        )
        assertEquals(base.stableKey(), withAuditCounters.stableKey())
    }

    @Test
    fun aiSessionManagerRetriesTransientEmptyListWithFreshSnapshotBeforePausing() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val emptyListPage = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 40,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = emptyList(),
            windowGeneration = 1L,
        )
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            page = emptyListPage
            resolvedTapBounds = candidate.rowBounds
        }
        val logs = ArrayList<String>()
        var executed: GestureIntentRequest? = null
        val executor = object : TestGestureApi {
            override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                executed = command
                listener.onResult(
                    GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED)
                )
                return GestureSubmission.ACCEPTED
            }
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = executor,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        runUntilLog(scheduler, logs, "当前列表暂未提取到会话行")
        assertEquals(500L, scheduler.nextDelay())

        port.page = emptyListPage.copy(chatListCandidates = listOf(candidate))
        runUntilLog(scheduler, logs, "AI Reply 启动准入[UNREAD_LOCKING]")
        // Boundary confirmation and sample persistence add asynchronous scheduler entries.
        // Wait for the observable gesture instead of assuming an exact number/order of tasks.
        runUntil(scheduler, 40) { executed?.kind == GestureKind.TAP }

        assertEquals(1, port.sessionListSamples)
        assertEquals(GestureKind.TAP, executed?.kind)
        assertTrue(logs.none { it.contains("连续 3 次未稳定") })
    }

    @Test
    fun aiSessionManagerRevalidatesAndSubmitsOnlyTheTopmostSessionRowTap() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(candidate),
                windowGeneration = 1L,
            )
        }
        val logs = ArrayList<String>()
        val commands = ArrayList<GestureKind>()
        var executed: GestureIntentRequest? = null
        val executor = object : TestGestureApi {
            override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                commands += command.kind
                executed = command
                if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                listener.onResult(
                    GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED)
                )
                return GestureSubmission.ACCEPTED
            }
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = executor,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        runUntilLog(scheduler, logs, "AI Reply 启动准入[UNREAD_LOCKING]")
        runUntil(scheduler, 12) { executed?.kind == GestureKind.TAP } // Fresh row check submits the tap.

        assertEquals(GestureKind.TAP, executed?.kind)
        assertEquals(1, commands.count { it == GestureKind.TAP })
        assertTrue("Unread traversal must position at the list bottom first", commands.first() == GestureKind.SWIPE)
        assertEquals(1, port.sessionTapResolutions)
        assertEquals(1, port.sessionListSamples)
    }

    @Test
    fun p3DelayedVisualEvidenceReacquiresMovedRowAndVerifiedViewportDoesNotWaitForScreenshot() {
        for (verified in listOf(false, true)) {
            val scheduler = SharedRuntimeTestScheduler()
            val candidate = sessionCandidate(completeBoundaryEvidence = true).apply {
                if (verified) contactIdentity = ContactRowIdentity(
                    snapshotId = "sample", temporaryUserId = "temp",
                    contactId = "verified-contact", confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
                )
            }
            val inbox = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(candidate),
                windowGeneration = 1L
            )
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                resolveTapBoundsFromCandidate = true
                deferSessionListSample = true
                supportVerifiedListMetadata = true
                page = inbox
            }
            val commands = ArrayList<GestureIntentRequest>()
            val logs = ArrayList<String>()
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler,
                sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port,
                chatMessagePort = port,
                chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = object : TestGestureApi {
                    override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                        commands += command
                        if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                        listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                        return GestureSubmission.ACCEPTED
                    }
                },
                targetPackage = { "com.immomo.momo" },
                isAiReplyActive = { true },
                onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L,
                regionRefreshDebounceMs = 500L
            )
            startPrivateRunFixture(runtime)
            if (verified) {
                runUntil(scheduler, 80) { commands.any { it.kind == GestureKind.TAP } }
                assertEquals(1, port.verifiedListMetadataSamples)
                assertNull(port.pendingSessionListSample)
                assertEquals(candidate.rowBounds,
                    (commands.single { it.kind == GestureKind.TAP }.intent as GestureIntent.Tap).targetBounds)
            } else {
                runUntil(scheduler, 80) { port.pendingSessionListSample != null }
                assertTrue(commands.none { it.kind == GestureKind.TAP })
                assertEquals(0, port.verifiedListMetadataSamples)
                val moved = sessionCandidate(rowIndex = 3, completeBoundaryEvidence = true)
                port.page = inbox.copy(chatListCandidates = listOf(moved))
                val callback = requireNotNull(port.pendingSessionListSample)
                port.pendingSessionListSample = null
                callback(null)
                runUntil(scheduler, 40) { commands.any { it.kind == GestureKind.TAP } }
                val tap = commands.single { it.kind == GestureKind.TAP }
                assertEquals(moved.rowBounds, (tap.intent as GestureIntent.Tap).targetBounds)
                assertTrue(tap.description.contains("会话行 4"))
                assertEquals(1, port.sessionTapResolutions)
            }
            assertEquals(1, port.sessionListSamples)
        }
    }

    /** A no-op gesture must not poison the traverser's attempted-session checkpoint. */
    @Test
    fun acceptedTapThatNeverNavigatesRetriesSameUnreadSessionAfterFreshListRecovery() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val inbox = inboxWithSingleCandidateAtGenerationOne(candidate)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            page = inbox
        }
        val logs = ArrayList<String>()
        var tapCount = 0
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    if (command.kind == GestureKind.TAP) {
                        tapCount++
                        if (tapCount == 2) port.page = chatDetailSnapshot()
                    }
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )
        startPrivateRunFixture(runtime)
        runUntil(scheduler, 160) { logs.any { it.contains("NO_NAVIGATION_RECOVERY") } }
        val traversal = AiReplyObservationRuntime::class.java.getDeclaredField(
            "privateMessagesTraversalTaskExecutor"
        ).apply { isAccessible = true }.get(runtime) as PrivateMessagesTraversalTaskExecutor
        val selectedKey = com.freedom.features.aireply.ports.ChatSessionManagementPolicy.stableSessionKey(candidate)
        assertEquals(1, tapCount)
        assertFalse("No-op tap must not stay in attempted-session memory",
            traversal.attemptedSessionKeys.contains(selectedKey))
        assertFalse("No-op tap must not be saved as attempted",
            traversal.checkpoint().attemptedSessionKeys.contains(selectedKey))
        assertEquals("No-op tap is not a completed session action", 0, traversal.sessionActionCount)
        assertTrue(logs.any { it.contains("NO_NAVIGATION_RECOVERY") &&
            it.contains("attempt=1") && it.contains("delayMs=500") })

        runUntil(scheduler, 220) { logs.any { it.contains("AI 会话绑定：已建立来源行/聊天窗口/聊天表面绑定") } }
        assertEquals("The same unread row must be reselected from a fresh snapshot", 2, tapCount)
        assertTrue(traversal.attemptedSessionKeys.contains(selectedKey))
        assertEquals(1, traversal.sessionActionCount)
        assertTrue(logs.any { it.contains("统一页面恢复[RECOVERY_VERIFIED]") })
    }

    @Test
    fun p6cCancelledTapReacquiresOriginalRowAfterReorderWithoutLosingRound() {
        val scheduler = SharedRuntimeTestScheduler()
        val original = sessionCandidate(1, "Sample Contact", completeBoundaryEvidence = true)
        val other = sessionCandidate(0, "Other Contact", completeBoundaryEvidence = true)
        val moved = sessionCandidate(0, "Sample Contact", completeBoundaryEvidence = true)
        val reorderedOther = sessionCandidate(1, "Other Contact", completeBoundaryEvidence = true)
        val inbox = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(other, original),
            windowGeneration = 1L
        )
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolveTapBoundsFromCandidate = true
            page = inbox
        }
        val logs = ArrayList<String>()
        val taps = ArrayList<GestureIntentRequest>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                    if (command.kind == GestureKind.TAP) {
                        taps += command
                        if (taps.size == 1) {
                            port.page = inbox.copy(chatListCandidates = listOf(moved, reorderedOther))
                            listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.CANCELLED))
                            return GestureSubmission.ACCEPTED
                        }
                        port.page = chatDetailSnapshot()
                    }
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )
        startPrivateRunFixture(runtime)
        runUntil(scheduler, 180) { logs.any { it.contains("UNVERIFIED_TAP_ROLLBACK") && it.contains("GESTURE_TAP_CANCELLED") } }
        val traversal = AiReplyObservationRuntime::class.java.getDeclaredField(
            "privateMessagesTraversalTaskExecutor"
        ).apply { isAccessible = true }.get(runtime) as PrivateMessagesTraversalTaskExecutor
        val originalKey = com.freedom.features.aireply.ports.ChatSessionManagementPolicy.stableSessionKey(original)
        val otherKey = com.freedom.features.aireply.ports.ChatSessionManagementPolicy.stableSessionKey(other)
        assertEquals(1, taps.size)
        assertFalse(originalKey in traversal.checkpoint().attemptedSessionKeys)
        assertTrue(originalKey in traversal.pendingKnownUnreadKeys())
        assertTrue(otherKey in traversal.pendingKnownUnreadKeys())
        assertTrue(traversal.lockedUnreadSetFinalized)
        runUntil(scheduler, 220) { taps.size == 2 }
        assertEquals(original.rowBounds, (taps[0].intent as GestureIntent.Tap).targetBounds)
        assertEquals(moved.rowBounds, (taps[1].intent as GestureIntent.Tap).targetBounds)
        assertTrue(otherKey in traversal.pendingKnownUnreadKeys())
    }

    @Test
    fun repeatedNoOpSessionTapsUseIncreasingRecoveryBackoff() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(candidate),
                windowGeneration = 1L
            )
        }
        val logs = ArrayList<String>()
        var taps = 0
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    if (command.kind == GestureKind.TAP) taps++
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )
        startPrivateRunFixture(runtime)
        runUntil(scheduler, 350) {
            logs.any { it.contains("NO_NAVIGATION_RECOVERY") && it.contains("attempt=2") }
        }
        assertEquals("The second retry must follow a newly verified list and actual tap", 2, taps)
        assertTrue(logs.any { it.contains("NO_NAVIGATION_RECOVERY") &&
            it.contains("attempt=2") && it.contains("delayMs=1000") })
        assertTrue(logs.none { it.contains("点击后仍停留在会话列表；记录本次未命中") })
    }

    @Test
    fun openedPrivateSessionBuildsBindingForBothEventAndDelayedVerification() {
        for (eventFirst in listOf(false, true)) {
            val scheduler = SharedRuntimeTestScheduler()
            val candidate = sessionCandidate(completeBoundaryEvidence = true)
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                resolvedTapBounds = candidate.rowBounds
                page = ChatPageSnapshot(
                    packageName = "com.immomo.momo",
                    activityClass = "com.immomo.momo.maintab.MaintabActivity",
                    pageKind = ChatPageKind.CHAT_LIST,
                    scannedNodeCount = 80,
                    editableInputCount = 0,
                    messageListCount = 0,
                    sendActionCount = 0,
                    messageRelatedViewIdCount = 0,
                    hasChatTab = true,
                    messageListTarget = null,
                    inputFieldTarget = null,
                    chatListViewport = ScreenRect(0, 120, 720, 1480),
                    chatListCandidates = listOf(candidate),
                    windowGeneration = 1L
                )
            }
            val logs = ArrayList<String>()
            val gesture = object : TestGestureApi {
                override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                    if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            }
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler,
                sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port,
                chatMessagePort = port,
                chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = gesture,
                targetPackage = { "com.immomo.momo" },
                isAiReplyActive = { true },
                onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L,
                regionRefreshDebounceMs = 500L
            )

            startPrivateRunFixture(runtime)
            runUntilLog(scheduler, logs, "AI Reply 启动准入[UNREAD_LOCKING]")
            runUntil(scheduler, 40) { port.sessionTapResolutions > 0 }
            if (eventFirst) {
                scheduler.runNextWithDelay(0L)
                runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED).copy(
                    windowId = 1,
                    pageGeneration = 1L
                ))
                scheduler.runNextWithDelay(300L)
                assertTrue(logs.any { it.contains("聊天页顶部名称与目标会话匹配") })
            } else {
                runUntil(scheduler, 80) {
                    logs.any { it.contains("页面跳转及聊天页顶部名称验证通过") }
                }
            }

            assertEquals("eventFirst=$eventFirst", 1, logs.count {
                it.contains("AI 会话绑定：已建立来源行/聊天窗口/聊天表面绑定")
            })
            assertTrue("eventFirst=$eventFirst must read the opened chat", port.messageReads > 0)
        }
    }

    @Test
    fun pendingPrivateSendRouteChangeKeepsDetailRecoveryUntilOriginalChatIsVerified() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val inbox = inboxWithSingleCandidateAtGenerationOne(candidate)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            simulateStructureThenOcr = true
            page = inbox
        }
        val logs = mutableListOf<String>()
        val gestures = mutableListOf<GestureKind>()
        var pendingSend = false
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    gestures += command.kind
                    if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            isSendConfirmationPending = { pendingSend },
            onSendTransaction = { _, _ ->
                com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome(
                    com.freedom.features.aireply.shared.reply.SendConfirmationResult.WAITING
                )
            }
        )
        startPrivateRunFixture(runtime)
        runUntil(scheduler, 180) {
            logs.any { it.contains("AI 会话绑定：已建立来源行/聊天窗口/聊天表面绑定") }
        }
        assertTrue("The private conversation must be bound before a send", logs.any {
            it.contains("AI 会话绑定：已建立来源行/聊天窗口/聊天表面绑定")
        })

        // The gesture was already submitted. Its outcome is still unconfirmed when
        // Momo returns to the inbox through an unattributed page transition.
        pendingSend = true
        val inspect = runtime.javaClass.getDeclaredMethod("runFullInspection").apply {
            isAccessible = true
        }
        port.page = inbox.copy(windowGeneration = 2L)
        runtime.onUnmatchedNavigationObserved(port.page.activityClass)
        inspect.invoke(runtime)
        assertTrue("The pending send must select the detail recovery route", logs.any {
            it.contains("AI 发送恢复[DETAIL_ROUTE_HELD]") &&
                it.contains("reason=PAGE_ROUTE_CHANGED")
        })
        val gesturesAtPause = gestures.size
        repeat(3) { inspect.invoke(runtime) }
        assertFalse("Inbox snapshots must not complete the pending-send recovery", logs.any {
            it.contains("统一页面恢复[RECOVERY_EXECUTION_READY]") &&
                it.contains("AI_REPLY_CHAT_DETAIL")
        })
        assertEquals("No list traversal or replay while the send is unconfirmed",
            gesturesAtPause, gestures.size)

        // A different conversation cannot steal the pending send, even with a stable page.
        port.page = chatDetailSnapshot().copy(chatTitleText = "与Another Contact对话")
        repeat(3) { inspect.invoke(runtime) }
        assertTrue(logs.any { it.contains("AI 聊天详情恢复[ROUTE_WAIT]") })
        assertEquals(gesturesAtPause, gestures.size)

        // Only the independently verified original detail can resume read-only proof.
        val readsBeforeResume = port.messageReads
        port.page = chatDetailSnapshot()
        repeat(12) { inspect.invoke(runtime) }
        assertTrue("The original chat should complete two-snapshot recovery; recent logs=${logs.takeLast(35)}", logs.any {
            it.contains("AI 发送恢复[RECOVERY_VERIFIED]")
        })
        assertTrue("Resumption must read messages instead of re-sending",
            port.messageReads > readsBeforeResume)
        assertEquals("Recovery must not submit another send or list gesture",
            gesturesAtPause, gestures.size)
        assertEquals(0, port.navigateBackCalls)
    }

    @Test
    fun privateUnconfirmedSendRetriesRejectedBindingUntilFreshOcrWithoutReplayingGesture() =
        assertPrivateSendOcrRecovery(false)

    @Test
    fun l10dRecoveredPrivateSendWritesCheckpointBeforeVerifiedInboxReturn() =
        assertPrivateSendOcrRecovery(true)

    private fun assertPrivateSendOcrRecovery(completeAfterRecovery: Boolean) {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            simulateStructureThenOcr = true
            ocrDebugTextByRowIndex = mapOf(1 to "verified message")
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(candidate),
                windowGeneration = 1L
            )
        }
        val logs = ArrayList<String>()
        val savedCheckpoints = mutableListOf<PrivateMessagesTraversalCheckpoint>()
        val repository = object : PrivateMessagesTraversalCheckpointRepository {
            override fun load(nowEpochMs: Long): PrivateMessagesTraversalCheckpoint? = null
            override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) { savedCheckpoints += checkpoint }
            override fun clear() = Unit
        }
        if (completeAfterRecovery) port.pageAfterBack = port.page
        var confirmNext = false
        var pendingSend = false
        var confirmationCalls = 0
        var gestureCalls = 0
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    gestureCalls++
                    if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            privateMessagesCheckpointRepository = if (completeAfterRecovery) repository else null,
            isSendConfirmationPending = { pendingSend },
            onSendTransaction = { _, _ ->
                // A real coordinator has no pending transaction before the send is submitted.
                val result = if (pendingSend) {
                    confirmationCalls++
                    if (confirmNext) {
                        pendingSend = false
                        com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED
                    } else com.freedom.features.aireply.shared.reply.SendConfirmationResult.WAITING
                } else com.freedom.features.aireply.shared.reply.SendConfirmationResult.NOT_PENDING
                com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome(result,
                    if (result == com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED)
                        "l10d-original-private-send" else null)
            }
        )
        startPrivateRunFixture(runtime)
        runUntil(scheduler, 180) {
            logs.any { it.contains("AI 会话绑定：已建立来源行/聊天窗口/聊天表面绑定") }
        }
        val bindingOwner = privateVisitOwner(runtime)
        val originalBinding = requireNotNull(bindingOwner.currentSessionBinding)
        val inspect = runtime.javaClass.getDeclaredMethod("runFullInspection").apply {
            isAccessible = true
        }

        // Simulate the previously observed temporary source-binding admission failure.
        // Pending is the already-submitted send: only read-only inspection is permitted.
        pendingSend = true
        bindingOwner.currentSessionBinding = null
        val gesturesBefore = gestureCalls
        runtime.onSendConfirmationObservationRequested()
        assertTrue(logs.any { it.contains("ACTIVE_RECHECK_REQUESTED") })
        assertTrue(scheduler.hasPendingDelay(0L))
        // No accessibility event or manual resume is needed for the initial proof.
        runUntilShortestDelay(scheduler, 40) {
            logs.any { it.contains("AI 发送确认[READ_DEFERRED] reason=SOURCE_CHAT_BINDING_NOT_VERIFIED") }
        }
        assertTrue(logs.any {
            it.contains("AI 发送确认[READ_DEFERRED] reason=SOURCE_CHAT_BINDING_NOT_VERIFIED")
        })
        assertTrue(logs.any {
            it.contains("AI 发送确认[READ_ONLY_RETRY_SCHEDULED]") &&
                it.contains("attempt=1") && it.contains("delayMs=500")
        })
        assertTrue(scheduler.hasPendingDelay(500L))
        assertEquals(0, confirmationCalls)
        assertEquals(gesturesBefore, gestureCalls)
        repeat(4) { runtime.schedule(event(AccessibilityEventType.WINDOW_CONTENT_CHANGED)) }
        assertTrue("Ordinary events cannot cancel the queued send-proof retry",
            scheduler.hasPendingDelay(500L))

        scheduler.runNextWithDelay(500L)
        assertTrue("An unverified binding must remain on autonomous read-only backoff",
            logs.any { it.contains("attempt=2") && it.contains("delayMs=1000") })
        assertTrue(scheduler.hasPendingDelay(1_000L))
        assertEquals(0, confirmationCalls)

        // An independently restored original binding is allowed to resume the
        // unchanged OCR/send matcher on the next timer, without input or a new gesture.
        bindingOwner.currentSessionBinding = originalBinding
        port.invalidateNextOcrRead = true
        scheduler.runNextWithDelay(1_000L)
        runUntil(scheduler, 50) {
            logs.any { it.contains("AI 发送确认[OCR_REJECTED] reason=OCR_READ_INVALIDATED") }
        }
        assertEquals(0, confirmationCalls)
        assertEquals(gesturesBefore, gestureCalls)
        assertEquals(0, port.navigateBackCalls)
        assertTrue(scheduler.hasPendingDelay(2_000L))
        scheduler.runNextWithDelay(2_000L)
        runUntil(scheduler, 50) { confirmationCalls > 0 }
        assertTrue(logs.any { it.contains("AI 发送确认[READ_ONLY_RECHECK]") })
        assertTrue(logs.any { it.contains("AI 发送确认[OCR_REVALIDATED]") })
        assertEquals("No new UI gestures may be submitted during send-proof recovery",
            gesturesBefore, gestureCalls)
        assertEquals(0, port.navigateBackCalls)

        if (completeAfterRecovery) {
            val traversal = privateVisitOwner(runtime)
            val originalCursor = requireNotNull(traversal.currentSessionKey)
            val originalUnfinished = traversal.checkpoint().unfinishedSessions
            assertTrue(pendingSend)
            assertFalse(originalUnfinished.isEmpty())
            assertFalse(savedCheckpoints.any { it.lastSuccessfulTaskId == "l10d-original-private-send" })
            confirmNext = true
            scheduler.runNextWithDelay(500L)
            runUntilShortestDelay(scheduler, 60) {
                savedCheckpoints.any { it.lastSuccessfulTaskId == "l10d-original-private-send" }
            }
            val completion = savedCheckpoints.last { it.lastSuccessfulTaskId == "l10d-original-private-send" }
            assertEquals(originalCursor, completion.nextCursorKey)
            assertEquals(originalUnfinished.map { it.copy(disposition = UnfinishedPrivateSessionDisposition.TERMINAL_RETURN_PENDING) },
                completion.unfinishedSessions)
            assertFalse(pendingSend)
            assertEquals(0, port.navigateBackCalls)
            assertEquals(gesturesBefore, gestureCalls)
            runUntilShortestDelay(scheduler, 80) { logs.any { it.contains("INBOX_VERIFIED") } }
            assertEquals(1, port.navigateBackCalls)
            assertEquals(2, confirmationCalls)
            runUntilShortestDelay(scheduler, 60) { savedCheckpoints.lastOrNull()?.unfinishedSessions?.isEmpty() == true }
            assertTrue(logs.any { it.contains("PRIVATE_HISTORY TERMINAL_RETURN_VERIFIED") })
        } else {
            runtime.reset("user stopped")
            assertFalse("A stopped run must cancel a pending send-proof recheck",
                scheduler.hasPendingDelay(500L))
        }
    }

    @Test
    fun boundPrivateDetailManualReturnRebindsToFreshInboxWithoutCompletingOldRoute() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            // Structure read -> identity terminal -> OCR callback -> draft, as in Momo.
            simulateStructureThenOcr = true
            ocrDebugTextByRowIndex = mapOf(1 to "OCR_CONFIRMED_BODY")
            identityCaptureOutcomeOverride = ContactIdentityCaptureOutcome.waiting(
                ContactIdentityCaptureRequestResult.RETRY_LATER
            )
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(candidate),
                windowGeneration = 1L
            )
        }
        val inbox = port.page
        val logs = ArrayList<String>()
        val manager = UnifiedRecoveryTransactionManager({ 0L }, logs::add)
        var draftCalls = 0
        var draftHadOcrEvidence = false
        var draftIdentityVerified = false
        var boundAtRebind = false
        var sendGateReasonAtRebind: String? = null
        lateinit var runtime: AiReplyObservationRuntime
        val gesture = object : TestGestureApi {
            override fun execute(
                command: GestureIntentRequest,
                listener: GestureExecutionListener
            ): GestureSubmission {
                if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                return GestureSubmission.ACCEPTED
            }
        }
        runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            recoveryTransactionManager = manager,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = gesture,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = { entry ->
            logs += entry
            if (entry.contains("AI 会话绑定[VERIFIED_CHAT_REBOUND]")) {
                boundAtRebind = runtime.javaClass.getDeclaredMethod("hasBoundPrivateDetailRecoverySession")
                    .apply { isAccessible = true }.invoke(runtime) as Boolean
                sendGateReasonAtRebind = runtime.javaClass.getDeclaredMethod(
                    "privateSendConfirmationDetailReason", ChatPageSnapshot::class.java
                ).apply { isAccessible = true }.invoke(runtime, port.page) as String
            }
        },
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            onDraftConversationObserved = { batch, _, identity, _ ->
                draftCalls++
                draftHadOcrEvidence = batch.ocrAttempted && batch.ocrRecognizedTargetCount > 0
                draftIdentityVerified = identity?.confidence == ContactIdentityConfidence.PLATFORM_ID_VERIFIED
                true
            }
        )
        startPrivateRunFixture(runtime)
        runUntil(scheduler, 180) {
            logs.any { it.contains("AI 联系人身份采集中") }
        }
        assertEquals(0, draftCalls)
        port.deferNextStructureRead = true
        val freshInspection = runtime.javaClass.getDeclaredMethod("runFullInspection").apply {
            isAccessible = true
        }
        freshInspection.invoke(runtime)
        assertTrue("Expected a pre-recovery in-flight read", port.hasDeferredStructureRead())

        // Simulate a transient empty accessibility tree during profile-to-chat BACK.
        port.page = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "ChatActivity",
            pageKind = ChatPageKind.UNKNOWN,
            scannedNodeCount = 0,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = false,
            messageListTarget = null,
            inputFieldTarget = null
        )
        freshInspection.invoke(runtime)
        assertTrue(logs.any { it.contains("AI 聊天详情恢复[ROUTE_SELECTED]") })
        val readsBeforeRecovery = port.messageReads
        val traversal = privateVisitOwner(runtime)
        val originalUnfinished = traversal.checkpoint().unfinishedSessions.single()

        val originalIdentity = manager.snapshot(PrivateMessagesTaskController.TASK_ID)
        assertEquals("AI_REPLY_CHAT_DETAIL", originalIdentity?.routeId)
        assertTrue(originalIdentity != null)
        assertFalse(logs.any { it.contains("outcome=ResumeCompleted") })

        // The obsolete row window must not authorize the new inbox generation.
        port.pendingIdentityReturnReinspection = true
        port.page = inbox.copy(windowGeneration = 2L)
        freshInspection.invoke(runtime)
        assertFalse(logs.any { it.contains("统一恢复[DETAIL_TO_LIST_ROUTE_REBOUND]") })
        assertTrue(logs.any { it.contains("WINDOW_GENERATION_CHANGED") })

        // Supply the freshly extracted row from the same new window generation.
        port.page = inbox.copy(
            windowGeneration = 2L,
            chatListCandidates = listOf(sessionCandidate(completeBoundaryEvidence = true, windowGeneration = 2L))
        )
        port.completeDeferredStructureRead()
        // The fake completes its previously submitted read by incrementing
        // messageReads once; this is not a newly admitted runtime read.
        assertEquals(readsBeforeRecovery + 1, port.messageReads)
        val readsAfterOldCallback = port.messageReads
        repeat(8) {
            if (scheduler.hasPendingDelay(0L)) scheduler.runNextWithDelay(0L)
        }
        assertEquals("Late structure callback must not submit OCR", 0, port.ocrAsyncReadRequests)
        assertEquals("Late structure callback must not draft", 0, draftCalls)
        freshInspection.invoke(runtime)
        assertFalse("One list sample cannot complete recovery",
            logs.any { it.contains("统一页面恢复[RECOVERY_VERIFIED]") })
        assertEquals(0, draftCalls)
        assertFalse(logs.any { it.contains("outcome=ResumeCompleted") &&
            it.contains("routeId=AI_REPLY_CHAT_DETAIL") })

        var samples = 0
        while (logs.none { it.contains("统一页面恢复[RECOVERY_VERIFIED]") } && samples < 16) {
            freshInspection.invoke(runtime)
            samples++
        }
        assertTrue(logs.any { it.contains("统一恢复[DETAIL_TO_LIST_ROUTE_REBOUND]") &&
            it.contains(originalIdentity!!.checkpointId) })
        assertTrue(logs.any { it.contains("统一页面恢复[RECOVERY_VERIFIED]") &&
            it.contains("目标路由=AI_REPLY_PRIVATE_MESSAGES") })
        assertFalse(logs.any { it.contains("outcome=ResumeCompleted") &&
            it.contains("routeId=AI_REPLY_CHAT_DETAIL") })
        assertEquals("No stale detail draft", 0, draftCalls)
        assertEquals("List recovery must not submit a new detail read", readsAfterOldCallback, port.messageReads)
        assertEquals("List recovery must not submit OCR", 0, port.ocrAsyncReadRequests)
        assertFalse(port.pendingIdentityReturnReinspection)
        assertEquals(0, port.navigateBackCalls)
        assertEquals(listOf(originalUnfinished), traversal.checkpoint().unfinishedSessions)
    }

    @Test
    fun r03aConfirmedInboxDefersSubmittedSendAfterDirectReturn() {
        assertR03aSubmittedSendReturnsToInbox(false)
    }

    @Test
    fun r03aConfirmedInboxDefersSubmittedSendAfterEmptySnapshot() {
        assertR03aSubmittedSendReturnsToInbox(true)
    }

    private fun assertR03aSubmittedSendReturnsToInbox(emptyFirst: Boolean) {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            // Structure read -> identity terminal -> OCR callback -> draft, as in Momo.
            simulateStructureThenOcr = true
            ocrDebugTextByRowIndex = mapOf(1 to "OCR_CONFIRMED_BODY")
            identityCaptureOutcomeOverride = ContactIdentityCaptureOutcome.waiting(
                ContactIdentityCaptureRequestResult.RETRY_LATER
            )
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(candidate),
                windowGeneration = 1L
            )
        }
        val inbox = port.page
        val logs = ArrayList<String>()
        val manager = UnifiedRecoveryTransactionManager({ 0L }, logs::add)
        var draftCalls = 0
        var pendingSend = false
        var deferCalls = 0
        lateinit var runtime: AiReplyObservationRuntime
        val gesture = object : TestGestureApi {
            override fun execute(
                command: GestureIntentRequest,
                listener: GestureExecutionListener
            ): GestureSubmission {
                if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                return GestureSubmission.ACCEPTED
            }
        }
        runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            recoveryTransactionManager = manager,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = gesture,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            isSendConfirmationPending = { pendingSend },
            isConversationDraftPending = { pendingSend },
            deferPrivateSendForManualReturn = {
                deferCalls++
                pendingSend = false
                true
            },
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            onDraftConversationObserved = { _, _, _, _ ->
                draftCalls++
                true
            }
        )
        startPrivateRunFixture(runtime)
        runUntil(scheduler, 180) {
            logs.any { it.contains("AI 联系人身份采集中") }
        }
        assertEquals(0, draftCalls)
        port.deferNextStructureRead = true
        val freshInspection = runtime.javaClass.getDeclaredMethod("runFullInspection").apply {
            isAccessible = true
        }
        freshInspection.invoke(runtime)
        assertTrue("Expected a pre-recovery in-flight read", port.hasDeferredStructureRead())

        pendingSend = true
        if (emptyFirst) {
            port.page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "ChatActivity",
                pageKind = ChatPageKind.UNKNOWN,
                scannedNodeCount = 0,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = false,
                messageListTarget = null,
                inputFieldTarget = null
            )
            freshInspection.invoke(runtime)
            assertTrue(logs.any { it.contains("AI 发送恢复[DETAIL_ROUTE_HELD]") })
            assertTrue(pendingSend)
            assertEquals(0, deferCalls)
        }
        val readsBeforeRecovery = port.messageReads
        val traversal = privateVisitOwner(runtime)
        val originalUnfinished = traversal.checkpoint().unfinishedSessions.single()

        // A stale row generation cannot release the hold or authorize the inbox.
        port.pendingIdentityReturnReinspection = true
        port.page = inbox.copy(windowGeneration = 2L)
        freshInspection.invoke(runtime)
        assertFalse(logs.any { it.contains("统一恢复[DETAIL_TO_LIST_ROUTE_REBOUND]") })
        assertTrue(pendingSend)
        assertEquals(0, deferCalls)
        val originalIdentity = manager.snapshot(PrivateMessagesTaskController.TASK_ID)
        assertEquals("AI_REPLY_CHAT_DETAIL", originalIdentity?.routeId)
        assertTrue(originalIdentity != null)
        assertFalse(logs.any { it.contains("outcome=ResumeCompleted") })

        // Supply the freshly extracted row from the same new window generation.
        port.page = inbox.copy(
            windowGeneration = 2L,
            chatListCandidates = listOf(sessionCandidate(completeBoundaryEvidence = true, windowGeneration = 2L))
        )
        port.completeDeferredStructureRead()
        // The fake completes its previously submitted read by incrementing
        // messageReads once; this is not a newly admitted runtime read.
        assertEquals(readsBeforeRecovery + 1, port.messageReads)
        val readsAfterOldCallback = port.messageReads
        repeat(8) {
            if (scheduler.hasPendingDelay(0L)) scheduler.runNextWithDelay(0L)
        }
        assertEquals("Late structure callback must not submit OCR", 0, port.ocrAsyncReadRequests)
        assertEquals("Late structure callback must not draft", 0, draftCalls)
        freshInspection.invoke(runtime)
        assertFalse("One list sample cannot complete recovery",
            logs.any { it.contains("统一页面恢复[RECOVERY_VERIFIED]") })
        assertEquals(0, draftCalls)
        assertFalse(logs.any { it.contains("outcome=ResumeCompleted") &&
            it.contains("routeId=AI_REPLY_CHAT_DETAIL") })

        var samples = 0
        while (logs.none { it.contains("统一页面恢复[RECOVERY_VERIFIED]") } && samples < 16) {
            freshInspection.invoke(runtime)
            samples++
        }
        assertEquals("The live send hold must be deferred once", 1, deferCalls)
        assertFalse(pendingSend)
        assertTrue(logs.any { it.contains("私聊手动返回[CONTINUE_LIST]") })
        assertTrue(logs.any { it.contains("统一恢复[DETAIL_TO_LIST_ROUTE_REBOUND]") &&
            it.contains(originalIdentity!!.checkpointId) })
        assertTrue(logs.any { it.contains("统一页面恢复[RECOVERY_VERIFIED]") &&
            it.contains("目标路由=AI_REPLY_PRIVATE_MESSAGES") })
        assertFalse(logs.any { it.contains("outcome=ResumeCompleted") &&
            it.contains("routeId=AI_REPLY_CHAT_DETAIL") })
        assertEquals("No stale detail draft", 0, draftCalls)
        assertEquals("List recovery must not submit a new detail read", readsAfterOldCallback, port.messageReads)
        assertEquals("List recovery must not submit OCR", 0, port.ocrAsyncReadRequests)
        assertFalse(port.pendingIdentityReturnReinspection)
        assertEquals(0, port.navigateBackCalls)
        assertEquals(listOf(originalUnfinished.copy(
            disposition = com.freedom.features.aireply.ports.UnfinishedPrivateSessionDisposition.SEND_DEFERRED_THIS_ROUND
        )), traversal.checkpoint().unfinishedSessions)
        assertTrue(logs.any { it.contains("AI 私聊业务[DEFERRED_THIS_ROUND]") })
        assertTrue(traversal.isDeferredForCurrentRound(originalUnfinished.sourceKey))
        assertFalse(traversal.pendingKnownUnreadKeys().contains(originalUnfinished.sourceKey))
        assertEquals(null, traversal.selectNextCandidate(port.page.chatListCandidates))
    }

    @Test
    fun unreadCardOnlyDetailSearchesOnceBeforeIdentityOrOcrAndReobservesAfterCallback() {
        verifyUnreadCardOnlyDetailSearch()
    }

    @Test
    fun detailSearchRejectedSettleKeepsRecoveryAndLateStoppedReceiptCannotRestartIt() {
        verifyUnreadCardOnlyDetailSearch(rejectSettle = true)
        verifyUnreadCardOnlyDetailSearch(stopBeforeReceipt = true)
    }

    private fun verifyUnreadCardOnlyDetailSearch(
        rejectSettle: Boolean = false,
        stopBeforeReceipt: Boolean = false
    ) {
        // Exercise a new contact, an M02-reused contact, and a completed but no-progress swipe.
        val scenarios = if (rejectSettle || stopBeforeReceipt) listOf(false to true)
            else listOf(false to true, true to true, false to false)
        for ((reuseIdentity, revealMessages) in scenarios) {
            val scheduler = SharedRuntimeTestScheduler()
            val candidate = sessionCandidate(completeBoundaryEvidence = true).apply {
                if (reuseIdentity) contactIdentity = ContactRowIdentity(
                    "fixture", "temporary", "local-contact", ContactIdentityConfidence.PLATFORM_ID_VERIFIED,
                    reusedFromNickname = true
                )
            }
            val viewport = ScreenRect(0, 293, 720, 1359)
            var visible = false
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                resolvedTapBounds = candidate.rowBounds
                simulateStructureThenOcr = true
                ocrDebugTextByRowIndex = mapOf(1 to "OCR_CONFIRMED_BODY")
                identityCaptureOutcomeOverride = ContactIdentityCaptureOutcome.waiting(
                    ContactIdentityCaptureRequestResult.RETRY_LATER
                )
                detailSearchViewport = viewport
                detailSearchBatchOverride = { snapshot ->
                    if (visible) null else {
                        val window = requireNotNull(snapshot.messageListTarget).window
                        val key = "${window.packageName}|${window.windowId}|${window.generation}|conversation=${snapshot.conversationIdentityKey()}"
                        cardOnlySearchBatch(key)
                    }
                }
                page = ChatPageSnapshot(
                    packageName = "com.immomo.momo",
                    activityClass = "com.immomo.momo.maintab.MaintabActivity",
                    pageKind = ChatPageKind.CHAT_LIST,
                    scannedNodeCount = 80, editableInputCount = 0, messageListCount = 0,
                    sendActionCount = 0, messageRelatedViewIdCount = 0, hasChatTab = true,
                    messageListTarget = null, inputFieldTarget = null,
                    chatListViewport = ScreenRect(0, 120, 720, 1480),
                    chatListCandidates = listOf(candidate), windowGeneration = 1L
                )
            }
            val searches = ArrayList<GestureIntentRequest>()
            var searchListener: GestureExecutionListener? = null
            var draftCalls = 0
            val logs = ArrayList<String>()
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler,
                sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port, chatMessagePort = port, chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
                gesturePolicy = object : TestGestureApi {
                    override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                        if (command.id.startsWith("private-detail-search-")) {
                            searches += command
                            searchListener = listener
                            return GestureSubmission.ACCEPTED
                        }
                        if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                        listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                        return GestureSubmission.ACCEPTED
                    }
                },
                targetPackage = { "com.immomo.momo" }, isAiReplyActive = { true },
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                onLog = logs::add, fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L,
                onDraftConversationObserved = { _, _, _, _ -> draftCalls++; true }
            )
            startPrivateRunFixture(runtime)
            runUntilShortestDelay(scheduler, 240) { searches.isNotEmpty() }
            assertEquals(1, searches.size)
            assertEquals(viewport, (searches.single().intent as GestureIntent.VerticalSwipe).viewport)
            assertEquals(VerticalSwipeDirection.DOWN, (searches.single().intent as GestureIntent.VerticalSwipe).direction)
            assertEquals(0, port.identityCaptureRequests)
            assertEquals(0, port.ocrAsyncReadRequests)
            assertEquals(0, draftCalls)
            assertEquals(0, port.persistedChatSamples)
            val readMethod = runtime.javaClass.getDeclaredMethod("readVisibleMessages", ChatPageSnapshot::class.java)
                .apply { isAccessible = true }
            val readsBeforeCallback = port.messageReads
            readMethod.invoke(runtime, port.page)
            assertEquals(readsBeforeCallback, port.messageReads)
            visible = revealMessages
            if (stopBeforeReceipt) {
                runtime.reset("test stop", preservePendingRecovery = false)
                val pendingBefore = scheduler.pendingCount()
                val logStart = logs.size
                scheduler.rejectNextSchedule = true
                requireNotNull(searchListener).onResult(
                    GestureExecutionResult(searches.single().id, GestureExecutionStatus.DEFERRED))
                assertTrue("Stale receipt must not even attempt scheduling", scheduler.rejectNextSchedule)
                assertEquals(pendingBefore, scheduler.pendingCount())
                assertFalse(logs.drop(logStart).any { it.contains("GESTURE_RECOVERY_REQUESTED") })
                scheduler.rejectNextSchedule = false
                continue
            }
            if (rejectSettle) {
                scheduler.rejectNextSchedule = true
                requireNotNull(searchListener).onResult(
                    GestureExecutionResult(searches.single().id, GestureExecutionStatus.DEFERRED))
                assertTrue(logs.any { it.contains("PRIVATE_DETAIL_SEARCH SETTLE_SCHEDULE_REJECTED") })
                assertTrue(scheduler.pendingCount() > 0)
                assertEquals(1, searches.size)
                assertEquals(0, draftCalls)
                assertEquals(0, port.ocrAsyncReadRequests)
                runtime.reset("test stop", preservePendingRecovery = false)
                continue
            }
            requireNotNull(searchListener).onResult(
                GestureExecutionResult(searches.single().id, GestureExecutionStatus.COMPLETED)
            )
            runUntilShortestDelay(scheduler, 240) {
                if (reuseIdentity) draftCalls > 0 else port.identityCaptureRequests > 0
            }
            assertTrue(port.messageReads > readsBeforeCallback)
            assertEquals(1, searches.size)
            assertEquals(0, port.navigateBackCalls)
            if (reuseIdentity) {
                assertEquals(0, port.identityCaptureRequests)
                assertTrue(port.ocrAsyncReadRequests > 0)
                assertEquals(1, draftCalls)
            } else {
                assertEquals(0, port.ocrAsyncReadRequests)
                assertEquals(0, draftCalls)
                // A no-progress swipe must not be resubmitted on the same visit.
                readMethod.invoke(runtime, port.page)
                assertEquals(1, searches.size)
            }
            assertTrue(logs.any { it.contains("PRIVATE_DETAIL_SEARCH RESULT;status=COMPLETED") })
            runtime.reset("M01-E test finished", preservePendingRecovery = false)
        }
    }

    @Test
    fun boundPrivateDetailEmptySnapshotRecoversOnlyAfterFreshTargetAndIdentityReturnProof() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            // Structure read -> identity terminal -> OCR callback -> draft, as in Momo.
            simulateStructureThenOcr = true
            ocrDebugTextByRowIndex = mapOf(1 to "OCR_CONFIRMED_BODY")
            identityCaptureOutcomeOverride = ContactIdentityCaptureOutcome.waiting(
                ContactIdentityCaptureRequestResult.RETRY_LATER
            )
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(candidate),
                windowGeneration = 1L
            )
        }
        val logs = ArrayList<String>()
        var draftCalls = 0
        var draftHadOcrEvidence = false
        var draftIdentityVerified = false
        var boundAtRebind = false
        var sendGateReasonAtRebind: String? = null
        lateinit var runtime: AiReplyObservationRuntime
        val gesture = object : TestGestureApi {
            override fun execute(
                command: GestureIntentRequest,
                listener: GestureExecutionListener
            ): GestureSubmission {
                if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                return GestureSubmission.ACCEPTED
            }
        }
        runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = gesture,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = { entry ->
            logs += entry
            if (entry.contains("AI 会话绑定[VERIFIED_CHAT_REBOUND]")) {
                boundAtRebind = runtime.javaClass.getDeclaredMethod("hasBoundPrivateDetailRecoverySession")
                    .apply { isAccessible = true }.invoke(runtime) as Boolean
                sendGateReasonAtRebind = runtime.javaClass.getDeclaredMethod(
                    "privateSendConfirmationDetailReason", ChatPageSnapshot::class.java
                ).apply { isAccessible = true }.invoke(runtime, port.page) as String
            }
        },
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            onDraftConversationObserved = { batch, _, identity, _ ->
                draftCalls++
                draftHadOcrEvidence = batch.ocrAttempted && batch.ocrRecognizedTargetCount > 0
                draftIdentityVerified = identity?.confidence == ContactIdentityConfidence.PLATFORM_ID_VERIFIED
                true
            }
        )
        startPrivateRunFixture(runtime)
        runUntil(scheduler, 180) {
            logs.any { it.contains("AI 联系人身份采集中") }
        }
        assertEquals(0, draftCalls)
        port.deferNextStructureRead = true
        val freshInspection = runtime.javaClass.getDeclaredMethod("runFullInspection").apply {
            isAccessible = true
        }
        freshInspection.invoke(runtime)
        assertTrue("Expected a pre-recovery in-flight read", port.hasDeferredStructureRead())

        // Simulate a transient empty accessibility tree during profile-to-chat BACK.
        port.page = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "ChatActivity",
            pageKind = ChatPageKind.UNKNOWN,
            scannedNodeCount = 0,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = false,
            messageListTarget = null,
            inputFieldTarget = null
        )
        freshInspection.invoke(runtime)
        assertTrue(logs.any { it.contains("AI 聊天详情恢复[ROUTE_SELECTED]") })
        val readsBeforeRecovery = port.messageReads

        // An old in-flight structure callback cannot cross this recovery boundary.
        port.completeDeferredStructureRead()
        // Delayed adapter callbacks are marshalled through the runtime scheduler.
        // Drain the zero-delay deliveries while the recovery transaction is still pending.
        repeat(8) {
            if (scheduler.hasPendingDelay(0L)) scheduler.runNextWithDelay(0L)
        }
        assertEquals("Stale pre-recovery callback must not trigger a draft", 0, draftCalls)

        // A different chat title cannot complete the detail checkpoint even with two samples.
        port.page = chatDetailSnapshot(windowGeneration = 2L).copy(
            chatTitleText = "与Another Contact对话"
        )
        repeat(4) { freshInspection.invoke(runtime) }
        assertTrue(logs.any { it.contains("AI 聊天详情恢复[ROUTE_WAIT]") })
        assertEquals(0, draftCalls)

        // A new window with the right title still needs the adapter's verified return signal.
        port.page = chatDetailSnapshot(windowGeneration = 2L)
        repeat(4) { freshInspection.invoke(runtime) }
        assertTrue(logs.any { it.contains("AI 聊天详情恢复[WINDOW_REBIND_WAIT]") })
        assertEquals(0, draftCalls)

        port.pendingIdentityReturnReinspection = true
        port.identityCaptureOutcomeOverride = ContactIdentityCaptureOutcome.completed(
            ContactRowIdentity(
                snapshotId = "test-platform-id",
                temporaryUserId = "test-temp",
                contactId = "test-platform-user",
                confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
            )
        )
        var samples = 0
        while (draftCalls == 0 && samples < 12) {
            freshInspection.invoke(runtime)
            samples++
        }
        assertTrue(logs.any { it.contains("AI 聊天详情恢复[RECOVERY_VERIFIED]") })
        assertTrue("Fresh detail must be read after recovery", port.messageReads > readsBeforeRecovery)
        assertTrue("OCR may run only after identity terminal", logs.any { it.contains("AI OCR 启动") })
        assertEquals("Exactly one OCR read from the restored chat", 1, port.ocrAsyncReadRequests)
        assertTrue("Draft must have verified OCR content", draftHadOcrEvidence)
        assertTrue("Draft must keep the platform-confirmed identity", draftIdentityVerified)
        assertTrue("Verified identity writeback must preserve the send-confirmation binding",
            runtime.javaClass.getDeclaredMethod("hasBoundPrivateDetailRecoverySession")
                .apply { isAccessible = true }.invoke(runtime) as Boolean)
        assertTrue(logs.any { it.contains("AI 身份回接[REQUEST_NOT_CONSUMED]") &&
            it.contains("reason=RECOVERY_TRANSACTION_PENDING") })
        assertTrue(logs.any { it.contains("AI 身份回接[RECOVERY_HANDOFF]") })
        assertTrue("At the verified recovery handoff, the source row and fresh window must be bound", boundAtRebind)
        assertEquals("At rebind the same chat must pass the read-only send confirmation identity gate",
            "CHAT_DETAIL_NOT_VERIFIED", sendGateReasonAtRebind)
        assertTrue(logs.any { it.contains("AI 会话绑定[VERIFIED_CHAT_REBOUND]") })
        assertEquals("Only the verified current target may draft", 1, draftCalls)
        assertEquals(0, port.navigateBackCalls)
    }

    @Test
    fun identityReturnKeepsReceiptUntilSelectedChatIsIndependentlyVerified() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            simulateStructureThenOcr = true
            ocrDebugTextByRowIndex = mapOf(1 to "OCR_CONFIRMED_BODY")
            identityCaptureOutcomeOverride = ContactIdentityCaptureOutcome.waiting(
                ContactIdentityCaptureRequestResult.RETRY_LATER
            )
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(candidate),
                windowGeneration = 1L
            )
        }
        val logs = ArrayList<String>()
        var draftCalls = 0
        var passedIdentity: ContactRowIdentity? = null
        var draftHadOcrEvidence = false
        var boundAtRebind = false
        lateinit var runtime: AiReplyObservationRuntime
        val gesture = object : TestGestureApi {
            override fun execute(
                command: GestureIntentRequest,
                listener: GestureExecutionListener
            ): GestureSubmission {
                if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                return GestureSubmission.ACCEPTED
            }
        }
        runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = gesture,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = { entry ->
            logs += entry
            if (entry.contains("AI 会话绑定[VERIFIED_CHAT_REBOUND]")) {
                boundAtRebind = runtime.javaClass.getDeclaredMethod("hasBoundPrivateDetailRecoverySession")
                    .apply { isAccessible = true }.invoke(runtime) as Boolean
            }
        },
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            onDraftConversationObserved = { batch, _, identity, _ ->
                draftCalls++
                passedIdentity = identity
                draftHadOcrEvidence = batch.ocrAttempted && batch.ocrRecognizedTargetCount > 0
                true
            }
        )
        startPrivateRunFixture(runtime)
        runUntil(scheduler, 180) { logs.any { it.contains("AI 联系人身份采集中") } }

        port.pendingIdentityReturnReinspection = true
        port.identityCaptureOutcomeOverride = ContactIdentityCaptureOutcome.completed(
            ContactRowIdentity(
                snapshotId = "test-platform-id",
                temporaryUserId = "test-temp",
                contactId = "test-platform-user",
                confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
            )
        )
        val read = runtime.javaClass.getDeclaredMethod("runFullInspection").apply {
            isAccessible = true
        }
        // Another title in the SAME Android window must not consume the one-shot receipt.
        port.page = chatDetailSnapshot().copy(chatTitleText = "与Another Contact对话")
        read.invoke(runtime)
        assertTrue("Foreign chat must preserve the return receipt", port.pendingIdentityReturnReinspection)
        assertTrue(logs.any { it.contains("AI 身份回接[REQUEST_NOT_CONSUMED]") &&
            it.contains("reason=CHAT_TITLE_MISMATCH") })
        assertEquals(0, draftCalls)

        port.page = chatDetailSnapshot()
        var attempts = 0
        while (draftCalls == 0 && attempts < 12) {
            read.invoke(runtime)
            attempts++
        }
        assertTrue(logs.any { it.contains("AI 身份业务续接[IDENTITY_RETURN_CONFIRMED]") })
        assertTrue(logs.any { it.contains("AI 身份回接[BUSINESS_HANDOFF]") })
        assertTrue("At the ordinary identity-return handoff, source session binding must remain valid",
            boundAtRebind)
        assertTrue(logs.any { it.contains("AI OCR 启动") })
        assertFalse(port.pendingIdentityReturnReinspection)
        assertEquals(1, port.ocrAsyncReadRequests)
        assertTrue(draftHadOcrEvidence)
        assertEquals(1, draftCalls)
        assertEquals(ContactIdentityConfidence.PLATFORM_ID_VERIFIED, passedIdentity?.confidence)
        assertEquals(0, port.navigateBackCalls)
    }

    @Test
    fun failedOrUnboundIdentityUsesOnlyVerifiedCurrentWindowWithoutNameHistoryLookup() {
        for (mode in listOf("FAILED", "UNBOUND", "UNSAFE_FRESH_PAGE")) {
            val scheduler = SharedRuntimeTestScheduler()
            val candidate = sessionCandidate(completeBoundaryEvidence = true)
            val verified = ContactRowIdentity(
                snapshotId = "test-platform-id",
                temporaryUserId = "test-temp",
                contactId = "test-platform-user",
                confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
            )
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                resolvedTapBounds = candidate.rowBounds
                identityCaptureOutcomeOverride = if (mode == "FAILED") {
                    ContactIdentityCaptureOutcome.failed(
                        ContactIdentityCaptureRequestResult.NOT_SUPPORTED,
                        "IDENTITY_CAPTURE_NOT_SUPPORTED"
                    )
                } else {
                    ContactIdentityCaptureOutcome.completed(verified)
                }
                page = ChatPageSnapshot(
                    packageName = "com.immomo.momo",
                    activityClass = "com.immomo.momo.maintab.MaintabActivity",
                    pageKind = ChatPageKind.CHAT_LIST,
                    scannedNodeCount = 80,
                    editableInputCount = 0,
                    messageListCount = 0,
                    sendActionCount = 0,
                    messageRelatedViewIdCount = 0,
                    hasChatTab = true,
                    messageListTarget = null,
                    inputFieldTarget = null,
                    chatListViewport = ScreenRect(0, 120, 720, 1480),
                    chatListCandidates = listOf(candidate),
                    windowGeneration = 1L
                )
            }
            val logs = ArrayList<String>()
            var draftCalls = 0
            var historyLookups = 0
            var passedIdentity: ContactRowIdentity? = verified
            lateinit var runtime: AiReplyObservationRuntime
            val gesture = object : TestGestureApi {
                override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                    if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            }
            runtime = AiReplyObservationRuntime(
                scheduler = scheduler,
                sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port,
                chatMessagePort = port,
                chatSessionManagementPort = port,
                gesturePolicy = gesture,
                targetPackage = { "com.immomo.momo" },
                isAiReplyActive = { true },
                onLog = { line ->
                    logs.add(line)
                    if (mode != "FAILED" && line.contains("AI 会话绑定：已建立")) {
                        // Simulate the missing binding while keeping the verified row/navigation.
                        privateVisitOwner(runtime).currentSessionBinding = null
                    }
                    if (mode == "UNSAFE_FRESH_PAGE" &&
                        line.contains("已采集平台ID但当前会话绑定未就绪")
                    ) {
                        // The first message-read callback has already validated the original
                        // window. Change the live page just before fallback's independent read.
                        port.page = chatDetailSnapshot().copy(chatTitleText = "与Another Contact对话")
                    }
                },
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L,
                regionRefreshDebounceMs = 500L,
                resolveConversationIdentity = { _, _ ->
                    historyLookups++
                    verified // A name-only historical match must never be consulted in fallback.
                },
                prepareDraftHistory = { _, _, _ -> historyLookups++ },
                onDraftConversationObserved = { _, _, identity, _ ->
                    draftCalls++
                    passedIdentity = identity
                    true
                }
            )
            startPrivateRunFixture(runtime)
            runUntilLog(scheduler, logs, "AI Reply 启动准入[UNREAD_LOCKING]")
            fun expectedOutcomeReached(): Boolean = if (mode == "UNSAFE_FRESH_PAGE") {
                logs.any { it.contains("CURRENT_TARGET_NOT_CONFIRMED") }
            } else draftCalls == 1
            var steps = 0
            while (!expectedOutcomeReached() && steps < 100 && scheduler.pendingCount() > 0) {
                scheduler.runNext()
                steps++
            }
            assertTrue(
                "mode=$mode; steps=$steps; draftCalls=$draftCalls; " +
                    "lastLogs=${logs.takeLast(30)}",
                expectedOutcomeReached()
            )
            if (mode == "UNSAFE_FRESH_PAGE") {
                assertEquals(0, draftCalls)
                assertTrue(logs.any { it.contains("CURRENT_TARGET_NOT_CONFIRMED") })
            } else {
                assertEquals(1, draftCalls)
                assertNull("mode=$mode must not bind an unconfirmed platform ID", passedIdentity)
                assertEquals("mode=$mode must not load name-only history", 0, historyLookups)
            }
        }
    }

    @Test
    fun retryLaterDoesNotDraftBeforeIdentityTimeoutThenFallsBackToCurrentWindow() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            identityCaptureOutcomeOverride = ContactIdentityCaptureOutcome.waiting(
                ContactIdentityCaptureRequestResult.RETRY_LATER
            )
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(candidate),
                windowGeneration = 1L
            )
        }
        val logs = ArrayList<String>()
        var draftCalls = 0
        var historyLookups = 0
        val gesture = object : TestGestureApi {
            override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                return GestureSubmission.ACCEPTED
            }
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = gesture,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            resolveConversationIdentity = { _, _ -> historyLookups++; null },
            onDraftConversationObserved = { _, _, identity, _ ->
                assertNull(identity)
                draftCalls++
                true
            }
        )
        startPrivateRunFixture(runtime)
        runUntilLog(scheduler, logs, "AI Reply 启动准入[UNREAD_LOCKING]")
        runUntilLog(scheduler, logs, "AI 联系人身份采集中")
        assertEquals(0, draftCalls)
        scheduler.runNextWithDelay(15_000L) // No new page event: identity timeout still advances.
        runUntil(scheduler, 100) { draftCalls == 1 }
        assertEquals(0, historyLookups)
        assertTrue(logs.any { it.contains("IDENTITY_CAPTURE_TIMEOUT") })
    }

    @Test
    fun aiSessionManagerInspectsEachNewViewportBeforeContinuingUpward() {
        val scheduler = SharedRuntimeTestScheduler()
        val bottomUnknown = sessionCandidate(
            nameText = "Bottom Contact",
            completeBoundaryEvidence = true,
            unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.READ
        )
        val middleUnread = sessionCandidate(nameText = "Middle Contact", completeBoundaryEvidence = true)
        val topUnread = sessionCandidate(
            nameText = "Top Contact",
            completeBoundaryEvidence = true,
            unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.UNREAD
        )
        fun listPage(candidate: ChatListCandidateSnapshot) = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(candidate),
            windowGeneration = 1L
        )
        val topPage = listPage(topUnread)
        val bottomPage = listPage(bottomUnknown)
        val middlePage = listPage(middleUnread)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolveTapBoundsFromCandidate = true
            page = topPage
            pageAfterBack = middlePage
        }
        val commands = ArrayList<GestureIntentRequest>()
        var bottomSwipes = 0
        var upwardSwipes = 0
        val executor = object : TestGestureApi {
            override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                commands += command
                when {
                    command.kind == GestureKind.SWIPE && command.description.contains("向下搜索未读区域边界") -> {
                        bottomSwipes++
                        when (bottomSwipes) {
                            1 -> port.page = middlePage // First search swipe exposes additional explicit unread.
                            2 -> port.page = bottomPage // Next swipe exposes a fully read viewport.
                        }
                    }
                    command.kind == GestureKind.SWIPE && command.description.contains("从底部向上审视") -> {
                        upwardSwipes++
                        if (upwardSwipes == 1) port.page = middlePage
                    }
                    command.kind == GestureKind.TAP -> {
                        port.page = chatDetailSnapshot().copy(chatTitleText = "与Middle Contact对话")
                    }
                }
                listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                return GestureSubmission.ACCEPTED
            }
        }
        val logs = ArrayList<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = executor,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        runUntil(scheduler, 60) { port.messageReads == 1 }

        assertEquals(2, bottomSwipes) // Search only until the stable read-only viewport is confirmed.
        assertEquals(1, upwardSwipes) // The first upward swipe exposes the middle page.
        assertEquals(
            listOf(
                GestureKind.SWIPE, GestureKind.SWIPE, GestureKind.SWIPE,
                GestureKind.TAP
            ),
            commands.map { it.kind }
        ) // The stable read-only suffix stops bottom positioning before another upward swipe.
        val swipeDirections = commands.mapNotNull {
            (it.intent as? GestureIntent.VerticalSwipe)?.direction
        }
        assertEquals(listOf(VerticalSwipeDirection.UP, VerticalSwipeDirection.UP, VerticalSwipeDirection.DOWN), swipeDirections)
        assertTrue(logs.any { it.contains("顶部方向滑动后可见会话行发生变化；先审视当前新区域") })
        assertEquals("Middle Contact", port.resolvedTapCandidateNames.single())
        assertEquals(2, port.sessionListSamples) // Bottom and middle viewports are both archived.
    }

    @Test
    fun aiSessionManagerDoesNotConfirmBottomUntilDelayedFreshSnapshotsRemainStable() {
        val scheduler = SharedRuntimeTestScheduler()
        val first = sessionCandidate(
            nameText = "First Viewport",
            completeBoundaryEvidence = true,
            unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.UNREAD
        )
        val late = sessionCandidate(
            rowIndex = 1,
            nameText = "First Viewport",
            completeBoundaryEvidence = true,
            unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.READ
        )
        fun listPage(candidate: ChatListCandidateSnapshot) = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(candidate),
            windowGeneration = 1L
        )
        val firstPage = listPage(first)
        val latePage = listPage(late)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            page = firstPage
            // Introduce a viewport change during the independent physical-end check,
            // instead of tying the fixture to the retired startup swipe count.
            inspectionPages = emptyList()
        }
        var bottomSwipes = 0
        val logs = ArrayList<String>()
        val executor = object : TestGestureApi {
            override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                if (command.kind == GestureKind.SWIPE && command.description.contains("向下搜索未读区域边界")) {
                    bottomSwipes++
                }
                listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                return GestureSubmission.ACCEPTED
            }
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = executor,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = { message ->
                logs += message
                if (message.contains("向下搜索无进展计数=2")) port.page = latePage
            },
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        runUntilLog(scheduler, logs, "延迟边界复核发现列表发生迟到变化")

        assertTrue(bottomSwipes >= 2)
        assertTrue(logs.none { it.contains("底部边界经延迟独立快照复核通过") })
        assertTrue(logs.any { it.contains("撤销边界候选") })
    }

    @Test
    fun aiSessionManagerDoesNotConfirmBoundaryWhenVisibleRowEvidenceIsIncomplete() {
        val scheduler = SharedRuntimeTestScheduler()
        val completeStartupCandidate = sessionCandidate(
            nameText = "Partially Observed Contact",
            unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.UNREAD,
            completeBoundaryEvidence = true
        )
        val incompleteCandidate = sessionCandidate(
            nameText = "Partially Observed Contact",
            unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.UNREAD
        )
        fun listPage(candidate: ChatListCandidateSnapshot) = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(candidate),
            windowGeneration = 1L
        )
        // Only the initial viewport is complete. The next row is deliberately
        // incomplete so the bottom boundary must remain unconfirmed.
        val completeStartupPage = listPage(completeStartupCandidate)
        val incompletePage = listPage(incompleteCandidate)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            page = completeStartupPage
        }
        val logs = ArrayList<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    if (command.description.contains("向下搜索未读区域边界")) {
                        port.page = incompletePage
                    }
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        runUntilLog(scheduler, logs, "边界候选缺少完整可见行证据或稳定窗口身份")

        assertTrue(logs.any { it.contains("向下搜索无进展计数=2") })
        assertTrue(logs.none { it.contains("底部边界经延迟独立快照复核通过") })
    }

    @Test
    fun aiSessionManagerDoesNotConfirmBoundaryWithoutWindowIdentity() {
        val scheduler = SharedRuntimeTestScheduler()
        val visibleCandidate = sessionCandidate(
            nameText = "Visible Contact",
            unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.UNREAD,
            completeBoundaryEvidence = true,
            windowGeneration = 1L
        )
        val noWindowCandidate = sessionCandidate(
            nameText = "Visible Contact",
            unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.UNREAD,
            completeBoundaryEvidence = true,
            windowGeneration = 0L
        )
        fun listPage(candidate: ChatListCandidateSnapshot, generation: Long) = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(candidate),
            windowGeneration = generation
        )
        // Keep a valid identity for the initial viewport; remove it only during
        // the search so this test still targets the bottom-boundary safety check.
        val startupPage = listPage(visibleCandidate, 1L)
        val noWindowPage = listPage(noWindowCandidate, 0L)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            page = startupPage
        }
        val logs = ArrayList<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    if (command.description.contains("向下搜索未读区域边界")) {
                        port.page = noWindowPage
                    }
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        runUntilLog(scheduler, logs, "边界候选缺少完整可见行证据或稳定窗口身份")

        assertTrue(logs.any { it.contains("向下搜索无进展计数=2") })
        assertTrue(logs.none { it.contains("底部边界经延迟独立快照复核通过") })
    }

    @Test
    fun aiSessionManagerPausesBoundaryConfirmationWhenWindowGenerationChanges() {
        val scheduler = SharedRuntimeTestScheduler()
        val first = sessionCandidate(
            nameText = "First Viewport",
            unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.UNREAD,
            completeBoundaryEvidence = true,
            windowGeneration = 1L
        )
        val switchedWindow = sessionCandidate(
            nameText = "First Viewport",
            unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.UNREAD,
            completeBoundaryEvidence = true,
            windowGeneration = 2L
        )
        fun listPage(candidate: ChatListCandidateSnapshot, generation: Long) = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(candidate),
            windowGeneration = generation
        )
        val firstPage = listPage(first, 1L)
        val switchedWindowPage = listPage(switchedWindow, 2L)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            page = firstPage
            // The mandatory startup-admission swipe adds one pre-dispatch inspection.
            // Present the changed generation only after the boundary candidate is formed,
            // so this test covers delayed confirmation rather than pre-scroll rejection.
            inspectionPages = listOf(
                firstPage, firstPage, firstPage, firstPage,
                firstPage, firstPage, switchedWindowPage
            )
        }
        val logs = ArrayList<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        runUntilLog(scheduler, logs, "AI 会话管理已暂停：延迟边界复核未能确认同一会话列表页面")

        assertTrue(logs.any { it.contains("PAUSED_CHECKPOINT_SAVED") &&
            it.contains("PRIVATE_LIST_BOUNDARY_PAGE_CHANGED") })
        assertTrue(logs.any { it.contains("AI 私聊暂停分类[RETRYABLE]") &&
            it.contains("PRIVATE_LIST_BOUNDARY_PAGE_CHANGED") })
        assertTrue(logs.none { it.contains("底部边界经延迟独立快照复核通过") })
    }

    @Test
    fun aiSessionManagerContinuesScanWhenReturnedListViewportChangesAfterSession() {
        val scheduler = SharedRuntimeTestScheduler()
        val firstCandidate = sessionCandidate(nameText = "First Contact", completeBoundaryEvidence = true)
        val externallyVisibleRead = sessionCandidate(nameText = "Other Contact", completeBoundaryEvidence = true, unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.READ)
        fun listPage(candidate: ChatListCandidateSnapshot) = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(candidate),
            windowGeneration = 1L
        )
        val originalPage = listPage(firstCandidate)
        val externallyMovedPage = listPage(externallyVisibleRead)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolveTapBoundsFromCandidate = true
            page = originalPage
            pageAfterBack = externallyMovedPage
        }
        val commands = ArrayList<GestureIntentRequest>()
        val executor = object : TestGestureApi {
            override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                commands += command
                if (command.kind == GestureKind.TAP) {
                    port.page = chatDetailSnapshot().copy(chatTitleText = "与First Contact对话")
                }
                listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                return GestureSubmission.ACCEPTED
            }
        }
        val logs = ArrayList<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = executor,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        runUntil(scheduler, 60) { port.messageReads == 1 }

        assertEquals(1, commands.count { it.kind == GestureKind.TAP })
        assertEquals(GestureKind.TAP, commands.last().kind)
        assertTrue(logs.none { it.contains("未发出滚动手势时可见会话身份序列发生变化；当前列表位置不可信") })
    }

    @Test
    fun aiSessionManagerRejectsHeaderMismatchAndSchedulesSafeReturn() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(candidate),
                windowGeneration = 1L,
            )
        }
        val logs = ArrayList<String>()
        val executor = object : TestGestureApi {
            override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                if (command.kind == GestureKind.TAP) {
                    port.page = chatDetailSnapshot().copy(chatTitleText = "与Different Contact对话")
                }
                listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                return GestureSubmission.ACCEPTED
            }
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = executor,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        runUntilLog(scheduler, logs, "AI Reply 启动准入[UNREAD_LOCKING]")
        runUntil(scheduler, 40) { port.headerValidationDiagnostics > 0 }
        assertTrue(logs.any { it.contains("聊天页顶部名称校验未通过") })

        assertEquals(0, port.messageReads)
        assertEquals(1, port.headerValidationDiagnostics)
        assertEquals(candidate.rowIndex, port.lastExpectedSessionCandidate?.rowIndex)
        assertEquals(candidate.nameSource, port.lastExpectedSessionCandidate?.nameSource)
        assertTrue(logs.any { it.contains("聊天页顶部名称校验未通过") })
        assertTrue(logs.any { it.contains("诊断入口=延迟页面复核") })
        assertTrue(logs.any { it.contains("共同前缀字符数=") && it.contains("页面未匹配字符数=") })
        assertTrue(logs.none { it.contains("Different Contact") || it.contains("Sample Contact") })
    }

    @Test
    fun aiSessionManagerSkipsHeaderMismatchAndContinuesWithNextPrivateSession() {
        val scheduler = SharedRuntimeTestScheduler()
        val first = sessionCandidate(
            rowIndex = 0,
            nameText = "Sample Contact",
            completeBoundaryEvidence = true
        )
        val second = sessionCandidate(
            rowIndex = 1,
            nameText = "Next Contact",
            completeBoundaryEvidence = true
        )
        val listPage = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(first, second),
            windowGeneration = 1L,
        )
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolveTapBoundsFromCandidate = true
            page = listPage
            pageAfterBack = listPage
        }
        val logs = ArrayList<String>()
        val commands = ArrayList<GestureKind>()
        var saved: PrivateMessagesTraversalCheckpoint? = null
        var rejectedVisit: UnfinishedPrivateSession? = null
        var failedParkingSaves = 0
        val rejectedKey = ChatSessionManagementPolicy.stableSessionKey(second)
        val repository = object : PrivateMessagesTraversalCheckpointRepository {
            override fun load(nowEpochMs: Long) = saved
            override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) {
                val parked = checkpoint.unfinishedSessions.singleOrNull {
                    it.sourceKey == rejectedKey &&
                        it.disposition == UnfinishedPrivateSessionDisposition.SEND_DEFERRED_THIS_ROUND
                }
                if (parked != null && rejectedVisit == null) {
                    assertEquals(0, port.navigateBackCalls)
                    assertEquals(0, port.messageReads)
                    if (failedParkingSaves == 0) {
                        failedParkingSaves++
                        assertTrue(saved?.unfinishedSessions?.any {
                            it.sourceKey == rejectedKey && it.awaitingDetailVerification
                        } == true)
                        error("injected rejected-detail checkpoint failure")
                    }
                    rejectedVisit = parked
                }
                saved = checkpoint
            }
            override fun clear() { saved = null }
        }
        val executor = object : TestGestureApi {
            var tapCount = 0
            override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                commands += command.kind
                if (command.kind == GestureKind.TAP) {
                    tapCount++
                    port.page = chatDetailSnapshot().copy(
                        chatTitleText = if (tapCount == 1) "与Wrong Contact对话" else "与Sample Contact对话"
                    )
                }
                listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                return GestureSubmission.ACCEPTED
            }
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = executor,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            privateMessagesCheckpointRepository = repository,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        runUntilLog(scheduler, logs, "AI Reply 启动准入[UNREAD_LOCKING]")
        runUntil(scheduler, 80) { port.messageReads == 1 }
        assertEquals(1, failedParkingSaves)
        assertEquals(rejectedKey, requireNotNull(rejectedVisit).sourceKey)
        assertTrue(requireNotNull(rejectedVisit).awaitingDetailVerification)
        assertTrue(logs.any { it.contains("PRIVATE_HISTORY REJECTED_DETAIL_DEFER_WAIT") })
        assertTrue(logs.any { it.contains("PRIVATE_HISTORY REJECTED_DETAIL_DEFERRED") })

        assertEquals(1, port.headerValidationDiagnostics)
        assertEquals(1, port.navigateBackCalls)
        assertEquals(listOf("Next Contact", "Sample Contact"), port.resolvedTapCandidateNames)
        assertEquals(
            listOf(GestureKind.TAP, GestureKind.TAP),
            commands.filter { it == GestureKind.TAP }
        ) // The two unread sessions are processed in order after bottom positioning.
        assertTrue(commands.first() == GestureKind.SWIPE)
        assertEquals(1, port.messageReads)
        assertTrue(logs.any { it.contains("已拒绝当前会话；返回事实=PLATFORM_ACCEPTED") })
        assertTrue(logs.any { it.contains("页面跳转及聊天页顶部名称验证通过；匹配方式=WRAPPED_CONVERSATION_TITLE；开始只读采集") })
        assertTrue(logs.none { it.contains("Wrong Contact") })
    }

    @Test
    fun aiReplyChecksCurrentPositionBeforeAnySwipeAndDoesNotTreatUnknownAsNoUnread() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(
            unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.UNKNOWN,
            completeBoundaryEvidence = true
        )
        val listPage = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(candidate),
            chatListUnreadDiagnostics = ChatListUnreadDiagnostics(
                statusNewNodeCount = 1,
                statusNewUnknownCount = 1,
                statusNewNonNumericValueCount = 1
            ),
            windowGeneration = 1L
        )
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            page = listPage
        }
        val sequence = ArrayList<String>()
        val logs = ArrayList<String>()
        val executor = object : TestGestureApi {
            override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                if (command.kind == GestureKind.SWIPE) sequence += "SWIPE"
                listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                return GestureSubmission.ACCEPTED
            }
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = executor,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = { message ->
                logs += message
                if (message.contains("AI Reply 启动检查")) sequence += "CURRENT_POSITION_CHECK"
            },
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            chooseRandomInt = { minimum, _ -> minimum }
        )

        startPrivateRunFixture(runtime)
        runUntilLog(scheduler, logs, "AI Reply 启动准入[UNREAD_STATE_UNKNOWN]")

        assertTrue(sequence.indexOf("CURRENT_POSITION_CHECK") >= 0)
        assertFalse("UNKNOWN must be resolved before any swipe", sequence.contains("SWIPE"))
        assertTrue(logs.any { it.contains("当前已确认列表视口存在 UNKNOWN") })
        assertTrue(logs.any { it.contains("UNKNOWN") && it.contains("暂停") })
        assertFalse(scheduler.hasPendingDelay(1_200L))
        assertFalse(scheduler.hasPendingDelay(30_000L))
        assertEquals(0, port.receivedGreetingsIdleSteps)
    }

    @Test
    fun confirmedNoUnreadOrdinaryInboxTransitionsToReceivedGreetingsOnce() {
        val scheduler = SharedRuntimeTestScheduler()
        val readCandidate = sessionCandidate(
            completeBoundaryEvidence = true,
            unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.READ
        )
        val listPage = inboxWithSingleCandidateAtGenerationOne(readCandidate)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            page = listPage
        }
        val submittedCommands = ArrayList<GestureIntentRequest>()
        val logs = ArrayList<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    submittedCommands += command
                    listener.onResult(
                        GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED)
                    )
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            chooseRandomInt = { minimum, _ -> minimum }
        )

        startPrivateRunFixture(runtime)
        markPrivateStartupReadyForDownstreamFixture(runtime)
        runUntil(scheduler, 40) { port.receivedGreetingsIdleSteps > 0 }
        assertTrue(logs.any { it.contains("AI Reply：切换收到的招呼自动回复任务") })

        val directions = submittedCommands.mapNotNull {
            (it.intent as? GestureIntent.VerticalSwipe)?.direction
        }
        assertEquals(
            listOf(VerticalSwipeDirection.DOWN, VerticalSwipeDirection.DOWN),
            directions
        )
        assertEquals(1, port.receivedGreetingsIdleSteps)
        assertTrue(logs.any { it.contains("启动准入[UNREAD_BOUNDARY_CONFIRMED]") })
        assertTrue(logs.any { it.contains("顶部边界经延迟独立快照复核通过") })
        assertFalse(logs.any { it.contains("底部边界经延迟独立快照复核通过") })
        assertFalse(logs.any { it.contains("随机待机") || it.contains("模拟回复人数") || it.contains("模拟处理目标") })

        // A fully searched but absent greeting entry is normal completion in the inbox.
        port.provideMessageTabPositionEvidence = true
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.ENTRY_NOT_FOUND
        runUntilLog(scheduler, logs, "跨任务交接[ENTRY_ABSENT]")
        runUntilLog(scheduler, logs, "跨任务交接[PRIVATE_LEASE_TRANSFERRED]")
        assertEquals(0, port.receivedGreetingsPriorityReturns)
        assertEquals(1, port.receivedGreetingsConfirmedReturns)
        assertTrue(logs.any { it.contains("AI Reply 低频待机") })
    }

    @Test
    fun receivedGreetingsDraftUsesCurrentIdentityWithoutStoredHistoryAndPreservesSample() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val verified = ContactRowIdentity(
            snapshotId = "greeting-avatar-proof",
            temporaryUserId = "greeting-row",
            contactId = "greeting-platform-id",
            confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
        )
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.DETAIL_READY
            receivedGreetingsContactIdentity = verified
            receivedGreetingsRowKeyHash = "greeting-row-hash"
            receivedGreetingsDisplayName = "Sample Contact"
            simulateStructureThenOcr = true
            ocrDebugTextByRowIndex = mapOf(1 to "CURRENT_GREETING_OCR")
            page = chatDetailSnapshot()
        }
        var storedIdentityLookups = 0
        var historyPreloads = 0
        var privateDraftCallbacks = 0
        var greetingDraftCallbacks = 0
        var observedIdentity: ContactRowIdentity? = null
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(
                port, null,
                onGreetingDraftConversationObserved = { batch, _, identity, _, _ ->
                    greetingDraftCallbacks++
                    observedIdentity = identity
                    assertTrue(batch.ocrAttempted)
                    assertEquals(1, batch.ocrRecognizedTargetCount)
                    true
                }
            ),
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            resolveConversationIdentity = { _, _ ->
                storedIdentityLookups++
                error("Greeting draft must not consult stored contacts")
            },
            prepareDraftHistory = { _, _, _ -> historyPreloads++ },
            onDraftConversationObserved = { _, _, _, _ ->
                privateDraftCallbacks++
                true
            },
        )
        AiReplyObservationRuntime::class.java.getDeclaredField("sessionRunStarted").apply {
            isAccessible = true
        }.setBoolean(runtime, true)
        val greetingsFlow = AiReplyObservationRuntime::class.java.getDeclaredField("receivedGreetingsTaskFlow").apply {
            isAccessible = true
        }.get(runtime) as ReceivedGreetingsTaskFlowController
        assertTrue(greetingsFlow.claimOwnership("test current greeting context"))
        greetingsFlow.markStarted()
        val readVisible = AiReplyObservationRuntime::class.java.getDeclaredMethod(
            "readVisibleMessages", ChatPageSnapshot::class.java
        ).apply { isAccessible = true }
        readVisible.invoke(runtime, port.page)
        runUntil(scheduler, 40) { greetingDraftCallbacks == 1 }
        assertEquals(1, greetingDraftCallbacks)
        assertEquals(0, privateDraftCallbacks)
        assertEquals(0, storedIdentityLookups)
        assertEquals(0, historyPreloads)
        assertEquals(verified, observedIdentity)
        assertEquals(1, port.ocrAsyncReadRequests)
        assertEquals(1, port.persistedChatSamples)
        assertTrue("Greeting sample must keep its current OCR batch", port.lastPersistedBatch?.ocrAttempted == true)

        // An expired greeting lease must not dispatch another callback or save the same batch.
        assertTrue(greetingsFlow.releaseOwnership("test stale OCR callback"))
        val handleBatch = AiReplyObservationRuntime::class.java.getDeclaredMethod(
            "handleMessageReadBatch", ChatMessageBatch::class.java, ChatPageSnapshot::class.java
        ).apply { isAccessible = true }
        handleBatch.invoke(runtime, requireNotNull(port.lastPersistedBatch), port.page)
        assertEquals(1, greetingDraftCallbacks)
        assertEquals(1, port.persistedChatSamples)
        assertTrue(logs.any { it.contains("STALE_TASK_IGNORED") })
    }

    @Test
    fun greetingSingleAdmissionRejectsIncompleteProofBeforeAnyMessageRead() {
        for (scenario in listOf("DETAIL_NOT_READY", "IDENTITY_UNVERIFIED", "SOURCE_ROW_MISSING",
            "HEADER_MISMATCH", "WINDOW_MISMATCH")
        ) {
            val scheduler = SharedRuntimeTestScheduler()
            val logs = ArrayList<String>()
            val port = greetingDraftTestPort()
            when (scenario) {
                "DETAIL_NOT_READY" ->
                    port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.NAVIGATING
                "IDENTITY_UNVERIFIED" ->
                    port.receivedGreetingsContactIdentity =
                        requireNotNull(port.receivedGreetingsContactIdentity).copy(
                            confidence = ContactIdentityConfidence.UNRESOLVED
                        )
                "SOURCE_ROW_MISSING" -> port.receivedGreetingsRowKeyHash = null
                "HEADER_MISMATCH" -> port.page = port.page.copy(chatTitleText = "Other chat")
                "WINDOW_MISMATCH" -> port.page = port.page.copy(packageName = "foreign.package")
            }
            var drafts = 0
            val runtime = greetingRuntimeFixture(
                scheduler, port, logs, greetingDraft = { drafts++; true }
            )
            activateGreetingTestFlow(runtime)
            readGreetingTestMessages(runtime, port.page)
            assertEquals("scenario=$scenario", 0, port.messageReads)
            assertEquals("scenario=$scenario", 0, port.ocrAsyncReadRequests)
            assertEquals("scenario=$scenario", 0, port.persistedChatSamples)
            assertEquals("scenario=$scenario", 0, drafts)
            assertFalse("scenario=$scenario", logs.any { it.contains("GREETING_CHAT_BINDING_CREATED") })
            assertTrue("scenario=$scenario logs=$logs", logs.any { it.contains("GREETING_CHAT_BINDING_REJECTED") })
        }
    }

    @Test
    fun repeatedGreetingObservationsDoNotRestartOcrBeforeCallbackDelivery() {
        for (sendPending in listOf(false, true)) {
            val scheduler = SharedRuntimeTestScheduler()
            val logs = ArrayList<String>()
            val port = greetingDraftTestPort().apply { deferNextOcrRead = true }
            var drafts = 0
            var confirmations = 0
            val runtime = greetingRuntimeFixture(
                scheduler, port, logs, greetingDraft = { drafts++; true },
                sendConfirmation = {
                    if (sendPending) confirmations++
                    if (sendPending) com.freedom.features.aireply.shared.reply.SendConfirmationResult.WAITING
                    else com.freedom.features.aireply.shared.reply.SendConfirmationResult.NOT_PENDING
                },
                sendConfirmationPending = { sendPending }
            )
            activateGreetingTestFlow(runtime)
            readGreetingTestMessages(runtime, port.page)
            repeat(100) { readGreetingTestMessages(runtime, port.page) }
            assertEquals(1, port.ocrAsyncReadRequests)
            val structureReads = port.messageReads
            port.completeDeferredOcrRead()
            repeat(100) { readGreetingTestMessages(runtime, port.page) }
            assertEquals(1, port.ocrAsyncReadRequests)
            assertEquals(structureReads + 1, port.messageReads)
            assertEquals(0, drafts)
            assertEquals(0, confirmations)
            runUntil(scheduler, 40) { if (sendPending) confirmations == 1 else drafts == 1 }
            assertEquals(1, port.ocrAsyncReadRequests)
            assertEquals(0, port.navigateBackCalls)
        }
    }

    @Test
    fun busyGreetingOcrIsDeferredWithoutFailureBudgetOrSendProof() {
        for (sendPending in listOf(false, true)) {
            val scheduler = SharedRuntimeTestScheduler()
            val logs = ArrayList<String>()
            val port = greetingDraftTestPort().apply { deferNextOcrAdmission = true }
            var drafts = 0
            var confirmations = 0
            val runtime = greetingRuntimeFixture(
                scheduler, port, logs, greetingDraft = { drafts++; true },
                sendConfirmation = {
                    if (sendPending) confirmations++
                    if (sendPending) com.freedom.features.aireply.shared.reply.SendConfirmationResult.WAITING
                    else com.freedom.features.aireply.shared.reply.SendConfirmationResult.NOT_PENDING
                },
                sendConfirmationPending = { sendPending }
            )
            activateGreetingTestFlow(runtime)
            readGreetingTestMessages(runtime, port.page)
            runUntil(scheduler, 30) { logs.any { it.contains("AI OCR[ADMISSION_DEFERRED]") } }
            assertEquals(1, port.ocrAsyncReadRequests)
            repeat(100) { readGreetingTestMessages(runtime, port.page) }
            assertEquals(1, port.ocrAsyncReadRequests)
            assertEquals(0, drafts)
            assertEquals(0, confirmations)
            assertEquals(0, port.persistedChatSamples)
            assertEquals(0, port.navigateBackCalls)
            assertFalse(logs.any { it.contains("AI 消息复读：") })
            assertTrue(scheduler.hasPendingDelay(500L))
            scheduler.runNextWithDelay(500L)
            // Re-admission is a new read of the current page, not the deferred batch.
            readGreetingTestMessages(runtime, port.page)
            assertEquals(2, port.ocrAsyncReadRequests)
            runUntil(scheduler, 40) { if (sendPending) confirmations == 1 else drafts == 1 }
        }
    }

    @Test
    fun greetingDetailBindingIsEstablishedOnceBeforeOcrAndReusedForSameWindow() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = greetingDraftTestPort().apply { deferNextOcrRead = true }
        var drafts = 0
        val runtime = greetingRuntimeFixture(
            scheduler, port, logs, greetingDraft = { drafts++; true }
        )
        activateGreetingTestFlow(runtime)
        readGreetingTestMessages(runtime, port.page)
        assertEquals(1, port.ocrAsyncReadRequests)
        assertEquals(1, logs.count { it.contains("GREETING_CHAT_BINDING_CREATED") })

        // Re-entry from a fresh observer must keep the exact same binding. An adapter
        // status change does not grant a new conversation or invalidate a verified OCR.
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.NAVIGATING
        assertTrue(ensureGreetingChatBindingForTest(runtime, port.page, logs))
        assertEquals(1, port.ocrAsyncReadRequests)
        assertEquals(1, logs.count { it.contains("GREETING_CHAT_BINDING_CREATED") })
        assertFalse(logs.any { it.contains("GREETING_CHAT_BINDING_REJECTED") })
        port.completeDeferredOcrRead()
        runUntil(scheduler, 40) { drafts == 1 }
        assertEquals(1, drafts)
        assertEquals(1, port.persistedChatSamples)
        assertTrue(logs.any { it.contains("GREETING_CHAT_OCR_REVALIDATED") })
    }

    @Test
    fun boundGreetingReadPreparationToleratesOnlyMissingHeaderOnSameVisitWindow() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = greetingDraftTestPort().apply {
            simulateStructureThenOcr = true
            ocrDebugTextByRowIndex = null
        }
        var drafts = 0
        val runtime = greetingRuntimeFixture(
            scheduler, port, logs, greetingDraft = { drafts++; true }
        )
        val flow = activateGreetingTestFlow(runtime)
        assertTrue(ensureGreetingChatBindingForTest(runtime, port.page, logs))
        val originalBinding = requireNotNull(flow.greetingChatBinding)

        // Keep only same-window structural preparation available during a temporary
        // header gap. The shared read-result gate still requires the full binding before
        // any OCR, model callback, sample persistence or business completion.
        port.page = port.page.copy(chatTitleText = null)
        assertTrue(ensureGreetingChatBindingForTest(runtime, port.page, logs))
        assertTrue(flow.greetingChatBinding === originalBinding)
        readGreetingTestMessages(runtime, port.page)
        assertEquals(1, port.messageReads)
        assertEquals(0, port.ocrAsyncReadRequests)
        assertEquals(0, drafts)
        assertEquals(0, port.persistedChatSamples)
        assertEquals(0, port.greetingDetailSuccessfulCompletions)

        // A conflicting title or a different message-list window generation cannot
        // borrow the existing read-preparation allowance or replace its binding.
        port.page = port.page.copy(chatTitleText = "与Another Person对话")
        assertFalse(ensureGreetingChatBindingForTest(runtime, port.page, logs))
        port.page = chatDetailSnapshot(windowGeneration = 8L).copy(chatTitleText = null)
        assertFalse(ensureGreetingChatBindingForTest(runtime, port.page, logs))
        assertTrue(flow.greetingChatBinding === originalBinding)
        assertEquals(0, drafts)
        assertEquals(0, port.persistedChatSamples)
    }

    @Test
    fun receivedGreetingBindsBeforeOcrAndKeepsSameChatWhenDetailStatusTemporarilyChanges() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val verified = ContactRowIdentity(
            snapshotId = "verified-profile",
            temporaryUserId = "greeting-row",
            contactId = "greeting-contact-123",
            confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
        )
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.DETAIL_READY
            receivedGreetingsContactIdentity = verified
            receivedGreetingsRowKeyHash = "greeting-hashed-row"
            receivedGreetingsDisplayName = "Sample Contact"
            simulateStructureThenOcr = true
            deferNextOcrRead = true
            ocrDebugTextByRowIndex = mapOf(1 to "newly-read-ocr")
            page = chatDetailSnapshot()
        }
        var greetingDrafts = 0
        var privateDrafts = 0
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(
                port, null,
                onGreetingDraftConversationObserved = { batch, _, identity, _, _ ->
                    greetingDrafts++
                    assertEquals(verified, identity)
                    assertTrue(batch.ocrAttempted)
                    true
                }
            ),
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            onDraftConversationObserved = { _, _, _, _ -> privateDrafts++; true },
        )
        AiReplyObservationRuntime::class.java.getDeclaredField("sessionRunStarted").apply {
            isAccessible = true
        }.setBoolean(runtime, true)
        val flow = AiReplyObservationRuntime::class.java.getDeclaredField("receivedGreetingsTaskFlow").apply {
            isAccessible = true
        }.get(runtime) as ReceivedGreetingsTaskFlowController
        assertTrue(flow.claimOwnership("greeting test ownership"))
        flow.markStarted()
        AiReplyObservationRuntime::class.java.getDeclaredMethod(
            "readVisibleMessages", ChatPageSnapshot::class.java
        ).apply { isAccessible = true }.invoke(runtime, port.page)
        assertTrue("Source binding must precede the OCR callback", logs.any { it.contains("GREETING_CHAT_BINDING_CREATED") })
        assertEquals(1, port.ocrAsyncReadRequests)
        assertEquals(0, greetingDrafts)
        assertEquals(0, port.persistedChatSamples)

        // The selected row and live chat are unchanged, but the adapter's one-off status
        // temporarily loses DETAIL_READY while OCR is running. The bound conversation wins.
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.NAVIGATING
        port.completeDeferredOcrRead()
        runUntil(scheduler, 40) { greetingDrafts == 1 }
        assertEquals(1, greetingDrafts)
        assertEquals(0, privateDrafts)
        assertEquals(1, port.persistedChatSamples)
        assertTrue(logs.any { it.contains("GREETING_CHAT_OCR_REVALIDATED") })
        assertFalse(logs.any { it.contains("CHAT_ENTRY_NOT_BOUND") })
    }

    @Test
    fun receivedGreetingLateOcrRejectsChangedRowIdWindowHeaderOrTaskLease() {
        for (change in listOf("ROW", "ID", "TITLE", "WINDOW", "LEASE", "RUN")) {
            val scheduler = SharedRuntimeTestScheduler()
            val logs = ArrayList<String>()
            val taskCoordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
            var runGeneration = 12L
            val verified = ContactRowIdentity(
                snapshotId = "verified-profile",
                temporaryUserId = "greeting-row",
                contactId = "greeting-platform-123",
                confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
            )
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                receivedGreetingsWorkflowEnabled = true
                receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.DETAIL_READY
                receivedGreetingsContactIdentity = verified
                receivedGreetingsRowKeyHash = "original-greeting-row-hash"
                receivedGreetingsDisplayName = "Sample Contact"
                simulateStructureThenOcr = true
                deferNextOcrRead = true
                ocrDebugTextByRowIndex = mapOf(1 to "greeting-current-message")
                page = chatDetailSnapshot()
            }
            var greetingDrafts = 0
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler,
                sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port,
                chatMessagePort = port,
                chatSessionManagementPort = port,
                receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(
                    port, null,
                    onGreetingDraftConversationObserved = { _, _, _, _, _ -> greetingDrafts++; true }
                ),
                gesturePolicy = NoOpGestureApi,
                targetPackage = { "com.immomo.momo" },
                isAiReplyActive = { true },
                onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L,
                regionRefreshDebounceMs = 500L,
                taskCoordinator = taskCoordinator,
                currentRunGeneration = { runGeneration },
            )
            AiReplyObservationRuntime::class.java.getDeclaredField("sessionRunStarted").apply {
                isAccessible = true
            }.setBoolean(runtime, true)
            val flow = AiReplyObservationRuntime::class.java.getDeclaredField("receivedGreetingsTaskFlow").apply {
                isAccessible = true
            }.get(runtime) as ReceivedGreetingsTaskFlowController
            assertTrue(flow.claimOwnership("start greeting OCR"))
            flow.markStarted()
            AiReplyObservationRuntime::class.java.getDeclaredMethod(
                "readVisibleMessages", ChatPageSnapshot::class.java
            ).apply { isAccessible = true }.invoke(runtime, port.page)
            assertEquals("change=$change", 1, port.ocrAsyncReadRequests)
            assertTrue(logs.any { it.contains("GREETING_CHAT_BINDING_CREATED") })
            when (change) {
                "ROW" -> port.receivedGreetingsRowKeyHash = "different-row-hash"
                "ID" -> port.receivedGreetingsContactIdentity = verified.copy(contactId = "different-contact")
                "TITLE" -> port.page = chatDetailSnapshot().copy(chatTitleText = "与Another Person对话")
                "WINDOW" -> port.page = chatDetailSnapshot(windowGeneration = 2L)
                "LEASE" -> {
                    val old = requireNotNull(taskCoordinator.currentLease())
                    assertTrue(taskCoordinator.transfer(old, "AI_REPLY_PRIVATE_MESSAGES") != null)
                }
                "RUN" -> runGeneration = 13L
            }
            port.completeDeferredOcrRead()
            runUntil(scheduler, 40) { logs.any {
                it.contains("GREETING_CHAT_OCR_REJECTED") || it.contains("GREETING_CHAT_BATCH_REJECTED")
            } }
            assertEquals("change=$change", 0, greetingDrafts)
            assertEquals("change=$change", 0, port.persistedChatSamples)
        }
    }

    @Test
    fun l08cGreetingStableVisualTailDefersWithoutDraftOrSendReceipt() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = greetingDraftTestPort().apply { visualOnlyMessages = true }
        var drafts = 0
        val runtime = greetingRuntimeFixture(scheduler, port, logs, greetingDraft = { drafts++; true })
        activateGreetingTestFlow(runtime)
        readGreetingTestMessages(runtime, port.page)
        runUntil(scheduler, 60) { logs.any { it.contains("GREETING_READ_DEFERRED") } }
        assertEquals(1, port.greetingVisualDeferralCalls)
        assertEquals(0, drafts)
        assertEquals(0, port.greetingSendJournalWrites)
        assertEquals(0, port.greetingDetailSuccessfulCompletions)
        assertTrue(logs.none { it.contains("GREETING_SEND_COMPLETED") })
    }

    @Test
    fun greetingOcrSavedWithoutDraftNeverCompletesOrReturns() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = greetingDraftTestPort()
        val runtime = greetingRuntimeFixture(
            scheduler = scheduler, port = port, logs = logs,
            greetingDraft = { false }
        )
        val flow = activateGreetingTestFlow(runtime)
        readGreetingTestMessages(runtime, port.page)
        runUntil(scheduler, 50) { logs.any { it.contains("GREETING_DRAFT_NOT_READY") } }
        assertEquals(1, port.persistedChatSamples)
        assertEquals(0, port.greetingDetailCompletionCalls)
        assertEquals(0, port.greetingDetailSuccessfulCompletions)
        assertTrue(flow.isActive)
        assertFalse(logs.any { it.contains("GREETING_SEND_COMPLETED") })
    }

    @Test
    fun submittedGreetingSendRequiresOcrBeforeConfirmationAndSchedulesNextRead() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = greetingDraftTestPort()
        var confirmationCalls = 0
        val runtime = greetingRuntimeFixture(
            scheduler = scheduler, port = port, logs = logs, greetingDraft = { false },
            sendConfirmation = {
                confirmationCalls++
                com.freedom.features.aireply.shared.reply.SendConfirmationResult.WAITING
            },
            sendConfirmationPending = { true }
        )
        activateGreetingTestFlow(runtime)
        readGreetingTestMessages(runtime, port.page)
        assertEquals(1, port.ocrAsyncReadRequests)
        assertEquals(0, confirmationCalls) // No confirmation on the structure-only batch.
        runUntil(scheduler, 30) { confirmationCalls == 1 }
        assertTrue(logs.any { it.contains("AI 发送确认[OCR_REVALIDATED]") })
        assertTrue(logs.any { it.contains("AI 发送确认[RECHECK_SCHEDULED]") })
        assertTrue(scheduler.hasPendingDelay(500L))
        assertEquals(0, port.greetingDetailCompletionCalls)
        assertEquals(0, port.navigateBackCalls)
    }

    @Test
    fun l10cGreetingEngineFaultKeepsPendingSendUntilFreshProofAndSingleSafeReturn() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = greetingDraftTestPort().apply { invalidateNextOcrRead = true }
        var pending = true
        var confirmationCalls = 0
        var draftCalls = 0
        val runtime = greetingRuntimeFixture(
            scheduler, port, logs, greetingDraft = { draftCalls++; true },
            sendConfirmation = {
                confirmationCalls++
                pending = false
                com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED
            },
            consumeSendId = { "l10c-greeting-confirmed" },
            sendConfirmationPending = { pending }
        )
        val flow = activateGreetingTestFlow(runtime)
        readGreetingTestMessages(runtime, port.page)
        runUntil(scheduler, 30) {
            logs.any { it.contains("AI 发送确认[OCR_REJECTED] reason=OCR_READ_INVALIDATED") }
        }
        assertTrue(pending)
        assertTrue(flow.ownsTask())
        assertEquals(0, confirmationCalls)
        assertEquals(0, draftCalls)
        assertEquals(0, port.greetingSendJournalWrites)
        assertEquals(0, port.greetingDetailCompletionCalls)
        assertTrue(scheduler.hasPendingDelay(500L))
        repeat(4) { runtime.schedule(event(AccessibilityEventType.WINDOW_CONTENT_CHANGED)) }
        assertTrue(scheduler.hasPendingDelay(500L))
        scheduler.runNextWithDelay(500L)
        // The scheduled read may already have started. The coordinator coalesces duplicates.
        readGreetingTestMessages(runtime, port.page)
        runUntilShortestDelay(scheduler, 40) { port.greetingDetailCompletionCalls == 1 }
        assertFalse(pending)
        assertEquals(1, confirmationCalls)
        assertEquals(0, draftCalls)
        assertEquals(1, port.greetingSendJournalWrites)
        assertEquals(1, port.greetingDetailSuccessfulCompletions)
        assertEquals(0, port.navigateBackCalls)
    }

    @Test
    fun sendConfirmationReadDeferredExplainsPageAndTaskLeaseWithoutChangingGate() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = greetingDraftTestPort()
        val runtime = greetingRuntimeFixture(
            scheduler, port, logs, greetingDraft = { false },
            sendConfirmationPending = { true }
        )
        val method = AiReplyObservationRuntime::class.java.getDeclaredMethod(
            "sendConfirmationReadDeferredReason", ChatPageSnapshot::class.java, java.lang.Boolean.TYPE
        ).apply { isAccessible = true }
        assertEquals("PAGE_NOT_CONFIRMED", method.invoke(runtime, port.page, false))
        assertEquals("RUN_NOT_STARTED", method.invoke(runtime, port.page, true))
        val flow = activateGreetingTestFlow(runtime)
        assertEquals("GREETING_BINDING_MISSING", method.invoke(runtime, port.page, true))
        readGreetingTestMessages(runtime, port.page)
        assertTrue(flow.isActive)
        assertEquals("GREETING_CHAT_HEADER_MISMATCH",
            method.invoke(runtime, port.page.copy(chatTitleText = "Other chat"), true))
        assertTrue(flow.releaseOwnership("diagnostic lease test"))
        assertEquals("TASK_LEASE_NOT_HELD", method.invoke(runtime, port.page, true))
    }

    @Test
    fun sendConfirmationOcrRejectedLogsPreciseBindingReasonAndPreservesSendGate() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = greetingDraftTestPort().apply { deferNextOcrRead = true }
        var confirmationCalls = 0
        val runtime = greetingRuntimeFixture(
            scheduler, port, logs, greetingDraft = { false },
            sendConfirmation = {
                confirmationCalls++
                com.freedom.features.aireply.shared.reply.SendConfirmationResult.WAITING
            },
            sendConfirmationPending = { true }
        )
        activateGreetingTestFlow(runtime)
        readGreetingTestMessages(runtime, port.page)
        assertEquals(1, port.ocrAsyncReadRequests)
        port.page = port.page.copy(chatTitleText = "Other chat")
        port.completeDeferredOcrRead()
        runUntil(scheduler, 30) { logs.any { it.contains("AI 发送确认[OCR_REJECTED]") } }
        assertTrue(logs.any {
            it.contains("AI 发送确认[OCR_REJECTED] reason=GREETING_CHAT_HEADER_MISMATCH")
        })
        assertEquals(0, confirmationCalls)
        assertEquals(0, port.greetingDetailCompletionCalls)
        assertEquals(0, port.navigateBackCalls)
    }

    @Test
    fun sendConfirmationOcrBatchDiagnosticsDistinguishWindowGenerationAndBatchKey() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = greetingDraftTestPort()
        val runtime = greetingRuntimeFixture(scheduler, port, logs, greetingDraft = { false })
        val method = AiReplyObservationRuntime::class.java.getDeclaredMethod(
            "sendConfirmationMessageBatchRejectionReason",
            ChatPageSnapshot::class.java, ChatMessageBatch::class.java, ChatPageSnapshot::class.java
        ).apply { isAccessible = true }
        val source = port.page
        val batch = port.readRecentMessages(source, 10)
        assertEquals("OCR_BATCH_WINDOW_MISMATCH",
            method.invoke(runtime, source, batch.copy(windowSessionKey = "different"), source))
        val changedInput = requireNotNull(source.inputFieldTarget).copy(
            window = requireNotNull(source.inputFieldTarget).window.copy(generation = 200L)
        )
        val changedPage = source.copy(inputFieldTarget = changedInput)
        assertEquals("WINDOW_IDENTITY_CHANGED",
            method.invoke(runtime, source, batch, changedPage))
    }

    fun greetingConfirmedSendArchivesFinalChatAndUsesOnlyGreetingSafeReturn() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = greetingDraftTestPort()
        var sendOutcome = com.freedom.features.aireply.shared.reply.SendConfirmationResult.NOT_PENDING
        var sendIdReads = 0
        var draftCalls = 0
        val runtime = greetingRuntimeFixture(
            scheduler = scheduler, port = port, logs = logs,
            greetingDraft = { draftCalls++; true },
            sendConfirmation = { sendOutcome },
            consumeSendId = { sendIdReads++; "confirmed-greeting-uuid" }
        )
        activateGreetingTestFlow(runtime)
        readGreetingTestMessages(runtime, port.page)
        runUntil(scheduler, 50) { draftCalls == 1 && port.persistedChatSamples == 1 }
        assertEquals(0, port.greetingDetailCompletionCalls)
        sendOutcome = com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED
        val confirmedBatch = requireNotNull(port.lastPersistedBatch)
        handleGreetingTestBatch(runtime, confirmedBatch, port.page)
        assertEquals(1, sendIdReads)
        assertEquals(2, port.persistedChatSamples)
        assertEquals(1, port.greetingDetailCompletionCalls)
        assertEquals(1, port.greetingDetailSuccessfulCompletions)
        assertEquals(0, port.navigateBackCalls) // Never use the private-message return.
        assertTrue(logs.any { it.contains("GREETING_SEND_CONFIRMED") })
        assertTrue(logs.any { it.contains("GREETING_RETURN_BACK_ACCEPTED") })
        assertEquals(1, port.greetingSendJournalWrites)
        // The completed transaction invalidates the source binding. Old callbacks cannot
        // archive a third time or initiate a second BACK.
        handleGreetingTestBatch(runtime, confirmedBatch, port.page)
        assertEquals(1, port.greetingDetailCompletionCalls)
        assertEquals(2, port.persistedChatSamples)
        assertEquals(1, sendIdReads)
    }

    @Test
    fun unmatchedGreetingDetailBackKeepsOnlyTheVerifiedBusinessReturnInItsOriginalTask() {
        for (scenario in listOf("VERIFIED_RETURN", "NO_RETURN_PROOF", "WRONG_ROUTE")) {
            val scheduler = SharedRuntimeTestScheduler()
            val logs = ArrayList<String>()
            val port = greetingDraftTestPort()
            var sendOutcome = com.freedom.features.aireply.shared.reply.SendConfirmationResult.NOT_PENDING
            var draftCalls = 0
            val runtime = greetingRuntimeFixture(
                scheduler = scheduler, port = port, logs = logs,
                greetingDraft = { draftCalls++; true },
                sendConfirmation = { sendOutcome },
                consumeSendId = { "confirmed-greeting-return" }
            )
            val flow = activateGreetingTestFlow(runtime)
            val source = port.page
            readGreetingTestMessages(runtime, source)
            runUntil(scheduler, 50) { draftCalls == 1 && port.persistedChatSamples == 1 }

            // The real send-confirmation path persists the fact and submits the existing BACK.
            sendOutcome = com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED
            handleGreetingTestBatch(runtime, requireNotNull(port.lastPersistedBatch), source)
            assertEquals(1, port.greetingSendJournalWrites)
            assertEquals(1, port.greetingDetailSuccessfulCompletions)
            assertTrue(logs.any { it.contains("GREETING_RETURN_BACK_ACCEPTED") })

            // Match the device trace: the last observed page is the source chat, and
            // global BACK does not have a matching generic navigation receipt.
            pageObservationOwner(runtime).lastPageInspection = source
            port.greetingDetailReturnProof = scenario != "NO_RETURN_PROOF"
            port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.NAVIGATING
            val listActivity = "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity"
            port.page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = if (scenario == "WRONG_ROUTE") "OtherActivity" else listActivity,
                pageKind = ChatPageKind.NON_CHAT,
                scannedNodeCount = 20,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = false,
                messageListTarget = null,
                inputFieldTarget = null
            )
            port.receivedGreetingsCheckpointFingerprint =
                if (scenario == "WRONG_ROUTE") null else "verified-greeting-list-window"
            val stepsBefore = port.receivedGreetingsIdleSteps
            runtime.onUnmatchedNavigationObserved(port.page.activityClass)
            scheduler.runNextWithDelay(0L)

            if (scenario == "VERIFIED_RETURN") {
                assertTrue(logs.any { it.contains("收到招呼业务导航[DETAIL_RETURN_PENDING]") })
                assertFalse(logs.any { it.contains("PAUSED_CHECKPOINT_SAVED") })
                assertFalse(runtime.isReceivedGreetingsRecoveryPending())
                assertTrue(flow.ownsTask())
                // Only the adapter's existing return-confirmation step is advanced.
                assertEquals(stepsBefore + 1, port.receivedGreetingsIdleSteps)
            } else {
                assertFalse(logs.any { it.contains("收到招呼业务导航[DETAIL_RETURN_PENDING]") })
                assertTrue(logs.any {
                    it.contains("统一恢复[PAUSED_CHECKPOINT_SAVED]") && it.contains("PAGE_ROUTE_CHANGED")
                })
                assertTrue(runtime.isReceivedGreetingsRecoveryPending())
                assertEquals(stepsBefore, port.receivedGreetingsIdleSteps)
            }
            assertEquals(1, draftCalls)
            assertEquals(1, port.greetingSendJournalWrites)
            assertEquals(1, port.greetingDetailCompletionCalls)
        }
    }

    @Test
    fun greetingSendWaitingUnknownAndAbsentIdNeverMarkRowProcessed() {
        for (scenario in listOf("WAITING", "UNKNOWN", "NO_ID")) {
            val scheduler = SharedRuntimeTestScheduler()
            val logs = ArrayList<String>()
            val port = greetingDraftTestPort()
            val result = if (scenario == "WAITING") {
                com.freedom.features.aireply.shared.reply.SendConfirmationResult.WAITING
            } else if (scenario == "UNKNOWN") {
                com.freedom.features.aireply.shared.reply.SendConfirmationResult.UNKNOWN
            } else {
                com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED
            }
            var sendReceiptReads = 0
            val runtime = greetingRuntimeFixture(
                scheduler = scheduler, port = port, logs = logs,
                greetingDraft = { true },
                sendConfirmation = { result },
                consumeSendId = {
                    sendReceiptReads++
                    if (scenario == "NO_ID") null else "safe-confirm-id"
                }
            )
            activateGreetingTestFlow(runtime)
            readGreetingTestMessages(runtime, port.page)
            // The mock returns the selected state at the first read; even a "confirmed"
            // result without a stable ID cannot authorize a return or a processed row.
            assertEquals("scenario=$scenario", 0, port.greetingDetailCompletionCalls)
            assertEquals("scenario=$scenario", 0, port.greetingDetailSuccessfulCompletions)
            assertEquals("scenario=$scenario", 0, port.navigateBackCalls)
            assertEquals("scenario=$scenario", if (scenario == "NO_ID") 1 else 0, sendReceiptReads)
            assertTrue("scenario=$scenario logs=$logs", logs.any {
                it.contains("GREETING_SEND_UNKNOWN") || it.contains("CONFIRMATION_ID_MISSING") ||
                    scenario == "WAITING"
            })
        }
    }

    @Test
    fun greetingConfirmedSendRetainsProofWhenSafeReturnRejectedAndNeverResends() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = greetingDraftTestPort().apply { greetingDetailReturnAccepted = false }
        var sendOutcome = com.freedom.features.aireply.shared.reply.SendConfirmationResult.NOT_PENDING
        var sendIdReads = 0
        val runtime = greetingRuntimeFixture(
            scheduler = scheduler, port = port, logs = logs,
            greetingDraft = { true },
            sendConfirmation = { sendOutcome },
            consumeSendId = { sendIdReads++; "confirmed-id" }
        )
        activateGreetingTestFlow(runtime)
        readGreetingTestMessages(runtime, port.page)
        runUntil(scheduler, 50) { port.persistedChatSamples == 1 }
        sendOutcome = com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED
        val confirmedBatch = requireNotNull(port.lastPersistedBatch)
        handleGreetingTestBatch(runtime, confirmedBatch, port.page)
        assertEquals(1, port.greetingDetailCompletionCalls)
        assertEquals(0, port.greetingDetailSuccessfulCompletions)
        assertEquals(2, port.persistedChatSamples)
        port.greetingDetailReturnAccepted = true
        handleGreetingTestBatch(runtime, confirmedBatch, port.page)
        assertEquals(2, port.greetingDetailCompletionCalls)
        assertEquals(1, port.greetingDetailSuccessfulCompletions)
        assertEquals(2, port.persistedChatSamples) // Reuse archived final sample.
        assertEquals(1, sendIdReads) // Never consume a second send proof.
        assertTrue(logs.any { it.contains("GREETING_SEND_RETURN_BLOCKED reason=SAFE_BACK_NOT_CONFIRMED") })
    }

    @Test
    fun greetingCannotRequestBackUntilConfirmedSendIsDurablyRecorded() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = greetingDraftTestPort().apply { greetingSendJournalAccepted = false }
        var outcome = com.freedom.features.aireply.shared.reply.SendConfirmationResult.NOT_PENDING
        var consumed = 0
        val runtime = greetingRuntimeFixture(
            scheduler, port, logs, greetingDraft = { true },
            sendConfirmation = { outcome },
            consumeSendId = { consumed++; "confirmed-send-id" }
        )
        activateGreetingTestFlow(runtime)
        readGreetingTestMessages(runtime, port.page)
        runUntil(scheduler, 50) { port.persistedChatSamples == 1 }
        outcome = com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED
        val batch = requireNotNull(port.lastPersistedBatch)
        handleGreetingTestBatch(runtime, batch, port.page)
        assertEquals(0, port.greetingDetailCompletionCalls)
        assertEquals(1, port.persistedChatSamples)
        assertTrue(logs.any { it.contains("SEND_FACT_NOT_PERSISTED") })
        port.greetingSendJournalAccepted = true
        handleGreetingTestBatch(runtime, batch, port.page)
        assertEquals(1, port.greetingDetailCompletionCalls)
        assertEquals(2, port.persistedChatSamples)
        assertEquals(1, consumed)
        assertEquals(2, port.greetingSendJournalWrites)
    }


    /** Reads the established binding, not a newly invented task lease or conversation. */
    private fun greetingModelFailureEvent(
        runtime: AiReplyObservationRuntime, attempts: Int = 2
    ): com.freedom.features.aireply.shared.reply.AiReplyPreSendModelFailure {
        val flow = AiReplyObservationRuntime::class.java.getDeclaredField("receivedGreetingsTaskFlow")
            .apply { isAccessible = true }.get(runtime) as ReceivedGreetingsTaskFlowController
        val binding = flow.greetingChatBinding ?: error("Greeting binding was not established")
        return com.freedom.features.aireply.shared.reply.AiReplyPreSendModelFailure(
            requestId = "greeting-model-test-request-${attempts}",
            requestKey = "greeting-model-test-request-key",
            conversationKey = binding.chatTitleKey,
            windowSessionKey = binding.windowSessionKey,
            visitToken = binding.visitToken,
            taskLease = binding.taskLease,
            reasonCode = "MODEL_DECISION_MODEL_CALL_FAILED",
            attempts = attempts,
            retryDelayMs = 30_000L,
            readyToDefer = attempts >= 2
        )
    }

    @Test fun greetingTechnicalModelFailureRetriesThenDefersWithoutMarkingSendSuccess() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = greetingDraftTestPort()
        var deferredCallbacks = 0
        val runtime = greetingRuntimeFixture(
            scheduler, port, logs, greetingDraft = { true },
            preSendModelFailureVerifier = { _, _ -> true },
            modelFailureDeferred = { deferredCallbacks++ }
        )
        activateGreetingTestFlow(runtime)
        readGreetingTestMessages(runtime, port.page)
        runUntil(scheduler, 80) { logs.any { it.contains("GREETING_SEND_PENDING") } }
        runtime.onPreSendModelFailure(greetingModelFailureEvent(runtime, attempts = 1))
        runUntil(scheduler, 80) { logs.any { it.contains("GREETING_MODEL_FAILURE_RETRY_ADMITTED") } }
        assertEquals(0, port.greetingModelFailureDeferralCalls)
        assertEquals(0, deferredCallbacks)
        runtime.onPreSendModelFailure(greetingModelFailureEvent(runtime, attempts = 2))
        runUntil(scheduler, 80) { port.greetingModelFailureDeferralCalls == 1 }
        assertEquals(1, deferredCallbacks)
        assertEquals(0, port.greetingDetailSuccessfulCompletions)
        assertEquals(0, port.greetingSendJournalWrites)
        assertTrue(logs.any { it.contains("GREETING_REPLY_DEFERRED") })
        assertFalse(logs.any { it.contains("GREETING_SEND_CONFIRMED") })
    }

    @Test fun greetingFailedDraftNeverReturnsWhenComposerOrSafeBackIsNotVerified() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = greetingDraftTestPort().apply { greetingModelFailureDeferralAccepted = false }
        var composerSafe = false
        val runtime = greetingRuntimeFixture(
            scheduler, port, logs, greetingDraft = { true },
            preSendModelFailureVerifier = { _, _ -> composerSafe }
        )
        activateGreetingTestFlow(runtime)
        readGreetingTestMessages(runtime, port.page)
        runUntil(scheduler, 80) { logs.any { it.contains("GREETING_SEND_PENDING") } }
        runtime.onPreSendModelFailure(greetingModelFailureEvent(runtime))
        runUntil(scheduler, 80) { logs.any { it.contains("GREETING_MODEL_FAILURE_VERIFY_WAIT") } }
        assertEquals(0, port.greetingModelFailureDeferralCalls)
        composerSafe = true
        runUntil(scheduler, 80) { port.greetingModelFailureDeferralCalls == 1 }
        assertEquals(0, port.greetingDetailSuccessfulCompletions)
        assertEquals(0, port.greetingSendJournalWrites)
        assertTrue(logs.any { it.contains("GREETING_MODEL_FAILURE_DEFER_WAIT") })
        port.greetingModelFailureDeferralAccepted = true
        runUntil(scheduler, 80) { logs.any { it.contains("GREETING_REPLY_DEFERRED") } }
        assertEquals(2, port.greetingModelFailureDeferralCalls)
    }

    @Test fun staleGreetingModelFailureCallbackCannotDeferAfterTaskRelease() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = greetingDraftTestPort()
        val runtime = greetingRuntimeFixture(
            scheduler, port, logs, greetingDraft = { true },
            preSendModelFailureVerifier = { _, _ -> true }
        )
        val flow = activateGreetingTestFlow(runtime)
        readGreetingTestMessages(runtime, port.page)
        runUntil(scheduler, 80) { logs.any { it.contains("GREETING_SEND_PENDING") } }
        runtime.onPreSendModelFailure(greetingModelFailureEvent(runtime))
        assertTrue(flow.releaseOwnership("model callback ownership revoked"))
        runUntil(scheduler, 80) { logs.any { it.contains("GREETING_MODEL_FAILURE_STALE_IGNORED") } }
        assertEquals(0, port.greetingModelFailureDeferralCalls)
    }


    @Test fun greetingUnknownSendBlocksConcurrentModelFailureDeferralEvenWithValidComposer() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = greetingDraftTestPort()
        var pendingUnconfirmedSend = true
        val runtime = greetingRuntimeFixture(
            scheduler, port, logs,
            greetingDraft = { true },
            sendConfirmation = { com.freedom.features.aireply.shared.reply.SendConfirmationResult.UNKNOWN },
            sendConfirmationPending = { pendingUnconfirmedSend },
            preSendModelFailureVerifier = { _, _ -> true }
        )
        activateGreetingTestFlow(runtime)
        readGreetingTestMessages(runtime, port.page)
        runUntil(scheduler, 80) { logs.any { it.contains("GREETING_SEND_UNKNOWN") } }
        runtime.onPreSendModelFailure(greetingModelFailureEvent(runtime))
        runUntil(scheduler, 80) { logs.any { it.contains("GREETING_MODEL_FAILURE_VERIFY_WAIT") } }
        assertEquals(0, port.greetingModelFailureDeferralCalls)
        assertEquals(0, port.greetingDetailCompletionCalls)
        assertEquals(0, port.greetingSendJournalWrites)
        assertTrue(logs.any { it.contains("GREETING_SEND_UNKNOWN") })
        pendingUnconfirmedSend = true
        // The recovery loop may observe indefinitely but cannot treat UNKNOWN as unsent.
        repeat(3) { scheduler.runNext() }
        assertEquals(0, port.greetingModelFailureDeferralCalls)
        assertEquals(0, port.greetingDetailCompletionCalls)
    }

    @Test fun modelFailureRecoveryScheduledBeforeLeaseReleaseCannotNavigateAfterRevocation() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = greetingDraftTestPort()
        val runtime = greetingRuntimeFixture(
            scheduler, port, logs, greetingDraft = { true },
            preSendModelFailureVerifier = { _, _ -> true }
        )
        val flow = activateGreetingTestFlow(runtime)
        readGreetingTestMessages(runtime, port.page)
        runUntil(scheduler, 80) { logs.any { it.contains("GREETING_SEND_PENDING") } }
        runtime.onPreSendModelFailure(greetingModelFailureEvent(runtime, attempts = 1))
        runUntil(scheduler, 80) { logs.any { it.contains("GREETING_MODEL_FAILURE_RECORDED") } }
        assertTrue(flow.releaseOwnership("revoked during backoff"))
        runUntil(scheduler, 80) { logs.any { it.contains("GREETING_MODEL_FAILURE_STALE_IGNORED") } }
        assertEquals(0, port.greetingModelFailureDeferralCalls)
        assertEquals(0, port.greetingDetailSuccessfulCompletions)
        assertEquals(0, port.greetingSendJournalWrites)
        assertFalse(logs.any { it.contains("GREETING_MODEL_FAILURE_RETRY_ADMITTED") })
    }

    @Test fun staleGreetingVisitFailureCannotDeferOrSuppressExistingSendReceipt() {
        val scheduler = SharedRuntimeTestScheduler()
        val logs = ArrayList<String>()
        val port = greetingDraftTestPort()
        var confirmation = com.freedom.features.aireply.shared.reply.SendConfirmationResult.NOT_PENDING
        val runtime = greetingRuntimeFixture(
            scheduler, port, logs, greetingDraft = { true },
            sendConfirmation = { confirmation }, consumeSendId = { "confirmed-once" },
            preSendModelFailureVerifier = { _, _ -> true }
        )
        activateGreetingTestFlow(runtime)
        readGreetingTestMessages(runtime, port.page)
        runUntil(scheduler, 80) { logs.any { it.contains("GREETING_SEND_PENDING") } }
        val oldVisit = greetingModelFailureEvent(runtime).copy(visitToken = "stale-visit")
        runtime.onPreSendModelFailure(oldVisit)
        runUntil(scheduler, 80) { logs.any { it.contains("GREETING_MODEL_FAILURE_STALE_IGNORED") } }
        assertEquals(0, port.greetingModelFailureDeferralCalls)
        confirmation = com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED
        val batch = requireNotNull(port.lastPersistedBatch)
        handleGreetingTestBatch(runtime, batch, port.page)
        assertEquals(1, port.greetingSendJournalWrites)
        assertEquals(1, port.greetingDetailSuccessfulCompletions)
        assertEquals(0, port.greetingModelFailureDeferralCalls)
        assertTrue(logs.any { it.contains("GREETING_SEND_CONFIRMED") })
    }

    private fun greetingDraftTestPort(): FakeChatPort {
        val identity = ContactRowIdentity(
            snapshotId = "greeting-profile-proof", temporaryUserId = "greeting-row",
            contactId = "verified-platform-contact", confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
        )
        return FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.DETAIL_READY
            receivedGreetingsContactIdentity = identity
            receivedGreetingsRowKeyHash = "hashed-original-row"
            receivedGreetingsDisplayName = "Sample Contact"
            simulateStructureThenOcr = true
            ocrDebugTextByRowIndex = mapOf(1 to "hello greeting")
            page = chatDetailSnapshot()
        }
    }

    private fun greetingRuntimeFixture(
        scheduler: SharedRuntimeTestScheduler,
        port: FakeChatPort,
        logs: MutableList<String>,
        greetingDraft: (ChatMessageBatch) -> Boolean,
        sendConfirmation: () -> com.freedom.features.aireply.shared.reply.SendConfirmationResult = {
            com.freedom.features.aireply.shared.reply.SendConfirmationResult.NOT_PENDING
        },
        consumeSendId: () -> String? = { null },
        sendConfirmationPending: () -> Boolean = { false },
        preSendModelFailureVerifier: (
            com.freedom.features.aireply.shared.reply.AiReplyPreSendModelFailure, ChatPageSnapshot
        ) -> Boolean = { _, _ -> false },
        modelFailureDeferred: (com.freedom.features.aireply.shared.reply.AiReplyPreSendModelFailure) -> Unit = {}
    ): AiReplyObservationRuntime = AiReplyObservationRuntime(
        scheduler = scheduler,
        sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
        chatPagePort = port,
        chatMessagePort = port,
        chatSessionManagementPort = port,
        receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(
            port, null,
            onGreetingDraftConversationObserved = { batch, _, _, _, _ -> greetingDraft(batch) },
            verifyGreetingPreSendModelFailure = preSendModelFailureVerifier,
            onGreetingModelFailureDeferred = modelFailureDeferred,
            onRecoveredGreetingSendTransaction = { _, _, _ ->
                val result = sendConfirmation()
                com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome(
                    status = result,
                    finalSendConfirmationId = if (result == com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED) {
                        consumeSendId()
                    } else null
                )
            }
        ),
        gesturePolicy = NoOpGestureApi,
        targetPackage = { "com.immomo.momo" },
        isAiReplyActive = { true },
        onLog = logs::add,
        inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
        fullInspectionDebounceMs = 300L,
        regionRefreshDebounceMs = 500L,
        onSendTransaction = { _, _ ->
            val result = sendConfirmation()
            com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome(
                status = result,
                finalSendConfirmationId = if (result == com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED) {
                    consumeSendId()
                } else null
            )
        },
        isSendConfirmationPending = sendConfirmationPending,
    )

    private fun activateGreetingTestFlow(runtime: AiReplyObservationRuntime): ReceivedGreetingsTaskFlowController {
        AiReplyObservationRuntime::class.java.getDeclaredField("sessionRunStarted").apply {
            isAccessible = true
        }.setBoolean(runtime, true)
        val flow = AiReplyObservationRuntime::class.java.getDeclaredField("receivedGreetingsTaskFlow").apply {
            isAccessible = true
        }.get(runtime) as ReceivedGreetingsTaskFlowController
        assertTrue(flow.claimOwnership("greeting test active"))
        flow.markStarted()
        return flow
    }

    private fun ensureGreetingChatBindingForTest(
        runtime: AiReplyObservationRuntime,
        snapshot: ChatPageSnapshot,
        logs: MutableList<String>
    ): Boolean {
        val flow = AiReplyObservationRuntime::class.java.getDeclaredField("receivedGreetingsTaskFlow")
            .apply { isAccessible = true }.get(runtime) as ReceivedGreetingsTaskFlowController
        val context = AiReplyObservationRuntime::class.java.getDeclaredMethod("currentGreetingAdmissionContext")
            .apply { isAccessible = true }.invoke(runtime) as TaskAdmissionFacts
        val invalidate = AiReplyObservationRuntime::class.java.getDeclaredMethod(
            "invalidatePendingMessageRead", Boolean::class.javaPrimitiveType
        ).apply { isAccessible = true }
        // Exercise the current production read-admission contract in these idle-read fixtures.
        return flow.prepareRead(
            snapshot = snapshot,
            context = { context },
            conversationDraftPending = { false },
            hasSendReadObligation = { false },
            sendControlRecoveryPending = { false },
            invalidatePendingMessageRead = { invalidate.invoke(runtime, false); Unit },
            scheduleRecoveryRetry = { },
            onLog = logs::add
        )
    }

    private fun readGreetingTestMessages(runtime: AiReplyObservationRuntime, snapshot: ChatPageSnapshot) {
        AiReplyObservationRuntime::class.java.getDeclaredMethod(
            "readVisibleMessages", ChatPageSnapshot::class.java
        ).apply { isAccessible = true }.invoke(runtime, snapshot)
    }

    private fun handleGreetingTestBatch(
        runtime: AiReplyObservationRuntime, batch: ChatMessageBatch, snapshot: ChatPageSnapshot
    ) {
        AiReplyObservationRuntime::class.java.getDeclaredMethod(
            "handleMessageReadBatch", ChatMessageBatch::class.java, ChatPageSnapshot::class.java
        ).apply { isAccessible = true }.invoke(runtime, batch, snapshot)
    }

    @Test
    fun receivedGreetingsNavigationPhaseDefersStaleMainInboxSnapshots() {
        val scheduler = SharedRuntimeTestScheduler()
        val readCandidate = sessionCandidate(
            completeBoundaryEvidence = true,
            unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.READ
        )
        val ordinaryList = inboxWithSingleCandidateAtGenerationOne(readCandidate)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.NAVIGATING
            page = ordinaryList
        }
        val logs = ArrayList<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            chooseRandomInt = { minimum, _ -> minimum }
        )

        startPrivateRunFixture(runtime)
        markPrivateStartupReadyForDownstreamFixture(runtime)
        runUntil(scheduler, 40) { port.receivedGreetingsIdleSteps > 0 }
        assertTrue(logs.any { it.contains("AI Reply：切换收到的招呼自动回复任务") })
        val idleStepsAfterEntryTap = port.receivedGreetingsIdleSteps
        val ordinaryInboxSamplesBeforeTransition = port.sessionListSamples
        // The ordinary CHAT_LIST can remain visible while the adapter is still searching for
        // the received-greetings label. UNKNOWN must not strand the branch after one probe.
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.UNKNOWN
        runUntilLog(scheduler, logs, "页面状态已变化为 UNKNOWN")

        assertEquals(idleStepsAfterEntryTap + 1, port.receivedGreetingsIdleSteps)
        assertEquals(ordinaryInboxSamplesBeforeTransition, port.sessionListSamples)
        assertFalse(logs.any { it.contains("收到的招呼测试遍历暂停") })
        assertFalse(logs.any { it.contains("收到的招呼导航暂停") })
        assertTrue(scheduler.hasPendingDelay(750L))
    }

    /** Replay the runtime route decision, not the Android node/gesture implementation.
     * The fake port exposes the same fresh, phase-scoped adapter proof as production. */
    private fun observeEntryCardRoute(
        fixture: PreScrollPageRecoveryFixture,
        snapshot: ChatPageSnapshot,
        generation: Long
    ) {
        fixture.port.page = snapshot
        val observation = AiReplyPageObservationSemantics().classify(
            snapshot, null, "com.immomo.momo"
        ).copy(observationGeneration = generation)
        fixture.runtime.javaClass.getDeclaredMethod(
            "handleInspectionSnapshot", ObservationResult::class.java
        ).apply { isAccessible = true }.invoke(fixture.runtime, observation)
    }

    private fun entryCardHost(fixture: PreScrollPageRecoveryFixture): ChatPageSnapshot =
        fixture.listPage.copy(
            activityClass = "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity",
            pageKind = ChatPageKind.NON_CHAT, hasChatTab = false,
            chatListViewport = null, chatListCandidates = emptyList(), windowGeneration = 11L
        )

    private fun entryCardPage(fixture: PreScrollPageRecoveryFixture): ChatPageSnapshot =
        entryCardHost(fixture).copy(
            activityClass = "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiCardActivity",
            windowGeneration = 12L
        )

    private fun startEntryCardRoute(fixture: PreScrollPageRecoveryFixture) {
        cancelFixtureStartupObservation(fixture)
        fixture.port.receivedGreetingsWorkflowEnabled = true
        fixture.port.entryNavigationPending = true
        fixture.port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.NAVIGATING
        invokeSafeSessionBoundaryHandoff(fixture)
        observeEntryCardRoute(fixture, fixture.listPage, 10L)
        observeEntryCardRoute(fixture, entryCardHost(fixture), 11L)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
        assertFalse(fixture.runtime.isReceivedGreetingsRecoveryPending())
    }

    @Test
    fun l10bHostThenVerifiedEntryCardKeepsOriginalNavigationAndEntersListOnce() {
        val fixture = preScrollPageRecoveryFixture()
        startEntryCardRoute(fixture)
        val port = fixture.port
        val lease = fixture.ownership.currentLease()
        val steps = port.receivedGreetingsIdleSteps
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.PROFILE_CARD
        port.entryCardNavigationEvidence = "card-window-12"
        fixture.runtime.onUnmatchedNavigationObserved(entryCardPage(fixture).activityClass)
        observeEntryCardRoute(fixture, entryCardPage(fixture), 12L)
        assertTrue(fixture.logs.any { it.contains("ENTRY_CARD_VERIFIED") })
        assertFalse(fixture.runtime.isReceivedGreetingsRecoveryPending())
        assertEquals(steps + 1, port.receivedGreetingsIdleSteps)
        assertEquals(lease, fixture.ownership.currentLease())
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)

        port.entryCardNavigationEvidence = null
        port.entryNavigationPending = false
        port.receivedGreetingsCheckpointFingerprint = "actual-list-window-13"
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
        observeEntryCardRoute(fixture, entryCardHost(fixture).copy(windowGeneration = 13L), 13L)
        assertEquals(steps + 2, port.receivedGreetingsIdleSteps)
        assertEquals(1, port.receivedGreetingsNavigationTaskStarts)
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
        assertFalse(fixture.runtime.isReceivedGreetingsRecoveryPending())
    }

    @Test
    fun l10bPendingCardEvidenceWaitsReadOnlyThenContinuesOriginalCardStep() {
        val fixture = preScrollPageRecoveryFixture()
        startEntryCardRoute(fixture)
        val port = fixture.port
        val steps = port.receivedGreetingsIdleSteps
        port.receivedGreetingsNavigationEvidencePending = true
        fixture.runtime.onUnmatchedNavigationObserved(entryCardPage(fixture).activityClass)
        observeEntryCardRoute(fixture, entryCardPage(fixture), 12L)
        assertTrue(fixture.logs.any { it.contains("TRANSITION_EVIDENCE_WAIT") })
        assertEquals(steps, port.receivedGreetingsIdleSteps)
        assertFalse(fixture.runtime.isReceivedGreetingsRecoveryPending())

        port.receivedGreetingsNavigationEvidencePending = false
        port.entryCardNavigationEvidence = "card-window-12"
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.PROFILE_CARD
        observeEntryCardRoute(fixture, entryCardPage(fixture), 13L)
        assertEquals(steps + 1, port.receivedGreetingsIdleSteps)
        assertFalse(fixture.runtime.isReceivedGreetingsRecoveryPending())
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
    }

    private fun entryCardCheckpointRepository(): MomoSayHiTraversalCheckpointRepository {
        val saved = MomoSayHiTraversalCheckpointRecord(
            processedRowKeys = setOf("retained-row"),
            processedContactIdHashes = setOf("retained-contact"),
            deferredRows = emptyMap(),
            deferredReturnToTopActive = false,
            deferredReplayStarted = false
        )
        return object : MomoSayHiTraversalCheckpointRepository {
            override fun load(nowEpochMs: Long): MomoSayHiTraversalCheckpointRecord = saved
            override fun save(checkpoint: MomoSayHiTraversalCheckpointRecord) = Unit
            override fun clear() = error("card recovery must not clear existing list checkpoint")
        }
    }

    @Test
    fun l10bPendingRecoveryRequiresTwoSameCardSamplesThenResumesCardNotList() {
        val fixture = preScrollPageRecoveryFixture(greetingCheckpointRepository = entryCardCheckpointRepository())
        startEntryCardRoute(fixture)
        val port = fixture.port
        val steps = port.receivedGreetingsIdleSteps
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.PROFILE_CARD
        val card = entryCardPage(fixture)
        fixture.runtime.onUnmatchedNavigationObserved(card.activityClass)
        observeEntryCardRoute(fixture, card, 12L)
        assertTrue(fixture.runtime.isReceivedGreetingsRecoveryPending())
        assertTrue(fixture.logs.any { it.contains("ROUTE_WAIT") })
        assertEquals(steps, port.receivedGreetingsIdleSteps)

        port.entryCardNavigationEvidence = "card-window-12"
        observeEntryCardRoute(fixture, card, 13L)
        assertTrue(fixture.logs.any { it.contains("ENTRY_CARD_VERIFYING") })
        assertTrue(fixture.runtime.isReceivedGreetingsRecoveryPending())
        assertEquals(steps, port.receivedGreetingsIdleSteps)

        val newCard = card.copy(windowGeneration = 14L)
        port.entryCardNavigationEvidence = "card-window-14"
        observeEntryCardRoute(fixture, newCard, 14L)
        assertTrue(fixture.runtime.isReceivedGreetingsRecoveryPending())
        assertEquals(steps, port.receivedGreetingsIdleSteps)
        observeEntryCardRoute(fixture, newCard, 15L)
        assertFalse(fixture.runtime.isReceivedGreetingsRecoveryPending())
        assertTrue(fixture.logs.any { it.contains("ENTRY_CARD_RESUMED") })
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", fixture.ownership.activeTaskId())
        assertEquals(steps, port.receivedGreetingsIdleSteps)
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)

        observeEntryCardRoute(fixture, newCard, 16L)
        assertEquals(steps + 1, port.receivedGreetingsIdleSteps)
        assertEquals(1, port.receivedGreetingsNavigationTaskStarts)
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
    }

    @Test
    fun l10bChangedCardAtResumeAckCannotAdvanceOrClearRecovery() {
        val fixture = preScrollPageRecoveryFixture(greetingCheckpointRepository = entryCardCheckpointRepository())
        startEntryCardRoute(fixture)
        val port = fixture.port
        val card = entryCardPage(fixture)
        val steps = port.receivedGreetingsIdleSteps
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.PROFILE_CARD
        observeEntryCardRoute(fixture, card, 12L)
        assertTrue(fixture.runtime.isReceivedGreetingsRecoveryPending())
        port.entryCardNavigationEvidence = "card-window-12"
        observeEntryCardRoute(fixture, card, 13L)
        var reads = 0
        port.entryCardNavigationEvidenceProvider = {
            if (++reads == 1) "card-window-12" else null
        }
        observeEntryCardRoute(fixture, card, 14L)
        assertTrue(fixture.runtime.isReceivedGreetingsRecoveryPending())
        assertTrue(fixture.logs.any { it.contains("ENTRY_CARD_RECHECK_WAIT") })
        assertEquals(steps, port.receivedGreetingsIdleSteps)
        assertEquals(0, port.receivedGreetingsCurrentListStartAttempts)
    }

    @Test
    fun receivedGreetingsProfileCardRetriesVerifiedListControlNavigation() {
        val scheduler = SharedRuntimeTestScheduler()
        val readCandidate = sessionCandidate(
            completeBoundaryEvidence = true,
            unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.READ
        )
        val ordinaryList = inboxWithSingleCandidateAtGenerationOne(readCandidate)
        val profileCard = ordinaryList.copy(
            activityClass = "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiCardActivity",
            pageKind = ChatPageKind.NON_CHAT,
            hasChatTab = false,
            chatListViewport = null,
            chatListCandidates = emptyList()
        )
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            page = ordinaryList
        }
        val logs = ArrayList<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            chooseRandomInt = { minimum, _ -> minimum }
        )

        startPrivateRunFixture(runtime)
        runUntil(scheduler, 40) { port.receivedGreetingsIdleSteps > 0 }
        assertTrue(logs.any { it.contains("AI Reply：切换收到的招呼自动回复任务") })
        port.page = profileCard
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.PROFILE_CARD
        runUntilLog(scheduler, logs, "等待 NewSayHiSessionListActivity")

        assertTrue(logs.any { it.contains("已识别资料卡") && it.contains("顶部‘列表’控件") })
        assertFalse(logs.any { it.contains("暂停：资料卡顶部‘列表’控件未能切换") })
        assertTrue(scheduler.hasPendingDelay(1_300L))
    }

    @Test
    fun receivedGreetingsListTraversalCompletesAndRequestsReturn() {
        val scheduler = SharedRuntimeTestScheduler()
        val readCandidate = sessionCandidate(
            completeBoundaryEvidence = true,
            unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.READ
        )
        val ordinaryList = inboxWithSingleCandidateAtGenerationOne(readCandidate)
        val nonChat = ordinaryList.copy(
            activityClass = "com.immomo.momo.newsayhi.NewSayHiListActivity",
            pageKind = ChatPageKind.NON_CHAT,
            hasChatTab = false,
            chatListCandidates = emptyList()
        )
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            page = ordinaryList
            receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
            pageAfterReceivedGreetingsReturn = ordinaryList
        }
        val logs = ArrayList<String>()
        var active = true
        var draftPending = false
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { active },
            isConversationDraftPending = { draftPending },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            chooseRandomInt = { minimum, _ -> minimum }
        )

        startPrivateRunFixture(runtime)
        markPrivateStartupReadyForDownstreamFixture(runtime)
        runUntil(scheduler, 40) { port.receivedGreetingsIdleSteps > 0 }
        assertTrue(logs.any { it.contains("AI Reply：切换收到的招呼自动回复任务") })
        port.page = nonChat
        runtime.schedule(event(AccessibilityEventType.WINDOW_CONTENT_CHANGED))
        scheduler.runNextWithDelay(300L)
        assertTrue(logs.any { it.contains("依次采集头像身份、绑定聊天、读取本次消息；回复完成需独立发送确认") })
        assertTrue(scheduler.hasPendingDelay(1_300L))

        // Deferred safe evidence yields without declaring traversal complete.
        port.greetingAwaitingSafeTargetEvidenceOnly = true
        port.receivedGreetingsBackDeferred = true
        scheduler.runNextWithDelay(1_300L)
        assertTrue(logs.any { it.contains("GREETING_DEFERRED_EVIDENCE_ONLY") })
        assertEquals(ReceivedGreetingsTraversalStatus.SCANNING, port.receivedGreetingsTraversalStatusValue)
        assertFalse(scheduler.hasPendingDelay(30_000L))
        port.greetingAwaitingSafeTargetEvidenceOnly = false
        runUntilLog(scheduler, logs, "result=GESTURE_IN_FLIGHT")
        assertEquals(0, port.receivedGreetingsPriorityReturns)
        assertEquals(0, port.receivedGreetingsConfirmedReturns)
        assertEquals(nonChat, port.page)

        port.receivedGreetingsBackDeferred = false
        runUntil(scheduler, 40) { port.receivedGreetingsPriorityReturns > 0 }
        assertTrue(logs.any { it.contains("收到的招呼任务[BACK_SUBMITTED]") })
        assertEquals(1, port.receivedGreetingsPriorityReturns)
        assertTrue(port.receivedGreetingsBackAttempts >= 2)
        assertEquals(0, port.receivedGreetingsConfirmedReturns)
        assertEquals(ordinaryList, port.page)
        assertTrue(logs.any { it.contains("返回步骤已受理") })
        assertFalse(logs.any { it.contains("模拟回复人数") })

        port.provideMessageTabPositionEvidence = true
        runUntilLog(scheduler, logs, "跨任务交接[INBOX_VERIFYING]")
        assertEquals(0, port.receivedGreetingsConfirmedReturns)
        assertEquals(1, port.receivedGreetingsPriorityReturns)
        runUntilLog(scheduler, logs, "跨任务交接[PRIVATE_LEASE_TRANSFERRED]")
        assertEquals(1, port.receivedGreetingsConfirmedReturns)
        assertEquals(1, port.receivedGreetingsPriorityReturns)
        assertTrue(port.lastGreetingsReturnPreservedTraversal)
        assertTrue(logs.any { it.contains("greetings=DEFERRED_WORK") })
        assertTrue(logs.any { it.contains("AI Reply 低频待机") })

        // No user event and no unread are required for the second round.
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
        draftPending = true
        repeat(4) {
            if (logs.none { it.contains("自主轮询[ROUND_DUE]") }) {
                scheduler.runNextWithDelay(60_000L)
            }
        }
        assertTrue(logs.any { it.contains("自主轮询[ROUND_DUE]") })
        runUntilLog(scheduler, logs, "reason=DRAFT_PENDING")
        assertEquals(1, port.receivedGreetingsNavigationTaskStarts)
        assertFalse(logs.any { it.contains("自主轮询[ROUND_STARTED]") })
        draftPending = false
        // No new page event: the read-only retry must resume the due round.
        runUntilLog(scheduler, logs, "自主轮询[ROUND_VERIFYING]")
        assertEquals(1, port.receivedGreetingsNavigationTaskStarts)
        runUntilLog(scheduler, logs, "自主轮询[ROUND_STARTED]")
        repeat(100) {
            if (port.receivedGreetingsNavigationTaskStarts < 2) scheduler.runNextShortestDelay()
        }
        assertEquals(2, port.receivedGreetingsNavigationTaskStarts)
        assertEquals(1, port.receivedGreetingsPriorityReturns)

        // Complete a second full pair, rather than merely entering its greeting task.
        port.page = nonChat
        port.receivedGreetingsTraversalStatusValue = ReceivedGreetingsTraversalStatus.COMPLETE
        repeat(100) {
            if (port.receivedGreetingsConfirmedReturns < 2) scheduler.runNextShortestDelay()
        }
        assertEquals(2, port.receivedGreetingsConfirmedReturns)
        assertEquals(2, port.receivedGreetingsPriorityReturns)
        assertEquals(2, port.receivedGreetingsNavigationTaskStarts)
        assertEquals(2, logs.count { it.contains("跨任务交接[PRIVATE_LEASE_TRANSFERRED]") })

        // Stopping with a pending next-round timer must not start a third round.
        assertTrue(scheduler.hasPendingDelay(60_000L))
        active = false
        runtime.reset("P5 explicit stop")
        repeat(20) {
            if (scheduler.pendingCount() > 0) scheduler.runNextShortestDelay()
        }
        assertEquals(2, port.receivedGreetingsNavigationTaskStarts)
        assertEquals(2, port.receivedGreetingsPriorityReturns)
        assertEquals(1, logs.count { it.contains("自主轮询[ROUND_STARTED]") })
    }

    @Test
    fun unknownUnreadRowsPauseInsteadOfBeingReportedAsNoUnread() {
        val scheduler = SharedRuntimeTestScheduler()
        val unknownCandidate = sessionCandidate(
            unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.UNKNOWN,
            completeBoundaryEvidence = true
        )
        val listPage = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(unknownCandidate),
            windowGeneration = 1L
        )
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            receivedGreetingsWorkflowEnabled = true
            page = listPage
        }
        val logs = ArrayList<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    listener.onResult(
                        GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED)
                    )
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            chooseRandomInt = { minimum, _ -> minimum }
        )

        startPrivateRunFixture(runtime)
        runUntilLog(scheduler, logs, "AI Reply 启动准入[UNREAD_STATE_UNKNOWN]")

        assertTrue(logs.any { it.contains("AI Reply 启动准入[UNREAD_STATE_UNKNOWN]") && it.contains("当前已确认列表视口") })
        assertEquals(0, port.receivedGreetingsIdleSteps)
        assertFalse(scheduler.hasPendingDelay(1_200L))
        assertFalse(scheduler.hasPendingDelay(30_000L))
    }

    @Test
    fun normalUnreadCandidateRemainsInBottomToTopOrdinaryTraversal() {
        val scheduler = SharedRuntimeTestScheduler()
        val unreadCandidate = sessionCandidate(
            unreadStatus = com.freedom.features.aireply.ports.ChatUnreadStatus.UNREAD,
            completeBoundaryEvidence = true
        )
        val listPage = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(unreadCandidate),
            windowGeneration = 1L,
        )
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            page = listPage
            resolveTapBoundsFromCandidate = true
        }
        val actions = ArrayList<GestureKind>()
        val logs = ArrayList<String>()
        val executor = object : TestGestureApi {
            override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                actions += command.kind
                listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                return GestureSubmission.ACCEPTED
            }
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = executor,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            chooseRandomInt = { minimum, _ -> minimum }
        )

        startPrivateRunFixture(runtime)
        runUntil(scheduler, 40) { actions.any { it == GestureKind.TAP } }
        assertTrue(logs.any { it.contains("AI 会话管理：已提交会话行点击") })

        assertTrue(logs.any { it.contains("AI Reply 启动准入[UNREAD_LOCKING]") })
        assertEquals(listOf(GestureKind.TAP), actions.filter { it == GestureKind.TAP })
        assertTrue(actions.first() == GestureKind.SWIPE)
        assertTrue(logs.any { it.contains("本轮未读边界已确认，候选仍可补充；进入从底部向顶部的处理阶段") })
        assertTrue(logs.none { it.contains("安全上限=1000") })
    }

    @Test
    fun unsafeSessionTapBoundsDoNotConsumeAttemptAndCanBeRetriedWithFreshSnapshot() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val listPage = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(candidate),
            windowGeneration = 1L,
        )
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            page = listPage
            resolvedTapBoundsSequence = listOf(null, candidate.rowBounds)
            resolveTapBoundsFromCandidate = true
        }
        val logs = ArrayList<String>()
        val submittedTaps = ArrayList<GestureIntentRequest>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    if (command.kind == GestureKind.TAP) submittedTaps += command
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            chooseRandomInt = { minimum, _ -> minimum }
        )

        startPrivateRunFixture(runtime)
        runUntil(scheduler, 40) { submittedTaps.isNotEmpty() }
        assertEquals(1, submittedTaps.size)
        assertTrue(logs.any { it.contains("AI 会话管理：已提交会话行点击") })

        assertEquals(2, port.sessionTapResolutions)
        assertTrue(logs.any { it.contains("点击未派发、不消耗会话尝试次数") })
        assertTrue(logs.any { it.contains("已提交会话行点击") })
    }

    @Test
    fun aiSessionManagerDoesNotBackOutOfChangedWindowAfterHeaderMismatch() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val listPage = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(candidate),
            windowGeneration = 1L,
        )
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            page = listPage
        }
        val executor = object : TestGestureApi {
            override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                if (command.kind == GestureKind.TAP) {
                    port.page = chatDetailSnapshot(windowGeneration = 1L).copy(chatTitleText = "与Wrong Contact对话")
                }
                listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                return GestureSubmission.ACCEPTED
            }
        }
        val logs = ArrayList<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = executor,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        runUntilLog(scheduler, logs, "AI Reply 启动准入[UNREAD_LOCKING]")
        runUntil(scheduler, 40) { port.headerValidationDiagnostics > 0 }
        assertTrue(logs.any { it.contains("聊天页顶部名称校验未通过") })
        port.page = chatDetailSnapshot(windowGeneration = 2L).copy(chatTitleText = "与Another Window对话")
        runUntil(scheduler, 8) { logs.any { it.contains("返回前复核失败；不执行全局返回") } }

        assertEquals(0, port.navigateBackCalls)
        assertEquals(0, port.messageReads)
        assertEquals(1, port.sessionTapResolutions)
        assertTrue(logs.any { it.contains("返回前复核失败；不执行全局返回") })
    }

    @Test
    fun aiSessionManagerPersistsHeaderDiagnosticWhenWindowEventBeatsDelayedVerification() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val headerDiagnostic = ChatHeaderNodeDiagnostic(
            found = true,
            textLength = 16,
            contentDescriptionLength = 0,
            isVisibleToUser = true,
            left = 122,
            top = 70,
            right = 354,
            bottom = 120,
            boundsValid = true,
            parentFound = true,
            parentClassName = "android.widget.FrameLayout",
            parentViewId = "com.immomo.momo:id/chat_title_container",
            parentIsVisibleToUser = true,
            parentBoundsValid = true,
            readOutcome = "TEXT_READ"
        )
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(candidate),
                windowGeneration = 1L,
            )
        }
        val logs = ArrayList<String>()
        val executor = object : TestGestureApi {
            override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                if (command.kind == GestureKind.TAP) {
                    port.page = chatDetailSnapshot().copy(
                        chatTitleText = "与Different Contact对话",
                        chatHeaderDiagnostic = headerDiagnostic
                    )
                }
                listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                return GestureSubmission.ACCEPTED
            }
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = executor,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        runUntilLog(scheduler, logs, "AI Reply 启动准入[UNREAD_LOCKING]")
        runUntil(scheduler, 40) { port.sessionTapResolutions > 0 }
        scheduler.runNextWithDelay(0L) // Drain the accepted gesture's completion callback before the window event.
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED).copy(
            windowId = 1,
            pageGeneration = 1L
        ))
        scheduler.runNextWithDelay(300L) // Event-driven inspection preempts the 2.2s fallback.

        assertEquals(0, port.messageReads)
        assertEquals(1, port.headerValidationDiagnostics)
        assertEquals(headerDiagnostic, port.lastHeaderValidationDiagnostic)
        assertTrue(logs.any { it.contains("诊断入口=页面事件检查") })
        assertTrue(logs.any { it.contains("目标列表行=1") && it.contains("目标文本来源=NODE_TEXT") })
        assertTrue(logs.any { it.contains("标题节点找到=true") && it.contains("读取结果=TEXT_READ") })
        assertTrue(logs.none { it.contains("Different Contact") })
        assertEquals(1, scheduler.pendingCount())
        assertEquals(1_500L, scheduler.nextDelay()) // Only the verified-return task remains; no duplicate diagnostic.
    }

    @Test
    fun initialInspectionUsesConfiguredPageDebounce() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort()
        val runtime = runtime(scheduler, port)

        startPrivateRunFixture(runtime)

        assertEquals(1, scheduler.pendingCount())
        assertEquals(300L, scheduler.nextDelay())
        scheduler.runNext()
        assertEquals(1, port.fullInspections)
    }

    @Test
    fun knownChatDetailRoutineChangeRefreshesOnlyKnownRegions() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply { page = chatDetailSnapshot() }
        val runtime = runtime(scheduler, port)
        startPrivateRunFixture(runtime)
        scheduler.runNext()

        runtime.schedule(event(AccessibilityEventType.VIEW_TEXT_CHANGED))

        assertEquals(1, scheduler.pendingCount())
        assertEquals(500L, scheduler.nextDelay())
        scheduler.runNext()
        assertEquals(1, port.regionRefreshes)
        assertEquals(1, port.fullInspections)
    }

    @Test
    fun chatNavigationSignalSchedulesFullInspectionWhenPageIsNotKnown() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "MainActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 10,
                editableInputCount = 0,
                messageListCount = 1,
                sendActionCount = 0,
                messageRelatedViewIdCount = 1,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null
            )
        }
        val runtime = runtime(scheduler, port)
        runtime.schedule(event(AccessibilityEventType.VIEW_CLICKED, AccessibilityUiSignal.CHAT_NAVIGATION))

        assertEquals(300L, scheduler.nextDelay())
        scheduler.runNext()
        assertEquals(1, port.fullInspections)
    }

    @Test
    fun clickFromKnownChatListTriggersFullInspectionWithoutTextSignal() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "MainActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 10,
                editableInputCount = 0,
                messageListCount = 1,
                sendActionCount = 0,
                messageRelatedViewIdCount = 1,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null
            )
        }
        val runtime = runtime(scheduler, port)
        startPrivateRunFixture(runtime)
        scheduler.runNext()

        // A contact row may expose no chat-specific ViewId or visible text. 2.1
        // treated any click/selection from a known chat list as navigation evidence.
        runtime.schedule(event(AccessibilityEventType.VIEW_CLICKED))
        assertEquals(300L, scheduler.nextDelay())
        scheduler.runNext()
        assertEquals(2, port.fullInspections)
    }

    @Test
    fun structureDiagnosticsAreRedactedAndBounded() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            page = chatDetailSnapshot().copy(
                nodeTreeProbeVisitedNodeCount = 120,
                nodeTreeProbeTruncated = true,
                structureEvidence = (1..60).map { index ->
                    ChatPageNodeEvidence(
                        path = "0/$index",
                        className = if (index == 3) "android.widget.ImageView" else "android.widget.TextView",
                        viewId = if (index == 3) "com.immomo.momo:id/chat_avatar" else "com.immomo.momo:id/chat_row_$index",
                        left = 10,
                        top = index * 40,
                        right = 700,
                        bottom = index * 40 + 36,
                        childCount = 0,
                        isEditable = false,
                        isScrollable = false,
                        isClickable = false,
                        hasText = true,
                        insideListCandidate = true,
                        depth = 7,
                        parentPath = "0/1/2/3/4/5",
                        isVisibleToUser = true,
                        isListProbeRoot = index == 1,
                        isAlternateListProbe = index == 1,
                        isMessageRowCandidate = index == 2
                    )
                }
            )
        }
        val logs = ArrayList<String>()
        val runtime = runtime(scheduler, port, logs::add)

        startPrivateRunFixture(runtime)
        scheduler.runNext()

        val diagnostic = logs.first { it.contains("AI 模式页面结构识别") }
        val detailLogs = logs.filter { it.contains("AI 模式节点树明细[") }
        val allDetails = detailLogs.joinToString("\n")
        assertTrue(diagnostic.contains("节点树探针扫描=120"))
        assertTrue(diagnostic.contains("节点树探针截断=true"))
        assertTrue(detailLogs.size > 1)
        assertTrue(detailLogs.any { it.length > 700 })
        assertTrue(detailLogs.all { it.length <= 5_000 })
        assertTrue(allDetails.contains("com.immomo.momo:id/chat_row_1"))
        assertTrue(allDetails.contains("depth=7"))
        assertTrue(allDetails.contains("parent=0/1/2/3/4/5"))
        assertTrue(allDetails.contains("alternateListProbe"))
        assertTrue(allDetails.contains("messageRowCandidate"))
        assertTrue(allDetails.contains("visible=true"))
        assertTrue(allDetails.contains("imageLike"))
        assertEquals(60, Regex("path=").findAll(allDetails).count())
        assertFalse(allDetails.contains("SENSITIVE_BODY_SENTINEL"))
    }

    @Test
    fun invalidKnownPathsClearLocatorsAndQueueFullInspection() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            page = chatDetailSnapshot()
            regionResult = ChatRegionSnapshot(true, 0, 0, 0, 0, false)
        }
        val runtime = runtime(scheduler, port)
        startPrivateRunFixture(runtime)
        scheduler.runNext()
        runtime.schedule(eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.SELF_INJECTED))
        scheduler.runNext()

        // The failed region refresh must invalidate the cached locators before the
        // queued full-page inspection runs; a routine scroll event must not reuse them.
        assertEquals(1, port.fullInspections)
        assertEquals(1, port.regionRefreshes)
        assertEquals(300L, scheduler.nextDelay())
        runtime.schedule(eventWithOrigin(AccessibilityEventType.VIEW_SCROLLED, InputOrigin.SELF_INJECTED))
        assertEquals(1, scheduler.pendingCount())
        scheduler.runNext()
        assertEquals(2, port.fullInspections)
    }


    @Test
    fun selectedPackageMustBeSupportedByTheActiveSocialAdapter() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.other.social.app" },
            isAiReplyActive = { true },
            onLog = {},
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )

        startPrivateRunFixture(runtime)
        scheduler.runNext()

        assertEquals(0, port.fullInspections)
        assertEquals(0, port.messageReads)
    }

    @Test
    fun confirmedChatDetailReadsOnlyBoundedVisibleMessagesAndDeliversEphemeralBatch() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply { page = chatDetailSnapshot() }
        val observed = ArrayList<ChatMessageBatch>()
        val logs = ArrayList<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            onMessagesObserved = observed::add
        )

        startPrivateRunFixture(runtime)
        assertTrue("startup observation missing: " + runtime.pendingObservationDiagnostics(), scheduler.pendingCount() > 0)
        scheduler.runNext()

        assertEquals(1, port.messageReads)
        assertEquals(20, port.lastMessageLimit)
        assertEquals(1, observed.size)
        assertEquals("PRIVATE_CHAT_BODY_SENTINEL", observed.single().messages.single().content)
        assertTrue(logs.any { it.contains("最新对方文字消息=已识别") })
        assertTrue(logs.none { it.contains("PRIVATE_CHAT_BODY_SENTINEL") })
    }

    @Test
    fun asynchronousMessageReadRevalidatesActiveChatBeforeDeliveringOcrBatch() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = DeferredChatPort().apply { page = chatDetailSnapshot() }
        val observed = ArrayList<ChatMessageBatch>()
        val runtime = deferredMessageReadRuntime(scheduler, port, observed)

        startPrivateRunFixture(runtime)
        scheduler.runNext()
        assertTrue(observed.isEmpty())

        port.completeRead()
        assertEquals(1, scheduler.pendingCount())
        assertEquals(0L, scheduler.nextDelay())
        scheduler.runNext()

        assertEquals(1, observed.size)
        assertEquals("PRIVATE_CHAT_BODY_SENTINEL", observed.single().messages.single().content)
        assertEquals(2, port.fullInspections)
    }

    @Test
    fun asynchronousMessageReadWithoutCallbackTimesOutAndAllowsFreshRetry() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = DeferredChatPort().apply { page = chatDetailSnapshot() }
        val observed = ArrayList<ChatMessageBatch>()
        val logs = ArrayList<String>()
        val runtime = deferredMessageReadRuntime(scheduler, port, observed, logs::add)

        startPrivateRunFixture(runtime)
        scheduler.runNext()
        assertEquals(1, port.asyncReadRequests)
        assertTrue(scheduler.hasPendingDelay(65_000L))

        scheduler.runNextWithDelay(65_000L)
        assertTrue(logs.any { it.contains("消息读取超时") && it.contains("丢弃该读取代次") })
        assertTrue(scheduler.hasPendingDelay(120L))

        // The bounded retry obtains a fresh page snapshot and starts a new read generation.
        scheduler.runNextWithDelay(120L)
        assertEquals(2, port.asyncReadRequests)

        // A result from the timed-out generation must not reach observers.
        port.completeRead(index = 0)
        scheduler.runNextWithDelay(0L)
        assertTrue(observed.isEmpty())
        assertTrue(scheduler.hasPendingDelay(65_000L)) // The newer read's watchdog remains armed.
    }

    @Test
    fun asynchronousMessageReadResultIsDroppedAfterNavigatingAwayFromChat() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = DeferredChatPort().apply { page = chatDetailSnapshot() }
        val observed = ArrayList<ChatMessageBatch>()
        val runtime = deferredMessageReadRuntime(scheduler, port, observed)

        startPrivateRunFixture(runtime)
        scheduler.runNext()
        port.page = port.page.copy(
            pageKind = ChatPageKind.NON_CHAT,
            messageListTarget = null,
            inputFieldTarget = null
        )
        port.completeRead()
        scheduler.runNext()

        assertTrue(observed.isEmpty())
    }

    @Test
    fun asynchronousMessageReadResultIsDroppedWhenWindowGenerationChangesInSameActivity() {
        val scheduler = SharedRuntimeTestScheduler()
        val original = chatDetailSnapshot()
        val port = DeferredChatPort().apply {
            page = original
            ocrDebugTextByRowIndex = mapOf(1 to "STALE_OCR_SHOULD_NOT_BE_LOGGED")
        }
        val observed = ArrayList<ChatMessageBatch>()
        val logs = ArrayList<String>()
        val runtime = deferredMessageReadRuntime(scheduler, port, observed, logs::add)

        startPrivateRunFixture(runtime)
        scheduler.runNext()
        port.page = chatDetailSnapshot(windowGeneration = 2L)
        port.completeRead()
        scheduler.runNext()

        assertTrue(observed.isEmpty())
        assertTrue(logs.none { it.contains("STALE_OCR_SHOULD_NOT_BE_LOGGED") })
        assertEquals(2, port.fullInspections)
    }

    @Test
    fun windowTransitionInvalidatesInflightReadBeforeDebouncedPageInspection() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = DeferredChatPort().apply { page = chatDetailSnapshot() }
        val observed = ArrayList<ChatMessageBatch>()
        val runtime = deferredMessageReadRuntime(scheduler, port, observed)

        startPrivateRunFixture(runtime)
        scheduler.runNext()
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        port.page = chatDetailSnapshot(windowGeneration = 2L)
        port.completeRead()
        scheduler.runNext()

        assertTrue(observed.isEmpty())
    }

    @Test
    fun routineMessageChangesRefreshKnownRegionThenReadMessagesAgain() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply { page = chatDetailSnapshot() }
        val runtime = runtime(scheduler, port)
        startPrivateRunFixture(runtime)
        scheduler.runNext()
        assertEquals(1, port.messageReads)

        runtime.schedule(event(AccessibilityEventType.VIEW_TEXT_CHANGED))
        scheduler.runNext()

        assertEquals(1, port.regionRefreshes)
        assertEquals(2, port.messageReads)
    }

    private fun assertMessageListRetryExhausted(
        port: FakeChatPort,
        scheduler: SharedRuntimeTestScheduler,
        logs: List<String>
    ) {
        assertEquals(3, port.messageReads)
        assertEquals(0, scheduler.pendingCount())
        assertTrue(logs.any { it.contains("已完成 2 次延迟重试") })
    }

    @Test
    fun messageListRetryRemainsBoundedWhenFreshPageStructureChanges() {
        val scheduler = SharedRuntimeTestScheduler()
        val initial = chatDetailSnapshot()
        val port = FakeChatPort().apply {
            page = initial
            inspectionPages = listOf(
                initial,
                initial.copy(structureEvidence = listOf(
                    ChatPageNodeEvidence("0", "android.view.ViewGroup", "layout_one", 0, 0, 10, 10,
                        1, false, false, false, false, true)
                )),
                initial.copy(structureEvidence = listOf(
                    ChatPageNodeEvidence("1", "android.view.ViewGroup", "layout_two", 0, 0, 10, 10,
                        2, false, false, false, false, true)
                ))
            )
            messageReadStatuses = List(3) { MessageReadStatus.MESSAGE_LIST_UNAVAILABLE }
        }
        val logs = ArrayList<String>()
        val runtime = runtime(scheduler, port, logs::add)
        startPrivateRunFixture(runtime)
        scheduler.runNext()
        scheduler.runNext()
        scheduler.runNext()

        assertMessageListRetryExhausted(port, scheduler, logs)
    }


    @Test
    fun readsVisibleMessagesWhenComposerNodeIsNotExposed() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            page = chatDetailSnapshot().copy(
                editableInputCount = 0,
                inputFieldTarget = null
            )
        }
        val runtime = runtime(scheduler, port)

        startPrivateRunFixture(runtime)
        scheduler.runNext()

        assertEquals(1, port.messageReads)
        assertTrue(port.lastMessagePage?.inputFieldTarget == null)
    }

    @Test
    fun messageReadFailureDoesNotLeakExceptionOrStopPageObservation() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            page = chatDetailSnapshot()
            throwOnMessageRead = true
        }
        val logs = ArrayList<String>()
        val runtime = runtime(scheduler, port, logs::add)
        startPrivateRunFixture(runtime)
        scheduler.runNext()
        assertEquals(1, port.fullInspections)
        assertTrue(logs.any { it.contains("消息读取失败") })
    }

    @Test
    fun transientUnavailableMessageListIsRetriedAsynchronouslyWithFreshSnapshot() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            page = chatDetailSnapshot()
            messageReadStatuses = listOf(
                MessageReadStatus.MESSAGE_LIST_UNAVAILABLE,
                MessageReadStatus.SUCCESS
            )
        }
        val runtime = runtime(scheduler, port)

        startPrivateRunFixture(runtime)
        scheduler.runNext()

        assertEquals(1, port.messageReads)
        assertEquals(1, scheduler.pendingCount())
        assertEquals(120L, scheduler.nextDelay())

        scheduler.runNext()

        assertEquals(2, port.fullInspections)
        assertEquals(2, port.messageReads)
        assertEquals(0, scheduler.pendingCount())
    }

    @Test
    fun messageListRetryStopsWhenFreshSnapshotIsNoLongerChatDetail() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            page = chatDetailSnapshot()
            messageReadStatuses = listOf(MessageReadStatus.MESSAGE_LIST_UNAVAILABLE)
        }
        val runtime = runtime(scheduler, port)
        startPrivateRunFixture(runtime)
        scheduler.runNext()

        port.page = chatDetailSnapshot().copy(
            activityClass = "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity",
            pageKind = ChatPageKind.NON_CHAT,
            messageListTarget = null,
            inputFieldTarget = null
        )
        scheduler.runNext()

        assertEquals(2, port.fullInspections)
        assertEquals(1, port.messageReads)
        assertEquals(0, scheduler.pendingCount())
    }

    @Test
    fun newerChatContentEventSupersedesPendingMessageListRetry() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            page = chatDetailSnapshot()
            messageReadStatuses = listOf(
                MessageReadStatus.MESSAGE_LIST_UNAVAILABLE,
                MessageReadStatus.SUCCESS
            )
        }
        val runtime = runtime(scheduler, port)
        startPrivateRunFixture(runtime)
        scheduler.runNext()

        runtime.schedule(event(AccessibilityEventType.VIEW_TEXT_CHANGED))

        assertEquals(1, scheduler.pendingCount())
        assertEquals(500L, scheduler.nextDelay())
        scheduler.runNext()

        assertEquals(1, port.regionRefreshes)
        assertEquals(2, port.messageReads)
        assertEquals(0, scheduler.pendingCount())
    }

    @Test
    fun messageListRetryIsBoundedToTwoAdditionalAttempts() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            page = chatDetailSnapshot()
            messageReadStatuses = List(3) { MessageReadStatus.MESSAGE_LIST_UNAVAILABLE }
        }
        val logs = ArrayList<String>()
        val runtime = runtime(scheduler, port, logs::add)
        startPrivateRunFixture(runtime)
        scheduler.runNext()
        scheduler.runNext()
        scheduler.runNext()

        assertMessageListRetryExhausted(port, scheduler, logs)
    }

    @Test
    fun acceptedOcrDebugTextIsLoggedWithDirectionAndDeduplicated() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            page = chatDetailSnapshot()
            ocrDebugTextByRowIndex = mapOf(1 to "人工校验\n收到的消息\tOK")
        }
        val logs = ArrayList<String>()
        val runtime = runtime(scheduler, port, logs::add)

        val batch = port.readRecentMessages(port.page, 10)
        logTemporaryOcrResults(runtime, batch)
        val ocrLogs = logs.filter { it.contains("OCR 识别结果[临时人工校验/仅本地]") }
        assertEquals(1, ocrLogs.size)
        assertTrue(ocrLogs.single().contains("方向=对方"))
        assertTrue(ocrLogs.single().contains("人工校验\\n收到的消息\\tOK"))
        logTemporaryOcrResults(runtime, batch)
        assertEquals(1, logs.count { it.contains("OCR 识别结果[临时人工校验/仅本地]") })
    }

    @Test
    fun enabledOcrDebugLoggingRecordsEmptyRecognitionForEachCandidate() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            page = chatDetailSnapshot()
            ocrDebugTextByRowIndex = emptyMap()
        }
        val logs = ArrayList<String>()
        val runtime = runtime(scheduler, port, logs::add)

        logTemporaryOcrResults(runtime, port.readRecentMessages(port.page, 10))
        val ocrLogs = logs.filter { it.contains("OCR 识别结果[临时人工校验/仅本地]") }
        assertEquals(1, ocrLogs.size)
        assertTrue(ocrLogs.single().contains("状态=空结果"))
        assertTrue(ocrLogs.single().contains("[未识别到文字]"))
        assertTrue(ocrLogs.single().contains("正文区域="))
    }

    @Test
    fun unboundPrivateChatDefersOcrDebugTextUntilIdentityIsConfirmed() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            page = chatDetailSnapshot()
            ocrDebugTextByRowIndex = mapOf(1 to "人工校验正文")
        }
        val logs = ArrayList<String>()
        val runtime = runtime(scheduler, port, logs::add)
        startPrivateRunFixture(runtime)
        scheduler.runNext()
        assertEquals(0, port.ocrAsyncReadRequests)
        assertTrue(logs.none { it.contains("OCR 识别结果[临时人工校验/仅本地]") })
        assertTrue(logs.none { it.contains("人工校验正文") })
    }

    private fun logTemporaryOcrResults(runtime: AiReplyObservationRuntime, batch: ChatMessageBatch) {
        AiReplyObservationRuntime::class.java.getDeclaredMethod(
            "logTemporaryOcrResults", ChatMessageBatch::class.java
        ).apply { isAccessible = true }.invoke(runtime, batch)
    }

    @Test
    fun normalBatchWithoutDebugPayloadDoesNotWriteOcrTextLogs() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            page = chatDetailSnapshot()
            simulateOcrWithoutDebugPayload = true
        }
        val logs = ArrayList<String>()
        val runtime = runtime(scheduler, port, logs::add)

        startPrivateRunFixture(runtime)
        scheduler.runNext()

        assertTrue(logs.none { it.contains("OCR 识别结果[临时人工校验/仅本地]") })
        assertTrue(logs.any { it.contains("消息正文未写入日志") })
    }

    @Test
    fun ocrDebugPayloadIsRemovedBeforeObserverCallback() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            page = chatDetailSnapshot()
            ocrDebugTextByRowIndex = mapOf(1 to "仅供人工校验的正文")
            messageContentQuality = MessageContentQuality.UNVERIFIED
        }
        var observed: ChatMessageBatch? = null
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = {},
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            onMessagesObserved = { observed = it }
        )

        startPrivateRunFixture(runtime)
        scheduler.runNext()

        assertTrue(observed != null)
        assertEquals(null, observed?.ocrDebugTextByRowIndex)
        assertEquals(null, observed?.ocrDebugChineseTextByRowIndex)
        assertEquals(null, observed?.ocrDebugLatinTextByRowIndex)
        assertTrue(observed?.messages?.isEmpty() == true)
        assertTrue(observed?.messages?.all { it.isAiInputEligible } == true)
    }

    private fun assertLegacySignalsDoNotControlPageSelectedTask(events: List<AccessibilityEventEnvelope>) {
        val scheduler = SharedRuntimeTestScheduler()
        val inbox = ordinaryInboxWithDefaultCandidate()
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            page = inbox
            manualGreetingsArrivalStatus = ReceivedGreetingsPageArrivalStatus.NOT_TARGET
        }
        val ownership = TaskCoordinator(UiOperationOwnershipCoordinator())
        val logs = mutableListOf<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            chooseRandomInt = { minimum, _ -> minimum },
            taskCoordinator = ownership,
            currentRunGeneration = { 5L }
        )

        startPrivateRunFixture(runtime)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())
        events.forEach(runtime::schedule)
        runtime.schedule(event(AccessibilityEventType.WINDOW_CONTENT_CHANGED))
        scheduler.runNextWithDelay(300L)

        assertTrue("A fresh page inspection must still run", port.fullInspections > 0)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", ownership.activeTaskId())
        assertFalse(logs.any { it.contains("未知交互仲裁[PROTECTION_TRIGGERED]") })
        assertFalse(logs.any { it.contains("人工接管") || it.contains("人工复核锁") })
    }

    private data class CapturedScrollRecoveryFixture(
        val scheduler: SharedRuntimeTestScheduler,
        val runtime: AiReplyObservationRuntime,
        val logs: MutableList<String>,
        val request: GestureIntentRequest,
        val listener: GestureExecutionListener,
        val savedCheckpoint: () -> PrivateMessagesTraversalCheckpoint?,
        val dispatchedGestures: () -> Int,
        val cancelledRequests: List<String>,
        val latestRequest: () -> GestureIntentRequest?,
        val latestListener: () -> GestureExecutionListener?,
        val port: FakeChatPort,
        val recoveryManager: UnifiedRecoveryTransactionManager?
    )

    private fun capturedScrollRecoveryFixture(observedDetail: Boolean = false): CapturedScrollRecoveryFixture {
        val scheduler = SharedRuntimeTestScheduler()
        val viewport = ScreenRect(0, 120, 720, 1480)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            observedDetailIdentityEnabled = observedDetail
            page = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = viewport,
                chatListCandidates = listOf(sessionCandidate(unreadStatus = ChatUnreadStatus.READ))
            )
        }
        val logs = mutableListOf<String>()
        val recoveryManager = if (observedDetail) UnifiedRecoveryTransactionManager({ 6L }, logs::add) else null
        var request: GestureIntentRequest? = null
        var listener: GestureExecutionListener? = null
        var dispatchCount = 0
        val cancelledRequests = mutableListOf<String>()
        var saved: PrivateMessagesTraversalCheckpoint? = null
        val repo = object : PrivateMessagesTraversalCheckpointRepository {
            override fun load(nowEpochMs: Long): PrivateMessagesTraversalCheckpoint? = saved
            override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) { saved = checkpoint }
            override fun clear() = Unit
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = object : TestGestureApi {
                override fun cancelActive(commandId: String, reason: String): Boolean {
                    cancelledRequests += commandId
                    return true
                }

                override fun execute(
                    command: GestureIntentRequest,
                    callback: GestureExecutionListener
                ): GestureSubmission {
                    dispatchCount++
                    request = command
                    listener = callback
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            taskCoordinator = TaskCoordinator(UiOperationOwnershipCoordinator()),
            currentRunGeneration = { 6L },
            privateMessagesCheckpointRepository = repo,
            recoveryTransactionManager = recoveryManager
        )
        startPrivateRunFixture(runtime)
        runUntil(scheduler, 60) { request?.intent is GestureIntent.VerticalSwipe && listener != null }
        return CapturedScrollRecoveryFixture(
            scheduler, runtime, logs, requireNotNull(request), requireNotNull(listener),
            { saved }, { dispatchCount }, cancelledRequests, { request }, { listener }, port, recoveryManager
        )
    }

    private fun ordinaryInboxWithDefaultCandidate() = ChatPageSnapshot(
        packageName = "com.immomo.momo",
        activityClass = "com.immomo.momo.maintab.MaintabActivity",
        pageKind = ChatPageKind.CHAT_LIST,
        scannedNodeCount = 80,
        editableInputCount = 0,
        messageListCount = 0,
        sendActionCount = 0,
        messageRelatedViewIdCount = 0,
        hasChatTab = true,
        messageListTarget = null,
        inputFieldTarget = null,
        chatListViewport = ScreenRect(0, 120, 720, 1480),
        chatListCandidates = listOf(sessionCandidate())
    )

    private fun feedWithMessageTabAtGenerationFive() = ChatPageSnapshot(
        packageName = "com.immomo.momo",
        activityClass = "com.immomo.momo.maintab.MaintabActivity",
        pageKind = ChatPageKind.NON_CHAT,
        scannedNodeCount = 60,
        editableInputCount = 0,
        messageListCount = 0,
        sendActionCount = 0,
        messageRelatedViewIdCount = 0,
        hasChatTab = true,
        messageListTarget = null,
        inputFieldTarget = null,
        screenBounds = ScreenRect(0, 0, 720, 1600),
        sessionListNavigationTarget = testNavigationTarget(
            "com.immomo.momo.maintab.MaintabActivity", generation = 5L
        ),
        windowGeneration = 5L
    )

    private fun inboxWithSingleCandidateAtGenerationOne(candidate: ChatListCandidateSnapshot) = ChatPageSnapshot(
        packageName = "com.immomo.momo",
        activityClass = "com.immomo.momo.maintab.MaintabActivity",
        pageKind = ChatPageKind.CHAT_LIST,
        scannedNodeCount = 80,
        editableInputCount = 0,
        messageListCount = 0,
        sendActionCount = 0,
        messageRelatedViewIdCount = 0,
        hasChatTab = true,
        messageListTarget = null,
        inputFieldTarget = null,
        chatListViewport = ScreenRect(0, 120, 720, 1480),
        chatListCandidates = listOf(candidate),
        windowGeneration = 1L
    )

    private fun deferredMessageReadRuntime(
        scheduler: SharedRuntimeTestScheduler,
        port: DeferredChatPort,
        observed: MutableList<ChatMessageBatch>,
        onLog: (String) -> Unit = {}
    ) = AiReplyObservationRuntime(
        scheduler = scheduler,
        sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
        chatPagePort = port,
        chatMessagePort = port,
        chatSessionManagementPort = port,
        gesturePolicy = NoOpGestureApi,
        targetPackage = { "com.immomo.momo" },
        isAiReplyActive = { true },
        onLog = onLog,
        inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
        fullInspectionDebounceMs = 300L,
        regionRefreshDebounceMs = 500L,
        onMessagesObserved = observed::add
    )

    private fun runtime(
        scheduler: SharedRuntimeTestScheduler,
        port: FakeChatPort,
        onLog: (String) -> Unit = {}
    ) = AiReplyObservationRuntime(
        scheduler = scheduler,
        sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
        chatPagePort = port,
        chatMessagePort = port,
        chatSessionManagementPort = port,
        receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
        gesturePolicy = NoOpGestureApi,
        targetPackage = { "com.immomo.momo" },
        isAiReplyActive = { true },
        onLog = onLog,
        inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
        fullInspectionDebounceMs = 300L,
        regionRefreshDebounceMs = 500L
    )


    private fun testNavigationTarget(
        activityClass: String,
        generation: Long = 1L,
        expectedViewId: String = "com.immomo.momo:id/maintab_layout_chat",
        expectedClassName: String = "android.widget.FrameLayout",
        bounds: ScreenRect = ScreenRect(288, 1486, 432, 1600)
    ) = SessionListNavigationTarget(
        nodeTarget = NodeTarget(
            WindowRef("com.immomo.momo", activityClass, generation, 1),
            NodePath(listOf(0, 2, 1)),
            expectedViewId = expectedViewId,
            expectedClassName = expectedClassName
        ),
        bounds = bounds
    )

    private fun runUntilLog(scheduler: SharedRuntimeTestScheduler, logs: List<String>, marker: String) {
        var steps = 0
        while (logs.none { it.contains(marker) } && steps < 40 && scheduler.pendingCount() > 0) {
            scheduler.runNext()
            steps++
        }
        assertTrue("Expected log marker not reached: $marker; recent logs=${logs.takeLast(12)}", logs.any { it.contains(marker) })
    }

    /** Existing private-task lifecycle fixtures start after the parent route admitted the task. */
    private fun startPrivateRunFixture(
        runtime: AiReplyObservationRuntime,
        resumeInterruptedRun: Boolean = false
    ) {
        // Select the same production entry used by the connected mode. The fake archive's
        // configured result decides whether this is an active run or passive observation.
        val runStarted = runtime.preparePageSelectedStartup(
            "AI_REPLY_PRIVATE_MESSAGES", resumeInterruptedRun = resumeInterruptedRun
        )
        if (!runStarted) return
        // Most business closure tests start after the selected parent transaction has
        // been admitted. This fixture adds only that parent lease; recovery contexts still
        // gate every operation, and cold-detail protection tests use the production entry
        // directly without the fixture.
        val taskLeaseOwner = AiReplyObservationRuntime::class.java.getDeclaredField("taskLeaseOwner")
            .apply { isAccessible = true }.get(runtime)
        val activeTaskId = taskLeaseOwner.javaClass.getDeclaredMethod("activeTaskId")
            .apply { isAccessible = true }.invoke(taskLeaseOwner)
        if (activeTaskId == null) {
            val claimed = AiReplyObservationRuntime::class.java.getDeclaredMethod(
                "claimTaskOwnership", String::class.java, String::class.java, Boolean::class.javaPrimitiveType
            ).apply { isAccessible = true }.invoke(
                runtime, "AI_REPLY_PRIVATE_MESSAGES", "test fixture: admitted selected private parent", false
            ) as Boolean
            assertTrue("test fixture must establish its explicit parent lease", claimed)
        }
    }

    /** These downstream route tests begin after the selected parent completed startup. */
    private fun markPrivateStartupReadyForDownstreamFixture(runtime: AiReplyObservationRuntime) {
        val getter = AiReplyObservationRuntime::class.java.getDeclaredMethod("getStartupReadinessCoordinator")
            .apply { isAccessible = true }
        val coordinator = getter.invoke(runtime)
        coordinator.javaClass.getDeclaredMethod("markInitializationComplete", String::class.java)
            .apply { isAccessible = true }
            .invoke(coordinator, "test fixture: selected parent startup already verified")
    }

    private fun runUntilShortestDelay(scheduler: SharedRuntimeTestScheduler, maxSteps: Int, condition: () -> Boolean) {
        var steps = 0
        while (!condition() && steps < maxSteps && scheduler.pendingCount() > 0) {
            scheduler.runNextShortestDelay()
            steps++
        }
        assertTrue("Condition not reached after $steps delay-ordered scheduler steps", condition())
    }

    private fun runUntil(scheduler: SharedRuntimeTestScheduler, maxSteps: Int, condition: () -> Boolean) {
        var steps = 0
        while (!condition() && steps < maxSteps && scheduler.pendingCount() > 0) {
            scheduler.runNext()
            steps++
        }
        assertTrue("Condition not reached after $steps scheduler steps", condition())
    }


    @Test
    fun l08cPrivateVisualVisitSavesUnfinishedCheckpointBeforeBackAndDoesNotCount() {
        val scheduler = SharedRuntimeTestScheduler()
        val port = FakeChatPort().apply {
            verifiedMessageWorkAreaNavigationSupported = true
            receivedGreetingsWorkflowEnabled = true
            sessionRunEnabled = true
            manualGreetingsArrivalStatus = ReceivedGreetingsPageArrivalStatus.NOT_TARGET
            observedDetailIdentityEnabled = true
            visualOnlyMessages = true
            rejectBackAttempts = 1
            page = chatDetailSnapshot()
        }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val logs = mutableListOf<String>()
        var saved: PrivateMessagesTraversalCheckpoint? = null
        var failedSave = false
        var drafts = 0
        val repository = object : PrivateMessagesTraversalCheckpointRepository {
            override fun load(nowEpochMs: Long) = saved
            override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) {
                if (!failedSave && checkpoint.unfinishedSessions.any {
                    it.disposition.name == "SEND_DEFERRED_THIS_ROUND"
                }) {
                    failedSave = true
                    error("simulated checkpoint failure")
                }
                saved = checkpoint
            }
            override fun clear() { saved = null }
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port, chatMessagePort = port, chatSessionManagementPort = port,
            receivedGreetingsTaskIntegration = createTestReceivedGreetingsTaskIntegration(port, null),
            gesturePolicy = NoOpGestureApi,
            targetPackage = { "com.immomo.momo" }, isAiReplyActive = { true },
            onLog = logs::add, inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            privateMessagesCheckpointRepository = repository,
            observedPrivateJournalAdmitted = { _, _, _, _ -> true },
            onDraftConversationObserved = { _, _, _, _ -> drafts++; true },
            fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L,
        )
        assertTrue(runtime.preparePageSelectedStartup("AI_REPLY_PRIVATE_MESSAGES"))
        startPrivateRunFixture(runtime)
        runtime.requestPageRouteObservation()
        runUntilShortestDelay(scheduler, 30) { port.observedDetailTarget != null }
        port.observedDetailOutcome = ContactIdentityCaptureOutcome.completed(ContactRowIdentity(
            snapshotId = "observed-detail-test", temporaryUserId = "observed-visit",
            contactId = "verified-platform-id", confidence = ContactIdentityConfidence.PLATFORM_ID_VERIFIED
        ))
        port.observedDetailReturnPending = true
        port.page = chatDetailSnapshot(2L)
        runtime.schedule(event(AccessibilityEventType.WINDOW_STATE_CHANGED))
        runUntilShortestDelay(scheduler, 70) { logs.any { it.contains("PRIVATE_READ_DEFER_CHECKPOINT_WAIT") } }
        assertEquals(0, port.navigateBackCalls)
        assertEquals("INTERRUPTED", saved?.unfinishedSessions?.singleOrNull()?.disposition?.name)
        runUntilShortestDelay(scheduler, 70) { logs.any { it.contains("PRIVATE_READ_DEFERRED：") } }
        assertEquals("SEND_DEFERRED_THIS_ROUND", saved?.unfinishedSessions?.singleOrNull()?.disposition?.name)
        assertNull(saved?.unfinishedSessions?.singleOrNull()?.replyRequestKey)
        assertNull(saved?.lastSuccessfulTaskId)
        assertEquals(0, drafts)
        val reads = port.messageReads
        runUntilShortestDelay(scheduler, 30) { port.navigateBackCalls == 1 }
        assertEquals(reads, port.messageReads)
        // A rejected first BACK is not a completed visit. Require the existing two
        // original-detail snapshots before retrying, without another OCR/model call.
        runUntilShortestDelay(scheduler, 40) { port.navigateBackCalls == 2 }
        assertTrue(logs.any { it.contains("AI 私聊延期返回[DETAIL_STABILITY_WAIT]") })
        assertEquals(reads, port.messageReads)
        assertTrue(logs.none { it.contains("PAIRED_QUOTA[COUNT]") || it.contains("TERMINAL_CONFIRMED") })
    }

    @Test
    fun privateOcrFailureAfterFastRetriesSchedulesFreshReadOnlyObservation() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val inbox = inboxWithSingleCandidateAtGenerationOne(candidate)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            messageReadStatuses = List(12) { MessageReadStatus.OCR_FAILED }
            page = inbox
        }
        val logs = ArrayList<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = object : TestGestureApi {
                override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                    if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )
        startPrivateRunFixture(runtime)
        runUntil(scheduler, 180) { logs.any { it.contains("READ_ONLY_RECHECK_SCHEDULED") } }
        assertEquals(0, port.navigateBackCalls)
        assertEquals(0, port.persistedChatSamples)
        assertTrue(logs.any { it.contains("OCR_READ_NOT_CONFIRMED") })
        assertTrue(scheduler.hasPendingDelay(500L))
        val earlierReads = port.messageReads
        runUntil(scheduler, 160) { port.messageReads > earlierReads }
        assertTrue(port.messageReads > earlierReads)
        assertEquals(0, port.navigateBackCalls)
        assertTrue(logs.none { it.contains("AI 发送成功记录") })
    }

    @Test
    fun privateUnresolvedTailAndRejectedDraftContinueWithoutFalseCompletion() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val inbox = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 80, editableInputCount = 0, messageListCount = 0,
            sendActionCount = 0, messageRelatedViewIdCount = 0, hasChatTab = true,
            messageListTarget = null, inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 120, 720, 1480),
            chatListCandidates = listOf(candidate), windowGeneration = 1L
        )
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            simulateStructureThenOcr = true
            ocrDebugTextByRowIndex = mapOf(1 to "sample")
            classifiedTailKind = ChatMessageRowKind.UNKNOWN
            page = inbox
        }
        val logs = ArrayList<String>()
        var draftCalls = 0
        var draftPending = false
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port, chatMessagePort = port, chatSessionManagementPort = port,
            gesturePolicy = object : TestGestureApi {
                override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                    if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" }, isAiReplyActive = { true },
            onLog = logs::add, inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L, regionRefreshDebounceMs = 500L,
            isConversationDraftPending = { draftPending },
            onDraftConversationObserved = { batch, _, _, _ ->
                assertTrue(batch.ocrAttempted)
                assertRecoveredClassifiedOcrAdmission(batch)
                draftCalls++
                draftPending = draftCalls == 2
                draftPending
            }
        )
        startPrivateRunFixture(runtime)
        runUntil(scheduler, 180) { logs.any { it.contains("MESSAGE_TAIL_STRUCTURE_RECHECK") } }
        val reads = port.messageReads
        runUntil(scheduler, 160) { port.messageReads > reads }
        assertTrue(port.ocrAsyncReadRequests > 0)
        val ocrRequestsBeforeTailResolution = port.ocrAsyncReadRequests
        assertEquals(0, draftCalls)
        assertEquals(0, port.navigateBackCalls)
        assertEquals(0, port.persistedChatSamples)
        port.classifiedTailKind = ChatMessageRowKind.NON_MESSAGE
        runUntil(scheduler, 160) { draftCalls > 0 }
        assertTrue(logs.any { it.contains("UNFINISHED_DRAFT_NOT_ADMITTED") })
        assertEquals(1, draftCalls)
        assertEquals(0, port.navigateBackCalls)
        assertEquals(0, port.persistedChatSamples)
        runUntil(scheduler, 160) { draftCalls == 2 }
        assertEquals(ocrRequestsBeforeTailResolution + 2, port.ocrAsyncReadRequests)
        assertTrue(draftPending)
        assertEquals(0, port.navigateBackCalls)
        assertTrue(logs.none { it.contains("PAIRED_QUOTA[COUNT]") })
    }

    // The recovered row must be admitted through the same OCR proof gate as production.
    // Losing the proof must still block draft admission even after ownership is resolved.
    private fun assertRecoveredClassifiedOcrAdmission(batch: ChatMessageBatch) {
        val context = com.freedom.features.aireply.ai.VisibleDraftContext
        assertTrue(batch.hasResolvedEffectiveTailOwnership())
        assertTrue(context.assess(batch).accepted)
        assertFalse(context.assess(batch.copy(ocrTokensByRowIndex = emptyMap())).accepted)
        assertFalse(context.assess(batch.copy(ocrTextProjectionsByRowIndex = emptyMap())).accepted)
    }

    @Test
    fun privateTechnicalModelFailureWaitsForFreshComposerThenRestartsOcrWithoutBack() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val inbox = inboxWithSingleCandidateAtGenerationOne(candidate)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            page = inbox
        }
        val logs = ArrayList<String>()
        var draftCalls = 0
        var emptyComposerVerified = false
        var verificationCalls = 0
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = object : TestGestureApi {
                override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                    if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            onDraftConversationObserved = { _, _, _, _ -> draftCalls++; true },
            verifyPrivatePreSendModelFailure = { _, _ ->
                verificationCalls++
                emptyComposerVerified
            }
        )
        startPrivateRunFixture(runtime)
        runUntil(scheduler, 180) { port.persistedChatSamples > 0 && port.lastPersistedBatch != null }
        assertTrue(logs.any { it.contains("聊天样本已保存") })
        assertEquals(1, draftCalls)
        val originalChat = port.page
        val window = requireNotNull(originalChat.inputFieldTarget).window
        val conversation = requireNotNull(originalChat.conversationIdentityKey())
        val sessionKey = "${window.packageName}|${window.windowId}|${window.generation}|conversation=$conversation"
        val readOwner = AiReplyObservationRuntime::class.java.getDeclaredField("messageReadCoordinator\$delegate")
            .apply { isAccessible = true }.get(runtime) as Lazy<*>
        val visit = (readOwner.value as ChatMessageReadCoordinator).draftVisitToken
        runtime.onPreSendModelFailure(com.freedom.features.aireply.shared.reply.AiReplyPreSendModelFailure(
            requestId = "private-technical-failure",
            requestKey = "private-failed-request-key",
            conversationKey = conversation,
            windowSessionKey = sessionKey,
            visitToken = visit,
            taskLease = null,
            reasonCode = "MODEL_DECISION_MODEL_CALL_FAILED",
            attempts = 2,
            retryDelayMs = 30_000L,
            readyToDefer = true
        ))
        // The legacy fake scheduler is FIFO, not deadline-prioritized. Deliver the
        // zero-delay model failure callback before the previously queued delayed BACK,
        // matching runtime scheduling without changing its actual delay algorithm.
        scheduler.runNextWithDelay(0L)
        runUntil(scheduler, 40) { logs.any { it.contains("PRE_SEND_FAILURE_RECORDED") } }
        assertEquals(0, port.navigateBackCalls)
        // A separate page read during cooldown must not bypass durable proof and
        // launch another draft before the private recovery verifier admits it.
        val readHandler = AiReplyObservationRuntime::class.java.getDeclaredMethod(
            "handleMessageReadBatch", ChatMessageBatch::class.java, ChatPageSnapshot::class.java
        ).apply { isAccessible = true }
        readHandler.invoke(runtime, requireNotNull(port.lastPersistedBatch), port.page)
        assertTrue(logs.any { it.contains("MODEL_FAILURE_READ_HELD") })
        assertEquals(1, draftCalls)
        runUntil(scheduler, 60) { logs.any { it.contains("READ_ONLY_WAIT") } }
        assertEquals(1, draftCalls)
        assertTrue(verificationCalls > 0)
        assertEquals(0, port.navigateBackCalls)
        emptyComposerVerified = true
        runUntil(scheduler, 80) { logs.any { it.contains("RETRY_ADMITTED") } }
        runUntil(scheduler, 80) { draftCalls > 1 }
        assertEquals(2, draftCalls)
        assertTrue(logs.any { it.contains("DRAFT_RESTARTED") })
        assertEquals(0, port.navigateBackCalls)
        assertTrue(logs.none { it.contains("GREETING_REPLY_DEFERRED") })
    }

    @Test
    fun retryableOcrFailureAfterBoundedReadsNeverCompletesSessionOrNavigatesBack() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val listPage = inboxWithSingleCandidateAtGenerationOne(candidate)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            messageReadStatuses = listOf(
                MessageReadStatus.OCR_FAILED,
                MessageReadStatus.OCR_FAILED,
                MessageReadStatus.OCR_FAILED
            )
            page = listPage
        }
        val logs = ArrayList<String>()
        val gesture = object : TestGestureApi {
            override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                if (command.kind == GestureKind.TAP) {
                    port.page = chatDetailSnapshot()
                }
                listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                return GestureSubmission.ACCEPTED
            }
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = gesture,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L
        )
        startPrivateRunFixture(runtime)
        runUntil(scheduler, 130) { logs.any { it.contains("OCR_READ_NOT_CONFIRMED") } }
        assertEquals(3, port.messageReads)
        assertEquals(0, port.persistedChatSamples)
        assertEquals(0, port.navigateBackCalls)
    }

    @Test
    fun confirmedPrivateSendReturnsEvenWhenSamplePersistenceFails() {
        for (confirmationId in listOf<String?>(null, "confirmed-private-send-id")) {
            val scheduler = SharedRuntimeTestScheduler()
            val candidate = sessionCandidate(completeBoundaryEvidence = true)
            val inbox = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(candidate),
                windowGeneration = 1L
            )
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                resolvedTapBounds = candidate.rowBounds
                persistChatSampleResult = 0
                page = inbox
                pageAfterBack = inbox
            }
            val logs = ArrayList<String>()
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler,
                sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port,
                chatMessagePort = port,
                chatSessionManagementPort = port,
                gesturePolicy = object : TestGestureApi {
                    override fun execute(
                        command: GestureIntentRequest,
                        listener: GestureExecutionListener
                    ): GestureSubmission {
                        if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                        listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                        return GestureSubmission.ACCEPTED
                    }
                },
                targetPackage = { "com.immomo.momo" },
                isAiReplyActive = { true },
                onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L,
                regionRefreshDebounceMs = 500L,
                onDraftConversationObserved = { _, _, _, _ -> true }
            )
            startPrivateRunFixture(runtime)
            runUntil(scheduler, 180) {
                logs.any { it.contains("CHAT_SAMPLE_CALL_NO_INDEX") }
            }
            assertEquals(1, port.persistedChatSamples)
            assertFalse(logs.any { it.contains("CHAT_SAMPLE_CALL_FAILED") })
            assertEquals(0, port.navigateBackCalls)

            // Simulate the final outgoing-bubble receipt after the sample store failed.
            // The exact production confirmation handler must retain the stable-ID gate.
            val handler = AiReplyObservationRuntime::class.java.getDeclaredMethod(
                "handleSendConfirmationResult",
                com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome::class.java,
                ChatMessageBatch::class.java,
                ChatPageSnapshot::class.java
            ).apply { isAccessible = true }
            val confirmed = com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome(
                com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED,
                confirmationId
            )
            assertTrue(handler.invoke(runtime, confirmed, requireNotNull(port.lastPersistedBatch), port.page) as Boolean)
            if (confirmationId == null) {
                assertTrue(logs.any { it.contains("缺少稳定 sendConfirmationId") })
                assertEquals("Missing receipt must never authorize BACK", 0, port.navigateBackCalls)
                continue
            }
            assertTrue(logs.any { it.contains("PRIVATE_COMPLETION SAMPLE_CAPTURE_STATUS;sampleCaptured=false;returnContinues=true") })
            runUntil(scheduler, 80) { port.navigateBackCalls == 1 }
            assertTrue(logs.any { it.contains("已提交系统返回动作") })
        }
    }

    @Test
    fun confirmedPrivateBackRecoversFromRejectedOrNoOpNavigationWithoutResending() {
        for (scenario in listOf("REJECTED", "ACCEPTED_NO_NAVIGATION")) {
            val scheduler = SharedRuntimeTestScheduler()
            val candidate = sessionCandidate(completeBoundaryEvidence = true)
            val inbox = ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "com.immomo.momo.maintab.MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = 80,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 120, 720, 1480),
                chatListCandidates = listOf(candidate),
                windowGeneration = 1L
            )
            val port = FakeChatPort().apply {
                sessionRunEnabled = true
                resolvedTapBounds = candidate.rowBounds
                page = inbox
                pageAfterBack = inbox
                rejectBackAttempts = if (scenario == "REJECTED") 1 else 0
                backNoOpAttempts = if (scenario == "ACCEPTED_NO_NAVIGATION") 1 else 0
            }
            val logs = ArrayList<String>()
            val runtime = AiReplyObservationRuntime(
                scheduler = scheduler,
                sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
                chatPagePort = port,
                chatMessagePort = port,
                chatSessionManagementPort = port,
                gesturePolicy = object : TestGestureApi {
                    override fun execute(
                        command: GestureIntentRequest,
                        listener: GestureExecutionListener
                    ): GestureSubmission {
                        if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                        listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                        return GestureSubmission.ACCEPTED
                    }
                },
                targetPackage = { "com.immomo.momo" },
                isAiReplyActive = { true },
                onLog = logs::add,
                inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
                fullInspectionDebounceMs = 300L,
                regionRefreshDebounceMs = 500L,
                onDraftConversationObserved = { _, _, _, _ -> true }
            )
            startPrivateRunFixture(runtime)
            runUntil(scheduler, 180) { port.persistedChatSamples > 0 && port.lastPersistedBatch != null }
            assertTrue(logs.any { it.contains("聊天样本已保存") })
            val handler = AiReplyObservationRuntime::class.java.getDeclaredMethod(
                "handleSendConfirmationResult",
                com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome::class.java,
                ChatMessageBatch::class.java,
                ChatPageSnapshot::class.java
            ).apply { isAccessible = true }
            val confirmed = com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome(
                com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED,
                "p1-back-recovery-send-id"
            )
            assertTrue(handler.invoke(runtime, confirmed, requireNotNull(port.lastPersistedBatch), port.page) as Boolean)
            runUntil(scheduler, 200) { port.navigateBackCalls >= 2 }
            assertEquals("scenario=$scenario only two safe BACK submissions", 2, port.navigateBackCalls)
            assertTrue("scenario=$scenario logs=$logs", logs.any { it.contains("DETAIL_STABILITY_WAIT") })
            assertTrue("scenario=$scenario logs=$logs", logs.any { it.contains("BACK_RETRY_ACCEPTED") })
            runUntil(scheduler, 80) { logs.any { it.contains("INBOX_VERIFIED") } }
            assertEquals("scenario=$scenario must not re-submit BACK after inbox", 2, port.navigateBackCalls)
            assertFalse("scenario=$scenario must not start an unsafe recovery", logs.any {
                it.contains("PRIVATE_SEND_RETURN_PAGE_UNVERIFIED")
            })
        }
    }

    @Test
    fun confirmedPrivateBackOnDifferentChatRoutesToCheckpointWithoutSecondBack() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val inbox = inboxWithSingleCandidateAtGenerationOne(candidate)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            page = inbox
            pageAfterBack = chatDetailSnapshot().copy(chatTitleText = "与Another Contact对话")
        }
        val logs = ArrayList<String>()
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = object : TestGestureApi {
                override fun execute(
                    command: GestureIntentRequest,
                    listener: GestureExecutionListener
                ): GestureSubmission {
                    if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                    listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                    return GestureSubmission.ACCEPTED
                }
            },
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            onDraftConversationObserved = { _, _, _, _ -> true }
        )
        startPrivateRunFixture(runtime)
        runUntil(scheduler, 180) { port.persistedChatSamples > 0 && port.lastPersistedBatch != null }
        assertTrue(logs.any { it.contains("聊天样本已保存") })
        val handler = AiReplyObservationRuntime::class.java.getDeclaredMethod(
            "handleSendConfirmationResult",
            com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome::class.java,
            ChatMessageBatch::class.java,
            ChatPageSnapshot::class.java
        ).apply { isAccessible = true }
        assertTrue(handler.invoke(
            runtime,
            com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome(
                com.freedom.features.aireply.shared.reply.SendConfirmationResult.CONFIRMED,
                "p1-different-chat-send-id"
            ),
            requireNotNull(port.lastPersistedBatch),
            port.page
        ) as Boolean)
        runUntil(scheduler, 100) { logs.any { it.contains("PAGE_UNVERIFIED") } }
        assertEquals(1, port.navigateBackCalls)
        assertTrue(logs.any { it.contains("PAUSED_CHECKPOINT_SAVED") && it.contains("PRIVATE_SEND_RETURN_PAGE_UNVERIFIED") })
        assertFalse(logs.any { it.contains("BACK_RETRY_ACCEPTED") })
    }

    @Test
    fun delayedBackRechecksDraftTransactionBeforeDispatch() {
        val scheduler = SharedRuntimeTestScheduler()
        val candidate = sessionCandidate(completeBoundaryEvidence = true)
        val listPage = inboxWithSingleCandidateAtGenerationOne(candidate)
        val port = FakeChatPort().apply {
            sessionRunEnabled = true
            resolvedTapBounds = candidate.rowBounds
            messageDirection = ChatMessageDirection.OUTGOING
            page = listPage
        }
        var replyStillUnconfirmed = false
        val logs = ArrayList<String>()
        val gesture = object : TestGestureApi {
            override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission {
                if (command.kind == GestureKind.TAP) port.page = chatDetailSnapshot()
                listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
                return GestureSubmission.ACCEPTED
            }
        }
        val runtime = AiReplyObservationRuntime(
            scheduler = scheduler,
            sharedPageObservationCoordinator = PageObservationCoordinator(scheduler),
            chatPagePort = port,
            chatMessagePort = port,
            chatSessionManagementPort = port,
            gesturePolicy = gesture,
            targetPackage = { "com.immomo.momo" },
            isAiReplyActive = { true },
            onLog = logs::add,
            inspectAndroidRecoveryReadiness = ::testAndroidRecoveryReadiness,
            fullInspectionDebounceMs = 300L,
            regionRefreshDebounceMs = 500L,
            isConversationDraftPending = { replyStillUnconfirmed }
        )
        startPrivateRunFixture(runtime)
        runUntil(scheduler, 130) {
            logs.any { it.contains("聊天样本已保存") } && scheduler.hasPendingDelay(1_500L)
        }
        replyStillUnconfirmed = true
        scheduler.runNextWithDelay(1_500L)
        assertEquals(0, port.navigateBackCalls)
        assertTrue(logs.any { it.contains("RECHECK_DRAFT_PENDING") })
    }

    private fun sessionCandidate(
        rowIndex: Int = 0,
        nameText: String = "Sample Contact",
        unreadStatus: com.freedom.features.aireply.ports.ChatUnreadStatus =
            com.freedom.features.aireply.ports.ChatUnreadStatus.UNREAD,
        completeBoundaryEvidence: Boolean = false,
        windowGeneration: Long = 1L,
        previewBoundsValid: Boolean = true
    ) = ChatListCandidateSnapshot(
        rowIndex = rowIndex,
        rowTarget = NodeTarget(
            WindowRef("com.immomo.momo", "com.immomo.momo.maintab.MaintabActivity", windowGeneration, 1),
            NodePath(listOf(0, rowIndex)),
            expectedClassName = "android.widget.RelativeLayout"
        ),
        rowBounds = ScreenRect(0, 200 + rowIndex * 150, 720, 350 + rowIndex * 150),
        rowVisibleToUser = completeBoundaryEvidence,
        intersectsViewport = true,
        fullyInsideViewport = true,
        rowBoundsValid = true,
        avatarBounds = ScreenRect(20, 220 + rowIndex * 150, 110, 310 + rowIndex * 150),
        avatarPath = NodePath(listOf(0, rowIndex, 0)),
        nameText = nameText,
        nameSource = com.freedom.features.aireply.ports.ChatNodeTextSource.NODE_TEXT,
        nameNodePath = NodePath(listOf(0, rowIndex, 1, 0)),
        nameBounds = ScreenRect(150, 215 + rowIndex * 150, 380, 250 + rowIndex * 150),
        nameNodeVisibleToUser = completeBoundaryEvidence,
        nameBoundsIntersectViewport = true,
        nameBoundsFullyInsideViewport = true,
        nameBoundsValid = true,
        previewText = "Preview",
        previewSource = com.freedom.features.aireply.ports.ChatNodeTextSource.NODE_TEXT,
        previewNodePath = null,
        previewBounds = ScreenRect(150, 255 + rowIndex * 150, 620, 290 + rowIndex * 150),
        previewNodeVisibleToUser = completeBoundaryEvidence,
        previewBoundsIntersectViewport = true,
        previewBoundsFullyInsideViewport = true,
        previewBoundsValid = previewBoundsValid,
        unreadStatus = unreadStatus,
        timestampText = "10:20",
        timestampSource = com.freedom.features.aireply.ports.ChatNodeTextSource.NODE_TEXT,
        timestampNodePath = null,
        timestampBounds = null,
        timestampNodeVisibleToUser = false
    )

    private fun chatDetailSnapshot(windowGeneration: Long = 1L) = ChatPageSnapshot(
        packageName = "com.immomo.momo",
        activityClass = "ChatActivity",
        pageKind = ChatPageKind.CHAT_DETAIL_CANDIDATE,
        scannedNodeCount = 40,
        editableInputCount = 1,
        messageListCount = 1,
        sendActionCount = 1,
        messageRelatedViewIdCount = 1,
        hasChatTab = false,
        messageListTarget = NodeTarget(WindowRef("com.immomo.momo", "ChatActivity", windowGeneration, 1), NodePath(listOf(1, 2))),
        inputFieldTarget = NodeTarget(WindowRef("com.immomo.momo", "ChatActivity", windowGeneration, 1), NodePath(listOf(1, 3))),
        // Production accepts message reads only when the chat partner identity is verified.
        chatTitleText = "与Sample Contact对话"
    )

    private fun completeMessageTabProbe(command: GestureIntentRequest, listener: GestureExecutionListener) {
        if (command.description.contains("点击底部消息标签")) {
            listener.onResult(GestureExecutionResult(command.id, GestureExecutionStatus.COMPLETED))
        }
    }

    private fun runMessageTabProbeFlow(scheduler: SharedRuntimeTestScheduler) {
        scheduler.runNextWithDelay(180L)
        scheduler.runNextWithDelay(0L)
        scheduler.runNextWithDelay(900L)
    }

    private fun eventWithOrigin(
        type: AccessibilityEventType,
        origin: InputOrigin
    ) = event(type).copy(
        inputOriginDecision = InputOriginDecision(
            origin = origin,
            evidence = when (origin) {
                InputOrigin.PHYSICAL_USER -> InputOriginEvidence.PRIVILEGED_PHYSICAL_INPUT_PROVENANCE
                InputOrigin.SELF_INJECTED -> InputOriginEvidence.FREEDOM_DISPATCH_GESTURE_LEDGER_MATCH
                InputOrigin.APPLICATION_INTERNAL -> InputOriginEvidence.TARGET_APPLICATION_CONTROL_FEEDBACK
                InputOrigin.EXTERNAL_INJECTED -> InputOriginEvidence.POSSIBLE_EXTERNAL_TOUCH_OVERLAP
                InputOrigin.UNKNOWN -> InputOriginEvidence.NO_MATCHING_FREEDOM_ACTION
            },
            actionId = if (origin == InputOrigin.SELF_INJECTED) "test-self-action" else null,
            reason = "explicit test fixture provenance"
        )
    )

    private fun event(
        type: AccessibilityEventType,
        vararg signals: AccessibilityUiSignal
    ) = AccessibilityEventEnvelope(
        type = type,
        packageName = "com.immomo.momo",
        className = "",
        contentChanges = if (type == AccessibilityEventType.WINDOW_CONTENT_CHANGED) {
            setOf(AccessibilityContentChange.SUBTREE)
        } else emptySet(),
        eventTimeMillis = 1L,
        eventText = emptyList(),
        contentDescription = null,
        source = null,
        signals = signals.toSet()
    )

    private object NoOpGestureApi : TestGestureApi {
        override fun execute(command: GestureIntentRequest, listener: GestureExecutionListener): GestureSubmission =
            GestureSubmission.ACCEPTED
    }

    private class FakeChatPort : ChatPagePort, ReceivedGreetingsPagePort, ChatMessagePort, ChatSessionManagementPort {
        var page = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "MainActivity",
            pageKind = ChatPageKind.NON_CHAT,
            scannedNodeCount = 10,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = false,
            messageListTarget = null,
            inputFieldTarget = null
        )
        var regionResult = ChatRegionSnapshot(true, 3, 1, 1, 1, true)
        var fullInspections = 0
        var regionRefreshes = 0
        var lastRefreshInput: ChatPageSnapshot? = null
        var messageReads = 0
        var identityCaptureOutcomeOverride: ContactIdentityCaptureOutcome? = null
        var identityCaptureRequests = 0
        var detailSearchViewport: ScreenRect? = null
        var detailSearchBatchOverride: ((ChatPageSnapshot) -> ChatMessageBatch?)? = null
        var observedDetailIdentityEnabled = false
        var observedDetailTarget: ObservedPrivateChatIdentityTarget? = null
        var observedDetailReturnPending = false
        var observedDetailOutcome: ContactIdentityCaptureOutcome =
            ContactIdentityCaptureOutcome.waiting(ContactIdentityCaptureRequestResult.RETRY_LATER)
        var pendingIdentityReturnReinspection = false
        var simulateStructureThenOcr = false
        var ocrAsyncReadRequests = 0
        var deferNextOcrRead = false
        var deferNextOcrAdmission = false
        var invalidateNextOcrRead = false
        private var deferredOcrRead: Pair<ChatPageSnapshot, (ChatMessageBatch) -> Unit>? = null
        fun completeDeferredOcrRead() {
            val pending = requireNotNull(deferredOcrRead)
            deferredOcrRead = null
            pending.second(readRecentMessages(pending.first, 10))
        }
        var deferNextStructureRead = false
        private var deferredStructureRead: Pair<ChatPageSnapshot, (ChatMessageBatch) -> Unit>? = null
        fun hasDeferredStructureRead() = deferredStructureRead != null
        fun completeDeferredStructureRead() {
            val pending = requireNotNull(deferredStructureRead)
            deferredStructureRead = null
            pending.second(readRecentMessages(pending.first, 20))
        }
        var lastMessageLimit = 0
        var lastMessagePage: ChatPageSnapshot? = null
        var visualOnlyMessages = false
        var classifiedTailKind: ChatMessageRowKind? = null
        var greetingVisualDeferralCalls = 0
        var messageContentQuality = MessageContentQuality.VERIFIED
        var messageDirection = ChatMessageDirection.INCOMING
        var persistedChatSamples = 0
        var persistChatSampleResult = 1
        var lastPersistedChatSessionName: String? = "UNSET"
        var lastPersistedBatch: ChatMessageBatch? = null
        var throwOnMessageRead = false
        var messageReadStatuses: List<MessageReadStatus> = emptyList()
        var ocrDebugTextByRowIndex: Map<Int, String>? = null
        var simulateOcrWithoutDebugPayload: Boolean = false
        var inspectionPages: List<ChatPageSnapshot>? = null
        var failNextInspection = false
        var omitMessageTabPositionEvidence = false
        var provideMessageTabPositionEvidence = false
        var sessionRunEnabled = false
        var verifiedMessageWorkAreaNavigationSupported = false
        var messageWorkAreaEntryResult = true
        var messageWorkAreaEntryAttempts = 0
        var captureMessageWorkAreaGestureOutcome = false
        val messageWorkAreaOutcomeCallbacks = ArrayList<(MessageWorkAreaNavigationOutcome) -> Unit>()
        var pageAfterMessageWorkAreaEntry: ChatPageSnapshot? = null
        var resolvedTapBounds: ScreenRect? = null
        var resolvedTapBoundsSequence: List<ScreenRect?>? = null
        var resolveTapBoundsFromCandidate: Boolean = false
        var sessionSwipeViewportResults: List<ScreenRect?>? = null
        var sessionSwipeViewportResolutions = 0
        var sessionTapResolutions = 0
        var sessionListSamples = 0
        var verifiedListMetadataSamples = 0
        var supportVerifiedListMetadata = false
        var deferSessionListSample = false
        var pendingSessionListSample: ((String?) -> Unit)? = null
        var headerValidationDiagnostics = 0
        var lastHeaderValidationDiagnostic: ChatHeaderNodeDiagnostic? = null
        var lastExpectedSessionCandidate: ChatListCandidateSnapshot? = null
        var pageAfterBack: ChatPageSnapshot? = null
        var navigateBackCalls: Int = 0
        var rejectBackAttempts = 0
        var backNoOpAttempts = 0
        var receivedGreetingsWorkflowEnabled: Boolean = false
        var receivedGreetingsIdleSteps: Int = 0
        var receivedGreetingsIdleStepAccepted = true
        var receivedGreetingsNavigationTaskStarts: Int = 0
        var receivedGreetingsCurrentListStartAttempts: Int = 0
        var beginCurrentListResult: Boolean = true
        var manualGreetingsArrivalStatus: ReceivedGreetingsPageArrivalStatus =
            ReceivedGreetingsPageArrivalStatus.NOT_TARGET
        var manualGreetingsArrivalObservations: Int = 0
        var manualGreetingsArrivalStatuses: List<ReceivedGreetingsPageArrivalStatus>? = null
        private var manualGreetingsArrivalIndex: Int = 0
        var receivedGreetingsPageObservations: Int = 0
        var receivedGreetingsPageObservationResult: Boolean = true
        var receivedGreetingsPriorityReturns: Int = 0
        var receivedGreetingsBackAttempts: Int = 0
        var receivedGreetingsConfirmedReturns: Int = 0
        var receivedGreetingsBackDeferred: Boolean = false
        var greetingDetailCompletionCalls = 0
        var greetingDetailSuccessfulCompletions = 0
        var greetingDetailReturnAccepted = true
        var greetingModelFailureDeferralCalls = 0
        var greetingModelFailureDeferralAccepted = true
        var greetingSendJournalAccepted = true
        var greetingSendJournalWrites = 0
        var receivedGreetingsTraversalStatusValue: ReceivedGreetingsTraversalStatus =
            ReceivedGreetingsTraversalStatus.UNKNOWN
        var greetingAwaitingSafeTargetEvidenceOnly = false
        var receivedGreetingsContactIdentity: ContactRowIdentity? = null
        var receivedGreetingsRowKeyHash: String? = null
        var receivedGreetingsDisplayName: String? = null
        var receivedGreetingsIdentityProfileProof = false
        var receivedGreetingsNavigationEvidencePending = false
        var greetingDetailReturnProof = false
        var receivedGreetingsCheckpointFingerprint: String? = null
        var receivedGreetingsRecoverySyncAccepted: Boolean = false
        var pageAfterReceivedGreetingsReturn: ChatPageSnapshot? = null
        val resolvedTapCandidateNames = ArrayList<String?>()

        override fun beginSessionManagement(): String? = if (sessionRunEnabled) "test-run" else null
        override fun hasPendingIdentityReturnReinspectionRequest(): Boolean = pendingIdentityReturnReinspection
        override fun consumeIdentityReturnReinspectionRequest(): Boolean =
            pendingIdentityReturnReinspection.also { pendingIdentityReturnReinspection = false }
        override fun observeContactIdentityCapture(candidate: ChatListCandidateSnapshot): ContactIdentityCaptureOutcome {
            identityCaptureRequests++
            return identityCaptureOutcomeOverride
                ?: super<ChatSessionManagementPort>.observeContactIdentityCapture(candidate)
        }
        override fun resolveChatDetailSearchSwipeViewport(snapshot: ChatPageSnapshot, observedListBounds: ScreenRect): ScreenRect? =
            detailSearchViewport
        override fun supportsObservedPrivateChatIdentityCapture(): Boolean = observedDetailIdentityEnabled
        override fun observeContactIdentityCapture(target: ObservedPrivateChatIdentityTarget): ContactIdentityCaptureOutcome {
            observedDetailTarget = target
            return observedDetailOutcome
        }
        override fun hasObservedPrivateChatIdentityReturn(target: ObservedPrivateChatIdentityTarget): Boolean =
            observedDetailTarget == target && observedDetailReturnPending
        override fun consumeObservedPrivateChatIdentityReturn(target: ObservedPrivateChatIdentityTarget): Boolean =
            hasObservedPrivateChatIdentityReturn(target).also { if (it) observedDetailReturnPending = false }
        override fun cancelObservedPrivateChatIdentityCapture(target: ObservedPrivateChatIdentityTarget) {
            if (observedDetailTarget == target) {
                observedDetailTarget = null
                observedDetailReturnPending = false
            }
        }
        override fun finishSessionManagement(): String? = "test-run.zip"
        override fun persistVerifiedSessionListMetadata(snapshot: ChatPageSnapshot): Boolean {
            if (!supportVerifiedListMetadata) return false
            verifiedListMetadataSamples++
            sessionListSamples++
            return true
        }
        override fun captureSessionListSample(snapshot: ChatPageSnapshot, onComplete: (String?) -> Unit) {
            sessionListSamples++
            if (deferSessionListSample) pendingSessionListSample = onComplete else onComplete(null)
        }
        override fun resolveSessionTapBounds(snapshot: ChatPageSnapshot, candidate: ChatListCandidateSnapshot): ScreenRect? {
            sessionTapResolutions++
            resolvedTapCandidateNames += candidate.nameText
            val sequence = resolvedTapBoundsSequence
            return if (sequence != null) sequence.getOrNull(sessionTapResolutions - 1)
                else if (resolveTapBoundsFromCandidate) candidate.rowBounds else resolvedTapBounds
        }
        override fun resolveSessionListSwipeViewport(snapshot: ChatPageSnapshot): ScreenRect? {
            val sequence = sessionSwipeViewportResults
            val index = sessionSwipeViewportResolutions++
            return if (sequence == null) {
                snapshot.chatListViewport
            } else {
                sequence.getOrNull(index) ?: if (index >= sequence.size) sequence.lastOrNull() else null
            }
        }
        override fun persistChatSample(snapshot: ChatPageSnapshot, batch: ChatMessageBatch, sessionName: String?): Int {
            persistedChatSamples++
            lastPersistedChatSessionName = sessionName
            lastPersistedBatch = batch
            return persistChatSampleResult
        }
        override fun persistChatHeaderValidationDiagnostic(
            snapshot: ChatPageSnapshot,
            expectedSessionName: String?,
            matched: Boolean,
            expectedCandidate: ChatListCandidateSnapshot?
        ) {
            headerValidationDiagnostics++
            lastHeaderValidationDiagnostic = snapshot.chatHeaderDiagnostic
            lastExpectedSessionCandidate = expectedCandidate
        }
        override fun navigateBackToSessionList(): GlobalActionEvidence {
            navigateBackCalls++
            if (navigateBackCalls <= rejectBackAttempts)
                return GlobalActionEvidence(ActionDispatchFact.NOT_DISPATCHED, "TEST_BACK_NOT_DISPATCHED")
            if (navigateBackCalls > backNoOpAttempts) pageAfterBack?.let { page = it }
            return GlobalActionEvidence(ActionDispatchFact.PLATFORM_ACCEPTED, "TEST_BACK_ACCEPTED")
        }

        override fun supportsTargetPackage(packageName: String): Boolean = packageName == "com.immomo.momo"
        override fun supportsVerifiedMessageWorkAreaNavigation(): Boolean =
            verifiedMessageWorkAreaNavigationSupported
        override fun ensureMessageWorkArea(): Boolean {
            messageWorkAreaEntryAttempts++
            if (messageWorkAreaEntryResult) pageAfterMessageWorkAreaEntry?.let { page = it }
            return messageWorkAreaEntryResult
        }
        override fun ensureMessageWorkArea(
            onGestureOutcome: (MessageWorkAreaNavigationOutcome) -> Unit
        ): Boolean {
            val accepted = ensureMessageWorkArea()
            if (accepted && captureMessageWorkAreaGestureOutcome) {
                messageWorkAreaOutcomeCallbacks += onGestureOutcome
            }
            return accepted
        }
        override fun supportsReceivedGreetingsIdleWorkflow(): Boolean = receivedGreetingsWorkflowEnabled
        override fun beginReceivedGreetingsNavigationTask() {
            receivedGreetingsNavigationTaskStarts++
        }
        override fun performReceivedGreetingsIdleStep(): Boolean {
            receivedGreetingsIdleSteps++
            return receivedGreetingsIdleStepAccepted
        }
        override fun observeManuallyOpenedReceivedGreetingsPage(): ReceivedGreetingsPageArrivalStatus {
            manualGreetingsArrivalObservations++
            val sequence = manualGreetingsArrivalStatuses
            return sequence?.getOrNull(manualGreetingsArrivalIndex++) ?: manualGreetingsArrivalStatus
        }
        override fun beginReceivedGreetingsTaskFromCurrentList(): Boolean {
            receivedGreetingsCurrentListStartAttempts++
            return beginCurrentListResult
        }
        override fun observeReceivedGreetingsPage(): Boolean {
            receivedGreetingsPageObservations++
            return receivedGreetingsPageObservationResult
        }
        var entryNavigationPending = false
        var entryCardNavigationEvidence: String? = null
        var entryCardNavigationEvidenceProvider: (() -> String?)? = null
        override fun receivedGreetingsEntryCardNavigationEvidence(snapshot: ChatPageSnapshot): String? =
            if (snapshot.activityClass.endsWith(".NewSayHiCardActivity") && snapshot.pageKind == ChatPageKind.NON_CHAT &&
                snapshot.packageName == "com.immomo.momo") {
                val provider = entryCardNavigationEvidenceProvider
                if (provider == null) entryCardNavigationEvidence else provider()
            } else null
        override fun isReceivedGreetingsEntryNavigationPending(): Boolean = entryNavigationPending
        override fun receivedGreetingsTraversalStatus(): ReceivedGreetingsTraversalStatus =
            receivedGreetingsTraversalStatusValue
        override fun isReceivedGreetingsWaitingForSafeTargetEvidence(): Boolean =
            greetingAwaitingSafeTargetEvidenceOnly
        override fun receivedGreetingsCurrentContactIdentity(): ContactRowIdentity? =
            receivedGreetingsContactIdentity
        override fun receivedGreetingsCurrentRowKeyHash(): String? = receivedGreetingsRowKeyHash
        override fun receivedGreetingsCurrentDisplayName(): String? = receivedGreetingsDisplayName
        override fun persistReceivedGreetingConfirmedSend(confirmationId: String): Boolean {
            greetingSendJournalWrites++
            return greetingSendJournalAccepted && confirmationId.isNotBlank()
        }
        override fun deferReceivedGreetingAfterUnreadableContent(): Boolean {
            greetingVisualDeferralCalls++
            return greetingDetailReturnAccepted
        }
        override fun deferReceivedGreetingAfterModelFailure(): Boolean {
            greetingModelFailureDeferralCalls++
            return greetingModelFailureDeferralAccepted && greetingDetailReturnAccepted
        }
        override fun completeReceivedGreetingDetailInspection(success: Boolean): Boolean {
            greetingDetailCompletionCalls++
            if (!greetingDetailReturnAccepted) return false
            if (success) greetingDetailSuccessfulCompletions++
            return true
        }
        override fun isReceivedGreetingsNavigationAwaitingPageEvidence(snapshot: ChatPageSnapshot): Boolean =
            receivedGreetingsNavigationEvidencePending &&
                snapshot.packageName == "com.immomo.momo" &&
                (snapshot.pageKind == ChatPageKind.NON_CHAT || snapshot.pageKind == ChatPageKind.UNKNOWN ||
                    snapshot.pageKind == ChatPageKind.CHAT_DETAIL_CANDIDATE)
        override fun isReceivedGreetingsIdentityProfileNavigationActive(snapshot: ChatPageSnapshot): Boolean =
            receivedGreetingsIdentityProfileProof &&
                snapshot.packageName == "com.immomo.momo" &&
                snapshot.activityClass == "com.immomo.momo.personalprofile.presentation.activity.PersonalProfileActivityK" &&
                snapshot.pageKind == ChatPageKind.NON_CHAT
        override fun isReceivedGreetingsDetailReturnNavigationActive(source: ChatPageSnapshot): Boolean =
            greetingDetailReturnProof && greetingDetailCompletionCalls > 0 &&
                source.pageKind == ChatPageKind.CHAT_DETAIL_CANDIDATE
        override fun receivedGreetingsRecoveryFingerprint(): String? =
            receivedGreetingsCheckpointFingerprint
        override fun receivedGreetingsCompletionReturnSourceFingerprint(): String? =
            receivedGreetingsCheckpointFingerprint ?: page.takeIf {
                it.pageKind == ChatPageKind.NON_CHAT &&
                    it.activityClass.contains("NewSayHi")
            }?.let { "test-greeting-source:${it.windowGeneration}" }
        override fun synchronizeReceivedGreetingsRecoveryConfirmation(): Boolean =
            receivedGreetingsRecoverySyncAccepted
        override fun returnFromReceivedGreetingsForPriorityCheck(): ReceivedGreetingsBackResult {
            receivedGreetingsBackAttempts++
            if (receivedGreetingsBackDeferred) return ReceivedGreetingsBackResult.GESTURE_IN_FLIGHT
            if (receivedGreetingsPriorityReturns > receivedGreetingsConfirmedReturns) {
                return ReceivedGreetingsBackResult.WAITING_FOR_PAGE_CONFIRMATION
            }
            receivedGreetingsPriorityReturns++
            pageAfterReceivedGreetingsReturn?.let { page = it }
            return ReceivedGreetingsBackResult.BACK_SUBMITTED
        }
        var greetingVerifiedReturnReceipts: List<String> = emptyList()
        override fun consumeReceivedGreetingsVerifiedReturnReceipts(): List<String> =
            greetingVerifiedReturnReceipts.also { greetingVerifiedReturnReceipts = emptyList() }
        var lastGreetingsReturnPreservedTraversal = false
        var greetingReturnConfirmationAccepted = true
        var greetingReturnConfirmationAttempts = 0
        override fun confirmReceivedGreetingsCompletionReturn(preserveTraversal: Boolean): Boolean {
            greetingReturnConfirmationAttempts++
            if (!greetingReturnConfirmationAccepted) return false
            lastGreetingsReturnPreservedTraversal = preserveTraversal
            receivedGreetingsConfirmedReturns++
            return true
        }

        override fun inspectChatPage(): ChatPageSnapshot {
            fullInspections++
            if (failNextInspection) {
                failNextInspection = false
                error("test transient page inspection failure")
            }
            val snapshot = inspectionPages?.getOrNull(fullInspections - 1) ?: page
            if (!provideMessageTabPositionEvidence || omitMessageTabPositionEvidence ||
                !snapshot.hasChatTab ||
                snapshot.sessionListNavigationTarget != null
            ) return snapshot
            // The synthetic Message-tab anchor must belong to the exact same Android window
            // as the freshly extracted inbox row. Never invent a second window identity here.
            val navigationWindow = snapshot.chatListCandidates.firstOrNull()?.rowTarget?.window
                ?: snapshot.messageListTarget?.window
                ?: snapshot.inputFieldTarget?.window
                ?: return snapshot
            return snapshot.copy(
                screenBounds = snapshot.screenBounds ?: ScreenRect(0, 0, 720, 1600),
                sessionListNavigationTarget = SessionListNavigationTarget(
                    nodeTarget = NodeTarget(
                        window = navigationWindow,
                        path = NodePath(listOf(0, 2, 1)),
                        expectedViewId = "com.immomo.momo:id/maintab_layout_chat",
                        expectedClassName = "android.widget.FrameLayout"
                    ),
                    bounds = ScreenRect(288, 1486, 432, 1600)
                )
            )
        }

        override fun refreshKnownChatRegions(previous: ChatPageSnapshot): ChatRegionSnapshot {
            regionRefreshes++
            lastRefreshInput = previous
            return regionResult
        }

        override fun readRecentMessagesStructureAsync(
            page: ChatPageSnapshot,
            limit: Int,
            onResult: (ChatMessageBatch) -> Unit
        ) {
            if (deferNextStructureRead) {
                deferNextStructureRead = false
                deferredStructureRead = page to onResult
            } else if (simulateStructureThenOcr) {
                // Emulate Momo's pre-identity structure phase: OCR targets exist,
                // but the screenshot/recognizer must not be invoked yet.
                onResult(readRecentMessages(page, limit).copy(
                    ocrAttempted = false,
                    ocrRecognizedTargetCount = 0,
                    ocrFailedTargetCount = 0,
                    ocrDebugTextByRowIndex = null,
                    ocrTokensByRowIndex = emptyMap(),
                    ocrTextProjectionsByRowIndex = emptyMap()
                ))
            } else {
                val structural = readRecentMessages(page, limit).copy(
                    ocrAttempted = false,
                    ocrAttemptedTargetCount = 0,
                    ocrRecognizedTargetCount = 0,
                    ocrFailedTargetCount = 0,
                    ocrDebugTextByRowIndex = null,
                    ocrTokensByRowIndex = emptyMap(),
                    ocrTextProjectionsByRowIndex = emptyMap()
                )
                onResult(structural)
            }
        }

        override fun readRecentMessagesAsync(
            page: ChatPageSnapshot,
            limit: Int,
            onResult: (ChatMessageBatch) -> Unit
        ) {
            ocrAsyncReadRequests++
            if (invalidateNextOcrRead) {
                invalidateNextOcrRead = false
                onResult(readRecentMessages(page, limit).copy(
                    status = MessageReadStatus.WINDOW_STALE,
                    windowSessionKey = null, messages = emptyList(),
                    ocrAttempted = false, ocrTargets = emptyList(),
                    messageListUnavailableReason = "OCR_READ_INVALIDATED",
                    ocrDebugTextByRowIndex = null
                ))
            } else if (deferNextOcrAdmission) {
                deferNextOcrAdmission = false
                onResult(readRecentMessages(page, limit).copy(
                    ocrAdmissionDeferred = true, ocrAttempted = false,
                    ocrAttemptedTargetCount = 0, ocrRecognizedTargetCount = 0, ocrFailedTargetCount = 0,
                    messages = emptyList(), ocrDebugTextByRowIndex = null
                ))
            } else if (deferNextOcrRead) {
                deferNextOcrRead = false
                deferredOcrRead = page to onResult
            } else {
                onResult(readRecentMessages(page, limit))
            }
        }

        override fun readRecentMessagesAsync(
            page: ChatPageSnapshot,
            limit: Int,
            isRequestCurrent: () -> Boolean,
            onResult: (ChatMessageBatch) -> Unit
        ) {
            if (isRequestCurrent()) readRecentMessagesAsync(page, limit, onResult)
        }

        override fun readRecentMessagesForSendConfirmationAsync(
            page: ChatPageSnapshot,
            limit: Int,
            isRequestCurrent: () -> Boolean,
            confirmedBaselineObservationId: String?,
            onResult: (ChatMessageBatch) -> Unit
        ) {
            if (isRequestCurrent()) readRecentMessagesAsync(page, limit, isRequestCurrent, onResult)
        }

        override fun readRecentMessages(page: ChatPageSnapshot, limit: Int): ChatMessageBatch {
            messageReads++
            lastMessagePage = page
            lastMessageLimit = limit
            check(!throwOnMessageRead) { "test adapter failure" }
            detailSearchBatchOverride?.invoke(page)?.let { return it }
            val message = ChatMessage(
                id = "fake-message-id",
                direction = messageDirection,
                type = if (visualOnlyMessages) ChatMessageType.IMAGE else ChatMessageType.TEXT,
                content = if (visualOnlyMessages) null else if (classifiedTailKind != null)
                    ocrDebugTextByRowIndex?.get(1) ?: "PRIVATE_CHAT_BODY_SENTINEL"
                else "PRIVATE_CHAT_BODY_SENTINEL",
                bounds = ScreenRect(10, 20, 300, 80),
                directionEvidence = DirectionEvidence.BUBBLE_GEOMETRY,
                contentQuality = if (visualOnlyMessages) MessageContentQuality.AMBIGUOUS else messageContentQuality,
                observationRowIndex = if (visualOnlyMessages || classifiedTailKind != null) 1 else null
            )
            // These two classified-tail scenarios emulate real OCR evidence, not just the
            // legacy debug string and VERIFIED flag. Keep other fixture callers unchanged.
            val classifiedOcrText = ocrDebugTextByRowIndex?.get(1)
                ?.takeIf { classifiedTailKind != null && message.type == ChatMessageType.TEXT &&
                    it == message.content && it.isNotBlank() }
            val classifiedTokens = classifiedOcrText?.let { text ->
                listOf(OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.RECOGNIZED,
                    text, OcrTokenSource.OCR_LINE, 0, OcrContentRect(0, 0, 240, 30)))
            }
            val classifiedProjection = classifiedOcrText?.let { text ->
                OcrTextProjection(text, OcrTextProjectionStatus.COMPLETE, listOf(0), emptyList())
            }
            return ChatMessageBatch(
                status = messageReadStatuses.getOrNull(messageReads - 1) ?: MessageReadStatus.SUCCESS,
                windowSessionKey = page.messageListTarget?.window?.let { window ->
                    page.conversationIdentityKey()?.let { conversation ->
                        "${window.packageName}|${window.windowId}|${window.generation}|conversation=$conversation"
                    }
                },
                messages = if (messageReadStatuses.getOrNull(messageReads - 1) ==
                    MessageReadStatus.MESSAGE_LIST_UNAVAILABLE
                ) emptyList() else listOf(message),
                scannedRowCount = 3,
                candidateRowCount = 1,
                truncated = false,
                capturedAtMillis = if (visualOnlyMessages) messageReads.toLong() else 1L,
                completeTailRowBounds = if (visualOnlyMessages) message.bounds else null,
                ocrTargets = if (ocrDebugTextByRowIndex == null && !simulateOcrWithoutDebugPayload) emptyList() else listOf(
                    ChatMessageOcrTarget(
                        rowIndex = 1,
                        rowBounds = ScreenRect(10, 20, 300, 80),
                        bodyBounds = ScreenRect(20, 25, 280, 70),
                        bubbleBounds = ScreenRect(10, 20, 300, 80),
                        avatarBounds = ScreenRect(10, 20, 50, 60)
                    )
                ),
                ocrAttempted = ocrDebugTextByRowIndex != null || simulateOcrWithoutDebugPayload,
                ocrRecognizedTargetCount = ocrDebugTextByRowIndex?.values?.count(String::isNotBlank) ?: 0,
                ocrFailedTargetCount = if (ocrDebugTextByRowIndex == null && !simulateOcrWithoutDebugPayload) 0 else {
                    (1 - (ocrDebugTextByRowIndex?.values?.count(String::isNotBlank) ?: 0)).coerceAtLeast(0)
                },
                ocrDebugTextByRowIndex = ocrDebugTextByRowIndex,
                ocrTokensByRowIndex = classifiedTokens?.let { mapOf(1 to it) }.orEmpty(),
                ocrTextProjectionsByRowIndex = classifiedProjection?.let { mapOf(1 to it) }.orEmpty(),
                rowClassifications = classifiedTailKind?.let { kind ->
                    listOf(
                        ChatMessageRowClassification(1, message.bounds, ChatMessageRowKind.CHAT_MESSAGE,
                            ChatMessageRowReason.FORMAL_MESSAGE_BODY, contentType = message.type,
                            direction = message.direction, directionEvidence = message.directionEvidence,
                            contentQuality = message.contentQuality),
                        ChatMessageRowClassification(2, ScreenRect(10, 90, 300, 150), kind,
                            if (kind == ChatMessageRowKind.NON_MESSAGE) ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP
                            else ChatMessageRowReason.UNRECOGNIZED_STRUCTURE)
                    )
                }.orEmpty()
            )
        }
    }

    private class DeferredChatPort : ChatPagePort, ChatMessagePort, ChatSessionManagementPort {
        private val delegate = FakeChatPort()
        var page: ChatPageSnapshot
            get() = delegate.page
            set(value) { delegate.page = value }
        var fullInspections: Int = 0
            private set
        var ocrDebugTextByRowIndex: Map<Int, String>?
            get() = delegate.ocrDebugTextByRowIndex
            set(value) { delegate.ocrDebugTextByRowIndex = value }
        private data class PendingRead(
            val snapshot: ChatPageSnapshot,
            val isRequestCurrent: () -> Boolean,
            val onResult: (ChatMessageBatch) -> Unit,
            val read: () -> ChatMessageBatch
        )
        private val pendingReads = ArrayList<PendingRead>()
        val asyncReadRequests: Int get() = pendingReads.size

        override fun beginSessionManagement(): String? = delegate.beginSessionManagement()
        override fun finishSessionManagement(): String? = delegate.finishSessionManagement()
        override fun captureSessionListSample(snapshot: ChatPageSnapshot, onComplete: (String?) -> Unit) =
            delegate.captureSessionListSample(snapshot, onComplete)
        override fun resolveSessionTapBounds(snapshot: ChatPageSnapshot, candidate: ChatListCandidateSnapshot): ScreenRect? =
            delegate.resolveSessionTapBounds(snapshot, candidate)
        override fun persistChatSample(snapshot: ChatPageSnapshot, batch: ChatMessageBatch, sessionName: String?): Int =
            delegate.persistChatSample(snapshot, batch, sessionName)
        override fun navigateBackToSessionList(): GlobalActionEvidence = delegate.navigateBackToSessionList()

        override fun supportsTargetPackage(packageName: String): Boolean =
            delegate.supportsTargetPackage(packageName)

        override fun inspectChatPage(): ChatPageSnapshot {
            fullInspections++
            return delegate.inspectChatPage()
        }

        override fun refreshKnownChatRegions(previous: ChatPageSnapshot): ChatRegionSnapshot =
            delegate.refreshKnownChatRegions(previous)

        override fun readRecentMessages(page: ChatPageSnapshot, limit: Int): ChatMessageBatch =
            delegate.readRecentMessages(page, limit)

        override fun readRecentMessagesStructureAsync(
            page: ChatPageSnapshot,
            limit: Int,
            onResult: (ChatMessageBatch) -> Unit
        ) {
            pendingReads += PendingRead(page, { true }, onResult, {
                var result: ChatMessageBatch? = null
                delegate.readRecentMessagesStructureAsync(page, limit) { result = it }
                requireNotNull(result)
            })
        }

        override fun readRecentMessagesAsync(
            page: ChatPageSnapshot,
            limit: Int,
            onResult: (ChatMessageBatch) -> Unit
        ) {
            pendingReads += PendingRead(page, { true }, onResult) { delegate.readRecentMessages(page, limit) }
        }

        override fun readRecentMessagesAsync(
            page: ChatPageSnapshot,
            limit: Int,
            isRequestCurrent: () -> Boolean,
            onResult: (ChatMessageBatch) -> Unit
        ) {
            if (isRequestCurrent()) pendingReads += PendingRead(page, isRequestCurrent, onResult) {
                delegate.readRecentMessages(page, limit)
            }
        }

        override fun readRecentMessagesForSendConfirmationAsync(
            page: ChatPageSnapshot,
            limit: Int,
            isRequestCurrent: () -> Boolean,
            confirmedBaselineObservationId: String?,
            onResult: (ChatMessageBatch) -> Unit
        ) {
            delegate.readRecentMessagesForSendConfirmationAsync(
                page, limit, isRequestCurrent, confirmedBaselineObservationId
            ) { result -> if (isRequestCurrent()) onResult(result) }
        }

        fun completeRead(index: Int = pendingReads.lastIndex) {
            val pending = pendingReads.getOrNull(index) ?: error("No deferred message read at index=$index")
            if (pending.isRequestCurrent()) pending.onResult(pending.read())
        }
    }


}

internal class SharedRuntimeTestScheduler : TaskScheduler {
    private data class Entry(val delay: Long, val block: () -> Unit, var cancelled: Boolean = false)
    private val entries = ArrayList<Entry>()
    var rejectNextSchedule = false

    override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
        if (rejectNextSchedule) {
            rejectNextSchedule = false
            throw java.util.concurrent.RejectedExecutionException("controlled test rejection")
        }
        val entry = Entry(delayMillis, task)
        entries += entry
        return ScheduledTask { entry.cancelled = true }
    }

    fun pendingCount(): Int = entries.count { !it.cancelled }
    fun shortestPendingDelay(): Long? = entries.filterNot { it.cancelled }.minOfOrNull { it.delay }
    fun pendingCallback(delayMillis: Long): () -> Unit =
        entries.first { !it.cancelled && it.delay == delayMillis }.block
    fun pendingCallbacks(): List<() -> Unit> = entries.filterNot { it.cancelled }.map { it.block }

    fun nextDelay(): Long = entries.firstOrNull { !it.cancelled }?.delay ?: -1L
    fun hasPendingDelay(delayMillis: Long): Boolean =
        entries.any { !it.cancelled && it.delay == delayMillis }

    fun runNext() {
        val entry = entries.firstOrNull { !it.cancelled } ?: error("No pending task")
        entry.cancelled = true
        entry.block()
    }

    /** New recovery tests model delay ordering; the legacy FIFO fixture remains unchanged. */
    fun runNextShortestDelay() {
        val entry = entries.filterNot { it.cancelled }.minByOrNull { it.delay }
            ?: error("No pending task")
        entry.cancelled = true
        entry.block()
    }

    fun runNextWithDelay(delayMillis: Long) {
        while (entries.none { !it.cancelled && it.delay == delayMillis }) {
            val prerequisite = entries.firstOrNull {
                !it.cancelled && it.delay <= delayMillis && it.delay in setOf(0L, 180L)
            } ?: error("No pending task with delay=$delayMillis")
            prerequisite.cancelled = true
            prerequisite.block()
        }
        val entry = entries.firstOrNull { !it.cancelled && it.delay == delayMillis }
            ?: error("No pending task with delay=$delayMillis")
        entry.cancelled = true
        entry.block()
    }
}
