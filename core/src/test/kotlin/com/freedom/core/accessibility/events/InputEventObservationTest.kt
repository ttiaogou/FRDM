package com.freedom.core.accessibility.events

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.freedom.core.accessibility.api.GesturePathCommand
import com.freedom.core.accessibility.api.GesturePoint
import com.freedom.core.accessibility.api.GestureFeedbackIntent
import com.freedom.core.accessibility.api.GestureSpec
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull

class DefaultAccessibilityEventRoutePolicyTest {
    private fun event(
        type: AccessibilityEventType,
        packageName: String = "com.immomo.momo"
    ) = AccessibilityEventEnvelope(
        type = type,
        packageName = packageName,
        className = "",
        contentChanges = emptySet(),
        eventTimeMillis = 1L,
        eventText = emptyList(),
        contentDescription = null,
        source = null
    )

    @Test
    fun globalTouchIsRoutedBeforePackageFiltering() {
        val router = DefaultAccessibilityEventRoutePolicy()
        assertEquals(
            AccessibilityEventRoute.GLOBAL_TOUCH,
            router.route(event(AccessibilityEventType.TOUCH_INTERACTION_START, ""), "com.immomo.momo", "com.freedom")
        )
    }

    @Test
    fun onlyTheSelectedNonFreedomPackageIsRoutedAsTargetApplication() {
        val router = DefaultAccessibilityEventRoutePolicy()
        assertEquals(
            AccessibilityEventRoute.TARGET_APPLICATION,
            router.route(event(AccessibilityEventType.VIEW_CLICKED), "com.immomo.momo", "com.freedom")
        )
        assertEquals(
            AccessibilityEventRoute.IGNORE,
            router.route(event(AccessibilityEventType.VIEW_CLICKED, "com.other.app"), "com.immomo.momo", "com.freedom")
        )
        assertEquals(
            AccessibilityEventRoute.IGNORE,
            router.route(event(AccessibilityEventType.VIEW_CLICKED, "com.freedom"), "com.freedom", "com.freedom")
        )
    }

    @Test
    fun duplicateWindowRetainsTheExisting250MillisecondBoundary() {
        val router = DefaultAccessibilityEventRoutePolicy()
        assertFalse(router.shouldSuppressDuplicate("same", 1_000L))
        assertTrue(router.shouldSuppressDuplicate("same", 1_249L))
        assertFalse(router.shouldSuppressDuplicate("same", 1_250L))
    }

    @Test
    fun duplicateSuppressionIsForAnIdenticalConsecutiveSignatureOnly() {
        val router = DefaultAccessibilityEventRoutePolicy()
        assertFalse(router.shouldSuppressDuplicate("a", 10_000L))
        assertFalse(router.shouldSuppressDuplicate("b", 10_050L))
        assertFalse(router.shouldSuppressDuplicate("a", 10_100L))
        router.resetDuplicateWindow()
        assertFalse(router.shouldSuppressDuplicate("a", 10_110L))
    }
}

class InputOriginClassifierTest {
    private fun assertTargetControlFeedbackDoesNotYield(decision: InputOriginDecision) {
        assertEquals(InputOrigin.APPLICATION_INTERNAL, decision.origin)
        assertEquals(InputOriginEvidence.TARGET_APPLICATION_CONTROL_FEEDBACK, decision.evidence)
        assertFalse(decision.shouldYieldAutomation)
    }

    private fun assertStaleTapFeedbackIsInternal(
        actionId: String,
        eventWindow: Int,
        pageGeneration: Long,
        eventTime: Long
    ) {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            actionId, TARGET_PACKAGE, ACTIVITY, 7L, 12, tap(242f, 883f), 10_000L
        )
        classifier.settleDispatchGesture(actionId, completed = true, settledAtUptimeMs = 10_180L)

        val decision = classifier.classify(
            event(AccessibilityEventType.VIEW_CLICKED, eventTime, ScreenRect(0, 832, 720, 979), eventWindow),
            ACTIVITY,
            pageGeneration
        )

        assertEquals("action=$actionId window=$eventWindow generation=$pageGeneration time=$eventTime",
            InputOrigin.APPLICATION_INTERNAL, decision.origin)
    }

    @Test
    fun clickInsideRegisteredTapTargetIsSelfInjected() {
        val diagnostics = mutableListOf<com.freedom.core.logging.RunDiagnosticInput>()
        val classifier = InputOriginClassifier(onDiagnostic = { diagnostics.add(it) })
        classifier.registerDispatchGesture(
            actionId = "tap-1",
            packageName = TARGET_PACKAGE,
            activityClass = ACTIVITY,
            pageGeneration = 7L,
            windowId = 12,
            gesture = tap(242f, 883f),
            submittedAtUptimeMs = 10_000L
        )
        classifier.settleDispatchGesture("tap-1", completed = true, settledAtUptimeMs = 10_180L)

        val decision = classifier.classify(
            event(
                AccessibilityEventType.VIEW_CLICKED,
                eventTime = 10_180L,
                bounds = ScreenRect(0, 832, 720, 979),
                windowId = 12
            ),
            currentActivityClass = ACTIVITY,
            currentPageGeneration = 7L
        )

        assertEquals(InputOrigin.SELF_INJECTED, decision.origin)
        assertEquals(InputOriginEvidence.FREEDOM_DISPATCH_GESTURE_LEDGER_MATCH, decision.evidence)
        assertEquals("tap-1", decision.actionId)
        assertFalse(decision.shouldYieldAutomation)
        assertEquals(listOf("REGISTERED", "COMPLETED"), diagnostics.map { it.reason })
        assertEquals(listOf("INPUT_DISPATCH_LEDGER", "INPUT_DISPATCH_LEDGER"), diagnostics.map { it.eventType })
        assertEquals(12, diagnostics.first().windowId)
        assertEquals(7L, diagnostics.first().pageGeneration)
        assertEquals(TARGET_PACKAGE, diagnostics.first().packageName)
        diagnostics.forEach { input ->
            assertEquals("tap-1", input.actionId)
            assertNull(input.inputOrigin)
            val typed = input.toEvent("run", 1L, 1L, 1L)
            val legacy = com.freedom.core.logging.RunLogBudgetPolicy.toEvent(input.message, "run", 1L, 1L, 1L)
            assertEquals(legacy.level, typed.level)
            assertEquals(legacy.category, typed.category)
            assertEquals(com.freedom.core.logging.RunIncidentEvidencePolicy.triggerLevel(legacy),
                com.freedom.core.logging.RunIncidentEvidencePolicy.triggerLevel(typed))
            assertEquals(com.freedom.core.logging.RunLogSeveritySource.PRODUCER_DECLARED, typed.severitySource)
        }
    }

    @Test
    fun clickOutsideRegisteredTapGeometryIsApplicationInternal() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            "tap-2", TARGET_PACKAGE, ACTIVITY, 7L, 12, tap(242f, 883f), 10_000L
        )
        classifier.settleDispatchGesture("tap-2", completed = true, settledAtUptimeMs = 10_180L)

        val decision = classifier.classify(
            event(AccessibilityEventType.VIEW_CLICKED, 10_180L, ScreenRect(0, 100, 720, 300), 12),
            ACTIVITY,
            7L
        )

        assertEquals(InputOrigin.APPLICATION_INTERNAL, decision.origin)
        assertFalse(decision.shouldYieldAutomation)
        assertEquals(InputOriginEvidence.TARGET_APPLICATION_CONTROL_FEEDBACK, decision.evidence)
    }

    @Test
    fun clickFromDifferentPageGenerationCannotMatchOldDispatch() {
        assertStaleTapFeedbackIsInternal("tap-3", eventWindow = 12, pageGeneration = 8L, eventTime = 10_180L)
    }

    @Test
    fun clickFromDifferentWindowCannotMatchOldDispatch() {
        assertStaleTapFeedbackIsInternal("tap-4", eventWindow = 13, pageGeneration = 7L, eventTime = 10_180L)
    }

    @Test
    fun clickOutsideActionTimeWindowCannotMatch() {
        assertStaleTapFeedbackIsInternal("tap-5", eventWindow = 12, pageGeneration = 7L, eventTime = 20_000L)
    }

    @Test
    fun ownFeedbackCanCorrelateBeforePlatformCallbackCompletes() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            "tap-pending", TARGET_PACKAGE, ACTIVITY, 7L, 12, tap(242f, 883f), 10_000L
        )

        val decision = classifier.classify(
            event(AccessibilityEventType.VIEW_CLICKED, 10_120L, ScreenRect(0, 832, 720, 979), 12),
            ACTIVITY,
            7L
        )

        assertEquals(InputOrigin.SELF_INJECTED, decision.origin)
        assertEquals("tap-pending", decision.actionId)
        assertFalse(decision.shouldYieldAutomation)
    }

    @Test
    fun cancelledDispatchControlFeedbackRemainsApplicationInternal() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            "tap-cancelled", TARGET_PACKAGE, ACTIVITY, 7L, 12, tap(242f, 883f), 10_000L
        )
        classifier.settleDispatchGesture("tap-cancelled", completed = false, settledAtUptimeMs = 10_100L)

        val decision = classifier.classify(
            event(AccessibilityEventType.VIEW_CLICKED, 10_120L, ScreenRect(0, 832, 720, 979), 12),
            ACTIVITY,
            7L
        )

        assertTargetControlFeedbackDoesNotYield(decision)
    }

    @Test
    fun scrollFromRegisteredSwipeIsSelfInjected() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            actionId = "swipe-1",
            packageName = TARGET_PACKAGE,
            activityClass = ACTIVITY,
            pageGeneration = 7L,
            windowId = 12,
            gesture = swipe(),
            submittedAtUptimeMs = 10_000L
        )
        classifier.settleDispatchGesture("swipe-1", completed = true, settledAtUptimeMs = 10_160L)

        val decision = classifier.classify(
            event(
                AccessibilityEventType.VIEW_SCROLLED,
                eventTime = 10_160L,
                bounds = ScreenRect(0, 156, 720, 1486),
                windowId = 12,
                scrollable = true
            ),
            ACTIVITY,
            7L
        )

        assertEquals(InputOrigin.SELF_INJECTED, decision.origin)
        assertEquals("swipe-1", decision.actionId)
    }

    @Test
    fun delayedScrollFeedbackAfterCompletedSwipeRemainsSelfInjected() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            actionId = "swipe-delayed-feedback",
            packageName = TARGET_PACKAGE,
            activityClass = ACTIVITY,
            pageGeneration = 7L,
            windowId = 12,
            gesture = swipe(),
            submittedAtUptimeMs = 10_000L
        )
        // Android completes the 450 ms stroke at 10_450 ms. The reproduced failure arrived
        // more than 400 ms after completion and just beyond the old submit-relative deadline.
        classifier.settleDispatchGesture(
            "swipe-delayed-feedback",
            completed = true,
            settledAtUptimeMs = 10_450L
        )

        val decision = classifier.classify(
            event(
                AccessibilityEventType.VIEW_SCROLLED,
                eventTime = 10_883L,
                bounds = ScreenRect(0, 156, 720, 1486),
                windowId = 12,
                scrollable = true
            ),
            ACTIVITY,
            7L
        )

        assertEquals(InputOrigin.SELF_INJECTED, decision.origin)
        assertEquals("swipe-delayed-feedback", decision.actionId)
        assertFalse(decision.shouldYieldAutomation)
    }

    @Test
    fun navigationTabTapCannotClaimScrollablePageFeedback() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            actionId = "message-tab-refresh",
            packageName = TARGET_PACKAGE,
            activityClass = ACTIVITY,
            pageGeneration = 7L,
            windowId = 12,
            gesture = tap(334f, 1519f, GestureFeedbackIntent.NAVIGATION_TAB),
            submittedAtUptimeMs = 10_000L
        )
        classifier.settleDispatchGesture(
            "message-tab-refresh",
            completed = true,
            settledAtUptimeMs = 10_090L
        )

        val decision = classifier.classify(
            event(
                AccessibilityEventType.VIEW_SCROLLED,
                eventTime = 13_700L,
                bounds = ScreenRect(0, 156, 720, 1486),
                windowId = 12,
                scrollable = true
            ),
            ACTIVITY,
            7L
        )

        assertEquals(InputOrigin.APPLICATION_INTERNAL, decision.origin)
        assertEquals(InputOriginEvidence.TARGET_APPLICATION_CONTROL_FEEDBACK, decision.evidence)
        assertTrue(decision.actionId == null)
    }

    @Test
    fun ordinaryTapCannotClaimAdjacentRecyclerViewRefresh() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            "ordinary-tap", TARGET_PACKAGE, ACTIVITY, 7L, 12, tap(334f, 1519f), 10_000L
        )
        classifier.settleDispatchGesture("ordinary-tap", completed = true, settledAtUptimeMs = 10_090L)

        val decision = classifier.classify(
            event(
                AccessibilityEventType.VIEW_SCROLLED,
                eventTime = 10_200L,
                bounds = ScreenRect(0, 156, 720, 1486),
                windowId = 12,
                scrollable = true
            ),
            ACTIVITY,
            7L
        )

        assertEquals(InputOrigin.APPLICATION_INTERNAL, decision.origin)
    }

    @Test
    fun navigationTabTapCannotClaimDistantOrLateScrollFeedback() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            "message-tab-bounded", TARGET_PACKAGE, ACTIVITY, 7L, 12,
            tap(334f, 1519f, GestureFeedbackIntent.NAVIGATION_TAB), 10_000L
        )
        classifier.settleDispatchGesture("message-tab-bounded", completed = true, settledAtUptimeMs = 10_090L)

        val distant = classifier.classify(
            event(AccessibilityEventType.VIEW_SCROLLED, 10_200L, ScreenRect(0, 156, 720, 1300), 12, scrollable = true),
            ACTIVITY,
            7L
        )
        val late = classifier.classify(
            event(AccessibilityEventType.VIEW_SCROLLED, 14_591L, ScreenRect(0, 156, 720, 1486), 12, scrollable = true),
            ACTIVITY,
            7L
        )

        assertEquals(InputOrigin.APPLICATION_INTERNAL, distant.origin)
        assertEquals(InputOrigin.APPLICATION_INTERNAL, late.origin)
    }

    @Test
    fun navigationTabTapNeverOwnsScrollFeedbackAcrossPageGenerationsOrWindows() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            "message-tab-generation-bound", TARGET_PACKAGE, ACTIVITY, 7L, 12,
            tap(334f, 1519f, GestureFeedbackIntent.NAVIGATION_TAB), 10_000L
        )
        classifier.settleDispatchGesture(
            "message-tab-generation-bound", completed = true, settledAtUptimeMs = 10_090L
        )

        val decision = classifier.classify(
            event(
                AccessibilityEventType.VIEW_SCROLLED,
                eventTime = 10_200L,
                bounds = ScreenRect(0, 156, 720, 1486),
                windowId = 13,
                scrollable = true
            ),
            ACTIVITY,
            8L
        )

        assertEquals(InputOrigin.APPLICATION_INTERNAL, decision.origin)
        assertEquals(InputOriginEvidence.TARGET_APPLICATION_CONTROL_FEEDBACK, decision.evidence)
        assertEquals(null, decision.actionId)
    }

    @Test
    fun uncorrelatedScrollAfterNavigationTapIsTargetApplicationFeedback() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            "message-tab-touch-overlap", TARGET_PACKAGE, ACTIVITY, 7L, 12,
            tap(334f, 1519f, GestureFeedbackIntent.NAVIGATION_TAB), 10_000L
        )
        classifier.settleDispatchGesture(
            "message-tab-touch-overlap", completed = true, settledAtUptimeMs = 10_090L
        )
        classifier.classify(
            event(AccessibilityEventType.TOUCH_INTERACTION_START, 10_100L, null, -1),
            ACTIVITY,
            7L
        )

        val decision = classifier.classify(
            event(
                AccessibilityEventType.VIEW_SCROLLED,
                eventTime = 10_200L,
                bounds = ScreenRect(0, 156, 720, 1486),
                windowId = 12,
                scrollable = true
            ),
            ACTIVITY,
            7L
        )

        assertEquals(InputOrigin.APPLICATION_INTERNAL, decision.origin)
        assertEquals(InputOriginEvidence.TARGET_APPLICATION_CONTROL_FEEDBACK, decision.evidence)
    }

    @Test
    fun scrollFeedbackBeyondPostCompletionGraceIsApplicationInternalWhenNotOverlapping() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            "swipe-too-late",
            TARGET_PACKAGE,
            ACTIVITY,
            7L,
            12,
            swipe(),
            10_000L
        )
        classifier.settleDispatchGesture("swipe-too-late", completed = true, settledAtUptimeMs = 10_450L)

        val decision = classifier.classify(
            event(
                AccessibilityEventType.VIEW_SCROLLED,
                eventTime = 11_851L,
                bounds = ScreenRect(0, 156, 720, 1486),
                windowId = 12,
                scrollable = true
            ),
            ACTIVITY,
            7L
        )

        assertEquals(InputOrigin.APPLICATION_INTERNAL, decision.origin)
        assertFalse(decision.shouldYieldAutomation)
    }

    @Test
    fun touchBoundaryRemainsUnknownButTargetScrollFeedbackIsApplicationInternal() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            "swipe-touch-overlap", TARGET_PACKAGE, ACTIVITY, 7L, 12, swipe(), 10_000L
        )
        classifier.settleDispatchGesture(
            "swipe-touch-overlap",
            completed = true,
            settledAtUptimeMs = 10_450L
        )

        val touch = classifier.classify(
            event(AccessibilityEventType.TOUCH_INTERACTION_START, 10_500L, null, -1),
            ACTIVITY,
            7L
        )
        val scroll = classifier.classify(
            event(
                AccessibilityEventType.VIEW_SCROLLED,
                eventTime = 10_883L,
                bounds = ScreenRect(0, 156, 720, 1486),
                windowId = 12,
                scrollable = true
            ),
            ACTIVITY,
            7L
        )

        assertEquals(InputOrigin.UNKNOWN, touch.origin)
        assertEquals(InputOrigin.APPLICATION_INTERNAL, scroll.origin)
        assertEquals(InputOriginEvidence.TARGET_APPLICATION_CONTROL_FEEDBACK, scroll.evidence)
        assertFalse(scroll.shouldYieldAutomation)
    }

    @Test
    fun touchInteractionBoundaryRemainsUnknownEvenWhileFreedomGestureIsActive() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            "swipe-active", TARGET_PACKAGE, ACTIVITY, 7L, 12, swipe(), 10_000L
        )

        val decision = classifier.classify(
            event(
                AccessibilityEventType.TOUCH_INTERACTION_START,
                eventTime = 10_100L,
                bounds = null,
                windowId = -1
            ),
            ACTIVITY,
            7L
        )

        assertEquals(InputOrigin.UNKNOWN, decision.origin)
        assertEquals(InputOriginEvidence.GLOBAL_TOUCH_EVENT_WITHOUT_ACTOR_PROVENANCE, decision.evidence)
        assertTrue(decision.shouldYieldAutomation)
    }

    @Test
    fun globalTouchBoundaryRemainsUnknownButTargetClickFeedbackIsApplicationInternal() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            "tap-overlap", TARGET_PACKAGE, ACTIVITY, 7L, 12, tap(242f, 883f), 10_000L
        )

        val touch = classifier.classify(
            event(AccessibilityEventType.TOUCH_INTERACTION_START, 10_090L, null, -1),
            ACTIVITY,
            7L
        )
        val click = classifier.classify(
            event(AccessibilityEventType.VIEW_CLICKED, 10_180L, ScreenRect(0, 832, 720, 979), 12),
            ACTIVITY,
            7L
        )

        assertEquals(InputOrigin.UNKNOWN, touch.origin)
        assertEquals(InputOrigin.APPLICATION_INTERNAL, click.origin)
        assertEquals(InputOriginEvidence.TARGET_APPLICATION_CONTROL_FEEDBACK, click.evidence)
        assertFalse(click.shouldYieldAutomation)
    }

    @Test
    fun clickAfterFeedbackGraceWindowIsNotAttributedToOldAction() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            "tap-expired", TARGET_PACKAGE, ACTIVITY, 7L, 12, tap(242f, 883f), 10_000L
        )
        classifier.settleDispatchGesture("tap-expired", completed = true, settledAtUptimeMs = 10_180L)

        val decision = classifier.classify(
            event(AccessibilityEventType.VIEW_CLICKED, 10_581L, ScreenRect(0, 832, 720, 979), 12),
            ACTIVITY,
            7L
        )

        assertEquals(InputOrigin.APPLICATION_INTERNAL, decision.origin)
        assertFalse(decision.shouldYieldAutomation)
    }

    @Test
    fun knownWindowMustMatchWhenEventWindowIsUnavailable() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            "tap-no-window", TARGET_PACKAGE, ACTIVITY, 7L, 12, tap(242f, 883f), 10_000L
        )

        val decision = classifier.classify(
            event(AccessibilityEventType.VIEW_CLICKED, 10_180L, ScreenRect(0, 832, 720, 979), -1),
            ACTIVITY,
            7L
        )

        assertEquals(InputOrigin.APPLICATION_INTERNAL, decision.origin)
    }

    @Test
    fun ambiguousFreedomActionCorrelationDoesNotMakeTargetControlExternal() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            "tap-multi-1", TARGET_PACKAGE, ACTIVITY, 7L, 12, tap(242f, 883f), 10_000L
        )
        classifier.registerDispatchGesture(
            "tap-multi-2", TARGET_PACKAGE, ACTIVITY, 7L, 12, tap(242f, 883f), 10_050L
        )

        val decision = classifier.classify(
            event(AccessibilityEventType.VIEW_CLICKED, 10_180L, ScreenRect(0, 832, 720, 979), 12),
            ACTIVITY,
            7L
        )

        assertTargetControlFeedbackDoesNotYield(decision)
    }

    @Test
    fun settledActionBecomesRetainedAndCannotRemainACandidate() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            "tap-retained", TARGET_PACKAGE, ACTIVITY, 7L, 12, tap(242f, 883f), 10_000L
        )
        classifier.settleDispatchGesture("tap-retained", completed = true, settledAtUptimeMs = 10_100L)

        val decision = classifier.classify(
            event(AccessibilityEventType.VIEW_CLICKED, 10_700L, ScreenRect(0, 832, 720, 979), 12),
            ACTIVITY,
            7L
        )

        assertEquals(InputOrigin.APPLICATION_INTERNAL, decision.origin)
        assertEquals(InputOriginEvidence.TARGET_APPLICATION_CONTROL_FEEDBACK, decision.evidence)
    }

    @Test
    fun navigationEntryTransitionClaimsOnlyFirstScrollableFeedbackOnExactTargetPage() {
        val diagnostics = mutableListOf<com.freedom.core.logging.RunDiagnosticInput>()
        val classifier = InputOriginClassifier(onDiagnostic = { diagnostics.add(it) })
        classifier.registerDispatchGesture(
            "open-greetings", TARGET_PACKAGE, ACTIVITY, 7L, 12,
            tap(242f, 883f, GestureFeedbackIntent.NAVIGATION_ENTRY), 10_000L,
            sourceCommandId = "business-entry-7"
        )
        classifier.settleDispatchGesture("open-greetings", completed = true, settledAtUptimeMs = 10_100L)
        classifier.noteActivityTransition(
            packageName = TARGET_PACKAGE,
            targetActivityClass = "com.immomo.momo.sayhi.NewSayHiSessionListActivity",
            sourcePageGeneration = 7L,
            targetPageGeneration = 8L,
            targetWindowId = 21,
            transitionAtUptimeMs = 10_180L
        )

        val attached = requireNotNull(classifier.takeAttachedSelfNavigation())
        assertEquals("open-greetings", attached.actionId)
        assertEquals("business-entry-7", attached.sourceCommandId)
        assertEquals(12, attached.sourceWindowId)
        assertEquals(7L, attached.sourcePageGeneration)
        assertEquals(8L, attached.targetPageGeneration)
        assertEquals(21, attached.targetWindowId)
        assertNull(classifier.takeAttachedSelfNavigation())
        val attribution = diagnostics.last()
        assertEquals("INPUT_NAVIGATION_ATTRIBUTION", attribution.eventType)
        assertEquals("ATTACHED", attribution.reason)
        assertEquals("open-greetings", attribution.actionId)
        assertEquals(21, attribution.windowId)
        assertEquals(8L, attribution.pageGeneration)
        assertEquals(com.freedom.core.logging.RunLogLevel.INFO, attribution.level)
        assertNull(com.freedom.core.logging.RunIncidentEvidencePolicy.triggerLevel(
            attribution.toEvent("run", 1L, 1L, 1L)))
        assertNull(attribution.inputOrigin)

        val first = classifier.classify(
            event(AccessibilityEventType.VIEW_SCROLLED, 10_220L, ScreenRect(0, 100, 720, 1_400), 21, scrollable = true),
            "com.immomo.momo.sayhi.NewSayHiSessionListActivity",
            8L
        )
        val second = classifier.classify(
            event(AccessibilityEventType.VIEW_SCROLLED, 10_240L, ScreenRect(0, 100, 720, 1_400), 21, scrollable = true),
            "com.immomo.momo.sayhi.NewSayHiSessionListActivity",
            8L
        )

        assertEquals(InputOrigin.SELF_INJECTED, first.origin)
        assertEquals(InputOriginEvidence.AUTONOMOUS_NAVIGATION_TRANSITION_MATCH, first.evidence)
        assertEquals("open-greetings", first.actionId)
        assertEquals(InputOrigin.APPLICATION_INTERNAL, second.origin)
    }

    @Test
    fun intermediateNavigationRequiresOneCurrentDestinationEventAndOriginalDispatch() {
        fun setup(): Pair<InputOriginClassifier, SelfNavigationTransition> {
            val classifier = InputOriginClassifier()
            classifier.registerDispatchGesture("entry", TARGET_PACKAGE, ACTIVITY, 18L, 724,
                tap(242f, 883f, GestureFeedbackIntent.NAVIGATION_ENTRY), 10_000L, sourceCommandId = "nearby-8-33")
            classifier.settleDispatchGesture("entry", completed = true, settledAtUptimeMs = 10_100L)
            classifier.noteActivityTransition(TARGET_PACKAGE, "com.immomo.momo.android.view.dialog.h",
                18L, 19L, 792, 10_300L, runGeneration = 8L, intermediateWindow = true)
            return classifier to requireNotNull(classifier.takeAttachedSelfNavigation())
        }
        val profile = WindowRef(TARGET_PACKAGE, "", 19L, 791)
        val content = event(AccessibilityEventType.WINDOW_CONTENT_CHANGED, 10_500L, null, 791)
        fun observe(c: InputOriginClassifier) = c.noteIntermediateNavigationWindow(content, 19L)
        fun confirm(c: InputOriginClassifier, t: SelfNavigationTransition, w: WindowRef = profile,
                    run: Long = 8L, now: Long = 11_000L) =
            c.confirmIntermediateNavigationDestination(t, w, run, now)
        val (classifier, intermediate) = setup()
        assertTrue(intermediate.intermediateWindow)
        assertNull(confirm(classifier, intermediate))
        classifier.noteIntermediateNavigationWindow(content.copy(windowId = 724), 19L)
        classifier.noteIntermediateNavigationWindow(content.copy(windowId = 792), 19L)
        classifier.noteIntermediateNavigationWindow(content.copy(packageName = "foreign"), 19L)
        classifier.noteIntermediateNavigationWindow(content, 20L)
        assertNull(confirm(classifier, intermediate))
        observe(classifier)
        assertNull(confirm(classifier, intermediate, profile.copy(windowId = 790)))
        assertNull(confirm(classifier, intermediate, profile.copy(generation = 20L)))
        assertNull(confirm(classifier, intermediate, profile.copy(packageName = "foreign")))
        assertNull(confirm(classifier, intermediate, run = 9L))
        assertNull(confirm(classifier, intermediate.copy(sourceCommandId = "other")))
        val result = requireNotNull(confirm(classifier, intermediate))
        assertEquals("nearby-8-33", result.sourceCommandId)
        assertEquals(724, result.sourceWindowId)
        assertEquals(791, result.targetWindowId)
        assertEquals("", result.targetActivityClass)
        assertEquals(19L, result.targetPageGeneration)
        assertTrue(result.observedDestination)
        assertFalse(result.intermediateWindow)
        assertNull(confirm(classifier, intermediate))

        val (ambiguous, a) = setup()
        observe(ambiguous)
        ambiguous.noteIntermediateNavigationWindow(content.copy(windowId = 793), 19L)
        assertNull(confirm(ambiguous, a))
        val (touched, t) = setup()
        observe(touched)
        touched.classify(event(AccessibilityEventType.TOUCH_INTERACTION_START, 10_600L, null, 791), "", 19L)
        assertNull(confirm(touched, t))
        val (cancelled, x) = setup()
        observe(cancelled)
        cancelled.settleDispatchGesture("entry", completed = false, settledAtUptimeMs = 10_600L)
        assertNull(confirm(cancelled, x))
        val (expired, e) = setup()
        observe(expired)
        assertNull(confirm(expired, e, now = 12_101L))
        val (competing, q) = setup()
        observe(competing)
        competing.registerDispatchGesture("other-entry", TARGET_PACKAGE, ACTIVITY, 19L, 791,
            tap(242f, 883f, GestureFeedbackIntent.NAVIGATION_ENTRY), 10_700L)
        assertNull(confirm(competing, q))
    }

    @Test
    fun ambiguousNavigationTicketsDoNotTurnTargetListInitializationIntoUnknown() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            "open-list-a", TARGET_PACKAGE, ACTIVITY, 6L, 12,
            tap(242f, 883f, GestureFeedbackIntent.NAVIGATION_ENTRY), 10_000L
        )
        classifier.settleDispatchGesture("open-list-a", completed = true, settledAtUptimeMs = 10_080L)
        classifier.noteActivityTransition(
            TARGET_PACKAGE, "com.immomo.momo.message.MessageListActivity", 6L, 8L, 21, 10_100L
        )
        classifier.registerDispatchGesture(
            "open-list-b", TARGET_PACKAGE, ACTIVITY, 7L, 13,
            tap(334f, 1_519f, GestureFeedbackIntent.NAVIGATION_ENTRY), 10_200L
        )
        classifier.settleDispatchGesture("open-list-b", completed = true, settledAtUptimeMs = 10_280L)
        classifier.noteActivityTransition(
            TARGET_PACKAGE, "com.immomo.momo.message.MessageListActivity", 7L, 8L, 21, 10_300L
        )

        val decision = classifier.classify(
            event(
                AccessibilityEventType.VIEW_SCROLLED,
                10_400L,
                ScreenRect(0, 156, 720, 336),
                21,
                scrollable = true
            ),
            "com.immomo.momo.message.MessageListActivity",
            8L
        )

        assertTargetControlFeedbackDoesNotYield(decision)
    }

    @Test
    fun globalTouchOnNavigationTargetPageInvalidatesTransitionTicket() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            "open-greetings-touch", TARGET_PACKAGE, ACTIVITY, 7L, 12,
            tap(242f, 883f, GestureFeedbackIntent.NAVIGATION_ENTRY), 10_000L
        )
        classifier.settleDispatchGesture("open-greetings-touch", completed = true, settledAtUptimeMs = 10_100L)
        classifier.noteActivityTransition(
            TARGET_PACKAGE,
            "com.immomo.momo.sayhi.NewSayHiSessionListActivity",
            7L,
            8L,
            21,
            10_180L
        )
        classifier.classify(
            event(AccessibilityEventType.TOUCH_INTERACTION_START, 10_200L, null, -1),
            "com.immomo.momo.sayhi.NewSayHiSessionListActivity",
            8L
        )

        val decision = classifier.classify(
            event(AccessibilityEventType.VIEW_SCROLLED, 10_240L, ScreenRect(0, 100, 720, 1_400), 21, scrollable = true),
            "com.immomo.momo.sayhi.NewSayHiSessionListActivity",
            8L
        )

        assertEquals(InputOrigin.APPLICATION_INTERNAL, decision.origin)
    }

    @Test
    fun sameAutonomousTapFeedbackCannotBeConsumedTwice() {
        val classifier = InputOriginClassifier()
        classifier.registerDispatchGesture(
            "tap-once", TARGET_PACKAGE, ACTIVITY, 7L, 12, tap(242f, 883f), 10_000L
        )

        val first = classifier.classify(
            event(AccessibilityEventType.VIEW_CLICKED, 10_100L, ScreenRect(0, 832, 720, 979), 12),
            ACTIVITY,
            7L
        )
        val second = classifier.classify(
            event(AccessibilityEventType.VIEW_CLICKED, 10_120L, ScreenRect(0, 832, 720, 979), 12),
            ACTIVITY,
            7L
        )

        assertEquals(InputOrigin.SELF_INJECTED, first.origin)
        assertEquals(InputOrigin.APPLICATION_INTERNAL, second.origin)
    }

    @Test
    fun uncorrelatedTargetClickDoesNotBecomePhysicalUserByInference() {
        val classifier = InputOriginClassifier()
        val decision = classifier.classify(
            event(AccessibilityEventType.VIEW_CLICKED, 10_180L, ScreenRect(10, 10, 100, 100), 12),
            ACTIVITY,
            7L
        )

        assertEquals(InputOrigin.APPLICATION_INTERNAL, decision.origin)
        assertFalse(decision.shouldYieldAutomation)
    }

    @Test
    fun targetApplicationControlFeedbackIsFilteredEvenWithInvalidGeometry() {
        val classifier = InputOriginClassifier()
        val invalidBounds = event(
            AccessibilityEventType.VIEW_SCROLLED,
            10_180L,
            ScreenRect(720, 156, 720, 1_486),
            12,
            scrollable = true
        )

        val decision = classifier.classify(
            invalidBounds,
            ACTIVITY,
            7L,
            targetPackage = TARGET_PACKAGE
        )

        assertTargetControlFeedbackDoesNotYield(decision)
    }

    @Test
    fun targetApplicationControlFeedbackIsFilteredEvenWhenSourceSnapshotIsMissing() {
        val classifier = InputOriginClassifier()
        val targetEvent = event(
            AccessibilityEventType.VIEW_SCROLLED,
            10_180L,
            null,
            12
        ).copy(source = null)

        val decision = classifier.classify(
            targetEvent,
            ACTIVITY,
            7L,
            targetPackage = TARGET_PACKAGE
        )

        assertTargetControlFeedbackDoesNotYield(decision)
    }

    @Test
    fun eventFromAnotherPackageIsNotFilteredAsTargetApplicationInternal() {
        val classifier = InputOriginClassifier()
        val otherAppEvent = event(
            AccessibilityEventType.VIEW_CLICKED,
            10_180L,
            ScreenRect(10, 10, 100, 100),
            12
        ).copy(packageName = "com.other.app")

        val decision = classifier.classify(
            otherAppEvent,
            ACTIVITY,
            7L,
            targetPackage = TARGET_PACKAGE
        )

        assertEquals(InputOrigin.UNKNOWN, decision.origin)
        assertTrue(decision.shouldYieldAutomation)
    }

    @Test
    fun verifiedBackMatchesOnlyItsExpectedDestinationAndConsumesOnce() {
        val classifier = InputOriginClassifier()
        val source = WindowRef(TARGET_PACKAGE, ACTIVITY, 7L, 12)
        val destination = "com.example.ReturnActivity"
        val id = classifier.registerExpectedSelfNavigation(source, destination, 3L, 10_000L)
        assertNotNull(id)
        classifier.noteActivityTransition(TARGET_PACKAGE, destination, 7L, 9L, 21, 10_180L, 3L)
        val attached = classifier.takeAttachedSelfNavigation()
        assertEquals(id, attached?.actionId)
        assertEquals(7L, attached?.sourcePageGeneration)
        assertEquals(9L, attached?.targetPageGeneration)
        assertEquals(21, attached?.targetWindowId)
        classifier.noteActivityTransition(TARGET_PACKAGE, destination, 7L, 9L, 21, 10_200L, 3L)
        assertNull(classifier.takeAttachedSelfNavigation())
    }

    @Test
    fun verifiedIdentityBackRegistersWithoutSourceActivityButStillRequiresExactTransition() {
        val source = WindowRef(TARGET_PACKAGE, "", 7L, 12)
        val destination = "com.example.ReturnActivity"
        val classifier = InputOriginClassifier()
        assertNull(classifier.registerExpectedSelfNavigation(source, destination, 3L, 10_000L))
        val id = classifier.registerExpectedSelfNavigation(
            source, destination, 3L, 10_000L, sourceIdentityVerified = true
        )
        assertNotNull(id)
        classifier.noteActivityTransition(TARGET_PACKAGE, destination, 7L, 9L, 21, 10_180L, 3L)
        assertEquals(id, classifier.takeAttachedSelfNavigation()?.actionId)
        classifier.noteActivityTransition(TARGET_PACKAGE, destination, 7L, 9L, 21, 10_200L, 3L)
        assertNull(classifier.takeAttachedSelfNavigation())
        assertNotNull(classifier.registerExpectedSelfNavigation(
            source, destination, 3L, 11_000L, sourceIdentityVerified = true
        ))
        classifier.noteActivityTransition(TARGET_PACKAGE, destination, 7L, 9L, 21, 11_180L, 4L)
        assertNull(classifier.takeAttachedSelfNavigation())
        assertNull(classifier.registerExpectedSelfNavigation(
            source.copy(windowId = -1), destination, 3L, 12_000L, sourceIdentityVerified = true
        ))
        assertNull(classifier.registerExpectedSelfNavigation(
            source, null, 3L, 12_000L, sourceIdentityVerified = true
        ))
    }

    @Test
    fun verifiedBackRejectsWrongSourceRunDestinationTimeAndUnknownWindow() {
        val source = WindowRef(TARGET_PACKAGE, ACTIVITY, 7L, 12)
        val destination = "com.example.ReturnActivity"
        fun check(sourceGeneration: Long = 7L, run: Long = 3L, activity: String = destination,
                  eventTime: Long = 10_180L, window: Int = 21, generation: Long = 9L) {
            val classifier = InputOriginClassifier()
            assertNotNull(classifier.registerExpectedSelfNavigation(source, destination, 3L, 10_000L))
            classifier.noteActivityTransition(TARGET_PACKAGE, activity, sourceGeneration,
                generation, window, eventTime, run)
            assertNull(classifier.takeAttachedSelfNavigation())
        }
        check(sourceGeneration = 8L)
        check(run = 4L)
        check(activity = ACTIVITY)
        check(eventTime = 9_999L)
        check(eventTime = 12_501L)
        check(window = -1)
        check(generation = 7L)
    }

    @Test
    fun rejectedBackAndOverlappingTouchCannotAttachLaterNavigation() {
        val source = WindowRef(TARGET_PACKAGE, ACTIVITY, 7L, 12)
        val destination = "com.example.ReturnActivity"
        val classifier = InputOriginClassifier()
        val rejected = requireNotNull(classifier.registerExpectedSelfNavigation(source, destination, 3L, 10_000L))
        classifier.rejectExpectedSelfNavigation(rejected, "PLATFORM_BACK_REJECTED")
        classifier.noteActivityTransition(TARGET_PACKAGE, destination, 7L, 8L, 21, 10_100L, 3L)
        assertNull(classifier.takeAttachedSelfNavigation())
        classifier.registerExpectedSelfNavigation(source, destination, 3L, 11_000L)
        classifier.noteExpectedNavigationTouch(11_010L)
        classifier.noteActivityTransition(TARGET_PACKAGE, destination, 7L, 8L, 21, 11_100L, 3L)
        assertNull(classifier.takeAttachedSelfNavigation())
    }

    @Test
    fun dialogOnlyBackReplacesPendingTicketWithoutClaimingPageTransition() {
        val classifier = InputOriginClassifier()
        val source = WindowRef(TARGET_PACKAGE, ACTIVITY, 7L, 12)
        val destination = "com.example.ReturnActivity"
        classifier.registerExpectedSelfNavigation(source, destination, 3L, 10_000L)
        assertNull(classifier.registerExpectedSelfNavigation(source, null, 3L, 10_010L))
        classifier.noteActivityTransition(TARGET_PACKAGE, destination, 7L, 8L, 21, 10_100L, 3L)
        assertNull(classifier.takeAttachedSelfNavigation())
    }

    @Test
    fun competingTapAndBackRemainAmbiguousAndCannotReuseBackTicket() {
        val classifier = InputOriginClassifier()
        val source = WindowRef(TARGET_PACKAGE, ACTIVITY, 7L, 12)
        val destination = "com.example.ReturnActivity"
        classifier.registerDispatchGesture("tap", TARGET_PACKAGE, ACTIVITY, 7L, 12,
            tap(20f, 20f, GestureFeedbackIntent.NAVIGATION_ENTRY), 10_000L)
        classifier.registerExpectedSelfNavigation(source, destination, 3L, 10_020L)
        classifier.noteActivityTransition(TARGET_PACKAGE, destination, 7L, 8L, 21, 10_100L, 3L)
        assertNull(classifier.takeAttachedSelfNavigation())
        classifier.rejectDispatchGesture("tap", "test")
        classifier.noteActivityTransition(TARGET_PACKAGE, destination, 7L, 8L, 21, 10_150L, 3L)
        assertNull(classifier.takeAttachedSelfNavigation())
    }

    private fun tap(
        x: Float,
        y: Float,
        feedbackIntent: GestureFeedbackIntent = GestureFeedbackIntent.STANDARD
    ) = GestureSpec(
        commands = listOf(GesturePathCommand.MoveTo(GesturePoint(x, y))),
        durationMs = 180L,
        feedbackIntent = feedbackIntent
    )

    private fun swipe() = GestureSpec(
        commands = listOf(
            GesturePathCommand.MoveTo(GesturePoint(360f, 1_300f)),
            GesturePathCommand.LineTo(GesturePoint(360f, 500f))
        ),
        durationMs = 450L
    )

    private fun event(
        type: AccessibilityEventType,
        eventTime: Long,
        bounds: ScreenRect?,
        windowId: Int,
        scrollable: Boolean = false
    ) = AccessibilityEventEnvelope(
        type = type,
        packageName = TARGET_PACKAGE,
        className = "androidx.recyclerview.widget.RecyclerView",
        contentChanges = setOf(AccessibilityContentChange.OTHER),
        eventTimeMillis = eventTime,
        eventText = emptyList(),
        contentDescription = null,
        source = AccessibilitySourceSnapshot(
            className = "androidx.recyclerview.widget.RecyclerView",
            viewId = "com.immomo.momo:id/recyclerview",
            text = null,
            contentDescription = null,
            bounds = bounds,
            clickable = type == AccessibilityEventType.VIEW_CLICKED,
            longClickable = false,
            scrollable = scrollable,
            editable = false
        ),
        windowId = windowId
    )

    private companion object {
        const val TARGET_PACKAGE = "com.immomo.momo"
        const val ACTIVITY = "com.immomo.momo.maintab.MaintabActivity"
    }
}

class TouchInteractionMonitorTest {
    @Test
    fun recordsBalancedStartEndAndDurationWithoutClaimingPhysicalIdentity() {
        val events = mutableListOf<com.freedom.core.logging.RunDiagnosticInput>()
        val monitor = TouchInteractionMonitor { events.add(it) }
        monitor.record(AccessibilityEventType.TOUCH_INTERACTION_START, 100L, 110L, null, -1)
        monitor.record(AccessibilityEventType.TOUCH_INTERACTION_END, 185L, 190L, null, -1)
        val state = monitor.snapshot()
        assertEquals(1L, state.startCount)
        assertEquals(1L, state.endCount)
        assertEquals(0L, state.orphanEndCount)
        assertFalse(state.interactionActive)
        assertEquals(85L, state.lastDurationMs)
        assertTrue(events.any { it.message.contains("origin=UNKNOWN") && it.message.contains("actorProvenance=UNAVAILABLE") })
        monitor.appendSummary("test")
        assertTrue(events.last().message.contains("physicalUserConfirmed=0"))
        assertEquals(listOf("START", "END", "test"), events.map { it.reason })
        assertEquals(listOf("GLOBAL_TOUCH_BOUNDARY", "GLOBAL_TOUCH_BOUNDARY", "GLOBAL_TOUCH_SUMMARY"),
            events.map { it.eventType })
        assertEquals(listOf(com.freedom.core.logging.RunLogLevel.WARN, com.freedom.core.logging.RunLogLevel.WARN,
            com.freedom.core.logging.RunLogLevel.INFO), events.map { it.level })
        events.take(2).forEach { input ->
            assertEquals(InputOrigin.UNKNOWN.name, input.inputOrigin)
            assertEquals(com.freedom.core.logging.RunLogCategory.INPUT, input.category)
            val typed = input.toEvent("run", 1L, 1L, 1L)
            val legacy = com.freedom.core.logging.RunLogBudgetPolicy.toEvent(input.message, "run", 1L, 1L, 1L)
            assertEquals(legacy.level, typed.level)
            assertEquals(legacy.category, typed.category)
            assertEquals(com.freedom.core.logging.RunIncidentEvidencePolicy.triggerLevel(legacy),
                com.freedom.core.logging.RunIncidentEvidencePolicy.triggerLevel(typed))
            assertEquals(com.freedom.core.logging.RunLogSeveritySource.PRODUCER_DECLARED, typed.severitySource)
            assertEquals(com.freedom.core.logging.RunIncidentClassificationPolicy.signature(typed),
                com.freedom.core.logging.RunIncidentClassificationPolicy.signature(
                    input.copy(message = "renamed display text").toEvent("run", 2L, 2L, 2L)))
        }
        assertEquals(null, com.freedom.core.logging.RunIncidentEvidencePolicy.triggerLevel(
            events.last().toEvent("run", 3L, 3L, 3L)))
    }

    @Test
    fun recordsOrphanEndAndDuplicateStartInsteadOfSilentlyRepairingTheTrace() {
        val events = mutableListOf<com.freedom.core.logging.RunDiagnosticInput>()
        val monitor = TouchInteractionMonitor { events.add(it) }
        monitor.record(AccessibilityEventType.TOUCH_INTERACTION_END, 10L, 11L, null, -1)
        monitor.record(AccessibilityEventType.TOUCH_INTERACTION_START, 20L, 21L, null, -1)
        monitor.record(AccessibilityEventType.TOUCH_INTERACTION_START, 30L, 31L, null, -1)
        val state = monitor.snapshot()
        assertEquals(1L, state.orphanEndCount)
        assertEquals(1L, state.duplicateStartCount)
        assertTrue(state.interactionActive)
        assertEquals(listOf("END_UNPAIRED", "START", "START"), events.map { it.reason })
        assertTrue(events.last().message.contains("duplicateStart=true"))
        val signatures = events.mapIndexed { index, input ->
            com.freedom.core.logging.RunIncidentClassificationPolicy.signature(
                input.toEvent("run", index.toLong(), index.toLong(), index.toLong()))
        }
        assertTrue(signatures[0] != signatures[1])
        assertEquals(signatures[1], signatures[2])
    }

    @Test
    fun resetStartsANewSubscriptionEpoch() {
        val events = mutableListOf<com.freedom.core.logging.RunDiagnosticInput>()
        val monitor = TouchInteractionMonitor { events.add(it) }
        monitor.record(AccessibilityEventType.TOUCH_INTERACTION_START, 10L, 11L, null, -1)
        monitor.reset("test")
        val state = monitor.snapshot()
        assertEquals(0L, state.startCount)
        assertEquals(0L, state.endCount)
        assertFalse(state.interactionActive)
        assertEquals("GLOBAL_TOUCH_RESET", events.last().eventType)
        assertEquals("test", events.last().reason)
        assertEquals(com.freedom.core.logging.RunLogLevel.INFO, events.last().level)
    }
}
