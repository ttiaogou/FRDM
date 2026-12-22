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
    private val saveImageEvidence: (String) -> Boolean,
    private val clearImageEvidence: (String) -> Boolean,
    private val parentMatches: (AccessibilityNodeInfo) -> Boolean,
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
            if (!nativeActive(page) || !accept(page)) return null
            kept = true
            return page.owned()
        } finally { if (!kept) page.recycle() }
    }

    @Suppress("DEPRECATION")
    private fun awaitRoot(accept: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        releaseRoots()
        while (active()) {
            val boundary = currentChange()
            val page = service.rootInActiveWindow
            if (page != null) {
                var kept = false
                try {
                    if (page.packageName?.toString() != MOMO) return null
                    if (nativeActive(page) && accept(page)) {
                        kept = true
                        return page.owned()
                    }
                } finally { if (!kept) page.recycle() }
            }
            if (!awaitChange(boundary, null)) return null
        }
        return null
    }

    private fun actionable(target: Rect?): Boolean {
        val coordinates = gestureTool.coordinates() ?: return false
        return target != null && target.valid() &&
            Rect(0, 0, coordinates.widthPixels, coordinates.heightPixels).contains(target)
    }

    private fun directory(page: AccessibilityNodeInfo) = albumWindow?.let {
        if (page.windowId != it) ImageAlbumPage.directory(page) else null
    }
    private fun original(page: AccessibilityNodeInfo) =
        (originalWindow == null || page.windowId == originalWindow) && parentMatches(page)

    private fun proof(page: AccessibilityNodeInfo): ImageSendEvidence.Proof? =
        if (original(page)) baseline?.let { ImageSendEvidence.appended(page, it) } else null

    /** Only an unresolved status icon requires pixels; verify the same actual row
     * after capture. The parser receives pixels, never a service. */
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
        return captureNative(service, windowId, region, ::current,
            { 2_000L }, { _, _ -> unknown }, { unknown }, { unknown }
        ) { bitmap, source, _ ->
            val pixels = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return@captureNative unknown
            try {
                MessageParser.imageStatus(pixels, source, evidence.bounds, evidence.clickable)
            } finally { pixels.recycle() }
        }
    }

    private fun handBack(result: PrivateFollowUpResult): PrivateFollowUpResult {
        RuntimeLog.normal("图片", "事务结果", "status=${result.status}; returned=${result.returnedToParent}; reason=${result.reason}")
        return result
    }

    private fun interruptedResult(): PrivateFollowUpResult {
        if (checkpoint != null) {
            RuntimeLog.fault("图片", "发送证据", "IMAGE_STOPPED_SEND_UNCONFIRMED")
            return handBack(PrivateFollowUpResult(PrivateFollowUpResult.Status.UNKNOWN, false, "IMAGE_STOPPED_SEND_UNCONFIRMED"))
        }
        return handBack(PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "INTERRUPTED"))
    }

    private fun finishUnavailable(reason: String,
                                  status: PrivateFollowUpResult.Status = PrivateFollowUpResult.Status.UNKNOWN): PrivateFollowUpResult {
        if (active()) RuntimeLog.fault("图片", "事务故障", reason)
        return returnUnavailable(reason, status)
    }

    /** Consume the already obtained action failure without submitting it again. */
    private fun returnUnavailable(reason: String,
                                  status: PrivateFollowUpResult.Status = PrivateFollowUpResult.Status.UNKNOWN): PrivateFollowUpResult {
        return handBack(PrivateFollowUpResult(status, false, reason))
    }

    private fun handBackUnknown(reason: String = "IMAGE_RESULT_UNKNOWN"): PrivateFollowUpResult {
        if (active()) RuntimeLog.fault("图片", "发送证据", reason)
        return handBack(PrivateFollowUpResult(PrivateFollowUpResult.Status.UNKNOWN, true, reason))
    }

    private fun click(locate: (AccessibilityNodeInfo) -> Rect?): GestureStatus {
        var target: Rect? = null
        val page = awaitRoot { root ->
            target = locate(root)
            actionable(target)
        } ?: return GestureStatus.NOT_DISPATCHED
        val region = target ?: return GestureStatus.NOT_DISPATCHED
        return try { gestureTool.tap(service, page, region) }
        finally {
            releaseRoots()
        }
    }

    @Suppress("DEPRECATION")
    private fun dismissDirectory(page: AccessibilityNodeInfo): GestureStatus {
        val popupId = page.windowId
        val albumId = albumWindow ?: run {
            if (active()) RuntimeLog.fault("图片", "目录关闭目标", "TARGET_UNAVAILABLE")
            return GestureStatus.NOT_DISPATCHED
        }
        val coordinates = gestureTool.coordinates() ?: run {
            if (active()) RuntimeLog.fault("图片", "目录关闭目标", "TARGET_UNAVAILABLE")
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
            if (active()) RuntimeLog.fault("图片", "目录关闭目标", "TARGET_UNAVAILABLE")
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
                    outsideRegion()?.contains(area) != true) false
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
                root.contentDescription?.toString() == "FRDM physical gesture visualization"
        } finally { root.recycle() }
    }

    /** Called directly from the conversation worker with its actual stop condition. */
    override fun executeWorker(): PrivateFollowUpResult {
        var sendStatus: GestureStatus? = null
        try {
            if (!active()) return interruptedResult()
            val chat = readRoot(::original) ?: run {
                if (active()) RuntimeLog.fault("图片", "入口页面", "FOLLOW_UP_SOURCE_UNCONFIRMED")
                return handBack(PrivateFollowUpResult(PrivateFollowUpResult.Status.FAILED, false, "FOLLOW_UP_SOURCE_UNCONFIRMED"))
            }
            if (restoredCheckpoint == null) {
                baseline = ImageSendEvidence.baseline(chat)
                    ?: return finishUnavailable("IMAGE_BASELINE_UNAVAILABLE", PrivateFollowUpResult.Status.FAILED)
                originalWindow = chat.windowId

                if (click { if (original(it)) ImageAlbumPage.entry(it) else null } != GestureStatus.COMPLETED)
                    return returnUnavailable("IMAGE_OPEN_NO_PROGRESS")
                val album = awaitRoot { actionable(ImageAlbumPage.selector(it)) } ?: return returnUnavailable("IMAGE_ALBUM_UNCONFIRMED")
                albumWindow = album.windowId
                if (click { if (it.windowId == albumWindow) ImageAlbumPage.selector(it) else null } != GestureStatus.COMPLETED)
                    return returnUnavailable("IMAGE_DIRECTORY_NO_PROGRESS")

                val directoryPage = awaitRoot { it.windowId != albumWindow && ImageAlbumPage.directoryPresent(it) }
                    ?: return returnUnavailable("IMAGE_DIRECTORY_UNCONFIRMED")
                val freedomTarget = directory(directoryPage)
                if (freedomTarget == null) {
                    RuntimeLog.fault("图片", "目录目标", "IMAGE_FREEDOM_MISSING")

                    if (dismissDirectory(directoryPage) != GestureStatus.COMPLETED)
                        return returnUnavailable("IMAGE_DIRECTORY_CLOSE_FAILED")
                    awaitRoot { it.windowId == albumWindow && actionable(ImageAlbumPage.cancel(it)) } ?: return returnUnavailable("IMAGE_DIRECTORY_CLOSE_FAILED")

                    if (click { if (it.windowId == albumWindow) ImageAlbumPage.cancel(it) else null } != GestureStatus.COMPLETED)
                        return returnUnavailable("IMAGE_ALBUM_CANCEL_FAILED")
                    awaitRoot(::original) ?: return returnUnavailable("IMAGE_RETURN_UNCONFIRMED")
                    return handBack(PrivateFollowUpResult(
                        PrivateFollowUpResult.Status.FAILED, true, "IMAGE_FREEDOM_MISSING"))
                }
                val freedomStatus = try {
                    gestureTool.tap(service, directoryPage, freedomTarget)
                } finally {
                    releaseRoots()
                }
                if (freedomStatus != GestureStatus.COMPLETED)
                    return returnUnavailable("IMAGE_FREEDOM_NO_PROGRESS")
                val freedom = awaitRoot { ImageAlbumPage.freedom(it) && actionable(ImageAlbumPage.select(it, false)) } ?: return returnUnavailable("IMAGE_FREEDOM_NO_PROGRESS")
                albumWindow = freedom.windowId
                if (click { if (it.windowId == albumWindow) ImageAlbumPage.select(it, false) else null } != GestureStatus.COMPLETED)
                    return returnUnavailable("IMAGE_SELECT_NO_PROGRESS")
                val page = awaitRoot { it.windowId == albumWindow && actionable(ImageAlbumPage.send(it)) } ?: return returnUnavailable("SEND_TARGET_UNCONFIRMED")
                val target = ImageAlbumPage.send(page) ?: return finishUnavailable("SEND_TARGET_UNCONFIRMED")
                val saved = checkpoint ?: ImageSendEvidence.checkpoint(id, checkNotNull(baseline))
                    .also { checkpoint = it }
                if (!saveImageEvidence(saved)) return finishUnavailable("IMAGE_EVIDENCE_STORAGE_FAILED", PrivateFollowUpResult.Status.FAILED)

                RuntimeLog.normal("图片", "发送目标", "发送控件已识别")
                sendStatus = gestureTool.tap(service, page, target)
                if (sendStatus == GestureStatus.NOT_DISPATCHED) {
                    if (!clearImageEvidence(saved)) return finishUnavailable("IMAGE_EVIDENCE_STORAGE_FAILED", PrivateFollowUpResult.Status.FAILED)
                    checkpoint = null
                    return returnUnavailable("SEND_NOT_DISPATCHED", PrivateFollowUpResult.Status.FAILED)
                }
                releaseRoots()
            }
            while (true) {
                if (!active()) return interruptedResult()
                val boundary = currentChange()
                val page = awaitRoot(::original) ?: return returnUnavailable("IMAGE_RETURN_UNCONFIRMED")
                val evidence = proof(page)
                if (evidence == null) {
                    if (restoredCheckpoint != null || sendStatus != GestureStatus.COMPLETED) return handBackUnknown()
                    releaseRoots()
                    if (!awaitChange(boundary, null)) return returnUnavailable("IMAGE_RETURN_UNCONFIRMED")
                    continue
                }
                when (evidence.status) {
                    ImageSendEvidence.Status.SUCCESS -> {
                        RuntimeLog.normal("图片", "发送证据", "原生发送成功证据已识别")
                        break
                    }
                    ImageSendEvidence.Status.SENDING -> {
                        if (ImageSendEvidence.offline(page)) return handBackUnknown("IMAGE_OFFLINE")
                        releaseRoots()
                        if (!awaitChange(boundary, null)) return returnUnavailable("IMAGE_SENDING")
                        continue
                    }
                    ImageSendEvidence.Status.FAILED -> {
                        if (ImageSendEvidence.offline(page)) return handBackUnknown("IMAGE_OFFLINE")
                        // A write-ahead record is not a completed send-button receipt.
                        // Restore may read evidence, never initiate a resend of an old message.
                        if (sendStatus != GestureStatus.COMPLETED)
                            return handBackUnknown("IMAGE_RETRY_SEND_UNCONFIRMED")
                        if (retryUsed) return handBackUnknown("IMAGE_RETRY_EXHAUSTED")
                        retryUsed = true
                        releaseRoots()
                    }
                    ImageSendEvidence.Status.UNKNOWN -> {
                        // The historical crop classifier only promotes positive success here.
                        val visual = readImageStatus(page, evidence)
                        if (visual != MessageParser.ImageStatus.SUCCESS) return handBackUnknown()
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
                if (ImageSendEvidence.offline(retryPage)) return handBackUnknown("IMAGE_OFFLINE")
                val target = retryEvidence?.takeIf { it.status == ImageSendEvidence.Status.FAILED }?.bounds
                    ?: return handBackUnknown()

                val retryStatus = try { gestureTool.tap(service, retryPage, target) }
                finally { releaseRoots() }
                if (retryStatus != GestureStatus.COMPLETED)
                    return returnUnavailable("RETRY_NOT_COMPLETED")
                val dialog = awaitRoot { actionable(ImageSendEvidence.retryConfirm(it)) } ?: return returnUnavailable("RETRY_DIALOG_UNCONFIRMED")
                val retryWindow = dialog.windowId

                if (click { if (it.windowId == retryWindow) ImageSendEvidence.retryConfirm(it) else null } != GestureStatus.COMPLETED)
                    return returnUnavailable("RETRY_CONFIRM_NOT_COMPLETED")
            }
            return handBack(PrivateFollowUpResult(PrivateFollowUpResult.Status.COMPLETED, true, "IMAGE_SENT_RETURNED"))

        } catch (e: ConversationDataException) {
            return finishUnavailable("IMAGE_DATA_" + e.code.name,
                if (sendStatus == null && restoredCheckpoint == null)
                    PrivateFollowUpResult.Status.FAILED else PrivateFollowUpResult.Status.UNKNOWN)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return interruptedResult()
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
