package com.freedom

import android.app.Activity
import android.app.Application
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.AccessibilityFaultScreenshot
import com.freedom.accessibility.api.AccessibilityFaultContext
import com.freedom.accessibility.api.readFaultScreenshot
import com.freedom.accessibility.api.AccessibilityFaultNodes
import com.freedom.accessibility.api.readFaultNodes
import com.freedom.observation.api.ObservationFaultBounds
import com.freedom.observation.api.ObservationFaultNode
import com.freedom.observation.api.ObservationFaultImage
import com.freedom.observation.api.ObservationFaultScene
import com.freedom.observation.api.ObservationFaultRequest
import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.ai.api.AiModelSystem
import com.freedom.ai.api.AiConfiguration
import com.freedom.conversation.api.ConversationData
import com.freedom.conversation.api.DataFact
import com.freedom.conversation.api.DataFactKind
import com.freedom.input.api.TextInput
import com.freedom.input.api.InputStatus
import com.freedom.transactions.message.MessageTarget
import com.freedom.transactions.message.MessageTransaction
import com.freedom.transactions.message.createMessageTransaction
import com.freedom.transactions.message.MessageOutcome
import com.freedom.transactions.message.MessageRequest
import com.freedom.transactions.conversation.ConversationEntry
import com.freedom.transactions.conversation.ConversationTransaction
import com.freedom.transactions.conversation.createConversationTransaction
import com.freedom.transactions.dynamic.createDynamicDetailTransaction
import com.freedom.business.privatemessages.createPrivateMessagesBusiness
import com.freedom.business.dynamicbrowsing.createDynamicBrowsingBusiness
import com.freedom.business.receivedgreetings.createReceivedGreetingsBusiness
import com.freedom.business.nearbybrowse.createNearbyBrowseBusiness
import com.freedom.transactions.profile.createProfileVisitTransaction
import com.freedom.business.receivedgreetings.GreetingConfiguration
import com.freedom.accessibility.api.AccessibilityAccess
import com.freedom.accessibility.api.AccessibilityDiagnosticKind
import com.freedom.observation.api.Observation
import com.freedom.observation.event.ObservationCorrelation
import com.freedom.observation.event.ObservationCycle
import com.freedom.observation.event.ObservationCyclePhase
import com.freedom.runtime.api.PageSnapshot
import com.freedom.runtime.api.RuntimeFactKind
import com.freedom.runtime.api.RuntimeFact
import com.freedom.ui.floating.FloatingWindowService
import com.freedom.ui.floating.FloatingRunFeedback
import com.freedom.ui.floating.FloatingFactScope
import com.freedom.ui.floating.SourceEventNature
import com.freedom.runtime.api.RuntimeRoundOutcome
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationNature
import com.freedom.observation.event.ObservationFailureClass
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationMetric
import com.freedom.observation.event.ObservationResult
import com.freedom.ocr.OcrManager
import com.freedom.ocr.OcrManagement
import com.freedom.ocr.OcrDiagnosticEvent
import com.freedom.runtime.api.RuntimeControl
import com.freedom.runtime.api.RuntimeFactOutcome
import com.freedom.runtime.control.PublicRuntimeImpl
import com.freedom.gesture.api.AndroidGestureSystem
import java.io.File

/** Composition only: starts before either the Activity or the system accessibility service. */
class FreedomApplication : Application() {
    /** Single optional archive owner. Visual fact consumption remains independent. */
    internal val observationOwner: Observation? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        try {
            Observation.forProcess(File(filesDir, "observation"))
        } catch (_: Exception) {
            null
        }
    }

    internal fun reportFloating(
        event: String,
        success: Boolean,
        reason: String
    ) {
        runCatching {
            observationOwner?.submit(
                ObservationRecord(
                    if (success) ObservationLevel.INFO else ObservationLevel.WARN,
                    "app.floating", event, if (success) ObservationResult.SUCCESS else ObservationResult.FAILURE,
                    reason = reason, nonSensitiveContentConfirmed = true
                )
            )
        }
    }

    private lateinit var runtimeImpl: PublicRuntimeImpl
    internal val runtime: RuntimeControl get() = runtimeImpl

    private val floatingFeedback = FloatingRunFeedback()

    internal fun floatingPresentation() =
        floatingFeedback.presentation(AccessibilityAccess.controls(this).status().bound)

    private fun publishFloating(
        scope: FloatingFactScope?,
        component: String,
        eventType: String,
        reason: String?,
        nature: SourceEventNature,
        normalEvidence: Boolean = false,
        series: String? = null,
        boundary: String? = null
    ) {
        if (scope != null && floatingFeedback.consume(scope, component, eventType, reason, nature,
                normalEvidence, series, boundary)) FloatingWindowService.feedbackChanged()
    }

    private fun publishRuntimeVisual(fact: RuntimeFact, nature: SourceEventNature) {
        val changed = when (fact.kind) {
            RuntimeFactKind.STARTED -> floatingFeedback.start(fact.generation)
            RuntimeFactKind.STOPPED -> floatingFeedback.stop(fact.generation)
            else -> {
                publishFloating(FloatingFactScope(fact.generation, fact.taskId, fact.transactionId,
                    fact.actionId, fact.waitRequestId, fact.connectionGeneration, fact.configurationGeneration),
                    "runtime.foundation", fact.kind.name, fact.reason, nature,
                    normalEvidence = fact.outcome == RuntimeFactOutcome.SUCCESS && fact.kind in setOf(
                        RuntimeFactKind.PAGE_AVAILABLE, RuntimeFactKind.PAGE_SNAPSHOT,
                        RuntimeFactKind.ADMISSION, RuntimeFactKind.ACTION_RESULT,
                        RuntimeFactKind.CHILD_RESULT_CONSUMED),
                    series = "PAGE_SUPPLY".takeIf {
                        fact.kind == RuntimeFactKind.PAGE_AVAILABLE ||
                            fact.kind == RuntimeFactKind.PAGE_UNAVAILABLE && fact.faultConfirmed
                    },
                    boundary = when (fact.kind) {
                        RuntimeFactKind.PAGE_AVAILABLE -> "SERIES_RECOVERED".takeIf { fact.outcome == RuntimeFactOutcome.SUCCESS }
                        RuntimeFactKind.CHILD_RESULT_CONSUMED -> "TRANSACTION_ENDED"
                        RuntimeFactKind.ACTION_CHANNEL_RELEASED -> "ACTION_ENDED"
                        RuntimeFactKind.OWNERSHIP_RELEASED -> "ROUND_ENDED"
                        else -> null
                    })
                false
            }
        }
        if (changed) FloatingWindowService.feedbackChanged()
    }

    internal fun isRunningFromFloating(): Boolean = runtimeImpl.isRunning()

    // A single foreground Activity callback consumes the existing platform lifecycle facts.
    @Volatile internal var onAccessibilityConnectionChanged: (() -> Unit)? = null

    /** The floating user control may stop, but cannot start or acquire business authority. */
    internal fun stopFromFloating(): Boolean {
        if (!runtimeImpl.isRunning()) return false
        runtimeImpl.stop()
        return true
    }

    /** Process-owned OCR manager and one diagnostic listener; no Activity lifetime coupling. */
    internal val ocrManager: OcrManagement get() = ocrOwner

    internal fun prepareOcrAtStartup(activity: Activity) = ocrOwner.startBackgroundPreflight(activity)

    private val ocrOwner: OcrManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val observation = observationOwner
        OcrManager.shared(this, BuildConfig.VERSION_CODE.toLong()) { event: OcrDiagnosticEvent ->
            runCatching {
                val nonFaultNature = ocrNonFaultNature(event)
                val origin = ocrMessageOrigin(event)
                val scope = parseRoundScope(event.diagnosticScope, origin?.first)?.scope
                    ?: origin?.let { FloatingFactScope(it.first) }
                publishFloating(scope?.copy(requestId = event.requestId), "ocr.host", event.code,
                    event.failureKind?.name, sourceNature(event.faultConfirmed, nonFaultNature),
                    normalEvidence = event.result in setOf("SUCCESS", "EMPTY", "EMPTY_RESULT") &&
                        event.code.startsWith("OCR_CLIENT_REQUEST_"))
                if (observation != null) {
                    val occurredAt = System.nanoTime()
                    ocrObservationRecords(event).forEach { record ->
                        // Only recognition facts with an original transaction scope request page evidence.
                        // Management diagnostics do not acquire the current business identity.
                        val fault = if (record.nature != ObservationNature.NORMAL && record.correlation.transactionId != null)
                            ObservationFaultRequest(occurredAt) else null
                        observation.submit(record, fault)
                    }
                }
            }
            Unit
        }
    }

    /** One process-owned AI boundary; neither UI nor future business constructs another store. */
    internal val aiModel: AiConfiguration get() = aiOwner

    private val aiOwner: AiModelSystem by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val source = observationOwner
        AiModelSystem.forProcess(this) { fact ->
            val transportStage = fact.code in setOf(
                "HTTP_CALL_STARTED", "HTTP_OUTPUT_STREAM_REQUESTED", "HTTP_OUTPUT_STREAM_READY",
                "HTTP_REQUEST_BODY_WRITTEN", "HTTP_RESPONSE_HEADERS_REQUESTED", "HTTP_RESPONSE_HEADERS_RECEIVED",
                "HTTP_RESPONSE_BODY_READING", "HTTP_RESPONSE_BODY_READ"
            )
            val nonFaultNature = when (fact.code) {
                "HTTP_CALL_STARTED", "HTTP_OUTPUT_STREAM_REQUESTED", "HTTP_OUTPUT_STREAM_READY",
                "HTTP_REQUEST_BODY_WRITTEN", "HTTP_RESPONSE_HEADERS_REQUESTED", "HTTP_RESPONSE_HEADERS_RECEIVED",
                "HTTP_RESPONSE_BODY_READING", "HTTP_RESPONSE_BODY_READ" -> SourceEventNature.NORMAL
                "HTTP_401", "HTTP_403", "HTTP_404", "HTTP_408", "HTTP_413", "HTTP_429",
                "HTTP_5XX", "HTTP_OTHER", "TIMEOUT", "TRANSPORT",
                "RESPONSE_TOO_LARGE", "EMPTY_OUTPUT", "INVALID_PROTOCOL" -> SourceEventNature.ANOMALY
                else -> null
            }
            publishFloating(parseRoundScope(fact.diagnosticScope)?.scope?.copy(actionId = fact.requestDigest),
                "ai.generation", if (transportStage) "MODEL_TRANSPORT_STAGE" else "MODEL_ATTEMPT",
                fact.code, sourceNature(fact.faultConfirmed, nonFaultNature),
                normalEvidence = fact.code in setOf("REPLY", "LOCAL_FALLBACK", "DO_NOT_REPLY",
                    "HTTP_OUTPUT_STREAM_READY", "HTTP_REQUEST_BODY_WRITTEN",
                    "HTTP_RESPONSE_HEADERS_RECEIVED", "HTTP_RESPONSE_BODY_READ"))
            val observation = source ?: return@forProcess
            val record = ObservationRecord(
                    if (transportStage || fact.code in setOf("ATTEMPT", "REPLY", "LOCAL_FALLBACK")) ObservationLevel.INFO else ObservationLevel.WARN,
                    "ai.generation", if (transportStage) "MODEL_TRANSPORT_STAGE" else "MODEL_ATTEMPT",
                    when (fact.code) {
                        "ATTEMPT", "HTTP_CALL_STARTED", "HTTP_OUTPUT_STREAM_REQUESTED",
                        "HTTP_RESPONSE_HEADERS_REQUESTED", "HTTP_RESPONSE_BODY_READING" -> ObservationResult.UNKNOWN
                        "REPLY", "LOCAL_FALLBACK", "HTTP_OUTPUT_STREAM_READY", "HTTP_REQUEST_BODY_WRITTEN",
                        "HTTP_RESPONSE_HEADERS_RECEIVED", "HTTP_RESPONSE_BODY_READ" -> ObservationResult.SUCCESS
                        "WAIT", "DO_NOT_REPLY" -> ObservationResult.UNKNOWN
                        "CANCELLED" -> ObservationResult.CANCELLED
                        else -> ObservationResult.FAILURE
                    },
                    reason = fact.code,
                    correlation = ObservationCorrelation(taskId = fact.taskDigest, actionId = fact.requestDigest),
                    attributes = buildMap {
                        fact.provider?.let { put("provider", it.name) }
                        put("attempt", fact.attempt.toString())
                    },
                    faultClass = ObservationFailureClass.UNKNOWN.takeIf { fact.faultConfirmed },
                    nonFaultNature = nonFaultNature?.toObservationNature(),
                    metric = fact.attributes["elapsedMs"]?.toLongOrNull()?.takeIf { it >= 0L }
                        ?.let { ObservationMetric("ai_attempt_duration", it.toDouble(), "ms") },
                    nonSensitiveContentConfirmed = true
                ).inRound(fact.diagnosticScope)
            groupedObservationFields(record, fact.attributes.entries.map { diagnosticKey(it.key) to it.value })
                .forEach { observation.submit(it) }
        }
    }

    /** Process-owned conversation storage. Observation consumes facts only. */
    private val conversationData: ConversationData by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ConversationData.forProcess(this, observationOwner?.let { observation ->
            { fact: DataFact ->
                val failure = fact.kind in setOf(DataFactKind.STORAGE_FAILED, DataFactKind.CAPACITY_REACHED, DataFactKind.TASK_FAILED)
                observation.submit(
                    ObservationRecord(
                        if (failure) ObservationLevel.WARN else ObservationLevel.INFO,
                        "conversation.storage", fact.kind.name,
                        if (failure) ObservationResult.FAILURE
                        else if (fact.kind == DataFactKind.DISPATCH_RESERVED) ObservationResult.UNKNOWN
                        else ObservationResult.SUCCESS,
                        correlation = ObservationCorrelation(taskId = fact.taskDigest, actionId = fact.dispatchDigest),
                        faultClass = ObservationFailureClass.UNKNOWN.takeIf { fact.faultConfirmed },
                        nonSensitiveContentConfirmed = true
                    )
                )
                Unit
            }
        })
    }

    private val textInput by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val source = observationOwner
        TextInput(runtimeImpl,
            onStarted = source?.let { observation ->
                { scope: String, requestId: String, expectedLength: Int ->
                    observation.submit(
                        inputObservationRecord(scope, requestId, expectedLength, 0, 0, false, started = true)
                    )
                    Unit
                }
            },
            onSegmentConfirmed = { scope, requestId, expectedLength, confirmedLength, attempted ->
                publishFloating(parseRoundScope(scope)?.scope?.copy(requestId = requestId),
                    "input.execution", "INPUT_SEGMENT_CONFIRMED", null, SourceEventNature.NORMAL, normalEvidence = true)
                source?.submit(
                    inputObservationRecord(scope, requestId, expectedLength, confirmedLength, attempted, false)
                )
            },
            onResult = result@{ scope, requestId, expectedLength, result ->
                publishFloating(parseRoundScope(scope)?.scope?.copy(requestId = requestId),
                    "input.execution", "INPUT_RESULT", result.status.name,
                    sourceNature(result.faultConfirmed, inputNonFaultNature(result.status)),
                    normalEvidence = result.status == InputStatus.COMPLETE)
                val observation = source ?: return@result
                val occurredAt = System.nanoTime()
                val record = inputObservationRecord(scope, requestId, expectedLength, result.confirmedUtf16Length,
                    result.attemptedSegments, result.lastWriteUnverified, result.status, result.faultConfirmed,
                    readReason = result.readReason?.name, queryStage = result.queryStage)
                observation.submit(
                    record, fault = if (record.nature != ObservationNature.NORMAL) ObservationFaultRequest(occurredAt) else null
                )
            })
    }

    /** A transaction instance per selected conversation. Only its direct parent authorizes it. */
    private fun messageTransaction(target: MessageTarget): MessageTransaction =
        createMessageTransaction(runtimeImpl, runtimeImpl, textInput, aiOwner, conversationData, ocrOwner, target) { fact ->
            val outcome = fact.outcome
            val successfulFrame = fact.reason in setOf("FRAME_READY", "FRAME_REUSED", "FRAME_MESSAGES_REUSED", "FRAME_MESSAGES_ALIGNED",
                "OCR_REUSED", "OCR_REUSED_PARTIAL")
            val successful = outcome in setOf(MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED)
            val scope = parseRoundScope(fact.diagnosticScope, fact.generation, fact.transactionId)?.scope
                ?: FloatingFactScope(fact.generation, fact.taskDigest, fact.transactionId)
            if (successful || outcome == null && successfulFrame)
                publishFloating(scope, "message.transaction", outcome?.name ?: "FRAME_EVIDENCE",
                    fact.reason, SourceEventNature.NORMAL, normalEvidence = true)
            val source = observationOwner ?: return@createMessageTransaction
            if (outcome == null) {
                val attributes = mutableMapOf<String, String>()
                fact.framePhase?.let { attributes["frame_phase"] = it }
                fact.frameAttempt?.let { attributes["frame_attempt"] = it.toString() }
                fact.receiptSample?.let { attributes["receipt_sample"] = it.toString() }
                fact.rowIndex?.let { attributes["row_index"] = it.toString() }
                source.submit(ObservationRecord(
                    ObservationLevel.INFO, "message.transaction", "FRAME_EVIDENCE",
                    if (successfulFrame) ObservationResult.SUCCESS else ObservationResult.UNKNOWN,
                    reason = fact.reason,
                    correlation = ObservationCorrelation(
                        runId = "run-${fact.generation}", generation = fact.generation, taskId = fact.taskDigest,
                        transactionId = fact.transactionId, pageIdentity = fact.pageVersion?.let { "page-$it" },
                        windowIdentity = fact.windowId?.let { "window-$it" }
                    ),
                    attributes = attributes, nonSensitiveContentConfirmed = true,
                    nonFaultNature = ObservationNature.NORMAL
                ).inRound(fact.diagnosticScope))
                return@createMessageTransaction
            }
            source.submit(ObservationRecord(
                    when {
                        successful -> ObservationLevel.INFO
                        fact.outcome == MessageOutcome.SEND_UNKNOWN -> ObservationLevel.ERROR
                        else -> ObservationLevel.WARN
                    },
                    "message.transaction", outcome.name,
                    when {
                        successful -> ObservationResult.SUCCESS
                        fact.outcome == MessageOutcome.CANCELLED -> ObservationResult.CANCELLED
                        fact.outcome == MessageOutcome.FAILED -> ObservationResult.FAILURE
                        else -> ObservationResult.UNKNOWN
                    },
                    reason = fact.reason,
                    // This is the actual transaction outcome, not a second declaration of the
                    // page/input/storage failure already reported by its owner. A carried
                    // SEND_UNKNOWN is not itself a new unknown page event.
                    correlation = ObservationCorrelation(
                        runId = "run-${fact.generation}", generation = fact.generation, taskId = fact.taskDigest,
                        transactionId = fact.transactionId
                    ),
                    nonSensitiveContentConfirmed = true
                ).inRound(fact.diagnosticScope)
            )
        }

    /** Called only by an admitted main business, never starts a task by itself. */
    private fun conversationTransaction(
        entry: ConversationEntry,
        request: MessageRequest
    ): ConversationTransaction = createConversationTransaction(runtimeImpl, entry, request, ::messageTransaction) { source, locate ->
        createDynamicDetailTransaction(runtimeImpl, runtimeImpl, ocrOwner, source, locate)
    }

    override fun onCreate() {
        super.onCreate()
        val platform = AccessibilityAccess.client(this)
        runtimeImpl = PublicRuntimeImpl(platform)
        check(runtimeImpl.register(createPrivateMessagesBusiness(runtimeImpl, conversationData, ::conversationTransaction)))
        check(runtimeImpl.register(createDynamicBrowsingBusiness(runtimeImpl, runtimeImpl, ocrOwner)))
        check(runtimeImpl.register(createReceivedGreetingsBusiness(runtimeImpl, conversationData, GreetingConfiguration(this), ::conversationTransaction)))
        check(runtimeImpl.register(createNearbyBrowseBusiness(runtimeImpl) { source, locate ->
            createProfileVisitTransaction(runtimeImpl, source, locate) { from, regions ->
                createDynamicDetailTransaction(runtimeImpl, runtimeImpl, ocrOwner, from, regions)
            }
        }))
        AccessibilityAccess.installGestureHost { service, connectionGeneration ->
            val engine = AndroidGestureSystem.create(service, runtimeImpl.gestureGuard(connectionGeneration))
            runtimeImpl.bindGestureHost(connectionGeneration, engine)
        }
        val observation = observationOwner
        // Only the process host knows observation. The runtime remains removable/portable.
        observation?.installSceneSource(nodeReader = { _, _ ->
            platform.readFaultNodes().toObservationScene()
        }) { _, at ->
            platform.readFaultScreenshot(AccessibilityFaultContext(occurredAtNanos = at))
                .toObservationScene(null)
        }
        runtimeImpl.installObservationSink { fact ->
            val nonFaultNature = runtimeNonFaultNature(fact)
            publishRuntimeVisual(fact, sourceNature(fact.faultConfirmed, nonFaultNature))
            val source = observation ?: return@installObservationSink
            val occurredAt = System.nanoTime()
            val attributes = mutableMapOf<String, String>()
            fact.connectionGeneration?.let { attributes["connection_generation"] = it.toString() }
            fact.configurationGeneration?.let { attributes["configuration_generation"] = it.toString() }
            fact.windowRevision?.let { attributes["window_revision"] = it.toString() }
            fact.pageReadBoundary?.let { attributes["page_read_boundary"] = it }
            fact.parentTransactionId?.let { attributes["parent_transaction_id"] = it }
            // Intent belongs to the request (or a submission rejected before reservation).
            // Later facts share the original action ID; do not repeat intent at the expense of
            // the actual result, wait lifecycle, or obstruction evidence.
            if (fact.kind == RuntimeFactKind.ACTION_REQUESTED ||
                fact.kind == RuntimeFactKind.ACTION_SUBMISSION) {
                fact.gestureKind?.let { attributes["gesture_kind"] = it }
                fact.gestureDirection?.let { attributes["gesture_direction"] = it }
                fact.gestureBounds?.let { attributes["requested_gesture_bounds"] = with(it) { "$left,$top,$right,$bottom" } }
                fact.gestureDurationMs?.let { attributes["requested_gesture_duration_ms"] = it.toString() }
            }
            fact.gestureStatus?.let { attributes["gesture_status"] = it.name }
            fact.gestureReason?.let { attributes["gesture_reason"] = it }
            fact.generatedGestureStart?.let { attributes["generated_gesture_start_px"] = "${it.first},${it.second}" }
            fact.generatedGestureEnd?.let { attributes["generated_gesture_end_px"] = "${it.first},${it.second}" }
            val generatedStart = fact.generatedGestureStart
            val generatedEnd = fact.generatedGestureEnd
            if (generatedStart != null && generatedEnd != null) {
                attributes["generated_gesture_dx_px"] = (generatedEnd.first - generatedStart.first).toString()
            }
            fact.childResultStatus?.let { attributes["child_result_status"] = it.name }
            fact.faultSeries?.let { attributes["fault_series"] = it }
            fact.faultBoundary?.let { attributes["fault_boundary"] = it }
            // These are actual reservation, dispatch and result facts from the
            // action owner, not a second timer or an interpretation of business progress.
            if ((fact.actionId != null || fact.waitRequestId != null) && fact.transactionId != null) {
                when (fact.kind) {
                    RuntimeFactKind.ACTION_REQUESTED -> {
                        attributes["wait_phase"] = "STARTED"
                        attributes["wait_object"] = "GESTURE_RESULT"
                        attributes["wait_reason"] = "ACTION_RESERVED"
                    }
                    RuntimeFactKind.ACTION_DISPATCHED -> {
                        attributes["wait_phase"] = "CHANGED"
                        attributes["wait_stage"] = "PLATFORM_DISPATCHED"
                    }
                    RuntimeFactKind.ACTION_RECEIPT_WAIT_STARTED -> {
                        attributes["wait_phase"] = "CHANGED"
                        attributes["wait_stage"] = "PLATFORM_CALLBACK_WAIT"
                    }
                    RuntimeFactKind.WAIT_STARTED -> {
                        attributes["wait_phase"] = "STARTED"
                        fact.waitObject?.let { attributes["wait_object"] = it }
                        fact.reason?.let { attributes["wait_reason"] = it }
                    }
                    RuntimeFactKind.WAIT_ENDED -> {
                        attributes["wait_phase"] = "ENDED"
                        fact.reason?.let { attributes["wait_end_reason"] = it }
                    }
                    RuntimeFactKind.ACTION_RESULT -> {
                        attributes["wait_phase"] = "ENDED"
                        attributes["wait_end_reason"] = fact.reason?.takeIf { it.isNotBlank() } ?: fact.outcome.name
                    }
                    RuntimeFactKind.ACTION_SUBMISSION -> if (fact.reason == "ENGINE_REJECTED") {
                        attributes["wait_phase"] = "ENDED"
                        attributes["wait_end_reason"] = "ENGINE_REJECTED"
                    }
                    else -> Unit
                }
                fact.waitLimitMs?.let { attributes["wait_limit_ms"] = it.toString() }
            }
            fact.obstruction?.let { blocked ->
                attributes["blocked_window_id"] = blocked.windowId.toString()
                attributes["blocked_window_type"] = blocked.windowType.toString()
                attributes["blocked_window_layer"] = blocked.layer.toString()
                attributes["blocked_window_bounds"] = with(blocked.bounds) { "$left,$top,$right,$bottom" }
                attributes["action_area_bounds"] = with(blocked.actionArea) { "$left,$top,$right,$bottom" }
                attributes["blocked_root_owner"] = blocked.rootOwner.name
                attributes["blocked_visualization"] =
                    "title=${blocked.visualizationTitle};marker=${blocked.visualizationMarker};verified=${blocked.verifiedVisualization}"
            }
            fact.unknownEvent?.let { event ->
                attributes["event_origin"] = "UNKNOWN"
                attributes["event_type"] = event.eventType.toString()
                attributes["event_uptime_ms"] = "ms${event.eventTimeMillis}"
                event.windowRevision?.let { attributes["event_revision"] = it.toString() }
            }
            fact.pageSnapshot?.takeIf {
                fact.kind == RuntimeFactKind.PAGE_SNAPSHOT || fact.kind == RuntimeFactKind.UNKNOWN_EVENT
            }?.let { snapshot ->
                // Prefix distinguishes monotonic time from unstructured sensitive numeric text.
                attributes["captured_elapsed_ms"] = "ms${snapshot.capturedAtMillis}"
            }
            val cycle = if (fact.kind != RuntimeFactKind.PAGE_SNAPSHOT && fact.businessId != null && fact.taskId != null) {
                val phase = when (fact.kind) {
                    RuntimeFactKind.ADMISSION -> if (fact.outcome == RuntimeFactOutcome.SUCCESS) ObservationCyclePhase.START else ObservationCyclePhase.STEP
                    RuntimeFactKind.OWNERSHIP_RELEASED -> when (fact.roundOutcome) {
                        RuntimeRoundOutcome.COMPLETE -> ObservationCyclePhase.COMPLETE
                        RuntimeRoundOutcome.DEFERRED -> ObservationCyclePhase.DEFERRED
                        null -> ObservationCyclePhase.ABORT
                    }
                    else -> ObservationCyclePhase.STEP
                }
                ObservationCycle(requireNotNull(fact.businessId), requireNotNull(fact.taskId), phase)
            } else null
            val record = ObservationRecord(
                if (fact.outcome == RuntimeFactOutcome.FAILURE || fact.outcome == RuntimeFactOutcome.UNKNOWN)
                    ObservationLevel.WARN else ObservationLevel.INFO,
                "runtime.foundation", fact.kind.name,
                when (cycle?.phase) {
                    ObservationCyclePhase.ABORT -> ObservationResult.CANCELLED
                    ObservationCyclePhase.DEFERRED -> ObservationResult.UNKNOWN
                    else -> when (fact.outcome) {
                        RuntimeFactOutcome.SUCCESS -> ObservationResult.SUCCESS
                        RuntimeFactOutcome.FAILURE -> ObservationResult.FAILURE
                        RuntimeFactOutcome.CANCELLED -> ObservationResult.CANCELLED
                        RuntimeFactOutcome.UNKNOWN -> ObservationResult.UNKNOWN
                    }
                },
                reason = fact.reason,
                stage = fact.queryStage,
                correlation = ObservationCorrelation(
                    runId = "run-${fact.generation}", generation = fact.generation,
                    taskId = fact.taskId, transactionId = fact.transactionId, actionId = fact.actionId,
                    requestId = fact.waitRequestId,
                    traceId = fact.unknownEvent?.let { "event-${it.sequence}" },
                    pageIdentity = fact.pageVersion?.let { "page-$it" },
                    windowIdentity = fact.windowId?.let { "window-$it" }
                ),
                attributes = attributes,
                nonSensitiveContentConfirmed = true,
                cycle = cycle,
                faultClass = ObservationFailureClass.UNKNOWN.takeIf { fact.faultConfirmed },
                nonFaultNature = nonFaultNature?.toObservationNature()
            )
            source.submit(record, fact.faultContext?.let { context ->
                ObservationFaultRequest(context.occurredAtNanos) {
                    platform.readFaultScreenshot(context)
                        .toObservationScene(fact.pageSnapshot,
                            retainPrior = fact.kind == RuntimeFactKind.UNKNOWN_EVENT)
                }
            } ?: if (record.nature == ObservationNature.ANOMALY &&
                (fact.kind == RuntimeFactKind.PAGE_ISSUE || fact.kind == RuntimeFactKind.ACTION_RESULT) &&
                (fact.transactionId != null || fact.taskId != null || fact.pageVersion != null))
                ObservationFaultRequest(occurredAt) else null,
                nodes = fact.pageSnapshot?.takeIf { fact.kind == RuntimeFactKind.PAGE_SNAPSHOT }?.let { snapshot ->
                // The snapshot is immutable. Conversion and privacy encoding run on the
                // independent node writer, not under the runtime authority lock.
                { snapshot.nodes.toObservationNode() }
            })
        }
        AccessibilityAccess.installDiagnosticSink { fact ->
            if (fact.kind == AccessibilityDiagnosticKind.CONNECTED ||
                fact.kind == AccessibilityDiagnosticKind.DISCONNECTED
            ) {
                FloatingWindowService.feedbackChanged()
                onAccessibilityConnectionChanged?.invoke()
            }
            val source = observation ?: return@installDiagnosticSink
            val failure = fact.kind == AccessibilityDiagnosticKind.CONFIGURATION_FAILED ||
                fact.kind == AccessibilityDiagnosticKind.SCREENSHOT_REJECTED ||
                fact.kind == AccessibilityDiagnosticKind.QUERY_REJECTED && fact.reason?.name in setOf(
                    "PLATFORM_ERROR", "CALLER_THREAD", "SUBSCRIBER_LIMIT"
                )
            val warning = failure || fact.kind == AccessibilityDiagnosticKind.QUERY_REJECTED ||
                fact.kind == AccessibilityDiagnosticKind.QUERY_PARTIAL ||
                fact.kind == AccessibilityDiagnosticKind.EVENT_OVERFLOW
            val attributes = mutableMapOf(
                "configuration_generation" to fact.configurationGeneration.toString(),
                "count" to fact.count.toString()
            )
            fact.queryOperation?.let { attributes["query_operation"] = it }
            fact.queryStage?.let { attributes["query_stage"] = it }
            fact.capturePurpose?.let { attributes["capture_purpose"] = it.name }
            fact.captureStage?.let { attributes["screenshot_stage"] = it.name }
            fact.screenshotErrorCode?.let { attributes["screenshot_error_code"] = it.toString() }
            fact.requestedWindowId?.let { attributes["requested_window"] = "window-$it" }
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
                    faultClass = ObservationFailureClass.UNKNOWN.takeIf { fact.faultConfirmed },
                    nonFaultNature = when {
                        fact.kind == AccessibilityDiagnosticKind.EVENT_OVERFLOW ||
                            fact.kind == AccessibilityDiagnosticKind.CONFIGURATION_FAILED ||
                            fact.kind == AccessibilityDiagnosticKind.QUERY_REJECTED && failure -> ObservationNature.ANOMALY
                        else -> null
                    },
                    attributes = attributes,
                    nonSensitiveContentConfirmed = true // only fixed diagnostic codes and numeric counters
                )
            )
        }
    }


}

private fun ScreenBounds.toObservationBounds() = ObservationFaultBounds(left, top, right, bottom)

private fun NodeSnapshot.toObservationNode(): ObservationFaultNode = ObservationFaultNode(
    className, viewId, bounds.toObservationBounds(), visibleToUser, clickable,
    children.map { it.toObservationNode() }, truncated, editable, enabled, password,
    longClickable, scrollable, selected, canScrollForward, canScrollBackward, focusable, hasClickAction,
    text, contentDescription,
    originalChildCount = originalChildCount,
    indexInParent = indexInParent,
    depth = depth,
    boundsInParent = boundsInParent?.toObservationBounds(),
    focused = focused,
    accessibilityFocused = accessibilityFocused,
    checkable = checkable,
    checked = checked,
    contextClickable = contextClickable,
    dismissable = dismissable,
    drawingOrder = drawingOrder,
    importantForAccessibility = importantForAccessibility,
    rowCount = rowCount,
    columnCount = columnCount,
    rowIndex = rowIndex,
    columnIndex = columnIndex,
    rowSpan = rowSpan,
    columnSpan = columnSpan,
    actionIds = actionIds,
    classNameRead = classNameRead.name,
    viewIdRead = viewIdRead.name,
    textRead = textRead.name,
    contentDescriptionRead = contentDescriptionRead.name,
    childGaps = childGaps.map {
        ObservationFaultNode.ChildGap(it.firstIndex, it.endIndexExclusive, it.reason.name)
    }
)

private fun AccessibilityFaultNodes.toObservationScene(): ObservationFaultScene {
    val root = when (val result = nodes) {
        is AccessibilityReadResult.Success -> result.value
        is AccessibilityReadResult.Partial -> result.value
        is AccessibilityReadResult.Rejected -> null
    }
    val reason = when (val result = nodes) {
        is AccessibilityReadResult.Success -> null
        is AccessibilityReadResult.Partial -> result.reason.name
        is AccessibilityReadResult.Rejected -> result.reason.name
    }
    return ObservationFaultScene(
        windowId = window?.windowId, windowBounds = window?.bounds?.toObservationBounds(),
        nodes = root?.let { { it.toObservationNode() } },
        nodeReason = reason, nodePartial = nodes is AccessibilityReadResult.Partial,
        capturedRevision = capturedRevision, finishedRevision = finishedRevision,
        nodeCapturedElapsedMillis = capturedAtMillis.takeIf { root != null },
        nodeCapturedLive = true,
        nodeStage = when (val result = nodes) {
            is AccessibilityReadResult.Rejected -> result.queryStage
            is AccessibilityReadResult.Partial -> result.queryStage
            is AccessibilityReadResult.Success -> null
        }
    )
}

private fun AccessibilityFaultScreenshot.toObservationScene(
    prior: PageSnapshot?, retainPrior: Boolean = false
): ObservationFaultScene {
    val imageResult = screenshot
    val image = (imageResult as? AccessibilityReadResult.Success)?.value
    val partial = (imageResult as? AccessibilityReadResult.Partial)?.value
    try {
        // Only an already observed tree from the exact proven screenshot revision
        // may contribute field masking. Never substitute a newer or unrelated query.
        val exact = prior?.takeIf {
            pageVersion == it.version && window?.windowId == it.window.windowId &&
                capturedRevision == it.windowRevision && finishedRevision == it.windowRevision
        }
        val rejected = imageResult as? AccessibilityReadResult.Rejected
        return ObservationFaultScene(
            windowId = window?.windowId, windowBounds = window?.bounds?.toObservationBounds(),
            pageVersion = pageVersion, nodes = exact?.let { snapshot -> { snapshot.nodes.toObservationNode() } },
            nodeReason = exact?.partialReason?.name ?: if (exact == null) "NO_EXACT_PRIOR_NODE" else null,
            nodePartial = exact?.partialReason != null,
            nodeStage = exact?.queryStage,
            image = image?.let { ObservationFaultImage(it.bitmap, it.bounds.toObservationBounds(), it::close) },
            screenshotReason = rejected?.reason?.name
                ?: (imageResult as? AccessibilityReadResult.Partial)?.reason?.name,
            screenshotStage = rejected?.captureStage?.name,
            screenshotErrorCode = rejected?.screenshotErrorCode,
            captureDelayMillis = captureDelayMillis,
            capturedRevision = capturedRevision,
            finishedRevision = finishedRevision,
            screenshotWindowIsolated = image?.windowIsolated,
            nodeCapturedElapsedMillis = exact?.capturedAtMillis,
            screenshotUptimeMillis = image?.frameUptimeMillis,
            priorNodes = prior?.takeIf { retainPrior && exact == null }?.let { snapshot -> { snapshot.nodes.toObservationNode() } }
        )
    } catch (failure: Throwable) {
        image?.close()
        throw failure
    } finally {
        partial?.close()
    }
}

private fun SourceEventNature.toObservationNature() = ObservationNature.valueOf(name)

private fun sourceNature(faultConfirmed: Boolean, nonFaultNature: SourceEventNature?): SourceEventNature =
    if (faultConfirmed) SourceEventNature.FAULT else nonFaultNature ?: SourceEventNature.NORMAL

// The existing source classifications are shared by presentation and observation conversion.
private fun runtimeNonFaultNature(fact: RuntimeFact): SourceEventNature? =
    when {
        fact.kind == RuntimeFactKind.PAGE_ISSUE && fact.reason in setOf(
            "GREETINGS_ROUND_CAPACITY", "PROFILE_ID_MISSING", "PROFILE_AVATAR_UNAVAILABLE",
            "SCROLL_REGION_UNAVAILABLE", "SCROLL_CAPABILITY_UNCONFIRMED",
            "SELECTED_ROW_NOT_ACTIONABLE", "BEFORE_INPUT_UNAVAILABLE", "BEFORE_SEND_UNAVAILABLE",
            "CONVERSATION_CHANGED", "COORDINATES_UNAVAILABLE", "FINAL_EVIDENCE_STALE",
            "DYNAMIC_OCR_REQUEST_CANCELLED"
        ) -> SourceEventNature.NORMAL // explicit deferral, safety refusal or cancellation
        fact.kind == RuntimeFactKind.ACTION_RESULT &&
            fact.gestureStatus == com.freedom.gesture.api.GestureStatus.FAILED -> SourceEventNature.ANOMALY
        fact.kind == RuntimeFactKind.UNKNOWN_EVENT -> SourceEventNature.UNKNOWN
        fact.kind == RuntimeFactKind.PAGE_ISSUE -> SourceEventNature.ANOMALY
        else -> null
    }

private fun inputNonFaultNature(status: InputStatus?): SourceEventNature? = when (status) {
    InputStatus.PARTIAL, InputStatus.CONTENT_CONFLICT -> SourceEventNature.ANOMALY
    else -> null
}

private data class RoundOrigin(val businessId: String, val scope: FloatingFactScope)

/** Parse the original producer identity once, without a lookup of the currently running task. */
private fun parseRoundScope(
    token: String?, expectedGeneration: Long? = null, expectedTransaction: String? = null
): RoundOrigin? {
    val parts = token?.split('/') ?: return null
    if (parts.size !in 3..4 || !parts[0].matches(Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,95}")) ||
        !parts[2].matches(Regex("[a-f0-9]{64}"))) return null
    val leaf = parts.getOrNull(3)
    if (leaf != null && (!leaf.matches(Regex("[a-f0-9]{64}")) ||
            (expectedTransaction != null && expectedTransaction != leaf))) return null
    val generation = parts[1].toLongOrNull()?.takeIf { it >= 0 } ?: return null
    if (expectedGeneration != null && expectedGeneration != generation) return null
    return RoundOrigin(parts[0], FloatingFactScope(generation, parts[2], leaf ?: expectedTransaction))
}

/** Convert only a producer-supplied immutable root identity; no lookup of the currently running task. */
internal fun ObservationRecord.inRound(scope: String?): ObservationRecord {
    val origin = parseRoundScope(scope, correlation.generation, correlation.transactionId) ?: return this
    val identity = origin.scope
    val task = requireNotNull(identity.taskId)
    return copy(
        correlation = correlation.copy(runId = "run-${identity.generation}", generation = identity.generation,
            taskId = task, transactionId = identity.transactionId,
            traceId = correlation.traceId ?: correlation.taskId?.takeIf { it != task }),
        cycle = ObservationCycle(origin.businessId, task, ObservationCyclePhase.STEP)
    )
}

/** The input owner reports only counts and its real verification result, never editor text. */
private fun inputObservationRecord(
    scope: String,
    requestId: String,
    expectedLength: Int,
    confirmedLength: Int,
    attempted: Int,
    unverified: Boolean,
    status: InputStatus? = null,
    faultConfirmed: Boolean = false,
    started: Boolean = false,
    readReason: String? = null,
    queryStage: String? = null
): ObservationRecord {
    val result = when (status) {
        null -> if (started) ObservationResult.UNKNOWN else ObservationResult.SUCCESS
        InputStatus.COMPLETE -> ObservationResult.SUCCESS
        InputStatus.CANCELLED -> ObservationResult.CANCELLED
        InputStatus.UNKNOWN, InputStatus.READ_UNAVAILABLE, InputStatus.TARGET_LOST, InputStatus.BUSY ->
            ObservationResult.UNKNOWN
        else -> ObservationResult.FAILURE
    }
    return ObservationRecord(
        if (result == ObservationResult.SUCCESS || result == ObservationResult.CANCELLED)
            ObservationLevel.INFO else ObservationLevel.WARN,
        "input.execution",
        when {
            started -> "INPUT_STARTED"
            status == null -> "INPUT_SEGMENT_CONFIRMED"
            else -> "INPUT_RESULT"
        },
        result,
        reason = status?.name,
        correlation = ObservationCorrelation(requestId = requestId),
        attributes = mapOf(
            "expected_utf16_length" to expectedLength.toString(),
            "confirmed_utf16_length" to confirmedLength.toString(),
            "attempted_segments" to attempted.toString(),
            "last_write_unverified" to unverified.toString()
        ) + when {
            started -> mapOf("wait_phase" to "STARTED", "wait_object" to "INPUT_PROGRESS",
                "wait_reason" to "INPUT_STARTED")
            status == null -> mapOf("wait_phase" to "PROGRESSED", "wait_stage" to "SEGMENT_CONFIRMED")
            else -> mapOf("wait_phase" to "ENDED", "wait_end_reason" to status.name)
        } + listOfNotNull(
            readReason?.let { "read_reason" to it },
            queryStage?.let { "query_stage" to it }
        ).toMap(),
        nonSensitiveContentConfirmed = true,
        faultClass = ObservationFailureClass.UNKNOWN.takeIf { faultConfirmed },
        nonFaultNature = inputNonFaultNature(status)?.toObservationNature()
    ).inRound(scope)
}

private fun diagnosticKey(label: String) =
    label.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase(java.util.Locale.ROOT)

/** Split only at the existing event attribute boundary; every group retains the same origin. */
private fun groupedObservationFields(record: ObservationRecord, fields: List<Pair<String, String>>): List<ObservationRecord> {
    val limit = if (record.cycle == null) 16 else 11
    if (record.attributes.size + fields.size <= limit)
        return listOf(record.copy(attributes = record.attributes + fields.toMap()))
    val base = if (record.attributes.size <= limit - 2) record.attributes else
        record.attributes.filterKeys { it in setOf("provider", "attempt", "ocr_result", "phase", "failure_kind") }
    val remaining = (record.attributes - base.keys).toList() + fields
    return remaining.chunked(minOf(8, limit - base.size - 1)).mapIndexed { index, group ->
        record.copy(attributes = base + ("metric_group" to (index + 1).toString()) + group.toMap(),
            faultClass = record.faultClass.takeIf { index == 0 },
            nonFaultNature = if (index == 0) record.nonFaultNature else ObservationNature.NORMAL,
            metric = record.metric.takeIf { index == 0 })
    }
}

private fun ocrNonFaultNature(event: OcrDiagnosticEvent): SourceEventNature? = when {
    event.code == "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_DRAIN_INCOMPLETE" ||
        event.code == "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_END" && (event.droppedRecords ?: 0) > 0 -> SourceEventNature.ANOMALY
    event.code == "OCR_CLIENT_REQUEST_FINISHED" && event.failureKind in setOf(
        com.freedom.ocr.OcrPluginFailureKind.BIND_REJECTED,
        com.freedom.ocr.OcrPluginFailureKind.OCR_CLEANUP_FAILED,
        com.freedom.ocr.OcrPluginFailureKind.OCR_WATCHDOG_FAILED
    ) -> SourceEventNature.ANOMALY
    else -> null
}

private fun ocrMessageOrigin(event: OcrDiagnosticEvent): Pair<Long, Long>? {
    // This token is emitted by MessageVisualOcr from the immutable observation ID, not a live page lookup.
    val parts = event.correlationId?.split('-')
    val generation = parts?.takeIf { it.size == 4 && it[0] == "message" && it[3].toIntOrNull()?.let { n -> n >= 0 } == true }
        ?.get(1)?.toLongOrNull()?.takeIf { it >= 0 }
    val page = if (generation != null) parts?.get(2)?.toLongOrNull()?.takeIf { it > 0 } else null
    return if (generation != null && page != null) generation to page else null
}

internal fun ocrObservationRecord(event: OcrDiagnosticEvent): ObservationRecord {
    val result = when (event.result) {
        "SUCCESS", "EMPTY", "EMPTY_RESULT" -> ObservationResult.SUCCESS
        "CANCELLED", "INVALIDATED", "REQUEST_CANCELLED", "REQUEST_INVALIDATED" -> ObservationResult.CANCELLED
        "FAILURE", "FAILED", "TIMEOUT" -> ObservationResult.FAILURE
        "PLUGIN_END" -> if (event.droppedRecords == 0) ObservationResult.SUCCESS else ObservationResult.UNKNOWN
        else -> if (event.failureKind != null) ObservationResult.FAILURE else ObservationResult.UNKNOWN
    }
    val level = if (event.diagnosticScope != null && (event.code == "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_DRAIN_INCOMPLETE" ||
        event.code == "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_END" && result != ObservationResult.SUCCESS)) ObservationLevel.ERROR
    else when (event.level) {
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
        event.pluginRequestOffsetMs?.let { put("plugin_request_offset_ms", it.toString()) }
        putAll(event.hostFacts)
    }
    val origin = ocrMessageOrigin(event)
    val generation = origin?.first
    val page = origin?.second
    val record = ObservationRecord(
        level = level,
        component = "ocr.host",
        eventType = event.code,
        result = result,
        reason = event.failureKind?.name,
        message = event.code,
        correlation = ObservationCorrelation(
            requestId = event.requestId, traceId = event.correlationId,
            generation = generation?.takeIf { page != null }, runId = generation?.takeIf { page != null }?.let { "run-$it" },
            pageIdentity = page?.let { "page-$it" }
        ),
        stage = event.phase,
        faultClass = ObservationFailureClass.UNKNOWN.takeIf { event.faultConfirmed },
        nonFaultNature = ocrNonFaultNature(event)?.toObservationNature(),
        metric = event.elapsedMs?.takeIf { it >= 0L }
            ?.let { ObservationMetric("ocr_reported_duration", it.toDouble(), "ms") },
        attributes = attributes,
        nonSensitiveContentConfirmed = true,
    ).inRound(event.diagnosticScope)
    // UI/management calls have no transaction. Keep the actual budget without
    // attributing it to an unrelated live business.
    if (record.correlation.transactionId == null || event.requestId == null) {
        return if (event.waitLimitMs != null)
            record.copy(attributes = record.attributes + ("host_request_budget_ms" to event.waitLimitMs.toString()))
        else record
    }
    val wait = when (event.code) {
        "OCR_CLIENT_REQUEST_STARTED" -> mapOf(
            "wait_phase" to "STARTED", "wait_object" to "OCR_RECOGNITION",
            "wait_reason" to "REQUEST_RECEIVED")
        "OCR_CLIENT_REQUEST_BUDGET" -> mapOf(
            "wait_phase" to "CHANGED", "wait_stage" to "HOST_BUDGET_ARMED",
            "wait_limit_ms" to requireNotNull(event.waitLimitMs).toString())
        "OCR_CLIENT_REQUEST_FINISHED" -> mapOf(
            "wait_phase" to "ENDED", "wait_end_reason" to (event.failureKind?.name ?: event.result))
        else -> emptyMap()
    }
    return record.copy(attributes = record.attributes + wait)
}

/**
 * Respect the existing Observation contract (16 attributes, 128 characters per value).
 * Keep all fixed performance fields, split only oversized series, and retain the original
 * request/attempt identity in every group. No second storage or export path is introduced.
 */
internal fun ocrObservationRecords(event: OcrDiagnosticEvent): List<ObservationRecord> {
    val record = ocrObservationRecord(event)
    val fields = event.performanceFields.flatMap { (label, value) ->
        val key = diagnosticKey(label)
        val parts = value.chunked(112)
        if (parts.size <= 1) listOf(key to value)
        else parts.mapIndexed { index, part -> "${key}_part_${index + 1}" to part }
    }
    return groupedObservationFields(record, fields)
}
