package com.freedom.transactions.conversation

import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.AccessibilityClient
import com.freedom.accessibility.api.PageSnapshot
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.GestureApi
import com.freedom.accessibility.api.AccessibilityAuthorization
import com.freedom.transactions.navigation.Navigation
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.page.*
import java.util.concurrent.atomic.AtomicBoolean

/** One chat's interception setting; its direct caller selects the target. */
internal class InterceptionTransaction(
    private val accessibility: AccessibilityClient,
    private val gestureTool: GestureApi,
    private val parentMatches: (PageSnapshot) -> Boolean,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null
) : PrivateFollowUpTransaction {
    private val connection = accessibility.status()
    private val actionOrigin = "interception-" + java.util.UUID.randomUUID()
    private val actionConsumer = TransactionAction(accessibility, gestureTool, origin = { actionOrigin }, observeAction = observeAction)
    private val nav = Navigation(accessibility, actionConsumer)
    private val busy = AtomicBoolean()
    private enum class Stage { OPEN, CONTROL, ENABLE, DISMISS, BACK, DONE }
    @Volatile private var stage = Stage.OPEN
    @Volatile private var step = ActionStep()
    private var returned: PrivateFollowUpResult? = null
    private var terminal: PrivateFollowUpResult? = null
    private var returnFailure: PrivateFollowUpResult? = null

    private fun active(live: () -> Boolean): Boolean {
        if (Thread.currentThread().isInterrupted || !live()) return false
        val status = accessibility.status()
        return status.authorization == AccessibilityAuthorization.GRANTED &&
            status.bound && status.initialized && status.configurationApplied &&
            status.connectionGeneration == connection.connectionGeneration &&
            status.configurationGeneration == connection.configurationGeneration &&
            status.interruptCount == connection.interruptCount
    }

    private fun next(value: Stage) {
        actionConsumer.retire(step)
        stage = value
        step = ActionStep()
    }

    private fun pending(reason: String) = PrivateFollowUpResult(PrivateFollowUpResult.Status.UNKNOWN, false, reason, finished = false)

    /** Preserve the independently settled side; an unchanged source is a no-progress result.
     * The actual physical request must drain before returning a terminal result. */
    private fun move(live: () -> Boolean, locate: (PageSnapshot) -> ScreenBounds?,
                     arrived: (PageSnapshot) -> Boolean): PageSnapshot? {
        val source: (PageSnapshot) -> Boolean = { locate(it) != null && !arrived(it) }
        if (step.submitted) return nav.settledTransition({ active(live) }, source, arrived)
        val page = nav.readExistingOrFresh({ active(live) }, accept = source) ?: return null
        val target = locate(page) ?: return null
        if (actionConsumer.tap({ active(live) }, page, target, step) { p -> if (source(p)) locate(p) else null } ==
            GestureStatus.NOT_DISPATCHED) return null
        return nav.settledTransition({ active(live) }, source, arrived)
    }

    private fun noProgress(live: () -> Boolean, page: PageSnapshot): PrivateFollowUpResult {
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

    private fun handBack(live: () -> Boolean, page: PageSnapshot?,
                         result: PrivateFollowUpResult = returnFailure?.copy(returnedToParent = true)
                             ?: PrivateFollowUpResult(PrivateFollowUpResult.Status.COMPLETED, true, "INTERCEPTION_ON_RETURNED")): PrivateFollowUpResult {
        terminal = result
        if (!active(live) || !actionConsumer.isDrained()) return pending("RETURN_PENDING")
        if (result.returnedToParent && (page == null || !parentMatches(page) || !page.isCurrent(accessibility.status())))
            return pending("RETURN_PENDING")
        terminal = null
        actionConsumer.retire(step)
        returned = result
        return result
    }

    /** The existing bounded read/return failed. No new action follows this terminal decision. */
    private fun finishUnavailable(live: () -> Boolean, reason: String,
                                  status: PrivateFollowUpResult.Status = PrivateFollowUpResult.Status.UNKNOWN): PrivateFollowUpResult {
        val page = nav.confirmed({ active(live) }, accept = parentMatches)
        return handBack(live, page, returnFailure?.copy(returnedToParent = page != null)
            ?: PrivateFollowUpResult(status, page != null, reason))
    }

    private fun resumeReturn(live: () -> Boolean, result: PrivateFollowUpResult): PrivateFollowUpResult {
        val page = if (result.returnedToParent) nav.confirmed({ active(live) }, accept = parentMatches) else null
        val actual = if (result.returnedToParent && page == null)
            PrivateFollowUpResult(if (result.status == PrivateFollowUpResult.Status.COMPLETED) PrivateFollowUpResult.Status.UNKNOWN else result.status,
                false, result.reason) else result
        return handBack(live, page, actual)
    }

    /** Direct worker entry; the terminal result is consumed only after actual drain. */
    override fun executeWorker(live: () -> Boolean): PrivateFollowUpResult {
        if (!busy.compareAndSet(false, true)) return pending("INVOCATION_BUSY")
        try {
            returned?.let { return it }
            if (!active(live)) {
                actionConsumer.retire(step)
                return PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "STOPPED")
                    .also { returned = it }
            }
            terminal?.let { return resumeReturn(live, it) }
            // Reconcile only an observed original chat or a proven local component.
            // A missing component alone is never a navigation instruction.
            val current = nav.readCurrentOnce { active(live) }
            if (current != null && stage != Stage.OPEN && stage != Stage.DONE && parentMatches(current) &&
                nav.confirmed({ active(live) }, current, parentMatches) != null) {
                next(if (stage == Stage.DISMISS || stage == Stage.BACK) Stage.DONE else Stage.OPEN)
            }
            if (current != null && returnFailure == null && stage == Stage.BACK && InterceptionPage.settingsOn(current) == false &&
                nav.confirmed({ active(live) }, current) { InterceptionPage.settingsOn(it) == false } != null)
                next(Stage.CONTROL)
            repeat(8) {
                when (stage) {
                    Stage.OPEN -> {
                        if (!step.submitted) {
                            val page = nav.readExistingOrFresh({ active(live) }, accept = parentMatches) ?: return finishUnavailable(live, "INTERCEPTION_CHAT_UNCONFIRMED")
                            if (InterceptionPage.avatar(page) == null) {
                                val stable = nav.confirmed({ active(live) }, page, parentMatches) ?: return finishUnavailable(live, "INTERCEPTION_CHAT_UNCONFIRMED")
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
                        val page = nav.read({ active(live) }) { InterceptionPage.settings(it) != null ||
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
                        val page = nav.read({ active(live) }) { InterceptionPage.checked(it) != null ||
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
                            { InterceptionPage.settings(it) != null || parentMatches(it) }, control = InterceptionPage::dismiss)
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
                            parentMatches, control = InterceptionPage::back)
                            ?: return finishUnavailable(live, "INTERCEPTION_RETURN_UNCONFIRMED")
                        next(Stage.DONE)
                        return handBack(live, page)
                    }
                    Stage.DONE -> {
                        val page = nav.read({ active(live) }, parentMatches) ?: return finishUnavailable(live, "INTERCEPTION_RETURN_UNCONFIRMED")
                        return handBack(live, page)
                    }
                }
            }
            return pending("INTERCEPTION_PROGRESS")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            actionConsumer.retire(step)
            return PrivateFollowUpResult(PrivateFollowUpResult.Status.CANCELLED, false, "INTERRUPTED")
                .also { returned = it }
        } finally {
            busy.set(false)
        }
    }
}

/** PP-DEV's observed component contract, expressed on Main's detached tree. */
internal object InterceptionPage {
    private fun unique(tree: PageTree, id: String, kind: String): Entry? =
        tree.entries.singleOrNull { it.id == id && it.kind == kind && tree.usable(it) }

    fun avatar(page: PageSnapshot): ScreenBounds? = PageTree.read(page, requireText = false)?.let {
        unique(it, "chat_toolbar_avatar", "ImageView")?.node?.bounds
    }

    private fun row(tree: PageTree) = unique(tree, "setting_layout_harass", "LinearLayout")

    private fun settings(tree: PageTree): ScreenBounds? =
        // A modal is a different step even if the underlying settings row remains exposed.
        if (unique(tree, "tv_title", "TextView")?.label() == "拦截消息") null else row(tree)?.node?.bounds

    fun settings(page: PageSnapshot): ScreenBounds? = PageTree.read(page)?.let(::settings)

    fun settingsOn(page: PageSnapshot): Boolean? {
        val tree = PageTree.read(page) ?: return null
        val row = row(tree) ?: return null
        val status = tree.entries.singleOrNull { it.id == "tv_harass_status" && it.kind == "TextView" &&
            it.below(row) && tree.usable(it) } ?: return null
        return when (status.node.text?.trim().orEmpty()) {
            "已开启" -> true
            "" -> if (status.node.textRead == com.freedom.accessibility.api.NodeSnapshot.FieldRead.COMPLETE ||
                page.partialReason == null) false else null
            else -> null
        }
    }

    private fun switch(tree: PageTree): Entry? {
        if (unique(tree, "tv_title", "TextView")?.label() != "拦截消息") return null
        return unique(tree, "btn_switch", "CompoundButton")?.takeIf { it.node.checkable == true }
    }

    fun checked(page: PageSnapshot): Boolean? = PageTree.read(page)?.let { switch(it)?.node?.checked }

    fun offSwitch(page: PageSnapshot): ScreenBounds? = PageTree.read(page)?.let {
        switch(it)?.takeIf { e -> e.node.checked == false }?.node?.bounds
    }

    fun dismiss(page: PageSnapshot): ScreenBounds? {
        val tree = PageTree.read(page) ?: return null
        if (switch(tree)?.node?.checked != true) return null
        val title = unique(tree, "tv_title", "TextView") ?: return null
        val root = page.nodes.bounds
        return ScreenBounds(root.left, root.top, root.right, title.node.bounds.top)
            .takeIf { tree.window.contains(it) && root.contains(it) }
    }

    fun back(page: PageSnapshot): ScreenBounds? {
        val tree = PageTree.read(page) ?: return null
        if (settings(tree) == null) return null
        val root = page.nodes.bounds
        return tree.entries.singleOrNull { e ->
            val b = e.node.bounds
            val parent = e.parents.lastOrNull()
            e.kind == "ImageButton" && e.node.viewId.isNullOrBlank() && e.node.clickable &&
                tree.usable(e) && parent != null && parent.visibleToUser && parent.enabled &&
                parent.bounds.contains(b) && root.contains(b) &&
                b.right <= root.left + (root.right - root.left) / 3 &&
                b.bottom <= root.top + (root.bottom - root.top) / 5
        }?.node?.bounds
    }
}
