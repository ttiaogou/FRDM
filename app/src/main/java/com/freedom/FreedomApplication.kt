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
import com.freedom.runtime.api.PageSnapshot
import com.freedom.runtime.api.RuntimeFactKind
import com.freedom.runtime.api.RuntimeFact
import com.freedom.ui.floating.FloatingWindowService
import com.freedom.ui.floating.FloatingRunFeedback
import com.freedom.ui.floating.FloatingFactScope
import com.freedom.ui.floating.SourceEventNature
import com.freedom.observation.event.ObservationRecord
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
                ObservationRecord.fromFloating(event, success, reason), runtimeHandoff = true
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
                        observation.submit(record, occurredAtNanos = occurredAt, runtimeHandoff = true)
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
            val record = ObservationRecord.fromAi(
                code = fact.code, provider = fact.provider?.name, attempt = fact.attempt,
                elapsedMs = fact.attributes["elapsedMs"],
                correlation = ObservationCorrelation(taskId = fact.taskDigest, actionId = fact.requestDigest),
                faultConfirmed = fact.faultConfirmed
            ).inRound(fact.diagnosticScope)
            ObservationRecord.groupedObservationFields(record,
                fact.attributes.entries.map { ObservationRecord.diagnosticKey(it.key) to it.value })
                .forEach { observation.submit(it, runtimeHandoff = true) }
        }
    }

    /** Process-owned conversation storage. Observation consumes facts only. */
    private val conversationData: ConversationData by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ConversationData.forProcess(this, observationOwner?.let { source ->
            { fact: DataFact ->
                source.submit(
                    ObservationRecord.fromStorage(
                        kind = fact.kind.name,
                        correlation = ObservationCorrelation(taskId = fact.taskDigest, actionId = fact.dispatchDigest),
                        faultConfirmed = fact.faultConfirmed
                    ), runtimeHandoff = true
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
                        ObservationRecord.fromInput(scope, requestId, expectedLength, 0, 0, false, started = true),
                        runtimeHandoff = true
                    )
                    Unit
                }
            },
            onSegmentConfirmed = { scope, requestId, expectedLength, confirmedLength, attempted ->
                publishFloating(parseRoundScope(scope)?.scope?.copy(requestId = requestId),
                    "input.execution", "INPUT_SEGMENT_CONFIRMED", null, SourceEventNature.NORMAL, normalEvidence = true)
                source?.submit(
                    ObservationRecord.fromInput(scope, requestId, expectedLength, confirmedLength, attempted, false),
                    runtimeHandoff = true
                )
            },
            onResult = result@{ scope, requestId, expectedLength, result ->
                publishFloating(parseRoundScope(scope)?.scope?.copy(requestId = requestId),
                    "input.execution", "INPUT_RESULT", result.status.name,
                    sourceNature(result.faultConfirmed, inputNonFaultNature(result.status)),
                    normalEvidence = result.status == InputStatus.COMPLETE)
                val observation = source ?: return@result
                val occurredAt = System.nanoTime()
                val record = ObservationRecord.fromInput(scope, requestId, expectedLength, result.confirmedUtf16Length,
                    result.attemptedSegments, result.lastWriteUnverified, result.status.name, result.faultConfirmed,
                    readReason = result.readReason?.name, queryStage = result.queryStage)
                observation.submit(
                    record, occurredAtNanos = occurredAt, runtimeHandoff = true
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
            source.submit(
                ObservationRecord.fromMessage(
                    outcome = outcome?.name, reason = fact.reason,
                    correlation = ObservationCorrelation(
                        runId = "run-" + fact.generation, generation = fact.generation, taskId = fact.taskDigest,
                        transactionId = fact.transactionId, pageIdentity = fact.pageVersion?.let { "page-" + it },
                        windowIdentity = fact.windowId?.let { "window-" + it }
                    ),
                    framePhase = fact.framePhase, frameAttempt = fact.frameAttempt,
                    receiptSample = fact.receiptSample, rowIndex = fact.rowIndex
                ).inRound(fact.diagnosticScope), runtimeHandoff = true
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
            val record = ObservationRecord.fromRuntime(
                kind = fact.kind.name, outcome = fact.outcome.name, reason = fact.reason,
                correlation = ObservationCorrelation(
                    runId = "run-" + fact.generation, generation = fact.generation,
                    taskId = fact.taskId, transactionId = fact.transactionId, actionId = fact.actionId,
                    requestId = fact.waitRequestId,
                    traceId = fact.unknownEvent?.let { "event-" + it.sequence },
                    pageIdentity = fact.pageVersion?.let { "page-" + it },
                    windowIdentity = fact.windowId?.let { "window-" + it }
                ),
                attributes = attributes,
                faultConfirmed = fact.faultConfirmed, gestureStatus = fact.gestureStatus?.name,
                businessId = fact.businessId, roundOutcome = fact.roundOutcome?.name,
                childResultStatus = fact.childResultStatus?.name,
                waitObject = fact.waitObject, waitLimitMs = fact.waitLimitMs,
                gestureKind = fact.gestureKind, gestureDirection = fact.gestureDirection,
                gestureBounds = fact.gestureBounds?.toObservationBounds(),
                gestureDurationMs = fact.gestureDurationMs, gestureReason = fact.gestureReason,
                generatedGestureStart = fact.generatedGestureStart, generatedGestureEnd = fact.generatedGestureEnd,
                queryStage = fact.queryStage
            )
            source.submit(record, fact.faultContext?.let { context ->
                ObservationFaultRequest(context.occurredAtNanos) {
                    platform.readFaultScreenshot(context)
                        .toObservationScene(fact.pageSnapshot, fact.kind.name)
                }
            },
                occurredAtNanos = occurredAt,
                nodes = fact.pageSnapshot?.takeIf { fact.kind == RuntimeFactKind.PAGE_SNAPSHOT }?.let { snapshot ->
                // The snapshot is immutable. Conversion and privacy encoding run on the
                // independent node writer, not under the runtime authority lock.
                { snapshot.nodes.toObservationNode() }
            }, runtimeHandoff = true)
        }
        AccessibilityAccess.installDiagnosticSink { fact ->
            if (fact.kind == AccessibilityDiagnosticKind.CONNECTED ||
                fact.kind == AccessibilityDiagnosticKind.DISCONNECTED
            ) {
                FloatingWindowService.feedbackChanged()
                onAccessibilityConnectionChanged?.invoke()
            }
            val source = observation ?: return@installDiagnosticSink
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
            source.submit(
                ObservationRecord.fromAccessibility(
                    kind = fact.kind.name, reason = fact.reason?.name,
                    correlation = ObservationCorrelation(generation = fact.connectionGeneration),
                    attributes = attributes, faultConfirmed = fact.faultConfirmed
                ), runtimeHandoff = true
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
    prior: PageSnapshot?, sourceEventType: String? = null
): ObservationFaultScene {
    val imageResult = screenshot
    val image = (imageResult as? AccessibilityReadResult.Success)?.value
    val partial = (imageResult as? AccessibilityReadResult.Partial)?.value
    try {
        val rejected = imageResult as? AccessibilityReadResult.Rejected
        return ObservationFaultScene(
            windowId = window?.windowId, windowBounds = window?.bounds?.toObservationBounds(),
            pageVersion = pageVersion,
            image = image?.let { ObservationFaultImage(it.bitmap, it.bounds.toObservationBounds(), it::close) },
            screenshotReason = rejected?.reason?.name
                ?: (imageResult as? AccessibilityReadResult.Partial)?.reason?.name,
            screenshotStage = rejected?.captureStage?.name,
            screenshotErrorCode = rejected?.screenshotErrorCode,
            captureStartedAtNanos = captureStartedAtNanos,
            capturedRevision = capturedRevision,
            finishedRevision = finishedRevision,
            screenshotWindowIsolated = image?.windowIsolated,
            screenshotUptimeMillis = image?.frameUptimeMillis
        ).withPriorSnapshot(
            sourceEventType = sourceEventType,
            priorWindowId = prior?.window?.windowId,
            priorPageVersion = prior?.version,
            priorRevision = prior?.windowRevision,
            priorCapturedAtMillis = prior?.capturedAtMillis,
            priorPartialReason = prior?.partialReason?.name,
            priorQueryStage = prior?.queryStage,
            prior = prior?.let { snapshot -> { snapshot.nodes.toObservationNode() } }
        )
    } catch (failure: Throwable) {
        image?.close()
        throw failure
    } finally {
        partial?.close()
    }
}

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

internal fun ocrObservationRecords(event: OcrDiagnosticEvent): List<ObservationRecord> =
    ObservationRecord.fromOcr(
        code = event.code,
        requestId = event.requestId,
        attempt = event.attempt,
        phase = event.phase,
        sourceResult = event.result,
        failureKind = event.failureKind?.name,
        elapsedMs = event.elapsedMs,
        correlationId = event.correlationId,
        sourceLevel = event.level,
        receivedRecords = event.receivedRecords,
        droppedRecords = event.droppedRecords,
        previousState = event.previousState?.name,
        stateSequence = event.stateSequence,
        pluginRequestOffsetMs = event.pluginRequestOffsetMs,
        hostFacts = event.hostFacts,
        diagnosticScope = event.diagnosticScope,
        faultConfirmed = event.faultConfirmed,
        waitLimitMs = event.waitLimitMs,
        performanceFields = event.performanceFields,
    )
