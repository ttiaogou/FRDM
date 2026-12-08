package com.freedom.accessibility.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.freedom.accessibility.api.*
import com.freedom.accessibility.event.AccessibilityEventDispatcher
import java.util.concurrent.atomic.AtomicLong

class FreedomAccessibilityService : AccessibilityService() {
    companion object {
        private val connection = AccessibilityConnection<FreedomAccessibilityService>()
        private const val EVENT_TYPES = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOWS_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED

        internal fun createClient(context: Context): AccessibilityClient = Client(context)

        private fun component(context: Context) = ComponentName(context, FreedomAccessibilityService::class.java)

        private fun authorization(context: Context): AccessibilityAuthorization = try {
            val enabled = Settings.Secure.getInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
            val entries = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            if (enabled && entries.orEmpty().split(':').any {
                    ComponentName.unflattenFromString(it) == component(context)
                }) AccessibilityAuthorization.GRANTED else AccessibilityAuthorization.NOT_GRANTED
        } catch (_: RuntimeException) {
            AccessibilityAuthorization.UNKNOWN
        }
    }

    private val sequence = AtomicLong(0)
    private val dispatcher = AccessibilityEventDispatcher()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var worker: HandlerThread? = null
    @Volatile private var workerHandler: Handler? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (!connection.attach(this)) return
        stopWorker()
        worker = HandlerThread("freedom-accessibility-events").also { it.start() }
        workerHandler = Handler(checkNotNull(worker).looper)
        applyConfiguration()
    }

    private val configurationUpdate = Runnable { applyConfiguration() }

    private fun scheduleConfiguration() {
        if (Looper.myLooper() == Looper.getMainLooper()) applyConfiguration()
        else {
            mainHandler.removeCallbacks(configurationUpdate)
            mainHandler.post(configurationUpdate)
        }
    }

    private fun applyConfiguration() {
        val scope = connection.snapshot()
        if (scope.owner !== this || workerHandler == null) return
        val granted = authorization(this) == AccessibilityAuthorization.GRANTED
        val target = scope.target.takeIf { granted }
        val since = SystemClock.uptimeMillis()
        try {
            serviceInfo = serviceInfo.apply {
                packageNames = target?.let { arrayOf(it.packageName) }
                eventTypes = if (target == null) 0 else EVENT_TYPES
                feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
                notificationTimeout = 100
                flags = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            }
            if (scope.target == null || granted) {
                connection.configured(this, scope.connectionGeneration, scope.configurationGeneration, since)
            }
        } catch (_: RuntimeException) {
            // Configuration remains pending rather than reporting successful initialization.
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val scope = connection.snapshot()
        val source = event.packageName?.toString()
        if (scope.owner !== this || !connection.isCurrent(scope, authorization(this)) ||
            !scope.acceptsPackage(source) || event.eventType !in setOf(
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, AccessibilityEvent.TYPE_WINDOWS_CHANGED,
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) || event.eventTime < scope.appliedSince) return
        val normalized = NormalizedAccessibilityEvent(event.eventType, source, event.windowId, event.eventTime,
            sequence.incrementAndGet(), scope.connectionGeneration, scope.configurationGeneration, event.contentChangeTypes)
        workerHandler?.post {
            dispatcher.dispatch(normalized) { connection.isCurrent(scope, authorization(this)) }
        }
    }

    override fun onInterrupt() { connection.interrupt(this) }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        connection.detach(this)
        mainHandler.removeCallbacks(configurationUpdate)
        stopWorker()
    }

    private fun stopWorker() {
        val handler = workerHandler
        workerHandler = null
        handler?.removeCallbacksAndMessages(null)
        dispatcher.clear()
        worker?.quitSafely()
        worker = null
    }

    private fun snapshotWindow(window: AccessibilityWindowInfo, packageName: String): WindowSnapshot {
        val rect = Rect().also { window.getBoundsInScreen(it) }
        return WindowSnapshot(window.id, packageName, window.type,
            intArrayOf(rect.left, rect.top, rect.right, rect.bottom), window.isActive, window.isFocused)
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
            if (includeText && !node.isPassword) node.text?.toString() else null,
            if (includeText && !node.isPassword) node.contentDescription?.toString() else null,
            intArrayOf(rect.left, rect.top, rect.right, rect.bottom), node.isVisibleToUser, node.isClickable, children, budget.exhausted)
    }


    private fun windowPackage(window: AccessibilityWindowInfo): String? {
        val root = window.root
        return try { root?.packageName?.toString() } finally { root?.recycle() }
    }

    private inline fun <T> withWindows(block: (List<AccessibilityWindowInfo>) -> T): T {
        val current = windows
        return try { block(current) } finally { current.forEach { it.recycle() } }
    }

    private fun readActive(scope: AccessibilityConnection.Snapshot<FreedomAccessibilityService>): AccessibilityReadResult<WindowSnapshot> =
        withWindows { list ->
            val window = list.firstOrNull { it.isActive }
                ?: return@withWindows AccessibilityReadResult.Rejected(ReadRejection.NO_WINDOW)
            val pkg = windowPackage(window)
            if (!scope.acceptsPackage(pkg)) AccessibilityReadResult.Rejected(ReadRejection.NOT_TARGET)
            else AccessibilityReadResult.Success(snapshotWindow(window, checkNotNull(pkg)))
        }

    private fun readWindows(scope: AccessibilityConnection.Snapshot<FreedomAccessibilityService>): AccessibilityReadResult<List<WindowSnapshot>> =
        withWindows { list ->
            AccessibilityReadResult.Success(list.mapNotNull { window ->
                val pkg = windowPackage(window)
                if (scope.acceptsPackage(pkg)) snapshotWindow(window, checkNotNull(pkg)) else null
            })
        }

    private fun readNodes(scope: AccessibilityConnection.Snapshot<FreedomAccessibilityService>, id: Int, includeText: Boolean): AccessibilityReadResult<NodeSnapshot> =
        withWindows { list ->
            val window = list.firstOrNull { it.id == id }
                ?: return@withWindows AccessibilityReadResult.Rejected(ReadRejection.NO_WINDOW)
            val root = window.root
                ?: return@withWindows AccessibilityReadResult.Rejected(ReadRejection.NO_WINDOW)
            try {
                if (!scope.acceptsPackage(root.packageName?.toString()))
                    AccessibilityReadResult.Rejected(ReadRejection.NOT_TARGET)
                else AccessibilityReadResult.Success(copyNode(root, includeText, 0, Budget()))
            } finally { root.recycle() }
        }

    private class Client(private val context: Context) : AccessibilityClient {
        override fun status(): AccessibilityStatus = connection.snapshot().status(authorization(context))

        override fun setTarget(target: AccessibilityTarget?): AccessibilityStatus {
            val before = connection.snapshot()
            val after = connection.setTarget(target)
            if (before.configurationGeneration != after.configurationGeneration ||
                after.appliedGeneration != after.configurationGeneration) after.owner?.scheduleConfiguration()
            return status()
        }

        override fun subscribe(observer: AccessibilityObserver): AccessibilityReadResult<AutoCloseable> {
            val scope = connection.snapshot()
            scope.rejection(authorization(context))?.let {
                if (it != ReadRejection.NOT_CONFIGURED) return AccessibilityReadResult.Rejected(it)
            }
            val service = scope.owner ?: return AccessibilityReadResult.Rejected(ReadRejection.DISCONNECTED)
            service.dispatcher.add(observer)
            val now = connection.snapshot()
            if (now.owner !== service || now.connectionGeneration != scope.connectionGeneration ||
                authorization(context) != AccessibilityAuthorization.GRANTED) {
                service.dispatcher.remove(observer)
                return AccessibilityReadResult.Rejected(ReadRejection.STALE)
            }
            return AccessibilityReadResult.Success(AutoCloseable { service.dispatcher.remove(observer) })
        }

        private inline fun <T> read(block: (FreedomAccessibilityService, AccessibilityConnection.Snapshot<FreedomAccessibilityService>) -> AccessibilityReadResult<T>): AccessibilityReadResult<T> {
            val scope = connection.snapshot()
            scope.rejection(authorization(context))?.let { return AccessibilityReadResult.Rejected(it) }
            val service = scope.owner ?: return AccessibilityReadResult.Rejected(ReadRejection.DISCONNECTED)
            val result = try { block(service, scope) } catch (_: RuntimeException) {
                AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR)
            }
            return if (connection.isCurrent(scope, authorization(context))) result
                else AccessibilityReadResult.Rejected(ReadRejection.STALE)
        }

        override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> =
            read { service, scope -> service.readActive(scope) }

        override fun targetWindows(): AccessibilityReadResult<List<WindowSnapshot>> =
            read { service, scope -> service.readWindows(scope) }

        override fun nodeSnapshot(windowId: Int, includeText: Boolean): AccessibilityReadResult<NodeSnapshot> =
            read { service, scope -> service.readNodes(scope, windowId, includeText) }

        override fun accessibilitySettingsComponent() = component(context)
        override fun accessibilitySettingsIntent() = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    }
}
