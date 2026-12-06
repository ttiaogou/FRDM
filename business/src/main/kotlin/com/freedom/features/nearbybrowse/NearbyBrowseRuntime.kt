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
    val dynamicEvidence: NearbyPage.Dynamic? = null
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
                    else -> page is NearbyPage.Profile && !page.selected && (page.count ?: 0) <= 5
                }
        }
    }
}

/** One transient visit. Platform receipts and positive observations each prove different facts. */
class NearbyBrowseRuntime(
    private val port: NearbyBrowsePort,
    private val nowMs: () -> Long,
    private val random: Random = Random.Default,
    private val onDiagnostic: (RunDiagnosticInput) -> Unit = {}
) {
    private enum class Phase { LIST, SELECT, PROFILE, DYNAMIC, WAIT_RETURN, VERIFY_LIST, VERIFY_DYNAMIC }
    private var run: Long? = null
    private var phase = Phase.LIST
    private var nextCommand = 0L
    private var pending: NearbyAction? = null
    private var scrollWindow: WindowRef? = null
    private var selection: NearbyAction? = null
    private var selectedFrom: NearbyAction? = null
    private var transition: SelfNavigationTransition? = null
    private var childWindow: WindowRef? = null
    private var childDeadline = 0L
    private var tabTransitionExpected = false
    private var returnedFrom: NearbyAction? = null
    private var requireEntryNavigation = false
    private var reportedRecoveryGap: WindowRef? = null
    private var reportedDecisionGap: Pair<WindowRef, String>? = null
    private var roundActionId: String? = null
    private var dynamicTarget: Int? = null
    private val sampledRows = mutableSetOf<Int>()
    private var completedDynamicScroll: NearbyAction? = null
    private var noDynamicProgress = 0
    private var stalledDynamicPage: NearbyPage.Dynamic? = null

    private fun resetScrollProof() {
        completedDynamicScroll = null
        noDynamicProgress = 0
        stalledDynamicPage = null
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
        childDeadline = 0L
        tabTransitionExpected = false
        returnedFrom = null
        requireEntryNavigation = false
        reportedRecoveryGap = null
        reportedDecisionGap = null
        roundActionId = null
        dynamicTarget = null
        sampledRows.clear()
        resetScrollProof()
    }

    fun interrupt(): NearbyAction? {
        val cancelled = pending
        pending = null
        resetScrollProof()
        // A touch suspends an in-flight action, not the already owned visit.
        // Never inherit a newly opened profile from an uncorrelated manual touch.
        when {
            cancelled?.kind == NearbyActionKind.USER_TAP -> {
                awaitProfile(cancelled)
                requireEntryNavigation = true
            }
            phase == Phase.PROFILE && childWindow == null -> requireEntryNavigation = true
            cancelled?.kind == NearbyActionKind.DYNAMIC_TAB -> awaitDynamic()
            cancelled?.kind == NearbyActionKind.DYNAMIC_SCROLL -> phase = Phase.VERIFY_DYNAMIC
            cancelled?.kind == NearbyActionKind.BACK -> {
                returnedFrom = cancelled
                childDeadline = nowMs() + TRANSITION_WAIT_MS
                phase = Phase.WAIT_RETURN
            }
            phase == Phase.LIST || phase == Phase.SELECT || phase == Phase.VERIFY_LIST -> {
                resetVisit()
                phase = Phase.VERIFY_LIST
            }
        }
        return cancelled
    }

    private fun awaitProfile(action: NearbyAction) {
        phase = Phase.PROFILE
        selectedFrom = action
        childDeadline = nowMs() + TRANSITION_WAIT_MS
    }

    private fun awaitDynamic() {
        tabTransitionExpected = true
        childDeadline = nowMs() + TRANSITION_WAIT_MS
        phase = Phase.DYNAMIC
    }

    fun pendingAction() = pending

    fun diagnosticActionId(): String? = pending?.id ?: selectedFrom?.id ?: roundActionId

    fun attachNavigation(evidence: SelfNavigationTransition) {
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
            // recover from an overlay/window event. Never adopt another window/activity.
            return it == window || (it.windowId >= 0 && it.packageName == window.packageName &&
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
        childWindow == null && (phase == Phase.PROFILE ||
            (phase == Phase.WAIT_RETURN && returnedFrom?.recoverySource != null)) &&
            transition?.observedDestination != true && matchesAttachedEntry(window)

    fun ownsChild(snapshot: NearbyObservation): Boolean {
        val page = snapshot.page
        if (page is NearbyPage.Recovery) return ownsRecoveryWindow(snapshot.window) &&
            page.source != null && page.target?.isEmpty == false && snapshot.returnBounds == page.target
        if (phase == Phase.WAIT_RETURN && returnedFrom?.recoverySource != null) return false
        // An observed destination proves only the actual profile entry, not an
        // unexpected recovery surface or an initially selected dynamic tab.
        if (childWindow == null && transition?.observedDestination == true &&
            (page !is NearbyPage.Profile || page.selected)) return false
        return run != null && phase in setOf(Phase.PROFILE, Phase.DYNAMIC, Phase.WAIT_RETURN, Phase.VERIFY_DYNAMIC) &&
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
            resetScrollProof()
            return false
        }
        if (run != generation) return false
        val page = snapshot.page
        // Only the parent consumes a platform receipt on a fresh positive profile
        // observation; ownership queries remain read-only.
        var intermediateConfirmed = false
        if (phase == Phase.PROFILE && childWindow == null && page is NearbyPage.Profile && !page.selected) {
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
            if (phase == Phase.PROFILE && childWindow == null && nowMs() <= childDeadline) return false
            if (phase == Phase.WAIT_RETURN) returnedFrom?.let {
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
                resetScrollProof()
                decision(snapshot.window, diagnosticActionId(), "CHILD_OWNERSHIP", "CONFIRMED",
                    "page=${if (page is NearbyPage.Profile) "PROFILE" else "DYNAMIC"};" +
                        "navigationAttached=${transition != null}")
            }
            childWindow = snapshot.window
            if (page is NearbyPage.Dynamic) tabTransitionExpected = false
            if (intermediateConfirmed) onIntermediateDestinationConfirmed()
        }
        if (!writeReady) {
            resetScrollProof()
            return false
        }
        val kind: NearbyActionKind
        val bounds: ScreenRect?
        var dynamicExit: NearbyDynamicEndReason? = null
        when (phase) {
            Phase.LIST -> {
                if (page !is NearbyPage.ListPage) return false
                kind = NearbyActionKind.LIST_SCROLL
                bounds = page.viewport
            }
            Phase.SELECT -> {
                if (page !is NearbyPage.ListPage) return false
                val prior = selection
                if (scrollWindow != snapshot.window || (prior != null && prior.window != snapshot.window)) {
                    resetVisit()
                    return true
                }
                bounds = prior?.bounds ?: page.userTargets.takeIf { it.isNotEmpty() }?.random(random)
                if (bounds == null || bounds !in page.userTargets) {
                    decision(snapshot.window, roundActionId, "USER_SELECTION", "NO_SAFE_CANDIDATE",
                        listDecision(page))
                    resetVisit()
                    return true
                }
                kind = NearbyActionKind.USER_TAP
            }
            Phase.PROFILE -> {
                if (page is NearbyPage.Recovery) {
                    bounds = page.target ?: return false
                    kind = NearbyActionKind.BACK
                } else {
                    if (page !is NearbyPage.Profile || page.selected) return false
                    if ((page.count ?: 0) > 5) {
                        bounds = page.tab ?: run {
                            decisionGap(snapshot.window, "DYNAMIC_TAB_NOT_CONFIRMED", fault = true)
                            return false
                        }
                        if (dynamicTarget == null) dynamicTarget = sampleTarget(requireNotNull(page.count))
                        kind = NearbyActionKind.DYNAMIC_TAB
                    } else {
                        bounds = null
                        kind = NearbyActionKind.BACK
                    }
                }
            }
            Phase.DYNAMIC -> {
                if (page is NearbyPage.Profile && !page.selected) {
                    // A terminal gesture receipt is not proof that its tab changed.
                    // Wait for the transition, then use the fresh owned profile to retry.
                    if (tabTransitionExpected && nowMs() < childDeadline) return false
                    tabTransitionExpected = false
                    phase = Phase.PROFILE
                    return true
                }
                if (page !is NearbyPage.Dynamic) return false
                observeDynamicProgress(snapshot.window, page)
                dynamicExit = when {
                    page.atBottom -> page.endReason ?: NearbyDynamicEndReason.LOADED_ALL
                    dynamicTarget?.let { sampledRows.size >= it } == true ->
                        NearbyDynamicEndReason.SAMPLE_TARGET_REACHED
                    stalledDynamicPage == page -> NearbyDynamicEndReason.SCROLL_END_CONFIRMED
                    else -> null
                }
                if (dynamicExit == null && page.progress?.loading == true) return false
                if (dynamicExit == null && page.progress?.complete == false) {
                    decisionGap(snapshot.window, "DYNAMIC_ROW_EVIDENCE_UNAVAILABLE", fault = true)
                    return false
                }
                bounds = if (dynamicExit == null) page.viewport else null
                kind = if (dynamicExit == null) NearbyActionKind.DYNAMIC_SCROLL else NearbyActionKind.BACK
            }
            Phase.VERIFY_DYNAMIC -> {
                phase = when (page) {
                    is NearbyPage.Dynamic -> Phase.DYNAMIC
                    is NearbyPage.Profile -> if (!page.selected) Phase.PROFILE else return false
                    else -> return false
                }
                return true
            }
            Phase.WAIT_RETURN -> {
                val source = returnedFrom ?: return false
                // A delayed/unknown Back must not be replayed on a different page.
                // Only the same owned source, with the original positive Back reason,
                // can be re-observed after the transition wait.
                if (nowMs() < childDeadline) return false
                if (source.recoverySource != null) {
                    if (page !is NearbyPage.Recovery || page.source != source.recoverySource ||
                        !ownsChild(snapshot)) return false
                } else if (source.dynamicExitReason != null || source.dynamicBottom) {
                    // Re-evaluate the same owned dynamic visit, including a changed end marker.
                    if (page !is NearbyPage.Dynamic) return false
                } else if (!source.copy(window = snapshot.window).matches(snapshot)) return false
                phase = if (source.dynamicExitReason != null || source.dynamicBottom) Phase.DYNAMIC else Phase.PROFILE
                return true
            }
            Phase.VERIFY_LIST -> return false
        }
        val action = NearbyAction("nearby-$generation-${++nextCommand}", generation, snapshot.window, kind, bounds,
            dynamicBottom = page is NearbyPage.Dynamic && page.atBottom,
            recoverySource = (page as? NearbyPage.Recovery)?.source,
            dynamicExitReason = dynamicExit,
            dynamicEvidence = (page as? NearbyPage.Dynamic)?.takeIf {
                kind == NearbyActionKind.DYNAMIC_SCROLL || dynamicExit == NearbyDynamicEndReason.SCROLL_END_CONFIRMED
            })
        if (!action.matches(snapshot)) return false
        if (kind == NearbyActionKind.USER_TAP) {
            selection = action
            transition = null
        }
        pending = action
        reportedDecisionGap = null
        if (kind == NearbyActionKind.LIST_SCROLL) {
            roundActionId = action.id
            record(BusinessCycleBoundary.NEARBY_STARTED, action)
        }
        if (kind != NearbyActionKind.LIST_SCROLL && kind != NearbyActionKind.DYNAMIC_SCROLL) {
            val detail = when (page) {
                is NearbyPage.ListPage -> listDecision(page)
                is NearbyPage.Profile -> "dynamicCount=${page.count ?: "UNKNOWN"};selected=${page.selected};" +
                    "sampleTarget=${dynamicTarget ?: "NONE"}"
                is NearbyPage.Dynamic -> "atBottom=${page.atBottom};endReason=${dynamicExit?.name ?: "NONE"};" +
                    "sampleTarget=${dynamicTarget ?: "UNKNOWN"};sampledRows=${sampledRows.size};" +
                    "noProgress=$noDynamicProgress"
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
            if (action.kind == NearbyActionKind.DYNAMIC_SCROLL) resetScrollProof()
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
            NearbyActionKind.DYNAMIC_TAB -> awaitDynamic()
            NearbyActionKind.DYNAMIC_SCROLL -> {
                if (fact == ActionDispatchFact.COMPLETED) completedDynamicScroll = action
                else {
                    resetScrollProof()
                    phase = Phase.VERIFY_DYNAMIC
                }
            }
            NearbyActionKind.BACK -> {
                returnedFrom = action
                childDeadline = nowMs() + TRANSITION_WAIT_MS
                phase = Phase.WAIT_RETURN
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

    fun diagnostics() = "NEARBY_${phase.name};pending=${pending?.kind?.name ?: "NONE"}"

    private companion object {
        const val TRANSITION_WAIT_MS = 12_000L
        const val DYNAMIC_NO_PROGRESS_PROBES = 3
    }
}
