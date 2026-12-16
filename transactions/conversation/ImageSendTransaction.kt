package com.freedom.transactions.conversation

import com.freedom.observation.api.Observation
import com.freedom.observation.event.*

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Display
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.conversation.api.ConversationDataException
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.GestureApi
import com.freedom.message.api.MessageParser
import com.freedom.transactions.message.ImageSendEvidence
import com.freedom.transactions.navigation.Navigation
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.page.*
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** A single configured Freedom image, selected by the direct conversation caller. */
internal class ImageSendTransaction(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val restoredCheckpoint: String?,
    private val reserveImage: (String) -> Boolean,
    private val releaseImage: (String) -> Boolean,
    private val parentMatches: (AccessibilityNodeInfo) -> Boolean,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null,
    private val observation: Observation? = null,
    private val observationOrigin: RoundOrigin? = null
) : PrivateFollowUpTransaction {
    private val id = UUID.randomUUID().toString()
    private val actionConsumer = TransactionAction(service, gestureTool, origin = { "image-send-$id" }, observeAction = observeAction, observation = observation, observationOrigin = observationOrigin)
    private val nav = Navigation(service, actionConsumer, observation = observation,
        observationOrigin = { observationOrigin?.copy(transactionId = "image-send-$id") })
    private val busy = AtomicBoolean()
    private enum class Stage { OPEN, DIRECTORY, FREEDOM, SELECT, SEND, VERIFY, RETRY_OPEN, RETRY_CONFIRM, DONE }
    @Volatile private var stage = if (restoredCheckpoint == null) Stage.OPEN else Stage.VERIFY
    @Volatile private var step = ActionStep()
    private var sendAttempt: ActionStep? = null
    private var baseline: ImageSendEvidence.Baseline? = restoredCheckpoint?.let(ImageSendEvidence::restore)
    var checkpoint: String? = restoredCheckpoint
        private set
    @Volatile private var albumWindow: Int? = null
    @Volatile private var originalWindow: Int? = null
    private var selectionRetried = false
    @Volatile private var retryWindow: Int? = null
    private var retryUsed = false
    private var returned: PrivateFollowUpResult? = null
    private var terminal: PrivateFollowUpResult? = null

    private fun active(live: () -> Boolean) = !Thread.currentThread().isInterrupted && live()

    // This worker owns only the native roots it actually reads/receives during this
    // invocation. No page state survives a stage or is supplied to another task.
    private val roots = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    private fun AccessibilityNodeInfo?.owned(): AccessibilityNodeInfo? = also { if (it != null) roots.add(it) }

    @Suppress("DEPRECATION")
    private fun releaseRoots() {
        roots.forEach { it.recycle() }
        roots.clear()
    }

    @Suppress("DEPRECATION")
    private fun nativeActive(page: AccessibilityNodeInfo): Boolean {
        if (page.packageName?.toString() != MOMO) return false
        val window = page.window ?: return false
        return try { window.isActive && window.id == page.windowId } finally { window.recycle() }
    }

    @Suppress("DEPRECATION")
    private fun readRoot(current: () -> Boolean, accept: (AccessibilityNodeInfo) -> Boolean = { true }): AccessibilityNodeInfo? {
        if (!current()) return null
        val page = service.rootInActiveWindow ?: return null
        var kept = false
        try {
            if (!current() || !nativeActive(page) || !accept(page) || !current()) return null
            kept = true
            return page.owned()
        } finally { if (!kept) page.recycle() }
    }

    private fun directory(page: AccessibilityNodeInfo) = albumWindow?.let {
        if (page.windowId != it) ImageAlbumPage.directory(page) else null
    }
    private fun original(page: AccessibilityNodeInfo) =
        (originalWindow == null || page.windowId == originalWindow) && parentMatches(page)

    private fun next(value: Stage) {
        // The irreversible send keeps its exact receipt association across VERIFY.
        if (step !== sendAttempt) actionConsumer.retire(step)
        stage = value
        step = ActionStep()
    }
    private fun pending(reason: String) = PrivateFollowUpResult(PrivateFollowUpResult.Status.UNKNOWN, false, reason, finished = false)
    private fun proof(page: AccessibilityNodeInfo): ImageSendEvidence.Proof? =
        if (original(page)) baseline?.let { ImageSendEvidence.appended(page, it) } else null

    /** Only an unresolved status icon requires pixels; verify the same actual row
     * before and after capture. The parser receives pixels, never a service. */
    @Suppress("DEPRECATION")
    private fun readImageStatus(page: AccessibilityNodeInfo, evidence: ImageSendEvidence.Proof,
                                live: () -> Boolean): MessageParser.ImageStatus {
        val unknown = MessageParser.ImageStatus.UNKNOWN
        if (Build.VERSION.SDK_INT < 30) return unknown
        val windowId = page.windowId
        fun bounds(root: AccessibilityNodeInfo): Rect? {
            if (!nativeActive(root) || root.windowId != windowId) return null
            val window = root.window ?: return null
            return try {
                if (!window.isActive || window.id != windowId) null
                else Rect().also { window.getBoundsInScreen(it) }.takeIf { !it.isEmpty }
            } finally { window.recycle() }
        }
        val region = bounds(page) ?: return unknown
        if (!region.contains(evidence.bounds)) return unknown
        fun current(): Boolean {
            if (!active(live)) return false
            val fresh = service.rootInActiveWindow ?: return false
            return try { bounds(fresh) == region && proof(fresh) == evidence }
            finally { fresh.recycle() }
        }
        if (!current()) return unknown
        val isolated = Build.VERSION.SDK_INT >= 34
        val display = if (isolated) null else service.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)?.let { DisplayMetrics().also(it::getRealMetrics) }
        if (!isolated && display == null) return unknown
        val future = CompletableFuture<AccessibilityService.ScreenshotResult>()
        val callback = object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                if (!future.complete(result)) result.hardwareBuffer.close()
            }
            override fun onFailure(errorCode: Int) {
                future.completeExceptionally(IllegalStateException("SCREENSHOT_" + errorCode))
            }
        }
        val requestedAt = SystemClock.uptimeMillis()
        val shot = try {
            if (isolated) service.takeScreenshotOfWindow(windowId, Executor { it.run() }, callback)
            else service.takeScreenshot(Display.DEFAULT_DISPLAY, Executor { it.run() }, callback)
            future.get(2_000L, TimeUnit.MILLISECONDS)
        } catch (failure: Exception) {
            if (!future.cancel(false)) runCatching { future.getNow(null)?.hardwareBuffer?.close() }
            if (failure is InterruptedException) Thread.currentThread().interrupt()
            return unknown
        }
        val buffer = shot.hardwareBuffer
        try {
            if (shot.timestamp < requestedAt || shot.timestamp > SystemClock.uptimeMillis() ||
                buffer.width !in 8..12000 || buffer.height !in 8..12000 ||
                buffer.width.toLong() * buffer.height > 16_777_216L || !current()) return unknown
            val source = if (isolated) region else {
                val metrics = display ?: return unknown
                if (buffer.width != metrics.widthPixels || buffer.height != metrics.heightPixels) return unknown
                Rect(0, 0, buffer.width, buffer.height)
            }
            val bitmap = Bitmap.wrapHardwareBuffer(buffer, shot.colorSpace) ?: return unknown
            try {
                val pixels = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return unknown
                try {
                    if (!current()) return unknown
                    return MessageParser.imageStatus(pixels, source, evidence.bounds, evidence.clickable, ::current)
                        .takeIf { current() } ?: unknown
                } finally { pixels.recycle() }
            } finally { bitmap.recycle() }
        } finally { buffer.close() }
    }

    private fun releaseKnownNonDispatch(): Boolean {
        val reserved = checkpoint ?: return true
        if (!releaseImage(reserved)) return false
        checkpoint = null
        return true
    }

    private fun handBack(live: () -> Boolean, page: AccessibilityNodeInfo?, result: PrivateFollowUpResult): PrivateFollowUpResult {
        terminal = result
        if (!active(live) || !actionConsumer.isDrained()) return pending("RETURN_PENDING")
        if (result.returnedToParent && (page == null || !original(page) || !nativeActive(page)))
            return pending("RETURN_PENDING")
        terminal = null
        actionConsumer.retire(step)
        sendAttempt?.let(actionConsumer::retire)
        reportTerminal(result)
        returned = result
        return result
    }

    private fun reportTerminal(result: PrivateFollowUpResult) {
        observation?.let { archive -> runCatching {
            val fault = result.status != PrivateFollowUpResult.Status.CANCELLED &&
                (result.status != PrivateFollowUpResult.Status.COMPLETED || !result.returnedToParent)
            archive.submit(ObservationRecord.fromTransaction("transactions.image",
                observationOrigin, "image-send-$id", result.reason, fault,
                result = when (result.status) {
                    PrivateFollowUpResult.Status.COMPLETED -> if (result.returnedToParent) ObservationResult.SUCCESS else ObservationResult.UNKNOWN
                    PrivateFollowUpResult.Status.FAILED -> ObservationResult.FAILURE
                    PrivateFollowUpResult.Status.UNKNOWN -> ObservationResult.UNKNOWN
                    PrivateFollowUpResult.Status.CANCELLED -> ObservationResult.CANCELLED
                }), occurredAtNanos = System.nanoTime())
        } }
    }

    /** The existing bounded read/return failed. No new action follows this terminal decision. */
    private fun finishUnavailable(live: () -> Boolean, reason: String,
                                  status: PrivateFollowUpResult.Status = PrivateFollowUpResult.Status.UNKNOWN): PrivateFollowUpResult {
        val page = nav.confirmed({ active(live) }, accept = ::original).owned()
        return handBack(live, page, PrivateFollowUpResult(status, page != null, reason))
    }

    private fun resumeReturn(live: () -> Boolean, result: PrivateFollowUpResult): PrivateFollowUpResult {
        val page = if (result.returnedToParent) nav.confirmed({ active(live) }, accept = ::original).owned() else null
        val actual = if (result.returnedToParent && page == null)
            PrivateFollowUpResult(if (result.status == PrivateFollowUpResult.Status.COMPLETED) PrivateFollowUpResult.Status.UNKNOWN else result.status,
                false, result.reason) else result
        val resumed = handBack(live, page, actual)
        if (returned === resumed) observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.image", observationOrigin,
                "image-send-$id", "DEFERRED_RETURN_RECHECK", false,
                result = if (resumed.returnedToParent) ObservationResult.SUCCESS else ObservationResult.UNKNOWN).copy(
                eventType = "RECOVERY_RESULT", cycle = null, stage = "RETURN_PENDING",
                attributes = mapOf("original_stage" to "RETURN_PENDING", "recovery_target" to "PARENT_RETURN",
                    "checkpoint_state" to if (result.returnedToParent) "RETURN_PREVIOUSLY_OBSERVED" else "RETURN_UNCONFIRMED",
                    "recovery_outcome" to if (resumed.returnedToParent) "RETURN_CONFIRMED" else "RETURN_UNCONFIRMED",
                    "business_outcome" to resumed.status.name)), occurredAtNanos = System.nanoTime())
        } }
        return resumed
    }

    /** The image may have been sent. Retain its durable boundary and return only
     * after the actual original chat is observed; the parent can defer this visit. */
    private fun handBackUnknown(live: () -> Boolean, page: AccessibilityNodeInfo,
                                reason: String = "IMAGE_RESULT_UNKNOWN"): PrivateFollowUpResult =
        handBack(live, page, PrivateFollowUpResult(PrivateFollowUpResult.Status.UNKNOWN, true, reason))

    private fun move(live: () -> Boolean, locate: (AccessibilityNodeInfo) -> Rect?,
                     arrived: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val source: (AccessibilityNodeInfo) -> Boolean = { locate(it) != null && !arrived(it) }
        if (step.submitted) return nav.settledTransition({ active(live) }, source, arrived).owned()
        val page = readRoot({ active(live) }) ?: return null
        if (arrived(page)) return null
        val target = locate(page) ?: return null
        if (actionConsumer.tap({ active(live) }, page, target, step) { p -> if (source(p)) locate(p) else null } ==
            GestureStatus.NOT_DISPATCHED) return null
        return nav.settledTransition({ active(live) }, source, arrived).owned()
    }

    /** Stable unchanged source is not permission to replay the same forward action.
     * A false return conveys no parent-page proof; physical drain is still required. */
    private fun noProgress(live: () -> Boolean, page: AccessibilityNodeInfo): PrivateFollowUpResult =
        handBack(live, page, PrivateFollowUpResult(
            if (step.status == GestureStatus.COMPLETED) PrivateFollowUpResult.Status.FAILED else PrivateFollowUpResult.Status.UNKNOWN,
            original(page), "IMAGE_" + stage.name + "_NO_PROGRESS"))

    /** Before the irreversible send, a positively restored original chat may reopen
     * the album. A possible send is never replayed from a returned chat. */
    private fun recoverBeforeSend(live: () -> Boolean) {
        if (stage !in setOf(Stage.DIRECTORY, Stage.FREEDOM, Stage.SELECT, Stage.SEND) ||
            stage == Stage.SEND && (step.submitted || checkpoint != null)) return
        val page = readRoot({ active(live) }) ?: return
        val originalStage = stage
        val reason = if (original(page) && nav.confirmed({ active(live) }, page, ::original).owned() != null) {
            albumWindow = null
            baseline = null // No send was reserved; the next attempt uses the actual new tail.
            selectionRetried = false
            next(Stage.OPEN)
            "ORIGINAL_CHAT_CONFIRMED"
        } else if (stage == Stage.FREEDOM && page.windowId == albumWindow &&
            !ImageAlbumPage.freedom(page) && ImageAlbumPage.selector(page) != null &&
            nav.confirmed({ active(live) }, page) { it.windowId == albumWindow &&
                !ImageAlbumPage.freedom(it) && ImageAlbumPage.selector(it) != null }.owned() != null) {
            next(Stage.DIRECTORY)
            "ALBUM_SELECTOR_CONFIRMED"
        } else if (stage == Stage.SEND && page.windowId == albumWindow &&
            ImageAlbumPage.select(page, true) != null &&
            nav.confirmed({ active(live) }, page) { it.windowId == albumWindow && ImageAlbumPage.select(it, true) != null }.owned() != null) {
            selectionRetried = true
            next(Stage.SELECT)
            "SELECTION_CONFIRMED"
        } else return
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.image", observationOrigin,
                "image-send-$id", reason, false, result = ObservationResult.SUCCESS).copy(
                eventType = "RECOVERY_RESULT", cycle = null, stage = originalStage.name,
                attributes = mapOf("original_stage" to originalStage.name, "recovery_target" to stage.name,
                    "checkpoint_state" to if (checkpoint == null) "NO_RESERVATION" else "RESERVATION_PRESENT",
                    "recovery_outcome" to "STAGE_RESUMED")), occurredAtNanos = System.nanoTime())
        } }
    }

    /** Called directly from the conversation worker with its actual stop condition. */
    override fun executeWorker(live: () -> Boolean): PrivateFollowUpResult {
        if (!busy.compareAndSet(false, true)) return pending("INVOCATION_BUSY")
        try {
            returned?.let { return it }
            if (!active(live)) {
                actionConsumer.retire(step)
                sendAttempt?.let(actionConsumer::retire)
                return PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "STOPPED")
                    .also { reportTerminal(it); returned = it }
            }
            terminal?.let { return resumeReturn(live, it) }
            // A prior failed release or failed reservation occurred before any possible
            // dispatch if this exact step is not submitted. Finish that data operation first.
            if (stage == Stage.SEND && !step.submitted && checkpoint != null &&
                !releaseKnownNonDispatch()) return finishUnavailable(live, "IMAGE_RESERVATION_UNCONFIRMED", PrivateFollowUpResult.Status.FAILED)
            recoverBeforeSend(live)
            while (active(live)) {
                val previousStage = stage
                val previouslySubmitted = step.submitted
                releaseRoots()
                when (stage) {
                    Stage.OPEN -> {
                        if (baseline == null || !step.submitted) {
                            val page = readRoot({ active(live) }, accept = ::original) ?: return finishUnavailable(live, "CHAT_UNCONFIRMED")
                            baseline = ImageSendEvidence.baseline(page)
                            if (baseline == null || ImageAlbumPage.entry(page) == null) {
                                val fresh = nav.confirmed({ active(live) }, page, ::original).owned() ?: return finishUnavailable(live, "CHAT_UNCONFIRMED")
                                baseline = ImageSendEvidence.baseline(fresh)
                                val reason = when {
                                    baseline == null -> "IMAGE_BASELINE_UNAVAILABLE"
                                    ImageAlbumPage.entry(fresh) == null -> "IMAGE_ENTRY_UNAVAILABLE"
                                    else -> null
                                }
                                if (reason != null)
                                    return handBack(live, fresh, PrivateFollowUpResult(PrivateFollowUpResult.Status.FAILED, true, reason))
                            }
                            originalWindow = page.windowId
                        }
                        val arrived = move(live, { p -> if (original(p)) ImageAlbumPage.entry(p) else null },
                            { ImageAlbumPage.selector(it) != null }) ?: return finishUnavailable(live, "ALBUM_UNCONFIRMED")
                        if (ImageAlbumPage.selector(arrived) == null) return noProgress(live, arrived)
                        albumWindow = arrived.windowId
                        next(Stage.DIRECTORY)
                    }
                    Stage.DIRECTORY -> {
                        val arrived = move(live, { p -> if (p.windowId == albumWindow) ImageAlbumPage.selector(p) else null },
                            { directory(it) != null }) ?: return finishUnavailable(live, "DIRECTORY_UNCONFIRMED")
                        if (directory(arrived) == null) return noProgress(live, arrived)
                        next(Stage.FREEDOM)
                    }
                    Stage.FREEDOM -> {
                        val arrived = move(live, ::directory, ImageAlbumPage::freedom)
                            ?: return finishUnavailable(live, "FREEDOM_UNCONFIRMED")
                        if (!ImageAlbumPage.freedom(arrived)) return noProgress(live, arrived)
                        albumWindow = arrived.windowId
                        next(Stage.SELECT)
                    }
                    Stage.SELECT -> {
                        val arrived = move(live, { p ->
                            if (p.windowId != albumWindow) null
                            else ImageAlbumPage.select(p, selectionRetried)
                        }, { p -> p.windowId == albumWindow && ImageAlbumPage.send(p) != null })
                            ?: return finishUnavailable(live, "SELECTION_UNCONFIRMED")
                        if (arrived.windowId != albumWindow || ImageAlbumPage.send(arrived) == null)
                            return noProgress(live, arrived)
                        next(Stage.SEND)
                    }
                    Stage.SEND -> {
                        // No repeat after a possible send. NOT_DISPATCHED is the only rearm.
                        if (!step.submitted) {
                            val locate: (AccessibilityNodeInfo) -> Rect? = {
                                if (it.windowId == albumWindow) ImageAlbumPage.send(it) else null
                            }
                            val page = readRoot({ active(live) }) { locate(it) != null } ?: return finishUnavailable(live, "SEND_TARGET_UNCONFIRMED")
                            val target = locate(page) ?: return finishUnavailable(live, "SEND_TARGET_UNCONFIRMED")
                            // Write ahead once at the irreversible send boundary; no old action is replayed.
                            val saved = checkpoint ?: ImageSendEvidence.checkpoint(id, checkNotNull(baseline))
                                .also { checkpoint = it }
                            if (!reserveImage(saved)) return finishUnavailable(live, "IMAGE_RESERVATION_UNCONFIRMED", PrivateFollowUpResult.Status.FAILED)
                            if (actionConsumer.tap({ active(live) }, page, target, step, locate) == GestureStatus.NOT_DISPATCHED) {
                                if (!releaseKnownNonDispatch()) return finishUnavailable(live, "IMAGE_RESERVATION_UNCONFIRMED", PrivateFollowUpResult.Status.FAILED)
                                return finishUnavailable(live, "SEND_NOT_DISPATCHED", PrivateFollowUpResult.Status.FAILED)
                            }
                        }
                        if (!step.submitted) {
                            if (!releaseKnownNonDispatch()) return finishUnavailable(live, "IMAGE_RESERVATION_UNCONFIRMED", PrivateFollowUpResult.Status.FAILED)
                            return finishUnavailable(live, "SEND_DISPATCH_UNCONFIRMED")
                        }
                        // Retain the exact step until its late receipt settles. It may still
                        // prove non-dispatch; merely returning from tap() is not that proof.
                        sendAttempt = step
                        next(Stage.VERIFY)
                    }
                    Stage.VERIFY -> {
                        val attempt = sendAttempt
                        if (restoredCheckpoint == null && attempt == null) return finishUnavailable(live, "SEND_DISPATCH_UNCONFIRMED")
                        if (attempt != null && !attempt.submitted && attempt.status == GestureStatus.NOT_DISPATCHED) {
                            if (!releaseKnownNonDispatch()) return finishUnavailable(live, "IMAGE_RESERVATION_UNCONFIRMED", PrivateFollowUpResult.Status.FAILED)
                            actionConsumer.retire(attempt)
                            sendAttempt = null
                            next(Stage.SEND)
                            return finishUnavailable(live, "SEND_NOT_DISPATCHED", PrivateFollowUpResult.Status.FAILED)
                        }
                        val page = readRoot({ active(live) }, ::original) ?: return finishUnavailable(live, "IMAGE_RETURN_UNCONFIRMED")
                        val evidence = proof(page) ?: return handBackUnknown(live, page)
                        when (evidence.status) {
                            ImageSendEvidence.Status.SUCCESS -> next(Stage.DONE)
                            ImageSendEvidence.Status.SENDING -> return handBackUnknown(live, page, "IMAGE_SENDING")
                            ImageSendEvidence.Status.FAILED -> {
                                if (ImageSendEvidence.offline(page)) return handBackUnknown(live, page, "IMAGE_OFFLINE")
                                // A write-ahead record is not a completed send-button receipt.
                                // Restore may read evidence, never initiate a resend of an old message.
                                if (restoredCheckpoint != null || attempt?.status != GestureStatus.COMPLETED)
                                    return handBackUnknown(live, page, "IMAGE_RETRY_SEND_UNCONFIRMED")
                                if (retryUsed) return handBackUnknown(live, page, "IMAGE_RETRY_EXHAUSTED")
                                retryUsed = true
                                next(Stage.RETRY_OPEN)
                            }
                            ImageSendEvidence.Status.UNKNOWN -> {
                                // The historical crop classifier only promotes positive success here.
                                val visual = readImageStatus(page, evidence, live)
                                if (visual != MessageParser.ImageStatus.SUCCESS) return handBackUnknown(live, page)
                                val fresh = readRoot({ active(live) }, ::original) ?: return finishUnavailable(live, "IMAGE_RESULT_UNKNOWN")
                                if (proof(fresh) != evidence) return handBackUnknown(live, fresh)
                                next(Stage.DONE)
                            }
                        }
                    }
                    Stage.RETRY_OPEN -> {
                        if (step.submitted) {
                            val settled = nav.settledTransition({ active(live) }, ::original) {
                                ImageSendEvidence.retryConfirm(it) != null
                            }.owned() ?: return finishUnavailable(live, "RETRY_DIALOG_UNCONFIRMED")
                            if (original(settled)) {
                                return handBackUnknown(live, settled, "IMAGE_RETRY_NO_PROGRESS")
                            } else {
                                // A modal is never adopted without the exact failed-row action receipt.
                                if (step.status != GestureStatus.COMPLETED) return finishUnavailable(live, "RETRY_DIALOG_UNOWNED")
                                retryWindow = settled.windowId
                                next(Stage.RETRY_CONFIRM)
                            }
                        } else {
                            val locate: (AccessibilityNodeInfo) -> Rect? = { p ->
                                if (ImageSendEvidence.offline(p)) null else proof(p)
                                    ?.takeIf { it.status == ImageSendEvidence.Status.FAILED }?.bounds
                            }
                            val page = readRoot({ active(live) }, ::original) ?: return finishUnavailable(live, "RETRY_TARGET_UNCONFIRMED")
                            if (proof(page)?.status == ImageSendEvidence.Status.SUCCESS) {
                                next(Stage.DONE)
                            } else {
                                val target = locate(page) ?: return handBackUnknown(live, page,
                                    if (ImageSendEvidence.offline(page)) "IMAGE_OFFLINE" else "IMAGE_RESULT_UNKNOWN")
                                if (actionConsumer.tap({ active(live) }, page, target, step, locate) == GestureStatus.NOT_DISPATCHED)
                                    return finishUnavailable(live, "RETRY_NOT_DISPATCHED")
                            }
                        }
                    }
                    Stage.RETRY_CONFIRM -> {
                        val locate: (AccessibilityNodeInfo) -> Rect? = {
                            if (it.windowId == retryWindow) ImageSendEvidence.retryConfirm(it) else null
                        }
                        if (!step.submitted) {
                            val page = readRoot({ active(live) }) { locate(it) != null } ?: return finishUnavailable(live, "RETRY_CONFIRM_UNCONFIRMED")
                            val target = locate(page) ?: return finishUnavailable(live, "RETRY_CONFIRM_UNCONFIRMED")
                            if (actionConsumer.tap({ active(live) }, page, target, step, locate) == GestureStatus.NOT_DISPATCHED)
                                return finishUnavailable(live, "RETRY_CONFIRM_NOT_DISPATCHED")
                        }
                        // An unchanged modal is not permission to repeat confirmation.
                        val settled = nav.settledTransition({ active(live) }, { locate(it) != null }, ::original).owned()
                            ?: return finishUnavailable(live, "RETRY_RESULT_UNCONFIRMED")
                        if (original(settled)) {
                            retryWindow = null
                            next(Stage.VERIFY)
                        } else {
                            return handBack(live, settled, PrivateFollowUpResult(PrivateFollowUpResult.Status.UNKNOWN,
                                false, "IMAGE_RETRY_CONFIRM_NO_PROGRESS"))
                        }
                    }
                    Stage.DONE -> {
                        val page = readRoot({ active(live) }, ::original) ?: return finishUnavailable(live, "IMAGE_RETURN_UNCONFIRMED")
                        return handBack(live, page, PrivateFollowUpResult(PrivateFollowUpResult.Status.COMPLETED, true, "IMAGE_SENT_RETURNED"))
                    }
                }
                if (stage == previousStage && (previouslySubmitted || !step.submitted))
                    return pending("IMAGE_PROGRESS")
            }
            actionConsumer.retire(step)
            sendAttempt?.let(actionConsumer::retire)
            return PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "STOPPED")
                .also { reportTerminal(it); returned = it }
        } catch (e: ConversationDataException) {
            return finishUnavailable(live, "IMAGE_DATA_" + e.code.name,
                if (sendAttempt == null && !step.submitted && restoredCheckpoint == null)
                    PrivateFollowUpResult.Status.FAILED else PrivateFollowUpResult.Status.UNKNOWN)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            actionConsumer.retire(step)
            sendAttempt?.let(actionConsumer::retire)
            return PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "INTERRUPTED")
                .also { reportTerminal(it); returned = it }
        } finally {
            releaseRoots()
            busy.set(false)
        }
    }
}

/** Only the local album components required for the current action. */
@Suppress("DEPRECATION")
internal object ImageAlbumPage {
    private fun unique(tree: PageTree, id: String, kind: String): Entry? =
        tree.find(id)?.singleOrNull { it.kind == kind && tree.usable(it) }

    fun entry(page: AccessibilityNodeInfo): Rect? = PageTree.read(page)?.use {
        unique(it, "message_btn_selectpic", "ImageView")?.node?.bounds
    }

    fun selector(page: AccessibilityNodeInfo): Rect? = PageTree.read(page)?.use { tree ->
        val title = unique(tree, "tab_title", "TextView")?.takeIf { it.label().isNotBlank() } ?: return@use null
        val control = (listOf(title.node) + title.parents.asReversed().take(3))
            .firstOrNull { it.isClickable } ?: return@use null
        val entry = if (control == title.node) title else Entry(control, title.parents.takeWhile { it != control })
        control.bounds.takeIf { tree.usable(entry) && it.contains(title.node.bounds) }
    }

    fun directory(page: AccessibilityNodeInfo): Rect? = PageTree.read(page)?.use { tree ->
        // The caller has proved the child directory window. Search the exact album label,
        // not unrelated rows, and confirm actual ancestry before using its geometry.
        val matches = page.findAccessibilityNodeInfosByText("Freedom")
        try {
            val candidates = ArrayList<Rect>()
            for (node in matches) {
                if (!node.isVisibleToUser || !node.isEnabled || node.protectedText()) continue
                if (node.packageName?.toString() != MOMO || node.windowId != page.windowId) return@use null
                val parents = ArrayList<AccessibilityNodeInfo>()
                val acquired = ArrayList<AccessibilityNodeInfo>()
                try {
                    var current = node
                    while (current != page) {
                        if (parents.size >= 64) return@use null
                        val parent = current.parent ?: return@use null
                        acquired += parent
                        if (parent.packageName?.toString() != MOMO || parent.windowId != page.windowId ||
                            parents.any { it == parent }) return@use null
                        parents += parent
                        current = parent
                    }
                    val entry = Entry(node, parents.asReversed())
                    if (tree.usable(entry) && entry.textAvailable() &&
                        entry.text()?.trim()?.equals("Freedom", true) == true) candidates += node.bounds
                    if (candidates.size > 1) return@use null
                } finally { acquired.asReversed().forEach { if (it !== page) it.recycle() } }
            }
            candidates.singleOrNull()
        } finally { matches.forEach { if (it !== page) it.recycle() } }
    }

    fun freedom(page: AccessibilityNodeInfo): Boolean = PageTree.read(page)?.use {
        unique(it, "tab_title", "TextView")?.label()?.equals("Freedom", true)
    } == true

    private fun count(text: String?): Int? {
        val value = text?.trim()?.replace('（', '(')?.replace('）', ')') ?: return null
        if (value == "发送") return 0
        return Regex("^发送\\(([0-9]+)\\)$").matchEntire(value)?.groupValues?.get(1)?.toIntOrNull()
    }

    fun select(page: AccessibilityNodeInfo, requireZero: Boolean): Rect? = PageTree.read(page)?.use { tree ->
        if (unique(tree, "tab_title", "TextView")?.label()?.equals("Freedom", true) != true) return@use null
        val finish = tree.find("finish")?.singleOrNull { it.kind == "TextView" && it.node.isVisibleToUser }
        val n = count(finish?.text())
        if (requireZero && n != 0 || n != null && n > 0) return@use null
        unique(tree, "iv_item_select", "View")?.takeIf { it.node.isClickable }?.node?.bounds
    }

    fun send(page: AccessibilityNodeInfo): Rect? = PageTree.read(page)?.use { tree ->
        if (unique(tree, "tab_title", "TextView")?.label()?.equals("Freedom", true) != true) return@use null
        unique(tree, "finish", "TextView")?.takeIf { it.node.isClickable && count(it.text()) == 1 }?.node?.bounds
    }
}
