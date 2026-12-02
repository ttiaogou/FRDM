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
    }

    @Test
    fun concurrentFieldUpdatesAreSerializedWithoutDroppingEitherChange() = SessionStateFixture().concurrentFieldUpdatesAreSerializedWithoutDroppingEitherChange()

    @Test
    fun portWritesReplaceImmutableSnapshotWithoutMutatingPreviouslyReadSnapshot() = SessionStateFixture().portWritesReplaceImmutableSnapshotWithoutMutatingPreviouslyReadSnapshot()

    private class SessionStateFixture {
        fun portWritesReplaceImmutableSnapshotWithoutMutatingPreviouslyReadSnapshot() {
            val owner = AccountBrowseSessionStateOwner()
            val before = owner.snapshot()

            owner.port.pauseReason = "人工接管"
            owner.port.touchActive = true

            val after = owner.snapshot()
            assertNotSame(before, after)
            assertEquals("", before.pauseReason)
            assertEquals(false, before.touchActive)
            assertEquals("人工接管", after.pauseReason)
            assertEquals(true, after.touchActive)
        }

        fun concurrentFieldUpdatesAreSerializedWithoutDroppingEitherChange() {
            val owner = AccountBrowseSessionStateOwner()
            val start = CountDownLatch(1)
            val completed = CountDownLatch(2)
            val first = Thread {
                start.await()
                owner.port.pauseReason = "manual"
                completed.countDown()
            }
            val second = Thread {
                start.await()
                owner.port.feedRefreshWaitReason = "refresh"
                completed.countDown()
            }

            first.start()
            second.start()
            start.countDown()

            assertEquals(true, completed.await(2, TimeUnit.SECONDS))
            assertEquals("manual", owner.snapshot().pauseReason)
            assertEquals("refresh", owner.snapshot().feedRefreshWaitReason)
        }
    }

    @Test
    fun scrollDuringFreedomGestureIsClassifiedAsProgrammatic() = InteractionClassificationFixture().scrollDuringFreedomGestureIsClassifiedAsProgrammatic()

    @Test
    fun detailDwellStartupGraceSuppressesLayoutScrollButLaterScrollRemainsManualCandidate() = InteractionClassificationFixture().detailDwellStartupGraceSuppressesLayoutScrollButLaterScrollRemainsManualCandidate()

    private class InteractionClassificationFixture {
        private val classifier = AccountBrowseInteractionEventClassifier()

        fun scrollDuringFreedomGestureIsClassifiedAsProgrammatic() {
            val context = context(
                phase = AccountBrowsePhase.WAIT_FOR_SCROLL_SETTLE,
                gestureInFlight = true
            )
            assertTrue(
                classifier.isProgrammaticInteractionEvent(
                    AccessibilityEventType.VIEW_SCROLLED,
                    now = 10_000L,
                    context = context
                )
            )
            assertTrue(
                classifier.classifyOrigin(
                    AccessibilityEventType.VIEW_SCROLLED,
                    10_000L,
                    true,
                    context
                ).contains("Freedom 自动滑动确认阶段")
            )
        }

        fun detailDwellStartupGraceSuppressesLayoutScrollButLaterScrollRemainsManualCandidate() {
            val context = context(
                phase = AccountBrowsePhase.DETAIL_DWELL,
                isDetailActivity = true,
                detailDwellStartedAt = 10_000L
            )
            val scrollEvent = AccessibilityEventType.VIEW_SCROLLED
            assertTrue(
                classifier.startupScrollSuppressionLog(scrollEvent, 11_999L, true, context)
                    ?.contains("动态详情刚确认载入") == true
            )
            assertEquals(null, classifier.startupScrollSuppressionLog(scrollEvent, 12_000L, true, context))
            assertTrue(
                classifier.classifyOrigin(scrollEvent, 12_000L, true, context)
                    .contains("作为用户手动操作候选")
            )
        }

        private fun context(
            phase: AccountBrowsePhase = AccountBrowsePhase.IDLE,
            isMainActivity: Boolean = false,
            isDetailActivity: Boolean = false,
            touchActive: Boolean = false,
            lastGlobalTouchEventAt: Long = 0L,
            lastGlobalTouchEventName: String = "TYPE_TOUCH_INTERACTION_END",
            lastGlobalTouchEventOrigin: String = "全局触摸事件；系统未提供来源应用",
            gestureInFlight: Boolean = false,
            ignoreManualEventsUntil: Long = 0L,
            programmaticActionLabel: String = "",
            dynamicTabWaitStartedAt: Long = 0L,
            feedRefreshRecoveryActive: Boolean = false,
            detailDwellStartedAt: Long = 0L,
            feedRefreshActionAt: Long = 0L
        ) = AccountBrowseInteractionContext(
            phase = phase,
            isMainActivity = isMainActivity,
            isDetailActivity = isDetailActivity,
            touchActive = touchActive,
            lastGlobalTouchEventAt = lastGlobalTouchEventAt,
            lastGlobalTouchEventName = lastGlobalTouchEventName,
            lastGlobalTouchEventOrigin = lastGlobalTouchEventOrigin,
            gestureInFlight = gestureInFlight,
            ignoreManualEventsUntil = ignoreManualEventsUntil,
            programmaticActionLabel = programmaticActionLabel,
            dynamicTabWaitStartedAt = dynamicTabWaitStartedAt,
            feedRefreshRecoveryActive = feedRefreshRecoveryActive,
            detailDwellStartedAt = detailDwellStartedAt,
            feedRefreshActionAt = feedRefreshActionAt
        )
    }

    @Test
    fun programmaticScrollWithIndependentTouchIsLoggedAsOverlappingEvidence() = InteractionEvidenceFixture().programmaticScrollWithIndependentTouchIsLoggedAsOverlappingEvidence()

    @Test
    fun pageTransitionAfterCloseCandidateDoesNotClaimAdWasClosed() = InteractionEvidenceFixture().pageTransitionAfterCloseCandidateDoesNotClaimAdWasClosed()

    private class InteractionEvidenceFixture {
        private val classifier = AccountBrowseInteractionEvidenceClassifier()

        fun programmaticScrollWithIndependentTouchIsLoggedAsOverlappingEvidence() {
            val result = classifier.classifyTargetEvent(
                event(AccessibilityEventType.VIEW_SCROLLED),
                now = 10_500L,
                isRecyclerView = true,
                context(phase = AccountBrowsePhase.WAIT_FOR_SCROLL_SETTLE,
                    lastGlobalTouchEventAt = 10_200L,
                    lastGlobalTouchEventName = "TYPE_TOUCH_INTERACTION_START",
                    lastGlobalTouchEventOrigin = "全局触摸事件；系统未提供来源应用"),
                lastProgrammaticScrollAt = 10_000L,
                lastProgrammaticScrollLabel = "Freedom dispatchGesture 自动坐标滑动"
            )

            assertEquals("PROGRAMMATIC_ACTION_ASSOCIATED", result.category)
            assertTrue(result.description.contains("近期独立全局触摸证据"))
            assertTrue(result.description.contains("无法区分"))
        }

        fun pageTransitionAfterCloseCandidateDoesNotClaimAdWasClosed() {
            val result = classifier.describePageTransition(
                now = 12_000L,
                lastGlobalTouchEventAt = 0L,
                lastGlobalTouchEventName = "",
                lastGlobalTouchEventOrigin = "",
                lastTargetInteractionAt = 11_500L,
                lastTargetInteractionCategory = "CLOSE_CONTROL_CLICK_UNCONFIRMED",
                lastTargetInteractionDescription = "关闭语义控件点击候选"
            )

            assertTrue(result.contains("疑似关闭控件点击后的页面变化"))
            assertTrue(result.contains("不能确认是广告关闭"))
        }

        private fun context(
            phase: AccountBrowsePhase = AccountBrowsePhase.WAIT_FOR_FEED_STABLE,
            touchActive: Boolean = false,
            lastGlobalTouchEventAt: Long = 0L,
            lastGlobalTouchEventName: String = "TYPE_TOUCH_INTERACTION_END",
            lastGlobalTouchEventOrigin: String = "全局触摸事件；系统未提供来源应用",
            gestureInFlight: Boolean = false,
            ignoreManualEventsUntil: Long = 0L,
            programmaticActionLabel: String = "",
            dynamicTabWaitStartedAt: Long = 0L
        ) = AccountBrowseInteractionContext(
            phase = phase,
            isMainActivity = true,
            isDetailActivity = false,
            touchActive = touchActive,
            lastGlobalTouchEventAt = lastGlobalTouchEventAt,
            lastGlobalTouchEventName = lastGlobalTouchEventName,
            lastGlobalTouchEventOrigin = lastGlobalTouchEventOrigin,
            gestureInFlight = gestureInFlight,
            ignoreManualEventsUntil = ignoreManualEventsUntil,
            programmaticActionLabel = programmaticActionLabel,
            dynamicTabWaitStartedAt = dynamicTabWaitStartedAt,
            feedRefreshRecoveryActive = false,
            detailDwellStartedAt = 0L,
            feedRefreshActionAt = 0L
        )

        private fun event(
            type: AccessibilityEventType,
            source: AccessibilitySourceSnapshot? = null
        ) = AccessibilityEventEnvelope(
            type = type,
            packageName = "com.immomo.momo",
            className = source?.className ?: "androidx.recyclerview.widget.RecyclerView",
            contentChanges = emptySet(),
            eventTimeMillis = 0L,
            eventText = emptyList(),
            contentDescription = null,
            source = source
        )

        private fun source(
            viewId: String = "",
            text: String? = null,
            description: String? = null
        ) = AccessibilitySourceSnapshot(
            className = "android.widget.ImageButton",
            viewId = viewId,
            text = text,
            contentDescription = description,
            bounds = null,
            clickable = true,
            longClickable = false,
            scrollable = false,
            editable = false
        )
    }

    @Test
    fun rejectsMissingMalformedImpossibleAndOverflowingCounters() = ImageIndexFixture().rejectsMissingMalformedImpossibleAndOverflowingCounters()

    @Test
    fun acceptsOnlyUniqueValidLabelAndPreservesWindowEvidence() = ImageIndexFixture().acceptsOnlyUniqueValidLabelAndPreservesWindowEvidence()

    private class ImageIndexFixture {
        private val window = WindowRef("com.immomo.momo", "ImageBrowser", 7L, 2430)

        fun rejectsMissingMalformedImpossibleAndOverflowingCounters() {
            listOf("", " ", "0/9", "1/0", "10/9", "-1/9", "1/-9",
                "3", "3/5/7", "3.0/5", "image 3/5", "3/5 pictures", "3/  ",
                "2147483648/2147483648", "1/9999999999999999999999").forEach {
                assertNull(it, ImageSequencePosition.parse(it))
            }
        }

        fun acceptsOnlyUniqueValidLabelAndPreservesWindowEvidence() {
            val result = ImageIndexReadResult.fromVisibleLabels(listOf("8/9"), "window-7", window)
            assertEquals(ImageIndexReadResult.Confirmed(ImageSequencePosition(8, 9), "window-7", window), result)
            assertEquals(ImageIndexReadResult.Unavailable(ImageIndexUnavailableReason.INDEX_MISSING),
                ImageIndexReadResult.fromVisibleLabels(emptyList(), "window-7", window))
            assertEquals(ImageIndexReadResult.Unavailable(ImageIndexUnavailableReason.INDEX_INVALID),
                ImageIndexReadResult.fromVisibleLabels(listOf("10/9"), "window-7", window))
            for (labels in listOf(listOf("8/9", "7/9"), listOf("8/9", "8/9"))) {
                assertEquals(ImageIndexReadResult.Unavailable(ImageIndexUnavailableReason.INDEX_AMBIGUOUS),
                    ImageIndexReadResult.fromVisibleLabels(labels, "window-7", window))
            }
            assertEquals(ImageIndexReadResult.Unavailable(ImageIndexUnavailableReason.WINDOW_NOT_CONFIRMED),
                ImageIndexReadResult.fromVisibleLabels(listOf("8/9"), "", window))
            assertEquals(ImageIndexReadResult.Unavailable(ImageIndexUnavailableReason.WINDOW_NOT_CONFIRMED),
                ImageIndexReadResult.fromVisibleLabels(listOf("8/9"), "window-7", window.copy(windowId = -1)))
        }
    }

    @Test
    fun singleImageDoesNotProduceAPlan() = ImagePlanFixture().singleImageDoesNotProduceAPlan()

    @Test
    fun allPositionsStayWithinSequenceAndSeededPlansAreRepeatable() = ImagePlanFixture().allPositionsStayWithinSequenceAndSeededPlansAreRepeatable()

    @Test
    fun maximumRepresentableSequenceDoesNotOverflow() = ImagePlanFixture().maximumRepresentableSequenceDoesNotOverflow()

    private class ImagePlanFixture {
        fun singleImageDoesNotProduceAPlan() {
            assertNull(ImageBrowsePlanningPolicy.plan(ImageSequencePosition(1, 1), Random(42)))
        }

        fun allPositionsStayWithinSequenceAndSeededPlansAreRepeatable() {
            for (total in 2..24) {
                for (current in 1..total) {
                    val position = ImageSequencePosition(current, total)
                    repeat(16) { seed ->
                        val plan = requireNotNull(ImageBrowsePlanningPolicy.plan(position, Random(seed)))
                        assertEquals(plan, ImageBrowsePlanningPolicy.plan(position, Random(seed)))
                        assertEquals(maxOf(current - 1, total - current), plan.maxSwipes)
                        assertTrue(plan.swipeCount in 1..plan.maxSwipes)
                        assertTrue(plan.expectedEndIndex in 1..total)
                        val expected = if (plan.direction == ImageSwipeDirection.RIGHT) {
                            current - plan.swipeCount
                        } else current + plan.swipeCount
                        assertEquals(expected, plan.expectedEndIndex)
                    }
                }
            }
        }

        fun maximumRepresentableSequenceDoesNotOverflow() {
            for (current in listOf(1, Int.MAX_VALUE, 1_073_741_824)) {
                val position = ImageSequencePosition(current, Int.MAX_VALUE)
                repeat(64) { seed ->
                    val plan = requireNotNull(ImageBrowsePlanningPolicy.plan(position, Random(seed)))
                    assertTrue(plan.swipeCount in 1..plan.maxSwipes)
                    assertTrue(plan.expectedEndIndex in 1..Int.MAX_VALUE)
                }
            }
        }
    }

    @Test
    fun fiveOfEightMatchingRowsAreBelowTheSeventyPercentThreshold() = ReturnPositionFixture().fiveOfEightMatchingRowsAreBelowTheSeventyPercentThreshold()

    @Test
    fun sixOfEightMatchingRowsMeetTheSeventyPercentThreshold() = ReturnPositionFixture().sixOfEightMatchingRowsMeetTheSeventyPercentThreshold()

    private class ReturnPositionFixture {
        private val expectedLines = listOf(
            "TextView:动态内容一@0,300,400,420",
            "TextView:动态内容二@0,430,400,550",
            "TextView:动态内容三@0,560,400,680",
            "TextView:动态内容四@0,690,400,810",
            "TextView:动态内容五@0,820,400,940",
            "TextView:动态内容六@0,950,400,1070",
            "TextView:动态内容七@0,1080,400,1200",
            "TextView:动态内容八@0,1210,400,1330"
        )

        fun fiveOfEightMatchingRowsAreBelowTheSeventyPercentThreshold() {
            assertFalse(
                FeedPositionMatcher.isPositionRestored(
                    expectedSnapshot = snapshot(expectedLines),
                    currentSnapshot = snapshot(expectedLines.take(5)),
                    minimumMatches = 3,
                    matchRatio = 0.70
                )
            )
        }

        fun sixOfEightMatchingRowsMeetTheSeventyPercentThreshold() {
            assertTrue(
                FeedPositionMatcher.isPositionRestored(
                    expectedSnapshot = snapshot(expectedLines),
                    currentSnapshot = snapshot(expectedLines.take(6)),
                    minimumMatches = 3,
                    matchRatio = 0.70
                )
            )
        }

        private fun snapshot(lines: List<String>): String = lines.joinToString(" | ")
    }

    @Test
    fun changedSnapshotStartsANewStabilitySequence() = ReturnStabilityFixture().changedSnapshotStartsANewStabilitySequence()

    @Test
    fun nonFeedPageResetsPreviousMatchingSample() = ReturnStabilityFixture().nonFeedPageResetsPreviousMatchingSample()

    private class ReturnStabilityFixture {
        fun changedSnapshotStartsANewStabilitySequence() {
            val state = FeedReturnStability.update(
                previousSnapshot = "feed-A",
                previousSamples = 1,
                currentSnapshot = "feed-B",
                isFeedPage = true,
                positionMatches = true,
                requiredSamples = 2
            )

            assertEquals("feed-B", state.lastSnapshot)
            assertEquals(1, state.stableSamples)
            assertFalse(state.isStable)
        }

        fun nonFeedPageResetsPreviousMatchingSample() {
            val state = FeedReturnStability.update(
                previousSnapshot = "feed-A",
                previousSamples = 1,
                currentSnapshot = "detail-page",
                isFeedPage = false,
                positionMatches = false,
                requiredSamples = 2
            )

            assertEquals("", state.lastSnapshot)
            assertEquals(0, state.stableSamples)
            assertFalse(state.isStable)
        }
    }

    @Test
    fun noListChangeAndUnchangedSnapshotIsNotRefreshEvidence() = RefreshEvidenceFixture().noListChangeAndUnchangedSnapshotIsNotRefreshEvidence()

    @Test
    fun oneContentChangeWithoutSnapshotChangeIsInsufficient() = RefreshEvidenceFixture().oneContentChangeWithoutSnapshotChangeIsInsufficient()

    @Test
    fun repeatedRecyclerContentChangesCanConfirmReloadWhenSnapshotIsUnchanged() = RefreshEvidenceFixture().repeatedRecyclerContentChangesCanConfirmReloadWhenSnapshotIsUnchanged()

    @Test
    fun firstExpiredAttemptRequestsOneRetry() = RefreshEvidenceFixture().firstExpiredAttemptRequestsOneRetry()

    @Test
    fun secondExpiredAttemptRequiresSafePause() = RefreshEvidenceFixture().secondExpiredAttemptRequiresSafePause()

    private class RefreshEvidenceFixture {
        fun noListChangeAndUnchangedSnapshotIsNotRefreshEvidence() {
            assertFalse(
                FeedRefreshVerificationPolicy.hasReloadEvidence(
                    snapshotChanged = false,
                    recyclerContentChangeEvents = 0
                )
            )
        }

        fun repeatedRecyclerContentChangesCanConfirmReloadWhenSnapshotIsUnchanged() {
            assertTrue(
                FeedRefreshVerificationPolicy.hasReloadEvidence(
                    snapshotChanged = false,
                    recyclerContentChangeEvents = 2
                )
            )
        }

        fun oneContentChangeWithoutSnapshotChangeIsInsufficient() {
            assertFalse(
                FeedRefreshVerificationPolicy.hasReloadEvidence(
                    snapshotChanged = false,
                    recyclerContentChangeEvents = 1
                )
            )
        }

        fun firstExpiredAttemptRequestsOneRetry() {
            assertEquals(
                FeedRefreshVerificationPolicy.TimeoutAction.RETRY,
                FeedRefreshVerificationPolicy.timeoutAction(
                    completedAttempts = 1,
                    maxAttempts = 2
                )
            )
        }

        fun secondExpiredAttemptRequiresSafePause() {
            assertEquals(
                FeedRefreshVerificationPolicy.TimeoutAction.SAFE_PAUSE,
                FeedRefreshVerificationPolicy.timeoutAction(
                    completedAttempts = 2,
                    maxAttempts = 2
                )
            )
        }
    }
}
