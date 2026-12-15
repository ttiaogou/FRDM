package com.freedom.accessibility

import com.freedom.accessibility.api.*
import com.freedom.accessibility.event.AccessibilityEventDispatcher
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class AccessibilityEventDispatcherTest {
    private fun event(sequence: Long, type: Int = 32, window: Int = 4) =
        NormalizedAccessibilityEvent(type, "target.app", window, 1000 + sequence, sequence, 1, 1, 1)

    private fun observer(action: (NormalizedAccessibilityEvent) -> Unit) = object : AccessibilityObserver {
        override fun onEvent(event: NormalizedAccessibilityEvent) = action(event)
    }

    private fun await(latch: CountDownLatch) = assertTrue("worker timeout", latch.await(3, TimeUnit.SECONDS))
    private fun next(queue: LinkedBlockingQueue<Long>): Long =
        checkNotNull(queue.poll(3, TimeUnit.SECONDS)) { "missing event" }

    @Test fun duplicateContentEventsAreCoalescedPerWindowAndGeneration() {
        val received = LinkedBlockingQueue<Long>()
        val dispatcher = AccessibilityEventDispatcher()
        dispatcher.open()
        try {
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            checkNotNull(dispatcher.subscribe(observer {
                if (it.sequence == 0L) { entered.countDown(); await(release) }
                else received.add(it.sequence)
            }))
            dispatcher.dispatch(event(0))
            await(entered)
            val first = event(1, 2048)
            dispatcher.dispatch(first)
            dispatcher.dispatch(first.copy(sequence = 2, eventTimeMillis = 1050))
            dispatcher.dispatch(first.copy(sequence = 3, eventTimeMillis = 1051, windowId = 5))
            dispatcher.dispatch(first.copy(sequence = 4, eventTimeMillis = 1052, windowId = 5,
                configurationGeneration = 2))
            dispatcher.dispatch(event(5))
            release.countDown()
            assertEquals(listOf(2L, 3L, 4L, 5L), List(4) { next(received) })
            assertEquals(1L, dispatcher.stats().coalesced)
        } finally { dispatcher.close() }
    }

    @Test fun deliveredContentDoesNotSuppressTheLastNewRevision() {
        val received = LinkedBlockingQueue<NormalizedAccessibilityEvent>()
        val dispatcher = AccessibilityEventDispatcher()
        dispatcher.open()
        try {
            checkNotNull(dispatcher.subscribe(observer { received.add(it) }))
            val first = event(1, 2048).copy(windowRevision = 1)
            dispatcher.dispatch(first)
            assertEquals(1L, checkNotNull(received.poll(3, TimeUnit.SECONDS)).windowRevision)
            dispatcher.dispatch(first.copy(sequence = 2, eventTimeMillis = 1050, windowRevision = 2))
            assertEquals(2L, checkNotNull(received.poll(3, TimeUnit.SECONDS)).windowRevision)
            assertEquals(0L, dispatcher.stats().coalesced)
        } finally { dispatcher.close() }
    }

    @Test fun fullContentQueueRetainsLatestRevisionWithoutEvictingTopology() {
        val dispatcher = AccessibilityEventDispatcher(capacity = 2)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val received = LinkedBlockingQueue<Long>()
        dispatcher.open()
        try {
            checkNotNull(dispatcher.subscribe(observer {
                if (it.sequence == 0L) { entered.countDown(); await(release) }
                else received.add(it.sequence)
            }))
            dispatcher.dispatch(event(0))
            await(entered)
            dispatcher.dispatch(event(1))
            dispatcher.dispatch(event(2, 2048, 4).copy(windowRevision = 2))
            dispatcher.dispatch(event(3, 2048, 5).copy(windowRevision = 3))
            assertEquals(1L, dispatcher.stats().overflowContent)
            release.countDown()
            assertEquals(listOf(1L, 3L), List(2) { next(received) })
        } finally { release.countDown(); dispatcher.close() }
    }

    @Test fun windowEventsAreNeverCoalescedAsContentNoise() {
        val received = LinkedBlockingQueue<Long>()
        val dispatcher = AccessibilityEventDispatcher()
        dispatcher.open()
        try {
            val observed = LinkedBlockingQueue<NormalizedAccessibilityEvent>()
            checkNotNull(dispatcher.subscribe(observer { received.add(it.sequence); observed.add(it) }))
            dispatcher.dispatch(event(1))
            dispatcher.dispatch(event(2))
            val topology = event(3, 4194304).copy(sourcePackage = null, windowId = -1,
                invalidationOnly = true, windowRevision = 3)
            dispatcher.dispatch(topology)
            dispatcher.dispatch(event(4, 4194304).copy(sourcePackage = null, windowId = -1, invalidationOnly = true))
            assertEquals(listOf(1L, 2L, 3L, 4L), List(4) { next(received) })
            assertTrue(List(4) { checkNotNull(observed.poll(3, TimeUnit.SECONDS)) }.none { it.repeatedObservation })
            dispatcher.dispatch(topology.copy(sequence = 5, windowRevision = 5))
            dispatcher.dispatch(topology.copy(sequence = 6, windowRevision = 6))
            assertEquals(listOf(5L, 6L), List(2) { next(received) })
            val first = checkNotNull(observed.poll(3, TimeUnit.SECONDS))
            val second = checkNotNull(observed.poll(3, TimeUnit.SECONDS))
            assertFalse(first.repeatedObservation)
            assertTrue(second.repeatedObservation)
            assertEquals(6L, second.windowRevision)
            assertEquals(0L, dispatcher.stats().coalesced)
        } finally { dispatcher.close() }
    }

    @Test fun staleEventIsNotDeliveredAndReconfigurationStopsRemainingObservers() {
        val received = LinkedBlockingQueue<Long>()
        val fastReceived = LinkedBlockingQueue<Long>()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val invalidated = CountDownLatch(1)
        val valid = AtomicBoolean(true)
        val dispatcher = AccessibilityEventDispatcher()
        dispatcher.open()
        try {
            checkNotNull(dispatcher.subscribe(observer {
                if (it.sequence == 0L) { entered.countDown(); await(release) }
                else received.add(it.sequence)
            }))
            checkNotNull(dispatcher.subscribe(observer {
                if (it.sequence != 0L) fastReceived.add(it.sequence)
                if (it.sequence == 2L) { valid.set(false); invalidated.countDown() }
            }))
            dispatcher.dispatch(event(0))
            await(entered)
            dispatcher.dispatch(event(1)) { false }
            dispatcher.dispatch(event(2)) { valid.get() }
            await(invalidated)
            dispatcher.dispatch(event(3))
            release.countDown()
            assertEquals(3L, next(received))
            assertEquals(listOf(2L, 3L), List(2) { next(fastReceived) })
            assertTrue(dispatcher.stats().staleDiscarded >= 3)
        } finally { release.countDown(); dispatcher.close() }
    }

    @Test fun slowObserverCannotBlockAnotherAndOverflowPrefersWindowEvents() {
        for (reportOverflow in listOf(false, true)) {
            val dispatcher = AccessibilityEventDispatcher(capacity = 2)
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            val slow = LinkedBlockingQueue<Long>()
            val fast = LinkedBlockingQueue<Long>()
            dispatcher.open()
            try {
                checkNotNull(dispatcher.subscribe(observer {
                    if (it.sequence == 1L) { entered.countDown(); await(release) }
                    slow.add(it.sequence)
                }))
                checkNotNull(dispatcher.subscribe(observer { fast.add(it.sequence) }))
                dispatcher.dispatch(event(1))
                await(entered)
                assertEquals(1L, next(fast))
                for (i in 2L..6L) {
                    val overflow = dispatcher.dispatch(event(i, if (i <= 3L) 2048 else 32, i.toInt()),
                        reportOverflow = reportOverflow)
                    if (reportOverflow && i == 4L) {
                        assertEquals(1L, checkNotNull(overflow).overflowContent)
                    } else {
                        assertNull(overflow)
                    }
                    assertEquals(i, next(fast))
                }
                val stats = dispatcher.stats()
                assertEquals(2, stats.pending)
                assertEquals(2L, stats.overflowContent)
                assertEquals(1L, stats.overflowWindow)
                release.countDown()
                assertEquals(listOf(1L, 4L, 5L), List(3) { next(slow) })
            } finally { release.countDown(); dispatcher.close() }
        }
    }

    @Test fun canceledRunningObserverKeepsCapacityUntilItsWorkerExits() {
        val dispatcher = AccessibilityEventDispatcher(maxSubscribers = 1)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        dispatcher.open()
        try {
            val subscription = checkNotNull(dispatcher.subscribe(observer {
                entered.countDown()
                while (release.count > 0) {
                    try { release.await() } catch (_: InterruptedException) { /* hostile slow consumer */ }
                }
            }))
            dispatcher.dispatch(event(1))
            await(entered)
            assertNull(dispatcher.subscribe(observer {}))
            subscription.close()
            assertNull(dispatcher.subscribe(observer {}))
            release.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            var replacement: AutoCloseable? = null
            while (replacement == null && System.nanoTime() < deadline) {
                replacement = dispatcher.subscribe(observer {})
                if (replacement == null) Thread.sleep(5)
            }
            checkNotNull(replacement).close()
        } finally { release.countDown(); dispatcher.close() }
    }

    @Test fun observerExceptionIsCountedAndDoesNotEndDelivery() {
        val dispatcher = AccessibilityEventDispatcher()
        val received = LinkedBlockingQueue<Long>()
        dispatcher.open()
        try {
            checkNotNull(dispatcher.subscribe(observer {
                if (it.sequence == 1L) error("test consumer failure")
                received.add(it.sequence)
            }))
            dispatcher.dispatch(event(1))
            dispatcher.dispatch(event(2))
            assertEquals(2L, next(received))
            assertEquals(1L, dispatcher.stats().observerFailures)
        } finally { dispatcher.close() }
    }

    @Test fun noSubscriberHistoryAndConfigurationDiscardRemainBounded() {
        val dispatcher = AccessibilityEventDispatcher(capacity = 3)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val received = LinkedBlockingQueue<Long>()
        dispatcher.open()
        try {
            repeat(100) { dispatcher.dispatch(event(it.toLong())) }
            assertEquals(0, dispatcher.stats().pending)
            checkNotNull(dispatcher.subscribe(observer {
                if (it.sequence == 100L) { entered.countDown(); await(release) }
                received.add(it.sequence)
            }))
            dispatcher.dispatch(event(100))
            await(entered)
            dispatcher.dispatch(event(101))
            dispatcher.dispatch(event(102))
            dispatcher.discardPending()
            assertEquals(0, dispatcher.stats().pending)
            assertEquals(2L, dispatcher.stats().staleDiscarded)
            dispatcher.dispatch(event(103))
            release.countDown()
            assertEquals(listOf(100L, 103L), List(2) { next(received) })
        } finally { release.countDown(); dispatcher.close() }
    }

    @Test fun retiringSubscriptionStillCountsAgainstCapacityAcrossReconnect() {
        val dispatcher = AccessibilityEventDispatcher(maxSubscribers = 1)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        dispatcher.open()
        try {
            checkNotNull(dispatcher.subscribe(observer {
                entered.countDown()
                while (release.count > 0) {
                    try { release.await() } catch (_: InterruptedException) { }
                }
            }))
            dispatcher.dispatch(event(1))
            await(entered)
            dispatcher.close()
            dispatcher.open()
            assertNull(dispatcher.subscribe(observer {}))
            release.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            var replacement: AutoCloseable? = null
            while (replacement == null && System.nanoTime() < deadline) {
                replacement = dispatcher.subscribe(observer {})
                if (replacement == null) Thread.sleep(5)
            }
            checkNotNull(replacement).close()
        } finally { release.countDown(); dispatcher.close() }
    }

    private fun factStatus(revision: Long = 1L) = AccessibilityStatus(
        AccessibilityAuthorization.GRANTED, true, true, 0,
        AccessibilityTarget("target.app"), 1, 1, true, revision, 1)

    private fun factPage(status: AccessibilityStatus, version: Long): PageSnapshot {
        val window = WindowSnapshot(4, "target.app", 1, ScreenBounds(0, 0, 720, 1600), true, true)
        val nodes = NodeSnapshot(null, null, null, null, window.bounds, true, false, emptyList(), false)
        return PageSnapshot(window, nodes, version, 100, status, status)
    }

    @Test fun factsUseOneSampleForIndependentObserversAndRefreshOnRevision() {
        val dispatcher = AccessibilityEventDispatcher()
        val status = AtomicReference(factStatus())
        val reads = AtomicInteger()
        val first = LinkedBlockingQueue<AccessibilityReadResult<PageSnapshot>>()
        val second = LinkedBlockingQueue<AccessibilityReadResult<PageSnapshot>>()
        fun request() = dispatcher.requestFact(status::get, {
            AccessibilityReadResult.Success(factPage(status.get(), reads.incrementAndGet().toLong()))
        }, { true })
        dispatcher.open()
        try {
            request()
            assertEquals(0, reads.get())
            checkNotNull(dispatcher.subscribePageFacts(PageFactObserver { first.add(it) }))
            request()
            val a = checkNotNull(first.poll(3, TimeUnit.SECONDS))
            checkNotNull(dispatcher.subscribePageFacts(PageFactObserver { second.add(it) }))
            request()
            assertSame(a, second.poll(3, TimeUnit.SECONDS))
            assertEquals(1, reads.get())
            status.set(factStatus(2))
            request()
            val b = checkNotNull(first.poll(3, TimeUnit.SECONDS))
            assertSame(b, second.poll(3, TimeUnit.SECONDS))
            assertEquals(2, reads.get())
            assertEquals(2L, (b as AccessibilityReadResult.Success).value.version)
        } finally { dispatcher.close() }
    }

    @Test fun factBusyWaitsForPhysicalAvailabilityAndKeepsNewestDemand() {
        val dispatcher = AccessibilityEventDispatcher()
        val status = AtomicReference(factStatus())
        val reads = AtomicInteger()
        val idle = AtomicBoolean(false)
        val received = LinkedBlockingQueue<AccessibilityReadResult<PageSnapshot>>()
        fun request() = dispatcher.requestFact(status::get, {
            reads.incrementAndGet()
            if (!idle.get()) AccessibilityReadResult.Rejected(ReadRejection.BUSY)
            else AccessibilityReadResult.Success(factPage(status.get(), 1))
        }, idle::get)
        dispatcher.open()
        try {
            checkNotNull(dispatcher.subscribePageFacts(PageFactObserver { received.add(it) }))
            request()
            assertEquals(ReadRejection.BUSY,
                (received.poll(3, TimeUnit.SECONDS) as AccessibilityReadResult.Rejected).reason)
            status.set(factStatus(2))
            request()
            status.set(factStatus(3))
            request()
            assertEquals(1, reads.get())
            idle.set(true)
            dispatcher.observationAvailable()
            val page = (received.poll(3, TimeUnit.SECONDS) as AccessibilityReadResult.Success).value
            assertEquals(3L, page.finishedStatus.windowRevision)
            assertEquals(2, reads.get())
        } finally { dispatcher.close() }
    }

    @Test fun queuedFactCannotRemainValidAfterRevisionChanges() {
        val dispatcher = AccessibilityEventDispatcher()
        val status = AtomicReference(factStatus())
        val reads = AtomicInteger()
        val firstEntered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val fast = LinkedBlockingQueue<AccessibilityReadResult<PageSnapshot>>()
        val slow = LinkedBlockingQueue<AccessibilityReadResult<PageSnapshot>>()
        fun request() = dispatcher.requestFact(status::get, {
            AccessibilityReadResult.Success(factPage(status.get(), reads.incrementAndGet().toLong()))
        }, { true })
        dispatcher.open()
        try {
            checkNotNull(dispatcher.subscribePageFacts(PageFactObserver {
                if (firstEntered.count > 0) { firstEntered.countDown(); await(release) }
                else slow.add(it)
            }))
            checkNotNull(dispatcher.subscribePageFacts(PageFactObserver { fast.add(it) }))
            request()
            await(firstEntered)
            checkNotNull(fast.poll(3, TimeUnit.SECONDS))
            status.set(factStatus(2))
            request()
            checkNotNull(fast.poll(3, TimeUnit.SECONDS))
            status.set(factStatus(3))
            release.countDown()
            assertEquals(ReadRejection.STALE,
                (slow.poll(3, TimeUnit.SECONDS) as AccessibilityReadResult.Rejected).reason)
        } finally { release.countDown(); dispatcher.close() }
    }

    @Test fun closedFactSubscriptionCannotPublishIntoNewSourceEpoch() {
        val dispatcher = AccessibilityEventDispatcher()
        val status = AtomicReference(factStatus())
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val old = LinkedBlockingQueue<AccessibilityReadResult<PageSnapshot>>()
        val next = LinkedBlockingQueue<AccessibilityReadResult<PageSnapshot>>()
        dispatcher.open()
        try {
            val subscription = checkNotNull(dispatcher.subscribePageFacts(PageFactObserver { old.add(it) }))
            dispatcher.requestFact(status::get, {
                started.countDown(); await(release)
                AccessibilityReadResult.Success(factPage(status.get(), 1))
            }, { true })
            await(started)
            subscription.close()
            checkNotNull(dispatcher.subscribePageFacts(PageFactObserver { next.add(it) }))
            dispatcher.requestFact(status::get, {
                AccessibilityReadResult.Success(factPage(status.get(), 2))
            }, { true })
            release.countDown()
            val page = (next.poll(3, TimeUnit.SECONDS) as AccessibilityReadResult.Success).value
            assertEquals(2L, page.version)
            assertTrue(old.isEmpty())
        } finally { release.countDown(); dispatcher.close() }
    }

    @Test fun independentCurrentReadReplacesOlderFactWithoutAnotherPhysicalSample() {
        val dispatcher = AccessibilityEventDispatcher()
        val status = AtomicReference(factStatus())
        val received = LinkedBlockingQueue<AccessibilityReadResult<PageSnapshot>>()
        val reads = AtomicInteger()
        fun request() = dispatcher.requestFact(status::get, {
            reads.incrementAndGet()
            AccessibilityReadResult.Success(factPage(status.get(), 1))
        }, { true })
        dispatcher.open()
        try {
            checkNotNull(dispatcher.subscribePageFacts(PageFactObserver { received.add(it) }))
            request()
            assertEquals(1L, (received.poll(3, TimeUnit.SECONDS) as AccessibilityReadResult.Success).value.version)
            val epoch = checkNotNull(dispatcher.readEpoch())
            val fresh = AccessibilityReadResult.Success(factPage(status.get(), 3))
            dispatcher.publishRead(epoch, fresh, status::get)
            assertSame(fresh, received.poll(3, TimeUnit.SECONDS))
            dispatcher.publishRead(epoch, AccessibilityReadResult.Success(factPage(status.get(), 2)), status::get)
            val next = LinkedBlockingQueue<AccessibilityReadResult<PageSnapshot>>()
            checkNotNull(dispatcher.subscribePageFacts(PageFactObserver { next.add(it) }))
            request()
            assertSame(fresh, next.poll(3, TimeUnit.SECONDS))
            assertEquals(1, reads.get())
            assertTrue(received.isEmpty())
        } finally { dispatcher.close() }
    }

    @Test fun newerVersionDemandUsesSameFactSourceAndCoalescesWithPageEvents() {
        val dispatcher = AccessibilityEventDispatcher()
        val status = AtomicReference(factStatus())
        val received = LinkedBlockingQueue<AccessibilityReadResult<PageSnapshot>>()
        val reads = AtomicInteger()
        val secondEntered = CountDownLatch(1)
        val release = CountDownLatch(1)
        fun request(after: Long = -1L) = dispatcher.requestFact(status::get, {
            val version = reads.incrementAndGet().toLong()
            if (version == 2L) {
                secondEntered.countDown()
                await(release)
            }
            AccessibilityReadResult.Success(factPage(status.get(), version))
        }, { true }, after)
        dispatcher.open()
        try {
            checkNotNull(dispatcher.subscribePageFacts(PageFactObserver { received.add(it) }))
            request()
            val first = (received.poll(3, TimeUnit.SECONDS) as AccessibilityReadResult.Success).value
            assertEquals(1L, first.version)
            request(first.version)
            await(secondEntered)
            // A normal event or repeated demand cannot erase the requested version
            // or cause another collection after this independent sample satisfies it.
            request()
            request(first.version)
            request()
            release.countDown()
            val second = checkNotNull(received.poll(3, TimeUnit.SECONDS))
            assertEquals(2L, (second as AccessibilityReadResult.Success).value.version)
            val other = LinkedBlockingQueue<AccessibilityReadResult<PageSnapshot>>()
            checkNotNull(dispatcher.subscribePageFacts(PageFactObserver { other.add(it) }))
            request()
            assertSame(second, other.poll(3, TimeUnit.SECONDS))
            assertEquals(2, reads.get())
            assertTrue(received.isEmpty())
        } finally { release.countDown(); dispatcher.close() }
    }

    @Test fun synchronousConsumerUsesSamePublicationAndRequiresActualCaptureTimeForIndependentProof() {
        val dispatcher = AccessibilityEventDispatcher()
        val status = AtomicReference(factStatus())
        val delivered = LinkedBlockingQueue<AccessibilityReadResult<PageSnapshot>>()
        val reads = AtomicInteger()
        fun request(after: Long = -1L, notBefore: Long = -1L) = dispatcher.requestFact(status::get, {
            val version = reads.incrementAndGet().toLong()
            AccessibilityReadResult.Success(factPage(status.get(), version).copy(capturedAtMillis = version * 100L))
        }, { true }, after, notBefore)
        dispatcher.open()
        try {
            checkNotNull(dispatcher.subscribePageFacts(PageFactObserver { delivered.add(it) }))
            request()
            val first = checkNotNull(delivered.poll(3, TimeUnit.SECONDS))
            assertSame(first, dispatcher.receiveFact(-1, -1, status::get, { error("Current fact already supplied") }))
            assertEquals(1, reads.get())
            val second = dispatcher.receiveFact(0, 200, status::get, { request(0, 200) })
            assertEquals(2L, (second as AccessibilityReadResult.Success).value.version)
            assertSame(second, delivered.poll(3, TimeUnit.SECONDS))
            assertEquals(2, reads.get())
            assertSame(second, dispatcher.receiveFact(1, 200, status::get, { error("New evidence already supplied") }))
        } finally { dispatcher.close() }
    }


    @Test fun closingLastFactObserverInvalidatesWaitingChildAndItsLateDemand() {
        val dispatcher = AccessibilityEventDispatcher()
        val status = AtomicReference(factStatus())
        val delivered = LinkedBlockingQueue<AccessibilityReadResult<PageSnapshot>>()
        val next = LinkedBlockingQueue<AccessibilityReadResult<PageSnapshot>>()
        val result = LinkedBlockingQueue<AccessibilityReadResult<PageSnapshot>>()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val oldReads = AtomicInteger()
        dispatcher.open()
        try {
            val subscription = checkNotNull(dispatcher.subscribePageFacts(PageFactObserver { delivered.add(it) }))
            dispatcher.requestFact(status::get, {
                AccessibilityReadResult.Success(factPage(status.get(), 1))
            }, { true })
            checkNotNull(delivered.poll(3, TimeUnit.SECONDS))
            Thread({
                result.add(dispatcher.receiveFact(1, -1, status::get, { epoch ->
                    entered.countDown()
                    await(release)
                    dispatcher.requestFact(status::get, {
                        oldReads.incrementAndGet()
                        AccessibilityReadResult.Success(factPage(status.get(), 9))
                    }, { true }, 1, expectedEpoch = epoch)
                }))
            }, "old-fact-consumer-test").apply { isDaemon = true; start() }
            await(entered)
            subscription.close()
            checkNotNull(dispatcher.subscribePageFacts(PageFactObserver { next.add(it) }))
            dispatcher.requestFact(status::get, {
                AccessibilityReadResult.Success(factPage(status.get(), 2))
            }, { true })
            assertEquals(2L, (next.poll(3, TimeUnit.SECONDS) as AccessibilityReadResult.Success).value.version)
            release.countDown()
            assertEquals(ReadRejection.STALE,
                (result.poll(3, TimeUnit.SECONDS) as AccessibilityReadResult.Rejected).reason)
            dispatcher.requestFact(status::get, {
                AccessibilityReadResult.Success(factPage(status.get(), 3))
            }, { true }, 2)
            assertEquals(3L, (next.poll(3, TimeUnit.SECONDS) as AccessibilityReadResult.Success).value.version)
            assertEquals(0, oldReads.get())
        } finally { release.countDown(); dispatcher.close() }
    }

}
