package com.freedom

import android.app.Activity
import android.app.Application
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.AccessibilityClient
import com.freedom.accessibility.api.PageSnapshot
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationResult
import com.freedom.observation.event.ObservationFailureClass
import java.util.concurrent.atomic.AtomicLong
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
import com.freedom.transactions.dynamic.DynamicDetailTransaction
import com.freedom.transactions.action.TransactionAction
import com.freedom.gesture.api.GestureStatus
import com.freedom.business.privatemessages.createPrivateMessagesBusiness
import com.freedom.business.dynamicbrowsing.createDynamicBrowsingBusiness
import com.freedom.business.receivedgreetings.createReceivedGreetingsBusiness
import com.freedom.business.nearbybrowse.createNearbyBrowseBusiness
import com.freedom.transactions.profile.createProfileVisitTransaction
import com.freedom.business.receivedgreetings.GreetingConfiguration
import com.freedom.accessibility.api.AccessibilityAccess
import com.freedom.observation.api.Observation
import com.freedom.observation.event.ObservationCorrelation
import com.freedom.observation.event.ObservationCycle
import com.freedom.observation.event.ObservationCyclePhase
import com.freedom.ui.floating.FloatingWindowService
import com.freedom.ui.floating.FloatingRunFeedback
import com.freedom.ui.floating.FloatingFactScope
import com.freedom.ui.floating.SourceEventNature
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationNature
import com.freedom.ocr.OcrManager
import com.freedom.ocr.OcrManagement
import com.freedom.ocr.OcrDiagnosticEvent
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

    private val platform: AccessibilityClient by lazy { AccessibilityAccess.client(this) }
    private val sessionGeneration = AtomicLong()
    @Volatile private var running = false
    // These are resource handles, not a business registry or execution loop.
    private var privateMessages: AutoCloseable? = null
    private var receivedGreetings: AutoCloseable? = null
    private var dynamicBrowsing: AutoCloseable? = null
    private var nearbyBrowse: AutoCloseable? = null

    internal fun isRunning(): Boolean = running

    internal fun start() {
        if (running) return
        val generation = sessionGeneration.incrementAndGet()
        running = true
        if (floatingFeedback.start(generation)) FloatingWindowService.feedbackChanged()
        gestureHost?.let { attachBusinesses(it, generation) }
    }

    internal fun stop() {
        if (!running) return
        running = false
        detachBusinesses()
        if (floatingFeedback.stop(sessionGeneration.get())) FloatingWindowService.feedbackChanged()
    }

    private fun detachBusinesses() {
        privateMessages?.close()
        receivedGreetings?.close()
        dynamicBrowsing?.close()
        nearbyBrowse?.close()
        privateMessages = null
        receivedGreetings = null
        dynamicBrowsing = null
        nearbyBrowse = null
    }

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

    internal fun isRunningFromFloating(): Boolean = isRunning()

    private fun sourceFact(
        generation: Long, component: String, reason: String, nature: String,
        round: String? = null, transaction: String? = null, action: String? = null,
        business: String? = component.takeIf { it.startsWith("business.") }?.removePrefix("business.")
    ) {
        val classification = nature.toObservationNature()
        val phase = when (reason) {
            "ROUND_STARTED" -> ObservationCyclePhase.START
            "ROUND_COMPLETE" -> ObservationCyclePhase.COMPLETE
            "ROUND_DEFERRED" -> ObservationCyclePhase.DEFERRED
            "ROUND_ABORTED" -> ObservationCyclePhase.ABORT
            else -> ObservationCyclePhase.STEP
        }
        val event = if (phase != ObservationCyclePhase.STEP) reason else
            if (classification == ObservationNature.NORMAL) "COMPONENT_FACT" else "PAGE_ISSUE"
        val outcome = when (phase) {
            ObservationCyclePhase.COMPLETE, ObservationCyclePhase.START -> ObservationResult.SUCCESS
            ObservationCyclePhase.ABORT -> ObservationResult.CANCELLED
            ObservationCyclePhase.DEFERRED -> ObservationResult.UNKNOWN
            else -> ObservationResult.UNKNOWN
        }
        val cycle = round?.let { id -> business?.let { ObservationCycle(it, id, phase) } }
        val correlation = ObservationCorrelation(runId = "run-$generation", generation = generation,
            taskId = round, transactionId = transaction, actionId = action)
        val record = ObservationRecord(
            level = if (classification == ObservationNature.NORMAL) ObservationLevel.INFO else ObservationLevel.WARN,
            component = component, eventType = event, result = outcome, reason = reason,
            message = if (component == "app.lifecycle") "Main host lifecycle: $event" else "",
            correlation = correlation, cycle = cycle, nonSensitiveContentConfirmed = true,
            faultClass = ObservationFailureClass.UNKNOWN.takeIf { classification == ObservationNature.FAULT },
            nonFaultNature = classification.takeUnless { it == ObservationNature.FAULT }
        )
        observationOwner?.submit(record, occurredAtNanos = System.nanoTime(), runtimeHandoff = true)
        publishFloating(FloatingFactScope(generation, round, transaction, action),
            component, event, reason, nature.toSourceEventNature(),
            normalEvidence = phase == ObservationCyclePhase.START || phase == ObservationCyclePhase.COMPLETE,
            boundary = "ROUND_ENDED".takeIf { phase in setOf(ObservationCyclePhase.COMPLETE,
                ObservationCyclePhase.DEFERRED, ObservationCyclePhase.ABORT) })
    }

    // A single foreground Activity callback consumes the existing platform lifecycle facts.
    @Volatile internal var onAccessibilityConnectionChanged: (() -> Unit)? = null

    /** The floating user control may stop, but cannot start or acquire business authority. */
    internal fun stopFromFloating(): Boolean {
        if (!isRunning()) return false
        stop()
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
                val scope = parseRoundScope(event.diagnosticScope)?.scope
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
        TextInput(platform,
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
    private fun messageTransaction(generation: Long, gesture: GestureApi, target: MessageTarget,
                                   business: String, round: String): MessageTransaction =
        createMessageTransaction(
            generation, platform, gesture, textInput, aiOwner, conversationData, ocrOwner, target,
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
                        ).withRoundOrigin(origin).let { record ->
                            val nature = fact.nature?.toObservationNature()
                            val wait = if (fact.waitId == null || fact.waitStarted == null) emptyMap() else
                                if (fact.waitStarted == true) mapOf("wait_phase" to "STARTED", "wait_object" to "AI_GENERATION",
                                    "wait_reason" to fact.reason)
                                else mapOf("wait_phase" to "ENDED", "wait_end_reason" to (fact.waitOutcome ?: fact.reason))
                            record.copy(correlation = record.correlation.copy(requestId = fact.waitId),
                                attributes = record.attributes + wait,
                                faultClass = ObservationFailureClass.UNKNOWN.takeIf { nature == ObservationNature.FAULT },
                                nonFaultNature = nature?.takeUnless { it == ObservationNature.FAULT } ?: record.nonFaultNature)
                        }, occurredAtNanos = System.nanoTime(), runtimeHandoff = true
                    )
                    Unit
                }
            },
            observeAction = { fact -> actionFact(generation, business, round, fact) },
            diagnosticRoundScope = "direct/$business/$generation/$round"
        )

    private fun actionFact(generation: Long, business: String, round: String?, fact: TransactionAction.Fact) {
        val task = round ?: fact.origin
        val transaction = fact.origin
        val type = fact.eventType
        val nature = if (fact.faultConfirmed) ObservationNature.FAULT else
            if (fact.status == GestureStatus.UNKNOWN || fact.status == GestureStatus.FAILED)
                ObservationNature.ANOMALY else ObservationNature.NORMAL
        val attributes = buildMap {
            put("connection_generation", fact.connectionGeneration.toString())
            put("configuration_generation", fact.configurationGeneration.toString())
            put("gesture_description", fact.description)
            fact.status?.let { put("gesture_status", it.name) }
            when (type) {
                "ACTION_REQUESTED" -> {
                    put("wait_phase", "STARTED"); put("wait_object", "GESTURE_RESULT")
                    put("wait_reason", "ACTION_RESERVED")
                }
                "ACTION_RECEIPT_WAIT_STARTED" -> {
                    put("wait_phase", "CHANGED"); put("wait_stage", "PLATFORM_CALLBACK_WAIT")
                }
                "WAIT_STARTED" -> {
                    put("wait_phase", "STARTED"); put("wait_object", "ACTION_RECEIPT")
                    put("wait_reason", fact.reason ?: "AWAIT_ACTION_RECEIPT")
                }
                "WAIT_ENDED", "ACTION_RESULT" -> {
                    put("wait_phase", "ENDED")
                    put("wait_end_reason", fact.reason ?: fact.status?.name ?: "UNKNOWN")
                }
                "ACTION_SUBMISSION" -> if (fact.reason == "ENGINE_REJECTED") {
                    put("wait_phase", "ENDED"); put("wait_end_reason", "ENGINE_REJECTED")
                }
                "ACTION_CHANNEL_RELEASED" -> put("fault_boundary", "ACTION_ENDED")
            }
            if ("wait_phase" in this) fact.waitLimitMs?.let { put("wait_limit_ms", it.toString()) }
            fact.segment?.let {
                put("gesture_segment_index", it.index.toString())
                put("gesture_segment_elapsed_ms", "ms" + it.elapsedMs)
                put("gesture_segment_duration_ms", it.segmentDurationMs.toString())
                put("gesture_plan_duration_ms", it.plannedDurationMs.toString())
                it.pointerReleaseReason?.let { reason -> put("gesture_release_reason", reason) }
                it.generatedStart?.let { point -> put("gesture_start", "${point.first},${point.second}") }
                it.generatedEnd?.let { point -> put("gesture_end", "${point.first},${point.second}") }
            }
        }
        val record = ObservationRecord(
            level = if (nature == ObservationNature.NORMAL) ObservationLevel.INFO else ObservationLevel.WARN,
            component = "transactions.action", eventType = type,
            result = when (fact.status) {
                GestureStatus.COMPLETED -> ObservationResult.SUCCESS
                GestureStatus.CANCELLED -> ObservationResult.CANCELLED
                GestureStatus.FAILED -> ObservationResult.FAILURE
                else -> ObservationResult.UNKNOWN
            },
            reason = fact.reason, correlation = ObservationCorrelation(runId = "run-$generation",
                generation = generation, taskId = task, transactionId = transaction,
                actionId = fact.actionId, requestId = if (type.startsWith("WAIT_")) "wait-${fact.actionId}" else null,
                pageIdentity = "page-${fact.pageVersion}", windowIdentity = "window-${fact.windowId}"),
            attributes = attributes, nonSensitiveContentConfirmed = true,
            cycle = task?.let { ObservationCycle(business, it, ObservationCyclePhase.STEP) },
            faultClass = ObservationFailureClass.UNKNOWN.takeIf { fact.faultConfirmed },
            nonFaultNature = nature.takeUnless { it == ObservationNature.FAULT }
        )
        observationOwner?.submit(record, occurredAtNanos = fact.occurredAtNanos, runtimeHandoff = true)
        publishFloating(FloatingFactScope(generation, task, transaction, fact.actionId,
            connectionGeneration = fact.connectionGeneration, configurationGeneration = fact.configurationGeneration),
            "transactions.action", type, fact.reason, nature.name.toSourceEventNature(),
            normalEvidence = type == "ACTION_RESULT" && fact.status == GestureStatus.COMPLETED,
            boundary = "ACTION_ENDED".takeIf { type == "ACTION_CHANNEL_RELEASED" })
    }

    private fun detailTransaction(generation: Long, gesture: GestureApi, business: String, round: String,
        source: (PageSnapshot) -> Boolean, locate: (PageSnapshot) -> List<ScreenBounds>?): DynamicDetailTransaction =
        createDynamicDetailTransaction(platform, gesture, platform, ocrOwner, source, locate,
            observe = { fact -> sourceFact(generation, "transactions.dynamic", fact.reason, fact.nature,
                round, fact.transactionId, fact.actionId, business) },
            observeAction = { fact -> actionFact(generation, business, round, fact) },
            diagnosticRoundScope = "direct/$business/$generation/$round")

    /** Factories bind concrete tools and this actual user session, never a business controller. */
    private fun conversationTransaction(
        generation: Long, gesture: GestureApi, business: String, round: String,
        entry: ConversationEntry, request: MessageRequest, privateReply: Boolean = false
    ): ConversationTransaction {
        val followUps = if (!privateReply) null else {
            val config = PrivateReplyConfiguration(this).read() ?: error("PRIVATE_REPLY_CONFIGURATION_UNAVAILABLE")
            ConversationEntry.FollowUps(conversationData, config.image, config.interception, config.resources.size) {
                page, region, clickable, current -> MessageParser.imageStatus(page, platform, region, clickable, current)
            }
        }
        return createConversationTransaction(platform, gesture, entry, request,
            { target -> messageTransaction(generation, gesture, target, business, round) }, followUps,
            createDetail = { source, locate -> detailTransaction(generation, gesture, business, round, source, locate) },
            observe = { fact -> sourceFact(generation, "transactions.conversation", fact.reason,
                fact.nature, round, fact.transactionId, business = business) },
            observeProfile = { fact -> sourceFact(generation, "transactions.profile", fact.reason,
                fact.nature, round, fact.transactionId, business = business) },
            observeAction = { fact -> actionFact(generation, business, round, fact) })
    }

    private fun attachBusinesses(gesture: GestureApi, generation: Long) {
        if (!running || gestureHost !== gesture) return
        val live = { running && sessionGeneration.get() == generation && gestureHost === gesture }
        fun observer(component: String): (String, String, String?) -> Unit = { reason, nature, round ->
            sourceFact(generation, component, reason, nature, round)
        }
        fun actions(business: String): (TransactionAction.Fact) -> Unit = { fact ->
            actionFact(generation, business, null, fact)
        }
        try {
            privateMessages = createPrivateMessagesBusiness(platform, gesture, conversationData,
                { round, entry, request -> conversationTransaction(generation, gesture, "private-messages", round, entry, request, true) },
                live, observer("business.private-messages"), actions("private-messages"))
            receivedGreetings = createReceivedGreetingsBusiness(platform, gesture, conversationData,
                GreetingConfiguration(this),
                { round, entry, request -> conversationTransaction(generation, gesture, "received-greetings", round, entry, request) },
                live, observer("business.received-greetings"), actions("received-greetings"))
            dynamicBrowsing = createDynamicBrowsingBusiness(platform, gesture, ocrOwner, live,
                observer("business.dynamic-browsing"), actions("dynamic-browsing"),
                createDetail = { round, source, locate ->
                    detailTransaction(generation, gesture, "dynamic-browsing", round, source, locate)
                })
            nearbyBrowse = createNearbyBrowseBusiness(platform, gesture,
                { round, source, locate ->
                    createProfileVisitTransaction(platform, gesture, source, locate,
                        createDetail = { from, regions -> detailTransaction(generation, gesture, "nearby-browse", round, from, regions) },
                        observe = { fact -> sourceFact(generation, "transactions.profile", fact.reason,
                            fact.nature, round, fact.transactionId, business = "nearby-browse") },
                        observeAction = { fact -> actionFact(generation, "nearby-browse", round, fact) })
                }, live, observer("business.nearby-browse"), actions("nearby-browse"))
        } catch (_: RuntimeException) {
            stop()
            sourceFact(generation, "app.lifecycle", "BUSINESS_ATTACH_FAILED", "FAULT")
        }
    }

    override fun onCreate() {
        super.onCreate()
        AccessibilityAccess.installGestureHost { service, _ ->
            val engine = AndroidGestureSystem.create(service)
            gestureHost = engine
            if (running) attachBusinesses(engine, sessionGeneration.get())
            AutoCloseable {
                if (gestureHost === engine) {
                    gestureHost = null
                    detachBusinesses()
                }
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
            priorRevision = prior?.finishedStatus?.windowRevision,
            priorCapturedAtMillis = prior?.capturedAtMillis,
            priorPartialReason = prior?.partialReason?.name,
            priorQueryStage = null,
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
    val taskId: String?,
    val transactionId: String?
) {
    val scope get() = FloatingFactScope(generation, taskId, transactionId)
    val correlation get() = ObservationCorrelation(runId = "run-$generation", generation = generation,
        taskId = taskId, transactionId = transactionId)
    val cycle get() = taskId?.let { ObservationCycle(businessId, it, ObservationCyclePhase.STEP) }
}

internal fun ObservationRecord.withRoundOrigin(origin: RoundOrigin?): ObservationRecord =
    if (origin == null) this
    else if (origin.cycle != null) inRound(origin.correlation, origin.cycle)
    else if (correlation.generation?.let { it != origin.generation } == true ||
        correlation.transactionId?.let { it != origin.transactionId } == true) this
    else copy(correlation = correlation.copy(runId = origin.correlation.runId,
        generation = origin.generation, transactionId = origin.transactionId))

/** Parse the original producer identity once, without a lookup of the currently running task. */
internal fun parseRoundScope(
    token: String?, expectedGeneration: Long? = null, expectedTransaction: String? = null
): RoundOrigin? {
    val parts = token?.split('/') ?: return null
    if (parts.size == 5 && parts[0] == "direct") {
        val business = parts[1].takeIf { it in setOf("private-messages", "received-greetings", "dynamic-browsing", "nearby-browse") } ?: return null
        val generation = parts[2].toLongOrNull()?.takeIf { it >= 0 } ?: return null
        val round = parts[3].takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,96}")) } ?: return null
        val transaction = parts[4].takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,96}")) } ?: return null
        if (expectedGeneration != null && expectedGeneration != generation ||
            expectedTransaction != null && expectedTransaction != transaction) return null
        return RoundOrigin(business, generation, round, transaction)
    }
    if (parts.size == 3 && parts[0] == "transaction") {
        val generation = parts[1].toLongOrNull()?.takeIf { it >= 0 } ?: return null
        val transaction = parts[2].takeIf { it.matches(Regex("[a-f0-9]{64}")) } ?: return null
        if (expectedGeneration != null && expectedGeneration != generation ||
            expectedTransaction != null && expectedTransaction != transaction) return null
        return RoundOrigin("transaction", generation, null, transaction)
    }
    if (parts.size !in 3..4 || !parts[0].matches(Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,95}")) ||
        !parts[2].matches(Regex("[a-f0-9]{64}"))) return null
    val leaf = parts.getOrNull(3)
    if (leaf != null && (!leaf.matches(Regex("[a-f0-9]{64}")) ||
            (expectedTransaction != null && expectedTransaction != leaf))) return null
    val generation = parts[1].toLongOrNull()?.takeIf { it >= 0 } ?: return null
    if (expectedGeneration != null && expectedGeneration != generation) return null
    return RoundOrigin(parts[0], generation, parts[2], leaf ?: expectedTransaction)
}

private fun ocrMessageOrigin(event: OcrDiagnosticEvent): ObservationCorrelation? {
    // Connection/configuration and page identities are platform facts, not user run generations.
    val parts = event.correlationId?.split('-') ?: return null
    if (parts.size != 5 || parts[0] != "message") return null
    val connection = parts[1].toLongOrNull()?.takeIf { it >= 0 } ?: return null
    val configuration = parts[2].toLongOrNull()?.takeIf { it >= 0 } ?: return null
    val page = parts[3].toLongOrNull()?.takeIf { it > 0 } ?: return null
    val row = parts[4].toIntOrNull()?.takeIf { it >= 0 } ?: return null
    val origin = parseRoundScope(event.diagnosticScope)
    return ObservationCorrelation(runId = origin?.correlation?.runId, generation = origin?.generation,
        taskId = origin?.taskId, transactionId = origin?.transactionId, pageIdentity = "page-$page",
        traceId = "message-$connection-$configuration-$page-$row")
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
