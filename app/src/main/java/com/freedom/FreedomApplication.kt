package com.freedom

import com.freedom.observation.event.RoundOrigin
import com.freedom.observation.event.parseRoundScope

import android.app.Activity
import android.app.Application
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.accessibility.service.FreedomAccessibilityService
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationResult
import com.freedom.observation.event.ObservationFailureClass
import java.util.concurrent.atomic.AtomicLong
import com.freedom.ai.api.AiModelSystem
import com.freedom.ai.api.AiConfiguration
import com.freedom.conversation.api.ConversationData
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
import com.freedom.transactions.dynamic.DynamicDetailTransaction
import com.freedom.transactions.action.TransactionAction
import com.freedom.gesture.api.GestureStatus
import com.freedom.business.privatemessages.createPrivateMessagesBusiness
import com.freedom.business.dynamicbrowsing.createDynamicBrowsingBusiness
import com.freedom.business.receivedgreetings.createReceivedGreetingsBusiness
import com.freedom.business.nearbybrowse.createNearbyBrowseBusiness
import com.freedom.transactions.profile.createProfileVisitTransaction
import com.freedom.business.receivedgreetings.GreetingConfiguration
import com.freedom.observation.api.Observation
import com.freedom.observation.event.ObservationCorrelation
import com.freedom.ui.floating.FloatingWindowService
import com.freedom.ui.floating.FloatingRunFeedback
import com.freedom.ui.floating.FloatingFactScope
import com.freedom.ui.floating.SourceEventNature
import com.freedom.observation.event.ObservationRecord
import com.freedom.ocr.OcrManager
import com.freedom.ocr.OcrManagement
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
                ObservationRecord.fromFloating(event, success, reason)
            )
        }
    }

    @Volatile private var gestureHost: GestureApi? = null

    private var nativeService: FreedomAccessibilityService? = null
    private val sessionGeneration = AtomicLong()
    @Volatile private var running = false
    // These are resource handles, not a business registry or execution loop.
    private var privateMessages: AutoCloseable? = null
    private var receivedGreetings: AutoCloseable? = null
    private var dynamicBrowsing: AutoCloseable? = null
    private var nearbyBrowse: AutoCloseable? = null

    private fun reportLifecycle(event: String, generation: Long? = null) {
        runCatching {
            observationOwner?.submit(ObservationRecord(
                ObservationLevel.INFO, "app.lifecycle", event, ObservationResult.SUCCESS,
                correlation = ObservationCorrelation(runId = generation?.let { "run-$it" }, generation = generation),
                nonSensitiveContentConfirmed = true
            ), occurredAtNanos = System.nanoTime())
        }
    }

    internal fun isRunning(): Boolean = running

    internal fun start() {
        if (running) return
        val generation = sessionGeneration.incrementAndGet()
        running = true
        reportLifecycle("RUN_STARTED", generation)
        if (floatingFeedback.start(generation)) FloatingWindowService.feedbackChanged()
        nativeService?.let { service -> gestureHost?.let { attachBusinesses(service, it, generation) } }
    }

    internal fun stop() {
        if (!running) return
        running = false
        reportLifecycle("RUN_STOPPED", sessionGeneration.get())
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
        floatingFeedback.presentation(FreedomAccessibilityService.connected != null)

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

    private fun transactionUi(
        generation: Long, component: String, reason: String, nature: String,
        round: String? = null, transaction: String? = null, action: String? = null
    ) {
        publishFloating(FloatingFactScope(generation, round, transaction, action),
            component, if (nature == "FAULT") "PAGE_ISSUE" else "COMPONENT_FACT",
            reason, nature.toSourceEventNature())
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
        OcrManager.shared(
            this,
            uiSink = { event ->
                val scope = parseRoundScope(event.diagnosticScope)?.scope
                publishFloating(scope?.copy(requestId = event.requestId), "ocr.host", event.code,
                    event.failureKind?.name, event.nature.toSourceEventNature(),
                    normalEvidence = event.result in setOf("SUCCESS", "EMPTY", "EMPTY_RESULT") &&
                        event.code.startsWith("OCR_CLIENT_REQUEST_"))
            },
            observation = observationOwner
        )
    }

    /** One process-owned AI boundary; neither UI nor future business constructs another store. */
    internal val aiModel: AiConfiguration get() = aiOwner

    private val aiOwner: AiModelSystem by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AiModelSystem.forProcess(
            this,
            uiSink = { fact ->
                val origin = parseRoundScope(fact.diagnosticScope)
                publishFloating(origin?.scope?.copy(actionId = fact.requestDigest),
                    "ai.generation", if (fact.transportStage) "MODEL_TRANSPORT_STAGE" else "MODEL_ATTEMPT",
                    fact.code, fact.nature.toSourceEventNature(),
                    normalEvidence = fact.normalProgressEvidence)
            },
            observation = observationOwner
        )
    }

    /** Process-owned conversation storage. Observation consumes facts only. */
    private val conversationData: ConversationData by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ConversationData.forProcess(this, observationOwner)
    }

    private val textInput by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        TextInput(
            onSegmentConfirmed = { scope, requestId, _, _, _ ->
                val origin = parseRoundScope(scope)
                runCatching {
                    publishFloating(origin?.scope?.copy(requestId = requestId),
                        "input.execution", "INPUT_SEGMENT_CONFIRMED", null, SourceEventNature.NORMAL, normalEvidence = true)
                }
            },
            onResult = { scope, requestId, _, result ->
                val origin = parseRoundScope(scope)
                runCatching {
                    publishFloating(origin?.scope?.copy(requestId = requestId),
                        "input.execution", "INPUT_RESULT", result.status.name,
                        result.nature.toSourceEventNature(),
                        normalEvidence = result.status == InputStatus.COMPLETE)
                }
            }, observation = observationOwner)
    }

    /** A transaction instance per selected conversation. Only its direct parent authorizes it. */
    private fun messageTransaction(service: FreedomAccessibilityService, generation: Long, gesture: GestureApi, target: MessageTarget,
                                   business: String, round: String): MessageTransaction =
        createMessageTransaction(
            generation, service, gesture, textInput, aiOwner, conversationData, ocrOwner, target,
            uiSink = { fact ->
                val origin = parseRoundScope(fact.diagnosticScope, fact.generation, fact.transactionId)
                val scope = origin?.scope
                    ?: FloatingFactScope(fact.generation, fact.taskDigest, fact.transactionId)
                publishFloating(scope, "message.transaction", fact.outcome?.name ?: "FRAME_EVIDENCE",
                    fact.reason, SourceEventNature.NORMAL, normalEvidence = true)
            },
            observation = observationOwner,
            observeAction = { fact -> actionUi(generation, round, fact) },
            diagnosticRoundScope = "direct/$business/$generation/$round"
        )

    private fun actionUi(generation: Long, round: String?, fact: TransactionAction.Fact) {
        publishFloating(FloatingFactScope(generation, round ?: fact.origin, fact.origin, fact.actionId),
            "transactions.action", fact.eventType, fact.reason,
            if (fact.faultConfirmed) SourceEventNature.FAULT else SourceEventNature.NORMAL,
            normalEvidence = fact.eventType == "ACTION_RESULT" && fact.status == GestureStatus.COMPLETED,
            boundary = "ACTION_ENDED".takeIf { fact.eventType == "ACTION_CHANNEL_RELEASED" })
    }

    private fun detailTransaction(service: FreedomAccessibilityService, generation: Long, gesture: GestureApi, business: String, round: String,
        source: (AccessibilityNodeInfo) -> Boolean, locate: (AccessibilityNodeInfo) -> List<Rect>?): DynamicDetailTransaction =
        createDynamicDetailTransaction(service, gesture, ocrOwner, source, locate,
            observation = observationOwner, observationOrigin = RoundOrigin(business, generation, round, null),
            observe = { fact -> transactionUi(generation, "transactions.dynamic", fact.reason, fact.nature,
                round, fact.transactionId, fact.actionId) },
            observeAction = { fact -> actionUi(generation, round, fact) },
            diagnosticRoundScope = "direct/$business/$generation/$round")

    /** Factories bind concrete tools and this actual user session, never a business controller. */
    private fun conversationTransaction(
        service: FreedomAccessibilityService, generation: Long, gesture: GestureApi, business: String, round: String,
        entry: ConversationEntry, request: MessageRequest, privateReply: Boolean = false
    ): ConversationTransaction {
        val followUps = if (!privateReply) null else {
            val config = PrivateReplyConfiguration(this).read() ?: error("PRIVATE_REPLY_CONFIGURATION_UNAVAILABLE")
            ConversationEntry.FollowUps(conversationData, config.image, config.interception, config.resources.size)
        }
        return createConversationTransaction(service, gesture, entry, request,
            { target -> messageTransaction(service, generation, gesture, target, business, round) }, followUps,
            createDetail = { source, locate -> detailTransaction(service, generation, gesture, business, round, source, locate) },
            observation = observationOwner, observationOrigin = RoundOrigin(business, generation, round, null),
            observe = { fact -> transactionUi(generation, "transactions.conversation", fact.reason,
                fact.nature, round, fact.transactionId) },
            observeProfile = { fact -> transactionUi(generation, "transactions.profile", fact.reason,
                fact.nature, round, fact.transactionId) },
            observeAction = { fact -> actionUi(generation, round, fact) })
    }

    private fun attachBusinesses(service: FreedomAccessibilityService, gesture: GestureApi, generation: Long) {
        if (!running || gestureHost !== gesture || FreedomAccessibilityService.connected !== service) return
        val live = { running && sessionGeneration.get() == generation && gestureHost === gesture &&
            FreedomAccessibilityService.connected === service }
        fun businessUi(component: String): (String, String, String?) -> Unit = { reason, nature, round ->
            val boundary = reason in setOf("ROUND_COMPLETE", "ROUND_DEFERRED", "ROUND_ABORTED")
            val event = if (boundary || reason == "ROUND_STARTED") reason
                else if (nature == "NORMAL") "COMPONENT_FACT" else "PAGE_ISSUE"
            publishFloating(FloatingFactScope(generation, round), component, event, reason,
                nature.toSourceEventNature(),
                normalEvidence = reason == "ROUND_STARTED" || reason == "ROUND_COMPLETE",
                boundary = "ROUND_ENDED".takeIf { boundary })
        }
        val actions: (TransactionAction.Fact) -> Unit = { fact ->
            actionUi(generation, null, fact)
        }
        try {
            privateMessages = createPrivateMessagesBusiness(service, service::registerEvent, gesture, conversationData,
                { round, entry, request -> conversationTransaction(service, generation, gesture, "private-messages", round, entry, request, true) },
                live, generation, observationOwner, businessUi("business.private-messages"), actions)
            receivedGreetings = createReceivedGreetingsBusiness(service, service::registerEvent, gesture, conversationData,
                GreetingConfiguration(this),
                { round, entry, request -> conversationTransaction(service, generation, gesture, "received-greetings", round, entry, request) },
                live, generation, observationOwner, businessUi("business.received-greetings"), actions)
            dynamicBrowsing = createDynamicBrowsingBusiness(service, service::registerEvent, gesture, ocrOwner, live,
                generation, observationOwner, businessUi("business.dynamic-browsing"), actions,
                createDetail = { round, source, locate ->
                    detailTransaction(service, generation, gesture, "dynamic-browsing", round, source, locate)
                })
            nearbyBrowse = createNearbyBrowseBusiness(service, service::registerEvent, gesture,
                { round, source, locate ->
                    createProfileVisitTransaction(service, gesture, source, locate,
                        createDetail = { from, regions -> detailTransaction(service, generation, gesture, "nearby-browse", round, from, regions) },
                        observation = observationOwner, observationOrigin = RoundOrigin("nearby-browse", generation, round, null),
                        observe = { fact -> transactionUi(generation, "transactions.profile", fact.reason,
                            fact.nature, round, fact.transactionId) },
                        observeAction = { fact -> actionUi(generation, round, fact) })
                }, live, generation, observationOwner, businessUi("business.nearby-browse"), actions)
        } catch (_: RuntimeException) {
            runCatching {
                observationOwner?.submit(ObservationRecord(
                    ObservationLevel.WARN, "app.lifecycle", "PAGE_ISSUE", ObservationResult.UNKNOWN,
                    reason = "BUSINESS_ATTACH_FAILED", message = "Main host lifecycle: PAGE_ISSUE",
                    correlation = ObservationCorrelation(runId = "run-$generation", generation = generation),
                    nonSensitiveContentConfirmed = true, faultClass = ObservationFailureClass.UNKNOWN
                ), occurredAtNanos = System.nanoTime())
            }
            stop()
            transactionUi(generation, "app.lifecycle", "BUSINESS_ATTACH_FAILED", "FAULT")
        }
    }

    override fun onCreate() {
        super.onCreate()
        FreedomAccessibilityService.connectionChanged = ::serviceChanged
        FreedomAccessibilityService.connected?.let(::serviceChanged)
    }

    private fun serviceChanged(service: FreedomAccessibilityService?) {
        if (nativeService === service) return
        val old = gestureHost
        gestureHost = null
        observationOwner?.bindNativeService(null)
        detachBusinesses()
        old?.close()
        nativeService = service
        observationOwner?.bindNativeService(service)
        reportLifecycle(if (service == null) "SERVICE_DISCONNECTED" else "SERVICE_CONNECTED",
            sessionGeneration.get().takeIf { running })
        if (service != null) {
            val engine = AndroidGestureSystem.create(service)
            gestureHost = engine
            if (running) attachBusinesses(service, engine, sessionGeneration.get())
        }
        onAccessibilityConnectionChanged?.invoke()
        FloatingWindowService.feedbackChanged()
    }
}

private fun String.toSourceEventNature(): SourceEventNature =
    if (this == "FAULT") SourceEventNature.FAULT else SourceEventNature.NORMAL

private val RoundOrigin.scope get() = FloatingFactScope(generation, taskId, transactionId)
