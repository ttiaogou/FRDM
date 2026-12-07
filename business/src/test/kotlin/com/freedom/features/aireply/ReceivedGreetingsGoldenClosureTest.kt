package com.freedom.features.aireply
import com.freedom.features.aireply.receivedgreetings.GreetingChatBinding
import com.freedom.features.aireply.receivedgreetings.ReceivedGreetingsTaskController
import com.freedom.features.aireply.receivedgreetings.ReceivedGreetingsTaskExecutor
import com.freedom.features.aireply.receivedgreetings.ReceivedGreetingsTaskFlowController
import com.freedom.features.aireply.receivedgreetings.hasOffscreenGreetingChatLocators
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiDeferredRowCheckpointRecord
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRecord
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnJournal
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnPhase
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnRecord
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnRepository

import com.freedom.features.aireply.shared.task.AiReplyTaskFlow
import com.freedom.features.aireply.shared.task.AiReplyTaskCheckpointVerification
import com.freedom.features.aireply.shared.task.TaskAdmissionFacts
import com.freedom.features.aireply.receivedgreetings.recovery.ReceivedGreetingsCheckpointEvidence
import com.freedom.features.aireply.shared.task.AiReplyTaskLeaseOwner
import com.freedom.features.aireply.shared.task.AiReplyTaskYieldReason
import com.freedom.features.aireply.integration.paired.AiReplyTaskOwnership
import com.freedom.features.aireply.integration.paired.CrossTaskGreetingsHandoffRetryGate
import com.freedom.features.aireply.receivedgreetings.observation.ReceivedGreetingsPageArrivalWatcher
import com.freedom.features.aireply.receivedgreetings.recovery.ReceivedGreetingsCheckpointVerification

import com.freedom.features.aireply.shared.read.*
import com.freedom.features.aireply.shared.reply.*
import com.freedom.features.aireply.shared.session.*

import com.freedom.features.recovery.SharedRecoveryScheduleRepository

import com.freedom.features.recovery.SharedRecoveryTestScheduler

import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.ports.ChatPagePort
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsPagePort
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ChatRegionSnapshot
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsTraversalStatus
import com.freedom.features.aireply.ai.VisibleDraftContext
import com.freedom.features.aireply.domain.message.ChatMessage
import com.freedom.features.aireply.domain.message.ChatMessageBatch
import com.freedom.features.aireply.domain.message.ChatMessageDirection
import com.freedom.features.aireply.domain.message.ChatMessageType
import com.freedom.features.aireply.domain.message.DirectionEvidence
import com.freedom.features.aireply.domain.message.MessageContentQuality
import com.freedom.features.aireply.domain.message.MessageReadStatus
import com.freedom.core.accessibility.api.ScreenRect
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.freedom.features.aireply.ports.*
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsPageArrivalStatus
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsBackResult
import org.junit.Assert.assertNull
import com.freedom.features.recovery.*
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.NodeTarget
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.features.aireply.ports.ChatPageNodeEvidence
import org.junit.Assert.assertNotNull
import com.freedom.features.recovery.RecoveryCheckpointRestoreSource
import com.freedom.features.recovery.RecoveryCheckpointVerificationResult
import com.freedom.features.recovery.RecoveryScheduleRepository
import com.freedom.features.recovery.RecoveryScheduleSnapshot
import com.freedom.features.recovery.RecoveryEventDispatcher
import com.freedom.features.recovery.RecoveryEventIdentity
import com.freedom.features.recovery.RecoveryTransactionEvent
import com.freedom.features.recovery.RecoveryTransactionState
import com.freedom.features.recovery.UnifiedRecoveryTransactionManager
import com.freedom.features.recovery.UnifiedRecoveryTransactionStateMachine
import com.freedom.features.recovery.RecoveryScheduler
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.accessibility.gesture.GestureExecutionResult
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.core.accessibility.gesture.GestureTerminalReceipt

/** The single primary business entry for the received-greetings closure. */
class ReceivedGreetingsGoldenClosureTest {
    @Test
    fun l10cTwoCompleteSlicesCanAlternateAgainWithoutReplayingOldReceipts() =
        GoldenRuntimeFailureInjections.l10cTwoCompleteSlicesCanAlternateAgainWithoutReplayingOldReceipts()

    @Test
    fun handsOffReadsConfirmsReturnsToPrivateAndCountsOnlyConfirmedGreeting() {
        var visit = 1
        val retired = GestureTerminalReceipt("row-1") { visit == 1 }
        visit = 2
        val current = GestureTerminalReceipt("row-2") { visit == 2 }
        val late = GestureExecutionResult("row-1", GestureExecutionStatus.COMPLETED)
        assertFalse(retired.claimResult(late))
        assertFalse(current.claimResult(late))
        assertTrue(current.claimResult(late.copy(commandId = "row-2")))
        assertFalse(current.claimSubmission(GestureSubmission.DEFERRED_NOT_READY))
        // Exercise the production Runtime's verified greeting draft/send/safe-return
        // path and its paired-task return after two confirmed greeting receipts.
        AiReplyObservationRuntimeTest()
            .greetingConfirmedSendArchivesFinalChatAndUsesOnlyGreetingSafeReturn()
        AiReplyObservationRuntimeTest()
            .pairedQuotaGreetingsTwoVerifiedReceiptsReturnWithoutTraversalExhaustion()
        GoldenRuntimeFailureInjections.verifyGreetingPersistenceFailureBlocksReturn()
        GoldenRuntimeFailureInjections.verifyGreetingQueuedReturnDoesNotConsumeSendOrReplay()
        GoldenRuntimeFailureInjections.verifyOwnedGreetingIdentityNavigationRetainsOriginalVisit()
        GoldenRuntimeFailureInjections.verifyGreetingDetailRecoveryRetainsVisit()
        GoldenRuntimeFailureInjections.verifyDraftChunkRecovery(ReceivedGreetingsTaskController.TASK_ID)
        GoldenRuntimeFailureInjections.verifyUnverifiedGreetingDetailIsolationDoesNotReadOrReplaceVisit()
        GoldenRuntimeFailureInjections.verifyGreetingAdmissionAndStaleSourceRejectReadWithoutBusinessCredit()
        GoldenRuntimeFailureInjections.verifyGreetingPositiveOcrBeforeTailDecision()
        GoldenRuntimeFailureInjections.verifyGreetingUnknownPayloadRecoversWithoutPrematureReturn()
        GoldenRuntimeFailureInjections.verifyGreetingUnknownPayloadRecoversWithoutPrematureReturn(confirmedVisual = true)
        GoldenRuntimeFailureInjections.verifyGreetingUnknownPayloadRecoversWithoutPrematureReturn(unreadableMixed = true)
        GoldenRuntimeFailureInjections.verifyGreetingEntryRouteRetryWakesAfterReady()
        GoldenRuntimeFailureInjections.verifySilentGreetingIdentityNavigationRetainsOriginalVisit()
        GoldenRuntimeFailureInjections.verifyGreetingDetailSilentRecoveryRetainsVisit()
        GoldenRuntimeFailureInjections.verifyGreetingDetailSilentRecoveryRetainsVisit(realSegmentContinuation = true)
        GoldenRuntimeFailureInjections.verifyDraftChunkAndDurableSegmentRecovery(ReceivedGreetingsTaskController.TASK_ID)
        verifyGreetingContextJournalAndOwnershipContracts()
    }

    /** Independent component contracts with direct outputs, not a synthetic business trace. */
    private fun verifyGreetingContextJournalAndOwnershipContracts() {
        val port = GoldenPagePort()
        val ownership = AiReplyTaskOwnership()
        val leaseOwner = AiReplyTaskLeaseOwner(TaskCoordinator(UiOperationOwnershipCoordinator()), { 1L }, {})
        val flow = ReceivedGreetingsTaskFlowController(leaseOwner, port)
        val privateTask = PrivateMessagesTaskController(leaseOwner)
        privateTask.beginRun(1L)
        assertTrue(privateTask.claimOwnership("private slice complete"))
        assertTrue(flow.claimOwnership("handoff to greetings"))
        assertFalse(privateTask.ownsTask())
        assertEquals(ReceivedGreetingsTaskFlowController.StartResult.STARTED, flow.beginFromConfirmedList())

        port.status = ReceivedGreetingsTraversalStatus.SCANNING
        val greetingListRead = flow.evaluatePageSnapshot(ChatPageKind.CHAT_LIST)
        assertEquals(ReceivedGreetingsTaskFlowController.DecisionKind.LIST_CONTINUES, greetingListRead.kind)
        port.status = ReceivedGreetingsTraversalStatus.DETAIL_READY
        assertEquals(ReceivedGreetingsTaskFlowController.DecisionKind.DETAIL_READY,
            flow.evaluatePageSnapshot(ChatPageKind.CHAT_DETAIL_CANDIDATE).kind)
        assertTrue(flow.completeNoSendDetailInspection())
        assertEquals(1, port.noSendReturns)
        // A no-send visual visit returns without credit; scanning continues to the next row.
        port.status = ReceivedGreetingsTraversalStatus.SCANNING

        // A greeting can only enter the reply closure after a verified incoming message
        // has become readable context. An unrecognized/empty batch cannot start a draft.
        val unreadableGreeting = ChatMessageBatch(
            status = MessageReadStatus.MESSAGE_ROWS_UNRECOGNIZED,
            windowSessionKey = "greeting-chat",
            messages = emptyList(), scannedRowCount = 1, candidateRowCount = 0,
            truncated = false, capturedAtMillis = 1L
        )
        assertEquals(null, VisibleDraftContext.build(unreadableGreeting))
        val greetingMessage = ChatMessage(
            id = "greeting-message-1", direction = ChatMessageDirection.INCOMING,
            type = ChatMessageType.TEXT, content = "你好",
            bounds = ScreenRect(0, 0, 0, 0),
            directionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            contentQuality = MessageContentQuality.VERIFIED
        )
        val greetingBatch = ChatMessageBatch(
            status = MessageReadStatus.SUCCESS,
            windowSessionKey = "greeting-chat", messages = listOf(greetingMessage),
            scannedRowCount = 1, candidateRowCount = 1, truncated = false,
            capturedAtMillis = 2L
        )
        val greetingContext = requireNotNull(VisibleDraftContext.build(greetingBatch))
        assertTrue(greetingContext.hasVerifiedIncoming)
        assertEquals("你好", greetingContext.messages.single().content)

        val savedRecords = mutableListOf<ReceivedGreetingsSendReturnRecord>()
        val journal = ReceivedGreetingsSendReturnJournal(object : ReceivedGreetingsSendReturnRepository {
            override fun loadAll() = savedRecords.toList()
            override fun save(record: ReceivedGreetingsSendReturnRecord): Boolean {
                savedRecords.removeAll { it.rowKeyHash == record.rowKeyHash }
                savedRecords += record
                return true
            }
        })
        assertTrue(journal.recordConfirmedSend("greeting-row-1", "contact-1", "send-confirmation-1"))
        assertTrue(journal.recordConfirmedSend("greeting-row-1", "contact-1", "send-confirmation-1"))
        assertFalse(journal.recordConfirmedSend("greeting-row-1", "contact-1", "different-confirmation"))
        assertEquals(ReceivedGreetingsSendReturnPhase.SEND_CONFIRMED,
            journal.findByRow("greeting-row-1")?.phase)
        assertFalse(journal.confirmVerifiedReturn("greeting-row-1", "different-contact"))
        assertEquals(ReceivedGreetingsSendReturnPhase.SEND_CONFIRMED,
            journal.findByRow("greeting-row-1")?.phase)
        assertEquals(0, ownership.greetingSliceCompleted)
        assertTrue(journal.confirmVerifiedReturn("greeting-row-1", "contact-1"))
        assertEquals(ReceivedGreetingsSendReturnPhase.RETURN_VERIFIED,
            journal.findByRow("greeting-row-1")?.phase)
        port.status = ReceivedGreetingsTraversalStatus.COMPLETE

        val confirmed = requireNotNull(journal.findByRow("greeting-row-1"))
        assertTrue(ownership.recordGreetingSliceReceipt(confirmed.sendConfirmationHash))
        assertFalse(ownership.recordGreetingSliceReceipt(confirmed.sendConfirmationHash))
        assertEquals(1, ownership.greetingSliceCompleted)
        assertTrue(flow.requestSafeHandoffReturn(AiReplyTaskYieldReason.SAFE_SESSION_BOUNDARY))
        assertTrue(flow.releaseOwnership("greetings slice complete"))
        assertTrue(privateTask.claimOwnership("return to private"))
        assertTrue(privateTask.ownsTask())
        assertFalse(flow.ownsTask())
    }

    private class GoldenPagePort : ChatPagePort, ReceivedGreetingsPagePort {
        var status = ReceivedGreetingsTraversalStatus.UNKNOWN
        var noSendReturns = 0

        override fun supportsTargetPackage(packageName: String) = true
        override fun inspectChatPage(): ChatPageSnapshot = error("not used")
        override fun refreshKnownChatRegions(previous: ChatPageSnapshot): ChatRegionSnapshot = error("not used")
        override fun supportsReceivedGreetingsIdleWorkflow() = true
        override fun beginReceivedGreetingsTaskFromCurrentList() = true
        override fun performReceivedGreetingsIdleStep() = true
        override fun receivedGreetingsTraversalStatus() = status
        override fun completeReceivedGreetingNoSendDetailInspection(): Boolean {
            noSendReturns += 1
            return true
        }
        override fun returnFromReceivedGreetingsForPriorityCheck() =
            com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsBackResult.BACK_SUBMITTED
    }

    // Component regression cases for the received-greetings closure.
    @Test
    fun confirmedSendSurvivesJournalRecreationAndIsNotEquivalentToSafeReturn() = DurableReturnFixture().confirmedSendSurvivesJournalRecreationAndIsNotEquivalentToSafeReturn()

    @Test
    fun persistenceFailureNeverAuthorizesReturnOrLosesPendingSend() = DurableReturnFixture().persistenceFailureNeverAuthorizesReturnOrLosesPendingSend()

    private class DurableReturnFixture {
        private class FakeRepository : ReceivedGreetingsSendReturnRepository {
            val entries = LinkedHashMap<String, ReceivedGreetingsSendReturnRecord>()
            var writes = 0
            var rejectWrite = false

            override fun loadAll() = entries.values.toList()
            override fun save(record: ReceivedGreetingsSendReturnRecord): Boolean {
                if (rejectWrite) return false
                writes++
                entries[record.rowKeyHash] = record
                return true
            }
        }

        fun confirmedSendSurvivesJournalRecreationAndIsNotEquivalentToSafeReturn() {
            val repo = FakeRepository()
            val original = ReceivedGreetingsSendReturnJournal(repo)
            assertTrue(original.recordConfirmedSend("row-hash", "contact-hash", "send-hash"))
            val reopened = ReceivedGreetingsSendReturnJournal(repo)
            assertEquals(ReceivedGreetingsSendReturnPhase.SEND_CONFIRMED, reopened.findByRow("row-hash")?.phase)
            assertTrue(reopened.hasConfirmedSendForContact("contact-hash"))
            assertEquals(1, reopened.pendingReturns().size)
            assertFalse(reopened.recordConfirmedSend("row-hash", "contact-hash", "another-send"))
            assertFalse(reopened.confirmVerifiedReturn("row-hash", "another-contact"))
            assertTrue(reopened.confirmVerifiedReturn("row-hash", "contact-hash"))
            assertEquals(ReceivedGreetingsSendReturnPhase.RETURN_VERIFIED, reopened.findByRow("row-hash")?.phase)
            assertTrue(reopened.pendingReturns().isEmpty())
            assertTrue(reopened.hasConfirmedSendForContact("contact-hash"))
            assertTrue(reopened.confirmVerifiedReturn("row-hash", "contact-hash"))
            assertFalse(reopened.recordConfirmedSend("row-hash", "contact-hash", "send-hash"))
            assertEquals(2, repo.writes)
        }

        fun persistenceFailureNeverAuthorizesReturnOrLosesPendingSend() {
            val repo = FakeRepository().apply { rejectWrite = true }
            val journal = ReceivedGreetingsSendReturnJournal(repo)
            assertFalse(journal.recordConfirmedSend("row-hash", "contact-hash", "send-hash"))
            assertFalse(journal.confirmVerifiedReturn("row-hash", "contact-hash"))
            repo.rejectWrite = false
            assertTrue(journal.recordConfirmedSend("row-hash", "contact-hash", "send-hash"))
            repo.rejectWrite = true
            assertFalse(journal.confirmVerifiedReturn("row-hash", "contact-hash"))
            assertEquals(ReceivedGreetingsSendReturnPhase.SEND_CONFIRMED, journal.findByRow("row-hash")?.phase)
        }
    }

    @Test
    fun deferredYieldPreservesCheckpointAndCannotBeOverwrittenByExhaustion() = HandoffFixture().deferredYieldPreservesCheckpointAndCannotBeOverwrittenByExhaustion()

    @Test
    fun retainedLeaseCannotAdvanceSuspendedOrReturningTask() = HandoffFixture().retainedLeaseCannotAdvanceSuspendedOrReturningTask()

    private class HandoffFixture {
        fun deferredYieldPreservesCheckpointAndCannotBeOverwrittenByExhaustion() {
            val port = SharedGreetingsFlowPagePort()
            val flow = createFlow(port)
            assertTrue(flow.claimOwnership("start"))
            assertEquals(ReceivedGreetingsTaskFlowController.StartResult.STARTED, flow.beginFromConfirmedList())
            assertTrue(flow.requestSafeHandoffReturn(AiReplyTaskYieldReason.DEFERRED_WORK))
            flow.requestExhaustedReturn()
            assertEquals(AiReplyTaskYieldReason.DEFERRED_WORK, flow.returnReason)
            assertEquals(ReceivedGreetingsTaskFlowController.DecisionKind.RETURN_PENDING,
                flow.evaluatePageSnapshot(ChatPageKind.NON_CHAT).kind)
            assertEquals(0, port.idleSteps)
            assertEquals(ReceivedGreetingsBackResult.BACK_SUBMITTED, flow.returnForPriorityCheck())
            flow.markReturnRequested()
            assertTrue(flow.confirmCompletionReturn())
            assertTrue(port.preservedTraversal)
        }

        fun retainedLeaseCannotAdvanceSuspendedOrReturningTask() {
            val port = SharedGreetingsFlowPagePort()
            val flow = createFlow(port)
            assertTrue(flow.claimOwnership("test"))
            assertFalse(flow.performInitialIdleStep())
            assertEquals(ReceivedGreetingsTaskFlowController.DecisionKind.RETRY_REQUIRED,
                flow.evaluatePageSnapshot(ChatPageKind.NON_CHAT).kind)
            assertEquals(ReceivedGreetingsTaskFlowController.StartResult.STARTED, flow.beginFromConfirmedList())
            flow.suspendForRecovery()
            assertTrue(flow.ownsTask())
            assertFalse(flow.performInitialIdleStep())
            assertEquals(ReceivedGreetingsTaskFlowController.DecisionKind.RETRY_REQUIRED,
                flow.evaluatePageSnapshot(ChatPageKind.NON_CHAT).kind)
            assertEquals(0, port.idleSteps)

            assertEquals(ReceivedGreetingsTaskFlowController.StartResult.STARTED, flow.beginFromConfirmedList())
            assertTrue(flow.performInitialIdleStep())
            assertTrue(flow.requestSafeHandoffReturn())
            assertFalse(flow.performInitialIdleStep())
            assertEquals(ReceivedGreetingsTaskFlowController.DecisionKind.RETURN_PENDING,
                flow.evaluatePageSnapshot(ChatPageKind.NON_CHAT).kind)
            assertEquals(1, port.idleSteps)
        }

        private fun createFlow(port: SharedGreetingsFlowPagePort): ReceivedGreetingsTaskFlowController {
            val ownership = AiReplyTaskLeaseOwner(
                coordinator = TaskCoordinator(UiOperationOwnershipCoordinator()),
                currentRunGeneration = { 1L },
                onLog = {}
            )
            ownership.beginRun(1L)
            return ReceivedGreetingsTaskFlowController(ownership, port)
        }

    }

    // Shared ownership and recovery boundaries are tested in their primary behavior responsibility.
    @Test
    fun suspendedPrivateLaneSurvivesGreetingRecoveryAndRejectsLatePrivateCallbacks() = CrossTaskRecoveryFixture().suspendedPrivateLaneSurvivesGreetingRecoveryAndRejectsLatePrivateCallbacks()

    private class CrossTaskRecoveryFixture {
        private fun identity(
            task: String,
            generation: Long = 7L,
            route: String = task,
            checkpoint: String = "checkpoint-1",
            observation: Long = 1L
        ) = RecoveryEventIdentity(
            taskId = task,
            routeId = route,
            runGeneration = generation,
            checkpointId = checkpoint,
            observationGeneration = observation,
            unknownReason = "PAGE_UNKNOWN"
        )

        private fun dispatcher(manager: UnifiedRecoveryTransactionManager) =
            RecoveryEventDispatcher(UnifiedRecoveryTransactionStateMachine(), sharedManager = manager)

        fun suspendedPrivateLaneSurvivesGreetingRecoveryAndRejectsLatePrivateCallbacks() {
            val manager = UnifiedRecoveryTransactionManager({ 7L })
            val dispatcher = dispatcher(manager)
            val privateId = identity("AI_REPLY_PRIVATE_MESSAGES", checkpoint = "retained-private")
            val greeting = identity("AI_REPLY_RECEIVED_GREETINGS", checkpoint = "greeting")
            dispatcher.activate(privateId)
            dispatcher.dispatch(RecoveryTransactionEvent.UnknownPage())
            val suspended = manager.snapshot(privateId.taskId)
            assertEquals(RecoveryTransactionState.RECOVERING, suspended?.state)
            dispatcher.reset() // the existing verified cross-task suspension boundary
            dispatcher.dispatch(RecoveryTransactionEvent.RetryScheduled(500L), privateId)
            assertEquals(RecoveryTransactionState.ACTIVE, dispatcher.state)
            assertEquals(suspended, manager.snapshot(privateId.taskId))

            dispatcher.activate(greeting)
            dispatcher.dispatch(RecoveryTransactionEvent.UnknownPage())
            dispatcher.dispatch(RecoveryTransactionEvent.VerificationStarted(1))
            dispatcher.dispatch(RecoveryTransactionEvent.VerificationSample(true))
            dispatcher.dispatch(RecoveryTransactionEvent.VerificationSample(true))
            dispatcher.dispatch(RecoveryTransactionEvent.ResumeRequested)
            dispatcher.dispatch(RecoveryTransactionEvent.ResumeCompleted)
            assertNull(dispatcher.currentIdentity())
            assertNull(manager.snapshot(greeting.taskId))
            assertEquals(suspended, manager.snapshot(privateId.taskId))

            dispatcher.activate(privateId.copy(observationGeneration = 2L))
            assertEquals(RecoveryTransactionState.RECOVERING,
                dispatcher.dispatch(RecoveryTransactionEvent.CheckpointLoaded(
                    RecoveryTransactionEvent.Source.PAGE_OBSERVATION)))
            dispatcher.dispatch(RecoveryTransactionEvent.ResumeCompleted, privateId)
            assertEquals(RecoveryTransactionState.RECOVERING, dispatcher.state)
            assertEquals(privateId.checkpointId, manager.snapshot(privateId.taskId)?.checkpointId)
        }
    }

    @Test
    fun mismatchedCheckpointCannotRestoreOldBackoffOrObservationCount() = RecoveryScheduleFixture().mismatchedCheckpointCannotRestoreOldBackoffOrObservationCount()

    @Test
    fun disconnectCancelsStaleTimerAndReconnectRebindsReadOnlyObservation() = RecoveryScheduleFixture().disconnectCancelsStaleTimerAndReconnectRebindsReadOnlyObservation()

    private class RecoveryScheduleFixture {
        private fun identity(observationGeneration: Long = 1L) = RecoveryEventIdentity(
            taskId = "TASK",
            routeId = "ROUTE",
            runGeneration = 7L,
            checkpointId = "CHECKPOINT",
            observationGeneration = observationGeneration,
            unknownReason = "UNKNOWN_PAGE"
        )

        fun mismatchedCheckpointCannotRestoreOldBackoffOrObservationCount() {
            val scheduler = SharedRecoveryTestScheduler()
            val repository = SharedRecoveryScheduleRepository()
            val original = identity()
            repository.save(
                RecoveryScheduleSnapshot("TASK", "ROUTE", 7L, "OLD", "WRONG_CHECKPOINT",
                    25L, 9_999L, 5, false)
            )
            val restored = RecoveryScheduler(scheduler, { 1_000L }, {}, scheduleRepository = repository)
                .restorePersisted(original)
            assertEquals(0L, restored.observationCount)
            assertEquals(0, restored.backoffStage)
            assertEquals(original.checkpointId, restored.checkpointId)
            assertEquals(listOf(500L), scheduler.pendingDelays())
        }

        fun disconnectCancelsStaleTimerAndReconnectRebindsReadOnlyObservation() {
            val scheduler = SharedRecoveryTestScheduler()
            val repository = SharedRecoveryScheduleRepository()
            val observations = mutableListOf<RecoveryScheduleSnapshot>()
            val recovery = RecoveryScheduler(scheduler, { 1_000L }, observations::add, scheduleRepository = repository)
            val oldIdentity = identity()
            recovery.begin(oldIdentity)
            recovery.suspendForServiceDisconnect()
            assertTrue(scheduler.pendingDelays().isEmpty())
            assertEquals(1_500L, repository.load()?.nextObservationAtEpochMs)
            scheduler.runCancelled(500L)
            assertTrue(observations.isEmpty())

            val newIdentity = oldIdentity.copy(runGeneration = 8L)
            val restored = recovery.restorePersisted(newIdentity)
            assertEquals(8L, restored.runGeneration)
            assertEquals(listOf(500L), scheduler.pendingDelays())
            scheduler.runNext(500L)
            assertEquals(1, observations.size)
            assertEquals(8L, observations.single().runGeneration)
        }

        /**
         * 4-B：替代旧的 5s→15s→60s→终止测试。
         * UNKNOWN 未被验证时，统一恢复必须始终保留下一次只读观察。
         */


    }
}

class CrossTaskGreetingsHandoffRetryGateTest {
    @Test fun identicalEvidenceWaitsForReadOnlyRetryAndUsesSharedBackoff() {
        val gate = CrossTaskGreetingsHandoffRetryGate()
        val first = gate.onAdmissionBlocked("run7|checkpoint|window12")
        assertEquals(1, first.attempt)
        assertEquals(500L, first.delayMs)
        assertTrue(gate.isWaitingOn("run7|checkpoint|window12"))
        assertFalse(gate.isWaitingOn("run7|checkpoint|window13"))
        assertTrue(gate.onReadOnlyRetryDue("run7|checkpoint|window12"))
        assertFalse(gate.isWaitingOn("run7|checkpoint|window12"))
        assertEquals(1_000L, gate.onAdmissionBlocked("run7|checkpoint|window12").delayMs)
    }

    @Test fun retryCapRemainsLowFrequencyAndNeverStopsByAttemptCount() {
        val gate = CrossTaskGreetingsHandoffRetryGate()
        repeat(40) {
            val retry = gate.onAdmissionBlocked("run7|checkpoint|same-window")
            assertEquals(if (it >= 5) 30_000L else listOf(500L, 1_000L, 2_000L, 5_000L, 10_000L)[it], retry.delayMs)
            assertTrue(gate.onReadOnlyRetryDue("run7|checkpoint|same-window"))
        }
        assertEquals(41, gate.onAdmissionBlocked("run7|checkpoint|same-window").attempt)
    }

    @Test fun newFingerprintOrRunRequiresFreshProofAndResetsBackoff() {
        val gate = CrossTaskGreetingsHandoffRetryGate()
        gate.onAdmissionBlocked("run7|checkpoint|window12")
        assertTrue(gate.evidenceChanged("run7|checkpoint|window13"))
        gate.reset()
        assertFalse(gate.isWaitingOn("run7|checkpoint|window13"))
        assertEquals(500L, gate.onAdmissionBlocked("run7|checkpoint|window13").delayMs)
        assertTrue(gate.evidenceChanged("run8|checkpoint|window13"))
        gate.reset()
        assertEquals(500L, gate.onAdmissionBlocked("run8|checkpoint|window13").delayMs)
    }

    @Test fun staleCallbackNeverUnblocksChangedEvidence() {
        val gate = CrossTaskGreetingsHandoffRetryGate()
        gate.onAdmissionBlocked("old")
        gate.reset()
        gate.onAdmissionBlocked("new")
        assertFalse(gate.onReadOnlyRetryDue("old"))
        assertTrue(gate.isWaitingOn("new"))
    }
}

class ReceivedGreetingsChatEvidenceTest {
    private fun detail(
        packageName: String = "com.immomo.momo",
        pageKind: ChatPageKind = ChatPageKind.CHAT_DETAIL_CANDIDATE,
        title: String? = "与某人对话",
        messageWindowId: Int = 21,
        inputWindowId: Int = 21,
        messageGeneration: Long = 7L,
        inputGeneration: Long = 7L,
        screenBounds: ScreenRect? = null,
        structureEvidence: List<ChatPageNodeEvidence> = emptyList()
    ): ChatPageSnapshot {
        val messageWindow = WindowRef(packageName, "ChatActivity", messageGeneration, messageWindowId)
        val inputWindow = WindowRef(packageName, "ChatActivity", inputGeneration, inputWindowId)
        return ChatPageSnapshot(
            packageName = packageName,
            activityClass = "ChatActivity",
            pageKind = pageKind,
            scannedNodeCount = 80,
            editableInputCount = 1,
            messageListCount = 1,
            sendActionCount = 0,
            messageRelatedViewIdCount = 1,
            hasChatTab = true,
            messageListTarget = NodeTarget(messageWindow, NodePath(listOf(1, 2))),
            inputFieldTarget = NodeTarget(inputWindow, NodePath(listOf(1, 3))),
            screenBounds = screenBounds,
            structureEvidence = structureEvidence,
            chatTitleText = title,
            windowGeneration = messageGeneration
        )
    }

    private fun node(
        path: String = "1/2",
        left: Int = -20,
        top: Int = 10,
        right: Int = -1,
        bottom: Int = 30,
        boundsValid: Boolean = true
    ) = ChatPageNodeEvidence(
        path = path,
        className = "android.widget.FrameLayout",
        viewId = "message_list",
        left = left,
        top = top,
        right = right,
        bottom = bottom,
        childCount = 0,
        isEditable = false,
        isScrollable = true,
        isClickable = false,
        hasText = false,
        insideListCandidate = false,
        boundsValid = boundsValid
    )

    @Test
    fun headerComparisonKeepsTheExistingExactAndWrappedTitleRules() {
        assertNotNull(chatHeaderMatchMode(detail(), "某人"))
        assertNotNull(chatHeaderMatchMode(detail(title = "某人"), "某人"))
        assertNull(chatHeaderMatchMode(detail(title = "与另一个人对话"), "某人"))
        assertNull(chatHeaderMatchMode(detail(), null))
    }

    @Test
    fun verifiedWindowEvidenceRequiresExpectedPackagePageKindAndSameSessionWindow() {
        val snapshot = detail()
        val observed = collectChatWindowEvidence(snapshot)
        val verified = verifyChatWindowEvidence(snapshot, "com.immomo.momo", observed)

        assertNotNull(verified)
        assertEquals(snapshot.conversationIdentityKey(), verified?.chatTitleKey)
        assertEquals(windowSessionKey(snapshot), verified?.windowSessionKey)
        assertNull(
            verifyChatWindowEvidence(snapshot, "other.package", observed)
        )
        assertNull(
            verifyChatWindowEvidence(
                snapshot.copy(pageKind = ChatPageKind.NON_CHAT), "com.immomo.momo", observed
            )
        )
    }

    @Test
    fun mismatchedOrMissingWindowAndConversationEvidenceNeverVerifies() {
        val mismatchedWindow = detail(inputGeneration = 8L)
        val mismatchEvidence = collectChatWindowEvidence(mismatchedWindow)
        assertNull(
            verifyChatWindowEvidence(
                mismatchedWindow, "com.immomo.momo", mismatchEvidence
            )
        )

        val invalidWindow = detail(messageWindowId = -1, inputWindowId = -1)
        val invalidEvidence = collectChatWindowEvidence(invalidWindow)
        assertNull(
            verifyChatWindowEvidence(invalidWindow, "com.immomo.momo", invalidEvidence)
        )

        val invalidTitle = detail(title = "陌陌首页")
        val titleEvidence = collectChatWindowEvidence(invalidTitle)
        assertNull(
            verifyChatWindowEvidence(invalidTitle, "com.immomo.momo", titleEvidence)
        )
    }

    @Test
    fun offscreenDeferralRequiresAValidTargetPathAndExplicitOutsideDisplayBounds() {
        val snapshot = detail(
            screenBounds = ScreenRect(0, 0, 100, 100),
            structureEvidence = listOf(node())
        )
        assertTrue(hasOffscreenGreetingChatLocators(snapshot))
        assertFalse(hasOffscreenGreetingChatLocators(snapshot.copy(screenBounds = null)))
        assertFalse(hasOffscreenGreetingChatLocators(snapshot.copy(structureEvidence = listOf(node(path = "9/9")))))
        assertFalse(hasOffscreenGreetingChatLocators(snapshot.copy(structureEvidence = listOf(node(boundsValid = false)))))
        assertFalse(
            hasOffscreenGreetingChatLocators(
                snapshot.copy(structureEvidence = listOf(node(left = 10, top = 10, right = 90, bottom = 30)))
            )
        )
    }
}

class ReceivedGreetingsCheckpointVerificationTest {
    private val checkpoint = MomoSayHiTraversalCheckpointRecord(
        processedRowKeys = linkedSetOf("row-hash"),
        processedContactIdHashes = setOf("contact-hash"),
        deferredRows = mapOf(
            "deferred-hash" to MomoSayHiDeferredRowCheckpointRecord(2, 9_000L)
        ),
        deferredReturnToTopActive = true,
        deferredReplayStarted = false,
        savedAtEpochMs = 123L
    )

    private fun page(
        pageKind: ChatPageKind = ChatPageKind.NON_CHAT,
        packageName: String = "com.immomo.momo"
    ) = ChatPageSnapshot(
        packageName = packageName,
        activityClass = "NewSayHiSessionListActivity",
        pageKind = pageKind,
        scannedNodeCount = 38,
        editableInputCount = 0,
        messageListCount = 0,
        sendActionCount = 0,
        messageRelatedViewIdCount = 0,
        hasChatTab = false,
        messageListTarget = null,
        inputFieldTarget = null
    )

    private fun fixture(
        scheduleRepository: RecoveryScheduleRepository? = null,
        recoveryTransactionManager: UnifiedRecoveryTransactionManager? = null
    ): Pair<ReceivedGreetingsCheckpointVerification, FakeScheduler> {
        val scheduler = FakeScheduler()
        return ReceivedGreetingsCheckpointVerification(
            scheduler = scheduler,
            targetPackage = { "com.immomo.momo" },
            currentRunGeneration = { 8L },
            onReadOnlyObservation = { scheduler.observations++ },
            scheduleRepository = scheduleRepository,
            recoveryTransactionManager = recoveryTransactionManager
        ) to scheduler
    }

    private fun ReceivedGreetingsCheckpointVerification.sample(
        generation: Long,
        fingerprint: String = "verified-window-fingerprint",
        source: RecoveryCheckpointRestoreSource = RecoveryCheckpointRestoreSource.SERVICE_RECONNECT,
        kind: ChatPageKind = ChatPageKind.NON_CHAT,
        packageName: String = "com.immomo.momo",
        routeVerified: Boolean = true,
        status: ReceivedGreetingsTraversalStatus = ReceivedGreetingsTraversalStatus.SCANNING
    ): RecoveryCheckpointVerificationResult = observe(
        checkpoint = checkpoint,
        checkpointId = "AI_REPLY_RECEIVED_GREETINGS:SERVICE_RECONNECT_CHECKPOINT",
        recoveryReason = "SERVICE_RECONNECT_CHECKPOINT",
        restoreSource = source,
        snapshot = page(kind, packageName),
        pageFingerprint = fingerprint,
        routeVerified = routeVerified,
        executionStatus = status,
        observationGeneration = generation
    )


    @Test
    fun registeredCheckpointContractRetainsOriginalRecordAndTwoFreshObservations() {
        val (verifier, _) = fixture()
        val contract: AiReplyTaskCheckpointVerification = verifier
        contract.taskCheckpoint = ReceivedGreetingsCheckpointEvidence(checkpoint)
        assertEquals(checkpoint.savedAtEpochMs, contract.taskCheckpoint?.savedAtEpochMs)
        fun observe(generation: Long) = contract.observe(
            checkpoint = requireNotNull(contract.taskCheckpoint),
            checkpointId = "AI_REPLY_RECEIVED_GREETINGS:SERVICE_RECONNECT_CHECKPOINT",
            recoveryReason = "SERVICE_RECONNECT_CHECKPOINT",
            restoreSource = RecoveryCheckpointRestoreSource.SERVICE_RECONNECT,
            snapshot = page(),
            pageFingerprint = "verified-window-fingerprint",
            routeVerified = true,
            executionPhase = ReceivedGreetingsTraversalStatus.SCANNING.name,
            observationGeneration = generation
        )
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), observe(1L))
        assertEquals(RecoveryCheckpointVerificationResult.ResumeReady("SCANNING"), observe(2L))
        assertEquals(setOf("row-hash"), checkpoint.processedRowKeys)
        assertTrue((contract.taskCheckpoint as ReceivedGreetingsCheckpointEvidence).record === checkpoint)
    }

    @Test
    fun missingSnapshotBreaksGreetingsProofAndRequiresTwoNewFingerprints() {
        val (verifier, _) = fixture()
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(1L))
        assertTrue(verifier.reject(2L) is RecoveryCheckpointVerificationResult.Recovering)
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(3L))
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady(ReceivedGreetingsTraversalStatus.SCANNING.name),
            verifier.sample(4L)
        )
        assertEquals(setOf("row-hash"), checkpoint.processedRowKeys)
    }


    @Test
    fun restoredGreetingsScheduleKeepsBackoffButRequiresTwoFreshObservations() {
        var saved: RecoveryScheduleSnapshot? = RecoveryScheduleSnapshot(
            taskId = "AI_REPLY_RECEIVED_GREETINGS", routeId = "AI_REPLY_RECEIVED_GREETINGS",
            runGeneration = 2L, recoveryReason = "CHECKPOINT_LOADED",
            checkpointId = "AI_REPLY_RECEIVED_GREETINGS:SERVICE_RECONNECT_CHECKPOINT",
            observationCount = 5L, nextObservationAtEpochMs = Long.MAX_VALUE,
            backoffStage = 3, touchActive = false
        )
        val repository = object : RecoveryScheduleRepository {
            override fun load(): RecoveryScheduleSnapshot? = saved
            override fun save(snapshot: RecoveryScheduleSnapshot) { saved = snapshot }
            override fun clear() { saved = null }
        }
        val (verifier, scheduler) = fixture(repository)

        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(1L))
        assertEquals(5L, saved?.observationCount)
        assertEquals(8L, saved?.runGeneration)
        assertEquals(listOf(5_000L), scheduler.pendingDelays())
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady("SCANNING"),
            verifier.sample(2L)
        )
        assertTrue(verifier.completeResume())
        assertTrue(scheduler.pendingDelays().isEmpty())
        assertEquals(null, repository.load())
    }


    @Test
    fun unknownGreetingsPlanRestoresAcrossReconnectAndRestartButNotNewCheckpoint() {
        val task = "AI_REPLY_RECEIVED_GREETINGS"
        var stored: RecoveryScheduleSnapshot? = RecoveryScheduleSnapshot(
            taskId = task, routeId = task, runGeneration = 2L, recoveryReason = "PAGE_ROUTE_CHANGED",
            checkpointId = AiReplyObservationRuntime.durableRecoveryCheckpointId(
                task, checkpoint.savedAtEpochMs, "PAGE_ROUTE_CHANGED"
            ),
            observationCount = 9L, nextObservationAtEpochMs = Long.MAX_VALUE,
            backoffStage = 3, touchActive = false
        )
        val repository = object : RecoveryScheduleRepository {
            override fun load(): RecoveryScheduleSnapshot? = stored
            override fun save(snapshot: RecoveryScheduleSnapshot) { stored = snapshot }
            override fun clear() { stored = null }
        }
        for (source in listOf(
            RecoveryCheckpointRestoreSource.SERVICE_RECONNECT,
            RecoveryCheckpointRestoreSource.PROCESS_RESTART
        )) {
            val (verifier, scheduler) = fixture(repository)
            assertEquals(
                RecoveryCheckpointVerificationResult.Verifying(1),
                verifier.observe(
                    checkpoint = checkpoint,
                    checkpointId = AiReplyObservationRuntime.durableRecoveryCheckpointId(
                        task, checkpoint.savedAtEpochMs, source.name
                    ),
                    recoveryReason = source.name, restoreSource = source,
                    snapshot = page(), pageFingerprint = "fresh-window",
                    routeVerified = true, executionStatus = ReceivedGreetingsTraversalStatus.SCANNING,
                    observationGeneration = 1L
                )
            )
            assertEquals(9L, stored?.observationCount)
            assertEquals(3, stored?.backoffStage)
            assertEquals(8L, stored?.runGeneration)
            // Rebinding preserves the stage but its remaining delay decreases with wall time.
            assertTrue(scheduler.pendingDelays().single() in 0L..5_000L)
            verifier.reset()
        }
        val changedCheckpoint = checkpoint.copy(savedAtEpochMs = checkpoint.savedAtEpochMs + 1L)
        val (verifier, scheduler) = fixture(repository)
        assertEquals(
            RecoveryCheckpointVerificationResult.Verifying(1),
            verifier.observe(
                checkpoint = changedCheckpoint,
                checkpointId = AiReplyObservationRuntime.durableRecoveryCheckpointId(
                    task, changedCheckpoint.savedAtEpochMs, "SERVICE_RECONNECT_CHECKPOINT"
                ),
                recoveryReason = "SERVICE_RECONNECT_CHECKPOINT",
                restoreSource = RecoveryCheckpointRestoreSource.SERVICE_RECONNECT,
                snapshot = page(), pageFingerprint = "fresh-window",
                routeVerified = true, executionStatus = ReceivedGreetingsTraversalStatus.SCANNING,
                observationGeneration = 1L
            )
        )
        assertEquals(0L, stored?.observationCount)
        assertEquals(0, stored?.backoffStage)
        assertEquals(listOf(500L), scheduler.pendingDelays())
    }

    @Test
    fun twoFreshWindowFingerprintsRequiredBeforeRestoredGreetingsCanResume() {
        val (verifier, scheduler) = fixture()
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(1L))
        assertEquals(listOf(500L), scheduler.pendingDelays())
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady(ReceivedGreetingsTraversalStatus.SCANNING.name),
            verifier.sample(2L)
        )
        assertTrue(verifier.completeResume())
        assertFalse(verifier.hasActiveVerification())
        assertTrue(scheduler.pendingDelays().isEmpty())
        // The generic verification must not mutate the business checkpoint or retry queue.
        assertEquals(setOf("row-hash"), checkpoint.processedRowKeys)
        assertEquals(2, checkpoint.deferredRows.getValue("deferred-hash").attempts)
        assertTrue(checkpoint.deferredReturnToTopActive)
    }

    @Test
    fun missingRouteOrNonGreetingsPageCannotCountAsSecondSample() {
        val (verifier, _) = fixture()
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(1L))
        assertTrue(verifier.sample(2L, routeVerified = false) is RecoveryCheckpointVerificationResult.Recovering)
        assertTrue(verifier.sample(3L, kind = ChatPageKind.CHAT_LIST) is RecoveryCheckpointVerificationResult.Recovering)
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(4L))
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady(ReceivedGreetingsTraversalStatus.SCANNING.name),
            verifier.sample(5L)
        )
    }


    private fun assertChangedFingerprintAndStageNeedFreshProof(verifier: ReceivedGreetingsCheckpointVerification) {
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(1L, fingerprint = "A"))
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(2L, fingerprint = "B"))
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(
            3L, fingerprint = "B", status = ReceivedGreetingsTraversalStatus.NAVIGATING
        ))
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady(ReceivedGreetingsTraversalStatus.NAVIGATING.name),
            verifier.sample(4L, fingerprint = "B", status = ReceivedGreetingsTraversalStatus.NAVIGATING)
        )
    }

    @Test
    fun sharedManagerAllowsChangedWindowFingerprintAndStageReverification() {
        val manager = UnifiedRecoveryTransactionManager({ 8L })
        val (verifier, _) = fixture(recoveryTransactionManager = manager)
        val task = ReceivedGreetingsTaskController.TASK_ID
        val checkpointId = "AI_REPLY_RECEIVED_GREETINGS:SERVICE_RECONNECT_CHECKPOINT"
        val primary = RecoveryEventDispatcher(
            UnifiedRecoveryTransactionStateMachine(), sharedManager = manager
        )
        primary.activate(RecoveryEventIdentity(task, task, 8L, checkpointId, 0L))
        primary.dispatch(RecoveryTransactionEvent.UnknownPage("PAGE_ROUTE_CHANGED"))

        assertChangedFingerprintAndStageNeedFreshProof(verifier)
        assertEquals(RecoveryTransactionState.RECOVERING, manager.snapshot(task)?.state)
        assertTrue(verifier.completeResume())
        assertEquals(null, manager.snapshot(task, "AI_REPLY_RECEIVED_GREETINGS_CHECKPOINT"))
    }

    @Test
    fun sharedManagerDeferResumeDoesNotReusePriorSamples() {
        val manager = UnifiedRecoveryTransactionManager({ 8L })
        val (verifier, _) = fixture(recoveryTransactionManager = manager)
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(1L))
        assertTrue(verifier.sample(2L) is RecoveryCheckpointVerificationResult.ResumeReady)
        verifier.deferResume()
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(3L))
        assertTrue(verifier.sample(4L) is RecoveryCheckpointVerificationResult.ResumeReady)
    }

    @Test
    fun changedWindowFingerprintOrExecutionStageMustRevalidate() {
        val (verifier, _) = fixture()
        assertChangedFingerprintAndStageNeedFreshProof(verifier)
    }

    @Test
    fun duplicateGenerationWrongPackageAndUnmatchedPageNeverAuthorizeResume() {
        val (verifier, _) = fixture()
        assertEquals(
            RecoveryCheckpointVerificationResult.NoActiveCheckpoint,
            verifier.sample(1L, routeVerified = false)
        )
        assertEquals(
            RecoveryCheckpointVerificationResult.NoActiveCheckpoint,
            verifier.sample(2L, packageName = "unrelated.package")
        )
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(3L))
        assertEquals(RecoveryCheckpointVerificationResult.StaleEvidence, verifier.sample(3L))
        assertEquals(RecoveryCheckpointVerificationResult.StaleEvidence, verifier.reject(2L))
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady(ReceivedGreetingsTraversalStatus.SCANNING.name),
            verifier.sample(4L)
        )
    }

    @Test
    fun adapterConfirmationOrOwnershipRejectionRequiresTwoNewSamples() {
        val (verifier, _) = fixture()
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(1L))
        assertTrue(verifier.sample(2L) is RecoveryCheckpointVerificationResult.ResumeReady)
        verifier.deferResume()
        assertFalse(verifier.hasActiveVerification())
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(3L))
        assertTrue(verifier.sample(4L) is RecoveryCheckpointVerificationResult.ResumeReady)
    }

    @Test
    fun serviceResetCancelsOldObservationAndRequiresFreshProof() {
        val (verifier, scheduler) = fixture()
        verifier.sample(1L)
        assertEquals(listOf(500L), scheduler.pendingDelays())
        verifier.reset()
        assertTrue(scheduler.pendingDelays().isEmpty())
        scheduler.runCancelled(500L)
        assertEquals(0, scheduler.observations)
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), verifier.sample(2L))
    }

    @Test
    fun currentUnknownPageCheckpointUsesExistingPageObservationSource() {
        val (verifier, _) = fixture()
        assertEquals(
            RecoveryCheckpointVerificationResult.Verifying(1),
            verifier.sample(1L, source = RecoveryCheckpointRestoreSource.PAGE_OBSERVATION)
        )
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady(ReceivedGreetingsTraversalStatus.SCANNING.name),
            verifier.sample(2L, source = RecoveryCheckpointRestoreSource.PAGE_OBSERVATION)
        )
    }

    private class FakeScheduler : TaskScheduler {
        private data class Entry(val delay: Long, val callback: () -> Unit, var cancelled: Boolean = false)
        private val entries = mutableListOf<Entry>()
        var observations = 0

        override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
            val entry = Entry(delayMillis, task)
            entries += entry
            return ScheduledTask { entry.cancelled = true }
        }

        fun pendingDelays(): List<Long> = entries.filterNot { it.cancelled }.map { it.delay }

        fun runCancelled(delay: Long) {
            entries.first { it.cancelled && it.delay == delay }.callback()
        }
    }
}

class ReceivedGreetingsTaskControllerTest {
    @Test
    fun confirmedListTaskTransitionsToActiveReturnPending() {
        val ownership = AiReplyTaskLeaseOwner(TaskCoordinator(UiOperationOwnershipCoordinator()), { 3L }, {})
        ownership.beginRun(3L)
        val controller = ReceivedGreetingsTaskController(ownership)

        assertTrue(controller.claimOwnership("start"))
        controller.markStarted()
        assertTrue(controller.isActive)
        assertFalse(controller.awaitingNormalInboxAfterReturn)

        controller.requestExhaustedReturn()

        assertTrue(controller.isActive)
        assertTrue(controller.awaitingNormalInboxAfterReturn)
        assertFalse(controller.returnRequested)
        assertTrue(controller.ownsTask())
    }

    @Test
    fun traversalReturnClearsOnlyItsOwnTaskState() {
        val controller = ReceivedGreetingsTaskController(AiReplyTaskLeaseOwner(null, { 1L }, {}))
        controller.markStarted()
        controller.requestExhaustedReturn()
        controller.markReturnRequested()

        // Submission is not destination confirmation.
        assertFalse(controller.finishVerifiedHandoff())
        assertTrue(controller.isActive)
        controller.markInboxConfirmed()
        assertTrue(controller.finishVerifiedHandoff())

        assertFalse(controller.isActive)
        assertTrue(controller.isSuspended)
        assertFalse(controller.awaitingNormalInboxAfterReturn)
        assertFalse(controller.returnRequested)
    }

    @Test
    fun repeatedCompletionDoesNotEndTaskOrRestartTraversal() {
        val controller = ReceivedGreetingsTaskController(AiReplyTaskLeaseOwner(null, { 1L }, {}))
        controller.markStarted()
        controller.requestExhaustedReturn()
        controller.markReturnRequested()

        controller.requestExhaustedReturn()
        controller.markStarted()

        assertTrue(controller.isActive)
        assertTrue(controller.awaitingNormalInboxAfterReturn)
        assertTrue(controller.returnRequested)
    }

    @Test
    fun suspensionAndReadmissionDoNotBehaveLikeRunReset() {
        val controller = ReceivedGreetingsTaskController(AiReplyTaskLeaseOwner(null, { 1L }, {}))
        controller.markStarted()
        controller.suspendForRecovery()
        assertFalse(controller.isActive)
        assertTrue(controller.isSuspended)
        assertFalse(controller.requestReturn(AiReplyTaskYieldReason.SAFE_SESSION_BOUNDARY))
        controller.markStarted()
        assertTrue(controller.isActive)
        assertFalse(controller.isSuspended)
        controller.reset()
        assertFalse(controller.isActive)
        assertFalse(controller.isSuspended)
    }

    @Test
    fun resetClearsLifecycleFlagsWithoutRestoringCompletedTask() {
        val controller = ReceivedGreetingsTaskController(AiReplyTaskLeaseOwner(null, { 1L }, {}))
        controller.markStarted()
        controller.requestExhaustedReturn()
        controller.markReturnRequested()
        assertTrue(controller.isActive)
        assertTrue(controller.awaitingNormalInboxAfterReturn)
        assertTrue(controller.returnRequested)
        controller.reset()
        controller.requestExhaustedReturn()
        controller.markReturnRequested()
        assertFalse(controller.isActive)
        assertFalse(controller.awaitingNormalInboxAfterReturn)
        assertFalse(controller.returnRequested)
    }
}

class ReceivedGreetingsTaskExecutorTest {
    @Test
    fun mutatingTraversalStepIsRejectedWhenTaskDoesNotOwnUiOperations() {
        val port = FakePagePort()
        val executor = ReceivedGreetingsTaskExecutor(port) { false }

        assertFalse(executor.performIdleStep())
        assertEquals(ReceivedGreetingsTaskExecutor.StartResult.START_FAILED, executor.beginFromConfirmedList())
        assertEquals(ReceivedGreetingsBackResult.OWNERSHIP_REJECTED, executor.returnForPriorityCheck())
        assertFalse(executor.confirmCompletionReturn())
        assertEquals(0, port.confirmedReturns)
        assertFalse(executor.completeDetailInspection(success = true))
        assertEquals(0, port.idleSteps)
        assertEquals(0, port.currentListStarts)
        assertEquals(0, port.priorityReturns)
        assertEquals(0, port.detailCompletions)
    }

    @Test
    fun currentLeaseAllowsExactlyTheRequestedAdapterOperations() {
        val port = FakePagePort()
        val executor = ReceivedGreetingsTaskExecutor(port) { true }

        assertEquals(ReceivedGreetingsTaskExecutor.StartResult.STARTED, executor.beginNavigationTask())
        assertTrue(executor.performIdleStep())
        assertEquals(ReceivedGreetingsTaskExecutor.StartResult.STARTED, executor.beginFromConfirmedList())
        assertEquals(ReceivedGreetingsBackResult.BACK_SUBMITTED, executor.returnForPriorityCheck())
        assertEquals(0, port.confirmedReturns)
        assertTrue(executor.confirmCompletionReturn())
        assertEquals(1, port.confirmedReturns)
        assertTrue(executor.completeDetailInspection(success = false))
        assertEquals(1, port.navigationStarts)
        assertEquals(1, port.idleSteps)
        assertEquals(1, port.currentListStarts)
        assertEquals(1, port.priorityReturns)
        assertEquals(false, port.lastDetailSuccess)
    }

    @Test
    fun deferredAndRejectedBackNeverBecomeSubmittedOrConfirmed() {
        val port = FakePagePort()
        val executor = ReceivedGreetingsTaskExecutor(port) { true }
        for (result in listOf(
            ReceivedGreetingsBackResult.GESTURE_IN_FLIGHT,
            ReceivedGreetingsBackResult.REJECTED,
            ReceivedGreetingsBackResult.WAITING_FOR_PAGE_CONFIRMATION,
            ReceivedGreetingsBackResult.SOURCE_UNVERIFIED
        )) {
            port.backResult = result
            assertEquals(result, executor.returnForPriorityCheck())
            assertEquals(0, port.confirmedReturns)
        }
    }

    @Test
    fun pageProgressDecisionsSeparateDetailWaitFromSafeTraversalActions() {
        val port = FakePagePort()
        val executor = ReceivedGreetingsTaskExecutor(port) { false }

        port.traversalStatusValue = ReceivedGreetingsTraversalStatus.ENTRY_NOT_FOUND
        assertEquals(
            ReceivedGreetingsTaskExecutor.PageDecision.ENTRY_NOT_FOUND,
            executor.evaluatePageProgress(ChatPageKind.CHAT_LIST).decision
        )
        port.traversalStatusValue = ReceivedGreetingsTraversalStatus.COMPLETE
        assertEquals(
            ReceivedGreetingsTaskExecutor.PageDecision.COMPLETE,
            executor.evaluatePageProgress(ChatPageKind.NON_CHAT).decision
        )
        port.traversalStatusValue = ReceivedGreetingsTraversalStatus.DETAIL_READY
        assertEquals(
            ReceivedGreetingsTaskExecutor.PageDecision.WAIT_FOR_DETAIL_PAGE,
            executor.evaluatePageProgress(ChatPageKind.CHAT_LIST).decision
        )
        assertEquals(
            ReceivedGreetingsTaskExecutor.PageDecision.DETAIL_READY,
            executor.evaluatePageProgress(ChatPageKind.CHAT_DETAIL_CANDIDATE).decision
        )
        port.traversalStatusValue = ReceivedGreetingsTraversalStatus.PROFILE_CARD
        assertEquals(
            ReceivedGreetingsTaskExecutor.PageDecision.ADVANCE_REQUIRED,
            executor.evaluatePageProgress(ChatPageKind.NON_CHAT).decision
        )
    }

    @Test
    fun boundedIdleStepReturnsOneCapturedTraversalDecision() {
        val port = FakePagePort()
        val executor = ReceivedGreetingsTaskExecutor(port) { true }

        port.traversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
        var observation = executor.performIdleStepAndInspect()
        assertTrue(observation.accepted)
        assertEquals(ReceivedGreetingsTaskExecutor.StepDecision.LIST_CONTINUES, observation.decision)
        assertEquals(1, port.statusReads)

        port.traversalStatusValue = ReceivedGreetingsTraversalStatus.COMPLETE
        observation = executor.performIdleStepAndInspect()
        assertEquals(ReceivedGreetingsTaskExecutor.StepDecision.COMPLETE, observation.decision)

        port.traversalStatusValue = ReceivedGreetingsTraversalStatus.PROFILE_CARD
        observation = executor.performIdleStepAndInspect()
        assertEquals(ReceivedGreetingsTaskExecutor.StepDecision.PROFILE_CARD_PENDING, observation.decision)

        port.traversalStatusValue = ReceivedGreetingsTraversalStatus.ENTRY_NOT_FOUND
        observation = executor.performIdleStepAndInspect()
        assertEquals(ReceivedGreetingsTaskExecutor.StepDecision.ENTRY_NOT_FOUND_RECHECK, observation.decision)

        port.traversalStatusValue = ReceivedGreetingsTraversalStatus.ENTRY_NOT_FOUND
        port.stepAccepted = false
        observation = executor.performIdleStepAndInspect()
        assertEquals(ReceivedGreetingsTaskExecutor.StepDecision.RETRY_REQUIRED, observation.decision)

        port.traversalStatusValue = ReceivedGreetingsTraversalStatus.UNKNOWN
        observation = executor.performIdleStepAndInspect()
        assertEquals(ReceivedGreetingsTaskExecutor.StepDecision.RETRY_REQUIRED, observation.decision)

        val staleExecutor = ReceivedGreetingsTaskExecutor(port) { false }
        val staleObservation = staleExecutor.performIdleStepAndInspect()
        assertFalse(staleObservation.accepted)
        assertEquals(ReceivedGreetingsTaskExecutor.StepDecision.RETRY_REQUIRED, staleObservation.decision)
    }

    @Test
    fun deferredListStepRemainsRetryableAndContinuesAfterReadinessWithoutRestartingTask() {
        val port = FakePagePort()
        var ownsTask = true
        val executor = ReceivedGreetingsTaskExecutor(port) { ownsTask }
        port.traversalStatusValue = ReceivedGreetingsTraversalStatus.SCANNING
        port.stepAccepted = false

        repeat(6) {
            val observation = executor.performIdleStepAndInspect()
            assertFalse(observation.accepted)
            assertEquals(ReceivedGreetingsTaskExecutor.StepDecision.RETRY_REQUIRED, observation.decision)
        }
        port.stepAccepted = true
        val resumed = executor.performIdleStepAndInspect()
        assertTrue(resumed.accepted)
        assertEquals(ReceivedGreetingsTaskExecutor.StepDecision.LIST_CONTINUES, resumed.decision)
        assertEquals(0, port.navigationStarts)
        assertEquals(0, port.currentListStarts)
        assertEquals(0, port.priorityReturns)

        ownsTask = false
        assertFalse(executor.performIdleStepAndInspect().accepted)
        assertEquals(7, port.idleSteps)
    }

    @Test
    fun readOnlyStatusAndManualPageObservationRemainAvailableWithoutUiLease() {
        val port = FakePagePort()
        val executor = ReceivedGreetingsTaskExecutor(port) { false }

        assertTrue(executor.supportsWorkflow())
        assertEquals(
            ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED,
            executor.observeManuallyOpenedPage()
        )
        assertTrue(executor.observePageReadOnly())
        assertEquals(ReceivedGreetingsTraversalStatus.SCANNING, executor.traversalStatus())
        assertEquals(1, port.manualObservations)
        assertEquals(1, port.readOnlyObservations)
    }

    private class FakePagePort : ChatPagePort, ReceivedGreetingsPagePort {
        var navigationStarts = 0
        var idleSteps = 0
        var currentListStarts = 0
        var priorityReturns = 0
        var confirmedReturns = 0
        var backResult = ReceivedGreetingsBackResult.BACK_SUBMITTED
        var detailCompletions = 0
        var manualObservations = 0
        var readOnlyObservations = 0
        var lastDetailSuccess: Boolean? = null
        var traversalStatusValue: ReceivedGreetingsTraversalStatus = ReceivedGreetingsTraversalStatus.SCANNING
        var stepAccepted: Boolean = true
        var statusReads: Int = 0

        override fun supportsTargetPackage(packageName: String): Boolean = true
        override fun inspectChatPage(): ChatPageSnapshot = error("not used")
        override fun refreshKnownChatRegions(previous: ChatPageSnapshot): ChatRegionSnapshot = error("not used")
        override fun supportsReceivedGreetingsIdleWorkflow(): Boolean = true
        override fun beginReceivedGreetingsNavigationTask() { navigationStarts++ }
        override fun performReceivedGreetingsIdleStep(): Boolean { idleSteps++; return stepAccepted }
        override fun beginReceivedGreetingsTaskFromCurrentList(): Boolean { currentListStarts++; return true }
        override fun returnFromReceivedGreetingsForPriorityCheck(): ReceivedGreetingsBackResult {
            priorityReturns++
            return backResult
        }
        override fun confirmReceivedGreetingsCompletionReturn(preserveTraversal: Boolean): Boolean { confirmedReturns++; return true }
        override fun completeReceivedGreetingDetailInspection(success: Boolean): Boolean {
            detailCompletions++
            lastDetailSuccess = success
            return true
        }
        override fun observeManuallyOpenedReceivedGreetingsPage(): ReceivedGreetingsPageArrivalStatus {
            manualObservations++
            return ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED
        }
        override fun observeReceivedGreetingsPage(): Boolean { readOnlyObservations++; return true }
        override fun receivedGreetingsTraversalStatus(): ReceivedGreetingsTraversalStatus {
            statusReads++
            return traversalStatusValue
        }
    }
}


/**
 * Preserves the former arrival-listener regression contracts against the active watcher.
 * The watcher requests a fresh unified snapshot; it must not read/recognize the page itself.
 */
class ReceivedGreetingsPageArrivalListenerTest {
    private fun arrivalWatcherWithSnapshotCallback(
        scheduler: FakeScheduler,
        onSnapshotRequested: () -> Unit
    ) = ReceivedGreetingsPageArrivalWatcher(
        scheduleReadOnlyObservation = { delayMs, callback -> scheduler.schedule(delayMs, callback) },
        onFallbackCheckRequested = {},
        onSnapshotRequested = onSnapshotRequested,
        fallbackDelayMs = { 60_000L }
    )

    @Test
    fun confirmsOnlyAfterAdapterReportsStableListAndDoesNotNavigate() {
        val scheduler = FakeScheduler()
        var snapshotRequests = 0
        val watcher = arrivalWatcherWithSnapshotCallback(scheduler) { snapshotRequests++ }

        assertEquals(
            ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING,
            watcher.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING)
        )
        assertEquals(0, snapshotRequests)
        assertEquals(1, scheduler.pendingCount())
        assertEquals(350L, scheduler.nextDelay())

        scheduler.runNext()
        assertEquals(1, snapshotRequests)

        assertEquals(
            ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED,
            watcher.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED)
        )
        assertEquals(0, scheduler.pendingCount())
    }

    @Test
    fun unrelatedAndIntermediatePagesScheduleOnlyOneLowFrequencyFallback() {
        val scheduler = FakeScheduler()
        var fallbackRequests = 0
        val watcher = ReceivedGreetingsPageArrivalWatcher(
            scheduleReadOnlyObservation = { delayMs, callback -> scheduler.schedule(delayMs, callback) },
            onFallbackCheckRequested = { fallbackRequests++ },
            fallbackDelayMs = { 60_000L }
        )

        assertEquals(
            ReceivedGreetingsPageArrivalStatus.WAITING_FOR_USER_NAVIGATION,
            watcher.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.WAITING_FOR_USER_NAVIGATION)
        )
        assertEquals(1, scheduler.pendingCount())
        assertEquals(60_000L, scheduler.nextDelay())

        scheduler.runNext()
        assertEquals(1, fallbackRequests)
        assertEquals(1, scheduler.pendingCount())
        assertEquals(60_000L, scheduler.nextDelay())

        watcher.onPageChangeEvent()
        assertEquals(0, scheduler.pendingCount())

        val transitionWatcher = ReceivedGreetingsPageArrivalWatcher(
            scheduleReadOnlyObservation = { delayMs, callback -> scheduler.schedule(delayMs, callback) },
            onFallbackCheckRequested = { fallbackRequests++ },
            fallbackDelayMs = { 60_000L }
        )
        assertEquals(
            ReceivedGreetingsPageArrivalStatus.INTERMEDIATE_PAGE,
            transitionWatcher.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.INTERMEDIATE_PAGE)
        )
        assertEquals(1, scheduler.pendingCount())
        assertEquals(60_000L, scheduler.nextDelay())
    }

    @Test
    fun stabilityRetriesAreBoundedThenLowFrequencyFallbackContinuesIndefinitely() {
        val scheduler = FakeScheduler()
        var snapshotRequests = 0
        var fallbacks = 0
        val watcher = ReceivedGreetingsPageArrivalWatcher(
            scheduleReadOnlyObservation = { delayMs, callback -> scheduler.schedule(delayMs, callback) },
            onFallbackCheckRequested = { fallbacks++ },
            onSnapshotRequested = { snapshotRequests++ },
            retryDelayMs = 350L,
            maxStabilityRetries = 8,
            fallbackDelayMs = { 60_000L }
        )

        watcher.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING)
        repeat(8) {
            assertEquals(350L, scheduler.nextDelay())
            scheduler.runNext()
            watcher.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING)
        }

        assertEquals(8, snapshotRequests) // Initial sample plus eight requested fresh samples.
        assertEquals(1, scheduler.pendingCount())
        assertEquals(60_000L, scheduler.nextDelay())

        scheduler.runNext()
        assertEquals(1, fallbacks)
        assertEquals(1, scheduler.pendingCount())
        assertEquals(60_000L, scheduler.nextDelay())

        scheduler.runNext()
        assertEquals(2, fallbacks)
        assertEquals(1, scheduler.pendingCount())
    }

    @Test
    fun pageChangeCancelsFallbackAndRepeatedEventsDoNotCreateConcurrentRetries() {
        val scheduler = FakeScheduler()
        var snapshotRequests = 0
        val watcher = arrivalWatcherWithSnapshotCallback(scheduler) { snapshotRequests++ }

        assertEquals(
            ReceivedGreetingsPageArrivalStatus.NOT_TARGET,
            watcher.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.NOT_TARGET)
        )
        assertEquals(60_000L, scheduler.nextDelay())

        watcher.onPageChangeEvent()
        assertEquals(0, scheduler.pendingCount())
        assertEquals(
            ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING,
            watcher.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING)
        )
        assertEquals(1, scheduler.pendingCount())

        // A fresh sample cancels the prior retry and schedules only one new retry.
        watcher.onPageChangeEvent()
        assertEquals(
            ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING,
            watcher.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING)
        )
        assertEquals(1, scheduler.pendingCount())
        assertEquals(0, snapshotRequests)

        scheduler.runNext()
        assertEquals(1, snapshotRequests)
        assertEquals(
            ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED,
            watcher.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED)
        )
        assertEquals(0, scheduler.pendingCount())
    }

    @Test
    fun resetCancelsBothPendingTimersAndInvalidatesTheirCallbacks() {
        val scheduler = FakeScheduler()
        var fallbackRequests = 0
        var snapshotRequests = 0
        val watcher = ReceivedGreetingsPageArrivalWatcher(
            scheduleReadOnlyObservation = { delayMs, callback -> scheduler.schedule(delayMs, callback) },
            onFallbackCheckRequested = { fallbackRequests++ },
            onSnapshotRequested = { snapshotRequests++ },
            fallbackDelayMs = { 60_000L }
        )

        watcher.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING)
        assertTrue(scheduler.pendingCount() > 0)
        watcher.reset()
        assertEquals(0, scheduler.pendingCount())
        assertFalse(scheduler.hasPendingDelay(350L))
        scheduler.runCancelledCallbacks()
        assertEquals(0, snapshotRequests)
        assertEquals(0, fallbackRequests)
        assertEquals(0, scheduler.pendingCount())

        val fallbackWatcher = ReceivedGreetingsPageArrivalWatcher(
            scheduleReadOnlyObservation = { delayMs, callback -> scheduler.schedule(delayMs, callback) },
            onFallbackCheckRequested = { fallbackRequests++ },
            fallbackDelayMs = { 60_000L }
        )
        fallbackWatcher.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.NOT_TARGET)
        assertTrue(scheduler.hasPendingDelay(60_000L))
        fallbackWatcher.reset()
        assertEquals(0, scheduler.pendingCount())
        scheduler.runCancelledCallbacks()
        assertEquals(0, fallbackRequests)
        assertEquals(0, scheduler.pendingCount())
    }

    @Test
    fun freshConfirmedSnapshotSupersedesPendingRetryWithoutDoubleConfirmation() {
        val scheduler = FakeScheduler()
        var snapshotRequests = 0
        val watcher = arrivalWatcherWithSnapshotCallback(scheduler) { snapshotRequests++ }

        watcher.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING)
        assertEquals(1, scheduler.pendingCount())
        assertEquals(
            ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED,
            watcher.onPageSnapshotAvailable(ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED)
        )
        assertEquals(0, scheduler.pendingCount())
        scheduler.runCancelledCallbacks()
        assertEquals(0, snapshotRequests)
        assertEquals(0, scheduler.pendingCount())
    }

    private class FakeScheduler : TaskScheduler {
        private data class Entry(val delay: Long, val task: () -> Unit, var cancelled: Boolean = false)
        private val entries = mutableListOf<Entry>()

        override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
            val entry = Entry(delayMillis, task)
            entries += entry
            return ScheduledTask { entry.cancelled = true }
        }

        fun pendingCount(): Int = entries.count { !it.cancelled }
        fun nextDelay(): Long = entries.firstOrNull { !it.cancelled }?.delay ?: -1L
        fun hasPendingDelay(delayMillis: Long): Boolean = entries.any { !it.cancelled && it.delay == delayMillis }

        fun runNext() {
            val entry = entries.firstOrNull { !it.cancelled } ?: error("No pending task")
            entry.cancelled = true
            entry.task()
        }

        fun runCancelledCallbacks() {
            entries.filter { it.cancelled }.toList().forEach { it.task() }
        }
    }
}

/** Existing greetings-cadence cases now exercise the shared runtime recovery scheduler. */
class ReceivedGreetingsRetryScheduleTest {
    @Test
    fun sharedRecoveryRetriesIncreaseAndThenRemainAtTheLowFrequencyCeiling() {
        assertEquals(500L, RecoveryScheduler.readOnlyRetryDelayMs(1))
        assertEquals(1_000L, RecoveryScheduler.readOnlyRetryDelayMs(2))
        assertEquals(2_000L, RecoveryScheduler.readOnlyRetryDelayMs(3))
        assertEquals(5_000L, RecoveryScheduler.readOnlyRetryDelayMs(4))
        assertEquals(10_000L, RecoveryScheduler.readOnlyRetryDelayMs(5))
        assertEquals(30_000L, RecoveryScheduler.readOnlyRetryDelayMs(6))
        assertEquals(30_000L, RecoveryScheduler.readOnlyRetryDelayMs(7))
        assertEquals(30_000L, RecoveryScheduler.readOnlyRetryDelayMs(100))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroRetryNumber() {
        RecoveryScheduler.readOnlyRetryDelayMs(0)
    }
}


class ReceivedGreetingsTaskFlowControllerTest {
    @Test
    fun capturedReadEvidenceDoesNotFollowAReplacedGreetingVisit() {
        val flow = createFlow(SharedGreetingsFlowPagePort())
        val contract: AiReplyTaskFlow = flow
        fun facts() = TaskAdmissionFacts(
            sessionRunStarted = true, aiReplyActive = true, taskActive = true, taskOwned = true,
            recoveryPending = false, recoverySourceTaskId = null, recoveryRunGeneration = 1L,
            runGeneration = 1L, visitToken = "visit-a", targetPackage = { "com.immomo.momo" },
            currentTaskLease = { null }, hasTaskCoordinator = false
        )
        assertNull(contract.captureReadEvidence(::facts))
        val first = GreetingChatBinding("row-a", "id-a", "Alice", "chat-a", "window-a", 1L, "visit-a", null)
        flow.replaceGreetingVisit { first }
        assertTrue(contract.currentVisitEvidence === first)
        val evidence = requireNotNull(contract.captureReadEvidence(::facts))
        assertEquals("window-a", evidence.windowSessionKey)
        assertEquals("visit-a", evidence.visitToken)
        assertEquals(1L, evidence.runGeneration)
        flow.replaceGreetingVisit { first.copy(rowKeyHash = "row-b", contactId = "id-b", visitToken = "visit-b") }
        val snapshot = ChatPageSnapshot(
            packageName = "com.immomo.momo", activityClass = "ChatActivity",
            pageKind = ChatPageKind.CHAT_DETAIL_CANDIDATE, scannedNodeCount = 0,
            editableInputCount = 0, messageListCount = 0, sendActionCount = 0,
            messageRelatedViewIdCount = 0, hasChatTab = false, messageListTarget = null, inputFieldTarget = null
        )
        assertEquals("READ_GENERATION_CHANGED", evidence.rejectFresh(snapshot))
        assertEquals("visit-b", contract.currentVisitEvidence?.visitToken)
    }

    @Test
    fun replacingVisitRetiresOnlyPriorReceiptBeforeCreatingNewBinding() {
        val flow = createFlow(SharedGreetingsFlowPagePort())
        val first = GreetingChatBinding("row-a", "id-a", "Alice", "chat-a", "window-a", 1L, "visit-a", null)
        val second = first.copy(rowKeyHash = "row-b", contactId = "id-b", visitToken = "visit-b")
        flow.replaceGreetingVisit { first }
        flow.retainConfirmedGreetingSend(first, "receipt-a")
        val receipt = requireNotNull(flow.confirmedGreetingSend)
        receipt.sendJournalSaved = true
        receipt.finalSampleSaved = true
        flow.replaceGreetingVisit {
            assertTrue(flow.confirmedGreetingSend == null)
            assertTrue(flow.greetingChatBinding === first)
            second
        }
        assertTrue(flow.greetingChatBinding === second)
        assertTrue(flow.confirmedGreetingSend == null)
        flow.retainConfirmedGreetingSend(second, "receipt-b")
        val next = requireNotNull(flow.confirmedGreetingSend)
        assertTrue(next.binding === second)
        assertEquals("receipt-b", next.confirmationId)
        assertFalse(next.sendJournalSaved)
        assertFalse(next.finalSampleSaved)
    }

    @Test
    fun clearingVisitDropsInMemoryReceiptWithoutCompletingAdapterRow() {
        val port = SharedGreetingsFlowPagePort()
        val flow = createFlow(port)
        val binding = GreetingChatBinding("row", "id", "Alice", "chat", "window", 1L, "visit", null)
        flow.replaceGreetingVisit { binding }
        flow.retainConfirmedGreetingSend(binding, "receipt")
        flow.clearGreetingVisit()
        assertTrue(flow.greetingChatBinding == null)
        assertTrue(flow.confirmedGreetingSend == null)
        assertFalse(flow.isActive)
        assertEquals(0, port.idleSteps)
    }

    @Test
    fun navigationStartAndConfirmedListStartKeepLifecycleTransitionsInOneOwner() {
        val port = SharedGreetingsFlowPagePort()
        val flow = createFlow(port)

        assertTrue(flow.claimOwnership("start greetings"))
        assertEquals(ReceivedGreetingsTaskFlowController.StartResult.STARTED, flow.beginNavigationTask())
        assertTrue(flow.isActive)
        assertEquals(1, port.navigationStarts)

        flow.reset()
        assertTrue(flow.claimOwnership("confirmed list"))
        assertEquals(ReceivedGreetingsTaskFlowController.StartResult.STARTED, flow.beginFromConfirmedList())
        assertTrue(flow.isActive)
        assertEquals(1, port.currentListStarts)
    }

    @Test
    fun unsupportedCapabilitiesAreReportedBeforeAdapterStart() {
        val port = SharedGreetingsFlowPagePort().apply { workflowSupported = false }
        val flow = createFlow(port)

        assertTrue(flow.claimOwnership("start greetings"))
        assertEquals(
            ReceivedGreetingsTaskFlowController.StartResult.NOT_SUPPORTED,
            flow.beginNavigationTask()
        )
        assertFalse(flow.isActive)
        assertEquals(0, port.navigationStarts)
    }

    @Test
    fun failedConfirmedListStartDoesNotMarkTaskStarted() {
        val port = SharedGreetingsFlowPagePort().apply { currentListStartAccepted = false }
        val flow = createFlow(port)

        assertTrue(flow.claimOwnership("confirmed list"))
        assertEquals(
            ReceivedGreetingsTaskFlowController.StartResult.START_FAILED,
            flow.beginFromConfirmedList()
        )
        assertFalse(flow.isActive)
        assertEquals(1, port.currentListStarts)
    }

    @Test
    fun classifiedPageSnapshotProducesStableProgressDecisions() {
        val port = SharedGreetingsFlowPagePort()
        val flow = createFlow(port)
        assertTrue(flow.claimOwnership("test"))
        assertEquals(ReceivedGreetingsTaskFlowController.StartResult.STARTED, flow.beginFromConfirmedList())

        port.status = ReceivedGreetingsTraversalStatus.ENTRY_NOT_FOUND
        assertEquals(
            ReceivedGreetingsTaskFlowController.DecisionKind.ENTRY_NOT_FOUND,
            flow.evaluatePageSnapshot(ChatPageKind.CHAT_LIST).kind
        )

        port.status = ReceivedGreetingsTraversalStatus.COMPLETE
        assertEquals(
            ReceivedGreetingsTaskFlowController.DecisionKind.COMPLETE,
            flow.evaluatePageSnapshot(ChatPageKind.NON_CHAT).kind
        )

        port.status = ReceivedGreetingsTraversalStatus.DETAIL_READY
        assertEquals(
            ReceivedGreetingsTaskFlowController.DecisionKind.DETAIL_READY,
            flow.evaluatePageSnapshot(ChatPageKind.CHAT_DETAIL_CANDIDATE).kind
        )
        assertEquals(
            ReceivedGreetingsTaskFlowController.DecisionKind.WAIT_FOR_DETAIL_PAGE,
            flow.evaluatePageSnapshot(ChatPageKind.CHAT_LIST).kind
        )
    }

    @Test
    fun classifiedPageStepMapsAdapterOutcomesWithoutOwningRecoveryRetryLedger() {
        val port = SharedGreetingsFlowPagePort()
        val flow = createFlow(port)
        assertTrue(flow.claimOwnership("test"))
        assertEquals(ReceivedGreetingsTaskFlowController.StartResult.STARTED, flow.beginFromConfirmedList())

        port.status = ReceivedGreetingsTraversalStatus.SCANNING
        assertEquals(
            ReceivedGreetingsTaskFlowController.DecisionKind.LIST_CONTINUES,
            flow.evaluatePageSnapshot(ChatPageKind.CHAT_LIST).kind
        )
        assertEquals(1, port.idleSteps)

        port.status = ReceivedGreetingsTraversalStatus.PROFILE_CARD
        assertEquals(
            ReceivedGreetingsTaskFlowController.DecisionKind.PROFILE_CARD_PENDING,
            flow.evaluatePageSnapshot(ChatPageKind.CHAT_LIST).kind
        )

        port.status = ReceivedGreetingsTraversalStatus.UNKNOWN
        port.stepAccepted = false
        assertEquals(
            ReceivedGreetingsTaskFlowController.DecisionKind.RETRY_REQUIRED,
            flow.evaluatePageSnapshot(ChatPageKind.NON_CHAT).kind
        )
    }

    @Test
    fun classifiedMissingEntryAndUnclassifiedMissingEntryKeepTheirDifferentSemantics() {
        val port = SharedGreetingsFlowPagePort()
        val flow = createFlow(port)
        assertTrue(flow.claimOwnership("test"))
        assertEquals(ReceivedGreetingsTaskFlowController.StartResult.STARTED, flow.beginFromConfirmedList())

        port.status = ReceivedGreetingsTraversalStatus.ENTRY_NOT_FOUND
        port.stepAccepted = false
        assertEquals(
            ReceivedGreetingsTaskFlowController.DecisionKind.ENTRY_NOT_FOUND,
            flow.evaluatePageSnapshot(ChatPageKind.CHAT_LIST).kind
        )
        assertEquals(
            ReceivedGreetingsTaskFlowController.DecisionKind.RETRY_REQUIRED,
            flow.evaluateUnclassifiedPageSnapshot().kind
        )
    }

    @Test
    fun unclassifiedListProgressNeverExecutesBusinessStepOrAdvancesTraversal() {
        val port = SharedGreetingsFlowPagePort()
        val flow = createFlow(port)
        assertTrue(flow.claimOwnership("test"))

        port.status = ReceivedGreetingsTraversalStatus.SCANNING
        assertEquals(
            ReceivedGreetingsTaskFlowController.DecisionKind.RETRY_REQUIRED,
            flow.evaluateUnclassifiedPageSnapshot().kind
        )
        assertEquals(0, port.idleSteps)

        port.status = ReceivedGreetingsTraversalStatus.PROFILE_CARD
        assertEquals(
            ReceivedGreetingsTaskFlowController.DecisionKind.RETRY_REQUIRED,
            flow.evaluateUnclassifiedPageSnapshot().kind
        )
    }

    @Test
    fun lifecycleOwnsReturnPendingIndependentlyOfRecoveryScheduling() {
        val port = SharedGreetingsFlowPagePort()
        val flow = createFlow(port)
        assertTrue(flow.claimOwnership("start"))
        assertEquals(ReceivedGreetingsTaskFlowController.StartResult.STARTED, flow.beginFromConfirmedList())

        flow.requestExhaustedReturn()
        assertTrue(flow.isActive)
        assertTrue(flow.awaitingNormalInboxAfterReturn)
        assertTrue(flow.ownsTask())
        assertFalse(flow.returnRequested)
        flow.markReturnRequested()
        port.status = ReceivedGreetingsTraversalStatus.UNKNOWN
        assertEquals(ReceivedGreetingsTaskFlowController.DecisionKind.RETURN_PENDING,
            flow.evaluatePageSnapshot(ChatPageKind.NON_CHAT).kind)
        assertTrue(flow.returnRequested)
        assertEquals(0, port.idleSteps)
        assertFalse(flow.finishVerifiedHandoff())
        assertTrue(flow.isActive)
        assertTrue(flow.confirmCompletionReturn())
        assertTrue(flow.finishVerifiedHandoff())
        assertFalse(flow.isActive)
        assertFalse(flow.awaitingNormalInboxAfterReturn)
        assertFalse(flow.returnRequested)
    }

    @Test
    fun confirmedInboxCleanupIsIdempotentUntilLeaseHandoffCompletes() {
        val port = SharedGreetingsFlowPagePort()
        val flow = createFlow(port)
        assertTrue(flow.claimOwnership("start"))
        assertEquals(ReceivedGreetingsTaskFlowController.StartResult.STARTED, flow.beginFromConfirmedList())
        flow.requestExhaustedReturn()
        flow.markReturnRequested()
        assertTrue(flow.confirmCompletionReturn())
        assertTrue(flow.confirmCompletionReturn())
        assertEquals(1, port.confirmedReturns)
        assertFalse(port.preservedTraversal)
        assertTrue(flow.isActive)
        assertTrue(flow.awaitingNormalInboxAfterReturn)
        assertEquals(ReceivedGreetingsBackResult.WAITING_FOR_PAGE_CONFIRMATION, flow.returnForPriorityCheck())
        flow.finishVerifiedHandoff()
        assertFalse(flow.confirmCompletionReturn())
        assertFalse(flow.isActive)
    }

    @Test
    fun queuedHandoffRetainsOriginalTaskUntilTerminalAndIndependentInbox() {
        val port = SharedGreetingsFlowPagePort().apply { deferBackReceipt = true }
        val flow = createFlow(port)
        assertTrue(flow.claimOwnership("start"))
        assertEquals(ReceivedGreetingsTaskFlowController.StartResult.STARTED, flow.beginFromConfirmedList())
        assertTrue(flow.requestSafeHandoffReturn())
        var ownerCurrent = true
        var sourceCurrent = true
        val results = mutableListOf<ReceivedGreetingsBackResult>()
        val deliver: (ReceivedGreetingsBackResult) -> Unit = {
            results.add(it)
            if (it == ReceivedGreetingsBackResult.BACK_SUBMITTED) flow.markReturnRequested()
        }
        assertEquals(ReceivedGreetingsBackResult.GESTURE_IN_FLIGHT,
            flow.returnForPriorityCheck({ ownerCurrent }, { sourceCurrent }, deliver))
        assertFalse(flow.returnRequested)
        assertTrue(flow.ownsTask())
        assertEquals(0, port.confirmedReturns)
        assertFalse(flow.finishVerifiedHandoff())
        val callback = requireNotNull(port.pendingBackReceipt)
        assertEquals(ReceivedGreetingsBackResult.GESTURE_IN_FLIGHT,
            flow.returnForPriorityCheck({ ownerCurrent }, { sourceCurrent }, deliver))
        assertEquals(1, port.backCalls)
        callback(ReceivedGreetingsBackResult.BACK_SUBMITTED)
        assertEquals(listOf(ReceivedGreetingsBackResult.BACK_SUBMITTED), results)
        assertTrue(flow.returnRequested)
        assertFalse(flow.finishVerifiedHandoff())
        assertEquals(0, port.confirmedReturns)
        assertTrue(flow.confirmCompletionReturn())
        assertEquals(1, port.confirmedReturns)
        assertTrue(port.preservedTraversal)
        assertEquals(ReceivedGreetingsBackResult.WAITING_FOR_PAGE_CONFIRMATION,
            flow.returnForPriorityCheck({ ownerCurrent }, { sourceCurrent }, deliver))
        assertEquals(1, port.backCalls)
        assertTrue(flow.finishVerifiedHandoff())
        ownerCurrent = false
        sourceCurrent = false
        callback(ReceivedGreetingsBackResult.BACK_SUBMITTED)
        assertEquals(1, results.size)
    }

    @Test
    fun safeHandoffReturnsWhileStillScanningWithoutFakingTraversalCompletion() {
        val port = SharedGreetingsFlowPagePort()
        val flow = createFlow(port)
        assertTrue(flow.claimOwnership("start"))
        assertEquals(ReceivedGreetingsTaskFlowController.StartResult.STARTED, flow.beginFromConfirmedList())
        assertEquals(ReceivedGreetingsBackResult.SOURCE_UNVERIFIED, flow.returnForPriorityCheck())
        assertEquals(0, port.backCalls)

        assertTrue(flow.requestSafeHandoffReturn())
        val decision = flow.evaluatePageSnapshot(ChatPageKind.NON_CHAT)
        assertEquals(ReceivedGreetingsTaskFlowController.DecisionKind.RETURN_PENDING, decision.kind)
        assertEquals(ReceivedGreetingsTraversalStatus.SCANNING, decision.status)
        assertEquals(0, port.idleSteps)
        assertTrue(flow.ownsTask())
        assertEquals(ReceivedGreetingsBackResult.BACK_SUBMITTED, flow.returnForPriorityCheck())
        flow.markReturnRequested()
        assertTrue(flow.confirmCompletionReturn())
        assertTrue(port.preservedTraversal)
        assertEquals(1, port.confirmedReturns)
        assertEquals(1, port.backCalls)
        flow.finishVerifiedHandoff()
        assertFalse(flow.isActive)
    }





    @Test
    fun safeHandoffRequiresActiveLeaseAndIdleListProgress() {
        val port = SharedGreetingsFlowPagePort()
        val flow = createFlow(port)
        assertFalse(flow.requestSafeHandoffReturn())
        assertTrue(flow.claimOwnership("start"))
        assertEquals(ReceivedGreetingsTaskFlowController.StartResult.STARTED, flow.beginFromConfirmedList())
        for (status in listOf(
            ReceivedGreetingsTraversalStatus.NAVIGATING,
            ReceivedGreetingsTraversalStatus.DETAIL_READY,
            ReceivedGreetingsTraversalStatus.UNKNOWN,
            ReceivedGreetingsTraversalStatus.PROFILE_CARD
        )) {
            port.status = status
            assertFalse(flow.requestSafeHandoffReturn())
            assertFalse(flow.awaitingNormalInboxAfterReturn)
        }
        assertEquals(0, port.backCalls)
        assertTrue(flow.releaseOwnership("test lease loss"))
        port.status = ReceivedGreetingsTraversalStatus.SCANNING
        assertFalse(flow.requestSafeHandoffReturn())
    }

    private fun createFlow(port: SharedGreetingsFlowPagePort): ReceivedGreetingsTaskFlowController {
        val ownership = AiReplyTaskLeaseOwner(
            coordinator = TaskCoordinator(UiOperationOwnershipCoordinator()),
            currentRunGeneration = { 1L },
            onLog = {}
        )
        ownership.beginRun(1L)
        return ReceivedGreetingsTaskFlowController(ownership, port)
    }

}

private class SharedGreetingsFlowPagePort : ChatPagePort, ReceivedGreetingsPagePort {
    var deferBackReceipt = false
    var pendingBackReceipt: ((ReceivedGreetingsBackResult) -> Unit)? = null
    var navigationStarts = 0
    var idleSteps = 0
    var currentListStarts = 0
    var confirmedReturns = 0
    var preservedTraversal = false
    var backCalls = 0
    var status = ReceivedGreetingsTraversalStatus.SCANNING
    var stepAccepted = true
    var workflowSupported = true
    var currentListStartAccepted = true

    override fun supportsTargetPackage(packageName: String): Boolean = true
    override fun inspectChatPage(): ChatPageSnapshot = error("not used")
    override fun refreshKnownChatRegions(previous: ChatPageSnapshot): ChatRegionSnapshot = error("not used")
    override fun supportsReceivedGreetingsIdleWorkflow(): Boolean = workflowSupported
    override fun beginReceivedGreetingsNavigationTask() { navigationStarts++ }
    override fun performReceivedGreetingsIdleStep(): Boolean { idleSteps++; return stepAccepted }
    override fun beginReceivedGreetingsTaskFromCurrentList(): Boolean {
        currentListStarts++
        return currentListStartAccepted
    }
    override fun returnFromReceivedGreetingsForPriorityCheck(
        ownerCurrent: () -> Boolean, sourceCurrent: () -> Boolean,
        onTerminal: (ReceivedGreetingsBackResult) -> Unit
    ): ReceivedGreetingsBackResult {
        if (!deferBackReceipt) return super<ReceivedGreetingsPagePort>.returnFromReceivedGreetingsForPriorityCheck(
            ownerCurrent, sourceCurrent, onTerminal)
        if (!ownerCurrent() || !sourceCurrent()) return ReceivedGreetingsBackResult.SOURCE_UNVERIFIED
        if (pendingBackReceipt == null) {
            backCalls++
            pendingBackReceipt = { result ->
                pendingBackReceipt = null
                onTerminal(result)
            }
        }
        return ReceivedGreetingsBackResult.GESTURE_IN_FLIGHT
    }
    override fun returnFromReceivedGreetingsForPriorityCheck(): ReceivedGreetingsBackResult {
        backCalls++
        return ReceivedGreetingsBackResult.BACK_SUBMITTED
    }
    override fun confirmReceivedGreetingsCompletionReturn(preserveTraversal: Boolean): Boolean {
        confirmedReturns++
        preservedTraversal = preserveTraversal
        return true
    }
    override fun completeReceivedGreetingDetailInspection(success: Boolean): Boolean = true
    override fun observeManuallyOpenedReceivedGreetingsPage(): ReceivedGreetingsPageArrivalStatus =
        ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED
    override fun observeReceivedGreetingsPage(): Boolean = true
    override fun receivedGreetingsTraversalStatus(): ReceivedGreetingsTraversalStatus = status
}
