package com.freedom.features.aireply

import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.NodeTarget
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.features.aireply.ports.ChatListCandidateSnapshot
import com.freedom.features.aireply.ports.ChatNodeTextSource
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ChatSessionManagementPolicy
import com.freedom.features.aireply.ports.ChatUnreadStatus
import com.freedom.features.aireply.ai.VisibleDraftContext
import com.freedom.features.aireply.domain.contact.ContactImageSendStatus
import com.freedom.features.aireply.domain.contact.ContactMessageLedger
import com.freedom.features.aireply.domain.contact.ContactPendingRecoveryAction
import com.freedom.features.aireply.domain.contact.ContactSendRecordStatus
import com.freedom.features.aireply.domain.contact.InMemoryContactMessageLedgerRepository
import com.freedom.features.aireply.domain.message.ChatMessage
import com.freedom.features.aireply.domain.message.ChatMessageBatch
import com.freedom.features.aireply.domain.message.ChatMessageDirection
import com.freedom.features.aireply.domain.message.ChatMessageType
import com.freedom.features.aireply.domain.message.ChatMessageRowClassification
import com.freedom.features.aireply.domain.message.ChatMessageRowKind
import com.freedom.features.aireply.domain.message.ChatMessageRowReason
import com.freedom.features.aireply.domain.message.DirectionEvidence
import com.freedom.features.aireply.domain.message.MessageContentQuality
import com.freedom.features.aireply.domain.message.MessageReadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The single primary business entry for the private-message closure. */
class PrivateMessagesGoldenClosureTest {
    @Test
    fun readsConfirmsCountsReturnsAndContinuesToNextPrivateUser() {
        val confirmedReceipt = "confirmed-text-send-1"
        val completed = candidate(0, "completed", ChatUnreadStatus.READ)
        val next = candidate(1, "next", ChatUnreadStatus.UNREAD)
        val snapshot = snapshot(completed, next)
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
            lockedUnreadSetFinalized = true
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSessionKeys += setOf(key(completed), key(next))
            attemptedSessionKeys += key(completed)
            checkpointLastSuccessfulTaskId = confirmedReceipt
            recordVerifiedViewport(snapshot)
        }
        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(executor.checkpoint()) }
        val closure = mutableListOf<String>()
        assertTrue(restored.isRestoredViewportCompatible(snapshot))
        assertTrue(restored.hasRestoredViewportContinuity(snapshot))
        val restoredResult = restored.evaluateListSnapshot(snapshot, false, 2)
        assertEquals(null, restoredResult.unreadAdmissionDecision)
        assertEquals(SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP, restored.phase)
        assertEquals(setOf(key(completed)), restored.attemptedSessionKeys)
        assertEquals(confirmedReceipt, restored.checkpointLastSuccessfulTaskId)
        assertFalse(restored.scanContinuityRecoveryPending)
        closure += "READ:${restored.evaluateListSnapshot(snapshot, false, 2).nextCandidate?.nameText}"

        // The reply context is built from the same observed incoming message that begins this
        // visit. Counting is then driven by a confirmed send and its confirmed media follow-up.
        val incoming = ChatMessage(
            id = "incoming-message-1",
            direction = ChatMessageDirection.INCOMING,
            type = ChatMessageType.TEXT,
            content = "今晚有空吗",
            // Geometry is intentionally empty: this closure proves message/context outcomes,
            // not a device layout or tap position.
            bounds = ScreenRect(0, 0, 0, 0),
            directionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            contentQuality = MessageContentQuality.VERIFIED
        )
        val batch = ChatMessageBatch(
            status = MessageReadStatus.SUCCESS,
            windowSessionKey = "active-private-chat",
            messages = listOf(incoming),
            scannedRowCount = 1,
            candidateRowCount = 1,
            truncated = false,
            capturedAtMillis = 1L,
            completeTailRowBounds = incoming.bounds
        )
        val draftContext = requireNotNull(VisibleDraftContext.build(batch))
        assertTrue(draftContext.hasVerifiedIncoming)
        assertEquals("今晚有空吗", draftContext.messages.single().content)
        closure += "REPLY_CONTEXT:${draftContext.messages.single().content}"

        // A message-shaped but unresolved visible row may trigger only the one bounded
        // older-message search. It cannot become model input or authorize a draft/send.
        val unresolvedVisibleRow = ChatMessageBatch(
            status = MessageReadStatus.MESSAGE_ROWS_UNRECOGNIZED,
            windowSessionKey = "active-private-chat",
            messages = emptyList(),
            scannedRowCount = 1,
            candidateRowCount = 0,
            truncated = false,
            capturedAtMillis = 2L,
            coordinateListBounds = ScreenRect(0, 200, 720, 1400),
            rowClassifications = listOf(ChatMessageRowClassification(
                rowIndex = 0,
                rowBounds = ScreenRect(0, 400, 720, 600),
                kind = ChatMessageRowKind.UNKNOWN,
                reason = ChatMessageRowReason.UNRECOGNIZED_STRUCTURE
            ))
        )
        assertTrue(PrivateDetailMessageSearchPolicy.hasNoVisibleMessage(unresolvedVisibleRow))
        assertFalse(VisibleDraftContext.build(unresolvedVisibleRow) != null)
        assertFalse(PrivateDetailMessageSearchPolicy.hasNoVisibleMessage(unresolvedVisibleRow.copy(
            rowClassifications = listOf(unresolvedVisibleRow.rowClassifications.single().copy(
                reason = ChatMessageRowReason.INCOMPLETE_STRUCTURE
            ))
        )))

        val mediaRepository = InMemoryContactMessageLedgerRepository()
        val contactLedger = ContactMessageLedger(mediaRepository)
        assertEquals(0, contactLedger.successfulSendCount("contact-completed"))
        assertEquals(ContactSendRecordStatus.INVALID_INPUT,
            contactLedger.recordSuccessfulSend("contact-completed", null, imageThreshold = 1).status)
        assertEquals(0, contactLedger.successfulSendCount("contact-completed"))
        val send = contactLedger.recordSuccessfulSend(
            contactIdentityKey = "contact-completed",
            sendConfirmationId = confirmedReceipt,
            imageThreshold = 1
        )
        assertEquals(ContactSendRecordStatus.RECORDED, send.status)
        assertEquals(1, contactLedger.successfulSendCount("contact-completed"))
        val replayedSend = contactLedger.recordSuccessfulSend(
            contactIdentityKey = "contact-completed",
            sendConfirmationId = confirmedReceipt,
            imageThreshold = 1
        )
        assertEquals(ContactSendRecordStatus.DUPLICATE, replayedSend.status)
        assertEquals(1, replayedSend.count)
        assertEquals(1, contactLedger.successfulSendCount("contact-completed"))
        closure += "SEND:CONFIRMED"
        assertEquals(ContactPendingRecoveryAction.SEND_IMAGE,
            contactLedger.pendingRecoveryAction("contact-completed"))
        val mediaCheckpoint = requireNotNull(contactLedger.followUpCheckpoint("contact-completed"))
        assertFalse(contactLedger.confirmInterceptionEnabled("contact-completed", mediaCheckpoint))
        assertFalse(contactLedger.confirmImageSent("contact-completed", mediaCheckpoint.copy(revision = 1)))
        assertFalse(contactLedger.confirmImageSent("other-contact", mediaCheckpoint))
        assertEquals(ContactImageSendStatus.PENDING_SEND,
            mediaRepository.loadAll().single().imageStatus)
        assertEquals(ContactPendingRecoveryAction.SEND_IMAGE,
            contactLedger.pendingRecoveryAction("contact-completed"))
        assertTrue(contactLedger.confirmImageSent("contact-completed", mediaCheckpoint))
        assertEquals(ContactImageSendStatus.SENT_CONFIRMED,
            mediaRepository.loadAll().single().imageStatus)

        // The shared ledger boundary also remains protected at the two-send threshold:
        // duplicate receipts do not advance it, and restart does not lose the follow-up.
        val thresholdRepository = InMemoryContactMessageLedgerRepository()
        var thresholdLedger = ContactMessageLedger(thresholdRepository)
        assertEquals(ContactSendRecordStatus.RECORDED,
            thresholdLedger.recordSuccessfulSend("threshold-contact", "one", imageThreshold = 2).status)
        assertEquals(ContactSendRecordStatus.DUPLICATE,
            thresholdLedger.recordSuccessfulSend("threshold-contact", "one", imageThreshold = 2).status)
        assertEquals(ContactSendRecordStatus.RECORDED,
            thresholdLedger.recordSuccessfulSend("threshold-contact", "two", imageThreshold = 2).status)
        val thresholdCheckpoint = requireNotNull(thresholdLedger.followUpCheckpoint("threshold-contact"))
        assertFalse(thresholdLedger.confirmInterceptionEnabled("threshold-contact", thresholdCheckpoint))
        thresholdLedger = ContactMessageLedger(thresholdRepository)
        val resumedThresholdCheckpoint = requireNotNull(thresholdLedger.followUpCheckpoint("threshold-contact"))
        assertEquals(thresholdCheckpoint, resumedThresholdCheckpoint)
        assertFalse(thresholdLedger.confirmInterceptionEnabled("threshold-contact", resumedThresholdCheckpoint))
        assertFalse(thresholdLedger.confirmImageSent("wrong-contact", resumedThresholdCheckpoint))
        assertTrue(thresholdLedger.confirmImageSent("threshold-contact", resumedThresholdCheckpoint))
        thresholdLedger = ContactMessageLedger(thresholdRepository)
        assertEquals(null, thresholdLedger.followUpCheckpoint("threshold-contact"))
        closure += "MEDIA:${mediaRepository.loadAll().single().imageStatus}"
        closure += "RETURN:${restored.completeCurrentUnfinishedSession()}"

        val quota = AiReplyTaskSliceQuota()
        assertTrue(quota.record(confirmedReceipt, key(completed)))
        assertFalse(quota.record(confirmedReceipt, key(completed)))
        closure += "COUNT:${quota.completed}"
        closure += "CONTINUE:${restored.evaluateListSnapshot(snapshot, false, 2).nextCandidate?.nameText}"

        assertEquals(
            listOf("READ:next", "REPLY_CONTEXT:今晚有空吗", "SEND:CONFIRMED", "MEDIA:SENT_CONFIRMED",
                "RETURN:false", "COUNT:1", "CONTINUE:next"),
            closure
        )
        assertEquals("next", restored.evaluateListSnapshot(snapshot, false, 2).nextCandidate?.nameText)
    }

    private fun key(candidate: ChatListCandidateSnapshot): String =
        ChatSessionManagementPolicy.stableSessionKey(candidate)

    private fun snapshot(vararg candidates: ChatListCandidateSnapshot) = ChatPageSnapshot(
        packageName = "com.immomo.momo",
        activityClass = "MaintabActivity",
        pageKind = ChatPageKind.CHAT_LIST,
        scannedNodeCount = candidates.size,
        editableInputCount = 0,
        messageListCount = 0,
        sendActionCount = 0,
        messageRelatedViewIdCount = 0,
        hasChatTab = true,
        messageListTarget = null,
        inputFieldTarget = null,
        chatListViewport = ScreenRect(0, 0, 720, 1600),
        chatListCandidates = candidates.toList()
    )

    private fun candidate(rowIndex: Int, name: String, unread: ChatUnreadStatus) =
        ChatListCandidateSnapshot(
            rowIndex = rowIndex,
            rowTarget = NodeTarget(
                WindowRef("com.immomo.momo", "MaintabActivity", 1, 1),
                NodePath(listOf(0, rowIndex)),
                expectedClassName = "android.widget.RelativeLayout"
            ),
            rowBounds = ScreenRect(0, 100 + rowIndex * 150, 720, 240 + rowIndex * 150),
            rowVisibleToUser = true,
            intersectsViewport = true,
            fullyInsideViewport = true,
            rowBoundsValid = true,
            avatarBounds = ScreenRect(20, 110 + rowIndex * 150, 110, 200 + rowIndex * 150),
            avatarPath = NodePath(listOf(0, rowIndex, 0)),
            nameText = name,
            nameSource = ChatNodeTextSource.NODE_TEXT,
            nameNodePath = NodePath(listOf(0, rowIndex, 1)),
            nameBounds = ScreenRect(150, 110 + rowIndex * 150, 380, 140 + rowIndex * 150),
            nameNodeVisibleToUser = true,
            nameBoundsIntersectViewport = true,
            nameBoundsFullyInsideViewport = true,
            nameBoundsValid = true,
            previewText = "preview-$rowIndex",
            previewSource = ChatNodeTextSource.NODE_TEXT,
            previewNodePath = NodePath(listOf(0, rowIndex, 2)),
            previewBounds = ScreenRect(150, 150 + rowIndex * 150, 620, 190 + rowIndex * 150),
            previewNodeVisibleToUser = true,
            previewBoundsIntersectViewport = true,
            previewBoundsFullyInsideViewport = true,
            previewBoundsValid = true,
            timestampText = "10:20",
            timestampSource = ChatNodeTextSource.NODE_TEXT,
            timestampNodePath = null,
            timestampBounds = null,
            timestampNodeVisibleToUser = false,
            statusNewNodePresent = false,
            unreadStatus = unread,
            selectionClass = "PRIVATE_CHAT",
            rowClippedAtViewportEdge = false
        )
}
