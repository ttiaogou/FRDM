package com.freedom.runtime

import com.freedom.runtime.api.*
import com.freedom.accessibility.api.EditorTarget
import com.freedom.accessibility.api.readFaultScreenshot
import com.freedom.accessibility.api.EditorOperation
import com.freedom.accessibility.api.EditorOutcome
import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.ReadRejection
import com.freedom.accessibility.api.CaptureStage
import com.freedom.gesture.api.*
import com.freedom.core.accessibility.gesture.*
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.runtime.control.PublicRuntimeImpl
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class RuntimeAuthorizationTest {
    private open class Transaction(override val id: String) : RuntimeTransaction {
        val pages = CopyOnWriteArrayList<PageSnapshot>()
        val receipts = CopyOnWriteArrayList<RuntimeActionReceipt>()
        val drained = CopyOnWriteArrayList<String>()
        override fun onActionResult(receipt: RuntimeActionReceipt) { receipts += receipt }
        override fun onActionChannelReleased(actionId: String) { drained += actionId }
        override fun onPage(snapshot: PageSnapshot) { pages += snapshot }
        fun version() = pages.last().version
    }

    private class Business(id: String, private val admit: (PageSnapshot) -> Boolean = { true }) :
        Transaction(id), RuntimeBusiness {
        override val automatic = false
        override fun admissionRejection(page: PageSnapshot): String? = if (admit(page)) null else "BUSINESS_REJECTED"
        override fun execute(lease: OperationLease): Long? = null
    }

    private fun await(condition: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000L
        while (!condition() && System.nanoTime() < end) Thread.sleep(10)
        assertTrue("Expected page delivery", condition())
    }

    @Test fun automaticDriverAdmitsOnlyOnMatchingPageResumesChildAndStopsWithRoot() {
        val source = RuntimePageObservationTest.Source()
        val steps = CopyOnWriteArrayList<OperationLease>()
        val child = Transaction("child")
        val eligible = java.util.concurrent.atomic.AtomicBoolean(false)
        PublicRuntimeImpl(source).use { runtime ->
            val business = object : Transaction("automatic"), RuntimeBusiness {
                override val automatic = true
                override fun admissionRejection(page: PageSnapshot): String? = if (eligible.get()) null else "BUSINESS_REJECTED"
                override fun execute(lease: OperationLease): Long? {
                    steps += lease
                    if (steps.size == 1) {
                        val page = (runtime.refreshPage() as AccessibilityReadResult.Success).value
                        checkNotNull(runtime.authorizeChild(lease, page.version, child) { _, _ -> })
                    }
                    return 500L
                }
            }
            assertTrue(runtime.register(business))
            assertTrue(steps.isEmpty())
            runtime.start()
            await { business.pages.isNotEmpty() }
            assertTrue(steps.isEmpty())
            eligible.set(true)
            source.event()
            await { steps.size >= 2 && child.pages.isNotEmpty() }
            val root = steps.first()
            assertTrue(steps.all { it === root })
            assertFalse(runtime.isCurrent(root))
            runtime.stop()
            Thread.sleep(100)
            val count = steps.size
            Thread.sleep(800)
            assertEquals(count, steps.size)
            assertFalse(runtime.isCurrent(root))
            runtime.start()
            await { steps.size > count }
            assertNotSame(root, steps.last())
            assertNotEquals(root.generation, steps.last().generation)
        }
    }

    @Test fun automaticAdmissionWaitingIsNotAFaultAndAuthorizedFaultStillCaptures() {
        val source = RuntimePageObservationTest.Source()
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        val grants = CopyOnWriteArrayList<OperationLease>()
        val ready = java.util.concurrent.atomic.AtomicBoolean(false)
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installObservationSink { facts += it }
            val business = object : Transaction("automatic"), RuntimeBusiness {
                override val automatic = true
                override fun admissionRejection(page: PageSnapshot): String? =
                    if (ready.get()) null else "INBOX_SEARCH_STRUCTURE"
                override fun execute(lease: OperationLease): Long? {
                    grants += lease
                    return null
                }
            }
            runtime.register(business)
            runtime.start()
            await { facts.any { it.kind == RuntimeFactKind.ADMISSION && it.reason == "automatic:INBOX_SEARCH_STRUCTURE" } }
            source.event()
            await { facts.count { it.kind == RuntimeFactKind.ADMISSION && it.reason == "automatic:INBOX_SEARCH_STRUCTURE" } >= 2 }
            val waiting = facts.filter { it.kind == RuntimeFactKind.ADMISSION }
            assertTrue(waiting.all { it.outcome == RuntimeFactOutcome.UNKNOWN && it.faultContext == null &&
                it.taskId == null && it.transactionId == null })
            assertTrue(grants.isEmpty())
            assertTrue(runtime.requestAdmission(business.id) is Admission.Rejected)
            assertTrue(facts.filter { it.kind == RuntimeFactKind.ADMISSION }.all {
                it.outcome == RuntimeFactOutcome.UNKNOWN && it.faultContext == null
            })
            ready.set(true)
            source.event()
            await { grants.isNotEmpty() }
            val lease = grants.first()
            assertTrue(runtime.isCurrent(lease))
            assertTrue(facts.any { it.kind == RuntimeFactKind.ADMISSION && it.outcome == RuntimeFactOutcome.SUCCESS &&
                it.taskId == lease.rootTaskId })
            runtime.reportPageFact(lease, "PAGE_MATCH_UNCONFIRMED", faultConfirmed = false)
            val ordinary = facts.last { it.kind == RuntimeFactKind.PAGE_ISSUE }
            assertFalse(ordinary.faultConfirmed)
            runtime.reportWaitFact(lease, "test-unbounded-ai", RuntimeFactKind.WAIT_STARTED,
                "AI_GENERATION_REQUESTED", waitObject = "AI_GENERATION")
            runtime.reportWaitFact(lease, "test-unbounded-ai", RuntimeFactKind.WAIT_ENDED,
                "REPLY", outcome = RuntimeFactOutcome.SUCCESS)
            val waitStart = facts.single { it.kind == RuntimeFactKind.WAIT_STARTED }
            val waitEnd = facts.single { it.kind == RuntimeFactKind.WAIT_ENDED }
            assertNotNull(waitStart.waitRequestId)
            assertEquals(waitStart.waitRequestId, waitEnd.waitRequestId)
            assertEquals(waitStart.transactionId, waitEnd.transactionId)
            assertEquals(lease.rootTaskId, waitStart.taskId)
            assertNull(waitStart.waitLimitMs)
            assertFalse(waitStart.faultConfirmed)
            assertFalse(waitEnd.faultConfirmed)
            assertEquals(RuntimeFactOutcome.UNKNOWN, ordinary.outcome)
            assertNull(ordinary.faultContext)
            assertTrue(facts.none { it.kind == RuntimeFactKind.PAGE_FAULT })
            runtime.reportPageFact(lease, "TEST_FAULT", faultConfirmed = true)
            val fault = facts.last { it.kind == RuntimeFactKind.PAGE_FAULT }
            assertEquals(RuntimeFactOutcome.FAILURE, fault.outcome)
            assertTrue(fault.faultConfirmed)
            assertEquals(lease.rootTaskId, fault.taskId)
            assertNotNull(fault.transactionId)
            assertEquals(source.window, source.readFaultScreenshot(requireNotNull(fault.faultContext)).window)
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            val later = source.readFaultScreenshot(requireNotNull(fault.faultContext))
            assertNotNull(later.window)
            assertNull(later.pageVersion)
        }
    }

    @Test fun budgetWaitingBeforeAdmissionAndActualFaultEvidenceAfterAdmission() {
        val source = RuntimePageObservationTest.Source()
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        val budgetReasons = listOf(ReadRejection.BUDGET_TIME, ReadRejection.BUDGET_NODES,
            ReadRejection.BUDGET_DEPTH, ReadRejection.BUDGET_FIELD)
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installObservationSink { facts += it }
            val business = Business("root")
            runtime.register(business)
            source.failure = ReadRejection.BUDGET_TIME
            runtime.start()
            for (reason in budgetReasons) {
                source.failure = reason
                await { source.subscriptions.isNotEmpty() }
                source.event()
                await { facts.any { it.kind == RuntimeFactKind.PAGE_UNAVAILABLE &&
                    it.reason == reason.name && it.outcome == RuntimeFactOutcome.UNKNOWN && it.faultContext == null } }
            }
            assertTrue(facts.none { it.kind == RuntimeFactKind.ADMISSION && it.outcome == RuntimeFactOutcome.SUCCESS })
            source.failure = ReadRejection.PLATFORM_ERROR
            source.event()
            await { facts.any { it.kind == RuntimeFactKind.PAGE_UNAVAILABLE &&
                it.reason == "PLATFORM_ERROR" && it.outcome == RuntimeFactOutcome.FAILURE && it.faultConfirmed && it.faultContext != null &&
                it.faultSeries == "PAGE_SUPPLY" && it.faultBoundary == null } }
            source.failure = null
            source.event()
            await { business.pages.isNotEmpty() }
            assertTrue(facts.any { it.kind == RuntimeFactKind.PAGE_AVAILABLE &&
                it.faultSeries == "PAGE_SUPPLY" && it.faultBoundary == "SERIES_RECOVERED" })
            val lease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            for (reason in budgetReasons) {
                source.failure = reason
                source.event()
                await { facts.any { it.kind == RuntimeFactKind.PAGE_UNAVAILABLE &&
                    it.reason == reason.name && it.outcome == RuntimeFactOutcome.UNKNOWN &&
                    it.taskId == lease.rootTaskId && !it.faultConfirmed && it.faultContext == null } }
            }
            assertTrue(runtime.isCurrent(lease))
        }
    }

    @Test fun automaticAdmissionEvaluatesEachBusinessOnlyOnce() {
        val source = RuntimePageObservationTest.Source()
        val checks = java.util.concurrent.atomic.AtomicInteger()
        val calls = java.util.concurrent.atomic.AtomicInteger()
        PublicRuntimeImpl(source).use { runtime ->
            val business = object : Transaction("automatic"), RuntimeBusiness {
                override val automatic = true
                override fun admissionRejection(page: PageSnapshot): String? {
                    checks.incrementAndGet()
                    return null
                }
                override fun execute(lease: OperationLease): Long? {
                    calls.incrementAndGet()
                    return null
                }
            }
            assertTrue(runtime.register(business))
            runtime.start()
            await { calls.get() > 0 }
            assertEquals(1, checks.get())
        }
    }

    @Test fun blockedBusinessDoesNotDelayPlatformRevocationOrPermitOverlappingSteps() {
        val source = RuntimePageObservationTest.Source()
        val entered = java.util.concurrent.CountDownLatch(1)
        val interrupted = java.util.concurrent.CountDownLatch(1)
        val exit = java.util.concurrent.CountDownLatch(1)
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installObservationSink { facts += it }
            val business = object : Transaction("automatic"), RuntimeBusiness {
                override val automatic = true
                override fun admissionRejection(page: PageSnapshot): String? = null
                override fun execute(lease: OperationLease): Long? {
                    if (calls.incrementAndGet() == 1) {
                        entered.countDown()
                        try {
                            exit.await()
                        } catch (_: InterruptedException) {
                            interrupted.countDown()
                            exit.await()
                        }
                    }
                    return null
                }
            }
            runtime.register(business)
            runtime.start()
            try {
                assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
                val invocation = facts.single { it.kind == RuntimeFactKind.EXECUTION_STARTED }
                assertNotNull(invocation.waitRequestId)
                assertNotNull(invocation.transactionId)
                assertNull(invocation.waitLimitMs)
                assertFalse(invocation.faultConfirmed)
                assertTrue(facts.none { it.kind == RuntimeFactKind.EXECUTION_ENDED })
                source.state = source.state.copy(bound = false)
                source.event()
                assertTrue(interrupted.await(5, java.util.concurrent.TimeUnit.SECONDS))
                await { source.closedSubscriptions.get() > 0 }
                runtime.stop()
                source.state = source.state.copy(bound = true)
                runtime.start()
                Thread.sleep(700)
                assertEquals(1, calls.get())
                assertEquals(1, facts.count { it.kind == RuntimeFactKind.EXECUTION_STARTED })
                assertTrue(facts.none { it.kind == RuntimeFactKind.EXECUTION_ENDED })
            } finally {
                exit.countDown()
            }
            await { calls.get() > 1 }
            val first = facts.first { it.kind == RuntimeFactKind.EXECUTION_STARTED }
            val returned = facts.single { it.kind == RuntimeFactKind.EXECUTION_ENDED && it.waitRequestId == first.waitRequestId }
            assertEquals(first.generation, returned.generation)
            assertEquals(first.transactionId, returned.transactionId)
            assertEquals(first.taskId, returned.taskId)
            assertNull(returned.pageVersion)
            assertFalse(returned.faultConfirmed)
            assertNull(returned.roundOutcome)
            val next = facts.last { it.kind == RuntimeFactKind.EXECUTION_STARTED }
            assertNotEquals(first.generation, next.generation)
            assertNotEquals(first.waitRequestId, next.waitRequestId)
        }
    }

    @Test fun interruptedDriverCancelsOnRevocationAndNextBusinessUsesSameWorker() {
        for (stop in listOf(false, true)) {
            val source = RuntimePageObservationTest.Source()
            source.rootId = "first-page"
            val entered = java.util.concurrent.CountDownLatch(1)
            val oldThreads = CopyOnWriteArrayList<Thread>()
            val oldLeases = CopyOnWriteArrayList<OperationLease>()
            val newThreads = CopyOnWriteArrayList<Thread>()
            val newLeases = CopyOnWriteArrayList<OperationLease>()
            val newInterrupted = CopyOnWriteArrayList<Boolean>()
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            PublicRuntimeImpl(source).use { runtime ->
                runtime.installObservationSink { facts += it }
                val first = object : Transaction("first"), RuntimeBusiness {
                    override val automatic = true
                    override fun admissionRejection(page: PageSnapshot): String? =
                        if (page.nodes.viewId == "first-page") null else "BUSINESS_REJECTED"
                    override fun execute(lease: OperationLease): Long? {
                        oldThreads += Thread.currentThread()
                        oldLeases += lease
                        entered.countDown()
                        // Exactly the blocking primitive in the real navigation crash.
                        // Do not catch the interruption in the business.
                        Thread.sleep(30_000)
                        error("Old driver must be interrupted")
                    }
                }
                val second = object : Transaction("second"), RuntimeBusiness {
                    override val automatic = true
                    override fun admissionRejection(page: PageSnapshot): String? =
                        if (page.nodes.viewId == "second-page") null else "BUSINESS_REJECTED"
                    override fun execute(lease: OperationLease): Long? {
                        newThreads += Thread.currentThread()
                        newInterrupted += Thread.currentThread().isInterrupted
                        newLeases += lease
                        return 30_000L
                    }
                }
                assertTrue(runtime.register(first))
                assertTrue(runtime.register(second))
                runtime.start()
                assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
                val old = oldLeases.single()
                val started = facts.single { it.kind == RuntimeFactKind.EXECUTION_STARTED }
                if (stop) {
                    runtime.stop()
                    source.rootId = "second-page"
                    source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                    runtime.start()
                } else {
                    source.rootId = "second-page"
                    source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                    source.event()
                }
                await { newLeases.isNotEmpty() }
                val ended = facts.single {
                    it.kind == RuntimeFactKind.EXECUTION_ENDED && it.waitRequestId == started.waitRequestId
                }
                assertEquals(RuntimeFactOutcome.CANCELLED, ended.outcome)
                assertEquals("DRIVER_INVOCATION_CANCELLED", ended.reason)
                assertEquals(started.taskId, ended.taskId)
                assertEquals(started.transactionId, ended.transactionId)
                assertEquals(started.generation, ended.generation)
                assertFalse(ended.faultConfirmed)
                assertNull(ended.pageVersion)
                assertNull(ended.roundOutcome)
                assertTrue(facts.none { it.kind == RuntimeFactKind.CALLBACK_FAILED })
                assertSame(oldThreads.single(), newThreads.first())
                assertFalse(newInterrupted.first())
                assertFalse(runtime.isCurrent(old))
                assertTrue(runtime.isCurrent(newLeases.first()))
                val next = facts.first {
                    it.kind == RuntimeFactKind.EXECUTION_STARTED && it.taskId != started.taskId
                }
                assertTrue(facts.indexOf(ended) < facts.indexOf(next))
            }
        }
    }

    @Test fun unexpectedDriverInterruptionIsReportedAndCurrentLeaseCanRetry() {
        val source = RuntimePageObservationTest.Source()
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        val threads = CopyOnWriteArrayList<Thread>()
        val leases = CopyOnWriteArrayList<OperationLease>()
        val flags = CopyOnWriteArrayList<Boolean>()
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installObservationSink { facts += it }
            val business = object : Transaction("automatic"), RuntimeBusiness {
                override val automatic = true
                override fun admissionRejection(page: PageSnapshot): String? = null
                override fun execute(lease: OperationLease): Long? {
                    threads += Thread.currentThread()
                    flags += Thread.currentThread().isInterrupted
                    leases += lease
                    if (leases.size == 1) {
                        Thread.currentThread().interrupt()
                        Thread.sleep(1)
                    }
                    return 30_000L
                }
            }
            assertTrue(runtime.register(business))
            runtime.start()
            await { leases.size >= 2 }
            val started = facts.first { it.kind == RuntimeFactKind.EXECUTION_STARTED }
            val ended = facts.single {
                it.kind == RuntimeFactKind.EXECUTION_ENDED && it.waitRequestId == started.waitRequestId
            }
            val failure = facts.single {
                it.kind == RuntimeFactKind.CALLBACK_FAILED && it.reason == "BUSINESS_STEP_INTERRUPTED"
            }
            assertEquals(RuntimeFactOutcome.FAILURE, ended.outcome)
            assertEquals("DRIVER_INVOCATION_INTERRUPTED", ended.reason)
            assertEquals(started.taskId, failure.taskId)
            assertEquals(started.taskId, ended.taskId)
            assertTrue(failure.faultConfirmed)
            assertNull(ended.roundOutcome)
            assertSame(threads[0], threads[1])
            assertFalse(flags[1])
            assertSame(leases[0], leases[1])
            assertTrue(runtime.isCurrent(leases[1]))
        }
    }

    @Test fun conflictingAdmissionsAndChangedEvidenceNeverGrantOwnership() {
        val source = RuntimePageObservationTest.Source()
        PublicRuntimeImpl(source).use { runtime ->
            val first = Business("first")
            val second = Business("second")
            runtime.register(first)
            runtime.register(second)
            runtime.start()
            await { first.pages.isNotEmpty() && second.pages.isNotEmpty() }
            assertEquals(Admission.Rejected(Admission.Reason.CONFLICT), runtime.requestAdmission(first.id))
            assertEquals(Admission.Rejected(Admission.Reason.CONFLICT), runtime.requestAdmission(second.id))
            runtime.unregister(second.id)
            val before = first.version()
            val changing = Business("changing") {
                source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                false
            }
            runtime.register(changing)
            await { first.version() > before && changing.pages.isNotEmpty() }
            assertEquals(Admission.Rejected(Admission.Reason.STALE), runtime.requestAdmission(first.id))
            val latest = first.version()
            assertTrue(runtime.unregister(changing.id))
            // A callback already in flight can publish an older page after unregister.
            // Require evidence captured with a revision created after removing the conflict.
            val freshRevision = source.state.windowRevision + 1
            source.state = source.state.copy(windowRevision = freshRevision)
            source.event(revision = freshRevision)
            await {
                first.pages.lastOrNull()?.let {
                    it.version > latest && it.windowRevision == freshRevision
                } == true
            }
            val admission = runtime.requestAdmission(first.id)
            assertTrue("Expected fresh single-business admission, got $admission", admission is Admission.Granted)
            val root = (admission as Admission.Granted).lease
            assertTrue(runtime.isCurrent(root))
            assertFalse(runtime.isCurrent(root.copy()))
        }
    }

    @Test fun unresolvedCompetingEntranceCannotGrantOrCompleteHandoff() {
        for (withChild in listOf(false, true)) {
            val source = RuntimePageObservationTest.Source()
            source.rootId = "first-page"
            val mode = java.util.concurrent.atomic.AtomicReference("unknown")
            val reports = CopyOnWriteArrayList<OperationLease>()
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            PublicRuntimeImpl(source).use { runtime ->
                runtime.installObservationSink { facts += it }
                val first = object : Transaction("first"), RuntimeBusiness {
                    override val automatic = false
                    override fun admissionRejection(page: PageSnapshot): String? =
                        if (page.nodes.viewId == "first-page") null else "BUSINESS_REJECTED"
                    override fun execute(lease: OperationLease): Long? = null
                    override fun roundOutcomeOnHandoff(
                        lease: OperationLease,
                        destination: PageSnapshot,
                        isDestinationCurrent: () -> Boolean
                    ): RuntimeRoundOutcome? {
                        if (destination.nodes.viewId != "second-page" || !isDestinationCurrent()) return null
                        reports += lease
                        return RuntimeRoundOutcome.COMPLETE
                    }
                }
                val second = Business("second") { it.nodes.viewId == "second-page" }
                val competitor = object : Transaction("competitor"), RuntimeBusiness {
                    override val automatic = false
                    override fun admissionRejection(page: PageSnapshot): String? =
                        when (mode.get()) {
                            "unknown" -> RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN
                            "failure" -> error("entrance evaluation failed")
                            "idle" -> if (page.nodes.viewId == "second-page") "ADMISSION_IDLE" else "BUSINESS_REJECTED"
                            else -> "BUSINESS_REJECTED"
                        }
                    override fun execute(lease: OperationLease): Long? = null
                }
                runtime.register(first)
                runtime.register(second)
                runtime.register(competitor)
                runtime.start()
                await { first.pages.isNotEmpty() && second.pages.isNotEmpty() && competitor.pages.isNotEmpty() }
                assertEquals(Admission.Rejected(Admission.Reason.EVIDENCE_UNKNOWN),
                    runtime.requestAdmission(first.id))
                assertTrue(facts.any { it.kind == RuntimeFactKind.ADMISSION &&
                    it.reason == "EVIDENCE_UNKNOWN" && it.outcome == RuntimeFactOutcome.UNKNOWN &&
                    !it.faultConfirmed && it.taskId == null })
                mode.set("failure")
                assertEquals(Admission.Rejected(Admission.Reason.CALLBACK_FAILED),
                    runtime.requestAdmission(first.id))
                assertTrue(facts.any { it.kind == RuntimeFactKind.CALLBACK_FAILED &&
                    it.reason == "ADMISSION_CALLBACK_FAILED" && it.faultConfirmed })
                mode.set("excluded")
                val root = (runtime.requestAdmission(first.id) as Admission.Granted).lease
                val original = checkNotNull(runtime.currentPage(root))
                val child = if (withChild) checkNotNull(runtime.authorizeChild(root, original.version,
                    Transaction("child")) { _, _ -> }) else null
                val leaf = child ?: root

                mode.set("unknown")
                source.rootId = "second-page"
                for (unresolved in listOf("unknown", "failure", "idle")) {
                    mode.set(unresolved)
                    source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                    val reason = when (unresolved) {
                        "unknown" -> "HANDOFF_ADMISSION_EVIDENCE_UNKNOWN"
                        "failure" -> "HANDOFF_ADMISSION_CALLBACK_FAILED"
                        else -> "HANDOFF_ADMISSION_CONFLICT"
                    }
                    val factCount = facts.size
                    assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE, queryStage = reason),
                        runtime.refreshPage())
                    assertTrue(facts.drop(factCount).any {
                        it.reason == reason && if (unresolved == "failure") {
                            it.kind == RuntimeFactKind.CALLBACK_FAILED && it.faultConfirmed
                        } else {
                            it.kind == RuntimeFactKind.ADMISSION && it.outcome == RuntimeFactOutcome.UNKNOWN &&
                                !it.faultConfirmed && it.taskId == null
                        }
                    })
                    assertTrue(runtime.isCurrent(leaf))
                    assertNull(runtime.currentPage(leaf))
                    assertFalse(runtime.isPageCurrent(leaf, original))
                    assertNull(runtime.authorizeChild(leaf, original.version, Transaction("unconfirmed")) { _, _ -> })
                    if (child != null) {
                        assertFalse(runtime.completeChild(child, original.version, ChildResult(ChildResult.Status.COMPLETED, true)))
                    }
                    assertTrue(runtime.requestAdmission(second.id) is Admission.Rejected)
                    assertTrue(reports.isEmpty())
                    assertFalse(second.pages.any { it.nodes.viewId == "second-page" })
                }

                mode.set("excluded")
                source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                val recovered = (runtime.refreshPage() as AccessibilityReadResult.Success).value
                assertEquals("second-page", recovered.nodes.viewId)
                assertFalse(runtime.isCurrent(leaf))
                assertFalse(runtime.isCurrent(root))
                assertEquals(if (withChild) emptyList<OperationLease>() else listOf(root), reports.toList())
                val destination = (runtime.requestAdmission(second.id) as Admission.Granted).lease
                assertSame(recovered, runtime.currentPage(destination))
            }
        }
    }

    @Test fun scopedTestRunRestrictsAdmissionAndPreservesCompetingPageRevocation() {
        val source = RuntimePageObservationTest.Source()
        source.rootId = "other-page"
        PublicRuntimeImpl(source).use { runtime ->
            val selected = Business("selected") { it.nodes.viewId == "selected-page" }
            val other = Business("other") { it.nodes.viewId == "other-page" }
            val child = Transaction("child")
            assertTrue(runtime.register(selected))
            assertTrue(runtime.register(other))
            assertNull(runtime.startScoped("missing"))
            val generation = checkNotNull(runtime.startScoped(selected.id))
            assertNull(runtime.startScoped(other.id))
            assertEquals(generation, runtime.start())
            await { other.pages.lastOrNull()?.nodes?.viewId == "other-page" }
            assertTrue(runtime.requestAdmission(other.id) is Admission.Rejected)
            assertTrue(runtime.requestAdmission(selected.id) is Admission.Rejected)
            source.rootId = "selected-page"
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            source.event()
            await { selected.pages.lastOrNull()?.nodes?.viewId == "selected-page" }
            val lease = (runtime.requestAdmission(selected.id) as Admission.Granted).lease
            assertTrue(lease.scopedRun)
            val auth = checkNotNull(runtime.authorizeChild(lease, selected.version(), child) { _, _ -> })
            assertTrue(auth.scopedRun)
            assertTrue(runtime.isCurrent(auth))
            source.rootId = "other-page"
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            source.event()
            await { other.pages.lastOrNull()?.nodes?.viewId == "other-page" && !runtime.isCurrent(auth) }
            assertFalse(runtime.isCurrent(lease))
            assertTrue(runtime.requestAdmission(other.id) is Admission.Rejected)
            runtime.stop()
            val normal = runtime.start()
            assertNotEquals(generation, normal)
            await { other.pages.lastOrNull()?.generation == normal }
            val normalLease = (runtime.requestAdmission(other.id) as Admission.Granted).lease
            assertFalse(normalLease.scopedRun)
        }
    }

    @Test fun scopedCompletionStopsOnceAndCannotReturnAcrossNewGeneration() {
        val source = RuntimePageObservationTest.Source()
        val finished = mutableListOf<Pair<RuntimeGeneration, Boolean>>()
        PublicRuntimeImpl(source).use { runtime ->
            val business = Business("selected")
            assertTrue(runtime.register(business))
            val first = checkNotNull(runtime.startScoped(business.id) { generation, complete ->
                assertFalse(runtime.isRunning())
                finished += generation to complete
            })
            await { business.pages.lastOrNull()?.generation == first }
            val lease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            assertTrue(runtime.release(lease, RuntimeRoundOutcome.COMPLETE))
            assertEquals(listOf(first to true), finished)
            assertFalse(runtime.isRunning())
            assertFalse(runtime.isCurrent(lease))
            assertTrue(runtime.canReturnFromScopedRun(first))
            assertFalse(runtime.release(lease, RuntimeRoundOutcome.COMPLETE))
            val second = checkNotNull(runtime.startScoped(business.id) { generation, complete ->
                finished += generation to complete
            })
            assertFalse(runtime.canReturnFromScopedRun(first))
            await { business.pages.lastOrNull()?.generation == second }
            val next = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            assertTrue(runtime.release(next, RuntimeRoundOutcome.DEFERRED))
            assertEquals(listOf(first to true, second to false), finished)
            val third = checkNotNull(runtime.startScoped(business.id) { generation, complete ->
                finished += generation to complete
            })
            runtime.stop()
            assertEquals(listOf(first to true, second to false), finished)
            assertFalse(runtime.isRunning())
            assertNotEquals(second, third)
        }
    }

    @Test fun differentMainPageRevokesRootAndChildButUnknownPageDoesNot() {
        val source = RuntimePageObservationTest.Source()
        source.rootId = "first-page"
        PublicRuntimeImpl(source).use { runtime ->
            val first = Business("first") { it.nodes.viewId == "first-page" }
            val second = Business("second") { it.nodes.viewId == "second-page" }
            val child = Transaction("child")
            runtime.register(first)
            runtime.register(second)
            runtime.start()
            await { first.pages.isNotEmpty() && second.pages.isNotEmpty() }
            val root = (runtime.requestAdmission(first.id) as Admission.Granted).lease
            val auth = checkNotNull(runtime.authorizeChild(root, first.version(), child) { _, _ -> })
            await { child.pages.isNotEmpty() }
            val before = child.version()
            source.rootId = "child-page"
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            source.event()
            await { child.version() > before && child.pages.last().nodes.viewId == "child-page" }
            assertTrue(runtime.isCurrent(auth))
            assertFalse(runtime.isCurrent(root))
            source.rootId = "second-page"
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            source.event()
            await { second.pages.lastOrNull()?.nodes?.viewId == "second-page" }
            assertFalse(runtime.isCurrent(auth))
            assertFalse(runtime.isCurrent(root))
            assertFalse(runtime.completeChild(auth, child.version(), ChildResult(ChildResult.Status.COMPLETED, true)))
            val next = (runtime.requestAdmission(second.id) as Admission.Granted).lease
            assertTrue(runtime.isCurrent(next))
        }
    }

    @Test fun handoffReportsFinishedRoundOnlyForCurrentRootWithoutOutstandingChild() {
        for (withChild in listOf(false, true)) {
            val source = RuntimePageObservationTest.Source()
            source.rootId = "first-page"
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            val reported = CopyOnWriteArrayList<OperationLease>()
            PublicRuntimeImpl(source).use { runtime ->
                runtime.installObservationSink { facts += it }
                val first = object : Transaction("first"), RuntimeBusiness {
                    override val automatic = false
                    override fun admissionRejection(page: PageSnapshot): String? =
                        if (page.nodes.viewId == "first-page") null else "BUSINESS_REJECTED"
                    override fun execute(lease: OperationLease): Long? = null
                    override fun roundOutcomeOnHandoff(
                    lease: OperationLease,
                    destination: PageSnapshot,
                    isDestinationCurrent: () -> Boolean
                ): RuntimeRoundOutcome? {
                        if (destination.nodes.viewId != "second-page") return null
                        reported += lease
                        return RuntimeRoundOutcome.COMPLETE
                    }
                }
                val second = Business("second") { it.nodes.viewId == "second-page" }
                runtime.register(first)
                runtime.register(second)
                runtime.start()
                await { first.pages.isNotEmpty() && second.pages.isNotEmpty() }
                val root = (runtime.requestAdmission(first.id) as Admission.Granted).lease
                if (withChild) {
                    val child = Transaction("child")
                    checkNotNull(runtime.authorizeChild(root, first.version(), child) { _, _ -> })
                    await { child.pages.isNotEmpty() }
                }
                source.rootId = "second-page"
                source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                source.event()
                await { second.pages.lastOrNull()?.nodes?.viewId == "second-page" }
                val release = facts.single { it.kind == RuntimeFactKind.OWNERSHIP_RELEASED && it.reason == "MAIN_PAGE_CHANGED" }
                assertEquals(if (withChild) null else RuntimeRoundOutcome.COMPLETE, release.roundOutcome)
                assertEquals(if (withChild) emptyList<OperationLease>() else listOf(root), reported.toList())
                assertFalse(runtime.isCurrent(root))
                val next = (runtime.requestAdmission(second.id) as Admission.Granted).lease
                assertTrue(runtime.isCurrent(next))
                assertTrue(runtime.isRunning())
            }
        }
    }

    @Test fun handoffAdmissionExceptionReportsFaultWithoutChangingOtherMatches() {
        val source = RuntimePageObservationTest.Source()
        source.rootId = "first-page"
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        val calls = java.util.concurrent.atomic.AtomicInteger()
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installObservationSink { facts += it }
            val first = Business("first") { it.nodes.viewId == "first-page" }
            val failing = object : Transaction("failing"), RuntimeBusiness {
                override val automatic = false
                override fun execute(lease: OperationLease): Long? = null
                override fun admissionRejection(page: PageSnapshot): String? {
                    if (page.nodes.viewId != "second-page") return "BUSINESS_REJECTED"
                    calls.incrementAndGet()
                    error("Unexpected admission callback failure")
                }
            }
            val second = Business("second") { it.nodes.viewId == "second-page" }
            runtime.register(first)
            runtime.register(failing)
            runtime.register(second)
            runtime.start()
            await { first.pages.isNotEmpty() && second.pages.isNotEmpty() }
            val root = (runtime.requestAdmission(first.id) as Admission.Granted).lease
            source.rootId = "unknown-page"
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            assertTrue(runtime.refreshPage() is AccessibilityReadResult.Success)
            assertTrue(runtime.isCurrent(root))
            assertFalse(facts.any { it.kind == RuntimeFactKind.CALLBACK_FAILED })
            source.rootId = "second-page"
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE,
                queryStage = "HANDOFF_ADMISSION_CALLBACK_FAILED"), runtime.refreshPage())
            val fault = facts.single { it.kind == RuntimeFactKind.CALLBACK_FAILED &&
                it.reason == "HANDOFF_ADMISSION_CALLBACK_FAILED" }
            assertEquals(1, calls.get())
            assertTrue(fault.faultConfirmed)
            assertNotNull(fault.faultContext)
            assertNull(fault.taskId)
            assertNull(fault.transactionId)
            assertNull(fault.businessId)
            assertTrue(runtime.isCurrent(root))
            assertNull(runtime.currentPage(root))
            assertTrue(runtime.isRunning())
            assertTrue(facts.none { it.kind == RuntimeFactKind.OWNERSHIP_RELEASED })
            assertFalse(second.pages.any { it.nodes.viewId == "second-page" })
            // Removing the throwing candidate lets the original confirmed handoff grant the destination.
            assertTrue(runtime.unregister(failing.id))
            assertTrue(runtime.refreshPage() is AccessibilityReadResult.Success)
            await { second.pages.lastOrNull()?.nodes?.viewId == "second-page" }
            val deadline = System.nanoTime() + 5_000_000_000L
            var next: Admission
            do {
                next = runtime.requestAdmission(second.id)
                if (next !is Admission.Granted) Thread.sleep(10)
            } while (next !is Admission.Granted && System.nanoTime() < deadline)
            assertTrue(next is Admission.Granted)
            assertFalse(runtime.isCurrent(root))
            assertEquals("MAIN_PAGE_CHANGED", facts.single {
                it.kind == RuntimeFactKind.OWNERSHIP_RELEASED
            }.reason)
        }
    }

    @Test fun handoffRoundExceptionReportsFaultButNullAndDeferredAreNormal() {
        for (throwing in listOf(false, true)) {
            for (normal in if (throwing) listOf(null) else listOf(null, RuntimeRoundOutcome.DEFERRED)) {
                val source = RuntimePageObservationTest.Source()
                source.rootId = "first-page"
                val facts = CopyOnWriteArrayList<RuntimeFact>()
                PublicRuntimeImpl(source).use { runtime ->
                    runtime.installObservationSink { facts += it }
                    val first = object : Transaction("first"), RuntimeBusiness {
                        override val automatic = false
                        override fun execute(lease: OperationLease): Long? = null
                        override fun admissionRejection(page: PageSnapshot): String? =
                            if (page.nodes.viewId == "first-page") null else "BUSINESS_REJECTED"
                        override fun roundOutcomeOnHandoff(
                            lease: OperationLease, destination: PageSnapshot, isDestinationCurrent: () -> Boolean
                        ): RuntimeRoundOutcome? {
                            check(isDestinationCurrent())
                            if (throwing) error("Unexpected round callback failure")
                            return normal
                        }
                    }
                    val second = Business("second") { it.nodes.viewId == "second-page" }
                    runtime.register(first)
                    runtime.register(second)
                    runtime.start()
                    await { first.pages.isNotEmpty() && second.pages.isNotEmpty() }
                    val root = (runtime.requestAdmission(first.id) as Admission.Granted).lease
                    source.rootId = "second-page"
                    source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                    source.event()
                    await { second.pages.lastOrNull()?.nodes?.viewId == "second-page" }
                    val release = facts.single { it.kind == RuntimeFactKind.OWNERSHIP_RELEASED &&
                        it.reason == "MAIN_PAGE_CHANGED" }
                    assertEquals(normal, release.roundOutcome)
                    val failures = facts.filter { it.kind == RuntimeFactKind.CALLBACK_FAILED }
                    assertEquals(if (throwing) 1 else 0, failures.size)
                    if (throwing) {
                        val fault = failures.single()
                        assertEquals("ROUND_OUTCOME_CALLBACK_FAILED", fault.reason)
                        assertTrue(fault.faultConfirmed)
                        assertNotNull(fault.faultContext)
                        assertEquals(root.rootTaskId, fault.taskId)
                        assertEquals(root.businessId, fault.businessId)
                        assertTrue(facts.indexOf(fault) < facts.indexOf(release))
                    }
                    assertFalse(runtime.isCurrent(root))
                    val next = (runtime.requestAdmission(second.id) as Admission.Granted).lease
                    assertTrue(runtime.isCurrent(next))
                }
            }
        }
    }

    @Test fun actionChannelReleaseExceptionIsReportedAfterPhysicalDrainWithoutRetry() {
        val source = RuntimePageObservationTest.Source()
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        val calls = java.util.concurrent.atomic.AtomicInteger()
        var listener: GestureListener? = null
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installObservationSink { facts += it }
            runtime.bindGestureHost(source.state.connectionGeneration, object : GestureApi {
                override fun submit(request: GestureIntentRequest, callback: GestureListener): Boolean {
                    listener = callback
                    return true
                }
                override fun cancel(id: String) = true
                override fun close() = Unit
            })
            val business = object : Transaction("root"), RuntimeBusiness {
                override val automatic = false
                override fun execute(lease: OperationLease): Long? = null
                override fun admissionRejection(page: PageSnapshot): String? = null
                override fun onActionChannelReleased(actionId: String) {
                    calls.incrementAndGet()
                    error("Unexpected release consumer failure")
                }
            }
            runtime.register(business)
            runtime.start()
            await { business.pages.isNotEmpty() }
            val root = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val rect = ScreenRect(10, 10, 30, 30)
            val request = GestureIntentRequest("drain-fault", GestureIntent.Tap(rect, rect, 100),
                GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
            val initial = business.version()
            assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(root, initial, request))
            val callback = checkNotNull(listener)
            callback.onResult(GestureResult(request.id, GestureStatus.UNKNOWN, "test_unknown"))
            assertFalse(runtime.release(root))
            assertEquals(0, calls.get())
            callback.onDrained(request.id)
            callback.onDrained(request.id)
            assertEquals(1, calls.get())
            val fault = facts.single { it.kind == RuntimeFactKind.CALLBACK_FAILED &&
                it.reason == "ACTION_CHANNEL_RELEASE_CONSUMER" }
            val drained = facts.single { it.kind == RuntimeFactKind.ACTION_CHANNEL_RELEASED }
            assertTrue(fault.faultConfirmed)
            assertNotNull(fault.faultContext)
            assertEquals(drained.actionId, fault.actionId)
            assertEquals(drained.transactionId, fault.transactionId)
            assertEquals(root.rootTaskId, fault.taskId)
            assertTrue(facts.indexOf(drained) < facts.indexOf(fault))
            assertEquals(GestureStatus.UNKNOWN, business.receipts.single().result.status)
            assertTrue(runtime.isCurrent(root))
            assertTrue(runtime.release(root))
        }
    }

    @Test fun closingNavigationRetainsOnlyDeclaredContinuationAndCompletesOnFreshDestination() {
        val source = RuntimePageObservationTest.Source()
        source.rootId = "first-page"
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        var listener: GestureListener? = null
        val engine = object : GestureApi {
            override fun submit(request: GestureIntentRequest, callback: GestureListener): Boolean {
                listener = callback
                return true
            }
            override fun cancel(id: String) = false
            override fun close() = Unit
        }
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installObservationSink { facts += it }
            runtime.bindGestureHost(source.state.connectionGeneration, engine)
            val first = Business("first") { it.nodes.viewId == "first-page" }
            val second = Business("second") { it.nodes.viewId == "second-page" }
            val third = Business("third") { it.nodes.viewId == "third-page" }
            runtime.register(first)
            runtime.register(second)
            runtime.register(third)
            runtime.start()
            await { first.pages.isNotEmpty() && second.pages.isNotEmpty() }
            val root = (runtime.requestAdmission(first.id) as Admission.Granted).lease
            val a = ScreenRect(10, 10, 30, 30)
            val z = ScreenRect(40, 40, 60, 60)
            val context = GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0))
            val tap = GestureIntentRequest("closing-first", GestureIntent.Tap(a, a, 90), context)
            val double = GestureIntentRequest("closing-second", GestureIntent.DoubleTap(z, z, 90, 150), context)
            val locate: (PageSnapshot) -> ScreenBounds? = {
                if (it.nodes.viewId == "second-page") ScreenBounds(40, 40, 60, 60) else null
            }
            assertTrue(runtime.submitClosingNavigation(root, first.version(), double, second.id, locate) is ActionResult.Rejected)
            assertEquals(ActionResult.Submitted(tap.id), runtime.submitClosingNavigation(root, first.version(), tap, second.id, locate))
            assertTrue(runtime.gestureGuard(source.state.connectionGeneration).dispatchIfAllowed(tap, a, 0) { true })
            source.rootId = "second-page"
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            source.event()
            listener!!.onResult(GestureResult(tap.id, GestureStatus.COMPLETED))
            await { first.pages.last().nodes.viewId == "second-page" }
            assertTrue(runtime.isCurrent(root))
            assertTrue(runtime.requestAdmission(second.id) is Admission.Rejected)
            assertNull(runtime.authorizeChild(root, first.version(), Transaction("forbidden")) { _, _ -> })
            assertTrue(runtime.submitAction(root, first.version(), double) is ActionResult.Rejected)
            val wrong = double.copy(id = "wrong-control", intent = GestureIntent.DoubleTap(a, a, 90, 150))
            assertTrue(runtime.submitClosingNavigation(root, first.version(), wrong, second.id, locate) is ActionResult.Rejected)
            assertEquals(ActionResult.Submitted(double.id), runtime.submitClosingNavigation(root, first.version(), double, second.id, locate))
            assertTrue(runtime.gestureGuard(source.state.connectionGeneration).dispatchIfAllowed(double, z, 0) { true })
            assertTrue(runtime.gestureGuard(source.state.connectionGeneration).dispatchIfAllowed(double, z, 1) { true })
            listener!!.onResult(GestureResult(double.id, GestureStatus.COMPLETED))
            await { second.pages.last().nodes.viewId == "second-page" && !runtime.isCurrent(root) }
            assertEquals(RuntimeRoundOutcome.COMPLETE, facts.single {
                it.kind == RuntimeFactKind.OWNERSHIP_RELEASED && it.reason == "CLOSING_NAVIGATION_COMPLETE"
            }.roundOutcome)
            assertTrue(runtime.requestAdmission(second.id) is Admission.Granted)
        }
    }

    @Test fun closingNavigationDoesNotHoldUnrelatedPageOrSurviveStop() {
        for (stop in listOf(false, true)) {
            val source = RuntimePageObservationTest.Source()
            source.rootId = "first-page"
            var listener: GestureListener? = null
            val engine = object : GestureApi {
                override fun submit(request: GestureIntentRequest, callback: GestureListener): Boolean {
                    listener = callback
                    return true
                }
                override fun cancel(id: String) = false
                override fun close() = Unit
            }
            PublicRuntimeImpl(source).use { runtime ->
                runtime.bindGestureHost(source.state.connectionGeneration, engine)
                val first = Business("first") { it.nodes.viewId == "first-page" }
                val second = Business("second") { it.nodes.viewId == "second-page" }
                val third = Business("third") { it.nodes.viewId == "third-page" }
                runtime.register(first)
                runtime.register(second)
                runtime.register(third)
                runtime.start()
                await { first.pages.isNotEmpty() }
                val root = (runtime.requestAdmission(first.id) as Admission.Granted).lease
                val rect = ScreenRect(10, 10, 30, 30)
                val request = GestureIntentRequest("closing", GestureIntent.Tap(rect, rect, 90),
                    GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
                assertTrue(runtime.submitClosingNavigation(root, first.version(), request, second.id) {
                    ScreenBounds(10, 10, 30, 30)
                } is ActionResult.Submitted)
                assertTrue(runtime.gestureGuard(source.state.connectionGeneration).dispatchIfAllowed(request, rect, 0) { true })
                if (stop) {
                    runtime.stop()
                    listener!!.onResult(GestureResult(request.id, GestureStatus.COMPLETED))
                } else {
                    source.rootId = "third-page"
                    source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                    source.event()
                    listener!!.onResult(GestureResult(request.id, GestureStatus.COMPLETED))
                    await { third.pages.lastOrNull()?.nodes?.viewId == "third-page" }
                    assertTrue(runtime.requestAdmission(third.id) is Admission.Granted)
                }
                assertFalse(runtime.isCurrent(root))
            }
        }
    }

    @Test fun nestedChildReturnsOnlyToItsDirectParentWithoutReadmission() {
        val source = RuntimePageObservationTest.Source()
        PublicRuntimeImpl(source).use { runtime ->
            val rootBusiness = Business("root")
            val child = Transaction("child")
            val nested = Transaction("nested")
            runtime.register(rootBusiness)
            runtime.start()
            await { rootBusiness.pages.isNotEmpty() }
            val root = (runtime.requestAdmission(rootBusiness.id) as Admission.Granted).lease
            val rootResults = mutableListOf<ChildAuthorization>()
            val childResults = mutableListOf<ChildAuthorization>()
            val first = runtime.authorizeChild(root, rootBusiness.version(), child) { auth, _ ->
                assertFalse(runtime.isCurrent(root))
                rootResults += auth
            }!!
            assertFalse(runtime.isCurrent(root))
            assertTrue(runtime.isCurrent(first))
            assertFalse(runtime.release(root))
            await { child.pages.isNotEmpty() }
            val second = runtime.authorizeChild(first, child.version(), nested) { auth, _ ->
                assertFalse(runtime.isCurrent(first))
                childResults += auth
            }!!
            assertFalse(runtime.isCurrent(first))
            assertTrue(runtime.isCurrent(second))
            assertFalse(runtime.isCurrent(second.copy()))
            await { nested.pages.isNotEmpty() }
            val success = ChildResult(ChildResult.Status.COMPLETED, true)
            assertFalse(runtime.completeChild(first, nested.version(), success))
            val returnedPage = nested.pages.last()
            assertTrue(runtime.completeChild(second, nested.version(), success))
            assertEquals(listOf(second), childResults)
            assertTrue(rootResults.isEmpty())
            assertTrue(runtime.isCurrent(first))
            assertFalse(runtime.isCurrent(second))
            await { child.pages.lastOrNull() === returnedPage }
            assertSame(returnedPage, runtime.currentPage(first))
            assertTrue(runtime.completeChild(first, child.version(), success))
            assertEquals(listOf(first), rootResults)
            assertTrue(runtime.isCurrent(root))
            assertFalse(runtime.isCurrent(first))
            await { rootBusiness.pages.lastOrNull() === returnedPage }
            assertSame(returnedPage, runtime.currentPage(root))
            assertTrue(runtime.release(root))
        }
    }

    @Test fun childResultConsumptionRetainsObservationDemandAndDefersNewDriverUntilParentResumes() {
        val source = RuntimePageObservationTest.Source()
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val childAuth = java.util.concurrent.atomic.AtomicReference<ChildAuthorization>()
        val rootAuth = java.util.concurrent.atomic.AtomicReference<OperationLease>()
        val callbackEntered = java.util.concurrent.CountDownLatch(1)
        val finishCallback = java.util.concurrent.CountDownLatch(1)
        val consumed = java.util.concurrent.atomic.AtomicReference<Boolean>()
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        val child = object : Transaction("returning-child") {
            override val needsPageText = true
        }
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installObservationSink { facts += it }
            val business = object : Transaction("returning-root"), RuntimeBusiness {
                override fun admissionRejection(page: PageSnapshot): String? = null
                override fun execute(lease: OperationLease): Long? {
                    if (calls.incrementAndGet() == 1) {
                        rootAuth.set(lease)
                        val page = checkNotNull(runtime.currentPage(lease))
                        childAuth.set(checkNotNull(runtime.authorizeChild(lease, page.version, child) { _, _ ->
                            callbackEntered.countDown()
                            check(finishCallback.await(5, java.util.concurrent.TimeUnit.SECONDS))
                        }))
                        // The new leaf changes text demand and invalidates the original
                        // sample. As in the production child path, explicitly obtain
                        // the leaf's own fresh page before waiting for its result.
                        val childPage = (runtime.refreshPage() as AccessibilityReadResult.Success).value
                        assertEquals("label", childPage.nodes.text)
                        assertSame(childPage, runtime.currentPage(checkNotNull(childAuth.get())))
                    }
                    return 30_000L
                }
            }
            runtime.register(business)
            runtime.start()
            await { childAuth.get() != null && child.pages.isNotEmpty() &&
                facts.any { it.kind == RuntimeFactKind.EXECUTION_ENDED } }
            val root = checkNotNull(rootAuth.get())
            val authorization = checkNotNull(childAuth.get())
            val returner = Thread {
                consumed.set(runtime.completeChild(authorization, child.version(),
                    ChildResult(ChildResult.Status.COMPLETED, true)))
            }.apply { isDaemon = true; start() }
            try {
                assertTrue(callbackEntered.await(3, java.util.concurrent.TimeUnit.SECONDS))
                assertFalse(runtime.isCurrent(root))
                assertFalse(runtime.isCurrent(authorization))
                // Result delivery suspends write authority, not the still-owned child's
                // declared observation demand. Observation may proceed independently.
                val sample = (runtime.refreshPage() as AccessibilityReadResult.Success).value
                assertEquals("label", sample.nodes.text)
                val reads = source.reads.get()
                source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                source.event(revision = source.state.windowRevision)
                await { source.reads.get() > reads }
                Thread.sleep(250)
                assertEquals(1, calls.get())
                assertEquals(1, facts.count { it.kind == RuntimeFactKind.EXECUTION_STARTED })
            } finally {
                finishCallback.countDown()
                returner.join(5000)
            }
            assertEquals(true, consumed.get())
            assertTrue(runtime.isCurrent(root))
            assertFalse(runtime.isCurrent(authorization))
            await { calls.get() > 1 }
            assertEquals(1, facts.count { it.kind == RuntimeFactKind.ADMISSION &&
                it.outcome == RuntimeFactOutcome.SUCCESS })
        }
    }

    @Test fun onlyCurrentAuthorizationMaySubmitAndPendingActionBlocksHandoff() {
        val source = RuntimePageObservationTest.Source()
        var listener: GestureListener? = null
        val api = object : GestureApi {
            override fun submit(request: GestureIntentRequest, callback: GestureListener): Boolean {
                listener = callback
                return true
            }
            override fun cancel(id: String) = false
            override fun close() = Unit
        }
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installObservationSink { fact ->
                facts += fact
                // The observation consumer cannot abort a valid authority transfer.
                if (fact.kind == RuntimeFactKind.CHILD_AUTHORIZED) error("observation unavailable")
            }
            runtime.bindGestureHost(source.state.connectionGeneration, api)
            val business = Business("root")
            val child = Transaction("child")
            runtime.register(business)
            runtime.start()
            await { business.pages.isNotEmpty() }
            val root = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val authorization = runtime.authorizeChild(root, business.version(), child) { _, _ -> }!!
            await { child.pages.isNotEmpty() }
            val rect = ScreenRect(10, 10, 30, 30)
            val request = GestureIntentRequest("test-action", GestureIntent.Tap(rect, rect, 100),
                GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
            assertEquals(ActionResult.Rejected(ActionResult.Reason.NOT_CURRENT_OWNER),
                runtime.submitAction(root, child.version(), request))
            assertEquals(ActionResult.Rejected(ActionResult.Reason.NOT_CURRENT_OWNER),
                runtime.submitAction(authorization.copy(), child.version(), request))
            assertEquals(ActionResult.Submitted(request.id),
                runtime.submitAction(authorization, child.version(), request))
            val success = ChildResult(ChildResult.Status.COMPLETED, true)
            assertFalse(runtime.completeChild(authorization, child.version(), success))
            val before = child.version()
            assertTrue(runtime.gestureGuard(source.state.connectionGeneration).dispatchIfAllowed(request, rect, 0) { true })
            listener!!.onReceiptWaitStarted("unrelated-action", 9999L)
            listener!!.onReceiptWaitStarted(request.id, 3100L)
            listener!!.onResult(GestureResult(request.id, GestureStatus.COMPLETED,
                generatedStart = 17.5f to 18f, generatedEnd = 19f to 18.25f))
            listener!!.onReceiptWaitStarted(request.id, 9999L)
            listener!!.onDrained(request.id)
            await { child.version() > before && child.receipts.size == 1 }
            assertEquals(GestureStatus.COMPLETED, child.receipts.single().result.status)
            assertSame(authorization, child.receipts.single().authorization)
            assertTrue(business.receipts.isEmpty())
            val returnedPage = child.pages.last()
            assertTrue(runtime.completeChild(authorization, child.version(), success))
            assertTrue(runtime.isCurrent(root))
            await { business.pages.lastOrNull() === returnedPage }
            val nextChild = Transaction("next")
            val next = runtime.authorizeChild(root, business.version(), nextChild) { _, _ -> }!!
            await { nextChild.pages.isNotEmpty() }
            val unknownRequest = request.copy(id = "unknown-action")
            assertEquals(ActionResult.Submitted(unknownRequest.id),
                runtime.submitAction(next, nextChild.version(), unknownRequest))
            val unknownVersion = nextChild.version()
            listener!!.onResult(GestureResult(unknownRequest.id, GestureStatus.UNKNOWN,
                "platform_callback_timeout", faultConfirmed = true))
            await { nextChild.version() > unknownVersion }
            assertFalse(runtime.completeChild(next, nextChild.version(), success))
            assertFalse(runtime.release(root))
            assertFalse(runtime.gestureGuard(source.state.connectionGeneration).dispatchIfAllowed(unknownRequest, rect, 0) { true })
            listener!!.onDrained(unknownRequest.id)
            await { nextChild.drained.contains(unknownRequest.id) }
            assertTrue(runtime.isCurrent(next))
            val granted = facts.first { it.kind == RuntimeFactKind.ADMISSION && it.outcome == RuntimeFactOutcome.SUCCESS }
            val childGrant = facts.first { it.kind == RuntimeFactKind.CHILD_AUTHORIZED }
            val submitted = facts.first { it.kind == RuntimeFactKind.ACTION_REQUESTED }
            val dispatched = facts.single { it.kind == RuntimeFactKind.ACTION_DISPATCHED }
            val receipt = facts.first { it.kind == RuntimeFactKind.ACTION_RESULT }
            assertEquals(submitted.actionId, dispatched.actionId)
            assertEquals(submitted.transactionId, dispatched.transactionId)
            for (fact in listOf(submitted, dispatched, receipt)) {
                assertEquals("TAP", fact.gestureKind)
                assertEquals(ScreenBounds(10, 10, 30, 30), fact.gestureBounds)
                assertEquals(100L, fact.gestureDurationMs)
            }
            assertNull(submitted.gestureStatus)
            assertNull(submitted.generatedGestureStart)
            assertNull(dispatched.generatedGestureEnd)
            assertEquals(GestureStatus.COMPLETED, receipt.gestureStatus)
            assertEquals(17.5f to 18f, receipt.generatedGestureStart)
            assertEquals(19f to 18.25f, receipt.generatedGestureEnd)
            val unknownReceipt = facts.last { it.kind == RuntimeFactKind.ACTION_RESULT }
            assertEquals(GestureStatus.UNKNOWN, unknownReceipt.gestureStatus)
            assertEquals("platform_callback_timeout", unknownReceipt.gestureReason)
            val limit = facts.single { it.kind == RuntimeFactKind.ACTION_RECEIPT_WAIT_STARTED }
            assertEquals(3100L, limit.waitLimitMs)
            assertEquals(submitted.actionId, limit.actionId)
            assertEquals(submitted.transactionId, limit.transactionId)
            assertTrue(facts.indexOf(dispatched) < facts.indexOf(limit))
            assertTrue(facts.indexOf(limit) < facts.indexOf(receipt))
            assertEquals(authorization.diagnosticScope + "/" + submitted.transactionId, authorization.diagnosticWaitScope)
            assertTrue(facts.indexOf(submitted) < facts.indexOf(dispatched))
            assertTrue(facts.indexOf(dispatched) < facts.indexOf(receipt))
            assertNotNull(granted.taskId)
            assertEquals(granted.taskId, childGrant.taskId)
            assertEquals(granted.transactionId, childGrant.parentTransactionId)
            val childConsumed = facts.first { it.kind == RuntimeFactKind.CHILD_RESULT_CONSUMED }
            assertEquals(childGrant.transactionId, childConsumed.transactionId)
            assertEquals(granted.transactionId, childConsumed.parentTransactionId)
            assertEquals(ChildResult.Status.COMPLETED, childConsumed.childResultStatus)
            assertEquals(root.rootTaskId, granted.taskId)
            assertEquals(root.diagnosticScope, authorization.diagnosticScope)
            assertEquals(granted.taskId, submitted.taskId)
            assertEquals(childGrant.transactionId, submitted.transactionId)
            assertEquals(submitted.actionId, receipt.actionId)
            assertEquals(submitted.pageVersion, receipt.pageVersion)
            assertEquals(submitted.generation, receipt.generation)
            assertNotEquals(root.token, granted.taskId)
            assertNotEquals(request.id, submitted.actionId)
            assertTrue(facts.any { it.kind == RuntimeFactKind.ACTION_SUBMISSION && it.outcome == RuntimeFactOutcome.FAILURE })
            assertTrue(facts.any { it.kind == RuntimeFactKind.ACTION_RESULT && it.outcome == RuntimeFactOutcome.UNKNOWN &&
                it.evidenceMissing && it.faultConfirmed && it.reason == "platform_callback_timeout" && it.faultContext != null })
            runtime.stop()
            assertTrue(facts.any { it.kind == RuntimeFactKind.STOPPED && it.generation == root.generation.value })
        }
    }

    @Test fun roundCompletionIsExplicitAndOnlyReportedForCurrentLease() {
        val source = RuntimePageObservationTest.Source()
        PublicRuntimeImpl(source).use { runtime ->
            val facts = java.util.concurrent.CopyOnWriteArrayList<RuntimeFact>()
            runtime.installObservationSink { facts.add(it) }
            val business = Business("root")
            runtime.register(business)
            runtime.start()
            await { business.pages.isNotEmpty() }
            val root = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            assertFalse(runtime.release(root.copy(), RuntimeRoundOutcome.COMPLETE))
            assertTrue(runtime.release(root, RuntimeRoundOutcome.DEFERRED))
            val end = facts.single { it.kind == RuntimeFactKind.OWNERSHIP_RELEASED }
            assertEquals(RuntimeRoundOutcome.DEFERRED, end.roundOutcome)
            assertEquals(business.id, end.businessId)
            val start = facts.single { it.kind == RuntimeFactKind.ADMISSION && it.outcome == RuntimeFactOutcome.SUCCESS }
            assertEquals(start.taskId, end.taskId)
            assertFalse(facts.any { it.roundOutcome == RuntimeRoundOutcome.COMPLETE })
        }
    }

    @Test fun finalDispatchRejectsRevocationAndStaleWindowAndIgnoresLateReceipt() {
        val source = RuntimePageObservationTest.Source()
        var listener: GestureListener? = null
        val api = object : GestureApi {
            override fun submit(request: GestureIntentRequest, callback: GestureListener): Boolean {
                listener = callback
                return true
            }
            override fun cancel(id: String) = true
            override fun close() = Unit
        }
        PublicRuntimeImpl(source).use { runtime ->
            runtime.bindGestureHost(source.state.connectionGeneration, api)
            val business = Business("root")
            runtime.register(business)
            runtime.start()
            await { business.pages.isNotEmpty() }
            val root = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val rect = ScreenRect(10, 10, 30, 30)
            val request = GestureIntentRequest("guarded", GestureIntent.Tap(rect, rect, 100),
                GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
            assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(root, business.version(), request))
            val guard = runtime.gestureGuard(source.state.connectionGeneration)
            assertFalse(guard.dispatchIfAllowed(request.copy(), rect, 0) { error("forged request") })
            source.actionWindowAllowed = false
            assertFalse(guard.dispatchIfAllowed(request, rect, 0) { error("obscured window") })
            source.actionWindowAllowed = true
            // A side obstruction overlaps the authorized target region, not the actual tap.
            source.actionAreaAllowed = { it.right <= 25 }
            assertFalse(guard.dispatchIfAllowed(request, rect, 0) { error("actual path intersects obstruction") })
            assertFalse(guard.dispatchIfAllowed(request, ScreenRect(9, 12, 20, 20), 0) { error("outside authorization") })
            assertFalse(guard.dispatchIfAllowed(request, ScreenRect(20, 20, 20, 21), 0) { error("empty trajectory") })
            assertTrue(guard.dispatchIfAllowed(request, ScreenRect(15, 15, 20, 20), 0) { true })
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            assertFalse(guard.dispatchIfAllowed(request, rect, 0) { error("stale evidence") })
            runtime.stop()
            assertFalse(guard.dispatchIfAllowed(request, rect, 0) { error("revoked authorization") })
            listener!!.onResult(GestureResult(request.id, GestureStatus.CANCELLED))
            listener!!.onDrained(request.id)
            assertTrue(business.receipts.isEmpty())
        }
    }

    @Test fun reservedActionDoesNotWithdrawPageFactButActualDispatchAndWriteChannelRemainProtected() {
        val source = RuntimePageObservationTest.Source()
        val coordinates = GestureCoordinateContext(0, 100, 100, 1f, 0)
        var listener: GestureListener? = null
        val engine = object : GestureApi {
            override fun coordinates() = coordinates
            override fun submit(request: GestureIntentRequest, callback: GestureListener): Boolean {
                listener = callback
                return true
            }
            override fun cancel(id: String) = true
            override fun close() = Unit
        }
        PublicRuntimeImpl(source).use { runtime ->
            runtime.bindGestureHost(source.state.connectionGeneration, engine)
            val business = Business("reserved-page")
            runtime.register(business)
            runtime.start()
            await { business.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val page = business.pages.last()
            val rect = ScreenRect(10, 10, 30, 30)
            val request = GestureIntentRequest("reserved-page-action", GestureIntent.Tap(rect, rect, 100),
                GestureExecutionContext(coordinates))
            assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(lease, page.version, request))
            assertTrue(runtime.isPageCurrent(lease, page))
            assertSame(page, runtime.currentPage(lease))
            assertFalse(runtime.isPageCurrent(lease.copy(), page))
            assertFalse(runtime.isPageCurrent(lease, page.copy()))
            assertNull(runtime.gestureCoordinates(lease, page))
            assertEquals(ActionResult.Rejected(ActionResult.Reason.ACTION_PENDING),
                runtime.submitAction(lease, page.version, request.copy(id = "second")))
            assertNull(runtime.authorizeChild(lease, page.version, Transaction("child")) { _, _ -> })
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE, captureStage = CaptureStage.READ_ADMISSION),
                runtime.capturePage(lease, page, ScreenBounds(10, 10, 30, 30)))
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY), runtime.refreshPage())
            val guard = runtime.gestureGuard(source.state.connectionGeneration)
            assertTrue(guard.dispatchIfAllowed(request, rect, 0) { true })
            assertFalse(runtime.isPageCurrent(lease, page))
            assertNull(runtime.currentPage(lease))
            listener!!.onResult(GestureResult(request.id, GestureStatus.COMPLETED))
            listener!!.onDrained(request.id)
            await { business.version() > page.version }
            assertTrue(runtime.isPageCurrent(lease, business.pages.last()))
        }
    }

    @Test fun timedOutQuerySlotFaultDoesNotChangeGestureOrEditorRejection() {
        val source = RuntimePageObservationTest.Source()
        val scope = source.state.copy(authorization = com.freedom.accessibility.api.AccessibilityAuthorization.UNKNOWN,
            windowRevision = 0, windowTopologyRevision = 0)
        val target = EditorTarget("com.example.target:id/editor", "android.widget.EditText", ScreenBounds(10, 10, 40, 30))
        source.editorNode = NodeSnapshot(target.className, target.viewId, null, null, target.bounds,
            true, false, emptyList(), false, editable = true, enabled = true)
        var blocked = scope.copy(connectionGeneration = scope.connectionGeneration + 1)
        val gateway = object : com.freedom.accessibility.api.AccessibilityClient by source {
            override fun validateActionWindow(expected: com.freedom.accessibility.api.WindowSnapshot,
                area: ScreenBounds): AccessibilityReadResult<Unit> =
                AccessibilityReadResult.Rejected(ReadRejection.BUSY, queryStage = "TIMED_OUT_SLOT_OCCUPIED",
                    queryBlockedScope = blocked)
        }
        source.editorCall = { _, _ -> EditorOutcome.Rejected(EditorOutcome.Reason.BUSY, blocked) }
        PublicRuntimeImpl(gateway).use { runtime ->
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            runtime.installObservationSink { facts += it }
            runtime.bindGestureHost(source.state.connectionGeneration, object : GestureApi {
                override fun submit(request: GestureIntentRequest, callback: GestureListener) = true
                override fun cancel(id: String) = true
                override fun close() = Unit
            })
            val business = Business("root")
            runtime.register(business)
            runtime.start()
            await { business.pages.isNotEmpty() }
            val root = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val page = business.pages.last()
            val op = EditorOperation.Read
            assertEquals(EditorOutcome.Rejected(EditorOutcome.Reason.BUSY),
                runtime.operateEditor(root, page, target, op))
            assertFalse(facts.any { it.faultConfirmed })
            blocked = scope
            assertEquals(EditorOutcome.Rejected(EditorOutcome.Reason.BUSY),
                runtime.operateEditor(root, page, target, op))
            assertEquals(1, facts.count { it.faultConfirmed &&
                it.reason == "EDITOR_QUERY_SLOT_BLOCKED_AFTER_DEADLINE" })
            val rect = ScreenRect(10, 10, 30, 30)
            val request = GestureIntentRequest("blocked-query-guard", GestureIntent.Tap(rect, rect, 100),
                GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
            assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(root, page.version, request))
            val guard = runtime.gestureGuard(source.state.connectionGeneration)
            blocked = scope.copy(configurationGeneration = scope.configurationGeneration + 1)
            assertFalse(guard.dispatchIfAllowed(request, rect, 0) { error("Blocked query must not dispatch") })
            assertEquals(0, facts.count { it.kind == RuntimeFactKind.ACTION_GUARD_DENIED && it.faultConfirmed })
            blocked = scope
            assertFalse(guard.dispatchIfAllowed(request, rect, 0) { error("Blocked query must not dispatch") })
            val fault = facts.single { it.kind == RuntimeFactKind.ACTION_GUARD_DENIED && it.faultConfirmed }
            assertEquals("FIRST_QUERY_SLOT_BLOCKED_AFTER_DEADLINE", fault.reason)
            assertNotNull(fault.actionId)
            assertNotNull(fault.faultContext)
            assertFalse(facts.any { it.kind == RuntimeFactKind.ACTION_DISPATCHED })
            runtime.stop()
            assertFalse(guard.dispatchIfAllowed(request, rect, 0) { error("Revoked request must not dispatch") })
            assertEquals(1, facts.count { it.kind == RuntimeFactKind.ACTION_GUARD_DENIED && it.faultConfirmed })
        }
    }

    @Test fun continuousDispatchDefersPageReadsUntilResult() {
        val source = RuntimePageObservationTest.Source()
        var listener: GestureListener? = null
        PublicRuntimeImpl(source).use { runtime ->
            runtime.bindGestureHost(source.state.connectionGeneration, object : GestureApi {
                override fun submit(request: GestureIntentRequest, callback: GestureListener): Boolean {
                    listener = callback
                    return true
                }
                override fun cancel(id: String) = true
                override fun close() = Unit
            })
            val business = Business("root")
            runtime.register(business)
            runtime.start()
            await { business.pages.isNotEmpty() }
            val root = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val rect = ScreenRect(10, 10, 90, 90)
            val trajectory = ScreenRect(40, 20, 50, 80)
            val request = GestureIntentRequest("continuous",
                GestureIntent.VerticalSwipe(rect, VerticalSwipeDirection.UP, 520),
                GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
            val originalVersion = business.version()
            assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(root, originalVersion, request))
            val guard = runtime.gestureGuard(source.state.connectionGeneration)
            assertFalse(guard.dispatchIfAllowed(request, trajectory, 1) { error("unstarted continuation") })
            assertTrue(guard.dispatchIfAllowed(request, trajectory, 0) { true })
            val reads = source.reads.get()
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            source.event()
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY), runtime.refreshPage())
            repeat(3) { source.event() }
            Thread.sleep(250)
            assertEquals(reads, source.reads.get())
            assertEquals(originalVersion, business.version())
            assertTrue(runtime.isCurrent(root))
            assertFalse(guard.dispatchIfAllowed(request, trajectory, 0) { error("stale first dispatch") })
            assertFalse(guard.dispatchIfAllowed(request.copy(), trajectory, 1) { error("copied reservation") })
            assertTrue(guard.dispatchIfAllowed(request, trajectory, 1) { true })
            listener!!.onResult(GestureResult(request.id, GestureStatus.COMPLETED))
            listener!!.onDrained(request.id)
            await { business.receipts.size == 1 && business.version() > originalVersion }
            assertTrue(source.reads.get() > reads)
            assertEquals(GestureStatus.COMPLETED, business.receipts.single().result.status)
            assertEquals(originalVersion, business.receipts.single().pageVersion)
            assertSame(root, business.receipts.single().authorization)
            assertTrue(runtime.isCurrent(root))
        }
    }

    @Test fun establishedChildGestureSurvivesContentButHandoffWaitsForPhysicalDrain() {
        val source = RuntimePageObservationTest.Source()
        source.rootId = "first-page"
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        val cancelled = CopyOnWriteArrayList<String>()
        var listener: GestureListener? = null
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installObservationSink { fact ->
                facts += fact
                if (fact.kind == RuntimeFactKind.ACTION_GUARD_DENIED) error("observation unavailable")
            }
            runtime.bindGestureHost(source.state.connectionGeneration, object : GestureApi {
                override fun submit(request: GestureIntentRequest, callback: GestureListener): Boolean {
                    listener = callback
                    return true
                }
                override fun cancel(id: String): Boolean {
                    cancelled += id
                    return true
                }
                override fun close() = Unit
            })
            val first = Business("first") { it.nodes.viewId == "first-page" }
            val second = Business("second") { it.nodes.viewId == "second-page" }
            val child = Transaction("child")
            runtime.register(first)
            runtime.register(second)
            runtime.start()
            await { first.pages.isNotEmpty() && second.pages.isNotEmpty() }
            val root = (runtime.requestAdmission(first.id) as Admission.Granted).lease
            val auth = checkNotNull(runtime.authorizeChild(root, first.version(), child) { _, _ ->
                error("revoked child cannot return a completed result")
            })
            await { child.pages.isNotEmpty() }
            source.rootId = "child-page"
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            source.event(revision = source.state.windowRevision)
            await { child.pages.last().nodes.viewId == "child-page" }
            val original = child.version()
            val rect = ScreenRect(10, 10, 90, 90)
            val trajectory = ScreenRect(40, 20, 50, 80)
            val request = GestureIntentRequest("child-continuation-handoff",
                GestureIntent.VerticalSwipe(rect, VerticalSwipeDirection.UP, 520),
                GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
            assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(auth, original, request))
            val guard = runtime.gestureGuard(source.state.connectionGeneration)
            assertTrue(guard.dispatchIfAllowed(request, trajectory, 0) { true })

            // Same-window content invalidates the evidence without starting a competing read.
            val reads = source.reads.get()
            source.rootId = "child-page-updated"
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            source.event(revision = source.state.windowRevision)
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY), runtime.refreshPage())
            assertEquals(reads, source.reads.get())
            assertEquals(original, child.version())
            assertTrue(runtime.isCurrent(auth))
            assertFalse(runtime.isCurrent(root))
            assertTrue(guard.dispatchIfAllowed(request, trajectory, 1) { true })
            assertFalse(runtime.completeChild(auth, child.version(), ChildResult(ChildResult.Status.COMPLETED, true)))

            // Real topology changes still stop subsequent physical movement immediately.
            source.rootId = "second-page"
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1,
                windowTopologyRevision = source.state.windowTopologyRevision + 1)
            source.event(revision = source.state.windowRevision)
            assertFalse(guard.dispatchIfAllowed(request, trajectory, 2) { error("changed topology moved") })
            assertTrue(facts.any {
                it.kind == RuntimeFactKind.ACTION_GUARD_DENIED &&
                    it.reason == "CONTINUATION_2_WINDOW_TOPOLOGY_CHANGED" && !it.faultConfirmed && it.faultContext == null
            })
            assertEquals(reads, source.reads.get())
            // The result stops further dispatch. Positive other-main evidence can
            // now revoke the old leaf, while UNKNOWN still holds the physical slot.
            listener!!.onResult(GestureResult(request.id, GestureStatus.UNKNOWN))
            await { second.pages.lastOrNull()?.nodes?.viewId == "second-page" && cancelled.contains(request.id) }
            assertFalse(runtime.isCurrent(auth))
            assertFalse(runtime.isCurrent(root))
            assertFalse(guard.dispatchIfAllowed(request, trajectory, 2) { error("revoked continuation moved") })
            assertTrue(facts.any {
                it.kind == RuntimeFactKind.ACTION_GUARD_DENIED &&
                    it.reason == "CONTINUATION_2_STALE_AUTHORIZATION"
            })
            assertTrue(runtime.requestAdmission(second.id) is Admission.Rejected)
            listener!!.onDrained(request.id)
            val next = (runtime.requestAdmission(second.id) as Admission.Granted).lease
            assertTrue(runtime.isCurrent(next))
            listener!!.onResult(GestureResult(request.id, GestureStatus.COMPLETED))
            listener!!.onDrained(request.id)
            assertTrue(runtime.isCurrent(next))
            assertTrue(child.receipts.size <= 1)
            assertTrue(child.receipts.all { it.result.status == GestureStatus.UNKNOWN && it.authorization === auth })
            assertTrue(child.drained.isEmpty())
            assertTrue(second.receipts.isEmpty())
        }
    }

    @Test fun continuationRejectsTopologyChangeDuringFinalValidation() {
        val source = RuntimePageObservationTest.Source()
        var listener: GestureListener? = null
        PublicRuntimeImpl(source).use { runtime ->
            runtime.bindGestureHost(source.state.connectionGeneration, object : GestureApi {
                override fun submit(request: GestureIntentRequest, callback: GestureListener): Boolean {
                    listener = callback
                    return true
                }
                override fun cancel(id: String) = true
                override fun close() = Unit
            })
            val business = Business("root")
            runtime.register(business)
            runtime.start()
            await { business.pages.isNotEmpty() }
            val root = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val rect = ScreenRect(10, 10, 90, 90)
            val trajectory = ScreenRect(40, 20, 50, 80)
            val request = GestureIntentRequest("topology",
                GestureIntent.VerticalSwipe(rect, VerticalSwipeDirection.UP, 520),
                GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
            assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(root, business.version(), request))
            val guard = runtime.gestureGuard(source.state.connectionGeneration)
            assertTrue(guard.dispatchIfAllowed(request, trajectory, 0) { true })
            source.actionAreaAllowed = {
                source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                true
            }
            assertTrue(guard.dispatchIfAllowed(request, trajectory, 1) { true })
            source.actionAreaAllowed = {
                source.state = source.state.copy(
                    windowRevision = source.state.windowRevision + 1,
                    windowTopologyRevision = source.state.windowTopologyRevision + 1
                )
                true
            }
            assertFalse(guard.dispatchIfAllowed(request, trajectory, 2) { error("topology changed at final dispatch") })
            runtime.stop()
            assertFalse(guard.dispatchIfAllowed(request, trajectory, 2) { error("revoked continuation") })
            listener!!.onResult(GestureResult(request.id, GestureStatus.CANCELLED))
            listener!!.onDrained(request.id)
            assertTrue(business.receipts.isEmpty())
        }
    }

    @Test fun undispatchedAutomaticActionsUseBoundedRetryDespiteWindowEvents() {
        val source = RuntimePageObservationTest.Source()
        source.actionWindowAllowed = false
        val submissions = CopyOnWriteArrayList<Long>()
        val rect = ScreenRect(10, 10, 90, 90)
        val trajectory = ScreenRect(40, 20, 50, 80)
        PublicRuntimeImpl(source).use { runtime ->
            runtime.bindGestureHost(source.state.connectionGeneration, object : GestureApi {
                override fun submit(request: GestureIntentRequest, listener: GestureListener): Boolean {
                    submissions += System.nanoTime()
                    val dispatched = runtime.gestureGuard(source.state.connectionGeneration)
                        .dispatchIfAllowed(request, trajectory, 0) { true }
                    listener.onResult(GestureResult(request.id,
                        if (dispatched) GestureStatus.COMPLETED else GestureStatus.NOT_DISPATCHED))
                    listener.onDrained(request.id)
                    return true
                }
                override fun cancel(id: String) = true
                override fun close() = Unit
            })
            val business = object : Transaction("retry"), RuntimeBusiness {
                override val automatic = true
                override fun admissionRejection(page: PageSnapshot): String? = null
                override fun execute(lease: OperationLease): Long? {
                    if (receipts.any { it.result.status == GestureStatus.COMPLETED }) return null
                    val page = (runtime.refreshPage() as? AccessibilityReadResult.Success)?.value ?: return null
                    runtime.submitAction(lease, page.version, GestureIntentRequest(
                        java.util.UUID.randomUUID().toString(),
                        GestureIntent.VerticalSwipe(rect, VerticalSwipeDirection.UP, 520),
                        GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0))
                    ))
                    return 0L
                }
            }
            runtime.register(business)
            runtime.start()
            await { business.receipts.size >= 1 }
            repeat(6) { source.event() }
            await { business.receipts.size >= 2 }
            assertEquals(GestureStatus.NOT_DISPATCHED, business.receipts[1].result.status)
            source.actionWindowAllowed = true
            repeat(6) { source.event() }
            await { business.receipts.any { it.result.status == GestureStatus.COMPLETED } }
            assertEquals(3, submissions.size)
            assertTrue(submissions[1] - submissions[0] >= 500_000_000L)
            assertTrue(submissions[2] - submissions[1] >= 1_000_000_000L)
            assertTrue("Blocked retry must not spin on tree reads", source.reads.get() < 35)
        }
    }

    @Test fun sameLeafMayChooseDifferentActionDuringUndispatchedBackoff() {
        val source = RuntimePageObservationTest.Source()
        val first = GestureIntent.VerticalSwipe(ScreenRect(10, 10, 90, 90), VerticalSwipeDirection.UP, 520)
        val other = GestureIntent.VerticalSwipe(ScreenRect(10, 10, 90, 90), VerticalSwipeDirection.DOWN, 520)
        val submitted = CopyOnWriteArrayList<GestureIntent>()
        val times = CopyOnWriteArrayList<Long>()
        PublicRuntimeImpl(source).use { runtime ->
            runtime.bindGestureHost(source.state.connectionGeneration, object : GestureApi {
                override fun submit(request: GestureIntentRequest, listener: GestureListener): Boolean {
                    submitted += request.intent
                    times += System.nanoTime()
                    source.actionWindowAllowed = request.intent == other
                    val dispatched = runtime.gestureGuard(source.state.connectionGeneration)
                        .dispatchIfAllowed(request, ScreenRect(40, 20, 50, 80), 0) { true }
                    listener.onResult(GestureResult(request.id,
                        if (dispatched) GestureStatus.COMPLETED else GestureStatus.NOT_DISPATCHED))
                    listener.onDrained(request.id)
                    return true
                }
                override fun cancel(id: String) = true
                override fun close() = Unit
            })
            val business = object : Transaction("local-retry"), RuntimeBusiness {
                override val automatic = true
                override fun admissionRejection(page: PageSnapshot): String? = null
                override fun execute(lease: OperationLease): Long? {
                    if (receipts.any { it.result.status == GestureStatus.COMPLETED }) return null
                    val page = (runtime.refreshPage() as? AccessibilityReadResult.Success)?.value ?: return null
                    fun request(intent: GestureIntent) = GestureIntentRequest(
                        java.util.UUID.randomUUID().toString(), intent,
                        GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0))
                    )
                    val result = runtime.submitAction(lease, page.version, request(first))
                    if (receipts.size >= 2 && result == ActionResult.Rejected(ActionResult.Reason.NOT_AVAILABLE)) {
                        runtime.submitAction(lease, page.version, request(other))
                    }
                    return 0L
                }
            }
            runtime.register(business)
            runtime.start()
            await { business.receipts.any { it.result.status == GestureStatus.COMPLETED } }
            assertEquals(listOf(first, first, other), submitted)
            assertTrue(times[1] - times[0] >= 500_000_000L)
            assertTrue("Different intent must run before the same-intent 1s retry expires",
                times[2] - times[1] < 1_000_000_000L)
        }
    }

    @Test fun stoppedOrRevokedChildrenCannotReturnOrReacquire() {
        val source = RuntimePageObservationTest.Source()
        PublicRuntimeImpl(source).use { runtime ->
            val business = Business("root")
            val child = Transaction("child")
            runtime.register(business)
            runtime.start()
            await { business.pages.isNotEmpty() }
            val root = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val authorization = runtime.authorizeChild(root, business.version(), child) { _, _ ->
                error("revoked child must not report success")
            }!!
            await { child.pages.isNotEmpty() }
            val oldVersion = child.version()
            source.state = source.state.copy(bound = false, initialized = false, connectionGeneration = 2)
            assertFalse(runtime.isCurrent(authorization))
            assertFalse(runtime.completeChild(authorization, oldVersion, ChildResult(ChildResult.Status.COMPLETED, true)))
            assertNull(runtime.authorizeChild(root, oldVersion, Transaction("other")) { _, _ -> })
            runtime.stop()
            assertFalse(runtime.isCurrent(root))
            assertFalse(runtime.release(root))
        }
    }

    @Test fun editorUsesCurrentOwnerAndExactPageAndRechecksAtFinalDispatch() {
        val source = RuntimePageObservationTest.Source()
        val target = EditorTarget("com.example.target:id/editor", "android.widget.EditText", ScreenBounds(10, 10, 40, 30))
        source.editorNode = NodeSnapshot(target.className, target.viewId, null, null, target.bounds,
            true, false, emptyList(), false, editable = true, enabled = true)
        var writes = 0
        var revoke: (() -> Unit)? = null
        source.editorCall = { operation, guard ->
            revoke?.invoke()
            guard.execute {
                if (operation is EditorOperation.Replace) { writes++; EditorOutcome.Accepted }
                else EditorOutcome.Text("")
            }
        }
        PublicRuntimeImpl(source).use { runtime ->
            val business = Business("editor-business")
            runtime.register(business); runtime.start()
            await { business.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val page = business.pages.last()
            val op = EditorOperation.Replace("", "你好")
            assertTrue(runtime.operateEditor(lease.copy(), page, target, op) is EditorOutcome.Rejected)
            assertTrue(runtime.operateEditor(lease, page.copy(), target, op) is EditorOutcome.Rejected)
            assertTrue(runtime.operateEditor(lease, page, target.copy(viewId = "wrong"), op) is EditorOutcome.Rejected)
            assertEquals(0, writes)
            assertTrue(runtime.operateEditor(lease, page, target, EditorOperation.Read) is EditorOutcome.Text)
            // A reserved gesture owns the existing action channel; editor dispatch cannot bypass it.
            val api = object : GestureApi {
                override fun submit(request: GestureIntentRequest, callback: GestureListener) = true
                override fun cancel(id: String) = false
                override fun close() = Unit
            }
            val host = runtime.bindGestureHost(source.state.connectionGeneration, api)
            val rect = ScreenRect(10, 10, 30, 30)
            val request = GestureIntentRequest("editor-mutual-exclusion", GestureIntent.Tap(rect, rect, 100),
                GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
            assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(lease, page.version, request))
            assertEquals(EditorOutcome.Rejected(EditorOutcome.Reason.BUSY),
                runtime.operateEditor(lease, page, target, op))
            assertEquals(0, writes)
            // Keep the existing unresolved-action protection: do not pretend cancellation drained it.
            host.close()
        }
        val next = RuntimePageObservationTest.Source()
        next.editorNode = source.editorNode
        next.editorCall = source.editorCall
        PublicRuntimeImpl(next).use { runtime ->
            val business = Business("editor-business")
            runtime.register(business); runtime.start()
            await { business.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val page = business.pages.last()
            val op = EditorOperation.Replace("", "你好")
            assertEquals(EditorOutcome.Accepted, runtime.operateEditor(lease, page, target, op))
            assertEquals(1, writes)
            assertTrue(runtime.operateEditor(lease, page, target, op) is EditorOutcome.Rejected)
            await { business.version() > page.version }
            val fresh = business.pages.last()
            revoke = { runtime.stop() }
            assertTrue(runtime.operateEditor(lease, fresh, target, op) is EditorOutcome.Rejected)
            assertEquals(1, writes)
        }
    }

    @Test fun screenshotRequiresAuthenticCurrentPageAndRevocationInvalidatesCapture() {
        val source = RuntimePageObservationTest.Source()
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        var called = 0
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installObservationSink { facts += it }
            val business = Business("capture")
            runtime.register(business); runtime.start()
            await { business.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val page = business.pages.last()
            val region = ScreenBounds(10, 10, 40, 40)
            source.captureCall = { guard ->
                called++
                assertTrue(guard())
                runtime.stop()
                assertFalse(guard())
                AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR,
                    captureStage = CaptureStage.PLATFORM_CALLBACK, screenshotErrorCode = 6)
            }
            val denied = AccessibilityReadResult.Rejected(ReadRejection.STALE, captureStage = CaptureStage.READ_ADMISSION)
            assertEquals(denied, runtime.capturePage(lease.copy(), page, region))
            assertEquals(denied, runtime.capturePage(lease, page.copy(), region))
            assertEquals(0, called)
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR,
                captureStage = CaptureStage.PLATFORM_CALLBACK, screenshotErrorCode = 6),
                runtime.capturePage(lease, page, region))
            assertEquals(1, called)
            assertFalse(runtime.isPageCurrent(lease, page))
            val captureFacts = facts.filter { it.reason?.startsWith("BUSINESS_CAPTURE_") == true }
            assertEquals(2, captureFacts.size) // A copied lease emits no authoritative fact.
            assertNull(captureFacts.first().pageVersion)
            val rejected = captureFacts.last()
            assertEquals("BUSINESS_CAPTURE_PLATFORM_CALLBACK_PLATFORM_ERROR_CODE_6", rejected.reason)
            assertEquals(page.version, rejected.pageVersion)
            assertEquals(lease.rootTaskId, rejected.taskId)
            assertEquals(RuntimeFactKind.PAGE_ISSUE, rejected.kind)
            assertFalse(rejected.faultConfirmed)
            assertNull(rejected.faultContext)
        }
    }

    @Test fun explicitFaultSceneCapturesChangedRevisionWithoutClaimingOriginalPage() {
        val source = RuntimePageObservationTest.Source()
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installObservationSink { facts += it }
            val business = Business("fault-scene")
            runtime.register(business)
            runtime.start()
            await { business.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            assertTrue(facts.filter { it.kind in setOf(RuntimeFactKind.STARTED, RuntimeFactKind.PAGE_AVAILABLE, RuntimeFactKind.ADMISSION) }
                .all { it.faultContext == null })
            runtime.reportPageFact(lease.copy(), "PAGE_MATCH_UNCONFIRMED", faultConfirmed = true)
            assertTrue(facts.none { it.kind == RuntimeFactKind.PAGE_FAULT })
            var called = 0
            source.captureCall = { guard ->
                called++
                assertTrue(guard())
                AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR)
            }
            // Declaring a fault does not synchronously capture or acquire business approval.
            assertEquals(0, called)
            runtime.reportPageFact(lease, "PAGE_MATCH_UNCONFIRMED", faultConfirmed = true)
            val fact = facts.last { it.kind == RuntimeFactKind.PAGE_FAULT }
            assertEquals(lease.generation.value, fact.generation)
            val scene = source.readFaultScreenshot(requireNotNull(fact.faultContext))
            assertEquals(source.window, scene.window)
            assertEquals(fact.pageVersion, scene.pageVersion)
            assertNotNull(fact.pageSnapshot)
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR), scene.screenshot)
            assertEquals(1, called)
            runtime.reportPageFact(lease, "RETURN_CONTROL_UNAVAILABLE", faultConfirmed = true)
            val next = requireNotNull(facts.last { it.kind == RuntimeFactKind.PAGE_FAULT }.faultContext)
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            val later = source.readFaultScreenshot(next)
            assertEquals(source.window, later.window)
            assertNotNull(later.window)
            assertNull(later.pageVersion)
            assertEquals(source.state.windowRevision, later.capturedRevision)
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR), later.screenshot)
            assertEquals(2, called)
            runtime.reportPageFact(lease, "RETURN_CONTROL_UNAVAILABLE", faultConfirmed = true)
            val beforeStop = requireNotNull(facts.last { it.kind == RuntimeFactKind.PAGE_FAULT }.faultContext)
            runtime.stop()
            // Stopping changes write authority, not the ability to observe.
            assertEquals(source.window, source.readFaultScreenshot(beforeStop).window)
            assertEquals(source.window, source.readFaultScreenshot(
                com.freedom.accessibility.api.AccessibilityFaultContext(occurredAtNanos = System.nanoTime())).window)
            val count = facts.count { it.kind == RuntimeFactKind.PAGE_FAULT }
            runtime.reportPageFact(lease, "PAGE_MATCH_UNCONFIRMED", faultConfirmed = true)
            assertEquals(count + 1, facts.count { it.kind == RuntimeFactKind.PAGE_FAULT })
            val late = facts.last { it.kind == RuntimeFactKind.PAGE_FAULT }
            assertEquals(lease.rootTaskId, late.taskId)
            assertEquals(lease.generation.value, late.generation)
            assertNotNull(late.faultContext)
            assertNull(late.faultContext?.pageVersion)
            assertEquals(source.window, source.readFaultScreenshot(requireNotNull(late.faultContext)).window)
            runtime.reportPageFact(lease.copy(), "PAGE_MATCH_UNCONFIRMED", faultConfirmed = true)
            assertEquals(count + 1, facts.count { it.kind == RuntimeFactKind.PAGE_FAULT })
            assertTrue(facts.filter { it.kind == RuntimeFactKind.STOPPED }.all { it.faultContext == null })
        }
    }

    @Test fun coordinatesComeFromCurrentBoundHostAndRejectStaleOrCopiedEvidence() {
        val source = RuntimePageObservationTest.Source()
        PublicRuntimeImpl(source).use { runtime ->
            val business = Business("coordinates")
            runtime.register(business); runtime.start()
            await { business.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val coordinates = GestureCoordinateContext(0, 100, 100, 1f, 0)
            val engine = object : GestureApi {
                override fun coordinates() = coordinates
                override fun submit(request: GestureIntentRequest, callback: GestureListener) = false
                override fun cancel(id: String) = false
                override fun close() = Unit
            }
            runtime.bindGestureHost(source.state.connectionGeneration, engine).use {
                val page = business.pages.last()
                assertEquals(coordinates, runtime.gestureCoordinates(lease, page))
                assertNull(runtime.gestureCoordinates(lease.copy(), page))
                assertNull(runtime.gestureCoordinates(lease, page.copy()))
                source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                assertNull(runtime.gestureCoordinates(lease, page))
            }
        }
    }


    @Test fun blockedEditorDispatchDoesNotHoldRuntimeLockOrAdmitNewAction() {
        val source = RuntimePageObservationTest.Source()
        val target = EditorTarget("com.example.target:id/editor", "android.widget.EditText", ScreenBounds(10, 10, 40, 30))
        source.editorNode = NodeSnapshot(target.className, target.viewId, null, null, target.bounds,
            true, false, emptyList(), false, editable = true, enabled = true)
        val entered = java.util.concurrent.CountDownLatch(1)
        val drain = java.util.concurrent.CountDownLatch(1)
        val stopped = java.util.concurrent.CountDownLatch(1)
        val finished = java.util.concurrent.CountDownLatch(1)
        val result = java.util.concurrent.atomic.AtomicReference<EditorOutcome>()
        val writes = java.util.concurrent.atomic.AtomicInteger()
        source.editorCall = { _, guard ->
            guard.execute {
                writes.incrementAndGet()
                entered.countDown()
                check(drain.await(5, java.util.concurrent.TimeUnit.SECONDS))
                EditorOutcome.Accepted
            }
        }
        PublicRuntimeImpl(source).use { runtime ->
            val business = Business("editor-business")
            runtime.register(business)
            runtime.start()
            await { business.pages.isNotEmpty() }
            val lease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val page = business.pages.last()
            val op = EditorOperation.Replace("", "A")
            val writing = Thread {
                try {
                    result.set(runtime.operateEditor(lease, page, target, op))
                } finally {
                    finished.countDown()
                }
            }.apply { isDaemon = true; start() }
            try {
                assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
                assertEquals(EditorOutcome.Rejected(EditorOutcome.Reason.BUSY),
                    runtime.operateEditor(lease, page, target, op))
                assertFalse(runtime.release(lease))
                assertNull(runtime.authorizeChild(lease, page.version, Transaction("child")) { _, _ -> })
                Thread {
                    runtime.stop()
                    stopped.countDown()
                }.apply { isDaemon = true; start() }
                assertTrue("Stop must not wait for the platform receipt", stopped.await(2, java.util.concurrent.TimeUnit.SECONDS))
                assertFalse(runtime.isRunning())
                assertFalse(runtime.isCurrent(lease))
                val next = runtime.start()
                assertNotEquals(lease.generation, next)
                assertTrue(runtime.requestAdmission(business.id) is Admission.Rejected)
                assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY), runtime.refreshPage())
                assertEquals(1, writes.get())
            } finally {
                drain.countDown()
                writing.join(6000)
            }
            assertTrue(finished.await(1, java.util.concurrent.TimeUnit.SECONDS))
            assertEquals(EditorOutcome.Accepted, result.get())
            await { business.pages.last().generation != lease.generation }
            val nextLease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            assertTrue(runtime.isCurrent(nextLease))
            assertFalse(runtime.isCurrent(lease))
            assertEquals(1, writes.get())
        }
    }

}
