package com.freedom.adapters.social.momo
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiListRow
import com.freedom.adapters.social.momo.receivedgreetings.EntryTargetStabilityResult
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiListSnapshotCoordinator
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiListSnapshotRecoveryPolicy
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiNavigationFlowController
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiNavigationPhase
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiRowClickHitPolicy
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiTraversalCheckpointStore
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiTraversalState
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRecord
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRepository

import com.freedom.features.aireply.privatemessages.PrivateMessageSessionSelectionPolicy

import com.freedom.adapters.social.momo.shared.read.MomoChatMessageDirectionPolicy
import com.freedom.adapters.social.momo.shared.read.MomoChatMessageDirectionResolution
import com.freedom.adapters.social.momo.shared.read.MomoChatMessageLayoutNodeEvidence
import com.freedom.adapters.social.momo.shared.read.MomoChatMessageReadStatusPolicy
import com.freedom.adapters.social.momo.shared.read.MomoChatMessageTextEvidencePolicy
import com.freedom.adapters.social.momo.shared.read.MomoChatOcrCandidateMapper
import com.freedom.adapters.social.momo.shared.read.MomoChatTextEvidence
import com.freedom.adapters.social.momo.shared.session.MomoChatListRowClassification
import com.freedom.adapters.social.momo.shared.session.MomoChatListSessionPolicy
import com.freedom.adapters.social.momo.shared.session.MomoChatListTextSource
import com.freedom.adapters.social.momo.shared.session.MomoChatListTextValue
import com.freedom.adapters.social.momo.shared.session.MomoChatUnreadEvidence
import com.freedom.adapters.social.momo.shared.session.MomoStatusNewDisposition
import com.freedom.adapters.social.momo.shared.session.classifyMomoFireStatus
import com.freedom.adapters.social.momo.shared.reply.MomoDraftInputController
import com.freedom.features.aireply.shared.reply.AiReplyDraftCoordinator

import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsIdentityFingerprintPolicy

import com.freedom.adapters.social.momo.shared.profile.MomoInboxIdentityCaptureState
import com.freedom.adapters.social.momo.shared.profile.PendingInboxIdentityCapture
import com.freedom.adapters.social.momo.shared.profile.InboxIdentityAnchor
import com.freedom.adapters.social.momo.shared.profile.InboxIdentityCaptureStage
import com.freedom.adapters.social.momo.shared.profile.InboxIdentityRowAnchor
import com.freedom.adapters.social.momo.shared.profile.ObservedDetailIdentityAnchor

import com.freedom.adapters.social.momo.shared.profile.canTransitionTo

import com.freedom.adapters.social.momo.shared.profile.MomoAvatarClickFailureReason

import com.freedom.adapters.social.momo.shared.profile.MomoAvatarClickTransactionState

import com.freedom.adapters.social.momo.shared.profile.MomoProfileCapture

import com.freedom.features.shared.personalvisit.NearbyAction
import com.freedom.features.shared.personalvisit.NearbyActionKind
import com.freedom.features.shared.personalvisit.NearbyObservation
import com.freedom.features.shared.personalvisit.NearbyPage
import com.freedom.features.shared.personalvisit.PersonalDynamicVisit

import com.freedom.adapters.social.momo.shared.profile.isTerminalFailure

import com.freedom.adapters.social.momo.shared.profile.MomoIdentityVerificationResult
import com.freedom.adapters.social.momo.shared.profile.classifyMomoIdentityVerification
import com.freedom.adapters.social.momo.shared.profile.classifyMomoProfileIdentity
import com.freedom.adapters.social.momo.shared.profile.MomoPlatformIdentityReadout
import com.freedom.adapters.social.momo.shared.profile.MomoPlatformIdentityStatus
import com.freedom.adapters.social.momo.shared.profile.MomoProfileDeferredRetryGate
import com.freedom.adapters.social.momo.shared.profile.ProfileScrollOutcome

import com.freedom.adapters.social.momo.shared.navigation.MomoCompletionBackRetryGate

import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.accessibility.api.GestureSubmission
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.freedom.features.aireply.ports.ChatUnreadStatus
import com.freedom.features.aireply.ports.ChatUnreadEvidenceSource
import com.freedom.features.aireply.ports.ChatFireStatus
import com.freedom.features.conversation.domain.contact.ContactIdentityObservation
import com.freedom.features.conversation.domain.message.StoredConversationMessage
import org.junit.Assert.assertNotEquals
import com.freedom.features.aireply.domain.message.*
import org.junit.Assert.*
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.NodeTarget
import com.freedom.features.aireply.ports.ChatListCandidateSnapshot
import com.freedom.features.aireply.ports.ChatSessionManagementPolicy
import com.freedom.features.aireply.ports.ChatListUnreadNodeEvidence
import com.freedom.features.aireply.ports.ChatNodeTextSource
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.domain.message.ChatMessageDirection
import com.freedom.features.aireply.domain.message.MessageReadStatus
import com.freedom.features.aireply.domain.message.ChatMessageType
import com.freedom.core.accessibility.api.*
import com.freedom.core.runtime.*
import com.freedom.features.aireply.ai.*
import com.freedom.features.aireply.application.message.*
import com.freedom.features.aireply.ports.*
import java.util.concurrent.Executor
import com.freedom.features.aireply.policy.ConversationFilterEvidence
import com.freedom.features.aireply.policy.ConversationFilterPolicy
import com.freedom.features.aireply.policy.ConversationFilterSettings
import com.freedom.features.aireply.policy.ConversationFilterResult
import com.freedom.features.aireply.policy.ConversationFilterReason
import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.logging.NodeTreeCapturePriority
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.NodeTextCapture
import android.view.accessibility.AccessibilityEvent
import com.freedom.adapters.accessibility.android.AndroidAccessibilityEventPipeline
import com.freedom.core.accessibility.api.UnifiedAccessibilityEntry
import com.freedom.core.accessibility.api.UnifiedAccessibilityEvent
import com.freedom.core.accessibility.events.AccessibilityContentChange
import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.accessibility.events.AccessibilityEventType
import com.freedom.core.accessibility.events.AccessibilitySourceSnapshot
import com.freedom.core.runtime.RunMode
import com.freedom.core.accessibility.api.ActionTargetEvidence
import com.freedom.core.accessibility.api.ActionDispatchFact
import com.freedom.core.accessibility.api.GlobalActionEvidence
import com.freedom.core.accessibility.api.NavigationTransactionPolicy
private fun verifyMomoStatusNewInvalidOrCrossRowGeometryNeverProducesReadOrUnread() {
    val invalidBounds = MomoChatListSessionPolicy.inspectUnreadEvidence(
        viewId = "com.immomo.momo:id/chatlist_item_tv_status_new",
        text = "0", contentDescription = null,
        boundsValid = false, intersectsRow = true, containedInRow = true
    )
    val crossesRow = MomoChatListSessionPolicy.inspectUnreadEvidence(
        viewId = "com.immomo.momo:id/chatlist_item_tv_status_new",
        text = "2", contentDescription = null,
        boundsValid = true, intersectsRow = true, containedInRow = false
    )
    assertEquals(ChatUnreadStatus.UNKNOWN, invalidBounds.status)
    assertEquals(ChatUnreadStatus.UNKNOWN, crossesRow.status)
    assertEquals(MomoStatusNewDisposition.UNKNOWN_INVALID_BOUNDS, invalidBounds.statusNewDisposition)
    assertEquals(MomoStatusNewDisposition.UNKNOWN_OUTSIDE_ROW, crossesRow.statusNewDisposition)
}

private fun verifyInvalidOrOffRowBadgeGeometryIsIgnored() {
    val evidence = MomoChatListSessionPolicy.inspectUnreadEvidence(
        viewId = "com.immomo.momo:id/iv_unread_badge",
        text = null,
        contentDescription = null,
        boundsValid = true,
        intersectsRow = false
    )
    assertEquals(ChatUnreadStatus.UNKNOWN, evidence.status)
}

private fun verifyContradictoryUnreadEvidenceBecomesUnknown() {
    val unread = MomoChatUnreadEvidence(
        ChatUnreadStatus.UNREAD, 2, ChatUnreadEvidenceSource.ACCESSIBILITY_LABEL
    )
    val read = MomoChatUnreadEvidence(
        ChatUnreadStatus.READ, 0, ChatUnreadEvidenceSource.SEMANTIC_VIEW_ID
    )
    val merged = MomoChatListSessionPolicy.mergeUnreadEvidence(unread, read)
    assertEquals(ChatUnreadStatus.UNKNOWN, merged.status)
    assertEquals(ChatUnreadEvidenceSource.CONFLICTING, merged.source)
}

private fun verifyFirePresenceDoesNotBecomeUnreadWithoutSameRowUnreadEvidence() {
    assertEquals(
        ChatFireStatus.FIRE_PRESENT,
        classifyMomoFireStatus(true, ChatUnreadStatus.READ, 0)
    )
    assertEquals(
        ChatFireStatus.FIRE_UNKNOWN,
        classifyMomoFireStatus(true, ChatUnreadStatus.UNKNOWN, null)
    )
}

/** Shared adapter policy regression for G-PRIVATE and G-GREETINGS identity acquisition. */
class MomoIdentityProfileRecoveryTest {
    // PP accepted component regressions, retained in the existing protection file.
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
        assertFalse(controller.markCardListTapSubmitted("card-command", "window", "target"))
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
    fun independentProfileCaptureLanesShareScrollSettlementAndRejectStaleCallbacks() {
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
        val greetingCapture = MomoProfileCapture(5000L)
        assertNotSame(privateCapture, greetingCapture)
        val captures = listOf(privateCapture, greetingCapture)
        val missing = MomoPlatformIdentityReadout(null, MomoPlatformIdentityStatus.MISSING, 0, "missing")
        val unique = MomoPlatformIdentityReadout("sample-id", MomoPlatformIdentityStatus.CONFIRMED, 1, "unique")
        val decision = MomoProfileCapture.ReadDecision.NEED_SCROLL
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
            assertEquals(MomoProfileCapture.ReadDecision.FINAL_UNVERIFIED, capture.decideRead(missing))
            assertEquals(MomoProfileCapture.ReadDecision.UNIQUE_ID, capture.decideRead(unique))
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
        greetingCapture.resetProfileCapture()
        assertNull(state.pendingInboxIdentityCapture)
        assertEquals(0, greetingCapture.backAttempts)
        assertFalse(greetingCapture.profileScrollAttempted)
        assertFalse(greetingCapture.profileScrollOutcomeUnknown)
        assertFalse(greetingCapture.settleProfileScroll("completed-1", ProfileScrollOutcome.UNKNOWN, 8000L, 8000L))
        assertTrue(greetingCapture.reserveProfileScroll("new-run", window, 8000L))
    }

    @Test
    fun bothProfileVisitorsParseFreshIdentityEvidenceThroughSharedReadDecision() {
        val privateCapture = MomoProfileCapture(6000L)
        val greetingCapture = MomoProfileCapture(5000L)
        fun node(path: List<Int>, id: String, value: String, visible: Boolean = true) =
            AccessibilityNodeSnapshot(
                path = NodePath(path), className = "android.widget.TextView",
                viewId = "com.immomo.momo:id/$id", text = value, contentDescription = null,
                bounds = ScreenRect(0, 100, 200, 140), visible = visible, enabled = true,
                checkable = false, checked = false, clickable = false, longClickable = false,
                scrollable = false, editable = false, selected = false, focused = false,
                childCount = 0, packageName = window.packageName, windowId = window.windowId
            )
        val hidden = node(listOf(0), "user_id", "sample123", visible = false)
        val visible = hidden.copy(visible = true)
        val conflict = node(listOf(1), "user_id", "other456")
        val unrelated = node(listOf(2), "age", "25")
        val missingNodes = listOf(hidden, unrelated)
        for ((index, capture) in listOf(privateCapture, greetingCapture).withIndex()) {
            val initial = capture.readVerifiedProfile(missingNodes)
            assertEquals(MomoPlatformIdentityStatus.MISSING, initial.readout.status)
            assertEquals(MomoProfileCapture.ReadDecision.NEED_SCROLL, initial.decision)
            assertEquals(MomoProfileCapture.ReadDecision.UNIQUE_ID,
                capture.readVerifiedProfile(listOf(visible, unrelated)).decision)
            assertFalse(capture.profileScrollAttempted)
            val command = "fresh-scan-$index"
            assertTrue(capture.reserveProfileScroll(command, window, 1000L))
            assertTrue(capture.settleProfileScroll(command, ProfileScrollOutcome.COMPLETED, 1100L, 1100L))
            val reread = capture.readVerifiedProfile(listOf(visible, unrelated))
            assertEquals(MomoProfileCapture.ReadDecision.UNIQUE_ID, reread.decision)
            assertEquals("sample123", reread.readout.value)
            val finalMissing = capture.readVerifiedProfile(missingNodes)
            assertEquals(MomoProfileCapture.ReadDecision.FINAL_UNVERIFIED, finalMissing.decision)
            assertNull(finalMissing.readout.value)
            val ambiguous = capture.readVerifiedProfile(listOf(visible, conflict))
            assertEquals(MomoProfileCapture.ReadDecision.FINAL_UNVERIFIED, ambiguous.decision)
            assertEquals(MomoPlatformIdentityStatus.AMBIGUOUS, ambiguous.readout.status)
            assertEquals(MomoIdentityVerificationResult.IDENTITY_CONFLICT, classifyMomoProfileIdentity(ambiguous.readout, null))
            assertFalse(capture.reserveProfileScroll("second-$index", window, 2000L))
        }
        privateCapture.resetProfileCapture()
        assertTrue(greetingCapture.profileScrollAttempted)
        assertFalse(privateCapture.profileScrollAttempted)
    }

    @Test
    fun personalDynamicVisitCommandsStayBoundToOriginalIdentityCaptureAndLease() {
        val ownership = TaskCoordinator(UiOperationOwnershipCoordinator())
        val privateLease = requireNotNull(ownership.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", 1L))
        val capture = MomoProfileCapture(5000L)
        val win = WindowRef("com.immomo.momo", "Profile", 3L, 91)
        val bounds = ScreenRect(0, 200, 700, 1200)
        var now = 100L
        assertTrue(capture.beginPersonalVisit(win, privateLease, { now }, kotlin.random.Random(7)))
        capture.profileReadCompleted = true
        val first = requireNotNull(capture.personalVisit)
        val page = com.freedom.features.shared.personalvisit.NearbyObservation(win,
            com.freedom.features.shared.personalvisit.NearbyPage.Profile(6, bounds, false))
        val step = first.plan(page, privateLease) { "personal-visit-tab" }
            as com.freedom.features.shared.personalvisit.PersonalDynamicVisit.Step.Dispatch
        assertEquals(com.freedom.features.shared.personalvisit.NearbyActionKind.DYNAMIC_TAB, step.action.kind)
        assertFalse(first.permits(page, step.action.id, privateLease))
        assertTrue(first.reserve(step.action, now))
        assertTrue(first.permits(page, step.action.id, privateLease))
        assertFalse(first.permits(page, "other-command", privateLease))
        assertFalse(first.permits(page.copy(window = win.copy(windowId = 92)), step.action.id, privateLease))
        assertFalse(first.permits(page.copy(window = win.copy(generation = 4L)), step.action.id, privateLease))
        assertFalse(capture.reserveProfileBack("competing-back"))
        assertFalse(first.settle(step.action.copy(id = "late"), ActionDispatchFact.COMPLETED))
        assertTrue(first.settle(step.action, ActionDispatchFact.COMPLETED))
        assertFalse(first.settle(step.action, ActionDispatchFact.COMPLETED))
        val dynamic = page.copy(page = com.freedom.features.shared.personalvisit.NearbyPage.Dynamic(bounds, true))
        val back = (first.plan(dynamic, privateLease) { "personal-visit-back" }
            as com.freedom.features.shared.personalvisit.PersonalDynamicVisit.Step.Dispatch).action
        assertEquals(com.freedom.features.shared.personalvisit.NearbyActionKind.BACK, back.kind)
        assertTrue(first.reserve(back, now))
        val greetingsLease = requireNotNull(ownership.transfer(privateLease, "AI_REPLY_RECEIVED_GREETINGS"))
        assertFalse(first.permits(dynamic, back.id, greetingsLease))
        capture.resetProfileCapture()
        assertNull(capture.personalVisit)
        assertTrue(capture.beginPersonalVisit(win, greetingsLease, { now }, kotlin.random.Random(7)))
        val second = requireNotNull(capture.personalVisit)
        assertNotSame(first, second)
        assertNull(second.pending)
        assertEquals(com.freedom.features.shared.personalvisit.PersonalDynamicVisit.Stage.PROFILE, second.execution.stage)
        assertFalse(second.settle(back, ActionDispatchFact.UNKNOWN))
        val unknown = page.copy(page = com.freedom.features.shared.personalvisit.NearbyPage.Profile(null, null, false))
        val skip = (second.plan(unknown, greetingsLease) { "personal-visit-skip" }
            as com.freedom.features.shared.personalvisit.PersonalDynamicVisit.Step.Dispatch).action
        assertEquals(com.freedom.features.shared.personalvisit.NearbyActionKind.BACK, skip.kind)
        assertNull(second.execution.dynamicTarget)
    }

    @Test
    fun personalVisitActivityTransitionRequiresExactNavigationAndFreshDestinationForBothAiParents() {
        for (taskId in listOf("AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS")) {
            val ownership = TaskCoordinator(UiOperationOwnershipCoordinator())
            val lease = requireNotNull(ownership.tryAcquire(taskId, 1L))
            val capture = MomoProfileCapture(5000L)
            val source = WindowRef("com.immomo.momo", "Profile", 3L, 91)
            val destination = source.copy(activityClass = "Dynamic", generation = 4L)
            val bounds = ScreenRect(0, 200, 700, 1200)
            val profile = com.freedom.features.shared.personalvisit.NearbyObservation(source,
                com.freedom.features.shared.personalvisit.NearbyPage.Profile(6, bounds, false))
            val dynamic = com.freedom.features.shared.personalvisit.NearbyObservation(destination,
                com.freedom.features.shared.personalvisit.NearbyPage.Dynamic(bounds, true))
            assertTrue(capture.beginPersonalVisit(source, lease, { 100L }, kotlin.random.Random(7)))
            capture.profileReadCompleted = true
            val visit = requireNotNull(capture.personalVisit)
            val tab = (visit.plan(profile, lease) { "personal-visit-tab-$taskId" }
                as com.freedom.features.shared.personalvisit.PersonalDynamicVisit.Step.Dispatch).action
            assertTrue(visit.reserve(tab, 100L))
            val entry = com.freedom.core.accessibility.events.SelfNavigationTransition(
                "physical-tab", source.generation, destination.activityClass, destination.generation,
                destination.windowId, 101L, sourceCommandId = tab.id, sourceWindowId = source.windowId)
            assertFalse(visit.attachNavigation(entry.copy(sourceCommandId = "other"), lease))
            assertFalse(visit.attachNavigation(entry, null))
            assertTrue(visit.attachNavigation(entry, lease))
            assertFalse(visit.owns(dynamic, lease)) // attached but not completed
            assertFalse(visit.permits(dynamic, tab.id, lease)) // old command never migrates
            assertTrue(visit.settle(tab, ActionDispatchFact.COMPLETED))
            assertFalse(visit.owns(dynamic.copy(window = destination.copy(windowId = 92)), lease))
            assertFalse(visit.owns(dynamic.copy(window = destination.copy(generation = 5L)), lease))
            assertFalse(visit.owns(dynamic.copy(window = destination.copy(activityClass = "Unrelated")), lease))
            assertFalse(visit.owns(dynamic.copy(window = destination.copy(packageName = "other")), lease))
            assertFalse(visit.owns(dynamic.copy(page = profile.page), lease))
            assertTrue(visit.owns(dynamic, lease))
            val back = (visit.plan(dynamic, lease) { "personal-visit-back-$taskId" }
                as com.freedom.features.shared.personalvisit.PersonalDynamicVisit.Step.Dispatch).action
            assertEquals(destination, back.window)
            assertEquals(com.freedom.features.shared.personalvisit.NearbyActionKind.BACK, back.kind)
            assertFalse(visit.reserve(tab, 102L))
            assertTrue(visit.reserve(back, 102L))
            assertTrue(visit.permits(dynamic, back.id, lease))
            assertFalse(visit.permits(profile, back.id, lease))
            assertTrue(visit.settle(back, ActionDispatchFact.COMPLETED))
            val restored = profile.copy(window = source.copy(generation = 5L))
            assertFalse(visit.owns(restored, lease))
            val returned = com.freedom.core.accessibility.events.SelfNavigationTransition(
                "physical-back", destination.generation, source.activityClass, restored.window.generation,
                source.windowId, 103L, sourceCommandId = back.id, sourceWindowId = destination.windowId)
            // Arrival evidence may be delivered after the terminal callback.
            assertTrue(visit.attachNavigation(returned, lease))
            assertFalse(visit.owns(restored, null))
            assertFalse(visit.owns(restored.copy(page = dynamic.page), lease))
            assertTrue(visit.owns(restored, lease))
            assertEquals(com.freedom.features.shared.personalvisit.PersonalDynamicVisit.Step.Advanced,
                visit.plan(restored, lease) { error("no replay on confirmed intermediate return") })
            val exit = (visit.plan(restored, lease) { "personal-visit-exit-$taskId" }
                as com.freedom.features.shared.personalvisit.PersonalDynamicVisit.Step.Dispatch).action
            assertTrue(exit.profileExitAfterDynamic)
            assertEquals(restored.window, exit.window)
            assertTrue(visit.reserve(exit, 104L))
            val replacement = requireNotNull(ownership.transfer(lease, "OTHER_TASK"))
            assertFalse(visit.permits(restored, exit.id, replacement))
            assertFalse(visit.attachNavigation(returned, replacement))
        }
    }

    @Test
    fun profileReturnReservationNeverConsumesAttemptOrAcceptsOldVisitCallback() {
        val privateCapture = MomoProfileCapture(6000L)
        val greetingCapture = MomoProfileCapture(5000L)
        for (capture in listOf(privateCapture, greetingCapture)) {
            assertTrue(capture.reserveProfileBack("first"))
            assertTrue(capture.profileBackInFlight)
            assertFalse(capture.reserveProfileBack("duplicate"))
            assertFalse(capture.reserveProfileScroll("scroll-while-returning", window, 1000L))
            assertEquals(0, capture.backAttempts)
            assertFalse(capture.finishProfileBack("foreign"))
            assertTrue(capture.finishProfileBack("first"))
            assertFalse(capture.finishProfileBack("first"))
            assertEquals(0, capture.backAttempts)
            assertTrue(capture.reserveProfileBack("retired"))
            capture.resetProfileCapture()
            assertTrue(capture.reserveProfileBack("new-visit"))
            assertFalse(capture.finishProfileBack("retired"))
            assertTrue(capture.isProfileBackCurrent("new-visit"))
            assertTrue(capture.finishProfileBack("new-visit"))
            assertFalse(capture.profileBackInFlight)
        }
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
        val greetingCapture = MomoProfileCapture(5000L)
        for (capture in listOf(privateCapture, greetingCapture)) {
            listOf(MomoAvatarClickTransactionState.AVATAR_PAGE_READING,
                MomoAvatarClickTransactionState.AVATAR_LOCATING,
                MomoAvatarClickTransactionState.AVATAR_IDENTITY_VERIFYING,
                MomoAvatarClickTransactionState.AVATAR_CLICKING).forEach {
                capture.transitionAvatarClickState(it, "source proof fixture", {})
            }
            capture.settleAvatarOutcome(ProfileScrollOutcome.UNKNOWN, {})
            assertEquals(MomoAvatarClickTransactionState.AVATAR_ENTRY_VERIFYING, capture.avatarClickState)
            assertFalse(capture.profileReadCompleted)
            assertFalse(capture.profileScrollAttempted)
        }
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
        val oldKey = MomoReceivedGreetingsIdentityFingerprintPolicy.rowKey(old)
        val unrelated = row("New greeting", "new", "1km", 300)
        val moved = old.copy(rowPath = listOf(9), bounds = ScreenRect(0, 600, 1080, 900))
        val exact = MomoReceivedGreetingsIdentityFingerprintPolicy.resolveProfileReturnRow(listOf(unrelated, moved), oldKey, "Target")
        assertEquals(moved, exact.row)
        assertFalse(exact.requiresIdentityRecheck)
        val changedDistance = moved.copy(distanceText = confirmed("10.24km"))
        val changedMessage = old.copy(greetingText = confirmed("new message"))
        for (changed in listOf(changedDistance, changedMessage)) {
            assertFalse(oldKey == MomoReceivedGreetingsIdentityFingerprintPolicy.rowKey(changed))
            val result = MomoReceivedGreetingsIdentityFingerprintPolicy.resolveProfileReturnRow(listOf(unrelated, changed), oldKey, "Target")
            assertEquals(changed, result.row)
            assertTrue(result.requiresIdentityRecheck)
            assertEquals("NICKNAME_RECHECK_REQUIRED", result.reason)
        }
        assertNull(MomoReceivedGreetingsIdentityFingerprintPolicy.resolveProfileReturnRow(listOf(unrelated), oldKey, "Target").row)
        val duplicate = MomoReceivedGreetingsIdentityFingerprintPolicy.resolveProfileReturnRow(
            listOf(changedDistance, changedMessage), oldKey, "Target"
        )
        assertNull(duplicate.row)
        assertEquals("NICKNAME_AMBIGUOUS", duplicate.reason)
        assertNull(MomoReceivedGreetingsIdentityFingerprintPolicy.resolveProfileReturnRow(
            listOf(changedDistance.copy(displayName = unknown())), oldKey, "Target"
        ).row)
        val verified = MomoIdentityVerificationResult.IDENTITY_VERIFIED
        val retryable = MomoIdentityVerificationResult.IDENTITY_RETRYABLE
        assertEquals(verified, MomoReceivedGreetingsIdentityFingerprintPolicy.classifyRecoveredContact("contact-a", "contact-a", verified))
        assertEquals(MomoIdentityVerificationResult.IDENTITY_CONFLICT,
            MomoReceivedGreetingsIdentityFingerprintPolicy.classifyRecoveredContact("contact-a", "contact-b", verified))
        assertEquals(retryable, MomoReceivedGreetingsIdentityFingerprintPolicy.classifyRecoveredContact("contact-a", null, retryable))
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
    fun repeatedUnsubmittedSwipesRecoverOnTheSameWindowAfterBoundedWait() {
        val gate = MomoProfileDeferredRetryGate(sameWindowProbeDelayMs = 500L)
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
        val gate = MomoProfileDeferredRetryGate(sameWindowProbeDelayMs = 500L)
        fun result(status: GestureExecutionStatus, id: String, at: Long) =
            gate.settle(MomoProfileDeferredRetryGate.classifyResult(status), id, window, at)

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
        val policy = MomoProfileDeferredRetryGate.Companion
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
            MomoReceivedGreetingsIdentityFingerprintPolicy.classifyRecoveredContact(original, otherId, verified))
        state.cancelObservedCapture(anchor.opaqueKey())
        val retired = begin("platform-a")
        state.cancelObservedCapture(anchor.opaqueKey())
        assertNull(state.completePendingInboxIdentityBinding(retired, true, {}, returnedToOriginalChat = true))
        assertFalse(state.hasObservedReturn(anchor.opaqueKey()))
    }

    @Test
    fun profileReadAndResolverResultsDistinguishMissingFromExplicitConflict() {
        val verified = ContactRowIdentity("snapshot", "row", "contact", ContactIdentityConfidence.PLATFORM_ID_VERIFIED)
        val missing = MomoPlatformIdentityReadout(null, MomoPlatformIdentityStatus.MISSING, 0, "missing")
        val conflict = MomoPlatformIdentityReadout(null, MomoPlatformIdentityStatus.AMBIGUOUS, 2, "conflict")
        val unique = MomoPlatformIdentityReadout("sample-id", MomoPlatformIdentityStatus.CONFIRMED, 1, "unique")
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
                this.transitionAvatarClickState(it, "fixture", {})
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
        val gate = MomoProfileDeferredRetryGate(sameWindowProbeDelayMs = 500L)
        assertEquals(ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED,
            gate.settle(MomoProfileDeferredRetryGate.classifyResult(GestureExecutionStatus.DEFERRED), "first", window, 1000L))
        assertFalse(gate.mayAttempt(window, 1499L))
        assertTrue(gate.mayAttempt(window, 1500L))
        assertEquals(ProfileScrollOutcome.COMPLETED,
            gate.settle(MomoProfileDeferredRetryGate.classifyResult(GestureExecutionStatus.COMPLETED), "second", window, 1500L))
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

    // Focused component protection; the existing golden closure and its assertions remain intact.
    @Test
    fun stablePlatformIdsKeepSameNamedUsersSeparateAndDeduplicateAcrossSnapshots() = ContactSeparationFixture().stablePlatformIdsKeepSameNamedUsersSeparateAndDeduplicateAcrossSnapshots()

    @Test
    fun duplicateNamesAreAmbiguousWithinSnapshotButDoNotCreateDurableNameContacts() = ContactSeparationFixture().duplicateNamesAreAmbiguousWithinSnapshotButDoNotCreateDurableNameContacts()

    private class ContactSeparationFixture {
        fun stablePlatformIdsKeepSameNamedUsersSeparateAndDeduplicateAcrossSnapshots() {
            val repository = FakeRepository()
            var id = 0
            val manager = ContactIdentityManager(repository) { "${++id}" }
            val first = manager.resolveSnapshot(
                "snapshot-1",
                listOf(
                    ContactIdentityObservation("张三", true, platformUserId = "momo-101"),
                    ContactIdentityObservation("张三", true, platformUserId = "momo-202")
                ),
                100L
            )
            assertNotEquals(first[0].contactId, first[1].contactId)
            assertEquals(ContactIdentityConfidence.PLATFORM_ID_VERIFIED, first[0].confidence)
            assertEquals(ContactIdentityConfidence.PLATFORM_ID_VERIFIED, first[1].confidence)

            val second = manager.resolveSnapshot(
                "snapshot-2",
                listOf(
                    ContactIdentityObservation("张三", true, platformUserId = "momo-202"),
                    ContactIdentityObservation("张三", true, platformUserId = "momo-101")
                ),
                200L
            )
            assertEquals(first[1].contactId, second[0].contactId)
            assertEquals(first[0].contactId, second[1].contactId)
            assertEquals(2, repository.contacts.size)
        }

        fun duplicateNamesAreAmbiguousWithinSnapshotButDoNotCreateDurableNameContacts() {
            val repository = FakeRepository()
            var id = 0
            val manager = ContactIdentityManager(repository) { "${++id}" }
            val first = manager.resolveSnapshot(
                "snapshot-1", listOf(ContactIdentityObservation("张三", true)), 100L
            ).single()
            assertEquals(ContactIdentityConfidence.DISPLAY_NAME_PROVISIONAL, first.confidence)
            assertNull(first.contactId)

            val duplicates = manager.resolveSnapshot(
                "snapshot-2",
                listOf(ContactIdentityObservation("张三", true), ContactIdentityObservation("张三", true)),
                200L
            )
            assertEquals(2, duplicates.size)
            assertTrue(duplicates.all { it.contactId == null })
            assertTrue(duplicates.all { it.confidence == ContactIdentityConfidence.AMBIGUOUS_DUPLICATE_NAME })
            assertEquals(0, repository.contacts.size)

            val later = manager.resolveSnapshot(
                "snapshot-3", listOf(ContactIdentityObservation("张三", true)), 300L
            ).single()
            assertNull(later.contactId)
            assertEquals(ContactIdentityConfidence.DISPLAY_NAME_PROVISIONAL, later.confidence)
        }

        private class FakeRepository : ConversationRepository {
            val contacts = LinkedHashMap<String, ContactProfile>()
            override fun findContactsByIdentityKeyHash(identityKeyHash: String) =
                contacts.values.filter { it.identityKeyHash == identityKeyHash }

            override fun upsertContact(profile: ContactProfile) {
                contacts[profile.contactId] = profile
            }

            override fun persistMessages(
                contactId: String,
                conversationId: String,
                identityConfidence: String,
                capturedAtMillis: Long,
                messages: List<ConversationMessageInput>
            ) = MessageStoreResult()

            override fun contactsSnapshot() = contacts.values.toList()
            override fun messagesForContact(contactId: String): List<StoredConversationMessage> = emptyList()
        }
    }

    @Test
    fun formalBodyHasPriorityOverTimestampAndNeedsNoOcrTextToBeAChatRow() = MessageRowOwnershipFixture().formalBodyHasPriorityOverTimestampAndNeedsNoOcrTextToBeAChatRow()

    @Test
    fun ocrEnrichesOnlyMatchingAlreadyClassifiedChatRows() = MessageRowOwnershipFixture().ocrEnrichesOnlyMatchingAlreadyClassifiedChatRows()

    private class MessageRowOwnershipFixture {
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

        fun formalBodyHasPriorityOverTimestampAndNeedsNoOcrTextToBeAChatRow() {
            val row = MomoChatRowCandidatePolicy.classifyCollectedRow(4, bounds,
                listOf(root, body, avatar, timestamp), listOf(body), true)
            assertEquals(ChatMessageRowKind.CHAT_MESSAGE, row.kind)
            assertEquals(ChatMessageRowReason.FORMAL_MESSAGE_BODY, row.reason)
            assertEquals(ChatMessageDirection.INCOMING, row.direction)
            assertEquals(DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, row.directionEvidence)
            assertEquals(ChatMessageType.UNKNOWN, row.contentType)
            assertEquals(MessageContentQuality.UNVERIFIED, row.contentQuality)
            assertEquals(4, row.rowIndex)
        }

        fun ocrEnrichesOnlyMatchingAlreadyClassifiedChatRows() {
            val chat = MomoChatRowCandidatePolicy.classifyCollectedRow(4, bounds,
                listOf(root, body, avatar), listOf(body), true)
            val unknown = chat.copy(rowIndex = 5, kind = ChatMessageRowKind.UNKNOWN,
                reason = ChatMessageRowReason.UNRECOGNIZED_STRUCTURE)
            val notice = ChatMessageRowClassification(6, bounds, ChatMessageRowKind.NON_MESSAGE,
                ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP)
            val targets = (4..6).map { ChatMessageOcrTarget(it, bounds, bounds, null, null) }
            val messages = (4..6).map { ChatMessage("m$it", ChatMessageDirection.INCOMING,
                ChatMessageType.EMOJI, null, bounds, DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                MessageContentQuality.AMBIGUOUS, observationRowIndex = it) }
            val updated = MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(chat, unknown, notice),
                messages, targets, emptyMap())
            assertEquals(ChatMessageType.EMOJI, updated[0].contentType)
            assertEquals(MessageContentQuality.AMBIGUOUS, updated[0].contentQuality)
            assertEquals(unknown, updated[1])
            assertEquals(notice, updated[2])
            assertEquals(chat, MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(chat),
                messages.map { it.copy(bounds = ScreenRect(0, 0, 1, 1)) }, targets, emptyMap()).single())
            assertEquals(chat, MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(chat),
                messages, targets.map { it.copy(classificationOnly = true) }, emptyMap()).single())
            assertEquals(MessageContentQuality.FAILED,
                MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(chat), emptyList(), targets,
                    mapOf(4 to MessageContentQuality.FAILED)).single().contentQuality)
            val conflicting = MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(chat),
                messages.map { it.copy(direction = ChatMessageDirection.OUTGOING) }, targets, emptyMap()).single()
            assertEquals(ChatMessageDirection.UNKNOWN, conflicting.direction)
            assertEquals(DirectionEvidence.AMBIGUOUS, conflicting.directionEvidence)
        }
    }
}

class MomoAvatarClickTransactionStateTest {
    @Test
    fun normalAvatarClickTransactionHasExplicitOrderedStates() {
        assertTrue(
            MomoAvatarClickTransactionState.AVATAR_CLICK_PREPARING.canTransitionTo(
                MomoAvatarClickTransactionState.AVATAR_PAGE_READING
            )
        )
        assertTrue(
            MomoAvatarClickTransactionState.AVATAR_PAGE_READING.canTransitionTo(
                MomoAvatarClickTransactionState.AVATAR_LOCATING
            )
        )
        assertTrue(
            MomoAvatarClickTransactionState.AVATAR_LOCATING.canTransitionTo(
                MomoAvatarClickTransactionState.AVATAR_IDENTITY_VERIFYING
            )
        )
        assertTrue(
            MomoAvatarClickTransactionState.AVATAR_IDENTITY_VERIFYING.canTransitionTo(
                MomoAvatarClickTransactionState.AVATAR_CLICKING
            )
        )
        assertTrue(
            MomoAvatarClickTransactionState.AVATAR_CLICKING.canTransitionTo(
                MomoAvatarClickTransactionState.AVATAR_ENTRY_VERIFYING
            )
        )
        assertTrue(
            MomoAvatarClickTransactionState.AVATAR_ENTRY_VERIFYING.canTransitionTo(
                MomoAvatarClickTransactionState.AVATAR_COMPLETED
            )
        )
    }

    @Test
    fun transientFailureCanWaitOrEnterUnknownWithoutBeingCompleted() {
        assertTrue(
            MomoAvatarClickTransactionState.AVATAR_CLICKING.canTransitionTo(
                MomoAvatarClickTransactionState.AVATAR_RETRY_WAITING
            )
        )
        assertTrue(
            MomoAvatarClickTransactionState.AVATAR_ENTRY_VERIFYING.canTransitionTo(
                MomoAvatarClickTransactionState.AVATAR_UNKNOWN_RECOVERY
            )
        )
        assertFalse(
            MomoAvatarClickTransactionState.AVATAR_RETRY_WAITING.canTransitionTo(
                MomoAvatarClickTransactionState.AVATAR_COMPLETED
            )
        )
    }
}

class MomoChatListSessionPolicyTest {
    @Test
    fun firePresenceDoesNotBecomeUnreadWithoutSameRowUnreadEvidence() {
        verifyFirePresenceDoesNotBecomeUnreadWithoutSameRowUnreadEvidence()
    }

    @Test
    fun fireRowWithReliableUnreadBadgeBecomesIndependentFireUnreadState() {
        assertEquals(
            ChatFireStatus.FIRE_UNREAD,
            classifyMomoFireStatus(true, ChatUnreadStatus.UNREAD, 2)
        )
        assertEquals(ChatFireStatus.NONE, classifyMomoFireStatus(false, ChatUnreadStatus.UNREAD, 2))
    }

    @Test
    fun fireFeatureNodeNeverCreatesOrdinaryUnreadEvidenceByItself() {
        val evidence = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/session_fire",
            text = "1",
            contentDescription = "1",
            boundsValid = true,
            intersectsRow = true,
            containedInRow = true,
            visibleToUser = true
        )
        assertEquals(ChatUnreadStatus.UNKNOWN, evidence.status)
    }
    @Test
    fun nodeTextTakesPrecedenceOverContentDescription() {
        val result = MomoChatListSessionPolicy.selectText("Alice", "Alice online")
        assertEquals("Alice", result.value)
        assertEquals(MomoChatListTextSource.NODE_TEXT, result.source)
    }

    @Test
    fun contentDescriptionIsFallbackWhenNodeTextIsBlank() {
        val result = MomoChatListSessionPolicy.selectText("  ", "Preview content")
        assertEquals("Preview content", result.value)
        assertEquals(MomoChatListTextSource.CONTENT_DESCRIPTION, result.source)
    }

    @Test
    fun missingTextIsExplicitlyUnavailable() {
        val result = MomoChatListSessionPolicy.selectText(null, "  ")
        assertNull(result.value)
        assertEquals(MomoChatListTextSource.NONE, result.source)
    }

    @Test
    fun partiallyIntersectingRowIsGeometricallyWithinViewport() {
        val viewport = ScreenRect(0, 156, 720, 1486)
        val row = ScreenRect(0, 1400, 720, 1510)
        assertTrue(MomoChatListSessionPolicy.intersectsViewport(row, viewport))
    }

    @Test
    fun nonIntersectingRowIsNotInViewport() {
        val viewport = ScreenRect(0, 156, 720, 1486)
        val row = ScreenRect(0, 1486, 720, 1600)
        assertFalse(MomoChatListSessionPolicy.intersectsViewport(row, viewport))
    }

    @Test
    fun emptyRowCannotBeCandidateWithoutAvatarOrText() {
        val empty = MomoChatListTextValue(null, MomoChatListTextSource.NONE)
        assertFalse(MomoChatListSessionPolicy.isSessionCandidate(false, empty, empty))
        assertTrue(MomoChatListSessionPolicy.isSessionCandidate(true, empty, empty))
        assertTrue(
            MomoChatListSessionPolicy.isSessionCandidate(
                false,
                MomoChatListTextValue("Name", MomoChatListTextSource.NODE_TEXT),
                empty
            )
        )
    }


    @Test
    fun mainInboxSwipeBandExcludesNestedActiveCarousels() {
        val viewport = ScreenRect(0, 156, 720, 1486)
        val safeBand = MomoChatListSessionPolicy.largestVerticalBandExcluding(
            bounds = viewport,
            excludedBounds = listOf(
                ScreenRect(0, 156, 720, 336),
                ScreenRect(0, 575, 720, 832)
            ),
            minimumWidth = 240,
            minimumHeight = 320
        )

        val resolvedSafeBand = requireNotNull(safeBand)
        assertEquals(ScreenRect(0, 832, 720, 1486), resolvedSafeBand)
        assertTrue(resolvedSafeBand.top >= 832)
        assertFalse(resolvedSafeBand.top < 832 && resolvedSafeBand.bottom > 575)
    }

    @Test
    fun avatarHashDifferenceOnlySignalsPotentialNameCollision() {
        assertFalse(MomoChatListSessionPolicy.isAvatarFingerprintConflictCandidate(null, 8))
        assertFalse(MomoChatListSessionPolicy.isAvatarFingerprintConflictCandidate(8, 8))
        assertTrue(MomoChatListSessionPolicy.isAvatarFingerprintConflictCandidate(9, 8))
        assertFalse(MomoChatListSessionPolicy.isAvatarFingerprintConflictCandidate(9, -1))
        assertFalse(
            MomoChatListSessionPolicy.isAvatarFingerprintConflictCandidate(
                distance = 24, similarityThreshold = 8, platformIdVerified = true
            )
        )
    }

    @Test
    fun nestedCarouselExclusionsThatLeaveNoSafeBandRejectMainListSwipe() {
        assertNull(
            MomoChatListSessionPolicy.largestVerticalBandExcluding(
                bounds = ScreenRect(0, 156, 720, 800),
                excludedBounds = listOf(ScreenRect(0, 156, 720, 800)),
                minimumWidth = 240,
                minimumHeight = 320
            )
        )
    }

    @Test
    fun dynamicActiveCardsAndNoticeHoldersAreRecognizedByExactIds() {
        assertTrue(MomoChatListSessionPolicy.isAuxiliaryRecyclerView("com.immomo.momo:id/active_rv"))
        assertTrue(MomoChatListSessionPolicy.isKnownNonSessionHolder("com.immomo.momo:id/notice_layout_content_root"))
        assertFalse(MomoChatListSessionPolicy.isAuxiliaryRecyclerView("com.immomo.momo:id/recyclerview"))
        assertFalse(MomoChatListSessionPolicy.isKnownNonSessionHolder("com.immomo.momo:id/item_layout"))
    }

    @Test
    fun aiFinderFloatingContainerIsMatchedByExactResourceIdOnly() {
        assertTrue(MomoChatListSessionPolicy.isAiFinderFloatingView("com.immomo.momo:id/mf_view"))
        assertTrue(MomoChatListSessionPolicy.isAiFinderFloatingView("mf_view"))
        assertFalse(MomoChatListSessionPolicy.isAiFinderFloatingView("com.immomo.momo:id/iv_icon"))
        assertFalse(MomoChatListSessionPolicy.isAiFinderFloatingView("com.immomo.momo:id/view_title"))
        assertFalse(MomoChatListSessionPolicy.isAiFinderFloatingView("com.immomo.momo:id/mf_view_extra"))
    }

    @Test
    fun safeRegionAvoidsTheLiveFloatingControlWithoutChangingTheListViewport() {
        val viewport = ScreenRect(0, 200, 720, 1480)
        val floatingControl = ScreenRect(380, 1120, 700, 1380)

        val safe = MomoChatListSessionPolicy.largestSafeSubRect(
            bounds = viewport,
            excludedBounds = floatingControl,
            minimumWidth = 240,
            minimumHeight = 240
        )

        assertTrue(safe != null)
        assertTrue(safe!!.left >= viewport.left && safe.top >= viewport.top)
        assertTrue(safe.right <= viewport.right && safe.bottom <= viewport.bottom)
        assertFalse(
            safe.left < floatingControl.right && safe.right > floatingControl.left &&
                safe.top < floatingControl.bottom && safe.bottom > floatingControl.top
        )
        // The source viewport remains the same object/value used by boundary confirmation.
        assertEquals(ScreenRect(0, 200, 720, 1480), viewport)
    }

    @Test
    fun safeRegionRejectsAnOverlayThatLeavesNoUsableGestureRectangle() {
        val viewport = ScreenRect(0, 0, 300, 300)
        val floatingControl = ScreenRect(100, 0, 300, 300)

        assertNull(
            MomoChatListSessionPolicy.largestSafeSubRect(
                bounds = viewport,
                excludedBounds = floatingControl,
                minimumWidth = 240,
                minimumHeight = 240
            )
        )
    }

    @Test
    fun nonOverlappingFloatingControlDoesNotShrinkTheRequestedRegion() {
        val viewport = ScreenRect(0, 200, 720, 1480)
        val floatingControl = ScreenRect(720, 1120, 900, 1380)

        assertEquals(
            viewport,
            MomoChatListSessionPolicy.largestSafeSubRect(
                bounds = viewport,
                excludedBounds = floatingControl,
                minimumWidth = 240,
                minimumHeight = 240
            )
        )
    }

    @Test
    fun clippedRowPreviewCannotContributeToBoundaryConfirmation() {
        val viewport = ScreenRect(0, 156, 720, 1486)
        val candidate = boundaryCandidate(
            row = ScreenRect(0, 1420, 720, 1486),
            name = ScreenRect(157, 1440, 327, 1480),
            preview = ScreenRect(157, 1501, 570, 1510),
            previewFullyInside = false
        )

        assertFalse(ChatSessionManagementPolicy.isCompleteBoundaryEvidence(candidate, viewport))
    }

    @Test
    fun clippedRowAndNameCannotContributeToBoundaryConfirmation() {
        val viewport = ScreenRect(0, 156, 720, 1486)
        val clippedRow = boundaryCandidate(
            row = ScreenRect(0, 1450, 720, 1510),
            name = ScreenRect(157, 1455, 327, 1470),
            preview = ScreenRect(157, 1475, 570, 1485),
            previewFullyInside = true
        )
        val clippedName = boundaryCandidate(
            row = ScreenRect(0, 1400, 720, 1486),
            name = ScreenRect(157, 1460, 327, 1490),
            preview = ScreenRect(157, 1430, 570, 1450),
            previewFullyInside = true
        )

        assertFalse(ChatSessionManagementPolicy.isCompleteBoundaryEvidence(clippedRow, viewport))
        assertFalse(ChatSessionManagementPolicy.isCompleteBoundaryEvidence(clippedName, viewport))
    }

    @Test
    fun nonVisibleRowsCannotContributeToBoundaryConfirmation() {
        val viewport = ScreenRect(0, 156, 720, 1486)
        val candidate = boundaryCandidate(rowVisible = false)
        assertFalse(ChatSessionManagementPolicy.isCompleteBoundaryEvidence(candidate, viewport))
    }

    @Test
    fun completeSystemRowsCanProveViewportStabilityWithoutBecomingClickEligible() {
        val viewport = ScreenRect(0, 156, 720, 1486)
        val candidate = boundaryCandidate(selectionClass = "SYSTEM_ENTRY")

        assertTrue(ChatSessionManagementPolicy.isCompleteBoundaryEvidence(candidate, viewport))
        assertFalse(PrivateMessageSessionSelectionPolicy.isEligible(candidate))
    }

    private fun boundaryCandidate(
        row: ScreenRect = ScreenRect(0, 400, 720, 540),
        name: ScreenRect = ScreenRect(157, 420, 300, 455),
        preview: ScreenRect = ScreenRect(157, 460, 600, 500),
        previewFullyInside: Boolean = true,
        selectionClass: String = "PRIVATE_CHAT",
        rowVisible: Boolean = true,
        nameText: String = "Contact",
        unreadStatus: ChatUnreadStatus = ChatUnreadStatus.UNKNOWN,
        unreadCount: Int? = null,
        statusNewNodePresent: Boolean = false,
        statusNewNodeObservationCount: Int = 0
    ) = ChatListCandidateSnapshot(
        rowIndex = 0,
        rowTarget = NodeTarget(WindowRef("com.immomo.momo", "MainActivity", 1), NodePath(listOf(1))),
        rowBounds = row,
        rowVisibleToUser = rowVisible,
        intersectsViewport = true,
        fullyInsideViewport = row.top >= 156 && row.bottom <= 1486,
        rowBoundsValid = row.right > row.left && row.bottom > row.top,
        avatarBounds = null,
        avatarPath = null,
        nameText = nameText,
        nameSource = ChatNodeTextSource.NODE_TEXT,
        nameNodePath = NodePath(listOf(1, 0)),
        nameBounds = name,
        nameNodeVisibleToUser = true,
        nameBoundsIntersectViewport = true,
        nameBoundsFullyInsideViewport = name.top >= 156 && name.bottom <= 1486,
        nameBoundsValid = name.right > name.left && name.bottom > name.top,
        previewText = "Preview",
        previewSource = ChatNodeTextSource.NODE_TEXT,
        previewNodePath = NodePath(listOf(1, 1)),
        previewBounds = preview,
        previewNodeVisibleToUser = true,
        previewBoundsIntersectViewport = true,
        previewBoundsFullyInsideViewport = previewFullyInside,
        previewBoundsValid = preview.right > preview.left && preview.bottom > preview.top,
        timestampText = null,
        timestampSource = ChatNodeTextSource.NONE,
        timestampNodePath = null,
        timestampBounds = null,
        timestampNodeVisibleToUser = false,
        selectionClass = selectionClass,
        unreadStatus = unreadStatus,
        unreadCount = unreadCount,
        statusNewNodePresent = statusNewNodePresent,
        statusNewNodeObservationCount = statusNewNodeObservationCount
    )

    @Test
    fun candidateToStringAndStructuralKeyDoNotExposeRawSessionText() {
        val window = WindowRef("com.immomo.momo", "MainActivity", 4)
        val candidate = ChatListCandidateSnapshot(
            rowIndex = 2,
            rowTarget = NodeTarget(window, NodePath(listOf(0, 2)), expectedClassName = "LinearLayout"),
            rowBounds = ScreenRect(0, 400, 720, 540),
            rowVisibleToUser = false,
            intersectsViewport = true,
            fullyInsideViewport = true,
            rowBoundsValid = true,
            avatarBounds = ScreenRect(20, 420, 100, 500),
            avatarPath = NodePath(listOf(0, 2, 0)),
            nameText = "Private Contact Name",
            nameSource = ChatNodeTextSource.NODE_TEXT,
            nameNodePath = NodePath(listOf(0, 2, 1, 0)),
            nameBounds = ScreenRect(120, 420, 300, 455),
            nameNodeVisibleToUser = false,
            nameBoundsIntersectViewport = true,
            nameBoundsFullyInsideViewport = true,
            nameBoundsValid = true,
            previewText = "Private message preview",
            previewSource = ChatNodeTextSource.CONTENT_DESCRIPTION,
            previewNodePath = NodePath(listOf(0, 2, 1, 1)),
            previewBounds = ScreenRect(120, 460, 600, 500),
            previewNodeVisibleToUser = false,
            previewBoundsIntersectViewport = true,
            previewBoundsFullyInsideViewport = true,
            previewBoundsValid = true,
            timestampText = "10:30",
            timestampSource = ChatNodeTextSource.NODE_TEXT,
            timestampNodePath = null,
            timestampBounds = null,
            timestampNodeVisibleToUser = false
        )

        assertFalse(candidate.toString().contains("Private Contact Name"))
        assertFalse(candidate.toString().contains("Private message preview"))
        assertFalse(candidate.structuralKey().contains("Private Contact Name"))
        assertFalse(candidate.structuralKey().contains("Private message preview"))
        assertTrue(candidate.hasReadableName)
        assertTrue(candidate.hasReadablePreview)
    }
    @Test
    fun invisiblePlatformFlagDoesNotEraseGeometryEvidence() {
        // Some real-device nodes expose isVisibleToUser=false while their bounds still
        // intersect the live RecyclerView. Preserve both signals instead of hard-filtering.
        val row = ScreenRect(0, 475, 720, 585)
        val viewport = ScreenRect(0, 156, 720, 1486)
        val platformVisibleToUser = false

        assertFalse(platformVisibleToUser)
        assertTrue(MomoChatListSessionPolicy.intersectsViewport(row, viewport))
    }

    @Test
    fun missingStatusNewNodeIsRecordedAsAbsenceAndDoesNotImplyRead() {
        val candidate = createCandidate("Contact", "Preview")
        assertFalse(candidate.statusNewNodePresent)
        assertEquals(0, candidate.statusNewNodeObservationCount)
        assertEquals(ChatUnreadStatus.UNKNOWN, candidate.unreadStatus)
    }

    @Test
    fun statusNewNodePresenceParticipatesInStructuralKey() {
        val absent = createCandidate("Contact", "Preview")
        val present = createCandidate("Contact", "Preview", statusNewNodePresent = true)
        assertFalse(absent.structuralKey() == present.structuralKey())
    }


    @Test
    fun relativeMinuteTimestampObservedInMomoInboxIsAccepted() {
        val chat = MomoChatListSessionPolicy.classifyRow(
            "喵喵喵", "75.13km·？", "13分钟前", timestampBoundsValid = true,
            timestampBoundsWithinRow = true
        )
        assertEquals(MomoChatListRowClassification.PRIVATE_CHAT, chat.selectionClass)
        assertEquals("CHAT_ROW_MINIMUM_STRUCTURE_MATCHED", chat.reason)
        assertTrue(chat.selectable)
    }

    @Test
    fun confirmedFireFeatureRowMayOmitOrdinaryTimestamp() {
        val fireRow = MomoChatListSessionPolicy.classifyRow(
            "信天翁", "火花快消失了，快来聊天点亮", null,
            timestampBoundsValid = false,
            timestampBoundsWithinRow = false,
            fireFeatureConfirmed = true
        )
        val ordinaryRow = MomoChatListSessionPolicy.classifyRow(
            "普通联系人", "你好", null,
            timestampBoundsValid = false,
            timestampBoundsWithinRow = false,
            fireFeatureConfirmed = false
        )

        assertEquals(MomoChatListRowClassification.PRIVATE_CHAT, fireRow.selectionClass)
        assertEquals("FIRE_FEATURE_ROW_TIMESTAMP_OPTIONAL", fireRow.reason)
        assertEquals(MomoChatListRowClassification.UNCLASSIFIED, ordinaryRow.selectionClass)
    }

    @Test
    fun relativeTimestampStillRequiresValidGeometryInsideItsRow() {
        val outside = MomoChatListSessionPolicy.classifyRow(
            "喵喵喵", "75.13km·？", "13分钟前", timestampBoundsValid = true,
            timestampBoundsWithinRow = false
        )
        val invalid = MomoChatListSessionPolicy.classifyRow(
            "喵喵喵", "75.13km·？", "13分钟前", timestampBoundsValid = false,
            timestampBoundsWithinRow = false
        )
        assertEquals(MomoChatListRowClassification.UNCLASSIFIED, outside.selectionClass)
        assertEquals("TIMESTAMP_BOUNDS_OUTSIDE_ROW", outside.reason)
        assertEquals(MomoChatListRowClassification.UNCLASSIFIED, invalid.selectionClass)
    }

    @Test
    fun statusPointDiagnosticsDoNotChangeUnreadState() {
        val plain = createCandidate("Contact", "Preview")
        val withPoint = createCandidate("Contact", "Preview").let {
            ChatListCandidateSnapshot(
                rowIndex = it.rowIndex, rowTarget = it.rowTarget, rowBounds = it.rowBounds,
                rowVisibleToUser = it.rowVisibleToUser, intersectsViewport = it.intersectsViewport,
                fullyInsideViewport = it.fullyInsideViewport, rowBoundsValid = it.rowBoundsValid,
                avatarBounds = it.avatarBounds, avatarPath = it.avatarPath,
                nameText = it.nameText, nameSource = it.nameSource, nameNodePath = it.nameNodePath,
                nameBounds = it.nameBounds, nameNodeVisibleToUser = it.nameNodeVisibleToUser,
                nameBoundsIntersectViewport = it.nameBoundsIntersectViewport,
                nameBoundsFullyInsideViewport = it.nameBoundsFullyInsideViewport,
                nameBoundsValid = it.nameBoundsValid, previewText = it.previewText,
                previewSource = it.previewSource, previewNodePath = it.previewNodePath,
                previewBounds = it.previewBounds, previewNodeVisibleToUser = it.previewNodeVisibleToUser,
                previewBoundsIntersectViewport = it.previewBoundsIntersectViewport,
                previewBoundsFullyInsideViewport = it.previewBoundsFullyInsideViewport,
                previewBoundsValid = it.previewBoundsValid, timestampText = it.timestampText,
                timestampSource = it.timestampSource, timestampNodePath = it.timestampNodePath,
                timestampBounds = it.timestampBounds, timestampNodeVisibleToUser = it.timestampNodeVisibleToUser,
                unreadStatus = ChatUnreadStatus.UNKNOWN, statusPointNodeObservationCount = 1,
                statusPointVisibleNodeCount = 0, statusPointValidBoundsNodeCount = 1,
                statusPointContainedInRowNodeCount = 1
            )
        }
        assertEquals(ChatUnreadStatus.UNKNOWN, plain.unreadStatus)
        assertEquals(ChatUnreadStatus.UNKNOWN, withPoint.unreadStatus)
        assertFalse(plain.structuralKey() == withPoint.structuralKey())
    }

    @Test
    fun candidateStructuralKeyChangesWhenNodeTextChangesWithoutExposingText() {
        val first = createCandidate("Contact A", "Preview A")
        val second = createCandidate("Contact B", "Preview B")

        assertFalse(first.structuralKey() == second.structuralKey())
        assertFalse(first.structuralKey().contains("Contact A"))
        assertFalse(second.structuralKey().contains("Preview B"))
    }


    @Test
    fun invertedBoundsAreRejectedInsteadOfCountedAsVisible() {
        val viewport = ScreenRect(0, 156, 720, 1486)
        val inverted = ScreenRect(157, 1508, 670, 1486)
        assertFalse(MomoChatListSessionPolicy.hasValidBounds(inverted))
        assertFalse(MomoChatListSessionPolicy.intersectsViewport(inverted, viewport))
        assertFalse(MomoChatListSessionPolicy.fullyInsideViewport(inverted, viewport))
    }

    @Test
    fun partialIntersectionIsNotFullViewportContainment() {
        val viewport = ScreenRect(0, 156, 720, 1486)
        val partial = ScreenRect(0, 1440, 720, 1510)
        assertTrue(MomoChatListSessionPolicy.intersectsViewport(partial, viewport))
        assertFalse(MomoChatListSessionPolicy.fullyInsideViewport(partial, viewport))
    }

    @Test
    fun fullyContainedBoundsAreDistinguishedFromIntersection() {
        val viewport = ScreenRect(0, 156, 720, 1486)
        val contained = ScreenRect(20, 200, 700, 1400)
        assertTrue(MomoChatListSessionPolicy.intersectsViewport(contained, viewport))
        assertTrue(MomoChatListSessionPolicy.fullyInsideViewport(contained, viewport))
    }


    @Test
    fun momoStatusNewInvalidOrCrossRowGeometryNeverProducesReadOrUnread() {
        verifyMomoStatusNewInvalidOrCrossRowGeometryNeverProducesReadOrUnread()
    }

    private fun createCandidate(
        name: String,
        preview: String,
        statusNewNodePresent: Boolean = false
    ) = ChatListCandidateSnapshot(
        rowIndex = 1,
        rowTarget = NodeTarget(
            WindowRef("com.immomo.momo", "MainActivity", 1),
            NodePath(listOf(0, 1)),
            expectedClassName = "LinearLayout"
        ),
        rowBounds = ScreenRect(0, 400, 720, 540),
        rowVisibleToUser = false,
        intersectsViewport = true,
        fullyInsideViewport = true,
        rowBoundsValid = true,
        avatarBounds = null,
        avatarPath = null,
        nameText = name,
        nameSource = ChatNodeTextSource.NODE_TEXT,
        nameNodePath = NodePath(listOf(0, 1, 0)),
        nameBounds = ScreenRect(120, 420, 280, 455),
        nameNodeVisibleToUser = false,
        nameBoundsIntersectViewport = true,
        nameBoundsFullyInsideViewport = true,
        nameBoundsValid = true,
        previewText = preview,
        previewSource = ChatNodeTextSource.NODE_TEXT,
        previewNodePath = NodePath(listOf(0, 1, 1)),
        previewBounds = ScreenRect(120, 460, 600, 500),
        previewNodeVisibleToUser = false,
        previewBoundsIntersectViewport = true,
        previewBoundsFullyInsideViewport = true,
        previewBoundsValid = true,
        timestampText = null,
        timestampSource = ChatNodeTextSource.NONE,
        timestampNodePath = null,
        timestampBounds = null,
        timestampNodeVisibleToUser = false,
        statusNewNodePresent = statusNewNodePresent,
        statusNewNodeObservationCount = if (statusNewNodePresent) 1 else 0
    )

    @Test
    fun chatPageStableKeyTracksRowsWithoutEmbeddingRawNamesOrPreviews() {
        val candidate = createCandidate("Sensitive Name", "Sensitive Preview")
        val snapshot = ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = 380,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 156, 720, 1486),
            chatListCandidates = listOf(candidate)
        )

        val stableKey = snapshot.stableKey()
        assertFalse(stableKey.contains("Sensitive Name"))
        assertFalse(stableKey.contains("Sensitive Preview"))
        assertTrue(stableKey.contains("NODE_TEXT"))
        assertNotEquals(
            "A changed row must produce a new observation key without exposing its text",
            stableKey,
            snapshot.copy(
                chatListCandidates = listOf(createCandidate("Another Name", "Another Preview"))
            ).stableKey()
        )
    }

    @Test
    fun knownSubscriptionAndGreetingEntriesAreNotPrivateChatTargets() {
        val subscription = MomoChatListSessionPolicy.classifyRow(
            "订阅内容", "动态预览内容", "10:35", timestampBoundsValid = true
        )
        val greetings = MomoChatListSessionPolicy.classifyRow(
            "收到的招呼", "有未读招呼", null, timestampBoundsValid = false
        )
        assertEquals(MomoChatListRowClassification.SYSTEM_ENTRY, subscription.selectionClass)
        assertEquals("KNOWN_SYSTEM_ENTRY_NAME", subscription.reason)
        assertEquals(MomoChatListRowClassification.SYSTEM_ENTRY, greetings.selectionClass)
        assertFalse(subscription.selectable)
        assertFalse(greetings.selectable)
    }

    @Test
    fun privateChatRequiresReadableNamePreviewAndValidTimestampEvidence() {
        val chat = MomoChatListSessionPolicy.classifyRow(
            "半颗糖", "2.82km·在想什么啊", "昨天 21:33", timestampBoundsValid = true
        )
        val uncertain = MomoChatListSessionPolicy.classifyRow(
            "收到的招呼2", "有新消息", null, timestampBoundsValid = false
        )
        assertEquals(MomoChatListRowClassification.PRIVATE_CHAT, chat.selectionClass)
        assertTrue(chat.selectable)
        assertEquals(MomoChatListRowClassification.UNCLASSIFIED, uncertain.selectionClass)
        assertFalse(uncertain.selectable)
    }


    @Test
    fun achievementNotificationPreviewIsNotClassifiedAsPrivateChat() {
        val achievement = MomoChatListSessionPolicy.classifyRow(
            "陌陌", "新成就：第一条招呼", "03:52", timestampBoundsValid = true
        )
        assertEquals(MomoChatListRowClassification.SYSTEM_ENTRY, achievement.selectionClass)
        assertEquals("KNOWN_SYSTEM_NOTIFICATION_PREVIEW", achievement.reason)
        assertFalse(achievement.selectable)
    }


    @Test
    fun readsExplicitUnreadCountFromAccessibilityLabel() {
        val evidence = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/tv_new_message_hint",
            text = null,
            contentDescription = "3条未读消息",
            boundsValid = true,
            intersectsRow = true
        )
        assertEquals(ChatUnreadStatus.UNREAD, evidence.status)
        assertEquals(3, evidence.count)
        assertEquals(ChatUnreadEvidenceSource.ACCESSIBILITY_LABEL, evidence.source)
    }

    @Test
    fun greetingEntryUnreadSummaryIsRecognizedAndPlusCountsRemainInexact() {
        val greetingSummary = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_content",
            text = "有未读招呼",
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true,
            isKnownContentField = false
        )
        val cappedCount = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/tv_unread_count",
            text = "99+",
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true
        )
        assertEquals(ChatUnreadStatus.UNREAD, greetingSummary.status)
        assertEquals(ChatUnreadStatus.UNREAD, cappedCount.status)
        assertNull(cappedCount.count)
    }

    @Test
    fun semanticBadgeSupportsUnreadDotAndExactNumericCount() {
        val dot = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/iv_unread_badge",
            text = null,
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true
        )
        assertEquals(ChatUnreadStatus.UNREAD, dot.status)
        assertNull(dot.count)
        assertEquals(ChatUnreadEvidenceSource.SEMANTIC_VIEW_ID, dot.source)

        val count = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/tv_unread_count",
            text = "7",
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true
        )
        assertEquals(ChatUnreadStatus.UNREAD, count.status)
        assertEquals(7, count.count)
    }

    @Test
    fun zeroCountAndExplicitNoUnreadAreRead() {
        val zero = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/tv_unread_count",
            text = "0",
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true
        )
        val label = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "",
            text = null,
            contentDescription = "没有未读消息",
            boundsValid = true,
            intersectsRow = true
        )
        assertEquals(ChatUnreadStatus.READ, zero.status)
        assertEquals(ChatUnreadStatus.READ, label.status)
    }

    @Test
    fun unavailableBadgeEvidenceRemainsUnknownAndDoesNotTreatPreviewAsUnread() {
        val noMarker = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_container",
            text = null,
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true
        )
        val preview = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_content",
            text = "我还没看这条消息",
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true,
            isKnownContentField = true
        )
        assertEquals(ChatUnreadStatus.UNKNOWN, noMarker.status)
        assertEquals(ChatUnreadStatus.UNKNOWN, preview.status)
        assertEquals(ChatUnreadEvidenceSource.NONE, noMarker.source)
    }

    @Test
    fun invalidOrOffRowBadgeGeometryIsIgnored() {
        verifyInvalidOrOffRowBadgeGeometryIsIgnored()
    }

    @Test
    fun contradictoryUnreadEvidenceBecomesUnknown() {
        verifyContradictoryUnreadEvidenceBecomesUnknown()
    }

    @Test
    fun ordinaryPreviewWithGenericBrandNameIsNotAutomaticallyExcluded() {
        val ordinary = MomoChatListSessionPolicy.classifyRow(
            "陌陌", "你好，在吗？", "03:52", timestampBoundsValid = true
        )
        assertEquals(MomoChatListRowClassification.PRIVATE_CHAT, ordinary.selectionClass)
        assertTrue(ordinary.selectable)
    }


    @Test
    fun momoStatusNewBadgeParsesPositiveCountsAndCappedCount() {
        listOf("1" to 1, "2" to 2).forEach { (value, expectedCount) ->
            val evidence = MomoChatListSessionPolicy.inspectUnreadEvidence(
                viewId = "com.immomo.momo:id/chatlist_item_tv_status_new",
                text = value,
                contentDescription = null,
                boundsValid = true,
                intersectsRow = true,
                containedInRow = true
            )
            assertEquals(ChatUnreadStatus.UNREAD, evidence.status)
            assertEquals(expectedCount, evidence.count)
            assertEquals(ChatUnreadEvidenceSource.SEMANTIC_VIEW_ID, evidence.source)
        }

        val capped = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_status_new",
            text = "99+",
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true,
            containedInRow = true
        )
        assertEquals(ChatUnreadStatus.UNREAD, capped.status)
        assertNull(capped.count)
    }

    @Test
    fun momoStatusNewBadgeZeroAndEmptyTextAreReadButUnknownValueRemainsUnknown() {
        val zero = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_status_new",
            text = "0",
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true,
            containedInRow = true
        )
        val empty = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_status_new",
            text = "",
            contentDescription = "43分钟前",
            boundsValid = true,
            intersectsRow = true,
            containedInRow = true,
            visibleToUser = true
        )
        val twoUnread = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_status_new",
            text = "2",
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true,
            containedInRow = true
        )
        val unexpected = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_status_new",
            text = "new",
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true,
            containedInRow = true
        )
        val hiddenEmpty = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_status_new",
            text = "",
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true,
            containedInRow = true,
            visibleToUser = false
        )
        val invalidEmpty = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_status_new",
            text = "",
            contentDescription = null,
            boundsValid = false,
            intersectsRow = false,
            containedInRow = false,
            visibleToUser = false
        )
        assertEquals(ChatUnreadStatus.READ, zero.status)
        assertEquals(ChatUnreadStatus.READ, empty.status)
        assertEquals(ChatUnreadStatus.UNREAD, twoUnread.status)
        assertEquals(2, twoUnread.count)
        assertEquals(ChatUnreadStatus.UNKNOWN, unexpected.status)
        assertEquals(ChatUnreadStatus.UNKNOWN, hiddenEmpty.status)
        assertEquals(ChatUnreadStatus.UNKNOWN, invalidEmpty.status)
        assertEquals(MomoStatusNewDisposition.UNKNOWN_NOT_VISIBLE, hiddenEmpty.statusNewDisposition)
        assertEquals(MomoStatusNewDisposition.UNKNOWN_INVALID_BOUNDS, invalidEmpty.statusNewDisposition)
        assertEquals(MomoStatusNewDisposition.READ, zero.statusNewDisposition)
        assertEquals(MomoStatusNewDisposition.READ_EMPTY_VALUE, empty.statusNewDisposition)
        assertEquals(ChatUnreadEvidenceSource.STATUS_BADGE_EMPTY, empty.source)
        assertEquals(MomoStatusNewDisposition.UNKNOWN_NON_NUMERIC_VALUE, unexpected.statusNewDisposition)
    }

    @Test
    fun ordinaryPreviewTextCannotBecomeUnreadEvidenceButGreetingSummaryCan() {
        val ordinaryPreview = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_content",
            text = "你有未读消息吗？",
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true,
            isKnownContentField = true,
            containedInRow = true,
            visibleToUser = true
        )
        val greetingSummary = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_content",
            text = "有1个新招呼",
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true,
            isKnownContentField = false,
            containedInRow = true,
            visibleToUser = true
        )
        assertEquals(ChatUnreadStatus.UNKNOWN, ordinaryPreview.status)
        assertEquals(ChatUnreadStatus.UNREAD, greetingSummary.status)
        assertEquals(1, greetingSummary.count)
    }

    @Test
    fun hiddenSemanticUnreadNodeCannotMarkAChatUnread() {
        val hiddenBadge = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/unread_badge",
            text = "1",
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true,
            containedInRow = true,
            visibleToUser = false
        )
        assertEquals(ChatUnreadStatus.UNKNOWN, hiddenBadge.status)
    }

    @Test
    fun ordinaryPrivateChatPreviewIsNotAnIndependentUnreadMarker() {
        assertFalse(
            MomoChatListSessionPolicy.isOtherUnreadMarker(
                MomoChatListRowClassification.PRIVATE_CHAT,
                "com.immomo.momo:id/chatlist_item_tv_content"
            )
        )
        assertTrue(
            MomoChatListSessionPolicy.isOtherUnreadMarker(
                MomoChatListRowClassification.SYSTEM_ENTRY,
                "com.immomo.momo:id/chatlist_item_tv_content"
            )
        )
        assertFalse(
            MomoChatListSessionPolicy.isOtherUnreadMarker(
                MomoChatListRowClassification.PRIVATE_CHAT,
                "com.immomo.momo:id/chatlist_item_tv_status_new"
            )
        )
    }


    @Test
    fun fireFeatureIconIsNotUnreadEvidenceOrAnotherUnreadMarker() {
        val fireIcon = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/session_fire",
            text = null,
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true,
            containedInRow = true,
            visibleToUser = true
        )

        assertEquals(ChatUnreadStatus.UNKNOWN, fireIcon.status)
        assertEquals(ChatUnreadEvidenceSource.NONE, fireIcon.source)
        assertFalse(
            MomoChatListSessionPolicy.isOtherUnreadMarker(
                MomoChatListRowClassification.PRIVATE_CHAT,
                "com.immomo.momo:id/session_fire"
            )
        )
    }

    @Test
    fun absentStatusNewMeansReadOnlyOnlyForFullyVisibleCompletePrivateRow() {
        val complete = mapOf(
            "rowVisibleToUser" to true,
            "rowFullyInsideViewport" to true,
            "nameFullyVisible" to true,
            "previewFullyVisible" to true,
            "timestampFullyVisible" to true
        )
        assertTrue(
            MomoChatListSessionPolicy.missingStatusNewMeansRead(
                selectionClass = MomoChatListRowClassification.PRIVATE_CHAT,
                statusNewNodeCount = 0,
                scanTruncated = false,
                otherUnreadMarkerObserved = false,
                rowVisibleToUser = complete.getValue("rowVisibleToUser"),
                rowFullyInsideViewport = complete.getValue("rowFullyInsideViewport"),
                nameFullyVisible = complete.getValue("nameFullyVisible"),
                previewFullyVisible = complete.getValue("previewFullyVisible"),
                timestampFullyVisible = complete.getValue("timestampFullyVisible")
            )
        )
        assertFalse(
            MomoChatListSessionPolicy.missingStatusNewMeansRead(
                selectionClass = MomoChatListRowClassification.PRIVATE_CHAT,
                statusNewNodeCount = 0,
                scanTruncated = false,
                otherUnreadMarkerObserved = false,
                rowVisibleToUser = true,
                rowFullyInsideViewport = false,
                nameFullyVisible = true,
                previewFullyVisible = true,
                timestampFullyVisible = true
            )
        )
        assertFalse(
            MomoChatListSessionPolicy.missingStatusNewMeansRead(
                selectionClass = MomoChatListRowClassification.PRIVATE_CHAT,
                statusNewNodeCount = 0,
                scanTruncated = false,
                otherUnreadMarkerObserved = false,
                rowVisibleToUser = true,
                rowFullyInsideViewport = true,
                nameFullyVisible = true,
                previewFullyVisible = false,
                timestampFullyVisible = true
            )
        )
        assertFalse(
            MomoChatListSessionPolicy.missingStatusNewMeansRead(
                selectionClass = MomoChatListRowClassification.PRIVATE_CHAT,
                statusNewNodeCount = 0,
                scanTruncated = false,
                otherUnreadMarkerObserved = false,
                rowVisibleToUser = true,
                rowFullyInsideViewport = true,
                nameFullyVisible = true,
                previewFullyVisible = true,
                timestampFullyVisible = false
            )
        )
        assertFalse(
            MomoChatListSessionPolicy.missingStatusNewMeansRead(
                selectionClass = MomoChatListRowClassification.PRIVATE_CHAT,
                statusNewNodeCount = 0,
                scanTruncated = true,
                otherUnreadMarkerObserved = false,
                rowVisibleToUser = true,
                rowFullyInsideViewport = true,
                nameFullyVisible = true,
                previewFullyVisible = true,
                timestampFullyVisible = true
            )
        )
        assertFalse(
            MomoChatListSessionPolicy.missingStatusNewMeansRead(
                selectionClass = MomoChatListRowClassification.SYSTEM_ENTRY,
                statusNewNodeCount = 0,
                scanTruncated = false,
                otherUnreadMarkerObserved = false,
                rowVisibleToUser = true,
                rowFullyInsideViewport = true,
                nameFullyVisible = true,
                previewFullyVisible = true,
                timestampFullyVisible = true
            )
        )
    }

    @Test
    fun fullyVisibleFireFeatureCanCompleteRowWithoutOrdinaryTimestamp() {
        assertTrue(
            MomoChatListSessionPolicy.missingStatusNewMeansRead(
                selectionClass = MomoChatListRowClassification.PRIVATE_CHAT,
                statusNewNodeCount = 0,
                scanTruncated = false,
                otherUnreadMarkerObserved = false,
                rowVisibleToUser = true,
                rowFullyInsideViewport = true,
                nameFullyVisible = true,
                previewFullyVisible = true,
                timestampFullyVisible = false,
                fireFeatureFullyVisible = true
            )
        )
        assertFalse(
            MomoChatListSessionPolicy.missingStatusNewMeansRead(
                selectionClass = MomoChatListRowClassification.PRIVATE_CHAT,
                statusNewNodeCount = 0,
                scanTruncated = false,
                otherUnreadMarkerObserved = false,
                rowVisibleToUser = true,
                rowFullyInsideViewport = true,
                nameFullyVisible = true,
                previewFullyVisible = true,
                timestampFullyVisible = false,
                fireFeatureFullyVisible = false
            )
        )
    }

    @Test
    fun systemStatusPointOnlyMarksTheVerifiedSubscriptionEntryAndNeverPrivateChats() {
        val confirmed = MomoChatListSessionPolicy.isConfirmedSubscriptionEntryStatusPointUnread(
            selectionClass = MomoChatListRowClassification.SYSTEM_ENTRY,
            normalizedRowName = "订阅内容",
            rowFullyVisible = true,
            statusPointNodeCount = 1,
            statusPointBoundsValid = true,
            statusPointContainedInVisibleContainer = true,
            statusPointContainerVisible = true
        )
        val privateRow = MomoChatListSessionPolicy.isConfirmedSubscriptionEntryStatusPointUnread(
            selectionClass = MomoChatListRowClassification.PRIVATE_CHAT,
            normalizedRowName = "订阅内容",
            rowFullyVisible = true,
            statusPointNodeCount = 1,
            statusPointBoundsValid = true,
            statusPointContainedInVisibleContainer = true,
            statusPointContainerVisible = true
        )
        val hiddenHolder = MomoChatListSessionPolicy.isConfirmedSubscriptionEntryStatusPointUnread(
            selectionClass = MomoChatListRowClassification.SYSTEM_ENTRY,
            normalizedRowName = "订阅内容",
            rowFullyVisible = true,
            statusPointNodeCount = 1,
            statusPointBoundsValid = true,
            statusPointContainedInVisibleContainer = true,
            statusPointContainerVisible = false
        )
        assertTrue(confirmed)
        assertFalse(privateRow)
        assertFalse(hiddenHolder)
        val pointOutsideVisibleParent = MomoChatListSessionPolicy.isConfirmedSubscriptionEntryStatusPointUnread(
            selectionClass = MomoChatListRowClassification.SYSTEM_ENTRY,
            normalizedRowName = "订阅内容",
            rowFullyVisible = true,
            statusPointNodeCount = 1,
            statusPointBoundsValid = true,
            statusPointContainedInVisibleContainer = false,
            statusPointContainerVisible = true
        )
        assertFalse(pointOutsideVisibleParent)
    }

    @Test
    fun hiddenOrCrossRowUnreadTextCannotMarkTheCurrentRowUnread() {
        val hiddenText = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/unknown_child",
            text = "有1条未读消息",
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true,
            containedInRow = true,
            visibleToUser = false
        )
        val crossRowBadge = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/unread_badge",
            text = "1",
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true,
            containedInRow = false,
            visibleToUser = true
        )
        assertEquals(ChatUnreadStatus.UNKNOWN, hiddenText.status)
        assertEquals(ChatUnreadStatus.UNKNOWN, crossRowBadge.status)
    }

    @Test
    fun receivedGreetingsPreviewSummaryWithCountIsRecognizedOnlyByExplicitGreetingPath() {
        val summary = "有1个新招呼"
        val greetingEvidence = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_content",
            text = summary,
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true,
            isKnownContentField = false,
            containedInRow = true,
            visibleToUser = true
        )
        val ordinaryPreview = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_content",
            text = summary,
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true,
            isKnownContentField = true,
            containedInRow = true,
            visibleToUser = true
        )

        assertEquals(ChatUnreadStatus.UNREAD, greetingEvidence.status)
        assertEquals(1, greetingEvidence.count)
        assertEquals(ChatUnreadStatus.UNKNOWN, ordinaryPreview.status)
    }

    @Test
    fun momoStatusNewPrefersNodeTextCountOverNonNumericContentDescription() {
        val evidence = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_status_new",
            text = "1",
            contentDescription = "43分钟前",
            boundsValid = true,
            intersectsRow = true,
            containedInRow = true
        )

        assertEquals(ChatUnreadStatus.UNREAD, evidence.status)
        assertEquals(1, evidence.count)
        assertEquals(MomoStatusNewDisposition.UNREAD, evidence.statusNewDisposition)
    }


    @Test
    fun momoStatusNewNodeTextWinsOverContradictoryContentDescription() {
        val unread = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_status_new",
            text = "1",
            contentDescription = "已读",
            boundsValid = true,
            intersectsRow = true,
            containedInRow = true
        )
        val read = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_status_new",
            text = "0",
            contentDescription = "未读",
            boundsValid = true,
            intersectsRow = true,
            containedInRow = true
        )

        assertEquals(ChatUnreadStatus.UNREAD, unread.status)
        assertEquals(ChatUnreadStatus.READ, read.status)
    }

    @Test
    fun momoStatusNewTimeLikeTextRemainsUnknownRatherThanUnread() {
        listOf("43分钟前", "17:31", "在线", "new").forEach { value ->
            val evidence = MomoChatListSessionPolicy.inspectUnreadEvidence(
                viewId = "com.immomo.momo:id/chatlist_item_tv_status_new",
                text = value,
                contentDescription = null,
                boundsValid = true,
                intersectsRow = true,
                containedInRow = true
            )
            assertEquals(ChatUnreadStatus.UNKNOWN, evidence.status)
            assertEquals(MomoStatusNewDisposition.UNKNOWN_NON_NUMERIC_VALUE, evidence.statusNewDisposition)
        }
    }

    @Test
    fun momoStatusNewBadgeMustBeFullyContainedByItsOwningRow() {
        val crossingRow = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_status_new",
            text = "1",
            contentDescription = null,
            boundsValid = true,
            intersectsRow = true,
            containedInRow = false
        )
        val invalidBounds = MomoChatListSessionPolicy.inspectUnreadEvidence(
            viewId = "com.immomo.momo:id/chatlist_item_tv_status_new",
            text = "1",
            contentDescription = null,
            boundsValid = false,
            intersectsRow = true,
            containedInRow = true
        )
        assertEquals(ChatUnreadStatus.UNKNOWN, crossingRow.status)
        assertEquals(ChatUnreadStatus.UNKNOWN, invalidBounds.status)
    }


    @Test
    fun knownMomoFeatureRowsAreSystemEntriesNotPrivateChats() {
        listOf("谁看过我", "超级抢车位", "订阅内容", "猜你喜欢", "收到的招呼").forEach { name ->
            val result = MomoChatListSessionPolicy.classifyRow(
                name, "动态内容", "03:52", timestampBoundsValid = true
            )
            assertEquals(MomoChatListRowClassification.SYSTEM_ENTRY, result.selectionClass)
            assertFalse(result.selectable)
        }
    }

    @Test
    fun dynamicHeatingBadgeIsSystemReadEvidenceWithoutChangingActualUnread() {
        val classification = MomoChatListSessionPolicy.classifyRow(
            "动态加热", "你的动态曝光太低啦，加热一下", null, timestampBoundsValid = false
        )
        assertEquals(MomoChatListRowClassification.SYSTEM_ENTRY, classification.selectionClass)
        assertFalse(classification.selectable)
        val row = boundaryCandidate(
            selectionClass = classification.selectionClass,
            nameText = "动态加热", unreadStatus = ChatUnreadStatus.UNREAD, unreadCount = 1,
            statusNewNodePresent = true, statusNewNodeObservationCount = 1
        )
        assertEquals(ChatUnreadStatus.UNREAD, row.unreadStatus)
        assertEquals(1, row.unreadCount)
        assertFalse(PrivateMessageSessionSelectionPolicy.isEligible(row))
        assertEquals(ChatUnreadStatus.READ, PrivateMessageSessionSelectionPolicy.privateBoundaryReadStatus(row))
        assertTrue(ChatSessionManagementPolicy.isCompleteBoundaryEvidence(row, ScreenRect(0, 156, 720, 1486)))
        val ordinary = MomoChatListSessionPolicy.classifyRow(
            "动态加热爱好者", "你好", "03:52", timestampBoundsValid = true
        )
        assertEquals(MomoChatListRowClassification.PRIVATE_CHAT, ordinary.selectionClass)
    }

    @Test
    fun arbitraryTextInTimestampSlotDoesNotQualifyAsPrivateChat() {
        val result = MomoChatListSessionPolicy.classifyRow(
            "普通联系人", "你好", "2.82km·在想什么啊", timestampBoundsValid = true
        )
        assertEquals(MomoChatListRowClassification.UNCLASSIFIED, result.selectionClass)
        assertEquals("TIMESTAMP_FORMAT_NOT_RECOGNIZED", result.reason)
        assertFalse(result.selectable)
    }

    @Test
    fun observedMomoTimestampFormatsRemainEligible() {
        listOf("03:52", "昨天 21:02", "前天21:32", "11-09", "11月9日", "周一 12:30").forEach { time ->
            val result = MomoChatListSessionPolicy.classifyRow(
                "普通联系人", "你好", time, timestampBoundsValid = true
            )
            assertEquals("timestamp=$time", MomoChatListRowClassification.PRIVATE_CHAT, result.selectionClass)
        }
    }

    @Test
    fun avatarHashDistanceIsOnlyAVisualSimilarityMetric() {
        assertEquals(0, MomoChatListSessionPolicy.avatarHashHammingDistance(
            "260bca8e8cab6126", "260bca8e8cab6126"
        ))
        assertEquals(1, MomoChatListSessionPolicy.avatarHashHammingDistance(
            "0000000000000000", "0000000000000001"
        ))
        assertNull(MomoChatListSessionPolicy.avatarHashHammingDistance("not-a-hash", "0000000000000000"))
    }

    @Test
    fun timestampNodeMustBelongToItsSessionRow() {
        val result = MomoChatListSessionPolicy.classifyRow(
            "普通联系人", "你好", "03:52",
            timestampBoundsValid = true,
            timestampBoundsWithinRow = false
        )
        assertEquals(MomoChatListRowClassification.UNCLASSIFIED, result.selectionClass)
        assertEquals("TIMESTAMP_BOUNDS_OUTSIDE_ROW", result.reason)
        assertFalse(result.selectable)
    }

    @Test
    fun readEvidenceCanBeAuditedWithoutPersistingRawBadgeText() {
        val evidence = ChatListUnreadNodeEvidence(
            viewIdResourceName = "com.immomo.momo:id/chatlist_item_tv_status_new",
            status = ChatUnreadStatus.READ,
            count = 0,
            source = ChatUnreadEvidenceSource.SEMANTIC_VIEW_ID,
            bounds = ScreenRect(610, 420, 640, 450),
            boundsValid = true,
            intersectsRow = true,
            containedInRow = true,
            visibleToUser = true,
            statusNewDisposition = "READ"
        )

        assertEquals(ChatUnreadStatus.READ, evidence.status)
        assertEquals(0, evidence.count)
        assertTrue(evidence.containedInRow)
        assertTrue(evidence.boundsValid)
        assertFalse(evidence.toString().contains("已读"))
        assertFalse(evidence.toString().contains("未读"))
    }

}

class MomoChatMessageDirectionPolicyTest {
    @Test
    fun observedIncomingAvatarContainerWinsAfterSameMessageRootValidation() {
        val direction = MomoChatMessageDirectionPolicy.fromObservedAvatarContainerLayout(
            bodyPath = listOf(1, 0),
            bodyViewIdTrail = listOf(
                "com.immomo.momo:id/message_root",
                "com.immomo.momo:id/message_content_layout",
                "com.immomo.momo:id/message_tv_layouttextview"
            ),
            rowNodes = listOf(
                layoutNode(
                    "com.immomo.momo:id/message_iv_avatar_container",
                    path = listOf(0),
                    trail = listOf(
                        "com.immomo.momo:id/message_root",
                        "com.immomo.momo:id/message_iv_avatar_container"
                    )
                )
            )
        )

        assertEquals(ChatMessageDirection.INCOMING, direction)
    }

    @Test
    fun observedOutgoingAvatarContainerWinsAfterSameMessageRootValidation() {
        val direction = MomoChatMessageDirectionPolicy.fromObservedAvatarContainerLayout(
            bodyPath = listOf(0, 0),
            bodyViewIdTrail = listOf(
                "com.immomo.momo:id/message_root",
                "com.immomo.momo:id/message_content_layout",
                "com.immomo.momo:id/message_tv_layouttextview"
            ),
            rowNodes = listOf(
                layoutNode(
                    "com.immomo.momo:id/message_layout_avatarcontainer",
                    path = listOf(1),
                    trail = listOf(
                        "com.immomo.momo:id/message_root",
                        "com.immomo.momo:id/message_layout_avatarcontainer"
                    )
                )
            )
        )

        assertEquals(ChatMessageDirection.OUTGOING, direction)
    }

    @Test
    fun avatarContainerIdOnUnexpectedNodeClassIsNotAccepted() {
        val direction = MomoChatMessageDirectionPolicy.fromObservedAvatarContainerLayout(
            bodyPath = listOf(1, 0),
            bodyViewIdTrail = listOf(
                "message_root", "message_content_layout", "message_tv_layouttextview"
            ),
            rowNodes = listOf(
                layoutNode(
                    "message_iv_avatar_container", listOf(0),
                    listOf("message_root", "message_iv_avatar_container"),
                    className = "TextView"
                )
            )
        )

        assertNull(direction)
    }

    @Test
    fun avatarMarkerFromDifferentMessageRootIsRejected() {
        val direction = MomoChatMessageDirectionPolicy.fromObservedAvatarContainerLayout(
            bodyPath = listOf(1, 0),
            bodyViewIdTrail = listOf(
                "wrapper",
                "com.immomo.momo:id/message_root",
                "com.immomo.momo:id/message_content_layout",
                "com.immomo.momo:id/message_tv_layouttextview"
            ),
            rowNodes = listOf(
                layoutNode(
                    "com.immomo.momo:id/message_iv_avatar_container",
                    path = listOf(0, 0),
                    trail = listOf(
                        "wrapper",
                        "com.immomo.momo:id/message_root",
                        "com.immomo.momo:id/message_iv_avatar_container"
                    )
                )
            )
        )

        assertNull(direction)
        assertEquals(
            false,
            MomoChatMessageDirectionPolicy.hasConflictingAvatarContainerMarkers(
                listOf(
                    layoutNode(
                        "message_iv_avatar_container", listOf(0, 0),
                        listOf("conversation_row", "message_root", "message_iv_avatar_container")
                    ),
                    layoutNode(
                        "message_layout_avatarcontainer", listOf(1, 0),
                        listOf("conversation_row", "message_root", "message_layout_avatarcontainer")
                    )
                )
            )
        )
    }

    @Test
    fun avatarMarkerWithoutMessageContentLayoutIsRejected() {
        val direction = MomoChatMessageDirectionPolicy.fromObservedAvatarContainerLayout(
            bodyPath = listOf(1),
            bodyViewIdTrail = listOf(
                "com.immomo.momo:id/message_root",
                "com.immomo.momo:id/message_tv_layouttextview"
            ),
            rowNodes = listOf(
                layoutNode(
                    "com.immomo.momo:id/message_iv_avatar_container",
                    path = listOf(0),
                    trail = listOf(
                        "com.immomo.momo:id/message_root",
                        "com.immomo.momo:id/message_iv_avatar_container"
                    )
                )
            )
        )

        assertNull(direction)
    }

    @Test
    fun conflictingAvatarContainerIdsAreRejected() {
        val direction = MomoChatMessageDirectionPolicy.fromObservedAvatarContainerLayout(
            bodyPath = listOf(1, 0),
            bodyViewIdTrail = listOf(
                "message_root", "message_content_layout", "message_tv_layouttextview"
            ),
            rowNodes = listOf(
                layoutNode(
                    "message_iv_avatar_container", listOf(0),
                    listOf("message_root", "message_iv_avatar_container")
                ),
                layoutNode(
                    "message_layout_avatarcontainer", listOf(2),
                    listOf("message_root", "message_layout_avatarcontainer")
                )
            )
        )

        assertNull(direction)
    }


    @Test
    fun markerFromAdjacentMessageRootDoesNotContaminateThisBody() {
        val result = MomoChatMessageDirectionPolicy.resolveForBody(
            bodyPath = listOf(0, 1, 0),
            bodyViewIdTrail = listOf(
                "conversation_row", "message_root", "message_content_layout", "message_tv_layouttextview"
            ),
            rowNodes = listOf(
                layoutNode(
                    "message_layout_avatarcontainer", listOf(0, 0),
                    listOf("conversation_row", "message_root", "message_layout_avatarcontainer")
                ),
                layoutNode(
                    "message_iv_avatar_container", listOf(1, 0),
                    listOf("conversation_row", "message_root", "message_iv_avatar_container")
                ),
                layoutNode(
                    "message_root", listOf(0), listOf("conversation_row", "message_root")
                ),
                layoutNode(
                    "message_root", listOf(1), listOf("conversation_row", "message_root")
                )
            )
        )
        assertEquals(ChatMessageDirection.OUTGOING, result.direction)
        assertEquals("SAME_MESSAGE_ROOT_AVATAR_CONTAINER", result.reason)
    }

    @Test
    fun ancestorDirectionOutsideCurrentMessageRootIsIgnored() {
        val result = MomoChatMessageDirectionPolicy.resolveForBody(
            bodyPath = listOf(0, 0, 0),
            bodyViewIdTrail = listOf(
                "message_layout_rightcontainer", "message_root", "message_content_layout", "message_tv_layouttextview"
            ),
            rowNodes = emptyList()
        )
        assertNull(result.direction)
        assertEquals("NO_DIRECTION_LAYOUT_EVIDENCE", result.reason)
    }


    @Test
    fun conflictingAncestorHintsInsideMessageRootRemainHardUnknown() {
        val result = MomoChatMessageDirectionPolicy.resolveForBody(
            bodyPath = listOf(0, 0, 0, 0),
            bodyViewIdTrail = listOf(
                "conversation_row", "message_root", "message_content_layout",
                "message_layout_leftcontainer", "message_layout_rightcontainer"
            ),
            rowNodes = emptyList()
        )
        assertEquals(ChatMessageDirection.UNKNOWN, result.direction)
        assertEquals("CONFLICTING_ANCESTOR_DIRECTION_HINTS", result.reason)
    }

    @Test
    fun observedLeftContainerIsExplicitOutgoingEvidence() {
        assertEquals(
            ChatMessageDirection.OUTGOING,
            MomoChatMessageDirectionPolicy.fromAncestorViewIds(
                listOf("com.immomo.momo:id/message_root",
                    "com.immomo.momo:id/message_layout_leftcontainer")
            )
        )
    }

    @Test
    fun observedRightContainerIsExplicitIncomingEvidence() {
        assertEquals(
            ChatMessageDirection.INCOMING,
            MomoChatMessageDirectionPolicy.fromAncestorViewIds(
                listOf("com.immomo.momo:id/message_root",
                    "com.immomo.momo:id/message_layout_rightcontainer")
            )
        )
    }

    @Test
    fun conflictingLeftAndRightAncestorsRemainUnresolved() {
        assertNull(
            MomoChatMessageDirectionPolicy.fromAncestorViewIds(
                listOf("message_layout_leftcontainer", "message_layout_rightcontainer")
            )
        )
    }

    @Test
    fun unrelatedOrMissingLayoutIdsDoNotGuessDirection() {
        assertNull(MomoChatMessageDirectionPolicy.fromAncestorViewIds(emptyList()))
        assertNull(
            MomoChatMessageDirectionPolicy.fromAncestorViewIds(
                listOf("message_root", "message_content_layout")
            )
        )
    }

    private fun layoutNode(
        id: String,
        path: List<Int>,
        trail: List<String>,
        className: String = "RelativeLayout"
    ) = MomoChatMessageLayoutNodeEvidence(
        viewId = id,
        className = className,
        path = path,
        viewIdTrail = trail
    )
}

class MomoChatMessageReadStatusPolicyTest {
    @Test
    fun allFailedOcrTargetsDoNotLeaveBatchMarkedSuccessful() {
        assertEquals(
            MessageReadStatus.OCR_FAILED,
            MomoChatMessageReadStatusPolicy.afterOcr(
                fallbackStatus = MessageReadStatus.SUCCESS,
                hasMessages = true,
                allMessageDirectionsUnknown = false,
                hasOcrTargets = true,
                attemptedTargets = 5,
                recognizedTargets = 0,
                failedTargets = 5,
            ),
        )
    }

    @Test
    fun mixedOcrSuccessAndFailureIsReportedAsPartial() {
        assertEquals(
            MessageReadStatus.OCR_PARTIAL,
            MomoChatMessageReadStatusPolicy.afterOcr(
                fallbackStatus = MessageReadStatus.SUCCESS,
                hasMessages = true,
                allMessageDirectionsUnknown = false,
                hasOcrTargets = true,
                attemptedTargets = 5,
                recognizedTargets = 2,
                failedTargets = 3,
            ),
        )
    }

    @Test
    fun successfulOcrPreservesDirectionDiagnostics() {
        assertEquals(
            MessageReadStatus.DIRECTION_UNKNOWN,
            MomoChatMessageReadStatusPolicy.afterOcr(
                fallbackStatus = MessageReadStatus.SUCCESS,
                hasMessages = true,
                allMessageDirectionsUnknown = true,
                hasOcrTargets = true,
                attemptedTargets = 5,
                recognizedTargets = 5,
                failedTargets = 0,
            ),
        )
    }

    @Test
    fun ocrExceptionIsExplicitFailure() {
        assertEquals(MessageReadStatus.OCR_FAILED, MomoChatMessageReadStatusPolicy.afterOcrException())
    }
}

class MomoChatMessageTextEvidencePolicyTest {
    @Test
    fun sharedUiNormalizationKeepsExactAndBroadContractsSeparate() {
        assertTrue(MomoChatUiTextFilter.isNonMessageUiText("发送，"))
        assertTrue(MomoChatMessageTextEvidencePolicy.isNonMessageUiText("发送，"))
        assertFalse(MomoChatUiTextFilter.isNonMessageUiText("提示：发送"))
        assertTrue(MomoChatMessageTextEvidencePolicy.isNonMessageUiText("提示：发送"))
        assertTrue(MomoChatUiTextFilter.isNonMessageUiText("通过敲敲向你打招呼。"))
        assertFalse(MomoChatMessageTextEvidencePolicy.isNonMessageUiText("通过敲敲向你打招呼。"))

        assertTrue(MomoChatMessageTextEvidencePolicy.isLikelyMessageDescription(
            description = "我今天发送了一张图片",
            viewId = "message_text",
            className = "android.widget.TextView",
            clickable = false,
            childCount = 0,
            formalBody = true
        ))
        assertFalse(MomoChatMessageTextEvidencePolicy.isIgnoredStructuralText(
            text = "我今天发送了一张图片",
            viewId = "message_text",
            formalBody = true
        ))
    }

    @Test
    fun dynamicCardIsSeparatedFromInteractiveCard() {
        assertEquals(
            ChatMessageType.DYNAMIC_CARD,
            MomoChatMessageTextEvidencePolicy.inferMessageType(
                listOf("message_root", "card_view", "layout_content"), "发布了动态"
            )
        )
        assertEquals(
            ChatMessageType.INTERACTIVE_CARD,
            MomoChatMessageTextEvidencePolicy.inferMessageType(
                listOf("message_root", "message_btn_ai_chat", "game_content")
            )
        )
    }

    @Test
    fun standaloneEmojiIsSeparatedButEmojiInProseIsNotMisclassified() {
        assertEquals(
            ChatMessageType.EMOJI,
            MomoChatMessageTextEvidencePolicy.inferMessageType(
                listOf("message_root", "message_content_layout"), "😂"
            )
        )
        assertEquals(
            ChatMessageType.UNKNOWN,
            MomoChatMessageTextEvidencePolicy.inferMessageType(
                listOf("message_root", "message_content_layout"), "挺近的😂"
            )
        )
    }

    @Test
    fun conflictingMediaSignalsAreNotGuessed() {
        assertEquals(
            ChatMessageType.UNKNOWN,
            MomoChatMessageTextEvidencePolicy.inferMessageType(
                listOf("message_root", "msg_image", "message_btn_ai_chat")
            )
        )
    }
    @Test
    fun l08aMediaTypeRequiresExactScopedBodyRatherThanAvatarOrStatus() {
        val policy = MomoChatMessageTextEvidencePolicy
        val trail = listOf("message_root", "message_content_layout", "message_layout_messagecontainer")
        assertEquals(ChatMessageType.IMAGE, policy.classifiedMediaBodyType("image_content", trail + "image_content"))
        assertEquals(ChatMessageType.IMAGE, policy.classifiedMediaBodyType("message_gifview", trail + "message_gifview"))
        assertEquals(null, policy.classifiedMediaBodyType("message_iv_userphoto", trail + "message_iv_userphoto"))
        assertEquals(null, policy.classifiedMediaBodyType("image_content", listOf("message_root", "message_content_layout", "image_content")))
        assertEquals(null, policy.classifiedMediaBodyType("iv_message_status", trail + "iv_message_status"))
    }
}

class MomoChatTextContainerPolicyTest {
    private val listBounds = ScreenRect(0, 293, 720, 1359)
    private fun body(text: String, top: Int = 431, incoming: Boolean = true): MomoChatTextEvidence {
        val side = if (incoming) "message_layout_rightcontainer" else "message_layout_leftcontainer"
        return MomoChatTextEvidence(text, ScreenRect(140, top + 16, 480, top + 60), 3, 0,
            "view", "com.immomo.momo:id/message_tv_layouttextview", emptyList(),
            listOf("message_root", "message_content_layout", side, "message_tv_layouttextview"), listOf(1, 0, 0))
    }
    private fun direction(evidence: MomoChatTextEvidence, incoming: Boolean): MomoChatMessageDirectionResolution {
        val avatar = if (incoming) "message_iv_avatar_container" else "message_layout_avatarcontainer"
        return MomoChatMessageDirectionPolicy.resolveForBody(evidence.path, evidence.viewIdTrail, listOf(
            MomoChatMessageLayoutNodeEvidence("message_root", "relativelayout", emptyList(), listOf("message_root")),
            MomoChatMessageLayoutNodeEvidence(avatar, "relativelayout", listOf(0), listOf("message_root", avatar))
        ))
    }
    private fun candidates(evidence: List<MomoChatTextEvidence>, top: Int, incoming: Boolean): List<ChatMessageCandidate> {
        val selected = MomoChatTextContainerPolicy.selectBody(evidence, listBounds) ?: return emptyList()
        val resolved = direction(selected, incoming)
        return listOf(ChatMessageCandidate(0, ScreenRect(0, top, 720, top + 120), selected.bounds, listBounds,
            selected.value, ChatMessageType.TEXT, resolved.direction, resolved.evidence))
    }
    private fun unknownCard(index: Int, top: Int = 600) = body("未知卡片内容".repeat(20), top).copy(
        viewId = "component_$index", path = listOf(1, 0, 0),
        viewIdTrail = listOf("message_root", "message_content_layout", "unknown_widget", "component_$index"))

    @Test fun unknownCardsNeverBecomeBodyRegardlessOfTextOrNames() {
        for (index in 0..100) {
            assertNull(MomoChatTextContainerPolicy.selectBody(listOf(unknownCard(index)), listBounds))
        }
    }

    @Test fun onlyFormalContainerWinsEvenWhenCardTextIsLonger() {
        val formal = body("测试正文")
        val evidence = (0..50).map { unknownCard(it) } + formal
        assertEquals(formal, MomoChatTextContainerPolicy.selectBody(evidence, listBounds))
        assertFalse(MomoChatRowCandidatePolicy.isFormalTextContainer("message_tv_layouttextview_banner"))
    }

    @Test fun bodyOwnershipUsesNearestMessageRootAndContentLayout() {
        val formal = body("测试正文")
        assertTrue(MomoChatTextContainerPolicy.isBodyText(formal.viewId, formal.viewIdTrail))
        assertFalse(MomoChatTextContainerPolicy.isBodyText(formal.viewId, listOf("message_root", "message_tv_layouttextview")))
        assertFalse(MomoChatTextContainerPolicy.isBodyText("label", listOf("message_root", "message_content_layout",
            "message_tv_layouttextview", "message_root", "message_content_layout", "label")))
        assertTrue(MomoChatTextContainerPolicy.isBodyText("label", formal.viewIdTrail + "label"))
    }

    @Test fun originalAvatarHierarchyStillResolvesBothDirections() {
        assertEquals(ChatMessageDirection.INCOMING, direction(body("对方正文"), true).direction)
        assertEquals(ChatMessageDirection.OUTGOING, direction(body("自己正文", incoming = false), false).direction)
    }

    @Test fun ocrForFormalBodyIsNotReclassifiedByUnrelatedCardNodes() {
        val formal = body("")
        val resolved = direction(formal, true)
        val target = ChatMessageOcrTarget(0, ScreenRect(0, 431, 720, 551), formal.bounds, formal.bounds, null,
            explicitDirectionHint = resolved.direction, explicitDirectionEvidence = resolved.evidence,
            structureSignature = "root=message_root;nodes=message_tv_layouttextview,game_content,message_btn_game_together")
        val messages = MomoChatOcrCandidateMapper.parse(listOf(target), mapOf(0 to "识别到的正式正文"),
            listBounds, ChatMessageParser(), 10)
        assertEquals(ChatMessageType.TEXT, messages.single().type)
        assertEquals(ChatMessageDirection.INCOMING, messages.single().direction)
        assertEquals("识别到的正式正文", messages.single().content)
    }

    private class Flow {
        val scheduled = mutableListOf<() -> Unit>()
        var text = ""
        val logs = mutableListOf<String>()
        var modelCalls = 0
        var request: AiModelRequest? = null
        val window = WindowRef("pkg", "activity", 1, 1)
        val snapshot = ChatPageSnapshot("pkg", "activity", ChatPageKind.CHAT_DETAIL_CANDIDATE,
            10, 1, 1, 0, 1, false, NodeTarget(window, NodePath(listOf(1))),
            NodeTarget(window, NodePath(listOf(2))), chatTitleText = "与测试对话", windowGeneration = 1)
        val coordinator = AiReplyDraftCoordinator(
            configurationRepository = object : AiModelConfigurationRepository {
                override fun load() = AiModelConfiguration(apiBaseUrl = "https://example.com/v1", modelName = "test", apiKey = "test")
                override fun save(configuration: AiModelConfiguration) = Unit
                override fun clearApiKey() = Unit
            }, cloudConsent = AiModelCloudConsent { true },
            personalizationRepository = object : AiReplyPersonalizationRepository {
                override fun load() = AiReplyPersonalization()
                override fun save(personalization: AiReplyPersonalization) = Unit
            }, inputPort = MomoDraftInputController { operation -> operation(object : MomoDraftInputController.Field {
                override fun readText() = text
                override fun focus() = true
                override fun setText(text: String): Boolean { this@Flow.text = text; return true }
            }) }, scheduler = object : TaskScheduler {
                override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
                    scheduled += task; return ScheduledTask { scheduled.remove(task) }
                }
            }, isAiReplyActive = { true }, onLog = { logs.add(it) },
            createGateway = { EngineBackedAiDecisionGateway(object : AiModelProvider {
                override fun generate(request: AiModelRequest): AiModelResult {
                    modelCalls++; this@Flow.request = request
                    return AiModelResult("""{"action":"REPLY","reason":"OK","reasonDetail":"回复已确认的文字消息","draft":"测试回复内容"}""", "fake", "fake")
                }
            }, AiModelCloudConsent { true }) }, backgroundExecutor = Executor { it.run() }, chooseRandomInt = { minimum, _ -> minimum }
        )
        fun batch(messages: List<ChatMessage>) = ChatMessageBatch(MessageReadStatus.SUCCESS,
            "pkg|1|1|conversation=${snapshot.conversationIdentityKey()}", messages, messages.size,
            messages.size, false, 1L)
        fun drain() { while (scheduled.isNotEmpty()) scheduled.removeAt(0).invoke() }
    }

    @Test fun genericUnknownCardsDoNotBlockTextToModelToDraftInput() {
        val flow = Flow()
        val parser = ChatMessageParser()
        val own = candidates(listOf(body("自己之前说的话", 293, false)), 293, false)
        val incoming = candidates(listOf(body("对方的问题", 431)), 431, true)
        val cards = (0..50).flatMap { candidates(listOf(unknownCard(it)), 600, true) }
        assertTrue(cards.isEmpty())
        val messages = parser.parse(own + incoming + cards)
        assertTrue(flow.coordinator.generateVisibleDraft(flow.batch(messages), flow.snapshot))
        flow.drain()
        assertEquals(1, flow.modelCalls)
        assertEquals(listOf("自己之前说的话", "对方的问题"), flow.request!!.conversation.map { it.content })
        assertEquals("测试回复内容", flow.text)
    }

    @Test fun noFormalTextProducesNoInventedReply() {
        val flow = Flow()
        val cardRows = (0..50).flatMap { candidates(listOf(unknownCard(it)), 600, true) }
        assertFalse(flow.coordinator.generateVisibleDraft(flow.batch(ChatMessageParser().parse(cardRows)), flow.snapshot))
        assertEquals(0, flow.modelCalls)
        assertEquals("", flow.text)
    }

    @Test fun latestOutgoingFormalTextStillDoesNotTriggerAnotherReply() {
        val flow = Flow()
        val incoming = candidates(listOf(body("对方正文", 293)), 293, true)
        val own = candidates(listOf(body("自己最新正文", 431, false)), 431, false)
        val messages = ChatMessageParser().parse(incoming + own)
        assertFalse(flow.coordinator.generateVisibleDraft(flow.batch(messages), flow.snapshot))
        assertEquals(0, flow.modelCalls)
    }

    @Test fun ambiguousFormalTextDirectionIsNotGuessed() {
        val flow = Flow()
        val message = ChatMessage("unknown", ChatMessageDirection.UNKNOWN, ChatMessageType.TEXT,
            "无法确认归属的正文", ScreenRect(0, 431, 720, 551), DirectionEvidence.AMBIGUOUS)
        assertFalse(flow.coordinator.generateVisibleDraft(flow.batch(listOf(message)), flow.snapshot))
        assertEquals(0, flow.modelCalls)
    }
}

class MomoChatUiTextFilterTest {

    @Test
    fun filtersRandomMatchGreetingOriginNoticeWithPunctuationVariants() {
        assertTrue(MomoChatUiTextFilter.isNonMessageUiText("通过随机匹配向你打招呼。"))
        assertTrue(MomoChatUiTextFilter.isNonMessageUiText("通过随机匹配向你打招呼"))
        assertTrue(MomoChatUiTextFilter.isNonMessageUiText(" 通过随机匹配向你打招呼！ "))
    }

    @Test
    fun filtersScreenRecordedGreetingOriginNotice() {
        assertTrue(MomoChatUiTextFilter.isNonMessageUiText("通过敲敲向你打招呼"))
        assertTrue(MomoChatUiTextFilter.isNonMessageUiText("通过敲敲向你打招呼。"))
    }

    @Test
    fun filtersKnownMomoPromptsAndStandaloneToolbarLabels() {
        assertTrue(MomoChatUiTextFilter.isNonMessageUiText("是否关注对方？"))
        assertTrue(MomoChatUiTextFilter.isNonMessageUiText("关注后可以订阅对方动态"))
        assertTrue(MomoChatUiTextFilter.isNonMessageUiText("来自在线推荐"))
        assertTrue(MomoChatUiTextFilter.isNonMessageUiText("发送"))
        assertTrue(MomoChatUiTextFilter.isNonMessageUiText("图片"))
    }

    @Test
    fun preservesOrdinaryMessagesContainingUiWords() {
        assertFalse(MomoChatUiTextFilter.isNonMessageUiText("我平时不太关注别人动态，也很少发送图片。"))
        assertFalse(MomoChatUiTextFilter.isNonMessageUiText("如果你喜欢，可以给我发一张图片。"))
        assertFalse(MomoChatUiTextFilter.isNonMessageUiText("hi，喜欢吃辣的嘛"))
    }
}

class MomoConversationFilterEvidenceParserTest {
    private fun node(path: List<Int>, id: String = "", text: String? = null,
                     type: String = "TextView", visible: Boolean = true) = AccessibilityNodeSnapshot(
        path = NodePath(path), className = "android.widget.$type",
        viewId = if (id.isEmpty()) "" else "com.immomo.momo:id/$id",
        text = text, contentDescription = null, bounds = ScreenRect(0, 0, 100, 40),
        visible = visible, enabled = true, checkable = false, checked = false,
        clickable = false, longClickable = false, scrollable = false, editable = false,
        selected = false, focused = false, childCount = 0, packageName = "com.immomo.momo"
    )

    private fun profile(info: String, age: String, extra: List<AccessibilityNodeSnapshot> = emptyList(),
                        truncated: Boolean = false): AccessibilityTreeSnapshot {
        val nodes = listOf(
            node(listOf(0), "ll_userinfo_container", type = "LinearLayout"),
            node(listOf(0, 0), "badgeView", type = "LinearLayout"),
            node(listOf(0, 0, 0), type = "LinearLayout"),
            node(listOf(0, 0, 0, 0), type = "ImageView"),
            node(listOf(0, 0, 0, 1), text = age),
            node(listOf(0, 1), "tv_multi_info", info)
        ) + extra
        return AccessibilityTreeSnapshot(WindowRef("com.immomo.momo", "profile", 1),
            nodes, nodes.size, truncated, textCapture = NodeTextCapture.EPHEMERAL)
    }

    @Test fun sixObservedProfileFormats() {
        val cases = listOf(
            Triple("7.98km · 在线 · 128获赞 · 13粉丝", "38", ConversationFilterEvidence(0, 7.98, 38)),
            Triple("顺德区 · 15分钟前 · 54获赞 · 14粉丝", "80", ConversationFilterEvidence(15, null, 80)),
            Triple("0.49km · 38分钟前 · 23获赞 · 7粉丝", "100", ConversationFilterEvidence(38, 0.49, 100)),
            Triple("7.01km · 18分钟前 · 2036获赞 · 10粉丝\n使用 iPhone 14 Plus", "32", ConversationFilterEvidence(18, 7.01, 32)),
            Triple("0.44km · 2小时前 · 24获赞 · 3粉丝", "33", ConversationFilterEvidence(120, 0.44, 33)),
            Triple("广州市 · 9天前 · 434获赞 · 10粉丝", "33", ConversationFilterEvidence(12960, null, 33))
        )
        for ((info, age, expected) in cases) {
            assertEquals(expected, MomoConversationFilterEvidenceParser.fromProfile(profile(info, age)))
        }
    }

    @Test fun activityCompatibilityAndOverflow() {
        for (text in listOf("在线", "刚刚", "刚刚在线")) {
            assertEquals(0L, MomoConversationFilterEvidenceParser.parseActivityMinutes(text))
        }
        assertEquals(1L, MomoConversationFilterEvidenceParser.parseActivityMinutes("1分钟前"))
        assertEquals(60L, MomoConversationFilterEvidenceParser.parseActivityMinutes("1小时前"))
        assertNull(MomoConversationFilterEvidenceParser.parseActivityMinutes("你好，1分钟前"))
        assertNull(MomoConversationFilterEvidenceParser.parseActivityMinutes("9223372036854775807天前"))
    }

    @Test fun listEvidenceUsesOnlyObservedMetadataAndBadge() {
        val row = listOf(
            node(listOf(0), "userlist_item_layout_badgeContainer", type = "LinearLayout"),
            node(listOf(0, 0), "view_badge", type = "LinearLayout"),
            node(listOf(0, 0, 0), type = "LinearLayout"),
            node(listOf(0, 0, 0, 0), type = "ImageView"),
            node(listOf(0, 0, 0, 1), text = "32"),
            node(listOf(0, 0, 1), text = "财富等级2"),
            node(listOf(1), "profile_container", type = "LinearLayout"),
            node(listOf(1, 0), "hi_message_timestamp", "500m · 1分钟前"),
            node(listOf(2), "hilist_tv_distance", "01:18"),
            node(listOf(3), "hilist_tv_msgcontent", "在线 · 99岁 · 50km")
        )
        assertEquals(ConversationFilterEvidence(1, 0.5, 32),
            MomoConversationFilterEvidenceParser.fromListRow(row))
        assertEquals(ConversationFilterEvidence(null, null, 32),
            MomoConversationFilterEvidenceParser.fromListRow(row + node(listOf(4), "hilist_tv_distance", "2km")))
        assertEquals(ConversationFilterEvidence(),
            MomoConversationFilterEvidenceParser.fromListRow(listOf(row.last())))
    }

    private fun listActivityRow(text: String, visible: Boolean = true) = listOf(
        node(listOf(0), "profile_container", type = "LinearLayout"),
        node(listOf(0, 0), "hi_message_timestamp", text, visible = visible),
        node(listOf(1), "hi_message_msg_container", type = "LinearLayout"),
        node(listOf(1, 0), "hilist_tv_distance", "05:49"),
        node(listOf(1, 1), "hilist_tv_msgcontent", "20小时前 · 在线")
    )

    @Test fun observedGreetingRowsCanExcludeBeforeAvatarWithExistingPolicy() {
        val examples = listOf(
            Triple("0.60km · 7小时前", 420L, 0.60),
            Triple("0.85km · 14小时前", 840L, 0.85),
            Triple("64.80km · 12小时前", 720L, 64.80),
            Triple("0.47km · 6小时前", 360L, 0.47),
            Triple("5.40km · 15小时前", 900L, 5.40),
            Triple("4.33km · 13小时前", 780L, 4.33),
            Triple("37.82km · 3小时前", 180L, 37.82),
            Triple("0.42km · 14小时前", 840L, 0.42),
            Triple("2.18km · 20小时前", 1200L, 2.18),
            Triple("10.05km · 1分钟前", 1L, 10.05)
        )
        val settings = ConversationFilterSettings(maxLastActiveMinutes = 60)
        for ((text, minutes, distance) in examples) {
            val evidence = MomoConversationFilterEvidenceParser.fromListRow(listActivityRow(text))
            assertEquals(ConversationFilterEvidence(minutes, distance), evidence)
            val decision = ConversationFilterPolicy.evaluate(settings, evidence)
            assertEquals(if (minutes > 60L) ConversationFilterResult.EXCLUDE else ConversationFilterResult.ALLOW,
                decision.result)
            if (minutes > 60L) assertEquals(ConversationFilterReason.ACTIVE_TIME_EXCEEDED, decision.reason)
        }
    }

    @Test fun listActivityIsScopedAndUnknownFormatsFallBackToProfile() {
        val parser = MomoConversationFilterEvidenceParser
        val settings = ConversationFilterSettings(maxLastActiveMinutes = 60)
        val good = listActivityRow("0.60km · 7小时前")
        val invalid = listOf(
            listActivityRow("7小时前"),
            listActivityRow("05:49"),
            listActivityRow("0.60km · 05:49"),
            listActivityRow("0.60km · · 7小时前"),
            listActivityRow("0.60km · 7小时前 · 2小时前"),
            listActivityRow("广州市 · 7小时前"),
            listActivityRow("0.60km · 7小时前", visible = false),
            good.filterNot { it.viewId.endsWith("/profile_container") },
            good + node(listOf(2, 0), "hi_message_timestamp", "0.60km · 7小时前"),
            good + node(listOf(2), "profile_container", type = "LinearLayout"),
            good + node(listOf(2), "hilist_tv_distance", "2km")
        )
        for (row in invalid) {
            val evidence = parser.fromListRow(row)
            assertNull(evidence.lastActiveMinutes)
            assertEquals(ConversationFilterResult.UNKNOWN, ConversationFilterPolicy.evaluate(settings, evidence).result)
        }
        for (token in listOf("在线", "刚刚", "刚刚在线", "1分钟前", "1小时前")) {
            val evidence = parser.fromListRow(listActivityRow("0.60km · $token"))
            assertEquals(parser.parseActivityMinutes(token), evidence.lastActiveMinutes)
            assertEquals(ConversationFilterResult.ALLOW, ConversationFilterPolicy.evaluate(settings, evidence).result)
        }
    }

    @Test fun profileMissingConflictAndTruncationAreUnknown() {
        val parser = MomoConversationFilterEvidenceParser
        assertEquals(ConversationFilterEvidence(null, null, null),
            parser.fromProfile(profile("在线 · 2小时前 · 1km · 2km", "财富等级2")))
        assertEquals(ConversationFilterEvidence(),
            parser.fromProfile(profile("在线 · 1km", "33", truncated = true)))
        assertEquals(ConversationFilterEvidence(null, null, 33),
            parser.fromProfile(profile("在线 · 1km", "33",
                listOf(node(listOf(0, 2), "tv_multi_info", "2小时前 · 2km")))))
        assertEquals(ConversationFilterEvidence(null, null, 33),
            parser.fromProfile(profile("广州市", "33",
                listOf(node(listOf(1), "tv_multi_info", "在线 · 1km")))))
    }
}

class MomoMessageTabAnchorResolverTest {
    @Test
    fun resolvesMessageBubbleByBottomNavigationParentRatherThanGlobalResourceIdUniqueness() {
        val resolved = MomoMessageTabAnchorResolver.resolve(
            nodes = listOf(
                node("0/0/2", "com.immomo.momo:id/maintab_bottom_container"),
                node("0/0/2/0", "com.immomo.momo:id/tabwidget", selected = false),
                node("0/0/2/0/0", "com.immomo.momo:id/maintab_layout_nearby", clickable = true),
                node("0/0/2/0/0/0/0", "com.immomo.momo:id/fl_bubble_container"),
                node("0/0/2/0/1", "com.immomo.momo:id/maintab_layout_live", clickable = true),
                node("0/0/2/0/1/0/0", "com.immomo.momo:id/fl_bubble_container"),
                node("0/0/2/0/2", "com.immomo.momo:id/maintab_layout_chat", clickable = true, selected = true),
                node("0/0/2/0/2/0/0", "com.immomo.momo:id/fl_bubble_container", selected = true),
                node("0/0/2/0/4", "com.immomo.momo:id/maintab_layout_profile", clickable = true),
                node("0/0/2/0/4/0/0", "com.immomo.momo:id/fl_bubble_container")
            ),
            targetPackage = PACKAGE
        )

        assertEquals(listOf(0, 0, 2, 0, 2), resolved?.clickableTab?.path?.childIndices)
        assertEquals(listOf(0, 0, 2, 0, 2, 0, 0), resolved?.bubble?.path?.childIndices)
        assertTrue(resolved?.isSelected == true)
    }

    @Test
    fun resolvesUnselectedMessageTabAsTheNavigationTarget() {
        val resolved = MomoMessageTabAnchorResolver.resolve(
            nodes = listOf(
                node("0/2", "com.immomo.momo:id/maintab_bottom_container"),
                node("0/2/0", "com.immomo.momo:id/tabwidget"),
                node("0/2/0/2", "com.immomo.momo:id/maintab_layout_chat", clickable = true),
                node("0/2/0/2/0/0", "com.immomo.momo:id/fl_bubble_container")
            ),
            targetPackage = PACKAGE
        )

        assertFalse(resolved?.isSelected ?: true)
    }

    @Test
    fun rejectsMultipleBubbleAnchorsUnderTheSameChatTab() {
        val resolved = MomoMessageTabAnchorResolver.resolve(
            nodes = listOf(
                node("0/2", "com.immomo.momo:id/maintab_bottom_container"),
                node("0/2/0", "com.immomo.momo:id/tabwidget"),
                node("0/2/0/2", "com.immomo.momo:id/maintab_layout_chat", clickable = true),
                node("0/2/0/2/0/0", "com.immomo.momo:id/fl_bubble_container"),
                node("0/2/0/2/1/0", "com.immomo.momo:id/fl_bubble_container")
            ),
            targetPackage = PACKAGE
        )

        assertNull(resolved)
    }

    @Test
    fun rejectsMismatchedSelectedStateBetweenBubbleAndClickableTab() {
        val resolved = MomoMessageTabAnchorResolver.resolve(
            nodes = listOf(
                node("0/2", "com.immomo.momo:id/maintab_bottom_container"),
                node("0/2/0", "com.immomo.momo:id/tabwidget"),
                node("0/2/0/2", "com.immomo.momo:id/maintab_layout_chat", clickable = true, selected = true),
                node("0/2/0/2/0/0", "com.immomo.momo:id/fl_bubble_container", selected = false)
            ),
            targetPackage = PACKAGE
        )

        assertNull(resolved)
    }

    @Test
    fun confirmsPrivateMessageWorkAreaFromTopMessageTabAndSessionListRoute() {
        val nodes = listOf(
            workAreaNode("0", "appbar_id", className = "android.widget.RelativeLayout"),
            workAreaNode("0/0", "tablayout_id", className = "android.widget.HorizontalScrollView"),
            workAreaNode("0/0/0/0", "tab_title", text = "消息", selected = true, className = "android.widget.TextView"),
            workAreaNode("0/1", "session_global_search", clickable = false),
            workAreaNode("0/2", "action_jump_contact", clickable = false),
            workAreaNode("1", "pagertabcontent", className = "androidx.viewpager.widget.ViewPager"),
            workAreaNode("1/0", "session_list_page_layout"),
            workAreaNode("1/0/0", "session_list_inner_container"),
            workAreaNode("1/0/0/0", "recyclerview", scrollable = true, className = "androidx.recyclerview.widget.RecyclerView"),
            workAreaNode("2", "maintab_bottom_container"),
            workAreaNode("2/0", "tabwidget"),
            workAreaNode("2/0/0", "maintab_layout_chat", clickable = true, selected = true),
            workAreaNode("2/0/0/0/0", "fl_bubble_container", selected = true)
        )

        assertTrue(MomoMessageTabAnchorResolver.isMessageWorkArea(nodes, PACKAGE))
    }

    @Test
    fun topMessageTabAndSessionListRemainSufficientWhenBottomNavigationIsObscured() {
        val nodes = listOf(
            workAreaNode("0", "appbar_id"),
            workAreaNode("0/0", "tablayout_id"),
            workAreaNode("0/0/0", "tab_title", text = "消息", selected = true,
                className = "android.widget.TextView"),
            workAreaNode("1", "pagertabcontent"),
            workAreaNode("1/0", "session_list_page_layout"),
            workAreaNode("1/0/0", "session_list_inner_container"),
            workAreaNode("1/0/0/0", "recyclerview", scrollable = true,
                className = "androidx.recyclerview.widget.RecyclerView")
        )
        assertTrue(MomoMessageTabAnchorResolver.isMessageWorkArea(nodes, PACKAGE))
    }

    @Test
    fun rejectsMessageWorkAreaWhenAllIndependentRoutesFail() {
        val nodes = listOf(
            workAreaNode("0", "appbar_id", className = "android.widget.RelativeLayout"),
            workAreaNode("0/0", "tablayout_id"),
            workAreaNode("0/0/0/0", "tab_title", text = "消息", selected = false, className = "android.widget.TextView"),
            workAreaNode("0/1", "session_global_search", clickable = false),
            workAreaNode("0/2", "action_jump_contact", clickable = false),
            workAreaNode("1", "pagertabcontent"),
            workAreaNode("1/0", "session_list_page_layout"),
            workAreaNode("1/0/0", "session_list_inner_container"),
            workAreaNode("1/0/0/0", "recyclerview", scrollable = true, className = "androidx.recyclerview.widget.RecyclerView"),
            workAreaNode("2", "maintab_bottom_container"),
            workAreaNode("2/0", "tabwidget"),
            workAreaNode("2/0/0", "maintab_layout_chat", clickable = true, selected = false),
            workAreaNode("2/0/0/0/0", "fl_bubble_container", selected = false)
        )

        assertFalse(MomoMessageTabAnchorResolver.isMessageWorkArea(nodes, PACKAGE))
    }

    @Test
    fun bottomMessageTabAndSessionListFallbackWhenTopTabIsMissing() {
        val nodes = listOf(
            workAreaNode("1", "pagertabcontent"),
            workAreaNode("1/0", "session_list_page_layout"),
            workAreaNode("1/0/0", "session_list_inner_container"),
            workAreaNode("1/0/0/0", "recyclerview", scrollable = true,
                className = "androidx.recyclerview.widget.RecyclerView"),
            workAreaNode("2", "maintab_bottom_container"),
            workAreaNode("2/0", "tabwidget"),
            workAreaNode("2/0/0", "maintab_layout_chat", clickable = true, selected = true),
            workAreaNode("2/0/0/0/0", "fl_bubble_container", selected = true)
        )
        assertTrue(MomoMessageTabAnchorResolver.isMessageWorkArea(nodes, PACKAGE))
    }

    @Test
    fun appbarActionsAndSessionListFallbackWhenBothTabLabelsAreUnavailable() {
        val nodes = listOf(
            workAreaNode("0", "appbar_id"),
            workAreaNode("0/1", "session_global_search", clickable = true),
            workAreaNode("0/2", "action_jump_contact", clickable = true),
            workAreaNode("1", "pagertabcontent"),
            workAreaNode("1/0", "session_list_page_layout"),
            workAreaNode("1/0/0", "session_list_inner_container"),
            workAreaNode("1/0/0/0", "recyclerview", scrollable = true,
                className = "androidx.recyclerview.widget.RecyclerView")
        )
        assertTrue(MomoMessageTabAnchorResolver.isMessageWorkArea(nodes, PACKAGE))
    }

    private fun workAreaNode(
        path: String,
        id: String,
        text: String? = null,
        clickable: Boolean = false,
        selected: Boolean = false,
        scrollable: Boolean = false,
        className: String = "android.widget.FrameLayout"
    ) = AccessibilityNodeSnapshot(
        path = NodePath(path.split('/').map(String::toInt)),
        className = className,
        viewId = "com.immomo.momo:id/$id",
        text = text,
        contentDescription = null,
        bounds = ScreenRect(0, 0, 720, 1600),
        visible = true,
        enabled = true,
        checkable = false,
        checked = false,
        clickable = clickable,
        longClickable = false,
        scrollable = scrollable,
        editable = false,
        selected = selected,
        focused = false,
        childCount = 1,
        packageName = PACKAGE
    )

    private fun node(
        path: String,
        viewId: String,
        clickable: Boolean = false,
        selected: Boolean = false
    ) = AccessibilityNodeSnapshot(
        path = NodePath(path.split('/').map(String::toInt)),
        className = if (viewId.endsWith("fl_bubble_container")) "android.widget.RelativeLayout" else "android.widget.FrameLayout",
        viewId = viewId,
        text = null,
        contentDescription = null,
        bounds = ScreenRect(0, 100, 144, 214),
        visible = true,
        enabled = true,
        checkable = false,
        checked = false,
        clickable = clickable,
        longClickable = false,
        scrollable = false,
        editable = false,
        selected = selected,
        focused = false,
        childCount = 1,
        packageName = PACKAGE
    )

    private companion object {
        const val PACKAGE = "com.immomo.momo"
    }
}


class MomoIdentityVerificationResultTest {
    @Test
    fun verified_requires_platform_confidence_and_contact_id() {
        assertEquals(
            MomoIdentityVerificationResult.IDENTITY_VERIFIED,
            classifyMomoIdentityVerification(
                ContactIdentityConfidence.PLATFORM_ID_VERIFIED,
                "contact-1"
            )
        )
    }

    @Test
    fun non_verified_confidence_is_retryable_without_explicit_conflict() {
        assertEquals(
            MomoIdentityVerificationResult.IDENTITY_RETRYABLE,
            classifyMomoIdentityVerification(
                ContactIdentityConfidence.UNRESOLVED,
                null
            )
        )
    }

    @Test
    fun explicit_terminal_categories_have_priority() {
        assertEquals(
            MomoIdentityVerificationResult.IDENTITY_CONFLICT,
            classifyMomoIdentityVerification(null, null, explicitIdentityConflict = true)
        )
        assertEquals(
            MomoIdentityVerificationResult.IDENTITY_USER_STOPPED,
            classifyMomoIdentityVerification(null, null, userStopped = true)
        )
        assertEquals(false, MomoIdentityVerificationResult.IDENTITY_RETRYABLE.isTerminalFailure())
        assertEquals(true, MomoIdentityVerificationResult.IDENTITY_CONFLICT.isTerminalFailure())
        assertEquals(true, MomoIdentityVerificationResult.IDENTITY_USER_STOPPED.isTerminalFailure())
    }
}

class MomoNodeTreeCapturePriorityPolicyTest {
    @Test
    fun receivedGreetingsListAndCardAreKeyPages() {
        assertEquals(
            NodeTreeCapturePriority.KEY_PAGE,
            MomoNodeTreeCapturePriorityPolicy.classify(MomoSayHiPageContract.LIST_ACTIVITY)
        )
        assertEquals(
            NodeTreeCapturePriority.KEY_PAGE,
            MomoNodeTreeCapturePriorityPolicy.classify(MomoSayHiPageContract.CARD_ACTIVITY)
        )
    }

    @Test
    fun profileAndChatDetailAreKeyPages() {
        assertEquals(
            NodeTreeCapturePriority.KEY_PAGE,
            MomoNodeTreeCapturePriorityPolicy.classify(
                "com.immomo.momo.personalprofile.presentation.activity.PersonalProfileActivityK"
            )
        )
        assertEquals(
            NodeTreeCapturePriority.KEY_PAGE,
            MomoNodeTreeCapturePriorityPolicy.classify(MomoChatPageContract.CHAT_DETAIL_ACTIVITY)
        )
        assertEquals(
            NodeTreeCapturePriority.KEY_PAGE,
            MomoNodeTreeCapturePriorityPolicy.classify(
                MomoChatPageContract.MAIN_ACTIVITY,
                MomoChatPageType.CHAT_DETAIL_CANDIDATE
            )
        )
    }

    @Test
    fun ordinaryMainActivityListUsesStandardQuota() {
        assertEquals(
            NodeTreeCapturePriority.STANDARD,
            MomoNodeTreeCapturePriorityPolicy.classify(MomoChatPageContract.MAIN_ACTIVITY, MomoChatPageType.CHAT_LIST)
        )
    }
}

class R05AvatarTransactionMigrationTest {

    @Test fun callbackIsNotProfileProofAndLateResultsCannotReleaseNewCapture() {
        val repo = SharedIdentityCaptureRepository()
        val state = MomoInboxIdentityCaptureState(ContactIdentityManager(repo) { "fixture" })
        val row = InboxIdentityRowAnchor(1, listOf(0, 1), "Fixture", ScreenRect(0, 0, 100, 100))
        val key = row.opaqueKey()
        val log: (String) -> Unit = {}
        val first = PendingInboxIdentityCapture(row, InboxIdentityCaptureStage.AVATAR_TAP_PENDING, 100L, 5000L)
        assertNull(state.checkCaptureAdmission(key, log))
        assertNull(state.registerCapture(key, first, log))
        assertEquals(ContactIdentityCaptureRequestResult.IN_PROGRESS, state.checkCaptureAdmission(key, log))
        first.transitionAvatarClickState(MomoAvatarClickTransactionState.AVATAR_COMPLETED, "illegal", log)
        assertEquals(MomoAvatarClickTransactionState.AVATAR_CLICK_PREPARING, first.avatarClickState)
        listOf(MomoAvatarClickTransactionState.AVATAR_PAGE_READING,
            MomoAvatarClickTransactionState.AVATAR_LOCATING,
            MomoAvatarClickTransactionState.AVATAR_IDENTITY_VERIFYING,
            MomoAvatarClickTransactionState.AVATAR_CLICKING).forEach {
            first.transitionAvatarClickState(it, "fixture", log)
        }
        state.applyAvatarGestureResult(first, GestureExecutionStatus.COMPLETED, log)
        assertEquals(InboxIdentityCaptureStage.WAITING_PROFILE, first.stage)
        assertEquals(MomoAvatarClickTransactionState.AVATAR_ENTRY_VERIFYING, first.avatarClickState)
        assertFalse(first.profileEntryVerified)
        assertFalse(first.profileReadCompleted)
        assertNull(first.platformUserId)
        state.releaseAvatarCaptureAfterProfileMiss(first, MomoAvatarClickFailureReason.PROFILE_PAGE_NOT_CONFIRMED, log)
        assertNull(state.pendingInboxIdentityCapture)
        assertFalse(key in state.failedInboxIdentityCaptureKeys)
        val second = PendingInboxIdentityCapture(row, InboxIdentityCaptureStage.AVATAR_TAP_PENDING, 200L, 5000L)
        assertNull(state.registerCapture(key, second, log))
        state.applyAvatarGestureResult(first, GestureExecutionStatus.REJECTED, log)
        state.releaseIfCurrent(first)
        assertSame(second, state.pendingInboxIdentityCapture)
        state.applyAvatarGestureResult(second, GestureExecutionStatus.DEFERRED, log)
        assertNull(state.pendingInboxIdentityCapture)
        assertEquals(MomoAvatarClickTransactionState.AVATAR_RETRY_WAITING, second.avatarClickState)
        assertNull(state.checkCaptureAdmission(key, log))
        assertEquals(0, repo.contacts.size)
    }

    @Test fun cacheAdmissionAndReturnSignalsStayIndependentOfProfileGesture() {
        val state = MomoInboxIdentityCaptureState(ContactIdentityManager(SharedIdentityCaptureRepository()) { "fixture" })
        val row = InboxIdentityRowAnchor(1, listOf(0, 1), "Fixture", ScreenRect(0, 0, 100, 100))
        val key = row.opaqueKey()
        val log: (String) -> Unit = {}
        state.invalidateCachedIdentity(key, MomoIdentityVerificationResult.IDENTITY_RETRYABLE, log)
        assertNull(state.checkCaptureAdmission(key, log))
        state.invalidateCachedIdentity(key, MomoIdentityVerificationResult.IDENTITY_CONFLICT, log)
        assertEquals(ContactIdentityCaptureRequestResult.REJECTED, state.checkCaptureAdmission(key, log))
        state.cancelObservedCapture(key)
        assertNull(state.checkCaptureAdmission(key, log))
        val target = ObservedDetailIdentityAnchor("Fixture", WindowRef("fixture", "Chat", 7L, 21), 8L, "visit")
        val pending = PendingInboxIdentityCapture(target, InboxIdentityCaptureStage.WAITING_LIST_RETURN, 100L, 5000L)
        val targetKey = target.opaqueKey()
        assertNull(state.registerCapture(targetKey, pending, log))
        assertTrue(state.hasObservedCapture(targetKey))
        // The atomic owner must not publish a return without verified navigation.
        state.completePendingInboxIdentityBinding(pending, false, log, returnedToOriginalChat = false)
        assertFalse(state.hasObservedReturn(targetKey))
        val returned = PendingInboxIdentityCapture(target, InboxIdentityCaptureStage.WAITING_LIST_RETURN, 200L, 5000L)
        assertNull(state.registerCapture(targetKey, returned, log))
        returned.platformUserId = "fixture-platform"
        state.completePendingInboxIdentityBinding(returned, true, log, returnedToOriginalChat = true)
        assertFalse(state.hasReturnReinspection())
        assertTrue(state.consumeObservedReturn(targetKey))
        assertFalse(state.consumeObservedReturn(targetKey))
    }
}

class R05InboxIdentityStateTest {

    @Test fun rowIdentityAndObservedDetailHaveSeparateCacheScopeAndLateCompletionIsIgnored() {
        val repository = SharedIdentityCaptureRepository()
        var next = 0
        val state = MomoInboxIdentityCaptureState(ContactIdentityManager(repository) { "fixture-${++next}" })
        val logs = mutableListOf<String>()
        val row = InboxIdentityRowAnchor(1, listOf(0, 1), "Fixture", ScreenRect(0, 0, 100, 100))
        val first = PendingInboxIdentityCapture(row, InboxIdentityCaptureStage.WAITING_LIST_RETURN, 100L, 5000L)
        first.platformUserId = "fixture-platform-1"
        state.pendingInboxIdentityCapture = first
        state.completePendingInboxIdentityBinding(first, true, logs::add)
        assertNull(state.pendingInboxIdentityCapture)
        assertEquals("fixture-platform-1", state.verifiedInboxIdentityByAnchor[row.opaqueKey()])
        assertNotNull(state.completedInboxIdentityOutcomes[row.opaqueKey()]?.verifiedIdentity)
        val observed = ObservedDetailIdentityAnchor("Fixture", WindowRef("fixture", "Chat", 7L, 21), 8L, "visit")
        val second = PendingInboxIdentityCapture(observed, InboxIdentityCaptureStage.WAITING_LIST_RETURN, 200L, 5000L)
        second.platformUserId = "fixture-platform-2"
        state.pendingInboxIdentityCapture = second
        state.completePendingInboxIdentityBinding(first, true, logs::add)
        assertSame(second, state.pendingInboxIdentityCapture)
        assertEquals(1, logs.size)
        state.completePendingInboxIdentityBinding(second, true, logs::add)
        assertNotNull(state.completedInboxIdentityOutcomes[observed.opaqueKey()]?.verifiedIdentity)
        assertEquals(setOf(row.opaqueKey()), state.verifiedInboxIdentityByAnchor.keys)
        assertEquals(2, repository.contacts.size)
        assertTrue(logs.none { it.contains("fixture-platform-") })
        state.resetForRun()
        assertTrue(state.verifiedInboxIdentityByAnchor.isEmpty())
        assertTrue(state.completedInboxIdentityOutcomes.isEmpty())
        assertEquals(2, repository.contacts.size)
    }

    @Test fun missingIdRemainsRetryableAndRunResetClearsOnlyTransientState() {
        val repo = SharedIdentityCaptureRepository()
        val state = MomoInboxIdentityCaptureState(ContactIdentityManager(repo) { "fixture" })
        val row = InboxIdentityRowAnchor(1, listOf(0, 1), "Fixture", ScreenRect(0, 0, 100, 100))
        val key = row.opaqueKey()
        val pending = PendingInboxIdentityCapture(row, InboxIdentityCaptureStage.WAITING_PROFILE, 100L, 5000L)
        state.pendingInboxIdentityCapture = pending
        state.completePendingInboxIdentityBinding(pending, false, {})
        assertNull(state.pendingInboxIdentityCapture)
        assertFalse(key in state.failedInboxIdentityCaptureKeys)
        assertFalse(key in state.completedInboxIdentityOutcomes)
        assertFalse(key in state.verifiedInboxIdentityByAnchor)
        assertEquals(0, repo.contacts.size)
        fun publishRowReturnReceipt() {
            val returned = PendingInboxIdentityCapture(row, InboxIdentityCaptureStage.WAITING_LIST_RETURN, 200L, 5000L)
            assertNull(state.registerCapture(key, returned, {}))
            state.completePendingInboxIdentityBinding(returned, false, {}, returnedToOriginalChat = true)
        }
        publishRowReturnReceipt()
        assertTrue(state.consumeIdentityReturnReinspectionRequest())
        assertFalse(state.consumeIdentityReturnReinspectionRequest())
        publishRowReturnReceipt()
        state.observedDetailIdentityReturnKey = key
        state.pendingInboxIdentityCapture = pending
        state.loggedInboxIdentityFailureKeys.add("fixture")
        state.resetForRun()
        assertFalse(state.consumeIdentityReturnReinspectionRequest())
        assertNull(state.observedDetailIdentityReturnKey)
        assertNull(state.pendingInboxIdentityCapture)
        assertTrue(state.loggedInboxIdentityFailureKeys.isEmpty())
        state.completePendingInboxIdentityBinding(pending, true, { error("late result delivered") })
        assertTrue(state.completedInboxIdentityOutcomes.isEmpty())
    }
}

class MomoFreedomAlbumInspectorTest {
    private val pkg = "com.immomo.momo"
    private val window = WindowRef(pkg, "AlbumActivity", 10L, 3)
    private val selectBounds = ScreenRect(400, 280, 450, 330)
    private val finishBounds = ScreenRect(500, 170, 680, 240)
    private val gridBounds = ScreenRect(0, 260, 720, 1550)
    private val itemBounds = ScreenRect(240, 265, 480, 500)
    private val nodes = listOf(
        node("tv_navigation", "android.widget.TextView", listOf(0)),
        node("tab_title", "android.widget.TextView", listOf(1), text = "Freedom"),
        node("finish", "android.widget.TextView", listOf(2), finishBounds, "发送", true),
        node("rl_recycler", "androidx.recyclerview.widget.RecyclerView", listOf(3), gridBounds),
        node("item_layout", "android.widget.FrameLayout", listOf(3, 0), ScreenRect(3, 265, 237, 500), clickable = true),
        node("take_photo", "android.widget.ImageView", listOf(3, 0, 0), ScreenRect(3, 265, 237, 500), clickable = true),
        node("item_layout", "android.widget.FrameLayout", listOf(3, 1), itemBounds),
        node("iv_item_image", "android.widget.ImageView", listOf(3, 1, 0), itemBounds, clickable = true),
        node("iv_item_select", "android.view.View", listOf(3, 1, 1), selectBounds, clickable = true)
    )

    @Test
    fun ownedStepsResolveUniqueSelectionAndExactSendTargets() {
        val before = snapshot(nodes)
        assertEquals(selectBounds, MomoFreedomAlbumInspector.ownedSelectionTarget(before, pkg)?.second)
        assertEquals(selectBounds, MomoFreedomAlbumInspector.ownedUnselectedTarget(before, pkg)?.second)
        val after = nodes.map { if (it.viewId.endsWith(":id/finish")) it.copy(text = "发送（1)") else it }
        assertEquals(finishBounds, MomoFreedomAlbumInspector.ownedSendTarget(snapshot(after), pkg)?.bounds)
        val moreThanOneSelected = after.map {
            if (it.viewId.endsWith(":id/finish")) it.copy(text = "发送(2)") else it
        }
        assertNull(MomoFreedomAlbumInspector.ownedSendTarget(snapshot(moreThanOneSelected), pkg))
    }

    @Test
    fun ownedTargetsRejectWrongAlbumIncompleteTreesAndMalformedSelectionCount() {
        assertNull(MomoFreedomAlbumInspector.ownedSelectionTarget(snapshot(nodes.map {
            if (it.viewId.endsWith(":id/tab_title")) it.copy(text = "相册") else it
        }), pkg))
        assertNull(MomoFreedomAlbumInspector.ownedSelectionTarget(snapshot(nodes).copy(truncated = true), pkg))
        assertNull(MomoFreedomAlbumInspector.ownedSelectionTarget(snapshot(nodes).copy(timeBudgetExceeded = true), pkg))
        assertNull(MomoFreedomAlbumInspector.ownedSelectionTarget(snapshot(nodes).copy(window = window.copy(windowId = -1)), pkg))
        val malformed = nodes.map {
            if (it.viewId.endsWith(":id/finish")) it.copy(text = "发送(1)其他") else it
        }
        assertNull(MomoFreedomAlbumInspector.ownedSendTarget(snapshot(malformed), pkg))
    }

    @Test
    fun ownedStepsRequireOnlyCurrentActionTargetNotGridOrOtherControls() {
        val title = nodes[1]
        val select = nodes.last()
        val finish = nodes[2].copy(text = "发送(1)")
        assertEquals(selectBounds, MomoFreedomAlbumInspector.ownedSelectionTarget(
            snapshot(listOf(title, select)), pkg)?.second)
        assertEquals(finishBounds, MomoFreedomAlbumInspector.ownedSendTarget(
            snapshot(listOf(title, finish)), pkg)?.bounds)
        assertNull(MomoFreedomAlbumInspector.ownedSelectionTarget(
            snapshot(listOf(title, select, select.copy(path = NodePath(listOf(9))))), pkg))
        assertNull(MomoFreedomAlbumInspector.ownedSendTarget(snapshot(listOf(title, finish.copy(text = "发送(2)"))), pkg))
        assertNull(MomoFreedomAlbumInspector.ownedSendTarget(snapshot(listOf(title, finish.copy(text = "发送(1)其他"))), pkg))
        assertNull(MomoFreedomAlbumInspector.ownedSendTarget(snapshot(listOf(title.copy(text = "相册"), finish)), pkg))
        assertNull(MomoFreedomAlbumInspector.ownedSelectionTarget(snapshot(listOf(title, select.copy(clickable = false))), pkg))
        assertNull(MomoFreedomAlbumInspector.ownedSelectionTarget(snapshot(listOf(title, select)).copy(window = window.copy(windowId = 8)), pkg))
        assertNull(MomoFreedomAlbumInspector.ownedSelectionTarget(snapshot(listOf(title, select)).copy(timeBudgetExceeded = true), pkg))
    }

    private fun snapshot(nodes: List<AccessibilityNodeSnapshot>) =
        AccessibilityTreeSnapshot(window, nodes, nodes.size, false, textCapture = NodeTextCapture.EPHEMERAL)

    private fun node(id: String, cls: String, path: List<Int>, bounds: ScreenRect = ScreenRect(10, 10, 150, 100),
                     text: String? = null, clickable: Boolean = false) = AccessibilityNodeSnapshot(
        path = NodePath(path), className = cls, viewId = "$pkg:id/$id", text = text, contentDescription = null,
        bounds = bounds, visible = true, enabled = true, checkable = false, checked = false,
        clickable = clickable, longClickable = false, scrollable = false, editable = false,
        selected = false, focused = false, childCount = 0, packageName = pkg, windowId = window.windowId
    )
}

private class SharedIdentityCaptureRepository : ConversationRepository {
    val contacts = LinkedHashMap<String, ContactProfile>()
    override fun findContactsByIdentityKeyHash(identityKeyHash: String) =
        contacts.values.filter { it.identityKeyHash == identityKeyHash }
    override fun upsertContact(profile: ContactProfile) { contacts[profile.contactId] = profile }
    override fun persistMessages(contactId: String, conversationId: String,
        identityConfidence: String, capturedAtMillis: Long, messages: List<ConversationMessageInput>) =
        MessageStoreResult()
    override fun contactsSnapshot() = contacts.values.toList()
    override fun messagesForContact(contactId: String): List<StoredConversationMessage> = emptyList()
}
