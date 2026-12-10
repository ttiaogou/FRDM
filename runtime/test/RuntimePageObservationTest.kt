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
        override fun captureWindow(expected: WindowSnapshot, expectedStatus: AccessibilityStatus, region: ScreenBounds,
                                   purpose: CapturePurpose, isCurrent: () -> Boolean): AccessibilityReadResult<WindowImage> {
            capturePurposes += purpose
            captureTargets += expected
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
        override fun validateActionWindow(expected: WindowSnapshot, area: ScreenBounds): AccessibilityReadResult<Unit> =
            if (actionWindowAllowed && expected == window && actionAreaAllowed(area)) AccessibilityReadResult.Success(Unit)
            else AccessibilityReadResult.Rejected(ReadRejection.NOT_TARGET)
        override fun nodeSnapshot(windowId: Int, includeText: Boolean): AccessibilityReadResult<NodeSnapshot> {
            reads.incrementAndGet()
            assertEquals(window.windowId, windowId)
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
            val captureThread = Thread.currentThread()
            source.captureCall = { guard ->
                assertSame(captureThread, Thread.currentThread())
                assertTrue(guard())
                AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR,
                    captureStage = CaptureStage.PLATFORM_CALLBACK, screenshotErrorCode = 6)
            }
            runtime.reportPageFact(lease, "TEST_FAULT", faultConfirmed = true)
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
        val stale = source.readFaultScreenshot(context)
        assertEquals(5, source.statusReads.get())
        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE,
            captureStage = CaptureStage.FAULT_SCOPE), stale.screenshot)
        assertEquals(2, source.captureTargets.size)
        assertEquals(0, source.activeWindowQueries.get())
        assertEquals(0, source.reads.get())
    }

    @Test fun faultScreenshotUsesOnlySuppliedWindowAndNeverSearchesOrRetries() {
        val source = Source()
        val target = source.window.copy(windowId = 9, isActive = false, isFocused = false)
        val context = AccessibilityFaultContext(source.state, target, System.nanoTime(), 7)
        val unavailable = AccessibilityReadResult.Rejected(ReadRejection.NO_WINDOW,
            captureStage = CaptureStage.PRE_CAPTURE)
        source.captureCall = { guard ->
            assertTrue(guard())
            unavailable
        }

        // A different active target must not replace the explicitly requested one.
        val failed = source.readFaultScreenshot(context)
        assertEquals(unavailable, failed.screenshot)
        assertEquals(listOf(target), source.captureTargets)
        assertEquals(listOf(CapturePurpose.FAULT_EVIDENCE), source.capturePurposes)

        // Neither a missing target nor a foreign package may trigger window discovery.
        val missing = source.readFaultScreenshot(context.copy(expectedWindow = null))
        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.NO_WINDOW,
            captureStage = CaptureStage.TARGET_WINDOW), missing.screenshot)
        assertNull(missing.window)
        assertNull(missing.pageVersion)
        val foreign = source.readFaultScreenshot(context.copy(expectedWindow = target.copy(packageName = "other.app")))
        assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE,
            captureStage = CaptureStage.TARGET_WINDOW), foreign.screenshot)

        source.failure = ReadRejection.NOT_TARGET
        val second = source.readFaultScreenshot(context)
        assertEquals(unavailable, second.screenshot)
        assertEquals(listOf(target, target), source.captureTargets)
        assertEquals(0, source.activeWindowQueries.get())
        assertEquals(0, source.reads.get())

        source.state = source.state.copy(authorization = AccessibilityAuthorization.NOT_GRANTED)
        assertTrue(source.readFaultScreenshot(context).screenshot is AccessibilityReadResult.Rejected)
        assertEquals(2, source.captureTargets.size)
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
            val partial = runtime.refreshPage() as AccessibilityReadResult.Partial<PageSnapshot>
            assertEquals(ReadRejection.BUDGET_NODES, partial.reason)
            val recorded = facts.single { it.kind == RuntimeFactKind.PAGE_SNAPSHOT && it.pageSnapshot === partial.value }
            assertEquals(RuntimeFactOutcome.UNKNOWN, recorded.outcome)
            assertEquals(ReadRejection.BUDGET_NODES.name, recorded.reason)
            assertFalse(recorded.faultConfirmed)
        }
    }

    @Test fun unknownInvalidationReportsOriginalEvidenceWithoutChangingRecovery() {
        val source = Source()
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        PublicRuntimeImpl(source).use { runtime ->
            val consumer = Consumer("reader")
            runtime.installObservationSink { facts += it }
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission("reader") as Admission.Granted).lease
            val original = (runtime.refreshPage() as AccessibilityReadResult.Success).value
            val observer = source.subscriptions.last()
            source.state = source.state.copy(windowRevision = original.windowRevision + 1)
            val event = NormalizedAccessibilityEvent(4194304, null, -1, 17, 77,
                source.state.connectionGeneration, source.state.configurationGeneration, 0,
                invalidationOnly = true, windowRevision = source.state.windowRevision)
            observer.onEvent(event)
            val unknown = facts.single { it.kind == RuntimeFactKind.UNKNOWN_EVENT }
            assertEquals(event, unknown.unknownEvent)
            assertEquals(RuntimeFactOutcome.UNKNOWN, unknown.outcome)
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

    @Test fun scheduledRefreshCanRejectPostWriteReadWhileQueryIsInFlight() {
        val source = Source()
        val editor = EditorTarget("com.example.target:id/editor", "android.widget.EditText",
            ScreenBounds(10, 10, 40, 30))
        source.editorNode = NodeSnapshot(editor.className, editor.viewId, null, null, editor.bounds,
            true, false, emptyList(), false, editable = true, enabled = true)
        val armed = java.util.concurrent.atomic.AtomicBoolean(false)
        val entered = CountDownLatch(1)
        val drain = CountDownLatch(1)
        val gateway = object : AccessibilityClient by source {
            override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {
                if (armed.compareAndSet(true, false)) {
                    entered.countDown()
                    check(drain.await(5, TimeUnit.SECONDS))
                }
                return source.activeWindow()
            }
        }
        source.editorCall = { operation, guard ->
            guard.execute {
                check(operation is EditorOperation.Replace)
                armed.set(true)
                EditorOutcome.Accepted
            }
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
            val page = consumer.pages.last()
            try {
                assertEquals(EditorOutcome.Accepted,
                    runtime.operateEditor(lease, page, editor, EditorOperation.Replace("", "A")))
                assertTrue("Scheduled refresh did not enter the gateway", entered.await(5, TimeUnit.SECONDS))
                assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY), runtime.refreshPage())
                assertTrue(runtime.isCurrent(lease))
            } finally {
                drain.countDown()
            }
            await { consumer.pages.last().version > page.version }
            assertTrue(runtime.isCurrent(lease))
        }
    }

    @Test fun competingExplicitRefreshReplacesEvidenceEvenAtSameWindowRevision() {
        val source = Source()
        PublicRuntimeImpl(source).use { runtime ->
            val consumer = Consumer("reader")
            runtime.register(consumer)
            runtime.start()
            await { consumer.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(consumer.id) as Admission.Granted).lease
            val first = (runtime.refreshPage() as AccessibilityReadResult.Success).value
            assertTrue(runtime.isPageCurrent(lease, first))
            val second = (runtime.refreshPage() as AccessibilityReadResult.Success).value
            assertEquals(first.windowRevision, second.windowRevision)
            assertTrue(second.version > first.version)
            assertFalse(runtime.isPageCurrent(lease, first))
            assertTrue(runtime.isPageCurrent(lease, second))
        }
    }


    @Test fun automaticInputReadbackSurvivesScheduledRefreshAndEditorResize() {
        val source = Source()
        val editor = EditorTarget("com.example.target:id/editor", "android.widget.EditText",
            ScreenBounds(10, 10, 40, 30))
        val resized = editor.copy(bounds = ScreenBounds(10, 5, 40, 30))
        val original = NodeSnapshot(editor.className, editor.viewId, null, null, editor.bounds,
            true, false, emptyList(), false, editable = true, enabled = true)
        source.editorNode = original
        val armed = java.util.concurrent.atomic.AtomicBoolean(false)
        val started = java.util.concurrent.atomic.AtomicBoolean(false)
        val inputThread = java.util.concurrent.atomic.AtomicReference<Thread>()
        val scheduledRead = CountDownLatch(1)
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
                        source.editorNode = NodeSnapshot(resized.className, resized.viewId, null, null,
                            resized.bounds, true, false, emptyList(), false, editable = true, enabled = true)
                        source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                        armed.set(true)
                        EditorOutcome.Accepted
                    }
                    EditorOperation.Read -> EditorOutcome.Text("A")
                }
            }
        }
        PublicRuntimeImpl(gateway).use { runtime ->
            val pages = CopyOnWriteArrayList<PageSnapshot>()
            val business = object : RuntimeBusiness {
                override val id = "automatic-input"
                override fun admissionRejection(page: PageSnapshot): String? = null
                override fun onPage(snapshot: PageSnapshot) { pages += snapshot }
                override fun execute(lease: OperationLease): Long? {
                    if (!started.compareAndSet(false, true)) return 1000L
                    inputThread.set(Thread.currentThread())
                    try {
                        written.set(runtime.operateEditor(lease, pages.last(), editor,
                            EditorOperation.Replace("", "A")))
                        if (written.get() == EditorOutcome.Accepted) {
                            // Give the scheduled worker a bounded opportunity to contend.
                            scheduledRead.await(2, TimeUnit.SECONDS)
                            val fresh = runtime.refreshPage()
                            refreshed.set(fresh)
                            if (fresh is AccessibilityReadResult.Success) {
                                readback.set(runtime.operateEditor(lease, fresh.value, resized, EditorOperation.Read))
                            }
                        }
                    } finally {
                        armed.set(false)
                        drain.countDown()
                        done.countDown()
                    }
                    return 1000L
                }
            }
            runtime.register(business)
            runtime.register(Consumer("other", eligible = false))
            runtime.start()
            try {
                assertTrue("Input step did not return", done.await(8, TimeUnit.SECONDS))
                assertEquals(EditorOutcome.Accepted, written.get())
                assertTrue("Post-write refresh was " + refreshed.get(),
                    refreshed.get() is AccessibilityReadResult.Success)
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
                assertTrue("First business did not start", entered.await(5, TimeUnit.SECONDS))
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

}
