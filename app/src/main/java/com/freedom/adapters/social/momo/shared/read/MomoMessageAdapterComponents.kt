package com.freedom.adapters.social.momo.shared.read

import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.domain.message.ChatMessageBatch

import com.freedom.BuildConfig
import android.os.SystemClock
import com.freedom.adapters.accessibility.android.MonitorOverlay
import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel
import com.freedom.features.aireply.domain.message.MessageReadStatus

import android.content.Context
import com.freedom.adapters.accessibility.android.AndroidActiveWindowRootAccess
import com.freedom.adapters.accessibility.android.AndroidScreenshotCapture
import com.freedom.adapters.social.momo.MomoChatSessionSampleStore
import com.freedom.features.aireply.application.message.ChatMessageParser
import com.freedom.core.logging.BusinessCycleOrigin
import com.freedom.application.ports.RunDiagnosticsPort
import com.freedom.application.ports.OcrReviewRepository

/** Message parsing and OCR execution components. OCR remains lazy until a batch needs it. */
internal class MomoMessageAdapterComponents(
    private val context: Context,
    private val rootAccess: AndroidActiveWindowRootAccess,
    private val targetPackage: String,
    private val screenshotCapture: AndroidScreenshotCapture?,
    private val sampleStore: MomoChatSessionSampleStore,
    ocrReviewRepository: OcrReviewRepository,
    onLog: (String) -> Unit,
    onEvidence: (String, String, String, String?, Long) -> Unit = { _, _, _, _, _ -> },
    private val diagnostics: RunDiagnosticsPort,
    private val onScopedLog: (BusinessCycleOrigin?, String) -> Unit = { _, message -> onLog(message) },
    private val accessibilityGateway: com.freedom.core.accessibility.api.AccessibilityGateway,
    private val captureOcrTaskLease: () -> com.freedom.core.runtime.TaskLease?
) {
    val reader = MomoChatMessageReader(
        rootAccess = rootAccess,
        targetPackage = targetPackage,
        parser = ChatMessageParser()
    )
    val ocrProcessorDelegate = lazy(LazyThreadSafetyMode.NONE) {
        MomoChatMessageOcrProcessor(
            context,
            screenshotCapture,
            sampleStore,
            ocrReviewRepository,
            onLog,
            onEvidence,
            diagnostics,
            onScopedLog
        )
    }
    val ocrProcessor by ocrProcessorDelegate
    private val observedPageTrees = java.util.concurrent.atomic.AtomicReference<List<ObservedPageTree>>(emptyList())
    private data class ObservedPageTree(
        val page: java.lang.ref.WeakReference<com.freedom.features.aireply.ports.ChatPageSnapshot>,
        val runId: String,
        val lease: com.freedom.core.runtime.TaskLease,
        val tree: com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
    )
    fun observePageTree(page: com.freedom.features.aireply.ports.ChatPageSnapshot,
        tree: com.freedom.core.accessibility.api.AccessibilityTreeSnapshot?, runId: String?,
        lease: com.freedom.core.runtime.TaskLease?) {
        runCatching {
            val window = page.messageListTarget?.window
            if (runId != null && lease != null && page.pageKind == com.freedom.features.aireply.ports.ChatPageKind.CHAT_DETAIL_CANDIDATE &&
                window != null && tree != null && tree.window == window &&
                tree.textCapture == com.freedom.core.accessibility.api.NodeTextCapture.NONE &&
                tree.nodes.size in 1..480 && tree.capturedAtEpochMs > 0L &&
                diagnostics.activeRunId() == runId && captureOcrTaskLease() == lease &&
                accessibilityGateway.isWindowCurrent(window)) {
                val candidate = ObservedPageTree(java.lang.ref.WeakReference(page), runId, lease, tree)
                observedPageTrees.updateAndGet { old ->
                    (old.filter { it.page.get() != null && it.runId == runId && it.lease == lease &&
                        it.tree.window == window && tree.capturedAtEpochMs - it.tree.capturedAtEpochMs in 0L..5_000L } + candidate).takeLast(3)
                }
            } else observedPageTrees.set(emptyList())
        }
    }
    private fun sourceTreeFor(page: com.freedom.features.aireply.ports.ChatPageSnapshot): Pair<ObservedPageTree?, Int> {
        val candidates = observedPageTrees.getAndSet(emptyList())
        return candidates.firstOrNull { it.page.get() === page } to candidates.size
    }
    fun invalidateRecognitionReuse() {
        observedPageTrees.set(emptyList())
        if (ocrProcessorDelegate.isInitialized()) ocrProcessor.invalidateRecognitionReuse()
    }
    fun close() {
        observedPageTrees.set(emptyList())
        if (ocrProcessorDelegate.isInitialized()) runCatching { ocrProcessor.close() }
    }
    fun readRecentMessagesWithOcr(
        page: ChatPageSnapshot,
        limit: Int,
        reuseVerifiedIncoming: Boolean,
        isRequestCurrent: () -> Boolean,
        confirmedBaselineObservationId: String?,
        onResult: (ChatMessageBatch) -> Unit
    ) {
        val expectedWindow = page.messageListTarget?.window
        // Consume only an exact original page candidate; never fall back to another
        // page simply because its window, fingerprint or title is similar.
        val (sourcePageTree, sourcePageTreesCount) = sourceTreeFor(page)
        // Capture the original authority's identity for evidence only, not for granting writes.
        val diagnosticRunId = diagnostics.activeRunId()
        val diagnosticLease = captureOcrTaskLease()
        val cycleOrigin = runCatching {
            diagnostics.captureBusinessCycleOrigin(diagnosticLease?.taskId, diagnosticLease?.runGeneration)
        }.getOrNull()?.takeIf { it.runId == diagnosticRunId }
        fun recordReadEvidence(input: RunDiagnosticInput) {
            val runId = diagnosticRunId ?: return
            runCatching {
                diagnostics.recordInputForRun(runId, input.copy(
                    taskId = diagnosticLease?.taskId, requestGeneration = diagnosticLease?.runGeneration,
                    cycleOrigin = cycleOrigin
                ), allowDedup = false)
            }
        }
        fun logRead(message: String) { runCatching { onScopedLog(cycleOrigin, message) } }
        recordReadEvidence(RunDiagnosticInput(
            eventType = "CHAT_MESSAGE_READ_REQUEST",
            level = RunLogLevel.INFO,
            category = RunLogCategory.DATA_QUALITY,
            component = "MomoSocialAdapter",
            message = "聊天消息读取请求进入适配器",
            windowId = expectedWindow?.windowId,
            packageName = page.packageName,
            activityClass = page.activityClass,
            pageGeneration = expectedWindow?.generation,
            currentState = "READ_REQUESTED",
            result = "REQUEST_RECEIVED",
            inputOrigin = "CHAT_PAGE_OBSERVATION"
        ))
        // Read-only live root identity, not a new page recognizer or a full tree traversal.
        // Once an observation is lost, the old screenshot may never become current again.
        val isCurrent = retainOcrReadValidity {
            isRequestCurrent() && expectedWindow != null && expectedWindow.windowId >= 0 &&
                rootAccess.withActiveTargetRoot { _, current ->
                    current.packageName == expectedWindow.packageName &&
                        current.windowId == expectedWindow.windowId &&
                        current.generation == expectedWindow.generation
                } == true && isRequestCurrent()
        }
        fun staleBatch() = ChatMessageBatch(
            status = MessageReadStatus.WINDOW_STALE,
            windowSessionKey = null,
            messages = emptyList(),
            scannedRowCount = 0,
            candidateRowCount = 0,
            truncated = false,
            capturedAtMillis = System.currentTimeMillis(),
            messageListUnavailableReason = "OCR_READ_INVALIDATED"
        )
        // Hide the monitor before the structural node read, not only before the screenshot.
        // The nested screenshot lease in AndroidAccessibilityGateway keeps the same hidden
        // state through capture/OCR; reference counting prevents either layer restoring early.
        MonitorOverlay.acquireObservationVisibility(context) { observationLease ->
            val resultDelivered = java.util.concurrent.atomic.AtomicBoolean(false)
            val deliver: (ChatMessageBatch) -> Unit = { batch ->
                if (resultDelivered.compareAndSet(false, true)) {
                    try {
                        onResult(if (isCurrent()) batch else staleBatch())
                    } catch (_: Exception) {
                        logRead("AI 模式消息读取结果回调异常；监控悬浮窗已安排恢复")
                    } finally {
                        observationLease.close()
                    }
                }
            }

            if (!isCurrent()) {
                logRead("OCR_BATCH_INVALIDATED stage=BEFORE_STRUCTURE;nextRequest=false")
                deliver(staleBatch())
                return@acquireObservationVisibility
            }
            val structuralBatch = try {
                reader.readRecentMessages(page, limit)
            } catch (_: Exception) {
                invalidateRecognitionReuse()
                deliver(
                    ChatMessageBatch(
                        status = com.freedom.features.aireply.domain.message.MessageReadStatus.READ_FAILED,
                        windowSessionKey = null,
                        messages = emptyList(),
                        scannedRowCount = 0,
                        candidateRowCount = 0,
                        truncated = false,
                        capturedAtMillis = System.currentTimeMillis(),
                        messageListUnavailableReason = "消息结构读取异常（异常详情已隐藏）"
                    )
                )
                return@acquireObservationVisibility
            }

            val formalBodyRows = reader.formalBodyRowCount(structuralBatch)
            val structuralReason = when {
                structuralBatch.status == MessageReadStatus.WINDOW_STALE -> "WINDOW_STALE"
                structuralBatch.status != MessageReadStatus.SUCCESS &&
                    structuralBatch.status != MessageReadStatus.DIRECTION_UNKNOWN -> structuralBatch.status.name
                structuralBatch.ocrTargets.isEmpty() -> "NO_FORMAL_OCR_TARGET"
                else -> "STRUCTURAL_READ_READY"
            }
            recordReadEvidence(RunDiagnosticInput(
                eventType = "CHAT_MESSAGE_STRUCTURE_READ",
                level = RunLogLevel.INFO,
                category = RunLogCategory.DATA_QUALITY,
                component = "MomoChatMessageReader",
                message = "聊天消息结构读取完成；不含消息正文",
                windowId = expectedWindow?.windowId,
                packageName = page.packageName,
                activityClass = page.activityClass,
                pageGeneration = expectedWindow?.generation,
                currentState = structuralBatch.status.name,
                result = structuralReason,
                reason = structuralBatch.messageListUnavailableReason,
                inputOriginEvidence = "r=${structuralBatch.scannedRowCount};c=${structuralBatch.candidateRowCount};b=$formalBodyRows;o=${structuralBatch.ocrTargets.size};t=${structuralBatch.textEvidenceNodeCount};u=${structuralBatch.unexposedMessageTextViewCount}"
            ))
            logRead("AI 正文容器读取：扫描行=${structuralBatch.scannedRowCount}；正式正文行=$formalBodyRows；正文OCR=${structuralBatch.ocrTargets.size}；仅采集正式文本容器，不分类卡片")
            if (structuralBatch.ocrTargets.isEmpty()) {
                invalidateRecognitionReuse()
                deliver(structuralBatch)
                return@acquireObservationVisibility
            }

            val ocrStartedAt = SystemClock.elapsedRealtime()
            recordReadEvidence(RunDiagnosticInput(
                eventType = "CHAT_MESSAGE_OCR_REQUEST",
                level = RunLogLevel.INFO,
                category = RunLogCategory.DATA_QUALITY,
                component = "MomoChatMessageOcrProcessor",
                message = "OCR 请求已提交；不含消息正文",
                windowId = expectedWindow?.windowId,
                packageName = page.packageName,
                activityClass = page.activityClass,
                pageGeneration = expectedWindow?.generation,
                currentState = "OCR_REQUESTED",
                result = "TARGETS_AVAILABLE",
                inputOriginEvidence = "targets=${structuralBatch.ocrTargets.size}"
            ))
            val observation = if (diagnosticRunId != null && diagnosticLease != null &&
                expectedWindow != null && diagnostics.activeRunId() == diagnosticRunId &&
                captureOcrTaskLease() == diagnosticLease
            ) com.freedom.core.logging.OcrObservationContext(
                diagnosticRunId, diagnosticLease.taskId, diagnosticLease.runGeneration, expectedWindow,
                java.security.MessageDigest.getInstance("SHA-256")
                    .digest(structuralBatch.effectiveObservationBatchId.toByteArray(Charsets.UTF_8))
                    .joinToString("") { "%02x".format(it) }.take(32),
                cycleOrigin = cycleOrigin
            ) else null
            runCatching {
                if (observation != null) {
                    val missing = when {
                        sourcePageTree == null && sourcePageTreesCount == 0 -> "SOURCE_NODE_CANDIDATE_ABSENT"
                        sourcePageTree == null -> "SOURCE_PAGE_OBJECT_MISMATCH"
                        sourcePageTree.runId != diagnosticRunId || sourcePageTree.lease != diagnosticLease ->
                            "SOURCE_RUN_OR_LEASE_MISMATCH"
                        sourcePageTree.tree.window != observation.window ||
                            sourcePageTree.tree.windowId != observation.window.windowId ->
                            "SOURCE_WINDOW_MISMATCH"
                        sourcePageTree.tree.capturedAtEpochMs <= 0L ||
                            structuralBatch.capturedAtMillis - sourcePageTree.tree.capturedAtEpochMs !in 0L..5_000L ->
                            "SOURCE_CAPTURE_TIME_OUTSIDE_WINDOW"
                        !isRequestCurrent() || !accessibilityGateway.isWindowCurrent(observation.window) ||
                            diagnostics.activeRunId() != diagnosticRunId ||
                            captureOcrTaskLease() != diagnosticLease -> "SOURCE_CONTEXT_INVALIDATED"
                        else -> null
                    }
                    if (missing == null && sourcePageTree != null) {
                        diagnostics.recordOcrSourceTree(observation, sourcePageTree.tree)
                    } else {
                        diagnostics.recordInputForRun(observation.runId, observation.input(
                            "OCR_SOURCE_NODE_EVIDENCE", RunLogLevel.INFO, "MomoSocialAdapter",
                            "Verified OCR source node tree unavailable"
                        ).copy(result = "MISSING", reason = missing ?: "SOURCE_NODE_CANDIDATE_ABSENT",
                            evidenceMissingReason = missing ?: "SOURCE_NODE_CANDIDATE_ABSENT",
                            capturedAtEpochMs = sourcePageTree?.tree?.capturedAtEpochMs,
                            inputOriginEvidence = "candidateCount=$sourcePageTreesCount;exactObject=${sourcePageTree != null};batchCapturedAt=${structuralBatch.capturedAtMillis}"))
                    }
                } else if (diagnosticRunId != null) {
                    diagnostics.recordInputForRun(diagnosticRunId, com.freedom.core.logging.RunDiagnosticInput(
                        eventType = "OCR_SOURCE_NODE_EVIDENCE", level = RunLogLevel.INFO,
                        category = RunLogCategory.COLLECTION, component = "MomoSocialAdapter",
                        message = "OCR source association unavailable: incomplete context",
                        taskId = diagnosticLease?.taskId, requestGeneration = diagnosticLease?.runGeneration,
                        cycleOrigin = cycleOrigin,
                        result = "MISSING", reason = "SOURCE_OCR_CONTEXT_UNAVAILABLE",
                        evidenceMissingReason = "SOURCE_OCR_CONTEXT_UNAVAILABLE"
                    ))
                }
            }
            try {
                ocrProcessor.recognize(
                    batch = structuralBatch,
                    observation = observation,
                    diagnosticRunId = diagnosticRunId,
                    cycleLog = ::logRead,
                    expectedPackage = page.packageName,
                    expectedActivity = page.activityClass,
                    reuseVerifiedIncoming = reuseVerifiedIncoming,
                    confirmedBaselineObservationId = confirmedBaselineObservationId,
                    isRequestCurrent = isCurrent
                ) { ocrResult ->
                    if (ocrResult.invalidated || !isCurrent()) {
                        recordReadEvidence(RunDiagnosticInput(
                            eventType = "CHAT_MESSAGE_OCR_RESULT",
                            level = RunLogLevel.INFO,
                            category = RunLogCategory.DATA_QUALITY,
                            component = "MomoChatMessageOcrProcessor",
                            message = "OCR 回调因页面证据失效被拒绝",
                            windowId = expectedWindow?.windowId,
                            packageName = page.packageName,
                            activityClass = page.activityClass,
                            pageGeneration = expectedWindow?.generation,
                            currentState = "INVALIDATED",
                            result = "STALE_RESULT_REJECTED",
                            reason = "WINDOW_OR_TASK_LEASE_CHANGED",
                            inputOriginEvidence = "t=${structuralBatch.ocrTargets.size};r=${ocrResult.textByRowIndex.size};invalid=${ocrResult.invalidated}"
                        ))
                        deliver(staleBatch())
                        return@recognize
                    }
                    if (ocrResult.admissionDeferred) {
                        // The worker gate belongs to actual worker exit, not caller timeout.
                        // Never merge this as an empty OCR result or charge failure counters.
                        deliver(structuralBatch.copy(ocrAdmissionDeferred = true))
                        return@recognize
                    }
                    if (ocrResult.disposition == MomoChatOcrDisposition.CANCELLED) {
                        deliver(structuralBatch.copy(
                            status = MomoChatMessageReadStatusPolicy.afterOcrException(),
                            ocrAttempted = true,
                            ocrAttemptedTargetCount = ocrResult.attemptedTargetCount,
                            ocrFailedTargetCount = ocrResult.failedTargetCount,
                            ocrFailureReason = ocrResult.failureReason ?: "OCR 请求已取消",
                            ocrRetryableFailure = false,
                            ocrDebugTextByRowIndex = if (BuildConfig.DEBUG && BuildConfig.OCR_RESULT_DEBUG_LOGGING) emptyMap() else null,
                            ocrDebugChineseTextByRowIndex = if (BuildConfig.DEBUG && BuildConfig.OCR_RESULT_DEBUG_LOGGING) emptyMap() else null,
                            ocrDebugLatinTextByRowIndex = if (BuildConfig.DEBUG && BuildConfig.OCR_RESULT_DEBUG_LOGGING) emptyMap() else null
                        ))
                        return@recognize
                    }
                    val resultBatch = try {
                        val mergedBatch = reader.applyOcrResults(structuralBatch, ocrResult, limit)
                        // Raw recognized text is carried only to the runtime's post-window-validation
                        // diagnostic path. It is never added to the normal message summary/toString.
                        if (BuildConfig.DEBUG && BuildConfig.OCR_RESULT_DEBUG_LOGGING) {
                            mergedBatch.copy(
                                ocrDebugTextByRowIndex = ocrResult.textByRowIndex.toMap(),
                                ocrDebugChineseTextByRowIndex = ocrResult.chineseTextByRowIndex.toMap(),
                                ocrDebugLatinTextByRowIndex = ocrResult.latinTextByRowIndex.toMap()
                            )
                        } else {
                            mergedBatch
                        }
                    } catch (_: Exception) {
                        structuralBatch.copy(
                            status = MomoChatMessageReadStatusPolicy.afterOcrException(),
                            ocrAttempted = true,
                            ocrAttemptedTargetCount = structuralBatch.ocrTargets.size,
                            ocrFailedTargetCount = structuralBatch.ocrTargets.size,
                            ocrFailureReason = "本地 OCR 结果合并失败（异常详情已隐藏）",
                            ocrDebugTextByRowIndex = if (BuildConfig.DEBUG && BuildConfig.OCR_RESULT_DEBUG_LOGGING) emptyMap() else null,
                            ocrDebugChineseTextByRowIndex = if (BuildConfig.DEBUG && BuildConfig.OCR_RESULT_DEBUG_LOGGING) emptyMap() else null,
                            ocrDebugLatinTextByRowIndex = if (BuildConfig.DEBUG && BuildConfig.OCR_RESULT_DEBUG_LOGGING) emptyMap() else null
                        )
                    }
                    recordReadEvidence(RunDiagnosticInput(
                        eventType = "CHAT_MESSAGE_OCR_RESULT",
                        level = RunLogLevel.INFO,
                        category = RunLogCategory.DATA_QUALITY,
                        component = "MomoChatMessageOcrProcessor",
                        message = "OCR 回调处理完成；不含识别文本",
                        windowId = expectedWindow?.windowId,
                        packageName = page.packageName,
                        activityClass = page.activityClass,
                        pageGeneration = expectedWindow?.generation,
                        currentState = resultBatch.status.name,
                        result = when (ocrResult.disposition) {
                            MomoChatOcrDisposition.SUCCESS -> "OCR_TEXT_RECOGNIZED"
                            MomoChatOcrDisposition.EMPTY_RESULT -> "OCR_EMPTY_RESULT"
                            MomoChatOcrDisposition.PARTIAL_FAILURE -> "OCR_PARTIAL_FAILURE"
                            MomoChatOcrDisposition.FAILED -> "OCR_EXECUTION_FAILED"
                            MomoChatOcrDisposition.CANCELLED -> "OCR_CANCELLED"
                            MomoChatOcrDisposition.INVALIDATED -> "OCR_INVALIDATED"
                            MomoChatOcrDisposition.RETRYABLE_FAILURE -> "OCR_RECOVERY_REQUIRED"
                            MomoChatOcrDisposition.BUSY_DEFERRED -> "OCR_ADMISSION_DEFERRED"
                        },
                        reason = ocrResult.failureReason,
                        inputOriginEvidence = "t=${structuralBatch.ocrTargets.size};a=${ocrResult.attemptedTargetCount};r=${ocrResult.textByRowIndex.values.count(String::isNotBlank)};f=${ocrResult.failedTargetCount};ms=${SystemClock.elapsedRealtime() - ocrStartedAt}"
                    ))
                    deliver(resultBatch)
                }
            } catch (_: Exception) {
                deliver(
                    structuralBatch.copy(
                        status = MomoChatMessageReadStatusPolicy.afterOcrException(),
                        ocrAttempted = true,
                        ocrAttemptedTargetCount = structuralBatch.ocrTargets.size,
                        ocrFailedTargetCount = structuralBatch.ocrTargets.size,
                        ocrFailureReason = "本地 OCR 初始化或执行失败",
                        ocrDebugTextByRowIndex = if (BuildConfig.DEBUG && BuildConfig.OCR_RESULT_DEBUG_LOGGING) emptyMap() else null,
                        ocrDebugChineseTextByRowIndex = if (BuildConfig.DEBUG && BuildConfig.OCR_RESULT_DEBUG_LOGGING) emptyMap() else null,
                        ocrDebugLatinTextByRowIndex = if (BuildConfig.DEBUG && BuildConfig.OCR_RESULT_DEBUG_LOGGING) emptyMap() else null
                    )
                )
            }
        }
    }


}
