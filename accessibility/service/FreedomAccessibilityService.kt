package com.freedom.accessibility.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityEvent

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

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (connected !== this || event.packageName?.toString() != targetPackage ||
            event.eventType and EVENTS == 0) return
        Log.d(TAG, "event type=${event.eventType}")
    }

    override fun onInterrupt() {
        // Interrupt is not evidence of an unbind or revoked permission.
        Log.i(TAG, "interrupted")
    }

    private fun disconnect() {
        if (connected === this) {
            connected = null
            Log.i(TAG, "disconnected")
            connectionChanged?.invoke(null)
        }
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
