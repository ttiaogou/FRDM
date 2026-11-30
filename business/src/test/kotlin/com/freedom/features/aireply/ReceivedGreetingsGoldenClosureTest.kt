package com.freedom.features.aireply

import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.ports.ChatPagePort
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ChatRegionSnapshot
import com.freedom.features.aireply.ports.ReceivedGreetingsTraversalStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The single primary business entry for the received-greetings closure. */
class ReceivedGreetingsGoldenClosureTest {
    @Test
    fun handsOffReadsConfirmsReturnsToPrivateAndCountsOnlyConfirmedGreeting() {
        val port = GoldenPagePort()
        val ownership = AiReplyTaskOwnership(TaskCoordinator(UiOperationOwnershipCoordinator()), { 1L }, {})
        val flow = ReceivedGreetingsTaskFlowController(ownership, port)
        val privateTask = PrivateMessagesTaskController(ownership)
        privateTask.beginRun(1L)
        assertTrue(privateTask.claimOwnership("private slice complete"))
        assertTrue(flow.claimOwnership("handoff to greetings"))
        assertEquals(ReceivedGreetingsTaskFlowController.StartResult.STARTED, flow.beginFromConfirmedList())

        port.status = ReceivedGreetingsTraversalStatus.SCANNING
        val trace = mutableListOf<String>()
        trace += "READ:${flow.evaluatePageSnapshot(ChatPageKind.CHAT_LIST).kind}"
        port.status = ReceivedGreetingsTraversalStatus.DETAIL_READY
        trace += "DETAIL:${flow.evaluatePageSnapshot(ChatPageKind.CHAT_DETAIL_CANDIDATE).kind}"
        assertTrue(flow.completeNoSendDetailInspection())
        trace += "RETURN:${port.noSendReturns}"
        port.status = ReceivedGreetingsTraversalStatus.COMPLETE

        val quota = ownership.greetingSliceQuota
        assertTrue(quota.record("greeting-receipt-1", "greeting-row-1"))
        assertEquals(1, quota.completed)
        trace += "COUNT:${quota.completed}"
        assertTrue(flow.requestSafeHandoffReturn(AiReplyTaskYieldReason.SAFE_SESSION_BOUNDARY))
        trace += "HANDOFF:${flow.awaitingNormalInboxAfterReturn}"

        assertEquals(listOf("READ:LIST_CONTINUES", "DETAIL:DETAIL_READY", "RETURN:1", "COUNT:1", "HANDOFF:true"), trace)
        assertTrue(flow.releaseOwnership("greetings slice complete"))
        assertTrue(privateTask.claimOwnership("return to private"))
    }

    private class GoldenPagePort : ChatPagePort {
        var status = ReceivedGreetingsTraversalStatus.UNKNOWN
        var noSendReturns = 0

        override fun supportsTargetPackage(packageName: String) = true
        override fun inspectChatPage(): ChatPageSnapshot = error("not used")
        override fun refreshKnownChatRegions(previous: ChatPageSnapshot): ChatRegionSnapshot = error("not used")
        override fun supportsReceivedGreetingsIdleWorkflow() = true
        override fun beginReceivedGreetingsTaskFromCurrentList() = true
        override fun performReceivedGreetingsIdleStep() = true
        override fun receivedGreetingsTraversalStatus() = status
        override fun completeReceivedGreetingNoSendDetailInspection(): Boolean {
            noSendReturns += 1
            return true
        }
        override fun returnFromReceivedGreetingsForPriorityCheck() =
            com.freedom.features.aireply.ports.ReceivedGreetingsBackResult.BACK_SUBMITTED
    }
}
