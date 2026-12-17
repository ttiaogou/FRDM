package com.freedom.transactions.conversation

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

    /** Interception owns its page evidence and return decision; GestureApi only dispatches. */
    private fun confirmed(current: () -> Boolean, accept: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? =
        readRoot(current, accept)

    private fun settledTransition(current: () -> Boolean,
                                  source: (AccessibilityNodeInfo) -> Boolean,
                                  destination: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val page = readRoot(current) ?: return null
        if (source(page) == destination(page)) {
            roots.remove(page)
            page.recycle()
            return null
        }
        return page
    }

    private fun returnToComponent(current: () -> Boolean, step: ActionStep,
                                  sourceMatches: (AccessibilityNodeInfo) -> Boolean,
                                  destination: (AccessibilityNodeInfo) -> Boolean,
                                  control: (AccessibilityNodeInfo) -> Rect?): AccessibilityNodeInfo? =
        returnToComponent(current, step, { page ->
            val from = sourceMatches(page)
            val to = destination(page)
            if (from == to) null else to
        }, control)

    private fun returnToComponent(current: () -> Boolean, step: ActionStep,
                                  side: (AccessibilityNodeInfo) -> Boolean?,
                                  control: (AccessibilityNodeInfo) -> Rect?,
                                  existing: AccessibilityNodeInfo? = null): AccessibilityNodeInfo? {
        if (!active(current)) return null
        fun readSide(): Pair<AccessibilityNodeInfo, Boolean>? {
            val page = readRoot(current) ?: return null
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
                if (!active(current)) return null
                gestureTool.clearActionStep(step)
                return observation.first
            }
            if (step.submitted && step.status == null) return null
            gestureTool.clearActionStep(step)
        }
        val page = observation.first
        val target = control(page) ?: return null
        if (gestureTool.tap(service, current, page, target, step) { fresh -> if (side(fresh) == false) control(fresh) else null } ==
            GestureStatus.NOT_DISPATCHED) return null
        val arrived = confirmed(current) { side(it) == true } ?: return null
        if (!active(current)) return null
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
    private fun move(live: () -> Boolean, locate: (AccessibilityNodeInfo) -> Rect?,
                     arrived: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val source: (AccessibilityNodeInfo) -> Boolean = { locate(it) != null && !arrived(it) }
        if (step.submitted) return settledTransition({ active(live) }, source, arrived).owned()
        val page = readRoot({ active(live) }) ?: return null
        if (arrived(page)) return null
        val target = locate(page) ?: return null
        if (gestureTool.tap(service, { active(live) }, page, target, step) { p -> if (source(p)) locate(p) else null } ==
            GestureStatus.NOT_DISPATCHED) return null
        return settledTransition({ active(live) }, source, arrived).owned()
    }

    private fun noProgress(live: () -> Boolean, page: AccessibilityNodeInfo, phase: String): PrivateFollowUpResult {
        val result = PrivateFollowUpResult(
            if (step.status == GestureStatus.COMPLETED) PrivateFollowUpResult.Status.FAILED else PrivateFollowUpResult.Status.UNKNOWN,
            parentMatches(page), "INTERCEPTION_" + phase + "_NO_PROGRESS")
        if (result.returnedToParent || InterceptionPage.back(page) == null) return handBack(live, page, result)
        nextAction()
        val parent = returnToComponent({ active(live) }, step,
            { InterceptionPage.settings(it) != null }, parentMatches, control = InterceptionPage::back).owned()
        return handBack(live, parent, result.copy(returnedToParent = parent != null))
    }

    private fun handBack(live: () -> Boolean, page: AccessibilityNodeInfo?,
                         result: PrivateFollowUpResult = PrivateFollowUpResult(PrivateFollowUpResult.Status.COMPLETED, true, "INTERCEPTION_ON_RETURNED")): PrivateFollowUpResult {
        val actual = if (!active(live)) PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "STOPPED")
            else if (result.returnedToParent && (page == null || !parentMatches(page) || !nativeActive(page)))
                result.copy(status = if (result.status == PrivateFollowUpResult.Status.COMPLETED) PrivateFollowUpResult.Status.UNKNOWN else result.status,
                    returnedToParent = false)
            else result
        gestureTool.retire(step)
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

    /** The existing bounded read/return failed. No new action follows this terminal decision. */
    private fun finishUnavailable(live: () -> Boolean, reason: String,
                                  status: PrivateFollowUpResult.Status = PrivateFollowUpResult.Status.UNKNOWN): PrivateFollowUpResult {
        val page = confirmed({ active(live) }, accept = parentMatches).owned()
        // A completed physical return with no confirmed parent is a concrete local
        // failure, not merely an unavailable sample. Preserve the terminal fault
        // record while leaving transient reads as UNKNOWN.
        val terminalStatus = if (status == PrivateFollowUpResult.Status.UNKNOWN &&
            step.status == GestureStatus.COMPLETED && reason.contains("UNCONFIRMED"))
            PrivateFollowUpResult.Status.FAILED else status
        return handBack(live, page, PrivateFollowUpResult(terminalStatus, page != null, reason))
    }

    override fun executeWorker(live: () -> Boolean): PrivateFollowUpResult {
        try {
            if (!active(live)) return handBack(live, null)
            val chat = readRoot({ active(live) }, accept = parentMatches)
                ?: return finishUnavailable(live, "INTERCEPTION_CHAT_UNCONFIRMED")
            if (InterceptionPage.avatar(chat) == null) {
                val stable = confirmed({ active(live) }, parentMatches).owned()
                    ?: return finishUnavailable(live, "INTERCEPTION_CHAT_UNCONFIRMED")
                if (InterceptionPage.avatar(stable) == null)
                    return handBack(live, stable, PrivateFollowUpResult(PrivateFollowUpResult.Status.FAILED, true, "INTERCEPTION_ENTRY_UNAVAILABLE"))
            }
            val settings = move(live, { p -> if (parentMatches(p)) InterceptionPage.avatar(p) else null },
                { InterceptionPage.settings(it) != null })
                ?: return finishUnavailable(live, "INTERCEPTION_SETTINGS_UNCONFIRMED")
            if (InterceptionPage.settings(settings) == null) return noProgress(live, settings, "OPEN")
            val alreadyOn = InterceptionPage.settingsOn(settings) == true
            nextAction()
            if (!alreadyOn) {
                val control = move(live, { p ->
                    if (InterceptionPage.settingsOn(p) != true) InterceptionPage.settings(p) else null
                }, { InterceptionPage.checked(it) != null })
                    ?: return finishUnavailable(live, "INTERCEPTION_CONTROL_UNCONFIRMED")
                val checked = InterceptionPage.checked(control)
                    ?: return noProgress(live, control, "CONTROL")
                nextAction()
                if (!checked) {
                    val enabled = move(live, InterceptionPage::offSwitch, { InterceptionPage.checked(it) == true })
                        ?: return finishUnavailable(live, "INTERCEPTION_SWITCH_UNCONFIRMED")
                    if (InterceptionPage.checked(enabled) != true) return noProgress(live, enabled, "ENABLE")
                    nextAction()
                }
                val dismissed = returnToComponent({ active(live) }, step,
                    { InterceptionPage.checked(it) == true },
                    { InterceptionPage.settings(it) != null || parentMatches(it) }, control = InterceptionPage::dismiss).owned()
                    ?: return finishUnavailable(live, "INTERCEPTION_DISMISS_UNCONFIRMED")
                if (parentMatches(dismissed)) return handBack(live, dismissed)
                if (InterceptionPage.settingsOn(dismissed) == false) return noProgress(live, dismissed, "DISMISS")
                nextAction()
            }
            val parent = returnToComponent({ active(live) }, step,
                { InterceptionPage.settings(it) != null && InterceptionPage.settingsOn(it) != false },
                parentMatches, control = InterceptionPage::back).owned()
                ?: return finishUnavailable(live, "INTERCEPTION_RETURN_UNCONFIRMED")
            return handBack(live, parent)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            val result = PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "INTERRUPTED")
            gestureTool.retire(step)
            reportTerminal(result)
            return result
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
        if (switch(tree)?.node?.isChecked != true) return@use null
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
