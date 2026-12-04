package com.freedom.features.accountbrowse

import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.accessibility.gesture.GestureExecutionResult
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.core.accessibility.gesture.GestureTerminalReceipt
import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.features.aireply.GoldenExternalWindowInterference
import com.freedom.features.accountbrowse.ports.ImageSequencePosition
import com.freedom.features.accountbrowse.ports.BrowsePageEvidence
import com.freedom.features.accountbrowse.ports.BrowsePageKind
import com.freedom.features.accountbrowse.ports.FeedCardAdmissionStage
import com.freedom.features.accountbrowse.ports.FeedSelectionResult
import com.freedom.core.logging.RunLogLevel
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
        for (attempt in BrowseAttempt.values()) {
            for (callbackFirst in listOf(true, false)) {
                val owner = AccountBrowseSessionStateOwner()
                val session = owner.port
                session.popupActionAttempts = 2
                session.recoveryDynamicClickAttempts = 2
                session.recoveryHomeClickAttempts = 2
                session.feedRefreshAttempts = 2
                val receipt = GestureTerminalReceipt("current") { true }
                val deferred = GestureExecutionResult("current", GestureExecutionStatus.DEFERRED)
                assertFalse(receipt.claimResult(deferred.copy(commandId = "retired")))
                assertFalse(receipt.claimSubmission(GestureSubmission.ACCEPTED))
                val callback = {
                    if (receipt.claimResult(deferred)) session.refundUndispatchedAttempt(attempt)
                }
                val submission = {
                    if (receipt.claimSubmission(GestureSubmission.DEFERRED_NOT_READY)) {
                        session.refundUndispatchedAttempt(attempt)
                    }
                }
                if (callbackFirst) {
                    callback()
                    submission()
                } else {
                    submission()
                    callback()
                }
                val remaining = listOf(session.popupActionAttempts, session.recoveryDynamicClickAttempts,
                    session.recoveryHomeClickAttempts, session.feedRefreshAttempts)
                assertEquals(BrowseAttempt.values().map { if (it == attempt) 1 else 2 }, remaining)
            }
        }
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
        verifySilentExternalWindowRecovery()
        verifyDynamicContentReturnAfterObstruction()
        verifyUnattributedInteractionKeepsRecoveryEvidence()
        verifyLocationRecoveryRequiresLiveCardNavigation()
        verifyContinuousCardAdmissionDiagnostics()
    }

    private fun verifyContinuousCardAdmissionDiagnostics() {
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask {}
        }
        val events = mutableListOf<RunDiagnosticInput>()
        var generation = 7L
        val noAction: () -> Unit = { error("Diagnostic observation must not dispatch") }
        val runtime = AccountBrowseRuntime(
            scheduler = scheduler, canScheduleStep = { true }, isSessionEnabled = { true },
            isTouchActive = { false }, targetPackage = { "pkg" }, onResetSession = {},
            actions = AccountBrowseRuntime.Actions(
                waitForDynamicTab = noAction, verifyNavigationAction = noAction,
                refreshDynamicFeed = noAction, verifyDynamicFeedRefresh = noAction,
                waitForFeedStable = noAction, runFirstSwipeCountdown = noAction,
                performFeedScroll = noAction, verifyInitialSwipe = noAction,
                openVisibleFeedCard = noAction, checkDetailPageLoaded = noAction,
                returnFromDetailPage = noAction, waitForImageBrowserReturn = noAction,
                waitForDetailRestabilize = noAction, checkFeedListReturned = noAction
            ), currentRunGeneration = { generation }, onDiagnosticLog = { events.add(it) }
        )
        val window = com.freedom.core.accessibility.api.WindowRef("pkg", "feed", 15L, 275)
        val selection = FeedSelectionResult(null, 3, 1, 1, 1, "fixture", observationWindow = window)
        val mixed = selection.blockedStages()
        assertEquals(setOf(FeedCardAdmissionStage.STRUCTURE_UNCONFIRMED,
            FeedCardAdmissionStage.SCAN_INCOMPLETE, FeedCardAdmissionStage.SAFE_REGION_INSUFFICIENT), mixed)
        val empty = FeedSelectionResult(null, 0, 0, 0, 0, "fixture")
        assertEquals(setOf(FeedCardAdmissionStage.NO_ELIGIBLE_CONTAINER), empty.blockedStages())
        assertEquals(setOf(FeedCardAdmissionStage.SCAN_INCOMPLETE),
            empty.copy(scanIncomplete = true).blockedStages())
        assertEquals(setOf(FeedCardAdmissionStage.PRE_DISPATCH_INVALIDATED),
            empty.copy(candidateInvalidated = true).blockedStages())
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_SAFE_CARD)
        runtime.recordCardAdmissionBlocked(mixed, window, selection)
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_SCROLL)
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_CARD_OPEN)
        runtime.recordCardAdmissionBlocked(setOf(FeedCardAdmissionStage.PRE_DISPATCH_INVALIDATED),
            window, actionId = "card-action")
        assertFalse(events.any { it.result == "CONTINUOUS_NO_PROGRESS" })
        runtime.recordCardAdmissionBlocked(mixed, window, selection)
        val warning = events.single { it.result == "CONTINUOUS_NO_PROGRESS" }
        assertEquals(RunLogLevel.WARN, warning.level)
        assertEquals("WAIT_FOR_CARD_OPEN", warning.previousState)
        assertEquals(window.windowId, warning.windowId)
        assertTrue(warning.message.contains("consecutiveNoProgress=3"))
        runtime.recordCardAdmissionBlocked(mixed, window, selection)
        assertEquals(1, events.count { it.result == "CONTINUOUS_NO_PROGRESS" })
        assertEquals(AccountBrowsePhase.WAIT_FOR_CARD_OPEN, runtime.phase)
        runtime.recordCardAdmissionDetailConfirmed()
        val terminal = events.single { it.result == "DETAIL_CONFIRMED" }
        assertEquals(warning.traceId, terminal.traceId)
        runtime.recordCardAdmissionBlocked(mixed, window)
        assertFalse(events.last().traceId == warning.traceId)
        generation++
        runtime.recordCardAdmissionBlocked(mixed, window)
        assertTrue(events.last().message.contains("consecutiveNoProgress=1"))
        runtime.suspendSession()
        assertEquals("INTERRUPTED", events.last().result)
    }

    private fun verifyLocationRecoveryRequiresLiveCardNavigation() {
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask {}
        }
        val noAction: () -> Unit = { error("Read-only recovery must not dispatch") }
        val runtime = AccountBrowseRuntime(
            scheduler = scheduler, canScheduleStep = { true }, isSessionEnabled = { true },
            isTouchActive = { false }, targetPackage = { "pkg" }, onResetSession = {},
            actions = AccountBrowseRuntime.Actions(
                waitForDynamicTab = noAction, verifyNavigationAction = noAction,
                refreshDynamicFeed = noAction, verifyDynamicFeedRefresh = noAction,
                waitForFeedStable = noAction, runFirstSwipeCountdown = noAction,
                performFeedScroll = noAction, verifyInitialSwipe = noAction,
                openVisibleFeedCard = noAction, checkDetailPageLoaded = noAction,
                returnFromDetailPage = noAction, waitForImageBrowserReturn = noAction,
                waitForDetailRestabilize = noAction, checkFeedListReturned = noAction
            ), currentRunGeneration = { 7L },
            recoveryTransactionManager = UnifiedRecoveryTransactionManager({ 7L })
        )
        val source = com.freedom.core.accessibility.api.WindowRef("pkg", "feed", 15L, 275)
        val destination = com.freedom.core.accessibility.api.WindowRef("pkg", "location", 16L, 367)
        val transition = com.freedom.core.accessibility.events.SelfNavigationTransition(
            "registered-action", 15L, "location", 16L, 367, 1002L)
        runtime.session.sourceFingerprint = "source"
        runtime.session.sourceSnapshot = "original-position"
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_CARD_OPEN)
        assertFalse(runtime.isLocationRecoveryWindow(destination))
        runtime.recordCardEntryDispatch(source, 1000L)
        runtime.attachCardNavigation(transition.copy(sourcePageGeneration = 14L))
        assertFalse(runtime.isLocationRecoveryWindow(destination))
        runtime.attachCardNavigation(transition)
        runtime.completeCardEntryDispatch()
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD)
        assertTrue(runtime.isLocationRecoveryWindow(destination))
        assertFalse(runtime.isLocationRecoveryWindow(destination.copy(generation = 17L)))
        assertFalse(runtime.isLocationRecoveryWindow(destination.copy(windowId = 368)))
        val page = BrowsePageEvidence("pkg", "location", BrowsePageKind.LOCATION_FEED,
            "location-window", 100, "fresh", locationWindow = destination)
        assertFalse(page.pageKind.isDynamicContent)
        runtime.observeRecoveryPage(page.copy(pageKind = BrowsePageKind.UNKNOWN, confidence = 0))
        assertFalse(runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1000L))
        assertFalse(runtime.observeDetailFingerprintReadOnly(page.copy(
            locationWindow = destination.copy(generation = 17L)), true, 100L, 1001L))
        assertFalse(runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1002L))
        assertTrue(runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1003L))
        assertEquals(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD, runtime.phase)
        assertEquals("original-position", runtime.session.sourceSnapshot)
        runtime.clearCardEntryEvidence()
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_RETURN)
        assertFalse(runtime.isLocationRecoveryWindow(destination))
        assertEquals("original-position", runtime.session.sourceSnapshot)
    }

    private fun verifyUnattributedInteractionKeepsRecoveryEvidence() {
        val classifier = AccountBrowseInteractionEventClassifier()
        val diagnostic = AccountBrowseInteractionEvidenceClassifier(classifier)
        val now = 10_000L
        val context = AccountBrowseInteractionContext(
            phase = AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD, isMainActivity = false,
            isDetailActivity = false, touchActive = false, lastGlobalTouchEventAt = 0L,
            lastGlobalTouchEventName = "", lastGlobalTouchEventOrigin = "",
            gestureInFlight = false, ignoreManualEventsUntil = 0L,
            programmaticActionLabel = "", dynamicTabWaitStartedAt = 0L,
            feedRefreshRecoveryActive = false, detailDwellStartedAt = 0L, feedRefreshActionAt = 0L
        )
        fun event(type: com.freedom.core.accessibility.events.AccessibilityEventType) =
            com.freedom.core.accessibility.events.AccessibilityEventEnvelope(
                type, "pkg", if (type == com.freedom.core.accessibility.events.AccessibilityEventType.VIEW_SCROLLED)
                    "RecyclerView" else "FrameLayout", emptySet(), now, emptyList(), null, null
            )
        val click = event(com.freedom.core.accessibility.events.AccessibilityEventType.VIEW_CLICKED)
        val scroll = event(com.freedom.core.accessibility.events.AccessibilityEventType.VIEW_SCROLLED)
        val clickEvidence = diagnostic.classifyTargetEvent(click, now, false, context, 0L, "")
        val scrollEvidence = diagnostic.classifyTargetEvent(scroll, now, true, context, 0L, "")
        assertEquals("UNATTRIBUTED_TARGET_INTERACTION", clickEvidence.category)
        assertEquals("UNATTRIBUTED_TARGET_SCROLL", scrollEvidence.category)
        assertFalse(clickEvidence.hasIndependentTouchEvidence)
        assertTrue(classifier.isUnattributedObservationHint(click, clickEvidence, false))
        assertTrue(classifier.isUnattributedObservationHint(scroll, scrollEvidence, false))
        assertTrue(classifier.classifyOrigin(click.type, now, false, context).contains("来源未知"))
        assertFalse(classifier.isUnattributedObservationHint(click, clickEvidence, true))
        val physical = click.copy(inputOriginDecision = com.freedom.core.accessibility.events.InputOriginDecision(
            com.freedom.core.accessibility.events.InputOrigin.PHYSICAL_USER,
            com.freedom.core.accessibility.events.InputOriginEvidence.PRIVILEGED_PHYSICAL_INPUT_PROVENANCE))
        assertFalse(classifier.isUnattributedObservationHint(physical, clickEvidence, false))
        val correlated = diagnostic.classifyTargetEvent(click, now, false,
            context.copy(touchActive = true), 0L, "")
        assertTrue(correlated.hasIndependentTouchEvidence)
        assertFalse(classifier.isUnattributedObservationHint(click, correlated, false))

        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask {}
        }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val lease = requireNotNull(tasks.tryAcquire("ACCOUNT_BROWSE", 1L))
        val route = PageRuntimeSessionState(1L, lease.taskId, RunMode.ACCOUNT_BROWSE, PageRuntimeLifecycle.READY)
        val noAction: () -> Unit = { error("Unexpected phase dispatch") }
        var prepared = 0
        var resumed = 0
        val runtime = AccountBrowseRuntime(
            scheduler = scheduler, canScheduleStep = { true }, isSessionEnabled = { true },
            isTouchActive = { false }, targetPackage = { "pkg" }, onResetSession = {},
            actions = AccountBrowseRuntime.Actions(
                waitForDynamicTab = noAction, verifyNavigationAction = noAction,
                refreshDynamicFeed = noAction, verifyDynamicFeedRefresh = noAction,
                waitForFeedStable = noAction, runFirstSwipeCountdown = noAction,
                performFeedScroll = noAction, verifyInitialSwipe = noAction,
                openVisibleFeedCard = noAction, checkDetailPageLoaded = { resumed++ },
                returnFromDetailPage = noAction, waitForImageBrowserReturn = noAction,
                waitForDetailRestabilize = noAction, checkFeedListReturned = noAction
            ), currentRunGeneration = { 1L },
            recoveryTransactionManager = UnifiedRecoveryTransactionManager({ 1L })
        )
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD)
        runtime.session.sourceFingerprint = "source-feed"
        runtime.session.sourceSnapshot = "original-position"
        val page = BrowsePageEvidence("pkg", "content", BrowsePageKind.VIDEO_VIEWER,
            "video-window", 100, "fresh", windowId = 71)
        val gate = UiWriteAuthorization(tasks, { 1L }, { RunMode.ACCOUNT_BROWSE }) {
            route.takeUnless { runtime.isRecoveryWriteBlocked() }
        }
        fun observeHint(event: com.freedom.core.accessibility.events.AccessibilityEventEnvelope,
                        evidence: AccountBrowseInteractionEvidence) =
            runtime.requestRecovery("UNKNOWN_TARGET_EVENT", { prepared++ }, {}, {},
                observationHint = classifier.isUnattributedObservationHint(event, evidence, false))
        observeHint(click, clickEvidence)
        assertFalse(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
        assertEquals(1, prepared)
        assertFalse(runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1000L))
        observeHint(click, clickEvidence)
        observeHint(scroll, scrollEvidence)
        assertFalse(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
        assertEquals(1, prepared)
        assertEquals("source-feed", runtime.session.sourceFingerprint)
        assertEquals("original-position", runtime.session.sourceSnapshot)
        // A real failed current-page sample still invalidates the first positive sample.
        assertFalse(runtime.observeDetailFingerprintReadOnly(page, false, 100L, 1001L))
        assertFalse(runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1002L))
        observeHint(click, clickEvidence)
        assertTrue(runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1003L))
        assertTrue(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
        runtime.performStep()
        assertEquals(1, resumed)
        assertEquals(lease, tasks.currentLease())
        assertEquals("original-position", runtime.session.sourceSnapshot)
    }

    /** Video returns without reading dwell; ordinary detail preserves dwell and neither pages images. */
    private fun verifyDynamicContentReturnAfterObstruction() {
        var dwellChoices = 0
        for (kind in listOf(BrowsePageKind.LOCATION_FEED, BrowsePageKind.VIDEO_VIEWER)) {
            assertEquals(0L, kind.readingDwellMs { dwellChoices++; 1200L })
        }
        assertEquals(0, dwellChoices)
        for (kind in listOf(BrowsePageKind.DETAIL, BrowsePageKind.IMAGE_VIEWER)) {
            assertEquals(1200L, kind.readingDwellMs { dwellChoices++; 1200L })
        }
        assertEquals(2, dwellChoices)
        for (kind in listOf(BrowsePageKind.DETAIL, BrowsePageKind.VIDEO_VIEWER)) {
            val scheduler = object : TaskScheduler {
                override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask {}
            }
            val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
            val lease = requireNotNull(tasks.tryAcquire("ACCOUNT_BROWSE", 1L))
            val route = PageRuntimeSessionState(1L, lease.taskId, RunMode.ACCOUNT_BROWSE, PageRuntimeLifecycle.READY)
            val manager = UnifiedRecoveryTransactionManager({ 1L })
            var returnRequests = 0
            var loadRequests = 0
            var touch = false
            val noAction: () -> Unit = { error("Unexpected content action") }
            val runtime = AccountBrowseRuntime(
                scheduler = scheduler, canScheduleStep = { true }, isSessionEnabled = { true },
                isTouchActive = { touch }, targetPackage = { "pkg" }, onResetSession = {},
                actions = AccountBrowseRuntime.Actions(
                    waitForDynamicTab = noAction, verifyNavigationAction = noAction,
                    refreshDynamicFeed = noAction, verifyDynamicFeedRefresh = noAction,
                    waitForFeedStable = noAction, runFirstSwipeCountdown = noAction,
                    performFeedScroll = noAction, verifyInitialSwipe = noAction,
                    openVisibleFeedCard = noAction, checkDetailPageLoaded = { loadRequests++ },
                    returnFromDetailPage = { returnRequests++ }, waitForImageBrowserReturn = noAction,
                    waitForDetailRestabilize = noAction, checkFeedListReturned = noAction
                ), currentRunGeneration = { 1L }, recoveryTransactionManager = manager
            )
            val page = BrowsePageEvidence("pkg", "content", kind, "content-window-${kind.name}",
                100, "fresh", windowId = 71)
            val unknown = page.copy(pageKind = BrowsePageKind.UNKNOWN, confidence = 0, fingerprint = "")
            runtime.transitionTo(AccountBrowsePhase.DETAIL_DWELL)
            runtime.session.sourceFingerprint = "source-feed"
            runtime.session.detailFingerprint = page.fingerprint
            runtime.initializeImagePaging(page, { error("Non-image page must not read image index") }, 100L, {})
            assertNull(runtime.session.imagePagingProgress)
            val gate = UiWriteAuthorization(tasks, { 1L }, { RunMode.ACCOUNT_BROWSE }) {
                route.takeUnless { runtime.isRecoveryWriteBlocked() }
            }
            runtime.observeRecoveryPage(unknown)
            runtime.performStep()
            assertFalse(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
            assertEquals(0, returnRequests)
            assertFalse(runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1000L))
            assertFalse(runtime.observeDetailFingerprintReadOnly(page, false, 100L, 1001L))
            assertFalse(runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1002L))
            assertFalse(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
            assertTrue(runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1003L))
            assertTrue(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
            runtime.performStep()
            assertEquals(1, returnRequests)
            assertEquals(lease, tasks.currentLease())
            val parent = page.copy(pageKind = BrowsePageKind.DETAIL, fingerprint = "parent-detail", windowId = 72)
            assertFalse(runtime.canResumeMediaParentDetail(parent, true))
            runtime.session.sourceSnapshot = "original-position"
            runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_RETURN)
            assertFalse(runtime.canResumeMediaParentDetail(parent, false))
            if (kind == BrowsePageKind.VIDEO_VIEWER) {
                assertTrue(runtime.canResumeMediaParentDetail(parent, true))
                for (invalid in listOf(
                    page, parent.copy(pageKind = BrowsePageKind.DYNAMIC_FEED),
                    parent.copy(pageKind = BrowsePageKind.LOCATION_FEED), unknown,
                    parent.copy(packageName = "other"), parent.copy(confidence = 35),
                    parent.copy(windowAvailable = false), parent.copy(fingerprint = ""),
                    parent.copy(fingerprint = page.fingerprint), parent.copy(fingerprint = "source-feed")
                )) assertFalse(runtime.canResumeMediaParentDetail(invalid, true))
                touch = true
                assertFalse(runtime.canResumeMediaParentDetail(parent, true))
                touch = false
                runtime.session.sourceSnapshot = ""
                assertFalse(runtime.canResumeMediaParentDetail(parent, true))
                runtime.session.sourceSnapshot = "original-position"

                // Simulate the adapter's phase reconciliation; this is not an Android BACK.
                runtime.session.detailFingerprint = ""
                runtime.session.lastStableFingerprint = ""
                runtime.session.stableSamples = 0
                runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD)
                assertFalse(runtime.canResumeMediaParentDetail(parent, true))
                runtime.performStep()
                assertEquals(1, loadRequests)
                assertEquals(1, returnRequests) // no second BACK from reconciliation
                assertEquals("source-feed", runtime.session.sourceFingerprint)
                assertEquals("original-position", runtime.session.sourceSnapshot)

                // Only the ordinary detail's normal load/return flow can advance again.
                runtime.session.detailFingerprint = parent.fingerprint
                runtime.transitionTo(AccountBrowsePhase.DETAIL_DWELL)
                runtime.performStep()
                assertEquals(2, returnRequests)
                runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_RETURN)
                assertEquals(lease, tasks.currentLease())
            }
            runtime.session.deadlineAt = Long.MAX_VALUE
            assertEquals(FeedReturnVerificationPolicy.Decision.WAIT,
                runtime.observeFeedReturn("wrong-position", true, false, 2))
            assertEquals(FeedReturnVerificationPolicy.Decision.WAIT,
                runtime.observeFeedReturn("original-position", true, true, 2))
            assertEquals(FeedReturnVerificationPolicy.Decision.RESTORED,
                runtime.observeFeedReturn("original-position", true, true, 2))
            assertNull(runtime.session.imagePagingProgress)
        }
    }

    /** Exercise real recovery and phase schedulers, with synthetic platform observations.
     * The fixture performs the adapter's read-only observation callback, never a gesture. */
    private fun verifySilentExternalWindowRecovery() {
        data class Pending(val delay: Long, val callback: () -> Unit, var cancelled: Boolean = false)
        val queue = mutableListOf<Pending>()
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
                val pending = Pending(delayMillis, task)
                queue += pending
                return ScheduledTask { pending.cancelled = true }
            }
        }
        fun next(): Pending? = queue.filterNot { it.cancelled }.minByOrNull { it.delay }
        fun runNext() {
            val pending = requireNotNull(next())
            pending.cancelled = true
            pending.callback()
        }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val lease = requireNotNull(tasks.tryAcquire("ACCOUNT_BROWSE", 1L))
        var route = PageRuntimeSessionState(1L, lease.taskId, RunMode.ACCOUNT_BROWSE, PageRuntimeLifecycle.READY)
        var enabled = true
        val image = BrowsePageEvidence("pkg", "ImageActivity", BrowsePageKind.IMAGE_VIEWER,
            "original-image-window", 100, "verified", windowId = 21)
        val feed = image.copy(pageKind = BrowsePageKind.DYNAMIC_FEED, fingerprint = "source-feed")
        val external = image.copy(packageName = GoldenExternalWindowInterference.PACKAGE,
            activityClass = "ExternalWindow", pageKind = BrowsePageKind.UNKNOWN, confidence = 0,
            fingerprint = "", reason = GoldenExternalWindowInterference.REASON)
        var page = image
        var imagePhaseExecutions = 0
        var returnPhaseExecutions = 0
        var nextObjectExecutions = 0
        var positionMatches = false
        lateinit var runtime: AccountBrowseRuntime
        val noAction: () -> Unit = { error("Unexpected browse phase") }
        val manager = UnifiedRecoveryTransactionManager({ 1L })
        runtime = AccountBrowseRuntime(
            scheduler = scheduler, canScheduleStep = { enabled }, isSessionEnabled = { enabled },
            isTouchActive = { false }, targetPackage = { "pkg" }, onResetSession = {},
            actions = AccountBrowseRuntime.Actions(
                waitForDynamicTab = noAction, verifyNavigationAction = noAction,
                refreshDynamicFeed = noAction, verifyDynamicFeedRefresh = noAction,
                waitForFeedStable = noAction, runFirstSwipeCountdown = noAction,
                performFeedScroll = noAction, verifyInitialSwipe = noAction,
                openVisibleFeedCard = { nextObjectExecutions++ }, checkDetailPageLoaded = noAction,
                returnFromDetailPage = { imagePhaseExecutions++ },
                waitForImageBrowserReturn = noAction, waitForDetailRestabilize = noAction,
                checkFeedListReturned = {
                    returnPhaseExecutions++
                    if (runtime.observeFeedReturn("original-position", true, positionMatches, 2) ==
                        FeedReturnVerificationPolicy.Decision.RESTORED
                    ) {
                        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_CARD_OPEN)
                        runtime.scheduleStep(500L)
                    } else runtime.scheduleStep(500L)
                }
            ), currentRunGeneration = { 1L }, recoveryTransactionManager = manager,
            onReadOnlyRecoveryObservation = {
                runtime.observeRecoveryPage(page)
                val recovered = when (page.pageKind) {
                    BrowsePageKind.IMAGE_VIEWER -> runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1000L)
                    BrowsePageKind.DYNAMIC_FEED -> runtime.observeDynamicFeedFingerprintReadOnly("stable-feed", page, true)
                    else -> false
                }
                // Same adapter boundary as AndroidAccountBrowseWorkflow: recovery
                // evidence may wake the original phase, not skip its verification.
                if (recovered && enabled) runtime.scheduleStep(500L)
            }
        )
        val gate = UiWriteAuthorization(tasks, { 1L }, { RunMode.ACCOUNT_BROWSE }) {
            route.takeUnless { runtime.isRecoveryWriteBlocked() }
        }
        runtime.transitionTo(AccountBrowsePhase.DETAIL_DWELL)
        runtime.session.sourceFingerprint = feed.fingerprint
        runtime.session.detailFingerprint = image.fingerprint
        val originalProgress = ImagePagingProgress(image.fingerprint,
            ImageBrowsePlan(ImageSequencePosition(5, 9), ImageSwipeDirection.LEFT, 2),
            awaitingVerification = true, deadlineAt = 100L)
        runtime.session.imagePagingProgress = originalProgress

        fun interrupt() {
            page = external
            route = route.copy(lifecycle = PageRuntimeLifecycle.UNCLASSIFIED)
            runtime.observeRecoveryPage(page)
            assertFalse(gate.permits(UiWriteScope.AUTONOMOUS_GESTURE))
            assertFalse(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
        }
        fun awaitProgress(owner: String, condition: () -> Boolean) =
            GoldenExternalWindowInterference.requireProgressAfterReady(owner, { next()?.delay }, ::runNext, condition)

        interrupt()
        runNext() // actual recovery timer observes the still-present external window
        assertEquals(0, imagePhaseExecutions)
        assertEquals(originalProgress, runtime.session.imagePagingProgress)
        page = image
        route = route.copy(lifecycle = PageRuntimeLifecycle.READY)
        // No target event, no direct runtime.performStep() and no manual verification sample.
        awaitProgress("BROWSE_IMAGE_ORIGINAL_PHASE") { imagePhaseExecutions == 1 }
        assertEquals(lease, tasks.currentLease())
        val resumed = requireNotNull(runtime.session.imagePagingProgress)
        assertEquals(originalProgress.fingerprint, resumed.fingerprint)
        assertEquals(0, resumed.confirmedSwipes)
        assertTrue(resumed.awaitingVerification)
        assertEquals(ImagePagingProgress.Decision.VERIFIED, resumed.observe(ImageSequencePosition(6, 9), 1002L))
        val confirmed = runtime.markImagePagingVerified(resumed, 1200L)
        assertEquals(1, confirmed.confirmedSwipes)

        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_RETURN)
        runtime.session.deadlineAt = Long.MAX_VALUE
        interrupt()
        runNext()
        assertEquals(0, returnPhaseExecutions)
        assertEquals(0, nextObjectExecutions)
        page = feed
        route = route.copy(lifecycle = PageRuntimeLifecycle.READY)
        awaitProgress("BROWSE_BACK_ORIGINAL_PHASE") { returnPhaseExecutions == 1 }
        assertEquals(0, nextObjectExecutions)
        positionMatches = true
        awaitProgress("BROWSE_BACK_FIRST_POSITION_SAMPLE") { returnPhaseExecutions == 2 }
        assertEquals(0, nextObjectExecutions)
        awaitProgress("BROWSE_BACK_VERIFIED_CONTINUATION") { nextObjectExecutions == 1 }
        assertEquals(1, nextObjectExecutions)
        assertEquals(lease, tasks.currentLease())

        // Stop with a real recovery callback queued; even a dequeued old callback
        // must not restart the business or execute the next phase.
        interrupt()
        val retired = queue.filterNot { it.cancelled }.map { it.callback }
        assertTrue(retired.isNotEmpty())
        enabled = false
        route = route.copy(lifecycle = PageRuntimeLifecycle.STOPPING)
        runtime.resetSession(beforeReset = {}, afterReset = {})
        assertTrue(tasks.release(lease))
        retired.forEach { it() }
        assertFalse(gate.permits(UiWriteScope.AUTONOMOUS_GESTURE))
        assertEquals(1, nextObjectExecutions)
        assertEquals(1, imagePhaseExecutions)
        assertNull(tasks.currentLease())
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
