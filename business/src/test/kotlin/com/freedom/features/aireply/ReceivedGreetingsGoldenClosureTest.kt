package com.freedom.features.aireply

import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.accessibility.gesture.GestureExecutionResult
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.core.accessibility.gesture.GestureTerminalReceipt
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
import com.freedom.features.aireply.ai.VisibleDraftContext
import com.freedom.features.aireply.domain.message.ChatMessage
import com.freedom.features.aireply.domain.message.ChatMessageBatch
import com.freedom.features.aireply.domain.message.ChatMessageDirection
import com.freedom.features.aireply.domain.message.ChatMessageType
import com.freedom.features.aireply.domain.message.DirectionEvidence
import com.freedom.features.aireply.domain.message.MessageContentQuality
import com.freedom.features.aireply.domain.message.MessageReadStatus
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.aireply.ports.ReceivedGreetingsSendReturnRepository
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The single primary business entry for the received-greetings closure. */
class ReceivedGreetingsGoldenClosureTest {
    @Test
    fun handsOffReadsConfirmsReturnsToPrivateAndCountsOnlyConfirmedGreeting() {
        var visit = 1
        val retired = GestureTerminalReceipt("row-1") { visit == 1 }
        visit = 2
        val current = GestureTerminalReceipt("row-2") { visit == 2 }
        val late = GestureExecutionResult("row-1", GestureExecutionStatus.COMPLETED)
        assertFalse(retired.claimResult(late))
        assertFalse(current.claimResult(late))
        assertTrue(current.claimResult(late.copy(commandId = "row-2")))
        assertFalse(current.claimSubmission(GestureSubmission.DEFERRED_NOT_READY))
        val port = GoldenPagePort()
        val ownership = AiReplyTaskOwnership(TaskCoordinator(UiOperationOwnershipCoordinator()), { 1L }, {})
        val flow = ReceivedGreetingsTaskFlowController(ownership, port)
        val privateTask = PrivateMessagesTaskController(ownership)
        privateTask.beginRun(1L)
        assertTrue(privateTask.claimOwnership("private slice complete"))
        assertTrue(flow.claimOwnership("handoff to greetings"))
        assertFalse(privateTask.ownsTask())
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

        // A greeting can only enter the reply closure after a verified incoming message
        // has become readable context. An unrecognized/empty batch cannot start a draft.
        val unreadableGreeting = ChatMessageBatch(
            status = MessageReadStatus.MESSAGE_ROWS_UNRECOGNIZED,
            windowSessionKey = "greeting-chat",
            messages = emptyList(), scannedRowCount = 1, candidateRowCount = 0,
            truncated = false, capturedAtMillis = 1L
        )
        assertEquals(null, VisibleDraftContext.build(unreadableGreeting))
        val greetingMessage = ChatMessage(
            id = "greeting-message-1", direction = ChatMessageDirection.INCOMING,
            type = ChatMessageType.TEXT, content = "你好",
            bounds = ScreenRect(0, 0, 0, 0),
            directionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            contentQuality = MessageContentQuality.VERIFIED
        )
        val greetingBatch = ChatMessageBatch(
            status = MessageReadStatus.SUCCESS,
            windowSessionKey = "greeting-chat", messages = listOf(greetingMessage),
            scannedRowCount = 1, candidateRowCount = 1, truncated = false,
            capturedAtMillis = 2L
        )
        val greetingContext = requireNotNull(VisibleDraftContext.build(greetingBatch))
        assertTrue(greetingContext.hasVerifiedIncoming)
        assertEquals("你好", greetingContext.messages.single().content)
        trace += "READ:VERIFIED_GREETING_CONTEXT"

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
            "READ:VERIFIED_GREETING_CONTEXT",
            "SEND_RETURN:CONFIRMED_AND_RETURNED", "COUNT:1", "HANDOFF:PRIVATE_RESUMED"), trace)
        GoldenRuntimeFailureInjections.verifyGreetingPersistenceFailureBlocksReturn()
        GoldenRuntimeFailureInjections.verifyOwnedGreetingIdentityNavigationRetainsOriginalVisit()
        GoldenRuntimeFailureInjections.verifyUnverifiedGreetingDetailIsolationDoesNotReadOrReplaceVisit()
        GoldenRuntimeFailureInjections.verifyGreetingAdmissionAndStaleSourceRejectReadWithoutBusinessCredit()
        GoldenRuntimeFailureInjections.verifyGreetingPositiveOcrBeforeTailDecision()
        GoldenRuntimeFailureInjections.verifyGreetingUnknownPayloadRecoversWithoutPrematureReturn()
        GoldenRuntimeFailureInjections.verifyGreetingUnknownPayloadRecoversWithoutPrematureReturn(confirmedVisual = true)
        GoldenRuntimeFailureInjections.verifyGreetingUnknownPayloadRecoversWithoutPrematureReturn(unreadableMixed = true)
        // Both shared cases inject the same external window as the private/browse entrances.
        // The retained greeting visit and the segment journal must advance via their own owners.
        GoldenRuntimeFailureInjections.verifyGreetingEntryRouteRetryWakesAfterReady()
        GoldenRuntimeFailureInjections.verifyGreetingDetailRecoveryRetainsVisit()
        GoldenRuntimeFailureInjections.verifyGreetingDetailRecoveryRetainsVisit(realSegmentContinuation = true)
        GoldenRuntimeFailureInjections.verifyDraftChunkRecovery(ReceivedGreetingsTaskController.TASK_ID)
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
