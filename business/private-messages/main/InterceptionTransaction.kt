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
            Rect.intersects(target, Rect(0, 0, coordinates.widthPixels, coordinates.heightPixels))
    }

    private fun click(page: AccessibilityNodeInfo, target: Rect?): Boolean {
        if (target == null) {
            if (active()) RuntimeLog.fault("拦截", "点击目标", "TARGET_UNAVAILABLE")
            return false
        }
        return gestureTool.tap(service, page, target) == GestureStatus.COMPLETED
    }

    private fun move(page: AccessibilityNodeInfo, target: Rect?,
                     arrived: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (!click(page, target)) return null
        releaseRoots()
        return awaitRoot(arrived)
    }

    private fun handBack(result: PrivateFollowUpResult = PrivateFollowUpResult(PrivateFollowUpResult.Status.COMPLETED, true, "INTERCEPTION_ON_RETURNED")): PrivateFollowUpResult {
        RuntimeLog.normal("拦截", "事务结果", "status=${result.status}; returned=${result.returnedToParent}; reason=${result.reason}")
        return result
    }

    private fun finishUnavailable(reason: String): PrivateFollowUpResult {
        if (active()) RuntimeLog.fault("拦截", "事务故障", reason)
        return returnUnavailable(reason)
    }

    /** Consume the already obtained action failure without submitting it again. */
    private fun returnUnavailable(reason: String): PrivateFollowUpResult {
        return handBack(PrivateFollowUpResult(PrivateFollowUpResult.Status.UNKNOWN, false, reason))
    }

    override fun executeWorker(): PrivateFollowUpResult {
        try {
            if (!active()) return handBack(PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "INTERRUPTED"))
            val chat = readRoot(parentMatches) ?: run {
                if (active()) RuntimeLog.fault("拦截", "入口页面", "FOLLOW_UP_SOURCE_UNCONFIRMED")
                return handBack(PrivateFollowUpResult(PrivateFollowUpResult.Status.FAILED, false, "FOLLOW_UP_SOURCE_UNCONFIRMED"))
            }
            val avatar = InterceptionPage.avatar(chat)
            if (avatar == null) {
                if (active()) RuntimeLog.fault("拦截", "入口目标", "INTERCEPTION_ENTRY_UNAVAILABLE")
                return handBack(PrivateFollowUpResult(PrivateFollowUpResult.Status.FAILED, true, "INTERCEPTION_ENTRY_UNAVAILABLE"))
            }
            RuntimeLog.normal("拦截", "入口目标", "头像入口已识别")
            var settings = move(chat, avatar,
                { actionable(InterceptionPage.settings(it)) && InterceptionPage.settingsOn(it) != null })
                ?: return returnUnavailable("INTERCEPTION_SETTINGS_UNCONFIRMED")
            if (InterceptionPage.settingsOn(settings) != true) {
                var control = move(settings, InterceptionPage.settings(settings), { InterceptionPage.checked(it) == true || actionable(InterceptionPage.offSwitch(it)) })
                    ?: return returnUnavailable("INTERCEPTION_CONTROL_UNCONFIRMED")
                if (InterceptionPage.checked(control) == false) {
                    if (!click(control, InterceptionPage.offSwitch(control)))
                        return returnUnavailable("INTERCEPTION_SWITCH_UNCONFIRMED")
                    releaseRoots()
                    control = awaitRoot { InterceptionPage.checked(it) == true }
                        ?: return returnUnavailable("INTERCEPTION_SWITCH_UNCONFIRMED")
                }
                if (InterceptionPage.checked(control) != true)
                    return finishUnavailable("INTERCEPTION_SWITCH_UNCONFIRMED")
                RuntimeLog.normal("拦截", "开关结果", "已开启")
                if (!recordEnabled()) RuntimeLog.fault("拦截", "事实保存", "INTERCEPTION_RECORD_UNCONFIRMED")
                releaseRoots()
                control = awaitRoot { actionable(InterceptionPage.dismiss(it)) }
                    ?: return returnUnavailable("INTERCEPTION_DISMISS_UNCONFIRMED")
                settings = move(control, InterceptionPage.dismiss(control),
                    { parentMatches(it) || (InterceptionPage.settings(it) != null && actionable(InterceptionPage.back(it))) })
                    ?: return returnUnavailable("INTERCEPTION_DISMISS_UNCONFIRMED")
                if (parentMatches(settings)) return handBack()
            } else if (!recordEnabled()) {
                RuntimeLog.fault("拦截", "事实保存", "INTERCEPTION_RECORD_UNCONFIRMED")
            }
            releaseRoots()
            settings = awaitRoot { InterceptionPage.settings(it) != null && actionable(InterceptionPage.back(it)) }
                ?: return returnUnavailable("INTERCEPTION_RETURN_UNCONFIRMED")
            move(settings, InterceptionPage.back(settings), parentMatches)
                ?: return returnUnavailable("INTERCEPTION_RETURN_UNCONFIRMED")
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

    fun offSwitch(page: AccessibilityNodeInfo): Rect? = PageTree.read(page)?.use {
        switch(it)?.takeIf { e -> !e.node.isChecked }?.node?.bounds
    }

    fun dismiss(page: AccessibilityNodeInfo): Rect? = PageTree.read(page)?.use { tree ->
        val title = unique(tree, "tv_title")?.takeIf { it.label() == "拦截消息" } ?: return@use null
        val root = page.bounds
        Rect(root.left, root.top, root.right, title.node.bounds.top)
            .takeIf { !it.isEmpty && tree.window.contains(it) && root.contains(it) }
    }

    /** The settings toolbar owns the anonymous return button. */
    fun back(page: AccessibilityNodeInfo): Rect? = PageTree.read(page)?.use { tree ->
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
