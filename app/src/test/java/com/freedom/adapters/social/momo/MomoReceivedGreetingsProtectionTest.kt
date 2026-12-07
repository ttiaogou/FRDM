package com.freedom.adapters.social.momo
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiAccessibilityInspector
import com.freedom.adapters.social.momo.shared.page.MomoReceivedGreetingsFingerprintFact
import com.freedom.adapters.social.momo.shared.page.MomoReceivedGreetingsFingerprintPolicy
import com.freedom.adapters.social.momo.shared.page.MomoReceivedGreetingsSurfaceFingerprint
import com.freedom.adapters.social.momo.receivedgreetings.EntryTargetStabilityResult
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsAdmissionDiagnostic
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsEntryPosition
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsEntryPositionMemory
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsEntrySearchController
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsEntryTapDecision
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsEntryTapPolicy
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsPositionReason
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiAutonomousBrowseController
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiCardListTapDecision
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiCardListTapPolicy
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiListSnapshotCoordinator
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiListSnapshotRecoveryPolicy
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiNavigationFlowController
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiNavigationPhase
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiNicknameClickHitPolicy
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiNicknameClickHitResult
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiRowClickHitPolicy
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiRowClickHitResult
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiRunGenerationGuard
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiSafeTargetValidationRetryPolicy
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiTapReadiness
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiTapReadinessPolicy
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiTraversalCheckpointStore
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiTraversalState
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiDeferredRowCheckpointRecord
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRecord
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRepository
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnJournal
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnPhase
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnRecord
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnRepository

import com.freedom.features.aireply.receivedgreetings.ReceivedGreetingsEntryBoundaryPolicy

import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsIdentityFingerprintPolicy

import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsAvatarTargetPolicy

import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsCardDeckFacts

import com.freedom.adapters.social.momo.shared.popup.MomoPopupCandidatePolicy

import com.freedom.adapters.social.momo.MomoInterceptionRecoveryPolicy

import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsNavigationEvidencePolicy

import com.freedom.adapters.social.momo.shared.navigation.MomoNavigationEvidenceInspector

import com.freedom.adapters.social.momo.shared.profile.MomoPlatformIdentityParser
import com.freedom.adapters.social.momo.shared.profile.MomoPlatformIdentityStatus
import com.freedom.adapters.social.momo.shared.profile.MomoProfileDeferredRetryGate
import com.freedom.adapters.social.momo.shared.profile.MomoProfileScrollPolicy

import com.freedom.adapters.social.momo.shared.navigation.MomoReturnStabilityConfirmationPolicy

import org.junit.Test
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.NodeTarget
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.features.aireply.ports.ChatListCandidateSnapshot
import com.freedom.features.aireply.ports.ChatNodeTextSource
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ChatUnreadStatus
import org.junit.Assert.assertEquals
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import org.junit.Assert.*
import com.freedom.core.runtime.RunMode
import com.freedom.core.runtime.TargetAppReadinessController
import com.freedom.core.runtime.TargetAppReadinessEvidence
import com.freedom.features.aireply.ports.ChatSessionManagementPolicy
import com.freedom.core.accessibility.api.*
import com.freedom.core.accessibility.query.NodeQueryBudget
import com.freedom.core.accessibility.query.NodeTreeIndex
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import com.freedom.features.aireply.policy.ConversationFilterDecision
import com.freedom.features.aireply.policy.ConversationFilterEvidence
import com.freedom.features.aireply.policy.ConversationFilterReason
import com.freedom.features.aireply.policy.ConversationFilterResult
import com.freedom.features.aireply.policy.ConversationFilterSettings
import com.freedom.core.runtime.PageRuntimeLifecycle
import com.freedom.core.runtime.PageRuntimeSessionState
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import com.freedom.core.runtime.UiWriteAuthorization
import com.freedom.core.runtime.UiWriteScope

private class FakeScheduler {
    data class Scheduled(val task: Runnable, val delayMs: Long)
    val scheduled = mutableListOf<Scheduled>()
    val removed = mutableListOf<Runnable>()

    fun postDelayed(task: Runnable, delayMs: Long) {
        scheduled += Scheduled(task, delayMs)
    }

    fun remove(task: Runnable) {
        removed += task
        scheduled.removeAll { it.task === task }
    }

    fun schedule(delayMs: Long, task: () -> Unit): com.freedom.core.runtime.ScheduledTask {
        val runnable = Runnable { task() }
        postDelayed(runnable, delayMs)
        return com.freedom.core.runtime.ScheduledTask { remove(runnable) }
    }

    fun runNext() {
        val next = scheduled.removeAt(0)
        next.task.run()
    }
}

private class InMemoryRepository : MomoSayHiTraversalCheckpointRepository {
    var value: MomoSayHiTraversalCheckpointRecord? = null
    override fun load(nowEpochMs: Long): MomoSayHiTraversalCheckpointRecord? = value
    override fun save(checkpoint: MomoSayHiTraversalCheckpointRecord) {
        value = checkpoint
    }
    override fun clear() {
        value = null
    }
}

/** Platform-specific support for B02; not another business golden entry. */
class MomoReceivedGreetingsProtectionTest {

    internal class CardListTargetFixture {
        fun acceptsOnlyClickableCloseContainerWithExactListLabel() {
            val tree = cardTree()
            val result = MomoSayHiCardListTapPolicy.evaluate(tree, 512, 910)
            assertTrue(result is MomoSayHiCardListTapDecision.Ready)
            result as MomoSayHiCardListTapDecision.Ready
            assertEquals(listOf(0), result.controlPath)
            assertEquals(listOf(0, 1), result.labelPath)
            assertEquals(rect(418, 22, 490, 58), result.tapBounds)
            assertEquals(rect(405, 8, 500, 72), result.controlBounds)
        }

        fun rejectsMissingOrAmbiguousListLabel() {
            val missing = cardTree(labelText = "关闭")
            val ambiguous = cardTree(duplicateLabel = true)
            assertEquals(
                "LIST_LABEL_COUNT=0",
                (MomoSayHiCardListTapPolicy.evaluate(missing, 512, 910) as MomoSayHiCardListTapDecision.Rejected).reason
            )
            assertEquals(
                "LIST_LABEL_COUNT=2",
                (MomoSayHiCardListTapPolicy.evaluate(ambiguous, 512, 910) as MomoSayHiCardListTapDecision.Rejected).reason
            )
        }

        fun rejectsNonClickableOrDuplicateCloseContainer() {
            val notClickable = cardTree(controlClickable = false)
            val duplicate = cardTree(duplicateControl = true)
            assertEquals(
                "CLOSE_CONTAINER_NOT_VISIBLE_ENABLED_CLICKABLE_OR_BOUNDED",
                (MomoSayHiCardListTapPolicy.evaluate(notClickable, 512, 910) as MomoSayHiCardListTapDecision.Rejected).reason
            )
            assertEquals(
                "CLOSE_CONTAINER_COUNT=2",
                (MomoSayHiCardListTapPolicy.evaluate(duplicate, 512, 910) as MomoSayHiCardListTapDecision.Rejected).reason
            )
        }

        fun requiresCardStructureAndSafeBoundsRegardlessOfActivity() {
            for (activity in listOf("", MomoSayHiPageContract.LIST_ACTIVITY, "OtherActivity",
                MomoSayHiPageContract.CARD_ACTIVITY)) {
                val card = cardTree().let { it.copy(window = it.window.copy(activityClass = activity)) }
                assertTrue(MomoSayHiCardListTapPolicy.evaluate(card, 512, 910) is MomoSayHiCardListTapDecision.Ready)
                val headerOnly = card.copy(nodes = card.nodes.filter { it.path.childIndices.firstOrNull() == 0 })
                assertEquals("SAYHI_CARD_STRUCTURE_NOT_CONFIRMED",
                    (MomoSayHiCardListTapPolicy.evaluate(headerOnly, 512, 910) as MomoSayHiCardListTapDecision.Rejected).reason)
                val foreign = card.copy(nodes = card.nodes.map {
                    if (it.viewId == MomoSayHiPageContract.CARD_CONTENT_VIEW_ID) it.copy(packageName = "other") else it
                })
                assertTrue(MomoSayHiCardListTapPolicy.evaluate(foreign, 512, 910) is MomoSayHiCardListTapDecision.Rejected)
                assertTrue(MomoSayHiCardListTapPolicy.evaluate(card.copy(truncated = true), 512, 910) is MomoSayHiCardListTapDecision.Rejected)
                assertTrue(MomoSayHiCardListTapPolicy.evaluate(card.copy(windowId = 8), 512, 910) is MomoSayHiCardListTapDecision.Rejected)
            }
            val outside = cardTree(controlBounds = rect(405, 8, 530, 72), labelBounds = rect(418, 22, 490, 58))
            // A verified card changes only the deck heuristic; explicit dialogs and unknown
            // dismissable nodes still block even if Activity is missing.
            assertTrue(MomoReceivedGreetingsCardDeckFacts.classify(
                MomoSayHiPageContract.CARD_ACTIVITY, false, "com.immomo.momo:id/slideStackView"
            ).insideExpectedContent)
            assertFalse(MomoReceivedGreetingsCardDeckFacts.classify(
                MomoSayHiPageContract.LIST_ACTIVITY, false, "com.immomo.momo:id/slideStackView"
            ).insideExpectedContent)
            assertTrue(MomoPopupCandidatePolicy.candidateScore(false, false, true, false, true) > 0)
            assertTrue(MomoPopupCandidatePolicy.candidateScore(false, false, false, true, true) > 0)
            assertEquals(
                "CLOSE_CONTAINER_OUTSIDE_SCREEN",
                (MomoSayHiCardListTapPolicy.evaluate(outside, 512, 910) as MomoSayHiCardListTapDecision.Rejected).reason
            )
        }

        fun requiresTwoFreshSnapshotsToPreserveSameTargetGeometry() {
            val firstTree = cardTree(capturedAt = 100L)
            val movedTree = cardTree(capturedAt = 200L, controlBounds = rect(400, 8, 495, 72))
            val first = MomoSayHiCardListTapPolicy.evaluate(firstTree, 512, 910) as MomoSayHiCardListTapDecision.Ready
            val moved = MomoSayHiCardListTapPolicy.evaluate(movedTree, 512, 910) as MomoSayHiCardListTapDecision.Ready
            assertTrue(!MomoSayHiCardListTapPolicy.hasStableTargetPosition(firstTree, first, movedTree, moved))

            val latestTree = cardTree(capturedAt = 200L)
            val latest = MomoSayHiCardListTapPolicy.evaluate(latestTree, 512, 910) as MomoSayHiCardListTapDecision.Ready
            assertTrue(MomoSayHiCardListTapPolicy.hasStableTargetPosition(firstTree, first, latestTree, latest))
            val staleTree = latestTree.copy(capturedAtEpochMs = 99L)
            assertFalse(MomoSayHiCardListTapPolicy.hasStableTargetPosition(firstTree, first, staleTree, latest))
            val newWindow = latestTree.copy(window = latestTree.window.copy(generation = 2L))
            assertFalse(MomoSayHiCardListTapPolicy.hasStableTargetPosition(firstTree, first, newWindow, latest))
            val truncated = latestTree.copy(truncated = true)
            assertFalse(MomoSayHiCardListTapPolicy.hasStableTargetPosition(firstTree, first, truncated, latest))
        }

        private fun cardTree(
            labelText: String = "列表",
            duplicateLabel: Boolean = false,
            controlClickable: Boolean = true,
            duplicateControl: Boolean = false,
            controlBounds: ScreenRect = rect(405, 8, 500, 72),
            labelBounds: ScreenRect = rect(418, 22, 490, 58),
            capturedAt: Long = 100L
        ): AccessibilityTreeSnapshot {
            val nodes = mutableListOf(
                node(listOf(0), "android.widget.LinearLayout", MomoSayHiPageContract.CARD_CLOSE_VIEW_ID,
                    controlBounds, clickable = controlClickable, childCount = 2),
                node(listOf(0, 0), "android.widget.ImageView", "com.immomo.momo:id/iv_close_top",
                    rect(410, 20, 440, 55)),
                node(listOf(0, 1), "android.widget.TextView", "", labelBounds, text = labelText),
                // Reuse the observed slidecard_layout / rv_card_content relationship.
                node(listOf(2), "android.widget.FrameLayout", "com.immomo.momo:id/slidecard_layout",
                    rect(20, 100, 492, 850), childCount = 1),
                node(listOf(2, 0), "androidx.recyclerview.widget.RecyclerView",
                    MomoSayHiPageContract.CARD_CONTENT_VIEW_ID, rect(30, 120, 482, 800), childCount = 1),
                node(listOf(2, 0, 0), "android.widget.TextView", "", rect(40, 140, 120, 180), text = "fixture")
            )
            if (duplicateLabel) nodes += node(
                listOf(0, 2), "android.widget.TextView", "", labelBounds, text = "列表"
            )
            if (duplicateControl) nodes += node(
                listOf(1), "android.widget.LinearLayout", MomoSayHiPageContract.CARD_CLOSE_VIEW_ID,
                rect(300, 8, 390, 72), clickable = true, childCount = 1
            )
            return AccessibilityTreeSnapshot(
                window = WindowRef("com.immomo.momo", MomoSayHiPageContract.CARD_ACTIVITY, 1L, 7),
                nodes = nodes,
                visitedNodeCount = nodes.size,
                truncated = false,
                capturedAtEpochMs = capturedAt,
                windowId = 7
            )
        }

        private fun node(
            path: List<Int>,
            className: String,
            viewId: String,
            bounds: ScreenRect,
            text: String? = null,
            clickable: Boolean = false,
            childCount: Int = 0
        ) = AccessibilityNodeSnapshot(
            path = NodePath(path), className = className, viewId = viewId,
            text = text, contentDescription = null, bounds = bounds,
            visible = true, enabled = true, checkable = false, checked = false,
            clickable = clickable, longClickable = false, scrollable = false,
            editable = false, selected = false, focused = false, childCount = childCount,
            packageName = MomoAppDescriptor.PACKAGE_NAME
        )

        private fun rect(left: Int, top: Int, right: Int, bottom: Int) =
            ScreenRect(left, top, right, bottom)
    }


    // Component regression cases for the received-greetings closure.
    @Test
    fun descendingPastEntryRemembersAboveAcrossDetailAndReturn() = EntryPositionFixture().descendingPastEntryRemembersAboveAcrossDetailAndReturn()

    @Test
    fun unseenEntryAndUnchangedOrDisjointEvidenceNeverInventPosition() = EntryPositionFixture().unseenEntryAndUnchangedOrDisjointEvidenceNeverInventPosition()

    private class EntryPositionFixture {
        private val memory = MomoReceivedGreetingsEntryPositionMemory().apply { beginRun() }

        fun descendingPastEntryRemembersAboveAcrossDetailAndReturn() {
            assertEquals(MomoReceivedGreetingsEntryPosition.VISIBLE, memory.observe(page("A", ENTRY, "B", "C")))
            assertEquals(MomoReceivedGreetingsEntryPosition.ABOVE, memory.observe(page("B", "C", "D", "E")))
            val detail = page("B", "C", "D", "E").copy(pageKind = ChatPageKind.CHAT_DETAIL_CANDIDATE)
            assertEquals(MomoReceivedGreetingsEntryPosition.ABOVE, memory.observe(detail))
            assertEquals(MomoReceivedGreetingsEntryPosition.ABOVE, memory.observe(page("B", "C", "D", "E", generation = 2L)))
            assertEquals(MomoReceivedGreetingsEntryPosition.ABOVE, memory.observe(page("D", "E", "F", "G", generation = 2L)))
        }

        fun unseenEntryAndUnchangedOrDisjointEvidenceNeverInventPosition() {
            assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN, memory.observe(page("A", "B", "C", "D")))
            assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN, memory.observe(page("C", "D", "E", "F")))
            memory.observe(page("A", ENTRY, "B", "C"))
            assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN,
                memory.observe(page("A", "Other", "B", "C")))
            memory.observe(page("A", ENTRY, "B", "C"))
            assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN,
                memory.observe(page("D", "E", "F", "G")))
        }

        private fun page(vararg names: String, generation: Long = 1L): ChatPageSnapshot {
            val window = WindowRef("com.immomo.momo", "MaintabActivity", generation, 1)
            return ChatPageSnapshot(
                packageName = "com.immomo.momo",
                activityClass = "MaintabActivity",
                pageKind = ChatPageKind.CHAT_LIST,
                scannedNodeCount = names.size,
                editableInputCount = 0,
                messageListCount = 0,
                sendActionCount = 0,
                messageRelatedViewIdCount = 0,
                hasChatTab = true,
                messageListTarget = null,
                inputFieldTarget = null,
                chatListViewport = ScreenRect(0, 0, 720, 600),
                chatListCandidates = names.mapIndexed { index, name -> row(index, name, window) },
                windowGeneration = generation
            )
        }

        private fun row(index: Int, name: String, window: WindowRef): ChatListCandidateSnapshot {
            val top = index * 150
            val rowBounds = ScreenRect(0, top, 720, top + 140)
            return ChatListCandidateSnapshot(
                rowIndex = index,
                rowTarget = NodeTarget(window, NodePath(listOf(0, index))),
                rowBounds = rowBounds,
                rowVisibleToUser = true,
                intersectsViewport = true,
                fullyInsideViewport = true,
                rowBoundsValid = true,
                avatarBounds = null,
                avatarPath = null,
                nameText = name,
                nameSource = ChatNodeTextSource.NODE_TEXT,
                nameNodePath = NodePath(listOf(0, index, 1)),
                nameBounds = ScreenRect(150, top + 10, 380, top + 40),
                nameNodeVisibleToUser = true,
                nameBoundsIntersectViewport = true,
                nameBoundsFullyInsideViewport = true,
                nameBoundsValid = true,
                previewText = "Preview",
                previewSource = ChatNodeTextSource.NODE_TEXT,
                previewNodePath = NodePath(listOf(0, index, 2)),
                previewBounds = ScreenRect(150, top + 50, 600, top + 90),
                previewNodeVisibleToUser = true,
                previewBoundsIntersectViewport = true,
                previewBoundsFullyInsideViewport = true,
                previewBoundsValid = true,
                timestampText = null,
                timestampSource = ChatNodeTextSource.NODE_TEXT,
                timestampNodePath = null,
                timestampBounds = null,
                timestampNodeVisibleToUser = false,
                selectionClass = if (name == ENTRY) "SYSTEM_ENTRY" else "PRIVATE_CHAT",
                unreadStatus = ChatUnreadStatus.READ
            )
        }

        private companion object {
            const val ENTRY = "收到的招呼"
        }
    }

    @Test
    fun startsBySearchingEarlierRowsAndReversesAfterTwoIndependentEdgeConfirmations() = EntrySearchFixture().startsBySearchingEarlierRowsAndReversesAfterTwoIndependentEdgeConfirmations()

    @Test
    fun rejectedOrDeferredSwipeNeverReversesKnownAboveSearch() = EntrySearchFixture().rejectedOrDeferredSwipeNeverReversesKnownAboveSearch()

    private class EntrySearchFixture {
        private var nextRequest = 0

        private var clockMs = 0L

        private fun observe(
            controller: MomoReceivedGreetingsEntrySearchController,
            fingerprint: String,
            edge: Boolean? = false
        ): MomoReceivedGreetingsEntrySearchController.Observation {
            clockMs += 500L
            return controller.observeAfterGesture(fingerprint, edge, clockMs)
        }

        private fun confirmEdge(
            controller: MomoReceivedGreetingsEntrySearchController,
            fingerprint: String,
            expected: MomoReceivedGreetingsEntrySearchController.Observation
        ) {
            assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.WAIT_FOR_OBSERVATION,
                observe(controller, fingerprint, true))
            assertEquals(expected, observe(controller, fingerprint, true))
        }

        private fun readmit(controller: MomoReceivedGreetingsEntrySearchController, key: String = "ready") {
            clockMs += com.freedom.features.recovery.RecoveryScheduler.longWaitDelayMs
            assertFalse(controller.mayDispatch(key, clockMs))
            clockMs += 500L
            assertTrue(controller.mayDispatch(key, clockMs))
        }

        private fun beginGesture(controller: MomoReceivedGreetingsEntrySearchController): String {
            val id = "request-${++nextRequest}"
            assertTrue(controller.tryBeginGesture(controller.captureSearchGeneration(), id))
            return id
        }

        private fun completeGesture(controller: MomoReceivedGreetingsEntrySearchController, baseline: String) {
            assertTrue(controller.finishGesture(beginGesture(controller), baseline, clockMs))
        }

        fun startsBySearchingEarlierRowsAndReversesAfterTwoIndependentEdgeConfirmations() {
            val controller = MomoReceivedGreetingsEntrySearchController()
            controller.start()
            assertEquals(VerticalSwipeDirection.DOWN, controller.direction())
            completeGesture(controller, "lower-viewport")
            assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
                observe(controller, "top-viewport"))
            confirmEdge(controller, "top-edge", MomoReceivedGreetingsEntrySearchController.Observation.REVERSED)
            assertEquals(VerticalSwipeDirection.UP, controller.direction())
            assertTrue(controller.isActive())
        }

        fun rejectedOrDeferredSwipeNeverReversesKnownAboveSearch() {
            val controller = MomoReceivedGreetingsEntrySearchController()
            controller.start(MomoReceivedGreetingsEntryPosition.ABOVE)
            repeat(5) { index ->
                assertTrue(controller.finishGesture(beginGesture(controller), null, clockMs))
                assertEquals(index + 1, controller.retryAttempt())
                assertFalse(controller.tryBeginGesture(controller.captureSearchGeneration(), "immediate-$index"))
                assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
                    observe(controller, "same", null))
                assertEquals(VerticalSwipeDirection.DOWN, controller.direction())
                assertFalse(controller.isComplete())
                readmit(controller)
            }
        }
    }

    @Test
    fun freshSnapshotMustPreserveUniqueLabelAndClickableParentPositionBeforeTap() = EntryTapFixture().freshSnapshotMustPreserveUniqueLabelAndClickableParentPositionBeforeTap()

    @Test
    fun olderSecondSnapshotCannotAuthorizeAReceivedGreetingsTap() = EntryTapFixture().olderSecondSnapshotCannotAuthorizeAReceivedGreetingsTap()

    @Test
    fun ambiguousReceivedGreetingsLabelsAreNotClicked() = EntryTapFixture().ambiguousReceivedGreetingsLabelsAreNotClicked()

    private class EntryTapFixture {
        private val inspector = MomoNavigationEvidenceInspector(
            entryLabelTokens = MomoReceivedGreetingsNavigationEvidencePolicy.entryLabelTokens,
            relatedLabelTokens = MomoReceivedGreetingsNavigationEvidencePolicy.relatedLabelTokens,
            toggleLabelTokens = MomoInterceptionRecoveryPolicy.navigationToggleLabelTokens
        )

        fun freshSnapshotMustPreserveUniqueLabelAndClickableParentPositionBeforeTap() {
            val firstTree = entryTree(labelBounds = rect(157, 863, 327, 903), rowBounds = rect(0, 840, 720, 970))
            val latestTree = entryTree(labelBounds = rect(157, 913, 327, 953), rowBounds = rect(0, 890, 720, 1020))
            val firstEvidence = inspector.inspect(firstTree, screenWidth = 720, screenHeight = 1600)
            val latestEvidence = inspector.inspect(latestTree, screenWidth = 720, screenHeight = 1600)
            val first = MomoReceivedGreetingsEntryTapPolicy.evaluate(
                firstTree, firstEvidence, 720, 1600
            ) as MomoReceivedGreetingsEntryTapDecision.Ready
            val latest = MomoReceivedGreetingsEntryTapPolicy.evaluate(
                latestTree, latestEvidence, 720, 1600
            ) as MomoReceivedGreetingsEntryTapDecision.Ready

            assertTrue(!MomoReceivedGreetingsEntryTapPolicy.hasStableTargetPosition(
                firstTree, first, latestTree, latest
            ))
        }

        fun olderSecondSnapshotCannotAuthorizeAReceivedGreetingsTap() {
            val original = entryTree(labelBounds = rect(157, 863, 327, 903), rowBounds = rect(0, 840, 720, 970))
            val firstTree = original.copy(capturedAtEpochMs = 200L)
            val latestTree = original.copy(capturedAtEpochMs = 100L)
            val first = MomoReceivedGreetingsEntryTapPolicy.evaluate(
                firstTree, inspector.inspect(firstTree, 720, 1600), 720, 1600
            ) as MomoReceivedGreetingsEntryTapDecision.Ready
            val latest = MomoReceivedGreetingsEntryTapPolicy.evaluate(
                latestTree, inspector.inspect(latestTree, 720, 1600), 720, 1600
            ) as MomoReceivedGreetingsEntryTapDecision.Ready

            assertTrue(!MomoReceivedGreetingsEntryTapPolicy.hasStableTargetPosition(
                firstTree, first, latestTree, latest
            ))
        }

        fun ambiguousReceivedGreetingsLabelsAreNotClicked() {
            val tree = tree(
                node(
                    path = listOf(0), className = "android.widget.RelativeLayout",
                    viewId = "entry_row_a", bounds = rect(0, 300, 720, 420), clickable = true
                ),
                node(
                    path = listOf(0, 0), className = "android.widget.TextView",
                    viewId = "entry_label_a", bounds = rect(100, 330, 300, 370), text = "收到的招呼"
                ),
                node(
                    path = listOf(1), className = "android.widget.RelativeLayout",
                    viewId = "entry_row_b", bounds = rect(0, 500, 720, 620), clickable = true
                ),
                node(
                    path = listOf(1, 0), className = "android.widget.TextView",
                    viewId = "entry_label_b", bounds = rect(100, 530, 300, 570), text = "收到的招呼"
                )
            )
            val evidence = inspector.inspect(tree, screenWidth = 720, screenHeight = 1600)

            val result = MomoReceivedGreetingsEntryTapPolicy.evaluate(
                tree = tree,
                evidence = evidence,
                screenWidth = 720,
                screenHeight = 1600
            )

            assertTrue(result is MomoReceivedGreetingsEntryTapDecision.Rejected)
            result as MomoReceivedGreetingsEntryTapDecision.Rejected
            assertEquals("ENTRY_LABEL_COUNT=2", result.reason)
        }

        private fun entryTree(labelBounds: ScreenRect, rowBounds: ScreenRect) = tree(
            node(
                path = listOf(0), className = "android.widget.RelativeLayout",
                viewId = "com.immomo.momo:id/item_layout", bounds = rowBounds, clickable = true
            ),
            node(
                path = listOf(0, 0), className = "android.widget.TextView",
                viewId = "com.immomo.momo:id/chatlist_item_tv_name", bounds = labelBounds,
                text = "收到的招呼"
            )
        )

        private fun tree(vararg nodes: AccessibilityNodeSnapshot) = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", "com.immomo.momo.maintab.MaintabActivity", 1L),
            nodes = nodes.toList(),
            visitedNodeCount = nodes.size,
            truncated = false
        )

        private fun node(
            path: List<Int>,
            className: String,
            viewId: String,
            bounds: ScreenRect,
            text: String? = null,
            clickable: Boolean = false
        ) = AccessibilityNodeSnapshot(
            path = NodePath(path),
            className = className,
            viewId = viewId,
            text = text,
            contentDescription = null,
            bounds = bounds,
            visible = true,
            enabled = true,
            checkable = false,
            checked = false,
            clickable = clickable,
            longClickable = false,
            scrollable = false,
            editable = false,
            selected = false,
            focused = false,
            childCount = 0
        )

        private fun rect(left: Int, top: Int, right: Int, bottom: Int) =
            ScreenRect(left, top, right, bottom)
    }

    @Test
    fun refusesToUseWholeClickableRowAsAvatarFallback() = AvatarTargetFixture().refusesToUseWholeClickableRowAsAvatarFallback()

    private class AvatarTargetFixture {
        private fun node(
            path: List<Int>,
            id: String = "",
            bounds: ScreenRect,
            clickable: Boolean = false,
            text: String? = null,
            contentDescription: String? = null,
            children: Int = 0,
            className: String = "android.view.ViewGroup",
            packageName: String = MomoAppDescriptor.PACKAGE_NAME
        ) = AccessibilityNodeSnapshot(
            path = NodePath(path), className = className, viewId = id,
            text = text, contentDescription = contentDescription, bounds = bounds, visible = true,
            enabled = true, checkable = false, checked = false, clickable = clickable,
            longClickable = false, scrollable = false, editable = false, selected = false,
            focused = false, childCount = children, packageName = packageName
        )

        /**
         * The production inspector deliberately requires the confirmed page shell before extracting
         * rows. These tests focus on row tap targets, so add the minimum complete shell evidence while
         * preserving the row paths under test.
         */

        private fun confirmedReceivedGreetingsList(tree: AccessibilityTreeSnapshot): AccessibilityTreeSnapshot {
            val nodes = tree.nodes.map { current ->
                when {
                    current.path.childIndices.isEmpty() -> current.copy(
                        viewId = "com.immomo.momo:id/layout_content",
                        childCount = maxOf(current.childCount, 2),
                        packageName = MomoAppDescriptor.PACKAGE_NAME
                    )
                    current.path.childIndices == listOf(0) &&
                        current.viewId == MomoSayHiPageContract.LIST_VIEW_ID -> current.copy(
                        className = "androidx.recyclerview.widget.RecyclerView",
                        enabled = true,
                        scrollable = true,
                        childCount = maxOf(current.childCount, 2),
                        packageName = MomoAppDescriptor.PACKAGE_NAME
                    )
                    else -> current.copy(packageName = MomoAppDescriptor.PACKAGE_NAME)
                }
            }
            // The production page fingerprint requires one of its two stable routes. Keep this
            // tap-policy fixture valid with the observed fixed section title instead of relying on
            // the older, weaker list-container-only shape.
            return tree.copy(nodes = nodes + listOf(
                node(
                    listOf(0, 1), "com.immomo.momo:id/title",
                    bounds = ScreenRect(24, 170, 220, 210), text = "全部招呼"
                ),
                node(
                    listOf(1), "com.immomo.momo:id/appbar_id",
                    bounds = ScreenRect(0, 0, 720, 150), children = 1
                ),
                node(
                    listOf(1, 0), "com.immomo.momo:id/toolbar_id",
                    bounds = ScreenRect(0, 0, 720, 150), children = 1
                )
            ))
        }

        fun refusesToUseWholeClickableRowAsAvatarFallback() {
            val tree = AccessibilityTreeSnapshot(
                window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 2),
                nodes = listOf(
                    node(emptyList(), bounds = ScreenRect(0, 0, 720, 1600), children = 1),
                    node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, ScreenRect(0, 150, 720, 1500), children = 1),
                    node(listOf(0, 0), "com.immomo.momo:id/user_row", ScreenRect(0, 200, 720, 360), clickable = true, children = 3),
                    node(listOf(0, 0, 0), "com.immomo.momo:id/userlist_item_tv_name", ScreenRect(150, 210, 330, 250), text = "小雨"),
                    node(listOf(0, 0, 1), "com.immomo.momo:id/userlist_item_iv_face", ScreenRect(24, 210, 134, 320), children = 1),
                    node(listOf(0, 0, 1, 0), "com.immomo.momo:id/img_avatar", ScreenRect(24, 210, 134, 320)),
                    node(listOf(0, 0, 2), "com.immomo.momo:id/hilist_tv_red", ScreenRect(680, 210, 700, 230))
                ),
                visitedNodeCount = 7,
                truncated = false
            )

            val row = MomoSayHiAccessibilityInspector().inspect(
                confirmedReceivedGreetingsList(tree)
            ).listRows.single()
            assertNull(row.avatarTapTarget)
            assertNotNull(row.rowTapTarget)
        }
    }

    @Test
    fun pendingReadOnlyRecoveryCannotRunAfterTaskSwitchOrReset() = ListObservationFixture().pendingReadOnlyRecoveryCannotRunAfterTaskSwitchOrReset()

    @Test
    fun gestureInFlightDefersReadOnlyPollWithoutInspectingOrChangingRetryBudget() = ListObservationFixture().gestureInFlightDefersReadOnlyPollWithoutInspectingOrChangingRetryBudget()

    private class ListObservationFixture {


        fun pendingReadOnlyRecoveryCannotRunAfterTaskSwitchOrReset() {
            val scheduler = FakeScheduler()
            var navigationRelevant = true
            var inspections = 0
            val coordinator = MomoSayHiListSnapshotCoordinator(
                recoveryPolicy = MomoSayHiListSnapshotRecoveryPolicy(sampleDelayMs = { it.first }),
                isNavigationRelevant = { navigationRelevant },
                isGestureBusy = { false },
                beforeFreshInspection = {},
                inspectFreshSnapshot = { inspections++ },
                onLog = {},
                scheduleReadOnlyObservation = scheduler::schedule,
                currentGeneration = { 1L },
                currentLease = { null },
                elapsedRealtimeMs = { 1_000L }
            )
            coordinator.scheduleInspection(30_000L, "DEFERRED_SAFE_TARGET_READ_ONLY_POLL", retry = false)
            val stale = scheduler.scheduled.single().task
            assertTrue(coordinator.isPending)
            navigationRelevant = false
            scheduler.runNext()
            assertEquals(0, inspections)
            assertFalse(coordinator.isPending)

            navigationRelevant = true
            coordinator.scheduleInspection(30_000L, "DEFERRED_SAFE_TARGET_READ_ONLY_POLL", retry = false)
            val afterSwitch = scheduler.scheduled.single().task
            coordinator.reset()
            assertFalse(coordinator.isPending)
            assertTrue(scheduler.scheduled.isEmpty())
            // Simulate platform dispatching a cancelled Runnable after task reset.
            stale.run()
            afterSwitch.run()
            assertEquals(0, inspections)

            coordinator.scheduleInspection(30_000L, "DEFERRED_SAFE_TARGET_READ_ONLY_POLL", retry = false)
            scheduler.runNext()
            assertEquals(1, inspections)
        }

        fun gestureInFlightDefersReadOnlyPollWithoutInspectingOrChangingRetryBudget() {
            val scheduler = FakeScheduler()
            var gestureBusy = true
            var inspections = 0
            var freshPreparations = 0
            val coordinator = MomoSayHiListSnapshotCoordinator(
                recoveryPolicy = MomoSayHiListSnapshotRecoveryPolicy(sampleDelayMs = { it.first }),
                isNavigationRelevant = { true },
                isGestureBusy = { gestureBusy },
                beforeFreshInspection = { freshPreparations++ },
                inspectFreshSnapshot = { inspections++ },
                onLog = {},
                scheduleReadOnlyObservation = scheduler::schedule,
                currentGeneration = { 1L },
                currentLease = { null },
                elapsedRealtimeMs = { 1_000L }
            )
            coordinator.scheduleInspection(30_000L, "DEFERRED_SAFE_TARGET_READ_ONLY_POLL", retry = false)
            scheduler.runNext()
            assertEquals(0, inspections)
            assertEquals(0, freshPreparations)
            assertEquals(250L, scheduler.scheduled.single().delayMs)
            gestureBusy = false
            scheduler.runNext()
            assertEquals(1, inspections)
            assertEquals(1, freshPreparations)
            assertFalse(coordinator.isPending)
        }
    }

    @Test
    fun partialHandoffRetainsLogicalCursorAndDeferredBudgetAcrossReentry() = TraversalCheckpointFixture().partialHandoffRetainsLogicalCursorAndDeferredBudgetAcrossReentry()

    @Test
    fun missingOrAmbiguousAnchorReanchorsWithoutErasingWorkAndSurvivesAnotherHandoff() = TraversalCheckpointFixture().missingOrAmbiguousAnchorReanchorsWithoutErasingWorkAndSurvivesAnotherHandoff()

    private class TraversalCheckpointFixture {


        fun partialHandoffRetainsLogicalCursorAndDeferredBudgetAcrossReentry() {
            val repository = InMemoryRepository()
            val store = MomoSayHiTraversalCheckpointStore(repository)
            val state = MomoSayHiTraversalState(store)
            val keys = listOf("a".repeat(64), "b".repeat(64))
            state.markProcessedRow("done")
            state.deferRow("pending", "TEMPORARY", 1_000L)
            state.observeVerifiedViewport(keys)
            state.setDeferredReturnToTopActive(true)
            state.suspendTraversal(preserveTraversal = true)
            val restored = MomoSayHiTraversalState(store)
            assertTrue(restored.restore() != null)
            assertEquals(MomoSayHiTraversalState.ViewportResume.CONTINUE, restored.observeVerifiedViewport(keys))
            assertTrue(restored.isReverseTraversal)
            assertTrue(restored.isProcessedRow("done"))
            assertFalse(restored.isDeferredRetryDue("pending", 2_499L))
            assertTrue(restored.isDeferredRetryDue("pending", 2_500L))
        }

        fun missingOrAmbiguousAnchorReanchorsWithoutErasingWorkAndSurvivesAnotherHandoff() {
            val repository = InMemoryRepository()
            val store = MomoSayHiTraversalCheckpointStore(repository)
            val state = MomoSayHiTraversalState(store)
            val keys = listOf("a".repeat(64), "b".repeat(64))
            state.markProcessedRow("done")
            state.observeVerifiedViewport(keys)
            state.suspendTraversal(preserveTraversal = true)
            assertEquals(MomoSayHiTraversalState.ViewportResume.SCAN_CURRENT_THEN_REVISIT,
                state.observeVerifiedViewport(listOf("c".repeat(64), "c".repeat(64))))
            assertFalse(state.isReverseTraversal)
            assertTrue(state.reanchorToTopPending)
            assertFalse(state.completeTopReanchor())
            // Another normal handoff preserves the obligation, without an upfront reverse swipe.
            state.suspendTraversal(preserveTraversal = true)
            assertEquals(MomoSayHiTraversalState.ViewportResume.SCAN_CURRENT_THEN_REVISIT,
                state.observeVerifiedViewport(keys))
            assertFalse(state.isReverseTraversal)
            assertFalse(state.completeTopReanchor())
            assertTrue(state.beginPendingTopReanchorAtForwardBoundary())
            assertTrue(state.isReverseTraversal)
            state.suspendTraversal(preserveTraversal = true)
            val restored = MomoSayHiTraversalState(store)
            restored.restore()
            assertTrue(restored.reanchorToTopPending)
            assertEquals(MomoSayHiTraversalState.ViewportResume.REANCHOR_TO_TOP,
                restored.observeVerifiedViewport(keys))
            assertTrue(restored.completeTopReanchor())
            assertFalse(restored.isReverseTraversal)
            assertFalse(restored.completeTopReanchor())
            assertTrue(restored.isProcessedRow("done"))
        }
    }

    @Test
    fun windowOrGenerationChangeRestartsConfirmation() = VerifiedReturnFixture().windowOrGenerationChangeRestartsConfirmation()

    @Test
    fun structurallyVerifiedReturnDoesNotAuthorizeActionUntilFreshActivityAndReady() = VerifiedReturnFixture().structurallyVerifiedReturnDoesNotAuthorizeActionUntilFreshActivityAndReady()

    private class VerifiedReturnFixture {
        private val policy = MomoReturnStabilityConfirmationPolicy(
            requiredStableSamples = 2,
            minimumSampleSpacingMs = 500L
        )

        fun windowOrGenerationChangeRestartsConfirmation() {
            assertFalse(policy.observe("list:window-7:generation-12", 1_000L))
            assertFalse(policy.observe("list:window-8:generation-12", 1_750L))
            assertEquals(1, policy.stableSampleCount)

            assertFalse(policy.observe("list:window-8:generation-13", 2_500L))
            assertEquals(1, policy.stableSampleCount)
            assertTrue(policy.observe("list:window-8:generation-13", 3_250L))
        }

        fun structurallyVerifiedReturnDoesNotAuthorizeActionUntilFreshActivityAndReady() {
            val pkg = "com.immomo.momo"
            val listActivity = "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity"
            val unknownWindow = WindowRef(pkg, "", 24L, 3083)
            val restoredWindow = unknownWindow.copy(activityClass = listActivity)
            val listKey = requireNotNull(MomoWindowPageFingerprint.windowIdentity(
                unknownWindow, pkg, "RECEIVED_GREETINGS_LIST"
            ))
            assertEquals(listKey, MomoWindowPageFingerprint.windowIdentity(
                restoredWindow, pkg, "RECEIVED_GREETINGS_LIST"
            ))
            assertFalse(policy.observe(listKey, 1_000L))
            assertTrue(policy.observe(listKey, 1_500L))

            val readiness = TargetAppReadinessController(foregroundQuietPeriodMs = 0L)
            val evidence = TargetAppReadinessEvidence(
                targetPackage = pkg, foregroundPackage = pkg, activityClass = "",
                runMode = RunMode.AI_REPLY, windowId = 3083, pageGeneration = 24L,
                activeWindowAvailable = true, businessPageReady = true
            )
            assertFalse(readiness.evaluate(evidence, 1_500L).isReadyForWindow(unknownWindow, RunMode.AI_REPLY))
            val ready = readiness.evaluate(evidence.copy(activityClass = listActivity), 1_850L)
            assertTrue(ready.isReadyForWindow(restoredWindow, RunMode.AI_REPLY))
            assertFalse(ready.isReadyForWindow(unknownWindow, RunMode.AI_REPLY))
            assertFalse(ready.isReadyForWindow(restoredWindow.copy(generation = 25L), RunMode.AI_REPLY))
            assertFalse(ready.isReadyForWindow(restoredWindow.copy(windowId = 3097), RunMode.AI_REPLY))
            readiness.invalidate("stop", 2_000L)
            assertFalse(readiness.current().isReadyForWindow(restoredWindow, RunMode.AI_REPLY))
        }
    }

    // Shared ownership and recovery boundaries are tested in their primary behavior responsibility.
    @Test
    fun nonClickableBadgeAndStatusComponentsAreNeverAcceptedAsRowClickEvidence() = RowHitFixture().nonClickableBadgeAndStatusComponentsAreNeverAcceptedAsRowClickEvidence()

    @Test
    fun incompleteOrNonClickableEventSourceIsRejected() = RowHitFixture().incompleteOrNonClickableEventSourceIsRejected()

    private class RowHitFixture {
        private val safeArea = ScreenRect(180, 720, 620, 780)

        fun nonClickableBadgeAndStatusComponentsAreNeverAcceptedAsRowClickEvidence() {
            listOf(
                "userlist_item_layout_badgeContainer",
                "view_badge",
                "img_online_status_dot",
                "green_widget",
                "hilist_tv_red",
                "real_man_auth_icon"
            ).forEach { id ->
                val result = MomoSayHiRowClickHitPolicy.evaluate(
                    safeArea,
                    "com.immomo.momo:id/$id",
                    null,
                    ScreenRect(0, 700, 720, 810),
                    true
                )
                assertEquals(
                    "INDEPENDENT_ROW_CONTROL",
                    (result as MomoSayHiRowClickHitResult.Rejected).reason
                )
            }
        }

        fun incompleteOrNonClickableEventSourceIsRejected() {
            val missing = MomoSayHiRowClickHitPolicy.evaluate(safeArea, null, null, null, false)
            assertEquals("CLICK_SOURCE_UNAVAILABLE", (missing as MomoSayHiRowClickHitResult.Inconclusive).reason)
            assertEquals(ActionTargetEvidence.MISSING, missing.evidence)
            assertFalse(MomoSayHiRowClickHitPolicy.mayAccept(false, missing.evidence))
            val notClickable = MomoSayHiRowClickHitPolicy.evaluate(
                safeArea, "row", null, ScreenRect(0, 700, 720, 810), false
            )
            assertEquals("ROW_CLICK_SOURCE_NOT_CLICKABLE", (notClickable as MomoSayHiRowClickHitResult.Rejected).reason)
            assertEquals(ActionTargetEvidence.CONFLICT, notClickable.evidence)
            assertFalse(MomoSayHiRowClickHitPolicy.mayAccept(false, notClickable.evidence))
            assertFalse(MomoSayHiRowClickHitPolicy.mayAccept(true, ActionTargetEvidence.VERIFIED))
        }
    }
}

class MomoReceivedGreetingsEntryPositionMemoryTest {
    private val memory = MomoReceivedGreetingsEntryPositionMemory().apply { beginRun() }


    @Test
    fun privateTraversalHintSurvivesSearchResetAndSelectsEarlierRowsAfterFreshReturn() {
        val search = MomoReceivedGreetingsEntrySearchController()
        memory.observe(page("A", ENTRY, "B", "C"))
        memory.observe(page("B", "C", "D", "E"))
        memory.observe(page("B", "C", "D", "E").copy(pageKind = ChatPageKind.CHAT_DETAIL_CANDIDATE))
        // The existing cross-task handoff resets the navigation controller, not the run memory.
        search.reset()
        val fresh = memory.observe(page("B", "C", "D", "E", generation = 2L))
        assertEquals(MomoReceivedGreetingsEntryPosition.ABOVE, fresh)
        assertEquals(true, search.start(fresh))
        assertEquals(VerticalSwipeDirection.DOWN, search.direction())
    }

    @Test
    fun noEntryObservedBeforeHandoffStartsTowardTopAndInvalidatedHintRemainsAvailable() {
        val search = MomoReceivedGreetingsEntrySearchController()
        memory.observe(page("A", "B", "C", "D"))
        val unknown = memory.observe(page("C", "D", "E", "F"))
        assertEquals(true, search.start(unknown))
        assertEquals(VerticalSwipeDirection.DOWN, search.direction())
        memory.observe(page("A", ENTRY, "B", "C"))
        memory.observe(page("B", "C", "D", "E"))
        search.reset()
        val disjoint = memory.observe(page("W", "X", "Y", "Z"))
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN, disjoint)
        assertEquals(MomoReceivedGreetingsEntryPosition.ABOVE, memory.searchPosition())
        assertEquals(true, search.start(memory.searchPosition()))
        assertEquals(VerticalSwipeDirection.DOWN, search.direction())
    }

    @Test
    fun ascendingPastEntryRemembersBelowAndReappearanceReplacesHint() {
        assertEquals(MomoReceivedGreetingsEntryPosition.VISIBLE, memory.observe(page("A", "B", ENTRY, "C")))
        assertEquals(MomoReceivedGreetingsEntryPosition.BELOW, memory.observe(page("X", "Y", "A", "B")))
        assertEquals(MomoReceivedGreetingsEntryPosition.VISIBLE, memory.observe(page("A", "B", ENTRY, "C")))
    }


    @Test
    fun temporaryIncompleteSnapshotRequiresFreshRevalidation() {
        memory.observe(page("A", ENTRY, "B", "C"))
        memory.observe(page("B", "C", "D", "E"))
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN,
            memory.observe(page("B", "C", "D", "E").copy(chatListExtractionTruncated = true)))
        assertEquals(MomoReceivedGreetingsEntryPosition.ABOVE,
            memory.observe(page("B", "C", "D", "E")))
    }

    @Test
    fun weakStationarySubsetHoldsBaselineButCannotAuthorizeDirection() {
        memory.observe(page("A", ENTRY, "B", "C"))
        val known = page("B", "C", "D", "E")
        assertEquals(MomoReceivedGreetingsEntryPosition.ABOVE, memory.observe(known))
        // A clipped or omitted name leaves only one unchanged fully visible anchor.
        val weak = known.copy(chatListCandidates = known.chatListCandidates.take(1))
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN, memory.observe(weak))
        assertEquals(MomoReceivedGreetingsPositionReason.WEAK_STATIONARY_OVERLAP, memory.reason)
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN, memory.observe(weak))
        assertEquals(MomoReceivedGreetingsEntryPosition.ABOVE, memory.observe(known))
        assertEquals(MomoReceivedGreetingsPositionReason.CONTINUOUS_VIEWPORT, memory.reason)
    }

    @Test
    fun independentUnchangedCollectionRangeRevalidatesPartialAnchorSet() {
        memory.observe(page("A", ENTRY, "B", "C").copy(
            chatListCollectionRowCount = 20, chatListVisibleCollectionRows = listOf(0, 1, 2, 3)))
        val known = page("B", "C", "D", "E").copy(
            chatListCollectionRowCount = 20, chatListVisibleCollectionRows = listOf(2, 3, 4, 5))
        assertEquals(MomoReceivedGreetingsEntryPosition.ABOVE, memory.observe(known))
        val partial = known.copy(chatListCandidates = known.chatListCandidates.take(2))
        assertEquals(MomoReceivedGreetingsEntryPosition.ABOVE, memory.observe(partial))
        assertEquals(MomoReceivedGreetingsPositionReason.PARTIAL_ANCHOR_SET_REVALIDATED, memory.reason)
        assertEquals(MomoReceivedGreetingsEntryPosition.ABOVE, memory.observe(known))
    }

    @Test
    fun contradictoryCompleteObservationRetiresHeldBaseline() {
        memory.observe(page("A", ENTRY, "B", "C"))
        val known = page("B", "C", "D", "E")
        memory.observe(known)
        memory.observe(known.copy(chatListCandidates = known.chatListCandidates.take(1)))
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN, memory.observe(page("W", "X", "Y", "Z")))
        assertEquals(MomoReceivedGreetingsPositionReason.DISJOINT_ANCHORS, memory.reason)
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN, memory.observe(known))
        assertEquals(MomoReceivedGreetingsPositionReason.NO_CONFIRMED_BASELINE, memory.reason)
    }

    @Test
    fun partialAnchorSetCannotEstablishCrossingOrBridgeDifferentWindow() {
        val visible = page("A", ENTRY, "B", "C")
        memory.observe(visible)
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN,
            memory.observe(visible.copy(chatListCandidates = visible.chatListCandidates.filter { it.nameText != ENTRY })))
        assertEquals(MomoReceivedGreetingsPositionReason.ENTRY_CROSSING_UNPROVEN, memory.reason)

        memory.observe(visible)
        val known = page("B", "C", "D", "E")
        memory.observe(known)
        val differentWindow = page("B", "C", "D", "E", generation = 2L)
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN,
            memory.observe(differentWindow.copy(chatListCandidates = differentWindow.chatListCandidates.take(1))))
        assertEquals(MomoReceivedGreetingsPositionReason.MOVEMENT_UNPROVEN, memory.reason)
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN, memory.observe(known))
    }

    @Test
    fun contradictoryOrderAndDuplicateLabelsRetireMemory() {
        memory.observe(page("A", ENTRY, "B", "C"))
        memory.observe(page("B", "C", "D", "E"))
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN,
            memory.observe(page("C", "B", "D", "E")))
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN,
            memory.observe(page(ENTRY, ENTRY, "B", "C")))
    }

    @Test
    fun singleAnchorNeedsCollectionMovementAndMatchingWindow() {
        memory.observe(page("A", "B", ENTRY, "C").copy(
            chatListCollectionRowCount = 20, chatListVisibleCollectionRows = listOf(0, 1, 2, 3)))
        val moved = page("C", "D", "E", "F").copy(
            chatListCollectionRowCount = 20, chatListVisibleCollectionRows = listOf(3, 4, 5, 6))
        assertEquals(MomoReceivedGreetingsEntryPosition.ABOVE, memory.observe(moved))
        memory.beginRun()
        memory.observe(page("A", "B", ENTRY, "C"))
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN, memory.observe(page("C", "D", "E", "F")))
    }

    @Test
    fun runLifecycleClearsAndInactiveReadsCannotRepopulate() {
        memory.observe(page("A", ENTRY, "B", "C"))
        memory.endRun()
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN, memory.observe(page("A", ENTRY, "B", "C")))
        memory.beginRun()
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN, memory.observe(page("B", "C", "D", "E")))
    }

    @Test
    fun reversingWithoutCrossingKeepsKnownSide() {
        memory.observe(page("A", ENTRY, "B", "C"))
        memory.observe(page("B", "C", "D", "E"))
        memory.observe(page("D", "E", "F", "G"))
        assertEquals(MomoReceivedGreetingsEntryPosition.ABOVE,
            memory.observe(page("B", "C", "D", "E")))
    }

    @Test
    fun duplicateTitleCannotCorroborateCrossing() {
        memory.observe(page(ENTRY, "B", "B", "C"))
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN,
            memory.observe(page("B", "C", "D", "E")))
    }

    @Test
    fun changedCollectionSizeInvalidatesAbsentEntryHint() {
        memory.observe(page("A", ENTRY, "B", "C").copy(chatListCollectionRowCount = 20))
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN,
            memory.observe(page("B", "C", "D", "E").copy(chatListCollectionRowCount = 21)))
    }

    @Test
    fun l09KnownAboveHandoffRejectsThenRecoversSameSweepAndRevalidatesNextSlice() {
        val search = MomoReceivedGreetingsEntrySearchController()
        memory.observe(page("A", ENTRY, "B", "C"))
        memory.observe(page("B", "C", "D", "E"))
        memory.observe(page("B", "C", "D", "E").copy(pageKind = ChatPageKind.CHAT_DETAIL_CANDIDATE))
        search.reset()
        val fresh = memory.observe(page("B", "C", "D", "E", generation = 2L))
        assertTrue(search.start(fresh))
        assertEquals(VerticalSwipeDirection.DOWN, search.direction())
        val generation = search.captureSearchGeneration()
        assertTrue(search.tryBeginGesture(generation, "first"))
        assertTrue(search.finishGesture("first", null, 0L))
        assertFalse(search.tryBeginGesture(generation, "immediate"))
        assertFalse(search.mayDispatch("ready", 500L))
        assertFalse(search.mayDispatch(null, 1000L))
        assertFalse(search.mayDispatch("ready", 1500L))
        assertTrue(search.mayDispatch("ready", 2000L))
        assertTrue(search.tryBeginGesture(generation, "retry"))
        assertTrue(search.finishGesture("retry", "lower", 2500L))
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
            search.observeAfterGesture("upper", false, 3000L))
        val visible = memory.observe(page("A", ENTRY, "B", "C", generation = 2L))
        assertEquals(MomoReceivedGreetingsEntryPosition.VISIBLE, visible)
        assertFalse(search.start(visible))
        assertFalse(search.tryBeginGesture(generation, "past-entry"))

        // Dedicated greetings pages do not erase the ordinary-inbox observation.
        memory.observe(page("A", ENTRY, "B", "C").copy(pageKind = ChatPageKind.NON_CHAT))
        search.reset()
        assertEquals(MomoReceivedGreetingsEntryPosition.ABOVE,
            memory.observe(page("B", "C", "D", "E", generation = 3L)))
        assertTrue(search.start(memory.position))
        assertEquals(VerticalSwipeDirection.DOWN, search.direction())
        assertEquals(0, search.retryAttempt())
    }

    @Test
    fun l09UnknownHandoffSweepsToPhysicalTopThenBottomWithoutUsingPrivateReadBoundary() {
        val search = MomoReceivedGreetingsEntrySearchController()
        val middle = physicalPage(4, 12, true, true, "A", "B", "C", "D")
        assertTrue(search.start(memory.observe(middle)))
        assertEquals(VerticalSwipeDirection.DOWN, search.direction())
        fun observe(page: ChatPageSnapshot, key: String, time: Long) =
            search.observeAfterGesture(key, ReceivedGreetingsEntryBoundaryPolicy.greetingSearchBoundaryEvidence(
                page, toTop = search.direction() == VerticalSwipeDirection.DOWN
            ), time)
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
            observe(middle, "middle", 500L))
        val top = physicalPage(0, 12, true, false, "E", "F", "G", "H")
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.WAIT_FOR_OBSERVATION,
            observe(top, "top", 1000L))
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.REVERSED,
            observe(top, "top", 1500L))
        assertEquals(VerticalSwipeDirection.UP, search.direction())
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
            observe(middle, "middle", 2000L))
        val bottom = physicalPage(8, 12, false, true, "I", "J", "K", "L")
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.WAIT_FOR_OBSERVATION,
            observe(bottom, "bottom", 2500L))
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.COMPLETE,
            observe(bottom, "bottom", 3000L))
        assertTrue(search.isComplete())
    }

    @Test
    fun reorderedReturnRetainsLastSideWithoutClaimingCurrentPosition() {
        memory.observe(page("A", ENTRY, "B", "C"))
        assertEquals(MomoReceivedGreetingsEntryPosition.ABOVE, memory.observe(page("B", "C", "D", "E")))
        memory.observe(page("B", "C", "D", "E").copy(pageKind = ChatPageKind.CHAT_DETAIL_CANDIDATE))
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN,
            memory.observe(page("B", "D", "E", "F", generation = 2L)))
        assertEquals(MomoReceivedGreetingsPositionReason.MOVEMENT_UNPROVEN, memory.reason)
        assertEquals(MomoReceivedGreetingsEntryPosition.ABOVE, memory.searchPosition())
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN, memory.observe(page("W", "X", "Y", "Z")))
        assertEquals(MomoReceivedGreetingsEntryPosition.ABOVE, memory.searchPosition())
        val search = MomoReceivedGreetingsEntrySearchController()
        assertTrue(search.start(memory.searchPosition()))
        assertEquals(VerticalSwipeDirection.DOWN, search.direction())
        assertEquals(MomoReceivedGreetingsEntryPosition.VISIBLE, memory.observe(page("A", "B", ENTRY, "C")))
        assertEquals(MomoReceivedGreetingsEntryPosition.VISIBLE, memory.searchPosition())
        assertFalse(search.start(memory.searchPosition()))
        assertEquals(MomoReceivedGreetingsEntryPosition.BELOW, memory.observe(page("X", "Y", "A", "B")))
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN, memory.observe(page("W", "X", "Y", "Z")))
        assertEquals(MomoReceivedGreetingsEntryPosition.BELOW, memory.searchPosition())
        assertTrue(search.start(memory.searchPosition()))
        assertEquals(VerticalSwipeDirection.UP, search.direction())
        memory.endRun()
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN, memory.searchPosition())
    }

    @Test
    fun incompleteAmbiguousAndForeignSurfaceNeverPromoteStaleSideToCurrentPosition() {
        memory.observe(page("A", "B", ENTRY, "C"))
        memory.observe(page("X", "Y", "A", "B"))
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN,
            memory.observe(page("X", "Y", "A", "B").copy(chatListExtractionTruncated = true)))
        assertEquals(MomoReceivedGreetingsEntryPosition.BELOW, memory.searchPosition())
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN, memory.observe(page(ENTRY, ENTRY, "A", "B")))
        assertEquals(MomoReceivedGreetingsEntryPosition.BELOW, memory.searchPosition())
        memory.observe(page("W", "X", "Y", "Z").copy(activityClass = "OtherList"))
        assertEquals(MomoReceivedGreetingsEntryPosition.UNKNOWN, memory.searchPosition())
    }

    private fun physicalPage(
        first: Int, count: Int, forward: Boolean, backward: Boolean, vararg names: String
    ): ChatPageSnapshot = page(*names).copy(
        chatListCollectionRowCount = count,
        chatListVisibleCollectionRows = (first until first + names.size).toList(),
        chatListCanScrollForward = forward,
        chatListCanScrollBackward = backward
    )

    private fun page(vararg names: String, generation: Long = 1L): ChatPageSnapshot {
        val window = WindowRef("com.immomo.momo", "MaintabActivity", generation, 1)
        return ChatPageSnapshot(
            packageName = "com.immomo.momo",
            activityClass = "MaintabActivity",
            pageKind = ChatPageKind.CHAT_LIST,
            scannedNodeCount = names.size,
            editableInputCount = 0,
            messageListCount = 0,
            sendActionCount = 0,
            messageRelatedViewIdCount = 0,
            hasChatTab = true,
            messageListTarget = null,
            inputFieldTarget = null,
            chatListViewport = ScreenRect(0, 0, 720, 600),
            chatListCandidates = names.mapIndexed { index, name -> row(index, name, window) },
            windowGeneration = generation
        )
    }

    private fun row(index: Int, name: String, window: WindowRef): ChatListCandidateSnapshot {
        val top = index * 150
        val rowBounds = ScreenRect(0, top, 720, top + 140)
        return ChatListCandidateSnapshot(
            rowIndex = index,
            rowTarget = NodeTarget(window, NodePath(listOf(0, index))),
            rowBounds = rowBounds,
            rowVisibleToUser = true,
            intersectsViewport = true,
            fullyInsideViewport = true,
            rowBoundsValid = true,
            avatarBounds = null,
            avatarPath = null,
            nameText = name,
            nameSource = ChatNodeTextSource.NODE_TEXT,
            nameNodePath = NodePath(listOf(0, index, 1)),
            nameBounds = ScreenRect(150, top + 10, 380, top + 40),
            nameNodeVisibleToUser = true,
            nameBoundsIntersectViewport = true,
            nameBoundsFullyInsideViewport = true,
            nameBoundsValid = true,
            previewText = "Preview",
            previewSource = ChatNodeTextSource.NODE_TEXT,
            previewNodePath = NodePath(listOf(0, index, 2)),
            previewBounds = ScreenRect(150, top + 50, 600, top + 90),
            previewNodeVisibleToUser = true,
            previewBoundsIntersectViewport = true,
            previewBoundsFullyInsideViewport = true,
            previewBoundsValid = true,
            timestampText = null,
            timestampSource = ChatNodeTextSource.NODE_TEXT,
            timestampNodePath = null,
            timestampBounds = null,
            timestampNodeVisibleToUser = false,
            selectionClass = if (name == ENTRY) "SYSTEM_ENTRY" else "PRIVATE_CHAT",
            unreadStatus = ChatUnreadStatus.READ
        )
    }

    private companion object {
        const val ENTRY = "收到的招呼"
    }
}

class MomoReceivedGreetingsEntrySearchControllerTest {
    private var nextRequest = 0
    private var clockMs = 0L

    private fun observe(
        controller: MomoReceivedGreetingsEntrySearchController,
        fingerprint: String,
        edge: Boolean? = false
    ): MomoReceivedGreetingsEntrySearchController.Observation {
        clockMs += 500L
        return controller.observeAfterGesture(fingerprint, edge, clockMs)
    }

    private fun confirmEdge(
        controller: MomoReceivedGreetingsEntrySearchController,
        fingerprint: String,
        expected: MomoReceivedGreetingsEntrySearchController.Observation
    ) {
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.WAIT_FOR_OBSERVATION,
            observe(controller, fingerprint, true))
        assertEquals(expected, observe(controller, fingerprint, true))
    }

    private fun readmit(controller: MomoReceivedGreetingsEntrySearchController, key: String = "ready") {
        clockMs += com.freedom.features.recovery.RecoveryScheduler.longWaitDelayMs
        assertFalse(controller.mayDispatch(key, clockMs))
        clockMs += 500L
        assertTrue(controller.mayDispatch(key, clockMs))
    }

    private fun beginGesture(controller: MomoReceivedGreetingsEntrySearchController): String {
        val id = "request-${++nextRequest}"
        assertTrue(controller.tryBeginGesture(controller.captureSearchGeneration(), id))
        return id
    }

    private fun completeGesture(controller: MomoReceivedGreetingsEntrySearchController, baseline: String) {
        assertTrue(controller.finishGesture(beginGesture(controller), baseline, clockMs))
    }


    @Test
    fun knownAboveStartsTowardEarlierRowsAndReversesTowardLaterRowsOnlyAtEdge() {
        val controller = MomoReceivedGreetingsEntrySearchController()
        assertTrue(controller.start(MomoReceivedGreetingsEntryPosition.ABOVE))
        assertEquals(VerticalSwipeDirection.DOWN, controller.direction())
        completeGesture(controller, "middle")
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
            observe(controller, "earlier"))
        assertEquals(VerticalSwipeDirection.DOWN, controller.direction())
        confirmEdge(controller, "top", MomoReceivedGreetingsEntrySearchController.Observation.REVERSED)
        assertEquals(VerticalSwipeDirection.UP, controller.direction())
        completeGesture(controller, "top")
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
            observe(controller, "bottom"))
        confirmEdge(controller, "bottom", MomoReceivedGreetingsEntrySearchController.Observation.COMPLETE)
    }

    @Test
    fun knownBelowAndUnknownUseExpectedInitialDirectionAndReverseAtEdge() {
        for (position in listOf(MomoReceivedGreetingsEntryPosition.BELOW, MomoReceivedGreetingsEntryPosition.UNKNOWN)) {
            val controller = MomoReceivedGreetingsEntrySearchController()
            assertTrue(controller.start(position))
            val first = if (position == MomoReceivedGreetingsEntryPosition.BELOW) VerticalSwipeDirection.UP else VerticalSwipeDirection.DOWN
            assertEquals(first, controller.direction())
            confirmEdge(controller, "edge", MomoReceivedGreetingsEntrySearchController.Observation.REVERSED)
            assertEquals(if (first == VerticalSwipeDirection.UP) VerticalSwipeDirection.DOWN else VerticalSwipeDirection.UP, controller.direction())
            assertTrue(controller.isActive())
            assertFalse(controller.isComplete())
        }
    }

    @Test
    fun visiblePositionCannotAuthorizeSearchOrLeaveOldSweepActive() {
        val controller = MomoReceivedGreetingsEntrySearchController()
        controller.start(MomoReceivedGreetingsEntryPosition.ABOVE)
        val oldGeneration = controller.captureSearchGeneration()
        val request = beginGesture(controller)
        assertFalse(controller.start(MomoReceivedGreetingsEntryPosition.VISIBLE))
        assertFalse(controller.isActive())
        assertFalse(controller.isComplete())
        assertTrue(controller.isGestureInFlight())
        assertFalse(controller.tryBeginGesture(oldGeneration, "stale"))
        assertFalse(controller.finishGesture(request, "old", clockMs))
        assertFalse(controller.isGestureInFlight())
    }


    @Test
    fun newSweepUsesLatestHintRatherThanPreviousDirectionOrEdgeEvidence() {
        val controller = MomoReceivedGreetingsEntrySearchController()
        controller.start(MomoReceivedGreetingsEntryPosition.ABOVE)
        completeGesture(controller, "old")
        observe(controller, "old")
        controller.reset()
        controller.start(MomoReceivedGreetingsEntryPosition.UNKNOWN)
        assertEquals(VerticalSwipeDirection.DOWN, controller.direction())
        completeGesture(controller, "new")
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
            observe(controller, "new"))
        assertEquals(VerticalSwipeDirection.DOWN, controller.direction())
    }

    @Test
    fun viewportMovementResetsBoundaryCounter() {
        val controller = MomoReceivedGreetingsEntrySearchController()
        controller.start()

        completeGesture(controller, "viewport-a")
        assertEquals(
            MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
            observe(controller, "viewport-a")
        )
        completeGesture(controller, "viewport-a")
        assertEquals(
            MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
            observe(controller, "viewport-b")
        )
        completeGesture(controller, "viewport-b")
        assertEquals(
            MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
            observe(controller, "viewport-b")
        )
        assertEquals(VerticalSwipeDirection.DOWN, controller.direction())
    }

    @Test
    fun completesOnlyAfterBothDirectionsReachIndependentlyConfirmedEdges() {
        val controller = MomoReceivedGreetingsEntrySearchController()
        controller.start()
        confirmEdge(controller, "start", MomoReceivedGreetingsEntrySearchController.Observation.REVERSED)
        assertEquals(VerticalSwipeDirection.UP, controller.direction())
        completeGesture(controller, "start")
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE, observe(controller, "end"))
        confirmEdge(controller, "end", MomoReceivedGreetingsEntrySearchController.Observation.COMPLETE)
        assertTrue(controller.isComplete())
        assertFalse(controller.isActive())
    }

    @Test
    fun cancelledGestureDoesNotCountAsAListBoundary() {
        val controller = MomoReceivedGreetingsEntrySearchController()
        controller.start()
        assertTrue(controller.finishGesture(beginGesture(controller), null, clockMs))
        assertEquals(
            MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
            observe(controller, "same")
        )
        assertEquals(VerticalSwipeDirection.DOWN, controller.direction())
    }

    @Test
    fun twoCompletedStationarySwipesWithUnknownOrContradictoryEdgeEnterObservationHold() {
        for (edge in listOf(null, false)) {
            val controller = MomoReceivedGreetingsEntrySearchController()
            controller.start()
            completeGesture(controller, "same")
            assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
                observe(controller, "same", edge))
            completeGesture(controller, "same")
            assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.WAIT_FOR_OBSERVATION,
                observe(controller, "same", edge))
            assertEquals(1, controller.retryAttempt())
            assertEquals(VerticalSwipeDirection.DOWN, controller.direction())
            assertFalse(controller.isComplete())
            assertFalse(controller.tryBeginGesture(controller.captureSearchGeneration(), "blocked"))
        }
    }

    @Test
    fun edgeRequiresSpacedMatchingFreshProofAndNoInFlightGesture() {
        val controller = MomoReceivedGreetingsEntrySearchController()
        controller.start()
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.WAIT_FOR_OBSERVATION,
            observe(controller, "edge-a", true))
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.WAIT_FOR_OBSERVATION,
            observe(controller, "edge-b", true))
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
            observe(controller, "edge-b", false))
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.WAIT_FOR_OBSERVATION,
            observe(controller, "edge-b", true))
        controller.invalidateObservation()
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.WAIT_FOR_OBSERVATION,
            observe(controller, "edge-b", true))
        val request = beginGesture(controller)
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.WAIT_FOR_OBSERVATION,
            observe(controller, "edge-b", true))
        assertTrue(controller.finishGesture(request, null, clockMs))
        confirmEdge(controller, "edge-b", MomoReceivedGreetingsEntrySearchController.Observation.REVERSED)
    }

    @Test
    fun rejectionRequiresDeadlineAndTwoMatchingReadyObservationsThenAllowsOnlyOneProbe() {
        val controller = MomoReceivedGreetingsEntrySearchController()
        controller.start(MomoReceivedGreetingsEntryPosition.ABOVE)
        assertTrue(controller.finishGesture(beginGesture(controller), null, 0L))
        assertFalse(controller.mayDispatch("ready", 499L))
        assertFalse(controller.mayDispatch("ready", 500L))
        assertFalse(controller.mayDispatch(null, 1000L))
        assertFalse(controller.mayDispatch("ready", 1500L))
        assertFalse(controller.mayDispatch("changed", 2000L))
        assertTrue(controller.mayDispatch("changed", 2500L))
        val retry = beginGesture(controller)
        assertFalse(controller.tryBeginGesture(controller.captureSearchGeneration(), "overlap"))
        assertTrue(controller.finishGesture(retry, null, 2500L))
        assertEquals(2, controller.retryAttempt())
        assertFalse(controller.mayDispatch("changed", 3499L))
        assertFalse(controller.mayDispatch("changed", 3500L))
        assertTrue(controller.mayDispatch("changed", 4000L))
        val probe = beginGesture(controller)
        assertTrue(controller.finishGesture(probe, "before", 4500L))
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
            controller.observeAfterGesture("after", false, 5000L))
        assertEquals(0, controller.retryAttempt())
        assertEquals(VerticalSwipeDirection.DOWN, controller.direction())
        assertTrue(controller.mayDispatch("new-ready", 5000L))
    }

    @Test
    fun invalidObservationRetiresRetrySamplesButPreservesDirectionAndBackoff() {
        val controller = MomoReceivedGreetingsEntrySearchController()
        controller.start(MomoReceivedGreetingsEntryPosition.ABOVE)
        assertTrue(controller.finishGesture(beginGesture(controller), null, 0L))
        assertFalse(controller.mayDispatch("ready", 500L))
        controller.invalidateObservation()
        assertFalse(controller.mayDispatch("ready", 1000L))
        assertTrue(controller.mayDispatch("ready", 1500L))
        assertEquals(VerticalSwipeDirection.DOWN, controller.direction())
        assertEquals(1, controller.retryAttempt())
        controller.reset()
        controller.start()
        assertEquals(0, controller.retryAttempt())
        assertEquals(VerticalSwipeDirection.DOWN, controller.direction())
    }

    @Test
    fun intermediateViewportMissesKeepSearchingEarlierRowsBeforeBoundaryConfirmation() {
        val controller = MomoReceivedGreetingsEntrySearchController()
        controller.start()

        assertEquals(VerticalSwipeDirection.DOWN, controller.direction())
        completeGesture(controller, "lower-viewport")
        assertEquals(
            MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
            observe(controller, "middle-viewport")
        )
        assertEquals(VerticalSwipeDirection.DOWN, controller.direction())

        completeGesture(controller, "middle-viewport")
        assertEquals(
            MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
            observe(controller, "top-viewport")
        )
        assertEquals(VerticalSwipeDirection.DOWN, controller.direction())
        assertTrue(controller.isActive())
    }

    @Test
    fun resetRetiresSearchEvidenceButKeepsAcceptedGestureBusyUntilItsOwnTerminalResult() {
        val controller = MomoReceivedGreetingsEntrySearchController()
        controller.start()
        val oldGeneration = controller.captureSearchGeneration()
        val oldRequest = beginGesture(controller)

        controller.reset()
        assertFalse(controller.isActive())
        assertFalse(controller.isComplete())
        assertTrue(controller.isGestureInFlight())
        controller.start()
        assertFalse(controller.tryBeginGesture(oldGeneration, "stale-preparation"))
        assertFalse(controller.tryBeginGesture(controller.captureSearchGeneration(), "overlap"))
        assertFalse(controller.finishGesture(oldRequest, "old-viewport", clockMs))
        assertFalse(controller.isGestureInFlight())
        assertTrue(controller.isActive())

        val newRequest = beginGesture(controller)
        assertFalse(controller.finishGesture(oldRequest, "new-viewport", clockMs))
        assertFalse(controller.finishGesture(oldRequest, null, clockMs))
        assertTrue(controller.isGestureInFlight())
        assertTrue(controller.finishGesture(newRequest, "new-viewport", clockMs))
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
            observe(controller, "new-viewport"))
        assertEquals(VerticalSwipeDirection.DOWN, controller.direction())
        assertFalse(controller.isGestureInFlight())
    }

    @Test
    fun runResetAndDuplicateTerminalCannotReleaseNewRequest() {
        val controller = MomoReceivedGreetingsEntrySearchController()
        controller.start()
        val oldRequest = beginGesture(controller)
        controller.resetForRun()
        assertFalse(controller.isGestureInFlight())
        assertFalse(controller.isActive())
        assertFalse(controller.isComplete())

        controller.start()
        val newRequest = beginGesture(controller)
        assertFalse(controller.finishGesture(oldRequest, "same", clockMs))
        assertTrue(controller.isGestureInFlight())
        assertTrue(controller.finishGesture(newRequest, "same", clockMs))
        assertFalse(controller.finishGesture(newRequest, "same", clockMs))
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
            observe(controller, "same"))
        assertEquals(VerticalSwipeDirection.DOWN, controller.direction())
    }

    @Test
    fun completedSearchResetAllowsFreshSearchWithoutStaleBoundaryEvidence() {
        val controller = MomoReceivedGreetingsEntrySearchController()
        controller.start()
        confirmEdge(controller, "same", MomoReceivedGreetingsEntrySearchController.Observation.REVERSED)
        confirmEdge(controller, "same", MomoReceivedGreetingsEntrySearchController.Observation.COMPLETE)
        assertTrue(controller.isComplete())
        assertFalse(controller.isActive())
        controller.reset()
        assertFalse(controller.isComplete())
        assertFalse(controller.isActive())
        controller.start()
        assertTrue(controller.isActive())
        assertEquals(VerticalSwipeDirection.DOWN, controller.direction())
        assertEquals(MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE,
            observe(controller, "same"))
    }
}

class MomoReceivedGreetingsEntryTapPolicyTest {
    private val inspector = MomoNavigationEvidenceInspector(
            entryLabelTokens = MomoReceivedGreetingsNavigationEvidencePolicy.entryLabelTokens,
            relatedLabelTokens = MomoReceivedGreetingsNavigationEvidencePolicy.relatedLabelTokens,
            toggleLabelTokens = MomoInterceptionRecoveryPolicy.navigationToggleLabelTokens
        )

    @Test
    fun fullWidthClickableRowSamplesInsideTheLabelInsteadOfTheRow() {
        val tree = tree(
            node(
                path = listOf(0), className = "android.widget.RelativeLayout",
                viewId = "com.immomo.momo:id/item_layout", bounds = rect(0, 990, 720, 1120),
                clickable = true
            ),
            node(
                path = listOf(0, 0), className = "android.widget.TextView",
                viewId = "com.immomo.momo:id/chatlist_item_tv_name", bounds = rect(157, 1010, 327, 1050),
                text = "收到的招呼"
            )
        )
        val evidence = inspector.inspect(tree, screenWidth = 720, screenHeight = 1600)

        val result = MomoReceivedGreetingsEntryTapPolicy.evaluate(
            tree = tree,
            evidence = evidence,
            screenWidth = 720,
            screenHeight = 1600
        )

        assertTrue(result is MomoReceivedGreetingsEntryTapDecision.Ready)
        result as MomoReceivedGreetingsEntryTapDecision.Ready
        assertEquals(listOf(0, 0), result.labelPath)
        assertEquals(listOf(0), result.clickableAncestorPath)
        assertEquals(rect(157, 1010, 327, 1050), result.tapBounds)
        assertEquals(rect(0, 990, 720, 1120), result.clickableAncestorBounds)
    }


    @Test
    fun stableFreshSnapshotsAllowTapOnlyAtTheLatestValidatedLabelBounds() {
        val firstTree = entryTree(labelBounds = rect(157, 863, 327, 903), rowBounds = rect(0, 840, 720, 970))
        val latestTree = entryTree(labelBounds = rect(157, 863, 327, 903), rowBounds = rect(0, 840, 720, 970))
        val first = MomoReceivedGreetingsEntryTapPolicy.evaluate(
            firstTree, inspector.inspect(firstTree, 720, 1600), 720, 1600
        ) as MomoReceivedGreetingsEntryTapDecision.Ready
        val latest = MomoReceivedGreetingsEntryTapPolicy.evaluate(
            latestTree, inspector.inspect(latestTree, 720, 1600), 720, 1600
        ) as MomoReceivedGreetingsEntryTapDecision.Ready

        assertTrue(MomoReceivedGreetingsEntryTapPolicy.hasStableTargetPosition(
            firstTree, first, latestTree, latest
        ))
        assertEquals(latestTree.nodes[1].bounds, latest.tapBounds)
    }


    @Test
    fun entryIsRejectedWhenClickableRowContainsForbiddenAction() {
        val tree = tree(
            node(
                path = listOf(0), className = "android.widget.RelativeLayout",
                viewId = "entry_row", bounds = rect(0, 990, 720, 1120), clickable = true
            ),
            node(
                path = listOf(0, 0), className = "android.widget.TextView",
                viewId = "entry_label", bounds = rect(157, 1010, 327, 1050), text = "收到的招呼"
            ),
            node(
                path = listOf(0, 1), className = "android.widget.TextView",
                viewId = "row_action", bounds = rect(580, 1010, 700, 1050), text = "拒绝"
            )
        )
        val evidence = inspector.inspect(tree, screenWidth = 720, screenHeight = 1600)

        val result = MomoReceivedGreetingsEntryTapPolicy.evaluate(
            tree = tree,
            evidence = evidence,
            screenWidth = 720,
            screenHeight = 1600
        )

        assertTrue(result is MomoReceivedGreetingsEntryTapDecision.Rejected)
        result as MomoReceivedGreetingsEntryTapDecision.Rejected
        assertEquals("CLICKABLE_ANCESTOR_CONTAINS_FORBIDDEN_ACTION", result.reason)
    }

    @Test
    fun entryIsRejectedWhenSafeInwardTapRegionCannotProduceAUsableStroke() {
        val tree = tree(
            node(
                path = listOf(0), className = "android.widget.RelativeLayout",
                viewId = "entry_row", bounds = rect(0, 100, 720, 180), clickable = true
            ),
            node(
                path = listOf(0, 0), className = "android.widget.TextView",
                viewId = "entry_label", bounds = rect(100, 120, 101, 121), text = "收到的招呼"
            )
        )
        val evidence = inspector.inspect(tree, screenWidth = 720, screenHeight = 1600)

        val result = MomoReceivedGreetingsEntryTapPolicy.evaluate(
            tree = tree,
            evidence = evidence,
            screenWidth = 720,
            screenHeight = 1600
        )

        assertTrue(result is MomoReceivedGreetingsEntryTapDecision.Rejected)
        result as MomoReceivedGreetingsEntryTapDecision.Rejected
        assertEquals("LABEL_HAS_NO_SAFE_INNER_TAP_REGION", result.reason)
    }


    private fun entryTree(labelBounds: ScreenRect, rowBounds: ScreenRect) = tree(
        node(
            path = listOf(0), className = "android.widget.RelativeLayout",
            viewId = "com.immomo.momo:id/item_layout", bounds = rowBounds, clickable = true
        ),
        node(
            path = listOf(0, 0), className = "android.widget.TextView",
            viewId = "com.immomo.momo:id/chatlist_item_tv_name", bounds = labelBounds,
            text = "收到的招呼"
        )
    )

    private fun tree(vararg nodes: AccessibilityNodeSnapshot) = AccessibilityTreeSnapshot(
        window = WindowRef("com.immomo.momo", "com.immomo.momo.maintab.MaintabActivity", 1L),
        nodes = nodes.toList(),
        visitedNodeCount = nodes.size,
        truncated = false
    )

    private fun node(
        path: List<Int>,
        className: String,
        viewId: String,
        bounds: ScreenRect,
        text: String? = null,
        clickable: Boolean = false
    ) = AccessibilityNodeSnapshot(
        path = NodePath(path),
        className = className,
        viewId = viewId,
        text = text,
        contentDescription = null,
        bounds = bounds,
        visible = true,
        enabled = true,
        checkable = false,
        checked = false,
        clickable = clickable,
        longClickable = false,
        scrollable = false,
        editable = false,
        selected = false,
        focused = false,
        childCount = 0
    )

    private fun rect(left: Int, top: Int, right: Int, bottom: Int) =
        ScreenRect(left, top, right, bottom)
}

class MomoSayHiAccessibilityInspectorTest {
    private fun node(
        path: List<Int>, id: String = "", text: String? = null,
        visible: Boolean = true, children: Int = 0, scrollable: Boolean = false,
        className: String = if (id.substringAfterLast('/').substringAfterLast(':') == "listview") {
            "androidx.recyclerview.widget.RecyclerView"
        } else "android.widget.TextView",
        clickable: Boolean = false
    ) = AccessibilityNodeSnapshot(
        path = NodePath(path), className = className, viewId = id,
        text = text, contentDescription = null,
        bounds = ScreenRect(0, 0, 100, 40), visible = visible, enabled = true,
        checkable = false, checked = false, clickable = clickable, longClickable = false,
        scrollable = scrollable, editable = false, selected = false, focused = false,
        childCount = children,
        packageName = MomoAppDescriptor.PACKAGE_NAME
    )

    /** Adds the observed fixed toolbar/content shell around an existing captured list fixture. */
    private fun withReceivedListShell(tree: AccessibilityTreeSnapshot): AccessibilityTreeSnapshot {
        val root = tree.nodes.firstOrNull { it.path.childIndices.isEmpty() } ?: node(emptyList(), className = "android.widget.FrameLayout")
        val shifted = tree.nodes.filter { it.path.childIndices.isNotEmpty() }.map { existing ->
            val oldPath = existing.path.childIndices
            val newPath = if (oldPath.firstOrNull() == 0) {
                listOf(1, 0) + oldPath.drop(1)
            } else {
                listOf(2) + oldPath.drop(1)
            }
            if (existing.viewId.substringAfterLast('/').substringAfterLast(':') == "listview") {
                existing.copy(
                    path = NodePath(newPath),
                    className = "androidx.recyclerview.widget.RecyclerView",
                    scrollable = true,
                    enabled = true,
                    bounds = ScreenRect(0, 180, 720, 1580),
                    visible = true,
                    childCount = existing.childCount + 1
                )
            } else existing.copy(path = NodePath(newPath))
        }
        // The captured list layout has a stable “全部招呼” section heading. Include it in every
        // list fixture so row-extraction tests don't accidentally model a structurally incomplete
        // page just because their focus is a specific row field.
        val shiftedList = shifted.singleOrNull {
            it.viewId.substringAfterLast('/').substringAfterLast(':') == "listview"
        }
        val listTitle = shiftedList?.let { list ->
            val listPath = list.path.childIndices
            val nextChild = (shifted.asSequence()
                .map { it.path.childIndices }
                .filter { it.size > listPath.size && it.take(listPath.size) == listPath }
                .map { it[listPath.size] }
                .maxOrNull() ?: -1) + 1
            node(listPath + nextChild, "com.immomo.momo:id/title", "全部招呼")
        }
        val appbar = node(listOf(0), "com.immomo.momo:id/appbar_id", children = 1,
            className = "android.widget.RelativeLayout")
        val toolbar = node(listOf(0, 0), "com.immomo.momo:id/toolbar_id", children = 2,
            className = "android.view.ViewGroup")
        val unread = node(listOf(0, 0, 0), "com.immomo.momo:id/ic_toolbar_all_unread",
            className = "android.widget.ImageView", clickable = true)
        val harass = node(listOf(0, 0, 1), "com.immomo.momo:id/ic_toolbar_all_harass",
            className = "android.widget.ImageView", clickable = true)
        val content = node(listOf(1), "com.immomo.momo:id/layout_content", children = 1,
            className = "android.widget.FrameLayout")
        return tree.copy(nodes = listOf(root, appbar, toolbar, unread, harass, content) + shifted + listOfNotNull(listTitle))
    }


    private fun fingerprintFact(
        id: String,
        text: String = "",
        className: String = "android.widget.TextView",
        enabled: Boolean = true,
        scrollable: Boolean = false,
        boundsEmpty: Boolean = false,
        children: Int = 0,
        ancestors: List<String> = emptyList()
    ) = MomoReceivedGreetingsFingerprintFact(
        id = id,
        text = text,
        className = className,
        enabled = enabled,
        scrollable = scrollable,
        boundsEmpty = boundsEmpty,
        childCount = children,
        ancestors = ancestors
    )

    private fun minimumGreetingListShell() = listOf(
        fingerprintFact("layout_content"),
        fingerprintFact(
            "listview",
            className = "androidx.recyclerview.widget.RecyclerView",
            enabled = true,
            scrollable = true,
            children = 1,
            ancestors = listOf("layout_content")
        )
    )

    @Test fun sharedFingerprintPolicyAcceptsOnlyTheTwoStrictPageRoutes() {
        val shell = minimumGreetingListShell()

        // A: list + stable section heading.
        assertTrue(MomoReceivedGreetingsFingerprintPolicy.matches(
            shell + fingerprintFact("title", text = "全部招呼", ancestors = listOf("layout_content", "listview"))
        ))

        // B: list + actual greeting-row schema.
        assertTrue(MomoReceivedGreetingsFingerprintPolicy.matches(
            shell + listOf(
                fingerprintFact("userlist_item_iv_face", ancestors = listOf("layout_content", "listview")),
                fingerprintFact("userlist_item_tv_name", ancestors = listOf("layout_content", "listview")),
                fingerprintFact("hilist_tv_msgcontent", ancestors = listOf("layout_content", "listview"))
            )
        ))

        // C (toolbar + list) is intentionally not a page identity route.
        assertFalse(MomoReceivedGreetingsFingerprintPolicy.matches(
            shell + listOf(
                fingerprintFact("appbar_id"),
                fingerprintFact("toolbar_id", ancestors = listOf("appbar_id"))
            )
        ))
    }

    @Test fun sharedFingerprintPolicyRejectsAmbiguousOrUnusableListShells() {
        val shell = minimumGreetingListShell()
        val toolbar = listOf(
            fingerprintFact("appbar_id"),
            fingerprintFact("toolbar_id", ancestors = listOf("appbar_id"))
        )
        assertFalse(MomoReceivedGreetingsFingerprintPolicy.matches(
            shell + shell.last() + toolbar
        ))
        assertFalse(MomoReceivedGreetingsFingerprintPolicy.matches(
            listOf(shell.first(), shell.last().copy(enabled = false)) + toolbar
        ))
        assertFalse(MomoReceivedGreetingsFingerprintPolicy.matches(
            listOf(shell.first().copy(boundsEmpty = true), shell.last()) + toolbar
        ))
        assertFalse(MomoReceivedGreetingsFingerprintPolicy.matches(
            shell.map { if (it.id == "listview") it.copy(childCount = 0) else it } +
                fingerprintFact("title", text = "全部招呼", ancestors = listOf("layout_content", "listview"))
        ))
    }

    @Test fun recommendationCarouselCannotSupplyGreetingTitleOrRowEvidence() {
        val shell = minimumGreetingListShell()
        val carouselAncestors = listOf("layout_content", "listview", "card_list")
        val facts = shell + listOf(
            fingerprintFact("title", text = "全部招呼", ancestors = carouselAncestors),
            fingerprintFact("userlist_item_iv_face", ancestors = carouselAncestors),
            fingerprintFact("userlist_item_tv_name", ancestors = carouselAncestors),
            fingerprintFact("hilist_tv_msgcontent", ancestors = carouselAncestors)
        )
        assertFalse(MomoReceivedGreetingsFingerprintPolicy.matches(facts))
    }

    @Test fun confirmsReceivedGreetingsListFromStableTitleAndOuterListStructure() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef(MomoAppDescriptor.PACKAGE_NAME, "UnknownActivity", 12L, 44),
            nodes = listOf(
                node(emptyList(), className = "android.widget.FrameLayout"),
                node(listOf(0), "com.immomo.momo:id/appbar_id", className = "android.widget.RelativeLayout"),
                node(listOf(0, 0), "com.immomo.momo:id/toolbar_id", className = "android.view.ViewGroup"),
                node(listOf(0, 0, 0), "com.immomo.momo:id/ic_toolbar_all_unread", clickable = true, className = "android.widget.ImageView"),
                node(listOf(0, 0, 1), "com.immomo.momo:id/ic_toolbar_all_harass", clickable = true, className = "android.widget.ImageView"),
                node(listOf(1), "com.immomo.momo:id/layout_content", className = "android.widget.FrameLayout"),
                node(listOf(1, 0), "com.immomo.momo:id/listview", children = 2, scrollable = true,
                    className = "androidx.recyclerview.widget.RecyclerView"),
                node(listOf(1, 0, 0), "com.immomo.momo:id/title", "全部招呼"),
                node(listOf(1, 0, 1), "com.immomo.momo:id/userlist_item_iv_face", className = "android.widget.ImageView")
            ),
            visitedNodeCount = 9,
            truncated = false
        )

        assertTrue(MomoReceivedGreetingsSurfaceFingerprint.hasReceivedGreetingsListFingerprint(tree))
        assertEquals(
            MomoSayHiPageKind.RECEIVED_GREETINGS_LIST,
            MomoSayHiAccessibilityInspector().inspect(tree).kind
        )
    }

    @Test fun confirmedListviewSubtreeIsRevalidatedWithoutMissingLayoutContentAncestor() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef(
                MomoAppDescriptor.PACKAGE_NAME,
                MomoSayHiPageContract.LIST_ACTIVITY,
                77L,
                2582
            ),
            nodes = listOf(
                // inspectNodeSubtree() returns listview as the new root; layout_content is absent.
                node(emptyList(), MomoSayHiPageContract.LIST_VIEW_ID, children = 1, scrollable = true),
                node(listOf(0), "com.immomo.momo:id/userlist_item_iv_face", className = "android.widget.ImageView"),
                node(listOf(0, 0), "com.immomo.momo:id/userlist_item_tv_name", "测试用户"),
                node(listOf(0, 1), "com.immomo.momo:id/hi_message_timestamp", "刚刚"),
                node(listOf(0, 2), "com.immomo.momo:id/hilist_tv_msgcontent", "你好")
            ),
            visitedNodeCount = 5,
            truncated = false
        )
        val inspector = MomoSayHiAccessibilityInspector()

        assertTrue(MomoReceivedGreetingsSurfaceFingerprint.hasReceivedGreetingsListSubtreeFingerprint(tree))
        // A subtree must not self-authorize; the adapter supplies this only after full-page
        // confirmation and exact window/NodeTarget continuity.
        assertEquals(MomoSayHiPageKind.UNKNOWN, inspector.inspect(tree).kind)
        val inspection = inspector.inspect(tree, receivedGreetingsListSubtreeConfirmed = true)
        assertEquals(MomoSayHiPageKind.RECEIVED_GREETINGS_LIST, inspection.kind)
        assertTrue(inspection.containerFound)
    }

    @Test fun confirmedListviewSubtreeRejectsRecommendationCarouselEvenWithStaleChatActivityHint() {
        val nodes = listOf(
            node(emptyList(), MomoSayHiPageContract.LIST_VIEW_ID, children = 1, scrollable = true),
            node(listOf(0), "com.immomo.momo:id/card_list", children = 1, scrollable = true,
                className = "androidx.recyclerview.widget.RecyclerView"),
            node(listOf(0, 0), "com.immomo.momo:id/userlist_item_iv_face", className = "android.widget.ImageView"),
            node(listOf(0, 1), "com.immomo.momo:id/userlist_item_tv_name", "推荐用户")
        )
        val recommendationOnly = AccessibilityTreeSnapshot(
            window = WindowRef(MomoAppDescriptor.PACKAGE_NAME, MomoSayHiPageContract.LIST_ACTIVITY, 78L, 2583),
            nodes = nodes, visitedNodeCount = nodes.size, truncated = false
        )
        val staleChatHint = recommendationOnly.copy(
            window = recommendationOnly.window.copy(activityClass = MomoChatPageContract.CHAT_DETAIL_ACTIVITY)
        )
        val inspector = MomoSayHiAccessibilityInspector()

        assertFalse(MomoReceivedGreetingsSurfaceFingerprint.hasReceivedGreetingsListSubtreeFingerprint(recommendationOnly))
        assertFalse(MomoReceivedGreetingsSurfaceFingerprint.hasReceivedGreetingsListSubtreeFingerprint(staleChatHint))
        assertEquals(
            MomoSayHiPageKind.UNKNOWN,
            inspector.inspect(staleChatHint, receivedGreetingsListSubtreeConfirmed = true).kind
        )
    }

    @Test fun confirmedGreetingSubtreeSurvivesStaleChatActivityHintAfterBack() {
        val nodes = listOf(
            node(emptyList(), MomoSayHiPageContract.LIST_VIEW_ID, children = 3, scrollable = true),
            node(listOf(0), "com.immomo.momo:id/userlist_item_iv_face", className = "android.widget.ImageView"),
            node(listOf(0, 0), "com.immomo.momo:id/userlist_item_tv_name", "测试用户"),
            node(listOf(0, 1), "com.immomo.momo:id/hi_message_timestamp", "刚刚"),
            node(listOf(0, 2), "com.immomo.momo:id/hilist_tv_msgcontent", "你好")
        )
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef(
                MomoAppDescriptor.PACKAGE_NAME,
                MomoChatPageContract.CHAT_DETAIL_ACTIVITY,
                79L,
                2686
            ),
            nodes = nodes, visitedNodeCount = nodes.size, truncated = false
        )
        val inspector = MomoSayHiAccessibilityInspector()

        assertTrue(MomoReceivedGreetingsSurfaceFingerprint.hasReceivedGreetingsListSubtreeFingerprint(tree))
        assertEquals(MomoSayHiPageKind.UNKNOWN, inspector.inspect(tree).kind)
        val inspection = inspector.inspect(tree, receivedGreetingsListSubtreeConfirmed = true)
        assertEquals(MomoSayHiPageKind.RECEIVED_GREETINGS_LIST, inspection.kind)
        assertTrue(inspection.containerFound)
        assertEquals(1, inspection.listRows.size)
    }

    @Test fun snapshotRejectsToolbarListWithoutAStablePageSpecificMarker() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef(MomoAppDescriptor.PACKAGE_NAME, "UnknownActivity", 13L, 46),
            nodes = listOf(
                node(emptyList(), className = "android.widget.FrameLayout"),
                node(listOf(0), "com.immomo.momo:id/appbar_id", className = "android.widget.RelativeLayout"),
                node(listOf(0, 0), "com.immomo.momo:id/toolbar_id", className = "android.view.ViewGroup"),
                node(listOf(1), "com.immomo.momo:id/layout_content", className = "android.widget.FrameLayout"),
                node(listOf(1, 0), "com.immomo.momo:id/listview", children = 0, scrollable = true,
                    className = "androidx.recyclerview.widget.RecyclerView")
            ),
            visitedNodeCount = 5,
            truncated = false
        )

        val inspector = MomoSayHiAccessibilityInspector()
        assertFalse(MomoReceivedGreetingsSurfaceFingerprint.hasReceivedGreetingsListFingerprint(tree))
        assertEquals(MomoSayHiPageKind.UNKNOWN, inspector.inspect(tree).kind)
    }

    @Test fun activityNameAndListIdAloneCannotConfirmReceivedGreetingsList() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef(MomoAppDescriptor.PACKAGE_NAME, MomoSayHiPageContract.LIST_ACTIVITY, 12L, 45),
            nodes = listOf(
                node(emptyList(), className = "android.widget.FrameLayout"),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, children = 0, scrollable = true,
                    className = "androidx.recyclerview.widget.RecyclerView")
            ),
            visitedNodeCount = 2,
            truncated = false
        )

        assertFalse(MomoReceivedGreetingsSurfaceFingerprint.hasReceivedGreetingsListFingerprint(tree))
        assertEquals(MomoSayHiPageKind.UNKNOWN, MomoSayHiAccessibilityInspector().inspect(tree).kind)
    }

    @Test fun isolatesVerticalGreetingRowsFromNestedHorizontalRecommendationCarousel() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 91),
            nodes = listOf(
                node(emptyList()),
                // The real page exposes listview as the outer, vertically scrolling RecyclerView.
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, children = 4, scrollable = true),
                // Real header signature: all content below these labels and inside card_list is excluded.
                node(listOf(0, 0), "com.immomo.momo:id/header", children = 4),
                node(listOf(0, 0, 0), MomoSayHiPageContract.RECOMMENDATION_CAROUSEL_VIEW_ID, children = 4),
                node(listOf(0, 0, 0, 0), "com.immomo.momo:id/card_container", children = 2),
                node(listOf(0, 0, 0, 0, 0), "com.immomo.momo:id/icon"),
                node(listOf(0, 0, 0, 0, 1), "com.immomo.momo:id/tv_name", "推荐用户甲"),
                node(listOf(0, 0, 0, 1), "com.immomo.momo:id/card_container", children = 2),
                node(listOf(0, 0, 0, 1, 0), "com.immomo.momo:id/icon"),
                node(listOf(0, 0, 0, 1, 1), "com.immomo.momo:id/tv_name", "推荐用户乙"),
                node(listOf(0, 0, 0, 2), "com.immomo.momo:id/card_container", children = 2),
                node(listOf(0, 0, 0, 2, 0), "com.immomo.momo:id/icon"),
                node(listOf(0, 0, 0, 2, 1), "com.immomo.momo:id/tv_name", "推荐用户丙"),
                node(listOf(0, 0, 0, 3), "com.immomo.momo:id/card_container", children = 2),
                node(listOf(0, 0, 0, 3, 0), "com.immomo.momo:id/icon"),
                node(listOf(0, 0, 0, 3, 1), "com.immomo.momo:id/tv_name", "推荐用户丁"),
                node(listOf(0, 0, 1), "com.immomo.momo:id/title_unread", "未读招呼"),
                node(listOf(0, 0, 2), "com.immomo.momo:id/title_check", "查看更多"),
                node(listOf(0, 0, 3), "com.immomo.momo:id/hilist_tv_count", "35"),
                // The real page has a section title between its header and user rows.
                node(listOf(0, 1), "com.immomo.momo:id/section_title"),
                node(listOf(0, 2), "com.immomo.momo:id/user_row", children = 4),
                node(listOf(0, 2, 0), "com.immomo.momo:id/userlist_item_iv_face"),
                node(listOf(0, 2, 1), "com.immomo.momo:id/userlist_item_tv_name", "真实招呼用户甲"),
                node(listOf(0, 2, 2), "com.immomo.momo:id/hilist_tv_distance", "0.8km"),
                node(listOf(0, 2, 3), "com.immomo.momo:id/hilist_tv_msgcontent", "你好"),
                node(listOf(0, 3), "com.immomo.momo:id/user_row", children = 4),
                node(listOf(0, 3, 0), "com.immomo.momo:id/userlist_item_iv_face"),
                node(listOf(0, 3, 1), "com.immomo.momo:id/userlist_item_tv_name", "真实招呼用户乙"),
                node(listOf(0, 3, 2), "com.immomo.momo:id/hilist_tv_distance", "1.2km"),
                node(listOf(0, 3, 3), "com.immomo.momo:id/hilist_tv_msgcontent", "在吗")
            ),
            visitedNodeCount = 30,
            truncated = false
        )

        val result = MomoSayHiAccessibilityInspector().inspect(withReceivedListShell(tree))

        assertEquals(MomoSayHiPageKind.RECEIVED_GREETINGS_LIST, result.kind)
        assertTrue(result.containerFound)
        assertEquals(2, result.listRows.size)
        assertEquals(setOf("真实招呼用户甲", "真实招呼用户乙"), result.listRows.mapNotNull { it.displayName.value }.toSet())
        assertEquals(setOf("0.8km", "1.2km"), result.listRows.mapNotNull { it.distanceText.value }.toSet())
        assertEquals(4, result.excludedRecommendationCardCount)
        assertFalse(result.listRows.any { it.displayName.value?.startsWith("推荐用户") == true })
        assertFalse(tree.nodes.single { it.viewId == MomoSayHiPageContract.RECOMMENDATION_CAROUSEL_VIEW_ID }.scrollable)
        assertTrue(tree.nodes.single { it.viewId == MomoSayHiPageContract.LIST_VIEW_ID }.scrollable)
    }


    @Test fun horizontalRecommendationCarouselAloneCannotAuthorizeGreetingListScan() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 92),
            nodes = listOf(
                node(emptyList()),
                node(listOf(0), "com.immomo.momo:id/header", children = 1),
                node(listOf(0, 0), MomoSayHiPageContract.RECOMMENDATION_CAROUSEL_VIEW_ID, children = 1),
                node(listOf(0, 0, 0), "com.immomo.momo:id/card_container", children = 1),
                node(listOf(0, 0, 0, 0), "com.immomo.momo:id/tv_name", "仅推荐卡片")
            ),
            visitedNodeCount = 5,
            truncated = false
        )

        val result = MomoSayHiAccessibilityInspector().inspect(withReceivedListShell(tree))

        assertEquals(MomoSayHiPageKind.UNKNOWN, result.kind)
        assertFalse(result.containerFound)
        assertTrue(result.listRows.isEmpty())
    }

    @Test fun readsOnlyTextInsideConfirmedProfileContentContainer() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.CARD_ACTIVITY, 1),
            nodes = listOf(
                node(emptyList()),
                node(listOf(0), MomoSayHiPageContract.CARD_CONTENT_VIEW_ID, children = 4),
                node(listOf(0, 0), text = "萧荧"),
                node(listOf(0, 1), text = "在线 · 0.59km"),
                node(listOf(0, 2), text = "♀30"),
                node(listOf(0, 3), text = "他月收入1万元，身高165cm，旅游四方"),
                node(listOf(1), text = "列表外的31岁")
            ),
            visitedNodeCount = 7,
            truncated = false
        )
        val result = MomoSayHiAccessibilityInspector().inspect(withReceivedListShell(tree))
        assertEquals(MomoSayHiPageKind.GREETING_PROFILE_CARD, result.kind)
        assertTrue(result.containerFound)
        assertEquals(5, result.containerNodeCount)
        assertEquals(4, result.textNodeCount)
        assertEquals(30, result.profile?.age?.value)
        assertEquals(Gender.FEMALE, result.profile?.gender?.value)
        assertEquals(0.59, result.profile?.distanceKm?.value!!, 0.0001)
        assertEquals(true, result.profile?.online?.value)
        assertFalse(result.profile?.age?.rawText.orEmpty().contains("31岁"))
    }

    @Test fun keepsProfileTextByExactResourceIdAndDistinguishesMissingEmptyAndMultipleMatches() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.CARD_ACTIVITY, 20),
            nodes = listOf(
                node(emptyList()),
                node(listOf(0), MomoSayHiPageContract.CARD_CONTENT_VIEW_ID, children = 5),
                node(listOf(0, 0), "com.immomo.momo:id/tv_name", "真实昵称"),
                node(listOf(0, 1), "com.immomo.momo:id/tv_plain_text", "一段真实简介文本"),
                node(listOf(0, 2), "com.immomo.momo:id/location_distance", ""),
                node(listOf(0, 3), "com.immomo.momo:id/tv_recommend_text", "第一句招呼"),
                node(listOf(0, 4), "com.immomo.momo:id/tv_recommend_text", "第二句招呼")
            ),
            visitedNodeCount = 7,
            truncated = false
        )

        val result = MomoSayHiAccessibilityInspector().inspect(withReceivedListShell(tree))
        val fields = result.profile?.nodeTextFields.orEmpty()

        assertEquals(EvidenceStatus.CONFIRMED, fields.getValue("tv_name").evidence.status)
        assertEquals("真实昵称", fields.getValue("tv_name").evidence.value)
        assertEquals("真实昵称", result.profile?.displayName?.value)
        assertEquals(EvidenceStatus.CONFIRMED, fields.getValue("tv_plain_text").evidence.status)
        assertEquals("一段真实简介文本", fields.getValue("tv_plain_text").evidence.value)
        assertEquals(EvidenceStatus.EMPTY, fields.getValue("location_distance").evidence.status)
        assertEquals(EvidenceStatus.MULTIPLE_MATCHES, fields.getValue("tv_recommend_text").evidence.status)
        assertEquals(2, fields.getValue("tv_recommend_text").candidateCount)
        assertEquals(EvidenceStatus.MISSING, fields.getValue("user_online_status_container").evidence.status)
        assertEquals(fields, result.profile?.nodeTextFields)
    }

    @Test fun extractsVisibleGreetingRowsBySharedAccessibilityAncestor() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 4),
            nodes = listOf(
                node(emptyList()),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, children = 2),
                node(listOf(0, 0), "com.immomo.momo:id/user_row", children = 4),
                node(listOf(0, 0, 0), "com.immomo.momo:id/userlist_item_tv_name", "小雨"),
                node(listOf(0, 0, 1), "com.immomo.momo:id/hilist_tv_distance", "0.8km"),
                node(listOf(0, 0, 2), "com.immomo.momo:id/hilist_tv_msgcontent", "你好呀"),
                node(listOf(0, 0, 3), "com.immomo.momo:id/hi_message_timestamp", "刚刚"),
                node(listOf(0, 1), "com.immomo.momo:id/user_row", children = 2),
                node(listOf(0, 1, 0), "com.immomo.momo:id/userlist_item_tv_name", "晚风"),
                node(listOf(0, 1, 1), "com.immomo.momo:id/hilist_tv_msgcontent", "在吗"),
                node(listOf(1), "", "页面外文本")
            ),
            visitedNodeCount = 11,
            truncated = false
        )
        val result = MomoSayHiAccessibilityInspector().inspect(withReceivedListShell(tree))
        assertEquals(MomoSayHiPageKind.RECEIVED_GREETINGS_LIST, result.kind)
        assertEquals(2, result.listRows.size)
        val first = result.listRows.first { it.displayName.value == "小雨" }
        assertEquals("0.8km", first.distanceText.value)
        assertEquals("你好呀", first.greetingText.value)
        assertEquals("刚刚", first.timestampText.value)
        val second = result.listRows.first { it.displayName.value == "晚风" }
        assertEquals("在吗", second.greetingText.value)
        assertEquals(EvidenceStatus.UNKNOWN, second.distanceText.status)
    }

    @Test fun inspectsListviewSubtreeWhenItsSnapshotPathsRemainAbsolute() {
        val listPath = listOf(0, 0, 2, 1)
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 40, 891),
            nodes = listOf(
                node(listPath, MomoSayHiPageContract.LIST_VIEW_ID, children = 1),
                node(listPath + 0, "com.immomo.momo:id/user_row", children = 3),
                node(listPath + listOf(0, 0), "com.immomo.momo:id/userlist_item_tv_name", "列表内用户"),
                node(listPath + listOf(0, 1), "com.immomo.momo:id/hilist_tv_msgcontent", "你好"),
                node(listPath + listOf(0, 2), "com.immomo.momo:id/hilist_tv_red")
            ),
            visitedNodeCount = 5,
            truncated = false,
            windowId = 891
        )

        val result = MomoSayHiAccessibilityInspector().inspect(withReceivedListShell(tree))

        assertEquals(MomoSayHiPageKind.RECEIVED_GREETINGS_LIST, result.kind)
        assertTrue(result.containerFound)
        assertEquals(1, result.listRows.size)
        assertEquals("列表内用户", result.listRows.single().displayName.value)
        assertEquals(true, result.listRows.single().unread.value)
        assertEquals(listOf(1, 0) + listPath.drop(1), result.listRows.single().rowPath.dropLast(1))
    }

    @Test fun extractsAgeGenderDistanceAndOnlineStateWithinEachGreetingRow() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 6),
            nodes = listOf(
                node(emptyList()),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, children = 2),
                node(listOf(0, 0), "com.immomo.momo:id/user_row", children = 6),
                node(listOf(0, 0, 0), "com.immomo.momo:id/userlist_item_tv_name", "小雨"),
                node(listOf(0, 0, 1), "com.immomo.momo:id/hilist_tv_distance", "0.8km"),
                node(listOf(0, 0, 2), "com.immomo.momo:id/hilist_tv_msgcontent", "你好呀"),
                node(listOf(0, 0, 3), "com.immomo.momo:id/hi_message_timestamp", "刚刚"),
                node(listOf(0, 0, 4), text = "♀26"),
                node(listOf(0, 0, 5), text = "在线"),
                node(listOf(0, 1), "com.immomo.momo:id/user_row", children = 5),
                node(listOf(0, 1, 0), "com.immomo.momo:id/userlist_item_tv_name", "晚风"),
                node(listOf(0, 1, 1), "com.immomo.momo:id/hilist_tv_distance", "500m"),
                node(listOf(0, 1, 2), "com.immomo.momo:id/hilist_tv_msgcontent", "在吗"),
                node(listOf(0, 1, 3), text = "♂31"),
                node(listOf(0, 1, 4), text = "离线")
            ),
            visitedNodeCount = 15,
            truncated = false
        )

        val result = MomoSayHiAccessibilityInspector().inspect(withReceivedListShell(tree))
        val first = result.listRows.first { it.displayName.value == "小雨" }
        val second = result.listRows.first { it.displayName.value == "晚风" }

        assertEquals(26, first.age.value)
        assertEquals(Gender.FEMALE, first.gender.value)
        assertEquals(0.8, first.distanceKm.value!!, 0.0001)
        assertEquals(true, first.online.value)
        assertEquals(31, second.age.value)
        assertEquals(Gender.MALE, second.gender.value)
        assertEquals(0.5, second.distanceKm.value!!, 0.0001)
        assertEquals(false, second.online.value)
        assertFalse(first.age.rawText.orEmpty().contains("31"))
        assertFalse(second.age.rawText.orEmpty().contains("26"))
    }


    @Test fun hilistTvRedInsideTheExactUserRowConfirmsUnreadGreeting() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 21),
            nodes = listOf(
                node(emptyList()),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, children = 2),
                node(listOf(0, 0), "com.immomo.momo:id/user_row", children = 3),
                node(listOf(0, 0, 0), "com.immomo.momo:id/userlist_item_tv_name", "小雨"),
                node(listOf(0, 0, 1), "com.immomo.momo:id/hilist_tv_distance", "0.8km"),
                node(listOf(0, 0, 2), "com.immomo.momo:id/hilist_tv_red", visible = false),
                node(listOf(0, 1), "com.immomo.momo:id/user_row", children = 2),
                node(listOf(0, 1, 0), "com.immomo.momo:id/userlist_item_tv_name", "晚风"),
                node(listOf(0, 1, 1), "com.immomo.momo:id/hilist_tv_distance", "500m")
            ),
            visitedNodeCount = 9,
            truncated = false
        )

        val rows = MomoSayHiAccessibilityInspector().inspect(withReceivedListShell(tree)).listRows
        val unread = rows.first { it.displayName.value == "小雨" }
        val read = rows.first { it.displayName.value == "晚风" }

        assertEquals(true, unread.unread.value)
        assertEquals(EvidenceStatus.CONFIRMED, unread.unread.status)
        assertEquals("ACCESSIBILITY_VIEW_ID:hilist_tv_red", unread.unread.source)
        assertEquals(false, read.unread.value)
        assertEquals(EvidenceStatus.CONFIRMED, read.unread.status)
    }

    @Test fun redMarkerIsScopedToItsOwnRowAndNeverBecomesOnlineEvidence() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 22),
            nodes = listOf(
                node(emptyList()),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, children = 2),
                node(listOf(0, 0), "com.immomo.momo:id/user_row", children = 3),
                node(listOf(0, 0, 0), "com.immomo.momo:id/userlist_item_tv_name", "甲"),
                node(listOf(0, 0, 1), "com.immomo.momo:id/hilist_tv_distance", "1km"),
                node(listOf(0, 0, 2), "com.immomo.momo:id/hilist_tv_red"),
                node(listOf(0, 1), "com.immomo.momo:id/user_row", children = 2),
                node(listOf(0, 1, 0), "com.immomo.momo:id/userlist_item_tv_name", "乙"),
                node(listOf(0, 1, 1), "com.immomo.momo:id/hilist_tv_distance", "2km")
            ),
            visitedNodeCount = 9,
            truncated = false
        )
        val rows = MomoSayHiAccessibilityInspector().inspect(withReceivedListShell(tree)).listRows
        assertEquals(true, rows.first { it.displayName.value == "甲" }.unread.value)
        assertEquals(false, rows.first { it.displayName.value == "乙" }.unread.value)
        assertEquals(EvidenceStatus.UNKNOWN, rows.first { it.displayName.value == "甲" }.online.status)
    }

    @Test fun unreadInvitationMarkerTextDoesNotImplyOnlineStatus() {
        val metadata = MomoSayHiProfileParser.parseListMetadata(listOf("小雨", "红点", "0.8km", "刚刚"))
        assertEquals(EvidenceStatus.UNKNOWN, metadata.online.status)
        assertNull(metadata.online.value)
    }

    @Test fun doesNotTreatRowsWithoutExplicitNameAsContacts() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 5),
            nodes = listOf(
                node(emptyList()),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, children = 1),
                node(listOf(0, 0), "com.immomo.momo:id/section_header", children = 1),
                node(listOf(0, 0, 0), "com.immomo.momo:id/hilist_tv_msgcontent", "分组标题")
            ),
            visitedNodeCount = 4,
            truncated = false
        )
        val result = MomoSayHiAccessibilityInspector().inspect(withReceivedListShell(tree))
        assertTrue(result.listRows.isEmpty())
    }

    @Test fun rejectsActivityWithoutItsObservedContainer() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.CARD_ACTIVITY, 2),
            nodes = listOf(node(emptyList()), node(listOf(0), text = "30岁")),
            visitedNodeCount = 2,
            truncated = false
        )
        val result = MomoSayHiAccessibilityInspector().inspect(withReceivedListShell(tree))
        assertEquals(MomoSayHiPageKind.UNKNOWN, result.kind)
        assertFalse(result.containerFound)
        assertNull(result.profile)
    }

    @Test fun keepsUnknownFieldsUnknownAndReportsTruncation() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.CARD_ACTIVITY, 3),
            nodes = listOf(
                node(emptyList()),
                node(listOf(0), MomoSayHiPageContract.CARD_CONTENT_VIEW_ID, children = 1),
                node(listOf(0, 0), text = "30岁")
            ),
            visitedNodeCount = 1_200,
            truncated = true
        )
        val result = MomoSayHiAccessibilityInspector().inspect(withReceivedListShell(tree))
        assertTrue(result.truncated)
        assertFalse(result.containerFound)
        assertNull(result.profile)
        assertTrue(result.diagnostic.contains("节点树采集不完整"))
    }
    @Test fun rejectsMultipleVisibleProfileContainersWithoutMixingTheirFields() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.CARD_ACTIVITY, 9),
            nodes = listOf(
                node(emptyList()),
                node(listOf(0), MomoSayHiPageContract.CARD_CONTENT_VIEW_ID, children = 1),
                node(listOf(0, 0), text = "甲 30岁"),
                node(listOf(1), MomoSayHiPageContract.CARD_CONTENT_VIEW_ID, children = 1),
                node(listOf(1, 0), text = "乙 28岁")
            ),
            visitedNodeCount = 5,
            truncated = false
        )

        val result = MomoSayHiAccessibilityInspector().inspect(withReceivedListShell(tree))

        assertEquals(MomoSayHiPageKind.GREETING_PROFILE_CARD, result.kind)
        assertFalse(result.containerFound)
        assertTrue(result.containerAmbiguous)
        assertTrue(result.containerMatchCount >= 2)
        assertNull(result.profile)
        assertTrue(result.diagnostic.contains("多个容器候选"))
    }

    @Test fun refusesPageClassificationWhenVisibleQueryBudgetIsExhausted() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.CARD_ACTIVITY, 10),
            nodes = listOf(
                node(emptyList()),
                node(listOf(0), MomoSayHiPageContract.CARD_CONTENT_VIEW_ID, children = 1),
                node(listOf(0, 0), text = "甲 30岁")
            ),
            visitedNodeCount = 3,
            truncated = false
        )

        val result = MomoSayHiAccessibilityInspector(
            queryBudget = NodeQueryBudget(maxVisitedNodes = 1, timeoutMs = 1_000L)
        ).inspect(tree)

        assertEquals(MomoSayHiPageKind.UNKNOWN, result.kind)
        assertTrue(result.queryBudgetExceeded)
        assertFalse(result.containerFound)
        assertNull(result.profile)
    }

    @Test fun resolvesForegroundProfileFromStackedCardsUsingUniqueLargestPopulatedCard() {
        fun cardNode(
            path: List<Int>, className: String, id: String = "", text: String? = null,
            bounds: ScreenRect = ScreenRect(0, 0, 100, 40), children: Int = 0
        ) = AccessibilityNodeSnapshot(
            path = NodePath(path), className = className, viewId = id,
            text = text, contentDescription = null, bounds = bounds,
            visible = true, enabled = true, checkable = false, checked = false,
            clickable = false, longClickable = false, scrollable = false,
            editable = false, selected = false, focused = false, childCount = children,
            packageName = MomoAppDescriptor.PACKAGE_NAME
        )

        val cardId = MomoSayHiPageContract.CARD_CONTENT_VIEW_ID
        val hostId = "com.immomo.momo:id/slidecard_layout"
        val nodes = mutableListOf(cardNode(emptyList(), "android.widget.FrameLayout"))
        val cards = listOf(
            Triple(0, ScreenRect(63, 267, 657, 1164), 3),
            Triple(1, ScreenRect(47, 238, 674, 1184), 3),
            Triple(2, ScreenRect(30, 208, 690, 1204), 3),
            Triple(3, ScreenRect(63, 267, 657, 1164), 0)
        )
        cards.forEach { (slot, bounds, childCount) ->
            nodes += cardNode(listOf(slot), "android.widget.FrameLayout", hostId,
                bounds = ScreenRect(bounds.left, bounds.top - 20, bounds.right, bounds.bottom + 194), children = 6)
            nodes += cardNode(listOf(slot, 0), "androidx.recyclerview.widget.RecyclerView", cardId,
                bounds = bounds, children = childCount)
            if (slot == 2) {
                nodes += cardNode(listOf(slot, 0, 0), "android.widget.TextView", text = "前景资料卡")
                nodes += cardNode(listOf(slot, 0, 1), "android.widget.TextView", text = "30岁")
                nodes += cardNode(listOf(slot, 0, 2), "android.widget.TextView", text = "在线")
            }
        }
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.CARD_ACTIVITY, 5),
            nodes = nodes, visitedNodeCount = nodes.size, truncated = false
        )

        val result = MomoSayHiAccessibilityInspector().inspect(tree)

        assertTrue(result.containerFound)
        assertTrue(result.containerAmbiguous)
        assertEquals(4, result.containerMatchCount)
        assertEquals("前景资料卡", result.profile?.displayName?.value)
        assertEquals(30, result.profile?.age?.value)
        assertTrue(result.diagnostic.contains("唯一最大卡片边界"))

        // Observed stacked-card structure confirms read identity, not a tap permit.
        for (activity in listOf("", MomoSayHiPageContract.LIST_ACTIVITY, "OtherActivity")) {
            val stale = tree.copy(window = tree.window.copy(activityClass = activity))
            val actual = MomoSayHiAccessibilityInspector().inspect(stale)
            assertEquals(MomoSayHiPageKind.GREETING_PROFILE_CARD, actual.kind)
            assertEquals("前景资料卡", actual.profile?.displayName?.value)
            val weak = stale.copy(nodes = stale.nodes.filterNot { it.viewId == hostId })
            assertEquals(MomoSayHiPageKind.UNKNOWN, MomoSayHiAccessibilityInspector().inspect(weak).kind)
            assertEquals(MomoSayHiPageKind.UNKNOWN,
                MomoSayHiAccessibilityInspector().inspect(stale.copy(truncated = true)).kind)
            assertEquals(MomoSayHiPageKind.UNKNOWN, MomoSayHiAccessibilityInspector().inspect(
                stale.copy(window = stale.window.copy(packageName = "other"))).kind)
        }
    }

    @Test fun refusesStackedCardsWhenLargestBoundsAreTied() {
        fun item(path: List<Int>, className: String, id: String = "", bounds: ScreenRect,
                 children: Int = 0) = AccessibilityNodeSnapshot(
            path = NodePath(path), className = className, viewId = id,
            text = null, contentDescription = null, bounds = bounds, visible = true,
            enabled = true, checkable = false, checked = false, clickable = false,
            longClickable = false, scrollable = false, editable = false, selected = false,
            focused = false, childCount = children,
            packageName = MomoAppDescriptor.PACKAGE_NAME
        )
        val id = MomoSayHiPageContract.CARD_CONTENT_VIEW_ID
        val host = "com.immomo.momo:id/slidecard_layout"
        val rect = ScreenRect(20, 200, 700, 1200)
        val nodes = mutableListOf(item(emptyList(), "android.widget.FrameLayout", bounds = ScreenRect(0,0,720,1600)))
        repeat(2) { slot ->
            nodes += item(listOf(slot), "android.widget.FrameLayout", host, rect, 1)
            nodes += item(listOf(slot, 0), "androidx.recyclerview.widget.RecyclerView", id, rect, 1)
            nodes += item(listOf(slot, 0, 0), "android.widget.TextView", bounds = rect)
        }
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.CARD_ACTIVITY, 6),
            nodes = nodes, visitedNodeCount = nodes.size, truncated = false
        )
        val result = MomoSayHiAccessibilityInspector().inspect(withReceivedListShell(tree))
        assertFalse(result.containerFound)
        assertNull(result.profile)
        assertTrue(result.diagnostic.contains("无法唯一确认前景资料卡"))
        val stale = tree.copy(window = tree.window.copy(activityClass = ""))
        assertEquals(MomoSayHiPageKind.UNKNOWN, MomoSayHiAccessibilityInspector().inspect(stale).kind)
    }

}

class MomoSayHiAutonomousBrowseControllerTest {
    @Test fun waitsForFirstSnapshotAndRateLimitsScrolling() {
        val controller = MomoSayHiAutonomousBrowseController(minimumIntervalMs = 1_200L)
        assertFalse(controller.shouldScroll("page-a", 1_000L, true))
        assertFalse(controller.shouldScroll("page-a", 2_000L, true))
        assertTrue(controller.shouldScroll("page-a", 2_201L, true))
    }

    @Test fun waitsForPostGestureSnapshotBeforeCountingUnchangedPages() {
        val controller = MomoSayHiAutonomousBrowseController(minimumIntervalMs = 10L, maximumUnchangedPages = 2)
        assertFalse(controller.shouldScroll("page-a", 1_000L, true))
        assertTrue(controller.shouldScroll("page-a", 1_011L, true))
        controller.onGestureCompleted(true)
        assertTrue(controller.shouldScroll("page-a", 1_022L, true))
        controller.onGestureCompleted(true)
        assertFalse(controller.shouldScroll("page-a", 1_033L, true))
        assertTrue(controller.isFinished())
    }

    @Test fun changedRowsResetEndDetection() {
        val controller = MomoSayHiAutonomousBrowseController(minimumIntervalMs = 10L, maximumUnchangedPages = 2)
        assertFalse(controller.shouldScroll("page-a", 1_000L, true))
        assertTrue(controller.shouldScroll("page-a", 1_011L, true))
        controller.onGestureCompleted(true)
        assertTrue(controller.shouldScroll("page-b", 1_022L, true))
        controller.onGestureCompleted(true)
        assertTrue(controller.shouldScroll("page-b", 1_033L, true))
        assertFalse(controller.isFinished())
    }

    @Test fun explicitlyMarkedFinishedCannotScheduleAnotherScroll() {
        val controller = MomoSayHiAutonomousBrowseController(minimumIntervalMs = 1L)
        assertFalse(controller.shouldScroll("page-a", 1_000L, true))
        controller.markFinished()
        assertTrue(controller.isFinished())
        assertFalse(controller.shouldScroll("page-b", 2_000L, true))
    }

    @Test fun neverScrollsWhenListIsNotScrollableOrSignatureMissing() {
        val controller = MomoSayHiAutonomousBrowseController(minimumIntervalMs = 1L)
        assertFalse(controller.shouldScroll("page-a", 1_000L, false))
        assertFalse(controller.shouldScroll("", 1_000L, true))
        assertFalse(controller.shouldScroll("page-a", 1_000L, true))
    }

    @Test fun repeatedGestureCancellationNeverProvesEndOfList() {
        val controller = MomoSayHiAutonomousBrowseController(minimumIntervalMs = 1L)
        assertFalse(controller.shouldScroll("page-a", 1_000L, true))
        assertTrue(controller.shouldScroll("page-a", 1_002L, true))
        controller.onGestureCompleted(false)
        assertFalse(controller.shouldScroll("page-a", 1_003L, true))
        assertTrue(controller.shouldScroll("page-a", System.currentTimeMillis() + 2L, true))
        controller.onGestureCompleted(false)
        assertFalse(controller.isFinished())
    }

    @Test fun nonScrollableBoundaryRequiresTwoSpacedIdenticalSnapshots() {
        val controller = MomoSayHiAutonomousBrowseController()
        assertFalse(controller.observeNonScrollableBoundary("empty-boundary", 1_000L))
        assertFalse(controller.isFinished())
        assertFalse(controller.observeNonScrollableBoundary("empty-boundary", 1_100L))
        assertFalse(controller.isFinished())
        assertTrue(controller.observeNonScrollableBoundary("empty-boundary", 1_300L))
        assertTrue(controller.isFinished())
    }

    @Test fun changedBoundarySnapshotRestartsConfirmation() {
        val controller = MomoSayHiAutonomousBrowseController()
        assertFalse(controller.observeNonScrollableBoundary("boundary-a", 1_000L))
        assertFalse(controller.observeNonScrollableBoundary("boundary-b", 1_300L))
        assertFalse(controller.isFinished())
        assertTrue(controller.observeNonScrollableBoundary("boundary-b", 1_600L))
    }

    @Test fun gateDeferralDoesNotCountAsGestureCancellation() {
        val controller = MomoSayHiAutonomousBrowseController(minimumIntervalMs = 1_000L)
        assertFalse(controller.shouldScroll("page-a", 1_000L, true))
        assertTrue(controller.shouldScroll("page-a", 2_001L, true))

        controller.onGestureDeferred()

        assertFalse(controller.isFinished())
        // A gate deferral does not consume one of the two real platform-cancellation attempts.
        assertTrue(controller.shouldScroll("page-a", 2_002L, true))
        controller.onGestureCompleted(false)
        assertFalse(controller.isFinished())
    }

    @Test fun cancelledGestureDoesNotImmediatelyRetry() {
        val controller = MomoSayHiAutonomousBrowseController(minimumIntervalMs = 1_000L)
        assertFalse(controller.shouldScroll("page-a", 1_000L, true))
        assertTrue(controller.shouldScroll("page-a", 2_001L, true))
        controller.onGestureCompleted(false)
        assertFalse(controller.shouldScroll("page-a", 2_002L, true))
    }
}

class MomoReceivedGreetingsAvatarTargetPolicyTest {
    private fun node(
        path: List<Int>,
        id: String = "",
        bounds: ScreenRect,
        clickable: Boolean = false,
        text: String? = null,
        contentDescription: String? = null,
        children: Int = 0,
        className: String = "android.view.ViewGroup",
        packageName: String = MomoAppDescriptor.PACKAGE_NAME
    ) = AccessibilityNodeSnapshot(
        path = NodePath(path), className = className, viewId = id,
        text = text, contentDescription = contentDescription, bounds = bounds, visible = true,
        enabled = true, checkable = false, checked = false, clickable = clickable,
        longClickable = false, scrollable = false, editable = false, selected = false,
        focused = false, childCount = children, packageName = packageName
    )

    /**
     * The production inspector deliberately requires the confirmed page shell before extracting
     * rows. These tests focus on row tap targets, so add the minimum complete shell evidence while
     * preserving the row paths under test.
     */
    private fun confirmedReceivedGreetingsList(tree: AccessibilityTreeSnapshot): AccessibilityTreeSnapshot {
        val nodes = tree.nodes.map { current ->
            when {
                current.path.childIndices.isEmpty() -> current.copy(
                    viewId = "com.immomo.momo:id/layout_content",
                    childCount = maxOf(current.childCount, 2),
                    packageName = MomoAppDescriptor.PACKAGE_NAME
                )
                current.path.childIndices == listOf(0) &&
                    current.viewId == MomoSayHiPageContract.LIST_VIEW_ID -> current.copy(
                    className = "androidx.recyclerview.widget.RecyclerView",
                    enabled = true,
                    scrollable = true,
                    childCount = maxOf(current.childCount, 2),
                    packageName = MomoAppDescriptor.PACKAGE_NAME
                )
                else -> current.copy(packageName = MomoAppDescriptor.PACKAGE_NAME)
            }
        }
        // The production page fingerprint requires one of its two stable routes. Keep this
        // tap-policy fixture valid with the observed fixed section title instead of relying on
        // the older, weaker list-container-only shape.
        return tree.copy(nodes = nodes + listOf(
            node(
                listOf(0, 1), "com.immomo.momo:id/title",
                bounds = ScreenRect(24, 170, 220, 210), text = "全部招呼"
            ),
            node(
                listOf(1), "com.immomo.momo:id/appbar_id",
                bounds = ScreenRect(0, 0, 720, 150), children = 1
            ),
            node(
                listOf(1, 0), "com.immomo.momo:id/toolbar_id",
                bounds = ScreenRect(0, 0, 720, 150), children = 1
            )
        ))
    }

    @Test fun currentCardListIconUsesItsOwnImageBoundsWithoutClickingWholeRow() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 9),
            nodes = listOf(
                node(emptyList(), bounds = ScreenRect(0, 0, 720, 1600), children = 1),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, ScreenRect(0, 150, 720, 1500), children = 1),
                node(listOf(0, 0), "com.immomo.momo:id/card_container", ScreenRect(0, 220, 720, 390), clickable = true, children = 2),
                node(listOf(0, 0, 0), "com.immomo.momo:id/icon", ScreenRect(24, 250, 144, 370)),
                node(listOf(0, 0, 1), "com.immomo.momo:id/tv_name", ScreenRect(170, 260, 360, 310), text = "目标用户")
            ),
            visitedNodeCount = 5,
            truncated = false
        )

        val target = MomoReceivedGreetingsAvatarTargetPolicy.resolveAvatarTarget(
            NodeTreeIndex(tree), NodePath(listOf(0, 0))
        )

        assertEquals(listOf(0, 0, 0), target?.path?.childIndices)
        assertEquals(ScreenRect(24, 250, 144, 370), target?.targetBounds)
        assertEquals(target?.targetBounds, target?.preferredBounds)
    }

    @Test fun avatarTargetUsesExactUserlistFaceControlAndKeepsRowTapSeparate() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 1),
            nodes = listOf(
                node(emptyList(), bounds = ScreenRect(0, 0, 720, 1600), children = 1),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, ScreenRect(0, 150, 720, 1500), children = 1),
                node(listOf(0, 0), "com.immomo.momo:id/user_row", ScreenRect(0, 200, 720, 360), clickable = true, children = 4),
                node(listOf(0, 0, 0), "com.immomo.momo:id/userlist_item_tv_name", ScreenRect(150, 210, 330, 250), text = "小雨"),
                node(listOf(0, 0, 1), "com.immomo.momo:id/userlist_item_iv_face", ScreenRect(24, 210, 134, 320), clickable = true, children = 1),
                node(listOf(0, 0, 1, 0), "com.immomo.momo:id/img_avatar", ScreenRect(24, 210, 134, 320)),
                node(listOf(0, 0, 2), "com.immomo.momo:id/hilist_tv_msgcontent", ScreenRect(150, 260, 560, 300), text = "你好"),
                node(listOf(0, 0, 3), "com.immomo.momo:id/hilist_tv_red", ScreenRect(680, 210, 700, 230))
            ),
            visitedNodeCount = 8,
            truncated = false
        )

        val inspection = MomoSayHiAccessibilityInspector().inspect(
            confirmedReceivedGreetingsList(tree)
        )
        val row = inspection.listRows.single()

        assertEquals(listOf(0, 0, 1), row.avatarTapTarget?.path?.childIndices)
        assertEquals(ScreenRect(24, 210, 134, 320), row.avatarTapTarget?.preferredBounds)
        assertEquals(listOf(0, 0), row.rowTapTarget?.path?.childIndices)
        // The row remains the click target, but the recognized status marker is excluded
        // from the safe tap rectangle before a point is chosen.
        assertEquals(ScreenRect(0, 200, 680, 360), row.rowTapTarget?.targetBounds)
        assertEquals(row.rowTapTarget?.targetBounds, row.rowTapTarget?.preferredBounds)
        assertTrue(row.rowTapTarget!!.excludedBounds.contains(ScreenRect(680, 210, 700, 230)))
        assertTrue(overlaps(row.rowTapTarget!!.targetBounds, ScreenRect(24, 210, 134, 320)))
        assertNotEquals(row.avatarTapTarget?.path, row.rowTapTarget?.path)
    }

    @Test fun ordinaryInboxIdentityTargetUsesClickableChatlistFaceContainerOnly() {
        val rowPath = listOf(0, 0)
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoAppDescriptor.MAIN_ACTIVITY_CLASS, 12, 3),
            nodes = listOf(
                node(emptyList(), bounds = ScreenRect(0, 0, 720, 1600), children = 1),
                node(listOf(0), "com.immomo.momo:id/recyclerview", ScreenRect(0, 156, 720, 1486), children = 1,
                    className = "androidx.recyclerview.widget.RecyclerView"),
                node(rowPath, "com.immomo.momo:id/item_layout", ScreenRect(0, 156, 720, 300), clickable = true, children = 2),
                node(rowPath + 0, "com.immomo.momo:id/chatlist_item_iv_face", ScreenRect(30, 171, 140, 281),
                    clickable = true, children = 1, className = "android.widget.FrameLayout"),
                node(rowPath + listOf(0, 0), "com.immomo.momo:id/img_avatar", ScreenRect(30, 171, 140, 281),
                    className = "android.widget.ImageView"),
                node(rowPath + 1, "com.immomo.momo:id/chatlist_item_tv_name", ScreenRect(160, 180, 340, 225),
                    text = "果粒橙", className = "android.widget.TextView")
            ),
            visitedNodeCount = 6,
            truncated = false
        )

        val target = MomoReceivedGreetingsAvatarTargetPolicy.resolveAvatarTarget(
            NodeTreeIndex(tree), NodePath(rowPath)
        )

        assertEquals(rowPath + 0, target?.path?.childIndices)
        assertEquals(ScreenRect(30, 171, 140, 281), target?.targetBounds)
        assertEquals(ScreenRect(30, 171, 140, 281), target?.preferredBounds)
        assertNotEquals(rowPath, target?.path?.childIndices)
        assertNotEquals(rowPath + listOf(0, 0), target?.path?.childIndices)
    }



    @Test fun rowTapUsesWideSafeAreaAndExcludesOverlappingAuthenticationIcon() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 4),
            nodes = listOf(
                node(emptyList(), bounds = ScreenRect(0, 0, 720, 1600), children = 1),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, ScreenRect(0, 150, 720, 1500), children = 1),
                node(listOf(0, 0), "com.immomo.momo:id/user_row", ScreenRect(0, 200, 720, 360), clickable = true, children = 2),
                node(listOf(0, 0, 0), "com.immomo.momo:id/userlist_item_tv_name", ScreenRect(150, 210, 330, 250), text = "小雨"),
                node(listOf(0, 0, 1), "com.immomo.momo:id/real_man_auth_icon", ScreenRect(310, 218, 350, 246), clickable = true)
            ),
            visitedNodeCount = 5,
            truncated = false
        )

        val target = MomoReceivedGreetingsAvatarTargetPolicy.resolveRowTarget(
            NodeTreeIndex(tree), NodePath(listOf(0, 0)), NodePath(listOf(0, 0, 0))
        )
        assertNotNull(target)
        val safeTarget = target ?: error("row safe target not resolved")
        assertNotEquals(listOf(0, 0, 0), safeTarget.path.childIndices)
        assertFalse(overlaps(safeTarget.targetBounds, ScreenRect(310, 218, 350, 246)))
        assertTrue(safeTarget.targetBounds.width >= 24 && safeTarget.targetBounds.height >= 20)
    }

    @Test fun rowTapUsesSafeRowAreaWhenIndependentControlDoesNotOverlapName() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 5),
            nodes = listOf(
                node(emptyList(), bounds = ScreenRect(0, 0, 720, 1600), children = 1),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, ScreenRect(0, 150, 720, 1500), children = 1),
                node(listOf(0, 0), "com.immomo.momo:id/user_row", ScreenRect(0, 200, 720, 360), clickable = true, children = 2),
                node(listOf(0, 0, 0), "com.immomo.momo:id/userlist_item_tv_name", ScreenRect(150, 210, 330, 250), text = "小雨"),
                node(listOf(0, 0, 1), "com.immomo.momo:id/real_man_auth_icon", ScreenRect(370, 218, 410, 246), clickable = true)
            ),
            visitedNodeCount = 5,
            truncated = false
        )

        val target = MomoReceivedGreetingsAvatarTargetPolicy.resolveRowTarget(
            NodeTreeIndex(tree), NodePath(listOf(0, 0)), NodePath(listOf(0, 0, 0))
        )
        assertEquals(listOf(0, 0), target?.path?.childIndices)
        assertEquals(ScreenRect(0, 246, 720, 360), target?.targetBounds)
        assertEquals(target?.targetBounds, target?.preferredBounds)
    }

    @Test fun rowSafeAreaDoesNotDependOnNicknameBoundsBeingLarge() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 6),
            nodes = listOf(
                node(emptyList(), bounds = ScreenRect(0, 0, 720, 1600), children = 1),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, ScreenRect(0, 150, 720, 1500), children = 1),
                node(listOf(0, 0), "com.immomo.momo:id/user_row", ScreenRect(0, 200, 720, 360), clickable = true, children = 1),
                node(listOf(0, 0, 0), "com.immomo.momo:id/userlist_item_tv_name", ScreenRect(150, 210, 155, 215), text = "小")
            ),
            visitedNodeCount = 4,
            truncated = false
        )
        assertNotNull(
            MomoReceivedGreetingsAvatarTargetPolicy.resolveRowTarget(
                NodeTreeIndex(tree), NodePath(listOf(0, 0)), NodePath(listOf(0, 0, 0))
            )
        )
    }

    @Test fun rowSafeAreaExcludesAuthenticationDescriptionControl() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 7),
            nodes = listOf(
                node(emptyList(), bounds = ScreenRect(0, 0, 720, 1600), children = 1),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, ScreenRect(0, 150, 720, 1500), children = 1),
                node(listOf(0, 0), "com.immomo.momo:id/user_row", ScreenRect(0, 200, 720, 360), clickable = true, children = 2),
                node(listOf(0, 0, 0), "com.immomo.momo:id/userlist_item_tv_name", ScreenRect(150, 210, 330, 250), text = "小雨"),
                node(listOf(0, 0, 1), "", ScreenRect(310, 218, 350, 246), contentDescription = "实名认证", clickable = true)
            ),
            visitedNodeCount = 5,
            truncated = false
        )
        val target = MomoReceivedGreetingsAvatarTargetPolicy.resolveRowTarget(
            NodeTreeIndex(tree), NodePath(listOf(0, 0)), NodePath(listOf(0, 0, 0))
        )
        assertNotNull(target)
        val safeTarget = target ?: error("row safe target not resolved")
        assertFalse(overlaps(safeTarget.targetBounds, ScreenRect(310, 218, 350, 246)))
    }

    @Test fun sharedResolverSupportsMainInboxAvatarResourceId() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 3),
            nodes = listOf(
                node(emptyList(), bounds = ScreenRect(0, 0, 720, 1600), children = 1),
                node(listOf(0), "row", ScreenRect(0, 200, 720, 360), clickable = true, children = 2),
                node(listOf(0, 0), "com.immomo.momo:id/chatlist_item_iv_face", ScreenRect(20, 210, 130, 320), clickable = true),
                node(listOf(0, 1), "com.immomo.momo:id/chatlist_item_tv_name", ScreenRect(150, 220, 320, 260), text = "甲")
            ),
            visitedNodeCount = 4,
            truncated = false
        )
        val index = NodeTreeIndex(tree)
        val target = MomoReceivedGreetingsAvatarTargetPolicy.resolveAvatarTarget(index, NodePath(listOf(0)))
        assertEquals(listOf(0, 0), target?.path?.childIndices)
    }

    @Test fun safeTapAreaExcludesVipWealthAndUnknownClickableWidgetBounds() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 8),
            nodes = listOf(
                node(emptyList(), bounds = ScreenRect(0, 0, 720, 1600), children = 1),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, ScreenRect(0, 150, 720, 1500), children = 1),
                node(listOf(0, 0), "com.immomo.momo:id/user_row", ScreenRect(0, 200, 720, 360), clickable = true, children = 4),
                node(listOf(0, 0, 0), "com.immomo.momo:id/userlist_item_tv_name", ScreenRect(150, 210, 330, 250), text = "小雨"),
                node(listOf(0, 0, 1), "com.immomo.momo:id/svip_badge", ScreenRect(340, 210, 390, 245)),
                node(listOf(0, 0, 2), "com.immomo.momo:id/wealth_level_badge", ScreenRect(400, 210, 450, 245)),
                node(listOf(0, 0, 3), "com.immomo.momo:id/green_widget", ScreenRect(610, 215, 690, 285), clickable = true)
            ),
            visitedNodeCount = 7,
            truncated = false
        )
        val target = MomoReceivedGreetingsAvatarTargetPolicy.resolveRowTarget(
            NodeTreeIndex(tree), NodePath(listOf(0, 0)), NodePath(listOf(0, 0, 0))
        )
        assertNotNull(target)
        val safeTarget = target ?: error("row safe target not resolved")
        assertFalse(overlaps(safeTarget.targetBounds, ScreenRect(340, 210, 390, 245)))
        assertFalse(overlaps(safeTarget.targetBounds, ScreenRect(400, 210, 450, 245)))
        assertFalse(overlaps(safeTarget.targetBounds, ScreenRect(610, 215, 690, 285)))
    }

    @Test fun rowTapExcludesNonClickableBadgeStripAndGreenOnlineDotInsideAvatar() {
        val badgeBounds = ScreenRect(164, 240, 352, 272)
        val onlineDotBounds = ScreenRect(112, 300, 136, 324)
        val vipBounds = ScreenRect(400, 240, 462, 272)
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 13),
            nodes = listOf(
                node(emptyList(), bounds = ScreenRect(0, 0, 720, 1600), children = 1),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, ScreenRect(0, 150, 720, 1500), children = 1),
                node(listOf(0, 0), "com.immomo.momo:id/user_row", ScreenRect(0, 200, 720, 360), clickable = true, children = 3),
                node(listOf(0, 0, 0), "com.immomo.momo:id/userlist_item_tv_name", ScreenRect(150, 210, 330, 235), text = "目标用户"),
                node(listOf(0, 0, 1), "com.immomo.momo:id/avatar_container", ScreenRect(30, 210, 140, 320), children = 2),
                node(listOf(0, 0, 1, 0), "com.immomo.momo:id/userlist_item_iv_face", ScreenRect(30, 210, 140, 320), clickable = true),
                node(listOf(0, 0, 1, 1), "com.immomo.momo:id/img_online_status_dot", onlineDotBounds, className = "android.view.View"),
                node(listOf(0, 0, 2), "com.immomo.momo:id/userlist_item_layout_badgeContainer", badgeBounds, children = 1),
                node(listOf(0, 0, 2, 0), "com.immomo.momo:id/view_badge", badgeBounds, children = 2),
                node(listOf(0, 0, 2, 0, 0), "com.immomo.momo:id/wealth_level_badge", ScreenRect(238, 240, 352, 272), text = "财富等级1"),
                node(listOf(0, 0, 2, 0, 1), "com.immomo.momo:id/svip_badge", vipBounds)
            ),
            visitedNodeCount = 11,
            truncated = false
        )

        val target = MomoReceivedGreetingsAvatarTargetPolicy.resolveRowTarget(
            NodeTreeIndex(tree), NodePath(listOf(0, 0)), NodePath(listOf(0, 0, 0))
        )

        assertNotNull(target)
        val safeTarget = target ?: error("row safe target not resolved")
        assertEquals(listOf(0, 0), safeTarget.path.childIndices)
        assertFalse(overlaps(safeTarget.targetBounds, badgeBounds))
        assertFalse(overlaps(safeTarget.targetBounds, onlineDotBounds))
        assertFalse(overlaps(safeTarget.targetBounds, vipBounds))
        assertTrue(safeTarget.excludedBounds.contains(badgeBounds))
        assertTrue(safeTarget.excludedBounds.contains(onlineDotBounds))
        assertTrue(safeTarget.excludedBounds.contains(vipBounds))
    }

    @Test fun rejectsRowTapOnlyWhenProtectedComponentsLeaveNoMinimumSafeRectangle() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 14),
            nodes = listOf(
                node(emptyList(), bounds = ScreenRect(0, 0, 720, 1600), children = 1),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, ScreenRect(0, 150, 720, 1500), children = 1),
                node(listOf(0, 0), "com.immomo.momo:id/user_row", ScreenRect(0, 200, 720, 360), clickable = true, children = 2),
                node(listOf(0, 0, 0), "com.immomo.momo:id/userlist_item_tv_name", ScreenRect(150, 210, 330, 235), text = "目标用户"),
                node(listOf(0, 0, 1), "com.immomo.momo:id/userlist_item_layout_badgeContainer", ScreenRect(0, 200, 720, 360))
            ),
            visitedNodeCount = 5,
            truncated = false
        )

        assertNull(
            MomoReceivedGreetingsAvatarTargetPolicy.resolveRowTarget(
                NodeTreeIndex(tree), NodePath(listOf(0, 0)), NodePath(listOf(0, 0, 0))
            )
        )
    }

    @Test fun resolvesClickableContainerAncestorWhenRecognizedRowNodeIsNested() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 9),
            nodes = listOf(
                node(emptyList(), bounds = ScreenRect(0, 0, 720, 1600), children = 1),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, ScreenRect(0, 150, 720, 1500), children = 1),
                node(listOf(0, 0), "com.immomo.momo:id/user_row", ScreenRect(0, 200, 720, 360), clickable = true, children = 2),
                node(listOf(0, 0, 0), "com.immomo.momo:id/row_content", ScreenRect(0, 200, 720, 360), children = 1),
                node(listOf(0, 0, 0, 0), "com.immomo.momo:id/userlist_item_tv_name", ScreenRect(160, 220, 340, 260), text = "小雨"),
                node(listOf(0, 0, 1), "com.immomo.momo:id/userlist_item_iv_face", ScreenRect(24, 210, 134, 320))
            ),
            visitedNodeCount = 6,
            truncated = false
        )
        val target = MomoReceivedGreetingsAvatarTargetPolicy.resolveRowTarget(
            NodeTreeIndex(tree), NodePath(listOf(0, 0, 0)), NodePath(listOf(0, 0, 0, 0))
        )
        assertNotNull(target)
        val safeTarget = target ?: error("row safe target not resolved")
        assertEquals(listOf(0, 0), safeTarget.path.childIndices)
        assertTrue(overlaps(safeTarget.targetBounds, ScreenRect(24, 210, 134, 320)))
    }

    @Test fun secondPhaseRowTapKeepsIdlessImageInsideRecognizedAvatarContainerEligible() {
        val avatarBounds = ScreenRect(20, 210, 132, 322)
        val avatarImageBounds = ScreenRect(44, 234, 108, 298)
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 12),
            nodes = listOf(
                node(emptyList(), bounds = ScreenRect(0, 0, 720, 1600), children = 1),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, ScreenRect(0, 150, 720, 1500), children = 1),
                node(listOf(0, 0), "com.immomo.momo:id/user_row", ScreenRect(0, 200, 720, 360), clickable = true, children = 3),
                node(listOf(0, 0, 0), "com.immomo.momo:id/userlist_item_tv_name", ScreenRect(150, 220, 330, 260), text = "小雨"),
                node(listOf(0, 0, 1), "com.immomo.momo:id/userlist_item_iv_face", avatarBounds, children = 1),
                node(listOf(0, 0, 1, 0), "", avatarImageBounds, className = "android.widget.ImageView"),
                node(listOf(0, 0, 2), "com.immomo.momo:id/green_widget", ScreenRect(620, 215, 690, 285), clickable = true)
            ),
            visitedNodeCount = 7,
            truncated = false
        )

        val target = MomoReceivedGreetingsAvatarTargetPolicy.resolveRowTarget(
            NodeTreeIndex(tree), NodePath(listOf(0, 0)), NodePath(listOf(0, 0, 0))
        )

        assertNotNull(target)
        val safeTarget = target ?: error("row safe target not resolved")
        assertTrue(overlaps(safeTarget.targetBounds, avatarImageBounds))
        assertFalse(overlaps(safeTarget.targetBounds, ScreenRect(620, 215, 690, 285)))
    }

    @Test fun refusesRowTapWhenNoClickableRowContainerExists() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 10),
            nodes = listOf(
                node(emptyList(), bounds = ScreenRect(0, 0, 720, 1600), children = 1),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, ScreenRect(0, 150, 720, 1500), children = 1),
                node(listOf(0, 0), "com.immomo.momo:id/user_row", ScreenRect(0, 200, 720, 360), children = 1),
                node(listOf(0, 0, 0), "com.immomo.momo:id/userlist_item_tv_name", ScreenRect(150, 210, 330, 250), text = "小雨")
            ),
            visitedNodeCount = 4,
            truncated = false
        )
        assertNull(
            MomoReceivedGreetingsAvatarTargetPolicy.resolveRowTarget(
                NodeTreeIndex(tree), NodePath(listOf(0, 0)), NodePath(listOf(0, 0, 0))
            )
        )
    }

    @Test fun compactImageShortcutWithoutIdOrClickableFlagIsExcluded() {
        val tree = AccessibilityTreeSnapshot(
            window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 11),
            nodes = listOf(
                node(emptyList(), bounds = ScreenRect(0, 0, 720, 1600), children = 1),
                node(listOf(0), MomoSayHiPageContract.LIST_VIEW_ID, ScreenRect(0, 150, 720, 1500), children = 1),
                node(listOf(0, 0), "com.immomo.momo:id/user_row", ScreenRect(0, 200, 720, 360), clickable = true, children = 2),
                node(listOf(0, 0, 0), "com.immomo.momo:id/userlist_item_tv_name", ScreenRect(150, 210, 330, 250), text = "小雨"),
                node(listOf(0, 0, 1), "", ScreenRect(340, 215, 366, 241), className = "android.widget.ImageView")
            ),
            visitedNodeCount = 5,
            truncated = false
        )
        val target = MomoReceivedGreetingsAvatarTargetPolicy.resolveRowTarget(
            NodeTreeIndex(tree), NodePath(listOf(0, 0)), NodePath(listOf(0, 0, 0))
        )
        assertNotNull(target)
        val safeTarget = target ?: error("row safe target not resolved")
        assertFalse(overlaps(safeTarget.targetBounds, ScreenRect(340, 215, 366, 241)))
    }

    private fun overlaps(first: ScreenRect, second: ScreenRect): Boolean =
        first.left < second.right && first.right > second.left &&
            first.top < second.bottom && first.bottom > second.top

}

class MomoSayHiCardListTapPolicyTest {
    @Test
    fun acceptsOnlyClickableCloseContainerWithExactListLabel() =
        MomoReceivedGreetingsProtectionTest.CardListTargetFixture().acceptsOnlyClickableCloseContainerWithExactListLabel()

    @Test
    fun rejectsMissingOrAmbiguousListLabel() =
        MomoReceivedGreetingsProtectionTest.CardListTargetFixture().rejectsMissingOrAmbiguousListLabel()

    @Test
    fun rejectsNonClickableOrDuplicateCloseContainer() =
        MomoReceivedGreetingsProtectionTest.CardListTargetFixture().rejectsNonClickableOrDuplicateCloseContainer()

    @Test
    fun requiresCardStructureAndSafeBoundsRegardlessOfActivity() =
        MomoReceivedGreetingsProtectionTest.CardListTargetFixture().requiresCardStructureAndSafeBoundsRegardlessOfActivity()

    @Test
    fun requiresTwoFreshSnapshotsToPreserveSameTargetGeometry() =
        MomoReceivedGreetingsProtectionTest.CardListTargetFixture().requiresTwoFreshSnapshotsToPreserveSameTargetGeometry()
}

class MomoReceivedGreetingsIdentityFingerprintPolicyTest {
    @Test
    fun contactIdHashIsStableAndNormalizesSurroundingWhitespace() {
        val first = MomoReceivedGreetingsIdentityFingerprintPolicy.contactIdHash("platform-user-123")
        val second = MomoReceivedGreetingsIdentityFingerprintPolicy.contactIdHash("  platform-user-123  ")

        assertEquals(first, second)
        assertEquals(64, first.length)
        assertTrue(first.matches(Regex("[0-9a-f]{64}")))
        assertNotEquals("platform-user-123", first)
    }

    @Test
    fun differentContactIdsProduceDifferentHashes() {
        assertNotEquals(
            MomoReceivedGreetingsIdentityFingerprintPolicy.contactIdHash("platform-user-123"),
            MomoReceivedGreetingsIdentityFingerprintPolicy.contactIdHash("platform-user-124")
        )
    }
}

class MomoReturnStabilityConfirmationPolicyTest {
    private val policy = MomoReturnStabilityConfirmationPolicy(
        requiredStableSamples = 2,
        minimumSampleSpacingMs = 500L
    )

    @Test
    fun confirmsOnlyAfterTwoFreshSamplesOfSameWindowGeneration() {
        assertFalse(policy.observe("list:window-7:generation-12", 1_000L))
        assertEquals(1, policy.stableSampleCount)

        assertTrue(policy.observe("list:window-7:generation-12", 1_750L))
        assertEquals(2, policy.stableSampleCount)
    }


    @Test
    fun missingEvidenceResetsConfirmation() {
        assertFalse(policy.observe("list:window-7:generation-12", 1_000L))
        assertFalse(policy.observe(null, 1_750L))
        assertEquals(0, policy.stableSampleCount)
        assertFalse(policy.observe("list:window-7:generation-12", 2_500L))
    }

    @Test
    fun observationsTooCloseTogetherCannotConfirmReturn() {
        assertFalse(policy.observe("list:window-7:generation-12", 1_000L))
        assertFalse(policy.observe("list:window-7:generation-12", 1_200L))
        assertEquals(1, policy.stableSampleCount)
        assertTrue(policy.observe("list:window-7:generation-12", 1_800L))
    }


    @Test
    fun durableSendAndVerifiedReturnRemainSeparateAcrossInterruptedBack() {
        val storage = object : com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnRepository {
            val saved = LinkedHashMap<String, com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnRecord>()
            override fun loadAll() = saved.values.toList()
            override fun save(
                record: com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnRecord
            ): Boolean {
                saved[record.rowKeyHash] = record
                return true
            }
        }
        val journal = com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnJournal(storage)
        assertTrue(journal.recordConfirmedSend("row-hash", "contact-hash", "send-hash"))

        val afterProcessRestart = com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnJournal(storage)
        val returnCheck = MomoReturnStabilityConfirmationPolicy()
        assertEquals(
            com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnPhase.SEND_CONFIRMED,
            afterProcessRestart.findByRow("row-hash")?.phase
        )
        assertFalse(returnCheck.observe("list:window-7:gen-12", 1_000L))
        assertEquals(1, afterProcessRestart.pendingReturns().size)
        assertFalse(returnCheck.observe("list:window-8:gen-12", 1_800L))
        assertEquals(1, afterProcessRestart.pendingReturns().size)
        assertTrue(returnCheck.observe("list:window-8:gen-12", 2_400L))
        assertTrue(afterProcessRestart.confirmVerifiedReturn("row-hash", "contact-hash"))
        assertEquals(
            com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnPhase.RETURN_VERIFIED,
            journal.findByRow("row-hash")?.phase
        )
        assertTrue(afterProcessRestart.pendingReturns().isEmpty())
        assertTrue(afterProcessRestart.hasConfirmedSendForContact("contact-hash"))
    }

}

class MomoSayHiListSnapshotCoordinatorTest {


    @Test
    fun scheduledInspectionWaitsForGestureAndThenReacquiresFreshSnapshot() {
        val scheduler = FakeScheduler()
        val navigationRelevant = true
        val gestureBusy = false
        var nowElapsedMs = 1_000L
        var inspections = 0
        var freshBeforeInspection = 0
        val policy = MomoSayHiListSnapshotRecoveryPolicy(sampleDelayMs = { it.first })
        policy.tryBeginGesture(nowElapsedMs)
        policy.onGestureFinished(nowElapsedMs)
        val coordinator = MomoSayHiListSnapshotCoordinator(
            recoveryPolicy = policy,
            isNavigationRelevant = { navigationRelevant },
            isGestureBusy = { gestureBusy },
            beforeFreshInspection = { freshBeforeInspection++ },
            inspectFreshSnapshot = { inspections++ },
            onLog = {},
            scheduleReadOnlyObservation = scheduler::schedule,
            currentGeneration = { 1L },
            currentLease = { null },
            elapsedRealtimeMs = { nowElapsedMs }
        )

        coordinator.scheduleInspection(100L, "TEST", retry = true)
        coordinator.scheduleInspection(200L, "DUPLICATE", retry = false)
        assertTrue(coordinator.isPending)
        assertEquals(1, scheduler.scheduled.size)
        assertEquals(100L, scheduler.scheduled.single().delayMs)

        scheduler.runNext()
        assertEquals(250L, scheduler.scheduled.single().delayMs)
        assertEquals(0, inspections)

        nowElapsedMs += 250L
        scheduler.runNext()
        assertEquals(1, inspections)
        assertEquals(1, freshBeforeInspection)
        assertFalse(coordinator.isPending)
    }

    @Test
    fun incompleteTargetedSnapshotEnablesFullWindowFallbackAfterSecondRetry() {
        val scheduler = FakeScheduler()
        val logs = mutableListOf<String>()
        val policy = MomoSayHiListSnapshotRecoveryPolicy(sampleDelayMs = { it.first })
        val coordinator = MomoSayHiListSnapshotCoordinator(
            recoveryPolicy = policy,
            isNavigationRelevant = { true },
            isGestureBusy = { false },
            beforeFreshInspection = {},
            inspectFreshSnapshot = {},
            onLog = logs::add,
            scheduleReadOnlyObservation = scheduler::schedule,
            currentGeneration = { 1L },
            currentLease = { null },
            elapsedRealtimeMs = { 0L }
        )

        coordinator.handleIncompleteSnapshot("window-a", "SUBTREE_TRUNCATED", 100, true)
        assertFalse(coordinator.forceFullListSnapshot)
        coordinator.handleIncompleteSnapshot("window-a", "SUBTREE_TRUNCATED", 100, true)

        assertTrue(coordinator.forceFullListSnapshot)
        assertEquals(1, scheduler.scheduled.size)
        assertTrue(logs.last().contains("ACTIVE_WINDOW_FALLBACK"))
    }

    @Test
    fun resetCancelsPendingTaskAndClearsFallbackAndPolicyState() {
        val scheduler = FakeScheduler()
        val policy = MomoSayHiListSnapshotRecoveryPolicy(sampleDelayMs = { it.first })
        policy.onSnapshotIncomplete("window-a")
        val coordinator = MomoSayHiListSnapshotCoordinator(
            recoveryPolicy = policy,
            isNavigationRelevant = { true },
            isGestureBusy = { false },
            beforeFreshInspection = {},
            inspectFreshSnapshot = {},
            onLog = {},
            scheduleReadOnlyObservation = scheduler::schedule,
            currentGeneration = { 1L },
            currentLease = { null },
            elapsedRealtimeMs = { 0L }
        )
        coordinator.requestFullListFallback()
        coordinator.scheduleInspection(100L, "TEST", retry = true)
        val pending = scheduler.scheduled.single().task

        coordinator.reset()

        assertTrue(scheduler.removed.single() === pending)
        assertTrue(scheduler.scheduled.isEmpty())
        assertFalse(coordinator.isPending)
        assertFalse(coordinator.forceFullListSnapshot)
        assertEquals(0, policy.retryAttemptCount())
    }

    @Test
    fun delayedListRetryDoesNotScanChatAndCanRestartOnListReturn() {
        val scheduler = FakeScheduler()
        var listNavigationRelevant = true
        var inspections = 0
        val policy = MomoSayHiListSnapshotRecoveryPolicy(sampleDelayMs = { it.first })
        val coordinator = MomoSayHiListSnapshotCoordinator(
            recoveryPolicy = policy,
            isNavigationRelevant = { listNavigationRelevant },
            isGestureBusy = { false },
            beforeFreshInspection = {},
            inspectFreshSnapshot = { inspections++ },
            onLog = {},
            scheduleReadOnlyObservation = scheduler::schedule,
            currentGeneration = { 1L },
            currentLease = { null },
            elapsedRealtimeMs = { 1_000L }
        )
        coordinator.handleIncompleteSnapshot("list-window", "LIST_INCOMPLETE", 0, false)
        assertEquals(1, policy.retryAttemptCount())
        listNavigationRelevant = false
        scheduler.runNext()
        assertEquals(0, inspections)
        assertFalse(coordinator.isPending)
        assertEquals(1, policy.retryAttemptCount())
        coordinator.scheduleInspection(500L, "CHAT_EVENT", retry = false)
        assertTrue(scheduler.scheduled.isEmpty())

        listNavigationRelevant = true
        coordinator.scheduleInspection(500L, "LIST_RETURN", retry = false)
        scheduler.runNext()
        assertEquals(1, inspections)
        assertFalse(coordinator.isPending)
    }



}

class MomoSayHiListSnapshotRecoveryPolicyTest {
    @Test
    fun snapshotLeaseAndGestureReservationAreMutuallyExclusive() {
        val policy = MomoSayHiListSnapshotRecoveryPolicy(sampleDelayMs = { it.first })

        assertEquals(
            MomoSayHiListSnapshotRecoveryPolicy.SnapshotAdmission.Acquired,
            policy.tryBeginSnapshot(nowElapsedMs = 1_000L)
        )
        assertTrue(!policy.tryBeginGesture(1_001L))
        assertEquals(
            MomoSayHiListSnapshotRecoveryPolicy.SnapshotAdmission.SnapshotInFlight,
            policy.tryBeginSnapshot(1_002L)
        )

        policy.onSnapshotReadFinished()
        assertTrue(policy.tryBeginGesture(1_003L))
        assertEquals(
            MomoSayHiListSnapshotRecoveryPolicy.SnapshotAdmission.GestureInFlight,
            policy.tryBeginSnapshot(1_004L)
        )
    }

    @Test
    fun gestureTerminalStartsQuietWindowBeforeNextSnapshotOrGesture() {
        val policy = MomoSayHiListSnapshotRecoveryPolicy(
            postGestureSettleRangeMs = 250L..420L,
            sampleDelayMs = { it.first }
        )

        assertTrue(policy.tryBeginGesture(10_000L))
        assertEquals(250L, policy.onGestureFinished(nowElapsedMs = 10_100L))
        assertEquals(
            MomoSayHiListSnapshotRecoveryPolicy.SnapshotAdmission.Settling(250L),
            policy.tryBeginSnapshot(10_100L)
        )
        assertFalse(policy.tryBeginGesture(10_349L))
        assertEquals(
            MomoSayHiListSnapshotRecoveryPolicy.SnapshotAdmission.Acquired,
            policy.tryBeginSnapshot(10_350L)
        )
    }

    @Test
    fun incompleteSnapshotsContinueAtTheLowFrequencyCeiling() {
        val policy = MomoSayHiListSnapshotRecoveryPolicy(sampleDelayMs = { it.first })

        assertEquals(
            MomoSayHiListSnapshotRecoveryPolicy.IncompleteSnapshotDecision.Retry(1, Int.MAX_VALUE, 500L),
            policy.onSnapshotIncomplete("window-1")
        )
        assertEquals(
            MomoSayHiListSnapshotRecoveryPolicy.IncompleteSnapshotDecision.Retry(2, Int.MAX_VALUE, 1_000L),
            policy.onSnapshotIncomplete("window-1")
        )
        assertEquals(
            MomoSayHiListSnapshotRecoveryPolicy.IncompleteSnapshotDecision.Retry(3, Int.MAX_VALUE, 2_000L),
            policy.onSnapshotIncomplete("window-1")
        )
        assertEquals(
            MomoSayHiListSnapshotRecoveryPolicy.IncompleteSnapshotDecision.Retry(4, Int.MAX_VALUE, 5_000L),
            policy.onSnapshotIncomplete("window-1")
        )
    }

    @Test
    fun successfulSnapshotResetsRetryBudgetAndNewWindowIsIndependent() {
        val policy = MomoSayHiListSnapshotRecoveryPolicy(sampleDelayMs = { it.first })
        policy.onSnapshotIncomplete("window-1")
        policy.onSnapshotIncomplete("window-1")
        policy.onSnapshotComplete("window-1")

        assertEquals(0, policy.retryAttemptCount())
        assertEquals(
            MomoSayHiListSnapshotRecoveryPolicy.IncompleteSnapshotDecision.Retry(1, Int.MAX_VALUE, 500L),
            policy.onSnapshotIncomplete("window-1")
        )
        repeat(10) { attempt ->
            val expectedDelay = listOf(500L, 1_000L, 2_000L, 5_000L, 10_000L, 30_000L)[attempt.coerceAtMost(5)]
            assertEquals(
                MomoSayHiListSnapshotRecoveryPolicy.IncompleteSnapshotDecision.Retry(attempt + 1, Int.MAX_VALUE, expectedDelay),
                policy.onSnapshotIncomplete("window-2")
            )
        }
        assertEquals(10, policy.retryAttemptCount())
    }

    @Test
    fun resetReleasesSnapshotAndGestureReservations() {
        val policy = MomoSayHiListSnapshotRecoveryPolicy(sampleDelayMs = { it.first })
        assertEquals(
            MomoSayHiListSnapshotRecoveryPolicy.SnapshotAdmission.Acquired,
            policy.tryBeginSnapshot(0L)
        )
        policy.reset()
        assertTrue(policy.tryBeginGesture(0L))
        policy.reset()
        assertEquals(
            MomoSayHiListSnapshotRecoveryPolicy.SnapshotAdmission.Acquired,
            policy.tryBeginSnapshot(0L)
        )
    }

    @Test
    fun deferredGestureReleasesReservationWithoutConsumingSettleOrFailureState() {
        val policy = MomoSayHiListSnapshotRecoveryPolicy(
            postGestureSettleRangeMs = 250L..420L,
            sampleDelayMs = { it.first }
        )
        assertTrue(policy.tryBeginGesture(10_000L))

        policy.onGestureDeferred()

        assertEquals(0L, policy.remainingSettleMs(10_000L))
        assertEquals(
            MomoSayHiListSnapshotRecoveryPolicy.SnapshotAdmission.Acquired,
            policy.tryBeginSnapshot(10_000L)
        )
    }
    @Test
    fun recoveryNeverExhaustsByRetryCountAndCompleteSnapshotResetsIt() {
        val policy = MomoSayHiListSnapshotRecoveryPolicy(sampleDelayMs = { it.first })
        val expectedRetryDelaysMs = listOf(500L, 1_000L, 2_000L, 5_000L, 10_000L, 30_000L)
        repeat(expectedRetryDelaysMs.size) { attempt ->
            assertEquals(
                MomoSayHiListSnapshotRecoveryPolicy.IncompleteSnapshotDecision.Retry(
                    attempt + 1,
                    Int.MAX_VALUE,
                    expectedRetryDelaysMs[attempt]
                ),
                policy.onSnapshotIncomplete("window-1")
            )
        }
        assertEquals(6, policy.retryAttemptCount())
        assertEquals(
            MomoSayHiListSnapshotRecoveryPolicy.IncompleteSnapshotDecision.Retry(7, Int.MAX_VALUE, 30_000L),
            policy.onSnapshotIncomplete("window-1")
        )
        assertEquals(7, policy.retryAttemptCount())
        assertEquals(
            MomoSayHiListSnapshotRecoveryPolicy.IncompleteSnapshotDecision.Retry(1, Int.MAX_VALUE, 500L),
            policy.onSnapshotIncomplete("window-2")
        )

        policy.onSnapshotComplete("window-1")
        assertEquals(0, policy.retryAttemptCount())
        assertEquals(
            MomoSayHiListSnapshotRecoveryPolicy.IncompleteSnapshotDecision.Retry(1, Int.MAX_VALUE, 500L),
            policy.onSnapshotIncomplete("window-1")
        )
    }

}

class MomoNavigationEvidenceInspectorTest {
    private val inspector = MomoNavigationEvidenceInspector(
            entryLabelTokens = MomoReceivedGreetingsNavigationEvidencePolicy.entryLabelTokens,
            relatedLabelTokens = MomoReceivedGreetingsNavigationEvidencePolicy.relatedLabelTokens,
            toggleLabelTokens = MomoInterceptionRecoveryPolicy.navigationToggleLabelTokens
        )

    @Test
    fun receivedGreetingsLabelKeepsItsPathAndReportsClickableAncestorWithoutClicking() {
        val tree = tree(
            node(
                path = listOf(0), className = "android.widget.FrameLayout",
                viewId = "com.immomo.momo:id/entry_container", bounds = rect(0, 0, 500, 240),
                clickable = true
            ),
            node(
                path = listOf(0, 0), className = "android.widget.TextView",
                viewId = "com.immomo.momo:id/entry_title", text = "收到的招呼",
                bounds = rect(40, 60, 280, 120)
            )
        )

        val evidence = inspector.inspect(tree, screenWidth = 1_000, screenHeight = 2_000)
        val entry = evidence.entryTargets.single()

        assertEquals(listOf(0, 0), entry.path)
        assertEquals(listOf(0), entry.clickableAncestorPath)
        assertEquals("com.immomo.momo:id/entry_container", entry.clickableAncestorViewId)
        assertTrue(entry.hasEntryLabel)
        assertFalse(entry.clickable)
    }

    @Test
    fun topRightClickableActionIsReportedAsEvidenceOnly() {
        val tree = tree(
            node(
                path = listOf(0), className = "android.widget.ImageButton",
                viewId = "com.immomo.momo:id/action_list", bounds = rect(920, 48, 984, 112),
                clickable = true
            )
        )

        val evidence = inspector.inspect(tree, screenWidth = 1_000, screenHeight = 2_000)
        val action = evidence.topRightActionTargets.single()

        assertEquals("com.immomo.momo:id/action_list", action.viewId)
        assertEquals(listOf(0), action.clickableAncestorPath)
        assertFalse(action.hasEntryLabel)
    }

    @Test
    fun interceptionSwitchIsAssociatedOnlyWithItsLocalLabelContainer() {
        val tree = tree(
            node(
                path = listOf(2, 3), className = "android.widget.LinearLayout",
                viewId = "com.immomo.momo:id/intercept_row", bounds = rect(20, 500, 980, 620)
            ),
            node(
                path = listOf(2, 3, 0), className = "android.widget.TextView",
                viewId = "com.immomo.momo:id/intercept_title", text = "消息拦截",
                bounds = rect(40, 520, 500, 580)
            ),
            node(
                path = listOf(2, 3, 1), className = "android.widget.Switch",
                viewId = "com.immomo.momo:id/intercept_switch", bounds = rect(840, 520, 940, 590),
                checkable = true, checked = true, clickable = true
            ),
            node(
                path = listOf(5, 0), className = "android.widget.Switch",
                viewId = "com.immomo.momo:id/unrelated_switch", bounds = rect(840, 800, 940, 870),
                checkable = true, checked = false, clickable = true
            )
        )

        val evidence = inspector.inspect(tree, screenWidth = 1_000, screenHeight = 2_000)
        val related = evidence.toggleTargets.single { it.viewId.endsWith("intercept_switch") }
        val unrelated = evidence.toggleTargets.single { it.viewId.endsWith("unrelated_switch") }

        assertEquals(1, evidence.toggleLabelNodeCount)
        assertTrue(related.relatedToToggleLabel)
        assertTrue(related.checked)
        assertFalse(unrelated.relatedToToggleLabel)
    }

    @Test
    fun hiddenOrInvalidEntryNodesAreIgnored() {
        val tree = tree(
            node(
                path = listOf(0), className = "android.widget.TextView",
                viewId = "hidden_entry", text = "收到的招呼", bounds = rect(0, 0, 200, 50),
                visible = false
            ),
            node(
                path = listOf(1), className = "android.widget.TextView",
                viewId = "invalid_entry", text = "收到的招呼", bounds = rect(0, 0, 0, 0)
            )
        )

        val evidence = inspector.inspect(tree, screenWidth = 1_000, screenHeight = 2_000)

        assertEquals(1, evidence.entryTargets.size)
        assertTrue(evidence.entryTargets.single().bounds.isEmpty)
        assertNull(evidence.entryTargets.single().clickableAncestorPath)
        assertTrue(evidence.topRightActionTargets.isEmpty())
        assertTrue(evidence.toggleTargets.isEmpty())
    }

    private fun tree(vararg nodes: AccessibilityNodeSnapshot) = AccessibilityTreeSnapshot(
        window = WindowRef("com.immomo.momo", "MomoTestActivity", 1L),
        nodes = nodes.toList(),
        visitedNodeCount = nodes.size,
        truncated = false
    )

    private fun node(
        path: List<Int>,
        className: String,
        viewId: String,
        bounds: ScreenRect,
        text: String? = null,
        contentDescription: String? = null,
        visible: Boolean = true,
        enabled: Boolean = true,
        checkable: Boolean = false,
        checked: Boolean = false,
        clickable: Boolean = false,
        childCount: Int = 0
    ) = AccessibilityNodeSnapshot(
        path = NodePath(path),
        className = className,
        viewId = viewId,
        text = text,
        contentDescription = contentDescription,
        bounds = bounds,
        visible = visible,
        enabled = enabled,
        checkable = checkable,
        checked = checked,
        clickable = clickable,
        longClickable = false,
        scrollable = false,
        editable = false,
        selected = false,
        focused = false,
        childCount = childCount
    )

    private fun rect(left: Int, top: Int, right: Int, bottom: Int) =
        ScreenRect(left, top, right, bottom)
}

class MomoSayHiNavigationFlowControllerTest {
    private val controller = MomoSayHiNavigationFlowController(
        requiredStableSamples = 2,
        minimumStableSampleIntervalMs = 250L
    )


    @Test
    fun pendingEntryTapDefersMainActivityIdentityCheckUntilProfileCardArrives() {
        controller.beginEntryNavigation()

        assertTrue(
            controller.shouldAwaitProfileCardEvidence(
                cardStructureConfirmed = false,
                entryTapPending = true
            )
        )
        assertEquals(MomoSayHiNavigationPhase.WAITING_FOR_PROFILE_CARD, controller.phase)
    }

    @Test
    fun intermediateListHostAndUnknownActivityAreAllowedDuringPendingNavigation() {
        controller.beginEntryNavigation()
        assertTrue(controller.isWaitingForCard())
        assertFalse(controller.isReceivedListConfirmed())
        assertEquals(MomoSayHiNavigationPhase.WAITING_FOR_PROFILE_CARD, controller.phase)

        assertTrue(
            controller.shouldAwaitProfileCardEvidence(
                cardStructureConfirmed = false,
                entryTapPending = true
            )
        )
        assertTrue(
            controller.shouldAwaitProfileCardEvidence(
                cardStructureConfirmed = false,
                entryTapPending = true
            )
        )
        assertFalse(
            controller.shouldAwaitProfileCardEvidence(
                cardStructureConfirmed = true,
                entryTapPending = true
            )
        )
        assertFalse(
            controller.shouldAwaitProfileCardEvidence(
                cardStructureConfirmed = false,
                entryTapPending = false
            )
        )
    }

    @Test
    fun entryNavigationWaitIsDisabledAfterControllerLeavesWaitingForCardPhase() {
        controller.beginEntryNavigation()
        assertFalse(controller.observeStableCardTarget("card-window", "close/list", 1_000L))
        assertTrue(controller.observeStableCardTarget("card-window", "close/list", 1_300L))

        assertFalse(
            controller.shouldAwaitProfileCardEvidence(
                cardStructureConfirmed = false,
                entryTapPending = true
            )
        )
    }

    @Test
    fun cardTargetMustRemainStableAcrossSpacedSnapshotsBeforeTapCanBeSubmitted() {
        // Keep the short-interval case and the historical fully spaced case.
        // Otherwise an insufficient interval could mask a missing window/target reset.
        for (samples in listOf(
            listOf(900L, 1_000L, 1_100L, 1_400L),
            listOf(1_000L, 1_300L, 1_600L, 1_900L)
        )) {
            val changedTargetController = MomoSayHiNavigationFlowController(
                requiredStableSamples = 2,
                minimumStableSampleIntervalMs = 250L
            )
            changedTargetController.beginEntryNavigation()
            assertFalse(changedTargetController.observeStableCardTarget("card-window-a", "target-a", samples[0]))
            assertFalse(changedTargetController.observeStableCardTarget("card-window-b", "target-a", samples[1]))
            assertFalse(changedTargetController.observeStableCardTarget("card-window-b", "target-b", samples[2]))
            assertTrue(changedTargetController.observeStableCardTarget("card-window-b", "target-b", samples[3]))
        }

        controller.beginEntryNavigation()

        assertFalse(controller.observeStableCardTarget("card-window", "close/list@10,20", 1_000L))
        assertFalse(controller.observeStableCardTarget("card-window", "close/list@10,20", 1_120L))
        assertTrue(controller.observeStableCardTarget("card-window", "close/list@10,20", 1_260L))
        assertFalse(controller.markCardListTapSubmitted("card-command", "wrong-window", "close/list@10,20"))
        assertFalse(controller.markCardListTapSubmitted("card-command", "card-window", "wrong-target"))
        assertTrue(controller.markCardListTapSubmitted("card-command", "card-window", "close/list@10,20"))
        assertEquals(MomoSayHiNavigationPhase.WAITING_FOR_RECEIVED_LIST, controller.phase)
        assertTrue(controller.ownsCardListRequest("card-command", "card-window", "close/list@10,20"))
        assertFalse(controller.ownsCardListRequest("other-command", "card-window", "close/list@10,20"))
        assertFalse(controller.ownsCardListRequest("card-command", "other-window", "close/list@10,20"))
        assertFalse(controller.ownsCardListRequest("card-command", "card-window", "other-target"))
        controller.finishCardListRequest("other-command")
        assertTrue(controller.ownsCardListRequest("card-command", "card-window", "close/list@10,20"))
        controller.finishCardListRequest("card-command")
        assertFalse(controller.ownsCardListRequest("card-command", "card-window", "close/list@10,20"))
    }



    @Test
    fun failedCardTapRequiresFreshCardEvidenceBeforeRetry() {
        controller.beginEntryNavigation()
        assertFalse(controller.observeStableCardTarget("card-window", "close/list", 1_000L))
        assertTrue(controller.observeStableCardTarget("card-window", "close/list", 1_300L))
        assertTrue(controller.markCardListTapSubmitted("card-command", "card-window", "close/list"))

        controller.markCardListTapFailed()
        assertEquals(MomoSayHiNavigationPhase.STABILIZING_PROFILE_CARD, controller.phase)
        assertFalse(controller.observeStableCardTarget("card-window", "close/list", 1_600L))
        assertTrue(controller.observeStableCardTarget("card-window", "close/list", 1_900L))
    }

    @Test
    fun confirmedOrAwaitingReceivedListUsesDedicatedInspectorInsteadOfGenericChatWalker() {
        val controller = MomoSayHiNavigationFlowController()
        controller.beginEntryNavigation()
        assertFalse(controller.shouldUseDedicatedReceivedListInspector(false))
        assertFalse(controller.observeStableReceivedList("list-window", "list@0,100", 1_000L))
        assertFalse(controller.isReceivedListConfirmed())

        assertFalse(controller.observeStableCardTarget("card-window", "close/list", 1_100L))
        assertFalse(controller.shouldUseDedicatedReceivedListInspector(false))
        assertTrue(controller.observeStableCardTarget("card-window", "close/list", 1_400L))
        assertTrue(controller.markCardListTapSubmitted("card-command", "card-window", "close/list"))
        assertTrue(controller.shouldUseDedicatedReceivedListInspector(true))
        assertFalse(controller.shouldUseDedicatedReceivedListInspector(false))

        assertFalse(controller.observeStableReceivedList("list-window", "list@0,100", 1_500L))
        assertFalse(controller.isReceivedListConfirmed())
        assertTrue(controller.observeStableReceivedList("list-window", "list@0,100", 1_800L))
        assertTrue(controller.isReceivedListConfirmed())
        assertTrue(controller.shouldUseDedicatedReceivedListInspector(true))
        assertFalse(controller.shouldUseDedicatedReceivedListInspector(false))
    }

    @Test
    fun manuallyOpenedListCanBeConfirmedWithoutProfileCardNavigation() {
        assertEquals(MomoSayHiNavigationPhase.IDLE, controller.phase)
        assertFalse(controller.isReceivedListConfirmed())

        assertFalse(
            controller.observeStableManuallyOpenedReceivedList(
                windowKey = "manual-window",
                listSignature = "listview@0,100",
                capturedAtMs = 1_000L
            )
        )
        assertTrue(controller.isManuallyStabilizingReceivedList())
        assertTrue(controller.shouldUseDedicatedReceivedListInspector(true))

        assertTrue(
            controller.observeStableManuallyOpenedReceivedList(
                windowKey = "manual-window",
                listSignature = "listview@0,100",
                capturedAtMs = 1_300L
            )
        )
        assertTrue(controller.isReceivedListConfirmed())
        assertEquals(MomoSayHiNavigationPhase.RECEIVED_LIST_CONFIRMED, controller.phase)
    }

    @Test
    fun manualListStabilityRestartsWhenWindowOrListSignatureChanges() {
        assertFalse(controller.observeStableManuallyOpenedReceivedList("window-a", "list-a", 1_000L))
        assertFalse(controller.observeStableManuallyOpenedReceivedList("window-b", "list-a", 1_300L))
        assertFalse(controller.isReceivedListConfirmed())
        assertFalse(controller.observeStableManuallyOpenedReceivedList("window-b", "list-b", 1_600L))
        assertTrue(controller.observeStableManuallyOpenedReceivedList("window-b", "list-b", 1_900L))
        assertTrue(controller.isReceivedListConfirmed())
    }

    @Test
    fun entryStabilityResultSeparatesWaitingFromInactiveObservation() {
        assertEquals(
            EntryTargetStabilityResult.NOT_LOCATING_ENTRY,
            controller.observeStableEntryTarget("window", "entry", 1_000L)
        )

        controller.beginEntrySearch()
        assertEquals(
            EntryTargetStabilityResult.WAITING_FOR_STABLE_SAMPLE,
            controller.observeStableEntryTarget("window", "entry", 2_000L)
        )
        assertEquals(
            EntryTargetStabilityResult.STABLE,
            controller.observeStableEntryTarget("window", "entry", 2_250L)
        )
    }


}

class MomoSayHiNicknameClickHitPolicyTest {
    private val nicknameBounds = ScreenRect(170, 710, 300, 750)

    private fun assertNicknameRejected(
        sourceId: String?, description: String?, bounds: ScreenRect,
        clickable: Boolean, expectedReason: String
    ) {
        val result = MomoSayHiNicknameClickHitPolicy.evaluate(
            nicknameBounds, sourceId, description, bounds, clickable
        )
        assertEquals(expectedReason, (result as MomoSayHiNicknameClickHitResult.Rejected).reason)
    }

    @Test
    fun authenticationIconIsRejectedEvenWhenItsBoundsOverlapNickname() {
        val result = MomoSayHiNicknameClickHitPolicy.evaluate(
            targetBounds = nicknameBounds,
            sourceViewId = "com.immomo.momo:id/real_man_auth_icon",
            sourceContentDescription = null,
            sourceBounds = ScreenRect(200, 703, 244, 747),
            sourceClickable = true
        )
        assertTrue(result is MomoSayHiNicknameClickHitResult.Rejected)
        assertEquals(
            "INDEPENDENT_FUNCTION_CONTROL",
            (result as MomoSayHiNicknameClickHitResult.Rejected).reason
        )
    }

    @Test
    fun genericSiblingClickableControlIsRejected() {
        assertNicknameRejected("com.immomo.momo:id/row_action_icon", null, ScreenRect(295, 710, 340, 750), true, "SIBLING_CLICKABLE_CONTROL")
    }

    @Test
    fun unknownClickableControlWithNicknameSizedBoundsIsRejected() {
        assertNicknameRejected("com.immomo.momo:id/unknown_action", null, nicknameBounds, true, "SIBLING_CLICKABLE_CONTROL")
    }

    @Test
    fun nonClickableNicknameOrDelegatingRowAncestorCanBeAccepted() {
        val direct = MomoSayHiNicknameClickHitPolicy.evaluate(
            nicknameBounds, "com.immomo.momo:id/userlist_item_tv_name", null,
            nicknameBounds, false
        )
        assertTrue(direct is MomoSayHiNicknameClickHitResult.Accepted)

        val delegated = MomoSayHiNicknameClickHitPolicy.evaluate(
            nicknameBounds, "com.immomo.momo:id/user_row", null,
            ScreenRect(0, 690, 720, 790), true
        )
        assertTrue(delegated is MomoSayHiNicknameClickHitResult.Accepted)
    }

    @Test
    fun sourceOutsideNicknameIsRejected() {
        assertNicknameRejected("com.immomo.momo:id/other_action", null, ScreenRect(400, 710, 450, 750), true, "CLICK_SOURCE_OUTSIDE_NICKNAME_BOUNDS")
    }

    @Test
    fun authenticationDescriptionIsRejectedWithoutResourceId() {
        assertNicknameRejected(null, "实名认证", ScreenRect(180, 710, 260, 750), true, "INDEPENDENT_FUNCTION_CONTROL")
    }
    @Test
    fun overlappingNonClickableUnexpectedNodeIsRejected() {
        assertNicknameRejected("com.immomo.momo:id/decorative_badge", null, ScreenRect(180, 710, 250, 745), false, "UNEXPECTED_CLICK_SOURCE")
    }

    @Test
    fun onlyKnownNicknameTextNodeOrContainingClickableAncestorIsAccepted() {
        val result = MomoSayHiNicknameClickHitPolicy.evaluate(
            nicknameBounds, "com.immomo.momo:id/userlist_item_tv_name", null,
            ScreenRect(175, 715, 295, 745), false
        )
        assertTrue(result is MomoSayHiNicknameClickHitResult.Accepted)
    }

}

class MomoPlatformIdentityParserTest {
    private fun node(id: String = "", text: String?, visible: Boolean = true) =
        AccessibilityNodeSnapshot(
            path = NodePath(emptyList()), className = "android.widget.TextView", viewId = id,
            text = text, contentDescription = null, bounds = ScreenRect(0, 0, 200, 40),
            visible = visible, enabled = true, checkable = false, checked = false,
            clickable = false, longClickable = false, scrollable = false, editable = false,
            selected = false, focused = false, childCount = 0
        )

    @Test fun onlyExplicitlyLabelledMomoIdIsAccepted() {
        val result = MomoPlatformIdentityParser.parse(
            listOf(node(text = "小雨"), node(text = "陌陌号：momo_123456"), node(text = "26岁"))
        )
        assertEquals(MomoPlatformIdentityStatus.CONFIRMED, result.status)
        assertEquals("momo_123456", result.value)
    }

    @Test fun conflictingExplicitIdsAreAmbiguous() {
        val result = MomoPlatformIdentityParser.parse(
            listOf(node(text = "陌陌号：10001"), node(text = "用户ID: 10002"))
        )
        assertEquals(MomoPlatformIdentityStatus.AMBIGUOUS, result.status)
        assertNull(result.value)
        assertEquals(2, result.candidateCount)
    }

    @Test fun arbitraryNumbersAndDisplayNamesAreNotUniqueIdentityEvidence() {
        val result = MomoPlatformIdentityParser.parse(
            listOf(node(text = "小雨"), node(text = "26岁"), node(text = "0.8km"), node(text = "10001"))
        )
        assertEquals(MomoPlatformIdentityStatus.MISSING, result.status)
        assertNull(result.value)
    }

    @Test fun adjacentValueIsAcceptedOnlyAfterExplicitMomoIdLabel() {
        val result = MomoPlatformIdentityParser.parse(
            listOf(
                node(text = "陌陌号："),
                node(text = "momo_7654321"),
                node(text = "26岁")
            ).mapIndexed { index, item -> item.copy(path = NodePath(listOf(index))) }
        )
        assertEquals(MomoPlatformIdentityStatus.CONFIRMED, result.status)
        assertEquals("momo_7654321", result.value)
    }

    @Test fun adjacentNumberWithoutExplicitLabelIsNotAnIdentity() {
        val result = MomoPlatformIdentityParser.parse(
            listOf(node(text = "26岁"), node(text = "7654321"))
                .mapIndexed { index, item -> item.copy(path = NodePath(listOf(index))) }
        )
        assertEquals(MomoPlatformIdentityStatus.MISSING, result.status)
    }

    private fun structuralNode(
        path: List<Int>,
        className: String,
        id: String = "",
        text: String? = null,
        clickable: Boolean = false,
        longClickable: Boolean = false,
        childCount: Int = 0,
        visible: Boolean = true
    ) = AccessibilityNodeSnapshot(
        path = NodePath(path), className = className, viewId = id,
        text = text, contentDescription = null, bounds = ScreenRect(0, 0, 240, 48),
        visible = visible, enabled = true, checkable = false, checked = false,
        clickable = clickable, longClickable = longClickable, scrollable = false,
        editable = false, selected = false, focused = false, childCount = childCount
    )

    @Test fun numericNameTextViewIsAcceptedOnlyInObservedMomoIdRowStructure() {
        val result = MomoPlatformIdentityParser.parse(
            listOf(
                structuralNode(listOf(0), "android.widget.LinearLayout", clickable = true,
                    longClickable = true, childCount = 2),
                structuralNode(listOf(0, 0), "android.widget.ImageView", "com.immomo.momo:id/icon"),
                structuralNode(listOf(0, 1), "android.widget.TextView", "com.immomo.momo:id/name", "701402902")
            )
        )
        assertEquals(MomoPlatformIdentityStatus.CONFIRMED, result.status)
        assertEquals("701402902", result.value)
        assertEquals(1, result.candidateCount)
        assertTrue(result.source.startsWith("MOMO_PROFILE_ID_EVIDENCE:"))
    }

    @Test fun numericNameTextViewWithoutClickableIconParentIsNotAnIdentity() {
        val result = MomoPlatformIdentityParser.parse(
            listOf(
                structuralNode(listOf(0), "android.widget.LinearLayout", clickable = true,
                    longClickable = false, childCount = 2),
                structuralNode(listOf(0, 0), "android.widget.ImageView", "com.immomo.momo:id/icon"),
                structuralNode(listOf(0, 1), "android.widget.TextView", "com.immomo.momo:id/name", "701402902")
            )
        )
        assertEquals(MomoPlatformIdentityStatus.MISSING, result.status)
    }

    @Test fun numericNameTextViewWithoutIconSiblingIsNotAnIdentity() {
        val result = MomoPlatformIdentityParser.parse(
            listOf(
                structuralNode(listOf(0), "android.widget.LinearLayout", clickable = true,
                    longClickable = true, childCount = 2),
                structuralNode(listOf(0, 1), "android.widget.TextView", "com.immomo.momo:id/name", "701402902")
            )
        )
        assertEquals(MomoPlatformIdentityStatus.MISSING, result.status)
    }

    @Test fun arbitraryPageNumbersRemainUntrustedWithoutTheNameIconRowStructure() {
        val result = MomoPlatformIdentityParser.parse(
            listOf(
                node("com.immomo.momo:id/name", "175"),
                node(text = "701402902")
            )
        )
        assertEquals(MomoPlatformIdentityStatus.MISSING, result.status)
    }


    @Test fun capturedProfileIdRowWithDeepPathIsRecognizedAlongsideOtherNameFields() {
        val parentPath = listOf(0, 0, 0, 0, 0, 0, 1, 0, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 5)
        val result = MomoPlatformIdentityParser.parse(
            listOf(
                // Other profile metadata rows also use id=name, but their containers are not
                // the observed clickable + long-clickable Momo ID row.
                structuralNode(listOf(8), "android.widget.LinearLayout", clickable = false,
                    longClickable = false, childCount = 2),
                structuralNode(listOf(8, 0), "android.widget.ImageView", "com.immomo.momo:id/icon"),
                structuralNode(listOf(8, 1), "android.widget.TextView", "com.immomo.momo:id/name", "身高175cm"),
                structuralNode(parentPath, "android.widget.LinearLayout", clickable = true,
                    longClickable = true, childCount = 2),
                structuralNode(parentPath + 0, "android.widget.ImageView", "com.immomo.momo:id/icon"),
                structuralNode(parentPath + 1, "android.widget.TextView", "com.immomo.momo:id/name", "1171000256")
            )
        )
        assertEquals(MomoPlatformIdentityStatus.CONFIRMED, result.status)
        assertEquals("1171000256", result.value)
        assertEquals(1, result.candidateCount)
    }

    @Test fun observedProfileLayoutRecognizesConfirmedMomoPlatformId830936401() {
        val idRowPath = listOf(0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 6)
        val result = MomoPlatformIdentityParser.parse(
            listOf(
                // Demographic rows also use TextView[id=name], but lack the verified ID-row
                // parent contract and therefore must not become platform identity candidates.
                structuralNode(idRowPath.dropLast(1), "android.widget.LinearLayout", clickable = true,
                    longClickable = true, childCount = 2),
                structuralNode(idRowPath.dropLast(1) + 0, "android.widget.ImageView", "com.immomo.momo:id/icon"),
                structuralNode(idRowPath, "android.widget.TextView", "com.immomo.momo:id/name", "830936401"),
                structuralNode(listOf(8, 0), "android.widget.TextView", "com.immomo.momo:id/name", "身高176cm"),
                structuralNode(listOf(8, 1), "android.widget.TextView", "com.immomo.momo:id/name", "Lv29")
            )
        )

        assertEquals(MomoPlatformIdentityStatus.CONFIRMED, result.status)
        assertEquals("830936401", result.value)
        assertEquals(1, result.candidateCount)
    }

    @Test fun explicitIdResourceViewIsAcceptedButInvisibleNodeIsIgnored() {
        val visible = MomoPlatformIdentityParser.parse(
            listOf(node("com.immomo.momo:id/tv_user_id", "abc12345"))
        )
        val invisible = MomoPlatformIdentityParser.parse(
            listOf(node("com.immomo.momo:id/tv_user_id", "abc12345", visible = false))
        )
        assertEquals(MomoPlatformIdentityStatus.CONFIRMED, visible.status)
        assertEquals("abc12345", visible.value)
        assertEquals(MomoPlatformIdentityStatus.MISSING, invisible.status)
    }
}

class MomoProfileScrollPolicyTest {
    private fun node(
        path: List<Int>,
        className: String,
        viewId: String = "",
        text: String? = null,
        bounds: ScreenRect = ScreenRect(0, 1065, 720, 1600),
        visible: Boolean = true,
        scrollable: Boolean = false,
        childCount: Int = 1
    ) = AccessibilityNodeSnapshot(
        path = NodePath(path),
        className = className,
        viewId = viewId,
        text = text,
        contentDescription = null,
        bounds = bounds,
        visible = visible,
        enabled = true,
        checkable = false,
        checked = false,
        clickable = false,
        longClickable = false,
        scrollable = scrollable,
        editable = false,
        selected = false,
        focused = false,
        childCount = childCount
    )

    private fun observedProfileNodes(
        includeHeading: Boolean = true,
        includeRecyclerView: Boolean = true
    ): List<AccessibilityNodeSnapshot> = buildList {
        // Independent profile-page fingerprint group A.
        add(node(
            path = listOf(0), className = "android.widget.TextView",
            viewId = "com.immomo.momo:id/personal_profile_name",
            text = "苏苏", bounds = ScreenRect(30, 758, 130, 817), childCount = 0
        ))
        add(node(
            path = listOf(1), className = "android.widget.TextView",
            viewId = "com.immomo.momo:id/tv_multi_info",
            text = "顺德区 · 2小时前 · 33获赞 · 3粉丝",
            bounds = ScreenRect(30, 879, 690, 915), childCount = 0
        ))

        // Independent viewport fingerprint group B: ViewPager -> RecyclerView.
        add(node(
            path = listOf(2), className = "androidx.viewpager.widget.ViewPager",
            viewId = "com.immomo.momo:id/pagertabcontent",
            bounds = ScreenRect(0, 1065, 720, 1600), scrollable = true, childCount = 1
        ))
        if (includeRecyclerView) {
            add(node(
                path = listOf(2, 0),
                className = "androidx.recyclerview.widget.RecyclerView",
                bounds = ScreenRect(0, 1065, 720, 1600),
                scrollable = true,
                childCount = if (includeHeading) 1 else 0
            ))
            if (includeHeading) {
                add(node(
                    path = listOf(2, 0, 0), className = "android.widget.TextView",
                    text = "个人信息", bounds = ScreenRect(30, 1117, 158, 1160), childCount = 0
                ))
            }
        }
    }

    @Test fun profilePermitRequiresExactIdentityTransactionWindowAndModeWithoutDuplicateAnchors() {
        val policy = MomoProfileScrollPolicy
        val mode = com.freedom.core.runtime.RunMode.AI_REPLY
        assertTrue(policy.permitsIdentityProfileScroll(mode, true, 10, 10))
        assertTrue(!policy.permitsIdentityProfileScroll(mode, true, 10, 11))
        assertTrue(!policy.permitsIdentityProfileScroll(mode, false, 10, 10))
        assertTrue(!policy.permitsIdentityProfileScroll(mode, true, -1, -1))
        assertTrue(!policy.permitsIdentityProfileScroll(com.freedom.core.runtime.RunMode.ACCOUNT_BROWSE, true, 10, 10))
    }

    @Test fun identityViewportCanUseUniqueVerticalContentWithoutAnyProfileAnchors() {
        val vertical = node(listOf(0), "android.widget.ScrollView",
            bounds = ScreenRect(0, 478, 720, 1600), scrollable = true)
        val horizontal = node(listOf(1), "androidx.viewpager.widget.ViewPager",
            bounds = ScreenRect(0, 478, 720, 1600), scrollable = true)
        val decision = MomoProfileScrollPolicy.resolveIdentityViewport(listOf(vertical, horizontal), 720, 1554)
        assertEquals(ScreenRect(0, 478, 720, 1274), decision.viewport)
        assertEquals(listOf(0), decision.targetPath)
        assertNull(MomoProfileScrollPolicy.resolveIdentityViewport(listOf(horizontal), 720, 1554).viewport)
        assertNull(MomoProfileScrollPolicy.resolveIdentityViewport(
            listOf(vertical, vertical.copy(path = NodePath(listOf(2)))), 720, 1554
        ).viewport)
        assertNull(MomoProfileScrollPolicy.resolveIdentityViewport(
            listOf(vertical.copy(bounds = ScreenRect(0, 1500, 720, 1600))), 720, 1554
        ).viewport)
    }

    @Test fun identitySwipeUsesNameBandAndStopsAboveAnnotatedLowerBoundary() {
        val decision = MomoProfileScrollPolicy.resolveIdentityViewport(observedProfileNodes(), 720, 1554)
        assertEquals(ScreenRect(0, 758, 720, 1274), decision.viewport)
        assertEquals(listOf(2, 0), decision.targetPath)
        assertEquals("PROFILE_VIEWPORT_FINGERPRINT_CONFIRMED", decision.reason)
    }

    @Test fun identitySwipeExcludesEarlierFixedActionAndRejectsInsufficientSpace() {
        val action = node(listOf(3), "android.widget.TextView", text = "对话",
            bounds = ScreenRect(100, 1190, 300, 1260))
        val safe = MomoProfileScrollPolicy.resolveIdentityViewport(observedProfileNodes() + action, 720, 1554)
        assertEquals(ScreenRect(0, 758, 720, 1190), safe.viewport)
        val noHeader = observedProfileNodes().filterNot { it.viewId.endsWith("/personal_profile_name") }
        val unsafe = MomoProfileScrollPolicy.resolveIdentityViewport(noHeader, 720, 1554)
        assertNull(unsafe.viewport)
        assertEquals("IDENTITY_SCROLL_SAFE_SPACE_INSUFFICIENT", unsafe.reason)
    }

    @Test fun selectsObservedProfileRecyclerViewAndClipsAccessibilityBoundsToDisplay() {
        val decision = MomoProfileScrollPolicy.resolveViewport(
            nodes = observedProfileNodes(),
            displayWidth = 720,
            displayHeight = 1554
        )
        assertEquals(ScreenRect(0, 1065, 720, 1554), decision.viewport)
        assertEquals(1, decision.candidateCount)
        assertEquals("PROFILE_VIEWPORT_FINGERPRINT_CONFIRMED", decision.reason)
        assertEquals(listOf(2, 0), decision.targetPath)
    }

    @Test fun usesOnlyTheUniqueRecyclerViewUnderTheProfilePagerWhenHeadingIsNotVisible() {
        val decision = MomoProfileScrollPolicy.resolveViewport(
            nodes = observedProfileNodes(includeHeading = false),
            displayWidth = 720,
            displayHeight = 1554
        )
        assertEquals(ScreenRect(0, 1065, 720, 1554), decision.viewport)
        assertEquals("PROFILE_VIEWPORT_FINGERPRINT_FALLBACK", decision.reason)
    }

    @Test fun doesNotRequireProfileMetaNodeForIdentityRecoveryScroll() {
        val nodes = observedProfileNodes().filterNot {
            it.viewId.endsWith("/tv_multi_info")
        }
        val decision = MomoProfileScrollPolicy.resolveViewport(nodes, 720, 1554)
        assertEquals(ScreenRect(0, 1065, 720, 1554), decision.viewport)
        assertEquals("PROFILE_VIEWPORT_FINGERPRINT_CONFIRMED", decision.reason)
    }

    @Test fun refusesTheOuterViewPagerWhenItsContentRecyclerViewIsMissing() {
        val decision = MomoProfileScrollPolicy.resolveViewport(
            observedProfileNodes(includeRecyclerView = false), 720, 1554
        )
        assertNull(decision.viewport)
        assertEquals("PROFILE_CONTENT_RECYCLERVIEW_NOT_FOUND", decision.reason)
    }

    @Test fun refusesAmbiguousNestedProfileRecyclerViews() {
        val nodes = observedProfileNodes() + node(
            path = listOf(2, 1),
            className = "androidx.recyclerview.widget.RecyclerView",
            bounds = ScreenRect(0, 1065, 720, 1554),
            scrollable = true
        )
        val withTwoAnchors = nodes + node(
            path = listOf(2, 1, 0),
            className = "android.widget.TextView",
            text = "个人信息",
            bounds = ScreenRect(30, 1117, 158, 1160),
            childCount = 0
        )
        val decision = MomoProfileScrollPolicy.resolveViewport(withTwoAnchors, 720, 1554)
        assertNull(decision.viewport)
        assertEquals("AMBIGUOUS_PROFILE_CONTENT_RECYCLERVIEWS", decision.reason)
    }

    @Test fun rejectsAClippedViewportThatIsTooShortToSwipeSafely() {
        val nodes = observedProfileNodes().map { node ->
            if (node.path.childIndices == listOf(2, 0)) {
                node.copy(bounds = ScreenRect(0, 1500, 720, 1600))
            } else node
        }
        val decision = MomoProfileScrollPolicy.resolveViewport(nodes, 720, 1554)
        assertNull(decision.viewport)
        assertEquals("PROFILE_CONTENT_RECYCLERVIEW_BOUNDS_INVALID", decision.reason)
    }

    @Test fun viewPagerAloneIsNotAcceptedAsTheContentViewport() {
        val nodes = observedProfileNodes(includeRecyclerView = false) + node(
            path = listOf(3),
            className = "android.widget.ScrollView",
            bounds = ScreenRect(0, 0, 720, 1554),
            scrollable = true
        )
        val decision = MomoProfileScrollPolicy.resolveViewport(nodes, 720, 1554)
        assertNull(decision.viewport)
        assertTrue(decision.reason == "PROFILE_CONTENT_RECYCLERVIEW_NOT_FOUND")
    }
}

class MomoSayHiRowClickHitPolicyTest {
    private val safeArea = ScreenRect(180, 720, 620, 780)

    private fun assertRowRejected(sourceId: String, bounds: ScreenRect, expectedReason: String) {
        val result = MomoSayHiRowClickHitPolicy.evaluate(safeArea, sourceId, null, bounds, true)
        assertEquals(expectedReason, (result as MomoSayHiRowClickHitResult.Rejected).reason)
    }

    @Test
    fun clickableRowContainerContainingSafeAreaIsAccepted() {
        val result = MomoSayHiRowClickHitPolicy.evaluate(
            safeArea,
            "com.immomo.momo:id/item_layout",
            null,
            ScreenRect(0, 700, 720, 810),
            true
        )
        assertTrue(result is MomoSayHiRowClickHitResult.Accepted)
    }

    @Test
    fun avatarHitInsideRowCandidateIsRecognizedForProfileReturn() {
        val avatarBounds = ScreenRect(340, 720, 460, 780)
        val result = MomoSayHiRowClickHitPolicy.evaluate(
            safeArea,
            "com.immomo.momo:id/userlist_item_iv_face",
            null,
            avatarBounds,
            true
        )
        assertTrue(result is MomoSayHiRowClickHitResult.Accepted)
        assertEquals(true, (result as MomoSayHiRowClickHitResult.Accepted).avatarHit)
    }

    @Test
    fun avatarOutsideRowCandidateIsRejected() {
        assertRowRejected("com.immomo.momo:id/userlist_item_iv_face", ScreenRect(20, 710, 130, 800),
            "AVATAR_SOURCE_OUTSIDE_ROW_CANDIDATE")
    }

    @Test
    fun vipAndWealthLevelHitsAreRejected() {
        listOf("vip_badge", "svip_tag", "wealth_level_icon").forEach { id ->
            assertRowRejected("com.immomo.momo:id/$id", ScreenRect(0, 700, 720, 810), "INDEPENDENT_ROW_CONTROL")
        }
    }

    @Test
    fun greenChildControlCannotStandInForRowHit() {
        assertRowRejected("com.immomo.momo:id/green_widget", ScreenRect(560, 720, 630, 780),
            "INDEPENDENT_ROW_CONTROL")
    }


}

class MomoSayHiRunGenerationGuardTest {
    @Test
    fun stoppingRunMakesAllPendingOldCallbacksStale() {
        val guard = MomoSayHiRunGenerationGuard()
        guard.invalidatePreviousRun()
        val oldGestureCallback = guard.capture()

        guard.invalidatePreviousRun() // Finish session: old gesture may still return.
        assertFalse(guard.isCurrent(oldGestureCallback))
    }

    @Test
    fun startingNextRunDoesNotRevalidatePreviousCallbacks() {
        val guard = MomoSayHiRunGenerationGuard()
        val old = guard.invalidatePreviousRun()
        guard.invalidatePreviousRun() // Stop
        val current = guard.invalidatePreviousRun() // New run

        assertFalse(guard.isCurrent(old))
        assertTrue(guard.isCurrent(current))
    }

    @Test
    fun callbacksInSameRunRemainAccepted() {
        val guard = MomoSayHiRunGenerationGuard()
        guard.invalidatePreviousRun()
        val first = guard.capture()
        val second = guard.capture()
        assertTrue(guard.isCurrent(first))
        assertTrue(guard.isCurrent(second))
    }
}

class MomoSayHiTapReadinessPolicyTest {
    private val display = ScreenRect(0, 0, 720, 1554)

    @Test
    fun clippedBottomAvatarDefersToListScrollInsteadOfBeingTreatedAsHandledTap() {
        val result = MomoSayHiTapReadinessPolicy.evaluate(
            snapshotFresh = true,
            packageMatches = true,
            windowCurrent = true,
            targetBounds = ScreenRect(30, 1485, 140, 1595),
            preferredBounds = ScreenRect(30, 1485, 140, 1595),
            displayBounds = display
        )

        assertEquals(MomoSayHiTapReadiness.NEEDS_SCROLL, result)
    }

    @Test
    fun fullyVisibleAvatarCanProceed() {
        val result = MomoSayHiTapReadinessPolicy.evaluate(
            snapshotFresh = true,
            packageMatches = true,
            windowCurrent = true,
            targetBounds = ScreenRect(30, 1340, 140, 1450),
            preferredBounds = ScreenRect(30, 1340, 140, 1450),
            displayBounds = display
        )

        assertEquals(MomoSayHiTapReadiness.READY, result)
    }

    @Test
    fun staleSnapshotOrChangedWindowRequiresReacquisitionAndNeverScrollsOldCoordinates() {
        val stale = MomoSayHiTapReadinessPolicy.evaluate(
            snapshotFresh = false,
            packageMatches = true,
            windowCurrent = true,
            targetBounds = ScreenRect(30, 1485, 140, 1595),
            preferredBounds = ScreenRect(30, 1485, 140, 1595),
            displayBounds = display
        )
        val changedWindow = MomoSayHiTapReadinessPolicy.evaluate(
            snapshotFresh = true,
            packageMatches = true,
            windowCurrent = false,
            targetBounds = ScreenRect(30, 1485, 140, 1595),
            preferredBounds = ScreenRect(30, 1485, 140, 1595),
            displayBounds = display
        )

        assertEquals(MomoSayHiTapReadiness.REACQUIRE_SNAPSHOT, stale)
        assertEquals(MomoSayHiTapReadiness.REACQUIRE_SNAPSHOT, changedWindow)
    }

    @Test
    fun invalidGeometryRequiresReacquisitionRatherThanFallbackTap() {
        val result = MomoSayHiTapReadinessPolicy.evaluate(
            snapshotFresh = true,
            packageMatches = true,
            windowCurrent = true,
            targetBounds = ScreenRect(0, 0, 0, 0),
            preferredBounds = ScreenRect(0, 0, 0, 0),
            displayBounds = display
        )

        assertEquals(MomoSayHiTapReadiness.REACQUIRE_SNAPSHOT, result)
    }
}

class MomoSayHiTraversalStateTest {


    @Test
    fun deferralUsesTheExistingBoundedBackoffAndPersistsRetryMetadata() {
        val repository = InMemoryRepository()
        val state = MomoSayHiTraversalState(
            MomoSayHiTraversalCheckpointStore(repository)
        )

        val first = state.deferRow("row-a", "TEMPORARY", nowEpochMs = 10_000L)
        val second = state.deferRow("row-a", "TEMPORARY", nowEpochMs = 20_000L)
        val third = state.deferRow("row-a", "TEMPORARY", nowEpochMs = 30_000L)
        val fourth = state.deferRow("row-a", "TEMPORARY", nowEpochMs = 40_000L)

        assertEquals(1_500L, first.delayMs)
        assertEquals(3_000L, second.delayMs)
        assertEquals(5_000L, third.delayMs)
        assertEquals(5_000L, fourth.delayMs)
        assertEquals(4, fourth.backoffStage)
        assertTrue(state.isDeferredRow("row-a"))
        assertTrue(state.isDeferredRetryDue("row-a", 45_000L))
        assertEquals(4, repository.value?.deferredRows?.get("row-a")?.attempts)
    }

    @Test
    fun safeTargetFailuresKeepTheirSeparateFiniteRetryBudget() {
        val state = MomoSayHiTraversalState(
            MomoSayHiTraversalCheckpointStore(InMemoryRepository())
        )

        val first = state.deferRow("row-a", "BOUNDS_CHANGED", 1_000L, kind = MomoSayHiTraversalState.DeferralKind.SAFE_TARGET_VALIDATION)
        val second = state.deferRow("row-a", "BOUNDS_CHANGED", 2_000L, kind = MomoSayHiTraversalState.DeferralKind.SAFE_TARGET_VALIDATION)
        val third = state.deferRow("row-a", "BOUNDS_CHANGED", 3_000L, kind = MomoSayHiTraversalState.DeferralKind.SAFE_TARGET_VALIDATION)

        assertEquals(1, first.safeTargetFailures)
        assertEquals(2, second.safeTargetFailures)
        assertEquals(3, third.safeTargetFailures)
        assertFalse(first.safeTargetRetryExhausted)
        assertFalse(second.safeTargetRetryExhausted)
        assertTrue(third.safeTargetRetryExhausted)
        assertFalse(state.shouldRetryDeferredRow("row-a"))
    }

    @Test
    fun safeTargetBudgetUsesStructuredDeferralKindInsteadOfDiagnosticText() {
        val state = MomoSayHiTraversalState(
            MomoSayHiTraversalCheckpointStore(InMemoryRepository())
        )

        val diagnosticOnly = state.deferRow(
            "row-diagnostic", "ROW_SAFE_TAP_TARGET_SECOND_VALIDATION_FAILED:BOUNDS_CHANGED",
            1_000L
        )
        val structured = state.deferRow(
            "row-structured", "TARGET_REVALIDATION_FAILED",
            1_000L,
            kind = MomoSayHiTraversalState.DeferralKind.SAFE_TARGET_VALIDATION
        )

        assertEquals(0, diagnosticOnly.safeTargetFailures)
        assertFalse(diagnosticOnly.safeTargetRetryExhausted)
        assertEquals(1, structured.safeTargetFailures)
        assertFalse(structured.safeTargetRetryExhausted)
    }

    @Test
    fun restoreRebuildsOnlyEligibleDeferredRowsAndStartsAFreshForwardPass() {
        val repository = InMemoryRepository().apply {
            value = MomoSayHiTraversalCheckpointRecord(
                processedRowKeys = setOf("done"),
                processedContactIdHashes = setOf("contact-hash"),
                deferredRows = linkedMapOf(
                    "done" to MomoSayHiDeferredRowCheckpointRecord(1, 2_000L),
                    "pending" to MomoSayHiDeferredRowCheckpointRecord(2, 5_000L, 1)
                ),
                deferredReturnToTopActive = true,
                deferredReplayStarted = true
            )
        }
        val state = MomoSayHiTraversalState(MomoSayHiTraversalCheckpointStore(repository))

        val restored = state.restore()

        assertEquals(1, restored?.processedRows)
        assertEquals(1, restored?.deferredRows)
        assertEquals(1, restored?.processedContacts)
        assertTrue(state.isProcessedRow("done"))
        assertFalse(state.isDeferredRow("done"))
        assertTrue(state.isDeferredRow("pending"))
        assertFalse(state.deferredReturnToTopActive)
        assertFalse(state.deferredReplayStarted)
        assertFalse(state.isDeferredRetryDue("pending", 4_999L))
        assertTrue(state.isDeferredRetryDue("pending", 5_000L))
        assertTrue(state.hasRestorableCheckpoint)
    }



    @Test
    fun exhaustedHandoffStartsNewScanWithoutDeletingLedger() {
        val repository = InMemoryRepository()
        val state = MomoSayHiTraversalState(MomoSayHiTraversalCheckpointStore(repository))
        state.markProcessedRow("done")
        state.deferRow("pending", "TEMPORARY", 1_000L)
        state.observeVerifiedViewport(listOf("a".repeat(64)))
        state.suspendTraversal(preserveTraversal = false)
        assertTrue(state.isProcessedRow("done"))
        assertTrue(state.isDeferredRow("pending"))
        assertTrue(state.hasRestorableCheckpoint)
        assertTrue(repository.value?.lastVisibleRowKeys?.isEmpty() == true)
    }

    @Test
    fun completedIdentityCanBeRemovedFromDeferredStateAndExplicitExitClearsCheckpoint() {
        val repository = InMemoryRepository()
        val state = MomoSayHiTraversalState(MomoSayHiTraversalCheckpointStore(repository))

        state.deferRow("row-a", "TEMPORARY", 1_000L)
        state.markProcessedRow("row-a")
        state.markProcessedContactHash("contact-hash")
        state.clearDeferral("row-a", 2_000L)

        assertTrue(state.isProcessedRow("row-a"))
        assertFalse(state.isDeferredRow("row-a"))
        assertTrue(state.isProcessedContactHash("contact-hash"))
        assertEquals(0, state.deferredRowCount)

        state.clear()
        assertEquals(0, state.processedRowCount)
        assertEquals(0, state.processedContactCount)
        assertNull(repository.value)
        assertFalse(state.hasRestorableCheckpoint)
    }

    @Test
    fun everyCheckpointMutationIsPersistedImmediately() {
        val repository = InMemoryRepository()
        val state = MomoSayHiTraversalState(MomoSayHiTraversalCheckpointStore(repository))

        state.markProcessedRow("row-a")
        assertTrue(repository.value?.processedRowKeys?.contains("row-a") == true)

        state.markProcessedContactHash("contact-a")
        assertTrue(repository.value?.processedContactIdHashes?.contains("contact-a") == true)

        state.setDeferredReturnToTopActive(true)
        state.setDeferredReplayStarted(true)
        assertTrue(repository.value?.deferredReturnToTopActive == true)
        assertTrue(repository.value?.deferredReplayStarted == true)
    }
    @Test
    fun exhaustedUnsafeRowNeverRetriesUntilChangedSafeEvidenceIsStableTwice() {
        val repository = InMemoryRepository()
        val state = MomoSayHiTraversalState(
            MomoSayHiTraversalCheckpointStore(repository)
        )
        val unsafe = "a".repeat(64)
        val recovered = "b".repeat(64)
        repeat(3) { attempt ->
            state.deferRow("row-unsafe", "BOUNDS_UNVERIFIED",
                nowEpochMs = 1_000L + attempt * 1_000L, failureEvidenceHash = unsafe,
                kind = MomoSayHiTraversalState.DeferralKind.SAFE_TARGET_VALIDATION)
        }
        state.deferRow("row-other", "ITEM_NOT_READY", 4_000L)
        val stored = requireNotNull(repository.value?.deferredRows?.get("row-unsafe"))
        assertEquals(3, stored.safeTargetValidationFailures)
        assertEquals("BOUNDS_UNVERIFIED", stored.lastDeferralReason)
        assertEquals(unsafe, stored.failedSafeTargetEvidenceHash)
        assertEquals(33_000L, stored.retryAfterEpochMs)
        assertTrue(state.hasExhaustedSafeTargetRows)
        assertFalse(state.shouldRetryDeferredRow("row-unsafe"))
        assertFalse(state.isDeferredRetryDue("row-unsafe", 500_000L))
        assertTrue(state.isDeferredRetryDue("row-other", 6_000L))
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.NOT_READY,
            state.observeExhaustedSafeTargetEvidence(
                "row-unsafe", recovered, "window:1", 32_999L, 32_999L))
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.NOT_READY,
            state.observeExhaustedSafeTargetEvidence(
                "row-unsafe", unsafe, "window:1", 33_000L, 33_000L))
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.WAIT_SECOND_SNAPSHOT,
            state.observeExhaustedSafeTargetEvidence(
                "row-unsafe", recovered, "window:1", 33_001L, 33_001L))
        assertFalse(state.shouldRetryDeferredRow("row-unsafe"))
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.WAIT_SECOND_SNAPSHOT,
            state.observeExhaustedSafeTargetEvidence(
                "row-unsafe", recovered, "window:changed", 33_002L, 33_002L))
        assertFalse(state.shouldRetryDeferredRow("row-unsafe"))
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.REARMED,
            state.observeExhaustedSafeTargetEvidence(
                "row-unsafe", recovered, "window:changed", 33_003L, 33_003L))
        assertTrue(state.shouldRetryDeferredRow("row-unsafe"))
        assertFalse(state.isDeferredRetryDue("row-unsafe", 34_502L))
        assertTrue(state.isDeferredRetryDue("row-unsafe", 34_503L))
        assertTrue(state.isDeferredRow("row-unsafe"))
        assertFalse(state.isProcessedRow("row-unsafe"))
        assertEquals(0, repository.value?.deferredRows?.get("row-unsafe")?.safeTargetValidationFailures)
    }

    @Test
    fun rearmIsAtMostOneFiniteBudgetPerChangedSceneAndSurvivesRestart() {
        val repository = InMemoryRepository()
        val store = MomoSayHiTraversalCheckpointStore(repository)
        val original = MomoSayHiTraversalState(store)
        repeat(3) { attempt ->
            original.deferRow("row-1", "UNSAFE", 1_000L + attempt * 1_000L,
                failureEvidenceHash = "a".repeat(64), kind = MomoSayHiTraversalState.DeferralKind.SAFE_TARGET_VALIDATION)
        }
        val restarted = MomoSayHiTraversalState(store)
        assertEquals(1, restarted.restore()?.deferredRows)
        assertFalse(restarted.shouldRetryDeferredRow("row-1"))
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.WAIT_SECOND_SNAPSHOT,
            restarted.observeExhaustedSafeTargetEvidence(
                "row-1", "b".repeat(64), "window:1", 34_000L, 34_000L))
        // A delayed callback from an older/equal capture never completes proof.
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.WAIT_SECOND_SNAPSHOT,
            restarted.observeExhaustedSafeTargetEvidence(
                "row-1", "b".repeat(64), "window:1", 34_000L, 34_001L))
        assertFalse(restarted.shouldRetryDeferredRow("row-1"))
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.REARMED,
            restarted.observeExhaustedSafeTargetEvidence(
                "row-1", "b".repeat(64), "window:1", 34_002L, 34_002L))
        repeat(3) { attempt ->
            restarted.deferRow("row-1", "UNSAFE", 40_000L + attempt * 1_000L,
                failureEvidenceHash = "b".repeat(64), kind = MomoSayHiTraversalState.DeferralKind.SAFE_TARGET_VALIDATION)
        }
        assertFalse(restarted.shouldRetryDeferredRow("row-1"))
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.NOT_READY,
            restarted.observeExhaustedSafeTargetEvidence(
                "row-1", "b".repeat(64), "window:1", 72_001L, 72_001L))
        val again = MomoSayHiTraversalState(store)
        again.restore()
        assertFalse(again.shouldRetryDeferredRow("row-1"))
        assertEquals("b".repeat(64),
            repository.value?.deferredRows?.get("row-1")?.failedSafeTargetEvidenceHash)
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.WAIT_SECOND_SNAPSHOT,
            again.observeExhaustedSafeTargetEvidence(
                "row-1", "c".repeat(64), "window:2", 73_000L, 73_000L))
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.REARMED,
            again.observeExhaustedSafeTargetEvidence(
                "row-1", "c".repeat(64), "window:2", 73_002L, 73_002L))
    }

    @Test
    fun legacyExhaustedRowRequiresNewFailureBaselineAndFurtherChangedEvidence() {
        val repository = InMemoryRepository().apply {
            value = MomoSayHiTraversalCheckpointRecord(
                processedRowKeys = emptySet(),
                processedContactIdHashes = emptySet(),
                deferredRows = mapOf(
                    "legacy-row" to MomoSayHiDeferredRowCheckpointRecord(
                        attempts = 3,
                        retryAfterEpochMs = 10_000L,
                        safeTargetValidationFailures = 3
                    )
                ),
                deferredReturnToTopActive = false,
                deferredReplayStarted = false
            )
        }
        val state = MomoSayHiTraversalState(
            MomoSayHiTraversalCheckpointStore(repository)
        )
        state.restore()
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.BASELINE_RECORDED,
            state.observeExhaustedSafeTargetEvidence(
                "legacy-row", "a".repeat(64), "window:1", 12_000L, 12_000L))
        assertFalse(state.shouldRetryDeferredRow("legacy-row"))
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.NOT_READY,
            state.observeExhaustedSafeTargetEvidence(
                "legacy-row", "a".repeat(64), "window:1", 12_001L, 12_001L))
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.WAIT_SECOND_SNAPSHOT,
            state.observeExhaustedSafeTargetEvidence(
                "legacy-row", "b".repeat(64), "window:1", 12_002L, 12_002L))
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.REARMED,
            state.observeExhaustedSafeTargetEvidence(
                "legacy-row", "b".repeat(64), "window:1", 12_003L, 12_003L))
        assertFalse(state.isProcessedRow("legacy-row"))
    }

    @Test
    fun invalidOrUnchangedEvidenceNeverRearmsAndProcessedRowsStayClosed() {
        val state = MomoSayHiTraversalState(
            MomoSayHiTraversalCheckpointStore(InMemoryRepository())
        )
        repeat(3) { attempt ->
            state.deferRow("row-a", "INVALID", attempt * 1_000L + 1_000L,
                failureEvidenceHash = "a".repeat(64), kind = MomoSayHiTraversalState.DeferralKind.SAFE_TARGET_VALIDATION)
        }
        for (candidate in listOf("", "unhashed", "a".repeat(64))) {
            assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.NOT_READY,
                state.observeExhaustedSafeTargetEvidence(
                    "row-a", candidate, "window:1", 50_000L, 50_000L))
        }
        assertFalse(state.shouldRetryDeferredRow("row-a"))
        state.markProcessedRow("row-a")
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.NOT_READY,
            state.observeExhaustedSafeTargetEvidence(
                "row-a", "b".repeat(64), "window:1", 50_001L, 50_001L))
    }

    @Test
    fun mixedDeferredUsersSurviveRestartWithoutPhantomCompletionOrBudgetReset() {
        val repository = InMemoryRepository()
        val store = MomoSayHiTraversalCheckpointStore(repository)
        val original = MomoSayHiTraversalState(store)
        original.markProcessedRow("already-confirmed-row")
        original.markProcessedContactHash("confirmed-contact-hash")
        repeat(3) { index ->
            original.deferRow("exhausted-unsafe", "UNSAFE_BOUNDS",
                1_000L + index * 1_000L, failureEvidenceHash = "a".repeat(64),
                kind = MomoSayHiTraversalState.DeferralKind.SAFE_TARGET_VALIDATION)
        }
        original.deferRow("recoverable-user", "DRAFT_MODEL_FAILURE", 4_000L)

        val resumed = MomoSayHiTraversalState(store)
        assertEquals(3, resumed.restore()?.let { it.processedRows + it.deferredRows })
        assertEquals(2, resumed.deferredRowCount)
        assertTrue(resumed.hasDeferredRows)
        assertTrue(resumed.hasExhaustedSafeTargetRows)
        assertTrue(resumed.hasRetryableDeferredRows())
        assertFalse(resumed.isDeferredRetryDue("exhausted-unsafe", 500_000L))
        assertTrue(resumed.isDeferredRetryDue("recoverable-user", 6_000L))
        assertFalse(resumed.isProcessedRow("exhausted-unsafe"))
        assertFalse(resumed.isProcessedRow("recoverable-user"))
        // New user is not held by the unrelated failed row, even after process restart.
        assertFalse(resumed.isDeferredRow("new-user"))
        assertFalse(resumed.isProcessedRow("new-user"))

        resumed.markProcessedRow("recoverable-user")
        resumed.clearDeferral("recoverable-user", 8_000L)
        assertEquals(1, resumed.deferredRowCount)
        assertTrue(resumed.hasExhaustedSafeTargetRows)
        assertFalse(resumed.hasRetryableDeferredRows())
        assertFalse(resumed.isProcessedRow("exhausted-unsafe"))
        assertTrue(resumed.isProcessedRow("already-confirmed-row"))

        // Changed safe evidence restores eligibility only; it does not mark a greeting done.
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.WAIT_SECOND_SNAPSHOT,
            resumed.observeExhaustedSafeTargetEvidence(
                "exhausted-unsafe", "b".repeat(64), "window:1", 34_000L, 34_000L))
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.REARMED,
            resumed.observeExhaustedSafeTargetEvidence(
                "exhausted-unsafe", "b".repeat(64), "window:1", 34_010L, 34_010L))
        assertTrue(resumed.isDeferredRow("exhausted-unsafe"))
        assertFalse(resumed.isProcessedRow("exhausted-unsafe"))
        assertEquals(1, resumed.deferredRowCount)
        assertFalse(resumed.isDeferredRetryDue("exhausted-unsafe", 35_509L))
        assertTrue(resumed.isDeferredRetryDue("exhausted-unsafe", 35_510L))

        val later = MomoSayHiTraversalState(store)
        later.restore()
        assertTrue(later.isDeferredRow("exhausted-unsafe"))
        assertFalse(later.isProcessedRow("exhausted-unsafe"))
        assertEquals(1, later.deferredRowCount)
    }

    @Test
    fun deferredEvidenceRestartNeverInheritsOneSnapshotProofOrOldClickPermission() {
        val repository = InMemoryRepository()
        val store = MomoSayHiTraversalCheckpointStore(repository)
        val first = MomoSayHiTraversalState(store)
        repeat(3) { index ->
            first.deferRow("unsafe", "BOUNDS_CHANGED", 1_000L + index * 1_000L,
                failureEvidenceHash = "a".repeat(64), kind = MomoSayHiTraversalState.DeferralKind.SAFE_TARGET_VALIDATION)
        }
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.WAIT_SECOND_SNAPSHOT,
            first.observeExhaustedSafeTargetEvidence(
                "unsafe", "b".repeat(64), "window:old", 34_000L, 34_000L))
        val restarted = MomoSayHiTraversalState(store)
        restarted.restore()
        assertFalse(restarted.shouldRetryDeferredRow("unsafe"))
        // First snapshot from the prior process is intentionally not a durable proof.
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.WAIT_SECOND_SNAPSHOT,
            restarted.observeExhaustedSafeTargetEvidence(
                "unsafe", "b".repeat(64), "window:new", 34_100L, 34_100L))
        assertFalse(restarted.shouldRetryDeferredRow("unsafe"))
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.WAIT_SECOND_SNAPSHOT,
            restarted.observeExhaustedSafeTargetEvidence(
                "unsafe", "b".repeat(64), "window:different", 34_101L, 34_101L))
        assertFalse(restarted.shouldRetryDeferredRow("unsafe"))
        assertEquals(MomoSayHiTraversalState.SafeEvidenceRecovery.REARMED,
            restarted.observeExhaustedSafeTargetEvidence(
                "unsafe", "b".repeat(64), "window:different", 34_102L, 34_102L))
        assertTrue(restarted.shouldRetryDeferredRow("unsafe"))
        assertFalse(restarted.isProcessedRow("unsafe"))
    }


    @Test
    fun filterSkipsAreVolatileAndNeverModifyDurableTraversalFacts() {
        val repository = InMemoryRepository()
        val store = MomoSayHiTraversalCheckpointStore(repository)
        val state = MomoSayHiTraversalState(store)
        state.markProcessedRow("sent")
        state.deferRow("recover", "DRAFT_MODEL_FAILURE", 1_000L)
        val before = repository.value
        state.updateFilterSettings(ConversationFilterSettings(maxLastActiveMinutes = 60))
        assertTrue(state.markFilterSkipped("excluded", ConversationFilterEvidence(lastActiveMinutes = 240), ConversationFilterDecision(ConversationFilterResult.EXCLUDE, ConversationFilterReason.ACTIVE_TIME_EXCEEDED)))
        assertFalse(state.markFilterSkipped("excluded", ConversationFilterEvidence(lastActiveMinutes = 240), ConversationFilterDecision(ConversationFilterResult.EXCLUDE, ConversationFilterReason.ACTIVE_TIME_EXCEEDED)))
        assertTrue(state.isFilterSkipped("excluded", ConversationFilterEvidence(lastActiveMinutes = 240)))
        assertFalse(state.isProcessedRow("excluded"))
        assertFalse(state.isDeferredRow("excluded"))
        assertFalse(state.markFilterSkipped("recover", ConversationFilterEvidence(lastActiveMinutes = 240), ConversationFilterDecision(ConversationFilterResult.EXCLUDE, ConversationFilterReason.ACTIVE_TIME_EXCEEDED)))
        assertFalse(state.isFilterSkipped("recover", ConversationFilterEvidence(lastActiveMinutes = 240)))
        assertTrue(state.isDeferredRetryDue("recover", 2_500L))
        assertEquals(before, repository.value)

        val restored = MomoSayHiTraversalState(store)
        restored.restore()
        restored.updateFilterSettings(ConversationFilterSettings(maxLastActiveMinutes = 60))
        assertFalse(restored.isFilterSkipped("excluded", ConversationFilterEvidence(lastActiveMinutes = 240)))
        assertTrue(restored.isProcessedRow("sent"))
        assertTrue(restored.isDeferredRow("recover"))
    }

    @Test
    fun filterConfigurationChangeAndNewScanReleaseSkipsButNotRecovery() {
        val state = MomoSayHiTraversalState(MomoSayHiTraversalCheckpointStore(InMemoryRepository()))
        val settings = ConversationFilterSettings(maxLastActiveMinutes = 60)
        state.updateFilterSettings(settings)
        assertTrue(state.markFilterSkipped("a", ConversationFilterEvidence(lastActiveMinutes = 240), ConversationFilterDecision(ConversationFilterResult.EXCLUDE, ConversationFilterReason.ACTIVE_TIME_EXCEEDED)))
        state.updateFilterSettings(settings.copy())
        assertTrue(state.isFilterSkipped("a", ConversationFilterEvidence(lastActiveMinutes = 240)))
        state.updateFilterSettings(settings.copy(maxLastActiveMinutes = 120))
        assertFalse(state.isFilterSkipped("a", ConversationFilterEvidence(lastActiveMinutes = 240)))
        assertTrue(state.markFilterSkipped("a", ConversationFilterEvidence(lastActiveMinutes = 240), ConversationFilterDecision(ConversationFilterResult.EXCLUDE, ConversationFilterReason.ACTIVE_TIME_EXCEEDED)))
        state.deferRow("a", "MANUAL_RETURN_BEFORE_SEND_CONFIRMATION", 1_000L)
        assertFalse(state.isFilterSkipped("a", ConversationFilterEvidence(lastActiveMinutes = 240)))
        assertTrue(state.isDeferredRow("a"))
        state.updateFilterSettings(ConversationFilterSettings(maxLastActiveMinutes = 0))
        assertFalse(state.markFilterSkipped("b", ConversationFilterEvidence(lastActiveMinutes = 240), ConversationFilterDecision(ConversationFilterResult.EXCLUDE, ConversationFilterReason.ACTIVE_TIME_EXCEEDED)))
        state.updateFilterSettings(settings)
        assertTrue(state.markFilterSkipped("b", ConversationFilterEvidence(lastActiveMinutes = 240), ConversationFilterDecision(ConversationFilterResult.EXCLUDE, ConversationFilterReason.ACTIVE_TIME_EXCEEDED)))
        state.resetFilterSkips()
        assertFalse(state.isFilterSkipped("b", ConversationFilterEvidence(lastActiveMinutes = 240)))
        assertTrue(state.isDeferredRow("a"))
        assertTrue(state.isDeferredRetryDue("a", 2_500L))
    }


    @Test
    fun filterEvidenceChangeReleasesExclusionAndUnknownListDoesNotSkip() {
        val state = MomoSayHiTraversalState(MomoSayHiTraversalCheckpointStore(InMemoryRepository()))
        val settings = ConversationFilterSettings(maxLastActiveMinutes = 180)
        val old = ConversationFilterEvidence(lastActiveMinutes = 240)
        val fresh = ConversationFilterEvidence(lastActiveMinutes = 52)
        val unknown = ConversationFilterEvidence()
        val excluded = ConversationFilterDecision(ConversationFilterResult.EXCLUDE, ConversationFilterReason.ACTIVE_TIME_EXCEEDED)
        val allowed = ConversationFilterDecision(ConversationFilterResult.ALLOW)
        val missing = ConversationFilterDecision(ConversationFilterResult.UNKNOWN, ConversationFilterReason.ACTIVE_TIME_UNAVAILABLE)
        state.updateFilterSettings(settings)
        assertTrue(state.recordListFilterDecision("row", old, excluded))
        assertTrue(state.isFilterSkipped("row", old))
        assertFalse(state.isFilterSkipped("row", fresh))
        assertTrue(state.recordListFilterDecision("row", fresh, allowed))
        assertFalse(state.recordListFilterDecision("row", fresh, allowed))
        assertFalse(state.isFilterSkipped("row", fresh))
        assertTrue(state.recordListFilterDecision("row", unknown, missing))
        assertFalse(state.isFilterSkipped("row", unknown))
        assertTrue(state.markFilterSkipped("row", unknown, missing))
        assertTrue(state.isFilterSkipped("row", unknown))
        assertFalse(state.isFilterSkipped("row", fresh))
        assertFalse(state.isProcessedRow("row"))
        assertFalse(state.isDeferredRow("row"))
    }

    @Test
    fun preservedTaskHandoffAndReentryReleaseVisitLocalFilterEvidenceOnly() {
        val repository = InMemoryRepository()
        val state = MomoSayHiTraversalState(MomoSayHiTraversalCheckpointStore(repository))
        val settings = ConversationFilterSettings(maxLastActiveMinutes = 180)
        val evidence = ConversationFilterEvidence(lastActiveMinutes = 240)
        val decision = ConversationFilterDecision(ConversationFilterResult.EXCLUDE, ConversationFilterReason.ACTIVE_TIME_EXCEEDED)
        val keys = listOf("a".repeat(64), "b".repeat(64))
        fun assertVisitFilterReleasedWithTraversalRetained() {
            assertFalse(state.isFilterSkipped("excluded", evidence))
            assertEquals(MomoSayHiTraversalState.ViewportResume.CONTINUE, state.observeVerifiedViewport(keys))
            assertTrue(state.isProcessedRow("sent"))
            assertTrue(state.isDeferredRow("recover"))
        }
        state.markProcessedRow("sent")
        state.deferRow("recover", "DRAFT_MODEL_FAILURE", 1_000L)
        state.observeVerifiedViewport(keys)
        state.updateFilterSettings(settings)
        assertTrue(state.recordListFilterDecision("excluded", evidence, decision))
        state.suspendTraversal(preserveTraversal = true)
        state.updateFilterSettings(settings)
        assertVisitFilterReleasedWithTraversalRetained()
        assertTrue(state.recordListFilterDecision("excluded", evidence, decision))
        state.prepareForListReentry()
        state.updateFilterSettings(settings)
        assertVisitFilterReleasedWithTraversalRetained()
    }
}


class MomoProfileDeferredRetryGateTest {
    private val original = WindowRef("com.immomo.momo", "NewSayHiSessionListActivity", 5L, 12)

    @Test fun deferredDoesNotImmediatelyResubmitSwipeOnSameWindow() {
        val gate = MomoProfileDeferredRetryGate(sameWindowProbeDelayMs = 5_000L)
        assertTrue(gate.mayAttempt(original, 1_000L))
        gate.onDeferred("request-1", original, 1_000L)
        assertFalse(gate.mayAttempt(original, 1_001L))
        assertFalse(gate.mayAttempt(original, 5_999L))
        assertTrue(gate.mayAttempt(original, 6_000L))
    }

    @Test fun newlyConfirmedActivityBindingReleasesOldDeferral() {
        val gate = MomoProfileDeferredRetryGate()
        gate.onDeferred("request-1", original, 1_000L)
        assertTrue(gate.mayAttempt(original.copy(activityClass = "PersonalProfileActivityK"), 1_001L))
    }

    @Test fun duplicateDeferredCallbackDoesNotConsumeSameWindowProbe() {
        val gate = MomoProfileDeferredRetryGate()
        gate.onDeferred("request-1", original, 1_000L)
        gate.onDeferred("request-1", original, 1_100L)
        assertTrue(gate.mayAttempt(original, 6_000L))
    }

    @Test fun newContactGetsIndependentOpportunity() {
        val gate = MomoProfileDeferredRetryGate()
        gate.onDeferred("request-1", original, 1_000L)
        gate.onDeferred("request-2", original, 6_000L)
        gate.reset()
        assertTrue(gate.mayAttempt(original, 6_001L))
    }
}

/**
 * P4 combined regression for P0 admission diagnostics, P1 run isolation and
 * P2 fresh-window profile permits/DEFERRED handling. No Android gesture is dispatched.
 */
class MomoSayHiP4RegressionTest {
    private val window = WindowRef(
        packageName = "com.immomo.momo",
        activityClass = "NewSayHiSessionListActivity",
        generation = 4L,
        windowId = 31
    )

    private fun admission(stage: String = "IDLE", busy: Boolean = false) =
        MomoReceivedGreetingsAdmissionDiagnostic(
            listConfirmed = true,
            listStructureVisible = true,
            windowTargetPresent = true,
            windowCurrent = true,
            sayHiGestureInFlight = busy,
            readOnlyStage = stage,
            entrySearchGestureInFlight = false
        )

    @Test
    fun staleRunCallbackAndResidualReadOnlyStageCannotAuthorizeNextRun() {
        val runGuard = MomoSayHiRunGenerationGuard()
        runGuard.invalidatePreviousRun()
        val oldCallback = runGuard.capture()

        // Stop invalidates the in-flight gesture and the preflight sees old state as blocked.
        assertFalse(admission(stage = "WAITING_PROFILE", busy = true).isReadyForCurrentList())
        assertEquals(
            listOf("SAYHI_GESTURE_IN_FLIGHT", "READ_ONLY_STAGE_NOT_IDLE"),
            admission(stage = "WAITING_PROFILE", busy = true).rejectedGates()
        )
        runGuard.invalidatePreviousRun()
        assertFalse(runGuard.isCurrent(oldCallback))

        // Next run must acquire fresh page/window evidence; an old completion is not proof.
        val current = runGuard.invalidatePreviousRun()
        assertFalse(runGuard.isCurrent(oldCallback))
        assertTrue(runGuard.isCurrent(current))
        assertTrue(admission().isReadyForCurrentList())
    }

    @Test
    fun staleActivityAloneCannotBypassExactIdentityTransactionWindowPermit() {
        assertTrue(MomoProfileScrollPolicy.permitsIdentityProfileScroll(
            RunMode.AI_REPLY, true, window.windowId, window.windowId
        ))
        assertFalse(MomoProfileScrollPolicy.permitsIdentityProfileScroll(
            RunMode.AI_REPLY, true, window.windowId, window.windowId + 1
        ))
        assertFalse(MomoProfileScrollPolicy.permitsIdentityProfileScroll(
            RunMode.AI_REPLY, false, window.windowId, window.windowId
        ))
        assertFalse(MomoProfileScrollPolicy.permitsIdentityProfileScroll(
            RunMode.ACCOUNT_BROWSE, true, window.windowId, window.windowId
        ))
        assertFalse(MomoProfileScrollPolicy.permitsIdentityProfileScroll(
            RunMode.AI_REPLY, true, -1, -1
        ))
    }

}

class R05GreetingsStateTest {
    private class Repository : MomoSayHiTraversalCheckpointRepository {
        var value: MomoSayHiTraversalCheckpointRecord? = null
        override fun load(nowEpochMs: Long): MomoSayHiTraversalCheckpointRecord? = value
        override fun save(checkpoint: MomoSayHiTraversalCheckpointRecord) { value = checkpoint }
        override fun clear() { value = null }
    }

    @Test fun runReceiptCreditIsUniqueAndNeverPartOfTheDurableCheckpoint() {
        val repository = Repository()
        val state = MomoSayHiTraversalState(MomoSayHiTraversalCheckpointStore(repository))
        state.markProcessedRow("sent")
        state.deferRow("retry", "DRAFT_MODEL_FAILURE", 1_000L)
        val checkpoint = repository.value
        state.recordVerifiedReturnReceipt("historical")
        assertFalse(state.hasVerifiedReturnReceipts())
        state.recordRunSendReceipt("new-1")
        state.recordRunSendReceipt("new-1")
        state.recordRunSendReceipt("new-2")
        state.recordVerifiedReturnReceipt("new-2")
        state.recordVerifiedReturnReceipt("new-2")
        state.recordVerifiedReturnReceipt("new-1")
        assertTrue(state.hasVerifiedReturnReceipts())
        assertEquals(listOf("new-2", "new-1"), state.consumeVerifiedReturnReceipts())
        assertTrue(state.consumeVerifiedReturnReceipts().isEmpty())
        state.recordRunSendReceipt("late")
        state.clearRunReturnReceipts()
        state.recordVerifiedReturnReceipt("late")
        assertFalse(state.hasVerifiedReturnReceipts())
        assertEquals(checkpoint, repository.value)
        assertTrue(state.isProcessedRow("sent"))
        assertTrue(state.isDeferredRow("retry"))
    }

    @Test fun entryRuntimeResetDoesNotChangeNavigationPhaseOrExistingStabilityEvidence() {
        val nav = MomoSayHiNavigationFlowController()
        nav.beginEntryNavigation()
        nav.receivedGreetingsEntryTapPending = true
        nav.manualReceivedGreetingsArrivalProbeActive = true
        nav.sayHiCardListTapPending = true
        nav.receivedGreetingsEntryTapAtMs = 1_000L
        nav.sayHiCardListTapAtMs = 1_001L
        nav.lastSayHiCardListTapAtMs = 1_002L
        nav.lastReceivedGreetingsEntryTapAtMs = 1_003L
        nav.lastReceivedGreetingsEntryDiagnostic = "fixture"
        nav.lastReceivedGreetingsEntryDiagnosticAtMs = 1_004L
        nav.lastReceivedGreetingsNavigationWaitActivityClass = "fixture"
        assertFalse(nav.observeStableCardTarget("card-window", "target", 1_000L))
        nav.resetEntryNavigationRuntime()
        assertFalse(nav.receivedGreetingsEntryTapPending)
        assertFalse(nav.manualReceivedGreetingsArrivalProbeActive)
        assertFalse(nav.sayHiCardListTapPending)
        assertEquals(listOf(0L, 0L, 0L, 0L, 0L), listOf(
            nav.receivedGreetingsEntryTapAtMs, nav.sayHiCardListTapAtMs, nav.lastSayHiCardListTapAtMs,
            nav.lastReceivedGreetingsEntryTapAtMs, nav.lastReceivedGreetingsEntryDiagnosticAtMs))
        assertEquals("", nav.lastReceivedGreetingsEntryDiagnostic)
        assertEquals("", nav.lastReceivedGreetingsNavigationWaitActivityClass)
        assertEquals(MomoSayHiNavigationPhase.STABILIZING_PROFILE_CARD, nav.phase)
        assertTrue(nav.observeStableCardTarget("card-window", "target", 1_250L))
        assertTrue(nav.markCardListTapSubmitted("card-command", "card-window", "target"))
        assertFalse(nav.observeStableReceivedList("list-window", "list", 2_000L))
        assertTrue(nav.observeStableReceivedList("list-window", "list", 2_250L))
    }
}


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
        assertTrue(nav.markCardListTapSubmitted("card-command", "card", "list"))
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

class MomoSayHiProfileParserTest {
    @Test fun parsesExplicitProfileEvidence() {
        val profile = MomoSayHiProfileParser.parse(
            listOf("萧荧", "在线 · 0.59km", "女", "30岁", "他月收入1万元，身高165cm，旅游四方")
        )
        assertEquals(EvidenceStatus.CONFIRMED, profile.age.status)
        assertEquals(30, profile.age.value)
        assertEquals(EvidenceStatus.CONFIRMED, profile.distanceKm.status)
        assertEquals(0.59, profile.distanceKm.value!!, 0.0001)
        assertEquals(true, profile.online.value)
        assertEquals(Gender.FEMALE, profile.gender.value)
        assertTrue(profile.biography.value!!.contains("月收入"))
    }

    @Test fun parsesExplicitListMetadataAndConvertsMetersToKilometers() {
        val metadata = MomoSayHiProfileParser.parseListMetadata(
            listOf("♀28", "500m", "在线")
        )

        assertEquals(28, metadata.age.value)
        assertEquals(Gender.FEMALE, metadata.gender.value)
        assertEquals(0.5, metadata.distanceKm.value!!, 0.0001)
        assertEquals(true, metadata.online.value)
    }

    @Test fun reportsConflictingOnlineEvidenceInsteadOfChoosingOneState() {
        val metadata = MomoSayHiProfileParser.parseListMetadata(listOf("在线", "离线"))

        assertEquals(EvidenceStatus.CONFLICT, metadata.online.status)
        assertNull(metadata.online.value)
    }

    @Test fun doesNotGuessMissingGenderOrOnlineState() {
        val profile = MomoSayHiProfileParser.parse(listOf("某用户", "30岁", "0.59km"))
        assertEquals(EvidenceStatus.UNKNOWN, profile.gender.status)
        assertEquals(EvidenceStatus.UNKNOWN, profile.online.status)
    }

    @Test fun conflictingAgesAreNotSilentlyResolved() {
        val profile = MomoSayHiProfileParser.parse(listOf("30岁", "31岁"))
        assertEquals(EvidenceStatus.CONFLICT, profile.age.status)
        assertNull(profile.age.value)
    }

    @Test fun classifiesOnlyObservedActivitiesAndViewIds() {
        assertEquals(
            MomoSayHiPageKind.UNKNOWN,
            MomoSayHiPageContract.classify(
                MomoSayHiPageContract.LIST_ACTIVITY,
                setOf(MomoSayHiPageContract.LIST_VIEW_ID)
            )
        )
        assertEquals(
            MomoSayHiPageKind.RECEIVED_GREETINGS_LIST,
            MomoSayHiPageContract.classify(
                MomoSayHiPageContract.LIST_ACTIVITY,
                setOf(MomoSayHiPageContract.LIST_VIEW_ID),
                receivedGreetingsListFingerprintConfirmed = true
            )
        )
        assertEquals(
            MomoSayHiPageKind.GREETING_PROFILE_CARD,
            MomoSayHiPageContract.classify(
                MomoSayHiPageContract.CARD_ACTIVITY,
                setOf(MomoSayHiPageContract.CARD_CONTENT_VIEW_ID)
            )
        )
        assertEquals(
            MomoSayHiPageKind.UNKNOWN,
            MomoSayHiPageContract.classify("unknown", emptySet())
        )
        assertEquals(MomoSayHiPageKind.RECEIVED_GREETINGS_LIST,
            MomoSayHiPageContract.classify(MomoSayHiPageContract.CARD_ACTIVITY,
                setOf(MomoSayHiPageContract.CARD_CLOSE_VIEW_ID), receivedGreetingsListFingerprintConfirmed = true))
        assertEquals(MomoSayHiPageKind.UNKNOWN,
            MomoSayHiPageContract.classify("", emptySet(),
                receivedGreetingsListFingerprintConfirmed = true, foregroundCardStructureConfirmed = true))
    }
}

class R02GreetingsTraceTest {
    @Test
    fun visitFilterNeverErasesRecoveryOrConfirmedWorkAcrossReentry() {
        val repository = InMemoryRepository()
        val state = MomoSayHiTraversalState(MomoSayHiTraversalCheckpointStore(repository))
        val settings = ConversationFilterSettings(maxLastActiveMinutes = 60)
        val evidence = ConversationFilterEvidence(lastActiveMinutes = 240)
        val decision = ConversationFilterDecision(ConversationFilterResult.EXCLUDE, ConversationFilterReason.ACTIVE_TIME_EXCEEDED)
        val keys = listOf("a".repeat(64), "b".repeat(64))
        val trace = mutableListOf<String>()
        state.markProcessedRow("sent")
        val deferred = state.deferRow("recover", "DRAFT_MODEL_FAILURE", 1_000L)
        trace += "retry:${deferred.delayMs}"
        state.observeVerifiedViewport(keys)
        state.updateFilterSettings(settings)
        val checkpoint = repository.value
        trace += "filter:${state.recordListFilterDecision("excluded", evidence, decision)}:${state.isFilterSkipped("excluded", evidence)}"
        trace += "durable-unchanged:${checkpoint == repository.value}"
        state.suspendTraversal(preserveTraversal = true)
        state.updateFilterSettings(settings)
        trace += "reentry:${state.isFilterSkipped("excluded", evidence)}:${state.observeVerifiedViewport(keys)}"
        trace += "retained:${state.isProcessedRow("sent")}:${state.isDeferredRow("recover")}"
        trace += "due:${state.isDeferredRetryDue("recover", 2_499L)}:${state.isDeferredRetryDue("recover", 2_500L)}"
        assertEquals(listOf("retry:1500", "filter:true:true", "durable-unchanged:true",
            "reentry:false:CONTINUE", "retained:true:true", "due:false:true"), trace)
    }


}


class MomoSayHiSafeTargetValidationRetryPolicyTest {
    @Test
    fun permitsInitialAttemptAndTwoRetriesThenStops() {
        var failures = 0

        assertTrue(MomoSayHiSafeTargetValidationRetryPolicy.shouldRetry(failures))
        failures = MomoSayHiSafeTargetValidationRetryPolicy.recordFailure(failures)
        assertTrue(MomoSayHiSafeTargetValidationRetryPolicy.shouldRetry(failures))
        failures = MomoSayHiSafeTargetValidationRetryPolicy.recordFailure(failures)
        assertTrue(MomoSayHiSafeTargetValidationRetryPolicy.shouldRetry(failures))
        failures = MomoSayHiSafeTargetValidationRetryPolicy.recordFailure(failures)

        assertEquals(3, failures)
        assertFalse(MomoSayHiSafeTargetValidationRetryPolicy.shouldRetry(failures))
    }

    @Test
    fun failureCountIsCappedAndCannotReopenRetryBudget() {
        val failures = MomoSayHiSafeTargetValidationRetryPolicy.recordFailure(100)

        assertEquals(MomoSayHiSafeTargetValidationRetryPolicy.MAX_FAILURES, failures)
        assertFalse(MomoSayHiSafeTargetValidationRetryPolicy.shouldRetry(failures))
    }
}
