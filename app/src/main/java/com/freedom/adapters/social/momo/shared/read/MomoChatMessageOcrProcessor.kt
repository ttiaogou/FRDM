package com.freedom.adapters.social.momo.shared.read

import com.freedom.adapters.social.momo.MomoChatUiTextFilter

import com.freedom.adapters.social.momo.MomoChatSessionSampleStore

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.freedom.adapters.accessibility.android.AndroidScreenshotCapture
import com.freedom.adapters.accessibility.android.AndroidScreenshotScope
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.logging.BusinessCycleOrigin
import com.freedom.application.ports.OcrReviewRepository
import java.io.ByteArrayOutputStream
import com.freedom.features.aireply.domain.message.ChatMessageBatch
import com.freedom.features.aireply.domain.message.ChatMessageDirection
import com.freedom.features.aireply.domain.message.ChatMessageOcrTarget
import com.freedom.features.aireply.domain.message.OcrContentToken
import com.freedom.features.aireply.domain.message.OcrContentKind
import com.freedom.features.aireply.domain.message.OcrContentRect
import com.freedom.features.aireply.domain.message.OcrIsolatedTextEvidence
import com.freedom.features.aireply.domain.message.OcrRegionalTextEvidence
import com.freedom.features.aireply.domain.message.OcrUnreadableVisualEvidence
import com.freedom.features.aireply.domain.message.OcrVisualReadFailure
import com.freedom.features.aireply.domain.message.OcrTextProjection
import com.freedom.features.aireply.domain.message.OcrTextProjectionStatus
import com.freedom.features.aireply.domain.message.MessageContentQuality
import com.freedom.ocr.OcrManager
import com.freedom.ocr.OcrPluginException
import com.freedom.ocr.OcrPluginFailureKind
import com.freedom.ocr.OcrRequestCancelledException
import com.freedom.ocr.OcrRequestInvalidatedException
import com.freedom.ocr.OcrRecoveryAction
import com.freedom.ocr.recoveryAction
import com.freedom.ocr.resolveOcrDiagnosticOrigin
import org.autojs.plugin.paddle.ocr.api.OcrPluginContract
import com.freedom.ocr.isRetryable
import com.freedom.ocr.requiresFreshOcrObservation
import kotlin.math.ceil
import kotlin.math.floor
import java.io.Closeable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Captures one display image, saves the original frame and body crops to the explicit local
 * session-sample store, then recognizes only message-body rectangles established by the reader.
 * OCR results remain in memory until the active chat/window is revalidated by the runtime.
 */
internal class MomoChatMessageOcrProcessor(
    private val context: Context,
    private val screenshotCapture: AndroidScreenshotCapture?,
    private val sampleStore: MomoChatSessionSampleStore? = null,
    private val ocrReviewStore: OcrReviewRepository,
    onLog: (String) -> Unit = {},
    private val onEvidence: (String, String, String, String?, Long) -> Unit = { _, _, _, _, _ -> },
    private val diagnostics: com.freedom.application.ports.RunDiagnosticsPort? = null,
    private val onScopedLog: (BusinessCycleOrigin?, String) -> Unit = { _, message -> onLog(message) },
) : Closeable {
    private data class OcrDetectionBox(
        val text: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    )

    private data class CropRecognition(
        val finalText: String,
        val chineseText: String,
        val latinText: String,
        val meanConfidence: Float?,
        val lineCount: Int,
        val detectionBoxes: List<OcrDetectionBox> = emptyList(),
        val tokens: List<OcrContentToken> = emptyList(),
        val textProjection: OcrTextProjection? = null
    )

    internal data class CropReuseKey(
        val windowSessionKey: String,
        // Incoming reuse is recognition-only; visible row identity is rebuilt from the fresh batch.
        // Outgoing baselines still require the exact row and full target geometry.
        val rowIndex: Int?,
        val structureSignature: String,
        val timeHint: String?,
        val digest: String,
        // Outgoing baseline reuse requires exact geometry, directions and neighbor evidence.
        val outgoingTarget: ChatMessageOcrTarget? = null,
        val bodyOwnershipConfirmed: Boolean = false
    )

    private data class PreviousRecognitionBatch(
        val capturedAtMillis: Long,
        val windowSessionKey: String,
        val observationId: String,
        val windowSnapshotSignature: String,
        val entries: Map<CropReuseKey, CropRecognition>
    )

    // One previous fully completed batch, bounded by MAX_TARGETS_PER_BATCH. Recognition
    // evidence only: no new conversation identity, node handles, or send receipts.
    // Taking or invalidating the slot retires every earlier publication token.
    internal class RecognitionReuseSlot<T> {
        internal data class Read<T>(val generation: Long, val previous: T?)
        private var generation = 0L
        private var previous: T? = null
        private var closed = false

        @Synchronized fun begin(): Read<T> {
            val read = Read(++generation, previous)
            previous = null
            return read
        }

        @Synchronized fun publish(read: Read<T>, value: T): Boolean {
            if (closed || generation != read.generation) return false
            previous = value
            return true
        }

        @Synchronized fun invalidate() {
            generation++
            previous = null
        }

        @Synchronized fun close() {
            closed = true
            invalidate()
        }
    }

    private val recognitionReuse = RecognitionReuseSlot<PreviousRecognitionBatch>()

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "Freedom-Momo-Local-OCR").apply { isDaemon = true }
    }
    private val ocrManager = OcrManager.shared(context)
    // OcrManager is process-wide; admission must also survive processor recreation while an old
    // worker remains blocked in Binder. A companion-level gate prevents cross-instance queueing.
    private val batchAdmission = PROCESS_BATCH_ADMISSION
    private val onLog = onLog
    private val ocrDiagnosticSubscription = ocrManager.addScopedDiagnosticListener { origin, message ->
        onScopedLog(origin, if (origin == null) "$message;diagnosticSource=UNBOUND" else message)
    }
    @Volatile
    private var lastEngineFailureReason: String? = null
    @Volatile
    private var lastEngineFailureKind: OcrPluginFailureKind? = null
    @Volatile
    private var closed = false

    private fun Bitmap.toPngBytes(): ByteArray {
        val output = ByteArrayOutputStream()
        check(compress(Bitmap.CompressFormat.PNG, 100, output)) { "PNG 编码失败" }
        return output.toByteArray()
    }

    fun recognize(
        batch: ChatMessageBatch,
        expectedPackage: String,
        expectedActivity: String,
        reuseVerifiedIncoming: Boolean = false,
        confirmedBaselineObservationId: String? = null,
        observation: com.freedom.core.logging.OcrObservationContext? = null,
        diagnosticRunId: String? = null,
        cycleLog: ((String) -> Unit)? = null,
        isRequestCurrent: () -> Boolean = { true },
        onComplete: (MomoChatOcrResult) -> Unit
    ) {
        fun log(message: String) { runCatching { (cycleLog ?: onLog)(message) } }
        val relayOrigin = resolveOcrDiagnosticOrigin(observation,
            diagnosticRunId?.let { BusinessCycleOrigin(it, null, null, null) })
        // The screenshot and OCR result share the actual producer observation,
        // reduced to an opaque hash to avoid logging conversation/session identifiers.
        val evidenceId = java.security.MessageDigest.getInstance("SHA-256")
            .digest(batch.effectiveObservationBatchId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(32)
        fun evidence(kind: String, status: String, sampleName: String? = null,
                     capturedAt: Long = System.currentTimeMillis(), delivery: String = "CURRENT",
                     retryable: Boolean = false) {
            runCatching {
                if (observation != null && diagnostics != null && observation.observationId == evidenceId) {
                    val sample = sampleName?.takeIf { it.matches(Regex("[A-Za-z0-9_.-]{1,100}")) } ?: "NONE"
                    val level = if (status in setOf("FAILED", "PARTIAL", "MISSING"))
                        com.freedom.core.logging.RunLogLevel.WARN else com.freedom.core.logging.RunLogLevel.INFO
                    diagnostics.recordInputForRun(observation.runId, observation.input(
                        "DIAGNOSTIC_${kind}_OBSERVED", level, "ChatOcrEvidence",
                        "kind=$kind;status=$status;sampleName=$sample;capturedAt=$capturedAt"
                    ).copy(result = status, capturedAtEpochMs = capturedAt,
                        inputOriginEvidence = "SOURCE_CALLBACK_VERIFIED;delivery=$delivery;retryable=$retryable"))
                } else if (diagnostics != null && diagnosticRunId != null) {
                    diagnostics.recordInputForRun(diagnosticRunId, com.freedom.core.logging.RunDiagnosticInput(
                        eventType = "DIAGNOSTIC_${kind}_OBSERVED",
                        category = com.freedom.core.logging.RunLogCategory.COLLECTION,
                        level = com.freedom.core.logging.RunLogLevel.INFO, component = "ChatOcrEvidence",
                        message = "kind=$kind;status=$status;context=UNAVAILABLE",
                        taskId = "AI_REPLY_OCR", traceId = evidenceId, result = status,
                        capturedAtEpochMs = capturedAt))
                } else if (diagnostics == null) onEvidence(evidenceId, kind, status, sampleName, capturedAt)
            }
        }
        fun sourceFrameMissing(reason: String, capturedAt: Long? = null) {
            val sink = diagnostics ?: return
            val source = observation?.takeIf { it.observationId == evidenceId } ?: return
            runCatching {
                sink.recordInputForRun(source.runId, source.input(
                    "OCR_SOURCE_SCREENSHOT_EVIDENCE", com.freedom.core.logging.RunLogLevel.INFO,
                    "ChatOcrEvidence", "OCR source screenshot unavailable"
                ).copy(result = "MISSING", reason = reason, evidenceMissingReason = reason,
                    capturedAtEpochMs = capturedAt))
            }
        }
        val batchStartedAt = SystemClock.elapsedRealtime()
        val batchDeadlineElapsedAt = batchStartedAt + OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS
        val isCurrent = retainOcrReadValidity { !closed && isRequestCurrent() }
        fun invalidatedResult(stage: String): MomoChatOcrResult {
            log("OCR_BATCH_INVALIDATED stage=$stage;nextRequest=false")
            return MomoChatOcrResult(emptyMap(), 0, 0, invalidated = true,
                failureKind = OcrPluginFailureKind.REQUEST_INVALIDATED)
        }
        if (!isCurrent()) {
            onComplete(invalidatedResult("BEFORE_CAPTURE"))
            return
        }
        val batchLease = batchAdmission.tryAcquire()
        if (batchLease == null) {
            onComplete(
                MomoChatOcrResult(
                    emptyMap(),
                    attemptedTargetCount = 0,
                    failedTargetCount = 0,
                    admissionDeferred = true,
                    failureKind = OcrPluginFailureKind.BUSY_DEFERRED
                )
            )
            return
        }

        lastEngineFailureReason = null
        lastEngineFailureKind = null
        val reuseRead = recognitionReuse.begin()
        val prior = reuseRead.previous?.takeIf {
            reuseVerifiedIncoming && canReusePreviousRecognitionBatch(
                batch, it.windowSessionKey, it.capturedAtMillis
            )
        }
        val allowOutgoingReuse = canReuseConfirmedOutgoingBaseline(
            confirmedBaselineObservationId, prior?.observationId,
            batch.windowSnapshotSignature, prior?.windowSnapshotSignature
        )
        val reuseCandidates = prior?.entries.orEmpty().filterKeys { it.outgoingTarget == null || allowOutgoingReuse }
        if (confirmedBaselineObservationId != null) {
            log("OCR_NEXT_SEGMENT_BASELINE_REUSE eligible=$allowOutgoingReuse;cachedRows=${reuseCandidates.size}")
        }
        val targets = batch.ocrTargets.take(MAX_TARGETS_PER_BATCH)
        fun retryableResult(
            reason: String,
            failureKind: OcrPluginFailureKind = OcrPluginFailureKind.UNKNOWN,
        ): MomoChatOcrResult = MomoChatOcrResult(
            emptyMap(), 0, targets.size, reason, retryableFailure = true, failureKind = failureKind
        )
        if (targets.isEmpty()) {
            batchLease.close()
            onComplete(MomoChatOcrResult(emptyMap(), 0, 0, "没有符合条件的消息正文区域", failureKind = OcrPluginFailureKind.OCR_INPUT_INVALID))
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            sourceFrameMissing("SOURCE_FRAME_PLATFORM_UNSUPPORTED")
            batchLease.close()
            onComplete(MomoChatOcrResult(emptyMap(), targets.size, targets.size, "系统版本不支持无障碍截图；需要 Android 11 或更高版本", failureKind = OcrPluginFailureKind.OCR_INPUT_INVALID))
            return
        }
        val capture = screenshotCapture
        if (capture == null) {
            sourceFrameMissing("SOURCE_FRAME_CAPTURE_NOT_REGISTERED")
            batchLease.close()
            onComplete(MomoChatOcrResult(emptyMap(), targets.size, targets.size, "屏幕截图能力未注入", failureKind = OcrPluginFailureKind.OCR_INPUT_INVALID))
            return
        }

        val captureCallbackEntered = java.util.concurrent.atomic.AtomicBoolean(false)
        try {
            capture.captureActiveDisplay(expectedPackage, expectedActivity) { frame ->
                captureCallbackEntered.set(true)
                if (!isCurrent()) {
                    try {
                        frame?.close()
                    } finally {
                        batchLease.close()
                        onComplete(invalidatedResult("CAPTURE_RETURNED"))
                    }
                    return@captureActiveDisplay
                }
                if (frame == null) {
                    sourceFrameMissing("SOURCE_FRAME_PLATFORM_UNAVAILABLE")
                    evidence("SCREENSHOT", "MISSING")
                    batchLease.close()
                    onComplete(MomoChatOcrResult(emptyMap(), targets.size, targets.size, "系统截图失败或当前窗口不可截图", failureKind = OcrPluginFailureKind.OCR_INPUT_INVALID))
                    return@captureActiveDisplay
                }
                val bitmap = frame.bitmap
                val sourceCapturedAt = System.currentTimeMillis()
                val sampleScreenshotPath = runCatching { sampleStore?.saveBitmap("chat_screen", bitmap) }
                    .onFailure { failure -> log("OCR_CAPTURE_SAMPLE_SAVE_FAILED：${failure.javaClass.simpleName}") }
                    .getOrNull()
                evidence("SCREENSHOT",
                    if (sampleScreenshotPath == null) "PRESENT_NOT_STORED" else "SAVED",
                    sampleScreenshotPath?.let { java.io.File(it).name }, capturedAt = sourceCapturedAt)
                val completionDelivered = java.util.concurrent.atomic.AtomicBoolean(false)
                val currentRecognition = LinkedHashMap<CropReuseKey, CropRecognition>()
                val timeoutHandler = Handler(Looper.getMainLooper())
                lateinit var timeoutRunnable: Runnable
                val captureDescription = when (frame.scope) {
                    AndroidScreenshotScope.DISPLAY -> "整屏截图"
                    AndroidScreenshotScope.TARGET_WINDOW -> "目标窗口截图"
                } + "；观察期间监控悬浮窗隐藏=${if (frame.monitorOverlayHidden) "是" else "未确认"}"
                // Timeout may retire only its own winning batch, never a newer Binder request.
                val deliverWinning: (MomoChatOcrResult, () -> Unit) -> Unit = { result, onWinner ->
                    if (completionDelivered.compareAndSet(false, true)) {
                        timeoutHandler.removeCallbacks(timeoutRunnable)
                        onWinner()
                        // Only the winning, complete recognition callback can publish reuse
                        // evidence. A timed-out worker must never seed a later batch.
                        val currentAtDelivery = isCurrent()
                        val validResult = if (currentAtDelivery) result else invalidatedResult("BEFORE_DELIVERY")
                        log("OCR_BATCH_RESULT_READY observation=$evidenceId;durationMs=${SystemClock.elapsedRealtime() - batchStartedAt};" +
                            "current=$currentAtDelivery;invalidated=${validResult.invalidated};" +
                            "failedTargets=${validResult.failedTargetCount};disposition=${validResult.disposition};kind=${validResult.failureKind ?: "NONE"};reason=${validResult.failureReason ?: "NONE"}")
                        val session = batch.windowSessionKey
                        if (!validResult.invalidated && validResult.failureReason == null &&
                            validResult.failedTargetCount == 0 &&
                            validResult.attemptedTargetCount == targets.size &&
                            session != null && canRetainRecognitionBatch(batch) &&
                            currentRecognition.isNotEmpty()
                        ) {
                            recognitionReuse.publish(reuseRead, PreviousRecognitionBatch(
                                batch.capturedAtMillis, session, batch.effectiveObservationBatchId,
                                batch.windowSnapshotSignature, currentRecognition.toMap()
                            ))
                        }
                        // Preserve the actual producer failure even if its business delivery
                        // was separately invalidated. Neither field grants business authority.
                        evidence("OCR", when {
                            validResult.disposition == MomoChatOcrDisposition.INVALIDATED -> "INVALIDATED"
                            else -> when (result.disposition) {
                                MomoChatOcrDisposition.SUCCESS -> "SUCCEEDED"
                                MomoChatOcrDisposition.EMPTY_RESULT -> "EMPTY"
                                MomoChatOcrDisposition.PARTIAL_FAILURE -> "PARTIAL"
                                MomoChatOcrDisposition.FAILED,
                                MomoChatOcrDisposition.RETRYABLE_FAILURE -> "FAILED"
                                MomoChatOcrDisposition.CANCELLED -> "CANCELLED"
                                MomoChatOcrDisposition.INVALIDATED -> "INVALIDATED"
                                MomoChatOcrDisposition.BUSY_DEFERRED -> "DEFERRED"
                            }
                        }, delivery = if (validResult.invalidated) "INVALIDATED" else "CURRENT",
                            retryable = result.retryableFailure)
                        try {
                            log("OCR_BATCH_CALLBACK_DELIVERY observation=$evidenceId;durationMs=${SystemClock.elapsedRealtime() - batchStartedAt};" +
                                "current=${!validResult.invalidated};acceptedByFreshnessGate=${!validResult.invalidated}")
                            // Keep the monitor hidden while the consumer synchronously merges and
                            // persists any capture-derived sample data.
                            onComplete(validResult.copy(
                                captureDescription = captureDescription,
                                sampleScreenshotPath = validResult.sampleScreenshotPath ?: sampleScreenshotPath,
                                observationBatchId = batch.effectiveObservationBatchId
                            ))
                        } finally {
                            // The worker owns the bitmap until it exits; caller timeout must not
                            // recycle an image that is still being encoded or cropped off-thread.
                            runCatching { frame.close() }
                        }
                    }
                }
                val deliver: (MomoChatOcrResult) -> Unit = { result -> deliverWinning(result) {} }
                timeoutRunnable = Runnable {
                    // Keep the worker lease until its actual exit; a losing timeout is a no-op.
                    deliverWinning(MomoChatOcrResult.hostBatchTimeout(targets.size)) {
                        ocrManager.markTimedOut("OCR 批次超过 ${OCR_BATCH_TIMEOUT_MS}ms；结果已对调用方超时")
                    }
                }
                val remainingBatchMs = batchDeadlineElapsedAt - SystemClock.elapsedRealtime()
                if (remainingBatchMs <= 0L) {
                    timeoutRunnable.run()
                    batchLease.close()
                    return@captureActiveDisplay
                }
                if (!timeoutHandler.postDelayed(timeoutRunnable, remainingBatchMs)) {
                    runCatching { bitmap.recycle() }
                    batchLease.close()
                    deliver(MomoChatOcrResult(emptyMap(), targets.size, targets.size, "OCR 超时调度器不可用；已拒绝启动识别",
                        failureKind = OcrPluginFailureKind.OCR_WATCHDOG_FAILED,
                        retryableFailure = true))
                    return@captureActiveDisplay
                }
                val rootBounds = batch.coordinateRootBounds
                if (rootBounds == null || rootBounds.isEmpty) {
                    runCatching { bitmap.recycle() }
                    batchLease.close()
                    deliver(MomoChatOcrResult(emptyMap(), targets.size, targets.size, "消息坐标空间不可用"))
                    return@captureActiveDisplay
                }
                if (!isCurrent()) {
                    runCatching { bitmap.recycle() }
                    batchLease.close()
                    deliver(invalidatedResult("BEFORE_WORKER"))
                    return@captureActiveDisplay
                }
                runCatching {
                    executor.execute {
                        try {
                            if (completionDelivered.get() || !isCurrent()) {
                                if (!completionDelivered.get()) {
                                    deliver(invalidatedResult("WORKER_START"))
                                }
                                return@execute
                            }
                            // Retain the already verified source frame through the existing writer,
                            // before a synchronous Binder call can stall. Reuse its PNG for review.
                            val sourcePng = if (observation != null && observation.observationId == evidenceId &&
                                frame.monitorOverlayHidden && diagnostics != null
                            ) runCatching { bitmap.toPngBytes() }.getOrNull() else null
                            if (sourcePng != null && observation != null) {
                                runCatching { diagnostics?.recordOcrSourceScreenshot(observation, sourcePng, sourceCapturedAt) }
                                    .onFailure { sourceFrameMissing("SOURCE_FRAME_SUBMISSION_EXCEPTION", sourceCapturedAt) }
                            } else if (!frame.monitorOverlayHidden) {
                                sourceFrameMissing("SOURCE_FRAME_OVERLAY_UNCONFIRMED", sourceCapturedAt)
                            } else {
                                sourceFrameMissing("SOURCE_FRAME_PNG_ENCODING_FAILED", sourceCapturedAt)
                            }
                            // The startup warm-up is opportunistic. Before consuming this
                            // captured batch, verify/reacquire one live connection for the whole
                            // batch. A transient bind failure retires this frame and returns a
                            // retryable result; the runtime will request a fresh snapshot.
                            runCatching { ocrManager.preflight(diagnosticOrigin = relayOrigin) }.onFailure { failure ->
                                if (failure is OcrPluginException && failure.failureKind.isRetryable()) {
                                    log("OCR_BATCH_PLUGIN_PRECHECK_RETRYABLE reason=${failure.failureKind};nextAction=FRESH_MESSAGE_OBSERVATION")
                                    deliver(retryableResult("OCR 插件连接暂态失败：${failure.failureKind}", failure.failureKind))
                                    return@execute
                                }
                                throw failure
                            }
                            val reviewBatchId = ocrReviewStore.beginBatch(sourcePng ?: bitmap.toPngBytes(), captureDescription).also { id ->
                                if (id == null) log("OCR_REVIEW_CAPTURE_SAVE_FAILED：原始截图无法写入人工核验存储")
                            }
                            recognizeNext(
                                bitmap = bitmap,
                                rootBounds = rootBounds,
                                targets = targets,
                                index = 0,
                                recognized = LinkedHashMap(),
                                chineseRecognized = LinkedHashMap(),
                                latinRecognized = LinkedHashMap(),
                                qualityByRowIndex = LinkedHashMap(),
                                tokensByRowIndex = LinkedHashMap(),
                                textProjectionsByRowIndex = LinkedHashMap(),
                                confidenceByRowIndex = LinkedHashMap(),
                                lineCountByRowIndex = LinkedHashMap(),
                                captureDescription = captureDescription,
                                sampleScreenshotPath = sampleScreenshotPath,
                                reviewBatchId = reviewBatchId,
                                cropPaths = LinkedHashMap(),
                                failed = 0,
                                batch = batch,
                                requestDeadlineElapsedMs = batchDeadlineElapsedAt,
                                reuseCandidates = reuseCandidates,
                                currentRecognition = currentRecognition,
                                observation = observation,
                                log = ::log,
                                relayOrigin = relayOrigin,
                                isCompleted = { completionDelivered.get() },
                                isRequestCurrent = isCurrent,
                                onComplete = deliver
                            )
                        } catch (_: Exception) {
                            deliver(MomoChatOcrResult(emptyMap(), targets.size, targets.size, "本地 OCR 处理异常；已恢复监控悬浮窗"))
                        } finally {
                            // The worker owns the bitmap until it exits. Caller timeout does not
                            // free it while a synchronous Binder call may still be using a crop.
                            runCatching { bitmap.recycle() }
                            // This is deliberately tied to actual worker exit, not caller timeout.
                            batchLease.close()
                        }
                    }
                }.onFailure {
                    runCatching { bitmap.recycle() }
                    batchLease.close()
                    deliver(MomoChatOcrResult(emptyMap(), targets.size, targets.size, "本地 OCR 任务已停止"))
                }
            }
        } catch (failure: Exception) {
            if (captureCallbackEntered.compareAndSet(false, true)) {
                batchLease.close()
                onComplete(
                    MomoChatOcrResult(
                        emptyMap(),
                        targets.size,
                        targets.size,
                        "启动系统截图失败：${failure.message?.takeIf { it.isNotBlank() } ?: failure.javaClass.simpleName}",
                        observationBatchId = batch.effectiveObservationBatchId
                    )
                )
            }
        }
    }

    private fun recognizeNext(
        bitmap: Bitmap,
        rootBounds: ScreenRect,
        targets: List<com.freedom.features.aireply.domain.message.ChatMessageOcrTarget>,
        index: Int,
        recognized: LinkedHashMap<Int, String>,
        chineseRecognized: LinkedHashMap<Int, String>,
        latinRecognized: LinkedHashMap<Int, String>,
        qualityByRowIndex: LinkedHashMap<Int, com.freedom.features.aireply.domain.message.MessageContentQuality>,
        tokensByRowIndex: LinkedHashMap<Int, List<OcrContentToken>>,
        textProjectionsByRowIndex: LinkedHashMap<Int, OcrTextProjection>,
        confidenceByRowIndex: LinkedHashMap<Int, Float>,
        lineCountByRowIndex: LinkedHashMap<Int, Int>,
        captureDescription: String,
        sampleScreenshotPath: String?,
        reviewBatchId: String?,
        cropPaths: LinkedHashMap<Int, String>,
        failed: Int,
        batch: ChatMessageBatch,
        requestDeadlineElapsedMs: Long,
        reuseCandidates: Map<CropReuseKey, CropRecognition>,
        currentRecognition: LinkedHashMap<CropReuseKey, CropRecognition>,
        observation: com.freedom.core.logging.OcrObservationContext?,
        log: (String) -> Unit,
        relayOrigin: BusinessCycleOrigin?,
        isCompleted: () -> Boolean,
        isRequestCurrent: () -> Boolean,
        onComplete: (MomoChatOcrResult) -> Unit
    ) {
        if (isCompleted()) {
            return
        }
        if (!isRequestCurrent()) {
            log("OCR_BATCH_INVALIDATED stage=BEFORE_ROW;index=$index;nextRequest=false")
            onComplete(MomoChatOcrResult(emptyMap(), 0, 0, invalidated = true,
                    failureKind = OcrPluginFailureKind.REQUEST_INVALIDATED))
            return
        }
        if (index >= targets.size) {
            onComplete(
                MomoChatOcrResult(
                    textByRowIndex = recognized.toMap(),
                    attemptedTargetCount = targets.size,
                    failedTargetCount = failed,
                    failureReason = when {
                        lastEngineFailureReason == null -> null
                        recognized.isEmpty() -> lastEngineFailureReason
                        else -> "部分 OCR 目标失败：${lastEngineFailureReason}"
                    },
                    chineseTextByRowIndex = chineseRecognized.toMap(),
                    latinTextByRowIndex = latinRecognized.toMap(),
                    qualityByRowIndex = qualityByRowIndex.toMap(),
                    tokensByRowIndex = tokensByRowIndex.toMap(),
                    textProjectionsByRowIndex = textProjectionsByRowIndex.toMap(),
                    captureDescription = captureDescription,
                    sampleScreenshotPath = sampleScreenshotPath,
                    sampleCropPathsByRowIndex = cropPaths.toMap(),
                    confidenceByRowIndex = confidenceByRowIndex.toMap(),
                    lineCountByRowIndex = lineCountByRowIndex.toMap(),
                    failureKind = lastEngineFailureKind,
                    emptyResult = recognized.isEmpty() && lastEngineFailureKind == null
                )
            )
            return
        }

        val target = targets[index]
        val crop = MomoOcrCropGeometry.crop(bitmap, rootBounds, target.bodyBounds, target.bubbleBounds)
        if (crop == null) {
            lastEngineFailureKind = OcrPluginFailureKind.OCR_INPUT_INVALID
            lastEngineFailureReason = "消息正文区域裁剪失败"
            reviewBatchId?.let { id ->
                if (!ocrReviewStore.saveEntry(
                        batchId = id,
                        rowIndex = target.rowIndex,
                        originalCropPng = null,
                        annotatedCropPng = null,
                        recognizedText = "",
                        confidence = null,
                        lineCount = 0,
                        failureReason = "消息正文区域裁剪失败"
                    )) log("OCR_REVIEW_ENTRY_SAVE_FAILED：row=${target.rowIndex};reason=crop_unavailable")
            }
            recognizeNext(
                bitmap, rootBounds, targets, index + 1, recognized, chineseRecognized,
                latinRecognized, qualityByRowIndex, tokensByRowIndex, textProjectionsByRowIndex,
                confidenceByRowIndex, lineCountByRowIndex,
                captureDescription, sampleScreenshotPath, reviewBatchId, cropPaths, failed + 1,
                batch, requestDeadlineElapsedMs, reuseCandidates, currentRecognition, observation, log, relayOrigin, isCompleted, isRequestCurrent, onComplete
            )
            return
        }

        val finalText = try {
            sampleStore?.saveCropBitmap(target.rowIndex, crop)?.let { cropPaths[target.rowIndex] = it }
            val cropPng = runCatching { crop.toPngBytes() }.getOrNull()
            val reuseKey = cropPng?.let {
                incomingCropReuseKey(batch, target, it) ?: outgoingBaselineCropReuseKey(batch, target, it)
            }
            val reused = reuseKey?.let(reuseCandidates::get)
            if (reused != null) {
                if (reuseKey?.outgoingTarget != null) {
                    log("OCR_OUTGOING_BASELINE_CROP_REUSED row=${target.rowIndex};purpose=NEXT_SEGMENT_BASELINE;newBinderRequest=false")
                } else {
                    log("OCR_INCOMING_CROP_REUSED：当前截图正文像素、会话窗口和行结构一致；row=${target.rowIndex}；己方发送核验仍须独立识别")
                    if (MomoOcrQualityPolicy.classify(reused.finalText) == MessageContentQuality.AMBIGUOUS) {
                        log("OCR_INCOMING_ISOLATED_EVIDENCE_REUSED row=${target.rowIndex};originalQualityUnchanged=true;newBinderRequest=false")
                    }
                }
            }
            if (isCompleted() || !isRequestCurrent()) {
                if (crop !== bitmap && !crop.isRecycled) runCatching { crop.recycle() }
                if (!isCompleted()) {
                    log("OCR_BATCH_INVALIDATED stage=BEFORE_CROP_REQUEST;index=$index;nextRequest=false")
                    onComplete(MomoChatOcrResult(emptyMap(), 0, 0, invalidated = true,
                        failureKind = OcrPluginFailureKind.REQUEST_INVALIDATED))
                }
                return
            }
            val recognition = reused ?: runCatching {
                // Never add a projection read to outgoing send-confirmation evidence.
                val incoming = target.explicitDirectionHint == ChatMessageDirection.INCOMING &&
                    target.identityDirectionHint != ChatMessageDirection.OUTGOING ||
                    target.identityDirectionHint == ChatMessageDirection.INCOMING &&
                    target.explicitDirectionHint != ChatMessageDirection.OUTGOING
                val digest = if (incoming) reuseKey?.digest ?: cropPng?.takeIf { it.isNotEmpty() }?.let {
                    java.security.MessageDigest.getInstance("SHA-256").digest(it)
                        .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
                } else null
                recognizeCrop(crop, incoming, digest, observation, requestDeadlineElapsedMs, log, relayOrigin) { !isCompleted() && isRequestCurrent() }
            }
                .getOrElse { failure ->
                    val kind = (failure as? OcrPluginException)?.failureKind
                    when (kind?.recoveryAction()) {
                        OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION,
                        OcrRecoveryAction.RETRY_CURRENT_REQUEST -> {
                            if (crop !== bitmap && !crop.isRecycled) runCatching { crop.recycle() }
                            log("OCR_BATCH_ENGINE_RECOVERY_REQUIRED row=${target.rowIndex};reason=$kind;nextAction=FRESH_MESSAGE_OBSERVATION;replay=false")
                            onComplete(MomoChatOcrResult(emptyMap(), index + 1, failed + 1,
                                failureReason = "OCR 故障需要新鲜截图：$kind",
                                retryableFailure = true, failureKind = kind))
                            return
                        }
                        OcrRecoveryAction.CANCELLED -> {
                            if (crop !== bitmap && !crop.isRecycled) runCatching { crop.recycle() }
                            onComplete(MomoChatOcrResult(emptyMap(), index + 1, failed,
                                failureKind = OcrPluginFailureKind.REQUEST_CANCELLED))
                            return
                        }
                        OcrRecoveryAction.INVALIDATED -> {
                            if (crop !== bitmap && !crop.isRecycled) runCatching { crop.recycle() }
                            onComplete(MomoChatOcrResult(emptyMap(), index + 1, failed,
                                invalidated = true, failureKind = OcrPluginFailureKind.REQUEST_INVALIDATED))
                            return
                        }
                        OcrRecoveryAction.DEFER_BUSY -> {
                            if (crop !== bitmap && !crop.isRecycled) runCatching { crop.recycle() }
                            onComplete(MomoChatOcrResult(emptyMap(), index + 1, failed,
                                admissionDeferred = true, failureKind = OcrPluginFailureKind.BUSY_DEFERRED))
                            return
                        }
                        OcrRecoveryAction.FAIL_CURRENT_INPUT -> {
                            if (crop !== bitmap && !crop.isRecycled) runCatching { crop.recycle() }
                            val detail = failure.message?.takeIf { it.isNotBlank() } ?: "OCR 执行失败"
                            onComplete(MomoChatOcrResult(emptyMap(), index + 1, failed + 1,
                                failureReason = "${failure.javaClass.simpleName}: $detail",
                                failureKind = kind ?: OcrPluginFailureKind.UNKNOWN))
                            return
                        }
                        null -> {
                            if (failure is java.util.concurrent.CancellationException) {
                                if (crop !== bitmap && !crop.isRecycled) runCatching { crop.recycle() }
                                val cancelled = failure is OcrRequestCancelledException ||
                                    (failure !is OcrRequestInvalidatedException && Thread.currentThread().isInterrupted)
                                val failureKind = if (cancelled) OcrPluginFailureKind.REQUEST_CANCELLED
                                    else OcrPluginFailureKind.REQUEST_INVALIDATED
                                onComplete(MomoChatOcrResult(emptyMap(), index + 1, failed,
                                    invalidated = !cancelled, failureKind = failureKind))
                                return
                            }
                            if (crop !== bitmap && !crop.isRecycled) runCatching { crop.recycle() }
                            val detail = failure.message?.takeIf { it.isNotBlank() } ?: "无异常消息"
                            onComplete(MomoChatOcrResult(emptyMap(), index + 1, failed + 1,
                                failureReason = "${failure.javaClass.simpleName}: $detail",
                                retryableFailure = true, failureKind = OcrPluginFailureKind.UNKNOWN))
                            return
                        }
                    }
                }
            // An in-flight Binder call cannot be forcibly interrupted. Discard its result before
            // publishing evidence or admitting another row if the owning read has been invalidated.
            if (isCompleted() || !isRequestCurrent()) {
                if (crop !== bitmap && !crop.isRecycled) runCatching { crop.recycle() }
                if (!isCompleted()) {
                    log("OCR_BATCH_INVALIDATED stage=AFTER_CROP_REQUEST;index=$index;nextRequest=false")
                    onComplete(MomoChatOcrResult(emptyMap(), 0, 0, invalidated = true,
                        failureKind = OcrPluginFailureKind.REQUEST_INVALIDATED))
                }
                return
            }
            val annotatedCrop = createAnnotatedCrop(crop, recognition.detectionBoxes)
            try {
                reviewBatchId?.let { id ->
                    val saved = ocrReviewStore.saveEntry(
                        batchId = id,
                        rowIndex = target.rowIndex,
                        originalCropPng = cropPng ?: crop.toPngBytes(),
                        annotatedCropPng = annotatedCrop?.toPngBytes(),
                        recognizedText = recognition.finalText,
                        confidence = recognition.meanConfidence,
                        lineCount = recognition.lineCount,
                        failureReason = if (recognition.finalText.isBlank()) lastEngineFailureReason ?: "OCR_EMPTY_RESULT" else null
                    )
                    if (!saved) log("OCR_REVIEW_ENTRY_SAVE_FAILED：row=${target.rowIndex};reason=write_failed")
                }
            } finally {
                annotatedCrop?.takeIf { it !== crop && it !== bitmap && !it.isRecycled }
                    ?.let { runCatching { it.recycle() } }
            }
            val finalText = normalizeRecognizedText(recognition.finalText)
            val modelText = normalizeRecognizedText(recognition.chineseText)
            if (reuseKey != null && canCacheCropRecognition(
                    reuseKey, finalText, recognition.lineCount, recognition.tokens, recognition.textProjection
                ) && !isCompleted() && !closed
            ) {
                currentRecognition[reuseKey] = recognition
            }
            if (finalText.isNotBlank()) {
                recognized[target.rowIndex] = finalText
                qualityByRowIndex[target.rowIndex] = MomoOcrQualityPolicy.classify(finalText)
                if (recognition.tokens.isNotEmpty()) tokensByRowIndex[target.rowIndex] = recognition.tokens
                recognition.textProjection?.let { textProjectionsByRowIndex[target.rowIndex] = it }
            }
            recognition.meanConfidence?.let { confidenceByRowIndex[target.rowIndex] = it }
            if (recognition.lineCount > 0) lineCountByRowIndex[target.rowIndex] = recognition.lineCount
            // Keep the legacy archive fields stable: the multilingual recognizer writes its complete
            // output to the existing primary sample field; the legacy latin-only field stays empty.
            if (modelText.isNotBlank()) chineseRecognized[target.rowIndex] = modelText
            finalText
        } finally {
            // Early failure delivery may already have released the owned crop.
            // The full-frame bitmap remains exclusively owned by the batch worker.
            if (crop !== bitmap && !crop.isRecycled) runCatching { crop.recycle() }
        }
        recognizeNext(
            bitmap = bitmap,
            rootBounds = rootBounds,
            targets = targets,
            index = index + 1,
            recognized = recognized,
            chineseRecognized = chineseRecognized,
            latinRecognized = latinRecognized,
            qualityByRowIndex = qualityByRowIndex,
            tokensByRowIndex = tokensByRowIndex,
            textProjectionsByRowIndex = textProjectionsByRowIndex,
            confidenceByRowIndex = confidenceByRowIndex,
            lineCountByRowIndex = lineCountByRowIndex,
            captureDescription = captureDescription,
            sampleScreenshotPath = sampleScreenshotPath,
            reviewBatchId = reviewBatchId,
            cropPaths = cropPaths,
            // A valid OCR call with zero text is an EMPTY_RESULT, not an execution failure.
            failed = failed,
            batch = batch,
            requestDeadlineElapsedMs = requestDeadlineElapsedMs,
            reuseCandidates = reuseCandidates,
            currentRecognition = currentRecognition,
            observation = observation,
            log = log,
            relayOrigin = relayOrigin,
            isCompleted = isCompleted,
            isRequestCurrent = isRequestCurrent,
            onComplete = onComplete
        )
    }

    /**
     * Sends one already-cropped message body to the independently-installed OCR plugin.
     * Freedom itself does not load the OCR runtime or model files.
     */
    private fun recognizeCrop(
        crop: Bitmap,
        allowIsolatedText: Boolean,
        cropDigest: String?,
        observation: com.freedom.core.logging.OcrObservationContext?,
        requestDeadlineElapsedMs: Long,
        log: (String) -> Unit,
        relayOrigin: BusinessCycleOrigin?,
        isRequestCurrent: () -> Boolean
    ): CropRecognition {
        if (!isRequestCurrent()) return CropRecognition("", "", "", null, 0)
        val result = ocrManager.recognize(crop, observation = observation, requestDeadlineElapsedMs = requestDeadlineElapsedMs, isRequestCurrent = isRequestCurrent, diagnosticOrigin = relayOrigin)
        if (!isRequestCurrent()) return CropRecognition("", "", "", null, 0)
        val colorRegions = MomoOcrVisualSymbolGuard.detectColorRegions(
            width = crop.width,
            height = crop.height
        ) { x, y -> crop.getPixel(x, y) }
        val validConfidences = ArrayList<Float>()
        val lines = result.mapNotNull { item ->
            val text = normalizeRecognizedText(item.text)
            if (text.isBlank() || item.points.isEmpty()) return@mapNotNull null
            val points = item.points
            val left = floor(points.minOf { it.first.toDouble() }).toInt().coerceIn(0, crop.width)
            val top = floor(points.minOf { it.second.toDouble() }).toInt().coerceIn(0, crop.height)
            val right = ceil(points.maxOf { it.first.toDouble() }).toInt().coerceIn(0, crop.width)
            val bottom = ceil(points.maxOf { it.second.toDouble() }).toInt().coerceIn(0, crop.height)
            if (right <= left || bottom <= top) return@mapNotNull null
            if (item.confidence.isFinite() && item.confidence in 0f..1f) {
                validConfidences += item.confidence
            }
            // Current PaddleOCR returns line-level boxes. The visual guard therefore marks a
            // line uncertain when a colored glyph intersects it instead of guessing character
            // positions. The same result contract can be reused by future OCR plugins.
            OcrVisualLine(
                text = text,
                bounds = OcrVisualRect(left, top, right, bottom),
                symbols = emptyList()
            )
        }
        val reconciled = MomoOcrVisualSymbolGuard.reconcileWithTokens(lines, colorRegions)
        val finalText = normalizeRecognizedText(reconciled.text)
        val evidenceTokens = if (allowIsolatedText && lines.size == 1 && colorRegions.isNotEmpty() &&
            reconciled.text.length <= MAX_RECOGNIZED_TEXT_LENGTH && isRequestCurrent()
        ) isolateEdgeText(crop, reconciled, colorRegions, validConfidences.singleOrNull(), cropDigest,
            observation, requestDeadlineElapsedMs, log, relayOrigin, isRequestCurrent) else reconciled.tokens
        // Projection is separate from the existing P0 text/quality. A truncated OCR render
        // cannot prove that its tokens align with the complete captured message.
        val textProjection = reconciled.text.takeIf { it.length <= MAX_RECOGNIZED_TEXT_LENGTH }
            ?.let { MomoOcrTextProjector.extract(it, evidenceTokens) }
            ?.let { projection ->
                val usable = normalizeRecognizedText(projection.text)
                if (usable.isNotBlank() &&
                    MomoOcrQualityPolicy.classify(usable) == MessageContentQuality.VERIFIED
                ) projection.copy(text = usable) else null
            }
        val detectionBoxes = result.mapNotNull { item ->
            val text = normalizeRecognizedText(item.text)
            if (text.isBlank() || item.points.isEmpty()) return@mapNotNull null
            val points = item.points
            val left = floor(points.minOf { it.first.toDouble() }).toInt().coerceIn(0, crop.width)
            val top = floor(points.minOf { it.second.toDouble() }).toInt().coerceIn(0, crop.height)
            val right = ceil(points.maxOf { it.first.toDouble() }).toInt().coerceIn(0, crop.width)
            val bottom = ceil(points.maxOf { it.second.toDouble() }).toInt().coerceIn(0, crop.height)
            if (right <= left || bottom <= top) return@mapNotNull null
            OcrDetectionBox(text, left, top, right, bottom)
        }
        return CropRecognition(
            finalText = finalText,
            chineseText = finalText,
            latinText = "",
            meanConfidence = validConfidences.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
            lineCount = lines.size,
            detectionBoxes = detectionBoxes,
            tokens = evidenceTokens,
            textProjection = textProjection
        )
    }

    /**
     * At most two additional reads of disjoint regions of the same immutable crop, through
     * the existing OCR manager and request deadline. Color proposes the geometry, never the
     * glyph's meaning. Raw text, quality and line count remain unchanged.
     */
    private fun isolateEdgeText(
        crop: Bitmap,
        reconciled: OcrVisualReconciliation,
        colorRegions: List<OcrVisualRect>,
        wholeLineConfidence: Float?,
        cropDigest: String?,
        observation: com.freedom.core.logging.OcrObservationContext?,
        requestDeadlineElapsedMs: Long,
        log: (String) -> Unit,
        relayOrigin: BusinessCycleOrigin?,
        isRequestCurrent: () -> Boolean
    ): List<OcrContentToken> {
        val tokens = reconciled.tokens
        val text = OcrTextProjection.isolatedTextCandidate(tokens) ?: return tokens
        val marker = tokens.single { it.kind == OcrContentKind.PLACEHOLDER }
        var localExecutionFailed = false
        var contentFailure: OcrVisualReadFailure? = null
        fun unresolved(failure: OcrVisualReadFailure): List<OcrContentToken> {
            val digest = cropDigest ?: return tokens
            if (localExecutionFailed || !isRequestCurrent()) return tokens
            log("OCR_VISUAL_CONTENT_UNRESOLVED reason=$failure;freshCrop=true;eligibleText=false")
            return tokens.map { token ->
                if (token === marker) token.copy(unreadableVisualEvidence =
                    OcrUnreadableVisualEvidence(digest, failure)) else token
            }
        }
        if (MomoOcrQualityPolicy.classify(text.text) != MessageContentQuality.VERIFIED)
            return unresolved(OcrVisualReadFailure.OCR_CONTENT_UNCONFIRMED)
        val line = text.lineBounds ?: return tokens
        val region = marker.symbolBounds ?: return tokens
        // Every detected component must be covered by the same marker. Do not isolate a
        // subset of a message's visual evidence, even if its remaining crop looks clean.
        val detected = colorRegions.map { OcrContentRect(it.left, it.top, it.right, it.bottom) }
        val represented = marker.visualRegions.ifEmpty { listOf(region) }
        if (represented.size != detected.size || represented.toSet() != detected.toSet())
            return unresolved(OcrVisualReadFailure.REGION_SEPARATION_UNCONFIRMED)
        val bounds = OcrTextProjection.isolatedCropBounds(line, region, crop.width, crop.height)
            ?: return unresolved(OcrVisualReadFailure.REGION_SEPARATION_UNCONFIRMED)
        if (!isRequestCurrent()) return tokens
        fun readRegion(area: OcrContentRect, requireNoVisualColor: Boolean): OcrIsolatedTextEvidence? {
            if (!isRequestCurrent()) return null
            val kind = if (requireNoVisualColor) "PLAIN" else "VISUAL"
            val isolated = Bitmap.createBitmap(crop, area.left, area.top,
                area.right - area.left, area.bottom - area.top)
            try {
                if (requireNoVisualColor && MomoOcrVisualSymbolGuard.detectColorRegions(
                        isolated.width, isolated.height) { x, y -> isolated.getPixel(x, y) }.isNotEmpty()
                ) {
                    log("OCR_ISOLATED_TEXT_EVIDENCE outcome=REJECTED;region=$kind;reason=RESIDUAL_VISUAL_REGION")
                    contentFailure = OcrVisualReadFailure.REGION_SEPARATION_UNCONFIRMED
                    return null
                }
                if (!isRequestCurrent()) return null
                val result = runCatching { ocrManager.recognize(isolated, observation = observation,
                    requestDeadlineElapsedMs = requestDeadlineElapsedMs, isRequestCurrent = isRequestCurrent, diagnosticOrigin = relayOrigin) }
                    .getOrElse { failure ->
                        if (failure is OcrPluginException && failure.failureKind.requiresFreshOcrObservation()) throw failure
                        localExecutionFailed = true
                        log("OCR_ISOLATED_TEXT_EVIDENCE outcome=FAILED;region=$kind;reason=LOCAL_OCR_FAILED")
                        return null
                    }
                if (!isRequestCurrent()) return null
                val read = result.singleOrNull() ?: run {
                    log("OCR_ISOLATED_TEXT_EVIDENCE outcome=REJECTED;region=$kind;reason=LINE_COUNT;count=${result.size}")
                    contentFailure = OcrVisualReadFailure.OCR_CONTENT_UNCONFIRMED
                    return null
                }
                val recognized = normalizeRecognizedText(read.text)
                val rejection = when {
                    recognized.isBlank() -> "TEXT_EMPTY"
                    read.points.isEmpty() -> "GEOMETRY_MISSING"
                    !read.confidence.isFinite() ||
                        read.confidence !in OcrTextProjection.MIN_ISOLATED_TEXT_CONFIDENCE..1f -> "CONFIDENCE_UNVERIFIED"
                    read.points.any { !it.first.toDouble().isFinite() || !it.second.toDouble().isFinite() } ->
                        "GEOMETRY_NON_FINITE"
                    else -> null
                }
                if (rejection != null) {
                    contentFailure = when (rejection) {
                        "TEXT_EMPTY" -> OcrVisualReadFailure.OCR_CONTENT_UNCONFIRMED
                        "CONFIDENCE_UNVERIFIED" -> OcrVisualReadFailure.OCR_CONFIDENCE_UNVERIFIED
                        else -> OcrVisualReadFailure.OCR_GEOMETRY_UNVERIFIED
                    }
                    log("OCR_ISOLATED_TEXT_EVIDENCE outcome=REJECTED;region=$kind;reason=$rejection;" +
                        "cropWidth=${isolated.width};cropHeight=${isolated.height};confidence=${read.confidence}")
                    return null
                }
                val observed = OcrContentRect(
                    area.left + floor(read.points.minOf { it.first.toDouble() }).toInt(),
                    area.top + floor(read.points.minOf { it.second.toDouble() }).toInt(),
                    area.left + ceil(read.points.maxOf { it.first.toDouble() }).toInt(),
                    area.top + ceil(read.points.maxOf { it.second.toDouble() }).toInt()
                )
                return OcrIsolatedTextEvidence(area, observed, recognized, read.confidence)
            } finally {
                if (isolated !== crop) isolated.recycle()
            }
        }
        val plain = readRegion(bounds, requireNoVisualColor = true)
            ?: return contentFailure?.let(::unresolved) ?: tokens
        // The first OCR may read a text-bearing colored character as ordinary text.
        // Do not discard it by requiring its entire result to match the clean crop.
        // OCR independently reads the colored region; the shared domain validates both
        // crop bounds, the same confidence threshold and initial edge-label corroboration.
        if (wholeLineConfidence != null &&
            wholeLineConfidence in OcrTextProjection.MIN_ISOLATED_TEXT_CONFIDENCE..1f &&
            isRequestCurrent()
        ) {
            val visualBounds = OcrTextProjection.visualRegionCropBounds(line, region, crop.width, crop.height)
            val visual = visualBounds?.let { readRegion(it, requireNoVisualColor = false) }
            if (!isRequestCurrent()) return tokens
            if (visual != null) {
                val regional = tokens.map { token ->
                    if (token === marker) token.copy(regionalTextEvidence = OcrRegionalTextEvidence(
                        crop.width, crop.height, wholeLineConfidence, visual, plain)) else token
                }
                if (MomoOcrTextProjector.extract(reconciled.text, regional) != null) {
                    log("OCR_REGIONAL_TEXT_EVIDENCE outcome=VERIFIED;source=OCR;originalQualityUnchanged=true;" +
                        "wholeConfidence=$wholeLineConfidence;visualConfidence=${visual.confidence};plainConfidence=${plain.confidence}")
                    return regional
                }
                log("OCR_REGIONAL_TEXT_EVIDENCE outcome=REJECTED;reason=REGION_GEOMETRY_OR_EDGE_LABEL_UNCONFIRMED")
            }
        }
        // Preserve the existing exact-match independent plain-text path. An unknown
        // colored region is still not a verified word, and a mismatch never grants it.
        if (plain.recognizedText != normalizeRecognizedText(text.text)) {
            log("OCR_ISOLATED_TEXT_EVIDENCE outcome=REJECTED;region=PLAIN;reason=TEXT_MISMATCH")
            return unresolved(contentFailure ?: OcrVisualReadFailure.OCR_TEXT_CONFLICT)
        }
        val updated = tokens.map { token ->
            if (token === text) token.copy(isolatedTextEvidence = plain) else token
        }
        if (MomoOcrTextProjector.extract(reconciled.text, updated) == null) {
            log("OCR_ISOLATED_TEXT_EVIDENCE outcome=REJECTED;reason=GEOMETRY_OR_PROJECTION")
            return unresolved(OcrVisualReadFailure.OCR_PROJECTION_CONFLICT)
        }
        log("OCR_ISOLATED_TEXT_EVIDENCE outcome=VERIFIED;originalQualityUnchanged=true;visualRegions=${represented.size}")
        return updated
    }

    private fun createAnnotatedCrop(source: Bitmap, boxes: List<OcrDetectionBox>): Bitmap? {
        val annotated = source.copy(Bitmap.Config.ARGB_8888, true) ?: return null
        try {
            val canvas = Canvas(annotated)
            val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(38, 166, 91)
                style = Paint.Style.STROKE
                strokeWidth = (source.width * 0.006f).coerceIn(2f, 6f)
            }
            val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(38, 166, 91)
                style = Paint.Style.FILL
                textSize = (source.width * 0.035f).coerceIn(14f, 28f)
                setShadowLayer(2f, 1f, 1f, Color.WHITE)
            }
            boxes.forEachIndexed { index, box ->
                canvas.drawRect(RectF(box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat()), outline)
                val labelText = "${index + 1}. ${box.text.take(64)}"
                val textY = (box.top - 4f).coerceAtLeast(label.textSize)
                canvas.drawText(labelText, box.left.toFloat(), textY, label)
            }
            return annotated
        } catch (failure: Throwable) {
            if (annotated !== source && !annotated.isRecycled) annotated.recycle()
            throw failure
        }
    }

    private fun normalizeRecognizedText(value: String): String = value
        .replace('\u00A0', ' ')
        .replace(Regex("[\\t ]+"), " ")
        .replace(Regex(" *\\n *"), "\n")
        .trim()
        .take(MAX_RECOGNIZED_TEXT_LENGTH)

    fun invalidateRecognitionReuse() {
        recognitionReuse.invalidate()
    }

    override fun close() {
        closed = true
        recognitionReuse.close()
        // 这是进程级共享管理器：关闭当前 Momo 采集器只撤销日志订阅并安排空闲释放，
        // 不立即解绑启动预检刚建立、其他采集批次仍可复用的 Binder 连接。
        ocrDiagnosticSubscription.close()
        ocrManager.releaseWhenIdle()
        executor.shutdown()
    }

    companion object {
        internal fun canRetainRecognitionBatch(batch: ChatMessageBatch): Boolean {
            val session = batch.windowSessionKey
            return !batch.truncated && batch.coordinateSpaceReliable &&
                !session.isNullOrBlank() && !session.endsWith("conversation=unknown") &&
                batch.ocrTargets.size in 1..MAX_TARGETS_PER_BATCH
        }

        internal fun canReusePreviousRecognitionBatch(
            batch: ChatMessageBatch,
            previousWindowSessionKey: String,
            previousCapturedAtMillis: Long
        ): Boolean = canRetainRecognitionBatch(batch) &&
            batch.windowSessionKey == previousWindowSessionKey &&
            batch.capturedAtMillis >= previousCapturedAtMillis &&
            batch.capturedAtMillis - previousCapturedAtMillis in 0L..OCR_BATCH_TIMEOUT_MS

        /**
         * Cache recognition evidence, never message admission. Only incoming single-line
         * visual placeholders with independently proved text extend the original verified path.
         * Re-derive the projection using the existing evidence rules; keep raw quality ambiguous.
         */
        internal fun canCacheCropRecognition(
            key: CropReuseKey,
            finalText: String,
            lineCount: Int,
            tokens: List<OcrContentToken>,
            projection: OcrTextProjection?
        ): Boolean {
            if (finalText.isBlank() || lineCount <= 0 ||
                (!key.bodyOwnershipConfirmed && MomoChatUiTextFilter.isNonMessageUiText(finalText))
            ) return false
            val quality = MomoOcrQualityPolicy.classify(finalText)
            if (quality == MessageContentQuality.VERIFIED) return true
            if (key.outgoingTarget != null || quality != MessageContentQuality.AMBIGUOUS ||
                lineCount != 1 || projection == null ||
                projection.status != OcrTextProjectionStatus.PARTIAL
            ) return false
            val text = OcrTextProjection.isolatedTextCandidate(tokens) ?: return false
            if (text.isolatedTextEvidence == null) return false
            return MomoOcrTextProjector.extract(finalText, tokens) == projection
        }

        internal fun incomingCropReuseKey(
            batch: ChatMessageBatch,
            target: ChatMessageOcrTarget,
            cropPng: ByteArray
        ): CropReuseKey? = cropReuseKey(batch, target, cropPng, ChatMessageDirection.INCOMING)

        internal fun outgoingBaselineCropReuseKey(
            batch: ChatMessageBatch,
            target: ChatMessageOcrTarget,
            cropPng: ByteArray
        ): CropReuseKey? = cropReuseKey(batch, target, cropPng, ChatMessageDirection.OUTGOING)

        internal fun canReuseConfirmedOutgoingBaseline(
            confirmedObservationId: String?,
            cachedObservationId: String?,
            currentStructureSignature: String,
            cachedStructureSignature: String?
        ): Boolean = !confirmedObservationId.isNullOrBlank() &&
            confirmedObservationId == cachedObservationId &&
            currentStructureSignature.isNotBlank() &&
            currentStructureSignature == cachedStructureSignature

        private fun cropReuseKey(
            batch: ChatMessageBatch,
            target: ChatMessageOcrTarget,
            cropPng: ByteArray,
            direction: ChatMessageDirection
        ): CropReuseKey? {
            val session = batch.windowSessionKey?.takeIf {
                it.isNotBlank() && !it.endsWith("conversation=unknown")
            } ?: return null
            val signature = target.structureSignature?.takeIf { it.isNotBlank() } ?: return null
            if (batch.truncated || !batch.coordinateSpaceReliable || !target.isMessageTextTarget ||
                target.explicitDirectionHint != direction ||
                target.identityDirectionHint != direction || cropPng.isEmpty() ||
                (direction == ChatMessageDirection.OUTGOING && batch.windowSnapshotSignature.isBlank())
            ) return null
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(cropPng)
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val outgoingTarget = target.takeIf { direction == ChatMessageDirection.OUTGOING }
            return CropReuseKey(session, outgoingTarget?.rowIndex, signature, target.timeHint, digest,
                outgoingTarget = outgoingTarget, bodyOwnershipConfirmed = target.bodyOwnershipConfirmed)
        }

        private val PROCESS_BATCH_ADMISSION = OcrBatchAdmissionGate()
        const val MAX_TARGETS_PER_BATCH = 20
        const val MAX_RECOGNIZED_TEXT_LENGTH = 4_000
        const val OCR_BATCH_TIMEOUT_MS = OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS
    }
}
