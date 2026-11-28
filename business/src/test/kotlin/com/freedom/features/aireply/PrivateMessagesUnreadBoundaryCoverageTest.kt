package com.freedom.features.aireply

import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.NodeTarget
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.features.aireply.ports.ChatListCandidateSnapshot
import com.freedom.features.aireply.ports.ChatNodeTextSource
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ChatUnreadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateMessagesUnreadBoundaryCoverageTest {
    private fun viewport(first: Int, count: Int, total: Int, unread: Set<Int> = emptySet()) =
        snapshot(*(first until first + count).map { index ->
            candidate(index, "Contact $index",
                if (index in unread) ChatUnreadStatus.UNREAD else ChatUnreadStatus.READ,
                top = 100 + (index - first) * 150)
        }.toTypedArray()).copy(
            windowGeneration = 1L,
            chatListCollectionRowCount = total,
            chatListVisibleCollectionRows = (first until first + count).toList(),
            chatListCanScrollForward = first + count < total,
            chatListCanScrollBackward = first > 0
        )

    @Test
    fun partialReadTopCannotCloseAdmissionAndReadMiddleDoesNotHideLowerUnread() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val top = viewport(0, 2, 8)
        val middle = viewport(2, 2, 8)
        val hiddenUnread = viewport(4, 2, 8, setOf(5))
        val suffix = viewport(6, 2, 8)
        assertEquals(true, executor.collectionBoundaryEvidence(top, toTop = true))
        assertEquals(false, executor.collectionBoundaryEvidence(top, toTop = false))
        repeat(2) {
            val result = executor.evaluateListSnapshot(top, false, 2)
            assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING, result.unreadAdmissionDecision)
            assertFalse(executor.lockedUnreadSetFinalized)
            assertEquals(null, result.nextCandidate)
        }
        repeat(2) {
            assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
                executor.evaluateListSnapshot(middle, false, 2).unreadAdmissionDecision)
            assertFalse(executor.lockedUnreadSetFinalized)
        }
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateListSnapshot(hiddenUnread, false, 2).unreadAdmissionDecision)
        assertTrue(executor.normalInboxHadUnread)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            executor.evaluateListSnapshot(suffix, false, 2).unreadAdmissionDecision)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED,
            executor.evaluateListSnapshot(suffix, false, 2).unreadAdmissionDecision)
        executor.pendingScrollBaseline = executor.scrollPositionKeys(suffix)
        executor.pendingScrollToTop = true
        assertEquals("Contact 5", executor.evaluateListSnapshot(hiddenUnread, false, 2).nextCandidate?.nameText)
    }

    @Test
    fun emptyMultiViewportRoundCanReturnToTopAfterIndependentLowerProof() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val top = viewport(0, 2, 6)
        val middle = viewport(2, 2, 6)
        val bottom = viewport(4, 2, 6)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateListSnapshot(top, false, 2).unreadAdmissionDecision)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateListSnapshot(middle, false, 2).unreadAdmissionDecision)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            executor.evaluateListSnapshot(bottom, false, 2).unreadAdmissionDecision)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED,
            executor.evaluateListSnapshot(bottom, false, 2).unreadAdmissionDecision)
        executor.pendingScrollBaseline = executor.scrollPositionKeys(bottom)
        executor.pendingScrollToTop = true
        executor.evaluateListSnapshot(middle, false, 2)
        executor.pendingScrollBaseline = executor.scrollPositionKeys(middle)
        executor.pendingScrollToTop = true
        assertEquals(PrivateMessagesScrollObservationDecision.TOP_BOUNDARY_CANDIDATE,
            executor.evaluateListSnapshot(top, false, 2).scrollDecision)
        executor.atTop = true // Simulate the existing delayed independent top confirmation.
        val result = executor.evaluateListSnapshot(top, false, 2)
        assertEquals(null, result.unreadAdmissionDecision)
        assertEquals(null, result.nextCandidate)
        assertTrue(executor.atTop)
        assertTrue(executor.lockedUnreadSetFinalized)
        assertFalse(executor.scanContinuityRecoveryPending)
    }

    @Test
    fun oldFinalizedEmptyCheckpointAtPartialTopMustReproveOriginWithoutRetiringLedger() {
        val top = viewport(0, 2, 6)
        val original = PrivateMessagesTraversalTaskExecutor().apply {
            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP
            lockedUnreadSetFinalized = true
            initialInboxPositionCheckCompleted = true
            initialUnreadGateSwipeCompleted = true
            atTop = true
            attemptedSessionKeys += "prior-attempt"
            checkpointLastSuccessfulTaskId = "prior-confirmed-receipt"
            recordVerifiedViewport(top)
        }
        val saved = original.checkpoint()
        val restored = PrivateMessagesTraversalTaskExecutor().apply { restore(saved) }
        val result = restored.evaluateListSnapshot(top, false, 2)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING, result.unreadAdmissionDecision)
        assertTrue(restored.scanContinuityRecoveryPending)
        assertFalse(restored.atTop)
        assertEquals(saved.attemptedSessionKeys, restored.attemptedSessionKeys)
        assertEquals(saved.lastSuccessfulTaskId, restored.checkpointLastSuccessfulTaskId)
        assertEquals(null, result.nextCandidate)
    }

    @Test
    fun provenSingleViewportStillAllowsNoUnreadWithoutGesture() {
        val executor = PrivateMessagesTraversalTaskExecutor().apply { atTop = true }
        val full = viewport(0, 2, 2)
        assertEquals(true, executor.collectionBoundaryEvidence(full, toTop = true))
        assertEquals(true, executor.collectionBoundaryEvidence(full, toTop = false))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            executor.evaluateUnreadAdmission(full))
        assertEquals(PrivateMessagesUnreadAdmissionDecision.NO_UNREAD,
            executor.evaluateUnreadAdmission(full))
    }

    @Test
    fun middleReadOriginRemainsValidButAloneCannotProveEmptyPartialTop() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val middle = viewport(2, 2, 6)
        val top = viewport(0, 2, 6)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.WAIT_FOR_UNREAD_BOUNDARY_CONFIRMATION,
            executor.evaluateListSnapshot(middle, false, 2).unreadAdmissionDecision)
        assertEquals(PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED,
            executor.evaluateListSnapshot(middle, false, 2).unreadAdmissionDecision)
        executor.pendingScrollBaseline = executor.scrollPositionKeys(middle)
        executor.pendingScrollToTop = true
        executor.evaluateListSnapshot(top, false, 2)
        executor.atTop = true
        assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
            executor.evaluateListSnapshot(top, false, 2).unreadAdmissionDecision)
        assertFalse(executor.atTop)
    }

    @Test
    fun contradictoryForwardCapabilityDoesNotHideKnownLowerRows() {
        val executor = PrivateMessagesTraversalTaskExecutor()
        val partial = viewport(0, 2, 6).copy(chatListCanScrollForward = false)
        assertEquals(false, executor.collectionBoundaryEvidence(partial, toTop = false))
        repeat(2) {
            assertEquals(PrivateMessagesUnreadAdmissionDecision.CONTINUE_BOTTOM_POSITIONING,
                executor.evaluateListSnapshot(partial, false, 2).unreadAdmissionDecision)
            assertFalse(executor.lockedUnreadSetFinalized)
        }
    }

    private fun snapshot(vararg candidates: ChatListCandidateSnapshot) = ChatPageSnapshot(
        packageName = "com.immomo.momo",
        activityClass = "MaintabActivity",
        pageKind = com.freedom.features.aireply.ports.ChatPageKind.CHAT_LIST,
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

    private fun candidate(
        rowIndex: Int,
        name: String,
        unread: ChatUnreadStatus,
        top: Int = 100 + rowIndex * 150,
        previewBoundsValid: Boolean = true,
        badgePresent: Boolean = false,
        rowHeight: Int = 140,
        clippedAtEdge: Boolean = false,
        selectionClass: String = "PRIVATE_CHAT",
        previewBounds: ScreenRect = ScreenRect(150, top + 50, 620, top + 90),
        previewBoundsIntersectViewport: Boolean = true,
        previewBoundsFullyInsideViewport: Boolean = true,
        rowVisible: Boolean = true,
        inViewport: Boolean = true,
        windowGeneration: Long = 1L,
        nameNodeVisible: Boolean = true,
        previewNodeVisible: Boolean = true
    ): ChatListCandidateSnapshot {
        val row = ScreenRect(0, top, 720, top + rowHeight)
        val nameBounds = ScreenRect(150, top + 10, 380, top + 40)
        return ChatListCandidateSnapshot(
            rowIndex = rowIndex,
            rowTarget = NodeTarget(
                WindowRef("com.immomo.momo", "MaintabActivity", windowGeneration, 1),
                NodePath(listOf(0, rowIndex)),
                expectedClassName = "android.widget.RelativeLayout"
            ),
            rowBounds = row,
            rowVisibleToUser = rowVisible,
            intersectsViewport = inViewport,
            fullyInsideViewport = inViewport,
            rowBoundsValid = true,
            avatarBounds = ScreenRect(20, top + 10, 110, top + 100),
            avatarPath = NodePath(listOf(0, rowIndex, 0)),
            nameText = name,
            nameSource = ChatNodeTextSource.NODE_TEXT,
            nameNodePath = NodePath(listOf(0, rowIndex, 1)),
            nameBounds = nameBounds,
            nameNodeVisibleToUser = nameNodeVisible,
            nameBoundsIntersectViewport = true,
            nameBoundsFullyInsideViewport = true,
            nameBoundsValid = true,
            previewText = "Preview $rowIndex",
            previewSource = ChatNodeTextSource.NODE_TEXT,
            previewNodePath = NodePath(listOf(0, rowIndex, 2)),
            previewBounds = previewBounds,
            previewNodeVisibleToUser = previewNodeVisible,
            previewBoundsIntersectViewport = previewBoundsIntersectViewport,
            previewBoundsFullyInsideViewport = previewBoundsFullyInsideViewport,
            previewBoundsValid = previewBoundsValid,
            timestampText = "10:20",
            timestampSource = ChatNodeTextSource.NODE_TEXT,
            timestampNodePath = null,
            timestampBounds = null,
            timestampNodeVisibleToUser = false,
            statusNewNodePresent = badgePresent,
            unreadStatus = unread,
            selectionClass = selectionClass,
            rowClippedAtViewportEdge = clippedAtEdge
        )
    }
}
