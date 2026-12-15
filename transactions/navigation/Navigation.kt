package com.freedom.transactions.navigation

import com.freedom.accessibility.api.*
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.GestureApi
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.page.PageTree
import kotlin.random.Random

/** Navigation owns page transition evidence and verified return decisions.
 * The caller's action consumer owns local receipt association; no independent authorization. */
internal class Navigation(
    private val accessibility: AccessibilityClient,
    private val actionConsumer: TransactionAction,
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
    private val observePage: ((String, Boolean) -> Unit)? = null
) {
    private fun active(current: () -> Boolean) = !Thread.currentThread().isInterrupted && current()

    private fun isCurrent(page: PageSnapshot) = page.isCurrent(accessibility.status())

    private fun sameConnection(page: PageSnapshot): Boolean {
        val now = accessibility.status()
        return page.finishedStatus.copy(windowRevision = now.windowRevision,
            windowTopologyRevision = now.windowTopologyRevision) == now &&
            now.authorization == AccessibilityAuthorization.GRANTED && now.bound && now.initialized &&
            now.configurationApplied && now.target?.packageName == page.window.packageName
    }

    private fun report(reason: String, faultConfirmed: Boolean = false) {
        observePage?.let { sink -> runCatching { sink(reason, faultConfirmed) } }
    }

    /** Preparation can consume existing current evidence. Result confirmation still
     * calls read/confirmed for an independent sample, never a reused observation. */
    fun readExistingOrFresh(
        current: () -> Boolean,
        existing: PageSnapshot? = null,
        accept: (PageSnapshot) -> Boolean
    ): PageSnapshot? {
        if (!active(current)) return null
        if (existing != null && isCurrent(existing) && accept(existing) && active(current) && isCurrent(existing))
            return existing
        return readObservation(current, false, existing?.version) { it.takeIf(accept) }
    }

    /** One actual observation for existing local recovery probes, without a new retry budget. */
    internal fun readCurrentOnce(afterVersion: Long = -1L, current: () -> Boolean): PageSnapshot? {
        if (!active(current)) return null
        val page = when (val result = accessibility.receivePageFact(afterVersion, independent = afterVersion >= 0L)) {
            is AccessibilityReadResult.Success -> result.value
            is AccessibilityReadResult.Partial -> result.value.takeIf {
                it.partialReason == result.reason && result.reason.isLocalTreeLimitation() && it.sampledRevisionsUnchanged
            }
            is AccessibilityReadResult.Rejected -> null
        } ?: return null
        return page.takeIf { it.version > afterVersion && active(current) && isCurrent(it) }
    }

    fun read(
        current: () -> Boolean,
        accept: (PageSnapshot) -> Boolean
    ): PageSnapshot? = readObservation(current, false) { it.takeIf(accept) }

    /** Consume a detached fact, not an arrival confirmation or a write capability.
     * The caller proves the required local scope using its existing parser. */
    fun <T : Any> readFact(
        current: () -> Boolean,
        consume: (PageSnapshot) -> T?
    ): T? = readObservation(current, true, consume = consume)

    private fun <T : Any> readObservation(
        current: () -> Boolean,
        allowDetachedFact: Boolean,
        afterVersion: Long? = null,
        independent: Boolean = false,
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
            if (!active(current)) return null
            lastReason = when (val result = accessibility.receivePageFact(lastSampleVersion ?: -1L, independent)) {
                is AccessibilityReadResult.Success -> {
                    val page = result.value
                    val independent = lastSampleVersion?.let { page.version > it } ?: true
                    if (independent) lastSampleVersion = page.version
                    if (!active(current)) return null
                    if (!independent || !isCurrent(page)) "PAGE_CURRENT_UNCONFIRMED"
                    else {
                        val fact = consume(page)
                        if (fact == null) "PAGE_MATCH_UNCONFIRMED"
                        else if (!active(current) || !isCurrent(page)) "PAGE_CURRENT_UNCONFIRMED"
                        else return fact
                    }
                }
                is AccessibilityReadResult.Partial -> {
                    val page = result.value
                    val independent = lastSampleVersion?.let { page.version > it } ?: true
                    if (independent) lastSampleVersion = page.version
                    if (!active(current)) return null
                    if (independent && page.partialReason == result.reason && result.reason.isLocalTreeLimitation() &&
                        page.sampledRevisionsUnchanged) {
                        if (isCurrent(page)) {
                            val fact = consume(page)
                            if (fact != null && active(current) && isCurrent(page)) return fact
                        } else if (allowDetachedFact && sameConnection(page)) {
                            val fact = consume(page)
                            if (fact != null && active(current) && sameConnection(page)) return fact
                        }
                    }
                    readFailure("PARTIAL", result.reason, result.queryStage)
                }
                is AccessibilityReadResult.Rejected ->
                    readFailure("REJECTED", result.reason, result.queryStage)
            }
            if (index < 4) pause(Random.nextLong(500, 701))
        }
        if (active(current)) report(lastReason)
        return null
    }

    fun confirmed(
        current: () -> Boolean,
        first: PageSnapshot? = null,
        accept: (PageSnapshot) -> Boolean
    ): PageSnapshot? = confirmSide(current, first) { if (accept(it)) true else null }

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
        current: () -> Boolean,
        first: PageSnapshot?,
        side: (PageSnapshot) -> Boolean?
    ): PageSnapshot? {
        val observed = first ?: readObservation(current, false, independent = true) {
            it.takeIf { page -> side(page) != null }
        } ?: return null
        if (!active(current) || !isCurrent(observed)) return null
        var candidateSide = side(observed) ?: return null
        var candidate: PageSnapshot? = observed
        var lastVersion = observed.version
        pause(Random.nextLong(500, 701))
        return readObservation(current, false, lastVersion) { page ->
            // A shared result or older version cannot become a second observation.
            if (!isCurrent(page) || page.version <= lastVersion) return@readObservation null
            lastVersion = page.version
            val currentSide = if (page.sampledStatus.connectionGeneration == observed.sampledStatus.connectionGeneration &&
                page.sampledStatus.configurationGeneration == observed.sampledStatus.configurationGeneration &&
                page.sampledStatus.interruptCount == observed.sampledStatus.interruptCount &&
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
        current: () -> Boolean,
        source: (PageSnapshot) -> Boolean,
        destination: (PageSnapshot) -> Boolean
    ): PageSnapshot? = confirmSide(current, null) { transitionSide(it, source, destination) }

    fun returnToComponent(
        current: () -> Boolean,
        step: ActionStep,
        sourceMatches: (PageSnapshot) -> Boolean,
        destination: (PageSnapshot) -> Boolean,
        existing: PageSnapshot? = null,
        control: (PageSnapshot) -> ScreenBounds?
    ): PageSnapshot? = returnToComponent(current, step, sourceMatches, destination,
        { page, _ -> control(page) }, control, existing)

    internal fun returnToComponent(
        current: () -> Boolean,
        step: ActionStep,
        sourceMatches: (PageSnapshot) -> Boolean,
        destination: (PageSnapshot) -> Boolean,
        preparedControl: (PageSnapshot, PageTree) -> ScreenBounds?,
        freshControl: (PageSnapshot) -> ScreenBounds?,
        existing: PageSnapshot? = null
    ): PageSnapshot? = returnToComponent(current, step,
        { transitionSide(it, sourceMatches, destination) }, preparedControl, freshControl, existing)

    /** Consume one caller-owned side projection per sample. The original
     * confirmation budget, currentness, tree gate and physical guard remain here. */
    internal fun returnToComponent(
        current: () -> Boolean,
        step: ActionStep,
        side: (PageSnapshot) -> Boolean?,
        preparedControl: (PageSnapshot, PageTree) -> ScreenBounds?,
        freshControl: (PageSnapshot) -> ScreenBounds?,
        existing: PageSnapshot? = null
    ): PageSnapshot? {
        if (!actionConsumer.isDrained()) return null
        val destinationOnly: (PageSnapshot) -> Boolean = { side(it) == true }
        val sourceOnly: (PageSnapshot) -> Boolean = { side(it) == false }
        // Unsubmitted returns can reuse either current side as the first sample.
        // Arrival still needs independent confirmation; reserved recovery reads afresh.
        val prepared = if (!step.submitted && active(current)) existing
            ?.takeIf { isCurrent(it) && side(it) != null && active(current) && isCurrent(it) } else null
        var page = prepared ?: readObservation(current, false, independent = step.submitted) {
            it.takeIf { page -> side(page) != null }
        } ?: return null
        if (step.submitted) {
            // The reserved return may arrive while the source is being rechecked.
            // Only a confirmed source can reopen the local checkpoint for another action.
            page = confirmSide(current, page, side) ?: return null
            if (destinationOnly(page)) {
                actionConsumer.clearReturnCheckpoint(step)
                return page
            }
            val completedWithoutReturn = actionConsumer.clearReturnCheckpoint(step) == GestureStatus.COMPLETED
            if (completedWithoutReturn)
                report("RETURN_NO_PROGRESS", faultConfirmed = true)
        } else if (destinationOnly(page)) {
            return confirmed(current, page, destinationOnly)?.also {
                actionConsumer.clearReturnCheckpoint(step)
            }
        }
        // The structure gate and the caller's tree-based return locator consume this same sample.
        val tree = PageTree.read(page, requireText = false) ?: run {
            report("RETURN_TREE_UNAVAILABLE")
            return null
        }
        val target = preparedControl(page, tree) ?: run {
            report("RETURN_CONTROL_UNAVAILABLE")
            return null
        }
        val status = actionConsumer.tap(current, page, target, step) { fresh ->
            // The actual action's final target proof uses a fresh sample, never this tree.
            if (sourceOnly(fresh)) freshControl(fresh) else null
        }
        if (status == GestureStatus.NOT_DISPATCHED) return null
        // Even completed physical gestures are not a return receipt.
        if (!actionConsumer.isDrained()) return null
        return confirmed(current, accept = destinationOnly)?.also {
            actionConsumer.clearReturnCheckpoint(step)
        }
    }
}

/** Public component-based return. The actual caller supplies its target and lifetime. */
interface ComponentReturn {
    fun returnTo(
        current: () -> Boolean,
        sourceMatches: (PageSnapshot) -> Boolean,
        destination: (PageSnapshot) -> Boolean,
        existing: PageSnapshot? = null,
        control: (PageSnapshot) -> ScreenBounds?
    ): PageSnapshot?
}

fun createComponentReturn(accessibility: AccessibilityClient, gesture: GestureApi,
                          origin: () -> String? = { null },
                          observeAction: ((TransactionAction.Fact) -> Unit)? = null): ComponentReturn =
    ComponentReturnImpl(accessibility, gesture, origin, observeAction)

internal class ComponentReturnImpl(accessibility: AccessibilityClient, gesture: GestureApi,
                                   origin: () -> String? = { null },
                                   observeAction: ((TransactionAction.Fact) -> Unit)? = null) : ComponentReturn {
    private val actionConsumer = TransactionAction(accessibility, gesture, origin = origin, observeAction = observeAction)
    private val navigation = Navigation(accessibility, actionConsumer)
    private val step = ActionStep()

    override fun returnTo(
        current: () -> Boolean,
        sourceMatches: (PageSnapshot) -> Boolean,
        destination: (PageSnapshot) -> Boolean,
        existing: PageSnapshot?,
        control: (PageSnapshot) -> ScreenBounds?
    ): PageSnapshot? {
        if (!current() || Thread.currentThread().isInterrupted) {
            actionConsumer.retire(step)
            return null
        }
        if (!actionConsumer.isDrained()) return null
        val arrived = navigation.returnToComponent(current, step, sourceMatches, destination, existing, control)
        return arrived?.takeIf { actionConsumer.isDrained() }
    }
}
