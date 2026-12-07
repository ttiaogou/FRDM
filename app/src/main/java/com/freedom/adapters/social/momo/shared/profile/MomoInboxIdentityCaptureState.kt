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

/** Sole run-local owner of avatar/profile capture state for private chats and greetings.
 * Source selection, original-return proof, task leases and business continuation stay with
 * their existing callers. Each visit has its own state; neither visit may borrow the other ID.
 */
internal class MomoInboxIdentityCaptureState(
    private val contactIdentityManager: ContactIdentityManager
) {
    val inboxIdentityCaptureLock = Any()

    /** Shared visit state, not a second scheduler, lease owner or business state machine. */

    private var greetingProfile: MomoProfileCapture? = null

    /** Preserve the greeting flow's existing return timeout, not the private-chat timeout. */
    fun greetingProfileCapture(profileBackTimeoutMs: Long): MomoProfileCapture = synchronized(inboxIdentityCaptureLock) {
        greetingProfile ?: MomoProfileCapture(profileBackTimeoutMs).also { greetingProfile = it }
    }

    /** Both sources use the same resolver; the caller decides when original-return proof permits
     * publishing the result. No raw platform ID or display name is logged here. */
    fun resolveCapturedProfileIdentity(snapshotId: String, displayName: String, platformUserId: String?,
                                       anchorKey: String, taskId: String, onLog: (String) -> Unit): ContactRowIdentity? {
        if (platformUserId.isNullOrBlank()) return null
        return runCatching {
            contactIdentityManager.resolveSnapshot(
                snapshotId = snapshotId,
                observations = listOf(ContactIdentityObservation(
                    displayName = displayName, isPrivateChat = true, platformUserId = platformUserId
                )),
                observedAtMillis = System.currentTimeMillis()
            ).singleOrNull()
        }.onFailure {
            onLog("IDENTITY_RESOLUTION_RETRYABLE task=$taskId;exception=${it.javaClass.simpleName};anchorHash=${anchorKey.take(12)}")
        }.getOrNull()
    }
    @Volatile var pendingInboxIdentityCapture: PendingInboxIdentityCapture? = null
    /** Original row's one-shot navigation receipt, independent of the identity result. */
    private var identityReturnReinspectionKey: String? = null
    var observedDetailIdentityReturnKey: String? = null
    @Volatile var lastConfirmedChatDetailSnapshot: ChatPageSnapshot? = null
    val failedInboxIdentityCaptureKeys = LinkedHashSet<String>()
    val loggedInboxIdentityFailureKeys = LinkedHashSet<String>()
    /** Run-scoped row-anchor cache; never persists a display-name-to-ID mapping across runs. */
    val verifiedInboxIdentityByAnchor = LinkedHashMap<String, String>()
    val completedInboxIdentityOutcomes = LinkedHashMap<String, ContactIdentityCaptureOutcome>()

    fun resetForRun() {
        synchronized(inboxIdentityCaptureLock) {
            pendingInboxIdentityCapture?.resetProfileCapture()
            pendingInboxIdentityCapture = null
            greetingProfile?.resetProfileCapture()
            identityReturnReinspectionKey = null
            observedDetailIdentityReturnKey = null
            lastConfirmedChatDetailSnapshot = null
            failedInboxIdentityCaptureKeys.clear()
            loggedInboxIdentityFailureKeys.clear()
            verifiedInboxIdentityByAnchor.clear()
            completedInboxIdentityOutcomes.clear()
        }
    }

    fun consumeIdentityReturnReinspectionRequest(anchorKey: String? = null): Boolean =
        synchronized(inboxIdentityCaptureLock) {
            val receipt = identityReturnReinspectionKey
            if (receipt == null || (anchorKey != null && receipt != anchorKey)) false
            else {
                identityReturnReinspectionKey = null
                true
            }
        }

    /** Retryable failures must not leave a terminal outcome for the next observation. */
    private fun clearRetryableInboxIdentityState(anchorKey: String) {
        completedInboxIdentityOutcomes.remove(anchorKey)
        failedInboxIdentityCaptureKeys.remove(anchorKey)
        verifiedInboxIdentityByAnchor.remove(anchorKey)
    }

    fun onIdentityVerificationLog(onLog: (String) -> Unit, result: MomoIdentityVerificationResult, reason: String, cacheWrite: Boolean, nextAction: String, anchorKey: String) {
        onLog("IDENTITY_VERIFICATION result=${result.name}；reason=$reason；cacheWrite=$cacheWrite；nextAction=$nextAction；anchorHash=${anchorKey.take(12)}")
    }

    fun completePendingInboxIdentityBinding(
        pending: PendingInboxIdentityCapture,
        identityVerified: Boolean,
        onLog: (String) -> Unit,
        returnedToOriginalChat: Boolean = false
    ): MomoIdentityVerificationResult? = synchronized(inboxIdentityCaptureLock) {
        if (pendingInboxIdentityCapture !== pending) return@synchronized null
        val anchorKey = pending.anchor.opaqueKey()
        val identity = if (identityVerified && !pending.platformUserId.isNullOrBlank()) {
            resolveCapturedProfileIdentity(
                snapshotId = "inbox-identity-${System.nanoTime()}",
                displayName = pending.anchor.displayName,
                platformUserId = pending.platformUserId,
                anchorKey = anchorKey,
                taskId = pending.anchor.taskId,
                onLog = onLog
            )
        } else null
        val result = classifyMomoIdentityVerification(
            confidence = identity?.confidence,
            contactId = identity?.contactId,
            explicitIdentityConflict = returnedToOriginalChat && pending.profileIdentityConflict
        )
        when (result) {
            MomoIdentityVerificationResult.IDENTITY_VERIFIED -> {
                failedInboxIdentityCaptureKeys.remove(anchorKey)
                if (pending.anchor is InboxIdentityRowAnchor) {
                    verifiedInboxIdentityByAnchor[anchorKey] = requireNotNull(pending.platformUserId)
                }
                completedInboxIdentityOutcomes[anchorKey] =
                    ContactIdentityCaptureOutcome.completed(requireNotNull(identity))
                while (verifiedInboxIdentityByAnchor.size > MAX_INBOX_VERIFIED_IDENTITY_CACHE_ENTRIES) {
                    val oldest = verifiedInboxIdentityByAnchor.entries.firstOrNull()?.key ?: break
                    verifiedInboxIdentityByAnchor.remove(oldest)
                }
                onIdentityVerificationLog(onLog, result, "PLATFORM_ID_VERIFIED", true, "VERIFY_BUSINESS_HANDOFF", anchorKey)
            }
            MomoIdentityVerificationResult.IDENTITY_CONFLICT,
            MomoIdentityVerificationResult.IDENTITY_USER_STOPPED -> {
                verifiedInboxIdentityByAnchor.remove(anchorKey)
                failedInboxIdentityCaptureKeys += anchorKey
                completedInboxIdentityOutcomes[anchorKey] = ContactIdentityCaptureOutcome.failed(
                    ContactIdentityCaptureRequestResult.REJECTED, result.name
                )
                onIdentityVerificationLog(onLog, result, "EXPLICIT_IDENTITY_CONFLICT", true, "SKIP_CURRENT_TARGET", anchorKey)
            }
            MomoIdentityVerificationResult.IDENTITY_RETRYABLE -> {
                clearRetryableInboxIdentityState(anchorKey)
                onIdentityVerificationLog(onLog, result, "PROFILE_ID_NOT_CONFIRMED", false, "RETRY_ON_NEXT_OBSERVATION", anchorKey)
            }
        }
        // Atomically retire the pending transaction and publish the independently
        // verified navigation fact. A return receipt alone never proves a contact identity.
        if (returnedToOriginalChat) {
            if (pending.anchor is ObservedDetailIdentityAnchor) observedDetailIdentityReturnKey = anchorKey
            else identityReturnReinspectionKey = anchorKey
        }
        pendingInboxIdentityCapture = null
        result
    }

    private companion object {
        private const val MAX_INBOX_VERIFIED_IDENTITY_CACHE_ENTRIES = 256
    }

    /** Do not use a name lookup to bypass an already blocked or active profile capture. */
    fun isNicknameReuseBlocked(key: String): Boolean =
        synchronized(inboxIdentityCaptureLock) {
            key in failedInboxIdentityCaptureKeys ||
                pendingInboxIdentityCapture?.anchor?.opaqueKey() == key
        }

    fun releaseAvatarCaptureForRetry(
        pending: PendingInboxIdentityCapture,
        reason: String,
        onLog: (String) -> Unit
    ) {
        pending.transitionAvatarClickState(MomoAvatarClickTransactionState.AVATAR_RETRY_WAITING, reason, onLog)
        synchronized(inboxIdentityCaptureLock) {
            if (pendingInboxIdentityCapture === pending) pendingInboxIdentityCapture = null
        }
    }

    fun releaseAvatarCaptureAfterProfileMiss(
        pending: PendingInboxIdentityCapture,
        reason: MomoAvatarClickFailureReason,
        onLog: (String) -> Unit
    ) {
        pending.transitionAvatarClickState(MomoAvatarClickTransactionState.AVATAR_RETRY_WAITING, reason.name, onLog)
        synchronized(inboxIdentityCaptureLock) {
            if (pendingInboxIdentityCapture === pending) pendingInboxIdentityCapture = null
        }
        onLog(
            "AI 头像点击事务：资料页进入失败；释放旧头像事务，下一次观察重新读取聊天详情并重新定位头像；" +
                "reason=${reason.name}；不暂停任务、不标记身份失败、不使用旧坐标、不点击整行"
        )
    }

    fun failPendingInboxIdentityCapture(
        pending: PendingInboxIdentityCapture,
        reason: String,
        onLog: (String) -> Unit
    ) {
        // Row geometry/path may change while the same profile transaction is unwinding;
        // deduplicate by the redacted display identity and reason, not the volatile anchor.
        val logKey = "${normalizeIdentityDisplayName(pending.anchor.displayName)}|$reason"
        val shouldLog: Boolean
        synchronized(inboxIdentityCaptureLock) {
            if (pendingInboxIdentityCapture === pending) pendingInboxIdentityCapture = null
            shouldLog = loggedInboxIdentityFailureKeys.add(logKey)
        }
        pending.transitionAvatarClickState(MomoAvatarClickTransactionState.AVATAR_UNKNOWN_RECOVERY, reason, onLog)
        if (shouldLog) {
            onLog("AI 身份回接[REQUEST_NOT_PRODUCED]：result=NOT_PRODUCED；reason=$reason")
            onLog("AI 联系人身份采集失败：$reason；保留未验证身份，不以昵称关联历史")
        }
    }

    fun observeContactIdentityCapture(
        anchor: InboxIdentityAnchor,
        requestCapture: () -> ContactIdentityCaptureRequestResult,
        onLog: (String) -> Unit
    ): ContactIdentityCaptureOutcome {
        val key = anchor.opaqueKey()
        synchronized(inboxIdentityCaptureLock) {
            completedInboxIdentityOutcomes[key]?.let { return it }
            // First consume the original return proof, then reacquire the live source.
            if (observedDetailIdentityReturnKey == key || identityReturnReinspectionKey == key) {
                return ContactIdentityCaptureOutcome.waiting(ContactIdentityCaptureRequestResult.RETRY_LATER)
            }
            pendingInboxIdentityCapture?.let { pending ->
                if (pending.anchor.opaqueKey() == key) {
                    // IN_PROGRESS is a non-terminal state. Keep the reason in the
                    // explicit OBSERVE log, never in failureReason.
                    onLog("AI 联系人身份采集[OBSERVE_WAITING]：事务仍在进行；不返回失败原因")
                    return ContactIdentityCaptureOutcome.waiting(
                        ContactIdentityCaptureRequestResult.IN_PROGRESS
                    )
                }
            }
        }
        return when (val request = requestCapture()) {
            ContactIdentityCaptureRequestResult.STARTED,
            ContactIdentityCaptureRequestResult.IN_PROGRESS,
            ContactIdentityCaptureRequestResult.RETRY_LATER ->
                // Waiting is not a terminal failure. The outcome contract rejects a
                // failureReason while awaiting=true; stage details are emitted by the
                // explicit [OBSERVE] and [REQUEST] logs above.
                ContactIdentityCaptureOutcome.waiting(request)
            ContactIdentityCaptureRequestResult.NOT_SUPPORTED ->
                ContactIdentityCaptureOutcome.failed(request, "IDENTITY_CAPTURE_NOT_SUPPORTED")
            ContactIdentityCaptureRequestResult.REJECTED ->
                ContactIdentityCaptureOutcome.failed(request, "IDENTITY_CAPTURE_REQUEST_REJECTED")
        }.also { outcome ->
            onLog(
                "AI 联系人身份采集[OBSERVE_RESULT]：" +
                    "request=${outcome.request.name}；awaiting=${outcome.awaiting}；" +
                    "verified=${outcome.verifiedIdentity != null}；failure=${outcome.failureReason ?: "NONE"}"
            )
        }
    }

    fun cachedPlatformId(key: String): String? =
        synchronized(inboxIdentityCaptureLock) { verifiedInboxIdentityByAnchor[key] }

    fun hasReturnReinspection(anchorKey: String? = null): Boolean =
        synchronized(inboxIdentityCaptureLock) {
            identityReturnReinspectionKey?.let { anchorKey == null || it == anchorKey } == true
        }

    fun hasIdentityConflict(anchorKey: String): Boolean =
        synchronized(inboxIdentityCaptureLock) { anchorKey in failedInboxIdentityCaptureKeys }

    fun hasObservedCapture(key: String): Boolean =
        synchronized(inboxIdentityCaptureLock) {
            pendingInboxIdentityCapture?.anchor?.opaqueKey() == key
        }

    fun hasObservedReturn(key: String): Boolean =
        synchronized(inboxIdentityCaptureLock) { observedDetailIdentityReturnKey == key }

    fun consumeObservedReturn(key: String): Boolean =
        synchronized(inboxIdentityCaptureLock) {
            if (observedDetailIdentityReturnKey != key) false else {
                observedDetailIdentityReturnKey = null
                true
            }
        }

    fun cancelObservedCapture(key: String) {
        synchronized(inboxIdentityCaptureLock) {
            if (pendingInboxIdentityCapture?.anchor?.opaqueKey() == key) pendingInboxIdentityCapture = null
            completedInboxIdentityOutcomes.remove(key)
            if (observedDetailIdentityReturnKey == key) observedDetailIdentityReturnKey = null
            failedInboxIdentityCaptureKeys.remove(key)
        }
    }

    fun releaseIfCurrent(pending: PendingInboxIdentityCapture) {
        synchronized(inboxIdentityCaptureLock) {
            if (pendingInboxIdentityCapture === pending) pendingInboxIdentityCapture = null
        }
    }

    fun applyAvatarGestureResult(pending: PendingInboxIdentityCapture, status: GestureExecutionStatus, onLog: (String) -> Unit) {
        synchronized(inboxIdentityCaptureLock) {
            if (pendingInboxIdentityCapture !== pending || pending.stage != InboxIdentityCaptureStage.AVATAR_TAP_PENDING) return@synchronized
            val outcome = MomoProfileDeferredRetryGate.classifyResult(status)
            pending.settleAvatarOutcome(outcome, onLog)
            if (outcome != ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED) {
                pending.stage = InboxIdentityCaptureStage.WAITING_PROFILE
                pending.lastTransitionAtMs = System.currentTimeMillis()
            } else {
                pendingInboxIdentityCapture = null
            }
        }
    }

    fun invalidateCachedIdentity(key: String, verificationResult: MomoIdentityVerificationResult, onLog: (String) -> Unit) {
        synchronized(inboxIdentityCaptureLock) {
            verifiedInboxIdentityByAnchor.remove(key)
            completedInboxIdentityOutcomes.remove(key)
            if (verificationResult.isTerminalFailure()) {
                failedInboxIdentityCaptureKeys += key
                onIdentityVerificationLog(onLog, verificationResult, "EXPLICIT_IDENTITY_CONFLICT", true, "SKIP_CURRENT_TARGET", key)
            } else {
                failedInboxIdentityCaptureKeys.remove(key)
                onIdentityVerificationLog(onLog, verificationResult, "PROFILE_ID_NOT_CONFIRMED", false, "RETRY_ON_NEXT_OBSERVATION", key)
            }
        }
    }

    fun checkCaptureAdmission(anchorKey: String, onLog: (String) -> Unit): ContactIdentityCaptureRequestResult? {
        synchronized(inboxIdentityCaptureLock) {
            if (anchorKey in failedInboxIdentityCaptureKeys) {
                onLog("IDENTITY_CAPTURE_BLOCKED result=IDENTITY_CAPTURE_BLOCKED；reason=EXPLICIT_IDENTITY_CONFLICT；failedCacheHit=true；action=SKIP_CURRENT_TARGET；anchorHash=${anchorKey.take(12)}")
                return ContactIdentityCaptureRequestResult.REJECTED
            }
            onLog("IDENTITY_RETRY_ALLOWED result=IDENTITY_RETRY_ALLOWED；previousFailure=NONE_OR_RETRYABLE；failedCacheHit=false；action=REACQUIRE_AVATAR；anchorHash=${anchorKey.take(12)}")
            val pending = pendingInboxIdentityCapture
            if (pending != null) return ContactIdentityCaptureRequestResult.IN_PROGRESS
        }
        return null
    }

    fun registerCapture(anchorKey: String, pending: PendingInboxIdentityCapture, onLog: (String) -> Unit): ContactIdentityCaptureRequestResult? {
        synchronized(inboxIdentityCaptureLock) {
            if (anchorKey in failedInboxIdentityCaptureKeys) {
                onLog("IDENTITY_CAPTURE_BLOCKED result=IDENTITY_CAPTURE_BLOCKED；reason=EXPLICIT_IDENTITY_CONFLICT；failedCacheHit=true；action=SKIP_CURRENT_TARGET；anchorHash=${anchorKey.take(12)}")
                return ContactIdentityCaptureRequestResult.REJECTED
            }
            if (pendingInboxIdentityCapture != null) {
                return ContactIdentityCaptureRequestResult.IN_PROGRESS
            }
            identityReturnReinspectionKey = null
            pendingInboxIdentityCapture = pending
        }
        return null
    }
}
