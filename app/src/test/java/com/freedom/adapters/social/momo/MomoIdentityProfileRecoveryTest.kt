package com.freedom.adapters.social.momo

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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Shared adapter policy regression for G-PRIVATE and G-GREETINGS identity acquisition. */
class MomoIdentityProfileRecoveryTest {
    private val window = WindowRef("com.immomo.momo", "ProfileActivity", 6L, 2104)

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
        val retry = begin()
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
