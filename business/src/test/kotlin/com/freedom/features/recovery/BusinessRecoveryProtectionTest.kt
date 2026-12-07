package com.freedom.features.recovery
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiDeferredRowCheckpointRecord
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRecord

import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.freedom.features.accountbrowse.AccountBrowseRecoveryCheckpointAdapter
import com.freedom.features.accountbrowse.ports.AccountBrowseCheckpoint
import com.freedom.features.aireply.privatemessages.recovery.PrivateMessagesRecoveryCheckpointAdapter
import com.freedom.features.aireply.receivedgreetings.recovery.ReceivedGreetingsRecoveryCheckpointAdapter
import com.freedom.features.aireply.ports.PrivateMessagesTraversalCheckpoint
import org.junit.Assert.assertThrows
import com.freedom.core.runtime.PageFingerprint
import com.freedom.core.runtime.PageObservationCoordinator
import com.freedom.features.accountbrowse.DynamicFeedRecoveryRouteAdapter
import com.freedom.features.aireply.privatemessages.recovery.ChatDetailRecoveryRouteAdapter
import com.freedom.features.aireply.privatemessages.recovery.MessageListRecoveryRouteAdapter
import com.freedom.features.aireply.receivedgreetings.recovery.ReceivedGreetingsRecoveryRouteAdapter
import com.freedom.core.runtime.RunMode
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import com.freedom.core.runtime.UiWriteAuthorization
import com.freedom.core.runtime.UiWriteScope

class R02RecoveryTraceTest {
    @Test
    fun boundedBackoffContinuesUntilMatchingUserStop() {
        val scheduler = SharedRecoveryTestScheduler()
        val observations = mutableListOf<RecoveryScheduleSnapshot>()
        val recovery = RecoveryScheduler(scheduler, { 1_000L }, observations::add)
        val id = identity()
        val trace = mutableListOf<String>()
        recovery.begin(id)
        val expected = listOf(500L, 1_000L, 2_000L, 5_000L, 10_000L, 30_000L, 30_000L)
        for (delay in expected) {
            trace += "next:${scheduler.pendingDelays().single()}"
            scheduler.runNext(delay)
            trace += "observation:${observations.last().observationCount}:${observations.last().backoffStage}"
        }
        trace += "late-stop:${recovery.stopByUser(identity(0L))}"
        trace += "stop:${recovery.stopByUser(id)}:${recovery.currentPlan() == null}:${scheduler.pendingDelays().isEmpty()}"
        assertEquals(listOf("next:500", "observation:1:1", "next:1000", "observation:2:2",
            "next:2000", "observation:3:3", "next:5000", "observation:4:4",
            "next:10000", "observation:5:5", "next:30000", "observation:6:5",
            "next:30000", "observation:7:5", "late-stop:false", "stop:true:true:true"), trace)
    }

    private fun identity(observationGeneration: Long = 1L) = RecoveryEventIdentity(
        taskId = "TASK",
        routeId = "ROUTE",
        runGeneration = 7L,
        checkpointId = "CHECKPOINT",
        observationGeneration = observationGeneration,
        unknownReason = "UNKNOWN_PAGE"
    )

}

class R09dRecoveryIsolationTest {
    private class Timer : TaskScheduler {
        data class Entry(val delay: Long, val callback: () -> Unit, var cancelled: Boolean = false)
        val entries = mutableListOf<Entry>()
        override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
            val entry = Entry(delayMillis, task)
            entries.add(entry)
            return ScheduledTask { entry.cancelled = true }
        }
    }

    @Test
    fun reconnectRetainsCheckpointButNotOldTimerOrVerificationProof() {
        var generation = 7L
        val timer = Timer()
        val observations = mutableListOf<RecoveryScheduleSnapshot>()
        var durable: RecoveryScheduleSnapshot? = null
        val repository = object : RecoveryScheduleRepository {
            override fun load() = durable
            override fun save(snapshot: RecoveryScheduleSnapshot) { durable = snapshot }
            override fun clear() { durable = null }
        }
        val scheduler = RecoveryScheduler(timer, { 1_000L }, { observations.add(it) },
            scheduleRepository = repository)
        val manager = UnifiedRecoveryTransactionManager({ generation })
        fun dispatcher() = RecoveryEventDispatcher(UnifiedRecoveryTransactionStateMachine(), sharedManager = manager)
        val oldDispatcher = dispatcher()
        val old = RecoveryCheckpointVerificationCoordinator(oldDispatcher, scheduler)
        val checkpoint = RecoveryCheckpoint(
            "checkpoint", "AI_REPLY_PRIVATE_MESSAGES", "private-list", generation,
            "WAIT_FOR_LIST_RETURN", "com.immomo.momo", "CHAT_LIST", "list-fingerprint",
            "contact-fingerprint", "cursor-hash", setOf("completed-hash"), "UNKNOWN_PAGE", 1_000L
        )
        fun evidence(run: Long, observation: Long) = RecoveryVerificationEvidence(
            checkpoint.targetPackage, checkpoint.pageType, checkpoint.pageFingerprint,
            checkpoint.targetIdentityFingerprint, run, observation
        )
        old.restore(checkpoint, RecoveryCheckpointRestoreSource.PAGE_OBSERVATION)
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), old.observe(evidence(generation, 1L)))
        val oldTimer = timer.entries.last()
        val oldIdentity = requireNotNull(oldDispatcher.currentIdentity())
        scheduler.suspendForServiceDisconnect()
        assertTrue(oldTimer.cancelled)
        generation++
        val restored = RecoveryCheckpointVerificationCoordinator(dispatcher(), scheduler)
        val newCheckpoint = checkpoint.copy(runGeneration = generation)
        restored.restore(newCheckpoint, RecoveryCheckpointRestoreSource.SERVICE_RECONNECT)
        assertEquals(generation, durable?.runGeneration)
        assertEquals(checkpoint.checkpointId, durable?.checkpointId)
        val restoredPlan = scheduler.currentPlan()
        oldTimer.callback()
        assertTrue(observations.isEmpty())
        assertEquals(restoredPlan, scheduler.currentPlan())
        var staleApplied = false
        assertFalse(manager.dispatch(oldIdentity, RecoveryTransactionEvent.ResumeCompleted,
            oldDispatcher.state) { staleApplied = true; RecoveryTransactionState.ACTIVE }.accepted)
        assertFalse(staleApplied)
        assertEquals(RecoveryTransactionState.RECOVERING, restored.state())
        assertEquals(RecoveryCheckpointVerificationResult.Verifying(1), restored.observe(evidence(generation, 1L)))
        assertEquals(RecoveryCheckpointVerificationResult.StaleEvidence, restored.observe(evidence(generation, 1L)))
        assertEquals(RecoveryCheckpointVerificationResult.ResumeReady(checkpoint.executionPhase),
            restored.observe(evidence(generation, 2L)))
        val newTimer = timer.entries.last()
        assertTrue(restored.completeResume())
        assertNull(scheduler.currentPlan())
        assertNull(durable)
        assertNull(manager.snapshot(checkpoint.taskId))
        assertTrue(newTimer.cancelled)
        newTimer.callback()
        assertTrue(observations.isEmpty())
    }
}

class RecoveryCheckpointAdaptersTest {
    private fun context(
        pageType: String,
        executionPhase: String? = null,
        fingerprint: String = "verified-page-fingerprint"
    ) = RecoveryCheckpointAdapterContext(
        checkpointId = "checkpoint-1",
        runGeneration = 17L,
        targetPackage = "com.immomo.momo",
        pageType = pageType,
        pageFingerprint = fingerprint,
        recoveryReason = "PAGE_UNKNOWN",
        targetIdentityFingerprint = "verified-identity-hash",
        executionPhase = executionPhase
    )

    @Test
    fun browseMapsPhaseAndSwipeCursorWithoutCopyingPageOrGestureState() {
        val original = AccountBrowseCheckpoint(
            phase = "WAIT_FOR_LIST_RETURN",
            sourceFingerprint = "old-source",
            detailFingerprint = "old-detail",
            lastStableFingerprint = "old-list",
            sourceSnapshot = "business-private-snapshot",
            currentActivityClass = "MomoActivity",
            imageBrowserActive = true,
            swipeCount = 4,
            feedRefreshRecoveryActive = true,
            feedRefreshLastSnapshot = "private-refresh",
            savedAtEpochMs = 100L
        )
        val generic = AccountBrowseRecoveryCheckpointAdapter()
            .adapt(original, context("DYNAMIC_FEED"))

        assertEquals("ACCOUNT_BROWSE", generic.taskId)
        assertEquals("account-browse", generic.routeId)
        assertEquals("WAIT_FOR_LIST_RETURN", generic.executionPhase)
        assertEquals("4", generic.businessCursor)
        assertEquals("verified-page-fingerprint", generic.pageFingerprint)
        assertEquals(17L, generic.runGeneration)
        assertEquals(100L, generic.savedAtEpochMs)
        assertTrue(generic.completedRecordKeys.isEmpty())
        assertFalse(generic.toString().contains("business-private-snapshot"))
        assertEquals("business-private-snapshot", original.sourceSnapshot)
    }

    @Test
    fun messageListMapsOnlyExplicitCursorAndDoesNotTreatAttemptsAsCompleted() {
        val original = PrivateMessagesTraversalCheckpoint(
            attemptedSessionKeys = setOf("attempted-hash"),
            lockedUnreadSessionKeys = setOf("locked-hash"),
            ambiguousSessionIdentityKeys = setOf("ambiguous-hash"),
            lastStableVisibleKeys = listOf("viewport-private-data"),
            phase = "SEEKING_UNREAD_BOUNDARY",
            atTop = false,
            initialInboxPositionCheckCompleted = true,
            initialUnreadGateSwipeCompleted = false,
            lockedUnreadSetFinalized = true,
            normalInboxHadUnread = true,
            normalInboxUnreadStateUnknown = false,
            savedAtEpochMs = 200L,
            resumeSessionKey = "resume-key",
            resumeSessionName = "private-contact-name",
            runGeneration = 2L,
            lastSuccessfulTaskId = "previous-task",
            nextCursorKey = "next-cursor-hash"
        )
        val generic = PrivateMessagesRecoveryCheckpointAdapter()
            .adapt(original, context("CHAT_LIST"))

        assertEquals("AI_REPLY_PRIVATE_MESSAGES", generic.taskId)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", generic.routeId)
        assertEquals("SEEKING_UNREAD_BOUNDARY", generic.executionPhase)
        assertEquals("next-cursor-hash", generic.businessCursor)
        assertEquals(17L, generic.runGeneration)
        assertEquals("verified-identity-hash", generic.targetIdentityFingerprint)
        assertTrue(generic.completedRecordKeys.isEmpty())
        assertFalse(generic.toString().contains("private-contact-name"))
        assertFalse(generic.toString().contains("viewport-private-data"))
        assertEquals(setOf("attempted-hash"), original.attemptedSessionKeys)
        assertEquals("resume-key", original.resumeSessionKey)
    }

    @Test
    fun greetingsMapsProcessedRowsButKeepsDeferredStateInOriginalCheckpoint() {
        val original = MomoSayHiTraversalCheckpointRecord(
            processedRowKeys = linkedSetOf("row-hash-1", "row-hash-2"),
            processedContactIdHashes = setOf("contact-hash"),
            deferredRows = mapOf(
                "deferred-row" to MomoSayHiDeferredRowCheckpointRecord(
                    attempts = 3,
                    retryAfterEpochMs = 2000L
                )
            ),
            deferredReturnToTopActive = true,
            deferredReplayStarted = false,
            savedAtEpochMs = 300L
        )
        val generic = ReceivedGreetingsRecoveryCheckpointAdapter()
            .adapt(original, context("NON_CHAT", executionPhase = "AWAITING_LIST_RECHECK"))

        assertEquals("AI_REPLY_RECEIVED_GREETINGS", generic.taskId)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", generic.routeId)
        assertEquals("AWAITING_LIST_RECHECK", generic.executionPhase)
        assertEquals(setOf("row-hash-1", "row-hash-2"), generic.completedRecordKeys)
        assertNull(generic.businessCursor)
        assertFalse(generic.completedRecordKeys.contains("contact-hash"))
        assertFalse(generic.toString().contains("deferred-row"))
        assertEquals(3, original.deferredRows.getValue("deferred-row").attempts)
    }

    @Test
    fun missingPageEvidenceAndWrongBusinessPageCannotProduceACheckpoint() {
        assertFails {
            context("DYNAMIC_FEED", fingerprint = "")
        }
        val browse = AccountBrowseRecoveryCheckpointAdapter()
        assertFails {
            browse.adapt(browseCheckpoint(), context("CHAT_LIST"))
        }
        val messageList = PrivateMessagesRecoveryCheckpointAdapter()
        assertFails {
            messageList.adapt(messageCheckpoint(), context("DYNAMIC_FEED"))
        }
        val greetings = ReceivedGreetingsRecoveryCheckpointAdapter()
        assertFails {
            greetings.adapt(greetingsCheckpoint(), context("CHAT_LIST", executionPhase = "READY"))
        }
    }

    @Test
    fun greetingsCannotInferAnExecutionPhaseFromDeferralsOrFlags() {
        val adapter = ReceivedGreetingsRecoveryCheckpointAdapter()
        assertFails {
            adapter.adapt(greetingsCheckpoint(), context("NON_CHAT"))
        }
        assertFails {
            adapter.adapt(greetingsCheckpoint(), context("NON_CHAT", executionPhase = " "))
        }
    }

    private fun browseCheckpoint() = AccountBrowseCheckpoint(
        phase = "WAIT_FOR_FEED_STABLE",
        sourceFingerprint = "",
        detailFingerprint = "",
        lastStableFingerprint = "",
        sourceSnapshot = "",
        currentActivityClass = "",
        imageBrowserActive = false,
        swipeCount = 0,
        feedRefreshRecoveryActive = false,
        feedRefreshLastSnapshot = "",
        savedAtEpochMs = 100L
    )

    private fun messageCheckpoint() = PrivateMessagesTraversalCheckpoint(
        attemptedSessionKeys = emptySet(),
        lockedUnreadSessionKeys = emptySet(),
        ambiguousSessionIdentityKeys = emptySet(),
        lastStableVisibleKeys = emptyList(),
        phase = "POSITIONING_AT_BOTTOM",
        atTop = false,
        initialInboxPositionCheckCompleted = false,
        initialUnreadGateSwipeCompleted = false,
        lockedUnreadSetFinalized = false,
        normalInboxHadUnread = false,
        normalInboxUnreadStateUnknown = false,
        savedAtEpochMs = 100L
    )

    private fun greetingsCheckpoint() = MomoSayHiTraversalCheckpointRecord(
        processedRowKeys = emptySet(),
        processedContactIdHashes = emptySet(),
        deferredRows = emptyMap(),
        deferredReturnToTopActive = true,
        deferredReplayStarted = true,
        savedAtEpochMs = 100L
    )

    private fun assertFails(block: () -> Unit) {
        var failed = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            failed = true
        }
        assertTrue("Invalid mapping must be rejected", failed)
    }
}

class RecoveryCheckpointVerificationCoordinatorTest {
    private fun checkpoint() = RecoveryCheckpoint(
        checkpointId = "checkpoint-1",
        taskId = "TASK",
        routeId = "ROUTE",
        runGeneration = 7L,
        executionPhase = "WAIT_FOR_LIST_RETURN",
        targetPackage = "com.immomo.momo",
        pageType = "CHAT_LIST",
        pageFingerprint = "chat-list|rows=3",
        targetIdentityFingerprint = "session-hash",
        businessCursor = "cursor-hash",
        completedRecordKeys = setOf("done-hash"),
        recoveryReason = "PROCESS_RESTART",
        savedAtEpochMs = 1_000L
    )

    private fun evidence(generation: Long, fingerprint: String = "chat-list|rows=3") =
        RecoveryVerificationEvidence(
            packageName = "com.immomo.momo",
            pageType = "CHAT_LIST",
            pageFingerprint = fingerprint,
            targetIdentityFingerprint = "session-hash",
            runGeneration = 7L,
            observationGeneration = generation
        )


    @Test
    fun serviceReconnectRebindsPersistedReadOnlyPlanWithoutReusingPageProof() {
        val saved = RecoveryScheduleSnapshot(
            taskId = "TASK", routeId = "ROUTE", runGeneration = 3L,
            recoveryReason = "UNKNOWN_PAGE", checkpointId = "checkpoint-1",
            observationCount = 9L, nextObservationAtEpochMs = 30_000L,
            backoffStage = 3, touchActive = false
        )
        var persisted: RecoveryScheduleSnapshot? = saved
        val repository = object : RecoveryScheduleRepository {
            override fun load(): RecoveryScheduleSnapshot? = persisted
            override fun save(snapshot: RecoveryScheduleSnapshot) { persisted = snapshot }
            override fun clear() { persisted = null }
        }
        val scheduler = FakeScheduler()
        val recoveryScheduler = RecoveryScheduler(
            scheduler = scheduler, nowEpochMs = { 1_000L },
            onReadOnlyObservation = {}, scheduleRepository = repository
        )
        val coordinator = RecoveryCheckpointVerificationCoordinator(
            RecoveryEventDispatcher(UnifiedRecoveryTransactionStateMachine()),
            recoveryScheduler
        )
        val checkpoint = checkpoint().copy(runGeneration = 12L)

        assertTrue(coordinator.restore(checkpoint, RecoveryCheckpointRestoreSource.SERVICE_RECONNECT)
            is RecoveryCheckpointRestoreResult.Recovering)
        assertEquals(9L, coordinator.currentObservationPlan()?.observationCount)
        assertEquals(12L, coordinator.currentObservationPlan()?.runGeneration)
        assertEquals(listOf(5_000L), scheduler.pendingDelays())

        assertEquals(
            RecoveryCheckpointVerificationResult.Verifying(1),
            coordinator.observe(evidence(1L).copy(runGeneration = 12L))
        )
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady("WAIT_FOR_LIST_RETURN"),
            coordinator.observe(evidence(2L).copy(runGeneration = 12L))
        )
        assertTrue(coordinator.completeResume())
        assertNull(repository.load())
        assertTrue(scheduler.pendingDelays().isEmpty())
    }

    @Test
    fun unmatchedPersistedPlanIsReplacedWithFreshReadOnlyTimer() {
        val scheduler = FakeScheduler()
        var persisted: RecoveryScheduleSnapshot? = RecoveryScheduleSnapshot(
            taskId = "TASK", routeId = "ROUTE", runGeneration = 4L,
            recoveryReason = "OLD", checkpointId = "different-checkpoint",
            observationCount = 8L, nextObservationAtEpochMs = 12_000L,
            backoffStage = 4, touchActive = false
        )
        val repository = object : RecoveryScheduleRepository {
            override fun load(): RecoveryScheduleSnapshot? = persisted
            override fun save(snapshot: RecoveryScheduleSnapshot) { persisted = snapshot }
            override fun clear() { persisted = null }
        }
        val coordinator = RecoveryCheckpointVerificationCoordinator(
            RecoveryEventDispatcher(UnifiedRecoveryTransactionStateMachine()),
            RecoveryScheduler(scheduler, { 1_000L }, {}, scheduleRepository = repository)
        )
        coordinator.restore(checkpoint(), RecoveryCheckpointRestoreSource.PROCESS_RESTART)

        assertEquals(listOf(500L), scheduler.pendingDelays())
        assertEquals(0L, coordinator.currentObservationPlan()?.observationCount)
        assertEquals("checkpoint-1", repository.load()?.checkpointId)
        assertEquals(7L, repository.load()?.runGeneration)
    }

    @Test
    fun processRestoreStartsRecoveringWithAQueryableObservationPlan() {
        val scheduler = FakeScheduler()
        val coordinator = coordinator(scheduler)

        val restored = coordinator.restore(checkpoint(), RecoveryCheckpointRestoreSource.PROCESS_RESTART)

        assertTrue(restored is RecoveryCheckpointRestoreResult.Recovering)
        assertEquals(RecoveryTransactionState.RECOVERING, coordinator.state())
        assertEquals(listOf(500L), scheduler.pendingDelays())
    }

    @Test
    fun mismatchedFreshEvidenceReturnsToRecoveringWithoutAuthorizingResume() {
        val scheduler = FakeScheduler()
        val coordinator = coordinator(scheduler)
        coordinator.restore(checkpoint(), RecoveryCheckpointRestoreSource.SERVICE_RECONNECT)

        val outcome = coordinator.observe(evidence(1L, fingerprint = "chat-list|rows=4"))

        assertTrue(outcome is RecoveryCheckpointVerificationResult.Recovering)
        assertEquals(RecoveryTransactionState.RECOVERING, coordinator.state())
        assertFalse(outcome is RecoveryCheckpointVerificationResult.ResumeReady)
    }

    @Test
    fun twoIncreasingFreshSnapshotsAuthorizeOriginalPhaseOnlyThenComplete() {
        val scheduler = FakeScheduler()
        val coordinator = coordinator(scheduler)
        coordinator.restore(checkpoint(), RecoveryCheckpointRestoreSource.PROCESS_RESTART)

        assertEquals(
            RecoveryCheckpointVerificationResult.Verifying(1),
            coordinator.observe(evidence(1L))
        )
        assertEquals(
            RecoveryCheckpointVerificationResult.ResumeReady("WAIT_FOR_LIST_RETURN"),
            coordinator.observe(evidence(2L))
        )
        assertEquals(RecoveryTransactionState.RESUMING, coordinator.state())

        assertTrue(coordinator.completeResume())
        assertEquals(RecoveryTransactionState.ACTIVE, coordinator.state())
        assertNull(coordinator.currentObservationPlan())
    }

    @Test
    fun staleEvidenceCannotAdvanceVerification() {
        val scheduler = FakeScheduler()
        val coordinator = coordinator(scheduler)
        coordinator.restore(checkpoint(), RecoveryCheckpointRestoreSource.PROCESS_RESTART)
        coordinator.observe(evidence(2L))

        assertEquals(RecoveryCheckpointVerificationResult.StaleEvidence, coordinator.observe(evidence(1L)))
        assertEquals(RecoveryTransactionState.VERIFYING, coordinator.state())
    }

    private fun coordinator(scheduler: FakeScheduler): RecoveryCheckpointVerificationCoordinator {
        lateinit var recoveryScheduler: RecoveryScheduler
        recoveryScheduler = RecoveryScheduler(scheduler, { 0L }, {})
        return RecoveryCheckpointVerificationCoordinator(
            RecoveryEventDispatcher(UnifiedRecoveryTransactionStateMachine()),
            recoveryScheduler
        )
    }

    private class FakeScheduler : TaskScheduler {
        private data class Entry(val delay: Long, val task: () -> Unit, var cancelled: Boolean = false)
        private val entries = mutableListOf<Entry>()

        override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
            val entry = Entry(delayMillis, task)
            entries += entry
            return ScheduledTask { entry.cancelled = true }
        }

        fun pendingDelays(): List<Long> = entries.filterNot { it.cancelled }.map { it.delay }
    }
}

/**
 * P0 regression baseline for the in-memory recovery context.
 *
 * These tests cover context proof invalidation and transaction identity. Actual fresh page reads
 * and UI-lease transfer remain integration responsibilities.
 */
class RecoveryContextTest {
    private fun requestedContext(): RecoveryContext = RecoveryContext().apply {
        request(
            taskId = "AI_REPLY_PRIVATE_MESSAGES",
            recoveryReason = "PAGE_ROUTE_CHANGED",
            routeId = "AI_REPLY_PRIVATE_MESSAGES",
            generation = 7L,
            recoveryCheckpointId = "checkpoint-7",
            pageObservationGeneration = 11L
        )
    }

    @Test
    fun newlyCreatedContextHasNoPendingRecoveryOrOperationAuthority() {
        val context = RecoveryContext()

        assertEquals(RecoveryContext.State.IDLE, context.state)
        assertEquals(RecoveryContext.PauseDomain.NONE, context.pauseDomain)
        assertFalse(context.pending)
        assertFalse(context.fingerprintVerified)
        assertFalse(context.uiOwnershipTransferred)
        assertEquals(0, context.verificationSamples)
        assertNull(context.sourceTaskId)
        assertNull(context.routeId)
    }

    @Test
    fun requestAndCheckpointTransitionsKeepAnImmutableDiagnosticSnapshot() {
        val context = requestedContext()
        assertEquals(RecoveryContext.State.REQUESTED, context.state)
        assertEquals(RecoveryContext.PauseDomain.RECOVERY_TRANSACTION, context.pauseDomain)

        context.markCheckpointSaved()
        assertEquals(RecoveryContext.State.CHECKPOINT_SAVED, context.state)
        val saved = context.snapshot()

        context.markCheckpointLoaded()
        assertEquals(RecoveryContext.State.CHECKPOINT_LOADED, context.state)
        assertTrue(context.checkpointSaved)
        assertTrue(context.checkpointLoaded)
        assertEquals(RecoveryContext.State.CHECKPOINT_SAVED, saved.state)
        assertFalse(saved.checkpointLoaded)
        assertEquals("checkpoint-7", saved.checkpointId)
        assertEquals(7L, saved.runGeneration)
        assertEquals(11L, saved.observationGeneration)
    }

    @Test
    fun equalFingerprintNeedsTwoSamplesAndChangedFingerprintRevokesVerification() {
        val context = requestedContext()
        val route = "AI_REPLY_PRIVATE_MESSAGES"
        fun assertFreshSingleSampleStillUnverified() {
            assertEquals(RecoveryContext.State.VERIFYING, context.state)
            assertEquals(1, context.verificationSamples)
            assertFalse(context.fingerprintVerified)
        }

        assertFalse(context.observeTarget(route, "route|structure-a"))
        assertFreshSingleSampleStillUnverified()

        assertTrue(context.observeTarget(route, "route|structure-a"))
        assertEquals(RecoveryContext.State.VERIFIED, context.state)
        assertEquals(2, context.verificationSamples)

        assertFalse(context.observeTarget(route, "route|structure-b"))
        assertFreshSingleSampleStillUnverified()
        assertTrue(context.observeTarget(route, "route|structure-b"))
        assertEquals(RecoveryContext.State.VERIFIED, context.state)
    }

    @Test
    fun differentRouteAndStructuralKeyBeginANewVerificationSequence() {
        val context = requestedContext()
        assertFalse(context.observeTarget("AI_REPLY_PRIVATE_MESSAGES", "inbox|structure"))
        assertFalse(context.observeTarget("AI_REPLY_RECEIVED_GREETINGS", "greetings|structure"))
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", context.routeId)
        assertEquals(1, context.verificationSamples)
        assertFalse(context.fingerprintVerified)

        assertTrue(context.observeTarget("AI_REPLY_RECEIVED_GREETINGS", "greetings|structure"))
        assertEquals(RecoveryContext.State.VERIFIED, context.state)
    }


    @Test
    fun identicalFingerprintOnDifferentRouteCannotReuseEarlierStableSamples() {
        val context = requestedContext()
        assertFalse(context.observeTarget("MESSAGE_LIST", "same-structure"))
        assertTrue(context.observeTarget("MESSAGE_LIST", "same-structure"))

        assertFalse(context.observeTarget("RECEIVED_GREETINGS", "same-structure"))
        assertEquals(1, context.verificationSamples)
        assertFalse(context.fingerprintVerified)
        assertThrows(IllegalStateException::class.java) {
            context.markUiOwnershipTransferred()
        }

        assertTrue(context.observeTarget("RECEIVED_GREETINGS", "same-structure"))
    }

    @Test
    fun invalidatedRouteProofRequiresTwoNewSamplesWithoutLosingRecoveryCheckpoint() {
        val context = requestedContext()
        context.markCheckpointSaved()
        context.markCheckpointLoaded()
        assertFalse(context.observeTarget("AI_REPLY_PRIVATE_MESSAGES", "inbox|stable"))
        assertTrue(context.observeTarget("AI_REPLY_PRIVATE_MESSAGES", "inbox|stable"))
        val before = context.snapshot()

        context.invalidateFingerprint()

        assertTrue(context.pending)
        assertEquals(before.taskId, context.sourceTaskId)
        assertEquals(before.checkpointId, context.checkpointId)
        assertEquals(before.runGeneration, context.runGeneration)
        assertEquals(before.observationGeneration, context.observationGeneration)
        assertTrue(context.checkpointSaved)
        assertTrue(context.checkpointLoaded)
        assertEquals(RecoveryContext.PauseDomain.RECOVERY_TRANSACTION, context.pauseDomain)
        assertEquals(RecoveryContext.State.CHECKPOINT_LOADED, context.state)
        assertEquals(0, context.verificationSamples)
        assertFalse(context.fingerprintVerified)
        assertFalse(context.uiOwnershipTransferred)
        assertThrows(IllegalStateException::class.java) {
            context.markUiOwnershipTransferred()
        }
        assertFalse(context.observeTarget("AI_REPLY_PRIVATE_MESSAGES", "inbox|stable"))
        assertTrue(context.observeTarget("AI_REPLY_PRIVATE_MESSAGES", "inbox|stable"))
        context.markUiOwnershipTransferred()
        assertTrue(context.uiOwnershipTransferred)
    }

    @Test
    fun invalidationAfterOneSampleAlsoPreventsCrossGapVerification() {
        val context = requestedContext()
        assertFalse(context.observeTarget("AI_REPLY_PRIVATE_MESSAGES", "same-key"))
        context.invalidateFingerprint()
        context.invalidateFingerprint()

        assertEquals(0, context.verificationSamples)
        assertFalse(context.observeTarget("AI_REPLY_PRIVATE_MESSAGES", "same-key"))
        assertEquals(1, context.verificationSamples)
        assertTrue(context.observeTarget("AI_REPLY_PRIVATE_MESSAGES", "same-key"))
    }

    @Test
    fun ownershipTransferCannotBeMarkedBeforeFingerprintVerification() {
        val context = requestedContext()
        assertThrows(IllegalStateException::class.java) {
            context.markUiOwnershipTransferred()
        }
        assertFalse(context.observeTarget("AI_REPLY_PRIVATE_MESSAGES", "inbox|structure"))
        assertThrows(IllegalStateException::class.java) {
            context.markUiOwnershipTransferred()
        }
        assertFalse(context.uiOwnershipTransferred)

        assertTrue(context.observeTarget("AI_REPLY_PRIVATE_MESSAGES", "inbox|structure"))
        context.markUiOwnershipTransferred()
        assertTrue(context.uiOwnershipTransferred)
        assertEquals(RecoveryContext.State.UI_OWNERSHIP_TRANSFERRED, context.state)
    }

    @Test
    fun verifiedCheckpointProofIsRecordedWithoutASecondSampleCounter() {
        val context = requestedContext()
        context.markCheckpointLoaded()

        context.acknowledgeVerifiedCheckpoint(
            routeId = "AI_REPLY_PRIVATE_MESSAGES",
            proof = RecoveryCheckpointVerificationResult.ResumeReady("WAITING_FOR_SESSION_LIST")
        )

        assertEquals(RecoveryContext.REQUIRED_STABLE_SAMPLES, context.verificationSamples)
        assertTrue(context.fingerprintVerified)
        assertFalse(context.uiOwnershipTransferred)
        assertEquals(RecoveryContext.State.VERIFIED, context.state)
    }

    @Test
    fun identityMatchingRejectsOlderGenerationOrDifferentTransactionWithoutMutation() {
        val context = requestedContext()
        val matching = RecoveryEventIdentity(
            taskId = "AI_REPLY_PRIVATE_MESSAGES",
            routeId = "AI_REPLY_PRIVATE_MESSAGES",
            runGeneration = 7L,
            checkpointId = "checkpoint-7",
            observationGeneration = 11L
        )
        val before = context.snapshot()

        assertTrue(context.matches(matching))
        assertTrue(context.matches(matching.copy(observationGeneration = 12L)))
        assertFalse(context.matches(matching.copy(observationGeneration = 10L)))
        assertFalse(context.matches(matching.copy(runGeneration = 6L)))
        assertFalse(context.matches(matching.copy(taskId = "OTHER_TASK")))
        assertFalse(context.matches(matching.copy(routeId = "OTHER_ROUTE")))
        assertFalse(context.matches(matching.copy(checkpointId = "OTHER_CHECKPOINT")))
        assertEquals(before, context.snapshot())
    }

    @Test
    fun startingAnotherRecoveryClearsPreviousProofAndRetainsOnlyNewIdentity() {
        val context = requestedContext()
        context.markCheckpointSaved()
        context.observeTarget("AI_REPLY_PRIVATE_MESSAGES", "inbox|structure")
        context.observeTarget("AI_REPLY_PRIVATE_MESSAGES", "inbox|structure")
        context.markUiOwnershipTransferred()

        context.request(
            taskId = "AI_REPLY_RECEIVED_GREETINGS",
            recoveryReason = "UNKNOWN_PAGE",
            routeId = "AI_REPLY_RECEIVED_GREETINGS",
            generation = 8L,
            recoveryCheckpointId = "checkpoint-8",
            pageObservationGeneration = 1L
        )

        assertEquals(RecoveryContext.State.REQUESTED, context.state)
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", context.sourceTaskId)
        assertEquals("checkpoint-8", context.checkpointId)
        assertEquals(8L, context.runGeneration)
        assertEquals(0, context.verificationSamples)
        assertFalse(context.checkpointSaved)
        assertFalse(context.checkpointLoaded)
        assertFalse(context.fingerprintVerified)
        assertFalse(context.uiOwnershipTransferred)
    }

    @Test
    fun pauseDomainsDistinguishIndependentSafetyPauseFromRecoveryTransaction() {
        val context = RecoveryContext()

        context.recordPauseState(isPaused = true)
        assertEquals(RecoveryContext.PauseDomain.BUSINESS_SAFETY, context.pauseDomain)

        context.request("TASK", "UNKNOWN_PAGE")
        context.recordPauseState(isPaused = true)
        assertEquals(RecoveryContext.PauseDomain.RECOVERY_TRANSACTION, context.pauseDomain)

        context.recordPauseState(isPaused = false)
        assertEquals(RecoveryContext.PauseDomain.NONE, context.pauseDomain)
        assertTrue(context.pending)
    }

    @Test
    fun invalidRequestArgumentsDoNotReplaceExistingRecovery() {
        val context = requestedContext()
        val before = context.snapshot()

        assertThrows(IllegalArgumentException::class.java) {
            context.request("", "UNKNOWN_PAGE", "ROUTE", 8L, "checkpoint-8", 12L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            context.request("TASK", "UNKNOWN_PAGE", "ROUTE", -1L, "checkpoint-8", 12L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            context.request("TASK", "UNKNOWN_PAGE", "ROUTE", 8L, "checkpoint-8", -1L)
        }
        assertEquals(before, context.snapshot())
    }

    @Test
    fun clearingContextRemovesCheckpointProofAndPreviousTransactionIdentity() {
        val context = requestedContext()
        context.markCheckpointSaved()
        context.observeTarget("AI_REPLY_PRIVATE_MESSAGES", "inbox|structure")
        context.observeTarget("AI_REPLY_PRIVATE_MESSAGES", "inbox|structure")
        context.markUiOwnershipTransferred()

        context.clear()

        assertEquals(RecoveryContext.State.IDLE, context.state)
        assertEquals(RecoveryContext.PauseDomain.NONE, context.pauseDomain)
        assertFalse(context.pending)
        assertFalse(context.checkpointSaved)
        assertFalse(context.checkpointLoaded)
        assertFalse(context.fingerprintVerified)
        assertFalse(context.uiOwnershipTransferred)
        assertEquals(0, context.verificationSamples)
        assertEquals(0L, context.runGeneration)
        assertEquals(0L, context.observationGeneration)
        assertNull(context.checkpointId)
        assertNull(context.routeId)
        assertNull(context.reason)
        assertThrows(IllegalStateException::class.java) {
            context.markCheckpointSaved()
        }
    }
}

class RecoveryEventDispatcherTest {
    private fun identity(observationGeneration: Long, runGeneration: Long = 7L) =
        RecoveryEventIdentity(
            taskId = "TASK",
            routeId = "ROUTE",
            runGeneration = runGeneration,
            checkpointId = "CHECKPOINT",
            observationGeneration = observationGeneration,
            unknownReason = "UNKNOWN_PAGE"
        )

    @Test
    fun staleObservationIsDiscardedWithoutChangingState() {
        val machine = UnifiedRecoveryTransactionStateMachine()
        val logs = mutableListOf<String>()
        val dispatcher = RecoveryEventDispatcher(machine, logs::add)

        dispatcher.activate(identity(4L))
        dispatcher.dispatch(RecoveryTransactionEvent.UnknownPage("new"), identity(4L))
        val stateAfterNewEvent = dispatcher.state

        dispatcher.dispatch(RecoveryTransactionEvent.ResumeCompleted, identity(3L))

        assertEquals(stateAfterNewEvent, dispatcher.state)
        assertTrue(logs.any { it.contains("outcome=stale_discarded") })
    }

    @Test
    fun differentRunCannotMutateCurrentRecoveryTransaction() {
        val machine = UnifiedRecoveryTransactionStateMachine()
        val dispatcher = RecoveryEventDispatcher(machine)
        dispatcher.activate(identity(1L, runGeneration = 8L))
        dispatcher.dispatch(RecoveryTransactionEvent.UnknownPage(), identity(1L, runGeneration = 8L))

        dispatcher.dispatch(RecoveryTransactionEvent.ResumeCompleted, identity(2L, runGeneration = 9L))

        assertEquals(RecoveryTransactionState.RECOVERING, dispatcher.state)
    }
}

class RecoverySchedulerTest {
    private fun identity(observationGeneration: Long = 1L) = RecoveryEventIdentity(
        taskId = "TASK",
        routeId = "ROUTE",
        runGeneration = 7L,
        checkpointId = "CHECKPOINT",
        observationGeneration = observationGeneration,
        unknownReason = "UNKNOWN_PAGE"
    )


    @Test
    fun sharedReadOnlyRetryPolicyKeepsExactCadenceWithoutHardStop() {
        val expected = listOf(500L, 1_000L, 2_000L, 5_000L, 10_000L, 30_000L, 30_000L)
        assertEquals(expected, (1..7).map(RecoveryScheduler::readOnlyRetryDelayMs))
        assertEquals(30_000L, RecoveryScheduler.readOnlyRetryDelayMs(Int.MAX_VALUE))
        assertEquals(expected.take(5), RecoveryScheduler.fastRetryDelaysMs().toList())
        assertEquals(5, RecoveryScheduler.fastRetryCount)
        assertEquals(30_000L, RecoveryScheduler.longWaitDelayMs)
    }

    @Test
    fun sharedRecoveryDelayArrayCannotBeMutatedByAnAiCaller() {
        val first = RecoveryScheduler.fastRetryDelaysMs()
        first[0] = 99L
        assertEquals(500L, RecoveryScheduler.fastRetryDelaysMs()[0])
        assertEquals(500L, RecoveryScheduler.readOnlyRetryDelayMs(1))
    }

    @Test
    fun sharedReadOnlyRetryPolicyRejectsInvalidAttemptCounts() {
        var rejectedZero = false
        try {
            RecoveryScheduler.readOnlyRetryDelayMs(0)
        } catch (_: IllegalArgumentException) {
            rejectedZero = true
        }
        assertTrue(rejectedZero)
    }

    @Test
    fun beginsWithAQueryableFastObservationPlanAndContinuesWithoutRetryLimit() {
        val scheduler = SharedRecoveryTestScheduler()
        val observations = mutableListOf<RecoveryScheduleSnapshot>()
        val recovery = RecoveryScheduler(scheduler, { 1_000L }, observations::add)

        val initial = recovery.begin(identity())
        assertEquals(0L, initial.observationCount)
        assertEquals(1_500L, initial.nextObservationAtEpochMs)
        assertEquals(0, initial.backoffStage)
        assertEquals(listOf(500L), scheduler.pendingDelays())

        scheduler.runNext(500L)
        assertEquals(1L, observations.single().observationCount)
        assertEquals(1, observations.single().backoffStage)
        assertEquals(listOf(1_000L), scheduler.pendingDelays())

        scheduler.runNext(1_000L)
        scheduler.runNext(2_000L)
        scheduler.runNext(5_000L)
        scheduler.runNext(10_000L)
        scheduler.runNext(30_000L)
        scheduler.runNext(30_000L)

        assertEquals(7L, observations.last().observationCount)
        assertEquals(5, observations.last().backoffStage)
        assertEquals(listOf(30_000L), scheduler.pendingDelays())
    }

    @Test
    fun freshVerifiedPageSampleReplacesLongBackoffWithoutGrantingResumeOrTouchAuthority() {
        val scheduler = SharedRecoveryTestScheduler()
        val recovery = RecoveryScheduler(scheduler, { 1_000L }, {})
        val id = identity()
        recovery.begin(id)
        listOf(500L, 1_000L, 2_000L, 5_000L, 10_000L).forEach { delay ->
            scheduler.runNext(delay)
        }
        assertEquals(listOf(30_000L), scheduler.pendingDelays())
        assertEquals(recovery.currentPlan(), recovery.onFreshPageVerificationSample(identity(0L)))
        assertEquals(listOf(30_000L), scheduler.pendingDelays())
        val reset = requireNotNull(recovery.onFreshPageVerificationSample(identity(6L)))
        assertEquals(0, reset.backoffStage)
        assertEquals(5L, reset.observationCount)
        assertEquals(1_500L, reset.nextObservationAtEpochMs)
        assertEquals(listOf(500L), scheduler.pendingDelays())
        scheduler.runCancelled(30_000L)
        assertEquals(5L, recovery.currentPlan()?.observationCount)
        assertEquals(listOf(500L), scheduler.pendingDelays())

        recovery.onUserInteractionStarted(identity(6L))
        val touchPlan = requireNotNull(recovery.currentPlan())
        assertTrue(touchPlan.touchActive)
        assertEquals(listOf(30_000L), scheduler.pendingDelays())
        recovery.onFreshPageVerificationSample(identity(7L))
        assertEquals(touchPlan, recovery.currentPlan())
        assertEquals(listOf(30_000L), scheduler.pendingDelays())
    }

    @Test
    fun touchUsesLowFrequencyObservationThenAutomaticallyRestoresFastCadence() {
        val scheduler = SharedRecoveryTestScheduler()
        val recovery = RecoveryScheduler(scheduler, { 100L }, {})
        val id = identity()
        recovery.begin(id)

        val duringTouch = requireNotNull(recovery.onUserInteractionStarted(id))
        assertTrue(duringTouch.touchActive)
        assertEquals(5, duringTouch.backoffStage)
        assertEquals(listOf(30_000L), scheduler.pendingDelays())

        val afterTouch = requireNotNull(recovery.onUserInteractionEnded(id))
        assertFalse(afterTouch.touchActive)
        assertEquals(0, afterTouch.backoffStage)
        assertEquals(listOf(500L), scheduler.pendingDelays())
    }

    @Test
    fun onlyCurrentTransactionCanBeStoppedByUser() {
        val scheduler = SharedRecoveryTestScheduler()
        val recovery = RecoveryScheduler(scheduler, { 0L }, {})
        val id = identity()
        recovery.begin(id)

        assertFalse(recovery.stopByUser(identity(observationGeneration = 0L)))
        assertTrue(recovery.stopByUser(id))
        assertNull(recovery.currentPlan())
        assertTrue(scheduler.pendingDelays().isEmpty())
    }

    @Test
    fun persistsInitialAndBackoffPlansWhenRecoveryObservationsAdvance() {
        val scheduler = SharedRecoveryTestScheduler()
        val repository = SharedRecoveryScheduleRepository()
        val recovery = RecoveryScheduler(scheduler, { 1_000L }, {}, scheduleRepository = repository)

        val initial = recovery.begin(identity())
        assertEquals(initial, repository.load())
        assertEquals(1, repository.saveCount)

        scheduler.runNext(500L)
        assertEquals(recovery.currentPlan(), repository.load())
        assertEquals(1L, repository.load()?.observationCount)
        assertEquals(1, repository.load()?.backoffStage)
        assertEquals(listOf(1_000L), scheduler.pendingDelays())
        assertEquals(2, repository.saveCount)
    }

    @Test
    fun persistsTouchCadenceChangesWithoutChangingRecoveryAlgorithm() {
        val scheduler = SharedRecoveryTestScheduler()
        val repository = SharedRecoveryScheduleRepository()
        val recovery = RecoveryScheduler(scheduler, { 100L }, {}, scheduleRepository = repository)
        val id = identity()
        recovery.begin(id)

        val touching = recovery.onUserInteractionStarted(id)
        assertEquals(touching, repository.load())
        assertTrue(requireNotNull(repository.load()).touchActive)
        assertEquals(5, repository.load()?.backoffStage)
        assertEquals(listOf(30_000L), scheduler.pendingDelays())

        val ended = recovery.onUserInteractionEnded(id)
        assertEquals(ended, repository.load())
        assertFalse(requireNotNull(repository.load()).touchActive)
        assertEquals(0, repository.load()?.backoffStage)
        assertEquals(listOf(500L), scheduler.pendingDelays())
    }

    @Test
    fun clearsOnlyAfterAcceptedStopOrVerifiedRecoveryAndReplacesOlderPlan() {
        val scheduler = SharedRecoveryTestScheduler()
        val repository = SharedRecoveryScheduleRepository()
        val recovery = RecoveryScheduler(scheduler, { 0L }, {}, scheduleRepository = repository)
        val original = identity()
        recovery.begin(original)

        assertFalse(recovery.stopByUser(identity(observationGeneration = 0L)))
        assertEquals(0, repository.clearCount)
        assertEquals(original.taskId, repository.load()?.taskId)
        assertTrue(recovery.completeRecovery(original))
        assertNull(repository.load())
        assertEquals(1, repository.clearCount)

        val newer = original.copy(taskId = "TASK_NEW", checkpointId = "CHECKPOINT_NEW", runGeneration = 8L)
        recovery.begin(newer)
        assertEquals("TASK_NEW", repository.load()?.taskId)
        assertTrue(recovery.stopByUser(newer))
        assertNull(repository.load())
        assertEquals(2, repository.clearCount)
    }

    @Test
    fun missingDurablePlanDoesNotResetTheActiveSameTransactionBackoff() {
        val scheduler = SharedRecoveryTestScheduler()
        val recovery = RecoveryScheduler(scheduler, { 1_000L }, {})
        val id = identity()
        recovery.begin(id)
        scheduler.runNext(500L)
        val before = requireNotNull(recovery.currentPlan())
        assertEquals(listOf(1_000L), scheduler.pendingDelays())

        val rebound = recovery.restorePersisted(id)

        assertEquals(before, rebound)
        assertEquals(1L, rebound.observationCount)
        assertEquals(1, rebound.backoffStage)
        assertEquals(listOf(1_000L), scheduler.pendingDelays())
    }

    @Test
    fun p3SameTransactionRebindDoesNotReloadStaleDurablePlanOrPostponeDeadline() {
        val scheduler = SharedRecoveryTestScheduler()
        val repository = SharedRecoveryScheduleRepository()
        var now = 1_000L
        val recovery = RecoveryScheduler(scheduler, { now }, {}, scheduleRepository = repository)
        val id = identity()
        val initial = recovery.begin(id)
        scheduler.runNext(500L)
        scheduler.runNext(1_000L)
        val before = requireNotNull(recovery.currentPlan())
        repository.save(initial) // emulate a lagging durable copy
        now += 100L
        val rebound = recovery.restorePersisted(id.copy(
            observationGeneration = 8L, unknownReason = "SERVICE_RECONNECT"
        ))
        assertEquals(before, rebound)
        assertEquals(2L, rebound.observationCount)
        assertEquals(2, rebound.backoffStage)
        assertEquals(listOf(2_000L), scheduler.pendingDelays())
        scheduler.runNext(2_000L)
        assertEquals(3L, recovery.currentPlan()?.observationCount)
        assertEquals(listOf(5_000L), scheduler.pendingDelays())
    }

    @Test
    fun p3SuspendedSameCheckpointRearmsRemainingDelayWithoutReset() {
        val scheduler = SharedRecoveryTestScheduler()
        var now = 1_000L
        val observed = mutableListOf<RecoveryScheduleSnapshot>()
        val recovery = RecoveryScheduler(scheduler, { now }, observed::add)
        val id = identity()
        recovery.begin(id)
        scheduler.runNext(500L)
        scheduler.runNext(1_000L)
        val before = requireNotNull(recovery.currentPlan())
        recovery.suspendForServiceDisconnect()
        assertTrue(scheduler.pendingDelays().isEmpty())
        scheduler.runCancelled(2_000L)
        assertEquals(2, observed.size)
        now += 250L
        val resumed = recovery.begin(id.copy(observationGeneration = 9L))
        assertEquals(before, resumed)
        assertEquals(listOf(1_750L), scheduler.pendingDelays())
        scheduler.runNext(1_750L)
        assertEquals(3L, observed.last().observationCount)
        assertEquals(listOf(5_000L), scheduler.pendingDelays())
    }

    @Test
    fun restoresSavedBackoffWithNewRunGenerationOnlyForMatchingRouteAndCheckpoint() {
        val scheduler = SharedRecoveryTestScheduler()
        val repository = SharedRecoveryScheduleRepository()
        val initial = identity()
        repository.save(
            RecoveryScheduleSnapshot(
                taskId = initial.taskId,
                routeId = initial.routeId,
                runGeneration = 3L,
                recoveryReason = "UNKNOWN_PAGE",
                checkpointId = initial.checkpointId,
                observationCount = 12L,
                nextObservationAtEpochMs = 2_500L,
                backoffStage = 4,
                touchActive = false
            )
        )
        val restored = RecoveryScheduler(scheduler, { 1_000L }, {}, scheduleRepository = repository)
            .restorePersisted(initial)
        assertEquals(7L, restored.runGeneration)
        assertEquals(12L, restored.observationCount)
        assertEquals(4, restored.backoffStage)
        assertEquals(2_500L, restored.nextObservationAtEpochMs)
        assertEquals(listOf(1_500L), scheduler.pendingDelays())
        assertEquals(restored, repository.load())
    }





    /**
     * 4-B：替代旧的 5s→15s→60s→终止测试。
     * UNKNOWN 未被验证时，统一恢复必须始终保留下一次只读观察。
     */
    @Test
    fun legacyManualHandoffExhaustionIsReplacedByUnboundedReadOnlyBackoff() {
        val scheduler = SharedRecoveryTestScheduler()
        val observed = mutableListOf<RecoveryScheduleSnapshot>()
        val recovery = RecoveryScheduler(scheduler, { 0L }, observed::add)
        val id = identity()

        recovery.begin(id)
        val initialDelays = listOf(500L, 1_000L, 2_000L, 5_000L, 10_000L)
        initialDelays.forEach { delay ->
            assertEquals(listOf(delay), scheduler.pendingDelays())
            scheduler.runNext(delay)
        }
        repeat(12) {
            assertEquals(listOf(30_000L), scheduler.pendingDelays())
            scheduler.runNext(30_000L)
        }

        assertEquals(17L, recovery.currentPlan()?.observationCount)
        assertEquals(17, observed.size)
        assertEquals(5, recovery.currentPlan()?.backoffStage)
        assertEquals(listOf(30_000L), scheduler.pendingDelays())
        assertEquals(id.checkpointId, recovery.currentPlan()?.checkpointId)
    }

    /**
     * 4-B：替代旧的“人工操作重开第一阶段”测试。
     * 触摸仅降低只读观察频率；松开后无需人工确认即可复位到快速重检。
     */
    @Test
    fun legacyManualInteractionRestartBecomesAutomaticFastRetryWithoutStaleCallbacks() {
        val scheduler = SharedRecoveryTestScheduler()
        val observed = mutableListOf<RecoveryScheduleSnapshot>()
        val recovery = RecoveryScheduler(scheduler, { 10L }, observed::add)
        val id = identity()

        recovery.begin(id)
        scheduler.runNext(500L)
        scheduler.runNext(1_000L)
        scheduler.runNext(2_000L)
        scheduler.runNext(5_000L)
        scheduler.runNext(10_000L)
        assertEquals(listOf(30_000L), scheduler.pendingDelays())

        val touching = requireNotNull(recovery.onUserInteractionStarted(id))
        assertTrue(touching.touchActive)
        assertEquals(listOf(30_000L), scheduler.pendingDelays())

        val ended = requireNotNull(recovery.onUserInteractionEnded(id))
        assertFalse(ended.touchActive)
        assertEquals(0, ended.backoffStage)
        assertEquals(listOf(500L), scheduler.pendingDelays())

        val beforeStaleCallback = observed.size
        scheduler.runCancelled(30_000L)
        assertEquals(beforeStaleCallback, observed.size)
        assertEquals(listOf(500L), scheduler.pendingDelays())

        scheduler.runNext(500L)
        assertEquals(beforeStaleCallback + 1, observed.size)
        assertEquals(1, recovery.currentPlan()?.backoffStage)
        assertEquals(listOf(1_000L), scheduler.pendingDelays())
    }

    /**
     * 4-B：替代旧的“第三阶段耗尽后停止”测试。
     * 仅明确用户停止才取消后续观察；重新开始的运行不继承旧回调或旧计数。
     */
    @Test
    fun legacyManualRetryExhaustionBecomesExplicitUserStopAndFreshTransaction() {
        val scheduler = SharedRecoveryTestScheduler()
        val observed = mutableListOf<RecoveryScheduleSnapshot>()
        val recovery = RecoveryScheduler(scheduler, { 50L }, observed::add)
        val id = identity()

        recovery.begin(id)
        scheduler.runNext(500L)
        scheduler.runNext(1_000L)
        scheduler.runNext(2_000L)
        scheduler.runNext(5_000L)
        scheduler.runNext(10_000L)
        repeat(4) { scheduler.runNext(30_000L) }

        assertEquals(9L, recovery.currentPlan()?.observationCount)
        assertEquals(listOf(30_000L), scheduler.pendingDelays())
        assertFalse(recovery.stopByUser(id.copy(observationGeneration = 0L)))
        assertEquals(listOf(30_000L), scheduler.pendingDelays())

        assertTrue(recovery.stopByUser(id))
        assertNull(recovery.currentPlan())
        assertTrue(scheduler.pendingDelays().isEmpty())
        val beforeStaleCallback = observed.size
        scheduler.runCancelled(30_000L)
        assertEquals(beforeStaleCallback, observed.size)

        val nextRun = id.copy(runGeneration = id.runGeneration + 1L)
        val fresh = recovery.begin(nextRun)
        assertEquals(0L, fresh.observationCount)
        assertEquals(0, fresh.backoffStage)
        assertEquals(nextRun.runGeneration, fresh.runGeneration)
        assertEquals(listOf(500L), scheduler.pendingDelays())
        scheduler.runNext(500L)
        assertEquals(nextRun.runGeneration, observed.last().runGeneration)
    }


}

class RecoveryTransactionStateTest {
    @Test
    fun sharedStatesKeepTheRecoveryLifecycleBusinessNeutral() {
        assertEquals(
            listOf(
                "ACTIVE",
                "RECOVERING",
                "VERIFYING",
                "RESUMING",
                "STOPPED_BY_USER"
            ),
            RecoveryTransactionState.entries.map(Enum<*>::name)
        )
    }

    @Test
    fun eventsExposeOnlyGenericRecoverySignals() {
        val events: List<RecoveryTransactionEvent> = listOf(
            RecoveryTransactionEvent.UnknownPage(),
            RecoveryTransactionEvent.CheckpointLoaded(
                RecoveryTransactionEvent.Source.PROCESS_RESTART
            ),
            RecoveryTransactionEvent.VerificationStarted(1),
            RecoveryTransactionEvent.VerificationSample(stable = true),
            RecoveryTransactionEvent.UserInteractionStarted,
            RecoveryTransactionEvent.UserInteractionEnded,
            RecoveryTransactionEvent.RetryScheduled(500L),
            RecoveryTransactionEvent.ResumeRequested,
            RecoveryTransactionEvent.ResumeCompleted,
            RecoveryTransactionEvent.StoppedByUser("user_stop")
        )

        assertEquals(10, events.size)
        assertEquals(RecoveryTransactionEvent.Source.PROCESS_RESTART,
            (events[1] as RecoveryTransactionEvent.CheckpointLoaded).source)
    }

    @Test
    fun unknown_requires_two_stable_samples_before_resume() {
        val machine = UnifiedRecoveryTransactionStateMachine()

        assertEquals(RecoveryTransactionState.RECOVERING,
            machine.dispatch(RecoveryTransactionEvent.UnknownPage()))
        assertEquals(RecoveryTransactionState.VERIFYING,
            machine.dispatch(RecoveryTransactionEvent.VerificationStarted(1)))
        assertEquals(RecoveryTransactionState.VERIFYING,
            machine.dispatch(RecoveryTransactionEvent.VerificationSample(stable = true)))
        assertEquals(RecoveryTransactionState.VERIFYING,
            machine.dispatch(RecoveryTransactionEvent.VerificationSample(stable = true)))
        assertEquals(RecoveryTransactionState.RESUMING,
            machine.dispatch(RecoveryTransactionEvent.ResumeRequested))
        assertEquals(RecoveryTransactionState.ACTIVE,
            machine.dispatch(RecoveryTransactionEvent.ResumeCompleted))
    }

    @Test
    fun user_interaction_does_not_change_the_recovery_transaction_state() {
        val machine = UnifiedRecoveryTransactionStateMachine()
        machine.dispatch(RecoveryTransactionEvent.UnknownPage())
        assertEquals(RecoveryTransactionState.RECOVERING,
            machine.dispatch(RecoveryTransactionEvent.UserInteractionStarted))
        assertEquals(RecoveryTransactionState.RECOVERING,
            machine.dispatch(RecoveryTransactionEvent.UserInteractionEnded))
        assertEquals(0, machine.stableVerificationSamples)
    }

    @Test
    fun only_the_explicit_user_stop_event_enters_the_terminal_state() {
        val machine = UnifiedRecoveryTransactionStateMachine()

        machine.dispatch(RecoveryTransactionEvent.UnknownPage())
        machine.dispatch(RecoveryTransactionEvent.RetryScheduled(500L))
        assertEquals(RecoveryTransactionState.RECOVERING, machine.state)

        assertEquals(
            RecoveryTransactionState.STOPPED_BY_USER,
            machine.dispatch(RecoveryTransactionEvent.StoppedByUser("USER_STOP"))
        )
        assertEquals(
            RecoveryTransactionState.STOPPED_BY_USER,
            machine.dispatch(RecoveryTransactionEvent.UnknownPage())
        )
    }
}

/** P5: all existing business recovery routes use the same typed registration mechanism. */
class UnifiedRecoveryRouteRegistrationTest {
    @Test
    fun messagesDynamicFeedAndGreetingsRoutesStayModeScopedOnSameMainActivity() {
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask =
                ScheduledTask { }
        }
        val coordinator = PageObservationCoordinator(scheduler)
        val message = MessageListRecoveryRouteAdapter {}
        val greetings = ReceivedGreetingsRecoveryRouteAdapter {}
        val browse = DynamicFeedRecoveryRouteAdapter({ "com.immomo.momo" }) {}
        coordinator.registerRecoveryAdapter(message)
        coordinator.registerRecoveryAdapter(greetings)
        coordinator.registerRecoveryAdapter(browse)

        fun page(kind: String, fingerprint: String? = null, pkg: String = "com.immomo.momo") =
            PageFingerprint(pkg, "com.immomo.momo.maintab.MaintabActivity", kind, fingerprint)
        val aiTasks = setOf("AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS")
        val browseTasks = setOf("ACCOUNT_BROWSE")

        assertEquals(message.routeId,
            coordinator.matchRecoveryAdapter(page("CHAT_LIST"), aiTasks)?.routeId)
        assertNull(coordinator.matchRecoveryAdapter(page("CHAT_LIST"), browseTasks))
        assertEquals(browse.routeId,
            coordinator.matchRecoveryAdapter(page("DYNAMIC_FEED", "verified-feed-window"), browseTasks)?.routeId)
        // The AI observation path supplies only its *own* live greetings-list fingerprint.
        // A dynamic feed does not create one, even when AccountBrowse has its own feed proof.
        // Supplying a browse fingerprint directly to the greetings matcher would bypass
        // the adapter boundary and would not represent an actual AI page observation.
        assertNull(coordinator.matchRecoveryAdapter(page("DYNAMIC_FEED"), aiTasks))
        assertNull(coordinator.matchRecoveryAdapter(page("DYNAMIC_FEED"), browseTasks))
        assertNull(coordinator.matchRecoveryAdapter(
            page("DYNAMIC_FEED", "verified-feed-window", pkg = "foreign.app"), browseTasks))
        assertEquals(greetings.routeId,
            coordinator.matchRecoveryAdapter(page("NON_CHAT", "verified-greetings-window"), aiTasks)?.routeId)
        assertNull(coordinator.matchRecoveryAdapter(page("NON_CHAT", "verified-greetings-window"), browseTasks))

        // A visually similar MainActivity is not proof that a route or mode changed.
        assertNull(coordinator.matchRecoveryAdapter(page("NON_CHAT"), aiTasks))
        assertNull(coordinator.matchRecoveryAdapter(page("NON_CHAT"), browseTasks))
    }

    @Test
    fun allFourBusinessAdaptersUseTheSameRegistryAndDoNotSaveOnMatching() {
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask =
                object : ScheduledTask { override fun cancel() = Unit }
        }
        val coordinator = PageObservationCoordinator(scheduler)
        val writes = mutableListOf<String>()
        val message = MessageListRecoveryRouteAdapter { writes += "message" }
        val greetings = ReceivedGreetingsRecoveryRouteAdapter { writes += "greetings" }
        val detail = ChatDetailRecoveryRouteAdapter { writes += "detail" }
        val browse = DynamicFeedRecoveryRouteAdapter({ "com.immomo.momo" }) { writes += "browse" }
        listOf(message, greetings, detail, browse).forEach(coordinator::registerRecoveryAdapter)

        assertEquals(setOf(
            "AI_REPLY_PRIVATE_MESSAGES",
            "AI_REPLY_RECEIVED_GREETINGS",
            "AI_REPLY_CHAT_DETAIL",
            DynamicFeedRecoveryRouteAdapter.ROUTE_ID
        ), coordinator.registeredRecoveryAdapterIds())
        assertEquals(message.routeId,
            coordinator.primaryRecoveryAdapterForTask("AI_REPLY_PRIVATE_MESSAGES")?.routeId)
        assertEquals(greetings.routeId,
            coordinator.primaryRecoveryAdapterForTask("AI_REPLY_RECEIVED_GREETINGS")?.routeId)
        assertEquals(browse.routeId,
            coordinator.primaryRecoveryAdapterForTask("ACCOUNT_BROWSE")?.routeId)
        assertEquals("AI_REPLY_PRIVATE_MESSAGES",
            coordinator.recoveryAdapterForRoute(detail.routeId)?.taskId)
        assertEquals("ACCOUNT_BROWSE",
            coordinator.recoveryAdapterForRoute(browse.routeId)?.taskId)

        fun page(kind: String, adapter: String? = null, pkg: String = "com.immomo.momo") =
            PageFingerprint(pkg, "com.immomo.momo.ui.MomoActivity", kind, adapter)
        assertEquals(message.routeId, coordinator.matchRecoveryAdapter(
            page("CHAT_LIST"), setOf("AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS")
        )?.routeId)
        assertEquals(greetings.routeId, coordinator.matchRecoveryAdapter(
            page("NON_CHAT", "greetings-structural-fingerprint"), setOf("AI_REPLY_RECEIVED_GREETINGS")
        )?.routeId)
        assertEquals(detail.routeId, coordinator.matchRecoveryAdapter(
            page("CHAT_DETAIL_CANDIDATE"), setOf("AI_REPLY_PRIVATE_MESSAGES")
        )?.routeId)

        // Greetings has a historically broad matcher. Registration scopes that observation
        // to the owning business mode rather than rewriting the existing fingerprint rule.
        assertEquals(browse.routeId, coordinator.matchRecoveryAdapter(
            page("DYNAMIC_FEED", "feed-structural-fingerprint"), setOf("ACCOUNT_BROWSE")
        )?.routeId)
        assertNull(coordinator.matchRecoveryAdapter(
            page("DYNAMIC_FEED", "feed-structural-fingerprint"), setOf("AI_REPLY_PRIVATE_MESSAGES")
        ))
        assertNull(coordinator.matchRecoveryAdapter(
            page("DYNAMIC_FEED", "feed-structural-fingerprint", "foreign.app"), setOf("ACCOUNT_BROWSE")
        ))
        assertEquals(emptyList<String>(), writes)

        coordinator.recoveryAdapterForRoute(browse.routeId)?.saveCheckpoint()
        assertEquals(listOf("browse"), writes)
        // P7: only the typed recovery adapter outlet can unregister a business route;
        // raw observation-only route removal must not take ownership of this task.
        coordinator.unregisterRecoveryAdapter(browse.routeId)
        assertNull(coordinator.primaryRecoveryAdapterForTask("ACCOUNT_BROWSE"))
        assertNull(coordinator.matchRecoveryAdapter(
            page("DYNAMIC_FEED", "feed-structural-fingerprint"), setOf("ACCOUNT_BROWSE")
        ))
    }
}

/** P6: the process-wide admission barrier owns task, checkpoint and run identity. */
class UnifiedRecoveryTransactionManagerTest {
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

    @Test
    fun l11eOnlyAcceptedRecoveryCompletionEmitsAuthoritativeCorrelatedDiagnostic() {
        val events = mutableListOf<com.freedom.core.logging.RunDiagnosticInput>()
        val manager = UnifiedRecoveryTransactionManager({ 7L }, onDiagnosticLog = events::add)
        val dispatcher = dispatcher(manager)
        val id = identity("AI_REPLY_PRIVATE_MESSAGES", checkpoint = "private-checkpoint")
        dispatcher.activate(id)
        dispatcher.dispatch(RecoveryTransactionEvent.UnknownPage("PAGE_UNKNOWN"))
        dispatcher.dispatch(RecoveryTransactionEvent.ResumeCompleted)
        assertTrue(events.none { it.eventType == "RECOVERY_TRANSACTION_RESOLVED" })
        dispatcher.dispatch(RecoveryTransactionEvent.VerificationStarted(1))
        dispatcher.dispatch(RecoveryTransactionEvent.VerificationSample(true))
        dispatcher.dispatch(RecoveryTransactionEvent.VerificationSample(true))
        dispatcher.dispatch(RecoveryTransactionEvent.ResumeRequested)
        dispatcher.dispatch(RecoveryTransactionEvent.ResumeCompleted, id.copy(runGeneration = 6))
        assertTrue(events.none { it.eventType == "RECOVERY_TRANSACTION_RESOLVED" })
        dispatcher.dispatch(RecoveryTransactionEvent.ResumeCompleted)
        val opened = events.first { it.eventType == "RECOVERY_TRANSACTION_OPENED" }
        val closed = events.single { it.eventType == "RECOVERY_TRANSACTION_RESOLVED" }
        assertEquals(opened.traceId, closed.traceId)
        assertEquals("ACTIVE", closed.result)
        assertFalse(closed.message.contains("private-checkpoint"))
    }


    @Test
    fun userStopRetiresOlderAndCurrentRecoveryLanesAsInterruptedNotResolved() {
        val events = mutableListOf<com.freedom.core.logging.RunDiagnosticInput>()
        var runGeneration = 7L
        val manager = UnifiedRecoveryTransactionManager({ runGeneration }, onDiagnosticLog = events::add)
        val privateId = identity("AI_REPLY_PRIVATE_MESSAGES", generation = 7L, checkpoint = "private")
        val greetingId = identity("AI_REPLY_RECEIVED_GREETINGS", generation = 8L, checkpoint = "greeting")
        assertTrue(manager.dispatch(privateId, RecoveryTransactionEvent.UnknownPage(),
            RecoveryTransactionState.ACTIVE) { RecoveryTransactionState.RECOVERING }.accepted)
        runGeneration = 8L
        assertTrue(manager.dispatch(greetingId, RecoveryTransactionEvent.UnknownPage(),
            RecoveryTransactionState.ACTIVE) { RecoveryTransactionState.RECOVERING }.accepted)
        assertEquals(2, manager.onUserRunStopped())
        assertTrue(manager.trackedTaskIds().isEmpty())
        assertEquals(0, manager.onUserRunStopped())
        val interrupted = events.filter { it.eventType == "RECOVERY_TRANSACTION_INTERRUPTED" }
        assertEquals(2, interrupted.size)
        assertTrue(interrupted.all { it.result == "STOPPED_BY_USER" && it.reason == "USER_STOPPED" })
        assertTrue(events.none { it.eventType == "RECOVERY_TRANSACTION_RESOLVED" })
    }

    private fun dispatcher(manager: UnifiedRecoveryTransactionManager) =
        RecoveryEventDispatcher(UnifiedRecoveryTransactionStateMachine(), sharedManager = manager)

    @Test
    fun completedRecoveryRetiresBothIdentitiesBeforeNextPrivateAndGreetingRecovery() {
        val manager = UnifiedRecoveryTransactionManager({ 7L })
        val dispatcher = dispatcher(manager)
        val first = identity("AI_REPLY_PRIVATE_MESSAGES", route = "AI_REPLY_CHAT_DETAIL", checkpoint = "private-first")
        val second = first.copy(checkpointId = "private-second", observationGeneration = 2L)
        val greeting = identity("AI_REPLY_RECEIVED_GREETINGS", checkpoint = "greeting", observation = 3L)

        fun recover(id: RecoveryEventIdentity) {
            dispatcher.activate(id)
            assertEquals(RecoveryTransactionState.RECOVERING,
                dispatcher.dispatch(RecoveryTransactionEvent.UnknownPage()))
            // An early completion must not retire the identity or fabricate success.
            assertEquals(RecoveryTransactionState.RECOVERING,
                dispatcher.dispatch(RecoveryTransactionEvent.ResumeCompleted))
            assertEquals(id, dispatcher.currentIdentity())
            dispatcher.dispatch(RecoveryTransactionEvent.VerificationStarted(1))
            dispatcher.dispatch(RecoveryTransactionEvent.VerificationSample(true))
            dispatcher.dispatch(RecoveryTransactionEvent.VerificationSample(true))
            assertEquals(RecoveryTransactionState.RESUMING,
                dispatcher.dispatch(RecoveryTransactionEvent.ResumeRequested))
            assertEquals(RecoveryTransactionState.ACTIVE,
                dispatcher.dispatch(RecoveryTransactionEvent.ResumeCompleted))
            assertNull(dispatcher.currentIdentity())
            assertNull(manager.snapshot(id.taskId))
            assertEquals(0, dispatcher.stableVerificationSamples)
        }

        recover(first)
        dispatcher.dispatch(RecoveryTransactionEvent.RetryScheduled(500L), first)
        dispatcher.dispatch(RecoveryTransactionEvent.UnknownPage(), first)
        assertEquals(RecoveryTransactionState.ACTIVE, dispatcher.state)
        assertTrue(manager.trackedTaskIds().isEmpty())

        recover(second)
        dispatcher.dispatch(RecoveryTransactionEvent.RetryScheduled(500L))
        assertEquals(RecoveryTransactionState.ACTIVE, dispatcher.state)
        assertTrue(manager.trackedTaskIds().isEmpty())

        dispatcher.activate(greeting)
        dispatcher.dispatch(RecoveryTransactionEvent.UnknownPage())
        dispatcher.dispatch(RecoveryTransactionEvent.ResumeCompleted, second)
        assertEquals(RecoveryTransactionState.RECOVERING, dispatcher.state)
        assertEquals(greeting, dispatcher.currentIdentity())
        assertNull(manager.snapshot(first.taskId))
        assertEquals(greeting.checkpointId, manager.snapshot(greeting.taskId)?.checkpointId)
    }



    @Test
    fun aiAndBrowseUnknownShareOneManagerButRetainIndependentVerification() {
        val manager = UnifiedRecoveryTransactionManager({ 7L })
        val ai = dispatcher(manager)
        val browse = dispatcher(manager)
        val aiIdentity = identity("AI_REPLY_PRIVATE_MESSAGES")
        val browseIdentity = identity("ACCOUNT_BROWSE", route = "account-browse")
        ai.activate(aiIdentity)
        browse.activate(browseIdentity)
        assertEquals(RecoveryTransactionState.RECOVERING,
            ai.dispatch(RecoveryTransactionEvent.UnknownPage("EMPTY_SNAPSHOT")))
        assertEquals(RecoveryTransactionState.RECOVERING,
            browse.dispatch(RecoveryTransactionEvent.UnknownPage("BROWSE_UNKNOWN")))
        assertEquals(setOf("AI_REPLY_PRIVATE_MESSAGES", "ACCOUNT_BROWSE"), manager.trackedTaskIds())

        ai.dispatch(RecoveryTransactionEvent.VerificationStarted(1))
        ai.dispatch(RecoveryTransactionEvent.VerificationSample(stable = true))
        ai.dispatch(RecoveryTransactionEvent.VerificationSample(stable = true))
        ai.dispatch(RecoveryTransactionEvent.ResumeRequested)
        assertEquals(RecoveryTransactionState.RESUMING, ai.state)
        ai.dispatch(RecoveryTransactionEvent.ResumeCompleted)
        assertEquals(RecoveryTransactionState.ACTIVE, ai.state)
        assertNull(manager.snapshot(aiIdentity.taskId))
        assertEquals(RecoveryTransactionState.RECOVERING, manager.snapshot(browseIdentity.taskId)?.state)
    }

    @Test
    fun verifiedDestinationRebindPreservesCheckpointAndRejectsOldRouteEvents() {
        val manager = UnifiedRecoveryTransactionManager({ 7L })
        val dispatcher = dispatcher(manager)
        val detail = identity("AI_REPLY_PRIVATE_MESSAGES", route = "AI_REPLY_CHAT_DETAIL")
        dispatcher.activate(detail)
        dispatcher.dispatch(RecoveryTransactionEvent.UnknownPage("EMPTY_SNAPSHOT"))
        dispatcher.dispatch(RecoveryTransactionEvent.VerificationStarted(1))
        dispatcher.dispatch(RecoveryTransactionEvent.VerificationSample(stable = true))
        val list = detail.copy(routeId = detail.taskId, observationGeneration = 2L)

        assertFalse(manager.rebindPendingRoute(detail, list.copy(checkpointId = "different")))
        assertFalse(manager.rebindPendingRoute(detail, list.copy(runGeneration = 8L)))
        assertFalse(manager.rebindPendingRoute(detail, list.copy(observationGeneration = 1L)))
        assertTrue(manager.rebindPendingRoute(detail, list))
        assertEquals(detail.checkpointId, manager.snapshot(detail.taskId)?.checkpointId)
        assertEquals(list.routeId, manager.snapshot(detail.taskId)?.routeId)
        assertEquals(RecoveryTransactionState.RECOVERING, manager.snapshot(detail.taskId)?.state)
        assertFalse(manager.completeVerified(detail))
        assertFalse(manager.dispatch(detail, RecoveryTransactionEvent.ResumeCompleted,
            RecoveryTransactionState.RESUMING) { RecoveryTransactionState.ACTIVE }.accepted)

        dispatcher.reset()
        dispatcher.activate(list)
        dispatcher.dispatch(RecoveryTransactionEvent.CheckpointLoaded(
            RecoveryTransactionEvent.Source.PAGE_OBSERVATION))
        dispatcher.dispatch(RecoveryTransactionEvent.VerificationStarted(1))
        dispatcher.dispatch(RecoveryTransactionEvent.VerificationSample(stable = true))
        dispatcher.dispatch(RecoveryTransactionEvent.ResumeRequested)
        assertEquals(RecoveryTransactionState.VERIFYING, dispatcher.state)
        dispatcher.dispatch(RecoveryTransactionEvent.VerificationSample(stable = true))
        dispatcher.dispatch(RecoveryTransactionEvent.ResumeRequested)
        dispatcher.dispatch(RecoveryTransactionEvent.ResumeCompleted)
        assertEquals(RecoveryTransactionState.ACTIVE, dispatcher.state)
        assertNull(manager.snapshot(detail.taskId))
    }

    @Test
    fun staleGenerationOrCheckpointCannotChangeCurrentRecoveryTransaction() {
        var generation = 8L
        val manager = UnifiedRecoveryTransactionManager({ generation })
        val active = dispatcher(manager)
        val id = identity("AI_REPLY_RECEIVED_GREETINGS", generation)
        active.activate(id)
        active.dispatch(RecoveryTransactionEvent.UnknownPage("GREETINGS_PAGE_UNKNOWN"))
        val attempt = manager.dispatch(
            identity(id.taskId, generation, checkpoint = "old-checkpoint", observation = 2L),
            RecoveryTransactionEvent.UnknownPage("OUT_OF_ORDER"),
            active.state
        ) { RecoveryTransactionState.RESUMING }
        assertFalse(attempt.accepted)
        assertEquals(RecoveryTransactionState.RECOVERING, manager.snapshot(id.taskId)?.state)

        generation = 9L
        val stale = manager.dispatch(id, RecoveryTransactionEvent.ResumeCompleted, active.state) {
            RecoveryTransactionState.ACTIVE
        }
        assertFalse(stale.accepted)
        assertNull(manager.snapshot(id.taskId))

        val restored = dispatcher(manager)
        val newIdentity = identity(id.taskId, generation, checkpoint = "restored-checkpoint")
        restored.activate(newIdentity)
        restored.dispatch(RecoveryTransactionEvent.CheckpointLoaded(
            RecoveryTransactionEvent.Source.SERVICE_RECONNECT))
        assertEquals(RecoveryTransactionState.RECOVERING, manager.snapshot(id.taskId)?.state)
    }

    @Test
    fun readOnlyEvidenceIsNotAnImplicitResumeOrUiAuthorization() {
        val manager = UnifiedRecoveryTransactionManager({ 15L })
        val dispatcher = dispatcher(manager)
        val id = identity("AI_REPLY_PRIVATE_MESSAGES", 15L, checkpoint = "confirmed-checkpoint")
        dispatcher.activate(id)
        dispatcher.dispatch(RecoveryTransactionEvent.UnknownPage("UNREAD_UNKNOWN"))
        dispatcher.dispatch(RecoveryTransactionEvent.VerificationStarted(1))
        dispatcher.dispatch(RecoveryTransactionEvent.VerificationSample(stable = true))
        assertEquals(RecoveryTransactionState.VERIFYING, manager.snapshot(id.taskId)?.state)
        dispatcher.dispatch(RecoveryTransactionEvent.ResumeRequested)
        assertEquals(RecoveryTransactionState.VERIFYING, manager.snapshot(id.taskId)?.state)

        dispatcher.dispatch(RecoveryTransactionEvent.VerificationSample(stable = true))
        dispatcher.dispatch(RecoveryTransactionEvent.ResumeRequested)
        assertEquals(RecoveryTransactionState.RESUMING, manager.snapshot(id.taskId)?.state)
        // No further event (or merely a matching page) grants a lease.
        assertTrue(manager.snapshot(id.taskId) != null)
        dispatcher.dispatch(RecoveryTransactionEvent.ResumeCompleted)
        assertNull(manager.snapshot(id.taskId))
    }


    @Test
    fun taskSwitchDuringUnknownCannotGrantUiOwnershipBeforeVerifiedHandoff() {
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val runGeneration = 31L
        val gate = UiWriteAuthorization(tasks, { runGeneration }, { RunMode.AI_REPLY })
        val previousLease = requireNotNull(tasks.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", runGeneration))
        var writes = 0
        assertEquals(1, gate.withAuthorizedWrite(UiWriteScope.AI_COMPOSER) { ++writes })

        val manager = UnifiedRecoveryTransactionManager({ runGeneration })
        val privateRecovery = dispatcher(manager)
        privateRecovery.activate(identity("AI_REPLY_PRIVATE_MESSAGES", runGeneration))
        assertEquals(
            RecoveryTransactionState.RECOVERING,
            privateRecovery.dispatch(RecoveryTransactionEvent.UnknownPage("PAGE_UNKNOWN"))
        )

        // UNKNOWN is a read-only hold; the business coordinator withdraws its exact
        // lease. The recovery manager itself must not be treated as a lease issuer.
        assertTrue(tasks.release(previousLease))
        tasks.receiveBusinessTaskSwitch(
            "AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS", "unknown_recovery_handoff"
        )
        assertNull(tasks.currentLease())
        assertNull(gate.withAuthorizedWrite(UiWriteScope.GLOBAL_NAVIGATION) { ++writes })

        val greetings = dispatcher(manager)
        greetings.activate(identity(
            "AI_REPLY_RECEIVED_GREETINGS", runGeneration, checkpoint = "greetings-checkpoint"
        ))
        greetings.dispatch(RecoveryTransactionEvent.CheckpointLoaded(
            RecoveryTransactionEvent.Source.PAGE_OBSERVATION
        ))
        greetings.dispatch(RecoveryTransactionEvent.VerificationStarted(1))
        greetings.dispatch(RecoveryTransactionEvent.VerificationSample(stable = true))
        assertEquals(
            RecoveryTransactionState.VERIFYING,
            greetings.dispatch(RecoveryTransactionEvent.ResumeRequested)
        )
        assertNull(gate.withAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE) { ++writes })

        greetings.dispatch(RecoveryTransactionEvent.VerificationSample(stable = true))
        assertEquals(
            RecoveryTransactionState.RESUMING,
            greetings.dispatch(RecoveryTransactionEvent.ResumeRequested)
        )
        assertNull(gate.withAuthorizedWrite(UiWriteScope.GLOBAL_NAVIGATION) { ++writes })
        assertEquals(
            RecoveryTransactionState.ACTIVE,
            greetings.dispatch(RecoveryTransactionEvent.ResumeCompleted)
        )
        // Even verified recovery is not an implicit UI lease grant.
        assertNull(gate.withAuthorizedWrite(UiWriteScope.GLOBAL_NAVIGATION) { ++writes })

        val nextLease = requireNotNull(tasks.tryAcquire("AI_REPLY_RECEIVED_GREETINGS", runGeneration))
        assertTrue(tasks.isCurrent(nextLease))
        assertFalse(gate.permits(UiWriteScope.AI_COMPOSER))
        assertTrue(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
        assertNull(tasks.withCurrentLease(previousLease) { ++writes })
        assertNull(gate.withAuthorizedWrite(UiWriteScope.AI_COMPOSER) { ++writes })
        assertEquals(2, gate.withAuthorizedWrite(UiWriteScope.GLOBAL_NAVIGATION) { ++writes })
        assertEquals(2, writes)
        assertEquals(RecoveryTransactionState.RECOVERING, manager.snapshot("AI_REPLY_PRIVATE_MESSAGES")?.state)
    }

    @Test
    fun oldRunRecoveryCallbacksCannotReauthorizeAfterRunGenerationRevocation() {
        var runGeneration = 41L
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val gate = UiWriteAuthorization(tasks, { runGeneration }, { RunMode.AI_REPLY })
        val oldLease = requireNotNull(tasks.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", runGeneration))
        val manager = UnifiedRecoveryTransactionManager({ runGeneration })
        val oldRecovery = dispatcher(manager)
        oldRecovery.activate(identity("AI_REPLY_PRIVATE_MESSAGES", runGeneration, checkpoint = "old"))
        oldRecovery.dispatch(RecoveryTransactionEvent.UnknownPage("PAGE_UNKNOWN"))
        assertTrue(gate.permits(UiWriteScope.AI_COMPOSER))

        // A service-reconnect/new run invalidates all previously captured capabilities.
        runGeneration = 42L
        tasks.advanceRunGeneration(runGeneration)
        assertFalse(tasks.isCurrent(oldLease))
        assertNull(gate.withAuthorizedWrite(UiWriteScope.AI_COMPOSER) { "unsafe" })
        assertEquals(
            RecoveryTransactionState.RECOVERING,
            oldRecovery.dispatch(RecoveryTransactionEvent.ResumeCompleted)
        )
        assertEquals(
            RecoveryTransactionState.RECOVERING,
            oldRecovery.dispatch(RecoveryTransactionEvent.ResumeRequested)
        )
        assertNull(manager.snapshot("AI_REPLY_PRIVATE_MESSAGES"))

        val freshRecovery = dispatcher(manager)
        freshRecovery.activate(identity(
            "AI_REPLY_PRIVATE_MESSAGES", runGeneration, checkpoint = "fresh-checkpoint"
        ))
        freshRecovery.dispatch(RecoveryTransactionEvent.CheckpointLoaded(
            RecoveryTransactionEvent.Source.SERVICE_RECONNECT
        ))
        freshRecovery.dispatch(RecoveryTransactionEvent.VerificationStarted(1))
        freshRecovery.dispatch(RecoveryTransactionEvent.VerificationSample(stable = true))
        assertEquals(
            RecoveryTransactionState.VERIFYING,
            freshRecovery.dispatch(RecoveryTransactionEvent.ResumeRequested)
        )
        assertNull(tasks.currentLease())
        freshRecovery.dispatch(RecoveryTransactionEvent.VerificationSample(stable = true))
        assertEquals(
            RecoveryTransactionState.RESUMING,
            freshRecovery.dispatch(RecoveryTransactionEvent.ResumeRequested)
        )
        freshRecovery.dispatch(RecoveryTransactionEvent.ResumeCompleted)
        assertNull(gate.withAuthorizedWrite(UiWriteScope.AI_COMPOSER) { "unsafe" })

        val freshLease = requireNotNull(tasks.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", runGeneration))
        assertTrue(tasks.isCurrent(freshLease))
        assertNull(tasks.withCurrentLease(oldLease) { "unsafe" })
        assertEquals(
            "authorized",
            gate.withAuthorizedWrite(UiWriteScope.AI_COMPOSER) { "authorized" }
        )
        assertNull(manager.snapshot("AI_REPLY_PRIVATE_MESSAGES"))
    }

    @Test
    fun checkpointVerificationLaneDoesNotConsumeMainTransactionSamples() {
        val manager = UnifiedRecoveryTransactionManager({ 21L })
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        val id = identity(task, 21L, checkpoint = "persisted-checkpoint")
        val main = dispatcher(manager)
        val verifier = RecoveryEventDispatcher(
            UnifiedRecoveryTransactionStateMachine(),
            sharedManager = manager,
            managerLaneId = "AI_REPLY_PRIVATE_MESSAGES_CHECKPOINT"
        )
        main.activate(id)
        verifier.activate(id.copy(observationGeneration = 0L))
        main.dispatch(RecoveryTransactionEvent.UnknownPage("PAGE_UNKNOWN"))
        verifier.dispatch(RecoveryTransactionEvent.CheckpointLoaded(
            RecoveryTransactionEvent.Source.SERVICE_RECONNECT))

        assertEquals(RecoveryTransactionState.RECOVERING, manager.snapshot(task)?.state)
        assertEquals(RecoveryTransactionState.RECOVERING,
            manager.snapshot(task, "AI_REPLY_PRIVATE_MESSAGES_CHECKPOINT")?.state)

        verifier.dispatch(RecoveryTransactionEvent.VerificationStarted(1),
            id.copy(observationGeneration = 1L))
        verifier.dispatch(RecoveryTransactionEvent.VerificationSample(true),
            id.copy(observationGeneration = 1L))
        assertEquals(RecoveryTransactionState.VERIFYING,
            manager.snapshot(task, "AI_REPLY_PRIVATE_MESSAGES_CHECKPOINT")?.state)
        assertEquals(RecoveryTransactionState.RECOVERING, manager.snapshot(task)?.state)
        assertTrue(manager.completeVerified(id))
        assertNull(manager.snapshot(task))
        assertNull(manager.snapshot(task, "AI_REPLY_PRIVATE_MESSAGES_CHECKPOINT"))
    }

    @Test
    fun unidentifiedProductionEventCannotMutateLocalReducer() {
        val diagnostics = mutableListOf<String>()
        val manager = UnifiedRecoveryTransactionManager({ 9L }, diagnostics::add)
        val dispatcher = RecoveryEventDispatcher(
            UnifiedRecoveryTransactionStateMachine(), sharedManager = manager
        )
        assertEquals(RecoveryTransactionState.ACTIVE,
            dispatcher.dispatch(RecoveryTransactionEvent.UnknownPage("NO_TASK")))
        assertEquals(RecoveryTransactionState.ACTIVE, dispatcher.state)
        assertTrue(manager.trackedTaskIds().isEmpty())
        assertTrue(diagnostics.any { it.contains("unbound_observation") })
        assertEquals(RecoveryTransactionState.ACTIVE,
            dispatcher.observeFingerprint("unverified-fingerprint"))
        assertTrue(manager.trackedTaskIds().isEmpty())
    }

    @Test
    fun staleRunFingerprintCannotBypassManagerAndCompleteRecovery() {
        var currentGeneration = 2L
        val manager = UnifiedRecoveryTransactionManager({ currentGeneration })
        val dispatcher = RecoveryEventDispatcher(
            UnifiedRecoveryTransactionStateMachine(), sharedManager = manager
        )
        val id = identity("ACCOUNT_BROWSE", 2L)
        dispatcher.activate(id)
        dispatcher.dispatch(RecoveryTransactionEvent.UnknownPage("PAGE_UNKNOWN"))
        currentGeneration = 3L
        assertEquals(RecoveryTransactionState.RECOVERING,
            dispatcher.observeFingerprint("fresh-visual-page"))
        assertEquals(0, dispatcher.stableVerificationSamples)
        assertEquals(RecoveryTransactionState.RECOVERING, dispatcher.state)
        assertTrue(manager.trackedTaskIds().isEmpty())
    }

    @Test
    fun unboundPreRunObservationsNeverCreateInventedTasks() {
        val seen = mutableListOf<String>()
        val manager = UnifiedRecoveryTransactionManager({ 0L }, seen::add)
        val dispatcher = dispatcher(manager)
        dispatcher.dispatch(RecoveryTransactionEvent.UnknownPage("NO_ACTIVE_TASK"))
        assertTrue(manager.trackedTaskIds().isEmpty())
        assertTrue(seen.any { it.contains("recoveryManager=unbound_observation") })
    }
}

internal class SharedRecoveryTestScheduler : TaskScheduler {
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

internal class SharedRecoveryScheduleRepository : RecoveryScheduleRepository {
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
