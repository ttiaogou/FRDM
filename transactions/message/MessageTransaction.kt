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
    val visitId: String = taskId,
    val previous: MessageResult? = null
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
    rows: List<MessageRow>,
    batch: String,
    at: Long
): List<MessageEvidence> {
    // Storage needs a unique ordinal within its own batch, not a native message identity.
    return rows.mapIndexed { index, row ->
        MessageEvidence(
            batch, index, row.visualIdentity, row.contentRevision, null,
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
internal fun currentReplyRange(rows: List<MessageRow>): List<Int>? {
    val boundary = rows.indexOfLast { it.direction == MessageDirection.OUTGOING }
    val tail = boundary + 1 until rows.size
    val incoming = tail.filter { rows[it].direction == MessageDirection.INCOMING }
    return incoming.takeUnless { it.isEmpty() && tail.any { i -> rows[i].direction == MessageDirection.UNKNOWN } }
}

/** Same-page visit. The direct caller supplies a task and its actual stop condition. */
class MessageResult(val outcome: MessageOutcome, val appended: List<MessageEvidence> = emptyList(),
                    val rowCount: Int? = null)

interface MessageTransaction {
    fun execute(request: MessageRequest, admittedPage: AccessibilityNodeInfo? = null): MessageResult
    fun collectBeforeReturn(receipt: MessageResult): MessageResult
}

fun createMessageTransaction(
    service: AccessibilityService,
    gestureTool: GestureApi,
    input: TextInput,
    ai: AiReplyGenerator,
    data: ConversationReplies,
    ocr: OcrRecognition,
    target: MessageTarget,
    filterKeywords: () -> String
): MessageTransaction = MessageTransactionImpl(service, gestureTool, input, ai, data, ocr, target, filterKeywords)

internal class MessageTransactionImpl(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val input: TextInput,
    private val ai: AiReplyGenerator,
    private val data: ConversationReplies,
    private val ocr: OcrRecognition,
    private val target: MessageTarget,
    private val filterKeywords: () -> String
) : MessageTransaction {
    private val scope = target.scope




    private class Frame(
        val rows: List<MessageEvidence>,
        val observation: MessageObservation?,
        val currentRange: List<MessageEvidence>?
    )

    private fun keywords() = filterKeywords().lineSequence().map(String::trim)
        .filter(String::isNotEmpty).toList()

    private fun filterMessages(rows: List<MessageEvidence>, keywords: List<String>) =
        rows.filterNot { row ->
            row.direction == Direction.INCOMING && keywords.any { keyword ->
                row.qualifiedText()?.contains(keyword) == true || row.rawText?.contains(keyword) == true
            }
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
    private fun recognizeMessages(
        page: AccessibilityNodeInfo,
        native: MessageObservation,
        requested: List<Int>?
    ): MessageObservation {
        val range = requested.orEmpty()
        val first = range.firstOrNull() ?: return native
        if (range.none { i ->
                native.rows[i].let { it.ocrRegion != null || !it.textProjection.isNullOrBlank() }
            }) return native
        // Reply text and its nearest readable predecessor determine the OCR range.
        val start = (first - 1 downTo 0).firstOrNull { i ->
            native.rows[i].let {
                it.direction in setOf(MessageDirection.INCOMING, MessageDirection.OUTGOING) && !it.textProjection.isNullOrBlank()
            }
        }?.plus(1) ?: 0
        val candidates = native.rows.filterIndexed { i, row ->
            i >= start && row.ocrRegion != null &&
                row.direction != MessageDirection.UNKNOWN
        }
        if (candidates.isEmpty()) return native
        fun complete(image: Bitmap?, source: Rect) =
            MessageParser.complete(native, candidates, image, source, ocr,
                precedingTextBefore = first)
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
            val failures = ArrayList<String>()
            var transferred = false
            try {
                MessageParser.complete(native, candidates, pixels, source, ocr, first) { failure, area, box ->
                    failures.add("${failure.name}; target=${area.toShortString()}; crop=${box?.toShortString()}")
                }
            } finally {
                if (failures.isNotEmpty()) {
                    val result = "source=${source.toShortString()}; image=${pixels.width}x${pixels.height}; " +
                        failures.joinToString(" | ")
                    if (pixels !== bitmap) {
                        transferred = RuntimeLog.ownedImage("OCR", "裁剪故障", result, pixels)
                    } else {
                        RuntimeLog.fault("OCR", "裁剪故障", result + "; attachment unavailable")
                    }
                }
                if (pixels !== bitmap && !transferred) pixels.recycle()
            }
        }
    }


    private fun frame(
        observed: MessageObservation,
        requested: List<Int>?
    ): Frame {
        val raw = bindObservation(observed.rows, UUID.randomUUID().toString(), System.currentTimeMillis())
        // OCR supplies content for the already selected native rows, not a new reply range.
        val currentRange = requested?.map(raw::get)
        return Frame(raw, observed, currentRange)
    }

    override fun execute(request: MessageRequest, admittedPage: AccessibilityNodeInfo?): MessageResult {
        if (!active()) {
            RuntimeLog.normal("消息", "事务结果", "INTERRUPTED")
            return MessageResult(MessageOutcome.CANCELLED)
        }
        var taskId = request.taskId
        var pendingSend = false
        var confirmedCount = 0
        var receiptsSaved = true
        var result: MessageOutcome
        var before = request.previous?.rowCount

        fun recordNotSent(index: Int, action: String) {
            pendingSend = false
            try {
                data.recordNotSent(scope, taskId, index, action)
            } catch (e: Exception) {
                RuntimeLog.fault("数据", "未发送事实保存", "STORAGE_UNCONFIRMED")
            }
        }
        try {
            result = run execution@{
                val next = request.previous?.appended
                val initial = if (next != null) {
                    Frame(next, null, next.filter { it.direction == Direction.INCOMING })
                } else {
                val page = admittedPage ?: readRoot()?.takeIf { target.matches(it) }
                val native = page?.let { MessageParser.parse(it) }
                if (page == null || native == null ||
                    native.status !in setOf(ObservationStatus.COMPLETE, ObservationStatus.PARTIAL, ObservationStatus.OCR_REQUIRED)) {
                    if (!active()) throw InterruptedException()
                    RuntimeLog.fault("消息", "采集未完成", "MESSAGE_INTAKE_UNAVAILABLE")
                    return@execution MessageOutcome.FAILED
                }
                // Older rows remain readable facts, but cannot become current reply targets.
                if (native.atLatest != true) {
                    RuntimeLog.fault("消息", "回复范围", "LATEST_RANGE_UNCONFIRMED; rows=${native.rows.size}; latest=${native.atLatest}")
                    return@execution MessageOutcome.RETRYABLE
                }
                before = native.rowCount
                val requested = currentReplyRange(native.rows)
                val observed = recognizeMessages(page, native, requested)
                frame(observed, requested)
                }
                RuntimeLog.normal("消息", "消息采集", "status=${initial.observation?.status}; rows=${initial.rows.size}; replyRows=${initial.currentRange.orEmpty().size}")
                var existing = if (request.previous == null)
                    data.unresolvedVisitReply(scope, request.visitId) ?: data.replyFacts(scope, taskId)
                else data.replyFacts(scope, taskId)
                existing?.let { taskId = it.request.taskId }
                // A proved empty/nontext current range is normal, not missing unread text.
                if (existing == null &&
                    initial.currentRange?.all { it.nonReplyMedia } == true
                ) {
                    if (!active()) {
                        RuntimeLog.normal("消息", "事务中断", "INTERRUPTED")
                        return@execution MessageOutcome.CANCELLED
                    }
                    val reason = "CURRENT_RANGE_NO_TEXT"
                    RuntimeLog.normal("消息", "无需回复", reason)
                    return@execution MessageOutcome.NO_REPLY
                }
                var context: List<ContextMessage> = emptyList()
                var replyTargetIndices: Set<Int> = emptySet()
                if (existing == null || existing.state == TaskState.PENDING && !existing.safetyTerminal && existing.segments.isEmpty()) {
                    val stored = if (existing == null) {
                        val selected = initial.currentRange.orEmpty().filter {
                            it.direction == Direction.INCOMING && !it.nonReplyMedia && it.qualifiedText() != null
                        }
                        if (selected.isEmpty()) {
                            val reason = if (initial.currentRange == null) "CURRENT_REPLY_RANGE_UNPROVEN" else "REPLY_TEXT_UNAVAILABLE"
                            RuntimeLog.fault("消息", "回复目标", "$reason; status=${initial.observation?.status}; rows=${initial.rows.size}; replyRows=${initial.currentRange.orEmpty().size}; OCR failures=${initial.observation?.rows.orEmpty().mapNotNull { it.ocrEvidence?.failure }}")
                            return@execution MessageOutcome.RETRYABLE
                        }
                        val keywords = keywords()
                        val retained = filterMessages(selected, keywords)
                        if (retained.isEmpty()) {
                            RuntimeLog.normal("消息", "无需回复", "KEYWORD_FILTERED")
                            return@execution MessageOutcome.NO_REPLY
                        }
                        val (created, observedContext) = data.enqueue(scope, taskId, retained,
                            filterMessages(initial.rows, keywords), request.visitId)
                        existing = created
                        observedContext
                    } else data.taskContext(scope, taskId)
                    val selectedTargets = checkNotNull(existing).request.replyTargets
                    val ids = selectedTargets.mapTo(HashSet()) { it.messageId }
                    context = if (request.includeHistory) stored
                    else stored.filter { it.stableMessageId in ids || it.direction == Direction.TIME }
                    replyTargetIndices = context.indices.filterTo(HashSet()) { index ->
                        val message = context[index]
                        message.stableMessageId in ids
                    }
                }
                val task = checkNotNull(existing)
                when {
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
                if (task.segments.isNotEmpty()) {
                    RuntimeLog.normal("消息", "任务状态", "HISTORICAL_DRAFT_NOT_REPLAYED")
                    return@execution MessageOutcome.RETRYABLE
                }
                // Generation consumes only detached conversation context.
                releaseRoot()
                val aiRequest = AiRequest(
                    context.map {
                        AiMessage(
                            when (it.direction) {
                                Direction.INCOMING -> AiRole.USER
                                Direction.TIME -> AiRole.TIME
                                else -> AiRole.ASSISTANT
                            },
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
                    else RuntimeLog.fault("AI", "生成结果", "${decision.code}; attempts=${decision.attempts}")
                    return@execution (if (decision.code == AiError.CANCELLED) MessageOutcome.CANCELLED else MessageOutcome.FAILED)
                }
                if (decision is AiResult.NoReply) {
                    RuntimeLog.normal("AI", "生成结果", "NO_REPLY; attempts=${decision.attempts}")
                    return@execution MessageOutcome.NO_REPLY
                }
                decision as AiResult.Decision
                if (decision.localFallback) RuntimeLog.fault("AI", "生成结果", "LOCAL_FALLBACK; attempts=${decision.attempts}")
                else RuntimeLog.normal("AI", "生成结果", "REMOTE; attempts=${decision.attempts}")
                val generation = if (decision.localFallback) ReplyTask.Generation.LOCAL_FALLBACK
                    else ReplyTask.Generation.REMOTE
                val draft = decision.draft.lines().map(String::trim).filter(String::isNotEmpty)
                val segments = data.prepare(scope, taskId, draft, generation = generation).segments
                var sendAfter = before
                for (segment in segments) {
                    val index = segment.index
                    val text = checkNotNull(segment.originalText)
                    val inputPage = readRoot()
                    val editor = inputPage?.takeIf { target.matches(it) }
                        ?.let(MomoComposer::resolveEditor)
                    if (editor == null) {
                        if (!active()) throw InterruptedException()
                        RuntimeLog.fault("消息", "输入目标", "INPUT_CONTROL_UNAVAILABLE")
                        return@execution MessageOutcome.FAILED
                    }
                    val entered = try {
                        RuntimeLog.normal("消息", "输入目标", "输入控件已识别")
                        input.enter(editor, text).also { result ->
                            val inputFact = "${result.status}; confirmed=${result.confirmedUtf16Length}" +
                                (result.detail?.let { "; detail=$it" } ?: "")
                            if (result.status == InputStatus.COMPLETE || result.status == InputStatus.CANCELLED)
                                RuntimeLog.normal("文本输入", "输入结果", inputFact)
                            else RuntimeLog.fault("文本输入", "输入结果", inputFact)
                        }
                    } finally { editor.recycle() }
                    if (entered.status != InputStatus.COMPLETE)
                        return@execution (if (entered.status == InputStatus.CANCELLED) MessageOutcome.CANCELLED else MessageOutcome.FAILED)
                    val ready = readRoot()
                    val button = ready?.takeIf { target.matches(it) }
                        ?.let(MomoComposer::resolveSend)
                    if (ready == null || button == null) {
                        if (!active()) throw InterruptedException()
                        RuntimeLog.fault("消息", "发送目标", "SEND_CONTROL_UNAVAILABLE")
                        return@execution MessageOutcome.FAILED
                    }
                    RuntimeLog.normal("消息", "发送目标", "发送控件已识别")
                    val action = UUID.randomUUID().toString()
                    // Persist uncertainty before the irreversible physical action.
                    try {
                        data.recordSendUnknown(scope, taskId, index, action)
                    } catch (e: Exception) {
                        RuntimeLog.fault("数据", "发送前事实保存", "STORAGE_UNCONFIRMED")
                        return@execution MessageOutcome.FAILED
                    }
                    pendingSend = true
                    val gesture = gestureTool.tap(service, ready, button, requestId = action,
                        durationMs = Random.nextLong(80, 121), description = "message-send")
                    if (gesture == GestureStatus.NOT_DISPATCHED) {
                        recordNotSent(index, action)
                        return@execution MessageOutcome.FAILED
                    }
                    val sent = verifyActualSend(sendAfter)
                    when (sent.status) {
                        MessageParser.SendStatus.FAILED -> {
                            recordNotSent(index, action)
                            return@execution MessageOutcome.FAILED
                        }
                        MessageParser.SendStatus.UNKNOWN -> return@execution MessageOutcome.SEND_UNKNOWN
                        MessageParser.SendStatus.SUCCESS -> Unit
                    }
                    sendAfter = sent.rowCount
                    pendingSend = false
                    confirmedCount++
                    RuntimeLog.normal("消息", "文本发送", "实际发送回读已确认")
                    val saved = try {
                        data.recordSent(scope, taskId, index, action)
                        true
                    } catch (e: Exception) {
                        RuntimeLog.fault("数据", "发送回执保存", "SEND_CONFIRMED; STORAGE_UNCONFIRMED")
                        false
                    }
                    if (!saved) receiptsSaved = false
                    if (saved)
                        RuntimeLog.normal("消息", "文本发送", "发送回执已保存; confirmedSegments=$confirmedCount")
                    if (!active()) throw InterruptedException()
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
                RuntimeLog.fault("数据", "消息事务", e.code.name)
            else RuntimeLog.fault("消息", "事务结果", "MESSAGE_EXECUTION_EXCEPTION")
            result = if (pendingSend) MessageOutcome.SEND_UNKNOWN
            else MessageOutcome.FAILED
        }
        try {
            val outcome = when {
                !receiptsSaved && result == MessageOutcome.SENT -> MessageOutcome.RETRYABLE
                result == MessageOutcome.NO_REPLY && request.previous == null &&
                    taskId != request.taskId &&
                    data.replyFacts(scope, request.taskId)?.state == TaskState.COMPLETED ->
                    MessageOutcome.ALREADY_COMPLETED
                else -> result
            }
            return MessageResult(outcome, rowCount = before)
        } finally {
            releaseRoot()
        }
    }

    override fun collectBeforeReturn(receipt: MessageResult): MessageResult {
        try {
            val page = readRoot()?.takeIf(target::matches)
            val before = receipt.rowCount
            val native = if (page != null && before != null) MessageParser.parse(page, before) else null
            if (!active()) throw InterruptedException()
            if (page == null || native == null || native.atLatest != true) {
                RuntimeLog.fault("消息", "新增采集", "APPEND_RANGE_UNAVAILABLE")
                return MessageResult(MessageOutcome.FAILED)
            }
            val recognized = recognizeMessages(page, native, native.rows.indices.filter {
                native.rows[it].direction == MessageDirection.INCOMING
            })
            val facts = bindObservation(recognized.rows, UUID.randomUUID().toString(), System.currentTimeMillis())
            val retained = filterMessages(facts, keywords())
            data.recordAppended(scope, retained)
            if (native.status == ObservationStatus.TRUNCATED || native.rows.any { it.direction == MessageDirection.UNKNOWN }) {
                RuntimeLog.fault("消息", "新增采集", "APPEND_RANGE_INCOMPLETE")
                return MessageResult(MessageOutcome.FAILED, facts, before)
            }
            RuntimeLog.normal("消息", "返回前新增采集", "rows=${facts.size}")
            return MessageResult(receipt.outcome, retained, native.rowCount)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return MessageResult(MessageOutcome.CANCELLED)
        } catch (_: java.util.concurrent.CancellationException) {
            return MessageResult(MessageOutcome.CANCELLED)
        } catch (_: Exception) {
            RuntimeLog.fault("消息", "新增采集", "HISTORY_INTAKE_FAILED")
            return MessageResult(MessageOutcome.FAILED)
        } finally {
            releaseRoot()
        }
    }

    private fun verifyActualSend(previous: Int?): MessageParser.SendEvidence {
        releaseRoot()
        val page = service.rootInActiveWindow?.also { currentRoot = it }
        val evidence = if (page != null && target.matches(page))
            MessageParser.outgoingSendEvidence(page, previous)
        else MessageParser.SendEvidence(MessageParser.SendStatus.UNKNOWN)
        when (evidence.status) {
            MessageParser.SendStatus.FAILED ->
                RuntimeLog.fault("消息", "发送确认", "SEND_EXPLICIT_FAILURE")
            MessageParser.SendStatus.UNKNOWN ->
                RuntimeLog.fault("消息", "发送确认", "SEND_UNCONFIRMED")
            MessageParser.SendStatus.SUCCESS -> Unit
        }
        return evidence
    }

}
