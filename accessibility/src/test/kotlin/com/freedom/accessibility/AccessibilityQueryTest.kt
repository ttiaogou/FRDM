package com.freedom.accessibility

import com.freedom.accessibility.api.*
import com.freedom.accessibility.query.QueryAdmission
import com.freedom.accessibility.query.editorActualText
import com.freedom.accessibility.query.ReadBudget
import com.freedom.accessibility.query.matchesTargetNode
import com.freedom.accessibility.query.matchesReadWindow
import com.freedom.accessibility.query.selectFaultTarget
import com.freedom.accessibility.capture.nodeTextAllowed
import com.freedom.accessibility.query.verifiedGestureVisualization
import android.view.accessibility.AccessibilityWindowInfo
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class AccessibilityQueryTest {
    @Test fun exactNodeBudgetIsCompleteButExtraAttemptIsExplicitlyPartial() {
        val budget = ReadBudget(maxNodes = 2, clock = { 0L })
        assertTrue(budget.visit(0))
        assertTrue(budget.visit(1))
        assertEquals(AccessibilityReadResult.Success(2), budget.result(2))
        assertFalse(budget.visit(1))
        assertEquals(AccessibilityReadResult.Partial(2, ReadRejection.BUDGET_EXCEEDED), budget.result(2))
    }

    @Test fun depthAndMonotonicTimeLimitsRejectFurtherTraversal() {
        var now = 0L
        val depth = ReadBudget(maxDepth = 2, clock = { now })
        assertTrue(depth.visit(0))
        assertTrue(depth.visit(1))
        assertFalse(depth.visit(2))
        val time = ReadBudget(maxNanos = 50L, clock = { now })
        assertTrue(time.visit(0))
        now = 50L
        assertFalse(time.timeAvailable())
        assertFalse(time.visit(1))
        assertEquals(AccessibilityReadResult.Partial("prefix", ReadRejection.BUDGET_EXCEEDED), time.result("prefix"))
    }

    @Test fun fullTreeBudgetAllowsLargerPagesAndReportsSpecificExceededLimit() {
        var now = 0L
        val nodes = ReadBudget.fullTree { now }
        repeat(5000) { assertTrue(nodes.visit(0)) }
        assertEquals(AccessibilityReadResult.Success(5000), nodes.result(5000))
        assertFalse(nodes.visit(0))
        assertEquals(AccessibilityReadResult.Partial(5000, ReadRejection.BUDGET_NODES), nodes.result(5000))

        val depth = ReadBudget.fullTree { now }
        assertTrue(depth.visit(63))
        assertFalse(depth.visit(64))
        assertEquals(ReadRejection.BUDGET_DEPTH, depth.reason)

        val time = ReadBudget.fullTree { now }
        now = 1_499_999_999L
        assertTrue(time.visit(0))
        now = 1_500_000_000L
        assertFalse(time.visit(0))
        assertEquals(ReadRejection.BUDGET_TIME, time.reason)

        val field = ReadBudget.fullTree { now }
        assertEquals(4096, field.field("字".repeat(4096))!!.length)
        assertNull(field.reason)
        assertEquals(4096, field.field("字".repeat(4097))!!.length)
        assertEquals(ReadRejection.BUDGET_FIELD, field.reason)

        val lightweight = ReadBudget(clock = { now })
        now += 50_000_000L
        assertFalse(lightweight.timeAvailable())
        assertEquals(ReadRejection.BUDGET_EXCEEDED, lightweight.reason)
    }

    @Test fun missingNodeAndNormalEmptyValueRemainDistinct() {
        val budget = ReadBudget(clock = { 0L })
        assertEquals(AccessibilityReadResult.Success(emptyList<Int>()), budget.result(emptyList<Int>()))
        val rootIssues = budget.issueCount
        budget.mark(ReadRejection.NODE_UNAVAILABLE)
        val siblingIssues = budget.issueCount
        assertTrue(budget.visit(1))
        assertEquals(siblingIssues, budget.issueCount)
        budget.mark(ReadRejection.NODE_UNAVAILABLE)
        assertNotEquals(siblingIssues, budget.issueCount)
        assertNotEquals(rootIssues, budget.issueCount)
        assertEquals(AccessibilityReadResult.Partial(emptyList<Int>(), ReadRejection.NODE_UNAVAILABLE),
            budget.result(emptyList<Int>()))
    }

    @Test fun snapshotChildrenAreDetachedAndCannotBeMutated() {
        val bounds = ScreenBounds(1, 2, 3, 4)
        val original = arrayListOf(NodeSnapshot("child", null, null, null, bounds, true, false, emptyList(), false))
        val actions = arrayListOf(16, 4096)
        val root = NodeSnapshot("root", null, null, null, bounds, true, false, original, false,
            originalChildCount = 1, indexInParent = -1, depth = 0, boundsInParent = bounds, actionIds = actions)
        original.clear()
        actions.clear()
        assertEquals(listOf(16, 4096), root.actionIds)
        assertTrue(runCatching { (root.actionIds as MutableList<Int>).clear() }.isFailure)
        assertEquals(1, root.originalChildCount)
        assertEquals(0, root.depth)
        assertEquals(-1, root.indexInParent)
        assertEquals(bounds, root.boundsInParent)
        assertEquals(1, root.children.size)
        assertTrue(runCatching { (root.children as MutableList<NodeSnapshot>).clear() }.isFailure)
        assertEquals(1, root.children.size)
        assertEquals(ScreenBounds(1, 2, 3, 4), root.bounds)
    }

    @Test fun concurrentQueryIsRejectedWithoutWaitingAndPermitIsReleasedOnFailure() {
        val admission = QueryAdmission()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val result = AtomicReference<AccessibilityReadResult<Int>>()
        val worker = Thread {
            result.set(admission.run {
                entered.countDown()
                check(release.await(3, TimeUnit.SECONDS))
                AccessibilityReadResult.Success(1)
            })
        }
        worker.start()
        try {
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY),
                admission.run { AccessibilityReadResult.Success(2) })
            // Business reads and business screenshots cannot block fault screenshots.
            // Each purpose remains bounded; no second platform implementation.
            assertEquals(AccessibilityReadResult.Success(5),
                admission.run(screenshotRequest = true) {
                    assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY),
                        admission.run(screenshotRequest = true) { AccessibilityReadResult.Success(0) })
                    assertEquals(AccessibilityReadResult.Success(4),
                        admission.run(screenshotRequest = true, purpose = CapturePurpose.FAULT_EVIDENCE) {
                            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY),
                                admission.run(screenshotRequest = true, purpose = CapturePurpose.FAULT_EVIDENCE) {
                                    AccessibilityReadResult.Success(0)
                                })
                            assertEquals(AccessibilityReadResult.Success(12),
                                admission.run(purpose = CapturePurpose.FAULT_EVIDENCE) {
                                    assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY),
                                        admission.run(purpose = CapturePurpose.FAULT_EVIDENCE) { AccessibilityReadResult.Success(0) })
                                    AccessibilityReadResult.Success(12)
                                })
                            AccessibilityReadResult.Success(4)
                        })
                    AccessibilityReadResult.Success(5)
                })
        } finally { release.countDown(); worker.join(3000) }
        assertFalse(worker.isAlive)
        assertEquals(AccessibilityReadResult.Success(1), result.get())
        assertTrue(runCatching { admission.run<Int> { error("platform failure") } }.isFailure)
        assertEquals(AccessibilityReadResult.Success(3), admission.run { AccessibilityReadResult.Success(3) })
        assertEquals(AccessibilityReadResult.Success(6),
            admission.run(screenshotRequest = true) {
                assertEquals(AccessibilityReadResult.Success(7), admission.run { AccessibilityReadResult.Success(7) })
                assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY),
                    admission.run(screenshotRequest = true) { AccessibilityReadResult.Success(0) })
                AccessibilityReadResult.Success(6)
            })
        assertTrue(runCatching {
            admission.run<Int>(screenshotRequest = true) { error("screenshot failure") }
        }.isFailure)
        assertEquals(AccessibilityReadResult.Success(8),
            admission.run(screenshotRequest = true) { AccessibilityReadResult.Success(8) })
        assertEquals(AccessibilityReadResult.Success(9),
            admission.run { AccessibilityReadResult.Success(9) })
        assertTrue(runCatching {
            admission.run<Int>(screenshotRequest = true, purpose = CapturePurpose.FAULT_EVIDENCE) {
                error("fault screenshot failure")
            }
        }.isFailure)
        assertTrue(runCatching {
            admission.run<Int>(purpose = CapturePurpose.FAULT_EVIDENCE) { error("fault tree failure") }
        }.isFailure)
        assertEquals(AccessibilityReadResult.Success(13),
            admission.run(purpose = CapturePurpose.FAULT_EVIDENCE) { AccessibilityReadResult.Success(13) })
        assertEquals(AccessibilityReadResult.Success(10),
            admission.run(screenshotRequest = true, purpose = CapturePurpose.FAULT_EVIDENCE) {
                assertEquals(AccessibilityReadResult.Success(11),
                    admission.run(screenshotRequest = true) { AccessibilityReadResult.Success(11) })
                AccessibilityReadResult.Success(10)
            })
    }

    @Test fun foreignUnknownAndWrongWindowNodesCannotEnterTargetSnapshot() {
        assertTrue(matchesTargetNode("target.app", 4, "target.app", 4))
        assertFalse(matchesTargetNode(null, 4, "target.app", 4))
        assertFalse(matchesTargetNode("foreign.app", 4, "target.app", 4))
        assertFalse(matchesTargetNode("target.app", 5, "target.app", 4))
    }

    private data class FaultWindow(val id: Int, val active: Boolean, val owner: ReadRejection? = null)

    @Test fun faultSelectionPreservesActiveTargetAndLegacyScreenshotRange() {
        val active = FaultWindow(1, true)
        val other = FaultWindow(2, false)
        val foreign = FaultWindow(3, true, ReadRejection.NOT_TARGET)
        val reads = mutableListOf<Int>()
        fun select(windows: List<FaultWindow>, allowInactive: Boolean): AccessibilityReadResult<Int> {
            reads.clear()
            return selectFaultTarget(windows, allowInactive, ReadBudget(clock = { 0L }), { true },
                { it.active }, { window ->
                    reads += window.id
                    window.owner?.let { AccessibilityReadResult.Rejected(it) }
                        ?: AccessibilityReadResult.Success(window.id)
                }, { error("No discarded acquired root expected") })
        }
        assertEquals(AccessibilityReadResult.Success(1), select(listOf(other, active), true))
        assertEquals(listOf(1), reads)
        assertEquals(AccessibilityReadResult.Success(1), select(listOf(other, active), false))
        assertEquals(listOf(1), reads)
        assertEquals(ReadRejection.NO_WINDOW,
            (select(listOf(other), false) as AccessibilityReadResult.Rejected).reason)
        assertTrue(reads.isEmpty())
        assertEquals(ReadRejection.NOT_TARGET,
            (select(listOf(foreign, other), false) as AccessibilityReadResult.Rejected).reason)
        assertEquals(listOf(3), reads)
        assertEquals(AccessibilityReadResult.Success(2), select(listOf(foreign, other), true))
        assertEquals(listOf(3, 2), reads)
        assertEquals(AccessibilityReadResult.Success(2), select(listOf(other), true))
        assertEquals(listOf(2), reads)
    }

    @Test fun faultSelectionRejectsAmbiguityUnknownRootAndIncompleteListWithoutLeakingRoots() {
        val first = FaultWindow(1, false)
        val second = FaultWindow(2, false)
        val released = mutableListOf<Int>()
        val reads = mutableListOf<Int>()
        fun select(windows: List<FaultWindow>): ReadRejection {
            released.clear()
            reads.clear()
            val result = selectFaultTarget(windows, true, ReadBudget(clock = { 0L }), { true },
                { it.active }, { window ->
                    reads += window.id
                    window.owner?.let { AccessibilityReadResult.Rejected(it) }
                        ?: AccessibilityReadResult.Success(window.id)
                }, { released += it })
            return (result as AccessibilityReadResult.Rejected).reason
        }
        assertEquals(ReadRejection.AMBIGUOUS_WINDOW, select(listOf(first, second)))
        assertEquals(listOf(2, 1), released)
        for (reason in listOf(ReadRejection.WINDOW_PACKAGE_UNKNOWN, ReadRejection.NODE_UNAVAILABLE, ReadRejection.STALE)) {
            assertEquals(reason, select(listOf(first, second.copy(owner = reason))))
            assertEquals(listOf(1), released)
        }
        assertEquals(ReadRejection.BUDGET_EXCEEDED, select(List(65) { first.copy(id = it) }))
        assertTrue(reads.isEmpty())
        assertTrue(released.isEmpty())
        assertEquals(ReadRejection.NO_WINDOW, select(emptyList()))
        assertEquals(ReadRejection.NOT_TARGET, select(listOf(second.copy(owner = ReadRejection.NOT_TARGET))))
    }

    @Test fun faultSelectionReleasesIdentityOnScopeLossDeadlineAndPlatformException() {
        val windows = listOf(FaultWindow(1, false), FaultWindow(2, false))
        for (reason in listOf(ReadRejection.STALE, ReadRejection.BUDGET_TIME, ReadRejection.PLATFORM_ERROR)) {
            var current = true
            var now = 0L
            val released = mutableListOf<Int>()
            val result = runCatching {
                selectFaultTarget(windows, true, ReadBudget(maxNanos = 50L, clock = { now }, detailed = true),
                    { current }, { it.active }, { window ->
                        if (window.id == 2) {
                            when (reason) {
                                ReadRejection.STALE -> current = false
                                ReadRejection.BUDGET_TIME -> now = 50L
                                else -> error("platform read failed")
                            }
                        }
                        AccessibilityReadResult.Success(window.id)
                    }, { released += it })
            }
            if (reason == ReadRejection.PLATFORM_ERROR) {
                assertTrue(result.isFailure)
                assertEquals(listOf(1), released)
            } else {
                assertEquals(reason, (result.getOrThrow() as AccessibilityReadResult.Rejected).reason)
                assertEquals(listOf(2, 1), released)
            }
        }
    }

    @Test fun singleWindowReadRequiresUnchangedTargetAndActualRoot() {
        val target = WindowSnapshot(4, "target.app", AccessibilityWindowInfo.TYPE_APPLICATION,
            ScreenBounds(0, 0, 720, 1600), true, true)
        assertTrue(matchesReadWindow(target, target.copy(), "target.app", 4))
        assertFalse(matchesReadWindow(target, target.copy(windowId = 5), "target.app", 5))
        assertFalse(matchesReadWindow(target, target.copy(bounds = ScreenBounds(0, 0, 720, 1500)), "target.app", 4))
        assertFalse(matchesReadWindow(target, target.copy(isActive = false), "target.app", 4))
        assertFalse(matchesReadWindow(target, target.copy(isFocused = false), "target.app", 4))
        assertFalse(matchesReadWindow(target, target.copy(type = AccessibilityWindowInfo.TYPE_SYSTEM), "target.app", 4))
        assertFalse(matchesReadWindow(target, target, "foreign.app", 4))
        assertFalse(matchesReadWindow(target, target, null, 4))
        assertFalse(matchesReadWindow(target, target, "target.app", 5))
    }

    @Test fun faultReadScopeIgnoresContentAndTopologyRevisionButNotActualAuthorization() {
        val expected = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
            AccessibilityTarget("com.example.target"), 1, 1, true, 7, 4)
        val later = expected.copy(windowRevision = 19, windowTopologyRevision = 8, interruptCount = 1)
        assertTrue(later.sameCaptureScope(expected, CapturePurpose.FAULT_EVIDENCE))
        assertFalse(later.sameCaptureScope(expected, CapturePurpose.BUSINESS))
        assertFalse(later.copy(authorization = AccessibilityAuthorization.NOT_GRANTED)
            .sameCaptureScope(expected, CapturePurpose.FAULT_EVIDENCE))
        assertFalse(later.copy(target = AccessibilityTarget("com.example.other"))
            .sameCaptureScope(expected, CapturePurpose.FAULT_EVIDENCE))
        assertFalse(later.copy(connectionGeneration = 2)
            .sameCaptureScope(expected, CapturePurpose.FAULT_EVIDENCE))
    }

    @Test fun captureRetainsPurposeSpecificTargetRevisionContract() {
        // Fault read scope ignores topology notifications, but business scope does not.
        val expected = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
            AccessibilityTarget("com.example.target"), 1, 1, true, 4, 7)
        assertTrue(expected.copy(windowTopologyRevision = 8).sameCaptureScope(expected, CapturePurpose.FAULT_EVIDENCE))
        assertFalse(expected.copy(windowTopologyRevision = 8).sameCaptureScope(expected, CapturePurpose.BUSINESS))
    }

    @Test fun onlyVerifiedOwnNoninteractiveOverlayMayPassWindowGuard() {
        val self = WindowObstruction.Owner.SELF
        val other = WindowObstruction.Owner.OTHER
        val unknown = WindowObstruction.Owner.UNKNOWN
        val overlay = AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
        fun verified(
            type: Int = overlay,
            active: Boolean = false,
            focused: Boolean = false,
            rootId: Int? = 7,
            owner: WindowObstruction.Owner = self,
            marker: Boolean = true,
            interactive: Boolean = false
        ) = verifiedGestureVisualization(7, type, active, focused, rootId, owner, marker, interactive)
        assertTrue(verified())
        assertFalse(verified(owner = unknown, rootId = null))
        assertFalse(verified(owner = other))
        assertFalse(verified(marker = false))
        assertFalse(verified(rootId = 8))
        assertFalse(verified(interactive = true))
        assertFalse(verified(active = true))
        assertFalse(verified(focused = true))
        assertFalse(verified(type = AccessibilityWindowInfo.TYPE_SYSTEM))
        assertFalse(verified(type = AccessibilityWindowInfo.TYPE_APPLICATION))
    }

    @Test fun nodeTextRequiresExplicitRequestAndExcludesSensitiveInputs() {
        assertTrue(nodeTextAllowed(true, false, false))
        assertFalse(nodeTextAllowed(false, false, false))
        assertFalse(nodeTextAllowed(true, true, false))
        assertFalse(nodeTextAllowed(true, false, true))
        assertFalse(nodeTextAllowed(true, true, true))
        assertTrue(nodeTextAllowed(true, false, false, "android.widget.TextView"))
        assertFalse(nodeTextAllowed(true, false, false, "android.widget.EditText"))
        assertFalse(nodeTextAllowed(true, false, false, "android.widget.TextView", hasSetTextAction = true))
        assertFalse(nodeTextAllowed(true, false, true, "android.widget.TextView", hasSetTextAction = true))
        // Descendants of sensitive inputs inherit the false permission.
        assertFalse(nodeTextAllowed(nodeTextAllowed(true, true, false), false, false))
    }

    @Test fun editorHintIsNotDraftAndUnavailableTextIsNotInvented() {
        assertEquals("", editorActualText(true, "请输入文字"))
        assertEquals("", editorActualText(false, ""))
        assertEquals("真实草稿", editorActualText(false, "真实草稿"))
        assertEquals(null, editorActualText(false, null))
        assertEquals(null, editorActualText(false, "字".repeat(2001)))
    }

    @Test fun deadlineReturnsBeforePhysicalDrainAndDiscardsLateResult() {
        val admission = QueryAdmission(waitMillis = 150)
        val entered = CountDownLatch(1)
        val drain = CountDownLatch(1)
        val physicalEnded = CountDownLatch(1)
        val lateAllowed = AtomicReference<Boolean>()
        val result = AtomicReference<AccessibilityReadResult<Int>>()
        val caller = Thread {
            result.set(admission.run { current ->
                entered.countDown()
                try {
                    check(drain.await(5, TimeUnit.SECONDS))
                    lateAllowed.set(current())
                    AccessibilityReadResult.Success(1)
                } finally {
                    physicalEnded.countDown()
                }
            })
        }.apply { isDaemon = true; start() }
        try {
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            caller.join(2000)
            assertFalse("Caller must return while the platform call is still blocked", caller.isAlive)
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME, queryStage = "WAIT_DEADLINE"),
                result.get())
            assertEquals(1L, physicalEnded.count)
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY,
                queryStage = "TIMED_OUT_SLOT_OCCUPIED"),
                admission.run<Int> { error("No second physical query") })
            assertEquals(AccessibilityReadResult.Success(2),
                admission.run(screenshotRequest = true) { AccessibilityReadResult.Success(2) })
            assertEquals(AccessibilityReadResult.Success(4),
                admission.run(purpose = CapturePurpose.FAULT_EVIDENCE) { AccessibilityReadResult.Success(4) })
            assertEquals(AccessibilityReadResult.Success(5),
                admission.run(screenshotRequest = true, purpose = CapturePurpose.FAULT_EVIDENCE) {
                    AccessibilityReadResult.Success(5)
                })
        } finally {
            drain.countDown()
            caller.join(3000)
        }
        assertTrue(physicalEnded.await(3, TimeUnit.SECONDS))
        assertEquals(false, lateAllowed.get())
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        var fresh: AccessibilityReadResult<Int>
        do {
            fresh = admission.run { AccessibilityReadResult.Success(3) }
            if (fresh is AccessibilityReadResult.Rejected) Thread.sleep(10)
        } while (fresh is AccessibilityReadResult.Rejected && fresh.reason == ReadRejection.BUSY && System.nanoTime() < end)
        assertEquals(AccessibilityReadResult.Success(3), fresh)
    }

    @Test fun interruptedWaitRevokesLateWorkWithoutReleasingPhysicalSlot() {
        val admission = QueryAdmission(waitMillis = 5000)
        val entered = CountDownLatch(1)
        val drain = CountDownLatch(1)
        val ended = CountDownLatch(1)
        val lateAllowed = AtomicReference<Boolean>()
        val interrupted = AtomicReference<Boolean>()
        val result = AtomicReference<AccessibilityReadResult<Int>>()
        val caller = Thread {
            result.set(admission.run { current ->
                entered.countDown()
                try {
                    check(drain.await(5, TimeUnit.SECONDS))
                    lateAllowed.set(current())
                    AccessibilityReadResult.Success(1)
                } finally {
                    ended.countDown()
                }
            })
            interrupted.set(Thread.currentThread().isInterrupted)
        }.apply { isDaemon = true; start() }
        try {
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY),
                admission.run<Int> { error("Normal occupation must not be a deadline fault") })
            caller.interrupt()
            caller.join(2000)
            assertFalse(caller.isAlive)
            assertEquals(true, interrupted.get())
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE, queryStage = "WAIT_INTERRUPTED"),
                result.get())
            assertEquals(1L, ended.count)
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY),
                admission.run<Int> { error("No second physical query") })
        } finally {
            drain.countDown()
            caller.join(3000)
        }
        assertTrue(ended.await(3, TimeUnit.SECONDS))
        assertEquals(false, lateAllowed.get())
    }

}
