package com.freedom.features.aireply.receivedgreetings

import com.freedom.features.aireply.shared.read.AiReplyPageReadPurpose
import com.freedom.features.aireply.shared.task.AiReplyTaskLeasePort
import com.freedom.features.recovery.RecoveryScheduler
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReceivedGreetingsTaskFlowControllerTest {
    @Test
    fun recoveryRetryUsesGreetingOwnerAndSharedReadOnlyScheduler() {
        val ownership = object : AiReplyTaskLeasePort {
            override fun beginRun(generation: Long) = Unit
            override fun claim(taskId: String, reason: String) = true
            override fun owns(taskId: String) = taskId == ReceivedGreetingsTaskController.TASK_ID
            override fun activeTaskId() = ReceivedGreetingsTaskController.TASK_ID
            override fun release(taskId: String, reason: String) = true
            override fun releaseCurrent(reason: String) = Unit
            override fun reset(reason: String) = Unit
        }
        val flow = ReceivedGreetingsTaskFlowController(ownership, pagePort = null)
        flow.markStarted()
        var attempt = 0
        val calls = mutableListOf<String>()

        flow.scheduleRecoveryRetry(
            reason = "fresh evidence pending",
            purpose = AiReplyPageReadPurpose.RECEIVED_GREETINGS,
            activeRun = true,
            nextRetryAttempt = { ++attempt },
            dispatchOwnedRetry = { taskId, delay -> calls += "dispatch:$taskId:$delay" },
            scheduleFullInspection = { delay, purpose -> calls += "read:$purpose:$delay" },
            onLog = { calls += "log:$it" }
        )

        val expectedDelay = RecoveryScheduler.readOnlyRetryDelayMs(1)
        assertEquals(1, attempt)
        assertEquals("dispatch:${ReceivedGreetingsTaskController.TASK_ID}:$expectedDelay", calls.first())
        assertTrue(calls[1].contains("不因重试次数终止恢复"))
        assertEquals("read:${AiReplyPageReadPurpose.RECEIVED_GREETINGS}:$expectedDelay", calls.last())

        val before = calls.size
        flow.scheduleRecoveryRetry(
            reason = "stopped run",
            purpose = AiReplyPageReadPurpose.RECEIVED_GREETINGS,
            activeRun = false,
            nextRetryAttempt = { error("inactive run must not consume a retry") },
            dispatchOwnedRetry = { _, _ -> error("inactive run must not dispatch") },
            scheduleFullInspection = { _, _ -> error("inactive run must not schedule") },
            onLog = { error("inactive run must not log a retry") }
        )
        assertEquals(before, calls.size)
        assertFalse(attempt > 1)
    }
}
