package com.freedom.adapters.social.momo

import android.view.accessibility.AccessibilityEvent
import com.freedom.adapters.accessibility.android.AndroidAccessibilityEventPipeline
import com.freedom.core.accessibility.api.UnifiedAccessibilityEntry
import com.freedom.core.accessibility.api.UnifiedAccessibilityEvent
import com.freedom.core.accessibility.events.AccessibilityContentChange
import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.accessibility.events.AccessibilityEventType
import com.freedom.core.accessibility.events.AccessibilitySourceSnapshot
import com.freedom.core.runtime.RunMode
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.accessibility.api.ActionTargetEvidence
import com.freedom.core.accessibility.api.ActionDispatchFact
import com.freedom.core.accessibility.api.GlobalActionEvidence
import com.freedom.core.accessibility.api.NavigationTransactionPolicy
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.conversation.domain.contact.ContactIdentityConfidence
import com.freedom.features.conversation.domain.contact.ContactIdentityManager
import com.freedom.features.conversation.domain.contact.ContactProfile
import com.freedom.features.conversation.domain.contact.ContactRowIdentity
import com.freedom.features.conversation.domain.message.ConversationMessageInput
import com.freedom.features.conversation.domain.message.MessageStoreResult
import com.freedom.features.conversation.ports.ConversationRepository
import com.freedom.features.aireply.ports.ContactIdentityCaptureRequestResult
import com.freedom.features.aireply.ports.MomoSayHiTraversalCheckpointRepository
import com.freedom.features.aireply.ports.MomoSayHiTraversalCheckpointRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Shared adapter policy regression for G-PRIVATE and G-GREETINGS identity acquisition. */
class MomoIdentityProfileRecoveryTest {
    private val window = WindowRef("com.immomo.momo", "ProfileActivity", 6L, 2104)

    @Test
    fun greetingProfileReturnFindsChangedRowByNicknameButRequiresFreshPlatformId() {
        fun <T> confirmed(value: T) = FieldEvidence(value, value.toString(), EvidenceStatus.CONFIRMED)
        fun <T> unknown() = FieldEvidence<T>(null, null, EvidenceStatus.UNKNOWN)
        fun row(name: String, message: String, distance: String, top: Int) = MomoSayHiListRow(
            rowPath = listOf(top), bounds = ScreenRect(0, top, 1080, top + 300),
            displayName = confirmed(name), age = unknown(), gender = unknown(),
            distanceText = confirmed(distance), distanceKm = unknown(), online = unknown(),
            greetingText = confirmed(message), timestampText = confirmed("now"),
            unread = confirmed(true), hasAvatarNode = true
        )
        val old = row("Target", "hello", "10.31km", 300)
        val oldKey = MomoSayHiIdentityFingerprintPolicy.rowKey(old)
        val unrelated = row("New greeting", "new", "1km", 300)
        val moved = old.copy(rowPath = listOf(9), bounds = ScreenRect(0, 600, 1080, 900))
        val exact = MomoSayHiIdentityFingerprintPolicy.resolveProfileReturnRow(listOf(unrelated, moved), oldKey, "Target")
        assertEquals(moved, exact.row)
        assertFalse(exact.requiresIdentityRecheck)
        val changedDistance = moved.copy(distanceText = confirmed("10.24km"))
        val changedMessage = old.copy(greetingText = confirmed("new message"))
        for (changed in listOf(changedDistance, changedMessage)) {
            assertFalse(oldKey == MomoSayHiIdentityFingerprintPolicy.rowKey(changed))
            val result = MomoSayHiIdentityFingerprintPolicy.resolveProfileReturnRow(listOf(unrelated, changed), oldKey, "Target")
            assertEquals(changed, result.row)
            assertTrue(result.requiresIdentityRecheck)
            assertEquals("NICKNAME_RECHECK_REQUIRED", result.reason)
        }
        assertNull(MomoSayHiIdentityFingerprintPolicy.resolveProfileReturnRow(listOf(unrelated), oldKey, "Target").row)
        val duplicate = MomoSayHiIdentityFingerprintPolicy.resolveProfileReturnRow(
            listOf(changedDistance, changedMessage), oldKey, "Target"
        )
        assertNull(duplicate.row)
        assertEquals("NICKNAME_AMBIGUOUS", duplicate.reason)
        assertNull(MomoSayHiIdentityFingerprintPolicy.resolveProfileReturnRow(
            listOf(changedDistance.copy(displayName = unknown())), oldKey, "Target"
        ).row)
        val verified = MomoIdentityVerificationResult.IDENTITY_VERIFIED
        val retryable = MomoIdentityVerificationResult.IDENTITY_RETRYABLE
        assertEquals(verified, MomoSayHiIdentityFingerprintPolicy.classifyRecoveredContact("contact-a", "contact-a", verified))
        assertEquals(MomoIdentityVerificationResult.IDENTITY_CONFLICT,
            MomoSayHiIdentityFingerprintPolicy.classifyRecoveredContact("contact-a", "contact-b", verified))
        assertEquals(retryable, MomoSayHiIdentityFingerprintPolicy.classifyRecoveredContact("contact-a", null, retryable))
    }

    @Test
    fun greetingProfileReturnLocalExhaustionPreservesCoverageWithoutFalseProgress() {
        class MemoryCheckpoint : MomoSayHiTraversalCheckpointRepository {
            var saved: MomoSayHiTraversalCheckpointRecord? = null
            var failSave = false
            override fun load(nowEpochMs: Long) = saved
            override fun save(checkpoint: MomoSayHiTraversalCheckpointRecord) {
                check(!failSave)
                saved = checkpoint
            }
            override fun clear() { saved = null }
        }
        val repo = MemoryCheckpoint()
        val state = MomoSayHiTraversalState(MomoSayHiTraversalCheckpointStore(repo))
        val row = "a".repeat(64)
        state.observeVerifiedViewport(listOf(row, "b".repeat(64)))
        repo.failSave = true
        assertTrue(runCatching { state.requestProfileReturnCoverageRevisit() }.isFailure)
        assertFalse(state.reanchorToTopPending)
        repo.failSave = false
        state.requestProfileReturnCoverageRevisit()
        assertTrue(state.reanchorToTopPending)
        assertFalse(state.isReverseTraversal)
        assertTrue(repo.saved?.reanchorToTopPending == true)
        assertFalse(state.isProcessedRow(row))
        assertEquals(0, state.processedContactCount)
        assertFalse(state.hasDeferredRows)
        assertTrue(state.beginPendingTopReanchorAtForwardBoundary())
        assertTrue(state.isReverseTraversal)
        assertTrue(state.completeTopReanchor())
        assertFalse(state.reanchorToTopPending)
        assertFalse(state.isProcessedRow(row))
    }

    @Test
    fun delayedGreetingSnapshotBelongsToOriginalRunAndLease() {
        val ownership = com.freedom.core.runtime.TaskCoordinator(
            com.freedom.core.runtime.UiOperationOwnershipCoordinator()
        )
        var generation = 1L
        val first = requireNotNull(ownership.tryAcquire("greetings", generation))
        val callbacks = mutableListOf<() -> Unit>()
        val delays = mutableListOf<Long>()
        val cancelled = mutableListOf<Int>()
        var busy = true
        var reads = 0
        val coordinator = MomoSayHiListSnapshotCoordinator(
            recoveryPolicy = MomoSayHiListSnapshotRecoveryPolicy(),
            isNavigationRelevant = { true }, isGestureBusy = { busy },
            beforeFreshInspection = {}, inspectFreshSnapshot = { reads++ }, onLog = {},
            scheduleReadOnlyObservation = { delay, task ->
                val index = callbacks.size
                callbacks += task
                delays += delay
                com.freedom.core.runtime.ScheduledTask { cancelled += index }
            },
            currentGeneration = { generation }, currentLease = ownership::currentLease,
            elapsedRealtimeMs = { 0L }
        )
        coordinator.scheduleInspection(500L, "first", true)
        coordinator.scheduleInspection(500L, "duplicate", true)
        callbacks.single().invoke()
        assertEquals(listOf(500L, 250L), delays)
        busy = false
        val privateLease = requireNotNull(ownership.transfer(first, "private"))
        requireNotNull(ownership.transfer(privateLease, "greetings"))
        assertFalse(coordinator.isPending)
        coordinator.scheduleInspection(350L, "new visit", false)
        assertEquals(listOf(1), cancelled)
        callbacks[1].invoke()
        assertTrue(coordinator.isPending)
        assertEquals(0, reads)
        callbacks[2].invoke()
        callbacks[2].invoke()
        assertEquals(1, reads)
        coordinator.scheduleInspection(500L, "stop", true)
        coordinator.reset()
        callbacks.last().invoke()
        coordinator.scheduleInspection(500L, "old generation", true)
        generation++
        callbacks.last().invoke()
        assertFalse(coordinator.isPending)
        assertEquals(1, reads)
    }

    @Test
    fun normalGreetingHandoffContinuesOnlyAcrossProvenForwardViewportContinuity() {
        class MemoryCheckpoint : MomoSayHiTraversalCheckpointRepository {
            var saved: MomoSayHiTraversalCheckpointRecord? = null
            var failSave = false
            override fun load(nowEpochMs: Long) = saved
            override fun save(checkpoint: MomoSayHiTraversalCheckpointRecord) {
                check(!failSave)
                saved = checkpoint
            }
            override fun clear() { saved = null }
        }
        val a = "a".repeat(64)
        val b = "b".repeat(64)
        val c = "c".repeat(64)
        val d = "d".repeat(64)
        val e = "e".repeat(64)
        val before = listOf(a, b, c)
        val after = listOf(b, c, d)
        fun fixture(processed: Boolean = true): Pair<MomoSayHiTraversalState, MemoryCheckpoint> {
            val repo = MemoryCheckpoint()
            val state = MomoSayHiTraversalState(MomoSayHiTraversalCheckpointStore(repo))
            state.observeVerifiedViewport(before)
            if (processed) state.markProcessedRow(a)
            state.deferRow(e, "RETRYABLE", 1000L)
            return state to repo
        }
        val (normal, normalRepo) = fixture()
        normal.suspendTraversal(preserveTraversal = true)
        normal.prepareForListReentry()
        assertEquals(MomoSayHiTraversalState.ViewportResume.CONTINUE_VERIFIED_HANDOFF,
            normal.observeVerifiedViewport(after))
        assertFalse(normal.isReverseTraversal)
        assertTrue(normal.isProcessedRow(a))
        assertTrue(normal.isDeferredRow(e))
        assertFalse(normal.isProcessedRow(d))
        assertEquals(after, normalRepo.saved?.lastVisibleRowKeys)

        // The permit is not a persistent entitlement or an ordinary manual reentry.
        normal.prepareForListReentry()
        assertEquals(MomoSayHiTraversalState.ViewportResume.REANCHOR_TO_TOP,
            normal.observeVerifiedViewport(listOf(c, d, e)))

        // Authorized normal-handoff order changes, not the coverage obligation:
        // every formerly unproven case still requires a fresh boundary and revisit.
        fun mustRevisitAfterForwardBoundary(fresh: List<String>, processed: Boolean = true) {
            val (state, repo) = fixture(processed)
            state.suspendTraversal(true)
            state.prepareForListReentry()
            assertEquals(MomoSayHiTraversalState.ViewportResume.SCAN_CURRENT_THEN_REVISIT,
                state.observeVerifiedViewport(fresh))
            assertFalse(state.isReverseTraversal)
            assertTrue(state.reanchorToTopPending)
            assertEquals(true, repo.saved?.reanchorToTopPending)
            assertTrue(state.isDeferredRow(e))
            assertEquals(processed, state.isProcessedRow(a))
            assertFalse(state.isProcessedRow(d))
            assertFalse(state.completeTopReanchor())
            // A second verified quota handoff must not erase debt or force a new
            // upfront top swipe while the forward pass is still incomplete.
            state.suspendTraversal(true)
            state.prepareForListReentry()
            assertEquals(MomoSayHiTraversalState.ViewportResume.SCAN_CURRENT_THEN_REVISIT,
                state.observeVerifiedViewport(listOf(d, e)))
            assertFalse(state.isReverseTraversal)
            assertTrue(state.reanchorToTopPending)
            assertTrue(state.beginPendingTopReanchorAtForwardBoundary())
            assertTrue(state.isReverseTraversal)
            assertFalse(state.beginPendingTopReanchorAtForwardBoundary())
            assertTrue(state.completeTopReanchor())
            assertFalse(state.reanchorToTopPending)
            assertFalse(state.isReverseTraversal)
            assertTrue(state.isDeferredRow(e))
        }
        mustRevisitAfterForwardBoundary(after, processed = false) // omitted unfinished row
        mustRevisitAfterForwardBoundary(listOf(c, d, e)) // single old anchor
        mustRevisitAfterForwardBoundary(listOf(b, d, c)) // interior gap
        mustRevisitAfterForwardBoundary(listOf(c, b, d)) // reordered anchors
        mustRevisitAfterForwardBoundary(listOf(b, c, c)) // ambiguous keys
        mustRevisitAfterForwardBoundary(listOf(d, e)) // lost viewport
        mustRevisitAfterForwardBoundary(listOf(b, "invalid", c)) // incomplete identity

        // Process recreation retains the durable obligation, never the run-local
        // verified handoff ordering privilege.
        val (pending, pendingRepo) = fixture()
        pending.suspendTraversal(true)
        pending.prepareForListReentry()
        assertEquals(MomoSayHiTraversalState.ViewportResume.SCAN_CURRENT_THEN_REVISIT,
            pending.observeVerifiedViewport(listOf(d, e)))
        val pendingRestored = MomoSayHiTraversalState(MomoSayHiTraversalCheckpointStore(pendingRepo))
        pendingRestored.restore()
        assertEquals(MomoSayHiTraversalState.ViewportResume.REANCHOR_TO_TOP,
            pendingRestored.observeVerifiedViewport(listOf(d, e)))
        assertTrue(pendingRestored.isReverseTraversal)
        assertTrue(pendingRestored.isDeferredRow(e))

        // A failed durable coverage save cannot publish the forward-first decision.
        val (failed, failedRepo) = fixture()
        failed.suspendTraversal(true)
        failed.prepareForListReentry()
        failedRepo.failSave = true
        assertTrue(runCatching { failed.observeVerifiedViewport(listOf(d, e)) }.isFailure)
        assertFalse(failed.reanchorToTopPending)
        assertEquals(before, failedRepo.saved?.lastVisibleRowKeys)
        failedRepo.failSave = false
        assertEquals(MomoSayHiTraversalState.ViewportResume.SCAN_CURRENT_THEN_REVISIT,
            failed.observeVerifiedViewport(listOf(d, e)))

        val (reverse, _) = fixture()
        reverse.setDeferredReturnToTopActive(true)
        reverse.suspendTraversal(true)
        reverse.prepareForListReentry()
        assertEquals(MomoSayHiTraversalState.ViewportResume.REANCHOR_TO_TOP,
            reverse.observeVerifiedViewport(after))

        val (prior, restoredRepo) = fixture()
        prior.suspendTraversal(true)
        val restored = MomoSayHiTraversalState(MomoSayHiTraversalCheckpointStore(restoredRepo))
        restored.restore()
        assertEquals(MomoSayHiTraversalState.ViewportResume.REANCHOR_TO_TOP,
            restored.observeVerifiedViewport(after))

        val (exhausted, _) = fixture()
        exhausted.suspendTraversal(false)
        exhausted.prepareForListReentry()
        assertEquals(MomoSayHiTraversalState.ViewportResume.REANCHOR_TO_TOP,
            exhausted.observeVerifiedViewport(after))

        val (retry, retryRepo) = fixture()
        retry.suspendTraversal(true)
        retry.prepareForListReentry()
        retryRepo.failSave = true
        assertTrue(runCatching { retry.observeVerifiedViewport(after) }.isFailure)
        assertEquals(before, retryRepo.saved?.lastVisibleRowKeys)
        retryRepo.failSave = false
        assertEquals(MomoSayHiTraversalState.ViewportResume.CONTINUE_VERIFIED_HANDOFF,
            retry.observeVerifiedViewport(after))
    }

    @Test
    fun dispatchedGreetingEntryHoldsBlankActivityOnlyForOriginalBoundedReadOnlyArrival() {
        val controller = MomoSayHiNavigationFlowController()
        val card = MomoSayHiPageContract.CARD_ACTIVITY
        val list = MomoSayHiPageContract.LIST_ACTIVITY
        fun held(activity: String, now: Long, fresh: Boolean = true) =
            controller.isAwaitingEntryTransitionEvidence(activity, card, list, fresh, now, 5_000L)
        assertFalse(held("", 1_000L))
        controller.beginEntrySearch()
        assertEquals(EntryTargetStabilityResult.WAITING_FOR_STABLE_SAMPLE,
            controller.observeStableEntryTarget("window", "target", 1_000L))
        assertEquals(EntryTargetStabilityResult.STABLE,
            controller.observeStableEntryTarget("window", "target", 1_250L))
        assertTrue(controller.reserveEntryTap("entry"))
        assertFalse(held("", 1_300L))
        assertFalse(held(card, 1_300L))
        assertTrue(controller.recordEntryDispatch("entry", 1_400L))
        assertTrue(held("", 1_500L))
        assertTrue(held(list, 1_500L))
        assertTrue(held(card, 1_500L))
        assertFalse(held("", 1_500L, fresh = false))
        assertFalse(held("OtherActivity", 1_500L))
        assertFalse(held("", 1_399L))
        assertFalse(held("", 6_400L))
        assertEquals(MomoSayHiNavigationPhase.WAITING_FOR_PROFILE_CARD, controller.phase)
        assertFalse(controller.markCardListTapSubmitted())
        assertTrue(controller.finishEntryTap("entry", true, 1_800L))
        assertTrue(held("", 6_799L))
        assertFalse(held("", 6_800L))
        assertFalse(controller.isEntryRequestCurrent("entry"))
        controller.beginEntrySearch()
        assertFalse(held("", 2_000L))
        controller.observeStableEntryTarget("window", "target", 2_000L)
        controller.observeStableEntryTarget("window", "target", 2_250L)
        assertTrue(controller.reserveEntryTap("rejected"))
        assertTrue(controller.finishEntryTap("rejected", false, 2_300L))
        assertFalse(held("", 2_400L))
    }

    @Test
    fun greetingProfileEntryMissRemainsRetryableWithoutSafeTargetFailureOrSuccessCredit() {
        val repo = object : MomoSayHiTraversalCheckpointRepository {
            var saved: MomoSayHiTraversalCheckpointRecord? = null
            override fun load(nowEpochMs: Long) = saved
            override fun save(checkpoint: MomoSayHiTraversalCheckpointRecord) { saved = checkpoint }
            override fun clear() { saved = null }
        }
        val state = MomoSayHiTraversalState(MomoSayHiTraversalCheckpointStore(repo))
        val row = "a".repeat(64)
        val other = "b".repeat(64)
        val reason = MomoAvatarClickFailureReason.PROFILE_PAGE_NOT_CONFIRMED.name
        var now = 1_000L
        repeat(6) {
            val result = state.deferRow(row, reason, now)
            assertEquals(0, result.safeTargetFailures)
            assertFalse(result.safeTargetRetryExhausted)
            assertFalse(state.isProcessedRow(row))
            assertFalse(state.isDeferredRow(other))
            assertTrue(state.hasRetryableDeferredRows())
            assertFalse(state.isDeferredRetryDue(row, now + result.delayMs - 1))
            now += result.delayMs
            assertTrue(state.isDeferredRetryDue(row, now))
        }
        assertTrue(state.consumeVerifiedReturnReceipts().isEmpty())
        val restored = MomoSayHiTraversalState(MomoSayHiTraversalCheckpointStore(repo))
        restored.restore()
        assertTrue(restored.isDeferredRetryDue(row, now))
        assertFalse(restored.isProcessedRow(row))
        assertTrue(restored.consumeVerifiedReturnReceipts().isEmpty())
    }

    @Test
    fun repeatedUnsubmittedSwipesRecoverOnTheSameWindowAfterBoundedWait() {
        val gate = MomoSayHiProfileDeferredRetryGate(sameWindowProbeDelayMs = 500L)
        assertTrue(gate.mayAttempt(window, 1000L))
        gate.onDeferred("first", window, 1000L)
        assertFalse(gate.mayAttempt(window, 1499L))
        assertTrue(gate.mayAttempt(window, 1500L))
        gate.onDeferred("second", window, 1500L)
        assertFalse(gate.mayAttempt(window, 2499L))
        // A duplicate callback is not a new failure or a renewed deadline.
        gate.onDeferred("second", window, 2499L)
        assertTrue(gate.mayAttempt(window, 2500L))
        repeat(12) { index -> gate.onDeferred("later-$index", window, 3000L + index) }
        assertFalse(gate.mayAttempt(window, 33010L))
        assertTrue(gate.mayAttempt(window, 33011L))
        assertTrue(gate.mayAttempt(window.copy(generation = 7L), 33012L))
        gate.reset()
        assertTrue(gate.mayAttempt(window, 0L))
    }

    @Test
    fun rejectedAndDeferredProfileScrollsShareRetryBudgetWithoutClaimingCompletion() {
        // Both existing adapter owners call this same production classification and gate.
        val gate = MomoSayHiProfileDeferredRetryGate(sameWindowProbeDelayMs = 500L)
        fun result(status: GestureExecutionStatus, id: String, at: Long) =
            gate.settle(MomoSayHiProfileDeferredRetryGate.classifyResult(status), id, window, at)

        assertEquals(ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED, result(GestureExecutionStatus.DEFERRED, "rejected-before-dispatch", 1000L))
        assertFalse(gate.mayAttempt(window, 1499L))
        assertTrue(gate.mayAttempt(window, 1500L))
        assertEquals(ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED, result(GestureExecutionStatus.DEFERRED, "deferred", 1500L))
        assertFalse(gate.mayAttempt(window, 2499L))
        assertTrue(gate.mayAttempt(window, 2500L))
        assertEquals(ProfileScrollOutcome.COMPLETED, result(GestureExecutionStatus.COMPLETED, "completed", 2500L))
        assertTrue(gate.mayAttempt(window, 2500L)) // caller retains the one-completed-swipe budget
    }

    @Test
    fun uncertainProfileScrollResultsNeverQualifyAsDefiniteNonExecution() {
        val policy = MomoSayHiProfileDeferredRetryGate.Companion
        assertEquals(ProfileScrollOutcome.UNKNOWN, policy.classifyResult(GestureExecutionStatus.CANCELLED))
        assertEquals(ProfileScrollOutcome.UNKNOWN, policy.classifyResult(GestureExecutionStatus.FAILED))
        assertNull(policy.classifySubmission(GestureSubmission.ACCEPTED, false))
        assertNull(policy.classifySubmission(GestureSubmission.ACCEPTED, true))
        assertEquals(ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED,
            policy.classifySubmission(GestureSubmission.DEFERRED_NOT_READY, false))
        assertEquals(ProfileScrollOutcome.UNKNOWN,
            policy.classifySubmission(GestureSubmission.REJECTED, false))
        assertEquals(ProfileScrollOutcome.UNKNOWN, policy.classifyResult(GestureExecutionStatus.REJECTED))
        assertEquals(ProfileScrollOutcome.UNKNOWN,
            policy.classifySubmission(GestureSubmission.DEFERRED_NOT_READY, true))
        assertEquals(ProfileScrollOutcome.UNKNOWN,
            policy.classifySubmission(GestureSubmission.REJECTED, true))
    }

    @Test
    fun equalAiClickLogSignaturesCannotDiscardRealNavigationSourceEvidence() {
        val events = mutableListOf<AccessibilityEventEnvelope>()
        val logs = mutableListOf<String>()
        val suppressed = mutableListOf<AccessibilityEventEnvelope>()
        val row = ScreenRect(10, 10, 100, 100)
        val pipeline = AndroidAccessibilityEventPipeline(
            targetPackage = { "com.immomo.momo" },
            freedomPackage = "com.freedom",
            resolveAppLabel = { "Target" },
            unifiedAccessibilityEntry = UnifiedAccessibilityEntry { event ->
                if (event is UnifiedAccessibilityEvent.TargetApplication) events += event.event
            },
            interactionDiagnostics = { _, _ -> emptyList() },
            handleManualInteractionFallback = {},
            updateAppPage = { _, _ -> },
            appendLog = { logs += it },
            currentActivityClass = { "ListActivity" },
            observeWindowStateEvent = { _, _, _ -> },
            onBrowseEventLogged = {},
            currentWindowGeneration = { 17L },
            onDuplicateSuppressed = { suppressed += it }
        )
        val missing = AccessibilityEventEnvelope(
            type = AccessibilityEventType.VIEW_CLICKED,
            packageName = "com.immomo.momo",
            className = "android.widget.RelativeLayout",
            contentChanges = setOf(AccessibilityContentChange.OTHER),
            eventTimeMillis = 1_000L,
            eventText = emptyList(),
            contentDescription = null,
            source = null,
            windowId = 41
        )
        val verified = missing.copy(eventTimeMillis = 1_050L, source = AccessibilitySourceSnapshot(
            className = missing.className, viewId = "row", text = null, contentDescription = null,
            bounds = row, clickable = true, longClickable = false, scrollable = false, editable = false
        ))
        val conflict = verified.copy(eventTimeMillis = 1_100L, source = verified.source!!.copy(
            viewId = "vip_badge"
        ))
        for (event in listOf(missing, verified, conflict)) {
            pipeline.processNormalized(event, AccessibilityEvent.TYPE_VIEW_CLICKED,
                RunMode.AI_REPLY, now = event.eventTimeMillis)
        }
        // Same visible-log signature, different actual evidence. Both later clicks
        // are delivered exactly once, with unchanged window/time/source metadata.
        assertEquals(1, logs.size)
        assertEquals(listOf(verified, conflict).map { it.copy(pageGeneration = 17L) }, suppressed)
        assertEquals(listOf(missing, verified, conflict).map { it.copy(pageGeneration = 17L) }, events)
        val evidence = events.map {
            MomoSayHiRowClickHitPolicy.evaluate(row, it.source?.viewId,
                it.source?.contentDescription, it.source?.bounds, it.source?.clickable == true).evidence
        }
        assertEquals(listOf(ActionTargetEvidence.MISSING, ActionTargetEvidence.VERIFIED,
            ActionTargetEvidence.CONFLICT), evidence)

        assertTrue(MomoSayHiRowClickHitPolicy.matchesDispatchWindow(41, 41))
        for ((source, event) in listOf(41 to -1, -1 to -1, 41 to 42)) {
            assertFalse(MomoSayHiRowClickHitPolicy.matchesDispatchWindow(source, event))
        }
        assertFalse(MomoSayHiRowClickHitPolicy.mayAccept(false, evidence.first()))
        assertTrue(MomoSayHiRowClickHitPolicy.mayAccept(false, evidence[1]))
        assertFalse(MomoSayHiRowClickHitPolicy.mayAccept(true, evidence[1]))

        // Ordinary duplicate observations still coalesce; the click repair is not
        // permission to flood the AI observation scheduler with every event type.
        val change = missing.copy(type = AccessibilityEventType.WINDOW_CONTENT_CHANGED,
            eventTimeMillis = 2_000L)
        pipeline.processNormalized(change, AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            RunMode.AI_REPLY, now = 2_000L)
        pipeline.processNormalized(change.copy(eventTimeMillis = 2_050L),
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED, RunMode.AI_REPLY, now = 2_050L)
        assertEquals(4, events.size)
        assertEquals(2, logs.size)
        assertEquals(3, suppressed.size)
        assertEquals(AccessibilityEventType.WINDOW_CONTENT_CHANGED, events.last().type)
    }

    @Test
    fun dispatchAndClickSourceFactsDoNotInventSuccessOrFailure() {
        val row = ScreenRect(10, 10, 100, 100)
        fun hit(id: String?, bounds: ScreenRect?, clickable: Boolean) =
            MomoSayHiRowClickHitPolicy.evaluate(row, id, null, bounds, clickable).evidence
        assertEquals(ActionTargetEvidence.MISSING, hit(null, null, false))
        assertEquals(ActionTargetEvidence.MISSING, hit("img_avatar", null, false))
        assertEquals(ActionTargetEvidence.CONFLICT, hit("vip_badge", null, false))
        assertEquals(ActionTargetEvidence.CONFLICT, hit("row", ScreenRect(0, 0, 5, 5), true))
        assertEquals(ActionTargetEvidence.VERIFIED, hit("row", row, true))
        assertEquals(ActionDispatchFact.ADMITTED, GestureSubmission.ACCEPTED.dispatchFact)
        assertEquals(ActionDispatchFact.NOT_DISPATCHED, GestureSubmission.DEFERRED_NOT_READY.dispatchFact)
        assertEquals(ActionDispatchFact.UNKNOWN, GestureSubmission.REJECTED.dispatchFact)
        assertEquals(ActionDispatchFact.COMPLETED, GestureExecutionStatus.COMPLETED.dispatchFact)
        assertFalse(GlobalActionEvidence(ActionDispatchFact.UNKNOWN, "platform").accepted)
        assertFalse(GlobalActionEvidence(ActionDispatchFact.NOT_DISPATCHED, "gate").accepted)
        assertTrue(GlobalActionEvidence(ActionDispatchFact.PLATFORM_ACCEPTED, "platform").accepted)
    }

    @Test
    fun missingGreetingClickSourceRequiresCompletedDispatchAndIndependentDestinationIdentity() {
        val missing = ActionTargetEvidence.MISSING
        val conflict = ActionTargetEvidence.CONFLICT
        val verified = ActionTargetEvidence.VERIFIED
        fun admits(source: ActionTargetEvidence = missing, visit: Boolean = true,
            dispatched: Boolean = true, completed: Boolean = true, original: Boolean = true,
            header: Boolean = true, windowCurrent: Boolean = true,
            recheckRequired: Boolean = true, independent: Boolean = true
        ): Boolean {
            val visitEvidence = MomoSayHiRowClickHitPolicy.mayAcceptVisitEvidence(
                source, visit, dispatched, completed, original, recheckRequired, independent
            )
            return MomoSayHiRowClickHitPolicy.mayAdmitChatDestination(visitEvidence, header, windowCurrent)
        }
        assertTrue(admits())
        assertFalse(admits(independent = false))
        assertFalse(admits(completed = false))
        assertFalse(admits(dispatched = false))
        assertFalse(admits(visit = false))
        assertFalse(admits(original = false))
        assertFalse(admits(header = false))
        assertFalse(admits(windowCurrent = false))
        assertFalse(admits(source = conflict))
        // A late source event cannot override an already-required but failed identity recheck.
        assertFalse(admits(source = verified, independent = false))
        // The accepted-source normal lane remains intact. No extra profile visit.
        assertTrue(admits(source = verified, recheckRequired = false, independent = false))
        assertFalse(admits(source = verified, recheckRequired = false, header = false))
        assertFalse(admits(source = missing, recheckRequired = false, independent = false))
        assertFalse(MomoSayHiRowClickHitPolicy.mayAccept(false, missing))
    }

    @Test
    fun greetingDestinationIdentityChildUsesExactVisitAndOriginalReturnReceipt() {
        val contacts = mutableMapOf<String, ContactProfile>()
        var nextId = 0
        val repository = object : ConversationRepository {
            override fun findContactsByIdentityKeyHash(identityKeyHash: String): List<ContactProfile> =
                contacts.values.filter { it.identityKeyHash == identityKeyHash }
            override fun upsertContact(profile: ContactProfile) { contacts[profile.contactId] = profile }
            override fun persistMessages(contactId: String, conversationId: String, identityConfidence: String,
                capturedAtMillis: Long, messages: List<ConversationMessageInput>): MessageStoreResult =
                error("identity-only child must not persist messages")
        }
        val state = MomoInboxIdentityCaptureState(ContactIdentityManager(repository) { "test-${++nextId}" })
        val original = requireNotNull(state.resolveCapturedProfileIdentity(
            "original", "same name", "platform-a", "row", "AI_REPLY_RECEIVED_GREETINGS", {}
        )?.contactId)
        val source = window.copy(activityClass = "ChatActivity")
        val anchor = ObservedDetailIdentityAnchor("same name", source, 1L, "row-dispatch", "AI_REPLY_RECEIVED_GREETINGS")
        val privateAnchor = anchor.copy(taskId = "AI_REPLY_PRIVATE_MESSAGES")
        assertFalse(anchor.opaqueKey() == privateAnchor.opaqueKey())
        val foreign = anchor.copy(visitToken = "other-dispatch")
        fun begin(platformId: String): PendingInboxIdentityCapture {
            val pending = PendingInboxIdentityCapture(anchor, InboxIdentityCaptureStage.WAITING_LIST_RETURN, 0L, 6000L)
            pending.profileEntryVerified = true
            pending.profileReadCompleted = true
            pending.platformUserId = platformId
            assertNull(state.registerCapture(anchor.opaqueKey(), pending) {})
            return pending
        }
        val verified = MomoIdentityVerificationResult.IDENTITY_VERIFIED
        val pending = begin("platform-a")
        assertTrue(state.hasObservedCapture(anchor.opaqueKey()))
        assertFalse(state.hasObservedCapture(foreign.opaqueKey()))
        assertEquals(verified, state.completePendingInboxIdentityBinding(pending, true, {}, returnedToOriginalChat = true))
        assertFalse(state.hasObservedReturn(foreign.opaqueKey()))
        assertFalse(state.hasObservedReturn(privateAnchor.opaqueKey()))
        val outcome = state.observeContactIdentityCapture(anchor, { error("must consume current outcome") }, {})
        assertEquals(original, outcome.verifiedIdentity?.contactId)
        assertTrue(state.consumeObservedReturn(anchor.opaqueKey()))
        assertFalse(state.consumeObservedReturn(anchor.opaqueKey()))
        state.cancelObservedCapture(anchor.opaqueKey())
        val different = begin("platform-b")
        assertEquals(verified, state.completePendingInboxIdentityBinding(different, true, {}, returnedToOriginalChat = true))
        val otherId = state.observeContactIdentityCapture(anchor, { error("must consume current outcome") }, {}).verifiedIdentity?.contactId
        assertEquals(MomoIdentityVerificationResult.IDENTITY_CONFLICT,
            MomoSayHiIdentityFingerprintPolicy.classifyRecoveredContact(original, otherId, verified))
        state.cancelObservedCapture(anchor.opaqueKey())
        val retired = begin("platform-a")
        state.cancelObservedCapture(anchor.opaqueKey())
        assertNull(state.completePendingInboxIdentityBinding(retired, true, {}, returnedToOriginalChat = true))
        assertFalse(state.hasObservedReturn(anchor.opaqueKey()))
    }

    @Test
    fun profileReadAndResolverResultsDistinguishMissingFromExplicitConflict() {
        val verified = ContactRowIdentity("snapshot", "row", "contact", ContactIdentityConfidence.PLATFORM_ID_VERIFIED)
        val missing = MomoSayHiPlatformIdentityReadout(null, MomoSayHiPlatformIdentityStatus.MISSING, 0, "missing")
        val conflict = MomoSayHiPlatformIdentityReadout(null, MomoSayHiPlatformIdentityStatus.AMBIGUOUS, 2, "conflict")
        val unique = MomoSayHiPlatformIdentityReadout("sample-id", MomoSayHiPlatformIdentityStatus.CONFIRMED, 1, "unique")
        assertEquals(MomoIdentityVerificationResult.IDENTITY_RETRYABLE, classifyMomoProfileIdentity(missing, null))
        assertEquals(MomoIdentityVerificationResult.IDENTITY_RETRYABLE, classifyMomoProfileIdentity(unique, null))
        assertEquals(MomoIdentityVerificationResult.IDENTITY_RETRYABLE, classifyMomoProfileIdentity(missing, verified))
        assertEquals(MomoIdentityVerificationResult.IDENTITY_CONFLICT, classifyMomoProfileIdentity(conflict, verified))
        assertEquals(MomoIdentityVerificationResult.IDENTITY_VERIFIED, classifyMomoProfileIdentity(unique, verified))
    }

    @Test
    fun originalRowReturnReceiptIsIndependentOfIdentityResultAndCannotBeConsumedByAnotherRow() {
        var failResolve = true
        val repository = object : ConversationRepository {
            override fun findContactsByIdentityKeyHash(identityKeyHash: String): List<ContactProfile> {
                if (failResolve) error("test resolver unavailable")
                return emptyList()
            }
            override fun upsertContact(profile: ContactProfile) = Unit
            override fun persistMessages(contactId: String, conversationId: String, identityConfidence: String,
                capturedAtMillis: Long, messages: List<ConversationMessageInput>): MessageStoreResult =
                error("identity test must not persist messages")
        }
        val state = MomoInboxIdentityCaptureState(ContactIdentityManager(repository) { "test-contact" })
        val anchor = InboxIdentityRowAnchor(1, listOf(1), "Sample Contact", ScreenRect(0, 0, 100, 100))
        val other = anchor.copy(rowIndex = 2)
        fun begin(id: String?, conflict: Boolean = false): PendingInboxIdentityCapture =
            PendingInboxIdentityCapture(anchor, InboxIdentityCaptureStage.WAITING_LIST_RETURN, 0L, 5000L).apply {
                platformUserId = id
                profileReadCompleted = true
                profileEntryVerified = id != null
                profileIdentityConflict = conflict
                assertNull(state.registerCapture(anchor.opaqueKey(), this) {})
            }
        val retry = begin("sample-id")
        assertEquals(MomoIdentityVerificationResult.IDENTITY_RETRYABLE,
            state.completePendingInboxIdentityBinding(retry, true, {}, returnedToOriginalChat = true))
        assertNull(state.cachedPlatformId(anchor.opaqueKey()))
        assertFalse(state.hasIdentityConflict(anchor.opaqueKey()))
        assertFalse(state.hasReturnReinspection(other.opaqueKey()))
        assertFalse(state.consumeIdentityReturnReinspectionRequest(other.opaqueKey()))
        assertTrue(state.hasReturnReinspection(anchor.opaqueKey()))
        assertTrue(state.consumeIdentityReturnReinspectionRequest(anchor.opaqueKey()))
        assertFalse(state.consumeIdentityReturnReinspectionRequest(anchor.opaqueKey()))
        assertNull(state.checkCaptureAdmission(anchor.opaqueKey()) {})

        failResolve = false
        val success = begin("sample-id")
        assertEquals(MomoIdentityVerificationResult.IDENTITY_VERIFIED,
            state.completePendingInboxIdentityBinding(success, true, {}, returnedToOriginalChat = true))
        assertEquals("sample-id", state.cachedPlatformId(anchor.opaqueKey()))
        assertTrue(state.consumeIdentityReturnReinspectionRequest(anchor.opaqueKey()))
        assertNull(state.completePendingInboxIdentityBinding(retry, true, {}, returnedToOriginalChat = true))

        state.resetForRun()
        val conflict = begin(null, true)
        assertEquals(MomoIdentityVerificationResult.IDENTITY_CONFLICT,
            state.completePendingInboxIdentityBinding(conflict, false, {}, returnedToOriginalChat = true))
        assertNull(state.cachedPlatformId(anchor.opaqueKey()))
        assertTrue(state.hasIdentityConflict(anchor.opaqueKey()))
        assertFalse(state.hasIdentityConflict(other.opaqueKey()))
        assertEquals(ContactIdentityCaptureRequestResult.REJECTED, state.checkCaptureAdmission(anchor.opaqueKey()) {})
        assertTrue(state.consumeIdentityReturnReinspectionRequest(anchor.opaqueKey()))
        assertFalse(state.consumeIdentityReturnReinspectionRequest(anchor.opaqueKey()))
        state.resetForRun()
        assertFalse(state.hasIdentityConflict(anchor.opaqueKey()))
    }

    @Test
    fun rejectedAvatarThenUncertainAvatarAndRejectedProfileSwipeRetainOriginalIdentity() {
        val repository = object : ConversationRepository {
            override fun findContactsByIdentityKeyHash(identityKeyHash: String): List<ContactProfile> = emptyList()
            override fun upsertContact(profile: ContactProfile) = Unit
            override fun persistMessages(contactId: String, conversationId: String, identityConfidence: String,
                capturedAtMillis: Long, messages: List<ConversationMessageInput>): MessageStoreResult =
                error("identity test must not persist messages")
        }
        val state = MomoInboxIdentityCaptureState(ContactIdentityManager(repository) { "test-contact" })
        val anchor = InboxIdentityRowAnchor(1, listOf(1), "Sample Contact", ScreenRect(0, 0, 100, 100))
        val key = anchor.opaqueKey()
        fun begin() = PendingInboxIdentityCapture(anchor, InboxIdentityCaptureStage.AVATAR_TAP_PENDING, 0L, 5000L).apply {
            assertNull(state.registerCapture(key, this) {})
            listOf(MomoAvatarClickTransactionState.AVATAR_PAGE_READING,
                MomoAvatarClickTransactionState.AVATAR_LOCATING,
                MomoAvatarClickTransactionState.AVATAR_IDENTITY_VERIFYING,
                MomoAvatarClickTransactionState.AVATAR_CLICKING).forEach {
                state.transitionAvatarClickState(this, it, "fixture", {})
            }
        }
        val rejected = begin()
        state.applyAvatarGestureResult(rejected, GestureExecutionStatus.DEFERRED, {})
        assertNull(state.pendingInboxIdentityCapture)
        assertFalse(state.hasIdentityConflict(key))
        assertFalse(state.hasReturnReinspection(key))
        val missed = begin()
        state.applyAvatarGestureResult(missed, GestureExecutionStatus.COMPLETED, {})
        assertEquals(InboxIdentityCaptureStage.WAITING_PROFILE, missed.stage)
        state.releaseAvatarCaptureAfterProfileMiss(
            missed, MomoAvatarClickFailureReason.PROFILE_PAGE_NOT_CONFIRMED, {}
        )
        assertEquals(MomoAvatarClickTransactionState.AVATAR_RETRY_WAITING, missed.avatarClickState)
        assertNull(state.pendingInboxIdentityCapture)
        assertFalse(state.hasIdentityConflict(key))
        assertFalse(state.hasReturnReinspection(key))
        assertNull(state.cachedPlatformId(key))
        val retry = begin()
        state.applyAvatarGestureResult(missed, GestureExecutionStatus.COMPLETED, {})
        state.applyAvatarGestureResult(rejected, GestureExecutionStatus.COMPLETED, {})
        assertEquals(InboxIdentityCaptureStage.AVATAR_TAP_PENDING, retry.stage)
        state.applyAvatarGestureResult(retry, GestureExecutionStatus.FAILED, {})
        assertEquals(InboxIdentityCaptureStage.WAITING_PROFILE, retry.stage)
        state.applyAvatarGestureResult(retry, GestureExecutionStatus.REJECTED, {})
        assertTrue(state.pendingInboxIdentityCapture === retry)
        val gate = MomoSayHiProfileDeferredRetryGate(sameWindowProbeDelayMs = 500L)
        assertEquals(ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED,
            gate.settle(MomoSayHiProfileDeferredRetryGate.classifyResult(GestureExecutionStatus.DEFERRED), "first", window, 1000L))
        assertFalse(gate.mayAttempt(window, 1499L))
        assertTrue(gate.mayAttempt(window, 1500L))
        assertEquals(ProfileScrollOutcome.COMPLETED,
            gate.settle(MomoSayHiProfileDeferredRetryGate.classifyResult(GestureExecutionStatus.COMPLETED), "second", window, 1500L))
        assertNull(state.cachedPlatformId(key))
        assertFalse(state.hasReturnReinspection(key))
        // Independent source verification and ID read are supplied by the fixture.
        retry.stage = InboxIdentityCaptureStage.WAITING_LIST_RETURN
        retry.platformUserId = "sample-id"
        retry.profileEntryVerified = true
        retry.profileReadCompleted = true
        assertEquals(MomoIdentityVerificationResult.IDENTITY_VERIFIED,
            state.completePendingInboxIdentityBinding(retry, true, {}, returnedToOriginalChat = true))
        assertEquals("sample-id", state.cachedPlatformId(key))
        assertTrue(state.consumeIdentityReturnReinspectionRequest(key))
        assertFalse(state.consumeIdentityReturnReinspectionRequest(key))
    }

    @Test
    fun bothProductionProfileCaptureLanesShareScrollSettlementAndRejectStaleCallbacks() {
        val repository = object : ConversationRepository {
            override fun findContactsByIdentityKeyHash(identityKeyHash: String): List<ContactProfile> = emptyList()
            override fun upsertContact(profile: ContactProfile) = Unit
            override fun persistMessages(contactId: String, conversationId: String, identityConfidence: String,
                capturedAtMillis: Long, messages: List<ConversationMessageInput>): MessageStoreResult =
                error("identity test must not persist messages")
        }
        val state = MomoInboxIdentityCaptureState(ContactIdentityManager(repository) { "test-contact" })
        val anchor = InboxIdentityRowAnchor(1, listOf(1), "Sample Contact", ScreenRect(0, 0, 100, 100))
        val privateCapture = PendingInboxIdentityCapture(anchor, InboxIdentityCaptureStage.WAITING_PROFILE, 0L, 6000L)
        assertNull(state.registerCapture(anchor.opaqueKey(), privateCapture) {})
        val greetingCapture = state.greetingProfileCapture(5000L)
        assertTrue(greetingCapture === state.greetingProfileCapture(5000L))
        val captures = listOf(privateCapture, greetingCapture)
        val missing = MomoSayHiPlatformIdentityReadout(null, MomoSayHiPlatformIdentityStatus.MISSING, 0, "missing")
        val unique = MomoSayHiPlatformIdentityReadout("sample-id", MomoSayHiPlatformIdentityStatus.CONFIRMED, 1, "unique")
        val decision = MomoInboxIdentityCaptureState.ProfileCapture.ReadDecision.NEED_SCROLL
        for ((index, capture) in captures.withIndex()) {
            val first = "first-$index"
            val second = "second-$index"
            assertEquals(decision, capture.decideRead(missing))
            assertTrue(capture.reserveProfileScroll(first, window, 1000L))
            assertFalse(capture.reserveProfileScroll(second, window, 1000L))
            assertFalse(capture.settleProfileScroll("foreign", ProfileScrollOutcome.COMPLETED, 1000L, 1000L))
            assertEquals(first, capture.profileScrollRequestId)
            assertEquals(window.windowId, capture.profileScrollWindowId)
            assertTrue(capture.settleProfileScroll(first, ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED, 1000L, 1000L))
            assertFalse(capture.profileScrollInFlight)
            assertFalse(capture.profileScrollAttempted)
            assertFalse(capture.profileScrollOutcomeUnknown)
            // Production uses the existing five-second foreground quiet period.
            assertFalse(capture.mayAttemptProfileScroll(window, 5999L))
            assertTrue(capture.reserveProfileScroll(second, window, 6000L))
            assertFalse(capture.settleProfileScroll(first, ProfileScrollOutcome.COMPLETED, 6100L, 6100L))
            assertEquals(second, capture.profileScrollRequestId)
            val retired = requireNotNull(capture.retireProfileScroll(6200L))
            assertEquals(second, retired.requestId)
            assertEquals(window, retired.window)
            assertFalse(capture.settleProfileScroll(second, ProfileScrollOutcome.COMPLETED, 6300L, 6300L))
            assertTrue(capture.profileScrollOutcomeUnknown)
            assertFalse(capture.profileScrollAttempted)
            assertFalse(capture.mayAttemptProfileScroll(window.copy(generation = 7L), 60000L))
            assertTrue(capture.isProfileScrollSettling(6699L, 500L))
            assertFalse(capture.isProfileScrollSettling(6700L, 500L))
            assertEquals(MomoInboxIdentityCaptureState.ProfileCapture.ReadDecision.FINAL_UNVERIFIED, capture.decideRead(missing))
            assertEquals(MomoInboxIdentityCaptureState.ProfileCapture.ReadDecision.UNIQUE_ID, capture.decideRead(unique))
            capture.resetProfileCapture()
            assertTrue(capture.reserveProfileScroll("completed-$index", window, 3000L))
            assertTrue(capture.settleProfileScroll("completed-$index", ProfileScrollOutcome.COMPLETED, 3100L, 3100L))
            assertTrue(capture.profileScrollAttempted)
            assertFalse(capture.profileScrollOutcomeUnknown)
            assertFalse(capture.mayAttemptProfileScroll(window, 60000L))
            assertFalse(captures[1 - index].settleProfileScroll("completed-$index", ProfileScrollOutcome.UNKNOWN, 3200L, 3200L))
        }

        // Different visits share implementation, not their attempt counters or return evidence.
        privateCapture.recordProfileBackSubmission(window.windowId, true, 2105, 2, 1000L)
        assertEquals(1, privateCapture.backAttempts)
        assertEquals(0, greetingCapture.backAttempts)
        assertFalse(greetingCapture.profileBackDialogPending)
        privateCapture.observeProfileDialogGone()
        assertFalse(privateCapture.profileBackDialogPending)
        assertEquals(2105, privateCapture.profileBackDialogWindowId)
        privateCapture.observeProfileReturn()
        assertEquals(-1, privateCapture.profileBackWindowId)
        greetingCapture.recordProfileBackSubmission(window.windowId, false, -1, 2, 1000L)
        assertFalse(privateCapture.profileBackRetryGate.mayRetry("private", 6999L))
        assertFalse(greetingCapture.profileBackRetryGate.mayRetry("greeting", 6000L))
        assertTrue(greetingCapture.profileBackRetryGate.mayRetry("greeting", 6500L))
        assertFalse(privateCapture.profileBackRetryGate.mayRetry("private", 7000L))
        assertTrue(privateCapture.profileBackRetryGate.mayRetry("private", 7500L))

        state.resetForRun()
        assertNull(state.pendingInboxIdentityCapture)
        assertEquals(0, greetingCapture.backAttempts)
        assertFalse(greetingCapture.profileScrollAttempted)
        assertFalse(greetingCapture.profileScrollOutcomeUnknown)
        assertFalse(greetingCapture.settleProfileScroll("completed-1", ProfileScrollOutcome.UNKNOWN, 8000L, 8000L))
        assertTrue(greetingCapture.reserveProfileScroll("new-run", window, 8000L))
    }

    @Test
    fun sharedResolverNeverPromotesMissingIdAndBothAvatarSourcesRequireIndependentProfileProof() {
        var lookupCalls = 0
        var failResolve = true
        val repository = object : ConversationRepository {
            override fun findContactsByIdentityKeyHash(identityKeyHash: String): List<ContactProfile> {
                lookupCalls++
                if (failResolve) error("test resolver unavailable")
                return emptyList()
            }
            override fun upsertContact(profile: ContactProfile) = Unit
            override fun persistMessages(contactId: String, conversationId: String, identityConfidence: String,
                capturedAtMillis: Long, messages: List<ConversationMessageInput>): MessageStoreResult =
                error("identity test must not persist messages")
        }
        val owner = MomoInboxIdentityCaptureState(ContactIdentityManager(repository) { "test-contact" })
        assertNull(owner.resolveCapturedProfileIdentity("missing", "Sample Contact", null, "row-key", "greeting", {}))
        assertEquals(0, lookupCalls)
        assertNull(owner.resolveCapturedProfileIdentity("failure", "Sample Contact", "sample-id", "row-key", "greeting", {}))
        assertTrue(lookupCalls > 0)
        failResolve = false
        assertEquals(ContactIdentityConfidence.PLATFORM_ID_VERIFIED,
            owner.resolveCapturedProfileIdentity("success", "Sample Contact", "sample-id", "row-key", "greeting", {})?.confidence)
        val anchor = InboxIdentityRowAnchor(1, listOf(1), "Sample Contact", ScreenRect(0, 0, 100, 100))
        val privateCapture = PendingInboxIdentityCapture(anchor, InboxIdentityCaptureStage.AVATAR_TAP_PENDING, 0L, 6000L)
        val greetingCapture = owner.greetingProfileCapture(5000L)
        for (capture in listOf(privateCapture, greetingCapture)) {
            listOf(MomoAvatarClickTransactionState.AVATAR_PAGE_READING,
                MomoAvatarClickTransactionState.AVATAR_LOCATING,
                MomoAvatarClickTransactionState.AVATAR_IDENTITY_VERIFYING,
                MomoAvatarClickTransactionState.AVATAR_CLICKING).forEach {
                owner.transitionAvatarClickState(capture, it, "source proof fixture", {})
            }
            owner.settleAvatarOutcome(capture, ProfileScrollOutcome.UNKNOWN, {})
            assertEquals(MomoAvatarClickTransactionState.AVATAR_ENTRY_VERIFYING, capture.avatarClickState)
            assertFalse(capture.profileReadCompleted)
            assertFalse(capture.profileScrollAttempted)
        }
    }

    @Test
    fun exhaustedProfileRoundRearmsOnlyWithOriginalFreshSource() {
        val gate = MomoCompletionBackRetryGate(5000L)
        fun admit(key: String?, time: Long, attempts: Int, same: Boolean, forward: Boolean = false) =
            gate.maySubmitProfileBack(key, time, attempts, 2, same, forward)
        assertFalse(admit(null, 1000L, 0, false))
        assertTrue(admit("dialog", 1000L, 0, false))
        gate.onSubmitted(1000L)
        // An independently gone dialog followed by its profile is a forward step.
        assertTrue(admit("profile", 1100L, 1, false, true))
        gate.onSubmitted(1100L)
        assertFalse(admit("profile", 6099L, 2, true))
        assertFalse(admit("profile", 6100L, 2, true))
        assertFalse(admit("other-profile", 6600L, 2, false))
        assertFalse(admit("other-profile", 7100L, 2, false))
        assertFalse(admit("profile", 7600L, 2, true))
        assertTrue(admit("profile", 8100L, 2, true))
        gate.onSubmitted(8100L)
        assertFalse(admit("profile", 8200L, 1, true))
    }

    @Test
    fun sharedNavigationPolicyRetainsUncertainDispatchAndIsolatesOnlyUnverifiedDestinations() {
        for (fact in ActionDispatchFact.values()) {
            assertEquals(fact != ActionDispatchFact.NOT_DISPATCHED,
                NavigationTransactionPolicy.requiresDestinationVerification(GlobalActionEvidence(fact, "test")))
        }
        assertEquals(ActionDispatchFact.UNKNOWN,
            NavigationTransactionPolicy.submitBack { error("gateway failure") }.fact)
        val notDispatched = NavigationTransactionPolicy.notDispatched("gate rejected")
        assertEquals(ActionDispatchFact.NOT_DISPATCHED, notDispatched.fact)
        for (source in ActionTargetEvidence.values()) {
            for (destination in listOf(false, true)) {
                for (deadline in listOf(false, true)) {
                    val expected = destination && (source == ActionTargetEvidence.CONFLICT ||
                        (source == ActionTargetEvidence.MISSING && deadline))
                    assertEquals(expected, NavigationTransactionPolicy.shouldIsolateUnverifiedDestination(
                        source, destination, deadline))
                }
            }
        }
        val gate = MomoCompletionBackRetryGate(5000L)
        val unknown = GlobalActionEvidence(ActionDispatchFact.UNKNOWN, "platform outcome unavailable")
        if (NavigationTransactionPolicy.requiresDestinationVerification(unknown)) gate.onSubmitted(1000L)
        assertFalse(gate.mayRetry("original", 5999L))
        assertFalse(gate.mayRetry("original", 6000L))
        assertTrue(gate.mayRetry("original", 6500L))
        if (NavigationTransactionPolicy.requiresDestinationVerification(notDispatched)) {
            gate.onSubmitted(6500L)
        } else {
            gate.invalidateSamples()
        }
        assertFalse(gate.mayRetry("original", 7000L))
        assertTrue(gate.mayRetry("original", 7500L))
    }

    @Test
    fun submittedBackRequiresSettledIndependentSourceProofBeforeRetry() {
        val gate = MomoCompletionBackRetryGate(5000L)
        gate.onSubmitted(1000L)
        assertFalse(gate.mayRetry("original", 5999L))
        assertFalse(gate.mayRetry("original", 6000L))
        assertFalse(gate.mayRetry(null, 6500L))
        assertFalse(gate.mayRetry("original", 7000L))
        assertFalse(gate.mayRetry("other-window", 7500L))
        assertFalse(gate.mayRetry("original", 8000L))
        assertTrue(gate.mayRetry("original", 8500L))
        gate.onSubmitted(8500L)
        assertFalse(gate.mayRetry("original", 9000L))
        assertFalse(gate.mayRetry("original", 13500L))
        assertTrue(gate.mayRetry("original", 14000L))
        gate.invalidateSamples()
        assertFalse(gate.mayRetry("original", 14500L))
        gate.reset()
        assertFalse(gate.mayRetry("original", 50000L))
    }
}
