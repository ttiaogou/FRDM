package com.freedom.application.gesture

import org.junit.Test
import com.freedom.core.accessibility.api.DisplayMetricsSnapshot
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.accessibility.api.GesturePathCommand
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.accessibility.api.ActionDispatchFact
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.GestureCommand
import com.freedom.core.accessibility.gesture.GestureCoordinateRegion
import com.freedom.core.accessibility.gesture.GestureExecutionContext
import com.freedom.core.accessibility.gesture.toGestureCoordinateContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.GestureKind
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import kotlin.random.Random
import com.freedom.core.accessibility.gesture.GestureCoordinateContext
import com.freedom.core.accessibility.api.GestureCompletion
import com.freedom.core.accessibility.api.GestureResultListener
import com.freedom.core.accessibility.api.GestureSpec
import com.freedom.core.accessibility.api.GestureExecutionPort
import com.freedom.core.accessibility.gesture.GestureExecutionResult
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.core.accessibility.gesture.GestureGeometryPolicy
import com.freedom.core.accessibility.gesture.GestureVisualizationPort
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler
import com.freedom.core.runtime.TaskLease
import org.junit.Assert.assertTrue
import com.freedom.core.accessibility.api.GesturePoint
import com.freedom.core.accessibility.api.GestureFeedbackIntent
import com.freedom.core.runtime.RunMode
import com.freedom.core.runtime.UiWriteAuthorization
import com.freedom.core.runtime.UiWriteScope
import org.junit.Assert.assertFalse
import com.freedom.core.accessibility.gesture.GestureDynamicsSettings
import com.freedom.core.accessibility.gesture.GestureMotionMode
import com.freedom.core.accessibility.gesture.GestureTrajectoryKind
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import org.junit.Assert.assertNotNull
import com.freedom.core.accessibility.api.GestureDispatchPurpose

// Positive proof of no platform call is deliberately distinct from an unknown outcome.
// Preserve exact status checks as well as the safety fact; no generic non-ACCEPTED assertion.
private fun assertNotDispatched(submission: GestureSubmission) {
    assertEquals(GestureSubmission.DEFERRED_NOT_READY, submission)
    assertEquals(ActionDispatchFact.NOT_DISPATCHED, submission.dispatchFact)
}

private fun assertDeferredNotDispatched(result: GestureExecutionResult?) {
    assertEquals(GestureExecutionStatus.DEFERRED, result?.status)
    assertEquals(ActionDispatchFact.NOT_DISPATCHED, result?.dispatchFact)
}

private class RecordingExecutor : InterruptibleGestureExecutor {
    var lastCommand: GestureCommand? = null
    var lastApprovedCommand: ApprovedGestureCommand? = null
    var executeCount: Int = 0
    var cancelledCommandId: String? = null
    var cancelReason: String? = null

    override fun execute(
        approvedCommand: ApprovedGestureCommand,
        listener: com.freedom.core.accessibility.gesture.GestureExecutionListener
    ): GestureSubmission {
        executeCount++
        lastApprovedCommand = approvedCommand
        lastCommand = approvedCommand.command
        return GestureSubmission.ACCEPTED
    }

    override fun cancelActive(commandId: String?, reason: String): Boolean {
        cancelledCommandId = commandId
        cancelReason = reason
        return true
    }
}

private class FakeTaskScheduler : TaskScheduler {
    private val pending = mutableListOf<() -> Unit>()
    val pendingCount: Int get() = pending.size

    override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
        pending += task
        return ScheduledTask { pending.remove(task) }
    }

    fun runNext() {
        check(pending.isNotEmpty()) { "No scheduled task" }
        pending.removeAt(0).invoke()
    }

    fun runAll() {
        while (pending.isNotEmpty()) runNext()
    }
}

private class FakeDispatcher(private val events: MutableList<String>) :
    com.freedom.core.accessibility.api.GestureExecutionPort {
    val callbacks = mutableListOf<GestureResultListener>()
    val callback: GestureResultListener? get() = callbacks.lastOrNull()

    override fun dispatchGesture(
        spec: GestureSpec,
        listener: GestureResultListener,
        commandId: String?,
        canDispatch: () -> Boolean,
        onPlatformDispatch: () -> Unit
    ): GestureSubmission {
        if (!canDispatch()) return GestureSubmission.DEFERRED_NOT_READY
        events += "dispatch"
        onPlatformDispatch()
        callbacks += listener
        return GestureSubmission.ACCEPTED
    }
}

private class FakeVisualizer(
    private val events: MutableList<String>,
    private val canShow: Boolean = true
) : GestureVisualizationPort {
    var lastTerminalState: String? = null
    var lastCommandId: String? = null
    val shownCommandIds = mutableListOf<String>()

    override fun show(command: GestureCommand): Boolean {
        events += "show"
        lastCommandId = command.id
        shownCommandIds += command.id
        return canShow
    }

    override fun onCompleted(command: GestureCommand) {
        lastTerminalState = "completed"
    }

    override fun onCancelled(command: GestureCommand) {
        lastTerminalState = "cancelled"
    }

    override fun onRejected(command: GestureCommand, reason: String) {
        lastTerminalState = "rejected"
    }

    override fun onFailed(command: GestureCommand, reason: String) {
        lastTerminalState = "failed"
    }

    override fun clear() = Unit
}

/** Runtime behavior protection within the existing gesture module. */
class GestureRuntimeProtectionTest {
    @Test
    fun invalidIntentIsRejectedWithoutCallingExecutor() = PipelineApprovalFixture().invalidIntentIsRejectedWithoutCallingExecutor()

    @Test
    fun validatorRejectsBezierControlPointOutsideCompiledSafeRegion() = PipelineApprovalFixture().validatorRejectsBezierControlPointOutsideCompiledSafeRegion()

    @Test
    fun requestIsRejectedWhenDisplayRotationChangesAfterCoordinateCapture() = PipelineApprovalFixture().requestIsRejectedWhenDisplayRotationChangesAfterCoordinateCapture()

    @Test
    fun capturedGestureContextRetainsTheCurrentTaskLeaseAndRejectsAfterTransfer() = PipelineApprovalFixture().capturedGestureContextRetainsTheCurrentTaskLeaseAndRejectsAfterTransfer()

    private class PipelineApprovalFixture {
        private val displayMetrics = { DisplayMetricsSnapshot(1080, 1920, 3f) }

        private val testWindow = WindowRef("com.immomo.momo", "MainActivity", 4L, 7)

        private val testContext = GestureExecutionContext(
            runGeneration = 4L,
            targetWindow = testWindow,
            coordinateContext = displayMetrics().toGestureCoordinateContext()
        )

        fun invalidIntentIsRejectedWithoutCallingExecutor() {
            val executor = RecordingExecutor()
            val pipeline = pipeline(executor)
            val request = GestureIntentRequest(
                id = "invalid-tap",
                intent = GestureIntent.Tap(
                    preferredBounds = ScreenRect(20, 20, 20, 40),
                    targetBounds = ScreenRect(0, 0, 100, 100),
                    durationMs = 90L
                ),
                description = "invalid tap",
                executionContext = testContext
            )

            assertNotDispatched(pipeline.execute(request) {})
            assertNull(executor.lastCommand)
            assertEquals(0, executor.executeCount)
        }

        fun validatorRejectsBezierControlPointOutsideCompiledSafeRegion() {
            val validator = GesturePolicyValidator(displayMetrics)
            val command = GestureCommand(
                id = "unsafe-control-point",
                kind = GestureKind.SWIPE,
                gesture = com.freedom.core.accessibility.api.GestureSpec(
                    commands = listOf(
                        GesturePathCommand.MoveTo(com.freedom.core.accessibility.api.GesturePoint(200f, 1_000f)),
                        GesturePathCommand.CubicTo(
                            com.freedom.core.accessibility.api.GesturePoint(210f, 900f),
                            com.freedom.core.accessibility.api.GesturePoint(900f, 800f),
                            com.freedom.core.accessibility.api.GesturePoint(220f, 700f)
                        )
                    ),
                    durationMs = 500L
                ),
                validationRegion = GestureCoordinateRegion(100f, 100f, 300f, 1_800f),
                executionContext = testContext,
                description = "control point outside safe region"
            )

            assertEquals(
                "coordinate_outside_validated_safe_region_0",
                validator.validate(command)
            )
        }

        fun requestIsRejectedWhenDisplayRotationChangesAfterCoordinateCapture() {
            val executor = RecordingExecutor()
            var metrics = DisplayMetricsSnapshot(1080, 1920, 3f)
            val pipeline = GesturePolicyPipeline(
                executor = executor,
                displayMetrics = { metrics },
                random = Random(1234),
                currentRunGeneration = { testContext.runGeneration },
                currentGestureWindow = { testWindow },
                isGestureWindowCurrent = { it == testWindow },
                currentCoordinateContext = { metrics.toGestureCoordinateContext() }
            )
            val request = GestureIntentRequest(
                id = "rotated-display-tap",
                intent = GestureIntent.Tap(
                    preferredBounds = ScreenRect(120, 220, 520, 620),
                    targetBounds = ScreenRect(100, 200, 540, 640),
                    durationMs = 90L
                ),
                description = "must not reuse coordinates after rotation",
                executionContext = testContext
            )
            metrics = metrics.copy(rotationDegrees = 90, widthPixels = 1920, heightPixels = 1080)

            assertNotDispatched(pipeline.execute(request) {})
            assertEquals(0, executor.executeCount)
        }

        fun capturedGestureContextRetainsTheCurrentTaskLeaseAndRejectsAfterTransfer() {
            val taskCoordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
            val privateTaskLease = requireNotNull(taskCoordinator.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", 4L))
            val executor = RecordingExecutor()
            val pipeline = GesturePolicyPipeline(
                executor = executor,
                displayMetrics = displayMetrics,
                random = Random(1234),
                currentRunGeneration = { 4L },
                currentGestureWindow = { testWindow },
                isGestureWindowCurrent = { it == testWindow },
                currentCoordinateContext = { displayMetrics().toGestureCoordinateContext() },
                taskCoordinator = taskCoordinator
            )

            val capturedContext = requireNotNull(pipeline.captureContext(testWindow))
            assertEquals(privateTaskLease, capturedContext.taskLease)
            val request = GestureIntentRequest(
                id = "captured-task-gesture",
                intent = GestureIntent.Tap(
                    preferredBounds = ScreenRect(120, 220, 520, 620),
                    targetBounds = ScreenRect(100, 200, 540, 640),
                    durationMs = 90L
                ),
                description = "must not execute after task ownership transfer",
                executionContext = capturedContext
            )

            requireNotNull(taskCoordinator.transfer(privateTaskLease, "AI_REPLY_RECEIVED_GREETINGS"))

            assertNotDispatched(pipeline.execute(request) {})
            assertEquals(0, executor.executeCount)
        }

        private fun pipeline(
            executor: RecordingExecutor,
            onDiagnostic: (String) -> Unit = {},
            policySettingsProvider: GesturePolicySettingsProvider = DefaultGesturePolicySettingsProvider
        ) = GesturePolicyPipeline(
            executor = executor,
            displayMetrics = displayMetrics,
            onDiagnostic = onDiagnostic,
            policySettingsProvider = policySettingsProvider,
            random = Random(1234),
            currentRunGeneration = { testContext.runGeneration },
            currentGestureWindow = { testWindow },
            isGestureWindowCurrent = { it == testWindow },
            currentCoordinateContext = { displayMetrics().toGestureCoordinateContext() }
        )

    }

    @Test
    fun rejectsWhenDisplayCoordinateSnapshotChangedAfterRequestValidation() = CompilerSafetyFixture().rejectsWhenDisplayCoordinateSnapshotChangedAfterRequestValidation()

    @Test
    fun rejectsWhenLiveDisplayMetricsCannotBeRead() = CompilerSafetyFixture().rejectsWhenLiveDisplayMetricsCannotBeRead()

    private class CompilerSafetyFixture {
        private val metrics = DisplayMetricsSnapshot(1080, 1920, 3f)

        private val context = GestureExecutionContext(
            runGeneration = 6L,
            targetWindow = WindowRef("com.example.target", "MainActivity", 6L, 4),
            coordinateContext = GestureCoordinateContext(0, 1080, 1920, 3f, 0)
        )

        fun rejectsWhenDisplayCoordinateSnapshotChangedAfterRequestValidation() {
            val rotatedMetrics = metrics.copy(widthPixels = 1920, heightPixels = 1080, rotationDegrees = 90)
            val compiler = GestureCommandCompiler({ rotatedMetrics }, Random(19))
            val request = validated(
                GestureIntent.Tap(
                    preferredBounds = ScreenRect(120, 220, 520, 620),
                    targetBounds = ScreenRect(100, 200, 540, 640),
                    durationMs = 90L
                )
            )

            val result = compiler.compile(
                request,
                GesturePolicyDecision(GestureAlgorithmId.SAFE_UNIFORM_TAP)
            )

            assertEquals(
                "coordinate_context_changed_before_compile",
                (result as GestureCommandCompilationResult.Rejected).reason
            )
        }

        fun rejectsWhenLiveDisplayMetricsCannotBeRead() {
            val compiler = GestureCommandCompiler({ error("display unavailable") }, Random(20))
            val request = validated(
                GestureIntent.Tap(
                    preferredBounds = ScreenRect(120, 220, 520, 620),
                    targetBounds = ScreenRect(100, 200, 540, 640),
                    durationMs = 90L
                )
            )

            val result = compiler.compile(
                request,
                GesturePolicyDecision(GestureAlgorithmId.SAFE_UNIFORM_TAP)
            )

            assertEquals(
                "display_metrics_unavailable",
                (result as GestureCommandCompilationResult.Rejected).reason
            )
        }

        private fun validated(intent: GestureIntent): ValidatedGestureRequest {
            val request = GestureIntentRequest(
                id = "compiler-test",
                intent = intent,
                description = "gesture command compiler unit test",
                executionContext = context
            )
            val result = GesturePolicyValidator { metrics }.validateRequest(request)
            return (result as GestureRequestValidationResult.Accepted).request
        }
    }

    @Test
    fun visualizationMustBeReadyBeforeDispatch() = ExecutionLifecycleFixture().visualizationMustBeReadyBeforeDispatch()

    @Test
    fun exactCommandIsShownBeforeDispatchAndCompletionIsReported() = ExecutionLifecycleFixture().exactCommandIsShownBeforeDispatchAndCompletionIsReported()

    @Test
    fun concurrentGesturesAreDispatchedInFifoOrder() = ExecutionLifecycleFixture().concurrentGesturesAreDispatchedInFifoOrder()

    @Test
    fun queuedGestureIsRejectedWhenItsTaskLeaseIsTransferredBeforeDispatch() = ExecutionLifecycleFixture().queuedGestureIsRejectedWhenItsTaskLeaseIsTransferredBeforeDispatch()

    @Test
    fun queuedGestureCanBeCancelledWithoutAffectingActiveGesture() = ExecutionLifecycleFixture().queuedGestureCanBeCancelledWithoutAffectingActiveGesture()

    @Test
    fun drainWatchdogDoesNotReleaseSerialSlotUntilLatePlatformCallbackArrives() = ExecutionLifecycleFixture().drainWatchdogDoesNotReleaseSerialSlotUntilLatePlatformCallbackArrives()

    @Test
    fun platformCallbackDuringTimeoutNotificationCannotReleaseSlotEarly() = ExecutionLifecycleFixture().platformCallbackDuringTimeoutNotificationCannotReleaseSlotEarly()

    @Test
    fun pendingQueueHasABoundedCapacity() = ExecutionLifecycleFixture().pendingQueueHasABoundedCapacity()

    @Test
    fun pageTransitionCancelsQueuedCommandsFromTheOldGeneration() = ExecutionLifecycleFixture().pageTransitionCancelsQueuedCommandsFromTheOldGeneration()

    @Test
    fun queuedDispatcherDeferralIsReportedAndTheQueueContinues() = ExecutionLifecycleFixture().queuedDispatcherDeferralIsReportedAndTheQueueContinues()

    @Test
    fun delayedBusinessTargetRevalidationRejectsBeforeDispatchAndReleasesFifo() = ExecutionLifecycleFixture().delayedBusinessTargetRevalidationRejectsBeforeDispatchAndReleasesFifo()

    @Test
    fun delayedDispatchRevalidatesLiveContextBeforeSubmittingToAndroid() = ExecutionLifecycleFixture().delayedDispatchRevalidatesLiveContextBeforeSubmittingToAndroid()

    @Test
    fun pageTransitionCancelsOldPageBusinessActionButWaitsForPlatformCallback() = ExecutionLifecycleFixture().pageTransitionCancelsOldPageBusinessActionButWaitsForPlatformCallback()

    private class ExecutionLifecycleFixture {
        fun pendingQueueHasABoundedCapacity() {
            val events = mutableListOf<String>()
            val dispatcher = FakeDispatcher(events)
            val visualizer = FakeVisualizer(events)
            val coordinator = GestureExecutionCoordinator(
                displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
                dispatcher = dispatcher,
                visualizer = visualizer,
                maxPendingCommands = 1
            )
    
            assertEquals(GestureSubmission.ACCEPTED, coordinator.executeApproved(validSwipe(id = "active"), {}))
            assertEquals(GestureSubmission.ACCEPTED, coordinator.executeApproved(validSwipe(id = "only-pending"), {}))
            assertNotDispatched(coordinator.executeApproved(validSwipe(id = "overflow"), {}))
            assertEquals(listOf("show", "dispatch"), events)
    
            dispatcher.callbacks[0].onResult(GestureCompletion.COMPLETED)
            assertEquals(listOf("active", "only-pending"), visualizer.shownCommandIds)
        }

        fun pageTransitionCancelsQueuedCommandsFromTheOldGeneration() {
            val events = mutableListOf<String>()
            val dispatcher = FakeDispatcher(events)
            val visualizer = FakeVisualizer(events)
            var pageGeneration = 12L
            val coordinator = GestureExecutionCoordinator(
                displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
                dispatcher = dispatcher,
                visualizer = visualizer,
                currentPageGeneration = { pageGeneration }
            )
            var queuedResult: GestureExecutionResult? = null
    
            assertEquals(GestureSubmission.ACCEPTED, coordinator.executeApproved(validSwipe(id = "old-active", windowGeneration = 12L), {}))
            assertEquals(
                GestureSubmission.ACCEPTED,
                coordinator.executeApproved(validSwipe(id = "old-queued", windowGeneration = 12L)) { queuedResult = it }
            )
            pageGeneration = 13L
            coordinator.onPageTransition(13L, "queue_page_changed")
            assertEquals(GestureExecutionStatus.CANCELLED, queuedResult?.status)
            assertEquals(
                com.freedom.core.accessibility.api.ActionDispatchFact.NOT_DISPATCHED,
                queuedResult?.dispatchFact
            )
            assertTrue(queuedResult?.reason.orEmpty().contains("queued_command_invalidated"))
            assertEquals(1, dispatcher.callbacks.size)
    
            dispatcher.callbacks[0].onResult(GestureCompletion.COMPLETED)
            assertEquals(listOf("old-active"), visualizer.shownCommandIds)
            assertEquals(1, dispatcher.callbacks.size)
        }

        fun queuedDispatcherDeferralIsReportedAndTheQueueContinues() {
            val events = mutableListOf<String>()
            val callbacks = mutableListOf<GestureResultListener>()
            var dispatchCount = 0
            val dispatcher = object : GestureExecutionPort {
                override fun dispatchGesture(
                    spec: GestureSpec,
                    listener: GestureResultListener,
                    commandId: String?,
                    canDispatch: () -> Boolean,
                    onPlatformDispatch: () -> Unit
                ): GestureSubmission {
                    if (!canDispatch()) return GestureSubmission.DEFERRED_NOT_READY
                    dispatchCount++
                    events += "dispatch$dispatchCount"
                    if (dispatchCount == 2) return GestureSubmission.DEFERRED_NOT_READY
                    onPlatformDispatch()
                    callbacks += listener
                    return GestureSubmission.ACCEPTED
                }
            }
            val visualizer = FakeVisualizer(events)
            val coordinator = GestureExecutionCoordinator(
                displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
                dispatcher = dispatcher,
                visualizer = visualizer
            )
            var deferredResult: GestureExecutionResult? = null
    
            assertEquals(GestureSubmission.ACCEPTED, coordinator.executeApproved(validSwipe(id = "defer-active"), {}))
            assertEquals(
                GestureSubmission.ACCEPTED,
                coordinator.executeApproved(validSwipe(id = "deferred-queued")) { deferredResult = it }
            )
            assertEquals(GestureSubmission.ACCEPTED, coordinator.executeApproved(validSwipe(id = "after-deferred"), {}))
    
            callbacks[0].onResult(GestureCompletion.COMPLETED)
            assertEquals(GestureExecutionStatus.DEFERRED, deferredResult?.status)
            assertTrue(deferredResult?.reason.orEmpty().contains("refresh_context_and_retry"))
            assertEquals(listOf("defer-active", "deferred-queued", "after-deferred"), visualizer.shownCommandIds)
            assertEquals(2, callbacks.size)
            callbacks[1].onResult(GestureCompletion.COMPLETED)
        }

        fun delayedBusinessTargetRevalidationRejectsBeforeDispatchAndReleasesFifo() {
            val events = mutableListOf<String>()
            val dispatcher = FakeDispatcher(events)
            val scheduler = FakeTaskScheduler()
            val coordinator = GestureExecutionCoordinator(
                displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
                dispatcher = dispatcher,
                visualizer = FakeVisualizer(events),
                scheduler = scheduler
            )
            var targetCurrent = true
            var targetChecks = 0
            var result: GestureExecutionResult? = null
            val listener = object : com.freedom.core.accessibility.gesture.GestureExecutionListener {
                override fun isDispatchTargetCurrent(commandId: String): Boolean {
                    assertEquals("stale-target", commandId)
                    targetChecks++
                    return targetCurrent
                }
                override fun onResult(value: GestureExecutionResult) { result = value }
                override fun onDispatched(commandId: String, dispatchedAtUptimeMs: Long) {
                    events += "unexpected-old-dispatch"
                }
            }
            assertEquals(GestureSubmission.ACCEPTED, coordinator.executeApproved(
                validSwipe(id = "stale-target", preDispatchDelayMs = 250L), listener))
            assertEquals(GestureSubmission.ACCEPTED, coordinator.executeApproved(
                validSwipe(id = "next-command"), {}))
            targetCurrent = false
            scheduler.runNext()
            assertDeferredNotDispatched(result)
            assertEquals("deferred_not_ready;refresh_context_and_retry", result?.reason)
            assertEquals(1, targetChecks)
            assertEquals("stale-target", result?.commandId)
            assertTrue("Old command must not report a platform dispatch", "unexpected-old-dispatch" !in events)
            assertEquals(1, dispatcher.callbacks.size)
        }

        fun delayedDispatchRevalidatesLiveContextBeforeSubmittingToAndroid() {
            val events = mutableListOf<String>()
            val dispatcher = FakeDispatcher(events)
            val scheduler = FakeTaskScheduler()
            var runGeneration = 0L
            val coordinator = GestureExecutionCoordinator(
                displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
                dispatcher = dispatcher,
                visualizer = FakeVisualizer(events),
                scheduler = scheduler,
                currentRunGeneration = { runGeneration }
            )
            var result: GestureExecutionResult? = null
    
            assertEquals(GestureSubmission.ACCEPTED,
                coordinator.executeApproved(validSwipe(id = "stale-during-delay", preDispatchDelayMs = 250L)) { result = it })
            runGeneration++
            scheduler.runNext()
    
            assertEquals(listOf("show"), events)
            assertDeferredNotDispatched(result)
            assertTrue(result?.reason.orEmpty().contains("pre_dispatch_revalidation_failed"))
        }

        fun pageTransitionCancelsOldPageBusinessActionButWaitsForPlatformCallback() {
            val events = mutableListOf<String>()
            val dispatcher = FakeDispatcher(events)
            val visualizer = FakeVisualizer(events)
            var pageGeneration = 12L
            val coordinator = GestureExecutionCoordinator(
                displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
                dispatcher = dispatcher,
                visualizer = visualizer,
                currentPageGeneration = { pageGeneration }
            )
            var result: GestureExecutionResult? = null
    
            assertEquals(
                GestureSubmission.ACCEPTED,
                coordinator.executeApproved(validSwipe(id = "old-page-gesture", windowGeneration = 12L)) { result = it }
            )
            val oldPlatformCallback = dispatcher.callback
            pageGeneration = 13L
            coordinator.onPageTransition(13L, "test_page_changed")
    
            assertEquals(null, result)
            assertEquals(
                GestureSubmission.ACCEPTED,
                coordinator.executeApproved(validSwipe(id = "new-page-too-early", windowGeneration = 13L), {})
            )
    
            // Even if Android reports COMPLETED, a gesture submitted on the old page is a
            // cancelled business action. The callback drains the old platform slot, then the
            // first valid command for the new page is dispatched from FIFO.
            oldPlatformCallback?.onResult(GestureCompletion.COMPLETED)
            assertEquals(GestureExecutionStatus.CANCELLED, result?.status)
            assertEquals(com.freedom.core.accessibility.api.ActionDispatchFact.UNKNOWN, result?.dispatchFact)
            assertTrue(result?.reason.orEmpty().contains("test_page_changed"))
            assertTrue(result?.reason.orEmpty().contains("platform_result=COMPLETED"))
            assertEquals(2, dispatcher.callbacks.size)
            dispatcher.callback?.onResult(GestureCompletion.COMPLETED)
        }

        fun visualizationMustBeReadyBeforeDispatch() {
            val events = mutableListOf<String>()
            val dispatcher = FakeDispatcher(events)
            val visualizer = FakeVisualizer(events, canShow = false)
            val coordinator = coordinator(dispatcher, visualizer)
            val submission = coordinator.executeApproved(validSwipe(), {})

            assertNotDispatched(submission)
            assertEquals(listOf("show"), events)
        }

        fun exactCommandIsShownBeforeDispatchAndCompletionIsReported() {
            val events = mutableListOf<String>()
            val dispatcher = FakeDispatcher(events)
            val visualizer = FakeVisualizer(events)
            val coordinator = coordinator(dispatcher, visualizer)
            var result: GestureExecutionResult? = null

            val submission = coordinator.executeApproved(validSwipe(), { result = it })

            assertEquals(GestureSubmission.ACCEPTED, submission)
            assertEquals(listOf("show", "dispatch"), events)
            dispatcher.callback?.onResult(GestureCompletion.COMPLETED)
            assertEquals(GestureExecutionStatus.COMPLETED, result?.status)
            assertEquals("completed", visualizer.lastTerminalState)
        }

        fun concurrentGesturesAreDispatchedInFifoOrder() {
            val events = mutableListOf<String>()
            val dispatcher = FakeDispatcher(events)
            val visualizer = FakeVisualizer(events)
            val coordinator = coordinator(dispatcher, visualizer)
            val results = mutableMapOf<String, GestureExecutionResult>()

            assertEquals(GestureSubmission.ACCEPTED, coordinator.executeApproved(validSwipe(id = "first")) { results[it.commandId] = it })
            assertEquals(GestureSubmission.ACCEPTED, coordinator.executeApproved(validSwipe(id = "second")) { results[it.commandId] = it })
            assertEquals(GestureSubmission.ACCEPTED, coordinator.executeApproved(validSwipe(id = "third")) { results[it.commandId] = it })
            assertEquals(listOf("show", "dispatch"), events)
            assertEquals(listOf("first"), visualizer.shownCommandIds)

            dispatcher.callbacks[0].onResult(GestureCompletion.COMPLETED)
            assertEquals(listOf("first", "second"), visualizer.shownCommandIds)
            assertEquals(listOf("show", "dispatch", "show", "dispatch"), events)

            dispatcher.callbacks[1].onResult(GestureCompletion.COMPLETED)
            assertEquals(listOf("first", "second", "third"), visualizer.shownCommandIds)
            assertEquals(listOf("show", "dispatch", "show", "dispatch", "show", "dispatch"), events)

            dispatcher.callbacks[2].onResult(GestureCompletion.CANCELLED)
            assertEquals(GestureExecutionStatus.COMPLETED, results["first"]?.status)
            assertEquals(GestureExecutionStatus.COMPLETED, results["second"]?.status)
            assertEquals(GestureExecutionStatus.CANCELLED, results["third"]?.status)
        }

        fun queuedGestureIsRejectedWhenItsTaskLeaseIsTransferredBeforeDispatch() {
            val taskCoordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
            val oldLease = requireNotNull(taskCoordinator.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", 0L))
            val events = mutableListOf<String>()
            val dispatcher = FakeDispatcher(events)
            val visualizer = FakeVisualizer(events)
            val coordinator = GestureExecutionCoordinator(
                displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
                dispatcher = dispatcher,
                visualizer = visualizer,
                taskCoordinator = taskCoordinator
            )
            var staleResult: GestureExecutionResult? = null

            assertEquals(
                GestureSubmission.ACCEPTED,
                coordinator.executeApproved(validSwipe(id = "active-before-transfer", taskLease = oldLease), {})
            )
            assertEquals(
                GestureSubmission.ACCEPTED,
                coordinator.executeApproved(
                    validSwipe(id = "queued-old-task", taskLease = oldLease)
                ) { staleResult = it }
            )

            val newLease = requireNotNull(
                taskCoordinator.transfer(oldLease, "AI_REPLY_RECEIVED_GREETINGS")
            )
            dispatcher.callbacks.single().onResult(GestureCompletion.COMPLETED)

            assertEquals(1, dispatcher.callbacks.size)
            assertEquals(listOf("show", "dispatch"), events)
            assertDeferredNotDispatched(staleResult)
            assertTrue(staleResult?.reason.orEmpty().contains("task_lease_changed"))
            assertTrue(taskCoordinator.isCurrent(newLease))
        }

        fun queuedGestureCanBeCancelledWithoutAffectingActiveGesture() {
            val events = mutableListOf<String>()
            val dispatcher = FakeDispatcher(events)
            val visualizer = FakeVisualizer(events)
            val coordinator = coordinator(dispatcher, visualizer)
            var queuedResult: GestureExecutionResult? = null

            assertEquals(GestureSubmission.ACCEPTED, coordinator.executeApproved(validSwipe(id = "active"), {}))
            assertEquals(
                GestureSubmission.ACCEPTED,
                coordinator.executeApproved(validSwipe(id = "queued-cancel")) { queuedResult = it }
            )
            assertEquals(GestureSubmission.ACCEPTED, coordinator.executeApproved(validSwipe(id = "queued-next"), {}))
            assertTrue(coordinator.cancelActive("queued-cancel", "user_cancelled_pending"))
            assertEquals(GestureExecutionStatus.CANCELLED, queuedResult?.status)
            assertTrue(queuedResult?.reason.orEmpty().contains("cancelled_while_queued"))
            assertEquals(1, dispatcher.callbacks.size)

            dispatcher.callbacks[0].onResult(GestureCompletion.COMPLETED)
            assertEquals(listOf("active", "queued-next"), visualizer.shownCommandIds)
            assertEquals(2, dispatcher.callbacks.size)
        }

        fun drainWatchdogDoesNotReleaseSerialSlotUntilLatePlatformCallbackArrives() {
            val diagnostics = mutableListOf<String>()
            val events = mutableListOf<String>()
            val dispatcher = FakeDispatcher(events)
            val scheduler = FakeTaskScheduler()
            val coordinator = GestureExecutionCoordinator(
                displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
                dispatcher = dispatcher,
                visualizer = FakeVisualizer(events),
                onDiagnostic = diagnostics::add,
                scheduler = scheduler
            )
            var terminal: GestureExecutionResult? = null
            var terminalCount = 0

            assertEquals(
                GestureSubmission.ACCEPTED,
                coordinator.executeApproved(validSwipe(id = "drain-timeout")) {
                    terminal = it
                    terminalCount++
                }
            )
            val lateCallback = dispatcher.callback
            assertTrue(coordinator.cancelActive("drain-timeout", "manual_click"))
            assertEquals(GestureSubmission.ACCEPTED, coordinator.executeApproved(validSwipe(id = "blocked-before-timeout"), {}))

            scheduler.runNext()
            assertEquals(GestureExecutionStatus.CANCELLED, terminal?.status)
            assertEquals(1, terminalCount)
            assertEquals(
                GestureSubmission.ACCEPTED,
                coordinator.executeApproved(validSwipe(id = "blocked-after-timeout"), {})
            )
            assertEquals(1, dispatcher.callbacks.size)
            assertTrue(diagnostics.any {
                it.contains("platformResult=UNKNOWN") && it.contains("串行槽保持隔离") && it.contains("drain-timeout")
            })

            // A late platform terminal is the only event that proves the old stroke has drained.
            lateCallback?.onResult(GestureCompletion.COMPLETED)
            assertEquals(1, terminalCount)
            assertTrue(diagnostics.any { it.contains("手势平台迟到终态已确认") && it.contains("drain-timeout") })
            assertEquals(2, dispatcher.callbacks.size)
            dispatcher.callbacks[1].onResult(GestureCompletion.COMPLETED)
            assertEquals(3, dispatcher.callbacks.size)
            dispatcher.callbacks[2].onResult(GestureCompletion.COMPLETED)
            assertEquals(
                GestureSubmission.ACCEPTED,
                coordinator.executeApproved(validSwipe(id = "after-platform-drain"), {})
            )
        }

        fun platformCallbackDuringTimeoutNotificationCannotReleaseSlotEarly() {
            val events = mutableListOf<String>()
            val dispatcher = FakeDispatcher(events)
            val scheduler = FakeTaskScheduler()
            val coordinator = GestureExecutionCoordinator(
                displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
                dispatcher = dispatcher,
                visualizer = FakeVisualizer(events),
                scheduler = scheduler
            )
            var lateCallback: GestureResultListener? = null
            var submissionDuringTerminal: GestureSubmission? = null
            var dispatchCountDuringTerminal = -1
            var terminalNotifications = 0

            assertEquals(
                GestureSubmission.ACCEPTED,
                coordinator.executeApproved(validSwipe(id = "timeout-callback-race")) {
                    // Simulate Android's callback arriving while the watchdog is still notifying the
                    // business listener. The slot must remain held until this listener returns.
                    terminalNotifications++
                    lateCallback?.onResult(GestureCompletion.COMPLETED)
                    submissionDuringTerminal = coordinator.executeApproved(validSwipe(id = "must-wait-for-notification"), {})
                    dispatchCountDuringTerminal = dispatcher.callbacks.size
                }
            )
            lateCallback = dispatcher.callback
            assertTrue(coordinator.cancelActive("timeout-callback-race", "manual_touch"))

            scheduler.runNext()

            assertEquals(1, terminalNotifications)
            assertEquals(1, dispatchCountDuringTerminal)
            assertEquals(GestureSubmission.ACCEPTED, submissionDuringTerminal)
            assertEquals(2, dispatcher.callbacks.size)
            dispatcher.callbacks[1].onResult(GestureCompletion.COMPLETED)
            assertEquals(
                GestureSubmission.ACCEPTED,
                coordinator.executeApproved(validSwipe(id = "after-timeout-notification-and-platform-drain"), {})
            )
        }

        private fun GestureExecutionCoordinator.executeApproved(
            command: GestureCommand,
            listener: com.freedom.core.accessibility.gesture.GestureExecutionListener
        ): GestureSubmission = execute(ApprovedGestureCommand.issueAfterValidation(command), listener)

        private fun coordinator(
            dispatcher: FakeDispatcher,
            visualizer: FakeVisualizer
        ) = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(widthPixels = 1_080, heightPixels = 2_400, density = 3f) },
            dispatcher = dispatcher,
            visualizer = visualizer
        )

        private fun gestureContext(
            runGeneration: Long = 0L,
            windowGeneration: Long = 0L,
            taskLease: TaskLease? = null
        ) = GestureExecutionContext(
            runGeneration = runGeneration,
            targetWindow = WindowRef("com.immomo.momo", "FeedActivity", windowGeneration, 13),
            coordinateContext = DisplayMetricsSnapshot(1_080, 2_400, 3f).toGestureCoordinateContext(),
            taskLease = taskLease
        )

        private fun validSwipe(
            id: String = "swipe-1",
            xEnd: Float = 900f,
            runGeneration: Long = 0L,
            windowGeneration: Long = 0L,
            preDispatchDelayMs: Long = 0L,
            taskLease: TaskLease? = null
        ): GestureCommand {
            val plan = checkNotNull(
                GestureGeometryPolicy.createVerticalSwipe(
                    bounds = com.freedom.core.accessibility.api.ScreenRect(0, 0, 1_080, 2_400),
                    direction = GestureGeometryPolicy.VerticalSwipeDirection.UP,
                    random = Random(42),
                    durationMs = 420L
                )
            )
            val strokes = plan.strokes.toMutableList()
            if (xEnd != 900f) {
                val finalStroke = strokes.last()
                val commands = finalStroke.commands.toMutableList()
                val lastIndex = commands.lastIndex
                val last = commands[lastIndex] as GesturePathCommand.CubicTo
                commands[lastIndex] = last.copy(end = last.end.copy(x = xEnd))
                strokes[strokes.lastIndex] = finalStroke.copy(commands = commands)
            }
            val primary = strokes.first()
            return GestureCommand(
                id = id,
                kind = GestureKind.SWIPE,
                gesture = GestureSpec(
                    commands = primary.commands,
                    durationMs = primary.durationMs,
                    startDelayMs = primary.startDelayMs,
                    willContinue = primary.willContinue,
                    additionalStrokes = strokes.drop(1)
                ),
                validationRegion = checkNotNull(GestureGeometryPolicy.validationRegion(plan.safeBounds)),
                executionContext = gestureContext(runGeneration, windowGeneration, taskLease),
                description = "test swipe",
                preDispatchDelayMs = preDispatchDelayMs
            )
        }



    }
}

class GestureCommandCompilerTest {
    private val metrics = DisplayMetricsSnapshot(1080, 1920, 3f)
    private val context = GestureExecutionContext(
        runGeneration = 6L,
        targetWindow = WindowRef("com.example.target", "MainActivity", 6L, 4),
        coordinateContext = GestureCoordinateContext(0, 1080, 1920, 3f, 0)
    )

    @Test
    fun compilesOnlyAValidatedTapRequestIntoAnImmutableCommand() {
        var metricsReads = 0
        val compiler = GestureCommandCompiler({ metricsReads++; metrics }, Random(17))
        val request = validated(
            GestureIntent.Tap(
                preferredBounds = ScreenRect(120, 220, 520, 620),
                targetBounds = ScreenRect(100, 200, 540, 640),
                durationMs = 90L
            )
        )

        val result = compiler.compile(
            request,
            GesturePolicyDecision(GestureAlgorithmId.SAFE_UNIFORM_TAP)
        )

        assertTrue(result is GestureCommandCompilationResult.Compiled)
        val command = (result as GestureCommandCompilationResult.Compiled).command
        assertEquals("compiler-test", command.id)
        assertTrue(command.gesture.commands.isNotEmpty())
        assertEquals(context, command.executionContext)
        assertEquals("compiler must use one coherent display snapshot", 1, metricsReads)
    }

    @Test
    fun rejectsAlgorithmThatDoesNotSupportTheValidatedIntent() {
        val compiler = GestureCommandCompiler({ metrics }, Random(18))
        val request = validated(
            GestureIntent.Tap(
                preferredBounds = ScreenRect(120, 220, 520, 620),
                targetBounds = ScreenRect(100, 200, 540, 640),
                durationMs = 90L
            )
        )

        val result = compiler.compile(
            request,
            GesturePolicyDecision(GestureAlgorithmId.FEED_CUBIC_BEZIER)
        )

        assertEquals(
            "policy_algorithm_intent_mismatch",
            (result as GestureCommandCompilationResult.Rejected).reason
        )
    }

    @Test
    fun swipeGeometryRejectionIncludesVelocityCurveAndSpecificSubreason() {
        val compiler = GestureCommandCompiler({ metrics }, Random(22))
        val request = validated(
            GestureIntent.VerticalSwipe(
                viewport = ScreenRect(100, 100, 120, 120),
                direction = com.freedom.core.accessibility.gesture.VerticalSwipeDirection.UP,
                durationMs = 620L
            )
        )
        val result = compiler.compile(
            request,
            GesturePolicyDecision(
                algorithmId = GestureAlgorithmId.VERTICAL_CUBIC_BEZIER,
                trajectory = com.freedom.core.accessibility.gesture.GestureTrajectoryKind.FIXED_CUBIC_BEZIER,
                velocityCurve = com.freedom.core.accessibility.gesture.GestureVelocityCurve.CUBIC_EASE_OUT,
                direction = com.freedom.core.accessibility.gesture.GestureDirectionProfile(),
                motion = com.freedom.core.accessibility.gesture.GestureMotionProfile(
                    velocityCurve = com.freedom.core.accessibility.gesture.GestureVelocityCurve.CUBIC_EASE_OUT
                ),
                swipeRandomization = com.freedom.core.accessibility.gesture.GestureSwipeRandomizationProfile.DETERMINISTIC
            )
        )

        val rejection = result as GestureCommandCompilationResult.Rejected
        assertTrue(rejection.reason.contains("velocityCurve=CUBIC_EASE_OUT"))
        assertTrue(rejection.reason.contains("subreason=safe_bounds_too_small"))
    }

    @Test
    fun rejectsPerturbationAlgorithmWhenPolicySettingsDisableIt() {
        val compiler = GestureCommandCompiler({ metrics }, Random(21))
        val request = validated(
            GestureIntent.FeedSwipe(ScreenRect(80, 120, 1000, 1800), 620L)
        )
        val decision = GesturePolicyDecision(
            algorithmId = GestureAlgorithmId.FEED_CUBIC_BEZIER_WITH_MICRO_PERTURBATION,
            feedSwipeSettings = FeedSwipePolicySettings(
                curveOffsetRatio = 0.012f,
                microPerturbationFrequencyHz = 4.5f,
                microPerturbationEnabled = false
            )
        )

        val result = compiler.compile(request, decision)

        assertEquals(
            "policy_algorithm_intent_mismatch",
            (result as GestureCommandCompilationResult.Rejected).reason
        )
    }



    private fun validated(intent: GestureIntent): ValidatedGestureRequest {
        val request = GestureIntentRequest(
            id = "compiler-test",
            intent = intent,
            description = "gesture command compiler unit test",
            executionContext = context
        )
        val result = GesturePolicyValidator { metrics }.validateRequest(request)
        return (result as GestureRequestValidationResult.Accepted).request
    }
}

class GestureExecutionCoordinatorTest {

    @Test
    fun platformAttemptContradictingDeferralRetainsSerialSlotUntilRealTerminal() {
        val events = mutableListOf<String>()
        val callbacks = mutableListOf<GestureResultListener>()
        val dispatcher = object : GestureExecutionPort {
            override fun dispatchGesture(
                spec: GestureSpec,
                listener: GestureResultListener,
                commandId: String?,
                canDispatch: () -> Boolean,
                onPlatformDispatch: () -> Unit
            ): GestureSubmission {
                assertTrue(canDispatch())
                onPlatformDispatch()
                callbacks += listener
                events += "dispatch:${commandId}"
                return if (callbacks.size == 1) GestureSubmission.DEFERRED_NOT_READY
                    else GestureSubmission.ACCEPTED
            }
        }
        val visualizer = FakeVisualizer(events)
        val coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
            dispatcher = dispatcher, visualizer = visualizer
        )
        val results = mutableListOf<GestureExecutionResult>()
        assertEquals(GestureSubmission.ACCEPTED,
            coordinator.executeApproved(validSwipe(id = "conflicting-platform")) { results += it })
        val duplicate = coordinator.executeApproved(validSwipe(id = "conflicting-platform")) { results += it }
        assertEquals(GestureSubmission.REJECTED, duplicate)
        assertEquals(ActionDispatchFact.UNKNOWN, duplicate.dispatchFact)
        assertEquals(GestureSubmission.ACCEPTED,
            coordinator.executeApproved(validSwipe(id = "after-platform")) { results += it })
        assertEquals(1, callbacks.size)
        assertTrue(results.isEmpty())
        assertEquals(listOf("conflicting-platform"), visualizer.shownCommandIds)

        callbacks[0].onResult(GestureCompletion.COMPLETED)
        assertEquals(2, callbacks.size)
        assertEquals(listOf("conflicting-platform", "after-platform"), visualizer.shownCommandIds)
        assertEquals("conflicting-platform", results.single().commandId)
        assertEquals(ActionDispatchFact.COMPLETED, results.single().dispatchFact)
        callbacks[1].onResult(GestureCompletion.COMPLETED)
        assertEquals(listOf("conflicting-platform", "after-platform"), results.map { it.commandId })
        assertTrue(results.all { it.dispatchFact == ActionDispatchFact.COMPLETED })
    }


    @Test
    fun synchronousReadinessDeferralEndsPreviewWithoutDuplicatingCallerResult() {
        val events = mutableListOf<String>()
        var dispatchCount = 0
        var callback: GestureResultListener? = null
        val dispatcher = object : GestureExecutionPort {
            override fun dispatchGesture(
                spec: GestureSpec,
                listener: GestureResultListener,
                commandId: String?,
                canDispatch: () -> Boolean,
                onPlatformDispatch: () -> Unit
            ): GestureSubmission {
                if (!canDispatch()) return GestureSubmission.DEFERRED_NOT_READY
                dispatchCount++
                events += "dispatch$dispatchCount"
                return if (dispatchCount == 1) GestureSubmission.DEFERRED_NOT_READY else {
                    onPlatformDispatch()
                    callback = listener
                    GestureSubmission.ACCEPTED
                }
            }
        }
        val visualizer = FakeVisualizer(events)
        val coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
            dispatcher = dispatcher,
            visualizer = visualizer
        )
        var terminal: GestureExecutionResult? = null

        assertEquals(
            GestureSubmission.DEFERRED_NOT_READY,
            coordinator.executeApproved(validSwipe(id = "wait-for-ready")) { terminal = it }
        )
        assertEquals(null, terminal)
        assertEquals("rejected", visualizer.lastTerminalState)
        assertEquals(GestureSubmission.ACCEPTED, coordinator.executeApproved(validSwipe(id = "fresh-retry")) { terminal = it })
        callback?.onResult(GestureCompletion.COMPLETED)
        assertEquals(GestureExecutionStatus.COMPLETED, terminal?.status)
        assertTrue(events.contains("dispatch1") && events.contains("dispatch2"))
    }

    @Test
    fun delayedReadinessDeferralEndsPreviewAndNotifiesPreviouslyAcceptedCaller() {
        val events = mutableListOf<String>()
        val scheduler = FakeTaskScheduler()
        var dispatchCount = 0
        var retryCallback: GestureResultListener? = null
        val dispatcher = object : GestureExecutionPort {
            override fun dispatchGesture(
                spec: GestureSpec,
                listener: GestureResultListener,
                commandId: String?,
                canDispatch: () -> Boolean,
                onPlatformDispatch: () -> Unit
            ): GestureSubmission {
                if (!canDispatch()) return GestureSubmission.DEFERRED_NOT_READY
                dispatchCount++
                events += "dispatch$dispatchCount"
                return if (dispatchCount == 1) GestureSubmission.DEFERRED_NOT_READY else {
                    onPlatformDispatch()
                    retryCallback = listener
                    GestureSubmission.ACCEPTED
                }
            }
        }
        val visualizer = FakeVisualizer(events)
        val coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
            dispatcher = dispatcher,
            visualizer = visualizer,
            scheduler = scheduler
        )
        var terminal: GestureExecutionResult? = null

        assertEquals(
            GestureSubmission.ACCEPTED,
            coordinator.executeApproved(validSwipe(id = "delayed-wait-for-ready", preDispatchDelayMs = 350L)) {
                terminal = it
            }
        )
        assertEquals(null, terminal)
        assertEquals(null, visualizer.lastTerminalState)

        scheduler.runNext()

        assertEquals(GestureExecutionStatus.DEFERRED, terminal?.status)
        assertTrue(terminal?.reason.orEmpty().contains("refresh_context_and_retry"))
        assertEquals("rejected", visualizer.lastTerminalState)
        assertEquals(
            GestureSubmission.ACCEPTED,
            coordinator.executeApproved(validSwipe(id = "delayed-fresh-retry")) {}
        )
        retryCallback?.onResult(GestureCompletion.COMPLETED)
        assertEquals("completed", visualizer.lastTerminalState)
    }

    @Test
    fun cancellationDuringDispatcherReadinessDeferralIsReportedAsCancellation() {
        val events = mutableListOf<String>()
        lateinit var coordinator: GestureExecutionCoordinator
        var dispatchCount = 0
        var activeCallback: GestureResultListener? = null
        val dispatcher = object : GestureExecutionPort {
            override fun dispatchGesture(
                spec: GestureSpec,
                listener: GestureResultListener,
                commandId: String?,
                canDispatch: () -> Boolean,
                onPlatformDispatch: () -> Unit
            ): GestureSubmission {
                if (!canDispatch()) return GestureSubmission.DEFERRED_NOT_READY
                dispatchCount++
                events += "dispatch$dispatchCount"
                if (dispatchCount == 1) {
                    assertTrue(coordinator.cancelActive("deferred-cancel", "manual_touch"))
                    return GestureSubmission.DEFERRED_NOT_READY
                }
                onPlatformDispatch()
                activeCallback = listener
                return GestureSubmission.ACCEPTED
            }
        }
        val visualizer = FakeVisualizer(events)
        coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
            dispatcher = dispatcher,
            visualizer = visualizer
        )
        var terminal: GestureExecutionResult? = null

        assertEquals(
            GestureSubmission.DEFERRED_NOT_READY,
            coordinator.executeApproved(validSwipe(id = "deferred-cancel")) { terminal = it }
        )
        assertEquals(GestureExecutionStatus.CANCELLED, terminal?.status)
        assertEquals("cancelled", visualizer.lastTerminalState)
        assertEquals(
            GestureSubmission.ACCEPTED,
            coordinator.executeApproved(validSwipe(id = "after-deferred-cancel")) {}
        )
        activeCallback?.onResult(GestureCompletion.COMPLETED)
        assertEquals(listOf("show", "dispatch1", "show", "dispatch2"), events)
    }

    @Test
    fun preDispatchDelayUsesTheCoordinatorSchedulerAndRetainsTheSerialSlot() {
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        val scheduler = FakeTaskScheduler()
        val coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
            dispatcher = dispatcher,
            visualizer = FakeVisualizer(events),
            scheduler = scheduler
        )
        var result: GestureExecutionResult? = null

        assertEquals(
            GestureSubmission.ACCEPTED,
            coordinator.executeApproved(validSwipe(id = "delayed-dispatch", preDispatchDelayMs = 350L)) { result = it }
        )
        assertEquals(listOf("show"), events)
        assertEquals(1, scheduler.pendingCount)
        assertEquals(GestureSubmission.ACCEPTED,
            coordinator.executeApproved(validSwipe(id = "queued-behind-delay"), {}))
        assertEquals(listOf("show"), events)

        scheduler.runNext()
        assertEquals(listOf("show", "dispatch"), events)
        dispatcher.callbacks.first().onResult(GestureCompletion.COMPLETED)
        assertEquals(GestureExecutionStatus.COMPLETED, result?.status)
        assertEquals(2, dispatcher.callbacks.size)
    }


    @Test
    fun dispatchTimestampIsReportedAfterPreDispatchDelayAtThePlatformBoundary() {
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        val scheduler = FakeTaskScheduler()
        var uptimeNow = 1_000L
        val coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
            dispatcher = dispatcher,
            visualizer = FakeVisualizer(events),
            scheduler = scheduler,
            uptimeClockMillis = { uptimeNow }
        )
        val listener = object : com.freedom.core.accessibility.gesture.GestureExecutionListener {
            override fun onDispatched(commandId: String, dispatchedAtUptimeMs: Long) {
                events += "dispatched:$commandId:$dispatchedAtUptimeMs"
            }

            override fun onResult(result: GestureExecutionResult) = Unit
        }

        assertEquals(
            GestureSubmission.ACCEPTED,
            coordinator.executeApproved(
                validSwipe(id = "dispatch-time-origin", preDispatchDelayMs = 479L), listener
            )
        )
        assertEquals(listOf("show"), events)
        uptimeNow = 1_479L
        scheduler.runNext()

        assertEquals(
            listOf("show", "dispatch", "dispatched:dispatch-time-origin:1479"),
            events
        )
    }

    @Test
    fun cancellationBeforeDelayedDispatchCancelsTheScheduledTask() {
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        val scheduler = FakeTaskScheduler()
        val visualizer = FakeVisualizer(events)
        val coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
            dispatcher = dispatcher,
            visualizer = visualizer,
            scheduler = scheduler
        )
        var result: GestureExecutionResult? = null

        assertEquals(GestureSubmission.ACCEPTED,
            coordinator.executeApproved(validSwipe(id = "cancel-delay", preDispatchDelayMs = 500L)) { result = it })
        assertTrue(coordinator.cancelActive("cancel-delay", "test_cancel"))
        scheduler.runAll()

        assertEquals(emptyList<GestureResultListener>(), dispatcher.callbacks)
        assertEquals(GestureExecutionStatus.CANCELLED, result?.status)
        assertEquals("cancelled", visualizer.lastTerminalState)
        assertEquals(0, scheduler.pendingCount)
    }


    @Test
    fun outOfDisplayCoordinatesAreRejectedBeforeVisualizationOrDispatch() {
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        val visualizer = FakeVisualizer(events)
        val coordinator = coordinator(dispatcher, visualizer)
        val invalid = validSwipe(xEnd = 1_200f)
        val submission = coordinator.executeApproved(invalid, {})

        assertNotDispatched(submission)
        assertTrue(events.isEmpty())
    }

    @Test
    fun linearSwipeIsRejectedBeforeVisualizationOrDispatch() {
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        val visualizer = FakeVisualizer(events)
        val coordinator = coordinator(dispatcher, visualizer)
        val linear = GestureCommand(
            id = "linear-swipe",
            kind = GestureKind.SWIPE,
            gesture = GestureSpec(
                commands = listOf(
                    GesturePathCommand.MoveTo(GesturePoint(300f, 1_800f)),
                    GesturePathCommand.LineTo(GesturePoint(900f, 500f))
                ),
                durationMs = 420L
            ),
            validationRegion = GestureCoordinateRegion(0f, 0f, 1_079f, 2_399f),
            executionContext = gestureContext(),
            description = "linear swipe must be rejected"
        )

        assertNotDispatched(coordinator.executeApproved(linear, {}))
        assertTrue(events.isEmpty())
    }

    @Test
    fun collinearCubicSwipeIsRejectedAsAdegenerateStraightLine() {
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        val visualizer = FakeVisualizer(events)
        val coordinator = coordinator(dispatcher, visualizer)
        val degenerate = GestureCommand(
            id = "collinear-cubic-swipe",
            kind = GestureKind.SWIPE,
            gesture = GestureSpec(
                commands = listOf(
                    GesturePathCommand.MoveTo(GesturePoint(300f, 1_800f)),
                    GesturePathCommand.CubicTo(
                        control1 = GesturePoint(500f, 1_400f),
                        control2 = GesturePoint(700f, 1_000f),
                        end = GesturePoint(900f, 600f)
                    )
                ),
                durationMs = 420L
            ),
            validationRegion = GestureCoordinateRegion(0f, 0f, 1_079f, 2_399f),
            executionContext = gestureContext(),
            description = "collinear cubic must be rejected"
        )

        assertNotDispatched(coordinator.executeApproved(degenerate, {}))
        assertTrue(events.isEmpty())
    }

    @Test
    fun dragWithoutBezierSegmentIsRejected() {
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        val visualizer = FakeVisualizer(events)
        val coordinator = coordinator(dispatcher, visualizer)
        val drag = GestureCommand(
            id = "drag-without-bezier",
            kind = GestureKind.DRAG,
            gesture = GestureSpec(
                commands = listOf(GesturePathCommand.MoveTo(GesturePoint(300f, 1_800f))),
                durationMs = 420L
            ),
            validationRegion = GestureCoordinateRegion(0f, 0f, 1_079f, 2_399f),
            executionContext = gestureContext(),
            description = "drag must contain a Bezier segment"
        )

        assertNotDispatched(coordinator.executeApproved(drag, {}))
        assertTrue(events.isEmpty())
    }





    @Test
    fun delayedOldGestureCallbackAfterTaskHandoffCannotReclaimUiOrSkipSerialDrain() {
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val generation = 51L
        val page = 8L
        val oldLease = requireNotNull(tasks.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", generation))
        val gate = UiWriteAuthorization(tasks, { generation }, { RunMode.AI_REPLY })
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        val coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
            dispatcher = dispatcher,
            visualizer = FakeVisualizer(events),
            currentRunGeneration = { generation },
            currentPageGeneration = { page },
            taskCoordinator = tasks
        )
        val results = mutableMapOf<String, GestureExecutionResult>()
        assertEquals(
            GestureSubmission.ACCEPTED,
            coordinator.executeApproved(validSwipe(
                id = "old-platform", runGeneration = generation,
                windowGeneration = page, taskLease = oldLease
            )) { results[it.commandId] = it }
        )
        val latePlatformCallback = requireNotNull(dispatcher.callback)
        assertEquals(
            GestureSubmission.ACCEPTED,
            coordinator.executeApproved(validSwipe(
                id = "old-queued", runGeneration = generation,
                windowGeneration = page, taskLease = oldLease
            )) { results[it.commandId] = it }
        )

        val newLease = requireNotNull(
            tasks.transfer(oldLease, "AI_REPLY_RECEIVED_GREETINGS")
        )
        assertFalse(tasks.isCurrent(oldLease))
        assertFalse(gate.permits(UiWriteScope.AI_COMPOSER))
        assertTrue(gate.permits(UiWriteScope.AUTONOMOUS_GESTURE))
        assertEquals(
            GestureSubmission.ACCEPTED,
            coordinator.executeApproved(validSwipe(
                id = "new-task", runGeneration = generation,
                windowGeneration = page, taskLease = newLease
            )) { results[it.commandId] = it }
        )
        // The old Android stroke still owns the platform slot despite lease transfer.
        assertEquals(1, dispatcher.callbacks.size)
        assertEquals(listOf("show", "dispatch"), events)

        latePlatformCallback.onResult(GestureCompletion.COMPLETED)
        assertEquals(GestureExecutionStatus.CANCELLED, results["old-platform"]?.status)
        assertDeferredNotDispatched(results["old-queued"])
        assertTrue(results["old-queued"]?.reason.orEmpty().contains("task_lease_changed"))
        assertEquals(2, dispatcher.callbacks.size)
        assertEquals(listOf("show", "dispatch", "show", "dispatch"), events)
        dispatcher.callbacks[1].onResult(GestureCompletion.COMPLETED)
        assertEquals(GestureExecutionStatus.COMPLETED, results["new-task"]?.status)

        // Duplicate or delayed callbacks from the former owner cannot reopen a slot.
        val delivered = results.toMap()
        latePlatformCallback.onResult(GestureCompletion.COMPLETED)
        assertEquals(2, dispatcher.callbacks.size)
        assertEquals(delivered, results)
        assertNull(tasks.withCurrentLease(oldLease) { "stale-write" })
        assertTrue(tasks.isCurrent(newLease))
    }

    @Test
    fun unknownHoldDuringPredispatchDelayRejectsStaleCommandBeforeNewRunCanWrite() {
        var generation = 61L
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val oldLease = requireNotNull(tasks.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", generation))
        val gate = UiWriteAuthorization(tasks, { generation }, { RunMode.AI_REPLY })
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        val scheduler = FakeTaskScheduler()
        val coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
            dispatcher = dispatcher,
            visualizer = FakeVisualizer(events),
            scheduler = scheduler,
            currentRunGeneration = { generation },
            taskCoordinator = tasks
        )
        var oldResult: GestureExecutionResult? = null
        assertEquals(
            GestureSubmission.ACCEPTED,
            coordinator.executeApproved(validSwipe(
                id = "unknown-pending",
                runGeneration = generation, taskLease = oldLease, preDispatchDelayMs = 350L
            )) { oldResult = it }
        )
        assertEquals(1, scheduler.pendingCount)
        assertTrue(tasks.release(oldLease))
        assertNull(gate.withAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE) { "unsafe" })

        // The timer callback is still scheduled, but no old lease may reach Android.
        scheduler.runNext()
        assertEquals(0, dispatcher.callbacks.size)
        assertDeferredNotDispatched(oldResult)
        assertTrue(oldResult?.reason.orEmpty().contains("task_lease_changed"))
        assertEquals(0, scheduler.pendingCount)

        generation = 62L
        tasks.advanceRunGeneration(generation)
        assertNull(gate.withAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE) { "unsafe" })
        val freshLease = requireNotNull(tasks.tryAcquire("AI_REPLY_PRIVATE_MESSAGES", generation))
        assertTrue(gate.permits(UiWriteScope.AUTONOMOUS_GESTURE))
        var freshResult: GestureExecutionResult? = null
        assertEquals(
            GestureSubmission.ACCEPTED,
            coordinator.executeApproved(validSwipe(
                id = "fresh-run", runGeneration = generation, taskLease = freshLease
            )) { freshResult = it }
        )
        assertEquals(1, dispatcher.callbacks.size)
        dispatcher.callbacks.single().onResult(GestureCompletion.COMPLETED)
        assertEquals(GestureExecutionStatus.COMPLETED, freshResult?.status)
        assertFalse(tasks.isCurrent(oldLease))
    }




    @Test
    fun queuedCommandIsRevalidatedWhenItReachesTheHead() {
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        val visualizer = FakeVisualizer(events)
        var runGeneration = 0L
        val coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
            dispatcher = dispatcher,
            visualizer = visualizer,
            currentRunGeneration = { runGeneration }
        )
        var queuedResult: GestureExecutionResult? = null

        assertEquals(GestureSubmission.ACCEPTED, coordinator.executeApproved(validSwipe(id = "run-active"), {}))
        assertEquals(
            GestureSubmission.ACCEPTED,
            coordinator.executeApproved(validSwipe(id = "run-stale")) { queuedResult = it }
        )
        runGeneration = 1L
        dispatcher.callbacks[0].onResult(GestureCompletion.COMPLETED)

        assertDeferredNotDispatched(queuedResult)
        assertTrue(queuedResult?.reason.orEmpty().contains("run_generation_changed"))
        assertEquals(1, dispatcher.callbacks.size)
        assertEquals(listOf("run-active"), visualizer.shownCommandIds)
    }



    @Test
    fun userPreemptionDefersBusinessCancellationUntilPlatformSettles() {
        val diagnostics = mutableListOf<String>()
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        val visualizer = FakeVisualizer(events)
        val coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
            dispatcher = dispatcher,
            visualizer = visualizer,
            onDiagnostic = diagnostics::add
        )
        var terminal: GestureExecutionResult? = null

        assertEquals(
            GestureSubmission.ACCEPTED,
            coordinator.executeApproved(validSwipe(id = "manual-preempt")) { terminal = it }
        )
        assertTrue(coordinator.cancelActive("manual-preempt", "manual_click"))
        assertEquals(null, terminal)
        assertEquals(null, visualizer.lastTerminalState)

        // Do not dispatch a new command while Android may still be running the old stroke.
        // The request is admitted to FIFO, but remains undispatched until the old callback drains.
        assertEquals(GestureSubmission.ACCEPTED, coordinator.executeApproved(validSwipe(id = "too-early"), {}))
        assertEquals(1, dispatcher.callbacks.size)
        dispatcher.callback?.onResult(GestureCompletion.CANCELLED)
        assertEquals(GestureExecutionStatus.CANCELLED, terminal?.status)
        assertEquals("cancelled", visualizer.lastTerminalState)
        assertEquals(2, dispatcher.callbacks.size)
        dispatcher.callback?.onResult(GestureCompletion.COMPLETED)
        assertTrue(diagnostics.any { it.contains("已登记取消请求") && it.contains("manual-preempt") })
        assertTrue(diagnostics.any {
            it.contains("platformResult=CANCELLED") && it.contains("businessResult=CANCELLED") &&
                it.contains("manual-preempt")
        })
    }



    @Test
    fun expectedNavigationPageTransitionPreservesPlatformCompletionSignal() {
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        var pageGeneration = 21L
        val coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
            dispatcher = dispatcher,
            visualizer = FakeVisualizer(events),
            currentPageGeneration = { pageGeneration }
        )
        val navigationTap = GestureCommand(
            id = "navigation-entry-tap",
            kind = GestureKind.TAP,
            gesture = GestureSpec(
                commands = listOf(GesturePathCommand.MoveTo(GesturePoint(300f, 1_800f))),
                durationMs = 120L,
                feedbackIntent = GestureFeedbackIntent.NAVIGATION_ENTRY
            ),
            validationRegion = GestureCoordinateRegion(0f, 0f, 1_079f, 2_399f),
            executionContext = gestureContext(windowGeneration = 21L)
        )
        var result: GestureExecutionResult? = null

        assertEquals(GestureSubmission.ACCEPTED, coordinator.executeApproved(navigationTap) { result = it })
        val platformCallback = dispatcher.callback
        pageGeneration = 22L
        coordinator.onPageTransition(22L, "expected_navigation_transition")
        assertEquals(null, result)
        assertEquals(
            GestureSubmission.ACCEPTED,
            coordinator.executeApproved(validSwipe(id = "must-wait-for-navigation-callback", windowGeneration = 22L), {})
        )

        platformCallback?.onResult(GestureCompletion.COMPLETED)
        assertEquals(GestureExecutionStatus.COMPLETED, result?.status)
        assertEquals(2, dispatcher.callbacks.size)
        dispatcher.callback?.onResult(GestureCompletion.COMPLETED)
    }

    @Test
    fun pageTransitionDuringVisualizationPreventsDispatchOfStaleCommand() {
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        var pageGeneration = 4L
        lateinit var coordinator: GestureExecutionCoordinator
        val visualizer = object : GestureVisualizationPort {
            override fun show(command: GestureCommand): Boolean {
                events += "show"
                pageGeneration = 5L
                coordinator.onPageTransition(5L, "page_changed_during_visualization")
                return true
            }

            override fun onCompleted(command: GestureCommand) = Unit
            override fun onCancelled(command: GestureCommand) { events += "cancelled" }
            override fun onRejected(command: GestureCommand, reason: String) = Unit
            override fun onFailed(command: GestureCommand, reason: String) = Unit
            override fun clear() = Unit
        }
        coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
            dispatcher = dispatcher,
            visualizer = visualizer,
            currentPageGeneration = { pageGeneration }
        )
        var result: GestureExecutionResult? = null

        assertEquals(
            GestureSubmission.REJECTED,
            coordinator.executeApproved(validSwipe(id = "stale-before-dispatch", windowGeneration = 4L)) { result = it }
        )
        assertEquals(listOf("show", "cancelled"), events)
        assertEquals(GestureExecutionStatus.CANCELLED, result?.status)
        assertEquals(
            com.freedom.core.accessibility.api.ActionDispatchFact.NOT_DISPATCHED,
            result?.dispatchFact
        )
    }

    @Test
    fun listenerCanSubmitNextGestureAfterPlatformTerminalCallback() {
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        val visualizer = FakeVisualizer(events)
        val coordinator = coordinator(dispatcher, visualizer)
        var nextSubmission: GestureSubmission? = null

        assertEquals(
            GestureSubmission.ACCEPTED,
            coordinator.executeApproved(validSwipe(id = "first")) {
                nextSubmission = coordinator.executeApproved(validSwipe(id = "submitted-from-listener"), {})
            }
        )
        dispatcher.callback?.onResult(GestureCompletion.COMPLETED)

        assertEquals(GestureSubmission.ACCEPTED, nextSubmission)
        assertTrue(events.takeLast(2).containsAll(listOf("show", "dispatch")))
    }

    @Test
    fun cancellationRequestWaitsForPlatformCompletedCallbackAndReportsBothResults() {
        val diagnostics = mutableListOf<String>()
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        val visualizer = FakeVisualizer(events)
        val coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
            dispatcher = dispatcher,
            visualizer = visualizer,
            onDiagnostic = diagnostics::add
        )
        var terminal: GestureExecutionResult? = null

        assertEquals(
            GestureSubmission.ACCEPTED,
            coordinator.executeApproved(validSwipe(id = "platform-completes-after-takeover")) { terminal = it }
        )
        assertTrue(coordinator.cancelActive("platform-completes-after-takeover", "manual_touch"))
        assertEquals(null, terminal)
        assertEquals(null, visualizer.lastTerminalState)
        dispatcher.callback?.onResult(GestureCompletion.COMPLETED)

        assertEquals(GestureExecutionStatus.CANCELLED, terminal?.status)
        assertTrue(terminal?.reason.orEmpty().contains("platform_result=COMPLETED"))
        assertTrue(diagnostics.any {
            it.contains("platformResult=COMPLETED") && it.contains("businessResult=CANCELLED")
        })
    }

    @Test
    fun cancellationDuringVisualizationWaitsForShowToReturnBeforeStartingNextQueuedGesture() {
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        lateinit var coordinator: GestureExecutionCoordinator
        val visualizer = object : GestureVisualizationPort {
            override fun show(command: GestureCommand): Boolean {
                events += "show-start:${command.id}"
                if (command.id == "visual-first") {
                    assertEquals(
                        GestureSubmission.ACCEPTED,
                        coordinator.executeApproved(validSwipe(id = "visual-second")) {}
                    )
                    assertTrue(coordinator.cancelActive("visual-first", "manual_touch_during_visualization"))
                }
                events += "show-end:${command.id}"
                return true
            }

            override fun onCompleted(command: GestureCommand) { events += "completed:${command.id}" }
            override fun onCancelled(command: GestureCommand) { events += "cancelled:${command.id}" }
            override fun onRejected(command: GestureCommand, reason: String) { events += "rejected:${command.id}" }
            override fun onFailed(command: GestureCommand, reason: String) { events += "failed:${command.id}" }
            override fun clear() = Unit
        }
        coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
            dispatcher = dispatcher,
            visualizer = visualizer
        )
        var firstResult: GestureExecutionResult? = null

        assertEquals(
            GestureSubmission.REJECTED,
            coordinator.executeApproved(validSwipe(id = "visual-first")) { firstResult = it }
        )

        assertEquals(GestureExecutionStatus.CANCELLED, firstResult?.status)
        assertEquals(
            listOf(
                "show-start:visual-first",
                "show-end:visual-first",
                "cancelled:visual-first",
                "show-start:visual-second",
                "show-end:visual-second",
                "dispatch"
            ),
            events
        )
        assertEquals(1, dispatcher.callbacks.size)
        dispatcher.callback?.onResult(GestureCompletion.COMPLETED)
        assertEquals("completed:visual-second", events.last())
    }

    @Test
    fun preemptionDuringVisualizationPreventsPlatformDispatch() {
        val diagnostics = mutableListOf<String>()
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        lateinit var coordinator: GestureExecutionCoordinator
        val visualizer = object : GestureVisualizationPort {
            override fun show(command: GestureCommand): Boolean {
                events += "show"
                assertTrue(coordinator.cancelActive(command.id, "manual_touch_before_dispatch"))
                return true
            }

            override fun onCompleted(command: GestureCommand) = Unit
            override fun onCancelled(command: GestureCommand) { events += "cancelled" }
            override fun onRejected(command: GestureCommand, reason: String) = Unit
            override fun onFailed(command: GestureCommand, reason: String) = Unit
            override fun clear() = Unit
        }
        coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
            dispatcher = dispatcher,
            visualizer = visualizer,
            onDiagnostic = diagnostics::add
        )
        var terminal: GestureExecutionResult? = null

        val submission = coordinator.executeApproved(validSwipe(id = "cancel-before-dispatch")) {
            terminal = it
        }

        assertEquals(GestureSubmission.REJECTED, submission)
        assertEquals(listOf("show", "cancelled"), events)
        assertEquals(GestureExecutionStatus.CANCELLED, terminal?.status)
        assertTrue(diagnostics.any { it.contains("等待当前可视化调用返回后再释放 FIFO 槽") })
    }

    @Test
    fun runGenerationChangeDuringVisualizationPreventsDispatchOfOldRunCommand() {
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        var runGeneration = 9L
        val visualizer = object : GestureVisualizationPort {
            override fun show(command: GestureCommand): Boolean {
                events += "show"
                runGeneration++
                return true
            }

            override fun onCompleted(command: GestureCommand) = Unit
            override fun onCancelled(command: GestureCommand) { events += "cancelled" }
            override fun onRejected(command: GestureCommand, reason: String) = Unit
            override fun onFailed(command: GestureCommand, reason: String) = Unit
            override fun clear() = Unit
        }
        val coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
            dispatcher = dispatcher,
            visualizer = visualizer,
            currentRunGeneration = { runGeneration }
        )
        var result: GestureExecutionResult? = null

        assertEquals(
            GestureSubmission.REJECTED,
            coordinator.executeApproved(validSwipe(id = "stale-run", runGeneration = 9L)) { result = it }
        )
        assertEquals(listOf("show", "cancelled"), events)
        assertEquals(GestureExecutionStatus.CANCELLED, result?.status)
        assertTrue(result?.reason.orEmpty().contains("run_generation_changed"))
    }



    @Test
    fun cancellationIsReportedWithCommandIdentityAndTerminalStatus() {
        val diagnostics = mutableListOf<String>()
        val events = mutableListOf<String>()
        val dispatcher = FakeDispatcher(events)
        val coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(widthPixels = 1_080, heightPixels = 2_400, density = 3f) },
            dispatcher = dispatcher,
            visualizer = FakeVisualizer(events),
            onDiagnostic = diagnostics::add
        )

        assertEquals(GestureSubmission.ACCEPTED, coordinator.executeApproved(validSwipe(id = "cancel-me"), {}))
        dispatcher.callback?.onResult(GestureCompletion.CANCELLED)

        assertTrue(diagnostics.any { it.contains("手势已预留") && it.contains("cancel-me") })
        assertTrue(diagnostics.any { it.contains("手势结束") && it.contains("cancel-me") && it.contains("CANCELLED") })
    }

    private fun GestureExecutionCoordinator.executeApproved(
        command: GestureCommand,
        listener: com.freedom.core.accessibility.gesture.GestureExecutionListener
    ): GestureSubmission = execute(ApprovedGestureCommand.issueAfterValidation(command), listener)

    private fun coordinator(
        dispatcher: FakeDispatcher,
        visualizer: FakeVisualizer
    ) = GestureExecutionCoordinator(
        displayMetrics = { DisplayMetricsSnapshot(widthPixels = 1_080, heightPixels = 2_400, density = 3f) },
        dispatcher = dispatcher,
        visualizer = visualizer
    )

    private fun gestureContext(
        runGeneration: Long = 0L,
        windowGeneration: Long = 0L,
        taskLease: TaskLease? = null
    ) = GestureExecutionContext(
        runGeneration = runGeneration,
        targetWindow = WindowRef("com.immomo.momo", "FeedActivity", windowGeneration, 13),
        coordinateContext = DisplayMetricsSnapshot(1_080, 2_400, 3f).toGestureCoordinateContext(),
        taskLease = taskLease
    )

    private fun validSwipe(
        id: String = "swipe-1",
        xEnd: Float = 900f,
        runGeneration: Long = 0L,
        windowGeneration: Long = 0L,
        preDispatchDelayMs: Long = 0L,
        taskLease: TaskLease? = null
    ): GestureCommand {
        val plan = checkNotNull(
            GestureGeometryPolicy.createVerticalSwipe(
                bounds = com.freedom.core.accessibility.api.ScreenRect(0, 0, 1_080, 2_400),
                direction = GestureGeometryPolicy.VerticalSwipeDirection.UP,
                random = Random(42),
                durationMs = 420L
            )
        )
        val strokes = plan.strokes.toMutableList()
        if (xEnd != 900f) {
            val finalStroke = strokes.last()
            val commands = finalStroke.commands.toMutableList()
            val lastIndex = commands.lastIndex
            val last = commands[lastIndex] as GesturePathCommand.CubicTo
            commands[lastIndex] = last.copy(end = last.end.copy(x = xEnd))
            strokes[strokes.lastIndex] = finalStroke.copy(commands = commands)
        }
        val primary = strokes.first()
        return GestureCommand(
            id = id,
            kind = GestureKind.SWIPE,
            gesture = GestureSpec(
                commands = primary.commands,
                durationMs = primary.durationMs,
                startDelayMs = primary.startDelayMs,
                willContinue = primary.willContinue,
                additionalStrokes = strokes.drop(1)
            ),
            validationRegion = checkNotNull(GestureGeometryPolicy.validationRegion(plan.safeBounds)),
            executionContext = gestureContext(runGeneration, windowGeneration, taskLease),
            description = "test swipe",
            preDispatchDelayMs = preDispatchDelayMs
        )
    }



}

class GesturePolicyManagerTest {
    private val context = GestureExecutionContext(
        runGeneration = 8L,
        targetWindow = WindowRef("com.example.target", "MainActivity", 8L, 3),
        coordinateContext = GestureCoordinateContext(0, 1080, 1920, 3f, 0)
    )

    private val feedRequest = GestureIntentRequest(
        id = "feed-policy-test",
        intent = GestureIntent.FeedSwipe(ScreenRect(80, 120, 1000, 1800), 620L),
        description = "policy manager test",
        executionContext = context
    )

    @Test
    fun feedSwipeSelectsCompatibleAlgorithmPerRequest() {
        val manager = GesturePolicyManager(
            settingsProvider = GesturePolicySettingsProvider {
                FeedSwipePolicySettings(
                    curveOffsetRatio = 0.012f,
                    microPerturbationFrequencyHz = 4.5f,
                    microPerturbationEnabled = true
                )
            },
            random = Random(42)
        )

        val selected = (0 until 64).mapNotNull { manager.select(feedRequest)?.algorithmId }.toSet()

        assertTrue(selected.contains(GestureAlgorithmId.FEED_CUBIC_BEZIER))
        assertTrue(selected.contains(GestureAlgorithmId.FEED_CUBIC_BEZIER_WITH_MICRO_PERTURBATION))
    }

    @Test
    fun disabledMicroPerturbationOnlyAllowsBaseBezierAlgorithm() {
        val manager = GesturePolicyManager(
            settingsProvider = GesturePolicySettingsProvider {
                FeedSwipePolicySettings(
                    curveOffsetRatio = 0.012f,
                    microPerturbationFrequencyHz = 4.5f,
                    microPerturbationEnabled = false
                )
            },
            random = Random(123)
        )

        repeat(32) {
            assertEquals(
                GestureAlgorithmId.FEED_CUBIC_BEZIER,
                manager.select(feedRequest)?.algorithmId
            )
        }
    }

    @Test
    fun invalidRuntimePolicySettingsRejectFeedSwipe() {
        val manager = GesturePolicyManager(
            settingsProvider = GesturePolicySettingsProvider {
                FeedSwipePolicySettings(
                    curveOffsetRatio = Float.NaN,
                    microPerturbationFrequencyHz = 4.5f
                )
            },
            random = Random(1)
        )

        assertNull(manager.select(feedRequest))
    }


    @Test
    fun curveOffsetMustNotExceedItsConfiguredMaximum() {
        val manager = GesturePolicyManager(
            settingsProvider = GesturePolicySettingsProvider {
                FeedSwipePolicySettings(
                    curveOffsetRatio = 0.03f,
                    maxCurveOffsetRatio = 0.02f,
                    microPerturbationFrequencyHz = 4.5f
                )
            },
            random = Random(9)
        )

        assertNull(manager.select(feedRequest))
    }

    @Test
    fun feedSwipeSettingsAreReloadedForEveryRequest() {
        var reads = 0
        val manager = GesturePolicyManager(
            settingsProvider = GesturePolicySettingsProvider {
                reads++
                FeedSwipePolicySettings(
                    curveOffsetRatio = if (reads == 1) 0.012f else 0.02f,
                    microPerturbationFrequencyHz = 4.5f,
                    microPerturbationEnabled = false
                )
            },
            random = Random(10)
        )

        val first = manager.select(feedRequest)
        val second = manager.select(feedRequest)

        assertEquals(2, reads)
        assertEquals(0.012f, first?.feedSwipeSettings?.curveOffsetRatio)
        assertEquals(0.02f, second?.feedSwipeSettings?.curveOffsetRatio)
    }


    @Test
    fun frequencyAboveTheSupportedPolicyRangeIsRejected() {
        val manager = GesturePolicyManager(
            settingsProvider = GesturePolicySettingsProvider {
                FeedSwipePolicySettings(
                    curveOffsetRatio = 0.012f,
                    microPerturbationFrequencyHz = 10.1f
                )
            },
            random = Random(11)
        )

        assertNull(manager.select(feedRequest))
    }

    @Test
    fun settingsProviderFailureRejectsFeedSwipeWithoutFallback() {
        val manager = GesturePolicyManager(
            settingsProvider = GesturePolicySettingsProvider {
                error("settings unavailable")
            },
            random = Random(12)
        )

        assertNull(manager.select(feedRequest))
    }

    @Test
    fun motionModeIsSelectedPerRequestWhenMultipleProfilesAreConfigured() {
        val vertical = feedRequest.copy(intent = GestureIntent.VerticalSwipe(
            viewport = ScreenRect(80, 120, 1000, 1800),
            direction = VerticalSwipeDirection.UP,
            durationMs = 620L
        ))
        val manager = GesturePolicyManager(
            settingsProvider = object : GesturePolicySettingsProvider {
                override fun loadFeedSwipeSettings() = FeedSwipePolicySettings(0.012f, 5f)
                override fun loadDynamicsSettings() = GestureDynamicsSettings(
                    motionModeCandidates = listOf(
                        GestureMotionMode.DURATION_DRIVEN,
                        GestureMotionMode.KINEMATIC_LIMITED
                    ),
                    accelerationPxPerSecondSquared = 20_000f,
                    decelerationPxPerSecondSquared = 20_000f
                )
            },
            random = Random(901)
        )

        val modes = (0 until 64).mapNotNull { manager.select(vertical)?.motion?.mode }.toSet()
        assertEquals(setOf(GestureMotionMode.DURATION_DRIVEN, GestureMotionMode.KINEMATIC_LIMITED), modes)
    }

    @Test
    fun calibrationSwipeRetainsDeterministicProfileWithoutPauseOrDispatchDelay() {
        val calibration = feedRequest.copy(intent = GestureIntent.CalibrationSwipe(
            region = ScreenRect(80, 120, 1000, 1800),
            durationMs = 700L
        ))
        val manager = GesturePolicyManager(
            settingsProvider = object : GesturePolicySettingsProvider {
                override fun loadFeedSwipeSettings() = FeedSwipePolicySettings(0.012f, 5f)
                override fun loadDynamicsSettings() = GestureDynamicsSettings(
                    trajectoryCandidates = GestureTrajectoryKind.entries,
                    velocityCurveCandidates = com.freedom.core.accessibility.gesture.GestureVelocityCurve.entries,
                    motionModeCandidates = listOf(GestureMotionMode.KINEMATIC_LIMITED),
                    pause = com.freedom.core.accessibility.gesture.GesturePauseProfile(
                        enabled = true, probability = 1f, progress = 0.4f, durationMs = 80L
                    ),
                    preDispatchDelay = com.freedom.core.accessibility.gesture.GesturePreDispatchDelayProfile(
                        enabled = true, medianMs = 400.0, sigma = 0.0, minimumMs = 150L, maximumMs = 1_200L
                    )
                )
            },
            random = Random(25)
        )
        val decision = manager.select(calibration)
        assertEquals(GestureTrajectoryKind.FIXED_CUBIC_BEZIER, decision?.trajectory)
        assertEquals(GestureMotionMode.DURATION_DRIVEN, decision?.motion?.mode)
        assertEquals(com.freedom.core.accessibility.gesture.GestureVelocityCurve.COSINE_EASE_IN_OUT, decision?.velocityCurve)
        assertEquals(false, decision?.pause?.enabled)
        assertEquals(0L, decision?.preDispatchDelayMs)
    }

    @Test
    fun durationDrivenVelocityCurveIsSelectedPerRequest() {
        val vertical = feedRequest.copy(intent = GestureIntent.VerticalSwipe(
            viewport = ScreenRect(80, 120, 1000, 1800),
            direction = VerticalSwipeDirection.UP,
            durationMs = 620L
        ))
        val manager = GesturePolicyManager(
            settingsProvider = object : GesturePolicySettingsProvider {
                override fun loadFeedSwipeSettings() = FeedSwipePolicySettings(0.012f, 5f)
                override fun loadDynamicsSettings() = GestureDynamicsSettings(
                    velocityCurveCandidates = com.freedom.core.accessibility.gesture.GestureVelocityCurve.entries
                )
            },
            random = Random(902)
        )
        val selected = (0 until 64).mapNotNull { manager.select(vertical)?.velocityCurve }.toSet()
        assertEquals(com.freedom.core.accessibility.gesture.GestureVelocityCurve.entries.toSet(), selected)
    }

    @Test
    fun tapUsesTheConfiguredBoundedPreDispatchDelayAndDefaultRemainsImmediate() {
        val tap = feedRequest.copy(intent = GestureIntent.Tap(
            preferredBounds = ScreenRect(100, 100, 300, 300),
            targetBounds = ScreenRect(80, 80, 320, 320),
            durationMs = 90L
        ))
        val delayedManager = GesturePolicyManager(
            settingsProvider = object : GesturePolicySettingsProvider {
                override fun loadFeedSwipeSettings() = FeedSwipePolicySettings(0.012f, 5f)
                override fun loadDynamicsSettings() = GestureDynamicsSettings(
                    preDispatchDelay = com.freedom.core.accessibility.gesture.GesturePreDispatchDelayProfile(
                        enabled = true, medianMs = 400.0, sigma = 0.0, minimumMs = 150L, maximumMs = 1_200L
                    )
                )
            },
            random = Random(23)
        )
        val defaultManager = GesturePolicyManager(DefaultGesturePolicySettingsProvider, Random(24))

        assertEquals(400L, delayedManager.select(tap)?.preDispatchDelayMs)
        assertEquals(0L, defaultManager.select(tap)?.preDispatchDelayMs)
    }

    @Test
    fun policyManagerMapsNonFeedGestureKindsToCompatibleAlgorithms() {
        val manager = GesturePolicyManager(DefaultGesturePolicySettingsProvider, Random(7))
        val tap = feedRequest.copy(intent = GestureIntent.Tap(
            preferredBounds = ScreenRect(100, 100, 300, 300),
            targetBounds = ScreenRect(80, 80, 320, 320),
            durationMs = 90L
        ))
        val vertical = feedRequest.copy(intent = GestureIntent.VerticalSwipe(
            viewport = ScreenRect(80, 120, 1000, 1800),
            direction = VerticalSwipeDirection.UP,
            durationMs = 520L
        ))
        val calibration = feedRequest.copy(intent = GestureIntent.CalibrationSwipe(
            region = ScreenRect(80, 120, 1000, 1800),
            durationMs = 700L
        ))

        assertEquals(GestureAlgorithmId.SAFE_UNIFORM_TAP, manager.select(tap)?.algorithmId)
        assertEquals(GestureAlgorithmId.VERTICAL_CUBIC_BEZIER, manager.select(vertical)?.algorithmId)
        assertEquals(GestureAlgorithmId.CALIBRATION_CUBIC_BEZIER, manager.select(calibration)?.algorithmId)
        assertNotNull(manager.select(feedRequest))
    }
}

class GesturePolicyPipelineTest {
    private val displayMetrics = { DisplayMetricsSnapshot(1080, 1920, 3f) }
    private val testWindow = WindowRef("com.immomo.momo", "MainActivity", 4L, 7)
    private val testContext = GestureExecutionContext(
        runGeneration = 4L,
        targetWindow = testWindow,
        coordinateContext = displayMetrics().toGestureCoordinateContext()
    )

    @Test
    fun tapIntentIsCompiledToOneBoundedTapPathBeforeExecution() {
        val executor = RecordingExecutor()
        val pipeline = pipeline(executor)
        val request = GestureIntentRequest(
            id = "tap-1",
            intent = GestureIntent.Tap(
                preferredBounds = ScreenRect(120, 220, 520, 620),
                targetBounds = ScreenRect(100, 200, 540, 640),
                durationMs = 90L
            ),
            description = "test tap",
            executionContext = testContext
        )

        assertEquals(GestureSubmission.ACCEPTED, pipeline.execute(request) {})
        val command = executor.lastCommand
        assertNotNull(command)
        assertNotNull("only the validated pipeline should issue an approval capability", executor.lastApprovedCommand)
        assertEquals(GestureKind.TAP, command?.kind)
        assertEquals(testContext, command?.executionContext)
        val points = command!!.gesture.commands.flatMap { path ->
            when (path) {
                is GesturePathCommand.MoveTo -> listOf(path.point)
                is GesturePathCommand.LineTo -> listOf(path.point)
                is GesturePathCommand.CubicTo -> listOf(path.control1, path.control2, path.end)
            }
        }
        assertEquals(2, points.size)
        assertTrue(points.all { it.x in 180f..459f && it.y in 280f..559f })
        assertTrue(points.all { command.validationRegion.contains(it) })
    }


    @Test
    fun tapAndDoubleTapPreserveTheirFeedbackIntentAcrossGeometryCompilation() {
        val tapExecutor = RecordingExecutor()
        val tapRequest = GestureIntentRequest(
            id = "navigation-tap",
            intent = GestureIntent.Tap(
                preferredBounds = ScreenRect(120, 220, 520, 620),
                targetBounds = ScreenRect(100, 200, 540, 640),
                durationMs = 90L,
                feedbackIntent = GestureFeedbackIntent.NAVIGATION_TAB
            ),
            description = "navigation tap",
            executionContext = testContext
        )
        assertEquals(GestureSubmission.ACCEPTED, pipeline(tapExecutor).execute(tapRequest) {})
        assertEquals(GestureFeedbackIntent.NAVIGATION_TAB, tapExecutor.lastCommand?.gesture?.feedbackIntent)

        val doubleTapExecutor = RecordingExecutor()
        val doubleTapRequest = GestureIntentRequest(
            id = "navigation-double-tap",
            intent = GestureIntent.DoubleTap(
                preferredBounds = ScreenRect(120, 220, 520, 620),
                targetBounds = ScreenRect(100, 200, 540, 640),
                durationMs = 90L,
                intervalMs = 180L,
                feedbackIntent = GestureFeedbackIntent.NAVIGATION_ENTRY
            ),
            description = "navigation double tap",
            executionContext = testContext
        )
        assertEquals(GestureSubmission.ACCEPTED, pipeline(doubleTapExecutor).execute(doubleTapRequest) {})
        assertEquals(GestureFeedbackIntent.NAVIGATION_ENTRY, doubleTapExecutor.lastCommand?.gesture?.feedbackIntent)
    }

    @Test
    fun verticalSwipeIntentIsCompiledToBezierPath() {
        val executor = RecordingExecutor()
        val pipeline = pipeline(executor)
        val request = GestureIntentRequest(
            id = "swipe-1",
            intent = GestureIntent.VerticalSwipe(
                viewport = ScreenRect(80, 100, 1000, 1800),
                direction = com.freedom.core.accessibility.gesture.VerticalSwipeDirection.UP,
                durationMs = 520L
            ),
            description = "test vertical swipe",
            executionContext = testContext
        )

        assertEquals(GestureSubmission.ACCEPTED, pipeline.execute(request) {})
        val command = executor.lastCommand
        assertEquals(GestureKind.SWIPE, command?.kind)
        assertTrue(command!!.gesture.commands.any { it is GesturePathCommand.CubicTo })
        assertEquals(4, command.gesture.additionalStrokes.size)
        assertTrue(command.gesture.willContinue)
        assertTrue(command.gesture.additionalStrokes.dropLast(1).all { it.continuationOfPrevious && it.willContinue })
        assertTrue(command.gesture.additionalStrokes.last().continuationOfPrevious)
        assertFalse(command.gesture.additionalStrokes.last().willContinue)
        val allCommands = listOf(command.gesture.commands) + command.gesture.additionalStrokes.map { it.commands }
        val points = allCommands.flatten().flatMap { path ->
            when (path) {
                is GesturePathCommand.MoveTo -> listOf(path.point)
                is GesturePathCommand.LineTo -> listOf(path.point)
                is GesturePathCommand.CubicTo -> listOf(path.control1, path.control2, path.end)
            }
        }
        assertTrue(points.all(command.validationRegion::contains))
        assertFalse(allCommands.flatten().any { it is GesturePathCommand.LineTo })
    }

    @Test
    fun feedSwipeIntentIsCompiledInsidePipeline() {
        val executor = RecordingExecutor()
        val pipeline = pipeline(executor)
        val request = GestureIntentRequest(
            id = "feed-swipe-1",
            intent = GestureIntent.FeedSwipe(
                viewport = ScreenRect(200, 120, 560, 1850),
                durationMs = 700L
            ),
            description = "test feed swipe",
            executionContext = testContext
        )

        assertEquals(GestureSubmission.ACCEPTED, pipeline.execute(request) {})
        val command = executor.lastCommand
        assertEquals(GestureKind.SWIPE, command?.kind)
        assertTrue(command!!.gesture.commands.any { it is GesturePathCommand.CubicTo })
        assertEquals(4, command.gesture.additionalStrokes.size)
        assertTrue("Feed geometry must use the execution-context density", command.validationRegion.left >= 224f)
        val allCommands = listOf(command.gesture.commands) + command.gesture.additionalStrokes.map { it.commands }
        val points = allCommands.flatten().flatMap { path ->
            when (path) {
                is GesturePathCommand.MoveTo -> listOf(path.point)
                is GesturePathCommand.LineTo -> listOf(path.point)
                is GesturePathCommand.CubicTo -> listOf(path.control1, path.control2, path.end)
            }
        }
        assertTrue(points.all(command.validationRegion::contains))
    }

    @Test
    fun directionalSwipeUsesTheSameRuntimeCompilerAndEnforcesAxisSemantics() {
        val executor = RecordingExecutor()
        val diagnostics = mutableListOf<String>()
        val pipeline = pipeline(executor, diagnostics::add)
        val request = GestureIntentRequest(
            id = "directional-horizontal",
            intent = GestureIntent.DirectionalSwipe(
                viewport = ScreenRect(100, 100, 980, 1_800),
                angleDegrees = 0f,
                durationMs = 620L,
                axis = com.freedom.core.accessibility.gesture.GestureIntentAxis.HORIZONTAL
            ),
            description = "horizontal motion",
            executionContext = testContext
        )
        val submission = pipeline.execute(request) {}
        assertEquals(diagnostics.joinToString("\n"), GestureSubmission.ACCEPTED, submission)
        assertEquals(GestureKind.SWIPE, executor.lastCommand?.kind)

        val invalid = request.copy(
            id = "directional-axis-mismatch",
            intent = (request.intent as GestureIntent.DirectionalSwipe).copy(angleDegrees = 45f)
        )
        assertNotDispatched(pipeline.execute(invalid) {})
    }

    @Test
    fun imagePagingUsesIndependentPolicyAndExistingApprovalForBothDirections() {
        for (direction in com.freedom.core.accessibility.gesture.ImagePagingDirection.values()) {
            val executor = RecordingExecutor()
            val diagnostics = mutableListOf<String>()
            val pipeline = pipeline(executor, diagnostics::add)
            val request = GestureIntentRequest(
                id = "image-paging-${direction.name}",
                intent = GestureIntent.ImagePagingSwipe(ScreenRect(100, 100, 980, 1800), direction),
                description = "one image page",
                executionContext = testContext
            )
            assertEquals(diagnostics.joinToString("\n"), GestureSubmission.ACCEPTED, pipeline.execute(request) {})
            val gesture = requireNotNull(executor.lastCommand).gesture
            assertNotNull(executor.lastApprovedCommand)
            assertEquals(1, executor.executeCount)
            assertEquals(2, gesture.additionalStrokes.size)
            assertTrue(gesture.willContinue)
            assertTrue(gesture.additionalStrokes.all { it.continuationOfPrevious })
            assertFalse(gesture.additionalStrokes.last().willContinue)
            val start = (gesture.commands.first() as GesturePathCommand.MoveTo).point
            val end = (gesture.additionalStrokes.last().commands.last() as GesturePathCommand.CubicTo).end
            val displacement = if (direction.name == "RIGHT") end.x - start.x else start.x - end.x
            assertTrue(displacement >= 260f)
            val region = requireNotNull(executor.lastCommand).validationRegion
            assertTrue(displacement >= (region.right - region.left) * 0.80f)
            assertTrue(gesture.durationMs + gesture.additionalStrokes.sumOf { it.durationMs } in 120L..1200L)
            assertTrue(diagnostics.any { "algorithm=IMAGE_PAGING_HORIZONTAL" in it })
            val narrow = request.copy(intent = GestureIntent.ImagePagingSwipe(ScreenRect(100, 100, 200, 1800), direction))
            assertNotDispatched(pipeline.execute(narrow) {})
            assertEquals(1, executor.executeCount)
            val belowOriginalMinimum = request.copy(
                id = "image-paging-below-minimum-${direction.name}",
                intent = GestureIntent.ImagePagingSwipe(ScreenRect(100, 100, 350, 1800), direction)
            )
            assertNotDispatched(pipeline.execute(belowOriginalMinimum) {})
            assertEquals(1, executor.executeCount)
        }
    }

    @Test
    fun pauseProfileCompilesToAStationaryContinuousStrokeAndPassesValidation() {
        val executor = RecordingExecutor()
        val diagnostics = mutableListOf<String>()
        val settings = object : GesturePolicySettingsProvider {
            override fun loadFeedSwipeSettings() = FeedSwipePolicySettings(0.012f, 4f)
            override fun loadDynamicsSettings() = com.freedom.core.accessibility.gesture.GestureDynamicsSettings(
                velocityCurveCandidates = listOf(
                    com.freedom.core.accessibility.gesture.GestureVelocityCurve.CUBIC_EASE_OUT
                ),
                pause = com.freedom.core.accessibility.gesture.GesturePauseProfile(
                    enabled = true, probability = 1f, progress = 0.4f, durationMs = 80L
                ),
                preDispatchDelay = com.freedom.core.accessibility.gesture.GesturePreDispatchDelayProfile(
                    enabled = false
                )
            )
        }
        val pipeline = pipeline(executor, diagnostics::add, settings)
        val request = GestureIntentRequest(
            id = "pause-profile-swipe",
            intent = GestureIntent.VerticalSwipe(
                viewport = ScreenRect(80, 100, 1000, 1800),
                direction = com.freedom.core.accessibility.gesture.VerticalSwipeDirection.UP,
                durationMs = 620L
            ),
            description = "swipe with an in-contact hold",
            executionContext = testContext
        )

        assertEquals(GestureSubmission.ACCEPTED, pipeline.execute(request) {})
        assertTrue(diagnostics.any {
            it.contains("手势策略已选择") && it.contains("velocityCurve=CUBIC_EASE_OUT")
        })
        val command = executor.lastCommand!!
        val strokes = listOf(
            com.freedom.core.accessibility.api.GestureStrokeSpec(
                command.gesture.commands,
                command.gesture.durationMs,
                command.gesture.startDelayMs,
                false,
                command.gesture.willContinue
            )
        ) + command.gesture.additionalStrokes
        val pause = strokes.single { stroke ->
            val move = stroke.commands.firstOrNull() as? GesturePathCommand.MoveTo
            val cubic = stroke.commands.getOrNull(1) as? GesturePathCommand.CubicTo
            move != null && cubic != null && cubic.end == move.point &&
                cubic.control1 == move.point && cubic.control2 == move.point
        }
        assertEquals(80L, pause.durationMs)
        assertTrue(pause.continuationOfPrevious)
        assertTrue(pause.willContinue)
    }

    @Test
    fun calibrationSwipeUsesSamePipelineAndRetainsCalibrationPurpose() {
        val executor = RecordingExecutor()
        val pipeline = pipeline(executor)
        val request = GestureIntentRequest(
            id = "calibration-1",
            intent = GestureIntent.CalibrationSwipe(
                region = ScreenRect(100, 100, 800, 1700),
                durationMs = 800L
            ),
            description = "calibration gesture",
            executionContext = testContext
        )

        assertEquals(GestureSubmission.ACCEPTED, pipeline.execute(request) {})
        assertEquals(GestureDispatchPurpose.INTERNAL_CALIBRATION, executor.lastCommand?.gesture?.dispatchPurpose)
    }


    @Test
    fun tapInsideConservativeSystemEdgeGuardIsRejectedBeforeExecution() {
        val executor = RecordingExecutor()
        val pipeline = pipeline(executor)
        val request = GestureIntentRequest(
            id = "edge-tap",
            intent = GestureIntent.Tap(
                preferredBounds = ScreenRect(0, 300, 60, 360),
                targetBounds = ScreenRect(0, 300, 60, 360),
                durationMs = 90L
            ),
            description = "tap inside reserved system edge band",
            executionContext = testContext
        )

        assertNotDispatched(pipeline.execute(request) {})
        assertNull(executor.lastCommand)
    }


    @Test
    fun validatorRequiresTheCompleteFivePhaseMovementProfile() {
        val executor = RecordingExecutor()
        val pipeline = pipeline(executor)
        val request = GestureIntentRequest(
            id = "profile-checked-swipe",
            intent = GestureIntent.VerticalSwipe(
                viewport = ScreenRect(80, 100, 1000, 1800),
                direction = com.freedom.core.accessibility.gesture.VerticalSwipeDirection.UP,
                durationMs = 520L
            ),
            description = "complete speed profile",
            executionContext = testContext
        )

        assertEquals(GestureSubmission.ACCEPTED, pipeline.execute(request) {})
        val compiled = executor.lastCommand ?: error("pipeline did not create a command")
        val malformed = GestureCommand(
            id = compiled.id,
            kind = compiled.kind,
            gesture = compiled.gesture.copy(additionalStrokes = emptyList(), willContinue = false),
            validationRegion = compiled.validationRegion,
            executionContext = compiled.executionContext,
            description = compiled.description
        )
        val validator = GesturePolicyValidator(displayMetrics)

        assertEquals("movement_gesture_requires_three_to_eight_motion_segments", validator.validate(malformed))
    }

    @Test
    fun pipelineForwardsCancellationToTheSerialExecutor() {
        val executor = RecordingExecutor()
        val pipeline = pipeline(executor)

        assertTrue(pipeline.cancelActive("gesture-7", "test_cancel"))
        assertEquals("gesture-7", executor.cancelledCommandId)
        assertEquals("test_cancel", executor.cancelReason)
    }

    @Test
    fun captureContextBindsTheExpectedWindowAndCurrentCoordinateSnapshot() {
        val executor = RecordingExecutor()
        val pipeline = pipeline(executor)

        val captured = pipeline.captureContext(testWindow)

        assertEquals(testContext, captured)
        assertNull(pipeline.captureContext(testWindow.copy(windowId = 99)))
        assertNull(pipeline.captureContext(testWindow.copy(generation = 5L)))
        assertNull(
            pipeline.captureContext(
                testWindow,
                testContext.coordinateContext.copy(rotationDegrees = 90)
            )
        )
    }

    @Test
    fun compilerRechecksTheDisplaySnapshotAndDoesNotSubmitAnOutdatedCommand() {
        val executor = RecordingExecutor()
        var liveMetrics = displayMetrics()
        val diagnostics = mutableListOf<String>()
        val pipeline = GesturePolicyPipeline(
            executor = executor,
            displayMetrics = { liveMetrics },
            onDiagnostic = diagnostics::add,
            random = Random(1234),
            currentRunGeneration = { testContext.runGeneration },
            currentGestureWindow = { testWindow },
            isGestureWindowCurrent = { it == testWindow },
            currentCoordinateContext = { testContext.coordinateContext }
        )
        val request = GestureIntentRequest(
            id = "compiler-snapshot-recheck",
            intent = GestureIntent.Tap(
                preferredBounds = ScreenRect(120, 220, 520, 620),
                targetBounds = ScreenRect(100, 200, 540, 640),
                durationMs = 90L
            ),
            description = "compiler must not use a stale display snapshot",
            executionContext = testContext
        )
        liveMetrics = liveMetrics.copy(widthPixels = 1920, heightPixels = 1080, rotationDegrees = 90)

        assertNotDispatched(pipeline.execute(request) {})
        assertEquals(0, executor.executeCount)
        assertTrue(diagnostics.any {
            it.contains("stage=command_compilation") &&
                it.contains("coordinate_context_changed_before_compile")
        })
    }


    @Test
    fun requestIsRejectedWhenRunGenerationChangesAfterCoordinateCapture() {
        val executor = RecordingExecutor()
        var runGeneration = testContext.runGeneration
        val pipeline = GesturePolicyPipeline(
            executor = executor,
            displayMetrics = displayMetrics,
            random = Random(1234),
            currentRunGeneration = { runGeneration },
            currentGestureWindow = { testWindow },
            isGestureWindowCurrent = { it == testWindow },
            currentCoordinateContext = { displayMetrics().toGestureCoordinateContext() }
        )
        val request = GestureIntentRequest(
            id = "old-run-tap",
            intent = GestureIntent.Tap(
                preferredBounds = ScreenRect(120, 220, 520, 620),
                targetBounds = ScreenRect(100, 200, 540, 640),
                durationMs = 90L
            ),
            description = "must not dispatch from a previous run",
            executionContext = testContext
        )
        runGeneration++

        assertNotDispatched(pipeline.execute(request) {})
        assertEquals(0, executor.executeCount)
    }





    @Test
    fun tasklessGestureContextCannotBypassOwnershipAcquiredAfterCapture() {
        val taskCoordinator = TaskCoordinator(UiOperationOwnershipCoordinator())
        val executor = RecordingExecutor()
        val pipeline = GesturePolicyPipeline(
            executor = executor,
            displayMetrics = displayMetrics,
            random = Random(1234),
            currentRunGeneration = { 4L },
            currentGestureWindow = { testWindow },
            isGestureWindowCurrent = { it == testWindow },
            currentCoordinateContext = { displayMetrics().toGestureCoordinateContext() },
            taskCoordinator = taskCoordinator
        )
        val contextCapturedWithoutTask = requireNotNull(pipeline.captureContext(testWindow))
        assertNull(contextCapturedWithoutTask.taskLease)
        requireNotNull(taskCoordinator.tryAcquire("ACCOUNT_BROWSE", 4L))

        val request = GestureIntentRequest(
            id = "taskless-context-after-task-acquire",
            intent = GestureIntent.Tap(
                preferredBounds = ScreenRect(120, 220, 520, 620),
                targetBounds = ScreenRect(100, 200, 540, 640),
                durationMs = 90L
            ),
            description = "cannot bypass a newly active task lease",
            executionContext = contextCapturedWithoutTask
        )

        assertNotDispatched(pipeline.execute(request) {})
        assertEquals(0, executor.executeCount)
    }

    @Test
    fun compiledGestureCommandDefensivelyFreezesPathLists() {
        val mutableCommands = mutableListOf<GesturePathCommand>(
            GesturePathCommand.MoveTo(com.freedom.core.accessibility.api.GesturePoint(200f, 300f)),
            GesturePathCommand.CubicTo(
                com.freedom.core.accessibility.api.GesturePoint(220f, 280f),
                com.freedom.core.accessibility.api.GesturePoint(260f, 280f),
                com.freedom.core.accessibility.api.GesturePoint(280f, 300f)
            )
        )
        val command = GestureCommand(
            id = "immutable-command",
            kind = GestureKind.TAP,
            gesture = com.freedom.core.accessibility.api.GestureSpec(mutableCommands, 90L),
            validationRegion = GestureCoordinateRegion(100f, 100f, 400f, 400f),
            executionContext = testContext,
            description = "immutable gesture snapshot"
        )

        val compiledCount = command.gesture.commands.size
        mutableCommands += GesturePathCommand.MoveTo(com.freedom.core.accessibility.api.GesturePoint(300f, 300f))
        assertEquals(compiledCount, command.gesture.commands.size)
        val exposed = command.gesture.commands as MutableList<GesturePathCommand>
        assertTrue(runCatching {
            exposed += GesturePathCommand.MoveTo(com.freedom.core.accessibility.api.GesturePoint(310f, 310f))
        }.isFailure)
    }

    @Test
    fun rawRequestsMustPassSemanticValidationBeforeCompilation() {
        val validator = GesturePolicyValidator(displayMetrics)
        val invalidRequests = listOf(
            GestureIntentRequest(" ", GestureIntent.Tap(ScreenRect(100, 100, 200, 200), ScreenRect(90, 90, 210, 210), 90L), "valid", testContext),
            GestureIntentRequest("blank-description", GestureIntent.Tap(ScreenRect(100, 100, 200, 200), ScreenRect(90, 90, 210, 210), 90L), " ", testContext),
            GestureIntentRequest("empty-target", GestureIntent.Tap(ScreenRect(100, 100, 100, 200), ScreenRect(90, 90, 210, 210), 90L), "invalid bounds", testContext),
            GestureIntentRequest("invalid-duration", GestureIntent.VerticalSwipe(ScreenRect(80, 100, 1000, 1800), com.freedom.core.accessibility.gesture.VerticalSwipeDirection.UP, 0L), "invalid duration", testContext),
            GestureIntentRequest("invalid-feed-duration", GestureIntent.FeedSwipe(ScreenRect(80, 100, 1000, 1800), 0L), "invalid feed duration", testContext),
            GestureIntentRequest("empty-feed-viewport", GestureIntent.FeedSwipe(ScreenRect(80, 100, 80, 1800), 520L), "empty feed viewport", testContext)
        )

        invalidRequests.forEach { request ->
            assertTrue("${request.id} should be rejected", validator.validateRequest(request) is GestureRequestValidationResult.Rejected)
        }
    }

    @Test
    fun semanticallyValidRequestReceivesRuntimeOnlyValidatedType() {
        val validator = GesturePolicyValidator(displayMetrics)
        val request = GestureIntentRequest(
            id = "typed-request",
            intent = GestureIntent.Tap(
                preferredBounds = ScreenRect(120, 220, 520, 620),
                targetBounds = ScreenRect(100, 200, 540, 640),
                durationMs = 90L
            ),
            description = "validated request",
            executionContext = testContext
        )

        val result = validator.validateRequest(request)
        assertTrue(result is GestureRequestValidationResult.Accepted)
        assertEquals(request, (result as GestureRequestValidationResult.Accepted).request.request)
    }

    @Test
    fun approvalResultIsIssuedOnlyAfterFullGeometryValidation() {
        val validator = GesturePolicyValidator(displayMetrics)
        val malformed = GestureCommand(
            id = "not-approved",
            kind = GestureKind.SWIPE,
            gesture = com.freedom.core.accessibility.api.GestureSpec(
                commands = listOf(
                    GesturePathCommand.MoveTo(com.freedom.core.accessibility.api.GesturePoint(200f, 1000f)),
                    GesturePathCommand.LineTo(com.freedom.core.accessibility.api.GesturePoint(200f, 500f))
                ),
                durationMs = 500L
            ),
            validationRegion = GestureCoordinateRegion(100f, 100f, 300f, 1800f),
            executionContext = testContext,
            description = "linear movement is not approved"
        )

        val result = validator.validateAndApprove(malformed)
        assertTrue(result is GestureCommandValidationResult.Rejected)
    }

    private fun pipeline(
        executor: RecordingExecutor,
        onDiagnostic: (String) -> Unit = {},
        policySettingsProvider: GesturePolicySettingsProvider = DefaultGesturePolicySettingsProvider
    ) = GesturePolicyPipeline(
        executor = executor,
        displayMetrics = displayMetrics,
        onDiagnostic = onDiagnostic,
        policySettingsProvider = policySettingsProvider,
        random = Random(1234),
        currentRunGeneration = { testContext.runGeneration },
        currentGestureWindow = { testWindow },
        isGestureWindowCurrent = { it == testWindow },
        currentCoordinateContext = { displayMetrics().toGestureCoordinateContext() }
    )

}

/** Records actual preview, platform request and completion, with a fixed safe tap fixture. */
class R02GestureDispatchTraceTest {
    @Test
    fun serialTapRequestsPreserveExactPayloadAndCompletionOrder() {
        val effects = mutableListOf<String>()
        val requests = mutableListOf<GestureSpec>()
        val callbacks = mutableListOf<GestureResultListener>()
        val shown = mutableListOf<GestureCommand>()
        val outcomes = mutableListOf<String>()
        val dispatcher = object : GestureExecutionPort {
            override fun dispatchGesture(
                spec: GestureSpec,
                listener: GestureResultListener,
                commandId: String?,
                canDispatch: () -> Boolean,
                onPlatformDispatch: () -> Unit
            ): GestureSubmission {
                if (!canDispatch()) return GestureSubmission.DEFERRED_NOT_READY
                requests += spec
                onPlatformDispatch()
                callbacks += listener
                effects += "dispatch"
                return GestureSubmission.ACCEPTED
            }
        }
        val visualizer = object : GestureVisualizationPort {
            override fun show(command: GestureCommand): Boolean {
                shown += command
                effects += "show:${command.id}"
                return true
            }
            override fun onCompleted(command: GestureCommand) = Unit
            override fun onCancelled(command: GestureCommand) = Unit
            override fun onRejected(command: GestureCommand, reason: String) = Unit
            override fun onFailed(command: GestureCommand, reason: String) = Unit
            override fun clear() = Unit
        }
        val coordinator = GestureExecutionCoordinator(
            displayMetrics = { DisplayMetricsSnapshot(1_080, 2_400, 3f) },
            dispatcher = dispatcher, visualizer = visualizer)
        fun tap(id: String, x: Float) = GestureCommand(
            id = id, kind = GestureKind.TAP,
            gesture = GestureSpec(commands = listOf(GesturePathCommand.MoveTo(GesturePoint(x, 1_800f))),
                durationMs = 120L, feedbackIntent = GestureFeedbackIntent.NAVIGATION_ENTRY),
            validationRegion = GestureCoordinateRegion(0f, 0f, 1_079f, 2_399f),
            executionContext = GestureExecutionContext(runGeneration = 0L,
                targetWindow = WindowRef("com.immomo.momo", "FeedActivity", 0L, 13),
                coordinateContext = DisplayMetricsSnapshot(1_080, 2_400, 3f).toGestureCoordinateContext())
        )
        val first = tap("first", 300f)
        val second = tap("second", 320f)
        assertEquals(GestureSubmission.ACCEPTED, coordinator.execute(ApprovedGestureCommand.issueAfterValidation(first)) {
            outcomes += "${it.commandId}:${it.status}"
        })
        assertEquals(GestureSubmission.ACCEPTED, coordinator.execute(ApprovedGestureCommand.issueAfterValidation(second)) {
            outcomes += "${it.commandId}:${it.status}"
        })
        assertEquals(listOf("show:first", "dispatch"), effects)
        assertEquals(listOf(first.gesture), requests)
        callbacks[0].onResult(GestureCompletion.COMPLETED)
        assertEquals(listOf("show:first", "dispatch", "show:second", "dispatch"), effects)
        assertEquals(listOf(first.gesture, second.gesture), requests)
        assertEquals(listOf(first, second), shown)
        callbacks[1].onResult(GestureCompletion.CANCELLED)
        assertEquals(listOf("first:COMPLETED", "second:CANCELLED"), outcomes)
    }
}
