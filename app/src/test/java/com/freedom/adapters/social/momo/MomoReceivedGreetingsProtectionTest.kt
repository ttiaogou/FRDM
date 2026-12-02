package com.freedom.adapters.social.momo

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
import com.freedom.features.aireply.ports.MomoSayHiTraversalCheckpointRecord
import com.freedom.features.aireply.ports.MomoSayHiTraversalCheckpointRepository
import com.freedom.core.runtime.RunMode
import com.freedom.core.runtime.TargetAppReadinessController
import com.freedom.core.runtime.TargetAppReadinessEvidence

/** Platform-specific support for B02; not another business golden entry. */
class MomoReceivedGreetingsProtectionTest {

    @Test
    fun cardListControlRequiresUniqueClickableContainedLabelAndExpectedPage() {
        val fixture = CardListTargetFixture()
        fixture.acceptsOnlyClickableCloseContainerWithExactListLabel()
        fixture.rejectsMissingOrAmbiguousListLabel()
        fixture.rejectsNonClickableOrDuplicateCloseContainer()
        fixture.rejectsCardActionControlWhenActivityOrBoundsDoNotMatch()
    }

    @Test
    fun cardListControlRequiresMatchingFreshGeometryAndWindow() =
        CardListTargetFixture().requiresTwoFreshSnapshotsToPreserveSameTargetGeometry()

    private class CardListTargetFixture {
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

        fun rejectsCardActionControlWhenActivityOrBoundsDoNotMatch() {
            val wrongActivity = cardTree().copy(
                window = WindowRef("com.immomo.momo", MomoSayHiPageContract.LIST_ACTIVITY, 1L, 7)
            )
            val outside = cardTree(controlBounds = rect(405, 8, 530, 72), labelBounds = rect(418, 22, 490, 58))
            assertEquals(
                "NOT_SAYHI_CARD_ACTIVITY",
                (MomoSayHiCardListTapPolicy.evaluate(wrongActivity, 512, 910) as MomoSayHiCardListTapDecision.Rejected).reason
            )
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
                node(listOf(0, 1), "android.widget.TextView", "", labelBounds, text = labelText)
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
            editable = false, selected = false, focused = false, childCount = childCount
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
        private val inspector = MomoSayHiNavigationEvidenceInspector()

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
    fun intermediateListActivityBeforeCardCannotStartListTraversal() = CardNavigationFixture().intermediateListActivityBeforeCardCannotStartListTraversal()

    @Test
    fun changedCardWindowOrTargetRestartsStabilityCount() = CardNavigationFixture().changedCardWindowOrTargetRestartsStabilityCount()

    @Test
    fun listMustBeConfirmedOnlyAfterCardListTapAndTwoStableListSnapshots() = CardNavigationFixture().listMustBeConfirmedOnlyAfterCardListTapAndTwoStableListSnapshots()

    private class CardNavigationFixture {
        private val controller = MomoSayHiNavigationFlowController(
            requiredStableSamples = 2,
            minimumStableSampleIntervalMs = 250L
        )

        fun intermediateListActivityBeforeCardCannotStartListTraversal() {
            controller.beginEntryNavigation()

            assertTrue(controller.isWaitingForCard())
            assertFalse(controller.isReceivedListConfirmed())
            assertEquals(MomoSayHiNavigationPhase.WAITING_FOR_PROFILE_CARD, controller.phase)
        }

        fun changedCardWindowOrTargetRestartsStabilityCount() {
            controller.beginEntryNavigation()
            assertFalse(controller.observeStableCardTarget("card-window-a", "target-a", 1_000L))
            assertFalse(controller.observeStableCardTarget("card-window-b", "target-a", 1_300L))
            assertFalse(controller.observeStableCardTarget("card-window-b", "target-b", 1_600L))
            assertTrue(controller.observeStableCardTarget("card-window-b", "target-b", 1_900L))
        }

        fun listMustBeConfirmedOnlyAfterCardListTapAndTwoStableListSnapshots() {
            controller.beginEntryNavigation()
            assertFalse(controller.observeStableReceivedList("list-window", "list@0,100", 1_000L))
            assertFalse(controller.isReceivedListConfirmed())

            assertFalse(controller.observeStableCardTarget("card-window", "close/list", 1_100L))
            assertTrue(controller.observeStableCardTarget("card-window", "close/list", 1_400L))
            assertTrue(controller.markCardListTapSubmitted())

            assertFalse(controller.observeStableReceivedList("list-window", "list@0,100", 1_500L))
            assertFalse(controller.isReceivedListConfirmed())
            assertTrue(controller.observeStableReceivedList("list-window", "list@0,100", 1_800L))
            assertTrue(controller.isReceivedListConfirmed())
        }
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
        private class FakeScheduler : MomoSayHiSnapshotTaskScheduler {
            data class Scheduled(val task: Runnable, val delayMs: Long)
            val scheduled = mutableListOf<Scheduled>()
            val removed = mutableListOf<Runnable>()

            override fun postDelayed(task: Runnable, delayMs: Long) {
                scheduled += Scheduled(task, delayMs)
            }

            override fun remove(task: Runnable) {
                removed += task
                scheduled.removeAll { it.task === task }
            }

            fun runNext() {
                val next = scheduled.removeAt(0)
                next.task.run()
            }
        }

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
                taskScheduler = scheduler,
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
                taskScheduler = scheduler,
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
            assertEquals(MomoSayHiTraversalState.ViewportResume.REANCHOR_TO_TOP,
                state.observeVerifiedViewport(listOf("c".repeat(64), "c".repeat(64))))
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
        private val policy = MomoSayHiListReturnConfirmationPolicy(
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
            assertEquals("CLICK_SOURCE_UNAVAILABLE", (missing as MomoSayHiRowClickHitResult.Rejected).reason)
            val notClickable = MomoSayHiRowClickHitPolicy.evaluate(
                safeArea, "row", null, ScreenRect(0, 700, 720, 810), false
            )
            assertEquals("ROW_CLICK_SOURCE_NOT_CLICKABLE", (notClickable as MomoSayHiRowClickHitResult.Rejected).reason)
        }
    }
}
