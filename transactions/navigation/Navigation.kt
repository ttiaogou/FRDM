package com.freedom.transactions.navigation

import com.freedom.accessibility.api.*
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.*
import com.freedom.gesture.api.GestureStatus
import com.freedom.runtime.api.*
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.random.Random

/** Detached current-page tree, never a live platform node. */
internal const val MOMO = "com.immomo.momo"

internal fun ScreenBounds.valid() = left < right && top < bottom

internal fun ScreenBounds.contains(other: ScreenBounds) =
    valid() &&
        other.valid() &&
        left <= other.left &&
        top <= other.top &&
        right >= other.right &&
        bottom >= other.bottom

internal fun ScreenBounds.rect() = ScreenRect(left, top, right, bottom)

internal class Entry(
    val node: NodeSnapshot,
    val parents: List<NodeSnapshot>
) {
    val id get() = node.viewId
        ?.takeIf { it.startsWith("$MOMO:id/") }
        ?.substringAfterLast('/')
        .orEmpty()
    val kind get() = node.className?.substringAfterLast('.').orEmpty()

    fun below(other: Entry) = other.node in parents

    fun childOf(other: Entry) = parents.lastOrNull() === other.node

    fun ancestor(id: String) = parents.any { it.viewId == "$MOMO:id/$id" }

    fun label() = node.text?.trim()?.takeIf { it.isNotBlank() } ?: node.contentDescription?.trim().orEmpty()
}

internal class PageTree private constructor(
    val page: PageSnapshot,
    val entries: List<Entry>
) {
    val window get() = page.window.bounds
    val visible get() = entries.filter { it.node.visibleToUser && it.node.bounds.valid() }

    fun usable(e: Entry) =
        e.node.visibleToUser &&
            e.node.enabled &&
            window.contains(e.node.bounds) &&
            e.parents.none { it.password || it.editable } &&
            !e.node.password &&
            !e.node.editable

    companion object {
        fun read(page: PageSnapshot): PageTree? {
            if (page.window.packageName != MOMO ||
                !page.window.isActive ||
                page.partialReason != null ||
                !page.window.bounds.valid()
            ) return null
            val entries = ArrayList<Entry>()
            var complete = true

            fun visit(
                n: NodeSnapshot,
                parents: List<NodeSnapshot>
            ) {
                if (n.truncated || entries.size >= 1000 || parents.size >= 32) {
                    complete = false;
                    return
                }
                if (n.password || parents.any { it.password || it.editable }) return
                entries += Entry(n, parents)
                n.children.forEach { visit(it, parents + n) }
            }
            visit(page.nodes, emptyList())
            return if (complete) PageTree(page, entries) else null
        }
    }
}

enum class ReturnSource { CHAT, PROFILE }

internal fun backControl(
    tree: PageTree,
    source: ReturnSource
): ScreenBounds? {
    val w = tree.window
    return tree.visible
        .singleOrNull { e ->
            val p = e.parents.lastOrNull() ?: return@singleOrNull false
            if (!tree.usable(e) ||
                !e.node.clickable ||
                !p.visibleToUser ||
                !p.enabled ||
                !p.bounds.contains(e.node.bounds)
            ) return@singleOrNull false
            when (source) {
                ReturnSource.CHAT ->
                    e.kind == "ImageButton" &&
                        p.viewId == "$MOMO:id/toolbar_id" &&
                        e.ancestor("appbar_id") &&
                        e.node.bounds.right <= w.left + (w.right - w.left) / 3 &&
                        e.node.bounds.bottom <= w.top + (w.bottom - w.top) / 5
                ReturnSource.PROFILE ->
                    e.kind == "ImageView" &&
                        e.id == "iv_back" &&
                        p.viewId == "$MOMO:id/rl_toolbar" &&
                        e.parents.getOrNull(e.parents.size - 2)?.viewId == "$MOMO:id/toolbar_id" &&
                        e.parents.getOrNull(e.parents.size - 3)?.viewId == "$MOMO:id/collapsingToolbarLayout"
            }
        }?.node
        ?.bounds
}

/** One action checkpoint per actual transition. Only an explicit not-dispatched fact permits
 * another attempt. A missing receipt is not proof of non-execution. */
internal class ActionStep {
    @Volatile var submitted = false
        private set

    @Volatile var status: GestureStatus? = null
        private set

    fun reserve() {
        submitted = true;
        status = null
    }

    fun settle(value: GestureStatus) {
        status = value
        if (value == GestureStatus.NOT_DISPATCHED) submitted = false
    }
}

/** Reuses the caller's leaf capability, runtime receipts and existing physical gesture host.
 * No scheduler, no independent authorization, no system-level navigation fallback. */
internal class Navigation(
    private val runtime: PublicRuntime
) {
    private class Pending(
        val auth: ChildAuthorization,
        val pageVersion: Long,
        val id: String,
        val step: ActionStep
    ) {
        val result = CompletableFuture<GestureStatus>()
    }

    @Volatile private var pending: Pending? = null

    fun receipt(receipt: RuntimeActionReceipt) {
        val p = pending ?: return
        if (receipt.authorization === p.auth &&
            receipt.pageVersion == p.pageVersion &&
            receipt.result.id == p.id
        ) {
            p.step.settle(receipt.result.status)
            p.result.complete(receipt.result.status)
        }
    }

    fun active(auth: ChildAuthorization) = !Thread.currentThread().isInterrupted && runtime.isCurrent(auth)

    fun read(
        auth: ChildAuthorization,
        accept: (PageSnapshot) -> Boolean
    ): PageSnapshot? {
        repeat(5) { index ->
            if (!active(auth)) return null
            val page = (runtime.refreshPage() as? AccessibilityReadResult.Success)?.value
            if (page != null && accept(page) && runtime.isPageCurrent(auth, page)) return page
            if (index < 4) Thread.sleep(Random.nextLong(500, 701))
        }
        if (active(auth)) runtime.reportPageFault(auth, "PAGE_MATCH_UNCONFIRMED")
        return null
    }

    fun confirmed(
        auth: ChildAuthorization,
        accept: (PageSnapshot) -> Boolean
    ): PageSnapshot? {
        val first = read(auth, accept) ?: return null
        Thread.sleep(Random.nextLong(500, 701))
        return read(auth) { it.version > first.version && it.window == first.window && accept(it) }
    }

    fun tap(
        auth: ChildAuthorization,
        page: PageSnapshot,
        target: ScreenBounds,
        step: ActionStep
    ): GestureStatus {
        if (!page.window.bounds.contains(target)) return GestureStatus.NOT_DISPATCHED
        return perform(auth, page, GestureIntent.Tap(target.rect(), target.rect(), 90L), step, "transaction-tap")
    }

    fun swipeUp(
        auth: ChildAuthorization,
        page: PageSnapshot,
        viewport: ScreenBounds,
        step: ActionStep
    ): GestureStatus {
        if (!page.window.bounds.contains(viewport)) return GestureStatus.NOT_DISPATCHED
        return perform(
            auth, page, GestureIntent.VerticalSwipe(viewport.rect(), VerticalSwipeDirection.UP, 520L),
            step, "profile-id-scroll"
        )
    }

    private fun perform(
        auth: ChildAuthorization,
        page: PageSnapshot,
        intent: GestureIntent,
        step: ActionStep,
        description: String
    ): GestureStatus {
        if (step.submitted) return step.status ?: GestureStatus.UNKNOWN
        if (!active(auth) || !runtime.isPageCurrent(auth, page)) return GestureStatus.NOT_DISPATCHED
        val coordinate = runtime.gestureCoordinates(auth, page) ?: return GestureStatus.NOT_DISPATCHED
        val action = UUID.randomUUID().toString()
        val p = Pending(auth, page.version, action, step)
        pending = p
        step.reserve()
        try {
            when (
                runtime.submitAction(
                    auth, page.version,
                    GestureIntentRequest(action, intent, GestureExecutionContext(coordinate), description)
                )
            ) {
                is ActionResult.Rejected -> {
                    step.settle(GestureStatus.NOT_DISPATCHED)
                    return GestureStatus.NOT_DISPATCHED
                }
                is ActionResult.Submitted -> Unit
            }
            return try {
                p.result.get(8, TimeUnit.SECONDS)
            } catch (_: TimeoutException) {
                if (active(auth)) runtime.reportPageFault(auth, "ACTION_RECEIPT_TIMEOUT")
                GestureStatus.UNKNOWN
            }
        } finally {
            // Keep a late receipt available until this exact action is replaced. A timed-out
            // action stays reserved; subsequent execution can read but never blindly replay.
            if (p.result.isDone || !step.submitted) pending = null
        }
    }

    fun returnTo(
        auth: ChildAuthorization,
        source: ReturnSource,
        step: ActionStep,
        sourceMatches: (PageSnapshot) -> Boolean,
        destination: (PageSnapshot) -> Boolean
    ): PageSnapshot? {
        val destinationOnly: (PageSnapshot) -> Boolean = { destination(it) && !sourceMatches(it) }
        val page = read(auth) { destinationOnly(it) || sourceMatches(it) && !destination(it) } ?: return null
        if (destinationOnly(page)) return confirmed(auth, destinationOnly)
        if (!step.submitted) {
            val tree = PageTree.read(page) ?: run {
                runtime.reportPageFault(auth, "RETURN_TREE_UNAVAILABLE");
                return null
            }
            val target = backControl(tree, source) ?: run {
                runtime.reportPageFault(auth, "RETURN_CONTROL_UNAVAILABLE");
                return null
            }
            if (tap(auth, page, target, step) == GestureStatus.NOT_DISPATCHED) return null
        }
        // Even completed physical gestures are not a return receipt.
        return confirmed(auth, destinationOnly)
    }
}
