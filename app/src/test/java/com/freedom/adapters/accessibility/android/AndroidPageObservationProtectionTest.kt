package com.freedom.adapters.accessibility.android

import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.events.AccessibilitySourceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test
import android.view.accessibility.AccessibilityEvent
import com.freedom.core.accessibility.events.AccessibilityContentChange
import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.accessibility.events.AccessibilityEventType
import com.freedom.core.accessibility.events.DefaultAccessibilityEventRoutePolicy
import com.freedom.core.accessibility.events.InputOrigin
import com.freedom.core.accessibility.events.InputOriginClassifier
import com.freedom.core.accessibility.events.InputOriginEvidence
import com.freedom.core.runtime.RunMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler

class AccessibilityEventFormatterTest {
    @Test
    fun missingSourceKeepsTheExistingFallbackText() {
        assertEquals(
            "控件来源节点=系统未提供；控件坐标=系统未提供",
            AccessibilityEventFormatter.sourceDetails(null)
        )
    }

    @Test
    fun emptyBoundsAndMissingTraitsKeepTheExistingDetailsText() {
        val source = source(bounds = ScreenRect(5, 8, 5, 18))
        assertEquals(
            "控件坐标范围=系统未提供；注意：这是控件边界，不是手指触摸坐标",
            AccessibilityEventFormatter.sourceDetails(source)
        )
    }

    @Test
    fun sourceBoundsViewIdAndTraitsKeepTheirExistingOrderAndWording() {
        val source = source(
            viewId = "com.immomo.momo:id/send",
            bounds = ScreenRect(10, 20, 110, 70),
            clickable = true,
            longClickable = true,
            scrollable = true,
            editable = true
        )
        assertEquals(
            "控件坐标范围=[10,20][110,70]；控件 ViewId=com.immomo.momo:id/send；" +
                "控件能力=可点击、可长按、可滚动、可编辑；注意：这是控件边界，不是手指触摸坐标",
            AccessibilityEventFormatter.sourceDetails(source)
        )
    }

    private fun source(
        viewId: String = "",
        bounds: ScreenRect? = null,
        clickable: Boolean = false,
        longClickable: Boolean = false,
        scrollable: Boolean = false,
        editable: Boolean = false
    ) = AccessibilitySourceSnapshot(
        className = "android.view.View",
        viewId = viewId,
        text = null,
        contentDescription = null,
        bounds = bounds,
        clickable = clickable,
        longClickable = longClickable,
        scrollable = scrollable,
        editable = editable
    )
}

class AndroidAccessibilityEventPipelineTest {
    @Test
    fun browseClickUsesActualPlatformLedgerAfterLongQueueDelayWithoutChangingAiRouting() {
        val classifier = InputOriginClassifier()
        val trace = mutableListOf<String>()
        val fallbackEvents = mutableListOf<AccessibilityEventEnvelope>()
        val pipeline = pipeline(trace, currentActivityClass = { ACTIVITY },
            currentWindowGeneration = { 7L }, inputOriginClassifier = classifier,
            onManualFallback = { fallbackEvents += it })
        // The request was prepared at 1000; Android actually dispatches much later.
        classifier.registerDispatchGesture("card", TARGET_PACKAGE, ACTIVITY, 7L, 12,
            com.freedom.core.accessibility.api.GestureSpec(
                commands = listOf(com.freedom.core.accessibility.api.GesturePathCommand.MoveTo(
                    com.freedom.core.accessibility.api.GesturePoint(5f, 5f))),
                durationMs = 90L,
                feedbackIntent = com.freedom.core.accessibility.api.GestureFeedbackIntent.NAVIGATION_ENTRY
            ), 2500L)
        classifier.settleDispatchGesture("card", completed = true, settledAtUptimeMs = 2590L)
        val click = event(AccessibilityEventType.VIEW_CLICKED, TARGET_PACKAGE)
            .copy(eventTimeMillis = 2650L, windowId = 12)
        pipeline.processNormalized(click, AccessibilityEvent.TYPE_VIEW_CLICKED, RunMode.ACCOUNT_BROWSE, 2650L)
        assertEquals(InputOrigin.SELF_INJECTED, fallbackEvents.single().inputOriginDecision?.origin)
        assertEquals("card", fallbackEvents.single().inputOriginDecision?.actionId)
        val policy = com.freedom.features.accountbrowse.AccountBrowseInteractionEventClassifier()
        assertTrue(policy.isVerifiedSelfClick(fallbackEvents.single(), false))
        assertFalse(policy.isVerifiedSelfClick(fallbackEvents.single(), true))
        pipeline.processNormalized(click.copy(windowId = 13, eventTimeMillis = 3100L),
            AccessibilityEvent.TYPE_VIEW_CLICKED, RunMode.ACCOUNT_BROWSE, 3100L)
        assertFalse(policy.isVerifiedSelfClick(fallbackEvents.last(), false))
    }

    @Test
    fun browseScrollUsesActualLedgerOrTargetControlFeedbackBeforeFallback() {
        val classifier = InputOriginClassifier()
        val fallback = mutableListOf<AccessibilityEventEnvelope>()
        val pipeline = pipeline(mutableListOf(), currentActivityClass = { ACTIVITY },
            currentWindowGeneration = { 7L }, inputOriginClassifier = classifier,
            onManualFallback = { fallback += it })
        classifier.registerDispatchGesture("detail-swipe", TARGET_PACKAGE, ACTIVITY, 7L, 12,
            com.freedom.core.accessibility.api.GestureSpec(
                commands = listOf(
                    com.freedom.core.accessibility.api.GesturePathCommand.MoveTo(
                        com.freedom.core.accessibility.api.GesturePoint(360f, 1300f)),
                    com.freedom.core.accessibility.api.GesturePathCommand.LineTo(
                        com.freedom.core.accessibility.api.GesturePoint(360f, 500f))
                ), durationMs = 450L
            ), 10_000L)
        val raw = event(AccessibilityEventType.VIEW_SCROLLED, TARGET_PACKAGE, "RecyclerView")
        val scroll = raw.copy(eventTimeMillis = 10_160L, windowId = 12, pageGeneration = 7L,
            source = requireNotNull(raw.source).copy(
                bounds = ScreenRect(0, 156, 720, 1486), scrollable = true))
        pipeline.processNormalized(scroll, AccessibilityEvent.TYPE_VIEW_SCROLLED, RunMode.ACCOUNT_BROWSE, 10_160L)
        assertEquals(InputOrigin.SELF_INJECTED, fallback.single().inputOriginDecision?.origin)
        assertEquals(InputOriginEvidence.FREEDOM_DISPATCH_GESTURE_LEDGER_MATCH,
            fallback.single().inputOriginDecision?.evidence)
        assertEquals("detail-swipe", fallback.single().inputOriginDecision?.actionId)

        pipeline.processNormalized(scroll.copy(windowId = 13, eventTimeMillis = 10_700L),
            AccessibilityEvent.TYPE_VIEW_SCROLLED, RunMode.ACCOUNT_BROWSE, 10_700L)
        assertEquals(2, fallback.size)
        assertEquals(InputOrigin.APPLICATION_INTERNAL, fallback.last().inputOriginDecision?.origin)
        assertEquals(InputOriginEvidence.TARGET_APPLICATION_CONTROL_FEEDBACK,
            fallback.last().inputOriginDecision?.evidence)
        assertNull(fallback.last().inputOriginDecision?.actionId)

        // A subsequent scroll with no matching dispatch remains app feedback,
        // not SELF_INJECTED, even on the old source window.
        classifier.clear()
        pipeline.processNormalized(scroll.copy(eventTimeMillis = 11_300L),
            AccessibilityEvent.TYPE_VIEW_SCROLLED, RunMode.ACCOUNT_BROWSE, 11_300L)
        assertEquals(3, fallback.size)
        assertEquals(InputOrigin.APPLICATION_INTERNAL, fallback.last().inputOriginDecision?.origin)
        assertNull(fallback.last().inputOriginDecision?.actionId)
    }

    @Test
    fun accountBrowseDispatchesTargetEventBeforeDuplicateLogSuppression() {
        val trace = mutableListOf<String>()
        val pipeline = pipeline(trace)
        val event = event(AccessibilityEventType.VIEW_SCROLLED, TARGET_PACKAGE,
            "androidx.recyclerview.widget.RecyclerView")

        pipeline.processNormalized(event, AccessibilityEvent.TYPE_VIEW_SCROLLED, RunMode.ACCOUNT_BROWSE, 1_000L)
        pipeline.processNormalized(event, AccessibilityEvent.TYPE_VIEW_SCROLLED, RunMode.ACCOUNT_BROWSE, 1_100L)

        assertEquals(2, trace.count { it == "dispatch-target" })
        assertEquals(1, trace.count { it == "append-log" })
        assertEquals(1, trace.count { it == "manual-fallback" })
        assertEquals(1, trace.count { it == "schedule-scan" })
        assertTrue(trace.indexOf("dispatch-target") < trace.indexOf("append-log"))
        assertTrue(trace.indexOf("append-log") < trace.indexOf("manual-fallback"))
        assertTrue(trace.indexOf("manual-fallback") < trace.indexOf("schedule-scan"))
    }

    @Test
    fun aiReplyDispatchesAfterVisibleLogAndNeverLogsEventTextOrDescription() {
        val trace = mutableListOf<String>()
        val logged = mutableListOf<String>()
        val pipeline = pipeline(trace, appendLog = { logged += it; trace += "append-log" })
        val event = event(AccessibilityEventType.VIEW_CLICKED, TARGET_PACKAGE,
            "android.widget.Button", listOf("private message text"), "private accessibility description")

        pipeline.processNormalized(event, AccessibilityEvent.TYPE_VIEW_CLICKED, RunMode.AI_REPLY, 2_000L)

        assertEquals(1, trace.count { it == "dispatch-target" })
        assertEquals(1, trace.count { it == "append-log" })
        assertTrue(trace.indexOf("dispatch-target") < trace.indexOf("append-log"))
        assertFalse(logged.joinToString().contains("private message text"))
        assertFalse(logged.joinToString().contains("private accessibility description"))
        assertFalse(trace.contains("manual-fallback"))
        assertFalse(trace.contains("schedule-scan"))
        assertTrue(logged.joinToString().contains("UNKNOWN 不参与任务调度"))
    }

    @Test
    fun aiReplyClickAndScrollEventsRemainOrdinaryPageObservationEvents() {
        val trace = mutableListOf<String>()
        val pipeline = pipeline(trace)
        val click = event(AccessibilityEventType.VIEW_CLICKED, TARGET_PACKAGE, "android.widget.RelativeLayout")
        val scroll = event(AccessibilityEventType.VIEW_SCROLLED, TARGET_PACKAGE, "androidx.recyclerview.widget.RecyclerView")

        pipeline.processNormalized(click, AccessibilityEvent.TYPE_VIEW_CLICKED, RunMode.AI_REPLY, 2_100L)
        pipeline.processNormalized(click, AccessibilityEvent.TYPE_VIEW_CLICKED, RunMode.AI_REPLY, 2_150L)
        pipeline.processNormalized(scroll, AccessibilityEvent.TYPE_VIEW_SCROLLED, RunMode.AI_REPLY, 2_300L)

        pipeline.processNormalized(scroll, AccessibilityEvent.TYPE_VIEW_SCROLLED, RunMode.AI_REPLY, 2_350L)

        // Both clicks reach the observer; the repeated scroll is still coalesced.
        assertEquals(3, trace.count { it == "dispatch-target" })
        assertEquals(2, trace.count { it == "append-log" })
        assertTrue(trace.lastIndexOf("append-log") < trace.lastIndexOf("dispatch-target"))
        assertFalse(trace.contains("manual-fallback"))
        assertTrue(trace.contains("append-log"))
    }

    @Test
    fun aiReplyDoesNotClassifyMatchedGestureFeedbackForTaskArbitration() {
        val trace = mutableListOf<String>()
        val pipeline = pipeline(trace)

        pipeline.processNormalized(
            event(AccessibilityEventType.VIEW_CLICKED, TARGET_PACKAGE),
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            RunMode.AI_REPLY,
            2_100L
        )

        assertEquals(1, trace.count { it == "dispatch-target" })
        assertFalse(trace.contains("manual-fallback"))
    }

    @Test
    fun aiReplyDropsGlobalTouchBoundariesWithoutPausingOrForwardingThem() {
        val trace = mutableListOf<String>()
        val pipeline = pipeline(trace)

        pipeline.processNormalized(
            event(AccessibilityEventType.TOUCH_INTERACTION_START, ""),
            AccessibilityEvent.TYPE_TOUCH_INTERACTION_START,
            RunMode.AI_REPLY,
            2_100L
        )
        pipeline.processNormalized(
            event(AccessibilityEventType.TOUCH_INTERACTION_END, ""),
            AccessibilityEvent.TYPE_TOUCH_INTERACTION_END,
            RunMode.AI_REPLY,
            2_150L
        )

        assertFalse(trace.contains("dispatch-global-touch"))
        assertFalse(trace.contains("dispatch-target"))
        assertTrue(trace.contains("append-log"))
    }

    @Test
    fun aiReplyWindowTransitionEventsContinueToReachThePageObserver() {
        val trace = mutableListOf<String>()
        val pipeline = pipeline(trace)
        val transition = event(
            AccessibilityEventType.WINDOW_STATE_CHANGED,
            TARGET_PACKAGE,
            "com.immomo.momo.maintab.MaintabActivity"
        )

        pipeline.processNormalized(
            transition,
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            RunMode.AI_REPLY,
            2_250L
        )

        assertTrue(trace.contains("activity-transition"))
        assertTrue(trace.contains("dispatch-target"))
        assertTrue(trace.indexOf("activity-transition") < trace.indexOf("append-log"))
        assertTrue(trace.indexOf("append-log") < trace.indexOf("dispatch-target"))
        assertFalse(trace.contains("manual-fallback"))
    }

    @Test
    fun windowEventDiagnosticsRunBeforeVisibleDedupAndDoNotChangeRouting() {
        val trace = mutableListOf<String>()
        val diagnoses = mutableListOf<String>()
        var currentActivity = ""
        val pipeline = AndroidAccessibilityEventPipeline(
            targetPackage = { TARGET_PACKAGE },
            freedomPackage = FREEDOM_PACKAGE,
            resolveAppLabel = { "Momo" },
            unifiedAccessibilityEntry = com.freedom.core.accessibility.api.UnifiedAccessibilityEntry { event ->
                when (event) {
                    is com.freedom.core.accessibility.api.UnifiedAccessibilityEvent.TargetApplication ->
                        trace += "dispatch-target"
                    is com.freedom.core.accessibility.api.UnifiedAccessibilityEvent.ActivityTransition ->
                        trace += "activity-transition"
                    else -> Unit
                }
            },
            interactionDiagnostics = { _, _ -> emptyList() },
            handleManualInteractionFallback = { },
            updateAppPage = { _, _ -> },
            appendLog = { trace += "append-log" },
            currentActivityClass = { currentActivity },
            observeWindowStateEvent = { clazz, _, _ -> if (isActivityWindowClassName(clazz)) currentActivity = clazz },
            onBrowseEventLogged = { },
            onActivityWindowEventDiagnostic = { clazz, window, generation, tracked ->
                diagnoses += "$clazz|$window|$generation|$tracked"
            }
        )
        val activity = event(AccessibilityEventType.WINDOW_STATE_CHANGED, TARGET_PACKAGE, ACTIVITY)
        pipeline.processNormalized(activity, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, RunMode.AI_REPLY, 1000L)
        pipeline.processNormalized(activity, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, RunMode.AI_REPLY, 1100L)
        assertEquals(2, diagnoses.size)
        assertTrue(diagnoses.all { it == "$ACTIVITY|-1|0|true" })
        assertEquals(1, trace.count { it == "activity-transition" })
        assertEquals(1, trace.count { it == "dispatch-target" })
        assertEquals(ACTIVITY, currentActivity)

        pipeline.processNormalized(
            event(AccessibilityEventType.WINDOW_STATE_CHANGED, TARGET_PACKAGE, "android.widget.FrameLayout"),
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, RunMode.AI_REPLY, 1300L
        )
        assertEquals("android.widget.FrameLayout|-1|0|false", diagnoses.last())
        assertEquals(ACTIVITY, currentActivity)
    }

    @Test
    fun aiReplyWindowContentChangesContinueToReachThePageObserver() {
        val trace = mutableListOf<String>()
        val pipeline = pipeline(trace)

        pipeline.processNormalized(
            event(AccessibilityEventType.WINDOW_CONTENT_CHANGED, TARGET_PACKAGE),
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            RunMode.AI_REPLY,
            2_260L
        )

        assertEquals(1, trace.count { it == "dispatch-target" })
        assertFalse(trace.contains("manual-fallback"))
    }

    @Test
    fun clearedActivityAfterReconnectRequiresANewTargetWindowStateEvent() {
        val trace = mutableListOf<String>()
        val tracker = AndroidWindowContextTracker(uptimeMillis = { 0L })
        tracker.observeWindowStateEvent(ACTIVITY, 12, 0L)
        tracker.clearActivityClass()

        val pipeline = pipeline(
            trace,
            currentActivityClass = tracker::currentActivityClass,
            observeWindowStateEvent = tracker::observeWindowStateEvent
        )
        // A fresh content or scroll event does not prove which Activity owns the window.
        pipeline.processNormalized(
            event(AccessibilityEventType.WINDOW_CONTENT_CHANGED, TARGET_PACKAGE, ACTIVITY),
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED, RunMode.AI_REPLY, 2_300L
        )
        pipeline.processNormalized(
            event(AccessibilityEventType.VIEW_SCROLLED, TARGET_PACKAGE, "androidx.recyclerview.widget.RecyclerView"),
            AccessibilityEvent.TYPE_VIEW_SCROLLED, RunMode.AI_REPLY, 2_500L
        )
        // Neither a widget-class window event nor a foreign application's event is Activity proof.
        pipeline.processNormalized(
            event(AccessibilityEventType.WINDOW_STATE_CHANGED, TARGET_PACKAGE, "android.widget.FrameLayout"),
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, RunMode.AI_REPLY, 2_700L
        )
        pipeline.processNormalized(
            event(AccessibilityEventType.WINDOW_STATE_CHANGED, "com.other.app", ACTIVITY),
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, RunMode.AI_REPLY, 2_900L
        )
        assertEquals("", tracker.currentActivityClass())

        // When Android actually emits a new target Activity event, the existing pipeline records it.
        pipeline.processNormalized(
            event(AccessibilityEventType.WINDOW_STATE_CHANGED, TARGET_PACKAGE, ACTIVITY).copy(windowId = 12),
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, RunMode.AI_REPLY, 3_100L
        )
        assertEquals(ACTIVITY, tracker.currentActivityClass())
    }

    @Test
    fun aiReplyLongClickContextClickAndSelectionRemainOrdinaryPageEvents() {
        val trace = mutableListOf<String>()
        val pipeline = pipeline(trace)
        val interactionTypes = listOf(
            AccessibilityEventType.VIEW_LONG_CLICKED,
            AccessibilityEventType.VIEW_CONTEXT_CLICKED,
            AccessibilityEventType.VIEW_SELECTED
        )

        interactionTypes.forEachIndexed { index, type ->
            pipeline.processNormalized(
                event(type, TARGET_PACKAGE, "android.widget.RelativeLayout"),
                when (type) {
                    AccessibilityEventType.VIEW_LONG_CLICKED -> AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
                    AccessibilityEventType.VIEW_CONTEXT_CLICKED -> AccessibilityEvent.TYPE_VIEW_CONTEXT_CLICKED
                    else -> AccessibilityEvent.TYPE_VIEW_SELECTED
                },
                RunMode.AI_REPLY,
                2_200L + index
            )
        }

        assertEquals(3, trace.count { it == "dispatch-target" })
        assertFalse(trace.contains("manual-fallback"))
    }

    @Test
    fun accountBrowseEventContentIsNotSilentlyTruncatedAtThreeHundredCharacters() {
        val trace = mutableListOf<String>()
        val logged = mutableListOf<String>()
        val pipeline = pipeline(trace, appendLog = { logged += it })
        val longEventText = "diagnostic-".repeat(120)

        pipeline.processNormalized(
            event(
                AccessibilityEventType.WINDOW_CONTENT_CHANGED,
                TARGET_PACKAGE,
                "android.view.View",
                listOf(longEventText)
            ),
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            RunMode.ACCOUNT_BROWSE,
            2_500L
        )

        assertEquals(1, logged.size)
        assertTrue(logged.single().contains(longEventText))
        assertTrue(logged.single().length > 300)
        assertTrue(logged.single().length < 5_000)
    }

    @Test
    fun persistedPageLabelUsesOnlyControlClassAndNeverEventPayload() {
        val trace = mutableListOf<String>()
        val pageLabels = mutableListOf<String>()
        val pipeline = pipeline(
            trace,
            updateAppPage = { _, page -> pageLabels += page }
        )
        pipeline.processNormalized(
            event(
                AccessibilityEventType.VIEW_TEXT_CHANGED,
                TARGET_PACKAGE,
                "android.widget.EditText",
                listOf("private message body"),
                "private content description"
            ),
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
            RunMode.ACCOUNT_BROWSE,
            2_300L
        )
        assertEquals(listOf("EditText"), pageLabels)
        assertFalse(pageLabels.joinToString().contains("private message body"))
        assertFalse(pageLabels.joinToString().contains("private content description"))
    }

    @Test
    fun eventTextCaptureRemainsEnabledOnlyForAccountBrowse() {
        val pipeline = pipeline(mutableListOf())
        assertFalse(pipeline.shouldCaptureText(RunMode.AI_REPLY))
        assertTrue(pipeline.shouldCaptureText(RunMode.ACCOUNT_BROWSE))
    }

    @Test
    fun globalTouchIsRoutedBeforeTargetPackageFiltering() {
        val trace = mutableListOf<String>()
        val pipeline = pipeline(trace)

        pipeline.processNormalized(
            event(AccessibilityEventType.TOUCH_INTERACTION_START, "", ""),
            AccessibilityEvent.TYPE_TOUCH_INTERACTION_START,
            RunMode.ACCOUNT_BROWSE,
            3_000L
        )

        assertTrue(trace.contains("dispatch-global-touch"))
        assertFalse(trace.contains("dispatch-target"))
        assertTrue(trace.count { it == "append-log" } >= 2)
    }

    @Test
    fun globalTouchIsClassifiedAndStampedBeforeRuntimeDispatch() {
        val trace = mutableListOf<String>()
        val dispatched = mutableListOf<AccessibilityEventEnvelope>()
        val pipeline = pipeline(
            trace,
            dispatchGlobalTouchEvent = { dispatched += it },
            currentActivityClass = { "com.example.CurrentActivity" },
            currentWindowGeneration = { 17L }
        )

        pipeline.processNormalized(
            event(AccessibilityEventType.TOUCH_INTERACTION_START, "", ""),
            AccessibilityEvent.TYPE_TOUCH_INTERACTION_START,
            RunMode.ACCOUNT_BROWSE,
            3_000L
        )

        val forwarded = dispatched.single()
        assertEquals(InputOrigin.UNKNOWN, forwarded.inputOriginDecision?.origin)
        assertEquals(
            InputOriginEvidence.GLOBAL_TOUCH_EVENT_WITHOUT_ACTOR_PROVENANCE,
            forwarded.inputOriginDecision?.evidence
        )
    }

    @Test
    fun aiReplyGlobalTouchIsNotDispatchedToAnyRuntimeInteractionHandler() {
        val trace = mutableListOf<String>()
        val pipeline = pipeline(trace)

        pipeline.processNormalized(
            event(AccessibilityEventType.TOUCH_INTERACTION_START, ""),
            AccessibilityEvent.TYPE_TOUCH_INTERACTION_START,
            RunMode.AI_REPLY,
            2_100L
        )

        assertFalse(trace.contains("dispatch-global-touch"))
        assertFalse(trace.contains("dispatch-target"))
    }

    @Test
    fun nonTargetApplicationEventsAreIgnoredWithoutRuntimeOrLogSideEffects() {
        val trace = mutableListOf<String>()
        val pipeline = pipeline(trace)

        pipeline.processNormalized(
            event(AccessibilityEventType.VIEW_CLICKED, "com.other.app"),
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            RunMode.ACCOUNT_BROWSE,
            4_000L
        )

        assertTrue(trace.isEmpty())
    }

    @Test
    fun activityTransitionIsDispatchedAfterDedupButActivityClassIsUpdatedBeforeIt() {
        val trace = mutableListOf<String>()
        var currentActivity = ""
        val pipeline = pipeline(
            trace,
            currentActivityClass = { currentActivity },
            observeWindowStateEvent = { clazz, _, _ -> currentActivity = clazz; trace += "update-activity" }
        )
        val event = event(AccessibilityEventType.WINDOW_STATE_CHANGED, TARGET_PACKAGE,
            "com.immomo.momo.maintab.MaintabActivity")

        pipeline.processNormalized(event, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, RunMode.AI_REPLY, 5_000L)
        pipeline.processNormalized(event, AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, RunMode.AI_REPLY, 5_100L)

        assertEquals("com.immomo.momo.maintab.MaintabActivity", currentActivity)
        assertEquals(2, trace.count { it == "update-activity" })
        assertEquals(1, trace.count { it == "activity-transition" })
        assertTrue(trace.indexOf("update-activity") < trace.indexOf("append-log"))
        assertTrue(trace.indexOf("append-log") < trace.indexOf("dispatch-target"))
    }

    @Test
    fun duplicateWindowEventsRefreshBoundActivityExactlyOnceBeforeBusinessDelivery() {
        val trace = mutableListOf<String>()
        val tracker = AndroidWindowContextTracker(uptimeMillis = { 0L })
        var generation = 5L
        val pipeline = pipeline(
            trace,
            currentActivityClass = tracker::currentActivityClass,
            currentWindowGeneration = { generation },
            observeWindowStateEvent = { clazz, windowId, pageGeneration ->
                tracker.observeWindowStateEvent(clazz, windowId, pageGeneration)
                trace += "bound:$windowId:$pageGeneration"
            }
        )
        val event = event(AccessibilityEventType.WINDOW_STATE_CHANGED, TARGET_PACKAGE, ACTIVITY)
        pipeline.processNormalized(event.copy(windowId = 12),
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, RunMode.ACCOUNT_BROWSE, 1_000L)
        assertEquals(ACTIVITY, tracker.activityForWindow(12, 5L))
        assertTrue(trace.indexOf("bound:12:5") < trace.indexOf("dispatch-target"))
        generation = 6L
        pipeline.processNormalized(event.copy(windowId = 13),
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, RunMode.ACCOUNT_BROWSE, 1_100L)
        assertEquals("", tracker.activityForWindow(12, 6L))
        assertEquals(ACTIVITY, tracker.activityForWindow(13, 6L))
        assertEquals(1, trace.count { it == "bound:12:5" })
        assertEquals(1, trace.count { it == "bound:13:6" })
        assertEquals(2, trace.count { it == "dispatch-target" })
        assertEquals(1, trace.count { it == "activity-transition" })
    }

    @Test
    fun activityWindowClassWithSingleSuffixUpdatesTheTrackedActivity() {
        val trace = mutableListOf<String>()
        var currentActivity = ""
        val pipeline = pipeline(
            trace,
            currentActivityClass = { currentActivity },
            observeWindowStateEvent = { clazz, _, _ -> currentActivity = clazz; trace += "update-activity" }
        )
        val profileActivity = "com.immomo.momo.personalprofile.presentation.activity.PersonalProfileActivityK"

        pipeline.processNormalized(
            event(AccessibilityEventType.WINDOW_STATE_CHANGED, TARGET_PACKAGE, profileActivity),
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            RunMode.AI_REPLY,
            5_200L
        )

        assertEquals(profileActivity, currentActivity)
        assertTrue(trace.contains("update-activity"))
        assertTrue(isActivityWindowClassName("com.example.MainActivity"))
        assertTrue(isActivityWindowClassName(profileActivity))
        assertFalse(isActivityWindowClassName("android.widget.ActivityToolbar"))
    }

    @Test
    fun browseWindowTransitionUsesPreflightThenTransitionThenLogThenFallback() {
        val trace = mutableListOf<String>()
        val pipeline = pipeline(trace)
        pipeline.processNormalized(
            event(AccessibilityEventType.WINDOW_STATE_CHANGED, TARGET_PACKAGE,
                "com.immomo.momo.maintab.MaintabActivity"),
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            RunMode.ACCOUNT_BROWSE,
            6_000L
        )

        assertTrue(trace.indexOf("dispatch-target") < trace.indexOf("activity-transition"))
        assertTrue(trace.indexOf("activity-transition") < trace.indexOf("append-log"))
        assertTrue(trace.indexOf("append-log") < trace.indexOf("manual-fallback"))
    }

    @Test
    fun unifiedEntryPreservesBrowsePreDedupAndAiPostDedupOrder() {
        val trace = mutableListOf<String>()
        val delivered = mutableListOf<com.freedom.core.accessibility.api.UnifiedAccessibilityEvent>()
        val unified = com.freedom.core.accessibility.api.UnifiedAccessibilityEntry { notification ->
            delivered += notification
            trace += when (notification) {
                is com.freedom.core.accessibility.api.UnifiedAccessibilityEvent.TargetApplication -> "unified-target"
                is com.freedom.core.accessibility.api.UnifiedAccessibilityEvent.GlobalTouch -> "unified-touch"
                is com.freedom.core.accessibility.api.UnifiedAccessibilityEvent.ActivityTransition -> "unified-activity"
                is com.freedom.core.accessibility.api.UnifiedAccessibilityEvent.NavigationObservation -> "unified-navigation"
            }
        }
        val pipeline = AndroidAccessibilityEventPipeline(
            targetPackage = { TARGET_PACKAGE },
            freedomPackage = FREEDOM_PACKAGE,
            resolveAppLabel = { "Momo" },
            interactionDiagnostics = { _, _ -> emptyList() },
            handleManualInteractionFallback = { trace += "manual-fallback" },
            updateAppPage = { _, _ -> },
            appendLog = { trace += "append-log" },
            currentActivityClass = { "" },
            observeWindowStateEvent = { _, _, _ -> },
            onBrowseEventLogged = {},
            unifiedAccessibilityEntry = unified
        )
        val browse = event(AccessibilityEventType.VIEW_SCROLLED, TARGET_PACKAGE, "android.view.View")
        pipeline.processNormalized(browse, AccessibilityEvent.TYPE_VIEW_SCROLLED, RunMode.ACCOUNT_BROWSE, 1000L)
        pipeline.processNormalized(browse, AccessibilityEvent.TYPE_VIEW_SCROLLED, RunMode.ACCOUNT_BROWSE, 1100L)
        assertEquals(2, delivered.filterIsInstance<com.freedom.core.accessibility.api.UnifiedAccessibilityEvent.TargetApplication>().size)
        assertEquals(1, trace.count { it == "append-log" })
        assertTrue(trace.indexOf("unified-target") < trace.indexOf("append-log"))

        trace.clear()
        delivered.clear()
        pipeline.resetDuplicateWindow()
        val ai = event(AccessibilityEventType.VIEW_CLICKED, TARGET_PACKAGE, "android.view.View")
        val firstClick = ai.copy(source = ai.source!!.copy(viewId = "first", bounds = ScreenRect(0, 0, 10, 10)))
        val secondClick = ai.copy(source = ai.source!!.copy(viewId = "second", bounds = ScreenRect(10, 10, 20, 20)))
        pipeline.processNormalized(firstClick, AccessibilityEvent.TYPE_VIEW_CLICKED, RunMode.AI_REPLY, 2000L)
        pipeline.processNormalized(secondClick, AccessibilityEvent.TYPE_VIEW_CLICKED, RunMode.AI_REPLY, 2100L)
        val clicks = delivered.filterIsInstance<com.freedom.core.accessibility.api.UnifiedAccessibilityEvent.TargetApplication>()
        assertEquals(2, clicks.size)
        assertEquals(listOf("first", "second"), clicks.map { it.event.source?.viewId })
        assertEquals(listOf(ScreenRect(0, 0, 10, 10), ScreenRect(10, 10, 20, 20)),
            clicks.map { it.event.source?.bounds })
        assertEquals(1, trace.count { it == "append-log" })
        assertTrue(trace.indexOf("unified-target") < trace.indexOf("append-log"))

        trace.clear()
        delivered.clear()
        val scroll = event(AccessibilityEventType.VIEW_SCROLLED, TARGET_PACKAGE)
        pipeline.processNormalized(scroll, AccessibilityEvent.TYPE_VIEW_SCROLLED, RunMode.AI_REPLY, 2300L)
        pipeline.processNormalized(scroll, AccessibilityEvent.TYPE_VIEW_SCROLLED, RunMode.AI_REPLY, 2400L)
        assertEquals(1, delivered.filterIsInstance<com.freedom.core.accessibility.api.UnifiedAccessibilityEvent.TargetApplication>().size)
        assertEquals(1, trace.count { it == "append-log" })
        assertTrue(trace.indexOf("append-log") < trace.indexOf("unified-target"))
    }

    @Test
    fun unifiedEntryReceivesBrowseTouchAndActivityBeforeAiTarget() {
        val received = mutableListOf<com.freedom.core.accessibility.api.UnifiedAccessibilityEvent>()
        val pipeline = AndroidAccessibilityEventPipeline(
            targetPackage = { TARGET_PACKAGE },
            freedomPackage = FREEDOM_PACKAGE,
            resolveAppLabel = { "Momo" },
            interactionDiagnostics = { _, _ -> emptyList() },
            handleManualInteractionFallback = {},
            updateAppPage = { _, _ -> },
            appendLog = {},
            currentActivityClass = { "" },
            observeWindowStateEvent = { _, _, _ -> },
            onBrowseEventLogged = {},
            unifiedAccessibilityEntry = com.freedom.core.accessibility.api.UnifiedAccessibilityEntry { received += it }
        )
        pipeline.processNormalized(
            event(AccessibilityEventType.TOUCH_INTERACTION_START, ""),
            AccessibilityEvent.TYPE_TOUCH_INTERACTION_START, RunMode.ACCOUNT_BROWSE, 1000L
        )
        assertTrue(received.first() is com.freedom.core.accessibility.api.UnifiedAccessibilityEvent.GlobalTouch)
        received.clear()
        pipeline.processNormalized(
            event(AccessibilityEventType.WINDOW_STATE_CHANGED, TARGET_PACKAGE, ACTIVITY),
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, RunMode.AI_REPLY, 2000L
        )
        assertTrue(received[0] is com.freedom.core.accessibility.api.UnifiedAccessibilityEvent.ActivityTransition)
        assertTrue(received[1] is com.freedom.core.accessibility.api.UnifiedAccessibilityEvent.TargetApplication)
    }

    @Test
    fun unassignedRuntimeObservationRedactsPayloadAndDoesNotDispatchBusinessEvents() {
        val trace = mutableListOf<String>()
        val logs = mutableListOf<String>()
        val pipeline = pipeline(trace, appendLog = { logs += it })
        assertFalse(pipeline.shouldCaptureText(null))
        pipeline.processNormalized(
            event(AccessibilityEventType.WINDOW_CONTENT_CHANGED, TARGET_PACKAGE,
                eventText = listOf("private-payload"), contentDescription = "private-description"),
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED, null
        )
        assertFalse(trace.contains("dispatch-target"))
        assertFalse(trace.contains("manual-fallback"))
        assertTrue(trace.contains("update-app-page"))
        assertTrue(logs.none { it.contains("private-payload") || it.contains("private-description") })
    }

    private fun pipeline(
        trace: MutableList<String>,
        appendLog: (String) -> Unit = { trace += "append-log" },
        updateAppPage: (String, String) -> Unit = { _, _ -> trace += "update-app-page" },
        currentActivityClass: () -> String = { "" },
        observeWindowStateEvent: (String, Int, Long) -> Unit = { _, _, _ -> trace += "update-activity" },
        dispatchGlobalTouchEvent: (AccessibilityEventEnvelope) -> Unit = { trace += "dispatch-global-touch" },
        currentWindowGeneration: () -> Long = { 0L },
        inputOriginClassifier: InputOriginClassifier = InputOriginClassifier(),
        onManualFallback: (AccessibilityEventEnvelope) -> Unit = {}
    ) = AndroidAccessibilityEventPipeline(
        routePolicy = DefaultAccessibilityEventRoutePolicy(),
        targetPackage = { TARGET_PACKAGE },
        freedomPackage = FREEDOM_PACKAGE,
        resolveAppLabel = { packageName -> "label:$packageName" },
        unifiedAccessibilityEntry = com.freedom.core.accessibility.api.UnifiedAccessibilityEntry { event ->
            when (event) {
                is com.freedom.core.accessibility.api.UnifiedAccessibilityEvent.TargetApplication ->
                    trace += "dispatch-target"
                is com.freedom.core.accessibility.api.UnifiedAccessibilityEvent.GlobalTouch ->
                    dispatchGlobalTouchEvent(event.event)
                is com.freedom.core.accessibility.api.UnifiedAccessibilityEvent.ActivityTransition ->
                    trace += "activity-transition"
                is com.freedom.core.accessibility.api.UnifiedAccessibilityEvent.NavigationObservation ->
                    Unit
            }
        },
        interactionDiagnostics = { _, _ -> listOf("test-diagnostics") },
        handleManualInteractionFallback = { trace += "manual-fallback"; onManualFallback(it) },
        updateAppPage = updateAppPage,
        appendLog = appendLog,
        currentActivityClass = currentActivityClass,
        observeWindowStateEvent = observeWindowStateEvent,
        onBrowseEventLogged = { trace += "schedule-scan" },
        currentWindowGeneration = currentWindowGeneration,
        inputOriginClassifier = inputOriginClassifier
    )

    private fun event(
        type: AccessibilityEventType,
        packageName: String,
        className: String = "android.view.View",
        eventText: List<String> = emptyList(),
        contentDescription: String? = null
    ) = AccessibilityEventEnvelope(
        type = type,
        packageName = packageName,
        className = className,
        contentChanges = setOf(AccessibilityContentChange.OTHER),
        eventTimeMillis = 1L,
        eventText = eventText,
        contentDescription = contentDescription,
        source = AccessibilitySourceSnapshot(
            className = className,
            viewId = "",
            text = null,
            contentDescription = null,
            bounds = ScreenRect(0, 0, 10, 10),
            clickable = false,
            longClickable = false,
            scrollable = false,
            editable = false
        ),
        windowId = -1
    )

    private companion object {
        const val TARGET_PACKAGE = "com.immomo.momo"
        const val ACTIVITY = "com.immomo.momo.maintab.MaintabActivity"
        const val FREEDOM_PACKAGE = "com.freedom"
    }
}

class AndroidAccessibilitySubscriptionPolicyTest {
    @Test
    fun authorizedObservationWithoutRuntimeSubscribesAndFiltersSafely() {
        val subscription = AndroidAccessibilitySubscriptionPolicy.forRunMode(
            "com.immomo.momo", "com.freedom", null, runRequested = true
        )
        assertNull(subscription.packageNames)
        assertEquals(AndroidAccessibilitySubscriptionPolicy.targetApplicationEventTypes or
            AndroidAccessibilitySubscriptionPolicy.globalTouchEventTypes, subscription.eventTypes)
        assertTrue(AndroidAccessibilitySubscriptionPolicy.acceptsCallbackEvent(
            null, AccessibilityEvent.TYPE_TOUCH_INTERACTION_START, "com.immomo.momo", null, true
        ))
        assertFalse(AndroidAccessibilitySubscriptionPolicy.acceptsCallbackEvent(
            "com.other.app", AccessibilityEvent.TYPE_VIEW_SCROLLED, "com.immomo.momo", null, true
        ))
    }

    @Test
    fun aiReplySubscribesToGlobalTouchWhileServiceGuardsTargetApplicationEvents() {
        val subscription = AndroidAccessibilitySubscriptionPolicy.forRunMode(
            targetPackage = "com.immomo.momo",
            fallbackPackage = "com.freedom",
            runMode = RunMode.AI_REPLY
        )

        assertNull(subscription.packageNames)
        assertEquals(
            AndroidAccessibilitySubscriptionPolicy.targetApplicationEventTypes or
                AndroidAccessibilitySubscriptionPolicy.globalTouchEventTypes,
            subscription.eventTypes
        )
        assertTrue(AndroidAccessibilitySubscriptionPolicy.acceptsCallbackEvent(
            null, AccessibilityEvent.TYPE_TOUCH_INTERACTION_START, "com.immomo.momo", RunMode.AI_REPLY
        ))
        assertFalse(AndroidAccessibilitySubscriptionPolicy.acceptsCallbackEvent(
            "com.other.app", AccessibilityEvent.TYPE_VIEW_SCROLLED, "com.immomo.momo", RunMode.AI_REPLY
        ))
    }

    @Test
    fun idleServiceUsesSelectedPackageAndDoesNotSubscribeToTouchInteraction() {
        val subscription = AndroidAccessibilitySubscriptionPolicy.forRunMode(
            targetPackage = "com.immomo.momo",
            fallbackPackage = "com.freedom",
            runMode = null
        )

        assertEquals(listOf("com.immomo.momo"), subscription.packageNames)
        assertEquals(AndroidAccessibilitySubscriptionPolicy.targetApplicationEventTypes, subscription.eventTypes)
    }

    @Test
    fun accountBrowseDocumentsTheGlobalTouchCompatibilityException() {
        val subscription = AndroidAccessibilitySubscriptionPolicy.forRunMode(
            targetPackage = "com.immomo.momo",
            fallbackPackage = "com.freedom",
            runMode = RunMode.ACCOUNT_BROWSE
        )

        assertNull(subscription.packageNames)
        assertEquals(
            AndroidAccessibilitySubscriptionPolicy.targetApplicationEventTypes or
                AndroidAccessibilitySubscriptionPolicy.globalTouchEventTypes,
            subscription.eventTypes
        )
        assertFalse(subscription.eventTypes and AccessibilityEvent.TYPE_ANNOUNCEMENT != 0)
    }

    @Test
    fun callbackGuardRejectsForeignPackagesBeforeSourceNormalization() {
        assertTrue(AndroidAccessibilitySubscriptionPolicy.acceptsCallbackEvent(
            "com.immomo.momo", AccessibilityEvent.TYPE_VIEW_CLICKED,
            "com.immomo.momo", RunMode.ACCOUNT_BROWSE
        ))
        assertFalse(AndroidAccessibilitySubscriptionPolicy.acceptsCallbackEvent(
            "com.other.app", AccessibilityEvent.TYPE_VIEW_CLICKED,
            "com.immomo.momo", RunMode.ACCOUNT_BROWSE
        ))
    }

    @Test
    fun globalTouchIsAcceptedInAiReplyAndAccountBrowseButNotIdleMode() {
        assertTrue(AndroidAccessibilitySubscriptionPolicy.acceptsCallbackEvent(
            null, AccessibilityEvent.TYPE_TOUCH_INTERACTION_START,
            "com.immomo.momo", RunMode.ACCOUNT_BROWSE
        ))
        assertTrue(AndroidAccessibilitySubscriptionPolicy.acceptsCallbackEvent(
            null, AccessibilityEvent.TYPE_TOUCH_INTERACTION_END,
            "com.immomo.momo", RunMode.ACCOUNT_BROWSE
        ))
        assertTrue(AndroidAccessibilitySubscriptionPolicy.acceptsCallbackEvent(
            null, AccessibilityEvent.TYPE_TOUCH_INTERACTION_START,
            "com.immomo.momo", RunMode.AI_REPLY
        ))
        assertFalse(AndroidAccessibilitySubscriptionPolicy.acceptsCallbackEvent(
            null, AccessibilityEvent.TYPE_TOUCH_INTERACTION_END,
            "com.immomo.momo", null
        ))
    }

    @Test
    fun globalTouchIsRejectedWhenNoTargetApplicationIsSelected() {
        assertFalse(AndroidAccessibilitySubscriptionPolicy.acceptsCallbackEvent(
            null, AccessibilityEvent.TYPE_TOUCH_INTERACTION_START,
            "", RunMode.ACCOUNT_BROWSE
        ))
    }

    @Test
    fun blankTargetFallsBackToFreedomPackageWithoutOpeningGlobalSubscription() {
        val subscription = AndroidAccessibilitySubscriptionPolicy.forRunMode(
            targetPackage = "",
            fallbackPackage = "com.freedom",
            runMode = RunMode.AI_REPLY
        )
        assertEquals(listOf("com.freedom"), subscription.packageNames)
    }
}

class AndroidMonitorPreviewSchedulerTest {
    @Test
    fun repeatedRequestsReplaceThePendingTaskAndKeepThe350MsDebounce() {
        val fakeScheduler = FakeTaskScheduler()
        var scanCount = 0
        val previewScheduler = AndroidMonitorPreviewScheduler(
            scheduler = fakeScheduler,
            isBrowseRunActive = { true },
            scanActiveWindow = { scanCount++ }
        )

        previewScheduler.scheduleBrowseScan()
        previewScheduler.scheduleBrowseScan()

        assertEquals(2, fakeScheduler.tasks.size)
        assertTrue(fakeScheduler.tasks[0].cancelled)
        assertEquals(350L, fakeScheduler.tasks[1].delayMillis)
        assertEquals(0, scanCount)

        fakeScheduler.tasks[1].run()
        assertEquals(1, scanCount)
    }

    @Test
    fun executionRechecksBrowseRunGateAndCancelPreventsTheScan() {
        val fakeScheduler = FakeTaskScheduler()
        var browseRunActive = true
        var scanCount = 0
        val previewScheduler = AndroidMonitorPreviewScheduler(
            scheduler = fakeScheduler,
            isBrowseRunActive = { browseRunActive },
            scanActiveWindow = { scanCount++ }
        )

        previewScheduler.scheduleBrowseScan()
        browseRunActive = false
        fakeScheduler.tasks[0].run()
        assertEquals(0, scanCount)

        browseRunActive = true
        previewScheduler.scheduleBrowseScan()
        previewScheduler.cancel()
        assertTrue(fakeScheduler.tasks[1].cancelled)
        fakeScheduler.tasks[1].run()
        assertEquals(0, scanCount)
    }

    private class FakeTaskScheduler : TaskScheduler {
        val tasks = mutableListOf<FakeTask>()

        override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
            val entry = FakeTask(delayMillis, task)
            tasks += entry
            return ScheduledTask { entry.cancel() }
        }
    }

    private class FakeTask(
        val delayMillis: Long,
        private val action: () -> Unit
    ) {
        var cancelled: Boolean = false
            private set

        fun cancel() {
            cancelled = true
        }

        fun run() {
            if (!cancelled) action()
        }
    }
}

class AndroidWindowContextTrackerTest {
    @Test
    fun activityClueCanBeUpdatedAndClearedAtExistingLifecycleBoundaries() {
        val tracker = AndroidWindowContextTracker()

        assertEquals("", tracker.currentActivityClass())
        tracker.observeWindowStateEvent("com.immomo.momo.maintab.MaintabActivity", 116, 0L)
        assertEquals("com.immomo.momo.maintab.MaintabActivity", tracker.currentActivityClass())

        tracker.clearActivityClass()
        assertEquals("", tracker.currentActivityClass())
    }

    @Test
    fun recoveredActivityIsScopedToVerifiedWindowAndGeneration() {
        val tracker = AndroidWindowContextTracker()
        assertEquals(true, tracker.restoreActivityClass("com.immomo.momo.maintab.MaintabActivity", 116, 0L))
        assertEquals("com.immomo.momo.maintab.MaintabActivity", tracker.activityForWindow(116, 0L))
        assertEquals("", tracker.activityForWindow(117, 0L))
        assertEquals("", tracker.activityForWindow(116, 1L))
        tracker.invalidateRecoveredActivity()
        assertEquals("", tracker.currentActivityClass())
    }

    @Test
    fun platformActivityEventOverridesReadOnlyRecoveryEvidence() {
        val tracker = AndroidWindowContextTracker(uptimeMillis = { 100L })
        tracker.restoreActivityClass("com.immomo.momo.maintab.MaintabActivity", 116, 0L)
        tracker.observeWindowStateEvent("com.immomo.momo.message.activity.ChatActivity", 117, 1L)
        assertEquals("com.immomo.momo.message.activity.ChatActivity", tracker.currentActivityClass())
        assertEquals("", tracker.activityForWindow(116, 0L))
        assertEquals("", tracker.activityForWindow(117, 0L))
        assertEquals("com.immomo.momo.message.activity.ChatActivity", tracker.activityForWindow(117, 1L))
    }

    @Test
    fun platformActivityNeverLeaksIntoNewWindowBeforeItsActivityEvent() {
        val tracker = AndroidWindowContextTracker(uptimeMillis = { 100L })
        val list = "com.immomo.momo.maintab.MaintabActivity"
        val chat = "com.immomo.momo.message.activity.ChatActivity"
        tracker.observeWindowStateEvent(list, 116, 5L)
        assertEquals(list, tracker.activityForWindow(116, 5L))
        assertEquals(list, tracker.activityForWindow(116, 6L))
        assertEquals("", tracker.activityForWindow(117, 6L))
        tracker.observeWindowStateEvent(chat, 117, 7L)
        assertEquals("", tracker.activityForWindow(116, 7L))
        assertEquals("", tracker.activityForWindow(117, 6L))
        assertEquals(chat, tracker.activityForWindow(117, 7L))
        tracker.observeWindowStateEvent(list, 116, 8L)
        assertEquals(list, tracker.activityForWindow(116, 8L))
        assertEquals("", tracker.activityForWindow(117, 8L))
    }

    @Test
    fun returningToOriginalWindowRequiresExplicitRevalidationOfRealPlatformEvidence() {
        val tracker = AndroidWindowContextTracker()
        val list = "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity"
        val chat = "com.immomo.momo.message.activity.ChatActivity"
        tracker.observeWindowStateEvent(list, 3083, 23L)
        tracker.observeWindowStateEvent(chat, 3097, 24L)

        assertEquals("", tracker.activityForWindow(3083, 24L))
        assertEquals(null, tracker.platformRecoveryCandidate(4000, 24L))
        assertEquals(null, tracker.platformRecoveryCandidate(3083, 22L))
        assertEquals(PlatformActivityWindowEvidence(list, 3083, 23L), tracker.platformRecoveryCandidate(3083, 24L))
        val proof = ActivityReadOnlyEvidence(list, 3083, 24L, null, 23L)
        assertEquals(false, tracker.restorePlatformActivity(proof.copy(activityClass = chat)))
        assertEquals(false, tracker.restorePlatformActivity(proof.copy(platformEventGeneration = 22L)))
        assertEquals(true, tracker.restorePlatformActivity(proof))
        assertEquals(list, tracker.activityForWindow(3083, 24L))
        assertEquals("", tracker.activityForWindow(3097, 24L))
        assertEquals("", tracker.activityForWindow(3083, 25L))
        tracker.invalidateRecoveredActivity()
        assertEquals("", tracker.currentActivityClass())

        // Returning a second time without a list Activity callback still uses the real original event.
        tracker.observeWindowStateEvent(chat, 3101, 26L)
        assertEquals(PlatformActivityWindowEvidence(list, 3083, 23L), tracker.platformRecoveryCandidate(3083, 26L))
        tracker.clearActivityClass()
        assertEquals(null, tracker.platformRecoveryCandidate(3083, 26L))
        assertEquals(false, tracker.restorePlatformActivity(proof))
    }

    @Test
    fun onlyRealPlatformEventsBecomeCandidatesAndNewEventsReplaceOldEvidence() {
        val tracker = AndroidWindowContextTracker()
        val list = "com.immomo.momo.maintab.MaintabActivity"
        val chat = "com.immomo.momo.message.activity.ChatActivity"
        tracker.restoreActivityClass(list, 116, 1L)
        tracker.observeWindowStateEvent(chat, 117, 2L)
        assertEquals(null, tracker.platformRecoveryCandidate(116, 2L))
        tracker.observeWindowStateEvent(list, 116, 3L)
        tracker.observeWindowStateEvent(chat, 116, 4L)
        tracker.observeWindowStateEvent(list, 117, 5L)
        assertEquals(PlatformActivityWindowEvidence(chat, 116, 4L), tracker.platformRecoveryCandidate(116, 5L))
        assertEquals(false, tracker.restorePlatformActivity(ActivityReadOnlyEvidence(list, 116, 5L, null, 3L)))
        tracker.discardPlatformRecoveryEvidence()
        assertEquals(null, tracker.platformRecoveryCandidate(116, 5L))
        assertEquals(list, tracker.activityForWindow(117, 5L))
    }

    @Test
    fun missingWindowIdentityDoesNotAuthorizeAnyRootAndRecoveryCanReplaceStaleClue() {
        val tracker = AndroidWindowContextTracker(uptimeMillis = { 100L })
        val list = "com.immomo.momo.maintab.MaintabActivity"
        val chat = "com.immomo.momo.message.activity.ChatActivity"
        tracker.observeWindowStateEvent(list, -1, 2L)
        assertEquals("", tracker.activityForWindow(116, 2L))
        tracker.observeWindowStateEvent(list, 116, 3L)
        assertEquals(false, tracker.restoreActivityClass(chat, 116, 3L))
        assertEquals(true, tracker.restoreActivityClass(chat, 117, 4L))
        assertEquals(chat, tracker.activityForWindow(117, 4L))
        assertEquals("", tracker.activityForWindow(116, 4L))
        assertEquals("", tracker.activityForWindow(117, 5L))
    }

    @Test
    fun dialogWindowIsTrackedSeparatelyAndClearedWhenActivityReturns() {
        val tracker = AndroidWindowContextTracker(uptimeMillis = { 12_345L })
        tracker.observeWindowStateEvent("com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity", 215, 0L)

        tracker.observeWindowStateEvent("com.immomo.momo.android.view.dialog.h", 216, 1L)

        assertEquals(
            "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity",
            tracker.currentActivityClass()
        )
        assertEquals("com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity",
            tracker.activityForWindow(215, 1L))
        assertEquals("", tracker.activityForWindow(216, 1L))
        assertEquals(216, tracker.currentDialogWindowObservation()?.windowId)
        assertEquals("com.immomo.momo.android.view.dialog.h", tracker.currentDialogWindowObservation()?.className)
        assertEquals(12_345L, tracker.currentDialogWindowObservation()?.observedAtUptimeMs)

        tracker.observeWindowStateEvent("com.immomo.momo.personalprofile.presentation.activity.PersonalProfileActivityK", 215, 2L)
        assertEquals(
            "com.immomo.momo.personalprofile.presentation.activity.PersonalProfileActivityK",
            tracker.currentActivityClass()
        )
        assertEquals(null, tracker.currentDialogWindowObservation())
    }

    @Test
    fun dialogEvidenceDoesNotExpireOnlyBecauseTheWindowRemainsOpen() {
        var now = 20_000L
        val tracker = AndroidWindowContextTracker(uptimeMillis = { now })
        tracker.observeWindowStateEvent("com.immomo.momo.android.view.dialog.h", 216, 1L)
        assertEquals(216, tracker.currentDialogWindowObservation()?.windowId)
        assertEquals(20_000L, tracker.currentDialogWindowObservation()?.observedAtUptimeMs)
        now = 30_000L
        assertEquals(20_000L, tracker.currentDialogWindowObservation()?.observedAtUptimeMs)
        tracker.observeWindowStateEvent("com.immomo.momo.personalprofile.presentation.activity.PersonalProfileActivityK", 215, 2L)
        assertEquals(null, tracker.currentDialogWindowObservation())
    }
}
