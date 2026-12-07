package com.freedom.features.accountbrowse

import com.freedom.core.accessibility.api.ActionDispatchFact
import com.freedom.core.accessibility.events.SelfNavigationTransition
import com.freedom.features.shared.personalvisit.NearbyAction
import com.freedom.features.shared.personalvisit.NearbyActionKind
import com.freedom.features.nearbybrowse.NearbyBrowseRuntime
import com.freedom.features.shared.personalvisit.PersonalDynamicVisit
import com.freedom.features.shared.personalvisit.NearbyObservation
import com.freedom.features.shared.personalvisit.NearbyPage
import com.freedom.features.shared.personalvisit.NearbyRecoverySource
import com.freedom.features.shared.personalvisit.NearbyDynamicEndReason
import com.freedom.features.shared.personalvisit.NearbyDynamicProgress
import com.freedom.features.accountbrowse.ports.BrowseContentEvidence

import com.freedom.features.accountbrowse.ports.BrowseContentCount

import com.freedom.features.accountbrowse.ports.BrowseContentRequest
import com.freedom.features.accountbrowse.ports.BrowseContentUnavailable
import com.freedom.features.accountbrowse.ports.ImageCommentOverlay
import com.freedom.core.accessibility.api.ScreenRect

import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.features.accountbrowse.ports.FeedCardAdmissionStage
import com.freedom.features.accountbrowse.ports.FeedSelectionResult
import com.freedom.core.logging.RunLogLevel
import com.freedom.features.accountbrowse.ports.ImageSequencePosition
import com.freedom.features.accountbrowse.ports.BrowsePageEvidence
import com.freedom.features.accountbrowse.ports.BrowsePageKind
import com.freedom.core.runtime.PageRuntimeLifecycle
import com.freedom.core.runtime.PageRuntimeSessionState
import com.freedom.core.runtime.RunMode
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.TaskScheduler
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import com.freedom.core.runtime.UiWriteAuthorization
import com.freedom.core.runtime.UiWriteScope
import com.freedom.features.recovery.RecoveryTransactionState
import com.freedom.features.recovery.UnifiedRecoveryTransactionManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assert.assertNotSame
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import com.freedom.core.accessibility.events.AccessibilityEventType
import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.accessibility.events.AccessibilitySourceSnapshot
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.features.accountbrowse.ports.ImageIndexReadResult
import com.freedom.features.accountbrowse.ports.ImageIndexUnavailableReason
import kotlin.random.Random
import com.freedom.features.accountbrowse.ports.AccountBrowseCheckpoint
import com.freedom.features.accountbrowse.ports.AccountBrowseCheckpointRepository
import com.freedom.features.recovery.RecoveryCheckpoint
import com.freedom.features.recovery.RecoveryScheduleRepository
import com.freedom.features.recovery.RecoveryScheduleSnapshot
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.accessibility.gesture.GestureExecutionResult
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.core.accessibility.gesture.GestureTerminalReceipt
import com.freedom.features.aireply.GoldenExternalWindowInterference

private class ManualTaskScheduler : TaskScheduler {
    data class Entry(
        val delayMillis: Long,
        val callback: () -> Unit,
        var cancelled: Boolean = false
    )

    val tasks = mutableListOf<Entry>()

    override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
        val entry = Entry(delayMillis, task)
        tasks += entry
        return ScheduledTask { entry.cancelled = true }
    }

    fun run(index: Int, evenIfCancelled: Boolean = false) {
        val entry = tasks[index]
        if (!entry.cancelled || evenIfCancelled) entry.callback()
    }
}

/** The single primary business entry for the browse/detail/return closure. */
class BrowseGoldenClosureTest {
    @Test
    fun nearbyRandomVisitAndReturnClosure() {
        val f = NearbyFixture()
        val first = f.step(NearbyActionKind.LIST_SCROLL)
        f.noAction()
        assertTrue(f.settle(first))
        assertFalse(f.settle(first))
        val tap = f.step(NearbyActionKind.USER_TAP)
        assertEquals(f.users[Random(17).nextInt(f.users.size)], tap.bounds)
        f.noAction()
        f.attachProfile(tap, 21)
        assertTrue(f.settle(tap))
        val tab = f.step(NearbyActionKind.DYNAMIC_TAB)
        assertTrue(f.settle(tab))
        repeat(12) {
            f.dynamic(false)
            assertTrue(f.settle(f.step(NearbyActionKind.DYNAMIC_SCROLL)))
        }
        f.dynamic(true)
        val back = f.step(NearbyActionKind.BACK)
        assertTrue(f.settle(back, ActionDispatchFact.PLATFORM_ACCEPTED))
        f.noAction()
        f.list()
        f.noAction()
        assertEquals(NearbyActionKind.LIST_SCROLL, f.step(NearbyActionKind.LIST_SCROLL).kind)
        assertEquals(1, f.actions.count { it.kind == NearbyActionKind.USER_TAP })
        val decisions = f.diagnostics.filter { it.eventType == "NEARBY_DECISION" }
        val chosen = decisions.single { it.actionId == tap.id && it.reason == "ACTION_SELECTION" }
        assertEquals(first.id, chosen.traceId)
        assertEquals(tap.window.generation, chosen.pageGeneration)
        assertTrue(chosen.message.contains("safeCandidates=2"))
        assertTrue(chosen.message.contains("target="))
        assertTrue(decisions.any { it.actionId == tap.id && it.reason == "NAVIGATION_ASSOCIATION" &&
            it.result == "MATCHED" && it.message.contains("platformAction=freedom-dispatch-") })
        assertTrue(decisions.any { it.actionId == tab.id && it.reason == "ACTION_SELECTION" &&
            it.message.contains("dynamicCount=21") })
        assertTrue(decisions.any { it.actionId == back.id && it.reason == "RETURN_DESTINATION" &&
            it.result == "LIST_CONFIRMED" })

        val empty = NearbyFixture()
        empty.settle(empty.step(NearbyActionKind.LIST_SCROLL))
        empty.list(emptyList())
        empty.noAction()
        assertTrue(empty.diagnostics.any { it.eventType == "NEARBY_DECISION" &&
            it.result == "NO_SAFE_CANDIDATE" && it.message.contains("safeCandidates=0") })
        empty.step(NearbyActionKind.LIST_SCROLL)
    }

    @Test
    fun nearbyReturnAdmissionIsNotExecutionOrDestination() {
        for (count in listOf(4, 21)) {
            val f = NearbyFixture()
            f.settle(f.step(NearbyActionKind.LIST_SCROLL))
            val tap = f.step(NearbyActionKind.USER_TAP)
            f.settle(tap)
            f.attachProfile(tap, count)
            if (count > 5) {
                f.settle(f.step(NearbyActionKind.DYNAMIC_TAB))
                f.dynamic(true)
            }
            val back = f.step(NearbyActionKind.BACK)
            val before = f.diagnostics.size
            assertFalse(f.settle(back, ActionDispatchFact.ADMITTED))
            assertEquals(back, f.runtime.pendingAction())
            assertEquals(before, f.diagnostics.size)
            f.noAction()
            assertTrue(f.settle(back, ActionDispatchFact.COMPLETED))
            assertFalse(f.settle(back, ActionDispatchFact.COMPLETED))
            assertEquals(1, f.diagnostics.count { it.result == "NEARBY_BACK_ADMITTED" })
            assertEquals(0, f.diagnostics.count { it.result == "NEARBY_RETURN_CONFIRMED" })
            f.noAction()
            f.list()
            f.noAction()
            assertEquals(1, f.diagnostics.count { it.result == "NEARBY_RETURN_CONFIRMED" })
            assertEquals(1, f.actions.count { it.kind == NearbyActionKind.BACK })
            val nextScroll = f.step(NearbyActionKind.LIST_SCROLL)
            if (count <= 5) {
                // A new round must select from the new viewport, not the previous visit.
                val nextTarget = ScreenRect(170, 600, 490, 710)
                f.list(listOf(nextTarget))
                assertTrue(f.settle(nextScroll))
                val nextTap = f.step(NearbyActionKind.USER_TAP)
                assertEquals(nextTarget, nextTap.bounds)
                assertTrue(nextTap.id != tap.id)
                assertTrue(f.settle(nextTap))
                f.attachProfile(nextTap, 55)
                assertTrue(f.settle(f.step(NearbyActionKind.DYNAMIC_TAB)))
                f.dynamic(false)
                val uncertain = f.step(NearbyActionKind.DYNAMIC_SCROLL)
                assertTrue(f.settle(uncertain, ActionDispatchFact.UNKNOWN))
                f.noAction()
                val resumed = f.step(NearbyActionKind.DYNAMIC_SCROLL)
                assertTrue(resumed.id != uncertain.id)
                assertEquals(f.child, resumed.window)
                assertTrue(f.settle(resumed))
                f.step(NearbyActionKind.DYNAMIC_SCROLL)
            }
        }
    }

    @Test
    fun personalDynamicVisitExecutesWithoutNearbyListAndIsolatesVisitProgress() {
        var now = 100L
        val window = WindowRef("com.immomo.momo", "Profile", 2L, 14)
        val viewport = ScreenRect(0, 100, 700, 1400)
        val first = PersonalDynamicVisit(8L, { now }, Random(17))
        val second = PersonalDynamicVisit(9L, { now }, Random(17))
        var sequence = 0
        fun action(visit: PersonalDynamicVisit, page: NearbyPage, kind: NearbyActionKind): NearbyAction {
            val snapshot = NearbyObservation(window, page)
            visit.observeOwnedSurface(page)
            val step = visit.advanceOwned(snapshot) { "visit-${++sequence}" }
            assertTrue(step is PersonalDynamicVisit.Step.Dispatch)
            return (step as PersonalDynamicVisit.Step.Dispatch).action.also {
                assertEquals(kind, it.kind)
                assertTrue(it.matches(snapshot))
            }
        }
        val tab = action(first, NearbyPage.Profile(6, viewport, false), NearbyActionKind.DYNAMIC_TAB)
        assertEquals(6, first.dynamicTarget)
        val skip = action(second, NearbyPage.Profile(null, null, false), NearbyActionKind.BACK)
        assertNull(second.dynamicTarget)
        assertFalse(second.settleOwned(tab, ActionDispatchFact.COMPLETED))
        assertFalse(first.settleOwned(tab, ActionDispatchFact.ADMITTED))
        assertEquals(PersonalDynamicVisit.Stage.PROFILE, first.stage)
        assertTrue(first.settleOwned(tab, ActionDispatchFact.COMPLETED))
        assertTrue(second.settleOwned(skip, ActionDispatchFact.UNKNOWN))
        assertEquals(PersonalDynamicVisit.Stage.WAIT_RETURN, second.stage)
        assertEquals(skip, second.returnedFrom)
        assertEquals(PersonalDynamicVisit.Step.Waiting,
            second.advanceOwned(NearbyObservation(window, NearbyPage.Profile(null, null, false))) {
                error("a return receipt cannot immediately create another command")
            })
        fun rows(count: Int) = NearbyPage.Dynamic(viewport, false, progress = NearbyDynamicProgress(
            (0 until count).associateWith { index ->
                ScreenRect(0, 100 + index * 100, 700, 200 + index * 100)
            }, 6, canScrollForward = true, loading = false, complete = true))
        val scroll = action(first, rows(5), NearbyActionKind.DYNAMIC_SCROLL)
        assertEquals(5, first.sampledRowCount)
        assertEquals(0, second.sampledRowCount)
        assertTrue(first.settleOwned(scroll, ActionDispatchFact.COMPLETED))
        val back = action(first, rows(6), NearbyActionKind.BACK)
        assertEquals(NearbyDynamicEndReason.SAMPLE_TARGET_REACHED, back.dynamicExitReason)
        assertFalse(back.dynamicBottom)
        assertTrue(first.settleOwned(back, ActionDispatchFact.COMPLETED))
        assertEquals(PersonalDynamicVisit.Stage.WAIT_RETURN, first.stage)
        assertEquals(back, first.returnedFrom)
        assertEquals(skip, second.returnedFrom)
        now += 12_001L
        assertEquals(PersonalDynamicVisit.Step.Waiting,
            first.advanceOwned(NearbyObservation(window, NearbyPage.Profile(6, viewport, false))) {
                error("a dynamic return must not replay on a different source")
            })
        val fresh = PersonalDynamicVisit(8L, { now }, Random(17))
        assertNull(fresh.dynamicTarget)
        assertEquals(0, fresh.sampledRowCount)
        assertNull(fresh.returnedFrom)
        assertEquals(PersonalDynamicVisit.Stage.PROFILE, fresh.stage)
    }

    @Test
    fun personalDynamicReturnToOriginalProfileUsesForwardExitNotAnotherTab() {
        val window = WindowRef("com.immomo.momo", "Profile", 2L, 14)
        val viewport = ScreenRect(0, 100, 700, 1400)
        val profile = NearbyObservation(window, NearbyPage.Profile(6, viewport, false))
        val dynamic = NearbyObservation(window, NearbyPage.Dynamic(viewport, true))
        for (fact in listOf(ActionDispatchFact.COMPLETED, ActionDispatchFact.UNKNOWN)) {
            val visit = PersonalDynamicVisit(8L, { 100L }, Random(17))
            val tab = (visit.advanceOwned(profile) { "tab" } as PersonalDynamicVisit.Step.Dispatch).action
            assertTrue(visit.settleOwned(tab, ActionDispatchFact.COMPLETED))
            val back = (visit.advanceOwned(dynamic) { "dynamic-back" } as PersonalDynamicVisit.Step.Dispatch).action
            assertTrue(visit.settleOwned(back, fact))
            assertFalse(visit.confirmIntermediateProfileReturn(profile.copy(window = window.copy(windowId = 15))))
            if (fact == ActionDispatchFact.UNKNOWN) {
                assertFalse(visit.confirmIntermediateProfileReturn(profile))
                assertEquals(PersonalDynamicVisit.Stage.WAIT_RETURN, visit.stage)
            } else {
                assertTrue(visit.confirmIntermediateProfileReturn(profile))
                val exit = (visit.advanceOwned(profile) { "profile-exit" } as PersonalDynamicVisit.Step.Dispatch).action
                assertEquals(NearbyActionKind.BACK, exit.kind)
                assertTrue(exit.profileExitAfterDynamic)
                assertTrue(exit.matches(profile))
                assertFalse(exit.copy(profileExitAfterDynamic = false).matches(profile))
                assertFalse(exit.matches(dynamic))
            }
        }
    }

    @Test
    fun nearbyThresholdAndFooterAreExact() {
        for (count in listOf(null, 0, 4, 5, 6, 21)) {
            val f = NearbyFixture()
            f.settle(f.step(NearbyActionKind.LIST_SCROLL))
            val tap = f.step(NearbyActionKind.USER_TAP)
            f.settle(tap)
            f.page = null
            f.noAction()
            f.attachProfile(tap, count)
            f.noAction(ready = false)
            val decision = f.step(if ((count ?: 0) > 5) NearbyActionKind.DYNAMIC_TAB else NearbyActionKind.BACK)
            assertEquals(f.child, decision.window)
            if ((count ?: 0) > 5) {
                f.settle(decision)
                f.dynamic(false)
                f.settle(f.step(NearbyActionKind.DYNAMIC_SCROLL))
                f.dynamic(true)
                f.step(NearbyActionKind.BACK)
            } else {
                assertTrue(f.actions.none { it.kind == NearbyActionKind.DYNAMIC_TAB })
            }
        }
    }

    @Test
    fun nearbyWriteAndReturnRemainBoundToCurrentRound() {
        val f = NearbyFixture()
        val initial = f.step(NearbyActionKind.LIST_SCROLL)
        f.noAction()
        f.settle(initial, ActionDispatchFact.UNKNOWN)
        f.noAction()
        assertTrue(initial.id != f.step(NearbyActionKind.LIST_SCROLL).id)
        val newScroll = f.actions.last()
        f.settle(newScroll)
        val tap = f.step(NearbyActionKind.USER_TAP)
        f.settle(tap)
        f.noAction() // A still-visible source does not issue another click while navigation is settling.
        f.page = NearbyObservation(f.child, NearbyPage.Profile(4, f.viewport, false))
        f.noAction() // Same package and a real tab cannot inherit a different window on their own.
        f.attachProfile(tap, 4)
        assertTrue(f.runtime.ownsChild(requireNotNull(f.page)))
        val back = f.step(NearbyActionKind.BACK)
        f.settle(back, ActionDispatchFact.UNKNOWN)
        repeat(3) { f.noAction() }
        f.page = null
        f.noAction()
        f.list()
        f.noAction()
        val stale = f.step(NearbyActionKind.LIST_SCROLL)
        f.runtime.stop()
        assertFalse(f.settle(stale))
        f.noAction()
        f.generation++
        f.runtime.start(f.generation)
        assertFalse(f.settle(stale))
        val fresh = f.step(NearbyActionKind.LIST_SCROLL)
        assertEquals(fresh, f.runtime.interrupt())
        assertFalse(f.settle(fresh))
        f.noAction(ready = false)
        assertTrue(f.actions.none { it.kind == NearbyActionKind.DYNAMIC_TAB })
    }

    @Test
    fun nearbyUnknownEntryAndTabRecoverFromFreshOwnedPage() {
        val f = NearbyFixture()
        f.settle(f.step(NearbyActionKind.LIST_SCROLL))
        val tap = f.step(NearbyActionKind.USER_TAP)
        f.settle(tap, ActionDispatchFact.UNKNOWN)
        f.noAction()
        f.page = NearbyObservation(f.child, NearbyPage.Profile(21, f.viewport, false))
        f.noAction() // An unrelated window is not an entry receipt.
        val navigation = f.navigation(tap)
        val recoveredProfile = f.child.copy(generation = f.child.generation + 1)
        f.page = NearbyObservation(recoveredProfile, NearbyPage.Profile(296, f.viewport, false))
        f.runtime.attachNavigation(navigation.copy(sourceCommandId = "old-command"))
        f.noAction()
        f.runtime.attachNavigation(navigation.copy(sourceWindowId = tap.window.windowId + 1))
        f.noAction()
        f.runtime.attachNavigation(navigation.copy(sourceCommandId = null))
        f.noAction()
        f.runtime.attachNavigation(navigation)
        f.page = null // Overlay temporarily hides the first target observation.
        f.noAction()
        f.page = NearbyObservation(recoveredProfile.copy(windowId = recoveredProfile.windowId + 1),
            NearbyPage.Profile(296, f.viewport, false))
        f.noAction()
        f.page = NearbyObservation(recoveredProfile.copy(generation = f.child.generation - 1),
            NearbyPage.Profile(296, f.viewport, false))
        f.noAction()
        f.page = NearbyObservation(recoveredProfile, NearbyPage.Profile(296, f.viewport, false))
        f.noAction(ready = false)
        val tab = f.step(NearbyActionKind.DYNAMIC_TAB)
        assertEquals(recoveredProfile, tab.window)
        f.settle(tab, ActionDispatchFact.UNKNOWN)
        f.noAction()
        f.now += 12_001L
        f.noAction()
        val retriedTab = f.step(NearbyActionKind.DYNAMIC_TAB)
        assertTrue(tab.id != retriedTab.id)
        f.settle(retriedTab, ActionDispatchFact.UNKNOWN)
        val changed = f.child.copy(generation = f.child.generation + 1)
        f.page = NearbyObservation(changed, NearbyPage.Dynamic(f.viewport, false))
        val scroll = f.step(NearbyActionKind.DYNAMIC_SCROLL)
        assertEquals(changed, scroll.window)
        assertEquals(1, f.actions.count { it.kind == NearbyActionKind.USER_TAP })
        f.settle(scroll)
        f.page = NearbyObservation(changed, NearbyPage.Dynamic(f.viewport, true))
        val back = f.step(NearbyActionKind.BACK)
        f.settle(back, ActionDispatchFact.PLATFORM_ACCEPTED)
        f.list()
        f.noAction()
        f.step(NearbyActionKind.LIST_SCROLL)
    }

    @Test
    fun nearbyIntermediateWindowCannotOwnProfileUntilExactDestinationReceiptThenUnknownCountReturns() {
        val f = NearbyFixture()
        f.settle(f.step(NearbyActionKind.LIST_SCROLL))
        val tap = f.step(NearbyActionKind.USER_TAP)
        f.settle(tap)
        val intermediate = f.navigation(tap).copy(targetActivityClass = "dialog.h",
            targetWindowId = 792, intermediateWindow = true)
        f.runtime.attachNavigation(intermediate)
        val real = f.child.copy(activityClass = "", windowId = 791)
        val snapshot = NearbyObservation(real, NearbyPage.Profile(null, null, false),
            returnBounds = ScreenRect(30, 60, 100, 130))
        f.page = snapshot
        f.noAction()
        assertFalse(f.runtime.ownsChild(snapshot))
        assertFalse(f.runtime.ownsRecoveryWindow(real))
        val destination = intermediate.copy(targetActivityClass = "", targetWindowId = 791,
            intermediateWindow = false, observedDestination = true)
        var wakeups = 0
        val before = f.actions.size
        f.runtime.observe(f.generation, false, f.actions::add,
            confirmIntermediateDestination = { _, _ -> destination.copy(sourceCommandId = "foreign") },
            onIntermediateDestinationConfirmed = { wakeups++ })
        assertFalse(f.runtime.ownsChild(snapshot))
        assertEquals(0, wakeups)
        f.runtime.observe(f.generation, false, f.actions::add,
            confirmIntermediateDestination = { ticket, observed ->
                assertEquals(intermediate, ticket)
                assertEquals(snapshot, observed)
                destination
            }, onIntermediateDestinationConfirmed = { wakeups++ })
        assertEquals(before, f.actions.size)
        assertEquals(1, wakeups)
        assertTrue(f.runtime.ownsChild(snapshot))
        assertFalse(f.runtime.ownsChild(snapshot.copy(window = real.copy(windowId = 793))))
        assertFalse(f.runtime.ownsChild(snapshot.copy(window = real.copy(generation = real.generation + 1))))
        assertFalse(f.runtime.ownsRecoveryWindow(real))
        val back = f.step(NearbyActionKind.BACK)
        assertEquals(real, back.window)
        f.settle(back)
        f.list()
        f.noAction()
        f.step(NearbyActionKind.LIST_SCROLL)
        assertEquals(1, f.actions.count { it.kind == NearbyActionKind.USER_TAP })
        assertEquals(1, f.actions.count { it.kind == NearbyActionKind.BACK })
        assertEquals(0, f.actions.count { it.kind == NearbyActionKind.DYNAMIC_TAB })
    }

    @Test
    fun nearbyTouchAndWindowChangeKeepOnlyTheOwnedVisit() {
        val f = NearbyFixture()
        f.settle(f.step(NearbyActionKind.LIST_SCROLL))
        val tap = f.step(NearbyActionKind.USER_TAP)
        f.attachProfile(tap, 21)
        f.settle(tap)
        f.settle(f.step(NearbyActionKind.DYNAMIC_TAB))
        f.dynamic(false)
        val inFlight = f.step(NearbyActionKind.DYNAMIC_SCROLL)
        assertEquals(inFlight, f.runtime.interrupt())
        assertFalse(f.settle(inFlight))
        f.page = NearbyObservation(f.child.copy(windowId = f.child.windowId + 1,
            generation = f.child.generation + 1), NearbyPage.Dynamic(f.viewport, false))
        f.noAction()
        val recovered = f.child.copy(generation = f.child.generation + 2)
        f.page = NearbyObservation(recovered, NearbyPage.Dynamic(f.viewport, false))
        f.noAction(ready = false)
        f.noAction()
        val resumed = f.step(NearbyActionKind.DYNAMIC_SCROLL)
        assertEquals(recovered, resumed.window)
        f.settle(resumed)
        f.page = NearbyObservation(recovered, NearbyPage.Dynamic(f.viewport, true))
        val back = f.step(NearbyActionKind.BACK)
        f.settle(back, ActionDispatchFact.UNKNOWN)
        f.noAction()
        f.now += 12_001L
        f.noAction()
        val newBack = f.step(NearbyActionKind.BACK)
        assertTrue(newBack.id != back.id)
        f.settle(newBack, ActionDispatchFact.PLATFORM_ACCEPTED)
        f.list()
        f.noAction()
        f.step(NearbyActionKind.LIST_SCROLL)

        val manual = NearbyFixture()
        manual.settle(manual.step(NearbyActionKind.LIST_SCROLL))
        val cancelled = manual.step(NearbyActionKind.USER_TAP)
        assertEquals(cancelled, manual.runtime.interrupt())
        assertFalse(manual.settle(cancelled))
        manual.page = NearbyObservation(cancelled.window, NearbyPage.Profile(21, manual.viewport, false))
        manual.noAction() // A manual entry without an attached action cannot inherit ownership.
    }

    @Test
    fun nearbyPersonalVisitAcceptsSameWindowNewActivityOnlyThroughItsOwnNavigation() {
        val f = NearbyFixture()
        f.settle(f.step(NearbyActionKind.LIST_SCROLL))
        val tap = f.step(NearbyActionKind.USER_TAP)
        f.attachProfile(tap, 6)
        f.settle(tap)
        val tab = f.step(NearbyActionKind.DYNAMIC_TAB)
        val target = f.child.copy(activityClass = "PersonalDynamic", generation = f.child.generation + 1)
        val dynamic = NearbyObservation(target, NearbyPage.Dynamic(f.viewport, false))
        val entered = SelfNavigationTransition("tab-physical", tab.window.generation, target.activityClass,
            target.generation, target.windowId, f.now, sourceCommandId = tab.id, sourceWindowId = tab.window.windowId)
        f.runtime.attachNavigation(entered.copy(sourceCommandId = "unrelated"))
        assertFalse(f.runtime.ownsChild(dynamic))
        f.runtime.attachNavigation(entered)
        assertFalse(f.runtime.ownsChild(dynamic))
        assertTrue(f.settle(tab))
        assertTrue(f.runtime.ownsChild(dynamic))
        assertFalse(f.runtime.ownsChild(dynamic.copy(window = target.copy(generation = target.generation + 1))))
        assertFalse(f.runtime.ownsChild(dynamic.copy(window = target.copy(windowId = target.windowId + 1))))
        assertFalse(f.runtime.ownsChild(dynamic.copy(page = NearbyPage.Profile(6, f.viewport, false))))
        f.page = dynamic
        f.noAction(ready = false)
        val scroll = f.step(NearbyActionKind.DYNAMIC_SCROLL)
        assertEquals(target, scroll.window)
        assertTrue(f.settle(scroll))
        f.page = dynamic.copy(page = NearbyPage.Dynamic(f.viewport, true))
        val back = f.step(NearbyActionKind.BACK)
        assertTrue(f.settle(back))
        val restored = f.child.copy(generation = target.generation + 1)
        val profile = NearbyObservation(restored, NearbyPage.Profile(6, f.viewport, false))
        assertFalse(f.runtime.ownsChild(profile))
        f.runtime.attachNavigation(SelfNavigationTransition("back-physical", target.generation, restored.activityClass,
            restored.generation, restored.windowId, f.now, sourceCommandId = back.id, sourceWindowId = target.windowId))
        assertTrue(f.runtime.ownsChild(profile))
        f.page = profile
        f.noAction() // intermediate arrival, not the final list return
        val exit = f.step(NearbyActionKind.BACK)
        assertTrue(exit.profileExitAfterDynamic)
        assertEquals(restored, exit.window)
        assertTrue(f.settle(exit))
        f.list()
        f.noAction()
        f.step(NearbyActionKind.LIST_SCROLL)
    }

    @Test
    fun nearbyPersonalVisitRejectsConflictingOrUncompletedCrossActivityNavigation() {
        for (failure in listOf("UNKNOWN", "NOT_DISPATCHED", "INTERMEDIATE", "WRONG_SOURCE",
                "WRONG_WINDOW", "WRONG_GENERATION", "CONFLICT", "TOUCH")) {
            val f = NearbyFixture()
            f.settle(f.step(NearbyActionKind.LIST_SCROLL))
            val tap = f.step(NearbyActionKind.USER_TAP)
            f.attachProfile(tap, 6)
            f.settle(tap)
            val tab = f.step(NearbyActionKind.DYNAMIC_TAB)
            val target = f.child.copy(activityClass = "PersonalDynamic", generation = f.child.generation + 1)
            val dynamic = NearbyObservation(target, NearbyPage.Dynamic(f.viewport, false))
            val proof = SelfNavigationTransition("physical-tab", tab.window.generation, target.activityClass,
                target.generation, target.windowId, f.now, sourceCommandId = tab.id, sourceWindowId = tab.window.windowId)
            val supplied = when (failure) {
                "INTERMEDIATE" -> proof.copy(intermediateWindow = true)
                "WRONG_SOURCE" -> proof.copy(sourceWindowId = tab.window.windowId + 1)
                "WRONG_WINDOW" -> proof.copy(targetWindowId = target.windowId + 1)
                "WRONG_GENERATION" -> proof.copy(sourcePageGeneration = tab.window.generation - 1)
                else -> proof
            }
            f.runtime.attachNavigation(supplied)
            if (failure == "CONFLICT") f.runtime.attachNavigation(proof.copy(targetActivityClass = "Unrelated"))
            if (failure == "TOUCH") {
                assertEquals(tab, f.runtime.interrupt())
                assertFalse(f.settle(tab))
            } else {
                assertTrue(f.settle(tab, when (failure) {
                    "UNKNOWN" -> ActionDispatchFact.UNKNOWN
                    "NOT_DISPATCHED" -> ActionDispatchFact.NOT_DISPATCHED
                    else -> ActionDispatchFact.COMPLETED
                }))
            }
            assertFalse(f.runtime.ownsChild(dynamic))
            f.page = dynamic
            f.noAction()
        }
    }

    @Test
    fun nearbyUnexpectedEntryReturnsOnlyThroughVerifiedOwnedComponent() {
        val f = NearbyFixture()
        f.settle(f.step(NearbyActionKind.LIST_SCROLL))
        val tap = f.step(NearbyActionKind.USER_TAP)
        f.settle(tap)
        val unexpected = f.child.copy(activityClass = "UnexpectedVideo")
        val exit = ScreenRect(20, 40, 100, 100)
        val observation = NearbyObservation(unexpected,
            NearbyPage.Recovery(NearbyRecoverySource.VIDEO, exit), exit)
        f.page = observation
        f.noAction()
        assertFalse(f.runtime.ownsChild(observation))
        f.runtime.attachNavigation(f.navigation(tap).copy(targetActivityClass = unexpected.activityClass))
        f.page = observation.copy(window = unexpected.copy(windowId = unexpected.windowId + 1))
        f.noAction()
        f.page = NearbyObservation(unexpected, NearbyPage.Recovery(null, null))
        f.noAction()
        f.noAction()
        assertEquals(1, f.diagnostics.count { it.eventType == "NEARBY_RECOVERY_RETURN_UNAVAILABLE" })
        assertFalse(f.runtime.ownsChild(requireNotNull(f.page)))
        f.page = observation
        assertTrue(f.runtime.ownsChild(observation))
        f.noAction(ready = false)
        val back = f.step(NearbyActionKind.BACK)
        assertEquals(NearbyRecoverySource.VIDEO, back.recoverySource)
        assertTrue(back.matches(observation))
        assertFalse(back.matches(observation.copy(returnBounds = null)))
        assertFalse(back.matches(observation.copy(page = NearbyPage.Recovery(NearbyRecoverySource.IMAGE, exit))))
        assertFalse(back.matches(observation.copy(window = unexpected.copy(generation = unexpected.generation + 1))))
        f.settle(back, ActionDispatchFact.NOT_DISPATCHED)
        val movedExit = exit.copy(left = 25)
        f.page = observation.copy(page = NearbyPage.Recovery(NearbyRecoverySource.VIDEO, movedExit), returnBounds = movedExit)
        val retry = f.step(NearbyActionKind.BACK)
        assertEquals(movedExit, retry.bounds)
        assertTrue(retry.id != back.id)
        assertFalse(f.settle(back))
        f.settle(retry, ActionDispatchFact.UNKNOWN)
        f.noAction()
        f.now += 12_001L
        f.noAction()
        val finalBack = f.step(NearbyActionKind.BACK)
        f.settle(finalBack)
        f.noAction()
        f.list()
        f.noAction()
        assertFalse(f.diagnostics.any { it.result in setOf("NEARBY_DYNAMIC_SKIPPED",
            "NEARBY_DYNAMIC_BOTTOM", "NEARBY_BACK_ADMITTED", "NEARBY_RETURN_CONFIRMED") })
        f.step(NearbyActionKind.LIST_SCROLL)
        assertFalse(f.runtime.ownsRecoveryWindow(unexpected))
    }

    // Same golden entry: a visit's budget is fixed, counts only observed distinct rows,
    // survives a deferred/unknown swipe, and returns without forging a bottom marker.
    @Test
    fun nearbySampleBudgetAndScrollEndRemainDistinctFromNaturalBottom() {
        for (count in listOf(6, 10, 11, 20, 30, 31, 50, 100, 1000)) {
            val f = NearbyFixture()
            f.settle(f.step(NearbyActionKind.LIST_SCROLL))
            val tap = f.step(NearbyActionKind.USER_TAP)
            f.attachProfile(tap, count)
            f.settle(tap)
            val tab = f.step(NearbyActionKind.DYNAMIC_TAB)
            val target = f.diagnostics.last { it.reason == "ACTION_SELECTION" && it.result == "DYNAMIC_TAB" }
                .message.substringAfter("sampleTarget=").substringBefore(";").toInt()
            when (count) {
                in 6..10 -> assertEquals(count, target)
                in 11..30 -> assertTrue(target in 10..minOf(20, count))
                else -> assertTrue(target in 20..minOf(50, count))
            }
            f.settle(tab)
            f.dynamicRows(listOf(0), count)
            f.settle(f.step(NearbyActionKind.DYNAMIC_SCROLL))
            // A repeated row, including after an unknown gesture, consumes no budget.
            f.settle(f.step(NearbyActionKind.DYNAMIC_SCROLL), ActionDispatchFact.UNKNOWN)
            f.noAction()
            for (index in 1 until target) {
                f.dynamicRows(listOf(index - 1, index), count)
                val action = f.step(if (index == target - 1) NearbyActionKind.BACK else NearbyActionKind.DYNAMIC_SCROLL)
                if (index == target - 1) {
                    assertEquals(NearbyDynamicEndReason.SAMPLE_TARGET_REACHED, action.dynamicExitReason)
                    assertFalse(action.dynamicBottom)
                    assertTrue(action.matches(requireNotNull(f.page)))
                    assertFalse(action.matches(requireNotNull(f.page).copy(window = f.child.copy(windowId = 99))))
                    assertTrue(f.settle(action))
                } else f.settle(action)
            }
            assertTrue(f.diagnostics.any { it.result == "NEARBY_DYNAMIC_SAMPLE_COMPLETED" })
            assertFalse(f.diagnostics.any { it.result == "NEARBY_DYNAMIC_BOTTOM" })
            f.list()
            f.noAction()
            assertTrue(f.diagnostics.any { it.result == "NEARBY_RETURN_CONFIRMED" })
            f.step(NearbyActionKind.LIST_SCROLL)
        }

        val f = NearbyFixture()
        f.settle(f.step(NearbyActionKind.LIST_SCROLL))
        val tap = f.step(NearbyActionKind.USER_TAP)
        f.attachProfile(tap, 100)
        f.settle(tap)
        f.settle(f.step(NearbyActionKind.DYNAMIC_TAB))
        f.dynamicRows(listOf(0), 2, forward = false)
        f.settle(f.step(NearbyActionKind.DYNAMIC_SCROLL))
        f.settle(f.step(NearbyActionKind.DYNAMIC_SCROLL))
        f.dynamicRows(listOf(0), 2, forward = false, loading = true)
        f.noAction()
        f.dynamicRows(listOf(0), 2, forward = false)
        repeat(3) { f.settle(f.step(NearbyActionKind.DYNAMIC_SCROLL)) }
        val back = f.step(NearbyActionKind.BACK)
        assertEquals(NearbyDynamicEndReason.SCROLL_END_CONFIRMED, back.dynamicExitReason)
        assertFalse(back.dynamicBottom)
        assertTrue(back.matches(requireNotNull(f.page)))
        f.dynamicRows(listOf(1), 2, forward = true)
        assertFalse(back.matches(requireNotNull(f.page)))
        f.settle(back, ActionDispatchFact.NOT_DISPATCHED)
        f.settle(f.step(NearbyActionKind.DYNAMIC_SCROLL))
        f.page = NearbyObservation(f.child, NearbyPage.Dynamic(f.viewport, true,
            NearbyDynamicEndReason.MUTUAL_FOLLOW_REQUIRED))
        val natural = f.step(NearbyActionKind.BACK)
        assertTrue(natural.dynamicBottom)
        assertEquals(NearbyDynamicEndReason.MUTUAL_FOLLOW_REQUIRED, natural.dynamicExitReason)
        f.settle(natural)
        f.list()
        f.noAction()
        assertTrue(f.diagnostics.any { it.result == "NEARBY_DYNAMIC_BOTTOM" })
        assertFalse(f.diagnostics.any { it.result == "NEARBY_DYNAMIC_SCROLL_END" })

        val sampledTargets = mutableSetOf<Int>()
        repeat(12) { seed ->
            val next = NearbyFixture(seed)
            next.settle(next.step(NearbyActionKind.LIST_SCROLL))
            val selected = next.step(NearbyActionKind.USER_TAP)
            next.attachProfile(selected, 1000)
            next.settle(selected)
            val firstTab = next.step(NearbyActionKind.DYNAMIC_TAB)
            val target = next.diagnostics.last { it.reason == "ACTION_SELECTION" && it.result == "DYNAMIC_TAB" }
                .message.substringAfter("sampleTarget=").substringBefore(";").toInt()
            sampledTargets.add(target)
            next.settle(firstTab, ActionDispatchFact.UNKNOWN)
            next.now += 12_001L
            next.noAction()
            next.settle(next.step(NearbyActionKind.DYNAMIC_TAB))
            assertEquals(target, next.diagnostics.last { it.reason == "ACTION_SELECTION" && it.result == "DYNAMIC_TAB" }
                .message.substringAfter("sampleTarget=").substringBefore(";").toInt())
        }
        assertTrue(sampledTargets.size > 1)

        val edge = NearbyFixture()
        edge.settle(edge.step(NearbyActionKind.LIST_SCROLL))
        val edgeTap = edge.step(NearbyActionKind.USER_TAP)
        edge.attachProfile(edgeTap, 100)
        edge.settle(edgeTap)
        edge.settle(edge.step(NearbyActionKind.DYNAMIC_TAB))
        // Missing forward capability in the middle of a loaded collection is
        // not an end, even after three physically completed swipes.
        edge.dynamicRows(listOf(0), 100, forward = false)
        repeat(4) { edge.settle(edge.step(NearbyActionKind.DYNAMIC_SCROLL)) }
        edge.dynamicRows(listOf(98), 100, forward = false)
        repeat(3) { edge.settle(edge.step(NearbyActionKind.DYNAMIC_SCROLL)) }
        val edgeBack = edge.step(NearbyActionKind.BACK)
        assertEquals(NearbyDynamicEndReason.SCROLL_END_CONFIRMED, edgeBack.dynamicExitReason)
        edge.settle(edgeBack)
        edge.list()
        edge.noAction()
        assertTrue(edge.diagnostics.any { it.result == "NEARBY_DYNAMIC_SCROLL_END" })
        assertTrue(edge.diagnostics.any { it.result == "NEARBY_RETURN_CONFIRMED" })
        assertFalse(edge.diagnostics.any { it.result == "NEARBY_DYNAMIC_BOTTOM" })
    }

    private class NearbyFixture(seed: Int = 17) {
        val viewport = ScreenRect(0, 100, 700, 1400)
        val users = listOf(ScreenRect(120, 200, 420, 310), ScreenRect(150, 400, 460, 510))
        private val source = WindowRef("com.immomo.momo", "Main", 1L, 13)
        val child = source.copy(activityClass = "Profile", generation = 2L, windowId = 14)
        var generation = 8L
        var page: NearbyObservation? = NearbyObservation(source, NearbyPage.ListPage(viewport, users))
        var now = 100L
        val diagnostics = mutableListOf<RunDiagnosticInput>()
        val runtime = NearbyBrowseRuntime({ page }, { now }, Random(seed), diagnostics::add)
        val actions = mutableListOf<NearbyAction>()
        init { runtime.start(generation) }

        fun list(targets: List<ScreenRect> = users) {
            page = NearbyObservation(source, NearbyPage.ListPage(viewport, targets))
        }

        fun navigation(tap: NearbyAction) = SelfNavigationTransition(
            "freedom-dispatch-100-${tap.id}", source.generation, child.activityClass,
            child.generation, child.windowId, 100L, sourceCommandId = tap.id, sourceWindowId = source.windowId)

        fun attachProfile(tap: NearbyAction, count: Int?) {
            runtime.attachNavigation(navigation(tap))
            page = NearbyObservation(child, NearbyPage.Profile(count, viewport, false))
        }

        fun dynamic(bottom: Boolean) {
            page = NearbyObservation(child, NearbyPage.Dynamic(viewport, bottom))
        }

        fun dynamicRows(indices: List<Int>, count: Int, forward: Boolean = true, loading: Boolean = false) {
            val rows = indices.mapIndexed { slot, index ->
                index to ScreenRect(0, 100 + slot * 300, 700, 400 + slot * 300)
            }.toMap()
            page = NearbyObservation(child, NearbyPage.Dynamic(viewport, false,
                progress = NearbyDynamicProgress(rows, count, forward, loading, complete = true)))
        }

        fun step(kind: NearbyActionKind): NearbyAction {
            val before = actions.size
            runtime.observe(generation, true, actions::add)
            assertEquals(before + 1, actions.size)
            return actions.last().also { assertEquals(kind, it.kind) }
        }

        fun noAction(ready: Boolean = true) {
            val before = actions.size
            runtime.observe(generation, ready, actions::add)
            assertEquals(before, actions.size)
        }

        fun settle(action: NearbyAction, fact: ActionDispatchFact = ActionDispatchFact.COMPLETED) =
            runtime.settle(action, fact)
    }

    @Test
    fun target_mismatch_is_not_authorized_for_dynamic_recovery() {
        val recovery = DynamicPageRecovery(
            scheduler = object : TaskScheduler {
                override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask { }
            },
            targetPackage = { "com.immomo.momo" },
            currentRunGeneration = { 1L }
        )

        assertEquals(
            RecoveryTransactionState.RECOVERING,
            recovery.observePage(
                BrowsePageEvidence(
                    packageName = "other.package",
                    activityClass = "OtherActivity",
                    pageKind = BrowsePageKind.DYNAMIC_FEED,
                    fingerprint = "other-feed",
                    confidence = 100,
                    reason = "wrong_target"
                )
            )
        )
    }

    @Test
    fun readsObjectPagesImagesConfirmsReturnAndContinuesNextObject() {
        verifyBrowseRuntimeDispatchAndComponentContracts()
        verifyInterruptedImageAndFinalWriteRecovery()
        verifyAdaptiveContentRetryAndProof()
        verifyLateImageRequestBinding()
        verifySilentExternalWindowRecovery()
        verifyDeferredAttemptRefundExactlyOnce()
        verifyDynamicContentReturnAfterObstruction()
        verifyUnattributedInteractionKeepsRecoveryEvidence()
        verifyLocationRecoveryRequiresLiveCardNavigation()
        verifyContinuousCardAdmissionDiagnostics()
    }

    /** Independent failed/partial reads must not count as reading motion or a content boundary. */
    private fun verifyAdaptiveContentRetryAndProof() {
        var now = 1000L
        val diagnostics = mutableListOf<RunDiagnosticInput>()
        val runtime = adaptiveReadingFixture({ now }, diagnostics)
        val window = WindowRef("pkg", "DetailActivity", 7L, 21)
        val viewport = ScreenRect(0, 200, 720, 1400)
        val fingerprint = "detail-window"
        runtime.session.detailFingerprint = fingerprint
        runtime.beginDetailReading(fingerprint)
        var partial = true
        var signature = "screen-1"
        var reads = 0
        fun read(request: BrowseContentRequest): BrowseContentEvidence.Detail {
            reads++
            return BrowseContentEvidence.Detail(
                request, viewport, 49, 41, BrowseContentCount.Unknown.MISSING,
                canContinue = !partial, endVisible = false, contentSignature = signature,
                incompleteReason = if (partial) BrowseContentUnavailable.TIME_LIMIT else null
            )
        }
        fun step() = runtime.advanceDetailReading(fingerprint, window, 100L, ::read)
        fun waitFor(step: DetailReadingStep): Long = (step as DetailReadingStep.Wait).delayMs
        fun dispatch(step: DetailReadingStep, id: String, motion: Boolean) {
            val content = (step as DetailReadingStep.Scroll).content
            assertTrue(runtime.startDetailScroll(id, content))
            runtime.noteDetailScrollDispatch(id, now)
            if (motion) runtime.observeDetailScrollPosition(AccessibilityEventEnvelope(
                type = AccessibilityEventType.VIEW_SCROLLED, packageName = "pkg",
                className = "RecyclerView", contentChanges = emptySet(), eventTimeMillis = now,
                eventText = emptyList(), contentDescription = null,
                source = AccessibilitySourceSnapshot("RecyclerView", "", null, null, viewport,
                    clickable = false, longClickable = false, scrollable = true, editable = false),
                windowId = window.windowId, pageGeneration = window.generation
            ))
            runtime.settleDetailScroll(id, deferred = false, completed = true, touchOverlap = false, verifyMs = 500L)
        }

        // A partial initial scan receives one fresh bounded retry, not a premature return.
        assertEquals(100L, waitFor(step()))
        assertEquals(1, reads)
        assertTrue(diagnostics.any { it.result == "DETAIL_CONTENT_RETRY" && it.reason == "TIME_LIMIT" })
        partial = false
        now += 100L
        now += waitFor(step())
        assertEquals(2, reads)
        dispatch(step(), "detail-scroll-1", motion = true)
        signature = "partial-different"
        partial = true
        assertEquals(100L, waitFor(step()))
        assertEquals(1, diagnostics.count { it.result == "DETAIL_READING_WAIT" })
        assertFalse(diagnostics.any { it.result == "DETAIL_READING_ENDED" })

        // A complete new screen, not the previous truncated signature, confirms exactly one swipe.
        now += 100L
        signature = "screen-2"
        partial = false
        now += waitFor(step())
        assertTrue(diagnostics.last { it.result == "DETAIL_READING_WAIT" }
            .inputOriginEvidence.orEmpty().contains("confirmed=1"))
        partial = true
        assertEquals(100L, waitFor(step())) // next screen has its own bounded retry
        now += 100L
        partial = false
        dispatch(step(), "detail-scroll-2", motion = false)
        partial = true
        assertEquals(100L, waitFor(step()))
        now += 100L
        assertEquals(100L, waitFor(step()))
        now += 500L
        assertEquals(DetailReadingStep.Return, step())
        val ended = diagnostics.single { it.result == "DETAIL_READING_ENDED" }
        assertEquals("ACTION_UNVERIFIED", ended.reason)
        assertTrue(ended.inputOriginEvidence.orEmpty().contains("confirmed=1"))
        assertFalse(diagnostics.any { it.reason == "CONTENT_END_CONFIRMED" || it.reason == "STABLE_CONTENT_END" })

        // Exhausting the bounded retry still uses partial richness for dwell, with no motion claim.
        runtime.beginDetailReading(fingerprint)
        val before = reads
        now += waitFor(step())
        val dwell = waitFor(step())
        assertTrue(dwell in 4_000L..7_000L) // 49 + 0.6*41 = 73.6, MODERATE
        now += dwell
        assertEquals(DetailReadingStep.Return, step())
        assertEquals(before + 2, reads)
        assertEquals("NO_FRESH_SCROLL_EVIDENCE", diagnostics.last { it.result == "DETAIL_READING_ENDED" }.reason)
    }

    private fun verifyLateImageRequestBinding() {
        var now = 1000L
        val diagnostics = mutableListOf<RunDiagnosticInput>()
        val runtime = adaptiveReadingFixture({ now }, diagnostics)
        val window = WindowRef("pkg", "ImageActivity", 7L, 21)
        val fingerprint = "image-window"
        val viewport = ScreenRect(0, 0, 720, 1600)
        val page = BrowsePageEvidence("pkg", "ImageActivity", BrowsePageKind.IMAGE_VIEWER,
            fingerprint, 100, "verified", windowId = window.windowId, observedWindow = window)
        runtime.session.detailFingerprint = fingerprint
        runtime.initializeImagePaging(page, {
            ImageIndexReadResult.Confirmed(ImageSequencePosition(1, 2), fingerprint, window, viewport)
        }, 100L, {}, BrowseContentEvidence.Unknown(BrowseContentUnavailable.OBSERVED_WINDOW_MISSING), null)
        val initial = requireNotNull(runtime.session.imagePagingProgress)
        assertEquals(1, requireNotNull(initial.plan).swipeCount)
        runtime.markImagePagingVerified(initial.copy(awaitingVerification = true), 2000L)
        val confirmed = requireNotNull(runtime.session.imagePagingProgress)
        assertTrue(confirmed.finished)
        assertEquals(1, confirmed.confirmedSwipes)
        val originalTrace = diagnostics.single { it.result == "IMAGE_READING_STARTED" }.traceId
        val foreignRequest = runtime.imageContentRequest("different-image-window", window.copy(windowId = 22))
        val request = runtime.imageContentRequest(fingerprint, window)
        assertEquals(request, runtime.imageContentRequest(fingerprint, window))
        assertTrue(foreignRequest.visitId != request.visitId)
        assertEquals(confirmed, runtime.session.imagePagingProgress)
        assertEquals(originalTrace, diagnostics.single { it.result == "IMAGE_CONTENT_REQUEST_BOUND" }.traceId)
        val image = BrowseContentEvidence.Image(
            request, ImageIndexReadResult.Confirmed(ImageSequencePosition(2, 2), fingerprint, window, viewport),
            BrowseContentCount.Known(50), BrowseContentCount.Known(129), ImageCommentOverlay.CLOSED,
            null, ScreenRect(420, 1400, 510, 1490), false, null
        )
        assertFalse(runtime.beginImageCommentOpen(image.copy(request = foreignRequest), "foreign", 100L))
        assertTrue(runtime.beginImageCommentOpen(image, "comment-open", 100L))
        assertEquals(request, requireNotNull(runtime.imageCommentProgress()).request)
        assertEquals(confirmed, runtime.session.imagePagingProgress)
        assertEquals(1, diagnostics.count { it.result == "IMAGE_READING_STARTED" })
    }

    private fun adaptiveReadingFixture(clock: () -> Long, diagnostics: MutableList<RunDiagnosticInput>): AccountBrowseRuntime {
        val noAction: () -> Unit = { error("Unexpected phase action") }
        return AccountBrowseRuntime(
            scheduler = object : TaskScheduler {
                override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask {}
            },
            canScheduleStep = { true }, isSessionEnabled = { true }, isTouchActive = { false },
            targetPackage = { "pkg" }, onResetSession = {},
            actions = AccountBrowseRuntime.Actions(
                waitForDynamicTab = noAction, verifyNavigationAction = noAction,
                refreshDynamicFeed = noAction, verifyDynamicFeedRefresh = noAction,
                waitForFeedStable = noAction, runFirstSwipeCountdown = noAction,
                performFeedScroll = noAction, verifyInitialSwipe = noAction,
                openVisibleFeedCard = noAction, checkDetailPageLoaded = noAction,
                returnFromDetailPage = noAction, waitForImageBrowserReturn = noAction,
                waitForDetailRestabilize = noAction, checkFeedListReturned = noAction
            ), currentRunGeneration = { 7L }, readingClockMs = clock,
            onDiagnosticLog = { diagnostics.add(it) }, readingRandom = Random(7)
        ).also {
            it.session.sourceFingerprint = "source-feed"
            it.session.sourceSnapshot = "source-position"
            it.transitionTo(AccountBrowsePhase.DETAIL_DWELL)
        }
    }

    private fun verifyContinuousCardAdmissionDiagnostics() {
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask {}
        }
        val events = mutableListOf<RunDiagnosticInput>()
        var generation = 7L
        val noAction: () -> Unit = { error("Diagnostic observation must not dispatch") }
        val runtime = AccountBrowseRuntime(
            scheduler = scheduler, canScheduleStep = { true }, isSessionEnabled = { true },
            isTouchActive = { false }, targetPackage = { "pkg" }, onResetSession = {},
            actions = AccountBrowseRuntime.Actions(
                waitForDynamicTab = noAction, verifyNavigationAction = noAction,
                refreshDynamicFeed = noAction, verifyDynamicFeedRefresh = noAction,
                waitForFeedStable = noAction, runFirstSwipeCountdown = noAction,
                performFeedScroll = noAction, verifyInitialSwipe = noAction,
                openVisibleFeedCard = noAction, checkDetailPageLoaded = noAction,
                returnFromDetailPage = noAction, waitForImageBrowserReturn = noAction,
                waitForDetailRestabilize = noAction, checkFeedListReturned = noAction
            ), currentRunGeneration = { generation }, onDiagnosticLog = { events.add(it) }
        )
        val window = com.freedom.core.accessibility.api.WindowRef("pkg", "feed", 15L, 275)
        val selection = FeedSelectionResult(null, 3, 1, 1, 1, "fixture", observationWindow = window)
        val mixed = selection.blockedStages()
        assertEquals(setOf(FeedCardAdmissionStage.STRUCTURE_UNCONFIRMED,
            FeedCardAdmissionStage.SCAN_INCOMPLETE, FeedCardAdmissionStage.SAFE_REGION_INSUFFICIENT), mixed)
        val empty = FeedSelectionResult(null, 0, 0, 0, 0, "fixture")
        assertEquals(setOf(FeedCardAdmissionStage.NO_ELIGIBLE_CONTAINER), empty.blockedStages())
        assertEquals(setOf(FeedCardAdmissionStage.SCAN_INCOMPLETE),
            empty.copy(scanIncomplete = true).blockedStages())
        assertEquals(setOf(FeedCardAdmissionStage.PRE_DISPATCH_INVALIDATED),
            empty.copy(candidateInvalidated = true).blockedStages())
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_SAFE_CARD)
        runtime.recordCardAdmissionBlocked(mixed, window, selection)
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_SCROLL)
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_CARD_OPEN)
        runtime.recordCardAdmissionBlocked(setOf(FeedCardAdmissionStage.PRE_DISPATCH_INVALIDATED),
            window, actionId = "card-action")
        assertFalse(events.any { it.result == "CONTINUOUS_NO_PROGRESS" })
        runtime.recordCardAdmissionBlocked(mixed, window, selection)
        val warning = events.single { it.result == "CONTINUOUS_NO_PROGRESS" }
        assertEquals(RunLogLevel.WARN, warning.level)
        assertEquals("WAIT_FOR_CARD_OPEN", warning.previousState)
        assertEquals(window.windowId, warning.windowId)
        assertTrue(warning.message.contains("consecutiveNoProgress=3"))
        runtime.recordCardAdmissionBlocked(mixed, window, selection)
        assertEquals(1, events.count { it.result == "CONTINUOUS_NO_PROGRESS" })
        assertEquals(AccountBrowsePhase.WAIT_FOR_CARD_OPEN, runtime.phase)
        runtime.recordCardAdmissionDetailConfirmed()
        val terminal = events.single { it.result == "DETAIL_CONFIRMED" }
        assertEquals(warning.traceId, terminal.traceId)
        runtime.recordCardAdmissionBlocked(mixed, window)
        assertFalse(events.last().traceId == warning.traceId)
        generation++
        runtime.recordCardAdmissionBlocked(mixed, window)
        assertTrue(events.last().message.contains("consecutiveNoProgress=1"))
        runtime.suspendSession()
        assertEquals("INTERRUPTED", events.last().result)
    }

    private fun verifyLocationRecoveryRequiresLiveCardNavigation() {
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask {}
        }
        val noAction: () -> Unit = { error("Read-only recovery must not dispatch") }
        val runtime = AccountBrowseRuntime(
            scheduler = scheduler, canScheduleStep = { true }, isSessionEnabled = { true },
            isTouchActive = { false }, targetPackage = { "pkg" }, onResetSession = {},
            actions = AccountBrowseRuntime.Actions(
                waitForDynamicTab = noAction, verifyNavigationAction = noAction,
                refreshDynamicFeed = noAction, verifyDynamicFeedRefresh = noAction,
                waitForFeedStable = noAction, runFirstSwipeCountdown = noAction,
                performFeedScroll = noAction, verifyInitialSwipe = noAction,
                openVisibleFeedCard = noAction, checkDetailPageLoaded = noAction,
                returnFromDetailPage = noAction, waitForImageBrowserReturn = noAction,
                waitForDetailRestabilize = noAction, checkFeedListReturned = noAction
            ), currentRunGeneration = { 7L },
            recoveryTransactionManager = UnifiedRecoveryTransactionManager({ 7L })
        )
        val source = com.freedom.core.accessibility.api.WindowRef("pkg", "feed", 15L, 275)
        val destination = com.freedom.core.accessibility.api.WindowRef("pkg", "location", 16L, 367)
        val transition = com.freedom.core.accessibility.events.SelfNavigationTransition(
            "registered-action", 15L, "location", 16L, 367, 1002L)
        runtime.session.sourceFingerprint = "source"
        runtime.session.sourceSnapshot = "original-position"
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_CARD_OPEN)
        assertFalse(runtime.isLocationRecoveryWindow(destination))
        runtime.recordCardEntryDispatch(source, 1000L)
        runtime.attachCardNavigation(transition.copy(sourcePageGeneration = 14L))
        assertFalse(runtime.isLocationRecoveryWindow(destination))
        runtime.attachCardNavigation(transition)
        runtime.completeCardEntryDispatch()
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD)
        assertTrue(runtime.isLocationRecoveryWindow(destination))
        assertFalse(runtime.isLocationRecoveryWindow(destination.copy(generation = 17L)))
        assertFalse(runtime.isLocationRecoveryWindow(destination.copy(windowId = 368)))
        val page = BrowsePageEvidence("pkg", "location", BrowsePageKind.LOCATION_FEED,
            "location-window", 100, "fresh", locationWindow = destination)
        assertFalse(page.pageKind.isDynamicContent)
        val ownedPage = page.copy(windowId = destination.windowId, observedWindow = destination)
        assertTrue(runtime.ownsObservedBrowsePage(ownedPage))
        assertFalse(runtime.ownsObservedBrowsePage(ownedPage.copy(pageKind = BrowsePageKind.UNKNOWN)))
        assertFalse(runtime.ownsObservedBrowsePage(ownedPage.copy(pageKind = BrowsePageKind.OTHER)))
        assertFalse(runtime.ownsObservedBrowsePage(ownedPage.copy(confidence = 35)))
        assertFalse(runtime.ownsObservedBrowsePage(ownedPage.copy(observedWindow = null)))
        assertFalse(runtime.ownsObservedBrowsePage(ownedPage.copy(
            observedWindow = destination.copy(generation = 17L))))
        val detail = ownedPage.copy(pageKind = BrowsePageKind.DETAIL, fingerprint = "detail")
        assertTrue(runtime.ownsObservedBrowsePage(detail))
        assertFalse(runtime.ownsObservedBrowsePage(detail.copy(
            observedWindow = destination.copy(generation = 17L))))
        runtime.observeRecoveryPage(page.copy(pageKind = BrowsePageKind.UNKNOWN, confidence = 0))
        assertFalse(runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1000L))
        assertFalse(runtime.observeDetailFingerprintReadOnly(page.copy(
            locationWindow = destination.copy(generation = 17L)), true, 100L, 1001L))
        assertFalse(runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1002L))
        assertTrue(runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1003L))
        assertEquals(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD, runtime.phase)
        assertEquals("original-position", runtime.session.sourceSnapshot)
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_RETURN)
        // Terminal return alone must not erase the exact card-to-location ledger.
        assertTrue(runtime.isLocationRecoveryWindow(destination))
        assertFalse(runtime.isLocationRecoveryWindow(destination.copy(generation = 17L)))
        assertFalse(runtime.isLocationRecoveryWindow(destination.copy(windowId = 368)))
        runtime.session.detailFingerprint = "unrelated-detail"
        assertFalse(runtime.isLocationRecoveryWindow(destination))
        runtime.session.detailFingerprint = ""
        runtime.clearCardEntryEvidence()
        assertFalse(runtime.isLocationRecoveryWindow(destination))
        assertEquals("original-position", runtime.session.sourceSnapshot)
    }

    private fun verifyUnattributedInteractionKeepsRecoveryEvidence() {
        val classifier = AccountBrowseInteractionEventClassifier()
        val diagnostic = AccountBrowseInteractionEvidenceClassifier(classifier)
        val now = 10_000L
        val context = AccountBrowseInteractionContext(
            phase = AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD, isMainActivity = false,
            isDetailActivity = false, touchActive = false, lastGlobalTouchEventAt = 0L,
            lastGlobalTouchEventName = "", lastGlobalTouchDuringGesture = false,
            gestureInFlight = false, ignoreManualEventsUntil = 0L,
            programmaticActionLabel = "", dynamicTabWaitStartedAt = 0L,
            feedRefreshRecoveryActive = false, detailDwellStartedAt = 0L, feedRefreshActionAt = 0L
        )
        fun event(type: com.freedom.core.accessibility.events.AccessibilityEventType) =
            com.freedom.core.accessibility.events.AccessibilityEventEnvelope(
                type, "pkg", if (type == com.freedom.core.accessibility.events.AccessibilityEventType.VIEW_SCROLLED)
                    "RecyclerView" else "FrameLayout", emptySet(), now, emptyList(), null, null
            )
        val click = event(com.freedom.core.accessibility.events.AccessibilityEventType.VIEW_CLICKED)
        val scroll = event(com.freedom.core.accessibility.events.AccessibilityEventType.VIEW_SCROLLED)
        val clickEvidence = diagnostic.classifyTargetEvent(click, now, false, context, 0L, "")
        val scrollEvidence = diagnostic.classifyTargetEvent(scroll, now, true, context, 0L, "")
        assertEquals("UNATTRIBUTED_TARGET_INTERACTION", clickEvidence.category)
        assertEquals("UNATTRIBUTED_TARGET_SCROLL", scrollEvidence.category)
        assertFalse(clickEvidence.hasIndependentTouchEvidence)
        assertTrue(classifier.isUnattributedObservationHint(click, clickEvidence, false))
        assertTrue(classifier.isUnattributedObservationHint(scroll, scrollEvidence, false))
        assertTrue(classifier.classifyOrigin(click.type, now, false, context).contains("来源未知"))
        assertFalse(classifier.isUnattributedObservationHint(click, clickEvidence, true))
        val physical = click.copy(inputOriginDecision = com.freedom.core.accessibility.events.InputOriginDecision(
            com.freedom.core.accessibility.events.InputOrigin.PHYSICAL_USER,
            com.freedom.core.accessibility.events.InputOriginEvidence.PRIVILEGED_PHYSICAL_INPUT_PROVENANCE))
        assertFalse(classifier.isUnattributedObservationHint(physical, clickEvidence, false))
        val associated = context.copy(programmaticActionKind = AccountBrowseActionKind.TAP,
            programmaticActionLabel = "任意新文案", ignoreManualEventsUntil = now + 500L)
        assertTrue(classifier.isProgrammaticInteractionEvent(click.type, now, associated))
        assertFalse(classifier.isProgrammaticInteractionEvent(click.type, now,
            associated.copy(programmaticActionKind = AccountBrowseActionKind.NONE,
                programmaticActionLabel = "Freedom COORDINATE_TAP 弹窗关闭")))
        assertTrue(classifier.requiresInteractionRecheck(physical, now, associated))
        assertTrue(classifier.requiresInteractionRecheck(click, now, associated))
        val appFeedback = click.copy(inputOriginDecision = com.freedom.core.accessibility.events.InputOriginDecision(
            com.freedom.core.accessibility.events.InputOrigin.APPLICATION_INTERNAL,
            com.freedom.core.accessibility.events.InputOriginEvidence.TARGET_APPLICATION_CONTROL_FEEDBACK))
        assertFalse(classifier.requiresInteractionRecheck(appFeedback, now, associated))
        val overlapping = associated.copy(lastGlobalTouchDuringGesture = true,
            lastGlobalTouchEventAt = now - 10L)
        assertTrue(classifier.requiresInteractionRecheck(click, now, overlapping))
        val ledgerClick = click.copy(inputOriginDecision = com.freedom.core.accessibility.events.InputOriginDecision(
            com.freedom.core.accessibility.events.InputOrigin.SELF_INJECTED,
            com.freedom.core.accessibility.events.InputOriginEvidence.FREEDOM_DISPATCH_GESTURE_LEDGER_MATCH, "real-command"))
        assertTrue(classifier.isVerifiedSelfInteraction(ledgerClick, false))
        assertFalse(classifier.requiresInteractionRecheck(ledgerClick, now, associated))
        assertTrue(classifier.requiresInteractionRecheck(ledgerClick, now, associated.copy(touchActive = true)))
        assertFalse(classifier.isVerifiedSelfInteraction(click, false))
        val correlated = diagnostic.classifyTargetEvent(click, now, false,
            context.copy(touchActive = true), 0L, "")
        assertTrue(correlated.hasIndependentTouchEvidence)
        assertFalse(classifier.isUnattributedObservationHint(click, correlated, false))

        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask {}
        }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val lease = requireNotNull(tasks.tryAcquire("ACCOUNT_BROWSE", 1L))
        val route = PageRuntimeSessionState(1L, lease.taskId, RunMode.ACCOUNT_BROWSE, PageRuntimeLifecycle.READY)
        val noAction: () -> Unit = { error("Unexpected phase dispatch") }
        var prepared = 0
        var resumed = 0
        val runtime = AccountBrowseRuntime(
            scheduler = scheduler, canScheduleStep = { true }, isSessionEnabled = { true },
            isTouchActive = { false }, targetPackage = { "pkg" }, onResetSession = {},
            actions = AccountBrowseRuntime.Actions(
                waitForDynamicTab = noAction, verifyNavigationAction = noAction,
                refreshDynamicFeed = noAction, verifyDynamicFeedRefresh = noAction,
                waitForFeedStable = noAction, runFirstSwipeCountdown = noAction,
                performFeedScroll = noAction, verifyInitialSwipe = noAction,
                openVisibleFeedCard = noAction, checkDetailPageLoaded = { resumed++ },
                returnFromDetailPage = noAction, waitForImageBrowserReturn = noAction,
                waitForDetailRestabilize = noAction, checkFeedListReturned = noAction
            ), currentRunGeneration = { 1L },
            recoveryTransactionManager = UnifiedRecoveryTransactionManager({ 1L })
        )
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD)
        runtime.session.sourceFingerprint = "source-feed"
        runtime.session.sourceSnapshot = "original-position"
        val page = BrowsePageEvidence("pkg", "content", BrowsePageKind.VIDEO_VIEWER,
            "video-window", 100, "fresh", windowId = 71)
        val gate = UiWriteAuthorization(tasks, { 1L }, { RunMode.ACCOUNT_BROWSE }) {
            route.takeUnless { runtime.isRecoveryWriteBlocked() }
        }
        fun observeHint(event: com.freedom.core.accessibility.events.AccessibilityEventEnvelope,
                        evidence: AccountBrowseInteractionEvidence) =
            runtime.requestRecovery("UNKNOWN_TARGET_EVENT", { prepared++ }, {}, {},
                observationHint = classifier.isUnattributedObservationHint(event, evidence, false))
        observeHint(click, clickEvidence)
        assertFalse(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
        assertEquals(1, prepared)
        assertFalse(runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1000L))
        observeHint(click, clickEvidence)
        observeHint(scroll, scrollEvidence)
        assertFalse(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
        assertEquals(1, prepared)
        assertEquals("source-feed", runtime.session.sourceFingerprint)
        assertEquals("original-position", runtime.session.sourceSnapshot)
        // A real failed current-page sample still invalidates the first positive sample.
        assertFalse(runtime.observeDetailFingerprintReadOnly(page, false, 100L, 1001L))
        assertFalse(runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1002L))
        observeHint(click, clickEvidence)
        assertTrue(runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1003L))
        assertTrue(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
        runtime.performStep()
        assertEquals(1, resumed)
        assertEquals(lease, tasks.currentLease())
        assertEquals("original-position", runtime.session.sourceSnapshot)
    }

    /** Video returns without reading dwell; ordinary detail preserves dwell and neither pages images. */
    private fun verifyDynamicContentReturnAfterObstruction() {
        var dwellChoices = 0
        for (kind in listOf(BrowsePageKind.LOCATION_FEED, BrowsePageKind.VIDEO_VIEWER)) {
            assertEquals(0L, kind.readingDwellMs { dwellChoices++; 1200L })
        }
        assertEquals(0, dwellChoices)
        for (kind in listOf(BrowsePageKind.DETAIL, BrowsePageKind.IMAGE_VIEWER)) {
            assertEquals(1200L, kind.readingDwellMs { dwellChoices++; 1200L })
        }
        assertEquals(2, dwellChoices)
        for (kind in listOf(BrowsePageKind.DETAIL, BrowsePageKind.VIDEO_VIEWER)) {
            val scheduler = object : TaskScheduler {
                override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask {}
            }
            val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
            val lease = requireNotNull(tasks.tryAcquire("ACCOUNT_BROWSE", 1L))
            val route = PageRuntimeSessionState(1L, lease.taskId, RunMode.ACCOUNT_BROWSE, PageRuntimeLifecycle.READY)
            val manager = UnifiedRecoveryTransactionManager({ 1L })
            var returnRequests = 0
            var loadRequests = 0
            var touch = false
            val noAction: () -> Unit = { error("Unexpected content action") }
            val runtime = AccountBrowseRuntime(
                scheduler = scheduler, canScheduleStep = { true }, isSessionEnabled = { true },
                isTouchActive = { touch }, targetPackage = { "pkg" }, onResetSession = {},
                actions = AccountBrowseRuntime.Actions(
                    waitForDynamicTab = noAction, verifyNavigationAction = noAction,
                    refreshDynamicFeed = noAction, verifyDynamicFeedRefresh = noAction,
                    waitForFeedStable = noAction, runFirstSwipeCountdown = noAction,
                    performFeedScroll = noAction, verifyInitialSwipe = noAction,
                    openVisibleFeedCard = noAction, checkDetailPageLoaded = { loadRequests++ },
                    returnFromDetailPage = { returnRequests++ }, waitForImageBrowserReturn = noAction,
                    waitForDetailRestabilize = noAction, checkFeedListReturned = noAction
                ), currentRunGeneration = { 1L }, recoveryTransactionManager = manager
            )
            val page = BrowsePageEvidence("pkg", "content", kind, "content-window-${kind.name}",
                100, "fresh", windowId = 71)
            val unknown = page.copy(pageKind = BrowsePageKind.UNKNOWN, confidence = 0, fingerprint = "")
            runtime.transitionTo(AccountBrowsePhase.DETAIL_DWELL)
            runtime.session.sourceFingerprint = "source-feed"
            runtime.session.detailFingerprint = page.fingerprint
            runtime.session.detailPageKind = page.pageKind
            runtime.initializeImagePaging(page, { error("Non-image page must not read image index") }, 100L, {})
            assertNull(runtime.session.imagePagingProgress)
            val gate = UiWriteAuthorization(tasks, { 1L }, { RunMode.ACCOUNT_BROWSE }) {
                route.takeUnless { runtime.isRecoveryWriteBlocked() }
            }
            runtime.observeRecoveryPage(unknown)
            runtime.performStep()
            assertFalse(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
            assertEquals(0, returnRequests)
            assertFalse(runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1000L))
            assertFalse(runtime.observeDetailFingerprintReadOnly(page, false, 100L, 1001L))
            assertFalse(runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1002L))
            assertFalse(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
            assertTrue(runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1003L))
            assertTrue(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
            runtime.performStep()
            assertEquals(1, returnRequests)
            assertEquals(lease, tasks.currentLease())
            val parent = page.copy(pageKind = BrowsePageKind.DETAIL, fingerprint = "parent-detail", windowId = 72)
            assertFalse(runtime.canResumeMediaParentDetail(parent))
            runtime.session.sourceSnapshot = "original-position"
            runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_RETURN)
            // A media-looking Activity is not a confirmed source page.
            runtime.session.detailPageKind = BrowsePageKind.DETAIL
            assertFalse(runtime.canResumeMediaParentDetail(parent))
            runtime.session.detailPageKind = BrowsePageKind.UNKNOWN
            assertFalse(runtime.canResumeMediaParentDetail(parent))
            runtime.session.detailPageKind = kind
            if (kind == BrowsePageKind.DETAIL) assertFalse(runtime.canResumeMediaParentDetail(parent))
            if (kind == BrowsePageKind.VIDEO_VIEWER) {
                assertTrue(runtime.canResumeMediaParentDetail(parent))
                for (invalid in listOf(
                    page, parent.copy(pageKind = BrowsePageKind.DYNAMIC_FEED),
                    parent.copy(pageKind = BrowsePageKind.LOCATION_FEED), unknown,
                    parent.copy(packageName = "other"), parent.copy(confidence = 35),
                    parent.copy(windowAvailable = false), parent.copy(fingerprint = ""),
                    parent.copy(fingerprint = page.fingerprint), parent.copy(fingerprint = "source-feed")
                )) assertFalse(runtime.canResumeMediaParentDetail(invalid))
                touch = true
                assertFalse(runtime.canResumeMediaParentDetail(parent))
                touch = false
                runtime.session.sourceSnapshot = ""
                assertFalse(runtime.canResumeMediaParentDetail(parent))
                runtime.session.sourceSnapshot = "original-position"

                // Simulate the adapter's phase reconciliation; this is not an Android BACK.
                runtime.session.detailFingerprint = ""
                runtime.session.detailPageKind = BrowsePageKind.UNKNOWN
                runtime.session.lastStableFingerprint = ""
                runtime.session.stableSamples = 0
                runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD)
                assertFalse(runtime.canResumeMediaParentDetail(parent))
                runtime.performStep()
                assertEquals(1, loadRequests)
                assertEquals(1, returnRequests) // no second BACK from reconciliation
                assertEquals("source-feed", runtime.session.sourceFingerprint)
                assertEquals("original-position", runtime.session.sourceSnapshot)

                // Only the ordinary detail's normal load/return flow can advance again.
                runtime.session.detailFingerprint = parent.fingerprint
                runtime.session.detailPageKind = parent.pageKind
                runtime.transitionTo(AccountBrowsePhase.DETAIL_DWELL)
                runtime.performStep()
                assertEquals(2, returnRequests)
                runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_RETURN)
                assertEquals(lease, tasks.currentLease())
            }
            runtime.session.deadlineAt = Long.MAX_VALUE
            assertEquals(FeedReturnVerificationPolicy.Decision.WAIT,
                runtime.observeFeedReturn("wrong-position", true, false, 2))
            assertEquals(FeedReturnVerificationPolicy.Decision.WAIT,
                runtime.observeFeedReturn("original-position", true, true, 2))
            assertEquals(FeedReturnVerificationPolicy.Decision.RESTORED,
                runtime.observeFeedReturn("original-position", true, true, 2))
            assertNull(runtime.session.imagePagingProgress)
        }
    }

    /**
     * Component/dispatch contract only: Actions deliberately drive adapter-owned phases.
     * The production Android workflow integration is verified separately by
     * AndroidBrowseWorkflowReturnTest. No synthetic phase labels count as business evidence.
     */
    private fun verifyBrowseRuntimeDispatchAndComponentContracts() {
        val targets = listOf("object-1", "object-2")
        var targetIndex = 0
        var plannedSwipeCount = 0
        var returnSampleIndex = 0
        lateinit var runtime: AccountBrowseRuntime
        val noAction: () -> Unit = {}
        runtime = AccountBrowseRuntime(
            scheduler = object : TaskScheduler {
                override fun schedule(delayMillis: Long, task: () -> Unit) = ScheduledTask { }
            },
            canScheduleStep = { true },
            isSessionEnabled = { true },
            isTouchActive = { false },
            targetPackage = { "com.immomo.momo" },
            onResetSession = noAction,
            actions = AccountBrowseRuntime.Actions(
                waitForDynamicTab = noAction,
                verifyNavigationAction = noAction,
                refreshDynamicFeed = noAction,
                verifyDynamicFeedRefresh = noAction,
                waitForFeedStable = noAction,
                runFirstSwipeCountdown = noAction,
                performFeedScroll = noAction,
                verifyInitialSwipe = noAction,
                openVisibleFeedCard = {
                    val target = targets[targetIndex++]
                    if (target == "object-1") {
                        runtime.session.sourceFingerprint = "feed-source"
                        runtime.session.sourceSnapshot = "original-feed-position"
                        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD)
                    }
                },
                checkDetailPageLoaded = {
                    runtime.session.detailFingerprint = "image-visit"
                    val imagePage = BrowsePageEvidence(
                        packageName = "com.immomo.momo", activityClass = "ImageActivity",
                        pageKind = BrowsePageKind.IMAGE_VIEWER, fingerprint = "image-visit",
                        confidence = 100, reason = "FRESH_READ", windowId = 21
                    )
                    runtime.initializeImagePaging(
                        page = imagePage,
                        readImagePosition = {
                            ImageIndexReadResult.Confirmed(
                                ImageSequencePosition(5, 9), "image-visit",
                                WindowRef("com.immomo.momo", "ImageActivity", 1L, 21)
                            )
                        },
                        navigationActionVerifyTimeoutMs = 100L,
                        addLog = {}
                    )
                    plannedSwipeCount = requireNotNull(runtime.session.imagePagingProgress?.plan).swipeCount
                    runtime.transitionTo(AccountBrowsePhase.DETAIL_DWELL)
                },
                returnFromDetailPage = {
                    var progress = requireNotNull(runtime.session.imagePagingProgress)
                    val plan = requireNotNull(progress.plan)
                    val delta = if (plan.direction == ImageSwipeDirection.LEFT) 1 else -1
                    while (!progress.finished) {
                        val current = plan.startPosition.current + delta * progress.confirmedSwipes
                        assertEquals(ImagePagingProgress.Decision.READY,
                            progress.observe(ImageSequencePosition(current, plan.startPosition.total), 1L))
                        val pending = progress.copy(awaitingVerification = true)
                        assertEquals(ImagePagingProgress.Decision.WAIT,
                            pending.observe(ImageSequencePosition(current, plan.startPosition.total), 2L))
                        assertEquals(ImagePagingProgress.Decision.VERIFIED,
                            pending.observe(ImageSequencePosition(current + delta, plan.startPosition.total), 2L))
                        progress = runtime.markImagePagingVerified(pending, 3L)
                    }
                    runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_IMAGE_BROWSER_RETURN)
                },
                waitForImageBrowserReturn = {
                    val confirmedSwipes = requireNotNull(runtime.session.imagePagingProgress).confirmedSwipes
                    assertEquals(plannedSwipeCount, confirmedSwipes)
                    runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_DETAIL_RESTABILIZE)
                },
                waitForDetailRestabilize = {
                    runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_RETURN)
                },
                checkFeedListReturned = {
                    // A matching sample followed by a different feed position is not stable.
                    // Each step provides one new synthetic adapter observation to the Runtime.
                    val originalPosition = runtime.session.sourceSnapshot
                    val positionMatches = returnSampleIndex != 1
                    val currentPosition = if (positionMatches) originalPosition else "wrong-feed-position"
                    val decision = runtime.observeFeedReturn(currentPosition, true, positionMatches, 2)
                    returnSampleIndex++
                    if (returnSampleIndex < 4) {
                        assertEquals(FeedReturnVerificationPolicy.Decision.WAIT, decision)
                    } else {
                        assertEquals(FeedReturnVerificationPolicy.Decision.RESTORED, decision)
                        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_CARD_OPEN)
                    }
                }
            )
        )
        runtime.session.deadlineAt = Long.MAX_VALUE
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_CARD_OPEN)
        repeat(5) { runtime.performStep() }
        repeat(3) {
            runtime.performStep()
            assertEquals(1, targetIndex)
        }
        runtime.performStep() // Second consecutive matching position: return verified.
        runtime.performStep() // Only now may the next card be opened.
        assertEquals(targets.size, targetIndex)
    }

    /** Real Runtime and final authorization barrier; only platform evidence is synthetic. */
    private fun verifyDeferredAttemptRefundExactlyOnce() {
        for (attempt in BrowseAttempt.values()) {
            for (callbackFirst in listOf(true, false)) {
                val owner = AccountBrowseSessionStateOwner()
                val session = owner.port
                session.popupActionAttempts = 2
                session.recoveryDynamicClickAttempts = 2
                session.recoveryHomeClickAttempts = 2
                session.feedRefreshAttempts = 2
                val receipt = GestureTerminalReceipt("current") { true }
                val deferred = GestureExecutionResult("current", GestureExecutionStatus.DEFERRED)
                assertFalse(receipt.claimResult(deferred.copy(commandId = "retired")))
                assertFalse(receipt.claimSubmission(GestureSubmission.ACCEPTED))
                val callback = {
                    if (receipt.claimResult(deferred)) session.refundUndispatchedAttempt(attempt)
                }
                val submission = {
                    if (receipt.claimSubmission(GestureSubmission.DEFERRED_NOT_READY)) {
                        session.refundUndispatchedAttempt(attempt)
                    }
                }
                if (callbackFirst) {
                    callback()
                    submission()
                } else {
                    submission()
                    callback()
                }
                val remaining = listOf(session.popupActionAttempts, session.recoveryDynamicClickAttempts,
                    session.recoveryHomeClickAttempts, session.feedRefreshAttempts)
                assertEquals(BrowseAttempt.values().map { if (it == attempt) 1 else 2 }, remaining)
            }
        }
    }

    private fun verifySilentExternalWindowRecovery() {
        data class Pending(val delay: Long, val callback: () -> Unit, var cancelled: Boolean = false)
        val queue = mutableListOf<Pending>()
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
                val pending = Pending(delayMillis, task)
                queue += pending
                return ScheduledTask { pending.cancelled = true }
            }
        }
        fun next(): Pending? = queue.filterNot { it.cancelled }.minByOrNull { it.delay }
        fun runNext() {
            val pending = requireNotNull(next())
            pending.cancelled = true
            pending.callback()
        }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val lease = requireNotNull(tasks.tryAcquire("ACCOUNT_BROWSE", 1L))
        var route = PageRuntimeSessionState(1L, lease.taskId, RunMode.ACCOUNT_BROWSE, PageRuntimeLifecycle.READY)
        var enabled = true
        val image = BrowsePageEvidence("pkg", "ImageActivity", BrowsePageKind.IMAGE_VIEWER,
            "original-image-window", 100, "verified", windowId = 21)
        val feed = image.copy(pageKind = BrowsePageKind.DYNAMIC_FEED, fingerprint = "source-feed")
        val external = image.copy(packageName = GoldenExternalWindowInterference.PACKAGE,
            activityClass = "ExternalWindow", pageKind = BrowsePageKind.UNKNOWN, confidence = 0,
            fingerprint = "", reason = GoldenExternalWindowInterference.REASON)
        var page = image
        var imagePhaseExecutions = 0
        var returnPhaseExecutions = 0
        var nextObjectExecutions = 0
        var positionMatches = false
        lateinit var runtime: AccountBrowseRuntime
        val noAction: () -> Unit = { error("Unexpected browse phase") }
        val manager = UnifiedRecoveryTransactionManager({ 1L })
        runtime = AccountBrowseRuntime(
            scheduler = scheduler, canScheduleStep = { enabled }, isSessionEnabled = { enabled },
            isTouchActive = { false }, targetPackage = { "pkg" }, onResetSession = {},
            actions = AccountBrowseRuntime.Actions(
                waitForDynamicTab = noAction, verifyNavigationAction = noAction,
                refreshDynamicFeed = noAction, verifyDynamicFeedRefresh = noAction,
                waitForFeedStable = noAction, runFirstSwipeCountdown = noAction,
                performFeedScroll = noAction, verifyInitialSwipe = noAction,
                openVisibleFeedCard = { nextObjectExecutions++ }, checkDetailPageLoaded = noAction,
                returnFromDetailPage = { imagePhaseExecutions++ },
                waitForImageBrowserReturn = noAction, waitForDetailRestabilize = noAction,
                checkFeedListReturned = {
                    returnPhaseExecutions++
                    if (runtime.observeFeedReturn("original-position", true, positionMatches, 2) ==
                        FeedReturnVerificationPolicy.Decision.RESTORED
                    ) {
                        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_CARD_OPEN)
                        runtime.scheduleStep(500L)
                    } else runtime.scheduleStep(500L)
                }
            ), currentRunGeneration = { 1L }, recoveryTransactionManager = manager,
            onReadOnlyRecoveryObservation = {
                runtime.observeRecoveryPage(page)
                val recovered = when (page.pageKind) {
                    BrowsePageKind.IMAGE_VIEWER -> runtime.observeDetailFingerprintReadOnly(page, true, 100L, 1000L)
                    BrowsePageKind.DYNAMIC_FEED -> runtime.observeDynamicFeedFingerprintReadOnly("stable-feed", page, true)
                    else -> false
                }
                // Same adapter boundary as AndroidAccountBrowseWorkflow: recovery
                // evidence may wake the original phase, not skip its verification.
                if (recovered && enabled) runtime.scheduleStep(500L)
            }
        )
        val gate = UiWriteAuthorization(tasks, { 1L }, { RunMode.ACCOUNT_BROWSE }) {
            route.takeUnless { runtime.isRecoveryWriteBlocked() }
        }
        runtime.transitionTo(AccountBrowsePhase.DETAIL_DWELL)
        runtime.session.sourceFingerprint = feed.fingerprint
        runtime.session.detailFingerprint = image.fingerprint
        val originalProgress = ImagePagingProgress(image.fingerprint,
            ImageBrowsePlan(ImageSequencePosition(5, 9), ImageSwipeDirection.LEFT, 2),
            awaitingVerification = true, deadlineAt = 100L)
        runtime.session.imagePagingProgress = originalProgress

        fun interrupt() {
            page = external
            route = route.copy(lifecycle = PageRuntimeLifecycle.UNCLASSIFIED)
            runtime.observeRecoveryPage(page)
            assertFalse(gate.permits(UiWriteScope.AUTONOMOUS_GESTURE))
            assertFalse(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
        }
        fun awaitProgress(owner: String, condition: () -> Boolean) =
            GoldenExternalWindowInterference.requireProgressAfterReady(owner, { next()?.delay }, ::runNext, condition)

        interrupt()
        runNext() // actual recovery timer observes the still-present external window
        assertEquals(0, imagePhaseExecutions)
        assertEquals(originalProgress, runtime.session.imagePagingProgress)
        page = image
        route = route.copy(lifecycle = PageRuntimeLifecycle.READY)
        // No target event, no direct runtime.performStep() and no manual verification sample.
        awaitProgress("BROWSE_IMAGE_ORIGINAL_PHASE") { imagePhaseExecutions == 1 }
        assertEquals(lease, tasks.currentLease())
        val resumed = requireNotNull(runtime.session.imagePagingProgress)
        assertEquals(originalProgress.fingerprint, resumed.fingerprint)
        assertEquals(0, resumed.confirmedSwipes)
        assertTrue(resumed.awaitingVerification)
        assertEquals(ImagePagingProgress.Decision.VERIFIED, resumed.observe(ImageSequencePosition(6, 9), 1002L))
        val confirmed = runtime.markImagePagingVerified(resumed, 1200L)
        assertEquals(1, confirmed.confirmedSwipes)

        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_RETURN)
        runtime.session.deadlineAt = Long.MAX_VALUE
        interrupt()
        runNext()
        assertEquals(0, returnPhaseExecutions)
        assertEquals(0, nextObjectExecutions)
        page = feed
        route = route.copy(lifecycle = PageRuntimeLifecycle.READY)
        awaitProgress("BROWSE_BACK_ORIGINAL_PHASE") { returnPhaseExecutions == 1 }
        assertEquals(0, nextObjectExecutions)
        positionMatches = true
        awaitProgress("BROWSE_BACK_FIRST_POSITION_SAMPLE") { returnPhaseExecutions == 2 }
        assertEquals(0, nextObjectExecutions)
        awaitProgress("BROWSE_BACK_VERIFIED_CONTINUATION") { nextObjectExecutions == 1 }
        assertEquals(1, nextObjectExecutions)
        assertEquals(lease, tasks.currentLease())

        // Stop with a real recovery callback queued; even a dequeued old callback
        // must not restart the business or execute the next phase.
        interrupt()
        val retired = queue.filterNot { it.cancelled }.map { it.callback }
        assertTrue(retired.isNotEmpty())
        enabled = false
        route = route.copy(lifecycle = PageRuntimeLifecycle.STOPPING)
        runtime.resetSession(beforeReset = {}, afterReset = {})
        assertTrue(tasks.release(lease))
        retired.forEach { it() }
        assertFalse(gate.permits(UiWriteScope.AUTONOMOUS_GESTURE))
        assertEquals(1, nextObjectExecutions)
        assertEquals(1, imagePhaseExecutions)
        assertNull(tasks.currentLease())
    }

    private fun verifyInterruptedImageAndFinalWriteRecovery() {
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask {}
        }
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val lease = requireNotNull(tasks.tryAcquire("ACCOUNT_BROWSE", 1L))
        val route = PageRuntimeSessionState(1L, lease.taskId, RunMode.ACCOUNT_BROWSE, PageRuntimeLifecycle.READY)
        val diagnostics = mutableListOf<RunDiagnosticInput>()
        val manager = UnifiedRecoveryTransactionManager({ 1L }, onDiagnosticLog = { diagnostics.add(it) })
        var touch = false
        var actions = 0
        val noAction: () -> Unit = { error("Unexpected browse phase action") }
        val runtime = AccountBrowseRuntime(
            scheduler = scheduler, canScheduleStep = { true }, isSessionEnabled = { true },
            isTouchActive = { touch }, targetPackage = { "pkg" }, onResetSession = {},
            actions = AccountBrowseRuntime.Actions(
                waitForDynamicTab = noAction, verifyNavigationAction = noAction,
                refreshDynamicFeed = noAction, verifyDynamicFeedRefresh = noAction,
                waitForFeedStable = noAction, runFirstSwipeCountdown = noAction,
                performFeedScroll = noAction, verifyInitialSwipe = noAction,
                openVisibleFeedCard = noAction, checkDetailPageLoaded = noAction,
                returnFromDetailPage = { actions++ }, waitForImageBrowserReturn = noAction,
                waitForDetailRestabilize = noAction, checkFeedListReturned = noAction
            ), currentRunGeneration = { 1L }, recoveryTransactionManager = manager
        )
        runtime.transitionTo(AccountBrowsePhase.DETAIL_DWELL)
        runtime.session.sourceFingerprint = "source-feed"
        val original = BrowsePageEvidence("pkg", "ImageActivity", BrowsePageKind.IMAGE_VIEWER,
            "original-image-window", 100, "verified", windowId = 21)
        runtime.session.detailFingerprint = original.fingerprint
        val pending = ImagePagingProgress(
            original.fingerprint, ImageBrowsePlan(ImageSequencePosition(5, 9), ImageSwipeDirection.LEFT, 2),
            awaitingVerification = true, deadlineAt = 100L
        )
        runtime.session.imagePagingProgress = pending
        val gate = UiWriteAuthorization(tasks, { 1L }, { RunMode.ACCOUNT_BROWSE }) {
            route.takeUnless { runtime.isRecoveryWriteBlocked() }
        }
        val scopes = listOf(UiWriteScope.GLOBAL_NAVIGATION,
            UiWriteScope.AUTONOMOUS_GESTURE)
        var writes = 0
        fun blocked() {
            for (scope in scopes) {
                assertFalse(gate.permits(scope))
                assertNull(gate.withBoundAuthorizedWrite(scope, lease) { writes++ })
                assertNull(gate.withAuthorizedWrite(scope) { writes++ })
            }
            runtime.performStep()
            assertEquals(0, actions)
            assertEquals(0, writes)
        }
        assertTrue(gate.permits(UiWriteScope.AUTONOMOUS_GESTURE))
        val unknown = original.copy(pageKind = BrowsePageKind.UNKNOWN, confidence = 0, reason = "OBSCURED")
        assertEquals(RecoveryTransactionState.RECOVERING, runtime.observeRecoveryPage(unknown))
        val decision = diagnostics.single { it.result == "RECOVERY_ROUTE_SELECTED" }
        assertEquals("DETAIL_DWELL", decision.previousState)
        assertEquals("OBSCURED", decision.reason)
        assertTrue(decision.inputOriginEvidence.orEmpty().contains("imagePending=true"))
        blocked() // lease and READY route still exist, but final mutation must not execute
        assertFalse(runtime.observeDetailFingerprintReadOnly(original, true, 100L, 1000L))
        blocked()
        assertFalse(runtime.observeDetailFingerprintReadOnly(original, false, 100L, 1000L))
        assertFalse(runtime.observeDetailFingerprintReadOnly(original, true, 100L, 1000L))
        blocked()
        assertEquals(pending, runtime.session.imagePagingProgress)
        assertFalse(diagnostics.any { it.result == "IMAGE_VERIFICATION_REARMED" })
        assertTrue(runtime.observeDetailFingerprintReadOnly(original, true, 100L, 1000L))
        assertTrue(diagnostics.any { it.result == "IMAGE_VERIFICATION_REARMED" && it.traceId == decision.traceId })
        assertEquals(RecoveryTransactionState.ACTIVE, runtime.recoveryState())
        val recovered = requireNotNull(runtime.session.imagePagingProgress)
        assertTrue(recovered.awaitingVerification)
        assertEquals(0, recovered.confirmedSwipes)
        assertEquals(1100L, recovered.deadlineAt)
        assertEquals(ImagePagingProgress.Decision.WAIT, recovered.observe(null, 1001L))
        assertEquals(ImagePagingProgress.Decision.WAIT, recovered.observe(ImageSequencePosition(5, 9), 1001L))
        assertEquals(ImagePagingProgress.Decision.VERIFIED, recovered.observe(ImageSequencePosition(6, 9), 1002L))
        val first = runtime.markImagePagingVerified(recovered, 1200L)
        assertTrue(diagnostics.any { it.result == "IMAGE_SWIPE_CONFIRMED" && it.traceId == decision.traceId })
        assertEquals(1, first.confirmedSwipes)
        assertEquals(ImagePagingProgress.Decision.READY, first.observe(ImageSequencePosition(6, 9), 1003L))
        assertEquals(ImagePagingProgress.Decision.FINISH, recovered.observe(ImageSequencePosition(7, 9), 1002L))
        assertEquals(first, runtime.session.imagePagingProgress)
        for (scope in scopes) {
            assertTrue(gate.permits(scope))
            assertEquals(true, gate.withBoundAuthorizedWrite(scope, lease) { true })
        }
        runtime.performStep()
        assertEquals(1, actions)
        touch = true
        assertFalse(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
        touch = false

        // An identical index in a different image window is not proof of the original media.
        runtime.observeRecoveryPage(unknown)
        val other = original.copy(fingerprint = "different-image-window", windowId = 22,
            observedWindow = WindowRef("pkg", "ImageActivity", 2L, 22))
        runtime.session.sourceSnapshot = "original-position"
        assertFalse(runtime.observeDetailFingerprintReadOnly(other, true, 100L, 2000L))
        assertEquals(first, runtime.session.imagePagingProgress)
        assertEquals(original.fingerprint, runtime.session.detailFingerprint)
        assertFalse(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
        assertTrue(runtime.observeDetailFingerprintReadOnly(other, true, 100L, 2000L))
        assertEquals(first, first.resumeVerificationAfterRecovery(other.fingerprint, 2100L))
        assertNull(runtime.session.imagePagingProgress)
        assertEquals(other.fingerprint, runtime.session.detailFingerprint)
        assertEquals("source-feed", runtime.session.sourceFingerprint)
        assertEquals("original-position", runtime.session.sourceSnapshot)
        assertEquals(AccountBrowsePhase.DETAIL_DWELL, runtime.phase)
        assertTrue(diagnostics.any { it.result == "OLD_CHILD_RETIRED" })
        assertTrue(gate.permits(UiWriteScope.GLOBAL_NAVIGATION))
        runtime.performStep()
        assertEquals(2, actions)

        // A genuine feed return still needs the existing position verifier.
        runtime.observeRecoveryPage(unknown)
        val feed = original.copy(pageKind = BrowsePageKind.DYNAMIC_FEED, fingerprint = "feed-return")
        assertFalse(runtime.observeDynamicFeedFingerprintReadOnly("stable-feed", feed, true))
        assertFalse(gate.permits(UiWriteScope.AUTONOMOUS_GESTURE))
        assertTrue(runtime.observeDynamicFeedFingerprintReadOnly("stable-feed", feed, true))
        assertTrue(runtime.canResumeFeedReturn(feed, true))
        assertFalse(runtime.canResumeFeedReturn(feed, false))
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_RETURN)
        runtime.session.deadlineAt = Long.MAX_VALUE
        assertFalse(diagnostics.any { it.result == "FEED_POSITION_VERIFIED" })
        assertEquals(FeedReturnVerificationPolicy.Decision.WAIT,
            runtime.observeFeedReturn("wrong-position", true, false, 2))
        assertEquals(FeedReturnVerificationPolicy.Decision.WAIT,
            runtime.observeFeedReturn("original-position", true, true, 2))
        assertFalse(diagnostics.any { it.result == "FEED_POSITION_VERIFIED" })
        assertEquals(FeedReturnVerificationPolicy.Decision.RESTORED,
            runtime.observeFeedReturn("original-position", true, true, 2))
        assertTrue(diagnostics.any { it.result == "FEED_POSITION_VERIFIED" && it.traceId == decision.traceId })
    }

    // Independent behavior boundaries, retaining the existing regression entry.
    @Test
    fun keepsTheFirstPendingStepInsteadOfReplacingIt() = StepSchedulerFixture().keepsTheFirstPendingStepInsteadOfReplacingIt()

    @Test
    fun cancellationCancelsOnlyTheActiveTaskAndIgnoresLateCallbacks() = StepSchedulerFixture().cancellationCancelsOnlyTheActiveTaskAndIgnoresLateCallbacks()

    @Test
    fun supportsSchedulersThatExecuteTheCallbackImmediately() = StepSchedulerFixture().supportsSchedulersThatExecuteTheCallbackImmediately()

    private class StepSchedulerFixture {
        fun keepsTheFirstPendingStepInsteadOfReplacingIt() {
            val scheduler = ManualTaskScheduler()
            var steps = 0
            val browseScheduler = AccountBrowseScheduler(scheduler, canSchedule = { true }) { steps++ }

            browseScheduler.schedule(100L)
            browseScheduler.schedule(200L)

            assertEquals(1, scheduler.tasks.size)
            assertEquals(100L, scheduler.tasks.single().delayMillis)
            assertEquals(0, steps)
        }

        fun cancellationCancelsOnlyTheActiveTaskAndIgnoresLateCallbacks() {
            val scheduler = ManualTaskScheduler()
            var steps = 0
            val browseScheduler = AccountBrowseScheduler(scheduler, canSchedule = { true }) { steps++ }

            browseScheduler.schedule(100L)
            browseScheduler.cancel()
            browseScheduler.schedule(200L)
            scheduler.run(0, evenIfCancelled = true)

            assertTrue(scheduler.tasks[0].cancelled)
            assertFalse(scheduler.tasks[1].cancelled)
            assertEquals(0, steps)
        }

        fun supportsSchedulersThatExecuteTheCallbackImmediately() {
            var steps = 0
            val immediateScheduler = object : TaskScheduler {
                override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
                    task()
                    return ScheduledTask { }
                }
            }
            val browseScheduler = AccountBrowseScheduler(immediateScheduler, canSchedule = { true }) { steps++ }

            browseScheduler.schedule(-10L)
            browseScheduler.schedule(20L)

            assertEquals(2, steps)
        }

    }

    @Test
    fun concurrentFieldUpdatesAreSerializedWithoutDroppingEitherChange() = SessionStateFixture().concurrentFieldUpdatesAreSerializedWithoutDroppingEitherChange()

    @Test
    fun portWritesReplaceImmutableSnapshotWithoutMutatingPreviouslyReadSnapshot() = SessionStateFixture().portWritesReplaceImmutableSnapshotWithoutMutatingPreviouslyReadSnapshot()

    private class SessionStateFixture {
        fun portWritesReplaceImmutableSnapshotWithoutMutatingPreviouslyReadSnapshot() {
            val owner = AccountBrowseSessionStateOwner()
            val before = owner.snapshot()

            owner.port.pauseReason = "人工接管"
            owner.port.touchActive = true

            val after = owner.snapshot()
            assertNotSame(before, after)
            assertEquals("", before.pauseReason)
            assertEquals(false, before.touchActive)
            assertEquals("人工接管", after.pauseReason)
            assertEquals(true, after.touchActive)
        }

        fun concurrentFieldUpdatesAreSerializedWithoutDroppingEitherChange() {
            val owner = AccountBrowseSessionStateOwner()
            val start = CountDownLatch(1)
            val completed = CountDownLatch(2)
            val first = Thread {
                start.await()
                owner.port.pauseReason = "manual"
                completed.countDown()
            }
            val second = Thread {
                start.await()
                owner.port.feedRefreshWaitReason = "refresh"
                completed.countDown()
            }

            first.start()
            second.start()
            start.countDown()

            assertEquals(true, completed.await(2, TimeUnit.SECONDS))
            assertEquals("manual", owner.snapshot().pauseReason)
            assertEquals("refresh", owner.snapshot().feedRefreshWaitReason)
        }
    }

    @Test
    fun scrollDuringFreedomGestureIsClassifiedAsProgrammatic() = InteractionClassificationFixture().scrollDuringFreedomGestureIsClassifiedAsProgrammatic()

    @Test
    fun detailDwellStartupGraceSuppressesLayoutScrollButLaterScrollRemainsManualCandidate() = InteractionClassificationFixture().detailDwellStartupGraceSuppressesLayoutScrollButLaterScrollRemainsManualCandidate()

    private class InteractionClassificationFixture {
        private val classifier = AccountBrowseInteractionEventClassifier()

        fun scrollDuringFreedomGestureIsClassifiedAsProgrammatic() {
            val context = context(
                phase = AccountBrowsePhase.WAIT_FOR_SCROLL_SETTLE,
                gestureInFlight = true
            )
            assertTrue(
                classifier.isProgrammaticInteractionEvent(
                    AccessibilityEventType.VIEW_SCROLLED,
                    now = 10_000L,
                    context = context
                )
            )
            assertTrue(
                classifier.classifyOrigin(
                    AccessibilityEventType.VIEW_SCROLLED,
                    10_000L,
                    true,
                    context
                ).contains("Freedom 自动滑动确认阶段")
            )
        }

        fun detailDwellStartupGraceSuppressesLayoutScrollButLaterScrollRemainsManualCandidate() {
            val context = context(
                phase = AccountBrowsePhase.DETAIL_DWELL,
                isDetailActivity = true,
                detailDwellStartedAt = 10_000L
            )
            val scrollEvent = AccessibilityEventType.VIEW_SCROLLED
            assertTrue(
                classifier.startupScrollSuppressionLog(scrollEvent, 11_999L, true, context)
                    ?.contains("动态详情刚确认载入") == true
            )
            assertEquals(null, classifier.startupScrollSuppressionLog(scrollEvent, 12_000L, true, context))
            val origin = classifier.classifyOrigin(scrollEvent, 12_000L, true, context)
            assertTrue(origin.contains("来源未知"))
            assertTrue(origin.contains("不认定为人工操作"))
            val event = AccessibilityEventEnvelope(
                scrollEvent, "pkg", "RecyclerView", emptySet(), 12_000L, emptyList(), null, null
            )
            val diagnostic = AccountBrowseInteractionEvidenceClassifier(classifier)
            val rawEarly = AccessibilityEventEnvelope(
                scrollEvent, "pkg", "RecyclerView", emptySet(), 11_999L, emptyList(), null, null
            )
            val earlyOriginDecision = com.freedom.core.accessibility.events.InputOriginClassifier()
                .classify(rawEarly, "DetailActivity", 0L, "pkg")
            assertEquals(com.freedom.core.accessibility.events.InputOrigin.APPLICATION_INTERNAL, earlyOriginDecision.origin)
            val classifiedEarly = rawEarly.copy(inputOriginDecision = earlyOriginDecision)
            val early = diagnostic.classifyTargetEvent(classifiedEarly, 11_999L, true, context, 0L, "")
            assertEquals("STARTUP_OR_LAYOUT_EVENT", early.category)
            assertFalse(classifier.requiresInteractionRecheck(classifiedEarly, 11_999L, context))
            assertTrue(classifier.requiresInteractionRecheck(rawEarly, 11_999L, context))
            assertEquals("UNATTRIBUTED_TARGET_SCROLL",
                diagnostic.classifyTargetEvent(rawEarly, 11_999L, true, context, 0L, "").category)
            assertTrue(classifier.requiresInteractionRecheck(classifiedEarly, 11_999L,
                context.copy(lastGlobalTouchEventAt = 11_990L, lastGlobalTouchDuringGesture = true)))
            val late = diagnostic.classifyTargetEvent(event, 12_000L, true, context, 0L, "")
            assertEquals("UNATTRIBUTED_TARGET_SCROLL", late.category)
            assertFalse(late.hasIndependentTouchEvidence)
            assertTrue(classifier.isUnattributedObservationHint(event, late, false))
            assertFalse(classifier.isUnattributedObservationHint(event, late, true))
        }

        private fun context(
            phase: AccountBrowsePhase = AccountBrowsePhase.IDLE,
            isMainActivity: Boolean = false,
            isDetailActivity: Boolean = false,
            touchActive: Boolean = false,
            lastGlobalTouchEventAt: Long = 0L,
            lastGlobalTouchEventName: String = "TYPE_TOUCH_INTERACTION_END",
            lastGlobalTouchDuringGesture: Boolean = false,
            gestureInFlight: Boolean = false,
            ignoreManualEventsUntil: Long = 0L,
            programmaticActionLabel: String = "",
            programmaticActionKind: AccountBrowseActionKind = AccountBrowseActionKind.NONE,
            dynamicTabWaitStartedAt: Long = 0L,
            feedRefreshRecoveryActive: Boolean = false,
            detailDwellStartedAt: Long = 0L,
            feedRefreshActionAt: Long = 0L
        ) = AccountBrowseInteractionContext(
            phase = phase,
            isMainActivity = isMainActivity,
            isDetailActivity = isDetailActivity,
            touchActive = touchActive,
            lastGlobalTouchEventAt = lastGlobalTouchEventAt,
            lastGlobalTouchEventName = lastGlobalTouchEventName,
            lastGlobalTouchDuringGesture = lastGlobalTouchDuringGesture,
            gestureInFlight = gestureInFlight,
            ignoreManualEventsUntil = ignoreManualEventsUntil,
            programmaticActionLabel = programmaticActionLabel,
            programmaticActionKind = programmaticActionKind,
            dynamicTabWaitStartedAt = dynamicTabWaitStartedAt,
            feedRefreshRecoveryActive = feedRefreshRecoveryActive,
            detailDwellStartedAt = detailDwellStartedAt,
            feedRefreshActionAt = feedRefreshActionAt
        )
    }

    @Test
    fun programmaticScrollWithIndependentTouchIsLoggedAsOverlappingEvidence() = InteractionEvidenceFixture().programmaticScrollWithIndependentTouchIsLoggedAsOverlappingEvidence()

    @Test
    fun pageTransitionAfterCloseCandidateDoesNotClaimAdWasClosed() = InteractionEvidenceFixture().pageTransitionAfterCloseCandidateDoesNotClaimAdWasClosed()

    private class InteractionEvidenceFixture {
        private val classifier = AccountBrowseInteractionEvidenceClassifier()

        fun programmaticScrollWithIndependentTouchIsLoggedAsOverlappingEvidence() {
            val result = classifier.classifyTargetEvent(
                event(AccessibilityEventType.VIEW_SCROLLED),
                now = 10_500L,
                isRecyclerView = true,
                context(phase = AccountBrowsePhase.WAIT_FOR_SCROLL_SETTLE,
                    lastGlobalTouchEventAt = 10_200L,
                    lastGlobalTouchEventName = "TYPE_TOUCH_INTERACTION_START",
                    lastGlobalTouchDuringGesture = false),
                lastProgrammaticScrollAt = 10_000L,
                lastProgrammaticScrollLabel = "Freedom dispatchGesture 自动坐标滑动"
            )

            assertEquals("PROGRAMMATIC_ACTION_ASSOCIATED", result.category)
            assertTrue(result.description.contains("近期独立全局触摸证据"))
            assertTrue(result.description.contains("无法区分"))
        }

        fun pageTransitionAfterCloseCandidateDoesNotClaimAdWasClosed() {
            val result = classifier.describePageTransition(
                now = 12_000L,
                lastGlobalTouchEventAt = 0L,
                lastGlobalTouchEventName = "",
                lastGlobalTouchDuringGesture = false,
                lastTargetInteractionAt = 11_500L,
                lastTargetInteractionKind = AccountBrowseInteractionKind.CLOSE_CONTROL_CLICK_UNCONFIRMED,
                lastTargetInteractionDescription = "关闭语义控件点击候选"
            )

            assertTrue(result.contains("疑似关闭控件点击后的页面变化"))
            assertTrue(result.contains("不能确认是广告关闭"))
        }

        private fun context(
            phase: AccountBrowsePhase = AccountBrowsePhase.WAIT_FOR_FEED_STABLE,
            touchActive: Boolean = false,
            lastGlobalTouchEventAt: Long = 0L,
            lastGlobalTouchEventName: String = "TYPE_TOUCH_INTERACTION_END",
            lastGlobalTouchDuringGesture: Boolean = false,
            gestureInFlight: Boolean = false,
            ignoreManualEventsUntil: Long = 0L,
            programmaticActionLabel: String = "",
            programmaticActionKind: AccountBrowseActionKind = AccountBrowseActionKind.NONE,
            dynamicTabWaitStartedAt: Long = 0L
        ) = AccountBrowseInteractionContext(
            phase = phase,
            isMainActivity = true,
            isDetailActivity = false,
            touchActive = touchActive,
            lastGlobalTouchEventAt = lastGlobalTouchEventAt,
            lastGlobalTouchEventName = lastGlobalTouchEventName,
            lastGlobalTouchDuringGesture = lastGlobalTouchDuringGesture,
            gestureInFlight = gestureInFlight,
            ignoreManualEventsUntil = ignoreManualEventsUntil,
            programmaticActionLabel = programmaticActionLabel,
            programmaticActionKind = programmaticActionKind,
            dynamicTabWaitStartedAt = dynamicTabWaitStartedAt,
            feedRefreshRecoveryActive = false,
            detailDwellStartedAt = 0L,
            feedRefreshActionAt = 0L
        )

        private fun event(
            type: AccessibilityEventType,
            source: AccessibilitySourceSnapshot? = null
        ) = AccessibilityEventEnvelope(
            type = type,
            packageName = "com.immomo.momo",
            className = source?.className ?: "androidx.recyclerview.widget.RecyclerView",
            contentChanges = emptySet(),
            eventTimeMillis = 0L,
            eventText = emptyList(),
            contentDescription = null,
            source = source
        )

        private fun source(
            viewId: String = "",
            text: String? = null,
            description: String? = null
        ) = AccessibilitySourceSnapshot(
            className = "android.widget.ImageButton",
            viewId = viewId,
            text = text,
            contentDescription = description,
            bounds = null,
            clickable = true,
            longClickable = false,
            scrollable = false,
            editable = false
        )
    }

    @Test
    fun rejectsMissingMalformedImpossibleAndOverflowingCounters() = ImageIndexFixture().rejectsMissingMalformedImpossibleAndOverflowingCounters()

    @Test
    fun acceptsOnlyUniqueValidLabelAndPreservesWindowEvidence() = ImageIndexFixture().acceptsOnlyUniqueValidLabelAndPreservesWindowEvidence()

    private class ImageIndexFixture {
        private val window = WindowRef("com.immomo.momo", "ImageBrowser", 7L, 2430)

        fun rejectsMissingMalformedImpossibleAndOverflowingCounters() {
            listOf("", " ", "0/9", "1/0", "10/9", "-1/9", "1/-9",
                "3", "3/5/7", "3.0/5", "image 3/5", "3/5 pictures", "3/  ",
                "2147483648/2147483648", "1/9999999999999999999999").forEach {
                assertNull(it, ImageSequencePosition.parse(it))
            }
        }

        fun acceptsOnlyUniqueValidLabelAndPreservesWindowEvidence() {
            val result = ImageIndexReadResult.fromVisibleLabels(listOf("8/9"), "window-7", window)
            assertEquals(ImageIndexReadResult.Confirmed(ImageSequencePosition(8, 9), "window-7", window), result)
            assertEquals(ImageIndexReadResult.Unavailable(ImageIndexUnavailableReason.INDEX_MISSING),
                ImageIndexReadResult.fromVisibleLabels(emptyList(), "window-7", window))
            assertEquals(ImageIndexReadResult.Unavailable(ImageIndexUnavailableReason.INDEX_INVALID),
                ImageIndexReadResult.fromVisibleLabels(listOf("10/9"), "window-7", window))
            for (labels in listOf(listOf("8/9", "7/9"), listOf("8/9", "8/9"))) {
                assertEquals(ImageIndexReadResult.Unavailable(ImageIndexUnavailableReason.INDEX_AMBIGUOUS),
                    ImageIndexReadResult.fromVisibleLabels(labels, "window-7", window))
            }
            assertEquals(ImageIndexReadResult.Unavailable(ImageIndexUnavailableReason.WINDOW_NOT_CONFIRMED),
                ImageIndexReadResult.fromVisibleLabels(listOf("8/9"), "", window))
            assertEquals(ImageIndexReadResult.Unavailable(ImageIndexUnavailableReason.WINDOW_NOT_CONFIRMED),
                ImageIndexReadResult.fromVisibleLabels(listOf("8/9"), "window-7", window.copy(windowId = -1)))
        }
    }

    @Test
    fun singleImageDoesNotProduceAPlan() = ImagePlanFixture().singleImageDoesNotProduceAPlan()

    @Test
    fun allPositionsStayWithinSequenceAndSeededPlansAreRepeatable() = ImagePlanFixture().allPositionsStayWithinSequenceAndSeededPlansAreRepeatable()

    @Test
    fun maximumRepresentableSequenceDoesNotOverflow() = ImagePlanFixture().maximumRepresentableSequenceDoesNotOverflow()

    private class ImagePlanFixture {
        fun singleImageDoesNotProduceAPlan() {
            assertNull(ImageBrowsePlanningPolicy.plan(ImageSequencePosition(1, 1), Random(42)))
        }

        fun allPositionsStayWithinSequenceAndSeededPlansAreRepeatable() {
            for (total in 2..24) {
                for (current in 1..total) {
                    val position = ImageSequencePosition(current, total)
                    repeat(16) { seed ->
                        val plan = requireNotNull(ImageBrowsePlanningPolicy.plan(position, Random(seed)))
                        assertEquals(plan, ImageBrowsePlanningPolicy.plan(position, Random(seed)))
                        assertEquals(maxOf(current - 1, total - current), plan.maxSwipes)
                        assertTrue(plan.swipeCount in 1..plan.maxSwipes)
                        assertTrue(plan.expectedEndIndex in 1..total)
                        val expected = if (plan.direction == ImageSwipeDirection.RIGHT) {
                            current - plan.swipeCount
                        } else current + plan.swipeCount
                        assertEquals(expected, plan.expectedEndIndex)
                    }
                }
            }
        }

        fun maximumRepresentableSequenceDoesNotOverflow() {
            for (current in listOf(1, Int.MAX_VALUE, 1_073_741_824)) {
                val position = ImageSequencePosition(current, Int.MAX_VALUE)
                repeat(64) { seed ->
                    val plan = requireNotNull(ImageBrowsePlanningPolicy.plan(position, Random(seed)))
                    assertTrue(plan.swipeCount in 1..plan.maxSwipes)
                    assertTrue(plan.expectedEndIndex in 1..Int.MAX_VALUE)
                }
            }
        }
    }

    @Test
    fun fiveOfEightMatchingRowsAreBelowTheSeventyPercentThreshold() = ReturnPositionFixture().fiveOfEightMatchingRowsAreBelowTheSeventyPercentThreshold()

    @Test
    fun sixOfEightMatchingRowsMeetTheSeventyPercentThreshold() = ReturnPositionFixture().sixOfEightMatchingRowsMeetTheSeventyPercentThreshold()

    private class ReturnPositionFixture {
        private val expectedLines = listOf(
            "TextView:动态内容一@0,300,400,420",
            "TextView:动态内容二@0,430,400,550",
            "TextView:动态内容三@0,560,400,680",
            "TextView:动态内容四@0,690,400,810",
            "TextView:动态内容五@0,820,400,940",
            "TextView:动态内容六@0,950,400,1070",
            "TextView:动态内容七@0,1080,400,1200",
            "TextView:动态内容八@0,1210,400,1330"
        )

        fun fiveOfEightMatchingRowsAreBelowTheSeventyPercentThreshold() {
            assertFalse(
                FeedPositionMatcher.isPositionRestored(
                    expectedSnapshot = snapshot(expectedLines),
                    currentSnapshot = snapshot(expectedLines.take(5)),
                    minimumMatches = 3,
                    matchRatio = 0.70
                )
            )
        }

        fun sixOfEightMatchingRowsMeetTheSeventyPercentThreshold() {
            assertTrue(
                FeedPositionMatcher.isPositionRestored(
                    expectedSnapshot = snapshot(expectedLines),
                    currentSnapshot = snapshot(expectedLines.take(6)),
                    minimumMatches = 3,
                    matchRatio = 0.70
                )
            )
        }

        private fun snapshot(lines: List<String>): String = lines.joinToString(" | ")
    }

    @Test
    fun changedSnapshotStartsANewStabilitySequence() = ReturnStabilityFixture().changedSnapshotStartsANewStabilitySequence()

    @Test
    fun nonFeedPageResetsPreviousMatchingSample() = ReturnStabilityFixture().nonFeedPageResetsPreviousMatchingSample()

    private class ReturnStabilityFixture {
        fun changedSnapshotStartsANewStabilitySequence() {
            val state = FeedReturnStability.update(
                previousSnapshot = "feed-A",
                previousSamples = 1,
                currentSnapshot = "feed-B",
                isFeedPage = true,
                positionMatches = true,
                requiredSamples = 2
            )

            assertEquals("feed-B", state.lastSnapshot)
            assertEquals(1, state.stableSamples)
            assertFalse(state.isStable)
        }

        fun nonFeedPageResetsPreviousMatchingSample() {
            val state = FeedReturnStability.update(
                previousSnapshot = "feed-A",
                previousSamples = 1,
                currentSnapshot = "detail-page",
                isFeedPage = false,
                positionMatches = false,
                requiredSamples = 2
            )

            assertEquals("", state.lastSnapshot)
            assertEquals(0, state.stableSamples)
            assertFalse(state.isStable)
        }
    }

    @Test
    fun noListChangeAndUnchangedSnapshotIsNotRefreshEvidence() = RefreshEvidenceFixture().noListChangeAndUnchangedSnapshotIsNotRefreshEvidence()

    @Test
    fun oneContentChangeWithoutSnapshotChangeIsInsufficient() = RefreshEvidenceFixture().oneContentChangeWithoutSnapshotChangeIsInsufficient()

    @Test
    fun repeatedRecyclerContentChangesCanConfirmReloadWhenSnapshotIsUnchanged() = RefreshEvidenceFixture().repeatedRecyclerContentChangesCanConfirmReloadWhenSnapshotIsUnchanged()

    @Test
    fun firstExpiredAttemptRequestsOneRetry() = RefreshEvidenceFixture().firstExpiredAttemptRequestsOneRetry()

    @Test
    fun secondExpiredAttemptRequiresSafePause() = RefreshEvidenceFixture().secondExpiredAttemptRequiresSafePause()

    private class RefreshEvidenceFixture {
        fun noListChangeAndUnchangedSnapshotIsNotRefreshEvidence() {
            assertFalse(
                FeedRefreshVerificationPolicy.hasReloadEvidence(
                    snapshotChanged = false,
                    recyclerContentChangeEvents = 0
                )
            )
        }

        fun repeatedRecyclerContentChangesCanConfirmReloadWhenSnapshotIsUnchanged() {
            assertTrue(
                FeedRefreshVerificationPolicy.hasReloadEvidence(
                    snapshotChanged = false,
                    recyclerContentChangeEvents = 2
                )
            )
        }

        fun oneContentChangeWithoutSnapshotChangeIsInsufficient() {
            assertFalse(
                FeedRefreshVerificationPolicy.hasReloadEvidence(
                    snapshotChanged = false,
                    recyclerContentChangeEvents = 1
                )
            )
        }

        fun firstExpiredAttemptRequestsOneRetry() {
            assertEquals(
                FeedRefreshVerificationPolicy.TimeoutAction.RETRY,
                FeedRefreshVerificationPolicy.timeoutAction(
                    completedAttempts = 1,
                    maxAttempts = 2
                )
            )
        }

        fun secondExpiredAttemptRequiresSafePause() {
            assertEquals(
                FeedRefreshVerificationPolicy.TimeoutAction.SAFE_PAUSE,
                FeedRefreshVerificationPolicy.timeoutAction(
                    completedAttempts = 2,
                    maxAttempts = 2
                )
            )
        }
    }
}

class AccountBrowseInteractionEventClassifierTest {
    private val classifier = AccountBrowseInteractionEventClassifier()

    @Test
    fun trackedInteractionEventsIncludeClickAndScrollButNotWindowContentChange() {
        assertTrue(classifier.isTrackedInteractionEvent(AccessibilityEventType.VIEW_CLICKED))
        assertTrue(classifier.isTrackedInteractionEvent(AccessibilityEventType.VIEW_SCROLLED))
        assertFalse(classifier.isTrackedInteractionEvent(AccessibilityEventType.WINDOW_CONTENT_CHANGED))
    }


    @Test
    fun dynamicTabStartupScrollIsSuppressedOnlyDuringGracePeriodWithoutTouchEvidence() {
        val context = context(
            phase = AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB,
            isMainActivity = true,
            dynamicTabWaitStartedAt = 1_000L
        )
        val scrollEvent = AccessibilityEventType.VIEW_SCROLLED
        assertTrue(
            classifier.startupScrollSuppressionLog(scrollEvent, 2_000L, true, context)
                ?.contains("没有独立触摸证据") == true
        )
        assertEquals(null, classifier.startupScrollSuppressionLog(scrollEvent, 3_001L, true, context))
        assertEquals(
            null,
            classifier.startupScrollSuppressionLog(
                scrollEvent,
                2_000L,
                true,
                context.copy(touchActive = true)
            )
        )
    }


    @Test
    fun coordinateTapOnlySuppressesClicksInsideItsProgrammaticWindow() {
        val context = context(
            phase = AccountBrowsePhase.WAIT_FOR_CARD_OPEN,
            ignoreManualEventsUntil = 5_000L,
            programmaticActionLabel = "renamed display label",
            programmaticActionKind = AccountBrowseActionKind.TAP
        )
        assertTrue(
            classifier.isProgrammaticInteractionEvent(
                AccessibilityEventType.VIEW_CLICKED,
                now = 4_999L,
                context = context
            )
        )
        assertFalse(
            classifier.isProgrammaticInteractionEvent(
                AccessibilityEventType.VIEW_CLICKED,
                now = 5_000L,
                context = context
            )
        )
    }

    @Test
    fun coordinateDoubleTapOnlySuppressesClicksInsideItsProgrammaticWindow() {
        val context = context(
            phase = AccountBrowsePhase.VERIFY_DYNAMIC_FEED_REFRESH,
            ignoreManualEventsUntil = 8_000L,
            programmaticActionLabel = "renamed double tap",
            programmaticActionKind = AccountBrowseActionKind.DOUBLE_TAP
        )
        assertTrue(
            classifier.isProgrammaticInteractionEvent(
                AccessibilityEventType.VIEW_CLICKED,
                now = 7_999L,
                context = context
            )
        )
        assertFalse(
            classifier.isProgrammaticInteractionEvent(
                AccessibilityEventType.VIEW_CLICKED,
                now = 8_000L,
                context = context
            )
        )
    }

    private fun context(
        phase: AccountBrowsePhase = AccountBrowsePhase.IDLE,
        isMainActivity: Boolean = false,
        isDetailActivity: Boolean = false,
        touchActive: Boolean = false,
        lastGlobalTouchEventAt: Long = 0L,
        lastGlobalTouchEventName: String = "TYPE_TOUCH_INTERACTION_END",
        lastGlobalTouchDuringGesture: Boolean = false,
        gestureInFlight: Boolean = false,
        ignoreManualEventsUntil: Long = 0L,
        programmaticActionLabel: String = "",
        programmaticActionKind: AccountBrowseActionKind = AccountBrowseActionKind.NONE,
        dynamicTabWaitStartedAt: Long = 0L,
        feedRefreshRecoveryActive: Boolean = false,
        detailDwellStartedAt: Long = 0L,
        feedRefreshActionAt: Long = 0L
    ) = AccountBrowseInteractionContext(
        phase = phase,
        isMainActivity = isMainActivity,
        isDetailActivity = isDetailActivity,
        touchActive = touchActive,
        lastGlobalTouchEventAt = lastGlobalTouchEventAt,
        lastGlobalTouchEventName = lastGlobalTouchEventName,
        lastGlobalTouchDuringGesture = lastGlobalTouchDuringGesture,
        gestureInFlight = gestureInFlight,
        ignoreManualEventsUntil = ignoreManualEventsUntil,
        programmaticActionLabel = programmaticActionLabel,
        programmaticActionKind = programmaticActionKind,
        dynamicTabWaitStartedAt = dynamicTabWaitStartedAt,
        feedRefreshRecoveryActive = feedRefreshRecoveryActive,
        detailDwellStartedAt = detailDwellStartedAt,
        feedRefreshActionAt = feedRefreshActionAt
    )
}

class AccountBrowseInteractionEvidenceClassifierTest {
    private val classifier = AccountBrowseInteractionEvidenceClassifier()



    @Test
    fun startupListLayoutScrollIsLoggedAsStartupEvidenceNotManualCandidate() {
        val result = classifier.classifyTargetEvent(
            event = event(AccessibilityEventType.VIEW_SCROLLED).copy(inputOriginDecision =
                com.freedom.core.accessibility.events.InputOriginDecision(
                    com.freedom.core.accessibility.events.InputOrigin.APPLICATION_INTERNAL,
                    com.freedom.core.accessibility.events.InputOriginEvidence.TARGET_APPLICATION_CONTROL_FEEDBACK)),
            now = 2_000L,
            isRecyclerView = true,
            context = context(
                phase = AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB,
                dynamicTabWaitStartedAt = 1_000L
            ),
            lastProgrammaticScrollAt = 0L,
            lastProgrammaticScrollLabel = ""
        )

        assertEquals("STARTUP_OR_LAYOUT_EVENT", result.category)
        assertTrue(result.description.contains("不触发暂停"))
    }

    @Test
    fun closeSemanticClickWithRecentTouchIsOnlyACorrelatedCloseCandidate() {
        val result = classifier.classifyTargetEvent(
            event = event(
                type = AccessibilityEventType.VIEW_CLICKED,
                source = source(viewId = "momo:id/btn_close", text = "关闭")
            ),
            now = 10_000L,
            isRecyclerView = false,
            context = context(lastGlobalTouchEventAt = 9_800L),
            lastProgrammaticScrollAt = 0L,
            lastProgrammaticScrollLabel = ""
        )

        assertEquals("TOUCH_CORRELATED_CLOSE_CONTROL_CLICK", result.category)
        assertTrue(result.hasIndependentTouchEvidence)
        assertTrue(result.isCloseControlCandidate)
        assertTrue(result.description.contains("不能确认是否关闭了广告"))
    }

    @Test
    fun closeSemanticClickWithoutTouchIsNotAssertedAsHumanOrAdClose() {
        val result = classifier.classifyTargetEvent(
            event = event(
                type = AccessibilityEventType.VIEW_CLICKED,
                source = source(viewId = "web_close_icon", description = "Close")
            ),
            now = 10_000L,
            isRecyclerView = false,
            context = context(),
            lastProgrammaticScrollAt = 0L,
            lastProgrammaticScrollLabel = ""
        )

        assertEquals("CLOSE_CONTROL_CLICK_UNCONFIRMED", result.category)
        assertTrue(!result.hasIndependentTouchEvidence)
        assertTrue(result.description.contains("不能确认是否关闭了广告"))
    }

    @Test
    fun recyclerScrollWithRecentGlobalTouchIsTouchCorrelated() {
        val result = classifier.classifyTargetEvent(
            event = event(AccessibilityEventType.VIEW_SCROLLED),
            now = 10_000L,
            isRecyclerView = true,
            context = context(lastGlobalTouchEventAt = 9_500L),
            lastProgrammaticScrollAt = 9_800L,
            lastProgrammaticScrollLabel = "Freedom dispatchGesture 自动坐标滑动"
        )

        assertEquals("TOUCH_CORRELATED_SCROLL", result.category)
        assertTrue(result.hasIndependentTouchEvidence)
    }

    @Test
    fun touchSignalGeneratedDuringFreedomGestureIsNotIndependentTouchEvidence() {
        val result = classifier.classifyTargetEvent(
            event = event(AccessibilityEventType.VIEW_SCROLLED),
            now = 10_000L,
            isRecyclerView = true,
            context = context(
                lastGlobalTouchEventAt = 9_900L,
                lastGlobalTouchDuringGesture = true
            ),
            lastProgrammaticScrollAt = 0L,
            lastProgrammaticScrollLabel = ""
        )

        assertEquals("UNATTRIBUTED_TARGET_SCROLL", result.category)
        assertTrue(!result.hasIndependentTouchEvidence)
        assertTrue(result.hasTouchOverlap)
        assertFalse(AccountBrowseInteractionEventClassifier().isUnattributedObservationHint(
            event(AccessibilityEventType.VIEW_SCROLLED), result, false))
    }

    @Test
    fun scrollAfterProgrammaticDiagnosticWindowIsMarkedPossibleButNotSuppressed() {
        val result = classifier.classifyTargetEvent(
            event = event(AccessibilityEventType.VIEW_SCROLLED),
            now = 13_000L,
            isRecyclerView = true,
            context = context(
                phase = AccountBrowsePhase.WAIT_FOR_FEED_STABLE,
                ignoreManualEventsUntil = 11_000L,
                programmaticActionLabel = "renamed scroll",
                programmaticActionKind = AccountBrowseActionKind.SWIPE
            ),
            lastProgrammaticScrollAt = 10_000L,
            lastProgrammaticScrollLabel = "Freedom dispatchGesture 自动坐标滑动"
        )

        assertEquals("POSSIBLE_DELAYED_PROGRAMMATIC_SCROLL", result.category)
        assertTrue(result.description.contains("来源仍未知"))
        assertTrue(result.description.contains("不据此认定为人工操作或自主动作"))
    }

    @Test
    fun uncorrelatedRecyclerScrollRemainsUnknownCandidate() {
        val result = classifier.classifyTargetEvent(
            event = event(AccessibilityEventType.VIEW_SCROLLED),
            now = 20_000L,
            isRecyclerView = true,
            context = context(),
            lastProgrammaticScrollAt = 0L,
            lastProgrammaticScrollLabel = ""
        )

        assertEquals("UNATTRIBUTED_TARGET_SCROLL", result.category)
        assertTrue(result.description.contains("来源未知"))
        assertTrue(result.description.contains("仅用于安全复核"))
    }


    @Test
    fun pageTransitionAfterTouchOnlyReportsTemporalCorrelation() {
        val result = classifier.describePageTransition(
            now = 12_000L,
            lastGlobalTouchEventAt = 11_700L,
            lastGlobalTouchEventName = "TYPE_TOUCH_INTERACTION_END",
            lastGlobalTouchDuringGesture = false,
            lastTargetInteractionAt = 0L,
            lastTargetInteractionKind = null,
            lastTargetInteractionDescription = ""
        )

        assertTrue(result.contains("全局触摸事件"))
        assertTrue(result.contains("无法定位具体按钮"))
    }

    @Test
    fun pageTransitionWithoutRecentEvidenceIsUnknown() {
        val result = classifier.describePageTransition(
            now = 20_000L,
            lastGlobalTouchEventAt = 0L,
            lastGlobalTouchEventName = "",
            lastGlobalTouchDuringGesture = false,
            lastTargetInteractionAt = 0L,
            lastTargetInteractionKind = null,
            lastTargetInteractionDescription = ""
        )

        assertTrue(result.contains("来源未知"))
    }

    private fun context(
        phase: AccountBrowsePhase = AccountBrowsePhase.WAIT_FOR_FEED_STABLE,
        touchActive: Boolean = false,
        lastGlobalTouchEventAt: Long = 0L,
        lastGlobalTouchEventName: String = "TYPE_TOUCH_INTERACTION_END",
        lastGlobalTouchDuringGesture: Boolean = false,
        gestureInFlight: Boolean = false,
        ignoreManualEventsUntil: Long = 0L,
        programmaticActionLabel: String = "",
        programmaticActionKind: AccountBrowseActionKind = AccountBrowseActionKind.NONE,
        dynamicTabWaitStartedAt: Long = 0L
    ) = AccountBrowseInteractionContext(
        phase = phase,
        isMainActivity = true,
        isDetailActivity = false,
        touchActive = touchActive,
        lastGlobalTouchEventAt = lastGlobalTouchEventAt,
        lastGlobalTouchEventName = lastGlobalTouchEventName,
        lastGlobalTouchDuringGesture = lastGlobalTouchDuringGesture,
        gestureInFlight = gestureInFlight,
        ignoreManualEventsUntil = ignoreManualEventsUntil,
        programmaticActionLabel = programmaticActionLabel,
        programmaticActionKind = programmaticActionKind,
        dynamicTabWaitStartedAt = dynamicTabWaitStartedAt,
        feedRefreshRecoveryActive = false,
        detailDwellStartedAt = 0L,
        feedRefreshActionAt = 0L
    )

    private fun event(
        type: AccessibilityEventType,
        source: AccessibilitySourceSnapshot? = null
    ) = AccessibilityEventEnvelope(
        type = type,
        packageName = "com.immomo.momo",
        className = source?.className ?: "androidx.recyclerview.widget.RecyclerView",
        contentChanges = emptySet(),
        eventTimeMillis = 0L,
        eventText = emptyList(),
        contentDescription = null,
        source = source
    )

    private fun source(
        viewId: String = "",
        text: String? = null,
        description: String? = null
    ) = AccessibilitySourceSnapshot(
        className = "android.widget.ImageButton",
        viewId = viewId,
        text = text,
        contentDescription = description,
        bounds = null,
        clickable = true,
        longClickable = false,
        scrollable = false,
        editable = false
    )
}

class AccountBrowseInteractionPolicyTest {
    private val policy = AccountBrowseInteractionPolicy()

    @Test
    fun reservedTaskSlotNeverAuthorizesAutomaticStepsDuringRecovery() {
        for (recoveryState in RecoveryTransactionState.values().filter {
            it != RecoveryTransactionState.ACTIVE
        }) {
            assertFalse(
                "Recovery state $recoveryState cannot authorize browsing actions",
                policy.mayPerformAutomaticStep(
                    sessionEnabled = true,
                    touchActive = false,
                    phase = AccountBrowsePhase.WAIT_FOR_LIST_SCROLL,
                    recoveryState = recoveryState
                )
            )
        }
    }

    @Test
    fun preservesExistingAutomaticInteractionGate() {
        assertTrue(
            policy.mayPerformAutomaticStep(
                sessionEnabled = true,
                touchActive = false,
                phase = AccountBrowsePhase.WAIT_FOR_LIST_SCROLL,
                recoveryState = RecoveryTransactionState.ACTIVE
            )
        )
        assertFalse(
            policy.mayPerformAutomaticStep(
                sessionEnabled = true,
                touchActive = true,
                phase = AccountBrowsePhase.WAIT_FOR_LIST_SCROLL,
                recoveryState = RecoveryTransactionState.ACTIVE
            )
        )
        assertFalse(
            policy.mayPerformAutomaticStep(
                sessionEnabled = true,
                touchActive = false,
                phase = AccountBrowsePhase.WAIT_FOR_FEED_STABLE,
                recoveryState = RecoveryTransactionState.VERIFYING
            )
        )
    }
}

class AccountBrowseSchedulerTest {
    @Test
    fun refusesToScheduleWhenTheEligibilityGateIsClosed() {
        val scheduler = ManualTaskScheduler()
        val browseScheduler = AccountBrowseScheduler(scheduler, canSchedule = { false }) {}

        browseScheduler.schedule(100L)

        assertEquals(0, scheduler.tasks.size)
    }


    @Test
    fun clearsPendingBeforeRunningTheStepAndAllowsTheNextSchedule() {
        val scheduler = ManualTaskScheduler()
        var steps = 0
        val browseScheduler = AccountBrowseScheduler(scheduler, canSchedule = { true }) { steps++ }

        browseScheduler.schedule(100L)
        scheduler.run(0)
        browseScheduler.schedule(200L)

        assertEquals(1, steps)
        assertEquals(2, scheduler.tasks.size)
    }

    @Test
    fun schedulerRejectionClearsThePendingBrowseHandleAndCanBeRetried() {
        var reject = true
        val queued = mutableListOf<() -> Unit>()
        val rejecting = object : com.freedom.core.runtime.TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): com.freedom.core.runtime.ScheduledTask {
                if (reject) throw java.util.concurrent.RejectedExecutionException("looper stopped")
                queued += task
                return com.freedom.core.runtime.ScheduledTask { queued.remove(task) }
            }
        }
        val browseScheduler = AccountBrowseScheduler(rejecting, canSchedule = { true }) {}

        try {
            browseScheduler.schedule(100L)
            throw AssertionError("rejected schedule must propagate")
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            assertEquals("pending=false,token=NONE", browseScheduler.diagnosticState())
        }

        reject = false
        browseScheduler.schedule(100L)
        assertEquals("pending=true,token=2", browseScheduler.diagnosticState())
        assertEquals(1, queued.size)
    }



}

class AccountBrowseStateMachineTest {
    @Test
    fun ownsPhaseTransitionsAndReset() {
        val machine = AccountBrowseStateMachine()

        assertEquals(AccountBrowsePhase.IDLE, machine.phase)
        machine.transitionTo(AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB)
        assertEquals(AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB, machine.phase)

        machine.reset()
        assertEquals(AccountBrowsePhase.IDLE, machine.phase)
    }
}

class DetailDwellScrollPolicyTest {
    @Test
    fun perScreenReadingIntervalSurvivesLongVisitsAndSuspension() {
        var wait = BrowseReadingWait()
        repeat(10) { index -> wait = wait.start(index * 10_000L, 10_000) }
        assertEquals(100_000L, wait.dueAt)
        val paused = wait.suspend(96_000)
        assertEquals(4_000L, paused.suspendedMs)
        assertEquals(4_000L, paused.remainingAt(190_000))
        wait = paused.resume(190_000)
        assertEquals(194_000L, wait.dueAt)
        assertEquals(202_000L, wait.start(194_000L, 8_000).dueAt)
    }

    @Test
    fun readingTierUsesConfirmedLowerBoundsAndInclusiveThresholds() {
        val window = com.freedom.core.accessibility.api.WindowRef("social", "Detail", 1, 2)
        val request = BrowseContentRequest(
            BrowsePageKind.DETAIL, "detail", window, 1, 1
        )
        val viewport = com.freedom.core.accessibility.api.ScreenRect(0, 0, 720, 1400)
        val unknown = BrowseContentCount.Unknown.MISSING
        val base = BrowseContentEvidence.Detail(
            request, viewport, 39, 0, unknown, canContinue = true, endVisible = false, contentSignature = "anon"
        )
        assertEquals(DetailReadingTier.SIMPLE, DetailReadingTier.from(null))
        for ((nodes, tier) in listOf(
            39 to DetailReadingTier.SIMPLE, 40 to DetailReadingTier.MODERATE,
            74 to DetailReadingTier.MODERATE, 75 to DetailReadingTier.RICH,
            109 to DetailReadingTier.RICH, 110 to DetailReadingTier.VERY_RICH
        )) {
            assertEquals(tier, DetailReadingTier.from(base.copy(bodyNodes = nodes)))
        }
        assertEquals(DetailReadingTier.RICH, DetailReadingTier.from(base.copy(
            bodyNodes = 49, commentNodes = 41,
            commentCount = BrowseContentCount.Known(51)
        )))
    }

    private fun assertDwellScrollDecision(
        expected: Boolean,
        isScrollEvent: Boolean,
        isDetailActivity: Boolean,
        isDetailDwell: Boolean,
        isRecyclerView: Boolean,
        elapsedMs: Long
    ) {
        val actual = DetailDwellScrollPolicy.shouldIgnore(
            isScrollEvent = isScrollEvent,
            isDetailActivity = isDetailActivity,
            isDetailDwell = isDetailDwell,
            isRecyclerView = isRecyclerView,
            elapsedSinceDwellStartMs = elapsedMs
        )
        val scenario = "scroll=$isScrollEvent activity=$isDetailActivity dwell=$isDetailDwell recycler=$isRecyclerView elapsedMs=$elapsedMs"
        assertEquals(scenario, expected, actual)
    }


    @Test
    fun ignoresRecyclerViewScrollImmediatelyAfterDetailDwellStarts() {
        assertDwellScrollDecision(
            expected = true, isScrollEvent = true, isDetailActivity = true,
            isDetailDwell = true, isRecyclerView = true, elapsedMs = 500L
        )
    }

    @Test
    fun ignoresScrollUntilGracePeriodBoundary() {
        assertDwellScrollDecision(
            expected = true, isScrollEvent = true, isDetailActivity = true,
            isDetailDwell = true, isRecyclerView = true, elapsedMs = 1_999L
        )
    }

    @Test
    fun doesNotIgnoreScrollAtOrAfterGracePeriodBoundary() {
        assertDwellScrollDecision(
            expected = false, isScrollEvent = true, isDetailActivity = true,
            isDetailDwell = true, isRecyclerView = true, elapsedMs = 2_000L
        )
    }

    @Test
    fun doesNotIgnoreScrollOutsideDetailDwell() {
        assertDwellScrollDecision(
            expected = false, isScrollEvent = true, isDetailActivity = true,
            isDetailDwell = false, isRecyclerView = true, elapsedMs = 500L
        )
    }

    @Test
    fun doesNotIgnoreNonRecyclerViewOrNonScrollEvents() {
        assertDwellScrollDecision(
            expected = false, isScrollEvent = true, isDetailActivity = true,
            isDetailDwell = true, isRecyclerView = false, elapsedMs = 500L
        )
        assertDwellScrollDecision(
            expected = false, isScrollEvent = false, isDetailActivity = true,
            isDetailDwell = true, isRecyclerView = true, elapsedMs = 500L
        )
    }

    @Test
    fun doesNotIgnoreEventsFromOtherActivitiesOrNegativeElapsedTime() {
        assertDwellScrollDecision(
            expected = false, isScrollEvent = true, isDetailActivity = false,
            isDetailDwell = true, isRecyclerView = true, elapsedMs = 500L
        )
        assertDwellScrollDecision(
            expected = false, isScrollEvent = true, isDetailActivity = true,
            isDetailDwell = true, isRecyclerView = true, elapsedMs = -1L
        )
    }
}

class DynamicFeedRecoveryStartupScrollPolicyTest {
    private fun shouldIgnore(
        isScrollEvent: Boolean = true,
        isRecoveryActive: Boolean = true,
        isWaitingForDynamicTab: Boolean = true,
        isMainActivity: Boolean = true,
        isRecyclerView: Boolean = true,
        hasTouchEvidence: Boolean = false
    ): Boolean = DynamicFeedRecoveryStartupScrollPolicy.shouldIgnore(
        isScrollEvent = isScrollEvent,
        isRecoveryActive = isRecoveryActive,
        isWaitingForDynamicTab = isWaitingForDynamicTab,
        isMainActivity = isMainActivity,
        isRecyclerView = isRecyclerView,
        hasTouchEvidence = hasTouchEvidence
    )

    @Test
    fun ignoresRecyclerViewStartupScrollDuringActiveRecoveryWithoutTouchEvidence() {
        assertTrue(shouldIgnore())
    }

    @Test
    fun doesNotIgnoreWhenRecoveryIsNotActive() {
        assertFalse(shouldIgnore(isRecoveryActive = false))
    }

    @Test
    fun doesNotIgnoreOutsideDynamicTabWait() {
        assertFalse(shouldIgnore(isWaitingForDynamicTab = false))
    }

    @Test
    fun doesNotIgnoreOutsideMomoMainActivity() {
        assertFalse(shouldIgnore(isMainActivity = false))
    }

    @Test
    fun doesNotIgnoreNonRecyclerViewScrollEvents() {
        assertFalse(shouldIgnore(isRecyclerView = false))
    }

    @Test
    fun doesNotIgnoreNonScrollEvents() {
        assertFalse(shouldIgnore(isScrollEvent = false))
    }

    @Test
    fun doesNotIgnoreWhenIndependentTouchEvidenceExists() {
        assertFalse(shouldIgnore(hasTouchEvidence = true))
    }
}

class DynamicTabStartupScrollPolicyTest {
    private fun shouldIgnore(
        elapsedMs: Long = 500L,
        isScrollEvent: Boolean = true,
        isDynamicTabWait: Boolean = true,
        isFeedRecoveryActive: Boolean = false,
        isMainActivity: Boolean = true,
        isRecyclerView: Boolean = true,
        hasTouchEvidence: Boolean = false
    ): Boolean = DynamicTabStartupScrollPolicy.shouldIgnore(
        isScrollEvent = isScrollEvent,
        isDynamicTabWait = isDynamicTabWait,
        isFeedRecoveryActive = isFeedRecoveryActive,
        isMainActivity = isMainActivity,
        isRecyclerView = isRecyclerView,
        elapsedSinceWaitStartedMs = elapsedMs,
        hasTouchEvidence = hasTouchEvidence
    )

    @Test
    fun ignoresStartupRecyclerViewScrollWithoutTouchEvidence() {
        assertTrue(shouldIgnore())
    }

    @Test
    fun ignoresScrollImmediatelyBeforeGracePeriodEnds() {
        assertTrue(shouldIgnore(elapsedMs = 1_999L))
    }

    @Test
    fun doesNotIgnoreScrollAtGracePeriodBoundary() {
        assertFalse(shouldIgnore(elapsedMs = 2_000L))
    }

    @Test
    fun doesNotIgnoreScrollAfterGracePeriod() {
        assertFalse(shouldIgnore(elapsedMs = 2_001L))
    }

    @Test
    fun doesNotIgnoreWhenGlobalTouchEvidenceExists() {
        assertFalse(shouldIgnore(hasTouchEvidence = true))
    }

    @Test
    fun doesNotIgnoreOutsideDynamicTabIdentificationPhase() {
        assertFalse(shouldIgnore(isDynamicTabWait = false))
    }

    @Test
    fun doesNotIgnoreOutsideMainActivity() {
        assertFalse(shouldIgnore(isMainActivity = false))
    }

    @Test
    fun doesNotIgnoreNonRecyclerViewEvents() {
        assertFalse(shouldIgnore(isRecyclerView = false))
    }

    @Test
    fun doesNotIgnoreNonScrollEvents() {
        assertFalse(shouldIgnore(isScrollEvent = false))
    }

    @Test
    fun doesNotIgnoreNegativeElapsedTime() {
        assertFalse(shouldIgnore(elapsedMs = -1L))
    }

    @Test
    fun activeFeedRecoveryUsesSharedStartupFilterBeyondGracePeriod() {
        assertTrue(shouldIgnore(elapsedMs = 30_000L, isFeedRecoveryActive = true))
    }
}

class FeedPositionMatcherTest {
    private fun assertPositionRestored(expected: Boolean, expectedSnapshot: String, currentSnapshot: String) {
        assertEquals(expected, FeedPositionMatcher.isPositionRestored(
            expectedSnapshot = expectedSnapshot, currentSnapshot = currentSnapshot,
            minimumMatches = 3, matchRatio = 0.70
        ))
    }


    private val expectedLines = listOf(
        "TextView:动态内容一@0,300,400,420",
        "TextView:动态内容二@0,430,400,550",
        "TextView:动态内容三@0,560,400,680",
        "TextView:动态内容四@0,690,400,810",
        "TextView:动态内容五@0,820,400,940",
        "TextView:动态内容六@0,950,400,1070",
        "TextView:动态内容七@0,1080,400,1200",
        "TextView:动态内容八@0,1210,400,1330"
    )

    @Test
    fun threeMatchingRowsCannotRestoreAnEightRowSnapshot() {
        val current = snapshot(expectedLines.take(3))

        assertPositionRestored(false, snapshot(expectedLines), current)
    }



    @Test
    fun threeOfThreeMatchingRowsMeetMinimumAndRatioThresholds() {
        val threeRows = snapshot(expectedLines.take(3))

        assertPositionRestored(true, threeRows, threeRows)
    }

    @Test
    fun fewerThanMinimumOriginalRowsCannotRestorePosition() {
        val twoRows = snapshot(expectedLines.take(2))

        assertPositionRestored(false, twoRows, twoRows)
    }

    @Test
    fun blankSnapshotsNeverRestorePosition() {
        val threeRows = snapshot(expectedLines.take(3))

        assertPositionRestored(false, "", threeRows)
        assertPositionRestored(false, threeRows, "   ")
    }

    @Test
    fun additionalCurrentRowsDoNotReduceOriginalSnapshotThreshold() {
        val current = snapshot(expectedLines.take(6) + listOf("TextView:新内容@0,1400,400,1520"))

        assertPositionRestored(true, snapshot(expectedLines), current)
    }

    private fun snapshot(lines: List<String>): String = lines.joinToString(" | ")
}

class FeedRefreshVerificationPolicyTest {
    private fun assertCanResume(
        expected: Boolean, isDynamicFeedPage: Boolean, snapshotChanged: Boolean,
        recyclerContentChangeEvents: Int, stableSamples: Int
    ) {
        assertEquals(expected, FeedRefreshVerificationPolicy.canResumeBrowsing(
            isDynamicFeedPage = isDynamicFeedPage, snapshotChanged = snapshotChanged,
            recyclerContentChangeEvents = recyclerContentChangeEvents, stableSamples = stableSamples,
            requiredStableSamples = 3
        ))
    }



    @Test
    fun changedVisibleSnapshotIsRefreshEvidence() {
        assertTrue(
            FeedRefreshVerificationPolicy.hasReloadEvidence(
                snapshotChanged = true,
                recyclerContentChangeEvents = 0
            )
        )
    }



    @Test
    fun browsingCannotResumeBeforeTheListIsStable() {
        assertCanResume(expected = false, isDynamicFeedPage = true, snapshotChanged = true,
            recyclerContentChangeEvents = 1, stableSamples = 2)
    }

    @Test
    fun browsingCannotResumeOnAnUnrecognizedPage() {
        assertCanResume(expected = false, isDynamicFeedPage = false, snapshotChanged = true,
            recyclerContentChangeEvents = 3, stableSamples = 3)
    }

    @Test
    fun changedAndStableDynamicFeedCanBecomeTheNewBaseline() {
        assertCanResume(expected = true, isDynamicFeedPage = true, snapshotChanged = true,
            recyclerContentChangeEvents = 1, stableSamples = 3)
    }

    @Test
    fun stableDynamicFeedWithRepeatedContentChangesCanBecomeTheNewBaseline() {
        assertCanResume(expected = true, isDynamicFeedPage = true, snapshotChanged = false,
            recyclerContentChangeEvents = 2, stableSamples = 3)
    }



    @Test
    fun attemptCountBeyondLimitAlsoRequiresSafePause() {
        assertEquals(
            FeedRefreshVerificationPolicy.TimeoutAction.SAFE_PAUSE,
            FeedRefreshVerificationPolicy.timeoutAction(
                completedAttempts = 3,
                maxAttempts = 2
            )
        )
    }

}

class FeedReturnStabilityTest {

    @Test
    fun firstMatchingSnapshotIsNotEnough() {
        val state = FeedReturnStability.update(
            previousSnapshot = "",
            previousSamples = 0,
            currentSnapshot = "feed-A",
            isFeedPage = true,
            positionMatches = true,
            requiredSamples = 2
        )

        assertEquals("feed-A", state.lastSnapshot)
        assertEquals(1, state.stableSamples)
    }

    @Test
    fun sameMatchingSnapshotTwiceRestoresPosition() {
        val state = FeedReturnStability.update(
            previousSnapshot = "feed-A",
            previousSamples = 1,
            currentSnapshot = "feed-A",
            isFeedPage = true,
            positionMatches = true,
            requiredSamples = 2
        )

        assertEquals(2, state.stableSamples)
        assertTrue(state.isStable)
    }



    @Test
    fun temporarilyUnreadableSnapshotResetsPreviousMatchingSample() {
        val state = FeedReturnStability.update(
            previousSnapshot = "feed-A",
            previousSamples = 1,
            currentSnapshot = "",
            isFeedPage = true,
            positionMatches = false,
            requiredSamples = 2
        )

        assertEquals("", state.lastSnapshot)
        assertEquals(0, state.stableSamples)
        assertFalse(state.isStable)
    }

    @Test
    fun mismatchedPositionCannotAccumulateStableSamples() {
        val state = FeedReturnStability.update(
            previousSnapshot = "feed-A",
            previousSamples = 1,
            currentSnapshot = "feed-A",
            isFeedPage = true,
            positionMatches = false,
            requiredSamples = 2
        )

        assertEquals(0, state.stableSamples)
        assertFalse(state.isStable)
    }
}

class FeedReturnVerificationPolicyTest {

    @Test
    fun unavailableFeedReadinessWaitsWhileReturnDeadlineIsPending() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.WAIT,
            isFeedPage = false,
            deadlineReached = false
        )
    }

    @Test
    fun unavailableFeedReadinessPausesOnlyWhenReturnDeadlineExpires() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.PAUSE_NOT_FEED_PAGE,
            isFeedPage = false,
            deadlineReached = true
        )
    }

    @Test
    fun nonFeedPageWaitsBeforeDeadline() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.WAIT,
            isFeedPage = false,
            deadlineReached = false
        )
    }

    @Test
    fun nonFeedPagePausesAtDeadline() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.PAUSE_NOT_FEED_PAGE,
            isFeedPage = false,
            deadlineReached = true
        )
    }

    @Test
    fun feedPageWithUnmatchedOrEmptySnapshotWaitsBeforeDeadline() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.WAIT,
            isFeedPage = true,
            positionMatches = false,
            positionStable = false,
            deadlineReached = false
        )
    }

    @Test
    fun feedPageWithUnmatchedOrEmptySnapshotPausesAtDeadline() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.PAUSE_POSITION_UNCONFIRMED,
            isFeedPage = true,
            positionMatches = false,
            positionStable = false,
            deadlineReached = true
        )
    }

    @Test
    fun oneMatchingSampleWaitsUntilConsecutiveStabilityIsConfirmed() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.WAIT,
            isFeedPage = true,
            positionMatches = true,
            positionStable = false,
            deadlineReached = false
        )
    }

    @Test
    fun stableMatchingFeedPageIsAccepted() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.RESTORED,
            isFeedPage = true,
            positionMatches = true,
            positionStable = true,
            deadlineReached = false
        )
    }

    @Test
    fun stableMatchingFeedPageIsAcceptedAtDeadlineBeforeTimeoutPause() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.RESTORED,
            isFeedPage = true,
            positionMatches = true,
            positionStable = true,
            deadlineReached = true
        )
    }

    @Test
    fun wrongPageCanNeverBeAcceptedEvenIfOtherEvidenceIsMarkedStable() {
        assertDecision(
            expected = FeedReturnVerificationPolicy.Decision.PAUSE_NOT_FEED_PAGE,
            isFeedPage = false,
            positionMatches = true,
            positionStable = true,
            deadlineReached = true
        )
    }

    private fun assertDecision(
        expected: FeedReturnVerificationPolicy.Decision,
        isFeedPage: Boolean = true,
        positionMatches: Boolean = false,
        positionStable: Boolean = false,
        deadlineReached: Boolean
    ) {
        assertEquals(
            expected,
            FeedReturnVerificationPolicy.decide(
                isFeedPage = isFeedPage,
                positionMatches = positionMatches,
                positionStable = positionStable,
                deadlineReached = deadlineReached
            )
        )
    }
}

class ImageIndexReadResultTest {
    private val window = WindowRef("com.immomo.momo", "ImageBrowser", 7L, 2430)

    @Test
    fun acceptsOneBasedCountersIncludingSingleImageAndBothBoundaries() {
        val examples = mapOf(
            "8/9" to ImageSequencePosition(8, 9),
            "3/5" to ImageSequencePosition(3, 5),
            "1/1" to ImageSequencePosition(1, 1),
            "1/9" to ImageSequencePosition(1, 9),
            "9/9" to ImageSequencePosition(9, 9),
            " 3 / 5 " to ImageSequencePosition(3, 5),
            "2147483647/2147483647" to ImageSequencePosition(Int.MAX_VALUE, Int.MAX_VALUE)
        )
        examples.forEach { (text, expected) ->
            assertEquals(text, expected, ImageSequencePosition.parse(text))
        }
    }


}


class ImageBrowsePlanningPolicyTest {
    @Test
    fun prefersDirectionWithMoreAvailableImages() {
        val examples = listOf(
            Triple(ImageSequencePosition(8, 9), ImageSwipeDirection.RIGHT, 7),
            Triple(ImageSequencePosition(2, 9), ImageSwipeDirection.LEFT, 7),
            Triple(ImageSequencePosition(1, 9), ImageSwipeDirection.LEFT, 8),
            Triple(ImageSequencePosition(9, 9), ImageSwipeDirection.RIGHT, 8),
            Triple(ImageSequencePosition(1, 2), ImageSwipeDirection.LEFT, 1),
            Triple(ImageSequencePosition(2, 2), ImageSwipeDirection.RIGHT, 1)
        )
        examples.forEach { (position, direction, limit) ->
            repeat(64) { seed ->
                val plan = requireNotNull(ImageBrowsePlanningPolicy.plan(position, Random(seed)))
                assertEquals(position, plan.startPosition)
                assertEquals(direction, plan.direction)
                assertEquals(limit, plan.maxSwipes)
                assertTrue(plan.swipeCount in 1..limit)
                assertTrue(plan.expectedEndIndex in 1..position.total)
            }
        }
    }

    @Test
    fun equalCapacityRandomizesDirectionAndCount() {
        val position = ImageSequencePosition(3, 5)
        val plans = (0 until 256).map { seed ->
            requireNotNull(ImageBrowsePlanningPolicy.plan(position, Random(seed)))
        }
        assertEquals(setOf(ImageSwipeDirection.RIGHT, ImageSwipeDirection.LEFT), plans.map { it.direction }.toSet())
        // The newly approved low-tier fraction always rounds up to one at capacity two.
        assertEquals(setOf(1), plans.map { it.swipeCount }.toSet())
        assertTrue(plans.all { it.maxSwipes == 2 && it.expectedEndIndex in 1..5 })
        val positionEight = ImageSequencePosition(8, 9)
        val counts = (0 until 256).map { seed ->
            requireNotNull(ImageBrowsePlanningPolicy.plan(positionEight, Random(seed))).swipeCount
        }.toSet()
        assertEquals(setOf(2, 3), counts)
    }

    @Test
    fun popularitySeparatesLowAndHighImageReadingBudgets() {
        val low = ImageReadingTier.from(6, BrowseContentCount.Known(2), BrowseContentCount.Unknown.MISSING)
        val high = ImageReadingTier.from(9, BrowseContentCount.Known(336), BrowseContentCount.Known(129))
        assertEquals(ImageReadingTier.LOW, low)
        assertEquals(ImageReadingTier.HIGH, high)
        repeat(64) { seed ->
            val small = requireNotNull(ImageBrowsePlanningPolicy.plan(ImageSequencePosition(5, 6), Random(seed), low))
            val rich = requireNotNull(ImageBrowsePlanningPolicy.plan(ImageSequencePosition(8, 9), Random(seed), high))
            assertEquals(ImageSwipeDirection.RIGHT, small.direction)
            assertEquals(ImageSwipeDirection.RIGHT, rich.direction)
            assertTrue(small.swipeCount in 1..2)
            assertTrue(rich.swipeCount in 5..7)
            assertTrue(small.swipeCount < rich.swipeCount)
        }
        assertEquals(ImageReadingTier.VERY_HIGH, ImageReadingTier.from(
            Int.MAX_VALUE, BrowseContentCount.Known(Int.MAX_VALUE), BrowseContentCount.Known(Int.MAX_VALUE)
        ))
    }

    @Test
    fun imageReadingIntervalIsRenewedAfterLongVisitAndExcludesPause() {
        val initial = ImageReadingProgress("image", null, ImageReadingTier.HIGH).readNext(10, Random(8))
        assertTrue(initial.wait.dueAt - 10 in 3_000L..5_000L)
        val paused = initial.suspend(1_010)
        val resumed = paused.resume(100_010)
        assertEquals(initial.wait.dueAt + 99_000, resumed.wait.dueAt)
        val verification = resumed.wait.dueAt + 50_000
        assertEquals(0L, resumed.remainingAt(verification))
        val next = resumed.readNext(verification, Random(8))
        assertTrue(next.wait.dueAt - verification in 3_000L..5_000L)
        assertEquals(0L, next.remainingAt(verification + 50_000))
    }

    @Test(expected = IllegalArgumentException::class)
    fun directPlanConstructionCannotCrossImageBoundary() {
        ImageBrowsePlan(ImageSequencePosition(8, 9), ImageSwipeDirection.RIGHT, 8)
    }
}

class ImagePagingProgressTest {
    private fun position(n: Int, total: Int = 9) = ImageSequencePosition(n, total)

    @Test
    fun eachSwipeMustAdvanceExactlyOneImageBeforeCountChanges() {
        for (direction in ImageSwipeDirection.values()) {
            val start = position(5)
            val step = if (direction == ImageSwipeDirection.LEFT) 1 else -1
            val progress = ImagePagingProgress("window", ImageBrowsePlan(start, direction, 2), deadlineAt = 100)
            assertEquals(ImagePagingProgress.Decision.READY, progress.observe(start, 1))
            val pending = progress.copy(awaitingVerification = true)
            assertEquals(ImagePagingProgress.Decision.WAIT, pending.observe(start, 2))
            assertEquals(ImagePagingProgress.Decision.WAIT, pending.observe(null, 2))
            assertEquals(ImagePagingProgress.Decision.FINISH, pending.observe(position(5 + 2 * step), 2))
            assertEquals(ImagePagingProgress.Decision.VERIFIED, pending.observe(position(5 + step), 2))
            val next = pending.markVerified(200)
            assertEquals(1, next.confirmedSwipes)
            assertFalse(next.finished)
            assertEquals(ImagePagingProgress.Decision.READY, next.observe(position(5 + step), 3))
            val done = next.copy(awaitingVerification = true).markVerified(300)
            assertTrue(done.finished)
            assertEquals(ImagePagingProgress.Decision.FINISH, done.observe(position(5 + 2 * step), 4))
        }
    }

    @Test
    fun uncertainOrChangedEvidenceNeverAuthorizesBlindRepeat() {
        val progress = ImagePagingProgress("window", ImageBrowsePlan(position(5), ImageSwipeDirection.LEFT, 2),
            awaitingVerification = true, deadlineAt = 100)
        assertEquals(ImagePagingProgress.Decision.WAIT, progress.observe(null, 99))
        assertEquals(ImagePagingProgress.Decision.FINISH, progress.observe(null, 100))
        assertEquals(ImagePagingProgress.Decision.FINISH, progress.observe(position(5), 100))
        assertEquals(ImagePagingProgress.Decision.FINISH, progress.observe(position(6, 8), 20))
        assertEquals(ImagePagingProgress.Decision.FINISH, progress.observe(position(4), 20))
        assertTrue(progress.copy(stopAfterVerification = true).markVerified(200).finished)
    }

    @Test
    fun singleImageAndMissingCounterDoNotPreventSafeReturn() {
        val initial = ImagePagingProgress("window", deadlineAt = 100)
        assertEquals(ImagePagingProgress.Decision.FINISH, initial.observe(position(1, 1), 1))
        assertEquals(ImagePagingProgress.Decision.WAIT, initial.observe(null, 1))
        assertEquals(ImagePagingProgress.Decision.FINISH, initial.observe(null, 100))
        assertEquals(ImagePagingProgress.Decision.READY, initial.observe(position(5), 1))
    }
}

class AccountBrowseTaskTest {
    @Test
    fun task_activation_is_idempotent_and_stop_returns_to_idle() {
        val task = AccountBrowseTask(FakeAccountBrowseRuntime.create())

        assertTrue(task.start())
        assertFalse(task.start())
        assertEquals(AccountBrowseTask.Status.RUNNING, task.status)

        task.stop({}, {})

        assertEquals(AccountBrowseTask.Status.IDLE, task.status)
    }
}

private object FakeAccountBrowseRuntime {
    fun create(): AccountBrowseRuntime = AccountBrowseRuntime(
        scheduler = object : com.freedom.core.runtime.TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit) =
                com.freedom.core.runtime.ScheduledTask { }
        },
        canScheduleStep = { false },
        isSessionEnabled = { false },
        isTouchActive = { false },
        targetPackage = { "com.immomo.momo" },
        onResetSession = {},
        actions = AccountBrowseRuntime.Actions(
            waitForDynamicTab = {}, verifyNavigationAction = {}, refreshDynamicFeed = {},
            verifyDynamicFeedRefresh = {}, waitForFeedStable = {}, runFirstSwipeCountdown = {},
            performFeedScroll = {}, verifyInitialSwipe = {}, openVisibleFeedCard = {},
            checkDetailPageLoaded = {}, returnFromDetailPage = {}, waitForImageBrowserReturn = {},
            waitForDetailRestabilize = {}, checkFeedListReturned = {}
        )
    )
}


class AccountBrowseManualRecoveryTest {
    @Test
    fun coldBrowseStartupSchedulesSecondReadOnlySampleAndResumesOriginalPhase() {
        val scheduler = QueuedScheduler()
        var fingerprint = "feed-a"
        var pageEvidence = page()
        var reads = 0
        var countdowns = 0
        var swipes = 0
        var generation = 7L
        lateinit var runtime: AccountBrowseRuntime
        val manager = com.freedom.features.recovery.UnifiedRecoveryTransactionManager({ generation })
        runtime = AccountBrowseRuntime(
            scheduler = scheduler,
            canScheduleStep = { true },
            isSessionEnabled = { true },
            isTouchActive = { false },
            targetPackage = { "com.immomo.momo" },
            currentRunGeneration = { generation },
            recoveryTransactionManager = manager,
            pageSelectedStartup = true,
            onResetSession = {},
            onReadOnlyRecoveryObservation = {
                reads++
                runtime.observeRecoveryPage(pageEvidence)
                if (runtime.observeDynamicFeedFingerprintReadOnly(fingerprint, pageEvidence, true)) {
                    runtime.scheduleStep(300L)
                }
            },
            actions = AccountBrowseRuntime.Actions(
                waitForDynamicTab = {}, verifyNavigationAction = {},
                refreshDynamicFeed = {}, verifyDynamicFeedRefresh = {},
                waitForFeedStable = {
                    reads++
                    if (runtime.observeDynamicFeedFingerprint(fingerprint, pageEvidence, true)) {
                        assertTrue(runtime.canExecuteAutomaticStep())
                        runtime.transitionTo(AccountBrowsePhase.FIRST_SWIPE_COUNTDOWN)
                        runtime.scheduleStep(1000L)
                    } else runtime.scheduleStep(750L)
                },
                runFirstSwipeCountdown = {
                    assertTrue(runtime.canExecuteAutomaticStep())
                    countdowns++
                    runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_SCROLL)
                    runtime.scheduleStep(1000L)
                },
                performFeedScroll = {
                    assertTrue(runtime.canExecuteAutomaticStep())
                    swipes++
                },
                verifyInitialSwipe = {}, openVisibleFeedCard = {}, checkDetailPageLoaded = {},
                returnFromDetailPage = {}, waitForImageBrowserReturn = {},
                waitForDetailRestabilize = {}, checkFeedListReturned = {}
            )
        )
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_FEED_STABLE)
        runtime.scheduleStep(300L)
        scheduler.runNext()
        assertEquals(1, reads)
        assertEquals(1, runtime.recoveryStableSamples())
        assertEquals(RecoveryTransactionState.VERIFYING, runtime.recoveryState())
        assertFalse(runtime.canExecuteAutomaticStep())
        // The old phase dispatch still cannot run in VERIFYING.
        runtime.performStep()
        assertEquals(1, reads)
        assertEquals(0, countdowns)
        assertEquals(0, swipes)

        // A changed feed cannot satisfy the second sample.
        fingerprint = "feed-b"
        scheduler.runNext()
        assertEquals(2, reads)
        assertEquals(1, runtime.recoveryStableSamples())
        assertFalse(runtime.canExecuteAutomaticStep())
        scheduler.runNext() // old ordinary phase callback is blocked
        assertEquals(2, reads)
        assertEquals(0, countdowns)

        // An intervening wrong page invalidates the previous sample.
        pageEvidence = page(BrowsePageKind.HOME)
        scheduler.runNext()
        assertEquals(3, reads)
        assertEquals(0, runtime.recoveryStableSamples())
        assertFalse(runtime.canExecuteAutomaticStep())
        pageEvidence = page()
        scheduler.runNext()
        assertEquals(1, runtime.recoveryStableSamples())
        assertFalse(runtime.canExecuteAutomaticStep())
        scheduler.runNext()
        assertEquals(RecoveryTransactionState.ACTIVE, runtime.recoveryState())
        assertEquals(0, countdowns)
        assertEquals(0, swipes)
        assertEquals(null, manager.snapshot("ACCOUNT_BROWSE"))

        scheduler.runNext() // original phase must read again before countdown
        assertEquals(AccountBrowsePhase.FIRST_SWIPE_COUNTDOWN, runtime.phase)
        assertEquals(6, reads)
        assertEquals(0, swipes)
        scheduler.runNext()
        assertEquals(1, countdowns)
        scheduler.runNext()
        assertEquals(1, swipes)

        // A new stability phase on an unchanged feed must not reuse the completed round.
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_FEED_STABLE)
        runtime.scheduleStep(300L)
        scheduler.runNext()
        assertEquals(RecoveryTransactionState.VERIFYING, runtime.recoveryState())
        assertEquals(1, runtime.recoveryStableSamples())
        assertFalse(runtime.canExecuteAutomaticStep())
        val old = scheduler.nextCallback()
        generation++
        runtime.suspendSession()
        old()
        assertEquals(AccountBrowsePhase.IDLE, runtime.phase)
        assertEquals(1, swipes)
    }

    @Test
    fun readOnlyCompletionRequiresFreshMatchingFeedBeforeCountdown() {
        val runtime = runtime()
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_FEED_STABLE)
        assertFalse(runtime.observeDynamicFeedFingerprint("feed-a", page(), routeVerified = true))
        assertFalse(runtime.canExecuteAutomaticStep())
        assertTrue(runtime.observeDynamicFeedFingerprintReadOnly("feed-a", page(), routeVerified = true))
        assertEquals(RecoveryTransactionState.ACTIVE, runtime.recoveryState())
        assertEquals(AccountBrowsePhase.WAIT_FOR_FEED_STABLE, runtime.phase)
        // The asynchronous proof must not authorize the changed feed.
        assertFalse(runtime.observeDynamicFeedFingerprint("feed-b", page(), routeVerified = true))
        assertEquals(RecoveryTransactionState.RECOVERING, runtime.recoveryState())
        assertFalse(runtime.canExecuteAutomaticStep())
        assertFalse(runtime.observeDynamicFeedFingerprintReadOnly("feed-b", page(), routeVerified = true))
        assertTrue(runtime.observeDynamicFeedFingerprintReadOnly("feed-b", page(), routeVerified = true))
        assertTrue(runtime.observeDynamicFeedFingerprint("feed-b", page(), routeVerified = true))
        assertEquals(AccountBrowsePhase.WAIT_FOR_FEED_STABLE, runtime.phase)
    }

    @Test
    fun liveDetailRecoveryKeepsOriginalLoadPhaseAndRequiresTwoFreshDetailSamples() {
        val runtime = runtime(onFeedStep = { error("detail must not execute a feed step") })
        runtime.session.sourceFingerprint = "source-feed"
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD)
        runtime.requestRecovery("unattributed click", {}, {}, {})
        val detail = page(BrowsePageKind.DETAIL).copy(fingerprint = "detail-window-1")
        assertFalse(runtime.observeDetailFingerprintReadOnly(detail, true, navigationActionVerifyTimeoutMs = 100L))
        assertEquals(1, runtime.recoveryStableSamples())
        assertFalse(runtime.canExecuteAutomaticStep())
        runtime.performStep()
        assertFalse(runtime.observeDetailFingerprintReadOnly(detail, false, navigationActionVerifyTimeoutMs = 100L))
        assertEquals(0, runtime.recoveryStableSamples())
        assertFalse(runtime.observeDetailFingerprintReadOnly(detail, true, navigationActionVerifyTimeoutMs = 100L))
        assertFalse(runtime.observeDetailFingerprintReadOnly(detail.copy(fingerprint = "detail-window-2"), true, navigationActionVerifyTimeoutMs = 100L))
        assertEquals(1, runtime.recoveryStableSamples())
        assertTrue(runtime.observeDetailFingerprintReadOnly(detail.copy(fingerprint = "detail-window-2"), true, navigationActionVerifyTimeoutMs = 100L))
        assertEquals(RecoveryTransactionState.ACTIVE, runtime.recoveryState())
        assertEquals(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD, runtime.phase)
        assertTrue(runtime.canExecuteAutomaticStep())
        runtime.suspendSession()
        assertFalse(runtime.observeDetailFingerprintReadOnly(detail, true, navigationActionVerifyTimeoutMs = 100L))
        assertEquals(AccountBrowsePhase.IDLE, runtime.phase)
    }

    @Test
    fun detailRecoverySchedulerResumesLoadThenOriginalDwellBeforeBack() {
        val scheduler = QueuedScheduler()
        val detail = page(BrowsePageKind.DETAIL).copy(fingerprint = "detail-window")
        var reads = 0
        var loads = 0
        var backs = 0
        lateinit var runtime: AccountBrowseRuntime
        runtime = runtime(
            scheduler = scheduler,
            onReadOnlyObservation = {
                reads++
                runtime.observeRecoveryPage(detail)
                if (runtime.observeDetailFingerprintReadOnly(detail, true, navigationActionVerifyTimeoutMs = 100L)) {
                    runtime.scheduleStep(300L)
                }
            },
            onDetailLoad = {
                assertTrue(runtime.canExecuteAutomaticStep())
                loads++
                runtime.transitionTo(AccountBrowsePhase.DETAIL_DWELL)
                runtime.scheduleStep(4000L)
            },
            onDetailReturn = {
                assertTrue(runtime.canExecuteAutomaticStep())
                backs++
            }
        )
        runtime.session.sourceFingerprint = "source-feed"
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD)
        runtime.requestRecovery("unattributed card click", {}, {}, {})
        scheduler.runNext()
        assertEquals(1, reads)
        assertEquals(1, runtime.recoveryStableSamples())
        assertFalse(runtime.canExecuteAutomaticStep())
        runtime.performStep()
        assertEquals(0, loads)
        assertEquals(0, backs)
        scheduler.runNext()
        assertEquals(2, reads)
        assertEquals(RecoveryTransactionState.ACTIVE, runtime.recoveryState())
        assertEquals(0, loads)
        assertEquals(0, backs)
        scheduler.runNext()
        assertEquals(1, loads)
        assertEquals(AccountBrowsePhase.DETAIL_DWELL, runtime.phase)
        assertEquals(0, backs)
        scheduler.runNext()
        assertEquals(1, backs)
    }

    @Test
    fun pictureContentResumesThroughTheSameDetailLoadDwellAndReturnCallbacks() {
        val scheduler = QueuedScheduler()
        var picture = page(BrowsePageKind.IMAGE_VIEWER).copy(fingerprint = "picture-window")
        var reads = 0
        var loads = 0
        var backs = 0
        lateinit var runtime: AccountBrowseRuntime
        runtime = runtime(
            scheduler = scheduler,
            onReadOnlyObservation = {
                reads++
                runtime.observeRecoveryPage(picture)
                if (runtime.observeDetailFingerprintReadOnly(picture, true, navigationActionVerifyTimeoutMs = 100L)) runtime.scheduleStep(300L)
            },
            onDetailLoad = {
                assertTrue(runtime.canExecuteAutomaticStep())
                loads++
                runtime.transitionTo(AccountBrowsePhase.DETAIL_DWELL)
                runtime.scheduleStep(4000L)
            },
            onDetailReturn = {
                assertTrue(runtime.canExecuteAutomaticStep())
                backs++
            }
        )
        runtime.session.sourceFingerprint = "source-feed"
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD)
        runtime.requestRecovery("picture content awaiting observation", {}, {}, {})
        scheduler.runNext()
        assertEquals(1, runtime.recoveryStableSamples())
        assertFalse(runtime.canExecuteAutomaticStep())
        runtime.performStep()
        assertEquals(0, backs)
        picture = picture.copy(fingerprint = "different-picture-window")
        scheduler.runNext()
        assertEquals(1, runtime.recoveryStableSamples())
        assertFalse(runtime.canExecuteAutomaticStep())
        scheduler.runNext()
        assertEquals(3, reads)
        assertEquals(RecoveryTransactionState.ACTIVE, runtime.recoveryState())
        assertEquals(0, loads)
        scheduler.runNext()
        assertEquals(AccountBrowsePhase.DETAIL_DWELL, runtime.phase)
        assertEquals(1, loads)
        assertEquals(0, backs)
        scheduler.runNext()
        assertEquals(1, backs)
    }

    @Test
    fun pictureContentCannotReplacePersistedFeedCheckpointOrUnconfirmedEvidence() {
        val restored = runtime(FakeStore(savedCheckpoint()))
        assertTrue(restored.beginCheckpointVerification())
        repeat(3) { assertFalse(restored.observeDetailFingerprintReadOnly(page(BrowsePageKind.IMAGE_VIEWER), true, navigationActionVerifyTimeoutMs = 100L)) }
        assertTrue(restored.hasPendingCheckpointVerification())
        val live = runtime()
        live.session.sourceFingerprint = "source-feed"
        live.transitionTo(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD)
        live.requestRecovery("unknown page", {}, {}, {})
        repeat(3) {
            assertFalse(live.observeDetailFingerprintReadOnly(page(BrowsePageKind.IMAGE_VIEWER).copy(confidence = 35), true, navigationActionVerifyTimeoutMs = 100L))
        }
        assertFalse(live.canExecuteAutomaticStep())
    }

    @Test
    fun verifiedFeedReturnCanResumeEveryLiveContentPhaseWithoutWaitingForDetailTimeout() {
        for (phase in listOf(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD, AccountBrowsePhase.DETAIL_DWELL,
            AccountBrowsePhase.WAIT_FOR_IMAGE_BROWSER_RETURN, AccountBrowsePhase.WAIT_FOR_DETAIL_RESTABILIZE)) {
            val runtime = runtime()
            runtime.session.sourceFingerprint = "source-feed"
            runtime.session.sourceSnapshot = "original-list-position"
            runtime.transitionTo(phase)
            assertFalse(runtime.canResumeFeedReturn(page(), false))
            assertFalse(runtime.canResumeFeedReturn(page().copy(confidence = 35), true))
            assertFalse(runtime.canResumeFeedReturn(page().copy(windowAvailable = false), true))
            assertFalse(runtime.canResumeFeedReturn(page(BrowsePageKind.IMAGE_VIEWER), true))
            runtime.requestRecovery("unknown during content visit", {}, {}, {})
            assertFalse(runtime.canResumeFeedReturn(page(), true))
            assertFalse(runtime.observeDynamicFeedFingerprintReadOnly("feed", page(), true))
            assertFalse(runtime.canResumeFeedReturn(page(), true))
            assertTrue(runtime.observeDynamicFeedFingerprintReadOnly("feed", page(), true))
            assertTrue(runtime.canResumeFeedReturn(page(), true))
            assertEquals(phase, runtime.phase)
            assertEquals("original-list-position", runtime.session.sourceSnapshot)
            runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_RETURN)
            assertFalse(runtime.canResumeFeedReturn(page(), true))
            runtime.suspendSession()
            assertFalse(runtime.canResumeFeedReturn(page(), true))
        }
    }

    @Test
    fun contentRecoveryAlsoWorksWhileWaitingForReturnWithoutGrantingBackBeforeActive() {
        for (phase in listOf(AccountBrowsePhase.WAIT_FOR_IMAGE_BROWSER_RETURN, AccountBrowsePhase.WAIT_FOR_LIST_RETURN)) {
            val runtime = runtime()
            runtime.session.sourceFingerprint = "source-feed"
            runtime.transitionTo(phase)
            runtime.requestRecovery("return window temporarily unknown", {}, {}, {})
            val detail = page(BrowsePageKind.DETAIL).copy(fingerprint = "detail-window")
            assertFalse(runtime.observeDetailFingerprintReadOnly(detail, true, navigationActionVerifyTimeoutMs = 100L))
            assertFalse(runtime.canExecuteAutomaticStep())
            assertTrue(runtime.observeDetailFingerprintReadOnly(detail, true, navigationActionVerifyTimeoutMs = 100L))
            assertEquals(phase, runtime.phase)
            assertTrue(runtime.canExecuteAutomaticStep())
        }
    }

    @Test
    fun detailRecoveryCannotReplacePersistedFeedCheckpointVerification() {
        val runtime = runtime(FakeStore(savedCheckpoint()))
        assertTrue(runtime.beginCheckpointVerification())
        val detail = page(BrowsePageKind.DETAIL)
        repeat(3) { assertFalse(runtime.observeDetailFingerprintReadOnly(detail, true, navigationActionVerifyTimeoutMs = 100L)) }
        assertTrue(runtime.hasPendingCheckpointVerification())
        assertFalse(runtime.canExecuteAutomaticStep())
    }

    private class QueuedScheduler : TaskScheduler {
        private data class Entry(val due: Long, val callback: () -> Unit, var cancelled: Boolean = false)
        private val entries = mutableListOf<Entry>()
        private var now = 0L
        override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
            val entry = Entry(now + delayMillis, task)
            entries += entry
            return ScheduledTask { entry.cancelled = true }
        }
        private fun next() = entries.filterNot { it.cancelled }.minByOrNull { it.due }
            ?: error("No pending callback")
        fun nextCallback(): () -> Unit = next().callback
        fun nextDelay(): Long = next().due - now
        fun runNext() {
            val entry = next()
            entry.cancelled = true
            now = entry.due
            entry.callback()
        }
    }

    @Test
    fun undispatchedReturnUsesSharedBackoffAndKeepsTheVisitUntilActualReturn() {
        val scheduler = QueuedScheduler()
        var reads = 0
        lateinit var runtime: AccountBrowseRuntime
        runtime = runtime(scheduler = scheduler, onDetailReturn = {
            reads++
            runtime.scheduleDeferredReturnRecheck()
        })
        runtime.transitionTo(AccountBrowsePhase.DETAIL_DWELL)
        runtime.session.sourceFingerprint = "original-feed"
        runtime.session.sourceSnapshot = "original-position"
        runtime.session.detailFingerprint = "same-detail"
        runtime.scheduleDeferredReturnRecheck()
        for (delay in listOf(500L, 1000L, 2000L, 5000L, 10000L, 30000L, 30000L)) {
            assertEquals(delay, scheduler.nextDelay())
            assertEquals(AccountBrowsePhase.DETAIL_DWELL, runtime.phase)
            assertEquals("same-detail", runtime.session.detailFingerprint)
            assertEquals("original-position", runtime.session.sourceSnapshot)
            scheduler.runNext()
        }
        assertEquals(7, reads)
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_RETURN)
        runtime.cancelScheduledStep()
        runtime.scheduleDeferredReturnRecheck()
        assertEquals(500L, scheduler.nextDelay())
        // An ordinary coalesced page event is not proof of a changed return
        // condition. It may not replace an already armed return recheck.
        val firstReturnRecheck = scheduler.nextCallback()
        repeat(20) {
            runtime.onCoalescedPageObservation(setOf(AccountBrowsePhase.WAIT_FOR_LIST_RETURN), 300L)
        }
        assertTrue(firstReturnRecheck === scheduler.nextCallback())
        assertEquals(500L, scheduler.nextDelay())
        scheduler.runNext()
        runtime.scheduleDeferredReturnRecheck()
        val secondReturnRecheck = scheduler.nextCallback()
        repeat(20) {
            runtime.onCoalescedPageObservation(setOf(AccountBrowsePhase.WAIT_FOR_LIST_RETURN), 300L)
        }
        assertTrue(secondReturnRecheck === scheduler.nextCallback())
        assertEquals(1000L, scheduler.nextDelay())
        assertEquals(AccountBrowsePhase.WAIT_FOR_LIST_RETURN, runtime.phase)
        assertEquals("original-position", runtime.session.sourceSnapshot)
        assertEquals("same-detail", runtime.session.detailFingerprint)
    }

    @Test
    fun repeatedUnattributedScrollsKeepOneRecoveryPreparationAndOneArmedObservation() {
        val scheduler = QueuedScheduler()
        var prepared = 0
        var hidden = 0
        var reads = 0
        var generation = 1L
        lateinit var runtime: AccountBrowseRuntime
        runtime = runtime(currentRunGeneration = { generation }, scheduler = scheduler,
            onReadOnlyObservation = {
                reads++
                runtime.observeDynamicFeedFingerprintReadOnly("feed", page(), true)
            })
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD)
        runtime.session.sourceFingerprint = "source-feed"
        runtime.session.sourceSnapshot = "original-list-position"
        fun scrollHint(index: Int) {
            runtime.requestRecovery("scroll-$index", { prepared++ }, { hidden++ }, {}, observationHint = true)
        }
        scrollHint(0)
        val first = scheduler.nextCallback()
        runtime.session.deadlineAt = 12345L
        repeat(100) { scrollHint(it + 1) }
        assertEquals(1, prepared)
        assertEquals(1, hidden)
        assertEquals(12345L, runtime.session.deadlineAt)
        assertTrue(first === scheduler.nextCallback())
        scheduler.runNext()
        assertEquals(1, reads)
        assertEquals(1, runtime.recoveryStableSamples())
        val second = scheduler.nextCallback()
        repeat(100) { scrollHint(it + 101) }
        assertEquals(1, runtime.recoveryStableSamples())
        assertTrue(second === scheduler.nextCallback())
        assertFalse(runtime.canExecuteAutomaticStep())
        assertEquals("original-list-position", runtime.session.sourceSnapshot)
        scheduler.runNext()
        assertEquals(2, reads)
        assertEquals(RecoveryTransactionState.ACTIVE, runtime.recoveryState())
        scrollHint(201)
        assertEquals(2, prepared)
        assertFalse(runtime.canExecuteAutomaticStep())
        val stale = scheduler.nextCallback()
        runtime.suspendSession()
        generation++
        stale()
        assertEquals(2, reads)
    }

    @Test
    fun coalescedRecoveryEventReadsBeforeLongTimerEvenOutsideOrdinaryWakePhases() {
        val scheduler = QueuedScheduler()
        var touch = false
        var returned = false
        var reads = 0
        lateinit var runtime: AccountBrowseRuntime
        runtime = runtime(scheduler = scheduler, isTouchActive = { touch },
            onReadOnlyObservation = {
                reads++
                val evidence = if (returned) page() else page(BrowsePageKind.UNKNOWN)
                    .copy(fingerprint = "", confidence = 0)
                runtime.observeRecoveryPage(evidence)
                runtime.observeDynamicFeedFingerprintReadOnly(
                    if (returned) "fresh-feed" else "", evidence, returned)
            })
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_SCROLL)
        runtime.requestRecovery("away", {}, {}, {})
        repeat(5) { scheduler.runNext() }
        assertEquals(30_000L, scheduler.nextDelay())
        val oldLongTimer = scheduler.nextCallback()
        val before = reads
        runtime.onCoalescedPageObservation(emptySet(), 300L)
        assertEquals(before + 1, reads)
        assertEquals(30_000L, scheduler.nextDelay())
        assertFalse(runtime.canExecuteAutomaticStep())
        returned = true
        touch = true
        runtime.onCoalescedPageObservation(emptySet(), 300L)
        assertEquals(before + 1, reads)
        touch = false
        runtime.onCoalescedPageObservation(emptySet(), 300L)
        assertEquals(before + 2, reads)
        assertEquals(1, runtime.recoveryStableSamples())
        assertFalse(runtime.canExecuteAutomaticStep())
        assertEquals(500L, scheduler.nextDelay())
        oldLongTimer()
        assertEquals(before + 2, reads)
        scheduler.runNext()
        assertEquals(RecoveryTransactionState.ACTIVE, runtime.recoveryState())
        assertEquals(AccountBrowsePhase.WAIT_FOR_LIST_SCROLL, runtime.phase)
        assertTrue(runtime.canExecuteAutomaticStep())
    }

    @Test
    fun freshUnknownAndActualTouchStillInvalidateSamplesInCoalescedRecovery() {
        var touch = false
        var prepared = 0
        val runtime = runtime(isTouchActive = { touch })
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_FEED_STABLE)
        runtime.requestRecovery("scroll", { prepared++ }, {}, {}, observationHint = true)
        assertFalse(runtime.observeDynamicFeedFingerprintReadOnly("feed", page(), true))
        assertEquals(1, runtime.recoveryStableSamples())
        runtime.observeRecoveryPage(page(BrowsePageKind.UNKNOWN).copy(confidence = 0))
        assertEquals(0, runtime.recoveryStableSamples())
        assertFalse(runtime.observeDynamicFeedFingerprintReadOnly("feed", page(), true))
        touch = true
        runtime.requestRecovery("real touch", { prepared++ }, {}, {})
        runtime.onUserInteractionStarted()
        assertEquals(0, runtime.recoveryStableSamples())
        repeat(3) { assertFalse(runtime.observeDynamicFeedFingerprintReadOnly("feed", page(), true)) }
        assertFalse(runtime.canExecuteAutomaticStep())
        touch = false
        runtime.onUserInteractionEnded()
        assertFalse(runtime.observeDynamicFeedFingerprintReadOnly("feed", page(), true))
        assertTrue(runtime.observeDynamicFeedFingerprintReadOnly("feed", page(), true))
        assertEquals(1, prepared)
    }

    @Test
    fun touchRecoveryKeepsTaskInUnifiedRecoveryWithoutManualResumeLatch() {
        val runtime = runtime()
        runtime.requestRecovery(
            reason = "touch observed",
            beforePause = {},
            hideCountdown = {},
            onPauseReasonChanged = {}
        )
        assertEquals(com.freedom.features.recovery.RecoveryTransactionState.RECOVERING, runtime.recoveryState())
    }

    @Test
    fun recoveryDoesNotChangeTheBrowsePhaseToTerminalPause() {
        val runtime = runtime()
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB)
        runtime.requestRecovery(
            reason = "page unknown",
            beforePause = {},
            hideCountdown = {},
            onPauseReasonChanged = {}
        )
        assertEquals(AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB, runtime.phase)
        assertEquals(com.freedom.features.recovery.RecoveryTransactionState.RECOVERING, runtime.recoveryState())
    }

    @Test
    fun reservedBrowseTaskCannotDispatchDelayedGestureOnceRecoveryStarts() {
        val runtime = runtime()
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_SCROLL_SETTLE)
        assertTrue(runtime.canExecuteAutomaticStep())

        // Recovery revokes execution permission without requiring a terminal phase
        // change or relinquishing the task slot. Queued gestures must recheck this.
        runtime.requestRecovery(
            reason = "page became unknown after gesture plan",
            beforePause = {},
            hideCountdown = {},
            onPauseReasonChanged = {}
        )

        assertEquals(AccountBrowsePhase.WAIT_FOR_SCROLL_SETTLE, runtime.phase)
        assertEquals(RecoveryTransactionState.RECOVERING, runtime.recoveryState())
        assertFalse(runtime.canExecuteAutomaticStep())
    }

    @Test
    fun suspendedBrowseDiscardsTransientStateAndPreservesOriginalCheckpointUntilFreshVerification() {
        val store = FakeStore(null)
        var generation = 11L
        val runtime = runtime(store, currentRunGeneration = { generation })
        val task = AccountBrowseTask(runtime)
        assertTrue(task.start())
        runtime.session.touchActive = true
        runtime.session.gestureInFlight = true
        runtime.session.overlayPassthroughActive = true
        runtime.session.sourceFingerprint = "old-source"
        runtime.session.lastStableFingerprint = "old-stable"
        runtime.session.stableSamples = 2
        runtime.session.swipeCount = 3
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_SCROLL_SETTLE)
        runtime.saveCheckpointBeforePageExit()
        val original = requireNotNull(store.value)
        generation++
        task.suspendForPageExit()
        assertEquals(AccountBrowseTask.Status.IDLE, task.status)
        assertEquals(AccountBrowsePhase.IDLE, runtime.phase)
        assertFalse(runtime.session.touchActive)
        assertFalse(runtime.session.gestureInFlight)
        assertFalse(runtime.session.overlayPassthroughActive)
        assertEquals("", runtime.session.sourceFingerprint)
        assertEquals("", runtime.session.lastStableFingerprint)
        assertEquals(0, runtime.session.stableSamples)
        assertEquals(original, store.value)
        assertTrue(task.start())
        assertTrue(runtime.restoreAfterServiceReconnect())
        assertEquals(3, runtime.session.swipeCount)
        assertEquals("", runtime.session.sourceFingerprint)
        assertTrue(runtime.beginCheckpointVerification())
        assertEquals(original, store.value)
        assertFalse(runtime.observeDynamicFeedFingerprint("fresh-feed", page(), routeVerified = true))
        assertEquals(original, store.value)
        assertTrue(runtime.observeDynamicFeedFingerprint("fresh-feed", page(), routeVerified = true))
        assertFalse(runtime.hasPendingCheckpointVerification())
        task.stop({}, {})
        assertEquals(null, store.value)
    }

    @Test
    fun reconnectRequiresCheckpointAndPutsExistingRuntimeBackBehindVerificationGate() {
        val store = object : AccountBrowseCheckpointRepository {
            var checkpoint: AccountBrowseCheckpoint? = null
            override fun load(nowEpochMs: Long): AccountBrowseCheckpoint? = checkpoint
            override fun save(checkpoint: AccountBrowseCheckpoint) { this.checkpoint = checkpoint }
            override fun clear() { checkpoint = null }
        }
        val runtime = runtime(checkpointRepository = store)
        assertEquals(false, runtime.restoreAfterServiceReconnect())
        runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB)
        assertTrue(runtime.restoreAfterServiceReconnect())
        assertEquals(AccountBrowsePhase.PAUSED, runtime.phase)
        assertEquals(com.freedom.features.recovery.RecoveryTransactionState.RECOVERING, runtime.recoveryState())
        assertTrue(runtime.hasPendingCheckpointVerification())
        assertTrue(runtime.beginCheckpointVerification())
        assertEquals(AccountBrowsePhase.WAIT_FOR_FEED_STABLE, runtime.phase)
    }

    @Test
    fun restoredBrowseCheckpointUsesSharedVerifierBeforeResumingExistingFeedPhase() {
        val store = FakeStore(savedCheckpoint())
        var unverifiedSteps = 0
        val runtime = runtime(store, currentRunGeneration = { 41L }) { unverifiedSteps++ }
        assertEquals(AccountBrowsePhase.PAUSED, runtime.phase)
        assertEquals(RecoveryTransactionState.RECOVERING, runtime.recoveryState())
        assertTrue(runtime.beginCheckpointVerification())

        val feed = page()
        assertFalse(runtime.observeDynamicFeedFingerprint("fresh-feed", feed, routeVerified = true))
        assertEquals(RecoveryTransactionState.VERIFYING, runtime.recoveryState())
        assertEquals(1, runtime.recoveryStableSamples())
        runtime.performStep()
        assertEquals(0, unverifiedSteps)

        assertTrue(runtime.observeDynamicFeedFingerprint("fresh-feed", feed, routeVerified = true))
        assertEquals(RecoveryTransactionState.ACTIVE, runtime.recoveryState())
        assertFalse(runtime.hasPendingCheckpointVerification())
        // The original WAIT_FOR_FEED_STABLE step must still re-read the same feed before countdown.
        assertTrue(runtime.observeDynamicFeedFingerprint("fresh-feed", feed, routeVerified = true))
        assertEquals(AccountBrowsePhase.WAIT_FOR_FEED_STABLE, runtime.phase)
        assertEquals(0, unverifiedSteps)
    }

    @Test
    fun invalidPageBetweenTwoSamplesCannotAuthorizeResume() {
        val runtime = runtime(FakeStore(savedCheckpoint()))
        assertTrue(runtime.beginCheckpointVerification())
        val feed = page()
        assertFalse(runtime.observeDynamicFeedFingerprint("feed-a", feed, routeVerified = true))
        assertFalse(runtime.observeDynamicFeedFingerprint("", page(BrowsePageKind.HOME), routeVerified = false))
        assertEquals(RecoveryTransactionState.RECOVERING, runtime.recoveryState())
        assertFalse(runtime.observeDynamicFeedFingerprint("feed-a", feed, routeVerified = true))
        assertEquals(1, runtime.recoveryStableSamples())
        assertTrue(runtime.hasPendingCheckpointVerification())
        assertTrue(runtime.observeDynamicFeedFingerprint("feed-a", feed, routeVerified = true))
    }

    @Test
    fun changedFeedFingerprintRestartsFreshStableSamplesWithoutClearingCheckpoint() {
        val store = FakeStore(savedCheckpoint())
        val runtime = runtime(store)
        assertTrue(runtime.beginCheckpointVerification())

        assertFalse(runtime.observeDynamicFeedFingerprint("feed-a", page(), routeVerified = true))
        assertFalse(runtime.observeDynamicFeedFingerprint("feed-b", page(), routeVerified = true))
        assertEquals(1, runtime.recoveryStableSamples())
        assertTrue(runtime.hasPendingCheckpointVerification())
        assertTrue(store.value != null)
        assertTrue(runtime.observeDynamicFeedFingerprint("feed-b", page(), routeVerified = true))
        assertFalse(runtime.hasPendingCheckpointVerification())
    }

    @Test
    fun missingRouteOrUnreadyFeedCannotCountAsVerifiedCheckpointEvidence() {
        val runtime = runtime(FakeStore(savedCheckpoint()))
        assertTrue(runtime.beginCheckpointVerification())
        assertFalse(runtime.observeDynamicFeedFingerprint("feed-a", page(), routeVerified = false))
        assertFalse(runtime.observeDynamicFeedFingerprint("feed-a", page().copy(confidence = 20), routeVerified = true))
        assertFalse(runtime.observeDynamicFeedFingerprint("feed-a", page().copy(windowAvailable = false), routeVerified = true))
        assertEquals(RecoveryTransactionState.RECOVERING, runtime.recoveryState())
        assertEquals(0, runtime.recoveryStableSamples())
        assertTrue(runtime.hasPendingCheckpointVerification())
    }

    @Test
    fun newlyVerifiedFeedMustStillMatchBeforeEnteringOriginalCountdownPhase() {
        val runtime = runtime(FakeStore(savedCheckpoint()))
        assertTrue(runtime.beginCheckpointVerification())
        assertFalse(runtime.observeDynamicFeedFingerprint("feed-a", page(), routeVerified = true))
        assertTrue(runtime.observeDynamicFeedFingerprint("feed-a", page(), routeVerified = true))
        assertFalse(runtime.observeDynamicFeedFingerprint("feed-b", page(), routeVerified = true))
        assertEquals(RecoveryTransactionState.RECOVERING, runtime.recoveryState())
    }

    /**
     * The messages tab is a legitimate Momo page but NOT the dynamic-feed recovery route.
     * Returning to the feed after a persisted browser checkpoint requires two independent
     * confirmed feed observations, followed by the existing fresh-phase recheck.
     */
    @Test
    fun messagesTabToDynamicFeedRequiresRouteProofAndTwoFreshSnapshotsBeforeBrowseStep() {
        val store = FakeStore(savedCheckpoint())
        var feedSteps = 0
        val runtime = runtime(store, currentRunGeneration = { 41L }) { feedSteps++ }
        assertTrue(runtime.beginCheckpointVerification())
        val messagesTab = page(BrowsePageKind.HOME).copy(
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            fingerprint = "momo-messages-tab"
        )
        val dynamics = page().copy(
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            fingerprint = "momo-dynamic-feed-window-18"
        )

        assertFalse(runtime.observeDynamicFeedFingerprint(
            messagesTab.fingerprint, messagesTab, routeVerified = false
        ))
        assertTrue(runtime.hasPendingCheckpointVerification())
        assertFalse(runtime.canExecuteAutomaticStep())
        runtime.performStep()
        assertEquals(0, feedSteps)
        assertTrue(store.value != null)

        assertFalse(runtime.observeDynamicFeedFingerprint(
            dynamics.fingerprint, dynamics, routeVerified = true
        ))
        assertEquals(1, runtime.recoveryStableSamples())
        assertFalse(runtime.canExecuteAutomaticStep())
        runtime.performStep()
        assertEquals(0, feedSteps)

        assertTrue(runtime.observeDynamicFeedFingerprint(
            dynamics.fingerprint, dynamics, routeVerified = true
        ))
        assertEquals(RecoveryTransactionState.ACTIVE, runtime.recoveryState())
        assertFalse(runtime.hasPendingCheckpointVerification())
        assertEquals(0, feedSteps)
        // Restore completion is not the existing feed-phase recheck; that remains separate.
        assertTrue(runtime.observeDynamicFeedFingerprint(
            dynamics.fingerprint, dynamics, routeVerified = true
        ))
        runtime.performStep()
        assertEquals(1, feedSteps)
        assertEquals(AccountBrowsePhase.WAIT_FOR_FEED_STABLE, runtime.phase)
    }

    /**
     * The dynamic-card detail return is not established by a BACK callback or a transient
     * HOME frame. Only two matching current-feed position snapshots may permit restoration.
     */
    @Test
    fun detailToDynamicsReturnRejectsHomeWrongPositionAndSingleFeedFrame() {
        val decision = FeedReturnVerificationPolicy
        var previous = ""
        var samples = 0

        fun observe(snapshot: String, isFeed: Boolean, positionMatches: Boolean): Boolean {
            val result = FeedReturnStability.update(
                previousSnapshot = previous,
                previousSamples = samples,
                currentSnapshot = snapshot,
                isFeedPage = isFeed,
                positionMatches = positionMatches,
                requiredSamples = 2
            )
            previous = result.lastSnapshot
            samples = result.stableSamples
            return result.isStable
        }

        assertFalse(observe("detail-window", isFeed = false, positionMatches = false))
        assertEquals(0, samples)
        assertEquals(FeedReturnVerificationPolicy.Decision.PAUSE_NOT_FEED_PAGE,
            decision.decide(false, false, false, deadlineReached = true))

        assertFalse(observe("feed-window-21-list-position-4", true, true))
        assertEquals(FeedReturnVerificationPolicy.Decision.WAIT,
            decision.decide(true, true, false, deadlineReached = false))
        assertFalse(observe("feed-window-21-list-position-5", true, false))
        assertEquals(0, samples)
        assertFalse(observe("feed-window-21-list-position-4", true, true))
        assertEquals(1, samples)
        assertTrue(observe("feed-window-21-list-position-4", true, true))
        assertEquals(2, samples)
        assertEquals(FeedReturnVerificationPolicy.Decision.RESTORED,
            decision.decide(true, true, true, deadlineReached = false))
        // A new HOME frame after verification is not a reusable feed-return permission.
        assertFalse(observe("messages-tab-window-22", false, false))
        assertEquals(0, samples)
        assertEquals(FeedReturnVerificationPolicy.Decision.WAIT,
            decision.decide(false, false, false, deadlineReached = false))
    }

    private class FakeStore(var value: AccountBrowseCheckpoint?) : AccountBrowseCheckpointRepository {
        override fun load(nowEpochMs: Long): AccountBrowseCheckpoint? = value
        override fun save(checkpoint: AccountBrowseCheckpoint) { value = checkpoint }
        override fun clear() { value = null }
    }

    private fun savedCheckpoint() = AccountBrowseCheckpoint(
        phase = AccountBrowsePhase.WAIT_FOR_LIST_RETURN.name,
        sourceFingerprint = "old-source",
        detailFingerprint = "old-detail",
        lastStableFingerprint = "old-list",
        sourceSnapshot = "old-business-snapshot",
        currentActivityClass = "FeedActivity",
        imageBrowserActive = false,
        swipeCount = 3,
        feedRefreshRecoveryActive = false,
        feedRefreshLastSnapshot = "",
        savedAtEpochMs = 100L
    )

    private fun page(kind: BrowsePageKind = BrowsePageKind.DYNAMIC_FEED) = BrowsePageEvidence(
        packageName = "com.immomo.momo",
        activityClass = "FeedActivity",
        pageKind = kind,
        fingerprint = "current-page-route",
        confidence = 100,
        reason = "FRESH_READ"
    )

    private fun runtime(
        checkpointRepository: AccountBrowseCheckpointRepository? = null,
        currentRunGeneration: () -> Long = { 0L },
        scheduler: TaskScheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask { }
        },
        onReadOnlyObservation: () -> Unit = {},
        onDetailLoad: () -> Unit = {},
        onDetailReturn: () -> Unit = {},
        isTouchActive: () -> Boolean = { false },
        onFeedStep: () -> Unit = {}
    ): AccountBrowseRuntime = AccountBrowseRuntime(
        scheduler = scheduler,
        onReadOnlyRecoveryObservation = onReadOnlyObservation,
        canScheduleStep = { true },
        isSessionEnabled = { true },
        isTouchActive = isTouchActive,
        targetPackage = { "com.immomo.momo" },
        checkpointRepository = checkpointRepository,
        currentRunGeneration = currentRunGeneration,
        onResetSession = {},
        actions = AccountBrowseRuntime.Actions(
            waitForDynamicTab = {},
            verifyNavigationAction = {},
            refreshDynamicFeed = {},
            verifyDynamicFeedRefresh = {},
            waitForFeedStable = onFeedStep,
            runFirstSwipeCountdown = {},
            performFeedScroll = {},
            verifyInitialSwipe = {},
            openVisibleFeedCard = {},
            checkDetailPageLoaded = onDetailLoad,
            returnFromDetailPage = onDetailReturn,
            waitForImageBrowserReturn = {},
            waitForDetailRestabilize = {},
            checkFeedListReturned = {}
        )
    )
}

class AccountBrowseSessionStateOwnerTest {




    @Test
    fun resetRestoresTheOriginalSessionDefaults() {
        val owner = AccountBrowseSessionStateOwner()
        owner.port.pauseReason = "manual"
        owner.port.touchActive = true
        owner.port.overlayPassthroughActive = true

        owner.port.reset()

        val reset = owner.snapshot()
        assertEquals("", reset.pauseReason)
        assertEquals(false, reset.touchActive)
        assertEquals(true, reset.overlayPassthroughActive)
    }

    @Test
    fun unknownPopupOutcomeIsRetainedUntilPopupStateChangesOrSessionReset() {
        val owner = AccountBrowseSessionStateOwner()
        owner.port.lastPopupSignature = "popup-a"
        owner.port.popupActionAttempts = 1
        owner.port.popupOutcomeUnknown = true

        assertEquals(true, owner.snapshot().popupOutcomeUnknown)
        owner.port.reset()
        assertEquals(false, owner.snapshot().popupOutcomeUnknown)
    }
}

class DynamicPageRecoveryTest {

    private fun managedRecoveryAtGenerationSeven(manager: UnifiedRecoveryTransactionManager) = DynamicPageRecovery(
        scheduler = noOpScheduler,
        targetPackage = { "com.immomo.momo" },
        currentRunGeneration = { 7L },
        sharedManager = manager
    )

    @Test
    fun unknown_page_requires_two_stable_fingerprints_before_resume() {
        val recovery = DynamicPageRecovery(
            scheduler = noOpScheduler,
            targetPackage = { "com.immomo.momo" },
            currentRunGeneration = { 7L }
        )

        assertEquals(
            RecoveryTransactionState.RECOVERING,
            recovery.observePage(
                BrowsePageEvidence(
                    packageName = "com.immomo.momo",
                    activityClass = "FeedActivity",
                    pageKind = BrowsePageKind.UNKNOWN,
                    fingerprint = "",
                    confidence = 0,
                    reason = "page_not_confirmed"
                )
            )
        )
        assertFalse(recovery.observeFingerprint("feed-a"))
        assertTrue(recovery.observeFingerprint("feed-a"))
        assertEquals(RecoveryTransactionState.ACTIVE, recovery.state())
    }

    @Test
    fun observationHintsReuseManagedVerificationWithoutRewindingOrWaivingFreshEvidence() {
        val manager = UnifiedRecoveryTransactionManager({ 7L })
        var plan: RecoveryScheduleSnapshot? = null
        var saves = 0
        val repository = object : RecoveryScheduleRepository {
            override fun load() = plan
            override fun save(snapshot: RecoveryScheduleSnapshot) { plan = snapshot; saves++ }
            override fun clear() { plan = null }
        }
        val recovery = DynamicPageRecovery(noOpScheduler, { "com.immomo.momo" }, { 7L },
            scheduleRepository = repository, sharedManager = manager)
        val unknown = BrowsePageEvidence("com.immomo.momo", "FeedActivity", BrowsePageKind.UNKNOWN, "", 0, "unknown")
        recovery.observePage(unknown)
        assertFalse(recovery.observeFingerprint("feed-a"))
        val before = plan
        val writes = saves
        repeat(300) { assertTrue(recovery.continuePendingObservation()) }
        assertEquals(before, plan)
        assertEquals(writes, saves)
        assertEquals(1, recovery.stableSamples())
        assertEquals(RecoveryTransactionState.VERIFYING, manager.snapshot("ACCOUNT_BROWSE")?.state)
        recovery.observePage(unknown.copy(reason = "actual_window_changed"))
        assertEquals(0, recovery.stableSamples())
        assertFalse(recovery.observeFingerprint("feed-b"))
        assertTrue(recovery.observeFingerprint("feed-b"))
        assertEquals(RecoveryTransactionState.ACTIVE, recovery.state())
        assertFalse(recovery.continuePendingObservation())
        assertEquals(null, manager.snapshot("ACCOUNT_BROWSE"))
    }

    @Test
    fun actualTouchEdgesReachTheSameRecoveryPlanWithoutCreatingAnotherTransaction() {
        var plan: RecoveryScheduleSnapshot? = null
        val repository = object : RecoveryScheduleRepository {
            override fun load() = plan
            override fun save(snapshot: RecoveryScheduleSnapshot) { plan = snapshot }
            override fun clear() { plan = null }
        }
        val recovery = DynamicPageRecovery(noOpScheduler, { "com.immomo.momo" }, { 7L },
            scheduleRepository = repository)
        recovery.observePage(BrowsePageEvidence("", "", BrowsePageKind.UNKNOWN, "", 0, "touch"))
        recovery.onUserInteractionStarted()
        assertEquals(true, plan?.touchActive)
        assertEquals(5, plan?.backoffStage)
        val duringTouch = plan
        repeat(100) { assertTrue(recovery.continuePendingObservation()) }
        assertEquals(duringTouch, plan)
        recovery.onUserInteractionEnded()
        assertEquals(false, plan?.touchActive)
        assertEquals(0, plan?.backoffStage)
        assertEquals(RecoveryTransactionState.RECOVERING, recovery.state())
    }



    @Test
    fun processRestartRestoresOnlyRecoveryObservationAndRequiresFreshDoubleSample() {
        var plan: RecoveryScheduleSnapshot? = RecoveryScheduleSnapshot(
            taskId = "ACCOUNT_BROWSE",
            routeId = "account-browse",
            runGeneration = 0L,
            recoveryReason = "UNKNOWN_PAGE",
            checkpointId = "account-browse-checkpoint",
            observationCount = 6L,
            nextObservationAtEpochMs = 0L,
            backoffStage = 5,
            touchActive = false
        )
        val repository = object : RecoveryScheduleRepository {
            override fun load(): RecoveryScheduleSnapshot? = plan
            override fun save(snapshot: RecoveryScheduleSnapshot) { plan = snapshot }
            override fun clear() { plan = null }
        }
        val recovery = DynamicPageRecovery(
            scheduler = noOpScheduler,
            targetPackage = { "com.immomo.momo" },
            currentRunGeneration = { 3L },
            scheduleRepository = repository
        )
        recovery.restoreFromCheckpoint(100L)
        assertEquals(RecoveryTransactionState.RECOVERING, recovery.state())
        assertEquals(3L, plan?.runGeneration)
        assertEquals(6L, plan?.observationCount)
        assertFalse(recovery.observeFingerprint("fresh-feed"))
        assertTrue(recovery.observeFingerprint("fresh-feed"))
        assertEquals(RecoveryTransactionState.ACTIVE, recovery.state())
        assertEquals(null, plan)
    }

    @Test
    fun managedInitialFeedStabilityStillRequiresTwoFreshSamples() {
        val manager = UnifiedRecoveryTransactionManager({ 7L })
        val recovery = managedRecoveryAtGenerationSeven(manager)

        assertFalse(recovery.observeFingerprint("fresh-feed"))
        assertEquals(RecoveryTransactionState.VERIFYING, recovery.state())
        assertEquals(RecoveryTransactionState.VERIFYING,
            manager.snapshot("ACCOUNT_BROWSE")?.state)
        assertTrue(recovery.observeFingerprint("fresh-feed"))
        assertEquals(RecoveryTransactionState.ACTIVE, recovery.state())
        assertEquals(null, manager.snapshot("ACCOUNT_BROWSE"))
    }

    @Test
    fun managedUnknownPageAndInterruptedFingerprintsCannotBypassProcessGate() {
        val manager = UnifiedRecoveryTransactionManager({ 11L })
        val recovery = DynamicPageRecovery(
            scheduler = noOpScheduler,
            targetPackage = { "com.immomo.momo" },
            currentRunGeneration = { 11L },
            sharedManager = manager
        )
        val unknown = BrowsePageEvidence(
            packageName = "com.immomo.momo",
            activityClass = "FeedActivity",
            pageKind = BrowsePageKind.UNKNOWN,
            fingerprint = "",
            confidence = 0,
            reason = "unconfirmed_page"
        )
        assertEquals(RecoveryTransactionState.RECOVERING, recovery.observePage(unknown))
        assertFalse(recovery.observeFingerprint("feed-v1"))
        assertEquals(RecoveryTransactionState.VERIFYING, manager.snapshot("ACCOUNT_BROWSE")?.state)
        recovery.observePage(unknown.copy(reason = "overlay_changed"))
        assertEquals(RecoveryTransactionState.RECOVERING, manager.snapshot("ACCOUNT_BROWSE")?.state)
        assertFalse(recovery.observeFingerprint(""))
        assertFalse(recovery.observeFingerprint("feed-v2"))
        assertTrue(recovery.observeFingerprint("feed-v2"))
        assertEquals(RecoveryTransactionState.ACTIVE, recovery.state())
        assertEquals(null, manager.snapshot("ACCOUNT_BROWSE"))
    }

    @Test
    fun restoredBrowseCheckpointUsesIndependentReducerLaneUntilBothSamplesConfirm() {
        val manager = UnifiedRecoveryTransactionManager({ 7L })
        val recovery = managedRecoveryAtGenerationSeven(manager)
        val page = BrowsePageEvidence(
            packageName = "com.immomo.momo",
            activityClass = "FeedActivity",
            pageKind = BrowsePageKind.DYNAMIC_FEED,
            fingerprint = "fresh-feed",
            confidence = 90,
            reason = "verified_feed"
        )
        val checkpoint = RecoveryCheckpoint(
            checkpointId = "account-browse-checkpoint",
            taskId = "ACCOUNT_BROWSE",
            routeId = "account-browse",
            runGeneration = 7L,
            executionPhase = "WAIT_FOR_FEED_STABLE",
            targetPackage = "com.immomo.momo",
            pageType = BrowsePageKind.DYNAMIC_FEED.name,
            pageFingerprint = "fresh-feed",
            targetIdentityFingerprint = null,
            businessCursor = null,
            completedRecordKeys = emptySet(),
            recoveryReason = "PROCESS_RESTART",
            savedAtEpochMs = 100L
        )
        recovery.restoreFromCheckpoint(100L)
        assertEquals(RecoveryTransactionState.RECOVERING, manager.snapshot("ACCOUNT_BROWSE")?.state)
        assertFalse(recovery.observeRestoredCheckpoint(checkpoint, page))
        assertEquals(RecoveryTransactionState.RECOVERING, manager.snapshot("ACCOUNT_BROWSE")?.state)
        assertEquals(RecoveryTransactionState.VERIFYING,
            manager.snapshot("ACCOUNT_BROWSE", "ACCOUNT_BROWSE_CHECKPOINT")?.state)
        assertTrue(recovery.observeRestoredCheckpoint(checkpoint, page))
        assertEquals(RecoveryTransactionState.ACTIVE, recovery.state())
        assertEquals(null, manager.snapshot("ACCOUNT_BROWSE"))
        assertEquals(null, manager.snapshot("ACCOUNT_BROWSE", "ACCOUNT_BROWSE_CHECKPOINT"))
    }

    @Test
    fun changedFreshFeedStartsNewManagedCheckpointVerificationFromZeroSamples() {
        val manager = UnifiedRecoveryTransactionManager({ 7L })
        val recovery = managedRecoveryAtGenerationSeven(manager)
        val page = BrowsePageEvidence(
            packageName = "com.immomo.momo",
            activityClass = "FeedActivity",
            pageKind = BrowsePageKind.DYNAMIC_FEED,
            fingerprint = "feed-v1",
            confidence = 90,
            reason = "verified"
        )
        val checkpoint = RecoveryCheckpoint(
            checkpointId = "account-browse-checkpoint",
            taskId = "ACCOUNT_BROWSE",
            routeId = "account-browse",
            runGeneration = 7L,
            executionPhase = "WAIT_FOR_FEED_STABLE",
            targetPackage = "com.immomo.momo",
            pageType = BrowsePageKind.DYNAMIC_FEED.name,
            pageFingerprint = "feed-v1",
            targetIdentityFingerprint = null,
            businessCursor = null,
            completedRecordKeys = emptySet(),
            recoveryReason = "PROCESS_RESTART",
            savedAtEpochMs = 100L
        )
        recovery.restoreFromCheckpoint(100L)
        assertFalse(recovery.observeRestoredCheckpoint(checkpoint, page))
        assertEquals(RecoveryTransactionState.VERIFYING,
            manager.snapshot("ACCOUNT_BROWSE", "ACCOUNT_BROWSE_CHECKPOINT")?.state)
        assertFalse(recovery.observeRestoredCheckpoint(
            checkpoint.copy(pageFingerprint = "feed-v2"),
            page.copy(fingerprint = "feed-v2")
        ))
        assertEquals(RecoveryTransactionState.RECOVERING,
            manager.snapshot("ACCOUNT_BROWSE")?.state)
        assertEquals(RecoveryTransactionState.VERIFYING,
            manager.snapshot("ACCOUNT_BROWSE", "ACCOUNT_BROWSE_CHECKPOINT")?.state)
        assertTrue(recovery.observeRestoredCheckpoint(
            checkpoint.copy(pageFingerprint = "feed-v2"),
            page.copy(fingerprint = "feed-v2")
        ))
        assertEquals(RecoveryTransactionState.ACTIVE, recovery.state())
    }

    private val noOpScheduler = object : TaskScheduler {
        override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask { }
    }
}
