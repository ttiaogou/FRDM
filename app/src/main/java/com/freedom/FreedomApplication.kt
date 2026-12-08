package com.freedom

import android.app.Application
import com.freedom.ai.api.AiModelSystem
import com.freedom.conversation.api.ConversationData
import com.freedom.conversation.api.DataFactKind
import com.freedom.input.api.TextInput
import com.freedom.transactions.message.MessageTarget
import com.freedom.transactions.message.MessageTransaction
import com.freedom.transactions.message.MessageOutcome
import com.freedom.transactions.message.MessageRequest
import com.freedom.transactions.conversation.ConversationEntry
import com.freedom.transactions.conversation.ConversationTransaction
import com.freedom.accessibility.api.AccessibilityAccess
import com.freedom.accessibility.api.AccessibilityDiagnosticKind
import com.freedom.observation.api.Observation
import com.freedom.observation.event.ObservationCorrelation
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationResult
import com.freedom.ocr.OcrManager
import com.freedom.ocr.OcrDiagnosticEvent
import com.freedom.runtime.api.PublicRuntime
import com.freedom.runtime.api.RuntimeFactOutcome
import com.freedom.observation.event.ObservationAttachment
import com.freedom.observation.event.AttachmentAvailability
import com.freedom.runtime.control.PublicRuntimeImpl
import com.freedom.gesture.api.AndroidGestureSystem
import java.io.File

/** Composition only: starts before either the Activity or the system accessibility service. */
class FreedomApplication : Application() {
    lateinit var runtime: PublicRuntime
        private set
    /** Process-owned OCR manager and one observation subscription; no Activity lifetime coupling. */
    val ocrManager: OcrManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val observation = runCatching { Observation.forProcess(File(filesDir, "observation")) }.getOrNull()
        OcrManager.shared(this, BuildConfig.VERSION_CODE.toLong()).also { manager ->
            manager.addDiagnosticListener { event ->
                // The listener lives with the process; observation never determines recognition success.
                observation?.let { source ->
                    runCatching { ocrObservationRecords(event).forEach { source.submit(it) } }
                }
            }
        }
    }

    /** One process-owned AI boundary; neither UI nor future business constructs another store. */
    val aiModel: AiModelSystem by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AiModelSystem(this) { fact ->
            val observation = Observation.forProcess(File(filesDir, "observation"))
            observation?.submit(ObservationRecord(
                if (fact.code in setOf("ATTEMPT", "REPLY", "LOCAL_FALLBACK")) ObservationLevel.INFO else ObservationLevel.WARN,
                "ai.generation", "MODEL_ATTEMPT",
                when (fact.code) {
                    "ATTEMPT" -> ObservationResult.UNKNOWN
                    "REPLY", "LOCAL_FALLBACK" -> ObservationResult.SUCCESS
                    "WAIT", "DO_NOT_REPLY" -> ObservationResult.UNKNOWN
                    "CANCELLED" -> ObservationResult.CANCELLED
                    else -> ObservationResult.FAILURE
                },
                reason = fact.code,
                correlation = ObservationCorrelation(taskId = fact.taskDigest, actionId = fact.requestDigest),
                attributes = fact.attributes + mapOf("provider" to fact.provider.name, "attempt" to fact.attempt.toString()),
                nonSensitiveContentConfirmed = true
            ))
        }
    }

    /** Process-owned conversation storage. Observation consumes facts only. */
    val conversationData: ConversationData by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ConversationData(this) { fact ->
            val observation = Observation.forProcess(File(filesDir, "observation"))
            val failure = fact.kind in setOf(DataFactKind.STORAGE_FAILED, DataFactKind.CAPACITY_REACHED, DataFactKind.TASK_FAILED)
            observation?.submit(ObservationRecord(
                if (failure) ObservationLevel.WARN else ObservationLevel.INFO,
                "conversation.storage", fact.kind.name,
                if (failure) ObservationResult.FAILURE
                else if (fact.kind == DataFactKind.DISPATCH_RESERVED) ObservationResult.UNKNOWN
                else ObservationResult.SUCCESS,
                correlation = ObservationCorrelation(taskId = fact.taskDigest),
                nonSensitiveContentConfirmed = true
            ))
        }
    }

    private val textInput by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { TextInput(runtime) }

    /** A transaction instance per selected conversation. Only its direct parent authorizes it. */
    fun messageTransaction(target: MessageTarget): MessageTransaction =
        MessageTransaction(runtime, textInput, aiModel, conversationData, ocrManager, target) { fact ->
            val source = Observation.forProcess(File(filesDir, "observation"))
            val successful = fact.outcome in setOf(MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED)
            source?.submit(ObservationRecord(
                if (successful) ObservationLevel.INFO else ObservationLevel.WARN,
                "message.transaction", fact.outcome.name,
                when {
                    successful -> ObservationResult.SUCCESS
                    fact.outcome == MessageOutcome.SEND_UNKNOWN -> ObservationResult.UNKNOWN
                    fact.outcome == MessageOutcome.CANCELLED -> ObservationResult.CANCELLED
                    else -> ObservationResult.FAILURE
                },
                reason = fact.reason,
                correlation = ObservationCorrelation(generation = fact.generation, taskId = fact.taskDigest,
                    transactionId = fact.transactionId),
                nonSensitiveContentConfirmed = true
            ))
        }

    /** Called only by an admitted main business, never starts a task by itself. */
    fun conversationTransaction(entry: ConversationEntry, request: MessageRequest): ConversationTransaction =
        ConversationTransaction(runtime, entry, request, ::messageTransaction)

    override fun onCreate() {
        super.onCreate()
        val runtimeImpl = PublicRuntimeImpl(AccessibilityAccess.client(this))
        runtime = runtimeImpl
        AccessibilityAccess.installGestureHost { service, connectionGeneration ->
            val engine = AndroidGestureSystem.create(service, runtimeImpl.gestureGuard(connectionGeneration))
            runtimeImpl.bindGestureHost(connectionGeneration, engine)
        }
        val observation = try { Observation.forProcess(File(filesDir, "observation")) }
            catch (_: Exception) { null }
        // Only the process host knows observation. The runtime remains removable/portable.
        runtimeImpl.installObservationSink { fact ->
            val source = observation ?: return@installObservationSink
            val attributes = mutableMapOf<String, String>()
            fact.connectionGeneration?.let { attributes["connection_generation"] = it.toString() }
            fact.configurationGeneration?.let { attributes["configuration_generation"] = it.toString() }
            fact.windowRevision?.let { attributes["window_revision"] = it.toString() }
            source.submit(ObservationRecord(
                if (fact.outcome == RuntimeFactOutcome.FAILURE || fact.outcome == RuntimeFactOutcome.UNKNOWN)
                    ObservationLevel.WARN else ObservationLevel.INFO,
                "runtime.foundation", fact.kind.name,
                when (fact.outcome) {
                    RuntimeFactOutcome.SUCCESS -> ObservationResult.SUCCESS
                    RuntimeFactOutcome.FAILURE -> ObservationResult.FAILURE
                    RuntimeFactOutcome.CANCELLED -> ObservationResult.CANCELLED
                    RuntimeFactOutcome.UNKNOWN -> ObservationResult.UNKNOWN
                },
                reason = fact.reason,
                correlation = ObservationCorrelation(
                    runId = "run-${fact.generation}", generation = fact.generation,
                    taskId = fact.taskId, transactionId = fact.transactionId, actionId = fact.actionId,
                    pageIdentity = fact.pageVersion?.let { "page-$it" },
                    windowIdentity = fact.windowId?.let { "window-$it" }
                ),
                attributes = attributes,
                attachments = if (fact.evidenceMissing) listOf(
                    ObservationAttachment("screenshot", "screenshot.png", "image/png", 0L,
                        availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = "CAPTURE_NOT_IMPLEMENTED"),
                    ObservationAttachment("node-tree", "node-tree.json", "application/json", 0L,
                        availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = "NO_RETAINED_FAULT_SNAPSHOT")
                ) else emptyList(),
                nonSensitiveContentConfirmed = true
            ))
        }
        AccessibilityAccess.installDiagnosticSink { fact ->
            val source = observation ?: return@installDiagnosticSink
            val failure = fact.kind == AccessibilityDiagnosticKind.CONFIGURATION_FAILED ||
                fact.kind == AccessibilityDiagnosticKind.QUERY_REJECTED
            val warning = failure || fact.kind == AccessibilityDiagnosticKind.QUERY_PARTIAL ||
                fact.kind == AccessibilityDiagnosticKind.EVENT_OVERFLOW
            val attributes = mutableMapOf(
                "configuration_generation" to fact.configurationGeneration.toString(),
                "count" to fact.count.toString()
            )
            fact.eventStats?.let {
                attributes["coalesced"] = it.coalesced.toString()
                attributes["overflow_content"] = it.overflowContent.toString()
                attributes["overflow_window"] = it.overflowWindow.toString()
                attributes["stale_discarded"] = it.staleDiscarded.toString()
                attributes["observer_failures"] = it.observerFailures.toString()
            }
            source.submit(ObservationRecord(
                if (warning) ObservationLevel.WARN else ObservationLevel.INFO,
                "accessibility.foundation", fact.kind.name,
                if (failure) ObservationResult.FAILURE else if (warning) ObservationResult.UNKNOWN
                else ObservationResult.SUCCESS,
                reason = fact.reason?.name,
                correlation = ObservationCorrelation(generation = fact.connectionGeneration),
                attributes = attributes,
                nonSensitiveContentConfirmed = true // only fixed diagnostic codes and numeric counters
            ))
        }
    }
}

internal fun ocrObservationRecord(event: OcrDiagnosticEvent): ObservationRecord {
    val result = when (event.result) {
        "SUCCESS", "EMPTY", "EMPTY_RESULT" -> ObservationResult.SUCCESS
        "CANCELLED", "INVALIDATED", "REQUEST_CANCELLED", "REQUEST_INVALIDATED" -> ObservationResult.CANCELLED
        "FAILURE", "FAILED", "TIMEOUT" -> ObservationResult.FAILURE
        "PLUGIN_END" -> if (event.droppedRecords == 0) ObservationResult.SUCCESS else ObservationResult.UNKNOWN
        else -> if (event.failureKind != null) ObservationResult.FAILURE else ObservationResult.UNKNOWN
    }
    val level = when (event.level) {
        "ERROR" -> ObservationLevel.ERROR
        "WARN" -> ObservationLevel.WARN
        "DEBUG" -> ObservationLevel.DEBUG
        else -> ObservationLevel.INFO
    }
    val attributes = buildMap {
        put("ocr_result", event.result)
        event.attempt?.let { put("attempt", it.toString()) }
        event.phase?.let { put("phase", it) }
        event.failureKind?.let { put("failure_kind", it.name) }
        event.elapsedMs?.let { put("elapsed_ms", it.toString()) }
        event.receivedRecords?.let { put("diagnostic_records_received", it.toString()) }
        event.droppedRecords?.let { put("diagnostic_records_dropped", it.toString()) }
        event.previousState?.let { put("previous_state", it.name) }
        event.stateSequence?.let { put("state_sequence", it.toString()) }
        event.stateElapsedRealtimeMs?.let { put("state_elapsed_realtime_ms", it.toString()) }
    }
    return ObservationRecord(
        level = level,
        component = "ocr.host",
        eventType = event.code,
        result = result,
        reason = event.failureKind?.name,
        message = event.code,
        correlation = ObservationCorrelation(requestId = event.requestId, traceId = event.correlationId),
        stage = event.phase,
        attributes = attributes,
        nonSensitiveContentConfirmed = true,
    )
}

/**
 * Respect the existing Observation contract (16 attributes, 128 characters per value).
 * Keep all fixed performance fields, split only oversized series, and retain the original
 * request/attempt identity in every group. No second storage or export path is introduced.
 */
internal fun ocrObservationRecords(event: OcrDiagnosticEvent): List<ObservationRecord> {
    val record = ocrObservationRecord(event)
    if (event.performanceFields.isEmpty()) return listOf(record)
    val fields = event.performanceFields.flatMap { (label, value) ->
        val key = label.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase(java.util.Locale.ROOT)
        val parts = value.chunked(112)
        if (parts.size <= 1) listOf(key to value)
        else parts.mapIndexed { index, part -> "${key}_part_${index + 1}" to part }
    }
    // Reserve one slot for the group index; preserve all base attributes.
    val groupSize = minOf(8, 16 - record.attributes.size - 1)
    return fields.chunked(groupSize).mapIndexed { index, group ->
        record.copy(attributes = record.attributes + ("metric_group" to (index + 1).toString()) + group.toMap())
    }
}
