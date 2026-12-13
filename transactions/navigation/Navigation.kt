package com.freedom.transactions.navigation

import com.freedom.accessibility.api.*
import com.freedom.gesture.api.GestureStatus
import com.freedom.runtime.api.*
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import kotlin.random.Random

/** Detached current-page tree, never a live platform node. */
internal const val MOMO = "com.immomo.momo"

internal fun ReadRejection.isLocalTreeLimitation() = when (this) {
    ReadRejection.BUDGET_EXCEEDED, ReadRejection.BUDGET_NODES,
    ReadRejection.BUDGET_DEPTH, ReadRejection.BUDGET_FIELD,
    ReadRejection.BUDGET_TIME, ReadRejection.NODE_UNAVAILABLE,
    ReadRejection.NOT_TARGET -> true
    else -> false
}

internal fun ScreenBounds.valid() = left < right && top < bottom

internal fun ScreenBounds.contains(other: ScreenBounds) =
    valid() &&
        other.valid() &&
        left <= other.left &&
        top <= other.top &&
        right >= other.right &&
        bottom >= other.bottom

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
    val visible by lazy { entries.filter { it.node.visibleToUser && it.node.bounds.valid() } }

    fun usable(e: Entry) =
        e.node.visibleToUser &&
            e.node.enabled &&
            window.contains(e.node.bounds) &&
            e.parents.none { it.password || it.editable } &&
            !e.node.password &&
            !e.node.editable

    companion object {
        // Geometry-only callers already confirm their source/identity separately.
        // Other consumers retain the full text evidence used by their parsers.
        fun read(page: PageSnapshot, requireText: Boolean = true): PageTree? {
            if (page.window.packageName != MOMO ||
                !page.window.isActive ||
                !page.window.bounds.valid()
            ) return null
            val partial = page.partialReason != null
            if (partial && (page.sampledRevisionsUnchanged != true ||
                    page.partialReason?.isLocalTreeLimitation() != true)
            ) return null
            val entries = ArrayList<Entry>()
            var localOmission = false

            fun visit(n: NodeSnapshot, parents: List<NodeSnapshot>): Boolean {
                if (!partial && n.truncated) return false
                if (partial) {
                    // Profile identity also inspects raw siblings. The excluded
                    // root's class and ID must therefore still be known.
                    if (n.classNameRead != NodeSnapshot.FieldRead.COMPLETE ||
                        n.viewIdRead != NodeSnapshot.FieldRead.COMPLETE
                    ) return false
                    if (n.password || n.editable) {
                        // Only the descendants already excluded by this parser
                        // may be missing. Do not infer exclusion for an unknown slot.
                        if (n.text != null || n.contentDescription != null ||
                            n.textRead !in setOf(NodeSnapshot.FieldRead.COMPLETE, NodeSnapshot.FieldRead.SUPPRESSED) ||
                            n.contentDescriptionRead !in setOf(NodeSnapshot.FieldRead.COMPLETE, NodeSnapshot.FieldRead.SUPPRESSED)
                        ) return false
                        if (n.truncated) {
                            if (n.directChildrenComplete != false || n.childGaps.isEmpty() ||
                                n.childGaps.any { !it.reason.isLocalTreeLimitation() }
                            ) return false
                            localOmission = true
                        } else if (n.directChildrenComplete != true || n.childGaps.isNotEmpty()) return false
                        if (!n.password) entries += Entry(n, parents)
                        return true
                    }
                    if (n.directChildrenComplete != true || n.childGaps.isNotEmpty()) return false
                    if (n.textRead != NodeSnapshot.FieldRead.COMPLETE ||
                        n.contentDescriptionRead != NodeSnapshot.FieldRead.COMPLETE
                    ) {
                        if (requireText || n.textRead !in setOf(NodeSnapshot.FieldRead.COMPLETE, NodeSnapshot.FieldRead.TRUNCATED) ||
                            n.contentDescriptionRead !in setOf(NodeSnapshot.FieldRead.COMPLETE, NodeSnapshot.FieldRead.TRUNCATED)
                        ) return false
                        localOmission = true
                    }
                }
                if (n.password || parents.any { it.password || it.editable }) return true
                entries += Entry(n, parents)
                return n.children.all { visit(it, parents + n) }
            }
            if (!visit(page.nodes, emptyList()) || partial && !localOmission) return null
            // A detached structural proof is not a current page or write grant.
            return PageTree(page, entries)
        }
    }
}

internal enum class ReturnSource { CHAT, PROFILE }

internal fun backControl(
    tree: PageTree,
    source: ReturnSource
): ScreenBounds? {
    val w = tree.window
    val visible = tree.visible
    val profileHeader = visible.any { it.id == "appbar_layout" || it.id == "personal_root_image" }
    return visible.singleOrNull { e ->
        if (!tree.usable(e) || !e.node.clickable) return@singleOrNull false
        when (source) {
            ReturnSource.CHAT ->
                e.kind == "ImageButton" &&
                    (e.ancestor("toolbar_id") || e.ancestor("appbar_id")) &&
                    e.node.bounds.right <= w.left + (w.right - w.left) / 3 &&
                    e.node.bounds.bottom <= w.top + (w.bottom - w.top) / 5
            ReturnSource.PROFILE ->
                e.kind == "ImageView" && e.id == "iv_back" &&
                    (profileHeader || e.ancestor("rl_toolbar"))
        }
    }?.node?.bounds
}

/** Navigation owns page transition evidence and verified return decisions.
 * The caller's action consumer owns local receipt association; no independent authorization. */
internal class Navigation(
    private val runtime: PublicRuntime,
    private val actionConsumer: TransactionAction
) {
    fun active(auth: OperationAuthorization) = !Thread.currentThread().isInterrupted && runtime.isCurrent(auth)

    /** Preparation can consume existing current evidence. Result confirmation still
     * calls read/confirmed for an independent sample, never a reused observation. */
    fun readExistingOrFresh(
        auth: OperationAuthorization,
        accept: (PageSnapshot) -> Boolean
    ): PageSnapshot? {
        if (!active(auth)) return null
        val existing = runtime.currentPage(auth)
        if (existing != null && accept(existing) && runtime.isPageCurrent(auth, existing)) return existing
        return read(auth, accept)
    }

    fun read(
        auth: OperationAuthorization,
        accept: (PageSnapshot) -> Boolean
    ): PageSnapshot? = readObservation(auth, false) { it.takeIf(accept) }

    /** Consume a detached fact, not an arrival confirmation or a write capability.
     * The caller proves the required local scope using its existing parser. */
    fun <T : Any> readFact(
        auth: OperationAuthorization,
        consume: (PageSnapshot) -> T?
    ): T? = readObservation(auth, true, consume)

    private fun <T : Any> readObservation(
        auth: OperationAuthorization,
        allowDetachedFact: Boolean,
        consume: (PageSnapshot) -> T?
    ): T? {
        var lastReason = "PAGE_MATCH_UNCONFIRMED"
        fun readFailure(kind: String, reason: ReadRejection, stage: String?): String {
            val code = "PAGE_READ_${kind}_${reason.name}"
            return stage?.takeIf { it.matches(Regex("[A-Z][A-Z0-9_]{0,47}")) }
                ?.let { "${code}_$it" } ?: code
        }
        repeat(5) { index ->
            if (!active(auth)) return null
            lastReason = when (val result = runtime.refreshPage()) {
                is AccessibilityReadResult.Success -> {
                    val fact = consume(result.value)
                    if (fact == null) "PAGE_MATCH_UNCONFIRMED"
                    else if (!runtime.isPageCurrent(auth, result.value)) "PAGE_CURRENT_UNCONFIRMED"
                    else return fact
                }
                is AccessibilityReadResult.Partial -> {
                    if (runtime.isPageCurrent(auth, result.value)) {
                        val fact = consume(result.value)
                        if (fact != null && runtime.isPageCurrent(auth, result.value)) return fact
                    } else if (allowDetachedFact &&
                        result.value.partialReason == result.reason &&
                        result.reason.isLocalTreeLimitation() &&
                        result.value.sampledRevisionsUnchanged == true &&
                        active(auth)
                    ) {
                        val fact = consume(result.value)
                        if (fact != null && active(auth)) return fact
                    }
                    readFailure("PARTIAL", result.reason, result.queryStage)
                }
                is AccessibilityReadResult.Rejected ->
                    readFailure("REJECTED", result.reason, result.queryStage)
            }
            if (index < 4) Thread.sleep(Random.nextLong(500, 701))
        }
        if (active(auth)) runtime.reportPageFact(auth, lastReason, RuntimeFactNature.ANOMALY)
        return null
    }

    fun confirmed(
        auth: OperationAuthorization,
        first: PageSnapshot? = null,
        accept: (PageSnapshot) -> Boolean
    ): PageSnapshot? {
        val observed = first ?: read(auth, accept) ?: return null
        Thread.sleep(Random.nextLong(500, 701))
        return read(auth) { it.version > observed.version && it.window == observed.window && accept(it) }
    }

    /** An unchanged source and an arrived destination must each have two matching samples.
     * A source sample followed by a destination sample is not stable arrival. */
    fun settledTransition(
        auth: OperationAuthorization,
        source: (PageSnapshot) -> Boolean,
        destination: (PageSnapshot) -> Boolean
    ): PageSnapshot? {
        fun side(page: PageSnapshot): Boolean? {
            val from = source(page)
            val to = destination(page)
            return if (from == to) null else to
        }
        val first = read(auth) { side(it) != null } ?: return null
        val arrived = side(first) ?: return null
        return confirmed(auth, first) { side(it) == arrived }
    }

    fun returnTo(
        auth: OperationAuthorization,
        source: ReturnSource,
        step: ActionStep,
        sourceMatches: (PageSnapshot) -> Boolean,
        destination: (PageSnapshot) -> Boolean
    ): PageSnapshot? = returnWithControl(
        auth, step, sourceMatches, destination,
        { _, tree -> backControl(tree, source) },
        { fresh -> PageTree.read(fresh, requireText = false)?.let { backControl(it, source) } }
    )

    fun returnToComponent(
        auth: OperationAuthorization,
        step: ActionStep,
        sourceMatches: (PageSnapshot) -> Boolean,
        destination: (PageSnapshot) -> Boolean,
        control: (PageSnapshot) -> ScreenBounds?
    ): PageSnapshot? = returnWithControl(auth, step, sourceMatches, destination,
        { page, _ -> control(page) }, control)

    private fun returnWithControl(
        auth: OperationAuthorization,
        step: ActionStep,
        sourceMatches: (PageSnapshot) -> Boolean,
        destination: (PageSnapshot) -> Boolean,
        preparedControl: (PageSnapshot, PageTree) -> ScreenBounds?,
        freshControl: (PageSnapshot) -> ScreenBounds?
    ): PageSnapshot? {
        val destinationOnly: (PageSnapshot) -> Boolean = { destination(it) && !sourceMatches(it) }
        val sourceOnly: (PageSnapshot) -> Boolean = { sourceMatches(it) && !destination(it) }
        // Initial source preparation can reuse current evidence; arrival and
        // reserved-action recovery still require independent observations.
        val existing = if (!step.submitted && active(auth)) runtime.currentPage(auth)
            ?.takeIf { sourceOnly(it) && runtime.isPageCurrent(auth, it) } else null
        var page = existing ?: read(auth) { destinationOnly(it) || sourceOnly(it) } ?: return null
        if (destinationOnly(page)) return confirmed(auth, page, destinationOnly)?.also {
            actionConsumer.clearReturnCheckpoint(step)
        }
        if (step.submitted) {
            // Independent source/control evidence permits a new local checkpoint.
            // Runtime alone decides whether the actual channel is free.
            page = confirmed(auth, page, sourceOnly) ?: return null
            val completedWithoutReturn = actionConsumer.clearReturnCheckpoint(step) == GestureStatus.COMPLETED
            if (completedWithoutReturn)
                runtime.reportPageFact(auth, "RETURN_NO_PROGRESS", RuntimeFactNature.FAULT)
        }
        // The structure gate and the built-in return locator consume this same sample.
        val tree = PageTree.read(page, requireText = false) ?: run {
            runtime.reportPageFact(auth, "RETURN_TREE_UNAVAILABLE", RuntimeFactNature.ANOMALY)
            return null
        }
        val target = preparedControl(page, tree) ?: run {
            runtime.reportPageFact(auth, "RETURN_CONTROL_UNAVAILABLE", RuntimeFactNature.ANOMALY)
            return null
        }
        val status = actionConsumer.tap(auth, page, target, step) { fresh ->
            // The runtime's final target proof uses its own fresh sample, never this tree.
            if (sourceOnly(fresh)) freshControl(fresh) else null
        }
        if (status == GestureStatus.NOT_DISPATCHED) return null
        // Even completed physical gestures are not a return receipt.
        return confirmed(auth, accept = destinationOnly)?.also {
            actionConsumer.clearReturnCheckpoint(step)
        }
    }
}

/** Public component-based return only. The authorized child declares source, control and
 * destination; Navigation owns stable return evidence and uses the caller's action consumer. */
interface ComponentReturn {
    fun onActionResult(receipt: RuntimeActionReceipt)
    fun returnTo(
        auth: OperationAuthorization,
        sourceMatches: (PageSnapshot) -> Boolean,
        destination: (PageSnapshot) -> Boolean,
        control: (PageSnapshot) -> ScreenBounds?
    ): PageSnapshot?
}

fun createComponentReturn(runtime: PublicRuntime): ComponentReturn = ComponentReturnImpl(runtime)

internal class ComponentReturnImpl(runtime: PublicRuntime) : ComponentReturn {
    private val actionConsumer = TransactionAction(runtime)
    private val navigation = Navigation(runtime, actionConsumer)
    private val step = ActionStep()

    override fun onActionResult(receipt: RuntimeActionReceipt) = actionConsumer.receipt(receipt)

    override fun returnTo(
        auth: OperationAuthorization,
        sourceMatches: (PageSnapshot) -> Boolean,
        destination: (PageSnapshot) -> Boolean,
        control: (PageSnapshot) -> ScreenBounds?
    ): PageSnapshot? = navigation.returnToComponent(auth, step, sourceMatches, destination, control)
}
