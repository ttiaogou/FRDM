package com.freedom.features.nearbybrowse

import com.freedom.core.accessibility.api.ActionDispatchFact
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.events.SelfNavigationTransition
import com.freedom.core.logging.BusinessCycleBoundary
import com.freedom.core.logging.RunDiagnosticInput
import kotlin.random.Random
import com.freedom.core.accessibility.api.WindowRef

const val NEARBY_BROWSE_TASK = "NEARBY_BROWSE"

sealed interface NearbyPage {
    data class ListPage(val viewport: ScreenRect, val userTargets: List<ScreenRect>) : NearbyPage
    data class Profile(val count: Int?, val tab: ScreenRect?, val selected: Boolean) : NearbyPage
    data class Dynamic(val viewport: ScreenRect, val atBottom: Boolean) : NearbyPage
}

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
    val dynamicBottom: Boolean = false
) {
    fun matches(snapshot: NearbyObservation): Boolean {
        if (snapshot.window != window) return false
        val page = snapshot.page
        return when (kind) {
            NearbyActionKind.LIST_SCROLL -> page is NearbyPage.ListPage && page.viewport == bounds
            NearbyActionKind.USER_TAP -> page is NearbyPage.ListPage && bounds in page.userTargets
            NearbyActionKind.DYNAMIC_TAB -> page is NearbyPage.Profile && !page.selected &&
                page.count?.let { it > 5 } == true && page.tab == bounds
            NearbyActionKind.DYNAMIC_SCROLL -> page is NearbyPage.Dynamic && !page.atBottom && page.viewport == bounds
            NearbyActionKind.BACK -> if (dynamicBottom) page is NearbyPage.Dynamic && page.atBottom
                else page is NearbyPage.Profile && !page.selected && (page.count ?: 0) <= 5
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
    }

    fun interrupt(): NearbyAction? {
        val cancelled = pending
        pending = null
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

    fun attachNavigation(evidence: SelfNavigationTransition) {
        val source = pending?.takeIf { it.kind == NearbyActionKind.USER_TAP } ?: selectedFrom ?: return
        // Platform action ID and business command ID are distinct. The original
        // dispatch ledger, not a string convention or a matching rectangle, links them.
        if (run == source.run && transition == null && evidence.sourceCommandId == source.id &&
            source.window.windowId >= 0 && evidence.sourceWindowId == source.window.windowId &&
            evidence.sourcePageGeneration == source.window.generation &&
            evidence.targetPageGeneration > source.window.generation && evidence.targetWindowId >= 0 &&
            evidence.targetActivityClass.isNotBlank()
        ) transition = evidence
    }

    private fun matchesChild(snapshot: NearbyObservation): Boolean {
        val window = snapshot.window
        childWindow?.let {
            // A new generation of the already owned physical child window can
            // recover from an overlay/window event. Never adopt another window/activity.
            return it == window || (it.windowId >= 0 && it.packageName == window.packageName &&
                it.windowId == window.windowId && it.activityClass.isNotBlank() &&
                it.activityClass == window.activityClass && window.generation > it.generation)
        }
        val source = selectedFrom ?: return false
        if (window.packageName != source.window.packageName) return false
        return (!requireEntryNavigation && window == source.window) || transition?.let {
            it.sourceCommandId == source.id && it.sourceWindowId == source.window.windowId &&
                it.targetWindowId == window.windowId && it.targetPageGeneration <= window.generation &&
                it.targetActivityClass == window.activityClass
        } == true
    }

    fun ownsChild(snapshot: NearbyObservation): Boolean =
        run != null && phase in setOf(Phase.PROFILE, Phase.DYNAMIC, Phase.WAIT_RETURN, Phase.VERIFY_DYNAMIC) &&
            snapshot.page !is NearbyPage.ListPage && matchesChild(snapshot)

    fun observe(
        generation: Long, writeReady: Boolean,
        dispatch: (NearbyAction) -> Unit
    ): Boolean {
        if (run != generation || pending != null) return false
        val snapshot = port.observe() ?: return false
        if (run != generation) return false
        val page = snapshot.page
        if (page is NearbyPage.ListPage && phase !in setOf(Phase.LIST, Phase.SELECT)) {
            if (phase == Phase.PROFILE && childWindow == null && nowMs() <= childDeadline) return false
            if (phase == Phase.WAIT_RETURN) returnedFrom?.let {
                record(BusinessCycleBoundary.NEARBY_RETURN_CONFIRMED, it, snapshot.window)
            }
            resetVisit()
            return true
        }
        if (page !is NearbyPage.ListPage) {
            if (!ownsChild(snapshot)) return false
            childWindow = snapshot.window
            if (page is NearbyPage.Dynamic) tabTransitionExpected = false
        }
        if (!writeReady) return false
        val kind: NearbyActionKind
        val bounds: ScreenRect?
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
                    resetVisit()
                    return true
                }
                kind = NearbyActionKind.USER_TAP
            }
            Phase.PROFILE -> {
                if (page !is NearbyPage.Profile || page.selected) return false
                if ((page.count ?: 0) > 5) {
                    bounds = page.tab ?: return false
                    kind = NearbyActionKind.DYNAMIC_TAB
                } else {
                    bounds = null
                    kind = NearbyActionKind.BACK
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
                bounds = page.viewport.takeUnless { page.atBottom }
                kind = if (page.atBottom) NearbyActionKind.BACK else NearbyActionKind.DYNAMIC_SCROLL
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
                if (nowMs() < childDeadline ||
                    !source.copy(window = snapshot.window).matches(snapshot)) return false
                phase = if (source.dynamicBottom) Phase.DYNAMIC else Phase.PROFILE
                return true
            }
            Phase.VERIFY_LIST -> return false
        }
        val action = NearbyAction("nearby-$generation-${++nextCommand}", generation, snapshot.window, kind, bounds,
            dynamicBottom = page is NearbyPage.Dynamic && page.atBottom)
        if (!action.matches(snapshot)) return false
        if (kind == NearbyActionKind.USER_TAP) {
            selection = action
            transition = null
        }
        pending = action
        if (kind == NearbyActionKind.LIST_SCROLL) record(BusinessCycleBoundary.NEARBY_STARTED, action)
        dispatch(action)
        return true
    }

    fun settle(action: NearbyAction, fact: ActionDispatchFact): Boolean {
        if (run != action.run || pending != action || fact == ActionDispatchFact.ADMITTED) return false
        pending = null
        if (fact == ActionDispatchFact.NOT_DISPATCHED) {
            if (action.kind == NearbyActionKind.USER_TAP) transition = null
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
                if (fact != ActionDispatchFact.COMPLETED) phase = Phase.VERIFY_DYNAMIC
            }
            NearbyActionKind.BACK -> {
                returnedFrom = action
                childDeadline = nowMs() + TRANSITION_WAIT_MS
                phase = Phase.WAIT_RETURN
                record(if (action.dynamicBottom) BusinessCycleBoundary.NEARBY_DYNAMIC_BOTTOM
                    else BusinessCycleBoundary.NEARBY_DYNAMIC_SKIPPED, action)
                if (fact == ActionDispatchFact.COMPLETED || fact == ActionDispatchFact.PLATFORM_ACCEPTED)
                    record(BusinessCycleBoundary.NEARBY_BACK_ADMITTED, action)
            }
        }
        return true
    }

    private fun record(boundary: BusinessCycleBoundary, action: NearbyAction, window: WindowRef = action.window) {
        runCatching {
            onDiagnostic(boundary.input(NEARBY_BROWSE_TASK, NEARBY_BROWSE_TASK, action.run,
                "NearbyBrowseRuntime", action.kind.name).copy(
                actionId = action.id, windowId = window.windowId, windowGeneration = window.generation,
                pageGeneration = window.generation, packageName = window.packageName, activityClass = window.activityClass
            ))
        }
    }

    fun diagnostics() = "NEARBY_${phase.name};pending=${pending?.kind?.name ?: "NONE"}"

    private companion object {
        const val TRANSITION_WAIT_MS = 12_000L
    }
}
