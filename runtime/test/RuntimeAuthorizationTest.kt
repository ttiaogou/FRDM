package com.freedom.runtime

import com.freedom.accessibility.api.PageSnapshot
import com.freedom.accessibility.api.PageDemand
import com.freedom.accessibility.api.pageOrNull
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.FutureTask

class RuntimeAuthorizationTest {
    private open class Transaction(override val id: String) : RuntimeTransaction {
        val receipts = CopyOnWriteArrayList<RuntimeActionReceipt>()
        val drained = CopyOnWriteArrayList<String>()
        override fun onActionResult(receipt: RuntimeActionReceipt) { receipts += receipt }
        override fun onActionChannelReleased(actionId: String) { drained += actionId }
    }

    private class Business(id: String, private val admit: (PageSnapshot) -> Boolean = { true }) :
        Transaction(id), RuntimeBusiness {
        override val automatic = false
        override fun admissionRejection(page: PageSnapshot): String? = if (admit(page)) null else "BUSINESS_REJECTED"
        override fun execute(lease: OperationLease): Long? = null
    }

    private fun fixtureActionTarget(rootId: String, area: ScreenRect): (PageSnapshot) -> ScreenBounds? =
        { page ->
            ScreenBounds(area.left, area.top, area.right, area.bottom)
                .takeIf { page.nodes.viewId == rootId && page.partialReason == null }
        }

    private fun await(condition: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000L
        while (!condition() && System.nanoTime() < end) Thread.sleep(10)
        assertTrue("Expected runtime state", condition())
    }

    /** Isolate explicit-refresh scenarios from the independently scheduled observer.
     *  Wait for the current tick to finish, then park only the test's existing worker.
     *  The production runtime, evidence checks and explicit refresh path stay unchanged.
     */
    private fun pauseScheduledObservation(runtime: PublicRuntimeImpl): AutoCloseable {
        val worker = PublicRuntimeImpl::class.java.getDeclaredField("worker").let { field ->
            field.isAccessible = true
            field.get(runtime) as java.util.concurrent.ScheduledThreadPoolExecutor
        }
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val blocker = worker.submit {
            entered.countDown()
            release.await()
        }
        try {
            assertTrue("Scheduled observer did not reach the test barrier", entered.await(5, TimeUnit.SECONDS))
        } catch (failure: Throwable) {
            release.countDown()
            throw failure
        }
        return AutoCloseable {
            release.countDown()
            blocker.get(5, TimeUnit.SECONDS)
        }
    }

    @Test fun automaticDriverAdmitsOnlyOnMatchingPageResumesChildAndStopsWithRoot() {
        val source = RuntimePageObservationTest.Source()
        val steps = CopyOnWriteArrayList<OperationLease>()
        val child = Transaction("child")
        val leaf = java.util.concurrent.atomic.AtomicReference<ChildAuthorization>()
        val eligible = java.util.concurrent.atomic.AtomicBoolean(false)
        PublicRuntimeImpl(source).use { runtime ->
            val business = object : Transaction("automatic"), RuntimeBusiness {
                override val automatic = true
                override fun admissionRejection(page: PageSnapshot): String? = if (eligible.get()) null else "BUSINESS_REJECTED"
                override fun execute(lease: OperationLease): Long? {
                    steps += lease
                    if (steps.size == 1) {
                        val page = (runtime.observePage() as AccessibilityReadResult.Success).value
                        leaf.set(checkNotNull(runtime.authorizeChild(lease, page.version, child) { _, _ -> }))
                    }
                    return 500L
                }
            }
            assertTrue(runtime.register(business))
            assertTrue(steps.isEmpty())
            runtime.start()
            await { installedPage(runtime) != null }
            assertTrue(steps.isEmpty())
            eligible.set(true)
            source.event()
            await { steps.size >= 2 && leaf.get()?.let { pageOrNull(runtime.requestPage(it, PageDemand.Existing)) } != null }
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
            runtime.installRuntimeFactSink { facts += it }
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
            runtime.reportPageFact(lease, "PAGE_MATCH_UNCONFIRMED", RuntimeFactNature.ANOMALY)
            val ordinary = facts.last { it.kind == RuntimeFactKind.PAGE_ISSUE }
            assertFalse(ordinary.faultConfirmed)
            assertEquals(RuntimeFactNature.ANOMALY, ordinary.nature)
            // The same reason can describe different source-confirmed facts. The runtime
            // must not classify a business reason string or change operation authority.
            runtime.reportPageFact(lease, "PAGE_MATCH_UNCONFIRMED", RuntimeFactNature.NORMAL)
            val deferred = facts.last { it.kind == RuntimeFactKind.PAGE_ISSUE }
            assertEquals(RuntimeFactNature.NORMAL, deferred.nature)
            assertEquals(ordinary.outcome, deferred.outcome)
            assertEquals(ordinary.transactionId, deferred.transactionId)
            assertNull(deferred.faultContext)
            assertTrue(runtime.isCurrent(lease))
            var waitFactsRead = 0
            val waitId = { "test-unbounded-ai" }
            runtime.reportWaitFact(lease, waitId, RuntimeFactKind.WAIT_STARTED,
                { waitFactsRead++; "AI_GENERATION_REQUESTED" to RuntimeFactOutcome.UNKNOWN }, waitObject = "AI_GENERATION")
            runtime.reportWaitFact(lease, waitId, RuntimeFactKind.WAIT_ENDED,
                { waitFactsRead++; "REPLY" to RuntimeFactOutcome.SUCCESS })
            assertEquals(2, waitFactsRead)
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
            runtime.reportPageFact(lease, "TEST_FAULT", RuntimeFactNature.FAULT)
            val fault = facts.last { it.kind == RuntimeFactKind.PAGE_FAULT }
            assertEquals(RuntimeFactOutcome.FAILURE, fault.outcome)
            assertTrue(fault.faultConfirmed)
            assertEquals(RuntimeFactNature.FAULT, fault.nature)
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
            runtime.installRuntimeFactSink { facts += it }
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
                it.reason == "PLATFORM_ERROR" && it.outcome == RuntimeFactOutcome.FAILURE &&
                it.faultConfirmed && it.faultContext != null } }
            source.failure = null
            source.event()
            await { installedPage(runtime) != null }
            // The runtime proves actual recovery; the archive labels are observer-owned.
            assertTrue(facts.any { it.kind == RuntimeFactKind.PAGE_AVAILABLE &&
                it.outcome == RuntimeFactOutcome.SUCCESS && !it.faultConfirmed &&
                it.pageVersion != null && it.faultContext == null })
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
            runtime.installRuntimeFactSink { facts += it }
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
        for (stop in listOf(false, true)) for (archive in listOf(true, false)) {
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
                if (archive) runtime.installRuntimeFactSink { facts += it }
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
                val started = if (archive) facts.single { it.kind == RuntimeFactKind.EXECUTION_STARTED } else null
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
                if (archive) {
                    val originalFact = checkNotNull(started)
                    val ended = facts.single {
                        it.kind == RuntimeFactKind.EXECUTION_ENDED && it.waitRequestId == originalFact.waitRequestId
                    }
                    assertEquals(RuntimeFactOutcome.CANCELLED, ended.outcome)
                    assertEquals("DRIVER_INVOCATION_CANCELLED", ended.reason)
                    assertEquals(originalFact.taskId, ended.taskId)
                    assertEquals(originalFact.transactionId, ended.transactionId)
                    assertEquals(originalFact.generation, ended.generation)
                    assertFalse(ended.faultConfirmed)
                    assertNull(ended.pageVersion)
                    assertNull(ended.roundOutcome)
                    assertTrue(facts.none { it.kind == RuntimeFactKind.CALLBACK_FAILED })
                    val next = facts.first {
                        it.kind == RuntimeFactKind.EXECUTION_STARTED && it.taskId != originalFact.taskId
                    }
                    assertTrue(facts.indexOf(ended) < facts.indexOf(next))
                } else {
                    assertTrue(facts.isEmpty())
                }
                assertSame(oldThreads.single(), newThreads.first())
                assertFalse(newInterrupted.first())
                assertFalse(runtime.isCurrent(old))
                val replacement = newLeases.first()
                assertTrue(runtime.isCurrent(replacement))
                assertNotSame(old, replacement)
                assertNotEquals(old.rootTaskId, replacement.rootTaskId)
                if (stop) assertNotEquals(old.generation, replacement.generation)
                assertFalse(runtime.release(old))
                assertTrue(runtime.isCurrent(replacement))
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
            runtime.installRuntimeFactSink { facts += it }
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
            await { installedPage(runtime) != null }
            assertEquals(Admission.Rejected(Admission.Reason.CONFLICT), runtime.requestAdmission(first.id))
            assertEquals(Admission.Rejected(Admission.Reason.CONFLICT), runtime.requestAdmission(second.id))
            val before = checkNotNull(installedPage(runtime)).version
            runtime.unregister(second.id)
            val changing = Business("changing") {
                source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                false
            }
            runtime.register(changing)
            await { (installedPage(runtime)?.version ?: 0L) > before }
            val latest = checkNotNull(installedPage(runtime)).version
            assertEquals(Admission.Rejected(Admission.Reason.STALE), runtime.requestAdmission(first.id))
            assertTrue(runtime.unregister(changing.id))
            // A callback already in flight can publish an older page after unregister.
            // Require evidence captured with a revision created after removing the conflict.
            val freshRevision = source.state.windowRevision + 1
            source.state = source.state.copy(windowRevision = freshRevision)
            source.event(revision = freshRevision)
            await {
                installedPage(runtime)?.let {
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
                runtime.installRuntimeFactSink { facts += it }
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
                await { installedPage(runtime) != null }
                pauseScheduledObservation(runtime).use {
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
                    val original = checkNotNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing)))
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
                            runtime.observePage())
                        assertTrue(facts.drop(factCount).any {
                            it.reason == reason && if (unresolved == "failure") {
                                it.kind == RuntimeFactKind.CALLBACK_FAILED && it.faultConfirmed
                            } else {
                                it.kind == RuntimeFactKind.ADMISSION && it.outcome == RuntimeFactOutcome.UNKNOWN &&
                                    !it.faultConfirmed && it.taskId == null
                            }
                        })
                        assertTrue(runtime.isCurrent(leaf))
                        assertNull(pageOrNull(runtime.requestPage(leaf, PageDemand.Existing)))
                        assertFalse(runtime.isPageCurrent(leaf, original))
                        assertNull(runtime.authorizeChild(leaf, original.version, Transaction("unconfirmed")) { _, _ -> })
                        if (child != null) {
                            assertFalse(runtime.completeChild(child, original.version, ChildResult(ChildResult.Status.COMPLETED, true)))
                        }
                        assertTrue(runtime.requestAdmission(second.id) is Admission.Rejected)
                        assertTrue(reports.isEmpty())
                        assertFalse(installedPage(runtime)?.nodes?.viewId == "second-page")
                    }

                    mode.set("excluded")
                    source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                    val recovered = (runtime.observePage() as AccessibilityReadResult.Success).value
                    assertEquals("second-page", recovered.nodes.viewId)
                    assertFalse(runtime.isCurrent(leaf))
                    assertFalse(runtime.isCurrent(root))
                    assertEquals(if (withChild) emptyList<OperationLease>() else listOf(root), reports.toList())
                    val destination = (runtime.requestAdmission(second.id) as Admission.Granted).lease
                    assertSame(recovered, pageOrNull(runtime.requestPage(destination, PageDemand.Existing)))
                }
            }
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
            await { installedPage(runtime) != null }
            val root = (runtime.requestAdmission(first.id) as Admission.Granted).lease
            val auth = checkNotNull(runtime.authorizeChild(root, checkNotNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing))).version, child) { _, _ -> })
            await { installedPage(runtime) != null }
            val before = checkNotNull(installedPage(runtime)).version
            source.rootId = "child-page"
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            source.event()
            await { installedPage(runtime)?.let { it.version > before && it.nodes.viewId == "child-page" } == true }
            val childVersion = checkNotNull(pageOrNull(runtime.requestPage(auth, PageDemand.Existing))).version
            assertTrue(runtime.isCurrent(auth))
            assertFalse(runtime.isCurrent(root))
            source.rootId = "second-page"
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            source.event()
            await { installedPage(runtime)?.nodes?.viewId == "second-page" }
            assertFalse(runtime.isCurrent(auth))
            assertFalse(runtime.isCurrent(root))
            assertFalse(runtime.completeChild(auth, childVersion, ChildResult(ChildResult.Status.COMPLETED, true)))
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
                runtime.installRuntimeFactSink { facts += it }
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
                await { installedPage(runtime) != null }
                val root = (runtime.requestAdmission(first.id) as Admission.Granted).lease
                if (withChild) {
                    val child = Transaction("child")
                    checkNotNull(runtime.authorizeChild(root, checkNotNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing))).version, child) { _, _ -> })
                    await { installedPage(runtime) != null }
                }
                source.rootId = "second-page"
                source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                source.event()
                await { installedPage(runtime)?.nodes?.viewId == "second-page" }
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
            runtime.installRuntimeFactSink { facts += it }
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
            await { installedPage(runtime) != null }
            pauseScheduledObservation(runtime).use {
                val root = (runtime.requestAdmission(first.id) as Admission.Granted).lease
                source.rootId = "unknown-page"
                source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                assertTrue(runtime.observePage() is AccessibilityReadResult.Success)
                assertTrue(runtime.isCurrent(root))
                assertFalse(facts.any { it.kind == RuntimeFactKind.CALLBACK_FAILED })
                source.rootId = "second-page"
                source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE,
                    queryStage = "HANDOFF_ADMISSION_CALLBACK_FAILED"), runtime.observePage())
                val fault = facts.single { it.kind == RuntimeFactKind.CALLBACK_FAILED &&
                    it.reason == "HANDOFF_ADMISSION_CALLBACK_FAILED" }
                assertEquals(1, calls.get())
                assertTrue(fault.faultConfirmed)
                assertNotNull(fault.faultContext)
                assertNull(fault.taskId)
                assertNull(fault.transactionId)
                assertNull(fault.businessId)
                assertTrue(runtime.isCurrent(root))
                assertNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing)))
                assertTrue(runtime.isRunning())
                assertTrue(facts.none { it.kind == RuntimeFactKind.OWNERSHIP_RELEASED })
                assertFalse(installedPage(runtime)?.nodes?.viewId == "second-page")
                // Removing the throwing candidate lets the original confirmed handoff grant the destination.
                assertTrue(runtime.unregister(failing.id))
                assertTrue(runtime.observePage() is AccessibilityReadResult.Success)
                await { installedPage(runtime)?.nodes?.viewId == "second-page" }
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
    }

    @Test fun handoffRoundExceptionReportsFaultButNullAndDeferredAreNormal() {
        for (throwing in listOf(false, true)) {
            for (normal in if (throwing) listOf(null) else listOf(null, RuntimeRoundOutcome.DEFERRED)) {
                val source = RuntimePageObservationTest.Source()
                source.rootId = "first-page"
                val facts = CopyOnWriteArrayList<RuntimeFact>()
                PublicRuntimeImpl(source).use { runtime ->
                    runtime.installRuntimeFactSink { facts += it }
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
                    await { installedPage(runtime) != null }
                    val root = (runtime.requestAdmission(first.id) as Admission.Granted).lease
                    source.rootId = "second-page"
                    source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                    source.event()
                    await { installedPage(runtime)?.nodes?.viewId == "second-page" }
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
            runtime.installRuntimeFactSink { facts += it }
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
            await { installedPage(runtime) != null }
            val root = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val rect = ScreenRect(10, 10, 30, 30)
            val request = GestureIntentRequest("drain-fault", GestureIntent.Tap(rect, rect, 100),
                GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
            val initial = checkNotNull(installedPage(runtime)).version
            assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(root, initial, request, locateTarget = fixtureActionTarget(source.rootId, rect)))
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
            runtime.installRuntimeFactSink { facts += it }
            runtime.bindGestureHost(source.state.connectionGeneration, engine)
            val first = Business("first") { it.nodes.viewId == "first-page" }
            val second = Business("second") { it.nodes.viewId == "second-page" }
            val third = Business("third") { it.nodes.viewId == "third-page" }
            runtime.register(first)
            runtime.register(second)
            runtime.register(third)
            runtime.start()
            await { installedPage(runtime) != null }
            val root = (runtime.requestAdmission(first.id) as Admission.Granted).lease
            val a = ScreenRect(10, 10, 30, 30)
            val z = ScreenRect(40, 40, 60, 60)
            val context = GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0))
            val tap = GestureIntentRequest("closing-first", GestureIntent.Tap(a, a, 90), context)
            val double = GestureIntentRequest("closing-second", GestureIntent.DoubleTap(z, z, 90, 150), context)
            val locate: (PageSnapshot) -> ScreenBounds? = {
                if (it.nodes.viewId == "second-page") ScreenBounds(40, 40, 60, 60) else null
            }
            assertTrue(runtime.submitClosingNavigation(root, checkNotNull(installedPage(runtime)).version, double, second.id, locate, locate) is ActionResult.Rejected)
            assertEquals(ActionResult.Submitted(tap.id), runtime.submitClosingNavigation(root, checkNotNull(installedPage(runtime)).version, tap, second.id,
                fixtureActionTarget("first-page", a), locate))
            assertTrue(runtime.gestureGuard(source.state.connectionGeneration).dispatchIfAllowed(tap, a, 0) { markAttempted -> markAttempted(); true })
            source.rootId = "second-page"
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            source.event()
            listener!!.onResult(GestureResult(tap.id, GestureStatus.COMPLETED))
            await { installedPage(runtime)?.nodes?.viewId == "second-page" }
            assertTrue(runtime.isCurrent(root))
            assertTrue(runtime.requestAdmission(second.id) is Admission.Rejected)
            assertNull(runtime.authorizeChild(root, checkNotNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing))).version, Transaction("forbidden")) { _, _ -> })
            assertTrue(runtime.submitAction(root, checkNotNull(installedPage(runtime)).version, double, locateTarget = locate) is ActionResult.Rejected)
            val wrong = double.copy(id = "wrong-control", intent = GestureIntent.DoubleTap(a, a, 90, 150))
            assertTrue(runtime.submitClosingNavigation(root, checkNotNull(installedPage(runtime)).version, wrong, second.id, locate, locate) is ActionResult.Rejected)
            assertEquals(ActionResult.Submitted(double.id), runtime.submitClosingNavigation(root, checkNotNull(installedPage(runtime)).version, double, second.id, locate, locate))
            assertTrue(runtime.gestureGuard(source.state.connectionGeneration).dispatchIfAllowed(double, z, 0) { markAttempted -> markAttempted(); true })
            assertTrue(runtime.gestureGuard(source.state.connectionGeneration).dispatchIfAllowed(double, z, 1) { markAttempted -> markAttempted(); true })
            listener!!.onResult(GestureResult(double.id, GestureStatus.COMPLETED))
            await { installedPage(runtime)?.nodes?.viewId == "second-page" && !runtime.isCurrent(root) }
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
                await { installedPage(runtime) != null }
                val root = (runtime.requestAdmission(first.id) as Admission.Granted).lease
                val rect = ScreenRect(10, 10, 30, 30)
                val request = GestureIntentRequest("closing", GestureIntent.Tap(rect, rect, 90),
                    GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
                assertTrue(runtime.submitClosingNavigation(root, checkNotNull(installedPage(runtime)).version, request, second.id,
                    fixtureActionTarget("first-page", rect)) {
                    ScreenBounds(10, 10, 30, 30)
                } is ActionResult.Submitted)
                assertTrue(runtime.gestureGuard(source.state.connectionGeneration).dispatchIfAllowed(request, rect, 0) { markAttempted -> markAttempted(); true })
                if (stop) {
                    runtime.stop()
                    listener!!.onResult(GestureResult(request.id, GestureStatus.COMPLETED))
                } else {
                    source.rootId = "third-page"
                    source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                    source.event()
                    listener!!.onResult(GestureResult(request.id, GestureStatus.COMPLETED))
                    await { installedPage(runtime)?.nodes?.viewId == "third-page" }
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
            await { installedPage(runtime) != null }
            val root = (runtime.requestAdmission(rootBusiness.id) as Admission.Granted).lease
            val rootResults = mutableListOf<ChildAuthorization>()
            val childResults = mutableListOf<ChildAuthorization>()
            val first = runtime.authorizeChild(root, checkNotNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing))).version, child) { auth, _ ->
                assertFalse(runtime.isCurrent(root))
                rootResults += auth
            }!!
            assertFalse(runtime.isCurrent(root))
            assertTrue(runtime.isCurrent(first))
            assertFalse(runtime.release(root))
            await { installedPage(runtime) != null }
            val second = runtime.authorizeChild(first, checkNotNull(pageOrNull(runtime.requestPage(first, PageDemand.Existing))).version, nested) { auth, _ ->
                assertFalse(runtime.isCurrent(first))
                childResults += auth
            }!!
            assertFalse(runtime.isCurrent(first))
            assertTrue(runtime.isCurrent(second))
            assertFalse(runtime.isCurrent(second.copy()))
            await { installedPage(runtime) != null }
            // Reporting is optional and cannot change the real leaf or parent result.
            runtime.reportPageFact(second, "PAGE_MATCH_UNCONFIRMED", RuntimeFactNature.ANOMALY)
            runtime.reportPageFact(second.copy(), "PAGE_MATCH_UNCONFIRMED", RuntimeFactNature.FAULT)
            var waitFactsRead = 0
            val waitId = { waitFactsRead++; "nested-wait" }
            runtime.reportWaitFact(second, waitId, RuntimeFactKind.WAIT_STARTED,
                { waitFactsRead++; "WAIT_STARTED" to RuntimeFactOutcome.UNKNOWN })
            runtime.reportWaitFact(second, waitId, RuntimeFactKind.WAIT_ENDED,
                { waitFactsRead++; "WAIT_ENDED" to RuntimeFactOutcome.SUCCESS })
            assertEquals(0, waitFactsRead)
            assertTrue(runtime.isCurrent(second))
            assertFalse(runtime.isCurrent(first))
            val success = ChildResult(ChildResult.Status.COMPLETED, true)
            assertFalse(runtime.completeChild(first, checkNotNull(installedPage(runtime)).version, success))
            val returnedPage = checkNotNull(installedPage(runtime))
            assertTrue(runtime.completeChild(second, checkNotNull(installedPage(runtime)).version, success))
            assertEquals(listOf(second), childResults)
            assertTrue(rootResults.isEmpty())
            assertTrue(runtime.isCurrent(first))
            assertFalse(runtime.isCurrent(second))
            assertSame(returnedPage, pageOrNull(runtime.requestPage(first, PageDemand.Existing)))
            assertTrue(runtime.completeChild(first, checkNotNull(installedPage(runtime)).version, success))
            assertEquals(listOf(first), rootResults)
            assertTrue(runtime.isCurrent(root))
            assertFalse(runtime.isCurrent(first))
            assertSame(returnedPage, pageOrNull(runtime.requestPage(root, PageDemand.Existing)))
            assertTrue(runtime.release(root))
        }
    }

    @Test fun nestedReturnWaitsForUnknownActionPhysicalDrainWithoutArchive() {
        verifyNestedReturnAfterDrain(ChildResult(ChildResult.Status.COMPLETED, true))
        verifyNestedReturnAfterDrain(ChildResult(ChildResult.Status.UNKNOWN, false, "LOCAL_TERMINAL_UNRETURNED"))
    }

    private fun verifyNestedReturnAfterDrain(terminal: ChildResult) {
        val source = RuntimePageObservationTest.Source()
        val listeners = java.util.concurrent.LinkedBlockingQueue<GestureListener>()
        PublicRuntimeImpl(source).use { runtime ->
            runtime.bindGestureHost(source.state.connectionGeneration, object : GestureApi {
                override fun submit(request: GestureIntentRequest, callback: GestureListener): Boolean {
                    listeners.add(callback)
                    return true
                }
                override fun cancel(id: String) = true
                override fun close() = Unit
            })
            val business = Business("nested-drain")
            val child = Transaction("child")
            val nested = Transaction("nested")
            val returned = mutableListOf<Pair<ChildAuthorization, ChildResult>>()
            assertTrue(runtime.register(business))
            runtime.start()
            await { installedPage(runtime) != null }
            val root = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val first = checkNotNull(runtime.authorizeChild(root, checkNotNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing))).version, child) { auth, result ->
                assertFalse(runtime.isCurrent(root))
                returned += auth to result
            })
            await { installedPage(runtime) != null }
            val parentVersion = checkNotNull(pageOrNull(runtime.requestPage(first, PageDemand.Existing))).version
            val second = checkNotNull(runtime.authorizeChild(first, parentVersion, nested) { auth, result ->
                assertFalse(runtime.isCurrent(first))
                returned += auth to result
            })
            await { installedPage(runtime) != null }
            assertTrue(runtime.isCurrent(second))
            assertFalse(runtime.isCurrent(first))
            assertFalse(runtime.isCurrent(root))
            val rect = ScreenRect(10, 10, 30, 30)
            val request = GestureIntentRequest("nested-drain-action", GestureIntent.Tap(rect, rect, 100),
                GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
            val version = checkNotNull(installedPage(runtime)).version
            assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(second, version, request,
                locateTarget = fixtureActionTarget(source.rootId, rect)))
            val callback = requireNotNull(listeners.poll(5, TimeUnit.SECONDS))
            assertNull(callback.onSegmentFact)
            val guard = runtime.gestureGuard(source.state.connectionGeneration)
            assertTrue(guard.dispatchIfAllowed(request, rect, 0) { markAttempted -> markAttempted(); true })
            callback.onReceiptWaitStarted(request.id, 3100L)
            val success = terminal
            assertFalse(runtime.completeChild(second, if (terminal.returnedToParent) version else 0L, success))
            assertFalse(runtime.completeChild(first, parentVersion, success))
            callback.onResult(GestureResult(request.id, GestureStatus.UNKNOWN,
                "platform_callback_timeout", faultConfirmed = true))
            val unknown = nested.receipts.single()
            assertSame(second, unknown.authorization)
            assertEquals(GestureStatus.UNKNOWN, unknown.result.status)
            assertEquals("platform_callback_timeout", unknown.result.reason)
            assertEquals(version, unknown.pageVersion)
            assertTrue(unknown.result.faultConfirmed)
            await { (installedPage(runtime)?.version ?: 0L) > version }
            val detached = checkNotNull(installedPage(runtime))
            assertFalse(runtime.isPageCurrent(second, detached))
            assertTrue(runtime.isCurrent(second))
            assertFalse(runtime.completeChild(second, if (terminal.returnedToParent) detached.version else 0L, success))
            assertFalse(runtime.completeChild(first, parentVersion, success))
            assertNull(runtime.authorizeChild(first, detached.version, Transaction("forbidden-sibling")) { _, _ ->
                error("Parent cannot authorize sibling while leaf owns channel")
            })
            assertFalse(runtime.release(root))
            assertFalse(guard.dispatchIfAllowed(request, rect, 0) { error("Unknown action dispatched twice") })
            assertTrue(returned.isEmpty())
            assertTrue(nested.drained.isEmpty())
            callback.onDrained(request.id)
            assertEquals(listOf(request.id), nested.drained.toList())
            assertTrue(runtime.isCurrent(second))
            await { pageOrNull(runtime.requestPage(second, PageDemand.Existing)) != null }
            val returnedPage = checkNotNull(pageOrNull(runtime.requestPage(second, PageDemand.Existing)))
            assertTrue(runtime.completeChild(second, if (terminal.returnedToParent) returnedPage.version else 0L, success))
            assertEquals(listOf(second to success), returned)
            assertTrue(runtime.isCurrent(first))
            assertFalse(runtime.isCurrent(second))
            await { pageOrNull(runtime.requestPage(first, PageDemand.Existing)) != null }
            val parentPage = checkNotNull(pageOrNull(runtime.requestPage(first, PageDemand.Existing)))
            assertTrue(parentPage === returnedPage || runtime.isPageCurrent(first, parentPage))
            assertTrue(runtime.completeChild(first, if (terminal.returnedToParent) parentPage.version else 0L, success))
            assertEquals(listOf(second to success, first to success), returned)
            assertTrue(runtime.isCurrent(root))
            callback.onResult(GestureResult(request.id, GestureStatus.COMPLETED))
            callback.onDrained(request.id)
            assertSame(unknown, nested.receipts.single())
            assertEquals(listOf(request.id), nested.drained.toList())
            assertTrue(child.receipts.isEmpty() && business.receipts.isEmpty())
            assertTrue(runtime.isCurrent(root))
            if (terminal.returnedToParent) {
                assertTrue(runtime.release(root))
            } else {
                assertTrue(runtime.release(root, RuntimeRoundOutcome.DEFERRED))
                assertFalse(runtime.isCurrent(root))
                // The old leaf/parent cannot be reused; admission is a new root lease.
                await { installedPage(runtime) != null }
                val next = (runtime.requestAdmission(business.id) as Admission.Granted).lease
                assertTrue(runtime.isCurrent(next))
                assertNotSame(root, next)
                assertFalse(runtime.isCurrent(first))
                assertFalse(runtime.isCurrent(second))
                assertTrue(runtime.release(next, RuntimeRoundOutcome.DEFERRED))
            }
        }
    }

    @Test fun childResultConsumptionRetainsObservationDemandAndDefersNewDriverUntilParentResumes() {
        val source = RuntimePageObservationTest.Source()
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val childAuth = java.util.concurrent.atomic.AtomicReference<ChildAuthorization>()
        val rootAuth = java.util.concurrent.atomic.AtomicReference<OperationLease>()
        val driverReady = CountDownLatch(1)
        val finishDriver = CountDownLatch(1)
        val callbackEntered = CountDownLatch(1)
        val finishCallback = CountDownLatch(1)
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        val child = object : Transaction("returning-child") {
            override val needsPageText = true
        }
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installRuntimeFactSink { facts += it }
            val business = object : Transaction("returning-root"), RuntimeBusiness {
                override fun admissionRejection(page: PageSnapshot): String? = null
                override fun execute(lease: OperationLease): Long? {
                    if (calls.incrementAndGet() == 1) {
                        rootAuth.set(lease)
                        val page = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
                        childAuth.set(checkNotNull(runtime.authorizeChild(lease, page.version, child) { _, _ ->
                            callbackEntered.countDown()
                            check(finishCallback.await(5, java.util.concurrent.TimeUnit.SECONDS))
                        }))
                        // The new leaf changes text demand and invalidates the original
                        // sample. As in the production child path, explicitly obtain
                        // the leaf's own fresh page before waiting for its result.
                        val childPage = (runtime.observePage() as AccessibilityReadResult.Success).value
                        assertEquals("label", childPage.nodes.text)
                        assertSame(childPage, pageOrNull(runtime.requestPage(checkNotNull(childAuth.get()), PageDemand.Existing)))
                        // Establish the handoff while this first invocation still
                        // owns the real driver slot. A child-authorization wakeup
                        // must not be mistaken for a driver started during return.
                        driverReady.countDown()
                        check(finishDriver.await(5, TimeUnit.SECONDS))
                    }
                    return 30_000L
                }
            }
            runtime.register(business)
            runtime.start()
            try {
                assertTrue(driverReady.await(5, TimeUnit.SECONDS))
                val root = checkNotNull(rootAuth.get())
                val authorization = checkNotNull(childAuth.get())
                assertTrue(runtime.isCurrent(authorization))
                val completion = FutureTask {
                    runtime.completeChild(authorization, checkNotNull(installedPage(runtime)).version,
                        ChildResult(ChildResult.Status.COMPLETED, true))
                }
                val returner = Thread(completion).apply { isDaemon = true; start() }
                try {
                    // Reserve the handoff before the first driver can finish.
                    // The gate must still prevent the parent callback from entering.
                    await { !runtime.isCurrent(authorization) }
                    assertEquals(1, calls.get())
                    assertEquals(1L, callbackEntered.count)
                    assertFalse(completion.isDone)
                    finishDriver.countDown()
                    assertTrue(callbackEntered.await(3, TimeUnit.SECONDS))
                    assertEquals(1, facts.count { it.kind == RuntimeFactKind.EXECUTION_ENDED })
                    assertFalse(runtime.isCurrent(root))
                    assertFalse(runtime.isCurrent(authorization))
                    // Result delivery suspends write authority, not the still-owned child's
                    // declared observation demand. Observation may proceed independently.
                    val sample = (runtime.observePage() as AccessibilityReadResult.Success).value
                    assertEquals("label", sample.nodes.text)
                    val reads = source.reads.get()
                    source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                    source.event(revision = source.state.windowRevision)
                    await { source.reads.get() > reads }
                    Thread.sleep(250)
                    assertFalse(completion.isDone)
                    assertEquals(1, calls.get())
                    assertEquals(1, facts.count { it.kind == RuntimeFactKind.EXECUTION_STARTED })
                } finally {
                    finishDriver.countDown()
                    finishCallback.countDown()
                    returner.join(5000)
                }
                assertEquals(true, completion.get(5, TimeUnit.SECONDS))
                assertTrue(runtime.isCurrent(root))
                assertFalse(runtime.isCurrent(authorization))
                await { calls.get() > 1 }
                assertEquals(1, facts.count { it.kind == RuntimeFactKind.ADMISSION &&
                    it.outcome == RuntimeFactOutcome.SUCCESS })
            } finally {
                finishDriver.countDown()
                finishCallback.countDown()
            }
        }
    }

    @Test fun childResultWaitingForDriverIsConsumedOnlyWhileItsHandoffIsCurrent() {
        for (transition in listOf("CURRENT", "STOP", "DISCONNECT")) for (archive in listOf(true, false)) {
            val source = RuntimePageObservationTest.Source()
            val originalStatus = source.state
            val entered = CountDownLatch(1)
            val releaseDriver = CountDownLatch(1)
            val driverActive = java.util.concurrent.atomic.AtomicBoolean()
            val callbackOverlapped = java.util.concurrent.atomic.AtomicBoolean()
            val callbacks = java.util.concurrent.atomic.AtomicInteger()
            val delivered = CopyOnWriteArrayList<Pair<ChildAuthorization, ChildResult>>()
            val expected = ChildResult(ChildResult.Status.COMPLETED, true)
            val childAuth = java.util.concurrent.atomic.AtomicReference<ChildAuthorization>()
            val roots = CopyOnWriteArrayList<OperationLease>()
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            val child = Transaction("contended-child")
            PublicRuntimeImpl(source).use { runtime ->
                if (archive) runtime.installRuntimeFactSink { facts += it }
                val business = object : Transaction("contended-parent"), RuntimeBusiness {
                    override fun admissionRejection(page: PageSnapshot): String? = null
                    override fun execute(lease: OperationLease): Long? {
                        roots += lease
                        if (roots.size == 1) {
                            driverActive.set(true)
                            try {
                                val page = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
                                childAuth.set(checkNotNull(runtime.authorizeChild(lease, page.version, child) { owner, result ->
                                    callbackOverlapped.set(driverActive.get())
                                    delivered += owner to result
                                    callbacks.incrementAndGet()
                                }))
                                entered.countDown()
                                // Keep the real driver occupied until the test releases it,
                                // even when revocation interrupts the old invocation.
                                try {
                                    check(releaseDriver.await(5, TimeUnit.SECONDS))
                                } catch (_: InterruptedException) {
                                    check(releaseDriver.await(5, TimeUnit.SECONDS))
                                }
                            } finally {
                                driverActive.set(false)
                            }
                        }
                        return 30_000L
                    }
                }
                assertTrue(runtime.register(business))
                runtime.start()
                try {
                    assertTrue(entered.await(5, TimeUnit.SECONDS))
                    val root = roots.single()
                    val authorization = checkNotNull(childAuth.get())
                    val page = checkNotNull(pageOrNull(runtime.requestPage(authorization, PageDemand.Existing)))
                    val completion = FutureTask {
                        runtime.completeChild(authorization, page.version, expected)
                    }
                    val returner = Thread(completion).apply { isDaemon = true; start() }
                    try {
                        // Only the actual reserved handoff suspends the still-valid
                        // child's authority; the driver has not returned yet.
                        await { !runtime.isCurrent(authorization) }
                        assertTrue(driverActive.get())
                        assertFalse(completion.isDone)
                        assertEquals(0, callbacks.get())
                        assertEquals(1, roots.size)
                        if (transition != "CURRENT") {
                            val revoke = FutureTask {
                                if (transition == "STOP") runtime.stop()
                                else {
                                    source.state = source.state.copy(bound = false, initialized = false,
                                        connectionGeneration = source.state.connectionGeneration + 1)
                                    runtime.isCurrent(authorization)
                                }
                            }
                            Thread(revoke).apply { isDaemon = true; start() }
                            // Revocation must complete while both other calls are held.
                            revoke.get(2, TimeUnit.SECONDS)
                            if (archive) assertTrue(facts.any { it.kind == RuntimeFactKind.OWNERSHIP_RELEASED &&
                                it.taskId == root.rootTaskId })
                            assertFalse(runtime.isCurrent(root))
                            assertFalse(completion.isDone)
                            assertEquals(0, callbacks.get())
                        }
                    } finally {
                        releaseDriver.countDown()
                    }
                    assertEquals(transition == "CURRENT", completion.get(5, TimeUnit.SECONDS))
                    returner.join(1_000)
                    assertFalse(callbackOverlapped.get())
                    if (transition == "CURRENT") {
                        assertEquals(1, callbacks.get())
                        assertTrue(runtime.isCurrent(root))
                        assertFalse(runtime.isCurrent(authorization))
                        assertSame(authorization, delivered.single().first)
                        assertEquals(expected, delivered.single().second)
                        assertFalse(runtime.completeChild(authorization, page.version, expected))
                        assertEquals(1, callbacks.get())
                        if (archive) {
                            val ended = facts.indexOfFirst { it.kind == RuntimeFactKind.EXECUTION_ENDED &&
                                it.taskId == root.rootTaskId }
                            val consumed = facts.indexOfFirst { it.kind == RuntimeFactKind.CHILD_RESULT_CONSUMED &&
                                it.taskId == root.rootTaskId }
                            assertTrue(ended >= 0 && consumed > ended)
                            assertEquals(1, facts.count { it.kind == RuntimeFactKind.CHILD_RESULT_CONSUMED })
                        }
                    } else {
                        assertEquals(0, callbacks.get())
                        assertTrue(facts.none { it.taskId == root.rootTaskId &&
                            it.kind in setOf(RuntimeFactKind.CHILD_RESULT_CONSUMED, RuntimeFactKind.CHILD_RESULT_REJECTED) })
                        source.state = originalStatus
                        runtime.stop()
                        runtime.start()
                        await { roots.any { it !== root } }
                        val next = roots.first { it !== root }
                        assertNotEquals(root.generation, next.generation)
                        assertNotEquals(root.rootTaskId, next.rootTaskId)
                        assertTrue(runtime.isCurrent(next))
                        assertFalse(runtime.isCurrent(root))
                        assertFalse(runtime.isCurrent(authorization))
                        assertFalse(runtime.release(root))
                        assertFalse(runtime.completeChild(authorization, page.version, expected))
                        assertNull(runtime.authorizeChild(root, page.version, Transaction("obsolete")) { _, _ ->
                            error("Old parent must not authorize a child")
                        })
                        assertTrue(runtime.isCurrent(next))
                        assertEquals(0, callbacks.get())
                        assertTrue(delivered.isEmpty())
                    }
                    if (!archive) assertTrue(facts.isEmpty())
                } finally {
                    releaseDriver.countDown()
                }
            }
        }
    }

    @Test fun inlineNestedChildResultFailureRetainsLeafAndAllowsConfirmedReturn() {
        val source = RuntimePageObservationTest.Source()
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        val rootResults = CopyOnWriteArrayList<ChildAuthorization>()
        val nestedResults = CopyOnWriteArrayList<ChildAuthorization>()
        val attempts = java.util.concurrent.atomic.AtomicInteger()
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val finished = CountDownLatch(1)
        val child = Transaction("inline-child")
        val nested = Transaction("inline-nested")
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installRuntimeFactSink { facts += it }
            val business = object : Transaction("inline-root"), RuntimeBusiness {
                override fun admissionRejection(page: PageSnapshot): String? = null
                override fun execute(lease: OperationLease): Long? {
                    if (calls.incrementAndGet() != 1) return 30_000L
                    val rootPage = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
                    val first = checkNotNull(runtime.authorizeChild(lease, rootPage.version, child) { owner, _ ->
                        rootResults += owner
                    })
                    val childPage = checkNotNull(pageOrNull(runtime.requestPage(first, PageDemand.Existing)))
                    val second = checkNotNull(runtime.authorizeChild(first, childPage.version, nested) { owner, _ ->
                        if (attempts.incrementAndGet() <= 2) error("parent consumer failed")
                        nestedResults += owner
                    })
                    val result = ChildResult(ChildResult.Status.COMPLETED, true)
                    val nestedPage = checkNotNull(pageOrNull(runtime.requestPage(second, PageDemand.Existing)))
                    assertFalse(runtime.completeChild(second, nestedPage.version, result))
                    assertTrue(runtime.isCurrent(second))
                    assertFalse(runtime.isCurrent(first))
                    assertTrue(rootResults.isEmpty())
                    assertTrue(nestedResults.isEmpty())
                    assertFalse(runtime.completeChild(second, nestedPage.version, result))
                    assertTrue(runtime.isCurrent(second))
                    assertFalse(runtime.isCurrent(first))
                    assertFalse(runtime.release(lease))
                    assertNull(runtime.authorizeChild(first, nestedPage.version, Transaction("forbidden-after-consumer-error")) { _, _ ->
                        error("No sibling while parent consumption is rejected")
                    })
                    assertTrue(rootResults.isEmpty() && nestedResults.isEmpty())
                    assertTrue(runtime.completeChild(second, nestedPage.version, result))
                    assertTrue(runtime.isCurrent(first))
                    assertFalse(runtime.isCurrent(second))
                    assertEquals(listOf(second), nestedResults)
                    assertTrue(rootResults.isEmpty())
                    val returned = checkNotNull(pageOrNull(runtime.requestPage(first, PageDemand.Existing)))
                    assertTrue(runtime.completeChild(first, returned.version, result))
                    assertTrue(runtime.isCurrent(lease))
                    assertEquals(listOf(first), rootResults)
                    finished.countDown()
                    return 30_000L
                }
            }
            assertTrue(runtime.register(business))
            runtime.start()
            assertTrue(finished.await(5, TimeUnit.SECONDS))
            assertEquals(3, attempts.get())
            val rejected = facts.filter { it.kind == RuntimeFactKind.CHILD_RESULT_REJECTED }
            assertEquals(2, rejected.size)
            assertTrue(rejected.all { it.reason == "PARENT_CONSUMER_FAILED" && it.nature == RuntimeFactNature.FAULT })
            assertEquals(2, facts.count { it.kind == RuntimeFactKind.CHILD_RESULT_CONSUMED })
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
        val uiFacts = CopyOnWriteArrayList<RuntimeFact>()
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installRuntimeFactSink(segmentSink = { facts += it }, uiSink = { fact ->
                uiFacts += fact
                if (fact.kind == RuntimeFactKind.ACTION_RESULT) error("presentation unavailable")
            }) { fact ->
                facts += fact
                // The observation consumer cannot abort a valid authority transfer.
                if (fact.kind == RuntimeFactKind.CHILD_AUTHORIZED) error("observation unavailable")
            }
            runtime.bindGestureHost(source.state.connectionGeneration, api)
            val business = Business("root")
            val child = Transaction("child")
            runtime.register(business)
            runtime.start()
            await { installedPage(runtime) != null }
            val root = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val authorization = runtime.authorizeChild(root, checkNotNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing))).version, child) { _, _ -> }!!
            await { installedPage(runtime) != null }
            val rect = ScreenRect(10, 10, 30, 30)
            val request = GestureIntentRequest("test-action", GestureIntent.Tap(rect, rect, 100),
                GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
            assertEquals(ActionResult.Rejected(ActionResult.Reason.NOT_CURRENT_OWNER),
                runtime.submitAction(root, checkNotNull(installedPage(runtime)).version, request, locateTarget = fixtureActionTarget(source.rootId, rect)))
            assertEquals(ActionResult.Rejected(ActionResult.Reason.NOT_CURRENT_OWNER),
                runtime.submitAction(authorization.copy(), checkNotNull(installedPage(runtime)).version, request, locateTarget = fixtureActionTarget(source.rootId, rect)))
            assertEquals(ActionResult.Submitted(request.id),
                runtime.submitAction(authorization, checkNotNull(installedPage(runtime)).version, request, locateTarget = fixtureActionTarget(source.rootId, rect)))
            val success = ChildResult(ChildResult.Status.COMPLETED, true)
            assertFalse(runtime.completeChild(authorization, checkNotNull(installedPage(runtime)).version, success))
            val before = checkNotNull(installedPage(runtime)).version
            assertTrue(runtime.gestureGuard(source.state.connectionGeneration).dispatchIfAllowed(request, rect, 0) { markAttempted -> markAttempted(); true })
            listener!!.onReceiptWaitStarted("unrelated-action", 9999L)
            listener!!.onReceiptWaitStarted(request.id, 3100L)
            checkNotNull(listener!!.onSegmentFact)("unrelated-action", GestureSegmentFact(0, 10L, 100L, 100L, null))
            val authorityMonitor = PublicRuntimeImpl::class.java.getDeclaredField("lock").let { field ->
                field.isAccessible = true
                requireNotNull(field.get(runtime))
            }
            val lockHeld = CountDownLatch(1)
            val releaseLock = CountDownLatch(1)
            val blocker = Thread {
                synchronized(authorityMonitor) {
                    lockHeld.countDown()
                    releaseLock.await()
                }
            }
            blocker.start()
            assertTrue(lockHeld.await(1, TimeUnit.SECONDS))
            val contendedCallback = FutureTask {
                checkNotNull(listener!!.onSegmentFact)(request.id, GestureSegmentFact(
                    0, 10L, 100L, 100L, null, 17.5f to 18f, 19f to 18.25f))
            }
            Thread(contendedCallback).start()
            try {
                contendedCallback.get(1, TimeUnit.SECONDS)
                assertTrue(facts.any { it.kind == RuntimeFactKind.ACTION_SEGMENT_DISPATCHED &&
                    it.gestureSegment?.elapsedMs == 10L })
            } finally {
                releaseLock.countDown()
                blocker.join(1000)
            }
            checkNotNull(listener!!.onSegmentFact)(request.id, GestureSegmentFact(
                0, 110L, 100L, 100L, GestureStatus.COMPLETED))
            listener!!.onResult(GestureResult(request.id, GestureStatus.COMPLETED,
                generatedStart = 17.5f to 18f, generatedEnd = 19f to 18.25f))
            listener!!.onReceiptWaitStarted(request.id, 9999L)
            listener!!.onDrained(request.id)
            await { (pageOrNull(runtime.requestPage(authorization, PageDemand.Existing))?.version ?: 0L) > before && child.receipts.size == 1 }
            assertEquals(GestureStatus.COMPLETED, child.receipts.single().result.status)
            assertSame(authorization, child.receipts.single().authorization)
            assertTrue(business.receipts.isEmpty())
            runtime.reportPageFact(authorization, "TEST_ACTION_NO_PROGRESS", RuntimeFactNature.FAULT,
                actionId = request.id)
            val returnedPage = checkNotNull(installedPage(runtime))
            assertTrue(runtime.completeChild(authorization, checkNotNull(installedPage(runtime)).version, success))
            assertTrue(runtime.isCurrent(root))
            assertSame(returnedPage, pageOrNull(runtime.requestPage(root, PageDemand.Existing)))
            val nextChild = Transaction("next")
            val next = runtime.authorizeChild(root, checkNotNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing))).version, nextChild) { _, _ -> }!!
            await { installedPage(runtime) != null }
            val unknownRequest = request.copy(id = "unknown-action")
            assertEquals(ActionResult.Submitted(unknownRequest.id),
                runtime.submitAction(next, checkNotNull(installedPage(runtime)).version, unknownRequest, locateTarget = fixtureActionTarget(source.rootId, rect)))
            val unknownVersion = checkNotNull(installedPage(runtime)).version
            listener!!.onResult(GestureResult(unknownRequest.id, GestureStatus.UNKNOWN,
                "platform_callback_timeout", faultConfirmed = true))
            await { (installedPage(runtime)?.version ?: 0L) > unknownVersion }
            val detached = checkNotNull(installedPage(runtime))
            assertFalse(runtime.isPageCurrent(next, detached))
            assertFalse(runtime.completeChild(next, detached.version, success))
            assertFalse(runtime.release(root))
            assertFalse(runtime.gestureGuard(source.state.connectionGeneration).dispatchIfAllowed(unknownRequest, rect, 0) { markAttempted -> markAttempted(); true })
            listener!!.onDrained(unknownRequest.id)
            await { nextChild.drained.contains(unknownRequest.id) }
            assertTrue(runtime.isCurrent(next))
            val granted = facts.first { it.kind == RuntimeFactKind.ADMISSION && it.outcome == RuntimeFactOutcome.SUCCESS }
            val childGrant = facts.first { it.kind == RuntimeFactKind.CHILD_AUTHORIZED }
            val submitted = facts.first { it.kind == RuntimeFactKind.ACTION_REQUESTED }
            val dispatchFacts = facts.filter { it.kind == RuntimeFactKind.ACTION_DISPATCHED }
            assertEquals("dispatch facts: $dispatchFacts", 1, dispatchFacts.size)
            val dispatched = dispatchFacts.first()
            val receipt = facts.first { it.kind == RuntimeFactKind.ACTION_RESULT }
            val visualReceipt = uiFacts.first { it.kind == RuntimeFactKind.ACTION_RESULT }
            val visualChild = uiFacts.first { it.kind == RuntimeFactKind.CHILD_AUTHORIZED }
            assertEquals(childGrant.transactionId, visualChild.transactionId)
            assertEquals(receipt.actionId, visualReceipt.actionId)
            assertEquals(receipt.transactionId, visualReceipt.transactionId)
            assertEquals(receipt.nature, visualReceipt.nature)
            assertNull(visualChild.parentTransactionId)
            assertNull(visualReceipt.gestureBounds)
            assertNull(visualReceipt.generatedGestureStart)
            assertFalse(uiFacts.any { it.kind == RuntimeFactKind.ACTION_SEGMENT_DISPATCHED ||
                it.kind == RuntimeFactKind.ACTION_SEGMENT_RESULT ||
                it.kind == RuntimeFactKind.ACTION_RECEIPT_WAIT_STARTED })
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
            val limits = facts.filter { it.kind == RuntimeFactKind.ACTION_RECEIPT_WAIT_STARTED }
            assertEquals("receipt wait facts: $limits", 1, limits.size)
            val limit = limits.first()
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
            // The source's actual unknown receipt, not a redundant evidence flag,
            // establishes the fault result without granting physical release.
            assertEquals(RuntimeFactOutcome.UNKNOWN, unknownReceipt.outcome)
            assertTrue(unknownReceipt.faultConfirmed)
            assertEquals("platform_callback_timeout", unknownReceipt.reason)
            assertNotNull(unknownReceipt.faultContext)
            val unknownSubmission = facts.last { it.kind == RuntimeFactKind.ACTION_REQUESTED }
            val unknownDrains = facts.filter { it.kind == RuntimeFactKind.ACTION_CHANNEL_RELEASED &&
                it.actionId == unknownSubmission.actionId }
            assertEquals("unknown action drain facts: $unknownDrains", 1, unknownDrains.size)
            val unknownDrain = unknownDrains.first()
            val segments = facts.filter { it.kind in setOf(
                RuntimeFactKind.ACTION_SEGMENT_DISPATCHED, RuntimeFactKind.ACTION_SEGMENT_RESULT) &&
                it.actionId == submitted.actionId }
            assertEquals(2, segments.size)
            val dispatchSegments = segments.filter { it.kind == RuntimeFactKind.ACTION_SEGMENT_DISPATCHED }
            assertEquals(1, dispatchSegments.size)
            val firstSegment = dispatchSegments.single { it.gestureSegment?.index == 0 }
            val lastSegment = segments.single { it.kind == RuntimeFactKind.ACTION_SEGMENT_RESULT }
            assertEquals(submitted.actionId, firstSegment.actionId)
            assertEquals(submitted.transactionId, firstSegment.transactionId)
            assertEquals(0, firstSegment.gestureSegment?.index)
            assertEquals(10L, firstSegment.gestureSegment?.elapsedMs)
            assertEquals(17.5f to 18f, firstSegment.gestureSegment?.generatedStart)
            assertEquals(100L, firstSegment.gestureSegment?.plannedDurationMs)
            assertEquals(0, lastSegment.gestureSegment?.index)
            assertEquals(110L, lastSegment.gestureSegment?.elapsedMs)
            assertEquals(submitted.actionId, lastSegment.actionId)
            assertEquals(submitted.transactionId, lastSegment.transactionId)
            assertEquals(GestureStatus.COMPLETED, lastSegment.gestureSegment?.status)
            assertNull(lastSegment.gestureSegment?.generatedEnd)
            assertEquals(19f to 18.25f, receipt.generatedGestureEnd)
            assertEquals(100L, lastSegment.gestureSegment?.plannedDurationMs)
            val submittedDrains = facts.filter { it.kind == RuntimeFactKind.ACTION_CHANNEL_RELEASED &&
                it.actionId == submitted.actionId }
            assertEquals("submitted action drain facts: $submittedDrains", 1, submittedDrains.size)
            val submittedDrain = submittedDrains.first()
            assertEquals(submitted.actionId, submittedDrain.actionId)
            assertNotNull(unknownSubmission.actionId)
            assertEquals(next.rootTaskId, unknownReceipt.taskId)
            assertEquals(unknownSubmission.transactionId, unknownReceipt.transactionId)
            assertEquals(unknownSubmission.actionId, unknownReceipt.actionId)
            val pageFault = facts.single { it.reason == "TEST_ACTION_NO_PROGRESS" }
            assertEquals(RuntimeFactKind.PAGE_FAULT, pageFault.kind)
            assertEquals(RuntimeFactNature.FAULT, pageFault.nature)
            assertEquals(submitted.actionId, pageFault.actionId)
            assertEquals(submitted.transactionId, pageFault.transactionId)
            assertEquals(submitted.taskId, pageFault.taskId)
            assertEquals(submitted.generation, pageFault.generation)
            assertNotEquals(unknownSubmission.actionId, pageFault.actionId)
            assertNotEquals(unknownSubmission.transactionId, pageFault.transactionId)
            val visualFault = uiFacts.single { it.reason == "TEST_ACTION_NO_PROGRESS" }
            assertEquals(pageFault.actionId, visualFault.actionId)
            assertEquals(pageFault.transactionId, visualFault.transactionId)
            assertEquals(unknownVersion, unknownReceipt.pageVersion)
            assertEquals(next.generation.value, unknownReceipt.generation)
            assertEquals(unknownReceipt.transactionId, unknownDrain.transactionId)
            assertTrue(facts.indexOf(unknownReceipt) < facts.indexOf(unknownDrain))
            assertEquals(GestureStatus.UNKNOWN, nextChild.receipts.single().result.status)
            assertSame(next, nextChild.receipts.single().authorization)
            runtime.stop()
            assertTrue(facts.any { it.kind == RuntimeFactKind.STOPPED && it.generation == root.generation.value })
        }
    }

    @Test fun roundCompletionIsExplicitAndOnlyReportedForCurrentLease() {
        val source = RuntimePageObservationTest.Source()
        PublicRuntimeImpl(source).use { runtime ->
            val facts = java.util.concurrent.CopyOnWriteArrayList<RuntimeFact>()
            runtime.installRuntimeFactSink { facts.add(it) }
            val business = Business("root")
            runtime.register(business)
            runtime.start()
            await { installedPage(runtime) != null }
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

    @Test fun firstDispatchUsesFreshTargetEvidenceInsteadOfOriginalContentRevision() {
        for (mode in listOf("unrelated", "replacement", "partial", "competing", "competing_unknown", "during_read", "topology", "revoked")) {
            val source = RuntimePageObservationTest.Source()
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            var listener: GestureListener? = null
            PublicRuntimeImpl(source).use { runtime ->
                runtime.installRuntimeFactSink { facts += it }
                runtime.bindGestureHost(source.state.connectionGeneration, object : GestureApi {
                    override fun submit(request: GestureIntentRequest, callback: GestureListener): Boolean {
                        listener = callback
                        return true
                    }
                    override fun cancel(id: String) = true
                    override fun close() = Unit
                })
                var ownerAdmissions = 0
                val business = Business("target-owner") { ownerAdmissions++; true }
                val competitor = object : Transaction("other-owner"), RuntimeBusiness {
                    override val automatic = false
                    override fun execute(lease: OperationLease): Long? = null
                    override fun admissionRejection(page: PageSnapshot): String? = when {
                        page.nodes.children.any { it.viewId == "other-main-unknown" } ->
                            RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN
                        page.nodes.children.any { it.viewId == "other-main" } -> null
                        else -> "BUSINESS_REJECTED"
                    }
                }
                runtime.register(business)
                runtime.register(competitor)
                runtime.start()
                await { installedPage(runtime) != null }
                val root = (runtime.requestAdmission(business.id) as Admission.Granted).lease
                val original = checkNotNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing)))
                val admissions = ownerAdmissions
                val rect = ScreenRect(10, 10, 30, 30)
                val request = GestureIntentRequest("target-$mode", GestureIntent.Tap(rect, rect, 100),
                    GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
                var sampled: PageSnapshot? = null
                val locate = fixtureActionTarget(source.rootId, rect)
                assertEquals(ActionResult.Submitted(request.id),
                    runtime.submitAction(root, original.version, request) { evidence ->
                        sampled = evidence
                        locate(evidence)
                    })
                when (mode) {
                    "unrelated" -> {
                        source.editorNode = NodeSnapshot("TextView", "decoration", "changed", null,
                            ScreenBounds(60, 60, 80, 80), true, false, emptyList(), false)
                        source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                        source.event(revision = source.state.windowRevision)
                        assertFalse(runtime.isPageCurrent(root, original))
                    }
                    "replacement" -> source.rootId = "other-target"
                    "partial" -> source.normalPartial = ReadRejection.NODE_UNAVAILABLE
                    "competing", "competing_unknown" -> source.editorNode = NodeSnapshot("View",
                        if (mode == "competing") "other-main" else "other-main-unknown", null, null,
                        ScreenBounds(60, 60, 80, 80), true, false, emptyList(), false)
                    "during_read" -> source.actionAreaAllowed = {
                        source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                        true
                    }
                    "topology" -> source.state = source.state.copy(
                        windowTopologyRevision = source.state.windowTopologyRevision + 1)
                    "revoked" -> source.actionAreaAllowed = { runtime.stop(); true }
                }
                var attempts = 0
                val dispatched = runtime.gestureGuard(source.state.connectionGeneration)
                    .dispatchIfAllowed(request, rect, 0) { markAttempted ->
                        markAttempted()
                        attempts++
                        true
                    }
                val allowed = mode == "unrelated"
                assertEquals(mode, allowed, dispatched)
                assertEquals(mode, if (allowed) 1 else 0, attempts)
                assertEquals(mode, if (allowed) 1 else 0,
                    facts.count { it.kind == RuntimeFactKind.ACTION_DISPATCHED })
                if (mode != "revoked") assertTrue(runtime.isCurrent(root))
                assertEquals(listOf(original.version), facts.filter { it.kind == RuntimeFactKind.PAGE_SNAPSHOT }.map { it.pageVersion })
                assertEquals(admissions, ownerAdmissions)
                when (mode) {
                    "unrelated" -> {
                        val evidence = checkNotNull(sampled)
                        assertTrue(evidence.version > original.version)
                        assertEquals(source.state.windowRevision, evidence.windowRevision)
                        assertEquals(true, evidence.sampledRevisionsUnchanged)
                        assertNotSame(original, evidence)
                    }
                    "replacement", "partial" -> {
                        assertFalse(runtime.isPageCurrent(root, original))
                        assertTrue(facts.any {
                            it.kind == RuntimeFactKind.ACTION_GUARD_DENIED &&
                                it.reason == "FIRST_TARGET_NOT_CONFIRMED" && !it.faultConfirmed
                        })
                    }
                    "competing" -> assertTrue(facts.any {
                        it.kind == RuntimeFactKind.ACTION_GUARD_DENIED &&
                            it.reason == "FIRST_TARGET_PAGE_OWNERSHIP_CHANGED"
                    })
                    "competing_unknown" -> {
                        // The target itself is still freshly confirmed. Unknown competing
                        // ownership is an independent reason to refuse the actual dispatch.
                        assertNotNull(sampled)
                        assertFalse(runtime.isPageCurrent(root, original))
                        assertTrue(facts.any {
                            it.kind == RuntimeFactKind.ACTION_GUARD_DENIED &&
                                it.reason == "FIRST_TARGET_PAGE_OWNERSHIP_UNKNOWN" && !it.faultConfirmed
                        })
                    }
                    "during_read" -> assertTrue(facts.any {
                        it.kind == RuntimeFactKind.ACTION_GUARD_DENIED &&
                            it.reason == "FIRST_TARGET_SAMPLE_CHANGED"
                    })
                }
                source.normalPartial = null
                source.actionAreaAllowed = { true }
                val callback = checkNotNull(listener)
                callback.onResult(GestureResult(request.id,
                    if (allowed) GestureStatus.COMPLETED else GestureStatus.NOT_DISPATCHED))
                callback.onDrained(request.id)
                if (mode == "competing") await { !runtime.isCurrent(root) }
                else if (mode != "revoked") {
                    assertEquals(original.version, business.receipts.single().pageVersion)
                    assertEquals(if (allowed) GestureStatus.COMPLETED else GestureStatus.NOT_DISPATCHED,
                        business.receipts.single().result.status)
                }
            }
        }
    }

    @Test fun reservedSendRechecksActualDraftThroughReadOnlyEditorOperation() {
        for (actual in listOf("expected", "changed")) {
            val source = RuntimePageObservationTest.Source()
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            val editor = EditorTarget("editor", "android.widget.EditText", ScreenBounds(5, 40, 70, 60))
            source.editorNode = NodeSnapshot(editor.className, editor.viewId, null, null, editor.bounds,
                true, false, emptyList(), false, editable = true, enabled = true)
            var reads = 0
            source.editorCall = { operation, guard ->
                assertEquals(EditorOperation.Read, operation)
                reads++
                guard.execute { EditorOutcome.Text(actual) }
            }
            PublicRuntimeImpl(source).use { runtime ->
                runtime.installRuntimeFactSink { facts += it }
                runtime.bindGestureHost(source.state.connectionGeneration, object : GestureApi {
                    override fun submit(request: GestureIntentRequest, callback: GestureListener) = true
                    override fun cancel(id: String) = true
                    override fun close() = Unit
                })
                val business = Business("send-owner")
                runtime.register(business)
                runtime.start()
                await { installedPage(runtime) != null }
                val root = (runtime.requestAdmission(business.id) as Admission.Granted).lease
                val original = checkNotNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing)))
                val rect = ScreenRect(75, 40, 95, 60)
                val request = GestureIntentRequest("draft-check", GestureIntent.Tap(rect, rect, 100),
                    GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
                assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(
                    root, original.version, request, editor to "expected", fixtureActionTarget(source.rootId, rect)))
                assertEquals(EditorOutcome.Rejected(EditorOutcome.Reason.BUSY),
                    runtime.operateEditor(root, original, editor, EditorOperation.Replace("", "x")))
                assertEquals(0, reads)
                var attempts = 0
                val dispatched = runtime.gestureGuard(source.state.connectionGeneration)
                    .dispatchIfAllowed(request, rect, 0) { markAttempted ->
                        markAttempted()
                        attempts++
                        true
                    }
                assertEquals(actual == "expected", dispatched)
                assertEquals(1, reads)
                assertEquals(if (actual == "expected") 1 else 0, attempts)
                if (actual != "expected") assertTrue(facts.any {
                    it.kind == RuntimeFactKind.ACTION_GUARD_DENIED && it.reason == "FIRST_DRAFT_NOT_CONFIRMED"
                })
            }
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
            await { installedPage(runtime) != null }
            val root = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val rect = ScreenRect(10, 10, 30, 30)
            val request = GestureIntentRequest("guarded", GestureIntent.Tap(rect, rect, 100),
                GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
            assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(root, checkNotNull(installedPage(runtime)).version, request, locateTarget = fixtureActionTarget(source.rootId, rect)))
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
            assertTrue(guard.dispatchIfAllowed(request, ScreenRect(15, 15, 20, 20), 0) { markAttempted -> markAttempted(); true })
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
        val submittedIds = mutableListOf<String>()
        val engine = object : GestureApi {
            override fun coordinates() = coordinates
            override fun submit(request: GestureIntentRequest, callback: GestureListener): Boolean {
                submittedIds += request.id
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
            await { installedPage(runtime) != null }
            val lease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val page = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            val rect = ScreenRect(10, 10, 30, 30)
            val request = GestureIntentRequest("reserved-page-action", GestureIntent.Tap(rect, rect, 100),
                GestureExecutionContext(coordinates))
            assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(lease, page.version, request, locateTarget = fixtureActionTarget(source.rootId, rect)))
            assertTrue(runtime.isPageCurrent(lease, page))
            assertSame(page, pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            assertFalse(runtime.isPageCurrent(lease.copy(), page))
            assertFalse(runtime.isPageCurrent(lease, page.copy()))
            assertNull(runtime.gestureCoordinates(lease, page))
            assertEquals(ActionResult.Rejected(ActionResult.Reason.ACTION_CHANNEL_BUSY),
                runtime.submitAction(lease, page.version, request.copy(id = "second"), locateTarget = fixtureActionTarget(source.rootId, rect)))
            assertEquals(listOf(request.id), submittedIds)
            assertTrue(business.receipts.isEmpty())
            assertTrue(business.drained.isEmpty())
            assertNull(runtime.authorizeChild(lease, page.version, Transaction("child")) { _, _ -> })
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.STALE, captureStage = CaptureStage.READ_ADMISSION),
                runtime.capturePage(lease, page, ScreenBounds(10, 10, 30, 30)))
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY), runtime.observePage())
            val guard = runtime.gestureGuard(source.state.connectionGeneration)
            // A late engine-side rejection (cancel, disposal, display change)
            // never enters the physical call or withdraws an otherwise current fact.
            assertFalse(guard.dispatchIfAllowed(request, rect, 0) { false })
            assertTrue(runtime.isPageCurrent(lease, page))
            assertSame(page, pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            assertTrue(guard.dispatchIfAllowed(request, rect, 0) { markAttempted -> markAttempted(); true })
            assertFalse(runtime.isPageCurrent(lease, page))
            assertNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            listener!!.onResult(GestureResult(request.id, GestureStatus.COMPLETED))
            listener!!.onDrained(request.id)
            await { (pageOrNull(runtime.requestPage(lease, PageDemand.Existing))?.version ?: 0L) > page.version }
            assertTrue(runtime.isPageCurrent(lease, checkNotNull(installedPage(runtime))))
            assertEquals(listOf(request.id), business.receipts.map { it.result.id })
            assertTrue(business.drained.isEmpty())
        }
    }

    @Test fun submissionFactsDistinguishEngineRejectionUnknownAndSynchronousReceipt() {
        for (mode in listOf("REJECTED", "THROW", "SYNC_TRUE", "SYNC_THROW", "SYNC_FALSE")) {
            val source = RuntimePageObservationTest.Source()
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            val coordinates = GestureCoordinateContext(0, 100, 100, 1f, 0)
            var listener: GestureListener? = null
            val submitted = mutableListOf<String>()
            PublicRuntimeImpl(source).use { runtime ->
                runtime.installRuntimeFactSink { facts += it }
                runtime.bindGestureHost(source.state.connectionGeneration, object : GestureApi {
                    override fun coordinates() = coordinates
                    override fun submit(request: GestureIntentRequest, callback: GestureListener): Boolean {
                        listener = callback
                        submitted += request.id
                        if (mode.startsWith("SYNC")) {
                            callback.onResult(GestureResult(request.id, GestureStatus.COMPLETED))
                            callback.onDrained(request.id)
                        }
                        if (mode == "THROW" || mode == "SYNC_THROW") error("submission failed")
                        return mode == "SYNC_TRUE"
                    }
                    override fun cancel(id: String) = true
                    override fun close() = Unit
                })
                val business = Business("submission-facts")
                runtime.register(business)
                runtime.start()
                await { installedPage(runtime) != null }
                val lease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
                pauseScheduledObservation(runtime).use {
                    val page = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
                    val rect = ScreenRect(10, 10, 30, 30)
                    val request = GestureIntentRequest("submission-$mode", GestureIntent.Tap(rect, rect, 100),
                        GestureExecutionContext(coordinates))
                    val result = runtime.submitAction(lease, page.version, request,
                        locateTarget = fixtureActionTarget(source.rootId, rect))
                    val expected = when (mode) {
                        "REJECTED" -> ActionResult.Rejected(ActionResult.Reason.NOT_AVAILABLE)
                        "THROW", "SYNC_THROW" -> ActionResult.SubmissionUnknown(request.id)
                        else -> ActionResult.Submitted(request.id)
                    }
                    assertEquals(mode, expected, result)
                    assertEquals(listOf(request.id), submitted)
                    if (mode == "REJECTED") {
                        assertTrue(business.receipts.isEmpty())
                        assertTrue(runtime.isPageCurrent(lease, page))
                        assertEquals(1, facts.count { it.kind == RuntimeFactKind.ACTION_SUBMISSION && it.reason == "ENGINE_REJECTED" })
                    } else {
                        val receipt = business.receipts.single()
                        assertSame(lease, receipt.authorization)
                        assertEquals(page.version, receipt.pageVersion)
                        assertEquals(request.id, receipt.result.id)
                        assertEquals(if (mode == "THROW") GestureStatus.UNKNOWN else GestureStatus.COMPLETED,
                            receipt.result.status)
                        assertEquals(1, facts.count { it.kind == RuntimeFactKind.ACTION_RESULT })
                        assertFalse(facts.any { it.kind == RuntimeFactKind.ACTION_SUBMISSION && it.reason == "ENGINE_REJECTED" })
                        if (mode == "THROW") {
                            assertEquals(ActionResult.Rejected(ActionResult.Reason.ACTION_CHANNEL_BUSY),
                                runtime.submitAction(lease, page.version, request.copy(id = "second"),
                                    locateTarget = fixtureActionTarget(source.rootId, rect)))
                            assertEquals(listOf(request.id), submitted)
                            assertFalse(runtime.release(lease))
                            listener!!.onDrained(request.id)
                            assertEquals(listOf(request.id), business.drained)
                        }
                        listener!!.onResult(GestureResult(request.id, GestureStatus.COMPLETED))
                        assertEquals(1, business.receipts.size)
                    }
                }
            }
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
                area: ScreenBounds, includeText: Boolean?): AccessibilityReadResult<NodeSnapshot?> =
                AccessibilityReadResult.Rejected(ReadRejection.BUSY, queryStage = "TIMED_OUT_SLOT_OCCUPIED",
                    queryBlockedScope = blocked)
        }
        source.editorCall = { _, _ -> EditorOutcome.Rejected(EditorOutcome.Reason.BUSY, blocked) }
        PublicRuntimeImpl(gateway).use { runtime ->
            val facts = CopyOnWriteArrayList<RuntimeFact>()
            runtime.installRuntimeFactSink { facts += it }
            runtime.bindGestureHost(source.state.connectionGeneration, object : GestureApi {
                override fun submit(request: GestureIntentRequest, callback: GestureListener) = true
                override fun cancel(id: String) = true
                override fun close() = Unit
            })
            val business = Business("root")
            runtime.register(business)
            runtime.start()
            await { installedPage(runtime) != null }
            val root = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val page = checkNotNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing)))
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
            assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(root, page.version, request, locateTarget = fixtureActionTarget(source.rootId, rect)))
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
            val uiFacts = CopyOnWriteArrayList<RuntimeFact>()
            runtime.installRuntimeFactSink(uiSink = { uiFacts += it })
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
            await { installedPage(runtime) != null }
            val root = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val rect = ScreenRect(10, 10, 90, 90)
            val trajectory = ScreenRect(40, 20, 50, 80)
            val request = GestureIntentRequest("continuous",
                GestureIntent.VerticalSwipe(rect, VerticalSwipeDirection.UP, 520),
                GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
            val originalVersion = checkNotNull(installedPage(runtime)).version
            assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(root, originalVersion, request, locateTarget = fixtureActionTarget(source.rootId, rect)))
            assertNull("UI-only consumer must not install physical diagnostics", listener!!.onSegmentFact)
            var waitEvaluations = 0
            runtime.reportWaitFact(root, { waitEvaluations++; "unused-wait" },
                RuntimeFactKind.WAIT_STARTED, { waitEvaluations++; "TEST_WAIT" to RuntimeFactOutcome.UNKNOWN },
                waitObject = "TEST", waitLimitMs = 3100L)
            assertEquals(0, waitEvaluations)
            listener!!.onReceiptWaitStarted(request.id, 3100L)
            runtime.reportPageFact(root, "UI_ONLY_TEST_FAULT", RuntimeFactNature.FAULT)
            val uiFault = uiFacts.last { it.reason == "UI_ONLY_TEST_FAULT" }
            assertEquals(RuntimeFactNature.FAULT, uiFault.nature)
            assertEquals(root.rootTaskId, uiFault.taskId)
            assertNotNull(uiFault.transactionId)
            assertNotNull(uiFault.connectionGeneration)
            assertNull(uiFault.faultContext)
            val guard = runtime.gestureGuard(source.state.connectionGeneration)
            assertFalse(guard.dispatchIfAllowed(request, trajectory, 1) { error("unstarted continuation") })
            assertTrue(guard.dispatchIfAllowed(request, trajectory, 0) { markAttempted -> markAttempted(); true })
            val reads = source.reads.get()
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            source.event()
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY), runtime.observePage())
            repeat(3) { source.event() }
            Thread.sleep(250)
            assertEquals(reads, source.reads.get())
            assertNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing)))
            assertTrue(runtime.isCurrent(root))
            assertFalse(guard.dispatchIfAllowed(request, trajectory, 0) { error("stale first dispatch") })
            assertFalse(guard.dispatchIfAllowed(request.copy(), trajectory, 1) { error("copied reservation") })
            assertTrue(guard.dispatchIfAllowed(request, trajectory, 1) { markAttempted -> markAttempted(); true })
            listener!!.onResult(GestureResult(request.id, GestureStatus.COMPLETED))
            listener!!.onDrained(request.id)
            await { business.receipts.size == 1 && (pageOrNull(runtime.requestPage(root, PageDemand.Existing))?.version ?: 0L) > originalVersion }
            assertTrue(source.reads.get() > reads)
            assertEquals(GestureStatus.COMPLETED, business.receipts.single().result.status)
            assertEquals(originalVersion, business.receipts.single().pageVersion)
            assertSame(root, business.receipts.single().authorization)
            assertTrue(runtime.isCurrent(root))
            assertTrue(uiFacts.any { it.kind == RuntimeFactKind.ACTION_RESULT })
            assertTrue(uiFacts.any { it.kind == RuntimeFactKind.ACTION_CHANNEL_RELEASED })
            assertFalse(uiFacts.any { it.kind == RuntimeFactKind.WAIT_STARTED ||
                it.kind == RuntimeFactKind.ACTION_RECEIPT_WAIT_STARTED })
            assertNotNull(uiFacts.first { it.kind == RuntimeFactKind.ACTION_RESULT }.actionId)
            assertTrue(uiFacts.all { it.pageSnapshot == null && it.unknownEvent == null &&
                it.faultContext == null && it.parentTransactionId == null && it.obstruction == null &&
                it.roundOutcome == null && it.childResultStatus == null &&
                it.waitObject == null && it.waitLimitMs == null &&
                it.gestureKind == null && it.gestureDirection == null && it.gestureBounds == null &&
                it.gestureDurationMs == null && it.gestureStatus == null &&
                it.gestureReason == null && it.generatedGestureStart == null && it.generatedGestureEnd == null &&
                it.queryStage == null && it.pageReadBoundary == null && it.gestureSegment == null })
        }
    }

    @Test fun establishedChildGestureSurvivesContentButHandoffWaitsForPhysicalDrain() {
        val source = RuntimePageObservationTest.Source()
        source.rootId = "first-page"
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        val segments = CopyOnWriteArrayList<RuntimeFact>()
        val cancelled = CopyOnWriteArrayList<String>()
        var listener: GestureListener? = null
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installRuntimeFactSink(segmentSink = { segments += it }) { fact ->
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
            await { installedPage(runtime) != null }
            val root = (runtime.requestAdmission(first.id) as Admission.Granted).lease
            val auth = checkNotNull(runtime.authorizeChild(root, checkNotNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing))).version, child) { _, _ ->
                error("revoked child cannot return a completed result")
            })
            await { installedPage(runtime) != null }
            source.rootId = "child-page"
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            source.event(revision = source.state.windowRevision)
            await { installedPage(runtime)?.nodes?.viewId == "child-page" }
            val original = checkNotNull(pageOrNull(runtime.requestPage(auth, PageDemand.Existing))).version
            val rect = ScreenRect(10, 10, 90, 90)
            val trajectory = ScreenRect(40, 20, 50, 80)
            val request = GestureIntentRequest("child-continuation-handoff",
                GestureIntent.VerticalSwipe(rect, VerticalSwipeDirection.UP, 520),
                GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
            assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(auth, original, request, locateTarget = fixtureActionTarget(source.rootId, rect)))
            val guard = runtime.gestureGuard(source.state.connectionGeneration)
            assertTrue(guard.dispatchIfAllowed(request, trajectory, 0) { markAttempted -> markAttempted(); true })

            // Same-window content invalidates the evidence without starting a competing read.
            val reads = source.reads.get()
            source.rootId = "child-page-updated"
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            source.event(revision = source.state.windowRevision)
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY), runtime.observePage())
            assertEquals(reads, source.reads.get())
            assertNull(pageOrNull(runtime.requestPage(auth, PageDemand.Existing)))
            assertTrue(runtime.isCurrent(auth))
            assertFalse(runtime.isCurrent(root))
            assertTrue(guard.dispatchIfAllowed(request, trajectory, 1) { markAttempted -> markAttempted(); true })
            assertFalse(runtime.completeChild(auth, original, ChildResult(ChildResult.Status.COMPLETED, true)))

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
            val action = facts.single { it.kind == RuntimeFactKind.ACTION_REQUESTED }
            val report = checkNotNull(listener!!.onSegmentFact)
            report(request.id, GestureSegmentFact(1, 210L, 1L, 520L, GestureStatus.NOT_DISPATCHED,
                pointerReleaseReason = "POINTER_RELEASE_REFUSED"))
            val refusal = segments.single()
            assertEquals(RuntimeFactKind.ACTION_POINTER_RELEASE_RESULT, refusal.kind)
            assertEquals(RuntimeFactOutcome.FAILURE, refusal.outcome)
            assertEquals("POINTER_RELEASE_REFUSED", refusal.reason)
            assertEquals(action.actionId, refusal.actionId)
            assertEquals(action.transactionId, refusal.transactionId)
            assertEquals(action.taskId, refusal.taskId)
            assertEquals(original, refusal.pageVersion)
            assertEquals(auth.generation.value, refusal.generation)
            assertFalse(refusal.faultConfirmed)
            assertTrue(child.receipts.isEmpty())
            assertTrue(child.drained.isEmpty())
            assertFalse(facts.any { it.kind == RuntimeFactKind.ACTION_CHANNEL_RELEASED })
            assertFalse(facts.any { it.gestureSegment != null })
            // The result stops further dispatch. Positive other-main evidence can
            // now revoke the old leaf, while UNKNOWN still holds the physical slot.
            listener!!.onResult(GestureResult(request.id, GestureStatus.UNKNOWN))
            await { installedPage(runtime)?.nodes?.viewId == "second-page" && cancelled.contains(request.id) }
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
            // A late diagnostic retains its immutable source scope even after
            // the next main task has been admitted. It cannot change authority.
            report(request.id, GestureSegmentFact(1, 3500L, 1L, 520L, GestureStatus.UNKNOWN,
                pointerReleaseReason = "POINTER_RELEASE_DISPATCH_EXCEPTION"))
            val historical = segments.last()
            assertEquals(refusal.actionId, historical.actionId)
            assertEquals(refusal.transactionId, historical.transactionId)
            assertEquals(refusal.generation, historical.generation)
            assertEquals(RuntimeFactOutcome.UNKNOWN, historical.outcome)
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
            await { installedPage(runtime) != null }
            val root = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val rect = ScreenRect(10, 10, 90, 90)
            val trajectory = ScreenRect(40, 20, 50, 80)
            val request = GestureIntentRequest("topology",
                GestureIntent.VerticalSwipe(rect, VerticalSwipeDirection.UP, 520),
                GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0)))
            assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(root, checkNotNull(installedPage(runtime)).version, request, locateTarget = fixtureActionTarget(source.rootId, rect)))
            val guard = runtime.gestureGuard(source.state.connectionGeneration)
            assertTrue(guard.dispatchIfAllowed(request, trajectory, 0) { markAttempted -> markAttempted(); true })
            source.actionAreaAllowed = {
                source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
                true
            }
            assertTrue(guard.dispatchIfAllowed(request, trajectory, 1) { markAttempted -> markAttempted(); true })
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
                        .dispatchIfAllowed(request, trajectory, 0) { markAttempted -> markAttempted(); true }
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
                    val page = (runtime.requestPage(lease, PageDemand.Independent()) as? AccessibilityReadResult.Success)?.value ?: return null
                    runtime.submitAction(lease, page.version, GestureIntentRequest(
                        java.util.UUID.randomUUID().toString(),
                        GestureIntent.VerticalSwipe(rect, VerticalSwipeDirection.UP, 520),
                        GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0))
                    ), locateTarget = fixtureActionTarget(source.rootId, rect))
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
                        .dispatchIfAllowed(request, ScreenRect(40, 20, 50, 80), 0) { markAttempted -> markAttempted(); true }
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
                    val page = (runtime.requestPage(lease, PageDemand.Independent()) as? AccessibilityReadResult.Success)?.value ?: return null
                    fun request(intent: GestureIntent) = GestureIntentRequest(
                        java.util.UUID.randomUUID().toString(), intent,
                        GestureExecutionContext(GestureCoordinateContext(0, 100, 100, 1f, 0))
                    )
                    val result = runtime.submitAction(lease, page.version, request(first),
                        locateTarget = fixtureActionTarget(source.rootId, first.viewport))
                    if (receipts.size >= 2 && result == ActionResult.Rejected(ActionResult.Reason.NOT_AVAILABLE)) {
                        runtime.submitAction(lease, page.version, request(other),
                            locateTarget = fixtureActionTarget(source.rootId, other.viewport))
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
            await { installedPage(runtime) != null }
            val root = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val authorization = runtime.authorizeChild(root, checkNotNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing))).version, child) { _, _ ->
                error("revoked child must not report success")
            }!!
            await { installedPage(runtime) != null }
            val oldVersion = checkNotNull(installedPage(runtime)).version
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
            await { installedPage(runtime) != null }
            val lease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val page = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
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
            assertEquals(ActionResult.Submitted(request.id), runtime.submitAction(lease, page.version, request, locateTarget = fixtureActionTarget(source.rootId, rect)))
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
            await { installedPage(runtime) != null }
            val lease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val page = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            val op = EditorOperation.Replace("", "你好")
            assertEquals(EditorOutcome.Accepted, runtime.operateEditor(lease, page, target, op))
            assertEquals(1, writes)
            assertTrue(runtime.operateEditor(lease, page, target, op) is EditorOutcome.Rejected)
            await { (pageOrNull(runtime.requestPage(lease, PageDemand.Existing))?.version ?: 0L) > page.version }
            val fresh = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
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
            runtime.installRuntimeFactSink { facts += it }
            val business = Business("capture")
            runtime.register(business); runtime.start()
            await { installedPage(runtime) != null }
            val lease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val page = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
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

    @Test fun screenshotAdmissionRefusalIsNormalButActualPlatformRejectionRemainsAnomaly() {
        val source = RuntimePageObservationTest.Source()
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installRuntimeFactSink { facts += it }
            val business = Business("capture-admission")
            runtime.register(business); runtime.start()
            await { installedPage(runtime) != null }
            val lease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val page = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
            val region = ScreenBounds(10, 10, 40, 40)
            val failures = listOf(
                AccessibilityReadResult.Rejected(ReadRejection.BUSY, captureStage = CaptureStage.PLATFORM_IN_FLIGHT),
                AccessibilityReadResult.Rejected(ReadRejection.BUSY, captureStage = CaptureStage.PLATFORM_INTERVAL),
                AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR,
                    captureStage = CaptureStage.PLATFORM_TIMEOUT),
                AccessibilityReadResult.Rejected(ReadRejection.BUSY, captureStage = CaptureStage.PLATFORM_INTERVAL),
                AccessibilityReadResult.Rejected(ReadRejection.BUSY, captureStage = CaptureStage.PLATFORM_IN_FLIGHT),
                AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR,
                    captureStage = CaptureStage.PLATFORM_CALLBACK, screenshotErrorCode = 3)
            )
            failures.forEach { failure ->
                source.captureCall = { failure }
                assertEquals(failure, runtime.capturePage(lease, page, region))
            }
            val reports = facts.filter { it.reason?.startsWith("BUSINESS_CAPTURE_") == true }
            assertEquals(6, reports.size)
            assertEquals(listOf(RuntimeFactNature.NORMAL, RuntimeFactNature.NORMAL,
                RuntimeFactNature.ANOMALY, RuntimeFactNature.NORMAL, RuntimeFactNature.NORMAL,
                RuntimeFactNature.ANOMALY), reports.map { it.nature })
            assertEquals("BUSINESS_CAPTURE_PLATFORM_TIMEOUT_PLATFORM_ERROR", reports[2].reason)
            assertEquals("BUSINESS_CAPTURE_PLATFORM_INTERVAL_BUSY", reports[3].reason)
            assertEquals("BUSINESS_CAPTURE_PLATFORM_IN_FLIGHT_BUSY", reports[4].reason)
            assertEquals("BUSINESS_CAPTURE_PLATFORM_CALLBACK_PLATFORM_ERROR_CODE_3", reports.last().reason)
            assertTrue(reports.all { it.pageVersion == page.version && it.kind == RuntimeFactKind.PAGE_ISSUE })
        }
    }

    @Test fun explicitFaultSceneCapturesChangedRevisionWithoutClaimingOriginalPage() {
        val source = RuntimePageObservationTest.Source()
        val facts = CopyOnWriteArrayList<RuntimeFact>()
        PublicRuntimeImpl(source).use { runtime ->
            runtime.installRuntimeFactSink { facts += it }
            val business = Business("fault-scene")
            runtime.register(business)
            runtime.start()
            await { installedPage(runtime) != null }
            val lease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            assertTrue(facts.filter { it.kind in setOf(RuntimeFactKind.STARTED, RuntimeFactKind.PAGE_AVAILABLE, RuntimeFactKind.ADMISSION) }
                .all { it.faultContext == null })
            runtime.reportPageFact(lease.copy(), "PAGE_MATCH_UNCONFIRMED", RuntimeFactNature.FAULT)
            assertTrue(facts.none { it.kind == RuntimeFactKind.PAGE_FAULT })
            var called = 0
            source.captureCall = { guard ->
                called++
                assertTrue(guard())
                AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR)
            }
            // Declaring a fault does not synchronously capture or acquire business approval.
            assertEquals(0, called)
            runtime.reportPageFact(lease, "PAGE_MATCH_UNCONFIRMED", RuntimeFactNature.FAULT)
            val fact = facts.last { it.kind == RuntimeFactKind.PAGE_FAULT }
            assertEquals(lease.generation.value, fact.generation)
            val scene = source.readFaultScreenshot(requireNotNull(fact.faultContext))
            assertEquals(source.window, scene.window)
            assertEquals(fact.pageVersion, scene.pageVersion)
            assertNotNull(fact.pageSnapshot)
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR), scene.screenshot)
            assertEquals(1, called)
            runtime.reportPageFact(lease, "RETURN_CONTROL_UNAVAILABLE", RuntimeFactNature.FAULT)
            val next = requireNotNull(facts.last { it.kind == RuntimeFactKind.PAGE_FAULT }.faultContext)
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            val later = source.readFaultScreenshot(next)
            assertEquals(source.window, later.window)
            assertNotNull(later.window)
            assertNull(later.pageVersion)
            assertEquals(source.state.windowRevision, later.capturedRevision)
            assertEquals(AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR), later.screenshot)
            assertEquals(2, called)
            runtime.reportPageFact(lease, "RETURN_CONTROL_UNAVAILABLE", RuntimeFactNature.FAULT)
            val beforeStop = requireNotNull(facts.last { it.kind == RuntimeFactKind.PAGE_FAULT }.faultContext)
            runtime.stop()
            // Stopping changes write authority, not the ability to observe.
            assertEquals(source.window, source.readFaultScreenshot(beforeStop).window)
            assertEquals(source.window, source.readFaultScreenshot(
                com.freedom.accessibility.api.AccessibilityFaultContext(occurredAtNanos = System.nanoTime())).window)
            val count = facts.count { it.kind == RuntimeFactKind.PAGE_FAULT }
            runtime.reportPageFact(lease, "PAGE_MATCH_UNCONFIRMED", RuntimeFactNature.FAULT)
            assertEquals(count + 1, facts.count { it.kind == RuntimeFactKind.PAGE_FAULT })
            val late = facts.last { it.kind == RuntimeFactKind.PAGE_FAULT }
            assertEquals(lease.rootTaskId, late.taskId)
            assertEquals(lease.generation.value, late.generation)
            assertNotNull(late.faultContext)
            assertNull(late.faultContext?.pageVersion)
            assertEquals(source.window, source.readFaultScreenshot(requireNotNull(late.faultContext)).window)
            runtime.reportPageFact(lease.copy(), "PAGE_MATCH_UNCONFIRMED", RuntimeFactNature.FAULT)
            assertEquals(count + 1, facts.count { it.kind == RuntimeFactKind.PAGE_FAULT })
            assertTrue(facts.filter { it.kind == RuntimeFactKind.STOPPED }.all { it.faultContext == null })
        }
    }

    @Test fun coordinatesComeFromCurrentBoundHostAndRejectStaleOrCopiedEvidence() {
        val source = RuntimePageObservationTest.Source()
        PublicRuntimeImpl(source).use { runtime ->
            val business = Business("coordinates")
            runtime.register(business); runtime.start()
            await { installedPage(runtime) != null }
            val lease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val coordinates = GestureCoordinateContext(0, 100, 100, 1f, 0)
            val engine = object : GestureApi {
                override fun coordinates() = coordinates
                override fun submit(request: GestureIntentRequest, callback: GestureListener) = false
                override fun cancel(id: String) = false
                override fun close() = Unit
            }
            runtime.bindGestureHost(source.state.connectionGeneration, engine).use {
                val page = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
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
            await { installedPage(runtime) != null }
            val lease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            val page = checkNotNull(pageOrNull(runtime.requestPage(lease, PageDemand.Existing)))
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
                assertEquals(AccessibilityReadResult.Rejected(ReadRejection.BUSY), runtime.observePage())
                assertEquals(1, writes.get())
            } finally {
                drain.countDown()
                writing.join(6000)
            }
            assertTrue(finished.await(1, java.util.concurrent.TimeUnit.SECONDS))
            assertEquals(EditorOutcome.Accepted, result.get())
            await { installedPage(runtime)?.let { it.generation != lease.generation.value } == true }
            val nextLease = (runtime.requestAdmission(business.id) as Admission.Granted).lease
            assertTrue(runtime.isCurrent(nextLease))
            assertFalse(runtime.isCurrent(lease))
            assertEquals(1, writes.get())
        }
    }

}
