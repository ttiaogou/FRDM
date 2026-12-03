package com.freedom.adapters.social.momo

import android.os.SystemClock
import com.freedom.core.accessibility.api.AccessibilityGateway
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.core.runtime.TaskLease
import com.freedom.features.aireply.ports.ChatDraftInputTarget
import com.freedom.features.aireply.ports.PrivateChatFollowUpProgress

// The existing Momo adapter owns this short-lived platform navigation transaction.
// The AI runtime owns scheduling/admission; TaskCoordinator remains the only lease owner.
internal enum class PrivateFollowUpStage {
    OPEN_ALBUM, WAIT_ALBUM, WAIT_DIRECTORY, WAIT_FREEDOM, WAIT_SELECTION, WAIT_SEND_RESULT,
    IMAGE_RETRY_OPEN, IMAGE_RETRY_CONFIRM,
    INTERCEPTION_OPEN_SETTINGS, INTERCEPTION_OPEN_CONTROL, INTERCEPTION_TAP_SWITCH,
    INTERCEPTION_DISMISS, INTERCEPTION_BACK, INTERCEPTION_RETURN, TERMINAL
}

internal class PrivateFollowUpTransaction(
    val target: ChatDraftInputTarget,
    val id: String,
    val owner: () -> Boolean,
    val interception: Boolean,
    val beforeStep: (com.freedom.features.aireply.domain.contact.ContactFollowUpStep) -> Boolean,
    startedAt: Long = SystemClock.uptimeMillis()
) {
    val logPrefix = if (interception) "PRIVATE_INTERCEPTION" else "PRIVATE_IMAGE_SEND"
    // Observation correlation only; never derived from a contact or message.
    val diagnosticTraceId = java.util.UUID.randomUUID().toString()
    val image = MomoImageSendState()
    val interceptionState = MomoInterceptionState()
    @Volatile var succeeded = false
    @Volatile var stage = if (interception) PrivateFollowUpStage.INTERCEPTION_OPEN_SETTINGS else PrivateFollowUpStage.OPEN_ALBUM
    @Volatile var inFlight = false
    @Volatile var stageStartedAt = startedAt
    // Only the outstanding command may advance this child, even after a fresh recovery step.
    @Volatile var stepTicket = 0L
    var lastWaitReason: String? = null
    var waitObservationCount = 0L

    /** A queued navigation still owns its positively verified source until settlement.
     * This is observation evidence only; the command permit must independently authorize dispatch. */
    fun observesImageStage(expected: PrivateFollowUpStage): Boolean =
        !interception && (stage == expected ||
            (inFlight && image.lastNavigationStage == expected &&
                when (expected) {
                    PrivateFollowUpStage.OPEN_ALBUM -> stage == PrivateFollowUpStage.WAIT_ALBUM
                    PrivateFollowUpStage.WAIT_ALBUM -> stage == PrivateFollowUpStage.WAIT_DIRECTORY
                    PrivateFollowUpStage.WAIT_DIRECTORY -> stage == PrivateFollowUpStage.WAIT_FREEDOM
                    PrivateFollowUpStage.WAIT_FREEDOM -> stage == PrivateFollowUpStage.WAIT_SELECTION
                    PrivateFollowUpStage.WAIT_SELECTION -> stage == PrivateFollowUpStage.WAIT_SEND_RESULT
                    else -> false
                }))
}

/** Shared platform child lifecycle, not a task lease owner or an independent recovery scheduler. */
internal class MomoPrivateFollowUpController(
    private val accessibilityGateway: AccessibilityGateway,
    private val targetPackage: String,
    private val onLog: (String) -> Unit,
    private val isBoundAiReplyUiOperationOwned: (TaskLease?) -> Boolean,
    private val captureImageSendBaseline: (ChatDraftInputTarget, String, () -> Boolean) -> MomoImageSendBaseline?,
    private val onPageAnomaly: (PrivateFollowUpTransaction, String) -> Unit = { _, _ -> },
    private val nowUptimeMs: () -> Long = SystemClock::uptimeMillis
) {
    @Volatile private var privateFollowUp: PrivateFollowUpTransaction? = null

    fun current(): PrivateFollowUpTransaction? = privateFollowUp

    fun progress(): PrivateChatFollowUpProgress = when (privateFollowUp?.stage) {
        null -> PrivateChatFollowUpProgress.IDLE
        PrivateFollowUpStage.TERMINAL -> PrivateChatFollowUpProgress.TERMINAL
        else -> PrivateChatFollowUpProgress.ACTIVE
    }

    fun followUpCurrent(child: PrivateFollowUpTransaction): Boolean =
        privateFollowUp === child && child.stage != PrivateFollowUpStage.TERMINAL &&
            runCatching(child.owner).getOrDefault(false)

    fun beginPrivateFollowUp(
        target: ChatDraftInputTarget,
        transactionId: String,
        interception: Boolean,
        beforeStep: (com.freedom.features.aireply.domain.contact.ContactFollowUpStep) -> Boolean,
        ownsTransaction: () -> Boolean
    ): Boolean {
        if (privateFollowUp != null || transactionId.isBlank() || target.packageName != targetPackage ||
            target.expectedChatTitle.isNullOrBlank() || target.conversationIdentityKey.isBlank() ||
            !runCatching(ownsTransaction).getOrDefault(false) ||
            !isBoundAiReplyUiOperationOwned(target.taskLease) ||
            accessibilityGateway.currentGestureWindow() != target.nodeTarget.window) return false
        val id = transactionId
        val child = PrivateFollowUpTransaction(target, id, ownsTransaction, interception, beforeStep, nowUptimeMs())
        if (!interception) {
            // The normal send must have a baseline before leaving the original chat.
            child.image.baseline = captureImageSendBaseline(target, id, ownsTransaction) ?: return false
        }
        privateFollowUp = child
        onLog("${child.logPrefix} BEGIN parentLeaseInherited=true")
        return true
    }

    fun privateFollowUpSucceeded(): Boolean =
        privateFollowUp?.let { it.stage == PrivateFollowUpStage.TERMINAL && it.succeeded } == true

    fun followUpWait(child: PrivateFollowUpTransaction, reason: String) {
        if (child.lastWaitReason != reason) {
            child.lastWaitReason = reason
            child.waitObservationCount = 0L
        }
        val count = ++child.waitObservationCount
        if (count == 1L || count % 10L == 0L) {
            onLog("${child.logPrefix} WAIT stage=${child.stage};reason=$reason;observations=$count")
            // Ordinary asynchronous waits/backoff are not anomalies. Capture actual evidence
            // failures at the existing observer, while this exact transaction is still current.
            if (followUpCurrent(child) && (reason.startsWith("UNKNOWN_") ||
                    reason in setOf("INTERCEPTION_SETTINGS_IDENTITY_UNCONFIRMED",
                        "INTERCEPTION_SETTINGS_STATE_UNKNOWN", "INTERCEPTION_POPUP_SOURCE_UNCONFIRMED",
                        "INTERCEPTION_POPUP_STATE_UNKNOWN", "PAGE_WRITE_LEASE_WAIT",
                        "ORIGINAL_CHAT_NOT_CURRENT", "SWITCH_STATE_NOT_READABLE", "SWITCH_ON_NOT_CONFIRMED",
                        "ALBUM_SELECTOR_WINDOW_UNAVAILABLE", "FREEDOM_NAME_NOT_FOUND_IN_CURRENT_CHILD_WINDOW",
                        "SELECTED_ALBUM_WINDOW_NOT_CURRENT") ||
                    (count >= 10L && reason == "ORIGINAL_CHAT_RETURN_PENDING"))) {
                runCatching { onPageAnomaly(child, reason) }
            }
        }
    }

    fun followUpTerminal(child: PrivateFollowUpTransaction, result: String, reason: String) {
        if (privateFollowUp !== child || child.stage == PrivateFollowUpStage.TERMINAL) return
        val previous = child.stage
        child.succeeded = result == "COMPLETED"
        child.stage = PrivateFollowUpStage.TERMINAL
        child.inFlight = false
        onLog("${child.logPrefix} TERMINAL result=$result;stage=$previous;reason=$reason;retrySend=false")
    }

    fun abort(reason: String) {
        privateFollowUp?.let { followUpTerminal(it, "UNKNOWN", reason) }
    }

    fun reset(reason: String) {
        abort("RUNTIME_RESET")
        privateFollowUp = null
    }

    /** The caller delivers the existing exact-lease READY recovery notification.
     * Only a proven unsubmitted navigation may retire its admission backoff.
     * This is a read-only wake, not UI write admission. followUpCurrent rechecks the
     * live parent transaction; submitPrivateFollowUpStep independently gates every write. */
    fun onPageRouteReady(): Boolean {
        val child = privateFollowUp ?: return false
        if (!followUpCurrent(child)) return false
        if (child.interception) {
            val state = child.interceptionState
            // READY may race the terminal callback; retain only this outstanding
            // step's observation, never use it to release an unresolved command.
            if (child.inFlight || state.deferredAdmissionStage == null) {
                if (child.inFlight && state.interceptionRetryNotBefore > nowUptimeMs())
                    state.readyDuringStep = true
                else if (state.uncertainGesture && state.interceptionRetryNotBefore > nowUptimeMs())
                    followUpWait(child, "UNKNOWN_INTERCEPTION_READY_RESULT_RECHECK_REQUIRED")
                return false
            }
            if (state.deferredAdmissionStage != child.stage) {
                followUpWait(child, "UNKNOWN_INTERCEPTION_READY_ADMISSION_STAGE_MISMATCH")
                return false
            }
            if (state.interceptionRetryNotBefore <= nowUptimeMs()) return false
            retireInterceptionAdmissionBackoff(child)
            return true
        }
        if (child.inFlight ||
            child.image.sendAttempt != null ||
            child.image.deferredAdmissionStage != child.stage ||
            child.image.navigationAdmissionNotBefore <= nowUptimeMs()) return false
        child.image.deferredAdmissionStage = null
        child.image.navigationAdmissionNotBefore = 0L
        child.image.navigationAttempt = 0
        onLog("${child.logPrefix} ROUTE_READY_WAKE stage=${child.stage};freshObservation=true;writeGranted=false")
        return true
    }

    /** READY retires only admission wait; the next observer re-reads the live page. */
    private fun retireInterceptionAdmissionBackoff(child: PrivateFollowUpTransaction) {
        val state = child.interceptionState
        state.deferredAdmissionStage = null
        state.readyDuringStep = false
        state.interceptionRetryNotBefore = 0L
        state.interceptionRetryAttempt = 0
        onLog("${child.logPrefix} ROUTE_READY_WAKE stage=${child.stage};freshObservation=true;writeGranted=false;dispatch=NOT_DISPATCHED;verifiedOn=${state.switchVerifiedOn}")
    }

    /** Persist before submission. Never replay an ambiguous album send; reconcile live results. */
    fun submitPrivateFollowUpStep(
        child: PrivateFollowUpTransaction,
        next: PrivateFollowUpStage,
        action: ((GestureExecutionStatus) -> Unit) -> GestureSubmission
    ) {
        if (!followUpCurrent(child) || child.inFlight || !isBoundAiReplyUiOperationOwned(child.target.taskLease)) {
            followUpWait(child, "PAGE_WRITE_LEASE_WAIT")
            return
        }
        val previous = child.stage
        val imageRetry = previous == PrivateFollowUpStage.IMAGE_RETRY_OPEN ||
            previous == PrivateFollowUpStage.IMAGE_RETRY_CONFIRM
        val imageNavigation = !child.interception && !imageRetry &&
            previous != PrivateFollowUpStage.WAIT_SEND_RESULT
        if (imageRetry) {
            child.image.imageRetryAttempt = (child.image.imageRetryAttempt + 1).coerceAtMost(6)
            child.image.imageRetryNotBefore = nowUptimeMs() + maxOf(
                2_000L,
                com.freedom.features.recovery.RecoveryScheduler.readOnlyRetryDelayMs(child.image.imageRetryAttempt)
            )
        }
        if (child.interception) {
            child.interceptionState.deferredAdmissionStage = null
            child.interceptionState.readyDuringStep = false
            child.interceptionState.uncertainGesture = false
            child.interceptionState.interceptionRetryAttempt = (child.interceptionState.interceptionRetryAttempt + 1).coerceAtMost(6)
            child.interceptionState.interceptionRetryNotBefore = nowUptimeMs() + maxOf(
                2_000L,
                com.freedom.features.recovery.RecoveryScheduler.readOnlyRetryDelayMs(child.interceptionState.interceptionRetryAttempt)
            )
        }
        if (imageNavigation) {
            child.image.deferredAdmissionStage = null
            // Repeated admission failures use the shared recovery backoff. Neither
            // this timer nor a callback grants permission to replay a selection.
            child.image.navigationAttempt = if (child.image.lastNavigationStage == previous)
                (child.image.navigationAttempt + 1).coerceAtMost(6) else 1
            child.image.lastNavigationStage = previous
            child.image.navigationNotBefore = nowUptimeMs() + maxOf(
                2_000L,
                com.freedom.features.recovery.RecoveryScheduler.readOnlyRetryDelayMs(child.image.navigationAttempt)
            )
            child.image.navigationSourceProof.reset()
        }
        if (!persistPrivateFollowUpStep(child, previous)) {
            if (imageNavigation) child.image.navigationAdmissionNotBefore = child.image.navigationNotBefore
            followUpWait(child, "UNKNOWN_CHECKPOINT_WRITE_RETRY")
            return
        }
        val ticket = ++child.stepTicket
        child.stageStartedAt = nowUptimeMs()
        child.lastWaitReason = null
        child.inFlight = true
        child.stage = next
        fun settle(status: GestureExecutionStatus?) {
            if (!followUpCurrent(child) || child.stepTicket != ticket || !child.inFlight) return
            if (child.interception) {
                val state = child.interceptionState
                state.interceptionRetryNotBefore = maxOf(
                    state.interceptionRetryNotBefore, nowUptimeMs() + 2_000L
                )
                if (status == GestureExecutionStatus.DEFERRED) {
                    // Only positive non-dispatch proof returns to the source. The
                    // actual next action must come from fresh page reconciliation.
                    child.stage = previous
                    state.deferredAdmissionStage = previous
                } else {
                    state.uncertainGesture = status != GestureExecutionStatus.COMPLETED
                }
            } else if (imageRetry || (next == PrivateFollowUpStage.WAIT_SEND_RESULT && child.image.sendAttempt != null)) {
                child.image.imageRetryNotBefore = maxOf(child.image.imageRetryNotBefore, nowUptimeMs() + 2_000L)
            } else if (status == GestureExecutionStatus.DEFERRED && child.image.sendAttempt == null) {
                // Explicitly unsubmitted; reacquire the source on the next observer pass.
                child.stage = previous
            }
            if (imageNavigation) {
                child.image.navigationNotBefore = maxOf(child.image.navigationNotBefore, nowUptimeMs() + 2_000L)
                if (status == GestureExecutionStatus.DEFERRED && child.stage == previous) {
                    child.image.navigationAdmissionNotBefore = child.image.navigationNotBefore
                    child.image.deferredAdmissionStage = previous
                }
            }
            child.inFlight = false
            onLog("${child.logPrefix} GESTURE_RESULT stage=$next;status=${status ?: "UNKNOWN"};reconcile=true")
            if (child.interception) {
                val state = child.interceptionState
                val readyObserved = state.readyDuringStep
                state.readyDuringStep = false
                if (status == GestureExecutionStatus.DEFERRED) {
                    onLog("${child.logPrefix} ADMISSION_DEFERRED source=$previous;dispatch=NOT_DISPATCHED;verifiedOn=${state.switchVerifiedOn}")
                    // Existing unified fault path captures the rejected target/page;
                    // no ordinary successful gesture delay is classified as a fault.
                    followUpWait(child, "UNKNOWN_INTERCEPTION_ADMISSION_TARGET")
                    if (readyObserved && state.deferredAdmissionStage == child.stage)
                        retireInterceptionAdmissionBackoff(child)
                } else if (readyObserved && state.uncertainGesture) {
                    followUpWait(child, "UNKNOWN_INTERCEPTION_READY_RESULT_RECHECK_REQUIRED")
                }
            }
        }
        val submission = runCatching { action { status -> settle(status) } }
            .getOrDefault(GestureSubmission.REJECTED)
        onLog("${child.logPrefix} SUBMISSION from=$previous;to=$next;submission=$submission")
        // A synchronous result already consumed this ticket. Never let its return
        // value overwrite that outcome, or let an old callback settle a later step.
        if (!followUpCurrent(child) || child.stepTicket != ticket || !child.inFlight) return
        when (submission) {
            GestureSubmission.ACCEPTED -> Unit
            GestureSubmission.DEFERRED_NOT_READY -> {
                settle(GestureExecutionStatus.DEFERRED)
                followUpWait(child, "FRESH_ADMISSION_REQUIRED")
            }
            GestureSubmission.REJECTED -> {
                // Rejection/exception is not proof that a tap had no effect.
                // Keep the destination and reconcile positive live evidence.
                // WAIT_SEND_RESULT remains read-only even without dispatch evidence.
                settle(null)
                followUpWait(child, "UNKNOWN_GESTURE_ADMISSION_RECHECK")
            }
        }
    }

    private fun persistPrivateFollowUpStep(child: PrivateFollowUpTransaction, stage: PrivateFollowUpStage): Boolean {
        val callback = child.beforeStep
        val step = when (stage) {
            PrivateFollowUpStage.OPEN_ALBUM -> com.freedom.features.aireply.domain.contact.ContactFollowUpStep.IMAGE_OPEN_ALBUM
            PrivateFollowUpStage.WAIT_ALBUM -> com.freedom.features.aireply.domain.contact.ContactFollowUpStep.IMAGE_OPEN_DIRECTORY
            PrivateFollowUpStage.WAIT_DIRECTORY -> com.freedom.features.aireply.domain.contact.ContactFollowUpStep.IMAGE_OPEN_FREEDOM
            PrivateFollowUpStage.WAIT_FREEDOM -> com.freedom.features.aireply.domain.contact.ContactFollowUpStep.IMAGE_SELECT
            PrivateFollowUpStage.WAIT_SELECTION -> com.freedom.features.aireply.domain.contact.ContactFollowUpStep.IMAGE_SEND
            PrivateFollowUpStage.WAIT_SEND_RESULT -> com.freedom.features.aireply.domain.contact.ContactFollowUpStep.IMAGE_VERIFY
            PrivateFollowUpStage.IMAGE_RETRY_OPEN -> com.freedom.features.aireply.domain.contact.ContactFollowUpStep.IMAGE_RETRY_OPEN
            PrivateFollowUpStage.IMAGE_RETRY_CONFIRM -> com.freedom.features.aireply.domain.contact.ContactFollowUpStep.IMAGE_RETRY_CONFIRM
            PrivateFollowUpStage.INTERCEPTION_OPEN_SETTINGS -> com.freedom.features.aireply.domain.contact.ContactFollowUpStep.INTERCEPTION_OPEN_SETTINGS
            PrivateFollowUpStage.INTERCEPTION_OPEN_CONTROL -> com.freedom.features.aireply.domain.contact.ContactFollowUpStep.INTERCEPTION_OPEN_CONTROL
            PrivateFollowUpStage.INTERCEPTION_TAP_SWITCH -> com.freedom.features.aireply.domain.contact.ContactFollowUpStep.INTERCEPTION_SWITCH
            PrivateFollowUpStage.INTERCEPTION_DISMISS -> com.freedom.features.aireply.domain.contact.ContactFollowUpStep.INTERCEPTION_DISMISS
            PrivateFollowUpStage.INTERCEPTION_BACK -> com.freedom.features.aireply.domain.contact.ContactFollowUpStep.INTERCEPTION_BACK
            PrivateFollowUpStage.INTERCEPTION_RETURN -> com.freedom.features.aireply.domain.contact.ContactFollowUpStep.INTERCEPTION_RETURN
            PrivateFollowUpStage.TERMINAL -> return false
        }
        return followUpCurrent(child) && runCatching { callback(step) }.getOrDefault(false)
    }

    fun observe(
        reconcileInterception: (PrivateFollowUpTransaction) -> Boolean,
        observeImage: (PrivateFollowUpTransaction) -> Unit,
        observeInterception: (PrivateFollowUpTransaction) -> Unit
    ) {
        val child = privateFollowUp ?: return
        if (child.stage == PrivateFollowUpStage.TERMINAL) return
        if (!followUpCurrent(child)) {
            followUpTerminal(child, "UNKNOWN", "EXACT_TRANSACTION_OWNERSHIP_LOST")
            return
        }
        if (nowUptimeMs() - child.stageStartedAt > 45_000L) {
            // A local timeout never proves departure, completion or non-delivery.
            // Keep the exact transaction/lease and checkpoint, including an in-flight command.
            onLog("${child.logPrefix} UNKNOWN stage=${child.stage};reason=STAGE_OBSERVATION_TIMEOUT;retainCheckpoint=true")
            child.stageStartedAt = nowUptimeMs()
            runCatching { onPageAnomaly(child, "STAGE_OBSERVATION_TIMEOUT") }
        }
        if (child.inFlight) {
            followUpWait(child, "GESTURE_RESULT_PENDING")
            return
        }
        if (child.interception && !reconcileInterception(child)) return
        when (child.stage) {
            PrivateFollowUpStage.OPEN_ALBUM, PrivateFollowUpStage.WAIT_ALBUM,
            PrivateFollowUpStage.WAIT_DIRECTORY, PrivateFollowUpStage.WAIT_FREEDOM,
            PrivateFollowUpStage.WAIT_SELECTION, PrivateFollowUpStage.WAIT_SEND_RESULT,
            PrivateFollowUpStage.IMAGE_RETRY_OPEN, PrivateFollowUpStage.IMAGE_RETRY_CONFIRM ->
                observeImage(child)
            PrivateFollowUpStage.INTERCEPTION_OPEN_SETTINGS, PrivateFollowUpStage.INTERCEPTION_OPEN_CONTROL,
            PrivateFollowUpStage.INTERCEPTION_TAP_SWITCH, PrivateFollowUpStage.INTERCEPTION_DISMISS,
            PrivateFollowUpStage.INTERCEPTION_BACK, PrivateFollowUpStage.INTERCEPTION_RETURN ->
                observeInterception(child)
            PrivateFollowUpStage.TERMINAL -> Unit
        }
    }

}
