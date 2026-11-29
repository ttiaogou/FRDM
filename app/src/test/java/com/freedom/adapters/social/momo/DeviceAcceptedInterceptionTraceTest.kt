package com.freedom.adapters.social.momo

import com.freedom.adapters.social.momo.MomoInterceptionRecoveryPolicy.Action
import com.freedom.adapters.social.momo.MomoInterceptionRecoveryPolicy.Page
import com.freedom.core.runtime.PageRuntimeLifecycle
import com.freedom.core.runtime.PageRuntimeSessionState
import com.freedom.core.runtime.RunMode
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import com.freedom.core.runtime.UiWriteAuthorization
import com.freedom.core.runtime.UiWriteScope
import org.junit.Assert.*
import org.junit.Test

/**
 * User-accepted 150757-156 trace. Replays normalized page/proof inputs into real
 * policy and write authority, not raw device nodes or Android gestures.
 */
class DeviceAcceptedInterceptionTraceTest {
    @Test fun rejectedControlAndCancelledReturnKeepOneParentAndProveOnBeforeCompletion() {
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val generation = 41L
        val lease = requireNotNull(tasks.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", generation))
        var route = PageRuntimeSessionState(generation, lease.taskId, RunMode.AI_REPLY,
            PageRuntimeLifecycle.READY, 1L)
        val gate = UiWriteAuthorization(tasks, { generation }, { RunMode.AI_REPLY }, { route })
        var verifiedOn = false
        val actions = mutableListOf<Action>()
        fun observe(page: Page, expected: Action, on: Boolean) {
            val decision = MomoInterceptionRecoveryPolicy.reconcile(page, verifiedOn)
            assertEquals(page.name, expected, decision.action)
            assertEquals(page.name, on, decision.verifiedOn)
            verifiedOn = decision.verifiedOn
            actions += decision.action
            assertTrue(tasks.isCurrent(lease))
        }
        var writes = 0
        fun acceptedWrite() {
            assertEquals(writes + 1, gate.withBoundAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE, lease) { ++writes })
        }
        observe(Page.ORIGINAL_CHAT, Action.OPEN_SETTINGS, false)
        acceptedWrite()
        observe(Page.SETTINGS_OFF, Action.OPEN_CONTROL, false)
        // A rejected control admission is not proof of a new page or a switch result.
        route = route.copy(lifecycle = PageRuntimeLifecycle.UNCLASSIFIED, routeRevision = 2L)
        assertNull(gate.withBoundAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE, lease) { ++writes })
        observe(Page.UNKNOWN, Action.WAIT, false)
        assertEquals(1, writes)
        route = route.copy(lifecycle = PageRuntimeLifecycle.READY, routeRevision = 3L)
        observe(Page.SETTINGS_OFF, Action.OPEN_CONTROL, false)
        acceptedWrite()
        observe(Page.POPUP_OFF, Action.ENABLE, false)
        acceptedWrite()
        observe(Page.POPUP_ON, Action.DISMISS, true)
        acceptedWrite()
        observe(Page.SETTINGS_ON, Action.BACK, true)
        acceptedWrite()
        // The first return was cancelled. Neither this nor an unknown page
        // may retire the child, repeat enable, or lose its confirmed ON proof.
        observe(Page.SETTINGS_ON, Action.BACK, true)
        acceptedWrite()
        route = route.copy(lifecycle = PageRuntimeLifecycle.UNCLASSIFIED, routeRevision = 4L)
        observe(Page.UNKNOWN, Action.WAIT, true)
        assertNull(gate.withBoundAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE, lease) { ++writes })
        route = route.copy(lifecycle = PageRuntimeLifecycle.READY, routeRevision = 5L)
        observe(Page.ORIGINAL_CHAT, Action.COMPLETE, true)
        assertEquals(listOf(Action.OPEN_SETTINGS, Action.OPEN_CONTROL, Action.WAIT,
            Action.OPEN_CONTROL, Action.ENABLE, Action.DISMISS, Action.BACK,
            Action.BACK, Action.WAIT, Action.COMPLETE), actions)
        assertEquals(1, actions.count { it == Action.ENABLE })
        assertEquals(1, actions.count { it == Action.COMPLETE })
        assertEquals(6, writes)
        assertTrue(tasks.isCurrent(lease))
    }
}
