package com.freedom.adapters.social.momo

import com.freedom.adapters.social.momo.shared.navigation.MomoReturnStabilityConfirmationPolicy

import android.os.SystemClock
import com.freedom.core.accessibility.api.AccessibilityGateway
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.features.aireply.ports.ChatDraftInputTarget

/** Per-child image state; the existing parent transaction still owns the lease and lifetime. */
internal class MomoImageSendState {
    var baseline: MomoImageSendBaseline? = null
    @Volatile var sendAttempt: MomoImageSendAttempt? = null
    // The original failed-row tap must really have been dispatched by this transaction.
    @Volatile var imageRetryDialogRequested = false
    var imageRetryDialogWindowId: Int? = null
    var imageRetryAttempt = 0
    @Volatile var imageRetryNotBefore = 0L
    var albumWindow: WindowRef? = null
    var navigationAttempt = 0
    @Volatile var lastNavigationStage: PrivateFollowUpStage? = null
    @Volatile var navigationNotBefore = 0L
    @Volatile var navigationAdmissionNotBefore = 0L
    // Only explicit DEFERRED may be woken by a verified route recovery, not failed checkpoint writes.
    @Volatile var deferredAdmissionStage: PrivateFollowUpStage? = null
    // Set only when a selection might already have been attempted. The next
    // selection must prove zero at observation AND at the actual dispatch gate.
    var selectionRecoveryRequiresZero = false
    val navigationSourceProof = MomoReturnStabilityConfirmationPolicy()
}

/** Image-only observation and verification; all writes still pass the shared checkpoint/tap gates. */
internal class MomoImageSendTransactionController(
    private val accessibilityGateway: AccessibilityGateway,
    private val targetPackage: String,
    private val onLog: (String) -> Unit,
    private val followUpCurrent: (PrivateFollowUpTransaction) -> Boolean,
    private val originalPrivateFollowUpChat: (PrivateFollowUpTransaction) -> Boolean,
    private val followUpWait: (PrivateFollowUpTransaction, String) -> Unit,
    private val followUpTerminal: (PrivateFollowUpTransaction, String, String) -> Unit,
    private val submitPrivateFollowUpStep: (PrivateFollowUpTransaction, PrivateFollowUpStage, ((GestureExecutionStatus) -> Unit) -> GestureSubmission) -> Unit,
    private val openImageAlbum: (ChatDraftInputTarget, String, () -> Boolean, (GestureExecutionStatus) -> Unit) -> GestureSubmission,
    private val openImageAlbumDirectory: (ChatDraftInputTarget, WindowRef, String, () -> Boolean, (GestureExecutionStatus) -> Unit) -> GestureSubmission,
    private val inspectFreedomDirectory: (WindowRef) -> MomoFreedomDirectoryTarget?,
    private val currentAlbumSelectorConfirmed: (WindowRef) -> Boolean,
    private val openFreedomAlbum: (ChatDraftInputTarget, WindowRef, String, () -> Boolean, (GestureExecutionStatus) -> Unit) -> GestureSubmission,
    private val selectFreedomImage: (ChatDraftInputTarget, WindowRef, String, () -> Boolean, Boolean, (GestureExecutionStatus) -> Unit) -> GestureSubmission,
    private val sendFreedomImage: (ChatDraftInputTarget, WindowRef, String, () -> Boolean, MomoImageSendBaseline?, (MomoImageSendAttempt) -> Unit, (GestureExecutionStatus) -> Unit) -> GestureSubmission,
    private val freshMediaSnapshot: (WindowRef?) -> AccessibilityTreeSnapshot?,
    private val submitImageRetryOpen: (PrivateFollowUpTransaction, WindowRef) -> Unit,
    private val submitImageRetryConfirm: (PrivateFollowUpTransaction, WindowRef) -> Unit,
    private val inspectImageSendResult: (MomoImageSendAttempt, ChatDraftInputTarget, String, () -> Boolean, (MomoImageSendResult) -> Unit) -> Unit,
    private val nowUptimeMs: () -> Long = SystemClock::uptimeMillis
) {
    /** Same append proof as initial send; never search globally for historical failure icons. */
    fun imageRetryProof(child: PrivateFollowUpTransaction, snapshot: AccessibilityTreeSnapshot,
                        onRejected: (String) -> Unit = {}): MomoImageSendProof? {
        val attempt = child.image.sendAttempt ?: run { onRejected("UNKNOWN_SEND_DISPATCH_EVIDENCE_MISSING"); return null }
        val baseline = attempt.baseline ?: run { onRejected("UNKNOWN_IMAGE_BASELINE_MISSING"); return null }
        if (!attempt.commandId.startsWith("momo-album-send-image-") ||
            !baseline.belongsTo(child.target, child.id) || !followUpCurrent(child)) {
            onRejected("UNKNOWN_IMAGE_TRANSACTION_PROVENANCE")
            return null
        }
        return MomoImageSendEvidenceInspector.newImage(snapshot, baseline, child.target, onRejected)
    }

    private fun verifyPrivateImageSend(child: PrivateFollowUpTransaction) {
        val attempt = child.image.sendAttempt ?: run {
            followUpWait(child, "UNKNOWN_SEND_DISPATCH_EVIDENCE_MISSING")
            return
        }
        val snapshot = freshMediaSnapshot(null) ?: run {
            followUpWait(child, "UNKNOWN_IMAGE_PAGE_NOT_CONFIRMED")
            return
        }
        val now = nowUptimeMs()
        if (MomoImageSendEvidenceInspector.retryConfirmation(snapshot) != null) {
            if (!child.image.imageRetryDialogRequested ||
                (child.image.imageRetryDialogWindowId != null && child.image.imageRetryDialogWindowId != snapshot.window.windowId)) {
                followUpWait(child, "UNKNOWN_UNOWNED_RETRY_DIALOG")
                return
            }
            child.image.imageRetryDialogWindowId = snapshot.window.windowId
            if (now < child.image.imageRetryNotBefore) {
                followUpWait(child, "IMAGE_RETRY_BACKOFF")
                return
            }
            submitImageRetryConfirm(child, snapshot.window)
            return
        }
        var rejection = "UNKNOWN_IMAGE_RESULT_NOT_CONFIRMED"
        val proof = imageRetryProof(child, snapshot) { rejection = it }
        if (proof == null) {
            followUpWait(child, rejection)
            return
        }
        // The exact original append is visible again: any prior modal authorization is retired.
        // A new modal requires a new actual failure-control dispatch.
        child.image.imageRetryDialogRequested = false
        child.image.imageRetryDialogWindowId = null
        if (proof.nodeResult == MomoImageSendResult.FAILED) {
            if (MomoImageSendEvidenceInspector.networkDisconnected(snapshot)) {
                followUpWait(child, "IMAGE_NETWORK_DISCONNECTED")
                return
            }
            if (now < child.image.imageRetryNotBefore) {
                followUpWait(child, "IMAGE_RETRY_BACKOFF")
                return
            }
            submitImageRetryOpen(child, snapshot.window)
            return
        }
        if (proof.nodeResult == MomoImageSendResult.SENDING) {
            followUpWait(child, "IMAGE_SENDING")
            return
        }
        child.inFlight = true
        inspectImageSendResult(attempt, child.target, child.id, { followUpCurrent(child) }) { result ->
            if (followUpCurrent(child)) {
                child.inFlight = false
                when (result) {
                    MomoImageSendResult.SUCCESS -> followUpTerminal(child, "COMPLETED", "OUTGOING_IMAGE_CONFIRMED")
                    MomoImageSendResult.SENDING -> followUpWait(child, "IMAGE_SENDING")
                    MomoImageSendResult.FAILED,
                    MomoImageSendResult.UNKNOWN -> followUpWait(child, "UNKNOWN_IMAGE_RESULT_RECHECK_NOT_PROVEN")
                }
            }
        }
    }

    /**
     * A non-send navigation can be rearmed only from two fresh samples of its
     * independently verified source. Never infer non-delivery from a missing destination.
     * No new window is admitted merely because its package or Activity matches.
     */
    private fun reconcilePreSendSource(child: PrivateFollowUpTransaction): Boolean {
        if (child.image.sendAttempt != null || child.stage !in setOf(
                PrivateFollowUpStage.WAIT_ALBUM, PrivateFollowUpStage.WAIT_DIRECTORY,
                PrivateFollowUpStage.WAIT_FREEDOM, PrivateFollowUpStage.WAIT_SELECTION
            )) return false
        val now = nowUptimeMs()
        val window = accessibilityGateway.currentGestureWindow()
        val album = child.image.albumWindow
        val sameAlbum = window != null && album != null && window.packageName == album.packageName &&
            window.windowId == album.windowId && window.generation >= album.generation
        // A positively restored original chat is safe to reopen only before any send.
        val source = when {
            window == null || window.packageName != targetPackage -> null
            originalPrivateFollowUpChat(child) -> PrivateFollowUpStage.OPEN_ALBUM
            child.stage == PrivateFollowUpStage.WAIT_DIRECTORY && sameAlbum &&
                currentAlbumSelectorConfirmed(window) -> PrivateFollowUpStage.WAIT_ALBUM
            child.stage == PrivateFollowUpStage.WAIT_FREEDOM && album != null &&
                inspectFreedomDirectory(album)?.window == window &&
                freshMediaSnapshot(window)?.let { MomoAlbumDirectoryInspector.isConfirmed(it, targetPackage) } == true ->
                PrivateFollowUpStage.WAIT_DIRECTORY
            child.stage == PrivateFollowUpStage.WAIT_SELECTION && sameAlbum &&
                freshMediaSnapshot(window)?.let { snapshot ->
                    MomoFreedomAlbumInspector.ownedUnselectedTarget(snapshot, targetPackage) != null
                } == true -> PrivateFollowUpStage.WAIT_FREEDOM
            else -> null
        }
        if (source == null || window == null) {
            child.image.navigationSourceProof.reset()
            return false
        }
        if (now < child.image.navigationNotBefore || !child.image.navigationSourceProof.observe(
                "${child.stage}|$source|${window.windowId}|${window.generation}", now
            )) {
            followUpWait(child, "PRE_SEND_SOURCE_RECHECK")
            return true
        }
        child.image.navigationSourceProof.reset()
        if (child.stage == PrivateFollowUpStage.WAIT_SELECTION) {
            child.image.selectionRecoveryRequiresZero = true
        }
        child.stage = source
        child.stageStartedAt = now
        child.lastWaitReason = null
        onLog("${child.logPrefix} PRE_SEND_SOURCE_REARMED stage=$source;freshSamples=2;sendDispatched=false")
        return true
    }

    fun observe(child: PrivateFollowUpTransaction) {
        val owns = { followUpCurrent(child) }
        val preSend = child.stage in setOf(
            PrivateFollowUpStage.OPEN_ALBUM, PrivateFollowUpStage.WAIT_ALBUM, PrivateFollowUpStage.WAIT_DIRECTORY,
            PrivateFollowUpStage.WAIT_FREEDOM, PrivateFollowUpStage.WAIT_SELECTION
        )
        if (preSend && nowUptimeMs() < child.image.navigationAdmissionNotBefore) {
            followUpWait(child, "PRE_SEND_NAVIGATION_BACKOFF")
            return
        }
        if (reconcilePreSendSource(child)) return
        when (child.stage) {
            PrivateFollowUpStage.OPEN_ALBUM -> {
                if (!originalPrivateFollowUpChat(child)) {
                    followUpWait(child, "ORIGINAL_CHAT_NOT_CURRENT")
                    return
                }
                submitPrivateFollowUpStep(child, PrivateFollowUpStage.WAIT_ALBUM) { callback ->
                    openImageAlbum(child.target, child.id, owns, callback)
                }
            }
            PrivateFollowUpStage.WAIT_ALBUM -> {
                val window = accessibilityGateway.currentGestureWindow()
                if (window == null || window.packageName != targetPackage ||
                    window.generation < child.target.nodeTarget.window.generation) {
                    followUpWait(child, "ALBUM_SELECTOR_WINDOW_UNAVAILABLE")
                    return
                }
                if (!currentAlbumSelectorConfirmed(window)) {
                    followUpWait(child, "ALBUM_SELECTOR_WINDOW_UNAVAILABLE")
                    return
                }
                child.image.albumWindow = window
                submitPrivateFollowUpStep(child, PrivateFollowUpStage.WAIT_DIRECTORY) { callback ->
                    openImageAlbumDirectory(child.target, window, child.id, owns, callback)
                }
            }
            PrivateFollowUpStage.WAIT_DIRECTORY -> {
                val window = child.image.albumWindow ?: return
                val directory = inspectFreedomDirectory(window)
                if (directory == null) {
                    followUpWait(child, "FREEDOM_NAME_NOT_FOUND_IN_CURRENT_CHILD_WINDOW")
                    return
                }
                onLog("PRIVATE_IMAGE_SEND DIRECTORY_NAME_FOUND windowId=${directory.window.windowId};" +
                    "generation=${directory.window.generation};bounds=${directory.nameBounds};activityRequired=false;name=Freedom")
                submitPrivateFollowUpStep(child, PrivateFollowUpStage.WAIT_FREEDOM) { callback ->
                    openFreedomAlbum(child.target, window, child.id, owns, callback)
                }
            }
            PrivateFollowUpStage.WAIT_FREEDOM -> {
                val window = accessibilityGateway.currentGestureWindow() ?: return
                if (window.packageName != targetPackage) return
                val fresh = freshMediaSnapshot(window) ?: return
                val selectionTarget = if (child.image.selectionRecoveryRequiresZero)
                    MomoFreedomAlbumInspector.ownedUnselectedTarget(fresh, targetPackage)
                else MomoFreedomAlbumInspector.ownedSelectionTarget(fresh, targetPackage)
                if (selectionTarget == null || MomoFreedomAlbumInspector.ownedSendTarget(fresh, targetPackage) != null) {
                    followUpWait(child, "FREEDOM_SELECTION_NOT_READY")
                    return
                }
                child.image.albumWindow = window
                submitPrivateFollowUpStep(child, PrivateFollowUpStage.WAIT_SELECTION) { callback ->
                    selectFreedomImage(child.target, window, child.id, owns,
                        child.image.selectionRecoveryRequiresZero, callback)
                }
            }
            PrivateFollowUpStage.WAIT_SELECTION -> {
                val selectedWindow = child.image.albumWindow ?: return
                val window = accessibilityGateway.currentGestureWindow() ?: return
                if (window.packageName != selectedWindow.packageName || window.windowId != selectedWindow.windowId ||
                    window.generation < selectedWindow.generation) {
                    followUpWait(child, "SELECTED_ALBUM_WINDOW_NOT_CURRENT")
                    return
                }
                if (freshMediaSnapshot(window)?.let {
                        MomoFreedomAlbumInspector.ownedSendTarget(it, targetPackage)
                    } == null
                ) {
                    followUpWait(child, "SELECTED_IMAGE_NOT_CONFIRMED")
                    return
                }
                submitPrivateFollowUpStep(child, PrivateFollowUpStage.WAIT_SEND_RESULT) { callback ->
                    sendFreedomImage(child.target, window, child.id, owns, child.image.baseline,
                        { attempt ->
                            if (followUpCurrent(child)) {
                                child.image.sendAttempt = attempt
                                onLog("${child.logPrefix} SEND_TAP_DISPATCHED")
                            }
                        },
                        callback)
                }
            }
            PrivateFollowUpStage.WAIT_SEND_RESULT,
            PrivateFollowUpStage.IMAGE_RETRY_OPEN,
            PrivateFollowUpStage.IMAGE_RETRY_CONFIRM -> verifyPrivateImageSend(child)
            else -> Unit // Non-image stages remain with the parent transaction.
        }
    }
}
