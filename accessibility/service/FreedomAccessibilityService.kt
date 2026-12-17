package com.freedom.accessibility.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import com.freedom.observation.api.Observation
import java.io.File
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationResult
import com.freedom.observation.event.ObservationRecord
import com.freedom.gesture.api.AndroidGestureSystem
import com.freedom.gesture.api.GestureApi
import com.freedom.gesture.api.GestureStatus
import com.freedom.observation.event.ObservationCorrelation
import com.freedom.observation.event.ObservationFailureClass

/** Native service connection and event configuration. */
class FreedomAccessibilityService : AccessibilityService() {
    companion object {
        const val DEFAULT_TARGET = "com.immomo.momo"
        private const val TAG = "FreedomAccessibility"
        private const val EVENTS = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_VIEW_SCROLLED or
            AccessibilityEvent.TYPE_VIEW_SELECTED or AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED

        @Volatile
        private var nativeService: FreedomAccessibilityService? = null

        val isConnected: Boolean get() = nativeService != null

        @Volatile
        var targetPackage: String = DEFAULT_TARGET
            private set

        fun setTargetPackage(packageName: String) {
            if (packageName == targetPackage) return
            nativeService?.applyTarget(packageName)
            targetPackage = packageName
        }
    }

    private var gesture: GestureApi? = null
    private var observation: Observation? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        applyTarget(targetPackage)
        if (nativeService === this) return
        nativeService?.disconnect()
        nativeService = this
        val archive = runCatching { Observation.forProcess(File(filesDir, "observation")) }.getOrNull()
        observation = archive
        archive?.bindNativeService(this)
        gesture = AndroidGestureSystem.create(this) { result, late ->
            archive?.submit(ObservationRecord(
                if (result.faultConfirmed) ObservationLevel.WARN else ObservationLevel.INFO,
                "gesture.execution", if (late) "ACTION_LATE_RESULT" else "ACTION_RESULT",
                when (result.status) {
                    GestureStatus.COMPLETED -> ObservationResult.SUCCESS
                    GestureStatus.CANCELLED -> ObservationResult.CANCELLED
                    GestureStatus.UNKNOWN -> ObservationResult.UNKNOWN
                    else -> ObservationResult.FAILURE
                },
                reason = result.reason,
                correlation = ObservationCorrelation(actionId = result.id),
                faultClass = ObservationFailureClass.UNKNOWN.takeIf { result.faultConfirmed },
                nonSensitiveContentConfirmed = true
            ), sourceService = this)
        }
        Log.i(TAG, "connected target=$targetPackage events=$EVENTS")
    }

    private fun applyTarget(packageName: String) {
        val config = serviceInfo
        config.packageNames = arrayOf(packageName)
        config.eventTypes = EVENTS
        serviceInfo = config
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val root = rootInActiveWindow ?: return
        try {
            if (root.packageName?.toString() != targetPackage) return
            Log.d(TAG, "event type=${event.eventType}")
        } finally {
            @Suppress("DEPRECATION")
            root.recycle()
        }
    }

    override fun onInterrupt() {
        // Interrupt is not evidence of an unbind or revoked permission.
        Log.i(TAG, "interrupted")
    }

    private fun disconnect() {
        if (nativeService === this) {
            nativeService = null
            observation?.bindNativeService(null)
            Log.i(TAG, "disconnected")
        }
        gesture?.close()
        gesture = null
        observation = null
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
