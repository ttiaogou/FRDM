package com.freedom.adapters.social.momo

import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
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

        assertEquals(ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED, result(GestureExecutionStatus.REJECTED, "rejected", 1000L))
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
        assertEquals(ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED,
            policy.classifySubmission(GestureSubmission.REJECTED, false))
        assertEquals(ProfileScrollOutcome.UNKNOWN,
            policy.classifySubmission(GestureSubmission.REJECTED, true))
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
}
