package com.freedom.adapters.social.momo
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsWorkflow
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsWorkflowHost
import com.freedom.adapters.social.momo.shared.sample.MomoSampleStorePort
import com.freedom.adapters.social.momo.receivedgreetings.EntryTargetStabilityResult
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsAdmissionDiagnostic
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsEntryPosition
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsEntryPositionMemory
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsEntrySearchController
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsEntryTapDecision
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsEntryTapPolicy
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsPositionReason
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiAutonomousBrowseController
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiCardListTapDecision
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiCardListTapPolicy
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiListSnapshotCoordinator
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiListSnapshotRecoveryPolicy
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiNavigationFlowController
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiNavigationPhase
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiRowClickHitPolicy
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiRowClickHitResult
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiRunGenerationGuard
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiSafeTargetValidationRetryPolicy
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiTapReadiness
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiTapReadinessPolicy
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiTraversalState
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRepository
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnJournal
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnPhase
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnRepository

import com.freedom.features.aireply.receivedgreetings.ReceivedGreetingsEntryBoundaryPolicy
import com.freedom.features.aireply.privatemessages.PrivateMessageSessionSelectionPolicy

import com.freedom.adapters.social.momo.shared.read.MomoChatMessageOcrProcessor
import com.freedom.adapters.social.momo.shared.MomoSocialAdapterSettings
import com.freedom.adapters.social.momo.shared.read.MomoMessageAdapterComponents
import com.freedom.adapters.social.momo.shared.read.MomoChatMessageReadStatusPolicy
import com.freedom.adapters.social.momo.shared.read.MomoChatMessageReader
import com.freedom.adapters.social.momo.shared.read.MomoChatOcrDisposition
import com.freedom.adapters.social.momo.shared.read.retainOcrReadValidity
import com.freedom.adapters.social.momo.shared.session.MomoChatListSessionExtraction
import com.freedom.adapters.social.momo.shared.session.MomoChatListSessionPolicy
import com.freedom.adapters.social.momo.shared.reply.MomoDraftTransactionController

import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsEntryViewportEvidence

import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsIdentityFingerprintPolicy

import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsAvatarTargetPolicy

import com.freedom.adapters.social.momo.shared.profile.SAYHI_PROFILE_PAGE_TIMEOUT_MS
import com.freedom.adapters.social.momo.shared.profile.SAYHI_PROFILE_SCROLL_TIMEOUT_MS
import com.freedom.adapters.social.momo.shared.profile.SAYHI_PROFILE_SCROLL_SETTLE_MS
import com.freedom.adapters.social.momo.shared.profile.SAYHI_PROFILE_IDENTITY_SCROLL_DURATION_MS
import com.freedom.adapters.social.momo.shared.profile.SAYHI_PROFILE_BACK_TIMEOUT_MS
import com.freedom.adapters.social.momo.shared.profile.MAX_SAYHI_PROFILE_BACK_ATTEMPTS
import com.freedom.adapters.social.momo.shared.profile.SAYHI_PROFILE_ID_MAX_ATTEMPTS

import com.freedom.adapters.social.momo.shared.profile.MomoIdentityProfileTransaction
import com.freedom.adapters.social.momo.shared.profile.MomoIdentityProfileTransaction.IdentityProfileReadStep
import com.freedom.adapters.social.momo.shared.profile.ProfileSourceEvidence
import com.freedom.adapters.social.momo.shared.profile.MomoInboxIdentityCaptureState
import com.freedom.adapters.social.momo.shared.profile.PendingInboxIdentityCapture
import com.freedom.adapters.social.momo.shared.profile.InboxIdentityAnchor
import com.freedom.adapters.social.momo.shared.profile.InboxIdentityCaptureStage
import com.freedom.adapters.social.momo.shared.profile.InboxIdentityRowAnchor
import com.freedom.adapters.social.momo.shared.profile.ObservedDetailIdentityAnchor

import com.freedom.adapters.social.momo.shared.profile.MomoAvatarClickFailureReason

import com.freedom.adapters.social.momo.shared.profile.MomoAvatarClickTransactionState

import com.freedom.adapters.social.momo.shared.profile.MomoProfileCapture

import com.freedom.adapters.social.momo.shared.profile.MomoPersonalProfileProjection

import com.freedom.features.shared.popup.PopupEvidence

import com.freedom.adapters.social.momo.shared.popup.PopupInspection

import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsRowNavigationDiagnostics

import com.freedom.adapters.social.momo.MomoInterceptionRecoveryPolicy

import com.freedom.adapters.social.momo.shared.navigation.MomoNavigationEvidenceLabels

import com.freedom.adapters.social.momo.shared.navigation.MomoNavigationEvidenceInspector

import com.freedom.adapters.social.momo.shared.navigation.MomoNavigationController
import com.freedom.adapters.social.momo.shared.popup.MomoPopupCandidatePolicy

import com.freedom.adapters.social.momo.shared.profile.MomoPersonalProfileContract

import com.freedom.adapters.social.momo.shared.profile.MomoIdentityAnchorPolicy

import com.freedom.adapters.social.momo.shared.profile.MomoConversationAvatarTargetPolicy

import com.freedom.adapters.social.momo.shared.profile.MomoIdentityTapTarget

import com.freedom.adapters.social.momo.shared.profile.MomoIdentityVerificationResult
import com.freedom.adapters.social.momo.shared.profile.classifyMomoIdentityVerification
import com.freedom.adapters.social.momo.shared.profile.classifyMomoProfileIdentity
import com.freedom.adapters.social.momo.shared.profile.MomoPlatformIdentityParser
import com.freedom.adapters.social.momo.shared.profile.MomoPlatformIdentityReadout
import com.freedom.adapters.social.momo.shared.profile.MomoPlatformIdentityStatus
import com.freedom.adapters.social.momo.shared.profile.MomoProfileDeferredRetryGate
import com.freedom.adapters.social.momo.shared.profile.ProfileScrollOutcome
import com.freedom.adapters.social.momo.shared.profile.MomoProfileScrollPolicy

import com.freedom.adapters.social.momo.shared.navigation.MomoCompletionBackRetryGate
import com.freedom.adapters.social.momo.shared.navigation.MomoReturnStabilityConfirmationPolicy

import com.freedom.features.shared.personalvisit.NearbyObservation
import com.freedom.features.shared.personalvisit.NearbyPage
import com.freedom.features.shared.personalvisit.NearbyAction
import com.freedom.features.shared.personalvisit.NearbyActionKind
import com.freedom.features.shared.personalvisit.NearbyRecoverySource
import com.freedom.features.shared.personalvisit.PersonalDynamicVisit
import com.freedom.core.accessibility.events.SelfNavigationTransition
import com.freedom.gesture.api.GestureApi
import com.freedom.adapters.social.momo.MomoChatPageContract.unknownChatPageSnapshot
import com.freedom.adapters.social.momo.MomoChatPageContract.receivedGreetingsListChatPagePlaceholder
import com.freedom.adapters.social.momo.shared.profile.MomoIdentityAnchorPolicy.sha256IdentityAnchor
import com.freedom.adapters.social.momo.shared.profile.MomoIdentityAnchorPolicy.extractChatPeerName
import com.freedom.adapters.social.momo.shared.profile.MomoIdentityAnchorPolicy.normalizeIdentityDisplayName
import com.freedom.adapters.social.momo.MomoWindowPageFingerprint.sayHiWindowStabilityKey
import com.freedom.adapters.social.momo.MomoWindowPageFingerprint.sameMomoWindowGeneration
import com.freedom.features.conversation.domain.contact.ContactIdentityManager
import com.freedom.features.conversation.domain.contact.ContactIdentityObservation
import com.freedom.features.conversation.domain.contact.ContactIdentityConfidence
import com.freedom.features.conversation.domain.contact.ContactRowIdentity
import com.freedom.features.conversation.domain.message.ConversationMessageInput
import android.content.Context
import android.os.SystemClock
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.BuildConfig
import com.freedom.adapters.accessibility.android.AndroidActiveWindowRootAccess
import com.freedom.adapters.accessibility.android.matchesLiveReturnWindow
import com.freedom.adapters.accessibility.android.AndroidScreenshotCapture
import com.freedom.adapters.accessibility.android.AndroidDialogWindowObservation
import com.freedom.adapters.accessibility.android.AndroidTargetWindowRoot
import com.freedom.adapters.accessibility.android.MonitorOverlay
import com.freedom.core.accessibility.api.AccessibilityGateway
import com.freedom.core.accessibility.api.AccessibilityNodeField
import com.freedom.core.accessibility.api.TreeInspectionRequest
import com.freedom.core.accessibility.api.NodeTextCapture
import com.freedom.core.accessibility.api.AccessibilityTreeLimits
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.DisplayMetricsSnapshot
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.accessibility.api.ActionDispatchFact
import com.freedom.core.accessibility.api.ActionTargetEvidence
import com.freedom.core.accessibility.api.GlobalActionEvidence
import com.freedom.core.accessibility.api.NavigationTransactionPolicy
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.core.accessibility.gesture.GestureExecutionListener
import com.freedom.core.accessibility.gesture.GestureTerminalReceipt
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.core.accessibility.gesture.toGestureCoordinateContext
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.query.NodeTreeIndex
import com.freedom.core.accessibility.api.NodeTarget
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.runtime.RunMode
import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.BusinessCycleOrigin
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel
import com.freedom.core.logging.NodeTreeCapturePriority
import com.freedom.core.runtime.PageFingerprint
import com.freedom.core.runtime.TargetAppPageReadiness
import com.freedom.core.runtime.TargetAppReadinessSnapshot
import com.freedom.core.runtime.TargetAppReadinessStatus
import com.freedom.features.accountbrowse.ports.*
import com.freedom.features.accountbrowse.ImageCommentReadinessScope
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.domain.message.MessageReadStatus
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsBackResult
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsTraversalStatus
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsPageArrivalStatus
import com.freedom.features.aireply.ports.ChatPageNodeEvidence
import com.freedom.features.aireply.ports.ChatPagePort
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsPagePort
import com.freedom.features.aireply.ports.MessageWorkAreaNavigationOutcome
import com.freedom.features.aireply.ports.ChatMessagePort
import com.freedom.features.aireply.ports.ChatSessionManagementPort
import com.freedom.features.aireply.ports.PrivateChatFollowUpPort
import com.freedom.features.aireply.ports.PrivateChatFollowUpProgress
import com.freedom.features.aireply.ports.ChatDraftInputPort
import com.freedom.features.aireply.ports.ChatDraftInputTarget
import com.freedom.features.aireply.ports.ChatDraftInputResult
import com.freedom.features.aireply.ports.ChatDraftSendPort
import com.freedom.features.aireply.ports.ChatSessionManagementPolicy
import com.freedom.features.aireply.ports.ContactIdentityCaptureRequestResult
import com.freedom.features.aireply.ports.ContactIdentityCaptureOutcome
import com.freedom.features.aireply.ports.ObservedPrivateChatIdentityTarget
import com.freedom.features.aireply.domain.message.ChatMessageBatch
import kotlin.math.abs
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import com.freedom.features.aireply.application.message.ChatMessageParser
import com.freedom.application.ports.GestureSettingsRepository
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ChatRegionSnapshot
import com.freedom.features.aireply.ports.ChatListCandidateSnapshot
import com.freedom.features.aireply.ports.SessionListNavigationTarget
import com.freedom.application.ports.RunDiagnosticsPort
import com.freedom.application.ports.OcrReviewRepository
import com.freedom.application.ports.SessionSampleArchivePort
import com.freedom.features.conversation.ports.ConversationRepository
import com.freedom.features.aireply.policy.ConversationFilterDecision
import com.freedom.features.aireply.policy.ConversationFilterEvidence
import com.freedom.features.aireply.policy.ConversationFilterPolicy
import com.freedom.features.aireply.policy.ConversationFilterResult
import com.freedom.features.aireply.policy.ConversationFilterSettings

/** Only positive owner evidence confirms a nested route; UNKNOWN alone grants no write authority. */
internal fun confirmsAccountBrowseChildRoute(
    currentTaskId: String?,
    recognizedTopLevelMatches: Int,
    chatPageType: MomoChatPageType?,
    ownerConfirmed: Boolean
): Boolean = currentTaskId == "ACCOUNT_BROWSE" && recognizedTopLevelMatches == 0 &&
    chatPageType != null && chatPageType != MomoChatPageType.CHAT_DETAIL_CANDIDATE &&
    ownerConfirmed

/** Owner proof cannot override a failed physical-page safety inspection. */
internal fun TargetAppPageReadiness.withConfirmedBoundChild(confirmed: Boolean): TargetAppPageReadiness =
    copy(transactionChildWindowConfirmed = ready && (transactionChildWindowConfirmed || confirmed))

/**
 * Android-side Momo adapter. It owns app-specific inspectors and controllers and exposes
 * platform-neutral evidence and short-lived locators through SocialBrowsePort / ChatPagePort.
 * Raw Android nodes stay inside this adapter and are never exposed to the browse workflow.
 */
internal class MomoSocialAdapter(
    override val context: Context,
    override val rootAccess: AndroidActiveWindowRootAccess,
    override val accessibilityGateway: AccessibilityGateway,
    override val scheduleReadOnlyObservation: (Long, () -> Unit) -> com.freedom.core.runtime.ScheduledTask,
    override val targetPackage: String,
    override val activityClass: () -> String,
    private val dp: (Int) -> Int,
    override val onLog: (String) -> Unit,
    gestureSettingsRepository: GestureSettingsRepository,
    override val gesturePolicy: GestureApi,
    private val screenshotCapture: AndroidScreenshotCapture? = null,
    override val latestDialogWindowObservation: () -> AndroidDialogWindowObservation? = { null },
    private val conversationRepository: ConversationRepository,
    override val diagnostics: RunDiagnosticsPort,
    override val sayHiTraversalCheckpointRepository: MomoSayHiTraversalCheckpointRepository,
    override val receivedGreetingsSendReturnRepository: ReceivedGreetingsSendReturnRepository,
    private val ocrReviewRepository: OcrReviewRepository,
    private val sampleArchivePort: SessionSampleArchivePort,
    /** Fresh observation from the existing Android READY owner; not a UI write grant. */
    override val inspectReceivedGreetingsReadiness: () -> TargetAppReadinessSnapshot,
    override val conversationFilterSettings: () -> ConversationFilterSettings,
    /** The AI task lease must still be current when a send gesture is admitted. */
    override val isAiReplyUiOperationOwned: () -> Boolean = { true },
    /** Exact lease captured at model admission; task handoff revokes old async callbacks. */
    override val isBoundAiReplyUiOperationOwned: (com.freedom.core.runtime.TaskLease?) -> Boolean = { true },
    override val captureOcrTaskLease: () -> com.freedom.core.runtime.TaskLease? = { null },
    private val isBrowseLocationRecoveryWindow: (Int) -> Boolean = { false },
    private val browsePageOwner: (BrowsePageEvidence, String?) -> Boolean = { _, _ -> false },
    private val privateSearchCommandOwner: (String, WindowRef) -> Boolean = { _, _ -> false },
    private val nearbyChildOwner: (NearbyObservation) -> Boolean = { false },
    private val nearbyRecoveryWindowOwner: (WindowRef) -> Boolean = { false },
    private val nearbyCommandOwner: (NearbyObservation, String) -> Boolean = { _, _ -> false },
    private val browseCommentScope: (String?, Boolean) -> ImageCommentReadinessScope? = { _, _ -> null },
    private val onCycleLog: (BusinessCycleOrigin?, String) -> Unit = { _, message -> onLog(message) },
    private val isPersonalVisitTouchActive: () -> Boolean = { false },
    private val greetingReturnMatcher: (MomoNavigationController.ReturnCandidateFacts) -> Boolean,
    private val expectedGreetingContentFacts: (String?, Boolean, String) -> MomoPopupCandidatePolicy.ExpectedContentFacts
) : SocialBrowsePort, ChatPagePort, ChatMessagePort, ChatSessionManagementPort, ChatDraftInputPort,
    ChatDraftSendPort, PrivateChatFollowUpPort, MomoReceivedGreetingsWorkflowHost {

    private data class Config(
        val page: MomoPageInspector.Config,
        val navigation: MomoNavigationController.Config,
        val popupMaxScanNodes: Int,
        val feedGesture: MomoFeedGestureController.Config,
        val chatMaxPageInspectionNodes: Int = MomoChatPageInspector.MAX_PAGE_INSPECTION_NODES,
        val chatMaxRegionInspectionNodes: Int = MomoChatPageInspector.MAX_REGION_INSPECTION_NODES
    )

    // Keep the adapter's established Momo-specific defaults as the single config owner.
    private val config: Config = createDefaultConfig()

    override val navigationEvidenceInspector = MomoNavigationEvidenceInspector(
        entryLabelTokens = MomoNavigationEvidenceLabels.entryLabelTokens,
        relatedLabelTokens = MomoNavigationEvidenceLabels.relatedLabelTokens,
        toggleLabelTokens = MomoInterceptionRecoveryPolicy.navigationToggleLabelTokens
    )
    @Volatile private var lastNavigationEvidenceSignature: String = ""
    @Volatile private var lastMomoNavigationEvidenceAtMs: Long = 0L

    override fun resetMomoNavigationEvidence() {
        lastNavigationEvidenceSignature = ""
        lastMomoNavigationEvidenceAtMs = 0L
    }


    internal val receivedGreetingsWorkflow: MomoReceivedGreetingsWorkflow by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MomoReceivedGreetingsWorkflow(this)
    }

    private val browseComponents = MomoBrowseAdapterComponents(
        context = context,
        dp = dp,
        rootAccess = rootAccess,
        accessibilityGateway = accessibilityGateway,
        gesturePolicy = gesturePolicy,
        freshSnapshot = { window -> freshMediaSnapshot(window) },
        targetPackage = targetPackage,
        latestDialogWindowObservation = latestDialogWindowObservation,
        onLog = onLog,
        gestureSettingsRepository = gestureSettingsRepository,
        pageConfig = config.page,
        navigationConfig = config.navigation,
        popupMaxScanNodes = config.popupMaxScanNodes,
        popupSafetyMaxIncompleteAttempts = MAX_POPUP_SAFETY_INCOMPLETE_ATTEMPTS,
        feedGestureConfig = config.feedGesture,
        greetingReturnMatcher = greetingReturnMatcher,
        expectedGreetingContentFacts = expectedGreetingContentFacts
    )
    internal val chatComponents = MomoChatAdapterComponents(
        chatMaxPageInspectionNodes = config.chatMaxPageInspectionNodes,
        chatMaxRegionInspectionNodes = config.chatMaxRegionInspectionNodes
    )
    internal val sessionComponents = MomoSessionAdapterComponents(
        context = context,
        diagnostics = diagnostics,
        conversationRepository = conversationRepository,
        sampleArchivePort = sampleArchivePort
    )
    internal val profileTransaction = MomoIdentityProfileTransaction(
        accessibilityGateway = accessibilityGateway,
        gesturePolicy = gesturePolicy,
        targetPackage = targetPackage,
        onLog = onLog,
        diagnostics = diagnostics,
        rootAccess = rootAccess,
        popupInspector = browseComponents.popupInspector,
        pageNavigation = browseComponents.navigationController,
        latestDialogWindowObservation = latestDialogWindowObservation,
        activityClass = activityClass,
        ownsAi = isAiReplyUiOperationOwned,
        touchActive = isPersonalVisitTouchActive,
        currentVisit = { currentAiPersonalVisit() },
        observePersonalPage = { observeNearbyPage() },
        observePersonalRoot = ::observeNearbyRoot,
        submitPersonalVisitAction = ::submitPersonalVisitAction,
        maxBackAttempts = MAX_SAYHI_PROFILE_BACK_ATTEMPTS,
        personalVisitTerminalTimeoutMs = MomoSocialAdapterSettings.GESTURE_TERMINAL_TIMEOUT_MS,
        captureLease = captureOcrTaskLease,
        ownsBound = isBoundAiReplyUiOperationOwned,
        currentSourceEvidence = {
            if (receivedGreetingsWorkflow.isReceivedGreetingsListConfirmed()) ProfileSourceEvidence.LIST
            else if (inspectCurrentChatDetailFingerprint() != null) ProfileSourceEvidence.CHAT
            else ProfileSourceEvidence.NONE
        },
        pageTimeoutMs = SAYHI_PROFILE_PAGE_TIMEOUT_MS,
        scrollSettleMs = SAYHI_PROFILE_SCROLL_SETTLE_MS,
        scrollDurationMs = SAYHI_PROFILE_IDENTITY_SCROLL_DURATION_MS,
        maxReadAttempts = SAYHI_PROFILE_ID_MAX_ATTEMPTS
    )
    override val receivedGreetingsSampleStore: MomoSampleStorePort
        get() = sessionComponents.sampleStore

    override fun inspectGreetingChatRoot(
        root: AccessibilityNodeInfo,
        targetPackage: String,
        activityClass: String
    ): MomoChatPageInspection = chatComponents.pageInspector.inspectRoot(
        root = root,
        targetPackage = targetPackage,
        activityClass = activityClass
    )

    override fun recordGreetingNodeTree(
        snapshot: AccessibilityTreeSnapshot,
        priority: NodeTreeCapturePriority
    ): Boolean = sessionComponents.sampleStore.recordNodeTree(snapshot, priority)

    override fun greetingIdentityCaptureLock(): Any = sessionComponents.inboxIdentity.inboxIdentityCaptureLock
    override fun pendingInboxIdentityCapture(): PendingInboxIdentityCapture? =
        sessionComponents.inboxIdentity.pendingInboxIdentityCapture

    override fun resolveCapturedProfileIdentity(
        snapshotId: String,
        displayName: String,
        platformUserId: String?,
        anchorKey: String,
        taskId: String,
        onLog: (String) -> Unit
    ): ContactRowIdentity? = sessionComponents.inboxIdentity.resolveCapturedProfileIdentity(
        snapshotId, displayName, platformUserId, anchorKey, taskId, onLog
    )

    override fun hasObservedIdentityCapture(key: String): Boolean =
        sessionComponents.inboxIdentity.hasObservedCapture(key)
    override fun hasObservedIdentityReturn(key: String): Boolean =
        sessionComponents.inboxIdentity.hasObservedReturn(key)
    override fun observeContactIdentityCapture(
        anchor: InboxIdentityAnchor,
        requestCapture: () -> ContactIdentityCaptureRequestResult,
        onLog: (String) -> Unit
    ): ContactIdentityCaptureOutcome = sessionComponents.inboxIdentity.observeContactIdentityCapture(
        anchor, requestCapture, onLog
    )
    override fun consumeObservedIdentityReturn(key: String): Boolean =
        sessionComponents.inboxIdentity.consumeObservedReturn(key)
    override fun cancelObservedIdentityCapture(key: String) =
        sessionComponents.inboxIdentity.cancelObservedCapture(key)

    override fun isProfileSurfacePresent(): Boolean = profileTransaction.isProfileSurfacePresent()
    override fun retireIdentityProfileScroll(capture: MomoProfileCapture, taskId: String, onRetired: () -> Unit) =
        profileTransaction.retireIdentityProfileScroll(capture, taskId, onRetired)
    override fun executeIdentityGesture(
        request: GestureIntentRequest,
        isCurrent: () -> Boolean,
        onOutcome: (ProfileScrollOutcome, String, Boolean, Boolean) -> Unit
    ) = profileTransaction.executeIdentityGesture(request, isCurrent, onOutcome)
    override fun recordIdentityAvatarResult(
        taskId: String, request: GestureIntentRequest, outcome: ProfileScrollOutcome,
        reason: String, dispatched: Boolean
    ) = profileTransaction.recordIdentityAvatarResult(taskId, request, outcome, reason, dispatched)
    override fun recordIdentityProfileReturn(
        taskId: String, anchorKey: String, window: WindowRef,
        verification: MomoIdentityVerificationResult, reason: String, next: String
    ) = profileTransaction.recordIdentityProfileReturn(taskId, anchorKey, window, verification, reason, next)
    override fun advanceIdentityProfileCapture(
        capture: MomoProfileCapture, taskId: String, ageMs: Long, scan: TreeInspectionRequest,
        finishUnavailableScan: Boolean, commandPrefix: String, description: String,
        isReadCurrent: () -> Boolean, isScrollCurrent: () -> Boolean,
        onProfileObserved: (AccessibilityTreeSnapshot) -> Unit,
        onScrollReserved: () -> Unit, onScrollSettled: () -> Unit
    ): IdentityProfileReadStep = profileTransaction.advanceIdentityProfileCapture(
        capture, taskId, ageMs, scan, finishUnavailableScan, commandPrefix, description,
        isReadCurrent, isScrollCurrent, onProfileObserved, onScrollReserved, onScrollSettled
    )
    override fun advanceAiPersonalVisit(
        capture: MomoProfileCapture, ownerCurrent: () -> Boolean, onBackAccepted: () -> Unit
    ): Boolean = profileTransaction.advanceAiPersonalVisit(capture, ownerCurrent, onBackAccepted)
    override fun submitVerifiedProfileBackNavigation(
        capture: MomoProfileCapture,
        ownerCurrent: () -> Boolean,
        onResult: (MomoIdentityProfileTransaction.ProfileBackInspection) -> Unit
    ): Boolean = profileTransaction.submitVerifiedProfileBackNavigation(capture, ownerCurrent, onResult)
    override fun findGreetingPageReturnTarget(window: WindowRef): MomoNavigationController.ReturnTarget? =
        pageNavigation.findPageReturnTarget(MomoNavigationController.ReturnSource.GREETINGS, window)
    override fun submitGreetingPageReturn(
        target: MomoNavigationController.ReturnTarget,
        commandId: String,
        ownerCurrent: () -> Boolean,
        sourceCurrent: () -> Boolean,
        onResult: (ActionDispatchFact) -> Unit
    ): GestureSubmission = pageNavigation.submitPageReturn(target, commandId, ownerCurrent, sourceCurrent, onResult)

    private val messageComponents = MomoMessageAdapterComponents(
        context = context,
        rootAccess = rootAccess,
        targetPackage = targetPackage,
        screenshotCapture = screenshotCapture,
        sampleStore = sessionComponents.sampleStore,
        ocrReviewRepository = ocrReviewRepository,
        onLog = onLog,
        diagnostics = diagnostics,
        onScopedLog = onCycleLog,
        accessibilityGateway = accessibilityGateway,
        captureOcrTaskLease = captureOcrTaskLease,
        onEvidence = { observationId, kind, status, sampleName, capturedAt ->
            // The OCR producer already hashed the batch identity. This log is
            // provenance-only: neither sample attachments nor text are copied.
            val sample = sampleName?.takeIf {
                it.matches(Regex("[A-Za-z0-9_.-]{1,100}"))
            } ?: "NONE"
            runCatching {
                diagnostics.recordInput(RunDiagnosticInput(
                    eventType = "DIAGNOSTIC_" + kind + "_OBSERVED",
                    category = RunLogCategory.COLLECTION,
                    level = if (kind == "OCR" && status == "FAILED")
                        RunLogLevel.WARN else RunLogLevel.INFO,
                    component = "ChatOcrEvidence",
                    message = "kind=$kind;status=$status;sampleName=$sample;capturedAt=$capturedAt",
                    taskId = "AI_REPLY_OCR",
                    traceId = observationId,
                    actionId = observationId,
                    result = status,
                    inputOrigin = "OCR_BATCH_HASH",
                    inputOriginEvidence = "SOURCE_CALLBACK_VERIFIED"
                ))
            }
        }
    )
    private val pageInspectionComponents = MomoPageInspectionComponents(
        browse = browseComponents,
        chat = chatComponents,
        rootAccess = rootAccess,
        targetPackage = targetPackage,
        dp = dp,
        onLog = onLog,
        latestDialogWindowObservation = latestDialogWindowObservation,
        isSayHiProfileScrollPending = { windowId ->
            (receivedGreetingsWorkflow.sayHiReadOnlyStage == MomoReceivedGreetingsWorkflow.SayHiReadOnlyStage.PROFILE_SCROLL_PENDING &&
                receivedGreetingsWorkflow.sayHiSelectedGreeting != null &&
                receivedGreetingsWorkflow.greetingProfile.profileScrollInFlight && receivedGreetingsWorkflow.greetingProfile.profileScrollWindowId == windowId) ||
                sessionComponents.inboxIdentity.pendingInboxIdentityCapture?.let {
                    it.stage == InboxIdentityCaptureStage.WAITING_PROFILE &&
                        it.profileScrollInFlight && it.profileScrollWindowId == windowId
                } == true
        },
        sayHiProfileScrollWindowId = {
            sessionComponents.inboxIdentity.pendingInboxIdentityCapture?.takeIf { it.profileScrollInFlight }?.profileScrollWindowId
                ?: receivedGreetingsWorkflow.greetingProfile.profileScrollWindowId
        }
    )

    override val detailActivityClass: String = MomoAppDescriptor.DYNAMIC_DETAIL_ACTIVITY_CLASS

    override fun isMainActivity(activityClass: String): Boolean =
        activityClass == MomoAppDescriptor.MAIN_ACTIVITY_CLASS

    /**
     * Fresh, read-only page inspection used immediately before every autonomous dispatch.
     * The caller owns the supplied root and keeps it alive only for this synchronous call.
     */
    fun inspectGesturePageReadiness(
        root: AccessibilityNodeInfo,
        currentActivity: String,
        mode: RunMode,
        commandId: String? = null
    ): TargetAppPageReadiness {
        if (mode == RunMode.NEARBY_BROWSE) {
            val window = accessibilityGateway.currentGestureWindow()
            val snapshot = window?.takeIf {
                it.packageName == targetPackage && it.activityClass == currentActivity && it.windowId == root.windowId
            }?.let { observeNearbyRoot(root, it) }
            val confirmed = snapshot != null && if (commandId != null) nearbyCommandOwner(snapshot, commandId)
                else snapshot.page is NearbyPage.ListPage || nearbyChildOwner(snapshot)
            val readiness = pageInspectionComponents.gestureReadinessInspector.inspect(
                root, currentActivity, mode, nearbyTargetConfirmed = confirmed
            )
            // A blank Activity is not an entry-page permission. Only the exact
            // current pending command of an already owned profile/dynamic child
            // can use the existing bound-child readiness capability.
            val ownedChildCommand = commandId != null && confirmed &&
                (snapshot?.page is NearbyPage.Profile || snapshot?.page is NearbyPage.Dynamic)
            return readiness.copy(transactionChildWindowConfirmed = readiness.ready && ownedChildCommand)
        }
        if (commandId?.startsWith("personal-visit-") == true) {
            val window = accessibilityGateway.currentGestureWindow()
            val snapshot = window?.takeIf {
                it.packageName == targetPackage && it.activityClass == currentActivity && it.windowId == root.windowId
            }?.let { observeNearbyRoot(root, it) }
            val visit = currentAiPersonalVisit()
            val confirmed = mode == RunMode.AI_REPLY && snapshot != null && visit != null &&
                isBoundAiReplyUiOperationOwned(visit.lease) && !isPersonalVisitTouchActive() &&
                visit.permits(snapshot, commandId, captureOcrTaskLease())
            if (!confirmed) return TargetAppPageReadiness(false,
                "Personal visit exact command or current source not confirmed", retryable = true)
            return pageInspectionComponents.gestureReadinessInspector.inspect(
                root, currentActivity, mode, personalVisitCommandConfirmed = true
            )
        }
        // A visible comment sheet is never a generic image action target. A bound
        // action must match the owner's pending scroll or completed visit's detail return.
        inspectBrowseCommentReadiness(root, currentActivity, mode, commandId, observation = false)?.let { return it }
        val window = if (commandId == null) null else accessibilityGateway.currentGestureWindow()?.takeIf {
            it.packageName == targetPackage && it.activityClass == currentActivity &&
                it.windowId == root.windowId && accessibilityGateway.isWindowCurrent(it)
        }
        val locationWindow = mode == RunMode.ACCOUNT_BROWSE && isBrowseLocationRecoveryWindow(root.windowId)
        val browsePage = if (mode == RunMode.ACCOUNT_BROWSE && window != null &&
            (currentActivity.isBlank() || locationWindow)
        ) inspectBrowsePage(root, window) else null
        val browseConfirmed = browsePage != null && commandId != null && browsePageOwner(browsePage, commandId)
        val privateSearchConfirmed = mode == RunMode.AI_REPLY && currentActivity.isBlank() &&
            commandId != null && window != null && privateSearchCommandOwner(commandId, window)
        val card = if (mode == RunMode.AI_REPLY &&
            (receivedGreetingsWorkflow.sayHiNavigationFlowController.isWaitingForCard() ||
                receivedGreetingsWorkflow.sayHiNavigationFlowController.isWaitingForReceivedList() ||
                currentActivity == MomoSayHiPageContract.CARD_ACTIVITY)
        ) (receivedGreetingsWorkflow.inspectSayHiCardListTapTarget() as? MomoReceivedGreetingsWorkflow.SayHiCardListTapInspection.Ready)?.takeIf {
            it.tree.window.windowId == root.windowId && it.tree.window.activityClass == currentActivity &&
                accessibilityGateway.isWindowCurrent(it.tree.window)
        } else null
        val cardLease = if (card != null && commandId != null) captureOcrTaskLease() else null
        val cardCommandConfirmed = card != null && window != null && card.tree.window == window &&
            commandId != null && cardLease?.taskId == "AI_REPLY_RECEIVED_GREETINGS" &&
            isAiReplyUiOperationOwned() && isBoundAiReplyUiOperationOwned(cardLease) &&
            receivedGreetingsWorkflow.sayHiNavigationFlowController.ownsCardListRequest(
                commandId, sayHiWindowStabilityKey(card.tree), receivedGreetingsWorkflow.sayHiCardTargetSignature(card.target)
            )
        // A card request that lost its exact owner or fresh target cannot fall through to ordinary readiness.
        if (mode == RunMode.AI_REPLY && commandId != null &&
            (commandId.startsWith("momo-sayhi-card-list-") || card != null) && !cardCommandConfirmed
        ) return TargetAppPageReadiness(false, "Greeting card command or fresh target not confirmed", retryable = true)
        val boundChildOwnerConfirmed = window != null && accessibilityGateway.isWindowCurrent(window) &&
            (browseConfirmed || privateSearchConfirmed || cardCommandConfirmed)
        val readiness = pageInspectionComponents.gestureReadinessInspector.inspect(
            root, currentActivity, mode,
            activeAlbumSelectorPermit.get()?.takeIf { it.matchesCommand(commandId) },
            allowLocationReturn = locationWindow && (commandId == null ||
                (browsePage?.pageKind == BrowsePageKind.LOCATION_FEED && browseConfirmed)),
            boundChildOwnerConfirmed = boundChildOwnerConfirmed,
            confirmedSayHiCard = card != null
        )
        // A fresh structural result and the owner proof must still refer to one window.
        if ((boundChildOwnerConfirmed && (window == null || !accessibilityGateway.isWindowCurrent(window))) ||
            (card != null && !accessibilityGateway.isWindowCurrent(card.tree.window))
        ) {
            return TargetAppPageReadiness(false, "Owned child window changed during readiness inspection", retryable = true)
        }
        return readiness
    }

    // One short-lived exact-command capability for media or text, not a task owner.
    private val activeAlbumSelectorPermit = AtomicReference<MomoAlbumGesturePermit?>(null)

    /** Read-only owned-child observation for the existing route coordinator.
     * A dispatched opening may be observed before completion; only completed
     * ownership and a specific pending action can pass the command path. */
    internal fun inspectObservedBrowseCommentReadiness(
        root: AccessibilityNodeInfo, activity: String, mode: RunMode, observedWindow: WindowRef? = null
    ): TargetAppPageReadiness? =
        inspectBrowseCommentReadiness(root, activity, mode, null, observation = true, observedWindow = observedWindow)

    private fun inspectBrowseCommentReadiness(
        root: AccessibilityNodeInfo, activity: String, mode: RunMode,
        commandId: String?, observation: Boolean, observedWindow: WindowRef? = null
    ): TargetAppPageReadiness? {
        // Reserved exact child-action IDs must never fall through to ordinary
        // page readiness, including after the owner or the sheet has disappeared.
        val returnCommand = commandId?.startsWith("accountbrowse-detail-comment-return-") == true
        val childCommand = commandId?.startsWith("accountbrowse-detail-comment-scroll-") == true || returnCommand
        fun blocked(reason: String) = TargetAppPageReadiness(false, reason, retryable = true)
        if (mode != RunMode.ACCOUNT_BROWSE || !isImageBrowserActivity(activity))
            return if (childCommand) blocked("Image comment command outside its page") else null
        val scope = browseCommentScope(commandId, observation)
        if (childCommand && scope == null) return blocked("Image comment command ownership expired")
        val inspector = browseComponents.pageInspector
        // For the ordinary image path, use the root already supplied by the common
        // inspector. A hidden/absent sheet must not trigger a second window lookup.
        val visible = inspector.hasVisibleImageCommentObstruction(root)
        if (!visible && !childCommand) return null
        val window = observedWindow ?: accessibilityGateway.currentGestureWindow()
            ?: return blocked("Image comment window unavailable")
        if (window.activityClass != activity || window.packageName != targetPackage ||
            root.windowId != window.windowId || root.packageName?.toString() != window.packageName ||
            !accessibilityGateway.isWindowCurrent(window)
        ) return blocked("Image comment window changed")
        if (scope == null || scope.comment.request.window != window ||
            observedDialogWindowIdFor(window) != null) return blocked("Image comment sheet has no current action scope")
        // Only this parent visit's exact return command can use the visible owned sheet.
        if (scope.comment.ownsReturn && (observation || returnCommand)) {
            if (visible && !scope.accepts(
                    inspector.readImageCommentStructure(root, scope.comment.request) as? BrowseContentEvidence.Image
                        ?: return blocked("Owned image comment structure unavailable")
                )) return blocked("Owned image comment sheet changed")
            if (returnCommand && pageNavigation.findPageReturnTarget(MomoNavigationController.ReturnSource.IMAGE, window) == null)
                return blocked("Image detail close target unavailable")
            val readiness = pageInspectionComponents.gestureReadinessInspector.inspect(
                root, activity, mode, ownedBrowseCommentSheet = visible
            )
            return if (accessibilityGateway.isWindowCurrent(window) &&
                observedDialogWindowIdFor(window) == null && browseCommentScope(commandId, observation) == scope
            ) readiness else blocked("Image detail return scope changed")
        }
        if (!visible) return blocked("Owned image comment sheet disappeared")
        val evidence = (if (scope.scroll == null)
            inspector.readImageCommentStructure(root, scope.comment.request)
        else inspector.readBrowseContent(root, scope.comment.request)) as? BrowseContentEvidence.Image
            ?: return blocked("Owned image comment structure unavailable")
        if (!scope.accepts(evidence)) return blocked("Owned image comment target not confirmed")
        val readiness = pageInspectionComponents.gestureReadinessInspector.inspect(
            root, activity, mode, ownedBrowseCommentSheet = true
        )
        // No bypass: the existing complete safety scan and independent dialog
        // checks must succeed, then the exact owner and window must still match.
        return if (accessibilityGateway.isWindowCurrent(window) &&
            observedDialogWindowIdFor(window) == null && browseCommentScope(commandId, observation) == scope
        ) readiness else blocked("Image comment action scope changed")
    }

    override fun isDetailActivity(activityClass: String): Boolean =
        activityClass == detailActivityClass

    override fun isImageBrowserActivity(activityClass: String): Boolean =
        activityClass == MomoAppDescriptor.FEED_IMAGE_BROWSER_ACTIVITY_CLASS

    override fun isVideoViewerActivity(activityClass: String): Boolean =
        activityClass == MomoAppDescriptor.FEED_VIDEO_VIEWER_ACTIVITY_CLASS

    override fun supportsTargetPackage(packageName: String): Boolean = packageName == targetPackage

    private fun observedDialogWindowIdFor(window: WindowRef): Int? {
        val observation = latestDialogWindowObservation() ?: return null
        if (observation.windowId < 0 || observation.windowId == window.windowId) return null
        return if (rootAccess.isTargetWindowPresent(observation.windowId) == true) {
            observation.windowId
        } else null
    }

    /** Ephemeral surface evidence only; no route, ownership or business state. */
    private data class TopLevelSurfaceEvidence(
        val greetings: Boolean,
        val dynamicSignature: String?,
        val chat: MomoChatPageInspection?,
        val nearby: NearbyPage?
    ) {
        val privateList: Boolean get() = chat?.pageType == MomoChatPageType.CHAT_LIST
        val matches: Int get() = listOf(greetings, dynamicSignature != null, privateList, nearby is NearbyPage.ListPage).count { it }
    }

    /** Shared read-only scan of one live window; never enters the global task router. */
    private fun inspectTopLevelSurfaceEvidence(
        root: AccessibilityNodeInfo,
        window: WindowRef
    ): TopLevelSurfaceEvidence? {
        if (window.packageName != targetPackage || window.windowId < 0 ||
            !accessibilityGateway.isWindowCurrent(window)
        ) return null
        val greetings = com.freedom.adapters.social.momo.shared.page.MomoReceivedGreetingsSurfaceFingerprint.hasReceivedGreetingsListFingerprint(root, targetPackage)
        val dynamicSignature = browseComponents.pageInspector.inspectMomoFeedReadiness(root).fingerprint?.signature
        // Preserve the dedicated greetings-list inspection boundary.
        val chat = if (greetings) null else chatComponents.pageInspector.inspectRoot(
            root = AccessibilityNodeInfo.obtain(root),
            targetPackage = targetPackage,
            activityClass = window.activityClass
        )
        val nearby = browseComponents.pageInspector.inspectNearbyPage(root, window)
        if (!accessibilityGateway.isWindowCurrent(window)) return null
        return TopLevelSurfaceEvidence(greetings, dynamicSignature, chat, nearby)
    }

    /**
     * Entry observation reuses the existing inspectors on one live target root. No identity
     * transaction, navigation, business checkpoint, gesture or task lease is touched here.
     */
    override fun observeNearbyPage(): NearbyObservation? {
        val observation = rootAccess.withActiveTargetRoot(::observeNearbyRoot) ?: return null
        val eligibleReturn = when (val page = observation.page) {
            is NearbyPage.Profile -> !page.selected
            // The runtime owns the visit's exit decision. Resolve the component
            // read-only for natural, sampled and confirmed scroll-end returns.
            is NearbyPage.Dynamic -> true
            is NearbyPage.ListPage, is NearbyPage.Recovery -> false
        }
        val target = if (eligibleReturn)
            pageNavigation.findPageReturnTarget(MomoNavigationController.ReturnSource.PROFILE, observation.window) else null
        val bounds = if (observation.page is NearbyPage.Recovery) observation.returnBounds else target?.bounds
        return observation.copy(returnBounds = bounds).takeIf {
            accessibilityGateway.isWindowCurrent(observation.window)
        }
    }

    private fun observeNearbyRoot(root: AccessibilityNodeInfo, window: WindowRef): NearbyObservation? {
        if (observedDialogWindowIdFor(window) != null) return null
        val evidence = inspectTopLevelSurfaceEvidence(root, window) ?: return null
        return nearbyObservationFromEvidence(root, window, evidence)
    }

    private fun nearbyObservationFromEvidence(
        root: AccessibilityNodeInfo, window: WindowRef, evidence: TopLevelSurfaceEvidence
    ): NearbyObservation? {
        if (observedDialogWindowIdFor(window) != null ||
            evidence.chat?.pageType == MomoChatPageType.CHAT_DETAIL_CANDIDATE
        ) return null
        val normal = evidence.nearby
        if (normal != null) {
            val expectedMatches = if (normal is NearbyPage.ListPage) 1 else 0
            return NearbyObservation(window, normal).takeIf {
                evidence.matches == expectedMatches && accessibilityGateway.isWindowCurrent(window)
            }
        }
        // Only the exact still-held entry transaction may nominate an unexpected
        // window. Reuse the existing positive browse surface and return-component
        // contracts; do not infer a live/room exit from Activity or geometry alone.
        if (evidence.matches != 0 || evidence.chat == null || !nearbyRecoveryWindowOwner(window)) return null
        val inspector = browseComponents.pageInspector
        val detail = inspector.inspectCurrentDynamicDetailIdentity(root, window.activityClass)
        val source = when {
            detail.identityConfirmed && detail.videoViewer -> NearbyRecoverySource.VIDEO
            detail.identityConfirmed -> NearbyRecoverySource.DETAIL
            inspector.hasLocationFeedFingerprint(root) -> NearbyRecoverySource.LOCATION
            confirmedImageBrowserIdentity(root, window) != null -> NearbyRecoverySource.IMAGE
            else -> null
        }
        val target = source?.let { pageNavigation.findPageReturnTarget(nearbyReturnSource(it), window) }
        return NearbyObservation(window, NearbyPage.Recovery(source, target?.bounds), target?.bounds)
            .takeIf { accessibilityGateway.isWindowCurrent(window) }
    }

    private fun nearbyReturnSource(source: NearbyRecoverySource?): MomoNavigationController.ReturnSource =
        when (source) {
            NearbyRecoverySource.IMAGE -> MomoNavigationController.ReturnSource.IMAGE
            NearbyRecoverySource.DETAIL -> MomoNavigationController.ReturnSource.DETAIL
            NearbyRecoverySource.VIDEO -> MomoNavigationController.ReturnSource.VIDEO
            NearbyRecoverySource.LOCATION -> MomoNavigationController.ReturnSource.LOCATION
            null -> MomoNavigationController.ReturnSource.PROFILE
        }

    /**
     * Common platform executor for a parent's exact visit command. The caller retains
     * ownership, pending-command settlement and destination verification; this method
     * only uses the original physical gesture channel and fresh target evidence.
     */
    internal fun submitPersonalVisitAction(
        action: NearbyAction,
        ownerCurrent: () -> Boolean,
        sourceCurrent: () -> Boolean,
        onResult: (ActionDispatchFact) -> Unit
    ) {
        if (!ownerCurrent() || !accessibilityGateway.isWindowCurrent(action.window)) {
            onResult(ActionDispatchFact.NOT_DISPATCHED)
            return
        }
        if (action.kind == NearbyActionKind.BACK) {
            runCatching { submitNearbyReturn(action, ownerCurrent, sourceCurrent, onResult) }
                .onFailure { if (ownerCurrent()) onResult(ActionDispatchFact.UNKNOWN) }
            return
        }
        val bounds = action.bounds
        val context = gesturePolicy.captureContext(action.window,
            accessibilityGateway.displayMetrics().toGestureCoordinateContext())
        if (bounds == null || bounds.isEmpty || context == null) {
            onResult(ActionDispatchFact.NOT_DISPATCHED)
            return
        }
        val intent = when (action.kind) {
            NearbyActionKind.USER_TAP -> GestureIntent.Tap(bounds, bounds, 90L,
                feedbackIntent = com.freedom.core.accessibility.api.GestureFeedbackIntent.NAVIGATION_ENTRY)
            NearbyActionKind.DYNAMIC_TAB -> GestureIntent.Tap(bounds, bounds, 90L,
                feedbackIntent = com.freedom.core.accessibility.api.GestureFeedbackIntent.NAVIGATION_ENTRY)
            NearbyActionKind.BACK -> return // existing shared return transaction above
            else -> {
                val duration = loadFeedGestureProfile().durationMillis
                if (duration <= 0L) {
                    onResult(ActionDispatchFact.NOT_DISPATCHED)
                    return
                }
                GestureIntent.VerticalSwipe(bounds, VerticalSwipeDirection.UP, duration)
            }
        }
        val receipt = GestureTerminalReceipt(action.id, ownerCurrent)
        val request = GestureIntentRequest(action.id, intent,
            if (action.id.startsWith("personal-visit-")) "个人动态访问" else "附近浏览", context)
        val submission = runCatching {
            gesturePolicy.execute(request, object : GestureExecutionListener {
                override fun isDispatchTargetCurrent(commandId: String): Boolean =
                    receipt.isPending(commandId) && ownerCurrent() &&
                        accessibilityGateway.isWindowCurrent(action.window) && sourceCurrent()

                override fun onResult(result: com.freedom.core.accessibility.gesture.GestureExecutionResult) {
                    if (receipt.claimResult(result)) onResult(result.dispatchFact)
                }
            })
        }.getOrDefault(GestureSubmission.REJECTED)
        if (receipt.claimSubmission(submission)) onResult(submission.dispatchFact)
    }

    internal fun submitNearbyReturn(
        action: NearbyAction,
        ownerCurrent: () -> Boolean,
        sourceCurrent: () -> Boolean,
        onResult: (ActionDispatchFact) -> Unit
    ): GestureSubmission {
        val target = if (action.kind == NearbyActionKind.BACK && ownerCurrent() && sourceCurrent())
            observeNearbyPage()?.takeIf(action::matches)?.returnBounds else null
        if (target == null || target.isEmpty) {
            onResult(ActionDispatchFact.NOT_DISPATCHED)
            return GestureSubmission.DEFERRED_NOT_READY
        }
        return pageNavigation.submitPageReturn(
            MomoNavigationController.ReturnTarget(nearbyReturnSource(action.recoverySource), action.window, target),
            action.id, ownerCurrent, sourceCurrent, onResult
        )
    }

    internal fun inspectUnifiedEntryPage(currentTaskId: String?): Pair<PageFingerprint, Boolean>? =
        rootAccess.withActiveTargetRoot { root, window ->
            val evidence = inspectTopLevelSurfaceEvidence(root, window) ?: return@withActiveTargetRoot null
            val greetings = evidence.greetings
            val dynamic = evidence.dynamicSignature
            val chat = evidence.chat
            val matches = evidence.matches
            val fingerprint = when {
                matches != 1 -> PageFingerprint(targetPackage, window.activityClass, "UNKNOWN", null)
                greetings -> PageFingerprint(
                    targetPackage, window.activityClass, ChatPageKind.NON_CHAT.name,
                    MomoWindowPageFingerprint.windowIdentity(window, targetPackage, "RECEIVED_GREETINGS_LIST")
                )
                dynamic != null -> PageFingerprint(
                    targetPackage, window.activityClass, BrowsePageKind.DYNAMIC_FEED.name,
                    MomoWindowPageFingerprint.create(window, targetPackage, BrowsePageKind.DYNAMIC_FEED.name, dynamic)
                )
                evidence.nearby is NearbyPage.ListPage -> PageFingerprint(
                    targetPackage, window.activityClass, "NEARBY_LIST",
                    MomoWindowPageFingerprint.create(window, targetPackage, "NEARBY_LIST", "selected_tab_pager_list")
                )
                else -> PageFingerprint(targetPackage, window.activityClass, ChatPageKind.CHAT_LIST.name, null)
            }
            // A conflicting or recognized top-level page cannot inherit a previous task's
            // authorization. Only a non-top-level page can retain the existing task,
            // using the same fresh root and existing structural evidence.
            val ownedNestedPage = if (matches == 0 && currentTaskId != null && chat != null) {
                val verified = when (currentTaskId) {
                    "NEARBY_BROWSE" -> nearbyObservationFromEvidence(root, window, evidence)
                        ?.let(nearbyChildOwner) == true
                    "ACCOUNT_BROWSE" -> confirmsAccountBrowseChildRoute(
                        currentTaskId = currentTaskId,
                        recognizedTopLevelMatches = matches,
                        chatPageType = chat.pageType,
                        ownerConfirmed = chat.pageType != MomoChatPageType.CHAT_DETAIL_CANDIDATE &&
                            browsePageOwner(inspectBrowsePage(root, window), null)
                    )
                    "AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS" -> {
                        val profileTransaction = if (currentTaskId == "AI_REPLY_PRIVATE_MESSAGES") {
                            sessionComponents.inboxIdentity.pendingInboxIdentityCapture != null
                        } else {
                            receivedGreetingsWorkflow.hasPendingReceivedGreetingsIdentityNavigation()
                        }
                        // Page structure is not conversation identity. Existing business header,
                        // identity, window and per-operation safety checks are still mandatory.
                        val chatConfirmed = chat.pageType == MomoChatPageType.CHAT_DETAIL_CANDIDATE &&
                            chat.hasStableChatDetailFingerprint
                        val cardConfirmed = currentTaskId == "AI_REPLY_RECEIVED_GREETINGS" &&
                            (receivedGreetingsWorkflow.sayHiNavigationFlowController.isWaitingForCard() ||
                                receivedGreetingsWorkflow.sayHiNavigationFlowController.isWaitingForReceivedList()) &&
                            (receivedGreetingsWorkflow.inspectSayHiCardListTapTarget() as? MomoReceivedGreetingsWorkflow.SayHiCardListTapInspection.Ready)
                                ?.let { it.tree.window == window && accessibilityGateway.isWindowCurrent(window) } == true
                        val privateFollowUp = privateFollowUpController.current()?.takeIf {
                            currentTaskId == "AI_REPLY_PRIVATE_MESSAGES"
                        }
                        if (privateFollowUp != null) {
                            // During the child, another chat is not a continuation of this transaction.
                            // A child popup can coexist with the underlying chat structure.
                            // Reuse its exact active-transaction evidence before classifying a chat.
                            inspectPrivateFollowUpOwnedPage(root, window) ||
                                (chat.pageType == MomoChatPageType.CHAT_DETAIL_CANDIDATE &&
                                    originalPrivateFollowUpChat(privateFollowUp) &&
                                    chat.chatTitleText == privateFollowUp.target.expectedChatTitle)
                        } else chatConfirmed || cardConfirmed || (profileTransaction &&
                            chat.pageType != MomoChatPageType.CHAT_DETAIL_CANDIDATE &&
                            (evidence.nearby?.let { page ->
                                val visit = currentAiPersonalVisit(currentTaskId)
                                if (visit != null) visit.owns(NearbyObservation(window, page), captureOcrTaskLease())
                                else (page as? NearbyPage.Profile)?.selected == false
                            } == true))
                    }
                    else -> false
                }
                verified
            } else false
            if (!accessibilityGateway.isWindowCurrent(window)) return@withActiveTargetRoot null
            fingerprint to ownedNestedPage
        }

    /** One read-only capture path for the unified observer and explicit child failures.
     * No ordinary event sampling, no raw node retention, and no additional scheduler. */
    internal fun captureAnomalyPage(taskId: String, runGeneration: Long, explicitReason: String? = null,
                                    expectedTriggerSequence: Long? = null) {
        val runId = diagnostics.activeRunId() ?: return
        var attemptedWindow: com.freedom.core.accessibility.api.WindowRef? = null
        var triggerSequence: Long? = null
        var attemptAdmitted = false
        fun missing(reason: String) =
            diagnostics.recordPageAnomalyUnavailable(runId, taskId, attemptedWindow, triggerSequence, reason)
        runCatching {
            val window = accessibilityGateway.currentGestureWindow()
            if (window == null) {
                if (explicitReason != null) {
                    triggerSequence = expectedTriggerSequence
                        ?: diagnostics.matchingPageAnomalySequence(runId, taskId, null)
                    missing("NODE_NO_ACTIVE_WINDOW")
                }
                return
            }
            attemptedWindow = window
            triggerSequence = if (expectedTriggerSequence != null)
                diagnostics.matchingPageAnomalySequence(runId, taskId, window, expectedTriggerSequence)
            else diagnostics.matchingPageAnomalySequence(runId, taskId, window)
            if (expectedTriggerSequence != null && triggerSequence != expectedTriggerSequence) {
                // No snapshot can be linked after a window change; only a missing reason
                // may be recorded against the original selected trigger.
                diagnostics.recordPageAnomalyUnavailable(runId, taskId, null, expectedTriggerSequence,
                    "NODE_TRIGGER_CONTEXT_CHANGED_OR_EXPIRED")
                return
            }
            if (window.packageName != targetPackage || window.windowId < 0) {
                if (explicitReason != null) missing("NODE_TARGET_WINDOW_UNCONFIRMED")
                return
            }
            val reason = explicitReason ?: diagnostics.pendingPageAnomaly(window, taskId) ?: return
            if (!diagnostics.claimPageAnomaly(runId)) {
                missing("NODE_CAPTURE_ADMISSION_REJECTED")
                return
            }
            attemptAdmitted = true
            val snapshot = accessibilityGateway.inspectActiveWindow(
                TreeInspectionRequest(maxNodes = AccessibilityTreeLimits.MAX_NODES_PER_SCAN,
                    textCapture = NodeTextCapture.NONE)
            )
            if (snapshot == null) {
                missing("NODE_SNAPSHOT_UNAVAILABLE")
                return
            }
            if (snapshot.window != window || snapshot.windowId != window.windowId ||
                !accessibilityGateway.isWindowCurrent(window) || diagnostics.activeRunId() != runId) {
                missing("NODE_CAPTURE_CONTEXT_CHANGED")
                return
            }
            diagnostics.recordPageAnomaly(runId, taskId, runGeneration, reason, snapshot, triggerSequence)
        }.onFailure {
            if (attemptAdmitted || explicitReason != null) missing("NODE_CAPTURE_EXCEPTION")
        }
    }

    /** Read-only image identity. The execution entry still evaluates gesture and popup safety. */
    private fun confirmedImageBrowserIdentity(root: AccessibilityNodeInfo, window: WindowRef): String? {
        if (!isImageBrowserActivity(window.activityClass) ||
            window.packageName != targetPackage || window.windowId < 0 ||
            !accessibilityGateway.isWindowCurrent(window) ||
            observedDialogWindowIdFor(window) != null ||
            browseComponents.pageInspector.hasMomoHomePageNavigationFingerprint(root)
        ) return null
        if (!pageInspectionComponents.gestureReadinessInspector.hasVisibleContent(root) ||
            !accessibilityGateway.isWindowCurrent(window)) return null
        return MomoWindowPageFingerprint.windowIdentity(window, targetPackage, BrowsePageKind.IMAGE_VIEWER.name)
    }

    override fun inspectPage(): BrowsePageEvidence =
        rootAccess.withActiveTargetRoot { root, window -> inspectBrowsePage(root, window) } ?: BrowsePageEvidence(
        packageName = "",
        activityClass = activityClass(),
        pageKind = BrowsePageKind.UNKNOWN,
        fingerprint = "",
        confidence = 0,
        reason = "当前没有可用的陌陌前台活动窗口",
        windowAvailable = false
    )

    private fun inspectBrowsePage(root: AccessibilityNodeInfo, window: WindowRef): BrowsePageEvidence = run {
        val packageName = safeString { root.packageName?.toString().orEmpty() }
        val activity = window.activityClass
        if (packageName != targetPackage || window.packageName != targetPackage ||
            window.windowId < 0 || !accessibilityGateway.isWindowCurrent(window)
        ) {
            return@run BrowsePageEvidence(
                packageName = packageName,
                activityClass = activity,
                pageKind = BrowsePageKind.UNKNOWN,
                fingerprint = "",
                confidence = 0,
                reason = if (packageName.isBlank()) "当前前台窗口没有可识别的包名"
                    else "当前活动窗口不是已验证的陌陌窗口"
            )
        }

        val readiness = browseComponents.pageInspector.inspectMomoFeedReadiness(root)
        val detail = if (readiness.fingerprint == null) {
            browseComponents.pageInspector.inspectCurrentDynamicDetailIdentity(
                root = root,
                currentActivity = activity
            )
        } else null
        val locationFingerprint = readiness.fingerprint == null && detail?.identityConfirmed != true &&
            browseComponents.pageInspector.hasLocationFeedFingerprint(root)
        val homeFingerprint = if (readiness.fingerprint == null && detail?.identityConfirmed != true && !locationFingerprint) {
            browseComponents.pageInspector.hasMomoHomePageNavigationFingerprint(root)
        } else false
        val imageBrowserIdentity = if (readiness.fingerprint == null &&
            detail?.identityConfirmed != true && !homeFingerprint && !locationFingerprint
        ) confirmedImageBrowserIdentity(root, window) else null
        val fingerprint = when {
            readiness.fingerprint != null -> readiness.fingerprint.signature
            detail?.identityConfirmed == true -> detail.fingerprint.signature
            locationFingerprint -> "momo-location-feed-v1"
            homeFingerprint -> "momo-home-navigation-v1"
            else -> browseComponents.pageInspector.pageFingerprint(root).signature
        }
        val kind = when {
            readiness.fingerprint != null -> BrowsePageKind.DYNAMIC_FEED
            detail?.identityConfirmed == true && detail.videoViewer -> BrowsePageKind.VIDEO_VIEWER
            detail?.identityConfirmed == true -> BrowsePageKind.DETAIL
            locationFingerprint -> BrowsePageKind.LOCATION_FEED
            homeFingerprint -> BrowsePageKind.HOME
            imageBrowserIdentity != null -> BrowsePageKind.IMAGE_VIEWER
            else -> BrowsePageKind.OTHER
        }
        val windowScopedFingerprint = imageBrowserIdentity ?: MomoWindowPageFingerprint.create(
            window = window,
            targetPackage = targetPackage,
            pageKind = kind.name,
            structuralSignature = fingerprint
        ).orEmpty()
        if (!accessibilityGateway.isWindowCurrent(window)) {
            return@run BrowsePageEvidence(
                packageName = packageName, activityClass = activity,
                pageKind = BrowsePageKind.UNKNOWN, fingerprint = "", confidence = 0,
                reason = "页面检查完成前活动窗口身份已变化"
            )
        }
        if (kind in setOf(BrowsePageKind.HOME, BrowsePageKind.DYNAMIC_FEED, BrowsePageKind.DETAIL,
                BrowsePageKind.VIDEO_VIEWER) &&
            windowScopedFingerprint.isNotBlank()
        ) {
            browseComponents.pageIdentityMemory.remember(
                window = window,
                pageKind = kind.name,
                fingerprint = windowScopedFingerprint,
                nowUptimeMs = SystemClock.uptimeMillis()
            )
        } else if (kind == BrowsePageKind.OTHER) {
            val dialogWindowId = observedDialogWindowIdFor(window)
            val popup = if (dialogWindowId == null) browseComponents.popupInspector.inspect(root) else null
            val retained = try {
                when {
                    dialogWindowId != null -> browseComponents.pageIdentityMemory.retainForDialog(
                        window, dialogWindowId, SystemClock.uptimeMillis()
                    )
                    popup != null -> browseComponents.pageIdentityMemory.retainForObstruction(window, SystemClock.uptimeMillis())
                    else -> null
                }
            } finally {
                popup?.let(browseComponents.popupInspector::recycle)
            }
            val retainedKind = when (retained?.pageKind) {
                BrowsePageKind.HOME.name -> BrowsePageKind.HOME
                BrowsePageKind.DYNAMIC_FEED.name -> BrowsePageKind.DYNAMIC_FEED
                BrowsePageKind.DETAIL.name -> BrowsePageKind.DETAIL
                BrowsePageKind.VIDEO_VIEWER.name -> BrowsePageKind.VIDEO_VIEWER
                else -> null
            }
            if (retained != null && retainedKind != null) {
                return@run BrowsePageEvidence(
                    packageName = packageName,
                    activityClass = activity,
                    pageKind = retainedKind,
                    fingerprint = retained.fingerprint,
                    confidence = 35,
                    reason = "页面遮挡（dialogWindowId=${dialogWindowId ?: "same-window-popup"}）；沿用同一窗口代次内最近确认的${retainedKind.name}身份；" +
                        "仅保留页面上下文，不授权点击/滚动/OCR/BACK，等待遮挡消失后重新识别",
                    nodeCount = 0,
                    obstructionEvidence = BrowsePageObstructionEvidence(
                        source = if (dialogWindowId != null)
                            BrowsePageObstructionEvidence.Source.DIALOG_WINDOW
                        else BrowsePageObstructionEvidence.Source.SAME_WINDOW_POPUP,
                        blockingWindowId = dialogWindowId
                    )
                )
            }
        }
        if (windowScopedFingerprint.isBlank()) {
            return@run BrowsePageEvidence(
                packageName = packageName,
                activityClass = activity,
                pageKind = BrowsePageKind.UNKNOWN,
                fingerprint = "",
                confidence = 0,
                reason = "无法建立当前活动窗口的页面身份键"
            )
        }
        projectObservedBrowsePage(
            window = window,
            pageKind = kind,
            fingerprint = windowScopedFingerprint,
            confidence = when (kind) {
                BrowsePageKind.UNKNOWN -> 0
                BrowsePageKind.OTHER -> 20
                BrowsePageKind.HOME -> 85
                BrowsePageKind.DYNAMIC_FEED, BrowsePageKind.DETAIL -> 100
                BrowsePageKind.IMAGE_VIEWER, BrowsePageKind.VIDEO_VIEWER, BrowsePageKind.LOCATION_FEED -> 100
            },
            reason = when (kind) {
                BrowsePageKind.UNKNOWN -> "当前窗口不是目标陌陌窗口"
                BrowsePageKind.DYNAMIC_FEED -> readiness.reason.ifBlank { "已确认动态列表结构指纹" }
                BrowsePageKind.DETAIL, BrowsePageKind.VIDEO_VIEWER -> detail?.reason.orEmpty()
                BrowsePageKind.HOME -> "首页导航结构指纹确认"
                BrowsePageKind.OTHER -> "当前陌陌窗口未匹配已验证的页面结构指纹"
                BrowsePageKind.LOCATION_FEED -> "地点动态结构已确认；非普通详情，仅可按当前访问证据恢复"
                BrowsePageKind.IMAGE_VIEWER -> "图片浏览器与当前窗口可见内容已确认"
            },
            nodeCount = when {
                readiness.fingerprint != null -> readiness.fingerprint.nodeCount
                detail?.identityConfirmed == true -> detail.fingerprint.nodeCount
                else -> 0
            }
        )
    }

    override fun inspectDynamicTab(): DynamicTabEvidence = rootAccess.withActiveTargetRoot { root, window ->
        val tabInspection = browseComponents.pageInspector.inspectDynamicTabRow(root)
        val row = tabInspection.evidence
        val home = browseComponents.pageInspector.inspectHomeBottomNav(root)
        val metrics = context.resources.displayMetrics
        val dynamicTarget = row?.let { evidence ->
            browseComponents.navigationController.findClickableNodeForLabel(
                root = root,
                label = config.page.dynamicTabLabel,
                expectedBounds = evidence.dynamicBounds,
                minCenterY = 0,
                maxCenterY = (metrics.heightPixels * config.page.dynamicTabUpperBandRatio).toInt()
            )
        }
        val homeTarget = home?.let { evidence ->
            browseComponents.navigationController.findClickableHomeTabContainer(
                root = root,
                expectedLabelBounds = evidence.homeBounds,
                minCenterY = (metrics.heightPixels * config.page.homeNavLowerBandRatio).toInt(),
                maxCenterY = metrics.heightPixels
            ) ?: browseComponents.navigationController.findClickableNodeForLabel(
                root = root,
                label = config.page.homeTabLabel,
                expectedBounds = evidence.homeBounds,
                minCenterY = (metrics.heightPixels * config.page.homeNavLowerBandRatio).toInt(),
                maxCenterY = metrics.heightPixels
            )
        }
        try {
            if (!accessibilityGateway.isWindowCurrent(window)) {
                return@withActiveTargetRoot DynamicTabEvidence(
                    bounds = null, targetBounds = null, selected = false, selectionKnown = false,
                    homeTabBounds = null, homeTabTargetBounds = null, homeSelected = false,
                    homeSelectionKnown = false, contentTop = null,
                    reason = "导航控件检查期间窗口已变化；拒绝旧坐标", targetWindow = null
                )
            }
            DynamicTabEvidence(
                bounds = row?.dynamicBounds?.toScreenRect(),
                targetBounds = dynamicTarget?.let {
                    val targetBounds = Rect()
                    runCatching { it.getBoundsInScreen(targetBounds) }
                    targetBounds.toScreenRect()
                },
                selected = row?.dynamicSelected ?: false,
                selectionKnown = row?.selectionKnown ?: false,
                homeTabBounds = home?.homeBounds?.toScreenRect(),
                homeTabTargetBounds = homeTarget?.let {
                    val targetBounds = Rect()
                    runCatching { it.getBoundsInScreen(targetBounds) }
                    targetBounds.toScreenRect()
                },
                homeSelected = home?.homeSelected ?: false,
                homeSelectionKnown = home?.selectionKnown ?: false,
                contentTop = row?.contentTop,
                reason = row?.diagnostic ?: "${tabInspection.reason}; ${home?.diagnostic.orEmpty()}",
                targetWindow = window
            )
        } finally {
            runCatching { dynamicTarget?.recycle() }
            runCatching { homeTarget?.recycle() }
        }
    } ?: DynamicTabEvidence(
        bounds = null,
        targetBounds = null,
        selected = false,
        selectionKnown = false,
        homeTabBounds = null,
        homeTabTargetBounds = null,
        homeSelected = false,
        homeSelectionKnown = false,
        contentTop = null,
        reason = "当前没有可用的陌陌活动窗口",
        targetWindow = null
    )

    override fun inspectPopup(): PopupEvidence? = browseComponents.popupInspector.inspectPopup()

    override fun isSafePopupCloseCurrent(expected: PopupEvidence): Boolean =
        browseComponents.popupInspector.isSafePopupCloseCurrent(expected)

    override fun inspectExternalPopup(): PopupEvidence? = browseComponents.popupInspector.inspectExternalPopup()

    override fun inspectFeed(): FeedEvidence = rootAccess.withActiveTargetRoot { root, window ->
        if (!accessibilityGateway.isWindowCurrent(window)) {
            return@withActiveTargetRoot FeedEvidence(false, "", 0, null, "动态列表快照窗口已过期")
        }
        val blockingDialogWindowId = observedDialogWindowIdFor(window)
        if (blockingDialogWindowId != null) {
            return@withActiveTargetRoot FeedEvidence(
                ready = false,
                fingerprint = "",
                visibleCardCount = 0,
                scrollBounds = null,
                reason = "独立弹窗 windowId=$blockingDialogWindowId 仍存在；保留页面身份但不允许滚动/选卡，等待新快照"
            )
        }
        val readiness = browseComponents.pageInspector.inspectMomoFeedReadiness(root)
        val tab = browseComponents.pageInspector.inspectDynamicTabRow(root).evidence
        val visibleContainer = tab?.let { browseComponents.pageInspector.findVisibleFeedContainer(root, it.contentTop) }
        val scrollContainer = browseComponents.feedGestureController.findScrollableFeedContainer(root)
        try {
            val structuralFingerprint = readiness.fingerprint?.signature.orEmpty()
            val windowScopedFingerprint = if (structuralFingerprint.isNotBlank()) {
                MomoWindowPageFingerprint.create(
                    window = window,
                    targetPackage = targetPackage,
                    pageKind = "DYNAMIC_FEED",
                    structuralSignature = structuralFingerprint
                ).orEmpty()
            } else ""
            FeedEvidence(
                ready = windowScopedFingerprint.isNotBlank() &&
                    accessibilityGateway.isWindowCurrent(window),
                fingerprint = windowScopedFingerprint,
                visibleCardCount = visibleContainer?.let(browseComponents.pageInspector::countVisibleDirectChildren) ?: 0,
                scrollBounds = scrollContainer?.let {
                    val bounds = Rect()
                    runCatching { it.getBoundsInScreen(bounds) }
                    bounds.toScreenRect()
                },
                reason = readiness.reason
            )
        } finally {
            runCatching { visibleContainer?.recycle() }
            runCatching { scrollContainer?.recycle() }
        }
    } ?: FeedEvidence(false, "", 0, null, "当前没有可用的陌陌活动窗口")

    override fun loadFeedGestureProfile(): FeedGestureProfile =
        browseComponents.feedGestureController.loadScrollGestureProfile().let { profile ->
            FeedGestureProfile(durationMillis = profile.durationMs)
        }

    override fun planFeedGesture(profile: FeedGestureProfile): FeedGesturePlan? =
        rootAccess.withActiveTargetRoot { root, window ->
            val target = browseComponents.feedGestureController.resolveFeedGestureTarget(root)
                ?: return@withActiveTargetRoot null
            FeedGesturePlan(
                bounds = target.bounds.toScreenRect(),
                className = target.className,
                profile = profile,
                targetWindow = window
            )
        }

    override fun captureVisibleFeedSnapshot(listOnly: Boolean): String =
        rootAccess.withActiveTargetRoot { root, _ ->
            if (!listOnly) {
                browseComponents.feedGestureController.captureVisibleFeedNodeSnapshot(root)
            } else {
                val list = browseComponents.feedGestureController.findScrollableFeedContainer(root)
                    ?: return@withActiveTargetRoot ""
                try {
                    browseComponents.feedGestureController.captureVisibleFeedNodeSnapshot(list)
                } finally {
                    runCatching { list.recycle() }
                }
            }
        }.orEmpty()

    override fun selectVisibleFeedCard(
        minimumWidthPx: Int,
        minimumHeightPx: Int
    ): FeedSelectionResult = rootAccess.withActiveTargetRoot { root, window ->
        val list = browseComponents.feedGestureController.findScrollableFeedContainer(root)
            ?: return@withActiveTargetRoot FeedSelectionResult(
                null, 0, 0, 0, 0, "未找到可安全滚动的动态列表容器",
                scanIncomplete = true, observationWindow = window
            )
        val sourceFingerprint = browseComponents.pageInspector.pageFingerprint(root).signature
        val sourceSnapshot = try {
            browseComponents.feedGestureController.captureVisibleFeedNodeSnapshot(list)
        } catch (_: Exception) {
            ""
        }
        val selection = try {
            MomoDynamicCardSelector.select(list, minimumWidthPx, minimumHeightPx)
        } finally {
            runCatching { list.recycle() }
        }
        val selectedNode = selection.node
        val candidate = selectedNode?.let { node ->
            try {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                val safe = selection.safeBounds
                if (bounds.isEmpty || safe == null || selection.targetFingerprint.isBlank() ||
                    !bounds.contains(safe.left, safe.top, safe.right, safe.bottom) ||
                    !accessibilityGateway.isWindowCurrent(window)) null else FeedCardCandidate(
                    bounds = bounds.toScreenRect(),
                    fingerprint = selection.targetFingerprint,
                    targetWindow = window,
                    safeTapBounds = safe
                )
            } finally {
                runCatching { node.recycle() }
            }
        }
        FeedSelectionResult(
            candidate = candidate,
            inspectedCount = selection.inspectedCardCount,
            unconfirmedCount = selection.unconfirmedCount,
            incompleteCount = selection.incompleteCount,
            noSafeRegionCount = selection.noSafeRegionCount,
            reason = selection.reason,
            sourceFingerprint = sourceFingerprint,
            sourceSnapshot = sourceSnapshot,
            scanIncomplete = selection.scanIncomplete,
            candidateInvalidated = selectedNode != null && candidate == null,
            observationWindow = window
        )
    } ?: FeedSelectionResult(null, 0, 0, 0, 0, "当前没有可用的陌陌活动窗口",
        scanIncomplete = true)

    /** Read only the image counter; never use it to identify or authorize a page. */
    override fun readImageIndex(expectedFingerprint: String): ImageIndexReadResult =
        runCatching<ImageIndexReadResult> {
            rootAccess.withActiveTargetRoot { root, window ->
                val fingerprint = if (isImageBrowserActivity(window.activityClass))
                    MomoWindowPageFingerprint.windowIdentity(window, targetPackage, BrowsePageKind.IMAGE_VIEWER.name)
                else null
                if (fingerprint == null || fingerprint != expectedFingerprint ||
                    root.packageName?.toString() != targetPackage ||
                    root.windowId != window.windowId || !accessibilityGateway.isWindowCurrent(window)
                ) return@withActiveTargetRoot ImageIndexReadResult.Unavailable(
                    ImageIndexUnavailableReason.WINDOW_NOT_CONFIRMED
                )

                val viewId = "$targetPackage:id/include_feed_tv_index"
                val nodes = root.findAccessibilityNodeInfosByViewId(viewId).orEmpty()
                try {
                    val metrics = context.resources.displayMetrics
                    val bounds = Rect()
                    root.getBoundsInScreen(bounds)
                    if (!bounds.intersect(0, 0, metrics.widthPixels, metrics.heightPixels)) {
                        return@withActiveTargetRoot ImageIndexReadResult.Unavailable(
                            ImageIndexUnavailableReason.WINDOW_NOT_CONFIRMED
                        )
                    }
                    val visible = nodes.filter {
                        val labelBounds = Rect()
                        it.getBoundsInScreen(labelBounds)
                        it.isVisibleToUser && !labelBounds.isEmpty && Rect.intersects(bounds, labelBounds)
                    }
                    if (visible.any {
                            it.viewIdResourceName != viewId ||
                                it.packageName?.toString() != targetPackage ||
                                it.windowId != window.windowId
                        } || !accessibilityGateway.isWindowCurrent(window)
                    ) return@withActiveTargetRoot ImageIndexReadResult.Unavailable(
                        ImageIndexUnavailableReason.WINDOW_NOT_CONFIRMED
                    )
                    val labels = visible.map { it.text?.toString().orEmpty() }
                    if (!accessibilityGateway.isWindowCurrent(window)) {
                        ImageIndexReadResult.Unavailable(ImageIndexUnavailableReason.WINDOW_NOT_CONFIRMED)
                    } else {
                        val result = ImageIndexReadResult.fromVisibleLabels(labels, fingerprint, window)
                        if (!accessibilityGateway.isWindowCurrent(window)) {
                            ImageIndexReadResult.Unavailable(ImageIndexUnavailableReason.WINDOW_NOT_CONFIRMED)
                        } else if (result is ImageIndexReadResult.Confirmed) {
                            result.copy(viewport = bounds.toScreenRect())
                        } else result
                    }
                } finally {
                    nodes.forEach { node -> runCatching { node.recycle() } }
                }
            } ?: ImageIndexReadResult.Unavailable(ImageIndexUnavailableReason.WINDOW_NOT_CONFIRMED)
        }.getOrElse { ImageIndexReadResult.Unavailable(ImageIndexUnavailableReason.NODE_READ_FAILED) }

    override fun hasImageNavigationObstruction(page: BrowsePageEvidence): Boolean {
        // Only a positive, live same-window sheet can obstruct pending image paging.
        // Missing/mismatched observations are handled by existing identity and dispatch gates,
        // not relabelled as a comment obstruction.
        return runCatching {
            rootAccess.withActiveTargetRoot { root, current ->
                current.packageName == page.packageName && current.windowId == page.windowId &&
                    isImageBrowserActivity(current.activityClass) &&
                    accessibilityGateway.isWindowCurrent(current) &&
                    MomoWindowPageFingerprint.windowIdentity(current, targetPackage, BrowsePageKind.IMAGE_VIEWER.name) == page.fingerprint &&
                    browseComponents.pageInspector.hasVisibleImageCommentObstruction(root) &&
                    accessibilityGateway.isWindowCurrent(current)
            } == true
        }.getOrDefault(false)
    }

    override fun readImageCommentStructure(request: BrowseContentRequest): BrowseContentEvidence {
        if (request.pageKind != BrowsePageKind.IMAGE_VIEWER) return BrowseContentEvidence.Unsupported
        val changed = BrowseContentEvidence.Unknown(BrowseContentUnavailable.WINDOW_CHANGED)
        val dialog = BrowseContentEvidence.Unknown(BrowseContentUnavailable.INDEPENDENT_DIALOG)
        return runCatching<BrowseContentEvidence> {
            rootAccess.withActiveTargetRoot { root, window ->
                if (window != request.window || !isImageBrowserActivity(window.activityClass) ||
                    !accessibilityGateway.isWindowCurrent(window) ||
                    MomoWindowPageFingerprint.windowIdentity(window, targetPackage, BrowsePageKind.IMAGE_VIEWER.name) != request.fingerprint
                ) return@withActiveTargetRoot changed
                if (observedDialogWindowIdFor(window) != null) return@withActiveTargetRoot dialog
                val evidence = browseComponents.pageInspector.readImageCommentStructure(root, request)
                when {
                    !accessibilityGateway.isWindowCurrent(window) -> changed
                    observedDialogWindowIdFor(window) != null -> dialog
                    else -> evidence
                }
            } ?: changed
        }.getOrElse { BrowseContentEvidence.Unknown(BrowseContentUnavailable.NODE_READ_FAILED) }
    }

    override fun readBrowseContent(request: BrowseContentRequest): BrowseContentEvidence {
        if (request.pageKind != BrowsePageKind.DETAIL && request.pageKind != BrowsePageKind.IMAGE_VIEWER) {
            return BrowseContentEvidence.Unsupported
        }
        val windowChanged = BrowseContentEvidence.Unknown(BrowseContentUnavailable.WINDOW_CHANGED)
        val evidence = runCatching {
            rootAccess.withActiveTargetRoot { root, window ->
                if (window != request.window || !accessibilityGateway.isWindowCurrent(window)) {
                    return@withActiveTargetRoot windowChanged
                }
                if (root.packageName?.toString() != targetPackage || root.windowId != window.windowId) {
                    return@withActiveTargetRoot windowChanged
                }
                val inspector = browseComponents.pageInspector
                val fingerprint = if (request.pageKind == BrowsePageKind.IMAGE_VIEWER) {
                    if (!isImageBrowserActivity(window.activityClass)) null
                    else MomoWindowPageFingerprint.windowIdentity(window, targetPackage, BrowsePageKind.IMAGE_VIEWER.name)
                } else {
                    browseComponents.pageIdentityMemory.retainForObstruction(window, SystemClock.uptimeMillis())
                        ?.takeIf { it.pageKind == BrowsePageKind.DETAIL.name }?.fingerprint
                }
                if (fingerprint.isNullOrBlank() || fingerprint != request.fingerprint) {
                    return@withActiveTargetRoot BrowseContentEvidence.Unknown(
                        BrowseContentUnavailable.IDENTITY_UNCONFIRMED
                    )
                }
                val evidence = inspector.readBrowseContent(root, request)
                if (accessibilityGateway.isWindowCurrent(window)) evidence else windowChanged
            } ?: windowChanged
        }.getOrElse { BrowseContentEvidence.Unknown(BrowseContentUnavailable.NODE_READ_FAILED) }
        if (evidence is BrowseContentEvidence.Unknown) runCatching {
            val trace = "browse-reading:${request.runGeneration}:${request.visitId}"
            diagnostics.recordInput(RunDiagnosticInput(
                eventType = "BUSINESS_OBSERVATION_LIFECYCLE", level = RunLogLevel.INFO,
                category = RunLogCategory.COLLECTION, component = "MomoSocialAdapter",
                message = "Optional browse content unavailable", taskId = "ACCOUNT_BROWSE",
                traceId = trace, requestId = trace, requestGeneration = request.runGeneration,
                windowId = request.window.windowId, windowGeneration = request.window.generation,
                packageName = request.window.packageName, activityClass = request.window.activityClass,
                result = "BROWSE_CONTENT_UNAVAILABLE", reason = evidence.reason.name,
                inputOriginEvidence = "page=${request.pageKind};visited=${evidence.visitedNodes};elapsedMs=${evidence.elapsedMs}"
            ))
        }
        return evidence
    }

    override fun inspectDetail(expectedFingerprint: String): DetailEvidence =
        rootAccess.withActiveTargetRoot { root, window ->
            if (window.packageName != targetPackage || window.windowId < 0 ||
                !accessibilityGateway.isWindowCurrent(window)
            ) {
                return@withActiveTargetRoot DetailEvidence(
                    false, false, "", "动态详情检查时活动窗口身份已变化"
                )
            }
            val blockingDialogWindowId = observedDialogWindowIdFor(window)
            if (blockingDialogWindowId != null) {
                return@withActiveTargetRoot DetailEvidence(
                    isFeedPage = false,
                    identityConfirmed = false,
                    fingerprint = "",
                    reason = "动态详情仍有独立弹窗 windowId=$blockingDialogWindowId；等待遮挡消失后重新确认"
                )
            }
            val result = browseComponents.pageInspector.inspectCurrentDynamicDetailIdentity(
                root = root,
                currentActivity = window.activityClass
            )
            if (!result.isFeedPage && !result.identityConfirmed) {
                val imageIdentity = confirmedImageBrowserIdentity(root, window)
                if (imageIdentity != null) {
                    return@withActiveTargetRoot DetailEvidence(
                        isFeedPage = false,
                        // Like ordinary detail, fresh evidence can rebind after a window
                        // generation change. The workflow compares two fresh identities
                        // before BACK rather than authorizing from the old fingerprint.
                        identityConfirmed = true,
                        fingerprint = imageIdentity,
                        reason = "图片动态内容；复用现有页面安全检查与当前窗口代次"
                    )
                }
            }
            val scopedFingerprint = MomoWindowPageFingerprint.create(
                window = window,
                targetPackage = targetPackage,
                pageKind = if (result.videoViewer) BrowsePageKind.VIDEO_VIEWER.name else BrowsePageKind.DETAIL.name,
                structuralSignature = result.fingerprint.signature
            ).orEmpty()
            DetailEvidence(
                isFeedPage = result.isFeedPage,
                identityConfirmed = result.identityConfirmed && accessibilityGateway.isWindowCurrent(window),
                fingerprint = scopedFingerprint,
                reason = result.reason,
                nodeCount = result.fingerprint.nodeCount
            )
        } ?: DetailEvidence(false, false, "", "当前没有可用的陌陌活动窗口")

    // ---- ChatPagePort: AIReply sees only generic structure and NodeTarget locators ----

    /**
     * Captures redacted navigation evidence on non-SayHi Momo pages, including the message-home
     * entry and any interception settings page. Candidate controls are never clicked here.
     */
    private fun inspectMomoNavigationEvidenceIfNeeded() {
        val activityHint = activityClass()
        if (receivedGreetingsWorkflow.isReceivedGreetingsListStructureVisible() ||
            activityHint == MomoSayHiPageContract.CARD_ACTIVITY
        ) return
        val now = System.currentTimeMillis()
        if (now - lastMomoNavigationEvidenceAtMs < NAVIGATION_EVIDENCE_INTERVAL_MS) return
        lastMomoNavigationEvidenceAtMs = now
        val tree = accessibilityGateway.inspectActiveWindow(
            TreeInspectionRequest(
                maxNodes = MomoSocialAdapterSettings.NAVIGATION_EVIDENCE_MAX_NODES,
                textCapture = NodeTextCapture.EPHEMERAL
            )
        ) ?: return
        if (tree.window.packageName != targetPackage) return
        recordMomoNavigationEvidence(tree)
    }

    override fun recordMomoNavigationEvidence(
        tree: com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
    ) {
        val metrics = runCatching { accessibilityGateway.displayMetrics() }.getOrNull()
        val evidence = navigationEvidenceInspector.inspect(
            tree = tree,
            screenWidth = metrics?.widthPixels ?: 0,
            screenHeight = metrics?.heightPixels ?: 0
        )
        val signature = evidence.structuralKey()
        if (signature == lastNavigationEvidenceSignature) return
        lastNavigationEvidenceSignature = signature
        onLog(
            "陌陌导航结构取证：Activity=${evidence.activityClass};" +
                "扫描节点=${evidence.visitedNodeCount};截断=${evidence.truncated};" +
                "收到招呼入口候选=${evidence.entryTargets.size};" +
                "入口节点=[${navigationEvidenceInspector.describeNavigationCandidates(evidence.entryTargets, MomoSocialAdapterSettings.MAX_NAVIGATION_EVIDENCE_LOG_ITEMS)}];" +
                "右上角可点击候选=${evidence.topRightActionTargets.size};" +
                "右上角节点=[${navigationEvidenceInspector.describeNavigationCandidates(evidence.topRightActionTargets, MomoSocialAdapterSettings.MAX_NAVIGATION_EVIDENCE_LOG_ITEMS)}];" +
                "拦截相关文本节点=${evidence.toggleLabelNodeCount};" +
                "开关候选=${evidence.toggleTargets.size};" +
                "开关节点=[${navigationEvidenceInspector.describeNavigationCandidates(evidence.toggleTargets, MomoSocialAdapterSettings.MAX_NAVIGATION_EVIDENCE_LOG_ITEMS)}]"
        )
    }

    /** Stores only structural metadata; raw node text remains ephemeral and is never logged. */
    private fun inspectChatActivityReturnSource(
        reason: String,
        expectedWindow: WindowRef? = null
    ): ChatActivityBackInspection? {
        val dialogObservation = latestDialogWindowObservation()
        val inspection = rootAccess.withTargetWindowRoots { windows ->
            if (windows.isEmpty()) return@withTargetWindowRoots null
            val active = windows.firstOrNull { it.active }
                ?: windows.firstOrNull { it.focused }
                ?: run {
                    onLog("ChatActivity BACK 安全检查拒绝：没有可确认的活动/焦点窗口；reason=$reason")
                    return@withTargetWindowRoots null
                }
            if (active.window.packageName != targetPackage || active.window.windowId < 0 ||
                !accessibilityGateway.isWindowCurrent(active.window)
            ) {
                onLog(
                    "ChatActivity BACK 安全检查拒绝：活动窗口身份不匹配；" +
                        "package=${active.window.packageName}；activityHint=${active.window.activityClass}；" +
                        "windowId=${active.window.windowId}；reason=$reason"
                )
                return@withTargetWindowRoots null
            }
            if (com.freedom.adapters.social.momo.shared.page.MomoReceivedGreetingsSurfaceFingerprint.hasReceivedGreetingsListFingerprint(
                    active.root, targetPackage
                )
            ) {
                onLog(
                    "ChatActivity BACK 安全检查拒绝：当前活动根节点已出现收到招呼 listview；" +
                        "页面身份可能尚未同步，禁止从列表页再次返回；reason=$reason"
                )
                return@withTargetWindowRoots null
            }

            val chatFingerprint = chatComponents.pageInspector.inspectRoot(
                root = AccessibilityNodeInfo.obtain(active.root),
                targetPackage = targetPackage,
                activityClass = active.window.activityClass
            )
            if (chatFingerprint.pageType != MomoChatPageType.CHAT_DETAIL_CANDIDATE ||
                !chatFingerprint.hasStableChatDetailFingerprint
            ) {
                onLog(
                    "ChatActivity BACK 安全检查拒绝：当前活动窗口未通过统一聊天详情页指纹；" +
                        "${chatFingerprint.summary()}；reason=$reason"
                )
                return@withTargetWindowRoots null
            }
            onLog(
                "ChatActivity BACK 页面指纹通过：至少一条完整的同窗口聊天详情识别路径已命中，" +
                    "且当前活动窗口/页面代次已独立复核；windowId=${active.window.windowId}；" +
                    "generation=${active.window.generation}；reason=$reason"
            )

            val dialogRoot = dialogObservation?.let { observed ->
                windows.firstOrNull { it.window.windowId == observed.windowId }
            }
            if (dialogObservation != null && dialogRoot == null) {
                val dialogPresent = rootAccess.isTargetWindowPresent(dialogObservation.windowId)
                if (dialogPresent != false) {
                    onLog(
                        "ChatActivity BACK 安全检查拒绝：观察到 dialog.h，但无法取得其当前窗口根节点" +
                            "或证明该窗口已消失；windowId=${dialogObservation.windowId}；reason=$reason"
                    )
                    return@withTargetWindowRoots null
                }
                onLog(
                    "ChatActivity BACK 安全取证[DIALOG_WINDOW_GONE]：" +
                        "observedWindowId=${dialogObservation.windowId}；" +
                        "activeWindowId=${active.window.windowId}；已确认过期弹层窗口消失"
                )
            }

            val rootsToInspect = buildList {
                add(active)
                if (dialogRoot != null && dialogRoot.window.windowId != active.window.windowId) {
                    add(dialogRoot)
                }
            }
            for (candidate in rootsToInspect) {
                val isObservedDialog = dialogObservation?.windowId == candidate.window.windowId
                val inspectionActivity = if (isObservedDialog) {
                    dialogObservation?.className
                } else {
                    candidate.window.activityClass
                }
                val safety = browseComponents.popupInspector.inspectBlockingOverlay(
                    candidate.root,
                    inspectionActivity
                )
                onLog(
                    "ChatActivity BACK 安全取证[WINDOW]：windowId=${candidate.window.windowId}；" +
                        "active=${candidate.active}；focused=${candidate.focused}；" +
                        "root=${if (isObservedDialog) dialogObservation?.className else candidate.window.activityClass}；" +
                        "visited=${safety.visitedNodes}；elapsedMs=${safety.elapsedMs}；" +
                        "complete=${safety.complete}；stopReason=${safety.stopReason ?: "none"}；" +
                        "popupCandidates=${safety.popupCandidateCount}；" +
                        "blocking=${safety.blockingReason?.take(120) ?: "none"}"
                )
                if (!safety.complete || !safety.blockingReason.isNullOrBlank()) {
                    onLog("ChatActivity BACK 安全检查拒绝：窗口扫描不完整或存在阻断弹层；reason=$reason")
                    return@withTargetWindowRoots null
                }
            }
            ChatActivityBackInspection(active.window)
        } ?: return null

        if (expectedWindow != null && (
                inspection.window.packageName != expectedWindow.packageName ||
                    inspection.window.windowId != expectedWindow.windowId ||
                    inspection.window.generation != expectedWindow.generation
                )
        ) {
            onLog(
                "ChatActivity 安全 BACK 拒绝：当前窗口身份与首次 BACK 的来源窗口不一致；" +
                    "expected=${expectedWindow.windowId}/${expectedWindow.generation}；" +
                    "actual=${inspection.window.windowId}/${inspection.window.generation}；reason=$reason"
            )
            return null
        }
        val stillSameDetail = rootAccess.withActiveTargetRoot { root, window ->
            sameMomoWindowGeneration(window, inspection.window) &&
                chatComponents.pageInspector.inspectRoot(
                    root = AccessibilityNodeInfo.obtain(root),
                    targetPackage = targetPackage,
                    activityClass = window.activityClass
                ).let { page ->
                    page.pageType == MomoChatPageType.CHAT_DETAIL_CANDIDATE &&
                        page.hasStableChatDetailFingerprint
                }
        } ?: false
        if (!stillSameDetail || !accessibilityGateway.isWindowCurrent(inspection.window)) {
            onLog("聊天详情结构安全 BACK 拒绝：弹层检查后页面指纹、窗口或页面代次发生变化；reason=$reason")
            return null
        }
        return inspection
    }

    /** The owner keeps its transaction while the real gesture is queued. Only terminal facts
     * cross the port; fresh destination evidence is still required by that owner. */
    override fun submitChatActivityReturn(
        reason: String,
        expectedWindow: WindowRef?,
        commandId: String,
        ownerCurrent: () -> Boolean,
        sourceCurrent: () -> Boolean,
        onResult: (WindowRef?, GlobalActionEvidence) -> Unit
    ) {
        val lease = captureOcrTaskLease()
        fun reject(reasonCode: String) {
            if (ownerCurrent()) onResult(null, NavigationTransactionPolicy.notDispatched(reasonCode))
        }
        fun mayWrite(): Boolean = ownerCurrent() && sourceCurrent() &&
            isAiReplyUiOperationOwned() && isBoundAiReplyUiOperationOwned(lease)
        if (!mayWrite()) {
            reject("CHAT_RETURN_OWNER_UNAVAILABLE")
            return
        }
        val inspection = inspectChatActivityReturnSource(reason, expectedWindow)
        val target = inspection?.let {
            pageNavigation.findPageReturnTarget(MomoNavigationController.ReturnSource.CHAT, it.window)
        }
        if (inspection == null || target == null) {
            reject("CHAT_RETURN_TARGET_UNVERIFIED")
            return
        }
        pageNavigation.submitPageReturn(target, commandId, ownerCurrent, {
            mayWrite() && inspectChatActivityReturnSource(reason, inspection.window) == inspection
        }) { fact ->
            onResult(inspection.window, GlobalActionEvidence(fact, "CHAT_RETURN_GESTURE_${fact.name}"))
        }
    }

    /** The existing greeting visit reserves one return command. The callback retires only
     * that command; neither queue acceptance nor a stale callback can consume a row. */
    private data class ChatActivityBackInspection(
        val window: WindowRef
    )

    /**
     * Dedicated back admission for the verified received-greetings profile flow. It performs a
     * bounded popup-safety inspection of the current profile window and any currently-present
     * dialog.h window, then asks the gateway to revalidate the exact active WindowRef immediately
     * before BACK. A stale dialog event is diagnostic only and never blocks a verified profile.
     */
    internal fun attachAiPersonalVisitNavigation(transition: SelfNavigationTransition) {
        val visit = currentAiPersonalVisit() ?: return
        if (isPersonalVisitTouchActive()) {
            visit.invalidateNavigation()
            return
        }
        visit.attachNavigation(transition, captureOcrTaskLease())
    }

    /** Read-only projection of the active identity owner, never another lease or route authority. */
    override fun currentAiPersonalVisit(taskId: String?): MomoProfileCapture.PersonalVisit? {
        val lease = captureOcrTaskLease() ?: return null
        if (taskId != null && lease.taskId != taskId) return null
        val inbox = sessionComponents.inboxIdentity.pendingInboxIdentityCapture?.takeIf {
            it.profileReadCompleted && it.anchor.taskId == lease.taskId &&
                it.stage in setOf(InboxIdentityCaptureStage.WAITING_PROFILE, InboxIdentityCaptureStage.WAITING_LIST_RETURN) &&
                receivedGreetingsWorkflow.greetingIdentityChildCurrent(it.anchor)
        }?.personalVisit
        val greeting = receivedGreetingsWorkflow.greetingProfile.personalVisit?.takeIf {
            lease.taskId == "AI_REPLY_RECEIVED_GREETINGS" && receivedGreetingsWorkflow.sayHiSelectedGreeting != null &&
                receivedGreetingsWorkflow.greetingProfile.profileReadCompleted &&
                receivedGreetingsWorkflow.sayHiReadOnlyStage in setOf(MomoReceivedGreetingsWorkflow.SayHiReadOnlyStage.WAITING_PROFILE, MomoReceivedGreetingsWorkflow.SayHiReadOnlyStage.PROFILE_BACK_PENDING)
        }
        return listOfNotNull(inbox, greeting).singleOrNull()?.takeIf { it.lease == lease }
    }

    /**
     * Both AI identity parents use the same personal dynamic executor and platform
     * action path as nearby. They retain their original destination observers and
     * identity results. The pending slot is only for the existing visit.
     */
    override fun inspectCurrentChatDetailFingerprint(expectedTitle: String?): Pair<WindowRef, MomoChatPageInspection>? {
        val observed = rootAccess.withActiveTargetRoot { root, window ->
            if (window.packageName != targetPackage || window.windowId < 0 ||
                !accessibilityGateway.isWindowCurrent(window)
            ) {
                return@withActiveTargetRoot null
            }
            val inspection = chatComponents.pageInspector.inspectRoot(
                root = AccessibilityNodeInfo.obtain(root),
                targetPackage = targetPackage,
                activityClass = window.activityClass
            )
            window to inspection
        }
        if (observed == null) {
            if (expectedTitle != null) {
                onLog("AI 联系人身份返回聊天页检查：rootWindow=缺失；chat_user_name=缺失；chatTitleText=为空；message_ed_msgeditor=缺失；message_btn_openemotes=缺失；titleMatch=false")
            }
            return null
        }

        val (window, inspection) = observed
        if (expectedTitle != null) {
            val title = extractChatPeerName(inspection.chatTitleText)
            val expected = normalizeIdentityDisplayName(expectedTitle)
            onLog(
                "AI 联系人身份返回聊天页检查：" +
                    "rootWindow=${if (accessibilityGateway.isWindowCurrent(window)) "当前" else "非当前"}；" +
                    "chat_user_name=${if (inspection.hasChatTitleAnchor) "存在" else "缺失"}；" +
                    "chatTitleText=${if (title.isNotBlank()) "非空" else "为空"}；" +
                    "message_ed_msgeditor=${if (inspection.hasMessageComposerAnchor) "存在" else "缺失"}；" +
                    "message_btn_openemotes=${if (inspection.hasMessageEmotesAnchor) "存在" else "缺失"}；" +
                    "titleMatch=${title.isNotBlank() && expected.isNotBlank() && title == expected}"
            )
        }
        if (window.windowId < 0 ||
            !accessibilityGateway.isWindowCurrent(window) ||
            inspection.pageType != MomoChatPageType.CHAT_DETAIL_CANDIDATE ||
            !inspection.hasStableChatDetailFingerprint ||
            inspection.chatTitleText.isNullOrBlank()
        ) {
            return null
        }
        return observed
    }


    override fun supportsVerifiedMessageWorkAreaNavigation(): Boolean = true

    override fun ensureMessageWorkArea(): Boolean = ensureMessageWorkArea { }

    override fun ensureMessageWorkArea(
        onGestureOutcome: (MessageWorkAreaNavigationOutcome) -> Unit
    ): Boolean {
        fun captureSnapshot(
            expectedWindow: WindowRef? = null,
            expectedWindowId: Int? = null
        ): AccessibilityTreeSnapshot? {
            val tree = accessibilityGateway.inspectActiveWindow(
                TreeInspectionRequest(maxNodes = MomoSocialAdapterSettings.NAVIGATION_EVIDENCE_MAX_NODES, textCapture = NodeTextCapture.NONE)
            ) ?: return null
            if (tree.truncated || tree.window.packageName != targetPackage ||
                tree.window.windowId < 0 || tree.windowId != tree.window.windowId ||
                !accessibilityGateway.isWindowCurrent(tree.window)
            ) return null
            if (expectedWindow != null && tree.window != expectedWindow) return null
            if (expectedWindowId != null && tree.windowId != expectedWindowId) return null
            return tree
        }

        // First accept any complete, page-local message-workspace fingerprint. This allows the
        // top Message tab or appbar actions + session list to confirm the workspace when a popup
        // temporarily hides the bottom navigation locator. No tap is authorized by this proof.
        val firstPage = captureSnapshot() ?: run {
            onLog("消息工作区域等待：当前活动窗口快照暂不可用；保留启动导航意图并重新采集")
            return false
        }
        if (MomoMessageTabAnchorResolver.isMessageWorkArea(firstPage.nodes, targetPackage)) {
            val secondPage = captureSnapshot(firstPage.window, firstPage.windowId)
            if (secondPage != null &&
                MomoMessageTabAnchorResolver.isMessageWorkArea(secondPage.nodes, targetPackage) &&
                accessibilityGateway.isWindowCurrent(secondPage.window)
            ) {
                onLog(
                    "消息工作区域[ALTERNATIVE_FINGERPRINT_CONFIRMED]：同一窗口两份新鲜快照中，" +
                        "同页独立指纹路径成立；不要求底部导航定位器同时可见"
                )
                return true
            }
            onLog("消息工作区域等待：页面身份路径在连续快照间暂未稳定；保留导航意图后重试")
            return false
        }

        fun captureTarget(
            expectedWindow: WindowRef? = null,
            expectedWindowId: Int? = null
        ): Pair<AccessibilityTreeSnapshot, MomoMessageTabAnchor>? {
            val tree = captureSnapshot(expectedWindow, expectedWindowId) ?: return null
            val anchor = MomoMessageTabAnchorResolver.resolve(tree.nodes, targetPackage) ?: return null
            return tree to anchor
        }

        val first = captureTarget() ?: run {
            onLog(
                "消息工作区域入口等待：既未确认消息工作区备用指纹，也暂时无法定位底部消息标签；" +
                    "等待遮挡消失后重新扫描，不执行猜测性点击"
            )
            return false
        }
        val latest = captureTarget(first.first.window, first.first.windowId) ?: run {
            onLog("消息工作区域入口等待：点击前第二份快照暂不可用；保留导航意图并重试")
            return false
        }
        val firstAnchor = first.second
        val latestAnchor = latest.second
        if (latestAnchor.clickableTab.path != firstAnchor.clickableTab.path ||
            latestAnchor.clickableTab.bounds != firstAnchor.clickableTab.bounds ||
            latestAnchor.bubble.path != firstAnchor.bubble.path ||
            latestAnchor.bubble.bounds != firstAnchor.bubble.bounds ||
            latestAnchor.isSelected != firstAnchor.isSelected ||
            !accessibilityGateway.isWindowCurrent(latest.first.window)
        ) {
            onLog("消息工作区域入口等待：两次新鲜快照中的消息标签层级、状态或边界发生变化；丢弃旧坐标并重试")
            return false
        }
        if (latestAnchor.isSelected) {
            if (!MomoMessageTabAnchorResolver.isMessageWorkArea(latest.first.nodes, targetPackage)) {
                onLog("消息工作区域入口等待：底部消息导航已选中，但消息工作区备用指纹尚未确认")
                return false
            }
            onLog("消息工作区域入口[STRUCTURE_CONFIRMED]：底部消息标签与消息会话区域结构已在同一快照中确认")
            return true
        }

        val executionContext = gesturePolicy.captureContext(latest.first.window) ?: run {
            onLog("消息工作区域入口等待：窗口或显示坐标上下文已变化；拒绝使用旧坐标并重新扫描")
            return false
        }
        val request = GestureIntentRequest(
            id = "momo-message-work-area-${System.nanoTime()}",
            intent = GestureIntent.Tap(
                preferredBounds = latestAnchor.bubble.bounds,
                targetBounds = latestAnchor.clickableTab.bounds,
                durationMs = MomoSocialAdapterSettings.NAVIGATION_TAP_DURATION_MS,
                feedbackIntent = com.freedom.core.accessibility.api.GestureFeedbackIntent.NAVIGATION_TAB
            ),
            description = "Tap verified Momo message tab using its bottom-navigation hierarchy",
            executionContext = executionContext
        )
        val submission = gesturePolicy.execute(request, GestureExecutionListener { result ->
            onGestureOutcome(
                when (result.status) {
                    GestureExecutionStatus.COMPLETED -> MessageWorkAreaNavigationOutcome.COMPLETED
                    GestureExecutionStatus.DEFERRED -> MessageWorkAreaNavigationOutcome.DEFERRED_NOT_DISPATCHED
                    else -> MessageWorkAreaNavigationOutcome.UNCONFIRMED
                }
            )
            onLog(
                if (result.status == GestureExecutionStatus.COMPLETED) {
                    "消息工作区域入口：消息标签手势完成；等待新鲜页面指纹确认"
                } else {
                    "消息工作区域入口：手势未完成；status=${result.status}；reason=${result.reason}"
                }
            )
        })
        if (submission == GestureSubmission.DEFERRED_NOT_READY) {
            onLog("消息工作区域入口[DEFERRED_NOT_READY]：页面暂不可操作；未点击、不消耗导航尝试，保留意图并等待下一份新快照")
            return false
        }
        if (submission != GestureSubmission.ACCEPTED) {
            onLog("消息工作区域入口：统一手势协调器未接受点击；submission=$submission；保留导航意图")
            return false
        }
        onLog("消息工作区域入口：已提交经过双快照验证的消息标签导航；等待新鲜页面指纹确认")
        return true
    }

    private val draftTransaction = MomoDraftTransactionController(
        rootAccess = rootAccess,
        targetPackage = targetPackage,
        activityClass = activityClass,
        onLog = onLog,
        gesturePolicy = gesturePolicy,
        isAiReplyUiOperationOwned = isAiReplyUiOperationOwned,
        isBoundAiReplyUiOperationOwned = isBoundAiReplyUiOperationOwned,
        sendTapDurationMs = SEND_TAP_DURATION_MS,
        submitBoundSend = ::submitBoundTextSend
    )

    /** Same single command capability used by media actions; no second send owner. */
    private fun submitBoundTextSend(
        request: GestureIntentRequest, target: ChatDraftInputTarget, targetStillCurrent: () -> Boolean,
        onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit
    ): GestureSubmission {
        val lease = target.taskLease ?: return GestureSubmission.DEFERRED_NOT_READY
        val window = target.nodeTarget.window
        fun ownsWrite(): Boolean = isAiReplyUiOperationOwned() &&
            isBoundAiReplyUiOperationOwned(lease) && captureOcrTaskLease() == lease
        if (window.windowId < 0 || window.packageName != targetPackage ||
            request.executionContext.targetWindow != window || request.executionContext.taskLease != lease ||
            !ownsWrite() || accessibilityGateway.currentGestureWindow() != window
        ) return GestureSubmission.DEFERRED_NOT_READY
        val permit = MomoAlbumGesturePermit(
            transactionId = request.id, expectedWindow = window,
            currentWindow = accessibilityGateway::currentGestureWindow,
            ownsTransaction = ::ownsWrite, commandId = request.id,
            targetStillCurrent = targetStillCurrent, transactionChildAction = true,
            textSendLease = lease
        )
        if (!activeAlbumSelectorPermit.compareAndSet(null, permit))
            return GestureSubmission.DEFERRED_NOT_READY
        val submission = runCatching {
            gesturePolicy.execute(request, object : GestureExecutionListener {
                override fun isDispatchTargetCurrent(commandId: String): Boolean =
                    activeAlbumSelectorPermit.get() === permit && permit.matchesCommand(commandId) &&
                        ownsWrite() && permit.matchesWindow(accessibilityGateway.currentGestureWindow()) &&
                        permit.confirmsCurrentTarget()

                override fun onResult(result: com.freedom.core.accessibility.gesture.GestureExecutionResult) {
                    if (!permit.matchesCommand(result.commandId) ||
                        !activeAlbumSelectorPermit.compareAndSet(permit, null)) return
                    // Diagnostic capture does not own the business terminal callback.
                    if (result.status == GestureExecutionStatus.DEFERRED) runCatching {
                        recordTextSendDispatchBlocked(permit, result.commandId, "GESTURE_NOT_DISPATCHED")
                    }
                    onGestureResult(result)
                }
            })
        }.getOrDefault(GestureSubmission.REJECTED)
        if (submission != GestureSubmission.ACCEPTED) {
            activeAlbumSelectorPermit.compareAndSet(permit, null)
            if (submission == GestureSubmission.DEFERRED_NOT_READY) runCatching {
                recordTextSendDispatchBlocked(permit, request.id, "GESTURE_NOT_DISPATCHED")
            }
        }
        return submission
    }

    /** Actual readiness rejection, before the dispatcher returns DEFERRED. */
    internal fun onBoundTextSendReadinessRejected(commandId: String, readiness: com.freedom.core.runtime.TargetAppReadinessSnapshot) {
        val permit = activeAlbumSelectorPermit.get()?.takeIf {
            it.textSendLease != null && it.matchesCommand(commandId)
        } ?: return
        recordTextSendDispatchBlocked(permit, commandId,
            if (readiness.activityClass.isBlank()) "SEND_ACTIVITY_OR_TARGET_NOT_CONFIRMED"
            else "SEND_PAGE_NOT_READY")
    }

    /** Unified exact-trigger ingress: a missing Activity is physical evidence only,
     * never invented from the node tree or used to authorize another command. */
    private fun recordTextSendDispatchBlocked(permit: MomoAlbumGesturePermit, commandId: String, reason: String) {
        val lease = permit.textSendLease ?: return
        val runId = diagnostics.activeRunId() ?: return
        if (!permit.matchesCommand(commandId) || captureOcrTaskLease() != lease ||
            !permit.claimTextSendFault()) return
        val window = accessibilityGateway.currentGestureWindow()?.takeIf {
            permit.matchesWindow(it) && it.windowId >= 0 && it.packageName == targetPackage &&
                captureOcrTaskLease() == lease && diagnostics.activeRunId() == runId
        }
        if (captureOcrTaskLease() != lease || diagnostics.activeRunId() != runId) return
        val sequence = diagnostics.recordPageAnomalyTrigger(runId, RunDiagnosticInput(
            eventType = "TEXT_SEND_DISPATCH_BLOCKED",
            level = RunLogLevel.WARN, category = RunLogCategory.GESTURE,
            component = "AiTextSendAdmission", message = "Text send command was not dispatched",
            taskId = lease.taskId, traceId = commandId, actionId = commandId,
            requestGeneration = lease.runGeneration, result = "NOT_DISPATCHED", reason = reason,
            windowId = window?.windowId, packageName = window?.packageName,
            activityClass = window?.activityClass, pageGeneration = window?.generation,
            windowGeneration = window?.generation, inputOrigin = "TEXT_SEND_ADMISSION",
            inputOriginEvidence = if (window != null) "LIVE_WINDOW_AT_TRIGGER_INGRESS" else null,
            evidenceMissingReason = if (window == null) "TRIGGER_WINDOW_NOT_CURRENT" else null
        ))
        if (sequence != null && window != null && captureOcrTaskLease() == lease)
            captureAnomalyPage(lease.taskId, lease.runGeneration,
                "TEXT_SEND_DISPATCH_BLOCKED:$reason", expectedTriggerSequence = sequence)
    }

    override fun writeDraft(target: ChatDraftInputTarget, expectedText: String, text: String): ChatDraftInputResult =
        draftTransaction.writeDraft(target, expectedText, text)

    override fun verifyDraft(target: ChatDraftInputTarget, text: String): ChatDraftInputResult =
        draftTransaction.verifyDraft(target, text)

    /** The parent chat already holds the lease. Locate only the current image-entry control. */
    internal fun openImageAlbum(
        target: ChatDraftInputTarget,
        transactionId: String,
        ownsTransaction: () -> Boolean,
        onGestureResult: (GestureExecutionStatus) -> Unit
    ): GestureSubmission {
        val window = accessibilityGateway.currentGestureWindow() ?: return GestureSubmission.DEFERRED_NOT_READY
        val original = target.nodeTarget.window
        if (window.packageName != original.packageName || window.windowId != original.windowId ||
            window.generation < original.generation) return GestureSubmission.DEFERRED_NOT_READY
        return submitVerifiedAlbumTap(
            target, window, transactionId, ownsTransaction, "image-entry",
            resolve = { root, _ ->
                chatComponents.pageInspector.inspectImageEntry(AccessibilityNodeInfo.obtain(root), targetPackage)
            },
            boundsOf = { ScreenRect(it.left, it.top, it.right, it.bottom) },
            onGestureResult = onGestureResult
        )
    }

    /** M02.4-B.2: submit one selector tap, then the caller observes directory arrival. */
    internal fun openImageAlbumDirectory(
        target: ChatDraftInputTarget,
        albumWindow: WindowRef,
        transactionId: String,
        ownsTransaction: () -> Boolean,
        onGestureResult: (GestureExecutionStatus) -> Unit
    ): GestureSubmission = submitVerifiedAlbumTap(
        target, albumWindow, transactionId, ownsTransaction, "selector",
        resolve = { root, _ -> MomoAlbumSelectorInspector.inspect(root, targetPackage) },
        boundsOf = { ScreenRect(it.left, it.top, it.right, it.bottom) },
        onGestureResult = onGestureResult
    )

    internal val pageNavigation: MomoNavigationController
        get() = browseComponents.navigationController

    private fun freshMediaSnapshot(expectedWindow: WindowRef? = null): AccessibilityTreeSnapshot? {
        val window = accessibilityGateway.currentGestureWindow() ?: return null
        if (window.packageName != targetPackage || window.windowId < 0 ||
            (expectedWindow != null && window != expectedWindow)) return null
        val snapshot = accessibilityGateway.inspectActiveWindow(
            TreeInspectionRequest(
                maxNodes = MomoSocialAdapterSettings.NAVIGATION_EVIDENCE_MAX_NODES,
                textCapture = NodeTextCapture.EPHEMERAL
            )
        ) ?: return null
        return snapshot.takeIf {
            it.window == window && !it.truncated && !it.timeBudgetExceeded &&
                accessibilityGateway.currentGestureWindow() == window
        }
    }

    /** Read-only dropdown evidence while the page router is resolving the window change. */
    internal fun inspectImageAlbumDirectory(albumWindow: WindowRef): Boolean {
        val snapshot = freshMediaSnapshot() ?: return false
        return isAlbumDirectoryArrival(albumWindow, snapshot) &&
            MomoAlbumDirectoryInspector.resolveFreedomName(snapshot, targetPackage) != null
    }

    private fun isAlbumDirectoryArrival(albumWindow: WindowRef, snapshot: AccessibilityTreeSnapshot): Boolean =
        MomoAlbumDirectoryInspector.isNewDirectoryWindow(albumWindow, snapshot.window, targetPackage)

    /** M02.5: unique directory name, with the name's own safe bounds. */
    internal fun inspectFreedomDirectory(albumWindow: WindowRef): MomoFreedomDirectoryTarget? {
        val snapshot = freshMediaSnapshot() ?: return null
        if (!isAlbumDirectoryArrival(albumWindow, snapshot)) return null
        return MomoAlbumDirectoryInspector.resolveFreedomName(snapshot, targetPackage)
    }

    /** M02.6: click only the name; caller must observe the Freedom title before selecting. */
    internal fun openFreedomAlbum(
        target: ChatDraftInputTarget,
        albumWindow: WindowRef,
        transactionId: String,
        ownsTransaction: () -> Boolean,
        onGestureResult: (GestureExecutionStatus) -> Unit
    ): GestureSubmission {
        val directory = inspectFreedomDirectory(albumWindow) ?: return GestureSubmission.DEFERRED_NOT_READY
        return submitVerifiedAlbumTap(
            target, directory.window, transactionId, ownsTransaction, "freedom-name",
            resolve = { _, window ->
                freshMediaSnapshot(window)?.takeIf { isAlbumDirectoryArrival(albumWindow, it) }
                    ?.let { MomoAlbumDirectoryInspector.resolveFreedomName(it, targetPackage) }
            },
            boundsOf = { it.nameBounds },
            onGestureResult = onGestureResult
        )
    }

    /** The selected Freedom album only needs its current select control. */
    internal fun selectFreedomImage(
        target: ChatDraftInputTarget,
        albumWindow: WindowRef,
        transactionId: String,
        ownsTransaction: () -> Boolean,
        requireZeroSelection: Boolean,
        onGestureResult: (GestureExecutionStatus) -> Unit
    ): GestureSubmission = submitVerifiedAlbumTap(
        target, albumWindow, transactionId, ownsTransaction, "select-image",
        resolve = { _, window ->
            freshMediaSnapshot(window)?.let {
                if (requireZeroSelection) MomoFreedomAlbumInspector.ownedUnselectedTarget(it, targetPackage)
                else MomoFreedomAlbumInspector.ownedSelectionTarget(it, targetPackage)
            }
        },
        boundsOf = { it.second },
        onGestureResult = onGestureResult
    )

    /** The current finish control itself proves one selection. Baseline absence never blocks send. */
    internal fun sendFreedomImage(
        target: ChatDraftInputTarget,
        albumWindow: WindowRef,
        transactionId: String,
        ownsTransaction: () -> Boolean,
        baseline: MomoImageSendBaseline?,
        onDispatched: (MomoImageSendAttempt) -> Unit,
        onGestureResult: (GestureExecutionStatus) -> Unit
    ): GestureSubmission {
        val verifiedBaseline = baseline?.takeIf { it.belongsTo(target, transactionId) }
        return submitVerifiedAlbumTap(
            target, albumWindow, transactionId, ownsTransaction, "send-image",
            resolve = { _, window ->
                freshMediaSnapshot(window)?.let { MomoFreedomAlbumInspector.ownedSendTarget(it, targetPackage) }
            },
            boundsOf = { it.bounds },
            onPlatformDispatched = { commandId, atUptimeMs ->
                onDispatched(MomoImageSendAttempt(verifiedBaseline, commandId, atUptimeMs))
            },
            onGestureResult = onGestureResult
        )
    }

    /**
     * All album actions share the already audited request-scoped permit and GestureApi.
     * Each call is a single action; the caller owns stage progression and result reconciliation.
     */
    private fun <T : Any> submitVerifiedAlbumTap(
        target: ChatDraftInputTarget,
        expectedWindow: WindowRef,
        transactionId: String,
        ownsTransaction: () -> Boolean,
        action: String,
        resolve: (AccessibilityNodeInfo, WindowRef) -> T?,
        boundsOf: (T) -> ScreenRect,
        onPlatformDispatched: (String, Long) -> Unit = { _, _ -> },
        admissionStatus: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> GestureExecutionStatus = { it.status },
        onGestureResult: (GestureExecutionStatus) -> Unit
    ): GestureSubmission {
        val lease = target.taskLease ?: return GestureSubmission.DEFERRED_NOT_READY
        fun ownsWrite(): Boolean = runCatching {
            ownsTransaction() && isAiReplyUiOperationOwned() && isBoundAiReplyUiOperationOwned(lease)
        }.getOrDefault(false)
        // All media steps belong to the admitted parent chat, including child windows without
        // a new Activity. The exact command, live target and parent lease remain mandatory.
        if (transactionId.isBlank() || target.packageName != targetPackage ||
            expectedWindow.packageName != targetPackage || expectedWindow.windowId < 0 ||
            !ownsWrite()
        ) return GestureSubmission.DEFERRED_NOT_READY
        return rootAccess.withActiveTargetRoot { root, window ->
            if (window != expectedWindow || accessibilityGateway.currentGestureWindow() != window) {
                return@withActiveTargetRoot GestureSubmission.DEFERRED_NOT_READY
            }
            val evidence = resolve(root, window) ?: return@withActiveTargetRoot GestureSubmission.DEFERRED_NOT_READY
            val bounds = boundsOf(evidence)
            val executionContext = gesturePolicy.captureContext(window)
                ?: return@withActiveTargetRoot GestureSubmission.DEFERRED_NOT_READY
            if (bounds.isEmpty || executionContext.taskLease != lease ||
                executionContext.targetWindow != window || !ownsWrite()) {
                return@withActiveTargetRoot GestureSubmission.DEFERRED_NOT_READY
            }
            fun targetStillCurrent(): Boolean =
                ownsWrite() && rootAccess.withActiveTargetRoot { freshRoot, freshWindow ->
                    freshWindow == window && accessibilityGateway.currentGestureWindow() == window &&
                        resolve(freshRoot, freshWindow) == evidence &&
                        accessibilityGateway.currentGestureWindow() == window
                } == true
            val commandId = "momo-album-$action-${System.nanoTime()}"
            val permit = MomoAlbumGesturePermit(
                transactionId = transactionId,
                expectedWindow = window,
                currentWindow = accessibilityGateway::currentGestureWindow,
                ownsTransaction = ::ownsWrite,
                commandId = commandId,
                targetStillCurrent = ::targetStillCurrent,
                transactionChildAction = true
            )
            if (!activeAlbumSelectorPermit.compareAndSet(null, permit)) {
                return@withActiveTargetRoot GestureSubmission.DEFERRED_NOT_READY
            }
            val submission = runCatching {
                if (!inspectGesturePageReadiness(root, window.activityClass, RunMode.AI_REPLY, commandId).ready ||
                    !ownsWrite() || accessibilityGateway.currentGestureWindow() != window
                ) GestureSubmission.DEFERRED_NOT_READY
                else gesturePolicy.execute(
                    GestureIntentRequest(
                        id = commandId,
                        intent = GestureIntent.Tap(
                            preferredBounds = bounds, targetBounds = bounds,
                            durationMs = SEND_TAP_DURATION_MS,
                            feedbackIntent = if (action == "select-image" || action == "interception-switch")
                                com.freedom.core.accessibility.api.GestureFeedbackIntent.STANDARD
                            else com.freedom.core.accessibility.api.GestureFeedbackIntent.NAVIGATION_ENTRY
                        ),
                        description = "Verified Momo album $action",
                        executionContext = executionContext
                    ),
                    object : GestureExecutionListener {
                        override fun isDispatchTargetCurrent(commandId: String): Boolean =
                            activeAlbumSelectorPermit.get() === permit && permit.matchesCommand(commandId) &&
                                permit.confirmsCurrentTarget()

                        override fun onDispatched(commandId: String, dispatchedAtUptimeMs: Long) {
                            if (activeAlbumSelectorPermit.get() === permit && permit.matchesCommand(commandId) && ownsWrite()) {
                                onPlatformDispatched(commandId, dispatchedAtUptimeMs)
                            }
                        }

                        override fun onResult(result: com.freedom.core.accessibility.gesture.GestureExecutionResult) {
                            if (!permit.matchesCommand(result.commandId) ||
                                !activeAlbumSelectorPermit.compareAndSet(permit, null)) return
                            if (runCatching(ownsTransaction).getOrDefault(false)) onGestureResult(admissionStatus(result))
                        }
                    }
                )
            }.getOrDefault(GestureSubmission.REJECTED)
            if (submission != GestureSubmission.ACCEPTED) {
                activeAlbumSelectorPermit.compareAndSet(permit, null)
            }
            onLog("MEDIA_ALBUM_ACTION action=$action;submission=$submission;windowId=${window.windowId}" +
                if (action == "freedom-name")
                    ";generation=${window.generation};bounds=$bounds;display=${executionContext.coordinateContext.widthPixels}x${executionContext.coordinateContext.heightPixels}"
                else "")
            submission
        } ?: GestureSubmission.DEFERRED_NOT_READY
    }

    /** Capture the original chat's append boundary BEFORE opening the album. No raw message content is retained. */
    internal fun captureImageSendBaseline(
        target: ChatDraftInputTarget,
        transactionId: String,
        ownsTransaction: () -> Boolean
    ): MomoImageSendBaseline? {
        if (target.taskLease == null || transactionId.isBlank() ||
            !runCatching(ownsTransaction).getOrDefault(false) ||
            !isBoundAiReplyUiOperationOwned(target.taskLease)
        ) return null
        val snapshot = freshMediaSnapshot(target.nodeTarget.window) ?: return null
        return MomoImageSendEvidenceInspector.baseline(snapshot, target, transactionId)?.also { baseline ->
            onLog("MEDIA_IMAGE_SEND_BASELINE rowCount=${baseline.rowCount};appendStart=${baseline.appendStart};" +
                "precedingEvidence=${baseline.precedingMessage != null}")
        }
    }

    /**
     * Re-read the exact original conversation and appended outgoing image.
     * Recognized node states are sufficient; legacy non-clickable status color remains
     * a supplemental positive-success proof. No mutation is performed here.
     */
    internal fun inspectImageSendResult(
        attempt: MomoImageSendAttempt,
        target: ChatDraftInputTarget,
        transactionId: String,
        ownsTransaction: () -> Boolean,
        onResult: (MomoImageSendResult) -> Unit
    ) {
        val baseline = attempt.baseline
        if (baseline == null) {
            if (runCatching(ownsTransaction).getOrDefault(false)) onResult(MomoImageSendResult.UNKNOWN)
            return
        }
        fun current(): Boolean = attempt.commandId.startsWith("momo-album-send-image-") &&
            attempt.dispatchedAtUptimeMs >= 0L && baseline.belongsTo(target, transactionId) &&
            runCatching(ownsTransaction).getOrDefault(false)
        if (!current()) return
        val snapshot = freshMediaSnapshot()
        var rejection = "UNKNOWN_IMAGE_PAGE_NOT_CONFIRMED"
        val proof = snapshot?.let { MomoImageSendEvidenceInspector.newImage(it, baseline, target) { reason ->
            rejection = reason
        } }
        if (proof == null) {
            if (current()) {
                onLog("MEDIA_IMAGE_SEND_VERIFY result=UNKNOWN;reason=$rejection;appendStart=${baseline.appendStart}")
                onResult(MomoImageSendResult.UNKNOWN)
            }
            return
        }
        if (proof.nodeResult != MomoImageSendResult.UNKNOWN) {
            if (current() && accessibilityGateway.currentGestureWindow() == proof.window) {
                onLog("MEDIA_IMAGE_SEND_EVIDENCE result=${proof.nodeResult};source=NODE;windowId=${proof.window.windowId};" +
                    "rowIndex=${proof.rowIndex};rowCount=${proof.rowCount};appendStart=${baseline.appendStart}")
                onResult(proof.nodeResult)
            } else if (current()) {
                onLog("MEDIA_IMAGE_SEND_VERIFY result=UNKNOWN;reason=UNKNOWN_IMAGE_WINDOW_CHANGED")
                onResult(MomoImageSendResult.UNKNOWN)
            }
            return
        }
        val capture = screenshotCapture
        if (capture == null || proof.statusClickable) {
            // Legacy visual evidence may confirm a non-clickable success, but can never authorize resend.
            if (current()) {
                onLog("MEDIA_IMAGE_SEND_VERIFY result=UNKNOWN;reason=" +
                    if (capture == null) "UNKNOWN_IMAGE_VISUAL_PROVIDER_MISSING" else "UNKNOWN_IMAGE_STATUS_CLICKABLE")
                onResult(MomoImageSendResult.UNKNOWN)
            }
            return
        }
        capture.captureActiveDisplay(proof.window.packageName, proof.window.activityClass) { frame ->
            var visualReason = "UNKNOWN_IMAGE_STATUS_COLOR_NOT_PROVEN"
            val result = try {
                if (!current() || frame == null || !frame.monitorOverlayHidden ||
                    accessibilityGateway.currentGestureWindow() != proof.window
                ) {
                    visualReason = when {
                        frame == null -> "UNKNOWN_IMAGE_VISUAL_FRAME_MISSING"
                        !frame.monitorOverlayHidden -> "UNKNOWN_IMAGE_VISUAL_OVERLAY"
                        else -> "UNKNOWN_IMAGE_VISUAL_CONTEXT_CHANGED"
                    }
                    MomoImageSendResult.UNKNOWN
                } else {
                    val after = freshMediaSnapshot(proof.window)
                        ?.let { MomoImageSendEvidenceInspector.newImage(it, baseline, target) { reason -> visualReason = reason } }
                    if (after != proof) {
                        if (after != null) visualReason = "UNKNOWN_IMAGE_VISUAL_PROOF_CHANGED"
                        MomoImageSendResult.UNKNOWN
                    } else MomoImageSendEvidenceInspector.classifyStatus(
                        frame.bitmap, proof,
                        frame.scope == com.freedom.adapters.accessibility.android.AndroidScreenshotScope.TARGET_WINDOW
                    ).takeIf { it == MomoImageSendResult.SUCCESS } ?: MomoImageSendResult.UNKNOWN
                }
            } catch (_: Exception) {
                visualReason = "UNKNOWN_IMAGE_VISUAL_EXCEPTION"
                MomoImageSendResult.UNKNOWN
            } finally {
                runCatching { frame?.bitmap?.recycle() }
                frame?.close()
            }
            if (current()) {
                onLog("MEDIA_IMAGE_SEND_EVIDENCE result=$result;windowId=${proof.window.windowId};" +
                    "rowIndex=${proof.rowIndex};rowCount=${proof.rowCount};appendStart=${baseline.appendStart};" +
                    "reason=${if (result == MomoImageSendResult.SUCCESS) "CONFIRMED" else visualReason}")
                onResult(result)
            }
        }
    }

    private val privateFollowUpController = MomoPrivateFollowUpController(
        accessibilityGateway = accessibilityGateway,
        targetPackage = targetPackage,
        onLog = onLog,
        isBoundAiReplyUiOperationOwned = isBoundAiReplyUiOperationOwned,
        captureImageSendBaseline = ::captureImageSendBaseline,
        onPageAnomaly = { child, reason ->
            child.target.taskLease?.let { lease ->
                // First and persistent failure get separate real trigger sequences. Do not
                // allocate a new incident every ten observations of the same ongoing wait.
                val count = child.waitObservationCount
                if (count <= 1L || count == 10L || reason == "STAGE_OBSERVATION_TIMEOUT") {
                    val runId = diagnostics.activeRunId()
                    if (runId != null) {
                        val window = accessibilityGateway.currentGestureWindow()?.takeIf {
                            it.packageName == targetPackage && it.windowId >= 0
                        }
                        val code = "${child.logPrefix}:${child.stage}:$reason"
                        val persistent = count >= 10L || reason == "STAGE_OBSERVATION_TIMEOUT"
                        val trace = java.util.UUID.randomUUID().toString()
                        val sequence = diagnostics.recordPageAnomalyTrigger(runId, RunDiagnosticInput(
                            eventType = if (persistent) "PRIVATE_FOLLOW_UP_PERSISTENT_FAULT" else "PRIVATE_FOLLOW_UP_FAULT",
                            level = RunLogLevel.WARN, category = RunLogCategory.TASK,
                            component = "PrivateFollowUp", message = "Child page evidence unavailable;observations=$count",
                            taskId = lease.taskId, traceId = trace, requestId = child.diagnosticTraceId,
                            actionId = "${child.diagnosticTraceId}:${child.stepTicket}",
                            requestGeneration = lease.runGeneration, reason = code,
                            result = if (persistent || reason.startsWith("UNKNOWN_")) "UNKNOWN" else "RETRYABLE",
                            currentState = child.stage.name,
                            windowId = window?.windowId, packageName = window?.packageName,
                            activityClass = window?.activityClass, pageGeneration = window?.generation,
                            windowGeneration = window?.generation
                        ))
                        if (sequence != null)
                            captureAnomalyPage(lease.taskId, lease.runGeneration, code, sequence)
                    }
                }
            }
        }
    )

    private val imageTransaction = MomoImageSendTransactionController(
        accessibilityGateway = accessibilityGateway,
        targetPackage = targetPackage,
        onLog = onLog,
        followUpCurrent = privateFollowUpController::followUpCurrent,
        originalPrivateFollowUpChat = ::originalPrivateFollowUpChat,
        followUpWait = privateFollowUpController::followUpWait,
        followUpTerminal = privateFollowUpController::followUpTerminal,
        submitPrivateFollowUpStep = privateFollowUpController::submitPrivateFollowUpStep,
        openImageAlbum = ::openImageAlbum,
        openImageAlbumDirectory = ::openImageAlbumDirectory,
        inspectFreedomDirectory = ::inspectFreedomDirectory,
        currentAlbumSelectorConfirmed = { expected ->
            rootAccess.withActiveTargetRoot { root, window ->
                window == expected && accessibilityGateway.currentGestureWindow() == window &&
                    MomoAlbumSelectorInspector.inspect(root, targetPackage) != null &&
                    accessibilityGateway.currentGestureWindow() == window
            } == true
        },
        openFreedomAlbum = ::openFreedomAlbum,
        selectFreedomImage = ::selectFreedomImage,
        sendFreedomImage = ::sendFreedomImage,
        freshMediaSnapshot = ::freshMediaSnapshot,
        submitImageRetryOpen = ::submitImageRetryOpen,
        submitImageRetryConfirm = ::submitImageRetryConfirm,
        inspectImageSendResult = ::inspectImageSendResult
    )

    override fun progress(): PrivateChatFollowUpProgress = privateFollowUpController.progress()

    private fun originalPrivateFollowUpChat(child: PrivateFollowUpTransaction): Boolean {
        val live = accessibilityGateway.currentGestureWindow() ?: return false
        val original = child.target.nodeTarget.window
        return live.packageName == original.packageName && live.windowId == original.windowId &&
            live.generation >= original.generation &&
            live.activityClass == original.activityClass && interceptionReturnedToChat(child)
    }

    /** Positive evidence for this parent's child page, not permission for a generic gesture.
     * Reuse the action-specific inspectors; a target-package window alone is not a route. */
    private fun inspectPrivateFollowUpOwnedPage(root: AccessibilityNodeInfo, live: WindowRef): Boolean {
        val child = privateFollowUpController.current() ?: return false
        if (!privateFollowUpController.followUpCurrent(child) || live.packageName != targetPackage || live.windowId < 0 ||
            live.generation < child.target.nodeTarget.window.generation ||
            root.windowId != live.windowId || root.packageName?.toString() != targetPackage ||
            accessibilityGateway.currentGestureWindow() != live) return false
        val verified = if (child.interception) {
            child.stage != PrivateFollowUpStage.INTERCEPTION_OPEN_SETTINGS &&
                (interceptionTransaction.interceptionSettingsPage(root, child) ||
                    (child.interceptionState.interceptionSettingsObserved &&
                        interceptionNodeBounds(root, "tv_title", "android.widget.TextView", text = "拦截消息") != null &&
                        interceptionNodeBounds(root, "btn_switch", "android.widget.CompoundButton", checkable = true) != null))
        } else when (child.stage) {
            PrivateFollowUpStage.WAIT_ALBUM, PrivateFollowUpStage.WAIT_DIRECTORY,
            PrivateFollowUpStage.WAIT_FREEDOM, PrivateFollowUpStage.WAIT_SELECTION,
            PrivateFollowUpStage.WAIT_SEND_RESULT -> {
                val album = child.image.albumWindow
                val albumPage = MomoAlbumArrivalInspector.isConfirmed(root, targetPackage) ||
                    MomoAlbumSelectorInspector.inspect(root, targetPackage) != null
                albumPage ||
                    (child.observesImageStage(PrivateFollowUpStage.WAIT_FREEDOM) && freshMediaSnapshot(live)?.let {
                        MomoFreedomAlbumInspector.ownedSelectionTarget(it, targetPackage) != null
                    } == true) ||
                    (child.observesImageStage(PrivateFollowUpStage.WAIT_SELECTION) && album != null &&
                        live.packageName == album.packageName && live.windowId == album.windowId &&
                        live.generation >= album.generation && freshMediaSnapshot(live)?.let {
                            MomoFreedomAlbumInspector.ownedSendTarget(it, targetPackage) != null
                        } == true) ||
                    (child.observesImageStage(PrivateFollowUpStage.WAIT_DIRECTORY) && album != null &&
                        freshMediaSnapshot(live)?.let {
                            isAlbumDirectoryArrival(album, it) &&
                                MomoAlbumDirectoryInspector.resolveFreedomName(it, targetPackage) != null
                        } == true) ||
                    (child.stage == PrivateFollowUpStage.WAIT_SEND_RESULT &&
                        child.image.imageRetryDialogRequested && freshMediaSnapshot(live)?.let {
                            MomoImageSendEvidenceInspector.retryConfirmation(it) != null
                        } == true)
            }
            PrivateFollowUpStage.IMAGE_RETRY_OPEN, PrivateFollowUpStage.IMAGE_RETRY_CONFIRM ->
                child.image.imageRetryDialogRequested && freshMediaSnapshot(live)?.let {
                    MomoImageSendEvidenceInspector.retryConfirmation(it) != null
                } == true
            else -> false
        }
        return verified && privateFollowUpController.followUpCurrent(child) && accessibilityGateway.currentGestureWindow() == live
    }

    /** Only the read-only readiness caller may use child-page evidence. Dispatch still requires
     * the existing exact command permit and independent target/overlay/lease checks. */
    internal fun inspectObservedPrivateFollowUpReadiness(
        root: AccessibilityNodeInfo, activity: String, mode: RunMode
    ): TargetAppPageReadiness? {
        if (mode != RunMode.AI_REPLY) return null
        val live = accessibilityGateway.currentGestureWindow() ?: return null
        if (live.activityClass != activity || !inspectPrivateFollowUpOwnedPage(root, live)) return null
        val readiness = pageInspectionComponents.gestureReadinessInspector.inspect(
            root, activity, mode, observedOwnedChildPage = true
        )
        return if (accessibilityGateway.currentGestureWindow() == live) readiness
            else TargetAppPageReadiness(false, "Private follow-up observation window changed", retryable = true)
    }

    override fun beginPrivateFollowUp(
        target: ChatDraftInputTarget,
        transactionId: String,
        interception: Boolean,
        beforeStep: (com.freedom.features.aireply.domain.contact.ContactFollowUpStep) -> Boolean,
        ownsTransaction: () -> Boolean
    ): Boolean = privateFollowUpController.beginPrivateFollowUp(
        target, transactionId, interception, beforeStep, ownsTransaction
    )

    override fun privateFollowUpSucceeded(): Boolean = privateFollowUpController.privateFollowUpSucceeded()

    override fun onPageRouteReady(): Boolean = privateFollowUpController.onPageRouteReady()

    override fun abort(reason: String) = privateFollowUpController.abort(reason)

    override fun reset(reason: String) = privateFollowUpController.reset(reason)

    private val interceptionTransaction = MomoInterceptionTransactionController(
        rootAccess = rootAccess,
        accessibilityGateway = accessibilityGateway,
        targetPackage = targetPackage,
        onLog = onLog,
        nodeBounds = ::interceptionNodeBounds,
        originalPrivateFollowUpChat = ::originalPrivateFollowUpChat,
        followUpWait = privateFollowUpController::followUpWait,
        followUpTerminal = privateFollowUpController::followUpTerminal,
        submitInterceptionStep = ::submitInterceptionStep,
        interceptionDismissBounds = ::interceptionDismissBounds,
        interceptionReturnedToChat = ::interceptionReturnedToChat,
        interceptionBackBounds = ::interceptionBackBounds
    )

    private fun submitImageRetryOpen(child: PrivateFollowUpTransaction, window: WindowRef) {
        child.stage = PrivateFollowUpStage.IMAGE_RETRY_OPEN
        privateFollowUpController.submitPrivateFollowUpStep(child, PrivateFollowUpStage.WAIT_SEND_RESULT) { callback ->
            submitVerifiedAlbumTap(
                child.target, window, child.id, { privateFollowUpController.followUpCurrent(child) }, "image-retry-open",
                resolve = { _, live ->
                    freshMediaSnapshot(live)?.let { snapshot ->
                        if (MomoImageSendEvidenceInspector.networkDisconnected(snapshot)) null
                        else imageTransaction.imageRetryProof(child, snapshot)
                            ?.takeIf { it.nodeResult == MomoImageSendResult.FAILED }
                    }
                }, boundsOf = { it.statusBounds },
                onPlatformDispatched = { _, _ ->
                    if (privateFollowUpController.followUpCurrent(child)) {
                        child.image.imageRetryDialogRequested = true
                        child.image.imageRetryDialogWindowId = null
                        onLog("PRIVATE_IMAGE_SEND RETRY_OPEN_DISPATCHED")
                    }
                },
                onGestureResult = callback
            )
        }
    }

    private fun submitImageRetryConfirm(child: PrivateFollowUpTransaction, window: WindowRef) {
        child.stage = PrivateFollowUpStage.IMAGE_RETRY_CONFIRM
        privateFollowUpController.submitPrivateFollowUpStep(child, PrivateFollowUpStage.WAIT_SEND_RESULT) { callback ->
            submitVerifiedAlbumTap(
                child.target, window, child.id, { privateFollowUpController.followUpCurrent(child) }, "image-retry-confirm",
                resolve = { _, live ->
                    if (!child.image.imageRetryDialogRequested || child.image.imageRetryDialogWindowId != live.windowId) null
                    else freshMediaSnapshot(live)?.let(MomoImageSendEvidenceInspector::retryConfirmation)
                }, boundsOf = { it },
                onGestureResult = callback
            )
        }
    }

    /**
     * Interception uses the same parent-bound serial tap pipeline as image sending.
     * Resolve only the current action's target; switch verification is kept outside the frozen locator.
     */
    private fun interceptionNodeBounds(
        root: AccessibilityNodeInfo,
        id: String,
        className: String,
        clickable: Boolean = false,
        checkable: Boolean = false,
        text: String? = null
    ): ScreenRect? = runCatching {
        val nodes = root.findAccessibilityNodeInfosByViewId("$targetPackage:id/$id").orEmpty()
        try {
            val node = nodes.singleOrNull {
                it.packageName?.toString() == targetPackage && it.className?.toString() == className &&
                    it.isVisibleToUser && it.isEnabled && (!clickable || it.isClickable) &&
                    (!checkable || it.isCheckable) && (text == null || it.text?.toString()?.trim() == text)
            } ?: return null
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            bounds.toScreenRect().takeUnless { it.isEmpty }
        } finally {
            nodes.forEach { runCatching { it.recycle() } }
        }
    }.getOrNull()

    private fun submitInterceptionStep(
        child: PrivateFollowUpTransaction,
        next: PrivateFollowUpStage,
        action: String,
        resolve: (AccessibilityNodeInfo, WindowRef) -> ScreenRect?
    ) {
        val window = accessibilityGateway.currentGestureWindow() ?: return
        if (window.packageName != targetPackage || window.windowId < 0) return
        privateFollowUpController.submitPrivateFollowUpStep(child, next) { callback ->
            var layoutBoundsLogged = false
            submitVerifiedAlbumTap(
                child.target, window, child.id, { privateFollowUpController.followUpCurrent(child) }, action,
                resolve = { root, liveWindow ->
                    // The toggle must still be OFF at dispatch revalidation.
                    val safe = when (action) {
                        "interception-avatar" -> liveWindow.windowId == child.target.nodeTarget.window.windowId &&
                            liveWindow.activityClass == child.target.nodeTarget.window.activityClass &&
                            interceptionNodeBounds(root, "chat_user_name", "android.widget.TextView",
                                text = child.target.expectedChatTitle) != null
                        "interception-layout" -> interceptionTransaction.interceptionSettingsPage(root, child) &&
                            interceptionTransaction.interceptionSettingsChecked(root, child) != true
                        "interception-switch" -> interceptionTransaction.interceptionChecked(root) == false
                        "interception-dismiss" -> interceptionTransaction.interceptionChecked(root) == true
                        "interception-back" -> interceptionTransaction.interceptionSettingsPage(root, child) &&
                            (interceptionTransaction.interceptionSettingsChecked(root, child)
                                ?: child.interceptionState.switchVerifiedOn)
                        else -> true
                    }
                    (if (safe) resolve(root, liveWindow) else null)?.also { bounds ->
                        if (action == "interception-layout" && !layoutBoundsLogged) {
                            layoutBoundsLogged = true
                            onLog("PRIVATE_INTERCEPTION LAYOUT_TARGET windowId=${liveWindow.windowId};" +
                                "generation=${liveWindow.generation};bounds=$bounds")
                        }
                    }
                }, boundsOf = { it },
                admissionStatus = { result ->
                    val status = if (result.dispatchFact == ActionDispatchFact.NOT_DISPATCHED)
                        GestureExecutionStatus.DEFERRED else result.status
                    if (result.dispatchFact == ActionDispatchFact.NOT_DISPATCHED &&
                        result.status != GestureExecutionStatus.DEFERRED
                    ) onLog("PRIVATE_INTERCEPTION PRE_DISPATCH_CANCELLED action=$action;dispatch=NOT_DISPATCHED")
                    status
                },
                onGestureResult = callback
            )
        }
    }

    private fun interceptionDismissBounds(root: AccessibilityNodeInfo): ScreenRect? {
        val title = interceptionNodeBounds(root, "tv_title", "android.widget.TextView", text = "拦截消息")
            ?: return null
        val rootBounds = Rect()
        root.getBoundsInScreen(rootBounds)
        // The user-confirmed safe scrim is ABOVE the title, not the entire FrameLayout.
        // Derive it from the live window and title; never reuse screenshot coordinates.
        return ScreenRect(rootBounds.left, rootBounds.top, rootBounds.right, title.top)
            .takeUnless { it.isEmpty || title.top > rootBounds.bottom }
    }

    /** Verify the bound original chat before entry and after the toggle. */
    private fun interceptionReturnedToChat(child: PrivateFollowUpTransaction): Boolean =
        rootAccess.withActiveTargetRoot { root, window ->
            window.packageName == child.target.packageName &&
                window.generation >= child.target.nodeTarget.window.generation &&
                window.windowId == child.target.nodeTarget.window.windowId &&
                window.activityClass == child.target.nodeTarget.window.activityClass &&
                interceptionNodeBounds(root, "chat_toolbar_avatar", "android.widget.ImageView", clickable = true) != null &&
                (child.target.expectedChatTitle == null ||
                    interceptionNodeBounds(root, "chat_user_name", "android.widget.TextView",
                        text = child.target.expectedChatTitle) != null) &&
                accessibilityGateway.currentGestureWindow() == window
        } == true

    private fun interceptionBackBounds(window: WindowRef): ScreenRect? =
        pageNavigation.findPageReturnTarget(MomoNavigationController.ReturnSource.INTERCEPTION, window)?.bounds

    override fun observe() = privateFollowUpController.observe(
        reconcileInterception = interceptionTransaction::reconcileInterception,
        observeImage = imageTransaction::observe,
        observeInterception = interceptionTransaction::observe
    )

    override fun sendDraft(
        target: ChatDraftInputTarget,
        expectedText: String,
        onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit
    ): ChatDraftInputResult = draftTransaction.sendDraft(target, expectedText, onGestureResult)


    override fun inspectChatPage(): ChatPageSnapshot {
        val evidenceRun = runCatching { diagnostics.activeRunId() }.getOrNull()
        val evidenceLease = runCatching { captureOcrTaskLease() }.getOrNull()
        if (evidenceRun == null || evidenceLease == null) messageComponents.invalidateRecognitionReuse()
        if (inspectPendingInboxIdentityCapture()) {
            // Never expose the pre-navigation chat snapshot while the profile transaction is
            // still pending. Otherwise the model can start while the UI is still on the profile
            // page (or while BACK has not yet restored the chat detail page). The pending flow
            // must finish, confirm the chat page, and only then allow the main pipeline to read
            // the current-window fallback or load history.
            messageComponents.invalidateRecognitionReuse()
            return unknownChatPageSnapshot(activityClass())
        }
        // Publish only after the shared child has settled and verified its original return.
        receivedGreetingsWorkflow.finishGreetingDetailIdentityRecheck()
        val currentActivity = activityClass()
        if (receivedGreetingsWorkflow.sayHiNavigationFlowController.shouldUseDedicatedReceivedListInspector(
                isReceivedListSurface = receivedGreetingsWorkflow.isReceivedGreetingsListStructureVisible()
            )
        ) {
            if (!receivedGreetingsWorkflow.sayHiGenericChatInspectionBypassActive) {
                receivedGreetingsWorkflow.sayHiGenericChatInspectionBypassActive = true
                onLog(
                    "收到招呼列表快照隔离：跳过通用 CHAT_PAGE 全树扫描；" +
                        "节点采集统一交由受手势/快照闸门保护的外层 listview 与内层 card_list 精确检查"
                )
            }
            messageComponents.invalidateRecognitionReuse()
            return receivedGreetingsListChatPagePlaceholder(targetPackage)
        }
        receivedGreetingsWorkflow.sayHiGenericChatInspectionBypassActive = false
        inspectMomoNavigationEvidenceIfNeeded()
        val captured = rootAccess.withActiveTargetRoot { root, window ->
            if (window.packageName != targetPackage || window.windowId < 0 ||
                !accessibilityGateway.isWindowCurrent(window)
            ) return@withActiveTargetRoot null
            val inspection = chatComponents.pageInspector.inspectRoot(
                root = AccessibilityNodeInfo.obtain(root),
                targetPackage = targetPackage,
                activityClass = window.activityClass.ifBlank { activityClass() }
            )
            val resolvedActivity = window.activityClass.ifBlank { activityClass() }
            val treeEvidence = chatComponents.nodeTreeDiagnosticInspector.inspectRoot(
                root = AccessibilityNodeInfo.obtain(root),
                targetPackage = targetPackage,
                activityClass = resolvedActivity,
                window = window
            )
            val shouldCaptureInboxViewport = inspection.pageType == MomoChatPageType.CHAT_LIST
            val chatListExtraction = if (shouldCaptureInboxViewport) {
                chatComponents.listSessionExtractor.extractRoot(
                    root = AccessibilityNodeInfo.obtain(root),
                    targetPackage = targetPackage,
                    activityClass = resolvedActivity,
                    window = window
                )
            } else {
                MomoChatListSessionExtraction(null, emptyList(), 0, false)
            }
            Triple(inspection, treeEvidence, window) to chatListExtraction
        } ?: run {
            messageComponents.invalidateRecognitionReuse()
            return unknownChatPageSnapshot(activityClass())
        }

        val (pageEvidence, chatListExtraction) = captured
        val (inspection, treeEvidence, window) = pageEvidence
        val awaitingIdentityListReturn = sessionComponents.inboxIdentity.pendingInboxIdentityCapture?.takeIf {
            it.stage == InboxIdentityCaptureStage.WAITING_LIST_RETURN
        }
        if (awaitingIdentityListReturn != null && inspection.pageType != MomoChatPageType.CHAT_LIST) {
            messageComponents.invalidateRecognitionReuse()
            return unknownChatPageSnapshot(activityClass())
        }
        treeEvidence.snapshot?.let { snapshot ->
            sessionComponents.sampleStore.recordNodeTree(
                snapshot,
                MomoNodeTreeCapturePriorityPolicy.classify(snapshot.window.activityClass, inspection.pageType)
            )
        }
        val chatKind = when (inspection.pageType) {
            MomoChatPageType.UNKNOWN -> ChatPageKind.UNKNOWN
            MomoChatPageType.NON_CHAT -> ChatPageKind.NON_CHAT
            MomoChatPageType.CHAT_LIST -> ChatPageKind.CHAT_LIST
            MomoChatPageType.CHAT_DETAIL_CANDIDATE -> ChatPageKind.CHAT_DETAIL_CANDIDATE
        }
        val pendingIdentityCapture = awaitingIdentityListReturn
        val pendingIdentityMatches = pendingIdentityCapture?.let { pending ->
            chatListExtraction.candidates.indices.filter { index ->
                pending.anchor.matches(chatListExtraction.candidates[index])
            }
        }.orEmpty()
        val pendingIdentityMatchIndex = pendingIdentityMatches.singleOrNull()
        val canConsumePendingIdentity = pendingIdentityCapture != null &&
            inspection.pageType == MomoChatPageType.CHAT_LIST && !chatListExtraction.truncated

        if (chatListExtraction.candidates.isNotEmpty()) {
            val observedAt = System.currentTimeMillis()
            val snapshotId = "momo-${observedAt}-${sessionComponents.chatListSnapshotSequence.incrementAndGet()}"
            val cachedPlatformIds = chatListExtraction.candidates.mapIndexed { index, candidate ->
                val justCapturedId = if (index == pendingIdentityMatchIndex) {
                    pendingIdentityCapture?.platformUserId
                } else null
                justCapturedId ?: createInboxIdentityAnchor(candidate)?.opaqueKey()?.let { key ->
                    sessionComponents.inboxIdentity.cachedPlatformId(key)
                }
            }
            // M02: resolve private-list rows before navigation; verified profile capture stays the fallback.
            val observations = chatListExtraction.candidates.mapIndexed { index, candidate ->
                ContactIdentityObservation(
                    displayName = candidate.nameText,
                    isPrivateChat = candidate.selectionClass == "PRIVATE_CHAT",
                    platformUserId = cachedPlatformIds[index]
                )
            }
            val nicknameReuseBlockedIndices = chatListExtraction.candidates.indices.filter { index ->
                val candidate = chatListExtraction.candidates[index]
                isSessionIdentityBlocked(ChatSessionManagementPolicy.stableSessionKeyForTitle(candidate.nameText)) ||
                    createInboxIdentityAnchor(candidate)?.opaqueKey()?.let {
                        sessionComponents.inboxIdentity.isNicknameReuseBlocked(it)
                    } == true
            }.toSet()
            val identities = sessionComponents.contactIdentityManager.resolvePrivateInboxSnapshot(
                snapshotId = snapshotId,
                observations = observations,
                observedAtMillis = observedAt,
                nicknameReuseBlockedIndices = nicknameReuseBlockedIndices
            )
            // One redacted aggregate per list observation, not a new ID cache or capture transaction.
            val reusedCount = identities.count { it.reusedFromNickname }
            if (reusedCount > 0) {
                onLog("IDENTITY_REUSED_BY_NICKNAME source=LOCAL_PLATFORM_CONTACT;count=$reusedCount;freshProfileRead=false;nextAction=LOAD_HISTORY")
            }
            chatListExtraction.candidates.zip(identities).forEachIndexed { index, (candidate, identity) ->
                candidate.contactIdentity = identity
                val verificationResult = classifyMomoIdentityVerification(
                    confidence = identity.confidence,
                    contactId = identity.contactId
                )
                if (index != pendingIdentityMatchIndex && cachedPlatformIds[index] != null &&
                    verificationResult != MomoIdentityVerificationResult.IDENTITY_VERIFIED
                ) {
                    createInboxIdentityAnchor(candidate)?.opaqueKey()?.let { key ->
                        sessionComponents.inboxIdentity.invalidateCachedIdentity(key, verificationResult, onLog)
                    }
                    onLog(
                        "AI 联系人身份验证分类：result=${verificationResult.name}；" +
                            "confidence=${identity.confidence.name}；不把本次暂时无法确认写入永久失败缓存"
                    )
                }
            }
            if (canConsumePendingIdentity) {
                val verified = pendingIdentityMatchIndex?.let { index ->
                    identities.getOrNull(index)?.let { identity ->
                        identity.confidence == ContactIdentityConfidence.PLATFORM_ID_VERIFIED &&
                            !identity.contactId.isNullOrBlank()
                    }
                } == true
                sessionComponents.inboxIdentity.completePendingInboxIdentityBinding(pendingIdentityCapture!!, verified, onLog)
            }
        } else if (canConsumePendingIdentity) {
            sessionComponents.inboxIdentity.completePendingInboxIdentityBinding(pendingIdentityCapture!!, false, onLog)
        }
        val result = ChatPageSnapshot(
            packageName = inspection.windowPackage,
            activityClass = inspection.activityClass,
            pageKind = chatKind,
            scannedNodeCount = inspection.scannedNodeCount,
            editableInputCount = inspection.editableInputCount,
            messageListCount = inspection.messageListCount,
            sendActionCount = inspection.sendActionCount,
            messageRelatedViewIdCount = inspection.messageRelatedViewIdCount,
            hasChatTab = inspection.hasChatTab,
            messageListTarget = inspection.messageListPath?.let {
                NodeTarget(
                    window = window,
                    path = NodePath(it),
                    expectedViewId = inspection.messageListViewId?.takeIf(String::isNotBlank),
                    expectedClassName = inspection.messageListClassName?.takeIf(String::isNotBlank)
                )
            },
            // The chat composer may be surfaced as a live editable container rather than the
            // inner EditText. The current chat identity and editable-field state are verified
            // immediately before writing, so do not reject a freshly discovered input solely
            // because its implementation view ID/class changed during the model wait.
            inputFieldTarget = inspection.inputFieldPath?.let { NodeTarget(window, NodePath(it)) },
            structureEvidence = (treeEvidence.evidence + inspection.structureEvidence)
                .distinctBy { evidence -> evidence.path }
                .map { evidence ->
                ChatPageNodeEvidence(
                    path = evidence.path,
                    className = evidence.className,
                    viewId = evidence.viewId,
                    left = evidence.left,
                    top = evidence.top,
                    right = evidence.right,
                    bottom = evidence.bottom,
                    childCount = evidence.childCount,
                    isEditable = evidence.isEditable,
                    isScrollable = evidence.isScrollable,
                    isClickable = evidence.isClickable,
                    hasText = evidence.hasText,
                    insideListCandidate = evidence.insideListCandidate,
                    depth = evidence.depth,
                    parentPath = evidence.parentPath,
                    isVisibleToUser = evidence.isVisibleToUser,
                    isListProbeRoot = evidence.isListProbeRoot,
                    isAlternateListProbe = evidence.isAlternateListProbe,
                    isMessageRowCandidate = evidence.isMessageRowCandidate,
                    textLength = evidence.textLength,
                    contentDescriptionLength = evidence.contentDescriptionLength,
                    boundsValid = evidence.boundsValid,
                    isSelected = evidence.isSelected
                )
            },
            nodeTreeProbeVisitedNodeCount = treeEvidence.visitedNodeCount,
            nodeTreeProbeTruncated = treeEvidence.truncated,
            nodeTreeProbeWalkTruncated = treeEvidence.walkTruncated,
            nodeTreeProbeEvidenceTruncated = treeEvidence.evidenceTruncated,
            nodeTreeProbeWalkStopReason = treeEvidence.snapshot?.stopReason,
            chatListViewport = chatListExtraction.viewport,
            chatListCollectionRowCount = chatListExtraction.collectionRowCount,
            chatListVisibleCollectionRows = chatListExtraction.visibleCollectionRows,
            chatListCanScrollForward = chatListExtraction.canScrollForward,
            chatListCanScrollBackward = chatListExtraction.canScrollBackward,
            screenBounds = ScreenRect(
                left = 0,
                top = 0,
                right = context.resources.displayMetrics.widthPixels,
                bottom = context.resources.displayMetrics.heightPixels
            ),
            chatListCandidates = chatListExtraction.candidates,
            chatListExtractionTruncated = chatListExtraction.truncated,
            chatListInvalidRowBoundsCount = chatListExtraction.invalidRowBoundsCount,
            chatListUnreadDiagnostics = chatListExtraction.unreadDiagnostics,
            chatTitleText = inspection.chatTitleText,
            chatHeaderDiagnostic = inspection.chatHeaderDiagnostic?.let { diagnostic ->
                com.freedom.features.aireply.ports.ChatHeaderNodeDiagnostic(
                    nodePath = diagnostic.nodePath,
                    found = diagnostic.found,
                    textLength = diagnostic.textLength,
                    contentDescriptionLength = diagnostic.contentDescriptionLength,
                    isVisibleToUser = diagnostic.isVisibleToUser,
                    left = diagnostic.left,
                    top = diagnostic.top,
                    right = diagnostic.right,
                    bottom = diagnostic.bottom,
                    boundsValid = diagnostic.boundsValid,
                    parentFound = diagnostic.parentFound,
                    parentClassName = diagnostic.parentClassName,
                    parentViewId = diagnostic.parentViewId,
                    parentIsVisibleToUser = diagnostic.parentIsVisibleToUser,
                    parentBoundsValid = diagnostic.parentBoundsValid,
                    readOutcome = diagnostic.readOutcome
                )
            },
            sessionListNavigationTarget = inspection.chatTabEvidence?.takeIf { evidence ->
                evidence.boundsValid && evidence.right > evidence.left && evidence.bottom > evidence.top
            }?.let { evidence ->
                val parsedIndices = evidence.path.split("/").map { it.toIntOrNull() }
                val childIndices = parsedIndices.filterNotNull()
                val display = ScreenRect(
                    0, 0,
                    context.resources.displayMetrics.widthPixels,
                    context.resources.displayMetrics.heightPixels
                )
                val clipped = ScreenRect(
                    maxOf(evidence.left, display.left),
                    maxOf(evidence.top, display.top),
                    minOf(evidence.right, display.right),
                    minOf(evidence.bottom, display.bottom)
                )
                if (childIndices.isEmpty() || childIndices.size != parsedIndices.size || clipped.isEmpty) null
                else SessionListNavigationTarget(
                    nodeTarget = NodeTarget(
                        window = window,
                        path = NodePath(childIndices),
                        expectedViewId = evidence.viewId,
                        expectedClassName = evidence.className
                    ),
                    bounds = clipped
                )
            },
            windowGeneration = window.generation
        )
        val previousEntryPosition = receivedGreetingsWorkflow.receivedGreetingsEntryPositionMemory.position
        val previousEntryPositionReason = receivedGreetingsWorkflow.receivedGreetingsEntryPositionMemory.reason
        val observedEntryPosition = receivedGreetingsWorkflow.receivedGreetingsEntryPositionMemory.observe(result)
        val observedEntryPositionReason = receivedGreetingsWorkflow.receivedGreetingsEntryPositionMemory.reason
        if (previousEntryPosition != observedEntryPosition || previousEntryPositionReason != observedEntryPositionReason) {
            onLog("收到的招呼入口位置记忆[OBSERVED]：" +
                "previous=" + previousEntryPosition.name + ";position=" + observedEntryPosition.name +
                ";reason=" + observedEntryPositionReason.name +
                ";searchPosition=" + receivedGreetingsWorkflow.receivedGreetingsEntryPositionMemory.searchPosition().name)
        }
        if (result.pageKind == ChatPageKind.CHAT_DETAIL_CANDIDATE &&
            sessionComponents.inboxIdentity.pendingInboxIdentityCapture == null
        ) {
            sessionComponents.inboxIdentity.lastConfirmedChatDetailSnapshot = result
        }
        // Preserve the exact text-free source tree for the shared bounded OCR reader.
        messageComponents.observePageTree(result, treeEvidence.snapshot, evidenceRun, evidenceLease)
        return result
    }

    override fun hasPendingIdentityReturnReinspectionRequest(): Boolean =
        sessionComponents.inboxIdentity.hasReturnReinspection()

    override fun hasPendingIdentityReturnReinspectionRequest(candidate: ChatListCandidateSnapshot): Boolean =
        createInboxIdentityAnchor(candidate)?.opaqueKey()?.let(sessionComponents.inboxIdentity::hasReturnReinspection) == true

    override fun consumeIdentityReturnReinspectionRequest(candidate: ChatListCandidateSnapshot): Boolean =
        createInboxIdentityAnchor(candidate)?.opaqueKey()?.let(sessionComponents.inboxIdentity::consumeIdentityReturnReinspectionRequest) == true

    override fun hasPrivateChatIdentityConflict(candidate: ChatListCandidateSnapshot): Boolean =
        createInboxIdentityAnchor(candidate)?.opaqueKey()?.let(sessionComponents.inboxIdentity::hasIdentityConflict) == true

    override fun consumeIdentityReturnReinspectionRequest(): Boolean {
        val consumed = sessionComponents.inboxIdentity.consumeIdentityReturnReinspectionRequest()
        onLog(
            if (consumed) {
                "AI 身份回接[REQUEST_CONSUMED]：result=CONSUMED；reason=REQUEST_AVAILABLE；" +
                    "仅确认信号消费，业务读写仍由运行时门禁控制"
            } else {
                "AI 身份回接[REQUEST_NOT_CONSUMED]：result=NOT_CONSUMED；reason=NO_PENDING_REQUEST"
            }
        )
        return consumed
    }

    // ---- ChatSessionManagementPort: bounded Momo session navigation and local samples ----

    override fun requestContactIdentityCapture(
        candidate: ChatListCandidateSnapshot
    ): ContactIdentityCaptureRequestResult {
        onLog(
            "AI 联系人身份采集[REQUEST]：开始；" +
                "name=${candidate.nameText?.trim().orEmpty()}；" +
                "selection=${candidate.selectionClass}；" +
                "activity=${activityClass()}"
        )
        if (candidate.contactIdentity?.let {
                it.confidence == ContactIdentityConfidence.PLATFORM_ID_VERIFIED &&
                    !it.contactId.isNullOrBlank()
            } == true
        ) return ContactIdentityCaptureRequestResult.NOT_SUPPORTED

        val anchor = createInboxIdentityAnchor(candidate)
            ?: run {
                onLog("AI 联系人身份采集失败：CANDIDATE_ANCHOR_INVALID；未进入聊天详情头像采集")
                return ContactIdentityCaptureRequestResult.REJECTED
            }
        return requestContactIdentityCapture(anchor)
    }

    override fun requestContactIdentityCapture(anchor: InboxIdentityAnchor): ContactIdentityCaptureRequestResult {
        onLog("AI 头像点击事务：进入 AVATAR_CLICK_PREPARING；准备基于当前聊天详情重新定位头像")
        val anchorKey = anchor.opaqueKey()
        sessionComponents.inboxIdentity.checkCaptureAdmission(anchorKey, onLog)?.let { return it }

        // The session candidate is created from the main list, but identity capture is
        // intentionally executed after navigation on the confirmed chat detail page.
        if (receivedGreetingsWorkflow.sayHiGestureInFlight || receivedGreetingsWorkflow.sayHiNavigationFlowController.receivedGreetingsEntryTapPending ||
            receivedGreetingsWorkflow.receivedGreetingsEntrySearchGestureInFlight || receivedGreetingsWorkflow.sayHiNavigationFlowController.sayHiCardListTapPending
        ) {
            onLog(
                "AI 联系人身份采集等待：CHAT_DETAIL_GESTURE_NOT_READY；" +
                    "gestureInFlight=$receivedGreetingsWorkflow.sayHiGestureInFlight"
            )
            return ContactIdentityCaptureRequestResult.RETRY_LATER
        }

        if (anchor is ObservedDetailIdentityAnchor) {
            val current = inspectCurrentChatDetailFingerprint(anchor.displayName)
            val headerMatches = if (anchor.taskId == "AI_REPLY_RECEIVED_GREETINGS") {
                ChatSessionManagementPolicy.matchChatHeader(anchor.displayName, current?.second?.chatTitleText) != null
            } else extractChatPeerName(current?.second?.chatTitleText) == normalizeIdentityDisplayName(anchor.displayName)
            if (current == null || current.first != anchor.sourceWindow || !headerMatches ||
                !receivedGreetingsWorkflow.greetingIdentityChildCurrent(anchor)
            ) return ContactIdentityCaptureRequestResult.RETRY_LATER
        }

        val pending = PendingInboxIdentityCapture(
            anchor = anchor,
            stage = InboxIdentityCaptureStage.AVATAR_TAP_PENDING,
            lastTransitionAtMs = System.currentTimeMillis(),
            profileBackTimeoutMs = SAYHI_PROFILE_PAGE_TIMEOUT_MS
        )
        sessionComponents.inboxIdentity.registerCapture(anchorKey, pending, onLog)?.let { return it }

        pending.transitionAvatarClickState(MomoAvatarClickTransactionState.AVATAR_PAGE_READING, "开始读取当前聊天详情页", onLog)
        onLog("AI 头像点击事务：进入 AVATAR_PAGE_READING；读取当前聊天详情页")
        val tree = accessibilityGateway.inspectActiveWindow(
            TreeInspectionRequest(
                maxNodes = 1_800,
                maxDepth = 48,
                maxDurationMs = 1_000L,
                allowVisibleWindowFallback = false,
                textCapture = NodeTextCapture.EPHEMERAL
            )
        ) ?: run {
            onLog("AI 联系人身份采集失败：${MomoAvatarClickFailureReason.CHAT_DETAIL_NOT_STABLE.name}；等待下一次窗口快照")
            sessionComponents.inboxIdentity.releaseAvatarCaptureForRetry(pending, "聊天详情节点树暂时不可用", onLog)
            return ContactIdentityCaptureRequestResult.RETRY_LATER
        }
        if (tree.truncated || tree.window.packageName != targetPackage ||
            !accessibilityGateway.isWindowCurrent(tree.window) ||
            (anchor is ObservedDetailIdentityAnchor && tree.window != anchor.sourceWindow)
        ) {
            onLog(
                "AI 联系人身份采集失败：CHAT_DETAIL_WINDOW_NOT_READY；" +
                    "truncated=${tree.truncated}；package=${tree.window.packageName}；" +
                    "activity=${tree.window.activityClass}；current=${accessibilityGateway.isWindowCurrent(tree.window)}"
            )
            sessionComponents.inboxIdentity.releaseAvatarCaptureForRetry(pending, "聊天详情页面或窗口暂时不稳定", onLog)
            return ContactIdentityCaptureRequestResult.RETRY_LATER
        }

        pending.transitionAvatarClickState(MomoAvatarClickTransactionState.AVATAR_LOCATING, "当前聊天详情页已读取", onLog)
        onLog("AI 头像点击事务：进入 AVATAR_LOCATING；从当前节点树重新定位目标头像")
        val index = NodeTreeIndex(tree)
        val target = MomoConversationAvatarTargetPolicy.resolveConversationAvatarTarget(index)
            ?: run {
                onLog("AI 联系人身份采集失败：${MomoAvatarClickFailureReason.AVATAR_NOT_FOUND.name}；不回退私人列表头像")
                sessionComponents.inboxIdentity.releaseAvatarCaptureForRetry(pending, "当前快照暂时未找到目标头像", onLog)
                return ContactIdentityCaptureRequestResult.RETRY_LATER
            }
        onLog("AI 联系人身份采集：已定位聊天详情页左侧消息头像；不使用右上角头像")
        val avatarClickNode = index.nodeAt(target.path)
            ?: run {
                onLog("AI 联系人身份采集失败：${MomoAvatarClickFailureReason.AVATAR_NOT_FOUND.name}；当前快照目标已失效")
                sessionComponents.inboxIdentity.releaseAvatarCaptureForRetry(pending, "头像节点在同一快照中失效", onLog)
                return ContactIdentityCaptureRequestResult.RETRY_LATER
            }
        pending.transitionAvatarClickState(MomoAvatarClickTransactionState.AVATAR_IDENTITY_VERIFYING, "当前头像节点已重新定位", onLog)
        onLog("AI 头像点击事务：进入 AVATAR_IDENTITY_VERIFYING；校验当前页面和头像目标")
        if (!avatarClickNode.visible || target.targetBounds.isEmpty) {
            onLog("AI 联系人身份采集失败：LEFT_AVATAR_TARGET_INVALID；不可见或边界为空")
            sessionComponents.inboxIdentity.releaseAvatarCaptureForRetry(pending, "头像目标不可见或边界无效", onLog)
            return ContactIdentityCaptureRequestResult.RETRY_LATER
        }

        val metrics = accessibilityGateway.displayMetrics()
        val executionContext = gesturePolicy.captureContext(
            tree.window,
            metrics.toGestureCoordinateContext()
        ) ?: run {
            onLog("AI 联系人身份采集失败：${MomoAvatarClickFailureReason.WINDOW_CONTEXT_CHANGED.name}；未提交头像点击")
            sessionComponents.inboxIdentity.releaseAvatarCaptureForRetry(pending, "手势坐标上下文暂时不可用", onLog)
            return ContactIdentityCaptureRequestResult.RETRY_LATER
        }
        pending.transitionAvatarClickState(MomoAvatarClickTransactionState.AVATAR_CLICKING, "当前头像目标已通过身份与页面校验", onLog)

        val request = GestureIntentRequest(
            id = "momo-inbox-identity-avatar-${System.nanoTime()}",
            intent = GestureIntent.Tap(
                preferredBounds = target.preferredBounds,
                targetBounds = target.targetBounds,
                durationMs = MomoSocialAdapterSettings.NAVIGATION_TAP_DURATION_MS,
                feedbackIntent = com.freedom.core.accessibility.api.GestureFeedbackIntent.NAVIGATION_ENTRY
            ),
            description = "陌陌聊天详情：点击对方消息左侧头像采集平台身份（只读）",
            executionContext = executionContext
        )
        profileTransaction.executeIdentityGesture(request, isCurrent = {
            sessionComponents.inboxIdentity.pendingInboxIdentityCapture === pending &&
                pending.stage == InboxIdentityCaptureStage.AVATAR_TAP_PENDING && receivedGreetingsWorkflow.greetingIdentityChildCurrent(pending.anchor)
        }) { outcome, reason, dispatched, deferred ->
            profileTransaction.recordIdentityAvatarResult(pending.anchor.taskId, request, outcome, reason, dispatched)
            val status = when (outcome) {
                ProfileScrollOutcome.COMPLETED -> GestureExecutionStatus.COMPLETED
                ProfileScrollOutcome.UNKNOWN -> GestureExecutionStatus.FAILED
                ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED ->
                    GestureExecutionStatus.DEFERRED
            }
            sessionComponents.inboxIdentity.applyAvatarGestureResult(pending, status, onLog)
        }
        return if (sessionComponents.inboxIdentity.pendingInboxIdentityCapture === pending)
            ContactIdentityCaptureRequestResult.STARTED else ContactIdentityCaptureRequestResult.RETRY_LATER
    }

    override fun observeContactIdentityCapture(
        candidate: ChatListCandidateSnapshot
    ): ContactIdentityCaptureOutcome {
        onLog("AI 联系人身份采集[OBSERVE]：读取身份终态；name=${candidate.nameText?.trim().orEmpty()}")
        val anchor = createInboxIdentityAnchor(candidate)
            ?: return ContactIdentityCaptureOutcome.failed(
                ContactIdentityCaptureRequestResult.REJECTED,
                "IDENTITY_CAPTURE_CANDIDATE_ANCHOR_INVALID"
            )
        // Preserve the established row entry's verified-identity check and diagnostics.
        return observeContactIdentityCapture(anchor) { requestContactIdentityCapture(candidate) }
    }

    override fun supportsObservedPrivateChatIdentityCapture(): Boolean = true

    private fun createObservedDetailIdentityAnchor(target: ObservedPrivateChatIdentityTarget): ObservedDetailIdentityAnchor? {
        val window = target.sourceWindow() ?: return null
        if (window.packageName != targetPackage) return null
        val peer = extractChatPeerName(target.snapshot.chatTitleText)
        if (peer.isBlank()) return null
        return ObservedDetailIdentityAnchor(peer, window, target.runGeneration, target.visitToken)
    }

    override fun observeContactIdentityCapture(target: ObservedPrivateChatIdentityTarget): ContactIdentityCaptureOutcome {
        val anchor = createObservedDetailIdentityAnchor(target) ?: return ContactIdentityCaptureOutcome.failed(
            ContactIdentityCaptureRequestResult.REJECTED, "OBSERVED_DETAIL_ANCHOR_INVALID"
        )
        return observeContactIdentityCapture(anchor)
    }

    override fun hasPendingPrivateChatIdentityCapture(candidate: ChatListCandidateSnapshot): Boolean {
        val key = createInboxIdentityAnchor(candidate)?.opaqueKey() ?: return false
        // The existing owner compares the opaque anchor under its transaction lock;
        // a different selected row or detail-origin capture cannot satisfy this query.
        return sessionComponents.inboxIdentity.hasObservedCapture(key)
    }

    override fun hasPendingObservedPrivateChatIdentityCapture(target: ObservedPrivateChatIdentityTarget): Boolean {
        val key = createObservedDetailIdentityAnchor(target)?.opaqueKey() ?: return false
        return sessionComponents.inboxIdentity.hasObservedCapture(key)
    }

    override fun hasObservedPrivateChatIdentityReturn(target: ObservedPrivateChatIdentityTarget): Boolean {
        val key = createObservedDetailIdentityAnchor(target)?.opaqueKey() ?: return false
        return sessionComponents.inboxIdentity.hasObservedReturn(key)
    }

    override fun consumeObservedPrivateChatIdentityReturn(target: ObservedPrivateChatIdentityTarget): Boolean {
        val key = createObservedDetailIdentityAnchor(target)?.opaqueKey() ?: return false
        return sessionComponents.inboxIdentity.consumeObservedReturn(key)
    }

    override fun cancelObservedPrivateChatIdentityCapture(target: ObservedPrivateChatIdentityTarget) {
        val key = createObservedDetailIdentityAnchor(target)?.opaqueKey() ?: return
        sessionComponents.inboxIdentity.cancelObservedCapture(key)
    }

    internal fun observeContactIdentityCapture(
        anchor: InboxIdentityAnchor,
        requestCapture: () -> ContactIdentityCaptureRequestResult = { requestContactIdentityCapture(anchor) }
    ): ContactIdentityCaptureOutcome = sessionComponents.inboxIdentity.observeContactIdentityCapture(anchor, requestCapture, onLog)

    private fun createInboxIdentityAnchor(
        candidate: ChatListCandidateSnapshot
    ): InboxIdentityRowAnchor? {
        if (candidate.selectionClass != "PRIVATE_CHAT" ||
            !candidate.hasReadableName || !candidate.rowVisibleToUser ||
            !candidate.rowBoundsValid || candidate.nameNodePath == null ||
            candidate.rowTarget.window.packageName != targetPackage ||
            candidate.rowTarget.window.activityClass != MomoAppDescriptor.MAIN_ACTIVITY_CLASS
        ) return null
        if (candidate.rowBounds.isEmpty) return null
        return InboxIdentityRowAnchor(
            rowIndex = candidate.rowIndex,
            rowPath = candidate.rowTarget.path.childIndices.toList(),
            displayName = candidate.nameText.orEmpty().trim(),
            rowBounds = candidate.rowBounds
        )
    }

    /** Returns true while the profile-navigation transaction owns the current foreground page. */
    private fun inspectPendingInboxIdentityCapture(): Boolean {
        val pending = sessionComponents.inboxIdentity.pendingInboxIdentityCapture ?: return false
        if (!receivedGreetingsWorkflow.greetingIdentityChildCurrent(pending.anchor)) {
            sessionComponents.inboxIdentity.cancelObservedCapture(pending.anchor.opaqueKey())
            return false
        }
        if (pending.profileBackInFlight) return true
        val currentActivity = activityClass()
        val ageMs = System.currentTimeMillis() - pending.lastTransitionAtMs

        // Pending identity may withhold a chat snapshot, but must never hide a positively
        // established different business surface. Reuse the same raw root evidence as
        // the unified entry; do not invoke the global router or guess from Activity alone.
        // Leave the existing post-BACK proof path unchanged.
        if (pending.stage != InboxIdentityCaptureStage.WAITING_LIST_RETURN &&
            ageMs > INBOX_IDENTITY_TAP_TIMEOUT_MS &&
            (currentActivity != MomoPersonalProfileContract.PROFILE_ACTIVITY ||
                ageMs > SAYHI_PROFILE_PAGE_TIMEOUT_MS)
        ) {
            val departed = rootAccess.withActiveTargetRoot { root, window ->
                val evidence = inspectTopLevelSurfaceEvidence(root, window) ?: return@withActiveTargetRoot false
                val chat = evidence.chat
                val peer = extractChatPeerName(chat?.chatTitleText)
                val differentChat = evidence.matches == 0 &&
                    chat?.pageType == MomoChatPageType.CHAT_DETAIL_CANDIDATE &&
                    chat.hasStableChatDetailFingerprint && peer.isNotBlank() &&
                    peer != normalizeIdentityDisplayName(pending.anchor.displayName)
                (evidence.matches == 1 || differentChat) && accessibilityGateway.isWindowCurrent(window)
            } == true
            if (departed) {
                sessionComponents.inboxIdentity.failPendingInboxIdentityCapture(
                    pending, "IDENTITY_NAVIGATION_SOURCE_DEPARTED", onLog
                )
                return false
            }
        }

        when (pending.stage) {
            InboxIdentityCaptureStage.AVATAR_TAP_PENDING -> {
                if (ageMs <= INBOX_IDENTITY_TAP_TIMEOUT_MS) return true
                if (profileTransaction.isProfileSurfacePresent()) {
                    pending.stage = InboxIdentityCaptureStage.WAITING_PROFILE
                    pending.lastTransitionAtMs = System.currentTimeMillis()
                    pending.transitionAvatarClickState(MomoAvatarClickTransactionState.AVATAR_ENTRY_VERIFYING, "超时窗口内观察到资料页", onLog)
                    return true
                }
                if (inspectCurrentChatDetailFingerprint() != null) {
                    sessionComponents.inboxIdentity.releaseAvatarCaptureAfterProfileMiss(
                        pending,
                        MomoAvatarClickFailureReason.AVATAR_GESTURE_COMPLETED_BUT_PROFILE_NOT_OPENED,
                        onLog
                    )
                    return false
                }
                return true
            }

            InboxIdentityCaptureStage.WAITING_PROFILE -> {
                if (pending.profileScrollInFlight) {
                    if (ageMs <= SAYHI_PROFILE_SCROLL_TIMEOUT_MS) return true
                    profileTransaction.retireIdentityProfileScroll(pending, pending.anchor.taskId) {
                        pending.lastTransitionAtMs = System.currentTimeMillis()
                    }
                    return true
                }
                if (pending.isProfileScrollSettling(System.currentTimeMillis(), SAYHI_PROFILE_SCROLL_SETTLE_MS)) return true

                val dialogObservation = latestDialogWindowObservation()
                if (dialogObservation != null &&
                    rootAccess.isTargetWindowPresent(dialogObservation.windowId) != false
                ) {
                    submitInboxIdentityProfileBack(pending)
                    return true
                }

                if (!pending.profileReadCompleted) {
                    fun visitCurrent(): Boolean =
                        sessionComponents.inboxIdentity.pendingInboxIdentityCapture === pending &&
                            pending.stage == InboxIdentityCaptureStage.WAITING_PROFILE &&
                            receivedGreetingsWorkflow.greetingIdentityChildCurrent(pending.anchor)
                    val step = profileTransaction.advanceIdentityProfileCapture(
                        capture = pending,
                        taskId = pending.anchor.taskId,
                        ageMs = ageMs,
                        scan = TreeInspectionRequest(maxNodes = 1_800, maxDepth = 48,
                            maxDurationMs = 1_000L, allowVisibleWindowFallback = false,
                            textCapture = NodeTextCapture.EPHEMERAL),
                        finishUnavailableScan = false,
                        commandPrefix = "momo-inbox-profile-id-scroll",
                        description = "陌陌私人会话资料页身份字段只读上滑",
                        isReadCurrent = ::visitCurrent,
                        isScrollCurrent = ::visitCurrent,
                        onScrollReserved = { pending.lastTransitionAtMs = System.currentTimeMillis() },
                        onScrollSettled = { pending.lastTransitionAtMs = System.currentTimeMillis() }
                    )
                    if (!visitCurrent()) return true
                    val readout = when (step) {
                        IdentityProfileReadStep.Waiting -> return true
                        is IdentityProfileReadStep.SourcePage -> {
                            if (ageMs > SAYHI_PROFILE_PAGE_TIMEOUT_MS) {
                                sessionComponents.inboxIdentity.releaseAvatarCaptureAfterProfileMiss(
                                    pending, MomoAvatarClickFailureReason.PROFILE_PAGE_NOT_CONFIRMED, onLog
                                )
                                return false
                            }
                            return true
                        }
                        is IdentityProfileReadStep.Finished -> step.readout
                    }
                    pending.platformUserId = readout.value.takeIf {
                        readout.status == MomoPlatformIdentityStatus.CONFIRMED
                    }
                    pending.profileEntryVerified = pending.platformUserId != null
                    pending.profileIdentityConflict =
                        classifyMomoProfileIdentity(readout, null) == MomoIdentityVerificationResult.IDENTITY_CONFLICT
                    pending.profileReadCompleted = true
                    onLog("AI 联系人身份采集：资料页读取结束；status=${readout.status}；原始 ID 不写入运行日志；等待原会话返回证明")
                }

                submitInboxIdentityProfileBack(pending)
                return true
            }

            InboxIdentityCaptureStage.WAITING_LIST_RETURN -> {
                // The user may leave the chat detail manually before the profile
                // transaction has confirmed its expected return. Do not let this
                // stale identity transaction hide the message-list fingerprint:
                // the unified recovery router must be able to observe the new page
                // and decide whether the original task can resume.
                val confirmedTopLevel = if (currentActivity == MomoAppDescriptor.MAIN_ACTIVITY_CLASS ||
                    ageMs > SAYHI_PROFILE_PAGE_TIMEOUT_MS
                ) rootAccess.withActiveTargetRoot { root, window ->
                    // Local identity retirement consumes raw positive surface evidence,
                    // never the global entry route or its nested-page ownership decision.
                    inspectTopLevelSurfaceEvidence(root, window)?.takeIf { it.matches == 1 }
                } else null
                if (confirmedTopLevel?.privateList == true) {
                    sessionComponents.inboxIdentity.failPendingInboxIdentityCapture(
                        pending,
                        "MANUAL_RETURN_TO_MESSAGE_LIST",
                        onLog
                    )
                    onLog(
                        "AI 联系人身份采集[MANUAL_RETURN_DETECTED]：" +
                            "已离开聊天详情页；释放过期身份事务，允许统一页面恢复读取消息列表指纹"
                    )
                    return false
                }
                // The chat detail may be hosted by ChatActivity or wrapped by MaintabActivity.
                // Inspect the stable three-anchor chat fingerprint directly; calling
                // inspectChatPage() here would re-enter this pending transaction and keep
                // returning UNKNOWN.
                val restoredEvidence = inspectCurrentChatDetailFingerprint(pending.anchor.displayName)
                val restoredChat = restoredEvidence?.second
                val restoredTitle = extractChatPeerName(restoredChat?.chatTitleText)
                val anchorTitle = normalizeIdentityDisplayName(pending.anchor.displayName)
                val detailAnchor = pending.anchor as? ObservedDetailIdentityAnchor
                // Without list-row evidence, require the actual original chat window ID too.
                val originalDetailWindow = detailAnchor == null ||
                    (restoredEvidence?.first?.packageName == detailAnchor.sourceWindow.packageName &&
                        restoredEvidence?.first?.windowId == detailAnchor.sourceWindow.windowId)
                val restoredHeader = if (pending.anchor.taskId == "AI_REPLY_RECEIVED_GREETINGS") {
                    ChatSessionManagementPolicy.matchChatHeader(pending.anchor.displayName,
                        restoredChat?.chatTitleText) != null
                } else restoredTitle.isNotBlank() && anchorTitle.isNotBlank() && restoredTitle == anchorTitle
                val restored = restoredChat != null && originalDetailWindow && restoredHeader
                if (restored) {
                    if (!pending.profileReadCompleted) {
                        onLog("AI 身份回接[REQUEST_NOT_PRODUCED]：result=NOT_PRODUCED；reason=PROFILE_READ_NOT_COMPLETED")
                        sessionComponents.inboxIdentity.releaseAvatarCaptureAfterProfileMiss(
                            pending,
                            MomoAvatarClickFailureReason.PROFILE_PAGE_NOT_CONFIRMED,
                            onLog
                        )
                        return false
                    }
                    val verification = sessionComponents.inboxIdentity.completePendingInboxIdentityBinding(
                        pending,
                        pending.profileEntryVerified && pending.platformUserId != null,
                        onLog,
                        returnedToOriginalChat = true
                    ) ?: return false
                    pending.transitionAvatarClickState(if (verification == MomoIdentityVerificationResult.IDENTITY_VERIFIED)
                            MomoAvatarClickTransactionState.AVATAR_COMPLETED
                        else MomoAvatarClickTransactionState.AVATAR_RETRY_WAITING, "资料页读取结束且独立确认返回原聊天详情；identity=${verification.name}", onLog)
                    profileTransaction.recordIdentityProfileReturn(pending.anchor.taskId, pending.anchor.opaqueKey(),
                        requireNotNull(restoredEvidence).first, verification, "ORIGINAL_CHAT_VERIFIED",
                        when (verification) {
                            MomoIdentityVerificationResult.IDENTITY_VERIFIED -> "VERIFY_BUSINESS_HANDOFF"
                            MomoIdentityVerificationResult.IDENTITY_RETRYABLE -> "REACQUIRE_IDENTITY"
                            else -> "SKIP_CURRENT_TARGET"
                        })
                    onLog(
                        "AI 身份回接[REQUEST_PRODUCED]：result=PRODUCED；" +
                            "reason=ORIGINAL_CHAT_FINGERPRINT_AND_TITLE_VERIFIED；" +
                            "profileIdRead=${!pending.platformUserId.isNullOrBlank()}；不记录原始用户ID"
                    )
                    onLog("AI 联系人身份采集：已返回并确认原聊天详情页；task=${pending.anchor.taskId}；identity=${verification.name}；导航收据不等于已验证身份或回复完成")
                    return false
                }
                if (ageMs > SAYHI_PROFILE_PAGE_TIMEOUT_MS &&
                    (profileTransaction.isProfileSurfacePresent() ||
                        pending.personalVisit?.let { visit ->
                            observeNearbyPage()?.let { visit.owns(it, captureOcrTaskLease()) }
                        } == true) &&
                    confirmedTopLevel?.dynamicSignature == null &&
                    !receivedGreetingsWorkflow.isReceivedGreetingsListConfirmed() && restoredChat == null
                ) {
                    // A submitted BACK is not proof of departure. Keep the original
                    // identity and return evidence; the shared gate earns a fresh retry.
                    submitInboxIdentityProfileBack(pending)
                    return true
                }
                if (ageMs > SAYHI_PROFILE_PAGE_TIMEOUT_MS &&
                    (restoredChat != null || receivedGreetingsWorkflow.isReceivedGreetingsListConfirmed() ||
                        confirmedTopLevel?.dynamicSignature != null)
                ) {
                    sessionComponents.inboxIdentity.failPendingInboxIdentityCapture(
                        pending,
                        "RETURNED_WINDOW_NOT_ORIGINAL_CHAT_DETAIL",
                        onLog
                    )
                    onLog("AI 联系人身份采集：独立确认其他页面；原身份未获返回证明，不关联历史")
                    return false
                }
                // Missing/ambiguous return evidence is not identity failure.
                pending.profileBackRetryGate.invalidateSamples()
                return true
            }
        }
    }

    private fun submitInboxIdentityProfileBack(pending: PendingInboxIdentityCapture): Boolean {
        val stage = pending.stage
        if (pending.personalVisit != null && pending.profileReadCompleted) {
            return profileTransaction.advanceAiPersonalVisit(pending, {
                sessionComponents.inboxIdentity.pendingInboxIdentityCapture === pending &&
                    pending.stage == stage && receivedGreetingsWorkflow.greetingIdentityChildCurrent(pending.anchor)
            }) {
                pending.lastTransitionAtMs = System.currentTimeMillis()
                pending.stage = InboxIdentityCaptureStage.WAITING_LIST_RETURN
                onLog("AI 身份回接[REQUEST_WAITING]：result=NOT_PRODUCED；reason=AWAITING_VERIFIED_CHAT_RETURN")
            }
        }
        return profileTransaction.submitVerifiedProfileBackNavigation(
            capture = pending,
            ownerCurrent = {
                sessionComponents.inboxIdentity.pendingInboxIdentityCapture === pending &&
                    pending.stage == stage && receivedGreetingsWorkflow.greetingIdentityChildCurrent(pending.anchor)
            }
        ) { back ->
            pending.lastTransitionAtMs = System.currentTimeMillis()
            if (back.dialogHPresent) {
                pending.stage = InboxIdentityCaptureStage.WAITING_PROFILE
            } else {
                pending.stage = InboxIdentityCaptureStage.WAITING_LIST_RETURN
                onLog("AI 身份回接[REQUEST_WAITING]：result=NOT_PRODUCED；reason=AWAITING_VERIFIED_CHAT_RETURN")
            }
        }
    }

    /** A stop or new run invalidates every received-greetings gesture callback from its predecessor. */

    /**
     * Only volatile, adapter-owned received-greetings state is cleared here. Never erase
     * receivedGreetingsWorkflow.sayHiTraversalState checkpoints or the durable send/return journal.
     */
    override fun beginSessionManagement(): String? = runCatching {
        receivedGreetingsWorkflow.resetReceivedGreetingsRunState("BEGIN_RUN")
        sessionComponents.inboxIdentity.resetForRun()
        receivedGreetingsWorkflow.resetReceivedGreetingsProfileCapture()
        sessionComponents.sampleStore.beginRun().also { receivedGreetingsWorkflow.receivedGreetingsEntryPositionMemory.beginRun() }
    }.onFailure { error ->
        diagnostics.recordException(
            component = "MomoSocialAdapter",
            eventType = "sample_archive_begin_failed",
            message = "AI 会话样本归档初始化失败",
            error = error
        )
    }.getOrNull()

    override fun beginSessionManagementAsync(onComplete: (String?) -> Unit) {
        runCatching {
            receivedGreetingsWorkflow.resetReceivedGreetingsRunState("BEGIN_RUN")
            sessionComponents.inboxIdentity.resetForRun()
            receivedGreetingsWorkflow.resetReceivedGreetingsProfileCapture()
            sessionComponents.sampleStore.beginRunAsync { directory ->
                if (!directory.isNullOrBlank()) receivedGreetingsWorkflow.receivedGreetingsEntryPositionMemory.beginRun()
                onComplete(directory)
            }
        }.onFailure { error ->
            runCatching {
                diagnostics.recordException(
                    component = "MomoSocialAdapter",
                    eventType = "sample_archive_begin_failed",
                    message = "AI 会话样本归档初始化失败",
                    error = error
                )
            }
            onComplete(null)
        }
    }

    /** Called by the Service log boundary; records only while an AI collection run is open. */
    fun recordRuntimeLog(message: String) {
        sessionComponents.sampleStore.recordRuntimeLog(message)
    }

    override fun recordAccessibilityEvent(event: AccessibilityEventEnvelope) {
        receivedGreetingsWorkflow.handleSayHiRowTapClickEvidence(event)
        sessionComponents.sampleStore.recordAccessibilityEvent(event)
    }

    override fun finishSessionManagement(): String? {
        receivedGreetingsWorkflow.resetReceivedGreetingsRunState("FINISH_RUN")
        sessionComponents.inboxIdentity.resetForRun()
        receivedGreetingsWorkflow.resetReceivedGreetingsProfileCapture()
        return runCatching { sessionComponents.sampleStore.finishRun() }.getOrNull()
    }

    override fun finishSessionManagementAsync(expectedRunDirectory: String?, onComplete: (String?) -> Unit) {
        runCatching {
            receivedGreetingsWorkflow.resetReceivedGreetingsRunState("FINISH_RUN")
            sessionComponents.inboxIdentity.resetForRun()
            receivedGreetingsWorkflow.resetReceivedGreetingsProfileCapture()
        }.onFailure { error ->
            runCatching {
                diagnostics.recordException(
                    component = "MomoSocialAdapter",
                    eventType = "sample_archive_finish_failed",
                    message = "AI 会话运行状态清理失败；仍继续关闭并封存原样本目录",
                    error = error
                )
            }
        }
        sessionComponents.sampleStore.finishRunAsync(expectedRunDirectory, onComplete)
    }

    override fun blockSessionIdentityKey(sessionKey: String) {
        sessionComponents.sampleStore.blockSessionIdentityKey(sessionKey)
    }

    override fun isSessionIdentityBlocked(sessionKey: String): Boolean =
        sessionComponents.sampleStore.isSessionIdentityBlocked(sessionKey)

    override fun persistVerifiedSessionListMetadata(snapshot: ChatPageSnapshot): Boolean {
        // The same sample store and schema are used. Do not skip visual evidence
        // when any selectable row still has a weak or missing platform identity.
        if (snapshot.chatListCandidates.none(PrivateMessageSessionSelectionPolicy::isEligible) ||
            snapshot.chatListCandidates.any {
                PrivateMessageSessionSelectionPolicy.isEligible(it) &&
                    (it.contactIdentity?.confidence != ContactIdentityConfidence.PLATFORM_ID_VERIFIED ||
                        it.contactIdentity?.contactId.isNullOrBlank())
            }
        ) return false
        return runCatching {
            sessionComponents.sampleStore.persistSessionList(snapshot) > 0
        }.getOrDefault(false)
    }

    override fun captureSessionListSample(
        snapshot: ChatPageSnapshot,
        onComplete: (String?) -> Unit
    ) {
        val sampleIndex = runCatching {
            sessionComponents.sampleStore.persistSessionList(snapshot)
        }.getOrDefault(0)
        val capture = screenshotCapture
        if (capture == null || sampleIndex <= 0) {
            onComplete(null)
            return
        }
        MonitorOverlay.acquireObservationVisibility(context) { observationLease ->
            runCatching {
                capture.captureActiveDisplay(snapshot.packageName, snapshot.activityClass) { frame ->
                    val path = if (frame == null) null else try {
                        sessionComponents.sampleStore.saveBitmap("session_list_$sampleIndex", frame.bitmap)
                    } finally {
                        runCatching { frame.bitmap.recycle() }
                        frame.close()
                    }
                    try {
                        sessionComponents.sampleStore.persistSessionListScreenshot(sampleIndex, path, snapshot)
                        onComplete(path)
                    } finally {
                        observationLease.close()
                    }
                }
            }.onFailure {
                observationLease.close()
                onComplete(null)
            }
        }
    }

    override fun resolveSessionTapBounds(
        snapshot: ChatPageSnapshot,
        candidate: ChatListCandidateSnapshot
    ): ScreenRect? {
        if (snapshot.pageKind != ChatPageKind.CHAT_LIST ||
            snapshot.packageName != targetPackage ||
            candidate.rowTarget.window.packageName != targetPackage ||
            !candidate.rowBoundsValid || !candidate.intersectsViewport ||
            !candidate.fullyInsideViewport || !candidate.hasReadableName
        ) return null

        return rootAccess.withActiveTargetRoot { root, window ->
            if (!sameMomoWindowGeneration(window, candidate.rowTarget.window) ||
                safeString { root.packageName?.toString().orEmpty() } != targetPackage
            ) return@withActiveTargetRoot null

            var current: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(root)
            try {
                for (index in candidate.rowTarget.path.childIndices) {
                    val parent = current ?: return@withActiveTargetRoot null
                    val child = safeNode { parent.getChild(index) }
                    runCatching { parent.recycle() }
                    current = child
                    if (child == null) return@withActiveTargetRoot null
                }
                val row = current ?: return@withActiveTargetRoot null
                val actualClass = safeString { row.className?.toString().orEmpty() }
                val actualViewId = safeString { row.viewIdResourceName.orEmpty() }
                val bounds = Rect()
                runCatching { row.getBoundsInScreen(bounds) }
                val currentBounds = bounds.toScreenRect()
                val viewport = snapshot.chatListViewport
                val geometryMatches = viewport != null &&
                    MomoChatListSessionPolicy.hasValidBounds(currentBounds) &&
                    MomoChatListSessionPolicy.fullyInsideViewport(currentBounds, viewport) &&
                    abs(currentBounds.left - candidate.rowBounds.left) <= SESSION_ROW_BOUNDS_TOLERANCE_PX &&
                    abs(currentBounds.top - candidate.rowBounds.top) <= SESSION_ROW_BOUNDS_TOLERANCE_PX &&
                    abs(currentBounds.right - candidate.rowBounds.right) <= SESSION_ROW_BOUNDS_TOLERANCE_PX &&
                    abs(currentBounds.bottom - candidate.rowBounds.bottom) <= SESSION_ROW_BOUNDS_TOLERANCE_PX
                if (!geometryMatches ||
                    (candidate.rowTarget.expectedViewId != null && actualViewId != candidate.rowTarget.expectedViewId) ||
                    (candidate.rowTarget.expectedClassName != null && actualClass != candidate.rowTarget.expectedClassName) ||
                    !safeBoolean { row.isEnabled } || !safeBoolean { row.isClickable }
                ) return@withActiveTargetRoot null

                val namePath = candidate.nameNodePath ?: return@withActiveTargetRoot null
                val nameNode = chatComponents.listSessionExtractor.resolveLocalPath(row, namePath.childIndices.drop(candidate.rowTarget.path.childIndices.size))
                    ?: return@withActiveTargetRoot null
                try {
                    val currentName = safeString { nameNode.text?.toString().orEmpty() }
                        .ifBlank { safeString { nameNode.contentDescription?.toString().orEmpty() } }
                        .trim()
                    if (currentName != candidate.nameText?.trim()) return@withActiveTargetRoot null
                } finally {
                    runCatching { nameNode.recycle() }
                }
                // Reacquire the floating control's current physical bounds immediately before
                // returning a tap region. A row overlapping the control is restricted to the
                // largest remaining rectangle; an incomplete overlay scan fails closed.
                val overlay = chatComponents.listSessionExtractor.inspectAiFinderFloatingOverlay(root, targetPackage)
                if (!overlay.complete) return@withActiveTargetRoot null
                if (!overlay.foundVisible) {
                    currentBounds
                } else {
                    MomoChatListSessionPolicy.largestSafeSubRect(
                        bounds = currentBounds,
                        excludedBounds = overlay.bounds,
                        minimumWidth = MIN_SAFE_SESSION_TAP_WIDTH_PX,
                        minimumHeight = MIN_SAFE_SESSION_TAP_HEIGHT_PX
                    )
                }
            } finally {
                runCatching { current?.recycle() }
            }
        }
    }

    override fun resolveFireTapBounds(
        snapshot: ChatPageSnapshot,
        candidate: ChatListCandidateSnapshot
    ): ScreenRect? {
        val firePath = candidate.fireNodePath ?: return null
        if (snapshot.pageKind != ChatPageKind.CHAT_LIST ||
            snapshot.packageName != targetPackage ||
            !candidate.rowBoundsValid || !candidate.fullyInsideViewport ||
            !candidate.hasReadableName
        ) return null
        return rootAccess.withActiveTargetRoot { root, window ->
            if (!sameMomoWindowGeneration(window, candidate.rowTarget.window) ||
                safeString { root.packageName?.toString().orEmpty() } != targetPackage
            ) return@withActiveTargetRoot null
            var current: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(root)
            try {
                for (index in firePath.childIndices) {
                    val parent = current ?: return@withActiveTargetRoot null
                    val child = safeNode { parent.getChild(index) }
                    runCatching { parent.recycle() }
                    current = child
                    if (child == null) return@withActiveTargetRoot null
                }
                val fire = current ?: return@withActiveTargetRoot null
                val viewId = safeString { fire.viewIdResourceName.orEmpty() }
                val bounds = Rect()
                runCatching { fire.getBoundsInScreen(bounds) }
                val liveBounds = bounds.toScreenRect()
                if (!MomoChatListSessionPolicy.isFireFeatureViewId(viewId) ||
                    !MomoChatListSessionPolicy.hasValidBounds(liveBounds) ||
                    !MomoChatListSessionPolicy.fullyInsideViewport(liveBounds, snapshot.chatListViewport ?: return@withActiveTargetRoot null) ||
                    candidate.fireBounds?.let { expected ->
                        abs(expected.left - liveBounds.left) > SESSION_ROW_BOUNDS_TOLERANCE_PX ||
                            abs(expected.top - liveBounds.top) > SESSION_ROW_BOUNDS_TOLERANCE_PX ||
                            abs(expected.right - liveBounds.right) > SESSION_ROW_BOUNDS_TOLERANCE_PX ||
                            abs(expected.bottom - liveBounds.bottom) > SESSION_ROW_BOUNDS_TOLERANCE_PX
                    } == true
                ) return@withActiveTargetRoot null
                liveBounds
            } finally {
                runCatching { current?.recycle() }
            }
        }
    }

    override fun resolveChatDetailSearchSwipeViewport(
        snapshot: ChatPageSnapshot,
        observedListBounds: ScreenRect
    ): ScreenRect? {
        if (snapshot.pageKind != ChatPageKind.CHAT_DETAIL_CANDIDATE ||
            snapshot.packageName != targetPackage || observedListBounds.isEmpty ||
            sessionComponents.inboxIdentity.pendingInboxIdentityCapture != null ||
            receivedGreetingsWorkflow.sayHiGestureInFlight || receivedGreetingsWorkflow.receivedGreetingsEntrySearchGestureInFlight ||
            receivedGreetingsWorkflow.sayHiNavigationFlowController.receivedGreetingsEntryTapPending ||
            receivedGreetingsWorkflow.sayHiNavigationFlowController.sayHiCardListTapPending
        ) return null
        val target = snapshot.messageListTarget ?: return null
        val expectedWindow = target.window
        if (snapshot.inputFieldTarget?.window?.let { it != expectedWindow } == true ||
            snapshot.nodeTreeProbeWalkIncomplete ||
            target.expectedViewId != MomoChatPageContract.MESSAGE_LIST_VIEW_ID ||
            target.expectedClassName != MomoChatPageContract.MESSAGE_LIST_CLASS_NAME
        ) return null
        return rootAccess.withActiveTargetRoot { root, window ->
            if (!sameMomoWindowGeneration(window, expectedWindow) ||
                !accessibilityGateway.isWindowCurrent(window) ||
                safeString { root.packageName?.toString().orEmpty() } != targetPackage ||
                sessionComponents.inboxIdentity.pendingInboxIdentityCapture != null
            ) return@withActiveTargetRoot null
            val inspection = chatComponents.pageInspector.inspectRoot(
                root = AccessibilityNodeInfo.obtain(root), targetPackage = targetPackage,
                activityClass = window.activityClass
            )
            val expectedPeer = extractChatPeerName(snapshot.chatTitleText)
            if (inspection.pageType != MomoChatPageType.CHAT_DETAIL_CANDIDATE ||
                !inspection.hasStableChatDetailFingerprint || expectedPeer.isBlank() ||
                extractChatPeerName(inspection.chatTitleText) != expectedPeer
            ) return@withActiveTargetRoot null
            // Resolve the canonical live list again; never use a stored path or avatar.
            val matches = runCatching {
                root.findAccessibilityNodeInfosByViewId(MomoChatPageContract.MESSAGE_LIST_VIEW_ID)
            }.getOrNull() ?: return@withActiveTargetRoot null
            val viewport = try {
                val node = matches.filter {
                    safeBoolean { it.isVisibleToUser } &&
                        safeString { it.viewIdResourceName.orEmpty() } == MomoChatPageContract.MESSAGE_LIST_VIEW_ID &&
                        safeString { it.className?.toString().orEmpty() } == MomoChatPageContract.MESSAGE_LIST_CLASS_NAME
                }.singleOrNull() ?: return@withActiveTargetRoot null
                if (!safeBoolean { node.isScrollable }) return@withActiveTargetRoot null
                val rect = Rect()
                if (runCatching { node.getBoundsInScreen(rect) }.isFailure) return@withActiveTargetRoot null
                ScreenRect(rect.left, rect.top, rect.right, rect.bottom)
            } finally {
                matches.forEach { runCatching { it.recycle() } }
            }
            if (viewport != observedListBounds || viewport.width < MomoSocialAdapterSettings.MIN_SAFE_SESSION_SWIPE_WIDTH_PX ||
                viewport.height < MomoSocialAdapterSettings.MIN_SAFE_SESSION_SWIPE_HEIGHT_PX
            ) return@withActiveTargetRoot null
            val overlay = chatComponents.listSessionExtractor.inspectAiFinderFloatingOverlay(root, targetPackage)
            if (!overlay.complete) return@withActiveTargetRoot null
            if (!overlay.foundVisible) viewport else MomoChatListSessionPolicy.largestSafeSubRect(
                bounds = viewport,
                excludedBounds = overlay.bounds,
                minimumWidth = MomoSocialAdapterSettings.MIN_SAFE_SESSION_SWIPE_WIDTH_PX,
                minimumHeight = MomoSocialAdapterSettings.MIN_SAFE_SESSION_SWIPE_HEIGHT_PX
            )
        }
    }

    override fun resolveSessionListSwipeViewport(snapshot: ChatPageSnapshot): ScreenRect? {
        if (snapshot.pageKind != ChatPageKind.CHAT_LIST ||
            snapshot.packageName != targetPackage
        ) return null
        val viewport = snapshot.chatListViewport ?: return null
        val expectedWindow = snapshot.messageListTarget?.window
            ?: snapshot.chatListCandidates.firstOrNull()?.rowTarget?.window
            ?: snapshot.sessionListNavigationTarget?.nodeTarget?.window
            ?: return null
        return rootAccess.withActiveTargetRoot { root, window ->
            if (!sameMomoWindowGeneration(window, expectedWindow) ||
                safeString { root.packageName?.toString().orEmpty() } != targetPackage
            ) return@withActiveTargetRoot null
            val overlay = chatComponents.listSessionExtractor.inspectAiFinderFloatingOverlay(root, targetPackage)
            if (!overlay.complete) return@withActiveTargetRoot null
            val auxiliaryBands = chatComponents.listSessionExtractor.findVisibleAuxiliaryRecyclerBounds(root, viewport, targetPackage)
                ?: return@withActiveTargetRoot null
            val mainListBand = MomoChatListSessionPolicy.largestVerticalBandExcluding(
                bounds = viewport,
                excludedBounds = auxiliaryBands,
                minimumWidth = MomoSocialAdapterSettings.MIN_SAFE_SESSION_SWIPE_WIDTH_PX,
                minimumHeight = MomoSocialAdapterSettings.MIN_SAFE_SESSION_SWIPE_HEIGHT_PX
            ) ?: return@withActiveTargetRoot null
            if (!overlay.foundVisible) {
                mainListBand
            } else {
                MomoChatListSessionPolicy.largestSafeSubRect(
                    bounds = mainListBand,
                    excludedBounds = overlay.bounds,
                    minimumWidth = MomoSocialAdapterSettings.MIN_SAFE_SESSION_SWIPE_WIDTH_PX,
                    minimumHeight = MomoSocialAdapterSettings.MIN_SAFE_SESSION_SWIPE_HEIGHT_PX
                )
            }
        }
    }

    override fun persistChatSample(
        snapshot: ChatPageSnapshot,
        batch: ChatMessageBatch,
        sessionName: String?
    ): Int = persistChatSample(snapshot, batch, sessionName, null)

    override fun persistChatSample(
        snapshot: ChatPageSnapshot,
        batch: ChatMessageBatch,
        sessionName: String?,
        contactIdentity: ContactRowIdentity?
    ): Int {
        val sampleIndex = runCatching {
            sessionComponents.sampleStore.persistChatBatch(
                snapshot = snapshot,
                batch = batch,
                sessionName = sessionName,
                contactIdentity = contactIdentity,
                greetingRowKeyHash = receivedGreetingsWorkflow.receivedGreetingsCurrentRowKeyHash(),
                greetingIdentityStatus = receivedGreetingsWorkflow.receivedGreetingsCurrentIdentityStatus()
            )
        }.getOrDefault(0)
        persistConversationMessagesIfVerified(snapshot, batch, sessionName, contactIdentity)
        // Structural-only or non-text conversations can have no OCR targets. Still preserve a
        // full-screen reference image for those samples so the exported record is reviewable.
        if (sampleIndex > 0 && batch.sampleScreenshotPath.isNullOrBlank()) {
            val capture = screenshotCapture
            if (capture != null) {
                MonitorOverlay.acquireObservationVisibility(context) { observationLease ->
                    runCatching {
                        capture.captureActiveDisplay(snapshot.packageName, snapshot.activityClass) { frame ->
                            val path = if (frame == null) null else try {
                                sessionComponents.sampleStore.saveBitmap("chat_screen_$sampleIndex", frame.bitmap)
                            } finally {
                                runCatching { frame.bitmap.recycle() }
                                frame.close()
                            }
                            try {
                                sessionComponents.sampleStore.persistChatScreenshot(
                                    sampleIndex,
                                    path,
                                    "structural_read_without_ocr_capture"
                                )
                            } finally {
                                observationLease.close()
                            }
                        }
                    }.onFailure { observationLease.close() }
                }
            }
        }
        return sampleIndex
    }

    /** 使用当前行或昵称找回的已采集平台联系人身份保存消息。 */
    private fun persistConversationMessagesIfVerified(
        snapshot: ChatPageSnapshot,
        batch: ChatMessageBatch,
        sessionName: String?,
        identity: ContactRowIdentity?
    ) {
        val contactId = identity?.contactId?.takeIf(String::isNotBlank) ?: return
        if (identity.confidence != ContactIdentityConfidence.PLATFORM_ID_VERIFIED) return
        if (batch.windowSessionKey.isNullOrBlank()) return
        // Persist only payloads admitted by the collection owner's exact row evidence.
        val confirmedMessages = batch.messages.filter(batch::hasConfirmedChatRow)
        if (confirmedMessages.isEmpty()) return

        val inputs = confirmedMessages.map { message ->
            ConversationMessageInput(
                messageFingerprint = message.stableLogicalMessageId,
                direction = message.direction.name,
                type = message.type.name,
                content = message.content,
                contentQuality = message.contentQuality.name,
                directionEvidence = message.directionEvidence.name,
                bounds = message.bounds,
                contentRevision = message.effectiveContentRevision,
                observationBatchId = batch.effectiveObservationBatchId,
                observationRowIndex = message.observationRowIndex
            )
        }
        runCatching {
            conversationRepository.persistMessages(
                contactId = contactId,
                conversationId = "momo-direct-$contactId",
                identityConfidence = identity.confidence.name,
                capturedAtMillis = batch.capturedAtMillis,
                messages = inputs
            )
        }.onSuccess { result ->
            if (result.insertedCount > 0 || result.rejectedCount > 0) {
                onLog(
                    "会话消息本地存储：新增=${result.insertedCount}；" +
                        "重复观察=${result.duplicateObservationCount}；拒绝=${result.rejectedCount}；" +
                        "身份可信级别=${identity.confidence.name}"
                )
            }
        }.onFailure {
            onLog("会话消息本地持久化失败；未记录消息正文")
        }
    }

    override fun persistChatHeaderValidationDiagnostic(
        snapshot: ChatPageSnapshot,
        expectedSessionName: String?,
        matched: Boolean,
        expectedCandidate: ChatListCandidateSnapshot?
    ) {
        runCatching {
            sessionComponents.sampleStore.persistChatHeaderValidationDiagnostic(
                snapshot, expectedSessionName, matched, expectedCandidate
            )
        }
    }

    override fun navigateBackToSessionList(): GlobalActionEvidence =
        NavigationTransactionPolicy.notDispatched("ASYNC_CHAT_RETURN_REQUIRED")

    override fun navigateBackToSessionList(
        commandId: String,
        ownerCurrent: () -> Boolean,
        sourceCurrent: () -> Boolean,
        onResult: (GlobalActionEvidence) -> Unit
    ) = submitChatActivityReturn(
        reason = "普通聊天消息采集完成",
        commandId = commandId,
        ownerCurrent = ownerCurrent,
        sourceCurrent = sourceCurrent
    ) { _, receipt -> onResult(receipt) }

    override fun refreshKnownChatRegions(previous: ChatPageSnapshot): ChatRegionSnapshot {
        val messageListTarget = previous.messageListTarget
        val inputFieldTarget = previous.inputFieldTarget
        val previousWindow = messageListTarget?.window
            ?: inputFieldTarget?.window
        val bothTargetsShareWindow = messageListTarget == null ||
            inputFieldTarget == null ||
            messageListTarget.window == inputFieldTarget.window
        if (previousWindow == null || !bothTargetsShareWindow) {
            return ChatRegionSnapshot(false, 0, 0, 0, 0, false)
        }

        val previousInspection = MomoChatPageContract.previousRegionInspection(previous, messageListTarget, inputFieldTarget)

        return rootAccess.withActiveTargetRoot { root, currentWindow ->
            // Node paths are meaningful only inside the exact window generation in which
            // they were observed. A page transition requests a full, bounded inspection.
            if (currentWindow != previousWindow) {
                return@withActiveTargetRoot ChatRegionSnapshot(false, 0, 0, 0, 0, false)
            }
            val refreshed = chatComponents.pageInspector.inspectKnownChatRegions(
                root = AccessibilityNodeInfo.obtain(root),
                targetPackage = targetPackage,
                previous = previousInspection
            )
            MomoChatPageContract.refreshedRegionSnapshot(refreshed)
        } ?: ChatRegionSnapshot(false, 0, 0, 0, 0, false)
    }

    override fun invalidateOcrRecognitionReuse() {
        messageComponents.invalidateRecognitionReuse()
    }

    override fun readRecentMessages(page: ChatPageSnapshot, limit: Int): ChatMessageBatch =
        messageComponents.reader.readRecentMessages(page, limit)

    override fun readRecentMessagesStructureAsync(
        page: ChatPageSnapshot,
        limit: Int,
        onResult: (ChatMessageBatch) -> Unit
    ) {
        // Structural stage only. In particular, do not acquire the screenshot/OCR processor
        // here: identity navigation and chat-page restoration must complete first.
        onResult(runCatching {
            messageComponents.reader.readRecentMessages(page, limit)
        }.getOrElse {
            messageComponents.reader.structuralReadFailure()
        })
    }

    override fun readRecentMessagesAsync(
        page: ChatPageSnapshot,
        limit: Int,
        onResult: (ChatMessageBatch) -> Unit
    ) = readRecentMessagesAsync(page, limit, { true }, onResult)

    override fun readRecentMessagesAsync(
        page: ChatPageSnapshot,
        limit: Int,
        isRequestCurrent: () -> Boolean,
        onResult: (ChatMessageBatch) -> Unit
    ) = messageComponents.readRecentMessagesWithOcr(page, limit, false, isRequestCurrent, null, onResult)

    override fun readRecentMessagesForSendConfirmationAsync(
        page: ChatPageSnapshot,
        limit: Int,
        isRequestCurrent: () -> Boolean,
        confirmedBaselineObservationId: String?,
        onResult: (ChatMessageBatch) -> Unit
    ) = messageComponents.readRecentMessagesWithOcr(page, limit, true, isRequestCurrent, confirmedBaselineObservationId, onResult)


    fun close() { messageComponents.close() }

    private fun Rect.toScreenRect() = ScreenRect(left, top, right, bottom)

    private inline fun safeString(block: () -> String): String = runCatching(block).getOrDefault("")
    private fun safeBoolean(block: () -> Boolean): Boolean = runCatching(block).getOrDefault(false)
    private fun safeNode(block: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo? = runCatching(block).getOrNull()

    internal companion object {
        private const val NAVIGATION_EVIDENCE_INTERVAL_MS = 2_000L
        private const val INBOX_IDENTITY_TAP_TIMEOUT_MS = 6_000L
        private const val SEND_TAP_DURATION_MS = 90L

        private const val MOMO_DYNAMIC_TAB_LABEL = "动态"
        private const val MOMO_NEARBY_TAB_LABEL = "附近"
        private const val MOMO_AI_TAB_LABEL = "AI小陌"
        private const val MOMO_HOME_TAB_LABEL = "首页"
        private val MOMO_HOME_NAV_LABELS = setOf("首页", "附近", "消息", "我的", "直播", "动态")
        private val MOMO_HOME_TAB_CONTAINER_VIEW_ID_SUFFIXES = setOf("maintab_layout_nearby")
        private const val HOME_NAV_LOWER_BAND_RATIO = 0.72f
        private val DYNAMIC_TAB_LABELS = setOf(
            MOMO_DYNAMIC_TAB_LABEL,
            MOMO_NEARBY_TAB_LABEL,
            MOMO_AI_TAB_LABEL
        )
        private const val DYNAMIC_TAB_UPPER_BAND_RATIO = 0.28f
        private const val DYNAMIC_TAB_ROW_TOLERANCE_DP = 48
        private const val DYNAMIC_TAB_CONTENT_GAP_DP = 8
        private const val TAB_TARGET_MATCH_TOLERANCE_DP = 18
        private const val MAX_TAB_CLICK_TARGET_HEIGHT_RATIO = 0.24f
        private const val MAX_TAB_CLICK_ANCESTOR_DEPTH = 5
        private const val SESSION_ROW_BOUNDS_TOLERANCE_PX = 8
        private const val PAGE_FINGERPRINT_MAX_NODES = 500
        private const val MAX_POPUP_SAFETY_INCOMPLETE_ATTEMPTS = 3
        private const val POPUP_SAFETY_SCAN_DIAGNOSTIC_NODE_THRESHOLD = 350
        private const val POPUP_SAFETY_SCAN_DIAGNOSTIC_DURATION_MS = 300L
        private const val FINGERPRINT_SIZE_BUCKET_PX = 24
        private const val MIN_LIST_WIDTH_RATIO = 0.58f
        private const val MIN_LIST_HEIGHT_RATIO = 0.28f
        private const val MIN_SAFE_SESSION_TAP_WIDTH_PX = 80
        private const val MIN_SAFE_SESSION_TAP_HEIGHT_PX = 48

        private fun createDefaultConfig(): Config = Config(
            page = MomoPageInspector.Config(
                targetPackage = MomoAppDescriptor.PACKAGE_NAME,
                homeNavLabels = MOMO_HOME_NAV_LABELS,
                homeTabLabel = MOMO_HOME_TAB_LABEL,
                homeNavLowerBandRatio = HOME_NAV_LOWER_BAND_RATIO,
                dynamicTabLabels = DYNAMIC_TAB_LABELS,
                dynamicTabLabel = MOMO_DYNAMIC_TAB_LABEL,
                nearbyTabLabel = MOMO_NEARBY_TAB_LABEL,
                aiTabLabel = MOMO_AI_TAB_LABEL,
                dynamicTabUpperBandRatio = DYNAMIC_TAB_UPPER_BAND_RATIO,
                dynamicTabRowToleranceDp = DYNAMIC_TAB_ROW_TOLERANCE_DP,
                dynamicTabContentGapDp = DYNAMIC_TAB_CONTENT_GAP_DP,
                pageFingerprintMaxNodes = PAGE_FINGERPRINT_MAX_NODES,
                fingerprintSizeBucketPx = FINGERPRINT_SIZE_BUCKET_PX,
                minListWidthRatio = MIN_LIST_WIDTH_RATIO,
                minListHeightRatio = MIN_LIST_HEIGHT_RATIO
            ),
            navigation = MomoNavigationController.Config(
                maxScanNodes = PAGE_FINGERPRINT_MAX_NODES,
                tabTargetMatchToleranceDp = TAB_TARGET_MATCH_TOLERANCE_DP,
                maxClickTargetHeightRatio = MAX_TAB_CLICK_TARGET_HEIGHT_RATIO,
                maxAncestorDepth = MAX_TAB_CLICK_ANCESTOR_DEPTH,
                homeTabContainerViewIdSuffixes = MOMO_HOME_TAB_CONTAINER_VIEW_ID_SUFFIXES
            ),
            popupMaxScanNodes = PAGE_FINGERPRINT_MAX_NODES,
            feedGesture = MomoFeedGestureController.Config(
                minListWidthRatio = MIN_LIST_WIDTH_RATIO,
                minListHeightRatio = MIN_LIST_HEIGHT_RATIO,
                maxNodesPerScan = AccessibilityTreeLimits.MAX_NODES_PER_SCAN
            )
        )
    }
}

internal fun projectObservedBrowsePage(
    window: WindowRef, pageKind: BrowsePageKind, fingerprint: String,
    confidence: Int, reason: String, nodeCount: Int = 0
): BrowsePageEvidence {
    val current = window.takeIf { confidence >= 80 && pageKind != BrowsePageKind.UNKNOWN &&
        fingerprint.isNotBlank() && it.windowId >= 0 }
    return BrowsePageEvidence(
        window.packageName, window.activityClass, pageKind, fingerprint, confidence, reason, nodeCount,
        windowId = current?.windowId,
        locationWindow = current?.takeIf { pageKind == BrowsePageKind.LOCATION_FEED },
        observedWindow = current
    )
}
