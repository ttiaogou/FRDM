package com.freedom.adapters.social.momo

import com.freedom.adapters.social.momo.shared.profile.MomoInboxIdentityCaptureState
import com.freedom.adapters.social.momo.shared.profile.PendingInboxIdentityCapture
import com.freedom.adapters.social.momo.shared.profile.InboxIdentityAnchor
import com.freedom.adapters.social.momo.shared.profile.InboxIdentityCaptureStage
import com.freedom.adapters.social.momo.shared.profile.InboxIdentityRowAnchor
import com.freedom.adapters.social.momo.shared.profile.ObservedDetailIdentityAnchor

import com.freedom.adapters.social.momo.shared.profile.canTransitionTo

import com.freedom.adapters.social.momo.shared.profile.MomoAvatarClickFailureReason

import com.freedom.adapters.social.momo.shared.profile.MomoAvatarClickTransactionState

import com.freedom.adapters.social.momo.shared.profile.MomoProfileCapture

import com.freedom.adapters.social.momo.shared.popup.MomoPopupInspector

import com.freedom.adapters.social.momo.shared.popup.MomoPopupSafetyRetryPolicy

import com.freedom.adapters.social.momo.shared.profile.isTerminalFailure

import com.freedom.adapters.social.momo.shared.profile.MomoIdentityAnchorPolicy

import com.freedom.adapters.social.momo.shared.profile.MomoIdentityVerificationResult
import com.freedom.adapters.social.momo.shared.profile.classifyMomoIdentityVerification
import com.freedom.adapters.social.momo.shared.profile.MomoPlatformIdentityParser
import com.freedom.adapters.social.momo.shared.profile.MomoPlatformIdentityReadout
import com.freedom.adapters.social.momo.shared.profile.MomoPlatformIdentityStatus
import com.freedom.adapters.social.momo.shared.profile.MomoProfileDeferredRetryGate
import com.freedom.adapters.social.momo.shared.profile.ProfileScrollOutcome

import com.freedom.adapters.social.momo.shared.navigation.MomoCompletionBackRetryGate
import com.freedom.adapters.social.momo.shared.navigation.MomoNavigationController
import com.freedom.adapters.social.momo.shared.navigation.MomoReturnStabilityConfirmationPolicy
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsReturnTargetPolicy
import com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsCardDeckFacts
import com.freedom.adapters.accessibility.android.AndroidActiveWindowRootAccess
import com.freedom.adapters.accessibility.android.AndroidDialogWindowObservation
import com.freedom.core.accessibility.api.AccessibilityGateway
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.gesture.api.GestureApi

import android.content.Context
import com.freedom.adapters.accessibility.android.AndroidScreenshotCapture
import com.freedom.application.ports.GestureSettingsRepository
import com.freedom.application.ports.OcrReviewRepository
import com.freedom.application.ports.RunDiagnosticsPort
import com.freedom.core.logging.BusinessCycleOrigin
import com.freedom.application.ports.SessionSampleArchivePort
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.features.conversation.domain.contact.ContactIdentityManager
import com.freedom.features.conversation.ports.ConversationRepository
import com.freedom.features.aireply.application.message.ChatMessageParser
import com.freedom.features.aireply.ports.MomoSayHiTraversalCheckpointRepository
import java.util.concurrent.atomic.AtomicLong
import com.freedom.adapters.social.momo.shared.profile.MomoIdentityAnchorPolicy.sha256IdentityAnchor
import com.freedom.adapters.social.momo.shared.profile.MomoIdentityAnchorPolicy.normalizeIdentityDisplayName
import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.ActionDispatchFact
import com.freedom.core.accessibility.events.SelfNavigationTransition
import com.freedom.core.runtime.TaskLease
import com.freedom.features.shared.personalvisit.NearbyAction
import com.freedom.features.shared.personalvisit.NearbyActionKind
import com.freedom.features.shared.personalvisit.NearbyObservation
import com.freedom.features.shared.personalvisit.NearbyPage
import com.freedom.features.shared.personalvisit.PersonalDynamicVisit
import kotlin.random.Random
import com.freedom.features.aireply.ports.ChatListCandidateSnapshot
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ContactIdentityCaptureOutcome
import com.freedom.features.aireply.ports.ContactIdentityCaptureRequestResult
import com.freedom.features.conversation.domain.contact.ContactIdentityObservation
import com.freedom.features.conversation.domain.contact.ContactRowIdentity

/** Momo browse/navigation/page-inspection implementation group. */
internal class MomoBrowseAdapterComponents(
    context: Context,
    dp: (Int) -> Int,
    rootAccess: AndroidActiveWindowRootAccess,
    accessibilityGateway: AccessibilityGateway,
    gesturePolicy: GestureApi,
    freshSnapshot: (WindowRef) -> AccessibilityTreeSnapshot?,
    targetPackage: String,
    latestDialogWindowObservation: () -> AndroidDialogWindowObservation?,
    onLog: (String) -> Unit,
    gestureSettingsRepository: GestureSettingsRepository,
    pageConfig: MomoPageInspector.Config,
    navigationConfig: MomoNavigationController.Config,
    popupMaxScanNodes: Int,
    popupSafetyMaxIncompleteAttempts: Int,
    feedGestureConfig: MomoFeedGestureController.Config
) {
    val pageInspector = MomoPageInspector(context, dp, pageConfig)
    val pageIdentityMemory = MomoPageIdentityMemory(maxRetentionMs = 6_000L)
    val navigationController = MomoNavigationController(
        context = context,
        dp = dp,
        config = navigationConfig,
        accessibilityGateway = accessibilityGateway,
        gesturePolicy = gesturePolicy,
        freshSnapshot = freshSnapshot,
        resolveReturnSlot = { source, window ->
            when (source) {
                MomoNavigationController.ReturnSource.DETAIL,
                MomoNavigationController.ReturnSource.LOCATION -> rootAccess.withActiveTargetRoot { root, actual ->
                    if (actual != window) return@withActiveTargetRoot null
                    if (source == MomoNavigationController.ReturnSource.DETAIL)
                        pageInspector.inspectDetailReturnSlot(root)
                    else pageInspector.inspectLocationReturnSlot(root)
                }
                else -> null
            }
        },
        greetingReturnMatcher = MomoReceivedGreetingsReturnTargetPolicy::matches
    )
    val popupInspector = MomoPopupInspector(
        context = context,
        maxScanNodes = popupMaxScanNodes,
        findClickableAncestor = navigationController::findClickableAncestor,
        rootAccess = rootAccess,
        accessibilityGateway = accessibilityGateway,
        targetPackage = targetPackage,
        latestDialogWindowObservation = latestDialogWindowObservation,
        expectedContentFacts = MomoReceivedGreetingsCardDeckFacts::classify
    )
    val popupSafetyRetryPolicy = MomoPopupSafetyRetryPolicy(
        maxIncompleteAttemptsPerWindow = popupSafetyMaxIncompleteAttempts
    )
    val feedGestureController = MomoFeedGestureController(
        context = context,
        pageInspector = pageInspector,
        onLog = onLog,
        config = feedGestureConfig,
        gestureSettingsRepository = gestureSettingsRepository
    )
}

/** Chat-page and session-list inspection helpers; no workflow/session state is stored here. */
internal class MomoChatAdapterComponents(
    chatMaxPageInspectionNodes: Int,
    chatMaxRegionInspectionNodes: Int
) {
    val pageInspector = MomoChatPageInspector(
        chatMaxPageInspectionNodes,
        chatMaxRegionInspectionNodes
    )
    val nodeTreeDiagnosticInspector = MomoChatNodeTreeDiagnosticInspector()
    val listSessionExtractor = MomoChatListSessionExtractor()
}

/** Message parsing and OCR execution components. OCR remains lazy until a batch needs it. */
internal class MomoMessageAdapterComponents(
    context: Context,
    rootAccess: AndroidActiveWindowRootAccess,
    targetPackage: String,
    screenshotCapture: AndroidScreenshotCapture?,
    sampleStore: MomoChatSessionSampleStore,
    ocrReviewRepository: OcrReviewRepository,
    onLog: (String) -> Unit,
    onEvidence: (String, String, String, String?, Long) -> Unit = { _, _, _, _, _ -> },
    diagnostics: RunDiagnosticsPort? = null,
    onScopedLog: (BusinessCycleOrigin?, String) -> Unit = { _, message -> onLog(message) }
) {
    val reader = MomoChatMessageReader(
        rootAccess = rootAccess,
        targetPackage = targetPackage,
        parser = ChatMessageParser()
    )
    val ocrProcessorDelegate = lazy(LazyThreadSafetyMode.NONE) {
        MomoChatMessageOcrProcessor(
            context,
            screenshotCapture,
            sampleStore,
            ocrReviewRepository,
            onLog,
            onEvidence,
            diagnostics,
            onScopedLog
        )
    }
    val ocrProcessor by ocrProcessorDelegate
}

/** Session persistence and identity helpers, composed by the Momo adapter facade. */
internal class MomoSessionAdapterComponents(
    context: Context,
    diagnostics: RunDiagnosticsPort,
    conversationRepository: ConversationRepository,
    sayHiTraversalCheckpointRepository: MomoSayHiTraversalCheckpointRepository,
    sampleArchivePort: SessionSampleArchivePort
) {
    val contactIdentityManager = ContactIdentityManager(conversationRepository)
    val inboxIdentity = MomoInboxIdentityCaptureState(contactIdentityManager)
    val chatListSnapshotSequence = AtomicLong(0L)
    val sampleStore = MomoChatSessionSampleStore(context, diagnostics, sampleArchivePort)
    val sayHiTraversalCheckpointStore = MomoSayHiTraversalCheckpointStore(
        sayHiTraversalCheckpointRepository
    )
}

/** Final page-readiness composition; all mutable SayHi state remains owned by the adapter flow. */
internal class MomoPageInspectionComponents(
    browse: MomoBrowseAdapterComponents,
    chat: MomoChatAdapterComponents,
    sayHiAccessibilityInspector: MomoSayHiAccessibilityInspector,
    rootAccess: AndroidActiveWindowRootAccess,
    targetPackage: String,
    dp: (Int) -> Int,
    onLog: (String) -> Unit,
    latestDialogWindowObservation: () -> AndroidDialogWindowObservation?,
    isSayHiProfileScrollPending: (Int) -> Boolean,
    sayHiProfileScrollWindowId: () -> Int
) {
    val gestureReadinessInspector = MomoGesturePageReadinessInspector(
        rootAccess = rootAccess,
        targetPackage = targetPackage,
        dp = dp,
        onLog = onLog,
        popupInspector = browse.popupInspector,
        popupSafetyRetryPolicy = browse.popupSafetyRetryPolicy,
        latestDialogWindowObservation = latestDialogWindowObservation,
        pageInspector = browse.pageInspector,
        chatPageInspector = chat.pageInspector,
        sayHiAccessibilityInspector = sayHiAccessibilityInspector,
        isSayHiProfileScrollPending = isSayHiProfileScrollPending,
        sayHiProfileScrollWindowId = sayHiProfileScrollWindowId
    )
}
