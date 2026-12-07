package com.freedom.core.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assert.assertFalse
import com.freedom.core.accessibility.events.AccessibilityEventType
import com.freedom.core.accessibility.api.WindowRef

/** P0 regression coverage for the read-only page-routing boundary. */
class PageFingerprintRouterTest {
    private fun page(
        semanticPage: String,
        packageName: String = "com.immomo.momo",
        adapterFingerprint: String? = null
    ) = PageFingerprint(
        packageName = packageName,
        activityClass = "com.immomo.momo.ui.ChatActivity",
        semanticPage = semanticPage,
        adapterFingerprint = adapterFingerprint
    )


    @Test
    fun duplicateRegistrationReplacesMatcherWithoutDuplicatingOrReorderingRoute() {
        val router = PageFingerprintRouter()
        val candidate = page("CHAT_LIST")
        router.register(PageFingerprintRoute("FIRST") { true })
        router.register(PageFingerprintRoute("SECOND") { true })
        assertEquals("FIRST", router.match(candidate))

        router.register(PageFingerprintRoute("FIRST") { false })
        assertEquals(listOf("FIRST", "SECOND"), router.registeredRouteIds().toList())
        assertEquals("SECOND", router.match(candidate))

        router.register(PageFingerprintRoute("FIRST") { true })
        assertEquals(listOf("FIRST", "SECOND"), router.registeredRouteIds().toList())
        assertEquals("FIRST", router.match(candidate))
    }

    @Test
    fun unregisterAndLaterReregisterRestoreCorrectRoutePriority() {
        val router = PageFingerprintRouter()
        val candidate = page("CHAT_LIST")
        router.register(PageFingerprintRoute("FIRST") { true })
        router.register(PageFingerprintRoute("SECOND") { true })

        router.unregister("FIRST")
        assertEquals("SECOND", router.match(candidate))
        router.unregister("SECOND")
        assertNull(router.match(candidate))
        assertTrue(router.registeredRouteIds().isEmpty())

        router.register(PageFingerprintRoute("SECOND") { true })
        router.register(PageFingerprintRoute("FIRST") { true })
        assertEquals(listOf("SECOND", "FIRST"), router.registeredRouteIds().toList())
        assertEquals("SECOND", router.match(candidate))
    }

    @Test
    fun invalidRouteRegistrationDoesNotDisturbExistingRoutes() {
        val router = PageFingerprintRouter()
        router.register(PageFingerprintRoute("VALID") { true })
        val before = router.registeredRouteIds()

        assertThrows(IllegalArgumentException::class.java) {
            router.register(PageFingerprintRoute("   ") { false })
        }
        assertEquals(before, router.registeredRouteIds())
        assertEquals("VALID", router.match(page("CHAT_LIST")))
    }

    @Test
    fun matchingRouteAdapterDoesNotInvokeCheckpointSideEffects() {
        var checkpointWrites = 0
        var comparisons = 0
        val adapter = object : PageRecoveryRouteAdapter {
            override val routeId = "RECEIVED_GREETINGS"
            override fun matches(fingerprint: PageFingerprint): Boolean {
                comparisons++
                return fingerprint.semanticPage == "GREETINGS_LIST"
            }
            override fun saveCheckpoint() {
                checkpointWrites++
            }
        }
        val router = PageFingerprintRouter()
        router.register(adapter.asRoute())

        assertNull(router.match(page("UNKNOWN")))
        assertEquals("RECEIVED_GREETINGS", router.match(page("GREETINGS_LIST")))
        assertEquals(2, comparisons)
        assertEquals(0, checkpointWrites)
    }


    @Test
    fun registeredRecoveryAdapterReplacementAndUnregisterHaveNoStaleCallback() {
        val router = PageRecoveryAdapterRegistry()
        var oldWrites = 0
        var newWrites = 0
        fun adapter(onWrite: () -> Unit) = object : PageRecoveryRouteAdapter {
            override val routeId = "AI_REPLY_PRIVATE_MESSAGES"
            override val taskId = "AI_REPLY_PRIVATE_MESSAGES"
            override fun matches(fingerprint: PageFingerprint) = fingerprint.semanticPage == "CHAT_LIST"
            override fun saveCheckpoint() = onWrite()
        }
        val old = adapter { oldWrites++ }
        val fresh = adapter { newWrites++ }
        router.register(old)
        router.register(fresh)
        assertEquals(setOf("AI_REPLY_PRIVATE_MESSAGES"), router.registeredRouteIds())
        assertEquals(fresh, router.primaryForTask("AI_REPLY_PRIVATE_MESSAGES"))
        assertEquals(fresh, router.adapterForRoute("AI_REPLY_PRIVATE_MESSAGES"))
        router.primaryForTask("AI_REPLY_PRIVATE_MESSAGES")?.saveCheckpoint()
        assertEquals(0, oldWrites)
        assertEquals(1, newWrites)
        router.unregister("AI_REPLY_PRIVATE_MESSAGES")
        assertNull(router.primaryForTask("AI_REPLY_PRIVATE_MESSAGES"))
        assertNull(router.adapterForRoute("AI_REPLY_PRIVATE_MESSAGES"))
    }


    @Test
    fun observationOnlyAndRecoveryRoutesCannotReuseTheSameRouteId() {
        val coordinator = PageObservationCoordinator(object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask =
                ScheduledTask { }
        })
        coordinator.registerFingerprintRoute(PageFingerprintRoute("SHARED") { true })
        val adapter = object : PageRecoveryRouteAdapter {
            override val routeId = "SHARED"
            override fun matches(fingerprint: PageFingerprint): Boolean = true
            override fun saveCheckpoint() = Unit
        }
        assertThrows(IllegalStateException::class.java) {
            coordinator.registerRecoveryAdapter(adapter)
        }
        assertNull(coordinator.recoveryAdapterForRoute("SHARED"))
    }

    @Test
    fun secondaryChatDetailRouteCannotReplaceMessageListCheckpointOwner() {
        val registry = PageRecoveryAdapterRegistry()
        fun route(id: String, primary: Boolean) = object : PageRecoveryRouteAdapter {
            override val routeId = id
            override val taskId = "AI_REPLY_PRIVATE_MESSAGES"
            override val primaryForTask = primary
            override fun matches(fingerprint: PageFingerprint) = true
            override fun saveCheckpoint() = Unit
        }
        val message = route("AI_REPLY_PRIVATE_MESSAGES", true)
        val chatDetail = route("AI_REPLY_CHAT_DETAIL", false)
        registry.register(message)
        registry.register(chatDetail)
        assertEquals(message, registry.primaryForTask("AI_REPLY_PRIVATE_MESSAGES"))
        assertEquals(chatDetail, registry.adapterForRoute("AI_REPLY_CHAT_DETAIL"))
        assertThrows(IllegalStateException::class.java) {
            registry.register(route("INVALID_SECOND_PRIMARY", true))
        }
        assertEquals(setOf("AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_CHAT_DETAIL"),
            registry.registeredRouteIds())
    }

    @Test
    fun sharedObservationCoordinatorRoutesWithoutStartingSnapshotWork() {
        var scheduledTasks = 0
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
                scheduledTasks++
                return object : ScheduledTask {
                    override fun cancel() = Unit
                }
            }
        }
        val observation = PageObservationCoordinator(scheduler)
        observation.registerFingerprintRoute(PageFingerprintRoute("MESSAGE_LIST") {
            it.semanticPage == "CHAT_LIST"
        })

        assertNull(observation.matchFingerprint(page("UNKNOWN")))
        assertEquals("MESSAGE_LIST", observation.matchFingerprint(page("CHAT_LIST")))
        assertEquals(setOf("MESSAGE_LIST"), observation.registeredFingerprintRouteIds())
        observation.unregisterFingerprintRoute("MESSAGE_LIST")
        assertNull(observation.matchFingerprint(page("CHAT_LIST")))
        assertTrue(observation.registeredFingerprintRouteIds().isEmpty())
        assertEquals(0, scheduledTasks)
    }
}

class PageObservationCoordinatorTest {
    @Test
    fun coalescesFullPageAndKnownRegionRequestsIndependently() {
        val scheduler = FakeScheduler()
        var now = 0L
        var fullPageSnapshots = 0
        var regionSnapshots = 0
        val coordinator = PageObservationCoordinator(scheduler, nowMillis = { now })
        val fullPage = coordinator.registerChannel(
            channelId = "full-page",
            quietPeriodMs = 250L,
            maxWaitMs = 1_200L,
            onObservationRequested = { fullPageSnapshots++ }
        )
        val knownRegion = coordinator.registerChannel(
            channelId = "known-region",
            quietPeriodMs = 450L,
            maxWaitMs = 1_200L,
            onObservationRequested = { regionSnapshots++ }
        )

        fullPage.requestSnapshot()
        now = 50L
        fullPage.requestSnapshot()
        knownRegion.requestSnapshot()

        assertTrue(fullPage.isPending())
        assertTrue(knownRegion.isPending())
        assertEquals(2, scheduler.pendingCount())

        scheduler.runNextWithDelay(250L)
        assertEquals(1, fullPageSnapshots)
        assertEquals(0, regionSnapshots)
        assertFalse(fullPage.isPending())
        assertTrue(knownRegion.isPending())

        scheduler.runNextWithDelay(450L)
        assertEquals(1, fullPageSnapshots)
        assertEquals(1, regionSnapshots)
        assertFalse(knownRegion.isPending())
    }

    @Test
    fun fullPageNavigationCanCancelRegionRefreshWithoutCancellingFullPageRequest() {
        val scheduler = FakeScheduler()
        var fullPageSnapshots = 0
        var regionSnapshots = 0
        val coordinator = PageObservationCoordinator(scheduler)
        val fullPage = coordinator.registerChannel(
            channelId = "full-page",
            quietPeriodMs = 300L,
            maxWaitMs = 1_200L,
            onObservationRequested = { fullPageSnapshots++ }
        )
        val knownRegion = coordinator.registerChannel(
            channelId = "known-region",
            quietPeriodMs = 500L,
            maxWaitMs = 1_200L,
            onObservationRequested = { regionSnapshots++ }
        )

        fullPage.requestSnapshot()
        knownRegion.requestSnapshot()
        knownRegion.cancel()

        assertTrue(fullPage.isPending())
        assertFalse(knownRegion.isPending())
        scheduler.runNextWithDelay(300L)
        assertEquals(1, fullPageSnapshots)
        assertEquals(0, regionSnapshots)
    }

    @Test
    fun resetCancelsBothObservationChannels() {
        val scheduler = FakeScheduler()
        val coordinator = PageObservationCoordinator(scheduler)
        val fullPage = coordinator.registerChannel(
            channelId = "full-page",
            quietPeriodMs = 250L,
            maxWaitMs = 1_200L,
            onObservationRequested = {}
        )
        val knownRegion = coordinator.registerChannel(
            channelId = "known-region",
            quietPeriodMs = 450L,
            maxWaitMs = 1_200L,
            onObservationRequested = {}
        )

        fullPage.requestSnapshot()
        knownRegion.requestSnapshot()
        coordinator.resetAll()

        assertEquals(0, scheduler.pendingCount())
        assertFalse(fullPage.isPending())
        assertFalse(knownRegion.isPending())
    }

    @Test
    fun sharedCoordinatorCoalescesBusinessChannelsIndependently() {
        val scheduler = FakeScheduler()
        val coordinator = PageObservationCoordinator(scheduler)
        var aiReplySnapshots = 0
        var accountBrowseSnapshots = 0
        val aiReply = coordinator.registerChannel(
            channelId = "AI_REPLY_FULL_INSPECTION",
            quietPeriodMs = 250L,
            maxWaitMs = 1_000L,
            onObservationRequested = { aiReplySnapshots++ }
        )
        val accountBrowse = coordinator.registerChannel(
            channelId = "ACCOUNT_BROWSE_PAGE_OBSERVATION",
            quietPeriodMs = 300L,
            maxWaitMs = 1_200L,
            onObservationRequested = { accountBrowseSnapshots++ }
        )

        aiReply.requestSnapshot()
        aiReply.requestSnapshot()
        accountBrowse.requestSnapshot()
        accountBrowse.requestSnapshot()

        assertEquals(
            setOf("AI_REPLY_FULL_INSPECTION", "ACCOUNT_BROWSE_PAGE_OBSERVATION"),
            coordinator.registeredChannelIds()
        )
        assertEquals(2, scheduler.pendingCount())

        aiReply.cancel()
        assertFalse(aiReply.isPending())
        assertTrue(accountBrowse.isPending())
        scheduler.runNextWithDelay(300L)
        assertEquals(0, aiReplySnapshots)
        assertEquals(1, accountBrowseSnapshots)
        assertFalse(accountBrowse.isPending())

        aiReply.close()
        accountBrowse.close()
        assertTrue(coordinator.registeredChannelIds().isEmpty())
    }

    @Test
    fun closingOneSharedChannelDoesNotCancelAnotherBusinessChannel() {
        val scheduler = FakeScheduler()
        val coordinator = PageObservationCoordinator(scheduler)
        var observations = 0
        val first = coordinator.registerChannel(
            channelId = "first",
            quietPeriodMs = 200L,
            maxWaitMs = 800L,
            onObservationRequested = { observations += 1 }
        )
        val second = coordinator.registerChannel(
            channelId = "second",
            quietPeriodMs = 200L,
            maxWaitMs = 800L,
            onObservationRequested = { observations += 10 }
        )

        first.requestSnapshot()
        second.requestSnapshot()
        first.close()

        assertEquals(setOf("second"), coordinator.registeredChannelIds())
        scheduler.runNextWithDelay(200L)
        assertEquals(10, observations)
    }

    @Test
    fun signalOnlyRequestsChannelsInterestedInTheEventType() {
        val scheduler = FakeScheduler()
        val coordinator = PageObservationCoordinator(scheduler)
        var interested = 0
        var unrelated = 0
        coordinator.registerChannel("interested", 200L, 800L, { interested++ }, setOf(AccessibilityEventType.VIEW_SCROLLED))
        coordinator.registerChannel("unrelated", 200L, 800L, { unrelated++ }, setOf(AccessibilityEventType.VIEW_CLICKED))

        coordinator.signal(AccessibilityEventType.VIEW_SCROLLED)
        scheduler.runNextWithDelay(200L)

        assertEquals(1, interested)
        assertEquals(0, unrelated)
    }

    @Test
    fun modeIsolatedChannelsIgnoreEventsUntilTheirModeIsActive() {
        val scheduler = FakeScheduler()
        val coordinator = PageObservationCoordinator(scheduler)
        var aiMode = false
        var browseMode = true
        var aiReads = 0
        var browseReads = 0
        coordinator.registerChannel(
            channelId = "ai",
            quietPeriodMs = 200L,
            maxWaitMs = 800L,
            onObservationRequested = { aiReads++ },
            isEnabled = { aiMode }
        )
        coordinator.registerChannel(
            channelId = "browse",
            quietPeriodMs = 300L,
            maxWaitMs = 800L,
            onObservationRequested = { browseReads++ },
            isEnabled = { browseMode }
        )

        coordinator.signal(AccessibilityEventType.WINDOW_CONTENT_CHANGED)
        assertEquals(1, scheduler.pendingCount())
        scheduler.runNextWithDelay(300L)
        assertEquals(0, aiReads)
        assertEquals(1, browseReads)

        aiMode = true
        browseMode = false
        coordinator.signal(AccessibilityEventType.WINDOW_CONTENT_CHANGED)
        assertEquals(1, scheduler.pendingCount())
        scheduler.runNextWithDelay(200L)
        assertEquals(1, aiReads)
        assertEquals(1, browseReads)
    }

    @Test
    fun explicitReadOnlyObservationUsesTheSameSchedulerAndCanBeCancelled() {
        val scheduler = FakeScheduler()
        val coordinator = PageObservationCoordinator(scheduler)
        var observed = 0
        val cancelled = coordinator.scheduleReadOnlyObservation(350L) { observed++ }
        val ready = coordinator.scheduleReadOnlyObservation(500L) { observed++ }
        assertEquals(2, scheduler.pendingCount())

        cancelled.cancel()
        assertEquals(1, scheduler.pendingCount())
        scheduler.runNextWithDelay(500L)
        assertEquals(1, observed)
        ready.cancel()
        assertEquals(0, scheduler.pendingCount())
    }

    private class FakeScheduler : TaskScheduler {
        private data class Entry(
            val delay: Long,
            val task: () -> Unit,
            var cancelled: Boolean = false
        )

        private val entries = mutableListOf<Entry>()

        override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
            val entry = Entry(delayMillis, task)
            entries += entry
            return ScheduledTask { entry.cancelled = true }
        }

        fun pendingCount(): Int = entries.count { !it.cancelled }

        fun runNextWithDelay(delayMillis: Long) {
            val entry = entries.firstOrNull { !it.cancelled && it.delay == delayMillis }
                ?: error("No pending task with delay=$delayMillis")
            entry.cancelled = true
            entry.task()
        }
    }
}

class R02PageRoutingTraceTest {
    @Test
    fun foreignAndUnknownPagesNeverAcquireRegisteredRoute() {
        val router = PageFingerprintRouter()
        router.register(PageFingerprintRoute("LIST") {
            it.packageName == "fixture" && it.semanticPage == "CHAT_LIST" && it.adapterFingerprint == "fresh"
        })
        router.register(PageFingerprintRoute("DETAIL") {
            it.packageName == "fixture" && it.semanticPage == "CHAT_DETAIL" && it.adapterFingerprint == "fresh"
        })
        fun route(pkg: String, page: String, evidence: String?) =
            router.match(PageFingerprint(packageName = pkg, activityClass = "activity",
                semanticPage = page, adapterFingerprint = evidence))
        val trace = listOf(route("fixture", "UNKNOWN", "fresh"), route("other", "CHAT_LIST", "fresh"),
            route("fixture", "CHAT_LIST", null), route("fixture", "CHAT_LIST", "fresh"),
            route("fixture", "CHAT_DETAIL", "fresh"), route("fixture", "UNKNOWN", null))
        assertEquals(listOf(null, null, null, "LIST", "DETAIL", null), trace)
    }
}

class RunModeTest {
    @Test
    fun browseRuntimeCategoryIsStable() {
        assertEquals("account_browse", RunMode.ACCOUNT_BROWSE.storageValue)
        assertEquals(RunMode.ACCOUNT_BROWSE, RunMode.fromStorageValue("account_browse"))
    }

    @Test
    fun aiRuntimeCategoryIsStable() {
        assertEquals("ai_reply", RunMode.AI_REPLY.storageValue)
        assertEquals(RunMode.AI_REPLY, RunMode.fromStorageValue("ai_reply"))
    }

    @Test
    fun runtimeCategoryCannotBeInferredFromMissingOrAmbiguousLabels() {
        assertNull(RunMode.fromStorageValue(null))
        assertNull(RunMode.fromStorageValue("ai_reply,account_browse"))
        assertNull(RunMode.fromStorageValue(""))
    }

    @Test
    fun runtimeLabelsAreStableAndValidated() {
        assertEquals(RunMode.AI_REPLY, RunMode.fromStorageValue("ai_reply"))
        assertEquals(RunMode.ACCOUNT_BROWSE, RunMode.fromStorageValue("account_browse"))
        assertNull(RunMode.fromStorageValue("unknown"))
        assertNull(RunMode.fromStorageValue(null))
    }
}

class TargetAppReadinessTest {
    @Test
    fun startupAndUnrecognizedPagesNeverBecomeReady() {
        val controller = TargetAppReadinessController()
        controller.markStarting(RunMode.AI_REPLY, "run requested", 100L)
        assertEquals(TargetAppReadinessStatus.STARTING, controller.current().status)

        val snapshot = controller.evaluate(
            TargetAppReadinessEvidence(
                targetPackage = TARGET_PACKAGE,
                foregroundPackage = TARGET_PACKAGE,
                activityClass = "com.immomo.momo.splash.LaunchActivity",
                runMode = RunMode.AI_REPLY,
                windowId = 4,
                pageGeneration = 1L,
                activeWindowAvailable = true,
                businessPageReady = false,
                businessPageReason = "广告/启动页尚未通过页面准入"
            ),
            120L
        )

        assertEquals(TargetAppReadinessStatus.STARTING, snapshot.status)
        assertTrue(snapshot.reason.contains("广告/启动页"))
    }

    @Test
    fun incompleteRetryableSafetyInspectionRemainsStartingUntilFreshEvidenceCompletes() {
        val controller = TargetAppReadinessController(foregroundQuietPeriodMs = 0L)
        val incomplete = readyEvidence().copy(
            businessPageReady = false,
            businessPageReason = "页面安全检查尚未完整；等待新鲜快照重试",
            blockingReason = null
        )

        val deferred = controller.evaluate(incomplete, 200L)
        assertEquals(TargetAppReadinessStatus.STARTING, deferred.status)
        assertTrue(deferred.reason.contains("等待新鲜快照重试"))

        val confirmed = controller.evaluate(readyEvidence(), 300L)
        assertEquals(TargetAppReadinessStatus.READY, confirmed.status)
    }

    @Test
    fun adOverlayAndForeignForegroundAreBlocked() {
        val controller = TargetAppReadinessController()
        val ad = readyEvidence().copy(blockingReason = "检测到开屏广告")
        assertEquals(TargetAppReadinessStatus.BLOCKED, controller.evaluate(ad, 200L).status)

        val foreign = readyEvidence().copy(foregroundPackage = "com.android.systemui")
        assertEquals(TargetAppReadinessStatus.BLOCKED, controller.evaluate(foreign, 220L).status)
    }

    @Test
    fun onlyFreshCompleteEvidenceCanSetReadyAndStopInvalidatesIt() {
        val transitions = mutableListOf<com.freedom.core.logging.RunDiagnosticInput>()
        val controller = TargetAppReadinessController { transitions += it }
        val duringQuiet = controller.evaluate(readyEvidence(), 300L)
        assertEquals(TargetAppReadinessStatus.STARTING, duringQuiet.status)
        assertTrue(duringQuiet.reason.contains("静默观察中"))
        assertEquals(TargetAppReadinessStatus.STARTING, controller.evaluate(readyEvidence(), 5_299L).status)
        val ready = controller.evaluate(readyEvidence(), 5_300L)
        assertEquals(TargetAppReadinessStatus.READY, ready.status)
        assertEquals(6, ready.windowId)
        assertEquals(9L, ready.pageGeneration)

        controller.invalidate("run stopped", 5_310L)
        assertEquals(TargetAppReadinessStatus.UNKNOWN, controller.current().status)
        assertTrue(transitions.any { it.previousState == "READY" && it.currentState == "UNKNOWN" })
        assertTrue(transitions.all { it.eventType == "TARGET_APP_READINESS_TRANSITION" &&
            it.level == com.freedom.core.logging.RunLogLevel.INFO })
        val readyEvent = transitions.single { it.currentState == "READY" }
        assertEquals("PAGE_READY", readyEvent.reason)
        assertEquals(6, readyEvent.windowId)
        assertEquals(9L, readyEvent.pageGeneration)
        assertEquals(TARGET_PACKAGE, readyEvent.packageName)
        assertEquals("INVALIDATED", transitions.last().reason)
        assertNull(transitions.last().windowId)
        assertNull(transitions.last().taskId)
    }

    @Test
    fun readinessDiagnosticUsesObservedBranchRatherThanReasonKeywords() {
        val events = mutableListOf<com.freedom.core.logging.RunDiagnosticInput>()
        val controller = TargetAppReadinessController(foregroundQuietPeriodMs = 0L) { events += it }
        controller.evaluate(readyEvidence().copy(targetPackage = ""), 100L)
        assertEquals("TARGET_NOT_CONFIGURED", events.last().reason)
        assertEquals(com.freedom.core.logging.RunLogLevel.WARN, events.last().level)
        controller.evaluate(readyEvidence().copy(businessPageReady = false,
            businessPageReason = "UNKNOWN; 等待新鲜页面确认"), 200L)
        assertEquals("BUSINESS_PAGE_PENDING", events.last().reason)
        assertEquals(com.freedom.core.logging.RunLogLevel.INFO, events.last().level)
        controller.evaluate(readyEvidence().copy(activityClass = "", transactionChildWindowConfirmed = true), 300L)
        assertEquals("CHILD_READY", events.last().reason)
        assertNull(events.last().activityClass)
        assertEquals(com.freedom.core.logging.RunLogLevel.INFO, events.last().level)
    }

    @Test
    fun readinessInspectionExceptionRemainsErrorWithoutGrantingReadiness() {
        val events = mutableListOf<com.freedom.core.logging.RunDiagnosticInput>()
        val controller = TargetAppReadinessController(foregroundQuietPeriodMs = 0L) { events += it }
        val state = controller.evaluate(readyEvidence().copy(
            businessPageReady = false, businessPageReason = "unavailable",
            inspectionErrorType = "IllegalStateException"
        ), 100L)
        assertEquals(TargetAppReadinessStatus.STARTING, state.status)
        assertEquals("PAGE_INSPECTION_FAILED", events.single().reason)
        assertEquals(com.freedom.core.logging.RunLogLevel.ERROR, events.single().level)
        assertEquals("IllegalStateException", events.single().errorType)
    }

    @Test
    fun greetingsReturnRequiresFreshReadyForExactRecoveredWindowBeforeActionPreparation() {
        val controller = TargetAppReadinessController(foregroundQuietPeriodMs = 0L)
        val list = readyEvidence().copy(
            activityClass = "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity",
            windowId = 3083,
            pageGeneration = 24L
        )
        val window = WindowRef(list.targetPackage, list.activityClass, list.pageGeneration, list.windowId)
        val missing = controller.evaluate(list.copy(activityClass = ""), 100L)
        repeat(6) {
            assertFalse(missing.isReadyForWindow(window, RunMode.AI_REPLY))
        }
        val ready = controller.evaluate(list, 200L)
        assertTrue(ready.isReadyForWindow(window, RunMode.AI_REPLY))
        assertFalse(ready.isReadyForWindow(window.copy(activityClass = ""), RunMode.AI_REPLY))
        assertFalse(ready.isReadyForWindow(window.copy(windowId = 3097), RunMode.AI_REPLY))
        assertFalse(ready.isReadyForWindow(window.copy(generation = 25L), RunMode.AI_REPLY))
        assertFalse(ready.isReadyForWindow(window.copy(packageName = "other"), RunMode.AI_REPLY))
        assertFalse(ready.isReadyForWindow(window, RunMode.ACCOUNT_BROWSE))
        assertFalse(controller.evaluate(list.copy(blockingReason = "overlay"), 300L)
            .isReadyForWindow(window, RunMode.AI_REPLY))
        controller.invalidate("stop", 400L)
        assertFalse(controller.current().isReadyForWindow(window, RunMode.AI_REPLY))
    }

    @Test
    fun commandVerifiedChildWindowDoesNotRequireIndependentActivityButKeepsOtherGates() {
        val controller = TargetAppReadinessController(foregroundQuietPeriodMs = 0L)
        val child = readyEvidence().copy(activityClass = "", windowId = 4652, pageGeneration = 22L)
        assertEquals(TargetAppReadinessStatus.STARTING, controller.evaluate(child, 100L).status)
        val bound = child.copy(transactionChildWindowConfirmed = true)
        val ready = controller.evaluate(bound, 200L)
        assertEquals(TargetAppReadinessStatus.READY, ready.status)
        assertEquals("", ready.activityClass)
        assertFalse(ready.isReadyForWindow(WindowRef(child.targetPackage, "", 22L, 4652), RunMode.AI_REPLY))
        assertEquals(TargetAppReadinessStatus.STARTING,
            controller.evaluate(bound.copy(businessPageReady = false), 300L).status)
        assertEquals(TargetAppReadinessStatus.BLOCKED,
            controller.evaluate(bound.copy(blockingReason = "overlay"), 400L).status)
        assertEquals(TargetAppReadinessStatus.BLOCKED,
            controller.evaluate(bound.copy(foregroundPackage = "other"), 500L).status)
        assertEquals(TargetAppReadinessStatus.STARTING,
            controller.evaluate(bound.copy(runMode = RunMode.ACCOUNT_BROWSE,
                transactionChildWindowConfirmed = false), 600L).status)
        assertEquals(TargetAppReadinessStatus.STARTING, controller.evaluate(child, 700L).status)
    }

    @Test
    fun nearbyBoundChildUsesExistingCommandReadinessWithoutGrantingReusableWindowPermit() {
        val controller = TargetAppReadinessController(foregroundQuietPeriodMs = 0L)
        val ordinary = readyEvidence().copy(runMode = RunMode.NEARBY_BROWSE, activityClass = "",
            windowId = 791, pageGeneration = 19L)
        assertEquals(TargetAppReadinessStatus.STARTING, controller.evaluate(ordinary, 100L).status)
        val bound = ordinary.copy(transactionChildWindowConfirmed = true)
        val ready = controller.evaluate(bound, 200L)
        assertEquals(TargetAppReadinessStatus.READY, ready.status)
        assertEquals("", ready.activityClass)
        assertFalse(ready.isReadyForWindow(WindowRef(ordinary.targetPackage, "", 19L, 791), RunMode.NEARBY_BROWSE))
        assertEquals(TargetAppReadinessStatus.STARTING, controller.evaluate(bound.copy(businessPageReady = false), 300L).status)
        assertEquals(TargetAppReadinessStatus.BLOCKED, controller.evaluate(bound.copy(blockingReason = "overlay"), 400L).status)
        assertEquals(TargetAppReadinessStatus.BLOCKED, controller.evaluate(bound.copy(foregroundPackage = "foreign"), 500L).status)
        assertEquals(TargetAppReadinessStatus.STARTING, controller.evaluate(bound.copy(runMode = RunMode.ACCOUNT_BROWSE,
            transactionChildWindowConfirmed = false), 600L).status)
        assertEquals(TargetAppReadinessStatus.STARTING, controller.evaluate(ordinary, 700L).status)
    }

    @Test
    fun accountBrowseOwnedDynamicDetailMayUseExactCommandBoundWindowWithoutActivity() {
        val controller = TargetAppReadinessController(foregroundQuietPeriodMs = 0L)
        val detail = readyEvidence().copy(runMode = RunMode.ACCOUNT_BROWSE, activityClass = "", windowId = 921,
            pageGeneration = 41L)
        assertEquals(TargetAppReadinessStatus.STARTING, controller.evaluate(detail, 100L).status)
        val authorizedDetail = detail.copy(transactionChildWindowConfirmed = true)
        assertEquals(TargetAppReadinessStatus.READY, controller.evaluate(authorizedDetail, 200L).status)
        assertEquals(TargetAppReadinessStatus.STARTING,
            controller.evaluate(authorizedDetail.copy(businessPageReady = false), 300L).status)
        assertEquals(TargetAppReadinessStatus.BLOCKED,
            controller.evaluate(authorizedDetail.copy(blockingReason = "overlay"), 400L).status)
        assertEquals(TargetAppReadinessStatus.BLOCKED,
            controller.evaluate(authorizedDetail.copy(foregroundPackage = "foreign"), 500L).status)
    }

    @Test
    fun foregroundQuietHintUsesExistingClockAndDoesNotAuthorizeOrAdvanceReadiness() {
        val controller = TargetAppReadinessController()
        assertEquals(null, controller.foregroundQuietRemainingMs(100L))
        controller.observeForegroundPackage(TARGET_PACKAGE, TARGET_PACKAGE, 100L)
        assertEquals(5_000L, controller.foregroundQuietRemainingMs(100L))
        assertEquals(1L, controller.foregroundQuietRemainingMs(5_099L))
        assertEquals(0L, controller.foregroundQuietRemainingMs(5_100L))
        assertEquals(TargetAppReadinessStatus.UNKNOWN, controller.current().status)
        controller.observeForegroundPackage(TARGET_PACKAGE, "com.android.systemui", 5_200L)
        assertEquals(null, controller.foregroundQuietRemainingMs(5_200L))
    }

    @Test
    fun accountBrowseIsNotDelayedByAiReplyForegroundQuietProtection() {
        val controller = TargetAppReadinessController()
        val accountBrowse = readyEvidence().copy(runMode = RunMode.ACCOUNT_BROWSE)
        assertEquals(TargetAppReadinessStatus.READY, controller.evaluate(accountBrowse, 100L).status)
    }

    @Test
    fun leavingTargetForegroundResetsTheFiveSecondQuietWindow() {
        val controller = TargetAppReadinessController()
        assertEquals(TargetAppReadinessStatus.STARTING, controller.evaluate(readyEvidence(), 1_000L).status)
        controller.observeForegroundPackage(TARGET_PACKAGE, "com.android.systemui", 2_000L)
        assertEquals(TargetAppReadinessStatus.STARTING, controller.evaluate(readyEvidence(), 2_100L).status)
        assertEquals(TargetAppReadinessStatus.STARTING, controller.evaluate(readyEvidence(), 6_999L).status)
        assertEquals(TargetAppReadinessStatus.READY, controller.evaluate(readyEvidence(), 7_100L).status)
    }

    private fun readyEvidence() = TargetAppReadinessEvidence(
        targetPackage = TARGET_PACKAGE,
        foregroundPackage = TARGET_PACKAGE,
        activityClass = "com.immomo.momo.maintab.MaintabActivity",
        runMode = RunMode.AI_REPLY,
        windowId = 6,
        pageGeneration = 9L,
        activeWindowAvailable = true,
        businessPageReady = true,
        businessPageReason = "消息列表可操作"
    )

    private companion object {
        const val TARGET_PACKAGE = "com.immomo.momo"
    }
}
