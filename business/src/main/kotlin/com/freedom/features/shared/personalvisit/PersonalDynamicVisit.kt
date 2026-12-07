package com.freedom.features.shared.personalvisit

import com.freedom.core.accessibility.api.ActionDispatchFact
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.accessibility.events.SelfNavigationTransition
import kotlin.random.Random

internal const val PROFILE_TRANSITION_WAIT_MS = 12_000L

/**
 * One personal-profile visit's dynamic execution, independent of the originating list
 * or business. The parent supplies a fresh owned observation and the unique command ID,
 * owns the pending command/lease, dispatches through the existing platform channel and
 * confirms the actual return destination. This component neither grants write access
 * nor chooses a contact or a return destination.
 *
 * A new instance is required for each visit. No sampled row, target, receipt or wait
 * state is shared between callers.
 */
class PersonalDynamicVisit(
    private val generation: Long,
    private val nowMs: () -> Long,
    private val random: Random
) {
    enum class Stage { PROFILE, DYNAMIC, WAIT_RETURN, VERIFY_DYNAMIC }

    sealed interface Step {
        data object Waiting : Step
        data object Advanced : Step
        data class Blocked(val reason: String) : Step
        data class Dispatch(val action: NearbyAction) : Step
    }

    var stage = Stage.PROFILE
        private set
    private var transitionDeadline = 0L
    private var tabTransitionExpected = false
    private var initialProfileWindow: WindowRef? = null
    private var completedReturn = false
    private var exitProfileOnly = false

    // One bounded, command-specific navigation proof belonging to this visit.
    // It neither grants a lease nor changes the immutable source of an in-flight action.
    private data class OwnedNavigation(
        val action: NearbyAction,
        val transition: SelfNavigationTransition? = null,
        val completed: Boolean = false
    )
    private var ownedNavigation: OwnedNavigation? = null

    /** Called only when the existing parent reserves its exact action. */
    fun reserveOwnedNavigation(action: NearbyAction) {
        ownedNavigation = action.takeIf {
            it.run == generation && it.window.windowId >= 0 && it.window.activityClass.isNotBlank() &&
                (it.kind == NearbyActionKind.DYNAMIC_TAB ||
                    it.kind == NearbyActionKind.BACK && it.recoverySource == null &&
                    (it.dynamicExitReason != null || it.dynamicBottom))
        }?.let { OwnedNavigation(it) }
    }

    /** The existing dispatch ledger supplies the causal transition, not Activity alone. */
    fun attachOwnedNavigation(evidence: SelfNavigationTransition): Boolean {
        val pending = ownedNavigation ?: return false
        val source = pending.action.window
        if (evidence.sourceCommandId != pending.action.id) return false
        if (pending.action.run != generation || evidence.actionId.isBlank() ||
            evidence.sourceWindowId != source.windowId || evidence.sourcePageGeneration != source.generation ||
            evidence.targetWindowId != source.windowId || evidence.targetPageGeneration <= source.generation ||
            evidence.targetActivityClass.isBlank() || evidence.targetActivityClass == source.activityClass ||
            evidence.intermediateWindow || evidence.observedDestination ||
            (pending.transition != null && pending.transition != evidence)
        ) {
            // A conflicting report for this very command cannot become a later permission.
            ownedNavigation = null
            return false
        }
        ownedNavigation = pending.copy(transition = evidence)
        return true
    }

    fun invalidateOwnedNavigation() { ownedNavigation = null }

    /** Read-only continuity proof. Require an exact completed navigation action AND the
     * existing fresh positive destination structure. No generic same-window promotion. */
    fun confirmsOwnedActivityTransition(source: WindowRef, snapshot: NearbyObservation): Boolean {
        val proof = ownedNavigation ?: return false
        val transition = proof.transition ?: return false
        val live = snapshot.window
        if (!proof.completed || proof.action.run != generation || proof.action.window != source ||
            live.packageName != source.packageName || live.windowId != source.windowId ||
            live.generation != transition.targetPageGeneration ||
            live.activityClass != transition.targetActivityClass
        ) return false
        return when (proof.action.kind) {
            NearbyActionKind.DYNAMIC_TAB -> stage == Stage.DYNAMIC && snapshot.page is NearbyPage.Dynamic
            NearbyActionKind.BACK -> {
                val profile = snapshot.page as? NearbyPage.Profile ?: return false
                val original = initialProfileWindow ?: return false
                stage == Stage.WAIT_RETURN && completedReturn && returnedFrom == proof.action &&
                    !profile.selected && live.packageName == original.packageName &&
                    live.windowId == original.windowId && live.activityClass == original.activityClass
            }
            else -> false
        }
    }
    var returnedFrom: NearbyAction? = null
        private set
    var dynamicTarget: Int? = null
        private set
    private val sampledRows = mutableSetOf<Int>()
    private var completedDynamicScroll: NearbyAction? = null
    var noDynamicProgress = 0
        private set
    private var stalledDynamicPage: NearbyPage.Dynamic? = null
    val sampledRowCount: Int get() = sampledRows.size

    fun resetScrollProof() {
        completedDynamicScroll = null
        noDynamicProgress = 0
        stalledDynamicPage = null
    }

    /** A positive owned observation may establish the tab even while write access is held. */
    fun observeOwnedSurface(page: NearbyPage) {
        if (page is NearbyPage.Dynamic) tabTransitionExpected = false
    }

    /**
     * An independently observed return to the original profile is a new navigation
     * step, not a replay of the dynamic BACK. A parent must already own this exact
     * fresh surface. Never infer it from a receipt, a different window or an unknown action.
     */
    fun confirmIntermediateProfileReturn(snapshot: NearbyObservation): Boolean {
        val source = returnedFrom ?: return false
        val profile = snapshot.page as? NearbyPage.Profile ?: return false
        if (stage != Stage.WAIT_RETURN || !completedReturn || profile.selected ||
            source.kind != NearbyActionKind.BACK ||
            (source.dynamicExitReason == null && !source.dynamicBottom) ||
            !(snapshot.window == initialProfileWindow && snapshot.window == source.window ||
                confirmsOwnedActivityTransition(source.window, snapshot))
        ) return false
        invalidateOwnedNavigation()
        exitProfileOnly = true
        stage = Stage.PROFILE
        return true
    }

    private fun sampleTarget(count: Int): Int = when (count) {
        in 6..10 -> count
        in 11..30 -> random.nextInt(10, minOf(20, count) + 1)
        else -> random.nextInt(20, minOf(50, count) + 1)
    }

    /** Only a completed swipe and a fresh owned observation can contribute a no-motion probe. */
    private fun observeDynamicProgress(window: WindowRef, page: NearbyPage.Dynamic) {
        val progress = page.progress
        if (progress?.complete == true && !progress.loading) sampledRows.addAll(progress.rows.keys)
        if (progress?.supportsScrollEnd() != true) {
            resetScrollProof()
            return
        }
        if (stalledDynamicPage != null && stalledDynamicPage != page) resetScrollProof()
        val completed = completedDynamicScroll ?: return
        completedDynamicScroll = null
        if (completed.window == window && completed.dynamicEvidence == page) {
            noDynamicProgress++
            if (noDynamicProgress >= DYNAMIC_NO_PROGRESS_PROBES) stalledDynamicPage = page
        } else {
            noDynamicProgress = 0
            stalledDynamicPage = null
        }
    }

    /**
     * Plan one action using the current owned surface. Call only when the parent has no
     * pending command and its existing write gate permits work. The parent still reserves
     * the exact action and validates its target/lease at dispatch.
     */
    fun advanceOwned(snapshot: NearbyObservation, nextActionId: () -> String): Step {
        val page = snapshot.page
        val kind: NearbyActionKind
        val bounds: ScreenRect?
        var dynamicExit: NearbyDynamicEndReason? = null
        when (stage) {
            Stage.PROFILE -> {
                if (page !is NearbyPage.Profile || page.selected) return Step.Waiting
                if (initialProfileWindow == null) initialProfileWindow = snapshot.window
                if (!exitProfileOnly && (page.count ?: 0) > 5) {
                    bounds = page.tab ?: return Step.Blocked("DYNAMIC_TAB_NOT_CONFIRMED")
                    if (dynamicTarget == null) dynamicTarget = sampleTarget(requireNotNull(page.count))
                    kind = NearbyActionKind.DYNAMIC_TAB
                } else {
                    bounds = null
                    kind = NearbyActionKind.BACK
                }
            }
            Stage.DYNAMIC -> {
                if (page is NearbyPage.Profile && !page.selected) {
                    // A terminal gesture receipt is not proof that its tab changed.
                    // Wait for the transition, then use the fresh owned profile to retry.
                    if (tabTransitionExpected && nowMs() < transitionDeadline) return Step.Waiting
                    tabTransitionExpected = false
                    stage = Stage.PROFILE
                    return Step.Advanced
                }
                if (page !is NearbyPage.Dynamic) return Step.Waiting
                observeDynamicProgress(snapshot.window, page)
                dynamicExit = when {
                    page.atBottom -> page.endReason ?: NearbyDynamicEndReason.LOADED_ALL
                    dynamicTarget?.let { sampledRows.size >= it } == true ->
                        NearbyDynamicEndReason.SAMPLE_TARGET_REACHED
                    stalledDynamicPage == page -> NearbyDynamicEndReason.SCROLL_END_CONFIRMED
                    else -> null
                }
                if (dynamicExit == null && page.progress?.loading == true) return Step.Waiting
                if (dynamicExit == null && page.progress?.complete == false)
                    return Step.Blocked("DYNAMIC_ROW_EVIDENCE_UNAVAILABLE")
                bounds = if (dynamicExit == null) page.viewport else null
                kind = if (dynamicExit == null) NearbyActionKind.DYNAMIC_SCROLL else NearbyActionKind.BACK
            }
            Stage.VERIFY_DYNAMIC -> {
                stage = when (page) {
                    is NearbyPage.Dynamic -> Stage.DYNAMIC
                    is NearbyPage.Profile -> if (!page.selected) Stage.PROFILE else return Step.Waiting
                    else -> return Step.Waiting
                }
                return Step.Advanced
            }
            Stage.WAIT_RETURN -> {
                val source = returnedFrom ?: return Step.Waiting
                // A receipt is not destination proof. Re-evaluate only the same owned
                // source after the original transition wait; the parent proves arrival.
                if (nowMs() < transitionDeadline) return Step.Waiting
                if (source.recoverySource != null) {
                    if (page !is NearbyPage.Recovery || page.source != source.recoverySource)
                        return Step.Waiting
                } else if (source.dynamicExitReason != null || source.dynamicBottom) {
                    if (page !is NearbyPage.Dynamic) return Step.Waiting
                } else if (!source.copy(window = snapshot.window).matches(snapshot)) return Step.Waiting
                stage = if (source.dynamicExitReason != null || source.dynamicBottom)
                    Stage.DYNAMIC else Stage.PROFILE
                return Step.Advanced
            }
        }
        val action = NearbyAction(nextActionId(), generation, snapshot.window, kind, bounds,
            dynamicBottom = page is NearbyPage.Dynamic && page.atBottom,
            dynamicExitReason = dynamicExit,
            dynamicEvidence = (page as? NearbyPage.Dynamic)?.takeIf {
                kind == NearbyActionKind.DYNAMIC_SCROLL || dynamicExit == NearbyDynamicEndReason.SCROLL_END_CONFIRMED
            }, profileExitAfterDynamic = kind == NearbyActionKind.BACK && page is NearbyPage.Profile && exitProfileOnly)
        return if (action.matches(snapshot)) Step.Dispatch(action) else Step.Waiting
    }

    private fun awaitDynamic() {
        tabTransitionExpected = true
        transitionDeadline = nowMs() + PROFILE_TRANSITION_WAIT_MS
        stage = Stage.DYNAMIC
    }

    private fun awaitReturn(action: NearbyAction, completed: Boolean) {
        completedReturn = completed
        returnedFrom = action
        transitionDeadline = nowMs() + PROFILE_TRANSITION_WAIT_MS
        stage = Stage.WAIT_RETURN
    }

    /** Only the parent's exact pending command, once matched and retired, reaches here. */
    fun settleOwned(action: NearbyAction, fact: ActionDispatchFact): Boolean {
        if (action.run != generation || fact == ActionDispatchFact.ADMITTED ||
            action.kind !in setOf(NearbyActionKind.DYNAMIC_TAB, NearbyActionKind.DYNAMIC_SCROLL, NearbyActionKind.BACK)
        ) return false
        ownedNavigation?.takeIf { it.action == action }?.let { proof ->
            ownedNavigation = if (fact == ActionDispatchFact.COMPLETED) proof.copy(completed = true) else null
        }
        if (fact == ActionDispatchFact.NOT_DISPATCHED) {
            if (action.kind == NearbyActionKind.DYNAMIC_SCROLL) resetScrollProof()
            return true
        }
        when (action.kind) {
            NearbyActionKind.DYNAMIC_TAB -> awaitDynamic()
            NearbyActionKind.DYNAMIC_SCROLL -> {
                if (fact == ActionDispatchFact.COMPLETED) completedDynamicScroll = action
                else {
                    resetScrollProof()
                    stage = Stage.VERIFY_DYNAMIC
                }
            }
            NearbyActionKind.BACK -> awaitReturn(action, fact == ActionDispatchFact.COMPLETED)
            else -> return false
        }
        return true
    }

    /** The parent first retires its pending command; no cancelled receipt can be replayed. */
    fun interruptOwned(action: NearbyAction) {
        if (action.run != generation) return
        invalidateOwnedNavigation()
        resetScrollProof()
        when (action.kind) {
            NearbyActionKind.DYNAMIC_TAB -> awaitDynamic()
            NearbyActionKind.DYNAMIC_SCROLL -> stage = Stage.VERIFY_DYNAMIC
            NearbyActionKind.BACK -> awaitReturn(action, completed = false)
            else -> Unit
        }
    }

    private companion object {
        const val DYNAMIC_NO_PROGRESS_PROBES = 3
    }
}
