package com.freedom.application.monitor

import com.freedom.core.runtime.PageRecoveryRouteAdapter
import com.freedom.core.runtime.PageObservationCoordinator
import com.freedom.core.runtime.PageFingerprint
import com.freedom.app.registerEntryPageRoutes
import com.freedom.application.ports.AppLabelResolver
import com.freedom.application.ports.MonitorPresentationSnapshot
import com.freedom.application.ports.MonitorSnapshotRepository
import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.NodeTextCapture
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.TreeInspectionRequest
import com.freedom.core.accessibility.api.WindowRef
import org.junit.Assert.*
import org.junit.Test
import com.freedom.core.accessibility.api.ActiveWindowInspectionPort
import com.freedom.core.accessibility.api.DisplayMetricsSnapshot
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.overlay.OverlayPort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler
import com.freedom.application.runtime.*

class AccessibilityTreePreviewUseCaseTest {
    @Test
    fun previewRequestsNoTextAndPersistsOnlyStructuralFields() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.example", "ChatActivity", 2),
            nodes = listOf(
                node("android.widget.FrameLayout", "", null, childCount = 1),
                node("android.widget.TextView", "com.example:id/message", "private chat text")
            ),
            visitedNodeCount = 2,
            truncated = false
        )
        var request: TreeInspectionRequest? = null
        var saved: MonitorPresentationSnapshot? = null
        var refreshCount = 0
        val repository = object : MonitorSnapshotRepository {
            override fun updateAppPage(appLabel: String?, pageLabel: String?) = Unit
            override fun save(snapshot: MonitorPresentationSnapshot) { saved = snapshot }
            override fun read() = MonitorPresentationSnapshot("", "", emptyList(), 0, false)
        }
        val useCase = AccessibilityTreePreviewUseCase(
            appLabelResolver = AppLabelResolver { "Example" },
            gateway = object : com.freedom.core.accessibility.api.ActiveWindowInspectionPort {
                override fun displayMetrics() = com.freedom.core.accessibility.api.DisplayMetricsSnapshot(1080, 2400, 3f)
                override fun inspectActiveWindow(value: TreeInspectionRequest): AccessibilityTreeSnapshot? {
                    request = value
                    return tree
                }
                override fun isWindowCurrent(window: WindowRef) = true
            },
            isRunning = { true },
            snapshotRepository = repository,
            onLog = {},
            onRefresh = { refreshCount++ }
        )
        useCase.scanActiveWindow()

        assertEquals(NodeTextCapture.NONE, request?.textCapture)
        assertEquals("节点结构预览", saved?.pageLabel)
        assertTrue(saved?.nodePreview.orEmpty().none { it.contains("private chat text") })
        assertTrue(saved?.nodePreview.orEmpty().any { it.contains("com.example:id/message") })
        assertEquals(tree.visitedNodeCount, saved?.visitedNodeCount)
        assertEquals(tree.truncated, saved?.truncated)
        assertEquals(1, refreshCount)
    }

    @Test
    fun automaticPreviewDoesNotInspectOrPersistWhenBackgroundMonitorIsNotRunning() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.example", "ChatActivity", 3),
            nodes = listOf(node("android.widget.FrameLayout", "", null)),
            visitedNodeCount = 1,
            truncated = false
        )
        var inspectCount = 0
        var saved: MonitorPresentationSnapshot? = null
        val repository = object : MonitorSnapshotRepository {
            override fun updateAppPage(appLabel: String?, pageLabel: String?) = Unit
            override fun save(snapshot: MonitorPresentationSnapshot) { saved = snapshot }
            override fun read() = MonitorPresentationSnapshot("", "", emptyList(), 0, false)
        }
        val useCase = AccessibilityTreePreviewUseCase(
            appLabelResolver = AppLabelResolver { "Example" },
            gateway = object : com.freedom.core.accessibility.api.ActiveWindowInspectionPort {
                override fun displayMetrics() = com.freedom.core.accessibility.api.DisplayMetricsSnapshot(1080, 2400, 3f)
                override fun inspectActiveWindow(value: TreeInspectionRequest): AccessibilityTreeSnapshot? {
                    inspectCount++
                    assertEquals(NodeTextCapture.NONE, value.textCapture)
                    return tree
                }
                override fun isWindowCurrent(window: WindowRef) = true
            },
            isRunning = { false },
            snapshotRepository = repository,
            onLog = {},
            onRefresh = {}
        )

        useCase.scanActiveWindow()
        assertEquals(0, inspectCount)
        assertEquals(null, saved)
    }

    @Test
    fun automaticPreviewReadsOnlyActiveWindowAndKeepsWindowSummaryBounded() {
        val first = AccessibilityTreeSnapshot(
            window = WindowRef("com.example", "ChatActivity", 5, windowId = 11),
            nodes = listOf(node("android.widget.FrameLayout", "", null).copy(windowId = 11)),
            visitedNodeCount = 1,
            truncated = false,
            windowId = 11
        )
        val dialog = AccessibilityTreeSnapshot(
            window = WindowRef("com.example", "ChatActivity", 5, windowId = 12),
            nodes = listOf(node("android.widget.FrameLayout", "", null).copy(windowId = 12)),
            visitedNodeCount = 1,
            truncated = false,
            windowId = 12
        )
        var activeWindowCalled = false
        var targetWindowsCalled = false
        var saved: MonitorPresentationSnapshot? = null
        val repository = object : MonitorSnapshotRepository {
            override fun updateAppPage(appLabel: String?, pageLabel: String?) = Unit
            override fun save(snapshot: MonitorPresentationSnapshot) { saved = snapshot }
            override fun read() = MonitorPresentationSnapshot("", "", emptyList(), 0, false)
        }
        val useCase = AccessibilityTreePreviewUseCase(
            appLabelResolver = AppLabelResolver { "Example" },
            gateway = object : com.freedom.core.accessibility.api.ActiveWindowInspectionPort {
                override fun displayMetrics() = com.freedom.core.accessibility.api.DisplayMetricsSnapshot(1080, 2400, 3f)
                override fun inspectActiveWindow(value: TreeInspectionRequest): AccessibilityTreeSnapshot? {
                    activeWindowCalled = true
                    return first
                }
                override fun inspectTargetWindows(value: TreeInspectionRequest): List<AccessibilityTreeSnapshot> {
                    targetWindowsCalled = true
                    return listOf(first, dialog)
                }
                override fun isWindowCurrent(window: WindowRef) = true
            },
            isRunning = { true },
            snapshotRepository = repository,
            onLog = {},
            onRefresh = {}
        )

        useCase.scanActiveWindow()

        assertFalse(targetWindowsCalled)
        assertTrue(activeWindowCalled)
        assertEquals(first.visitedNodeCount, saved?.visitedNodeCount)
        assertEquals(first.truncated, saved?.truncated)
        assertEquals(1, saved?.nodePreview?.size)
    }

    private fun node(className: String, viewId: String, text: String?, childCount: Int = 0) =
        AccessibilityNodeSnapshot(
            path = if (className.endsWith("FrameLayout")) com.freedom.core.accessibility.api.NodePath(emptyList())
            else com.freedom.core.accessibility.api.NodePath(listOf(0)),
            className = className,
            viewId = viewId,
            text = text,
            contentDescription = "private description",
            bounds = ScreenRect(1, 2, 30, 40),
            visible = true,
            enabled = true,
            checkable = false,
            checked = false,
            clickable = false,
            longClickable = false,
            scrollable = false,
            editable = false,
            selected = false,
            focused = false,
            childCount = childCount
        )
}

class GlobalNodeLayoutVisualizationUseCaseTest {
    @Test
    fun capturesOnlyTargetPackageWindowsAndPassesNodeSnapshotsToInteractiveOverlay() {
        val first = snapshot("com.example.target", 11, listOf(
            node("com.example.target", 11, listOf(0), ScreenRect(0, 10, 100, 60)),
            node("com.example.target", 11, listOf(1), ScreenRect(0, 10, 100, 60)),
            node("com.example.target", 11, listOf(2), ScreenRect(0, 0, 0, 0), visible = false)
        ))
        val second = snapshot("com.example.target", 12, listOf(
            node("com.example.target", 12, listOf(0), ScreenRect(100, 10, 200, 60))
        ))
        val foreign = snapshot("com.example.other", 13, listOf(
            node("com.example.other", 13, listOf(0), ScreenRect(200, 10, 300, 60))
        ))
        val gateway = FakeGateway(listOf(first, second, foreign))
        val overlay = FakeOverlay()
        val useCase = GlobalNodeLayoutVisualizationUseCase(
            gateway = gateway,
            targetPackage = { "com.example.target" },
            overlay = overlay,
            onLog = {},
            maxNodesPerScan = 50
        )

        assertTrue(useCase.show())
        assertEquals(NodeTextCapture.EPHEMERAL, gateway.request?.textCapture)
        assertEquals(1, gateway.targetWindowCalls)
        assertEquals(0, gateway.activeWindowCalls)
        assertEquals(listOf(11, 12), useCase.snapshots().map { it.windowId })
        assertEquals(2, useCase.snapshots().size)
        assertEquals(3, overlay.snapshots.flatMap { it.nodes }.count { it.visible && !it.bounds.isEmpty })
        assertEquals(1, overlay.showCount)
        assertEquals(0, overlay.clearCount)
    }

    @Test
    fun failedFreshCaptureClearsOldOverlayAndSnapshotCache() {
        val gateway = FakeGateway(listOf(snapshot("com.example.target", 11, listOf(
            node("com.example.target", 11, listOf(0), ScreenRect(0, 0, 50, 50))
        ))))
        val overlay = FakeOverlay()
        val useCase = GlobalNodeLayoutVisualizationUseCase(
            gateway = gateway,
            targetPackage = { "com.example.target" },
            overlay = overlay,
            onLog = {}
        )
        assertTrue(useCase.show())

        gateway.windows = emptyList()
        assertFalse(useCase.show())
        assertTrue(useCase.snapshots().isEmpty())
        assertEquals(1, overlay.clearCount)
    }

    @Test
    fun failedBoundsAttachmentRetainsFreshDetachedSnapshotsForHierarchyUntilCleared() {
        val fresh = snapshot("com.example.target", 11, listOf(
            node("com.example.target", 11, listOf(0), ScreenRect(0, 0, 50, 50))
        ))
        val gateway = FakeGateway(listOf(fresh))
        val overlay = FakeOverlay().apply { interactiveAttachResult = false }
        val useCase = GlobalNodeLayoutVisualizationUseCase(
            gateway = gateway,
            targetPackage = { "com.example.target" },
            overlay = overlay,
            onLog = {}
        )

        assertFalse(useCase.show())
        assertEquals(listOf(fresh), useCase.snapshots())
        assertEquals(listOf(fresh), overlay.snapshots)

        // The service clears this owner on target/window changes and lifecycle teardown.
        // The fresh detached snapshot remains available only until that invalidation runs.
        useCase.clear()
        assertTrue(useCase.snapshots().isEmpty())
        assertEquals(1, overlay.clearCount)
    }

    @Test
    fun explicitClearRemovesSnapshotCacheAndPersistentBounds() {
        val gateway = FakeGateway(listOf(snapshot("com.example.target", 11, listOf(
            node("com.example.target", 11, listOf(0), ScreenRect(0, 0, 50, 50))
        ))))
        val overlay = FakeOverlay()
        val useCase = GlobalNodeLayoutVisualizationUseCase(
            gateway = gateway,
            targetPackage = { "com.example.target" },
            overlay = overlay,
            onLog = {}
        )
        assertTrue(useCase.show())
        useCase.clear()
        assertTrue(useCase.snapshots().isEmpty())
        assertEquals(1, overlay.clearCount)
    }

    private class FakeGateway(var windows: List<AccessibilityTreeSnapshot>) : ActiveWindowInspectionPort {
        var request: TreeInspectionRequest? = null
        var activeWindowCalls = 0
        var targetWindowCalls = 0
        override fun displayMetrics() = DisplayMetricsSnapshot(1080, 1920, 3f)
        override fun inspectActiveWindow(request: TreeInspectionRequest): AccessibilityTreeSnapshot? {
            activeWindowCalls++
            return windows.firstOrNull()
        }
        override fun inspectTargetWindows(request: TreeInspectionRequest): List<AccessibilityTreeSnapshot> {
            targetWindowCalls++
            this.request = request
            return windows
        }
        override fun isWindowCurrent(window: WindowRef) = true
    }

    private class FakeOverlay : OverlayPort {
        var bounds: List<ScreenRect> = emptyList()
        var snapshots: List<AccessibilityTreeSnapshot> = emptyList()
        var showCount = 0
        var clearCount = 0
        var interactiveAttachResult = true
        override fun isMonitorAttached() = false
        override fun touchStateDescription() = ""
        override fun setMonitorTouchPassthrough(enabled: Boolean, watchdogTimeoutMillis: Long?) = true
        override fun showFirstSwipeCountdown(secondsRemaining: Int, message: String) = true
        override fun hideFirstSwipeCountdown() = Unit
        override fun refreshMonitor(appLabel: String, pageLabel: String) = Unit
        override fun clearGestureTrail() = Unit
        override fun showNodeBoundsHighlight(selectedBounds: ScreenRect, ancestorBounds: List<ScreenRect>, label: String, durationMs: Long) = true
        override fun showNodeLayoutBounds(bounds: List<ScreenRect>, label: String, durationMs: Long) = true
        override fun showPersistentNodeLayoutBounds(bounds: List<ScreenRect>, label: String): Boolean {
            this.bounds = bounds
            showCount++
            return true
        }
        override fun showInteractiveNodeLayoutBounds(
            snapshots: List<AccessibilityTreeSnapshot>,
            label: String
        ): Boolean {
            this.snapshots = snapshots
            showCount++
            return interactiveAttachResult
        }
        override fun clearNodeBoundsHighlight() {
            bounds = emptyList()
            clearCount++
        }
    }

    private fun snapshot(packageName: String, windowId: Int, nodes: List<AccessibilityNodeSnapshot>) =
        AccessibilityTreeSnapshot(
            window = WindowRef(packageName, "${packageName}.MainActivity", 1L, windowId),
            nodes = nodes,
            visitedNodeCount = nodes.size,
            truncated = false,
            windowId = windowId,
            textCapture = NodeTextCapture.NONE
        )

    private fun node(
        packageName: String,
        windowId: Int,
        path: List<Int>,
        bounds: ScreenRect,
        visible: Boolean = true
    ) = AccessibilityNodeSnapshot(
        path = NodePath(path),
        className = "android.view.View",
        viewId = "${packageName}:id/view_${path.joinToString("_")}",
        text = null,
        contentDescription = null,
        bounds = bounds,
        visible = visible,
        enabled = true,
        checkable = false,
        checked = false,
        clickable = false,
        longClickable = false,
        scrollable = false,
        editable = false,
        selected = false,
        focused = false,
        childCount = 0,
        packageName = packageName,
        windowId = windowId
    )
}

class EntryPageObservationRetryTest {
    private class Scheduler : TaskScheduler {
        data class Entry(val delay: Long, val callback: () -> Unit, var cancelled: Boolean = false)
        val entries = mutableListOf<Entry>()
        override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
            val entry = Entry(delayMillis, task)
            entries += entry
            return ScheduledTask { entry.cancelled = true }
        }
    }

    @Test
    fun unavailableEntryKeepsOneTimerAndContinuesAtLowFrequencyWithoutEvents() {
        val scheduler = Scheduler()
        var reads = 0
        lateinit var retry: EntryPageObservationRetry
        retry = EntryPageObservationRetry(scheduler::schedule, { 7L }, { true }) {
            reads++
            retry.update(true)
        }
        retry.update(true)
        retry.update(true)
        assertEquals(1, scheduler.entries.size)
        val delays = listOf(500L, 1000L, 2000L, 5000L, 10000L, 30000L, 30000L)
        delays.forEachIndexed { index, delay ->
            assertEquals(delay, scheduler.entries[index].delay)
            scheduler.entries[index].callback()
        }
        assertEquals(delays.size, reads)
        retry.update(false)
        scheduler.entries.last().callback()
        assertEquals(delays.size, reads)
    }

    @Test
    fun readyRouteKeepsOneLowFrequencyObservationAndFailureRearmsFastRetry() {
        val scheduler = Scheduler()
        var reads = 0
        lateinit var retry: EntryPageObservationRetry
        retry = EntryPageObservationRetry(scheduler::schedule, { 7L }, { true }) {
            reads++
            retry.update(false, keepObserving = true)
        }
        retry.update(false, keepObserving = true)
        repeat(100) { retry.update(false, keepObserving = true) }
        assertEquals(1, scheduler.entries.size)
        assertEquals(30000L, scheduler.entries[0].delay)
        scheduler.entries[0].callback()
        assertEquals(1, reads)
        assertEquals(30000L, scheduler.entries[1].delay)

        retry.update(true, keepObserving = true)
        assertEquals(true, scheduler.entries[1].cancelled)
        assertEquals(500L, scheduler.entries[2].delay)
        scheduler.entries[1].callback()
        assertEquals(1, reads)
        scheduler.entries[2].callback()
        assertEquals(2, reads)
        assertEquals(30000L, scheduler.entries[3].delay)
        retry.cancel()
        scheduler.entries[3].callback()
        assertEquals(2, reads)
    }

    @Test
    fun stopAndGenerationChangeRejectAlreadyQueuedCallbacks() {
        val scheduler = Scheduler()
        var allowed = true
        var generation = 7L
        var reads = 0
        val retry = EntryPageObservationRetry(scheduler::schedule, { generation }, { allowed }) { reads++ }
        retry.update(true)
        generation++
        scheduler.entries[0].callback()
        assertEquals(0, reads)
        retry.update(true)
        assertEquals(500L, scheduler.entries[1].delay)
        allowed = false
        retry.cancel()
        scheduler.entries[1].callback()
        retry.update(true)
        assertEquals(0, reads)
        assertEquals(2, scheduler.entries.size)
    }
}

/** Original router contract exercises real registered routes and never mutates recovery state. */
class VerifiedTopLevelRouteBoundaryTest {
    // ArchitectureBoundaryTest#originalObservationRouterSelectsOnlyVerifiedTopLevelEntryAndNeverSavesCheckpoint
    @Test
    fun originalObservationRouterSelectsOnlyVerifiedTopLevelEntryAndNeverSavesCheckpoint() {
        var scheduled = 0
        var saved = 0
        var targetPackage = "com.immomo.momo"
        val coordinator = PageObservationCoordinator(object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
                scheduled++
                return ScheduledTask { }
            }
        })
        coordinator.registerEntryPageRoutes { targetPackage }
        coordinator.registerRecoveryAdapter(object : PageRecoveryRouteAdapter {
            override val routeId = "AI_REPLY_RECEIVED_GREETINGS"
            override fun matches(fingerprint: PageFingerprint) = !fingerprint.adapterFingerprint.isNullOrBlank()
            override fun saveCheckpoint() { saved++ }
        })
        fun page(kind: String, evidence: String? = null, pkg: String = "com.immomo.momo") =
            PageFingerprint(pkg, "Activity", kind, evidence)

        assertEquals("ENTRY:AI_REPLY_PRIVATE_MESSAGES", coordinator.matchFingerprint(page("CHAT_LIST")))
        assertEquals("ENTRY:AI_REPLY_RECEIVED_GREETINGS",
            coordinator.matchFingerprint(page("NON_CHAT", "window|page=RECEIVED_GREETINGS_LIST|identity")))
        assertEquals("ENTRY:ACCOUNT_BROWSE", coordinator.matchFingerprint(page("DYNAMIC_FEED", "fresh-feed")))
        assertNull(coordinator.matchFingerprint(page("UNKNOWN", "fresh-feed")))
        assertNull(coordinator.matchFingerprint(page("CHAT_DETAIL_CANDIDATE", "fresh-chat")))
        assertNull(coordinator.matchFingerprint(page("NON_CHAT", "unrelated")))
        assertNull(coordinator.matchFingerprint(page("DYNAMIC_FEED")))
        assertNull(coordinator.matchFingerprint(page("CHAT_LIST", pkg = "another.app")))
        assertNull(coordinator.matchFingerprint(page("CHAT_LIST", "other-evidence")))
        targetPackage = "another.app"
        assertNull(coordinator.matchFingerprint(page("CHAT_LIST")))
        assertEquals(0, scheduled)
        assertEquals(0, saved)
        assertEquals(setOf("AI_REPLY_RECEIVED_GREETINGS"), coordinator.registeredRecoveryAdapterIds())
    }
}
