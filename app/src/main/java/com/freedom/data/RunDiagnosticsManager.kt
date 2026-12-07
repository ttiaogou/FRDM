package com.freedom.data

import com.freedom.features.shared.personalvisit.NearbyPage

import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.AccessibilityTreeLimits
import com.freedom.core.accessibility.api.NodeTextCapture
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.BusinessCycleBoundary
import com.freedom.core.logging.BusinessCycleOrigin
import com.freedom.core.logging.RunLogSeveritySource
import android.content.Context
import android.app.ActivityManager
import android.app.Application
import android.os.Build
import android.os.Process
import android.os.SystemClock
import com.freedom.core.logging.RunDiagnosticAnalyzer
import com.freedom.core.logging.RunDiagnosticCounters
import com.freedom.core.logging.RunDiagnosticEvent
import com.freedom.core.logging.RunIncidentEvidencePolicy
import com.freedom.core.logging.RunDiagnosticReport
import com.freedom.core.logging.RunDiagnosticHistoryAnalyzer
import com.freedom.core.logging.RunLogBudgetPolicy
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel
import com.freedom.application.ports.RunDiagnosticsPort
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.FileVisitResult
import java.nio.file.attribute.BasicFileAttributes
import java.io.IOException
import java.util.UUID
import java.util.ArrayDeque
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ScheduledThreadPoolExecutor
import android.os.Looper
import android.util.Log
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.SynchronousQueue

/**
 * Run-scoped observability store. It keeps the existing monitor UI log separate from structured,
 * byte-budgeted traces and creates a deterministic diagnostic report when a run is sealed.
 * User-facing message bodies and contact labels are redacted before entering this store.
 */
class RunDiagnosticsManager private constructor(context: Context) : RunDiagnosticsPort {
    companion object {
    private const val HISTORY_LIMIT = 20
    private const val HISTORY_TOTAL_BYTES = 64L * 1024L * 1024L
    private const val MAX_RECENT_EVENTS = 512
    private const val COUNTER_CHECKPOINT_INTERVAL_MS = 2_000L
    private const val WRITER_QUEUE_CAPACITY = 1024
    private const val DEDUP_WINDOW_MS = RunLogBudgetPolicy.DEDUPLICATION_WINDOW_MS
    private const val MARKER_FILE = "active_run.json"
    internal const val AI_CONTEXT_RECORD_LIMIT = 512 * 1024
    internal const val AI_CONTEXT_RUN_LIMIT = 2L * 1024L * 1024L
    private const val MAX_OCR_TEST_ARCHIVES = 3
    private const val MAX_OCR_TEST_TOTAL_BYTES = 200L * 1024L * 1024L
    private const val MAX_OCR_TEST_TRANSACTION_BYTES = 66L * 1024L * 1024L
    private const val MAX_OCR_TEST_INPUT_BYTES = 34 * 1024 * 1024
    private const val MAX_OCR_TEST_ARTIFACT_BYTES = 8 * 1024 * 1024
    private const val MAX_OCR_TEST_EVENT_BYTES = 16 * 1024
    private const val MAX_OCR_TEST_EVENTS = 1024
    private const val MAX_OCR_TEST_EVENT_TOTAL_BYTES = 8L * 1024L * 1024L

    @Volatile private var instance: RunDiagnosticsManager? = null

    fun get(context: Context): RunDiagnosticsManager = synchronized(this) {
        instance ?: RunDiagnosticsManager(context.applicationContext).also { instance = it }
    }

    }

    /** Registered by the Android composition root; data storage remains platform-agnostic. */
    @Volatile private var incidentScreenshotCapture: ((RunDiagnosticEvent) -> ByteArray?)? = null
    private var incidentTriggerWindow: ((RunDiagnosticInput) -> WindowRef?)? = null

    @Synchronized
    fun registerIncidentScreenshotCapture(
        contextAtTrigger: ((RunDiagnosticInput) -> WindowRef?)? = null,
        capture: ((RunDiagnosticEvent) -> ByteArray?)?
    ): java.io.Closeable {
        incidentScreenshotCapture = capture
        incidentTriggerWindow = contextAtTrigger
        return java.io.Closeable {
            synchronized(this) {
                if (incidentScreenshotCapture === capture && incidentTriggerWindow === contextAtTrigger) {
                    incidentScreenshotCapture = null
                    incidentTriggerWindow = null
                }
            }
        }
    }

    private data class OcrTestTransaction(
        val testId: String,
        val directory: File,
        val startedAtEpochMs: Long,
        var nextSequence: Long = 1L,
        var admittedEvents: Int = 0,
        var admittedEventBytes: Long = 0L,
        var droppedEvents: Int = 0,
        var writeFailures: Int = 0,
        var inputWritePending: Boolean = false,
        val inputLatch: CountDownLatch = CountDownLatch(1),
        @Volatile var inputWriteSucceeded: Boolean = false,
        var inputWidth: Int = 0,
        var inputHeight: Int = 0,
        var inputSha256: String? = null,
        val requestIds: LinkedHashSet<String> = LinkedHashSet(),
        var finishRequested: Boolean = false,
        val sealLatch: CountDownLatch = CountDownLatch(1),
        @Volatile var sealSucceeded: Boolean = false
    )

    private data class ActiveRun(
        val runId: String,
        val processSessionId: String,
        val mode: String,
        val startedAt: Long,
        val directory: File,
        var nextSequence: Long = 1L,
        val rollingStore: RunEventRollingStore = RunEventRollingStore(directory),
        val incidentStore: RunIncidentEvidenceStore,
        var incidentQueueRejected: Long = 0,
        // Bounded pending trigger references, not another event/evidence buffer.
        val pendingPageAnomalies: LinkedHashMap<Long, RunDiagnosticEvent> = LinkedHashMap(),
        val nodeMissingReasons: LinkedHashMap<Long, String> = LinkedHashMap(),
        var lastPageAnomalyAttemptMs: Long = -1_000L,
        var pageAnomalyWritePending: Boolean = false,
        var ocrSourceWritePending: Boolean = false,
        var ocrSourceTreeWritePending: Boolean = false,
        var incidentUnexpectedFailures: Long = 0,
        var writtenEventBytes: Long = 0L,
        var normalEvictedEvents: Long = 0L,
        var normalEvictedBytes: Long = 0L,
        var aiReplyBoundaryCyclesPublished: Long = 0L,
        var browseBoundaryCyclesPublished: Long = 0L,
        var nearbyBoundaryCyclesPublished: Long = 0L,
        var cycleBoundaryReplacedEvents: Long = 0L,
        var cycleBoundaryReplacedBytes: Long = 0L,
        var cycleBoundaryPublishFailures: Long = 0L,
        var cycleProcessPublishedEvents: Long = 0L,
        var cycleProcessPublishedBytes: Long = 0L,
        var cycleProcessReplacedEvents: Long = 0L,
        var cycleProcessReplacedBytes: Long = 0L,
        var privateConfirmedSendObservations: Long = 0L,
        var greetingsConfirmedSendObservations: Long = 0L,
        var privateCompletedSendObservations: Long = 0L,
        var greetingsCompletedSendObservations: Long = 0L,
        var publishedHandoffCycles: Long = 0L,
        var publishedImageVerifiedCycles: Long = 0L,
        var publishedAiCycleElapsedMs: Long = 0L,
        var publishedBrowseCycleElapsedMs: Long = 0L,
        var queueDroppedEvents: Long = 0L,
        var budgetDroppedEvents: Long = 0L,
        var acceptedEvents: Long = 0L,
        var writtenEvents: Long = 0L,
        var errorEvents: Long = 0L,
        var warningEvents: Long = 0L,
        var deduplicatedEvents: Long = 0L,
        var incidentAggregatedDetailEvents: Long = 0L,
        var droppedEvents: Long = 0L,
        var droppedBytes: Long = 0L,
        var truncatedRecords: Long = 0L,
        var truncatedBytes: Long = 0L,
        var writeFailures: Long = 0L,
        var reservedErrorDetailBytes: Long = 0L,
        var writtenErrorDetailBytes: Long = 0L,
        var errorDetailDroppedCount: Long = 0L,
        var errorDetailDroppedBytes: Long = 0L,
        var aiContextReservedBytes: Long = 0L,
        var aiContextWrittenBytes: Long = 0L,
        var aiContextWrittenRecords: Long = 0L,
        var aiContextDroppedRecords: Long = 0L,
        var lastCounterPersistAtMs: Long = 0L,
        // Writer-only resource measurements; fixed checkpoint slots, not a new event log.
        val startedElapsedMs: Long = SystemClock.elapsedRealtime(),
        var lastResourceMeasurementElapsedMs: Long? = null,
        val resourceMeasurements: JSONObject = JSONObject().put("checkpoints", JSONObject()),
        var lastSignature: String = "",
        var lastEventAt: Long = 0L,
        var pendingDuplicateCount: Long = 0L,
        var pendingDuplicateType: String = "",
        var finishRequested: Boolean = false,
        var finishResult: String = "STOPPED",
        var finishReason: String? = null,
        var fallbackFinishFuture: ScheduledFuture<*>? = null,
        var immediateFinalizationScheduled: Boolean = false,
        var incidentExpiryFuture: ScheduledFuture<*>? = null,
        val finishLatch: CountDownLatch = CountDownLatch(1),
        val recentEvents: ArrayDeque<RunDiagnosticEvent> = ArrayDeque(),
        val businessCycleEvidence: RunBusinessCycleEvidence = RunBusinessCycleEvidence()
    )

    private val appContext = context.applicationContext
    /** Stable only for this app process; runId remains the run boundary. */
    private val processSessionId = UUID.randomUUID().toString()
    private val rootDirectory = File(appContext.filesDir, "freedom_diagnostics")
    private val runsDirectory = File(rootDirectory, "runs")
    private val ocrTestRoot = File(rootDirectory, "ocr_tests")
    private val ocrTests = LinkedHashMap<String, OcrTestTransaction>()
    private val incidentHistory = RunIncidentHistoryStore(File(rootDirectory, RunIncidentHistoryStore.DIRECTORY))
    private val markerFile = File(rootDirectory, MARKER_FILE)
    private val historyLock = Any()
    /** Serializes begin/finish transitions without blocking diagnostic event methods during disk I/O. */
    private val runLifecycleLock = Any()
    private val finishScheduler = createRunDiagnosticsFinishScheduler()
    // One in-flight platform capture, no backlog of stale screenshots. The
    // existing diagnostic writer remains the only evidence-file owner.
    private val screenshotWorker = createIncidentScreenshotWorker()
    private val writer = ThreadPoolExecutor(
        1,
        1,
        0L,
        TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(WRITER_QUEUE_CAPACITY),
        { runnable -> Thread(runnable, "Freedom-RunDiagnosticsWriter").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy()
    )

    @Volatile private var activeRun: ActiveRun? = null
    @Volatile private var finalizingRun: ActiveRun? = null
    @Volatile private var finalizationPending: Boolean = false
    @Volatile private var initializationSucceeded = false
    private val initializationLatch = CountDownLatch(1)
    private val initializationCallbacks = mutableListOf<(Boolean) -> Unit>()

    init {
        MonitorStore.beginRunStateStartup()
        runCatching {
            writer.execute {
                var startupSucceeded = false
                var resumedRunReady = false
                try {
                    check(rootDirectory.mkdirs() || rootDirectory.isDirectory) { "无法创建诊断根目录" }
                    check(runsDirectory.mkdirs() || runsDirectory.isDirectory) { "无法创建诊断运行目录" }
                    check(ocrTestRoot.mkdirs() || ocrTestRoot.isDirectory) { "无法创建 OCR 诊断目录" }
                    recoverPreviousRunIfNeeded()
                    recoverInterruptedOcrTests()
                    if (MonitorStore.persistedRunRequest(appContext)) {
                        beginRun(mode = "PAGE_OBSERVATION", resumedAfterProcessRecovery = true)
                        // A stop can race startup recovery. The stop command shares the lifecycle
                        // lock and, if it committed first, this recheck prevents publishing a
                        // diagnostic-only run after user authorization has already been cleared.
                        val stillRequested = MonitorStore.persistedRunRequest(appContext)
                        resumedRunReady = stillRequested && activeRun != null
                        if (!stillRequested && activeRun != null) {
                            finishRun(result = "STOPPED", reason = "启动恢复期间运行授权已清除")
                        }
                        if (stillRequested) check(resumedRunReady) { "进程恢复后的诊断运行未建立" }
                    }
                    startupSucceeded = true
                } catch (error: Exception) {
                    Log.e("RunDiagnosticsManager", "诊断启动恢复失败；运行授权保持关闭", error)
                } finally {
                    val ready = runCatching {
                        MonitorStore.completeRunStateStartup(
                            appContext,
                            initialized = startupSucceeded,
                            resumedRunReady = resumedRunReady
                        )
                    }.onFailure { error ->
                        Log.e("RunDiagnosticsManager", "运行授权启动门闩无法完成；继续 fail-closed", error)
                        MonitorStore.failRunStateStartup()
                    }.isSuccess && startupSucceeded
                    initializationSucceeded = ready
                    completeInitialization(ready)
                }
            }
        }.onFailure { error ->
            Log.e("RunDiagnosticsManager", "诊断启动工作未能排队；运行授权保持关闭", error)
            MonitorStore.failRunStateStartup()
            completeInitialization(false)
        }
    }

    private fun completeInitialization(succeeded: Boolean) {
        val callbacks = synchronized(this) {
            initializationSucceeded = succeeded
            initializationLatch.countDown()
            initializationCallbacks.toList().also { initializationCallbacks.clear() }
        }
        callbacks.forEach { callback -> runCatching { callback(succeeded) } }
    }

    override fun whenInitialized(onComplete: (Boolean) -> Unit) {
        val completed = synchronized(this) {
            if (initializationLatch.count == 0L) initializationSucceeded
            else {
                initializationCallbacks += onComplete
                null
            }
        }
        if (completed != null) runCatching { onComplete(completed) }
    }

    /** Returns the diagnostic run currently accepting events, for pairing with sample archives. */
    @Synchronized
    override fun activeRunId(): String? = activeRun?.takeUnless { it.finishRequested }?.runId

    /**
     * Waits for the exact diagnostic report linked to a completed sample run. This is used only
     * from the background export worker; it never forces an active task to stop.
     */
    override fun awaitFinalizedRun(runId: String, timeoutMillis: Long): Boolean {
        if (!isSafeRunId(runId)) return false
        val report = File(File(runsDirectory, runId), "diagnostic_report.txt")
        val (state, shouldRequestFinalization) = synchronized(this) {
            val active = activeRun?.takeIf { it.runId == runId }
            val finalizing = finalizingRun?.takeIf { it.runId == runId }
            (active ?: finalizing) to (active?.finishRequested == true)
        }
        state ?: return report.isFile
        // A sample archive is only exportable after its task stopped. If the diagnostic manager
        // has already received that stop request but its fallback timer has not fired yet, ask it
        // to run the idempotent finalizer now so the paired report is available in this export.
        if (shouldRequestFinalization) finishRunForState(state)
        val completed = runCatching { state.finishLatch.await(timeoutMillis, TimeUnit.MILLISECONDS) }
            .getOrDefault(false)
        if (!completed) return false
        return report.isFile
    }

    override fun withSealedHistoryForExport(copy: (Set<String>) -> Unit) {
        synchronized(historyLock) {
            // No task is stopped for export. Skip active/finalizing directories, and
            // serialize the copy with history retention rather than the event writer lock.
            copy(setOfNotNull(activeRun?.runId, finalizingRun?.runId))
        }
    }

    private fun isSafeRunId(value: String): Boolean =
        value.matches(Regex("[A-Za-z0-9._-]{1,120}")) && value != "." && value != ".."

    @Synchronized
    override fun isReadyForRunStart(): Boolean =
        initializationSucceeded && activeRun?.finishRequested != true && !finalizationPending

    override fun awaitReadyForRunStart(timeoutMillis: Long): Boolean {
        require(timeoutMillis >= 0L)
        check(Looper.myLooper() != Looper.getMainLooper()) { "诊断封存等待必须在工作线程执行" }
        val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        val initialized = try {
            initializationLatch.await(timeoutMillis, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        if (!initialized || !initializationSucceeded) return false
        val state = synchronized(this) {
            activeRun?.takeIf { it.finishRequested } ?: finalizingRun
        }
        if (state != null) {
            val remainingMillis = TimeUnit.NANOSECONDS.toMillis(
                (deadlineNanos - System.nanoTime()).coerceAtLeast(0L)
            )
            val completed = try {
                state.finishLatch.await(remainingMillis, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                false
            }
            if (!completed) return false
        }
        return isReadyForRunStart()
    }

    fun beginRun(mode: String, resumedAfterProcessRecovery: Boolean = false): String =
        synchronized(runLifecycleLock) lifecycle@{
        // Do not wait for a previous writer/finalizer from the UI or while the
        // caller holds MonitorStore's lock. The start UI performs readiness
        // waiting before publishing run intent. Other callers must be ready.
        val existing = synchronized(this) state@{
            activeRun?.let {
                check(!it.finishRequested) { "上一次诊断报告仍在收尾，无法复用已关闭的运行会话" }
                return@state it.runId
            }
            check(!finalizationPending) { "上一次诊断报告仍在封存，请勿并发启动新任务" }
            null
        }
        if (existing != null) return@lifecycle existing
        // Startup recovery owns stale markers and runs on this manager's serial writer before
        // readiness is published; never rescan historical evidence on a start/observation path.
        val runId = "${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(8)}"
        val directory = File(runsDirectory, runId)
        check(directory.mkdirs() || directory.isDirectory) { "无法创建运行诊断目录" }
        val state = ActiveRun(
            runId = runId,
            processSessionId = processSessionId,
            mode = mode.ifBlank { "UNKNOWN" },
            startedAt = System.currentTimeMillis(),
            directory = directory,
            incidentStore = RunIncidentEvidenceStore(
                directory,
                RunDiagnosticEventJsonCodec::encode,
                captureScreenshot = { event ->
                    incidentScreenshotCapture?.invoke(event)
                        ?: throw RunIncidentEvidenceStore.ScreenshotUnavailable(
                            if (incidentScreenshotCapture == null) "NO_ANDROID_CAPTURE_PROVIDER" else "CAPTURE_CALLBACK_EMPTY"
                        )
                },
                submitScreenshot = { task ->
                    try {
                        screenshotWorker.execute(task)
                        true
                    } catch (_: RejectedExecutionException) {
                        false
                    }
                },
                onScreenshotReady = { scheduleScreenshotCommit(runId) }
            )
        )
        // Keep filesystem marker I/O outside the manager monitor. The process run gate remains
        // closed until this transaction returns, so no business observation can consume this run.
        check(writeMarker(
            JSONObject()
                .put("schemaVersion", 1)
                .put("active", true)
                .put("runId", runId)
                .put("mode", state.mode)
                .put("startedAtEpochMs", state.startedAt)
                .put("processPid", Process.myPid())
                .put("processName", if (Build.VERSION.SDK_INT >= 28) Application.getProcessName() else appContext.packageName)
                .put("directory", runId)
        )) { "运行诊断活动标记未能持久化；拒绝发布运行会话" }
        synchronized(this) {
            check(activeRun == null && !finalizationPending) { "诊断运行状态在启动事务期间发生变化" }
            activeRun = state
            recordInternal(
                state,
                RunDiagnosticEvent(
                    sequence = 0L,
                    eventId = UUID.randomUUID().toString(),
                    runId = runId,
                    taskId = runId,
                    traceId = runId,
                    timestampEpochMs = state.startedAt,
                    elapsedRealtimeMs = SystemClock.elapsedRealtime(),
                    level = RunLogLevel.INFO,
                    category = RunLogCategory.TASK,
                    component = "RunCoordinator",
                    eventType = "run_started",
                    message = if (resumedAfterProcessRecovery) "任务运行会话在进程恢复后重新建立；上一进程运行已单独标记为异常结束" else "运行任务开始；mode=${state.mode}",
                    currentState = "RUNNING",
                    result = "STARTED"
                ),
                allowDedup = false
            )
        }
        runId
    }

    /** Records a redacted free-text log as a structured diagnostic event. */
    @Synchronized
    fun recordLog(message: String) = recordLogWithOrigin(message, null)

    private fun recordLogWithOrigin(message: String, origin: BusinessCycleOrigin?) {
        val current = activeRun ?: return
        val now = System.currentTimeMillis()
        val safeBeforeLimit = RunLogBudgetPolicy.redactSensitivePayload(message)
        val event = RunLogBudgetPolicy.toEvent(
            message = safeBeforeLimit,
            runId = current.runId,
            sequence = current.nextSequence++,
            timestampEpochMs = now,
            elapsedRealtimeMs = SystemClock.elapsedRealtime(),
            processSessionId = current.processSessionId
        ).let { origin?.attach(it) ?: it }
        val sourceBytes = RunLogBudgetPolicy.utf8Size(safeBeforeLimit)
        val storedBytes = RunLogBudgetPolicy.utf8Size(event.message)
        if (storedBytes < sourceBytes) {
            current.truncatedRecords++
            current.truncatedBytes += (sourceBytes - storedBytes).toLong()
        }
        recordInternal(
            current,
            event,
            allowDedup = event.level != RunLogLevel.ERROR && event.level != RunLogLevel.FATAL
        )
    }

    /** Do not let an asynchronous legacy callback borrow a later active run. */
    @Synchronized
    override fun recordLogForRun(runId: String, message: String): Boolean {
        if (activeRun?.takeIf { !it.finishRequested }?.runId != runId) return false
        recordLog(message)
        return true
    }

    @Synchronized
    override fun captureBusinessCycleOrigin(taskId: String?, runGeneration: Long?): BusinessCycleOrigin? {
        val current = activeRun?.takeUnless { it.finishRequested }
            ?: return BusinessCycleOrigin(null, taskId, runGeneration, null)
        return current.businessCycleEvidence.capture(current.runId, taskId, runGeneration)
    }

    @Synchronized
    override fun recordLogForCycle(origin: BusinessCycleOrigin, message: String): Boolean {
        if (origin.runId == null || activeRun?.takeUnless { it.finishRequested }?.runId != origin.runId)
            return false
        recordLogWithOrigin(message, origin)
        return true
    }

    /** Typed producers share the same sequence, storage and lifecycle as legacy logs. */
    @Synchronized
    override fun recordInput(input: RunDiagnosticInput) {
        recordTypedInput(input,
            allowDedup = input.level != RunLogLevel.ERROR && input.level != RunLogLevel.FATAL)
    }

    @Synchronized
    override fun recordInputForRun(runId: String, input: RunDiagnosticInput): Boolean {
        if (activeRun?.takeIf { !it.finishRequested }?.runId != runId ||
            input.cycleOrigin?.let { it.runId != runId } == true) return false
        recordInput(input)
        return true
    }

    @Synchronized
    override fun recordInputForRun(runId: String, input: RunDiagnosticInput, allowDedup: Boolean) {
        if (activeRun?.takeIf { !it.finishRequested }?.runId != runId) return
        recordTypedInput(input, allowDedup)
    }

    @Synchronized
    override fun recordOcrSourceScreenshot(source: com.freedom.core.logging.OcrObservationContext,
                                           png: ByteArray, capturedAtEpochMs: Long) {
        val state = activeRun?.takeIf { it.runId == source.runId && !it.finishRequested } ?: return
        fun missing(reason: String) {
            recordInputForRun(source.runId, source.input("OCR_SOURCE_SCREENSHOT_EVIDENCE",
                RunLogLevel.INFO, "RunDiagnosticsManager", "OCR source screenshot not admitted")
                .copy(result = "MISSING", reason = reason, evidenceMissingReason = reason,
                    capturedAtEpochMs = capturedAtEpochMs.takeIf { it > 0L }))
        }
        val rejection = when {
            png.isEmpty() -> "SOURCE_FRAME_EMPTY"
            png.size > RunIncidentEvidenceStore.MAX_SCREENSHOT_BYTES -> "SOURCE_FRAME_BYTE_BUDGET"
            capturedAtEpochMs <= 0L -> "SOURCE_FRAME_TIMESTAMP_INVALID"
            !source.observationId.matches(Regex("[0-9a-f]{32}")) -> "SOURCE_FRAME_IDENTITY_INVALID"
            state.ocrSourceWritePending -> "SOURCE_FRAME_WRITER_BUSY"
            !hasQueueRoom(RunEventRollingStore.Lane.WARNING) -> "SOURCE_FRAME_QUEUE_ADMISSION_REJECTED"
            else -> null
        }
        if (rejection != null) {
            if (rejection == "SOURCE_FRAME_QUEUE_ADMISSION_REJECTED") state.incidentQueueRejected++
            missing(rejection)
            return
        }
        state.ocrSourceWritePending = true
        try {
            writer.execute {
                try {
                    state.incidentStore.rememberOcrSourceScreenshot(source, png, capturedAtEpochMs)
                } finally {
                    synchronized(this) { state.ocrSourceWritePending = false }
                }
            }
        } catch (_: RejectedExecutionException) {
            state.ocrSourceWritePending = false
            state.incidentQueueRejected++
            missing("SOURCE_FRAME_WRITER_QUEUE_REJECTED")
        }
    }

    @Synchronized
    override fun recordOcrSourceTree(source: com.freedom.core.logging.OcrObservationContext,
                                     snapshot: AccessibilityTreeSnapshot) {
        val state = activeRun?.takeIf { it.runId == source.runId && !it.finishRequested } ?: return
        fun missing(reason: String) {
            runCatching {
                recordInputForRun(source.runId, source.input("OCR_SOURCE_NODE_EVIDENCE",
                    RunLogLevel.INFO, "RunDiagnosticsManager", "OCR source node evidence not admitted")
                    .copy(result = "MISSING", reason = reason, evidenceMissingReason = reason,
                        capturedAtEpochMs = snapshot.capturedAtEpochMs))
            }
        }
        if (!RunIncidentEvidencePolicy.isValidOcrSourceTree(source, snapshot)) {
            missing("SOURCE_NODE_SNAPSHOT_INVALID")
            return
        }
        if (state.ocrSourceTreeWritePending || !hasQueueRoom(RunEventRollingStore.Lane.WARNING)) {
            missing("SOURCE_NODE_QUEUE_ADMISSION_REJECTED")
            return
        }
        state.ocrSourceTreeWritePending = true
        try {
            writer.execute {
                try {
                    state.incidentStore.rememberOcrSourceTree(source, snapshot)
                } catch (_: Exception) {
                    missing("SOURCE_NODE_WRITER_EXCEPTION")
                } finally {
                    synchronized(this) { state.ocrSourceTreeWritePending = false }
                }
            }
        } catch (_: RejectedExecutionException) {
            state.ocrSourceTreeWritePending = false
            state.incidentQueueRejected++
            missing("SOURCE_NODE_WRITER_QUEUE_REJECTED")
        }
    }

    /** Single typed event conversion, identity allocation, and submission owner.
     *  Each public entry retains its original deduplication admission policy.
     */
    @Synchronized
    private fun recordTypedInput(input: RunDiagnosticInput, allowDedup: Boolean) {
        val current = activeRun ?: return
        if (input.cycleOrigin?.let { it.runId != current.runId } == true) return
        // A recovery opening used to carry only a checkpoint hash, leaving both
        // screenshot and node evidence without a window. Ask the existing Android
        // registration for a current, same-run/task window at ingress, never invent one
        // from a later observation and never overwrite producer-supplied context.
        val scopedInput = if (input.component == "UnifiedRecovery" &&
            (input.eventType == "RECOVERY_TRANSACTION_OPENED" ||
                input.eventType == "RECOVERY_TRANSACTION_RESOLVED" && input.result == "ACTIVE") &&
            input.requestGeneration != null && !input.taskId.isNullOrBlank() &&
            input.windowId == null && input.pageGeneration == null &&
            input.windowGeneration == null && input.packageName == null && input.activityClass == null &&
            input.inputOrigin == null && input.inputOriginEvidence == null
        ) {
            runCatching { incidentTriggerWindow?.invoke(input) }.getOrNull()?.let { window ->
                input.copy(packageName = window.packageName, activityClass = window.activityClass,
                    windowId = window.windowId, pageGeneration = window.generation,
                    windowGeneration = window.generation, inputOrigin = "RECOVERY_TRIGGER_WINDOW",
                    inputOriginEvidence = "LIVE_WINDOW_AT_TRIGGER_INGRESS")
            } ?: input
        } else if (RunIncidentEvidencePolicy.isBrowseAdmissionTrigger(input)) {
            runCatching { incidentTriggerWindow?.invoke(input) }.getOrNull()?.let { window ->
                RunIncidentEvidencePolicy.verifyBrowseAdmissionWindow(input, window)
            } ?: input
        } else if (RunIncidentEvidencePolicy.isNearbyPageFaultTrigger(input)) {
            runCatching { incidentTriggerWindow?.invoke(input) }.getOrNull()?.let { window ->
                RunIncidentEvidencePolicy.verifyNearbyPageFaultWindow(input, window)
            } ?: input
        } else if (RunIncidentEvidencePolicy.isPageFaultIngressCandidate(input)) {
            runCatching { incidentTriggerWindow?.invoke(input) }.getOrNull()?.let { window ->
                RunIncidentEvidencePolicy.attachPageFaultIngressWindow(input, window)
            } ?: input
        } else input
        val associatedInput = current.businessCycleEvidence.observe(scopedInput) ?: return
        // The accepted recovery opening is emitted by the existing authority
        // synchronously for its exact generation. Later progress keeps its
        // own transaction key; never recapture a newer cycle for callbacks.
        val conversionInput = if (associatedInput.component == "UnifiedRecovery" &&
            associatedInput.eventType == "RECOVERY_TRANSACTION_OPENED" && associatedInput.cycleOrigin == null)
            associatedInput.copy(cycleOrigin = current.businessCycleEvidence.capture(
                current.runId, associatedInput.taskId, associatedInput.requestGeneration))
        else associatedInput
        val event = conversionInput.let { input ->
            input.toEvent(
                current.runId, current.nextSequence++, System.currentTimeMillis(), SystemClock.elapsedRealtime(),
                processSessionId = current.processSessionId
            )
        }
        current.businessCycleEvidence.noteBoundaryEvent(event)
        recordInternal(current, event, allowDedup = allowDedup)
    }

    /** Capture completion only queues a bounded writer operation. If rejected,
     * the completed ticket remains available to the next FIFO event or seal. */
    @Synchronized
    private fun scheduleScreenshotCommit(runId: String) {
        val state = activeRun?.takeIf { it.runId == runId } ?: return
        if (!hasQueueRoom(RunEventRollingStore.Lane.WARNING)) return
        try {
            writer.execute { state.incidentStore.drainScreenshot() }
        } catch (_: RejectedExecutionException) {
            // No synchronous fallback and no late sealed-directory write.
        }
    }

    private fun matchingPageTrigger(state: ActiveRun, taskId: String, window: WindowRef?): RunDiagnosticEvent? {
        return selectPendingPageTrigger(state.pendingPageAnomalies.values, taskId, window,
            SystemClock.elapsedRealtime())
    }

    private fun rememberNodeMissing(state: ActiveRun, sequence: Long, reason: String) {
        if (!Regex("[A-Za-z0-9_.:-]{1,100}").matches(reason)) return
        if (state.nodeMissingReasons.size >= 2 * RunLogBudgetPolicy.MAX_INCIDENT_CAPTURES && sequence !in state.nodeMissingReasons) {
            state.nodeMissingReasons.remove(state.nodeMissingReasons.keys.first())
        }
        state.nodeMissingReasons[sequence] = reason
    }

    @Synchronized
    override fun matchingPageAnomalySequence(runId: String, taskId: String, window: WindowRef?): Long? {
        val state = activeRun?.takeIf { it.runId == runId && !it.finishRequested } ?: return null
        return matchingPageTrigger(state, taskId, window)?.sequence
    }

    @Synchronized
    override fun recordPageAnomalyTrigger(runId: String, input: RunDiagnosticInput): Long? {
        val state = activeRun?.takeIf { it.runId == runId && !it.finishRequested } ?: return null
        val sequence = state.nextSequence
        recordInputForRun(runId, input)
        return state.pendingPageAnomalies[sequence]?.sequence
    }

    @Synchronized
    override fun matchingPageAnomalySequence(runId: String, taskId: String, window: WindowRef?,
                                             expectedTriggerSequence: Long): Long? {
        val state = activeRun?.takeIf { it.runId == runId && !it.finishRequested } ?: return null
        return state.pendingPageAnomalies[expectedTriggerSequence]?.takeIf {
            it.taskId == taskId && matchesRecentPageTrigger(it, window, SystemClock.elapsedRealtime())
        }?.sequence
    }

    @Synchronized
    override fun recordPageAnomalyUnavailable(runId: String, taskId: String, window: WindowRef?,
                                              triggerSequence: Long?, reason: String) {
        val state = activeRun?.takeIf { it.runId == runId && !it.finishRequested } ?: return
        val trigger = state.pendingPageAnomalies[triggerSequence ?: return] ?: return
        // Exact selected sequence, not whichever warning arrived most recently.
        if (trigger.taskId != taskId) return
        // With an explicit original sequence, a missing reason needs no new live
        // window proof. It must not become a link to an unrelated page.
        if (window != null && !matchesRecentPageTrigger(trigger, window, SystemClock.elapsedRealtime())) return
        rememberNodeMissing(state, trigger.sequence, reason)
    }

    /** A page-related warning is useful only with explicit matching live window evidence. */
    @Synchronized
    override fun pendingPageAnomaly(window: WindowRef, taskId: String): String? {
        val state = activeRun?.takeUnless { it.finishRequested } ?: return null
        val event = matchingPageTrigger(state, taskId, window)
            ?: state.pendingPageAnomalies.values.filter {
                (it.taskId == "UNKNOWN" || it.taskId == state.runId) &&
                    matchesRecentPageTrigger(it, window, SystemClock.elapsedRealtime())
            }.maxWithOrNull(compareBy<RunDiagnosticEvent> { RunIncidentEvidencePolicy.capturePriority(it) }
                .thenBy { it.sequence }) ?: return null
        val code = Regex("[A-Za-z0-9_.:-]{1,100}")
        val component = event.component.takeIf { code.matches(it) } ?: "PAGE"
        val type = event.eventType.takeIf { code.matches(it) } ?: "ANOMALY"
        val reason = event.reason?.takeIf { code.matches(it) } ?: "UNCONFIRMED"
        return "$component:$type:$reason"
    }

    /** Bound even unsuccessful reads; the writer owns the actual count and structure dedup. */
    @Synchronized
    override fun claimPageAnomaly(runId: String): Boolean {
        val state = activeRun?.takeIf { it.runId == runId && !it.finishRequested } ?: return false
        val now = SystemClock.elapsedRealtime()
        if (state.pageAnomalyWritePending || !state.incidentStore.hasPageEvidenceCapacity ||
            now - state.lastPageAnomalyAttemptMs < 1_000L ||
            !hasQueueRoom(RunEventRollingStore.Lane.WARNING)) return false
        state.lastPageAnomalyAttemptMs = now
        return true
    }

    /** FIFO writer, same run seal barrier and incident retention as other anomaly evidence. */
    @Synchronized
    override fun recordPageAnomaly(runId: String, taskId: String, runGeneration: Long, reason: String,
                                   snapshot: AccessibilityTreeSnapshot, triggerSequence: Long?) {
        val state = activeRun?.takeIf { it.runId == runId && !it.finishRequested } ?: return
        // Preserve the trigger selected before the tree read; never relink to a newer warning.
        if (snapshot.textCapture != NodeTextCapture.NONE || snapshot.nodes.isEmpty() ||
            snapshot.nodes.size > AccessibilityTreeLimits.MAX_NODES_PER_SCAN || snapshot.windowId < 0 ||
            snapshot.windowId != snapshot.window.windowId || state.pageAnomalyWritePending ||
            !state.incidentStore.hasPageEvidenceCapacity) {
            triggerSequence?.let { rememberNodeMissing(state, it, "NODE_SNAPSHOT_INVALID_OR_CAPACITY_REJECTED") }
            return
        }
        if (!Regex("[A-Za-z0-9_.:-]{1,320}").matches(reason) ||
            !Regex("[A-Za-z0-9_.:-]{1,100}").matches(taskId)) return
        val trigger = triggerSequence?.let { state.pendingPageAnomalies[it] }
        if (!state.incidentStore.hasPageEvidenceCapacityFor(trigger)) {
            triggerSequence?.let { rememberNodeMissing(state, it, "NODE_PRIORITY_RESERVE") }
            return
        }
        try {
            if (!hasQueueRoom(RunEventRollingStore.Lane.WARNING)) throw RejectedExecutionException("page evidence queue reserve")
            state.pageAnomalyWritePending = true
            writer.execute {
                try {
                    if (!state.incidentStore.recordPageEvidence(taskId, runGeneration, reason, snapshot, triggerSequence)) {
                        synchronized(this) {
                            triggerSequence?.let { rememberNodeMissing(state, it, "NODE_WRITE_REJECTED_OR_DUPLICATE") }
                        }
                    } else synchronized(this) {
                        triggerSequence?.let { state.pendingPageAnomalies.remove(it) }
                    }
                } catch (_: Exception) {
                    synchronized(this) {
                        state.incidentUnexpectedFailures++
                        triggerSequence?.let { rememberNodeMissing(state, it, "NODE_WRITE_EXCEPTION") }
                    }
                } finally {
                    synchronized(this) { state.pageAnomalyWritePending = false }
                }
            }
        } catch (_: RejectedExecutionException) {
            state.pageAnomalyWritePending = false
            state.incidentQueueRejected++
            triggerSequence?.let { rememberNodeMissing(state, it, "NODE_WRITER_QUEUE_REJECTED") }
        }
    }

    @Synchronized
    override fun beginOcrTest(testId: String): Boolean {
        if (!Regex("[A-Za-z0-9._-]{1,120}").matches(testId) || testId == "." || testId == "..") return false
        if (ocrTests.containsKey(testId) || ocrTests.isNotEmpty()) return false
        val existing = ocrTestRoot.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }.orEmpty()
        val existingBytes = existing.sumOf { directory ->
            directory.walkTopDown().filter(File::isFile).sumOf(File::length)
        }
        val sealedCount = existing.count { runCatching {
            JSONObject(File(it, "manifest.json").readText(Charsets.UTF_8)).optString("state") == "SEALED"
        }.getOrDefault(false) }
        if (sealedCount >= MAX_OCR_TEST_ARCHIVES || existingBytes + (ocrTests.size + 1L) * MAX_OCR_TEST_TRANSACTION_BYTES >= MAX_OCR_TEST_TOTAL_BYTES) return false
        val directory = File(ocrTestRoot, testId)
        if (directory.exists()) return false
        val transaction = OcrTestTransaction(testId, directory, System.currentTimeMillis())
        ocrTests[testId] = transaction
        return try {
            writer.execute {
                try {
                    check(directory.mkdirs() || directory.isDirectory)
                    writeOcrTestManifest(transaction, "ACTIVE", "PENDING", emptyList())
                } catch (_: Exception) {
                    synchronized(this) { transaction.writeFailures++ }
                }
            }
            true
        } catch (_: RejectedExecutionException) {
            ocrTests.remove(testId)
            false
        }
    }

    @Synchronized
    override fun recordOcrTestInput(
        testId: String,
        png: ByteArray,
        width: Int,
        height: Int,
        sha256: String
    ): Boolean {
        val transaction = ocrTests[testId]?.takeIf { !it.finishRequested } ?: return false
        if (png.isEmpty() || png.size > MAX_OCR_TEST_INPUT_BYTES ||
            width !in 1..12_000 || height !in 1..12_000 ||
            !Regex("[a-f0-9]{64}").matches(sha256) || sha256Bytes(png) != sha256 ||
            transaction.inputWritePending || transaction.inputSha256 != null
        ) return false
        val bytes = png.copyOf()
        transaction.inputWritePending = true
        transaction.inputWidth = width
        transaction.inputHeight = height
        transaction.inputSha256 = sha256
        return try {
            writer.execute {
                try {
                    check(transaction.directory.isDirectory || transaction.directory.mkdirs())
                    writeOcrTestBytes(File(transaction.directory, "input.png"), bytes)
                    writeOcrTestManifest(transaction, "ACTIVE", "PENDING", emptyList())
                    transaction.inputWriteSucceeded = true
                } catch (_: Exception) {
                    synchronized(this) { transaction.writeFailures++ }
                    transaction.inputWriteSucceeded = false
                } finally {
                    synchronized(this) {
                        transaction.inputWritePending = false
                        transaction.inputLatch.countDown()
                    }
                }
            }
            true
        } catch (_: RejectedExecutionException) {
            transaction.inputWritePending = false
            transaction.inputSha256 = null
            transaction.writeFailures++
            false
        }
    }

    override fun awaitOcrTestInputStored(testId: String, timeoutMillis: Long): Boolean {
        require(timeoutMillis >= 0L)
        check(Looper.myLooper() != Looper.getMainLooper()) { "OCR 输入证据等待必须在工作线程执行" }
        val transaction = synchronized(this) { ocrTests[testId] } ?: return false
        val completed = try {
            transaction.inputLatch.await(timeoutMillis, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        return completed && transaction.inputWriteSucceeded
    }

    @Synchronized
    override fun recordOcrTestEvent(
        testId: String,
        requestId: String?,
        attempt: Int?,
        eventType: String,
        level: String,
        message: String
    ): Boolean {
        val transaction = ocrTests[testId]?.takeIf { !it.finishRequested } ?: return false
        if (!Regex("[A-Za-z0-9_.:-]{1,100}").matches(eventType) ||
            level !in setOf("INFO", "WARN", "ERROR") ||
            (requestId != null && !Regex("[A-Za-z0-9_.:-]{1,120}").matches(requestId)) ||
            (attempt != null && attempt !in 1..100)
        ) {
            transaction.droppedEvents++
            return false
        }
        val redactedMessage = RunLogBudgetPolicy.redactSensitivePayload(message)
        val messageTruncated = redactedMessage.length > 8_192
        val safeMessage = redactedMessage.take(8_192)
        val line = JSONObject()
            .put("schemaVersion", 1)
            .put("testId", testId)
            .put("requestId", requestId ?: JSONObject.NULL)
            .put("attempt", attempt ?: JSONObject.NULL)
            .put("sequence", transaction.nextSequence)
            .put("timestampEpochMs", System.currentTimeMillis())
            .put("elapsedRealtimeMs", SystemClock.elapsedRealtime())
            .put("eventType", eventType)
            .put("level", level)
            .put("message", safeMessage)
            .put("messageTruncated", messageTruncated)
            .put("messageTruncatedReason", if (messageTruncated) "OCR_TEST_EVENT_MESSAGE_LIMIT" else JSONObject.NULL)
            .toString()
        val bytes = line.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_OCR_TEST_EVENT_BYTES || transaction.admittedEvents >= MAX_OCR_TEST_EVENTS ||
            transaction.admittedEventBytes + bytes.size > MAX_OCR_TEST_EVENT_TOTAL_BYTES
        ) {
            transaction.droppedEvents++
            return false
        }
        if (requestId != null) transaction.requestIds += requestId
        transaction.nextSequence++
        return try {
            writer.execute {
                try {
                    check(transaction.directory.isDirectory || transaction.directory.mkdirs())
                    File(transaction.directory, "events.jsonl").appendBytes(bytes + byteArrayOf(10))
                } catch (_: Exception) {
                    synchronized(this) { transaction.writeFailures++; transaction.droppedEvents++ }
                }
            }
            transaction.admittedEvents++
            transaction.admittedEventBytes += bytes.size
            true
        } catch (_: RejectedExecutionException) {
            transaction.droppedEvents++
            false
        }
    }

    @Synchronized
    override fun finishOcrTest(
        testId: String,
        outcome: String,
        resultJson: String,
        performanceJson: String,
        recoveryJson: String
    ): Boolean {
        val transaction = ocrTests[testId]?.takeIf { !it.finishRequested } ?: return false
        if (!Regex("[A-Za-z0-9_.:-]{1,100}").matches(outcome)) return false
        transaction.finishRequested = true
        val result = boundedOcrTestJson(resultJson, "RESULT_JSON_INVALID_OR_OVER_BUDGET")
        val performance = boundedOcrTestJson(performanceJson, "PERFORMANCE_JSON_INVALID_OR_OVER_BUDGET")
        val recovery = boundedOcrTestJson(recoveryJson, "RECOVERY_JSON_INVALID_OR_OVER_BUDGET")
        return try {
            writer.execute {
                try {
                    check(transaction.directory.isDirectory || transaction.directory.mkdirs())
                    writeOcrTestText(File(transaction.directory, "result.json"), result)
                    writeOcrTestText(File(transaction.directory, "performance.json"), performance)
                    writeOcrTestText(File(transaction.directory, "recovery.json"), recovery)
                    val missing = mutableListOf<String>()
                    if (!File(transaction.directory, "input.png").isFile) missing += "INPUT_IMAGE_NOT_PERSISTED"
                    if (transaction.droppedEvents > 0) missing += "EVENTS_DROPPED_${transaction.droppedEvents}"
                    if (transaction.writeFailures > 0) missing += "EVIDENCE_WRITE_FAILURES_${transaction.writeFailures}"
                    if (result.contains("RESULT_JSON_INVALID_OR_OVER_BUDGET")) missing += "RESULT_JSON_INVALID_OR_OVER_BUDGET"
                    if (performance.contains("PERFORMANCE_JSON_INVALID_OR_OVER_BUDGET")) missing += "PERFORMANCE_JSON_INVALID_OR_OVER_BUDGET"
                    if (recovery.contains("RECOVERY_JSON_INVALID_OR_OVER_BUDGET")) missing += "RECOVERY_JSON_INVALID_OR_OVER_BUDGET"
                    val events = File(transaction.directory, "events.jsonl")
                    if (!events.exists()) events.writeBytes(ByteArray(0))
                    writeOcrTestManifest(transaction, "SEALED", outcome, missing)
                    transaction.sealSucceeded = JSONObject(
                        File(transaction.directory, "manifest.json").readText(Charsets.UTF_8)
                    ).optString("state") == "SEALED"
                } catch (_: Exception) {
                    synchronized(this) { transaction.writeFailures++ }
                    transaction.sealSucceeded = false
                } finally {
                    transaction.sealLatch.countDown()
                }
            }
            true
        } catch (_: RejectedExecutionException) {
            transaction.finishRequested = false
            ocrTests.remove(testId, transaction)
            false
        }
    }

    override fun awaitOcrTestSealed(testId: String, timeoutMillis: Long): Boolean {
        require(timeoutMillis >= 0L)
        check(Looper.myLooper() != Looper.getMainLooper()) { "OCR 测试证据封存等待必须在工作线程执行" }
        val transaction = synchronized(this) { ocrTests[testId] }
        if (transaction == null) {
            val manifest = File(File(ocrTestRoot, testId), "manifest.json")
            return runCatching { JSONObject(manifest.readText(Charsets.UTF_8)).optString("state") == "SEALED" }
                .getOrDefault(false)
        }
        val completed = try {
            transaction.sealLatch.await(timeoutMillis, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        synchronized(this) { ocrTests.remove(testId, transaction) }
        return completed && transaction.sealSucceeded
    }

    private fun boundedOcrTestJson(raw: String, missingReason: String): String {
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_OCR_TEST_ARTIFACT_BYTES) {
            return JSONObject().put("status", "MISSING").put("reason", missingReason).toString()
        }
        return runCatching { JSONObject(raw).toString() }.getOrElse {
            JSONObject().put("status", "MISSING").put("reason", missingReason).toString()
        }
    }

    private fun writeOcrTestManifest(
        transaction: OcrTestTransaction,
        state: String,
        outcome: String,
        missingReasons: List<String>
    ) {
        val files = JSONArray()
        listOf("input.png", "events.jsonl", "result.json", "performance.json", "recovery.json")
            .map { File(transaction.directory, it) }
            .filter(File::isFile)
            .forEach { file ->
                files.put(JSONObject()
                    .put("path", file.name)
                    .put("sizeBytes", file.length())
                    .put("sha256", sha256(file)))
            }
        val missing = JSONArray().apply { missingReasons.forEach { put(it) } }
        val manifest = JSONObject()
            .put("schemaVersion", 1)
            .put("testId", transaction.testId)
            .put("state", state)
            .put("outcome", outcome)
            .put("startedAtEpochMs", transaction.startedAtEpochMs)
            .put("finishedAtEpochMs", if (state == "SEALED") System.currentTimeMillis() else JSONObject.NULL)
            .put("requestIds", JSONArray().apply { transaction.requestIds.forEach { put(it) } })
            .put("attemptedEvents", transaction.admittedEvents)
            .put("admittedEventBytes", transaction.admittedEventBytes)
            .put("droppedEvents", transaction.droppedEvents)
            .put("writeFailures", transaction.writeFailures)
            .put("input", JSONObject()
                .put("status", if (File(transaction.directory, "input.png").isFile) "CAPTURED" else "MISSING")
                .put("width", transaction.inputWidth.takeIf { it > 0 } ?: JSONObject.NULL)
                .put("height", transaction.inputHeight.takeIf { it > 0 } ?: JSONObject.NULL)
                .put("sha256", transaction.inputSha256 ?: JSONObject.NULL))
            .put("missingReasons", missing)
            .put("files", files)
        writeOcrTestText(File(transaction.directory, "manifest.json"), manifest.toString(2))
    }

    private fun writeOcrTestText(target: File, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        check(bytes.size <= MAX_OCR_TEST_ARTIFACT_BYTES)
        writeOcrTestBytes(target, bytes)
    }

    private fun writeOcrTestBytes(target: File, bytes: ByteArray) {
        val parent = target.parentFile ?: throw IllegalStateException("OCR test evidence parent is missing")
        check(parent.isDirectory || parent.mkdirs())
        val temporary = File(parent, target.name + ".tmp")
        temporary.writeBytes(bytes)
        try {
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun sha256Bytes(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

    private fun recoverInterruptedOcrTests() {
        val directories = ocrTestRoot.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }.orEmpty()
        for (directory in directories) {
            val manifestFile = File(directory, "manifest.json")
            val manifest = runCatching { JSONObject(manifestFile.readText(Charsets.UTF_8)) }.getOrNull()
            if (manifest?.optString("state") != "ACTIVE") continue
            val testId = directory.name
            if (!Regex("[A-Za-z0-9._-]{1,120}").matches(testId)) continue
            val now = System.currentTimeMillis()
            val events = File(directory, "events.jsonl")
            val event = JSONObject()
                .put("schemaVersion", 1)
                .put("testId", testId)
                .put("requestId", JSONObject.NULL)
                .put("attempt", JSONObject.NULL)
                .put("sequence", events.takeIf(File::isFile)?.readLines()?.size?.plus(1) ?: 1)
                .put("timestampEpochMs", now)
                .put("eventType", "PROCESS_INTERRUPTED")
                .put("level", "ERROR")
                .put("message", "OCR 测试进程在事务封存前退出；本次证据标记为部分")
            events.appendText(event.toString() + "\n", Charsets.UTF_8)
            writeOcrTestText(File(directory, "result.json"),
                JSONObject().put("status", "FAILED").put("failureKind", "PROCESS_INTERRUPTED")
                    .put("missingReason", "PROCESS_EXIT_BEFORE_TEST_SEAL").toString())
            writeOcrTestText(File(directory, "performance.json"),
                JSONObject().put("status", "MISSING").put("reason", "PROCESS_EXIT_BEFORE_PERFORMANCE_SEAL").toString())
            writeOcrTestText(File(directory, "recovery.json"),
                JSONObject().put("status", "PROCESS_INTERRUPTED")
                    .put("screenshotStatus", "NOT_APPLICABLE")
                    .put("screenshotReason", "STANDALONE_IMAGE_TEST_HAS_NO_LIVE_PAGE_CONTEXT")
                    .put("nodeTreeStatus", "NOT_APPLICABLE")
                    .put("nodeTreeReason", "STANDALONE_IMAGE_TEST_HAS_NO_ACCESSIBILITY_PAGE_CONTEXT").toString())
            val transaction = OcrTestTransaction(
                testId = testId,
                directory = directory,
                startedAtEpochMs = manifest.optLong("startedAtEpochMs", directory.lastModified()),
                admittedEvents = events.takeIf(File::isFile)?.readLines()?.size ?: 1,
                admittedEventBytes = events.takeIf(File::isFile)?.length() ?: 0L,
                droppedEvents = manifest.optInt("droppedEvents"),
                writeFailures = manifest.optInt("writeFailures"),
                inputWidth = manifest.optJSONObject("input")?.optInt("width") ?: 0,
                inputHeight = manifest.optJSONObject("input")?.optInt("height") ?: 0,
                inputSha256 = manifest.optJSONObject("input")?.optString("sha256")?.takeIf { it != "null" },
                requestIds = manifest.optJSONArray("requestIds")?.let { ids ->
                    LinkedHashSet<String>().apply {
                        for (index in 0 until ids.length()) ids.optString(index).takeIf {
                            Regex("[A-Za-z0-9_.:-]{1,120}").matches(it)
                        }?.let { add(it) }
                    }
                } ?: LinkedHashSet()
            )
            writeOcrTestManifest(transaction, "SEALED", "PROCESS_INTERRUPTED", listOf("PROCESS_EXIT_BEFORE_TEST_SEAL"))
        }
    }

    /** The plugin pipe is bound to the run that issued the OCR request, never a later run. */
    @Synchronized
    internal fun recordOcrPluginDiagnostic(runId: String, requestId: String, attempt: Int, level: RunLogLevel, message: String,
                                           source: com.freedom.core.logging.OcrObservationContext? = null) {
        if (activeRun?.takeIf { !it.finishRequested }?.runId != runId) return
        if (source != null) {
            if (source.runId != runId) return
            recordTypedInput(source.input("ocr_plugin_diagnostic", level, "OcrPlugin",
                "requestId=$requestId;attempt=$attempt;$message", "$requestId-attempt-$attempt"),
                allowDedup = false)
            return
        }
        recordTypedInput(RunDiagnosticInput(
            eventType = "ocr_plugin_diagnostic",
            category = RunLogCategory.COLLECTION,
            level = level,
            component = "OcrPlugin",
            message = "requestId=$requestId;attempt=$attempt;$message",
            traceId = requestId,
            requestId = requestId,
            actionId = "$requestId-attempt-$attempt"
        ), allowDedup = false)
    }

    /** The caller binds the sink to the original run; late callbacks cannot enter another run. */
    @Synchronized
    override fun recordAiContextDiagnostic(runId: String, jsonLine: String) {
        val state = activeRun?.takeIf { it.runId == runId && !it.finishRequested } ?: return
        val bytes = jsonLine.toByteArray(Charsets.UTF_8).size.toLong() + 1L
        if (bytes > AI_CONTEXT_RECORD_LIMIT || state.aiContextReservedBytes + bytes > AI_CONTEXT_RUN_LIMIT ||
            jsonLine.isBlank() || '\n' in jsonLine || '\r' in jsonLine
        ) {
            state.aiContextDroppedRecords++
            return
        }
        if (!hasQueueRoom(RunEventRollingStore.Lane.NORMAL)) {
            state.aiContextDroppedRecords++
            return
        }
        state.aiContextReservedBytes += bytes
        try {
            writer.execute {
                runCatching {
                    File(state.directory, "ai_context_diagnostics.jsonl").appendText(jsonLine + "\n", Charsets.UTF_8)
                }.onSuccess {
                    synchronized(this) {
                        state.aiContextWrittenRecords++
                        state.aiContextWrittenBytes += bytes
                    }
                }.onFailure {
                    synchronized(this) { state.aiContextDroppedRecords++ }
                }
            }
        } catch (_: RejectedExecutionException) {
            state.aiContextReservedBytes -= bytes
            state.aiContextDroppedRecords++
        }
    }

    /** Explicit structured event entry point for modules that already have typed event data. */
    @Synchronized
    override fun recordStructured(
        eventType: String,
        category: RunLogCategory,
        level: RunLogLevel,
        component: String,
        message: String,
        actionId: String?,
        windowId: Int?,
        previousState: String?,
        currentState: String?,
        result: String?,
        reason: String?,
        errorType: String?,
        errorDetail: String?,
        packageName: String?,
        activityClass: String?,
        pageGeneration: Long?,
        inputOrigin: String?,
        inputOriginEvidence: String?,
        viewId: String?
    ) {
        recordTypedInput(
            RunDiagnosticInput(
                eventType = eventType, level = level, category = category,
                component = component, message = message, actionId = actionId,
                windowId = windowId, previousState = previousState, currentState = currentState,
                result = result, reason = reason, errorType = errorType, errorDetail = errorDetail,
                packageName = packageName, activityClass = activityClass, pageGeneration = pageGeneration,
                inputOrigin = inputOrigin, inputOriginEvidence = inputOriginEvidence, viewId = viewId
            ),
            allowDedup = result == "DEDUPLICATED"
        )
    }

    override fun recordException(
        component: String,
        eventType: String,
        message: String,
        error: Throwable,
        actionId: String?,
        windowId: Int?
    ) {
        recordStructured(
            eventType = eventType,
            category = RunLogCategory.ERROR,
            level = RunLogLevel.ERROR,
            component = component,
            message = message,
            actionId = actionId,
            windowId = windowId,
            errorType = error.javaClass.name,
            errorDetail = error.stackTraceToString()
        )
    }

    fun finishRun(result: String = "STOPPED", reason: String? = null) {
        finishRunForState(expectedState = null, result = result, reason = reason)
    }

    private fun finishRunForState(
        expectedState: ActiveRun?,
        result: String = "STOPPED",
        reason: String? = null
    ) = synchronized(runLifecycleLock) lifecycle@{
        synchronized(this) state@{
            val state = activeRun ?: return@state
            if (expectedState != null && state !== expectedState) return@state
            if (state.finishRequested) {
                if (result != "STOPPED") state.finishResult = result
                if (!reason.isNullOrBlank()) state.finishReason = reason
                // The owning service calls this after runtime cleanup; cancel the fallback timer so
                // the report cannot seal before the runtime/archive cleanup has appended its evidence.
                if (!state.immediateFinalizationScheduled) {
                    state.immediateFinalizationScheduled = true
                    state.fallbackFinishFuture?.cancel(false)
                    state.fallbackFinishFuture = null
                    finishScheduler.execute { finalizeRequestedRun(state) }
                }
                return@state
            }
            state.finishRequested = true
            state.finishResult = result
            state.finishReason = reason
            // Fallback for cases where the AccessibilityService is unavailable to receive refresh.
            state.fallbackFinishFuture = finishScheduler.schedule(
                { finalizeRequestedRun(state) },
                15_000,
                TimeUnit.MILLISECONDS
            )
        }
    }

    private fun finalizeRequestedRun(state: ActiveRun) {
        val result: String
        val reason: String?
        val finishEvent: RunDiagnosticEvent
        synchronized(this) {
            if (activeRun !== state || !state.finishRequested) {
                // Another scheduled completion may run after the owning finalizer has already
                // detached this state. Only the actual finalizer releases the completion latch.
                return
            }
            flushDuplicateSummary(state)
            state.incidentExpiryFuture?.cancel(false)
            state.incidentExpiryFuture = null
            result = state.finishResult
            reason = state.finishReason
            finishEvent = RunDiagnosticEvent(
                sequence = state.nextSequence++,
                eventId = UUID.randomUUID().toString(),
                runId = state.runId,
                taskId = state.runId,
                traceId = state.runId,
                timestampEpochMs = System.currentTimeMillis(),
                elapsedRealtimeMs = SystemClock.elapsedRealtime(),
                level = RunLogLevel.INFO,
                category = RunLogCategory.TASK,
                component = "RunCoordinator",
                eventType = "run_finished",
                message = "运行任务结束；result=$result${reason?.let { "；reason=$it" }.orEmpty()}",
                previousState = "RUNNING",
                currentState = result,
                result = result,
                reason = reason
            )
            state.acceptedEvents++
            finalizingRun = state
            activeRun = null
            finalizationPending = true
        }
        val finalize = Runnable {
            try {
                appendEventLine(state, finishEvent)
                finishIncidentEvidence(state)
                val sealUsage = sealEvents(state.directory)
                state.resourceMeasurements.put("eventSeal", JSONObject()
                    .put("sourceBytes", sealUsage.sourceBytes)
                    .put("temporaryBytes", sealUsage.temporaryBytes)
                    .put("coexistingBytesAtPublication", sealUsage.sourceBytes + sealUsage.temporaryBytes)
                    .put("newlySealed", sealUsage.newlySealed))
                val finishedAt = System.currentTimeMillis()
                val storedEvents = readEvents(state.directory)
                val reportEvents = if (storedEvents.isNotEmpty()) storedEvents else state.recentEvents.toList()
                // Keep the displayed error/warning totals aligned with the event evidence used
                // by the analyzer. Failed writes remain visible in dropped/write-failure counters.
                val reportCounters = counters(state).copy(
                    errorEvents = reportEvents.count(RunDiagnosticAnalyzer::isRuntimeFailureEvent).toLong(),
                    warningEvents = reportEvents.count {
                        it.level == RunLogLevel.WARN && !RunDiagnosticAnalyzer.isPreviousRunRecoveryEvent(it)
                    }.toLong()
                )
                writeCounterSnapshot(state.directory, RunDiagnosticEventJsonCodec.counters(reportCounters).toString())
                val baseReport = RunDiagnosticAnalyzer.analyze(
                    runId = state.runId,
                    result = result,
                    startedAtEpochMs = state.startedAt,
                    finishedAtEpochMs = finishedAt,
                    events = reportEvents,
                    counters = reportCounters
                )
                val report = RunDiagnosticHistoryAnalyzer.enrich(
                    baseReport,
                    loadHistoricalIssueCodes(excludingRunId = state.runId)
                )
                writeReport(state.directory, report)
                // Existing history owner applies the existing budgets before the
                // final measurement. The current run and its evidence are protected.
                val retention = runCatching { pruneHistory(state.runId) }.getOrElse {
                    JSONObject().put("status", "RETENTION_FAILED")
                }
                measureResourceUsage(state, "FINALIZING_BEFORE_MANIFEST", retention)
                // The run is already detached; export indexes only surviving sealed
                // evidence on the writer. Never stall or change a business recovery.
                runCatching {
                    RunIncidentAiExport.writeSealedRun(
                        state.directory, state.runId, state.startedAt, finishedAt, state.mode, result)
                }.onFailure { synchronized(this) { state.incidentUnexpectedFailures++ } }
                if (state.aiContextWrittenRecords > 0L || state.aiContextDroppedRecords > 0L) {
                    runCatching {
                        File(state.directory, "ai_context_diagnostics_summary.json").writeText(JSONObject()
                            .put("schemaVersion", 1)
                            .put("writtenRecords", state.aiContextWrittenRecords)
                            .put("writtenBytes", state.aiContextWrittenBytes)
                            .put("droppedRecords", state.aiContextDroppedRecords)
                            .put("recordLimitBytes", AI_CONTEXT_RECORD_LIMIT)
                            .put("runLimitBytes", AI_CONTEXT_RUN_LIMIT)
                            .toString(), Charsets.UTF_8)
                    }
                }
                writeDiagnosticManifest(state.directory, state.runId)
                check(writeMarker(
                    JSONObject()
                        .put("schemaVersion", 1)
                        .put("active", false)
                        .put("runId", state.runId)
                        .put("mode", state.mode)
                        .put("startedAtEpochMs", state.startedAt)
                        .put("finishedAtEpochMs", finishedAt)
                        .put("result", result)
                        .put("directory", state.runId)
                )) { "运行诊断结束标记未能持久化" }
                runCatching { appendCompletionSummary(report) }
            } catch (error: Exception) {
                synchronized(this) { state.writeFailures++ }
                finishIncidentEvidence(state)
                runCatching {
                    val fallback = RunDiagnosticAnalyzer.analyze(
                        runId = state.runId,
                        result = "DIAGNOSTIC_FINALIZATION_FAILED",
                        startedAtEpochMs = state.startedAt,
                        finishedAtEpochMs = System.currentTimeMillis(),
                        events = readEvents(state.directory).ifEmpty { state.recentEvents.toList() },
                        counters = counters(state)
                    ).copy(
                        conclusion = "诊断封存过程发生异常：${error.javaClass.simpleName}。原始运行事件仍保留在本地目录，报告可能不完整。"
                    )
                    writeReport(state.directory, fallback)
                    writeDiagnosticManifest(state.directory, state.runId)
                    check(writeMarker(
                        JSONObject()
                            .put("schemaVersion", 1)
                            .put("active", false)
                            .put("runId", state.runId)
                            .put("mode", state.mode)
                            .put("startedAtEpochMs", state.startedAt)
                            .put("finishedAtEpochMs", System.currentTimeMillis())
                            .put("result", "DIAGNOSTIC_FINALIZATION_FAILED")
                            .put("finalizationFailed", true)
                            .put("directory", state.runId)
                    )) { "运行诊断失败状态标记未能持久化" }
                }
            } finally {
                synchronized(this) {
                    if (finalizingRun === state) finalizingRun = null
                    finalizationPending = false
                    state.finishLatch.countDown()
                }
            }
        }
        enqueueFinalizer(finalize)
    }

    /** Idempotent recovery: an active marker from a previous process becomes an interrupted run. */
    fun recoverPreviousRunIfNeeded(): Boolean {
        // A live in-process owner is never a previous-process interruption.
        val canRecover = synchronized(this) { activeRun == null && finalizingRun == null }
        if (!canRecover) return false
        if (!markerFile.exists()) return false
        check(markerFile.isFile) { "运行诊断标记路径不是普通文件" }
        val markerText = try {
            markerFile.readText(Charsets.UTF_8)
        } catch (error: IOException) {
            throw IllegalStateException("运行诊断标记读取失败；不得将读取错误视为无活动运行", error)
        }
        val marker = try {
            JSONObject(markerText)
        } catch (error: Exception) {
            throw IllegalStateException("运行诊断标记格式无效；原文件已保留", error)
        }
        check(marker.optInt("schemaVersion", -1) == 1) { "运行诊断标记版本不受支持；原文件已保留" }
        check(marker.has("active")) { "运行诊断标记缺少 active 状态；原文件已保留" }
        check(marker.get("active") is Boolean) { "运行诊断标记 active 类型无效；原文件已保留" }
        if (!marker.optBoolean("active", false)) return false
        val runId = marker.optString("runId").takeIf { isSafeRunId(it) }
            ?: throw IllegalStateException("活动运行标记缺少 runId；原文件已保留")
        val safeDirectory = File(runsDirectory, runId)
        check(safeDirectory.canonicalPath.startsWith(runsDirectory.canonicalPath + File.separator)) {
            "活动运行标记目录越界；原文件已保留"
        }
        check(safeDirectory.mkdirs() || safeDirectory.isDirectory) { "活动运行证据目录不可用；原标记已保留" }
        val startedAt = marker.optLong("startedAtEpochMs", safeDirectory.lastModified())
        val finishedAt = System.currentTimeMillis()
        // The process may have stopped before the canonical compatibility file was sealed.
        val sealed = runCatching { sealEvents(safeDirectory) }.isSuccess
        // Never create a canonical file containing only a recovery marker if segment sealing
        // failed: that would hide the original spool. Analyze surviving sources instead.
        val recoveryMarkerWritten = sealed && runCatching {
            if (readEvents(safeDirectory).none { it.eventType == "previous_run_recovered_uncleanly" }) {
                appendRecoveryEvent(safeDirectory, runId, finishedAt, previousProcessExitEvidence(marker, startedAt, finishedAt))
            }
        }.isSuccess
        check(sealed) { "运行事件分段封存失败；活动标记保留以便后续恢复重试" }
        val recoveredEvents = readEvents(safeDirectory)
        val incidentRecoveryFailures = RunIncidentEvidenceStore.recoverInterrupted(safeDirectory) +
            if (runCatching { writeIncidentIndex(safeDirectory) }.isSuccess) 0L else 1L
        val reconstructed = countersFromEvents(safeDirectory, recoveredEvents).let {
            it.copy(
                writeFailures = it.writeFailures + if (recoveryMarkerWritten) 0L else 1L,
                incidentWriteFailures = it.incidentWriteFailures + incidentRecoveryFailures
            )
        }
        val baseReport = RunDiagnosticAnalyzer.analyze(
            runId = runId,
            result = "ABORTED_UNCLEANLY",
            startedAtEpochMs = startedAt,
            finishedAtEpochMs = finishedAt,
            events = recoveredEvents,
            counters = reconstructed
        ).copy(
            conclusion = "上一次进程未留下正常结束标记。此报告由下次启动时恢复生成；异步队列及最近计数检查点可能不完整。" +
                if (recoveryMarkerWritten) "" else "分段封存或恢复标记写入失败，保留可读取的原始证据。"
        )
        val report = RunDiagnosticHistoryAnalyzer.enrich(
            baseReport,
            loadHistoricalIssueCodes(excludingRunId = runId)
        )
        check(runCatching { writeReport(safeDirectory, report) }.isSuccess) {
            "恢复报告写入失败；活动标记保留以便后续恢复重试"
        }
        // A recovered process cannot recreate missing observations or late
        // callbacks. Mark those gaps in a bounded, read-only AI export.
        runCatching {
            RunIncidentAiExport.writeSealedRun(
                safeDirectory, runId, startedAt, finishedAt,
                marker.optString("mode", "UNKNOWN"), "ABORTED_UNCLEANLY")
        }
        check(runCatching {
            writeCounterSnapshot(safeDirectory, RunDiagnosticEventJsonCodec.counters(report.counters).toString())
            writeDiagnosticManifest(safeDirectory, runId)
        }.isSuccess) { "恢复计数或清单写入失败；活动标记保留以便后续恢复重试" }
        check(writeMarker(
            JSONObject()
                .put("schemaVersion", 1)
                .put("active", false)
                .put("recoveredAfterProcessExit", true)
                .put("runId", runId)
                .put("startedAtEpochMs", startedAt)
                .put("finishedAtEpochMs", finishedAt)
                .put("result", "ABORTED_UNCLEANLY")
                .put("directory", runId)
        )) { "恢复报告已生成，但非活动标记未能原子持久化；原活动标记已保留" }
        pruneHistory(runId)
        return true
    }

    private fun loadHistoricalIssueCodes(excludingRunId: String): List<Set<String>> =
        runsDirectory.listFiles().orEmpty()
            .filter { it.isDirectory && it.name != excludingRunId && File(it, "diagnostic_report.json").isFile }
            .sortedByDescending { File(it, "diagnostic_report.json").lastModified() }
            .take(HISTORY_LIMIT - 1)
            .mapNotNull { directory ->
                runCatching {
                    val report = JSONObject(File(directory, "diagnostic_report.json").readText(Charsets.UTF_8))
                    val issues = report.optJSONArray("issues") ?: JSONArray()
                    buildSet {
                        for (index in 0 until issues.length()) {
                            issues.optJSONObject(index)?.optString("code")
                                ?.takeIf(String::isNotBlank)
                                ?.let(::add)
                        }
                    }
                }.getOrNull()
            }

    override fun latestReportText(): String {
        val latest = runsDirectory.listFiles()
            .orEmpty()
            .filter { it.isDirectory && File(it, "diagnostic_report.txt").isFile }
            .maxByOrNull { File(it, "diagnostic_report.txt").lastModified() }
            ?: return "暂无诊断报告。完成或停止一次运行任务后，将自动生成诊断报告。"
        val file = File(latest, "diagnostic_report.txt")
        return runCatching {
            RunLogBudgetPolicy.truncateUtf8(file.readText(Charsets.UTF_8), RunLogBudgetPolicy.MAX_DIAGNOSTIC_REPORT_BYTES)
        }.getOrDefault("诊断报告读取失败：${file.name}")
    }

    fun latestReportFile(): File? = runsDirectory.listFiles()
        .orEmpty()
        .filter { it.isDirectory && File(it, "diagnostic_report.txt").isFile }
        .maxByOrNull { File(it, "diagnostic_report.txt").lastModified() }
        ?.let { File(it, "diagnostic_report.txt") }

    private fun recordInternal(state: ActiveRun, event: RunDiagnosticEvent, allowDedup: Boolean) {
        synchronized(this) {
            if (activeRun !== state) return
            val mergeableTrigger = RunIncidentEvidencePolicy.triggerLevel(event) != null &&
                RunIncidentEvidencePolicy.transactionKey(event) != null
            val recoveryLifecycleProof = event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED &&
                event.component == "UnifiedRecovery" && event.eventType in setOf(
                    "RECOVERY_TRANSACTION_OPENED", "RECOVERY_TRANSACTION_PROGRESS",
                    "RECOVERY_TRANSACTION_RESOLVED", "RECOVERY_TRANSACTION_INTERRUPTED")
            if (allowDedup && !mergeableTrigger && !recoveryLifecycleProof) {
                val signature = "${event.level}|${event.category}|${event.eventType}|${event.taskId}|${event.traceId}|${event.parentEventId}|${event.actionId}|${event.windowId}|${event.pageGeneration}|${event.requestGeneration}|${event.result}|${event.reason}|${event.message}"
                val now = event.timestampEpochMs
                if (signature == state.lastSignature && now - state.lastEventAt in 0..DEDUP_WINDOW_MS) {
                    state.deduplicatedEvents++
                    state.pendingDuplicateCount++
                    state.pendingDuplicateType = event.eventType
                    state.lastEventAt = now
                    persistCountersSnapshot(state, force = state.deduplicatedEvents % 50L == 0L)
                    return
                }
                flushDuplicateSummary(state)
                state.lastSignature = signature
                state.lastEventAt = now
            }
            var detailBytesToReserve = 0L
            val eventWithDetail = event.errorDetail?.let { rawDetail ->
                val redactedDetail = RunLogBudgetPolicy.redactSensitivePayload(rawDetail)
                var detailBudget = minOf(
                    RunLogBudgetPolicy.utf8Size(redactedDetail),
                    RunLogBudgetPolicy.MAX_ERROR_DETAIL_BYTES - 1
                )
                var safeDetail = RunLogBudgetPolicy.truncateUtf8(redactedDetail, detailBudget)
                var detailLineBytes = errorDetailLine(event, safeDetail).toByteArray(Charsets.UTF_8).size.toLong() + 1L
                while (detailLineBytes > RunLogBudgetPolicy.MAX_ERROR_DETAIL_BYTES && detailBudget > 0) {
                    detailBudget = (detailBudget * 3 / 4).coerceAtLeast(0)
                    safeDetail = RunLogBudgetPolicy.truncateUtf8(redactedDetail, detailBudget)
                    detailLineBytes = errorDetailLine(event, safeDetail).toByteArray(Charsets.UTF_8).size.toLong() + 1L
                }
                if (state.reservedErrorDetailBytes + detailLineBytes > RunLogBudgetPolicy.MAX_ERROR_DETAILS_TOTAL_BYTES) {
                    state.errorDetailDroppedCount++
                    state.errorDetailDroppedBytes += RunLogBudgetPolicy.utf8Size(rawDetail).toLong()
                    event.copy(errorDetail = null)
                } else {
                    if (RunLogBudgetPolicy.utf8Size(safeDetail) < RunLogBudgetPolicy.utf8Size(rawDetail)) {
                        state.truncatedRecords++
                        val originalDetailBytes = RunLogBudgetPolicy.utf8Size(rawDetail).toLong()
                        val storedDetailBytes = RunLogBudgetPolicy.utf8Size(safeDetail).toLong()
                        state.truncatedBytes += (originalDetailBytes - storedDetailBytes).coerceAtLeast(0L)
                    }
                    detailBytesToReserve = detailLineBytes
                    event.copy(errorDetail = safeDetail)
                }
            } ?: event
            val boundedEvent = boundEventFields(eventWithDetail)
            val jsonLine = RunDiagnosticEventJsonCodec.encode(boundedEvent)
            val originalBytes = RunDiagnosticEventJsonCodec.encode(event).toByteArray(Charsets.UTF_8).size + 1
            val safeBytes = jsonLine.toByteArray(Charsets.UTF_8).size + 1
            state.reservedErrorDetailBytes += detailBytesToReserve
            state.acceptedEvents++
            if (event.level == RunLogLevel.ERROR || event.level == RunLogLevel.FATAL) state.errorEvents++
            if (event.level == RunLogLevel.WARN) state.warningEvents++
            if (safeBytes < originalBytes) {
                state.truncatedRecords++
                state.truncatedBytes += (originalBytes - safeBytes).toLong()
            }
            registerPendingPageTrigger(state, boundedEvent)
            enqueueEvent(state, boundedEvent)
            if (state.acceptedEvents % 50L == 0L) persistCountersSnapshot(state, force = true)
        }
    }

    /** Only admitted events can select a fault-time node read. Category is not a
     * substitute for an explicitly known producer window. Keep legacy candidates. */
    private fun registerPendingPageTrigger(state: ActiveRun, event: RunDiagnosticEvent) {
        val recoveryTarget = RunIncidentEvidencePolicy.isExactRecoveryCaptureTarget(event)
        if ((!recoveryTarget && RunIncidentEvidencePolicy.triggerLevel(event) == null) ||
            (event.windowId ?: -1) < 0 || event.pageGeneration == null ||
            event.packageName.isNullOrBlank()) return
        val eligible = (event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED &&
            RunIncidentEvidencePolicy.hasPhysicalTriggerWindow(event)) ||
            event.category in setOf(RunLogCategory.NAVIGATION, RunLogCategory.GESTURE,
                RunLogCategory.TASK, RunLogCategory.INPUT) ||
            RunIncidentEvidencePolicy.transactionKey(event)?.family == "OCR"
        if (!eligible || (RunIncidentEvidencePolicy.isBrowseAdmissionTrigger(event) &&
                !RunIncidentEvidencePolicy.hasOwnedBrowseAdmissionEvidence(event)) ||
            (RunIncidentEvidencePolicy.isNearbyPageFaultTrigger(event) &&
                !RunIncidentEvidencePolicy.hasOwnedPageFaultIngressEvidence(event)) ||
            (RunIncidentEvidencePolicy.isMessageReadBlocked(event) &&
                event.inputOriginEvidence != "FAULT_AT_TRIGGER")) return
        val now = SystemClock.elapsedRealtime()
        val expired = state.pendingPageAnomalies.values.filterNot {
            matchesRecentPageTrigger(it, null, now)
        }
        expired.forEach {
            state.pendingPageAnomalies.remove(it.sequence)
            if (!state.nodeMissingReasons.containsKey(it.sequence))
                rememberNodeMissing(state, it.sequence, "NODE_TRIGGER_EXPIRED_BEFORE_CAPTURE")
        }
        state.pendingPageAnomalies[event.sequence] = event
        if (state.pendingPageAnomalies.size > RunLogBudgetPolicy.MAX_INCIDENT_CAPTURES) {
            val discard = state.pendingPageAnomalies.values.minWithOrNull(
                compareBy<RunDiagnosticEvent> { !RunIncidentEvidencePolicy.isExactRecoveryCaptureTarget(it) }
                    .thenBy { RunIncidentEvidencePolicy.capturePriority(it) }.thenBy { it.sequence })
            discard?.let {
                state.pendingPageAnomalies.remove(it.sequence)
                if (!state.nodeMissingReasons.containsKey(it.sequence))
                    rememberNodeMissing(state, it.sequence, "NODE_PENDING_PRIORITY_BUDGET")
            }
        }
    }

    private fun flushDuplicateSummary(state: ActiveRun) {
        if (state.pendingDuplicateCount <= 0) return
        val count = state.pendingDuplicateCount
        val summary = RunDiagnosticEvent(
            sequence = state.nextSequence++,
            eventId = UUID.randomUUID().toString(),
            runId = state.runId,
            taskId = state.runId,
            traceId = state.runId,
            timestampEpochMs = state.lastEventAt,
            elapsedRealtimeMs = SystemClock.elapsedRealtime(),
            level = RunLogLevel.INFO,
            category = RunLogCategory.DATA_QUALITY,
            severitySource = RunLogSeveritySource.PRODUCER_DECLARED,
            component = "RunLogProcessor",
            eventType = "event_dedup_summary",
            message = "重复事件已提纯合并；type=${state.pendingDuplicateType}；repeatCount=$count；windowMs=$DEDUP_WINDOW_MS",
            result = "DEDUPLICATED"
        )
        state.pendingDuplicateCount = 0L
        state.pendingDuplicateType = ""
        state.acceptedEvents++
        enqueueEvent(state, summary)
    }

    private fun lane(event: RunDiagnosticEvent): RunEventRollingStore.Lane = when {
        event.eventType == "run_started" || event.eventType == "run_finished" ->
            RunEventRollingStore.Lane.LIFECYCLE
        event.level == RunLogLevel.ERROR || event.level == RunLogLevel.FATAL ->
            RunEventRollingStore.Lane.CRITICAL
        // Exact terminal recovery proofs must not compete with ordinary rotating
        // INFO logs. This changes storage priority only, never severity/counters.
        event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED &&
            event.component == "UnifiedRecovery" && event.eventType in setOf(
                "RECOVERY_TRANSACTION_RESOLVED", "RECOVERY_TRANSACTION_INTERRUPTED") ->
            RunEventRollingStore.Lane.CRITICAL
        // Other existing exact terminal proofs also need the critical reserve.
        event.eventType in setOf("MODEL_REQUEST_FINISHED", "MESSAGE_SEND_COMPLETED",
            "DIAGNOSTIC_OCR_OBSERVED") &&
            RunIncidentEvidencePolicy.transactionKey(event)?.let { key ->
                RunIncidentEvidencePolicy.Lifecycle.isTerminal(RunIncidentEvidencePolicy.outcome(event, key))
            } == true -> RunEventRollingStore.Lane.CRITICAL
        event.level == RunLogLevel.WARN -> RunEventRollingStore.Lane.WARNING
        event.eventType in setOf("OCR_SOURCE_NODE_EVIDENCE", "OCR_SOURCE_SCREENSHOT_EVIDENCE") &&
            event.inputOrigin == "OCR_BATCH_HASH" && event.result == "MISSING" ->
            RunEventRollingStore.Lane.WARNING
        event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED &&
            event.component == "UnifiedRecovery" && event.eventType == "RECOVERY_TRANSACTION_PROGRESS" ->
            RunEventRollingStore.Lane.WARNING
        else -> RunEventRollingStore.Lane.NORMAL
    }

    /** One bounded FIFO writer; reserve capacity for more severe events and the seal barrier. */
    private fun hasQueueRoom(lane: RunEventRollingStore.Lane): Boolean =
        RunEventRollingStore.canEnqueue(lane, writer.queue.remainingCapacity())

    private fun enqueueEvent(state: ActiveRun, event: RunDiagnosticEvent) {
        // Snapshot ingress loss when this event enters the FIFO, not when the
        // writer eventually handles it. A dropped row between start and end
        // prevents a candidate from replacing prior evidence.
        val cycleLossEpoch = state.queueDroppedEvents
        val task = Runnable {
            if (appendEventLine(state, event, cycleLossEpoch)) {
                event.errorDetail?.let { appendErrorDetailLine(state, event, it) }
            }
        }
        // All producers use the existing manager lock. Neither budget pressure nor a full
        // queue is allowed to run a file write on the accessibility/business caller.
        try {
            if (!hasQueueRoom(lane(event))) throw RejectedExecutionException("diagnostic queue reserve")
            writer.execute(task)
        } catch (_: RejectedExecutionException) {
            synchronized(this) {
                state.queueDroppedEvents++
                if (RunIncidentEvidencePolicy.triggerLevel(event) != null) state.incidentQueueRejected++
                state.pendingPageAnomalies.remove(event.sequence)
                recordDroppedEvent(state, event)
            }
        }
    }

    private fun recordDroppedEvent(state: ActiveRun, event: RunDiagnosticEvent) {
        state.droppedEvents++
        state.droppedBytes += RunDiagnosticEventJsonCodec.encode(event).toByteArray(Charsets.UTF_8).size + 1L
        event.errorDetail?.let { detail ->
            state.errorDetailDroppedCount++
            state.errorDetailDroppedBytes += RunLogBudgetPolicy.utf8Size(detail)
            val reserved = errorDetailLine(event, detail).toByteArray(Charsets.UTF_8).size + 1L
            state.reservedErrorDetailBytes = (state.reservedErrorDetailBytes - reserved).coerceAtLeast(0L)
        }
    }

    private fun enqueueFinalizer(task: Runnable) {
        // The active run is already detached; no new run can enter while finalization is
        // pending. The reserved slot normally suffices. Only the finish scheduler may wait
        // for queue space, never execute the finalizer concurrently with the writer.
        try {
            writer.execute(task)
        } catch (_: RejectedExecutionException) {
            var interrupted = false
            while (true) {
                try {
                    writer.queue.put(task)
                    break
                } catch (_: InterruptedException) {
                    interrupted = true
                }
            }
            if (interrupted) Thread.currentThread().interrupt()
        }
    }

    private fun persistCountersSnapshot(state: ActiveRun, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - state.lastCounterPersistAtMs < COUNTER_CHECKPOINT_INTERVAL_MS) return
        if (!hasQueueRoom(RunEventRollingStore.Lane.NORMAL)) return
        state.lastCounterPersistAtMs = now
        val snapshot = RunDiagnosticEventJsonCodec.counters(counters(state)).toString()
        try {
            // Never perform counter-file I/O on the accessibility callback/UI thread.
            writer.execute {
                runCatching {
                    writeCounterSnapshot(state.directory, snapshot)
                    // Optional observation, after the existing counter commit.
                    // Never contend for the writer's reserved fault slots.
                    if (activeRun === state && hasQueueRoom(RunEventRollingStore.Lane.NORMAL)) {
                        measureResourceUsage(state, "ACTIVE_CHECKPOINT")
                    }
                }.onFailure {
                    synchronized(this) { state.writeFailures++ }
                }
            }
        } catch (_: RejectedExecutionException) {
            // A deferred optional checkpoint is not a disk write failure.
            // The finalizer writes a fresh snapshot after draining the writer queue.
        }
    }

    /**
     * Storage measurements are logical file lengths, not allocated filesystem blocks.
     * Fixed owner roots exclude conversation databases, reply ledgers, media pools and
     * user-selected SAF destinations. A live cross-owner scan is explicitly non-atomic.
     * Only the existing writer calls this function; no UI/producer I/O or new scheduler.
     */
    private fun measureResourceUsage(state: ActiveRun, phase: String, retention: JSONObject? = null) {
        val nowElapsed = SystemClock.elapsedRealtime()
        val elapsed = (nowElapsed - state.startedElapsedMs).coerceAtLeast(0L)
        val previous = state.lastResourceMeasurementElapsedMs
        // The original acceptance intervals are measurement checkpoints, not storage budgets.
        val interval = TimeUnit.MINUTES.toMillis(5)
        if (retention == null && previous != null && nowElapsed - previous < interval) return
        state.lastResourceMeasurementElapsedMs = nowElapsed
        runCatching {
            val documents = appContext.getExternalFilesDir(android.os.Environment.DIRECTORY_DOCUMENTS)
                ?: appContext.filesDir
            val layouts = appContext.getExternalFilesDir("layouts") ?: File(appContext.filesDir, "layouts")
            val roots = linkedMapOf(
                "DIAGNOSTICS" to rootDirectory,
                "SAMPLES" to File(documents, "FreedomSamples"),
                "OCR_REVIEW" to File(documents, "FreedomOcrReview"),
                "MANUAL_LAYOUTS" to layouts,
                "EXPORT_CACHE" to File(appContext.cacheDir, "FreedomExports")
            )
            val categories = JSONObject()
            val volumes = JSONObject()
            var total = 0L
            var complete = true
            // Optional inventory must yield to the existing fault/finish reserves.
            // Reuse the counter cadence as a cooperative time slice, not a storage quota.
            fun stopReason(): String? = when {
                retention == null && activeRun !== state -> "RUN_DETACHED"
                !hasQueueRoom(RunEventRollingStore.Lane.NORMAL) -> "WRITER_PRESSURE"
                SystemClock.elapsedRealtime() - nowElapsed >= COUNTER_CHECKPOINT_INTERVAL_MS -> "CHECKPOINT_TIME_SLICE"
                else -> null
            }
            roots.forEach { (owner, root) ->
                val usage = measureObservationFiles(root, ::stopReason) { relative ->
                    if (owner == "SAMPLES" && relative.startsWith("runs/") && relative.endsWith(".zip") &&
                        File(root, relative.removeSuffix(".zip")).isDirectory) "TEMPORARY"
                    else observationResourceCategory(owner, relative, state.runId)
                }
                categories.put(owner, usage)
                total = Math.addExact(total, usage.getLong("knownBytes"))
                if (usage.optString("status") !in setOf("MEASURED", "ABSENT")) complete = false
                val anchor = generateSequence(root) { it.parentFile }.firstOrNull { it.isDirectory }
                volumes.put(owner, anchor?.usableSpace?.takeIf { it >= 0L } ?: JSONObject.NULL)
            }
            val display = MonitorStore.displayResourceUsage()
            val buffer = JSONObject()
                .put("recentEvents", state.recentEvents.size)
                .put("recentEventRecordLimit", MAX_RECENT_EVENTS)
                .put("recentSerializedPayloadBytes", state.recentEvents.sumOf {
                    RunLogBudgetPolicy.utf8Size(RunDiagnosticEventJsonCodec.encode(it)).toLong() +
                        (it.errorDetail?.let(RunLogBudgetPolicy::utf8Size)?.toLong() ?: 0L)
                })
                .put("displayRecords", display.first).put("displayUtf8Bytes", display.second)
                .put("displayByteLimit", RunLogBudgetPolicy.MAX_MONITOR_TOTAL_BYTES)
                .put("writerQueuedTasks", writer.queue.size).put("writerTaskLimit", WRITER_QUEUE_CAPACITY)
                .put("writerQueuedPayloadBytes", JSONObject.NULL)
                .put("selectorRecords", com.freedom.core.accessibility.diagnostics.NodeSelectorDiagnosticsBuffer.snapshot().size)
                .put("incidentBuffers", state.incidentStore.resourceBufferUsage())
                .put("sampleIndexHeapBytes", JSONObject.NULL)
                .put("status", "MEASURED_PAYLOADS_AND_COUNTS_NOT_TOTAL_HEAP")
            val sample = JSONObject()
                .put("capturedAtEpochMs", System.currentTimeMillis())
                .put("elapsedMs", elapsed).put("phase", phase)
                .put("knownDiskBytes", total).put("allKnownRootsRead", complete)
                .put("disk", categories).put("usableBytesByRootNotAdditive", volumes)
                .put("memory", buffer)
            val ledger = state.resourceMeasurements
            val checkpoints = ledger.getJSONObject("checkpoints")
            val thresholds = linkedMapOf("5m" to interval, "1h" to TimeUnit.HOURS.toMillis(1),
                "5h" to TimeUnit.HOURS.toMillis(5), "24h" to TimeUnit.HOURS.toMillis(24))
            // A late sample keeps its true elapsed time. It is never an invented
            // measurement at the requested timestamp.
            thresholds.forEach { (name, at) ->
                if (elapsed >= at && !checkpoints.has(name)) checkpoints.put(name, sample)
            }
            ledger.put("schemaVersion", 1).put("runId", state.runId)
                .put("measurementScope", "OWNED_OBSERVATION_ROOTS_LOGICAL_BYTES_NON_ATOMIC")
                .put("globalBudgetStatus", "UNSET_PENDING_REAL_DEVICE_CALIBRATION")
                .put("globalBudgetBytes", JSONObject.NULL)
                .put("latest", sample)
                .put("sampledPeakKnownDiskBytes", maxOf(total, ledger.optLong("sampledPeakKnownDiskBytes", 0L)))
                .put("peakStatus", "CHECKPOINT_MAX_NOT_CONTINUOUS_PEAK")
                .put("existingLimits", JSONObject()
                    .put("diagnosticHistoryBytes", HISTORY_TOTAL_BYTES)
                    .put("diagnosticHistoryRuns", HISTORY_LIMIT)
                    .put("incidentHistoryBytes", RunIncidentHistoryStore.MAX_BYTES)
                    .put("incidentHistoryRuns", RunIncidentHistoryStore.MAX_RUNS)
                    .put("incidentCaptureLimit", RunLogBudgetPolicy.MAX_INCIDENT_CAPTURES)
                    .put("incidentNodeRunBytes", RunIncidentEvidenceStore.MAX_RUN_PAGE_EVIDENCE_BYTES)
                    .put("incidentNodeContextBytes", RunIncidentEvidenceStore.MAX_CONTEXT_PAGE_EVIDENCE_BYTES)
                    .put("incidentNodeSingleBytes", RunIncidentEvidenceStore.MAX_PAGE_EVIDENCE_BYTES)
                    .put("eventBytes", RunLogBudgetPolicy.MAX_RUN_EVENT_BYTES + RunLogBudgetPolicy.MAX_CRITICAL_EVENT_EXTRA_BYTES)
                    .put("aiContextBytes", AI_CONTEXT_RUN_LIMIT)
                    .put("ocrTestBytes", MAX_OCR_TEST_TOTAL_BYTES)
                    .put("sampleRuntimeLogBytes", RunLogBudgetPolicy.MAX_SAMPLE_RUNTIME_LOG_BYTES)
                    .put("sampleTimelineBytes", RunLogBudgetPolicy.MAX_SAMPLE_EVENT_TIMELINE_BYTES)
                    .put("sampleImagesAndArchivesBytes", JSONObject.NULL)
                    .put("exportTemporaryGlobalBytes", JSONObject.NULL))
            retention?.let { ledger.put("retention", it) }
            val destination = File(state.directory, "resource_usage.json")
            val temporary = File(state.directory, "resource_usage.json.tmp")
            try {
                temporary.writeText(ledger.toString(), Charsets.UTF_8)
                Files.move(temporary.toPath(), destination.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally {
                temporary.delete()
            }
        }.onFailure {
            // Keep the previous valid checkpoint. Failure is diagnostic-only.
            synchronized(this) { state.writeFailures++ }
        }
    }

    private fun writeCounterSnapshot(directory: File, snapshot: String) {
        val temporary = File(directory, "diagnostic_counters.json.tmp")
        try {
            temporary.writeText(snapshot, Charsets.UTF_8)
            java.nio.file.Files.move(temporary.toPath(), File(directory, "diagnostic_counters.json").toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }

    private fun appendEventLine(state: ActiveRun, event: RunDiagnosticEvent,
                                cycleLossEpoch: Long = state.queueDroppedEvents): Boolean {
        val bounded = boundEventFields(event)
        val incidentStatsBefore = state.incidentStore.stats
        val cycleRootBefore = state.rollingStore.currentCycleStartId()
        // Freeze before rolling storage can evict anything. Even a main-lane budget
        // rejection does not prevent independent incident evidence capture.
        val incidentObservation = runCatching {
            state.incidentStore.observe(bounded, state.recentEvents) {
                state.rollingStore.cycleBefore(bounded)
            }
        }
            .onFailure { synchronized(this) { state.incidentUnexpectedFailures++ } }
        // One clock-driven diagnostic expiry per run. The existing scheduler
        // posts back to the existing FIFO evidence writer; no business timer or
        // UI action is introduced, even if no further events arrive.
        scheduleIncidentExpiry(state)
        addRecent(state, bounded)
        val line = RunDiagnosticEventJsonCodec.encode(bounded)
        val bytes = line.toByteArray(Charsets.UTF_8).size.toLong() + 1L
        val incidentStatsAfter = state.incidentStore.stats
        // Only a successful exact incident write is authority to omit a repeated
        // detailed main-lane record. Keep the candidate invalidation, the recent
        // buffer, counters and original queue priority unchanged.
        if (incidentObservation.isSuccess &&
            incidentStatsAfter.aggregatedDetail > incidentStatsBefore.aggregatedDetail &&
            incidentStatsAfter.writeFailures == incidentStatsBefore.writeFailures) {
            state.rollingStore.discardCandidateForAggregatedFault()
            synchronized(this) {
                state.deduplicatedEvents++
                state.incidentAggregatedDetailEvents++
                event.errorDetail?.let { detail ->
                    val reserved = errorDetailLine(event, detail).toByteArray(Charsets.UTF_8).size + 1L
                    state.reservedErrorDetailBytes = (state.reservedErrorDetailBytes - reserved).coerceAtLeast(0L)
                }
                if (activeRun === state) persistCountersSnapshot(state)
            }
            return false
        }
        val faultContext = incidentObservation.isFailure || RunIncidentEvidencePolicy.triggerLevel(event) != null ||
            state.incidentStore.hasIncidentForCycle(cycleRootBefore) ||
            incidentStatsAfter.writeFailures > incidentStatsBefore.writeFailures ||
            event.evidenceMissingReason != null || event.evidenceTruncated == true ||
            event.component == "UnifiedRecovery"
        val outcome = state.rollingStore.append(lane(event), line, bounded, cycleLossEpoch, faultContext)
        runCatching {
            state.incidentStore.observeContinuation(bounded, cycleLossEpoch, outcome) {
                state.rollingStore.publishedCycle(bounded)
            }
        }.onFailure { synchronized(this) { state.incidentUnexpectedFailures++ } }
        synchronized(this) {
            state.normalEvictedEvents += outcome.evictedRecords
            state.normalEvictedBytes += outcome.evictedBytes
            when (outcome.publishedMainTask) {
                "AI_REPLY" -> state.aiReplyBoundaryCyclesPublished++
                "ACCOUNT_BROWSE" -> state.browseBoundaryCyclesPublished++
                "NEARBY_BROWSE" -> state.nearbyBoundaryCyclesPublished++
            }
            state.cycleBoundaryReplacedEvents += outcome.replacedCycleRecords - outcome.replacedOrdinaryRecords
            state.cycleBoundaryReplacedBytes += outcome.replacedCycleBytes - outcome.replacedOrdinaryBytes
            state.cycleProcessPublishedEvents += outcome.publishedOrdinaryRecords
            state.cycleProcessPublishedBytes += outcome.publishedOrdinaryBytes
            state.cycleProcessReplacedEvents += outcome.replacedOrdinaryRecords
            state.cycleProcessReplacedBytes += outcome.replacedOrdinaryBytes
            outcome.publishedStatistics?.let { statistics ->
                state.privateConfirmedSendObservations += statistics.privateConfirmedSendObservations
                state.greetingsConfirmedSendObservations += statistics.greetingsConfirmedSendObservations
                state.privateCompletedSendObservations += statistics.privateCompletedSendObservations
                state.greetingsCompletedSendObservations += statistics.greetingsCompletedSendObservations
                state.publishedHandoffCycles += statistics.publishedHandoffCycles
                state.publishedImageVerifiedCycles += statistics.publishedImageVerifiedCycles
                state.publishedAiCycleElapsedMs += statistics.publishedAiCycleElapsedMs
                state.publishedBrowseCycleElapsedMs += statistics.publishedBrowseCycleElapsedMs
            }
            if (outcome.cyclePublishFailed) {
                state.cycleBoundaryPublishFailures++
                state.writeFailures++
            }
            state.writtenEventBytes = (state.writtenEventBytes - outcome.evictedBytes).coerceAtLeast(0L)
            when (outcome.status) {
                RunEventRollingStore.Status.WRITTEN -> {
                    state.writtenEvents++
                    state.writtenEventBytes += bytes
                }
                RunEventRollingStore.Status.BUDGET_REJECTED -> {
                    state.budgetDroppedEvents++
                    recordDroppedEvent(state, event)
                }
                RunEventRollingStore.Status.WRITE_FAILED -> {
                    state.writeFailures++
                    recordDroppedEvent(state, event)
                }
            }
            if (outcome.publishedMainTask != null || outcome.cyclePublishFailed ||
                outcome.evictedRecords > 0L || outcome.status != RunEventRollingStore.Status.WRITTEN ||
                incidentStatsBefore != state.incidentStore.stats
            ) {
                // Called by the writer. The optional snapshot remains asynchronous and
                // is suppressed after detachment so it cannot follow the seal barrier.
                if (activeRun === state) persistCountersSnapshot(state,
                    force = outcome.publishedMainTask != null || outcome.cyclePublishFailed)
            }
        }
        if (outcome.nearbyPressureEvictedBytes > 0L) {
            recordInputForRun(state.runId, RunDiagnosticInput(
                "NORMAL_CYCLE_BUDGET_PRESSURE", RunLogLevel.INFO, RunLogCategory.LIFECYCLE,
                "RunDiagnosticsManager", "附近最近完整闭环因原任务容量保护被淘汰",
                taskId = "NEARBY_BROWSE", result = "NEARBY_SLOT_EVICTED", reason = "ORIGINAL_TASK_CANDIDATE_CAPACITY",
                inputOriginEvidence = "bytes=${outcome.nearbyPressureEvictedBytes};records=${outcome.nearbyPressureEvictedRecords}"
            ))
        }
        return outcome.status == RunEventRollingStore.Status.WRITTEN
    }

    private fun finishIncidentEvidence(state: ActiveRun) {
        runCatching {
            state.incidentStore.finish()
            state.incidentStore.writeNodeEvidenceStatuses(synchronized(this) {
                // The owner has detached and the FIFO has drained. Classify the
                // remaining pending requests without authorizing another read.
                val reasons = state.nodeMissingReasons.toMutableMap()
                val now = SystemClock.elapsedRealtime()
                state.pendingPageAnomalies.forEach { (sequence, event) ->
                    reasons.putIfAbsent(sequence, if (matchesRecentPageTrigger(event, null, now))
                        "NODE_PENDING_AT_SEAL" else "NODE_TRIGGER_EXPIRED_BEFORE_CAPTURE")
                }
                state.pendingPageAnomalies.clear()
                reasons
            })
            writeIncidentIndex(state.directory)
        }.onFailure { synchronized(this) { state.incidentUnexpectedFailures++ } }
    }

    private fun writeIncidentIndex(directory: File) {
        val incidents = RunIncidentEvidenceStore.directories(directory)
        if (incidents.isEmpty()) return
        val entries = JSONArray()
        for (incident in incidents) {
            val capture = runCatching { JSONObject(File(incident, "capture.json").readText()) }.getOrNull()
            val end = runCatching { JSONObject(File(incident, "capture_end.json").readText()) }.getOrNull()
            val transaction = runCatching { JSONObject(File(incident, "transaction.json").readText()) }.getOrNull()
            entries.put(JSONObject()
                .put("id", incident.name)
                .put("path", "incidents/${incident.name}")
                .put("capture", capture ?: JSONObject.NULL)
                .put("end", end ?: JSONObject.NULL)
                .put("transaction", transaction ?: JSONObject.NULL)
                .put("businessRecoveryOutcome", transaction?.optString("state") ?: "NOT_EVALUATED")
                .put("captureStatus", if (capture == null || !File(incident, "timeline.jsonl").isFile)
                    "INCOMPLETE_START" else end?.optString("captureStatus") ?: "INCOMPLETE")
            )
        }
        val file = File(directory, "incidents/index.json")
        val temporary = File(directory, "incidents/index.json.tmp")
        try {
            temporary.writeText(JSONObject().put("schemaVersion", 2)
                .put("entries", entries).toString(), Charsets.UTF_8)
            java.nio.file.Files.move(temporary.toPath(), file.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }

    private fun scheduleIncidentExpiry(state: ActiveRun) {
        val delay = state.incidentStore.nextExpiryDelayMillis(SystemClock.elapsedRealtime()) ?: return
        synchronized(this) {
            if (activeRun !== state || state.finishRequested || state.incidentExpiryFuture != null) return
            state.incidentExpiryFuture = finishScheduler.schedule({
                // Queue admission and detachment share the same manager lock.
                // Optional maintenance cannot consume the reserved seal slot or
                // enqueue a new operation behind this run's finalizer.
                synchronized(this) {
                    state.incidentExpiryFuture = null
                    if (activeRun !== state || state.finishRequested) return@schedule
                    try {
                        if (!hasQueueRoom(RunEventRollingStore.Lane.WARNING))
                            throw RejectedExecutionException("incident expiry queue reserve")
                        writer.execute {
                            if (synchronized(this) { activeRun === state && !state.finishRequested }) {
                                state.incidentStore.expireAt(SystemClock.elapsedRealtime())
                                scheduleIncidentExpiry(state)
                            }
                        }
                    } catch (_: RejectedExecutionException) {
                        state.incidentQueueRejected++
                        // A queued event will reschedule expiry after draining.
                    }
                }
            }, delay, TimeUnit.MILLISECONDS)
        }
    }

    private fun sealEvents(directory: File): RunEventRollingStore.Companion.SealUsage =
        RunEventRollingStore.seal(directory) { line ->
            runCatching { JSONObject(line).getLong("sequence") }.getOrDefault(Long.MAX_VALUE)
        }

    private fun errorDetailLine(event: RunDiagnosticEvent, detail: String): String =
        RunDiagnosticEventJsonCodec.errorDetailLine(event, detail)

    private fun appendErrorDetailLine(state: ActiveRun, event: RunDiagnosticEvent, detail: String) {
        val line = errorDetailLine(event, detail) + "\n"
        runCatching {
            File(state.directory, "errors.jsonl").appendText(line, Charsets.UTF_8)
            synchronized(this) { state.writtenErrorDetailBytes += line.toByteArray(Charsets.UTF_8).size.toLong() }
        }.onFailure {
            synchronized(this) {
                state.writeFailures++
                state.errorDetailDroppedCount++
                state.errorDetailDroppedBytes += RunLogBudgetPolicy.utf8Size(detail).toLong()
            }
        }
    }

    private fun writeReport(directory: File, report: RunDiagnosticReport) {
        val boundedJson = RunDiagnosticReportFormatter.toBoundedJson(report)
        File(directory, "diagnostic_report.json").writeText(boundedJson, Charsets.UTF_8)
        val text = RunDiagnosticReportFormatter.toText(report)
        File(directory, "diagnostic_report.txt").writeText(
            RunLogBudgetPolicy.truncateUtf8(text, RunLogBudgetPolicy.MAX_DIAGNOSTIC_REPORT_BYTES),
            Charsets.UTF_8
        )
        val summary = RunDiagnosticReportFormatter.toSummaryText(report)
        File(directory, "diagnostic_summary.txt").writeText(
            RunLogBudgetPolicy.truncateUtf8(summary, RunLogBudgetPolicy.MAX_DIAGNOSTIC_SUMMARY_BYTES),
            Charsets.UTF_8
        )
    }

    /** File-level integrity manifest; it does not claim that every source event was captured. */
    private fun writeDiagnosticManifest(directory: File, runId: String) {
        val names = listOf(
            "events.jsonl",
            "errors.jsonl",
            "ai_context_diagnostics.jsonl",
            "ai_context_diagnostics_summary.json",
            "diagnostic_counters.json",
            "resource_usage.json",
            "diagnostic_report.json",
            "diagnostic_report.txt",
            "diagnostic_summary.txt",
            "incidents/index.json",
            "ai_evidence/README_AI.md",
            "ai_evidence/manifest.json",
            "ai_evidence/environment.json",
            "ai_evidence/configuration.json",
            "ai_evidence/run_summary.json",
            "ai_evidence/incident_index.jsonl",
            "ai_evidence/timeline.jsonl",
            "ai_evidence/resource_metrics.jsonl",
            RunIncidentHistoryStore.RETENTION_MARKER
        )
        val files = JSONArray()
        (names.map { File(directory, it) } + RunEventRollingStore.sources(directory) +
            RunIncidentEvidenceStore.files(directory))
            .filter(File::isFile).distinctBy { it.absolutePath }.forEach { file ->
            files.put(JSONObject()
                .put("path", file.relativeTo(directory).invariantSeparatorsPath)
                .put("sizeBytes", file.length())
                .put("sha256", sha256(file)))
        }
        val manifest = JSONObject()
                .put("schemaVersion", 1)
                .put("runId", runId)
                .put("generatedAtEpochMs", System.currentTimeMillis())
                .put("integrityScope", "listed_files_only_not_event_capture_completeness")
                .put("byteBudgets", JSONObject()
                    .put("eventLogMaxBytes", RunLogBudgetPolicy.MAX_RUN_EVENT_BYTES + RunLogBudgetPolicy.MAX_CRITICAL_EVENT_EXTRA_BYTES)
                    .put("normalRollingMaxBytes", RunLogBudgetPolicy.MAX_NORMAL_EVENT_BYTES)
                    .put("normalSegmentMaxBytes", RunLogBudgetPolicy.NORMAL_EVENT_SEGMENT_BYTES)
                    .put("warningMaxBytes", RunLogBudgetPolicy.MAX_WARNING_EVENT_BYTES)
                    .put("criticalMaxBytes", RunLogBudgetPolicy.MAX_CRITICAL_EVENT_EXTRA_BYTES)
                    .put("lifecycleMaxBytes", RunLogBudgetPolicy.MAX_LIFECYCLE_EVENT_BYTES)
                    .put("incidentMaxCaptures", RunLogBudgetPolicy.MAX_INCIDENT_CAPTURES)
                    .put("incidentTriggerMaxBytes", RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES)
                    .put("incidentBeforeMaxBytes", RunLogBudgetPolicy.MAX_INCIDENT_BEFORE_BYTES)
                    .put("incidentAfterMaxBytes", RunLogBudgetPolicy.MAX_INCIDENT_AFTER_BYTES)
                    .put("eventRecordMaxBytes", RunLogBudgetPolicy.MAX_RUN_EVENT_RECORD_BYTES)
                    .put("errorDetailMaxBytesPerEntry", RunLogBudgetPolicy.MAX_ERROR_DETAIL_BYTES)
                    .put("errorDetailMaxBytesTotal", RunLogBudgetPolicy.MAX_ERROR_DETAILS_TOTAL_BYTES)
                    .put("diagnosticReportMaxBytes", RunLogBudgetPolicy.MAX_DIAGNOSTIC_REPORT_BYTES)
                    .put("diagnosticSummaryMaxBytes", RunLogBudgetPolicy.MAX_DIAGNOSTIC_SUMMARY_BYTES))
                .put("files", files)
                .toString(2)
        val temporary = File(directory, "diagnostic_manifest.json.tmp")
        try {
            temporary.writeText(manifest, Charsets.UTF_8)
            Files.move(temporary.toPath(), File(directory, "diagnostic_manifest.json").toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    private fun counters(state: ActiveRun) = RunDiagnosticCounters(
        acceptedEvents = state.acceptedEvents,
        writtenEvents = state.writtenEvents,
        errorEvents = state.errorEvents,
        warningEvents = state.warningEvents,
        deduplicatedEvents = state.deduplicatedEvents,
        droppedEvents = state.droppedEvents,
        droppedBytes = state.droppedBytes,
        truncatedRecords = state.truncatedRecords,
        truncatedBytes = state.truncatedBytes,
        writeFailures = state.writeFailures,
        eventBytes = state.writtenEventBytes,
        errorDetailBytes = state.writtenErrorDetailBytes,
        errorDetailDroppedCount = state.errorDetailDroppedCount,
        errorDetailDroppedBytes = state.errorDetailDroppedBytes,
        normalEvictedEvents = state.normalEvictedEvents,
        normalEvictedBytes = state.normalEvictedBytes,
        aiReplyBoundaryCyclesPublished = state.aiReplyBoundaryCyclesPublished,
        browseBoundaryCyclesPublished = state.browseBoundaryCyclesPublished,
        nearbyBoundaryCyclesPublished = state.nearbyBoundaryCyclesPublished,
        cycleBoundaryReplacedEvents = state.cycleBoundaryReplacedEvents,
        cycleBoundaryReplacedBytes = state.cycleBoundaryReplacedBytes,
        cycleBoundaryPublishFailures = state.cycleBoundaryPublishFailures,
        cycleProcessPublishedEvents = state.cycleProcessPublishedEvents,
        cycleProcessPublishedBytes = state.cycleProcessPublishedBytes,
        cycleProcessReplacedEvents = state.cycleProcessReplacedEvents,
        cycleProcessReplacedBytes = state.cycleProcessReplacedBytes,
        privateConfirmedSendObservations = state.privateConfirmedSendObservations,
        greetingsConfirmedSendObservations = state.greetingsConfirmedSendObservations,
        privateCompletedSendObservations = state.privateCompletedSendObservations,
        greetingsCompletedSendObservations = state.greetingsCompletedSendObservations,
        publishedHandoffCycles = state.publishedHandoffCycles,
        publishedImageVerifiedCycles = state.publishedImageVerifiedCycles,
        publishedAiCycleElapsedMs = state.publishedAiCycleElapsedMs,
        publishedBrowseCycleElapsedMs = state.publishedBrowseCycleElapsedMs,
        retainedEvents = (state.writtenEvents - state.normalEvictedEvents).coerceAtLeast(0L),
        queueDroppedEvents = state.queueDroppedEvents,
        budgetDroppedEvents = state.budgetDroppedEvents,
        incidentCaptured = state.incidentStore.stats.captured,
        incidentRejected = state.incidentStore.stats.rejected + state.incidentQueueRejected,
        incidentWriteFailures = state.incidentStore.stats.writeFailures + state.incidentUnexpectedFailures,
        incidentPostLimited = state.incidentStore.stats.postLimited,
        incidentMerged = state.incidentStore.stats.merged,
        incidentAggregatedDetailEvents = state.incidentAggregatedDetailEvents,
        incidentResolved = state.incidentStore.stats.resolved,
        incidentUnresolved = state.incidentStore.stats.unresolved,
        incidentInterrupted = state.incidentStore.stats.interrupted
    )

    private fun countersFromEvents(directory: File, events: List<RunDiagnosticEvent>): RunDiagnosticCounters {
        val markerCounts = runCatching { JSONObject(File(directory, "diagnostic_counters.json").readText()) }.getOrNull()
        return RunDiagnosticCounters(
            acceptedEvents = maxOf(events.size.toLong(), markerCounts?.optLong("acceptedEvents") ?: 0L),
            writtenEvents = maxOf(events.size.toLong() + (markerCounts?.optLong("normalEvictedEvents") ?: 0L),
                markerCounts?.optLong("writtenEvents") ?: 0L),
            errorEvents = events.count(RunDiagnosticAnalyzer::isRuntimeFailureEvent).toLong(),
            warningEvents = events.count {
                it.level == RunLogLevel.WARN && !RunDiagnosticAnalyzer.isPreviousRunRecoveryEvent(it)
            }.toLong(),
            deduplicatedEvents = markerCounts?.optLong("deduplicatedEvents") ?: events.filter { it.eventType == "event_dedup_summary" }.sumOf { event ->
                Regex("repeatCount=(\\d+)").find(event.message)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
            },
            droppedEvents = markerCounts?.optLong("droppedEvents") ?: 0L,
            droppedBytes = markerCounts?.optLong("droppedBytes") ?: 0L,
            truncatedRecords = markerCounts?.optLong("truncatedRecords") ?: 0L,
            truncatedBytes = markerCounts?.optLong("truncatedBytes") ?: 0L,
            writeFailures = markerCounts?.optLong("writeFailures") ?: 0L,
            eventBytes = RunEventRollingStore.sources(directory).sumOf(File::length),
            errorDetailBytes = File(directory, "errors.jsonl").length(),
            errorDetailDroppedCount = markerCounts?.optLong("errorDetailDroppedCount") ?: 0L,
            errorDetailDroppedBytes = markerCounts?.optLong("errorDetailDroppedBytes") ?: 0L,
            normalEvictedEvents = markerCounts?.optLong("normalEvictedEvents") ?: 0L,
            normalEvictedBytes = markerCounts?.optLong("normalEvictedBytes") ?: 0L,
            aiReplyBoundaryCyclesPublished = (markerCounts?.opt("aiReplyBoundaryCyclesPublished") as? Number)?.toLong(),
            browseBoundaryCyclesPublished = (markerCounts?.opt("browseBoundaryCyclesPublished") as? Number)?.toLong(),
            nearbyBoundaryCyclesPublished = (markerCounts?.opt("nearbyBoundaryCyclesPublished") as? Number)?.toLong(),
            cycleBoundaryReplacedEvents = (markerCounts?.opt("cycleBoundaryReplacedEvents") as? Number)?.toLong(),
            cycleBoundaryReplacedBytes = (markerCounts?.opt("cycleBoundaryReplacedBytes") as? Number)?.toLong(),
            cycleBoundaryPublishFailures = (markerCounts?.opt("cycleBoundaryPublishFailures") as? Number)?.toLong(),
            cycleProcessPublishedEvents = (markerCounts?.opt("cycleProcessPublishedEvents") as? Number)?.toLong(),
            cycleProcessPublishedBytes = (markerCounts?.opt("cycleProcessPublishedBytes") as? Number)?.toLong(),
            cycleProcessReplacedEvents = (markerCounts?.opt("cycleProcessReplacedEvents") as? Number)?.toLong(),
            cycleProcessReplacedBytes = (markerCounts?.opt("cycleProcessReplacedBytes") as? Number)?.toLong(),
            privateConfirmedSendObservations = (markerCounts?.opt("privateConfirmedSendObservations") as? Number)?.toLong(),
            greetingsConfirmedSendObservations = (markerCounts?.opt("greetingsConfirmedSendObservations") as? Number)?.toLong(),
            privateCompletedSendObservations = (markerCounts?.opt("privateCompletedSendObservations") as? Number)?.toLong(),
            greetingsCompletedSendObservations = (markerCounts?.opt("greetingsCompletedSendObservations") as? Number)?.toLong(),
            publishedHandoffCycles = (markerCounts?.opt("publishedHandoffCycles") as? Number)?.toLong(),
            publishedImageVerifiedCycles = (markerCounts?.opt("publishedImageVerifiedCycles") as? Number)?.toLong(),
            publishedAiCycleElapsedMs = (markerCounts?.opt("publishedAiCycleElapsedMs") as? Number)?.toLong(),
            publishedBrowseCycleElapsedMs = (markerCounts?.opt("publishedBrowseCycleElapsedMs") as? Number)?.toLong(),
            incidentAggregatedDetailEvents = (markerCounts?.opt("incidentAggregatedDetailEvents") as? Number)?.toLong(),
            retainedEvents = events.size.toLong(),
            queueDroppedEvents = markerCounts?.optLong("queueDroppedEvents") ?: 0L,
            budgetDroppedEvents = markerCounts?.optLong("budgetDroppedEvents") ?: 0L,
            incidentCaptured = RunIncidentEvidenceStore.directories(directory).count {
                File(it, "capture.json").isFile && File(it, "timeline.jsonl").isFile
            }.toLong(),
            incidentRejected = markerCounts?.optLong("incidentRejected") ?: 0L,
            incidentWriteFailures = maxOf(markerCounts?.optLong("incidentWriteFailures") ?: 0L,
                RunIncidentEvidenceStore.directories(directory).count {
                    !File(it, "capture.json").isFile || !File(it, "timeline.jsonl").isFile
                }.toLong()),
            incidentPostLimited = maxOf(markerCounts?.optLong("incidentPostLimited") ?: 0L,
                RunIncidentEvidenceStore.directories(directory).count {
                    val status = runCatching { JSONObject(File(it, "capture_end.json").readText()).optString("captureStatus") }.getOrNull()
                    status == "POST_WINDOW_LIMIT" || status == "POST_BYTE_LIMIT"
                }.toLong()),
            incidentMerged = RunIncidentEvidenceStore.directories(directory).sumOf {
                RunIncidentEvidenceStore.mergedOccurrences(it)
            },
            incidentResolved = RunIncidentEvidenceStore.directories(directory).count {
                RunIncidentEvidenceStore.transactionState(it) == RunIncidentEvidencePolicy.Outcome.RESOLVED
            }.toLong(),
            incidentInterrupted = RunIncidentEvidenceStore.directories(directory).count {
                RunIncidentEvidenceStore.transactionState(it) == RunIncidentEvidencePolicy.Outcome.INTERRUPTED
            }.toLong(),
            incidentUnresolved = RunIncidentEvidenceStore.directories(directory).count {
                RunIncidentEvidenceStore.transactionState(it) !in setOf(
                    RunIncidentEvidencePolicy.Outcome.RESOLVED, RunIncidentEvidencePolicy.Outcome.INTERRUPTED)
            }.toLong()
        )
    }

    private fun readEvents(directory: File): List<RunDiagnosticEvent> {
        val result = ArrayList<RunDiagnosticEvent>()
        RunEventRollingStore.sources(directory).forEach { file ->
            runCatching {
                file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.forEach { line ->
                        if (line.isNotBlank()) {
                            runCatching { RunDiagnosticEventJsonCodec.decode(JSONObject(line)) }.getOrNull()?.let(result::add)
                        }
                    }
                }
            }
        }
        return result
    }

    private fun boundEventFields(event: RunDiagnosticEvent): RunDiagnosticEvent =
        RunDiagnosticEventJsonCodec.boundEventFields(event)

    /** Bounded OS exit-history lookup, not a guess based on the last page or action.
     * Never read the platform trace stream or arbitrary description into the export. */
    private fun previousProcessExitEvidence(marker: JSONObject, startedAt: Long, recoveredAt: Long): String {
        if (Build.VERSION.SDK_INT < 30) return "exitEvidence=UNAVAILABLE_API_LEVEL"
        val pid = marker.optInt("processPid", -1)
        val processName = marker.optString("processName")
        if (pid <= 0 || processName.isBlank()) return "exitEvidence=LEGACY_MARKER_NO_PROCESS_ID"
        return runCatching {
            val manager = appContext.getSystemService(ActivityManager::class.java)
                ?: return "exitEvidence=ACTIVITY_MANAGER_UNAVAILABLE"
            val records = manager.getHistoricalProcessExitReasons(appContext.packageName, pid, 4).filter {
                matchesPreviousRunExit(pid, processName, startedAt, recoveredAt,
                    it.pid, it.processName, it.timestamp)
            }
            val exit = records.singleOrNull()
                ?: return if (records.isEmpty()) "exitEvidence=NO_MATCHING_SYSTEM_RECORD" else "exitEvidence=AMBIGUOUS_SYSTEM_RECORD"
            "exitEvidence=SYSTEM_RECORD;reasonCode=${exit.reason};status=${exit.status};" +
                "exitTimestampEpochMs=${exit.timestamp};importance=${exit.importance};pssKb=${exit.pss};rssKb=${exit.rss}"
        }.getOrElse { "exitEvidence=QUERY_FAILED;type=${it.javaClass.simpleName}" }
    }

    private fun appendRecoveryEvent(directory: File, runId: String, finishedAt: Long, exitEvidence: String) {
        val event = RunDiagnosticEvent(
            sequence = (readEvents(directory).maxOfOrNull { it.sequence } ?: -1L) + 1L,
            eventId = UUID.randomUUID().toString(),
            runId = runId,
            taskId = runId,
            traceId = runId,
            timestampEpochMs = finishedAt,
            elapsedRealtimeMs = SystemClock.elapsedRealtime(),
            level = RunLogLevel.WARN,
            category = RunLogCategory.LIFECYCLE,
            component = "ProcessRecovery",
            eventType = "previous_run_recovered_uncleanly",
            message = "本次启动识别并恢复上一次未正常收尾的运行记录；上一进程终止前尚在异步队列中的少量记录可能未落盘；$exitEvidence",
            result = "ABORTED_UNCLEANLY"
        )
        File(directory, "events.jsonl").appendText(RunDiagnosticEventJsonCodec.encode(event) + "\n", Charsets.UTF_8)
    }

    private fun appendCompletionSummary(report: RunDiagnosticReport) {
        // Add a compact summary to the existing monitor history without re-entering an active run.
        val highSeverity = report.issues.count { it.level == RunLogLevel.ERROR || it.level == RunLogLevel.FATAL }
        MonitorStore.addLog(
            appContext,
            "任务自诊断完成：runId=${report.runId}；result=${report.result}；" +
                "issues=${report.issues.size}；highSeverity=$highSeverity；" +
                "recurringPatterns=${report.historicalPatterns.size}；" +
                "deduplicated=${report.counters.deduplicatedEvents}；" +
                "dropped=${report.counters.droppedEvents}；report=diagnostic_report.txt"
        )
    }

    private fun writeMarker(json: JSONObject): Boolean {
        val temporary = File(rootDirectory, "$MARKER_FILE.tmp")
        return try {
            check(rootDirectory.isDirectory || rootDirectory.mkdirs()) { "运行诊断根目录不可用" }
            temporary.writeText(json.toString(), Charsets.UTF_8)
            Files.move(temporary.toPath(), markerFile.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
            true
        } catch (error: Exception) {
            Log.e("RunDiagnosticsManager", "运行诊断标记原子写入失败；保留既有标记", error)
            false
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun pruneHistory(protectedRunId: String): JSONObject = synchronized(historyLock) {
        val protected = setOfNotNull(protectedRunId, activeRun?.runId, finalizingRun?.runId)
        // Normal-only runs first. Do not sacrifice fault evidence while an
        // older ordinary history can satisfy the existing owner budget.
        val directories = runsDirectory.listFiles().orEmpty().filter { it.isDirectory }
            .sortedWith(compareBy<File> { RunIncidentHistoryStore.retentionPriority(it) }
                .thenBy { File(it, "diagnostic_report.json").lastModified().takeIf { time -> time > 0L } ?: it.lastModified() }
                .thenBy { it.name })
        var remaining = directories.size
        var totalBytes = directories.sumOf { dir -> dir.walkTopDown().filter(File::isFile).sumOf(File::length) }
        var removed = 0L
        var removedBytes = 0L
        var faultCopiesProtected = 0L
        var blocked = 0L
        var failed = 0L
        for (directory in directories) {
            if (remaining <= HISTORY_LIMIT && totalBytes <= HISTORY_TOTAL_BYTES) break
            if (directory.name in protected ||
                !File(directory, "diagnostic_report.json").isFile ||
                !File(directory, "diagnostic_manifest.json").isFile ||
                File(directory, "events.jsonl.sealing").exists()) {
                blocked++
                continue
            }
            val size = directory.walkTopDown().filter(File::isFile).sumOf(File::length)
            val priority = RunIncidentHistoryStore.retentionPriority(directory)
            // The independent incident copy must be published and verified before
            // removing the primary source. No user/business database is eligible.
            if (!incidentHistory.preserve(directory) { archived -> writeDiagnosticManifest(archived, directory.name) }) {
                failed++
                continue
            }
            if (directory.deleteRecursively()) {
                remaining--
                totalBytes = (totalBytes - size).coerceAtLeast(0L)
                removed++
                removedBytes += size
                if (priority > 0) faultCopiesProtected++
            } else {
                failed++
                // A partial deletion must not claim the entire directory's bytes.
                val after = directory.walkTopDown().filter(File::isFile).sumOf(File::length)
                totalBytes = (totalBytes - (size - after).coerceAtLeast(0L)).coerceAtLeast(0L)
            }
        }
        val independent = JSONObject()
        val removedIncidentRuns = incidentHistory.prune(protected) { result ->
            independent.put("resolvedRuns", result.resolvedRuns)
                .put("unresolvedOrUnknownRuns", result.unresolvedRuns)
                .put("removedBytes", result.removedBytes)
                .put("failedRuns", result.failedRuns)
                .put("protectedSkippedRuns", result.protectedSkippedRuns)
                .put("remainingBytes", result.remainingBytes)
                .put("remainingRuns", result.remainingRuns)
                .put("overExistingBudget", result.overBudget)
                .put("reason", "INDEPENDENT_HISTORY_EXISTING_LIMIT")
        }
        if (removedIncidentRuns > 0) {
            android.util.Log.i("RunDiagnostics", "INCIDENT_HISTORY_RETENTION_EVICTED runs=$removedIncidentRuns")
        }
        JSONObject().put("status", if (failed > 0L || independent.optLong("failedRuns", 0L) > 0L)
                "PARTIAL_OR_FAILED" else if (remaining > HISTORY_LIMIT || totalBytes > HISTORY_TOTAL_BYTES ||
                independent.optBoolean("overExistingBudget")) "PROTECTED_OR_UNSEALED_OVER_LIMIT" else "WITHIN_EXISTING_LIMITS")
            .put("reason", "DIAGNOSTIC_HISTORY_EXISTING_LIMIT")
            .put("removedPrimaryRuns", removed).put("removedPrimaryBytes", removedBytes)
            .put("verifiedFaultCopiesBeforePrimaryRemoval", faultCopiesProtected)
            .put("protectedOrUnsealedSkippedRuns", blocked).put("failedPrimaryRuns", failed)
            .put("remainingPrimaryRuns", remaining).put("remainingPrimaryBytes", totalBytes)
            .put("independentIncidentHistory", independent)
    }

    private fun addRecent(state: ActiveRun, event: RunDiagnosticEvent) {
        state.recentEvents.addLast(event)
        while (state.recentEvents.size > MAX_RECENT_EVENTS) state.recentEvents.removeFirst()
    }
}


/** File-length accounting shared by the existing diagnostic owner and its tests.
 * Do not follow symlinks or return path names; every regular file is charged once.
 * A failed walk is explicitly partial, not zero usage. */
internal fun measureObservationFiles(root: File, stopReason: () -> String? = { null },
                                     category: (String) -> String): JSONObject {
    val bytes = linkedMapOf<String, Long>()
    val counts = linkedMapOf<String, Long>()
    var complete = true
    var stopped: String? = null
    fun shouldStop(): Boolean {
        if (stopped == null) stopped = stopReason()
        if (stopped != null) complete = false
        return stopped != null
    }
    val path = root.toPath()
    val absent = !shouldStop() && Files.notExists(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)
    if (!absent && !shouldStop()) {
        runCatching {
            Files.walkFileTree(path, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult =
                    if (shouldStop()) FileVisitResult.TERMINATE else FileVisitResult.CONTINUE

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (shouldStop()) return FileVisitResult.TERMINATE
                    if (!attrs.isRegularFile) { complete = false; return FileVisitResult.CONTINUE }
                    val key = category(path.relativize(file).toString().replace(File.separatorChar, '/'))
                    bytes[key] = Math.addExact(bytes[key] ?: 0L, attrs.size())
                    counts[key] = Math.addExact(counts[key] ?: 0L, 1L)
                    return FileVisitResult.CONTINUE
                }
                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                    complete = false
                    return if (shouldStop()) FileVisitResult.TERMINATE else FileVisitResult.CONTINUE
                }
                override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                    if (exc != null) complete = false
                    return if (shouldStop()) FileVisitResult.TERMINATE else FileVisitResult.CONTINUE
                }
            })
        }.onFailure { complete = false }
    }
    val groups = JSONObject()
    for ((key, value) in bytes) groups.put(key, JSONObject().put("bytes", value).put("files", counts[key]))
    return JSONObject().put("status", if (absent) "ABSENT" else if (complete) "MEASURED" else "PARTIAL")
        .put("stopReason", stopped ?: JSONObject.NULL)
        .put("knownBytes", bytes.values.sum()).put("knownFiles", counts.values.sum()).put("categories", groups)
}

/** Stable, disjoint resource classes. Neither raw run IDs nor file names are exported. */
internal fun observationResourceCategory(owner: String, relative: String, activeRunId: String): String {
    val parts = relative.split('/')
    val name = parts.last()
    if (owner == "EXPORT_CACHE" || parts.any { it.endsWith(".pending") } ||
        name.endsWith(".tmp") || name.endsWith(".bak") || name.endsWith(".sealing"))
        return "TEMPORARY"
    if (owner == "DIAGNOSTICS") {
        if (parts.first() == "incident_history") return "INCIDENT_HISTORY"
        if (parts.first() == "ocr_tests") return "OCR_TEST"
        if (parts.first() != "runs") return "DIAGNOSTIC_METADATA"
        if (parts.getOrNull(1) != activeRunId) return "DIAGNOSTIC_HISTORY"
        return when {
            parts.getOrNull(2) == "incidents" && name.endsWith(".png") -> "ACTIVE_INCIDENT_SCREENSHOTS"
            parts.getOrNull(2) == "incidents" &&
                ("page_nodes" in parts || name.startsWith("recent-node-")) -> "ACTIVE_INCIDENT_NODES"
            parts.getOrNull(2) == "incidents" -> "ACTIVE_INCIDENT_OTHER"
            parts.getOrNull(2) == "event_segments" && name.startsWith("normal-latest-") -> "ACTIVE_LATEST_NORMAL_CYCLES"
            parts.getOrNull(2) == "event_segments" || name == "events.jsonl" -> "ACTIVE_EVENTS"
            name.startsWith("ai_context_diagnostics") -> "ACTIVE_AI_CONTEXT"
            name == "errors.jsonl" -> "ACTIVE_ERROR_DETAILS"
            else -> "ACTIVE_REPORTS_AND_INDEXES"
        }
    }
    if (owner == "SAMPLES") return when {
        name.endsWith(".zip") && parts.size == 2 -> "SAMPLE_ARCHIVES"
        "screenshots" in parts || "message_crops" in parts -> "SAMPLE_IMAGES"
        "node_trees" in parts -> "SAMPLE_NODES"
        name.endsWith("index.jsonl") || name.endsWith("index_summary.json") -> "SAMPLE_INDEXES"
        else -> "SAMPLE_RAW_METADATA_AND_LOGS"
    }
    return owner
}

/** Construction of the existing single diagnostic finalization scheduler. */
/** Read-only trigger selection, not a verified incident link.
 * A missing activity may select a capture candidate but cannot prove the final association.
 * Callers keep their original strict/legacy task matching and optional-window policy.
 */
internal fun matchesRecentPageTrigger(
    event: RunDiagnosticEvent, window: WindowRef?, nowElapsedMs: Long
): Boolean {
    if (nowElapsedMs - event.elapsedRealtimeMs !in 0L..5_000L) return false
    if (window != null && (event.packageName != window.packageName ||
            event.windowId != window.windowId || event.pageGeneration != window.generation ||
            (!event.activityClass.isNullOrBlank() && event.activityClass != window.activityClass))) return false
    return true
}

/** Select only the exact task/window and live time range. Low-priority observations
 * cannot overwrite an unconsumed UNKNOWN/severe trigger on the same window. */
internal fun selectPendingPageTrigger(
    events: Collection<RunDiagnosticEvent>, taskId: String, window: WindowRef?, nowElapsedMs: Long
): RunDiagnosticEvent? = events.filter {
    it.taskId == taskId && matchesRecentPageTrigger(it, window, nowElapsedMs)
}.maxWithOrNull(compareBy<RunDiagnosticEvent> { !RunIncidentEvidencePolicy.isExactRecoveryCaptureTarget(it) }
    .thenBy { RunIncidentEvidencePolicy.capturePriority(it) }.thenBy { it.sequence })

/** The original run's process identity and time range must match the system record. */
internal fun matchesPreviousRunExit(
    expectedPid: Int, expectedName: String, startedAt: Long, recoveredAt: Long,
    pid: Int, processName: String?, exitAt: Long
): Boolean = expectedPid > 0 && expectedName.isNotBlank() && startedAt > 0L &&
    pid == expectedPid && processName == expectedName && exitAt in startedAt..recoveredAt

internal fun createRunDiagnosticsFinishScheduler(): ScheduledThreadPoolExecutor =
    ScheduledThreadPoolExecutor(1) { runnable ->
        Thread(runnable, "Freedom-RunDiagnosticsFinish").apply { isDaemon = true }
    }.apply {
        // Cancelled delayed callbacks must not accumulate during long-running sessions.
        removeOnCancelPolicy = true
    }


/** A bounded execution lane of RunDiagnosticsManager, not an additional evidence owner. */
internal fun createIncidentScreenshotWorker(): ThreadPoolExecutor = ThreadPoolExecutor(
    0, 1, 30L, TimeUnit.SECONDS, SynchronousQueue<Runnable>(),
    { runnable -> Thread(runnable, "Freedom-IncidentScreenshot").apply { isDaemon = true } },
    ThreadPoolExecutor.AbortPolicy()
)


/**
 * Bounded, run-local diagnostic projection of authoritative boundary facts.
 * No page inspection, business state ownership, scheduling, or retention decisions.
 * Existing traceId identifies a cycle; requestId identifies its main-task stage.
 * Unbound evidence is deliberately not assigned to a later cycle by arrival time.
 * Called under the existing diagnostic ingress monitor.
 */
internal class RunBusinessCycleEvidence {
    private data class Cycle(
        val id: String,
        val started: Boolean,
        var startEventId: String? = null,
        var privateHandoff: Boolean = false,
        var deferred: Boolean = false,
        var detailConfirmed: Boolean = false,
        var imageRequired: Boolean = false,
        var imageVerified: Boolean = false,
        var backAdmitted: Boolean = false,
        var partial: Boolean = false,
        var recoverySeen: Boolean = false,
        var nearbyStep: Int = 0
    )

    private data class Stage(
        val mainTask: String,
        val generation: Long,
        val id: String,
        var cycle: Cycle? = null,
        var recoveryBeforeCycle: Boolean = false
    )

    private var stage: Stage? = null
    private var latestGeneration = -1L
    private var nextCycle = 0L

    private fun mainOf(taskId: String?): String? = when (taskId) {
        "AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS" -> "AI_REPLY"
        "ACCOUNT_BROWSE" -> "ACCOUNT_BROWSE"
        "NEARBY_BROWSE" -> "NEARBY_BROWSE"
        else -> null
    }

    /** Only the emitted, exact opening event is a valid causal parent. */
    fun noteBoundaryEvent(event: RunDiagnosticEvent) {
        val current = stage ?: return
        val cycle = current.cycle ?: return
        if (event.eventType == BusinessCycleBoundary.EVENT_TYPE &&
            event.currentState == "IN_PROGRESS" && event.traceId == cycle.id &&
            event.requestGeneration == current.generation && cycle.started &&
            event.result in setOf("PRIVATE_STARTED", "BROWSE_STARTED", "NEARBY_STARTED") &&
            (event.result != "NEARBY_STARTED" ||
                (current.mainTask == "NEARBY_BROWSE" && event.taskId == current.mainTask &&
                    event.component == "NearbyBrowseRuntime")) &&
            cycle.startEventId == null) cycle.startEventId = event.eventId
    }

    fun capture(runId: String, taskId: String?, generation: Long?): BusinessCycleOrigin {
        val current = stage
        val start = current?.takeIf {
            generation == it.generation && mainOf(taskId) == it.mainTask
        }?.cycle?.takeIf { it.started }?.startEventId
        return BusinessCycleOrigin(runId, taskId, generation, start)
    }

    fun observe(input: RunDiagnosticInput): RunDiagnosticInput? {
        val generation = input.requestGeneration
        val current = stage
        if (input.eventType != BusinessCycleBoundary.EVENT_TYPE) {
            // A declared recovery opening is evidence of a non-pristine cycle, not
            // a completion. Never mutate other producers' original trace identities.
            if (current != null && generation == current.generation &&
                mainOf(input.taskId) == current.mainTask &&
                ((input.component == "UnifiedRecovery" && input.eventType == "RECOVERY_TRANSACTION_OPENED") ||
                    (input.component == "RunSessionCoordinator" && input.eventType == "PAGE_RECOVERY_HANDOFF" &&
                        input.result == "INTERRUPTED"))) {
                val cycle = current.cycle
                if (cycle != null) cycle.recoverySeen = true else current.recoveryBeforeCycle = true
            }
            return input
        }

        val fact = runCatching { BusinessCycleBoundary.valueOf(input.result.orEmpty()) }.getOrNull()
        val main = mainOf(input.taskId)
        if (input.inputOrigin != BusinessCycleBoundary.ORIGIN || fact == null ||
            generation == null || generation < 0L || main == null || main != input.inputOriginEvidence) {
            return input.copy(currentState = "UNBOUND")
        }
        val validOwner = when (fact) {
            BusinessCycleBoundary.MAIN_READY, BusinessCycleBoundary.MAIN_SWITCHED,
            BusinessCycleBoundary.MAIN_STOPPED, BusinessCycleBoundary.MAIN_INTERRUPTED,
            BusinessCycleBoundary.MAIN_UNCONFIRMED -> input.component == "RunSessionCoordinator"
            BusinessCycleBoundary.PRIVATE_STARTED, BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED,
            BusinessCycleBoundary.PRIVATE_RETURN_DEFERRED, BusinessCycleBoundary.PRIVATE_RETURN_PARTIAL ->
                input.component == "AiReplyObservationRuntime" && input.taskId == "AI_REPLY_PRIVATE_MESSAGES"
            BusinessCycleBoundary.PRIVATE_HANDOFF, BusinessCycleBoundary.PRIVATE_HANDOFF_DEFERRED,
            BusinessCycleBoundary.PRIVATE_RECOVERY_REARMED ->
                input.component == "AiReplyObservationRuntime" && input.taskId == "AI_REPLY_RECEIVED_GREETINGS"
            BusinessCycleBoundary.NEARBY_STARTED, BusinessCycleBoundary.NEARBY_USER_CLICK_COMPLETED,
            BusinessCycleBoundary.NEARBY_DYNAMIC_SKIPPED, BusinessCycleBoundary.NEARBY_DYNAMIC_BOTTOM,
            BusinessCycleBoundary.NEARBY_DYNAMIC_SAMPLE_COMPLETED, BusinessCycleBoundary.NEARBY_DYNAMIC_SCROLL_END,
            BusinessCycleBoundary.NEARBY_BACK_ADMITTED, BusinessCycleBoundary.NEARBY_RETURN_CONFIRMED ->
                input.component == "NearbyBrowseRuntime" && main == "NEARBY_BROWSE"
            else -> input.component == "AccountBrowseRuntime" && main == "ACCOUNT_BROWSE"
        }
        if (!validOwner) return input.copy(currentState = "UNBOUND")

        if (fact == BusinessCycleBoundary.MAIN_READY) {
            if (current != null && current.generation == generation && current.mainTask == main) return null
            if (generation <= latestGeneration) return input.copy(currentState = "UNBOUND")
            // A missing previous exit is not a successful cycle. Its old evidence
            // remains incomplete; a fresh generation can only open a new stage.
            val opened = Stage(main, generation, "business-stage:$generation:$main")
            stage = opened
            latestGeneration = generation
            return input.copy(traceId = opened.id, requestId = opened.id, currentState = "STAGE_READY")
        }
        if (current == null || generation != current.generation || main != current.mainTask)
            return input.copy(currentState = "UNBOUND")

        fun associated(cycle: Cycle?, state: String) = input.copy(
            traceId = cycle?.id ?: current.id, requestId = current.id, currentState = state
        )

        val exit = when (fact) {
            BusinessCycleBoundary.MAIN_SWITCHED -> "SWITCHED"
            BusinessCycleBoundary.MAIN_STOPPED -> "STOPPED"
            BusinessCycleBoundary.MAIN_INTERRUPTED -> "INTERRUPTED"
            BusinessCycleBoundary.MAIN_UNCONFIRMED -> "PARTIAL"
            else -> null
        }
        if (exit != null) {
            val result = associated(current.cycle, exit)
            stage = null
            return result
        }

        val starts = fact == BusinessCycleBoundary.PRIVATE_STARTED || fact == BusinessCycleBoundary.BROWSE_STARTED ||
            fact == BusinessCycleBoundary.NEARBY_STARTED
        if (starts && current.cycle != null) {
            val previous = requireNotNull(current.cycle)
            // Repeated searches before opening content remain one observation.
            // A new feed-scroll source after an abandoned content visit must not
            // inherit its old image or BACK proof. The old cycle stays incomplete.
            if (fact != BusinessCycleBoundary.NEARBY_STARTED && (fact != BusinessCycleBoundary.BROWSE_STARTED ||
                (!previous.detailConfirmed && !previous.backAdmitted && !previous.partial))) return null
            current.recoveryBeforeCycle = previous.recoverySeen
            current.cycle = null
        }
        val cycle = current.cycle ?: Cycle(
            id = "business-cycle:$generation:${++nextCycle}", started = starts,
            recoverySeen = current.recoveryBeforeCycle
        ).also {
            current.cycle = it
            current.recoveryBeforeCycle = false
        }
        fun close(state: String): RunDiagnosticInput {
            current.cycle = null
            return associated(cycle, state)
        }
        fun completedBoundary(complete: Boolean): String = when {
            cycle.deferred -> "DEFERRED"
            !cycle.started || cycle.partial || !complete -> "PARTIAL"
            cycle.recoverySeen -> "RECOVERY_BOUNDARY"
            else -> "BOUNDARY_CONFIRMED"
        }
        fun advanceNearby(required: Int) {
            if (cycle.nearbyStep == required) cycle.nearbyStep++ else cycle.partial = true
        }
        when (fact) {
            BusinessCycleBoundary.PRIVATE_STARTED, BusinessCycleBoundary.BROWSE_STARTED,
            BusinessCycleBoundary.NEARBY_STARTED -> Unit
            BusinessCycleBoundary.NEARBY_USER_CLICK_COMPLETED -> advanceNearby(0)
            BusinessCycleBoundary.NEARBY_DYNAMIC_SKIPPED, BusinessCycleBoundary.NEARBY_DYNAMIC_BOTTOM,
            BusinessCycleBoundary.NEARBY_DYNAMIC_SAMPLE_COMPLETED, BusinessCycleBoundary.NEARBY_DYNAMIC_SCROLL_END ->
                advanceNearby(1)
            BusinessCycleBoundary.NEARBY_BACK_ADMITTED -> advanceNearby(2)
            BusinessCycleBoundary.NEARBY_RETURN_CONFIRMED -> return close(completedBoundary(cycle.nearbyStep == 3))
            BusinessCycleBoundary.PRIVATE_HANDOFF -> cycle.privateHandoff = true
            BusinessCycleBoundary.PRIVATE_HANDOFF_DEFERRED -> {
                cycle.privateHandoff = true
                cycle.deferred = true
            }
            BusinessCycleBoundary.PRIVATE_RETURN_DEFERRED -> {
                cycle.deferred = true
                return close("DEFERRED")
            }
            BusinessCycleBoundary.PRIVATE_RETURN_PARTIAL -> return close("PARTIAL")
            BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED ->
                return close(completedBoundary(cycle.privateHandoff))
            BusinessCycleBoundary.PRIVATE_RECOVERY_REARMED -> {
                cycle.recoverySeen = true
                return associated(cycle, "RECOVERY_PENDING")
            }
            BusinessCycleBoundary.BROWSE_DETAIL_CONFIRMED -> {
                cycle.detailConfirmed = true
                cycle.backAdmitted = false
            }
            BusinessCycleBoundary.BROWSE_IMAGE_DETAIL_CONFIRMED -> {
                cycle.detailConfirmed = true
                cycle.backAdmitted = false
                cycle.imageRequired = true
                cycle.imageVerified = false
            }
            BusinessCycleBoundary.BROWSE_IMAGE_VERIFIED -> {
                if (cycle.imageRequired && cycle.detailConfirmed) cycle.imageVerified = true
            }
            BusinessCycleBoundary.BROWSE_BACK_ADMITTED -> cycle.backAdmitted = true
            BusinessCycleBoundary.BROWSE_RETURN_RECONCILED -> {
                cycle.partial = true
                cycle.backAdmitted = false
            }
            BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED ->
                return close(completedBoundary(cycle.detailConfirmed && cycle.backAdmitted &&
                    (!cycle.imageRequired || cycle.imageVerified)))
            else -> return associated(cycle, "UNBOUND")
        }
        return associated(cycle, if (cycle.started) "IN_PROGRESS" else "PARTIAL")
    }
}
