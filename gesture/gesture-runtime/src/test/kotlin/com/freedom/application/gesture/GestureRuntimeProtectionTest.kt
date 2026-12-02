package com.freedom.application.gesture

import org.junit.Test
import com.freedom.core.accessibility.api.DisplayMetricsSnapshot
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.accessibility.api.GesturePathCommand
import com.freedom.core.accessibility.api.GestureSubmission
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

            assertEquals(GestureSubmission.REJECTED, pipeline.execute(request) {})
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

            assertEquals(GestureSubmission.REJECTED, pipeline.execute(request) {})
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

            assertEquals(GestureSubmission.REJECTED, pipeline.execute(request) {})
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
            assertEquals(GestureSubmission.REJECTED, coordinator.executeApproved(validSwipe(id = "overflow"), {}))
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
                override fun dispatchGesture(spec: GestureSpec, listener: GestureResultListener): GestureSubmission {
                    dispatchCount++
                    events += "dispatch$dispatchCount"
                    if (dispatchCount == 2) return GestureSubmission.DEFERRED_NOT_READY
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
            var result: GestureExecutionResult? = null
            val listener = object : com.freedom.core.accessibility.gesture.GestureExecutionListener {
                override fun isDispatchTargetCurrent(commandId: String) = targetCurrent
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
            assertEquals(GestureExecutionStatus.REJECTED, result?.status)
            assertEquals("dispatch_target_unverified", result?.reason)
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
            assertEquals(GestureExecutionStatus.REJECTED, result?.status)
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

            assertEquals(GestureSubmission.REJECTED, submission)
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
            assertEquals(GestureExecutionStatus.REJECTED, staleResult?.status)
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
                listener: GestureResultListener
            ): GestureSubmission {
                events += "dispatch"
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
    }
}
