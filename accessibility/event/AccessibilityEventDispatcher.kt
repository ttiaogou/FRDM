package com.freedom.accessibility.event

import com.freedom.accessibility.api.AccessibilityObserver
import com.freedom.accessibility.api.NormalizedAccessibilityEvent
import java.util.concurrent.CopyOnWriteArrayList

/** Bounded, non-blocking event fan-out. Android event objects never cross this boundary. */
internal class AccessibilityEventDispatcher(
    private val observers: CopyOnWriteArrayList<AccessibilityObserver> = CopyOnWriteArrayList(),
    private val duplicateWindowMillis: Long = 100L
) {
    private var lastKey: EventKey? = null
    private var lastTime = Long.MIN_VALUE

    fun add(observer: AccessibilityObserver) { observers += observer }
    fun remove(observer: AccessibilityObserver) { observers -= observer }
    fun clear() { observers.clear() }

    fun dispatch(event: NormalizedAccessibilityEvent, isCurrent: () -> Boolean = { true }) {
        if (!isCurrent()) return
        val key = EventKey(event.eventType, event.sourcePackage, event.windowId, event.contentChangeTypes,
            event.connectionGeneration, event.configurationGeneration)
        val duplicate = key == lastKey && event.eventTimeMillis - lastTime in 0..duplicateWindowMillis
        if (duplicate && event.eventType != android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != android.view.accessibility.AccessibilityEvent.TYPE_WINDOWS_CHANGED) return
        lastKey = key
        lastTime = event.eventTimeMillis
        observers.forEach { observer ->
            if (isCurrent() && observers.contains(observer)) runCatching { observer.onEvent(event) }
        }
    }

    private data class EventKey(val type: Int, val packageName: String?, val windowId: Int,
        val changes: Int, val connectionGeneration: Long, val configurationGeneration: Long)
}
