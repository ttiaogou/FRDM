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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The single primary business entry for the private-message closure. */
class PrivateMessagesGoldenClosureTest {
    @Test
    fun readsConfirmsCountsReturnsAndContinuesToNextPrivateUser() {
        val completed = candidate(0, "completed", ChatUnreadStatus.READ)
        val next = candidate(1, "next", ChatUnreadStatus.UNREAD)
        val snapshot = snapshot(completed, next)
        val executor = PrivateMessagesTraversalTaskExecutor().apply {
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
            lockedUnreadSetFinalized = true
            initialUnreadGateSwipeCompleted = true
            lockedUnreadSessionKeys += setOf(key(completed), key(next))
            attemptedSessionKeys += key(completed)
            checkpointLastSuccessfulTaskId = "private-receipt-1"
            recordVerifiedViewport(snapshot)
        }
        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(executor.checkpoint()) }

        val closure = mutableListOf<String>()
        closure += "READ:${restored.evaluateListSnapshot(snapshot, false, 2).nextCandidate?.nameText}"
        closure += "RETURN:${restored.completeCurrentUnfinishedSession()}"

        val quota = AiReplyTaskSliceQuota()
        assertTrue(quota.record("private-receipt-1", key(completed)))
        assertFalse(quota.record("private-receipt-1", key(completed)))
        closure += "COUNT:${quota.completed}"
        closure += "CONTINUE:${restored.evaluateListSnapshot(snapshot, false, 2).nextCandidate?.nameText}"

        assertEquals(
            listOf("READ:next", "RETURN:false", "COUNT:1", "CONTINUE:next"),
            closure
        )
        assertEquals("private-receipt-1", restored.checkpointLastSuccessfulTaskId)
        assertFalse(restored.attemptedSessionKeys.contains(key(next)))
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
