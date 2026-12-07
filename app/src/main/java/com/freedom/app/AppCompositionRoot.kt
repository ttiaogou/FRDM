package com.freedom.app
import com.freedom.data.social.momo.receivedgreetings.MomoSayHiTraversalCheckpointDataStore
import com.freedom.data.social.momo.receivedgreetings.ReceivedGreetingsSendReturnDataStore
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRepository
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnRepository
import com.freedom.features.aireply.receivedgreetings.toReplySourceEvidence

import com.freedom.features.aireply.shared.reply.AiReplyDraftCoordinator

import com.freedom.features.shared.personalvisit.NearbyPage

import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.BusinessCycleOrigin
import com.freedom.core.logging.RunDiagnosticEvent
import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.SystemClock
import android.provider.Settings
import android.content.Intent
import android.os.Build
import com.freedom.accessibility.FreedomAccessibilityService
import com.freedom.adapters.accessibility.android.AndroidAccessibilityEventPipeline
import com.freedom.adapters.ai.DeepSeekAiModelTransport
import com.freedom.adapters.ai.OpenAiCompatibleAiModelTransport
import com.freedom.adapters.accessibility.android.AndroidAccessibilityGateway
import com.freedom.adapters.accessibility.android.AndroidAccessibilityServiceRecoveryCoordinator
import com.freedom.adapters.accessibility.android.AndroidGestureVisualizer
import com.freedom.adapters.accessibility.android.AndroidMonitorLogPresenter
import com.freedom.adapters.accessibility.android.AndroidMonitorPreviewScheduler
import com.freedom.adapters.accessibility.android.AndroidOverlayPort
import com.freedom.adapters.accessibility.android.AndroidServiceReceiverRegistry
import com.freedom.adapters.accessibility.android.AndroidWindowContextTracker
import com.freedom.adapters.accessibility.android.MonitorOverlay
import com.freedom.adapters.android.AndroidAppLabelResolver
import com.freedom.adapters.android.MonitorActions
import com.freedom.adapters.android.gestures.MomoGesturePolicySettingsProvider
import com.freedom.adapters.android.gestures.AndroidGestureCalibrationPresentationAdapter
import com.freedom.adapters.android.gestures.AndroidGestureCalibrationHost
import com.freedom.adapters.runtime.android.AccountBrowseModeRuntimeAdapter
import com.freedom.adapters.runtime.android.NearbyBrowseModeRuntimeAdapter
import com.freedom.adapters.runtime.android.AiReplyModeRuntimeAdapter
import com.freedom.adapters.runtime.android.HandlerTaskScheduler
import com.freedom.adapters.social.momo.MomoAppDescriptor
import com.freedom.features.aireply.ai.AiDecisionTaskIds
import com.freedom.features.aireply.ai.EngineBackedAiDecisionGateway
import com.freedom.features.aireply.policy.AiReplyPolicyRegistry
import com.freedom.features.aireply.policy.PolicyRegistry
import com.freedom.features.aireply.ai.TransportBackedAiModelProvider
import com.freedom.adapters.social.momo.MomoSocialAdapter
import com.freedom.adapters.social.momo.receivedgreetings.createMomoReceivedGreetingsWorkflow
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsReturnTargetPolicy
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsCardDeckFacts
import com.freedom.application.ports.AiModelCloudConsentSettings
import com.freedom.application.ports.GestureCalibrationPresentationPort
import com.freedom.application.ports.GestureSettingsRepository
import com.freedom.application.ports.MonitorControlRepository
import com.freedom.application.ports.MonitorSnapshotRepository
import com.freedom.application.ports.OcrReviewRepository
import com.freedom.application.ports.RunDiagnosticsPort
import com.freedom.application.ports.SessionSampleArchivePort
import com.freedom.application.ports.TaskLaunchParametersRepository
import com.freedom.application.ports.ImagePoolResourcePort
import com.freedom.application.runtime.RunSessionCommandUseCase
import com.freedom.application.runtime.RunGenerationClock
import com.freedom.application.runtime.RunSessionCoordinator
import com.freedom.application.runtime.EntryPageObservationRetry
import com.freedom.core.accessibility.api.UnifiedAccessibilityEntry
import com.freedom.core.accessibility.api.UnifiedAccessibilityEvent
import com.freedom.core.accessibility.events.InputOriginClassifier
import com.freedom.core.accessibility.events.TouchInteractionMonitor
import com.freedom.core.accessibility.gesture.toGestureCoordinateContext
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel
import com.freedom.core.runtime.RunMode
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.PageObservationCoordinator
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import com.freedom.core.runtime.UiWriteAuthorization
import com.freedom.core.runtime.UiWriteScope
import com.freedom.core.runtime.PageFingerprintRoute
import com.freedom.core.runtime.TargetAppReadinessController
import com.freedom.data.MonitorStoreRepository
import com.freedom.data.MonitorStoreSnapshotRepository
import com.freedom.data.OcrReviewStore
import com.freedom.data.AccountBrowseCheckpointDataStore
import com.freedom.data.RecoveryScheduleDataStore
import com.freedom.data.RunDiagnosticsManager
import com.freedom.data.SharedPreferencesAiModelCloudConsent
import com.freedom.data.SharedPreferencesGestureSettingsRepository
import com.freedom.data.TaskLaunchParametersStore
import com.freedom.data.ImagePoolMediaStore
import com.freedom.data.ContactMessageLedgerDataStore
import com.freedom.data.ai.EncryptedAiModelConfigurationRepository
import com.freedom.data.ai.AiReplyPersonalizationStore
import com.freedom.data.database.LocalConversationRepository
import com.freedom.data.database.LocalReplyTaskRepository
import com.freedom.data.database.LocalReplySegmentTaskRepository
import com.freedom.features.aireply.ai.ReplyTaskRepository
import com.freedom.features.aireply.ai.ReplySegmentTaskRepository
import com.freedom.data.PrivateMessagesTraversalCheckpointDataStore
import com.freedom.features.aireply.ports.PrivateMessagesTraversalCheckpointRepository
import com.freedom.features.aireply.domain.contact.ContactMessageLedgerRepository
import com.freedom.data.samples.MomoChatSampleArchiveDataStore
import com.freedom.features.aireply.AiReplyObservationRuntime
import com.freedom.features.aireply.receivedgreetings.createReceivedGreetingsTaskIntegration
import com.freedom.features.aireply.ai.AiModelServiceProvider
import com.freedom.features.aireply.ai.ConversationContextManager
import com.freedom.features.aireply.ai.AiModelConfigurationRepository
import com.freedom.features.aireply.ai.AiReplyPersonalizationRepository
import com.freedom.features.accountbrowse.ports.AccountBrowseCheckpointRepository
import com.freedom.features.recovery.RecoveryScheduleRepository
import com.freedom.features.recovery.UnifiedRecoveryTransactionManager
import com.freedom.features.conversation.domain.contact.ContactIdentityConfidence
import com.freedom.features.conversation.domain.contact.ContactHistoryResolver
import com.freedom.features.conversation.ports.ConversationRepository
import com.freedom.gesture.api.GestureApi as PublicGestureApi
import com.freedom.application.gesture.GestureRuntimeFactory
import com.freedom.application.gesture.GestureRuntimeHandle
import com.freedom.application.monitor.AccessibilityTreePreviewUseCase
import com.freedom.application.monitor.GlobalNodeLayoutVisualizationUseCase
import com.freedom.accessibility.gesture.GestureCalibrationController
import com.freedom.stability.MonitorKeepAliveService
import java.io.File
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Register the three top-level page routes in the existing observation-only router.
 * Recovery adapters keep their own task-scoped registry and checkpoint semantics. */
internal fun PageObservationCoordinator.registerEntryPageRoutes(targetPackage: () -> String) {
    registerFingerprintRoute(PageFingerprintRoute("ENTRY:AI_REPLY_PRIVATE_MESSAGES") {
        it.packageName == targetPackage() &&
            it.semanticPage == "CHAT_LIST" && it.adapterFingerprint.isNullOrBlank()
    })
    registerFingerprintRoute(PageFingerprintRoute("ENTRY:AI_REPLY_RECEIVED_GREETINGS") {
        it.packageName == targetPackage() &&
            it.semanticPage == "NON_CHAT" &&
            it.adapterFingerprint?.contains("|page=RECEIVED_GREETINGS_LIST|") == true
    })
    registerFingerprintRoute(PageFingerprintRoute("ENTRY:ACCOUNT_BROWSE") {
        it.packageName == targetPackage() &&
            it.semanticPage == "DYNAMIC_FEED" && !it.adapterFingerprint.isNullOrBlank()
    })
    registerFingerprintRoute(PageFingerprintRoute("ENTRY:NEARBY_BROWSE") {
        it.packageName == targetPackage() && it.semanticPage == "NEARBY_LIST" &&
            it.adapterFingerprint?.contains("|page=NEARBY_LIST|") == true
    })
}

/**
 * The single application composition root. Data implementations are constructed here and exposed
 * only through application-facing ports. Activity and AccessibilityService graphs are scoped to
 * their platform lifetimes and receive the shared application repositories.
 */
class AppCompositionRoot(context: Context) {
    val appContext: Context = context.applicationContext

    val monitorRepository: MonitorControlRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MonitorStoreRepository(appContext)
    }
    val diagnostics: RunDiagnosticsPort by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RunDiagnosticsManager.get(appContext)
    }
    val gestureSettingsRepository: GestureSettingsRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        SharedPreferencesGestureSettingsRepository(appContext)
    }
    val taskLaunchParametersRepository: TaskLaunchParametersRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        TaskLaunchParametersStore(appContext)
    }
    val imagePoolResourcePort: ImagePoolResourcePort by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ImagePoolMediaStore(appContext)
    }
    val contactMessageLedgerRepository: ContactMessageLedgerRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ContactMessageLedgerDataStore(appContext)
    }
    val aiModelCloudConsent: AiModelCloudConsentSettings by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        SharedPreferencesAiModelCloudConsent(appContext)
    }
    val aiModelConfigurationRepository: AiModelConfigurationRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        EncryptedAiModelConfigurationRepository(appContext)
    }
    val aiReplyPersonalizationRepository: AiReplyPersonalizationRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AiReplyPersonalizationStore(appContext)
    }
    /** Application-owned immutable policy registry, shared with the service-scoped draft flow. */
    val aiReplyPolicyRegistry: PolicyRegistry = AiReplyPolicyRegistry
    val ocrReviewRepository: OcrReviewRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OcrReviewStore(appContext)
    }
    val conversationRepository: ConversationRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LocalConversationRepository(File(appContext.filesDir, "conversation_store"))
    }

    val replyTaskRepository: ReplyTaskRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LocalReplyTaskRepository(File(appContext.filesDir, "reply_task_store.tsv"))
    }
    val replySegmentTaskRepository: ReplySegmentTaskRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LocalReplySegmentTaskRepository(File(appContext.filesDir, "reply_segment_task_store.tsv"))
    }
    val conversationContextManager: ConversationContextManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ConversationContextManager(conversationRepository)
    }
    val sayHiTraversalCheckpointRepository: MomoSayHiTraversalCheckpointRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MomoSayHiTraversalCheckpointDataStore(appContext)
    }
    val receivedGreetingsSendReturnRepository: ReceivedGreetingsSendReturnRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ReceivedGreetingsSendReturnDataStore(appContext)
    }
    val privateMessagesCheckpointRepository: PrivateMessagesTraversalCheckpointRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        PrivateMessagesTraversalCheckpointDataStore(appContext)
    }
    val accountBrowseCheckpointRepository: AccountBrowseCheckpointRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AccountBrowseCheckpointDataStore(appContext)
    }
    val recoveryScheduleRepository: RecoveryScheduleRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RecoveryScheduleDataStore(appContext)
    }
    // AI list and greetings checkpoint plans must never overwrite Browse or each other.
    val privateMessagesRecoveryScheduleRepository: RecoveryScheduleRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RecoveryScheduleDataStore(appContext, "recovery_schedule_ai_private_messages")
    }
    val receivedGreetingsRecoveryScheduleRepository: RecoveryScheduleRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RecoveryScheduleDataStore(appContext, "recovery_schedule_ai_received_greetings")
    }
    val sampleArchivePort: SessionSampleArchivePort by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MomoChatSampleArchiveDataStore()
    }
    /** Process-scoped alongside the UI leases; a recreated Service must not restart generation at zero. */
    val runGenerationClock by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RunGenerationClock()
    }
    /** Shared across the mutually exclusive business modes and AI Reply sub-tasks. */
    val uiOperationOwnershipCoordinator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        UiOperationOwnershipCoordinator()
    }
    val taskCoordinator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        TaskCoordinator(uiOperationOwnershipCoordinator)
    }
    /** P6: one process recovery admission manager, shared by both automation modes. */
    val recoveryTransactionManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        UnifiedRecoveryTransactionManager(
            currentRunGeneration = runGenerationClock::current,
            onLog = monitorRepository::addLog,
            onDiagnosticLog = diagnostics::recordInput
        )
    }
    val monitorSnapshotRepository: MonitorSnapshotRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MonitorStoreSnapshotRepository(appContext)
    }

    init {
        // The overlay is a process-owned Android adapter. Its repository is supplied once by the
        // composition root; it must never instantiate a Data implementation as a fallback.
        MonitorOverlay.installRepository(monitorRepository)
    }

    fun createActivityDependencies(activity: Activity): ActivityDependencies = ActivityDependencies(
        monitorRepository = monitorRepository,
        taskLaunchParametersRepository = taskLaunchParametersRepository,
        imagePoolResourcePort = imagePoolResourcePort,
        aiModelCloudConsent = aiModelCloudConsent,
        aiModelConfigurationRepository = aiModelConfigurationRepository,
        aiReplyPersonalizationRepository = aiReplyPersonalizationRepository,
        gestureCalibration = AndroidGestureCalibrationPresentationAdapter(activity, gestureSettingsRepository),
        runSessionCommands = RunSessionCommandUseCase(
            state = monitorRepository,
            onDiagnostic = monitorRepository::addLog
        ),
        ocrReviewRepository = ocrReviewRepository,
        diagnostics = diagnostics,
        sampleArchivePort = sampleArchivePort
    )

    internal fun createAccessibilityServiceDependencies(
        service: FreedomAccessibilityService,
        mainHandler: Handler,
        addLog: (String) -> Unit,
        addDiagnosticLog: (RunDiagnosticInput) -> Unit,
        dp: (Int) -> Int,
        refreshViews: () -> Unit
    ): AccessibilityServiceDependencies = AccessibilityServiceDependencies(
        root = this,
        service = service,
        mainHandler = mainHandler,
        addLog = addLog,
        addDiagnosticLog = addDiagnosticLog,
        dp = dp,
        refreshViews = refreshViews
    )
}

/** Dependencies bound to one Activity instance; none of the members are Data implementations. */
class ActivityDependencies internal constructor(
    val monitorRepository: MonitorControlRepository,
    val taskLaunchParametersRepository: TaskLaunchParametersRepository,
    val imagePoolResourcePort: ImagePoolResourcePort,
    val aiModelCloudConsent: AiModelCloudConsentSettings,
    val aiModelConfigurationRepository: AiModelConfigurationRepository,
    val aiReplyPersonalizationRepository: AiReplyPersonalizationRepository,
    val gestureCalibration: GestureCalibrationPresentationPort,
    val runSessionCommands: RunSessionCommandUseCase,
    val ocrReviewRepository: OcrReviewRepository,
    val diagnostics: RunDiagnosticsPort,
    val sampleArchivePort: SessionSampleArchivePort
)

/** Platform-specific graph created by AppCompositionRoot for one AccessibilityService lifetime. */
internal class AccessibilityServiceDependencies internal constructor(
    root: AppCompositionRoot,
    private val service: FreedomAccessibilityService,
    private val mainHandler: Handler,
    private val addLog: (String) -> Unit,
    private val addDiagnosticLog: (RunDiagnosticInput) -> Unit,
    private val dp: (Int) -> Int,
    private val refreshViews: () -> Unit
) {
    val monitorRepository: MonitorControlRepository = root.monitorRepository
    val gestureSettingsRepository: GestureSettingsRepository = root.gestureSettingsRepository
    val windowContextTracker = AndroidWindowContextTracker()
    val diagnostics: RunDiagnosticsPort = root.diagnostics

    /** Same legacy diagnostic entry, with immutable source provenance; display only after submission. */
    private fun recordCycleLog(origin: BusinessCycleOrigin?, message: String) {
        val timestamp = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.getDefault())
            .format(java.util.Date())
        val display = "$timestamp  $message"
        if (origin?.runId != null && !diagnostics.recordLogForCycle(origin, display)) return
        // Unassociated display never re-enters the current run.
        monitorRepository.addDisplayLog(display)
        refreshViews()
    }
    /** The existing typed ingress, scoped to the original producer run. No origin means display-only. */
    private fun recordCycleDiagnostic(input: RunDiagnosticInput) {
        val timestamp = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.getDefault()).format(java.util.Date())
        val display = "$timestamp  ${input.message}"
        val originRunId = input.cycleOrigin?.runId
        if (originRunId != null && !diagnostics.recordInputForRun(originRunId, input)) return
        monitorRepository.addDisplayLog(display)
        refreshViews()
    }
    val appLabelResolver by lazy(LazyThreadSafetyMode.NONE) { AndroidAppLabelResolver(service) }
    val inputOriginClassifier by lazy(LazyThreadSafetyMode.NONE) {
        InputOriginClassifier(onDiagnostic = addDiagnosticLog)
    }
    val touchInteractionMonitor by lazy(LazyThreadSafetyMode.NONE) {
        TouchInteractionMonitor(onDiagnostic = addDiagnosticLog)
    }
    val monitorLogPresenter by lazy(LazyThreadSafetyMode.NONE) {
        AndroidMonitorLogPresenter(
            persistLog = monitorRepository::addLog,
            refreshPresentation = {
                service.sendBroadcast(Intent(MonitorActions.ACTION_PRESENTATION_REFRESH).setPackage(service.packageName))
                MonitorOverlay.update(service)
            }
        )
    }
    val targetAppReadinessController by lazy(LazyThreadSafetyMode.NONE) {
        TargetAppReadinessController(onTransition = addDiagnosticLog)
    }
    val taskScheduler: HandlerTaskScheduler by lazy(LazyThreadSafetyMode.NONE) {
        HandlerTaskScheduler(mainHandler)
    }
    /** One service-scoped page-observation coordinator shared by AI Reply and AccountBrowse. */
    val pageObservationCoordinator: PageObservationCoordinator by lazy(LazyThreadSafetyMode.NONE) {
        PageObservationCoordinator(taskScheduler).apply {
            registerEntryPageRoutes(monitorRepository::targetPackage)
        }
    }
    /**
     * Service-scoped read-only entry observation also works before a business runtime exists.
     * Existing runtime channels retain their detail/checkpoint observation responsibility.
     */
    private val entryPageRetryDelegate: Lazy<EntryPageObservationRetry> = lazy(LazyThreadSafetyMode.NONE) {
        EntryPageObservationRetry(
            scheduleReadOnlyObservation = pageObservationCoordinator::scheduleReadOnlyObservation,
            currentRunGeneration = { runSessionCoordinator.currentRunGeneration() },
            isObservationAllowed = { runSessionCoordinator.isPageObservationAllowed() },
            onRetry = { entryPageObservation.requestSnapshot() }
        )
    }
    private val entryPageRetry: EntryPageObservationRetry by entryPageRetryDelegate
    private val entryPageObservationDelegate: Lazy<com.freedom.core.runtime.PageObservationSubscription> = lazy(LazyThreadSafetyMode.NONE) {
        pageObservationCoordinator.registerChannel(
            channelId = "UNIFIED_ENTRY_PAGE",
            quietPeriodMs = FreedomAccessibilityService.AI_CHAT_INSPECT_DEBOUNCE_MS,
            maxWaitMs = 1_200L,
            isEnabled = { runSessionCoordinator.isPageObservationAllowed() },
            onObservationRequested = entryObservation@{
                if (runSessionCoordinator.isPageObservationAllowed()) {
                    // A failed safety teardown still forbids writes. Once it succeeds,
                    // read the destination now; do not wait through another retry interval.
                    if (runSessionCoordinator.currentPageRuntimeSession()?.lifecycle ==
                        com.freedom.core.runtime.PageRuntimeLifecycle.STOPPING &&
                        !runSessionCoordinator.retryPendingPageCleanup()
                    ) {
                        entryPageRetry.update(true)
                        return@entryObservation
                    }
                    val generation = runSessionCoordinator.currentRunGeneration()
                    val currentTaskId = runSessionCoordinator.currentPageRuntimeSession()?.taskId
                    val nearbyObservationWindow = if (currentTaskId == "NEARBY_BROWSE")
                        accessibilityGateway.currentGestureWindow() else null
                    // Capture the original exact owner/window before the nested-page read.
                    // A later route recovery or lease replacement is a different notification.
                    val privateChildRoute = runSessionCoordinator.currentWriteRoute()?.takeIf {
                        it.taskId == "AI_REPLY_PRIVATE_MESSAGES" && aiReplyObservationRuntime.isPrivateFollowUpActive()
                    }
                    val privateChildLease = privateChildRoute?.let { root.taskCoordinator.currentLease() }
                    val privateChildWindow = privateChildRoute?.let { accessibilityGateway.currentGestureWindow() }
                    var ownedNestedPage = false
                    var greetingNavigationAwaitingHandoff = false
                    val recognized = runCatching {
                        val observed = momoSocialAdapter.inspectUnifiedEntryPage(currentTaskId)
                        val targetTask = if (observed == null) null else {
                            val (fingerprint, nestedProof) = observed
                            ownedNestedPage = nestedProof
                            when (pageObservationCoordinator.matchFingerprint(fingerprint)) {
                                "ENTRY:AI_REPLY_PRIVATE_MESSAGES" -> "AI_REPLY_PRIVATE_MESSAGES"
                                "ENTRY:AI_REPLY_RECEIVED_GREETINGS" -> "AI_REPLY_RECEIVED_GREETINGS"
                                "ENTRY:ACCOUNT_BROWSE" -> "ACCOUNT_BROWSE"
                                "ENTRY:NEARBY_BROWSE" -> "NEARBY_BROWSE"
                                else -> null
                            }
                        }
                        if (targetTask == null || generation != runSessionCoordinator.currentRunGeneration() ||
                            !runSessionCoordinator.isPageObservationAllowed()
                        ) false else {
                            if (aiReplyObservationRuntime.isPrivateFollowUpActive()) {
                                aiReplyObservationRuntime.onPrivateFollowUpTopLevelObserved()
                            }
                            val mode = when (targetTask) {
                                "ACCOUNT_BROWSE" -> RunMode.ACCOUNT_BROWSE
                                "NEARBY_BROWSE" -> RunMode.NEARBY_BROWSE
                                "AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS" -> RunMode.AI_REPLY
                                else -> return@runCatching false
                            }
                            val verifiedGreetingNavigation =
                                targetTask == "AI_REPLY_PRIVATE_MESSAGES" &&
                                currentTaskId == "AI_REPLY_RECEIVED_GREETINGS" &&
                                aiReplyObservationRuntime.isVerifiedGreetingsNavigationPending()
                            if (verifiedGreetingNavigation) {
                                runSessionCoordinator.reconcileUnclassifiedPage(generation, true)
                            } else {
                                runSessionCoordinator.routeIndependentPageTask(mode, targetTask, generation)
                            }
                            greetingNavigationAwaitingHandoff =
                                targetTask == "AI_REPLY_PRIVATE_MESSAGES" &&
                                runSessionCoordinator.currentPageRuntimeSession()?.taskId == "AI_REPLY_RECEIVED_GREETINGS"
                            true
                        }
                    }.onFailure {
                        addLog("统一入口观察[READ_RETRY]：type=${it.javaClass.simpleName}；保留运行授权")
                    }.getOrDefault(false)
                    val session = runSessionCoordinator.currentPageRuntimeSession()
                    val stillUnclassified = if (!recognized && session != null &&
                        generation == runSessionCoordinator.currentRunGeneration()) {
                        runSessionCoordinator.reconcileUnclassifiedPage(
                            generation, ownedNestedPage && session.taskId == currentTaskId
                        )
                    } else false
                    // Reuse the route owner's observation result; never decide its lifecycle here.
                    if (session != null && generation == runSessionCoordinator.currentRunGeneration() &&
                        runSessionCoordinator.isPageObservationAllowed()) {
                        val reason = if (stillUnclassified && !ownedNestedPage &&
                            session == runSessionCoordinator.currentPageRuntimeSession())
                            "PAGE_ROUTE_UNCLASSIFIED" else null
                        if (session.taskId == "NEARBY_BROWSE") {
                            val exact = nearbyObservationWindow?.takeIf {
                                accessibilityGateway.isWindowCurrent(it)
                            }
                            val routeStatus = runSessionCoordinator.pageRouteDiagnosticStatus(session.taskId, generation)
                            if (routeStatus != null) {
                                val (revision, unknown) = routeStatus
                                if (unknown && !recognized && !ownedNestedPage ||
                                    !unknown && (recognized || ownedNestedPage)) {
                                    nearbyBrowseRuntimeAdapter.recordRouteObservation(generation,
                                        revision, unknown, exact)
                                }
                                // Nearby takes only an actual admitted trigger, never an
                                // unlinked snapshot just because the route is unknown.
                                val runId = diagnostics.activeRunId()
                                val sequence = if (runId != null && exact != null)
                                    diagnostics.matchingPageAnomalySequence(runId, session.taskId, exact) else null
                                if (sequence != null) momoSocialAdapter.captureAnomalyPage(session.taskId,
                                    generation, "INCIDENT_TRIGGER", expectedTriggerSequence = sequence)
                            }
                        } else momoSocialAdapter.captureAnomalyPage(session.taskId, generation, reason)
                    }
                    // Explicitly wake the existing business observer after route reconciliation.
                    // This also covers a quiet chat with no further accessibility events.
                    if (aiReplyObservationRuntime.isPrivateFollowUpActive() &&
                        generation == runSessionCoordinator.currentRunGeneration() &&
                        session?.taskId == "AI_REPLY_PRIVATE_MESSAGES" &&
                        runSessionCoordinator.isPageObservationAllowed()) {
                        // Unknown is also an observation signal, never a write grant.
                        // The target application's READY can recover inside an unchanged
                        // task route. Do not discard the live readiness result or pretend
                        // that the task route went through UNCLASSIFIED.
                        val readiness = if (ownedNestedPage) accessibilityGateway.inspectRecoveryReadiness() else null
                        val targetAppReadyForPrivateFollowUp = privateChildRoute != null &&
                            privateChildLease != null && privateChildWindow != null && readiness != null &&
                            runSessionCoordinator.isCurrentPrivateChildReadiness(
                                expectedRouteRevision = privateChildRoute.routeRevision,
                                expectedLease = privateChildLease,
                                window = privateChildWindow,
                                readiness = readiness,
                                currentWindow = accessibilityGateway.currentGestureWindow()
                            )
                        aiReplyObservationRuntime.requestPageRouteObservation(
                            targetAppReadyForPrivateFollowUp = targetAppReadyForPrivateFollowUp
                        )
                    }
                    // Keep the independent observation alive even in READY. Unknown,
                    // startup, cleanup and a protected greeting handoff use the existing
                    // retry backoff; a healthy route uses its low-frequency interval.
                    val shouldRetry = !recognized || session == null || greetingNavigationAwaitingHandoff ||
                        session.lifecycle == com.freedom.core.runtime.PageRuntimeLifecycle.STOPPING ||
                        !runSessionCoordinator.isRuntimeReady(session.mode)
                    entryPageRetry.update(shouldRetry, keepObserving = true)
                }
            }
        )
    }
    private val entryPageObservation: com.freedom.core.runtime.PageObservationSubscription by entryPageObservationDelegate

    /** A filtered window callback may wake the independent reader, never a business task. */
    fun requestIndependentPageObservation() {
        if (runSessionCoordinator.isPageObservationAllowed()) entryPageObservation.requestSnapshot()
    }

    /** Service-scoped Activity recovery; no gesture or page-action capability is injected. */
    val activityEvidenceReader by lazy(LazyThreadSafetyMode.NONE) {
        com.freedom.adapters.accessibility.android.AndroidUsageActivityEvidenceReader(
            service = service,
            targetPackage = monitorRepository::targetPackage,
            currentWindowGeneration = { accessibilityGateway.currentWindowGeneration() },
            platformRecoveryCandidate = windowContextTracker::platformRecoveryCandidate
        )
    }
    val activityRecoveryCoordinator by lazy(LazyThreadSafetyMode.NONE) {
        com.freedom.adapters.accessibility.android.AndroidForegroundActivityRecoveryCoordinator(
            scheduler = taskScheduler,
            isRunRequested = {
                monitorRepository.isRunRequested()
            },
            currentActivityClass = { accessibilityGateway.currentTargetActivityClass() },
            readEvidence = activityEvidenceReader::probe,
            acceptEvidence = { evidence ->
                val live = accessibilityGateway.currentGestureWindow()
                live != null && live.packageName == monitorRepository.targetPackage() &&
                    live.windowId == evidence.windowId && live.generation == evidence.windowGeneration &&
                    if (evidence.platformEventGeneration != null) {
                        windowContextTracker.restorePlatformActivity(evidence)
                    } else {
                        windowContextTracker.restoreActivityClass(
                            evidence.activityClass, evidence.windowId, evidence.windowGeneration
                        )
                    }
            },
            onLog = addLog
        )
    }
    val uiWriteAuthorization: UiWriteAuthorization by lazy(LazyThreadSafetyMode.NONE) {
        UiWriteAuthorization(
            taskCoordinator = root.taskCoordinator,
            currentRunGeneration = root.runGenerationClock::current,
            activeRunMode = { runSessionCoordinator.currentWriteRoute()?.mode },
            currentPageRuntime = {
                runSessionCoordinator.currentWriteRoute()?.takeUnless { route ->
                    // READY plus a reserved lease is not authority while the
                    // owning business is recovering. Observation remains independent.
                    (route.taskId == "ACCOUNT_BROWSE" &&
                        accountBrowseWorkflow.isRecoveryWriteBlocked()) ||
                        (route.taskId == "AI_REPLY_RECEIVED_GREETINGS" &&
                        aiReplyObservationRuntime.isReceivedGreetingsRecoveryPending()) ||
                        (route.taskId == "AI_REPLY_PRIVATE_MESSAGES" &&
                            (aiReplyObservationRuntime.isObservedPrivateRecoveryPending() ||
                                aiReplyObservationRuntime.isPrivateFollowUpWriteBlocked()))
                }
            }
        )
    }
    val accessibilityGateway: AndroidAccessibilityGateway by lazy(LazyThreadSafetyMode.NONE) {
        AndroidAccessibilityGateway(
            service = service,
            targetPackage = { monitorRepository.targetPackage() },
            windowActivityClass = windowContextTracker::activityForWindow,
            activeRunMode = {
                if (monitorRepository.isRunRequested()) runSessionCoordinator.activeMode() else null
            },
            inspectPageReadiness = { root, activity, mode ->
                momoSocialAdapter.inspectGesturePageReadiness(root, activity, mode)
            },
            inspectBoundPageReadiness = { root, activity, mode, commandId ->
                momoSocialAdapter.inspectGesturePageReadiness(root, activity, mode, commandId)
            },
            inspectObservedChildPageReadiness = { root, activity, mode ->
                momoSocialAdapter.inspectObservedPrivateFollowUpReadiness(root, activity, mode)
                    ?: momoSocialAdapter.inspectObservedBrowseCommentReadiness(root, activity, mode)
            },
            targetAppReadinessController = targetAppReadinessController,
            inputOriginClassifier = inputOriginClassifier,
            uiWriteAuthorization = uiWriteAuthorization,
            onReadinessDiagnostic = addLog,
            onActivityBindingMissing = {
                activityRecoveryCoordinator.ensureStarted()
            },
            onBoundDispatchReadinessRejected = { commandId, readiness ->
                momoSocialAdapter.onBoundTextSendReadinessRejected(commandId, readiness)
            },
            inspectBoundSafetyClose = { commandId -> accountBrowseWorkflow.inspectBoundSafetyClose(commandId) }
        )
    }

    @Volatile private var incidentCaptureReleased = false
    private val incidentScreenshotSubscription =
        RunDiagnosticsManager.get(root.appContext).registerIncidentScreenshotCapture(
            contextAtTrigger = { input ->
                // Reuse the existing gateway's lightweight current-window identity
                // at the actual incident ingress. No fingerprint inference or UI grant.
                val generation = root.runGenerationClock.current()
                val lease = root.taskCoordinator.currentLease()
                if (incidentCaptureReleased || input.requestGeneration != generation ||
                    lease == null || lease.taskId != input.taskId || lease.runGeneration != generation
                ) null else accessibilityGateway.currentGestureWindow()?.takeIf { window ->
                    window.packageName == monitorRepository.targetPackage() && window.windowId >= 0 &&
                        root.runGenerationClock.current() == generation &&
                        root.taskCoordinator.currentLease() == lease
                }
            }
        ) capture@{ event: RunDiagnosticEvent ->
            val diagnostics = RunDiagnosticsManager.get(root.appContext)
            var nodeAdmissionEvaluated = false
            fun unavailable(reason: String): Nothing {
                // Before node admission, explain why the shared context was absent.
                // A later screenshot-only failure must not overwrite a node result.
                if (!nodeAdmissionEvaluated) diagnostics.recordPageAnomalyUnavailable(
                    event.runId, event.taskId, null, event.sequence, "NODE_CAPTURE_CONTEXT:$reason")
                throw com.freedom.data.RunIncidentEvidenceStore.ScreenshotUnavailable(reason)
            }

            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
                unavailable("CAPTURE_ON_MAIN_THREAD")
            if (incidentCaptureReleased) unavailable("SERVICE_CAPTURE_RELEASED")
            if (diagnostics.activeRunId() != event.runId) unavailable("RUN_NOT_CURRENT")
            if (SystemClock.elapsedRealtime() - event.elapsedRealtimeMs !in 0L..5_000L)
                unavailable("TRIGGER_CAPTURE_REQUEST_EXPIRED")
            val targetPackage = monitorRepository.targetPackage()
            val currentWindow = runCatching { accessibilityGateway.currentGestureWindow() }.getOrNull()
                ?: unavailable("NO_ACTIVE_WINDOW")
            if (currentWindow.packageName != targetPackage || currentWindow.windowId < 0)
                unavailable("TARGET_WINDOW_NOT_CONFIRMED")
            val expectedPackage = currentWindow.packageName
            val expectedActivity = currentWindow.activityClass
            val windowOnlyRecovery =
                com.freedom.core.logging.RunIncidentEvidencePolicy.hasWindowOnlyTriggerEvidence(event)
            if (expectedPackage.isBlank() || (expectedActivity.isBlank() && !windowOnlyRecovery))
                unavailable("ACTIVITY_NOT_CONFIRMED")
            val runGeneration = root.runGenerationClock.current()
            if (event.packageName?.takeIf { it.isNotBlank() && it != "UNKNOWN" }?.let { it != expectedPackage } == true ||
                event.activityClass?.takeIf { it.isNotBlank() && it != "UNKNOWN" }?.let { it != expectedActivity } == true ||
                event.windowId?.takeIf { it >= 0 }?.let { it != currentWindow.windowId } == true ||
                event.pageGeneration?.let { it != currentWindow.generation } == true ||
                event.windowGeneration?.let { it != currentWindow.generation } == true
            ) unavailable("TRIGGER_WINDOW_CHANGED")
            val recoveryOpening = com.freedom.core.logging.RunIncidentEvidencePolicy.isRecoveryOpening(event)
            val ocrSource = com.freedom.core.logging.RunIncidentEvidencePolicy.transactionKey(event)?.family == "OCR"
            val messageReadFault = com.freedom.core.logging.RunIncidentEvidencePolicy.isMessageReadBlocked(event)
            val textSendFault = com.freedom.core.logging.RunIncidentEvidencePolicy.isTextSendDispatchBlocked(event)
            if (textSendFault &&
                !com.freedom.core.logging.RunIncidentEvidencePolicy.hasTextSendTriggerWindowEvidence(event))
                unavailable("TRIGGER_WINDOW_NOT_CURRENT")
            val browseAdmissionFault = com.freedom.core.logging.RunIncidentEvidencePolicy.isBrowseAdmissionTrigger(event)
            if (browseAdmissionFault && !com.freedom.core.logging.RunIncidentEvidencePolicy.hasOwnedBrowseAdmissionEvidence(event))
                unavailable("TRIGGER_WINDOW_NOT_CURRENT")
            val ownedIngressFault =
                com.freedom.core.logging.RunIncidentEvidencePolicy.hasOwnedPageFaultIngressEvidence(event)
            val recoveryTarget =
                com.freedom.core.logging.RunIncidentEvidencePolicy.isExactRecoveryCaptureTarget(event)
            val ownedPageFault = messageReadFault || textSendFault || browseAdmissionFault || ownedIngressFault || recoveryTarget
            val readFaultLease = if (ownedPageFault) root.taskCoordinator.currentLease() else null
            if ((recoveryOpening || ocrSource || ownedPageFault) && event.requestGeneration != runGeneration)
                unavailable("TRIGGER_RUN_GENERATION_CHANGED")
            if (ownedPageFault && (readFaultLease == null || readFaultLease.taskId != event.taskId ||
                    readFaultLease.runGeneration != runGeneration))
                unavailable("TRIGGER_TASK_LEASE_CHANGED")

            // Try the existing text-free anomaly capture while the fault window still
            // matches, rather than waiting for an unrelated later page event. The same
            // admission throttle and exact trigger sequence prevent duplicate reads.
            if (com.freedom.core.logging.RunIncidentEvidencePolicy.hasPhysicalTriggerWindow(event) &&
                diagnostics.matchingPageAnomalySequence(event.runId, event.taskId, currentWindow,
                    event.sequence) == event.sequence
            ) runCatching {
                momoSocialAdapter.captureAnomalyPage(event.taskId, runGeneration,
                    "INCIDENT_TRIGGER", expectedTriggerSequence = event.sequence)
            }
            nodeAdmissionEvaluated = true
            // The bounded node read does not extend the original screenshot admission.
            if (SystemClock.elapsedRealtime() - event.elapsedRealtimeMs !in 0L..5_000L)
                unavailable("TRIGGER_CAPTURE_REQUEST_EXPIRED")
            if (diagnostics.activeRunId() != event.runId ||
                root.runGenerationClock.current() != runGeneration ||
                accessibilityGateway.currentGestureWindow() != currentWindow)
                unavailable("TRIGGER_WINDOW_CHANGED")

            val latch = CountDownLatch(1)
            val frameLock = Any()
            var acceptedFrame: com.freedom.adapters.accessibility.android.AndroidScreenshotFrame? = null
            var abandoned = false
            var delivered = false
            var callbackFailure: String? = null
            fun contextStillCurrent(): Boolean =
                !incidentCaptureReleased && diagnostics.activeRunId() == event.runId &&
                    root.runGenerationClock.current() == runGeneration &&
                    (!ownedPageFault || root.taskCoordinator.currentLease() == readFaultLease) &&
                    accessibilityGateway.currentGestureWindow() == currentWindow
            fun releaseFrame(frame: com.freedom.adapters.accessibility.android.AndroidScreenshotFrame?) {
                runCatching { frame?.bitmap?.recycle() }
                runCatching { frame?.close() }
            }
            try {
                accessibilityGateway.captureActiveDisplay(expectedPackage, expectedActivity) { frame ->
                    // Freeze association at platform callback, not after PNG compression.
                    val failure = if (frame == null) "PLATFORM_CAPTURE_UNAVAILABLE"
                        else if (!frame.monitorOverlayHidden) "OVERLAY_NOT_HIDDEN"
                        else if (!runCatching { contextStillCurrent() }.getOrDefault(false))
                            "CAPTURE_CONTEXT_CHANGED"
                        else if (SystemClock.elapsedRealtime() - event.elapsedRealtimeMs !in 0L..5_000L)
                            "TRIGGER_CAPTURE_CALLBACK_EXPIRED"
                        else null
                    val accepted = synchronized(frameLock) {
                        if (abandoned || delivered) false else {
                            delivered = true
                            callbackFailure = failure
                            if (failure == null) acceptedFrame = frame
                            failure == null
                        }
                    }
                    if (!accepted) releaseFrame(frame)
                    latch.countDown()
                }
                // This bounded wait is on the dedicated screenshot worker, never
                // the diagnostic writer or main thread. The callback transfers ownership.
                if (!latch.await(25_000L, TimeUnit.MILLISECONDS)) unavailable("CAPTURE_TIMEOUT")
                val frame = synchronized(frameLock) {
                    callbackFailure?.let { unavailable(it) }
                    acceptedFrame
                } ?: unavailable("PLATFORM_CAPTURE_UNAVAILABLE")
                if (frame.bitmap.allocationByteCount > 128 * 1024 * 1024)
                    unavailable("SCREENSHOT_BITMAP_BUDGET")
                val encoded = ByteArrayOutputStream()
                val bounded = object : java.io.OutputStream() {
                    override fun write(value: Int) {
                        if (encoded.size() >= com.freedom.data.RunIncidentEvidenceStore.MAX_SCREENSHOT_BYTES)
                            unavailable("SCREENSHOT_BYTE_BUDGET")
                        encoded.write(value)
                    }
                    override fun write(bytes: ByteArray, offset: Int, length: Int) {
                        if (length < 0 || length > com.freedom.data.RunIncidentEvidenceStore.MAX_SCREENSHOT_BYTES - encoded.size())
                            unavailable("SCREENSHOT_BYTE_BUDGET")
                        encoded.write(bytes, offset, length)
                    }
                }
                if (!frame.bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, bounded))
                    unavailable("PNG_ENCODING_FAILED")
                // The writer rejects results after seal; later page changes do not invalidate an accepted frame.
                encoded.toByteArray().takeIf { it.isNotEmpty() } ?: unavailable("CAPTURE_CALLBACK_EMPTY")
            } catch (failure: InterruptedException) {
                Thread.currentThread().interrupt()
                unavailable("CAPTURE_INTERRUPTED")
            } finally {
                val frame = synchronized(frameLock) {
                    abandoned = true
                    acceptedFrame.also { acceptedFrame = null }
                }
                releaseFrame(frame)
            }
        }

    fun releaseIncidentScreenshotCapture() {
        incidentCaptureReleased = true
        incidentScreenshotSubscription.close()
    }
    val gestureVisualizerDelegate = lazy(LazyThreadSafetyMode.NONE) { AndroidGestureVisualizer(service) }
    val gestureVisualizer by gestureVisualizerDelegate
    val gestureRuntimeDelegate = lazy(LazyThreadSafetyMode.NONE) {
        GestureRuntimeFactory.create(
            dispatcher = accessibilityGateway,
            visualizer = gestureVisualizer,
            displayMetrics = accessibilityGateway::displayMetrics,
            onDiagnostic = addLog,
            scheduler = taskScheduler,
            currentPageGeneration = accessibilityGateway::currentWindowGeneration,
            taskCoordinator = root.taskCoordinator,
            currentRunGeneration = runSessionCoordinator::currentRunGeneration,
            isTargetWindowCurrent = accessibilityGateway::isGestureWindowCurrent,
            currentGestureWindow = accessibilityGateway::currentGestureWindow,
            isGestureWindowCurrent = accessibilityGateway::isGestureWindowCurrent,
            currentCoordinateContext = { accessibilityGateway.displayMetrics().toGestureCoordinateContext() },
            policySettingsProvider = MomoGesturePolicySettingsProvider(
                context = service,
                repository = root.gestureSettingsRepository
            ),
            uptimeClockMillis = { SystemClock.uptimeMillis() },
            captureCycleOrigin = diagnostics::captureBusinessCycleOrigin,
            onCycleDiagnostic = ::recordCycleLog
        )
    }
    val gestureRuntime: GestureRuntimeHandle get() = gestureRuntimeDelegate.value
    val gesturePolicy: PublicGestureApi get() = gestureRuntime
    val overlayPort by lazy(LazyThreadSafetyMode.NONE) { AndroidOverlayPort(service) }
    val globalNodeLayoutVisualizationUseCase by lazy(LazyThreadSafetyMode.NONE) {
        GlobalNodeLayoutVisualizationUseCase(
            gateway = accessibilityGateway,
            targetPackage = monitorRepository::targetPackage,
            overlay = overlayPort,
            onLog = addLog
        )
    }
    val momoSocialAdapterDelegate: Lazy<MomoSocialAdapter> = lazy(LazyThreadSafetyMode.NONE) {
        MomoSocialAdapter(
            scheduleReadOnlyObservation = pageObservationCoordinator::scheduleReadOnlyObservation,
            context = service,
            rootAccess = accessibilityGateway,
            accessibilityGateway = accessibilityGateway,
            targetPackage = MomoAppDescriptor.PACKAGE_NAME,
            activityClass = accessibilityGateway::currentTargetActivityClass,
            dp = dp,
            onLog = addLog,
            gestureSettingsRepository = root.gestureSettingsRepository,
            screenshotCapture = accessibilityGateway,
            gesturePolicy = gesturePolicy,
            latestDialogWindowObservation = windowContextTracker::currentDialogWindowObservation,
            conversationRepository = root.conversationRepository,
            diagnostics = diagnostics,
            ocrReviewRepository = root.ocrReviewRepository,
            sampleArchivePort = root.sampleArchivePort,
            conversationFilterSettings = {
                root.taskLaunchParametersRepository.read().conversationFilterSettings()
            },
            isAiReplyUiOperationOwned = {
                uiWriteAuthorization.permits(UiWriteScope.AI_COMPOSER) ||
                    uiWriteAuthorization.permits(UiWriteScope.VERIFIED_GREETING_COMPOSER)
            },
            isBoundAiReplyUiOperationOwned = { lease ->
                uiWriteAuthorization.permitsBound(UiWriteScope.AI_COMPOSER, lease) ||
                    uiWriteAuthorization.permitsBound(UiWriteScope.VERIFIED_GREETING_COMPOSER, lease)
            },
            captureOcrTaskLease = { root.taskCoordinator.currentLease() },
            isBrowseLocationRecoveryWindow = { windowId -> accountBrowseWorkflow.isLocationRecoveryWindow(windowId) },
            browsePageOwner = { page, commandId ->
                val lease = root.taskCoordinator.currentLease()
                lease?.taskId == "ACCOUNT_BROWSE" && lease.runGeneration == root.runGenerationClock.current() &&
                    accountBrowseWorkflow.ownsObservedBrowsePage(page, commandId)
            },
            privateSearchCommandOwner = { commandId, window ->
                val lease = root.taskCoordinator.currentLease()
                lease?.taskId == "AI_REPLY_PRIVATE_MESSAGES" && lease.runGeneration == root.runGenerationClock.current() &&
                    aiReplyObservationRuntime.confirmsPrivateDetailSearchCommand(commandId, window)
            },
            nearbyChildOwner = { nearbyBrowseRuntimeAdapter.ownsChild(it) },
            nearbyRecoveryWindowOwner = { nearbyBrowseRuntimeAdapter.ownsRecoveryWindow(it) },
            nearbyCommandOwner = { snapshot, command -> nearbyBrowseRuntimeAdapter.permitsCommand(snapshot, command) },
            browseCommentScope = { commandId, observation ->
                accountBrowseWorkflow.imageCommentReadinessScope(commandId, observation)
            },
            onCycleLog = ::recordCycleLog,
            isPersonalVisitTouchActive = { touchInteractionMonitor.snapshot().interactionActive },
            greetingReturnMatcher = MomoReceivedGreetingsReturnTargetPolicy::matches,
            expectedGreetingContentFacts = MomoReceivedGreetingsCardDeckFacts::classify,
            taskPlatformHooks = { receivedGreetingsWorkflow }
        )
    }
    val momoSocialAdapter: MomoSocialAdapter by momoSocialAdapterDelegate
    private val receivedGreetingsWorkflow by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        createMomoReceivedGreetingsWorkflow(
            platform = momoSocialAdapter,
            checkpointRepository = root.sayHiTraversalCheckpointRepository,
            sendReturnRepository = root.receivedGreetingsSendReturnRepository,
            inspectReadiness = accessibilityGateway::inspectRecoveryReadiness
        )
    }
    private val aiReplyDraftCoordinatorDelegate: Lazy<AiReplyDraftCoordinator> = lazy(LazyThreadSafetyMode.NONE) {
        val createModelGateway: (com.freedom.features.aireply.ai.AiModelConfiguration, BusinessCycleOrigin?) ->
            EngineBackedAiDecisionGateway = { configuration, origin ->
            // Development evidence is automatic for an active diagnostic run. The sink is
            // bound once, so a response from an old run cannot be written into a new one.
            val contextRunId = origin?.runId
            val contextSink: ((String) -> Unit)? = contextRunId?.let { runId ->
                { rawLine: String ->
                    val line = org.json.JSONObject(rawLine)
                        .put("diagnosticRunId", runId)
                        .put("taskId", origin?.taskId ?: org.json.JSONObject.NULL)
                        .put("runGeneration", origin?.runGeneration ?: org.json.JSONObject.NULL)
                        .put("cycleStartEventId", origin?.startEventId ?: org.json.JSONObject.NULL)
                        .toString()
                    diagnostics.recordAiContextDiagnostic(runId, line)
                }
            }
            val contextLog: (RunDiagnosticInput) -> Unit = { input ->
                val timestamp = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.getDefault())
                    .format(java.util.Date())
                val display = "$timestamp  ${input.message}"
                val recorded = contextRunId != null && diagnostics.recordInputForRun(contextRunId,
                    input.copy(taskId = origin?.taskId, requestGeneration = origin?.runGeneration, cycleOrigin = origin))
                if (recorded) {
                    // Already admitted to the original run; display must not re-enter diagnostics.
                    monitorRepository.addDisplayLog(display)
                    refreshViews()
                }
            }
            val transport = when (configuration.provider) {
                AiModelServiceProvider.DEEPSEEK -> DeepSeekAiModelTransport(configuration).also {
                    it.diagnosticLog = contextLog
                    it.wireDiagnostic = contextSink
                    it.wireDiagnosticLog = contextLog
                }
                AiModelServiceProvider.OPENAI,
                AiModelServiceProvider.CUSTOM_OPENAI_COMPAT -> OpenAiCompatibleAiModelTransport(configuration).also {
                    it.wireDiagnostic = contextSink
                    it.wireDiagnosticLog = contextLog
                }
            }
            val providerName = when (configuration.provider) {
                AiModelServiceProvider.DEEPSEEK -> DeepSeekAiModelTransport.PROVIDER_NAME
                AiModelServiceProvider.OPENAI -> "openai"
                AiModelServiceProvider.CUSTOM_OPENAI_COMPAT -> OpenAiCompatibleAiModelTransport.PROVIDER_NAME
            }
            EngineBackedAiDecisionGateway(
                modelProvider = TransportBackedAiModelProvider(
                    providerName = providerName,
                    modelName = configuration.modelName,
                    transport = transport,
                    cloudConsent = root.aiModelCloudConsent
                ),
                cloudConsent = root.aiModelCloudConsent
            )
        }
        AiReplyDraftCoordinator(
            configurationRepository = root.aiModelConfigurationRepository,
            cloudConsent = root.aiModelCloudConsent,
            personalizationRepository = root.aiReplyPersonalizationRepository,
            inputPort = momoSocialAdapter,
            sendPort = momoSocialAdapter,
            scheduler = taskScheduler,
            isAiReplyActive = { runSessionCoordinator.isRuntimeReady(RunMode.AI_REPLY) },
            onLog = addLog,
            onDiagnosticLog = addDiagnosticLog,
            createGateway = { configuration -> createModelGateway(configuration, null) },
            createGatewayForOrigin = createModelGateway,
            replyTaskRepository = root.replyTaskRepository,
            replySegmentTaskRepository = root.replySegmentTaskRepository,
            policyRegistry = root.aiReplyPolicyRegistry,
            captureTaskLease = { root.taskCoordinator.currentLease() },
            captureCycleOrigin = diagnostics::captureBusinessCycleOrigin,
            onCycleDiagnostic = ::recordCycleDiagnostic,
            onPreSendModelFailure = { failure ->
                // This callback is dispatched asynchronously onto the runtime scheduler.
                // It cannot grant a new task lease or authorize a stale greeting BACK.
                aiReplyObservationRuntime.onPreSendModelFailure(failure)
            },
            onModelNoSendTerminal = { terminal ->
                aiReplyObservationRuntime.onModelNoSendTerminal(terminal)
            },
            onSendConfirmationObservationRequested = {
                aiReplyObservationRuntime.onSendConfirmationObservationRequested()
            },
            capturePreSendOutgoingKeys = { originPolicy, target ->
                when (originPolicy) {
                    com.freedom.features.aireply.shared.reply.ReplyOriginPolicy.BOUND_SOURCE_HASH ->
                        aiReplyObservationRuntime.captureGreetingPreSendOutgoingKeys(target.windowSessionKey)
                    com.freedom.features.aireply.shared.reply.ReplyOriginPolicy.ORIGINAL_VISIT_LINK ->
                        aiReplyObservationRuntime.capturePrivatePreSendOutgoingKeys(target.windowSessionKey)
                }
            }
        )
    }
    val aiReplyDraftCoordinator: AiReplyDraftCoordinator by aiReplyDraftCoordinatorDelegate
    val aiReplyObservationRuntime: AiReplyObservationRuntime by lazy(LazyThreadSafetyMode.NONE) {
        val draftHistoryPreload = ContactHistoryResolver.DraftHistoryPreload(
            loadHistory = { identity, title ->
                ContactHistoryResolver(root.conversationRepository).loadDraftHistory(identity, title)
            },
            addLog = addLog
        )
        AiReplyObservationRuntime(
            scheduler = taskScheduler,
            chatPagePort = momoSocialAdapter,
            receivedGreetingsTaskIntegration = createReceivedGreetingsTaskIntegration(
                pagePort = receivedGreetingsWorkflow,
                checkpointRepository = root.sayHiTraversalCheckpointRepository,
                deferGreetingSendForManualReturn = {
                    aiReplyDraftCoordinator.deferUnconfirmedSendForManualReturn()
                },
                onGreetingDraftConversationObserved = { batch, snapshot, _, visitToken, source ->
                    // Greeting contacts are new conversations: use the verified current-window OCR
                    // only. Never reuse a private-chat preload or query stored contact history.
                    draftHistoryPreload.clear()
                    val greetingPolicy = requireNotNull(root.aiReplyPolicyRegistry.resolve(AiDecisionTaskIds.RECEIVED_GREETINGS)) {
                        "Received greetings policy is not registered"
                    }
                    addLog(
                        "收到招呼草稿上下文[CURRENT_WINDOW_ONLY]：仅使用本次聊天消息=${batch.messages.size}条；" +
                            "未读取历史记录；本次聊天采集仍由收到招呼任务保存"
                    )
                    aiReplyDraftCoordinator.generateVisibleDraft(
                        batch,
                        snapshot,
                        visitToken = visitToken,
                        history = greetingPolicy.contextPolicy().selectHistory(null),
                        taskId = greetingPolicy.taskId,
                        greetingSource = source.toReplySourceEvidence()
                    )
                },
                verifyGreetingPreSendModelFailure = { failure, snapshot ->
                    aiReplyDraftCoordinator.verifyGreetingPreSendFailure(failure, snapshot)
                },
                onGreetingModelFailureDeferred = { failure ->
                    aiReplyDraftCoordinator.releaseDeferredGreetingModelFailure(failure)
                },
                greetingNoReplyCompleted = { visit, window ->
                    aiReplyDraftCoordinator.isGreetingNoReplyCompleted(visit, window)
                },
                onVerifiedGreetingEntryRouteRecheck = {
                    runSessionCoordinator.requestHeldPageObservation("AI_REPLY_RECEIVED_GREETINGS")
                },
                onRecoveredGreetingSendTransaction = { batch, snapshot, source ->
                    aiReplyDraftCoordinator.confirmSendTransaction(
                        batch, snapshot, greetingSource = source.toReplySourceEvidence()
                    )
                }
            ),
            chatMessagePort = momoSocialAdapter,
            chatSessionManagementPort = momoSocialAdapter,
            gesturePolicy = gesturePolicy,
            targetPackage = { monitorRepository.targetPackage() },
            isAiReplyActive = { runSessionCoordinator.isRuntimeObserving(RunMode.AI_REPLY) },
            inspectAndroidRecoveryReadiness = { _ -> accessibilityGateway.inspectRecoveryReadiness() },
            foregroundQuietRemainingMs = {
                val now = SystemClock.uptimeMillis()
                val foreground = accessibilityGateway.observeForegroundWindowForReadiness(now)
                if (foreground.isNotBlank() && foreground == monitorRepository.targetPackage()) {
                    targetAppReadinessController.foregroundQuietRemainingMs(now) ?: 0L
                } else 0L
            },
            onLog = addLog,
            onDiagnosticLog = addDiagnosticLog,
            captureCycleOrigin = diagnostics::captureBusinessCycleOrigin,
            onStartupPageFault = { input ->
                // Use the same run-scoped typed ingress and exact trigger capture as
                // the private follow-up fault path. Never substitute the latest window.
                val runId = diagnostics.activeRunId()
                val taskId = input.taskId
                val generation = input.requestGeneration
                if (runId != null && taskId != null && generation != null &&
                    generation == runSessionCoordinator.currentRunGeneration()
                ) {
                    val sequence = diagnostics.recordPageAnomalyTrigger(runId, input)
                    if (sequence != null) {
                        if ((input.windowId ?: -1) < 0 || (input.pageGeneration ?: -1L) < 0L) {
                            diagnostics.recordPageAnomalyUnavailable(runId, taskId, null, sequence,
                                "NODE_TRIGGER_WINDOW_UNCONFIRMED")
                        } else {
                            val readFault = input.eventType == "AI_MESSAGE_READ_BLOCKED"
                            val lease = root.taskCoordinator.currentLease()
                            if (readFault && (lease == null || lease.taskId != taskId || lease.runGeneration != generation)) {
                                diagnostics.recordPageAnomalyUnavailable(runId, taskId, null, sequence,
                                    "NODE_TRIGGER_TASK_LEASE_CHANGED")
                            } else momoSocialAdapter.captureAnomalyPage(taskId, generation,
                                "${input.eventType}:${input.reason}", expectedTriggerSequence = sequence)
                        }
                    }
                }
            },
            fullInspectionDebounceMs = FreedomAccessibilityService.AI_CHAT_INSPECT_DEBOUNCE_MS,
            regionRefreshDebounceMs = FreedomAccessibilityService.AI_CHAT_REGION_DEBOUNCE_MS,
            draftStartupFailure = { aiReplyDraftCoordinator.startupFailure() },
            resolveConversationIdentity = { identity, title ->
                com.freedom.features.conversation.domain.contact.ContactHistoryResolver(root.conversationRepository)
                    .resolve(identity, title)
            },
            prepareDraftHistory = { identity, snapshot, context ->
                draftHistoryPreload.clear()
                val privatePolicy = requireNotNull(root.aiReplyPolicyRegistry.resolve(AiDecisionTaskIds.PRIVATE_MESSAGES)) {
                    "Private messages policy is not registered"
                }
                val verifiedIdentity = privatePolicy.contextPolicy().verifiedHistoryIdentity(identity)
                if (verifiedIdentity != null) {
                    draftHistoryPreload.prepare(verifiedIdentity, snapshot.chatTitleText, context)
                }
            },
            onDraftConversationObserved = { batch, snapshot, identity, visitToken ->
                val privatePolicy = requireNotNull(root.aiReplyPolicyRegistry.resolve(AiDecisionTaskIds.PRIVATE_MESSAGES)) {
                    "Private messages policy is not registered"
                }
                val verifiedIdentity = privatePolicy.contextPolicy().verifiedHistoryIdentity(identity)
                val history = draftHistoryPreload.consume(
                    verifiedIdentity,
                    snapshot.chatTitleText,
                    com.freedom.features.conversation.domain.contact.ContactHistoryResolver
                        .DraftHistoryPreload.Context(
                            visitToken = visitToken,
                            runGeneration = runSessionCoordinator.currentRunGeneration(),
                            taskId = privatePolicy.taskId,
                            windowSessionKey = batch.windowSessionKey
                        )
                )
                addLog(
                    if (history != null) {
                        "AI 草稿上下文合并顺序：已验证联系人历史=${history.messages.size}条；" +
                            "再合并当前窗口消息=${batch.messages.size}条；source=${history.lookupSource}"
                    } else {
                        "AI 草稿上下文合并顺序：无可用联系人历史；仅使用当前窗口消息=${batch.messages.size}条"
                    }
                )
                aiReplyDraftCoordinator.generateVisibleDraft(
                    batch,
                    snapshot,
                    visitToken = visitToken,
                    history = privatePolicy.contextPolicy().selectHistory(history),
                    taskId = privatePolicy.taskId
                )
            },
            onSendTransaction = { batch, snapshot ->
                aiReplyDraftCoordinator.confirmSendTransaction(batch, snapshot)
            },
            privateNoReplyCompleted = { visit, window ->
                aiReplyDraftCoordinator.isPrivateNoReplyCompleted(visit, window)
            },
            onRecoveredPrivateSendTransaction = { batch, snapshot, openedAt, requestKey ->
                aiReplyDraftCoordinator.confirmSendTransaction(batch, snapshot, openedAt, requestKey)
            },
            observedPrivateJournalAdmitted = { batch, snapshot, openedAt, requestKey ->
                aiReplyDraftCoordinator.observedPrivateJournalAdmitted(batch, snapshot, openedAt, requestKey)
            },
            privateSettledVisitReceiptMatches = { visit, receipt ->
                aiReplyDraftCoordinator.matchesSettledPrivateVisitReceipt(visit, receipt)
            },
            privateReplyRequestKey = { batch, snapshot ->
                aiReplyDraftCoordinator.privateVisibleReplyRequestKey(batch, snapshot)
            },
            restoreObservedPrivatePendingDraft = { batch, snapshot, visitToken, requestKey ->
                aiReplyDraftCoordinator.generateVisibleDraft(
                    batch, snapshot, visitToken = visitToken, recoveredPrivateRequestKey = requestKey
                )
            },
            verifyPrivatePreSendModelFailure = { failure, snapshot ->
                aiReplyDraftCoordinator.rearmVerifiedPrivatePreSendFailure(failure, snapshot)
            },
            onVerifiedConversationObserved = { batch, identity, snapshot ->
                val verifiedIdentity = identity?.takeIf {
                    it.confidence == ContactIdentityConfidence.PLATFORM_ID_VERIFIED
                }
                val contactId = verifiedIdentity?.contactId?.takeIf(String::isNotBlank)
                if (verifiedIdentity != null && contactId != null) {
                    val conversationId = "momo-direct-$contactId"
                    val context = root.conversationContextManager.recordAndLoad(
                        contactId = contactId,
                        conversationId = conversationId,
                        identityConfidence = verifiedIdentity.confidence.name,
                        batch = batch
                    )
                    val incomingCount = context.messages.count { it.role.name == "USER" }
                    val outgoingCount = context.messages.size - incomingCount
                    addLog(
                        "AI 会话上下文已整理：可用历史=${context.messages.size}；" +
                            "对方消息=$incomingCount；自己消息=$outgoingCount；" +
                            "当前观察批次=${batch.messages.size}；联系人身份=平台已验证；" +
                            "未输出消息正文"
                    )
                    // 草稿由当前窗口入口统一生成；此回调仅维护已验证历史。
                } else {
                    addLog("AI 会话上下文未加载：联系人身份尚未达到平台 ID 验证级别")
                }
            },
            taskCoordinator = root.taskCoordinator,
            currentRunGeneration = { runSessionCoordinator.currentRunGeneration() },
            onPageTaskOwnershipConfirmed = { lease, verifiedHandoff ->
                runSessionCoordinator.admitBusinessPageTaskOwnership(lease, verifiedHandoff)
            },
            onPageTaskAdmissionRolledBack = { failedLease ->
                runSessionCoordinator.rollbackBusinessPageTaskOwnership(failedLease)
            },
            sharedPageObservationCoordinator = pageObservationCoordinator,
            isConversationDraftPending = { aiReplyDraftCoordinator.isConversationReturnBlocked },
            isSendConfirmationPending = { aiReplyDraftCoordinator.isSendConfirmationPending },
            isHistoricalSendReadPending = { snapshot -> aiReplyDraftCoordinator.needsHistoricalSendRead(snapshot) },
            nextSegmentConfirmedObservationId = { aiReplyDraftCoordinator.nextSegmentConfirmedObservationId },
            deferPrivateSendForManualReturn = {
                aiReplyDraftCoordinator.deferPrivateUnconfirmedSendForManualReturn()
            },
            isSendControlRecoveryPending = { aiReplyDraftCoordinator.isSendControlRecoveryPending },
            onDraftRuntimeReset = {
                if (aiReplyDraftCoordinatorDelegate.isInitialized()) {
                    aiReplyDraftCoordinator.resetForRuntimeReset()
                }
            },
            messageInterceptionThreshold = {
                root.taskLaunchParametersRepository.read().messageInterceptionThreshold
            },
            imageSendThreshold = {
                root.taskLaunchParametersRepository.read().imageSendThreshold
            },
            privateChatFollowUpPort = momoSocialAdapter,
            isPrivateFollowUpTouchActive = { touchInteractionMonitor.snapshot().interactionActive },
            privateImageResourceCount = {
                root.taskLaunchParametersRepository.read().imageResourceUris.count { it.isNotBlank() }
            },
            contactMessageLedgerRepository = root.contactMessageLedgerRepository,
            privateMessagesCheckpointRepository = root.privateMessagesCheckpointRepository,
            privateMessagesRecoveryScheduleRepository = root.privateMessagesRecoveryScheduleRepository,
            receivedGreetingsRecoveryScheduleRepository = root.receivedGreetingsRecoveryScheduleRepository,
            recoveryTransactionManager = root.recoveryTransactionManager
        )
    }
    val accountBrowseWorkflow by lazy(LazyThreadSafetyMode.NONE) {
        com.freedom.adapters.accessibility.android.AndroidAccountBrowseWorkflow(
            accessibilityGateway = accessibilityGateway,
            gesturePolicy = gesturePolicy,
            taskScheduler = taskScheduler,
            isBrowseModeActive = { runSessionCoordinator.isRuntimeObserving(RunMode.ACCOUNT_BROWSE) },
            socialBrowsePort = momoSocialAdapter,
            overlayPort = overlayPort,
            isMonitoringRunning = { monitorRepository.isRunRequested() },
            targetPackage = { monitorRepository.targetPackage() },
            monitorPageContext = {
                val snapshot = monitorRepository.presentationSnapshot()
                "当前识别应用=${snapshot.appLabel}；当前识别页面=${snapshot.pageLabel}"
            },
            onLog = addLog,
            pageObservationCoordinator = pageObservationCoordinator,
            accountBrowseCheckpointRepository = root.accountBrowseCheckpointRepository,
            recoveryScheduleRepository = root.recoveryScheduleRepository,
            recoveryTransactionManager = root.recoveryTransactionManager,
            currentRunGeneration = { runSessionCoordinator.currentRunGeneration() },
            isGlobalTouchActive = { touchInteractionMonitor.snapshot().interactionActive },
            onDiagnosticLog = addDiagnosticLog,
            captureCycleOrigin = diagnostics::captureBusinessCycleOrigin,
            onCycleDiagnostic = ::recordCycleDiagnostic,
            findReturnTarget = momoSocialAdapter.pageNavigation::findPageReturnTarget,
            submitPageReturn = momoSocialAdapter.pageNavigation::submitPageReturn
        )
    }
    val accountBrowseRuntimeAdapter by lazy(LazyThreadSafetyMode.NONE) {
        AccountBrowseModeRuntimeAdapter(
            workflow = { accountBrowseWorkflow },
            onReadinessStarting = { mode, reason ->
                targetAppReadinessController.markStarting(mode, reason, SystemClock.uptimeMillis())
            },
            onReadinessInvalidated = { reason ->
                targetAppReadinessController.invalidate(reason, SystemClock.uptimeMillis())
            },
            taskCoordinator = root.taskCoordinator,
            currentRunGeneration = { runSessionCoordinator.currentRunGeneration() },
            onLog = addLog
        )
    }
    private val nearbyBrowseRuntimeAdapter by lazy(LazyThreadSafetyMode.NONE) {
        NearbyBrowseModeRuntimeAdapter(
            port = { momoSocialAdapter.observeNearbyPage() },
            gateway = { accessibilityGateway },
            gestures = { gesturePolicy },
            submitVisitAction = { action, ownerCurrent, sourceCurrent, result ->
                momoSocialAdapter.submitPersonalVisitAction(action, ownerCurrent, sourceCurrent, result)
            },
            isReady = { runSessionCoordinator.isRuntimeReady(RunMode.NEARBY_BROWSE) },
            isTouchActive = { touchInteractionMonitor.snapshot().interactionActive },
            nowMs = SystemClock::uptimeMillis,
            observation = pageObservationCoordinator,
            taskCoordinator = root.taskCoordinator,
            currentRunGeneration = root.runGenerationClock::current,
            onLog = addLog,
            onDiagnostic = { input -> addDiagnosticLog(input.copy(cycleOrigin =
                diagnostics.captureBusinessCycleOrigin(input.taskId, input.requestGeneration))) },
            confirmIntermediateDestination = inputOriginClassifier::confirmIntermediateNavigationDestination,
            requestOwnedPageRecheck = { runSessionCoordinator.requestHeldPageObservation("NEARBY_BROWSE") }
        )
    }

    val runSessionCoordinator: RunSessionCoordinator by lazy(LazyThreadSafetyMode.NONE) {
        RunSessionCoordinator(
            state = monitorRepository,
            runtimes = mapOf(
                RunMode.ACCOUNT_BROWSE to accountBrowseRuntimeAdapter,
                RunMode.NEARBY_BROWSE to nearbyBrowseRuntimeAdapter,
                RunMode.AI_REPLY to AiReplyModeRuntimeAdapter(
                    runtime = { aiReplyObservationRuntime },
                    currentRunGeneration = root.runGenerationClock::current,
                    onReadinessStarting = { mode, reason ->
                        targetAppReadinessController.markStarting(mode, reason, SystemClock.uptimeMillis())
                    },
                    onReadinessInvalidated = { reason ->
                        targetAppReadinessController.invalidate(reason, SystemClock.uptimeMillis())
                    }
                )
            ),
            log = monitorRepository,
            generationClock = root.runGenerationClock,
            taskCoordinator = root.taskCoordinator,
            onObserveCurrentPage = { entryPageObservation.requestSnapshot() },
            cancelCurrentPageObservation = {
                if (entryPageObservationDelegate.isInitialized()) entryPageObservation.cancel()
                if (entryPageRetryDelegate.isInitialized()) entryPageRetry.cancel()
            },
            onUserRunEnded = {
                // An explicit stop must also close older-generation recovery evidence.
                root.recoveryTransactionManager.onUserRunStopped()
                root.recoveryScheduleRepository.clear()
                root.privateMessagesRecoveryScheduleRepository.clear()
                root.receivedGreetingsRecoveryScheduleRepository.clear()
                root.accountBrowseCheckpointRepository.clear()
            },
            initiallyServiceConnected = false,
            scheduleRecoveryNotification = { notify ->
                pageObservationCoordinator.scheduleReadOnlyObservation(0L, notify)
            },
            onDiagnosticLog = addDiagnosticLog
        )
    }
    // Service-scoped platform-neutral routing gateway. Existing runtime dispatch order
    // and AI self-navigation attribution are preserved, but never called from the Service.
    val unifiedAccessibilityEntry: UnifiedAccessibilityEntry by lazy(LazyThreadSafetyMode.NONE) {
        UnifiedAccessibilityEntry { notification ->
            when (notification) {
                is UnifiedAccessibilityEvent.TargetApplication ->
                    runSessionCoordinator.dispatchTargetApplicationEvent(notification.event)
                is UnifiedAccessibilityEvent.GlobalTouch ->
                    runSessionCoordinator.dispatchGlobalTouchEvent(notification.event)
                is UnifiedAccessibilityEvent.ActivityTransition ->
                    runSessionCoordinator.dispatchActivityTransition(notification.activityClass)
                is UnifiedAccessibilityEvent.NavigationObservation -> {
                    if (runSessionCoordinator.isRuntimeObserving(RunMode.AI_REPLY)) {
                        val attached = notification.attachedSelfNavigation
                        if (attached != null) {
                            if (momoSocialAdapterDelegate.isInitialized())
                                momoSocialAdapter.attachAiPersonalVisitNavigation(attached)
                            aiReplyObservationRuntime.onSelfNavigationAttached(attached)
                        } else aiReplyObservationRuntime.onUnmatchedNavigationObserved(notification.activityClass)
                    } else if (runSessionCoordinator.isRuntimeObserving(RunMode.ACCOUNT_BROWSE)) {
                        notification.attachedSelfNavigation?.let(accountBrowseWorkflow::onSelfNavigationAttached)
                    } else if (runSessionCoordinator.isRuntimeObserving(RunMode.NEARBY_BROWSE)) {
                        notification.attachedSelfNavigation?.let(nearbyBrowseRuntimeAdapter::attachNavigation)
                    }
                }
            }
        }
    }
    val accessibilityEventPipelineDelegate = lazy(LazyThreadSafetyMode.NONE) {
        AndroidAccessibilityEventPipeline(
            targetPackage = { monitorRepository.targetPackage() },
            freedomPackage = service.packageName,
            resolveAppLabel = appLabelResolver::resolve,
            interactionDiagnostics = runSessionCoordinator::interactionDiagnostics,
            handleManualInteractionFallback = runSessionCoordinator::handleManualInteractionFallback,
            updateAppPage = { appLabel, pageLabel -> monitorRepository.updateAppPage(appLabel, pageLabel) },
            appendLog = addLog,
            currentActivityClass = windowContextTracker::currentActivityClass,
            observeWindowStateEvent = windowContextTracker::observeWindowStateEvent,
            onBrowseEventLogged = { monitorPreviewScheduler.scheduleBrowseScan() },
            unifiedAccessibilityEntry = unifiedAccessibilityEntry,
            currentWindowGeneration = { accessibilityGateway.currentWindowGeneration() },
            inputOriginClassifier = inputOriginClassifier,
            pageObservationCoordinator = pageObservationCoordinator,
            onActivityWindowEventDiagnostic = { className, windowId, generation, tracked ->
                addLog(
                    "ACTIVITY_EVENT_DIAGNOSTIC stage=PIPELINE; " +
                        "activityEvidenceSource=ACCESSIBILITY_WINDOW_STATE; " +
                        "eventClass=${com.freedom.adapters.accessibility.android.safeActivityEventClassName(className)}; " +
                        "windowId=$windowId; pageGeneration=$generation; " +
                        "classIsActivity=${com.freedom.adapters.accessibility.android.isActivityWindowClassName(className)}; " +
                        "tracked=$tracked; result=${if (tracked) "ACTIVITY_CLUE_RECORDED" else "CLASS_NOT_TRACKED"}; " +
                        "readinessNotGrantedByDiagnostic=true"
                )
            },
            onDuplicateSuppressed = { event ->
                val decision = event.inputOriginDecision
                diagnostics.recordStructured(
                    eventType = "accessibility_duplicate_suppressed",
                    category = RunLogCategory.DATA_QUALITY,
                    level = RunLogLevel.INFO,
                    component = "AndroidAccessibilityEventPipeline",
                    message = "重复无障碍事件合并；type=${event.type}；package=${event.packageName}; class=${event.className.substringAfterLast('.')}; windowId=${event.windowId}",
                    actionId = decision?.actionId,
                    windowId = event.windowId,
                    packageName = event.packageName,
                    activityClass = event.className,
                    pageGeneration = accessibilityGateway.currentWindowGeneration(),
                    inputOrigin = decision?.origin?.name,
                    inputOriginEvidence = decision?.evidence?.name,
                    viewId = event.source?.viewId,
                    result = "DEDUPLICATED"
                )
            }
        )
    }
    val accessibilityEventPipeline by accessibilityEventPipelineDelegate
    val monitorSnapshotRepository: MonitorSnapshotRepository = root.monitorSnapshotRepository
    val accessibilityTreePreviewUseCase by lazy(LazyThreadSafetyMode.NONE) {
        AccessibilityTreePreviewUseCase(
            appLabelResolver = appLabelResolver,
            gateway = accessibilityGateway,
            isRunning = { monitorRepository.isRunRequested() },
            snapshotRepository = monitorSnapshotRepository,
            onLog = addLog,
            onRefresh = refreshViews
        )
    }
    val monitorPreviewSchedulerDelegate = lazy(LazyThreadSafetyMode.NONE) {
        AndroidMonitorPreviewScheduler(
            scheduler = taskScheduler,
            isBrowseRunActive = {
                runSessionCoordinator.isRuntimeReady(RunMode.ACCOUNT_BROWSE)
            },
            scanActiveWindow = { accessibilityTreePreviewUseCase.scanActiveWindow() }
        )
    }
    val monitorPreviewScheduler by monitorPreviewSchedulerDelegate
    val gestureCalibrationHost by lazy(LazyThreadSafetyMode.NONE) {
        AndroidGestureCalibrationHost(service = service, gesturePolicy = gesturePolicy, handler = mainHandler)
    }
    val gestureCalibrationController by lazy(LazyThreadSafetyMode.NONE) {
        com.freedom.accessibility.gesture.GestureCalibrationController(
            host = gestureCalibrationHost,
            isBrowseGestureBusy = {
                accountBrowseRuntimeAdapter.isGestureBusyForCalibration() || nearbyBrowseRuntimeAdapter.isGestureBusy()
            },
            onLog = addLog
        )
    }
    val serviceReceiverRegistryDelegate = lazy(LazyThreadSafetyMode.NONE) {
        AndroidServiceReceiverRegistry(
            registerReceiver = { receiver, filter ->
                if (Build.VERSION.SDK_INT >= 33) {
                    service.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("DEPRECATION")
                    service.registerReceiver(receiver, filter)
                }
            },
            unregisterReceiver = { receiver -> service.unregisterReceiver(receiver) }
        )
    }
    val serviceReceiverRegistry by serviceReceiverRegistryDelegate
    val serviceRecoveryCoordinatorDelegate = lazy(LazyThreadSafetyMode.NONE) {
        AndroidAccessibilityServiceRecoveryCoordinator(
            host = object : AndroidAccessibilityServiceRecoveryCoordinator.Host {
                override fun isRunRequested(): Boolean = monitorRepository.isRunRequested()
                override fun isBootRecoveryPending(): Boolean = monitorRepository.isBootRecoveryPending()
                override fun clearBootRecoveryPending() = monitorRepository.setBootRecoveryPending(false)
                override fun appendLog(message: String) = monitorRepository.addLog(message)
                override fun clearActivityContext() = windowContextTracker.clearActivityClass()
                override fun connectRuntime() = runSessionCoordinator.onAccessibilityServiceConnected()
                override fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(service)
                override fun isOverlayEnabled(): Boolean = monitorRepository.isOverlayEnabled()
                override fun isFloatingLogEnabled(): Boolean = monitorRepository.isFloatingLogEnabled()
                override fun showOverlay() { MonitorOverlay.show(service) }
                override fun isKeepAliveEnabled(): Boolean = monitorRepository.isKeepAliveEnabled()
                override fun startKeepAlive() { MonitorKeepAliveService.start(service) }
                override fun refresh() = refreshViews()
            },
            scheduler = taskScheduler
        )
    }
    val serviceRecoveryCoordinator by serviceRecoveryCoordinatorDelegate
}
