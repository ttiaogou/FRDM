package com.freedom.transactions.conversation

import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.AccessibilityClient
import com.freedom.accessibility.api.PageSnapshot
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.GestureApi
import com.freedom.runtime.api.*
import com.freedom.transactions.navigation.Navigation
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.page.*
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** One authorized chat's interception setting; never owns a root lease or a scheduler. */
internal class InterceptionTransaction(
    private val runtime: PublicRuntime,
    private val accessibility: AccessibilityClient,
    private val gestureTool: GestureApi,
    private val parentMatches: (PageSnapshot) -> Boolean
) : RuntimeTransaction {
    override val id = UUID.randomUUID().toString()
    override val needsPageText = true
    private val actionConsumer = TransactionAction(accessibility, gestureTool)
    private val nav = Navigation(accessibility, actionConsumer)
    private val busy = AtomicBoolean()
    private enum class Stage { OPEN, CONTROL, ENABLE, DISMISS, BACK, DONE }
    @Volatile private var stage = Stage.OPEN
    @Volatile private var step = ActionStep()
    private var owner: ChildAuthorization? = null
    private var returned: ChildResult? = null
    private var terminal: ChildResult? = null
    private var returnFailure: ChildResult? = null

    private fun active(auth: ChildAuthorization) =
        !Thread.currentThread().isInterrupted && runtime.isCurrent(auth)

    override fun confirmsScopedPage(page: PageSnapshot): Boolean = when (stage) {
        Stage.OPEN -> parentMatches(page) || step.submitted && InterceptionPage.settings(page) != null
        Stage.CONTROL -> parentMatches(page) || InterceptionPage.settings(page) != null ||
            step.submitted && InterceptionPage.checked(page) != null
        Stage.ENABLE, Stage.DISMISS -> parentMatches(page) || InterceptionPage.checked(page) != null ||
            InterceptionPage.settings(page) != null
        Stage.BACK -> InterceptionPage.settings(page) != null || parentMatches(page)
        Stage.DONE -> parentMatches(page)
    }

    private fun next(value: Stage) {
        actionConsumer.retire(step)
        stage = value
        step = ActionStep()
    }

    private fun pending(reason: String) = ChildResult(ChildResult.Status.UNKNOWN, false, reason)

    /** Preserve the independently settled side; an unchanged source is a no-progress result.
     * The runtime still refuses handoff while the physical channel is occupied. */
    private fun move(auth: ChildAuthorization, locate: (PageSnapshot) -> ScreenBounds?,
                     arrived: (PageSnapshot) -> Boolean): PageSnapshot? {
        val source: (PageSnapshot) -> Boolean = { locate(it) != null && !arrived(it) }
        if (step.submitted) return nav.settledTransition({ active(auth) }, source, arrived)
        val page = nav.readExistingOrFresh({ active(auth) }, accept = source) ?: return null
        val target = locate(page) ?: return null
        if (actionConsumer.tap({ active(auth) }, page, target, step) { p -> if (source(p)) locate(p) else null } ==
            GestureStatus.NOT_DISPATCHED) return null
        return nav.settledTransition({ active(auth) }, source, arrived)
    }

    private fun noProgress(auth: ChildAuthorization, page: PageSnapshot): ChildResult {
        val result = ChildResult(
            if (step.status == GestureStatus.COMPLETED) ChildResult.Status.FAILED else ChildResult.Status.UNKNOWN,
            parentMatches(page), "INTERCEPTION_" + stage.name + "_NO_PROGRESS")
        if (result.returnedToParent || InterceptionPage.back(page) == null) return handBack(auth, page, result)
        // Reuse the already verified settings return route. Preserve the original failure
        // while returning, rather than reopening CONTROL or reporting success.
        returnFailure = result
        next(Stage.BACK)
        return pending("FAILURE_RETURN_PENDING")
    }

    private fun handBack(auth: ChildAuthorization, page: PageSnapshot?,
                         result: ChildResult = returnFailure?.copy(returnedToParent = true)
                             ?: ChildResult(ChildResult.Status.COMPLETED, true, "INTERCEPTION_ON_RETURNED")): ChildResult {
        terminal = result
        if (!runtime.completeChild(auth, page?.version ?: 0L, result)) return pending("HANDOFF_PENDING")
        terminal = null
        actionConsumer.retire(step)
        returned = result
        return result
    }

    /** The existing bounded read/return failed. No new action follows this terminal decision. */
    private fun finishUnavailable(auth: ChildAuthorization, reason: String,
                                  status: ChildResult.Status = ChildResult.Status.UNKNOWN): ChildResult {
        val page = nav.confirmed({ active(auth) }, accept = parentMatches)
        return handBack(auth, page, returnFailure?.copy(returnedToParent = page != null)
            ?: ChildResult(status, page != null, reason))
    }

    private fun resumeHandoff(auth: ChildAuthorization, result: ChildResult): ChildResult {
        val page = if (result.returnedToParent) nav.confirmed({ active(auth) }, accept = parentMatches) else null
        val actual = if (result.returnedToParent && page == null)
            ChildResult(if (result.status == ChildResult.Status.COMPLETED) ChildResult.Status.UNKNOWN else result.status,
                false, result.reason) else result
        return handBack(auth, page, actual)
    }

    /** Worker entry. Only a result accepted by completeChild is a formal handoff. */
    internal fun executeWorker(auth: ChildAuthorization): ChildResult {
        if (auth.owner != id || !busy.compareAndSet(false, true)) return pending("INVOCATION_BUSY")
        try {
            if (owner != null && owner !== auth)
                return ChildResult(ChildResult.Status.CANCELLED, false, "AUTH_CHANGED")
            returned?.let { return it }
            if (!active(auth)) return ChildResult(ChildResult.Status.CANCELLED, false, "AUTH_REVOKED")
            owner = auth
            terminal?.let { return resumeHandoff(auth, it) }
            // Reconcile only an observed original chat or a proven local component.
            // A missing component alone is never a navigation instruction.
            val current = nav.readCurrentOnce { active(auth) }
            if (current != null && stage != Stage.OPEN && stage != Stage.DONE && parentMatches(current) &&
                nav.confirmed({ active(auth) }, current, parentMatches) != null) {
                next(if (stage == Stage.DISMISS || stage == Stage.BACK) Stage.DONE else Stage.OPEN)
            }
            if (current != null && returnFailure == null && stage == Stage.BACK && InterceptionPage.settingsOn(current) == false &&
                nav.confirmed({ active(auth) }, current) { InterceptionPage.settingsOn(it) == false } != null)
                next(Stage.CONTROL)
            repeat(8) {
                when (stage) {
                    Stage.OPEN -> {
                        if (!step.submitted) {
                            val page = nav.readExistingOrFresh({ active(auth) }, accept = parentMatches) ?: return finishUnavailable(auth, "INTERCEPTION_CHAT_UNCONFIRMED")
                            if (InterceptionPage.avatar(page) == null) {
                                val stable = nav.confirmed({ active(auth) }, page, parentMatches) ?: return finishUnavailable(auth, "INTERCEPTION_CHAT_UNCONFIRMED")
                                if (InterceptionPage.avatar(stable) == null)
                                    return handBack(auth, stable, ChildResult(ChildResult.Status.FAILED, true, "INTERCEPTION_ENTRY_UNAVAILABLE"))
                            }
                        }
                        val arrived = move(auth, { p -> if (parentMatches(p)) InterceptionPage.avatar(p) else null },
                            { InterceptionPage.settings(it) != null }) ?: return finishUnavailable(auth, "INTERCEPTION_SETTINGS_UNCONFIRMED")
                        if (InterceptionPage.settings(arrived) == null) return noProgress(auth, arrived)
                        next(Stage.CONTROL)
                    }
                    Stage.CONTROL -> {
                        val page = nav.read({ active(auth) }) { InterceptionPage.settings(it) != null ||
                            (step.submitted && InterceptionPage.checked(it) != null) }
                            ?: return finishUnavailable(auth, "INTERCEPTION_CONTROL_UNCONFIRMED")
                        if (InterceptionPage.settings(page) != null && InterceptionPage.settingsOn(page) == true) next(Stage.BACK)
                        else {
                            val arrived = move(auth, { p ->
                                if (InterceptionPage.settingsOn(p) != true) InterceptionPage.settings(p) else null
                            }, { InterceptionPage.checked(it) != null }) ?: return finishUnavailable(auth, "INTERCEPTION_CONTROL_UNCONFIRMED")
                            if (InterceptionPage.checked(arrived) == null) return noProgress(auth, arrived)
                            next(Stage.ENABLE)
                        }
                    }
                    Stage.ENABLE -> {
                        val page = nav.read({ active(auth) }) { InterceptionPage.checked(it) != null ||
                            InterceptionPage.settings(it) != null } ?: return finishUnavailable(auth, "INTERCEPTION_SWITCH_UNCONFIRMED")
                        if (InterceptionPage.settings(page) != null) {
                            next(Stage.CONTROL)
                            return pending("CONTROL_REOBSERVE")
                        }
                        if (InterceptionPage.checked(page) == true) next(Stage.DISMISS)
                        else {
                            val arrived = move(auth, InterceptionPage::offSwitch, { InterceptionPage.checked(it) == true })
                                ?: return finishUnavailable(auth, "INTERCEPTION_SWITCH_UNCONFIRMED")
                            if (InterceptionPage.checked(arrived) != true) return noProgress(auth, arrived)
                            next(Stage.DISMISS)
                        }
                    }
                    Stage.DISMISS -> {
                        val page = nav.returnToComponent({ active(auth) }, step,
                            { InterceptionPage.checked(it) == true },
                            { InterceptionPage.settings(it) != null || parentMatches(it) }, control = InterceptionPage::dismiss)
                            ?: return finishUnavailable(auth, "INTERCEPTION_DISMISS_UNCONFIRMED")
                        next(when {
                            parentMatches(page) -> Stage.DONE
                            InterceptionPage.settingsOn(page) == false -> Stage.CONTROL
                            else -> Stage.BACK
                        })
                    }
                    Stage.BACK -> {
                        val page = nav.returnToComponent({ active(auth) }, step,
                            { InterceptionPage.settings(it) != null &&
                                (returnFailure != null || InterceptionPage.settingsOn(it) != false) },
                            parentMatches, control = InterceptionPage::back)
                            ?: return finishUnavailable(auth, "INTERCEPTION_RETURN_UNCONFIRMED")
                        next(Stage.DONE)
                        return handBack(auth, page)
                    }
                    Stage.DONE -> {
                        val page = nav.read({ active(auth) }, parentMatches) ?: return finishUnavailable(auth, "INTERCEPTION_RETURN_UNCONFIRMED")
                        return handBack(auth, page)
                    }
                }
            }
            return pending("INTERCEPTION_PROGRESS")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return ChildResult(ChildResult.Status.CANCELLED, false, "INTERRUPTED")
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
