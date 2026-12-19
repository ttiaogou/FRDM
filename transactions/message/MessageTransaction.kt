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

    /** Null when the target does not match; otherwise the actual latest-position fact. */
    fun latestPosition(page: AccessibilityNodeInfo): Boolean?
}

sealed interface MessageMode {
    class Fixed(
        val text: String
    ) : MessageMode

    class Generated(val includeHistory: Boolean) : MessageMode
}

class MessageRequest(
    val taskId: String,
    val mode: MessageMode,
    val resumeOnly: Boolean = false,
    val readOnlyRecovery: Boolean = false
)

enum class MessageOutcome {
    SENT,
    ALREADY_COMPLETED,
    NO_REPLY,
    FAILED,
    RETRYABLE,
    CANCELLED,
    SEND_UNKNOWN,
    IN_PROGRESS,
    IDENTITY_UNAVAILABLE
}

class MessageResult(
    val outcome: MessageOutcome,
    val reason: String,
    val confirmedSegments: Int = 0
)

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
    fun execute(request: MessageRequest): MessageResult
}

fun createMessageTransaction(
    service: AccessibilityService,
    gestureTool: GestureApi,
    input: TextInput,
    ai: AiReplyGenerator,
    data: ConversationReplies,
    ocr: OcrRecognition,
    target: MessageTarget,
    currentChange: () -> Long,
    awaitChange: (Long) -> Boolean
): MessageTransaction = MessageTransactionImpl(service, gestureTool, input, ai, data, ocr, target, currentChange, awaitChange)

internal class MessageTransactionImpl(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val input: TextInput,
    private val ai: AiReplyGenerator,
    private val data: ConversationReplies,
    private val ocr: OcrRecognition,
    private val target: MessageTarget,
    private val currentChange: () -> Long,
    private val awaitChange: (Long) -> Boolean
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
        val root = service.rootInActiveWindow ?: return null
        var retained = false
        try {
            if (activeBounds(root) == null) return null
            currentRoot = root
            retained = true
            return root
        } finally { if (!retained) root.recycle() }
    }

    /** Capture pixels for OCR candidates without re-parsing acquired message facts. */
    @Suppress("DEPRECATION")
    private fun observeMessages(
        page: AccessibilityNodeInfo
    ): MessageObservation {
        val native = MessageParser.parse(page)
        if (!MessageParser.needsOcr(native))
            return native
        val windowBounds = activeBounds(page)
        fun complete(image: Bitmap?, source: Rect) =
            MessageParser.complete(native, image, source, ocr)
        if (windowBounds == null) return complete(null, Rect())
        val windowId = page.windowId
        if (Build.VERSION.SDK_INT < 30) return complete(null, windowBounds)
        return captureNative(service, windowId, windowBounds,
            { activeBounds(page) == windowBounds },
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


    /** The admitted, stored message context no longer needs a live page for generation.
     * The business selects the conversation and editor before input and send. */
    internal fun generationRequest(
        taskId: String,
        messages: List<AiMessage>,
        replyTargetIndices: Set<Int>
    ): AiRequest = AiRequest(
        UUID.randomUUID().toString(), taskId, messages, replyTargetIndices
    )

    private fun frame(
        taskId: String,
        freshIntake: Boolean = false,
        replyRequested: Boolean = false
    ): Frame? {
        val current = readRoot() ?: run {
            if (Thread.currentThread().isInterrupted)
                RuntimeLog.normal("消息", "采集", "INTERRUPTED")
            else RuntimeLog.fault("消息", "采集", "FRAME_READ_UNAVAILABLE", service)
            return null
        }
        val rejection = run attemptResult@{

            val observed = observeMessages(current)
            val raw = bindObservation(observed, UUID.randomUUID().toString(), System.currentTimeMillis())
            // Conversation association belongs to the data consumer, not collection.
            val atLatest = target.latestPosition(current) ?: return@attemptResult "FRAME_TARGET_UNPROVEN"
            if (!atLatest) return@attemptResult "FRAME_NOT_LATEST"
            if (!observed.chatCandidate)
                return@attemptResult "FRAME_MESSAGE_LIST_UNAVAILABLE"
            val currentRange = if (freshIntake) currentReplyRange(raw) else null
            val evidence = data.reconcileLatest(scope, raw,
                replyRowIndices = currentRange?.mapTo(HashSet()) { it.rowIndex },
                replyRequested = replyRequested,
                replyTaskId = taskId.takeIf { replyRequested })
                ?: return@attemptResult "FRAME_ALIGNMENT_REJECTED"


            return Frame(evidence, observed, currentRange)
        }
        RuntimeLog.fault("消息", "采集未完成", rejection, service)
        releaseRoot()
        return null
    }

    override fun execute(request: MessageRequest): MessageResult {
        if (!active()) {
            RuntimeLog.normal("消息", "事务结果", "INTERRUPTED")
            return MessageResult(MessageOutcome.CANCELLED, "INTERRUPTED")
        }
        var claim: String? = null
        var taskId = request.taskId
        var dispatched = false
        var confirmedCount = 0
        var result: MessageResult

        fun failKnown(
            reason: String,
            outcome: MessageOutcome = MessageOutcome.RETRYABLE
        ): MessageResult {
            val owner = claim
            if (owner != null && !dispatched) {
                data.failBeforeDispatch(scope, taskId, owner)
                claim = null
            }
            return MessageResult(outcome, reason, confirmedCount)
        }
        try {
            result = run execution@{
                var existing = data.task(scope, taskId)
                if (request.readOnlyRecovery) {
                    if (existing?.state != TaskState.SEND_UNKNOWN) {
                        RuntimeLog.normal("消息", "任务状态", "NO_UNKNOWN_RESERVATION")
                        return@execution MessageResult(MessageOutcome.NO_REPLY, "NO_UNKNOWN_RESERVATION")
                    }
                    return@execution recover(taskId)
                }
                if (existing?.state == TaskState.INTERCEPTED) {
                    RuntimeLog.normal("消息", "任务状态", "DURABLE_INTERCEPTION_TERMINATION")
                    return@execution MessageResult(MessageOutcome.NO_REPLY, "DURABLE_INTERCEPTION_TERMINATION")
                }
                if (existing?.state == TaskState.SEND_UNKNOWN) return@execution recover(taskId)
                var continuedTaskId: String? = null
                if (existing?.state == TaskState.COMPLETED || existing?.safetyTerminal == true) {
                    val terminal = checkNotNull(existing)
                    if (request.mode is MessageMode.Generated && data.hasPendingReply(scope, taskId)) {
                        continuedTaskId = taskId
                        taskId = UUID.randomUUID().toString()
                        existing = null
                    } else {
                        RuntimeLog.normal("消息", "任务状态", if (terminal.safetyTerminal) "DURABLE_SAFETY_REJECTION" else "DURABLE_COMPLETION")
                        return@execution if (terminal.safetyTerminal)
                            MessageResult(MessageOutcome.NO_REPLY, "DURABLE_SAFETY_REJECTION")
                        else MessageResult(MessageOutcome.ALREADY_COMPLETED, "DURABLE_COMPLETION", terminal.segments.size)
                    }
                }
                if (request.resumeOnly && existing == null && continuedTaskId == null &&
                    (request.mode !is MessageMode.Generated || !data.hasPendingReply(scope, taskId))) {
                    RuntimeLog.normal("消息", "任务恢复", "RECOVERY_REQUIRES_ORIGINAL_TASK")
                    return@execution MessageResult(MessageOutcome.RETRYABLE, "RECOVERY_REQUIRES_ORIGINAL_TASK")
                }
                if (existing != null && existing.state !in setOf(TaskState.PENDING, TaskState.FAILED)) {
                    RuntimeLog.normal("消息", "任务状态", "EXISTING_TASK_NOT_REPLAYED")
                    return@execution MessageResult(MessageOutcome.RETRYABLE, "EXISTING_TASK_NOT_REPLAYED")
                }
                val generated = (request.mode as? MessageMode.Generated)
                    ?.takeUnless { existing?.state == TaskState.FAILED }
                val freshIntake = generated != null && existing == null && continuedTaskId == null && !request.resumeOnly
                val initial = if (existing?.state == TaskState.FAILED) null else
                    frame(taskId, freshIntake = freshIntake, replyRequested = generated != null)
                        ?: return@execution MessageResult(MessageOutcome.RETRYABLE, "MESSAGE_FRAME_UNAVAILABLE")
                if (initial != null)
                    RuntimeLog.normal("消息", "消息采集", "status=${initial.observation.status}; OCR=${initial.observation.ocrStatus}; rows=${initial.rows.size}; replyRows=${initial.replyRows.size}")
                // A proved empty/nontext current range is normal, not missing unread text.
                // Existing obligations keep their original recovery/settlement path.
                if (initial != null && generated != null && existing == null &&
                    (initial.replySettled && initial.replyTargets.isEmpty() ||
                        freshIntake && initial.currentRange?.all { it.nonReplyMedia } == true &&
                        initial.replyRows.all { it.nonReplyMedia } && !data.hasPendingReply(scope, taskId))
                ) {
                    if (!active()) {
                        RuntimeLog.normal("消息", "事务中断", "INTERRUPTED")
                        return@execution MessageResult(MessageOutcome.CANCELLED, "INTERRUPTED")
                    }
                    val reason = if (initial.replySettled) "REPLY_RANGE_SETTLED" else "CURRENT_RANGE_NO_TEXT"
                    RuntimeLog.normal("消息", "无需回复", reason)
                    return@execution MessageResult(MessageOutcome.NO_REPLY, reason)
                }
                val mode = request.mode
                var context: List<ContextMessage> = emptyList()
                var replyTargetIndices: Set<Int> = emptySet()
                if (initial != null) {
                    val targets = when (mode) {
                        is MessageMode.Fixed -> emptyList()
                        is MessageMode.Generated -> {
                            val selectedTargets = initial.replyTargets
                            if (selectedTargets.isEmpty()) {
                                val reason = when {
                                    freshIntake && initial.currentRange == null -> "CURRENT_REPLY_RANGE_UNPROVEN"
                                    initial.currentRange?.any { it.qualifiedText() != null } == true -> "CONTEXT_NOT_CURRENT"
                                    else -> "CURRENT_TEXT_NOT_PROVEN"
                                }
                                RuntimeLog.normal("消息", "回复目标", reason)
                                return@execution MessageResult(MessageOutcome.RETRYABLE, reason)
                            }
                            val ids = selectedTargets.mapTo(HashSet()) { it.messageId }
                            val stored = initial.context
                            context = if (mode.includeHistory && initial.existingContact) stored
                            else stored.filter { it.stableMessageId in ids }
                            replyTargetIndices = context.indices.filterTo(HashSet()) { index ->
                                val message = context[index]
                                message.stableMessageId in ids
                            }
                            selectedTargets
                        }
                    }
                    existing = data.enqueue(ReplyRequest(scope, taskId, targets), continuedTaskId)
                    taskId = checkNotNull(existing).request.taskId
                }
                // enqueue may bind this visit to an earlier canonical FAILED task.
                // Both direct historical entry and that alias use the SAME saved
                // checkpoint and resume path, never a second model request.
                val task = checkNotNull(existing)
                if (task.state == TaskState.SEND_UNKNOWN) return@execution recover(taskId)
                if (task.state == TaskState.INTERCEPTED) {
                    RuntimeLog.normal("消息", "任务状态", "DURABLE_INTERCEPTION_TERMINATION")
                    return@execution MessageResult(MessageOutcome.NO_REPLY, "DURABLE_INTERCEPTION_TERMINATION")
                }
                if (task.safetyTerminal) {
                    RuntimeLog.normal("消息", "任务状态", "DURABLE_SAFETY_REJECTION")
                    return@execution MessageResult(MessageOutcome.NO_REPLY, "DURABLE_SAFETY_REJECTION")
                }
                if (task.state == TaskState.COMPLETED) {
                    RuntimeLog.normal("消息", "任务状态", "DURABLE_COMPLETION")
                    return@execution MessageResult(MessageOutcome.ALREADY_COMPLETED, "DURABLE_COMPLETION", task.segments.size)
                }
                val owner: String
                val segments: List<ReplySegment>
                if (task.state == TaskState.FAILED) {
                    confirmedCount = task.segments.count { it.state == SegmentState.CONFIRMED }
                    if (!active()) {
                        RuntimeLog.normal("消息", "草稿恢复", "INTERRUPTED; SAVED_DRAFT; CANCELLED")
                        return@execution MessageResult(MessageOutcome.CANCELLED, "INTERRUPTED", confirmedCount)
                    }
                    val resumed = data.resumeKnownFailure(scope, taskId, task.claimId)
                    if (!resumed.acquired) {
                        RuntimeLog.normal("消息", "草稿恢复", "TASK_NOT_CLAIMED; CLAIM_NOT_ACQUIRED; DEFERRED")
                        return@execution MessageResult(MessageOutcome.IN_PROGRESS, "TASK_NOT_CLAIMED", confirmedCount)
                    }
                    owner = checkNotNull(resumed.task.claimId)
                    claim = owner
                    segments = resumed.task.segments.filter { it.state == SegmentState.PREPARED }
                    RuntimeLog.normal("消息", "草稿恢复", "REMAINDER_CLAIM_ACQUIRED; CLAIM_ACQUIRED; READY_FOR_INPUT")
                } else {
                    if (!active()) {
                        RuntimeLog.normal("消息", "事务中断", "INTERRUPTED")
                        return@execution MessageResult(MessageOutcome.CANCELLED, "INTERRUPTED")
                    }
                    val acquired = data.claim(scope, taskId)
                    if (!acquired.acquired) {
                        RuntimeLog.normal("消息", "任务状态", "TASK_NOT_CLAIMED")
                        return@execution MessageResult(MessageOutcome.IN_PROGRESS, "TASK_NOT_CLAIMED")
                    }
                    owner = checkNotNull(acquired.task.claimId)
                    claim = owner
                    // Generation consumes only detached conversation context.
                    releaseRoot()
                    var generation: ReplyTask.Generation? = null
                    val draft = when (mode) {
                        is MessageMode.Fixed -> listOf(mode.text)
                        is MessageMode.Generated -> {
                            val aiRequest = generationRequest(
                                taskId, context.map {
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
                                if (decision.code == AiError.SAFETY_BLOCKED &&
                                    (decision.blockedTargetIndices.isNotEmpty() || decision.attempts > 0)) {
                                    val inputRejected = decision.blockedTargetIndices.isNotEmpty()
                                    val rejected = if (inputRejected) context.indices
                                        .filter { it in decision.blockedTargetIndices }
                                        .map { checkNotNull(context[it].stableMessageId) }
                                    else task.request.replyTargets.map { it.messageId }
                                    data.rejectGeneration(scope, taskId, owner,
                                        if (inputRejected) ReplyTask.Generation.INPUT_REJECTED
                                        else ReplyTask.Generation.SAFETY_REJECTED, rejected)
                                    claim = null
                                    RuntimeLog.normal("AI", "生成结果", "SAFETY_BLOCKED; attempts=${decision.attempts}")
                                    return@execution MessageResult(MessageOutcome.NO_REPLY, "AI_SAFETY_REJECTED")
                                }
                                if (decision.code == AiError.CANCELLED) RuntimeLog.normal("AI", "生成结果", "CANCELLED")
                                else RuntimeLog.fault("AI", "生成结果", "${decision.code}; attempts=${decision.attempts}", service)
                                return@execution failKnown("AI_" + decision.code.name, MessageOutcome.FAILED)
                            }
                            decision as AiResult.Decision
                            if (decision.localFallback) RuntimeLog.fault("AI", "生成结果", "LOCAL_FALLBACK; attempts=${decision.attempts}", service)
                            else RuntimeLog.normal("AI", "生成结果", "REMOTE; attempts=${decision.attempts}")
                            generation = if (decision.localFallback) ReplyTask.Generation.LOCAL_FALLBACK
                                else ReplyTask.Generation.REMOTE
                            decision.draft
                                .lines()
                                .filter { it.isNotBlank() }
                                .map { it.trim() }
                        }
                    }
                    segments = data
                        .prepare(
                            scope, taskId, owner, draft, generation = generation
                        ).segments
                }
                for (segment in segments) {
                    val index = segment.index
                    val text = checkNotNull(segment.originalText)
                    val before = readRoot() ?: run {
                        if (Thread.currentThread().isInterrupted)
                            RuntimeLog.normal("消息", "节点读取", "INTERRUPTED")
                        else RuntimeLog.fault("消息", "节点读取", "BEFORE_INPUT_UNAVAILABLE", service)
                        return@execution failKnown("BEFORE_INPUT_UNAVAILABLE")
                    }
                    val entered = MomoComposer.resolve(before)?.use { controls ->
                        val editor = controls.editor
                        val prefix = text.take(segment.verifiedInputPrefix)
                        if (!target.matches(before)) {
                            RuntimeLog.normal("消息", "会话目标", "CONVERSATION_CHANGED")
                            return@execution failKnown("CONVERSATION_CHANGED")
                        }
                        RuntimeLog.normal("消息", "输入目标", "输入控件已识别")
                        input.enter(editor, text, expectedPrefix = prefix,
                            seed = segment.inputSeed)
                    } ?: run {
                        RuntimeLog.fault("消息", "执行目标", "COMPOSER_UNAVAILABLE", service)
                        return@execution failKnown("COMPOSER_UNAVAILABLE")
                    }
                    val inputFact = "${entered.status}; confirmed=${entered.confirmedUtf16Length}"
                    if (entered.status == InputStatus.COMPLETE || entered.status == InputStatus.CANCELLED) RuntimeLog.normal("文本输入", "输入结果", inputFact)
                    else RuntimeLog.fault("文本输入", "输入结果", inputFact, service)
                    if (entered.confirmedUtf16Length > 0)
                        data.recordInputProgress(scope, taskId, owner, index, entered.confirmedUtf16Length)
                    if (entered.status != InputStatus.COMPLETE)
                        return@execution failKnown("INPUT_" + entered.status.name)
                    val ready = readRoot() ?: run {
                        if (Thread.currentThread().isInterrupted)
                            RuntimeLog.normal("消息", "节点读取", "INTERRUPTED")
                        else RuntimeLog.fault("消息", "节点读取", "BEFORE_SEND_UNAVAILABLE", service)
                        return@execution failKnown("BEFORE_SEND_UNAVAILABLE")
                    }
                    if (!target.matches(ready)) {
                        RuntimeLog.normal("消息", "会话目标", "CONVERSATION_CHANGED")
                        return@execution failKnown("CONVERSATION_CHANGED")
                    }
                    val button = MomoComposer.resolve(ready)?.use { controls ->
                        controls.send?.let { Rect(it) }
                    } ?: run {
                        RuntimeLog.fault("消息", "执行目标", "SEND_CONTROL_UNAVAILABLE", service)
                        return@execution failKnown("SEND_CONTROL_UNAVAILABLE")
                    }
                    val previous = MessageParser.outgoingNodeIds(ready)
                        ?: run {
                        RuntimeLog.fault("消息", "执行目标", "OUTGOING_NODE_ID_UNAVAILABLE", service)
                        return@execution failKnown("OUTGOING_NODE_ID_UNAVAILABLE")
                    }
                    RuntimeLog.normal("消息", "发送目标", "发送控件已识别")
                    val action = UUID.randomUUID().toString()
                    dispatched = true
                    val ticket = data.reserveDispatch(scope, taskId, owner, index, text, action, null)
                    val boundary = currentChange()
                    val gesture = gestureTool.tap(service, ready, button, requestId = action,
                        durationMs = Random.nextLong(80, 121), description = "message-send") { fresh ->
                        if (!target.matches(fresh)) null
                        else MomoComposer.resolve(fresh)?.use { it.send }
                    }
                    if (gesture == GestureStatus.NOT_DISPATCHED) {
                        data.confirmNotDispatched(ticket)
                        dispatched = false
                        claim = null
                        return@execution MessageResult(MessageOutcome.RETRYABLE, "NOT_DISPATCHED", confirmedCount)
                    }
                    val failure = verifyActualSend(previous, boundary)
                    if (failure != null) {
                        return@execution MessageResult(MessageOutcome.SEND_UNKNOWN, failure, confirmedCount)
                    }
                    RuntimeLog.normal("消息", "文本发送", "实际发送回读已确认")
                    data.confirm(ticket, SendReceipt(ticket.dispatchId, null, null), null, null)
                    confirmedCount++
                    dispatched = false
                    RuntimeLog.normal("消息", "文本发送", "发送回执已保存; confirmedSegments=$confirmedCount")
                    // History intake cannot adjudicate an already recorded receipt.
                    try {
                        if (data.reconcileLatest(scope, bindObservation(MessageParser.parse(checkNotNull(currentRoot)),
                                UUID.randomUUID().toString(), System.currentTimeMillis())) == null)
                            RuntimeLog.fault("消息", "历史关联", "FRAME_ALIGNMENT_REJECTED", service)
                    } catch (e: Exception) {
                        RuntimeLog.fault("消息", "历史关联", "HISTORY_INTAKE_FAILED", service)
                    }
                }
                claim = null
                MessageResult(MessageOutcome.SENT, "SEND_CONFIRMED", confirmedCount)
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            RuntimeLog.normal("消息", "事务中断", "INTERRUPTED")
            result = try {
                if (dispatched) MessageResult(MessageOutcome.SEND_UNKNOWN, "INTERRUPTED_AFTER_RESERVATION", confirmedCount)
                else failKnown("INTERRUPTED", MessageOutcome.CANCELLED)
            } catch (failure: Exception) {
                RuntimeLog.fault("数据", "消息任务保存", "STORAGE_UNCONFIRMED; ${failure.javaClass.simpleName}", service)
                MessageResult(MessageOutcome.RETRYABLE, "STORAGE_UNCONFIRMED")
            }
        } catch (e: Exception) {
            runCatching {
                if (e is ConversationDataException)
                    RuntimeLog.fault("数据", "消息事务", e.code.name, service)
                else RuntimeLog.fault("消息", "事务结果", "MESSAGE_EXECUTION_EXCEPTION", service)
            }
            result = if (dispatched) MessageResult(MessageOutcome.SEND_UNKNOWN, "RESERVATION_OR_SEND_UNCERTAIN", confirmedCount)
            else try {
                failKnown(if (e is ConversationDataException) "DATA_" + e.code.name else "EXECUTION_FAILED", MessageOutcome.FAILED)
            } catch (failure: Exception) {
                RuntimeLog.fault("数据", "消息任务保存", "STORAGE_UNCONFIRMED; ${failure.javaClass.simpleName}", service)
                MessageResult(MessageOutcome.RETRYABLE, "STORAGE_UNCONFIRMED")
            }
        }
        try {
            return result
        } finally {
            releaseRoot()
        }
    }

    /** Null means a new native outgoing node confirmed send; otherwise return the actual failure reason. */
    private fun verifyActualSend(
        previous: Set<String>,
        boundary: Long
    ): String? {
        var change = boundary
        while (active()) {
            val page = readRoot()
            if (page != null) {
                if (!target.matches(page)) {
                    RuntimeLog.fault("消息", "发送确认", "SEND_NOT_CONFIRMED", service)
                    return "SEND_NOT_CONFIRMED"
                }
                if (MessageParser.newOutgoingSendFailed(page, previous)) {
                    RuntimeLog.fault("消息", "发送确认", "SEND_EXPLICIT_FAILURE", service)
                    return "SEND_EXPLICIT_FAILURE"
                }
                if (MessageParser.newOutgoingNodeId(page, previous) != null)
                    return null
            }
            if (!awaitChange(change)) {
                RuntimeLog.normal("消息", "发送确认", "等待结束; 发送未确认")
                return "SEND_NOT_CONFIRMED"
            }
            change = currentChange()
        }
        RuntimeLog.normal("消息", "发送确认", "INTERRUPTED; 发送未确认")
        return "SEND_NOT_CONFIRMED"
    }

    private fun recover(
        taskId: String
    ): MessageResult {
        val result = if (data.unresolvedDispatch(scope, taskId) == null)
            MessageResult(MessageOutcome.RETRYABLE, "NO_UNKNOWN_RESERVATION")
        else MessageResult(MessageOutcome.SEND_UNKNOWN, "READ_ONLY_RECOVERY_UNCONFIRMED")
        RuntimeLog.normal("消息", "恢复结果", "${result.outcome}: ${result.reason}")
        return result
    }
}
