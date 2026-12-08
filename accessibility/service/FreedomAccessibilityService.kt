package com.freedom.accessibility.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.provider.Settings
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.accessibility.api.*
import com.freedom.accessibility.event.AccessibilityEventDispatcher
import java.util.concurrent.atomic.AtomicLong

class FreedomAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile private var activeClient: AccessibilityClient? = null
        fun currentClient(): AccessibilityClient? = activeClient
    }
    private val connectionGeneration = AtomicLong(0)
    private val sequence = AtomicLong(0)
    private val configurationGeneration = AtomicLong(0)
    private val dispatcher = AccessibilityEventDispatcher()
    private var target: AccessibilityTarget? = null
    private var worker: HandlerThread? = null
    private var workerHandler: Handler? = null
    @Volatile private var initialized = false
    val client: AccessibilityClient = Client()

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceInfo = AccessibilityServiceInfo().apply {
            eventTypes = if (target == null) 0 else AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOWS_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            notificationTimeout = 100
            flags = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            packageNames = target?.let { arrayOf(it.packageName) }
        }
        worker = HandlerThread("freedom-accessibility-events").also { it.start() }
        workerHandler = Handler(worker!!.looper)
        initialized = true
        connectionGeneration.incrementAndGet()
        activeClient = client
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val currentTarget = target
        val source = event.packageName?.toString()
        if (!initialized || currentTarget == null || source != currentTarget.packageName) return
        val normalized = NormalizedAccessibilityEvent(event.eventType, source, event.windowId, event.eventTime,
            sequence.incrementAndGet(), connectionGeneration.get(), configurationGeneration.get(), event.contentChangeTypes)
        workerHandler?.post { dispatcher.dispatch(normalized) }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        stopWorker(); initialized = false; activeClient = null; connectionGeneration.incrementAndGet(); return super.onUnbind(intent)
    }

    override fun onDestroy() {
        dispatcher.clear(); stopWorker(); initialized = false; activeClient = null; connectionGeneration.incrementAndGet(); super.onDestroy()
    }

    private fun stopWorker() {
        workerHandler?.removeCallbacksAndMessages(null); worker?.quitSafely(); worker = null; workerHandler = null
    }

    private fun snapshotWindow(window: android.view.accessibility.AccessibilityWindowInfo): WindowSnapshot {
        val rect = Rect().also { window.getBoundsInScreen(it) }
        val root = window.root
        return try {
            WindowSnapshot(window.id, root?.packageName?.toString(), window.type,
                intArrayOf(rect.left, rect.top, rect.right, rect.bottom), window.isActive, window.isFocused)
        } finally { root?.recycle() }
    }

    private class Budget(private val max: Int = 1000) { var used = 0; val exhausted get() = used >= max }

    private fun copyNode(node: AccessibilityNodeInfo, includeText: Boolean, depth: Int, budget: Budget): NodeSnapshot {
        if (budget.exhausted || depth >= 32) return NodeSnapshot(null, null, null, null, intArrayOf(0, 0, 0, 0), false, false, emptyList(), true)
        budget.used++
        val rect = Rect().also { node.getBoundsInScreen(it) }
        val children = ArrayList<NodeSnapshot>()
        for (index in 0 until node.childCount) {
            val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
            try { children += copyNode(child, includeText, depth + 1, budget) } finally { child.recycle() }
            if (budget.exhausted) break
        }
        return NodeSnapshot(node.className?.toString(), node.viewIdResourceName,
            if (includeText) node.text?.toString() else null,
            if (includeText) node.contentDescription?.toString() else null,
            intArrayOf(rect.left, rect.top, rect.right, rect.bottom), node.isVisibleToUser, node.isClickable, children, budget.exhausted)
    }

    private fun windowPackage(window: android.view.accessibility.AccessibilityWindowInfo): String? {
        val root = window.root
        return try { root?.packageName?.toString() } finally { root?.recycle() }
    }

    private fun targetWindow(id: Int) = windows.firstOrNull { it.id == id && windowPackage(it) == target?.packageName }

    private inner class Client : AccessibilityClient {
        override fun status(): AccessibilityStatus {
            val serviceComponent = ComponentName(this@FreedomAccessibilityService, FreedomAccessibilityService::class.java)
            val authorized = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?.split(':')?.contains(serviceComponent.flattenToString()) == true
            val state = when { !authorized -> AccessibilityAvailability.NOT_AUTHORIZED; !initialized -> AccessibilityAvailability.DISCONNECTED; else -> AccessibilityAvailability.READY }
            return AccessibilityStatus(state, target, connectionGeneration.get())
        }
        override fun setTarget(target: AccessibilityTarget?): AccessibilityStatus {
            this@FreedomAccessibilityService.target = target; configurationGeneration.incrementAndGet()
            if (initialized) serviceInfo = serviceInfo.apply {
                packageNames = target?.let { arrayOf(it.packageName) }
                eventTypes = if (target == null) 0 else AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                    AccessibilityEvent.TYPE_WINDOWS_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            }
            return status()
        }
        override fun subscribe(observer: AccessibilityObserver): AutoCloseable {
            if (status().availability == AccessibilityAvailability.NOT_AUTHORIZED) return AutoCloseable {}
            dispatcher.add(observer); return AutoCloseable { dispatcher.remove(observer) }
        }
        override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {
            if (status().availability != AccessibilityAvailability.READY) return AccessibilityReadResult.Rejected(ReadRejection.NOT_READY)
            val window = windows.firstOrNull { it.isActive } ?: return AccessibilityReadResult.Rejected(ReadRejection.NO_WINDOW)
            if (windowPackage(window) != target?.packageName) return AccessibilityReadResult.Rejected(ReadRejection.NOT_TARGET)
            return AccessibilityReadResult.Success(snapshotWindow(window))
        }
        override fun targetWindows(): AccessibilityReadResult<List<WindowSnapshot>> {
            if (status().availability != AccessibilityAvailability.READY) return AccessibilityReadResult.Rejected(ReadRejection.NOT_READY)
            return AccessibilityReadResult.Success(windows.filter { windowPackage(it) == target?.packageName }.map(::snapshotWindow))
        }
        override fun nodeSnapshot(windowId: Int, includeText: Boolean): AccessibilityReadResult<NodeSnapshot> {
            if (status().availability != AccessibilityAvailability.READY) return AccessibilityReadResult.Rejected(ReadRejection.NOT_READY)
            val window = targetWindow(windowId) ?: return AccessibilityReadResult.Rejected(ReadRejection.NOT_TARGET)
            val root = window.root ?: return AccessibilityReadResult.Rejected(ReadRejection.NO_WINDOW)
            return try { AccessibilityReadResult.Success(copyNode(root, includeText, 0, Budget())) } finally { root.recycle() }
        }
        override fun accessibilitySettingsComponent() = ComponentName(this@FreedomAccessibilityService, FreedomAccessibilityService::class.java)
        override fun accessibilitySettingsIntent() = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    }
}
