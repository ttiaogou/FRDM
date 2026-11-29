package com.freedom.adapters.social.momo

import com.freedom.core.runtime.PageRuntimeLifecycle
import com.freedom.core.runtime.PageRuntimeSessionState
import com.freedom.core.runtime.RunMode
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import com.freedom.core.runtime.UiWriteAuthorization
import com.freedom.core.runtime.UiWriteScope
import org.junit.Assert.*
import org.junit.Test

/** Regression of the 03:33:36-38 device trace using the real navigation and write-gate owners.
 * Fake clock/route samples represent the recorded sequence; no Android gesture is claimed. */
class L09BEntryNavigationRegressionTest {
    @Test fun unknownRouteThenRejectedTapRecoversWithoutRetiringNavigation() {
        val nav = MomoSayHiNavigationFlowController()
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val generation = 41L
        val lease = requireNotNull(tasks.tryAcquire("AI_REPLY_RECEIVED_GREETINGS", generation))
        var route = PageRuntimeSessionState(generation, lease.taskId, RunMode.AI_REPLY,
            PageRuntimeLifecycle.UNCLASSIFIED, 1L)
        val gate = UiWriteAuthorization(tasks, { generation }, { RunMode.AI_REPLY }, { route })
        var platformWrites = 0
        nav.beginEntrySearch()
        assertTrue(nav.isEntryNavigationPending())
        // 03:33:36.445: UNKNOWN before the entry observation; no submission allowed.
        assertFalse(gate.permitsBound(UiWriteScope.VERIFIED_GREETING_COMPOSER, lease))
        assertNull(gate.withBoundAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE, lease) { ++platformWrites })
        assertFalse(nav.reserveEntryTap("premature"))
        route = route.copy(lifecycle = PageRuntimeLifecycle.READY, routeRevision = 2L)
        assertTrue(gate.permitsBound(UiWriteScope.VERIFIED_GREETING_COMPOSER, lease))
        assertEquals(EntryTargetStabilityResult.WAITING_FOR_STABLE_SAMPLE, nav.observeStableEntryTarget("window", "entry@100", 1_000L))
        assertEquals(EntryTargetStabilityResult.WAITING_FOR_STABLE_SAMPLE, nav.observeStableEntryTarget("window", "entry@110", 1_250L))
        assertFalse(nav.reserveEntryTap("moving"))
        assertEquals(EntryTargetStabilityResult.STABLE, nav.observeStableEntryTarget("window", "entry@110", 1_500L))
        assertTrue(nav.reserveEntryTap("attempt-1"))
        // During the operation delay the source loses write authorization.
        route = route.copy(lifecycle = PageRuntimeLifecycle.UNCLASSIFIED, routeRevision = 3L)
        assertNull(gate.withBoundAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE, lease) { ++platformWrites })
        assertTrue(nav.finishEntryTap("attempt-1", false, 1_900L))
        assertTrue(nav.isEntryNavigationPending())
        assertEquals(0L, nav.lastReceivedGreetingsEntryTapAtMs)
        assertTrue(tasks.isCurrent(lease))
        assertEquals(0, platformWrites)

        route = route.copy(lifecycle = PageRuntimeLifecycle.READY, routeRevision = 4L)
        assertEquals(EntryTargetStabilityResult.WAITING_FOR_STABLE_SAMPLE, nav.observeStableEntryTarget("window", "entry@120", 2_000L))
        assertEquals(EntryTargetStabilityResult.STABLE, nav.observeStableEntryTarget("window", "entry@120", 2_250L))
        assertTrue(nav.reserveEntryTap("attempt-2"))
        assertFalse(nav.finishEntryTap("attempt-1", false, 2_300L))
        assertEquals(1, gate.withBoundAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE, lease) {
            assertTrue(nav.recordEntryDispatch("attempt-2", 2_400L))
            ++platformWrites
        })
        assertTrue(nav.finishEntryTap("attempt-2", true, 2_500L))
        assertTrue(nav.isEntryNavigationPending())
        assertTrue(nav.receivedGreetingsEntryTapPending)
        assertEquals(2_500L, nav.receivedGreetingsEntryTapAtMs)
        assertFalse(nav.reserveEntryTap("duplicate"))
        assertTrue(nav.isWaitingForCard())
        assertFalse(nav.observeStableCardTarget("card", "list", 2_600L))
        assertTrue(nav.observeStableCardTarget("card", "list", 2_850L))
        assertTrue(nav.markCardListTapSubmitted())
        assertFalse(nav.isEntryNavigationPending())
        assertFalse(nav.observeStableReceivedList("list", "container", 3_000L))
        assertTrue(nav.observeStableReceivedList("list", "container", 3_250L))
        assertEquals(1, platformWrites)
    }

    @Test fun repeatedUndispatchedFailuresNeverConsumeCooldownOrReuseSamples() {
        val nav = MomoSayHiNavigationFlowController()
        nav.beginEntrySearch()
        repeat(5) { index ->
            val now = 1_000L + index * 1_000L
            val id = "entry-$index"
            assertEquals(EntryTargetStabilityResult.WAITING_FOR_STABLE_SAMPLE, nav.observeStableEntryTarget("w", "target", now))
            assertEquals(EntryTargetStabilityResult.STABLE, nav.observeStableEntryTarget("w", "target", now + 250L))
            assertTrue(nav.reserveEntryTap(id))
            assertTrue(nav.finishEntryTap(id, false, now + 500L))
            assertFalse(nav.finishEntryTap(id, true, now + 501L))
            assertTrue(nav.isEntryNavigationPending())
            assertEquals(0L, nav.lastReceivedGreetingsEntryTapAtMs)
            assertFalse(nav.reserveEntryTap("stale"))
        }
        nav.reset()
        assertFalse(nav.isEntryNavigationPending())
        assertFalse(nav.recordEntryDispatch("entry-4", 9_000L))
    }

    @Test fun dispatchedButUnconfirmedAttemptRetainsCooldownAndNeedsFreshSamples() {
        val nav = MomoSayHiNavigationFlowController()
        nav.beginEntrySearch()
        assertEquals(EntryTargetStabilityResult.WAITING_FOR_STABLE_SAMPLE, nav.observeStableEntryTarget("w", "target", 1_000L))
        assertEquals(EntryTargetStabilityResult.STABLE, nav.observeStableEntryTarget("w", "target", 1_250L))
        assertTrue(nav.reserveEntryTap("tap"))
        assertTrue(nav.recordEntryDispatch("tap", 1_500L))
        assertTrue(nav.finishEntryTap("tap", true, 1_600L))
        assertFalse(nav.reserveEntryTap("second"))
        nav.beginEntrySearch(preserveDispatchedCooldown = true)
        assertEquals(1_500L, nav.lastReceivedGreetingsEntryTapAtMs)
        assertEquals(EntryTargetStabilityResult.WAITING_FOR_STABLE_SAMPLE, nav.observeStableEntryTarget("w", "target", 5_800L))
        assertFalse(nav.reserveEntryTap("old-samples"))
        assertEquals(EntryTargetStabilityResult.STABLE, nav.observeStableEntryTarget("w", "target", 6_050L))
        assertTrue(nav.isEntryNavigationPending())
    }
}
