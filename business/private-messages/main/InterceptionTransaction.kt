package com.freedom.business.privatemessages

import com.freedom.observation.api.Observation
import com.freedom.observation.event.*

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.gesture.api.*
import com.freedom.gesture.api.ActionStep
import com.freedom.transactions.page.*

/** One chat's interception setting; its direct caller selects the target. */
internal class InterceptionTransaction(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val parentMatches: (AccessibilityNodeInfo) -> Boolean,
    private val observation: Observation? = null,
    private val observationOrigin: RoundOrigin? = null
) : PrivateFollowUpTransaction {
    private val actionOrigin = "interception-" + java.util.UUID.randomUUID()
    @Volatile private var step = ActionStep()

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

    private fun returnToComponent(step: ActionStep,
                                  side: (AccessibilityNodeInfo) -> Boolean?,
                                  control: (AccessibilityNodeInfo) -> Rect?,
                                  existing: AccessibilityNodeInfo? = null): AccessibilityNodeInfo? {
        if (!active()) return null
        fun readSide(): Pair<AccessibilityNodeInfo, Boolean>? {
            val page = readRoot() ?: return null
            val value = side(page)
            if (value == null) {
                roots.remove(page)
                page.recycle()
                return null
            }
            return page to value
        }
        val prepared = if (!step.submitted && existing != null && nativeActive(existing))
            side(existing)?.let { existing to it } else null
        var observation = prepared ?: readSide() ?: return null
        if (step.submitted || observation.second) {
            if (prepared != null) observation = readSide() ?: return null
            if (observation.second) {
                if (!active()) return null
                gestureTool.clearActionStep(step)
                return observation.first
            }
            if (step.submitted) return null
        }
        val page = observation.first
        val target = control(page) ?: return null
        if (gestureTool.tap(service, page, target, step) { fresh -> if (side(fresh) == false) control(fresh) else null } ==
            GestureStatus.NOT_DISPATCHED) return null
        val arrived = readRoot() { side(it) == true } ?: return null
        if (!active()) return null
        gestureTool.clearActionStep(step)
        return arrived
    }

    private fun nextAction() {
        gestureTool.retire(step)
        step = ActionStep()
        releaseRoots()
    }

    /** Preserve the independently settled side; an unchanged source is a no-progress result.
     * The actual physical request must drain before returning a terminal result. */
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

    private fun noProgress(page: AccessibilityNodeInfo, phase: String): PrivateFollowUpResult {
        val result = PrivateFollowUpResult(
            if (step.status == GestureStatus.COMPLETED) PrivateFollowUpResult.Status.FAILED else PrivateFollowUpResult.Status.UNKNOWN,
            parentMatches(page), "INTERCEPTION_" + phase + "_NO_PROGRESS")
        return if (result.returnedToParent) handBack(page, result)
        else finishUnavailable(result.reason, result.status)
    }

    private fun handBack(page: AccessibilityNodeInfo?,
                         result: PrivateFollowUpResult = PrivateFollowUpResult(PrivateFollowUpResult.Status.COMPLETED, true, "INTERCEPTION_ON_RETURNED")): PrivateFollowUpResult {
        val actual = if (!active()) PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "INTERRUPTED")
            else if (result.returnedToParent && (page == null || !parentMatches(page) || !nativeActive(page)))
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
            archive.submit(ObservationRecord.fromTransaction("transactions.interception",
                observationOrigin, actionOrigin, result.reason, fault,
                result = when (result.status) {
                    PrivateFollowUpResult.Status.COMPLETED -> if (result.returnedToParent) ObservationResult.SUCCESS else ObservationResult.UNKNOWN
                    PrivateFollowUpResult.Status.FAILED -> ObservationResult.FAILURE
                    PrivateFollowUpResult.Status.UNKNOWN -> ObservationResult.UNKNOWN
                    PrivateFollowUpResult.Status.CANCELLED -> ObservationResult.CANCELLED
                }), occurredAtNanos = System.nanoTime())
        } }
    }

    /** Return from the actual interception page after a failed business action. */
    private fun finishUnavailable(reason: String,
                                  status: PrivateFollowUpResult.Status = PrivateFollowUpResult.Status.UNKNOWN): PrivateFollowUpResult {
        var page = readRoot()
        // A completed physical return with no confirmed parent is a concrete local
        // failure, not merely an unavailable sample. Preserve the terminal fault
        // record while leaving transient reads as UNKNOWN.
        val terminalStatus = if (status == PrivateFollowUpResult.Status.UNKNOWN &&
            step.status == GestureStatus.COMPLETED && reason.contains("UNCONFIRMED"))
            PrivateFollowUpResult.Status.FAILED else status
        if (page != null && !parentMatches(page) &&
            (!step.submitted || step.status != null) &&
            reason != "INTERCEPTION_RETURN_UNCONFIRMED" &&
            reason != "INTERCEPTION_DISMISS_UNCONFIRMED") {
            if (InterceptionPage.checked(page) != null) {
                nextAction()
                page = returnToComponent(step, { fresh ->
                    when {
                        parentMatches(fresh) || InterceptionPage.settings(fresh) != null -> true
                        InterceptionPage.checked(fresh) != null -> false
                        else -> null
                    }
                }, control = InterceptionPage::dismissFailure)
            }
            if (page != null && !parentMatches(page) && InterceptionPage.back(page) != null) {
                nextAction()
                page = returnToComponent(step, { fresh ->
                    when {
                        parentMatches(fresh) -> true
                        InterceptionPage.settings(fresh) != null -> false
                        else -> null
                    }
                }, control = InterceptionPage::back)
            }
        }
        return handBack(page, PrivateFollowUpResult(terminalStatus, page?.let(parentMatches) == true, reason))
    }

    override fun executeWorker(): PrivateFollowUpResult {
        try {
            if (!active()) return handBack(null)
            val chat = readRoot(accept = parentMatches)
                ?: return finishUnavailable("INTERCEPTION_CHAT_UNCONFIRMED")
            if (InterceptionPage.avatar(chat) == null) {
                val stable = readRoot(parentMatches).owned()
                    ?: return finishUnavailable("INTERCEPTION_CHAT_UNCONFIRMED")
                if (InterceptionPage.avatar(stable) == null)
                    return handBack(stable, PrivateFollowUpResult(PrivateFollowUpResult.Status.FAILED, true, "INTERCEPTION_ENTRY_UNAVAILABLE"))
            }
            val settings = move({ p -> if (parentMatches(p)) InterceptionPage.avatar(p) else null },
                { InterceptionPage.settings(it) != null })
                ?: return finishUnavailable("INTERCEPTION_SETTINGS_UNCONFIRMED")
            if (InterceptionPage.settings(settings) == null) return noProgress(settings, "OPEN")
            val alreadyOn = InterceptionPage.settingsOn(settings) == true
            nextAction()
            if (!alreadyOn) {
                val control = move({ p ->
                    if (InterceptionPage.settingsOn(p) != true) InterceptionPage.settings(p) else null
                }, { InterceptionPage.checked(it) != null })
                    ?: return finishUnavailable("INTERCEPTION_CONTROL_UNCONFIRMED")
                val checked = InterceptionPage.checked(control)
                    ?: return noProgress(control, "CONTROL")
                nextAction()
                if (!checked) {
                    val enabled = move(InterceptionPage::offSwitch, { InterceptionPage.checked(it) == true })
                        ?: return finishUnavailable("INTERCEPTION_SWITCH_UNCONFIRMED")
                    if (InterceptionPage.checked(enabled) != true) return noProgress(enabled, "ENABLE")
                    nextAction()
                }
                val dismissed = returnToComponent(step,
                    { page ->
                        val from = InterceptionPage.checked(page) == true
                        val to = InterceptionPage.settings(page) != null || parentMatches(page)
                        if (from == to) null else to
                    }, control = InterceptionPage::dismiss).owned()
                    ?: return finishUnavailable("INTERCEPTION_DISMISS_UNCONFIRMED")
                if (parentMatches(dismissed)) return handBack(dismissed)
                if (InterceptionPage.settingsOn(dismissed) == false) return noProgress(dismissed, "DISMISS")
                nextAction()
            }
            val parent = returnToComponent(step,
                { page ->
                    val from = InterceptionPage.settings(page) != null && InterceptionPage.settingsOn(page) != false
                    val to = parentMatches(page)
                    if (from == to) null else to
                }, control = InterceptionPage::back).owned()
                ?: return finishUnavailable("INTERCEPTION_RETURN_UNCONFIRMED")
            return handBack(parent)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            val result = PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "INTERRUPTED")
            reportTerminal(result)
            return result
        } finally {
            try {
                gestureTool.retire(step)
            } finally {
                releaseRoots()
            }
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

    fun dismiss(page: AccessibilityNodeInfo): Rect? = dismissControl(page, true)

    fun dismissFailure(page: AccessibilityNodeInfo): Rect? = dismissControl(page, false)

    private fun dismissControl(page: AccessibilityNodeInfo, requireChecked: Boolean): Rect? = PageTree.read(page)?.use { tree ->
        val control = switch(tree) ?: return@use null
        if (requireChecked && !control.node.isChecked) return@use null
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
