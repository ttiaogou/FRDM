package com.freedom.adapters.social.momo.receivedgreetings

import com.freedom.adapters.social.momo.*
import com.freedom.adapters.social.momo.receivedgreetings.EntryTargetStabilityResult
import com.freedom.adapters.social.momo.receivedgreetings.sample.MomoReceivedGreetingsSampleRecorder
import com.freedom.adapters.social.momo.shared.page.MomoReceivedGreetingsSurfaceFingerprint
import com.freedom.adapters.social.momo.shared.MomoSocialAdapterSettings
import com.freedom.adapters.social.momo.shared.MomoAiTaskPlatformHooks
import com.freedom.adapters.social.momo.shared.MomoTaskCardEvidence
import com.freedom.adapters.social.momo.shared.navigation.MomoNavigationController
import com.freedom.core.runtime.TaskLease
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
import com.freedom.adapters.social.momo.shared.navigation.MomoNavigationEvidenceInspector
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
import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiTraversalCheckpointStore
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


internal class MomoReceivedGreetingsWorkflow(private val host: MomoReceivedGreetingsWorkflowHost) : ReceivedGreetingsPagePort, MomoAiTaskPlatformHooks {
    private val sampleRecorder = MomoReceivedGreetingsSampleRecorder(host.sampleStore)

    // The task owns all live page/command decisions. The common adapter receives only current evidence.
    override fun isProfileScrollPending(windowId: Int): Boolean =
        sayHiReadOnlyStage == SayHiReadOnlyStage.PROFILE_SCROLL_PENDING &&
            sayHiSelectedGreeting != null && greetingProfile.profileScrollInFlight &&
            greetingProfile.profileScrollWindowId == windowId

    override fun profileScrollWindowId(): Int = greetingProfile.profileScrollWindowId

    override fun inspectCardEvidence(
        currentActivity: String,
        rootWindowId: Int,
        window: WindowRef?,
        commandId: String?
    ): MomoTaskCardEvidence? {
        if (!sayHiNavigationFlowController.isWaitingForCard() &&
            !sayHiNavigationFlowController.isWaitingForReceivedList() &&
            currentActivity != MomoSayHiPageContract.CARD_ACTIVITY
        ) return null
        val card = (inspectSayHiCardListTapTarget() as? SayHiCardListTapInspection.Ready)?.takeIf {
            it.tree.window.windowId == rootWindowId && it.tree.window.activityClass == currentActivity &&
                host.accessibilityGateway.isWindowCurrent(it.tree.window)
        } ?: return null
        val cardLease = if (commandId != null) host.captureOcrTaskLease() else null
        val cardCommandConfirmed = window != null && card.tree.window == window &&
            commandId != null && cardLease?.taskId == "AI_REPLY_RECEIVED_GREETINGS" &&
            host.isAiReplyUiOperationOwned() && host.isBoundAiReplyUiOperationOwned(cardLease) &&
            sayHiNavigationFlowController.ownsCardListRequest(
                commandId, sayHiWindowStabilityKey(card.tree), sayHiCardTargetSignature(card.target)
            )
        return MomoTaskCardEvidence(card.tree.window, cardCommandConfirmed)
    }

    override fun ownsObservedCardWindow(window: WindowRef): Boolean =
        (sayHiNavigationFlowController.isWaitingForCard() ||
            sayHiNavigationFlowController.isWaitingForReceivedList()) &&
            (inspectSayHiCardListTapTarget() as? SayHiCardListTapInspection.Ready)
                ?.let { it.tree.window == window && host.accessibilityGateway.isWindowCurrent(window) } == true

    override fun hasPendingIdentityNavigation(): Boolean = hasPendingReceivedGreetingsIdentityNavigation()

    override fun identityChildCurrent(anchor: InboxIdentityAnchor): Boolean = greetingIdentityChildCurrent(anchor)

    override fun matchesIdentityHeader(anchor: ObservedDetailIdentityAnchor, title: String?): Boolean =
        ChatSessionManagementPolicy.matchChatHeader(anchor.displayName, title) != null

    override fun personalVisit(lease: TaskLease): MomoProfileCapture.PersonalVisit? =
        greetingProfile.personalVisit?.takeIf {
            lease.taskId == "AI_REPLY_RECEIVED_GREETINGS" && sayHiSelectedGreeting != null &&
                greetingProfile.profileReadCompleted &&
                sayHiReadOnlyStage in setOf(SayHiReadOnlyStage.WAITING_PROFILE, SayHiReadOnlyStage.PROFILE_BACK_PENDING)
        }

    override fun finishIdentityRecheck() = finishGreetingDetailIdentityRecheck()

    override fun bypassGenericChatInspection(isListSurface: Boolean): Boolean {
        if (sayHiNavigationFlowController.shouldUseDedicatedReceivedListInspector(isListSurface)) {
            if (!sayHiGenericChatInspectionBypassActive) {
                sayHiGenericChatInspectionBypassActive = true
                host.onLog(
                    "收到招呼列表快照隔离：跳过通用 CHAT_PAGE 全树扫描；" +
                        "节点采集统一交由受手势/快照闸门保护的外层 listview 与内层 card_list 精确检查"
                )
            }
            return true
        }
        sayHiGenericChatInspectionBypassActive = false
        return false
    }

    override fun observeChatPage(snapshot: ChatPageSnapshot) {
        val previousEntryPosition = receivedGreetingsEntryPositionMemory.position
        val previousEntryPositionReason = receivedGreetingsEntryPositionMemory.reason
        val observedEntryPosition = receivedGreetingsEntryPositionMemory.observe(snapshot)
        val observedEntryPositionReason = receivedGreetingsEntryPositionMemory.reason
        if (previousEntryPosition != observedEntryPosition || previousEntryPositionReason != observedEntryPositionReason) {
            host.onLog("收到的招呼入口位置记忆[OBSERVED]：" +
                "previous=" + previousEntryPosition.name + ";position=" + observedEntryPosition.name +
                ";reason=" + observedEntryPositionReason.name +
                ";searchPosition=" + receivedGreetingsEntryPositionMemory.searchPosition().name)
        }
    }

    override fun hasPendingGesture(): Boolean =
        sayHiGestureInFlight || sayHiNavigationFlowController.receivedGreetingsEntryTapPending ||
            receivedGreetingsEntrySearchGestureInFlight || sayHiNavigationFlowController.sayHiCardListTapPending

    override fun hasGestureInFlight(): Boolean = sayHiGestureInFlight

    override fun resetRunState(reason: String) = resetReceivedGreetingsRunState(reason)

    override fun resetProfileCapture() = resetReceivedGreetingsProfileCapture()

    override fun beginRunPositionMemory() {
        receivedGreetingsEntryPositionMemory.beginRun()
    }

    override fun consumeTaskAccessibilityEvidence(event: AccessibilityEventEnvelope) = handleSayHiRowTapClickEvidence(event)

    override fun currentRowKeyHash(): String? = receivedGreetingsCurrentRowKeyHash()

    override fun currentIdentityStatus(): String? = receivedGreetingsCurrentIdentityStatus()

    internal sealed interface ReceivedGreetingsTapInspection {
        data class Ready(
            val tree: AccessibilityTreeSnapshot,
            val metrics: DisplayMetricsSnapshot,
            val target: MomoReceivedGreetingsEntryTapDecision.Ready
        ) : ReceivedGreetingsTapInspection

        data class Rejected(val reason: String) : ReceivedGreetingsTapInspection
    }

    internal enum class SayHiRowTapFeedbackState {
        NOT_DISPATCHED,
        WAITING,
        TIMED_OUT,
        VERIFIED,
        REJECTED
    }

    internal enum class SayHiReadOnlyStage {
        IDLE,
        AVATAR_TAP_PENDING,
        WAITING_PROFILE,
        PROFILE_SCROLL_PENDING,
        PROFILE_BACK_PENDING,
        ROW_TAP_PENDING,
        WAITING_DETAIL,
        DETAIL_BACK_PENDING
    }

    internal data class SayHiSelectedGreeting(
        val rowKey: String,
        val displayName: String,
        val greetingText: String?,
        val timestampText: String?,
        val sourceWindow: WindowRef,
        val sourceStructureFingerprint: String,
        val listFilterEvidence: ConversationFilterEvidence = ConversationFilterEvidence(),
        val profileFilterEvidence: ConversationFilterEvidence? = null,
        // Visit-local only: a changed row key must prove the original platform identity again.
        val expectedRecoveryContactId: String? = null,
        val recoverySourceRowKey: String? = null,
        val recoveryRecaptures: Int = 0
    )

    internal sealed interface SayHiCardListTapInspection {
        data class Ready(
            val tree: AccessibilityTreeSnapshot,
            val metrics: DisplayMetricsSnapshot,
            val target: MomoSayHiCardListTapDecision.Ready
        ) : SayHiCardListTapInspection

        data class Rejected(val reason: String) : SayHiCardListTapInspection
    }

    // Momo-specific behavior is composed by bounded Browse/Chat/Message/Session collaborators.
    internal val sayHiAccessibilityInspector = MomoSayHiAccessibilityInspector()
    private val sayHiTraversalCheckpointStore = MomoSayHiTraversalCheckpointStore(host.sayHiTraversalCheckpointRepository)
    internal val greetingProfile = synchronized(host.identityCaptureLock()) {
        MomoProfileCapture(SAYHI_PROFILE_BACK_TIMEOUT_MS)
    }
    internal val sayHiTraversalState = MomoSayHiTraversalState(
        checkpointStore = sayHiTraversalCheckpointStore,
        maxRememberedRows = MomoReceivedGreetingsWorkflowSettings.MAX_SAYHI_PROCESSED_ROWS,
        maxRetryBackoffStage = MomoReceivedGreetingsWorkflowSettings.MAX_SAYHI_ROW_RETRY_BACKOFF_STAGE,
    )
    private val navigationEvidenceInspector: MomoNavigationEvidenceInspector get() = host.navigationEvidenceInspector
    internal val sayHiAutonomousBrowseController = MomoSayHiAutonomousBrowseController()
    internal val sayHiNavigationFlowController = MomoSayHiNavigationFlowController()
    internal val sayHiListSnapshotRecoveryPolicy = MomoSayHiListSnapshotRecoveryPolicy()
    internal val sayHiRunGenerationGuard = MomoSayHiRunGenerationGuard()
    internal val sayHiSnapshotCoordinator = MomoSayHiListSnapshotCoordinator(
        recoveryPolicy = sayHiListSnapshotRecoveryPolicy,
        scheduleReadOnlyObservation = host.scheduleReadOnlyObservation,
        currentGeneration = { sayHiRunGenerationGuard.capture() },
        currentLease = host.captureOcrTaskLease,
        isNavigationRelevant = {
            completionBackStage == CompletionBackStage.NONE &&
                (sayHiNavigationFlowController.isReceivedListConfirmed() ||
                    sayHiNavigationFlowController.isWaitingForReceivedList()) &&
                (!isSayHiChatNavigationInProgress() || isReceivedGreetingsListStructureVisible())
        },
        isGestureBusy = { sayHiGestureInFlight },
        beforeFreshInspection = { lastSayHiInspectionAtMs = 0L },
        inspectFreshSnapshot = {
            inspectSayHiPageAndAutonomousBrowse(
                allowAutonomousScroll = false,
                minimumIntervalMs = 0L,
                forceFresh = true
            )
        },
        onLog = host.onLog
    )
    @Volatile internal var sayHiConfirmedListTarget: NodeTarget? = null
    @Volatile internal var lastSayHiSnapshotGateDiagnostic: String = ""
    @Volatile internal var lastSayHiSnapshotGateDiagnosticAtMs: Long = 0L
    @Volatile internal var sayHiGenericChatInspectionBypassActive: Boolean = false
    @Volatile internal var lastSayHiInspectionSignature: String = ""
    @Volatile internal var lastSayHiInspectionAtMs: Long = 0L
    @Volatile internal var sayHiNonSearchGestureInFlight: Boolean = false
    @Volatile internal var sayHiReturnCommandId: String? = null
    internal val sayHiGestureInFlight: Boolean
        get() = sayHiNonSearchGestureInFlight || receivedGreetingsEntrySearchGestureInFlight ||
            greetingProfile.profileBackInFlight || greetingProfile.personalVisit?.pending != null ||
            completionBackCommandId != null
    internal enum class CompletionBackStage { NONE, LIST_SUBMITTED }
    @Volatile internal var completionBackStage = CompletionBackStage.NONE
    @Volatile internal var completionBackCommandId: String? = null
    @Volatile internal var completionBackLastActionId: String? = null
    internal var completionBackUnexpectedCard: WindowRef? = null
    internal val completionBackRetryGate = MomoCompletionBackRetryGate(MomoReceivedGreetingsWorkflowSettings.SAYHI_DETAIL_BACK_TIMEOUT_MS)
    internal val receivedGreetingsEntrySearchController = MomoReceivedGreetingsEntrySearchController()
    internal val receivedGreetingsEntryPositionMemory = MomoReceivedGreetingsEntryPositionMemory()
    internal val receivedGreetingsEntrySearchGestureInFlight: Boolean
        get() = receivedGreetingsEntrySearchController.isGestureInFlight()
    @Volatile internal var sayHiReadOnlyStage: SayHiReadOnlyStage = SayHiReadOnlyStage.IDLE
    @Volatile internal var sayHiSelectedGreeting: SayHiSelectedGreeting? = null
    @Volatile internal var sayHiSelectedContactIdentity: ContactRowIdentity? = null
    @Volatile internal var sayHiSelectedIdentityStatus: MomoPlatformIdentityStatus = MomoPlatformIdentityStatus.MISSING
    @Volatile internal var sayHiReadOnlyStageStartedAtMs: Long = 0L
    @Volatile internal var sayHiDetailBackRecoveryWindowStartedAtUptimeMs: Long = 0L
    @Volatile internal var sayHiDetailBackRecoveryAttempted: Boolean = false
    @Volatile internal var sayHiDetailBackSourceWindow: WindowRef? = null
    internal val sayHiDetailBackReturnConfirmation = MomoReturnStabilityConfirmationPolicy()
    internal val sayHiDetailBackRetryGate = MomoCompletionBackRetryGate(MomoReceivedGreetingsWorkflowSettings.SAYHI_DETAIL_BACK_TIMEOUT_MS)
    internal val sayHiRestoredReturnConfirmation = MomoReturnStabilityConfirmationPolicy()
    internal val sayHiSendReturnJournal = ReceivedGreetingsSendReturnJournal(host.receivedGreetingsSendReturnRepository)
    /** Page-transaction markers remain with the adapter's navigation/observation orchestration. */
    @Volatile internal var sayHiDeferredSafeEvidenceOnlyWait = false
    internal var sayHiFilterSettingsUnavailableLogged = false
    internal var sayHiPendingVerifiedReturnRow: String? = null
    @Volatile internal var sayHiPendingNoSendReturnRow: String? = null

    @Synchronized
    override fun consumeReceivedGreetingsVerifiedReturnReceipts(): List<String> {
        if (!isReceivedGreetingsListConfirmed() || sayHiReadOnlyStage != SayHiReadOnlyStage.IDLE ||
            sayHiGestureInFlight || !host.isAiReplyUiOperationOwned()
        ) return emptyList()
        return sayHiTraversalState.consumeVerifiedReturnReceipts()
    }

    @Synchronized
    internal fun recordSayHiRunSendReceipt(receipt: String) {
        sayHiTraversalState.recordRunSendReceipt(receipt)
    }

    @Synchronized
    internal fun recordSayHiVerifiedReturnReceipt(receipt: String) {
        sayHiTraversalState.recordVerifiedReturnReceipt(receipt)
    }

    @Synchronized
    internal fun hasSayHiVerifiedReturnReceipts(): Boolean = sayHiTraversalState.hasVerifiedReturnReceipts()
    @Volatile internal var sayHiStableCandidateKey: String = ""
    @Volatile internal var sayHiStableCandidateTarget: MomoIdentityTapTarget? = null
    @Volatile internal var sayHiStableCandidateWindow: WindowRef? = null
    @Volatile internal var sayHiProfileRowRecoveryAttempts: Int = 0
    @Volatile internal var pendingSayHiRowTapVisitCurrent: (() -> Boolean)? = null
    @Volatile internal var pendingSayHiRowTapTarget: MomoIdentityTapTarget? = null
    @Volatile internal var pendingSayHiRowTapSubmittedAtUptimeMs: Long = 0L
    @Volatile internal var pendingSayHiRowTapGestureCommandId: String? = null
    @Volatile internal var pendingSayHiRowTapWindowId: Int = -1
    @Volatile internal var sayHiRowTapFeedbackState: SayHiRowTapFeedbackState =
        SayHiRowTapFeedbackState.NOT_DISPATCHED
    @Volatile internal var sayHiRowTapHitReason: String = ""
    // Visit-local destination evidence, not a new profile/gesture state owner.
    internal data class GreetingDetailIdentityProof(val actionId: String, val contactId: String, val window: WindowRef)
    @Volatile internal var sayHiRowTapCompleted = false
    @Volatile internal var sayHiDetailIdentityRecheckAttempted = false
    @Volatile internal var sayHiDetailIdentityChildStartedAtUptimeMs = 0L
    @Volatile internal var pendingGreetingDetailIdentityAnchor: ObservedDetailIdentityAnchor? = null
    @Volatile internal var sayHiDetailIdentityProof: GreetingDetailIdentityProof? = null
    @Volatile internal var sayHiDetailIdentityRecheckFailure: MomoIdentityVerificationResult? = null
    @Volatile internal var sayHiUnverifiedDetailReturnReason = "CLICK_FEEDBACK_UNVERIFIED_AFTER_DETAIL"
    @Volatile internal var sayHiUnverifiedBackAttempted: Boolean = false
    @Volatile internal var sayHiUnverifiedBackAttemptActivity: String = ""
    /** True only when we safely backed out of a fingerprint-confirmed detail whose tap event never arrived. */
    @Volatile internal var sayHiUnverifiedDetailReturnPending: Boolean = false
    init {
        sayHiTraversalState.restore()?.let { restored ->
            host.onLog(
                "收到招呼断点恢复：已恢复成功记录=${restored.processedRows}；待恢复用户=${restored.deferredRows}；" +
                    "已验证联系人去重=${restored.processedContacts}；反向回访=false；复核遍历=false；仅恢复行/联系人哈希和状态"
            )
        }
    }

    // ---- SocialBrowsePort / ChatPagePort: app-specific evidence and short-lived locators ----

    /**
     * Entry point for the explicit received-greetings branch. The runtime periodically invokes
     * this bounded step while CHAT_LIST remains visible so entry discovery survives viewport misses.
     */
    override fun supportsReceivedGreetingsIdleWorkflow(): Boolean = true

    override fun observeReceivedGreetingsPage(): Boolean =
        inspectSayHiPageAndAutonomousBrowse(allowAutonomousScroll = false, minimumIntervalMs = 300L)

    /**
     * Page-arrival watcher used after a real user-navigation event. It reuses the existing
     * Received Greetings fingerprint and complete list-container evidence, but does not require
     * the automated profile-card/list-button navigation checkpoint.
     */
    override fun observeManuallyOpenedReceivedGreetingsPage(): ReceivedGreetingsPageArrivalStatus {
        val currentActivity = host.activityClass()
        if (currentActivity.isBlank()) return ReceivedGreetingsPageArrivalStatus.UNKNOWN

        sayHiNavigationFlowController.manualReceivedGreetingsArrivalProbeActive = true
        val inspected = try {
            inspectSayHiPageAndAutonomousBrowse(
                allowAutonomousScroll = false,
                minimumIntervalMs = 0L,
                forceFresh = true
            )
        } finally {
            sayHiNavigationFlowController.manualReceivedGreetingsArrivalProbeActive = false
        }

        val listFingerprintVisible = isReceivedGreetingsListStructureVisible()
        return when {
            sayHiNavigationFlowController.isReceivedListConfirmed() && listFingerprintVisible ->
                ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED
            sayHiNavigationFlowController.isManuallyStabilizingReceivedList() || listFingerprintVisible ->
                ReceivedGreetingsPageArrivalStatus.LIST_STABILIZING
            currentActivity == MomoSayHiPageContract.CARD_ACTIVITY ||
                currentActivity == MomoSayHiPageContract.LIST_ACTIVITY ||
                currentActivity.contains(".message.sayhi.", ignoreCase = true) ->
                ReceivedGreetingsPageArrivalStatus.INTERMEDIATE_PAGE
            currentActivity == MomoAppDescriptor.MAIN_ACTIVITY_CLASS ->
                ReceivedGreetingsPageArrivalStatus.WAITING_FOR_USER_NAVIGATION
            inspected -> ReceivedGreetingsPageArrivalStatus.UNKNOWN
            else -> ReceivedGreetingsPageArrivalStatus.NOT_TARGET
        }
    }

    /**
     * Uses exactly the final start gates in the shared recovery preflight. No gesture is
     * admitted here; each caller takes a fresh snapshot and fails closed on missing evidence.
     */
    internal fun sampleReceivedGreetingsListAdmission(): MomoReceivedGreetingsAdmissionDiagnostic {
        val confirmedTarget = sayHiConfirmedListTarget
        return MomoReceivedGreetingsAdmissionDiagnostic(
            listConfirmed = sayHiNavigationFlowController.isReceivedListConfirmed(),
            listStructureVisible = runCatching { isReceivedGreetingsListStructureVisible() }.getOrDefault(false),
            windowTargetPresent = confirmedTarget != null,
            windowCurrent = runCatching {
                confirmedTarget?.let { host.accessibilityGateway.isWindowCurrent(it.window) } == true
            }.getOrDefault(false),
            sayHiGestureInFlight = sayHiGestureInFlight,
            readOnlyStage = sayHiReadOnlyStage.name,
            entrySearchGestureInFlight = receivedGreetingsEntrySearchGestureInFlight
        )
    }

    /** Starts the existing read-only browser on the already confirmed current list. */
    override fun beginReceivedGreetingsTaskFromCurrentList(): Boolean {
        val admission = sampleReceivedGreetingsListAdmission()
        if (!admission.isReadyForCurrentList()) {
            host.onLog("收到的招呼人工入口接管[REJECTED]：" +
                admission.toLogFields() + "；保持页面不动")
            return false
        }

        resetCompletionBack()
        resetReceivedGreetingsEntrySearch()
        sayHiAutonomousBrowseController.reset()
        sayHiTraversalState.prepareForListReentry()
        clearSayHiSelectedGreeting()
        resetSayHiRowTapTransaction()
        sayHiNavigationFlowController.receivedGreetingsEntryTapPending = false
        sayHiNavigationFlowController.sayHiCardListTapPending = false
        // The same logical scan may be resumed through a manually confirmed list.
        // Its direction and outstanding rows are not reset by admission.
        sayHiStableCandidateKey = ""
        sayHiStableCandidateTarget = null
        sayHiStableCandidateWindow = null
        host.onLog("收到的招呼人工入口接管[ACCEPTED]：复核当前活动窗口和已确认 listview；从当前列表启动会话遍历，不执行入口导航")
        return true
    }

    /**
     * Bridges the shared route confirmation into the adapter's window-scoped list state. The
     * existing read-only manual-list observer remains the authority for locating the current
     * list container and setting sayHiConfirmedListTarget; no navigation or gesture is issued.
     */
    override fun synchronizeReceivedGreetingsRecoveryConfirmation(): Boolean {
        var status = observeManuallyOpenedReceivedGreetingsPage()
        if (status != ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED) {
            status = observeManuallyOpenedReceivedGreetingsPage()
        }
        val admission = sampleReceivedGreetingsListAdmission()
        val confirmed = status == ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED &&
            admission.isReadyForCurrentList()
        host.onLog(
            "收到的招呼统一恢复确认同步：结果=${if (confirmed) "已同步" else "未同步"}；" +
                "adapterList=${admission.listConfirmed}；" +
                "windowTarget=${admission.windowTargetPresent}；" +
                "admissionReady=${admission.isReadyForCurrentList()}；" +
                "failedGates=${admission.rejectedGates().joinToString(",").ifEmpty { "NONE" }}；" +
                "readOnlyStage=${admission.readOnlyStage}"
        )
        return confirmed
    }

    override fun beginReceivedGreetingsNavigationTask() {
        resetCompletionBack()
        // The run-local inbox position memory survives this task handoff; only the
        // previous navigation sweep is retired. The next live inbox read revalidates it.
        resetReceivedGreetingsEntrySearch()
        sayHiNavigationFlowController.beginEntrySearch()
        sayHiTraversalState.prepareForListReentry()
    }

    override fun isReceivedGreetingsEntryNavigationPending(): Boolean =
        sayHiNavigationFlowController.isEntryNavigationPending()

    override fun performReceivedGreetingsIdleStep(): Boolean {
        // Do not inspect/tap a candidate while the bounded discovery swipe is still running.
        // The next fresh page snapshot owns the next decision; this also prevents a recycled
        // row or transiently visible label from racing the gesture callback.
        if (sayHiReturnCommandId != null || greetingProfile.profileBackInFlight || receivedGreetingsEntrySearchGestureInFlight || hasSayHiVerifiedReturnReceipts() ||
            (sayHiNavigationFlowController.receivedGreetingsEntryTapPending && sayHiNonSearchGestureInFlight)
        ) return true

        val currentActivity = host.activityClass()
        when (sayHiReadOnlyStage) {
            SayHiReadOnlyStage.AVATAR_TAP_PENDING,
            SayHiReadOnlyStage.ROW_TAP_PENDING -> {
                if (System.currentTimeMillis() - sayHiReadOnlyStageStartedAtMs > MomoSocialAdapterSettings.GESTURE_TERMINAL_TIMEOUT_MS) {
                    if (sayHiGestureInFlight) {
                        host.onLog("收到招呼手势等待超时：协调器仍报告手势在途；继续等待平台终态，不重复派发")
                        return true
                    }
                    when {
                        host.inspectCurrentChatDetailFingerprint() != null -> {
                            sayHiReadOnlyStage = SayHiReadOnlyStage.WAITING_DETAIL
                            host.onLog("收到招呼手势回调超时：新鲜结构已确认聊天详情候选；保留事务，继续等待点击来源核验，不启动 OCR")
                            return true
                        }
                        host.isProfileSurfacePresent() -> {
                            if (sayHiReadOnlyStage == SayHiReadOnlyStage.AVATAR_TAP_PENDING) {
                                greetingProfile.settleAvatarOutcome(ProfileScrollOutcome.UNKNOWN, host.onLog)
                            }
                            sayHiReadOnlyStage = SayHiReadOnlyStage.WAITING_PROFILE
                            sayHiReadOnlyStageStartedAtMs = System.currentTimeMillis()
                            host.onLog("收到招呼手势回调超时：当前为资料页；转入资料页独立识别与安全返回流程")
                            return inspectPendingSayHiAvatarProfile(currentActivity)
                        }
                        isReceivedGreetingsListStructureVisible() -> {
                            sayHiSelectedGreeting?.let { deferSayHiRow(it.rowKey, "GESTURE_TERMINAL_CALLBACK_TIMEOUT") }
                            clearSayHiSelectedGreeting()
                            resetSayHiRowTapTransaction()
                            sayHiReadOnlyStage = SayHiReadOnlyStage.IDLE
                            host.onLog("收到招呼手势回调超时：仍在已识别的招呼列表；隔离当前用户并继续其他用户，不重复派发")
                            return inspectSayHiPageAndAutonomousBrowse(
                                allowAutonomousScroll = true, minimumIntervalMs = 0L, forceFresh = true
                            )
                        }
                        else -> {
                            host.onLog("收到招呼手势回调超时：当前页面仍无法确认；保留用户和事务，等待新鲜页面快照，不盲目点击或返回")
                            return true
                        }
                    }
                }
                return true
            }
            SayHiReadOnlyStage.WAITING_PROFILE -> return inspectPendingSayHiAvatarProfile(currentActivity)
            SayHiReadOnlyStage.PROFILE_SCROLL_PENDING -> {
                if (System.currentTimeMillis() - sayHiReadOnlyStageStartedAtMs > SAYHI_PROFILE_SCROLL_TIMEOUT_MS) {
                    host.retireIdentityProfileScroll(greetingProfile, "AI_REPLY_RECEIVED_GREETINGS") {
                        sayHiReadOnlyStageStartedAtMs = System.currentTimeMillis()
                        sayHiNonSearchGestureInFlight = false
                        sayHiReadOnlyStage = SayHiReadOnlyStage.WAITING_PROFILE
                    }
                }
                return true
            }
            SayHiReadOnlyStage.PROFILE_BACK_PENDING -> {
                if (greetingProfile.profileBackDialogPending) {
                    when (host.rootAccess.isTargetWindowPresent(greetingProfile.profileBackDialogWindowId)) {
                        true -> {
                            if (System.currentTimeMillis() - sayHiReadOnlyStageStartedAtMs > SAYHI_PROFILE_BACK_TIMEOUT_MS) {
                                return requestSayHiProfileBack()
                            }
                            return true
                        }
                        null -> {
                            greetingProfile.profileBackRetryGate.invalidateSamples()
                            host.onLog("收到招呼资料页返回：无法确认 dialog.h 是否仍存在；保持暂停，不继续执行第二次 BACK")
                            return true
                        }
                        false -> {
                            greetingProfile.observeProfileDialogGone()
                            // Retain the submitted dialog ID as forward-step evidence until the next accepted BACK.
                            val activePage = host.rootAccess.withActiveTargetRoot { _, window -> window }
                            if (activePage == null) return true
                            if (isReceivedGreetingsListConfirmed()) {
                                greetingProfile.observeProfileReturn()
                                host.onLog("收到招呼资料页返回：dialog.h 已消失；当前窗口与列表结构指纹已确认；Activity 和操作准入由现有 READY 复核")
                                return inspectSayHiPageAndAutonomousBrowse(
                                    allowAutonomousScroll = true, minimumIntervalMs = 0L, forceFresh = true
                                )
                            }
                            if (isReceivedGreetingsListStructureVisible()) {
                                host.onLog("收到招呼资料页返回：dialog.h 已消失且收到招呼列表结构指纹已出现；等待稳定快照确认")
                                return true
                            }
                            if (host.accessibilityGateway.isWindowCurrent(activePage) &&
                                host.isProfileSurfacePresent() &&
                                host.accessibilityGateway.isWindowCurrent(activePage)
                            ) {
                                if (!greetingProfile.profileReadCompleted) {
                                    sayHiReadOnlyStage = SayHiReadOnlyStage.WAITING_PROFILE
                                    sayHiReadOnlyStageStartedAtMs = System.currentTimeMillis()
                                    host.onLog("收到招呼资料页返回：弹层已消失；原身份读取尚未完成，恢复资料页读取")
                                    return true
                                }
                                host.onLog("收到招呼资料页返回：已确认 dialog.h 消失且资料页重新活动；保留原身份结果并重新执行独立安全返回检查")
                                return requestSayHiProfileBack()
                            }
                            if (isReceivedGreetingsListStructureVisible()) {
                                host.onLog("收到招呼资料页返回：Activity 已变化但列表容器尚未稳定；等待新鲜快照")
                                return true
                            }
                        }
                    }
                }
                if (isReceivedGreetingsListConfirmed()) {
                    greetingProfile.observeProfileReturn()
                    host.onLog("收到招呼资料页返回确认：当前窗口与列表结构指纹已重新验证；Activity 和操作准入由现有 READY 复核")
                    return inspectSayHiPageAndAutonomousBrowse(
                        allowAutonomousScroll = true, minimumIntervalMs = 0L, forceFresh = true
                    )
                }
                if (System.currentTimeMillis() - sayHiReadOnlyStageStartedAtMs > SAYHI_PROFILE_BACK_TIMEOUT_MS) {
                    if (!greetingProfile.profileBackDialogPending &&
                        (host.isProfileSurfacePresent() ||
                            greetingProfile.personalVisit?.let { visit ->
                                host.observeNearbyPage()?.let { visit.owns(it, host.captureOcrTaskLease()) }
                            } == true)
                    ) {
                        host.onLog("收到招呼资料页返回超时：当前资料页仍通过 Activity 识别且无待关闭弹层；重新执行一次独立窗口/弹层安全检查")
                        return requestSayHiProfileBack()
                    }
                    host.onLog("收到招呼资料页返回等待仍未确认：保留当前页面与用户断点，继续低频获取新鲜窗口快照；不盲目重复 BACK")
                }
                return true
            }
            SayHiReadOnlyStage.WAITING_DETAIL -> {
                // The shared identity owner must settle the child before another action.
                if (pendingGreetingDetailIdentityAnchor != null) return true
                if (sayHiRowTapFeedbackState == SayHiRowTapFeedbackState.WAITING &&
                    pendingSayHiRowTapSubmittedAtUptimeMs > 0L &&
                    SystemClock.uptimeMillis() - pendingSayHiRowTapSubmittedAtUptimeMs >=
                    MomoReceivedGreetingsWorkflowSettings.SAYHI_CLICK_EVENT_SETTLE_MS
                ) {
                    // A missing event at the deadline is inconclusive, not proof that the tap
                    // hit the wrong control. Keep the transaction alive for late event delivery.
                    sayHiRowTapFeedbackState = SayHiRowTapFeedbackState.TIMED_OUT
                    host.onLog("收到招呼点击事件核验[TIMEOUT_PENDING]：真实派发后的反馈窗口已到期；不判定 REJECTED，保留点击事务并继续页面复核")
                }
                if (sayHiRowTapFeedbackState == SayHiRowTapFeedbackState.REJECTED) {
                    if (isReceivedGreetingsListStructureVisible()) {
                        sayHiSelectedGreeting?.let { deferSayHiRow(it.rowKey, "DETAIL_NAVIGATION_UNVERIFIED") }
                        val reason = sayHiRowTapHitReason
                        clearSayHiSelectedGreeting()
                        host.onLog("收到招呼点击失败：实际命中非行容器控件（$reason）；仍在原列表，不执行 BACK、不执行 OCR；重新识别列表")
                        return inspectSayHiPageAndAutonomousBrowse(
                            allowAutonomousScroll = true, minimumIntervalMs = 0L, forceFresh = true
                        )
                    }
                    return returnFromUnverifiedSayHiDetailNavigation(
                        currentActivity,
                        "CLICKED_UNEXPECTED_CONTROL:$sayHiRowTapHitReason"
                    )
                }
                val chatDetail = host.inspectCurrentChatDetailFingerprint()
                if (chatDetail != null) {
                    if (greetingDetailNavigationVerified(chatDetail)) return true
                    if (canStartGreetingDetailIdentityRecheck(chatDetail)) {
                        return startGreetingDetailIdentityRecheck(chatDetail)
                    }
                    if (unverifiedGreetingDetailIsolationNeeded(chatDetail)) {
                        val reason = sayHiDetailIdentityRecheckFailure?.let { "DESTINATION_${it.name}" }
                            ?: if (!greetingDetailHeaderMatches(chatDetail)) "DESTINATION_CHAT_HEADER_MISMATCH"
                            else "CLICK_FEEDBACK_UNVERIFIED_AFTER_DETAIL"
                        return returnFromUnverifiedSayHiDetailNavigation(currentActivity, reason)
                    }
                    host.onLog("收到招呼详情导航：当前聊天已确认；尚缺独立身份或有效派发证据，保留事务，只读复核")
                    return true
                }
                if (host.isProfileSurfacePresent()) {
                    return returnFromUnverifiedSayHiDetailNavigation(
                        currentActivity,
                        "UNEXPECTED_PROFILE_STRUCTURE:$currentActivity"
                    )
                }
                if (System.currentTimeMillis() - sayHiReadOnlyStageStartedAtMs < MomoReceivedGreetingsWorkflowSettings.SAYHI_ROW_DETAIL_VERIFY_TIMEOUT_MS) {
                    return true
                }
                if (isReceivedGreetingsListStructureVisible()) {
                    // The row tap produced no page transition. Never issue BACK from the list,
                    // which could leave the received-greetings workflow entirely.
                    sayHiSelectedGreeting?.let { deferSayHiRow(it.rowKey, "ROW_TAP_NO_PAGE_TRANSITION") }
                    clearSayHiSelectedGreeting()
                    resetSayHiRowTapTransaction()
                    sayHiReadOnlyStage = SayHiReadOnlyStage.IDLE
                    host.onLog("收到招呼只读详情导航：行区域点击后仍停留在原列表；本行隔离并安排后续复核，不执行返回或立即重复点击")
                    return inspectSayHiPageAndAutonomousBrowse(
                        allowAutonomousScroll = true, minimumIntervalMs = 0L, forceFresh = true
                    )
                }
                host.onLog("收到招呼只读详情导航：未在限定时间内确认陌陌聊天 Activity；不执行输入或发送，安全返回")
                return returnFromUnverifiedSayHiDetailNavigation(currentActivity)
            }
            SayHiReadOnlyStage.DETAIL_BACK_PENDING -> {
                val nowUptimeMs = SystemClock.uptimeMillis()
                val listWindowIdentity = receivedGreetingsListWindowIdentity()
                if (sayHiDetailBackReturnConfirmation.observe(listWindowIdentity, nowUptimeMs)) {
                    val pendingRow = sayHiPendingVerifiedReturnRow
                    if (pendingRow != null) {
                        val proof = runCatching { sayHiSendReturnJournal.findByRow(pendingRow) }.getOrNull()
                        if (proof == null || !runCatching {
                                sayHiSendReturnJournal.confirmVerifiedReturn(proof.rowKeyHash, proof.contactIdHash)
                            }.getOrDefault(false)
                        ) {
                            host.onLog("GREETING_RETURN_CONFIRMATION_DEFERRED reason=RETURN_FACT_PERSIST_FAILED")
                            return true
                        }
                        // Cursor progress is a consequence of persisted RETURN_VERIFIED, never
                        // of a BACK gesture callback. The verified source row need not remain unread.
                        sayHiTraversalState.markProcessedRow(proof.rowKeyHash)
                        sayHiTraversalState.markProcessedContactHash(proof.contactIdHash)
                        clearSayHiRowDeferral(proof.rowKeyHash)
                        recordSayHiVerifiedReturnReceipt(proof.sendConfirmationHash)
                        sayHiPendingVerifiedReturnRow = null
                        host.onLog("GREETING_RETURN_VERIFIED：已通过原列表双快照，独立持久化返回事实并推进游标")
                    }
                    val noSendRow = sayHiPendingNoSendReturnRow
                    if (noSendRow != null) {
                        sayHiTraversalState.markProcessedRow(noSendRow)
                        clearSayHiRowDeferral(noSendRow)
                        sayHiPendingNoSendReturnRow = null
                        host.onLog("GREETING_NO_SEND_RETURN_VERIFIED：合法模型无发送终态已通过列表双快照；当前行已处理，不计发送配额")
                    }
                    if (sayHiUnverifiedDetailReturnPending) {
                        sayHiSelectedGreeting?.let {
                            deferSayHiRow(it.rowKey, sayHiUnverifiedDetailReturnReason)
                        }
                        sayHiUnverifiedDetailReturnPending = false
                        host.onLog("收到招呼单用户隔离：目标证据未确认，仅延期原行；不标记已发送")
                    }
                    host.onLog(
                        "收到招呼详情页返回确认：当前窗口和列表结构指纹" +
                            "已由连续 ${sayHiDetailBackReturnConfirmation.stableSampleCount} 份新鲜快照确认；" +
                            "Activity 和操作准入由现有 READY 独立复核；window=$listWindowIdentity"
                    )
                    clearSayHiSelectedGreeting()
                    // Yield the verified session boundary before selecting another row.
                    // The next unified observation decides whether to continue or hand off.
                    return true
                }
                if (listWindowIdentity != null && sayHiDetailBackReturnConfirmation.stableSampleCount == 1) {
                    host.onLog(
                        "收到招呼详情页返回候选：已识别当前窗口和列表结构指纹；尚非操作准入；" +
                            "等待至少 500ms 后的第二份新鲜快照；window=$listWindowIdentity"
                    )
                }

                val nowWallClockMs = System.currentTimeMillis()
                val elapsedMs = (nowWallClockMs - sayHiReadOnlyStageStartedAtMs).coerceAtLeast(0L)
                if (elapsedMs >= MomoReceivedGreetingsWorkflowSettings.SAYHI_DETAIL_BACK_TIMEOUT_MS &&
                    sayHiDetailBackRecoveryWindowStartedAtUptimeMs == 0L
                ) {
                    sayHiDetailBackRecoveryWindowStartedAtUptimeMs = nowUptimeMs
                    host.onLog(
                        "收到招呼详情页返回等待超时：已等待 ${elapsedMs}ms，未完成连续列表确认；" +
                            "进入额外 ${MomoReceivedGreetingsWorkflowSettings.SAYHI_DETAIL_BACK_RECOVERY_TIMEOUT_MS}ms 安全恢复窗口，" +
                            "仅当当前仍是 ChatActivity 且窗口/弹层复核通过时允许一次补救 BACK"
                    )
                }

                if (sayHiDetailBackRecoveryWindowStartedAtUptimeMs > 0L &&
                    !sayHiDetailBackRecoveryAttempted
                ) {
                    val sourceWindow = sayHiDetailBackSourceWindow
                    val observedWindow = host.inspectCurrentChatDetailFingerprint()?.first
                    val sourceKey = if (sourceWindow != null && observedWindow != null &&
                        sameMomoWindowGeneration(observedWindow, sourceWindow)
                    ) MomoWindowPageFingerprint.windowIdentity(
                        observedWindow, host.targetPackage, "GREETING_DETAIL_BACK"
                    ) else null
                    if (sayHiDetailBackRetryGate.mayRetry(sourceKey, nowUptimeMs) && sourceWindow != null) {
                        submitGreetingChatReturn(
                            reason = "收到招呼详情页首次返回超时后的单次安全补救",
                            expectedWindow = sourceWindow,
                            sourceCurrent = { sayHiDetailBackSourceWindow == sourceWindow && !sayHiDetailBackRecoveryAttempted }
                        ) { _, receipt ->
                            // A queued gesture does not consume the recovery attempt.
                            sayHiDetailBackRecoveryAttempted =
                                NavigationTransactionPolicy.requiresDestinationVerification(receipt)
                            if (sayHiDetailBackRecoveryAttempted) {
                                sayHiDetailBackRetryGate.onSubmitted(SystemClock.uptimeMillis())
                            } else {
                                sayHiDetailBackRetryGate.invalidateSamples()
                            }
                            host.onLog("收到招呼详情页返回补救：fact=${receipt.fact}；reason=${receipt.reason}；" +
                                "attemptConsumed=$sayHiDetailBackRecoveryAttempted；等待独立页面确认")
                        }
                        if (sayHiReturnCommandId != null) return true
                    }
                }

                val recoveryWindowElapsedMs = if (sayHiDetailBackRecoveryWindowStartedAtUptimeMs > 0L) {
                    (nowUptimeMs - sayHiDetailBackRecoveryWindowStartedAtUptimeMs).coerceAtLeast(0L)
                } else {
                    0L
                }
                if (recoveryWindowElapsedMs >= MomoReceivedGreetingsWorkflowSettings.SAYHI_DETAIL_BACK_RECOVERY_TIMEOUT_MS) {
                    host.onLog(
                        "收到招呼详情页返回仍未确认：初次等待与额外恢复窗口均已结束；" +
                            "补救 BACK 已尝试=${sayHiDetailBackRecoveryAttempted}；" +
                            "当前 Activity=$currentActivity；列表稳定快照数=" +
                            "${sayHiDetailBackReturnConfirmation.stableSampleCount}；" +
                            "保留页面和采集数据；已派发或结果未知则不重复 BACK，未派发则等待新鲜来源复核"
                    )
                    return true
                }
                return true
            }
            SayHiReadOnlyStage.IDLE -> Unit
        }
        // Do not validate the main chat-list identity or enter the intermediate list host while
        // the just-submitted entry tap is navigating. Only the actual foreground card and
        // exact header target can complete this wait, regardless of the reported Activity.
        val cardInspection = if (sayHiNavigationFlowController.isWaitingForCard() ||
            sayHiNavigationFlowController.isWaitingForReceivedList() ||
            currentActivity == MomoSayHiPageContract.CARD_ACTIVITY
        ) inspectSayHiCardListTapTarget() else null
        if (cardInspection is SayHiCardListTapInspection.Rejected) {
            sayHiNavigationFlowController.resetCardStability()
        }
        if (sayHiNavigationFlowController.shouldAwaitProfileCardEvidence(
                cardStructureConfirmed = cardInspection is SayHiCardListTapInspection.Ready,
                entryTapPending = sayHiNavigationFlowController.receivedGreetingsEntryTapPending
            )
        ) {
            val now = System.currentTimeMillis()
            val elapsedMs = (now - sayHiNavigationFlowController.receivedGreetingsEntryTapAtMs).coerceAtLeast(0L)
            if (elapsedMs < MomoReceivedGreetingsWorkflowSettings.RECEIVED_GREETINGS_ENTRY_VERIFY_TIMEOUT_MS) {
                if (sayHiNavigationFlowController.lastReceivedGreetingsNavigationWaitActivityClass != currentActivity) {
                    sayHiNavigationFlowController.lastReceivedGreetingsNavigationWaitActivityClass = currentActivity
                    host.onLog(
                        "收到的招呼导航：入口点击已提交，等待异步进入 NewSayHiCardActivity；" +
                            "当前过渡 Activity=${currentActivity.ifBlank { "UNKNOWN" }}；" +
                            "elapsed=${elapsedMs}ms；导航等待中，不执行主聊天列表扫描"
                    )
                }
                return true
            }
            // A timeout is not proof of non-delivery. Only a freshly confirmed source inbox
            // may retire this attempt; a late card or unknown page must not trigger another tap.
            val sourceConfirmed = host.rootAccess.withActiveTargetRoot { root, window ->
                window.packageName == host.targetPackage && window.windowId >= 0 &&
                    host.accessibilityGateway.isWindowCurrent(window) &&
                    host.inspectChatRoot(
                        AccessibilityNodeInfo.obtain(root), host.targetPackage, window.activityClass
                    ).pageType == MomoChatPageType.CHAT_LIST &&
                    host.accessibilityGateway.isWindowCurrent(window)
            } == true
            if (!sourceConfirmed) {
                logReceivedGreetingsEntrySkip("ENTRY_RESULT_UNKNOWN_WAIT_FOR_SOURCE_OR_CARD")
                return false
            }
            sayHiNavigationFlowController.lastReceivedGreetingsNavigationWaitActivityClass = ""
            sayHiNavigationFlowController.beginEntrySearch(preserveDispatchedCooldown = true)
            logReceivedGreetingsEntrySkip("PAGE_SWITCH_NOT_CONFIRMED_WITHIN_TIMEOUT")
            host.onLog("收到的招呼入口[RETRY_SOURCE_CONFIRMED]：限定时间后仍为已确认普通消息列表；重新稳定及定位入口；elapsed=${elapsedMs}ms")
            return false
        }
        if (cardInspection is SayHiCardListTapInspection.Ready) {
            if (sayHiNavigationFlowController.receivedGreetingsEntryTapPending) {
                sayHiNavigationFlowController.receivedGreetingsEntryTapPending = false
                sayHiNavigationFlowController.lastReceivedGreetingsNavigationWaitActivityClass = ""
                sayHiNavigationFlowController.lastReceivedGreetingsEntryDiagnostic = ""
                host.onLog("收到的招呼入口点击后已进入资料卡 Activity；等待卡片与顶部‘列表’控件稳定")
            }
            if (sayHiNavigationFlowController.sayHiCardListTapPending) {
                if (System.currentTimeMillis() - sayHiNavigationFlowController.sayHiCardListTapAtMs < MomoReceivedGreetingsWorkflowSettings.SAYHI_CARD_LIST_VERIFY_TIMEOUT_MS) {
                    return true
                }
                sayHiNavigationFlowController.sayHiCardListTapPending = false
                sayHiNavigationFlowController.markCardListTapFailed()
                host.onLog("收到的招呼资料卡：点击‘列表’后未在限定时间内确认列表 Activity；重新复核资料卡")
            }
            if (!sayHiNavigationFlowController.isWaitingForCard()) {
                host.onLog("收到的招呼资料卡：当前不处于等待资料卡阶段；不执行额外点击")
                return true
            }

            // Keep a read-only profile sample, but gate the actual click on multiple spaced
            // snapshots of the exact close_container + child label. The profile card's accept /
            // reject controls are never considered by this navigation policy.
            inspectSayHiPageAndAutonomousBrowse(allowAutonomousScroll = false, minimumIntervalMs = 300L)
            when (val inspection = inspectSayHiCardListTapTarget()) {
                is SayHiCardListTapInspection.Ready -> {
                    val windowKey = sayHiWindowStabilityKey(inspection.tree)
                    val signature = sayHiCardTargetSignature(inspection.target)
                    val stable = sayHiNavigationFlowController.observeStableCardTarget(
                        windowKey = windowKey,
                        targetSignature = signature,
                        capturedAtMs = inspection.tree.capturedAtEpochMs
                    )
                    if (stable) {
                        host.onLog("收到的招呼资料卡：连续新快照确认 close_container 与‘列表’位置稳定；准备点击")
                        dispatchSayHiCardListTap()
                    } else {
                        host.onLog("收到的招呼资料卡：已识别可点击 close_container 和子节点‘列表’；等待下一份稳定快照")
                    }
                }
                is SayHiCardListTapInspection.Rejected -> {
                    sayHiNavigationFlowController.resetCardStability()
                    logSayHiCardListTapSkip(inspection.reason)
                }
            }
            return true
        }
        if (isReceivedGreetingsListStructureVisible()) {
            if (sayHiNavigationFlowController.isWaitingForCard()) {
                // Momo first exposes NewSayHiSessionListActivity as the card host, then opens
                // NewSayHiCardActivity on top. This first Activity is not the message list.
                host.onLog("收到的招呼导航：检测到资料卡宿主过渡 Activity；等待 NewSayHiCardActivity，不开始列表扫描")
                return true
            }
            if (sayHiNavigationFlowController.isWaitingForReceivedList()) {
                val inspected = inspectSayHiPageAndAutonomousBrowse(
                    allowAutonomousScroll = false,
                    minimumIntervalMs = 300L
                )
                if (!inspected) sayHiNavigationFlowController.resetListStability()
                if (!sayHiNavigationFlowController.isReceivedListConfirmed()) {
                    return true
                }
                sayHiNavigationFlowController.sayHiCardListTapPending = false
                sayHiAutonomousBrowseController.reset()
                host.onLog("收到的招呼资料卡‘列表’导航已验证：窗口与外层可滚动 listview 结构连续稳定；Activity 和操作准入由现有 READY 复核")
                return true
            }
            if (!sayHiNavigationFlowController.isReceivedListConfirmed()) {
                host.onLog("收到的招呼导航：当前列表 Activity 尚无资料卡‘列表’点击凭证；拒绝把过渡页面当作消息列表")
                return true
            }
            return inspectSayHiPageAndAutonomousBrowse(
                allowAutonomousScroll = true,
                minimumIntervalMs = 300L
            )
        }
        val currentMainPageType = host.rootAccess.withActiveTargetRoot { root, window ->
            host.inspectChatRoot(
                root = AccessibilityNodeInfo.obtain(root),
                targetPackage = host.targetPackage,
                activityClass = window.activityClass.ifBlank { currentActivity }
            ).pageType
        }
        host.onLog(
            "收到招呼入口前页面类型：activity=$currentActivity；" +
                "pageType=$currentMainPageType；" +
                "entryPending=${sayHiNavigationFlowController.receivedGreetingsEntryTapPending}"
        )
        // The received-greetings row is itself the navigation surface. Do not make the
        // generic page classifier a prerequisite: a fresh, unique label plus its clickable
        // item_layout is stronger evidence for this entry than a transient CHAT_LIST result.

        // Keep read-only observation alive, but never reserve a write while the shared
        // route/lease gate is closed. A fresh classified inbox can reopen it independently.
        if (!host.isAiReplyUiOperationOwned()) {
            sayHiNavigationFlowController.invalidateEntryStability()
            logReceivedGreetingsEntrySkip("ENTRY_WRITE_AUTHORIZATION_NOT_READY")
            return false
        }
        // The same admitted navigation may retry after a card/list transition returned to
        // the verified source. Do not treat a new unknown Activity as the source.
        if (!sayHiNavigationFlowController.isEntryNavigationPending()) {
            if (currentMainPageType != MomoChatPageType.CHAT_LIST) return false
            sayHiNavigationFlowController.beginEntrySearch()
        }
        val now = System.currentTimeMillis()
        if (now - sayHiNavigationFlowController.lastReceivedGreetingsEntryTapAtMs < MomoReceivedGreetingsWorkflowSettings.RECEIVED_GREETINGS_ENTRY_RETRY_COOLDOWN_MS) {
            logReceivedGreetingsEntrySkip("ENTRY_RETRY_COOLDOWN_ACTIVE")
            return true
        }

        val firstInspection = inspectReceivedGreetingsTapTarget()
        if (firstInspection !is ReceivedGreetingsTapInspection.Ready) {
            val reason = (firstInspection as ReceivedGreetingsTapInspection.Rejected).reason
            sayHiNavigationFlowController.invalidateEntryStability()
            logReceivedGreetingsEntrySkip(reason)
            return if (reason.contains("ENTRY_LABEL_COUNT=0")) {
                performReceivedGreetingsEntrySearchStep()
            } else {
                // A visible-but-ambiguous or unsafe label is not permission to scroll past it.
                // It also breaks consecutive edge/retry observation evidence.
                receivedGreetingsEntrySearchController.invalidateObservation()
                true
            }
        }
        resetReceivedGreetingsEntrySearch()
        val entrySignature = listOf(
            firstInspection.target.labelPath, firstInspection.target.clickableAncestorPath,
            firstInspection.target.tapBounds, firstInspection.target.clickableAncestorBounds
        ).joinToString("|")
        val entryWindow = firstInspection.tree.window
        val entryStabilityResult = sayHiNavigationFlowController.observeStableEntryTarget(
            "${entryWindow.packageName}|${entryWindow.activityClass}|${entryWindow.windowId}|${entryWindow.generation}",
            entrySignature, firstInspection.tree.capturedAtEpochMs
        )
        if (entryStabilityResult != EntryTargetStabilityResult.STABLE) {
            logReceivedGreetingsEntrySkip(
                when (entryStabilityResult) {
                    EntryTargetStabilityResult.WAITING_FOR_STABLE_SAMPLE -> "ENTRY_TARGET_STABILITY_WAIT"
                    EntryTargetStabilityResult.NOT_LOCATING_ENTRY -> "ENTRY_TARGET_OBSERVATION_NOT_ACTIVE"
                    EntryTargetStabilityResult.STABLE -> error("unreachable")
                }
            )
            return entryStabilityResult == EntryTargetStabilityResult.WAITING_FOR_STABLE_SAMPLE
        }

        // This second tree is acquired immediately before dispatch. It must still identify the
        // same window and exactly the same label/clickable-parent geometry; otherwise the list
        // moved, recycled a row, or navigated while the earlier candidate was being evaluated.
        val latestInspection = inspectReceivedGreetingsTapTarget(
            expectedWindow = firstInspection.tree.window,
            expectedWindowId = firstInspection.tree.windowId
        )
        if (latestInspection !is ReceivedGreetingsTapInspection.Ready) {
            val reason = (latestInspection as ReceivedGreetingsTapInspection.Rejected).reason
            sayHiNavigationFlowController.invalidateEntryStability()
            logReceivedGreetingsEntrySkip(reason)
            return true
        }
        if (!MomoReceivedGreetingsEntryTapPolicy.hasStableTargetPosition(
                firstTree = firstInspection.tree,
                first = firstInspection.target,
                latestTree = latestInspection.tree,
                latest = latestInspection.target
            )
        ) {
            sayHiNavigationFlowController.invalidateEntryStability()
            logReceivedGreetingsEntrySkip("TARGET_POSITION_CHANGED_BETWEEN_FRESH_SNAPSHOTS")
            host.onLog(
                "收到的招呼入口：点击前两次独立快照的标签/可点击父控件位置不一致；" +
                    "丢弃旧坐标，本轮不点击，等待列表稳定后的新快照"
            )
            return true
        }

        val tree = latestInspection.tree
        val metrics = latestInspection.metrics
        val tapTarget = latestInspection.target
        if (!host.accessibilityGateway.isWindowCurrent(tree.window)) {
            logReceivedGreetingsEntrySkip("LATEST_SNAPSHOT_BECAME_STALE_BEFORE_GESTURE")
            return true
        }
        host.onLog(
            "收到的招呼入口[PRE_TAP_REVALIDATED]：windowGeneration=${tree.window.generation}；" +
                "windowId=${tree.windowId}；snapshotAt=${tree.capturedAtEpochMs}；" +
                "display=${metrics.widthPixels}x${metrics.heightPixels}；" +
                "labelBounds=${navigationEvidenceInspector.formatBounds(tapTarget.tapBounds)}；" +
                "clickableParentBounds=${navigationEvidenceInspector.formatBounds(tapTarget.clickableAncestorBounds)}；" +
                "点击使用第二次独立快照的位置"
        )

        val tapSubmittedAt = System.currentTimeMillis()
        val snapshotAgeMs = (tapSubmittedAt - tree.capturedAtEpochMs).coerceAtLeast(0L)
        if (snapshotAgeMs > MomoReceivedGreetingsWorkflowSettings.RECEIVED_GREETINGS_PRE_TAP_MAX_SNAPSHOT_AGE_MS) {
            logReceivedGreetingsEntrySkip("LATEST_SNAPSHOT_TOO_OLD:${snapshotAgeMs}ms")
            return true
        }
        if (!host.accessibilityGateway.isWindowCurrent(tree.window)) {
            logReceivedGreetingsEntrySkip("WINDOW_CHANGED_DURING_FINAL_GESTURE_PREPARATION")
            return true
        }
        val executionContext = host.gesturePolicy.captureContext(
            tree.window,
            metrics.toGestureCoordinateContext()
        ) ?: run {
            logReceivedGreetingsEntrySkip("WINDOW_OR_DISPLAY_CONTEXT_CHANGED_AT_GESTURE_BIND")
            return true
        }
        val entryReadiness = runCatching(host.inspectReceivedGreetingsReadiness).getOrNull()
        if (entryReadiness?.isReadyForWindow(tree.window, RunMode.AI_REPLY) != true ||
            !host.isAiReplyUiOperationOwned() || !host.isBoundAiReplyUiOperationOwned(executionContext.taskLease)
        ) {
            sayHiNavigationFlowController.invalidateEntryStability()
            logReceivedGreetingsEntrySkip("ENTRY_WRITE_AUTHORIZATION_NOT_READY")
            return false
        }
        resetSayHiListSnapshotState()
        resetReceivedGreetingsEntrySearch()
        val tapRequest = GestureIntentRequest(
            id = "momo-sayhi-entry-${tapSubmittedAt}-${System.nanoTime()}",
            intent = GestureIntent.Tap(
                // Tap the session container's safe area, not the non-clickable TextView label.
                preferredBounds = tapTarget.clickableAncestorBounds,
                targetBounds = tapTarget.clickableAncestorBounds,
                durationMs = MomoSocialAdapterSettings.NAVIGATION_TAP_DURATION_MS,
                feedbackIntent = com.freedom.core.accessibility.api.GestureFeedbackIntent.NAVIGATION_ENTRY
            ),
            description = "陌陌收到的招呼入口安全点击",
            executionContext = executionContext
        )
        if (!sayHiNavigationFlowController.reserveEntryTap(tapRequest.id)) return false
        sayHiNavigationFlowController.lastReceivedGreetingsNavigationWaitActivityClass = ""
        sayHiNavigationFlowController.lastReceivedGreetingsEntryDiagnostic = ""
        sayHiNonSearchGestureInFlight = true
        val callbackGeneration = sayHiRunGenerationGuard.capture()
        fun attemptCurrent(commandId: String): Boolean =
            sayHiRunGenerationGuard.isCurrent(callbackGeneration) &&
                sayHiNavigationFlowController.isEntryRequestCurrent(commandId)
        val submission = runCatching {
            host.gesturePolicy.execute(tapRequest, object : GestureExecutionListener {
                override fun isDispatchTargetCurrent(commandId: String): Boolean {
                    if (!attemptCurrent(commandId) || !host.isAiReplyUiOperationOwned() ||
                        !host.isBoundAiReplyUiOperationOwned(executionContext.taskLease)
                    ) {
                        logReceivedGreetingsEntrySkip("ENTRY_FINAL_WRITE_AUTHORIZATION_REJECTED")
                        return false
                    }
                    val current = inspectReceivedGreetingsTapTarget(tree.window, tree.windowId)
                    val verified = current is ReceivedGreetingsTapInspection.Ready &&
                        MomoReceivedGreetingsEntryTapPolicy.hasStableTargetPosition(
                            tree, tapTarget, current.tree, current.target
                        ) && host.accessibilityGateway.isWindowCurrent(tree.window)
                    if (!verified) logReceivedGreetingsEntrySkip("ENTRY_FINAL_TARGET_CHANGED")
                    return verified
                }

                override fun onDispatched(commandId: String, dispatchedAtUptimeMs: Long) {
                    if (!attemptCurrent(commandId)) return
                    if (sayHiNavigationFlowController.recordEntryDispatch(commandId, System.currentTimeMillis())) {
                        host.onLog("收到的招呼入口[PLATFORM_DISPATCH_ATTEMPT]：commandId=$commandId；uptime=$dispatchedAtUptimeMs")
                    }
                }

                override fun onResult(result: com.freedom.core.accessibility.gesture.GestureExecutionResult) {
                    if (!attemptCurrent(result.commandId)) return
                    val platformAttempted = sayHiNavigationFlowController.receivedGreetingsEntryTapAtMs > 0L
                    val awaitEvidence = platformAttempted || result.dispatchFact != ActionDispatchFact.NOT_DISPATCHED
                    if (!sayHiNavigationFlowController.finishEntryTap(
                            result.commandId, awaitEvidence, System.currentTimeMillis()
                        )
                    ) return
                    sayHiNonSearchGestureInFlight = false
                    host.onLog("收到的招呼入口[TERMINAL]：status=${result.status}；reason=${result.reason}；" +
                        "platformAttempted=$platformAttempted；awaitPageEvidence=$awaitEvidence；" +
                        "next=${if (awaitEvidence) "VERIFY_PAGE" else "REACQUIRE_ENTRY"}")
                }
            })
        }.getOrDefault(GestureSubmission.REJECTED)
        if (submission == GestureSubmission.ACCEPTED) {
            host.onLog("收到的招呼入口：已预留安全点击；实际派发前仍须复核最新入口位置和写入授权")
        } else if (attemptCurrent(tapRequest.id)) {
            sayHiNavigationFlowController.finishEntryTap(tapRequest.id,
                submission.dispatchFact != ActionDispatchFact.NOT_DISPATCHED ||
                    sayHiNavigationFlowController.receivedGreetingsEntryTapAtMs > 0L, System.currentTimeMillis())
            sayHiNonSearchGestureInFlight = false
            logReceivedGreetingsEntrySkip("ENTRY_SUBMISSION_NOT_ACCEPTED:$submission")
        }
        return true
    }

    /**
     * Double-snapshot validation and Gesture API dispatch for the card header's exact "列表"
     * control. The actual list page is accepted only after the Activity and list container change.
     */
    internal fun dispatchSayHiCardListTap() {
        if (sayHiGestureInFlight || sayHiNavigationFlowController.sayHiCardListTapPending) return
        val now = System.currentTimeMillis()
        if (now - sayHiNavigationFlowController.lastSayHiCardListTapAtMs < MomoReceivedGreetingsWorkflowSettings.SAYHI_CARD_LIST_TAP_COOLDOWN_MS) return

        val first = inspectSayHiCardListTapTarget()
        if (first !is SayHiCardListTapInspection.Ready) {
            val reason = (first as SayHiCardListTapInspection.Rejected).reason
            logSayHiCardListTapSkip(reason)
            return
        }
        val latest = inspectSayHiCardListTapTarget()
        if (latest !is SayHiCardListTapInspection.Ready) {
            val reason = (latest as SayHiCardListTapInspection.Rejected).reason
            logSayHiCardListTapSkip(reason)
            return
        }
        if (!MomoSayHiCardListTapPolicy.hasStableTargetPosition(
                firstTree = first.tree,
                first = first.target,
                latestTree = latest.tree,
                latest = latest.target
            )
        ) {
            logSayHiCardListTapSkip("TARGET_POSITION_CHANGED_BETWEEN_FRESH_SNAPSHOTS")
            return
        }

        val tree = latest.tree
        val metrics = latest.metrics
        val target = latest.target
        if (!host.accessibilityGateway.isWindowCurrent(tree.window)) {
            logSayHiCardListTapSkip("WINDOW_STALE_BEFORE_GESTURE")
            return
        }
        val snapshotAgeMs = (System.currentTimeMillis() - tree.capturedAtEpochMs).coerceAtLeast(0L)
        if (snapshotAgeMs > MomoReceivedGreetingsWorkflowSettings.SAYHI_CARD_LIST_PRE_TAP_MAX_SNAPSHOT_AGE_MS) {
            logSayHiCardListTapSkip("SNAPSHOT_TOO_OLD:${snapshotAgeMs}ms")
            return
        }
        val executionContext = host.gesturePolicy.captureContext(
            tree.window,
            metrics.toGestureCoordinateContext()
        ) ?: run {
            logSayHiCardListTapSkip("WINDOW_OR_DISPLAY_CONTEXT_CHANGED_AT_GESTURE_BIND")
            return
        }

        val submittedAt = System.currentTimeMillis()
        val requestId = "momo-sayhi-card-list-${submittedAt}-${System.nanoTime()}"
        if (!host.isAiReplyUiOperationOwned() || executionContext.taskLease?.taskId != "AI_REPLY_RECEIVED_GREETINGS" ||
            !host.isBoundAiReplyUiOperationOwned(executionContext.taskLease) ||
            !sayHiNavigationFlowController.markCardListTapSubmitted(
                requestId, sayHiWindowStabilityKey(tree), sayHiCardTargetSignature(target)
            )
        ) {
            sayHiNavigationFlowController.resetCardStability()
            logSayHiCardListTapSkip("CARD_PAGE_NOT_STABLE_FOR_NAVIGATION")
            return
        }
        resetSayHiListSnapshotState()
        sayHiNonSearchGestureInFlight = true
        sayHiNavigationFlowController.sayHiCardListTapPending = true
        sayHiNavigationFlowController.sayHiCardListTapAtMs = submittedAt
        val request = GestureIntentRequest(
            id = requestId,
            intent = GestureIntent.Tap(
                preferredBounds = target.tapBounds,
                targetBounds = target.controlBounds,
                durationMs = MomoSocialAdapterSettings.NAVIGATION_TAP_DURATION_MS,
                feedbackIntent = com.freedom.core.accessibility.api.GestureFeedbackIntent.NAVIGATION_ENTRY
            ),
            description = "陌陌收到招呼资料卡点击列表入口",
            executionContext = executionContext
        )
        val callbackGeneration = sayHiRunGenerationGuard.capture()
        val receipt = GestureTerminalReceipt(request.id) {
            sayHiRunGenerationGuard.isCurrent(callbackGeneration) && sayHiNonSearchGestureInFlight &&
                sayHiNavigationFlowController.sayHiCardListTapAtMs == submittedAt
        }
        val submission = host.gesturePolicy.execute(request, GestureExecutionListener { result ->
            if (!receipt.claimResult(result)) return@GestureExecutionListener
            sayHiNavigationFlowController.finishCardListRequest(request.id)
            sayHiNonSearchGestureInFlight = false
            if (result.status == GestureExecutionStatus.COMPLETED) {
                sayHiNavigationFlowController.sayHiCardListTapPending = true
                sayHiNavigationFlowController.sayHiCardListTapAtMs = submittedAt
                sayHiNavigationFlowController.lastSayHiCardListTapAtMs = submittedAt
                host.onLog("收到的招呼资料卡：已通过统一手势执行精确‘列表’控件点击；等待 NewSayHiSessionListActivity 验证")
            } else {
                sayHiNavigationFlowController.sayHiCardListTapPending = false
                sayHiNavigationFlowController.markCardListTapFailed()
                host.onLog("收到的招呼资料卡：‘列表’控件手势未完成；status=${result.status}；reason=${result.reason}")
            }
        })
        if (submission != GestureSubmission.ACCEPTED && !receipt.claimSubmission(submission)) return
        if (submission == GestureSubmission.DEFERRED_NOT_READY) {
            sayHiNonSearchGestureInFlight = false
            sayHiNavigationFlowController.sayHiCardListTapPending = false
            sayHiNavigationFlowController.markCardListTapFailed()
            host.onLog("收到的招呼资料卡列表入口[DEFERRED_NOT_READY]：没有派发点击；清除旧稳定样本，重新采集资料卡快照后再尝试")
        } else if (submission != GestureSubmission.ACCEPTED) {
            sayHiNonSearchGestureInFlight = false
            sayHiNavigationFlowController.sayHiCardListTapPending = false
            sayHiNavigationFlowController.markCardListTapFailed()
            logSayHiCardListTapSkip("GESTURE_SUBMISSION_REJECTED:$submission")
        } else {
            // The pending flag was set before dispatch, preventing duplicate dispatches while
            // the Gesture API is still executing. The callback closes it on cancellation.
            host.onLog(
                "收到的招呼资料卡[PRE_TAP_REVALIDATED]：已唯一确认 close_container 与子节点‘列表’；" +
                    "labelBounds=${navigationEvidenceInspector.formatBounds(target.tapBounds)}；controlBounds=${navigationEvidenceInspector.formatBounds(target.controlBounds)}"
            )
        }
    }

    internal fun sayHiCardTargetSignature(target: MomoSayHiCardListTapDecision.Ready): String =
        listOf(target.controlPath, target.labelPath, target.controlBounds, target.tapBounds).joinToString("|")

    internal fun inspectSayHiCardListTapTarget(): SayHiCardListTapInspection {
        val tree = host.accessibilityGateway.inspectActiveWindow(
            TreeInspectionRequest(
                maxNodes = MomoSocialAdapterSettings.NAVIGATION_EVIDENCE_MAX_NODES,
                textCapture = NodeTextCapture.EPHEMERAL
            )
        ) ?: return SayHiCardListTapInspection.Rejected("ACTIVE_WINDOW_TREE_UNAVAILABLE")
        val metrics = runCatching { host.accessibilityGateway.displayMetrics() }.getOrNull()
            ?: return SayHiCardListTapInspection.Rejected("DISPLAY_METRICS_UNAVAILABLE")
        val decision = MomoSayHiCardListTapPolicy.evaluate(
            tree = tree,
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels
        )
        return when (decision) {
            is MomoSayHiCardListTapDecision.Ready -> {
                if (!host.accessibilityGateway.isWindowCurrent(tree.window)) {
                    SayHiCardListTapInspection.Rejected("WINDOW_NOT_CURRENT")
                } else SayHiCardListTapInspection.Ready(tree, metrics, decision)
            }
            is MomoSayHiCardListTapDecision.Rejected -> SayHiCardListTapInspection.Rejected(decision.reason)
        }
    }

    internal fun logSayHiCardListTapSkip(reason: String) {
        host.onLog("收到的招呼资料卡列表入口：未点击；原因=$reason")
    }

    /**
     * Searches the complete ordinary Message-list surface for the received-greetings entry.
     * A miss in the current viewport is not terminal: swipe toward later rows, confirm that
     * direction's boundary with two successful no-motion observations, then sweep back once.
     * Every gesture is tied to a newly inspected CHAT_LIST snapshot and a freshly resolved safe
     * viewport that excludes the mf_view overlay.
     */
    internal fun performReceivedGreetingsEntrySearchStep(): Boolean {
        if (receivedGreetingsEntrySearchController.isComplete()) return false
        if (sayHiGestureInFlight) return true

        val fresh = runCatching { host.inspectChatPage() }.getOrNull() ?: run {
            receivedGreetingsEntrySearchController.invalidateObservation()
            host.onLog("收到的招呼入口搜索暂停：无法重新读取普通消息列表；不使用旧视口坐标")
            return false
        }
        if (fresh.packageName != host.targetPackage) {
            receivedGreetingsEntrySearchController.invalidateObservation()
            host.onLog(
                "收到的招呼入口搜索暂停：当前前台包已离开目标应用；" +
                    "packageMatch=false；不跨应用派发滑动"
            )
            return false
        }
        if (fresh.pageKind != ChatPageKind.CHAT_LIST) {
            // Accessibility snapshots can briefly classify a transitioning list as UNKNOWN.
            // Keep the task alive and let the next page event retry; never reuse old coordinates.
            if (fresh.pageKind == ChatPageKind.UNKNOWN) {
                receivedGreetingsEntrySearchController.invalidateObservation()
                host.onLog("收到的招呼入口搜索暂缓：列表快照暂时为 UNKNOWN；等待新快照后重新确认，不终止导航")
                return false
            }
            resetReceivedGreetingsEntrySearch()
            host.onLog(
                "收到的招呼入口搜索暂停当前滑动：页面已切换为 ${fresh.pageKind.name}；" +
                    "不在非消息列表页面执行搜索手势，保留任务等待页面级导航"
            )
            return true
        }
        val expectedWindow = fresh.messageListTarget?.window
            ?: fresh.chatListCandidates.firstOrNull()?.rowTarget?.window
            ?: fresh.sessionListNavigationTarget?.nodeTarget?.window
            ?: run {
                receivedGreetingsEntrySearchController.invalidateObservation()
                host.onLog("收到的招呼入口搜索暂缓：新鲜列表快照尚未提供可绑定的窗口身份；等待下一次快照，不终止导航")
                return false
            }
        if (!host.accessibilityGateway.isWindowCurrent(expectedWindow) ||
            expectedWindow.packageName != host.targetPackage || expectedWindow.windowId < 0 ||
            fresh.windowGeneration > 0L && expectedWindow.generation != fresh.windowGeneration
        ) {
            receivedGreetingsEntrySearchController.invalidateObservation()
            host.onLog("收到的招呼入口搜索暂缓：当前窗口/代次与最新消息列表快照暂不一致；不派发旧坐标滑动，等待重取")
            return false
        }
        val windowIdentity = "${expectedWindow.packageName}|${expectedWindow.windowId}|${expectedWindow.generation}"
        // host.inspectChatPage() already revalidated the shared run-local memory using this fresh
        // ordinary-inbox observation. A task handoff resets only search progress, not the hint.
        // Never infer an action from the handoff's previous snapshot or saved tap coordinates.
        val observedEntryPosition = receivedGreetingsEntryPositionMemory.position
        if (receivedGreetingsEntryPositionMemory.reason == MomoReceivedGreetingsPositionReason.AMBIGUOUS_ENTRY ||
            receivedGreetingsEntryPositionMemory.reason == MomoReceivedGreetingsPositionReason.INCOMPLETE_VIEWPORT
        ) {
            receivedGreetingsEntrySearchController.invalidateObservation()
            logReceivedGreetingsEntrySkip("ENTRY_SEARCH_EVIDENCE_INCOMPLETE")
            return false
        }
        val entryPosition = receivedGreetingsEntryPositionMemory.searchPosition()
        if (entryPosition == MomoReceivedGreetingsEntryPosition.VISIBLE ||
            !receivedGreetingsEntrySearchController.isActive() || receivedGreetingsEntrySearchController.receivedGreetingsEntrySearchWindowIdentity != windowIdentity
        ) {
            if (!receivedGreetingsEntrySearchController.start(entryPosition)) {
                receivedGreetingsEntrySearchController.receivedGreetingsEntrySearchWindowIdentity = ""
                host.onLog("收到的招呼入口搜索[VISIBLE_RECHECK]：最新列表观察已见入口；不滑过入口，等待现有双快照安全点击复核")
                return true
            }
            receivedGreetingsEntrySearchController.receivedGreetingsEntrySearchWindowIdentity = windowIdentity
            val initialDirection = receivedGreetingsEntrySearchController.direction()
            host.onLog(
                "收到的招呼入口搜索开始：已确认普通消息列表窗口=$windowIdentity；" +
                    "position=${entryPosition.name}；observedPosition=${observedEntryPosition.name}；" +
                    "hintSource=${if (observedEntryPosition == MomoReceivedGreetingsEntryPosition.UNKNOWN &&
                        entryPosition != MomoReceivedGreetingsEntryPosition.UNKNOWN) "LAST_CONFIRMED_SIDE" else if (
                        entryPosition == MomoReceivedGreetingsEntryPosition.UNKNOWN) "DEFAULT_TOP" else "CURRENT_OBSERVATION"}；" +
                    "initialSwipe=${initialDirection.name}；" +
                    "initialListDirection=${if (initialDirection == VerticalSwipeDirection.DOWN) "TOWARD_START" else "TOWARD_END"}；" +
                    "当前方向到达边界仍未发现时，再反向复核全列表"
            )
        }

        val searchGeneration = receivedGreetingsEntrySearchController.captureSearchGeneration()
        val viewportFingerprint = MomoReceivedGreetingsEntryViewportEvidence.receivedGreetingsEntrySearchViewportFingerprint(fresh)
        if (viewportFingerprint.isBlank()) {
            receivedGreetingsEntrySearchController.invalidateObservation()
            host.onLog("收到的招呼入口搜索[OBSERVATION_HOLD]：列表证据不完整；不派发滑动、不确认边界")
            return false
        }
        // Same live READY owner as the dedicated greetings list. Lease admission remains
        // in the existing task executor and unified gesture pipeline; this is read-only.
        val readiness = runCatching(host.inspectReceivedGreetingsReadiness).getOrNull()
        if (readiness?.isReadyForWindow(expectedWindow, RunMode.AI_REPLY) != true ||
            !host.accessibilityGateway.isWindowCurrent(expectedWindow)
        ) {
            receivedGreetingsEntrySearchController.invalidateObservation()
            host.onLog("收到的招呼入口搜索[OBSERVATION_HOLD]：当前普通消息列表窗口尚未 READY；保留方向，仅重新观察")
            return false
        }
        val boundaryEvidence = ReceivedGreetingsEntryBoundaryPolicy.greetingSearchBoundaryEvidence(
            fresh, toTop = receivedGreetingsEntrySearchController.direction() == VerticalSwipeDirection.DOWN
        )
        val nowMs = SystemClock.elapsedRealtime()
        when (receivedGreetingsEntrySearchController.observeAfterGesture(viewportFingerprint, boundaryEvidence, nowMs)) {
            MomoReceivedGreetingsEntrySearchController.Observation.CONTINUE -> Unit
            MomoReceivedGreetingsEntrySearchController.Observation.WAIT_FOR_OBSERVATION -> {
                host.onLog("收到的招呼入口搜索[OBSERVATION_HOLD]：等待独立边界证据或无位移后的只读恢复；不派发滑动")
                return false
            }
            MomoReceivedGreetingsEntrySearchController.Observation.REVERSED -> {
                host.onLog("收到的招呼入口搜索[PHYSICAL_EDGE_CONFIRMED]：连续新鲜快照确认实际列表边界；反转方向，复核剩余列表区域")
            }
            MomoReceivedGreetingsEntrySearchController.Observation.COMPLETE -> {
                host.onLog(
                    "收到的招呼入口搜索完成：已从当前起点双向扫描普通消息列表并复核两端边界；" +
                        "仍未发现唯一‘收到的招呼’标签；不盲点其它行，也不把未命中伪装成进入成功"
                )
                return false
            }
        }

        val viewport = host.resolveSessionListSwipeViewport(fresh)
        if (viewport == null || viewport.isEmpty || viewport.width < MomoSocialAdapterSettings.MIN_SAFE_SESSION_SWIPE_WIDTH_PX ||
            viewport.height < MomoSocialAdapterSettings.MIN_SAFE_SESSION_SWIPE_HEIGHT_PX
        ) {
            host.onLog("收到的招呼入口搜索暂缓：当前快照/悬浮控件状态下没有足够大的安全列表滑动区域；等待重取")
            return true
        }
        val metrics = runCatching { host.accessibilityGateway.displayMetrics() }.getOrNull() ?: run {
            host.onLog("收到的招呼入口搜索暂缓：无法读取当前显示坐标上下文；等待下一次安全复核")
            return true
        }
        val executionContext = host.gesturePolicy.captureContext(
            expectedWindow,
            metrics.toGestureCoordinateContext()
        ) ?: run {
            host.onLog("收到的招呼入口搜索暂缓：窗口或显示坐标上下文已变化；未派发滑动")
            return true
        }
        if (!receivedGreetingsEntrySearchController.mayDispatch(
                "$windowIdentity|$viewportFingerprint|$viewport", SystemClock.elapsedRealtime()
            )
        ) {
            host.onLog("收到的招呼入口搜索[RETRY_SUPPRESSED]：attempt=${receivedGreetingsEntrySearchController.retryAttempt()}；等待退避及两次新鲜 READY 视口复核")
            return false
        }
        val direction = receivedGreetingsEntrySearchController.direction()
        val submittedAt = System.currentTimeMillis()
        val request = GestureIntentRequest(
            id = "momo-sayhi-entry-search-${submittedAt}-${System.nanoTime()}",
            intent = GestureIntent.VerticalSwipe(
                viewport = viewport,
                direction = direction,
                durationMs = MomoReceivedGreetingsWorkflowSettings.RECEIVED_GREETINGS_ENTRY_SEARCH_SCROLL_DURATION_MS
            ),
            description = if (direction == VerticalSwipeDirection.UP) {
                "收到的招呼入口搜索：沿普通消息列表向后续区域安全滚动"
            } else {
                "收到的招呼入口搜索：沿普通消息列表向前序区域安全滚动"
            },
            executionContext = executionContext
        )
        val callbackGeneration = sayHiRunGenerationGuard.capture()
        if (sayHiGestureInFlight ||
            !receivedGreetingsEntrySearchController.tryBeginGesture(searchGeneration, request.id)
        ) return true
        val submission = runCatching {
            host.gesturePolicy.execute(request, GestureExecutionListener { result ->
                if (result.commandId != request.id || !sayHiRunGenerationGuard.isCurrent(callbackGeneration)) return@GestureExecutionListener
                val completed = result.status == GestureExecutionStatus.COMPLETED
                if (!receivedGreetingsEntrySearchController.finishGesture(
                        request.id, if (completed) viewportFingerprint else null, SystemClock.elapsedRealtime()
                    )
                ) return@GestureExecutionListener
                if (completed) {
                    host.onLog(
                        "收到的招呼入口搜索滑动完成：方向=${direction.name}；" +
                            "等待新的会话行身份/位置快照后继续搜索"
                    )
                } else {
                    host.onLog(
                        "收到的招呼入口搜索滑动未完成：status=${result.status}；reason=${result.reason}；" +
                            "保留方向状态；attempt=${receivedGreetingsEntrySearchController.retryAttempt()}；进入只读退避，重新确认 READY 后才允许单次探测"
                    )
                }
            })
        }.getOrElse {
            receivedGreetingsEntrySearchController.finishGesture(request.id, null, SystemClock.elapsedRealtime())
            host.onLog("收到的招呼入口搜索暂停：手势协调器异常=${it.javaClass.simpleName}；未使用坐标兜底")
            return false
        }
        return when (submission) {
            GestureSubmission.ACCEPTED -> true
            GestureSubmission.DEFERRED_NOT_READY -> {
                receivedGreetingsEntrySearchController.finishGesture(request.id, null, SystemClock.elapsedRealtime())
                host.onLog("收到的招呼入口搜索暂缓：手势协调器尚未就绪；保留搜索方向，进入现有只读恢复")
                false
            }
            else -> {
                receivedGreetingsEntrySearchController.finishGesture(request.id, null, SystemClock.elapsedRealtime())
                host.onLog("收到的招呼入口搜索暂停：手势协调器拒绝安全滑动；submission=$submission")
                false
            }
        }
    }

    internal fun resetReceivedGreetingsEntrySearch(resetRun: Boolean = false) {
        if (resetRun) receivedGreetingsEntrySearchController.resetForRun()
        else receivedGreetingsEntrySearchController.reset()
        receivedGreetingsEntrySearchController.receivedGreetingsEntrySearchWindowIdentity = ""
    }

    internal fun inspectReceivedGreetingsTapTarget(
        expectedWindow: WindowRef? = null,
        expectedWindowId: Int? = null
    ): ReceivedGreetingsTapInspection {
        val tree = host.accessibilityGateway.inspectActiveWindow(
            TreeInspectionRequest(
                maxNodes = MomoSocialAdapterSettings.NAVIGATION_EVIDENCE_MAX_NODES,
                textCapture = NodeTextCapture.EPHEMERAL
            )
        ) ?: return ReceivedGreetingsTapInspection.Rejected("PRE_TAP_ACTIVE_WINDOW_TREE_UNAVAILABLE")
        if (tree.window.packageName != host.targetPackage) {
            return ReceivedGreetingsTapInspection.Rejected("PRE_TAP_PACKAGE_MISMATCH")
        }
        if (tree.window.windowId < 0 || tree.windowId != tree.window.windowId) {
            return ReceivedGreetingsTapInspection.Rejected("PRE_TAP_WINDOW_ID_UNAVAILABLE_OR_MISMATCHED")
        }
        if (tree.truncated) {
            return ReceivedGreetingsTapInspection.Rejected("PRE_TAP_TREE_TRUNCATED")
        }
        if (expectedWindow != null && tree.window != expectedWindow) {
            return ReceivedGreetingsTapInspection.Rejected("PRE_TAP_WINDOW_GENERATION_CHANGED")
        }
        if (expectedWindowId != null && tree.windowId != expectedWindowId) {
            return ReceivedGreetingsTapInspection.Rejected("PRE_TAP_WINDOW_ID_CHANGED")
        }
        if (!host.accessibilityGateway.isWindowCurrent(tree.window)) {
            return ReceivedGreetingsTapInspection.Rejected("PRE_TAP_WINDOW_NOT_CURRENT")
        }
        if (!MomoMessageTabAnchorResolver.isMessageWorkArea(tree.nodes, host.targetPackage)) {
            return ReceivedGreetingsTapInspection.Rejected("PRE_TAP_MESSAGE_WORK_AREA_FINGERPRINT_MISMATCH")
        }
        val metrics = runCatching { host.accessibilityGateway.displayMetrics() }.getOrNull()
            ?: return ReceivedGreetingsTapInspection.Rejected("PRE_TAP_DISPLAY_METRICS_UNAVAILABLE")
        val evidence = navigationEvidenceInspector.inspect(
            tree = tree,
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels
        )
        host.recordMomoNavigationEvidence(tree)
        val decision = MomoReceivedGreetingsEntryTapPolicy.evaluate(
            tree = tree,
            evidence = evidence,
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels
        )
        if (decision is MomoReceivedGreetingsEntryTapDecision.Rejected) {
            // The evidence inspector filters invisible nodes. A temporarily hidden label
            // inside the screen is not affirmative proof of absence from this viewport.
            val hiddenInViewport = decision.reason == "ENTRY_LABEL_COUNT=0" && tree.nodes.any { node ->
                !node.visible && !node.bounds.isEmpty && node.bounds.left < metrics.widthPixels &&
                    node.bounds.right > 0 && node.bounds.top < metrics.heightPixels && node.bounds.bottom > 0 &&
                    listOfNotNull(node.text, node.contentDescription).any { it.contains("收到的招呼") }
            }
            return ReceivedGreetingsTapInspection.Rejected(
                if (hiddenInViewport) "ENTRY_LABEL_PRESENT_BUT_NOT_VISIBLE"
                else "PRE_TAP_TARGET_REJECTED:${decision.reason};入口候选=${evidence.entryTargets.size}"
            )
        }
        return ReceivedGreetingsTapInspection.Ready(
            tree = tree,
            metrics = metrics,
            target = decision as MomoReceivedGreetingsEntryTapDecision.Ready
        )
    }

    internal fun resetSayHiListSnapshotState() {
        sayHiSnapshotCoordinator.reset()
        sayHiConfirmedListTarget = null
        lastSayHiSnapshotGateDiagnostic = ""
        lastSayHiSnapshotGateDiagnosticAtMs = 0L
        sayHiGenericChatInspectionBypassActive = false
    }

    internal fun scheduleSayHiListSnapshotInspection(
        delayMs: Long,
        reason: String,
        retry: Boolean
    ) = sayHiSnapshotCoordinator.scheduleInspection(delayMs, reason, retry)

    internal fun handleIncompleteSayHiListSnapshot(
        windowKey: String,
        stopReason: String,
        visitedNodes: Int,
        targetedSubtree: Boolean
    ) = sayHiSnapshotCoordinator.handleIncompleteSnapshot(
        windowKey,
        stopReason,
        visitedNodes,
        targetedSubtree
    )

    internal fun logReceivedGreetingsEntrySkip(reason: String) {
        val now = System.currentTimeMillis()
        if (reason != sayHiNavigationFlowController.lastReceivedGreetingsEntryDiagnostic ||
            now - sayHiNavigationFlowController.lastReceivedGreetingsEntryDiagnosticAtMs >= MomoReceivedGreetingsWorkflowSettings.RECEIVED_GREETINGS_ENTRY_DIAGNOSTIC_INTERVAL_MS
        ) {
            sayHiNavigationFlowController.lastReceivedGreetingsEntryDiagnostic = reason
            sayHiNavigationFlowController.lastReceivedGreetingsEntryDiagnosticAtMs = now
            host.onLog("收到的招呼入口：本轮未点击；原因=$reason")
        }
    }

    /**
     * Reacquires the received-greetings list from any currently exposed Momo window. The first
     * same-package window is not necessarily the list: tooltips and transient overlays can own
     * separate roots. Prefer a complete tree that actually contains the outer listview.
     */
    internal fun inspectVisibleReceivedGreetingsWindow(
        request: TreeInspectionRequest
    ): AccessibilityTreeSnapshot? {
        return sayHiAccessibilityInspector.selectVisibleReceivedGreetingsWindow(
            host.accessibilityGateway.inspectTargetWindows(request), host.targetPackage
        )
    }

    internal fun processReceivedGreetingRows(
        tree: AccessibilityTreeSnapshot,
        inspection: MomoSayHiPageInspection
    ): Boolean {
        if (hasSayHiVerifiedReturnReceipts()) return true
        if (inspection.truncated || inspection.queryBudgetExceeded || tree.truncated ||
            !inspection.containerFound || !inspection.containerMatchCountExact || inspection.containerAmbiguous
        ) return true

        if (sayHiReadOnlyStage == SayHiReadOnlyStage.DETAIL_BACK_PENDING) {
            // A visible list is not yet a verified return: preserve selected source and
            // confirmed-send proof until the original two-snapshot return gate finishes.
            return true
        }

        if (sayHiReadOnlyStage == SayHiReadOnlyStage.PROFILE_BACK_PENDING) {
            val selected = sayHiSelectedGreeting ?: run {
                // Missing selection state is not permission to choose a replacement row.
                host.onLog("收到招呼身份复核暂停：资料页返回状态缺少原始行身份；不重置流程、不选择其他行")
                return true
            }
            // Page identity must be re-established on the post-BACK snapshot before the
            // retained business identity is rebound to its new window generation.
            if (inspection.kind != MomoSayHiPageKind.RECEIVED_GREETINGS_LIST ||
                !sayHiNavigationFlowController.isReceivedListConfirmed() ||
                tree.window.packageName != host.targetPackage ||
                !host.accessibilityGateway.isWindowCurrent(tree.window)
            ) {
                host.onLog("收到招呼身份复核暂停：返回后的列表页面或当前窗口尚未重新确认；不绑定新代次、不派发点击")
                scheduleSayHiListSnapshotInspection(
                    delayMs = 350L,
                    reason = "PROFILE_RETURN_PAGE_REVALIDATION_REQUIRED",
                    retry = false
                )
                return true
            }
            // A rowKey is content evidence, not a durable contact identity. Distance, time and
            // greeting preview can change while the profile is open. Reacquire the nickname
            // candidate on the CURRENT snapshot, but never attach the old ID to that candidate.
            val resolution = MomoReceivedGreetingsIdentityFingerprintPolicy.resolveProfileReturnRow(
                inspection.listRows, selected.rowKey, selected.displayName
            )
            val candidate = resolution.row
            if (candidate == null || resolution.requiresIdentityRecheck) {
                val attempt = ++sayHiProfileRowRecoveryAttempts
                val verifiedId = sayHiSelectedContactIdentity?.takeIf {
                    sayHiSelectedIdentityStatus == MomoPlatformIdentityStatus.CONFIRMED &&
                        it.confidence == ContactIdentityConfidence.PLATFORM_ID_VERIFIED
                }?.contactId?.takeIf(String::isNotBlank)
                val currentKey = candidate?.let(MomoReceivedGreetingsIdentityFingerprintPolicy::rowKey)
                if (attempt > MomoReceivedGreetingsWorkflowSettings.SAYHI_PROFILE_ROW_RECOVERY_MAX_ATTEMPTS ||
                    (resolution.requiresIdentityRecheck &&
                        selected.recoveryRecaptures >= MomoReceivedGreetingsWorkflowSettings.SAYHI_PROFILE_ROW_RECOVERY_MAX_ATTEMPTS)
                ) {
                    return yieldSayHiProfileReturnForCoverage(selected, resolution.reason, currentKey)
                }
                host.onLog("GREETING_PROFILE_RETURN_REIDENTIFICATION reason=${resolution.reason};" +
                    "anchorHash=${selected.rowKey.take(12)};attempt=$attempt/$MomoReceivedGreetingsWorkflowSettings.SAYHI_PROFILE_ROW_RECOVERY_MAX_ATTEMPTS;processed=false")
                if (candidate != null && currentKey != null && verifiedId != null &&
                    resolution.requiresIdentityRecheck &&
                    !sayHiTraversalState.isProcessedRow(currentKey) &&
                    (!sayHiTraversalState.isDeferredRow(currentKey) ||
                        sayHiTraversalState.isDeferredRetryDue(currentKey, System.currentTimeMillis()))
                ) {
                    val avatar = candidate.avatarTapTarget
                    if (avatar != null) {
                        val stable = sayHiStableCandidateKey == currentKey &&
                            sayHiStableCandidateWindow == tree.window &&
                            sayHiStableCandidateTarget?.let {
                                MomoReceivedGreetingsAvatarTargetPolicy.sameTarget(it, avatar)
                            } == true
                        if (stable) {
                            // This is a read-only profile visit, not a chat admission. The
                            // captured ID must equal the original verified contact before the
                            // existing row-tap and send-journal gates may run.
                            val retrySelection = selected.copy(
                                rowKey = currentKey,
                                displayName = candidate.displayName.value.orEmpty(),
                                greetingText = candidate.greetingText.value,
                                timestampText = candidate.timestampText.value,
                                sourceWindow = tree.window,
                                sourceStructureFingerprint = MomoReceivedGreetingsIdentityFingerprintPolicy.treeStructureFingerprint(tree),
                                listFilterEvidence = candidate.filterEvidence,
                                profileFilterEvidence = null,
                                expectedRecoveryContactId = selected.expectedRecoveryContactId ?: verifiedId,
                                recoverySourceRowKey = selected.recoverySourceRowKey ?: selected.rowKey,
                                recoveryRecaptures = selected.recoveryRecaptures + 1
                            )
                            host.onLog("GREETING_PROFILE_RETURN_REIDENTIFICATION nextAction=RECAPTURE_CANDIDATE_ID;" +
                                "anchorHash=${selected.rowKey.take(12)};candidateHash=${currentKey.take(12)}")
                            val handled = dispatchSayHiReadOnlyAvatarTap(tree, retrySelection, avatar)
                            if (handled) return true
                            // Partially visible target: use the existing outer list swipe.
                        } else {
                            sayHiStableCandidateKey = currentKey
                            sayHiStableCandidateTarget = avatar
                            sayHiStableCandidateWindow = tree.window
                            scheduleSayHiListSnapshotInspection(350L, "PROFILE_RETURN_NICKNAME_CANDIDATE_STABILITY", retry = false)
                            return true
                        }
                    }
                } else if (candidate != null && verifiedId == null) {
                    // A missing/conflicting platform identity cannot be rebound by nickname.
                    return yieldSayHiProfileReturnForCoverage(selected, "ORIGINAL_ID_NOT_VERIFIED", currentKey)
                }
                sayHiStableCandidateKey = ""
                sayHiStableCandidateTarget = null
                sayHiStableCandidateWindow = null
                if (attempt == 1 && sayHiAutonomousBrowseController.isFinished()) {
                    sayHiAutonomousBrowseController.reset()
                }
                scheduleSayHiListSnapshotInspection(350L, "PROFILE_RETURN_ORIGINAL_ROW_REIDENTIFICATION", retry = false)
                // The same task-owned, READY-gated list scroll path already used by ordinary
                // traversal will move the viewport; no cached node or coordinate is reused.
                return false
            }
            val row = candidate
            sayHiStableCandidateKey = ""
            sayHiStableCandidateTarget = null
            sayHiStableCandidateWindow = null
            val resolvedContactId = sayHiSelectedContactIdentity
                ?.takeIf {
                    sayHiSelectedIdentityStatus == MomoPlatformIdentityStatus.CONFIRMED &&
                        it.confidence == ContactIdentityConfidence.PLATFORM_ID_VERIFIED
                }
                ?.contactId
                ?.takeIf(String::isNotBlank)
            if (resolvedContactId == null) {
                val result = classifyMomoIdentityVerification(
                    confidence = sayHiSelectedContactIdentity?.confidence,
                    contactId = sayHiSelectedContactIdentity?.contactId,
                    explicitIdentityConflict = sayHiSelectedIdentityStatus == MomoPlatformIdentityStatus.AMBIGUOUS
                )
                deferSayHiRow(selected.rowKey, result.name)
                greetingProfile.transitionAvatarClickState(MomoAvatarClickTransactionState.AVATAR_RETRY_WAITING, "原招呼行已复核；identity=${result.name}", host.onLog)
                host.recordIdentityProfileReturn("AI_REPLY_RECEIVED_GREETINGS", selected.rowKey, tree.window, result,
                    "ORIGINAL_GREETING_ROW_VERIFIED", "DEFER_CURRENT_ROW")
                host.onLog("收到招呼身份复核：原始行已找到，但资料页 ID 未达到平台身份验证标准；不点击行容器或进入会话")
                clearSayHiSelectedGreeting()
                return false
            }
            greetingProfile.transitionAvatarClickState(MomoAvatarClickTransactionState.AVATAR_COMPLETED, "原招呼行及平台身份已复核", host.onLog)
            // A changed-key visit may retire the previous retry entry only after the same
            // platform ID and the newly captured exact row have both been independently proven.
            selected.recoverySourceRowKey?.takeIf { it != selected.rowKey &&
                selected.expectedRecoveryContactId == resolvedContactId &&
                sayHiTraversalState.isDeferredRow(it)
            }?.let(::clearSayHiRowDeferral)
            val contactHash = MomoReceivedGreetingsIdentityFingerprintPolicy.contactIdHash(resolvedContactId)
            val priorSendRecords = runCatching { host.receivedGreetingsSendReturnRepository.loadAll() }.getOrElse {
                host.onLog("GREETING_JOURNAL_UNAVAILABLE：资料页已验证，但去重凭证不可读；禁止进入聊天")
                return true
            }
            val priorSend = priorSendRecords.firstOrNull { it.contactIdHash == contactHash }
            if (sayHiTraversalState.isProcessedContactHash(contactHash) || priorSend != null) {
                if (priorSend == null || priorSend.phase == ReceivedGreetingsSendReturnPhase.RETURN_VERIFIED) {
                    sayHiTraversalState.markProcessedRow(selected.rowKey)
                    clearSayHiRowDeferral(selected.rowKey)
                    persistSayHiTraversalCheckpoint()
                } else {
                    deferSayHiRow(selected.rowKey, "CONFIRMED_SEND_AWAITING_RETURN")
                }
                host.onLog("收到招呼任务：已验证联系人具有已确认发送记录；跳过重复会话，不重新输入或发送")
                clearSayHiSelectedGreeting()
                return false
            }
            // A new conversation needs final admission only after the existing return,
            // platform identity and durable send/duplicate recovery gates have succeeded.
            if (!sayHiTraversalState.isDeferredRow(selected.rowKey)) {
                val settings = readSayHiFilterSettings() ?: return true
                val evidence = (selected.profileFilterEvidence ?: ConversationFilterEvidence())
                    .supplementedBy(row.filterEvidence)
                val decision = ConversationFilterPolicy.evaluate(settings, evidence)
                if (decision.result != ConversationFilterResult.ALLOW) {
                    if (sayHiTraversalState.markFilterSkipped(selected.rowKey, row.filterEvidence, decision)) {
                        logSayHiFilterDecision(selected.rowKey, decision, settings, evidence, "PROFILE_RETURN")
                    }
                    clearSayHiSelectedGreeting()
                    // Let the normal next idle step select another visible candidate before
                    // the outer list is allowed to scroll. No extra collection is scheduled.
                    return true
                }
                if (settings.hasEnabledConditions) {
                    logSayHiFilterDecision(selected.rowKey, decision, settings, evidence, "PROFILE_RETURN")
                }
            }
            val namePath = row.namePath ?: run {
                deferSayHiRow(selected.rowKey, "ITEM_NOT_READY")
                host.onLog("收到招呼详情点击跳过：重新定位的原始消息行缺少姓名节点路径；不使用旧节点路径或坐标")
                clearSayHiSelectedGreeting()
                return false
            }
            // Rebuild the clickable row target from this post-BACK snapshot. The inspector's
            // rowPath/namePath are current-snapshot evidence; no pre-profile NodePath or bounds
            // are carried across the navigation boundary.
            val target = MomoReceivedGreetingsAvatarTargetPolicy.resolveRowTarget(
                index = NodeTreeIndex(tree),
                rowPath = NodePath(row.rowPath),
                namePath = namePath
            ) ?: run {
                deferSayHiRow(selected.rowKey, "ITEM_NOT_READY")
                host.onLog("收到招呼详情点击跳过：当前快照无法重新构建原始消息行的安全点击目标；不使用旧目标或整行坐标兜底")
                clearSayHiSelectedGreeting()
                return false
            }
            // Only after page, unique row identity, confirmed platform identity and a freshly
            // reconstructed target are all proven do we bind this selection to the current
            // list window generation and structure. The business identity itself is retained.
            val reboundSelection = selected.copy(
                sourceWindow = tree.window,
                sourceStructureFingerprint = MomoReceivedGreetingsIdentityFingerprintPolicy.treeStructureFingerprint(tree)
            )
            sayHiSelectedGreeting = reboundSelection
            host.recordIdentityProfileReturn("AI_REPLY_RECEIVED_GREETINGS", selected.rowKey, tree.window,
                MomoIdentityVerificationResult.IDENTITY_VERIFIED, "ORIGINAL_GREETING_ROW_VERIFIED", "REVALIDATE_ROW_TAP")
            host.onLog("收到招呼身份复核：返回列表页面、原始行、平台身份和新建安全目标均已确认；绑定当前窗口代次后执行二次校验")
            val handled = dispatchSayHiReadOnlyRowTap(tree, row, target)
            if (handled) {
                if (sayHiReadOnlyStage != SayHiReadOnlyStage.PROFILE_BACK_PENDING) {
                    sayHiProfileRowRecoveryAttempts = 0
                }
                return true
            }
            // A clipped exact row can also require scrolling. Bound this local recovery
            // instead of resetting its retry count merely because the old key is visible.
            if (++sayHiProfileRowRecoveryAttempts > MomoReceivedGreetingsWorkflowSettings.SAYHI_PROFILE_ROW_RECOVERY_MAX_ATTEMPTS) {
                return yieldSayHiProfileReturnForCoverage(reboundSelection, "EXACT_ROW_NOT_FULLY_VISIBLE", selected.rowKey)
            }
            scheduleSayHiListSnapshotInspection(350L, "PROFILE_RETURN_ROW_NEEDS_SCROLL", retry = false)
            return false
        }

        if (sayHiReadOnlyStage != SayHiReadOnlyStage.IDLE) return true

        // Durable sent proof outlives the expiring traversal checkpoint. An unread row
        // with a confirmed send is not eligible for another draft, even after restart.
        val sendRecords = runCatching { host.receivedGreetingsSendReturnRepository.loadAll() }.getOrElse {
            host.onLog("GREETING_JOURNAL_UNAVAILABLE：发送去重凭证不可读取；停止招呼遍历以避免重复发送")
            return true
        }
        val pendingReturns = sendRecords.filter { it.phase == ReceivedGreetingsSendReturnPhase.SEND_CONFIRMED }
        if (pendingReturns.isNotEmpty()) {
            if (!isReceivedGreetingsListConfirmed() || !host.accessibilityGateway.isWindowCurrent(tree.window) ||
                !sayHiRestoredReturnConfirmation.observe(receivedGreetingsListWindowIdentity(), SystemClock.uptimeMillis())
            ) {
                scheduleSayHiListSnapshotInspection(
                    delayMs = 650L, reason = "GREETING_RESTORED_SEND_PENDING_LIST_RETURN", retry = false
                )
                return true
            }
            // Fresh, current, consecutively stable list evidence repairs a RETURN_PENDING
            // checkpoint from an interrupted process without submitting a second BACK.
            for (record in pendingReturns) {
                if (!runCatching {
                        sayHiSendReturnJournal.confirmVerifiedReturn(record.rowKeyHash, record.contactIdHash)
                    }.getOrDefault(false)
                ) {
                    host.onLog("GREETING_RESTORED_RETURN_BLOCKED reason=RETURN_FACT_PERSIST_FAILED")
                    return true
                }
                sayHiTraversalState.markProcessedRow(record.rowKeyHash)
                sayHiTraversalState.markProcessedContactHash(record.contactIdHash)
                clearSayHiRowDeferral(record.rowKeyHash)
                recordSayHiVerifiedReturnReceipt(record.sendConfirmationHash)
            }
            sayHiRestoredReturnConfirmation.reset()
            host.onLog("GREETING_RESTORED_RETURN_VERIFIED：已发送联系人经列表双快照完成返回；未重复发送、已补写游标")
            return true
        }
        val confirmedRows = sendRecords.mapTo(HashSet<String>()) { it.rowKeyHash }
        val candidates = inspection.listRows.filter { row ->
            row.unread.status == EvidenceStatus.CONFIRMED && row.unread.value == true
        }
        val settings = readSayHiFilterSettings()
        val unprocessedCandidates = candidates.filter { row ->
            val key = MomoReceivedGreetingsIdentityFingerprintPolicy.rowKey(row)
            key !in confirmedRows && !sayHiTraversalState.isProcessedRow(key) && !sayHiTraversalState.isDeferredRow(key) &&
                settings != null && (!settings.hasEnabledConditions ||
                    // Keep the existing duplicate-row safety path authoritative. An ambiguous row
                    // key must not be used to cache a filter exclusion for another visible row.
                    (inspection.listRows.count { MomoReceivedGreetingsIdentityFingerprintPolicy.rowKey(it) == key } != 1 ||
                        passesSayHiListFilter(key, settings, row.filterEvidence)))
        }
        // Read-only recovery probe: the old finite click budget is never reset just
        // because a timer fired. Inspect a NEW unique and independently safe row target.
        // The traversal ledger requires TWO fresh, equal changed-evidence snapshots.
        val exhaustedProbePending = inspectExhaustedSayHiSafeTargetEvidence(
            tree, inspection, candidates, confirmedRows
        )
        val deferredRetryCandidates = candidates.filter { row ->
            val key = MomoReceivedGreetingsIdentityFingerprintPolicy.rowKey(row)
            key !in confirmedRows && sayHiTraversalState.isDeferredRetryDue(key, System.currentTimeMillis())
        }
        // New users are isolated from one user's transient failures. Deferred users get a
        // bounded retry opportunity only after currently visible fresh candidates are handled.
        // Retain the pending row identity across a pre-dispatch deferral, but never its
        // coordinates. If it is still eligible and visible, prefer it on the fresh snapshot.
        val candidate = (unprocessedCandidates.firstOrNull {
            MomoReceivedGreetingsIdentityFingerprintPolicy.rowKey(it) == sayHiStableCandidateKey
        } ?: deferredRetryCandidates.firstOrNull {
            MomoReceivedGreetingsIdentityFingerprintPolicy.rowKey(it) == sayHiStableCandidateKey
        } ?: unprocessedCandidates.firstOrNull() ?: deferredRetryCandidates.firstOrNull()) ?: run {
            sayHiStableCandidateKey = ""
            sayHiStableCandidateTarget = null
            sayHiStableCandidateWindow = null
            // Do not scroll away while the second safe-evidence observation is pending.
            // A configuration read failure is not evidence that the scan is complete.
            return exhaustedProbePending || settings == null
        }
        sayHiDeferredSafeEvidenceOnlyWait = false
        val key = MomoReceivedGreetingsIdentityFingerprintPolicy.rowKey(candidate)
        if (inspection.listRows.count { MomoReceivedGreetingsIdentityFingerprintPolicy.rowKey(it) == key } != 1) {
            deferSayHiRow(key, "ROW_NOT_SAFELY_ACTIONABLE")
            host.onLog("收到招呼头像点击跳过：当前可见列表存在无法区分的重复消息行；不猜测目标用户")
            return false
        }
        val target = candidate.avatarTapTarget ?: run {
            deferSayHiRow(key, "ROW_NOT_SAFELY_ACTIONABLE")
            host.onLog("收到招呼头像点击跳过：未找到唯一、可见且尺寸受限的头像节点（userlist_item_iv_face/img_avatar/icon）；不点击整行")
            return false
        }
        val priorTarget = sayHiStableCandidateTarget
        val stable = sayHiStableCandidateKey == key &&
            sayHiStableCandidateWindow == tree.window && priorTarget != null &&
            MomoReceivedGreetingsAvatarTargetPolicy.sameTarget(priorTarget, target)
        if (!stable) {
            sayHiStableCandidateKey = key
            sayHiStableCandidateTarget = target
            sayHiStableCandidateWindow = tree.window
            host.onLog("收到招呼未读消息：已定位头像资源节点并记录候选；等待第二份稳定快照后再点击")
            return true
        }
        val selected = SayHiSelectedGreeting(
            rowKey = key,
            displayName = candidate.displayName.value.orEmpty(),
            greetingText = candidate.greetingText.value,
            timestampText = candidate.timestampText.value,
            sourceWindow = tree.window,
            sourceStructureFingerprint = MomoReceivedGreetingsIdentityFingerprintPolicy.treeStructureFingerprint(tree),
            listFilterEvidence = candidate.filterEvidence
        )
        return dispatchSayHiReadOnlyAvatarTap(tree, selected, target)
    }

    /** Finish only this local source-recovery round. The existing durable coverage obligation
     * ensures the ordinary traversal revisits the skipped area without inventing a processed
     * user or leaving an unobservable old row key as a new retry debt. */
    internal fun yieldSayHiProfileReturnForCoverage(
        selected: SayHiSelectedGreeting,
        reason: String,
        currentCandidateKey: String?
    ): Boolean {
        try {
            sayHiTraversalState.requestProfileReturnCoverageRevisit()
            // A currently observable candidate may be retried later; an absent old key must
            // not be newly inserted into the exact-row deferral ledger.
            currentCandidateKey?.takeIf {
                !sayHiTraversalState.isProcessedRow(it) && !sayHiTraversalState.isDeferredRow(it)
            }?.let { deferSayHiRow(it, "PROFILE_RETURN_REIDENTIFICATION_RETRYABLE") }
        } catch (failure: Throwable) {
            host.onLog("GREETING_PROFILE_RETURN_REIDENTIFICATION reason=RECOVERY_CHECKPOINT_WRITE_FAILED;" +
                "exception=${failure.javaClass.simpleName};nextAction=RETRY_CHECKPOINT")
            scheduleSayHiListSnapshotInspection(500L, "PROFILE_RETURN_RECOVERY_CHECKPOINT_WRITE_FAILED", retry = false)
            return true
        }
        host.onLog("GREETING_PROFILE_RETURN_REIDENTIFICATION result=RETRYABLE;reason=$reason;" +
            "anchorHash=${selected.rowKey.take(12)};nextAction=CONTINUE_TRAVERSAL_AND_COVERAGE_REVISIT;processed=false")
        clearSayHiSelectedGreeting()
        sayHiStableCandidateKey = ""
        sayHiStableCandidateTarget = null
        sayHiStableCandidateWindow = null
        sayHiAutonomousBrowseController.reset()
        scheduleSayHiListSnapshotInspection(350L, "PROFILE_RETURN_RECOVERY_YIELD", retry = false)
        return true
    }

    internal fun readSayHiFilterSettings(): ConversationFilterSettings? {
        val settings = runCatching { host.conversationFilterSettings() }.getOrNull()
        if (settings == null) {
            if (!sayHiFilterSettingsUnavailableLogged) {
                sayHiFilterSettingsUnavailableLogged = true
                host.onLog("CONVERSATION_FILTER_SETTINGS_UNAVAILABLE nextAction=WAIT_FOR_SETTINGS")
            }
            return null
        }
        sayHiFilterSettingsUnavailableLogged = false
        sayHiTraversalState.updateFilterSettings(settings)
        return settings
    }

    internal fun passesSayHiListFilter(
        rowKey: String, settings: ConversationFilterSettings, evidence: ConversationFilterEvidence
    ): Boolean {
        if (sayHiTraversalState.isDeferredRow(rowKey) || !settings.hasEnabledConditions) return true
        if (sayHiTraversalState.isFilterSkipped(rowKey, evidence)) return false
        val decision = ConversationFilterPolicy.evaluate(settings, evidence)
        // Missing list evidence is not a rejection: the original profile visit can fill it.
        // Log changed decisions for all candidates, including those not selected before a yield.
        if (sayHiTraversalState.recordListFilterDecision(rowKey, evidence, decision)) {
            logSayHiFilterDecision(rowKey, decision, settings, evidence, "LIST")
        }
        return decision.result != ConversationFilterResult.EXCLUDE
    }

    internal fun logSayHiFilterDecision(
        rowKey: String,
        decision: ConversationFilterDecision,
        settings: ConversationFilterSettings,
        evidence: ConversationFilterEvidence,
        stage: String
    ) {
        val nextAction = when {
            stage == "LIST" && decision.result != ConversationFilterResult.EXCLUDE -> "CANDIDATE_PENDING_PROFILE"
            decision.result == ConversationFilterResult.ALLOW -> "CONTINUE_ORIGINAL_WORKFLOW"
            decision.result == ConversationFilterResult.UNKNOWN -> "RECHECK_ON_NEXT_VISIT_OR_EVIDENCE_CHANGE"
            else -> "CONTINUE_TRAVERSAL"
        }
        val event = when (decision.result) {
            ConversationFilterResult.ALLOW -> "CONVERSATION_FILTER_ALLOWED"
            ConversationFilterResult.EXCLUDE -> "CONVERSATION_FILTER_EXCLUDED"
            ConversationFilterResult.UNKNOWN -> "CONVERSATION_FILTER_UNKNOWN"
        }
        // Only normalized threshold/decision information; no raw identifiers or profile text.
        host.onLog("$event task=RECEIVED_GREETINGS;rowHash=${rowKey.take(12)};stage=$stage reason=${decision.reason ?: "NONE"};" +
            "thresholdMinutes=${settings.maxLastActiveMinutes};" +
            "observedMinutes=${evidence.lastActiveMinutes ?: "UNKNOWN"};" +
            "maxDistanceKm=${settings.maxDistanceKm};observedDistanceKm=${evidence.distanceKm ?: "UNKNOWN"};" +
            "minAge=${settings.minAge};maxAge=${settings.maxAge};observedAge=${evidence.age ?: "UNKNOWN"};" +
            "nextAction=$nextAction")
    }

    internal fun dispatchSayHiReadOnlyAvatarTap(
        tree: AccessibilityTreeSnapshot,
        selected: SayHiSelectedGreeting,
        target: MomoIdentityTapTarget,
        allowFreshRevalidation: Boolean = true
    ): Boolean {
        val readiness = sayHiTapReadiness(tree, target)
        when (readiness) {
            MomoSayHiTapReadiness.NEEDS_SCROLL -> {
                // Keep only the stable row identity while the list moves. Every later pass still
                // reacquires a fresh tree and rechecks the current geometry before tapping.
                // Do not relax the tap bounds: let the outer vertical list move it fully onscreen.
                host.onLog(
                    "收到招呼头像点击暂缓：头像未完整落在显示范围内；" +
                        "目标=${navigationEvidenceInspector.formatBounds(target.targetBounds)}；先滚动外层 listview，再重新识别"
                )
                return false
            }
            MomoSayHiTapReadiness.REACQUIRE_SNAPSHOT -> {
                if (!allowFreshRevalidation) {
                    host.onLog("收到招呼头像点击暂缓：复核快照仍不满足窗口或时效条件；等待新快照")
                    scheduleSayHiListSnapshotInspection(
                        delayMs = 350L,
                        reason = "AVATAR_TAP_REVALIDATION_REQUIRED",
                        retry = false
                    )
                    return true
                }
            }
            MomoSayHiTapReadiness.READY -> Unit
        }
        if (readiness == MomoSayHiTapReadiness.REACQUIRE_SNAPSHOT) {
            val freshRequest = TreeInspectionRequest(
                maxNodes = 1_200,
                maxDepth = 48,
                maxDurationMs = 900L,
                allowVisibleWindowFallback = true,
                textCapture = NodeTextCapture.EPHEMERAL
            )
            val freshTree = inspectVisibleReceivedGreetingsWindow(freshRequest)
                ?: host.accessibilityGateway.inspectActiveWindow(freshRequest)
            if (freshTree == null || freshTree.truncated ||
                freshTree.window.packageName != host.targetPackage ||
                !MomoReceivedGreetingsSurfaceFingerprint.hasReceivedGreetingsListFingerprint(freshTree) ||
                !host.accessibilityGateway.isWindowCurrent(freshTree.window)
            ) {
                host.onLog("收到招呼头像点击暂缓：旧快照已过期，无法获取当前完整列表快照；不使用旧坐标，安排重新取快照")
                scheduleSayHiListSnapshotInspection(
                    delayMs = 350L,
                    reason = "AVATAR_TAP_FRESH_SNAPSHOT_UNAVAILABLE",
                    retry = false
                )
                return true
            }
            val freshInspection = sayHiAccessibilityInspector.inspect(freshTree)
            if (freshInspection.kind != MomoSayHiPageKind.RECEIVED_GREETINGS_LIST ||
                freshInspection.truncated || freshInspection.queryBudgetExceeded ||
                !freshInspection.containerFound || !freshInspection.containerMatchCountExact ||
                freshInspection.containerAmbiguous
            ) {
                host.onLog("收到招呼头像点击暂缓：新快照无法完整确认收到招呼列表；保留当前位置，不使用旧坐标")
                return true
            }
            val matchingRows = freshInspection.listRows.filter { row -> MomoReceivedGreetingsIdentityFingerprintPolicy.rowKey(row) == selected.rowKey }
            val freshTarget = matchingRows.singleOrNull()?.avatarTapTarget
            if (matchingRows.size != 1 || freshTarget == null) {
                host.onLog("收到招呼头像点击取消：新快照无法唯一找到原始未读用户行；不改点其他用户")
                sayHiStableCandidateKey = ""
                sayHiStableCandidateTarget = null
                sayHiStableCandidateWindow = null
                return true
            }
            if (!MomoReceivedGreetingsAvatarTargetPolicy.sameTarget(target, freshTarget)) {
                // Position changed while the old snapshot aged. Replace the candidate geometry and
                // require another independent snapshot before any gesture is allowed.
                sayHiStableCandidateKey = selected.rowKey
                sayHiStableCandidateTarget = freshTarget
                sayHiStableCandidateWindow = freshTree.window
                host.onLog("收到招呼头像点击暂缓：新快照中同一用户头像位置已变化；更新目标并等待下一份稳定快照")
                return true
            }
            host.onLog("收到招呼头像点击复核：已丢弃旧坐标；新鲜完整快照再次确认同一用户行和头像位置")
            return dispatchSayHiReadOnlyAvatarTap(
                tree = freshTree,
                selected = selected.copy(
                    sourceWindow = freshTree.window,
                    sourceStructureFingerprint = MomoReceivedGreetingsIdentityFingerprintPolicy.treeStructureFingerprint(freshTree),
                    listFilterEvidence = matchingRows.single().filterEvidence
                ),
                target = freshTarget,
                allowFreshRevalidation = false
            )
        }
        if (!sayHiTraversalState.isDeferredRow(selected.rowKey)) {
            val settings = readSayHiFilterSettings() ?: return true
            if (!passesSayHiListFilter(selected.rowKey, settings, selected.listFilterEvidence)) {
                sayHiStableCandidateKey = ""
                sayHiStableCandidateTarget = null
                sayHiStableCandidateWindow = null
                return true
            }
        }
        val metrics = host.accessibilityGateway.displayMetrics()
        val executionContext = host.gesturePolicy.captureContext(tree.window, metrics.toGestureCoordinateContext())
            ?: run {
                host.onLog("收到招呼头像点击暂缓：窗口或显示坐标上下文发生变化；不使用当前坐标，安排新快照")
                scheduleSayHiListSnapshotInspection(
                    delayMs = 350L,
                    reason = "AVATAR_TAP_COORDINATE_CONTEXT_CHANGED",
                    retry = false
                )
                return true
            }
        sayHiStableCandidateKey = ""
        sayHiStableCandidateTarget = null
        sayHiStableCandidateWindow = null
        sayHiSelectedGreeting = selected
        sayHiSelectedContactIdentity = null
        sayHiSelectedIdentityStatus = MomoPlatformIdentityStatus.MISSING
        greetingProfile.resetProfileCapture()
        // The existing fresh list/tree/row checks above establish these source-specific facts.
        greetingProfile.transitionAvatarClickState(MomoAvatarClickTransactionState.AVATAR_PAGE_READING, "收到招呼原列表快照已核验", host.onLog)
        greetingProfile.transitionAvatarClickState(MomoAvatarClickTransactionState.AVATAR_LOCATING, "收到招呼原始行头像目标已重新定位", host.onLog)
        greetingProfile.transitionAvatarClickState(MomoAvatarClickTransactionState.AVATAR_IDENTITY_VERIFYING, "收到招呼行身份及窗口目标已复核", host.onLog)
        greetingProfile.transitionAvatarClickState(MomoAvatarClickTransactionState.AVATAR_CLICKING, "收到招呼头像动作上下文已取得", host.onLog)
        sayHiProfileRowRecoveryAttempts = 0
        clearSayHiRowTapEvidence()
        sayHiReadOnlyStageStartedAtMs = System.currentTimeMillis()
        sayHiReadOnlyStage = SayHiReadOnlyStage.AVATAR_TAP_PENDING
        sayHiNonSearchGestureInFlight = true
        val request = GestureIntentRequest(
            id = "momo-sayhi-avatar-${System.nanoTime()}",
            intent = GestureIntent.Tap(
                preferredBounds = target.preferredBounds,
                targetBounds = target.targetBounds,
                durationMs = MomoSocialAdapterSettings.NAVIGATION_TAP_DURATION_MS,
                feedbackIntent = com.freedom.core.accessibility.api.GestureFeedbackIntent.NAVIGATION_ENTRY
            ),
            description = "陌陌收到招呼未读行头像身份读取（只读）",
            executionContext = executionContext
        )
        val callbackGeneration = sayHiRunGenerationGuard.capture()
        host.executeIdentityGesture(request, isCurrent = {
            sayHiRunGenerationGuard.isCurrent(callbackGeneration) &&
                sayHiSelectedGreeting === selected &&
                sayHiReadOnlyStage == SayHiReadOnlyStage.AVATAR_TAP_PENDING
        }) { outcome, reason, dispatched, deferred ->
            host.recordIdentityAvatarResult("AI_REPLY_RECEIVED_GREETINGS", request, outcome, reason, dispatched)
            greetingProfile.settleAvatarOutcome(outcome, host.onLog)
            sayHiNonSearchGestureInFlight = false
            when (outcome) {
                ProfileScrollOutcome.COMPLETED, ProfileScrollOutcome.UNKNOWN -> {
                    sayHiReadOnlyStage = SayHiReadOnlyStage.WAITING_PROFILE
                    sayHiReadOnlyStageStartedAtMs = System.currentTimeMillis()
                    host.onLog("收到招呼头像导航：手势结果=${outcome.name}；保留原行，等待独立页面证明，不点击消息行")
                }
                ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED -> {
                    if (deferred) {
                        clearSayHiSelectedGreeting()
                        sayHiStableCandidateKey = selected.rowKey
                        scheduleSayHiListSnapshotInspection(
                            delayMs = 500L,
                            reason = "AVATAR_TAP_CALLBACK_DEFERRED",
                            retry = false
                        )
                    } else {
                        deferSayHiRow(selected.rowKey, "ITEM_NOT_READY")
                        clearSayHiSelectedGreeting()
                    }
                    host.onLog("收到招呼头像导航未执行：reason=$reason；重新定位，不改用整行点击")
                }
            }
        }
        return true
    }

    internal fun dispatchSayHiReadOnlyRowTap(
        tree: AccessibilityTreeSnapshot,
        row: MomoSayHiListRow,
        target: MomoIdentityTapTarget
    ): Boolean {
        when (sayHiTapReadiness(tree, target)) {
            MomoSayHiTapReadiness.NEEDS_SCROLL -> {
                host.onLog(
                    "收到招呼详情点击暂缓：原消息行未完整落在显示范围内；" +
                        "目标=${navigationEvidenceInspector.formatBounds(target.targetBounds)}；先滚动外层 listview"
                )
                return false
            }
            MomoSayHiTapReadiness.REACQUIRE_SNAPSHOT -> {
                host.onLog("收到招呼详情点击暂缓：快照或窗口上下文已失效；等待新快照，不使用旧坐标")
                scheduleSayHiListSnapshotInspection(
                    delayMs = 350L,
                    reason = "ROW_TAP_REVALIDATION_REQUIRED",
                    retry = false
                )
                return true
            }
            MomoSayHiTapReadiness.READY -> Unit
        }
        val selected = sayHiSelectedGreeting ?: return false
        val revalidationFailure = revalidateSayHiRowTarget(tree, row, target, selected)
        if (revalidationFailure != null) {
            val diagnostic = MomoReceivedGreetingsRowNavigationDiagnostics.describe(tree, row, target, revalidationFailure, navigationEvidenceInspector::formatBounds)
            sayHiNonSearchGestureInFlight = false
            deferSayHiRow(
                selected.rowKey,
                revalidationFailure,
                failureEvidenceHash = MomoReceivedGreetingsIdentityFingerprintPolicy.sayHiSafeTargetEvidenceHash(tree, row, target),
                kind = MomoSayHiTraversalState.DeferralKind.SAFE_TARGET_VALIDATION
            )
            host.onLog(
                "收到招呼整行点击取消：安全区域二次校验失败；reason=$revalidationFailure；" +
                    "$diagnostic；不派发坐标；当前用户已隔离，其他可安全处理用户继续遍历"
            )
            clearSayHiSelectedGreeting()
            sayHiStableCandidateKey = ""
            sayHiStableCandidateTarget = null
            sayHiStableCandidateWindow = null
            scheduleSayHiListSnapshotInspection(
                delayMs = 350L,
                reason = "ROW_SAFE_TAP_TARGET_SECOND_VALIDATION_FAILED",
                retry = false
            )
            return true
        }
        val metrics = host.accessibilityGateway.displayMetrics()
        val executionContext = host.gesturePolicy.captureContext(tree.window, metrics.toGestureCoordinateContext())
            ?: run {
                host.onLog("收到招呼详情点击暂缓：窗口或显示坐标上下文发生变化；安排新快照，不使用旧坐标")
                scheduleSayHiListSnapshotInspection(
                    delayMs = 350L,
                    reason = "ROW_TAP_COORDINATE_CONTEXT_CHANGED",
                    retry = false
                )
                return true
            }
        retireGreetingDetailIdentityRecheck()
        sayHiReadOnlyStage = SayHiReadOnlyStage.ROW_TAP_PENDING
        sayHiReadOnlyStageStartedAtMs = System.currentTimeMillis()
        sayHiNonSearchGestureInFlight = true
        pendingSayHiRowTapTarget = target
        sayHiUnverifiedBackAttempted = false
        sayHiUnverifiedBackAttemptActivity = ""
        pendingSayHiRowTapSubmittedAtUptimeMs = 0L
        pendingSayHiRowTapWindowId = tree.window.windowId
        sayHiRowTapFeedbackState = SayHiRowTapFeedbackState.NOT_DISPATCHED
        sayHiRowTapHitReason = ""
        val gestureCommandId = "momo-sayhi-row-detail-${System.nanoTime()}"
        pendingSayHiRowTapGestureCommandId = gestureCommandId
        val request = GestureIntentRequest(
            id = gestureCommandId,
            intent = GestureIntent.Tap(
                preferredBounds = target.preferredBounds,
                targetBounds = target.targetBounds,
                durationMs = MomoSocialAdapterSettings.NAVIGATION_TAP_DURATION_MS,
                feedbackIntent = com.freedom.core.accessibility.api.GestureFeedbackIntent.NAVIGATION_ENTRY
            ),
            description = "陌陌收到招呼用户行安全区域进入聊天详情",
            executionContext = executionContext
        )
        val callbackGeneration = sayHiRunGenerationGuard.capture()
        fun currentRowVisit(): Boolean =
            sayHiRunGenerationGuard.isCurrent(callbackGeneration) &&
                pendingSayHiRowTapGestureCommandId == request.id &&
                sayHiSelectedGreeting === selected && pendingSayHiRowTapTarget === target &&
                host.captureOcrTaskLease() == executionContext.taskLease

        pendingSayHiRowTapVisitCurrent = ::currentRowVisit
        val receipt = GestureTerminalReceipt(request.id) {
            currentRowVisit() && sayHiReadOnlyStage == SayHiReadOnlyStage.ROW_TAP_PENDING
        }
        val submission = runCatching {
            host.gesturePolicy.execute(request, object : GestureExecutionListener {
                override fun isDispatchTargetCurrent(commandId: String): Boolean =
                    receipt.isPending(commandId) && host.accessibilityGateway.isWindowCurrent(tree.window)

                override fun onDispatched(commandId: String, dispatchedAtUptimeMs: Long) {
                    if (receipt.isPending(commandId) && pendingSayHiRowTapSubmittedAtUptimeMs == 0L) {
                        pendingSayHiRowTapSubmittedAtUptimeMs = dispatchedAtUptimeMs
                        sayHiRowTapFeedbackState = SayHiRowTapFeedbackState.WAITING
                    }
                }

                override fun onResult(result: com.freedom.core.accessibility.gesture.GestureExecutionResult) {
                    if (!receipt.claimResult(result)) return
                    sayHiNonSearchGestureInFlight = false
                    if (result.status == GestureExecutionStatus.COMPLETED) {
                        sayHiRowTapCompleted = true
                        sayHiReadOnlyStage = SayHiReadOnlyStage.WAITING_DETAIL
                        sayHiReadOnlyStageStartedAtMs = System.currentTimeMillis()
                        if (sayHiRowTapFeedbackState == SayHiRowTapFeedbackState.REJECTED) {
                            host.onLog("收到招呼点击后核验失败：TYPE_VIEW_CLICKED 未命中会话行安全区域；reason=$sayHiRowTapHitReason；禁止 OCR，转入安全回退判定")
                        } else {
                            host.onLog("收到招呼详情导航：用户行安全区域手势已完成；验证目标聊天，来源反馈缺失时独立复核平台身份后才允许读取")
                        }
                    } else if (result.status == GestureExecutionStatus.DEFERRED && pendingSayHiRowTapSubmittedAtUptimeMs == 0L) {
                        resetSayHiRowTapTransaction()
                        sayHiReadOnlyStage = SayHiReadOnlyStage.PROFILE_BACK_PENDING
                        host.onLog("收到招呼详情点击[DEFERRED]：平台尚未派发用户行点击；保留已验证身份和原始行，等待新鲜列表快照重新识别")
                        scheduleSayHiListSnapshotInspection(
                            delayMs = 500L,
                            reason = "ROW_TAP_CALLBACK_DEFERRED",
                            retry = false
                        )
                    } else {
                        val activityAfterGesture = host.activityClass()
                        if (host.inspectCurrentChatDetailFingerprint() != null) {
                            sayHiReadOnlyStage = SayHiReadOnlyStage.WAITING_DETAIL
                            sayHiReadOnlyStageStartedAtMs = System.currentTimeMillis()
                            host.onLog("收到招呼详情导航：手势终态=${result.status}，但当前页面已是目标聊天 Activity；继续等待活动窗口二次确认")
                        } else if (!isReceivedGreetingsListStructureVisible()) {
                            sayHiReadOnlyStage = SayHiReadOnlyStage.WAITING_DETAIL
                            sayHiReadOnlyStageStartedAtMs = System.currentTimeMillis()
                            host.onLog("收到招呼详情点击异常：手势终态=${result.status}，页面=${activityAfterGesture}；不执行 OCR，转入安全 BACK")
                            returnFromUnverifiedSayHiDetailNavigation(
                                activityAfterGesture,
                                "GESTURE_TERMINAL_${result.status}:${result.reason}"
                            )
                        } else {
                            deferSayHiRow(selected.rowKey, "ITEM_NOT_READY")
                            clearSayHiSelectedGreeting()
                            host.onLog("收到招呼详情导航未完成：status=${result.status}；reason=${result.reason}；仍在列表时跳过原行，不执行备用点击")
                        }
                    }
                }
            })
        }.getOrElse { error ->
            if (!receipt.claimSubmission(GestureSubmission.REJECTED)) return true
            sayHiNonSearchGestureInFlight = false
            val activityAfterFailure = host.activityClass()
            if (!isReceivedGreetingsListStructureVisible() &&
                (activityAfterFailure.isNotBlank() || host.inspectCurrentChatDetailFingerprint() != null)
            ) {
                sayHiReadOnlyStage = SayHiReadOnlyStage.WAITING_DETAIL
                sayHiReadOnlyStageStartedAtMs = System.currentTimeMillis()
                host.onLog("收到招呼详情点击执行异常：页面已离开原列表；不执行 OCR，申请安全 BACK")
                returnFromUnverifiedSayHiDetailNavigation(
                    activityAfterFailure, "GESTURE_EXECUTOR_EXCEPTION:${error.javaClass.simpleName}"
                )
            } else {
                deferSayHiRow(selected.rowKey, "ITEM_NOT_READY")
                clearSayHiSelectedGreeting()
                host.onLog("收到招呼详情导航失败：手势执行器异常；不执行坐标兜底")
            }
            return true
        }
        if (submission != GestureSubmission.ACCEPTED && !receipt.claimSubmission(submission)) return true
        if (submission == GestureSubmission.DEFERRED_NOT_READY && pendingSayHiRowTapSubmittedAtUptimeMs == 0L) {
            sayHiNonSearchGestureInFlight = false
            resetSayHiRowTapTransaction()
            sayHiReadOnlyStage = SayHiReadOnlyStage.PROFILE_BACK_PENDING
            host.onLog("收到招呼消息行点击[DEFERRED_NOT_READY]：平台手势未派发；保留已验证身份和原始行，不进入详情；重新扫描后再确认")
            scheduleSayHiListSnapshotInspection(
                delayMs = 500L,
                reason = "ROW_TAP_SUBMISSION_DEFERRED",
                retry = false
            )
        } else if (submission != GestureSubmission.ACCEPTED) {
            sayHiNonSearchGestureInFlight = false
            val activityAfterRejection = host.activityClass()
            if (!isReceivedGreetingsListStructureVisible() &&
                (activityAfterRejection.isNotBlank() || host.inspectCurrentChatDetailFingerprint() != null)
            ) {
                sayHiReadOnlyStage = SayHiReadOnlyStage.WAITING_DETAIL
                sayHiReadOnlyStageStartedAtMs = System.currentTimeMillis()
                host.onLog("收到招呼详情点击未提交但页面已变化：不执行 OCR，申请安全 BACK")
                returnFromUnverifiedSayHiDetailNavigation(
                    activityAfterRejection, "GESTURE_SUBMISSION_REJECTED:$submission"
                )
            } else {
                deferSayHiRow(selected.rowKey, "ITEM_NOT_READY")
                clearSayHiSelectedGreeting()
                host.onLog("收到招呼详情导航未提交：统一手势协调器拒绝；submission=$submission")
            }
        } else {
            host.onLog("收到招呼会话导航：头像身份步骤已完成；已提交第二阶段用户行安全区域点击；头像区域保留为候选，仅排除 VIP/SVIP、财富等级及独立行内功能控件；若命中头像并进入资料页则复用安全 BACK；进入聊天后由统一授权执行回复")
        }
        return true
    }

    /** Returns a stable failure code instead of hiding the failed proof behind one Boolean. */
    internal fun revalidateSayHiRowTarget(
        tree: AccessibilityTreeSnapshot,
        row: MomoSayHiListRow,
        target: MomoIdentityTapTarget,
        selected: SayHiSelectedGreeting
    ): String? {
        if (tree.truncated) return "SNAPSHOT_TRUNCATED"
        if (tree.window.packageName != host.targetPackage) return "PACKAGE_MISMATCH"
        if (!sameMomoWindowGeneration(tree.window, selected.sourceWindow)) {
            return "WINDOW_GENERATION_CHANGED"
        }
        if (selected.sourceStructureFingerprint != MomoReceivedGreetingsIdentityFingerprintPolicy.treeStructureFingerprint(tree)) {
            return "SOURCE_STRUCTURE_FINGERPRINT_CHANGED"
        }
        if (!host.accessibilityGateway.isWindowCurrent(tree.window)) return "WINDOW_NOT_CURRENT"
        val fullPageFingerprint = MomoReceivedGreetingsSurfaceFingerprint.hasReceivedGreetingsListFingerprint(tree)
        // LISTVIEW_SUBTREE snapshots intentionally omit layout_content. They may be used here
        // only while the list controller remains confirmed and the retained exact list target,
        // selected row and current snapshot still belong to the same Android window generation.
        val retainedListWindow = sayHiConfirmedListTarget?.window
        val confirmedSubtreeFingerprint = !fullPageFingerprint &&
            sayHiNavigationFlowController.isReceivedListConfirmed() &&
            retainedListWindow != null &&
            sameMomoWindowGeneration(tree.window, retainedListWindow) &&
            MomoReceivedGreetingsSurfaceFingerprint.hasReceivedGreetingsListSubtreeFingerprint(tree)
        if (!fullPageFingerprint && !confirmedSubtreeFingerprint) {
            return "RECEIVED_GREETINGS_LIST_FINGERPRINT_MISSING"
        }
        if (MomoReceivedGreetingsIdentityFingerprintPolicy.rowKey(row) != selected.rowKey) return "ROW_IDENTITY_CHANGED"
        if (target.targetBounds != target.preferredBounds) return "TARGET_BOUNDS_DIVERGED"

        val rowPath = NodePath(row.rowPath)
        val namePath = row.namePath ?: return "NAME_NODE_PATH_MISSING"
        val index = NodeTreeIndex(tree)
        val rowNode = index.nodeAt(rowPath) ?: return "ROW_NODE_PATH_NOT_FOUND"
        val targetNode = index.nodeAt(target.path) ?: return "TARGET_NODE_PATH_NOT_FOUND"
        if (!targetNode.visible) return "TARGET_NODE_NOT_VISIBLE"
        if (!targetNode.enabled) return "TARGET_NODE_DISABLED"
        if (!targetNode.clickable) return "TARGET_NODE_NOT_CLICKABLE"
        if (targetNode.bounds.isEmpty) return "TARGET_NODE_BOUNDS_EMPTY"
        if (!containsBounds(targetNode.bounds, target.targetBounds)) {
            return "TARGET_NODE_DOES_NOT_CONTAIN_SAFE_BOUNDS"
        }
        if (!MomoReceivedGreetingsAvatarTargetPolicy.isWithin(rowPath, target.path)) {
            return "TARGET_NODE_NOT_ROW_ANCESTOR"
        }
        if (!MomoReceivedGreetingsAvatarTargetPolicy.isWithin(namePath, rowPath)) {
            return "NAME_NODE_NOT_WITHIN_ROW"
        }
        if (!containsBounds(rowNode.bounds, target.targetBounds)) {
            return "ROW_NODE_DOES_NOT_CONTAIN_SAFE_BOUNDS"
        }
        val independentlyResolved = MomoReceivedGreetingsAvatarTargetPolicy.resolveRowTarget(index, rowPath, namePath)
            ?: return "SAFE_ROW_BOUNDS_RECOMPUTE_FAILED"
        if (target.path != independentlyResolved.path) return "CLICK_ANCESTOR_PATH_CHANGED"
        if (target.targetBounds != independentlyResolved.targetBounds) return "SAFE_ROW_BOUNDS_CHANGED"
        if (target.preferredBounds != independentlyResolved.preferredBounds) {
            return "PREFERRED_ROW_BOUNDS_CHANGED"
        }
        if (target.excludedBounds != independentlyResolved.excludedBounds) {
            return "EXCLUDED_COMPONENT_BOUNDS_CHANGED"
        }
        if (target.targetBounds.width < 24 || target.targetBounds.height < 20) {
            return "SAFE_ROW_BOUNDS_TOO_SMALL"
        }
        return null
    }

    internal fun containsBounds(outer: ScreenRect, inner: ScreenRect): Boolean =
        MomoReceivedGreetingsAvatarTargetPolicy.contains(outer, inner)

    internal fun clearSayHiRowTapEvidence() {
        retireGreetingDetailIdentityRecheck()
        sayHiUnverifiedDetailReturnPending = false
        pendingSayHiRowTapVisitCurrent = null
        pendingSayHiRowTapTarget = null
        pendingSayHiRowTapSubmittedAtUptimeMs = 0L
        pendingSayHiRowTapGestureCommandId = null
        pendingSayHiRowTapWindowId = -1
        sayHiRowTapFeedbackState = SayHiRowTapFeedbackState.NOT_DISPATCHED
        sayHiRowTapHitReason = ""
        sayHiUnverifiedBackAttempted = false
        sayHiUnverifiedBackAttemptActivity = ""
    }

    internal fun resetSayHiRowTapTransaction() {
        retireGreetingDetailIdentityRecheck()
        pendingSayHiRowTapVisitCurrent = null
        pendingSayHiRowTapTarget = null
        pendingSayHiRowTapSubmittedAtUptimeMs = 0L
        pendingSayHiRowTapGestureCommandId = null
        pendingSayHiRowTapWindowId = -1
        sayHiRowTapFeedbackState = SayHiRowTapFeedbackState.NOT_DISPATCHED
        sayHiRowTapHitReason = ""
    }


    /**
     * Never rearm an exhausted row from a timestamp or a mere changed list position.
     * A current complete list, unique row, safe recomputed target, active window and
     * two strictly fresh snapshots are all required; this method NEVER clicks.
     */
    internal fun inspectExhaustedSayHiSafeTargetEvidence(
        tree: AccessibilityTreeSnapshot,
        inspection: MomoSayHiPageInspection,
        candidates: List<MomoSayHiListRow>,
        confirmedRows: Set<String>
    ): Boolean {
        if (!sayHiTraversalState.hasExhaustedSafeTargetRows ||
            inspection.kind != MomoSayHiPageKind.RECEIVED_GREETINGS_LIST ||
            !sayHiNavigationFlowController.isReceivedListConfirmed() ||
            !host.accessibilityGateway.isWindowCurrent(tree.window) ||
            sayHiGestureInFlight || sayHiReadOnlyStage != SayHiReadOnlyStage.IDLE
        ) return false
        val index = NodeTreeIndex(tree)
        val now = System.currentTimeMillis()
        var verificationScheduled = false
        for (row in candidates) {
            val key = MomoReceivedGreetingsIdentityFingerprintPolicy.rowKey(row)
            if (key in confirmedRows || !sayHiTraversalState.isDeferredRow(key) ||
                sayHiTraversalState.shouldRetryDeferredRow(key) ||
                candidates.count { MomoReceivedGreetingsIdentityFingerprintPolicy.rowKey(it) == key } != 1
            ) continue
            val namePath = row.namePath ?: continue
            val target = MomoReceivedGreetingsAvatarTargetPolicy.resolveRowTarget(
                index, NodePath(row.rowPath), namePath
            ) ?: continue
            if (sayHiTapReadiness(tree, target) != MomoSayHiTapReadiness.READY) continue
            val selected = SayHiSelectedGreeting(
                rowKey = key,
                displayName = row.displayName.value.orEmpty(),
                greetingText = row.greetingText.value,
                timestampText = row.timestampText.value,
                sourceWindow = tree.window,
                sourceStructureFingerprint =
                    MomoReceivedGreetingsIdentityFingerprintPolicy.treeStructureFingerprint(tree)
            )
            if (revalidateSayHiRowTarget(tree, row, target, selected) != null) continue
            val evidenceHash = MomoReceivedGreetingsIdentityFingerprintPolicy.sayHiSafeTargetEvidenceHash(tree, row, target)
            val result = sayHiTraversalState.observeExhaustedSafeTargetEvidence(
                rowKey = key,
                evidenceHash = evidenceHash,
                windowKey = sayHiWindowStabilityKey(tree.window),
                capturedAtEpochMs = tree.capturedAtEpochMs,
                nowEpochMs = now
            )
            when (result) {
                MomoSayHiTraversalState.SafeEvidenceRecovery.BASELINE_RECORDED ->
                    host.onLog("GREETING_DEFERRED_RECOVERY_BASELINE：历史断点缺少失败场景证据；只记录安全基线，不恢复点击额度")
                MomoSayHiTraversalState.SafeEvidenceRecovery.WAIT_SECOND_SNAPSHOT -> {
                    host.onLog("GREETING_DEFERRED_RECOVERY_VERIFYING：新的安全区域证据待第二份新鲜快照确认；未派发手势")
                    verificationScheduled = true
                }
                MomoSayHiTraversalState.SafeEvidenceRecovery.REARMED -> {
                    sayHiDeferredSafeEvidenceOnlyWait = false
                    host.onLog("GREETING_DEFERRED_RECOVERY_REARMED：行身份、窗口及变更后的安全区域已双快照确认；恢复有限点击预算，不计入成功")
                    verificationScheduled = true
                }
                MomoSayHiTraversalState.SafeEvidenceRecovery.NOT_READY -> Unit
            }
        }
        if (verificationScheduled) {
            scheduleSayHiListSnapshotInspection(
                delayMs = 1_500L,
                reason = "DEFERRED_SAFE_TARGET_READ_ONLY_PROOF",
                retry = false
            )
        }
        return verificationScheduled
    }

    internal fun deferSayHiRow(
        rowKey: String,
        reason: String,
        failureEvidenceHash: String? = null,
        kind: MomoSayHiTraversalState.DeferralKind = MomoSayHiTraversalState.DeferralKind.TEMPORARY
    ) {
        val result = sayHiTraversalState.deferRow(
            rowKey, reason, System.currentTimeMillis(), failureEvidenceHash, kind
        )
        host.onLog(
            "收到招呼单用户隔离[DEFERRED]：rowKeyHash=$rowKey；reason=$reason；" +
                "cooldown=${result.delayMs}ms；backoffStage=${result.backoffStage}；" +
                "safeTargetFailures=${result.safeTargetFailures}/${MomoSayHiSafeTargetValidationRetryPolicy.MAX_FAILURES}；" +
                "safeTargetRetryExhausted=${result.safeTargetRetryExhausted}；未计入成功"
        )
    }

    internal fun hasRetryableSayHiDeferredRows(): Boolean =
        sayHiTraversalState.hasRetryableDeferredRows()

    internal fun clearSayHiRowDeferral(rowKey: String) {
        sayHiTraversalState.clearDeferral(rowKey)
    }

    internal fun persistSayHiTraversalCheckpoint() {
        sayHiTraversalState.persist()
    }

    internal fun handleSayHiRowTapClickEvidence(event: AccessibilityEventEnvelope) {
        if (event.type != com.freedom.core.accessibility.events.AccessibilityEventType.VIEW_CLICKED ||
            event.packageName != host.targetPackage ||
            sayHiReadOnlyStage !in setOf(SayHiReadOnlyStage.ROW_TAP_PENDING, SayHiReadOnlyStage.WAITING_DETAIL)
        ) return
        val target = pendingSayHiRowTapTarget ?: return
        // No event can verify this tap until the coordinator reports its actual platform dispatch.
        if (pendingSayHiRowTapSubmittedAtUptimeMs <= 0L ||
            event.eventTimeMillis < pendingSayHiRowTapSubmittedAtUptimeMs
        ) return
        // Child avatar/profile clicks cannot become feedback for the earlier row action.
        // A genuinely late parent event keeps its original pre-child event timestamp.
        val childStarted = sayHiDetailIdentityChildStartedAtUptimeMs
        if (childStarted > 0L && event.eventTimeMillis >= childStarted) return
        if (pendingSayHiRowTapVisitCurrent?.invoke() != true ||
            !MomoSayHiRowClickHitPolicy.matchesDispatchWindow(pendingSayHiRowTapWindowId, event.windowId)
        ) return
        val source = event.source
        val hit = MomoSayHiRowClickHitPolicy.evaluate(
            safeTapBounds = target.preferredBounds,
            sourceViewId = source?.viewId,
            sourceContentDescription = source?.contentDescription,
            sourceBounds = source?.bounds,
            sourceClickable = source?.clickable == true
        )
        val sourceId = source?.viewId.orEmpty().substringAfterLast('/').lowercase()
        if (hit is MomoSayHiRowClickHitResult.Inconclusive) {
            host.onLog("收到招呼点击事件核验[INCONCLUSIVE]：reason=${hit.reason}；保留原点击证据状态，等待新鲜证据；不授权 OCR")
            return
        }
        val reason = (hit as? MomoSayHiRowClickHitResult.Rejected)?.let {
            "${it.reason}:${it.sourceViewId}"
        }
        if (reason != null) {
            sayHiRowTapFeedbackState = SayHiRowTapFeedbackState.REJECTED
            sayHiRowTapHitReason = reason
            host.onLog("收到招呼点击事件核验[REJECTED]：TYPE_VIEW_CLICKED 明确与用户行安全区域不符；sourceId=$sourceId；reason=$reason；禁止将其解释为聊天详情导航")
        } else {
            if (!MomoSayHiRowClickHitPolicy.mayAccept(
                    sayHiRowTapFeedbackState == SayHiRowTapFeedbackState.REJECTED, hit.evidence
                )) return
            sayHiRowTapFeedbackState = SayHiRowTapFeedbackState.VERIFIED
            sayHiRowTapHitReason = ""
            val acceptedHit = hit as? MomoSayHiRowClickHitResult.Accepted
            if (acceptedHit?.avatarHit == true) {
                host.onLog("收到招呼点击事件核验[AVATAR_HIT]：整行候选区域实际命中头像；等待页面识别，若进入资料页则安全返回，不读取聊天 OCR；sourceId=$sourceId")
            } else {
                host.onLog("收到招呼点击事件核验[ACCEPTED]：TYPE_VIEW_CLICKED 来源是覆盖整块行点击候选区域的可点击行容器；sourceId=$sourceId")
            }
        }
    }

    internal fun sayHiTapReadiness(
        tree: AccessibilityTreeSnapshot,
        target: MomoIdentityTapTarget
    ): MomoSayHiTapReadiness {
        val metrics = host.accessibilityGateway.displayMetrics()
        val fresh = System.currentTimeMillis() - tree.capturedAtEpochMs <= MomoReceivedGreetingsWorkflowSettings.SAYHI_ROW_PRE_TAP_MAX_SNAPSHOT_AGE_MS
        return MomoSayHiTapReadinessPolicy.evaluate(
            snapshotFresh = fresh,
            packageMatches = tree.window.packageName == host.targetPackage,
            windowCurrent = host.accessibilityGateway.isWindowCurrent(tree.window),
            targetBounds = target.targetBounds,
            preferredBounds = target.preferredBounds,
            displayBounds = ScreenRect(0, 0, metrics.widthPixels, metrics.heightPixels)
        )
    }

    internal fun inspectPendingSayHiAvatarProfile(currentActivity: String): Boolean {
        if (sayHiReadOnlyStage == SayHiReadOnlyStage.AVATAR_TAP_PENDING ||
            (sayHiGestureInFlight && greetingProfile.personalVisit?.pending == null)) return true
        val selected = sayHiSelectedGreeting ?: run {
            sayHiReadOnlyStage = SayHiReadOnlyStage.IDLE
            return true
        }
        val ageMs = System.currentTimeMillis() - sayHiReadOnlyStageStartedAtMs
        val observedDialog = host.latestDialogWindowObservation()
        if (observedDialog != null) {
            val dialogStillPresent = host.rootAccess.isTargetWindowPresent(observedDialog.windowId)
            if (dialogStillPresent == true) {
                host.onLog(
                    "收到招呼身份采集：检测到仍存在的 dialog.h 窗口；" +
                        "先执行独立弹层安全检查和返回，不在对话框上读取 ID 或滑动"
                )
                return requestSayHiProfileBack()
            }
            if (dialogStillPresent == false) {
                host.onLog("收到招呼身份采集：dialog.h 事件对应窗口已不在当前窗口集合；忽略过期观察并继续检查资料页")
            } else {
                host.onLog("收到招呼身份采集：无法确认 dialog.h 窗口当前是否存在；暂停节点采集和滑动，等待下一次窗口快照")
                return true
            }
        }

        if (greetingProfile.profileReadCompleted) {
            // A denied BACK is a return failure, not a reason to resolve or archive ID again.
            return returnFromSayHiIdentityProfile(true)
        }
        if (greetingProfile.isProfileScrollSettling(System.currentTimeMillis(), SAYHI_PROFILE_SCROLL_SETTLE_MS)) return true

        val callbackGeneration = sayHiRunGenerationGuard.capture()
        fun visitCurrent(): Boolean = sayHiRunGenerationGuard.isCurrent(callbackGeneration) &&
            sayHiSelectedGreeting?.rowKey == selected.rowKey
        val step = host.advanceIdentityProfileCapture(
            capture = greetingProfile,
            taskId = "AI_REPLY_RECEIVED_GREETINGS",
            ageMs = ageMs,
            scan = TreeInspectionRequest(maxNodes = 1_200, textCapture = NodeTextCapture.EPHEMERAL,
                maxDepth = 48, maxDurationMs = 800L),
            finishUnavailableScan = true,
            commandPrefix = "momo-sayhi-profile-id-scroll",
            description = "收到招呼用户资料页身份字段只读上滑",
            isReadCurrent = { visitCurrent() && sayHiReadOnlyStage == SayHiReadOnlyStage.WAITING_PROFILE },
            isScrollCurrent = { visitCurrent() && sayHiReadOnlyStage == SayHiReadOnlyStage.PROFILE_SCROLL_PENDING },
            onProfileObserved = { tree ->
                // Optional filter evidence belongs only to this greeting row; preserve the
                // first-screen fields across the one ID swipe without granting page identity.
                if (!sayHiTraversalState.isDeferredRow(selected.rowKey) &&
                    readSayHiFilterSettings()?.hasEnabledConditions == true
                ) {
                    val observed = MomoConversationFilterEvidenceParser.fromProfile(tree)
                    if (sayHiSelectedGreeting === selected) {
                        sayHiSelectedGreeting = selected.copy(
                            profileFilterEvidence = selected.profileFilterEvidence?.supplementedBy(observed) ?: observed
                        )
                    }
                }
            },
            onScrollReserved = {
                sayHiReadOnlyStage = SayHiReadOnlyStage.PROFILE_SCROLL_PENDING
                sayHiReadOnlyStageStartedAtMs = System.currentTimeMillis()
                sayHiNonSearchGestureInFlight = true
            },
            onScrollSettled = {
                sayHiReadOnlyStageStartedAtMs = System.currentTimeMillis()
                sayHiNonSearchGestureInFlight = false
                sayHiReadOnlyStage = SayHiReadOnlyStage.WAITING_PROFILE
            }
        )
        if (!visitCurrent()) return true
        val readout = when (step) {
            IdentityProfileReadStep.Waiting -> return true
            is IdentityProfileReadStep.SourcePage -> {
                if (step.source == ProfileSourceEvidence.LIST && ageMs >= SAYHI_PROFILE_PAGE_TIMEOUT_MS)
                    return returnFromSayHiIdentityProfile(false)
                return true
            }
            is IdentityProfileReadStep.Finished -> step.readout
        }
        if (readout.status == MomoPlatformIdentityStatus.CONFIRMED && !readout.value.isNullOrBlank()) {
            val resolved = host.resolveCapturedProfileIdentity(
                snapshotId = "sayhi-${System.currentTimeMillis()}-${selected.rowKey.take(12)}",
                displayName = selected.displayName,
                platformUserId = readout.value,
                anchorKey = selected.rowKey,
                taskId = "AI_REPLY_RECEIVED_GREETINGS",
                onLog = host.onLog
            )
            val verification = MomoReceivedGreetingsIdentityFingerprintPolicy.classifyRecoveredContact(
                selected.expectedRecoveryContactId, resolved?.contactId,
                classifyMomoProfileIdentity(readout, resolved)
            )
            sayHiSelectedContactIdentity = resolved.takeIf { verification == MomoIdentityVerificationResult.IDENTITY_VERIFIED }
            sayHiSelectedIdentityStatus = when (verification) {
                MomoIdentityVerificationResult.IDENTITY_VERIFIED -> MomoPlatformIdentityStatus.CONFIRMED
                MomoIdentityVerificationResult.IDENTITY_CONFLICT -> MomoPlatformIdentityStatus.AMBIGUOUS
                else -> MomoPlatformIdentityStatus.MISSING
            }
            host.onLog("IDENTITY_VERIFICATION result=${verification.name};task=AI_REPLY_RECEIVED_GREETINGS;anchorHash=${selected.rowKey.take(12)};nextAction=VERIFY_ORIGINAL_RETURN")
            val identityArchived = sampleRecorder.persistIdentityResult(
                selected.rowKey, selected.displayName, sayHiSelectedIdentityStatus,
                readout.candidateCount, readout.source, sayHiSelectedContactIdentity
            )
            host.onLog(
                "收到招呼头像身份采集：已从资料页无障碍节点取得唯一 ID 证据；" +
                    "本地身份样本归档=${if (identityArchived) "成功" else "未成功"}；" +
                    "来源=${readout.source}；原始 ID 不写入运行日志"
            )
            return returnFromSayHiIdentityProfile(true)
        }

        val verification = classifyMomoProfileIdentity(readout, null)
        sayHiSelectedContactIdentity = null
        sayHiSelectedIdentityStatus = if (verification == MomoIdentityVerificationResult.IDENTITY_CONFLICT)
            MomoPlatformIdentityStatus.AMBIGUOUS else MomoPlatformIdentityStatus.MISSING
        host.onLog("IDENTITY_VERIFICATION result=${verification.name};task=AI_REPLY_RECEIVED_GREETINGS;anchorHash=${selected.rowKey.take(12)};nextAction=VERIFY_ORIGINAL_RETURN")
        sampleRecorder.persistIdentityResult(
            selected.rowKey, selected.displayName, sayHiSelectedIdentityStatus,
            readout.candidateCount,
            if (greetingProfile.profileScrollOutcomeUnknown) "PROFILE_SCROLL_OUTCOME_UNKNOWN_FRESH_SCAN" else readout.source,
            null
        )
        return returnFromSayHiIdentityProfile(true)
    }

    internal fun returnFromSayHiIdentityProfile(pageChanged: Boolean): Boolean {
        val selected = sayHiSelectedGreeting ?: return false
        if (!pageChanged) {
            // The caller independently observed the source list after the avatar
            // deadline. This is a retryable profile-entry miss, not a safe-target
            // validation failure or a completed identity.
            val reason = MomoAvatarClickFailureReason.PROFILE_PAGE_NOT_CONFIRMED.name
            greetingProfile.transitionAvatarClickState(MomoAvatarClickTransactionState.AVATAR_RETRY_WAITING, reason, host.onLog)
            deferSayHiRow(selected.rowKey, reason)
            host.onLog("IDENTITY_RETRYABLE task=AI_REPLY_RECEIVED_GREETINGS;reason=$reason;" +
                "anchorHash=${selected.rowKey.take(12)};nextAction=REACQUIRE_AVATAR;processed=false")
            clearSayHiSelectedGreeting()
            return inspectSayHiPageAndAutonomousBrowse(
                allowAutonomousScroll = true, minimumIntervalMs = 0L, forceFresh = true
            )
        }
        greetingProfile.profileReadCompleted = true
        // Keep the identity owner in its existing profile stage until the shared
        // personal visit actually submits a return. Never resolve/archive ID again.
        if (greetingProfile.personalVisit != null) return requestSayHiProfileBack()
        // The returned-page observer owns completion even when the first BACK was denied.
        // Never re-run ID resolution or archive it because the return is pending.
        if (sayHiReadOnlyStage != SayHiReadOnlyStage.PROFILE_BACK_PENDING) {
            sayHiReadOnlyStage = SayHiReadOnlyStage.PROFILE_BACK_PENDING
            sayHiReadOnlyStageStartedAtMs = System.currentTimeMillis()
        }
        val accepted = requestSayHiProfileBack()
        if (!accepted) {
            host.onLog("收到招呼身份页面[PROFILE_RETURN_PENDING]：BACK 未获准；保留身份结果与原行，等待新鲜安全返回检查")
        }
        return true
    }

    /**
     * A ChatActivity BACK is permitted only after re-resolving the exact active Momo window and
     * completing the bounded overlay scan for both the activity and any currently observed
     * dialog.h window. The caller must still verify the destination page after dispatch.
     */
    internal fun submitGreetingChatReturn(
        reason: String, expectedWindow: WindowRef,
        ownerCurrent: () -> Boolean = { true },
        sourceCurrent: () -> Boolean = { true },
        onResult: (WindowRef?, GlobalActionEvidence) -> Unit
    ): Boolean {
        if (sayHiGestureInFlight || sayHiReturnCommandId != null || !ownerCurrent()) return false
        val selected = sayHiSelectedGreeting ?: return false
        val stage = sayHiReadOnlyStage
        val generation = sayHiRunGenerationGuard.capture()
        val id = "greeting-return-${java.util.UUID.randomUUID()}"
        sayHiReturnCommandId = id
        sayHiNonSearchGestureInFlight = true
        fun current(): Boolean = sayHiReturnCommandId == id &&
            sayHiRunGenerationGuard.isCurrent(generation)
        var terminalAwaitingDestination: Boolean? = null
        host.submitChatActivityReturn(reason, expectedWindow, id, ::current, {
            ownerCurrent() && sourceCurrent() && sayHiSelectedGreeting === selected &&
                sayHiReadOnlyStage == stage
        }) { window, receipt ->
            if (!current()) return@submitChatActivityReturn
            sayHiReturnCommandId = null
            sayHiNonSearchGestureInFlight = false
            terminalAwaitingDestination = NavigationTransactionPolicy.requiresDestinationVerification(receipt)
            if (sayHiSelectedGreeting === selected && sayHiReadOnlyStage == stage && ownerCurrent()) {
                onResult(window, receipt)
            }
        }
        return terminalAwaitingDestination != false
    }

    /** Structural identity confirmation; Activity names and stale list-view events are not enough. */
    internal fun isReceivedGreetingsListConfirmed(): Boolean = isReceivedGreetingsListStructureVisible()

    /** Current list identity includes the actual Android window and page generation. */
    internal fun receivedGreetingsListWindowIdentity(): String? =
        host.rootAccess.withActiveTargetRoot { root, window ->
            if (window.packageName != host.targetPackage || window.windowId < 0 ||
                !host.accessibilityGateway.isWindowCurrent(window) ||
                !MomoReceivedGreetingsSurfaceFingerprint.hasReceivedGreetingsListFingerprint(root, host.targetPackage)
            ) return@withActiveTargetRoot null
            if (!host.accessibilityGateway.isWindowCurrent(window)) return@withActiveTargetRoot null
            MomoWindowPageFingerprint.windowIdentity(
                window = window,
                targetPackage = host.targetPackage,
                pageKind = "RECEIVED_GREETINGS_LIST"
            )
        }

    internal fun isReceivedGreetingsListStructureVisible(): Boolean =
        MomoReceivedGreetingsSurfaceFingerprint.isCurrentList(host.rootAccess, host.accessibilityGateway, host.targetPackage)

    override fun receivedGreetingsRecoveryFingerprint(): String? =
        receivedGreetingsListWindowIdentity()

    override fun reloadReceivedGreetingsCheckpointAfterServiceReconnect(): Boolean {
        val restored = sayHiTraversalState.restore() ?: return false
        val pageVerified = isReceivedGreetingsListStructureVisible()
        host.onLog(
            "收到招呼服务重连：已重新读取断点；成功记录=${restored.processedRows}；" +
                "待恢复用户=${restored.deferredRows}；当前列表指纹=${if (pageVerified) "已确认" else "待重新确认"}"
        )
        return pageVerified
    }

    override fun persistReceivedGreetingsCheckpoint() {
        persistSayHiTraversalCheckpoint()
    }

    override fun hasRestorableReceivedGreetingsCheckpoint(): Boolean =
        sayHiTraversalState.hasRestorableCheckpoint

    internal fun resetSayHiDetailBackReturnTracking() {
        sayHiDetailBackRecoveryWindowStartedAtUptimeMs = 0L
        sayHiDetailBackRecoveryAttempted = false
        sayHiDetailBackSourceWindow = null
        sayHiDetailBackReturnConfirmation.reset()
        sayHiDetailBackRetryGate.reset()
    }

    internal fun beginSayHiDetailBackPending(sourceWindow: WindowRef) {
        sayHiReadOnlyStage = SayHiReadOnlyStage.DETAIL_BACK_PENDING
        sayHiReadOnlyStageStartedAtMs = System.currentTimeMillis()
        resetSayHiDetailBackReturnTracking()
        sayHiDetailBackSourceWindow = sourceWindow
        sayHiDetailBackRetryGate.onSubmitted(SystemClock.uptimeMillis())
    }



    internal fun requestSayHiProfileBack(): Boolean {
        val selected = sayHiSelectedGreeting ?: return false
        val stage = sayHiReadOnlyStage
        val generation = sayHiRunGenerationGuard.capture()
        if (greetingProfile.personalVisit != null && greetingProfile.profileReadCompleted) {
            return host.advanceAiPersonalVisit(greetingProfile, {
                sayHiSelectedGreeting === selected && sayHiReadOnlyStage == stage &&
                    sayHiRunGenerationGuard.isCurrent(generation)
            }) {
                sayHiReadOnlyStage = SayHiReadOnlyStage.PROFILE_BACK_PENDING
                sayHiReadOnlyStageStartedAtMs = System.currentTimeMillis()
            }
        }
        return host.submitVerifiedProfileBackNavigation(
            capture = greetingProfile,
            ownerCurrent = {
                sayHiSelectedGreeting === selected && sayHiReadOnlyStage == stage &&
                    sayHiRunGenerationGuard.isCurrent(generation)
            }
        ) { inspection ->
            sayHiReadOnlyStage = SayHiReadOnlyStage.PROFILE_BACK_PENDING
            sayHiReadOnlyStageStartedAtMs = System.currentTimeMillis()
            host.onLog(
                if (inspection.dialogHPresent) {
                    "收到招呼身份页面：当前 dialog.h 窗口已完成安全检查并提交 BACK；等待确认其从窗口集合消失，再对资料页执行独立安全返回"
                } else {
                    "收到招呼身份页面：资料页专用 BACK 已通过弹层安全检查并提交；等待收到招呼列表验证"
                }
            )
        }
    }

    /** Feed the original unified navigation event only to the existing identity owner. */
    internal fun selectedContactId(): String? =
        sayHiSelectedContactIdentity?.contactId?.takeIf(String::isNotBlank)

    internal fun clearSayHiSelectedGreeting() {
        sayHiReturnCommandId?.let { id ->
            sayHiReturnCommandId = null
            sayHiNonSearchGestureInFlight = false
            runCatching { host.gesturePolicy.cancelActive(id, "greeting_visit_retired") }
        }
        greetingProfile.personalVisit?.pending?.action?.id?.let { id ->
            // Retire the visit before cancellation so its late receipt cannot change the next row.
            greetingProfile.resetProfileCapture()
            runCatching { host.gesturePolicy.cancelActive(id, "greeting_personal_visit_retired") }
        }
        sayHiSelectedGreeting = null
        sayHiSelectedContactIdentity = null
        sayHiSelectedIdentityStatus = MomoPlatformIdentityStatus.MISSING
        greetingProfile.resetProfileCapture()
        sayHiProfileRowRecoveryAttempts = 0
        clearSayHiRowTapEvidence()
        sayHiReadOnlyStage = SayHiReadOnlyStage.IDLE
        sayHiReadOnlyStageStartedAtMs = 0L
        resetSayHiDetailBackReturnTracking()
    }

    internal fun greetingRowClickSourceEvidence(): ActionTargetEvidence = when (sayHiRowTapFeedbackState) {
        SayHiRowTapFeedbackState.VERIFIED -> ActionTargetEvidence.VERIFIED
        SayHiRowTapFeedbackState.REJECTED -> ActionTargetEvidence.CONFLICT
        else -> ActionTargetEvidence.MISSING
    }

    internal fun greetingRowVisitCurrent(): Boolean =
        sayHiReadOnlyStage == SayHiReadOnlyStage.WAITING_DETAIL &&
            pendingSayHiRowTapVisitCurrent?.invoke() == true &&
            pendingSayHiRowTapGestureCommandId != null && pendingSayHiRowTapTarget != null &&
            pendingSayHiRowTapWindowId >= 0

    internal fun greetingOriginalVerifiedContactId(): String? =
        sayHiSelectedContactIdentity?.takeIf {
            sayHiSelectedIdentityStatus == MomoPlatformIdentityStatus.CONFIRMED &&
                it.confidence == ContactIdentityConfidence.PLATFORM_ID_VERIFIED
        }?.contactId?.takeIf(String::isNotBlank)

    internal fun greetingDetailHeaderMatches(detail: Pair<WindowRef, MomoChatPageInspection>): Boolean =
        ChatSessionManagementPolicy.matchChatHeader(sayHiSelectedGreeting?.displayName,
            detail.second.chatTitleText) != null && host.accessibilityGateway.isWindowCurrent(detail.first)

    /** Visit proof is separate from the source event. Persistence consumes the already
     * confirmed business send; every new binding additionally needs fresh destination proof. */
    internal fun greetingDetailVisitEvidenceVerified(): Boolean {
        val contactId = greetingOriginalVerifiedContactId()
        val proof = sayHiDetailIdentityProof
        if (pendingGreetingDetailIdentityAnchor != null || sayHiDetailIdentityRecheckFailure != null) return false
        return MomoSayHiRowClickHitPolicy.mayAcceptVisitEvidence(
            source = greetingRowClickSourceEvidence(),
            visitCurrent = greetingRowVisitCurrent(),
            actuallyDispatched = pendingSayHiRowTapSubmittedAtUptimeMs > 0L,
            gestureCompleted = sayHiRowTapCompleted,
            originalIdentityVerified = contactId != null,
            identityRecheckRequired = proof != null,
            independentIdentityVerified = proof != null && proof.actionId == pendingSayHiRowTapGestureCommandId &&
                proof.contactId == contactId
        )
    }

    internal fun greetingDetailNavigationVerified(detail: Pair<WindowRef, MomoChatPageInspection>): Boolean {
        val proof = sayHiDetailIdentityProof
        return MomoSayHiRowClickHitPolicy.mayAdmitChatDestination(
            visitEvidenceVerified = greetingDetailVisitEvidenceVerified(),
            destinationHeaderVerified = greetingDetailHeaderMatches(detail),
            destinationWindowVerified = proof == null || sameMomoWindowGeneration(proof.window, detail.first)
        )
    }

    internal fun canStartGreetingDetailIdentityRecheck(detail: Pair<WindowRef, MomoChatPageInspection>): Boolean {
        if (!greetingRowVisitCurrent() || !sayHiRowTapCompleted || sayHiGestureInFlight ||
            greetingRowClickSourceEvidence() != ActionTargetEvidence.MISSING ||
            pendingSayHiRowTapSubmittedAtUptimeMs <= 0L ||
            SystemClock.uptimeMillis() - pendingSayHiRowTapSubmittedAtUptimeMs < MomoReceivedGreetingsWorkflowSettings.SAYHI_CLICK_EVENT_SETTLE_MS ||
            greetingOriginalVerifiedContactId() == null || !greetingDetailHeaderMatches(detail) ||
            pendingGreetingDetailIdentityAnchor != null || sayHiDetailIdentityProof != null ||
            sayHiDetailIdentityRecheckFailure != null || host.pendingInboxIdentityCapture() != null
        ) return false
        // A first stable observation at the deadline gets one attempt; failures do not
        // extend the old deadline. A dispatched profile child has its existing timeouts.
        val elapsed = System.currentTimeMillis() - sayHiReadOnlyStageStartedAtMs
        return sayHiReadOnlyStageStartedAtMs > 0L && elapsed >= 0L &&
            (!sayHiDetailIdentityRecheckAttempted || elapsed < MomoReceivedGreetingsWorkflowSettings.SAYHI_ROW_DETAIL_VERIFY_TIMEOUT_MS)
    }

    /** Use the existing chat-avatar/profile/BACK transaction under the greeting lease.
     * No task handoff, message reading, or parallel profile state machine. */
    internal fun startGreetingDetailIdentityRecheck(detail: Pair<WindowRef, MomoChatPageInspection>): Boolean {
        if (!canStartGreetingDetailIdentityRecheck(detail)) return true
        sayHiDetailIdentityRecheckAttempted = true
        val lease = host.captureOcrTaskLease() ?: return true
        if (lease.taskId != "AI_REPLY_RECEIVED_GREETINGS" || !host.isAiReplyUiOperationOwned() ||
            !host.isBoundAiReplyUiOperationOwned(lease)
        ) return true
        val selected = sayHiSelectedGreeting ?: return true
        val actionId = pendingSayHiRowTapGestureCommandId ?: return true
        val anchor = ObservedDetailIdentityAnchor(
            displayName = selected.displayName, sourceWindow = detail.first,
            runGeneration = lease.runGeneration, visitToken = "greeting-destination:$actionId",
            taskId = "AI_REPLY_RECEIVED_GREETINGS"
        )
        if (sayHiDetailIdentityChildStartedAtUptimeMs == 0L) {
            sayHiDetailIdentityChildStartedAtUptimeMs = SystemClock.uptimeMillis()
        }
        pendingGreetingDetailIdentityAnchor = anchor
        val request = host.requestContactIdentityCapture(anchor)
        if (!host.hasObservedIdentityCapture(anchor.opaqueKey())) {
            if (pendingGreetingDetailIdentityAnchor === anchor) pendingGreetingDetailIdentityAnchor = null
            recordGreetingDetailIdentityRecheck(detail.first, "RETRYABLE", "PROFILE_CAPTURE_${request.name}")
        } else {
            recordGreetingDetailIdentityRecheck(detail.first, "IN_PROGRESS", "RECAPTURE_DESTINATION_PLATFORM_ID")
        }
        return true
    }

    /** Consume the shared capture's exact visit return receipt and identity result. */
    internal fun finishGreetingDetailIdentityRecheck() {
        val anchor = pendingGreetingDetailIdentityAnchor ?: return
        val key = anchor.opaqueKey()
        if (host.hasObservedIdentityCapture(key)) return
        val returned = host.hasObservedIdentityReturn(key)
        val outcome = if (returned) host.observeContactIdentityCapture(
            anchor, { ContactIdentityCaptureRequestResult.RETRY_LATER }, host.onLog
        ) else null
        val returnConsumed = returned && host.consumeObservedIdentityReturn(key)
        host.cancelObservedIdentityCapture(key)
        if (pendingGreetingDetailIdentityAnchor !== anchor) return
        pendingGreetingDetailIdentityAnchor = null
        if (!greetingRowVisitCurrent()) return
        val detail = host.inspectCurrentChatDetailFingerprint()
        val originalId = greetingOriginalVerifiedContactId()
        val observedId = outcome?.verifiedIdentity?.takeIf {
            it.confidence == ContactIdentityConfidence.PLATFORM_ID_VERIFIED
        }?.contactId?.takeIf(String::isNotBlank)
        val originalChatReturned = returnConsumed && detail != null &&
            detail.first.windowId == anchor.sourceWindow.windowId && greetingDetailHeaderMatches(detail)
        val verification = when {
            greetingRowClickSourceEvidence() == ActionTargetEvidence.CONFLICT ||
                outcome?.failureReason == MomoIdentityVerificationResult.IDENTITY_CONFLICT.name ->
                MomoIdentityVerificationResult.IDENTITY_CONFLICT
            originalId != null && observedId != null && originalId != observedId ->
                MomoIdentityVerificationResult.IDENTITY_CONFLICT
            originalChatReturned && originalId != null && originalId == observedId ->
                MomoIdentityVerificationResult.IDENTITY_VERIFIED
            else -> MomoIdentityVerificationResult.IDENTITY_RETRYABLE
        }
        if (verification == MomoIdentityVerificationResult.IDENTITY_VERIFIED) {
            val actionId = pendingSayHiRowTapGestureCommandId ?: return
            val verifiedDetail = requireNotNull(detail)
            sayHiDetailIdentityProof = GreetingDetailIdentityProof(
                actionId, requireNotNull(originalId), verifiedDetail.first
            )
            recordGreetingDetailIdentityRecheck(verifiedDetail.first, verification.name, "DESTINATION_PLATFORM_ID_AND_RETURN_VERIFIED")
        } else {
            sayHiDetailIdentityRecheckFailure = verification
            recordGreetingDetailIdentityRecheck(detail?.first, verification.name, "DESTINATION_ID_OR_RETURN_UNVERIFIED")
        }
    }

    internal fun greetingIdentityChildCurrent(anchor: InboxIdentityAnchor): Boolean =
        anchor.taskId != "AI_REPLY_RECEIVED_GREETINGS" ||
            (pendingGreetingDetailIdentityAnchor === anchor && greetingRowVisitCurrent())

    internal fun retireGreetingDetailIdentityRecheck() {
        pendingGreetingDetailIdentityAnchor?.let {
            host.cancelObservedIdentityCapture(it.opaqueKey())
        }
        pendingGreetingDetailIdentityAnchor = null
        sayHiDetailIdentityProof = null
        sayHiDetailIdentityRecheckFailure = null
        sayHiDetailIdentityRecheckAttempted = false
        sayHiDetailIdentityChildStartedAtUptimeMs = 0L
        sayHiRowTapCompleted = false
        sayHiUnverifiedDetailReturnReason = "CLICK_FEEDBACK_UNVERIFIED_AFTER_DETAIL"
    }

    internal fun recordGreetingDetailIdentityRecheck(window: WindowRef?, result: String, reason: String) {
        val anchorHash = sayHiSelectedGreeting?.rowKey?.take(12).orEmpty()
        host.onLog("GREETING_DETAIL_IDENTITY_RECHECK result=$result;reason=$reason;anchorHash=$anchorHash;" +
            "sourceFeedback=${greetingRowClickSourceEvidence().name};businessCompletion=false")
        runCatching {
            host.diagnostics.recordInput(RunDiagnosticInput(
                eventType = "GREETING_DETAIL_IDENTITY_RECHECK", category = RunLogCategory.TASK,
                level = if (result == MomoIdentityVerificationResult.IDENTITY_VERIFIED.name || result == "IN_PROGRESS")
                    RunLogLevel.INFO else RunLogLevel.WARN,
                component = "MomoSocialAdapter", taskId = "AI_REPLY_RECEIVED_GREETINGS",
                actionId = pendingSayHiRowTapGestureCommandId,
                requestGeneration = host.captureOcrTaskLease()?.runGeneration,
                windowId = window?.windowId, pageGeneration = window?.generation,
                packageName = window?.packageName, activityClass = window?.activityClass,
                previousState = "WAITING_DETAIL", currentState = "WAITING_DETAIL",
                reason = reason, result = result,
                message = "anchorHash=$anchorHash;sourceFeedback=${greetingRowClickSourceEvidence().name};businessCompletion=false"
            ))
        }
    }

    internal fun unverifiedGreetingDetailIsolationNeeded(
        detail: Pair<WindowRef, MomoChatPageInspection>? = host.inspectCurrentChatDetailFingerprint()
    ): Boolean {
        if (detail == null || sayHiReadOnlyStage != SayHiReadOnlyStage.WAITING_DETAIL ||
            sayHiSelectedGreeting == null || pendingSayHiRowTapGestureCommandId == null ||
            pendingSayHiRowTapTarget == null || pendingSayHiRowTapWindowId < 0 ||
            pendingGreetingDetailIdentityAnchor != null || greetingDetailNavigationVerified(detail)
        ) return false
        if (greetingRowClickSourceEvidence() == ActionTargetEvidence.CONFLICT ||
            sayHiDetailIdentityRecheckFailure != null || !greetingDetailHeaderMatches(detail)
        ) return true
        if (canStartGreetingDetailIdentityRecheck(detail)) return false
        val elapsed = (System.currentTimeMillis() - sayHiReadOnlyStageStartedAtMs).coerceAtLeast(0L)
        return NavigationTransactionPolicy.shouldIsolateUnverifiedDestination(
            ActionTargetEvidence.MISSING, destinationConfirmed = true,
            observationDeadlineReached = sayHiReadOnlyStageStartedAtMs > 0L &&
                elapsed >= MomoReceivedGreetingsWorkflowSettings.SAYHI_ROW_DETAIL_VERIFY_TIMEOUT_MS
        )
    }

    internal fun returnFromUnverifiedSayHiDetailNavigation(
        currentActivity: String,
        reason: String = "CHAT_ACTIVITY_NOT_CONFIRMED"
    ): Boolean {
        // A confirmed original list must never be backed out of. Conversely, a
        // confirmed chat structure permits the existing safe isolation BACK, not OCR.
        if (isReceivedGreetingsListStructureVisible()) return false
        val detail = host.inspectCurrentChatDetailFingerprint()
        if (detail != null) {
            if (!unverifiedGreetingDetailIsolationNeeded(detail) || sayHiGestureInFlight ||
                sayHiUnverifiedBackAttempted
            ) return true
            submitGreetingChatReturn(
                reason = "收到招呼来源证据未核验后的单用户隔离回退；reason=$reason",
                expectedWindow = detail.first,
                sourceCurrent = { unverifiedGreetingDetailIsolationNeeded() && !sayHiUnverifiedBackAttempted }
            ) { window, receipt ->
                if (window != null && NavigationTransactionPolicy.requiresDestinationVerification(receipt)) {
                    sayHiUnverifiedBackAttempted = true
                    sayHiUnverifiedDetailReturnPending = true
                    sayHiUnverifiedDetailReturnReason = reason
                    beginSayHiDetailBackPending(window)
                }
                host.onLog("收到招呼单用户隔离[BACK_EVIDENCE]：fact=${receipt.fact}；reason=${receipt.reason}；" +
                    "attemptConsumed=$sayHiUnverifiedBackAttempted；不执行 OCR、不计成功；等待新鲜证据")
            }
            return true
        }
        val selected = sayHiSelectedGreeting
        if (host.isProfileSurfacePresent()) {
            selected?.let { if (!sayHiTraversalState.isDeferredRow(it.rowKey)) deferSayHiRow(it.rowKey, "DETAIL_NAVIGATION_UNVERIFIED") }
            sayHiReadOnlyStage = SayHiReadOnlyStage.WAITING_PROFILE
            val accepted = requestSayHiProfileBack()
            host.onLog(
                if (accepted) {
                    "收到招呼误入资料页识别[PROFILE_OR_AVATAR_PAGE]：第二阶段行区域点击命中头像/资料入口；" +
                        "已复用资料页弹层安全检查并派发 VERIFIED_NAVIGATION_BACK；等待收到招呼列表确认；不读取资料页、不执行 OCR"
                } else {
                    "收到招呼误入资料页安全返回暂未通过：保留资料页和用户断点；等待新的窗口/弹层快照，不继续点击"
                }
            )
            return true
        }
        if (currentActivity.isBlank()) return false
        // An unknown intermediate Activity is not proof that BACK is safe. Keep the captured row
        // and wait for a structural page fingerprint instead of blindly navigating away.
        host.onLog(
            "收到招呼详情导航处于未知页面：reason=$reason；Activity=${currentActivity.ifBlank { "未知" }}；" +
                "未确认聊天详情指纹/资料页结构，因此不发送全局 BACK、不执行 OCR，保留事务等待新鲜页面复核"
        )
        return true
    }

    override fun receivedGreetingsCurrentDisplayName(): String? =
        sayHiSelectedGreeting?.displayName?.takeIf(String::isNotBlank)

    override fun receivedGreetingsCurrentContactIdentity(): ContactRowIdentity? {
        if (sayHiReadOnlyStage == SayHiReadOnlyStage.WAITING_DETAIL && !greetingDetailVisitEvidenceVerified()) return null
        return sayHiSelectedContactIdentity?.takeIf { it.confidence == ContactIdentityConfidence.PLATFORM_ID_VERIFIED }
    }

    override fun receivedGreetingsCurrentRowKeyHash(): String? = sayHiSelectedGreeting?.rowKey

    internal fun receivedGreetingsCurrentIdentityStatus(): String? = sayHiSelectedIdentityStatus.name

    override fun persistReceivedGreetingConfirmedSend(confirmationId: String): Boolean {
        if (confirmationId.isBlank() || !greetingDetailVisitEvidenceVerified()) return false
        val selected = sayHiSelectedGreeting ?: return false
        val verifiedId = selectedContactId()?.takeIf {
            sayHiSelectedIdentityStatus == MomoPlatformIdentityStatus.CONFIRMED &&
                sayHiSelectedContactIdentity?.confidence == ContactIdentityConfidence.PLATFORM_ID_VERIFIED
        } ?: return false
        val saved = runCatching {
            sayHiSendReturnJournal.recordConfirmedSend(
                selected.rowKey,
                MomoReceivedGreetingsIdentityFingerprintPolicy.contactIdHash(verifiedId),
                MomoReceivedGreetingsIdentityFingerprintPolicy.contactIdHash(confirmationId)
            )
        }.getOrDefault(false)
        if (saved) recordSayHiRunSendReceipt(MomoReceivedGreetingsIdentityFingerprintPolicy.contactIdHash(confirmationId))
        host.onLog(
            if (saved) "GREETING_SEND_FACT_PERSISTED：发送证明已与原始招呼行及平台身份哈希绑定"
            else "GREETING_SEND_FACT_REJECTED：发送确认未可靠落盘；禁止推进返回"
        )
        return saved
    }

    override fun completeReceivedGreetingDetailInspection(success: Boolean): Boolean = false
    override fun completeReceivedGreetingNoSendDetailInspection(): Boolean = false
    override fun deferReceivedGreetingAfterModelFailure(): Boolean = false
    override fun deferReceivedGreetingAfterUnreadableContent(): Boolean = false

    override fun completeReceivedGreetingDetailInspection(
        success: Boolean, ownerCurrent: () -> Boolean, sourceCurrent: () -> Boolean, onResult: (Boolean) -> Unit
    ): Boolean = completeReceivedGreetingDetailInspectionInternal(
        success, "DETAIL_SAMPLE_ARCHIVE_FAILED", ownerCurrent, sourceCurrent, onResult
    )

    override fun completeReceivedGreetingNoSendDetailInspection(
        ownerCurrent: () -> Boolean, sourceCurrent: () -> Boolean, onResult: (Boolean) -> Unit
    ): Boolean {
        if (!greetingDetailVisitEvidenceVerified() || sayHiSelectedGreeting == null) return false
        val confirmedDetail = host.inspectCurrentChatDetailFingerprint()
        if (confirmedDetail == null || sayHiGestureInFlight ||
            !greetingDetailNavigationVerified(confirmedDetail)
        ) return false
        return submitGreetingChatReturn(
            reason = "收到招呼合法模型无发送终态后返回列表",
            expectedWindow = confirmedDetail.first,
            ownerCurrent = ownerCurrent,
            sourceCurrent = { sourceCurrent() &&
                host.inspectCurrentChatDetailFingerprint()?.let(::greetingDetailNavigationVerified) == true }
        ) { window, receipt ->
            val awaitingDestination = window != null && NavigationTransactionPolicy.requiresDestinationVerification(receipt)
            if (awaitingDestination && window != null) {
                sayHiPendingNoSendReturnRow = sayHiSelectedGreeting?.rowKey
                beginSayHiDetailBackPending(window)
                host.onLog("收到招呼合法无发送终态：安全返回已取得执行事实；等待列表双快照确认；不写发送收据、不计配额")
            }
            onResult(awaitingDestination)
        }
    }

    override fun deferReceivedGreetingAfterModelFailure(
        ownerCurrent: () -> Boolean, sourceCurrent: () -> Boolean, onResult: (Boolean) -> Unit
    ): Boolean {
        val selected = sayHiSelectedGreeting ?: return false
        val priorSend = runCatching { sayHiSendReturnJournal.findByRow(selected.rowKey) }.getOrNull()
        if (priorSend?.phase == ReceivedGreetingsSendReturnPhase.SEND_CONFIRMED) return false
        return completeReceivedGreetingDetailInspectionInternal(false, "DRAFT_MODEL_FAILURE", ownerCurrent, sourceCurrent, onResult)
    }

    override fun deferReceivedGreetingAfterUnreadableContent(
        ownerCurrent: () -> Boolean, sourceCurrent: () -> Boolean, onResult: (Boolean) -> Unit
    ): Boolean {
        val selected = sayHiSelectedGreeting ?: return false
        val priorSend = runCatching { sayHiSendReturnJournal.findByRow(selected.rowKey) }.getOrElse { return false }
        if (priorSend != null) return false
        return completeReceivedGreetingDetailInspectionInternal(false, "UNREADABLE_VISUAL_CONTENT", ownerCurrent, sourceCurrent, onResult)
    }

    override fun deferReceivedGreetingAfterManualReturn(): Boolean {
        val selected = sayHiSelectedGreeting ?: return false
        val priorSend = runCatching { sayHiSendReturnJournal.findByRow(selected.rowKey) }.getOrNull()
        if (priorSend?.phase == ReceivedGreetingsSendReturnPhase.SEND_CONFIRMED) return false
        deferSayHiRow(selected.rowKey, "MANUAL_RETURN_BEFORE_SEND_CONFIRMATION")
        retireGreetingDetailIdentityRecheck()
        sayHiReadOnlyStage = SayHiReadOnlyStage.IDLE
        sayHiRowTapFeedbackState = SayHiRowTapFeedbackState.NOT_DISPATCHED
        pendingSayHiRowTapVisitCurrent = null
        pendingSayHiRowTapTarget = null
        sayHiSelectedGreeting = null
        host.onLog("收到招呼手动返回[ROW_DEFERRED]：未确认发送记录保留；当前招呼行延期，不计入成功")
        return true
    }

    internal fun completeReceivedGreetingDetailInspectionInternal(
        success: Boolean, failureReason: String,
        ownerCurrent: () -> Boolean, sourceCurrent: () -> Boolean, onResult: (Boolean) -> Unit
    ): Boolean {
        if (!greetingDetailVisitEvidenceVerified()) return false
        val selected = sayHiSelectedGreeting ?: return false
        if (success) {
            val contactHash = selectedContactId()
                ?.let(MomoReceivedGreetingsIdentityFingerprintPolicy::contactIdHash) ?: return false
            val proof = runCatching { sayHiSendReturnJournal.findByRow(selected.rowKey) }.getOrNull()
            if (proof == null || proof.contactIdHash != contactHash ||
                proof.phase != ReceivedGreetingsSendReturnPhase.SEND_CONFIRMED
            ) {
                host.onLog("GREETING_RETURN_BLOCKED reason=SEND_FACT_NOT_VERIFIED")
                return false
            }
        }
        val confirmedDetail = host.inspectCurrentChatDetailFingerprint()
        if (confirmedDetail == null || sayHiGestureInFlight || !greetingDetailNavigationVerified(confirmedDetail)) {
            host.onLog("收到招呼详情采集完成回退准入拒绝：当前活动窗口或原身份复核未通过，或仍有手势执行")
            return false
        }
        return submitGreetingChatReturn(
            reason = if (success) "收到招呼发送确认后返回列表" else "收到招呼未发送延期后安全返回列表",
            expectedWindow = confirmedDetail.first,
            ownerCurrent = ownerCurrent,
            sourceCurrent = {
                sourceCurrent() && host.inspectCurrentChatDetailFingerprint()?.let(::greetingDetailNavigationVerified) == true &&
                    (!success || runCatching {
                        sayHiSendReturnJournal.findByRow(selected.rowKey)?.phase == ReceivedGreetingsSendReturnPhase.SEND_CONFIRMED
                    }.getOrDefault(false))
            }
        ) { window, receipt ->
            val awaitingDestination = window != null && NavigationTransactionPolicy.requiresDestinationVerification(receipt)
            if (awaitingDestination && window != null) {
                if (success) {
                    // The source row remains unprocessed until the original list double snapshot succeeds.
                    sayHiPendingVerifiedReturnRow = selected.rowKey
                } else {
                    deferSayHiRow(selected.rowKey, failureReason)
                }
                beginSayHiDetailBackPending(window)
                host.onLog("收到招呼安全返回取得执行事实：fact=${receipt.fact}；等待列表双快照确认")
            } else {
                host.onLog("收到招呼发送后返回暂未通过安全检查；保持原会话等待复核")
            }
            onResult(awaitingDestination)
        }
    }

    override fun hasPendingReceivedGreetingsIdentityNavigation(): Boolean =
        sayHiSelectedGreeting != null && (sayHiReadOnlyStage in setOf(
            SayHiReadOnlyStage.AVATAR_TAP_PENDING,
            SayHiReadOnlyStage.WAITING_PROFILE,
            SayHiReadOnlyStage.PROFILE_SCROLL_PENDING,
            SayHiReadOnlyStage.PROFILE_BACK_PENDING
        ) || (pendingGreetingDetailIdentityAnchor != null && greetingRowVisitCurrent()))

    override fun isReceivedGreetingsIdentityProfileNavigationActive(snapshot: ChatPageSnapshot): Boolean {
        if (snapshot.packageName != host.targetPackage ||
            snapshot.pageKind != ChatPageKind.NON_CHAT ||
            !hasPendingReceivedGreetingsIdentityNavigation()
        ) return false
        // The dynamic tab is part of the same exact identity visit, not a new business.
        val visit = host.currentAiPersonalVisit("AI_REPLY_RECEIVED_GREETINGS")
        if (visit != null && host.observeNearbyPage()?.let {
                it.window.generation == snapshot.windowGeneration && visit.owns(it, host.captureOcrTaskLease())
            } == true) return true
        // Fresh shared profile structure; no ID or nickname required.
        return host.isProfileSurfacePresent()
    }

    override fun receivedGreetingsEntryCardNavigationEvidence(snapshot: ChatPageSnapshot): String? {
        if (snapshot.packageName != host.targetPackage || snapshot.pageKind != ChatPageKind.NON_CHAT ||
            snapshot.windowGeneration <= 0L ||
            completionBackStage != CompletionBackStage.NONE || sayHiReadOnlyStage != SayHiReadOnlyStage.IDLE ||
            sayHiSelectedGreeting != null ||
            (!sayHiNavigationFlowController.isWaitingForCard() &&
                !sayHiNavigationFlowController.isWaitingForReceivedList())
        ) return null
        // Reuse the exact existing header-target policy. No Activity-only, host-list or
        // stale navigation ticket can establish this card-specific recovery evidence.
        val card = inspectSayHiCardListTapTarget() as? SayHiCardListTapInspection.Ready ?: return null
        if (card.tree.window.generation != snapshot.windowGeneration ||
            !host.accessibilityGateway.isWindowCurrent(card.tree.window)
        ) return null
        return MomoWindowPageFingerprint.windowIdentity(card.tree.window, host.targetPackage, "RECEIVED_GREETINGS_CARD")
    }

    override fun isReceivedGreetingsNavigationAwaitingPageEvidence(snapshot: ChatPageSnapshot): Boolean {
        // A dispatched entry can expose a target-app window before its Activity label
        // arrives (device evidence incident-2870). Preserve only the existing bounded
        // read-only arrival wait. A missing Activity is not a card/list fingerprint.
        if (snapshot.packageName == host.targetPackage &&
            snapshot.pageKind in setOf(ChatPageKind.NON_CHAT, ChatPageKind.UNKNOWN) &&
            completionBackStage == CompletionBackStage.NONE && sayHiReadOnlyStage == SayHiReadOnlyStage.IDLE &&
            sayHiSelectedGreeting == null &&
            sayHiNavigationFlowController.isAwaitingEntryTransitionEvidence(
                activityClass = snapshot.activityClass,
                cardActivityClass = MomoSayHiPageContract.CARD_ACTIVITY,
                listActivityClass = MomoSayHiPageContract.LIST_ACTIVITY,
                freshTargetWindowObserved = snapshot.windowGeneration > 0L && snapshot.scannedNodeCount > 0,
                nowMs = System.currentTimeMillis(),
                timeoutMs = MomoReceivedGreetingsWorkflowSettings.RECEIVED_GREETINGS_ENTRY_VERIFY_TIMEOUT_MS
            )
        ) return true
        if (snapshot.packageName != host.targetPackage ||
            sayHiSelectedGreeting == null || sayHiReadOnlyStageStartedAtMs <= 0L
        ) return false
        when (snapshot.pageKind) {
            ChatPageKind.NON_CHAT, ChatPageKind.UNKNOWN -> Unit
            ChatPageKind.CHAT_DETAIL_CANDIDATE -> {
                // Only a real, current row dispatch may account for a premature chat
                // candidate. Reservation/pre-action delay, an avatar or BACK stage,
                // and a rejected tap must not postpone route recovery here.
                if (sayHiReadOnlyStage !in setOf(
                        SayHiReadOnlyStage.ROW_TAP_PENDING, SayHiReadOnlyStage.WAITING_DETAIL
                    ) || pendingSayHiRowTapSubmittedAtUptimeMs <= 0L ||
                    pendingSayHiRowTapGestureCommandId == null || pendingSayHiRowTapTarget == null ||
                    pendingSayHiRowTapWindowId < 0 ||
                    sayHiRowTapFeedbackState == SayHiRowTapFeedbackState.NOT_DISPATCHED ||
                    sayHiRowTapFeedbackState == SayHiRowTapFeedbackState.REJECTED ||
                    sayHiSelectedIdentityStatus != MomoPlatformIdentityStatus.CONFIRMED ||
                    sayHiSelectedContactIdentity?.confidence != ContactIdentityConfidence.PLATFORM_ID_VERIFIED
                ) return false
            }
            else -> return false
        }
        // A known profile Activity with incomplete current structural evidence remains a
        // read-only identity observation, even after the local step's deadline. This
        // does not extend that deadline: the existing step handles it on the next
        // independently verified profile. Recognized other routes still take precedence.
        if (hasPendingReceivedGreetingsIdentityNavigation() &&
            snapshot.activityClass == MomoPersonalProfileContract.PROFILE_ACTIVITY &&
            snapshot.pageKind in setOf(ChatPageKind.NON_CHAT, ChatPageKind.UNKNOWN)
        ) return true
        // Read the adapter's original transaction state and deadline; never extend either.
        val timeoutMs = when (sayHiReadOnlyStage) {
            SayHiReadOnlyStage.AVATAR_TAP_PENDING -> MomoSocialAdapterSettings.GESTURE_TERMINAL_TIMEOUT_MS
            SayHiReadOnlyStage.ROW_TAP_PENDING -> {
                if (sayHiRowTapFeedbackState == SayHiRowTapFeedbackState.REJECTED) return false
                MomoSocialAdapterSettings.GESTURE_TERMINAL_TIMEOUT_MS
            }
            SayHiReadOnlyStage.WAITING_PROFILE -> SAYHI_PROFILE_PAGE_TIMEOUT_MS
            SayHiReadOnlyStage.PROFILE_SCROLL_PENDING -> {
                if (!greetingProfile.profileScrollInFlight || greetingProfile.profileScrollRequestId == null) return false
                SAYHI_PROFILE_SCROLL_TIMEOUT_MS
            }
            SayHiReadOnlyStage.PROFILE_BACK_PENDING -> {
                if (greetingProfile.profileBackWindowId < 0) return false
                SAYHI_PROFILE_BACK_TIMEOUT_MS
            }
            SayHiReadOnlyStage.WAITING_DETAIL -> {
                if (sayHiRowTapFeedbackState == SayHiRowTapFeedbackState.REJECTED) return false
                MomoReceivedGreetingsWorkflowSettings.SAYHI_ROW_DETAIL_VERIFY_TIMEOUT_MS
            }
            SayHiReadOnlyStage.DETAIL_BACK_PENDING -> {
                if (sayHiDetailBackSourceWindow == null) return false
                MomoReceivedGreetingsWorkflowSettings.SAYHI_DETAIL_BACK_TIMEOUT_MS
            }
            else -> return false
        }
        val elapsedMs = System.currentTimeMillis() - sayHiReadOnlyStageStartedAtMs
        return elapsedMs >= 0L && elapsedMs < timeoutMs
    }

    /** Both local navigation decisions are read-only projections of the same live window. */
    internal fun greetingDetailObservationMatches(snapshot: ChatPageSnapshot, current: WindowRef): Boolean {
        if (snapshot.packageName != host.targetPackage || snapshot.pageKind != ChatPageKind.CHAT_DETAIL_CANDIDATE ||
            snapshot.windowGeneration <= 0L || current.generation != snapshot.windowGeneration ||
            current.activityClass != snapshot.activityClass
        ) return false
        val windows = listOfNotNull(snapshot.messageListTarget?.window, snapshot.inputFieldTarget?.window)
        return windows.all { sameMomoWindowGeneration(it, current) }
    }

    override fun isReceivedGreetingsDetailIdentityRecheckReady(snapshot: ChatPageSnapshot): Boolean {
        if (snapshot.packageName != host.targetPackage || snapshot.pageKind != ChatPageKind.CHAT_DETAIL_CANDIDATE ||
            snapshot.windowGeneration <= 0L
        ) return false
        val detail = host.inspectCurrentChatDetailFingerprint() ?: return false
        return greetingDetailObservationMatches(snapshot, detail.first) && canStartGreetingDetailIdentityRecheck(detail)
    }

    override fun isReceivedGreetingsDetailIdentityRecheckVerified(snapshot: ChatPageSnapshot): Boolean {
        // The profile return changes the observed page generation. Only this exact
        // successfully rechecked visit may establish the original greeting route again.
        if (sayHiDetailIdentityProof == null || snapshot.packageName != host.targetPackage ||
            snapshot.pageKind != ChatPageKind.CHAT_DETAIL_CANDIDATE || snapshot.windowGeneration <= 0L
        ) return false
        val detail = host.inspectCurrentChatDetailFingerprint() ?: return false
        return greetingDetailObservationMatches(snapshot, detail.first) && greetingDetailNavigationVerified(detail)
    }

    override fun isReceivedGreetingsUnverifiedDetailReturnReady(snapshot: ChatPageSnapshot): Boolean {
        if (snapshot.packageName != host.targetPackage || snapshot.pageKind != ChatPageKind.CHAT_DETAIL_CANDIDATE ||
            snapshot.windowGeneration <= 0L
        ) return false
        val detail = host.inspectCurrentChatDetailFingerprint() ?: return false
        return greetingDetailObservationMatches(snapshot, detail.first) && unverifiedGreetingDetailIsolationNeeded(detail)
    }

    override fun isReceivedGreetingsDetailReturnNavigationActive(source: ChatPageSnapshot): Boolean {
        if (sayHiReadOnlyStage != SayHiReadOnlyStage.DETAIL_BACK_PENDING ||
            sayHiSelectedGreeting == null || source.packageName != host.targetPackage ||
            source.pageKind != ChatPageKind.CHAT_DETAIL_CANDIDATE
        ) return false
        val backSource = sayHiDetailBackSourceWindow ?: return false
        if (backSource.packageName != host.targetPackage || backSource.windowId < 0 ||
            backSource.generation <= 0L || source.activityClass != backSource.activityClass ||
            (source.windowGeneration > 0L && source.windowGeneration != backSource.generation)
        ) return false

        // Region refresh may retire locators without leaving the source window. A retained
        // generation or current source locator must still match the accepted BACK receipt.
        val sourceWindows = listOfNotNull(source.messageListTarget?.window, source.inputFieldTarget?.window)
        return (source.windowGeneration == backSource.generation || sourceWindows.isNotEmpty()) &&
            sourceWindows.all { sameMomoWindowGeneration(it, backSource) }
    }

    override fun isReceivedGreetingsWaitingForSafeTargetEvidence(): Boolean =
        sayHiDeferredSafeEvidenceOnlyWait && sayHiTraversalState.hasExhaustedSafeTargetRows &&
            !sayHiTraversalState.hasRetryableDeferredRows() &&
            sayHiReadOnlyStage == SayHiReadOnlyStage.IDLE

    override fun receivedGreetingsTraversalStatus(): ReceivedGreetingsTraversalStatus {
        if (sayHiReturnCommandId != null) return ReceivedGreetingsTraversalStatus.NAVIGATING
        if (receivedGreetingsEntrySearchController.isActive() || receivedGreetingsEntrySearchGestureInFlight) {
            return ReceivedGreetingsTraversalStatus.NAVIGATING
        }
        if (receivedGreetingsEntrySearchController.isComplete()) return ReceivedGreetingsTraversalStatus.ENTRY_NOT_FOUND
        if (sayHiNavigationFlowController.isEntryNavigationPending()) return ReceivedGreetingsTraversalStatus.NAVIGATING
        if (sayHiReadOnlyStage == SayHiReadOnlyStage.WAITING_DETAIL &&
            sayHiRowTapFeedbackState != SayHiRowTapFeedbackState.REJECTED
        ) {
            val detail = host.inspectCurrentChatDetailFingerprint()
            if (detail != null && greetingDetailNavigationVerified(detail)) {
                return ReceivedGreetingsTraversalStatus.DETAIL_READY
            }
        }
        if (sayHiReadOnlyStage != SayHiReadOnlyStage.IDLE) {
            return ReceivedGreetingsTraversalStatus.NAVIGATING
        }
        if (sayHiNavigationFlowController.isWaitingForReceivedList()) {
            return ReceivedGreetingsTraversalStatus.NAVIGATING
        }
        return when {
            isReceivedGreetingsListStructureVisible() -> if (!sayHiNavigationFlowController.isReceivedListConfirmed()) {
                ReceivedGreetingsTraversalStatus.UNKNOWN
            } else if (sayHiAutonomousBrowseController.isFinished() &&
                !sayHiTraversalState.reanchorToTopPending && !sayHiTraversalState.hasDeferredRows
            ) {
                ReceivedGreetingsTraversalStatus.COMPLETE
            } else {
                ReceivedGreetingsTraversalStatus.SCANNING
            }
            sayHiNavigationFlowController.isWaitingForCard() ->
                if (inspectSayHiCardListTapTarget() is SayHiCardListTapInspection.Ready)
                    ReceivedGreetingsTraversalStatus.PROFILE_CARD else ReceivedGreetingsTraversalStatus.NAVIGATING
            else -> ReceivedGreetingsTraversalStatus.UNKNOWN
        }
    }

    override fun receivedGreetingsCompletionReturnSourceFingerprint(): String? {
        receivedGreetingsListWindowIdentity()?.let { return it }
        if (completionBackStage == CompletionBackStage.LIST_SUBMITTED) {
            val card = inspectSayHiCardListTapTarget() as? SayHiCardListTapInspection.Ready
            if (card != null && host.accessibilityGateway.isWindowCurrent(card.tree.window)) {
                val window = card.tree.window
                if (completionBackUnexpectedCard != window) {
                    completionBackUnexpectedCard = window
                    host.onLog("GREETINGS_RETURN_X01：组件返回后出现非预期入口卡片；保留检查点，禁止卡片退出动作")
                    runCatching {
                        host.diagnostics.recordInput(com.freedom.core.logging.RunIncidentEvidencePolicy.attachPageFaultIngressWindow(
                            RunDiagnosticInput(
                                eventType = "GREETINGS_RETURN_X01_UNEXPECTED_CARD",
                                level = RunLogLevel.WARN, category = RunLogCategory.NAVIGATION,
                                component = "MomoSocialAdapter",
                                message = "招呼组件返回未达到普通消息列表；卡片只读复核",
                                taskId = "AI_REPLY_RECEIVED_GREETINGS", actionId = completionBackLastActionId,
                                requestGeneration = host.captureOcrTaskLease()?.runGeneration,
                                reason = "UNEXPECTED_CARD_AFTER_LIST_RETURN", result = "UNKNOWN"
                            ), window
                        ))
                    }
                }
            }
        }
        return null
    }

    override fun invalidateReceivedGreetingsCompletionReturnEvidence() {
        completionBackRetryGate.invalidateSamples()
    }

    internal fun resetCompletionBack() {
        val command = completionBackCommandId
        completionBackCommandId = null
        completionBackLastActionId = null
        completionBackUnexpectedCard = null
        completionBackStage = CompletionBackStage.NONE
        completionBackRetryGate.reset()
        command?.let { runCatching { host.gesturePolicy.cancelActive(it, "greeting_handoff_retired") } }
    }

    @Synchronized
    override fun returnFromReceivedGreetingsForPriorityCheck(
        ownerCurrent: () -> Boolean,
        sourceCurrent: () -> Boolean,
        onTerminal: (ReceivedGreetingsBackResult) -> Unit
    ): ReceivedGreetingsBackResult {
        if (sayHiGestureInFlight || receivedGreetingsEntrySearchGestureInFlight) {
            if (completionBackCommandId == null) completionBackRetryGate.invalidateSamples()
            host.onLog("收到的招呼任务返回[GESTURE_IN_FLIGHT]：等待手势终态；未提交新返回")
            return ReceivedGreetingsBackResult.GESTURE_IN_FLIGHT
        }
        val generation = sayHiRunGenerationGuard.capture()
        val lease = host.captureOcrTaskLease()
        fun mayWrite() = ownerCurrent() && sourceCurrent() &&
            sayHiRunGenerationGuard.isCurrent(generation) && host.isAiReplyUiOperationOwned() &&
            host.isBoundAiReplyUiOperationOwned(lease)
        fun freshListWindow(): WindowRef? = host.rootAccess.withActiveTargetRoot { root, window ->
            if (window.packageName == host.targetPackage && window.windowId >= 0 &&
                host.accessibilityGateway.isWindowCurrent(window) &&
                MomoReceivedGreetingsSurfaceFingerprint.hasReceivedGreetingsListFingerprint(root, host.targetPackage) &&
                host.accessibilityGateway.isWindowCurrent(window)
            ) window else null
        }
        fun idleSource(): Boolean =
            sayHiNavigationFlowController.isReceivedListConfirmed() &&
                sayHiReadOnlyStage == SayHiReadOnlyStage.IDLE &&
                sayHiSelectedGreeting == null && sayHiPendingVerifiedReturnRow == null &&
                sayHiPendingNoSendReturnRow == null &&
                !sayHiNavigationFlowController.receivedGreetingsEntryTapPending &&
                !sayHiNavigationFlowController.sayHiCardListTapPending &&
                host.pendingInboxIdentityCapture() == null &&
                runCatching {
                    host.receivedGreetingsSendReturnRepository.loadAll().none {
                        it.phase == ReceivedGreetingsSendReturnPhase.SEND_CONFIRMED
                    }
                }.getOrDefault(false)
        if (!mayWrite() || !idleSource()) return ReceivedGreetingsBackResult.SOURCE_UNVERIFIED
        val sourceWindow = freshListWindow() ?: run {
            receivedGreetingsCompletionReturnSourceFingerprint()
            return ReceivedGreetingsBackResult.SOURCE_UNVERIFIED
        }
        val sourceKey = MomoWindowPageFingerprint.windowIdentity(
            sourceWindow, host.targetPackage, CompletionBackStage.LIST_SUBMITTED.name
        ) ?: return ReceivedGreetingsBackResult.SOURCE_UNVERIFIED
        if (completionBackStage != CompletionBackStage.NONE &&
            !completionBackRetryGate.mayRetry(sourceKey, SystemClock.uptimeMillis())
        ) return ReceivedGreetingsBackResult.WAITING_FOR_PAGE_CONFIRMATION
        if (!runCatching { persistSayHiTraversalCheckpoint() }.isSuccess) {
            host.onLog("收到的招呼任务返回[CHECKPOINT_NOT_SAVED]：未保存遍历进度；不提交返回")
            return ReceivedGreetingsBackResult.REJECTED
        }
        val target = host.findPageReturnTarget(MomoNavigationController.ReturnSource.GREETINGS, sourceWindow)
            ?: return ReceivedGreetingsBackResult.SOURCE_UNVERIFIED
        val id = "greeting-handoff-return-${java.util.UUID.randomUUID()}"
        completionBackCommandId = id
        completionBackLastActionId = id
        fun current() = completionBackCommandId == id && sayHiRunGenerationGuard.isCurrent(generation)
        val caller = Thread.currentThread()
        var submitting = true
        var inlineResult: ReceivedGreetingsBackResult? = null
        host.submitPageReturn(target, id, ::current, {
            current() && mayWrite() && idleSource() && freshListWindow() == sourceWindow
        }) { fact ->
            if (!current()) return@submitPageReturn
            completionBackCommandId = null
            val result = if (!NavigationTransactionPolicy.requiresDestinationVerification(
                    GlobalActionEvidence(fact, "GREETINGS_HANDOFF_RETURN")
                )) {
                completionBackRetryGate.invalidateSamples()
                ReceivedGreetingsBackResult.REJECTED
            } else {
                completionBackStage = CompletionBackStage.LIST_SUBMITTED
                sayHiSnapshotCoordinator.reset()
                completionBackRetryGate.onSubmitted(SystemClock.uptimeMillis())
                ReceivedGreetingsBackResult.BACK_SUBMITTED
            }
            host.onLog("收到招呼返回动作事实：fact=$fact；result=$result；等待普通消息列表独立确认")
            if (Thread.currentThread() === caller && submitting) inlineResult = result
            else if (ownerCurrent()) onTerminal(result)
        }
        submitting = false
        return inlineResult ?: ReceivedGreetingsBackResult.GESTURE_IN_FLIGHT
    }

    @Synchronized
    override fun confirmReceivedGreetingsCompletionReturn(preserveTraversal: Boolean): Boolean {
        // The Runtime has independently confirmed the ordinary inbox and retains the greeting
        // lease. Recheck the target window before retiring the completed adapter transaction.
        // Do not invoke the general chat inspection path here: it can advance a separate
        // identity transaction. Use the same existing root-based page classifier read-only.
        if (sayHiGestureInFlight || receivedGreetingsEntrySearchGestureInFlight ||
            host.pendingInboxIdentityCapture() != null
        ) return false
        val inboxConfirmed = host.rootAccess.withActiveTargetRoot { root, window ->
            if (window.packageName != host.targetPackage || window.windowId < 0 ||
                !host.accessibilityGateway.isWindowCurrent(window) ||
                MomoReceivedGreetingsSurfaceFingerprint.hasReceivedGreetingsListFingerprint(root, host.targetPackage)
            ) return@withActiveTargetRoot false
            val inspection = host.inspectChatRoot(
                root = AccessibilityNodeInfo.obtain(root),
                targetPackage = host.targetPackage,
                activityClass = window.activityClass.ifBlank { host.activityClass() }
            )
            inspection.pageType == MomoChatPageType.CHAT_LIST &&
                host.accessibilityGateway.isWindowCurrent(window)
        } == true
        if (!inboxConfirmed || sayHiGestureInFlight || receivedGreetingsEntrySearchGestureInFlight) {
            return false
        }
        // Returning to the other task retires only window-bound state. Even a
        // completed scan retains its business ledger for the next visit.
        if (!runCatching { sayHiTraversalState.suspendTraversal(preserveTraversal) }.isSuccess) return false
        sayHiRunGenerationGuard.invalidatePreviousRun()
        sayHiNavigationFlowController.receivedGreetingsEntryTapPending = false
        sayHiNavigationFlowController.sayHiCardListTapPending = false
        sayHiNavigationFlowController.reset()
        sayHiAutonomousBrowseController.reset()
        resetReceivedGreetingsEntrySearch()
        resetSayHiListSnapshotState()
        clearSayHiSelectedGreeting()
        sayHiDeferredSafeEvidenceOnlyWait = false
        sayHiStableCandidateKey = ""
        sayHiStableCandidateTarget = null
        sayHiStableCandidateWindow = null
        resetCompletionBack()
        host.onLog("收到的招呼任务返回[INBOX_CONFIRMED]：普通消息列表已复核；preserveTraversal=$preserveTraversal")
        return true
    }

    internal fun isSayHiChatNavigationInProgress(): Boolean =
        sayHiReadOnlyStage == SayHiReadOnlyStage.ROW_TAP_PENDING ||
            sayHiReadOnlyStage == SayHiReadOnlyStage.WAITING_DETAIL

    /**
     * Inspects confirmed SayHi pages. Test traversal may scroll only the confirmed list;
     */
    internal fun inspectSayHiPageAndAutonomousBrowse(
        allowAutonomousScroll: Boolean = true,
        minimumIntervalMs: Long = 500L,
        forceFresh: Boolean = false
    ): Boolean {
        // A completed session must be acknowledged by the business scheduler before
        // a callback or autonomous list pass can select another greeting.
        if (hasSayHiVerifiedReturnReceipts()) return true
        val activityHint = host.activityClass() // diagnostic/card-host hint only; list identity is structural
        val listSurfaceVisible = isReceivedGreetingsListStructureVisible()
        val listFlowExpected = sayHiNavigationFlowController.isReceivedListConfirmed() ||
            sayHiNavigationFlowController.isWaitingForReceivedList() ||
            sayHiNavigationFlowController.isManuallyStabilizingReceivedList()
        val listPipelineCandidate = listSurfaceVisible || listFlowExpected
        val cardHostCandidate = activityHint == MomoSayHiPageContract.CARD_ACTIVITY ||
            sayHiNavigationFlowController.isWaitingForCard()
        // A historical confirmed-list phase survives row navigation. It is not proof
        // that a chat root should be scanned as a list or charged a list retry.
        // A genuine return with the existing list fingerprint remains admissible.
        if (isSayHiChatNavigationInProgress() && !listSurfaceVisible && !cardHostCandidate) return false
        if (!listPipelineCandidate && !cardHostCandidate) return false
        val confirmedList = listSurfaceVisible && sayHiNavigationFlowController.isReceivedListConfirmed()
        if (listPipelineCandidate &&
            sayHiSnapshotCoordinator.isPending && !forceFresh
        ) return true
        val now = System.currentTimeMillis()
        if (!forceFresh && now - lastSayHiInspectionAtMs < minimumIntervalMs) return true
        // Read-only list observations and BACK confirmation must remain available while
        // Activity evidence is missing. Only the task-owned action pass consults READY.
        val listActionReadiness = if (allowAutonomousScroll && confirmedList &&
            (sayHiReadOnlyStage == SayHiReadOnlyStage.IDLE ||
                sayHiReadOnlyStage == SayHiReadOnlyStage.PROFILE_BACK_PENDING)
        ) {
            val readiness = runCatching(host.inspectReceivedGreetingsReadiness).getOrNull()
            if (readiness == null || readiness.status != TargetAppReadinessStatus.READY ||
                readiness.runMode != RunMode.AI_REPLY ||
                readiness.targetPackage != host.targetPackage ||
                readiness.foregroundPackage != host.targetPackage ||
                readiness.activityClass.isBlank() || readiness.windowId < 0 || readiness.pageGeneration < 0L
            ) {
                // Keep business row identity, cursor, and send proof. A previously observed
                // target is not a valid locator after Activity/window recovery.
                sayHiStableCandidateTarget = null
                sayHiStableCandidateWindow = null
                sayHiConfirmedListTarget = null
                lastSayHiInspectionAtMs = now
                // false uses the existing task executor RETRY_REQUIRED / read-only backoff.
                // Do not create another polling loop or reserve any gesture.
                return false
            }
            readiness
        } else null
        var listSnapshotLeaseAcquired = false
        if (listPipelineCandidate) {
            when (val admission = sayHiListSnapshotRecoveryPolicy.tryBeginSnapshot(
                SystemClock.elapsedRealtime()
            )) {
                MomoSayHiListSnapshotRecoveryPolicy.SnapshotAdmission.Acquired -> {
                    listSnapshotLeaseAcquired = true
                    lastSayHiSnapshotGateDiagnostic = ""
                }
                MomoSayHiListSnapshotRecoveryPolicy.SnapshotAdmission.GestureInFlight -> {
                    // Gesture terminal callback owns scheduling the next fresh snapshot.
                    return true
                }
                MomoSayHiListSnapshotRecoveryPolicy.SnapshotAdmission.SnapshotInFlight -> {
                    val now = System.currentTimeMillis()
                    if (lastSayHiSnapshotGateDiagnostic != "SNAPSHOT_READ_IN_FLIGHT" ||
                        now - lastSayHiSnapshotGateDiagnosticAtMs >= 1_500L
                    ) {
                        lastSayHiSnapshotGateDiagnostic = "SNAPSHOT_READ_IN_FLIGHT"
                        lastSayHiSnapshotGateDiagnosticAtMs = now
                        host.onLog("收到招呼列表快照：已有节点树读取正在进行；合并本次事件，稍后重新获取新快照")
                    }
                    scheduleSayHiListSnapshotInspection(
                        delayMs = 200L,
                        reason = "SNAPSHOT_READ_IN_FLIGHT",
                        retry = false
                    )
                    return true
                }
                is MomoSayHiListSnapshotRecoveryPolicy.SnapshotAdmission.Settling -> {
                    scheduleSayHiListSnapshotInspection(
                        delayMs = admission.remainingMs,
                        reason = "POST_GESTURE_SETTLE_WINDOW",
                        retry = false
                    )
                    return true
                }
            }
        }
        lastSayHiInspectionAtMs = now

        val confirmedTarget = if (confirmedList && !sayHiSnapshotCoordinator.forceFullListSnapshot) {
            sayHiConfirmedListTarget?.takeIf {
                host.accessibilityGateway.isWindowCurrent(it.window) &&
                    (listActionReadiness == null || listActionReadiness.isReadyForWindow(it.window, RunMode.AI_REPLY))
            }
        } else null
        if (confirmedList && confirmedTarget == null) sayHiSnapshotCoordinator.requestFullListFallback()
        val usedListSubtree = confirmedTarget != null
        val useVisibleWindowFallback = sayHiSnapshotCoordinator.forceFullListSnapshot && !usedListSubtree
        val treeRequest = if (usedListSubtree) {
            TreeInspectionRequest(
                maxNodes = 900,
                maxDepth = 36,
                maxDurationMs = 650L,
                textCapture = NodeTextCapture.EPHEMERAL
            )
        } else {
            TreeInspectionRequest(
                maxNodes = 1_200,
                maxDepth = 48,
                maxDurationMs = 900L,
                allowVisibleWindowFallback = useVisibleWindowFallback,
                textCapture = NodeTextCapture.EPHEMERAL
            )
        }
        val snapshotScopeLabel = when {
            usedListSubtree -> "LISTVIEW_SUBTREE"
            useVisibleWindowFallback -> "ACTIVE_WINDOW_FALLBACK"
            else -> "ACTIVE_WINDOW"
        }
        val tree = try {
            if (confirmedTarget != null) {
                host.accessibilityGateway.inspectNodeSubtree(confirmedTarget, treeRequest)
            } else if (useVisibleWindowFallback) {
                // A fallback root lookup must search all currently exposed windows for the
                // actual received-greetings list, not stop at the first same-package popup.
                inspectVisibleReceivedGreetingsWindow(treeRequest)
                    ?: host.accessibilityGateway.inspectActiveWindow(treeRequest)
            } else {
                host.accessibilityGateway.inspectActiveWindow(treeRequest)
            }
        } finally {
            if (listSnapshotLeaseAcquired) {
                sayHiListSnapshotRecoveryPolicy.onSnapshotReadFinished()
                listSnapshotLeaseAcquired = false
            }
        }
        if (tree == null) {
            if (listPipelineCandidate) {
                val key = confirmedTarget?.window?.let(::sayHiWindowStabilityKey)
                    ?: sayHiConfirmedListTarget?.window?.let(::sayHiWindowStabilityKey)
                    ?: "${host.targetPackage}|$activityHint|WINDOW_UNAVAILABLE"
                handleIncompleteSayHiListSnapshot(
                    windowKey = key,
                    stopReason = if (usedListSubtree) "LIST_SUBTREE_REACQUIRE_FAILED" else "ACTIVE_WINDOW_ROOT_UNAVAILABLE",
                    visitedNodes = 0,
                    targetedSubtree = usedListSubtree
                )
                return confirmedList
            }
            return false
        }
        if (tree.window.packageName != host.targetPackage || !host.accessibilityGateway.isWindowCurrent(tree.window)) return false
        if (tree.truncated) {
            val partialRecorded = host.recordNodeTree(tree, MomoNodeTreeCapturePriorityPolicy.classify(tree.window.activityClass))
            if (partialRecorded) {
                host.onLog(
                    "收到招呼列表不完整快照已排入样本串行写入：scope=$snapshotScopeLabel；" +
                        "visited=${tree.visitedNodeCount}；stopReason=${tree.stopReason ?: "UNKNOWN"}；仅保存结构元数据；队列受理不代表文件已提交"
                )
            }
            val reason = tree.stopReason ?: when {
                tree.timeBudgetExceeded -> "TIME_BUDGET"
                tree.depthTruncated -> "DEPTH_BUDGET"
                tree.walkTruncated -> "NODE_BUDGET_OR_CHILD_READ_FAILED"
                else -> "TREE_INCOMPLETE"
            }
            if (listPipelineCandidate) {
                handleIncompleteSayHiListSnapshot(
                    windowKey = sayHiWindowStabilityKey(tree.window),
                    stopReason = reason,
                    visitedNodes = tree.visitedNodeCount,
                    targetedSubtree = usedListSubtree
                )
                return confirmedList
            }
            return false
        }
        // This is the same immutable snapshot used by the page inspector. Persist only its
        // structural metadata; NodeDumpFormatter excludes all text and descriptions.
        val nodeTreeRecorded = host.recordNodeTree(tree, MomoNodeTreeCapturePriorityPolicy.classify(tree.window.activityClass))
        if (nodeTreeRecorded) {
            host.onLog(
                "节点树样本已排入本次采集归档写入队列：Activity=${tree.window.activityClass}；" +
                    "范围=$snapshotScopeLabel；" +
                "节点=${tree.visitedNodeCount}；截断=${tree.truncated}；格式=JSON/TXT/XML；队列受理不代表文件已提交"
            )
        }
        if (!usedListSubtree) host.recordMomoNavigationEvidence(tree)
        // Full-window page identity was confirmed before retaining this exact listview target.
        // A targeted subtree omits layout_content by construction, so revalidate its root/list
        // rows with the subtree policy instead of rerunning the full-page ancestor fingerprint.
        // Do not require Activity equality here: on BACK, the accessibility root can already be
        // the restored received-greetings list while the service's event-derived Activity hint
        // remains ChatActivity. Exact NodeTarget/window-generation continuity and the strict
        // listview + greeting-row subtree fingerprint are the authority for this scoped read.
        val confirmedListSubtree = usedListSubtree && confirmedList &&
            confirmedTarget != null && confirmedTarget.window == tree.window
        val result = sayHiAccessibilityInspector.inspect(
            tree,
            receivedGreetingsListSubtreeConfirmed = confirmedListSubtree
        )
        if (result.kind == MomoSayHiPageKind.UNKNOWN) {
            if (listPipelineCandidate) {
                val reason = result.queryStopReason ?: if (result.queryBudgetExceeded || result.truncated) {
                    "SAYHI_QUERY_INCOMPLETE"
                } else {
                    "LIST_PAGE_IDENTITY_NOT_CONFIRMED"
                }
                handleIncompleteSayHiListSnapshot(
                    windowKey = sayHiWindowStabilityKey(tree.window),
                    stopReason = reason,
                    visitedNodes = result.queryVisitedNodeCount,
                    targetedSubtree = usedListSubtree
                )
                host.onLog(
                    "收到招呼列表识别未完成：queryBudgetExceeded=${result.queryBudgetExceeded}；" +
                        "queryTruncated=${result.truncated}；queryVisited=${result.queryVisitedNodeCount}；" +
                        "queryElapsed=${result.queryElapsedMs}ms；queryStopReason=${result.queryStopReason ?: "NONE"}"
                )
                return confirmedList
            }
            sayHiAutonomousBrowseController.reset()
            if (result.queryBudgetExceeded || result.truncated) {
                host.onLog(
                    "收到招呼页面识别暂停：查询预算超限=${result.queryBudgetExceeded}；节点树截断=${tree.truncated}；" +
                        "查询访问节点=${result.queryVisitedNodeCount}；耗时=${result.queryElapsedMs}ms；" +
                        "停止原因=${result.queryStopReason ?: "NONE"}"
                )
            }
            return false
        }
        if (listPipelineCandidate &&
            (result.truncated || result.queryBudgetExceeded)
        ) {
            handleIncompleteSayHiListSnapshot(
                windowKey = sayHiWindowStabilityKey(tree.window),
                stopReason = result.queryStopReason ?: "SAYHI_QUERY_INCOMPLETE",
                visitedNodes = result.queryVisitedNodeCount,
                targetedSubtree = usedListSubtree
            )
            return confirmedList
        }
        if (result.kind == MomoSayHiPageKind.GREETING_PROFILE_CARD) {
            // Never interact with the card: its primary actions are Reject / Accept.
            sayHiAutonomousBrowseController.reset()
            sayHiConfirmedListTarget = null
        }
        if (result.kind == MomoSayHiPageKind.RECEIVED_GREETINGS_LIST) {
            val listContainers = tree.nodes.filter {
                it.visible && it.viewId == MomoSayHiPageContract.LIST_VIEW_ID &&
                    it.scrollable && !it.bounds.isEmpty
            }
            val listContainer = listContainers.singleOrNull()
            val completeListEvidence = !tree.truncated && !result.truncated &&
                !result.queryBudgetExceeded && result.containerFound &&
                result.containerMatchCountExact && !result.containerAmbiguous &&
                listContainer != null
            if (completeListEvidence) {
                // Keep a window-scoped locator to the confirmed RecyclerView. Later post-swipe
                // reads can reacquire only this subtree instead of walking the whole Activity.
                sayHiConfirmedListTarget = listContainer!!.target(tree.window)
                sayHiSnapshotCoordinator.markListSnapshotComplete()
                sayHiListSnapshotRecoveryPolicy.onSnapshotComplete(sayHiWindowStabilityKey(tree.window))
            }
            if (sayHiNavigationFlowController.isWaitingForReceivedList()) {
                if (completeListEvidence) {
                    val listSignature = listOf(
                        listContainer!!.path.childIndices,
                        listContainer.bounds,
                        listContainer.childCount,
                        listContainer.scrollable
                    ).joinToString("|")
                    val confirmed = sayHiNavigationFlowController.observeStableReceivedList(
                        windowKey = sayHiWindowStabilityKey(tree),
                        listSignature = listSignature,
                        capturedAtMs = tree.capturedAtEpochMs
                    )
                    if (confirmed) {
                        host.onLog("收到的招呼列表：收到资料卡‘列表’点击后的连续稳定快照；外层 listview 唯一、可滚动且边界完整")
                    } else {
                        host.onLog("收到的招呼列表：已确认资料卡‘列表’点击后的列表容器；等待第二份稳定快照")
                    }
                } else {
                    sayHiNavigationFlowController.resetListStability()
                    host.onLog(
                        "收到的招呼列表：页面仍在加载或列表容器证据不完整；暂不开始遍历；" +
                            "外层 listview 候选=${listContainers.size}；容器完整=${completeListEvidence}"
                    )
                }
            } else if (sayHiNavigationFlowController.manualReceivedGreetingsArrivalProbeActive &&
                (sayHiNavigationFlowController.phase == MomoSayHiNavigationPhase.IDLE ||
                    sayHiNavigationFlowController.isManuallyStabilizingReceivedList())
            ) {
                if (completeListEvidence) {
                    val listSignature = listOf(
                        listContainer!!.path.childIndices,
                        listContainer.bounds,
                        listContainer.childCount,
                        listContainer.scrollable
                    ).joinToString("|")
                    val confirmed = sayHiNavigationFlowController.observeStableManuallyOpenedReceivedList(
                        windowKey = sayHiWindowStabilityKey(tree),
                        listSignature = listSignature,
                        capturedAtMs = tree.capturedAtEpochMs
                    )
                    host.onLog(
                        if (confirmed) {
                            "收到的招呼人工页面监听[CONFIRMED]：现有页面指纹、完整 listview 和连续稳定快照均已通过"
                        } else {
                            "收到的招呼人工页面监听[STABILIZING]：现有页面指纹和完整 listview 已匹配；等待下一份间隔快照"
                        }
                    )
                } else {
                    sayHiNavigationFlowController.resetManualListStability()
                    host.onLog(
                        "收到的招呼人工页面监听[WAITING]：列表容器证据尚不完整；不执行点击或滚动；" +
                            "外层 listview 候选=${listContainers.size}；容器完整=${completeListEvidence}"
                    )
                }
            } else if (sayHiNavigationFlowController.isReceivedListConfirmed() && !completeListEvidence) {
                handleIncompleteSayHiListSnapshot(
                    windowKey = sayHiWindowStabilityKey(tree.window),
                    stopReason = "LIST_CONTAINER_EVIDENCE_INCOMPLETE",
                    visitedNodes = tree.visitedNodeCount,
                    targetedSubtree = usedListSubtree
                )
            }
        }
        // Recovery polls are intentionally read-only. The snapshot coordinator calls
        // this path with allowAutonomousScroll=false: it must still examine exhausted
        // rows and arrange the next read; no gesture is ever issued by the probe.
        if (!allowAutonomousScroll &&
            result.kind == MomoSayHiPageKind.RECEIVED_GREETINGS_LIST &&
            sayHiNavigationFlowController.isReceivedListConfirmed() &&
            !result.truncated && !result.queryBudgetExceeded && !tree.truncated &&
            result.containerFound && result.containerMatchCountExact &&
            !result.containerAmbiguous && sayHiTraversalState.hasExhaustedSafeTargetRows &&
            sayHiReadOnlyStage == SayHiReadOnlyStage.IDLE &&
            !sayHiGestureInFlight && host.accessibilityGateway.isWindowCurrent(tree.window)
        ) {
            val provenSends = runCatching {
                host.receivedGreetingsSendReturnRepository.loadAll()
            }.getOrNull()
            if (provenSends != null) {
                val pendingProof = inspectExhaustedSayHiSafeTargetEvidence(
                    tree, result,
                    result.listRows.filter { it.unread.status == EvidenceStatus.CONFIRMED && it.unread.value == true },
                    provenSends.mapTo(HashSet()) { it.rowKeyHash }
                )
                if (!pendingProof) {
                    scheduleSayHiListSnapshotInspection(
                        delayMs = 30_000L,
                        reason = "DEFERRED_SAFE_TARGET_READ_ONLY_POLL",
                        retry = false
                    )
                }
            } else {
                host.onLog("GREETING_DEFERRED_RECOVERY_JOURNAL_UNAVAILABLE：保留安全点击失败断点，不重试点击")
            }
        }
        var greetingRowActionHandled = false
        if (allowAutonomousScroll && result.kind == MomoSayHiPageKind.RECEIVED_GREETINGS_LIST &&
            sayHiNavigationFlowController.isReceivedListConfirmed()
        ) {
            if (sayHiReadOnlyStage == SayHiReadOnlyStage.IDLE ||
                sayHiReadOnlyStage == SayHiReadOnlyStage.PROFILE_BACK_PENDING
            ) {
                // READY must match the freshly acquired tree, not the old list locator.
                // A transition during preparation restarts the existing observation path.
                if (listActionReadiness?.isReadyForWindow(tree.window, RunMode.AI_REPLY) != true ||
                    !host.accessibilityGateway.isWindowCurrent(tree.window)
                ) {
                    sayHiStableCandidateTarget = null
                    sayHiStableCandidateWindow = null
                    sayHiConfirmedListTarget = null
                    return false
                }
            }
            if (sayHiReadOnlyStage == SayHiReadOnlyStage.IDLE &&
                !tree.truncated && !result.truncated && !result.queryBudgetExceeded &&
                result.containerFound && result.containerMatchCountExact && !result.containerAmbiguous &&
                !sayHiGestureInFlight && host.accessibilityGateway.isWindowCurrent(tree.window)
            ) {
                val resumed = runCatching {
                    sayHiTraversalState.observeVerifiedViewport(result.listRows.map(MomoReceivedGreetingsIdentityFingerprintPolicy::rowKey))
                }.getOrElse {
                    host.onLog("收到招呼检查点恢复[CHECKPOINT_WRITE_FAILED]：等待新鲜快照，不推进遍历")
                    scheduleSayHiListSnapshotInspection(500L, "CHECKPOINT_WRITE_FAILED", retry = false)
                    return false
                }
                when (resumed) {
                    MomoSayHiTraversalState.ViewportResume.REANCHOR_TO_TOP ->
                        host.onLog("收到招呼检查点恢复[REANCHOR]：原视口未证明或仍在重新定位；保留业务记录，使用新鲜列表继续")
                    MomoSayHiTraversalState.ViewportResume.CONTINUE_VERIFIED_HANDOFF ->
                        host.onLog("收到招呼检查点续接[VERIFIED_HANDOFF_CONTINUE]：正常交接；连续行锚点已复核；未保留的前缀行均已处理；使用当前列表，不重新定位顶部")
                    MomoSayHiTraversalState.ViewportResume.SCAN_CURRENT_THEN_REVISIT ->
                        host.onLog("收到招呼检查点续接[CURRENT_UNREAD_FIRST]：正常交接；优先当前视口及正向未读搜索；未证明覆盖区保留回访义务，正向边界确认后再回访")
                    else -> Unit
                }
            }
            greetingRowActionHandled = processReceivedGreetingRows(tree, result)
            if (!greetingRowActionHandled) {
                // Empty visible rows are not by themselves proof of completion. Route them
                // through the same stable-boundary / scroll-progress checks as populated pages.
                dispatchAutonomousSayHiListScroll(tree, result)
            }
        }
        val archived = sampleRecorder.persistInspection(result)
        if (archived) {
            host.onLog(
                "收到招呼页面结构化样本已写入本地归档：页面=${result.kind}；" +
                    "顶部推荐头像已排除=${result.excludedRecommendationCardCount}；" +
                    "下方纵向全部招呼行=${result.listRows.size}；" +
                    "资料卡字段=${result.profile?.nodeTextFields?.size ?: 0}"
            )
        }
        val profile = result.profile
        val signature = listOf(
            result.kind.name,
            result.containerFound,
            result.containerMatchCount,
            result.containerMatchCountExact,
            result.containerAmbiguous,
            result.containerResolutionStrategy,
            result.containerNodeCount,
            result.textNodeCount,
            result.excludedRecommendationCardCount,
            result.listRows.map { it.rowPath },
            result.listRows.map { listOf(
                it.displayName.status, it.age.status, it.age.value, it.gender.status, it.gender.value,
                it.distanceText.status, it.distanceKm.value, it.online.status, it.online.value,
                it.greetingText.status, it.timestampText.status,
                it.unread.status, it.unread.value, it.hasAvatarNode,
                it.avatarTapTarget?.path, it.avatarTapTarget?.targetBounds,
                it.rowTapTarget?.path, it.rowTapTarget?.targetBounds
            ) },
            result.truncated,
            profile?.displayName?.status,
            profile?.age?.status,
            profile?.gender?.status,
            profile?.distanceKm?.status,
            profile?.online?.status,
            profile?.biography?.status,
            profile?.displayName?.value,
            profile?.age?.value,
            profile?.gender?.value,
            profile?.distanceKm?.value,
            profile?.online?.value,
            profile?.biography?.value,
            profile?.nodeTextFields?.mapValues { (_, field) ->
                field.evidence.status to field.candidateCount
            }
        ).joinToString("|")
        if (signature == lastSayHiInspectionSignature) return true
        lastSayHiInspectionSignature = signature
        val nameStatus = profile?.displayName?.status?.name ?: "N/A"
        val ageStatus = profile?.age?.status?.name ?: "N/A"
        val genderStatus = profile?.gender?.status?.name ?: "N/A"
        val distanceStatus = profile?.distanceKm?.status?.name ?: "N/A"
        val onlineStatus = profile?.online?.status?.name ?: "N/A"
        val biographyStatus = profile?.biography?.status?.name ?: "N/A"
        host.onLog(
            "陌陌收到招呼任务观察：页面=${result.kind}；Activity=${result.activityClass}; " +
                "顶部推荐头像已排除=${result.excludedRecommendationCardCount}；下方纵向招呼行=${result.listRows.size}； " +
                "扫描节点=${result.nodeCount}；可见节点=${result.visibleNodeCount}；" +
                "容器命中=${result.containerFound}；容器候选=${result.containerMatchCount}；" +
                "候选数量精确=${result.containerMatchCountExact}；原始候选冲突=${result.containerAmbiguous}；" +
                "容器消歧策略=${result.containerResolutionStrategy}；" +
                "查询预算超限=${result.queryBudgetExceeded}；查询访问节点=${result.queryVisitedNodeCount}；" +
                "查询耗时=${result.queryElapsedMs}ms；查询停止原因=${result.queryStopReason ?: "none"}；" +
                "容器节点=${result.containerNodeCount}；" +
                "文本节点=${result.textNodeCount}；列表候选行=${result.listRows.size}；" +
                "列表姓名可读=${result.listRows.count { it.displayName.status == EvidenceStatus.CONFIRMED }}；" +
                "列表年龄可读=${result.listRows.count { it.age.status == EvidenceStatus.CONFIRMED }}；" +
                "列表性别可读=${result.listRows.count { it.gender.status == EvidenceStatus.CONFIRMED }}；" +
                "列表距离可读=${result.listRows.count { it.distanceKm.status == EvidenceStatus.CONFIRMED }}；" +
                "列表在线状态可读=${result.listRows.count { it.online.status == EvidenceStatus.CONFIRMED }}；" +
                "列表招呼内容可读=${result.listRows.count { it.greetingText.status == EvidenceStatus.CONFIRMED }}；" +
                "列表时间可读=${result.listRows.count { it.timestampText.status == EvidenceStatus.CONFIRMED }}；" +
                "列表未读=${result.listRows.count { it.unread.value == true }}；" +
                "列表无未读标记=${result.listRows.count { it.unread.value == false && it.unread.status == EvidenceStatus.CONFIRMED }}；" +
                "列表未读未知=${result.listRows.count { it.unread.status != EvidenceStatus.CONFIRMED }}；" +
                "截断=${result.truncated}；" +
                "姓名=$nameStatus；年龄=$ageStatus；性别=$genderStatus；距离=$distanceStatus；" +
                "在线=$onlineStatus；简介=$biographyStatus；" +
                "资料卡节点字段状态=${profile?.nodeTextFields.orEmpty().entries.joinToString(",") { (id, field) ->
                    "$id:${field.evidence.status.name}(候选=${field.candidateCount})"
                }}；" +
                "说明=${result.diagnostic}"
        )
        return true
    }

    /**
     * Autonomously browses only the outer vertically scrolling listview proven by the device trace.
     * The nested card_list recommendation carousel is never used as the scroll target.
     */
    internal fun completeSayHiTopReanchor(): Boolean = runCatching {
        sayHiTraversalState.completeTopReanchor()
    }.getOrElse {
        host.onLog("收到招呼检查点恢复[REANCHOR_CHECKPOINT_WRITE_FAILED]：保留重新定位状态，等待保存")
        scheduleSayHiListSnapshotInspection(500L, "REANCHOR_CHECKPOINT_WRITE_FAILED", retry = false)
        false
    }

    internal fun dispatchAutonomousSayHiListScroll(
        tree: com.freedom.core.accessibility.api.AccessibilityTreeSnapshot,
        inspection: MomoSayHiPageInspection
    ) {
        if (sayHiGestureInFlight) return
        val visibleList = tree.nodes.firstOrNull {
            it.visible && it.viewId == MomoSayHiPageContract.LIST_VIEW_ID
        } ?: run {
            host.onLog("收到招呼自主浏览暂停：未找到可见且可滚动的外层 listview 容器")
            return
        }
        if (inspection.truncated || inspection.queryBudgetExceeded || !inspection.containerFound ||
            !inspection.containerMatchCountExact || inspection.containerAmbiguous
        ) {
            host.onLog("收到招呼自主浏览暂停：列表容器证据不完整或有歧义，不判定遍历完成")
            return
        }
        val list = visibleList
        if (list.bounds.isEmpty) {
            host.onLog("收到招呼自主浏览暂缓：外层 listview 边界无效；不判定遍历完成")
            scheduleSayHiListSnapshotInspection(500L, "LIST_BOUNDS_INVALID", retry = false)
            return
        }
        val rowSignature = inspection.listRows.joinToString("|") { row ->
            "${MomoReceivedGreetingsIdentityFingerprintPolicy.rowKey(row)}@${row.bounds.top},${row.bounds.bottom}"
        }
        val signature = if (rowSignature.isNotBlank()) rowSignature else
            "EMPTY:${tree.window.windowId}:${list.bounds.left},${list.bounds.top},${list.bounds.right},${list.bounds.bottom}:${list.childCount}"
        if (!visibleList.scrollable) {
            val boundaryConfirmed = sayHiAutonomousBrowseController.observeNonScrollableBoundary(
                signature = signature,
                capturedAtMs = tree.capturedAtEpochMs
            )
            if (!boundaryConfirmed) {
                host.onLog("收到招呼列表边界复核：外层 listview 暂不可滚动；等待第二份间隔快照，不报告完成")
                scheduleSayHiListSnapshotInspection(350L, "NON_SCROLLABLE_BOUNDARY_CONFIRMATION", retry = false)
                return
            }
            if (sayHiTraversalState.reanchorToTopPending) {
                // Two complete non-scrollable samples prove both boundaries; the pending
                // forward-first obligation can be settled without issuing a reverse swipe.
                sayHiTraversalState.beginPendingTopReanchorAtForwardBoundary()
                if (!completeSayHiTopReanchor()) return
                // A verified non-scrollable list is already at both boundaries.
                sayHiAutonomousBrowseController.reset()
                scheduleSayHiListSnapshotInspection(350L, "REANCHOR_TOP_CONFIRMED", retry = false)
                return
            }
            if (sayHiTraversalState.hasDeferredRows) {
                if (hasRetryableSayHiDeferredRows()) {
                    host.onLog("收到招呼自主浏览暂未完成：已确认当前 listview 不可滚动，但仍有 ${sayHiTraversalState.deferredRowCount} 个用户待恢复；保留断点并等待回访，不报告完成")
                    scheduleSayHiListSnapshotInspection(2_000L, "DEFERRED_ROWS_WAIT_FOR_FRESH_LIST", retry = false)
                } else {
                    sayHiDeferredSafeEvidenceOnlyWait = true
                    host.onLog("收到招呼安全点击已耗尽[READ_ONLY_WAIT]：${sayHiTraversalState.deferredRowCount} 个用户等待新的稳定安全区域证据；不直接重试点击、不报告完成")
                    scheduleSayHiListSnapshotInspection(
                        delayMs = 30_000L,
                        reason = "DEFERRED_SAFE_TARGET_READ_ONLY_POLL",
                        retry = false
                    )
                }
                return
            }
            host.onLog("收到招呼自主浏览完成：外层 listview 连续两份完整、间隔快照均确认不可滚动，且不存在待恢复用户")
            return
        }
        if (sayHiAutonomousBrowseController.isFinished() && sayHiTraversalState.reanchorToTopPending) {
            if (sayHiTraversalState.beginPendingTopReanchorAtForwardBoundary()) {
                sayHiAutonomousBrowseController.reset()
                host.onLog("收到招呼覆盖回访[COVERAGE_REVISIT]：正向边界已确认；仅因未证明覆盖区域启动反向回访")
                scheduleSayHiListSnapshotInspection(350L, "COVERAGE_REVISIT_FORWARD_BOUNDARY", retry = false)
                return
            }
            if (!completeSayHiTopReanchor()) return
            sayHiAutonomousBrowseController.reset()
            host.onLog("收到招呼检查点恢复[TOP_REANCHORED]：新鲜边界已确认，继续原业务未处理记录")
        }
        if (sayHiAutonomousBrowseController.isFinished() && sayHiTraversalState.hasDeferredRows) {
            if (!hasRetryableSayHiDeferredRows()) {
                sayHiDeferredSafeEvidenceOnlyWait = true
                host.onLog("收到招呼安全点击已耗尽[READ_ONLY_WAIT]：保留延期行和失败证据；30秒后观察页面变化，不直接清空失败次数")
                scheduleSayHiListSnapshotInspection(
                    delayMs = 30_000L,
                    reason = "DEFERRED_SAFE_TARGET_READ_ONLY_POLL",
                    retry = false
                )
                return
            }
            when {
                sayHiTraversalState.deferredReturnToTopActive -> {
                    // The reverse sweep has reached the top candidate boundary. Begin one
                    // forward pass so previously deferred rows can be retried on fresh rows.
                    sayHiTraversalState.setDeferredReturnToTopActive(false)
                    sayHiTraversalState.setDeferredReplayStarted(true)
                    sayHiAutonomousBrowseController.reset()
                    persistSayHiTraversalCheckpoint()
                    host.onLog("收到招呼待恢复用户：反向回访已到达稳定边界；开始一次正向复核遍历")
                }
                !sayHiTraversalState.deferredReplayStarted -> {
                    sayHiTraversalState.setDeferredReturnToTopActive(true)
                    sayHiAutonomousBrowseController.reset()
                    persistSayHiTraversalCheckpoint()
                    host.onLog("收到招呼待恢复用户：首次列表边界已确认但仍有待恢复用户；启动一次反向回访，不报告完成")
                }
                else -> {
                    // A completed reverse+forward replay is not permission to abandon deferred
                    // rows. Start another bounded-rate recovery cycle; per-row attempts remain
                    // at the capped backoff stage and each row remains eligible for retry.
                    sayHiTraversalState.setDeferredReturnToTopActive(true)
                    sayHiTraversalState.setDeferredReplayStarted(false)
                    sayHiAutonomousBrowseController.reset()
                    persistSayHiTraversalCheckpoint()
                    host.onLog("收到招呼自主浏览未完成：正向复核后仍有 ${sayHiTraversalState.deferredRowCount} 个用户待恢复；保留断点并安排下一轮反向/正向回访，不报告 COMPLETE")
                    scheduleSayHiListSnapshotInspection(
                        delayMs = 5_000L,
                        reason = "DEFERRED_ROWS_NEXT_RECOVERY_CYCLE",
                        retry = false
                    )
                    return
                }
            }
        }
        val now = System.currentTimeMillis()
        if (!sayHiAutonomousBrowseController.isFinished() || hasRetryableSayHiDeferredRows()) {
            sayHiDeferredSafeEvidenceOnlyWait = false
        }
        if (!sayHiAutonomousBrowseController.shouldScroll(signature, now, list.scrollable)) {
            if (sayHiAutonomousBrowseController.isFinished()) {
                if (sayHiTraversalState.reanchorToTopPending) {
                    // shouldScroll may establish the boundary on this very snapshot.
                    // Do not report completion or clear the coverage debt before the
                    // existing boundary handler advances the traversal phase.
                    scheduleSayHiListSnapshotInspection(350L, "COVERAGE_BOUNDARY_CONFIRMED", retry = false)
                    host.onLog("收到招呼列表边界已确认：仍有覆盖回访义务；等待新鲜快照续接，不报告 COMPLETE")
                } else if (!sayHiTraversalState.hasDeferredRows) {
                    host.onLog("收到招呼自主浏览完成：连续页面内容无变化，停止继续滚动")
                } else {
                    host.onLog("收到招呼自主浏览未完成：列表边界候选已达到，但仍有 ${sayHiTraversalState.deferredRowCount} 个用户处于待恢复状态；不报告 COMPLETE，保留行键和重试记录")
                }
            }
            return
        }
        if (!host.accessibilityGateway.isWindowCurrent(tree.window)) {
            sayHiAutonomousBrowseController.onGestureCompleted(false)
            host.onLog("收到招呼自主浏览取消：执行前窗口代次已变化")
            return
        }
        // Keep the original resource-metrics geometry source for the list viewport. The gateway
        // snapshot is captured separately and must describe the same physical coordinate space.
        val metrics = host.context.resources.displayMetrics
        val coordinateMetrics = host.accessibilityGateway.displayMetrics()
        if (metrics.widthPixels != coordinateMetrics.widthPixels ||
            metrics.heightPixels != coordinateMetrics.heightPixels ||
            metrics.density != coordinateMetrics.density
        ) {
            sayHiAutonomousBrowseController.onGestureCompleted(false)
            host.onLog("收到招呼自主浏览暂停：列表几何坐标与无障碍显示快照不一致")
            return
        }
        val rawListBounds = list.bounds
        val visibleListBounds = ScreenRect(
            left = maxOf(rawListBounds.left, 0),
            top = maxOf(rawListBounds.top, 0),
            right = minOf(rawListBounds.right, metrics.widthPixels),
            bottom = minOf(rawListBounds.bottom, metrics.heightPixels)
        )
        val executionContext = host.gesturePolicy.captureContext(
            tree.window,
            coordinateMetrics.toGestureCoordinateContext()
        ) ?: run {
            sayHiAutonomousBrowseController.onGestureDeferred()
            host.onLog("收到招呼自主浏览暂缓：列表坐标上下文已变化；未派发滑动，等待重新获取列表快照")
            scheduleSayHiListSnapshotInspection(
                delayMs = 350L,
                reason = "LIST_SCROLL_COORDINATE_CONTEXT_STALE",
                retry = false
            )
            return
        }
        val scrollDirection = if (sayHiTraversalState.isReverseTraversal) VerticalSwipeDirection.DOWN else VerticalSwipeDirection.UP
        val scrollPurpose = when {
            scrollDirection == VerticalSwipeDirection.UP -> "FORWARD_UNREAD_SEARCH"
            sayHiTraversalState.reanchorToTopPending -> "TOP_REANCHOR"
            else -> "DEFERRED_ROW_REVISIT"
        }
        // The immutable request direction/purpose also drives every submission and
        // terminal log; a later traversal-state change cannot rewrite this evidence.
        val scrollEvidence = "direction=$scrollDirection;purpose=$scrollPurpose"
        val request = GestureIntentRequest(
            id = "momo-sayhi-list-scroll-${System.nanoTime()}",
            intent = GestureIntent.VerticalSwipe(
                viewport = visibleListBounds,
                direction = scrollDirection,
                durationMs = 520L
            ),
            description = "陌陌收到招呼列表安全滑动；$scrollEvidence",
            executionContext = executionContext
        )
        if (!sayHiListSnapshotRecoveryPolicy.tryBeginGesture(SystemClock.elapsedRealtime())) {
            // The list gate refused before dispatch; this is a deferral, not a failed platform
            // gesture. Keep the browse failure budget untouched and retry after the gate clears.
            sayHiAutonomousBrowseController.onGestureDeferred()
            val settleRemainingMs = sayHiListSnapshotRecoveryPolicy.remainingSettleMs(
                SystemClock.elapsedRealtime()
            ).coerceAtLeast(200L)
            host.onLog("收到招呼自主浏览暂缓：节点树读取或手势稳定窗口仍占用；等待=${settleRemainingMs}ms")
            scheduleSayHiListSnapshotInspection(
                delayMs = settleRemainingMs,
                reason = "SNAPSHOT_OR_SETTLE_GATE_BUSY",
                retry = false
            )
            return
        }
        sayHiNonSearchGestureInFlight = true
        val callbackGeneration = sayHiRunGenerationGuard.capture()
        val receipt = GestureTerminalReceipt(request.id) {
            sayHiRunGenerationGuard.isCurrent(callbackGeneration) && sayHiNonSearchGestureInFlight
        }
        val submission = try {
            host.gesturePolicy.execute(request, GestureExecutionListener { result ->
                if (!receipt.claimResult(result)) return@GestureExecutionListener
                sayHiNonSearchGestureInFlight = false
                if (result.status == GestureExecutionStatus.DEFERRED) {
                    sayHiAutonomousBrowseController.onGestureDeferred()
                    sayHiListSnapshotRecoveryPolicy.onGestureDeferred()
                    host.onLog("收到招呼自主浏览[DEFERRED]：$scrollEvidence；平台未派发滑动；不记失败、不开启布局静默期，重新获取列表快照")
                    scheduleSayHiListSnapshotInspection(
                        delayMs = 500L,
                        reason = "LIST_SCROLL_CALLBACK_DEFERRED",
                        retry = false
                    )
                } else {
                    val completed = result.status == GestureExecutionStatus.COMPLETED
                    sayHiAutonomousBrowseController.onGestureCompleted(completed)
                    val settleDelayMs = sayHiListSnapshotRecoveryPolicy.onGestureFinished(
                        SystemClock.elapsedRealtime()
                    )
                    host.onLog(
                        if (completed) "收到招呼自主浏览：外层 listview 滑动手势完成；$scrollEvidence；等待=${settleDelayMs}ms 后采集快照"
                        else "收到招呼自主浏览：协调器手势未完成；$scrollEvidence；status=${result.status}；reason=${result.reason}"
                    )
                    scheduleSayHiListSnapshotInspection(
                        delayMs = settleDelayMs,
                        reason = "GESTURE_TERMINAL_${result.status}",
                        retry = false
                    )
                }
            })
        } catch (failure: Throwable) {
            if (!receipt.claimSubmission(GestureSubmission.REJECTED)) return
            sayHiNonSearchGestureInFlight = false
            sayHiAutonomousBrowseController.onGestureCompleted(false)
            val settleDelayMs = sayHiListSnapshotRecoveryPolicy.onGestureFinished(
                SystemClock.elapsedRealtime()
            )
            host.onLog(
                "收到招呼自主浏览：手势协调器抛出异常；$scrollEvidence；type=${failure.javaClass.simpleName}；" +
                    "释放手势状态并等待=${settleDelayMs}ms 后重新采集"
            )
            scheduleSayHiListSnapshotInspection(
                delayMs = settleDelayMs,
                reason = "GESTURE_EXECUTION_EXCEPTION",
                retry = false
            )
            return
        }
        if (submission != GestureSubmission.ACCEPTED && !receipt.claimSubmission(submission)) return
        if (submission == GestureSubmission.DEFERRED_NOT_READY) {
            sayHiNonSearchGestureInFlight = false
            sayHiAutonomousBrowseController.onGestureDeferred()
            sayHiListSnapshotRecoveryPolicy.onGestureDeferred()
            scheduleSayHiListSnapshotInspection(
                delayMs = 500L,
                reason = "LIST_SCROLL_DEFERRED_NOT_READY",
                retry = false
            )
            host.onLog("收到招呼自主浏览[DEFERRED_NOT_READY]：$scrollEvidence；弹窗/窗口准入暂未放行；未派发滑动、不计失败、不消耗滚动机会；等待新快照")
        } else if (submission != GestureSubmission.ACCEPTED) {
            sayHiNonSearchGestureInFlight = false
            sayHiAutonomousBrowseController.onGestureCompleted(false)
            val settleDelayMs = sayHiListSnapshotRecoveryPolicy.onGestureFinished(
                SystemClock.elapsedRealtime()
            )
            scheduleSayHiListSnapshotInspection(
                delayMs = settleDelayMs,
                reason = "GESTURE_SUBMISSION_REJECTED",
                retry = false
            )
            host.onLog("收到招呼自主浏览：统一手势协调器拒绝外层 listview 滑动手势；$scrollEvidence")
        } else {
            host.onLog("收到招呼自主浏览：已向外层 listview 提交滑动；$scrollEvidence；不触碰用户行及资料卡按钮")
        }
    }

    /**
     * Enters/refreshes the Momo message work area through the exact navigation resource ID.
     * The target is reacquired twice and dispatched only through the unified gesture executor.
     */
    internal fun resetReceivedGreetingsRunState(reason: String) {
        receivedGreetingsEntryPositionMemory.endRun()
        val newGeneration = sayHiRunGenerationGuard.invalidatePreviousRun()
        resetCompletionBack()
        val previousStage = sayHiReadOnlyStage.name
        val previousGestureInFlight = sayHiGestureInFlight
        val previousEntrySearchInFlight = receivedGreetingsEntrySearchGestureInFlight

        resetSayHiListSnapshotState()
        sayHiNavigationFlowController.reset()
        sayHiAutonomousBrowseController.reset()
        resetReceivedGreetingsEntrySearch(resetRun = true)
        clearSayHiSelectedGreeting()
        resetSayHiRowTapTransaction()
        sayHiRestoredReturnConfirmation.reset()
        sayHiTraversalState.resetFilterSkips()
        sayHiFilterSettingsUnavailableLogged = false

        sayHiNonSearchGestureInFlight = false
        sayHiDeferredSafeEvidenceOnlyWait = false
        sayHiStableCandidateKey = ""
        sayHiStableCandidateTarget = null
        sayHiStableCandidateWindow = null
        sayHiPendingVerifiedReturnRow = null
        sayHiPendingNoSendReturnRow = null
        synchronized(this) {
            sayHiTraversalState.clearRunReturnReceipts()
        }

        sayHiNavigationFlowController.resetEntryNavigationRuntime()
        lastSayHiInspectionSignature = ""
        lastSayHiInspectionAtMs = 0L
        host.resetMomoNavigationEvidence()

        host.onLog(
            "收到招呼运行时状态清理[$reason]：" +
                "generation=$newGeneration;previousStage=$previousStage;" +
                "previousGestureInFlight=$previousGestureInFlight;" +
                "previousEntrySearchInFlight=$previousEntrySearchInFlight;" +
                "checkpointPreserved=true;sendJournalPreserved=true"
        )
    }

    internal fun resetReceivedGreetingsProfileCapture() {
        synchronized(host.identityCaptureLock()) {
            greetingProfile.resetProfileCapture()
        }
    }


}
