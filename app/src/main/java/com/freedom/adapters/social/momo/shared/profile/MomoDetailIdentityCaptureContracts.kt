package com.freedom.adapters.social.momo.shared.profile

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

internal enum class InboxIdentityCaptureStage {
    AVATAR_TAP_PENDING,
    WAITING_PROFILE,
    WAITING_LIST_RETURN
}

/**
 * Exact, short-lived row evidence used only to bind a profile ID back to the row that opened
 * it. A nickname by itself is deliberately insufficient to restore the association.
 */
internal sealed interface InboxIdentityAnchor {
    val displayName: String
    val taskId: String get() = "AI_REPLY_PRIVATE_MESSAGES"
    fun opaqueKey(): String
    fun matches(candidate: ChatListCandidateSnapshot): Boolean = false
}

internal data class ObservedDetailIdentityAnchor(
    override val displayName: String,
    val sourceWindow: WindowRef,
    val runGeneration: Long,
    val visitToken: String,
    override val taskId: String = "AI_REPLY_PRIVATE_MESSAGES"
) : InboxIdentityAnchor {
    override fun opaqueKey(): String = listOf(
        if (taskId == "AI_REPLY_RECEIVED_GREETINGS") "GREETING_DETAIL" else "OBSERVED_DETAIL",
        sourceWindow.packageName, sourceWindow.windowId,
        sourceWindow.generation, runGeneration, visitToken
    ).joinToString("|").let(::sha256IdentityAnchor)

    override fun toString(): String = "ObservedDetailIdentityAnchor(anchor=[REDACTED])"
}

internal data class InboxIdentityRowAnchor(
    val rowIndex: Int,
    val rowPath: List<Int>,
    override val displayName: String,
    val rowBounds: ScreenRect
) : InboxIdentityAnchor {
    override fun matches(candidate: ChatListCandidateSnapshot): Boolean =
        candidate.selectionClass == "PRIVATE_CHAT" &&
            candidate.rowIndex == rowIndex &&
            candidate.rowTarget.path.childIndices == rowPath &&
            normalizeIdentityDisplayName(candidate.nameText) == normalizeIdentityDisplayName(displayName) &&
            candidate.rowBounds == rowBounds

    override fun opaqueKey(): String = listOf(
        rowIndex,
        rowPath.joinToString("."),
        normalizeIdentityDisplayName(displayName),
        rowBounds.left, rowBounds.top, rowBounds.right, rowBounds.bottom
    ).joinToString("|").let(::sha256IdentityAnchor)
}

internal class PendingInboxIdentityCapture(
    val anchor: InboxIdentityAnchor,
    stage: InboxIdentityCaptureStage,
    lastTransitionAtMs: Long,
    profileBackTimeoutMs: Long
) : MomoProfileCapture(profileBackTimeoutMs) {
    @Volatile var stage: InboxIdentityCaptureStage = stage
    @Volatile var lastTransitionAtMs: Long = lastTransitionAtMs
    @Volatile var platformUserId: String? = null
    @Volatile var profileIdentityConflict: Boolean = false
    /** Set only after the unique platform ID has been read in the current transaction. */
    @Volatile var profileEntryVerified: Boolean = false
}
