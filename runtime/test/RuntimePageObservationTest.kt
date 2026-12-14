package com.freedom.runtime

import com.freedom.accessibility.api.*
import com.freedom.runtime.api.*
import com.freedom.runtime.control.PublicRuntimeImpl
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class RuntimePageObservationTest {
    internal class Source : AccessibilityClient {
        @Volatile var state = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
            AccessibilityTarget("com.example.target"), 1, 1, true, 1)
        @Volatile var rootId = "root-id"
        @Volatile var failure: ReadRejection? = null
        @Volatile var normalPartial: ReadRejection? = null
        @Volatile var actionWindowAllowed = true
        var actionAreaAllowed: (ScreenBounds) -> Boolean = { true }
        @Volatile var editorNode: NodeSnapshot? = null
        var editorCall: ((EditorOperation, EditorDispatchGuard) -> EditorOutcome)? = null
        override fun accessEditor(window: WindowSnapshot, target: EditorTarget, operation: EditorOperation,
                                  guard: EditorDispatchGuard): EditorOutcome =
            editorCall?.invoke(operation, guard) ?: EditorOutcome.Rejected(EditorOutcome.Reason.UNAVAILABLE)
        var captureCall: ((() -> Boolean) -> AccessibilityReadResult<WindowImage>)? = null
        val capturePurposes = CopyOnWriteArrayList<CapturePurpose>()
        val captureTargets = CopyOnWriteArrayList<WindowSnapshot>()
        val activeWindowQueries = AtomicInteger()
        val faultWindowSelections = AtomicInteger()
        override fun captureWindow(expected: WindowSnapshot?, expectedStatus: AccessibilityStatus, region: ScreenBounds?,
                                   purpose: CapturePurpose, onWindowSelected: ((WindowSnapshot) -> Unit)?,
                                   isCurrent: () -> Boolean): AccessibilityReadResult<WindowImage> {
            val selected = if (purpose == CapturePurpose.FAULT_EVIDENCE) {
                assertNull(expected)
                assertNull(region)
                faultWindowSelections.incrementAndGet()
                failure?.let { return AccessibilityReadResult.Rejected(it, captureStage = CaptureStage.TARGET_WINDOW) }
                window
            } else {
                assertNotNull(region)
                requireNotNull(expected)
            }
            onWindowSelected?.invoke(selected)
            capturePurposes += purpose
            captureTargets += selected
            return captureCall?.invoke(isCurrent) ?: AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR)
        }
        val reads = AtomicInteger()
        val subscriptions = CopyOnWriteArrayList<AccessibilityObserver>()
        val closedSubscriptions = AtomicInteger()
        val window = WindowSnapshot(3, "com.example.target", 1, ScreenBounds(0, 0, 100, 100), true, true)
        val statusReads = AtomicInteger()
        override fun status(): AccessibilityStatus {
            statusReads.incrementAndGet()
            return state
        }
        override fun subscribe(observer: AccessibilityObserver): AccessibilityReadResult<AutoCloseable> {
            subscriptions += observer
            return AccessibilityReadResult.Success(AutoCloseable { closedSubscriptions.incrementAndGet() })
        }
        override fun eventStats(): AccessibilityReadResult<EventDeliveryStats> = error("not used")
        override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {
            activeWindowQueries.incrementAndGet()
            return failure?.let { AccessibilityReadResult.Rejected(it) } ?: AccessibilityReadResult.Success(window)
        }
        override fun validateActionWindow(
            expected: WindowSnapshot, area: ScreenBounds, includeText: Boolean?
        ): AccessibilityReadResult<NodeSnapshot?> {
            val sampled = if (includeText == null) AccessibilityReadResult.Success(null)
            else nodeSnapshot(window.windowId, includeText, CapturePurpose.BUSINESS, null)
            return if (actionWindowAllowed && expected == window && actionAreaAllowed(area)) sampled
            else AccessibilityReadResult.Rejected(ReadRejection.NOT_TARGET)
        }
        override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                                  onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> {
            reads.incrementAndGet()
            if (purpose == CapturePurpose.FAULT_EVIDENCE) {
                assertNull(windowId)
                if (state.authorization != AccessibilityAuthorization.GRANTED)
                    return AccessibilityReadResult.Rejected(ReadRejection.NOT_AUTHORIZED)
                failure?.let { return AccessibilityReadResult.Rejected(it) }
                onWindowSelected?.invoke(window)
            } else assertEquals(window.windowId, windowId)
            val node = NodeSnapshot("root", rootId, if (includeText) "label" else null,
                null, window.bounds, true, false, listOfNotNull(editorNode), false)
            normalPartial?.let { return AccessibilityReadResult.Partial(node, it) }
            return AccessibilityReadResult.Success(node)
        }
        fun event(observer: AccessibilityObserver = subscriptions.last(), revision: Long? = null) {
            observer.onEvent(NormalizedAccessibilityEvent(2048, window.packageName, window.windowId,
                1, 1, state.connectionGeneration, state.configurationGeneration, 0, windowRevision = revision))
        }
    }

    private class Consumer(
        override val id: String,
        override val needsPageText: Boolean = false,
        private val eligible: Boolean = true,
        private val unavailable: (ReadRejection) -> Unit = {}
    ) : RuntimeBusiness {
        val pages = CopyOnWriteArrayList<PageSnapshot>()
        override val automatic = false
        override fun execute(lease: OperationLease): Long? = null
        override fun admissionRejection(page: PageSnapshot): String? =
            if (page.partialReason != null) RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN
            else if (eligible && page.nodes.viewId == "root-id") null else "BUSINESS_REJECTED"
        override fun onPage(snapshot: PageSnapshot) { pages += snapshot }
        override fun onPageUnavailable(reason: ReadRejection) = unavailable(reason)
    }

    private fun await(condition: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000L
        while (!condition() && System.nanoTime() < end) Thread.sleep(10)
        assertTrue("Expected asynchronous page state", condition())
    }

    @Test fun sharedNodeEvidenceAndOwnedDistribution() {
        val source = Source()
        PublicRuntimeImpl(source).use { runtime ->
            val first = Consumer("first", true)
            // This existing test protects shared delivery, not conflicting admissions.
            val second = Consumer("second", eligible = false)
            runtime.register(first)
            runtime.register(second)
            runtime.start()
            await { first.pages.isNotEmpty() && second.pages.isNotEmpty() }
            assertSame(first.pages.last(), second.pages.last())
            assertEquals("label", first.pages.last().nodes.text)
            assertEquals(1, source.reads.get())
            assertTrue(runtime.requestAdmission("first") is Admission.Granted)
            val otherCount = second.pages.size
            val before = first.pages.last().version
            source.state = source.state.copy(windowRevision = 2)
            source.event()
            await { first.pages.last().version > before }
            assertEquals(otherCount, second.pages.size)
        }
    }

    @Test fun faultEvidenceUsesReadOnlyPurposeAndPreservesPlatformFailureStage() {
        val source = Source()
        PublicRuntimeImpl(source).use { runtime ->
            val consumer = Consumer("reader")
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            runtime.installRuntimeFactSink { facts += it }
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission("reader") as Admission.Granted).lease
            val captureThread = Thread.currentThread()
            source.captureCall = { guard ->
                assertSame(captureThread, Thread.currentThread())
                assertTrue(guard())
                AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR,
                    captureStage = CaptureStage.PLATFORM_CALLBACK, screenshotErrorCode = 6)
            }
            runtime.reportPageFact(lease, "TEST_FAULT", RuntimeFactNature.FAULT)
            val readsBeforeFault = source.reads.get()
            val scene = source.readFaultScreenshot(requireNotNull(facts.last { it.kind == RuntimeFactKind.PAGE_FAULT }.faultContext))
            assertEquals(readsBeforeFault, source.reads.get())
            val failure = scene.screenshot as AccessibilityReadResult.Rejected
            assertEquals(CaptureStage.PLATFORM_CALLBACK, failure.captureStage)
            assertEquals(6, failure.screenshotErrorCode)
            assertEquals(listOf(CapturePurpose.FAULT_EVIDENCE), source.capturePurposes)
            val independent = source.readFaultScreenshot(requireNotNull(facts.last { it.kind == RuntimeFactKind.PAGE_FAULT }.faultContext))
            assertEquals(readsBeforeFault, source.reads.get())
            assertEquals(failure, independent.screenshot)
            assertEquals(listOf(CapturePurpose.FAULT_EVIDENCE, CapturePurpose.FAULT_EVIDENCE), source.capturePurposes)
            runtime.capturePage(lease, consumer.pages.last(), source.window.bounds)
            assertEquals(listOf(CapturePurpose.FAULT_EVIDENCE, CapturePurpose.FAULT_EVIDENCE, CapturePurpose.BUSINESS), source.capturePurposes)
        }
    }

    @Test fun faultCaptureReusesBoundaryStatusWithoutRepeatingPlatformGuard() {
        val source = Source()
        val context = AccessibilityFaultContext(source.state, source.window, System.nanoTime(), 7)
        val failure = AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR,
            captureStage = CaptureStage.PLATFORM_CALLBACK, screenshotErrorCode = 6)
        source.captureCall = { guard ->
            // The platform implementation owns its platform-scope predicate. The
            // fault caller supplies no duplicate write-authority or scope guard.
            assertTrue(guard())
            assertTrue(guard())
            assertEquals(1, source.statusReads.get())
            failure
        }
        val result = source.readFaultScreenshot(context)
        assertEquals(2, source.statusReads.get())
        assertEquals(7L, result.pageVersion)
        assertTrue(requireNotNull(result.captureStartedAtNanos) >= context.occurredAtNanos)
        assertTrue(result.captureStartedAtNanos!! <= System.nanoTime())
        assertEquals(failure, result.screenshot)
        assertEquals(1, source.captureTargets.size)

        source.captureCall = {
            source.state = source.state.copy(connectionGeneration = source.state.connectionGeneration + 1)
            failure
        }
        val changed = source.readFaultScreenshot(context)
        assertEquals(4, source.statusReads.get())
        assertNull(changed.pageVersion)
        assertEquals(failure, changed.screenshot)
        val current = source.readFaultScreenshot(context)
        assertEquals(6, source.statusReads.get())
        // A past connection cannot prove the same page, but does not veto a
        // new capture under the live authorized platform connection.
        assertNull(current.pageVersion)
        assertEquals(failure, current.screenshot)
        assertEquals(3, source.captureTargets.size)
        assertEquals(3, source.faultWindowSelections.get())
        assertEquals(0, source.activeWindowQueries.get())
        assertEquals(0, source.reads.get())
    }

    @Test fun faultScreenshotUsesCurrentAuthorizedWindowWithoutBusinessPageOrRetry() {
        val source = Source()
        val prior = source.window.copy(windowId = 9, isActive = false, isFocused = false)
        val context = AccessibilityFaultContext(source.state, prior, System.nanoTime(), 7)
        val unavailable = AccessibilityReadResult.Rejected(ReadRejection.NO_WINDOW,
            captureStage = CaptureStage.PRE_CAPTURE)
        source.captureCall = { guard ->
            assertTrue(guard())
            unavailable
        }

        // The previous window is historical metadata, not a capture selector.
        val current = source.readFaultScreenshot(context)
        assertEquals(unavailable, current.screenshot)
        assertEquals(listOf(source.window), source.captureTargets)
        assertEquals(listOf(CapturePurpose.FAULT_EVIDENCE), source.capturePurposes)
        assertNull(current.pageVersion)
        assertEquals(source.window, current.window)

        // Without any business page or historical platform context, the same
        // current authorized target is captured exactly once, without retry.
        val independent = source.readFaultScreenshot(AccessibilityFaultContext(occurredAtNanos = System.nanoTime()))
        assertEquals(unavailable, independent.screenshot)
        assertEquals(source.window, independent.window)
        assertEquals(listOf(source.window, source.window), source.captureTargets)

        // The real platform lookup, not the absent prior window, supplies the reason.
        source.failure = ReadRejection.NO_WINDOW
        val missing = source.readFaultScreenshot(context)
        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.NO_WINDOW,
            captureStage = CaptureStage.TARGET_WINDOW), missing.screenshot)
        assertNull(missing.window)
        assertNull(missing.pageVersion)
        source.failure = ReadRejection.NOT_TARGET
        val foreign = source.readFaultScreenshot(context)
        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.NOT_TARGET,
            captureStage = CaptureStage.TARGET_WINDOW), foreign.screenshot)
        assertEquals(2, source.captureTargets.size)
        assertEquals(4, source.faultWindowSelections.get())
        assertEquals(0, source.activeWindowQueries.get())
        assertEquals(0, source.reads.get())

        source.state = source.state.copy(authorization = AccessibilityAuthorization.NOT_GRANTED)
        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.NOT_AUTHORIZED,
            captureStage = CaptureStage.FAULT_SCOPE), source.readFaultScreenshot(context).screenshot)
        assertEquals(2, source.captureTargets.size)
        assertEquals(4, source.faultWindowSelections.get())
        assertEquals(0, source.activeWindowQueries.get())
    }

    @Test fun activeFaultTreeUsesLiveTargetWithoutBusinessWindowOrNodeCache() {
        val source = Source()
        val actual = source.readFaultNodes()
        assertEquals(source.window, actual.window)
        assertTrue(actual.nodes is AccessibilityReadResult.Success)
        assertEquals("label", (actual.nodes as AccessibilityReadResult.Success).value.text)
        assertEquals(1, source.reads.get())
        assertEquals(0, source.activeWindowQueries.get())
        source.normalPartial = ReadRejection.BUDGET_NODES
        val partial = source.readFaultNodes()
        assertEquals(ReadRejection.BUDGET_NODES, (partial.nodes as AccessibilityReadResult.Partial).reason)
        source.failure = ReadRejection.NOT_TARGET
        assertEquals(ReadRejection.NOT_TARGET, (source.readFaultNodes().nodes as AccessibilityReadResult.Rejected).reason)
        source.state = source.state.copy(authorization = AccessibilityAuthorization.NOT_GRANTED)
        assertEquals(ReadRejection.NOT_AUTHORIZED, (source.readFaultNodes().nodes as AccessibilityReadResult.Rejected).reason)
        assertEquals(4, source.reads.get())
        assertEquals(0, source.activeWindowQueries.get())
    }

    @Test fun initialPlatformFailureDoesNotAdmitAndRestartExecutesOnlyNewGenerationWithoutArchive() {
        val source = Source()
        source.failure = ReadRejection.PLATFORM_ERROR
        val rejected = AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR, queryStage = "PLATFORM_CALL")
        val gateway = object : AccessibilityClient by source {
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> =
                if (source.failure != null) rejected else source.activeWindow()
        }
        val unavailable = CountDownLatch(1)
        val failures = CopyOnWriteArrayList<ReadRejection>()
        val pages = CopyOnWriteArrayList<PageSnapshot>()
        val executions = CopyOnWriteArrayList<OperationLease>()
        PublicRuntimeImpl(gateway).use { runtime ->
            val business = object : RuntimeBusiness {
                override val id = "initial-failure"
                override fun admissionRejection(page: PageSnapshot): String? =
                    if (page.nodes.viewId == "root-id") null else "OTHER_PAGE"
                override fun onPageUnavailable(reason: ReadRejection) {
                    failures += reason
                    unavailable.countDown()
                }
                override fun onPage(snapshot: PageSnapshot) { pages += snapshot }
                override fun execute(lease: OperationLease): Long? {
                    executions += lease
                    return 30_000L
                }
            }
            assertTrue(runtime.register(business))
            val original = runtime.start()
            assertTrue(unavailable.await(5, TimeUnit.SECONDS))
            assertEquals(ReadRejection.PLATFORM_ERROR, failures.first())
            assertTrue(runtime.isRunning())
            assertTrue(pages.isEmpty())
            assertTrue(executions.isEmpty())
            assertTrue(runtime.requestAdmission(business.id) is Admission.Rejected)
            runtime.stop()
            assertFalse(runtime.isRunning())
            source.failure = null
            val replacement = runtime.start()
            assertNotEquals(original, replacement)
            await { executions.isNotEmpty() }
            val lease = executions.first()
            assertEquals(replacement, lease.generation)
            assertTrue(runtime.isCurrent(lease))
            assertTrue(executions.all { it.generation == replacement })
            assertTrue(pages.isNotEmpty())
            assertTrue(pages.all { it.generation == replacement })
            assertEquals(replacement, checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing))).generation)
            runtime.stop()
            assertFalse(runtime.isRunning())
            assertFalse(runtime.isCurrent(lease))
        }
    }

    @Test fun failedReadInvalidatesOldPageAndRecoversFromEvent() {
        val source = Source()
        PublicRuntimeImpl(source).use { runtime ->
            val reasons = CopyOnWriteArrayList<ReadRejection>()
            val consumer = Consumer("reader", unavailable = { reasons += it })
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            runtime.installRuntimeFactSink { facts += it }
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val first = consumer.pages.last()
            assertEquals(1, facts.count { it.kind == RuntimeFactKind.PAGE_AVAILABLE })
            assertSame(first, facts.single { it.kind == RuntimeFactKind.PAGE_SNAPSHOT }.pageSnapshot)
            assertEquals(1, source.reads.get())
            source.event()
            await { consumer.pages.last().version > first.version }
            assertEquals(1, facts.count { it.kind == RuntimeFactKind.PAGE_AVAILABLE })
            assertEquals(2, facts.count { it.kind == RuntimeFactKind.PAGE_SNAPSHOT })
            assertSame(consumer.pages.last(), facts.last { it.kind == RuntimeFactKind.PAGE_SNAPSHOT }.pageSnapshot)
            assertEquals(2, source.reads.get())
            val beforeFailure = consumer.pages.last().version
            source.failure = ReadRejection.NO_WINDOW
            source.state = source.state.copy(windowRevision = 2)
            source.event()
            await { ReadRejection.NO_WINDOW in reasons }
            assertTrue(runtime.requestAdmission("reader") is Admission.Rejected)
            source.failure = null
            source.state = source.state.copy(windowRevision = 3)
            source.event()
            await { consumer.pages.last().version > beforeFailure }
            assertEquals(3L, consumer.pages.last().windowRevision)
            assertEquals(2, facts.count { it.kind == RuntimeFactKind.PAGE_AVAILABLE })
            assertSame(consumer.pages.last(), facts.last { it.kind == RuntimeFactKind.PAGE_SNAPSHOT }.pageSnapshot)
            assertTrue(facts.filter { it.kind == RuntimeFactKind.PAGE_SNAPSHOT }.all { !it.faultConfirmed && it.faultContext == null })
            assertTrue(facts.any { it.kind == RuntimeFactKind.PAGE_UNAVAILABLE && it.reason == ReadRejection.NO_WINDOW.name })
            source.normalPartial = ReadRejection.BUDGET_NODES
            val partial = runtime.observePage() as AccessibilityReadResult.Partial<PageSnapshot>
            assertEquals(ReadRejection.BUDGET_NODES, partial.reason)
            val recorded = facts.single { it.kind == RuntimeFactKind.PAGE_SNAPSHOT && it.pageSnapshot === partial.value }
            assertEquals(RuntimeFactOutcome.UNKNOWN, recorded.outcome)
            assertEquals(ReadRejection.BUDGET_NODES.name, recorded.reason)
            assertFalse(recorded.faultConfirmed)
        }
    }

    @Test fun capturePreservesRejectedQueryDetailsAtEveryReadBoundary() {
        val cases = listOf(
            1 to AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME, queryStage = "WAIT_DEADLINE"),
            2 to AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME, queryStage = "TREE_TRAVERSAL"),
            3 to AccessibilityReadResult.Rejected(ReadRejection.BUSY, queryStage = "ADMISSION"),
            1 to AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR, queryStage = "PLATFORM_CALL"),
            2 to AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR, queryStage = "PLATFORM_CALL"),
            3 to AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR, queryStage = "PLATFORM_CALL"),
            3 to AccessibilityReadResult.Rejected(ReadRejection.STALE, queryStage = "POST_READ_SCOPE"),
            2 to AccessibilityReadResult.Rejected(ReadRejection.NOT_TARGET,
                obstruction = WindowObstruction(9, 1, 2, ScreenBounds(0, 0, 100, 100),
                    ScreenBounds(10, 10, 20, 20), WindowObstruction.Owner.OTHER, false, false, false),
                queryStage = "WINDOW_SELECTION")
        )
        for ((boundary, rejection) in cases) for (archive in listOf(true, false)) {
            val source = Source()
            val caller = Thread.currentThread()
            var armed = false
            var windows = 0
            val gateway = object : AccessibilityClient by source {
                override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {
                    if (Thread.currentThread() === caller && armed) {
                        windows++
                        if (boundary == 1 && windows == 1 || boundary == 3 && windows == 2)
                            return rejection
                    }
                    return source.activeWindow()
                }
                override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                                          onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> {
                    if (Thread.currentThread() === caller && armed && boundary == 2) return rejection
                    return source.nodeSnapshot(windowId, includeText, purpose, onWindowSelected)
                }
            }
            PublicRuntimeImpl(gateway).use { runtime ->
                val facts = CopyOnWriteArrayList<RuntimeFact>()
                if (archive) runtime.installRuntimeFactSink { facts += it }
                val consumer = Consumer("reader")
                runtime.register(consumer)
                runtime.start()
                await { consumer.pages.isNotEmpty() }
                runtime.requestAdmission(consumer.id) as Admission.Granted
                armed = true
                val result = runtime.observePage()
                armed = false
                assertEquals(rejection, result)
                assertTrue(result is AccessibilityReadResult.Rejected)
                val returned = result as AccessibilityReadResult.Rejected
                assertEquals(rejection.reason, returned.reason)
                assertEquals(rejection.queryStage, returned.queryStage)
                assertEquals(rejection.obstruction, returned.obstruction)
                if (!archive) assertTrue(facts.isEmpty())
                val failures = facts.filter { it.kind == RuntimeFactKind.PAGE_UNAVAILABLE &&
                    it.reason == rejection.reason.name }
                // A local bounded failure does not invalidate the earlier still-current
                // accepted page, and the original source rejection still reaches the caller.
                val local = rejection.reason in setOf(ReadRejection.BUDGET_TIME, ReadRejection.BUSY)
                assertEquals(if (local || !archive) 0 else 1, failures.size)
                if (archive && !local) {
                    val fact = failures.single()
                    assertEquals(rejection.reason == ReadRejection.PLATFORM_ERROR, fact.faultConfirmed)
                    assertEquals(rejection.queryStage, fact.queryStage)
                    assertEquals(when (boundary) {
                        1 -> "INITIAL_WINDOW"
                        2 -> "NODE_SNAPSHOT"
                        else -> "FINAL_PAGE_CHECK"
                    }, fact.pageReadBoundary)
                }
            }
        }
    }

    @Test fun unknownTruncationCannotBecomeBudgetFailureOrCurrentAuthority() {
        val source = Source()
        val caller = Thread.currentThread()
        val truncated = NodeSnapshot("root", "root-id", null, null, source.window.bounds,
            true, false, emptyList(), true)
        var armed = false
        val gateway = object : AccessibilityClient by source {
            override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                                      onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> =
                if (Thread.currentThread() === caller && armed)
                    AccessibilityReadResult.Success(truncated)
                else source.nodeSnapshot(windowId, includeText, purpose, onWindowSelected)
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            runtime.installRuntimeFactSink { facts += it }
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            armed = true
            val partial = runtime.observePage() as AccessibilityReadResult.Partial<PageSnapshot>
            armed = false
            assertEquals(ReadRejection.EVIDENCE_UNKNOWN, partial.reason)
            assertEquals(ReadRejection.EVIDENCE_UNKNOWN, partial.value.partialReason)
            assertEquals("NODE_TRUNCATION_REASON_UNKNOWN", partial.queryStage)
            assertEquals(partial.queryStage, partial.value.queryStage)
            assertSame(truncated, partial.value.nodes)
            assertFalse(runtime.isPageCurrent(lease, partial.value))
            assertTrue(consumer.pages.none { it.nodes === truncated })
            val captured = facts.single { it.kind == RuntimeFactKind.PAGE_SNAPSHOT && it.pageSnapshot?.nodes === truncated }
            assertEquals(ReadRejection.EVIDENCE_UNKNOWN.name, captured.reason)
            assertEquals(partial.queryStage, captured.queryStage)
            assertEquals("NODE_SNAPSHOT", captured.pageReadBoundary)
            assertFalse(captured.faultConfirmed)
            assertTrue(facts.none { it.pageSnapshot?.nodes === truncated && it.reason == ReadRejection.BUDGET_EXCEEDED.name })
            assertTrue(runtime.observePage() is AccessibilityReadResult.Success)
            assertTrue(runtime.isCurrent(lease))
        }
    }

    @Test fun finalWindowFailureCannotConfirmFaultAfterCaptureScopeChanges() {
        val source = Source()
        val caller = Thread.currentThread()
        var armed = false
        var windows = 0
        val gateway = object : AccessibilityClient by source {
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {
                if (Thread.currentThread() === caller && armed && ++windows == 2) {
                    source.state = source.state.copy(windowRevision = source.state.windowRevision + 1,
                        windowTopologyRevision = source.state.windowTopologyRevision + 1)
                    return AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR, queryStage = "PLATFORM_CALL")
                }
                return source.activeWindow()
            }
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            runtime.installRuntimeFactSink { facts += it }
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
            val original = consumer.pages.last()
            armed = true
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE), runtime.observePage())
            armed = false
            assertFalse(runtime.isPageCurrent(lease, original))
            assertFalse(facts.any { it.kind == RuntimeFactKind.PAGE_UNAVAILABLE &&
                it.reason == ReadRejection.PLATFORM_ERROR.name && it.faultConfirmed })
        }
    }

    @Test fun timedOutSlotFaultRequiresMatchingExistingPageAuthority() {
        val source = Source()
        val caller = Thread.currentThread()
        var rejection: AccessibilityReadResult.Rejected? = null
        val gateway = object : AccessibilityClient by source {
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> =
                if (Thread.currentThread() === caller && rejection != null) checkNotNull(rejection)
                else source.activeWindow()
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            runtime.installRuntimeFactSink { if (Thread.currentThread() === caller) facts += it }
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val scope = source.state.copy(authorization = AccessibilityAuthorization.UNKNOWN,
                windowRevision = 0, windowTopologyRevision = 0)
            val cases = listOf(
                AccessibilityReadResult.Rejected(ReadRejection.BUSY) to false,
                AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME, queryStage = "WAIT_DEADLINE") to false,
                AccessibilityReadResult.Rejected(ReadRejection.BUSY, queryStage = "TIMED_OUT_SLOT_OCCUPIED") to false,
                AccessibilityReadResult.Rejected(ReadRejection.BUSY, queryStage = "TIMED_OUT_SLOT_OCCUPIED",
                    queryBlockedScope = scope.copy(connectionGeneration = scope.connectionGeneration + 1)) to false,
                AccessibilityReadResult.Rejected(ReadRejection.BUSY, queryStage = "TIMED_OUT_SLOT_OCCUPIED",
                    queryBlockedScope = scope) to true
            )
            for ((value, expectedFault) in cases) {
                rejection = value
                facts.clear()
                assertEquals(value, runtime.observePage())
                val faults = facts.filter { it.kind == RuntimeFactKind.PAGE_UNAVAILABLE && it.faultConfirmed }
                assertEquals(if (expectedFault) 1 else 0, faults.size)
                if (expectedFault) {
                    assertEquals("QUERY_SLOT_BLOCKED_AFTER_DEADLINE", faults.single().reason)
                    assertEquals("TIMED_OUT_SLOT_OCCUPIED", faults.single().queryStage)
                    assertEquals("INITIAL_WINDOW", faults.single().pageReadBoundary)
                    assertNotNull(faults.single().faultContext)
                }
                rejection = null
                assertTrue(runtime.observePage() is AccessibilityReadResult.Success)
            }
        }
    }

    @Test fun unknownInvalidationReportsOriginalEvidenceWithoutChangingRecovery() {
        val source = Source()
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        PublicRuntimeImpl(source).use { runtime ->
            val consumer = Consumer("reader")
            runtime.installRuntimeFactSink { facts += it }
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission("reader") as Admission.Granted).lease
            val original = (runtime.observePage() as AccessibilityReadResult.Success).value
            val observer = source.subscriptions.last()
            source.state = source.state.copy(windowRevision = original.windowRevision + 1)
            val event = NormalizedAccessibilityEvent(4194304, null, -1, 17, 77,
                source.state.connectionGeneration, source.state.configurationGeneration, 0,
                invalidationOnly = true, windowRevision = source.state.windowRevision)
            observer.onEvent(event)
            val unknown = facts.single { it.kind == RuntimeFactKind.UNKNOWN_EVENT }
            assertEquals(event, unknown.unknownEvent)
            assertEquals(RuntimeFactOutcome.UNKNOWN, unknown.outcome)
            assertEquals(RuntimeFactNature.UNKNOWN, unknown.nature)
            assertFalse(unknown.faultConfirmed)
            assertEquals("INVALIDATION_ONLY", unknown.reason)
            assertEquals(lease.rootTaskId, unknown.taskId)
            assertEquals(lease.rootTaskId, unknown.transactionId)
            assertEquals(original.version, unknown.pageVersion)
            assertSame(original, unknown.pageSnapshot)
            assertNotNull(unknown.faultContext)
            assertTrue(runtime.isCurrent(lease))
            await { consumer.pages.last().windowRevision == source.state.windowRevision }
            val fresh = consumer.pages.last()
            assertTrue(runtime.isPageCurrent(lease, fresh))
            // A covered, already classified event still has its own source fact;
            // it must not invalidate the newly established page a second time.
            observer.onEvent(event.copy(sequence = 78))
            assertEquals(2, facts.count { it.kind == RuntimeFactKind.UNKNOWN_EVENT })
            assertTrue(runtime.isPageCurrent(lease, fresh))
            observer.onEvent(event.copy(sequence = 79, connectionGeneration = event.connectionGeneration + 1))
            observer.onEvent(event.copy(sequence = 80, sourcePackage = source.window.packageName,
                invalidationOnly = false))
            assertEquals(2, facts.count { it.kind == RuntimeFactKind.UNKNOWN_EVENT })
            assertTrue(source.capturePurposes.isEmpty())
            assertTrue(facts.filter { it.kind == RuntimeFactKind.UNKNOWN_EVENT }.none { it.faultConfirmed })

            // A new target state notification is a fact, even when the window ID is unchanged.
            val beforeState = (runtime.observePage() as AccessibilityReadResult.Success).value
            source.state = source.state.copy(windowRevision = beforeState.windowRevision + 1)
            val stateEvent = event.copy(eventType = 32, sourcePackage = source.window.packageName,
                windowId = source.window.windowId, sequence = 81, invalidationOnly = false,
                windowRevision = source.state.windowRevision)
            observer.onEvent(stateEvent)
            val stateFact = facts.last { it.kind == RuntimeFactKind.UNKNOWN_EVENT }
            assertEquals("TARGET_WINDOW_STATE_UNATTRIBUTED", stateFact.reason)
            assertEquals(stateEvent, stateFact.unknownEvent)
            assertSame(beforeState, stateFact.pageSnapshot)
            assertFalse(stateFact.faultConfirmed)
            assertNotNull(stateFact.faultContext)
            await { consumer.pages.last().windowRevision == source.state.windowRevision }
            observer.onEvent(stateEvent.copy(sequence = 82))
            assertEquals(3, facts.count { it.kind == RuntimeFactKind.UNKNOWN_EVENT })

            // Same-window content notification is not a proven semantic page change.
            val beforeContent = (runtime.observePage() as AccessibilityReadResult.Success).value
            source.state = source.state.copy(windowRevision = beforeContent.windowRevision + 1)
            val content = stateEvent.copy(eventType = 2048, sequence = 83, windowRevision = source.state.windowRevision)
            observer.onEvent(content)
            assertEquals(3, facts.count { it.kind == RuntimeFactKind.UNKNOWN_EVENT })
            await { consumer.pages.last().windowRevision == source.state.windowRevision }

            // Another target window's content is a different-window signal, not proof of a popup or a touch.
            val beforeOther = (runtime.observePage() as AccessibilityReadResult.Success).value
            source.state = source.state.copy(windowRevision = beforeOther.windowRevision + 1)
            val other = content.copy(windowId = source.window.windowId + 1, sequence = 84,
                windowRevision = source.state.windowRevision)
            observer.onEvent(other)
            val otherFact = facts.last { it.kind == RuntimeFactKind.UNKNOWN_EVENT }
            assertEquals("TARGET_OTHER_WINDOW_UNATTRIBUTED", otherFact.reason)
            assertEquals(other, otherFact.unknownEvent)
            assertSame(beforeOther, otherFact.pageSnapshot)
            assertFalse(otherFact.faultConfirmed)
            assertEquals(4, facts.count { it.kind == RuntimeFactKind.UNKNOWN_EVENT })
            await { consumer.pages.last().windowRevision == source.state.windowRevision }
            val beforeRepeat = consumer.pages.last()
            source.state = source.state.copy(windowRevision = beforeRepeat.windowRevision + 1)
            observer.onEvent(event.copy(sequence = 85, windowRevision = source.state.windowRevision,
                repeatedObservation = true))
            assertEquals(4, facts.count { it.kind == RuntimeFactKind.UNKNOWN_EVENT })
            await { consumer.pages.last().windowRevision == source.state.windowRevision }
            assertTrue(runtime.isCurrent(lease))
            assertTrue(source.capturePurposes.isEmpty())
        }
    }

    @Test fun coveredEventDoesNotWithdrawNewEvidenceButNewRevisionDoes() {
        val source = Source()
        PublicRuntimeImpl(source).use { runtime ->
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission("reader") as Admission.Granted).lease
            val original = consumer.pages.last()
            source.state = source.state.copy(windowRevision = 3)
            val current = (runtime.observePage() as AccessibilityReadResult.Success).value
            assertFalse(runtime.isPageCurrent(lease, original))
            assertTrue(runtime.isPageCurrent(lease, current))
            val reads = source.reads.get()
            source.event(revision = 2)
            source.event(revision = 3)
            Thread.sleep(250)
            assertEquals(reads, source.reads.get())
            assertTrue(runtime.isPageCurrent(lease, current))
            source.state = source.state.copy(windowRevision = 4)
            source.event(revision = 4)
            assertFalse(runtime.isPageCurrent(lease, current))
            await { consumer.pages.last().windowRevision == 4L }
            assertTrue(runtime.isCurrent(lease))
            assertTrue(runtime.isPageCurrent(lease, consumer.pages.last()))
        }
    }

    @Test fun reconciledStatusDoesNotConsumeNewPageWakeup() {
        val source = Source()
        val root = java.util.concurrent.atomic.AtomicReference<OperationLease>()
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installRuntimeFactSink { facts += it }
            runtime.register(object : RuntimeBusiness {
                override val id = "wake-reader"
                override fun admissionRejection(page: PageSnapshot): String? = null
                override fun execute(lease: OperationLease): Long? {
                    root.compareAndSet(null, lease)
                    return 30_000L
                }
            })
            runtime.start()
            await { root.get() != null && facts.any { it.kind == RuntimeFactKind.EXECUTION_ENDED } }
            val lease = checkNotNull(root.get())
            val original = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            source.state = source.state.copy(windowRevision = original.windowRevision + 1)
            // The business's status check sees the revision before its event is delivered.
            assertTrue(runtime.isCurrent(lease))
            assertFalse(runtime.isPageCurrent(lease, original))
            val reads = source.reads.get()
            source.event(revision = source.state.windowRevision)
            await { pageOrNull(runtime.requestPage(lease, PageDemand.Existing))?.windowRevision == source.state.windowRevision }
            assertTrue(runtime.isCurrent(lease))
            val recovered = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            assertTrue(runtime.isPageCurrent(lease, recovered))
            assertTrue(source.reads.get() > reads)
            val recoveredReads = source.reads.get()
            repeat(3) { source.event(revision = source.state.windowRevision) }
            Thread.sleep(250)
            assertEquals(recoveredReads, source.reads.get())
            assertEquals(1, facts.count { it.kind == RuntimeFactKind.ADMISSION &&
                it.outcome == RuntimeFactOutcome.SUCCESS })
        }
    }

    @Test fun singleBusinessPassiveObservationDoesNotWaitForActiveDriver() {
        val source = Source()
        val childOwner = java.util.concurrent.atomic.AtomicReference<ChildAuthorization>()
        val samples = CopyOnWriteArrayList<PageSnapshot>()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val started = java.util.concurrent.atomic.AtomicBoolean()
        val child = object : RuntimeTransaction {
            override val id = "text-child"
            override val needsPageText = true
        }
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installRuntimeFactSink { fact ->
                if (fact.kind == RuntimeFactKind.PAGE_SNAPSHOT) fact.pageSnapshot?.let(samples::add)
            }
            runtime.register(object : RuntimeBusiness {
                override val id = "only-business"
                override fun admissionRejection(page: PageSnapshot): String? = null
                override fun execute(lease: OperationLease): Long? {
                    if (!started.compareAndSet(false, true)) return 30_000L
                    val page = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
                    check(page.nodes.text == null)
                    childOwner.set(checkNotNull(runtime.authorizeChild(lease, page.version, child) { _, _ -> }))
                    entered.countDown()
                    check(release.await(8, TimeUnit.SECONDS))
                    return 30_000L
                }
            })
            runtime.start()
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS))
                val auth = checkNotNull(childOwner.get())
                await { pageOrNull(runtime.requestPage(auth, PageDemand.Existing))?.nodes?.text == "label" }
                val current = checkNotNull(pageOrNull(runtime.requestPage(auth, PageDemand.Existing)))
                assertEquals("label", current.nodes.text)
                assertSame(samples.last(), current)
                assertEquals("Observation must not wait for the driver to finish", 1L, release.count)
                val reads = source.reads.get()
                source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                assertTrue(runtime.isCurrent(auth))
                source.event(revision = source.state.windowRevision)
                await { pageOrNull(runtime.requestPage(auth, PageDemand.Existing))?.windowRevision == source.state.windowRevision }
                assertTrue(source.reads.get() > reads)
                assertEquals(1L, release.count)
                assertTrue(runtime.isCurrent(auth))
            } finally {
                release.countDown()
            }
        }
    }

    @Test fun reconnectionReplacesSubscriptionAndRejectsOldLease() {
        val source = Source()
        PublicRuntimeImpl(source).use { runtime ->
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val original = consumer.pages.last()
            val oldObserver = source.subscriptions.last()
            val oldLease = (runtime.requestAdmission("reader") as Admission.Granted).lease
            source.state = source.state.copy(bound = false, initialized = false, connectionGeneration = 2)
            await { source.closedSubscriptions.get() > 0 }
            source.state = source.state.copy(bound = true, initialized = true, connectionGeneration = 3, windowRevision = 1)
            await { consumer.pages.last().connectionGeneration == 3L }
            assertEquals(2, source.subscriptions.size)
            assertTrue(consumer.pages.last().version > original.version)
            val newLease = (runtime.requestAdmission("reader") as Admission.Granted).lease
            assertNotEquals(oldLease, newLease)
            runtime.release(oldLease)
            assertTrue(runtime.requestAdmission("reader") is Admission.Rejected)
            oldObserver.onEvent(NormalizedAccessibilityEvent(2048, source.window.packageName, 3, 1, 1, 1, 1, 0))
            assertTrue(runtime.requestAdmission("reader") is Admission.Rejected)
        }
    }

    @Test fun automaticInputReadbackSharesScheduledCaptureAfterEditorResize() {
        val source = Source()
        val editor = EditorTarget("com.example.target:id/editor", "android.widget.EditText",
            ScreenBounds(10, 10, 40, 30))
        val resized = editor.copy(bounds = ScreenBounds(10, 5, 40, 30))
        fun node(target: EditorTarget) = NodeSnapshot(target.className, target.viewId, null, null,
            target.bounds, true, false, emptyList(), false, editable = true, enabled = true)
        source.editorNode = node(editor)
        val armed = java.util.concurrent.atomic.AtomicBoolean(false)
        val started = java.util.concurrent.atomic.AtomicBoolean(false)
        val inputThread = java.util.concurrent.atomic.AtomicReference<Thread>()
        val scheduledRead = CountDownLatch(1)
        val joining = CountDownLatch(1)
        val drain = CountDownLatch(1)
        val done = CountDownLatch(1)
        val written = java.util.concurrent.atomic.AtomicReference<EditorOutcome>()
        val refreshed = java.util.concurrent.atomic.AtomicReference<AccessibilityReadResult<PageSnapshot>>()
        val readback = java.util.concurrent.atomic.AtomicReference<EditorOutcome>()
        val gateway = object : AccessibilityClient by source {
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {
                if (Thread.currentThread() !== inputThread.get() && armed.compareAndSet(true, false)) {
                    scheduledRead.countDown()
                    check(drain.await(5, TimeUnit.SECONDS))
                }
                return source.activeWindow()
            }
        }
        source.editorCall = { operation, guard ->
            guard.execute {
                when (operation) {
                    is EditorOperation.Replace -> {
                        source.editorNode = node(resized)
                        source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                        armed.set(true)
                        EditorOutcome.Accepted
                    }
                    EditorOperation.Read -> EditorOutcome.Text("A")
                }
            }
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            val samples = CopyOnWriteArrayList<PageSnapshot>()
            runtime.installRuntimeFactSink { fact ->
                if (fact.kind == RuntimeFactKind.PAGE_SNAPSHOT) fact.pageSnapshot?.let(samples::add)
            }
            val business = object : RuntimeBusiness {
                override val id = "automatic-input"
                override fun admissionRejection(page: PageSnapshot): String? = null
                override fun execute(lease: OperationLease): Long? {
                    if (!started.compareAndSet(false, true)) return 1000L
                    inputThread.set(Thread.currentThread())
                    try {
                        val current = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
                        written.set(runtime.operateEditor(lease, current, editor,
                            EditorOperation.Replace("", "A")))
                        if (written.get() == EditorOutcome.Accepted) {
                            check(scheduledRead.await(3, TimeUnit.SECONDS))
                            joining.countDown()
                            val fresh = runtime.observePage()
                            refreshed.set(fresh)
                            if (fresh is AccessibilityReadResult.Success) {
                                readback.set(runtime.operateEditor(lease, fresh.value, resized, EditorOperation.Read))
                            }
                        }
                    } finally {
                        armed.set(false)
                        done.countDown()
                    }
                    return 1000L
                }
            }
            runtime.register(business)
            runtime.register(Consumer("other", eligible = false))
            runtime.start()
            try {
                assertTrue(joining.await(5, TimeUnit.SECONDS))
                await { inputThread.get().state == Thread.State.TIMED_WAITING || done.count == 0L }
                assertEquals("Input must join rather than reject the in-flight observation", 1L, done.count)
                assertEquals(1, source.reads.get())
                drain.countDown()
                assertTrue(done.await(5, TimeUnit.SECONDS))
                assertEquals(EditorOutcome.Accepted, written.get())
                val fresh = refreshed.get()
                assertTrue("Post-write refresh was " + fresh, fresh is AccessibilityReadResult.Success)
                assertSame(samples.last(), (fresh as AccessibilityReadResult.Success).value)
                assertEquals(2, source.reads.get())
                val actual = readback.get()
                assertTrue("Expected editor text, got " + actual, actual is EditorOutcome.Text)
                assertEquals("A", (actual as EditorOutcome.Text).value)
            } finally {
                armed.set(false)
                drain.countDown()
            }
        }
    }

    @Test fun activeBusinessMustStillObserveOtherMainPageBeforeBlockedStepReturns() {
        val source = Source()
        val entered = CountDownLatch(1)
        val revoked = CountDownLatch(1)
        val drain = CountDownLatch(1)
        val originalLease = java.util.concurrent.atomic.AtomicReference<OperationLease>()
        val destinationPages = CopyOnWriteArrayList<PageSnapshot>()
        PublicRuntimeImpl(source).use { runtime ->
            val business = object : RuntimeBusiness {
                override val id = "first"
                override fun admissionRejection(page: PageSnapshot): String? =
                    if (page.nodes.viewId == "root-id") null else "BUSINESS_REJECTED"
                override fun execute(lease: OperationLease): Long? {
                    originalLease.set(lease)
                    entered.countDown()
                    try {
                        drain.await()
                    } catch (_: InterruptedException) {
                        revoked.countDown()
                        drain.await()
                    }
                    return null
                }
            }
            val other = object : RuntimeBusiness {
                override val id = "second"
                override val automatic = false
                override fun admissionRejection(page: PageSnapshot): String? =
                    if (page.nodes.viewId == "second-page") null else "BUSINESS_REJECTED"
                override fun onPage(snapshot: PageSnapshot) { destinationPages += snapshot }
                override fun execute(lease: OperationLease): Long? = null
            }
            runtime.register(business)
            runtime.register(other)
            runtime.start()
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS))
                val root = requireNotNull(originalLease.get())
                assertTrue(runtime.isCurrent(root))
                source.rootId = "second-page"
                source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                source.event(revision = source.state.windowRevision)
                assertTrue("Other main page must revoke the old step before it returns",
                    revoked.await(5, TimeUnit.SECONDS))
                assertFalse(runtime.isCurrent(root))
                await { destinationPages.lastOrNull()?.nodes?.viewId == "second-page" }
            } finally {
                drain.countDown()
            }
        }
    }

    @Test fun admittedDriverCanConsumeLocalWorkWithoutFreshPageButCannotAuthorizeFromOldEvidence() {
        val source = Source()
        val first = java.util.concurrent.atomic.AtomicReference<PageSnapshot>()
        val seen = CountDownLatch(1)
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installRuntimeFactSink { facts += it }
            runtime.register(object : RuntimeBusiness {
                override val id = "local-work"
                // This fixture has no proof for a partial entrance. A missing
                // page must exercise the admitted driver's non-page work path,
                // not the newly supported positive partial-entrance path.
                override fun admissionRejection(page: PageSnapshot): String? =
                    if (page.partialReason != null) RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN
                    else null
                override fun execute(lease: OperationLease): Long? {
                    val original = first.get()
                    if (original == null) {
                        first.set(checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing))))
                        source.normalPartial = ReadRejection.BUDGET_NODES
                        source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                        source.event(revision = source.state.windowRevision)
                        return null
                    }
                    assertTrue(runtime.isCurrent(lease))
                    assertNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
                    assertFalse(runtime.isPageCurrent(lease, original))
                    assertNull(runtime.authorizeChild(lease, original.version, object : RuntimeTransaction {
                        override val id = "stale-child"
                    }) { _, _ -> })
                    // Non-page work can defer its own round without inventing a new page or action.
                    assertTrue(runtime.release(lease, RuntimeRoundOutcome.DEFERRED))
                    seen.countDown()
                    return null
                }
            })
            runtime.start()
            assertTrue("An admitted owner must not wait for a complete page to process local work",
                seen.await(5, TimeUnit.SECONDS))
            val reads = source.reads.get()
            await { source.reads.get() > reads }
            assertEquals(1, facts.count { it.kind == RuntimeFactKind.ADMISSION &&
                it.outcome == RuntimeFactOutcome.SUCCESS })
            assertTrue(facts.any { it.kind == RuntimeFactKind.OWNERSHIP_RELEASED &&
                it.roundOutcome == RuntimeRoundOutcome.DEFERRED })
        }
    }

    @Test fun finalWindowQueryLocalFailurePreservesCurrentEvidenceAndSourceReason() {
        val source = Source()
        val countdown = AtomicInteger(0)
        var failure = AccessibilityReadResult.Rejected(ReadRejection.BUSY, queryStage = "ADMISSION")
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        val gateway = object : AccessibilityClient by source {
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> =
                if (countdown.decrementAndGet() == 0) failure else source.activeWindow()
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            runtime.installRuntimeFactSink { facts += it }
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
            val original = consumer.pages.last()
            val published = consumer.pages.size
            for (localFailure in listOf(
                AccessibilityReadResult.Rejected(ReadRejection.BUSY, queryStage = "ADMISSION"),
                AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME, queryStage = "WAIT_DEADLINE")
            )) {
                failure = localFailure
                countdown.set(2)
                assertEquals(localFailure, runtime.observePage())
                assertSame(original, pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
                assertTrue(runtime.isPageCurrent(lease, original))
                assertEquals(published, consumer.pages.size)
            }
            assertFalse(facts.any { it.kind == RuntimeFactKind.PAGE_UNAVAILABLE })
        }
    }

    @Test fun finalWindowQueryActualLossWithdrawsEvidenceAndPreservesSourceReason() {
        val source = Source()
        val countdown = AtomicInteger(0)
        val failure = AccessibilityReadResult.Rejected(ReadRejection.NO_WINDOW, queryStage = "WINDOW_SELECTION")
        val gateway = object : AccessibilityClient by source {
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {
                if (countdown.decrementAndGet() == 0) {
                    source.failure = failure.reason
                    return failure
                }
                return source.activeWindow()
            }
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
            val original = consumer.pages.last()
            countdown.set(2)
            assertEquals(failure, runtime.observePage())
            assertNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            assertFalse(runtime.isPageCurrent(lease, original))
            assertTrue(runtime.isCurrent(lease))
        }
    }

    @Test fun admittedLocalStepRunsWhileScheduledObservationIsBlocked() {
        val source = Source()
        val armed = java.util.concurrent.atomic.AtomicBoolean(false)
        val readEntered = CountDownLatch(1)
        val releaseRead = CountDownLatch(1)
        val localStep = CountDownLatch(1)
        val invocations = AtomicInteger()
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        val gateway = object : AccessibilityClient by source {
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {
                if (armed.compareAndSet(true, false)) {
                    readEntered.countDown()
                    check(releaseRead.await(5, TimeUnit.SECONDS))
                    return AccessibilityReadResult.Rejected(ReadRejection.NO_WINDOW)
                }
                return source.activeWindow()
            }
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            runtime.installRuntimeFactSink { facts += it }
            runtime.register(object : RuntimeBusiness {
                override val id = "local-step"
                override fun admissionRejection(page: PageSnapshot): String? = null
                override fun execute(lease: OperationLease): Long? {
                    if (invocations.incrementAndGet() == 1) return 30_000L
                    check(readEntered.await(3, TimeUnit.SECONDS))
                    check(runtime.isCurrent(lease))
                    check(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)) == null)
                    localStep.countDown()
                    return 30_000L
                }
            })
            // The scheduler continues observing alternative main pages during an admitted step.
            runtime.register(Consumer("other", eligible = false))
            runtime.start()
            try {
                await { facts.any { it.kind == RuntimeFactKind.EXECUTION_ENDED } }
                armed.set(true)
                source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                source.event(revision = source.state.windowRevision)
                assertTrue(readEntered.await(3, TimeUnit.SECONDS))
                assertTrue("A local driver step must not wait for the scheduled read", localStep.await(3, TimeUnit.SECONDS))
                assertEquals(1L, releaseRead.count)
            } finally {
                releaseRead.countDown()
            }
        }
    }

    @Test fun authorityHandoffReusesCurrentObservationWithoutNewReadOrOldOwnerPermission() {
        val source = Source()
        PublicRuntimeImpl(source).use { runtime ->
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val root = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
            val original = consumer.pages.last()
            val reads = source.reads.get()
            repeat(8) {
                assertSame(original, pageOrNull(runtime.requestPage(root)))
                assertSame(original, pageOrNull(runtime.requestPage(root, PageDemand.Existing)))
            }
            assertSame(original, pageOrNull(runtime.requestPage(root,
                PageDemand.Independent(afterVersion = original.version - 1,
                    notBeforeMillis = original.capturedAtMillis))))
            assertEquals(reads, source.reads.get())
            val child = runtime.authorizeChild(root, original.version, object : RuntimeTransaction {
                override val id = "child-reuse"
            }) { _, _ -> }!!
            assertNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing)))
            assertSame(original, pageOrNull(runtime.requestPage(child, PageDemand.Existing)))
            assertTrue(runtime.completeChild(child, original.version, ChildResult(ChildResult.Status.COMPLETED, true)))
            assertNull(pageOrNull(runtime.requestPage(child, PageDemand.Existing)))
            assertSame(original, pageOrNull(runtime.requestPage(root, PageDemand.Existing)))
            assertEquals(reads, source.reads.get())

            // A bounded failed observation must not revoke still-current complete
            // evidence, nor grant authority based on the partial result itself.
            source.normalPartial = ReadRejection.BUDGET_NODES
            val partial = runtime.requestPage(root, PageDemand.Independent(afterVersion = original.version))
                as AccessibilityReadResult.Partial<PageSnapshot>
            assertEquals(ReadRejection.BUDGET_NODES, partial.reason)
            assertFalse(runtime.isPageCurrent(root, partial.value))
            assertSame(original, pageOrNull(runtime.requestPage(root, PageDemand.Existing)))
            val nextChild = checkNotNull(runtime.authorizeChild(root, original.version,
                object : RuntimeTransaction {
                    override val id = "child-after-local-budget"
                }) { _, _ -> })
            assertNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing)))
            assertSame(original, pageOrNull(runtime.requestPage(nextChild, PageDemand.Existing)))

            // Once the actual content revision changes, the earlier evidence
            // cannot prove a returned result even though child ownership survives.
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            assertTrue(runtime.isCurrent(nextChild))
            assertNull(pageOrNull(runtime.requestPage(nextChild, PageDemand.Existing)))
            assertFalse(runtime.completeChild(nextChild, original.version,
                ChildResult(ChildResult.Status.COMPLETED, true)))
            assertFalse(runtime.isCurrent(root))

            source.normalPartial = null
            source.event(revision = source.state.windowRevision)
            await { pageOrNull(runtime.requestPage(nextChild, PageDemand.Existing)) != null }
            val recovered = checkNotNull(pageOrNull(runtime.requestPage(nextChild, PageDemand.Existing)))
            assertTrue(recovered.version > original.version)
            assertTrue(runtime.completeChild(nextChild, recovered.version,
                ChildResult(ChildResult.Status.COMPLETED, true)))
            assertNull(pageOrNull(runtime.requestPage(nextChild, PageDemand.Existing)))
            assertSame(recovered, pageOrNull(runtime.requestPage(root, PageDemand.Existing)))
        }
    }

    @Test fun finalWindowMismatchWithdrawsEarlierObservationEvenWithoutContentEvent() {
        val source = Source()
        val countdown = AtomicInteger()
        val gateway = object : AccessibilityClient by source {
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {
                val result = source.activeWindow()
                if (countdown.decrementAndGet() == 0 && result is AccessibilityReadResult.Success)
                    return AccessibilityReadResult.Success(result.value.copy(windowId = result.value.windowId + 1))
                return result
            }
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
            val original = consumer.pages.last()
            countdown.set(2)
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE), runtime.observePage())
            assertFalse(runtime.isPageCurrent(lease, original))
            assertNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            assertTrue(runtime.isCurrent(lease))
        }
    }

    @Test fun localRefreshBudgetDoesNotWithdrawCurrentEvidence() {
        val source = Source()
        PublicRuntimeImpl(source).use { runtime ->
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
            val original = consumer.pages.last()
            val reads = source.reads.get()
            assertSame(original, pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            assertEquals(reads, source.reads.get())
            source.normalPartial = ReadRejection.BUDGET_NODES
            val partial = runtime.observePage() as AccessibilityReadResult.Partial<PageSnapshot>
            assertEquals(ReadRejection.BUDGET_NODES, partial.reason)
            assertEquals(ReadRejection.BUDGET_NODES, partial.value.partialReason)
            assertEquals(partial.value.windowRevision, checkNotNull(partial.value.windowRevisionAfterCapture))
            assertEquals(partial.value.windowRevision, checkNotNull(partial.value.windowRevisionAtDeliveryCheck))
            assertEquals(true, partial.value.sampledRevisionsUnchanged)
            assertFalse(runtime.isPageCurrent(lease, partial.value))
            assertSame(original, pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            source.normalPartial = null
            source.failure = ReadRejection.NO_WINDOW
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.NO_WINDOW), runtime.observePage())
            assertNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            assertFalse(runtime.isPageCurrent(lease, original))
            assertTrue(runtime.isCurrent(lease))
        }
    }

    @Test fun partialEntranceUsesActualRequiredIdCoverageWithoutPromotingUnknown() {
        val source = Source()
        val field = NodeSnapshot.FieldRead.COMPLETE
        fun tree(rootId: String, unknown: Boolean = false): NodeSnapshot {
            val child = NodeSnapshot("TextView", "irrelevant", "prefix", null, source.window.bounds,
                true, false, emptyList(), true, originalChildCount = 0, indexInParent = 0,
                classNameRead = field, viewIdRead = if (unknown) NodeSnapshot.FieldRead.UNKNOWN else field,
                textRead = NodeSnapshot.FieldRead.TRUNCATED, contentDescriptionRead = field)
            return NodeSnapshot("root", rootId, null, null, source.window.bounds, true, false,
                listOf(child), true, originalChildCount = 1, classNameRead = field, viewIdRead = field,
                textRead = field, contentDescriptionRead = field)
        }
        var sampled = tree("first-anchor")
        val gateway = object : AccessibilityClient by source {
            override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                                      onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> =
                AccessibilityReadResult.Partial(sampled, ReadRejection.BUDGET_FIELD, queryStage = "TREE_TRAVERSAL")
        }
        fun business(id: String, anchor: String) = object : RuntimeBusiness {
            override val id = id
            override val automatic = false
            override fun execute(lease: OperationLease): Long? = null
            override fun admissionRejection(page: PageSnapshot): String? = when (page.nodes.viewIdPresence(anchor)) {
                true -> null
                false -> "BUSINESS_REJECTED"
                null -> RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN
            }
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            runtime.installRuntimeFactSink { facts += it }
            runtime.register(business("first", "first-anchor"))
            runtime.register(business("second", "second-anchor"))
            runtime.start()
            await { facts.any { it.kind == RuntimeFactKind.PAGE_AVAILABLE } }
            val lease = (runtime.requestAdmission("first") as Admission.Granted).lease
            val first = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            assertEquals(ReadRejection.BUDGET_FIELD, first.partialReason)
            assertTrue(runtime.isPageCurrent(lease, first))
            val next = runtime.observePage() as AccessibilityReadResult.Partial<PageSnapshot>
            assertSame(next.value, pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            assertTrue(runtime.isPageCurrent(lease, next.value))
            assertFalse(runtime.isPageCurrent(lease, next.value.copy()))
            assertEquals(true, sampled.viewIdPresence("first-anchor"))
            assertEquals(false, sampled.viewIdPresence("second-anchor"))

            sampled = tree("first-anchor", unknown = true)
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            assertNull(sampled.viewIdPresence("second-anchor"))
            val unresolved = runtime.observePage() as AccessibilityReadResult.Partial<PageSnapshot>
            assertFalse(runtime.isPageCurrent(lease, unresolved.value))
            assertNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            assertTrue(runtime.isCurrent(lease))

            sampled = tree("second-anchor")
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            val destination = runtime.observePage() as AccessibilityReadResult.Partial<PageSnapshot>
            assertFalse(runtime.isCurrent(lease))
            val second = (runtime.requestAdmission("second") as Admission.Granted).lease
            assertSame(destination.value, pageOrNull(runtime.requestPage(second, PageDemand.Existing)))
            assertTrue(runtime.isPageCurrent(second, destination.value))
        }
    }

    @Test fun installedPartialEditorRetainsExactAuthorityAndRawCandidateCoverage() {
        val source = Source()
        val editor = EditorTarget("editor", "android.widget.EditText", ScreenBounds(10, 10, 40, 30))
        val field = NodeSnapshot.FieldRead.COMPLETE
        fun tree(unknown: Boolean = false, missing: Boolean = false, duplicate: Boolean = false,
                 classCut: Boolean = false, editorClassCut: Boolean = false): NodeSnapshot {
            fun control(index: Int) = NodeSnapshot(editor.className, editor.viewId, null, null,
                editor.bounds, true, false, emptyList(), editorClassCut, editable = true, enabled = true,
                originalChildCount = 0, indexInParent = index,
                classNameRead = if (editorClassCut) NodeSnapshot.FieldRead.TRUNCATED else field, viewIdRead = field,
                textRead = NodeSnapshot.FieldRead.SUPPRESSED, contentDescriptionRead = NodeSnapshot.FieldRead.SUPPRESSED)
            val caption = NodeSnapshot("TextView", "caption", "prefix", null, source.window.bounds,
                true, false, emptyList(), true,
                originalChildCount = if (missing) 1 else 0, indexInParent = 1,
                classNameRead = if (classCut) NodeSnapshot.FieldRead.TRUNCATED else field,
                viewIdRead = if (unknown) NodeSnapshot.FieldRead.UNKNOWN else field,
                textRead = if (classCut) field else NodeSnapshot.FieldRead.TRUNCATED, contentDescriptionRead = field,
                childGaps = if (missing) listOf(NodeSnapshot.ChildGap(0, 1, ReadRejection.NODE_UNAVAILABLE)) else emptyList())
            val children = listOf(control(0), caption) + if (duplicate) listOf(control(2)) else emptyList()
            return NodeSnapshot("root", "root-id", null, null, source.window.bounds, true, false,
                children, true, originalChildCount = children.size,
                classNameRead = field, viewIdRead = field, textRead = field, contentDescriptionRead = field)
        }
        val sampled = java.util.concurrent.atomic.AtomicReference(tree())
        val gateway = object : AccessibilityClient by source {
            override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                                      onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> =
                AccessibilityReadResult.Partial(sampled.get(), ReadRejection.BUDGET_FIELD, queryStage = "TREE_TRAVERSAL")
        }
        val calls = AtomicInteger()
        source.editorCall = { operation, guard ->
            calls.incrementAndGet()
            assertEquals(EditorOperation.Read, operation)
            guard.execute { EditorOutcome.Text("draft") }
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            val pages = CopyOnWriteArrayList<PageSnapshot>()
            runtime.register(object : RuntimeBusiness {
                override val id = "editor-owner"
                override val automatic = false
                override fun execute(lease: OperationLease): Long? = null
                override fun onPage(snapshot: PageSnapshot) { pages += snapshot }
                override fun admissionRejection(page: PageSnapshot): String? =
                    if (page.nodes.viewIdPresence("root-id") == true) null else RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN
            })
            runtime.start()
            await { pages.isNotEmpty() }
            val lease = (runtime.requestAdmission("editor-owner") as Admission.Granted).lease
            val accepted = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            assertSame(sampled.get(), accepted.nodes)
            assertEquals(ReadRejection.BUDGET_FIELD, accepted.partialReason)
            assertEquals("TREE_TRAVERSAL", accepted.queryStage)
            val editorEvidence = accepted.nodes.children.first()
            assertEquals(field, editorEvidence.classNameRead)
            assertEquals(field, editorEvidence.viewIdRead)
            assertEquals(NodeSnapshot.FieldRead.SUPPRESSED, editorEvidence.textRead)
            assertEquals(NodeSnapshot.FieldRead.SUPPRESSED, editorEvidence.contentDescriptionRead)
            assertEquals(NodeSnapshot.FieldRead.TRUNCATED, accepted.nodes.children[1].textRead)
            val firstRead = runtime.operateEditor(lease, accepted, editor, EditorOperation.Read)
            assertTrue("Expected editor text, got " + firstRead, firstRead is EditorOutcome.Text)
            assertEquals("draft", (firstRead as EditorOutcome.Text).value)
            assertEquals(EditorOutcome.Rejected(EditorOutcome.Reason.TARGET_LOST),
                runtime.operateEditor(lease, accepted.copy(), editor, EditorOperation.Read))
            assertEquals(EditorOutcome.Rejected(EditorOutcome.Reason.TARGET_LOST),
                runtime.operateEditor(lease, accepted, editor.copy(bounds = source.window.bounds), EditorOperation.Read))
            fun refresh(tree: NodeSnapshot): PageSnapshot {
                sampled.set(tree)
                source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                val current = (runtime.observePage() as AccessibilityReadResult.Partial<PageSnapshot>).value
                assertTrue(runtime.isPageCurrent(lease, current))
                return current
            }
            assertEquals(EditorOutcome.Rejected(EditorOutcome.Reason.UNAVAILABLE),
                runtime.operateEditor(lease, refresh(tree(unknown = true)), editor, EditorOperation.Read))
            val missing = refresh(tree(missing = true))
            assertSame(sampled.get(), missing.nodes)
            assertEquals(listOf(NodeSnapshot.ChildGap(0, 1, ReadRejection.NODE_UNAVAILABLE)),
                missing.nodes.children[1].childGaps)
            assertEquals(1, missing.nodes.children[1].originalChildCount)
            assertEquals(EditorOutcome.Rejected(EditorOutcome.Reason.UNAVAILABLE),
                runtime.operateEditor(lease, missing, editor, EditorOperation.Read))
            assertEquals(EditorOutcome.Rejected(EditorOutcome.Reason.TARGET_LOST),
                runtime.operateEditor(lease, refresh(tree(duplicate = true)), editor, EditorOperation.Read))
            assertEquals(EditorOutcome.Rejected(EditorOutcome.Reason.UNAVAILABLE),
                runtime.operateEditor(lease, refresh(tree(editorClassCut = true)), editor, EditorOperation.Read))
            assertEquals(1, calls.get())
            val fresh = refresh(tree(classCut = true))
            val finalRead = runtime.operateEditor(lease, fresh, editor, EditorOperation.Read)
            assertTrue("Expected editor text, got " + finalRead, finalRead is EditorOutcome.Text)
            assertEquals("draft", (finalRead as EditorOutcome.Text).value)
            assertEquals(2, calls.get())
        }
    }

    @Test fun partialChildPageUsesLeafProofAndRejectsUnresolvedCompetingEntrance() {
        val source = Source()
        val sampled = java.util.concurrent.atomic.AtomicReference<NodeSnapshot?>()
        val field = NodeSnapshot.FieldRead.COMPLETE
        fun tree(id: String, unknown: Boolean = false): NodeSnapshot {
            val irrelevant = NodeSnapshot("TextView", "other", "prefix", null, source.window.bounds,
                true, false, emptyList(), true, originalChildCount = 0, indexInParent = 0,
                classNameRead = field, viewIdRead = if (unknown) NodeSnapshot.FieldRead.UNKNOWN else field,
                textRead = NodeSnapshot.FieldRead.TRUNCATED, contentDescriptionRead = field)
            return NodeSnapshot("root", id, null, null, source.window.bounds, true, false,
                listOf(irrelevant), true, originalChildCount = 1, classNameRead = field,
                viewIdRead = field, textRead = field, contentDescriptionRead = field)
        }
        val gateway = object : AccessibilityClient by source {
            override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                                      onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> =
                sampled.get()?.let { AccessibilityReadResult.Partial(it, ReadRejection.BUDGET_FIELD,
                    queryStage = "TREE_TRAVERSAL") }
                    ?: source.nodeSnapshot(windowId, includeText, purpose, onWindowSelected)
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            val parentPages = CopyOnWriteArrayList<PageSnapshot>()
            val parent = object : RuntimeBusiness {
                override val id = "parent"
                override val automatic = false
                override fun execute(lease: OperationLease): Long? = null
                override fun onPage(snapshot: PageSnapshot) { parentPages += snapshot }
                override fun admissionRejection(page: PageSnapshot): String? =
                    if (page.partialReason == null) {
                        if (page.nodes.viewId == "root-id") null else "BUSINESS_REJECTED"
                    } else when (page.nodes.viewIdPresence("root-id")) {
                        true -> null
                        false -> "BUSINESS_REJECTED"
                        null -> RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN
                    }
            }
            val competitor = object : RuntimeBusiness {
                override val id = "competitor"
                override val automatic = false
                override fun execute(lease: OperationLease): Long? = null
                override fun admissionRejection(page: PageSnapshot): String? =
                    if (page.partialReason == null) "BUSINESS_REJECTED"
                    else when (page.nodes.viewIdPresence("foreign")) {
                        true -> null
                        false -> "BUSINESS_REJECTED"
                        null -> RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN
                    }
            }
            runtime.register(parent)
            runtime.register(competitor)
            runtime.start()
            await { parentPages.isNotEmpty() }
            val root = (runtime.requestAdmission(parent.id) as Admission.Granted).lease
            val initial = checkNotNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing)))
            val child = object : RuntimeTransaction {
                override val id = "child"
                override fun confirmsScopedPage(page: PageSnapshot): Boolean =
                    page.nodes.viewIdPresence("child-page") == true
            }
            val leaf = checkNotNull(runtime.authorizeChild(root, initial.version, child) { _, _ -> })
            fun refresh(id: String, unknown: Boolean = false): PageSnapshot {
                sampled.set(tree(id, unknown))
                source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                val read = runtime.observePage() as AccessibilityReadResult.Partial<PageSnapshot>
                assertEquals(ReadRejection.BUDGET_FIELD, read.reason)
                return read.value
            }
            val confirmed = refresh("child-page")
            assertSame(confirmed, pageOrNull(runtime.requestPage(leaf, PageDemand.Existing)))
            assertTrue(runtime.isPageCurrent(leaf, confirmed))
            assertFalse(runtime.isPageCurrent(leaf, confirmed.copy()))
            assertFalse(runtime.isCurrent(root))
            assertNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing)))

            val unresolved = refresh("child-page", unknown = true)
            assertFalse(runtime.isPageCurrent(leaf, unresolved))
            assertNull(pageOrNull(runtime.requestPage(leaf, PageDemand.Existing)))
            assertTrue(runtime.isCurrent(leaf))
            assertNull(runtime.authorizeChild(leaf, unresolved.version, object : RuntimeTransaction {
                override val id = "unknown"
            }) { _, _ -> })

            val unrelated = refresh("unrelated")
            assertFalse(runtime.isPageCurrent(leaf, unrelated))
            assertNull(pageOrNull(runtime.requestPage(leaf, PageDemand.Existing)))
            assertTrue(runtime.isCurrent(leaf))
            val again = refresh("child-page")
            assertTrue(runtime.isPageCurrent(leaf, again))

            // A positively proven competing main page still follows the
            // existing handoff. The old child must never use its evidence.
            val foreign = refresh("foreign")
            assertFalse(runtime.isCurrent(leaf))
            assertFalse(runtime.isPageCurrent(leaf, foreign))
            val other = (runtime.requestAdmission(competitor.id) as Admission.Granted).lease
            assertSame(foreign, pageOrNull(runtime.requestPage(other, PageDemand.Existing)))
        }
    }

    @Test fun stableLocalTargetOmissionDoesNotWithdrawAcceptedPageOrGrantPartialAuthority() {
        val source = Source()
        val partialRead = java.util.concurrent.atomic.AtomicBoolean(false)
        val healthy = NodeSnapshot("container", "related", null, null, source.window.bounds,
            true, false, emptyList(), false, originalChildCount = 0, indexInParent = 0,
            viewIdRead = NodeSnapshot.FieldRead.COMPLETE)
        val incomplete = NodeSnapshot("root", "root-id", null, null, source.window.bounds,
            true, false, listOf(healthy), true, originalChildCount = 2,
            childGaps = listOf(NodeSnapshot.ChildGap(1, 2, ReadRejection.NOT_TARGET)))
        val gateway = object : AccessibilityClient by source {
            override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                                      onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> {
                val read = source.nodeSnapshot(windowId, includeText, purpose, onWindowSelected)
                if (purpose == CapturePurpose.BUSINESS && partialRead.get())
                    return AccessibilityReadResult.Partial(incomplete, ReadRejection.NOT_TARGET,
                        queryStage = "TREE_TRAVERSAL")
                return read
            }
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            runtime.installRuntimeFactSink { facts += it }
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
            val original = consumer.pages.last()
            partialRead.set(true)
            val read = runtime.observePage() as AccessibilityReadResult.Partial<PageSnapshot>
            assertEquals(ReadRejection.NOT_TARGET, read.reason)
            assertEquals("TREE_TRAVERSAL", read.queryStage)
            assertSame(incomplete, read.value.nodes)
            assertEquals(true, read.value.sampledRevisionsUnchanged)
            val reads = source.reads.get()
            val local = NodeSnapshot.ScopeProof(1, healthy.subtreeStructureComplete, emptySet())
            assertEquals(true, local.unique)
            val whole = NodeSnapshot.ScopeProof(1, incomplete.subtreeStructureComplete,
                incomplete.childGaps.map { it.reason.name }.toSet())
            assertEquals(true, whole.exists)
            assertNull(whole.unique)
            assertEquals(setOf("NOT_TARGET"), whole.unresolvedReasons)
            assertEquals(reads, source.reads.get())
            // The read-only local fact neither replaces the accepted page nor grants
            // permission for the incomplete sample. The original authority survives.
            assertSame(original, pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            assertTrue(runtime.isPageCurrent(lease, original))
            assertFalse(runtime.isPageCurrent(lease, read.value))
            assertNull(runtime.authorizeChild(lease, read.value.version, object : RuntimeTransaction {
                override val id = "unconfirmed"
            }) { _, _ -> })
            assertFalse(consumer.pages.any { it.version == read.value.version })
            assertFalse(facts.any { it.kind == RuntimeFactKind.PAGE_UNAVAILABLE &&
                it.reason == ReadRejection.NOT_TARGET.name })
            val snapshotFact = facts.single { it.kind == RuntimeFactKind.PAGE_SNAPSHOT &&
                it.pageVersion == read.value.version }
            assertEquals(ReadRejection.NOT_TARGET.name, snapshotFact.reason)
            assertEquals("TREE_TRAVERSAL", snapshotFact.queryStage)

            // Missing revision evidence never becomes a positive stability proof.
            assertNull(read.value.copy(windowRevisionAfterCapture = null,
                windowRevisionAtDeliveryCheck = null).sampledRevisionsUnchanged)
            assertEquals(false, read.value.copy(windowRevisionAfterCapture = null,
                windowRevisionAtDeliveryCheck = read.value.windowRevision + 1).sampledRevisionsUnchanged)

            // The same enum as a rejected actual target-window query still
            // withdraws the accepted page; a local result is not a permission exception.
            partialRead.set(false)
            source.failure = ReadRejection.NOT_TARGET
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.NOT_TARGET), runtime.observePage())
            assertNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            assertFalse(runtime.isPageCurrent(lease, original))
            assertTrue(runtime.isCurrent(lease))
        }
    }

    @Test fun contentChangeBeforeNodeReadDoesNotInvalidateNewlySampledEvidence() {
        val source = Source()
        val armed = java.util.concurrent.atomic.AtomicBoolean(false)
        val gateway = object : AccessibilityClient by source {
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {
                val result = source.activeWindow()
                if (armed.compareAndSet(true, false)) {
                    source.rootId = "new-content"
                    source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                }
                return result
            }
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
            val original = consumer.pages.last()
            armed.set(true)
            val next = (runtime.observePage() as AccessibilityReadResult.Success).value
            assertEquals("new-content", next.nodes.viewId)
            assertEquals(source.state.windowRevision, next.windowRevision)
            assertEquals(next.windowRevision, checkNotNull(next.windowRevisionAfterCapture))
            assertEquals(next.windowRevision, checkNotNull(next.windowRevisionAtDeliveryCheck))
            assertEquals(true, next.sampledRevisionsUnchanged)
            assertEquals(original.window, next.window)
            assertFalse(runtime.isPageCurrent(lease, original))
            assertTrue(runtime.isPageCurrent(lease, next))
            assertSame(next, pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
        }
    }

    @Test fun contentChangeAfterNodeReadPreservesDetachedEvidenceWithoutWriteAuthority() {
        val source = Source()
        val countdown = AtomicInteger(0)
        val sampled = java.util.concurrent.atomic.AtomicReference<NodeSnapshot>()
        val gateway = object : AccessibilityClient by source {
            override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                                      onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> {
                val result = source.nodeSnapshot(windowId, includeText, purpose, onWindowSelected)
                if (countdown.get() == 1 && result is AccessibilityReadResult.Success)
                    sampled.set(result.value)
                return result
            }
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {
                val result = source.activeWindow()
                if (countdown.decrementAndGet() == 0)
                    source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                return result
            }
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
            val original = consumer.pages.last()
            countdown.set(2)
            val read = runtime.observePage() as AccessibilityReadResult.Partial<PageSnapshot>
            assertEquals(ReadRejection.STALE, read.reason)
            // NodeSnapshot intentionally uses object identity, not structural equality.
            // Verify the exact newly sampled detached tree survives the later signal.
            assertNotNull(sampled.get())
            assertSame(sampled.get(), read.value.nodes)
            assertNotSame(original.nodes, read.value.nodes)
            assertEquals(original.windowRevision, read.value.windowRevision)
            assertTrue(checkNotNull(read.value.windowRevisionAfterCapture) > read.value.windowRevision)
            assertEquals(source.state.windowRevision, checkNotNull(read.value.windowRevisionAtDeliveryCheck))
            assertFalse(runtime.isPageCurrent(lease, original))
            assertFalse(runtime.isPageCurrent(lease, read.value))
            assertNull(runtime.authorizeChild(lease, read.value.version, object : RuntimeTransaction {
                override val id = "unconfirmed"
            }) { _, _ -> })
            assertTrue(runtime.isCurrent(lease))
        }
    }

    @Test fun contentChangeDuringNodeReadReturnsReadOnlyPartialEvidence() {
        val source = Source()
        val armed = java.util.concurrent.atomic.AtomicBoolean(false)
        val gateway = object : AccessibilityClient by source {
            override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                                      onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> {
                val result = source.nodeSnapshot(windowId, includeText, purpose, onWindowSelected)
                if (!armed.compareAndSet(true, false)) return result
                source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                source.event(revision = source.state.windowRevision)
                return AccessibilityReadResult.Partial((result as AccessibilityReadResult.Success).value, ReadRejection.STALE,
                    queryStage = "POST_READ_CONTENT")
            }
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            runtime.installRuntimeFactSink { facts += it }
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
            val original = consumer.pages.last()
            armed.set(true)
            val result = runtime.observePage() as AccessibilityReadResult.Partial<PageSnapshot>
            assertEquals(ReadRejection.STALE, result.reason)
            assertEquals("POST_READ_CONTENT", result.queryStage)
            val snapshotFact = facts.single { it.kind == RuntimeFactKind.PAGE_SNAPSHOT &&
                it.pageVersion == result.value.version }
            assertEquals(result.queryStage, snapshotFact.queryStage)
            assertEquals("NODE_SNAPSHOT", snapshotFact.pageReadBoundary)
            assertEquals("root-id", result.value.nodes.viewId)
            assertEquals(ReadRejection.STALE, result.value.partialReason)
            assertTrue(checkNotNull(result.value.windowRevisionAfterCapture) > result.value.windowRevision)
            assertEquals(source.state.windowRevision, checkNotNull(result.value.windowRevisionAtDeliveryCheck))
            assertEquals(false, result.value.sampledRevisionsUnchanged)
            assertFalse(runtime.isPageCurrent(lease, result.value))
            assertFalse(runtime.isPageCurrent(lease, original))
            assertTrue(runtime.isCurrent(lease))
        }
    }

    @Test fun refreshKeepsCurrentEvidenceUntilSuccessfulReplacement() {
        val source = Source()
        val armed = java.util.concurrent.atomic.AtomicBoolean(false)
        val entered = CountDownLatch(1)
        val drain = CountDownLatch(1)
        val result = java.util.concurrent.atomic.AtomicReference<AccessibilityReadResult<PageSnapshot>>()
        val gateway = object : AccessibilityClient by source {
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {
                if (armed.compareAndSet(true, false)) {
                    entered.countDown()
                    check(drain.await(5, TimeUnit.SECONDS))
                }
                return source.activeWindow()
            }
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
            val previous = consumer.pages.last()
            armed.set(true)
            val owner = Thread { result.set(runtime.observePage()) }.apply { isDaemon = true; start() }
            try {
                assertTrue(entered.await(3, TimeUnit.SECONDS))
                assertTrue(runtime.isPageCurrent(lease, previous))
                assertSame(previous, consumer.pages.last())
                drain.countDown()
                owner.join(5000)
                assertFalse(owner.isAlive)
                val replacement = (result.get() as AccessibilityReadResult.Success).value
                assertTrue(replacement.version > previous.version)
                assertSame(replacement, consumer.pages.last())
                assertFalse(runtime.isPageCurrent(lease, previous))
                assertTrue(runtime.isPageCurrent(lease, replacement))
            } finally {
                drain.countDown()
                owner.join(5000)
            }
        }
    }

    @Test fun sharedWaitEndsOnStopOrPlatformScopeLossWithoutReleasingCapture() {
        for (stop in listOf(true, false)) {
            val source = Source()
            val armed = java.util.concurrent.atomic.AtomicBoolean(false)
            val entered = CountDownLatch(1)
            val drain = CountDownLatch(1)
            val first = java.util.concurrent.atomic.AtomicReference<AccessibilityReadResult<PageSnapshot>>()
            val second = java.util.concurrent.atomic.AtomicReference<AccessibilityReadResult<PageSnapshot>>()
            val gateway = object : AccessibilityClient by source {
                override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {
                    if (armed.compareAndSet(true, false)) {
                        entered.countDown()
                        check(drain.await(10, TimeUnit.SECONDS))
                    }
                    return source.activeWindow()
                }
            }
            PublicRuntimeImpl(gateway).use { runtime ->
                val consumer = Consumer("reader")
                runtime.register(consumer)
                runtime.start()
                await { consumer.pages.isNotEmpty() }
                val lease = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
                val prior = consumer.pages.last()
                val reads = source.reads.get()
                armed.set(true)
                val owner = Thread { first.set(runtime.observePage()) }.apply { isDaemon = true; start() }
                var joiner: Thread? = null
                try {
                    assertTrue(entered.await(3, TimeUnit.SECONDS))
                    val joining = Thread { second.set(runtime.observePage()) }.apply { isDaemon = true; start() }
                    joiner = joining
                    await { joining.state == Thread.State.TIMED_WAITING || !joining.isAlive }
                    assertTrue(joining.isAlive)
                    if (stop) {
                        runtime.stop()
                    } else {
                        source.state = source.state.copy(interruptCount = source.state.interruptCount + 1)
                        assertFalse(runtime.isCurrent(lease)) // reconcile actual scope
                    }
                    joining.join(2000)
                    assertFalse("Logical wait must end without draining physical capture", joining.isAlive)
                    assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE), second.get())
                    assertTrue(owner.isAlive)
                    assertFalse(runtime.isCurrent(lease))
                    if (stop) runtime.start()
                    val whileDraining = runtime.observePage() as AccessibilityReadResult.Rejected
                    assertEquals(if (stop) ReadRejection.BUSY else ReadRejection.STALE, whileDraining.reason)
                    assertEquals(reads, source.reads.get())
                    drain.countDown()
                    owner.join(3000)
                    assertFalse(owner.isAlive)
                    assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE), first.get())
                    await { consumer.pages.last().version > prior.version }
                    assertNotSame(prior, consumer.pages.last())
                } finally {
                    drain.countDown()
                    owner.join(5000)
                    joiner?.join(5000)
                }
            }
        }
    }

    @Test fun sharedWaitDeadlineIsDistinctFromPlatformDeadline() {
        val source = Source()
        val armed = java.util.concurrent.atomic.AtomicBoolean(false)
        val entered = CountDownLatch(1)
        val drain = CountDownLatch(1)
        val shared = java.util.concurrent.atomic.AtomicReference<AccessibilityReadResult<PageSnapshot>>()
        val gateway = object : AccessibilityClient by source {
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {
                if (armed.compareAndSet(true, false)) {
                    entered.countDown()
                    check(drain.await(12, TimeUnit.SECONDS))
                    return AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME,
                        queryStage = "WAIT_DEADLINE")
                }
                return source.activeWindow()
            }
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
            val previous = consumer.pages.last()
            val reads = source.reads.get()
            val first = java.util.concurrent.atomic.AtomicReference<AccessibilityReadResult<PageSnapshot>>()
            armed.set(true)
            val owner = Thread { first.set(runtime.observePage()) }.apply { isDaemon = true; start() }
            var joiner: Thread? = null
            try {
                assertTrue(entered.await(3, TimeUnit.SECONDS))
                val joining = Thread { shared.set(runtime.observePage()) }.apply { isDaemon = true; start() }
                joiner = joining
                await { joining.state == Thread.State.TIMED_WAITING || !joining.isAlive }
                assertTrue(joining.isAlive)
                joining.join(7000)
                assertFalse(joining.isAlive)
                assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME,
                    queryStage = "PAGE_CAPTURE_WAIT_DEADLINE"), shared.get())
                assertTrue(owner.isAlive)
                assertTrue(runtime.isPageCurrent(lease, previous))
                assertEquals(reads, source.reads.get())
                drain.countDown()
                owner.join(3000)
                assertFalse(owner.isAlive)
                assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME,
                    queryStage = "WAIT_DEADLINE"), first.get())
                assertTrue(runtime.isPageCurrent(lease, previous))
            } finally {
                drain.countDown()
                owner.join(5000)
                joiner?.join(5000)
            }
        }
    }

    @Test fun sharedPartialDeliveryPreservesContentChangesButRejectsRealScopeLoss() {
        for (change in listOf("duringAndAfter", "afterOnly", "scope")) {
            val scopeLost = change == "scope"
            val source = Source()
            val armed = java.util.concurrent.atomic.AtomicBoolean(false)
            val deliveryArmed = java.util.concurrent.atomic.AtomicBoolean(false)
            val installed = java.util.concurrent.atomic.AtomicBoolean(false)
            val captured = java.util.concurrent.atomic.AtomicLong()
            val entered = CountDownLatch(1)
            val drain = CountDownLatch(1)
            val first = java.util.concurrent.atomic.AtomicReference<AccessibilityReadResult<PageSnapshot>>()
            val second = java.util.concurrent.atomic.AtomicReference<AccessibilityReadResult<PageSnapshot>>()
            val gateway = object : AccessibilityClient by source {
                override fun status(): AccessibilityStatus {
                    if (deliveryArmed.get() && Thread.currentThread().stackTrace.any {
                            it.methodName == "validatePartialDeliveryLocked"
                        } && deliveryArmed.compareAndSet(true, false)) {
                        captured.set(source.state.windowRevision)
                        source.state = if (scopeLost)
                            source.state.copy(interruptCount = source.state.interruptCount + 1)
                        else source.state.copy(windowRevision = source.state.windowRevision + 1)
                    }
                    return source.status()
                }

                override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {
                    val result = source.activeWindow()
                    // In this case the preceding page is stale, but the new node
                    // capture itself begins after the earlier content signal.
                    if (change == "afterOnly" && armed.get())
                        source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                    return result
                }

                override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                                          onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> {
                    val result = source.nodeSnapshot(windowId, includeText, purpose, onWindowSelected)
                    if (!armed.compareAndSet(true, false)) return result
                    if (change != "afterOnly")
                        source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                    entered.countDown()
                    check(drain.await(10, TimeUnit.SECONDS))
                    deliveryArmed.set(true)
                    return AccessibilityReadResult.Partial((result as AccessibilityReadResult.Success).value,
                        ReadRejection.BUDGET_NODES)
                }
            }
            PublicRuntimeImpl(gateway).use { runtime ->
                runtime.installRuntimeFactSink { fact ->
                    if (fact.kind == RuntimeFactKind.PAGE_AVAILABLE) installed.set(true)
                }
                val consumer = Consumer("reader")
                runtime.register(consumer)
                runtime.start()
                await { installed.get() }
                val lease = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
                armed.set(true)
                val owner = Thread { first.set(runtime.observePage()) }.apply { isDaemon = true; start() }
                var joiner: Thread? = null
                try {
                    assertTrue(entered.await(3, TimeUnit.SECONDS))
                    val joining = Thread { second.set(runtime.observePage()) }.apply { isDaemon = true; start() }
                    joiner = joining
                    await { joining.state == Thread.State.TIMED_WAITING || !joining.isAlive }
                    assertTrue(joining.isAlive)
                    // The joiner is waiting on the real capture. Change the platform
                    // at the existing final partial-delivery status read.
                    drain.countDown()
                    owner.join(3000)
                    joining.join(3000)
                    assertFalse(owner.isAlive)
                    assertFalse(joining.isAlive)
                    assertFalse(deliveryArmed.get())
                    val capturedRevision = captured.get()
                    assertTrue(capturedRevision > 0)
                    if (scopeLost) {
                        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE), first.get())
                        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE), second.get())
                        assertFalse(runtime.isCurrent(lease))
                    } else {
                        val partial = first.get() as AccessibilityReadResult.Partial<PageSnapshot>
                        assertEquals(ReadRejection.BUDGET_NODES, partial.reason)
                        assertEquals(ReadRejection.BUDGET_NODES, partial.value.partialReason)
                        assertSame(partial, second.get())
                        assertEquals(capturedRevision, checkNotNull(partial.value.windowRevisionAfterCapture))
                        assertEquals(source.state.windowRevision, checkNotNull(partial.value.windowRevisionAtDeliveryCheck))
                        assertTrue(checkNotNull(partial.value.windowRevisionAtDeliveryCheck) > capturedRevision)
                        assertEquals(false, partial.value.sampledRevisionsUnchanged)
                        if (change == "afterOnly") assertEquals(capturedRevision, partial.value.windowRevision)
                        else assertTrue(capturedRevision > partial.value.windowRevision)
                        assertFalse(runtime.isPageCurrent(lease, partial.value))
                        assertNull(runtime.authorizeChild(lease, partial.value.version, object : RuntimeTransaction {
                            override val id = "unconfirmed"
                        }) { _, _ -> })
                        assertTrue(runtime.isCurrent(lease))
                    }
                } finally {
                    drain.countDown()
                    owner.join(5000)
                    joiner?.join(5000)
                }
            }
        }
    }

    @Test fun invalidatedHandoffCandidateDoesNotStartRoundClosureOrDeliverSuccess() {
        for (change in listOf("content", "topology", "scope")) {
            val source = Source()
            val entered = CountDownLatch(1)
            val drain = CountDownLatch(1)
            val reported = AtomicInteger()
            val sampled = java.util.concurrent.atomic.AtomicReference<PageSnapshot>()
            val first = java.util.concurrent.atomic.AtomicReference<AccessibilityReadResult<PageSnapshot>>()
            val second = java.util.concurrent.atomic.AtomicReference<AccessibilityReadResult<PageSnapshot>>()
            PublicRuntimeImpl(source).use { runtime ->
                val pages = CopyOnWriteArrayList<PageSnapshot>()
                val original = object : RuntimeBusiness {
                    override val id = "first"
                    override val automatic = false
                    override fun admissionRejection(page: PageSnapshot): String? =
                        if (page.nodes.viewId == "root-id") null else "OTHER_PAGE"
                    override fun execute(lease: OperationLease): Long? = null
                    override fun onPage(snapshot: PageSnapshot) { pages += snapshot }
                    override fun roundOutcomeOnHandoff(
                        lease: OperationLease,
                        destination: PageSnapshot,
                        isDestinationCurrent: () -> Boolean
                    ): RuntimeRoundOutcome? {
                        reported.incrementAndGet()
                        return RuntimeRoundOutcome.COMPLETE
                    }
                }
                val destination = object : RuntimeBusiness {
                    override val id = "second"
                    override val automatic = false
                    override fun admissionRejection(page: PageSnapshot): String? {
                        if (page.nodes.viewId != "destination") return "OTHER_PAGE"
                        sampled.set(page)
                        entered.countDown()
                        check(drain.await(10, TimeUnit.SECONDS))
                        return null
                    }
                    override fun execute(lease: OperationLease): Long? = null
                }
                runtime.register(original)
                runtime.register(destination)
                runtime.start()
                await { pages.isNotEmpty() }
                val lease = (runtime.requestAdmission(original.id) as Admission.Granted).lease
                source.rootId = "destination"
                val owner = Thread { first.set(runtime.observePage()) }.apply { isDaemon = true; start() }
                var joiner: Thread? = null
                try {
                    assertTrue(entered.await(3, TimeUnit.SECONDS))
                    val joining = Thread { second.set(runtime.observePage()) }.apply { isDaemon = true; start() }
                    joiner = joining
                    await { joining.state == Thread.State.TIMED_WAITING || !joining.isAlive }
                    assertTrue(joining.isAlive)
                    source.rootId = "root-id"
                    source.state = when (change) {
                        "content" -> source.state.copy(windowRevision = source.state.windowRevision + 1)
                        "topology" -> source.state.copy(
                            windowRevision = source.state.windowRevision + 1,
                            windowTopologyRevision = source.state.windowTopologyRevision + 1
                        )
                        else -> source.state.copy(interruptCount = source.state.interruptCount + 1)
                    }
                    drain.countDown()
                    owner.join(3000)
                    joining.join(3000)
                    assertFalse(owner.isAlive)
                    assertFalse(joining.isAlive)
                    assertEquals(0, reported.get())
                    if (change == "content") {
                        val partial = first.get() as AccessibilityReadResult.Partial<PageSnapshot>
                        assertSame(partial, second.get())
                        val candidate = checkNotNull(sampled.get())
                        assertEquals(ReadRejection.STALE, partial.reason)
                        assertEquals(ReadRejection.STALE, partial.value.partialReason)
                        assertSame(candidate.nodes, partial.value.nodes)
                        assertEquals(candidate.version, partial.value.version)
                        assertEquals(candidate.windowRevision, partial.value.windowRevision)
                        assertEquals(candidate.windowRevisionAfterCapture, partial.value.windowRevisionAfterCapture)
                        assertEquals(source.state.windowRevision, partial.value.windowRevisionAtDeliveryCheck)
                        assertFalse(runtime.isPageCurrent(lease, partial.value))
                        assertNull(runtime.authorizeChild(lease, partial.value.version, object : RuntimeTransaction {
                            override val id = "unconfirmed"
                        }) { _, _ -> })
                        assertFalse(pages.any { it.version == candidate.version })
                    } else {
                        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE), first.get())
                        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE), second.get())
                    }
                    assertNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
                    assertEquals(change != "scope", runtime.isCurrent(lease))
                } finally {
                    drain.countDown()
                    owner.join(5000)
                    joiner?.join(5000)
                }
            }
        }
    }

    @Test fun ownerAndJoinerRejectCompletePageInvalidatedDuringNotification() {
        for (change in listOf("content", "topology", "scope")) {
            val source = Source()
            val armed = java.util.concurrent.atomic.AtomicBoolean(false)
            val deliveryArmed = java.util.concurrent.atomic.AtomicBoolean(false)
            val installed = java.util.concurrent.atomic.AtomicBoolean(false)
            val sampled = java.util.concurrent.atomic.AtomicReference<PageSnapshot>()
            val entered = CountDownLatch(1)
            val drain = CountDownLatch(1)
            val first = java.util.concurrent.atomic.AtomicReference<AccessibilityReadResult<PageSnapshot>>()
            val second = java.util.concurrent.atomic.AtomicReference<AccessibilityReadResult<PageSnapshot>>()
            val gateway = object : AccessibilityClient by source {
                override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                                          onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> {
                    val result = source.nodeSnapshot(windowId, includeText, purpose, onWindowSelected)
                    if (armed.compareAndSet(true, false)) {
                        entered.countDown()
                        check(drain.await(10, TimeUnit.SECONDS))
                        deliveryArmed.set(true)
                    }
                    return result
                }

                override fun status(): AccessibilityStatus {
                    if (deliveryArmed.get() && Thread.currentThread().stackTrace.any {
                            it.methodName == "validateCompleteDeliveryLocked"
                        } && deliveryArmed.compareAndSet(true, false)) {
                        source.state = when (change) {
                            "content" -> source.state.copy(windowRevision = source.state.windowRevision + 1)
                            "topology" -> source.state.copy(
                                windowRevision = source.state.windowRevision + 1,
                                windowTopologyRevision = source.state.windowTopologyRevision + 1
                            )
                            else -> source.state.copy(interruptCount = source.state.interruptCount + 1)
                        }
                    }
                    return source.status()
                }
            }
            PublicRuntimeImpl(gateway).use { runtime ->
                runtime.installRuntimeFactSink { fact ->
                    if (fact.kind == RuntimeFactKind.PAGE_AVAILABLE) installed.set(true)
                    if (fact.kind == RuntimeFactKind.PAGE_SNAPSHOT && deliveryArmed.get())
                        fact.pageSnapshot?.let(sampled::set)
                }
                val consumer = Consumer("reader")
                runtime.register(consumer)
                runtime.start()
                await { installed.get() }
                val lease = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
                val before = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
                armed.set(true)
                val owner = Thread { first.set(runtime.observePage()) }.apply { isDaemon = true; start() }
                var joiner: Thread? = null
                try {
                    assertTrue(entered.await(3, TimeUnit.SECONDS))
                    val joining = Thread { second.set(runtime.observePage()) }.apply { isDaemon = true; start() }
                    joiner = joining
                    await { joining.state == Thread.State.TIMED_WAITING || !joining.isAlive }
                    assertTrue(joining.isAlive)
                    drain.countDown()
                    owner.join(3000)
                    joining.join(3000)
                    assertFalse(owner.isAlive)
                    assertFalse(joining.isAlive)
                    assertFalse(deliveryArmed.get())
                    val published = checkNotNull(sampled.get())
                    assertNotSame(before, published)
                    if (change == "content") {
                        val partial = first.get() as AccessibilityReadResult.Partial<PageSnapshot>
                        assertSame(partial, second.get())
                        assertEquals(ReadRejection.STALE, partial.reason)
                        assertEquals(ReadRejection.STALE, partial.value.partialReason)
                        assertSame(published.nodes, partial.value.nodes)
                        assertEquals(published.version, partial.value.version)
                        assertEquals(published.windowRevision, partial.value.windowRevision)
                        assertEquals(published.windowRevision, checkNotNull(partial.value.windowRevisionAfterCapture))
                        assertEquals(published.windowRevisionAfterCapture, partial.value.windowRevisionAfterCapture)
                        assertEquals(source.state.windowRevision, checkNotNull(partial.value.windowRevisionAtDeliveryCheck))
                        assertTrue(checkNotNull(partial.value.windowRevisionAtDeliveryCheck) > partial.value.windowRevision)
                        assertEquals(published.capturedAtMillis, partial.value.capturedAtMillis)
                        assertFalse(runtime.isPageCurrent(lease, partial.value))
                        assertNull(runtime.authorizeChild(lease, partial.value.version, object : RuntimeTransaction {
                            override val id = "unconfirmed"
                        }) { _, _ -> })
                    } else {
                        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE), first.get())
                        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE), second.get())
                    }
                    assertFalse(runtime.isPageCurrent(lease, published))
                    assertEquals(change != "scope", runtime.isCurrent(lease))
                } finally {
                    drain.countDown()
                    owner.join(5000)
                    joiner?.join(5000)
                }
            }
        }
    }

    @Test fun handoffCandidateIsReadOnlyUntilOldLeaseIsRevoked() {
        val source = Source()
        val entered = CountDownLatch(1)
        val drain = CountDownLatch(1)
        val candidate = java.util.concurrent.atomic.AtomicReference<PageSnapshot>()
        val result = java.util.concurrent.atomic.AtomicReference<AccessibilityReadResult<PageSnapshot>>()
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        PublicRuntimeImpl(source).use { runtime ->
            val originalPages = CopyOnWriteArrayList<PageSnapshot>()
            val destinationPages = CopyOnWriteArrayList<PageSnapshot>()
            val original = object : RuntimeBusiness {
                override val id = "first"
                override val automatic = false
                override fun admissionRejection(page: PageSnapshot): String? =
                    if (page.nodes.viewId == "root-id") null else "OTHER_PAGE"
                override fun execute(lease: OperationLease): Long? = null
                override fun onPage(snapshot: PageSnapshot) { originalPages += snapshot }
                override fun roundOutcomeOnHandoff(
                    lease: OperationLease,
                    destination: PageSnapshot,
                    isDestinationCurrent: () -> Boolean
                ): RuntimeRoundOutcome? {
                    candidate.set(destination)
                    if (!isDestinationCurrent()) return null
                    entered.countDown()
                    check(drain.await(10, TimeUnit.SECONDS))
                    return RuntimeRoundOutcome.COMPLETE.takeIf { isDestinationCurrent() }
                }
            }
            val destination = object : RuntimeBusiness {
                override val id = "second"
                override val automatic = false
                override fun admissionRejection(page: PageSnapshot): String? =
                    if (page.nodes.viewId == "destination") null else "OTHER_PAGE"
                override fun execute(lease: OperationLease): Long? = null
                override fun onPage(snapshot: PageSnapshot) { destinationPages += snapshot }
            }
            runtime.installRuntimeFactSink { facts += it }
            runtime.register(original)
            runtime.register(destination)
            runtime.start()
            await { originalPages.isNotEmpty() && destinationPages.isNotEmpty() }
            val lease = (runtime.requestAdmission(original.id) as Admission.Granted).lease
            val previous = originalPages.last()
            source.rootId = "destination"
            val owner = Thread { result.set(runtime.observePage()) }.apply { isDaemon = true; start() }
            try {
                assertTrue(entered.await(3, TimeUnit.SECONDS))
                val next = candidate.get()
                assertTrue(runtime.isCurrent(lease))
                assertNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
                assertFalse(runtime.isPageCurrent(lease, previous))
                assertFalse(runtime.isPageCurrent(lease, next))
                assertNull(runtime.authorizeChild(lease, next.version, object : RuntimeTransaction {
                    override val id = "not-authorized"
                }) { _, _ -> })
                assertTrue(runtime.requestAdmission(destination.id) is Admission.Rejected)
                assertFalse(destinationPages.any { it === next })
                assertTrue(owner.isAlive)
                drain.countDown()
                owner.join(3000)
                assertFalse(owner.isAlive)
                assertSame(next, (result.get() as AccessibilityReadResult.Success).value)
                assertFalse(runtime.isCurrent(lease))
                assertSame(next, destinationPages.last())
                val release = facts.single { it.kind == RuntimeFactKind.OWNERSHIP_RELEASED &&
                    it.reason == "MAIN_PAGE_CHANGED" }
                assertEquals(RuntimeRoundOutcome.COMPLETE, release.roundOutcome)
                assertEquals(next.version, release.pageVersion)
                val newLease = (runtime.requestAdmission(destination.id) as Admission.Granted).lease
                assertSame(next, pageOrNull(runtime.requestPage(newLease, PageDemand.Existing)))
                assertEquals(2, source.reads.get())
            } finally {
                drain.countDown()
                owner.join(5000)
            }
        }
    }

    @Test fun stoppedHandoffDrainsWithoutPublishingLateCandidateIntoNewRun() {
        val source = Source()
        val entered = CountDownLatch(1)
        val drain = CountDownLatch(1)
        val candidate = java.util.concurrent.atomic.AtomicReference<PageSnapshot>()
        val validBefore = java.util.concurrent.atomic.AtomicBoolean(false)
        val validAfter = java.util.concurrent.atomic.AtomicBoolean(true)
        val first = java.util.concurrent.atomic.AtomicReference<AccessibilityReadResult<PageSnapshot>>()
        val second = java.util.concurrent.atomic.AtomicReference<AccessibilityReadResult<PageSnapshot>>()
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        PublicRuntimeImpl(source).use { runtime ->
            val originalPages = CopyOnWriteArrayList<PageSnapshot>()
            val destinationPages = CopyOnWriteArrayList<PageSnapshot>()
            val original = object : RuntimeBusiness {
                override val id = "first"
                override val automatic = false
                override fun admissionRejection(page: PageSnapshot): String? =
                    if (page.nodes.viewId == "root-id") null else "OTHER_PAGE"
                override fun execute(lease: OperationLease): Long? = null
                override fun onPage(snapshot: PageSnapshot) { originalPages += snapshot }
                override fun roundOutcomeOnHandoff(
                    lease: OperationLease,
                    destination: PageSnapshot,
                    isDestinationCurrent: () -> Boolean
                ): RuntimeRoundOutcome? {
                    candidate.set(destination)
                    validBefore.set(isDestinationCurrent())
                    entered.countDown()
                    check(drain.await(10, TimeUnit.SECONDS))
                    validAfter.set(isDestinationCurrent())
                    // A late report of completed durable work cannot restore
                    // the revoked lease or publish its old-generation page.
                    return RuntimeRoundOutcome.COMPLETE
                }
            }
            val destination = object : RuntimeBusiness {
                override val id = "second"
                override val automatic = false
                override fun admissionRejection(page: PageSnapshot): String? =
                    if (page.nodes.viewId == "destination") null else "OTHER_PAGE"
                override fun execute(lease: OperationLease): Long? = null
                override fun onPage(snapshot: PageSnapshot) { destinationPages += snapshot }
            }
            runtime.installRuntimeFactSink { facts += it }
            runtime.register(original)
            runtime.register(destination)
            val initial = runtime.start()
            await { originalPages.isNotEmpty() && destinationPages.isNotEmpty() }
            val lease = (runtime.requestAdmission(original.id) as Admission.Granted).lease
            source.rootId = "destination"
            val owner = Thread { first.set(runtime.observePage()) }.apply { isDaemon = true; start() }
            var joiner: Thread? = null
            try {
                assertTrue(entered.await(3, TimeUnit.SECONDS))
                assertTrue(validBefore.get())
                val oldCandidate = candidate.get()
                assertEquals(initial, oldCandidate.generation)
                assertNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
                assertFalse(runtime.isPageCurrent(lease, oldCandidate))
                val readsWhileClosing = source.reads.get()
                val joining = Thread { second.set(runtime.observePage()) }.apply { isDaemon = true; start() }
                joiner = joining
                await { joining.state == Thread.State.TIMED_WAITING || !joining.isAlive }
                assertTrue(joining.isAlive)

                runtime.stop()
                joining.join(2000)
                assertFalse("Stop must end shared wait even during round closure", joining.isAlive)
                assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE), second.get())
                assertTrue("Original closure still owns the in-flight capture", owner.isAlive)
                assertFalse(runtime.isCurrent(lease))

                val restarted = runtime.start()
                assertNotEquals(initial, restarted)
                assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY), runtime.observePage())
                assertEquals(readsWhileClosing, source.reads.get())
                assertTrue(runtime.requestAdmission(destination.id) is Admission.Rejected)
                assertFalse(destinationPages.any { it === oldCandidate })

                drain.countDown()
                owner.join(3000)
                assertFalse(owner.isAlive)
                assertFalse(validAfter.get())
                assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE), first.get())
                await { destinationPages.lastOrNull()?.generation == restarted }
                val fresh = destinationPages.last()
                assertEquals("destination", fresh.nodes.viewId)
                assertNotSame(oldCandidate, fresh)
                assertFalse(destinationPages.any { it === oldCandidate })
                assertFalse(facts.any { it.kind == RuntimeFactKind.OWNERSHIP_RELEASED &&
                    it.reason == "MAIN_PAGE_CHANGED" && it.roundOutcome == RuntimeRoundOutcome.COMPLETE })
                val nextLease = (runtime.requestAdmission(destination.id) as Admission.Granted).lease
                assertSame(fresh, pageOrNull(runtime.requestPage(nextLease, PageDemand.Existing)))
                assertFalse(runtime.isCurrent(lease))
            } finally {
                drain.countDown()
                owner.join(5000)
                joiner?.join(5000)
            }
        }
    }

    @Test fun joinedRefreshRejectsCaptureInvalidatedByNewRevision() {
        val source = Source()
        val armed = java.util.concurrent.atomic.AtomicBoolean(false)
        val entered = CountDownLatch(1)
        val drain = CountDownLatch(1)
        val first = java.util.concurrent.atomic.AtomicReference<AccessibilityReadResult<PageSnapshot>>()
        val second = java.util.concurrent.atomic.AtomicReference<AccessibilityReadResult<PageSnapshot>>()
        val gateway = object : AccessibilityClient by source {
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {
                if (armed.compareAndSet(true, false)) {
                    entered.countDown()
                    check(drain.await(5, TimeUnit.SECONDS))
                }
                return source.activeWindow()
            }
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
            val previous = consumer.pages.last()
            armed.set(true)
            val owner = Thread { first.set(runtime.observePage()) }.apply { isDaemon = true; start() }
            var joiner: Thread? = null
            try {
                assertTrue(entered.await(3, TimeUnit.SECONDS))
                val joining = Thread { second.set(runtime.observePage()) }.apply { isDaemon = true; start() }
                joiner = joining
                await { joining.state == Thread.State.TIMED_WAITING || !joining.isAlive }
                assertTrue("Second caller must join the in-flight observation", joining.isAlive)
                source.state = source.state.copy(windowRevision = source.state.windowRevision + 1,
                    windowTopologyRevision = source.state.windowTopologyRevision + 1)
                source.event(revision = source.state.windowRevision)
                drain.countDown()
                owner.join(3000)
                joining.join(3000)
                assertFalse(owner.isAlive)
                assertFalse(joining.isAlive)
                assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE), first.get())
                assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE), second.get())
                assertFalse(runtime.isPageCurrent(lease, previous))
            } finally {
                drain.countDown()
                owner.join(5000)
                joiner?.join(5000)
            }
        }
    }

    @Test fun runIntentReadDoesNotQueryPlatformOrGrantAdmission() {
        val source = Source()
        source.state = source.state.copy(bound = false)
        PublicRuntimeImpl(source).use { runtime ->
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            runtime.installRuntimeFactSink { facts += it }
            val beforeWindows = source.activeWindowQueries.get()
            val beforeNodes = source.reads.get()
            val beforeStatus = source.statusReads.get()
            repeat(100) { assertFalse(runtime.isRunning()) }
            assertEquals(beforeWindows, source.activeWindowQueries.get())
            assertEquals(beforeNodes, source.reads.get())
            assertEquals(beforeStatus, source.statusReads.get())
            runtime.start()
            assertTrue(runtime.isRunning())
            source.normalPartial = ReadRejection.BUDGET_NODES
            source.state = source.state.copy(bound = true, connectionGeneration = 2)
            await { facts.any { it.kind == RuntimeFactKind.PAGE_SNAPSHOT && it.outcome == RuntimeFactOutcome.UNKNOWN } }
            assertEquals(Admission.Rejected(Admission.Reason.NO_PAGE), runtime.requestAdmission("none"))
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            source.event(revision = source.state.windowRevision)
            assertTrue(runtime.isRunning())
            source.failure = ReadRejection.NOT_TARGET
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1,
                windowTopologyRevision = source.state.windowTopologyRevision + 1)
            source.event(revision = source.state.windowRevision)
            await { facts.any { it.kind == RuntimeFactKind.PAGE_UNAVAILABLE && it.reason == ReadRejection.NOT_TARGET.name } }
            assertTrue(runtime.isRunning())
            val partials = facts.count { it.kind == RuntimeFactKind.PAGE_SNAPSHOT && it.outcome == RuntimeFactOutcome.UNKNOWN }
            source.failure = null
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1,
                windowTopologyRevision = source.state.windowTopologyRevision + 1)
            source.event(revision = source.state.windowRevision)
            await { facts.count { it.kind == RuntimeFactKind.PAGE_SNAPSHOT && it.outcome == RuntimeFactOutcome.UNKNOWN } > partials }
            runtime.stop()
            assertFalse(runtime.isRunning())
        }
    }

}
