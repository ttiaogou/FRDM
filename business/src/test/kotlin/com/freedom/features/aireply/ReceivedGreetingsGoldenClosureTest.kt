package com.freedom.features.aireply

import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.ports.ChatPagePort
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ChatRegionSnapshot
import com.freedom.features.aireply.ports.ReceivedGreetingsTraversalStatus
import com.freedom.features.aireply.ports.ReceivedGreetingsSendReturnJournal
import com.freedom.features.aireply.ports.ReceivedGreetingsSendReturnPhase
import com.freedom.features.aireply.ports.ReceivedGreetingsSendReturnRecord
import com.freedom.features.aireply.ai.VisibleDraftContext
import com.freedom.features.aireply.domain.message.ChatMessage
import com.freedom.features.aireply.domain.message.ChatMessageBatch
import com.freedom.features.aireply.domain.message.ChatMessageDirection
import com.freedom.features.aireply.domain.message.ChatMessageType
import com.freedom.features.aireply.domain.message.DirectionEvidence
import com.freedom.features.aireply.domain.message.MessageContentQuality
import com.freedom.features.aireply.domain.message.MessageReadStatus
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.aireply.ports.ReceivedGreetingsSendReturnRepository
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.freedom.features.aireply.ports.*
import com.freedom.features.aireply.ports.ReceivedGreetingsPageArrivalStatus
import com.freedom.features.aireply.ports.ReceivedGreetingsBackResult
import org.junit.Assert.assertNull
import com.freedom.features.recovery.*
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler

/** The single primary business entry for the received-greetings closure. */
class ReceivedGreetingsGoldenClosureTest {
    @Test
    fun l10cTwoCompleteSlicesCanAlternateAgainWithoutReplayingOldReceipts() =
        GoldenRuntimeFailureInjections.l10cTwoCompleteSlicesCanAlternateAgainWithoutReplayingOldReceipts()

    @Test
    fun handsOffReadsConfirmsReturnsToPrivateAndCountsOnlyConfirmedGreeting() {
        val port = GoldenPagePort()
        val ownership = AiReplyTaskOwnership(TaskCoordinator(UiOperationOwnershipCoordinator()), { 1L }, {})
        val flow = ReceivedGreetingsTaskFlowController(ownership, port)
        val privateTask = PrivateMessagesTaskController(ownership)
        privateTask.beginRun(1L)
        assertTrue(privateTask.claimOwnership("private slice complete"))
        assertTrue(flow.claimOwnership("handoff to greetings"))
        assertFalse(privateTask.ownsTask())
        assertEquals(ReceivedGreetingsTaskFlowController.StartResult.STARTED, flow.beginFromConfirmedList())

        port.status = ReceivedGreetingsTraversalStatus.SCANNING
        val trace = mutableListOf<String>()
        val greetingListRead = flow.evaluatePageSnapshot(ChatPageKind.CHAT_LIST)
        trace += "READ:${greetingListRead.kind}"
        port.status = ReceivedGreetingsTraversalStatus.DETAIL_READY
        trace += "DETAIL:${flow.evaluatePageSnapshot(ChatPageKind.CHAT_DETAIL_CANDIDATE).kind}"
        assertTrue(flow.completeNoSendDetailInspection())
        trace += "RETURN:${port.noSendReturns}"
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
        trace += "READ:VERIFIED_GREETING_CONTEXT"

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
        assertEquals(0, ownership.greetingSliceQuota.completed)
        assertTrue(journal.confirmVerifiedReturn("greeting-row-1", "contact-1"))
        assertEquals(ReceivedGreetingsSendReturnPhase.RETURN_VERIFIED,
            journal.findByRow("greeting-row-1")?.phase)
        trace += "SEND_RETURN:CONFIRMED_AND_RETURNED"
        port.status = ReceivedGreetingsTraversalStatus.COMPLETE

        val quota = ownership.greetingSliceQuota
        val confirmed = requireNotNull(journal.findByRow("greeting-row-1"))
        assertTrue(quota.record(confirmed.sendConfirmationHash, confirmed.rowKeyHash))
        assertFalse(quota.record(confirmed.sendConfirmationHash, confirmed.rowKeyHash))
        assertEquals(1, quota.completed)
        trace += "COUNT:${quota.completed}"
        assertTrue(flow.requestSafeHandoffReturn(AiReplyTaskYieldReason.SAFE_SESSION_BOUNDARY))
        assertTrue(flow.releaseOwnership("greetings slice complete"))
        assertTrue(privateTask.claimOwnership("return to private"))
        trace += "HANDOFF:PRIVATE_RESUMED"
        assertEquals(listOf("READ:LIST_CONTINUES", "DETAIL:DETAIL_READY", "RETURN:1",
            "READ:VERIFIED_GREETING_CONTEXT",
            "SEND_RETURN:CONFIRMED_AND_RETURNED", "COUNT:1", "HANDOFF:PRIVATE_RESUMED"), trace)
        GoldenRuntimeFailureInjections.verifyGreetingPersistenceFailureBlocksReturn()
        GoldenRuntimeFailureInjections.verifyOwnedGreetingIdentityNavigationRetainsOriginalVisit()
        GoldenRuntimeFailureInjections.verifyGreetingDetailRecoveryRetainsVisit()
        GoldenRuntimeFailureInjections.verifyDraftChunkRecovery(ReceivedGreetingsTaskController.TASK_ID)
    }

    private class GoldenPagePort : ChatPagePort {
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
            com.freedom.features.aireply.ports.ReceivedGreetingsBackResult.BACK_SUBMITTED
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
            val port = FakePagePort()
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
            val port = FakePagePort()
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

        private fun createFlow(port: FakePagePort): ReceivedGreetingsTaskFlowController {
            val ownership = AiReplyTaskOwnership(
                coordinator = TaskCoordinator(UiOperationOwnershipCoordinator()),
                currentRunGeneration = { 1L },
                onLog = {}
            )
            ownership.beginRun(1L)
            return ReceivedGreetingsTaskFlowController(ownership, port)
        }

        private class FakePagePort : ChatPagePort {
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
            val scheduler = FakeScheduler()
            val repository = FakeRecoveryScheduleRepository()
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
            val scheduler = FakeScheduler()
            val repository = FakeRecoveryScheduleRepository()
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

        private class FakeRecoveryScheduleRepository : RecoveryScheduleRepository {
            private var current: RecoveryScheduleSnapshot? = null
            var saveCount: Int = 0
                private set
            var clearCount: Int = 0
                private set

            override fun load(): RecoveryScheduleSnapshot? = current

            override fun save(snapshot: RecoveryScheduleSnapshot) {
                current = snapshot
                saveCount++
            }

            override fun clear() {
                current = null
                clearCount++
            }
        }

        private class FakeScheduler : TaskScheduler {
            private data class Entry(
                val delayMs: Long,
                val task: () -> Unit,
                var cancelled: Boolean = false
            )

            private val entries = mutableListOf<Entry>()

            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
                val entry = Entry(delayMillis, task)
                entries += entry
                return ScheduledTask { entry.cancelled = true }
            }

            fun pendingDelays(): List<Long> = entries.filterNot { it.cancelled }.map { it.delayMs }

            fun runCancelled(delayMs: Long) {
                val entry = entries.firstOrNull { it.cancelled && it.delayMs == delayMs }
                    ?: error("No cancelled task with delay=$delayMs")
                entry.task()
            }

            fun runNext(delayMs: Long) {
                val entry = entries.firstOrNull { !it.cancelled && it.delayMs == delayMs }
                    ?: error("No pending task with delay=$delayMs")
                entry.cancelled = true
                entry.task()
            }
        }
    }
}
