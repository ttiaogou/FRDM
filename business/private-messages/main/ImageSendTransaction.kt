package com.freedom.business.privatemessages

import com.freedom.runtimelog.RuntimeLog


import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.graphics.Bitmap
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.*
import com.freedom.conversation.api.ConversationDataException
import com.freedom.gesture.api.*
import com.freedom.message.api.MessageParser
import com.freedom.transactions.screenshot.captureNative
import com.freedom.transactions.page.*
import java.util.UUID

/** Result of one private follow-up visit, not a cross-business or physical authority. */
internal data class PrivateFollowUpResult(
    val status: Status,
    val returnedToParent: Boolean,
    val reason: String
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
    private val parentDeparted: (AccessibilityNodeInfo) -> Boolean,


    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean
) : PrivateFollowUpTransaction {
    private val id = UUID.randomUUID().toString()
    private var baseline: ImageSendEvidence.Baseline? = restoredCheckpoint?.let(ImageSendEvidence::restore)
    var checkpoint: String? = restoredCheckpoint
        private set
    private var albumWindow: Int? = null
    private var originalWindow: Int? = null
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

    private inline fun awaitPage(after: Long, onEnded: (String) -> Nothing, accept: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        var boundary = after
        while (active()) {
            val observed = currentChange()
            val page = service.rootInActiveWindow.owned()
            if (page != null) {
                val otherApplication = page.packageName?.toString()?.let { it != MOMO } == true
                val usable = !otherApplication && nativeActive(page)
                if (usable && accept(page)) return page
                val departed = otherApplication || (usable && (selectedMainTab(page) != null || parentDeparted(page)))
                roots.remove(page)
                page.recycle()
                if (departed) {
                    RuntimeLog.normal("图片", "事务结果", "PAGE_DEPARTED")
                    onEnded("PAGE_DEPARTED")
                }
            }
            if (observed != boundary) {
                boundary = observed
                continue
            }
            if (!awaitChange(boundary, null)) break
        }
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        RuntimeLog.normal("图片", "事务结果", "WAIT_ENDED")
        onEnded("WAIT_ENDED")
    }

    private fun directory(page: AccessibilityNodeInfo) = albumWindow?.let {
        if (page.windowId != it) ImageAlbumPage.directory(page) else null
    }
    private fun original(page: AccessibilityNodeInfo) =
        (originalWindow == null || page.windowId == originalWindow) && parentMatches(page)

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
                MessageParser.imageStatus(pixels, source, evidence.bounds, evidence.clickable)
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
            else if (checkpoint != null) {
                RuntimeLog.fault("图片", "发送证据", "IMAGE_STOPPED_SEND_UNCONFIRMED", service)
                PrivateFollowUpResult(PrivateFollowUpResult.Status.UNKNOWN, false, "IMAGE_STOPPED_SEND_UNCONFIRMED")
            }
            else result.copy(returnedToParent = false)
        }
            else if (result.returnedToParent && (page == null || !original(page) || !nativeActive(page))) {
                RuntimeLog.fault("图片", "返回页面", "IMAGE_RETURN_UNCONFIRMED", service)
                result.copy(status = if (result.status == PrivateFollowUpResult.Status.COMPLETED) PrivateFollowUpResult.Status.UNKNOWN else result.status,
                    returnedToParent = false)
            } else result
        RuntimeLog.normal("图片", "事务结果", "status=${actual.status}; returned=${actual.returnedToParent}; reason=${actual.reason}")
        return actual
    }

    private fun finishUnavailable(reason: String,
                                  status: PrivateFollowUpResult.Status = PrivateFollowUpResult.Status.UNKNOWN): PrivateFollowUpResult {
        if (active()) RuntimeLog.fault("图片", "事务故障", reason, service)
        return returnUnavailable(reason, status)
    }

    /** Consume the already obtained action failure without submitting it again. */
    private fun returnUnavailable(reason: String,
                                  status: PrivateFollowUpResult.Status = PrivateFollowUpResult.Status.UNKNOWN): PrivateFollowUpResult {
        val page = readRoot(accept = ::original).owned()
        return handBack(page, PrivateFollowUpResult(status, page != null, reason))
    }

    /** The image may have been sent. Retain its durable boundary and return only
     * after the actual original chat is observed; the parent can defer this visit. */
    private fun departed(reason: String): PrivateFollowUpResult = handBack(null, PrivateFollowUpResult(
        if (checkpoint == null) PrivateFollowUpResult.Status.CANCELLED else PrivateFollowUpResult.Status.UNKNOWN,
        false, reason))

    private fun handBackUnknown(page: AccessibilityNodeInfo,
                                reason: String = "IMAGE_RESULT_UNKNOWN"): PrivateFollowUpResult {
        if (active()) RuntimeLog.fault("图片", "发送证据", reason, service)
        return handBack(page, PrivateFollowUpResult(PrivateFollowUpResult.Status.UNKNOWN, true, reason))
    }

    private fun click(locate: (AccessibilityNodeInfo) -> Rect?): GestureStatus {
        val page = readRoot() ?: run {
            if (active()) RuntimeLog.fault("图片", "点击目标", "ROOT_UNAVAILABLE", service)
            return GestureStatus.NOT_DISPATCHED
        }
        val target = locate(page) ?: run {
            if (active()) RuntimeLog.fault("图片", "点击目标", "TARGET_UNAVAILABLE", service)
            return GestureStatus.NOT_DISPATCHED
        }
        return try { gestureTool.tap(service, page, target) }
        finally {
            releaseRoots()
        }
    }

    @Suppress("DEPRECATION")
    private fun dismissDirectory(page: AccessibilityNodeInfo): GestureStatus {
        val popupId = page.windowId
        val albumId = albumWindow ?: run {
            if (active()) RuntimeLog.fault("图片", "目录关闭目标", "TARGET_UNAVAILABLE", service)
            return GestureStatus.NOT_DISPATCHED
        }
        val coordinates = gestureTool.coordinates() ?: run {
            if (active()) RuntimeLog.fault("图片", "目录关闭目标", "TARGET_UNAVAILABLE", service)
            return GestureStatus.NOT_DISPATCHED
        }
        fun outsideRegion(): Rect? {
            val windows = service.windows
            try {
                val popup = windows.singleOrNull { it.id == popupId && it.isActive &&
                    it.type == AccessibilityWindowInfo.TYPE_APPLICATION } ?: return null
                val album = windows.singleOrNull { it.id == albumId &&
                    it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.layer < popup.layer } ?: return null
                val popupRoot = popup.root ?: return null
                try {
                    if (!nativeActive(popupRoot) || !ImageAlbumPage.directoryPresent(popupRoot)) return null
                } finally { popupRoot.recycle() }
                val albumRoot = album.root ?: return null
                try {
                    if (albumRoot.packageName?.toString() != MOMO || albumRoot.windowId != albumId) return null
                } finally { albumRoot.recycle() }
                val popupBounds = Rect().also { popup.getBoundsInScreen(it) }
                val albumBounds = Rect().also { album.getBoundsInScreen(it) }
                val target = Rect(albumBounds.left, albumBounds.top, albumBounds.right, popupBounds.top)
                if (target.isEmpty || !albumBounds.contains(target) || Rect.intersects(popupBounds, target)) return null
                if (windows.any { other ->
                    other.id != popupId && other.id != albumId && other.layer > album.layer &&
                        Rect.intersects(Rect().also { other.getBoundsInScreen(it) }, target) &&
                        !isGestureVisualization(other)
                }) return null
                return target
            } finally { windows.forEach { it.recycle() } }
        }
        val target = outsideRegion() ?: run {
            if (active()) RuntimeLog.fault("图片", "目录关闭目标", "TARGET_UNAVAILABLE", service)
            return GestureStatus.NOT_DISPATCHED
        }
        val region = ScreenRect(target.left, target.top, target.right, target.bottom)
        val request = GestureIntentRequest(UUID.randomUUID().toString(),
            GestureIntent.Tap(region, region, 90L), GestureExecutionContext(coordinates),
            "image-directory-dismiss")
        return try {
            gestureTool.submitAndAwait(request, GestureRequestGuard { actual, trajectory, segment, dispatch ->
                val area = Rect(trajectory.left, trajectory.top, trajectory.right, trajectory.bottom)
                if (actual !== request || segment != 0 || !active() || area.isEmpty ||
                    gestureTool.coordinates() != coordinates || outsideRegion() != target ||
                    !target.contains(area)) false
                else dispatch { }
            }, 8_000L)
        } finally {
            gestureTool.cancel(request.id)
            releaseRoots()
        }
    }

    @Suppress("DEPRECATION")
    private fun isGestureVisualization(window: AccessibilityWindowInfo): Boolean {
        if (window.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY ||
            window.isActive || window.isFocused) return false
        val root = window.root ?: return false
        return try {
            root.windowId == window.id && root.packageName?.toString() == service.packageName &&
                root.contentDescription?.toString() == "FRDM physical gesture visualization" &&
                !root.isClickable && !root.isLongClickable && !root.isFocusable && !root.isEditable
        } finally { root.recycle() }
    }

    /** Called directly from the conversation worker with its actual stop condition. */
    override fun executeWorker(): PrivateFollowUpResult {
        var sendStatus: GestureStatus? = null
        try {
            if (!active()) return handBack(null, PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "INTERRUPTED"))
            val chat = readRoot(::original) ?: run {
                if (active()) RuntimeLog.fault("图片", "入口页面", "FOLLOW_UP_SOURCE_UNCONFIRMED", service)
                return handBack(null, PrivateFollowUpResult(PrivateFollowUpResult.Status.FAILED, false, "FOLLOW_UP_SOURCE_UNCONFIRMED"))
            }
            if (restoredCheckpoint == null) {
                baseline = ImageSendEvidence.baseline(chat)
                    ?: return finishUnavailable("IMAGE_BASELINE_UNAVAILABLE", PrivateFollowUpResult.Status.FAILED)
                originalWindow = chat.windowId
                val albumBoundary = currentChange()
                if (click { if (original(it)) ImageAlbumPage.entry(it) else null } != GestureStatus.COMPLETED)
                    return returnUnavailable("IMAGE_OPEN_NO_PROGRESS")
                val album = awaitPage(albumBoundary, { return departed(it) }) { ImageAlbumPage.selector(it) != null }
                albumWindow = album.windowId
                if (click { if (it.windowId == albumWindow) ImageAlbumPage.selector(it) else null } != GestureStatus.COMPLETED)
                    return returnUnavailable("IMAGE_DIRECTORY_NO_PROGRESS")
                val freedomBoundary = currentChange()
                val directoryPage = readRoot { it.windowId != albumWindow && ImageAlbumPage.directoryPresent(it) }
                    ?: return finishUnavailable("IMAGE_DIRECTORY_UNCONFIRMED")
                val freedomTarget = directory(directoryPage)
                if (freedomTarget == null) {
                    RuntimeLog.fault("图片", "目录目标", "IMAGE_FREEDOM_MISSING", service)
                    val closeBoundary = currentChange()
                    if (dismissDirectory(directoryPage) != GestureStatus.COMPLETED)
                        return returnUnavailable("IMAGE_DIRECTORY_CLOSE_FAILED")
                    awaitPage(closeBoundary, { return departed(it) }) { it.windowId == albumWindow && ImageAlbumPage.selector(it) != null }
                    val cancelBoundary = currentChange()
                    if (click { if (it.windowId == albumWindow) ImageAlbumPage.cancel(it) else null } != GestureStatus.COMPLETED)
                        return returnUnavailable("IMAGE_ALBUM_CANCEL_FAILED")
                    val returned = awaitPage(cancelBoundary, { return departed(it) }, ::original)
                    return handBack(returned, PrivateFollowUpResult(
                        PrivateFollowUpResult.Status.FAILED, true, "IMAGE_FREEDOM_MISSING"))
                }
                val freedomStatus = try {
                    gestureTool.tap(service, directoryPage, freedomTarget)
                } finally {
                    releaseRoots()
                }
                if (freedomStatus != GestureStatus.COMPLETED)
                    return returnUnavailable("IMAGE_FREEDOM_NO_PROGRESS")
                val freedom = awaitPage(freedomBoundary, { return departed(it) }, ImageAlbumPage::freedom)
                albumWindow = freedom.windowId
                if (click { if (it.windowId == albumWindow) ImageAlbumPage.select(it, false) else null } != GestureStatus.COMPLETED)
                    return returnUnavailable("IMAGE_SELECT_NO_PROGRESS")
                val page = readRoot { it.windowId == albumWindow } ?: return finishUnavailable("SEND_TARGET_UNCONFIRMED")
                val target = ImageAlbumPage.send(page) ?: return finishUnavailable("SEND_TARGET_UNCONFIRMED")
                val saved = checkpoint ?: ImageSendEvidence.checkpoint(id, checkNotNull(baseline))
                    .also { checkpoint = it }
                if (!reserveImage(saved)) return finishUnavailable("IMAGE_RESERVATION_UNCONFIRMED", PrivateFollowUpResult.Status.FAILED)
                val sendBoundary = currentChange()
                RuntimeLog.normal("图片", "发送目标", "发送控件已识别")
                sendStatus = gestureTool.tap(service, page, target)
                if (sendStatus == GestureStatus.NOT_DISPATCHED) {
                    if (!releaseKnownNonDispatch()) return finishUnavailable("IMAGE_RESERVATION_UNCONFIRMED", PrivateFollowUpResult.Status.FAILED)
                    return returnUnavailable("SEND_NOT_DISPATCHED", PrivateFollowUpResult.Status.FAILED)
                }
                releaseRoots()
                if (sendStatus == GestureStatus.COMPLETED) awaitPage(sendBoundary, { return departed(it) }, ::original)
            }
            var restoredPage = chat.takeIf { restoredCheckpoint != null }
            while (active()) {
                val page = restoredPage ?: readRoot(::original) ?: return finishUnavailable("IMAGE_RETURN_UNCONFIRMED")
                restoredPage = null
                val evidence = proof(page) ?: return handBackUnknown(page)
                when (evidence.status) {
                    ImageSendEvidence.Status.SUCCESS -> {
                        RuntimeLog.normal("图片", "发送证据", "原生发送成功证据已识别")
                        break
                    }
                    ImageSendEvidence.Status.SENDING -> return handBackUnknown(page, "IMAGE_SENDING")
                    ImageSendEvidence.Status.FAILED -> {
                        if (ImageSendEvidence.offline(page)) return handBackUnknown(page, "IMAGE_OFFLINE")
                        // A write-ahead record is not a completed send-button receipt.
                        // Restore may read evidence, never initiate a resend of an old message.
                        if (restoredCheckpoint != null || sendStatus != GestureStatus.COMPLETED)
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
                        RuntimeLog.normal("图片", "发送证据", "图像识别成功证据已确认")
                        break
                    }
                }

                val retryPage = readRoot(::original) ?: return finishUnavailable("RETRY_TARGET_UNCONFIRMED")
                val retryEvidence = proof(retryPage)
                if (retryEvidence?.status == ImageSendEvidence.Status.SUCCESS) {
                    RuntimeLog.normal("图片", "发送证据", "原生发送成功证据已识别")
                    break
                }
                if (ImageSendEvidence.offline(retryPage)) return handBackUnknown(retryPage, "IMAGE_OFFLINE")
                val target = retryEvidence?.takeIf { it.status == ImageSendEvidence.Status.FAILED }?.bounds
                    ?: return handBackUnknown(retryPage)
                val dialogBoundary = currentChange()
                val retryStatus = try { gestureTool.tap(service, retryPage, target) }
                finally { releaseRoots() }
                if (retryStatus != GestureStatus.COMPLETED)
                    return returnUnavailable("RETRY_NOT_COMPLETED")
                val dialog = awaitPage(dialogBoundary, { return departed(it) }) { ImageSendEvidence.retryConfirm(it) != null }
                val retryWindow = dialog.windowId
                val retryBoundary = currentChange()
                if (click { if (it.windowId == retryWindow) ImageSendEvidence.retryConfirm(it) else null } != GestureStatus.COMPLETED)
                    return returnUnavailable("RETRY_CONFIRM_NOT_COMPLETED")
                awaitPage(retryBoundary, { return departed(it) }, ::original)
            }
            if (!active())
                return handBack(null, PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "INTERRUPTED"))
            val page = readRoot(::original) ?: return finishUnavailable("IMAGE_RETURN_UNCONFIRMED")
            return handBack(page, PrivateFollowUpResult(PrivateFollowUpResult.Status.COMPLETED, true, "IMAGE_SENT_RETURNED"))

        } catch (e: ConversationDataException) {
            return finishUnavailable("IMAGE_DATA_" + e.code.name,
                if (sendStatus == null && restoredCheckpoint == null)
                    PrivateFollowUpResult.Status.FAILED else PrivateFollowUpResult.Status.UNKNOWN)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return handBack(null, PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "INTERRUPTED"))
        } finally {
            releaseRoots()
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

    fun directoryPresent(page: AccessibilityNodeInfo): Boolean = PageTree.read(page)?.use {
        unique(it, "recycler_view", "RecyclerView") != null &&
            it.find("diretory_name")?.any { entry -> entry.kind == "TextView" && it.usable(entry) } == true
    } == true

    fun cancel(page: AccessibilityNodeInfo): Rect? = PageTree.read(page)?.use {
        unique(it, "tv_navigation", "TextView")
            ?.takeIf { entry -> entry.node.isClickable && entry.label() == "取消" }?.node?.bounds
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
