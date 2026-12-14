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
    private val actionConsumer: TransactionAction,
    private val pause: (Long) -> Unit = { Thread.sleep(it) }
) {
    fun active(auth: OperationAuthorization) = !Thread.currentThread().isInterrupted && runtime.isCurrent(auth)

    /** Preparation can consume existing current evidence. Result confirmation still
     * calls read/confirmed for an independent sample, never a reused observation. */
    fun readExistingOrFresh(
        auth: OperationAuthorization,
        accept: (PageSnapshot) -> Boolean
    ): PageSnapshot? {
        if (!active(auth)) return null
        val existing = pageOrNull(runtime.requestPage(auth, PageDemand.Existing))
        if (existing != null && accept(existing) && runtime.isPageCurrent(auth, existing)) return existing
        return readObservation(auth, false, existing?.version) { it.takeIf(accept) }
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
    ): T? = readObservation(auth, true, consume = consume)

    private fun <T : Any> readObservation(
        auth: OperationAuthorization,
        allowDetachedFact: Boolean,
        afterVersion: Long? = null,
        consume: (PageSnapshot) -> T?
    ): T? {
        var lastReason = "PAGE_MATCH_UNCONFIRMED"
        var lastSampleVersion = afterVersion
        fun readFailure(kind: String, reason: ReadRejection, stage: String?): String {
            val code = "PAGE_READ_${kind}_${reason.name}"
            return stage?.takeIf { it.matches(Regex("[A-Z][A-Z0-9_]{0,47}")) }
                ?.let { "${code}_$it" } ?: code
        }
        repeat(5) { index ->
            if (!active(auth)) return null
            lastReason = when (val result = runtime.requestPage(auth, PageDemand.Independent(lastSampleVersion))) {
                is AccessibilityReadResult.Success -> {
                    lastSampleVersion = result.value.version
                    val fact = consume(result.value)
                    if (fact == null) "PAGE_MATCH_UNCONFIRMED"
                    else if (!runtime.isPageCurrent(auth, result.value)) "PAGE_CURRENT_UNCONFIRMED"
                    else return fact
                }
                is AccessibilityReadResult.Partial -> {
                    lastSampleVersion = result.value.version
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
            if (index < 4) pause(Random.nextLong(500, 701))
        }
        if (active(auth)) runtime.reportPageFact(auth, lastReason, RuntimeFactNature.ANOMALY)
        return null
    }

    fun confirmed(
        auth: OperationAuthorization,
        first: PageSnapshot? = null,
        accept: (PageSnapshot) -> Boolean
    ): PageSnapshot? = confirmSide(auth, first) { if (accept(it)) true else null }

    private fun transitionSide(
        page: PageSnapshot,
        source: (PageSnapshot) -> Boolean,
        destination: (PageSnapshot) -> Boolean
    ): Boolean? {
        val from = source(page)
        val to = destination(page)
        return if (from == to) null else to
    }

    /** Keep one candidate within the existing confirmation read budget.
     * A different observed side starts a new pair, not another read budget. */
    private fun confirmSide(
        auth: OperationAuthorization,
        first: PageSnapshot?,
        side: (PageSnapshot) -> Boolean?
    ): PageSnapshot? {
        val observed = first ?: read(auth) { side(it) != null } ?: return null
        if (!active(auth) || !runtime.isPageCurrent(auth, observed)) return null
        var candidateSide = side(observed) ?: return null
        var candidate: PageSnapshot? = observed
        var lastVersion = observed.version
        pause(Random.nextLong(500, 701))
        return readObservation(auth, false, lastVersion) { page ->
            // A shared result or older version cannot become a second observation.
            if (!runtime.isPageCurrent(auth, page) || page.version <= lastVersion) return@readObservation null
            lastVersion = page.version
            val currentSide = if (page.generation == observed.generation &&
                page.connectionGeneration == observed.connectionGeneration &&
                page.configurationGeneration == observed.configurationGeneration &&
                page.window == observed.window
            ) side(page) else null
            if (currentSide == null) {
                candidate = null
                return@readObservation null
            }
            val previous = candidate
            if (previous == null || currentSide != candidateSide) {
                candidate = page
                candidateSide = currentSide
                return@readObservation null
            }
            page.takeIf { it.capturedAtMillis - previous.capturedAtMillis >= 500L }
        }
    }

    /** An unchanged source and an arrived destination each require two independent
     * matching observations. A changed side does not consume a new retry budget. */
    fun settledTransition(
        auth: OperationAuthorization,
        source: (PageSnapshot) -> Boolean,
        destination: (PageSnapshot) -> Boolean
    ): PageSnapshot? = confirmSide(auth, null) { transitionSide(it, source, destination) }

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
    ): PageSnapshot? = returnToComponent(auth, step,
        { transitionSide(it, sourceMatches, destination) }, preparedControl, freshControl)

    /** Consume one caller-owned side projection per sample. The original
     * confirmation budget, currentness, tree gate and physical guard remain here. */
    internal fun returnToComponent(
        auth: OperationAuthorization,
        step: ActionStep,
        side: (PageSnapshot) -> Boolean?,
        preparedControl: (PageSnapshot, PageTree) -> ScreenBounds?,
        freshControl: (PageSnapshot) -> ScreenBounds?
    ): PageSnapshot? {
        val destinationOnly: (PageSnapshot) -> Boolean = { side(it) == true }
        val sourceOnly: (PageSnapshot) -> Boolean = { side(it) == false }
        // Unsubmitted returns can reuse either current side as the first sample.
        // Arrival still needs independent confirmation; reserved recovery reads afresh.
        val existing = if (!step.submitted && active(auth)) pageOrNull(runtime.requestPage(auth, PageDemand.Existing))
            ?.takeIf { side(it) != null && runtime.isPageCurrent(auth, it) } else null
        var page = existing ?: read(auth) { side(it) != null } ?: return null
        if (step.submitted) {
            // The reserved return may arrive while the source is being rechecked.
            // Only a confirmed source can reopen the local checkpoint for another action.
            page = confirmSide(auth, page, side) ?: return null
            if (destinationOnly(page)) {
                actionConsumer.clearReturnCheckpoint(step)
                return page
            }
            val completedWithoutReturn = actionConsumer.clearReturnCheckpoint(step) == GestureStatus.COMPLETED
            if (completedWithoutReturn)
                runtime.reportPageFact(auth, "RETURN_NO_PROGRESS", RuntimeFactNature.FAULT)
        } else if (destinationOnly(page)) {
            return confirmed(auth, page, destinationOnly)?.also {
                actionConsumer.clearReturnCheckpoint(step)
            }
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
