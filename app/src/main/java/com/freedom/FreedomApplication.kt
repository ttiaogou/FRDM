package com.freedom

import android.app.Activity
import android.app.Application
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.AccessibilityClient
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
import com.freedom.message.api.MessageParser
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
import com.freedom.observation.api.Observation
import com.freedom.observation.api.ObservationSubmission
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
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationNature
import com.freedom.ocr.OcrManager
import com.freedom.ocr.OcrManagement
import com.freedom.ocr.OcrDiagnosticEvent
import com.freedom.runtime.api.RuntimeControl
import com.freedom.runtime.api.RuntimeFactOutcome
import com.freedom.runtime.control.PublicRuntimeImpl
import com.freedom.gesture.api.AndroidGestureSystem
import com.freedom.gesture.api.GestureApi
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

    @Volatile private var gestureHost: GestureApi? = null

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
        OcrManager.shared(
            this,
            uiSink = { event ->
                val generation = ocrMessageIdentity(event)?.first
                val scope = parseRoundScope(event.diagnosticScope, generation)?.scope
                    ?: generation?.let { FloatingFactScope(it) }
                publishFloating(scope?.copy(requestId = event.requestId), "ocr.host", event.code,
                    event.failureKind?.name, event.nature.toSourceEventNature(),
                    normalEvidence = event.result in setOf("SUCCESS", "EMPTY", "EMPTY_RESULT") &&
                        event.code.startsWith("OCR_CLIENT_REQUEST_"))
            },
            diagnosticSink = observation?.let { source ->
                { event ->
                    val occurredAt = System.nanoTime()
                    ocrObservationRecords(event).forEach { record ->
                        source.submit(record, occurredAtNanos = occurredAt, runtimeHandoff = true)
                    }
                }
            }
        )
    }

    /** One process-owned AI boundary; neither UI nor future business constructs another store. */
    internal val aiModel: AiConfiguration get() = aiOwner

    private val aiOwner: AiModelSystem by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val source = observationOwner
        AiModelSystem.forProcess(
            this,
            uiSink = { fact ->
                val origin = parseRoundScope(fact.diagnosticScope)
                publishFloating(origin?.scope?.copy(actionId = fact.requestDigest),
                    "ai.generation", if (fact.transportStage) "MODEL_TRANSPORT_STAGE" else "MODEL_ATTEMPT",
                    fact.code, fact.nature.toSourceEventNature(),
                    normalEvidence = fact.normalProgressEvidence)
            },
            observation = source?.let { archive ->
                { fact ->
                    val origin = parseRoundScope(fact.diagnosticScope)
                    val record = ObservationRecord.fromAi(
                        code = fact.code, provider = fact.provider?.name, attempt = fact.attempt,
                        elapsedMs = fact.attributes["elapsedMs"],
                        correlation = ObservationCorrelation(taskId = fact.taskDigest, actionId = fact.requestDigest),
                        nature = fact.nature.toObservationNature(),
                        transportStage = fact.transportStage
                    ).withRoundOrigin(origin)
                    ObservationRecord.groupedObservationFields(record,
                        fact.attributes.entries.map { ObservationRecord.diagnosticKey(it.key) to it.value })
                        .forEach { archive.submit(it, runtimeHandoff = true) }
                }
            }
        )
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
                    val origin = parseRoundScope(scope)
                    observation.submit(
                        ObservationRecord.fromInput(requestId, expectedLength, 0, 0, false, started = true)
                            .withRoundOrigin(origin),
                        runtimeHandoff = true
                    )
                    Unit
                }
            },
            onSegmentConfirmed = { scope, requestId, expectedLength, confirmedLength, attempted ->
                val origin = parseRoundScope(scope)
                runCatching {
                    publishFloating(origin?.scope?.copy(requestId = requestId),
                        "input.execution", "INPUT_SEGMENT_CONFIRMED", null, SourceEventNature.NORMAL, normalEvidence = true)
                }
                source?.submit(
                    ObservationRecord.fromInput(requestId, expectedLength, confirmedLength, attempted, false)
                        .withRoundOrigin(origin),
                    runtimeHandoff = true
                )
            },
            onResult = result@{ scope, requestId, expectedLength, result ->
                val origin = parseRoundScope(scope)
                runCatching {
                    publishFloating(origin?.scope?.copy(requestId = requestId),
                        "input.execution", "INPUT_RESULT", result.status.name,
                        result.nature.toSourceEventNature(),
                        normalEvidence = result.status == InputStatus.COMPLETE)
                }
                val observation = source ?: return@result
                val occurredAt = System.nanoTime()
                val record = ObservationRecord.fromInput(requestId, expectedLength, result.confirmedUtf16Length,
                    result.attemptedSegments, result.lastWriteUnverified, result.status.name,
                    readReason = result.readReason?.name, queryStage = result.queryStage,
                    nature = result.nature.toObservationNature()).withRoundOrigin(origin)
                observation.submit(
                    record, occurredAtNanos = occurredAt, runtimeHandoff = true
                )
            })
    }

    /** A transaction instance per selected conversation. Only its direct parent authorizes it. */
    private fun messageTransaction(target: MessageTarget): MessageTransaction =
        createMessageTransaction(
            runtimeImpl, runtimeImpl, textInput, aiOwner, conversationData, ocrOwner, target,
            uiSink = { fact ->
                val origin = parseRoundScope(fact.diagnosticScope, fact.generation, fact.transactionId)
                val scope = origin?.scope
                    ?: FloatingFactScope(fact.generation, fact.taskDigest, fact.transactionId)
                publishFloating(scope, "message.transaction", fact.outcome?.name ?: "FRAME_EVIDENCE",
                    fact.reason, SourceEventNature.NORMAL, normalEvidence = true)
            },
            observe = observationOwner?.let { source ->
                { fact ->
                    val origin = parseRoundScope(fact.diagnosticScope, fact.generation, fact.transactionId)
                    source.submit(
                        ObservationRecord.fromMessage(
                            outcome = fact.outcome?.name, reason = fact.reason,
                            correlation = ObservationCorrelation(
                                runId = "run-" + fact.generation, generation = fact.generation, taskId = fact.taskDigest,
                                transactionId = fact.transactionId, pageIdentity = fact.pageVersion?.let { "page-" + it },
                                windowIdentity = fact.windowId?.let { "window-" + it }
                            ),
                            framePhase = fact.framePhase, frameAttempt = fact.frameAttempt,
                            receiptSample = fact.receiptSample, rowIndex = fact.rowIndex,
                            normalProgressEvidence = fact.normalProgressEvidence
                        ).withRoundOrigin(origin), runtimeHandoff = true
                    )
                    Unit
                }
            }
        )

    /** Called only by an admitted main business, never starts a task by itself. */
    private fun conversationTransaction(
        entry: ConversationEntry,
        request: MessageRequest
    ): ConversationTransaction = createConversationTransaction(runtimeImpl, entry, request, ::messageTransaction) { source, locate ->
        createDynamicDetailTransaction(runtimeImpl, runtimeImpl, ocrOwner, source, locate)
    }

    private fun privateConversationTransaction(entry: ConversationEntry, request: MessageRequest): ConversationTransaction {
        val config = PrivateReplyConfiguration(this).read() ?: error("PRIVATE_REPLY_CONFIGURATION_UNAVAILABLE")
        val followUps = ConversationEntry.FollowUps(conversationData, config.image, config.interception, config.resources.size) {
            page, auth, region, clickable -> MessageParser.imageStatus(page, runtimeImpl, auth, region, clickable)
        }
        return createConversationTransaction(runtimeImpl, entry, request, ::messageTransaction, followUps) { source, locate ->
            createDynamicDetailTransaction(runtimeImpl, runtimeImpl, ocrOwner, source, locate)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val platform = AccessibilityAccess.client(this)
        runtimeImpl = PublicRuntimeImpl(platform)
        check(runtimeImpl.register(createPrivateMessagesBusiness(runtimeImpl, conversationData, ::privateConversationTransaction)))
        check(runtimeImpl.register(createDynamicBrowsingBusiness(runtimeImpl, runtimeImpl, ocrOwner)))
        check(runtimeImpl.register(createReceivedGreetingsBusiness(runtimeImpl, conversationData, GreetingConfiguration(this), ::conversationTransaction)))
        check(runtimeImpl.register(createNearbyBrowseBusiness(runtimeImpl) { source, locate ->
            createProfileVisitTransaction(runtimeImpl, source, locate) { from, regions ->
                createDynamicDetailTransaction(runtimeImpl, runtimeImpl, ocrOwner, from, regions)
            }
        }))
        AccessibilityAccess.installGestureHost { service, _ ->
            val engine = AndroidGestureSystem.create(service)
            gestureHost = engine
            AutoCloseable {
                if (gestureHost === engine) gestureHost = null
                engine.close()
            }
        }
        val observation = observationOwner
        // Only the process host knows observation. The runtime remains removable/portable.
        observation?.installSceneSource(nodeReader = { _, _ ->
            platform.readFaultNodes().toObservationScene()
        }) { _, at ->
            platform.readFaultScreenshot(AccessibilityFaultContext(occurredAtNanos = at))
                .toObservationScene(null)
        }
        val archiveFactSink: ((RuntimeFact) -> Unit)? = observation?.let { source ->
            { fact ->
                submitRuntimeObservation(source, fact, platform)
                Unit
            }
        }
        runtimeImpl.installRuntimeFactSink(
            segmentSink = archiveFactSink,
            uiSink = { fact ->
                publishRuntimeVisual(fact, SourceEventNature.valueOf(fact.nature.name))
            },
            archiveSink = archiveFactSink
        )
        AccessibilityAccess.installDiagnosticSink(
            onConnectionChanged = {
                FloatingWindowService.feedbackChanged()
                onAccessibilityConnectionChanged?.invoke()
            },
            sink = observation?.let { source ->
                { fact ->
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
                    Unit
                }
            }
        )
    }


}

private fun ScreenBounds.toObservationBounds() = ObservationFaultBounds(left, top, right, bottom)

// The actual process-host archive projection, separate from the UI consumer.
internal fun submitRuntimeObservation(source: Observation, fact: RuntimeFact,
                                      platform: AccessibilityClient): ObservationSubmission {
    val occurredAt = System.nanoTime()
    val attributes = mutableMapOf<String, String>()
    fact.connectionGeneration?.let { attributes["connection_generation"] = it.toString() }
    fact.configurationGeneration?.let { attributes["configuration_generation"] = it.toString() }
    fact.windowRevision?.let { attributes["window_revision"] = it.toString() }
    fact.pageReadBoundary?.let { attributes["page_read_boundary"] = it }
    fact.parentTransactionId?.let { attributes["parent_transaction_id"] = it }
    fact.gestureSegment?.let { segment ->
        if (segment.pointerReleaseReason == null) {
            attributes["gesture_segment_index"] = segment.index.toString()
            attributes["gesture_segment_elapsed_ms"] = "ms${segment.elapsedMs}"
            attributes["gesture_segment_duration_ms"] = segment.segmentDurationMs.toString()
            segment.status?.let { attributes["gesture_segment_status"] = it.name }
        } else {
            attributes["gesture_release_after_segment_index"] = segment.index.toString()
            attributes["gesture_release_elapsed_ms"] = "ms${segment.elapsedMs}"
            attributes["gesture_release_planned_duration_ms"] = segment.segmentDurationMs.toString()
            segment.status?.let { attributes["gesture_release_status"] = it.name }
        }
        attributes["gesture_plan_duration_ms"] = segment.plannedDurationMs.toString()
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
        nature = ObservationNature.valueOf(fact.nature.name), gestureStatus = fact.gestureStatus?.name,
        businessId = fact.businessId, roundOutcome = fact.roundOutcome?.name,
        childResultStatus = fact.childResultStatus?.name,
        waitObject = fact.waitObject, waitLimitMs = fact.waitLimitMs,
        gestureKind = fact.gestureKind, gestureDirection = fact.gestureDirection,
        gestureBounds = fact.gestureBounds?.toObservationBounds(),
        gestureDurationMs = fact.gestureDurationMs, gestureReason = fact.gestureReason,
        generatedGestureStart = fact.generatedGestureStart ?: fact.gestureSegment?.generatedStart,
        generatedGestureEnd = fact.generatedGestureEnd ?: fact.gestureSegment?.generatedEnd,
        queryStage = fact.queryStage
    )
    return source.submit(record, fact.faultContext?.let { context ->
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

private fun String.toSourceEventNature(): SourceEventNature = when (this) {
    "NORMAL" -> SourceEventNature.NORMAL
    "UNKNOWN" -> SourceEventNature.UNKNOWN
    "ANOMALY" -> SourceEventNature.ANOMALY
    "FAULT" -> SourceEventNature.FAULT
    else -> SourceEventNature.UNKNOWN
}

private fun String.toObservationNature(): com.freedom.observation.event.ObservationNature = when (this) {
    "NORMAL" -> com.freedom.observation.event.ObservationNature.NORMAL
    "UNKNOWN" -> com.freedom.observation.event.ObservationNature.UNKNOWN
    "ANOMALY" -> com.freedom.observation.event.ObservationNature.ANOMALY
    "FAULT" -> com.freedom.observation.event.ObservationNature.FAULT
    else -> com.freedom.observation.event.ObservationNature.UNKNOWN
}

internal data class RoundOrigin(
    val businessId: String,
    val generation: Long,
    val taskId: String,
    val transactionId: String?
) {
    val scope get() = FloatingFactScope(generation, taskId, transactionId)
    val correlation get() = ObservationCorrelation(runId = "run-$generation", generation = generation,
        taskId = taskId, transactionId = transactionId)
    val cycle get() = ObservationCycle(businessId, taskId, ObservationCyclePhase.STEP)
}

internal fun ObservationRecord.withRoundOrigin(origin: RoundOrigin?): ObservationRecord =
    inRound(origin?.correlation, origin?.cycle)

/** Parse the original producer identity once, without a lookup of the currently running task. */
internal fun parseRoundScope(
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
    return RoundOrigin(parts[0], generation, parts[2], leaf ?: expectedTransaction)
}

private fun ocrMessageIdentity(event: OcrDiagnosticEvent): Pair<Long, Long>? {
    // This token is emitted by MessageVisualOcr from the immutable observation ID, not a live page lookup.
    val parts = event.correlationId?.split('-')
    val generation = parts?.takeIf { it.size == 4 && it[0] == "message" && it[3].toIntOrNull()?.let { n -> n >= 0 } == true }
        ?.get(1)?.toLongOrNull()?.takeIf { it >= 0 }
    val page = if (generation != null) parts?.get(2)?.toLongOrNull()?.takeIf { it > 0 } else null
    return if (generation != null && page != null) generation to page else null
}

private fun ocrMessageOrigin(event: OcrDiagnosticEvent): ObservationCorrelation? =
    ocrMessageIdentity(event)?.let { (generation, page) ->
        ObservationCorrelation(runId = "run-$generation", generation = generation, pageIdentity = "page-$page")
    }

internal fun ocrObservationRecords(event: OcrDiagnosticEvent): List<ObservationRecord> {
    val messageOrigin = ocrMessageOrigin(event)
    val roundOrigin = parseRoundScope(event.diagnosticScope, messageOrigin?.generation)
    return ocrObservationRecords(event, roundOrigin, messageOrigin)
}

internal fun ocrObservationRecords(
    event: OcrDiagnosticEvent,
    roundOrigin: RoundOrigin?,
    messageOrigin: ObservationCorrelation?
): List<ObservationRecord> = ObservationRecord.fromOcr(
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
        pluginRequestOffsetMs = event.pluginRequestOffsetMs,
        hostFacts = event.hostFacts,
        diagnosticScoped = event.diagnosticScope != null,
        messageOrigin = messageOrigin,
        roundCorrelation = roundOrigin?.correlation,
        roundCycle = roundOrigin?.cycle,
        nature = event.nature.toObservationNature(),
        waitLimitMs = event.waitLimitMs,
        performanceFields = event.performanceFields,
    )
