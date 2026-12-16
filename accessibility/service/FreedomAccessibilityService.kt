package com.freedom.accessibility.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.CopyOnWriteArrayList

/** System connection and change notification only. The receiver reads native nodes itself. */
class FreedomAccessibilityService : AccessibilityService() {
    companion object {
        private const val DEFAULT_TARGET = "com.immomo.momo"
        private const val TAG = "FreedomAccessibility"
        private const val EVENTS = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_VIEW_SCROLLED or
            AccessibilityEvent.TYPE_VIEW_SELECTED or AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED

        @Volatile
        var connected: FreedomAccessibilityService? = null
            private set

        @Volatile
        var targetPackage: String = DEFAULT_TARGET
            private set

        var connectionChanged: ((FreedomAccessibilityService?) -> Unit)? = null

        fun setTargetPackage(packageName: String) {
            if (packageName == targetPackage) return
            connected?.applyTarget(packageName)
            targetPackage = packageName
        }
    }

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        applyTarget(targetPackage)
        connected = this
        Log.i(TAG, "connected target=$targetPackage events=$EVENTS")
        connectionChanged?.invoke(this)
    }

    private fun applyTarget(packageName: String) {
        val config = serviceInfo
        config.packageNames = arrayOf(packageName)
        config.eventTypes = EVENTS
        serviceInfo = config
    }

    /** No page data, replay, background worker or event queue. */
    fun registerEvent(listener: () -> Unit): AutoCloseable {
        check(connected === this) { "Accessibility service is not connected" }
        listeners.add(listener)
        if (connected !== this) {
            listeners.remove(listener)
            error("Accessibility service disconnected")
        }
        return AutoCloseable { listeners.remove(listener) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (connected !== this || event.packageName?.toString() != targetPackage ||
            event.eventType and EVENTS == 0) return
        Log.d(TAG, "event type=${event.eventType}")
        for (listener in listeners) {
            if (connected !== this) break
            listener()
        }
    }

    override fun onInterrupt() {
        // Interrupt is not evidence of an unbind or revoked permission.
        Log.i(TAG, "interrupted")
    }

    private fun disconnect() {
        if (connected === this) {
            connected = null
            listeners.clear()
            Log.i(TAG, "disconnected")
            connectionChanged?.invoke(null)
        } else listeners.clear()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }
}
