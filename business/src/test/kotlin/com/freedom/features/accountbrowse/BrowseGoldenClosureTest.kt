Warning: truncated output (original token count: 33080)
Total output lines: 3048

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
import org.junit.Assert.assertNotSame
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import com.freedom.core.accessibility.events.AccessibilityEventType
import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.accessibility.events.AccessibilitySourceSnapshot
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.features.accountbrowse.ports.ImageIndexReadResult
import com.freedom.features.accountbrowse.ports.ImageIndexUnavailableReason
import kotlin.random.Random
import com.freedom.features.accountbrowse.ports.AccountBrowseCheckpoint
import com.freedom.features.accountbrowse.ports.AccountBrowseCheckpointRepository
import com.freedom.features.recovery.RecoveryCheckpoint
import com.freedom.features.recovery.RecoveryScheduleRepository
import com.freedom.features.recovery.RecoveryScheduleSnapshot

private class ManualTaskScheduler : TaskScheduler {
    data class Entry(
        val delayMillis: Long,
        val callback: () -> Unit,
        var cancelled: Boolean = false
    )

    val tasks = mutableListOf<Entry>()

    override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
        val entry = Entry(delayMillis, task)
        tasks += entry
        return ScheduledTask { entry.cancelled = true }
    }

    fun run(index: Int, evenIfCancelled: Boolean = false) {
        val entry = tasks[index]
        if (!entry.cancelled || evenIfCancelled) entry.callback()
    }
}

/** The single primary business entry for the browse/detail/return closure. */
class BrowseGoldenClosureTest {
    @Test
    fun target_mismatch_is_not_authorized_for_dynamic_recovery() {
        val recovery = DynamicPageRecovery(
            scheduler = object : TaskScheduler {
                override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask { }
            },
            targetPackage = { "com.immomo.momo" },
            currentRunGeneration = { 1L }
        )

        assertEquals(
            RecoveryTransactionState.RECOVERING,
            recovery.observePage(
                BrowsePageEvidence(
                    packageName = "other.package",
                    activityClass = "OtherActivity",
                    pageKind = BrowsePageKind.DYNAMIC_FEED,
                    fingerprint = "other-feed",
                    confidence = 100,
                    reason = "wrong_target"
                )
            )
        )
    }

    @Test
    fun readsObjectPagesImagesConfirmsReturnAndContinuesNextObject() {
        val paging = ImagePagingProgress(
            fingerprint = "image-visit",
            plan = ImageBrowsePlan(ImageSequencePosition(5, 9), ImageSwipeDirection.LEFT, 2),
            deadlineAt = 100
        )
        assertEquals(ImagePagingProgress.Decision.READY, paging.observe(ImageSequencePosition(5, 9), 1))
        val awaitingFirst = paging.copy(awaitingVerification = true)
        assertEquals(ImagePagingProgress.Decision.WAIT, awaitingFirst.observe(null, 2))
        assertEquals(ImagePagingProgress.Decision.WAIT, awaitingFirst.observe(ImageSequencePosition(5, 9), 2))
        assertEquals(ImagePagingProgress.Decision.VERIFIED, awaitingFirst.observe(ImageSequencePosition(6, 9), 2))
        val first = awaitingFirst.markVerified(200)
        assertEquals(ImagePagingProgress.Decision.READY, first.observe(ImageSequencePosition(6, 9), 3))
        val awaitingSecond = first.copy(awaitingVerification = true)
        assertEquals(ImagePagingProgress.Decision.WAIT, awaitingSecond.observe(ImageSequencePosition(6, 9), 4))
        assertEquals(ImagePagingProgress.Decision.VERIFIED,
            awaitingSecond.observe(ImageSequencePosition(7, 9), 4))
        val second = awaitingSecond.markVerified(300)
        assertEquals(2, second.confirmedSwipes)
        assertTrue(second.finished)
        assertEquals(ImagePagingProgress.Decision.FINISH,
            second.observe(ImageSequencePosition(7, 9), 4))
        assertEquals(ImagePagingProgress.Decision.FINISH, awaitingFirst.observe(null, 100))

        // Back is considered complete only after the original feed position is visible again.
        val wrongPosition = FeedReturnStability.update("", 0, "feed-wrong-position", true, false, 2)
        val wrongPositionDecision = FeedReturnVerificationPolicy.decide(
            true, true, false, wrongPosition.isStable, false
        )
        assertEquals(FeedReturnVerificationPolicy.Decision.WAIT, wrongPositionDecision)
        // Fresh position and page identity must independently veto stale stability evidence.
        assertEquals(FeedReturnVerificationPolicy.Decision.WAIT,
            FeedReturnVerificationPolicy.decide(true, true, false, true, false))
        assertEquals(FeedReturnVerificationPolicy.Decision.PAUSE_POSITION_UNCONFIRMED,
            FeedReturnVerificationPolicy.decide(true, true, false, true, true))
        assertEquals(FeedReturnVerificationPolicy.Decision.PAUSE_POSITION_UNCONFIRMED,
            FeedReturnVerificationPolicy.decide(true, true, false, false, true))
        assertEquals(FeedReturnVerificationPolicy.Decision.WAIT,
            FeedReturnVerificationPolicy.decide(true, false, true, true, false))
        assertEquals(FeedReturnVerificationPolicy.Decision.PAUSE_NOT_FEED_PAGE,
            FeedReturnVerificationPolicy.decide(true, false, true, true, true))
        assertEquals(FeedReturnVerificationPolicy.Decision.WAIT,
            FeedReturnVerificationPolicy.decide(false, true, true, true, false))
        assertEquals(FeedReturnVerificationPolicy.Decision.PAUSE_ROOT_UNAVAILABLE,
            FeedReturnVerificationPolicy.decide(false, true, true, true, true))
        assertEquals(FeedReturnVerificationPolicy.Decision.RESTORED,
            FeedReturnVerificationPolicy.decide(true, true, true, true, true))
        val firstFeedSample = FeedReturnStability.update("", 0, "feed-a", true, true, 2)
        val unstableReturnDecision = FeedReturnVerificationPolicy.decide(
            true, true, true, firstFeedSample.isStable, false
        )
        assertEquals(FeedReturnVerificationPolicy.Decision.WAIT, unstableReturnDecision)
        val stableAgain = FeedReturnStability.update(
            firstFeedSample.lastSnapshot, firstFeedSample.stableSamples, "feed-a", true, true, 2
        )
        val returned = FeedReturnVerificationPolicy.decide(true, true, true, stableAgain.isStable, false)
        assertEquals(FeedReturnVerificationPolicy.Decision.RESTORED, returned)

        assertEquals(
            listOf("TARGET:opened:object-1", "DETAIL:confirmed", "IMAGES:3-confirmed",
                "BACK:position-verified", "TARGET:opened:object-2"),
            runProductionBrowseRuntimeClosure()
        )
        verifyInterruptedImageAndFinalWriteRecovery()
    }

    /**
     * The adapter supplies page and image-index observations; AccountBrowseRuntime owns
     * phase dispatch, image progress and the two-sample return decision. The next target
     * is requested only when the Runtime dispatches the next card-open phase.
     */
    private fun runProductionBrowseRuntimeClosure(): List<String> {
        val events = mutableListOf<String>()
        val targets = listOf("object-1", "object-2")
        var targetIndex = 0
        lateinit var runtime: AccountBrowseRuntime
        val noAction: () -> Unit = {}
        runtime = AccountBrowseRuntime(
            scheduler = object : TaskScheduler {
                override fun schedule(delayMillis: Long, task: () -> Unit) = ScheduledTask { }
            },
            canScheduleStep = { true },
            isSessionEnabled = { true },
            isTouchActive = { false },
            targetPackage = { "com.immomo.momo" },
            onResetSession = noAction,
            actions = AccountBrowseRuntime.Actions(
                waitForDynamicTab = noAction,
                verifyNavigationAction = noAction,
                refreshDynamicFeed = noAction,
                verifyDynamicFeedRefresh = noAction,
                waitForFeedStable = noAction,
                runFirstSwipeCountdown = noAction,
                performFeedScroll = noAction,
                verifyInitialSwipe = noAction,
                openVisibleFeedCard = {
                    val target = targets[targetIndex++]
                    events += "TARGET:opened:$target"
                    if (target == "object-1") {
                        runtime.session.sourceFingerprint = "feed-source"
                        runtime.session.sourceSnapshot = "original-feed-position"
                        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD)
                    }
                },
                checkDetailPageLoaded = {
                    events += "DETAIL:confirmed"
                    runtime.session.detailFingerprint = "image-visit"
                    val imagePage = BrowsePageEvidence(
                        packageName = "com.immomo.momo", activityClass = "ImageActivity",
                        pageKind = BrowsePageKind.IMAGE_VIEWER, fingerprint = "image-visit",
                        confidence = 100, reason = "FRESH_READ", windowId = 21
                    )
                    runtime.initializeImagePaging(
                        page = imagePage,
                        readImagePosition = {
                            ImageIndexReadResult.Confirmed(
                                ImageSequencePosition(5, 9), "image-visit",
                                WindowRef("com.immomo.momo", "ImageActivity", 1L, 21)
                            )
                        },
                        navigationActionVerifyTimeoutMs = 100L,
                        addLog = {}
                    )
                    runtime.transitionTo(AccountBrowsePhase.DETAIL_DWELL)
                },
                returnFromDetailPage = {
                    var progress = requireNotNull(runtime.session.imagePagingProgress)
                    val plan = requireNotNull(progress.plan)
                    val delta = if (plan.direction == ImageSwipeDirection.LEFT) 1 else -1
                    while (!progress.finished) {
                        val current = plan.startPosition.current + delta * progress.confirmedSwipes
                        assertEquals(ImagePagingProgress.Decision.READY,
                            progress.observe(ImageSequencePosition(current, plan.startPosition.total), 1L))
                        val pending = progress.copy(awaitingVerification = true)
                        assertEquals(ImagePagingProgress.Decision.WAIT,
                            pending.observe(ImageSequencePosition(current, plan.startPosition.total), 2L))
                        assertEquals(ImagePagingProgress.Decision.VERIFIED,
                            pending.observe(ImageSequencePosition(current + delta, plan.startPosition.total), 2L))
                        progress = runtime.markImagePagingVerified(pending, 3L)
                    }
                    runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_IMAGE_BROWSER_RETURN)
                },
                waitForImageBrowserReturn = {
                    val confirmedSwipes = requireNotNull(runtime.session.imagePagingProgress).confirmedSwipes
                    events += "IMAGES:$confirmedSwipes-confirmed"
                    runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_DETAIL_RESTABILIZE)
                },
                waitForDetailRestabilize = {
                    runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_RETURN)
                },
                checkFeedListReturned = {
                    assertEquals(FeedReturnVerificationPolicy.Decision.WAIT,
                        runtime.observeFeedReturn("feed-position-2", true, true, 2))
                    assertEquals(FeedReturnVerificationPolicy.Decision.RESTORED,
                        runtime.observeFeedReturn("feed-position-2", true, true, 2))
                    events += "BACK:position-verified"
                    runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_CARD_OPEN)
                }
            )
        )
        runtime.session.deadlineAt = Long.MAX_VALUE
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_CARD_OPEN)
        repeat(7) { runtime.performStep() }
        return events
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

    // Independent behavior boundaries, retaining the existing regression entry.
    @Test
    fun keepsTheFirstPendingStepInsteadOfReplacingIt() = StepSchedulerFixture().keepsTheFirstPendingStepInsteadOfReplacingIt()

    @Test
    fun cancellationCancelsOnlyTheActiveTaskAndIgnoresLateCallbacks() = StepSchedulerFixture().cancellationCancelsOnlyTheActiveTaskAndIgnoresLateCallbacks()

    @Test
    fun supportsSchedulersThatExecuteTheCallbackImmediately() = StepSchedulerFixture().supportsSchedulersThatExecuteTheCallbackImmediately()

    private class StepSchedulerFixture {
        fun keepsTheFirstPendingStepInsteadOfReplacingIt() {
            val scheduler = ManualTaskScheduler()
            var steps = 0
            val browseScheduler = AccountBrowseScheduler(scheduler, canSchedule = { true }) { steps++ }

            browseScheduler.schedule(100L)
            browseScheduler.schedule(200L)

            assertEquals(1, scheduler.tasks.size)
            assertEquals(100L, scheduler.tasks.single().delayMillis)
            assertEquals(0, steps)
        }

        fun cancellationCancelsOnlyTheActiveTaskAndIgnoresLateCallbacks() {
            val scheduler = ManualTaskScheduler()
            var steps = 0
            val browseScheduler = AccountBrowseScheduler(scheduler, canSchedule = { true }) { steps++ }

            browseScheduler.schedule(100L)
            browseScheduler.cancel()
            browseScheduler.schedule(200L)
            scheduler.run(0, evenIfCancelled = true)

            assertTrue(scheduler.tasks[0].cancelled)
            assertFalse(scheduler.tasks[1].cancelled)
            assertEquals(0, steps)
        }

        fun supportsSchedulersThatExecuteTheCallbackImmediately() {
            var steps = 0
            val immediateScheduler = object : TaskScheduler {
                override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
                    task()
                    return ScheduledTask { }
                }
            }
            val browseScheduler = AccountBrowseScheduler(immediateScheduler, canSchedule = { true }) { steps++ }

            browseScheduler.schedule(-10L)
            browseScheduler.schedule(20L)

            assertEquals(2, steps)
        }

    }

    @Test
    fun concurrentFieldUpdatesAreSerializedWithoutDroppingEitherChange() = SessionStateFixture().concurrentFieldUpdatesAreSerializedWithoutDroppingEitherChange()

    @Test
    fun portWritesReplaceImmutableSnapshotWithoutMutatingPreviouslyReadSnapshot() = SessionStateFixture().portWritesReplaceImmutableSnapshotWithoutMutatingPreviouslyReadSnapshot()

    private class SessionStateFixture {
    …21080 tokens truncated… = FakeStore(savedCheckpoint())
        var unverifiedSteps = 0
        val runtime = runtime(store, currentRunGeneration = { 41L }) { unverifiedSteps++ }
        assertEquals(AccountBrowsePhase.PAUSED, runtime.phase)
        assertEquals(RecoveryTransactionState.RECOVERING, runtime.recoveryState())
        assertTrue(runtime.beginCheckpointVerification())

        val feed = page()
        assertFalse(runtime.observeDynamicFeedFingerprint("fresh-feed", feed, routeVerified = true))
        assertEquals(RecoveryTransactionState.VERIFYING, runtime.recoveryState())
        assertEquals(1, runtime.recoveryStableSamples())
        runtime.performStep()
        assertEquals(0, unverifiedSteps)

        assertTrue(runtime.observeDynamicFeedFingerprint("fresh-feed", feed, routeVerified = true))
        assertEquals(RecoveryTransactionState.ACTIVE, runtime.recoveryState())
        assertFalse(runtime.hasPendingCheckpointVerification())
        // The original WAIT_FOR_FEED_STABLE step must still re-read the same feed before countdown.
        assertTrue(runtime.observeDynamicFeedFingerprint("fresh-feed", feed, routeVerified = true))
        assertEquals(AccountBrowsePhase.WAIT_FOR_FEED_STABLE, runtime.phase)
        assertEquals(0, unverifiedSteps)
    }

    @Test
    fun invalidPageBetweenTwoSamplesCannotAuthorizeResume() {
        val runtime = runtime(FakeStore(savedCheckpoint()))
        assertTrue(runtime.beginCheckpointVerification())
        val feed = page()
        assertFalse(runtime.observeDynamicFeedFingerprint("feed-a", feed, routeVerified = true))
        assertFalse(runtime.observeDynamicFeedFingerprint("", page(BrowsePageKind.HOME), routeVerified = false))
        assertEquals(RecoveryTransactionState.RECOVERING, runtime.recoveryState())
        assertFalse(runtime.observeDynamicFeedFingerprint("feed-a", feed, routeVerified = true))
        assertEquals(1, runtime.recoveryStableSamples())
        assertTrue(runtime.hasPendingCheckpointVerification())
        assertTrue(runtime.observeDynamicFeedFingerprint("feed-a", feed, routeVerified = true))
    }

    @Test
    fun changedFeedFingerprintRestartsFreshStableSamplesWithoutClearingCheckpoint() {
        val store = FakeStore(savedCheckpoint())
        val runtime = runtime(store)
        assertTrue(runtime.beginCheckpointVerification())

        assertFalse(runtime.observeDynamicFeedFingerprint("feed-a", page(), routeVerified = true))
        assertFalse(runtime.observeDynamicFeedFingerprint("feed-b", page(), routeVerified = true))
        assertEquals(1, runtime.recoveryStableSamples())
        assertTrue(runtime.hasPendingCheckpointVerification())
        assertTrue(store.value != null)
        assertTrue(runtime.observeDynamicFeedFingerprint("feed-b", page(), routeVerified = true))
        assertFalse(runtime.hasPendingCheckpointVerification())
    }

    @Test
    fun missingRouteOrUnreadyFeedCannotCountAsVerifiedCheckpointEvidence() {
        val runtime = runtime(FakeStore(savedCheckpoint()))
        assertTrue(runtime.beginCheckpointVerification())
        assertFalse(runtime.observeDynamicFeedFingerprint("feed-a", page(), routeVerified = false))
        assertFalse(runtime.observeDynamicFeedFingerprint("feed-a", page().copy(confidence = 20), routeVerified = true))
        assertFalse(runtime.observeDynamicFeedFingerprint("feed-a", page().copy(windowAvailable = false), routeVerified = true))
        assertEquals(RecoveryTransactionState.RECOVERING, runtime.recoveryState())
        assertEquals(0, runtime.recoveryStableSamples())
        assertTrue(runtime.hasPendingCheckpointVerification())
    }

    @Test
    fun newlyVerifiedFeedMustStillMatchBeforeEnteringOriginalCountdownPhase() {
        val runtime = runtime(FakeStore(savedCheckpoint()))
        assertTrue(runtime.beginCheckpointVerification())
        assertFalse(runtime.observeDynamicFeedFingerprint("feed-a", page(), routeVerified = true))
        assertTrue(runtime.observeDynamicFeedFingerprint("feed-a", page(), routeVerified = true))
        assertFalse(runtime.observeDynamicFeedFingerprint("feed-b", page(), routeVerified = true))
        assertEquals(RecoveryTransactionState.RECOVERING, runtime.recoveryState())
    }

    /**
     * The messages tab is a legitimate Momo page but NOT the dynamic-feed recovery route.
     * Returning to the feed after a persisted browser checkpoint requires two independent
     * confirmed feed observations, followed by the existing fresh-phase recheck.
     */
    @Test
    fun messagesTabToDynamicFeedRequiresRouteProofAndTwoFreshSnapshotsBeforeBrowseStep() {
        val store = FakeStore(savedCheckpoint())
        var feedSteps = 0
        val runtime = runtime(store, currentRunGeneration = { 41L }) { feedSteps++ }
        assertTrue(runtime.beginCheckpointVerification())
        val messagesTab = page(BrowsePageKind.HOME).copy(
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            fingerprint = "momo-messages-tab"
        )
        val dynamics = page().copy(
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            fingerprint = "momo-dynamic-feed-window-18"
        )

        assertFalse(runtime.observeDynamicFeedFingerprint(
            messagesTab.fingerprint, messagesTab, routeVerified = false
        ))
        assertTrue(runtime.hasPendingCheckpointVerification())
        assertFalse(runtime.canExecuteAutomaticStep())
        runtime.performStep()
        assertEquals(0, feedSteps)
        assertTrue(store.value != null)

        assertFalse(runtime.observeDynamicFeedFingerprint(
            dynamics.fingerprint, dynamics, routeVerified = true
        ))
        assertEquals(1, runtime.recoveryStableSamples())
        assertFalse(runtime.canExecuteAutomaticStep())
        runtime.performStep()
        assertEquals(0, feedSteps)

        assertTrue(runtime.observeDynamicFeedFingerprint(
            dynamics.fingerprint, dynamics, routeVerified = true
        ))
        assertEquals(RecoveryTransactionState.ACTIVE, runtime.recoveryState())
        assertFalse(runtime.hasPendingCheckpointVerification())
        assertEquals(0, feedSteps)
        // Restore completion is not the existing feed-phase recheck; that remains separate.
        assertTrue(runtime.observeDynamicFeedFingerprint(
            dynamics.fingerprint, dynamics, routeVerified = true
        ))
        runtime.performStep()
        assertEquals(1, feedSteps)
        assertEquals(AccountBrowsePhase.WAIT_FOR_FEED_STABLE, runtime.phase)
    }

    /**
     * The dynamic-card detail return is not established by a BACK callback or a transient
     * HOME frame. Only two matching current-feed position snapshots may permit restoration.
     */
    @Test
    fun detailToDynamicsReturnRejectsHomeWrongPositionAndSingleFeedFrame() {
        val decision = FeedReturnVerificationPolicy
        var previous = ""
        var samples = 0

        fun observe(snapshot: String, isFeed: Boolean, positionMatches: Boolean): Boolean {
            val result = FeedReturnStability.update(
                previousSnapshot = previous,
                previousSamples = samples,
                currentSnapshot = snapshot,
                isFeedPage = isFeed,
                positionMatches = positionMatches,
                requiredSamples = 2
            )
            previous = result.lastSnapshot
            samples = result.stableSamples
            return result.isStable
        }

        assertFalse(observe("detail-window", isFeed = false, positionMatches = false))
        assertEquals(0, samples)
        assertEquals(FeedReturnVerificationPolicy.Decision.PAUSE_NOT_FEED_PAGE,
            decision.decide(true, false, false, false, deadlineReached = true))
        assertEquals(FeedReturnVerificationPolicy.Decision.PAUSE_ROOT_UNAVAILABLE,
            decision.decide(false, false, false, false, deadlineReached = true))

        assertFalse(observe("feed-window-21-list-position-4", true, true))
        assertEquals(FeedReturnVerificationPolicy.Decision.WAIT,
            decision.decide(true, true, true, false, deadlineReached = false))
        assertFalse(observe("feed-window-21-list-position-5", true, false))
        assertEquals(0, samples)
        assertFalse(observe("feed-window-21-list-position-4", true, true))
        assertEquals(1, samples)
        assertTrue(observe("feed-window-21-list-position-4", true, true))
        assertEquals(2, samples)
        assertEquals(FeedReturnVerificationPolicy.Decision.RESTORED,
            decision.decide(true, true, true, true, deadlineReached = false))
        // A new HOME frame after verification is not a reusable feed-return permission.
        assertFalse(observe("messages-tab-window-22", false, false))
        assertEquals(0, samples)
        assertEquals(FeedReturnVerificationPolicy.Decision.WAIT,
            decision.decide(true, false, false, false, deadlineReached = false))
    }

    private class FakeStore(var value: AccountBrowseCheckpoint?) : AccountBrowseCheckpointRepository {
        override fun load(nowEpochMs: Long): AccountBrowseCheckpoint? = value
        override fun save(checkpoint: AccountBrowseCheckpoint) { value = checkpoint }
        override fun clear() { value = null }
    }

    private fun savedCheckpoint() = AccountBrowseCheckpoint(
        phase = AccountBrowsePhase.WAIT_FOR_LIST_RETURN.name,
        sourceFingerprint = "old-source",
        detailFingerprint = "old-detail",
        lastStableFingerprint = "old-list",
        sourceSnapshot = "old-business-snapshot",
        currentActivityClass = "FeedActivity",
        imageBrowserActive = false,
        swipeCount = 3,
        feedRefreshRecoveryActive = false,
        feedRefreshLastSnapshot = "",
        savedAtEpochMs = 100L
    )

    private fun page(kind: BrowsePageKind = BrowsePageKind.DYNAMIC_FEED) = BrowsePageEvidence(
        packageName = "com.immomo.momo",
        activityClass = "FeedActivity",
        pageKind = kind,
        fingerprint = "current-page-route",
        confidence = 100,
        reason = "FRESH_READ"
    )

    private fun runtime(
        checkpointRepository: AccountBrowseCheckpointRepository? = null,
        currentRunGeneration: () -> Long = { 0L },
        scheduler: TaskScheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask { }
        },
        onReadOnlyObservation: () -> Unit = {},
        onDetailLoad: () -> Unit = {},
        onDetailReturn: () -> Unit = {},
        isTouchActive: () -> Boolean = { false },
        onFeedStep: () -> Unit = {}
    ): AccountBrowseRuntime = AccountBrowseRuntime(
        scheduler = scheduler,
        onReadOnlyRecoveryObservation = onReadOnlyObservation,
        canScheduleStep = { true },
        isSessionEnabled = { true },
        isTouchActive = isTouchActive,
        targetPackage = { "com.immomo.momo" },
        checkpointRepository = checkpointRepository,
        currentRunGeneration = currentRunGeneration,
        onResetSession = {},
        actions = AccountBrowseRuntime.Actions(
            waitForDynamicTab = {},
            verifyNavigationAction = {},
            refreshDynamicFeed = {},
            verifyDynamicFeedRefresh = {},
            waitForFeedStable = onFeedStep,
            runFirstSwipeCountdown = {},
            performFeedScroll = {},
            verifyInitialSwipe = {},
            openVisibleFeedCard = {},
            checkDetailPageLoaded = onDetailLoad,
            returnFromDetailPage = onDetailReturn,
            waitForImageBrowserReturn = {},
            waitForDetailRestabilize = {},
            checkFeedListReturned = {}
        )
    )
}

class AccountBrowseSessionStateOwnerTest {




    @Test
    fun resetRestoresTheOriginalSessionDefaults() {
        val owner = AccountBrowseSessionStateOwner()
        owner.port.pauseReason = "manual"
        owner.port.touchActive = true
        owner.port.overlayPassthroughActive = true

        owner.port.reset()

        val reset = owner.snapshot()
        assertEquals("", reset.pauseReason)
        assertEquals(false, reset.touchActive)
        assertEquals(true, reset.overlayPassthroughActive)
    }
}

class DynamicPageRecoveryTest {

    private fun managedRecoveryAtGenerationSeven(manager: UnifiedRecoveryTransactionManager) = DynamicPageRecovery(
        scheduler = noOpScheduler,
        targetPackage = { "com.immomo.momo" },
        currentRunGeneration = { 7L },
        sharedManager = manager
    )

    @Test
    fun unknown_page_requires_two_stable_fingerprints_before_resume() {
        val recovery = DynamicPageRecovery(
            scheduler = noOpScheduler,
            targetPackage = { "com.immomo.momo" },
            currentRunGeneration = { 7L }
        )

        assertEquals(
            RecoveryTransactionState.RECOVERING,
            recovery.observePage(
                BrowsePageEvidence(
                    packageName = "com.immomo.momo",
                    activityClass = "FeedActivity",
                    pageKind = BrowsePageKind.UNKNOWN,
                    fingerprint = "",
                    confidence = 0,
                    reason = "page_not_confirmed"
                )
            )
        )
        assertFalse(recovery.observeFingerprint("feed-a"))
        assertTrue(recovery.observeFingerprint("feed-a"))
        assertEquals(RecoveryTransactionState.ACTIVE, recovery.state())
    }

    @Test
    fun observationHintsReuseManagedVerificationWithoutRewindingOrWaivingFreshEvidence() {
        val manager = UnifiedRecoveryTransactionManager({ 7L })
        var plan: RecoveryScheduleSnapshot? = null
        var saves = 0
        val repository = object : RecoveryScheduleRepository {
            override fun load() = plan
            override fun save(snapshot: RecoveryScheduleSnapshot) { plan = snapshot; saves++ }
            override fun clear() { plan = null }
        }
        val recovery = DynamicPageRecovery(noOpScheduler, { "com.immomo.momo" }, { 7L },
            scheduleRepository = repository, sharedManager = manager)
        val unknown = BrowsePageEvidence("com.immomo.momo", "FeedActivity", BrowsePageKind.UNKNOWN, "", 0, "unknown")
        recovery.observePage(unknown)
        assertFalse(recovery.observeFingerprint("feed-a"))
        val before = plan
        val writes = saves
        repeat(300) { assertTrue(recovery.continuePendingObservation()) }
        assertEquals(before, plan)
        assertEquals(writes, saves)
        assertEquals(1, recovery.stableSamples())
        assertEquals(RecoveryTransactionState.VERIFYING, manager.snapshot("ACCOUNT_BROWSE")?.state)
        recovery.observePage(unknown.copy(reason = "actual_window_changed"))
        assertEquals(0, recovery.stableSamples())
        assertFalse(recovery.observeFingerprint("feed-b"))
        assertTrue(recovery.observeFingerprint("feed-b"))
        assertEquals(RecoveryTransactionState.ACTIVE, recovery.state())
        assertFalse(recovery.continuePendingObservation())
        assertEquals(null, manager.snapshot("ACCOUNT_BROWSE"))
    }

    @Test
    fun actualTouchEdgesReachTheSameRecoveryPlanWithoutCreatingAnotherTransaction() {
        var plan: RecoveryScheduleSnapshot? = null
        val repository = object : RecoveryScheduleRepository {
            override fun load() = plan
            override fun save(snapshot: RecoveryScheduleSnapshot) { plan = snapshot }
            override fun clear() { plan = null }
        }
        val recovery = DynamicPageRecovery(noOpScheduler, { "com.immomo.momo" }, { 7L },
            scheduleRepository = repository)
        recovery.observePage(BrowsePageEvidence("", "", BrowsePageKind.UNKNOWN, "", 0, "touch"))
        recovery.onUserInteractionStarted()
        assertEquals(true, plan?.touchActive)
        assertEquals(5, plan?.backoffStage)
        val duringTouch = plan
        repeat(100) { assertTrue(recovery.continuePendingObservation()) }
        assertEquals(duringTouch, plan)
        recovery.onUserInteractionEnded()
        assertEquals(false, plan?.touchActive)
        assertEquals(0, plan?.backoffStage)
        assertEquals(RecoveryTransactionState.RECOVERING, recovery.state())
    }



    @Test
    fun processRestartRestoresOnlyRecoveryObservationAndRequiresFreshDoubleSample() {
        var plan: RecoveryScheduleSnapshot? = RecoveryScheduleSnapshot(
            taskId = "ACCOUNT_BROWSE",
            routeId = "account-browse",
            runGeneration = 0L,
            recoveryReason = "UNKNOWN_PAGE",
            checkpointId = "account-browse-checkpoint",
            observationCount = 6L,
            nextObservationAtEpochMs = 0L,
            backoffStage = 5,
            touchActive = false
        )
        val repository = object : RecoveryScheduleRepository {
            override fun load(): RecoveryScheduleSnapshot? = plan
            override fun save(snapshot: RecoveryScheduleSnapshot) { plan = snapshot }
            override fun clear() { plan = null }
        }
        val recovery = DynamicPageRecovery(
            scheduler = noOpScheduler,
            targetPackage = { "com.immomo.momo" },
            currentRunGeneration = { 3L },
            scheduleRepository = repository
        )
        recovery.restoreFromCheckpoint(100L)
        assertEquals(RecoveryTransactionState.RECOVERING, recovery.state())
        assertEquals(3L, plan?.runGeneration)
        assertEquals(6L, plan?.observationCount)
        assertFalse(recovery.observeFingerprint("fresh-feed"))
        assertTrue(recovery.observeFingerprint("fresh-feed"))
        assertEquals(RecoveryTransactionState.ACTIVE, recovery.state())
        assertEquals(null, plan)
    }

    @Test
    fun managedInitialFeedStabilityStillRequiresTwoFreshSamples() {
        val manager = UnifiedRecoveryTransactionManager({ 7L })
        val recovery = managedRecoveryAtGenerationSeven(manager)

        assertFalse(recovery.observeFingerprint("fresh-feed"))
        assertEquals(RecoveryTransactionState.VERIFYING, recovery.state())
        assertEquals(RecoveryTransactionState.VERIFYING,
            manager.snapshot("ACCOUNT_BROWSE")?.state)
        assertTrue(recovery.observeFingerprint("fresh-feed"))
        assertEquals(RecoveryTransactionState.ACTIVE, recovery.state())
        assertEquals(null, manager.snapshot("ACCOUNT_BROWSE"))
    }

    @Test
    fun managedUnknownPageAndInterruptedFingerprintsCannotBypassProcessGate() {
        val manager = UnifiedRecoveryTransactionManager({ 11L })
        val recovery = DynamicPageRecovery(
            scheduler = noOpScheduler,
            targetPackage = { "com.immomo.momo" },
            currentRunGeneration = { 11L },
            sharedManager = manager
        )
        val unknown = BrowsePageEvidence(
            packageName = "com.immomo.momo",
            activityClass = "FeedActivity",
            pageKind = BrowsePageKind.UNKNOWN,
            fingerprint = "",
            confidence = 0,
            reason = "unconfirmed_page"
        )
        assertEquals(RecoveryTransactionState.RECOVERING, recovery.observePage(unknown))
        assertFalse(recovery.observeFingerprint("feed-v1"))
        assertEquals(RecoveryTransactionState.VERIFYING, manager.snapshot("ACCOUNT_BROWSE")?.state)
        recovery.observePage(unknown.copy(reason = "overlay_changed"))
        assertEquals(RecoveryTransactionState.RECOVERING, manager.snapshot("ACCOUNT_BROWSE")?.state)
        assertFalse(recovery.observeFingerprint(""))
        assertFalse(recovery.observeFingerprint("feed-v2"))
        assertTrue(recovery.observeFingerprint("feed-v2"))
        assertEquals(RecoveryTransactionState.ACTIVE, recovery.state())
        assertEquals(null, manager.snapshot("ACCOUNT_BROWSE"))
    }

    @Test
    fun restoredBrowseCheckpointUsesIndependentReducerLaneUntilBothSamplesConfirm() {
        val manager = UnifiedRecoveryTransactionManager({ 7L })
        val recovery = managedRecoveryAtGenerationSeven(manager)
        val page = BrowsePageEvidence(
            packageName = "com.immomo.momo",
            activityClass = "FeedActivity",
            pageKind = BrowsePageKind.DYNAMIC_FEED,
            fingerprint = "fresh-feed",
            confidence = 90,
            reason = "verified_feed"
        )
        val checkpoint = RecoveryCheckpoint(
            checkpointId = "account-browse-checkpoint",
            taskId = "ACCOUNT_BROWSE",
            routeId = "account-browse",
            runGeneration = 7L,
            executionPhase = "WAIT_FOR_FEED_STABLE",
            targetPackage = "com.immomo.momo",
            pageType = BrowsePageKind.DYNAMIC_FEED.name,
            pageFingerprint = "fresh-feed",
            targetIdentityFingerprint = null,
            businessCursor = null,
            completedRecordKeys = emptySet(),
            recoveryReason = "PROCESS_RESTART",
            savedAtEpochMs = 100L
        )
        recovery.restoreFromCheckpoint(100L)
        assertEquals(RecoveryTransactionState.RECOVERING, manager.snapshot("ACCOUNT_BROWSE")?.state)
        assertFalse(recovery.observeRestoredCheckpoint(checkpoint, page))
        assertEquals(RecoveryTransactionState.RECOVERING, manager.snapshot("ACCOUNT_BROWSE")?.state)
        assertEquals(RecoveryTransactionState.VERIFYING,
            manager.snapshot("ACCOUNT_BROWSE", "ACCOUNT_BROWSE_CHECKPOINT")?.state)
        assertTrue(recovery.observeRestoredCheckpoint(checkpoint, page))
        assertEquals(RecoveryTransactionState.ACTIVE, recovery.state())
        assertEquals(null, manager.snapshot("ACCOUNT_BROWSE"))
        assertEquals(null, manager.snapshot("ACCOUNT_BROWSE", "ACCOUNT_BROWSE_CHECKPOINT"))
    }

    @Test
    fun changedFreshFeedStartsNewManagedCheckpointVerificationFromZeroSamples() {
        val manager = UnifiedRecoveryTransactionManager({ 7L })
        val recovery = managedRecoveryAtGenerationSeven(manager)
        val page = BrowsePageEvidence(
            packageName = "com.immomo.momo",
            activityClass = "FeedActivity",
            pageKind = BrowsePageKind.DYNAMIC_FEED,
            fingerprint = "feed-v1",
            confidence = 90,
            reason = "verified"
        )
        val checkpoint = RecoveryCheckpoint(
            checkpointId = "account-browse-checkpoint",
            taskId = "ACCOUNT_BROWSE",
            routeId = "account-browse",
            runGeneration = 7L,
            executionPhase = "WAIT_FOR_FEED_STABLE",
            targetPackage = "com.immomo.momo",
            pageType = BrowsePageKind.DYNAMIC_FEED.name,
            pageFingerprint = "feed-v1",
            targetIdentityFingerprint = null,
            businessCursor = null,
            completedRecordKeys = emptySet(),
            recoveryReason = "PROCESS_RESTART",
            savedAtEpochMs = 100L
        )
        recovery.restoreFromCheckpoint(100L)
        assertFalse(recovery.observeRestoredCheckpoint(checkpoint, page))
        assertEquals(RecoveryTransactionState.VERIFYING,
            manager.snapshot("ACCOUNT_BROWSE", "ACCOUNT_BROWSE_CHECKPOINT")?.state)
        assertFalse(recovery.observeRestoredCheckpoint(
            checkpoint.copy(pageFingerprint = "feed-v2"),
            page.copy(fingerprint = "feed-v2")
        ))
        assertEquals(RecoveryTransactionState.RECOVERING,
            manager.snapshot("ACCOUNT_BROWSE")?.state)
        assertEquals(RecoveryTransactionState.VERIFYING,
            manager.snapshot("ACCOUNT_BROWSE", "ACCOUNT_BROWSE_CHECKPOINT")?.state)
        assertTrue(recovery.observeRestoredCheckpoint(
            checkpoint.copy(pageFingerprint = "feed-v2"),
            page.copy(fingerprint = "feed-v2")
        ))
        assertEquals(RecoveryTransactionState.ACTIVE, recovery.state())
    }

    private val noOpScheduler = object : TaskScheduler {
        override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask { }
    }
}
