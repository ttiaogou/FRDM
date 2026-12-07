package com.freedom.adapters.social.momo.receivedgreetings

import android.content.Context
import com.freedom.adapters.accessibility.android.AndroidActiveWindowRootAccess
import com.freedom.adapters.accessibility.android.AndroidDialogWindowObservation
import com.freedom.adapters.social.momo.MomoChatPageInspection
import com.freedom.adapters.social.momo.shared.navigation.MomoNavigationController
import com.freedom.adapters.social.momo.shared.navigation.MomoNavigationEvidenceInspector
import com.freedom.adapters.social.momo.shared.profile.MomoIdentityProfileTransaction
import com.freedom.adapters.social.momo.shared.profile.InboxIdentityAnchor
import com.freedom.adapters.social.momo.shared.profile.MomoProfileCapture
import com.freedom.adapters.social.momo.shared.profile.PendingInboxIdentityCapture
import com.freedom.adapters.social.momo.shared.profile.MomoIdentityVerificationResult
import com.freedom.adapters.social.momo.shared.profile.ProfileScrollOutcome
import com.freedom.adapters.social.momo.shared.sample.MomoSampleStorePort
import com.freedom.application.ports.RunDiagnosticsPort
import com.freedom.core.accessibility.api.AccessibilityGateway
import com.freedom.core.accessibility.api.GlobalActionEvidence
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.TreeInspectionRequest
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.logging.NodeTreeCapturePriority
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TargetAppReadinessSnapshot
import com.freedom.core.runtime.TaskLease
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ContactIdentityCaptureRequestResult
import com.freedom.features.aireply.ports.ContactIdentityCaptureOutcome
import com.freedom.features.conversation.domain.contact.ContactRowIdentity
import com.freedom.adapters.social.momo.shared.profile.MomoIdentityProfileTransaction.IdentityProfileReadStep
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRepository
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnRepository
import com.freedom.features.shared.personalvisit.NearbyObservation
import com.freedom.gesture.api.GestureApi
import com.freedom.features.aireply.policy.ConversationFilterSettings

/** Exact platform operations consumed by the greeting workflow; it cannot reach the full adapter. */
internal interface MomoReceivedGreetingsWorkflowHost {
    val context: Context
    val rootAccess: AndroidActiveWindowRootAccess
    val accessibilityGateway: AccessibilityGateway
    val scheduleReadOnlyObservation: (Long, () -> Unit) -> ScheduledTask
    val targetPackage: String
    val activityClass: () -> String
    val onLog: (String) -> Unit
    val gesturePolicy: GestureApi
    val latestDialogWindowObservation: () -> AndroidDialogWindowObservation?
    val diagnostics: RunDiagnosticsPort
    val sayHiTraversalCheckpointRepository: MomoSayHiTraversalCheckpointRepository
    val receivedGreetingsSendReturnRepository: ReceivedGreetingsSendReturnRepository
    val inspectReceivedGreetingsReadiness: () -> TargetAppReadinessSnapshot
    val conversationFilterSettings: () -> ConversationFilterSettings
    val isAiReplyUiOperationOwned: () -> Boolean
    val isBoundAiReplyUiOperationOwned: (TaskLease?) -> Boolean
    val captureOcrTaskLease: () -> TaskLease?
    val receivedGreetingsSampleStore: MomoSampleStorePort
    val navigationEvidenceInspector: MomoNavigationEvidenceInspector
    fun recordMomoNavigationEvidence(tree: AccessibilityTreeSnapshot)
    fun resetMomoNavigationEvidence()

    fun observeNearbyPage(): NearbyObservation?
    fun currentAiPersonalVisit(taskId: String? = null): MomoProfileCapture.PersonalVisit?
    fun inspectCurrentChatDetailFingerprint(expectedTitle: String? = null): Pair<WindowRef, MomoChatPageInspection>?
    fun submitChatActivityReturn(
        reason: String,
        expectedWindow: WindowRef? = null,
        commandId: String,
        ownerCurrent: () -> Boolean,
        sourceCurrent: () -> Boolean,
        onResult: (WindowRef?, GlobalActionEvidence) -> Unit
    )
    fun requestContactIdentityCapture(anchor: InboxIdentityAnchor): ContactIdentityCaptureRequestResult
    fun inspectChatPage(): ChatPageSnapshot
    fun resolveSessionListSwipeViewport(snapshot: ChatPageSnapshot): ScreenRect?
    fun inspectGreetingChatRoot(
        root: android.view.accessibility.AccessibilityNodeInfo,
        targetPackage: String,
        activityClass: String
    ): MomoChatPageInspection
    fun recordGreetingNodeTree(snapshot: AccessibilityTreeSnapshot, priority: NodeTreeCapturePriority): Boolean
    fun greetingIdentityCaptureLock(): Any
    fun pendingInboxIdentityCapture(): PendingInboxIdentityCapture?
    fun resolveCapturedProfileIdentity(
        snapshotId: String, displayName: String, platformUserId: String?, anchorKey: String,
        taskId: String, onLog: (String) -> Unit
    ): ContactRowIdentity?
    fun hasObservedIdentityCapture(key: String): Boolean
    fun hasObservedIdentityReturn(key: String): Boolean
    fun observeContactIdentityCapture(
        anchor: InboxIdentityAnchor,
        requestCapture: () -> ContactIdentityCaptureRequestResult,
        onLog: (String) -> Unit
    ): ContactIdentityCaptureOutcome
    fun consumeObservedIdentityReturn(key: String): Boolean
    fun cancelObservedIdentityCapture(key: String)
    fun isProfileSurfacePresent(): Boolean
    fun retireIdentityProfileScroll(capture: MomoProfileCapture, taskId: String, onRetired: () -> Unit)
    fun executeIdentityGesture(
        request: GestureIntentRequest,
        isCurrent: () -> Boolean,
        onOutcome: (ProfileScrollOutcome, String, Boolean, Boolean) -> Unit
    )
    fun recordIdentityAvatarResult(
        taskId: String, request: GestureIntentRequest, outcome: ProfileScrollOutcome,
        reason: String, dispatched: Boolean
    )
    fun recordIdentityProfileReturn(
        taskId: String, anchorKey: String, window: WindowRef,
        verification: MomoIdentityVerificationResult, reason: String, next: String
    )
    fun advanceIdentityProfileCapture(
        capture: MomoProfileCapture, taskId: String, ageMs: Long, scan: TreeInspectionRequest,
        finishUnavailableScan: Boolean, commandPrefix: String, description: String,
        isReadCurrent: () -> Boolean, isScrollCurrent: () -> Boolean,
        onProfileObserved: (AccessibilityTreeSnapshot) -> Unit = {},
        onScrollReserved: () -> Unit, onScrollSettled: () -> Unit
    ): IdentityProfileReadStep
    fun advanceAiPersonalVisit(capture: MomoProfileCapture, ownerCurrent: () -> Boolean, onBackAccepted: () -> Unit): Boolean
    fun submitVerifiedProfileBackNavigation(
        capture: MomoProfileCapture,
        ownerCurrent: () -> Boolean,
        onResult: (MomoIdentityProfileTransaction.ProfileBackInspection) -> Unit
    ): Boolean
    fun findGreetingPageReturnTarget(window: WindowRef): MomoNavigationController.ReturnTarget?
    fun submitGreetingPageReturn(
        target: MomoNavigationController.ReturnTarget,
        commandId: String,
        ownerCurrent: () -> Boolean,
        sourceCurrent: () -> Boolean,
        onResult: (com.freedom.core.accessibility.api.ActionDispatchFact) -> Unit
    ): GestureSubmission
}
