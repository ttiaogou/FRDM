package com.freedom.transactions.message

import com.freedom.runtimelog.RuntimeLog


import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import com.freedom.transactions.page.activeBounds
import com.freedom.ai.api.*
import com.freedom.conversation.api.*
import com.freedom.gesture.api.*
import com.freedom.input.api.TextInput
import com.freedom.input.api.InputStatus
import com.freedom.message.api.*
import com.freedom.ocr.OcrRecognition
import java.util.UUID
import com.freedom.transactions.screenshot.captureNative
import kotlin.random.Random

interface MessageTarget {
    val scope: ConversationScope

    /** The selected conversation as a safe message target, not just page structure. */
    fun matches(page: AccessibilityNodeInfo): Boolean

}

class MessageRequest(
    val taskId: String,
    val includeHistory: Boolean,
    val inputComparison: Boolean = false
)

enum class MessageOutcome {
    SENT,
    ALREADY_COMPLETED,
    NO_REPLY,
    FAILED,
    RETRYABLE,
    CANCELLED,
    SEND_UNKNOWN,
    HISTORICAL_SEND_UNKNOWN,
    IDENTITY_UNAVAILABLE
}

/** Map collected message rows without truncating their ordered evidence. */
internal fun bindObservation(
    observed: MessageObservation,
    batch: String,
    at: Long
): List<MessageEvidence> {
    return observed.rows.map { row ->
        MessageEvidence(
            batch, row.rowIndex, row.visualIdentity, row.contentRevision, null,
            Direction.valueOf(row.direction.name), row.directionEvidence.name, Kind.valueOf(row.kind.name),
            when (row.quality) {
                ContentQuality.VERIFIED -> Quality.VERIFIED
                ContentQuality.NOT_TEXT -> Quality.NOT_TEXT
                ContentQuality.AMBIGUOUS -> Quality.PARTIAL
                ContentQuality.UNEXPOSED -> Quality.UNRESOLVED
            },
            row.rawText, row.textProjection, at, null,
            ProjectionCoverage.valueOf(row.projectionStatus.name), row.projectionConfidence
        )
    }
}

/** Select known incoming messages after the last known outgoing message.
 * Unknown direction affects only that row. Null means no incoming row was
 * identified in a tail containing unknown direction. */
internal fun currentReplyRange(rows: List<MessageEvidence>): List<MessageEvidence>? {
    val boundary = rows.indexOfLast { it.direction == Direction.OUTGOING }
    val tail = rows.drop(boundary + 1)
    val incoming = tail.filter { it.direction == Direction.INCOMING && it.kind != Kind.SYSTEM }
    return incoming.takeUnless { it.isEmpty() && tail.any { row -> row.direction == Direction.UNKNOWN } }
}

/** Same-page visit. The direct caller supplies a task and its actual stop condition. */
interface MessageTransaction {
    fun execute(request: MessageRequest, admittedPage: AccessibilityNodeInfo? = null): MessageOutcome
}

fun createMessageTransaction(
    service: AccessibilityService,
    gestureTool: GestureApi,
    input: TextInput,
    ai: AiReplyGenerator,
    data: ConversationReplies,
    ocr: OcrRecognition,
    target: MessageTarget
): MessageTransaction = MessageTransactionImpl(service, gestureTool, input, ai, data, ocr, target)

internal class MessageTransactionImpl(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val input: TextInput,
    private val ai: AiReplyGenerator,
    private val data: ConversationReplies,
    private val ocr: OcrRecognition,
    private val target: MessageTarget
) : MessageTransaction {
    private val scope = target.scope




    private class Frame(
        val latest: LatestObservation,
        val observation: MessageObservation,
        val currentRange: List<MessageEvidence>?
    ) {
        val rows get() = latest.rows
        val context get() = latest.context
        val existingContact get() = latest.existingContact
        val replyRows get() = latest.replyRows
        val replyTargets get() = latest.replyTargets
        val replySettled get() = latest.replySettled
    }

    private fun active() = !Thread.currentThread().isInterrupted

    // Only the current synchronous decision owns a root. Older Frame values
    // contribute detached alignment and OCR evidence, never another node read.
    private var currentRoot: AccessibilityNodeInfo? = null

    @Suppress("DEPRECATION")
    private fun releaseRoot() {
        val root = currentRoot
        currentRoot = null
        root?.recycle()
    }

    @Suppress("DEPRECATION")
    private fun readRoot(): AccessibilityNodeInfo? {
        releaseRoot()
        if (!active()) return null
        return service.rootInActiveWindow?.also { currentRoot = it }
    }

    /** Capture pixels for OCR candidates without re-parsing acquired message facts. */
    @Suppress("DEPRECATION")
    private fun observeMessages(
        page: AccessibilityNodeInfo
    ): MessageObservation {
        val native = MessageParser.parse(page, requireLatest = true)
        val candidates = MessageParser.ocrCandidates(native)
        if (candidates.isEmpty())
            return native
        fun complete(image: Bitmap?, source: Rect) =
            MessageParser.complete(native, candidates, image, source, ocr)
        val window = page.window ?: return complete(null, Rect())
        val windowBounds = try { Rect().also { window.getBoundsInScreen(it) } }
        finally { window.recycle() }
        if (windowBounds.isEmpty) return complete(null, windowBounds)
        val windowId = page.windowId
        if (Build.VERSION.SDK_INT < 30) return complete(null, windowBounds)
        return captureNative(service, windowId, windowBounds,
            { Build.VERSION.SDK_INT >= 34 || activeBounds(page) == windowBounds },
            { 2_000L }, { source, _ -> complete(null, source) },
            { complete(null, windowBounds) },
            { _ -> complete(null, windowBounds) }
        ) { bitmap, source, _ ->
            val pixels = if (bitmap.config == Bitmap.Config.HARDWARE)
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
                    ?: return@captureNative complete(null, source) else bitmap
            try { complete(pixels, source) }
            finally { if (pixels !== bitmap) pixels.recycle() }
        }
    }


    private fun frame(
        taskId: String,
        freshIntake: Boolean,
        observed: MessageObservation
    ): Frame? {
        val raw = bindObservation(observed, UUID.randomUUID().toString(), System.currentTimeMillis())
        val currentRange = if (freshIntake) currentReplyRange(raw) else null
        val evidence = data.reconcileLatest(scope, raw,
            replyRowIndices = currentRange?.mapTo(HashSet()) { it.rowIndex },
            replyRequested = true,
            replyTaskId = taskId)
        if (evidence == null) {
            RuntimeLog.fault("消息", "采集未完成", "FRAME_ALIGNMENT_REJECTED", service)
            releaseRoot()
            return null
        }
        return Frame(evidence, observed, currentRange)
    }

    private fun enterDraft(text: String): com.freedom.input.api.InputResult? {
        val inputPage = readRoot()
        val editor = inputPage?.takeIf { target.matches(it) }
            ?.let(MomoComposer::resolveEditor)
        if (editor == null) {
            if (!active()) throw InterruptedException()
            RuntimeLog.fault("消息", "输入目标", "INPUT_CONTROL_UNAVAILABLE", service)
            return null
        }
        return try {
            RuntimeLog.normal("消息", "输入目标", "输入控件已识别")
            input.enter(editor, text).also { result ->
                val inputFact = "${result.status}; confirmed=${result.confirmedUtf16Length}" +
                    (result.detail?.let { "; detail=$it" } ?: "")
                if (result.status == InputStatus.COMPLETE || result.status == InputStatus.CANCELLED)
                    RuntimeLog.normal("文本输入", "输入结果", inputFact)
                else RuntimeLog.fault("文本输入", "输入结果", inputFact, service)
            }
        } finally { editor.recycle() }
    }

    private fun compareInput(request: MessageRequest, admittedPage: AccessibilityNodeInfo?): MessageOutcome {
        val text = "这是用于输入对照的固定测试文本。今天记录一组普通文字，检查每一段是否能够连续写入，直到最后一个字符完整显示。测试结束后不要发送这条内容。"
        try {
            if (!active()) return MessageOutcome.CANCELLED
            val page = admittedPage ?: readRoot()
            if (page == null || !target.matches(page)) {
                RuntimeLog.fault("输入对照测试", "会话目标", "CONVERSATION_TARGET_UNCONFIRMED", service)
                return MessageOutcome.FAILED
            }
            RuntimeLog.snapshot("输入对照测试", "会话进入现场", "CONVERSATION_ADMITTED; T05", service)
            val observed = observeMessages(page)
            RuntimeLog.normal("输入对照测试", "消息采集",
                "status=${observed.status}; OCR=${observed.ocrStatus}; rows=${observed.rows.size}")
            if (observed.status !in setOf(ObservationStatus.COMPLETE, ObservationStatus.PARTIAL, ObservationStatus.OCR_REQUIRED)) {
                RuntimeLog.fault("消息", "采集未完成",
                    "MESSAGE_INTAKE_UNAVAILABLE; status=${observed.status}; rows=${observed.rows.size}", service)
                return MessageOutcome.FAILED
            }
            // T05: run real task and draft persistence; fixed test input is never stored or sent.
            val aligned = frame(request.taskId, freshIntake = true, observed = observed)
                ?: return MessageOutcome.FAILED
            val targetIds = aligned.replyTargets.mapTo(HashSet()) { it.messageId }
            val stored = aligned.context
            val context = if (request.includeHistory && aligned.existingContact) stored
                else stored.filter { it.stableMessageId in targetIds }
            RuntimeLog.normal("输入对照测试", "历史关联",
                "T05; existingContact=${aligned.existingContact}; rows=${aligned.rows.size}; " +
                    "replyRows=${aligned.replyRows.size}; replyTargets=${aligned.replyTargets.size}; " +
                    "contextRows=${context.size}; settled=${aligned.replySettled}")
            val replyTargetIndices = context.indices.filterTo(HashSet()) { context[it].stableMessageId in targetIds }
            if (aligned.replyTargets.isEmpty()) {
                RuntimeLog.normal("输入对照测试", "回复任务", "NO_REPLY_TARGETS; T05")
                return MessageOutcome.NO_REPLY
            }
            val task = data.enqueue(ReplyRequest(scope, request.taskId, aligned.replyTargets))
            // A previously prepared or settled task is not a fresh persistence comparison.
            if (task.state != TaskState.PENDING || task.safetyTerminal || task.segments.isNotEmpty()) {
                RuntimeLog.normal("输入对照测试", "回复任务", "EXISTING_TASK_NOT_FRESH; T05")
                return MessageOutcome.RETRYABLE
            }
            RuntimeLog.normal("输入对照测试", "回复任务", "ENQUEUED; taskId=${task.request.taskId}; targets=${aligned.replyTargets.size}; T05")
            releaseRoot()
            val aiRequest = AiRequest(
                context.map { AiMessage(if (it.direction == Direction.INCOMING) AiRole.USER else AiRole.ASSISTANT,
                    it.text, it.precedingText) },
                replyTargetIndices
            )
            RuntimeLog.normal("输入对照测试", "AI请求", "T05; contextRows=${context.size}; targets=${replyTargetIndices.size}")
            val started = android.os.SystemClock.elapsedRealtime()
            val decision = ai.generate(aiRequest)
            val elapsed = android.os.SystemClock.elapsedRealtime() - started
            when (decision) {
                is AiResult.Failure -> {
                    val detail = "${decision.code}; attempts=${decision.attempts}; elapsedMs=$elapsed; T05"
                    if (decision.code == AiError.CANCELLED || decision.code == AiError.SAFETY_BLOCKED)
                        RuntimeLog.normal("AI", "生成结果", detail)
                    else RuntimeLog.fault("AI", "生成结果", detail, service)
                    return when (decision.code) {
                        AiError.CANCELLED -> MessageOutcome.CANCELLED
                        AiError.SAFETY_BLOCKED -> MessageOutcome.NO_REPLY
                        else -> MessageOutcome.FAILED
                    }
                }
                is AiResult.Decision -> {
                    val detail = "attempts=${decision.attempts}; elapsedMs=$elapsed; T05"
                    if (decision.localFallback) {
                        RuntimeLog.fault("AI", "生成结果", "LOCAL_FALLBACK; $detail", service)
                        return MessageOutcome.FAILED
                    }
                    RuntimeLog.normal("AI", "生成结果", "REMOTE; $detail")
                    val draft = decision.draft.lines().map(String::trim).filter(String::isNotEmpty)
                    val prepared = data.prepare(scope, task.request.taskId, draft,
                        generation = ReplyTask.Generation.REMOTE)
                    RuntimeLog.normal("输入对照测试", "草稿持久化",
                        "PREPARED; taskId=${task.request.taskId}; segments=${prepared.segments.size}; T05")
                }
            }
            RuntimeLog.normal("输入对照测试", "开始", "includeHistory=${request.includeHistory}; length=${text.length}; NO_SEND; T05")
            val result = enterDraft(text) ?: return MessageOutcome.FAILED
            RuntimeLog.normal("输入对照测试", "结束", "${result.status}; NOT_SENT; T05")
            return if (result.status in setOf(InputStatus.COMPLETE, InputStatus.CANCELLED))
                MessageOutcome.CANCELLED else MessageOutcome.FAILED
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return MessageOutcome.CANCELLED
        } catch (failure: ConversationDataException) {
            RuntimeLog.fault("数据", "T05持久化", failure.toString(), service)
            return MessageOutcome.FAILED
        } finally { releaseRoot() }
    }

    override fun execute(request: MessageRequest, admittedPage: AccessibilityNodeInfo?): MessageOutcome {
        if (request.inputComparison) return compareInput(request, admittedPage)
        if (!active()) {
            RuntimeLog.normal("消息", "事务结果", "INTERRUPTED")
            return MessageOutcome.CANCELLED
        }
        var taskId = request.taskId
        var pendingSend = false
        var confirmedCount = 0
        var result: MessageOutcome

        fun recordNotSent(index: Int, action: String) {
            pendingSend = false
            try {
                data.recordNotSent(scope, taskId, index, action)
            } catch (e: Exception) {
                RuntimeLog.fault("数据", "未发送事实保存", "STORAGE_UNCONFIRMED", service)
            }
        }
        try {
            result = run execution@{
                var existing = data.task(scope, taskId)
                var continuedTaskId: String? = null
                if (existing != null && existing.state != TaskState.INTERCEPTED &&
                    existing.state != TaskState.SEND_UNKNOWN &&
                    (existing.state == TaskState.COMPLETED || existing.safetyTerminal) &&
                    data.hasPendingReply(scope, taskId)) {
                    continuedTaskId = taskId
                    taskId = UUID.randomUUID().toString()
                    existing = null
                }
                val freshIntake = existing == null && continuedTaskId == null
                val initial = if (existing != null && (existing.state != TaskState.PENDING ||
                    existing.safetyTerminal || existing.segments.isNotEmpty())) null else {
                    val page = admittedPage ?: readRoot()?.takeIf { target.matches(it) }
                    val observed = page?.let(::observeMessages)?.takeIf {
                        it.status in setOf(ObservationStatus.COMPLETE, ObservationStatus.PARTIAL, ObservationStatus.OCR_REQUIRED)
                    }
                    if (observed == null) {
                        if (!active()) throw InterruptedException()
                        RuntimeLog.fault("消息", "采集未完成", "MESSAGE_INTAKE_UNAVAILABLE", service)
                        return@execution MessageOutcome.FAILED
                    }
                    frame(taskId, freshIntake, observed)
                        ?: return@execution MessageOutcome.FAILED
                }
                if (initial != null)
                    RuntimeLog.normal("消息", "消息采集", "status=${initial.observation.status}; OCR=${initial.observation.ocrStatus}; rows=${initial.rows.size}; replyRows=${initial.replyRows.size}")
                // A proved empty/nontext current range is normal, not missing unread text.
                // Existing obligations keep their original recovery/settlement path.
                if (initial != null && existing == null &&
                    (initial.replySettled && initial.replyTargets.isEmpty() ||
                        freshIntake && initial.currentRange?.all { it.nonReplyMedia } == true &&
                        initial.replyRows.all { it.nonReplyMedia } && !data.hasPendingReply(scope, taskId))
                ) {
                    if (!active()) {
                        RuntimeLog.normal("消息", "事务中断", "INTERRUPTED")
                        return@execution MessageOutcome.CANCELLED
                    }
                    val reason = if (initial.replySettled) "REPLY_RANGE_SETTLED" else "CURRENT_RANGE_NO_TEXT"
                    RuntimeLog.normal("消息", "无需回复", reason)
                    return@execution MessageOutcome.NO_REPLY
                }
                var context: List<ContextMessage> = emptyList()
                var replyTargetIndices: Set<Int> = emptySet()
                if (initial != null) {
                    val selectedTargets = initial.replyTargets
                    if (selectedTargets.isEmpty()) {
                        val reason = when {
                            freshIntake && initial.currentRange == null -> "CURRENT_REPLY_RANGE_UNPROVEN"
                            else -> "NO_REPLY_TARGETS"
                        }
                        RuntimeLog.fault("消息", "回复目标", "$reason; status=${initial.observation.status}; OCR=${initial.observation.ocrStatus}; rows=${initial.observation.rows.size}; replyRows=${initial.replyRows.size}; OCR failures=${initial.observation.rows.mapNotNull { it.ocrEvidence?.failure }}", service)
                        return@execution MessageOutcome.RETRYABLE
                    }
                    val ids = selectedTargets.mapTo(HashSet()) { it.messageId }
                    val stored = initial.context
                    context = if (request.includeHistory && initial.existingContact) stored
                    else stored.filter { it.stableMessageId in ids }
                    replyTargetIndices = context.indices.filterTo(HashSet()) { index ->
                        val message = context[index]
                        message.stableMessageId in ids
                    }
                    val enqueued = data.enqueue(ReplyRequest(scope, taskId, selectedTargets), continuedTaskId)
                    existing = enqueued
                    taskId = enqueued.request.taskId
                }
                val task = checkNotNull(existing)
                when {
                    task.state == TaskState.INTERCEPTED -> {
                        RuntimeLog.normal("消息", "任务状态", "DURABLE_INTERCEPTION_TERMINATION")
                        return@execution MessageOutcome.NO_REPLY
                    }
                    task.state == TaskState.SEND_UNKNOWN -> {
                        RuntimeLog.normal("消息", "任务状态", "HISTORICAL_SEND_UNKNOWN")
                        return@execution MessageOutcome.HISTORICAL_SEND_UNKNOWN
                    }
                    task.safetyTerminal -> {
                        RuntimeLog.normal("消息", "任务状态", "DURABLE_SAFETY_REJECTION")
                        return@execution MessageOutcome.NO_REPLY
                    }
                    task.state == TaskState.COMPLETED -> {
                        RuntimeLog.normal("消息", "任务状态", "DURABLE_COMPLETION")
                        return@execution MessageOutcome.ALREADY_COMPLETED
                    }
                }
                confirmedCount = task.segments.count { it.state == SegmentState.CONFIRMED }
                if (!active()) {
                    RuntimeLog.normal("消息", "事务中断", "INTERRUPTED")
                    return@execution MessageOutcome.CANCELLED
                }
                val segments: List<ReplySegment>
                if (task.segments.isNotEmpty()) {
                    segments = task.segments.filter { it.state == SegmentState.PREPARED }
                    if (segments.isEmpty() || segments.any { it.originalText == null }) {
                        RuntimeLog.fault("消息", "草稿恢复", "NO_RECOVERABLE_DRAFT", service)
                        return@execution MessageOutcome.RETRYABLE
                    }
                    RuntimeLog.normal("消息", "草稿恢复", "SAVED_DRAFT; READY_FOR_INPUT")
                } else {
                    // Generation consumes only detached conversation context.
                    releaseRoot()
                    val aiRequest = AiRequest(
                        context.map {
                            AiMessage(
                                if (it.direction ==
                                    Direction.INCOMING
                                ) AiRole.USER else AiRole.ASSISTANT,
                                it.text, it.precedingText
                            )
                        }, replyTargetIndices
                    )
                    val decision = ai.generate(aiRequest)
                    if (decision is AiResult.Failure) {
                        if (decision.code == AiError.SAFETY_BLOCKED) {
                            val inputRejected = decision.blockedTargetIndices.isNotEmpty()
                            val rejected = if (inputRejected) context.indices
                                .filter { it in decision.blockedTargetIndices }
                                .map { checkNotNull(context[it].stableMessageId) }
                            else task.request.replyTargets.map { it.messageId }
                            data.rejectGeneration(scope, taskId,
                                if (inputRejected) ReplyTask.Generation.INPUT_REJECTED
                                else ReplyTask.Generation.SAFETY_REJECTED, rejected)
                            RuntimeLog.normal("AI", "生成结果", "SAFETY_BLOCKED; attempts=${decision.attempts}")
                            return@execution MessageOutcome.NO_REPLY
                        }
                        if (decision.code == AiError.CANCELLED) RuntimeLog.normal("AI", "生成结果", "CANCELLED")
                        else RuntimeLog.fault("AI", "生成结果", "${decision.code}; attempts=${decision.attempts}", service)
                        return@execution (if (decision.code == AiError.CANCELLED) MessageOutcome.CANCELLED else MessageOutcome.FAILED)
                    }
                    decision as AiResult.Decision
                    if (decision.localFallback) RuntimeLog.faultAsync("AI", "生成结果", "LOCAL_FALLBACK; attempts=${decision.attempts}", service)
                    else RuntimeLog.normal("AI", "生成结果", "REMOTE; attempts=${decision.attempts}")
                    val generation = if (decision.localFallback) ReplyTask.Generation.LOCAL_FALLBACK
                        else ReplyTask.Generation.REMOTE
                    val draft = decision.draft.lines().map(String::trim).filter(String::isNotEmpty)
                    segments = data.prepare(scope, taskId, draft, generation = generation).segments
                }
                for (segment in segments) {
                    val index = segment.index
                    val text = checkNotNull(segment.originalText)
                    val entered = enterDraft(text) ?: return@execution MessageOutcome.FAILED
                    if (entered.status != InputStatus.COMPLETE)
                        return@execution (if (entered.status == InputStatus.CANCELLED) MessageOutcome.CANCELLED else MessageOutcome.FAILED)
                    val ready = readRoot()
                    val button = ready?.takeIf { target.matches(it) }
                        ?.let(MomoComposer::resolveSend)
                    if (ready == null || button == null) {
                        if (!active()) throw InterruptedException()
                        RuntimeLog.fault("消息", "发送目标", "SEND_CONTROL_UNAVAILABLE", service)
                        return@execution MessageOutcome.FAILED
                    }
                    val previous = MessageParser.outgoingNodeIds(ready)
                        ?: run {
                        RuntimeLog.fault("消息", "执行目标", "OUTGOING_NODE_ID_UNAVAILABLE", service)
                        return@execution MessageOutcome.FAILED
                    }
                    RuntimeLog.normal("消息", "发送目标", "发送控件已识别")
                    val action = UUID.randomUUID().toString()
                    // Persist uncertainty before the irreversible physical action.
                    try {
                        data.recordSendUnknown(scope, taskId, index, action)
                    } catch (e: Exception) {
                        RuntimeLog.fault("数据", "发送前事实保存", "STORAGE_UNCONFIRMED", service)
                        return@execution MessageOutcome.FAILED
                    }
                    pendingSend = true
                    val gesture = gestureTool.tap(service, ready, button, requestId = action,
                        durationMs = Random.nextLong(80, 121), description = "message-send")
                    if (gesture == GestureStatus.NOT_DISPATCHED) {
                        recordNotSent(index, action)
                        return@execution MessageOutcome.FAILED
                    }
                    verifyActualSend(previous)?.let {
                        if (it != MessageOutcome.SEND_UNKNOWN) recordNotSent(index, action)
                        return@execution it
                    }
                    pendingSend = false
                    confirmedCount++
                    RuntimeLog.normal("消息", "文本发送", "实际发送回读已确认")
                    val saved = try {
                        data.recordSent(scope, taskId, index, action)
                        true
                    } catch (e: Exception) {
                        RuntimeLog.faultAsync("数据", "发送回执保存", "SEND_CONFIRMED; STORAGE_UNCONFIRMED", service)
                        false
                    }
                    if (saved)
                        RuntimeLog.normal("消息", "文本发送", "发送回执已保存; confirmedSegments=$confirmedCount")
                    // History intake cannot adjudicate an already recorded receipt.
                    try {
                        if (!data.reconcileHistory(scope, bindObservation(MessageParser.parse(checkNotNull(currentRoot)),
                                UUID.randomUUID().toString(), System.currentTimeMillis())))
                            RuntimeLog.faultAsync("消息", "历史关联", "FRAME_ALIGNMENT_REJECTED", service)
                    } catch (e: Exception) {
                        RuntimeLog.faultAsync("消息", "历史关联", "HISTORY_INTAKE_FAILED", service)
                    }
                }
                MessageOutcome.SENT
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            RuntimeLog.normal("消息", "事务中断", "INTERRUPTED")
            result = if (pendingSend) MessageOutcome.SEND_UNKNOWN
            else MessageOutcome.CANCELLED
        } catch (_: java.util.concurrent.CancellationException) {
            RuntimeLog.normal("消息", "事务中断", "CANCELLED")
            result = if (pendingSend) MessageOutcome.SEND_UNKNOWN
            else MessageOutcome.CANCELLED
        } catch (e: Exception) {
            if (e is ConversationDataException)
                RuntimeLog.fault("数据", "消息事务", e.code.name, service)
            else RuntimeLog.fault("消息", "事务结果", "MESSAGE_EXECUTION_EXCEPTION", service)
            result = if (pendingSend) MessageOutcome.SEND_UNKNOWN
            else MessageOutcome.FAILED
        }
        try {
            return result
        } finally {
            releaseRoot()
        }
    }

    /** Null means a new native outgoing node confirmed send. */
    private fun verifyActualSend(
        previous: Set<String>
    ): MessageOutcome? {
        if (!active()) throw InterruptedException()
        val page = readRoot()
        if (page != null && target.matches(page)) {
            when (MessageParser.outgoingSendStatus(page, previous)) {
                MessageParser.SendStatus.FAILED -> {
                    RuntimeLog.fault("消息", "发送确认", "SEND_EXPLICIT_FAILURE", service)
                    return MessageOutcome.FAILED
                }
                MessageParser.SendStatus.SUCCESS -> return null
                MessageParser.SendStatus.UNKNOWN -> Unit
            }
        }
        RuntimeLog.fault("消息", "发送确认", "SEND_UNCONFIRMED", service)
        return MessageOutcome.SEND_UNKNOWN
    }

}
