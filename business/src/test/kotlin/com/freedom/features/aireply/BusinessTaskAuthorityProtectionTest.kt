package com.freedom.features.aireply
import com.freedom.features.aireply.receivedgreetings.ReceivedGreetingsTaskController
import com.freedom.features.aireply.receivedgreetings.ReceivedGreetingsTaskFlowController

import com.freedom.features.aireply.shared.task.AiReplyTaskLeaseOwner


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

/** Focused lease/startup regression coverage for the received-greetings handoff. */
class TaskLeaseLifecycleVerificationTest {
    @Test
    fun unsupportedAdapterStopsBeforeNavigationAndDoesNotStartTask() {
        val port = FakePagePort().apply { workflowSupported = false }
        val flow = flow(port)
        assertTrue(flow.claimOwnership("test"))

        assertEquals(
            ReceivedGreetingsTaskFlowController.StartResult.NOT_SUPPORTED,
            flow.beginNavigationTask()
        )
        assertFalse(flow.isActive)
        assertEquals(0, port.navigationStarts)
    }

    @Test
    fun automaticNavigationFailureDoesNotMarkTaskStarted() {
        val port = FakePagePort().apply { navigationThrows = true }
        val flow = flow(port)
        assertTrue(flow.claimOwnership("test"))

        assertEquals(
            ReceivedGreetingsTaskFlowController.StartResult.START_FAILED,
            flow.beginNavigationTask()
        )
        assertFalse(flow.isActive)
        assertEquals(1, port.navigationStarts)
    }

    @Test
    fun manualTakeoverFailureDoesNotMarkTaskStarted() {
        val port = FakePagePort().apply { currentListStartAccepted = false }
        val flow = flow(port)
        assertTrue(flow.claimOwnership("test"))

        assertEquals(
            ReceivedGreetingsTaskFlowController.StartResult.START_FAILED,
            flow.beginFromConfirmedList()
        )
        assertFalse(flow.isActive)
        assertEquals(1, port.currentListStarts)
    }

    @Test
    fun firstTraversalFailureKeepsTheLeaseForRecoveryWithoutMarkingCompletion() {
        val port = FakePagePort().apply { idleStepAccepted = false }
        val flow = flow(port)
        assertTrue(flow.claimOwnership("test"))
        assertEquals(
            ReceivedGreetingsTaskFlowController.StartResult.STARTED,
            flow.beginFromConfirmedList()
        )

        assertFalse(flow.performInitialIdleStep())
        assertTrue(flow.isActive)
        assertTrue(flow.ownsTask())
    }

    @Test
    fun normalCompletionReleasesTheExactGreetingsLease() {
        val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        val ownership = AiReplyTaskLeaseOwner(coordinator, { 1L }, {})
        ownership.beginRun(1L)
        val flow = ReceivedGreetingsTaskFlowController(ownership, FakePagePort())
        assertTrue(flow.claimOwnership("test"))
        flow.markStarted()
        flow.requestExhaustedReturn()
        assertTrue(flow.isActive)
        assertTrue(flow.awaitingNormalInboxAfterReturn)
        assertTrue(flow.ownsTask())
        assertEquals(ReceivedGreetingsTaskController.TASK_ID, coordinator.activeTaskId())

        assertEquals(ReceivedGreetingsBackResult.BACK_SUBMITTED, flow.returnForPriorityCheck())
        flow.markReturnRequested()
        assertTrue(flow.isActive)
        assertTrue(flow.returnRequested)
        assertTrue(flow.ownsTask())

        assertFalse(flow.finishVerifiedHandoff())
        assertTrue(flow.ownsTask())
        assertTrue(flow.confirmCompletionReturn())
        assertTrue(flow.finishVerifiedHandoff())
        assertFalse(flow.isActive)
        assertFalse(flow.awaitingNormalInboxAfterReturn)
        assertFalse(flow.returnRequested)

        assertTrue(flow.releaseOwnership("completed"))
        assertFalse(flow.ownsTask())
        assertNull(coordinator.activeTaskId())
    }

    @Test
    fun staleLeaseFromAnOlderGenerationCannotAdvanceTheNewTask() {
        val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        val old = requireNotNull(coordinator.tryAcquire("old", 1L))
        val current = requireNotNull(coordinator.tryAcquire("new", 2L))

        assertFalse(coordinator.isCurrent(old))
        assertTrue(coordinator.isCurrent(current))
        assertEquals("new", coordinator.activeTaskId())
    }

    @Test
    fun releasedLeaseRejectsLateEventFromTheOldTask() {
        val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        val ownership = AiReplyTaskLeaseOwner(coordinator, { 1L }, {})
        ownership.beginRun(1L)
        val flow = ReceivedGreetingsTaskFlowController(ownership, FakePagePort())
        assertTrue(flow.claimOwnership("test"))
        assertTrue(flow.releaseOwnership("old task stopped"))

        assertFalse(flow.ownsTask())
        assertFalse(flow.performInitialIdleStep())
        assertNull(coordinator.activeTaskId())
    }

    @Test
    fun duplicateStartDuringRecoveryIsIdempotent() {
        val port = FakePagePort()
        val flow = flow(port)
        assertTrue(flow.claimOwnership("test"))
        assertEquals(
            ReceivedGreetingsTaskFlowController.StartResult.STARTED,
            flow.beginNavigationTask()
        )

        assertEquals(
            ReceivedGreetingsTaskFlowController.StartResult.STARTED,
            flow.beginNavigationTask()
        )
        assertEquals(1, port.navigationStarts)
    }

    @Test
    fun transferredLeaseAllowsPrivateMessagesToResumeAfterGreetingsReturn() {
        val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        val ownership = AiReplyTaskLeaseOwner(coordinator, { 1L }, {})
        ownership.beginRun(1L)
        val greetings = ReceivedGreetingsTaskController(ownership)
        val privateMessages = PrivateMessagesTaskController(ownership)
        assertTrue(greetings.claimOwnership("greetings"))

        assertTrue(privateMessages.claimOwnership("returned normal inbox"))
        assertFalse(greetings.ownsTask())
        assertTrue(privateMessages.ownsTask())
        assertEquals(PrivateMessagesTaskController.TASK_ID, coordinator.activeTaskId())
    }

    private fun flow(port: FakePagePort): ReceivedGreetingsTaskFlowController {
        val ownership = AiReplyTaskLeaseOwner(
            TaskCoordinator(UiOperationOwnershipCoordinator()),
            { 1L },
            {}
        )
        ownership.beginRun(1L)
        return ReceivedGreetingsTaskFlowController(ownership, port)
    }

    private class FakePagePort : ChatPagePort, ReceivedGreetingsPagePort {
        var workflowSupported = true
        var navigationThrows = false
        var currentListStartAccepted = true
        var idleStepAccepted = true
        var navigationStarts = 0
        var currentListStarts = 0

        override fun supportsTargetPackage(packageName: String): Boolean = true
        override fun inspectChatPage(): ChatPageSnapshot = error("not used")
        override fun refreshKnownChatRegions(previous: ChatPageSnapshot): ChatRegionSnapshot = error("not used")
        override fun supportsReceivedGreetingsIdleWorkflow(): Boolean = workflowSupported
        override fun beginReceivedGreetingsNavigationTask() {
            navigationStarts++
            if (navigationThrows) error("navigation failure")
        }
        override fun performReceivedGreetingsIdleStep(): Boolean = idleStepAccepted
        override fun beginReceivedGreetingsTaskFromCurrentList(): Boolean {
            currentListStarts++
            return currentListStartAccepted
        }
        override fun observeManuallyOpenedReceivedGreetingsPage(): ReceivedGreetingsPageArrivalStatus =
            ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED
        override fun observeReceivedGreetingsPage(): Boolean = true
        override fun receivedGreetingsTraversalStatus(): ReceivedGreetingsTraversalStatus =
            ReceivedGreetingsTraversalStatus.SCANNING
        override fun returnFromReceivedGreetingsForPriorityCheck(): ReceivedGreetingsBackResult =
            ReceivedGreetingsBackResult.BACK_SUBMITTED
        override fun completeReceivedGreetingDetailInspection(success: Boolean): Boolean = true
    }
}
