package com.freedom.accessibility.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import com.freedom.accessibility.api.*
import com.freedom.accessibility.event.AccessibilityEventDispatcher
import com.freedom.accessibility.query.QueryAdmission
import com.freedom.accessibility.query.WindowQuery
import java.util.concurrent.atomic.AtomicLong

class FreedomAccessibilityService : AccessibilityService() {
    companion object {
        private val connection = AccessibilityConnection<FreedomAccessibilityService>()
        private val queryAdmission = QueryAdmission()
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
    private val windowRevision = AtomicLong(0)

    override fun onServiceConnected() {
        super.onServiceConnected()
        val previous = connection.snapshot().owner
        if (!connection.attach(this)) {
            val state = connection.snapshot()
            if (!state.initialized || state.appliedGeneration != state.configurationGeneration) applyConfiguration()
            return
        }
        if (previous !== this) previous?.dispatcher?.close()
        dispatcher.open()
        windowRevision.incrementAndGet()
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
        if (scope.owner !== this) return
        dispatcher.discardPending()
        windowRevision.incrementAndGet()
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
        val type = event.eventType
        if (scope.owner !== this || !connection.isCurrent(scope, authorization(this)) ||
            (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                type != AccessibilityEvent.TYPE_WINDOWS_CHANGED &&
                type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) ||
            event.eventTime < scope.appliedSince) return

        val source = event.packageName?.toString()
        // A package-less window-topology signal carries no foreign app data and only requests
        // fresh reads of the already configured target. All other unknown/foreign events are rejected.
        val invalidationOnly = source == null && type == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        if (!scope.acceptsPackage(source) && !invalidationOnly) {
            if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
                type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) windowRevision.incrementAndGet()
            return
        }

        windowRevision.incrementAndGet()
        val normalized = NormalizedAccessibilityEvent(
            type, if (invalidationOnly) null else source,
            if (invalidationOnly) -1 else event.windowId,
            event.eventTime, sequence.incrementAndGet(), scope.connectionGeneration,
            scope.configurationGeneration, if (invalidationOnly) 0 else event.contentChangeTypes,
            invalidationOnly
        )
        dispatcher.dispatch(normalized) { connection.isCurrent(scope, authorization(this)) }
    }

    override fun onInterrupt() {
        connection.interrupt(this)
        windowRevision.incrementAndGet()
    }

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
        windowRevision.incrementAndGet()
        mainHandler.removeCallbacks(configurationUpdate)
        dispatcher.close()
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
            val subscription = service.dispatcher.subscribe(observer)
                ?: return AccessibilityReadResult.Rejected(ReadRejection.SUBSCRIBER_LIMIT)
            val now = connection.snapshot()
            if (now.owner !== service || now.connectionGeneration != scope.connectionGeneration ||
                authorization(context) != AccessibilityAuthorization.GRANTED) {
                subscription.close()
                return AccessibilityReadResult.Rejected(ReadRejection.STALE)
            }
            return AccessibilityReadResult.Success(subscription)
        }

        override fun eventStats(): AccessibilityReadResult<EventDeliveryStats> {
            val scope = connection.snapshot()
            val auth = authorization(context)
            if (auth != AccessibilityAuthorization.GRANTED) return AccessibilityReadResult.Rejected(
                if (auth == AccessibilityAuthorization.UNKNOWN) ReadRejection.AUTHORIZATION_UNKNOWN
                else ReadRejection.NOT_AUTHORIZED)
            val service = scope.owner ?: return AccessibilityReadResult.Rejected(ReadRejection.DISCONNECTED)
            val stats = service.dispatcher.stats()
            val now = connection.snapshot()
            return if (now.owner === service && now.connectionGeneration == scope.connectionGeneration &&
                authorization(context) == AccessibilityAuthorization.GRANTED) AccessibilityReadResult.Success(stats)
                else AccessibilityReadResult.Rejected(ReadRejection.STALE)
        }

        private fun <T> read(block: (WindowQuery) -> AccessibilityReadResult<T>): AccessibilityReadResult<T> {
            val scope = connection.snapshot()
            scope.rejection(authorization(context))?.let { return AccessibilityReadResult.Rejected(it) }
            if (Looper.myLooper() == Looper.getMainLooper())
                return AccessibilityReadResult.Rejected(ReadRejection.CALLER_THREAD)
            val service = scope.owner ?: return AccessibilityReadResult.Rejected(ReadRejection.DISCONNECTED)
            val target = scope.target ?: return AccessibilityReadResult.Rejected(ReadRejection.NOT_CONFIGURED)
            return queryAdmission.run {
                val revision = service.windowRevision.get()
                val current = {
                    connection.isCurrent(scope, AccessibilityAuthorization.GRANTED) &&
                        service.windowRevision.get() == revision
                }
                if (!current() || authorization(context) != AccessibilityAuthorization.GRANTED)
                    return@run AccessibilityReadResult.Rejected(ReadRejection.STALE)
                val result = try {
                    block(WindowQuery(service, target.packageName, current))
                } catch (_: RuntimeException) {
                    AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR)
                }
                if (current() && authorization(context) == AccessibilityAuthorization.GRANTED && current()) result
                else AccessibilityReadResult.Rejected(ReadRejection.STALE)
            }
        }

        override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> =
            read { it.activeWindow() }

        override fun targetWindows(): AccessibilityReadResult<List<WindowSnapshot>> =
            read { it.targetWindows() }

        override fun nodeSnapshot(windowId: Int, includeText: Boolean): AccessibilityReadResult<NodeSnapshot> =
            read { it.nodeSnapshot(windowId, includeText) }

        override fun accessibilitySettingsComponent() = component(context)
        override fun accessibilitySettingsIntent() = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    }
}
