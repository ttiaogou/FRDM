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
        private val pageVersion = AtomicLong()

        // Process-wide capacity also covers retiring callbacks from a replaced service.
        private val dispatcher = AccessibilityEventDispatcher()
        private val queryAdmission = QueryAdmission(onObservationAvailable = dispatcher::observationAvailable)
        private val diagnostics = AccessibilityDiagnostics()

        @Volatile private var gestureHostFactory: ((AccessibilityService, Long) -> AutoCloseable)? = null

        // Main-thread connection lifecycle owns this resource handle, not operation rights.
        private var gestureHost: AutoCloseable? = null

        internal fun installGestureHost(factory: (AccessibilityService, Long) -> AutoCloseable) {
            check(gestureHostFactory == null) { "Gesture host already installed" }
            gestureHostFactory = factory
        }

        internal fun installDiagnosticSink(
            onConnectionChanged: (() -> Unit)?,
            sink: ((AccessibilityDiagnostic) -> Unit)?
        ) = diagnostics.install(onConnectionChanged, sink)

        private const val EVENT_TYPES = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOWS_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED

        internal fun createClient(context: Context): AccessibilityClient = Client(context)

        internal fun createControls(context: Context): AccessibilityControl = Client(context)

        private fun component(context: Context) = ComponentName(context, FreedomAccessibilityService::class.java)

        private fun authorization(context: Context): AccessibilityAuthorization =
            try {
                val enabled = Settings.Secure.getInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
                val entries = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                if (enabled &&
                    entries.orEmpty().split(':').any {
                        ComponentName.unflattenFromString(it) == component(context)
                    }
                ) AccessibilityAuthorization.GRANTED else AccessibilityAuthorization.NOT_GRANTED
            } catch (_: RuntimeException) {
                AccessibilityAuthorization.UNKNOWN
            }
    }

    private val sequence = AtomicLong(0)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowRevision = AtomicLong(0)
    private val windowTopologyRevision = AtomicLong(0)

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (!connection.attach(this)) {
            val state = connection.snapshot()
            if (!state.initialized || state.appliedGeneration != state.configurationGeneration) applyConfiguration()
            return
        }
        dispatcher.close()
        dispatcher.open()
        report(AccessibilityDiagnosticKind.CONNECTED)
        windowTopologyRevision.incrementAndGet()
        windowRevision.incrementAndGet()
        applyConfiguration()
        runCatching { gestureHost?.close() }
        gestureHost = null
        val scope = connection.snapshot()
        if (scope.owner === this) {
            gestureHost = try {
                gestureHostFactory?.invoke(this, scope.connectionGeneration)
            } catch (_: RuntimeException) {
                report(AccessibilityDiagnosticKind.CONFIGURATION_FAILED, ReadRejection.PLATFORM_ERROR)
                null
            }
        }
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
        windowTopologyRevision.incrementAndGet()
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
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                    AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
            }
            if (scope.target == null || granted) {
                if (connection.configured(this, scope.connectionGeneration, scope.configurationGeneration, since))
                    report(AccessibilityDiagnosticKind.CONFIGURATION_APPLIED, stats = dispatcher::stats)
            }
        } catch (_: RuntimeException) {
            // Configuration remains pending rather than reporting successful initialization.
            report(AccessibilityDiagnosticKind.CONFIGURATION_FAILED, ReadRejection.PLATFORM_ERROR)
        } finally {
            requestPageFact()
        }
    }

    private fun requestPageFact(afterVersion: Long = -1L, notBefore: Long = -1L, expectedEpoch: Long? = null) {
        if (connection.snapshot().owner !== this || !dispatcher.hasFactSubscribers()) return
        val client = Client(this)
        dispatcher.requestFact(client::status, {
            if (connection.snapshot().owner === this) client.capturePage(includeText = true)
            else AccessibilityReadResult.Rejected(ReadRejection.STALE)
        }, queryAdmission::observationIdle, afterVersion, notBefore, expectedEpoch)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val scope = connection.snapshot()
        val type = event.eventType
        if (scope.owner !== this ||
            !connection.isCurrent(scope, authorization(this)) ||
            (
                type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                    type != AccessibilityEvent.TYPE_WINDOWS_CHANGED &&
                    type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            ) ||
            event.eventTime < scope.appliedSince
        ) return

        // Preserve even rejected foreign topology signals; content-only events
        // invalidate node evidence, not the established pointer's ownership.
        if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
            type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) windowTopologyRevision.incrementAndGet()

        val source = event.packageName?.toString()
        // A package-less window-topology signal carries no foreign app data and only requests
        // fresh reads of the already configured target. All other unknown/foreign events are rejected.
        val classification = scope.classifyEvent(type, source, event.eventTime)
        val invalidationOnly = classification == AccessibilityConnection.EventScope.INVALIDATION_ONLY
        if (classification == AccessibilityConnection.EventScope.REJECTED) {
            if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
                type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            ) {
                windowRevision.incrementAndGet()
                requestPageFact()
            }
            return
        }

        val revision = windowRevision.incrementAndGet()
        val normalized = NormalizedAccessibilityEvent(
            type, if (invalidationOnly) null else source,
            if (invalidationOnly) -1 else event.windowId,
            event.eventTime, sequence.incrementAndGet(), scope.connectionGeneration,
            scope.configurationGeneration, if (invalidationOnly) 0 else event.contentChangeTypes,
            invalidationOnly, revision
        )
        dispatcher.dispatch(normalized, reportOverflow = diagnostics.hasArchiveConsumer()) {
            connection.isCurrent(scope, authorization(this))
        }?.let {
            report(AccessibilityDiagnosticKind.EVENT_OVERFLOW, stats = { it })
        }
        requestPageFact()
    }

    override fun onInterrupt() {
        connection.interrupt(this)
        windowTopologyRevision.incrementAndGet()
        windowRevision.incrementAndGet()
        if (connection.snapshot().owner === this) {
            report(AccessibilityDiagnosticKind.INTERRUPTED)
            requestPageFact()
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

    private fun disconnect() {
        windowTopologyRevision.incrementAndGet()
        windowRevision.incrementAndGet()
        mainHandler.removeCallbacks(configurationUpdate)
        val ending = connection.snapshot()
        if (connection.detach(this)) {
            runCatching { gestureHost?.close() }
            gestureHost = null
            val stats = if (diagnostics.hasArchiveConsumer()) dispatcher.stats() else null
            dispatcher.close()
            diagnostics.emit(connectionTransition = true) {
                AccessibilityDiagnostic(
                    AccessibilityDiagnosticKind.DISCONNECTED,
                    ending.connectionGeneration, ending.configurationGeneration, eventStats = stats
                )
            }
        }
    }

    private fun report(
        kind: AccessibilityDiagnosticKind,
        reason: ReadRejection? = null,
        stats: (() -> EventDeliveryStats)? = null
    ) {
        diagnostics.emit(connectionTransition = kind == AccessibilityDiagnosticKind.CONNECTED) {
            val scope = connection.snapshot()
            AccessibilityDiagnostic(
                kind, scope.connectionGeneration, scope.configurationGeneration,
                reason = reason, eventStats = stats?.invoke()
            )
        }
    }

    private class Client(
        private val context: Context
    ) : AccessibilityClient, AccessibilityControl {
        override fun status(): AccessibilityStatus {
            val scope = connection.snapshot()
            return scope.status(authorization(context)).copy(
                windowRevision = scope.owner?.windowRevision?.get() ?: -1L,
                windowTopologyRevision = scope.owner?.windowTopologyRevision?.get() ?: -1L
            )
        }

        override fun setTarget(target: AccessibilityTarget?): AccessibilityStatus {
            val before = connection.snapshot()
            val after = connection.setTarget(target)
            if (before.configurationGeneration != after.configurationGeneration ||
                after.appliedGeneration != after.configurationGeneration
            ) after.owner?.scheduleConfiguration()
            return status()
        }

        override fun subscribe(observer: AccessibilityObserver): AccessibilityReadResult<AutoCloseable> =
            subscribeChecked { dispatcher.subscribe(observer) }

        override fun subscribePageFacts(observer: PageFactObserver): AccessibilityReadResult<AutoCloseable> {
            val result = subscribeChecked(allowPendingConfiguration = true) { dispatcher.subscribePageFacts(observer) }
            if (result is AccessibilityReadResult.Success) connection.snapshot().owner?.requestPageFact()
            return result
        }

        override fun requirePageFact(afterVersion: Long, notBeforeMillis: Long) {
            connection.snapshot().owner?.requestPageFact(afterVersion, notBeforeMillis)
        }

        override fun receivePageFact(afterVersion: Long, independent: Boolean): AccessibilityReadResult<PageSnapshot> {
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
                return AccessibilityReadResult.Rejected(ReadRejection.CALLER_THREAD)
            val scope = connection.snapshot()
            scope.rejection(authorization(context))?.let { return AccessibilityReadResult.Rejected(it) }
            val service = scope.owner ?: return AccessibilityReadResult.Rejected(ReadRejection.DISCONNECTED)
            val notBefore = if (independent) System.nanoTime() / 1_000_000L else -1L
            return dispatcher.receiveFact(afterVersion, notBefore, ::status, { epoch ->
                service.requestPageFact(afterVersion, notBefore, epoch)
            })
        }

        private fun subscribeChecked(allowPendingConfiguration: Boolean = false,
                                     register: () -> AutoCloseable?): AccessibilityReadResult<AutoCloseable> {
            val scope = connection.snapshot()
            scope.rejection(authorization(context))?.let {
                // Passive facts can report the actual unavailable configuration and
                // receive the first valid sample when the same service configures.
                // This does not authorize a platform read or an action.
                if (it != ReadRejection.NOT_CONFIGURED &&
                    !(allowPendingConfiguration &&
                        (it == ReadRejection.INITIALIZING || it == ReadRejection.CONFIGURATION_PENDING)))
                    return AccessibilityReadResult.Rejected(it)
            }
            val service = scope.owner ?: return AccessibilityReadResult.Rejected(ReadRejection.DISCONNECTED)
            val subscription = register()
                ?: return AccessibilityReadResult.Rejected(ReadRejection.SUBSCRIBER_LIMIT)
            val now = connection.snapshot()
            if (now.owner !== service ||
                now.connectionGeneration != scope.connectionGeneration ||
                authorization(context) != AccessibilityAuthorization.GRANTED
            ) {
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
                else ReadRejection.NOT_AUTHORIZED
            )
            val service = scope.owner ?: return AccessibilityReadResult.Rejected(ReadRejection.DISCONNECTED)
            val stats = dispatcher.stats()
            val now = connection.snapshot()
            return if (now.owner === service &&
                now.connectionGeneration == scope.connectionGeneration &&
                authorization(context) == AccessibilityAuthorization.GRANTED
            ) AccessibilityReadResult.Success(stats)
            else AccessibilityReadResult.Rejected(ReadRejection.STALE)
        }

        private fun <T> read(
            topologyOnly: Boolean = false,
            purpose: CapturePurpose = CapturePurpose.BUSINESS,
            screenshotRequest: Boolean = false,
            queryOperation: QueryOperation? = null,
            block: (WindowQuery) -> AccessibilityReadResult<T>
        ): AccessibilityReadResult<T> {
            val scope = connection.snapshot()
            val result = readCurrent(scope, topologyOnly, purpose, screenshotRequest, queryOperation, block)
            // Fault tree failures are reported with the actual scene part; avoid
            // submitting a duplicate ordinary query diagnostic before evidence handoff.
            if (screenshotRequest || purpose == CapturePurpose.FAULT_EVIDENCE) return result
            when (result) {
                is AccessibilityReadResult.Rejected -> diagnostics.emit {
                    AccessibilityDiagnostic(
                        AccessibilityDiagnosticKind.QUERY_REJECTED, scope.connectionGeneration,
                        scope.configurationGeneration, reason = result.reason,
                        queryOperation = queryOperation?.name,
                        queryStage = queryOperation?.let {
                            result.queryStage ?: (if (result.reason == ReadRejection.BUSY) QueryStage.ADMISSION else QueryStage.QUERY).name
                        }
                    )
                }
                is AccessibilityReadResult.Partial -> diagnostics.emit {
                    AccessibilityDiagnostic(
                        AccessibilityDiagnosticKind.QUERY_PARTIAL, scope.connectionGeneration,
                        scope.configurationGeneration, reason = result.reason,
                        queryOperation = queryOperation?.name,
                        queryStage = queryOperation?.let {
                            result.queryStage ?: QueryStage.QUERY.name
                        }
                    )
                }
                is AccessibilityReadResult.Success -> Unit
            }
            return result
        }

        private fun <T> readCurrent(
            scope: AccessibilityConnection.Snapshot<FreedomAccessibilityService>,
            topologyOnly: Boolean,
            purpose: CapturePurpose,
            screenshotRequest: Boolean,
            queryOperation: QueryOperation?,
            block: (WindowQuery) -> AccessibilityReadResult<T>
        ): AccessibilityReadResult<T> {
            fun reject(reason: ReadRejection, stage: QueryStage) =
                AccessibilityReadResult.Rejected(reason, queryStage = stage.name.takeIf { queryOperation != null })
            if (Looper.myLooper() == Looper.getMainLooper())
                return reject(ReadRejection.CALLER_THREAD, QueryStage.ADMISSION)
            val service = scope.owner ?: return reject(ReadRejection.DISCONNECTED, QueryStage.ADMISSION)
            val target = scope.target ?: return reject(ReadRejection.NOT_CONFIGURED, QueryStage.ADMISSION)
            val result = queryAdmission.run(screenshotRequest, purpose, queryOperation) { withinDeadline ->
                scope.rejection(authorization(context))?.let { return@run reject(it, QueryStage.ADMISSION) }
                // The actual WindowQuery still checks topology, package and obstruction.
                val revisionSource = if (topologyOnly) service.windowTopologyRevision else service.windowRevision
                val revision = revisionSource.get()
                val contentRevision = service.windowRevision.get()
                val scopeCurrent = {
                    connection.isCurrent(scope, AccessibilityAuthorization.GRANTED) &&
                        (purpose == CapturePurpose.FAULT_EVIDENCE ||
                            connection.snapshot().interruptCount == scope.interruptCount &&
                                revisionSource.get() == revision)
                }
                // Waiting cancellation limits further platform work (including editor
                // dispatch); it is not evidence of a changed platform scope.
                val current = { withinDeadline() && scopeCurrent() }
                if (!withinDeadline())
                    return@run reject(ReadRejection.BUDGET_TIME, QueryStage.WAIT_DEADLINE)
                if (!scopeCurrent() || authorization(context) != AccessibilityAuthorization.GRANTED)
                    return@run reject(ReadRejection.STALE, QueryStage.PRE_READ_SCOPE)
                val result = try {
                    block(WindowQuery(service, target.packageName, current))
                } catch (_: RuntimeException) {
                    reject(ReadRejection.PLATFORM_ERROR, QueryStage.PLATFORM_CALL)
                }
                if (!withinDeadline())
                    return@run reject(ReadRejection.BUDGET_TIME, QueryStage.WAIT_DEADLINE)
                if (scopeCurrent() && authorization(context) == AccessibilityAuthorization.GRANTED && scopeCurrent()) {
                    if (topologyOnly && queryOperation == QueryOperation.NODE_SNAPSHOT &&
                        purpose == CapturePurpose.BUSINESS && service.windowRevision.get() != contentRevision
                    ) when (result) {
                        is AccessibilityReadResult.Success -> AccessibilityReadResult.Partial(result.value, ReadRejection.STALE,
                            queryStage = QueryStage.POST_READ_CONTENT.name)
                        is AccessibilityReadResult.Partial -> result
                        is AccessibilityReadResult.Rejected -> result
                    } else result
                } else if (screenshotRequest && result is AccessibilityReadResult.Rejected) result
                else AccessibilityReadResult.Rejected(ReadRejection.STALE,
                    captureStage = CaptureStage.POST_CAPTURE.takeIf { screenshotRequest },
                    queryStage = QueryStage.POST_READ_SCOPE.name.takeIf { queryOperation != null })
            }
            // Busy callers never entered the platform block. Preserve structural
            // scope only; the caller must not infer a successful query or permission.
            if (result is AccessibilityReadResult.Rejected &&
                result.queryStage == QueryStage.TIMED_OUT_SLOT_OCCUPIED.name &&
                connection.isCurrent(scope, AccessibilityAuthorization.GRANTED) &&
                connection.snapshot().interruptCount == scope.interruptCount
            ) return result.copy(queryBlockedScope = scope.status(AccessibilityAuthorization.UNKNOWN))
            return result
        }

        override fun activeWindow(): AccessibilityReadResult<WindowSnapshot> =
            read(topologyOnly = true, queryOperation = QueryOperation.ACTIVE_WINDOW) { it.activeWindow() }

        override fun readPage(includeText: Boolean): AccessibilityReadResult<PageSnapshot> {
            val epoch = if (includeText) dispatcher.readEpoch() else null
            val result = capturePage(includeText)
            if (epoch != null) dispatcher.publishRead(epoch, result, ::status)
            return result
        }

        fun capturePage(includeText: Boolean): AccessibilityReadResult<PageSnapshot> {
            val before = status()
            var window: WindowSnapshot? = null
            var version = 0L
            var capturedAt = 0L
            val result = read(topologyOnly = true, queryOperation = QueryOperation.NODE_SNAPSHOT) { query ->
                query.nodeSnapshot(null, includeText, CapturePurpose.BUSINESS,
                    onWindowSelected = {
                        window = it
                        version = pageVersion.incrementAndGet()
                        capturedAt = System.nanoTime() / 1_000_000L
                    }, activeOnly = true)
            }
            if (result is AccessibilityReadResult.Rejected) return result
            val after = status()
            // The existing reader has checked the live window/root and bounded query.
            // A scope transition between request and result cannot produce a current fact.
            if (before.copy(windowRevision = after.windowRevision) != after ||
                after.authorization != AccessibilityAuthorization.GRANTED
            ) return AccessibilityReadResult.Rejected(ReadRejection.STALE,
                queryStage = QueryStage.POST_READ_SCOPE.name)
            val selected = checkNotNull(window)
            val nodes = when (result) {
                is AccessibilityReadResult.Success -> result.value
                is AccessibilityReadResult.Partial -> result.value
                is AccessibilityReadResult.Rejected -> return result
            }
            val reason = (result as? AccessibilityReadResult.Partial)?.reason
                ?: ReadRejection.STALE.takeIf { before.windowRevision != after.windowRevision }
            val page = PageSnapshot(selected, nodes, version, capturedAt,
                before, after, reason)
            return if (reason == null) AccessibilityReadResult.Success(page)
            else AccessibilityReadResult.Partial(page, reason,
                queryStage = (result as? AccessibilityReadResult.Partial)?.queryStage
                    ?: QueryStage.POST_READ_CONTENT.name.takeIf { reason == ReadRejection.STALE })
        }

        override fun validateActionWindow(
            expected: WindowSnapshot,
            area: ScreenBounds,
            includeText: Boolean?
        ): AccessibilityReadResult<NodeSnapshot?> =
            read(topologyOnly = includeText == null, queryOperation = QueryOperation.ACTION_WINDOW) { query ->
                val nodes: AccessibilityReadResult<NodeSnapshot?> = if (includeText == null) {
                    AccessibilityReadResult.Success(null)
                } else {
                    var selected: WindowSnapshot? = null
                    val sampled = query.nodeSnapshot(expected.windowId, includeText, CapturePurpose.BUSINESS,
                        onWindowSelected = { selected = it })
                    if (sampled is AccessibilityReadResult.Rejected) return@read sampled
                    if (selected != expected) return@read AccessibilityReadResult.Rejected(
                        ReadRejection.STALE, queryStage = QueryStage.WINDOW_SELECTION.name
                    )
                    sampled
                }
                // Check the actual trajectory and obstruction after sampling, in the same bounded lane.
                when (val window = query.validateActionWindow(expected, area)) {
                    is AccessibilityReadResult.Success -> nodes
                    is AccessibilityReadResult.Rejected -> window
                    is AccessibilityReadResult.Partial -> AccessibilityReadResult.Rejected(
                        window.reason, queryStage = window.queryStage
                    )
                }
            }

        override fun nodeSnapshot(
            windowId: Int?,
            includeText: Boolean,
            purpose: CapturePurpose,
            onWindowSelected: ((WindowSnapshot) -> Unit)?
        ): AccessibilityReadResult<NodeSnapshot> =
            read(topologyOnly = true, purpose = purpose, queryOperation = QueryOperation.NODE_SNAPSHOT) {
                it.nodeSnapshot(windowId, includeText, purpose, onWindowSelected)
            }

        override fun captureWindow(
            expected: WindowSnapshot?,
            expectedStatus: AccessibilityStatus,
            region: ScreenBounds?,
            purpose: CapturePurpose,
            onWindowSelected: ((WindowSnapshot) -> Unit)?,
            isCurrent: () -> Boolean
        ): AccessibilityReadResult<WindowImage> {
            val start = status()
            var selectedWindowId = expected?.windowId
            fun rejected(result: AccessibilityReadResult.Rejected) =
                diagnostics.captureRejected(start, purpose, selectedWindowId, result)
            if (!start.sameCaptureScope(expectedStatus, purpose) || !isCurrent())
                return rejected(AccessibilityReadResult.Rejected(ReadRejection.STALE, captureStage = CaptureStage.READ_ADMISSION))
            // A topology notification alone does not establish loss of fault target scope.
            // Verify real target identity and geometry, not overlap. Business scope remains exact.
            fun currentCaptureScope(): Boolean =
                status().sameCaptureScope(expectedStatus, purpose) && isCurrent()
            var image: WindowImage? = null
            val result = read(purpose = purpose, screenshotRequest = true) { query ->
                val value = query.captureWindow(expected, region, purpose, { window ->
                    selectedWindowId = window.windowId
                    onWindowSelected?.invoke(window)
                }, ::currentCaptureScope)
                if (value is AccessibilityReadResult.Success) image = value.value
                value
            }
            if (result is AccessibilityReadResult.Success && currentCaptureScope()) return result
            image?.close()
            return rejected(if (result is AccessibilityReadResult.Rejected)
                if (result.captureStage != null) result else result.copy(captureStage = CaptureStage.READ_ADMISSION)
            else AccessibilityReadResult.Rejected(ReadRejection.STALE, captureStage = CaptureStage.POST_CAPTURE))
        }

        override fun accessEditor(
            window: WindowSnapshot,
            target: EditorTarget,
            operation: EditorOperation,
            guard: EditorDispatchGuard
        ): EditorOutcome {
            var dispatched: EditorOutcome? = null
            val result = read(queryOperation = QueryOperation.EDITOR) { query ->
                val value = query.accessEditor(
                    window, target, operation,
                    EditorDispatchGuard { platform ->
                        guard.execute {
                            if (authorization(context) != AccessibilityAuthorization.GRANTED)
                                EditorOutcome.Rejected(EditorOutcome.Reason.CANCELLED)
                            else {
                                val receipt = try {
                                    platform()
                                } catch (_: RuntimeException) {
                                    if (operation is EditorOperation.Replace) EditorOutcome.Unknown
                                    else EditorOutcome.Rejected(EditorOutcome.Reason.UNAVAILABLE)
                                }
                                // Capture before any node/window recycling or authority-lock cleanup.
                                if (operation is EditorOperation.Replace &&
                                    (receipt == EditorOutcome.Accepted || receipt == EditorOutcome.Unknown)
                                )
                                    dispatched = receipt
                                receipt
                            }
                        }
                    }
                )
                AccessibilityReadResult.Success(value)
            }
            // A timed-out or interrupted caller must not consume a late receipt. A write
            // may already have been admitted; conservatively retain its unknown outcome.
            if (result is AccessibilityReadResult.Rejected &&
                result.queryStage in setOf(QueryStage.WAIT_DEADLINE.name, QueryStage.WAIT_INTERRUPTED.name)
            ) return if (operation is EditorOperation.Replace) EditorOutcome.Unknown
                else EditorOutcome.Rejected(if (result.reason == ReadRejection.STALE)
                    EditorOutcome.Reason.CANCELLED else EditorOutcome.Reason.UNAVAILABLE,
                    readReason = result.reason, queryStage = result.queryStage)
            // A completed own write can invalidate the revision. Preserve its receipt, never confirm text.
            dispatched?.let { return it }
            return when (result) {
                is AccessibilityReadResult.Success -> result.value
                is AccessibilityReadResult.Partial -> EditorOutcome.Rejected(EditorOutcome.Reason.UNAVAILABLE,
                    readReason = result.reason, queryStage = result.queryStage)
                is AccessibilityReadResult.Rejected -> EditorOutcome.Rejected(
                    when (result.reason) {
                        ReadRejection.BUSY -> EditorOutcome.Reason.BUSY
                        ReadRejection.NOT_TARGET, ReadRejection.NO_WINDOW -> EditorOutcome.Reason.TARGET_LOST
                        ReadRejection.NOT_AUTHORIZED, ReadRejection.DISCONNECTED,
                        ReadRejection.AUTHORIZATION_UNKNOWN -> EditorOutcome.Reason.CANCELLED
                        else -> EditorOutcome.Reason.UNAVAILABLE
                    },
                    queryBlockedScope = result.queryBlockedScope,
                    readReason = result.reason, queryStage = result.queryStage
                )
            }
        }

        override fun accessibilitySettingsComponent() = component(context)

        override fun accessibilitySettingsIntent() = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    }
}
