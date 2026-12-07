package com.freedom.features.nearbybrowse

import com.freedom.core.accessibility.api.ActionDispatchFact
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.events.SelfNavigationTransition
import com.freedom.core.logging.BusinessCycleBoundary
import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel
import kotlin.random.Random
import com.freedom.core.accessibility.api.WindowRef

const val NEARBY_BROWSE_TASK = "NEARBY_BROWSE"

sealed interface NearbyPage {
    data class ListPage(val viewport: ScreenRect, val userTargets: List<ScreenRect>,
                        val decision: NearbyListDecision? = null) : NearbyPage
    data class Profile(val count: Int?, val tab: ScreenRect?, val selected: Boolean) : NearbyPage
    data class Dynamic(val viewport: ScreenRect, val atBottom: Boolean,
                       val endReason: NearbyDynamicEndReason? =
                           if (atBottom) NearbyDynamicEndReason.LOADED_ALL else null,
                       val progress: NearbyDynamicProgress? = null) : NearbyPage
    /** Only an existing adapter-verified return component may make an unexpected entry writable. */
    data class Recovery(val source: NearbyRecoverySource?, val target: ScreenRect?) : NearbyPage
}

/** Counts from the same bounded projection; no user payload or new admission rule. */
data class NearbyListDecision(val positiveRows: Int, val unsafeEntryRows: Int,
                              val clippedRows: Int, val noSafeTargetRows: Int)

/** Current visit only: collection positions and clipped geometry, never post payload. */
data class NearbyDynamicProgress(
    val rows: Map<Int, ScreenRect>,
    val collectionRowCount: Int?,
    val canScrollForward: Boolean,
    val loading: Boolean,
    val complete: Boolean
) {
    /** A missing forward action alone is not proof of a settled list edge. */
    fun supportsScrollEnd(): Boolean =
        complete && !loading && !canScrollForward && collectionRowCount?.let { count ->
            count > 0 && rows.keys.maxOrNull()?.let { it >= count - 2 } == true
        } == true
}

enum class NearbyDynamicEndReason {
    MUTUAL_FOLLOW_REQUIRED, LOADED_ALL, SAMPLE_TARGET_REACHED, SCROLL_END_CONFIRMED
}

enum class NearbyRecoverySource { IMAGE, DETAIL, VIDEO, LOCATION }

data class NearbyObservation(
    val window: WindowRef, val page: NearbyPage,
    /** Adapter-resolved component evidence; business eligibility remains independent. */
    val returnBounds: ScreenRect? = null
)

fun interface NearbyBrowsePort {
    /** Null denotes an incomplete, conflicting, stale or unavailable observation. */
    fun observe(): NearbyObservation?
}

enum class NearbyActionKind { LIST_SCROLL, USER_TAP, DYNAMIC_TAB, DYNAMIC_SCROLL, BACK }

data class NearbyAction(
    val id: String, val run: Long, val window: WindowRef, val kind: NearbyActionKind, val bounds: ScreenRect?,
    val dynamicBottom: Boolean = false,
    val recoverySource: NearbyRecoverySource? = null,
    val dynamicExitReason: NearbyDynamicEndReason? =
        if (dynamicBottom) NearbyDynamicEndReason.LOADED_ALL else null,
    val dynamicEvidence: NearbyPage.Dynamic? = null,
    /** Only the shared visit may propose the next physical exit after an observed profile return. */
    val profileExitAfterDynamic: Boolean = false
) {
    fun matches(snapshot: NearbyObservation): Boolean {
        if (snapshot.window != window) return false
        val page = snapshot.page
        return when (kind) {
            NearbyActionKind.LIST_SCROLL -> page is NearbyPage.ListPage && page.viewport == bounds
            NearbyActionKind.USER_TAP -> page is NearbyPage.ListPage && bounds in page.userTargets
            NearbyActionKind.DYNAMIC_TAB -> page is NearbyPage.Profile && !page.selected &&
                page.count?.let { it > 5 } == true && page.tab == bounds
            NearbyActionKind.DYNAMIC_SCROLL -> page is NearbyPage.Dynamic && !page.atBottom && page.viewport == bounds &&
                (dynamicEvidence == null || page == dynamicEvidence)
            NearbyActionKind.BACK -> if (recoverySource != null)
                page is NearbyPage.Recovery && page.source == recoverySource &&
                    bounds != null && !bounds.isEmpty && page.target == bounds && snapshot.returnBounds == bounds
                else if (dynamicBottom) page is NearbyPage.Dynamic && page.atBottom &&
                    page.endReason == dynamicExitReason
                else when (dynamicExitReason) {
                    NearbyDynamicEndReason.SAMPLE_TARGET_REACHED ->
                        page is NearbyPage.Dynamic && !page.atBottom
                    NearbyDynamicEndReason.SCROLL_END_CONFIRMED ->
                        page is NearbyPage.Dynamic && !page.atBottom && page == dynamicEvidence &&
                            page.progress?.supportsScrollEnd() == true
                    else -> page is NearbyPage.Profile && !page.selected &&
                        (profileExitAfterDynamic || (page.count ?: 0) <= 5)
                }
        }
    }
}

private const val PROFILE_TRANSITION_WAIT_MS = 12_000L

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

/** Nearby parent: owns list selection, entry association, pending commands and destination proof. */
class NearbyBrowseRuntime(
    private val port: NearbyBrowsePort,
    private val nowMs: () -> Long,
    private val random: Random = Random.Default,
    private val onDiagnostic: (RunDiagnosticInput) -> Unit = {}
) {
    private enum class Phase { LIST, SELECT, VISIT, VERIFY_LIST }
    private var run: Long? = null
    private var phase = Phase.LIST
    private var nextCommand = 0L
    private var pending: NearbyAction? = null
    private var scrollWindow: WindowRef? = null
    private var selection: NearbyAction? = null
    private var selectedFrom: NearbyAction? = null
    private var transition: SelfNavigationTransition? = null
    private var childWindow: WindowRef? = null
    private var entryDeadline = 0L
    private var visit: PersonalDynamicVisit? = null
    private var requireEntryNavigation = false
    private var reportedRecoveryGap: WindowRef? = null
    private var reportedDecisionGap: Pair<WindowRef, String>? = null
    private var roundActionId: String? = null

    fun start(generation: Long) {
        if (run == generation) return
        stop()
        run = generation
    }

    fun stop() {
        run = null
        resetVisit()
    }

    private fun resetVisit() {
        phase = Phase.LIST
        pending = null
        scrollWindow = null
        selection = null
        selectedFrom = null
        transition = null
        childWindow = null
        entryDeadline = 0L
        visit = null
        requireEntryNavigation = false
        reportedRecoveryGap = null
        reportedDecisionGap = null
        roundActionId = null
    }

    fun interrupt(): NearbyAction? {
        val cancelled = pending
        pending = null
        visit?.invalidateOwnedNavigation()
        visit?.resetScrollProof()
        // A touch suspends an in-flight action, not the already owned visit.
        // Never inherit a newly opened profile from an uncorrelated manual touch.
        when {
            cancelled?.kind == NearbyActionKind.USER_TAP -> {
                awaitProfile(cancelled)
                requireEntryNavigation = true
            }
            phase == Phase.VISIT && visit?.stage == PersonalDynamicVisit.Stage.PROFILE &&
                childWindow == null -> requireEntryNavigation = true
            cancelled?.kind in setOf(NearbyActionKind.DYNAMIC_TAB, NearbyActionKind.DYNAMIC_SCROLL,
                NearbyActionKind.BACK) -> visit?.interruptOwned(requireNotNull(cancelled))
            phase == Phase.LIST || phase == Phase.SELECT || phase == Phase.VERIFY_LIST -> {
                resetVisit()
                phase = Phase.VERIFY_LIST
            }
        }
        return cancelled
    }

    private fun awaitProfile(action: NearbyAction) {
        phase = Phase.VISIT
        selectedFrom = action
        entryDeadline = nowMs() + PROFILE_TRANSITION_WAIT_MS
        visit = PersonalDynamicVisit(action.run, nowMs, random)
    }

    fun pendingAction() = pending

    fun diagnosticActionId(): String? = pending?.id ?: selectedFrom?.id ?: roundActionId

    fun attachNavigation(evidence: SelfNavigationTransition) {
        // The already-owned profile visit may receive the exact tab/return transition
        // either before or after the gesture terminal. The list-entry ticket stays separate.
        if (childWindow != null && visit?.attachOwnedNavigation(evidence) == true) return
        val source = pending?.takeIf { it.kind == NearbyActionKind.USER_TAP } ?: selectedFrom ?: return
        // Platform action ID and business command ID are distinct. The original
        // dispatch ledger, not a string convention or a matching rectangle, links them.
        val previous = transition
        val replacesIntermediate = previous?.let {
            it.intermediateWindow && !evidence.intermediateWindow && childWindow == null &&
                it.actionId == evidence.actionId && it.sourceCommandId == evidence.sourceCommandId &&
                it.sourceWindowId == evidence.sourceWindowId &&
                it.sourcePageGeneration == evidence.sourcePageGeneration &&
                evidence.targetWindowId != it.targetWindowId &&
                evidence.targetWindowId != source.window.windowId &&
                (if (evidence.observedDestination)
                    evidence.targetPageGeneration == it.targetPageGeneration &&
                        evidence.transitionAtUptimeMs == it.transitionAtUptimeMs
                else evidence.targetPageGeneration >= it.targetPageGeneration)
        } == true
        val accepted = run == source.run && (previous == null || replacesIntermediate) &&
            (!evidence.observedDestination || replacesIntermediate) &&
            evidence.sourceCommandId == source.id &&
            source.window.windowId >= 0 && evidence.sourceWindowId == source.window.windowId &&
            evidence.sourcePageGeneration == source.window.generation &&
            evidence.targetPageGeneration > source.window.generation && evidence.targetWindowId >= 0 &&
            (evidence.targetActivityClass.isNotBlank() || evidence.observedDestination)
        if (accepted) transition = evidence
        decision(source.window, source.id, "NAVIGATION_ASSOCIATION",
            if (!accepted) "REJECTED" else if (evidence.intermediateWindow) "INTERMEDIATE" else "MATCHED",
            "platformAction=${evidence.actionId};sourceCommand=${evidence.sourceCommandId ?: "NONE"};" +
                "sourceWindow=${evidence.sourceWindowId ?: -1};sourceGeneration=${evidence.sourcePageGeneration};" +
                "targetActivity=${evidence.targetActivityClass};targetWindow=${evidence.targetWindowId};" +
                "targetGeneration=${evidence.targetPageGeneration}")
    }

    private fun matchesChild(snapshot: NearbyObservation): Boolean {
        val window = snapshot.window
        childWindow?.let {
            // A new generation of the already owned physical child window can
            // recover from an overlay/window event. A different Activity is admitted
            // only by this visit's exact completed navigation and positive destination.
            return it == window || visit?.confirmsOwnedActivityTransition(it, snapshot) == true ||
                (it.windowId >= 0 && it.packageName == window.packageName &&
                it.windowId == window.windowId &&
                ((it.activityClass.isNotBlank() && it.activityClass == window.activityClass &&
                    window.generation > it.generation) ||
                    (transition?.observedDestination == true && it.activityClass.isBlank() &&
                        window.activityClass.isNotBlank() && window.generation == it.generation)))
        }
        val source = selectedFrom ?: return false
        if (window.packageName != source.window.packageName) return false
        return (!requireEntryNavigation && transition?.intermediateWindow != true && window == source.window) ||
            matchesAttachedEntry(window)
    }

    private fun matchesAttachedEntry(window: WindowRef): Boolean {
        val source = selectedFrom ?: return false
        if (run != source.run || window.packageName != source.window.packageName) return false
        return transition?.let {
            !it.intermediateWindow && it.sourceCommandId == source.id && it.sourceWindowId == source.window.windowId &&
                it.sourcePageGeneration == source.window.generation &&
                it.targetWindowId == window.windowId &&
                (if (it.observedDestination) {
                    it.targetPageGeneration == window.generation &&
                        (it.targetActivityClass == window.activityClass ||
                            it.targetActivityClass.isBlank() && window.activityClass.isNotBlank())
                } else it.targetPageGeneration <= window.generation &&
                    it.targetActivityClass == window.activityClass)
        } == true
    }

    /** Read-only nomination. It is not a page classification or a write permit. */
    fun ownsRecoveryWindow(window: WindowRef): Boolean =
        childWindow == null && phase == Phase.VISIT &&
            (visit?.stage == PersonalDynamicVisit.Stage.PROFILE ||
                (visit?.stage == PersonalDynamicVisit.Stage.WAIT_RETURN && visit?.returnedFrom?.recoverySource != null)) &&
            transition?.observedDestination != true && matchesAttachedEntry(window)

    fun ownsChild(snapshot: NearbyObservation): Boolean {
        val page = snapshot.page
        if (page is NearbyPage.Recovery) return ownsRecoveryWindow(snapshot.window) &&
            page.source != null && page.target?.isEmpty == false && snapshot.returnBounds == page.target
        if (visit?.stage == PersonalDynamicVisit.Stage.WAIT_RETURN && visit?.returnedFrom?.recoverySource != null)
            return false
        // An observed destination proves only the actual profile entry, not an
        // unexpected recovery surface or an initially selected dynamic tab.
        if (childWindow == null && transition?.observedDestination == true &&
            (page !is NearbyPage.Profile || page.selected)) return false
        return run != null && phase == Phase.VISIT && visit != null &&
            page !is NearbyPage.ListPage && matchesChild(snapshot)
    }

    fun observe(
        generation: Long, writeReady: Boolean,
        dispatch: (NearbyAction) -> Unit,
        confirmIntermediateDestination: (SelfNavigationTransition, NearbyObservation) -> SelfNavigationTransition? = { _, _ -> null },
        onIntermediateDestinationConfirmed: () -> Unit = {}
    ): Boolean {
        if (run != generation || pending != null) return false
        val snapshot = port.observe() ?: run {
            visit?.resetScrollProof()
            return false
        }
        if (run != generation) return false
        val page = snapshot.page
        // Only the parent consumes a platform receipt on a fresh positive profile
        // observation; ownership queries remain read-only.
        var intermediateConfirmed = false
        if (visit?.stage == PersonalDynamicVisit.Stage.PROFILE && childWindow == null &&
            page is NearbyPage.Profile && !page.selected) {
            val intermediate = transition?.takeIf { it.intermediateWindow }
            if (intermediate != null) {
                val destination = confirmIntermediateDestination(intermediate, snapshot)
                if (destination != null && destination.observedDestination &&
                    destination.targetWindowId == snapshot.window.windowId &&
                    destination.targetPageGeneration == snapshot.window.generation &&
                    destination.targetActivityClass == snapshot.window.activityClass
                ) {
                    attachNavigation(destination)
                    intermediateConfirmed = transition === destination
                }
            }
        }
        if (page is NearbyPage.ListPage && phase !in setOf(Phase.LIST, Phase.SELECT)) {
            if (visit?.stage == PersonalDynamicVisit.Stage.PROFILE && childWindow == null &&
                nowMs() <= entryDeadline) return false
            if (visit?.stage == PersonalDynamicVisit.Stage.WAIT_RETURN) visit?.returnedFrom?.let {
                decision(snapshot.window, it.id, "RETURN_DESTINATION", "LIST_CONFIRMED",
                    "recoverySource=${it.recoverySource?.name ?: "NORMAL"}")
                if (it.recoverySource == null)
                    record(BusinessCycleBoundary.NEARBY_RETURN_CONFIRMED, it, snapshot.window)
            }
            resetVisit()
            return true
        }
        if (page is NearbyPage.Recovery) {
            if (!ownsRecoveryWindow(snapshot.window)) return false
            if (!ownsChild(snapshot)) {
                reportRecoveryGap(snapshot.window)
                return false
            }
            // Keep the originating navigation ticket until the actual list returns.
            // A recovery surface does not become a normal user-profile visit.
        } else if (page !is NearbyPage.ListPage) {
            if (!ownsChild(snapshot)) {
                decisionGap(snapshot.window, "CHILD_OWNERSHIP_NOT_CONFIRMED", fault = false)
                return false
            }
            if (childWindow != snapshot.window) {
                visit?.resetScrollProof()
                decision(snapshot.window, diagnosticActionId(), "CHILD_OWNERSHIP", "CONFIRMED",
                    "page=${if (page is NearbyPage.Profile) "PROFILE" else "DYNAMIC"};" +
                        "navigationAttached=${transition != null}")
            }
            childWindow = snapshot.window
            visit?.observeOwnedSurface(page)
            if (intermediateConfirmed) onIntermediateDestinationConfirmed()
        }
        if (!writeReady) {
            visit?.resetScrollProof()
            return false
        }
        fun nextId() = "nearby-$generation-${++nextCommand}"
        val action = when (phase) {
            Phase.LIST -> {
                if (page !is NearbyPage.ListPage) return false
                NearbyAction(nextId(), generation, snapshot.window, NearbyActionKind.LIST_SCROLL, page.viewport)
            }
            Phase.SELECT -> {
                if (page !is NearbyPage.ListPage) return false
                val prior = selection
                if (scrollWindow != snapshot.window || (prior != null && prior.window != snapshot.window)) {
                    resetVisit()
                    return true
                }
                val bounds = prior?.bounds ?: page.userTargets.takeIf { it.isNotEmpty() }?.random(random)
                if (bounds == null || bounds !in page.userTargets) {
                    decision(snapshot.window, roundActionId, "USER_SELECTION", "NO_SAFE_CANDIDATE",
                        listDecision(page))
                    resetVisit()
                    return true
                }
                NearbyAction(nextId(), generation, snapshot.window, NearbyActionKind.USER_TAP, bounds)
            }
            Phase.VISIT -> {
                val current = visit ?: return false
                if (current.confirmIntermediateProfileReturn(snapshot)) return true
                if (page is NearbyPage.Recovery && current.stage == PersonalDynamicVisit.Stage.PROFILE) {
                    // The nearby parent alone nominates and verifies exceptional recovery.
                    val bounds = page.target ?: return false
                    NearbyAction(nextId(), generation, snapshot.window, NearbyActionKind.BACK, bounds,
                        recoverySource = page.source)
                } else when (val step = current.advanceOwned(snapshot, ::nextId)) {
                    PersonalDynamicVisit.Step.Waiting -> return false
                    PersonalDynamicVisit.Step.Advanced -> return true
                    is PersonalDynamicVisit.Step.Blocked -> {
                        decisionGap(snapshot.window, step.reason, fault = true)
                        return false
                    }
                    is PersonalDynamicVisit.Step.Dispatch -> step.action
                }
            }
            Phase.VERIFY_LIST -> return false
        }
        val kind = action.kind
        val bounds = action.bounds
        val dynamicExit = action.dynamicExitReason
        if (!action.matches(snapshot)) return false
        if (kind == NearbyActionKind.USER_TAP) {
            selection = action
            transition = null
        }
        pending = action
        if (phase == Phase.VISIT) visit?.reserveOwnedNavigation(action)
        reportedDecisionGap = null
        if (kind == NearbyActionKind.LIST_SCROLL) {
            roundActionId = action.id
            record(BusinessCycleBoundary.NEARBY_STARTED, action)
        }
        if (kind != NearbyActionKind.LIST_SCROLL && kind != NearbyActionKind.DYNAMIC_SCROLL) {
            val detail = when (page) {
                is NearbyPage.ListPage -> listDecision(page)
                is NearbyPage.Profile -> "dynamicCount=${page.count ?: "UNKNOWN"};selected=${page.selected};" +
                    "sampleTarget=${visit?.dynamicTarget ?: "NONE"}"
                is NearbyPage.Dynamic -> "atBottom=${page.atBottom};endReason=${dynamicExit?.name ?: "NONE"};" +
                    "sampleTarget=${visit?.dynamicTarget ?: "UNKNOWN"};sampledRows=${visit?.sampledRowCount ?: 0};" +
                    "noProgress=${visit?.noDynamicProgress ?: 0}"
                is NearbyPage.Recovery -> "recoverySource=${page.source?.name ?: "UNKNOWN"}"
            }
            val target = if (kind == NearbyActionKind.BACK) snapshot.returnBounds else bounds
            decision(action.window, action.id, "ACTION_SELECTION", kind.name,
                "$detail;target=${target?.let { "${it.left},${it.top},${it.right},${it.bottom}" } ?: "UNAVAILABLE"}")
        }
        dispatch(action)
        return true
    }

    fun settle(action: NearbyAction, fact: ActionDispatchFact): Boolean {
        if (run != action.run || pending != action || fact == ActionDispatchFact.ADMITTED) return false
        pending = null
        if (action.kind != NearbyActionKind.DYNAMIC_SCROLL && action.kind != NearbyActionKind.LIST_SCROLL ||
            fact != ActionDispatchFact.COMPLETED) {
            decision(action.window, action.id, "ACTION_RECEIPT", fact.name, "kind=${action.kind.name}")
        }
        if (fact == ActionDispatchFact.NOT_DISPATCHED) {
            if (action.kind == NearbyActionKind.USER_TAP) transition = null
            if (action.kind in setOf(NearbyActionKind.DYNAMIC_TAB, NearbyActionKind.DYNAMIC_SCROLL, NearbyActionKind.BACK))
                visit?.settleOwned(action, fact)
            return true
        }
        when (action.kind) {
            NearbyActionKind.LIST_SCROLL -> {
                scrollWindow = action.window.takeIf { fact == ActionDispatchFact.COMPLETED }
                phase = if (scrollWindow != null) Phase.SELECT else Phase.VERIFY_LIST
            }
            NearbyActionKind.USER_TAP -> {
                // Even UNKNOWN may have opened the profile. Retain this round's
                // exact source and any attached navigation; do not click twice.
                awaitProfile(action)
                if (fact == ActionDispatchFact.COMPLETED)
                    record(BusinessCycleBoundary.NEARBY_USER_CLICK_COMPLETED, action)
            }
            NearbyActionKind.DYNAMIC_TAB, NearbyActionKind.DYNAMIC_SCROLL ->
                visit?.settleOwned(action, fact)
            NearbyActionKind.BACK -> {
                visit?.settleOwned(action, fact)
                if (action.recoverySource == null) {
                    record(when (action.dynamicExitReason) {
                        NearbyDynamicEndReason.SAMPLE_TARGET_REACHED ->
                            BusinessCycleBoundary.NEARBY_DYNAMIC_SAMPLE_COMPLETED
                        NearbyDynamicEndReason.SCROLL_END_CONFIRMED ->
                            BusinessCycleBoundary.NEARBY_DYNAMIC_SCROLL_END
                        NearbyDynamicEndReason.MUTUAL_FOLLOW_REQUIRED, NearbyDynamicEndReason.LOADED_ALL ->
                            BusinessCycleBoundary.NEARBY_DYNAMIC_BOTTOM
                        null -> BusinessCycleBoundary.NEARBY_DYNAMIC_SKIPPED
                    }, action)
                    if (fact == ActionDispatchFact.COMPLETED || fact == ActionDispatchFact.PLATFORM_ACCEPTED)
                        record(BusinessCycleBoundary.NEARBY_BACK_ADMITTED, action)
                }
            }
        }
        return true
    }

    private fun record(boundary: BusinessCycleBoundary, action: NearbyAction, window: WindowRef = action.window) {
        runCatching {
            onDiagnostic(boundary.input(NEARBY_BROWSE_TASK, NEARBY_BROWSE_TASK, action.run,
                "NearbyBrowseRuntime", action.dynamicExitReason?.name ?: action.kind.name).copy(
                actionId = action.id, windowId = window.windowId, windowGeneration = window.generation,
                pageGeneration = window.generation, packageName = window.packageName, activityClass = window.activityClass
            ))
        }
    }

    private fun listDecision(page: NearbyPage.ListPage): String {
        val detail = page.decision
        return "safeCandidates=${page.userTargets.size};positiveRows=${detail?.positiveRows ?: "UNKNOWN"};" +
            "unsafeEntryRows=${detail?.unsafeEntryRows ?: "UNKNOWN"};clippedRows=${detail?.clippedRows ?: "UNKNOWN"};" +
            "noSafeTargetRows=${detail?.noSafeTargetRows ?: "UNKNOWN"}"
    }

    private fun decision(window: WindowRef, actionId: String?, reason: String, result: String,
                         detail: String, fault: Boolean = false) {
        val generation = run ?: return
        runCatching {
            onDiagnostic(RunDiagnosticInput(
                eventType = if (fault) "NEARBY_DECISION_BLOCKED" else "NEARBY_DECISION",
                level = if (fault) RunLogLevel.WARN else RunLogLevel.INFO,
                category = RunLogCategory.NAVIGATION, component = "NearbyBrowseRuntime",
                message = "附近决策；reason=$reason；result=$result；$detail",
                taskId = NEARBY_BROWSE_TASK, requestGeneration = generation,
                actionId = actionId, traceId = roundActionId ?: actionId,
                currentState = diagnostics(), result = result, reason = reason,
                packageName = window.packageName, activityClass = window.activityClass,
                windowId = window.windowId, pageGeneration = window.generation, windowGeneration = window.generation
            ))
        }
    }

    private fun decisionGap(window: WindowRef, reason: String, fault: Boolean) {
        val key = window to reason
        if (reportedDecisionGap == key) return
        reportedDecisionGap = key
        decision(window, diagnosticActionId(), reason, "WAITING",
            "navigationAttached=${transition != null};childOwned=${childWindow != null}", fault)
    }

    private fun reportRecoveryGap(window: WindowRef) {
        val source = selectedFrom ?: return
        if (reportedRecoveryGap == window) return
        reportedRecoveryGap = window
        runCatching {
            onDiagnostic(RunDiagnosticInput(
                eventType = "NEARBY_RECOVERY_RETURN_UNAVAILABLE", level = RunLogLevel.WARN,
                category = RunLogCategory.NAVIGATION, component = "NearbyBrowseRuntime",
                message = "附近自身导航误入页面；当前无已确认返回组件，保留只读恢复",
                taskId = NEARBY_BROWSE_TASK, requestGeneration = source.run, actionId = source.id,
                traceId = source.id, currentState = diagnostics(), result = "WAITING",
                reason = "RETURN_COMPONENT_NOT_CONFIRMED", packageName = window.packageName,
                activityClass = window.activityClass, windowId = window.windowId,
                pageGeneration = window.generation, windowGeneration = window.generation
            ))
        }
    }

    fun diagnostics() = "NEARBY_${visit?.stage?.name ?: phase.name};pending=${pending?.kind?.name ?: "NONE"}"
}
