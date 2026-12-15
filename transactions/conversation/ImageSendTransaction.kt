package com.freedom.transactions.conversation

import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.AccessibilityClient
import com.freedom.accessibility.api.PageSnapshot
import com.freedom.conversation.api.ConversationDataException
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.GestureApi
import com.freedom.message.api.MessageParser
import com.freedom.transactions.message.ImageSendEvidence
import com.freedom.accessibility.api.AccessibilityAuthorization
import com.freedom.transactions.navigation.Navigation
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.page.*
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** A single configured Freedom image, selected by the direct conversation caller. */
internal class ImageSendTransaction(
    private val accessibility: AccessibilityClient,
    private val gestureTool: GestureApi,
    private val readImageStatus: (PageSnapshot, ScreenBounds, Boolean, () -> Boolean) -> MessageParser.ImageStatus,
    private val restoredCheckpoint: String?,
    private val reserveImage: (String) -> Boolean,
    private val releaseImage: (String) -> Boolean,
    private val parentMatches: (PageSnapshot) -> Boolean,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null
) : PrivateFollowUpTransaction {
    private val id = UUID.randomUUID().toString()
    private val connection = accessibility.status()
    private val actionConsumer = TransactionAction(accessibility, gestureTool, origin = { "image-send-$id" }, observeAction = observeAction)
    private val nav = Navigation(accessibility, actionConsumer)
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

    private fun active(live: () -> Boolean): Boolean {
        if (Thread.currentThread().isInterrupted || !live()) return false
        val status = accessibility.status()
        return status.authorization == AccessibilityAuthorization.GRANTED &&
            status.bound && status.initialized && status.configurationApplied &&
            status.connectionGeneration == connection.connectionGeneration &&
            status.configurationGeneration == connection.configurationGeneration &&
            status.interruptCount == connection.interruptCount
    }

    private fun directory(page: PageSnapshot) = albumWindow?.let {
        if (page.window.windowId != it) ImageAlbumPage.directory(page) else null
    }
    private fun original(page: PageSnapshot) =
        (originalWindow == null || page.window.windowId == originalWindow) && parentMatches(page)

    private fun next(value: Stage) {
        // The irreversible send keeps its exact receipt association across VERIFY.
        if (step !== sendAttempt) actionConsumer.retire(step)
        stage = value
        step = ActionStep()
    }
    private fun pending(reason: String) = PrivateFollowUpResult(PrivateFollowUpResult.Status.UNKNOWN, false, reason, finished = false)
    private fun proof(page: PageSnapshot): ImageSendEvidence.Proof? =
        if (original(page)) baseline?.let { ImageSendEvidence.appended(page, it) } else null

    private fun releaseKnownNonDispatch(): Boolean {
        val reserved = checkpoint ?: return true
        if (!releaseImage(reserved)) return false
        checkpoint = null
        return true
    }

    private fun handBack(live: () -> Boolean, page: PageSnapshot?, result: PrivateFollowUpResult): PrivateFollowUpResult {
        terminal = result
        if (!active(live) || !actionConsumer.isDrained()) return pending("RETURN_PENDING")
        if (result.returnedToParent && (page == null || !original(page) || !page.isCurrent(accessibility.status())))
            return pending("RETURN_PENDING")
        terminal = null
        actionConsumer.retire(step)
        sendAttempt?.let(actionConsumer::retire)
        returned = result
        return result
    }

    /** The existing bounded read/return failed. No new action follows this terminal decision. */
    private fun finishUnavailable(live: () -> Boolean, reason: String,
                                  status: PrivateFollowUpResult.Status = PrivateFollowUpResult.Status.UNKNOWN): PrivateFollowUpResult {
        val page = nav.confirmed({ active(live) }, accept = ::original)
        return handBack(live, page, PrivateFollowUpResult(status, page != null, reason))
    }

    private fun resumeReturn(live: () -> Boolean, result: PrivateFollowUpResult): PrivateFollowUpResult {
        val page = if (result.returnedToParent) nav.confirmed({ active(live) }, accept = ::original) else null
        val actual = if (result.returnedToParent && page == null)
            PrivateFollowUpResult(if (result.status == PrivateFollowUpResult.Status.COMPLETED) PrivateFollowUpResult.Status.UNKNOWN else result.status,
                false, result.reason) else result
        return handBack(live, page, actual)
    }

    /** The image may have been sent. Retain its durable boundary and return only
     * after the actual original chat is observed; the parent can defer this visit. */
    private fun handBackUnknown(live: () -> Boolean, page: PageSnapshot,
                                reason: String = "IMAGE_RESULT_UNKNOWN"): PrivateFollowUpResult =
        handBack(live, page, PrivateFollowUpResult(PrivateFollowUpResult.Status.UNKNOWN, true, reason))

    private fun move(live: () -> Boolean, locate: (PageSnapshot) -> ScreenBounds?,
                     arrived: (PageSnapshot) -> Boolean): PageSnapshot? {
        val source: (PageSnapshot) -> Boolean = { locate(it) != null && !arrived(it) }
        if (step.submitted) return nav.settledTransition({ active(live) }, source, arrived)
        val page = nav.readExistingOrFresh({ active(live) }, accept = source) ?: return null
        val target = locate(page) ?: return null
        if (actionConsumer.tap({ active(live) }, page, target, step) { p -> if (source(p)) locate(p) else null } ==
            GestureStatus.NOT_DISPATCHED) return null
        return nav.settledTransition({ active(live) }, source, arrived)
    }

    /** Stable unchanged source is not permission to replay the same forward action.
     * A false return conveys no parent-page proof; physical drain is still required. */
    private fun noProgress(live: () -> Boolean, page: PageSnapshot): PrivateFollowUpResult =
        handBack(live, page, PrivateFollowUpResult(
            if (step.status == GestureStatus.COMPLETED) PrivateFollowUpResult.Status.FAILED else PrivateFollowUpResult.Status.UNKNOWN,
            original(page), "IMAGE_" + stage.name + "_NO_PROGRESS"))

    /** Before the irreversible send, a positively restored original chat may reopen
     * the album. A possible send is never replayed from a returned chat. */
    private fun recoverBeforeSend(live: () -> Boolean) {
        if (stage !in setOf(Stage.DIRECTORY, Stage.FREEDOM, Stage.SELECT, Stage.SEND) ||
            stage == Stage.SEND && (step.submitted || checkpoint != null)) return
        val page = nav.readCurrentOnce { active(live) } ?: return
        if (original(page) && nav.confirmed({ active(live) }, page, ::original) != null) {
            albumWindow = null
            baseline = null // No send was reserved; the next attempt uses the actual new tail.
            selectionRetried = false
            next(Stage.OPEN)
        } else if (stage == Stage.FREEDOM && page.window.windowId == albumWindow &&
            !ImageAlbumPage.freedom(page) && ImageAlbumPage.selector(page) != null &&
            nav.confirmed({ active(live) }, page) { it.window.windowId == albumWindow &&
                !ImageAlbumPage.freedom(it) && ImageAlbumPage.selector(it) != null } != null) {
            next(Stage.DIRECTORY)
        } else if (stage == Stage.SEND && page.window.windowId == albumWindow &&
            ImageAlbumPage.select(page, true) != null &&
            nav.confirmed({ active(live) }, page) { it.window.windowId == albumWindow && ImageAlbumPage.select(it, true) != null } != null) {
            selectionRetried = true
            next(Stage.SELECT)
        }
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
                    .also { returned = it }
            }
            terminal?.let { return resumeReturn(live, it) }
            // A prior failed release or failed reservation occurred before any possible
            // dispatch if this exact step is not submitted. Finish that data operation first.
            if (stage == Stage.SEND && !step.submitted && checkpoint != null &&
                !releaseKnownNonDispatch()) return finishUnavailable(live, "IMAGE_RESERVATION_UNCONFIRMED", PrivateFollowUpResult.Status.FAILED)
            recoverBeforeSend(live)
            repeat(8) {
                when (stage) {
                    Stage.OPEN -> {
                        if (baseline == null || !step.submitted) {
                            val page = nav.readExistingOrFresh({ active(live) }, accept = ::original) ?: return finishUnavailable(live, "CHAT_UNCONFIRMED")
                            baseline = ImageSendEvidence.baseline(page)
                            if (baseline == null || ImageAlbumPage.entry(page) == null) {
                                val fresh = nav.confirmed({ active(live) }, page, ::original) ?: return finishUnavailable(live, "CHAT_UNCONFIRMED")
                                baseline = ImageSendEvidence.baseline(fresh)
                                val reason = when {
                                    baseline == null -> "IMAGE_BASELINE_UNAVAILABLE"
                                    ImageAlbumPage.entry(fresh) == null -> "IMAGE_ENTRY_UNAVAILABLE"
                                    else -> null
                                }
                                if (reason != null)
                                    return handBack(live, fresh, PrivateFollowUpResult(PrivateFollowUpResult.Status.FAILED, true, reason))
                            }
                            originalWindow = page.window.windowId
                        }
                        val arrived = move(live, { p -> if (original(p)) ImageAlbumPage.entry(p) else null },
                            { ImageAlbumPage.selector(it) != null }) ?: return finishUnavailable(live, "ALBUM_UNCONFIRMED")
                        if (ImageAlbumPage.selector(arrived) == null) return noProgress(live, arrived)
                        albumWindow = arrived.window.windowId
                        next(Stage.DIRECTORY)
                    }
                    Stage.DIRECTORY -> {
                        val arrived = move(live, { p -> if (p.window.windowId == albumWindow) ImageAlbumPage.selector(p) else null },
                            { directory(it) != null }) ?: return finishUnavailable(live, "DIRECTORY_UNCONFIRMED")
                        if (directory(arrived) == null) return noProgress(live, arrived)
                        next(Stage.FREEDOM)
                    }
                    Stage.FREEDOM -> {
                        val arrived = move(live, ::directory, ImageAlbumPage::freedom)
                            ?: return finishUnavailable(live, "FREEDOM_UNCONFIRMED")
                        if (!ImageAlbumPage.freedom(arrived)) return noProgress(live, arrived)
                        albumWindow = arrived.window.windowId
                        next(Stage.SELECT)
                    }
                    Stage.SELECT -> {
                        val arrived = move(live, { p ->
                            if (p.window.windowId != albumWindow) null
                            else ImageAlbumPage.select(p, selectionRetried)
                        }, { p -> p.window.windowId == albumWindow && ImageAlbumPage.send(p) != null })
                            ?: return finishUnavailable(live, "SELECTION_UNCONFIRMED")
                        if (arrived.window.windowId != albumWindow || ImageAlbumPage.send(arrived) == null)
                            return noProgress(live, arrived)
                        next(Stage.SEND)
                    }
                    Stage.SEND -> {
                        // No repeat after a possible send. NOT_DISPATCHED is the only rearm.
                        if (!step.submitted) {
                            val locate: (PageSnapshot) -> ScreenBounds? = {
                                if (it.window.windowId == albumWindow) ImageAlbumPage.send(it) else null
                            }
                            val page = nav.read({ active(live) }) { locate(it) != null } ?: return finishUnavailable(live, "SEND_TARGET_UNCONFIRMED")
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
                        val page = nav.read({ active(live) }, ::original) ?: return finishUnavailable(live, "IMAGE_RETURN_UNCONFIRMED")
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
                                val visual = readImageStatus(page, evidence.bounds, evidence.clickable) { active(live) && page.isCurrent(accessibility.status()) }
                                if (visual != MessageParser.ImageStatus.SUCCESS) return handBackUnknown(live, page)
                                val fresh = nav.read({ active(live) }, ::original) ?: return finishUnavailable(live, "IMAGE_RESULT_UNKNOWN")
                                if (proof(fresh) != evidence) return handBackUnknown(live, fresh)
                                next(Stage.DONE)
                            }
                        }
                    }
                    Stage.RETRY_OPEN -> {
                        if (step.submitted) {
                            val settled = nav.settledTransition({ active(live) }, ::original) {
                                ImageSendEvidence.retryConfirm(it) != null
                            } ?: return finishUnavailable(live, "RETRY_DIALOG_UNCONFIRMED")
                            if (original(settled)) {
                                return handBackUnknown(live, settled, "IMAGE_RETRY_NO_PROGRESS")
                            } else {
                                // A modal is never adopted without the exact failed-row action receipt.
                                if (step.status != GestureStatus.COMPLETED) return finishUnavailable(live, "RETRY_DIALOG_UNOWNED")
                                retryWindow = settled.window.windowId
                                next(Stage.RETRY_CONFIRM)
                            }
                        } else {
                            val locate: (PageSnapshot) -> ScreenBounds? = { p ->
                                if (ImageSendEvidence.offline(p)) null else proof(p)
                                    ?.takeIf { it.status == ImageSendEvidence.Status.FAILED }?.bounds
                            }
                            val page = nav.read({ active(live) }, ::original) ?: return finishUnavailable(live, "RETRY_TARGET_UNCONFIRMED")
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
                        val locate: (PageSnapshot) -> ScreenBounds? = {
                            if (it.window.windowId == retryWindow) ImageSendEvidence.retryConfirm(it) else null
                        }
                        if (!step.submitted) {
                            val page = nav.read({ active(live) }) { locate(it) != null } ?: return finishUnavailable(live, "RETRY_CONFIRM_UNCONFIRMED")
                            val target = locate(page) ?: return finishUnavailable(live, "RETRY_CONFIRM_UNCONFIRMED")
                            if (actionConsumer.tap({ active(live) }, page, target, step, locate) == GestureStatus.NOT_DISPATCHED)
                                return finishUnavailable(live, "RETRY_CONFIRM_NOT_DISPATCHED")
                        }
                        // An unchanged modal is not permission to repeat confirmation.
                        val settled = nav.settledTransition({ active(live) }, { locate(it) != null }, ::original)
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
                        val page = nav.read({ active(live) }, ::original) ?: return finishUnavailable(live, "IMAGE_RETURN_UNCONFIRMED")
                        return handBack(live, page, PrivateFollowUpResult(PrivateFollowUpResult.Status.COMPLETED, true, "IMAGE_SENT_RETURNED"))
                    }
                }
            }
            return pending("IMAGE_PROGRESS")
        } catch (e: ConversationDataException) {
            return finishUnavailable(live, "IMAGE_DATA_" + e.code.name,
                if (sendAttempt == null && !step.submitted && restoredCheckpoint == null)
                    PrivateFollowUpResult.Status.FAILED else PrivateFollowUpResult.Status.UNKNOWN)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            actionConsumer.retire(step)
            sendAttempt?.let(actionConsumer::retire)
            return PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "INTERRUPTED")
                .also { returned = it }
        } finally {
            busy.set(false)
        }
    }
}

/** Only the local album components required for the current action. */
internal object ImageAlbumPage {
    private fun unique(tree: PageTree, id: String, kind: String): Entry? =
        tree.entries.singleOrNull { it.id == id && it.kind == kind && tree.usable(it) }

    fun entry(page: PageSnapshot): ScreenBounds? = PageTree.read(page, requireText = false)?.let {
        unique(it, "message_btn_selectpic", "ImageView")?.node?.bounds
    }
    fun selector(page: PageSnapshot): ScreenBounds? {
        val tree = PageTree.read(page) ?: return null
        val title = unique(tree, "tab_title", "TextView")?.takeIf { it.label().isNotBlank() } ?: return null
        // The observed selector is the title or its nearest clickable ancestor.
        val candidates = listOf(title.node) + title.parents.asReversed().take(3)
        val control = candidates.firstOrNull { it.clickable } ?: return null
        val entry = tree.entries.singleOrNull { it.node === control } ?: return null
        return control.bounds.takeIf { tree.usable(entry) && it.contains(title.node.bounds) }
    }
    fun directory(page: PageSnapshot): ScreenBounds? {
        val tree = PageTree.read(page) ?: return null
        // The caller has already opened the directory and established its new
        // child window. PP-DEV clicks the unique Freedom label, not the entire row.
        return tree.entries.singleOrNull { tree.usable(it) &&
            it.node.text?.trim()?.equals("Freedom", true) == true }?.node?.bounds
    }
    fun freedom(page: PageSnapshot): Boolean = PageTree.read(page)?.let {
        unique(it, "tab_title", "TextView")?.label()?.equals("Freedom", true)
    } == true
    private fun count(text: String?): Int? {
        val value = text?.trim()?.replace('（', '(')?.replace('）', ')') ?: return null
        if (value == "发送") return 0
        return Regex("^发送\\(([0-9]+)\\)$").matchEntire(value)?.groupValues?.get(1)?.toIntOrNull()
    }
    fun select(page: PageSnapshot, requireZero: Boolean): ScreenBounds? {
        val tree = PageTree.read(page) ?: return null
        if (unique(tree, "tab_title", "TextView")?.label()?.equals("Freedom", true) != true) return null
        val finish = tree.visible.singleOrNull { it.id == "finish" && it.kind == "TextView" }
        val n = count(finish?.node?.text)
        if (requireZero && n != 0 || n != null && n > 0) return null
        return unique(tree, "iv_item_select", "View")?.takeIf { it.node.clickable }?.node?.bounds
    }
    fun send(page: PageSnapshot): ScreenBounds? {
        val tree = PageTree.read(page) ?: return null
        if (unique(tree, "tab_title", "TextView")?.label()?.equals("Freedom", true) != true) return null
        return unique(tree, "finish", "TextView")?.takeIf { it.node.clickable && count(it.node.text) == 1 }?.node?.bounds
    }
}
