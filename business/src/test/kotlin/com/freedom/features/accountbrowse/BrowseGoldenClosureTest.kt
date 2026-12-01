package com.freedom.features.accountbrowse

import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.features.accountbrowse.ports.ImageSequencePosition
import com.freedom.features.accountbrowse.ports.BrowsePageEvidence
import com.freedom.features.accountbrowse.ports.BrowsePageKind
import com.freedom.core.runtime.PageRuntimeLifecycle
import com.freedom.core.runtime.PageRuntimeSessionState
import com.freedom.core.runtime.RunMode
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.TaskScheduler
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import com.freedom.core.runtime.UiWriteAuthorization
import com.freedom.core.runtime.UiWriteScope
import com.freedom.features.recovery.RecoveryTransactionState
import com.freedom.features.recovery.UnifiedRecoveryTransactionManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The single primary business entry for the browse/detail/return closure. */
class BrowseGoldenClosureTest {
    @Test
    fun readsObjectPagesImagesConfirmsReturnAndContinuesNextObject() {
        val trace = mutableListOf<String>()
        trace += "TARGET:opened"
        trace += "DETAIL:confirmed"

        val paging = ImagePagingProgress(
            fingerprint = "image-visit",
            plan = ImageBrowsePlan(ImageSequencePosition(5, 9), ImageSwipeDirection.LEFT, 2),
            deadlineAt = 100
        )
        assertEquals(ImagePagingProgress.Decision.READY, paging.observe(ImageSequencePosition(5, 9), 1))
        val awaitingFirst = paging.copy(awaitingVerification = true)
        assertEquals(ImagePagingProgress.Decision.WAIT, awaitingFirst.observe(null, 2))
        assertEquals(ImagePagingProgress.Decision.WAIT, awaitingFirst.observe(ImageSequencePosition(5, 9), 2))
        assertEquals(ImagePagingProgress.Decision.FINISH, awaitingFirst.observe(ImageSequencePosition(7, 9), 2))
        val first = awaitingFirst.markVerified(200)
        assertEquals(ImagePagingProgress.Decision.READY, first.observe(ImageSequencePosition(6, 9), 3))
        val awaitingSecond = first.copy(awaitingVerification = true)
        assertEquals(ImagePagingProgress.Decision.VERIFIED,
            awaitingSecond.observe(ImageSequencePosition(7, 9), 4))
        val second = awaitingSecond.markVerified(300)
        assertEquals(2, second.confirmedSwipes)
        assertTrue(second.finished)
        assertEquals(ImagePagingProgress.Decision.FINISH,
            second.observe(ImageSequencePosition(7, 9), 4))
        assertEquals(ImagePagingProgress.Decision.FINISH, awaitingFirst.observe(null, 100))
        trace += "IMAGES:2-confirmed"

        // Back is considered complete only after the original feed position is visible again.
        trace += "BACK:returned-to-feed"
        val wrongPosition = FeedReturnStability.update("", 0, "feed-wrong-position", true, false, 2)
        val wrongPositionDecision = FeedReturnVerificationPolicy.decide(
            true, true, false, wrongPosition.isStable, false
        )
        assertEquals(FeedReturnVerificationPolicy.Decision.WAIT, wrongPositionDecision)
        val nextObjectBeforeReturn = if (wrongPositionDecision == FeedReturnVerificationPolicy.Decision.RESTORED)
            "next-object" else null
        assertEquals(null, nextObjectBeforeReturn)
        val firstFeedSample = FeedReturnStability.update("", 0, "feed-a", true, true, 2)
        val unstableReturnDecision = FeedReturnVerificationPolicy.decide(
            true, true, true, firstFeedSample.isStable, false
        )
        assertEquals(FeedReturnVerificationPolicy.Decision.WAIT, unstableReturnDecision)
        assertEquals(null, if (unstableReturnDecision == FeedReturnVerificationPolicy.Decision.RESTORED)
            "next-object" else null)
        val stableAgain = FeedReturnStability.update(
            firstFeedSample.lastSnapshot, firstFeedSample.stableSamples, "feed-a", true, true, 2
        )
        val returned = FeedReturnVerificationPolicy.decide(true, true, true, stableAgain.isStable, false)
        assertEquals(FeedReturnVerificationPolicy.Decision.RESTORED, returned)
        val nextObject = if (returned == FeedReturnVerificationPolicy.Decision.RESTORED) "next-object" else null
        trace += "CONTINUE:$nextObject"

        assertEquals(
            listOf("TARGET:opened", "DETAIL:confirmed", "IMAGES:2-confirmed",
                "BACK:returned-to-feed", "CONTINUE:next-object"),
            trace
        )
        verifyInterruptedImageAndFinalWriteRecovery()
    }

    /** Real Runtime and final authorization barrier; only platform evidence is synthetic. */
    private fun verifyInterruptedImageAndFinalWriteRecovery() {
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask {}
        }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val lease = requireNotNull(tasks.tryAcquire("ACCOUNT_BROWSE", 1L))
        val route = PageRuntimeSessionState(1L, lease.taskId, RunMode.ACCOUNT_BROWSE, PageRuntimeLifecycle.READY)
        val diagnostics = mutableListOf<RunDiagnosticInput>()
        val manager = UnifiedRecoveryTransactionManager({ 1L }, onDiagnosticLog = { diagnostics.add(it) })
        var touch = false
        var actions = 0
        val noAction: () -> Unit = { error("Unexpected browse phase action") }
        val runtime = AccountBrowseRuntime(
            scheduler = scheduler, canScheduleStep = { true }, isSessionEnabled = { true },
            isTouchActive = { touch }, targetPackage = { "pkg" }, onResetSession = {},
            actions = AccountBrowseRuntime.Actions(
                waitForDynamicTab = noAction, verifyNavigationAction = noAction,
                refreshDynamicFeed = noAction, verifyDynamicFeedRefresh = noAction,
                waitForFeedStable = noAction, runFirstSwipeCountdown = noAction,
                performFeedScroll = noAction, verifyInitialSwipe = noAction,
                openVisibleFeedCard = noAction, checkDetailPageLoaded = noAction,
                returnFromDetailPage = { actions++ }, waitForImageBrowserReturn = noAction,
                waitForDetailRestabilize = noAction, checkFeedListReturned = noAction
            ), currentRunGeneration = { 1L }, recoveryTransactionManager = manager
        )
        runtime.transitionTo(AccountBrowsePhase.DETAIL_DWELL)
        runtime.session.sourceFingerprint = "source-feed"
        val original = BrowsePageEvidence("pkg", "ImageActivity", BrowsePageKind.IMAGE_VIEWER,
            "original-image-window", 100, "verified", windowId = 21)
        runtime.session.detailFingerprint = original.fingerprint
        val pending = ImagePagingProgress(
            original.fingerprint, ImageBrowsePlan(ImageSequencePosition(5, 9), ImageSwipeDirection.LEFT, 2),
            awaitingVerification = true, deadlineAt = 100L
        )
        runtime.session.imagePagingProgress = pending
        val gate = UiWriteAuthorization(tasks, { 1L }, { RunMode.ACCOUNT_BROWSE }) {
            route.takeUnless { runtime.isRecoveryWriteBlocked() }
        }
        val scopes = listOf(UiWriteScope.BROWSE_NODE_ACTION, UiWriteScope.GLOBAL_NAVIGATION,
            UiWriteScope.AUTONOMOUS_GESTURE)
        var writes = 0
        fun blocked() {
            for (scope in scopes) {
                assertFalse(gate.permits(scope))
                assertNull(gate.withBoundAuthorizedWrite(scope, lease) { writes++ })
                assertNull(gate.withAuthorizedWrite(scope) { writes++ })
            }
            runtime.performStep()
            assertEquals(0, actions)
            assertEquals(0, writes)
        }
        assertTrue(gate.permits(UiWriteScope.AUTONOMOUS_GESTURE))
        val unknown = original.copy(pageKind = BrowsePageKind.UNKNOWN, confidence = 0, reason = "OBSCURED")
        assertEquals(RecoveryTransactionState.RECOVERING, runtime.observeRecoveryPage(unknown))
        val decision = diagnostics.single { it.result == "RECOVERY_ROUTE_SELECTED" }
        assertEquals("DETAIL_DWELL", decision.previousState)
        assertEquals("OBSCURED", decision.reason)
        assertTrue(decision.inputOriginEvidence.orEmpty().contains("imagePending=true"))
        blocked() // lease and READY route still exist, but final mutation must not execute
        assertFalse(runtime.observeDetailFingerprintReadOnly(original, true, 100L, 1000L))
        blocked()
        assertFalse(runtime.observeDetailFingerprintReadOnly(original, false, 100L, 1000L))
        assertFalse(runtime.observeDetailFingerprintReadOnly(original, true, 100L, 1000L))
        blocked()
        assertEquals(pending, runtime.session.imagePagingProgress)
        assertFalse(diagnostics.any { it.result == "IMAGE_VERIFICATION_REARMED" })
        assertTrue(runtime.observeDetailFingerprintReadOnly(original, true, 100L, 1000L))
        assertTrue(diagnostics.any { it.result == "IMAGE_VERIFICATION_REARMED" && it.traceId == decision.traceId })
        assertEquals(RecoveryTransactionState.ACTIVE, runtime.recoveryState())
        val recovered = requireNotNull(runtime.session.imagePagingProgress)
        assertTrue(recovered.awaitingVerification)
        assertEquals(0, recovered.confirmedSwipes)
        assertEquals(1100L, recovered.deadlineAt)
        assertEquals(ImagePagingProgress.Decision.WAIT, recovered.observe(null, 1001L))
        assertEquals(ImagePagingProgress.Decision.WAIT, recovered.observe(ImageSequencePosition(5, 9), 1001L))
        assertEquals(ImagePagingProgress.Decision.VERIFIED, recovered.observe(ImageSequencePosition(6, 9), 1002L))
        val first = runtime.markImagePagingVerified(recovered, 1200L)
        assertTrue(diagnostics.any { it.result == "IMAGE_SWIPE_CONFIRMED" && it.traceId == decision.traceId })
        assertEquals(1, first.confirmedSwipes)
        assertEquals(ImagePagingProgress.Decision.READY, first.observe(ImageSequencePosition(6, 9), 1003L))
        assertEquals(ImagePagingProgress.Decision.FINISH, recovered.observe(ImageSequencePosition(7, 9), 1002L))
        assertEquals(first, runtime.session.imagePagingProgress)
        for (scope in scopes) {
            assertTrue(gate.permits(scope))
            assertEquals(true, gate.withBoundAuthorizedWrite(scope, lease) { true })
        }
        runtime.performStep()
        assertEquals(1, actions)
        touch = true
        assertFalse(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
        touch = false

        // An identical index in a different image window is not proof of the original media.
        runtime.observeRecoveryPage(unknown)
        val other = original.copy(fingerprint = "different-image-window", windowId = 22)
        assertFalse(runtime.observeDetailFingerprintReadOnly(other, true, 100L, 2000L))
        assertTrue(runtime.observeDetailFingerprintReadOnly(other, true, 100L, 2000L))
        assertEquals(first, runtime.session.imagePagingProgress)
        assertEquals(first, first.resumeVerificationAfterRecovery(other.fingerprint, 2100L))

        // A genuine feed return still needs the existing position verifier.
        runtime.observeRecoveryPage(unknown)
        val feed = original.copy(pageKind = BrowsePageKind.DYNAMIC_FEED, fingerprint = "feed-return")
        assertFalse(runtime.observeDynamicFeedFingerprintReadOnly("stable-feed", feed, true))
        assertFalse(gate.permits(UiWriteScope.AUTONOMOUS_GESTURE))
        assertTrue(runtime.observeDynamicFeedFingerprintReadOnly("stable-feed", feed, true))
        assertTrue(runtime.canResumeFeedReturn(feed, true))
        assertFalse(runtime.canResumeFeedReturn(feed, false))
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_RETURN)
        runtime.session.deadlineAt = Long.MAX_VALUE
        assertFalse(diagnostics.any { it.result == "FEED_POSITION_VERIFIED" })
        assertEquals(FeedReturnVerificationPolicy.Decision.WAIT,
            runtime.observeFeedReturn("wrong-position", true, false, 2))
        assertEquals(FeedReturnVerificationPolicy.Decision.WAIT,
            runtime.observeFeedReturn("original-position", true, true, 2))
        assertFalse(diagnostics.any { it.result == "FEED_POSITION_VERIFIED" })
        assertEquals(FeedReturnVerificationPolicy.Decision.RESTORED,
            runtime.observeFeedReturn("original-position", true, true, 2))
        assertTrue(diagnostics.any { it.result == "FEED_POSITION_VERIFIED" && it.traceId == decision.traceId })
    }
}
