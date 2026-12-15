package com.freedom.accessibility.event

import android.view.accessibility.AccessibilityEvent
import com.freedom.accessibility.api.AccessibilityObserver
import com.freedom.accessibility.api.EventDeliveryStats
import com.freedom.accessibility.api.NormalizedAccessibilityEvent
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.AccessibilityStatus
import com.freedom.accessibility.api.PageSnapshot
import com.freedom.accessibility.api.PageFactObserver
import com.freedom.accessibility.api.ReadRejection
import java.util.ArrayDeque
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * One bounded mailbox and one serial worker per subscription. No consumer is called on the
 * Android callback thread or under the mailbox lock. Retiring workers retain their slot until
 * exit, so even a consumer ignoring interruption cannot create unbounded replacement workers.
 */
internal class AccessibilityEventDispatcher(
    private val capacity: Int = 64,
    private val maxSubscribers: Int = 8,
    private val duplicateWindowMillis: Long = 100L
) {
    init {
        require(capacity > 0 && maxSubscribers > 0 && duplicateWindowMillis >= 0)
    }

    private sealed interface Delivery

    private data class Pending(
        val event: NormalizedAccessibilityEvent,
        val isCurrent: () -> Boolean
    ) : Delivery

    private class FactDelivery(
        val result: AccessibilityReadResult<PageSnapshot>,
        val scope: AccessibilityStatus,
        val status: () -> AccessibilityStatus
    ) : Delivery {
        val version: Long? get() = when (result) {
            is AccessibilityReadResult.Success -> result.value.version
            is AccessibilityReadResult.Partial -> result.value.version
            is AccessibilityReadResult.Rejected -> null
        }
        private val page: PageSnapshot? get() = when (result) {
            is AccessibilityReadResult.Success -> result.value
            is AccessibilityReadResult.Partial -> result.value
            is AccessibilityReadResult.Rejected -> null
        }
        fun satisfies(afterVersion: Long, notBefore: Long, now: AccessibilityStatus): Boolean =
            page?.let { it.version > afterVersion && it.capturedAtMillis >= notBefore && it.isCurrent(now) } == true

        fun currentResult(): AccessibilityReadResult<PageSnapshot> {
            val now = status()
            if (scope == now) return result
            // Existing detached partial evidence is read-only, never a current page.
            val partial = result as? AccessibilityReadResult.Partial ?: return AccessibilityReadResult.Rejected(ReadRejection.STALE)
            return if (partial.value.partialReason == partial.reason && partial.reason.isLocalTreeLimitation() &&
                partial.value.sampledRevisionsUnchanged &&
                partial.value.finishedStatus.copy(windowRevision = now.windowRevision,
                    windowTopologyRevision = now.windowTopologyRevision) == now &&
                now.authorization == com.freedom.accessibility.api.AccessibilityAuthorization.GRANTED &&
                now.bound && now.initialized && now.configurationApplied) result
            else AccessibilityReadResult.Rejected(ReadRejection.STALE)
        }
    }

    private data class FactRequest(
        val epoch: Long,
        val status: () -> AccessibilityStatus,
        val read: () -> AccessibilityReadResult<PageSnapshot>,
        val observationIdle: () -> Boolean,
        val afterVersion: Long,
        val notBefore: Long
    )

    private class Slot(
        val observer: AccessibilityObserver? = null,
        val factObserver: PageFactObserver? = null
    ) {
        val queue = ArrayDeque<Delivery>()
        var lastOfferedFact: FactDelivery? = null
        var closed = false
        lateinit var worker: Thread
    }

    private data class EventKey(
        val type: Int,
        val packageName: String?,
        val windowId: Int,
        val changes: Int,
        val connectionGeneration: Long,
        val configurationGeneration: Long
    )

    private val lock = java.lang.Object()
    private val slots = ArrayList<Slot>()
    private var accepting = false
    private var coalesced = 0L
    private var overflowContent = 0L
    private var overflowWindow = 0L
    private var staleDiscarded = 0L
    private var observerFailures = 0L

    // One physical fact producer, one replaceable request, one current result.
    // The existing subscriber workers isolate consumers; no business/task state here.
    private var factEpoch = 0L
    private var factPending: FactRequest? = null
    private var factBlocked = false
    private var factScheduled = false
    private var latestFact: FactDelivery? = null
    private var receivingFacts = 0
    private val factWorker = ThreadPoolExecutor(0, 1, 1L, TimeUnit.SECONDS,
        ArrayBlockingQueue<Runnable>(1)) { task ->
        Thread(task, "freedom-accessibility-facts").apply { isDaemon = true }
    }

    private fun hasFactSubscribersLocked() = accepting &&
        (receivingFacts > 0 || slots.any { !it.closed && it.factObserver != null })

    fun hasFactSubscribers(): Boolean = synchronized(lock) { hasFactSubscribersLocked() }

    private fun resetFactsLocked() {
        factEpoch++
        factPending = null
        factBlocked = false
        latestFact = null
        slots.forEach { it.lastOfferedFact = null }
        lock.notifyAll()
    }

    /** First sample, actual page change or an unsatisfied newer-version requirement.
     * All use the same source worker, pending request and subscriber delivery. */
    fun requestFact(
        status: () -> AccessibilityStatus,
        read: () -> AccessibilityReadResult<PageSnapshot>,
        observationIdle: () -> Boolean,
        afterVersion: Long = -1L,
        notBefore: Long = -1L,
        expectedEpoch: Long? = null
    ) = synchronized(lock) {
        if (!hasFactSubscribersLocked() || expectedEpoch != null && expectedEpoch != factEpoch) return@synchronized
        val required = maxOf(afterVersion, factPending?.afterVersion ?: -1L)
        val capture = maxOf(notBefore, factPending?.notBefore ?: -1L)
        factPending = FactRequest(factEpoch, status, read, observationIdle, required, capture)
        scheduleFactLocked()
    }

    /** The existing publication is also consumable by synchronous child calls.
     * No extra worker, queue, or physical read belongs to the consumer. */
    fun receiveFact(afterVersion: Long, notBefore: Long, status: () -> AccessibilityStatus,
                    request: (Long) -> Unit, waitMillis: Long = 1500L): AccessibilityReadResult<PageSnapshot> {
        val epoch: Long
        val initial: FactDelivery?
        synchronized(lock) {
            if (!accepting) return AccessibilityReadResult.Rejected(ReadRejection.DISCONNECTED)
            val retained = latestFact
            if (retained != null && retained.satisfies(afterVersion, notBefore, status())) return retained.currentResult()
            if (slots.size + receivingFacts >= maxSubscribers)
                return AccessibilityReadResult.Rejected(ReadRejection.SUBSCRIBER_LIMIT)
            receivingFacts++
            epoch = factEpoch
            initial = retained
        }
        try {
            request(epoch)
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(waitMillis)
            return synchronized(lock) {
                while (accepting && epoch == factEpoch) {
                    val fact = latestFact
                    if (fact != null) {
                        if (fact.satisfies(afterVersion, notBefore, status())) return@synchronized fact.currentResult()
                        if (fact !== initial) {
                            val result = fact.currentResult()
                            if (result is AccessibilityReadResult.Rejected) return@synchronized result
                            if (result is AccessibilityReadResult.Partial &&
                                result.value.version > afterVersion && result.value.capturedAtMillis >= notBefore)
                                return@synchronized result
                        }
                    }
                    val left = deadline - System.nanoTime()
                    if (left <= 0L) return@synchronized AccessibilityReadResult.Rejected(
                        ReadRejection.BUDGET_TIME, queryStage = "WAIT_DEADLINE")
                    TimeUnit.NANOSECONDS.timedWait(lock, left)
                }
                AccessibilityReadResult.Rejected(ReadRejection.STALE)
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return AccessibilityReadResult.Rejected(ReadRejection.STALE, queryStage = "WAIT_INTERRUPTED")
        } finally {
            synchronized(lock) {
                receivingFacts--
                if (!hasFactSubscribersLocked()) resetFactsLocked()
            }
        }
    }

    /** The actual observation lane releases its physical occupation. Not a timer or retry queue. */
    fun observationAvailable() = synchronized(lock) {
        if (factBlocked) {
            factBlocked = false
            scheduleFactLocked()
        }
    }

    private fun scheduleFactLocked() {
        if (factScheduled || factBlocked || factPending == null || !hasFactSubscribersLocked()) return
        factScheduled = true
        factWorker.execute(::produceFacts)
    }

    private fun offerFactLocked(fact: FactDelivery) {
        for (slot in slots) {
            if (slot.closed || slot.factObserver == null || slot.lastOfferedFact === fact) continue
            slot.lastOfferedFact = fact
            slot.queue.clear()
            slot.queue.addLast(fact)
        }
        lock.notifyAll()
    }

    // Independently required full-text reads are also actual facts. Publish through
    // the same source rather than leaving its subscribers on an older sample.
    fun readEpoch(): Long? = synchronized(lock) {
        factEpoch.takeIf { hasFactSubscribersLocked() }
    }

    fun publishRead(epoch: Long, result: AccessibilityReadResult<PageSnapshot>,
                    status: () -> AccessibilityStatus) {
        val page = when (result) {
            is AccessibilityReadResult.Success -> result.value
            is AccessibilityReadResult.Partial -> result.value
            is AccessibilityReadResult.Rejected -> return
        }
        val now = status()
        if (!page.isCurrent(now)) return
        synchronized(lock) {
            if (epoch != factEpoch || !hasFactSubscribersLocked()) return@synchronized
            val old = latestFact
            if (old?.version?.let { it >= page.version } == true) return@synchronized
            val delivery = FactDelivery(result, now, status)
            latestFact = delivery
            offerFactLocked(delivery)
        }
    }

    private fun produceFacts() {
        while (true) {
            val request = synchronized(lock) {
                if (factBlocked || !hasFactSubscribersLocked() || factPending == null) {
                    factScheduled = false
                    return
                }
                checkNotNull(factPending).also { factPending = null }
            }
            val before = request.status()
            val retained = synchronized(lock) {
                latestFact?.takeIf {
                    request.epoch == factEpoch && it.satisfies(request.afterVersion, request.notBefore, before)
                }
            }
            if (retained != null) {
                synchronized(lock) {
                    if (request.epoch == factEpoch && hasFactSubscribersLocked() && latestFact === retained)
                        offerFactLocked(retained)
                }
                continue
            }
            val read = try { request.read() }
                catch (_: RuntimeException) { AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR) }
            val after = request.status()
            val page = when (read) {
                is AccessibilityReadResult.Success -> read.value
                is AccessibilityReadResult.Partial -> read.value
                is AccessibilityReadResult.Rejected -> null
            }
            val usable = page?.isCurrent(after) == true
            val detached = read is AccessibilityReadResult.Partial && page != null &&
                page.partialReason == read.reason && read.reason.isLocalTreeLimitation() &&
                page.sampledRevisionsUnchanged && page.finishedStatus.copy(windowRevision = after.windowRevision,
                    windowTopologyRevision = after.windowTopologyRevision) == after &&
                after.authorization == com.freedom.accessibility.api.AccessibilityAuthorization.GRANTED &&
                after.bound && after.initialized && after.configurationApplied
            val result = if (page != null && !usable && !detached || page == null && before != after)
                AccessibilityReadResult.Rejected(ReadRejection.STALE) else read
            val delivery = FactDelivery(result, after, request.status)
            val busy = read is AccessibilityReadResult.Rejected && read.reason == ReadRejection.BUSY
            synchronized(lock) {
                if (request.epoch == factEpoch && hasFactSubscribersLocked()) {
                    val old = latestFact
                    val newer = old != null && old.satisfies(request.afterVersion, request.notBefore, after) &&
                        (page == null || (old.version ?: -1L) >= page.version)
                    if (!newer) {
                        latestFact = delivery
                        offerFactLocked(delivery)
                    }
                    if (busy && !newer) {
                        // Preserve only the newest demand. Resume on actual lane drain,
                        // including the race where it drained before BUSY was processed.
                        val next = factPending
                        factPending = if (next == null) request else
                            next.copy(afterVersion = maxOf(next.afterVersion, request.afterVersion),
                                notBefore = maxOf(next.notBefore, request.notBefore))
                        factBlocked = true
                    }
                }
            }
            if (busy && request.observationIdle()) observationAvailable()
        }
    }

    fun open() =
        synchronized(lock) {
            accepting = true
        }

    fun subscribe(observer: AccessibilityObserver): AutoCloseable? = subscribe(Slot(observer = observer))

    fun subscribePageFacts(observer: PageFactObserver): AutoCloseable? =
        subscribe(Slot(factObserver = observer))

    private fun subscribe(slot: Slot): AutoCloseable? =
        synchronized(lock) {
            if (!accepting || slots.size + receivingFacts >= maxSubscribers) return@synchronized null
            slot.worker = Thread({ drain(slot) }, "freedom-accessibility-subscriber").apply { isDaemon = true }
            slots.add(slot)
            try {
                slot.worker.start()
            } catch (error: RuntimeException) {
                slots.remove(slot)
                throw error
            }
            AutoCloseable { cancel(slot) }
        }

    private fun cancel(slot: Slot) {
        synchronized(lock) {
            if (!slot.closed) {
                slot.closed = true
                slot.queue.clear()
                slot.lastOfferedFact = null
                // Closing the last passive subscription ends its source epoch even
                // when an old synchronous child is still unwinding. Its slot stays
                // counted until return, but it cannot keep the old fact alive.
                if (slot.factObserver != null && slots.none { !it.closed && it.factObserver != null })
                    resetFactsLocked()
                lock.notifyAll()
                slot.worker.interrupt()
            }
        }
    }

    fun close() =
        synchronized(lock) {
            accepting = false
            slots.toList().forEach { cancel(it) }
            resetFactsLocked()
        }

    fun discardPending() =
        synchronized(lock) {
            resetFactsLocked()
            for (slot in slots) {
                staleDiscarded += slot.queue.size.toLong()
                slot.queue.clear()
            }
        }

    private fun isContent(event: NormalizedAccessibilityEvent) =
        event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && !event.invalidationOnly

    private fun key(event: NormalizedAccessibilityEvent) = EventKey(
        event.eventType, event.sourcePackage, event.windowId, event.contentChangeTypes,
        event.connectionGeneration, event.configurationGeneration
    )

    /** Nonblocking bounded offer. Only a not-yet-delivered content notification
     * may be replaced by the newer one; the latest revision is not discarded by a time gate. */
    fun dispatch(
        event: NormalizedAccessibilityEvent,
        reportOverflow: Boolean = true,
        isCurrent: () -> Boolean = { true }
    ): EventDeliveryStats? {
        synchronized(lock) {
            if (!accepting || slots.none { !it.closed }) return null
            val content = isContent(event)
            val previousDrops = overflowContent + overflowWindow
            for (slot in slots) {
                if (slot.closed || slot.observer == null) continue
                val pending = (slot.queue.peekLast() as? Pending)?.event
                if (content && pending != null && isContent(pending) &&
                    key(pending) == key(event) &&
                    event.eventTimeMillis - pending.eventTimeMillis in 0..duplicateWindowMillis
                ) {
                    slot.queue.removeLast()
                    slot.queue.addLast(Pending(event, isCurrent))
                    coalesced++
                    continue
                }
                if (slot.queue.size == capacity) {
                    val iterator = slot.queue.iterator()
                    var evicted = false
                    while (iterator.hasNext()) {
                        if (isContent((iterator.next() as Pending).event)) {
                            iterator.remove()
                            overflowContent++
                            evicted = true
                            break
                        }
                    }
                    // A finite mailbox cannot retain unlimited critical events. Count the gap
                    // explicitly; surviving events keep FIFO order and sequence numbers.
                    if (!evicted) {
                        if (content) overflowContent++ else overflowWindow++
                        continue
                    }
                }
                slot.queue.addLast(Pending(event, isCurrent))
            }
            lock.notifyAll()
            val drops = overflowContent + overflowWindow
            return if (reportOverflow && drops > previousDrops &&
                (previousDrops == 0L || drops / 64 != previousDrops / 64)) stats() else null
        }
    }

    private fun drain(slot: Slot) {
        var previous: NormalizedAccessibilityEvent? = null
        try {
            while (true) {
                val next = synchronized(lock) {
                    while (!slot.closed && slot.queue.isEmpty()) lock.wait()
                    if (slot.closed) null else slot.queue.removeFirst()
                } ?: return
                try {
                    if (synchronized(lock) { slot.closed }) {
                        synchronized(lock) { staleDiscarded++ }
                        continue
                    }
                    if (next is FactDelivery) {
                        checkNotNull(slot.factObserver).onFact(next.currentResult())
                        continue
                    }
                    val pending = next as Pending
                    if (!pending.isCurrent()) {
                        synchronized(lock) { staleDiscarded++ }
                        continue
                    }
                    // Keep topology delivery intact. Only annotate indistinguishable adjacent
                    // invalidation notifications after the previous delivery actually succeeded.
                    val event = pending.event
                    val repeated = event.invalidationOnly && previous?.copy(
                        sequence = event.sequence, windowRevision = event.windowRevision
                    ) == event
                    checkNotNull(slot.observer).onEvent(if (repeated) event.copy(repeatedObservation = true) else event)
                    previous = event
                } catch (_: Exception) {
                    previous = null
                    synchronized(lock) { if (!slot.closed) observerFailures++ }
                }
            }
        } catch (_: InterruptedException) {
            // Cancellation interrupts a waiting worker. A running callback may finish on its own.
        } finally {
            synchronized(lock) {
                slot.closed = true
                slot.queue.clear()
                slots.remove(slot)
                slot.lastOfferedFact = null
                if (slot.factObserver != null && !hasFactSubscribersLocked()) resetFactsLocked()
                lock.notifyAll()
            }
        }
    }

    fun stats(): EventDeliveryStats =
        synchronized(lock) {
            EventDeliveryStats(
                slots.count { !it.closed }, slots.sumOf { it.queue.size },
                coalesced, overflowContent, overflowWindow, staleDiscarded, observerFailures
            )
        }
}
