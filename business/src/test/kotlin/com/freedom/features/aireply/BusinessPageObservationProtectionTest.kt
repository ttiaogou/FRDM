package com.freedom.features.aireply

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
import com.freedom.features.aireply.ports.ChatRegionSnapshot
import com.freedom.features.aireply.ports.ChatSessionManagementPort
import com.freedom.features.aireply.ports.ContactIdentityCaptureOutcome
import com.freedom.features.aireply.ports.ContactIdentityCaptureRequestResult
import com.freedom.features.aireply.ports.MessageWorkAreaNavigationOutcome
import com.freedom.features.aireply.ports.MomoSayHiTraversalCheckpointRecord
import com.freedom.features.aireply.ports.MomoSayHiTraversalCheckpointRepository
import com.freedom.features.aireply.ports.ObservedPrivateChatIdentityTarget
import com.freedom.features.aireply.ports.PrivateMessagesTraversalCheckpoint
import com.freedom.features.aireply.ports.PrivateMessagesTraversalCheckpointRepository
import com.freedom.features.aireply.ports.ReceivedGreetingsBackResult
import com.freedom.features.aireply.ports.ReceivedGreetingsPageArrivalStatus
import com.freedom.features.aireply.ports.ReceivedGreetingsTraversalStatus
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

class AiReplyPageObservationSemanticsTest {
    private val semantics = AiReplyPageObservationSemantics()

    @Test
    fun emptyUnknownIsTemporaryUnavailable() {
        val decision = semantics.classify(snapshot(ChatPageKind.UNKNOWN), null, TARGET_PACKAGE)

        assertEquals(ObservationStatus.TEMPORARILY_UNAVAILABLE, decision.status)
    }

    @Test
    fun sameWindowUnknownIsTemporaryUnavailable() {
        val previous = snapshot(ChatPageKind.CHAT_LIST, messageIds = 1)
        val incoming = snapshot(ChatPageKind.UNKNOWN, messageIds = 1)

        val decision = semantics.classify(incoming, previous, TARGET_PACKAGE)

        assertEquals(ObservationStatus.TEMPORARILY_UNAVAILABLE, decision.status)
    }

    @Test
    fun unknownWithDifferentWindowIsConfirmedUnknown() {
        val previous = snapshot(ChatPageKind.CHAT_LIST, generation = 8L, messageIds = 1)
        val incoming = snapshot(ChatPageKind.UNKNOWN, generation = 9L, messageIds = 1)

        val decision = semantics.classify(incoming, previous, TARGET_PACKAGE)

        assertEquals(ObservationStatus.CONFIRMED_UNKNOWN, decision.status)
    }

    @Test
    fun knownPageIsConfirmedPage() {
        val decision = semantics.classify(snapshot(ChatPageKind.CHAT_DETAIL_CANDIDATE), null, TARGET_PACKAGE)

        assertEquals(ObservationStatus.CONFIRMED_PAGE, decision.status)
    }

    private fun snapshot(
        kind: ChatPageKind,
        generation: Long = 8L,
        messageIds: Int = 0
    ) = ChatPageSnapshot(
        packageName = TARGET_PACKAGE,
        activityClass = "com.immomo.momo.maintab.MaintabActivity",
        pageKind = kind,
        scannedNodeCount = 0,
        editableInputCount = 0,
        messageListCount = 0,
        sendActionCount = 0,
        messageRelatedViewIdCount = messageIds,
        hasChatTab = false,
        messageListTarget = null,
        inputFieldTarget = null,
        windowGeneration = generation
    )

    private companion object {
        const val TARGET_PACKAGE = "com.immomo.momo"
    }
}

class MomoInboxPageRecognizerTest {
    private val recognizer = MomoInboxPageRecognizer()

    @Test
    fun mapsOnlyTheExistingChatPageKindsWithoutAddingFingerprintRules() {
        assertEquals(
            MomoInboxPageRecognizer.Page.MESSAGE_LIST,
            recognizer.recognize(snapshot(ChatPageKind.CHAT_LIST))
        )
        assertEquals(
            MomoInboxPageRecognizer.Page.CHAT_DETAIL,
            recognizer.recognize(snapshot(ChatPageKind.CHAT_DETAIL_CANDIDATE))
        )
        assertEquals(
            MomoInboxPageRecognizer.Page.NON_CHAT,
            recognizer.recognize(snapshot(ChatPageKind.NON_CHAT))
        )
        assertEquals(
            MomoInboxPageRecognizer.Page.UNKNOWN,
            recognizer.recognize(snapshot(ChatPageKind.UNKNOWN))
        )
    }

    @Test
    fun conveniencePredicatesMatchTheRecognizedPageOnly() {
        assertTrue(recognizer.isMessageList(snapshot(ChatPageKind.CHAT_LIST)))
        assertTrue(recognizer.isChatDetail(snapshot(ChatPageKind.CHAT_DETAIL_CANDIDATE)))
    }

    private fun snapshot(kind: ChatPageKind) = ChatPageSnapshot(
        packageName = "com.immomo.momo",
        activityClass = "MainActivity",
        pageKind = kind,
        scannedNodeCount = 0,
        editableInputCount = 0,
        messageListCount = 0,
        sendActionCount = 0,
        messageRelatedViewIdCount = 0,
        hasChatTab = false,
        messageListTarget = null,
        inputFieldTarget = null
    )
}

class MomoPageObservationCoordinatorTest {
    @Test
    fun coalescesFullAndRegionSnapshotsThroughOneCoordinator() {
        val scheduler = FakeScheduler()
        var fullInspections = 0
        var regionRefreshes = 0
        val coordinator = createCoordinator(
            scheduler = scheduler,
            statuses = ArrayDeque(listOf(ReceivedGreetingsPageArrivalStatus.NOT_TARGET)),
            runFullInspection = { fullInspections++ },
            runRegionRefresh = { regionRefreshes++ }
        )

        coordinator.signalFullInspection()
        coordinator.signalFullInspection()
        coordinator.signalRegionRefresh()

        assertEquals(2, scheduler.pendingCount())
        assertTrue(coordinator.isFullInspectionPending())
        scheduler.runNextWithDelay(250L)
        assertEquals(1, fullInspections)
        assertEquals(0, regionRefreshes)
        scheduler.runNextWithDelay(450L)
        assertEquals(1, fullInspections)
        assertEquals(1, regionRefreshes)
        assertFalse(coordinator.isFullInspectionPending())
    }

    @Test
    fun centralCoordinatorPreservesBoundedGreetingStabilityRetriesAndConfirmation() {
        val scheduler = FakeScheduler()
        val statuses = ArrayDeque(
            listOf(
                ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING,
                ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED
            )
        )
        var snapshotRequests = 0
        val coordinator = createCoordinator(
            scheduler = scheduler,
            statuses = statuses,

            onFallback = {},
            onSnapshotRequested = { snapshotRequests++ }
        )

        assertEquals(
            ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING,
            coordinator.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING)
        )
        assertEquals(1, scheduler.pendingCount())
        assertEquals(350L, scheduler.nextDelay())

        coordinator.onPageChangeEvent()
        assertEquals(
            ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING,
            coordinator.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING)
        )
        assertEquals(1, scheduler.pendingCount())

        scheduler.runNext()
        assertEquals(1, snapshotRequests)
        assertEquals(
            ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED,
            coordinator.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED)
        )
        assertEquals(0, scheduler.pendingCount())
    }

    private fun assertSingleLowFrequencyFallback(scheduler: FakeScheduler) {
        assertEquals(1, scheduler.pendingCount())
        assertEquals(60_000L, scheduler.nextDelay())
    }

    @Test
    fun unknownPagesUseRecurringLowFrequencyFallbackAndEventsCancelIt() {
        val scheduler = FakeScheduler()
        var fallbackRequests = 0
        val coordinator = createCoordinator(
            scheduler = scheduler,
            statuses = ArrayDeque(listOf(ReceivedGreetingsPageArrivalStatus.UNKNOWN)),
            onFallback = { fallbackRequests++ }
        )

        assertEquals(
            ReceivedGreetingsPageArrivalStatus.UNKNOWN,
            coordinator.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.UNKNOWN)
        )
        assertSingleLowFrequencyFallback(scheduler)

        scheduler.runNext()
        assertEquals(1, fallbackRequests)
        assertSingleLowFrequencyFallback(scheduler)

        coordinator.onPageChangeEvent()
        assertEquals(0, scheduler.pendingCount())
        assertEquals(1, fallbackRequests)
    }

    @Test
    fun quickRetryBudgetIsBoundedAndFallbackContinuesAfterExhaustion() {
        val scheduler = FakeScheduler()
        var fallbackRequests = 0
        val coordinator = createCoordinator(
            scheduler = scheduler,
            statuses = ArrayDeque(),
            onFallback = { fallbackRequests++ },
            inspect = null
        )

        coordinator.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING)
        repeat(8) {
            assertEquals(350L, scheduler.nextDelay())
            scheduler.runNext()
            coordinator.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING)
        }

        assertSingleLowFrequencyFallback(scheduler)
        scheduler.runNext()
        assertEquals(1, fallbackRequests)
        assertSingleLowFrequencyFallback(scheduler)
    }

    @Test
    fun resetCancelsSnapshotDebouncersAndArrivalWatchdog() {
        val scheduler = FakeScheduler()
        val coordinator = createCoordinator(
            scheduler = scheduler,
            statuses = ArrayDeque(listOf(ReceivedGreetingsPageArrivalStatus.NOT_TARGET))
        )
        coordinator.signalFullInspection()
        coordinator.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.NOT_TARGET)
        assertEquals(2, scheduler.pendingCount())

        coordinator.reset()

        assertEquals(0, scheduler.pendingCount())
        assertFalse(coordinator.isFullInspectionPending())
    }

    @Test
    fun resetCancelsLiveRegionRefreshAndNewRequestStillRuns() {
        val scheduler = FakeScheduler()
        var refreshes = 0
        val coordinator = createCoordinator(
            scheduler = scheduler,
            statuses = ArrayDeque(),
            runRegionRefresh = { refreshes++ }
        )
        coordinator.signalRegionRefresh()
        assertEquals(1, scheduler.pendingCount())
        coordinator.reset()
        assertEquals(0, scheduler.pendingCount())
        scheduler.runCancelledWithDelay(450L)
        assertEquals(0, refreshes)
        coordinator.signalRegionRefresh()
        assertEquals(1, scheduler.pendingCount())
        scheduler.runNextWithDelay(450L)
        assertEquals(1, refreshes)
    }

    @Test
    fun explicitReplacementAndCancelledCallbackRetainCurrentPurpose() {
        val scheduler = FakeScheduler()
        val coordinator = createCoordinator(scheduler, ArrayDeque())
        val observed = mutableListOf<AiReplyPageReadPurpose>()
        val callback = { observed.add(coordinator.consumeFullInspectionPurpose()); Unit }
        coordinator.scheduleExplicitFullInspection(120L, AiReplyPageReadPurpose.SCROLL_AFTER, callback)
        coordinator.scheduleExplicitFullInspection(240L, AiReplyPageReadPurpose.MESSAGE_READ_RETRY, callback)
        scheduler.runCancelledWithDelay(120L)
        assertTrue(observed.isEmpty())
        assertTrue(coordinator.hasExplicitInspection())
        assertEquals(AiReplyPageReadPurpose.MESSAGE_READ_RETRY, coordinator.pendingPageReadPurpose)
        scheduler.runNextWithDelay(240L)
        assertEquals(listOf(AiReplyPageReadPurpose.MESSAGE_READ_RETRY), observed)
        assertFalse(coordinator.hasExplicitInspection())
        assertEquals(AiReplyPageReadPurpose.FULL_INSPECTION, coordinator.pendingPageReadPurpose)
    }

    @Test
    fun retiredExplicitInspectionCannotDeliverAfterResetBoundary() {
        val scheduler = FakeScheduler()
        val coordinator = createCoordinator(scheduler, ArrayDeque())
        var callbacks = 0
        coordinator.scheduleExplicitFullInspection(120L, AiReplyPageReadPurpose.SCROLL_AFTER) { callbacks++ }
        coordinator.cancelExplicitInspectionHandle()
        coordinator.reset()
        coordinator.clearExplicitInspectionHandle()
        scheduler.runCancelledWithDelay(120L)
        assertEquals(0, callbacks)
        assertFalse(coordinator.hasExplicitInspection())
    }

    private fun createCoordinator(
        scheduler: FakeScheduler,
        statuses: ArrayDeque<ReceivedGreetingsPageArrivalStatus>,
        runFullInspection: () -> Unit = {},
        runRegionRefresh: () -> Unit = {},

        onFallback: () -> Unit = {},
        onSnapshotRequested: () -> Unit = {},
        inspect: (() -> ReceivedGreetingsPageArrivalStatus)? = null
    ): MomoPageObservationCoordinator = MomoPageObservationCoordinator(
        sharedCoordinator = PageObservationCoordinator(scheduler),
        fullInspectionDebounceMs = 250L,
        regionRefreshDebounceMs = 450L,
        maxEventBurstInspectionWaitMs = 1_200L,
        runFullInspection = runFullInspection,
        runRegionRefresh = runRegionRefresh,
        onFallbackCheckRequested = onFallback,
        onSnapshotRequested = onSnapshotRequested,
        fallbackDelayMs = { 60_000L }
    )

    private class FakeScheduler : TaskScheduler {
        private data class Entry(
            val delay: Long,
            val task: () -> Unit,
            var cancelled: Boolean = false
        )

        private val entries = mutableListOf<Entry>()

        override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
            val entry = Entry(delayMillis, task)
            entries += entry
            return ScheduledTask { entry.cancelled = true }
        }

        fun pendingCount(): Int = entries.count { !it.cancelled }
        fun nextDelay(): Long = entries.firstOrNull { !it.cancelled }?.delay ?: -1L

        fun runNext() {
            val entry = entries.firstOrNull { !it.cancelled } ?: error("No pending task")
            entry.cancelled = true
            entry.task()
        }

        fun runCancelledWithDelay(delayMillis: Long) {
            val entry = entries.firstOrNull { it.cancelled && it.delay == delayMillis }
                ?: error("No cancelled task with delay=$delayMillis")
            entry.task()
        }

        fun runNextWithDelay(delayMillis: Long) {
            val entry = entries.firstOrNull { !it.cancelled && it.delay == delayMillis }
                ?: error("No pending task with delay=$delayMillis")
            entry.cancelled = true
            entry.task()
        }
    }
}
