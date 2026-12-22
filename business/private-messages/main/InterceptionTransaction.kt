package com.freedom.business.privatemessages

import com.freedom.runtimelog.RuntimeLog


import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.gesture.api.*
import com.freedom.transactions.page.*

/** One chat's interception setting; its direct caller selects the target. */
internal class InterceptionTransaction(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val recordEnabled: () -> Boolean,
    private val parentMatches: (AccessibilityNodeInfo) -> Boolean,
    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean


) : PrivateFollowUpTransaction {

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
    private fun <T : Any> readRoot(wait: Boolean = false, leave: (AccessibilityNodeInfo) -> Boolean = { false }, locate: (AccessibilityNodeInfo) -> T?): Pair<AccessibilityNodeInfo, T>? {
        releaseRoots()
        while (active()) {
            val boundary = currentChange()
            val page = service.rootInActiveWindow
            if (page != null) {
                var kept = false
                try {
                    if (page.packageName?.toString() != MOMO) return null
                    val usable = nativeActive(page)
                    val value = if (usable) locate(page) else null
                    if (value != null) {
                        kept = true
                        page.owned()
                        return page to value
                    }
                    if (usable && leave(page)) return null
                } finally { if (!kept) page.recycle() }
            }
            if (!wait || !awaitChange(boundary, null)) return null
        }
        return null
    }

    private fun departed(page: AccessibilityNodeInfo): Boolean =
        selectedMainTab(page) != null ||
            (InterceptionPage.avatar(page) != null && !parentMatches(page))

    private fun targetRegion(target: Rect?): Rect? {
        val coordinates = gestureTool.coordinates() ?: return null
        return target?.takeIf { it.valid() &&
            Rect.intersects(it, Rect(0, 0, coordinates.widthPixels, coordinates.heightPixels)) }
    }

    private fun click(page: AccessibilityNodeInfo, target: Rect): Boolean =
        gestureTool.tap(service, page, target) == GestureStatus.COMPLETED

    private fun handBack(result: PrivateFollowUpResult = PrivateFollowUpResult(PrivateFollowUpResult.Status.COMPLETED, true, "INTERCEPTION_ON_RETURNED")): PrivateFollowUpResult {
        RuntimeLog.normal("拦截", "事务结果", "status=${result.status}; returned=${result.returnedToParent}; reason=${result.reason}")
        return result
    }

    /** Consume the already obtained action failure without submitting it again. */
    private fun returnUnavailable(reason: String): PrivateFollowUpResult {
        return handBack(PrivateFollowUpResult(PrivateFollowUpResult.Status.UNKNOWN, false, reason))
    }

    override fun executeWorker(): PrivateFollowUpResult {
        try {
            if (!active()) return handBack(PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "INTERRUPTED"))
            val (chat, _) = readRoot { Unit.takeIf { _ -> parentMatches(it) } } ?: run {
                if (active()) RuntimeLog.fault("拦截", "入口页面", "FOLLOW_UP_SOURCE_UNCONFIRMED")
                return handBack(PrivateFollowUpResult(PrivateFollowUpResult.Status.FAILED, false, "FOLLOW_UP_SOURCE_UNCONFIRMED"))
            }
            val avatar = InterceptionPage.avatar(chat)
            if (avatar == null) {
                if (active()) RuntimeLog.fault("拦截", "入口目标", "INTERCEPTION_ENTRY_UNAVAILABLE")
                return handBack(PrivateFollowUpResult(PrivateFollowUpResult.Status.FAILED, true, "INTERCEPTION_ENTRY_UNAVAILABLE"))
            }
            RuntimeLog.normal("拦截", "入口目标", "头像入口已识别")
            if (!click(chat, avatar)) return returnUnavailable("INTERCEPTION_SETTINGS_UNCONFIRMED")
            val (settings, entry) = readRoot(true, ::departed) { targetRegion(InterceptionPage.settings(it)) }
                ?: return returnUnavailable("INTERCEPTION_SETTINGS_UNCONFIRMED")
            val settingsWindow = settings.windowId
            if (InterceptionPage.settingsOn(settings) != true) {
                if (!click(settings, entry)) return returnUnavailable("INTERCEPTION_CONTROL_UNCONFIRMED")
                val (control, state) = readRoot(true, ::departed) { page ->
                    InterceptionPage.switchState(page)?.takeIf { it.first || targetRegion(it.second) != null }
                } ?: return returnUnavailable("INTERCEPTION_CONTROL_UNCONFIRMED")
                if (!state.first) {
                    if (!click(control, state.second)) return returnUnavailable("INTERCEPTION_SWITCH_UNCONFIRMED")
                    readRoot(true, { departed(it) || parentMatches(it) }) { Unit.takeIf { _ -> InterceptionPage.checked(it) == true } }
                        ?: return returnUnavailable("INTERCEPTION_SWITCH_UNCONFIRMED")
                }
                RuntimeLog.normal("拦截", "开关结果", "已开启")
                if (!recordEnabled()) RuntimeLog.fault("拦截", "事实保存", "INTERCEPTION_RECORD_UNCONFIRMED")
                val (panel, dismiss) = readRoot(true, { departed(it) || parentMatches(it) }) { targetRegion(InterceptionPage.dismiss(it)) }
                    ?: return returnUnavailable("INTERCEPTION_DISMISS_UNCONFIRMED")
                if (!click(panel, dismiss)) return returnUnavailable("INTERCEPTION_DISMISS_UNCONFIRMED")
            } else if (!recordEnabled()) {
                RuntimeLog.fault("拦截", "事实保存", "INTERCEPTION_RECORD_UNCONFIRMED")
            }
            val (returned, back) = readRoot(true, ::departed) { page ->
                if (parentMatches(page)) Pair(true, null)
                else if (page.windowId == settingsWindow)
                    targetRegion(InterceptionPage.back(page))?.let { Pair(false, it) }
                else null
            } ?: return returnUnavailable("INTERCEPTION_RETURN_UNCONFIRMED")
            if (!back.first) {
                if (!click(returned, checkNotNull(back.second))) return returnUnavailable("INTERCEPTION_RETURN_UNCONFIRMED")
                readRoot(true, ::departed) { Unit.takeIf { _ -> parentMatches(it) } }
                    ?: return returnUnavailable("INTERCEPTION_RETURN_UNCONFIRMED")
            }
            return handBack()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return handBack(PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "INTERRUPTED"))
        } finally {
            releaseRoots()
        }
    }

}

/** Existing interception controls, located only when their step needs them. */
@Suppress("DEPRECATION")
internal object InterceptionPage {
    private fun unique(tree: PageTree, id: String): Entry? =
        tree.find(id)?.singleOrNull()?.takeIf { tree.usable(it) }

    fun avatar(page: AccessibilityNodeInfo): Rect? = PageTree.read(page)?.use {
        unique(it, "chat_toolbar_avatar")?.node?.bounds
    }

    private fun row(tree: PageTree) = unique(tree, "setting_layout_harass")

    private fun settings(tree: PageTree): Rect? =
        if (unique(tree, "tv_title")?.label() == "拦截消息") null else row(tree)?.node?.bounds

    fun settings(page: AccessibilityNodeInfo): Rect? = PageTree.read(page)?.use { settings(it) }

    fun settingsOn(page: AccessibilityNodeInfo): Boolean? = PageTree.read(page)?.use { tree ->
        val row = row(tree) ?: return@use null
        val status = tree.find("tv_harass_status")?.singleOrNull {
            it.below(row) && tree.usable(it)
        } ?: return@use null
        when (status.text()?.trim().orEmpty()) {
            "已开启" -> true
            "" -> false
            else -> null
        }
    }

    private fun switch(tree: PageTree): Entry? {
        if (unique(tree, "tv_title")?.label() != "拦截消息") return null
        return unique(tree, "btn_switch")?.takeIf { it.node.isCheckable }
    }

    fun checked(page: AccessibilityNodeInfo): Boolean? = PageTree.read(page)?.use { switch(it)?.node?.isChecked }

    fun switchState(page: AccessibilityNodeInfo): Pair<Boolean, Rect>? = PageTree.read(page)?.use {
        switch(it)?.node?.let { node -> node.isChecked to node.bounds }
    }

    fun dismiss(page: AccessibilityNodeInfo): Rect? = PageTree.read(page)?.use { tree ->
        val title = unique(tree, "tv_title")?.takeIf { it.label() == "拦截消息" } ?: return@use null
        val root = page.bounds
        Rect(root.left, root.top, root.right, title.node.bounds.top)
            .takeIf { !it.isEmpty && tree.window.contains(it) && root.contains(it) }
    }

    /** The settings toolbar owns the anonymous return button. */
    fun back(page: AccessibilityNodeInfo): Rect? = PageTree.read(page)?.use { tree ->
        if (unique(tree, "tv_title")?.label() != "聊天设置") return@use null
        val toolbar = tree.find("toolbar_id")?.singleOrNull() ?: return@use null
        var found: Rect? = null
        for (index in 0 until toolbar.node.childCount) {
            val child = toolbar.node.getChild(index) ?: return@use null
            try {
                if (child.packageName?.toString() != MOMO || child.windowId != page.windowId) return@use null
                if (child.kind("ImageButton") && child.viewIdResourceName.isNullOrBlank() &&
                    child.isClickable && tree.usable(Entry(child, toolbar.parents + toolbar.node))) {
                    if (found != null) return@use null
                    found = child.bounds
                }
            } finally { child.recycle() }
        }
        found
    }
}
