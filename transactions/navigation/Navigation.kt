package com.freedom.transactions.navigation

import com.freedom.accessibility.api.*
import com.freedom.gesture.api.GestureStatus
import com.freedom.runtime.api.*
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.page.PageTree
import com.freedom.transactions.page.isLocalTreeLimitation
import kotlin.random.Random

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

    fun returnToComponent(
        auth: OperationAuthorization,
        step: ActionStep,
        sourceMatches: (PageSnapshot) -> Boolean,
        destination: (PageSnapshot) -> Boolean,
        control: (PageSnapshot) -> ScreenBounds?
    ): PageSnapshot? = returnToComponent(auth, step, sourceMatches, destination,
        { page, _ -> control(page) }, control)

    internal fun returnToComponent(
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
        // The structure gate and the caller's tree-based return locator consume this same sample.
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
