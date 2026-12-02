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

class AccountBrowseInteractionEventClassifierTest {
    private val classifier = AccountBrowseInteractionEventClassifier()

    @Test
    fun trackedInteractionEventsIncludeClickAndScrollButNotWindowContentChange() {
        assertTrue(classifier.isTrackedInteractionEvent(AccessibilityEventType.VIEW_CLICKED))
        assertTrue(classifier.isTrackedInteractionEvent(AccessibilityEventType.VIEW_SCROLLED))
        assertFalse(classifier.isTrackedInteractionEvent(AccessibilityEventType.WINDOW_CONTENT_CHANGED))
    }


    @Test
    fun dynamicTabStartupScrollIsSuppressedOnlyDuringGracePeriodWithoutTouchEvidence() {
        val context = context(
            phase = AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB,
            isMainActivity = true,
            dynamicTabWaitStartedAt = 1_000L
        )
        val scrollEvent = AccessibilityEventType.VIEW_SCROLLED
        assertTrue(
            classifier.startupScrollSuppressionLog(scrollEvent, 2_000L, true, context)
                ?.contains("没有独立触摸证据") == true
        )
        assertEquals(null, classifier.startupScrollSuppressionLog(scrollEvent, 3_001L, true, context))
        assertEquals(
            null,
            classifier.startupScrollSuppressionLog(
                scrollEvent,
                2_000L,
                true,
                context.copy(touchActive = true)
            )
        )
    }


    @Test
    fun coordinateTapOnlySuppressesClicksInsideItsProgrammaticWindow() {
        val context = context(
            phase = AccountBrowsePhase.WAIT_FOR_CARD_OPEN,
            ignoreManualEventsUntil = 5_000L,
            programmaticActionLabel = "Freedom COORDINATE_TAP 动态卡片"
        )
        assertTrue(
            classifier.isProgrammaticInteractionEvent(
                AccessibilityEventType.VIEW_CLICKED,
                now = 4_999L,
                context = context
            )
        )
        assertFalse(
            classifier.isProgrammaticInteractionEvent(
                AccessibilityEventType.VIEW_CLICKED,
                now = 5_000L,
                context = context
            )
        )
    }

    @Test
    fun coordinateDoubleTapOnlySuppressesClicksInsideItsProgrammaticWindow() {
        val context = context(
            phase = AccountBrowsePhase.VERIFY_DYNAMIC_FEED_REFRESH,
            ignoreManualEventsUntil = 8_000L,
            programmaticActionLabel = "Freedom COORDINATE_DOUBLE_TAP 首页刷新动态"
        )
        assertTrue(
            classifier.isProgrammaticInteractionEvent(
                AccessibilityEventType.VIEW_CLICKED,
                now = 7_999L,
                context = context
            )
        )
        assertFalse(
            classifier.isProgrammaticInteractionEvent(
                AccessibilityEventType.VIEW_CLICKED,
                now = 8_000L,
                context = context
            )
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

class AccountBrowseInteractionEvidenceClassifierTest {
    private val classifier = AccountBrowseInteractionEvidenceClassifier()



    @Test
    fun startupListLayoutScrollIsLoggedAsStartupEvidenceNotManualCandidate() {
        val result = classifier.classifyTargetEvent(
            event = event(AccessibilityEventType.VIEW_SCROLLED),
            now = 2_000L,
            isRecyclerView = true,
            context = context(
                phase = AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB,
                dynamicTabWaitStartedAt = 1_000L
            ),
            lastProgrammaticScrollAt = 0L,
            lastProgrammaticScrollLabel = ""
        )

        assertEquals("STARTUP_OR_LAYOUT_EVENT", result.category)
        assertTrue(result.description.contains("不触发暂停"))
    }

    @Test
    fun closeSemanticClickWithRecentTouchIsOnlyACorrelatedCloseCandidate() {
        val result = classifier.classifyTargetEvent(
            event = event(
                type = AccessibilityEventType.VIEW_CLICKED,
                source = source(viewId = "momo:id/btn_close", text = "关闭")
            ),
            now = 10_000L,
            isRecyclerView = false,
            context = context(lastGlobalTouchEventAt = 9_800L),
            lastProgrammaticScrollAt = 0L,
            lastProgrammaticScrollLabel = ""
        )

        assertEquals("TOUCH_CORRELATED_CLOSE_CONTROL_CLICK", result.category)
        assertTrue(result.hasIndependentTouchEvidence)
        assertTrue(result.isCloseControlCandidate)
        assertTrue(result.description.contains("不能确认是否关闭了广告"))
    }

    @Test
    fun closeSemanticClickWithoutTouchIsNotAssertedAsHumanOrAdClose() {
        val result = classifier.classifyTargetEvent(
            event = event(
                type = AccessibilityEventType.VIEW_CLICKED,
                source = source(viewId = "web_close_icon", description = "Close")
            ),
            now = 10_000L,
            isRecyclerView = false,
            context = context(),
            lastProgrammaticScrollAt = 0L,
            lastProgrammaticScrollLabel = ""
        )

        assertEquals("CLOSE_CONTROL_CLICK_UNCONFIRMED", result.category)
        assertTrue(!result.hasIndependentTouchEvidence)
        assertTrue(result.description.contains("不能确认是否关闭了广告"))
    }

    @Test
    fun recyclerScrollWithRecentGlobalTouchIsTouchCorrelated() {
        val result = classifier.classifyTargetEvent(
            event = event(AccessibilityEventType.VIEW_SCROLLED),
            now = 10_000L,
            isRecyclerView = true,
            context = context(lastGlobalTouchEventAt = 9_500L),
            lastProgrammaticScrollAt = 9_800L,
            lastProgrammaticScrollLabel = "Freedom dispatchGesture 自动坐标滑动"
        )

        assertEquals("TOUCH_CORRELATED_SCROLL", result.category)
        assertTrue(result.hasIndependentTouchEvidence)
    }

    @Test
    fun touchSignalGeneratedDuringFreedomGestureIsNotIndependentTouchEvidence() {
        val result = classifier.classifyTargetEvent(
            event = event(AccessibilityEventType.VIEW_SCROLLED),
            now = 10_000L,
            isRecyclerView = true,
            context = context(
                lastGlobalTouchEventAt = 9_900L,
                lastGlobalTouchEventOrigin = "Freedom 自动滑动期间收到；具体来源待确认"
            ),
            lastProgrammaticScrollAt = 0L,
            lastProgrammaticScrollLabel = ""
        )

        assertEquals("UNATTRIBUTED_TARGET_SCROLL", result.category)
        assertTrue(!result.hasIndependentTouchEvidence)
    }

    @Test
    fun scrollAfterProgrammaticDiagnosticWindowIsMarkedPossibleButNotSuppressed() {
        val result = classifier.classifyTargetEvent(
            event = event(AccessibilityEventType.VIEW_SCROLLED),
            now = 13_000L,
            isRecyclerView = true,
            context = context(
                phase = AccountBrowsePhase.WAIT_FOR_FEED_STABLE,
                ignoreManualEventsUntil = 11_000L,
                programmaticActionLabel = "Freedom dispatchGesture 自动坐标滑动"
            ),
            lastProgrammaticScrollAt = 10_000L,
            lastProgrammaticScrollLabel = "Freedom dispatchGesture 自动坐标滑动"
        )

        assertEquals("POSSIBLE_DELAYED_PROGRAMMATIC_SCROLL", result.category)
        assertTrue(result.description.contains("本诊断不改变原有人工接管判断"))
    }

    @Test
    fun uncorrelatedRecyclerScrollRemainsUnknownCandidate() {
        val result = classifier.classifyTargetEvent(
            event = event(AccessibilityEventType.VIEW_SCROLLED),
            now = 20_000L,
            isRecyclerView = true,
            context = context(),
            lastProgrammaticScrollAt = 0L,
            lastProgrammaticScrollLabel = ""
        )

        assertEquals("UNATTRIBUTED_TARGET_SCROLL", result.category)
        assertTrue(result.description.contains("来源未知"))
        assertTrue(result.description.contains("人工操作候选"))
    }


    @Test
    fun pageTransitionAfterTouchOnlyReportsTemporalCorrelation() {
        val result = classifier.describePageTransition(
            now = 12_000L,
            lastGlobalTouchEventAt = 11_700L,
            lastGlobalTouchEventName = "TYPE_TOUCH_INTERACTION_END",
            lastGlobalTouchEventOrigin = "全局触摸事件；系统未提供来源应用",
            lastTargetInteractionAt = 0L,
            lastTargetInteractionCategory = "",
            lastTargetInteractionDescription = ""
        )

        assertTrue(result.contains("全局触摸事件"))
        assertTrue(result.contains("无法定位具体按钮"))
    }

    @Test
    fun pageTransitionWithoutRecentEvidenceIsUnknown() {
        val result = classifier.describePageTransition(
            now = 20_000L,
            lastGlobalTouchEventAt = 0L,
            lastGlobalTouchEventName = "",
            lastGlobalTouchEventOrigin = "",
            lastTargetInteractionAt = 0L,
            lastTargetInteractionCategory = "",
            lastTargetInteractionDescription = ""
        )

        assertTrue(result.contains("来源未知"))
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

class AccountBrowseInteractionPolicyTest {
    private val policy = AccountBrowseInteractionPolicy()

    @Test
    fun reservedTaskSlotNeverAuthorizesAutomaticStepsDuringRecovery() {
        for (recoveryState in RecoveryTransactionState.values().filter {
            it != RecoveryTransactionState.ACTIVE
        }) {
            assertFalse(
                "Recovery state $recoveryState cannot authorize browsing actions",
                policy.mayPerformAutomaticStep(
                    sessionEnabled = true,
                    touchActive = false,
                    phase = AccountBrowsePhase.WAIT_FOR_LIST_SCROLL,
                    recoveryState = recoveryState
                )
            )
        }
    }

    @Test
    fun preservesExistingAutomaticInteractionGate() {
        assertTrue(
            policy.mayPerformAutomaticStep(
                sessionEnabled = true,
                touchActive = false,
                phase = AccountBrowsePhase.WAIT_FOR_LIST_SCROLL,
                recoveryState = RecoveryTransactionState.ACTIVE
            )
        )
        assertFalse(
            policy.mayPerformAutomaticStep(
                sessionEnabled = true,
                touchActive = true,
                phase = AccountBrowsePhase.WAIT_FOR_LIST_SCROLL,
                recoveryState = RecoveryTransactionState.ACTIVE
            )
        )
        assertFalse(
            policy.mayPerformAutomaticStep(
                sessionEnabled = true,
                touchActive = false,
                phase = AccountBrowsePhase.WAIT_FOR_FEED_STABLE,
                recoveryState = RecoveryTransactionState.VERIFYING
            )
        )
    }
}

class AccountBrowseSchedulerTest {
    @Test
    fun refusesToScheduleWhenTheEligibilityGateIsClosed() {
        val scheduler = ManualTaskScheduler()
        val browseScheduler = AccountBrowseScheduler(scheduler, canSchedule = { false }) {}

        browseScheduler.schedule(100L)

        assertEquals(0, scheduler.tasks.size)
    }


    @Test
    fun clearsPendingBeforeRunningTheStepAndAllowsTheNextSchedule() {
        val scheduler = ManualTaskScheduler()
        var steps = 0
        val browseScheduler = AccountBrowseScheduler(scheduler, canSchedule = { true }) { steps++ }

        browseScheduler.schedule(100L)
        scheduler.run(0)
        browseScheduler.schedule(200L)

        assertEquals(1, steps)
        assertEquals(2, scheduler.tasks.size)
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

class AccountBrowseStateMachineTest {
    @Test
    fun ownsPhaseTransitionsAndReset() {
        val machine = AccountBrowseStateMachine()

        assertEquals(AccountBrowsePhase.IDLE, machine.phase)
        machine.transitionTo(AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB)
        assertEquals(AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB, machine.phase)

        machine.reset()
        assertEquals(AccountBrowsePhase.IDLE, machine.phase)
    }
}

class DetailDwellScrollPolicyTest {

    @Test
    fun ignoresRecyclerViewScrollImmediatelyAfterDetailDwellStarts() {
        assertTrue(
            DetailDwellScrollPolicy.shouldIgnore(
                isScrollEvent = true,
                isDetailActivity = true,
                isDetailDwell = true,
                isRecyclerView = true,
                elapsedSinceDwellStartMs = 500L
            )
        )
    }

    @Test
    fun ignoresScrollUntilGracePeriodBoundary() {
        assertTrue(
            DetailDwellScrollPolicy.shouldIgnore(
                isScrollEvent = true,
                isDetailActivity = true,
                isDetailDwell = true,
                isRecyclerView = true,
                elapsedSinceDwellStartMs = 1_999L
            )
        )
    }

    @Test
    fun doesNotIgnoreScrollAtOrAfterGracePeriodBoundary() {
        assertFalse(
            DetailDwellScrollPolicy.shouldIgnore(
                isScrollEvent = true,
                isDetailActivity = true,
                isDetailDwell = true,
                isRecyclerView = true,
                elapsedSinceDwellStartMs = 2_000L
            )
        )
    }

    @Test
    fun doesNotIgnoreScrollOutsideDetailDwell() {
        assertFalse(
            DetailDwellScrollPolicy.shouldIgnore(
                isScrollEvent = true,
                isDetailActivity = true,
                isDetailDwell = false,
                isRecyclerView = true,
                elapsedSinceDwellStartMs = 500L
            )
        )
    }

    @Test
    fun doesNotIgnoreNonRecyclerViewOrNonScrollEvents() {
        assertFalse(
            DetailDwellScrollPolicy.shouldIgnore(
                isScrollEvent = true,
                isDetailActivity = true,
                isDetailDwell = true,
                isRecyclerView = false,
                elapsedSinceDwellStartMs = 500L
            )
        )
        assertFalse(
            DetailDwellScrollPolicy.shouldIgnore(
                isScrollEvent = false,
                isDetailActivity = true,
                isDetailDwell = true,
                isRecyclerView = true,
                elapsedSinceDwellStartMs = 500L
            )
        )
    }

    @Test
    fun doesNotIgnoreEventsFromOtherActivitiesOrNegativeElapsedTime() {
        assertFalse(
            DetailDwellScrollPolicy.shouldIgnore(
                isScrollEvent = true,
                isDetailActivity = false,
                isDetailDwell = true,
                isRecyclerView = true,
                elapsedSinceDwellStartMs = 500L
            )
        )
        assertFalse(
            DetailDwellScrollPolicy.shouldIgnore(
                isScrollEvent = true,
                isDetailActivity = true,
                isDetailDwell = true,
                isRecyclerView = true,
                elapsedSinceDwellStartMs = -1L
            )
        )
    }
}

class DynamicFeedRecoveryStartupScrollPolicyTest {
    private fun shouldIgnore(
        isScrollEvent: Boolean = true,
        isRecoveryActive: Boolean = true,
        isWaitingForDynamicTab: Boolean = true,
        isMainActivity: Boolean = true,
        isRecyclerView: Boolean = true,
        hasTouchEvidence: Boolean = false
    ): Boolean = DynamicFeedRecoveryStartupScrollPolicy.shouldIgnore(
        isScrollEvent = isScrollEvent,
        isRecoveryActive = isRecoveryActive,
        isWaitingForDynamicTab = isWaitingForDynamicTab,
        isMainActivity = isMainActivity,
        isRecyclerView = isRecyclerView,
        hasTouchEvidence = hasTouchEvidence
    )

    @Test
    fun ignoresRecyclerViewStartupScrollDuringActiveRecoveryWithoutTouchEvidence() {
        assertTrue(shouldIgnore())
    }

    @Test
    fun doesNotIgnoreWhenRecoveryIsNotActive() {
        assertFalse(shouldIgnore(isRecoveryActive = false))
    }

    @Test
    fun doesNotIgnoreOutsideDynamicTabWait() {
        assertFalse(shouldIgnore(isWaitingForDynamicTab = false))
    }

    @Test
    fun doesNotIgnoreOutsideMomoMainActivity() {
        assertFalse(shouldIgnore(isMainActivity = false))
    }

    @Test
    fun doesNotIgnoreNonRecyclerViewScrollEvents() {
        assertFalse(shouldIgnore(isRecyclerView = false))
    }

    @Test
    fun doesNotIgnoreNonScrollEvents() {
        assertFalse(shouldIgnore(isScrollEvent = false))
    }

    @Test
    fun doesNotIgnoreWhenIndependentTouchEvidenceExists() {
        assertFalse(shouldIgnore(hasTouchEvidence = true))
    }
}

class DynamicTabStartupScrollPolicyTest {
    private fun shouldIgnore(
        elapsedMs: Long = 500L,
        isScrollEvent: Boolean = true,
        isDynamicTabWait: Boolean = true,
        isFeedRecoveryActive: Boolean = false,
        isMainActivity: Boolean = true,
        isRecyclerView: Boolean = true,
        hasTouchEvidence: Boolean = false
    ): Boolean = DynamicTabStartupScrollPolicy.shouldIgnore(
        isScrollEvent = isScrollEvent,
        isDynamicTabWait = isDynamicTabWait,
        isFeedRecoveryActive = isFeedRecoveryActive,
        isMainActivity = isMainActivity,
        isRecyclerView = isRecyclerView,
        elapsedSinceWaitStartedMs = elapsedMs,
        hasTouchEvidence = hasTouchEvidence
    )

    @Test
    fun ignoresStartupRecyclerViewScrollWithoutTouchEvidence() {
        assertTrue(shouldIgnore())
    }

    @Test
    fun ignoresScrollImmediatelyBeforeGracePeriodEnds() {
        assertTrue(shouldIgnore(elapsedMs = 1_999L))
    }

    @Test
    fun doesNotIgnoreScrollAtGracePeriodBoundary() {
        assertFalse(shouldIgnore(elapsedMs = 2_000L))
    }

    @Test
    fun doesNotIgnoreScrollAfterGracePeriod() {
        assertFalse(shouldIgnore(elapsedMs = 2_001L))
    }

    @Test
    fun doesNotIgnoreWhenGlobalTouchEvidenceExists() {
        assertFalse(shouldIgnore(hasTouchEvidence = true))
    }

    @Test
    fun doesNotIgnoreOutsideDynamicTabIdentificationPhase() {
        assertFalse(shouldIgnore(isDynamicTabWait = false))
    }

    @Test
    fun doesNotIgnoreOutsideMainActivity() {
        assertFalse(shouldIgnore(isMainActivity = false))
    }

    @Test
    fun doesNotIgnoreNonRecyclerViewEvents() {
        assertFalse(shouldIgnore(isRecyclerView = false))
    }

    @Test
    fun doesNotIgnoreNonScrollEvents() {
        assertFalse(shouldIgnore(isScrollEvent = false))
    }

    @Test
    fun doesNotIgnoreNegativeElapsedTime() {
        assertFalse(shouldIgnore(elapsedMs = -1L))
    }

    @Test
    fun activeFeedRecoveryUsesSharedStartupFilterBeyondGracePeriod() {
        assertTrue(shouldIgnore(elapsedMs = 30_000L, isFeedRecoveryActive = true))
    }
}

class FeedPositionMatcherTest {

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

    @Test
    fun threeMatchingRowsCannotRestoreAnEightRowSnapshot() {
        val current = snapshot(expectedLines.take(3))

        assertFalse(
            FeedPositionMatcher.isPositionRestored(
                expectedSnapshot = snapshot(expectedLines),
                currentSnapshot = current,
                minimumMatches = 3,
                matchRatio = 0.70
            )
        )
    }



    @Test
    fun threeOfThreeMatchingRowsMeetMinimumAndRatioThresholds() {
        val threeRows = snapshot(expectedLines.take(3))

        assertTrue(
            FeedPositionMatcher.isPositionRestored(
                expectedSnapshot = threeRows,
                currentSnapshot = threeRows,
                minimumMatches = 3,
                matchRatio = 0.70
            )
        )
    }

    @Test
    fun fewerThanMinimumOriginalRowsCannotRestorePosition() {
        val twoRows = snapshot(expectedLines.take(2))

        assertFalse(
            FeedPositionMatcher.isPositionRestored(
                expectedSnapshot = twoRows,
                currentSnapshot = twoRows,
                minimumMatches = 3,
                matchRatio = 0.70
            )
        )
    }

    @Test
    fun blankSnapshotsNeverRestorePosition() {
        val threeRows = snapshot(expectedLines.take(3))

        assertFalse(
            FeedPositionMatcher.isPositionRestored(
                expectedSnapshot = "",
                currentSnapshot = threeRows,
                minimumMatches = 3,
                matchRatio = 0.70
            )
        )
        assertFalse(
            FeedPositionMatcher.isPositionRestored(
                expectedSnapshot = threeRows,
                currentSnapshot = "   ",
                minimumMatches = 3,
                matchRatio = 0.70
            )
        )
    }

    @Test
    fun additionalCurrentRowsDoNotReduceOriginalSnapshotThreshold() {
        val current = snapshot(expectedLines.take(6) + listOf("TextView:新内容@0,1400,400,1520"))

        assertTrue(
            FeedPositionMatcher.isPositionRestored(
                expectedSnapshot = snapshot(expectedLines),
                currentSnapshot = current,
                minimumMatches = 3,
                matchRatio = 0.70
            )
        )
    }

    private fun snapshot(lines: List<String>): String = lines.joinToString(" | ")
}

class FeedRefreshVerificationPolicyTest {


    @Test
    fun changedVisibleSnapshotIsRefreshEvidence() {
        assertTrue(
            FeedRefreshVerificationPolicy.hasReloadEvidence(
                snapshotChanged = true,
                recyclerContentChangeEvents = 0
            )
        )
    }



    @Test
    fun browsingCannotResumeBeforeTheListIsStable() {
        assertFalse(
            FeedRefreshVerificationPolicy.canResumeBrowsing(
                isDynamicFeedPage = true,
                snapshotChanged = true,
                recyclerContentChangeEvents = 1,
                stableSamples = 2,
                requiredStableSamples = 3
            )
        )
    }

    @Test
    fun browsingCannotResumeOnAnUnrecognizedPage() {
        assertFalse(
            FeedRefreshVerificationPolicy.canResumeBrowsing(
                isDynamicFeedPage = false,
                snapshotChanged = true,
                recyclerContentChangeEvents = 3,
                stableSamples = 3,
                requiredStableSamples = 3
            )
        )
    }

    @Test
    fun changedAndStableDynamicFeedCanBecomeTheNewBaseline() {
        assertTrue(
            FeedRefreshVerificationPolicy.canResumeBrowsing(
                isDynamicFeedPage = true,
                snapshotChanged = true,
                recyclerContentChangeEvents = 1,
                stableSamples = 3,
                requiredStableSamples = 3
            )
        )
    }

    @Test
    fun stableDynamicFeedWithRepeatedContentChangesCanBecomeTheNewBaseline() {
        assertTrue(
            FeedRefreshVerificationPolicy.canResumeBrowsing(
                isDynamicFeedPage = true,
                snapshotChanged = false,
                recyclerContentChangeEvents = 2,
                stableSamples = 3,
                requiredStableSamples = 3
            )
        )
    }



    @Test
    fun attemptCountBeyondLimitAlsoRequiresSafePause() {
        assertEquals(
            FeedRefreshVerificationPolicy.TimeoutAction.SAFE_PAUSE,
            FeedRefreshVerificationPolicy.timeoutAction(
                completedAttempts = 3,
                maxAttempts = 2
            )
        )
    }

}

class FeedReturnStabilityTest {

    @Test
    fun firstMatchingSnapshotIsNotEnough() {
        val state = FeedReturnStability.update(
            previousSnapshot = "",
            previousSamples = 0,
            currentSnapshot = "feed-A",
            isFeedPage = true,
            positionMatches = true,
            requiredSamples = 2
        )

        assertEquals("feed-A", state.lastSnapshot)
        assertEquals(1, state.stableSamples)
        assertFalse(state.isStable)
    }

    @Test
    fun sameMatchingSnapshotTwiceRestoresPosition() {
        val state = FeedReturnStability.update(
            previousSnapshot = "feed-A",
            previousSamples = 1,
            currentSnapshot = "feed-A",
            isFeedPage = true,
            positionMatches = true,
            requiredSamples = 2
        )

        assertEquals(2, state.stableSamples)
        assertTrue(state.isStable)
    }



    @Test
    fun temporarilyUnreadableSnapshotResetsPreviousMatchingSample() {
        val state = FeedReturnStability.update(
            previousSnapshot = "feed-A",
            previousSamples = 1,
            currentSnapshot = "",
            isFeedPage = true,
            positionMatches = false,
            requiredSamples = 2
        )

        assertEquals("", state.lastSnapshot)
        assertEquals(0, state.stableSamples)
        assertFalse(state.isStable)
    }

    @Test
    fun mismatchedPositionCannotAccumulateStableSamples() {
        val state = FeedReturnStability.update(
            previousSnapshot = "feed-A",
            previousSamples = 1,
            currentSnapshot = "feed-A",
            isFeedPage = true,
            positionMatches = false,
            requiredSamples = 2
        )

        assertEquals(0, state.stableSamples)
        assertFalse(state.isStable)
    }
}

class FeedReturnVerificationPolicyTest {

    @Test
    fun unavailableRootWaitsWhileReturnDeadlineIsPending() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.WAIT,
            rootAvailable = false,
            deadlineReached = false
        )
    }

    @Test
    fun unavailableRootPausesWhenReturnDeadlineExpires() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.PAUSE_ROOT_UNAVAILABLE,
            rootAvailable = false,
            deadlineReached = true
        )
    }

    @Test
    fun nonFeedPageWaitsBeforeDeadline() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.WAIT,
            isFeedPage = false,
            deadlineReached = false
        )
    }

    @Test
    fun nonFeedPagePausesAtDeadline() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.PAUSE_NOT_FEED_PAGE,
            isFeedPage = false,
            deadlineReached = true
        )
    }

    @Test
    fun feedPageWithUnmatchedOrEmptySnapshotWaitsBeforeDeadline() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.WAIT,
            isFeedPage = true,
            positionMatches = false,
            positionStable = false,
            deadlineReached = false
        )
    }

    @Test
    fun feedPageWithUnmatchedOrEmptySnapshotPausesAtDeadline() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.PAUSE_POSITION_UNCONFIRMED,
            isFeedPage = true,
            positionMatches = false,
            positionStable = false,
            deadlineReached = true
        )
    }

    @Test
    fun oneMatchingSampleWaitsUntilConsecutiveStabilityIsConfirmed() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.WAIT,
            isFeedPage = true,
            positionMatches = true,
            positionStable = false,
            deadlineReached = false
        )
    }

    @Test
    fun stableMatchingFeedPageIsAccepted() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.RESTORED,
            isFeedPage = true,
            positionMatches = true,
            positionStable = true,
            deadlineReached = false
        )
    }

    @Test
    fun stableMatchingFeedPageIsAcceptedAtDeadlineBeforeTimeoutPause() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.RESTORED,
            isFeedPage = true,
            positionMatches = true,
            positionStable = true,
            deadlineReached = true
        )
    }

    @Test
    fun wrongPageCanNeverBeAcceptedEvenIfOtherEvidenceIsMarkedStable() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.PAUSE_NOT_FEED_PAGE,
            isFeedPage = false,
            positionMatches = true,
            positionStable = true,
            deadlineReached = true
        )
    }

    private fun assertDecision(
        expected: FeedReturnVerificationPolicy.Decision,
        rootAvailable: Boolean = true,
        isFeedPage: Boolean = true,
        positionMatches: Boolean = false,
        positionStable: Boolean = false,
        deadlineReached: Boolean
    ) {
        assertEquals(
            expected,
            FeedReturnVerificationPolicy.decide(
                rootAvailable = rootAvailable,
                isFeedPage = isFeedPage,
                positionMatches = positionMatches,
                positionStable = positionStable,
                deadlineReached = deadlineReached
            )
        )
    }
}

class ImageIndexReadResultTest {
    private val window = WindowRef("com.immomo.momo", "ImageBrowser", 7L, 2430)

    @Test
    fun acceptsOneBasedCountersIncludingSingleImageAndBothBoundaries() {
        val examples = mapOf(
            "8/9" to ImageSequencePosition(8, 9),
            "3/5" to ImageSequencePosition(3, 5),
            "1/1" to ImageSequencePosition(1, 1),
            "1/9" to ImageSequencePosition(1, 9),
            "9/9" to ImageSequencePosition(9, 9),
            " 3 / 5 " to ImageSequencePosition(3, 5),
            "2147483647/2147483647" to ImageSequencePosition(Int.MAX_VALUE, Int.MAX_VALUE)
        )
        examples.forEach { (text, expected) ->
            assertEquals(text, expected, ImageSequencePosition.parse(text))
        }
    }


}


class ImageBrowsePlanningPolicyTest {
    @Test
    fun prefersDirectionWithMoreAvailableImages() {
        val examples = listOf(
            Triple(ImageSequencePosition(8, 9), ImageSwipeDirection.RIGHT, 7),
            Triple(ImageSequencePosition(2, 9), ImageSwipeDirection.LEFT, 7),
            Triple(ImageSequencePosition(1, 9), ImageSwipeDirection.LEFT, 8),
            Triple(ImageSequencePosition(9, 9), ImageSwipeDirection.RIGHT, 8),
            Triple(ImageSequencePosition(1, 2), ImageSwipeDirection.LEFT, 1),
            Triple(ImageSequencePosition(2, 2), ImageSwipeDirection.RIGHT, 1)
        )
        examples.forEach { (position, direction, limit) ->
            repeat(64) { seed ->
                val plan = requireNotNull(ImageBrowsePlanningPolicy.plan(position, Random(seed)))
                assertEquals(position, plan.startPosition)
                assertEquals(direction, plan.direction)
                assertEquals(limit, plan.maxSwipes)
                assertTrue(plan.swipeCount in 1..limit)
                assertTrue(plan.expectedEndIndex in 1..position.total)
            }
        }
    }

    @Test
    fun equalCapacityRandomizesDirectionAndCount() {
        val position = ImageSequencePosition(3, 5)
        val plans = (0 until 256).map { seed ->
            requireNotNull(ImageBrowsePlanningPolicy.plan(position, Random(seed)))
        }
        assertEquals(setOf(ImageSwipeDirection.RIGHT, ImageSwipeDirection.LEFT), plans.map { it.direction }.toSet())
        assertEquals(setOf(1, 2), plans.map { it.swipeCount }.toSet())
        assertTrue(plans.all { it.maxSwipes == 2 && it.expectedEndIndex in 1..5 })
        val positionEight = ImageSequencePosition(8, 9)
        val counts = (0 until 256).map { seed ->
            requireNotNull(ImageBrowsePlanningPolicy.plan(positionEight, Random(seed))).swipeCount
        }.toSet()
        assertEquals((1..7).toSet(), counts)
    }

    @Test(expected = IllegalArgumentException::class)
    fun directPlanConstructionCannotCrossImageBoundary() {
        ImageBrowsePlan(ImageSequencePosition(8, 9), ImageSwipeDirection.RIGHT, 8)
    }
}

class ImagePagingProgressTest {
    private fun position(n: Int, total: Int = 9) = ImageSequencePosition(n, total)

    @Test
    fun eachSwipeMustAdvanceExactlyOneImageBeforeCountChanges() {
        for (direction in ImageSwipeDirection.values()) {
            val start = position(5)
            val step = if (direction == ImageSwipeDirection.LEFT) 1 else -1
            val progress = ImagePagingProgress("window", ImageBrowsePlan(start, direction, 2), deadlineAt = 100)
            assertEquals(ImagePagingProgress.Decision.READY, progress.observe(start, 1))
            val pending = progress.copy(awaitingVerification = true)
            assertEquals(ImagePagingProgress.Decision.WAIT, pending.observe(start, 2))
            assertEquals(ImagePagingProgress.Decision.WAIT, pending.observe(null, 2))
            assertEquals(ImagePagingProgress.Decision.FINISH, pending.observe(position(5 + 2 * step), 2))
            assertEquals(ImagePagingProgress.Decision.VERIFIED, pending.observe(position(5 + step), 2))
            val next = pending.markVerified(200)
            assertEquals(1, next.confirmedSwipes)
            assertFalse(next.finished)
            assertEquals(ImagePagingProgress.Decision.READY, next.observe(position(5 + step), 3))
            val done = next.copy(awaitingVerification = true).markVerified(300)
            assertTrue(done.finished)
            assertEquals(ImagePagingProgress.Decision.FINISH, done.observe(position(5 + 2 * step), 4))
        }
    }

    @Test
    fun uncertainOrChangedEvidenceNeverAuthorizesBlindRepeat() {
        val progress = ImagePagingProgress("window", ImageBrowsePlan(position(5), ImageSwipeDirection.LEFT, 2),
            awaitingVerification = true, deadlineAt = 100)
        assertEquals(ImagePagingProgress.Decision.WAIT, progress.observe(null, 99))
        assertEquals(ImagePagingProgress.Decision.FINISH, progress.observe(null, 100))
        assertEquals(ImagePagingProgress.Decision.FINISH, progress.observe(position(5), 100))
        assertEquals(ImagePagingProgress.Decision.FINISH, progress.observe(position(6, 8), 20))
        assertEquals(ImagePagingProgress.Decision.FINISH, progress.observe(position(4), 20))
        assertTrue(progress.copy(stopAfterVerification = true).markVerified(200).finished)
    }

    @Test
    fun singleImageAndMissingCounterDoNotPreventSafeReturn() {
        val initial = ImagePagingProgress("window", deadlineAt = 100)
        assertEquals(ImagePagingProgress.Decision.FINISH, initial.observe(position(1, 1), 1))
        assertEquals(ImagePagingProgress.Decision.WAIT, initial.observe(null, 1))
        assertEquals(ImagePagingProgress.Decision.FINISH, initial.observe(null, 100))
        assertEquals(ImagePagingProgress.Decision.READY, initial.observe(position(5), 1))
    }
}

class AccountBrowseTaskTest {
    @Test
    fun task_activation_is_idempotent_and_stop_returns_to_idle() {
        val task = AccountBrowseTask(FakeAccountBrowseRuntime.create())

        assertTrue(task.start())
        assertFalse(task.start())
        assertEquals(AccountBrowseTask.Status.RUNNING, task.status)

        task.stop({}, {})

        assertEquals(AccountBrowseTask.Status.IDLE, task.status)
    }
}

private object FakeAccountBrowseRuntime {
    fun create(): AccountBrowseRuntime = AccountBrowseRuntime(
        scheduler = object : com.freedom.core.runtime.TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit) =
                com.freedom.core.runtime.ScheduledTask { }
        },
        canScheduleStep = { false },
        isSessionEnabled = { false },
        isTouchActive = { false },
        targetPackage = { "com.immomo.momo" },
        onResetSession = {},
        actions = AccountBrowseRuntime.Actions(
            waitForDynamicTab = {}, verifyNavigationAction = {}, refreshDynamicFeed = {},
            verifyDynamicFeedRefresh = {}, waitForFeedStable = {}, runFirstSwipeCountdown = {},
            performFeedScroll = {}, verifyInitialSwipe = {}, openVisibleFeedCard = {},
            checkDetailPageLoaded = {}, returnFromDetailPage = {}, waitForImageBrowserReturn = {},
            waitForDetailRestabilize = {}, checkFeedListReturned = {}
        )
    )
}
