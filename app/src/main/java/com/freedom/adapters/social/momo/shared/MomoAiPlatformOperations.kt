package com.freedom.adapters.social.momo.shared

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
import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.adapters.social.momo.shared.profile.ObservedDetailIdentityAnchor
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.TreeInspectionRequest
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.logging.NodeTreeCapturePriority
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskLease
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ContactIdentityCaptureRequestResult
import com.freedom.features.aireply.ports.ContactIdentityCaptureOutcome
import com.freedom.features.conversation.domain.contact.ContactRowIdentity
import com.freedom.adapters.social.momo.shared.profile.MomoIdentityProfileTransaction.IdentityProfileReadStep
import com.freedom.features.shared.personalvisit.NearbyObservation
import com.freedom.gesture.api.GestureApi
import com.freedom.features.aireply.policy.ConversationFilterSettings

/** Existing platform operations shared by AI tasks; exposes neither business state nor a whole adapter. */
internal interface MomoAiPlatformOperations {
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
    val conversationFilterSettings: () -> ConversationFilterSettings
    val isAiReplyUiOperationOwned: () -> Boolean
    val isBoundAiReplyUiOperationOwned: (TaskLease?) -> Boolean
    val captureOcrTaskLease: () -> TaskLease?
    val sampleStore: MomoSampleStorePort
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
    fun inspectChatRoot(
        root: android.view.accessibility.AccessibilityNodeInfo,
        targetPackage: String,
        activityClass: String
    ): MomoChatPageInspection
    fun recordNodeTree(snapshot: AccessibilityTreeSnapshot, priority: NodeTreeCapturePriority): Boolean
    fun identityCaptureLock(): Any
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
    fun findPageReturnTarget(source: MomoNavigationController.ReturnSource, window: WindowRef): MomoNavigationController.ReturnTarget?
    fun submitPageReturn(
        target: MomoNavigationController.ReturnTarget,
        commandId: String,
        ownerCurrent: () -> Boolean,
        sourceCurrent: () -> Boolean,
        onResult: (com.freedom.core.accessibility.api.ActionDispatchFact) -> Unit
    ): GestureSubmission
}

/** Evidence of one exact current card target; not a lease or an execution permit. */
internal data class MomoTaskCardEvidence(val window: WindowRef, val commandConfirmed: Boolean)

/** Optional business-owned platform callbacks. All state and decisions stay in the registered task. */
internal interface MomoAiTaskPlatformHooks {
    fun isProfileScrollPending(windowId: Int): Boolean
    fun profileScrollWindowId(): Int?
    fun inspectCardEvidence(currentActivity: String, rootWindowId: Int, window: WindowRef?, commandId: String?): MomoTaskCardEvidence?
    fun ownsObservedCardWindow(window: WindowRef): Boolean
    fun hasPendingIdentityNavigation(): Boolean
    fun identityChildCurrent(anchor: InboxIdentityAnchor): Boolean
    fun matchesIdentityHeader(anchor: ObservedDetailIdentityAnchor, title: String?): Boolean
    fun personalVisit(lease: TaskLease): MomoProfileCapture.PersonalVisit?
    fun finishIdentityRecheck()
    fun bypassGenericChatInspection(isListSurface: Boolean): Boolean
    fun observeChatPage(snapshot: ChatPageSnapshot)
    fun hasPendingGesture(): Boolean
    fun hasGestureInFlight(): Boolean
    fun resetRunState(reason: String)
    fun resetProfileCapture()
    fun beginRunPositionMemory()
    /** Consumes normalized evidence from the existing runtime; never a system callback. */
    fun consumeTaskAccessibilityEvidence(event: AccessibilityEventEnvelope)
    fun currentRowKeyHash(): String?
    fun currentIdentityStatus(): String?
}
