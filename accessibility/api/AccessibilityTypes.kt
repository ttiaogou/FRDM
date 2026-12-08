package com.freedom.accessibility.api

import android.content.ComponentName
import android.content.Context
import com.freedom.accessibility.service.FreedomAccessibilityService
import android.content.Intent

data class AccessibilityTarget(val packageName: String) {
    init {
        require(packageName.isNotBlank() && packageName == packageName.trim())
        require(packageName.matches(Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+")))
    }
}

enum class AccessibilityAuthorization { GRANTED, NOT_GRANTED, UNKNOWN }

data class AccessibilityStatus(
    val authorization: AccessibilityAuthorization,
    val bound: Boolean,
    val initialized: Boolean,
    val interruptCount: Long,
    val target: AccessibilityTarget?,
    val connectionGeneration: Long,
    val configurationGeneration: Long,
    val configurationApplied: Boolean
)

data class NormalizedAccessibilityEvent(
    val eventType: Int,
    val sourcePackage: String?,
    val windowId: Int,
    val eventTimeMillis: Long,
    val sequence: Long,
    val connectionGeneration: Long,
    val configurationGeneration: Long,
    val contentChangeTypes: Int
)

data class WindowSnapshot(
    val windowId: Int,
    val packageName: String?,
    val type: Int,
    val bounds: IntArray,
    val isActive: Boolean,
    val isFocused: Boolean
) {
    init { require(bounds.size == 4) }
}

data class NodeSnapshot(
    val className: String?,
    val viewId: String?,
    val text: String?,
    val contentDescription: String?,
    val bounds: IntArray,
    val visibleToUser: Boolean,
    val clickable: Boolean,
    val children: List<NodeSnapshot>,
    val truncated: Boolean
) {
    init { require(bounds.size == 4) }
}

sealed interface AccessibilityReadResult<out T> {
    data class Success<T>(val value: T) : AccessibilityReadResult<T>
    data class Rejected(val reason: ReadRejection) : AccessibilityReadResult<Nothing>
}

enum class ReadRejection { NOT_AUTHORIZED, AUTHORIZATION_UNKNOWN, NOT_CONFIGURED, INITIALIZING, CONFIGURATION_PENDING, NOT_TARGET, NO_WINDOW, DISCONNECTED, STALE, BUDGET_EXCEEDED, PLATFORM_ERROR }

interface AccessibilityObserver {
    fun onEvent(event: NormalizedAccessibilityEvent)
}

interface AccessibilityClient {
    fun status(): AccessibilityStatus
    fun setTarget(target: AccessibilityTarget?): AccessibilityStatus
    fun subscribe(observer: AccessibilityObserver): AccessibilityReadResult<AutoCloseable>
    fun activeWindow(): AccessibilityReadResult<WindowSnapshot>
    fun targetWindows(): AccessibilityReadResult<List<WindowSnapshot>>
    fun nodeSnapshot(windowId: Int, includeText: Boolean = false): AccessibilityReadResult<NodeSnapshot>
    fun accessibilitySettingsComponent(): ComponentName
    fun accessibilitySettingsIntent(): Intent
}

/** Obtain the single platform contract even before the system connects the service. */
object AccessibilityAccess {
    fun client(context: Context): AccessibilityClient =
        FreedomAccessibilityService.createClient(context.applicationContext)
}
