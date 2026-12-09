package com.freedom.runtime

import com.freedom.accessibility.api.*
import com.freedom.runtime.api.*
import com.freedom.runtime.control.PublicRuntimeImpl
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class RuntimePageObservationTest {
    internal class Source : AccessibilityClient {
        @Volatile var state = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
            AccessibilityTarget("com.example.target"), 1, 1, true, 1)
        @Volatile var rootId = "root-id"
        @Volatile var failure: ReadRejection? = null
        @Volatile var faultNodeFailure: ReadRejection? = null
        @Volatile var businessNodeFailure: ReadRejection? = null
        var faultNodeRead: (() -> Unit)? = null
        @Volatile var actionWindowAllowed = true
        var actionAreaAllowed: (ScreenBounds) -> Boolean = { true }
        @Volatile var editorNode: NodeSnapshot? = null
        var editorCall: ((EditorOperation, EditorDispatchGuard) -> EditorOutcome)? = null
        override fun accessEditor(window: WindowSnapshot, target: EditorTarget, operation: EditorOperation,
                                  guard: EditorDispatchGuard): EditorOutcome =
            editorCall?.invoke(operation, guard) ?: EditorOutcome.Rejected(EditorOutcome.Reason.UNAVAILABLE)
        var captureCall: ((() -> Boolean) -> AccessibilityReadResult<WindowImage>)? = null
        val capturePurposes = CopyOnWriteArrayList<CapturePurpose>()
        override fun captureWindow(expected: WindowSnapshot, expectedStatus: AccessibilityStatus, region: ScreenBounds,
                                   purpose: CapturePurpose, isCurrent: () -> Boolean): AccessibilityReadResult<WindowImage> {
            capturePurposes += purpose
            if (purpose == CapturePurpose.FAULT_EVIDENCE) faultWindows += expected.windowId
            return captureCall?.invoke(isCurrent) ?: AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR)
        }
        val reads = AtomicInteger()
        val subscriptions = CopyOnWriteArrayList<AccessibilityObserver>()
        val closedSubscriptions = AtomicInteger()
        val window = WindowSnapshot(3, "com.example.target", 1, ScreenBounds(0, 0, 100, 100), true, true)
        @Volatile var alternateActiveWindow: WindowSnapshot? = null
        val faultWindows = CopyOnWriteArrayList<Int>()
        override fun status() = state
        override fun subscribe(observer: AccessibilityObserver): AccessibilityReadResult<AutoCloseable> {
            subscriptions += observer
            return AccessibilityReadResult.Success(AutoCloseable { closedSubscriptions.incrementAndGet() })
        }
        override fun eventStats(): AccessibilityReadResult<EventDeliveryStats> = error("not used")
        override fun activeWindow(purpose: CapturePurpose): AccessibilityReadResult<WindowSnapshot> =
            failure?.let { AccessibilityReadResult.Rejected(it) } ?: AccessibilityReadResult.Success(alternateActiveWindow ?: window)
        override fun validateActionWindow(expected: WindowSnapshot, area: ScreenBounds): AccessibilityReadResult<Unit> =
            if (actionWindowAllowed && expected == window && actionAreaAllowed(area)) AccessibilityReadResult.Success(Unit)
            else AccessibilityReadResult.Rejected(ReadRejection.NOT_TARGET)
        override fun targetWindows(purpose: CapturePurpose): AccessibilityReadResult<List<WindowSnapshot>> =
            AccessibilityReadResult.Success(listOf(window))
        override fun nodeSnapshot(windowId: Int, includeText: Boolean, purpose: CapturePurpose): AccessibilityReadResult<NodeSnapshot> {
            if (purpose == CapturePurpose.FAULT_EVIDENCE) {
                faultNodeRead?.invoke()
                faultNodeFailure?.let { return AccessibilityReadResult.Rejected(it) }
            } else {
                businessNodeFailure?.let { return AccessibilityReadResult.Rejected(it) }
            }
            reads.incrementAndGet()
            assertEquals(window.windowId, windowId)
            return AccessibilityReadResult.Success(NodeSnapshot("root", rootId, if (includeText) "label" else null,
                null, window.bounds, true, false, listOfNotNull(editorNode), false))
        }
        fun event(observer: AccessibilityObserver = subscriptions.last(), revision: Long? = null) {
            observer.onEvent(NormalizedAccessibilityEvent(2048, window.packageName, window.windowId,
                1, 1, state.connectionGeneration, state.configurationGeneration, 0, windowRevision = revision))
        }
    }

    private class Consumer(override val id: String, override val needsPageText: Boolean = false,
                           private val eligible: Boolean = true) : RuntimeBusiness {
        val pages = CopyOnWriteArrayList<PageSnapshot>()
        override val automatic = false
        override fun execute(lease: OperationLease): Long? = null
        override fun admissionRejection(page: PageSnapshot): String? =
            if (eligible && page.nodes.viewId == "root-id") null else "BUSINESS_REJECTED"
        override fun onPage(snapshot: PageSnapshot) { pages += snapshot }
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
            runtime.installObservationSink { facts += it }
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission("reader") as Admission.Granted).lease
            val screenshotEntered = CountDownLatch(1)
            val nodeEntered = CountDownLatch(1)
            source.captureCall = { guard ->
                screenshotEntered.countDown()
                assertTrue(nodeEntered.await(2, TimeUnit.SECONDS))
                assertTrue(guard())
                AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR,
                    captureStage = CaptureStage.PLATFORM_CALLBACK, screenshotErrorCode = 6)
            }
            source.faultNodeRead = {
                nodeEntered.countDown()
                assertTrue(screenshotEntered.await(2, TimeUnit.SECONDS))
            }
            runtime.reportPageFault(lease, "TEST_FAULT", consumer.pages.last())
            val worker = Executors.newSingleThreadExecutor()
            val scene = try {
                source.readFaultScene(requireNotNull(facts.last { it.kind == RuntimeFactKind.PAGE_FAULT }.faultContext), worker)
            } finally {
                worker.shutdownNow()
            }
            source.faultNodeRead = null
            assertTrue(scene.nodes is AccessibilityReadResult.Success)
            val failure = scene.screenshot as AccessibilityReadResult.Rejected
            assertEquals(CaptureStage.PLATFORM_CALLBACK, failure.captureStage)
            assertEquals(6, failure.screenshotErrorCode)
            assertEquals(listOf(CapturePurpose.FAULT_EVIDENCE), source.capturePurposes)
            source.faultNodeFailure = ReadRejection.BUDGET_TIME
            source.alternateActiveWindow = source.window.copy(windowId = 99)
            val independent = source.readFaultScene(requireNotNull(facts.last { it.kind == RuntimeFactKind.PAGE_FAULT }.faultContext), java.util.concurrent.Executor { it.run() })
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME), independent.nodes)
            assertEquals(failure, independent.screenshot)
            assertEquals(listOf(CapturePurpose.FAULT_EVIDENCE, CapturePurpose.FAULT_EVIDENCE), source.capturePurposes)
            assertEquals(listOf(source.window.windowId, source.window.windowId), source.faultWindows)
            source.alternateActiveWindow = null
            runtime.capturePage(lease, consumer.pages.last(), source.window.bounds)
            assertEquals(listOf(CapturePurpose.FAULT_EVIDENCE, CapturePurpose.FAULT_EVIDENCE, CapturePurpose.BUSINESS), source.capturePurposes)
        }
    }

    @Test fun failedNodeQueryRetainsVerifiedWindowAndOriginalPhase() {
        val source = Source()
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installObservationSink { facts += it }
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            source.businessNodeFailure = ReadRejection.PLATFORM_ERROR
            source.event()
            await { facts.any { it.kind == RuntimeFactKind.PAGE_UNAVAILABLE &&
                it.queryStage == "NODE_TREE" && it.outcome == RuntimeFactOutcome.FAILURE } }
            val fault = facts.last { it.kind == RuntimeFactKind.PAGE_UNAVAILABLE &&
                it.queryStage == "NODE_TREE" && it.outcome == RuntimeFactOutcome.FAILURE }
            assertEquals(source.window.windowId, fault.windowId)
            assertEquals(source.window, fault.faultContext?.expectedWindow)
            assertEquals(ReadRejection.PLATFORM_ERROR, fault.queryReadReason)
            assertTrue(requireNotNull(fault.queryElapsedMillis) >= 0)
        }
    }

    @Test fun failedReadInvalidatesOldPageAndRecoversFromEvent() {
        val source = Source()
        PublicRuntimeImpl(source).use { runtime ->
            val consumer = Consumer("reader")
            val reasons = CopyOnWriteArrayList<ReadRejection>()
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            runtime.installObservationSink { facts += it }
            runtime.register(consumer)
            runtime.subscribe(object : PageObserver {
                override fun onPage(snapshot: PageSnapshot) = Unit
                override fun onUnavailable(reason: ReadRejection) { reasons += reason }
            })
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val first = consumer.pages.last()
            assertEquals(1, facts.count { it.kind == RuntimeFactKind.PAGE_AVAILABLE })
            source.event()
            await { consumer.pages.last().version > first.version }
            assertEquals(1, facts.count { it.kind == RuntimeFactKind.PAGE_AVAILABLE })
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
            assertTrue(facts.any { it.kind == RuntimeFactKind.PAGE_UNAVAILABLE && it.reason == ReadRejection.NO_WINDOW.name })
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
            val current = (runtime.refreshPage() as AccessibilityReadResult.Success).value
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
}
