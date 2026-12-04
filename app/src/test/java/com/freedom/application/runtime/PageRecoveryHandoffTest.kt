package com.freedom.application.runtime

import com.freedom.adapters.social.momo.MomoNavigationController
import com.freedom.adapters.social.momo.MomoDynamicCardSelector
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.adapters.social.momo.MomoDetailStructureNode
import com.freedom.adapters.social.momo.MomoDynamicDetailFingerprintPolicy
import com.freedom.adapters.social.momo.MomoDynamicDetailFingerprintSignals
import com.freedom.adapters.social.momo.MomoVideoViewerFingerprintSignals
import com.freedom.adapters.social.momo.MomoChatListSessionPolicy
import com.freedom.adapters.social.momo.MomoChatPageClassifier
import com.freedom.adapters.social.momo.MomoChatPageSignals
import com.freedom.adapters.social.momo.MomoChatPageType
import com.freedom.app.registerEntryPageRoutes
import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.runtime.PageFingerprint
import com.freedom.core.runtime.PageObservationCoordinator
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler
import com.freedom.core.runtime.ModeRuntimePort
import com.freedom.core.runtime.PageRuntimeLifecycle
import com.freedom.core.runtime.RunMode
import com.freedom.core.runtime.RunStateRepository
import com.freedom.core.runtime.RuntimeLogSink
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.TaskLease
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import java.util.ArrayDeque
import org.junit.Assert.*
import org.junit.Test

/** Shared production coordinator regression: READY alone must not strand the business owner. */
class PageRecoveryHandoffTest {
    private class State : RunStateRepository {
        private var requested = true
        override fun isRunRequested() = requested
        override fun setRunRequested(requested: Boolean) { this.requested = requested }
    }

    private class Owner(
        override val mode: RunMode,
        private val tasks: TaskCoordinator,
        private val clock: RunGenerationClock
    ) : ModeRuntimePort {
        var starts = 0
        var preparationRetries = 0
        var stops = 0
        var rejectNextNotice = false
        val recovered = mutableListOf<String>()
        var lastGuard: (() -> Boolean)? = null

        override fun onRunStarted(taskId: String, retry: Boolean): Boolean {
            if (retry) preparationRetries++ else starts++
            return tasks.tryAcquire(taskId, clock.current()) != null
        }

        override fun onPageRecovered(taskId: String, isCurrent: () -> Boolean): Boolean {
            assertTrue(isCurrent())
            if (rejectNextNotice) {
                rejectNextNotice = false
                return false
            }
            recovered += taskId
            lastGuard = isCurrent
            return true
        }

        override fun onRunStopped(reason: String) { stops++ }
        override fun onAccessibilityServiceConnected() = Unit
        override fun onAccessibilityServiceDisconnected() = Unit
        override fun onTargetApplicationEvent(event: AccessibilityEventEnvelope) = Unit
    }

    private class Fixture {
        val state = State()
        val clock = RunGenerationClock()
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val ai = Owner(RunMode.AI_REPLY, tasks, clock)
        val browse = Owner(RunMode.ACCOUNT_BROWSE, tasks, clock)
        val notices = ArrayDeque<() -> Unit>()
        val diagnosticEvents = mutableListOf<com.freedom.core.logging.RunDiagnosticInput>()
        var observationRequests = 0
        val coordinator = RunSessionCoordinator(
            state = state,
            runtimes = mapOf(ai.mode to ai, browse.mode to browse),
            log = RuntimeLogSink { },
            generationClock = clock,
            taskCoordinator = tasks,
            onObserveCurrentPage = { observationRequests++ },
            scheduleRecoveryNotification = { notices.addLast(it) },
            onDiagnosticLog = { diagnosticEvents += it }
        )
        init { coordinator.synchronizeRunRequest() }

        fun start(taskId: String, mode: RunMode): TaskLease {
            assertEquals(PageRuntimeLifecycle.READY,
                coordinator.routeIndependentPageTask(mode, taskId)?.lifecycle)
            return requireNotNull(tasks.currentLease())
        }

        fun unknown() {
            coordinator.reconcileUnclassifiedPage(clock.current(), false)
            assertEquals(PageRuntimeLifecycle.UNCLASSIFIED, coordinator.currentPageRuntimeSession()?.lifecycle)
            assertNull(coordinator.currentWriteRoute())
        }

        fun verifiedNestedPage() { coordinator.reconcileUnclassifiedPage(clock.current(), true) }

        fun drain() {
            while (notices.isNotEmpty()) notices.removeFirst().invoke()
        }
    }

    @Test fun dynamicCardBodyDoesNotIncludeLocationAuthorOrInteractionTargets() {
        // Geometry is normalized from the complete location-page row (page-2);
        // text-bearing body is an explicit candidate, not an assertion about redacted text.
        fun fact(path: List<Int>, kind: String, bounds: ScreenRect, click: Boolean = false,
                 count: Int = 0, body: Boolean = false, other: Boolean = false) =
            MomoDynamicCardSelector.CardNodeFact(path, kind, bounds, clickable = click,
                childCount = count, bodyText = body, otherInteraction = other)
        val root = ScreenRect(0, 517, 1080, 1534)
        val body = ScreenRect(38, 704, 1042, 756)
        val facts = listOf(
            fact(emptyList(), "FrameLayout", root, true, 1),
            fact(listOf(0), "ViewGroup", root, count = 4),
            fact(listOf(0,0), "ViewGroup", ScreenRect(0,555,1080,683), count = 2),
            fact(listOf(0,0,0), "FrameLayout", ScreenRect(25,555,153,683), true, 1),
            fact(listOf(0,0,0,0), "ImageView", ScreenRect(37,567,140,670)),
            fact(listOf(0,0,1), "TextView", ScreenRect(161,568,313,624), true),
            fact(listOf(0,1), "ViewGroup", ScreenRect(0,704,1080,1328), count = 2),
            fact(listOf(0,1,0), "View", body, true, body = true),
            fact(listOf(0,1,1), "ImageView", ScreenRect(38,777,348,1328), true),
            fact(listOf(0,2), "View", ScreenRect(38,1349,1080,1390), true),
            fact(listOf(0,3), "ViewGroup", ScreenRect(0,1408,1080,1511), count = 3),
            fact(listOf(0,3,0), "FrameLayout", ScreenRect(13,1408,220,1511), true),
            fact(listOf(0,3,1), "ViewGroup", ScreenRect(233,1408,440,1511), true),
            fact(listOf(0,3,2), "ViewGroup", ScreenRect(484,1408,691,1511), true)
        )
        assertEquals(body, MomoDynamicCardSelector.safeBodyBounds(facts, true))
        assertNull(MomoDynamicCardSelector.safeBodyBounds(facts, false))
        assertNull(MomoDynamicCardSelector.safeBodyBounds(facts.map {
            if (it.path == listOf(0,1,0)) it.copy(bodyText = false) else it
        }, true))
        assertNull(MomoDynamicCardSelector.safeBodyBounds(facts.map {
            if (it.path == listOf(0,1,0)) it.copy(otherInteraction = true) else it
        }, true))
        val overlap = fact(listOf(0,4), "ViewGroup", ScreenRect(38,704,338,756), true)
        assertEquals(ScreenRect(338,704,1042,756),
            MomoDynamicCardSelector.safeBodyBounds(facts + overlap, true))
        assertNull(MomoDynamicCardSelector.safeBodyBounds(facts + overlap.copy(bounds = body), true))
    }

    @Test fun homeRefreshTargetRequiresLiveExactBottomBarAndLabelGeometry() {
        // Redacted 182934-510 page-5: exact Home FrameLayout and its visible
        // text label inside the five-slot tabwidget. No fixed tap coordinate.
        val target = ScreenRect(0, 2194, 216, 2340)
        val label = ScreenRect(85, 2291, 131, 2325)
        val bar = ScreenRect(0, 2194, 1080, 2340)
        val display = ScreenRect(0, 0, 1080, 2340)
        fun accepted(
            exact: Boolean = true, sameWindow: Boolean = true, frame: Boolean = true,
            bottomBar: Boolean = true, clickable: Boolean = true,
            bounds: ScreenRect = target, labelBounds: ScreenRect = label,
            barBounds: ScreenRect = bar
        ) = MomoNavigationController.isVerifiedHomeTarget(exact, sameWindow, frame,
            bottomBar, clickable, bounds, labelBounds, barBounds, display, 1800, 2340)
        assertTrue(accepted())
        assertFalse(accepted(exact = false))
        assertFalse(accepted(sameWindow = false))
        assertFalse(accepted(frame = false))
        assertFalse(accepted(bottomBar = false))
        assertFalse(accepted(clickable = false))
        assertFalse(accepted(bounds = bar))
        assertFalse(accepted(labelBounds = ScreenRect(301, 2291, 347, 2325)))
        assertFalse(accepted(bounds = ScreenRect(0, 2194, 0, 2340)))
        assertFalse(accepted(barBounds = ScreenRect(0, 2194, 1080, 2350)))
    }

    @Test fun detailCommentPositionAndAuthorBadgesDoNotInvalidateStructuralIdentity() {
        // Anonymized complete device trees: single-image fault page-3/4/5/6 and
        // normal detail page-3. The exact control label is reconstructed from the screenshot;
        // the exported structural tree itself omits text.
        val policy = MomoDynamicDetailFingerprintPolicy
        fun n(path: List<Int>, kind: String, l: Int, t: Int, r: Int, b: Int,
              clickable: Boolean = false, text: String = "") =
            MomoDetailStructureNode(path, kind, ScreenRect(l, t, r, b), clickable, text)
        val shell = n(emptyList(), "FrameLayout", 0, 0, 1080, 2340)
        val wrapper = n(listOf(2), "ViewGroup", 0, 192, 1080, 2340)
        val list = n(listOf(2, 0), "RecyclerView", 0, 192, 1080, 2340)
        fun launcher(top: Int, index: Int): List<MomoDetailStructureNode> {
            val p = listOf(index)
            return listOf(
                n(p, "FrameLayout", 809, top, 1042, top + 115, true),
                n(p + 0, "ViewGroup", 857, top + 26, 994, top + 88),
                n(p + listOf(0, 0), "ImageView", 857, top + 26, 919, top + 88),
                n(p + listOf(0, 1), "TextView", 924, top + 31, 994, top + 83, text = "评论")
            )
        }
        for ((top, index) in listOf(2112 to 3, 1841 to 4)) {
            val controls = launcher(top, index)
            val facts = listOf(shell, wrapper, list) + controls
            val matched = policy.findCommentLaunchers(facts, list, 1080, 2340).single()
            assertEquals(controls.first(), matched)
            assertTrue(policy.sharesContentCommentShell(facts, list, matched, 1080, 2340))
            val headerAbsent = MomoDynamicDetailFingerprintSignals(
                packageMatches = true, snapshotComplete = true,
                authorAvatarEntry = false, followAction = false, overflowAction = false,
                mainContentList = true, fixedBottomCommentAction = true,
                headerControlsShareShell = false, commentActionOutsideContentList = true,
                alternateContentAndCommentShell = true
            )
            assertEquals("CONTENT_LIST_AND_EXTERNAL_COMMENT_SHELL", policy.matchedPath(headerAbsent))
            assertNull(policy.matchedPath(headerAbsent.copy(mainContentList = false)))
            assertNull(policy.matchedPath(headerAbsent.copy(fixedBottomCommentAction = false)))
            assertNull(policy.matchedPath(headerAbsent.copy(alternateContentAndCommentShell = false)))
            assertNull(policy.matchedPath(headerAbsent.copy(snapshotComplete = false)))
            assertNull(policy.matchedPath(headerAbsent.copy(packageMatches = false)))
            val duplicate = facts + launcher(top, 5)
            assertEquals(2, policy.findCommentLaunchers(duplicate, list, 1080, 2340).size)
            assertTrue(policy.findCommentLaunchers(facts.filterNot { it.text == "评论" },
                list, 1080, 2340).isEmpty())
            val inside = controls.map { it.copy(path = list.path + it.path) }
            assertTrue(policy.findCommentLaunchers(listOf(shell, wrapper, list) + inside,
                list, 1080, 2340).isEmpty())
            assertFalse(policy.sharesContentCommentShell(facts.filterNot { it == wrapper },
                list, matched, 1080, 2340))
            val otherShell = matched.copy(path = listOf(8, 4))
            assertFalse(policy.sharesContentCommentShell(facts, list, otherShell, 1080, 2340))
        }
        val author = n(listOf(0), "ViewGroup", 245, 94, 755, 198, true)
        val nameRow = n(listOf(0, 0), "ViewGroup", 245, 94, 530, 154)
        val name = n(listOf(0, 0, 0), "TextView", 245, 94, 450, 154, true)
        val metadata = n(listOf(0, 1), "TextView", 245, 154, 474, 198)
        val badgeShell = n(listOf(0, 0, 1), "LinearLayout", 460, 109, 530, 139)
        val badge = n(listOf(0, 0, 1, 0), "TextView", 460, 109, 530, 139, true)
        val noBadge = listOf(author, nameRow, name, metadata)
        val withBadge = noBadge + listOf(badgeShell, badge)
        assertTrue(policy.hasAuthorNameRows(author, noBadge))
        assertTrue(policy.hasAuthorNameRows(author, withBadge))
        assertTrue(policy.hasAuthorNameRows(author, withBadge + badge.copy(path = listOf(0, 0, 1, 1))))
        assertFalse(policy.hasAuthorNameRows(author, withBadge.filterNot { it == metadata }))
        assertFalse(policy.hasAuthorNameRows(author, withBadge.filterNot { it == name }))
        assertFalse(policy.hasAuthorNameRows(author,
            withBadge.map { if (it == metadata) it.copy(bounds = ScreenRect(245, 100, 474, 150)) else it }))
    }

    @Test fun dynamicDetailAlternateAndVideoPathsPreserveIndependentStructuralEvidence() {
        val ordinary = MomoDynamicDetailFingerprintSignals(
            packageMatches = true, snapshotComplete = true,
            authorAvatarEntry = true, followAction = true, overflowAction = true,
            mainContentList = true, fixedBottomCommentAction = true,
            headerControlsShareShell = true, commentActionOutsideContentList = true,
            alternateAuthorHeaderAndContentShell = true
        )
        val primary = "AUTHOR_HEADER_TRIO_AND_FIXED_BOTTOM_COMMENT"
        val alternate = "BACK_AUTHOR_HEADER_AND_SIBLING_CONTENT_LIST"
        assertEquals(primary, MomoDynamicDetailFingerprintPolicy.matchedPath(ordinary))
        // Real detail visits retain the sibling author header/list while the comment
        // launcher moves from the bottom band to 1841/2340 during comment loading.
        val moved = ordinary.copy(fixedBottomCommentAction = false, commentActionOutsideContentList = false)
        assertEquals(alternate, MomoDynamicDetailFingerprintPolicy.matchedPath(moved))
        assertEquals(alternate, MomoDynamicDetailFingerprintPolicy.matchedPath(
            moved.copy(authorAvatarEntry = false, headerControlsShareShell = false)))
        assertNull(MomoDynamicDetailFingerprintPolicy.matchedPath(moved.copy(
            alternateAuthorHeaderAndContentShell = false)))
        assertNull(MomoDynamicDetailFingerprintPolicy.matchedPath(moved.copy(mainContentList = false)))
        assertNull(MomoDynamicDetailFingerprintPolicy.matchedPath(moved.copy(snapshotComplete = false)))
        assertNull(MomoDynamicDetailFingerprintPolicy.matchedPath(moved.copy(packageMatches = false)))
        val video = MomoVideoViewerFingerprintSignals(
            packageMatches = true, snapshotComplete = true, videoActivityMatches = true,
            conflictingHome = false, fullScreenMedia = true, pairedTopTabs = true,
            topPublishEntry = true
        )
        assertEquals("FULL_SCREEN_MEDIA_AND_PAIRED_TOP_TABS",
            MomoDynamicDetailFingerprintPolicy.videoMatchedPath(video))
        assertEquals("FULL_SCREEN_MEDIA_AND_TOP_PUBLISH_ENTRY",
            MomoDynamicDetailFingerprintPolicy.videoMatchedPath(video.copy(pairedTopTabs = false)))
        assertNull(MomoDynamicDetailFingerprintPolicy.videoMatchedPath(video.copy(fullScreenMedia = false)))
        assertNull(MomoDynamicDetailFingerprintPolicy.videoMatchedPath(video.copy(
            pairedTopTabs = false, topPublishEntry = false)))
        assertNull(MomoDynamicDetailFingerprintPolicy.videoMatchedPath(video.copy(videoActivityMatches = false)))
        assertNull(MomoDynamicDetailFingerprintPolicy.videoMatchedPath(video.copy(conflictingHome = true)))
        assertNull(MomoDynamicDetailFingerprintPolicy.videoMatchedPath(video.copy(snapshotComplete = false)))
        assertNull(MomoDynamicDetailFingerprintPolicy.videoMatchedPath(video.copy(packageMatches = false)))
    }

    @Test fun readableNonScrollableInboxSupportsColdEntryAndBothIndependentPageSwitches() {
        // Redacted page-4/5/6 facts: one visible, enabled inbox RecyclerView with
        // positive bounds and nine children; bottom chat tab and bubble selected.
        // The device reports scrollable=false and neither directional scroll action.
        val scrollable = false
        val readable = MomoChatListSessionPolicy.isReadableInboxRecyclerView(
            boundsValid = true, enabled = true, childCount = 9
        )
        assertFalse(scrollable)
        assertTrue(readable)
        assertFalse(MomoChatListSessionPolicy.isReadableInboxRecyclerView(false, true, 9))
        assertFalse(MomoChatListSessionPolicy.isReadableInboxRecyclerView(true, false, 9))
        assertFalse(MomoChatListSessionPolicy.isReadableInboxRecyclerView(true, true, 0))
        val signals = MomoChatPageSignals(
            packageMatches = true,
            hasChatTab = true,
            messageTabSelected = true,
            hasSessionListHierarchy = true,
            hasInboxRecyclerView = readable
        )
        assertEquals(MomoChatPageType.CHAT_LIST, MomoChatPageClassifier.classify(signals))
        assertNotEquals(MomoChatPageType.CHAT_LIST,
            MomoChatPageClassifier.classify(signals.copy(hasInboxRecyclerView = false)))
        assertNotEquals(MomoChatPageType.CHAT_LIST,
            MomoChatPageClassifier.classify(signals.copy(messageTabSelected = false)))
        assertNotEquals(MomoChatPageType.CHAT_LIST,
            MomoChatPageClassifier.classify(signals.copy(hasSessionListHierarchy = false)))
        assertEquals(MomoChatPageType.UNKNOWN,
            MomoChatPageClassifier.classify(signals.copy(inspectionIncomplete = true)))
        assertEquals(MomoChatPageType.UNKNOWN,
            MomoChatPageClassifier.classify(signals.copy(packageMatches = false)))

        val router = PageObservationCoordinator(object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask =
                error("This regression uses independent observations, not a timer")
        })
        val pkg = "com.immomo.momo"
        router.registerEntryPageRoutes { pkg }
        val inbox = PageFingerprint(pkg, "", MomoChatPageClassifier.classify(signals).name)
        val browse = PageFingerprint(pkg, "", "DYNAMIC_FEED", "momo-dynamic-feed-v2")
        val pages = listOf(
            Triple(inbox, RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES"),
            Triple(browse, RunMode.ACCOUNT_BROWSE, "ACCOUNT_BROWSE")
        )
        assertNull(router.matchFingerprint(inbox.copy(semanticPage = "UNKNOWN")))
        for (startIndex in pages.indices) {
            val f = Fixture()
            val (firstFingerprint, firstMode, firstTask) = pages[startIndex]
            assertEquals("ENTRY:$firstTask", router.matchFingerprint(firstFingerprint))
            assertEquals(PageRuntimeLifecycle.READY,
                f.coordinator.routeIndependentPageTask(firstMode, firstTask)?.lifecycle)
            repeat(4) { index ->
                val (destinationFingerprint, destinationMode, destinationTask) =
                    pages[(startIndex + index + 1) % pages.size]
                val sourceLease = requireNotNull(f.tasks.currentLease())
                val sourceOwner = if (sourceLease.taskId == "ACCOUNT_BROWSE") f.browse else f.ai
                val destinationOwner = if (destinationMode == RunMode.ACCOUNT_BROWSE) f.browse else f.ai
                val sourceStops = sourceOwner.stops
                val destinationStarts = destinationOwner.starts
                f.unknown() // e.g. a transient permission prompt during navigation
                val oldGeneration = f.clock.current()
                assertEquals("ENTRY:$destinationTask", router.matchFingerprint(destinationFingerprint))
                f.coordinator.routeIndependentPageTask(destinationMode, destinationTask, oldGeneration)
                assertFalse(f.tasks.isCurrent(sourceLease))
                assertNull(f.coordinator.currentWriteRoute())
                assertTrue(f.clock.current() > oldGeneration)
                assertEquals(sourceStops + 1, sourceOwner.stops)
                assertEquals(destinationStarts, destinationOwner.starts)
                // Source-generation evidence may not start the destination.
                f.coordinator.routeIndependentPageTask(destinationMode, destinationTask, oldGeneration)
                assertNull(f.coordinator.currentWriteRoute())
                assertEquals(PageRuntimeLifecycle.READY,
                    f.coordinator.routeIndependentPageTask(destinationMode, destinationTask,
                        f.clock.current())?.lifecycle)
                assertEquals(destinationTask, f.coordinator.currentWriteRoute()?.taskId)
                assertEquals(destinationTask, f.tasks.currentLease()?.taskId)
                assertEquals(destinationStarts + 1, destinationOwner.starts)
                assertTrue(f.ai.recovered.isEmpty())
                assertTrue(f.browse.recovered.isEmpty())
            }
            f.coordinator.stop("user stop")
            assertNull(f.coordinator.currentWriteRoute())
            assertNull(f.tasks.currentLease())
        }
    }

    @Test fun heldPageObservationRequestIsReadOnlyAndScopedToCurrentTask() {
        val f = Fixture()
        val task = "AI_REPLY_RECEIVED_GREETINGS"
        val lease = f.start(task, RunMode.AI_REPLY)
        val initialRequests = f.observationRequests
        assertFalse(f.coordinator.requestHeldPageObservation(task))
        assertEquals(initialRequests, f.observationRequests)
        f.unknown()
        val held = f.coordinator.currentPageRuntimeSession()
        val before = f.observationRequests
        assertFalse(f.coordinator.requestHeldPageObservation("AI_REPLY_PRIVATE_MESSAGES"))
        assertFalse(f.coordinator.requestHeldPageObservation("ACCOUNT_BROWSE"))
        assertEquals(before, f.observationRequests)
        assertTrue(f.coordinator.requestHeldPageObservation(task))
        assertEquals(before + 1, f.observationRequests)
        assertEquals(held, f.coordinator.currentPageRuntimeSession())
        assertNull(f.coordinator.currentWriteRoute())
        assertTrue(f.tasks.isCurrent(lease))
        assertTrue(f.notices.isEmpty())
        f.verifiedNestedPage()
        assertFalse(f.coordinator.requestHeldPageObservation(task))
        f.drain()
        assertEquals(listOf(task), f.ai.recovered)
        f.unknown()
        f.coordinator.stop("user stop")
        val stoppedRequests = f.observationRequests
        assertFalse(f.coordinator.requestHeldPageObservation(task))
        assertEquals(stoppedRequests, f.observationRequests)
        assertNull(f.coordinator.currentWriteRoute())
    }

    @Test fun targetAppReadyWithinUnchangedPrivateRouteRequiresExactWindowAndLease() {
        val f = Fixture()
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        val lease = f.start(task, RunMode.AI_REPLY)
        val route = requireNotNull(f.coordinator.currentWriteRoute())
        val window = com.freedom.core.accessibility.api.WindowRef(
            "com.immomo.momo", "SettingsActivity", 26L, 2104)
        val ready = com.freedom.core.runtime.TargetAppReadinessSnapshot(
            status = com.freedom.core.runtime.TargetAppReadinessStatus.READY,
            targetPackage = window.packageName, foregroundPackage = window.packageName,
            activityClass = window.activityClass, runMode = RunMode.AI_REPLY,
            windowId = window.windowId, pageGeneration = window.generation
        )
        fun accepts(
            evidence: com.freedom.core.runtime.TargetAppReadinessSnapshot = ready,
            expectedLease: TaskLease = lease,
            expectedRouteRevision: Long = route.routeRevision,
            currentWindow: com.freedom.core.accessibility.api.WindowRef? = window
        ) = f.coordinator.isCurrentPrivateChildReadiness(
            expectedRouteRevision, expectedLease, window, evidence, currentWindow
        )
        assertFalse(accepts(ready.copy(status = com.freedom.core.runtime.TargetAppReadinessStatus.STARTING)))
        assertFalse(accepts(ready.copy(pageGeneration = 25L)))
        assertFalse(accepts(ready.copy(windowId = 2105)))
        assertFalse(accepts(ready.copy(activityClass = "OtherActivity")))
        assertFalse(accepts(ready.copy(foregroundPackage = "other.package")))
        assertFalse(accepts(ready.copy(runMode = RunMode.ACCOUNT_BROWSE)))
        assertFalse(accepts(currentWindow = null))
        assertFalse(accepts(currentWindow = com.freedom.core.accessibility.api.WindowRef(
            "com.immomo.momo", "SettingsActivity", 27L, 2104
        )))
        assertTrue(accepts())
        assertEquals(route, f.coordinator.currentWriteRoute())
        assertTrue(f.tasks.isCurrent(lease))
        assertTrue(f.notices.isEmpty())
        assertTrue(f.ai.recovered.isEmpty()) // No fabricated task-route recovery.
        assertTrue(f.diagnosticEvents.none { it.eventType == "PAGE_RECOVERY_HANDOFF" })
        assertTrue(f.tasks.release(lease))
        val replacement = requireNotNull(f.tasks.tryAcquire(task, f.clock.current()))
        assertFalse(accepts())
        assertTrue(accepts(expectedLease = replacement))
        f.unknown()
        assertFalse(accepts(expectedLease = replacement))
        f.verifiedNestedPage()
        assertFalse(accepts(expectedLease = replacement))
        val recovered = requireNotNull(f.coordinator.currentWriteRoute())
        assertTrue(accepts(expectedLease = replacement, expectedRouteRevision = recovered.routeRevision))
        f.coordinator.stop("user stop")
        assertFalse(accepts(expectedLease = replacement, expectedRouteRevision = recovered.routeRevision))
    }

    @Test fun recoveryDiagnosticsRetainSameTaskRouteAndActualNotificationOrder() {
        val f = Fixture()
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        f.start(task, RunMode.AI_REPLY)
        f.unknown()
        f.verifiedNestedPage()
        f.drain()
        val events = f.diagnosticEvents.filter { it.eventType == "PAGE_RECOVERY_HANDOFF" }
        assertEquals(listOf("INTERRUPTED", "READY", "NOTIFICATION_SCHEDULE_REQUESTED",
            "NOTIFICATION_SCHEDULE_ACCEPTED", "NOTIFICATION_DISPATCHED", "NOTIFICATION_ACCEPTED"),
            events.map { it.result })
        assertEquals(setOf(task), events.map { it.taskId }.toSet())
        assertEquals(1, events.map { it.traceId }.toSet().size)
        assertEquals(1, events.map { it.actionId }.toSet().size)
        assertTrue(events.all { it.inputOriginEvidence?.contains("businessCompletion=false") == true })
    }

    private fun verifySilentEntryPollAndStop(task: String, mode: RunMode) {
        val f = Fixture()
        val owner = if (mode == RunMode.AI_REPLY) f.ai else f.browse
        val lease = f.start(task, mode)
        data class Tick(val delay: Long, val callback: () -> Unit, var cancelled: Boolean = false)
        val ticks = ArrayDeque<Tick>()
        var externalWindowPresent = true
        lateinit var retry: EntryPageObservationRetry
        retry = EntryPageObservationRetry(
            scheduleReadOnlyObservation = { delay, callback ->
                val tick = Tick(delay, callback)
                ticks.addLast(tick)
                com.freedom.core.runtime.ScheduledTask { tick.cancelled = true }
            },
            currentRunGeneration = f.clock::current,
            isObservationAllowed = f.coordinator::isPageObservationAllowed,
            onRetry = {
                f.coordinator.reconcileUnclassifiedPage(f.clock.current(), !externalWindowPresent)
                retry.update(externalWindowPresent, keepObserving = true)
            }
        )
        fun tick() {
            val current = ticks.firstOrNull { !it.cancelled } ?: error("No independent page retry")
            ticks.remove(current)
            assertTrue(current.delay in 1L..30_000L)
            current.callback()
        }
        f.unknown()
        retry.update(true, keepObserving = true)
        tick()
        assertTrue(owner.recovered.isEmpty())
        assertNull(f.coordinator.currentWriteRoute())
        // Only platform evidence changes: no target application event is delivered.
        externalWindowPresent = false
        tick()
        assertEquals(PageRuntimeLifecycle.READY, f.coordinator.currentWriteRoute()?.lifecycle)
        assertEquals(1, f.notices.size)
        f.drain()
        assertEquals(listOf(task), owner.recovered)
        assertTrue(f.tasks.isCurrent(lease))
        externalWindowPresent = true
        tick()
        externalWindowPresent = false
        tick()
        assertEquals(1, f.notices.size)
        val retired = ticks.firstOrNull { !it.cancelled }?.callback
        assertNotNull(retired)
        f.coordinator.stop("user stop while recovery notification queued")
        retry.cancel()
        f.drain()
        retired?.invoke()
        assertEquals(listOf(task), owner.recovered)
        assertEquals(1, owner.starts)
        assertNull(f.coordinator.currentWriteRoute())
        assertNull(f.tasks.currentLease())
    }

    @Test fun sameTaskRecoveryWakesEachBusinessExactlyOncePerEpisodeWithoutRestart() {
        for ((taskId, mode) in listOf(
            "AI_REPLY_PRIVATE_MESSAGES" to RunMode.AI_REPLY,
            "AI_REPLY_RECEIVED_GREETINGS" to RunMode.AI_REPLY,
            "ACCOUNT_BROWSE" to RunMode.ACCOUNT_BROWSE
        )) {
            val f = Fixture()
            val owner = if (mode == RunMode.AI_REPLY) f.ai else f.browse
            val lease = f.start(taskId, mode)
            assertTrue(f.notices.isEmpty())
            f.unknown()
            assertTrue(f.tasks.isCurrent(lease))
            f.verifiedNestedPage()
            assertEquals(PageRuntimeLifecycle.READY, f.coordinator.currentWriteRoute()?.lifecycle)
            assertEquals(1, f.notices.size)
            repeat(3) {
                f.verifiedNestedPage()
                f.coordinator.routeIndependentPageTask(mode, taskId)
            }
            assertEquals(1, f.notices.size)
            f.drain()
            assertEquals(listOf(taskId), owner.recovered)
            f.unknown()
            assertFalse(requireNotNull(owner.lastGuard).invoke())
            // The independently selected top-level page has the same recovery contract.
            f.coordinator.routeIndependentPageTask(mode, taskId)
            f.drain()
            assertEquals(listOf(taskId, taskId), owner.recovered)
            assertEquals(1, owner.starts)
            assertEquals(0, owner.preparationRetries)
            assertEquals(0, owner.stops)
            assertTrue(f.tasks.isCurrent(lease))
            assertTrue((if (mode == RunMode.AI_REPLY) f.browse else f.ai).recovered.isEmpty())
            verifySilentEntryPollAndStop(taskId, mode)
        }
    }

    @Test fun nestedPageWaitsForExactTaskLeaseAndDoesNotLoseRecoveryAcrossStarting() {
        val f = Fixture()
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        val original = f.start(task, RunMode.AI_REPLY)
        f.unknown()
        assertTrue(f.tasks.release(original))
        f.verifiedNestedPage()
        assertEquals(PageRuntimeLifecycle.STARTING, f.coordinator.currentPageRuntimeSession()?.lifecycle)
        assertNull(f.coordinator.currentWriteRoute())
        assertTrue(f.notices.isEmpty())
        val sibling = requireNotNull(f.tasks.tryAcquire("AI_REPLY_RECEIVED_GREETINGS", f.clock.current()))
        f.verifiedNestedPage()
        assertNull(f.coordinator.currentWriteRoute())
        assertTrue(f.notices.isEmpty())
        assertTrue(f.tasks.release(sibling))
        val renewed = requireNotNull(f.tasks.tryAcquire(task, f.clock.current()))
        f.verifiedNestedPage()
        assertEquals(PageRuntimeLifecycle.READY, f.coordinator.currentWriteRoute()?.lifecycle)
        f.drain()
        assertEquals(listOf(task), f.ai.recovered)
        assertTrue(f.tasks.isCurrent(renewed))
        assertEquals(1, f.ai.starts)
    }

    @Test fun lateNoticeCannotUseAReplacedLeaseEvenWhenTaskAndGenerationAreUnchanged() {
        val f = Fixture()
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        val original = f.start(task, RunMode.AI_REPLY)
        f.unknown()
        f.verifiedNestedPage()
        assertEquals(1, f.notices.size)
        assertTrue(f.tasks.release(original))
        val replacement = requireNotNull(f.tasks.tryAcquire(task, f.clock.current()))
        f.drain()
        assertTrue(f.ai.recovered.isEmpty())
        f.verifiedNestedPage()
        assertEquals(1, f.notices.size)
        f.drain()
        assertEquals(listOf(task), f.ai.recovered)
        assertTrue(f.tasks.isCurrent(replacement))
    }

    @Test fun queuedNoticeCannotCrossUserStopOrIndependentTaskSwitch() {
        val f = Fixture()
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        f.start(task, RunMode.AI_REPLY)
        f.unknown()
        f.verifiedNestedPage()
        f.coordinator.routeIndependentPageTask(RunMode.ACCOUNT_BROWSE, "ACCOUNT_BROWSE")
        f.start("ACCOUNT_BROWSE", RunMode.ACCOUNT_BROWSE)
        f.drain()
        assertTrue(f.ai.recovered.isEmpty())
        assertTrue(f.browse.recovered.isEmpty())
        f.unknown()
        f.verifiedNestedPage()
        assertEquals(1, f.notices.size)
        f.coordinator.stop("user stop")
        f.drain()
        assertTrue(f.browse.recovered.isEmpty())
        assertNull(f.coordinator.currentWriteRoute())
        assertNull(f.tasks.currentLease())
    }

    @Test fun rejectedObservationRequestRemainsRetryableWithoutStartingAgain() {
        val f = Fixture()
        val task = "AI_REPLY_RECEIVED_GREETINGS"
        f.start(task, RunMode.AI_REPLY)
        f.unknown()
        f.ai.rejectNextNotice = true
        f.verifiedNestedPage()
        f.drain()
        assertTrue(f.ai.recovered.isEmpty())
        f.verifiedNestedPage()
        f.drain()
        assertEquals(listOf(task), f.ai.recovered)
        f.verifiedNestedPage()
        f.drain()
        assertEquals(listOf(task), f.ai.recovered)
        assertEquals(1, f.ai.starts)
        assertEquals(0, f.ai.preparationRetries)
    }
}
