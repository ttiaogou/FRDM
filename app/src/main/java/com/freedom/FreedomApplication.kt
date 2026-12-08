package com.freedom

import android.app.Application
import com.freedom.ai.api.AiModelSystem
import com.freedom.conversation.api.ConversationData
import com.freedom.conversation.api.DataFactKind
import com.freedom.input.api.TextInput
import com.freedom.transactions.message.MessageTarget
import com.freedom.transactions.message.MessageTransaction
import com.freedom.transactions.message.MessageOutcome
import com.freedom.accessibility.api.AccessibilityAccess
import com.freedom.accessibility.api.AccessibilityDiagnosticKind
import com.freedom.observation.api.Observation
import com.freedom.observation.event.ObservationCorrelation
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationResult
import com.freedom.ocr.OcrManager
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
    /** Lazily created, process-owned OCR Binder/request manager shared by every OCR UI entry. */
    val ocrManager: OcrManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OcrManager.shared(this, BuildConfig.VERSION_CODE.toLong())
    }

    /** One process-owned AI boundary; neither UI nor future business constructs another store. */
    val aiModel: AiModelSystem by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AiModelSystem(this) { fact ->
            val observation = Observation.forProcess(File(filesDir, "observation"))
            observation?.submit(ObservationRecord(
                if (fact.code in setOf("ATTEMPT", "REPLY", "WAIT", "DO_NOT_REPLY")) ObservationLevel.INFO else ObservationLevel.WARN,
                "ai.generation", "MODEL_ATTEMPT",
                when (fact.code) {
                    "ATTEMPT" -> ObservationResult.UNKNOWN
                    "REPLY", "WAIT", "DO_NOT_REPLY" -> ObservationResult.SUCCESS
                    "CANCELLED" -> ObservationResult.CANCELLED
                    else -> ObservationResult.FAILURE
                },
                reason = fact.code,
                correlation = ObservationCorrelation(taskId = fact.taskDigest, actionId = fact.requestDigest),
                attributes = mapOf("provider" to fact.provider.name, "attempt" to fact.attempt.toString()),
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
            val successful = fact.outcome in setOf(MessageOutcome.SENT, MessageOutcome.NO_REPLY, MessageOutcome.ALREADY_COMPLETED)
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
