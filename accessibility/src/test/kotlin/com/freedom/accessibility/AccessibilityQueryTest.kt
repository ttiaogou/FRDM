package com.freedom.accessibility

import com.freedom.accessibility.api.*
import com.freedom.accessibility.query.QueryAdmission
import com.freedom.accessibility.screenshot.ScreenshotAdmission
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
        assertNull(budget.visit(0))
        assertNull(budget.visit(1))
        assertEquals(AccessibilityReadResult.Success(2), budget.result(2))
        assertEquals(ReadRejection.BUDGET_NODES, budget.visit(1))
        assertEquals(AccessibilityReadResult.Partial(2, ReadRejection.BUDGET_EXCEEDED), budget.result(2))
    }

    @Test fun depthAndMonotonicTimeLimitsRejectFurtherTraversal() {
        var now = 0L
        val depth = ReadBudget(maxDepth = 2, clock = { now })
        assertNull(depth.visit(0))
        assertNull(depth.visit(1))
        assertEquals(ReadRejection.BUDGET_DEPTH, depth.visit(2))
        val time = ReadBudget(maxNanos = 50L, clock = { now })
        assertNull(time.visit(0))
        now = 50L
        assertFalse(time.timeAvailable())
        assertEquals(ReadRejection.BUDGET_TIME, time.visit(1))
        assertEquals(AccessibilityReadResult.Partial("prefix", ReadRejection.BUDGET_EXCEEDED), time.result("prefix"))
    }

    @Test fun fullTreeBudgetAllowsLargerPagesAndReportsSpecificExceededLimit() {
        var now = 0L
        val nodes = ReadBudget.fullTree { now }
        repeat(5000) { assertNull(nodes.visit(0)) }
        assertEquals(AccessibilityReadResult.Success(5000), nodes.result(5000))
        assertEquals(ReadRejection.BUDGET_NODES, nodes.visit(0))
        assertEquals(AccessibilityReadResult.Partial(5000, ReadRejection.BUDGET_NODES), nodes.result(5000))
        assertEquals(AccessibilityReadResult.Partial(5000, ReadRejection.BUDGET_NODES,
            queryStage = "TREE_TRAVERSAL"), nodes.result(5000, QueryStage.TREE_TRAVERSAL))

        val depth = ReadBudget.fullTree { now }
        assertNull(depth.visit(63))
        assertEquals(ReadRejection.BUDGET_DEPTH, depth.visit(64))
        assertEquals(ReadRejection.BUDGET_DEPTH, depth.reason)

        val time = ReadBudget.fullTree { now }
        now = 1_499_999_999L
        assertNull(time.visit(0))
        now = 1_500_000_000L
        assertEquals(ReadRejection.BUDGET_TIME, time.visit(0))
        assertEquals(ReadRejection.BUDGET_TIME, time.reason)

        val field = ReadBudget.fullTree { now }
        val exact = field.field { "字".repeat(4096) }
        assertEquals(4096, exact.first!!.length)
        assertEquals(NodeSnapshot.FieldRead.COMPLETE, exact.second)
        assertNull(field.reason)
        val clipped = field.field { "字".repeat(4097) }
        assertEquals(4096, clipped.first!!.length)
        assertEquals(NodeSnapshot.FieldRead.TRUNCATED, clipped.second)
        assertEquals(ReadRejection.BUDGET_FIELD, field.reason)

        val lightweight = ReadBudget(clock = { now })
        now += 50_000_000L
        assertFalse(lightweight.timeAvailable())
        assertEquals(ReadRejection.BUDGET_EXCEEDED, lightweight.reason)
    }

    @Test fun individualFieldReadPreservesLimitsAndDistinguishesOmissionFromNull() {
        val budget = ReadBudget.fullTree { 0L }
        val state = NodeSnapshot.FieldRead.COMPLETE
        val (name, nameRead) = budget.field { "class".repeat(1000) }
        assertEquals(4096, name!!.length)
        assertEquals(NodeSnapshot.FieldRead.TRUNCATED, nameRead)
        assertEquals(ReadRejection.BUDGET_FIELD, budget.reason)
        val issues = budget.issueCount

        // An earlier field limit must not mark later independent fields incomplete.
        val (id, idRead) = budget.field { "actual-id" }
        assertEquals("actual-id", id)
        assertEquals(state, idRead)
        assertEquals((null as String?) to state, budget.field { null })
        assertEquals("" to state, budget.field { "" })
        val (text, textRead) = budget.field(NodeSnapshot.FieldRead.NOT_REQUESTED) {
            error("Unrequested text must not be read")
        }
        val (description, descriptionRead) = budget.field(NodeSnapshot.FieldRead.SUPPRESSED) {
            error("Suppressed text must not be read")
        }
        assertNull(text)
        assertNull(description)
        assertEquals(NodeSnapshot.FieldRead.NOT_REQUESTED, textRead)
        assertEquals(NodeSnapshot.FieldRead.SUPPRESSED, descriptionRead)
        assertEquals(issues, budget.issueCount)

        val bounds = ScreenBounds(0, 0, 10, 10)
        val snapshot = NodeSnapshot(name, id, text, description, bounds, true, false,
            emptyList(), true, classNameRead = nameRead, viewIdRead = idRead,
            textRead = textRead, contentDescriptionRead = descriptionRead)
        assertTrue(snapshot.truncated)
        assertEquals(NodeSnapshot.FieldRead.TRUNCATED, snapshot.classNameRead)
        assertEquals(state, snapshot.viewIdRead)
        assertEquals(NodeSnapshot.FieldRead.NOT_REQUESTED, snapshot.textRead)
        assertEquals(NodeSnapshot.FieldRead.SUPPRESSED, snapshot.contentDescriptionRead)
        assertEquals(AccessibilityReadResult.Partial(snapshot, ReadRejection.BUDGET_FIELD),
            budget.result(snapshot))

        val unrecorded = NodeSnapshot(null, null, null, null, bounds, true, false,
            emptyList(), false)
        assertEquals(NodeSnapshot.FieldRead.UNKNOWN, unrecorded.classNameRead)
        assertEquals(NodeSnapshot.FieldRead.UNKNOWN, unrecorded.viewIdRead)
        assertEquals(NodeSnapshot.FieldRead.UNKNOWN, unrecorded.textRead)
        assertEquals(NodeSnapshot.FieldRead.UNKNOWN, unrecorded.contentDescriptionRead)
    }

    @Test fun businessTreeUsesEnclosingDeadlineAndRetainsStructuralBudget() {
        val admission = QueryAdmission(clock = { 0L })
        val result = admission.run(operation = QueryOperation.NODE_SNAPSHOT) { current ->
            val budget = ReadBudget.fullTree(maxNanos = null, clock = {
                error("Business tree must not start or consult a second clock")
            })
            repeat(5000) { assertNull(budget.visit(0)) }
            assertEquals(ReadRejection.BUDGET_NODES, budget.visit(0))
            assertEquals(ReadRejection.BUDGET_NODES, budget.reason)
            assertTrue(current())
            budget.result(5000)
        }
        assertEquals(AccessibilityReadResult.Partial(5000, ReadRejection.BUDGET_NODES), result)

        // A business tree without its own clock is still subject to the admission
        // deadline. Use the existing injected monotonic clock, not a longer wait.
        val now = java.util.concurrent.atomic.AtomicLong(0)
        val bounded = QueryAdmission(clock = now::get)
        val expired = bounded.run(operation = QueryOperation.NODE_SNAPSHOT) { current ->
            val budget = ReadBudget.fullTree(maxNanos = null)
            assertTrue(current())
            assertNull(budget.visit(0))
            now.set(1_500_000_000L)
            assertFalse(current())
            budget.result(1)
        }
        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME,
            queryStage = "WAIT_DEADLINE"), expired)
    }

    @Test fun missingNodeAndNormalEmptyValueRemainDistinct() {
        val budget = ReadBudget(clock = { 0L })
        assertEquals(AccessibilityReadResult.Success(emptyList<Int>()), budget.result(emptyList<Int>()))
        val rootIssues = budget.issueCount
        budget.mark(ReadRejection.NODE_UNAVAILABLE)
        val siblingIssues = budget.issueCount
        assertNull(budget.visit(1))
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

    @Test fun pageFactRetainsActualPlatformScopeAndReadLimitation() {
        val target = AccessibilityTarget("example.target")
        val bounds = ScreenBounds(0, 0, 100, 100)
        val nodes = NodeSnapshot("root", null, null, null, bounds, true, false, emptyList(), false)
        val status = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
            target, 2, 3, true, windowRevision = 5)
        val page = PageSnapshot(7, 1, 2, 3,
            WindowSnapshot(4, target.packageName, 1, bounds, true, true),
            1000, nodes, 5, windowRevisionAfterCapture = 5)
        assertTrue(page.matchesPlatform(status))
        assertEquals(true, page.sampledRevisionsUnchanged)
        assertFalse(page.matchesPlatform(status.copy(connectionGeneration = 3)))
        assertFalse(page.matchesPlatform(status.copy(configurationGeneration = 4)))
        assertFalse(page.matchesPlatform(status.copy(windowRevision = 6)))
        assertFalse(page.matchesPlatform(status.copy(target = AccessibilityTarget("other.target"))))
        assertFalse(page.matchesPlatform(status.copy(authorization = AccessibilityAuthorization.NOT_GRANTED)))
        assertFalse(page.matchesPlatform(status.copy(bound = false)))
        assertFalse(page.matchesPlatform(status.copy(initialized = false)))
        assertFalse(page.matchesPlatform(status.copy(configurationApplied = false)))
        val partial = page.copy(partialReason = ReadRejection.BUDGET_FIELD, queryStage = "TREE_TRAVERSAL")
        assertSame(nodes, partial.nodes)
        assertSame(partial, pageOrNull(AccessibilityReadResult.Partial(partial, ReadRejection.BUDGET_FIELD)))
        assertSame(page, pageOrNull(AccessibilityReadResult.Success(page)))
        assertNull(pageOrNull(AccessibilityReadResult.Rejected(ReadRejection.STALE)))
        assertEquals(false, partial.copy(windowRevisionAtDeliveryCheck = 6).sampledRevisionsUnchanged)
        assertNull(partial.copy(windowRevisionAfterCapture = null, windowRevisionAtDeliveryCheck = null)
            .sampledRevisionsUnchanged)
        assertTrue(runCatching { page.copy(generation = 0) }.isFailure)
    }

    @Test fun pageDemandPreservesIndependentVersionAndTimeBoundaries() {
        val bounds = ScreenBounds(0, 0, 100, 100)
        val page = PageSnapshot(7, 1, 2, 3,
            WindowSnapshot(4, "example.target", 1, bounds, true, true), 1000,
            NodeSnapshot("root", null, null, null, bounds, true, false, emptyList(), false), 5)
        assertTrue(PageDemand.Existing.acceptsSample(page, existing = true))
        assertTrue(PageDemand.Current.acceptsSample(page, existing = true))
        assertFalse(PageDemand.Independent().acceptsSample(page, existing = true))
        assertTrue(PageDemand.Independent().acceptsSample(page, existing = false))
        assertTrue(PageDemand.Independent(afterVersion = 6).acceptsSample(page, existing = true))
        assertFalse(PageDemand.Independent(afterVersion = 7).acceptsSample(page, existing = false))
        assertTrue(PageDemand.Independent(notBeforeMillis = 1000).acceptsSample(page, existing = true))
        assertFalse(PageDemand.Independent(notBeforeMillis = 1001).acceptsSample(page, existing = false))
        assertTrue(PageDemand.Independent(6, 1000).acceptsSample(page, existing = true))
        assertFalse(PageDemand.Independent(7, 1000).acceptsSample(page, existing = true))
        assertFalse(PageDemand.Independent(6, 1001).acceptsSample(page, existing = true))
    }

    private class SampleClient : AccessibilityClient {
        val bounds = ScreenBounds(0, 0, 100, 100)
        val target = AccessibilityTarget("example.target")
        val window = WindowSnapshot(4, target.packageName, 1, bounds, true, true)
        val nodes = NodeSnapshot("root", null, null, null, bounds, true, false, emptyList(), false)
        var state = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
            target, 2, 3, true, windowRevision = 5)
        var windowReads = 0
        var nodeReads = 0
        var finalWindow: AccessibilityReadResult<WindowSnapshot> = AccessibilityReadResult.Success(window)
        var nodeResult: AccessibilityReadResult<NodeSnapshot> = AccessibilityReadResult.Success(nodes)
        var afterFirstWindow: () -> Unit = {}
        var afterNodes: () -> Unit = {}
        override fun status() = state
        override fun subscribe(observer: AccessibilityObserver): AccessibilityReadResult<AutoCloseable> =
            error("sampling must not subscribe")
        override fun eventStats(): AccessibilityReadResult<EventDeliveryStats> = error("not used")
        override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {
            windowReads++
            return if (windowReads == 1) {
                afterFirstWindow()
                AccessibilityReadResult.Success(window)
            } else finalWindow
        }
        override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                                  onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> {
            assertEquals(window.windowId, windowId)
            assertTrue(includeText)
            assertEquals(CapturePurpose.BUSINESS, purpose)
            nodeReads++
            afterNodes()
            return nodeResult
        }
    }

    @Test fun actualPageSamplerOwnsSequenceAndPreservesSourceEvidence() {
        val client = SampleClient()
        val source = PageSampleSource(client)
        val observed = mutableListOf<WindowSnapshot>()
        client.afterFirstWindow = { client.state = client.state.copy(windowRevision = 6) }
        val read = source.read(1, true, client.state, { true }, { observed += it })
        val page = checkNotNull(pageOrNull(read.result))
        assertTrue(read.result is AccessibilityReadResult.Success)
        assertEquals(2, client.windowReads)
        assertEquals(1, client.nodeReads)
        assertEquals(listOf(client.window), observed)
        assertSame(client.nodes, page.nodes)
        assertEquals(6L, page.windowRevision)
        assertEquals(6L, page.windowRevisionAfterCapture)
        assertEquals(1L, page.version)
        val action = source.detachedSample(1, client.window, client.nodes, client.state,
            client.state, null, null)
        assertEquals(2L, action.version)
        client.windowReads = 0
        client.afterFirstWindow = {}
        client.afterNodes = { client.state = client.state.copy(windowRevision = 7) }
        client.nodeResult = AccessibilityReadResult.Partial(client.nodes, ReadRejection.BUDGET_FIELD,
            queryStage = "TREE_TRAVERSAL")
        val partial = source.read(1, true, client.state, { true }, {}).result
        assertTrue(partial is AccessibilityReadResult.Partial)
        val later = checkNotNull(pageOrNull(partial))
        assertEquals(3L, later.version)
        assertEquals(ReadRejection.BUDGET_FIELD, later.partialReason)
        assertEquals("TREE_TRAVERSAL", later.queryStage)
        assertEquals(6L, later.windowRevision)
        assertEquals(7L, later.windowRevisionAfterCapture)
        assertEquals(false, later.sampledRevisionsUnchanged)
    }

    @Test fun actualPageSamplerRejectsScopeLossAndDistinguishesWindowMismatchFromReadFailure() {
        val client = SampleClient()
        val source = PageSampleSource(client)
        val observed = mutableListOf<WindowSnapshot>()
        client.finalWindow = AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME,
            queryStage = "WAIT_DEADLINE")
        val rejected = source.read(1, true, client.state, { true }, { observed += it })
        val failure = rejected.result as AccessibilityReadResult.Rejected
        assertEquals(ReadRejection.BUDGET_TIME, failure.reason)
        assertEquals("WAIT_DEADLINE", failure.queryStage)
        assertEquals("FINAL_PAGE_CHECK", rejected.boundary)
        assertEquals(listOf(client.window), observed)
        client.windowReads = 0
        observed.clear()
        val other = client.window.copy(windowId = 8)
        client.finalWindow = AccessibilityReadResult.Success(other)
        val mismatch = source.read(1, true, client.state, { true }, { observed += it })
        assertEquals(ReadRejection.STALE, (mismatch.result as AccessibilityReadResult.Rejected).reason)
        assertEquals(listOf(client.window, other), observed)
        client.windowReads = 0
        client.nodeReads = 0
        client.afterFirstWindow = { client.state = client.state.copy(connectionGeneration = 3) }
        val lost = source.read(1, true, client.state, { true }, {})
        assertEquals(ReadRejection.STALE, (lost.result as AccessibilityReadResult.Rejected).reason)
        assertEquals(0, client.nodeReads)
        client.windowReads = 0
        client.afterFirstWindow = {}
        client.finalWindow = AccessibilityReadResult.Success(client.window)
        var active = true
        client.afterNodes = { active = false }
        val stopped = source.read(1, true, client.state, { active }, {})
        assertEquals(ReadRejection.STALE, (stopped.result as AccessibilityReadResult.Rejected).reason)
        assertEquals(1, client.windowReads)
    }

    @Test fun physicalPageReadSharesOnlyMatchingWorkScopeAndTextPolicy() {
        val client = SampleClient()
        val source = PageSampleSource(client)
        val entered = CountDownLatch(1)
        val drain = CountDownLatch(1)
        val first = AtomicReference<PageSampleSource.Read>()
        val second = AtomicReference<PageSampleSource.Read>()
        client.afterFirstWindow = {
            entered.countDown()
            check(drain.await(10, TimeUnit.SECONDS))
        }
        val owner = Thread {
            first.set(source.read(1, true, client.state, { true }, {}))
        }.apply { isDaemon = true; start() }
        var waiter: Thread? = null
        try {
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            val joining = Thread {
                second.set(source.read(1, true, client.state, { true }, {}))
            }.apply { isDaemon = true; start() }
            waiter = joining
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (joining.state != Thread.State.TIMED_WAITING && joining.isAlive &&
                System.nanoTime() < deadline) Thread.sleep(1)
            assertEquals(Thread.State.TIMED_WAITING, joining.state)
            assertEquals(ReadRejection.BUSY,
                (source.read(1, false, client.state, { true }, {}).result as AccessibilityReadResult.Rejected).reason)
            assertEquals(ReadRejection.BUSY,
                (source.read(2, true, client.state, { true }, {}).result as AccessibilityReadResult.Rejected).reason)
            drain.countDown()
            owner.join(3000)
            joining.join(3000)
            assertFalse(owner.isAlive)
            assertFalse(joining.isAlive)
            assertSame(first.get(), second.get())
            assertEquals(2, client.windowReads)
            assertEquals(1, client.nodeReads)
            val result = first.get().result
            val evidence = checkNotNull(pageOrNull(result))
            val next = client.state.copy(windowRevision = client.state.windowRevision + 1)
            val partial = source.validateDelivery(result, first.get().sampledStatus, next)
                as AccessibilityReadResult.Partial
            assertSame(evidence.nodes, partial.value.nodes)
            assertEquals(evidence.version, partial.value.version)
            assertEquals(ReadRejection.STALE, partial.reason)
            assertEquals(next.windowRevision, partial.value.windowRevisionAtDeliveryCheck)
            assertEquals(ReadRejection.STALE, (source.validateDelivery(result, first.get().sampledStatus,
                next.copy(windowTopologyRevision = next.windowTopologyRevision + 1))
                as AccessibilityReadResult.Rejected).reason)
        } finally {
            drain.countDown()
            owner.join(5000)
            waiter?.join(5000)
        }
    }

    @Test fun canceledPhysicalPageReadKeepsSlotUntilActualReadReturns() {
        for (stop in listOf(true, false)) {
            val client = SampleClient()
            val source = PageSampleSource(client)
            val active = java.util.concurrent.atomic.AtomicBoolean(true)
            val entered = CountDownLatch(1)
            val drain = CountDownLatch(1)
            val first = AtomicReference<PageSampleSource.Read>()
            val second = AtomicReference<PageSampleSource.Read>()
            client.afterFirstWindow = {
                entered.countDown()
                check(drain.await(10, TimeUnit.SECONDS))
            }
            val owner = Thread {
                first.set(source.read(1, true, client.state, { active.get() }, {}))
            }.apply { isDaemon = true; start() }
            var waiter: Thread? = null
            try {
                assertTrue(entered.await(3, TimeUnit.SECONDS))
                val joining = Thread {
                    second.set(source.read(1, true, client.state, { active.get() }, {}))
                }.apply { isDaemon = true; start() }
                waiter = joining
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
                while (joining.state != Thread.State.TIMED_WAITING && joining.isAlive &&
                    System.nanoTime() < deadline) Thread.sleep(1)
                assertEquals(Thread.State.TIMED_WAITING, joining.state)
                if (stop) {
                    active.set(false)
                    source.stopRead(1)
                } else {
                    client.state = client.state.copy(connectionGeneration = client.state.connectionGeneration + 1)
                    source.platformChanged(client.state)
                }
                joining.join(2000)
                assertFalse(joining.isAlive)
                assertEquals(ReadRejection.STALE, (second.get().result as AccessibilityReadResult.Rejected).reason)
                assertTrue(owner.isAlive)
                assertEquals(ReadRejection.BUSY,
                    (source.read(2, true, client.state, { true }, {}).result as AccessibilityReadResult.Rejected).reason)
                assertEquals(0, client.nodeReads)
                drain.countDown()
                owner.join(3000)
                assertFalse(owner.isAlive)
                assertEquals(ReadRejection.STALE, (first.get().result as AccessibilityReadResult.Rejected).reason)
                assertEquals(0, client.nodeReads)
                client.windowReads = 0
                client.afterFirstWindow = {}
                val fresh = source.read(2, true, client.state, { true }, {})
                assertTrue(fresh.result is AccessibilityReadResult.Success)
                assertEquals(2L, checkNotNull(pageOrNull(fresh.result)).generation)
                assertEquals(1, client.nodeReads)
            } finally {
                drain.countDown()
                owner.join(5000)
                waiter?.join(5000)
            }
        }
    }

    @Test fun directChildCoverageIsIndependentOfDescendantAndFieldLimits() {
        val bounds = ScreenBounds(0, 0, 10, 10)
        fun node(
            index: Int?,
            count: Int?,
            children: List<NodeSnapshot> = emptyList(),
            truncated: Boolean = false,
            textRead: NodeSnapshot.FieldRead = NodeSnapshot.FieldRead.COMPLETE
        ) = NodeSnapshot("node", null, null, null, bounds, true, false,
            children, truncated, originalChildCount = count, indexInParent = index,
            textRead = textRead)

        val fieldLimited = node(0, 0, truncated = true, textRead = NodeSnapshot.FieldRead.TRUNCATED)
        assertEquals(true, fieldLimited.directChildrenComplete)
        assertEquals(true, fieldLimited.subtreeStructureComplete)
        assertTrue(fieldLimited.truncated)
        assertEquals(NodeSnapshot.FieldRead.TRUNCATED, fieldLimited.textRead)

        val missing = node(1, 2, listOf(node(1, 0)), truncated = true)
        val healthy = node(2, 1, listOf(node(0, 0)))
        val captured = arrayListOf(fieldLimited, missing, healthy)
        val root = node(-1, 3, captured, truncated = true)
        captured.clear()
        assertEquals(true, root.directChildrenComplete)
        assertEquals(false, root.subtreeStructureComplete)
        assertEquals(false, missing.directChildrenComplete)
        assertEquals(false, missing.subtreeStructureComplete)
        assertEquals(true, healthy.directChildrenComplete)
        assertEquals(true, healthy.subtreeStructureComplete)
        assertEquals(3, root.children.size)
        assertTrue(root.truncated)

        // Matching counts alone cannot prove coverage if slots are duplicated,
        // omitted, reordered or lack original index evidence.
        for (invalid in listOf(
            node(-1, 2, listOf(node(0, 0), node(0, 0))),
            node(-1, 2, listOf(node(0, 0), node(2, 0))),
            node(-1, 2, listOf(node(1, 0), node(0, 0)))
        )) {
            assertEquals(false, invalid.directChildrenComplete)
            assertEquals(false, invalid.subtreeStructureComplete)
        }
        val unknownIndex = node(-1, 1, listOf(node(null, 0)))
        assertNull(unknownIndex.directChildrenComplete)
        assertNull(unknownIndex.subtreeStructureComplete)
        val unknownCount = node(0, null)
        assertNull(unknownCount.directChildrenComplete)
        assertNull(unknownCount.subtreeStructureComplete)
        val unknownDescendant = node(-1, 1, listOf(unknownCount))
        assertEquals(true, unknownDescendant.directChildrenComplete)
        assertNull(unknownDescendant.subtreeStructureComplete)
        assertEquals(false, node(-1, 2, listOf(unknownCount, missing)).subtreeStructureComplete)

        val empty = node(-1, 0)
        assertEquals(true, empty.directChildrenComplete)
        assertEquals(true, empty.subtreeStructureComplete)
        val unavailable = node(-1, 1, truncated = true)
        assertEquals(false, unavailable.directChildrenComplete)
        assertEquals(false, unavailable.subtreeStructureComplete)
    }

    @Test fun directChildOmissionReasonsStayLocalDespiteEarlierAggregateLimit() {
        var now = 0L
        val budget = ReadBudget(maxNodes = 2, maxDepth = 3, maxNanos = 50L,
            clock = { now }, detailed = true)
        assertNull(budget.visit(0))
        budget.field { "x".repeat(4097) }
        assertNull(budget.visit(1))
        budget.mark(ReadRejection.NODE_UNAVAILABLE)
        val blocked = checkNotNull(budget.visit(1))
        assertEquals(ReadRejection.BUDGET_NODES, blocked)
        assertEquals(ReadRejection.BUDGET_FIELD, budget.reason)
        val depth = ReadBudget.fullTree { 0L }
        depth.mark(ReadRejection.NODE_UNAVAILABLE)
        assertEquals(ReadRejection.BUDGET_DEPTH, depth.visit(64))
        assertEquals(ReadRejection.NODE_UNAVAILABLE, depth.reason)
        val time = ReadBudget(maxNanos = 50L, clock = { now }, detailed = true)
        time.mark(ReadRejection.NOT_TARGET)
        now = 50L
        assertEquals(ReadRejection.BUDGET_TIME, time.visit(1))
        assertEquals(ReadRejection.NOT_TARGET, time.reason)

        val bounds = ScreenBounds(0, 0, 10, 10)
        val omitted = arrayListOf(
            NodeSnapshot.ChildGap(0, 1, ReadRejection.NODE_UNAVAILABLE),
            NodeSnapshot.ChildGap(2, 1_000_000, blocked)
        )
        val healthy = NodeSnapshot("node", null, null, null, bounds, true, false,
            emptyList(), false, originalChildCount = 0, indexInParent = 1)
        val parent = NodeSnapshot("parent", null, null, null, bounds, true, false,
            listOf(healthy), true, originalChildCount = 1_000_000, childGaps = omitted)
        omitted.clear()
        assertEquals(2, parent.childGaps.size)
        assertEquals(NodeSnapshot.ChildGap(0, 1, ReadRejection.NODE_UNAVAILABLE), parent.childGaps[0])
        assertEquals(NodeSnapshot.ChildGap(2, 1_000_000, ReadRejection.BUDGET_NODES), parent.childGaps[1])
        assertEquals(false, parent.directChildrenComplete)
        assertEquals(true, healthy.subtreeStructureComplete)
        assertTrue(healthy.childGaps.isEmpty())
        assertTrue(runCatching { (parent.childGaps as MutableList<NodeSnapshot.ChildGap>).clear() }.isFailure)
        val unrecorded = NodeSnapshot("parent", null, null, null, bounds, true, false,
            emptyList(), true, originalChildCount = 1)
        assertEquals(false, unrecorded.directChildrenComplete)
        assertTrue(unrecorded.childGaps.isEmpty())
    }

    @Test fun scopeProofDistinguishesExistenceAbsenceUniquenessAndUnknownReasons() {
        val bounds = ScreenBounds(0, 0, 10, 10)
        val match = NodeSnapshot("node", "target", null, null, bounds, true, false,
            emptyList(), false, originalChildCount = 0, indexInParent = 0,
            viewIdRead = NodeSnapshot.FieldRead.COMPLETE)
        val relevant = NodeSnapshot("container", null, null, null, bounds, true, false,
            listOf(match), false, originalChildCount = 1, indexInParent = 0)
        val unrelated = NodeSnapshot("unrelated", null, null, null, bounds, true, false,
            emptyList(), true, originalChildCount = 1, indexInParent = 1)
        val root = NodeSnapshot("root", null, null, null, bounds, true, false,
            listOf(relevant, unrelated), true, originalChildCount = 2)
        assertEquals(false, root.subtreeStructureComplete)
        val local = NodeSnapshot.ScopeProof(1, relevant.subtreeStructureComplete, emptySet())
        assertEquals(true, local.exists)
        assertEquals(true, local.unique)
        assertTrue(local.exhaustive)

        for (coverage in listOf(false, null)) {
            val positive = NodeSnapshot.ScopeProof(1, coverage, emptySet())
            assertEquals(true, positive.exists)
            assertNull(positive.unique)
            assertFalse(positive.exhaustive)
            assertEquals(coverage, positive.structureCoverage)

            val missing = NodeSnapshot.ScopeProof(0, coverage, emptySet())
            assertNull(missing.exists)
            assertNull(missing.unique)
            val multiple = NodeSnapshot.ScopeProof(2, coverage, emptySet())
            assertEquals(true, multiple.exists)
            assertEquals(false, multiple.unique)
        }
        val absent = NodeSnapshot.ScopeProof(0, true, emptySet())
        assertTrue(absent.exhaustive)
        assertEquals(false, absent.exists)
        assertEquals(false, absent.unique)

        val reasons = linkedSetOf("TEXT_TRUNCATED", "VIEW_ID_NOT_REQUESTED")
        val unresolved = NodeSnapshot.ScopeProof(0, true, reasons)
        reasons.clear()
        assertFalse(unresolved.exhaustive)
        assertNull(unresolved.exists)
        assertNull(unresolved.unique)
        assertEquals(setOf("TEXT_TRUNCATED", "VIEW_ID_NOT_REQUESTED"), unresolved.unresolvedReasons)
        assertTrue(runCatching { (unresolved.unresolvedReasons as MutableSet<String>).clear() }.isFailure)
        val positiveWithGap = NodeSnapshot.ScopeProof(1, true, unresolved.unresolvedReasons)
        assertEquals(true, positiveWithGap.exists)
        assertNull(positiveWithGap.unique)
        assertFalse(positiveWithGap.exhaustive)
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
            // Logical query lanes remain independent. The separate shared physical
            // gate at the platform call owns dispatch interval and completion.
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

    @Test fun screenshotPhysicalAdmissionIsSharedAndRateLimitedWithoutWaiting() {
        var now = 10L
        val admission = ScreenshotAdmission { now }
        val first = (admission.acquire() as AccessibilityReadResult.Success).value
        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY,
            captureStage = CaptureStage.PLATFORM_IN_FLIGHT), admission.acquire())
        admission.finishLocalRequest(first)
        // A synchronous callback cannot admit a second call before dispatch returns.
        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY,
            captureStage = CaptureStage.PLATFORM_IN_FLIGHT), admission.acquire())
        now = 20L
        admission.dispatchReturned(first)
        now = 353L
        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY,
            captureStage = CaptureStage.PLATFORM_INTERVAL), admission.acquire())
        now = 354L
        val second = (admission.acquire() as AccessibilityReadResult.Success).value
        admission.finishLocalRequest(first)
        admission.dispatchReturned(first)
        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY,
            captureStage = CaptureStage.PLATFORM_IN_FLIGHT), admission.acquire())
        admission.dispatchReturned(second)
        admission.finishLocalRequest(second)
    }

    @Test fun screenshotRevokedBeforeDispatchReleasesOnlyItsOwnReservation() {
        val admission = ScreenshotAdmission { 0L }
        val first = (admission.acquire() as AccessibilityReadResult.Success).value
        admission.cancelBeforeDispatch(first)
        val second = (admission.acquire() as AccessibilityReadResult.Success).value
        admission.cancelBeforeDispatch(first)
        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY,
            captureStage = CaptureStage.PLATFORM_IN_FLIGHT), admission.acquire())
        admission.dispatchReturned(second)
        admission.finishLocalRequest(second)
    }

    @Test fun screenshotAbandonmentReleasesLocalRequestWithoutWaitingForCallback() {
        var now = 0L
        val admission = ScreenshotAdmission { now }
        val first = (admission.acquire() as AccessibilityReadResult.Success).value
        admission.dispatchReturned(first)
        now = 2_000L
        admission.finishLocalRequest(first) // Caller timed out; old callback is still missing.
        now += 333L
        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY,
            captureStage = CaptureStage.PLATFORM_INTERVAL), admission.acquire())
        now++
        val second = (admission.acquire() as AccessibilityReadResult.Success).value
        // Late success or failure for the old request cannot end the new one.
        admission.finishLocalRequest(first)
        admission.dispatchReturned(first)
        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY,
            captureStage = CaptureStage.PLATFORM_IN_FLIGHT), admission.acquire())
        admission.dispatchReturned(second)
        admission.finishLocalRequest(second)
        now += 334L
        assertTrue(admission.acquire() is AccessibilityReadResult.Success)
    }

    @Test fun screenshotLocalCompletionCannotReleaseWhileDispatchHasNotReturned() {
        var now = 0L
        val admission = ScreenshotAdmission { now }
        val first = (admission.acquire() as AccessibilityReadResult.Success).value
        admission.finishLocalRequest(first)
        now = 100_000L
        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY,
            captureStage = CaptureStage.PLATFORM_IN_FLIGHT), admission.acquire())
        admission.dispatchReturned(first)
        now += 333L
        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY,
            captureStage = CaptureStage.PLATFORM_INTERVAL), admission.acquire())
        now++
        assertTrue(admission.acquire() is AccessibilityReadResult.Success)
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
        val unknown = foreign.copy(owner = ReadRejection.WINDOW_PACKAGE_UNKNOWN)
        assertEquals(AccessibilityReadResult.Success(1), select(listOf(unknown.copy(active = false), active), true))
        assertEquals(listOf(1), reads)
        assertEquals(ReadRejection.WINDOW_PACKAGE_UNKNOWN,
            (select(listOf(unknown, other), true) as AccessibilityReadResult.Rejected).reason)
        assertEquals(listOf(3), reads)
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

    @Test fun completedPartialResultIsNotReclassifiedWhenCallerResumesAfterDeadline() {
        val caller = Thread.currentThread()
        var callerClockReads = 0
        val admission = QueryAdmission(clock = {
            // The producer finishes within its budget. Model the caller being
            // descheduled after waiting and resuming at the deadline.
            if (Thread.currentThread() === caller && ++callerClockReads > 2)
                1_500_000_000L else 0L
        })
        val partial = AccessibilityReadResult.Partial("prefix", ReadRejection.BUDGET_NODES)
        assertEquals(partial, admission.run(operation = QueryOperation.NODE_SNAPSHOT) { partial })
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

    @Test fun blockedObservationDoesNotOccupyActionQueryLaneAndActionLaneStaysExclusive() {
        val admission = QueryAdmission(waitMillis = 150)
        val entered = CountDownLatch(1)
        val drain = CountDownLatch(1)
        val ended = CountDownLatch(1)
        val observed = AtomicReference<AccessibilityReadResult<Int>>()
        val caller = Thread {
            observed.set(admission.run(operation = QueryOperation.NODE_SNAPSHOT) { current ->
                entered.countDown()
                try {
                    check(drain.await(5, TimeUnit.SECONDS))
                    assertFalse(current())
                    AccessibilityReadResult.Success(1)
                } finally {
                    ended.countDown()
                }
            })
        }.apply { isDaemon = true; start() }
        try {
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            caller.join(2000)
            assertFalse(caller.isAlive)
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME, queryStage = "WAIT_DEADLINE"),
                observed.get())
            assertEquals(1L, ended.count)
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY,
                queryStage = "TIMED_OUT_SLOT_OCCUPIED"),
                admission.run<Int>(operation = QueryOperation.ACTIVE_WINDOW) { error("Observation lane is still occupied") })
            assertEquals(AccessibilityReadResult.Success(2),
                admission.run(operation = QueryOperation.ACTION_WINDOW) {
                    assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY),
                        admission.run<Int>(operation = QueryOperation.EDITOR) { error("No concurrent action query") })
                    AccessibilityReadResult.Success(2)
                })
            assertEquals(AccessibilityReadResult.Success(3),
                admission.run(operation = QueryOperation.EDITOR) { AccessibilityReadResult.Success(3) })
        } finally {
            drain.countDown()
            caller.join(3000)
        }
        assertTrue(ended.await(3, TimeUnit.SECONDS))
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
