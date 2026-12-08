package com.freedom.accessibility

import com.freedom.accessibility.api.*
import com.freedom.accessibility.event.AccessibilityEventDispatcher
import org.junit.Assert.assertEquals
import org.junit.Test

class AccessibilityEventDispatcherTest {
    @Test fun duplicateContentEventsAreCoalescedPerWindowAndGeneration() {
        val received = mutableListOf<NormalizedAccessibilityEvent>()
        val dispatcher = AccessibilityEventDispatcher()
        dispatcher.add(object : AccessibilityObserver { override fun onEvent(event: NormalizedAccessibilityEvent) { received += event } })
        val first = NormalizedAccessibilityEvent(2048, "target.app", 4, 1000, 1, 1, 1, 1)
        dispatcher.dispatch(first)
        dispatcher.dispatch(first.copy(sequence = 2, eventTimeMillis = 1050))
        dispatcher.dispatch(first.copy(sequence = 3, eventTimeMillis = 1051, windowId = 5))
        assertEquals(2, received.size)
    }

    @Test fun windowEventsAreNeverCoalescedAsContentNoise() {
        val received = mutableListOf<NormalizedAccessibilityEvent>()
        val dispatcher = AccessibilityEventDispatcher()
        dispatcher.add(object : AccessibilityObserver { override fun onEvent(event: NormalizedAccessibilityEvent) { received += event } })
        val event = NormalizedAccessibilityEvent(32, "target.app", 4, 1000, 1, 1, 1, 0)
        dispatcher.dispatch(event)
        dispatcher.dispatch(event.copy(sequence = 2, eventTimeMillis = 1001))
        assertEquals(2, received.size)
    }
    @Test fun staleEventIsNotDeliveredAndReconfigurationStopsRemainingObservers() {
        val received = mutableListOf<Long>()
        val dispatcher = AccessibilityEventDispatcher()
        var valid = false
        dispatcher.add(object : AccessibilityObserver {
            override fun onEvent(event: NormalizedAccessibilityEvent) {
                received += event.sequence
                valid = false
            }
        })
        dispatcher.add(object : AccessibilityObserver {
            override fun onEvent(event: NormalizedAccessibilityEvent) { received += 99L }
        })
        val event = NormalizedAccessibilityEvent(32, "target.app", 4, 1000, 1, 1, 1, 0)
        dispatcher.dispatch(event) { valid }
        assertEquals(emptyList<Long>(), received)
        valid = true
        dispatcher.dispatch(event.copy(sequence = 2)) { valid }
        assertEquals(listOf(2L), received)
    }
}
