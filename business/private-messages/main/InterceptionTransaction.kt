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
    private val parentMatches: (AccessibilityNodeInfo) -> Boolean,
    private val parentDeparted: (AccessibilityNodeInfo) -> Boolean,


    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean
) : PrivateFollowUpTransaction {
    private val actionOrigin = "interception-" + java.util.UUID.randomUUID()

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

    private inline fun awaitPage(after: Long, accept: (AccessibilityNodeInfo) -> Boolean, onDeparted: (String) -> Nothing): AccessibilityNodeInfo? {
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
                    onDeparted("PAGE_DEPARTED")
                }
            }
            if (observed != boundary) {
                boundary = observed
                continue
            }
            if (!awaitChange(boundary, null)) break
        }
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        onDeparted("WAIT_ENDED")
    }

    private fun click(page: AccessibilityNodeInfo, locate: (AccessibilityNodeInfo) -> Rect?): Boolean {
        val target = locate(page) ?: run {
            if (active()) RuntimeLog.fault("拦截", "点击目标", "TARGET_UNAVAILABLE", service)
            return false
        }
        return gestureTool.tap(service, page, target) == GestureStatus.COMPLETED
    }

    private inline fun move(page: AccessibilityNodeInfo, noinline locate: (AccessibilityNodeInfo) -> Rect?,
                     arrived: (AccessibilityNodeInfo) -> Boolean, onDeparted: (String) -> Nothing): AccessibilityNodeInfo? {
        val boundary = currentChange()
        if (!click(page, locate)) return null
        releaseRoots()
        return awaitPage(boundary, arrived, onDeparted)
    }

    private fun handBack(page: AccessibilityNodeInfo?,
                         result: PrivateFollowUpResult = PrivateFollowUpResult(PrivateFollowUpResult.Status.COMPLETED, true, "INTERCEPTION_ON_RETURNED")): PrivateFollowUpResult {
        val actual = if (!active()) PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "INTERRUPTED")
            else if (result.returnedToParent && (page == null || !parentMatches(page) || !nativeActive(page))) {
                RuntimeLog.fault("拦截", "返回页面", "INTERCEPTION_RETURN_UNCONFIRMED", service)
                result.copy(status = if (result.status == PrivateFollowUpResult.Status.COMPLETED) PrivateFollowUpResult.Status.UNKNOWN else result.status,
                    returnedToParent = false)
            } else result
        RuntimeLog.normal("拦截", "事务结果", "status=${actual.status}; returned=${actual.returnedToParent}; reason=${actual.reason}")
        return actual
    }

    private fun finishUnavailable(reason: String): PrivateFollowUpResult {
        if (active()) RuntimeLog.fault("拦截", "事务故障", reason, service)
        return returnUnavailable(reason)
    }

    /** Consume the already obtained action failure without submitting it again. */
    private fun returnUnavailable(reason: String): PrivateFollowUpResult {
        val page = readRoot()
        return handBack(page, PrivateFollowUpResult(PrivateFollowUpResult.Status.UNKNOWN,
            page?.let(parentMatches) == true, reason))
    }

    private fun departed(reason: String) = handBack(null,
        PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, reason))

    override fun executeWorker(): PrivateFollowUpResult {
        try {
            if (!active()) return handBack(null)
            val chat = readRoot(parentMatches) ?: run {
                if (active()) RuntimeLog.fault("拦截", "入口页面", "FOLLOW_UP_SOURCE_UNCONFIRMED", service)
                return handBack(null, PrivateFollowUpResult(PrivateFollowUpResult.Status.FAILED, false, "FOLLOW_UP_SOURCE_UNCONFIRMED"))
            }
            if (InterceptionPage.avatar(chat) == null) {
                if (active()) RuntimeLog.fault("拦截", "入口目标", "INTERCEPTION_ENTRY_UNAVAILABLE", service)
                return handBack(chat, PrivateFollowUpResult(PrivateFollowUpResult.Status.FAILED, true, "INTERCEPTION_ENTRY_UNAVAILABLE"))
            }
            RuntimeLog.normal("拦截", "入口目标", "头像入口已识别")
            var settings = move(chat, { p -> if (parentMatches(p)) InterceptionPage.avatar(p) else null },
                { InterceptionPage.settings(it) != null }) { return departed(it) }
                ?: return returnUnavailable("INTERCEPTION_SETTINGS_UNCONFIRMED")
            if (InterceptionPage.settingsOn(settings) != true) {
                var control = move(settings, { p ->
                    if (InterceptionPage.settingsOn(p) != true) InterceptionPage.settings(p) else null
                }, { InterceptionPage.checked(it) != null }) { return departed(it) }
                    ?: return returnUnavailable("INTERCEPTION_CONTROL_UNCONFIRMED")
                if (InterceptionPage.checked(control) == false) {
                    if (!click(control, InterceptionPage::offSwitch))
                        return returnUnavailable("INTERCEPTION_SWITCH_UNCONFIRMED")
                    releaseRoots()
                    control = readRoot { InterceptionPage.checked(it) != null }
                        ?: return finishUnavailable("INTERCEPTION_SWITCH_UNCONFIRMED")
                }
                if (InterceptionPage.checked(control) != true)
                    return finishUnavailable("INTERCEPTION_SWITCH_UNCONFIRMED")
                RuntimeLog.normal("拦截", "开关结果", "已开启")
                settings = move(control, InterceptionPage::dismiss,
                    { parentMatches(it) || InterceptionPage.settings(it) != null }) { return departed(it) }
                    ?: return returnUnavailable("INTERCEPTION_DISMISS_UNCONFIRMED")
                if (parentMatches(settings)) return handBack(settings)
                if (InterceptionPage.settingsOn(settings) == false)
                    return finishUnavailable("INTERCEPTION_DISMISS_NO_PROGRESS")
            }
            val parent = move(settings, InterceptionPage::back, parentMatches) { return departed(it) }
                ?: return returnUnavailable("INTERCEPTION_RETURN_UNCONFIRMED")
            return handBack(parent)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return handBack(null)
        } finally {
            releaseRoots()
        }
    }

}

/** Existing interception controls, located only when their step needs them. */
@Suppress("DEPRECATION")
internal object InterceptionPage {
    private class BackEvidenceUnavailable : RuntimeException()
    private fun unique(tree: PageTree, id: String, kind: String): Entry? =
        tree.find(id)?.singleOrNull { it.kind == kind && tree.usable(it) }

    fun avatar(page: AccessibilityNodeInfo): Rect? = PageTree.read(page)?.use {
        unique(it, "chat_toolbar_avatar", "ImageView")?.node?.bounds
    }

    private fun row(tree: PageTree) = unique(tree, "setting_layout_harass", "LinearLayout")

    private fun settings(tree: PageTree): Rect? =
        if (unique(tree, "tv_title", "TextView")?.label() == "拦截消息") null else row(tree)?.node?.bounds

    fun settings(page: AccessibilityNodeInfo): Rect? = PageTree.read(page)?.use { settings(it) }

    fun settingsOn(page: AccessibilityNodeInfo): Boolean? = PageTree.read(page)?.use { tree ->
        val row = row(tree) ?: return@use null
        val status = tree.find("tv_harass_status")?.singleOrNull {
            it.kind == "TextView" && it.below(row) && tree.usable(it)
        } ?: return@use null
        when (status.text()?.trim().orEmpty()) {
            "已开启" -> true
            "" -> false
            else -> null
        }
    }

    private fun switch(tree: PageTree): Entry? {
        if (unique(tree, "tv_title", "TextView")?.label() != "拦截消息") return null
        return unique(tree, "btn_switch", "CompoundButton")?.takeIf { it.node.isCheckable }
    }

    fun checked(page: AccessibilityNodeInfo): Boolean? = PageTree.read(page)?.use { switch(it)?.node?.isChecked }

    fun offSwitch(page: AccessibilityNodeInfo): Rect? = PageTree.read(page)?.use {
        switch(it)?.takeIf { e -> !e.node.isChecked }?.node?.bounds
    }

    fun dismiss(page: AccessibilityNodeInfo): Rect? = PageTree.read(page)?.use { tree ->
        val control = switch(tree) ?: return@use null
        if (!control.node.isChecked) return@use null
        val title = unique(tree, "tv_title", "TextView") ?: return@use null
        val root = page.bounds
        Rect(root.left, root.top, root.right, title.node.bounds.top)
            .takeIf { !it.isEmpty && tree.window.contains(it) && root.contains(it) }
    }

    /** Anonymous return ImageButton has no stable ID. Check the necessary
     * top-left structural evidence directly and stop on ambiguity. */
    fun back(page: AccessibilityNodeInfo): Rect? = PageTree.read(page)?.use { tree ->
        if (settings(tree) == null) return@use null
        val root = page.bounds
        var found: Rect? = null
        val owned = ArrayList<AccessibilityNodeInfo>()
        try {
            for (entry in walkNodes(Entry(page, emptyList()), identity = { it.node },
                descend = { !it.node.protectedText() }, childCount = { it.node.childCount },
                child = { parent, index ->
                    val child = parent.node.getChild(index) ?: throw BackEvidenceUnavailable()
                    owned += child
                    if (child.packageName?.toString() != MOMO || child.windowId != page.windowId)
                        throw BackEvidenceUnavailable()
                    Entry(child, parent.parents + parent.node)
                }, failure = { BackEvidenceUnavailable() })) {
                val node = entry.node
                if (node.packageName?.toString() != MOMO || node.windowId != page.windowId) return null
                if (node.protectedText()) continue
                // Only anonymous ImageButtons can be the return control. Do not read
                // bounds, parent geometry, enabled or clickability of unrelated nodes.
                if (node.className?.toString()?.substringAfterLast('.') == "ImageButton" &&
                    node.viewIdResourceName.isNullOrBlank()) {
                    val b = node.bounds
                    if (b.valid() && root.contains(b) &&
                        b.right <= root.left + (root.right - root.left) / 3 &&
                        b.bottom <= root.top + (root.bottom - root.top) / 5 &&
                        node.isClickable && tree.usable(entry)) {
                        val parent = entry.parents.lastOrNull()
                        if (parent != null && parent.isVisibleToUser && parent.isEnabled && parent.bounds.contains(b)) {
                            if (found != null) return null
                            found = b
                        }
                    }
                }
            }
            return found
        } catch (_: BackEvidenceUnavailable) { return null }
        finally { owned.asReversed().forEach { it.recycle() } }
    }
}
