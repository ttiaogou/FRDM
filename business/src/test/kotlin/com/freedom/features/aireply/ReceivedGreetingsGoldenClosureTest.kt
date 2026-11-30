package com.freedom.features.aireply

import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.ports.ChatPagePort
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ChatRegionSnapshot
import com.freedom.features.aireply.ports.ReceivedGreetingsTraversalStatus
import com.freedom.features.aireply.ports.ReceivedGreetingsSendReturnJournal
import com.freedom.features.aireply.ports.ReceivedGreetingsSendReturnPhase
import com.freedom.features.aireply.ports.ReceivedGreetingsSendReturnRecord
import com.freedom.features.aireply.ports.ReceivedGreetingsSendReturnRepository
import org.junit.Assert.assertFalse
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
        assertFalse(privateTask.claimOwnership("premature private resume"))
        assertEquals(ReceivedGreetingsTaskFlowController.StartResult.STARTED, flow.beginFromConfirmedList())

        port.status = ReceivedGreetingsTraversalStatus.SCANNING
        val trace = mutableListOf<String>()
        val greetingListRead = flow.evaluatePageSnapshot(ChatPageKind.CHAT_LIST)
        trace += "READ:${greetingListRead.kind}"
        port.status = ReceivedGreetingsTraversalStatus.DETAIL_READY
        trace += "DETAIL:${flow.evaluatePageSnapshot(ChatPageKind.CHAT_DETAIL_CANDIDATE).kind}"
        assertTrue(flow.completeNoSendDetailInspection())
        trace += "RETURN:${port.noSendReturns}"
        // A no-send visual visit returns without credit; scanning continues to the next row.
        port.status = ReceivedGreetingsTraversalStatus.SCANNING

        val savedRecords = mutableListOf<ReceivedGreetingsSendReturnRecord>()
        val journal = ReceivedGreetingsSendReturnJournal(object : ReceivedGreetingsSendReturnRepository {
            override fun loadAll() = savedRecords.toList()
            override fun save(record: ReceivedGreetingsSendReturnRecord): Boolean {
                savedRecords.removeAll { it.rowKeyHash == record.rowKeyHash }
                savedRecords += record
                return true
            }
        })
        assertTrue(journal.recordConfirmedSend("greeting-row-1", "contact-1", "send-confirmation-1"))
        assertTrue(journal.recordConfirmedSend("greeting-row-1", "contact-1", "send-confirmation-1"))
        assertFalse(journal.recordConfirmedSend("greeting-row-1", "contact-1", "different-confirmation"))
        assertEquals(ReceivedGreetingsSendReturnPhase.SEND_CONFIRMED,
            journal.findByRow("greeting-row-1")?.phase)
        assertFalse(journal.confirmVerifiedReturn("greeting-row-1", "different-contact"))
        assertEquals(ReceivedGreetingsSendReturnPhase.SEND_CONFIRMED,
            journal.findByRow("greeting-row-1")?.phase)
        assertEquals(0, ownership.greetingSliceQuota.completed)
        assertTrue(journal.confirmVerifiedReturn("greeting-row-1", "contact-1"))
        assertEquals(ReceivedGreetingsSendReturnPhase.RETURN_VERIFIED,
            journal.findByRow("greeting-row-1")?.phase)
        trace += "SEND_RETURN:CONFIRMED_AND_RETURNED"
        port.status = ReceivedGreetingsTraversalStatus.COMPLETE

        val quota = ownership.greetingSliceQuota
        val confirmed = requireNotNull(journal.findByRow("greeting-row-1"))
        assertTrue(quota.record(confirmed.sendConfirmationHash, confirmed.rowKeyHash))
        assertFalse(quota.record(confirmed.sendConfirmationHash, confirmed.rowKeyHash))
        assertEquals(1, quota.completed)
        trace += "COUNT:${quota.completed}"
        assertTrue(flow.requestSafeHandoffReturn(AiReplyTaskYieldReason.SAFE_SESSION_BOUNDARY))
        assertTrue(flow.releaseOwnership("greetings slice complete"))
        assertTrue(privateTask.claimOwnership("return to private"))
        trace += "HANDOFF:PRIVATE_RESUMED"
        assertEquals(listOf("READ:LIST_CONTINUES", "DETAIL:DETAIL_READY", "RETURN:1",
            "SEND_RETURN:CONFIRMED_AND_RETURNED", "COUNT:1", "HANDOFF:PRIVATE_RESUMED"), trace)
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
