package com.freedom.application.runtime

import com.freedom.adapters.social.momo.MomoChatListSessionPolicy
import com.freedom.adapters.social.momo.MomoChatPageClassifier
import com.freedom.adapters.social.momo.MomoChatPageSignals
import com.freedom.adapters.social.momo.MomoChatPageType
import com.freedom.app.registerEntryPageRoutes
import com.freedom.core.runtime.PageFingerprint
import com.freedom.core.runtime.PageObservationCoordinator
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler
import com.freedom.core.runtime.RunStateRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.runtime.ModeRuntimePort
import com.freedom.core.runtime.RunMode
import com.freedom.core.runtime.RuntimeLogSink
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.TaskExecutionController
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import org.junit.Assert.assertNull
import org.junit.Assert.*
import com.freedom.application.*
import com.freedom.stability.*
import com.freedom.core.runtime.PageRuntimeLifecycle
import com.freedom.core.runtime.TaskLease
import java.util.ArrayDeque

private class FakeState : RunStateRepository {
    var requested = false
    val writes = mutableListOf<String>()

    override fun isRunRequested() = requested
    override fun setRunRequested(requested: Boolean) {
        this.requested = requested
        writes += "running:$requested"
    }
}

class RunSessionCommandUseCaseTest {


    @Test
    fun requestStartPersistsOnlyUserRunIntent() {
        val state = FakeState()
        val commands = RunSessionCommandUseCase(state)
        assertTrue(commands.requestStart())
        assertEquals(listOf("running:true"), state.writes)
        assertTrue(state.requested)
    }

    @Test
    fun requestStartAuthorizesPageObservationWithoutBusinessSelection() {
        val state = FakeState()
        val commands = RunSessionCommandUseCase(state)

        assertTrue(commands.requestStart())
        assertTrue(state.requested)
        assertEquals(listOf("running:true"), state.writes)
    }

    @Test
    fun requestStartDoesNotReplaceAnExistingSession() {
        val state = FakeState().apply {
            requested = true
        }
        val commands = RunSessionCommandUseCase(state)
        assertFalse(commands.requestStart())
        assertTrue(state.requested)
        assertTrue(state.writes.isEmpty())
    }

    @Test
    fun requestStopClearsOnlyPersistedRunIntent() {
        val state = FakeState().apply {
            requested = true
        }
        RunSessionCommandUseCase(state).requestStop()
        assertFalse(state.requested)
        assertEquals(listOf("running:false"), state.writes)
    }
}

class RunSessionCoordinatorTest {


    private class FakeRuntime(override val mode: RunMode) : ModeRuntimePort {
        val calls = mutableListOf<String>()
        var externalRefreshCalls = 0
        override fun onRunStarted(taskId: String, retry: Boolean): Boolean { calls += "start"; return true }
        override fun onRunStopped(reason: String) { calls += "stop:$reason" }
        override fun onAccessibilityServiceConnected() { calls += "connected" }
        override fun onAccessibilityServiceDisconnected() { calls += "disconnected" }
        override fun onTargetApplicationEvent(event: AccessibilityEventEnvelope) { calls += "target" }
        override fun onGlobalTouchEvent(event: AccessibilityEventEnvelope) { calls += "global:${event.type}" }
        override fun onExternalRefresh() { externalRefreshCalls++ }
    }

    @Test
    fun pageDrivenStartAndReconnectWaitForFreshRoute() {
        val state = FakeState().apply {
            requested = true
        }
        val browse = FakeRuntime(RunMode.ACCOUNT_BROWSE)
        val ai = FakeRuntime(RunMode.AI_REPLY)
        var observations = 0
        val coordinator = RunSessionCoordinator(
            state,
            mapOf(RunMode.ACCOUNT_BROWSE to browse, RunMode.AI_REPLY to ai),
            RuntimeLogSink { },
            onObserveCurrentPage = { observations++ }
        )
        coordinator.onAccessibilityServiceConnected()
        assertEquals(1, observations)
        assertNull(coordinator.activeMode())
        assertTrue(browse.calls.isEmpty())
        assertTrue(ai.calls.isEmpty())
        coordinator.routePageTask(RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES")
        assertEquals(listOf("start"), ai.calls)
        assertEquals(RunMode.AI_REPLY, coordinator.activeMode())
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.READY, coordinator.currentPageRuntimeSession()?.lifecycle)
        coordinator.routePageTask(RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES")
        assertEquals(listOf("start"), ai.calls)
        coordinator.onAccessibilityServiceDisconnected()
        coordinator.onAccessibilityServiceConnected()
        assertEquals(2, observations)
        assertNull(coordinator.activeMode())
        assertTrue(browse.calls.isEmpty())
        assertEquals(listOf("start", "disconnected"), ai.calls)
    }

    @Test
    fun allSixIndependentPageSwitchesRevokeSourceAndDispatchOnlyToFreshDestination() {
        val routes = listOf(
            RunMode.ACCOUNT_BROWSE to "ACCOUNT_BROWSE",
            RunMode.AI_REPLY to "AI_REPLY_PRIVATE_MESSAGES",
            RunMode.AI_REPLY to "AI_REPLY_RECEIVED_GREETINGS"
        )
        for (source in routes) for (destination in routes.filter { it != source }) {
            val state = FakeState().apply { requested = true }
            val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
            val trace = mutableListOf<String>()
            val boundaries = mutableListOf<com.freedom.core.logging.RunDiagnosticInput>()
            lateinit var coordinator: RunSessionCoordinator
            fun runtime(runtimeMode: RunMode) = object : ModeRuntimePort {
                override val mode = runtimeMode
                override fun onRunStopped(reason: String) = error("switch is not user stop")
                override fun onAccessibilityServiceConnected() = Unit
                override fun onAccessibilityServiceDisconnected() = error("page switch is not service loss")
                override fun onRunStarted(taskId: String, retry: Boolean): Boolean {
                    trace += "start:$taskId"
                    return true
                }
                override fun saveProgressBeforeExit(reason: String, serviceBoundary: Boolean) {
                    assertFalse(serviceBoundary)
                    assertNull(coordinator.currentWriteRoute())
                    trace += "save:${tasks.activeTaskId()}"
                }
                override fun onRunPaused(reason: String) {
                    assertNull(tasks.currentLease())
                    assertNull(coordinator.currentWriteRoute())
                    trace += "isolated"
                }
                override fun onTargetApplicationEvent(event: AccessibilityEventEnvelope) {
                    trace += "execute:${coordinator.currentWriteRoute()?.taskId}"
                }
            }
            coordinator = RunSessionCoordinator(state,
                routes.map { it.first }.distinct().associateWith { runtime(it) }, RuntimeLogSink { },
                taskCoordinator = tasks, onDiagnosticLog = { boundaries += it })
            coordinator.synchronizeRunRequest()
            val first = requireNotNull(coordinator.routeIndependentPageTask(source.first, source.second))
            val sourceLease = requireNotNull(tasks.tryAcquire(source.second, first.runGeneration))
            assertTrue(coordinator.admitBusinessPageTaskOwnership(sourceLease, false))
            // An unresolved page hold is not a task stop and must not block a new task.
            coordinator.reconcileUnclassifiedPage(first.runGeneration, false)
            assertNull(coordinator.currentWriteRoute())

            assertNull(coordinator.routeIndependentPageTask(destination.first, destination.second, first.runGeneration))
            assertNull(tasks.currentLease())
            assertNull(coordinator.currentWriteRoute())
            assertFalse(coordinator.admitBusinessPageTaskOwnership(sourceLease, true))
            // The old snapshot cannot start either task after source isolation.
            assertNull(coordinator.routeIndependentPageTask(destination.first, destination.second, first.runGeneration))
            assertNull(coordinator.routeIndependentPageTask(source.first, source.second, first.runGeneration))
            val next = requireNotNull(coordinator.routeIndependentPageTask(destination.first, destination.second,
                coordinator.currentRunGeneration()))
            assertTrue(next.runGeneration > first.runGeneration)
            assertNull(coordinator.currentWriteRoute())
            val destinationLease = requireNotNull(tasks.tryAcquire(destination.second, next.runGeneration))
            assertTrue(coordinator.admitBusinessPageTaskOwnership(destinationLease, false))
            assertEquals(destination.second, coordinator.currentWriteRoute()?.taskId)
            coordinator.dispatchTargetApplicationEvent(AccessibilityEventEnvelope(
                type = com.freedom.core.accessibility.events.AccessibilityEventType.VIEW_CLICKED,
                packageName = "com.immomo.momo", className = "android.widget.Button",
                contentChanges = emptySet(), eventTimeMillis = 123L, eventText = emptyList(),
                contentDescription = null, source = null
            ))
            assertEquals(listOf("start:${source.second}", "save:${source.second}", "isolated",
                "start:${destination.second}", "execute:${destination.second}"), trace)
            val facts = boundaries.filter { it.eventType == "BUSINESS_CYCLE_BOUNDARY" }
            assertEquals(listOf("MAIN_READY",
                if (source.first != destination.first) "MAIN_SWITCHED" else "MAIN_UNCONFIRMED",
                "MAIN_READY"), facts.map { it.result })
            assertEquals(listOf(first.runGeneration, first.runGeneration, next.runGeneration),
                facts.map { it.requestGeneration })
            assertEquals(listOf(source.second, source.second, destination.second), facts.map { it.taskId })
            assertTrue(state.requested)
        }
    }

    @Test
    fun independentSiblingPageSwitchSuspendsOldTaskAndRequiresNewReadInBothDirections() {
        val state = FakeState().apply { requested = true }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val trace = mutableListOf<String>()
        var reads = 0
        lateinit var coordinator: RunSessionCoordinator
        val ai = object : ModeRuntimePort {
            override val mode = RunMode.AI_REPLY
            override fun onRunStopped(reason: String) = error("not a user stop")
            override fun onAccessibilityServiceConnected() = Unit
            override fun onAccessibilityServiceDisconnected() = Unit
            override fun onTargetApplicationEvent(event: AccessibilityEventEnvelope) = Unit
            override fun onRunStarted(taskId: String, retry: Boolean): Boolean {
                trace += "start:$taskId"
                return true
            }
            override fun saveProgressBeforeExit(reason: String, serviceBoundary: Boolean) {
                assertFalse(serviceBoundary)
                assertNull(coordinator.currentWriteRoute())
                trace += "save:${tasks.currentLease()?.taskId}"
            }
            override fun onRunPaused(reason: String) {
                assertNull(tasks.currentLease())
                assertNull(coordinator.currentWriteRoute())
                trace += "isolate"
            }
        }
        coordinator = RunSessionCoordinator(state, mapOf(ai.mode to ai), RuntimeLogSink { },
            taskCoordinator = tasks, onObserveCurrentPage = { reads++ })
        coordinator.synchronizeRunRequest()
        val ids = listOf("AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS", "AI_REPLY_PRIVATE_MESSAGES")
        var previousGeneration = -1L
        for ((index, id) in ids.withIndex()) {
            val next = requireNotNull(coordinator.routeIndependentPageTask(ai.mode, id))
            assertTrue(next.runGeneration > previousGeneration)
            previousGeneration = next.runGeneration
            assertNull(coordinator.currentWriteRoute())
            val lease = requireNotNull(tasks.tryAcquire(id, next.runGeneration))
            assertTrue(coordinator.admitBusinessPageTaskOwnership(lease, false))
            assertEquals(id, coordinator.currentWriteRoute()?.taskId)
            if (index < ids.lastIndex) {
                assertNull(coordinator.routeIndependentPageTask(ai.mode, ids[index + 1]))
                assertNull(tasks.currentLease())
                assertNull(coordinator.currentWriteRoute())
                assertFalse(tasks.isCurrent(lease))
                assertFalse(coordinator.admitBusinessPageTaskOwnership(lease, true))
                assertNull(coordinator.markPageRuntimeReady(next))
                assertTrue(state.requested)
            }
        }
        assertEquals(listOf("start:${ids[0]}", "save:${ids[0]}", "isolate",
            "start:${ids[1]}", "save:${ids[1]}", "isolate", "start:${ids[2]}"), trace)
        assertEquals(3, reads)
    }

    @Test
    fun failedBusinessAdmissionRetiresReadyTokenWithoutRevivingOldOwner() {
        val state = FakeState().apply { requested = true }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val ai = FakeRuntime(RunMode.AI_REPLY)
        var reads = 0
        val coordinator = RunSessionCoordinator(state, mapOf(ai.mode to ai), RuntimeLogSink { },
            taskCoordinator = tasks, onObserveCurrentPage = { reads++ })
        coordinator.synchronizeRunRequest()
        val source = requireNotNull(coordinator.routePageTask(ai.mode, "AI_REPLY_PRIVATE_MESSAGES"))
        val sourceLease = requireNotNull(tasks.tryAcquire(source.taskId, source.runGeneration))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(sourceLease, false))
        val targetLease = requireNotNull(tasks.transfer(sourceLease, "AI_REPLY_RECEIVED_GREETINGS"))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(targetLease, true))
        val ready = requireNotNull(coordinator.currentWriteRoute())
        assertTrue(tasks.release(targetLease))
        // The page snapshot is evidence only; releasing the lease closes the write gate immediately.
        assertNull(coordinator.currentWriteRoute())
        assertTrue(coordinator.rollbackBusinessPageTaskOwnership(targetLease))
        assertFalse(coordinator.rollbackBusinessPageTaskOwnership(targetLease))
        val retry = requireNotNull(coordinator.currentPageRuntimeSession())
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.UNCLASSIFIED, retry.lifecycle)
        assertTrue(retry.routeRevision > ready.routeRevision)
        assertNull(coordinator.currentWriteRoute())
        assertNull(tasks.currentLease())
        assertNull(coordinator.markPageRuntimeReady(ready))
        val newLease = requireNotNull(tasks.tryAcquire(retry.taskId, retry.runGeneration))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(newLease, false))
        assertNull(coordinator.currentWriteRoute())
        assertFalse(coordinator.rollbackBusinessPageTaskOwnership(targetLease))
        coordinator.routeIndependentPageTask(ai.mode, retry.taskId, retry.runGeneration)
        assertEquals(newLease.taskId, coordinator.currentWriteRoute()?.taskId)
        assertTrue(state.requested)
        assertEquals(2, reads)
    }

    @Test
    fun freshMatchingPageRetriesUnpreparedStartupButNotPreparedRuntimeWaitingForLease() {
        val state = FakeState().apply { requested = true }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        var initialStarts = 0
        var retries = 0
        var observations = 0
        var canPrepare = false
        val ai = object : ModeRuntimePort {
            override val mode = RunMode.AI_REPLY
            override fun onRunStopped(reason: String) = Unit
            override fun onAccessibilityServiceConnected() = Unit
            override fun onAccessibilityServiceDisconnected() = Unit
            override fun onTargetApplicationEvent(event: AccessibilityEventEnvelope) = Unit
            override fun onRunStarted(taskId: String, retry: Boolean): Boolean {
                if (retry) retries++ else initialStarts++
                return canPrepare
            }
            override fun onPageTaskChanged(session: com.freedom.core.runtime.PageRuntimeSessionState) {
                observations++
            }
        }
        val coordinator = RunSessionCoordinator(state, mapOf(ai.mode to ai), RuntimeLogSink { },
            taskCoordinator = tasks, onObserveCurrentPage = {})
        coordinator.synchronizeRunRequest()
        val id = "AI_REPLY_PRIVATE_MESSAGES"
        val first = requireNotNull(coordinator.routePageTask(ai.mode, id))
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.STARTING, first.lifecycle)
        assertNull(coordinator.currentWriteRoute())
        coordinator.routePageTask(ai.mode, id)
        assertEquals(1, retries)
        canPrepare = true
        coordinator.routePageTask(ai.mode, id)
        assertEquals(2, retries)
        assertNull(coordinator.currentWriteRoute())
        coordinator.routePageTask(ai.mode, id)
        assertEquals(2, retries)
        assertEquals(1, observations)
        val lease = requireNotNull(tasks.tryAcquire(id, first.runGeneration))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(lease, false))
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.READY,
            coordinator.currentWriteRoute()?.lifecycle)
        assertEquals(first.routeRevision, coordinator.currentWriteRoute()?.routeRevision)
        val readyRoute = requireNotNull(coordinator.currentWriteRoute())
        assertTrue(readyRoute === coordinator.routePageTask(ai.mode, id))
        assertTrue(readyRoute === coordinator.currentWriteRoute())
        assertEquals(1, initialStarts)
        assertEquals(2, retries)
        assertEquals(1, observations)
        assertTrue(state.requested)
    }

    @Test
    fun runtimeRouteTokensRejectLateReadyAcrossSameGenerationAndStopping() {
        val state = FakeState().apply { requested = true }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val ai = FakeRuntime(RunMode.AI_REPLY)
        val coordinator = RunSessionCoordinator(state, mapOf(ai.mode to ai), RuntimeLogSink { },
            taskCoordinator = tasks)
        coordinator.synchronizeRunRequest()
        val first = requireNotNull(coordinator.routePageTask(ai.mode, "PRIVATE"))
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.STARTING, first.lifecycle)
        assertEquals(first, coordinator.routePageTask(ai.mode, "PRIVATE"))
        val lease = requireNotNull(tasks.tryAcquire(first.taskId, first.runGeneration))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(lease, false))
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.READY,
            coordinator.currentWriteRoute()?.lifecycle)
        val second = requireNotNull(coordinator.routePageTask(ai.mode, "GREETINGS"))
        assertEquals(first.runGeneration, second.runGeneration)
        assertTrue(second.routeRevision > first.routeRevision)
        assertNull(coordinator.markPageRuntimeReady(first))
        assertFalse(coordinator.admitBusinessPageTaskOwnership(lease, false))
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.STARTING,
            coordinator.currentPageRuntimeSession()?.lifecycle)
        val targetLease = requireNotNull(tasks.transfer(lease, second.taskId))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(targetLease, false))
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.READY,
            coordinator.currentWriteRoute()?.lifecycle)
        coordinator.routePageTask(null)
        assertNull(coordinator.markPageRuntimeReady(second))
        val third = requireNotNull(coordinator.routePageTask(ai.mode, "GREETINGS"))
        assertTrue(third.routeRevision > second.routeRevision)
        assertNull(coordinator.markPageRuntimeReady(second))
        assertFalse(coordinator.admitBusinessPageTaskOwnership(targetLease, false))
    }

    @Test
    fun pageDrivenHandoffWaitsForExactTargetLeaseAndDoesNotRestartSameRuntime() {
        val state = FakeState().apply { requested = true }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val ai = FakeRuntime(RunMode.AI_REPLY)
        val coordinator = RunSessionCoordinator(
            state, mapOf(RunMode.AI_REPLY to ai), RuntimeLogSink { },
            taskCoordinator = tasks, onObserveCurrentPage = {}
        )
        coordinator.synchronizeRunRequest()
        val first = requireNotNull(coordinator.routePageTask(RunMode.AI_REPLY, "PRIVATE"))
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.STARTING, first.lifecycle)
        assertNull(coordinator.markPageRuntimeReady(first))
        val lease = requireNotNull(tasks.tryAcquire("PRIVATE", first.runGeneration))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(lease, false))
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.READY,
            coordinator.currentWriteRoute()?.lifecycle)
        val second = requireNotNull(coordinator.routePageTask(RunMode.AI_REPLY, "GREETINGS"))
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.STARTING, second.lifecycle)
        assertEquals(first.runGeneration, second.runGeneration)
        assertTrue(second.routeRevision > first.routeRevision)
        assertNull(coordinator.markPageRuntimeReady(first))
        assertFalse(coordinator.admitBusinessPageTaskOwnership(lease, false))
        assertEquals(listOf("start"), ai.calls)
        val newLease = requireNotNull(tasks.transfer(lease, "GREETINGS"))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(newLease, false))
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.READY,
            coordinator.currentWriteRoute()?.lifecycle)
        assertFalse(tasks.isCurrent(lease))
        assertEquals(second.routeRevision,
            coordinator.routePageTask(RunMode.AI_REPLY, "GREETINGS")?.routeRevision)
        coordinator.routePageTask(null)
        assertNull(coordinator.currentPageRuntimeSession())
        assertNull(tasks.currentLease())
        assertTrue(state.requested)
        assertNull(coordinator.markPageRuntimeReady(second))
    }

    @Test
    fun pageDrivenCrossRuntimeStopRevokesBeforeStartingNextRuntime() {
        val state = FakeState().apply { requested = true }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val trace = mutableListOf<String>()
        lateinit var coordinator: RunSessionCoordinator
        val ai = object : ModeRuntimePort {
            override val mode = RunMode.AI_REPLY
            override fun onRunStarted(taskId: String, retry: Boolean): Boolean { trace += "ai:start"; return true }
            override fun onRunStopped(reason: String) { error("page exit is not user stop") }
            override fun onRunPaused(reason: String) {
                assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.STOPPING,
                    coordinator.currentPageRuntimeSession()?.lifecycle)
                assertNull(tasks.currentLease())
                assertNull(coordinator.activeMode())
                trace += "ai:suspend"
            }
            override fun onAccessibilityServiceConnected() = Unit
            override fun onAccessibilityServiceDisconnected() = Unit
            override fun onTargetApplicationEvent(event: AccessibilityEventEnvelope) = Unit
        }
        val browse = object : ModeRuntimePort {
            override val mode = RunMode.ACCOUNT_BROWSE
            override fun onRunStarted(taskId: String, retry: Boolean): Boolean {
                assertNull(tasks.currentLease())
                trace += "browse:start"
                tasks.tryAcquire(taskId, coordinator.currentRunGeneration())
                return true
            }
            override fun onRunStopped(reason: String) = Unit
            override fun onAccessibilityServiceConnected() = Unit
            override fun onAccessibilityServiceDisconnected() = Unit
            override fun onTargetApplicationEvent(event: AccessibilityEventEnvelope) = Unit
        }
        coordinator = RunSessionCoordinator(state, mapOf(ai.mode to ai, browse.mode to browse),
            RuntimeLogSink { }, taskCoordinator = tasks, onObserveCurrentPage = {})
        coordinator.synchronizeRunRequest()
        val first = requireNotNull(coordinator.routePageTask(ai.mode, "PRIVATE"))
        val oldLease = requireNotNull(tasks.tryAcquire("PRIVATE", first.runGeneration))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(oldLease, false))
        val next = requireNotNull(coordinator.routePageTask(browse.mode, "BROWSE"))
        assertEquals(listOf("ai:start", "ai:suspend", "browse:start"), trace)
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.READY, next.lifecycle)
        assertTrue(next.runGeneration > first.runGeneration)
        assertFalse(tasks.isCurrent(oldLease))
        assertNull(coordinator.markPageRuntimeReady(first))
    }

    @Test
    fun ordinaryPageExitDoesNotWaitForProgressPersistenceAndServiceLossUsesItsOwnHook() {
        val state = FakeState().apply { requested = true }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val trace = mutableListOf<String>()
        lateinit var coordinator: RunSessionCoordinator
        val ai = object : ModeRuntimePort {
            override val mode = RunMode.AI_REPLY
            override fun onRunStarted(taskId: String, retry: Boolean): Boolean {
                trace += "start:$taskId"
                return true
            }
            override fun onRunStopped(reason: String) = error("not a user stop")
            override fun saveProgressBeforeExit(reason: String, serviceBoundary: Boolean) {
                assertNull(coordinator.currentWriteRoute())
                trace += "save:$serviceBoundary:${tasks.activeTaskId()}"
                if (!serviceBoundary) error("source checkpoint unavailable")
            }
            override fun onRunPaused(reason: String) {
                assertNull(tasks.currentLease())
                trace += "pause"
            }
            override fun onAccessibilityServiceDisconnected() {
                assertNull(tasks.currentLease())
                trace += "disconnect"
            }
            override fun onAccessibilityServiceConnected() = Unit
            override fun onTargetApplicationEvent(event: AccessibilityEventEnvelope) = Unit
        }
        coordinator = RunSessionCoordinator(state, mapOf(ai.mode to ai), RuntimeLogSink { },
            taskCoordinator = tasks)
        coordinator.synchronizeRunRequest()
        val first = requireNotNull(coordinator.routeIndependentPageTask(ai.mode, "AI_REPLY_PRIVATE_MESSAGES"))
        val firstLease = requireNotNull(tasks.tryAcquire(first.taskId, first.runGeneration))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(firstLease, false))
        assertNull(coordinator.routeIndependentPageTask(ai.mode, "AI_REPLY_RECEIVED_GREETINGS"))
        assertNull(tasks.currentLease())
        assertNull(coordinator.currentPageRuntimeSession())
        assertFalse(coordinator.retryPendingPageCleanup())
        assertFalse(tasks.isCurrent(firstLease))
        assertNull(coordinator.routeIndependentPageTask(ai.mode, "AI_REPLY_RECEIVED_GREETINGS", first.runGeneration))

        val next = requireNotNull(coordinator.routeIndependentPageTask(ai.mode, "AI_REPLY_RECEIVED_GREETINGS"))
        val nextLease = requireNotNull(tasks.tryAcquire(next.taskId, next.runGeneration))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(nextLease, false))
        assertEquals(next.taskId, coordinator.currentWriteRoute()?.taskId)
        coordinator.onAccessibilityServiceDisconnected()
        assertEquals(listOf("start:${first.taskId}", "save:false:${first.taskId}", "pause",
            "start:${next.taskId}", "save:true:${next.taskId}", "disconnect"), trace)
        assertNull(tasks.currentLease())
        assertNull(coordinator.currentWriteRoute())
        assertTrue(state.requested)
    }

    @Test
    fun pageDrivenFailedCleanupKeepsStoppingAndDoesNotStartReplacement() {
        val state = FakeState().apply { requested = true }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        var failCleanup = true
        var checkpointSaves = 0
        var cleanupAttempts = 0
        var reads = 0
        val ai = object : ModeRuntimePort {
            override val mode = RunMode.AI_REPLY
            override fun onRunStarted(taskId: String, retry: Boolean) = true
            override fun onRunStopped(reason: String) = Unit
            override fun saveProgressBeforeExit(reason: String, serviceBoundary: Boolean) {
                assertFalse(serviceBoundary)
                checkpointSaves++
            }
            override fun onRunPaused(reason: String) {
                cleanupAttempts++
                if (failCleanup) error("cleanup failed")
            }
            override fun onAccessibilityServiceConnected() = Unit
            override fun onAccessibilityServiceDisconnected() = Unit
            override fun onTargetApplicationEvent(event: AccessibilityEventEnvelope) = Unit
        }
        val browse = FakeRuntime(RunMode.ACCOUNT_BROWSE)
        val coordinator = RunSessionCoordinator(state, mapOf(ai.mode to ai, browse.mode to browse),
            RuntimeLogSink { }, taskCoordinator = tasks, onObserveCurrentPage = { reads++ })
        coordinator.synchronizeRunRequest()
        val first = requireNotNull(coordinator.routePageTask(ai.mode, "PRIVATE"))
        val lease = requireNotNull(tasks.tryAcquire("PRIVATE", first.runGeneration))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(lease, false))
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.STOPPING,
            coordinator.routePageTask(browse.mode, "BROWSE")?.lifecycle)
        assertNull(coordinator.activeMode())
        assertNull(tasks.currentLease())
        assertTrue(browse.calls.isEmpty())
        assertTrue(state.requested)
        assertNull(coordinator.markPageRuntimeReady(first))
        val exitGeneration = coordinator.currentRunGeneration()
        assertFalse(coordinator.retryPendingPageCleanup())
        assertFalse(coordinator.retryPendingPageCleanup())
        assertEquals(3, cleanupAttempts)
        assertEquals(1, checkpointSaves)
        assertEquals(exitGeneration, coordinator.currentRunGeneration())
        assertNull(coordinator.currentWriteRoute())
        assertTrue(browse.calls.isEmpty())
        failCleanup = false
        assertTrue(coordinator.retryPendingPageCleanup())
        assertEquals(4, cleanupAttempts)
        assertEquals(1, checkpointSaves)
        assertEquals(exitGeneration, coordinator.currentRunGeneration())
        assertNull(coordinator.currentPageRuntimeSession())
        assertTrue(browse.calls.isEmpty())
        assertEquals(3, reads)
        // Only a newly read page may select a replacement after successful cleanup.
        assertEquals("BROWSE", coordinator.routeIndependentPageTask(browse.mode, "BROWSE")?.taskId)
        assertEquals(listOf("start"), browse.calls)
    }

    @Test
    fun diagnosticFailureDoesNotBlockSafetyCleanupOrFreshPageAfterCleanup() {
        val state = FakeState().apply { requested = true }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        var failCleanup = true
        var failLogging = false
        var cleanupAttempts = 0
        var checkpointSaves = 0
        var reads = 0
        val ai = object : ModeRuntimePort {
            override val mode = RunMode.AI_REPLY
            override fun onRunStarted(taskId: String, retry: Boolean) = true
            override fun onRunStopped(reason: String) = Unit
            override fun saveProgressBeforeExit(reason: String, serviceBoundary: Boolean) {
                checkpointSaves++
                error("checkpoint unavailable")
            }
            override fun onRunPaused(reason: String) {
                assertNull(tasks.currentLease())
                cleanupAttempts++
                if (failCleanup) error("safety cleanup failed")
            }
            override fun onAccessibilityServiceConnected() = Unit
            override fun onAccessibilityServiceDisconnected() = Unit
            override fun onTargetApplicationEvent(event: AccessibilityEventEnvelope) = Unit
        }
        val browse = FakeRuntime(RunMode.ACCOUNT_BROWSE)
        val coordinator = RunSessionCoordinator(state, mapOf(ai.mode to ai, browse.mode to browse),
            RuntimeLogSink { if (failLogging) error("diagnostic unavailable") },
            taskCoordinator = tasks, onObserveCurrentPage = { reads++ })
        coordinator.synchronizeRunRequest()
        val first = requireNotNull(coordinator.routeIndependentPageTask(ai.mode, "AI_REPLY_PRIVATE_MESSAGES"))
        val lease = requireNotNull(tasks.tryAcquire(first.taskId, first.runGeneration))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(lease, false))
        failLogging = true
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.STOPPING,
            coordinator.routeIndependentPageTask(browse.mode, "ACCOUNT_BROWSE")?.lifecycle)
        assertFalse(tasks.isCurrent(lease))
        assertNull(coordinator.currentWriteRoute())
        assertTrue(browse.calls.isEmpty())
        assertEquals(1, checkpointSaves)
        assertEquals(1, cleanupAttempts)
        val generation = coordinator.currentRunGeneration()
        assertFalse(coordinator.retryPendingPageCleanup())
        assertEquals(2, cleanupAttempts)
        assertEquals(generation, coordinator.currentRunGeneration())
        assertTrue(browse.calls.isEmpty())
        failCleanup = false
        assertTrue(coordinator.retryPendingPageCleanup())
        assertEquals(3, cleanupAttempts)
        assertEquals(1, checkpointSaves)
        assertEquals(3, reads)
        assertNull(coordinator.currentPageRuntimeSession())
        assertNull(coordinator.currentWriteRoute())
        assertTrue(browse.calls.isEmpty())
        failLogging = false
        assertEquals("ACCOUNT_BROWSE", coordinator.routeIndependentPageTask(browse.mode, "ACCOUNT_BROWSE")?.taskId)
        assertEquals(listOf("start"), browse.calls)
    }

    @Test
    fun unknownEntryRevokesWriteTokenButRetainsRuntimeAndRequiresFreshOwnedPageProof() {
        val state = FakeState().apply { requested = true }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val ai = FakeRuntime(RunMode.AI_REPLY)
        val coordinator = RunSessionCoordinator(state, mapOf(ai.mode to ai), RuntimeLogSink { },
            taskCoordinator = tasks, onObserveCurrentPage = {})
        coordinator.synchronizeRunRequest()
        val id = "AI_REPLY_PRIVATE_MESSAGES"
        val first = requireNotNull(coordinator.routeIndependentPageTask(ai.mode, id))
        val lease = requireNotNull(tasks.tryAcquire(id, first.runGeneration))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(lease, false))
        val ready = requireNotNull(coordinator.currentWriteRoute())
        assertFalse(coordinator.reconcileUnclassifiedPage(first.runGeneration, false))
        val held = requireNotNull(coordinator.currentPageRuntimeSession())
        assertTrue(coordinator.reconcileUnclassifiedPage(first.runGeneration, false))
        assertEquals(held, coordinator.currentPageRuntimeSession())
        assertFalse(coordinator.reconcileUnclassifiedPage(first.runGeneration - 1L, false))
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.UNCLASSIFIED, held.lifecycle)
        assertTrue(held.routeRevision > ready.routeRevision)
        assertTrue(coordinator.isRuntimeObserving(ai.mode))
        assertTrue(tasks.isCurrent(lease))
        assertNull(coordinator.currentWriteRoute())
        assertNull(coordinator.markPageRuntimeReady(ready))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(lease, false))
        assertNull(coordinator.currentWriteRoute())
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.UNCLASSIFIED,
            coordinator.currentPageRuntimeSession()?.lifecycle)
        coordinator.routePageTask(ai.mode, id)
        assertNull(coordinator.currentWriteRoute())
        assertFalse(coordinator.reconcileUnclassifiedPage(first.runGeneration - 1L, true))
        assertNull(coordinator.currentWriteRoute())
        assertFalse(coordinator.reconcileUnclassifiedPage(first.runGeneration, true))
        assertEquals(held.routeRevision, coordinator.currentWriteRoute()?.routeRevision)
        assertEquals(listOf("start"), ai.calls)
        assertTrue(state.requested)
        coordinator.reconcileUnclassifiedPage(first.runGeneration, false)
        coordinator.routeIndependentPageTask(ai.mode, id)
        assertTrue(coordinator.isRuntimeReady(ai.mode))
        assertEquals(listOf("start"), ai.calls)
    }

    @Test
    fun independentCrossRuntimeSwitchRequiresNewSnapshotAfterOldGenerationEnds() {
        val state = FakeState().apply { requested = true }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val ai = FakeRuntime(RunMode.AI_REPLY)
        val browse = FakeRuntime(RunMode.ACCOUNT_BROWSE)
        var reads = 0
        val coordinator = RunSessionCoordinator(state, mapOf(ai.mode to ai, browse.mode to browse),
            RuntimeLogSink { }, taskCoordinator = tasks, onObserveCurrentPage = { reads++ })
        coordinator.synchronizeRunRequest()
        val first = requireNotNull(coordinator.routeIndependentPageTask(ai.mode, "AI_REPLY_PRIVATE_MESSAGES"))
        val lease = requireNotNull(tasks.tryAcquire(first.taskId, first.runGeneration))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(lease, false))
        assertNull(coordinator.routeIndependentPageTask(browse.mode, "ACCOUNT_BROWSE"))
        assertTrue(browse.calls.isEmpty())
        assertNull(coordinator.currentWriteRoute())
        assertNull(tasks.currentLease())
        assertFalse(tasks.isCurrent(lease))
        assertTrue(coordinator.currentRunGeneration() > first.runGeneration)
        assertEquals(2, reads)
        val next = requireNotNull(coordinator.routeIndependentPageTask(browse.mode, "ACCOUNT_BROWSE"))
        assertEquals(coordinator.currentRunGeneration(), next.runGeneration)
        assertEquals(listOf("start"), browse.calls)
        assertNull(coordinator.currentWriteRoute())
    }

    @Test
    fun productionWriteRouteFollowsVerifiedBusinessHandoffAndBlocksOrdinaryMismatchedClaim() {
        val state = FakeState().apply { requested = true }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val ai = FakeRuntime(RunMode.AI_REPLY)
        val coordinator = RunSessionCoordinator(state, mapOf(ai.mode to ai), RuntimeLogSink { },
            taskCoordinator = tasks, onObserveCurrentPage = {})
        coordinator.synchronizeRunRequest()
        val first = requireNotNull(coordinator.routePageTask(ai.mode, "AI_REPLY_PRIVATE_MESSAGES"))
        assertNull(coordinator.currentWriteRoute())
        val privateLease = requireNotNull(tasks.tryAcquire(first.taskId, first.runGeneration))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(privateLease, false))
        assertTrue(coordinator.isRuntimeReady(ai.mode))
        val greetingLease = requireNotNull(tasks.transfer(privateLease, "AI_REPLY_RECEIVED_GREETINGS"))
        assertFalse(coordinator.admitBusinessPageTaskOwnership(greetingLease, false))
        assertFalse(coordinator.isRuntimeReady(ai.mode))
        assertNull(coordinator.currentWriteRoute())
        assertTrue(coordinator.admitBusinessPageTaskOwnership(greetingLease, true))
        val current = requireNotNull(coordinator.currentWriteRoute())
        assertEquals(greetingLease.taskId, current.taskId)
        assertTrue(current.routeRevision > first.routeRevision)
        assertFalse(coordinator.admitBusinessPageTaskOwnership(privateLease, true))
        assertEquals(listOf("start"), ai.calls)
        coordinator.stop("user")
        assertNull(coordinator.currentWriteRoute())
        assertNull(tasks.currentLease())
    }

    @Test
    fun disconnectedServiceCannotRouteUntilReconnectAndStopClearsSuspendedPlans() {
        val state = FakeState().apply { requested = true }
        val ai = FakeRuntime(RunMode.AI_REPLY)
        var reads = 0
        var cancellations = 0
        var ended = 0
        val coordinator = RunSessionCoordinator(state, mapOf(ai.mode to ai), RuntimeLogSink { },
            onObserveCurrentPage = { reads++ }, cancelCurrentPageObservation = { cancellations++ },
            onUserRunEnded = { ended++ }, initiallyServiceConnected = false)
        coordinator.synchronizeRunRequest()
        assertFalse(coordinator.isPageObservationAllowed())
        assertNull(coordinator.routePageTask(ai.mode, "PRIVATE"))
        coordinator.onAccessibilityServiceConnected()
        assertEquals(1, reads)
        coordinator.routePageTask(ai.mode, "PRIVATE")
        coordinator.onAccessibilityServiceDisconnected()
        assertNull(coordinator.currentWriteRoute())
        assertFalse(coordinator.isPageObservationAllowed())
        assertNull(coordinator.routePageTask(ai.mode, "PRIVATE"))
        assertTrue(state.requested)
        assertEquals(0, ended)
        state.requested = false
        coordinator.onExternalRefresh()
        assertEquals(1, ended)
        coordinator.onAccessibilityServiceConnected()
        assertNull(coordinator.currentPageRuntimeSession())
        assertEquals(1, reads)
        assertTrue(cancellations > 0)
        coordinator.onServiceDestroyed()
        assertFalse(coordinator.isPageObservationAllowed())
        assertEquals(listOf("start", "disconnected"), ai.calls)
    }

    @Test
    fun pageDrivenServiceDestroyRevokesAuthorityBeforeExactlyOneActiveRuntimeCleanup() {
        val state = FakeState().apply { requested = true }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        lateinit var coordinator: RunSessionCoordinator
        var destroyed = 0
        val ai = object : ModeRuntimePort {
            override val mode = RunMode.AI_REPLY
            override fun onRunStarted(taskId: String, retry: Boolean) = true
            override fun onRunStopped(reason: String) = error("not a user stop")
            override fun onAccessibilityServiceConnected() = Unit
            override fun onAccessibilityServiceDisconnected() = error("duplicate disconnect cleanup")
            override fun onTargetApplicationEvent(event: AccessibilityEventEnvelope) = Unit
            override fun onServiceDestroyed() {
                assertNull(coordinator.currentWriteRoute())
                assertNull(tasks.currentLease())
                destroyed++
            }
        }
        val browse = FakeRuntime(RunMode.ACCOUNT_BROWSE)
        coordinator = RunSessionCoordinator(state, mapOf(ai.mode to ai, browse.mode to browse),
            RuntimeLogSink { }, taskCoordinator = tasks, onObserveCurrentPage = {})
        coordinator.synchronizeRunRequest()
        val session = requireNotNull(coordinator.routePageTask(ai.mode, "AI_REPLY_PRIVATE_MESSAGES"))
        val lease = requireNotNull(tasks.tryAcquire(session.taskId, session.runGeneration))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(lease, false))
        assertTrue(coordinator.isRuntimeReady(ai.mode))
        coordinator.onServiceDestroyed()
        coordinator.onAccessibilityServiceDisconnected()
        coordinator.onServiceDestroyed()
        assertEquals(1, destroyed)
        assertTrue(browse.calls.isEmpty())
        assertTrue(state.requested)
        assertFalse(coordinator.isPageObservationAllowed())
        assertNull(coordinator.routePageTask(ai.mode, session.taskId))
    }

    @Test
    fun synchronizationStartsOnlyTheFreshPageSelectedRuntime() {
        val state = FakeState()
        val browse = FakeRuntime(RunMode.ACCOUNT_BROWSE)
        val ai = FakeRuntime(RunMode.AI_REPLY)
        val coordinator = RunSessionCoordinator(
            state,
            mapOf(RunMode.ACCOUNT_BROWSE to browse, RunMode.AI_REPLY to ai),
            RuntimeLogSink { }
        )
        // The command use case owns persisted writes; the coordinator only reconciles them.
        state.requested = true

        assertTrue(coordinator.synchronizeRunRequest())
        assertTrue(browse.calls.isEmpty())
        assertTrue(ai.calls.isEmpty())
        coordinator.routePageTask(RunMode.ACCOUNT_BROWSE, "ACCOUNT_BROWSE")
        assertEquals(1L, coordinator.currentRunGeneration())
        assertTrue(state.writes.isEmpty())
        assertEquals(listOf("start"), browse.calls)
        assertTrue(ai.calls.isEmpty())
    }

    @Test
    fun repeatedSynchronizationDoesNotStartTheSameRuntimeTwice() {
        val state = FakeState().apply {
            requested = true
        }
        val browse = FakeRuntime(RunMode.ACCOUNT_BROWSE)
        val coordinator = RunSessionCoordinator(
            state,
            mapOf(RunMode.ACCOUNT_BROWSE to browse),
            RuntimeLogSink { }
        )

        assertTrue(coordinator.synchronizeRunRequest())
        coordinator.routePageTask(RunMode.ACCOUNT_BROWSE, "ACCOUNT_BROWSE")
        assertEquals(1L, coordinator.currentRunGeneration())
        assertFalse(coordinator.synchronizeRunRequest())
        assertEquals(1L, coordinator.currentRunGeneration())
        assertTrue(state.writes.isEmpty())
        assertEquals(listOf("start"), browse.calls)
    }

    @Test
    fun firstRefreshThatCreatesSessionDoesNotAlsoDispatchIdleRefresh() {
        val state = FakeState().apply {
            requested = true
        }
        val browse = FakeRuntime(RunMode.ACCOUNT_BROWSE)
        val coordinator = RunSessionCoordinator(
            state,
            mapOf(RunMode.ACCOUNT_BROWSE to browse),
            RuntimeLogSink { }
        )

        coordinator.onExternalRefresh()
        assertTrue(browse.calls.isEmpty())
        coordinator.routePageTask(RunMode.ACCOUNT_BROWSE, "ACCOUNT_BROWSE")
        assertEquals(listOf("start"), browse.calls)
        assertEquals(0, browse.externalRefreshCalls)

        coordinator.onExternalRefresh()
        assertEquals(1, browse.externalRefreshCalls)
    }

    @Test
    fun runAuthorizationWithoutRecognizedPageRemainsObservationOnly() {
        val state = FakeState().apply { requested = true }
        val ai = FakeRuntime(RunMode.AI_REPLY)
        val logs = mutableListOf<String>()
        val coordinator = RunSessionCoordinator(
            state,
            mapOf(RunMode.AI_REPLY to ai),
            RuntimeLogSink { logs += it }
        )

        assertNull(coordinator.activeMode())
        assertTrue(coordinator.synchronizeRunRequest())
        assertEquals(1L, coordinator.currentRunGeneration())
        assertTrue(ai.calls.isEmpty())
        assertNull(coordinator.currentWriteRoute())
        assertNull(coordinator.currentPageRuntimeSession())
        assertFalse(coordinator.synchronizeRunRequest())
    }

    @Test
    fun targetApplicationEventsRemainTheOnlyAiReplyInteractionDispatchPath() {
        val state = FakeState()
        val ai = FakeRuntime(RunMode.AI_REPLY)
        val coordinator = RunSessionCoordinator(
            state,
            mapOf(RunMode.AI_REPLY to ai),
            RuntimeLogSink { }
        )
        state.requested = true
        coordinator.synchronizeRunRequest()
        coordinator.routePageTask(RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES")
        val click = AccessibilityEventEnvelope(
            type = com.freedom.core.accessibility.events.AccessibilityEventType.VIEW_CLICKED,
            packageName = "com.immomo.momo",
            className = "android.widget.Button",
            contentChanges = emptySet(),
            eventTimeMillis = 123L,
            eventText = emptyList(),
            contentDescription = null,
            source = null
        )

        coordinator.dispatchTargetApplicationEvent(click)

        assertTrue(ai.calls.contains("target"))
        assertTrue(ai.calls.none { it.startsWith("preemptive:") })
    }

    @Test
    fun targetEventsHaveOneDispatchOutletAcrossObservationAndReadyStates() {
        val state = FakeState().apply { requested = true }
        val ai = FakeRuntime(RunMode.AI_REPLY)
        val browse = FakeRuntime(RunMode.ACCOUNT_BROWSE)
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val coordinator = RunSessionCoordinator(
            state, mapOf(ai.mode to ai, browse.mode to browse), RuntimeLogSink { },
            taskCoordinator = tasks
        )
        val event = AccessibilityEventEnvelope(
            type = com.freedom.core.accessibility.events.AccessibilityEventType.VIEW_CLICKED,
            packageName = "com.immomo.momo",
            className = "android.widget.Button",
            contentChanges = emptySet(),
            eventTimeMillis = 123L,
            eventText = emptyList(),
            contentDescription = null,
            source = null
        )

        coordinator.dispatchTargetApplicationEvent(event)
        assertTrue(ai.calls.isEmpty())
        val id = "AI_REPLY_PRIVATE_MESSAGES"
        val starting = requireNotNull(coordinator.routePageTask(ai.mode, id))
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.STARTING, starting.lifecycle)
        coordinator.dispatchTargetApplicationEvent(event)
        assertEquals(1, ai.calls.count { it == "target" })
        assertNull(coordinator.currentWriteRoute())

        coordinator.reconcileUnclassifiedPage(starting.runGeneration, false)
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.UNCLASSIFIED,
            coordinator.currentPageRuntimeSession()?.lifecycle)
        coordinator.dispatchTargetApplicationEvent(event)
        assertEquals(2, ai.calls.count { it == "target" })
        assertNull(coordinator.currentWriteRoute())

        val lease = requireNotNull(tasks.tryAcquire(id, starting.runGeneration))
        coordinator.reconcileUnclassifiedPage(starting.runGeneration, true)
        val ready = requireNotNull(coordinator.currentWriteRoute())
        assertEquals(com.freedom.core.runtime.PageRuntimeLifecycle.READY, ready.lifecycle)
        coordinator.dispatchTargetApplicationEvent(event)
        assertEquals(3, ai.calls.count { it == "target" })
        assertTrue(ready === coordinator.routePageTask(ai.mode, id))

        assertTrue(tasks.release(lease))
        coordinator.routePageTask(ai.mode, id)
        assertNull(coordinator.currentWriteRoute())
        coordinator.onAccessibilityServiceDisconnected()
        coordinator.dispatchTargetApplicationEvent(event)
        assertEquals(3, ai.calls.count { it == "target" })
        assertTrue(browse.calls.isEmpty())
    }

    @Test
    fun implicitRunRequestSynchronizationKeepsActiveRuntime() {
        val state = FakeState().apply {
            requested = true
        }
        val ai = FakeRuntime(RunMode.AI_REPLY)
        val coordinator = RunSessionCoordinator(
            state,
            mapOf(RunMode.AI_REPLY to ai),
            RuntimeLogSink { }
        )

        coordinator.synchronizeRunRequest()
        coordinator.routePageTask(RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES")

        assertFalse(coordinator.synchronizeRunRequest())
        assertTrue(state.writes.isEmpty())
        assertEquals(listOf("start"), ai.calls)
    }

    @Test
    fun stopClearsRunIntentAndStopsThePageSelectedRuntime() {
        val state = FakeState().apply {
            requested = true
        }
        val ai = FakeRuntime(RunMode.AI_REPLY)
        val coordinator = RunSessionCoordinator(
            state,
            mapOf(RunMode.AI_REPLY to ai, RunMode.ACCOUNT_BROWSE to FakeRuntime(RunMode.ACCOUNT_BROWSE)),
            RuntimeLogSink { }
        )
        assertTrue(coordinator.synchronizeRunRequest())
        coordinator.routePageTask(RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES")
        coordinator.stop("user")
        assertFalse(state.requested)
        assertEquals(listOf("running:false"), state.writes)
        assertEquals(listOf("start", "stop:user"), ai.calls)
        assertNull(coordinator.currentWriteRoute())
        assertNull(coordinator.currentPageRuntimeSession())
        assertEquals(2L, coordinator.currentRunGeneration())
    }

    @Test
    fun stopRevokesLeaseEvenWhenInitialStopDiagnosticFails() {
        val state = FakeState().apply { requested = true }
        val ai = FakeRuntime(RunMode.AI_REPLY)
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        var failStopDiagnostic = false
        val coordinator = RunSessionCoordinator(
            state, mapOf(ai.mode to ai), RuntimeLogSink { message ->
                if (failStopDiagnostic && message.contains("运行请求准备停止")) {
                    error("diagnostic sink unavailable")
                }
            }, taskCoordinator = tasks
        )
        coordinator.synchronizeRunRequest()
        val first = requireNotNull(coordinator.routePageTask(ai.mode, "AI_REPLY_PRIVATE_MESSAGES"))
        val lease = requireNotNull(tasks.tryAcquire(first.taskId, first.runGeneration))
        assertTrue(coordinator.admitBusinessPageTaskOwnership(lease, false))
        failStopDiagnostic = true
        coordinator.stop("user")
        assertFalse(state.requested)
        assertFalse(tasks.isCurrent(lease))
        assertNull(tasks.currentLease())
        assertNull(coordinator.currentWriteRoute())
        assertNull(coordinator.currentPageRuntimeSession())
        assertEquals(first.runGeneration + 1, coordinator.currentRunGeneration())
        assertEquals(listOf("start", "stop:user"), ai.calls)
    }

    @Test
    fun runGenerationAdvancesWhenThePageRuntimeChangesAndWhenTheRunStops() {
        val state = FakeState().apply {
            requested = true
        }
        val browse = FakeRuntime(RunMode.ACCOUNT_BROWSE)
        val ai = FakeRuntime(RunMode.AI_REPLY)
        val coordinator = RunSessionCoordinator(
            state,
            mapOf(RunMode.ACCOUNT_BROWSE to browse, RunMode.AI_REPLY to ai),
            RuntimeLogSink { }
        )

        assertTrue(coordinator.synchronizeRunRequest())
        coordinator.routePageTask(RunMode.ACCOUNT_BROWSE, "ACCOUNT_BROWSE")
        assertEquals(1L, coordinator.currentRunGeneration())

        coordinator.routePageTask(RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES")
        assertEquals(2L, coordinator.currentRunGeneration())
        assertEquals(1, browse.calls.count { it.startsWith("stop:") })
        assertEquals(listOf("start"), ai.calls)

        coordinator.stop("test_stop")
        assertEquals(3L, coordinator.currentRunGeneration())
    }

    @Test
    fun sharedTaskLifecycleRevokesLeasesAcrossPageSwitchReconnectAndUserStop() {
        val state = FakeState().apply {
            requested = true
        }
        val shared = TaskCoordinator(UiOperationOwnershipCoordinator())
        val session = RunSessionCoordinator(
            state = state,
            runtimes = mapOf(
                RunMode.AI_REPLY to FakeRuntime(RunMode.AI_REPLY),
                RunMode.ACCOUNT_BROWSE to FakeRuntime(RunMode.ACCOUNT_BROWSE)
            ),
            log = RuntimeLogSink { },
            taskCoordinator = shared
        )
        val ai = TaskExecutionController(shared, session::currentRunGeneration)
        val browse = TaskExecutionController(shared, session::currentRunGeneration)

        assertTrue(session.synchronizeRunRequest())
        session.routePageTask(RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES")
        ai.beginRun(session.currentRunGeneration())
        assertTrue(ai.claim("AI_REPLY_PRIVATE_MESSAGES", "confirmed inbox"))
        val old = requireNotNull(shared.currentLease())
        assertTrue(ai.claim("AI_REPLY_RECEIVED_GREETINGS", "confirmed greeting page"))
        assertFalse(ai.owns("AI_REPLY_PRIVATE_MESSAGES"))
        assertTrue(ai.owns("AI_REPLY_RECEIVED_GREETINGS"))
        assertFalse(shared.release(old))

        session.routePageTask(RunMode.ACCOUNT_BROWSE, "ACCOUNT_BROWSE")
        assertNull(shared.activeTaskId())
        assertFalse(ai.owns("AI_REPLY_RECEIVED_GREETINGS"))
        assertFalse(ai.release("AI_REPLY_RECEIVED_GREETINGS", "late AI stop"))
        assertFalse(ai.claim("AI_REPLY_PRIVATE_MESSAGES", "late AI callback"))
        browse.beginRun(session.currentRunGeneration())
        assertTrue(browse.claim("ACCOUNT_BROWSE", "verified browser run"))
        assertFalse(ai.claim("AI_REPLY_PRIVATE_MESSAGES", "other mode is active"))

        val beforeDisconnect = requireNotNull(shared.currentLease())
        session.onAccessibilityServiceDisconnected()
        assertNull(shared.activeTaskId())
        assertFalse(shared.isCurrent(beforeDisconnect))
        assertFalse(browse.owns("ACCOUNT_BROWSE"))
        assertFalse(browse.claim("ACCOUNT_BROWSE", "late queued event"))

        session.onAccessibilityServiceConnected()
        session.routePageTask(RunMode.ACCOUNT_BROWSE, "ACCOUNT_BROWSE")
        browse.beginRun(session.currentRunGeneration())
        assertTrue(browse.claim("ACCOUNT_BROWSE", "reconnected validated run"))
        assertTrue(browse.owns("ACCOUNT_BROWSE"))

        session.stop("user stop")
        assertNull(shared.activeTaskId())
        assertFalse(browse.owns("ACCOUNT_BROWSE"))
        assertFalse(browse.claim("ACCOUNT_BROWSE", "post-stop callback"))
    }

    @Test
    fun resetInterruptionAndDestructionRevokeTaskSlotImmediately() {
        val state = FakeState().apply {
            requested = true
        }
        val shared = TaskCoordinator(UiOperationOwnershipCoordinator())
        val session = RunSessionCoordinator(
            state = state,
            runtimes = mapOf(RunMode.AI_REPLY to FakeRuntime(RunMode.AI_REPLY)),
            log = RuntimeLogSink { },
            taskCoordinator = shared
        )
        val owner = TaskExecutionController(shared, session::currentRunGeneration)
        fun assertPrivateTaskSlotRevoked() {
            assertNull(shared.activeTaskId())
            assertFalse(owner.owns("AI_REPLY_PRIVATE_MESSAGES"))
        }
        session.synchronizeRunRequest()
        session.routePageTask(RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES")
        owner.beginRun(session.currentRunGeneration())
        assertTrue(owner.claim("AI_REPLY_PRIVATE_MESSAGES", "start"))

        session.onTargetPackageChanged("activity invalidated")
        assertPrivateTaskSlotRevoked()

        session.routePageTask(RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES")
        owner.beginRun(session.currentRunGeneration())
        assertTrue(owner.claim("AI_REPLY_PRIVATE_MESSAGES", "revalidated"))
        session.onAccessibilityServiceInterrupted("connection lost")
        assertPrivateTaskSlotRevoked()

        session.routePageTask(RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES")
        owner.beginRun(session.currentRunGeneration())
        assertTrue(owner.claim("AI_REPLY_PRIVATE_MESSAGES", "revalidated again"))
        session.onServiceDestroyed()
        assertPrivateTaskSlotRevoked()
    }

    @Test
    fun manualObservationRunAlsoReceivesItsOwnGeneration() {
        val state = FakeState().apply { requested = true }
        val coordinator = RunSessionCoordinator(state, emptyMap(), RuntimeLogSink { })

        assertTrue(coordinator.synchronizeRunRequest())
        assertEquals(1L, coordinator.currentRunGeneration())
        assertFalse(coordinator.synchronizeRunRequest())

        coordinator.stop("manual_stop")
        assertEquals(2L, coordinator.currentRunGeneration())
        assertFalse(state.requested)
    }


    @Test
    fun reconnectReusesUserRunIntentButRequiresNewPageSelection() {
        val state = FakeState().apply {
            requested = true
        }
        val ai = FakeRuntime(RunMode.AI_REPLY)
        val coordinator = RunSessionCoordinator(state, mapOf(RunMode.AI_REPLY to ai), RuntimeLogSink { })

        coordinator.onAccessibilityServiceConnected()
        assertTrue(ai.calls.isEmpty())
        coordinator.routePageTask(RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES")
        assertEquals(listOf("start"), ai.calls)
        assertEquals(1L, coordinator.currentRunGeneration())

        coordinator.onAccessibilityServiceDisconnected()
        assertEquals(2L, coordinator.currentRunGeneration())
        assertEquals(listOf("start", "disconnected"), ai.calls)
        assertTrue(state.requested)

        coordinator.onAccessibilityServiceConnected()
        assertEquals(listOf("start", "disconnected"), ai.calls)
        assertNull(coordinator.activeMode())
        coordinator.routePageTask(RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES")
        assertEquals(listOf("start", "disconnected", "start"), ai.calls)
        assertEquals(2L, coordinator.currentRunGeneration())
        assertEquals(2, ai.calls.count { it == "start" })
        assertTrue(state.writes.isEmpty())
    }

    @Test
    fun userStopBeforeServiceReconnectCannotRestartOldRuntime() {
        val state = FakeState().apply {
            requested = true
        }
        val browse = FakeRuntime(RunMode.ACCOUNT_BROWSE)
        var ended = 0
        val coordinator = RunSessionCoordinator(state, mapOf(RunMode.ACCOUNT_BROWSE to browse), RuntimeLogSink { },
            onUserRunEnded = { ended++ })

        coordinator.onAccessibilityServiceConnected()
        coordinator.routePageTask(RunMode.ACCOUNT_BROWSE, "ACCOUNT_BROWSE")
        coordinator.onAccessibilityServiceDisconnected()
        coordinator.stop("user_stopped")
        coordinator.onAccessibilityServiceConnected()

        assertEquals(1, browse.calls.count { it == "start" })
        assertEquals(0, browse.calls.count { it == "connected" })
        assertEquals(1, browse.calls.count { it == "disconnected" })
        assertTrue(ended >= 1)
        assertNull(coordinator.currentWriteRoute())
        assertFalse(state.requested)
        assertNull(coordinator.activeMode())
    }


    @Test
    fun disconnectedRunRevokesOldTaskExecutionAndReconnectCanClaimNewGeneration() {
        val state = FakeState().apply {
            requested = true
        }
        val browse = FakeRuntime(RunMode.ACCOUNT_BROWSE)
        val session = RunSessionCoordinator(
            state,
            mapOf(RunMode.ACCOUNT_BROWSE to browse),
            RuntimeLogSink { }
        )
        val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        val execution = TaskExecutionController(coordinator, session::currentRunGeneration)

        session.onAccessibilityServiceConnected()
        session.routePageTask(RunMode.ACCOUNT_BROWSE, "ACCOUNT_BROWSE")
        execution.beginRun(session.currentRunGeneration())
        assertTrue(execution.claim("ACCOUNT_BROWSE", "connected"))
        assertTrue(execution.owns("ACCOUNT_BROWSE"))

        session.onAccessibilityServiceDisconnected()
        assertFalse(execution.owns("ACCOUNT_BROWSE"))
        assertFalse(execution.claim("ACCOUNT_BROWSE", "disconnected old callback"))

        session.onAccessibilityServiceConnected()
        session.routePageTask(RunMode.ACCOUNT_BROWSE, "ACCOUNT_BROWSE")
        execution.beginRun(session.currentRunGeneration())
        assertTrue(execution.claim("ACCOUNT_BROWSE", "reconnected"))
        assertTrue(execution.owns("ACCOUNT_BROWSE"))
        assertEquals(session.currentRunGeneration(), coordinator.currentLease()?.runGeneration)
    }

    @Test
    fun recreatedServiceUsesProcessGenerationAndCanClaimReleasedAiTaskSlot() {
        val state = FakeState().apply {
            requested = true
        }
        // The Application root and its UI lease coordinators survive a Service recreation.
        val processClock = RunGenerationClock()
        val taskCoordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        val originalRuntime = FakeRuntime(RunMode.AI_REPLY)
        val originalSession = RunSessionCoordinator(
            state, mapOf(RunMode.AI_REPLY to originalRuntime),
            RuntimeLogSink { }, processClock
        )
        val oldExecution = TaskExecutionController(taskCoordinator, originalSession::currentRunGeneration)

        originalSession.onAccessibilityServiceConnected()
        originalSession.routePageTask(RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES")
        oldExecution.beginRun(originalSession.currentRunGeneration())
        assertTrue(oldExecution.claim("AI_REPLY_PRIVATE_MESSAGES", "original service"))
        val oldLease = requireNotNull(taskCoordinator.currentLease())
        val oldGeneration = originalSession.currentRunGeneration()

        originalSession.onAccessibilityServiceDisconnected()
        assertFalse(oldExecution.owns("AI_REPLY_PRIVATE_MESSAGES"))
        assertFalse(oldExecution.claim("AI_REPLY_PRIVATE_MESSAGES", "old disconnected callback"))
        oldExecution.releaseCurrent("service cleanup")
        originalSession.onServiceDestroyed()
        assertNull(taskCoordinator.activeTaskId())

        // A fresh Service owns a fresh RunSessionCoordinator but not a fresh TaskCoordinator.
        val recreatedRuntime = FakeRuntime(RunMode.AI_REPLY)
        val recreatedSession = RunSessionCoordinator(
            state, mapOf(RunMode.AI_REPLY to recreatedRuntime),
            RuntimeLogSink { }, processClock
        )
        recreatedSession.onAccessibilityServiceConnected()
        assertNull(recreatedSession.activeMode())
        recreatedSession.routePageTask(RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES")
        val newGeneration = recreatedSession.currentRunGeneration()
        assertTrue(newGeneration > oldGeneration)

        val newExecution = TaskExecutionController(taskCoordinator, recreatedSession::currentRunGeneration)
        newExecution.beginRun(newGeneration)
        assertTrue(newExecution.claim("AI_REPLY_PRIVATE_MESSAGES", "service reconnect"))
        assertTrue(newExecution.owns("AI_REPLY_PRIVATE_MESSAGES"))
        assertEquals(newGeneration, taskCoordinator.currentLease()?.runGeneration)

        // Stale capabilities still cannot alter the new run, even when the old owner is the same.
        assertFalse(taskCoordinator.isCurrent(oldLease))
        assertFalse(taskCoordinator.release(oldLease))
        assertFalse(oldExecution.claim("AI_REPLY_PRIVATE_MESSAGES", "late callback after recreation"))
        assertNull(taskCoordinator.tryAcquire("AI_REPLY_RECEIVED_GREETINGS", oldGeneration))
        assertTrue(newExecution.owns("AI_REPLY_PRIVATE_MESSAGES"))
        assertEquals(listOf("start"), recreatedRuntime.calls)
    }

    @Test
    fun repeatedServiceRecreationsKeepUiLeaseEpochMonotonicAcrossThreeConnections() {
        val state = FakeState().apply {
            requested = true
        }
        val processClock = RunGenerationClock()
        val taskCoordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        var previousRunGeneration = -1L

        repeat(3) { reconnect ->
            val runtime = FakeRuntime(RunMode.AI_REPLY)
            val serviceSession = RunSessionCoordinator(
                state, mapOf(RunMode.AI_REPLY to runtime), RuntimeLogSink { }, processClock
            )
            serviceSession.onAccessibilityServiceConnected()
            assertNull(serviceSession.activeMode())
            serviceSession.routePageTask(RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES")

            val generation = serviceSession.currentRunGeneration()
            assertTrue("Service $reconnect must advance the process clock", generation > previousRunGeneration)
            val taskExecution = TaskExecutionController(taskCoordinator, serviceSession::currentRunGeneration)
            taskExecution.beginRun(generation)
            assertTrue(taskExecution.claim("AI_REPLY_PRIVATE_MESSAGES", "service reconnect $reconnect"))
            assertTrue(taskExecution.owns("AI_REPLY_PRIVATE_MESSAGES"))
            val ownedLease = requireNotNull(taskCoordinator.currentLease())
            if (previousRunGeneration >= 0L) {
                assertNull(taskCoordinator.tryAcquire("AI_REPLY_RECEIVED_GREETINGS", previousRunGeneration))
            }

            serviceSession.onAccessibilityServiceDisconnected()
            assertFalse(taskExecution.owns("AI_REPLY_PRIVATE_MESSAGES"))
            assertFalse(taskExecution.claim("AI_REPLY_PRIVATE_MESSAGES", "disconnected callback"))
            taskExecution.releaseCurrent("service disconnected")
            serviceSession.onServiceDestroyed()

            assertFalse(taskCoordinator.isCurrent(ownedLease))
            assertFalse(taskCoordinator.release(ownedLease))
            assertNull(taskCoordinator.activeTaskId())
            assertEquals(listOf("start", "disconnected"), runtime.calls)
            previousRunGeneration = serviceSession.currentRunGeneration()
        }

        assertTrue("Reconnect must preserve persisted run intent", state.requested)
        assertTrue(state.writes.isEmpty())
    }

    @Test
    fun serviceDisconnectInvalidatesTheGenerationBeforeRuntimeCleanup() {
        val state = FakeState().apply {
            requested = true
        }
        val ai = FakeRuntime(RunMode.AI_REPLY)
        val coordinator = RunSessionCoordinator(
            state,
            mapOf(RunMode.AI_REPLY to ai),
            RuntimeLogSink { }
        )
        coordinator.synchronizeRunRequest()
        coordinator.routePageTask(RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES")
        assertEquals(1L, coordinator.currentRunGeneration())

        coordinator.onAccessibilityServiceDisconnected()

        assertEquals(2L, coordinator.currentRunGeneration())
        assertEquals(listOf("start", "disconnected"), ai.calls)
    }

    @Test
    fun externalRuntimeResetAlsoInvalidatesTheGeneration() {
        val state = FakeState().apply {
            requested = true
        }
        val ai = FakeRuntime(RunMode.AI_REPLY)
        val coordinator = RunSessionCoordinator(
            state,
            mapOf(RunMode.AI_REPLY to ai),
            RuntimeLogSink { }
        )
        coordinator.synchronizeRunRequest()
        coordinator.routePageTask(RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES")

        coordinator.onTargetPackageChanged("target changed")

        assertEquals(2L, coordinator.currentRunGeneration())
        assertEquals(listOf("start", "stop:target changed"), ai.calls)
        assertNull(coordinator.currentPageRuntimeSession())
    }
}

class TaskLaunchParametersTest {
    @Test fun defaultAndExplicitZeroAreMappedWithoutLoss() {
        assertEquals(0, TaskLaunchParameters().conversationFilterSettings().maxLastActiveMinutes)
        assertEquals(60, TaskLaunchParameters(maxLastActiveMinutes = 60).conversationFilterSettings().maxLastActiveMinutes)
        val settings = TaskLaunchParameters(maxDistanceKm = 8, minAge = 25, maxAge = 40,
            maxLastActiveMinutes = 0).conversationFilterSettings()
        assertEquals(0, settings.maxLastActiveMinutes)
        assertEquals(8, settings.maxDistanceKm)
        assertEquals(25, settings.minAge)
        assertEquals(40, settings.maxAge)
    }
    @Test fun imageThresholdRequiresPoolOnlyWhenEnabled() {
        val empty = TaskLaunchParameters()
        assertNull(empty.imageSendThresholdValidationError(0))
        assertEquals("请先导入至少一张图片", empty.imageSendThresholdValidationError(1))
        val configured = empty.copy(imageResourceUris = listOf("content://images/example"))
        assertNull(configured.imageSendThresholdValidationError(0))
        assertNull(configured.imageSendThresholdValidationError(1))
        assertNotNull(empty.copy(imageResourceUris = listOf(" ")).imageSendThresholdValidationError(1))
    }

    @Test fun imageThresholdMayEqualInterceptionButCannotExceedItWhenEnabled() {
        val configured = TaskLaunchParameters(messageInterceptionThreshold = 3,
            imageResourceUris = listOf("content://images/example"))
        assertNull(configured.imageSendThresholdValidationError(3))
        assertNotNull(configured.imageSendThresholdValidationError(4))
        assertNull(configured.copy(messageInterceptionThreshold = 0).imageSendThresholdValidationError(4))
    }
    @Test fun importedImagePoolPreservesOrderAndDeduplicates() {
        val original = TaskLaunchParameters(imageResourceUris = listOf("content://media/a"))
        val updated = original.withImportedImageResourceUris(listOf(
            "content://media/b", "content://media/a", "content://media/c", "content://media/b"
        ))
        assertEquals(listOf("content://media/a", "content://media/b", "content://media/c"),
            updated.imageResourceUris)
        assertTrue(original.imageResourceUris.size == 1)
    }

    @Test fun imagePoolNormalizesBlankImportedResources() {
        val updated = TaskLaunchParameters().withImportedImageResourceUris(
            listOf("", " ", " content://media/a ", "content://media/a")
        )
        assertEquals(listOf("content://media/a"), updated.imageResourceUris)
    }
}

class KeepAliveStartGateTest {
    @Test
    fun repeatedRequestsAreCoalescedUntilServiceStops() {
        val gate = KeepAliveStartGate()

        assertTrue(gate.tryAcquireStart())
        assertFalse(gate.tryAcquireStart())
        assertTrue(gate.isStartRequestedOrActive())

        gate.markStopped()

        assertFalse(gate.isStartRequestedOrActive())
        assertTrue(gate.tryAcquireStart())
    }

    @Test
    fun successfulServiceStartKeepsGateClosedForDuplicateRequests() {
        val gate = KeepAliveStartGate()

        assertTrue(gate.tryAcquireStart())
        gate.markStarted()

        assertFalse(gate.tryAcquireStart())
    }
}

/** Shared production coordinator regression: READY alone must not strand the business owner. */
class PageRecoveryHandoffTest {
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
