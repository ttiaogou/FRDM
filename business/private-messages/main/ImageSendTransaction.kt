package com.freedom.business.privatemessages

import com.freedom.observation.api.Observation
import com.freedom.observation.event.*

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.graphics.Bitmap
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.conversation.api.ConversationDataException
import com.freedom.gesture.api.*
import com.freedom.message.api.MessageParser
import com.freedom.gesture.api.ActionStep
import com.freedom.transactions.screenshot.captureNative
import com.freedom.transactions.page.*
import java.util.UUID

/** Result of one private follow-up visit, not a cross-business or physical authority. */
internal data class PrivateFollowUpResult(
    val status: Status,
    val returnedToParent: Boolean,
    val reason: String,
    val finished: Boolean = true
) {
    enum class Status { COMPLETED, FAILED, UNKNOWN, CANCELLED }
}

internal interface PrivateFollowUpTransaction {
    fun executeWorker(): PrivateFollowUpResult
}

/** A single configured Freedom image, selected by the direct conversation caller. */
internal class ImageSendTransaction(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val restoredCheckpoint: String?,
    private val reserveImage: (String) -> Boolean,
    private val releaseImage: (String) -> Boolean,
    private val parentMatches: (AccessibilityNodeInfo) -> Boolean,
    private val observation: Observation? = null,
    private val observationOrigin: RoundOrigin? = null
) : PrivateFollowUpTransaction {
    private val id = UUID.randomUUID().toString()
    @Volatile private var step = ActionStep()
    private var sendAttempt: ActionStep? = null
    private var baseline: ImageSendEvidence.Baseline? = restoredCheckpoint?.let(ImageSendEvidence::restore)
    var checkpoint: String? = restoredCheckpoint
        private set
    @Volatile private var albumWindow: Int? = null
    @Volatile private var originalWindow: Int? = null
    @Volatile private var retryWindow: Int? = null
    private var retryUsed = false

    private fun active() = !Thread.currentThread().isInterrupted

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
    private fun readRoot(accept: (AccessibilityNodeInfo) -> Boolean = { true }): AccessibilityNodeInfo? {
        if (!active()) return null
        val page = service.rootInActiveWindow ?: return null
        var kept = false
        try {
            if (!active() || !nativeActive(page) || !accept(page) || !active()) return null
            kept = true
            return page.owned()
        } finally { if (!kept) page.recycle() }
    }

    private fun settledTransition(
                                  source: (AccessibilityNodeInfo) -> Boolean,
                                  destination: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val page = readRoot() ?: return null
        if (source(page) == destination(page)) {
            roots.remove(page)
            page.recycle()
            return null
        }
        return page
    }

    private fun directory(page: AccessibilityNodeInfo) = albumWindow?.let {
        if (page.windowId != it) ImageAlbumPage.directory(page) else null
    }
    private fun original(page: AccessibilityNodeInfo) =
        (originalWindow == null || page.windowId == originalWindow) && parentMatches(page)

    private fun nextAction() {
        if (step !== sendAttempt) gestureTool.retire(step)
        step = ActionStep()
        releaseRoots()
    }
    private fun proof(page: AccessibilityNodeInfo): ImageSendEvidence.Proof? =
        if (original(page)) baseline?.let { ImageSendEvidence.appended(page, it) } else null

    /** Only an unresolved status icon requires pixels; verify the same actual row
     * before and after capture. The parser receives pixels, never a service. */
    @Suppress("DEPRECATION")
    private fun readImageStatus(page: AccessibilityNodeInfo, evidence: ImageSendEvidence.Proof,
                                ): MessageParser.ImageStatus {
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
            if (!active()) return false
            val fresh = service.rootInActiveWindow ?: return false
            return try { bounds(fresh) == region && proof(fresh) == evidence }
            finally { fresh.recycle() }
        }
        if (!current()) return unknown
        return captureNative(service, windowId, region, ::current,
            { 2_000L }, { _, _ -> unknown }, { unknown }, { unknown }
        ) { bitmap, source, _ ->
            val pixels = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return@captureNative unknown
            try {
                if (!current()) unknown else
                    MessageParser.imageStatus(pixels, source, evidence.bounds, evidence.clickable, ::current)
                        .takeIf { current() } ?: unknown
            } finally { pixels.recycle() }
        }
    }

    private fun releaseKnownNonDispatch(): Boolean {
        val reserved = checkpoint ?: return true
        if (!releaseImage(reserved)) return false
        checkpoint = null
        return true
    }

    private fun handBack(page: AccessibilityNodeInfo?, result: PrivateFollowUpResult): PrivateFollowUpResult {
        val actual = if (!active()) {
            if (result.status == PrivateFollowUpResult.Status.COMPLETED ||
                result.status == PrivateFollowUpResult.Status.UNKNOWN)
                result.copy(returnedToParent = false)
            else if (checkpoint != null || sendAttempt != null)
                PrivateFollowUpResult(PrivateFollowUpResult.Status.UNKNOWN, false, "IMAGE_STOPPED_SEND_UNCONFIRMED")
            else result.copy(returnedToParent = false)
        }
            else if (result.returnedToParent && (page == null || !original(page) || !nativeActive(page)))
                result.copy(status = if (result.status == PrivateFollowUpResult.Status.COMPLETED) PrivateFollowUpResult.Status.UNKNOWN else result.status,
                    returnedToParent = false)
            else result
        reportTerminal(actual)
        return actual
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
    private fun finishUnavailable(reason: String,
                                  status: PrivateFollowUpResult.Status = PrivateFollowUpResult.Status.UNKNOWN): PrivateFollowUpResult {
        var page = readRoot()
        if (page != null && !original(page) &&
            (!step.submitted || step.status != null) &&
            sendAttempt?.let { it.submitted && it.status == null } != true) {
            val cancel = ImageSendEvidence.retryCancel(page)
            if (cancel != null && retryWindow == page.windowId) {
                val action = ActionStep()
                try {
                    gestureTool.tap(service, page, cancel, action) { fresh ->
                        if (fresh.windowId == retryWindow) ImageSendEvidence.retryCancel(fresh) else null
                    }
                    page = readRoot()
                } finally { gestureTool.retire(action) }
            }
        }
        return handBack(page, PrivateFollowUpResult(status, page?.let(::original) == true, reason))
    }

    /** The image may have been sent. Retain its durable boundary and return only
     * after the actual original chat is observed; the parent can defer this visit. */
    private fun handBackUnknown(page: AccessibilityNodeInfo,
                                reason: String = "IMAGE_RESULT_UNKNOWN"): PrivateFollowUpResult =
        handBack(page, PrivateFollowUpResult(PrivateFollowUpResult.Status.UNKNOWN, true, reason))

    private fun move(locate: (AccessibilityNodeInfo) -> Rect?,
                     arrived: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val source: (AccessibilityNodeInfo) -> Boolean = { locate(it) != null && !arrived(it) }
        if (step.submitted) return settledTransition(source, arrived).owned()
        val page = readRoot() ?: return null
        if (arrived(page)) return null
        val target = locate(page) ?: return null
        if (gestureTool.tap(service, page, target, step) { p -> if (source(p)) locate(p) else null } ==
            GestureStatus.NOT_DISPATCHED) return null
        return settledTransition(source, arrived).owned()
    }

    /** Stable unchanged source is not permission to replay the same forward action.
     * A false return conveys no parent-page proof; physical drain is still required. */
    private fun noProgress(page: AccessibilityNodeInfo, phase: String): PrivateFollowUpResult =
        handBack(page, PrivateFollowUpResult(
            if (step.status == GestureStatus.COMPLETED) PrivateFollowUpResult.Status.FAILED else PrivateFollowUpResult.Status.UNKNOWN,
            original(page), "IMAGE_" + phase + "_NO_PROGRESS"))

    /** Called directly from the conversation worker with its actual stop condition. */
    override fun executeWorker(): PrivateFollowUpResult {
        try {
            if (!active()) return handBack(null, PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "INTERRUPTED"))
            if (restoredCheckpoint == null) {
                run {
                    if (baseline == null || !step.submitted) {
                        val page = readRoot(accept = ::original) ?: return finishUnavailable("CHAT_UNCONFIRMED")
                        baseline = ImageSendEvidence.baseline(page)
                        if (baseline == null || ImageAlbumPage.entry(page) == null) {
                            val fresh = readRoot(::original).owned() ?: return finishUnavailable("CHAT_UNCONFIRMED")
                            baseline = ImageSendEvidence.baseline(fresh)
                            val reason = when {
                                baseline == null -> "IMAGE_BASELINE_UNAVAILABLE"
                                ImageAlbumPage.entry(fresh) == null -> "IMAGE_ENTRY_UNAVAILABLE"
                                else -> null
                }
                        if (reason != null)
                            return handBack(fresh, PrivateFollowUpResult(PrivateFollowUpResult.Status.FAILED, true, reason))
                    }
                    originalWindow = page.windowId
                }
                val arrived = move({ p -> if (original(p)) ImageAlbumPage.entry(p) else null },
                    { ImageAlbumPage.selector(it) != null }) ?: return finishUnavailable("ALBUM_UNCONFIRMED")
                if (ImageAlbumPage.selector(arrived) == null) return noProgress(arrived, "OPEN")
                albumWindow = arrived.windowId
                nextAction()
                        }
                run {
                    val arrived = move({ p -> if (p.windowId == albumWindow) ImageAlbumPage.selector(p) else null },
                        { directory(it) != null }) ?: return finishUnavailable("DIRECTORY_UNCONFIRMED")
                    if (directory(arrived) == null) return noProgress(arrived, "DIRECTORY")
                    nextAction()
                }
                run {
                    val arrived = move(::directory, ImageAlbumPage::freedom)
                        ?: return finishUnavailable("FREEDOM_UNCONFIRMED")
                    if (!ImageAlbumPage.freedom(arrived)) return noProgress(arrived, "FREEDOM")
                    albumWindow = arrived.windowId
                    nextAction()
                }
                run {
                    val arrived = move({ p ->
                        if (p.windowId != albumWindow) null
                        else ImageAlbumPage.select(p, false)
                    }, { p -> p.windowId == albumWindow && ImageAlbumPage.send(p) != null })
                        ?: return finishUnavailable("SELECTION_UNCONFIRMED")
                    if (arrived.windowId != albumWindow || ImageAlbumPage.send(arrived) == null)
                        return noProgress(arrived, "SELECT")
                    nextAction()
                }
                run {
                    // No repeat after a possible send. NOT_DISPATCHED is the only rearm.
                    if (!step.submitted) {
                        val locate: (AccessibilityNodeInfo) -> Rect? = {
                            if (it.windowId == albumWindow) ImageAlbumPage.send(it) else null
                        }
                        val page = readRoot() { locate(it) != null } ?: return finishUnavailable("SEND_TARGET_UNCONFIRMED")
                        val target = locate(page) ?: return finishUnavailable("SEND_TARGET_UNCONFIRMED")
                        // Write ahead once at the irreversible send boundary; no old action is replayed.
                        val saved = checkpoint ?: ImageSendEvidence.checkpoint(id, checkNotNull(baseline))
                            .also { checkpoint = it }
                        if (!reserveImage(saved)) return finishUnavailable("IMAGE_RESERVATION_UNCONFIRMED", PrivateFollowUpResult.Status.FAILED)
                        if (gestureTool.tap(service, page, target, step, locate) == GestureStatus.NOT_DISPATCHED) {
                            if (!releaseKnownNonDispatch()) return finishUnavailable("IMAGE_RESERVATION_UNCONFIRMED", PrivateFollowUpResult.Status.FAILED)
                            return finishUnavailable("SEND_NOT_DISPATCHED", PrivateFollowUpResult.Status.FAILED)
                        }
                    }
                    if (!step.submitted) {
                        if (!releaseKnownNonDispatch()) return finishUnavailable("IMAGE_RESERVATION_UNCONFIRMED", PrivateFollowUpResult.Status.FAILED)
                        return finishUnavailable("SEND_DISPATCH_UNCONFIRMED")
                    }
                    // Retain the exact step until its late receipt settles. It may still
                    // prove non-dispatch; merely returning from tap() is not that proof.
                    sendAttempt = step
                    nextAction()
                }

            }
            while (active()) {
                val attempt = sendAttempt
                if (restoredCheckpoint == null && attempt == null) return finishUnavailable("SEND_DISPATCH_UNCONFIRMED")
                if (attempt != null && !attempt.submitted && attempt.status == GestureStatus.NOT_DISPATCHED) {
                    if (!releaseKnownNonDispatch()) return finishUnavailable("IMAGE_RESERVATION_UNCONFIRMED", PrivateFollowUpResult.Status.FAILED)
                    gestureTool.retire(attempt)
                    sendAttempt = null
                    return finishUnavailable("SEND_NOT_DISPATCHED", PrivateFollowUpResult.Status.FAILED)
                }
                val page = readRoot(::original) ?: return finishUnavailable("IMAGE_RETURN_UNCONFIRMED")
                val evidence = proof(page) ?: return handBackUnknown(page)
                when (evidence.status) {
                    ImageSendEvidence.Status.SUCCESS -> break
                    ImageSendEvidence.Status.SENDING -> return handBackUnknown(page, "IMAGE_SENDING")
                    ImageSendEvidence.Status.FAILED -> {
                        if (ImageSendEvidence.offline(page)) return handBackUnknown(page, "IMAGE_OFFLINE")
                        // A write-ahead record is not a completed send-button receipt.
                        // Restore may read evidence, never initiate a resend of an old message.
                        if (restoredCheckpoint != null || attempt?.status != GestureStatus.COMPLETED)
                            return handBackUnknown(page, "IMAGE_RETRY_SEND_UNCONFIRMED")
                        if (retryUsed) return handBackUnknown(page, "IMAGE_RETRY_EXHAUSTED")
                        retryUsed = true
                        releaseRoots()
                    }
                    ImageSendEvidence.Status.UNKNOWN -> {
                        // The historical crop classifier only promotes positive success here.
                        val visual = readImageStatus(page, evidence)
                        if (visual != MessageParser.ImageStatus.SUCCESS) return handBackUnknown(page)
                        val fresh = readRoot(::original) ?: return finishUnavailable("IMAGE_RESULT_UNKNOWN")
                        if (proof(fresh) != evidence) return handBackUnknown(fresh)
                        break
                    }
                }

                val locate: (AccessibilityNodeInfo) -> Rect? = { p ->
                    if (ImageSendEvidence.offline(p)) null else proof(p)
                        ?.takeIf { it.status == ImageSendEvidence.Status.FAILED }?.bounds
                }
                val retryPage = readRoot(::original) ?: return finishUnavailable("RETRY_TARGET_UNCONFIRMED")
                if (proof(retryPage)?.status == ImageSendEvidence.Status.SUCCESS) break
                val target = locate(retryPage) ?: return handBackUnknown(retryPage,
                    if (ImageSendEvidence.offline(retryPage)) "IMAGE_OFFLINE" else "IMAGE_RESULT_UNKNOWN")
                if (gestureTool.tap(service, retryPage, target, step, locate) == GestureStatus.NOT_DISPATCHED)
                    return finishUnavailable("RETRY_NOT_DISPATCHED")
                val settled = settledTransition(::original) {
                    ImageSendEvidence.retryConfirm(it) != null
                }.owned() ?: return finishUnavailable("RETRY_DIALOG_UNCONFIRMED")
                if (original(settled)) return handBackUnknown(settled, "IMAGE_RETRY_NO_PROGRESS")
                if (step.status != GestureStatus.COMPLETED) return finishUnavailable("RETRY_DIALOG_UNOWNED")
                retryWindow = settled.windowId
                nextAction()

                run {
                    val locate: (AccessibilityNodeInfo) -> Rect? = {
                        if (it.windowId == retryWindow) ImageSendEvidence.retryConfirm(it) else null
                    }
                    if (!step.submitted) {
                        val page = readRoot() { locate(it) != null } ?: return finishUnavailable("RETRY_CONFIRM_UNCONFIRMED")
                        val target = locate(page) ?: return finishUnavailable("RETRY_CONFIRM_UNCONFIRMED")
                        if (gestureTool.tap(service, page, target, step, locate) == GestureStatus.NOT_DISPATCHED)
                            return finishUnavailable("RETRY_CONFIRM_NOT_DISPATCHED")
                    }
                    // An unchanged modal is not permission to repeat confirmation.
                    val settled = settledTransition({ locate(it) != null }, ::original).owned()
                        ?: return finishUnavailable("RETRY_RESULT_UNCONFIRMED")
                    if (original(settled)) {
                        retryWindow = null
                        nextAction()
                    } else {
                        return finishUnavailable("IMAGE_RETRY_CONFIRM_NO_PROGRESS")
                    }

                }
            }
            if (!active())
                return handBack(null, PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "INTERRUPTED"))
            val page = readRoot(::original) ?: return finishUnavailable("IMAGE_RETURN_UNCONFIRMED")
            return handBack(page, PrivateFollowUpResult(PrivateFollowUpResult.Status.COMPLETED, true, "IMAGE_SENT_RETURNED"))

        } catch (e: ConversationDataException) {
            return finishUnavailable("IMAGE_DATA_" + e.code.name,
                if (sendAttempt == null && !step.submitted && restoredCheckpoint == null)
                    PrivateFollowUpResult.Status.FAILED else PrivateFollowUpResult.Status.UNKNOWN)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return handBack(null, PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "INTERRUPTED"))
        } finally {
            try {
                gestureTool.retire(step)
                sendAttempt?.takeIf { it !== step }?.let(gestureTool::retire)
            } finally {
                releaseRoots()
            }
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
                    if (tree.usable(entry) &&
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
