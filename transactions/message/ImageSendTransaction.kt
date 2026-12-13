package com.freedom.transactions.message

import android.os.Looper
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.gesture.api.GestureStatus
import com.freedom.message.api.MessageParser
import com.freedom.runtime.api.*
import com.freedom.transactions.navigation.*
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** A single configured Freedom image, authorized by the conversation parent. */
internal class ImageSendTransaction(
    private val runtime: PublicRuntime,
    private val capture: CaptureRuntime,
    private val parentMatches: (PageSnapshot) -> Boolean
) : RuntimeTransaction {
    override val id = UUID.randomUUID().toString()
    override val needsPageText = true
    private val nav = Navigation(runtime)
    private val busy = AtomicBoolean()
    private enum class Stage { OPEN, DIRECTORY, FREEDOM, SELECT, SEND, VERIFY, RETRY_OPEN, RETRY_CONFIRM, DONE }
    private var stage = Stage.OPEN
    private var step = ActionStep()
    private var owner: ChildAuthorization? = null
    private var baseline: ImageSendEvidence.Baseline? = null
    private var albumWindow: Int? = null
    private var originalWindow: Int? = null
    private var selectionRetried = false
    private var retryWindow: Int? = null
    private var returned: ChildResult? = null

    override fun onActionResult(receipt: RuntimeActionReceipt) = nav.receipt(receipt)

    private fun directory(page: PageSnapshot) = albumWindow?.let {
        if (page.window.windowId != it) ImageAlbumPage.directory(page) else null
    }
    private fun original(page: PageSnapshot) =
        (originalWindow == null || page.window.windowId == originalWindow) && parentMatches(page)

    override fun confirmsScopedPage(page: PageSnapshot): Boolean = when (stage) {
        Stage.OPEN -> original(page) || ImageAlbumPage.selector(page) != null
        Stage.DIRECTORY -> ImageAlbumPage.selector(page) != null || directory(page) != null
        Stage.FREEDOM -> directory(page) != null || ImageAlbumPage.freedom(page)
        Stage.SELECT, Stage.SEND -> ImageAlbumPage.freedom(page) || original(page)
        Stage.VERIFY, Stage.RETRY_OPEN, Stage.RETRY_CONFIRM -> original(page) || ImageSendEvidence.retryConfirm(page) != null
        Stage.DONE -> original(page)
    }

    private fun next(value: Stage) {
        stage = value
        step = ActionStep()
    }
    private fun pending(reason: String) = ChildResult(ChildResult.Status.UNKNOWN, false, reason)
    private fun proof(page: PageSnapshot): ImageSendEvidence.Proof? =
        if (original(page)) baseline?.let { ImageSendEvidence.appended(page, it) } else null

    private fun move(auth: ChildAuthorization, locate: (PageSnapshot) -> ScreenBounds?,
                     arrived: (PageSnapshot) -> Boolean): PageSnapshot? {
        val source: (PageSnapshot) -> Boolean = { locate(it) != null && !arrived(it) }
        if (step.submitted) {
            val settled = nav.settledTransition(auth, source, arrived) ?: return null
            if (arrived(settled)) return settled
            if (stage == Stage.SELECT) selectionRetried = true
            step = ActionStep()
        }
        val page = nav.readExistingOrFresh(auth, source) ?: return null
        val target = locate(page) ?: return null
        if (nav.tap(auth, page, target, step) { p -> if (source(p)) locate(p) else null } ==
            GestureStatus.NOT_DISPATCHED) return null
        return nav.settledTransition(auth, source, arrived)?.takeIf(arrived)
    }

    /** Before the irreversible send, a positively restored original chat may reopen
     * the album. A possible send is never replayed from a returned chat. */
    private fun recoverBeforeSend(auth: ChildAuthorization) {
        if (stage !in setOf(Stage.DIRECTORY, Stage.FREEDOM, Stage.SELECT, Stage.SEND) ||
            stage == Stage.SEND && step.submitted) return
        val page = runtime.currentPage(auth) ?: return
        if (original(page) && nav.confirmed(auth, page, ::original) != null) {
            albumWindow = null
            selectionRetried = false
            next(Stage.OPEN)
        }
    }

    fun execute(auth: ChildAuthorization): ChildResult {
        if (Looper.myLooper() == Looper.getMainLooper() || auth.owner != id ||
            !busy.compareAndSet(false, true)) return pending("WORKER_OR_INVOCATION_BUSY")
        try {
            if (owner != null && owner !== auth || !nav.active(auth))
                return ChildResult(ChildResult.Status.CANCELLED, false, "AUTH_REVOKED")
            owner = auth
            returned?.let { return it }
            recoverBeforeSend(auth)
            repeat(8) {
                when (stage) {
                    Stage.OPEN -> {
                        if (baseline == null) {
                            val page = nav.readExistingOrFresh(auth, ::original) ?: return pending("CHAT_PENDING")
                            baseline = ImageSendEvidence.baseline(page) ?: return pending("IMAGE_BASELINE_PENDING")
                            originalWindow = page.window.windowId
                        }
                        val arrived = move(auth, { p -> if (original(p)) ImageAlbumPage.entry(p) else null },
                            { ImageAlbumPage.selector(it) != null }) ?: return pending("ALBUM_PENDING")
                        albumWindow = arrived.window.windowId
                        next(Stage.DIRECTORY)
                    }
                    Stage.DIRECTORY -> {
                        move(auth, { p -> if (p.window.windowId == albumWindow) ImageAlbumPage.selector(p) else null },
                            { directory(it) != null }) ?: return pending("DIRECTORY_PENDING")
                        next(Stage.FREEDOM)
                    }
                    Stage.FREEDOM -> {
                        val arrived = move(auth, ::directory, ImageAlbumPage::freedom)
                            ?: return pending("FREEDOM_PENDING")
                        albumWindow = arrived.window.windowId
                        next(Stage.SELECT)
                    }
                    Stage.SELECT -> {
                        move(auth, { p ->
                            if (p.window.windowId != albumWindow) null
                            else ImageAlbumPage.select(p, selectionRetried)
                        }, { p -> p.window.windowId == albumWindow && ImageAlbumPage.send(p) != null })
                            ?: return pending("SELECTION_PENDING")
                        next(Stage.SEND)
                    }
                    Stage.SEND -> {
                        // No repeat after a possible send. NOT_DISPATCHED is the only rearm.
                        if (!step.submitted) {
                            val locate: (PageSnapshot) -> ScreenBounds? = {
                                if (it.window.windowId == albumWindow) ImageAlbumPage.send(it) else null
                            }
                            val page = nav.read(auth) { locate(it) != null } ?: return pending("SEND_TARGET_PENDING")
                            val target = locate(page) ?: return pending("SEND_TARGET_PENDING")
                            if (nav.tap(auth, page, target, step, locate) == GestureStatus.NOT_DISPATCHED)
                                return pending("SEND_NOT_DISPATCHED")
                        }
                        if (!step.submitted || step.rejection != null) return pending("SEND_DISPATCH_UNCONFIRMED")
                        next(Stage.VERIFY)
                    }
                    Stage.VERIFY -> {
                        val page = nav.read(auth, ::original) ?: return pending("IMAGE_RETURN_PENDING")
                        val evidence = proof(page) ?: return pending("IMAGE_RESULT_UNKNOWN")
                        when (evidence.status) {
                            ImageSendEvidence.Status.SUCCESS -> next(Stage.DONE)
                            ImageSendEvidence.Status.SENDING -> return pending("IMAGE_SENDING")
                            ImageSendEvidence.Status.FAILED -> {
                                if (ImageSendEvidence.offline(page)) return pending("IMAGE_OFFLINE")
                                next(Stage.RETRY_OPEN)
                            }
                            ImageSendEvidence.Status.UNKNOWN -> {
                                // The historical crop classifier only promotes positive success here.
                                val visual = MessageParser.imageStatus(page, capture, auth, evidence.bounds, evidence.clickable)
                                if (visual != MessageParser.ImageStatus.SUCCESS) return pending("IMAGE_RESULT_UNKNOWN")
                                val fresh = nav.read(auth, ::original) ?: return pending("IMAGE_RESULT_UNKNOWN")
                                if (proof(fresh) != evidence) return pending("IMAGE_RESULT_UNKNOWN")
                                next(Stage.DONE)
                            }
                        }
                    }
                    Stage.RETRY_OPEN -> {
                        if (step.submitted) {
                            val modal = nav.read(auth) { ImageSendEvidence.retryConfirm(it) != null }
                                ?: return pending("RETRY_DIALOG_PENDING")
                            // A modal is never adopted without the exact failed-row action receipt.
                            if (step.status != GestureStatus.COMPLETED) return pending("RETRY_DIALOG_UNOWNED")
                            retryWindow = modal.window.windowId
                            next(Stage.RETRY_CONFIRM)
                        } else {
                            val locate: (PageSnapshot) -> ScreenBounds? = { p ->
                                if (ImageSendEvidence.offline(p)) null else proof(p)
                                    ?.takeIf { it.status == ImageSendEvidence.Status.FAILED }?.bounds
                            }
                            val page = nav.read(auth, ::original) ?: return pending("RETRY_TARGET_PENDING")
                            if (proof(page)?.status == ImageSendEvidence.Status.SUCCESS) {
                                next(Stage.DONE)
                            } else {
                                val target = locate(page) ?: return pending("RETRY_TARGET_PENDING")
                                if (nav.tap(auth, page, target, step, locate) == GestureStatus.NOT_DISPATCHED)
                                    return pending("RETRY_NOT_DISPATCHED")
                            }
                        }
                    }
                    Stage.RETRY_CONFIRM -> {
                        val locate: (PageSnapshot) -> ScreenBounds? = {
                            if (it.window.windowId == retryWindow) ImageSendEvidence.retryConfirm(it) else null
                        }
                        if (!step.submitted) {
                            val page = nav.read(auth) { locate(it) != null } ?: return pending("RETRY_CONFIRM_PENDING")
                            val target = locate(page) ?: return pending("RETRY_CONFIRM_PENDING")
                            if (nav.tap(auth, page, target, step, locate) == GestureStatus.NOT_DISPATCHED)
                                return pending("RETRY_CONFIRM_NOT_DISPATCHED")
                        }
                        // Do not replay a possibly accepted confirmation on the same modal.
                        nav.read(auth, ::original) ?: return pending("RETRY_RESULT_PENDING")
                        retryWindow = null
                        next(Stage.VERIFY)
                    }
                    Stage.DONE -> {
                        val page = nav.read(auth, ::original) ?: return pending("IMAGE_RETURN_PENDING")
                        val result = ChildResult(ChildResult.Status.COMPLETED, true, "IMAGE_SENT_RETURNED")
                        if (runtime.completeChild(auth, page.version, result)) {
                            returned = result
                            return result
                        }
                        return pending("HANDOFF_PENDING")
                    }
                }
            }
            return pending("IMAGE_PROGRESS")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return ChildResult(ChildResult.Status.CANCELLED, false, "INTERRUPTED")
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
        unique(it, "message_btn_selectpic", "ImageView")?.takeIf { e -> e.node.clickable }?.node?.bounds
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
        val list = unique(tree, "recycler_view", "RecyclerView")?.takeIf { it.node.scrollable } ?: return null
        if (list.parents.lastOrNull()?.viewId != "$MOMO:id/recycler_layout") return null
        val name = tree.entries.singleOrNull { it.id == "diretory_name" && it.kind == "TextView" &&
            it.label().equals("Freedom", true) && it.below(list) && tree.usable(it) } ?: return null
        val row = name.parents.getOrNull(name.parents.size - 2) ?: return null
        val rowEntry = tree.entries.singleOrNull { it.node === row && it.childOf(list) &&
            it.kind == "RelativeLayout" && tree.usable(it) && it.node.clickable } ?: return null
        return name.node.bounds.takeIf { rowEntry.node.bounds.contains(it) }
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
