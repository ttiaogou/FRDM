package com.freedom.features.aireply

import com.freedom.features.aireply.shared.recovery.AndroidRecoveryExecutionGate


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
import com.freedom.features.aireply.ports.ChatRegionSnapshot
import com.freedom.features.aireply.ports.ChatSessionManagementPort
import com.freedom.features.aireply.ports.ContactIdentityCaptureOutcome
import com.freedom.features.aireply.ports.ContactIdentityCaptureRequestResult
import com.freedom.features.aireply.ports.MessageWorkAreaNavigationOutcome
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRecord
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRepository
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

class AndroidRecoveryExecutionGateTest {
    private val pkg = "com.immomo.momo"
    private val activity = "com.immomo.momo.maintab.MaintabActivity"
    private val anchor = NodeTarget(WindowRef(pkg, activity, 8L, 116), NodePath(listOf(1)))
    private fun page() = ChatPageSnapshot(
        packageName = pkg, activityClass = activity, pageKind = ChatPageKind.CHAT_LIST,
        scannedNodeCount = 20, editableInputCount = 0, messageListCount = 1,
        sendActionCount = 0, messageRelatedViewIdCount = 1, hasChatTab = true,
        messageListTarget = anchor, inputFieldTarget = null, windowGeneration = 8L
    )
    private fun ready() = TargetAppReadinessSnapshot(
        status = TargetAppReadinessStatus.READY,
        targetPackage = pkg, foregroundPackage = pkg, activityClass = activity,
        runMode = RunMode.AI_REPLY, windowId = 116, pageGeneration = 8L
    )

    @Test
    fun activeReadyWindowAndRouteMayContinueToBusinessDoubleVerification() {
        assertTrue(AndroidRecoveryExecutionGate.assess(page(), pkg, ready()).allowed)
    }

    @Test
    fun startingAndBlockedCanNeverReleaseTheCheckpoint() {
        for (status in listOf(
            TargetAppReadinessStatus.UNKNOWN, TargetAppReadinessStatus.STARTING,
            TargetAppReadinessStatus.BLOCKED
        )) {
            val result = AndroidRecoveryExecutionGate.assess(page(), pkg, ready().copy(status = status))
            assertFalse(result.allowed)
            assertEquals("ANDROID_" + status.name, result.reasonCode)
        }
        assertFalse(AndroidRecoveryExecutionGate.assess(page(), pkg, null).allowed)
    }

    @Test
    fun activityOrForegroundChangesInvalidateEarlierReadyStatus() {
        assertFalse(AndroidRecoveryExecutionGate.assess(
            page(), pkg, ready().copy(activityClass = "OtherActivity")
        ).allowed)
        assertFalse(AndroidRecoveryExecutionGate.assess(
            page(), pkg, ready().copy(foregroundPackage = "com.android.settings")
        ).allowed)
        assertFalse(AndroidRecoveryExecutionGate.assess(
            page(), pkg, ready().copy(runMode = RunMode.ACCOUNT_BROWSE)
        ).allowed)
    }

    @Test
    fun changedWindowIdAndGenerationAlwaysRejectReadyFromPreviousWindow() {
        assertEquals("ACTIVE_WINDOW_IDENTITY_CHANGED",
            AndroidRecoveryExecutionGate.assess(page(), pkg, ready().copy(windowId = 117)).reasonCode)
        assertEquals("ACTIVE_WINDOW_IDENTITY_CHANGED",
            AndroidRecoveryExecutionGate.assess(page(), pkg, ready().copy(pageGeneration = 9L)).reasonCode)
    }

    @Test
    fun nodeFreeGreetingsPageStillRequiresTrustedActivityAndLiveAndroidReady() {
        val greetings = page().copy(
            pageKind = ChatPageKind.NON_CHAT, messageListTarget = null,
            windowGeneration = 0L
        )
        assertTrue(AndroidRecoveryExecutionGate.assess(greetings, pkg, ready()).allowed)
        assertFalse(AndroidRecoveryExecutionGate.assess(
            greetings, pkg, ready().copy(activityClass = "")
        ).allowed)
    }
}
