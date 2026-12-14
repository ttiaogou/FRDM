package com.freedom.accessibility

import com.freedom.accessibility.api.*
import com.freedom.accessibility.event.AccessibilityEventDispatcher
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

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
}
