package com.freedom.transactions.conversation

import com.freedom.observation.api.Observation
import com.freedom.observation.event.*

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.GestureApi
import com.freedom.transactions.navigation.Navigation
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.page.*
import java.util.concurrent.atomic.AtomicBoolean

/** One chat's interception setting; its direct caller selects the target. */
internal class InterceptionTransaction(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val parentMatches: (AccessibilityNodeInfo) -> Boolean,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null,
    private val observation: Observation? = null,
    private val observationOrigin: RoundOrigin? = null
) : PrivateFollowUpTransaction {
    private val actionOrigin = "interception-" + java.util.UUID.randomUUID()
    private val actionConsumer = TransactionAction(service, gestureTool, origin = { actionOrigin }, observeAction = observeAction, observation = observation, observationOrigin = observationOrigin)
    private val nav = Navigation(service, actionConsumer, observation = observation,
        observationOrigin = { observationOrigin?.copy(transactionId = actionOrigin) })
    private val busy = AtomicBoolean()
    private enum class Stage { OPEN, CONTROL, ENABLE, DISMISS, BACK, DONE }
    @Volatile private var stage = Stage.OPEN
    @Volatile private var step = ActionStep()
    private var returned: PrivateFollowUpResult? = null
    private var terminal: PrivateFollowUpResult? = null
    private var returnFailure: PrivateFollowUpResult? = null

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
    private fun nativeActive(page: AccessibilityNodeInfo): Boolean {
        if (page.packageName?.toString() != MOMO) return false
        val window = page.window ?: return false
        return try { window.isActive && window.id == page.windowId } finally { window.recycle() }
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

    private fun next(value: Stage) {
        actionConsumer.retire(step)
        stage = value
        step = ActionStep()
    }

    private fun pending(reason: String) = PrivateFollowUpResult(PrivateFollowUpResult.Status.UNKNOWN, false, reason, finished = false)

    /** Preserve the independently settled side; an unchanged source is a no-progress result.
     * The actual physical request must drain before returning a terminal result. */
    private fun move(live: () -> Boolean, locate: (AccessibilityNodeInfo) -> Rect?,
                     arrived: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val source: (AccessibilityNodeInfo) -> Boolean = { locate(it) != null && !arrived(it) }
        if (step.submitted) return nav.settledTransition({ active(live) }, source, arrived).owned()
        val page = readRoot({ active(live) }) ?: return null
        if (arrived(page)) return null
        val target = locate(page) ?: return null
        if (actionConsumer.tap({ active(live) }, page, target, step) { p -> if (source(p)) locate(p) else null } ==
            GestureStatus.NOT_DISPATCHED) return null
        return nav.settledTransition({ active(live) }, source, arrived).owned()
    }

    private fun noProgress(live: () -> Boolean, page: AccessibilityNodeInfo): PrivateFollowUpResult {
        val result = PrivateFollowUpResult(
            if (step.status == GestureStatus.COMPLETED) PrivateFollowUpResult.Status.FAILED else PrivateFollowUpResult.Status.UNKNOWN,
            parentMatches(page), "INTERCEPTION_" + stage.name + "_NO_PROGRESS")
        if (result.returnedToParent || InterceptionPage.back(page) == null) return handBack(live, page, result)
        // Reuse the already verified settings return route. Preserve the original failure
        // while returning, rather than reopening CONTROL or reporting success.
        returnFailure = result
        next(Stage.BACK)
        return pending("FAILURE_RETURN_PENDING")
    }

    private fun handBack(live: () -> Boolean, page: AccessibilityNodeInfo?,
                         result: PrivateFollowUpResult = returnFailure?.copy(returnedToParent = true)
                             ?: PrivateFollowUpResult(PrivateFollowUpResult.Status.COMPLETED, true, "INTERCEPTION_ON_RETURNED")): PrivateFollowUpResult {
        terminal = result
        if (!active(live) || !actionConsumer.isDrained()) return pending("RETURN_PENDING")
        if (result.returnedToParent && (page == null || !parentMatches(page) || !nativeActive(page)))
            return pending("RETURN_PENDING")
        terminal = null
        actionConsumer.retire(step)
        reportTerminal(result)
        returned = result
        return result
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
        val page = nav.confirmed({ active(live) }, accept = parentMatches).owned()
        return handBack(live, page, returnFailure?.copy(returnedToParent = page != null)
            ?: PrivateFollowUpResult(status, page != null, reason))
    }

    private fun resumeReturn(live: () -> Boolean, result: PrivateFollowUpResult): PrivateFollowUpResult {
        val page = if (result.returnedToParent) nav.confirmed({ active(live) }, accept = parentMatches).owned() else null
        val actual = if (result.returnedToParent && page == null)
            PrivateFollowUpResult(if (result.status == PrivateFollowUpResult.Status.COMPLETED) PrivateFollowUpResult.Status.UNKNOWN else result.status,
                false, result.reason) else result
        val resumed = handBack(live, page, actual)
        if (returned === resumed) observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.interception", observationOrigin,
                actionOrigin, "DEFERRED_RETURN_RECHECK", false,
                result = if (resumed.returnedToParent) ObservationResult.SUCCESS else ObservationResult.UNKNOWN).copy(
                eventType = "RECOVERY_RESULT", cycle = null, stage = "RETURN_PENDING",
                attributes = mapOf("original_stage" to "RETURN_PENDING", "recovery_target" to "PARENT_RETURN",
                    "checkpoint_state" to if (result.returnedToParent) "RETURN_PREVIOUSLY_OBSERVED" else "RETURN_UNCONFIRMED",
                    "recovery_outcome" to if (resumed.returnedToParent) "RETURN_CONFIRMED" else "RETURN_UNCONFIRMED",
                    "business_outcome" to resumed.status.name)), occurredAtNanos = System.nanoTime())
        } }
        return resumed
    }

    /** Direct worker entry; the terminal result is consumed only after actual drain. */
    override fun executeWorker(live: () -> Boolean): PrivateFollowUpResult {
        if (!busy.compareAndSet(false, true)) return pending("INVOCATION_BUSY")
        try {
            returned?.let { return it }
            if (!active(live)) {
                actionConsumer.retire(step)
                return PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "STOPPED")
                    .also { reportTerminal(it); returned = it }
            }
            terminal?.let { return resumeReturn(live, it) }
            // Reconcile only an observed original chat or a proven local component.
            // A missing component alone is never a navigation instruction.
            val current = readRoot({ active(live) })
            if (current != null && stage != Stage.OPEN && stage != Stage.DONE && parentMatches(current) &&
                nav.confirmed({ active(live) }, current, parentMatches).owned() != null) {
                next(if (stage == Stage.DISMISS || stage == Stage.BACK) Stage.DONE else Stage.OPEN)
            }
            if (current != null && returnFailure == null && stage == Stage.BACK && InterceptionPage.settingsOn(current) == false &&
                nav.confirmed({ active(live) }, current) { InterceptionPage.settingsOn(it) == false }.owned() != null)
                next(Stage.CONTROL)
            while (active(live)) {
                val previousStage = stage
                releaseRoots()
                when (stage) {
                    Stage.OPEN -> {
                        if (!step.submitted) {
                            val page = readRoot({ active(live) }, accept = parentMatches) ?: return finishUnavailable(live, "INTERCEPTION_CHAT_UNCONFIRMED")
                            if (InterceptionPage.avatar(page) == null) {
                                val stable = nav.confirmed({ active(live) }, page, parentMatches).owned() ?: return finishUnavailable(live, "INTERCEPTION_CHAT_UNCONFIRMED")
                                if (InterceptionPage.avatar(stable) == null)
                                    return handBack(live, stable, PrivateFollowUpResult(PrivateFollowUpResult.Status.FAILED, true, "INTERCEPTION_ENTRY_UNAVAILABLE"))
                            }
                        }
                        val arrived = move(live, { p -> if (parentMatches(p)) InterceptionPage.avatar(p) else null },
                            { InterceptionPage.settings(it) != null }) ?: return finishUnavailable(live, "INTERCEPTION_SETTINGS_UNCONFIRMED")
                        if (InterceptionPage.settings(arrived) == null) return noProgress(live, arrived)
                        next(Stage.CONTROL)
                    }
                    Stage.CONTROL -> {
                        val page = readRoot({ active(live) }) { InterceptionPage.settings(it) != null ||
                            (step.submitted && InterceptionPage.checked(it) != null) }
                            ?: return finishUnavailable(live, "INTERCEPTION_CONTROL_UNCONFIRMED")
                        if (InterceptionPage.settings(page) != null && InterceptionPage.settingsOn(page) == true) next(Stage.BACK)
                        else {
                            val arrived = move(live, { p ->
                                if (InterceptionPage.settingsOn(p) != true) InterceptionPage.settings(p) else null
                            }, { InterceptionPage.checked(it) != null }) ?: return finishUnavailable(live, "INTERCEPTION_CONTROL_UNCONFIRMED")
                            if (InterceptionPage.checked(arrived) == null) return noProgress(live, arrived)
                            next(Stage.ENABLE)
                        }
                    }
                    Stage.ENABLE -> {
                        val page = readRoot({ active(live) }) { InterceptionPage.checked(it) != null ||
                            InterceptionPage.settings(it) != null } ?: return finishUnavailable(live, "INTERCEPTION_SWITCH_UNCONFIRMED")
                        if (InterceptionPage.settings(page) != null) {
                            next(Stage.CONTROL)
                            return pending("CONTROL_REOBSERVE")
                        }
                        if (InterceptionPage.checked(page) == true) next(Stage.DISMISS)
                        else {
                            val arrived = move(live, InterceptionPage::offSwitch, { InterceptionPage.checked(it) == true })
                                ?: return finishUnavailable(live, "INTERCEPTION_SWITCH_UNCONFIRMED")
                            if (InterceptionPage.checked(arrived) != true) return noProgress(live, arrived)
                            next(Stage.DISMISS)
                        }
                    }
                    Stage.DISMISS -> {
                        val page = nav.returnToComponent({ active(live) }, step,
                            { InterceptionPage.checked(it) == true },
                            { InterceptionPage.settings(it) != null || parentMatches(it) }, control = InterceptionPage::dismiss).owned()
                            ?: return finishUnavailable(live, "INTERCEPTION_DISMISS_UNCONFIRMED")
                        next(when {
                            parentMatches(page) -> Stage.DONE
                            InterceptionPage.settingsOn(page) == false -> Stage.CONTROL
                            else -> Stage.BACK
                        })
                    }
                    Stage.BACK -> {
                        val page = nav.returnToComponent({ active(live) }, step,
                            { InterceptionPage.settings(it) != null &&
                                (returnFailure != null || InterceptionPage.settingsOn(it) != false) },
                            parentMatches, control = InterceptionPage::back).owned()
                            ?: return finishUnavailable(live, "INTERCEPTION_RETURN_UNCONFIRMED")
                        next(Stage.DONE)
                        return handBack(live, page)
                    }
                    Stage.DONE -> {
                        val page = readRoot({ active(live) }, parentMatches) ?: return finishUnavailable(live, "INTERCEPTION_RETURN_UNCONFIRMED")
                        return handBack(live, page)
                    }
                }
                // A backward transition requires new page evidence, not another immediate action.
                if (stage.ordinal <= previousStage.ordinal) return pending("INTERCEPTION_PROGRESS")
            }
            actionConsumer.retire(step)
            return PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "STOPPED")
                .also { reportTerminal(it); returned = it }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            actionConsumer.retire(step)
            return PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "INTERRUPTED")
                .also { reportTerminal(it); returned = it }
        } finally {
            releaseRoots()
            busy.set(false)
        }
    }
}

/** Existing interception controls, located only when their step needs them. */
@Suppress("DEPRECATION")
internal object InterceptionPage {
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
        if (!status.textAvailable()) return@use null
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
        var count = 0
        fun visit(node: AccessibilityNodeInfo, parents: List<AccessibilityNodeInfo>): Boolean {
            if (parents.size >= 64 || ++count > 5000 || node.packageName?.toString() != MOMO ||
                node.windowId != page.windowId) return false
            if (node.protectedText()) return true
            // Only anonymous ImageButtons can be the return control. Do not read
            // bounds, parent geometry, enabled or clickability of unrelated nodes.
            if (node.className?.toString()?.substringAfterLast('.') == "ImageButton" &&
                node.viewIdResourceName.isNullOrBlank()) {
                val b = node.bounds
                if (b.valid() && root.contains(b) &&
                    b.right <= root.left + (root.right - root.left) / 3 &&
                    b.bottom <= root.top + (root.bottom - root.top) / 5 &&
                    node.isClickable && tree.usable(Entry(node, parents))) {
                    val parent = parents.lastOrNull()
                    if (parent != null && parent.isVisibleToUser && parent.isEnabled && parent.bounds.contains(b)) {
                        if (found != null) return false
                        found = b
                    }
                }
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: return false
                try { if (!visit(child, parents + node)) return false } finally { child.recycle() }
            }
            return true
        }
        if (visit(page, emptyList())) found else null
    }
}
