package com.freedom.runtime.control

import com.freedom.accessibility.api.*
import com.freedom.gesture.api.*
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.GestureCoordinateContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.runtime.api.*
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeoutException
import java.util.concurrent.ExecutionException
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** One runtime page supply, independent of business identity. */
class PublicRuntimeImpl(
    private val accessibility: AccessibilityClient
) : RuntimeControl, PublicRuntime, EditorRuntime, CaptureRuntime, AutoCloseable {
    private val lock = Any()
    @Volatile private var runtimeUiFactSink: ((RuntimeFact) -> Unit)? = null
    @Volatile private var runtimeArchiveFactSink: ((RuntimeFact) -> Unit)? = null
    @Volatile private var gestureSegmentSink: ((RuntimeFact) -> Unit)? = null
    private val factIssuer = Any()
    private val businesses = LinkedHashMap<String, RuntimeBusiness>()
    private val worker = ScheduledThreadPoolExecutor(1).apply {
        removeOnCancelPolicy = true
        setExecuteExistingDelayedTasksAfterShutdownPolicy(false)
    }
    // Only the tick worker schedules work. Blocking transaction calls must not occupy
    // that worker, which also reconciles service changes and cancels physical actions.
    private val execution = Executors.newSingleThreadExecutor()
    // The actual parent invocation (including slot cleanup) and direct result
    // consumer share one boundary outside the authority lock. Inline child
    // completion uses the same reentrant boundary.
    private val driverGate = ReentrantLock()
    private var executing: OperationLease? = null
    private var executionThread: Thread? = null
    private class PageCapture(val generation: RuntimeGeneration, val thread: Thread) {
        // The immutable platform sample belongs to this capture, not to a new
        // authority or cache. It is read and written only under the runtime lock.
        var sampledStatus: AccessibilityStatus? = null
        val result = CompletableFuture<AccessibilityReadResult<PageSnapshot>>()
    }
    private var capturing: PageCapture? = null
    private var generation = 0L
    private var running = false
    private var closed = false
    // Last accepted immutable observation. Current-use proof is evaluated separately.
    private var page: PageSnapshot? = null
    private var version = 0L
    private var evidenceEpoch = 0L
    private var platform: AccessibilityStatus? = null

    // The root lease and this stack are one operation slot; only the leaf may act.
    private var lease: OperationLease? = null

    private data class ChildFrame(
        val authorization: ChildAuthorization,
        val transaction: RuntimeTransaction,
        val onResult: (ChildAuthorization, ChildResult) -> Unit
    )

    private val children = ArrayList<ChildFrame>()
    private var returning: ChildFrame? = null
    private val admissionEvaluating = AtomicBoolean()

    // One unresolved action blocks handoff; the physical queue remains owned by gesture.
    private class GestureHost(
        val connection: Long,
        val api: GestureApi
    )

    private var gestureHost: GestureHost? = null

    private class PendingAction(
        val authorization: OperationAuthorization,
        val transaction: RuntimeTransaction,
        val host: GestureHost,
        val page: PageSnapshot,
        val request: GestureIntentRequest,
        val area: ScreenBounds,
        val taskId: String?,
        val topologyRevision: Long,
        val includeText: Boolean,
        val locateTarget: (PageSnapshot) -> ScreenBounds?,
        val expectedDraft: Pair<EditorTarget, String>?
    ) {
        var cancelRequested = false
        var reported = false
        var unknown = false
        var drained = false
        // Distinguish a reservation from an actual platform call, including a refused
        // call whose physical result is not yet known.
        var dispatchAttempted = false
        // Only recorded after the first actual platform dispatch is accepted.
        var dispatchTopologyRevision: Long? = null
    }

    private var pendingAction: PendingAction? = null
    // A final editor dispatch already admitted by the same operation channel.
    // Revocation does not claim a synchronous platform call has physically returned.
    private var editorInFlight = false

    /** A bounded two-action closing route belongs to the existing root operation slot. */
    private class ClosingNavigation(
        val owner: OperationLease,
        val sourceWindow: WindowSnapshot,
        val connectionGeneration: Long,
        val configurationGeneration: Long,
        val destination: String,
        val locate: (PageSnapshot) -> ScreenBounds?,
        val firstId: String,
        val expiresAt: Long
    ) {
        var firstCompleted = false
        var destinationVersion: Long? = null
        var secondId: String? = null
        var secondCompleted = false
        fun expired() = System.nanoTime() - expiresAt >= 0L
        fun sameWindow(evidence: PageSnapshot) =
            evidence.window.windowId == sourceWindow.windowId &&
                evidence.window.packageName == sourceWindow.packageName &&
                evidence.connectionGeneration == connectionGeneration &&
                evidence.configurationGeneration == configurationGeneration
    }

    private var closingNavigation: ClosingNavigation? = null

    // One bounded retry checkpoint for a genuinely undispatched action, scoped to its
    // original leaf and window. Own visualization events are not evidence of recovery.
    private data class UndispatchedRetry(
        val owner: OperationAuthorization,
        val window: WindowSnapshot,
        val intent: GestureIntent,
        val stage: Int,
        val notBefore: Long
    )

    private var undispatchedRetry: UndispatchedRetry? = null
    // A matching retry refusal in this automatic invocation, not a leaf-wide gate.
    private var deferredRetry: UndispatchedRetry? = null

    private fun remainingRetryMillis(wait: UndispatchedRetry): Long =
        if (wait.notBefore - System.nanoTime() <= 0L) 0L
        else TimeUnit.NANOSECONDS.toMillis((wait.notBefore - System.nanoTime()).coerceAtLeast(0L)) + 1L

    private var subscription: AutoCloseable? = null
    private var subscriptionEpoch = 0L
    private var pending: ScheduledFuture<*>? = null
    private var scheduleEpoch = 0L
    private var retry = 0
    private var lastUnavailable: Triple<ReadRejection, String?, String?>? = null
    private val retryDelays = longArrayOf(500, 1000, 2000, 5000, 10000, 30000)

    /** Composition only. The fact sink must be nonblocking; failures cannot govern the runtime. */
    fun installRuntimeFactSink(
        segmentSink: ((RuntimeFact) -> Unit)? = null,
        uiSink: ((RuntimeFact) -> Unit)? = null,
        archiveSink: ((RuntimeFact) -> Unit)? = null
    ) = synchronized(lock) {
        check(!closed && runtimeUiFactSink == null && runtimeArchiveFactSink == null &&
            gestureSegmentSink == null && !running) { "Runtime fact sinks must be installed once before start" }
        gestureSegmentSink = segmentSink
        runtimeUiFactSink = uiSink
        runtimeArchiveFactSink = archiveSink
    }

    private fun hasRuntimeFactConsumer() = runtimeUiFactSink != null || runtimeArchiveFactSink != null

    // Only called at existing authority transitions. No new queue, persistence, or decision state.
    private fun factLocked(
        kind: RuntimeFactKind,
        outcome: RuntimeFactOutcome = RuntimeFactOutcome.SUCCESS,
        reason: String? = null,
        evidence: PageSnapshot? = currentEvidenceLocked(),
        owner: OperationAuthorization? = currentAuthorizationLocked(),
        taskId: String? = owner?.rootTaskId ?: lease?.rootTaskId,
        actionId: String? = null,
        run: Long = owner?.generation?.value ?: evidence?.generation?.value ?: generation,
        roundOutcome: RuntimeRoundOutcome? = null,
        obstruction: WindowObstruction? = null,
        childResultStatus: ChildResult.Status? = null,
        nature: RuntimeFactNature = RuntimeFactNature.NORMAL,
        waitRequestId: String? = null,
        waitObject: String? = null,
        waitLimitMs: Long? = null,
        unknownEvent: NormalizedAccessibilityEvent? = null,
        gestureRequest: GestureIntentRequest? = null,
        gestureResult: GestureResult? = null,
        queryStage: String? = null,
        pageReadBoundary: String? = null
    ) {
        // Wait/driver diagnostics have no presentation effect or business consumer.
        val uiSink = when (kind) {
            RuntimeFactKind.WAIT_STARTED, RuntimeFactKind.WAIT_ENDED,
            RuntimeFactKind.EXECUTION_STARTED, RuntimeFactKind.EXECUTION_ENDED,
            RuntimeFactKind.ACTION_RECEIPT_WAIT_STARTED -> null
            else -> runtimeUiFactSink
        }
        val archiveSink = runtimeArchiveFactSink
        if (uiSink == null && archiveSink == null) return
        runCatching {
            // A historical report without proven platform evidence is still a real fact,
            // but must not be associated with an unrelated new page.
            val attributable = evidence != null || owner == null || currentAuthorizationLocked() === owner
            // Historical context is copied from already available facts only.
            // The observation worker obtains current platform evidence itself.
            val fallback = platform?.takeIf { attributable && run == generation }
            val scope = when {
                unknownEvent != null -> platform?.takeIf {
                    it.connectionGeneration == unknownEvent.connectionGeneration &&
                        it.configurationGeneration == unknownEvent.configurationGeneration
                }
                nature == RuntimeFactNature.FAULT -> fallback
                else -> null
            }
            // Shared identity is projected once. Presentation must receive it even
            // if archive-only evidence construction or delivery fails.
            val fact = RuntimeFact(
                kind = kind, outcome = outcome, generation = run, reason = reason,
                taskId = taskId, transactionId = diagnosticId(owner?.token),
                actionId = diagnosticId(actionId),
                pageVersion = null, windowId = null,
                connectionGeneration = evidence?.connectionGeneration ?: scope?.connectionGeneration
                    ?: fallback?.connectionGeneration,
                configurationGeneration = evidence?.configurationGeneration ?: scope?.configurationGeneration
                    ?: fallback?.configurationGeneration,
                windowRevision = null,
                nature = nature, waitRequestId = waitRequestId
            )
            // Capture the original source time/owner before invoking either consumer.
            val occurredAt = if (archiveSink != null &&
                (nature == RuntimeFactNature.FAULT || unknownEvent != null)) System.nanoTime() else null
            val archiveBusinessId = if (archiveSink != null)
                owner?.businessId ?: lease?.takeIf { it.rootTaskId == taskId }?.businessId
            else null
            uiSink?.let { runCatching { it(fact) } }
            if (archiveSink == null) return@runCatching

            val exactPage = evidence?.takeIf { value ->
                scope != null && value.generation.value == run &&
                    value.connectionGeneration == scope.connectionGeneration &&
                    value.configurationGeneration == scope.configurationGeneration &&
                    value.windowRevision == scope.windowRevision
            }?.version
            val context = if (occurredAt != null) AccessibilityFaultContext(
                scope, evidence?.window?.takeIf { window ->
                    scope != null && scope.target?.packageName == window.packageName &&
                        evidence.connectionGeneration == scope.connectionGeneration &&
                        evidence.configurationGeneration == scope.configurationGeneration
                }, occurredAt, exactPage
            ) else null
            val intent = gestureRequest?.intent
            val region = when (intent) {
                is GestureIntent.Tap -> intent.targetBounds
                is GestureIntent.DoubleTap -> intent.targetBounds
                is GestureIntent.VerticalSwipe -> intent.viewport
                is GestureIntent.HorizontalPagingSwipe -> intent.viewport
                is GestureIntent.CurvedSwipe -> intent.viewport
                is GestureIntent.DirectionalSwipe -> intent.viewport
                is GestureIntent.CalibrationSwipe -> intent.region
                null -> null
            }
            archiveSink(
                fact.copy(
                    pageVersion = evidence?.version, windowId = evidence?.window?.windowId,
                    windowRevision = evidence?.windowRevision ?: scope?.windowRevision
                        ?: fallback?.windowRevision?.takeIf { it >= 0 },
                    faultContext = context,
                    businessId = archiveBusinessId,
                    roundOutcome = roundOutcome, obstruction = obstruction,
                    parentTransactionId = (owner as? ChildAuthorization)?.parentToken?.takeIf {
                        kind in setOf(RuntimeFactKind.CHILD_AUTHORIZED, RuntimeFactKind.CHILD_RESULT_CONSUMED,
                            RuntimeFactKind.CHILD_RESULT_REJECTED)
                    }?.let(::diagnosticId),
                    childResultStatus = childResultStatus,
                    pageSnapshot = evidence.takeIf { kind == RuntimeFactKind.PAGE_SNAPSHOT || unknownEvent != null ||
                        (context != null && exactPage == it?.version) },
                    waitObject = waitObject, waitLimitMs = waitLimitMs,
                    unknownEvent = unknownEvent,
                    gestureKind = when (intent) {
                        is GestureIntent.Tap -> "TAP"
                        is GestureIntent.DoubleTap -> "DOUBLE_TAP"
                        is GestureIntent.VerticalSwipe -> "VERTICAL_SWIPE"
                        is GestureIntent.HorizontalPagingSwipe -> "HORIZONTAL_PAGING"
                        is GestureIntent.CurvedSwipe -> "CURVED_SWIPE"
                        is GestureIntent.DirectionalSwipe -> "DIRECTIONAL_SWIPE"
                        is GestureIntent.CalibrationSwipe -> "CALIBRATION_SWIPE"
                        null -> null
                    },
                    gestureDirection = when (intent) {
                        is GestureIntent.VerticalSwipe -> intent.direction.name
                        is GestureIntent.HorizontalPagingSwipe -> intent.direction.name
                        else -> null
                    },
                    gestureBounds = region?.let { ScreenBounds(it.left, it.top, it.right, it.bottom) },
                    gestureDurationMs = when (intent) {
                        is GestureIntent.Tap -> intent.durationMs
                        is GestureIntent.DoubleTap -> intent.durationMs
                        is GestureIntent.VerticalSwipe -> intent.durationMs
                        is GestureIntent.CurvedSwipe -> intent.durationMs
                        is GestureIntent.DirectionalSwipe -> intent.durationMs
                        is GestureIntent.CalibrationSwipe -> intent.durationMs
                        else -> null
                    },
                    gestureStatus = gestureResult?.status,
                    gestureReason = gestureResult?.reason?.takeIf { it.matches(Regex("[A-Za-z][A-Za-z0-9_]{0,95}")) },
                    generatedGestureStart = gestureResult?.generatedStart,
                    generatedGestureEnd = gestureResult?.generatedEnd,
                    queryStage = queryStage, pageReadBoundary = pageReadBoundary
                )
            )
        }
    }

    override fun reportPageFact(
        authorization: OperationAuthorization,
        reason: String,
        nature: RuntimeFactNature,
        actionId: String?
    ) {
        if (!hasRuntimeFactConsumer() || !reason.matches(Regex("[A-Z][A-Z0-9_]{0,95}"))) return
        synchronized(lock) {
            val issuer = when (authorization) {
                is OperationLease -> authorization.factIssuer
                is ChildAuthorization -> authorization.factIssuer
            }
            if (issuer !== factIssuer) return
            // Source provenance is not write permission. A late report cannot claim
            // another transaction's current page.
            val evidence = currentEvidenceLocked()?.takeIf { currentAuthorizationLocked() === authorization }
            factLocked(
                if (nature == RuntimeFactNature.FAULT) RuntimeFactKind.PAGE_FAULT else RuntimeFactKind.PAGE_ISSUE,
                if (nature == RuntimeFactNature.FAULT) RuntimeFactOutcome.FAILURE else RuntimeFactOutcome.UNKNOWN,
                reason, evidence = evidence, owner = authorization,
                actionId = actionId, nature = nature
            )
        }
    }

    override fun reportWaitFact(
        authorization: OperationAuthorization,
        waitId: () -> String,
        kind: RuntimeFactKind,
        result: () -> Pair<String, RuntimeFactOutcome>,
        waitObject: String?,
        waitLimitMs: Long?,
        actionId: String?
    ) {
        if (runtimeArchiveFactSink == null) return
        if (kind != RuntimeFactKind.WAIT_STARTED && kind != RuntimeFactKind.WAIT_ENDED) return
        val id = runCatching(waitId).getOrNull() ?: return
        val (reason, outcome) = runCatching(result).getOrNull() ?: return
        if (id.isBlank() || !reason.matches(Regex("[A-Z][A-Z0-9_]{0,95}"))) return
        synchronized(lock) {
            val issuer = when (authorization) {
                is OperationLease -> authorization.factIssuer
                is ChildAuthorization -> authorization.factIssuer
            }
            if (issuer !== factIssuer) return
            // A historical end retains its original identity, not a new leaf's page.
            factLocked(kind, outcome, reason,
                evidence = currentEvidenceLocked()?.takeIf { currentAuthorizationLocked() === authorization },
                owner = authorization, actionId = actionId,
                waitRequestId = diagnosticId(id), waitObject = waitObject, waitLimitMs = waitLimitMs)
        }
    }

    private fun actionFactLocked(
        action: PendingAction,
        kind: RuntimeFactKind,
        outcome: RuntimeFactOutcome = RuntimeFactOutcome.SUCCESS,
        reason: String? = null,
        obstruction: WindowObstruction? = null,
        faultConfirmed: Boolean = false,
        waitLimitMs: Long? = null,
        gestureResult: GestureResult? = null
    ) = factLocked(
        kind, outcome, reason, action.page, action.authorization, action.taskId,
        action.request.id, action.authorization.generation.value,
        obstruction = obstruction,
        nature = when {
            faultConfirmed -> RuntimeFactNature.FAULT
            kind == RuntimeFactKind.ACTION_RESULT && gestureResult?.status == GestureStatus.FAILED ->
                RuntimeFactNature.ANOMALY
            else -> RuntimeFactNature.NORMAL
        },
        waitLimitMs = waitLimitMs, gestureRequest = action.request, gestureResult = gestureResult
    )

    private fun rejectAdmission(
        reason: Admission.Reason,
        attemptedPage: PageSnapshot? = null
    ): Admission.Rejected =
        synchronized(lock) {
            // Refusal is a normal admission outcome, not a failed business operation.
            factLocked(
                RuntimeFactKind.ADMISSION, RuntimeFactOutcome.UNKNOWN, reason.name,
                evidence = attemptedPage ?: currentEvidenceLocked(), owner = null, taskId = null
            )
            Admission.Rejected(reason)
        }

    private fun rejectAction(
        reason: ActionResult.Reason,
        authorization: OperationAuthorization,
        request: GestureIntentRequest,
        pageVersion: Long
    ): ActionResult.Rejected =
        synchronized(lock) {
            factLocked(
                RuntimeFactKind.ACTION_SUBMISSION, RuntimeFactOutcome.FAILURE, reason.name,
                evidence = currentEvidenceLocked()?.takeIf { it.generation == authorization.generation && it.version == pageVersion },
                owner = authorization,
                taskId = lease?.takeIf {
                    it === authorization || children.any { frame -> frame.authorization === authorization }
                }?.rootTaskId,
                actionId = request.id, gestureRequest = request
            )
            ActionResult.Rejected(reason)
        }

    override fun start(): RuntimeGeneration =
        synchronized(lock) {
            check(!closed) { "Runtime is closed" }
            if (!running) {
                running = true
                generation++
                invalidateLocked()
                clearOwnershipLocked()
                platform = null
                retry = 0
                lastUnavailable = null
                factLocked(RuntimeFactKind.STARTED)
                scheduleLocked(0)
            }
            RuntimeGeneration(generation)
        }

    override fun stop() = synchronized(lock) { stopLocked("USER_STOP") }

    private fun stopLocked(reason: String) {
        if (running) factLocked(RuntimeFactKind.STOPPED, reason = reason)
        running = false
        // Finish the logical wait, not the physical capture. Its original owner
        // alone releases the occupied slot after actual completion.
        capturing?.result?.complete(AccessibilityReadResult.Rejected(ReadRejection.STALE))
        clearOwnershipLocked(reason)
        invalidateLocked()
        generation++
        platform = null
        scheduleEpoch++
        pending?.cancel(false)
        pending = null
        unsubscribeLocked()
    }

    override fun isRunning() = synchronized(lock) { running }

    fun register(business: RuntimeBusiness): Boolean =
        synchronized(lock) {
            if (closed || business.id.isBlank() || businesses.containsKey(business.id) || businesses.size >= 32) false
            else {
                businesses[business.id] = business
                invalidateLocked()
                scheduleLocked(0)
                true
            }
        }

    internal fun unregister(id: String): Boolean =
        synchronized(lock) {
            val removed = businesses.remove(id) != null
            if (lease?.businessId == id) clearOwnershipLocked("BUSINESS_UNREGISTERED")
            if (removed) {
                invalidateLocked()
                scheduleLocked(0)
            }
            removed
        }

    private fun clearOwnershipLocked(
        reason: String = "PLATFORM_SCOPE_CHANGED",
        roundOutcome: RuntimeRoundOutcome? = null,
        evidence: PageSnapshot? = currentEvidenceLocked()
    ) {
        if (lease != null) factLocked(
            RuntimeFactKind.OWNERSHIP_RELEASED, reason = reason,
            evidence = evidence,
            owner = currentAuthorizationLocked() ?: lease,
            roundOutcome = roundOutcome
        )
        if (executing === lease && executionThread !== Thread.currentThread()) {
            executionThread?.interrupt()
        }
        lease = null
        closingNavigation = null
        undispatchedRetry = null
        children.clear()
        returning = null
        // Revocation denies the final guard immediately; never enter the engine under this lock.
        pendingAction?.let { action ->
            if (!action.cancelRequested) {
                action.cancelRequested = true
                actionFactLocked(action, RuntimeFactKind.ACTION_CANCEL_REQUESTED, reason = reason)
                if (!closed) worker.execute { runCatching { action.host.api.cancel(action.request.id) } }
            }
        }
    }

    private fun currentAuthorizationLocked(): OperationAuthorization? =
        if (returning != null) null else children.lastOrNull()?.authorization ?: lease

    private fun ownsLocked(authorization: OperationAuthorization): Boolean =
        running && !closed && authorization.generation.value == generation &&
            currentAuthorizationLocked() === authorization

    // Currentness checks the exact accepted observation and its live scope.
    // Installation is the separate ownership/eligibility boundary.
    private fun freshEvidenceLocked(evidence: PageSnapshot, now: AccessibilityStatus): Boolean =
        page === evidence && now.rejection() == null &&
            now.connectionGeneration == evidence.connectionGeneration &&
            now.configurationGeneration == evidence.configurationGeneration &&
            now.windowRevision == evidence.windowRevision &&
            now.target?.packageName == evidence.window.packageName

    private fun currentEvidenceLocked(): PageSnapshot? =
        platform?.let { now -> page?.takeIf { freshEvidenceLocked(it, now) } }

    private fun needsPageTextLocked(): Boolean =
        businesses.values.any { it.needsPageText } ||
            children.lastOrNull()?.transaction?.needsPageText == true

    private fun invalidateLocked() {
        evidenceEpoch++
        page = null
    }

    private fun unsubscribeLocked() {
        subscriptionEpoch++
        subscription?.close()
        subscription = null
    }

    private fun currentRun(expected: RuntimeGeneration) = running && generation == expected.value

    private fun AccessibilityStatus.rejection(): ReadRejection? =
        when {
            authorization == AccessibilityAuthorization.UNKNOWN -> ReadRejection.AUTHORIZATION_UNKNOWN
            authorization != AccessibilityAuthorization.GRANTED -> ReadRejection.NOT_AUTHORIZED
            !bound -> ReadRejection.DISCONNECTED
            !initialized -> ReadRejection.INITIALIZING
            target == null -> ReadRejection.NOT_CONFIGURED
            !configurationApplied -> ReadRejection.CONFIGURATION_PENDING
            else -> null
        }

    private fun AccessibilityStatus.scope() = copy(windowRevision = 0L, windowTopologyRevision = 0L)

    /** Match the query owner's detached structural fact to an existing authorization check.
     * No platform read or new operation gate is performed to classify a busy result. */
    private fun queryBlockedInScope(blocked: AccessibilityStatus?, checked: AccessibilityStatus): Boolean =
        blocked != null && checked.rejection() == null &&
            blocked == checked.scope().copy(authorization = AccessibilityAuthorization.UNKNOWN)

    /** Platform scope changes revoke old evidence/lease, ordinary page changes do not. */
    private fun reconcileLocked(now: AccessibilityStatus) {
        val previous = platform
        if (previous?.scope() != now.scope() || now.rejection() != null) {
            capturing?.let { capture ->
                // Do not cancel a new capture before it has sampled its scope.
                if (capture.sampledStatus?.let { it.scope() != now.scope() } == true) {
                    capture.result.complete(AccessibilityReadResult.Rejected(
                        now.rejection() ?: ReadRejection.STALE))
                }
            }
            if (previous != now || subscription != null || lease != null) {
                invalidateLocked()
                clearOwnershipLocked()
                unsubscribeLocked()
            }
        } else if (previous.windowTopologyRevision != now.windowTopologyRevision) {
            invalidateLocked()
        }
        // Ordinary content revisions request a new observation. They do not erase
        // the already acquired fact; current-use proof still requires a fresh sample.
        platform = now
        if (closingNavigation?.expired() == true) {
            clearOwnershipLocked("CLOSING_NAVIGATION_EXPIRED", RuntimeRoundOutcome.DEFERRED)
            invalidateLocked()
        }
        if (previous?.scope() != now.scope()) factLocked(
            RuntimeFactKind.PLATFORM_CHANGED,
            if (now.rejection() == null) RuntimeFactOutcome.SUCCESS else RuntimeFactOutcome.UNKNOWN,
            reason = now.rejection()?.name, evidence = null
        )
    }

    /** At most one scheduled recheck; bursts cannot accumulate a queue of tree reads. */
    private fun scheduleLocked(delay: Long) {
        if (!running || closed) return
        if (pending?.let { !it.isDone && it.getDelay(TimeUnit.MILLISECONDS) <= delay } == true) return
        pending?.cancel(false)
        val ticket = ++scheduleEpoch
        pending = worker.schedule({
            val expected = synchronized(lock) {
                if (!running || ticket != scheduleEpoch) null
                else {
                    pending = null;
                    RuntimeGeneration(generation)
                }
            }
            expected?.let(::tick)
        }, delay, TimeUnit.MILLISECONDS)
    }

    private fun tick(expected: RuntimeGeneration) {
        var droveAdmitted = false
        val reason = try {
            val now = synchronized(lock) {
                if (!currentRun(expected)) return
                accessibility.status().also { reconcileLocked(it) }
            }
            val unavailable = now.rejection() ?: ensureSubscription(expected, now)
            if (unavailable != null) {
                reportUnavailable(expected, unavailable)
                unavailable
            } else {
                // The authorized driver and the observer already have separate workers.
                // Do not make an admitted step wait for a scheduled observation.
                if (synchronized(lock) { currentRun(expected) && lease != null })
                    droveAdmitted = driveAutomatic(expected, null) == true
                if (synchronized(lock) { needsScheduledCaptureLocked(expected) }) {
                    when (val result = observePage(expected, scheduled = true)) {
                        is AccessibilityReadResult.Success -> null
                        is AccessibilityReadResult.Partial -> synchronized(lock) {
                            result.reason.takeUnless { currentEvidenceLocked() === result.value }
                        }
                        is AccessibilityReadResult.Rejected -> result.reason
                    }
                } else null // healthy passive runtime: inspect status only
            }
        } catch (_: RuntimeException) {
            synchronized(lock) {
                if (!currentRun(expected)) return
                invalidateLocked()
                clearOwnershipLocked()
                unsubscribeLocked()
                platform = null
            }
            reportUnavailable(expected, ReadRejection.PLATFORM_ERROR)
            ReadRejection.PLATFORM_ERROR
        }
        val automatic = if (droveAdmitted) true else driveAutomatic(expected, reason)
        synchronized(lock) {
            if (!currentRun(expected) || automatic == true) return
            if (automatic == null) {
                retry = 0
                scheduleLocked(1000)
            } else {
                scheduleRetryLocked()
            }
        }
    }

    private fun scheduleRetryLocked() {
        val delay = retryDelays[retry]
        if (retry < retryDelays.lastIndex) retry++
        val remaining = currentEvidenceLocked()?.takeIf { lease == null && businesses.values.any { it.automatic } }
            ?.let { (retryDelays.last() - (System.nanoTime() / 1_000_000L - it.capturedAtMillis)).coerceAtLeast(0L) }
        scheduleLocked(if (remaining == null) delay else minOf(delay, remaining))
    }

    /** One common wakeup resource and one in-flight invocation; the business chooses its normal cadence. */
    private fun driveAutomatic(expected: RuntimeGeneration, readFailure: ReadRejection?): Boolean? {
        val root = synchronized(lock) {
            if (!currentRun(expected)) return null
            // The tick reconciles platform lifecycle before reaching this decision.
            // A local read result is not a second admission for an existing owner.
            if (subscription == null) return false
            if (executing != null) {
                scheduleLocked(1000)
                return true
            }
            // A result is being consumed by the direct parent. Neither side owns
            // a new execution step until that existing handoff finishes.
            if (returning != null || businesses.values.none { it.automatic } ||
                editorInFlight || pendingAction?.reported == false
            ) return null
            // Only admission requires a positive current page here. Every actual UI write
            // still requires current leaf authority, fresh target evidence and the physical guard.
            if (lease == null && (currentEvidenceLocked() == null || readFailure != null)) return false
            lease
        }
        val issued = root ?: (admit(null) as? Admission.Granted)?.lease ?: return false
        synchronized(lock) {
            if (!currentRun(expected) || lease !== issued || executing != null || returning != null) return false
            val business = businesses[issued.businessId]?.takeIf { it.automatic } ?: return null
            executing = issued
            deferredRetry = null
            scheduleLocked(1000)
            execution.execute {
                driverGate.withLock {
                    var nextDelay: Long? = null
                    // The actual driver call, not a scheduler poll or business completion.
                    // Its original leaf is kept even if the call grants a child or is revoked.
                    var invocationOwner: OperationAuthorization? = null
                    var invocationId: String? = null
                    var invocationReturned = false
                    var interruptionOutcome: RuntimeFactOutcome? = null
                    try {
                        val active = synchronized(lock) {
                            executionThread = Thread.currentThread()
                            (currentRun(expected) && lease === issued && returning == null).also { active ->
                                if (active && hasRuntimeFactConsumer()) {
                                    invocationOwner = currentAuthorizationLocked()
                                    if (runtimeArchiveFactSink != null) invocationOwner?.let { owner ->
                                        invocationId = diagnosticId(UUID.randomUUID().toString())
                                        factLocked(RuntimeFactKind.EXECUTION_STARTED, RuntimeFactOutcome.UNKNOWN,
                                            "DRIVER_INVOCATION_STARTED", owner = owner,
                                            waitRequestId = invocationId)
                                    }
                                }
                            }
                        }
                        if (active) {
                            nextDelay = business.execute(issued)
                            invocationReturned = true
                        }
                    } catch (_: InterruptedException) {
                        synchronized(lock) {
                            // Revocation deliberately interrupts the old driver. Consume that
                            // cancellation here, not as an uncaught process-level exception.
                            interruptionOutcome = if (!currentRun(expected) || lease !== issued) {
                                RuntimeFactOutcome.CANCELLED
                            } else {
                                factLocked(
                                    RuntimeFactKind.CALLBACK_FAILED, RuntimeFactOutcome.FAILURE,
                                    "BUSINESS_STEP_INTERRUPTED", owner = invocationOwner ?: issued,
                                    nature = RuntimeFactNature.FAULT
                                )
                                RuntimeFactOutcome.FAILURE
                            }
                        }
                    } catch (_: RuntimeException) {
                        synchronized(lock) {
                            if (currentRun(expected) && lease === issued) {
                                factLocked(
                                    RuntimeFactKind.CALLBACK_FAILED, RuntimeFactOutcome.FAILURE,
                                    "BUSINESS_STEP_FAILED", owner = issued, nature = RuntimeFactNature.FAULT
                                )
                            }
                        }
                    } finally {
                        synchronized(lock) {
                            if (invocationId != null) invocationOwner?.let { owner ->
                                factLocked(RuntimeFactKind.EXECUTION_ENDED,
                                    interruptionOutcome ?: if (invocationReturned) RuntimeFactOutcome.SUCCESS
                                    else RuntimeFactOutcome.UNKNOWN,
                                    when (interruptionOutcome) {
                                        RuntimeFactOutcome.CANCELLED -> "DRIVER_INVOCATION_CANCELLED"
                                        RuntimeFactOutcome.FAILURE -> "DRIVER_INVOCATION_INTERRUPTED"
                                        else -> if (invocationReturned) "DRIVER_INVOCATION_RETURNED" else "DRIVER_INVOCATION_ABORTED"
                                    },
                                    owner = owner, evidence = currentEvidenceLocked()?.takeIf { currentAuthorizationLocked() === owner },
                                    waitRequestId = invocationId)
                            }
                            executionThread = null
                            executing = null
                            val remaining = deferredRetry?.takeIf {
                                it === undispatchedRetry && ownsLocked(it.owner) &&
                                    (currentEvidenceLocked() == null || it.window == currentEvidenceLocked()?.window)
                            }?.let(::remainingRetryMillis) ?: 0L
                            deferredRetry = null
                            if (currentRun(expected)) {
                                // A fresh page means no outstanding page-change wakeup is needed.
                                // Replace the in-flight heartbeat with the normal step cadence.
                                if (currentEvidenceLocked() != null) {
                                    pending?.cancel(false)
                                    pending = null
                                    scheduleEpoch++
                                }
                                val delay = nextDelay
                                if (lease !== issued) {
                                    retry = 0
                                    scheduleLocked(0)
                                } else if (remaining > 0L) {
                                    // Only the step that actually retried the blocked intent is deferred.
                                    scheduleLocked(maxOf(remaining, delay?.coerceIn(0L, retryDelays.last()) ?: 0L))
                                } else if (delay != null) {
                                    retry = 0
                                    scheduleLocked(delay.coerceIn(0L, retryDelays.last()))
                                } else {
                                    scheduleRetryLocked()
                                }
                            } else if (running) {
                                scheduleLocked(0)
                            }
                        }
                        // Restore interruption after the existing cleanup and diagnostic closure.
                        // The executor isolates the flag before running its next invocation.
                        if (interruptionOutcome != null) Thread.currentThread().interrupt()
                    }
                }
            }
        }
        return true
    }

    private fun ensureSubscription(
        expected: RuntimeGeneration,
        now: AccessibilityStatus
    ): ReadRejection? {
        val ticket = synchronized(lock) {
            if (!currentRun(expected) || platform?.scope() != now.scope()) return ReadRejection.STALE
            if (subscription != null) return null
            ++subscriptionEpoch
        }
        val result = accessibility.subscribe(object : AccessibilityObserver {
            override fun onEvent(event: NormalizedAccessibilityEvent) =
                synchronized(lock) {
                    if (!currentRun(expected) ||
                        ticket != subscriptionEpoch ||
                        event.connectionGeneration != now.connectionGeneration ||
                        event.configurationGeneration != now.configurationGeneration
                    ) return@synchronized
                    val revision = event.windowRevision
                    val previous = platform
                    // Preserve the existing source classification before invalidating the
                    // current immutable snapshot. A topology signal proves neither a user
                    // operation nor a failure, including when its revision is already covered.
                    val observed = page
                    // A target notification can establish a window change signal, not its cause.
                    // Ordinary same-window content notifications alone establish no such change.
                    val unknownReason = when {
                        event.invalidationOnly -> "INVALIDATION_ONLY"
                        observed != null && revision != null && revision > observed.windowRevision &&
                            event.sourcePackage == observed.window.packageName && event.windowId >= 0 &&
                            pendingAction == null && !editorInFlight -> when {
                                event.windowId != observed.window.windowId -> "TARGET_OTHER_WINDOW_UNATTRIBUTED"
                                event.eventType == android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ->
                                    "TARGET_WINDOW_STATE_UNATTRIBUTED"
                                else -> null
                            }
                        else -> null
                    }
                    if (unknownReason != null && !event.repeatedObservation) {
                        val owner = currentAuthorizationLocked()
                        factLocked(RuntimeFactKind.UNKNOWN_EVENT, RuntimeFactOutcome.UNKNOWN,
                            unknownReason, owner = owner, taskId = owner?.rootTaskId,
                            actionId = pendingAction?.takeIf { it.authorization === owner }?.request?.id,
                            evidence = page, unknownEvent = event, nature = RuntimeFactNature.UNKNOWN)
                    }
                    if (revision != null && previous != null &&
                        previous.connectionGeneration == event.connectionGeneration &&
                        previous.configurationGeneration == event.configurationGeneration &&
                        previous.windowRevision >= revision &&
                        currentEvidenceLocked()?.windowRevision?.let { it >= revision } == true
                    ) return@synchronized // The installed page, not just platform status, covers this event.
                    if (revision == null) {
                        // Unstamped sources have no proof of coverage.
                        invalidateLocked()
                    } else {
                        val fresh = runCatching { accessibility.status() }.getOrNull()
                        if (fresh == null) invalidateLocked()
                        else {
                            reconcileLocked(fresh)
                            if (fresh.windowRevision < revision) invalidateLocked()
                        }
                    }
                    retry = 0
                    scheduleLocked(100)
                }
        })
        return synchronized(lock) {
            when (result) {
                is AccessibilityReadResult.Success -> {
                    if (!currentRun(expected) || ticket != subscriptionEpoch || platform?.scope() != now.scope()) {
                        result.value.close()
                        ReadRejection.STALE
                    } else {
                        subscription = result.value
                        null
                    }
                }
                is AccessibilityReadResult.Partial -> {
                    result.value.close();
                    result.reason
                }
                is AccessibilityReadResult.Rejected -> result.reason
            }
        }
    }

    private fun needsScheduledCaptureLocked(expected: RuntimeGeneration): Boolean {
        if (!currentRun(expected) || editorInFlight || pendingAction?.reported == false || capturing != null) return false
        val current = currentEvidenceLocked()
        // A missing current observation is an observation need, even while the
        // sole business is waiting in its driver. The existing capture slot
        // still shares explicit reads and excludes physical writes.
        return current == null || executing == null && lease == null &&
            businesses.values.any { it.automatic } &&
            System.nanoTime() / 1_000_000L - current.capturedAtMillis >= retryDelays.last()
    }

    override fun requestPage(
        authorization: OperationAuthorization,
        demand: PageDemand
    ): AccessibilityReadResult<PageSnapshot> =
        supplyPage(authorization.generation, authorization = authorization, demand = demand)

    /** Runtime-owned observation, including unowned admission and handoff intervals. */
    internal fun observePage(expected: RuntimeGeneration? = null, scheduled: Boolean = false): AccessibilityReadResult<PageSnapshot> {
        val run = expected ?: synchronized(lock) {
            if (!running) return AccessibilityReadResult.Rejected(ReadRejection.DISCONNECTED)
            RuntimeGeneration(generation)
        }
        return supplyPage(run, scheduled)
    }

    private fun PageDemand.acceptsSample(evidence: PageSnapshot, existing: Boolean): Boolean =
        when (this) {
            PageDemand.Existing, PageDemand.Current -> true
            is PageDemand.Independent ->
                (!existing || afterVersion != null || notBeforeMillis != null) &&
                    (afterVersion == null || evidence.version > afterVersion) &&
                    (notBeforeMillis == null || evidence.capturedAtMillis >= notBeforeMillis)
        }

    private fun supplyPage(
        expected: RuntimeGeneration,
        scheduled: Boolean = false,
        authorization: OperationAuthorization? = null,
        demand: PageDemand = PageDemand.Current
    ): AccessibilityReadResult<PageSnapshot> {
        val (capture, owner) = synchronized(lock) {
            if (authorization != null && !running) return AccessibilityReadResult.Rejected(ReadRejection.DISCONNECTED)
            if (!currentRun(expected)) return AccessibilityReadResult.Rejected(ReadRejection.STALE)
            if (authorization != null) {
                val now = accessibility.status()
                reconcileLocked(now)
                now.rejection()?.let { return AccessibilityReadResult.Rejected(it) }
                if (!ownsLocked(authorization))
                    return AccessibilityReadResult.Rejected(ReadRejection.STALE)
                val current = page?.takeIf {
                    currentPageUsableLocked(authorization, it, now) && demand.acceptsSample(it, existing = true)
                }
                if (current != null) return current.partialReason?.let {
                    AccessibilityReadResult.Partial(current, it, queryStage = current.queryStage)
                } ?: AccessibilityReadResult.Success(current)
                if (demand === PageDemand.Existing)
                    return AccessibilityReadResult.Rejected(ReadRejection.STALE)
            }
            if (editorInFlight || pendingAction?.reported == false)
                return AccessibilityReadResult.Rejected(ReadRejection.BUSY)
            val existing = capturing
            if (existing != null) {
                // The scheduler must not wait for a business capture, or reenter its own
                // callbacks. Other callers consume the same completed observation.
                if (scheduled || existing.thread === Thread.currentThread() || existing.generation != expected)
                    return AccessibilityReadResult.Rejected(ReadRejection.BUSY)
                existing to false
            } else {
                // A tick can have become redundant since it first checked the page.
                if (scheduled && !needsScheduledCaptureLocked(expected))
                    return currentEvidenceLocked()?.let { evidence ->
                        evidence.partialReason?.let { AccessibilityReadResult.Partial(evidence, it, queryStage = evidence.queryStage) }
                            ?: AccessibilityReadResult.Success(evidence)
                    } ?: AccessibilityReadResult.Rejected(ReadRejection.BUSY)
                PageCapture(expected, Thread.currentThread()).also { capturing = it } to true
            }
        }
        if (!owner) {
            val result = try {
                // Local bounded wait for the existing shared capture, including
                // its current completion contract. This is not a platform query deadline.
                capture.result.get(4500L, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                return synchronized(lock) {
                    if (!currentRun(expected)) AccessibilityReadResult.Rejected(ReadRejection.STALE)
                    else AccessibilityReadResult.Rejected(ReadRejection.BUDGET_TIME,
                        queryStage = "PAGE_CAPTURE_WAIT_DEADLINE")
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return AccessibilityReadResult.Rejected(ReadRejection.STALE)
            } catch (_: ExecutionException) {
                return AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR)
            }
            return synchronized(lock) {
                if (!currentRun(expected)) return@synchronized AccessibilityReadResult.Rejected(ReadRejection.STALE)
                validateRequestedDeliveryLocked(capture, result, authorization, demand)
            }
        }
        var result: AccessibilityReadResult<PageSnapshot> = AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR)
        try {
            result = capturePageOnce(expected, capture)
        } finally {
            synchronized(lock) {
                capturing = null
                // A stop or actual scope change may already have ended the wait.
                // Completion cannot overwrite that terminal result.
                capture.result.complete(result)
            }
        }
        val completed = capture.result.getNow(result)
        return if (authorization == null) completed else synchronized(lock) {
            validateRequestedDeliveryLocked(capture, completed, authorization, demand)
        }
    }

    private fun validateRequestedDeliveryLocked(
        capture: PageCapture,
        result: AccessibilityReadResult<PageSnapshot>,
        authorization: OperationAuthorization?,
        demand: PageDemand
    ): AccessibilityReadResult<PageSnapshot> {
        val delivered = when (result) {
            is AccessibilityReadResult.Success -> validateCompleteDeliveryLocked(capture, result)
            is AccessibilityReadResult.Partial -> validatePartialDeliveryLocked(capture, result)
            is AccessibilityReadResult.Rejected -> return result
        }
        if (authorization == null || delivered is AccessibilityReadResult.Rejected) return delivered
        if (!ownsLocked(authorization)) return AccessibilityReadResult.Rejected(ReadRejection.STALE)
        val evidence = pageOrNull(delivered) ?: return delivered
        if (!demand.acceptsSample(evidence, existing = false))
            return AccessibilityReadResult.Rejected(ReadRejection.STALE)
        if (delivered is AccessibilityReadResult.Success &&
            platform?.let { currentPageUsableLocked(authorization, evidence, it) } != true)
            return AccessibilityReadResult.Rejected(ReadRejection.STALE)
        return delivered
    }

    private fun validateCompleteDeliveryLocked(
        capture: PageCapture,
        result: AccessibilityReadResult.Success<PageSnapshot>
    ): AccessibilityReadResult<PageSnapshot> {
        if (!currentRun(capture.generation)) return AccessibilityReadResult.Rejected(ReadRejection.STALE)
        val now = accessibility.status()
        reconcileLocked(now)
        val evidence = result.value
        if (freshEvidenceLocked(evidence, now)) return result

        // The accepted observation can outlive its current-use proof during
        // synchronous notification. Preserve the exact sampled nodes only when
        // a forward content revision is the sole loss of freshness.
        if (page === evidence && now.windowRevision > evidence.windowRevision &&
            capture.sampledStatus?.copy(windowRevision = now.windowRevision) == now &&
            now.rejection() == null
        ) {
            return AccessibilityReadResult.Partial(
                evidence.copy(
                    partialReason = ReadRejection.STALE,
                    windowRevisionAtDeliveryCheck = now.windowRevision,
                    queryStage = "PAGE_DELIVERY_CONTENT_CHANGED"
                ),
                ReadRejection.STALE, queryStage = "PAGE_DELIVERY_CONTENT_CHANGED"
            )
        }
        // Scope/topology loss, explicit invalidation, replacement, and failed
        // ownership resolution are not ordinary content changes.
        return AccessibilityReadResult.Rejected(ReadRejection.STALE)
    }

    private fun validatePartialDeliveryLocked(
        capture: PageCapture,
        result: AccessibilityReadResult.Partial<PageSnapshot>
    ): AccessibilityReadResult<PageSnapshot> {
        if (!currentRun(capture.generation)) return AccessibilityReadResult.Rejected(ReadRejection.STALE)
        val now = accessibility.status()
        reconcileLocked(now)
        now.rejection()?.let { return AccessibilityReadResult.Rejected(it) }
        // Content revision alone does not invalidate a detached partial fact.
        // The sampled platform scope and topology must still match.
        if (capture.sampledStatus?.copy(windowRevision = now.windowRevision) != now)
            return AccessibilityReadResult.Rejected(ReadRejection.STALE)

        // Preserve the original read limitation and capture interval independently
        // of a later content revision. No current-use permission follows from this.
        return if (result.value.windowRevisionAtDeliveryCheck == now.windowRevision) result
        else result.copy(value = result.value.copy(windowRevisionAtDeliveryCheck = now.windowRevision))
    }

    private fun capturePageOnce(
        expected: RuntimeGeneration,
        inFlight: PageCapture
    ): AccessibilityReadResult<PageSnapshot> {
        var captureEpoch: Long? = null
        try {
            val (before, capture) = synchronized(lock) {
                if (!currentRun(expected)) return AccessibilityReadResult.Rejected(ReadRejection.STALE)
                captureEpoch = evidenceEpoch
                val status = accessibility.status()
                reconcileLocked(status)
                // A reserved gesture owns the action interval until its result. Keep
                // status/event reconciliation live, but do not compete for platform reads.
                // UNKNOWN results still hold the write slot until physical drain.
                if (editorInFlight || pendingAction?.reported == false) return AccessibilityReadResult.Rejected(ReadRejection.BUSY)
                // Starting an observation does not withdraw still-current evidence.
                // Actual scope changes and failed observations retain their existing invalidation paths.
                captureEpoch = evidenceEpoch
                inFlight.sampledStatus = status
                status to Triple(evidenceEpoch, needsPageTextLocked(), subscription != null)
            }

            fun reject(failure: AccessibilityReadResult.Rejected, boundary: String): AccessibilityReadResult.Rejected {
                reportUnavailable(expected, failure.reason, capture.first,
                    failure.queryBlockedScope?.takeIf { queryBlockedInScope(it, before) },
                    queryStage = failure.queryStage, pageReadBoundary = boundary)
                return failure
            }
            fun reject(reason: ReadRejection, boundary: String) =
                reject(AccessibilityReadResult.Rejected(reason), boundary)
            before.rejection()?.let { return reject(it, "CAPTURE_ADMISSION") }
            if (!capture.third) return reject(ReadRejection.BUSY, "CAPTURE_ADMISSION")
            val windowRead = accessibility.activeWindow()
            val window = when (val read = windowRead) {
                is AccessibilityReadResult.Success -> read.value
                is AccessibilityReadResult.Partial -> return reject(
                    AccessibilityReadResult.Rejected(read.reason, queryStage = read.queryStage), "INITIAL_WINDOW")
                is AccessibilityReadResult.Rejected -> return reject(read, "INITIAL_WINDOW")
            }
            if (window.packageName != before.target?.packageName || !window.isActive)
                return reject(ReadRejection.NOT_TARGET, "INITIAL_WINDOW")
            // An actual different window is positive invalidation evidence, even if its
            // notification has not arrived. A local read failure must not preserve that old page.
            val nodeScope = synchronized(lock) {
                if (!currentRun(expected))
                    return AccessibilityReadResult.Rejected(ReadRejection.STALE)
                val status = accessibility.status()
                reconcileLocked(status)
                if (evidenceEpoch != capture.first ||
                    status.copy(windowRevision = before.windowRevision) != before)
                    return AccessibilityReadResult.Rejected(ReadRejection.STALE)
                if (page?.let { it.window != window } == true) page = null
                // Content changes before the node query do not invalidate nodes not yet read.
                status
            }
            val nodeRead = accessibility.nodeSnapshot(window.windowId, capture.second)
            val nodes = when (nodeRead) {
                is AccessibilityReadResult.Success -> nodeRead.value
                is AccessibilityReadResult.Partial -> nodeRead.value
                is AccessibilityReadResult.Rejected -> return reject(nodeRead, "NODE_SNAPSHOT")
            }
            // A truncated tree delivered as Success violates the source result
            // contract. Its aggregate cause is unknown, not a proved budget limit.
            val nodePartial = (nodeRead as? AccessibilityReadResult.Partial)?.reason
                ?: ReadRejection.EVIDENCE_UNKNOWN.takeIf { nodes.truncated }
            val nodeStage = (nodeRead as? AccessibilityReadResult.Partial)?.queryStage
                ?: "NODE_TRUNCATION_REASON_UNKNOWN".takeIf { nodeRead is AccessibilityReadResult.Success && nodes.truncated }
            val afterWindow = accessibility.activeWindow()
            val result: AccessibilityReadResult<PageSnapshot> = synchronized(lock) {
                if (!currentRun(expected)) return AccessibilityReadResult.Rejected(ReadRejection.STALE)
                val after = accessibility.status()
                reconcileLocked(after)
                if (after.copy(windowRevision = nodeScope.windowRevision) != nodeScope ||
                    evidenceEpoch != capture.first || platform != after
                ) return@synchronized AccessibilityReadResult.Rejected(ReadRejection.STALE)
                // A failed final query is not itself evidence that the window changed.
                // Preserve the source failure; only positive mismatch or scope loss is stale.
                when (afterWindow) {
                    is AccessibilityReadResult.Rejected -> return@synchronized afterWindow
                    is AccessibilityReadResult.Partial -> {
                        if (afterWindow.value != window) {
                            page = null
                            return@synchronized AccessibilityReadResult.Rejected(ReadRejection.STALE)
                        }
                        return@synchronized AccessibilityReadResult.Rejected(afterWindow.reason,
                            queryStage = afterWindow.queryStage)
                    }
                    is AccessibilityReadResult.Success -> if (afterWindow.value != window) {
                        page = null
                        return@synchronized AccessibilityReadResult.Rejected(ReadRejection.STALE)
                    }
                }
                // A content signal during or after node sampling changes the current-use
                // proof, not the existence of the detached read. Preserve its original
                // partial reason, or report the completed but no longer current tree.
                val partial = nodePartial ?: ReadRejection.STALE.takeIf {
                    after.windowRevision != nodeScope.windowRevision
                }
                val partialStage = if (nodePartial != null)
                    nodeStage
                else "PAGE_CAPTURE_CONTENT_CHANGED".takeIf { partial != null }
                val partialBoundary = if (nodePartial != null) "NODE_SNAPSHOT"
                    else "FINAL_PAGE_CHECK".takeIf { partial != null }
                // An operation may have acquired the existing evidence while this read was in flight.
                // Do not publish a page sampled across an unresolved physical write interval.
                if (editorInFlight || pendingAction?.reported == false)
                    return AccessibilityReadResult.Rejected(ReadRejection.BUSY)
                val next = PageSnapshot(
                    ++version, expected, before.connectionGeneration, before.configurationGeneration,
                    window, System.nanoTime() / 1_000_000L, nodes, nodeScope.windowRevision, partial,
                    windowRevisionAfterCapture = after.windowRevision,
                    queryStage = partialStage
                ).also {
                    // Every accepted normal read, including a partial tree, is observed once.
                    // This uses the same immutable evidence returned to the caller.
                    factLocked(RuntimeFactKind.PAGE_SNAPSHOT,
                        if (partial == null) RuntimeFactOutcome.SUCCESS else RuntimeFactOutcome.UNKNOWN,
                        reason = partial?.name, evidence = it,
                        queryStage = partialStage, pageReadBoundary = partialBoundary)
                }
                if (partial == null) AccessibilityReadResult.Success(next)
                else AccessibilityReadResult.Partial(next, partial, queryStage = partialStage)
            }
            return when (result) {
                is AccessibilityReadResult.Rejected -> reject(result, "FINAL_PAGE_CHECK")
                is AccessibilityReadResult.Partial -> {
                    if (result.value.sampledRevisionsUnchanged == true &&
                        (result.reason.isReadBudgetLimit() || result.reason == ReadRejection.NODE_UNAVAILABLE ||
                            result.reason == ReadRejection.NOT_TARGET)
                    ) {
                        val decision = acceptPage(result.value, nodeScope, capture.first, result)
                        if (decision == null) {
                            publish(result.value)
                            return synchronized(lock) { validatePartialDeliveryLocked(inFlight, result) }
                        }
                        if (decision is AccessibilityReadResult.Rejected) return decision
                    }
                    reportUnavailable(expected, result.reason, capture.first,
                        queryStage = result.queryStage,
                        pageReadBoundary = if (nodePartial != null) "NODE_SNAPSHOT" else "FINAL_PAGE_CHECK",
                        partialEvidence = result.value)
                    synchronized(lock) { validatePartialDeliveryLocked(inFlight, result) }
                }
                is AccessibilityReadResult.Success -> {
                    acceptPage(result.value, nodeScope, capture.first)?.let { return it }
                    publish(result.value)
                    // A synchronous handoff or notification may outlive the
                    // sampled page. The owner and joiners have the same contract.
                    synchronized(lock) { validateCompleteDeliveryLocked(inFlight, result) }
                }
            }
        } catch (_: RuntimeException) {
            // Only this capture owns the read slot. Never clear a replacement run's evidence.
            captureEpoch?.let { reportUnavailable(expected, ReadRejection.PLATFORM_ERROR, it) }
            return AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR)
        }
    }

    private fun installPageLocked(evidence: PageSnapshot) {
        page = evidence
        val recovered = lastUnavailable != null
        lastUnavailable = null
        if (recovered || evidence.version == 1L)
            factLocked(RuntimeFactKind.PAGE_AVAILABLE, evidence = evidence)
    }

    /** Reuse the same competing-page interpretation for ordinary observations and
     * detached action evidence. Neither this read-only check nor an idle match grants a lease. */
    private fun matchMainPages(
        evidence: PageSnapshot,
        candidates: List<RuntimeBusiness>
    ): Triple<List<RuntimeBusiness>, Boolean, Boolean> {
        val evaluated = candidates.map { business ->
            business to runCatching { business.admissionRejection(evidence) }
        }
        val matched = evaluated.filter { (_, result) ->
            result.isSuccess && (result.getOrNull() == null || result.getOrNull() == "ADMISSION_IDLE")
        }.map { it.first }
        return Triple(matched, evaluated.any { it.second.isFailure },
            evaluated.any { it.second.getOrNull() == RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN })
    }

    /** Keep the newly sampled evidence local until its ownership is resolved.
     * Unknown/transition pages alone never revoke an authorized parent-child chain.
     * A confirmed different main page is not usable by the old owner during round closure. */
    private fun acceptPage(
        evidence: PageSnapshot,
        sampled: AccessibilityStatus,
        epoch: Long,
        partial: AccessibilityReadResult.Partial<PageSnapshot>? = null
    ): AccessibilityReadResult<PageSnapshot>? {
        fun candidateFailureLocked(preserveContent: Boolean = false): AccessibilityReadResult<PageSnapshot>? {
            if (!currentRun(evidence.generation)) return AccessibilityReadResult.Rejected(ReadRejection.STALE)
            val now = accessibility.status()
            reconcileLocked(now)
            if (evidenceEpoch != epoch || now.rejection() != null ||
                editorInFlight || pendingAction?.reported == false
            ) return AccessibilityReadResult.Rejected(ReadRejection.STALE)
            if (now == sampled) return null
            // A completed read is still a sampled fact when only its content
            // revision advanced. It is not a confirmed destination or a usable page.
            if (preserveContent && now.windowRevision > sampled.windowRevision &&
                now.copy(windowRevision = sampled.windowRevision) == sampled
            ) {
                if (partial != null) return partial.copy(
                    value = evidence.copy(windowRevisionAtDeliveryCheck = now.windowRevision)
                )
                return AccessibilityReadResult.Partial(
                    evidence.copy(
                        partialReason = ReadRejection.STALE,
                        windowRevisionAtDeliveryCheck = now.windowRevision,
                        queryStage = "PAGE_CANDIDATE_CONTENT_CHANGED"
                    ),
                    ReadRejection.STALE, queryStage = "PAGE_CANDIDATE_CONTENT_CHANGED"
                )
            }
            return AccessibilityReadResult.Rejected(ReadRejection.STALE)
        }

        var evaluatedLeaf: OperationAuthorization? = null
        var evaluatedChild: ChildFrame? = null
        var includesOwner = false
        val (owner, alternatives, reporter) = synchronized(lock) {
            candidateFailureLocked(preserveContent = true)?.let { return it }
            val current = lease
            if (partial == null && (current == null || businesses.size < 2)) {
                installPageLocked(evidence)
                return null
            }
            evaluatedLeaf = currentAuthorizationLocked()
            // A partial root candidate needs a positive entrance proof. An
            // active child supplies its own existing page proof, never its
            // parent's main admission.
            evaluatedChild = children.lastOrNull()?.takeIf {
                partial != null && evaluatedLeaf === it.authorization
            }
            includesOwner = partial != null && children.isEmpty()
            Triple(current, businesses.values.filter { includesOwner || it.id != current?.businessId },
                current?.let { businesses[it.businessId] }?.takeIf {
                    children.isEmpty() && pendingAction == null && !editorInFlight &&
                        returning == null && closingNavigation == null
                })
        }
        val (matched, mainCallbackFailed, unresolved) = matchMainPages(evidence, alternatives)
        val childProof = evaluatedChild?.let { child ->
            runCatching { child.transaction.confirmsScopedPage(evidence) }
        }
        val childMatched = childProof?.getOrNull() == true
        val callbackFailed = mainCallbackFailed || childProof?.isFailure == true
        val conflict = matched.size > 1 || childMatched && matched.isNotEmpty()

        fun ownershipFailureLocked(preserveContent: Boolean = false): AccessibilityReadResult<PageSnapshot>? {
            val failure = candidateFailureLocked(preserveContent)
            val expectedCount = businesses.size - if (includesOwner || owner == null) 0 else 1
            if (lease !== owner || alternatives.size != expectedCount ||
                alternatives.any { businesses[it.id] !== it } ||
                partial != null && currentAuthorizationLocked() !== evaluatedLeaf
            ) return AccessibilityReadResult.Rejected(ReadRejection.STALE)
            return failure
        }

        fun reportEligibleLocked(): Boolean =
            owner != null && reporter != null && businesses[owner.businessId] === reporter &&
                ownsLocked(owner) && children.isEmpty() && pendingAction == null &&
                !editorInFlight && returning == null && closingNavigation == null

        val report = synchronized(lock) {
            ownershipFailureLocked(
                preserveContent = !callbackFailed && !unresolved && !conflict
            )?.let { return it }
            // Without positive root or leaf proof this remains a sampled
            // fact. Neither a missing proof nor a child match excludes an
            // unresolved competing main entrance.
            if (partial != null && matched.isEmpty() && !childMatched && !callbackFailed) return partial
            if (callbackFailed || unresolved || conflict) {
                // A failed or inconclusive competing judgment is not exclusion.
                // Neither the old owner nor a destination may act on this candidate.
                page = null
                val stage = when {
                    childProof?.isFailure == true -> "CHILD_PAGE_PROOF_CALLBACK_FAILED"
                    callbackFailed -> "HANDOFF_ADMISSION_CALLBACK_FAILED"
                    conflict -> "HANDOFF_ADMISSION_CONFLICT"
                    else -> "HANDOFF_ADMISSION_EVIDENCE_UNKNOWN"
                }
                if (callbackFailed) {
                    factLocked(RuntimeFactKind.CALLBACK_FAILED, RuntimeFactOutcome.FAILURE,
                        stage, evidence = evidence, owner = null, taskId = null,
                        nature = RuntimeFactNature.FAULT)
                } else {
                    factLocked(RuntimeFactKind.ADMISSION, RuntimeFactOutcome.UNKNOWN,
                        stage, evidence = evidence, owner = null, taskId = null)
                }
                return partial ?: AccessibilityReadResult.Rejected(ReadRejection.STALE, queryStage = stage)
            }
            if (owner == null || matched.isEmpty() || matched.singleOrNull()?.id == owner.businessId) {
                installPageLocked(evidence)
                return null
            }
            val closing = closingNavigation
            if (closing != null && closing.owner === owner && !closing.expired() &&
                closing.firstCompleted && closing.sameWindow(evidence) &&
                matched.singleOrNull()?.id == closing.destination &&
                ownsLocked(owner) && pendingAction == null && !editorInFlight
            ) {
                if (!closing.secondCompleted) {
                    // The original declared continuation alone may use this version.
                    closing.destinationVersion = evidence.version
                    installPageLocked(evidence)
                    return null
                }
                page = null
                clearOwnershipLocked("CLOSING_NAVIGATION_COMPLETE", RuntimeRoundOutcome.COMPLETE, evidence)
                installPageLocked(evidence)
                retry = 0
                scheduleLocked(0)
                return null
            }
            // Positive different-main-page evidence withdraws the old usable page.
            // The candidate is still local; no new page is exposed under the old lease.
            page = null
            reportEligibleLocked()
        }

        val reported = if (report) {
            // The original business receives a read-only candidate check, not a
            // current-page/write capability. Storage remains outside the runtime lock.
            runCatching {
                checkNotNull(reporter).roundOutcomeOnHandoff(checkNotNull(owner), evidence) {
                    synchronized(lock) {
                        ownershipFailureLocked() == null && reportEligibleLocked() && page == null
                    }
                }
            }.onFailure {
                synchronized(lock) {
                    factLocked(RuntimeFactKind.CALLBACK_FAILED, RuntimeFactOutcome.FAILURE,
                        "ROUND_OUTCOME_CALLBACK_FAILED", evidence = evidence, owner = owner,
                        nature = RuntimeFactNature.FAULT)
                }
            }.getOrNull()
        } else null

        return synchronized(lock) {
            ownershipFailureLocked()?.let { return@synchronized it }
            val outcome = reported.takeIf { reportEligibleLocked() }
            clearOwnershipLocked("MAIN_PAGE_CHANGED", outcome, evidence)
            installPageLocked(evidence)
            retry = 0
            scheduleLocked(0)
            null
        }
    }

    private fun recipientsLocked(): List<RuntimeTransaction> =
        when {
            returning != null -> emptyList()
            children.isNotEmpty() -> listOf(children.last().transaction)
            lease != null -> listOfNotNull(businesses[lease!!.businessId])
            else -> businesses.values.toList()
        }

    private fun isRecipientLocked(transaction: RuntimeTransaction): Boolean = recipientsLocked().any { it === transaction }

    private fun deliverPage(transaction: RuntimeTransaction, next: PageSnapshot) {
        if (synchronized(lock) { currentEvidenceLocked() === next && isRecipientLocked(transaction) })
            runCatching { transaction.onPage(next) }
    }

    private fun publish(next: PageSnapshot) {
        val recipients = synchronized(lock) { recipientsLocked() }
        recipients.forEach { deliverPage(it, next) }
    }

    private fun ReadRejection.isReadBudgetLimit() = this in setOf(
        ReadRejection.BUDGET_EXCEEDED, ReadRejection.BUDGET_TIME, ReadRejection.BUDGET_NODES,
        ReadRejection.BUDGET_DEPTH, ReadRejection.BUDGET_FIELD
    )

    private fun reportUnavailable(
        expected: RuntimeGeneration,
        reason: ReadRejection,
        epoch: Long? = null,
        queryBlockedScope: AccessibilityStatus? = null,
        queryStage: String? = null,
        pageReadBoundary: String? = null,
        partialEvidence: PageSnapshot? = null
    ) {
        val recipients = synchronized(lock) {
            if (!currentRun(expected) || (epoch != null && evidenceEpoch != epoch)) return
            val failure = Triple(reason, queryStage, pageReadBoundary)
            val repeated = lastUnavailable?.first == reason
            val repeatedFact = lastUnavailable == failure
            val budgetFault = reason.isReadBudgetLimit()
            // A partial node read has already passed both target-window checks.
            // NOT_TARGET there may be an omitted foreign child, not a rejected
            // target window. Only unchanged recorded revisions permit the same
            // preservation of earlier current evidence as other local limitations.
            val localTargetOmission = reason == ReadRejection.NOT_TARGET &&
                partialEvidence?.sampledRevisionsUnchanged == true
            // Return the failed/partial fresh read to its caller, never substitute old data.
            if (page != null) {
                if (budgetFault || reason == ReadRejection.BUSY ||
                    reason == ReadRejection.NODE_UNAVAILABLE || reason == ReadRejection.EVIDENCE_UNKNOWN || localTargetOmission
                ) {
                    reconcileLocked(accessibility.status())
                    if (!currentRun(expected) || (epoch != null && evidenceEpoch != epoch)) return
                    // A proven held timed-out slot is a diagnostic fault even if
                    // the earlier accepted page is still current. Do not withdraw it.
                    if (currentEvidenceLocked() != null &&
                        !(reason == ReadRejection.BUSY &&
                            platform?.let { queryBlockedInScope(queryBlockedScope, it) } == true)
                    ) return
                } else if (reason != ReadRejection.STALE || currentEvidenceLocked() != null) {
                    // Positive window loss or a contradiction of still-current evidence.
                    invalidateLocked()
                }
            }
            // Budget exhaustion and unavailable nodes are bounded query results, not
            // proof of a failed runtime capability, even with a valid lease.
            val queryFault = reason == ReadRejection.BUSY &&
                platform?.let { queryBlockedInScope(queryBlockedScope, it) } == true
            val platformFault = reason == ReadRejection.PLATFORM_ERROR || queryFault
            val recordRepeated = platformFault || lease != null && (budgetFault || reason == ReadRejection.NODE_UNAVAILABLE)
            if (repeatedFact && !recordRepeated) return
            lastUnavailable = failure
            factLocked(
                RuntimeFactKind.PAGE_UNAVAILABLE,
                if (platformFault) RuntimeFactOutcome.FAILURE else RuntimeFactOutcome.UNKNOWN,
                if (queryFault) "QUERY_SLOT_BLOCKED_AFTER_DEADLINE" else reason.name,
                evidence = null, nature = if (platformFault) RuntimeFactNature.FAULT else RuntimeFactNature.NORMAL,
                queryStage = queryStage, pageReadBoundary = pageReadBoundary
            )
            if (repeated) return
            recipientsLocked()
        }
        recipients.forEach { transaction ->
            if (synchronized(lock) { currentRun(expected) && currentEvidenceLocked() == null && isRecipientLocked(transaction) })
                runCatching { transaction.onPageUnavailable(reason) }
        }
    }

    /** Evaluate every registered main business against the same evidence. No first-wins priority. */
    internal fun requestAdmission(id: String): Admission = admit(id)

    private fun admit(id: String?): Admission {
        if (!admissionEvaluating.compareAndSet(false, true))
            return rejectAdmission(Admission.Reason.CONFLICT)
        try {
            val (currentPage, candidates) = synchronized(lock) {
                if (!running) return rejectAdmission(Admission.Reason.NOT_RUNNING)
                reconcileLocked(accessibility.status())
                val currentPage = currentEvidenceLocked() ?: run {
                    scheduleLocked(0);
                    return rejectAdmission(Admission.Reason.NO_PAGE)
                }
                if (lease != null || (pendingAction != null || editorInFlight)) return rejectAdmission(Admission.Reason.CONFLICT)
                if (id != null && businesses[id] == null) return rejectAdmission(Admission.Reason.BUSINESS_REJECTED)
                currentPage to businesses.values.toList()
            }
            // User business code never runs under the authority lock.
            val evaluated = try {
                candidates.map { it to it.admissionRejection(currentPage) }
            } catch (_: Exception) {
                synchronized(lock) {
                    factLocked(RuntimeFactKind.CALLBACK_FAILED, RuntimeFactOutcome.FAILURE,
                        "ADMISSION_CALLBACK_FAILED", evidence = currentPage, owner = null, taskId = null,
                        nature = RuntimeFactNature.FAULT)
                }
                return rejectAdmission(Admission.Reason.CALLBACK_FAILED, currentPage)
            }
            val matching = evaluated.filter { it.second == null }.map { it.first }
            val matchingPages = evaluated.count { it.second == null || it.second == "ADMISSION_IDLE" }
            return synchronized(lock) {
                if (!currentRun(currentPage.generation)) return rejectAdmission(Admission.Reason.STALE, currentPage)
                reconcileLocked(accessibility.status())
                if (currentEvidenceLocked() !== currentPage ||
                    candidates.size != businesses.size ||
                    candidates.any { businesses[it.id] !== it }
                ) {
                    scheduleLocked(0)
                    return rejectAdmission(Admission.Reason.STALE, currentPage)
                }
                if (lease != null || (pendingAction != null || editorInFlight) || matchingPages > 1)
                    return rejectAdmission(Admission.Reason.CONFLICT, currentPage)
                if (evaluated.any { it.second == RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN })
                    return rejectAdmission(Admission.Reason.EVIDENCE_UNKNOWN, currentPage)
                val selected = matching.singleOrNull()
                if (id == null && selected?.automatic != true) {
                    val rejected = evaluated.filter { it.first.automatic && it.second != null && it.second != "ADMISSION_IDLE" }
                    if (selected == null && rejected.isNotEmpty()) {
                        val (business, reason) = rejected.first()
                        factLocked(RuntimeFactKind.ADMISSION, RuntimeFactOutcome.UNKNOWN,
                            "${business.id}:${requireNotNull(reason)}".take(96), evidence = currentPage,
                            owner = null, taskId = null)
                    }
                    return Admission.Rejected(Admission.Reason.BUSINESS_REJECTED)
                }
                if (selected == null || (id != null && selected.id != id))
                    return rejectAdmission(Admission.Reason.BUSINESS_REJECTED, currentPage)
                val next = OperationLease(selected.id, currentPage.generation, UUID.randomUUID().toString()).also {
                    it.factIssuer = factIssuer
                }
                lease = next
                factLocked(RuntimeFactKind.ADMISSION, owner = next, evidence = currentPage)
                Admission.Granted(next)
            }
        } finally {
            admissionEvaluating.set(false)
        }
    }

    override fun isCurrent(authorization: OperationAuthorization): Boolean {
        return synchronized(lock) {
            val now = accessibility.status()
            if (!running) return false
            reconcileLocked(now)
            ownsLocked(authorization)
        }
    }

    override fun authorizeChild(
        parent: OperationAuthorization,
        pageVersion: Long,
        child: RuntimeTransaction,
        onResult: (ChildAuthorization, ChildResult) -> Unit
    ): ChildAuthorization? {
        val (authorization, existing) = synchronized(lock) {
            val now = accessibility.status()
            if (!running) return null
            reconcileLocked(now)
            if (!ownsLocked(parent) ||
                closingNavigation != null ||
                (pendingAction != null || editorInFlight) ||
                currentEvidenceLocked()?.version != pageVersion ||
                child is RuntimeBusiness ||
                child.id.isBlank() ||
                child.id == parent.businessId ||
                children.any { it.transaction === child || it.transaction.id == child.id } ||
                children.size >= 32
            ) return null
            val authorization = ChildAuthorization(
                parent.token, child.id, parent.generation,
                parent.businessId, UUID.randomUUID().toString(), parent.rootTaskId
            )
            authorization.factIssuer = factIssuer
            val textBefore = needsPageTextLocked()
            children.add(ChildFrame(authorization, child, onResult))
            factLocked(RuntimeFactKind.CHILD_AUTHORIZED, owner = authorization)
            if (needsPageTextLocked() != textBefore) invalidateLocked()
            lastUnavailable = null
            scheduleLocked(0)
            authorization to currentEvidenceLocked()
        }
        existing?.let { deliverPage(child, it) }
        return authorization
    }

    override fun completeChild(
        child: ChildAuthorization,
        pageVersion: Long,
        result: ChildResult
    ): Boolean {
        val frame = synchronized(lock) {
            val now = accessibility.status()
            if (!running) return false
            reconcileLocked(now)
            if (!ownsLocked(child) ||
                (pendingAction != null || editorInFlight) ||
                (result.returnedToParent && currentEvidenceLocked()?.version != pageVersion)
            ) return false
            children.last().also { returning = it }
        }
        // Waiting for the actual driver to return does not hold the authority
        // lock. Revalidate this reserved handoff at the point of consumption:
        // stop, a new generation or a revoked scope may have cleared it.
        val consumed = driverGate.withLock {
            synchronized(lock) {
                if (!currentRun(child.generation)) return false
                reconcileLocked(accessibility.status())
                if (returning !== frame || children.lastOrNull() !== frame) return false
            }
            // Callback failure leaves the child as owner. Neither the callback
            // nor the gate grants a new authorization.
            runCatching { frame.onResult(child, result) }.isSuccess
        }
        val delivery = synchronized(lock) {
            if (!running || generation != child.generation.value) return false
            reconcileLocked(accessibility.status())
            if (returning !== frame || children.lastOrNull() !== frame) return false
            returning = null
            factLocked(
                if (consumed) RuntimeFactKind.CHILD_RESULT_CONSUMED else RuntimeFactKind.CHILD_RESULT_REJECTED,
                if (!consumed) RuntimeFactOutcome.FAILURE else when (result.status) {
                    ChildResult.Status.COMPLETED -> RuntimeFactOutcome.SUCCESS
                    ChildResult.Status.FAILED -> RuntimeFactOutcome.FAILURE
                    ChildResult.Status.CANCELLED -> RuntimeFactOutcome.CANCELLED
                    ChildResult.Status.UNKNOWN -> RuntimeFactOutcome.UNKNOWN
                },
                reason = if (consumed) result.reason ?: result.status.name else "PARENT_CONSUMER_FAILED",
                owner = child, childResultStatus = result.status,
                nature = if (consumed) RuntimeFactNature.NORMAL else RuntimeFactNature.FAULT
            )
            val textBefore = needsPageTextLocked()
            if (consumed) children.removeAt(children.lastIndex)
            if (needsPageTextLocked() != textBefore) invalidateLocked()
            lastUnavailable = null
            scheduleLocked(0)
            if (consumed) currentEvidenceLocked()?.let { next ->
                recipientsLocked().singleOrNull()?.let { it to next }
            } else null
        }
        delivery?.let { (transaction, next) -> deliverPage(transaction, next) }
        return consumed
    }

    override fun release(lease: OperationLease, roundOutcome: RuntimeRoundOutcome?): Boolean {
        return synchronized(lock) {
            val now = accessibility.status()
            if (!running) return false
            reconcileLocked(now)
            if (!ownsLocked(lease) || (pendingAction != null || editorInFlight)) return false
            clearOwnershipLocked("BUSINESS_RELEASED", roundOutcome)
            lastUnavailable = null
            scheduleLocked(0)
            true
        }
    }

    /** Process composition only. PublicRuntime never exposes the physical engine. */
    fun bindGestureHost(
        connectionGeneration: Long,
        api: GestureApi
    ): AutoCloseable {
        val host = GestureHost(connectionGeneration, api)
        val old = synchronized(lock) {
            val now = accessibility.status()
            if (closed || !now.bound || now.connectionGeneration != connectionGeneration) null
            else gestureHost.also { gestureHost = host }
        }
        if (synchronized(lock) { gestureHost !== host }) {
            api.close()
            return AutoCloseable {}
        }
        old?.api?.close()
        return AutoCloseable {
            synchronized(lock) {
                if (gestureHost === host) {
                    gestureHost = null
                    clearOwnershipLocked()
                    invalidateLocked()
                    scheduleLocked(0)
                }
            }
            host.api.close()
        }
    }

    /** The actual dispatch shares the authority lock with stop/revocation/owner handoff.
     * The potentially expensive topology read occurs outside that lock. */
    fun gestureGuard(connectionGeneration: Long): GestureRequestGuard =
        GestureRequestGuard { request, trajectoryBounds, segmentIndex, dispatch ->
            val phase = if (segmentIndex == 0) "FIRST" else "CONTINUATION_$segmentIndex"
            fun denied(action: PendingAction, reason: String, obstruction: WindowObstruction? = null,
                       faultConfirmed: Boolean = false) {
                actionFactLocked(
                    action, RuntimeFactKind.ACTION_GUARD_DENIED,
                    RuntimeFactOutcome.FAILURE, "${phase}_$reason", obstruction, faultConfirmed
                )
            }
            val (reservation, checkedStatus) = synchronized(lock) {
                val action = pendingAction
                if (action == null || action.request !== request || action.host.connection != connectionGeneration) null
                else {
                    val now = accessibility.status()
                    val rejection = actionGuardRejectionLocked(action, now, segmentIndex)
                    if (rejection != null) {
                        denied(action, rejection)
                        null
                    } else action to now
                }
            } ?: return@GestureRequestGuard false
            val actual = ScreenBounds(
                trajectoryBounds.left, trajectoryBounds.top, trajectoryBounds.right, trajectoryBounds.bottom
            )
            // Never expand the original authorized region of the approved command.
            if (actual.left >= actual.right || actual.top >= actual.bottom ||
                actual.left < reservation.area.left || actual.top < reservation.area.top ||
                actual.right > reservation.area.right || actual.bottom > reservation.area.bottom
            ) {
                synchronized(lock) { denied(reservation, "TRAJECTORY_OUTSIDE_AUTHORIZED_AREA") }
                return@GestureRequestGuard false
            }
            val validation = accessibility.validateActionWindow(
                reservation.page.window, actual, reservation.includeText.takeIf { segmentIndex == 0 }
            )
            if (validation is AccessibilityReadResult.Rejected ||
                segmentIndex != 0 && validation !is AccessibilityReadResult.Success
            ) {
                synchronized(lock) {
                    val rejected = validation as? AccessibilityReadResult.Rejected
                    val queryFault = rejected?.reason == ReadRejection.BUSY &&
                        queryBlockedInScope(rejected.queryBlockedScope, checkedStatus) &&
                        platform?.scope() == checkedStatus.scope() &&
                        actionGuardRejectionLocked(reservation, checkedStatus, segmentIndex) == null
                    denied(reservation, if (queryFault) "QUERY_SLOT_BLOCKED_AFTER_DEADLINE" else when (validation) {
                        is AccessibilityReadResult.Partial -> validation.reason.name
                        is AccessibilityReadResult.Rejected -> validation.reason.name
                        else -> "WINDOW_CHECK_FAILED"
                    }, rejected?.obstruction, faultConfirmed = queryFault)
                }
                return@GestureRequestGuard false
            }
            if (segmentIndex == 0) {
                val nodes = when (validation) {
                    is AccessibilityReadResult.Success -> validation.value
                    is AccessibilityReadResult.Partial -> validation.value
                    is AccessibilityReadResult.Rejected -> null
                }
                if (nodes == null) {
                    synchronized(lock) { denied(reservation, "TARGET_EVIDENCE_UNAVAILABLE") }
                    return@GestureRequestGuard false
                }
                val partial = (validation as? AccessibilityReadResult.Partial)?.reason
                    ?: ReadRejection.EVIDENCE_UNKNOWN.takeIf { nodes.truncated }
                val (candidate, alternatives, closingDestination) = synchronized(lock) {
                    val now = accessibility.status()
                    val rejection = actionGuardRejectionLocked(reservation, now, segmentIndex)
                        ?: "TARGET_SAMPLE_CHANGED".takeIf { now != checkedStatus }
                    if (rejection != null) {
                        denied(reservation, rejection)
                        null
                    } else Triple(
                        PageSnapshot(
                            ++version, reservation.page.generation, now.connectionGeneration,
                            now.configurationGeneration, reservation.page.window,
                            System.nanoTime() / 1_000_000L, nodes, checkedStatus.windowRevision, partial,
                            windowRevisionAfterCapture = now.windowRevision,
                            queryStage = (validation as? AccessibilityReadResult.Partial)?.queryStage
                                ?: "NODE_TRUNCATION_REASON_UNKNOWN".takeIf {
                                    validation is AccessibilityReadResult.Success && nodes.truncated
                                }
                        ),
                        businesses.values.filter { it.id != reservation.authorization.businessId },
                        closingNavigation?.takeIf { it.secondId == request.id }?.destination
                    )
                } ?: return@GestureRequestGuard false
                // No installation, owner readmission, publication or business state changes.
                // The original owner supplies its existing pure target projection.
                val located = runCatching { reservation.locateTarget(candidate) }
                val targetRejection = when {
                    located.isFailure -> "TARGET_CALLBACK_FAILED"
                    located.getOrNull() != reservation.area -> "TARGET_NOT_CONFIRMED"
                    else -> {
                        val (matched, failed, unresolved) = matchMainPages(candidate, alternatives)
                        when {
                            failed -> "TARGET_PAGE_CALLBACK_FAILED"
                            unresolved -> "TARGET_PAGE_OWNERSHIP_UNKNOWN"
                            closingDestination == null && matched.isNotEmpty() ||
                                closingDestination != null && matched.singleOrNull()?.id != closingDestination ->
                                "TARGET_PAGE_OWNERSHIP_CHANGED"
                            else -> null
                        }
                    }
                }
                if (targetRejection != null) {
                    synchronized(lock) {
                        val current = actionGuardRejectionLocked(reservation, accessibility.status(), segmentIndex)
                        if (current == null) {
                            // The old observation cannot prove this target, even without an event.
                            // Retain the lease and let the original result/recheck path observe again.
                            invalidateLocked()
                        }
                        denied(reservation, current ?: targetRejection,
                            faultConfirmed = current == null && targetRejection in
                                setOf("TARGET_CALLBACK_FAILED", "TARGET_PAGE_CALLBACK_FAILED"))
                    }
                    return@GestureRequestGuard false
                }
                reservation.expectedDraft?.let { (editor, expected) ->
                    val read = accessibility.accessEditor(
                        candidate.window, editor, EditorOperation.Read,
                        EditorDispatchGuard { readText ->
                            val allowed = synchronized(lock) {
                                val now = accessibility.status()
                                actionGuardRejectionLocked(reservation, now, 0) == null && now == checkedStatus
                            }
                            if (allowed) readText() else EditorOutcome.Rejected(EditorOutcome.Reason.CANCELLED)
                        }
                    )
                    if ((read as? EditorOutcome.Text)?.value != expected) {
                        synchronized(lock) {
                            val current = actionGuardRejectionLocked(reservation, accessibility.status(), 0)
                            if (current == null) invalidateLocked()
                            val failure = read as? EditorOutcome.Rejected
                            val queryFault = failure?.reason == EditorOutcome.Reason.BUSY &&
                                queryBlockedInScope(failure.queryBlockedScope, checkedStatus) && current == null
                            denied(reservation, current ?: if (queryFault) "EDITOR_QUERY_SLOT_BLOCKED_AFTER_DEADLINE"
                                else "DRAFT_" + (failure?.readReason?.name ?: failure?.reason?.name ?: "NOT_CONFIRMED"),
                                faultConfirmed = queryFault)
                        }
                        return@GestureRequestGuard false
                    }
                }
            }
            synchronized(lock) {
                val now = accessibility.status()
                val rejection = actionGuardRejectionLocked(reservation, now, segmentIndex)
                    ?: "WINDOW_TOPOLOGY_CHANGED".takeIf { now.windowTopologyRevision != checkedStatus.windowTopologyRevision }
                    ?: "TARGET_SAMPLE_CHANGED".takeIf { segmentIndex == 0 && now.windowRevision != checkedStatus.windowRevision }
                if (rejection != null) {
                    denied(reservation, rejection)
                    false
                } else {
                    dispatch { reservation.dispatchAttempted = true }.also { accepted ->
                        if (accepted && segmentIndex == 0) {
                            reservation.dispatchTopologyRevision = checkedStatus.windowTopologyRevision
                            actionFactLocked(reservation, RuntimeFactKind.ACTION_DISPATCHED)
                        }
                    }
                }
            }
        }

    private fun actionGuardRejectionLocked(
        action: PendingAction,
        now: AccessibilityStatus,
        segmentIndex: Int
    ): String? {
        if (!ownsLocked(action.authorization) || pendingAction !== action || action.cancelRequested || action.reported ||
            gestureHost !== action.host || now.rejection() != null ||
            now.connectionGeneration != action.host.connection ||
            now.configurationGeneration != action.page.configurationGeneration ||
            now.interruptCount != platform?.interruptCount ||
            now.target?.packageName != action.page.window.packageName
        ) return "STALE_AUTHORIZATION"

        if (closingNavigation?.let { it.owner === action.authorization && it.expired() } == true)
            return "CLOSING_NAVIGATION_EXPIRED"
        if (segmentIndex == 0) {
            if (page !== action.page || now.windowTopologyRevision != action.topologyRevision)
                return "STALE_PAGE"
            if (action.dispatchAttempted || action.dispatchTopologyRevision != null) return "FIRST_ALREADY_DISPATCHED"
        } else {
            // The trusted adapter's continuation belongs to the original reservation.
            // Window/state signals can indicate a same-window route change. Stop
            // spatial movement on that ambiguity and let the owner re-observe.
            if (segmentIndex < 0 || action.dispatchTopologyRevision == null)
                return "CONTINUATION_WITHOUT_ACCEPTED_FIRST"
            if (now.windowTopologyRevision != action.dispatchTopologyRevision)
                return "WINDOW_TOPOLOGY_CHANGED"
        }
        return null
    }

    /** Editor operations consume the current leaf authorization, never a second lease.
     * The caller selects the editor on a fresh page; the platform re-resolves it before writing. */
    override fun operateEditor(
        authorization: OperationAuthorization,
        evidence: PageSnapshot,
        target: EditorTarget,
        operation: EditorOperation
    ): EditorOutcome {
        fun reject(reason: EditorOutcome.Reason) = EditorOutcome.Rejected(reason)

        fun validLocked(now: AccessibilityStatus): Boolean =
            ownsLocked(authorization) && freshEvidenceLocked(evidence, now)
        val checkedStatus = synchronized(lock) {
            val now = accessibility.status()
            if (!running || currentAuthorizationLocked() !== authorization)
                return reject(EditorOutcome.Reason.CANCELLED)
            reconcileLocked(now)
            if (!validLocked(now)) return reject(EditorOutcome.Reason.TARGET_LOST)
            if (evidence.partialReason != null &&
                (evidence.partialReason != ReadRejection.BUDGET_FIELD ||
                    evidence.sampledRevisionsUnchanged != true)
            ) return reject(EditorOutcome.Reason.UNAVAILABLE)
            if ((pendingAction != null || editorInFlight)) return reject(EditorOutcome.Reason.BUSY)
            now
        }

        // Only traverse the authentic installed page. A partial text field
        // cannot hide another editor if every raw child slot and ID is known.
        val partial = evidence.partialReason != null
        var coverage = true
        var fieldOmitted = false
        fun matching(
            node: NodeSnapshot,
            sensitiveParent: Boolean = false
        ): Sequence<Pair<NodeSnapshot, Boolean>> =
            sequence {
                if (partial) {
                    if (node.directChildrenComplete != true || node.childGaps.isNotEmpty() ||
                        node.viewIdRead != NodeSnapshot.FieldRead.COMPLETE
                    ) coverage = false
                    if (node.classNameRead == NodeSnapshot.FieldRead.TRUNCATED ||
                        node.textRead == NodeSnapshot.FieldRead.TRUNCATED ||
                        node.contentDescriptionRead == NodeSnapshot.FieldRead.TRUNCATED
                    ) fieldOmitted = true
                }
                if (node.viewId == target.viewId) yield(node to sensitiveParent)
                for (child in node.children) yieldAll(matching(child, sensitiveParent || node.password || node.editable))
            }
        val matches = matching(evidence.nodes)
        val selected = if (partial) {
            val candidates = matches.toList()
            if (!coverage || !fieldOmitted) return reject(EditorOutcome.Reason.UNAVAILABLE)
            candidates.singleOrNull()
        } else matches.singleOrNull()
        val (node, sensitiveParent) = selected ?: return reject(EditorOutcome.Reason.TARGET_LOST)
        if (partial && node.classNameRead != NodeSnapshot.FieldRead.COMPLETE)
            return reject(EditorOutcome.Reason.UNAVAILABLE)
        if (sensitiveParent ||
            node.className != target.className ||
            node.bounds != target.bounds ||
            !node.visibleToUser ||
            !node.enabled ||
            !node.editable ||
            node.password ||
            !partial && node.truncated
        )
            return reject(EditorOutcome.Reason.TARGET_LOST)
        val result = accessibility.accessEditor(
            evidence.window, target, operation,
            EditorDispatchGuard { dispatch ->
                synchronized(lock) {
                    val now = accessibility.status()
                    reconcileLocked(now)
                    if (!validLocked(now)) return@EditorDispatchGuard reject(EditorOutcome.Reason.TARGET_LOST)
                    if (pendingAction != null || editorInFlight)
                        return@EditorDispatchGuard reject(EditorOutcome.Reason.BUSY)
                    editorInFlight = true
                }
                try {
                    // Admission is the linearization point. Stop/revocation can proceed;
                    // no other physical action may enter until this actual call returns.
                    val result = dispatch()
                    synchronized(lock) {
                        if (operation is EditorOperation.Replace) {
                            val outcome = when (result) {
                                EditorOutcome.Accepted -> RuntimeFactOutcome.SUCCESS
                                EditorOutcome.Unknown -> RuntimeFactOutcome.UNKNOWN
                                else -> RuntimeFactOutcome.FAILURE
                            }
                            factLocked(
                                RuntimeFactKind.ACTION_SUBMISSION, outcome,
                                reason = when (result) {
                                    EditorOutcome.Accepted -> "EDITOR_WRITE_ACCEPTED"
                                    EditorOutcome.Unknown -> "EDITOR_WRITE_UNKNOWN"
                                    is EditorOutcome.Rejected -> result.reason.name
                                    is EditorOutcome.Text -> "EDITOR_UNEXPECTED_RESULT"
                                },
                                evidence = evidence, owner = authorization
                            )
                            if ((result == EditorOutcome.Accepted || result == EditorOutcome.Unknown) &&
                                currentRun(authorization.generation)
                            ) {
                                invalidateLocked()
                            }
                        }
                    }
                    result
                } finally {
                    synchronized(lock) {
                        editorInFlight = false
                        if (running && currentEvidenceLocked() == null) scheduleLocked(0)
                    }
                }
            }
        )
        if (result is EditorOutcome.Rejected && result.queryBlockedScope != null) {
            synchronized(lock) {
                if (result.reason == EditorOutcome.Reason.BUSY &&
                    queryBlockedInScope(result.queryBlockedScope, checkedStatus) &&
                    platform?.scope() == checkedStatus.scope() && validLocked(checkedStatus)
                ) factLocked(RuntimeFactKind.PAGE_FAULT, RuntimeFactOutcome.FAILURE,
                    "EDITOR_QUERY_SLOT_BLOCKED_AFTER_DEADLINE", evidence = evidence,
                    owner = authorization, nature = RuntimeFactNature.FAULT)
            }
            // Keep the editor's existing business result; the extra fact is diagnostic only.
            return result.copy(queryBlockedScope = null)
        }
        return result
    }

    private fun currentPageStatus(
        authorization: OperationAuthorization,
        evidence: PageSnapshot
    ): AccessibilityStatus? = synchronized(lock) {
        val now = accessibility.status()
        reconcileLocked(now)
        // Reserving a command is not a page mutation. Actual unresolved platform
        // calls may change the page before an event arrives; do not claim freshness then.
        now.takeIf { currentPageUsableLocked(authorization, evidence, now) }
    }

    private fun currentPageUsableLocked(
        authorization: OperationAuthorization,
        evidence: PageSnapshot,
        now: AccessibilityStatus
    ): Boolean = ownsLocked(authorization) && freshEvidenceLocked(evidence, now) &&
        !editorInFlight && pendingAction?.dispatchAttempted != true && pendingAction?.unknown != true

    // Capture and coordinate acquisition still obey their original operation-channel
    // boundary. That boundary is not part of the ordinary current-page fact.
    private fun availablePageStatus(
        authorization: OperationAuthorization,
        evidence: PageSnapshot
    ): AccessibilityStatus? = synchronized(lock) {
        currentPageStatus(authorization, evidence)?.takeIf { pendingAction == null }
    }

    override fun isPageCurrent(
        authorization: OperationAuthorization,
        evidence: PageSnapshot
    ): Boolean = currentPageStatus(authorization, evidence) != null

    override fun capturePage(
        authorization: OperationAuthorization,
        evidence: PageSnapshot,
        region: ScreenBounds
    ): AccessibilityReadResult<WindowImage> {
        fun rejected(failure: AccessibilityReadResult.Rejected, verifiedPage: PageSnapshot?):
            AccessibilityReadResult.Rejected {
            synchronized(lock) {
                val issuer = when (authorization) {
                    is OperationLease -> authorization.factIssuer
                    is ChildAuthorization -> authorization.factIssuer
                }
                if (issuer === factIssuer) {
                    val reason = listOfNotNull(
                        "BUSINESS_CAPTURE", failure.captureStage?.name, failure.reason.name,
                        failure.screenshotErrorCode?.let { "CODE_" + it.toString().replace("-", "NEG_") }
                    ).joinToString("_")
                    // Associate the original proven request, never a later page or a copied capability.
                    // Resource admission refusal is not a newly dispatched
                    // platform failure. Actual timeout/callback failure keeps
                    // its own anomaly and original diagnostic stage.
                    val expectedBusy = failure.reason == ReadRejection.BUSY &&
                        (failure.captureStage == CaptureStage.PLATFORM_IN_FLIGHT ||
                            failure.captureStage == CaptureStage.PLATFORM_INTERVAL)
                    factLocked(RuntimeFactKind.PAGE_ISSUE, RuntimeFactOutcome.UNKNOWN, reason,
                        evidence = verifiedPage, owner = authorization,
                        nature = if (expectedBusy) RuntimeFactNature.NORMAL else RuntimeFactNature.ANOMALY)
                }
            }
            return failure
        }
        val status = availablePageStatus(authorization, evidence)
            ?: return rejected(AccessibilityReadResult.Rejected(ReadRejection.STALE,
                captureStage = CaptureStage.READ_ADMISSION), null)
        val result = accessibility.captureWindow(evidence.window, status, region) {
            availablePageStatus(authorization, evidence) != null
        }
        if (result is AccessibilityReadResult.Success && availablePageStatus(authorization, evidence) == null) {
            result.value.close()
            return rejected(AccessibilityReadResult.Rejected(ReadRejection.STALE,
                captureStage = CaptureStage.POST_CAPTURE), evidence)
        }
        if (result is AccessibilityReadResult.Rejected) return rejected(result, evidence)
        return result
    }

    override fun gestureCoordinates(
        authorization: OperationAuthorization,
        evidence: PageSnapshot
    ): GestureCoordinateContext? {
        val host = synchronized(lock) {
            if (availablePageStatus(authorization, evidence) == null) return null
            gestureHost?.takeIf { it.connection == evidence.connectionGeneration }
        } ?: return null
        val coordinates = runCatching { host.api.coordinates() }.getOrNull() ?: return null
        return synchronized(lock) {
            coordinates.takeIf { gestureHost === host && availablePageStatus(authorization, evidence) != null }
        }
    }

    private fun actionArea(
        request: GestureIntentRequest,
        window: WindowSnapshot
    ): ScreenBounds? {
        // The submitting transaction confirms its own page/target; runtime checks geometry only.
        val rect = when (val intent = request.intent) {
            is GestureIntent.Tap -> intent.targetBounds
            is GestureIntent.DoubleTap -> intent.targetBounds
            is GestureIntent.VerticalSwipe -> intent.viewport
            is GestureIntent.CurvedSwipe -> intent.viewport
            is GestureIntent.DirectionalSwipe -> intent.viewport
            is GestureIntent.HorizontalPagingSwipe -> intent.viewport
            is GestureIntent.CalibrationSwipe -> intent.region
        }
        val bounds = window.bounds
        val coordinates = request.executionContext.coordinateContext
        if (coordinates.displayId != 0 ||
            rect.left >= rect.right ||
            rect.top >= rect.bottom ||
            rect.left < maxOf(0, bounds.left) ||
            rect.top < maxOf(0, bounds.top) ||
            rect.right > minOf(coordinates.widthPixels, bounds.right) ||
            rect.bottom > minOf(coordinates.heightPixels, bounds.bottom)
        ) return null
        return ScreenBounds(rect.left, rect.top, rect.right, rect.bottom)
    }

    override fun submitAction(
        authorization: OperationAuthorization,
        pageVersion: Long,
        request: GestureIntentRequest,
        expectedDraft: Pair<EditorTarget, String>?,
        locateTarget: (PageSnapshot) -> ScreenBounds?
    ): ActionResult = submit(authorization, pageVersion, request, locateTarget, expectedDraft, null)

    override fun submitClosingNavigation(
        lease: OperationLease,
        pageVersion: Long,
        request: GestureIntentRequest,
        destinationBusinessId: String,
        locateTarget: (PageSnapshot) -> ScreenBounds?,
        locateContinuation: (PageSnapshot) -> ScreenBounds?
    ): ActionResult = submit(lease, pageVersion, request, locateTarget, null, destinationBusinessId to locateContinuation)

    private fun submit(
        authorization: OperationAuthorization,
        pageVersion: Long,
        request: GestureIntentRequest,
        locateTarget: (PageSnapshot) -> ScreenBounds?,
        expectedDraft: Pair<EditorTarget, String>?,
        route: Pair<String, (PageSnapshot) -> ScreenBounds?>?
    ): ActionResult {
        // Business-owned component projection runs outside the authority lock.
        val candidate = synchronized(lock) {
            closingNavigation?.let { closing ->
                closing to page?.takeIf { it.version == pageVersion && closing.destinationVersion == it.version }
            }
        }
        val expected = if (route != null && request.intent is GestureIntent.DoubleTap) {
            candidate?.let { (closing, evidence) ->
                evidence?.let { runCatching { closing.locate(it) }.getOrNull() }
            }
        } else null
        val reservation = synchronized(lock) {
            val now = accessibility.status()
            if (!running) return rejectAction(ActionResult.Reason.NOT_RUNNING, authorization, request, pageVersion)
            reconcileLocked(now)
            if (lease == null ||
                lease?.businessId != authorization.businessId ||
                authorization.generation.value != generation
            )
                return rejectAction(ActionResult.Reason.INVALID_LEASE, authorization, request, pageVersion)
            if (!ownsLocked(authorization))
                return rejectAction(ActionResult.Reason.NOT_CURRENT_OWNER, authorization, request, pageVersion)
            if ((pendingAction != null || editorInFlight)) return rejectAction(ActionResult.Reason.ACTION_CHANNEL_BUSY, authorization, request, pageVersion)
            val evidence = page?.takeIf { it.version == pageVersion && freshEvidenceLocked(it, now) } ?: run {
                scheduleLocked(0)
                return rejectAction(ActionResult.Reason.STALE_PAGE, authorization, request, pageVersion)
            }
            val host = gestureHost?.takeIf { it.connection == now.connectionGeneration }
                ?: return rejectAction(ActionResult.Reason.NOT_AVAILABLE, authorization, request, pageVersion)
            val owner = recipientsLocked().singleOrNull()
                ?: return rejectAction(ActionResult.Reason.NOT_CURRENT_OWNER, authorization, request, pageVersion)
            val area = actionArea(request, evidence.window)
                ?: return rejectAction(ActionResult.Reason.STALE_PAGE, authorization, request, pageVersion)
            val closing = closingNavigation
            if (closing != null) {
                val intent = request.intent as? GestureIntent.DoubleTap
                if (route == null || closing.owner !== authorization || route.first != closing.destination ||
                    candidate == null || candidate.first !== closing || candidate.second !== evidence ||
                    !closing.firstCompleted || closing.secondId != null || closing.expired() ||
                    closing.destinationVersion != evidence.version || !closing.sameWindow(evidence) ||
                    intent == null || expected == null || area != expected ||
                    intent.preferredBounds != intent.targetBounds
                ) return rejectAction(ActionResult.Reason.NOT_AVAILABLE, authorization, request, pageVersion)
            } else if (route != null) {
                if (authorization !is OperationLease || request.intent !is GestureIntent.Tap ||
                    route.first == authorization.businessId || route.first !in businesses ||
                    candidate != null
                ) return rejectAction(ActionResult.Reason.NOT_AVAILABLE, authorization, request, pageVersion)
            }
            val wait = undispatchedRetry
            if (wait != null && wait.owner === authorization && wait.window == evidence.window &&
                wait.intent == request.intent && remainingRetryMillis(wait) > 0L
            ) {
                // No engine submission, no new physical receipt, and no repeated failure archive.
                if (executionThread === Thread.currentThread()) deferredRetry = wait
                return ActionResult.Rejected(ActionResult.Reason.NOT_AVAILABLE)
            }
            if (executionThread === Thread.currentThread()) deferredRetry = null
            if (route != null) {
                if (closing == null) {
                    closingNavigation = ClosingNavigation(authorization as OperationLease, evidence.window,
                        evidence.connectionGeneration, evidence.configurationGeneration, route.first,
                        route.second, request.id, System.nanoTime() + TimeUnit.SECONDS.toNanos(30))
                } else {
                    closing.secondId = request.id
                }
            }
            PendingAction(
                authorization, owner, host, evidence, request, area, authorization.rootTaskId,
                now.windowTopologyRevision, needsPageTextLocked(), locateTarget, expectedDraft
            ).also {
                pendingAction = it
                actionFactLocked(it, RuntimeFactKind.ACTION_REQUESTED)
            }
        }
        // Never enter the engine under runtime's authority lock (the engine calls our guard).
        val accepted = try {
            reservation.host.api.submit(
                request,
                object : GestureListener {
                    override fun onResult(result: GestureResult) = handleActionResult(reservation, result)

                    override fun onReceiptWaitStarted(id: String, limitMs: Long) {
                        if (runtimeArchiveFactSink == null) return
                        synchronized(lock) {
                            if (pendingAction === reservation && id == reservation.request.id &&
                                !reservation.reported && limitMs > 0L
                            ) actionFactLocked(reservation, RuntimeFactKind.ACTION_RECEIPT_WAIT_STARTED,
                                RuntimeFactOutcome.UNKNOWN, waitLimitMs = limitMs)
                        }
                    }

                    override val onSegmentFact = actionSegmentObserver(reservation)

                    override fun onDrained(id: String) = handleActionDrained(reservation, id)
                }
            )
        } catch (_: RuntimeException) {
            handleActionResult(reservation, GestureResult(request.id, GestureStatus.UNKNOWN,
                "submission_exception", faultConfirmed = true))
            return ActionResult.SubmissionUnknown(request.id)
        }
        synchronized(lock) {
            // An exact synchronous receipt is stronger evidence than a contradictory submit return.
            if (!accepted && reservation.reported) return ActionResult.Submitted(request.id)
            if (!accepted) actionFactLocked(
                reservation, RuntimeFactKind.ACTION_SUBMISSION,
                RuntimeFactOutcome.FAILURE, "ENGINE_REJECTED"
            )
            if (!accepted && pendingAction === reservation) {
                pendingAction = null
                settleClosingNavigationLocked(reservation, GestureStatus.NOT_DISPATCHED)
            }
        }
        if (accepted && synchronized(lock) { reservation.cancelRequested })
            runCatching { reservation.host.api.cancel(request.id) }
        return if (accepted) ActionResult.Submitted(request.id) else ActionResult.Rejected(ActionResult.Reason.NOT_AVAILABLE)
    }

    private fun settleClosingNavigationLocked(action: PendingAction, result: GestureStatus) {
        val closing = closingNavigation ?: return
        if (closing.owner !== action.authorization) return
        val completed = result == GestureStatus.COMPLETED && action.dispatchTopologyRevision != null
        when (action.request.id) {
            closing.firstId -> if (completed) closing.firstCompleted = true
                else closingNavigation = null
            closing.secondId -> when {
                completed -> closing.secondCompleted = true
                result == GestureStatus.NOT_DISPATCHED && action.dispatchTopologyRevision == null -> {
                    closing.secondId = null
                    closing.destinationVersion = null
                }
                else -> closingNavigation = null
            }
        }
    }

    private fun handleActionResult(
        action: PendingAction,
        result: GestureResult
    ) {
        val deliver = synchronized(lock) {
            if (pendingAction !== action || result.id != action.request.id || action.reported) return
            action.reported = true
            action.unknown = result.status == GestureStatus.UNKNOWN
            settleClosingNavigationLocked(action, result.status)
            val confirmed = result.faultConfirmed
            actionFactLocked(
                action, RuntimeFactKind.ACTION_RESULT,
                when (result.status) {
                    GestureStatus.COMPLETED -> RuntimeFactOutcome.SUCCESS
                    GestureStatus.CANCELLED -> RuntimeFactOutcome.CANCELLED
                    GestureStatus.UNKNOWN -> RuntimeFactOutcome.UNKNOWN
                    else -> RuntimeFactOutcome.FAILURE
                },
                if (confirmed) result.reason else result.status.name,
                faultConfirmed = confirmed,
                gestureResult = result
            )
            if (!action.unknown) pendingAction = null
            val current = ownsLocked(action.authorization) && gestureHost === action.host
            if (current) {
                if (result.status == GestureStatus.NOT_DISPATCHED && !action.cancelRequested) {
                    val previous = undispatchedRetry?.takeIf {
                        it.owner === action.authorization && it.window == action.page.window &&
                            it.intent == action.request.intent
                    }
                    val stage = if (previous == null) 0 else minOf(previous.stage + 1, retryDelays.lastIndex)
                    undispatchedRetry = UndispatchedRetry(
                        action.authorization, action.page.window, action.request.intent, stage,
                        System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(retryDelays[stage])
                    )
                } else if (undispatchedRetry?.let {
                        it.owner === action.authorization && it.window == action.page.window &&
                            it.intent == action.request.intent
                    } == true
                ) undispatchedRetry = null
                // Observe immediately, including real page handoff. Only an attempt to
                // repeat the same failed intent consumes its existing bounded cadence.
                // A confirmed non-dispatch cannot change the UI. A real dispatch
                // or an unknown physical outcome still requires fresh observation.
                if (result.status != GestureStatus.NOT_DISPATCHED || action.dispatchTopologyRevision != null)
                    invalidateLocked()
                scheduleLocked(0)
            }
            current
        }
        if (deliver && isCurrent(action.authorization))
            runCatching { action.transaction.onActionResult(RuntimeActionReceipt(action.authorization, action.page.version, result)) }
                .onFailure {
                    synchronized(lock) {
                        actionFactLocked(action, RuntimeFactKind.CALLBACK_FAILED, RuntimeFactOutcome.FAILURE,
                            "ACTION_RESULT_CONSUMER", faultConfirmed = true)
                    }
                }
    }

    /** Optional evidence of the physical adapter retains the original immutable
     * action identity, never acquires authority, and never releases the action slot. */
    private fun actionSegmentObserver(action: PendingAction): ((String, GestureSegmentFact) -> Unit)? {
        val sink = gestureSegmentSink ?: return null
        val transactionId = diagnosticId(action.authorization.token)
        val actionId = diagnosticId(action.request.id)
        return observer@{ id, fact ->
            if (id != action.request.id) return@observer
            val outcome = when (fact.status) {
                GestureStatus.CANCELLED -> RuntimeFactOutcome.CANCELLED
                GestureStatus.COMPLETED, null -> RuntimeFactOutcome.SUCCESS
                GestureStatus.NOT_DISPATCHED, GestureStatus.FAILED -> RuntimeFactOutcome.FAILURE
                GestureStatus.UNKNOWN -> RuntimeFactOutcome.UNKNOWN
            }
            val kind = if (fact.pointerReleaseReason != null) {
                if (fact.status == null) RuntimeFactKind.ACTION_POINTER_RELEASE_DISPATCHED
                else RuntimeFactKind.ACTION_POINTER_RELEASE_RESULT
            } else {
                if (fact.status == null) RuntimeFactKind.ACTION_SEGMENT_DISPATCHED
                else RuntimeFactKind.ACTION_SEGMENT_RESULT
            }
            val page = action.page
            runCatching {
                sink(RuntimeFact(
                    kind = kind,
                    outcome = outcome,
                    generation = action.authorization.generation.value,
                    reason = fact.pointerReleaseReason ?: fact.status?.name,
                    taskId = action.taskId,
                    transactionId = transactionId,
                    actionId = actionId,
                    pageVersion = page.version,
                    windowId = page.window.windowId,
                    connectionGeneration = page.connectionGeneration,
                    configurationGeneration = page.configurationGeneration,
                    windowRevision = page.windowRevision,
                    businessId = action.authorization.businessId,
                    gestureSegment = fact
                ))
            }
        }
    }

    private fun handleActionDrained(
        action: PendingAction,
        id: String
    ) {
        val deliver = synchronized(lock) {
            if (id != action.request.id || action.drained) return
            action.drained = true
            if (pendingAction !== action) {
                // A normal result frees the authority slot before the physical engine
                // reports that its serialized channel has drained.
                if (action.reported && !action.unknown) actionFactLocked(action,
                    RuntimeFactKind.ACTION_CHANNEL_RELEASED)
                return
            }
            pendingAction = null
            actionFactLocked(action, RuntimeFactKind.ACTION_CHANNEL_RELEASED)
            val current = ownsLocked(action.authorization) && gestureHost === action.host
            if (running) {
                // Slot release is a physical fact, never a business success or a new authorization.
                if (current) invalidateLocked()
                scheduleLocked(0)
            }
            current && action.unknown
        }
        if (deliver && isCurrent(action.authorization))
            runCatching { action.transaction.onActionChannelReleased(id) }
                .onFailure {
                    synchronized(lock) {
                        actionFactLocked(action, RuntimeFactKind.CALLBACK_FAILED, RuntimeFactOutcome.FAILURE,
                            "ACTION_CHANNEL_RELEASE_CONSUMER", faultConfirmed = true)
                    }
                }
    }

    override fun close() {
        val host = synchronized(lock) {
            if (closed) return
            stopLocked("RUNTIME_CLOSED")
            closed = true
            businesses.clear()
            worker.shutdownNow()
            execution.shutdownNow()
            gestureHost.also { gestureHost = null }
        }
        host?.api?.close()
    }
}
