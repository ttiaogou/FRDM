package com.freedom.features.nearbybrowse

import com.freedom.features.shared.personalvisit.NearbyAction
import com.freedom.features.shared.personalvisit.NearbyActionKind
import com.freedom.features.shared.personalvisit.NearbyDynamicEndReason
import com.freedom.features.shared.personalvisit.NearbyDynamicProgress
import com.freedom.features.shared.personalvisit.NearbyListDecision
import com.freedom.features.shared.personalvisit.NearbyObservation
import com.freedom.features.shared.personalvisit.NearbyPage
import com.freedom.features.shared.personalvisit.NearbyRecoverySource
import com.freedom.features.shared.personalvisit.PersonalDynamicVisit
import com.freedom.features.shared.personalvisit.PROFILE_TRANSITION_WAIT_MS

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

fun interface NearbyBrowsePort {
    /** Null denotes an incomplete, conflicting, stale or unavailable observation. */
    fun observe(): NearbyObservation?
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
