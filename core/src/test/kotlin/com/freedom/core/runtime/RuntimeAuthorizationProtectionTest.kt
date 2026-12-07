package com.freedom.core.runtime

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull

/** Fixed transition trace against the actual UI ownership coordinator. */
class R02OwnershipTraceTest {
    @Test
    fun handoffAndNewGenerationPreserveExclusiveWriteAuthority() {
        val owner = UiOperationOwnershipCoordinator()
        val trace = mutableListOf<String>()
        val first = requireNotNull(owner.tryAcquire("private", 7L))
        trace += "owner:${owner.currentOwnerId()}"
        trace += "competing:${owner.tryAcquire("greetings", 7L) != null}"
        val next = requireNotNull(owner.transfer(first, "greetings"))
        trace += "handoff:${owner.currentOwnerId()}"
        trace += "old:${owner.isCurrent(first)}:${owner.release(first)}"
        val fresh = requireNotNull(owner.tryAcquire("browse", 8L))
        trace += "generation:${owner.currentOwnerId()}:${owner.isCurrent(next)}"
        trace += "late:${owner.tryAcquire("private", 7L) != null}"
        trace += "stop:${owner.release(fresh)}:${owner.currentOwnerId()}"
        assertEquals(listOf("owner:private", "competing:false", "handoff:greetings",
            "old:false:false", "generation:browse:false", "late:false", "stop:true:null"), trace)
    }
}

class TaskCoordinatorTest {
    @Test
    fun oneTaskOwnsTheUiSlotUntilItTransfersOrReleases() {
        val uiOwnership = UiOperationOwnershipCoordinator()
        val coordinator = TaskCoordinator(uiOwnership)

        val privateTask = requireNotNull(coordinator.tryAcquire("ai.private_messages", 7L))

        assertEquals("ai.private_messages", coordinator.activeTaskId())
        assertNull(coordinator.tryAcquire("ai.received_greetings", 7L))
        assertTrue(coordinator.isCurrent(privateTask))

        val greetingsTask = requireNotNull(
            coordinator.transfer(privateTask, "ai.received_greetings")
        )

        assertFalse(coordinator.isCurrent(privateTask))
        assertTrue(coordinator.isCurrent(greetingsTask))
        assertEquals("ai.received_greetings", uiOwnership.currentOwnerId())
        assertTrue(coordinator.release(greetingsTask))
        assertNull(coordinator.activeTaskId())
        assertNull(uiOwnership.currentOwnerId())
    }


    @Test
    fun releasedLeaseRollbackEvidenceExpiresAfterAnyNewCapabilityOrGeneration() {
        val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        val first = requireNotNull(coordinator.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", 7L))
        assertFalse(coordinator.isLatestReleasedLease(first))
        assertTrue(coordinator.release(first))
        assertTrue(coordinator.isLatestReleasedLease(first))

        val next = requireNotNull(coordinator.tryAcquire(first.taskId, 7L))
        assertFalse(coordinator.isLatestReleasedLease(first))
        assertFalse(coordinator.isLatestReleasedLease(next))
        assertTrue(coordinator.release(next))
        assertFalse(coordinator.isLatestReleasedLease(first))
        assertTrue(coordinator.isLatestReleasedLease(next))

        coordinator.advanceRunGeneration(8L)
        assertFalse(coordinator.isLatestReleasedLease(next))
    }

    @Test
    fun currentLeaseAndGuardOnlyExposeTheExactActiveTaskCapability() {
        val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        val oldLease = requireNotNull(coordinator.tryAcquire("ai.private_messages", 5L))

        assertEquals(oldLease, coordinator.currentLease())
        val nextLease = requireNotNull(coordinator.transfer(oldLease, "ai.received_greetings"))

        assertEquals(nextLease, coordinator.currentLease())
        var oldActionRan = false
        assertNull(coordinator.withCurrentLease(oldLease) {
            oldActionRan = true
            "old"
        })
        assertFalse(oldActionRan)

        assertEquals("current", coordinator.withCurrentLease(nextLease) { "current" })
    }


    @Test
    fun repeatedOrStaleGenerationNotificationCannotRevokeCurrentTask() {
        val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        coordinator.advanceRunGeneration(6L)
        val current = requireNotNull(coordinator.tryAcquire("AI_REPLY_RECEIVED_GREETINGS", 6L))

        coordinator.advanceRunGeneration(6L)
        coordinator.advanceRunGeneration(5L)

        assertTrue(coordinator.isCurrent(current))
        assertEquals(current, coordinator.currentLease())
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", coordinator.activeTaskId())

        coordinator.advanceRunGeneration(7L)
        assertNull(coordinator.activeTaskId())
        assertFalse(coordinator.release(current))
    }

    @Test
    fun nextRunReleasesPreviousTaskAndRejectsLateOldGenerationWork() {
        val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        val oldTask = requireNotNull(coordinator.tryAcquire("account_browse", 10L))
        val nextTask = requireNotNull(coordinator.tryAcquire("ai.private_messages", 11L))

        assertFalse(coordinator.isCurrent(oldTask))
        assertFalse(coordinator.release(oldTask))
        assertNull(coordinator.tryAcquire("ai.received_greetings", 10L))
        assertTrue(coordinator.isCurrent(nextTask))
        assertEquals("ai.private_messages", coordinator.activeTaskId())
    }
}

class TaskExecutionControllerTest {
    @Test
    fun repeatedConfirmationOfCurrentLeaseDoesNotEmitNewOwnershipLogs() {
        val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        val logs = mutableListOf<String>()
        val execution = TaskExecutionController(coordinator, { 4L }, logs::add)
        execution.beginRun(4L)
        assertTrue(execution.claim("ACCOUNT_BROWSE", "startup"))
        val initialLease = requireNotNull(coordinator.currentLease())
        repeat(300) {
            assertTrue(execution.claim("ACCOUNT_BROWSE", "external refresh"))
            assertEquals(initialLease, coordinator.currentLease())
        }
        assertEquals(1, logs.size)
        assertTrue(logs.single().contains("OWNED"))
        assertTrue(execution.claim("AI_REPLY_PRIVATE_MESSAGES", "verified handoff"))
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", coordinator.activeTaskId())
        assertEquals(2, logs.size)
        assertTrue(execution.release("AI_REPLY_PRIVATE_MESSAGES", "stop"))
        assertEquals(3, logs.size)
    }

    @Test
    fun isolatedRepeatedConfirmationDoesNotEmitNewOwnershipLogs() {
        val logs = mutableListOf<String>()
        val execution = TaskExecutionController(null, { 4L }, logs::add)
        execution.beginRun(4L)
        assertTrue(execution.claim("ACCOUNT_BROWSE", "startup"))
        repeat(300) { assertTrue(execution.claim("ACCOUNT_BROWSE", "external refresh")) }
        assertEquals(1, logs.size)
        assertTrue(execution.claim("AI_REPLY_PRIVATE_MESSAGES", "handoff"))
        assertEquals(2, logs.size)
    }

    @Test
    fun oneControllerCanTransferOwnershipBetweenBusinessTasksWithoutAnUnownedGap() {
        val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        val execution = TaskExecutionController(coordinator, currentRunGeneration = { 4L })
        execution.beginRun(4L)

        assertTrue(execution.claim("AI_REPLY_PRIVATE_MESSAGES", "private messages started"))
        assertTrue(execution.owns("AI_REPLY_PRIVATE_MESSAGES"))
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", coordinator.activeTaskId())

        assertTrue(execution.claim("AI_REPLY_RECEIVED_GREETINGS", "greetings page confirmed"))
        assertFalse(execution.owns("AI_REPLY_PRIVATE_MESSAGES"))
        assertTrue(execution.owns("AI_REPLY_RECEIVED_GREETINGS"))
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", coordinator.activeTaskId())

        assertTrue(execution.release("AI_REPLY_RECEIVED_GREETINGS", "greetings completed"))
        assertEquals(null, coordinator.activeTaskId())
    }

    @Test
    fun separateBusinessControllerCannotStealAnActiveLease() {
        val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        val privateMessages = TaskExecutionController(coordinator, currentRunGeneration = { 9L })
        val greetings = TaskExecutionController(coordinator, currentRunGeneration = { 9L })
        privateMessages.beginRun(9L)
        greetings.beginRun(9L)

        assertTrue(privateMessages.claim("AI_REPLY_PRIVATE_MESSAGES", "private started"))
        assertFalse(greetings.claim("AI_REPLY_RECEIVED_GREETINGS", "unconfirmed page"))
        assertTrue(privateMessages.owns("AI_REPLY_PRIVATE_MESSAGES"))
        assertFalse(greetings.owns("AI_REPLY_RECEIVED_GREETINGS"))
    }

    @Test
    fun sameControllerDoesNotReuseItsLeaseAcrossRunGenerations() {
        val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        var generation = 11L
        val execution = TaskExecutionController(coordinator, currentRunGeneration = { generation })
        execution.beginRun(11L)
        assertTrue(execution.claim("ACCOUNT_BROWSE", "first generation"))

        generation = 12L
        execution.beginRun(12L)

        assertFalse(execution.owns("ACCOUNT_BROWSE"))
        assertTrue(execution.claim("ACCOUNT_BROWSE", "reconnected generation"))
        assertTrue(execution.owns("ACCOUNT_BROWSE"))
        assertEquals(12L, coordinator.tryAcquire("ACCOUNT_BROWSE", 12L)?.runGeneration)
    }

    @Test
    fun newerRunInvalidatesThePreviousControllerLeaseAndOldReleaseCannotAffectIt() {
        val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        val oldController = TaskExecutionController(coordinator, currentRunGeneration = { 2L })
        val newController = TaskExecutionController(coordinator, currentRunGeneration = { 3L })
        oldController.beginRun(2L)
        newController.beginRun(3L)

        assertTrue(oldController.claim("ACCOUNT_BROWSE", "old run started"))
        assertTrue(newController.claim("AI_REPLY_PRIVATE_MESSAGES", "new run started"))
        assertFalse(oldController.owns("ACCOUNT_BROWSE"))
        assertFalse(oldController.release("ACCOUNT_BROWSE", "late stop"))
        assertTrue(newController.owns("AI_REPLY_PRIVATE_MESSAGES"))
        assertEquals("AI_REPLY_PRIVATE_MESSAGES", coordinator.activeTaskId())
    }


    @Test
    fun advancedRunGenerationRejectsOldClaimAndOwnershipBeforeAnyReplacementLeaseExists() {
        val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        var generation = 21L
        val logs = mutableListOf<String>()
        val execution = TaskExecutionController(coordinator, { generation }, logs::add)
        execution.beginRun(generation)
        assertTrue(execution.claim("ACCOUNT_BROWSE", "original run"))
        assertTrue(execution.owns("ACCOUNT_BROWSE"))

        // The service advances its generation before any new task has claimed the slot.
        generation = 22L
        assertFalse(execution.owns("ACCOUNT_BROWSE"))
        assertEquals(null, execution.activeTaskId())
        assertFalse(execution.claim("ACCOUNT_BROWSE", "late old-run callback"))
        assertFalse(execution.claim("AI_REPLY_PRIVATE_MESSAGES", "late handoff"))
        assertTrue(logs.any { it.contains("STALE_GENERATION_REJECTED") })

        execution.beginRun(generation)
        assertTrue(execution.claim("ACCOUNT_BROWSE", "new service verified"))
        assertTrue(execution.owns("ACCOUNT_BROWSE"))
        assertEquals(22L, coordinator.currentLease()?.runGeneration)
    }

    @Test
    fun isolatedRuntimeAlsoRejectsOldGenerationUntilItIsRebound() {
        var generation = 3L
        val execution = TaskExecutionController(coordinator = null, currentRunGeneration = { generation })
        execution.beginRun(3L)
        assertTrue(execution.claim("AI_REPLY_PRIVATE_MESSAGES", "original run"))
        generation = 4L
        assertFalse(execution.owns("AI_REPLY_PRIVATE_MESSAGES"))
        assertEquals(null, execution.activeTaskId())
        assertFalse(execution.claim("AI_REPLY_PRIVATE_MESSAGES", "late callback"))
        execution.beginRun(4L)
        assertFalse(execution.owns("AI_REPLY_PRIVATE_MESSAGES"))
        assertTrue(execution.claim("AI_REPLY_PRIVATE_MESSAGES", "new run"))
        assertTrue(execution.owns("AI_REPLY_PRIVATE_MESSAGES"))
    }

    @Test
    fun releaseAndResetRetireCapabilitiesEvenWhenReleaseDiagnosticsFail() {
        val coordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        var generation = 4L
        var failLog = false
        val execution = TaskExecutionController(coordinator, { generation }) {
            if (failLog) error("diagnostic sink unavailable")
        }
        execution.beginRun(generation)
        assertTrue(execution.claim("ACCOUNT_BROWSE", "startup"))
        failLog = true
        assertTrue(execution.release("ACCOUNT_BROWSE", "page exit"))
        assertFalse(execution.owns("ACCOUNT_BROWSE"))
        assertEquals(null, coordinator.currentLease())

        failLog = false
        assertTrue(execution.claim("ACCOUNT_BROWSE", "restart"))
        generation++
        coordinator.advanceRunGeneration(generation)
        val replacement = requireNotNull(coordinator.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", generation))
        failLog = true
        execution.reset("stale page exit")
        assertEquals(replacement, coordinator.currentLease())
        assertFalse(execution.owns("ACCOUNT_BROWSE"))

        failLog = false
        val isolated = TaskExecutionController(null, { generation }) {
            if (failLog) error("diagnostic sink unavailable")
        }
        assertTrue(isolated.claim("ACCOUNT_BROWSE", "isolated start"))
        failLog = true
        assertTrue(isolated.release("ACCOUNT_BROWSE", "isolated release"))
        assertFalse(isolated.owns("ACCOUNT_BROWSE"))
        failLog = false
        assertTrue(isolated.claim("ACCOUNT_BROWSE", "isolated restart"))
        failLog = true
        isolated.reset("isolated reset")
        assertFalse(isolated.owns("ACCOUNT_BROWSE"))
    }

    @Test
    fun isolatedControllerClearsLocalLeaseWhenReleasedWithoutCoordinator() {
        val execution = TaskExecutionController(coordinator = null, currentRunGeneration = { 2L })
        execution.beginRun(2L)

        assertTrue(execution.claim("AI_REPLY_PRIVATE_MESSAGES", "isolated start"))
        assertTrue(execution.owns("AI_REPLY_PRIVATE_MESSAGES"))
        assertTrue(execution.release("AI_REPLY_PRIVATE_MESSAGES", "isolated stop"))
        assertFalse(execution.owns("AI_REPLY_PRIVATE_MESSAGES"))
    }
}

class UiOperationOwnershipCoordinatorTest {
    @Test
    fun admitsOnlyOneOwnerAndAllowsIdempotentReacquisition() {
        val coordinator = UiOperationOwnershipCoordinator()

        val first = coordinator.tryAcquire("task.a", 1L)

        assertNotNull(first)
        assertEquals(first, coordinator.tryAcquire("task.a", 1L))
        assertNull(coordinator.tryAcquire("task.b", 1L))
        assertEquals("task.a", coordinator.currentOwnerId())
    }

    @Test
    fun transferInvalidatesOldLeaseAndReleaseOpensTheSlot() {
        val coordinator = UiOperationOwnershipCoordinator()
        val first = requireNotNull(coordinator.tryAcquire("task.private", 4L))

        val transferred = coordinator.transfer(first, "task.greetings")

        assertNotNull(transferred)
        assertFalse(coordinator.isCurrent(first))
        assertFalse(coordinator.release(first))
        assertEquals("task.greetings", coordinator.currentOwnerId())
        assertTrue(coordinator.release(requireNotNull(transferred)))
        assertNull(coordinator.currentOwnerId())
        assertNotNull(coordinator.tryAcquire("task.private", 4L))
    }

    @Test
    fun newerRunInvalidatesOldLeaseAndRejectsLateAcquisition() {
        val coordinator = UiOperationOwnershipCoordinator()
        val oldLease = requireNotNull(coordinator.tryAcquire("task.old", 1L))
        val newLease = requireNotNull(coordinator.tryAcquire("task.new", 2L))

        assertFalse(coordinator.isCurrent(oldLease))
        assertFalse(coordinator.release(oldLease))
        assertNull(coordinator.tryAcquire("task.late", 1L))
        assertTrue(coordinator.isCurrent(newLease))
        assertEquals("task.new", coordinator.currentOwnerId())
    }
}

class UiWriteAuthorizationTest {
    @Test
    fun nearbyRequiresExactReadyRouteAndOnlyGenericScopes() {
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val lease = requireNotNull(tasks.tryAcquire("NEARBY_BROWSE", 4L))
        var route = PageRuntimeSessionState(4L, lease.taskId, RunMode.NEARBY_BROWSE,
            PageRuntimeLifecycle.STARTING, 1L)
        val gate = UiWriteAuthorization(tasks, { 4L }, { RunMode.NEARBY_BROWSE }, { route })
        assertFalse(gate.permits(UiWriteScope.AUTONOMOUS_GESTURE))
        route = route.copy(lifecycle = PageRuntimeLifecycle.READY)
        assertEquals(setOf(UiWriteScope.AUTONOMOUS_GESTURE, UiWriteScope.GLOBAL_NAVIGATION),
            UiWriteScope.entries.filter(gate::permits).toSet())
        route = route.copy(taskId = "ACCOUNT_BROWSE")
        assertFalse(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
        route = route.copy(taskId = lease.taskId, runGeneration = 5L)
        assertFalse(gate.permits(UiWriteScope.AUTONOMOUS_GESTURE))
        tasks.release(lease)
        assertNull(gate.withBoundAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE, lease) { true })
    }

    @Test
    fun pageRouteMustBeReadyAndMatchExactTaskEvenWithinSameMode() {
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val generation = 41L
        val privateLease = requireNotNull(tasks.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", generation))
        var route: PageRuntimeSessionState? = PageRuntimeSessionState(
            generation, privateLease.taskId, RunMode.AI_REPLY, PageRuntimeLifecycle.STARTING, 1L
        )
        val gate = UiWriteAuthorization(tasks, { generation }, { RunMode.AI_REPLY }, { route })
        var writes = 0
        assertFalse(gate.permits(UiWriteScope.AI_COMPOSER))
        assertNull(gate.withAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE) { ++writes })
        route = route?.copy(lifecycle = PageRuntimeLifecycle.READY)
        assertEquals(1, gate.withBoundAuthorizedWrite(UiWriteScope.AI_COMPOSER, privateLease) { ++writes })
        route = PageRuntimeSessionState(generation, "AI_REPLY_RECEIVED_GREETINGS", RunMode.AI_REPLY,
            PageRuntimeLifecycle.STARTING, 2L)
        assertFalse(gate.permitsBound(UiWriteScope.AI_COMPOSER, privateLease))
        val greetingLease = requireNotNull(tasks.transfer(privateLease, "AI_REPLY_RECEIVED_GREETINGS"))
        assertNull(gate.withAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE) { ++writes })
        route = route?.copy(lifecycle = PageRuntimeLifecycle.READY)
        assertEquals(2, gate.withBoundAuthorizedWrite(UiWriteScope.VERIFIED_GREETING_COMPOSER, greetingLease) { ++writes })
        assertNull(gate.withBoundAuthorizedWrite(UiWriteScope.AI_COMPOSER, privateLease) { ++writes })
        route = route?.copy(lifecycle = PageRuntimeLifecycle.STOPPING)
        assertFalse(gate.permits(UiWriteScope.AUTONOMOUS_GESTURE))
        route = null
        assertNull(gate.withAuthorizedWrite(UiWriteScope.GLOBAL_NAVIGATION) { ++writes })
        assertEquals(2, writes)
    }


    @Test
    fun noLeaseOrNoRunModeNeverAuthorizesAnAutonomousWrite() {
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        var generation = 1L
        var mode: RunMode? = RunMode.AI_REPLY
        val gate = UiWriteAuthorization(tasks, { generation }, { mode })
        var dispatched = false

        for (scope in UiWriteScope.entries) {
            assertFalse(gate.permits(scope))
            assertNull(gate.withAuthorizedWrite(scope) { dispatched = true; "dispatched" })
        }
        assertFalse(dispatched)

        tasks.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", 1L)
        mode = null
        assertFalse(gate.permits(UiWriteScope.AI_COMPOSER))
        assertNull(gate.withAuthorizedWrite(UiWriteScope.AI_COMPOSER) { "forbidden" })
        generation = 2L
        mode = RunMode.AI_REPLY
        assertFalse(gate.permits(UiWriteScope.AI_COMPOSER))
    }

    @Test
    fun browseLeaseCannotWriteAiComposerAndAiLeaseCannotPerformBrowseNodeAction() {
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        var mode = RunMode.ACCOUNT_BROWSE
        var generation = 3L
        val gate = UiWriteAuthorization(tasks, { generation }, { mode })
        val browse = requireNotNull(tasks.tryAcquire("ACCOUNT_BROWSE", generation))

        assertTrue(gate.permits(UiWriteScope.AUTONOMOUS_GESTURE))
        assertEquals("browse", gate.withAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE) { "browse" })
        assertTrue(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
        assertTrue(gate.permits(UiWriteScope.AUTONOMOUS_GESTURE))
        assertFalse(gate.permits(UiWriteScope.AI_COMPOSER))
        assertFalse(gate.permits(UiWriteScope.VERIFIED_GREETING_COMPOSER))
        assertNull(gate.withAuthorizedWrite(UiWriteScope.AI_COMPOSER) { "wrong owner" })

        tasks.advanceRunGeneration(4L)
        generation = 4L
        mode = RunMode.AI_REPLY
        assertFalse(tasks.isCurrent(browse))
        tasks.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", generation)
        assertTrue(gate.permits(UiWriteScope.AI_COMPOSER))
        assertTrue(gate.permits(UiWriteScope.AUTONOMOUS_GESTURE))
        assertFalse(gate.permits(UiWriteScope.VERIFIED_GREETING_COMPOSER))
        assertNull(gate.withAuthorizedWrite(UiWriteScope.VERIFIED_GREETING_COMPOSER) { "wrong owner" })
    }

    @Test
    fun greetingsLeaseCanNavigateButNeverMutatePrivateComposer() {
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val gate = UiWriteAuthorization(tasks, { 8L }, { RunMode.AI_REPLY })
        val privateLease = requireNotNull(tasks.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", 8L))
        assertTrue(gate.permits(UiWriteScope.AI_COMPOSER))

        val greetingsLease = requireNotNull(tasks.transfer(privateLease, "AI_REPLY_RECEIVED_GREETINGS"))
        assertTrue(tasks.isCurrent(greetingsLease))
        assertFalse(gate.permits(UiWriteScope.AI_COMPOSER))
        assertNull(gate.withAuthorizedWrite(UiWriteScope.AI_COMPOSER) { "wrong AI task" })
        assertEquals("nav", gate.withAuthorizedWrite(UiWriteScope.GLOBAL_NAVIGATION) { "nav" })
        assertEquals("gesture", gate.withAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE) { "gesture" })
    }

    @Test
    fun verifiedGreetingComposerRequiresTheExactCurrentAiLease() {
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        var generation = 20L
        var mode: RunMode? = RunMode.AI_REPLY
        val gate = UiWriteAuthorization(tasks, { generation }, { mode })
        val privateLease = requireNotNull(tasks.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", generation))
        assertFalse(gate.permits(UiWriteScope.VERIFIED_GREETING_COMPOSER))
        val greetingLease = requireNotNull(tasks.transfer(privateLease, "AI_REPLY_RECEIVED_GREETINGS"))
        var dispatched = 0
        assertFalse(gate.permits(UiWriteScope.AI_COMPOSER))
        assertTrue(gate.permits(UiWriteScope.VERIFIED_GREETING_COMPOSER))
        assertEquals(1, gate.withAuthorizedWrite(UiWriteScope.VERIFIED_GREETING_COMPOSER) { ++dispatched })

        generation = 21L
        assertNull(gate.withAuthorizedWrite(UiWriteScope.VERIFIED_GREETING_COMPOSER) { ++dispatched })
        tasks.advanceRunGeneration(generation)
        assertFalse(tasks.isCurrent(greetingLease))
        assertEquals(1, dispatched)

        val freshLease = requireNotNull(tasks.tryAcquire("AI_REPLY_RECEIVED_GREETINGS", generation))
        mode = RunMode.ACCOUNT_BROWSE
        assertNull(gate.withAuthorizedWrite(UiWriteScope.VERIFIED_GREETING_COMPOSER) { ++dispatched })
        mode = RunMode.AI_REPLY
        assertTrue(gate.permits(UiWriteScope.VERIFIED_GREETING_COMPOSER))
        assertTrue(tasks.release(freshLease))
        assertNull(gate.withAuthorizedWrite(UiWriteScope.VERIFIED_GREETING_COMPOSER) { ++dispatched })
        assertEquals(1, dispatched)
    }

    @Test
    fun staleOrReleasedLeaseNeverRunsPlatformMutationCallback() {
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        var generation = 11L
        val gate = UiWriteAuthorization(tasks, { generation }, { RunMode.ACCOUNT_BROWSE })
        val old = requireNotNull(tasks.tryAcquire("ACCOUNT_BROWSE", generation))
        var dispatched = 0
        assertEquals(1, gate.withAuthorizedWrite(UiWriteScope.GLOBAL_NAVIGATION) { ++dispatched })

        generation = 12L
        assertNull(gate.withAuthorizedWrite(UiWriteScope.GLOBAL_NAVIGATION) { ++dispatched })
        tasks.advanceRunGeneration(generation)
        assertFalse(tasks.release(old))
        assertNull(gate.withAuthorizedWrite(UiWriteScope.GLOBAL_NAVIGATION) { ++dispatched })
        assertEquals(1, dispatched)

        val current = requireNotNull(tasks.tryAcquire("ACCOUNT_BROWSE", generation))
        assertTrue(tasks.release(current))
        assertNull(gate.withAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE) { ++dispatched })
        assertEquals(1, dispatched)
    }


    @Test
    fun fakeTaskIdOrWrongModeCannotUseAnotherOwnersLease() {
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        tasks.tryAcquire("UNREGISTERED_AUTOMATION", 15L)
        val gate = UiWriteAuthorization(tasks, { 15L }, { RunMode.AI_REPLY })
        UiWriteScope.entries.forEach { scope ->
            assertFalse(gate.permits(scope))
            assertNull(gate.withAuthorizedWrite(scope) { true })
        }
    }
}
