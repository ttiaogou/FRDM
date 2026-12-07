"""A06: gesture safety result-gate verification.

Migrated active tests from the frozen PP-DEV baseline.
The original geometry checks are retained; runtime report evidence is independently required.
"""
import re
from tools.architecture.verify_boundaries import mask_kotlin_non_code
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

from tools.architecture.verify_gesture_behavior_results import REQUIRED_CASES, RUNTIME_REQUIRED_CASES, violations


class GestureSafetyResultsTest(unittest.TestCase):
    def write_reports(self, root: Path, issue: tuple[str, str] | None = None) -> None:
        report_root = root / "gesture/gesture-core/build/test-results/test"
        report_root.mkdir(parents=True, exist_ok=True)
        for suite, methods in REQUIRED_CASES.items():
            cases = []
            for method in sorted(methods):
                state = ""
                if issue == (suite, method):
                    state = '<skipped message="not run"/>'
                cases.append(f'<testcase classname="sample.{suite}" name="{method}">{state}</testcase>')
            (report_root / f"TEST-sample.{suite}.xml").write_text(
                "<testsuite>" + "".join(cases) + "</testsuite>", encoding="utf-8"
            )

    def test_missing_reports_and_missing_cases_are_blocked(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.assertTrue(any("NO-SOURCE" in item for item in violations(root / "missing")))
            self.write_reports(root)
            reports = root / "gesture/gesture-core/build/test-results/test"
            (reports / "TEST-sample.GestureGeometryPolicyTest.xml").write_text(
                '<testsuite><testcase classname="sample.GestureGeometryPolicyTest" '
                'name="safeTapSamplingStaysInsideTheVerifiedIntersection"/></testsuite>', encoding="utf-8"
            )
            self.assertTrue(any("did not execute" in item for item in violations(reports)))

    def test_all_required_cases_must_pass_and_must_not_be_skipped(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.write_reports(root)
            report_root = root / "gesture/gesture-core/build/test-results/test"
            self.assertEqual([], violations(report_root))

            self.write_reports(root, issue=("GestureDynamicsPolicyTest", "infeasibleKinematicConstraintsAreRejected"))
            self.assertTrue(any("was skipped" in item for item in violations(report_root)))


    def test_runtime_gate_rejects_missing_skipped_failed_and_duplicate_cases(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.write_reports(root)
            runtime = root / "gesture/gesture-runtime/build/test-results/test"
            check = lambda: violations(runtime, RUNTIME_REQUIRED_CASES, "Gesture Runtime")
            self.assertTrue(any("NO-SOURCE" in item for item in check()))
            runtime.mkdir(parents=True)
            suite, methods = next(iter(RUNTIME_REQUIRED_CASES.items()))
            cases = [f'<testcase classname="sample.{suite}" name="{name}"/>' for name in sorted(methods)]
            report = runtime / "TEST-runtime.xml"
            def write(items):
                report.write_text("<testsuite>" + "".join(items) + "</testsuite>", encoding="utf-8")
            write(cases)
            self.assertEqual([], check())
            write(cases[1:])
            self.assertTrue(any("did not execute" in item for item in check()))
            for tag, message in (("skipped", "was skipped"), ("failure", "failed"), ("error", "failed")):
                write([cases[0].replace("/>", f"><{tag}/></testcase>")] + cases[1:])
                self.assertTrue(any(message in item for item in check()))
            write(cases + cases[:1])
            self.assertTrue(any("more than once" in item for item in check()))


class BrowseGestureCallbackBoundaryTest(unittest.TestCase):
    """Browse protection preserved from 19ab986."""
    # AccountBrowseManualHandoffBoundaryTest#queuedBrowseGesturesRecheckRecoveryGateAndRunGenerationBeforeSubmission
    def test_queuedBrowseGesturesRecheckRecoveryGateAndRunGenerationBeforeSubmission(self):
        workflow = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt").read_text(encoding="utf-8")
        callbacks = workflow.split("gestureDispatchSyncTask = taskScheduler.schedule(SWIPE_WINDOW_SYNC_DELAY_MS) {")[1:]
        self.assertEqual(2, len(callbacks), "Both ordinary and fallback swipe must use the shared dispatch gate")
        self.assertEqual(2, len(list(re.compile("val scheduledRunGeneration = currentRunGeneration\\(\\)").finditer(workflow))), "Each queued gesture must bind the scheduling run generation")
        for callback in callbacks:
            beforeDispatch = callback.split("gesturePolicy.execute(", 1)[0]
            self.assertTrue(("scheduledRunGeneration != currentRunGeneration()" in beforeDispatch))
            self.assertTrue(("!accountBrowseRuntime.canExecuteAutomaticStep()" in beforeDispatch))

    # AccountBrowseManualHandoffBoundaryTest#everyBrowseGestureCompletionChecksGenerationAndRequestBeforeMutatingState
    def test_everyBrowseGestureCompletionChecksGenerationAndRequestBeforeMutatingState(self):
        workflow = mask_kotlin_non_code((ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt").read_text(encoding="utf-8"))
        receipt = mask_kotlin_non_code((ROOT / "gesture/gesture-api/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureTypes.kt").read_text(encoding="utf-8"))

        def guarded(source, ordered):
            cursor = 0
            for token in ordered:
                position = source.find(token, cursor)
                if position < 0:
                    return False
                cursor = position + len(token)
            return True

        def check(source, receipt_source):
            callbacks = list(re.finditer(r"gesturePolicy\.execute\((tap\.request|gestureRequest|request)\)\s*\{\s*result ->", source))
            # Four unchanged simple callbacks and two explicit tap listeners.
            # The popup has its own exact command, proof and terminal ownership.
            if len(callbacks) != 4:
                return False
            common = [match for match in callbacks if match.group(1) != "request"]
            if len(common) != 4:
                return False
            tap_listeners = list(re.finditer(r"gesturePolicy\.execute\(tap\.request,\s*object\s*:\s*GestureExecutionListener\s*\{", source))
            if len(tap_listeners) != 2:
                return False
            popup_start = source.index("private fun handleMomoPopup(")
            popup_end = source.index("private fun acceptConfirmedDynamicFeed(", popup_start)
            popup_callbacks = [match for match in tap_listeners if popup_start < match.start() < popup_end]
            card_callbacks = [match for match in tap_listeners if not popup_start < match.start() < popup_end]
            if len(popup_callbacks) != 1 or len(card_callbacks) != 1:
                return False
            popup = source[popup_start:popup_end]
            if not guarded(popup, ("popup.matchesSafePhysicalClose(freshPopup)",
                                   "val closeGeneration = currentRunGeneration()", "val closeEpoch = browseCallbackEpoch",
                                   "val closePhase = accountBrowsePhase", "val receipt = beginBrowseGesture(tap.request.id)",
                                   "pendingPopupClose = tap.request.id to {",
                                   "isCurrentBrowseCallback(closeGeneration, closeEpoch)",
                                   "activeBrowseGestureRequestId == tap.request.id", "accountBrowsePhase == closePhase",
                                   "accountBrowseSession.gestureInFlight", "!accountBrowseSession.touchActive",
                                   "!isGlobalTouchActive()", "!accountBrowseRuntime.isRecoveryWriteBlocked()",
                                   "accessibilityGateway.currentGestureWindow() == closeWindow",
                                   "accessibilityGateway.isWindowCurrent(closeWindow)", "socialBrowsePort.isSafePopupCloseCurrent(popup)",
                                   "gesturePolicy.execute(tap.request, object : GestureExecutionListener",
                                   "override fun isDispatchTargetCurrent(commandId: String)",
                                   "inspectBoundSafetyClose(commandId) == true", "override fun onResult(result: GestureExecutionResult)",
                                   "if (!receipt.claimResult(result)) return", "pendingPopupClose = null",
                                   "activeBrowseGestureRequestId = null", "accountBrowseSession.gestureInFlight = false",
                                   "if (submission != GestureSubmission.ACCEPTED)",
                                   "if (!receipt.claimSubmission(submission)) return", "pendingPopupClose = null",
                                   "activeBrowseGestureRequestId = null")):
                return False
            if not re.search(r"override fun onResult\(result: GestureExecutionResult\)\s*\{\s*if \(!receipt\.claimResult\(result\)\) return\s+pendingPopupClose = null\s+activeBrowseGestureRequestId = null", popup):
                return False
            bound = source.split("internal fun inspectBoundSafetyClose(", 1)[1].split("private fun isCurrentBrowseCallback(", 1)[0]
            if not guarded(bound, ("pendingPopupClose?.takeIf { it.first == commandId } ?: return null",
                                   "runCatching(pending.second).getOrDefault(false)")):
                return False
            exit = source.split("private fun invalidateBrowseCallbacks(", 1)[1].split("internal fun saveCheckpointBeforePageExit(", 1)[0]
            if not guarded(exit, ("browseCallbackEpoch++", "activeBrowseGestureRequestId = null", "pendingPopupClose = null")):
                return False
            card = card_callbacks[0]
            if not re.search(r"val receipt = beginBrowseGesture\(tap\.request\.id\)\s+val admissionInvalidationReported = java\.util\.concurrent\.atomic\.AtomicBoolean\(false\)\s+val submission = runCatching \{\s*$", source[:card.start()]):
                return False
            card_body = source[card.end():].split("private fun ", 1)[0]
            if not guarded(card_body, ("override fun isDispatchTargetCurrent(", "commandId != tap.request.id",
                                       "activeBrowseGestureRequestId != commandId",
                                       "!accountBrowseRuntime.canExecuteAutomaticStep()",
                                       "socialBrowsePort.selectVisibleFeedCard(minWidth, minHeight)",
                                       "fresh.candidate == candidate",
                                       "fresh.sourceFingerprint == result.sourceFingerprint",
                                       "fresh.sourceSnapshot == result.sourceSnapshot",
                                       "candidate.targetWindow?.let(accessibilityGateway::isWindowCurrent) == true",
                                       "return verified", "override fun onDispatched(",
                                       "commandId == tap.request.id && activeBrowseGestureRequestId == commandId",
                                       "accountBrowseRuntime.recordCardEntryDispatch(",
                                       "override fun onResult(result: GestureExecutionResult)")):
                return False
            if not re.search(r"override fun onResult\(result: GestureExecutionResult\)\s*\{\s*if \(!receipt\.claimResult\(result\)\) return\s+activeBrowseGestureRequestId = null", card_body):
                return False
            if not re.search(r"if \(!receipt\.claimSubmission\(submission\)\) return", card_body):
                return False
            for match in common:
                before = source[:match.start()]
                if not re.search(r"val receipt = beginBrowseGesture\(" + re.escape(match.group(1)) + r"\.id\)\s+val submission = runCatching \{\s*$", before):
                    return False
                after = source[match.end():]
                if not re.match(r"\s*if \(!receipt\.claimResult\(result\)\) return@execute\s+activeBrowseGestureRequestId = null", after):
                    return False
                if not re.search(r"if \(!receipt\.claimSubmission\(submission\)\) return", after.split("private fun ", 1)[0]):
                    return False
            owner = source.split("private fun isCurrentBrowseCallback(", 1)[1].split("private fun invalidateBrowseCallbacks(", 1)[0]
            if not guarded(owner, ("generation == currentRunGeneration()", "epoch == browseCallbackEpoch",
                                    "isMonitoringRunning()", "isBrowseModeActive()", "activeBrowseGestureRequestId = commandId",
                                    "GestureTerminalReceipt(commandId)", "isCurrentBrowseCallback(generation, epoch)",
                                    "activeBrowseGestureRequestId == commandId")):
                return False
            token = receipt_source.split("class GestureTerminalReceipt(", 1)[1].split("fun interface GestureExecutionListener", 1)[0]
            if not all(item in token for item in (
                "id == commandId && !settled.get() && isCurrent()",
                "claim(result.commandId)", "submission != GestureSubmission.ACCEPTED && claim(commandId)",
                "isPending(id) && settled.compareAndSet(false, true) && isCurrent()",
            )):
                return False
            comment = source.split("private fun maybeOpenImageComments(", 1)[1].split("private fun advanceImageCommentVisit(", 1)[0]
            if not guarded(comment, ("beginImageCommentOpen(image, command.id", "val receipt = beginBrowseGesture(command.id)",
                                     "gesturePolicy.execute(command, object : GestureExecutionListener",
                                     "override fun isDispatchTargetCurrent(commandId: String)",
                                     "!receipt.isPending(commandId)", "!accountBrowseRuntime.canExecuteAutomaticStep()",
                                     "comment.openCommandId != commandId",
                                     "!accessibilityGateway.isWindowCurrent(comment.request.window)",
                                     "socialBrowsePort.inspectPopup() != null",
                                     "readImageContent(comment.request)",
                                     "fresh.request == comment.request", "fresh.overlay == ImageCommentOverlay.CLOSED", "fresh.commentEntry == bounds",
                                     "override fun onDispatched(", "receipt.isPending(commandId)",
                                     "accountBrowseRuntime.noteImageCommentDispatch(commandId)",
                                     "override fun onResult(result: GestureExecutionResult)",
                                     "receipt.claimResult(result)", "settle(result.status",
                                     "receipt.claimSubmission(submission)")):
                return False
            image = source.split("private fun advanceImagePaging(", 1)[1].split("private fun returnFromDetailPage(", 1)[0]
            return guarded(image, ("val generation = currentRunGeneration()", "val epoch = browseCallbackEpoch",
                                    "activeBrowseGestureRequestId = request.id", "fun settle(",
                                    "if (!isCurrentBrowseCallback(generation, epoch) || activeBrowseGestureRequestId != request.id) return",
                                    "activeBrowseGestureRequestId = null",
                                    "gesturePolicy.execute(request, object : GestureExecutionListener",
                                    "override fun isDispatchTargetCurrent(commandId: String)",
                                    "commandId != request.id", "!isCurrentBrowseCallback(generation, epoch)",
                                    "activeBrowseGestureRequestId != request.id",
                                    "!accountBrowseRuntime.canExecuteAutomaticStep()",
                                    "!accessibilityGateway.isWindowCurrent(context.targetWindow)",
                                    "dispatchPage.fingerprint == progress.fingerprint",
                                    "socialBrowsePort.inspectPopup() == null && hasUnobstructedImageReading(dispatchPage)",
                                    "override fun onResult(result: GestureExecutionResult)",
                                    "if (result.commandId == request.id)", "settle(result.status",
                                    "if (submission != GestureSubmission.ACCEPTED)", "settle(submission"))

        self.assertTrue(check(workflow, receipt))
        for old, new in (
            ("if (!receipt.claimResult(result)) return@execute", "Unit"),
            ("if (!receipt.claimResult(result)) return\n", "Unit\n"),
            ("fresh.candidate == candidate", "true"),
            ("fresh.sourceFingerprint == result.sourceFingerprint", "true"),
            ("fresh.sourceSnapshot == result.sourceSnapshot", "true"),
            ("candidate.targetWindow?.let(accessibilityGateway::isWindowCurrent) == true", "true"),
            ("commandId == tap.request.id && activeBrowseGestureRequestId == commandId", "true"),
            ("if (!receipt.claimSubmission(submission)) return", "Unit"),
            ("activeBrowseGestureRequestId == commandId", "true"),
            ("epoch == browseCallbackEpoch", "true"),
            ("if (result.commandId == request.id)", "if (true)"),
            ("hasUnobstructedImageReading(dispatchPage)", "true"),
            ("fresh.commentEntry == bounds", "true"),
            ("comment.openCommandId != commandId", "false"),
            ("accountBrowseRuntime.noteImageCommentDispatch(commandId)", "Unit"),
            ("dispatchPage.fingerprint == progress.fingerprint", "true"),
            ("activeBrowseGestureRequestId != request.id) return", "false) return"),
        ):
            self.assertIn(old, workflow)
            self.assertFalse(check(workflow.replace(old, new, 1), receipt), old)
        # Mutations on the popup and card listeners independently.
        popup_start = workflow.index("private fun handleMomoPopup(")
        popup_end = workflow.index("private fun acceptConfirmedDynamicFeed(", popup_start)
        popup = workflow[popup_start:popup_end]
        for old, new in (
            ("isCurrentBrowseCallback(closeGeneration, closeEpoch)", "true"),
            ("activeBrowseGestureRequestId == tap.request.id", "true"),
            ("accountBrowsePhase == closePhase", "true"),
            ("!isGlobalTouchActive()", "true"),
            ("!accountBrowseRuntime.isRecoveryWriteBlocked()", "true"),
            ("accessibilityGateway.currentGestureWindow() == closeWindow", "true"),
            ("socialBrowsePort.isSafePopupCloseCurrent(popup)", "true"),
            ("inspectBoundSafetyClose(commandId) == true", "true"),
            ("if (!receipt.claimResult(result)) return", "Unit"),
            ("if (!receipt.claimSubmission(submission)) return", "return"),
        ):
            self.assertIn(old, popup)
            self.assertFalse(check(workflow[:popup_start] + popup.replace(old, new, 1) + workflow[popup_end:], receipt), old)
        tail = workflow[popup_end:]
        old = "if (!receipt.claimResult(result)) return\n"
        self.assertIn(old, tail)
        self.assertFalse(check(workflow[:popup_end] + tail.replace(old, "Unit\n", 1), receipt), old)
        for old in ("id == commandId", "settled.compareAndSet(false, true)", "&& isCurrent()"):
            self.assertIn(old, receipt)
            self.assertFalse(check(workflow, receipt.replace(old, "true" if old != "&& isCurrent()" else "", 1)), old)
        exit = workflow.split("internal fun suspendForPageExit() {", 1)[1].split("private fun addLog", 1)[0]
        self.assertIn("invalidateBrowseCallbacks()", exit)
        self.assertIn("accountBrowseTask.suspendForPageExit()", exit)
        self.assertNotIn("resetAccountBrowseSession()", exit)


class HistoricalGestureArchitectureBoundaryTest(unittest.TestCase):
    # ArchitectureBoundaryTest#gestureCalibrationControllerDependsOnHostContractNotConcreteAccessibilityService
    def test_gestureCalibrationControllerDependsOnHostContractNotConcreteAccessibilityService(self):
        controller = (ROOT / "app/src/main/java/com/freedom/accessibility/gesture/GestureCalibrationController.kt")
        controllerSource = controller.read_text(encoding="utf-8")
        self.assertFalse(("FreedomAccessibilityService" in controllerSource) or ("import com.freedom.accessibility.FreedomAccessibilityService" in controllerSource), "GestureCalibrationController must not depend on FreedomAccessibilityService")
        self.assertTrue(("host: GestureCalibrationHost" in controllerSource), "Controller must consume the host contract")
        hostContract = (ROOT / "app/src/main/java/com/freedom/accessibility/gesture/GestureCalibrationHost.kt")
        self.assertTrue(hostContract.is_file(), "Narrow gesture calibration host contract is required")
        hostAdapter = (ROOT / "app/src/main/java/com/freedom/adapters/android/gestures/AndroidGestureCalibrationHost.kt")
        hostAdapterSource = hostAdapter.read_text(encoding="utf-8")
        self.assertTrue((": GestureCalibrationHost" in hostAdapterSource), "Android adapter must implement the host contract")
        self.assertTrue(("service.rootInActiveWindow" in hostAdapterSource), "Android adapter must own active-window access")
        self.assertTrue(("gesturePolicy.execute(request, listener)" in hostAdapterSource), "Android adapter must delegate to the shared Gesture Policy Pipeline")
        self.assertFalse(("service.dispatchGesture" in hostAdapterSource), "Calibration adapter must not bypass the shared Gesture Policy Pipeline")
        self.assertTrue(("service.sendBroadcast" in hostAdapterSource), "Android adapter must own broadcast dispatch")
        service = (ROOT / "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt")
        serviceSource = service.read_text(encoding="utf-8")
        compositionRoot = (ROOT / "app/src/main/java/com/freedom/app/AppCompositionRoot.kt").read_text(encoding="utf-8")
        self.assertTrue(("AndroidGestureCalibrationHost(" in compositionRoot), "Accessibility composition root must create the Android calibration host")
        self.assertTrue(("gesturePolicy = gesturePolicy" in compositionRoot), "Composition root must inject the unified Gesture Policy Pipeline")
        self.assertTrue(("serviceReceiverRegistry.register(gestureCalibrationController.receiver" in serviceSource), "Service must register the calibration receiver through its registry")
        self.assertTrue(("serviceReceiverRegistry.unregisterAll()" in serviceSource), "Service must unregister owned receivers through the registry")
        self.assertTrue(("gestureCalibrationController.onServiceDestroyed()" in serviceSource), "Service must retain controller destruction lifecycle")

    # ArchitectureBoundaryTest#gestureExecutorAndVisualizerShareOneValidatedCommandBoundary
    def test_gestureExecutorAndVisualizerShareOneValidatedCommandBoundary(self):
        coordinator = (ROOT / "gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GestureExecutionCoordinator.kt")
        coordinatorSource = coordinator.read_text(encoding="utf-8")
        coordinator_code = mask_kotlin_non_code(coordinatorSource)
        self.assertTrue(0 <= coordinator_code.find("visualizer.show(command)") < coordinator_code.find("dispatcher.dispatchGesture(command.gesture"),
                        "Gesture coordinator must show the command before dispatch; both calls must exist")
        self.assertTrue(("gesture_visualization_unavailable" in coordinatorSource), "Gesture coordinator must reject when visualization is unavailable")
        validatorSource = (ROOT / "gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GesturePolicyValidator.kt").read_text(encoding="utf-8")
        self.assertTrue(("coordinate_outside_display" in validatorSource), "Shared gesture validator must validate display coordinates")
        pathFactory = (ROOT / "gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/android/AndroidGesturePathFactory.kt")
        self.assertTrue(pathFactory.is_file(), "Android path factory is required")
        dispatcher = (ROOT / "gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/android/AndroidGestureDispatcher.kt").read_text(encoding="utf-8")
        overlay = (ROOT / "gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/android/GestureTrailOverlay.kt").read_text(encoding="utf-8")
        self.assertTrue(("AndroidGesturePathFactory.create(stroke.commands)" in dispatcher), "Dispatch must use the shared Android path factory")
        self.assertTrue(("AndroidGesturePathFactory.create(commands)" in overlay), "Visualization must use the shared Android path factory")
        self.assertTrue(("TYPE_ACCESSIBILITY_OVERLAY" in overlay), "Gesture visualization must use accessibility overlay windows")
        self.assertFalse(("canDrawOverlays" in overlay), "Gesture visualization must not require SYSTEM_ALERT_WINDOW directly")
        workflow = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt").read_text(encoding="utf-8")
        self.assertTrue(("gesturePolicy.execute(gestureRequest)" in workflow), "AccountBrowse coordinate gestures must use the shared Gesture Policy Pipeline")
        self.assertFalse(("accessibilityGateway.dispatchGesture(" in workflow), "AccountBrowse workflow must not dispatch raw Android gestures")
        self.assertFalse(("GestureDescription.Builder" in (ROOT / "app/src/main/java/com/freedom/accessibility/gesture/GestureCalibrationController.kt").read_text(encoding="utf-8")), "Calibration must not dispatch raw Android gestures")

    # ArchitectureBoundaryTest#momoSocialAdapterRoutesEveryScreenGestureThroughTheUnifiedExecutor
    def test_momoSocialAdapterRoutesEveryScreenGestureThroughTheUnifiedExecutor(self):
        adapter = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt")
        source = adapter.read_text(encoding="utf-8")
        workflow = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsWorkflow.kt").read_text(encoding="utf-8")
        self.assertTrue(("override val gesturePolicy: GestureApi" in source), "Momo adapter must receive the shared Gesture Policy Pipeline")
        self.assertTrue(("host.gesturePolicy.execute(tapRequest" in workflow), "Received-greetings entry tap must use the unified executor")
        self.assertTrue(("host.gesturePolicy.execute(request" in workflow), "Received-greetings list swipe must use the unified executor")
        self.assertFalse(("accessibilityGateway.dispatchGesture(" in (source + workflow)), "Momo adapter/workflow must not bypass serialization and visualization")
        self.assertFalse(("GestureResultListener" in (source + workflow)), "Momo adapter/workflow must not retain a raw platform gesture callback")
        compositionRoot = (ROOT / "app/src/main/java/com/freedom/app/AppCompositionRoot.kt").read_text(encoding="utf-8")
        self.assertTrue(("MomoSocialAdapter(" in compositionRoot) and ("gesturePolicy = gesturePolicy" in compositionRoot), "Composition root must create Momo adapter and inject the single shared Gesture API")

    # ArchitectureBoundaryTest#gestureCoordinatorOwnsOneBoundedFifoExecutionQueue
    def test_gestureCoordinatorOwnsOneBoundedFifoExecutionQueue(self):
        coordinator = (ROOT / "gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GestureExecutionCoordinator.kt").read_text(encoding="utf-8")
        self.assertTrue(("ArrayDeque<ActiveExecution>" in coordinator), "Gesture coordinator must own a FIFO pending queue")
        self.assertTrue(("pendingExecutions.size >= maxPendingCommands" in coordinator), "Gesture coordinator must bound pending queue admission")
        self.assertTrue(("pendingExecutions.removeFirst()" in coordinator), "Gesture coordinator must promote only the queue head")
        self.assertTrue(("queued_or_delayed_execution_context_invalid" in coordinator), "Queued commands must be revalidated before execution")
        self.assertTrue(("cancelled_while_queued" in coordinator), "Queued commands must be cancellable by command ID")
        self.assertTrue(("queued_command_invalidated" in coordinator), "Old-page queued commands must be invalidated")
        self.assertTrue(("等待迟到的平台终态回调；禁止提交新手势" in coordinator), "A timeout must not release the Android platform slot")
        self.assertTrue(("DEFER_CANCEL_UNTIL_VISUALIZATION_RETURNS" in coordinator), "Cancellation during visualization must wait for show() to return")
        self.assertTrue(("visualizationInProgress" in coordinator), "Visualization lifecycle must be tracked while owning the active slot")
        self.assertTrue(("DeferredSettlement" in coordinator), "Dispatcher deferral must settle a racing cancellation explicitly")

    # ArchitectureBoundaryTest#businessFeedSwipeIntentDoesNotExposeTrajectoryTuning
    def test_businessFeedSwipeIntentDoesNotExposeTrajectoryTuning(self):
        intentSource = (ROOT / "gesture/gesture-api/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureIntent.kt").read_text(encoding="utf-8")
        feedSwipe = intentSource.split("data class FeedSwipe(", 1)[-1].split(") : GestureIntent", 1)[0]
        for parameter in ["curveOffsetRatio","microPerturbationFrequencyHz","density","maxCurveOffsetRatio","enableMicroPerturbation","microPerturbationAmplitudePx","gesturePathSteps","microPerturbationPathSteps"]:
            self.assertNotIn(parameter, feedSwipe, "Business FeedSwipe must not expose " + parameter)
        manager = (ROOT / "gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GesturePolicyManager.kt").read_text(encoding="utf-8")
        pipeline = (ROOT / "gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GesturePolicyPipeline.kt").read_text(encoding="utf-8")
        self.assertTrue(("random.nextBoolean()" in manager), "Runtime must own per-request algorithm selection")
        self.assertTrue(("policyManager.select(validatedIntentRequest)" in pipeline), "Pipeline must resolve a strategy before geometry compilation")
        compiler = (ROOT / "gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GestureCommandCompiler.kt").read_text(encoding="utf-8")
        self.assertTrue(("executionContext.coordinateContext.density" in compiler), "Feed density must come from the captured coordinate context")

    # ArchitectureBoundaryTest#stageTwoGeometryPolicyIsCompiledAndValidatedBeforeAndroidDispatch
    def test_stageTwoGeometryPolicyIsCompiledAndValidatedBeforeAndroidDispatch(self):
        geometry = (ROOT / "gesture/gesture-core/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureGeometryPolicy.kt").read_text(encoding="utf-8")
        compiler = (ROOT / "gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GestureCommandCompiler.kt").read_text(encoding="utf-8")
        validator = (ROOT / "gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GesturePolicyValidator.kt").read_text(encoding="utf-8")
        dispatcher = (ROOT / "gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/android/AndroidGestureDispatcher.kt").read_text(encoding="utf-8")
        self.assertTrue(("safeDisplayBounds(" in geometry), "Click and movement geometry must reserve the system-edge safety band")
        self.assertTrue(("DEFAULT_TAP_INSET_RATIO = 0.15f" in geometry), "Click sampling must use an inward safe region")
        self.assertTrue(("sampleTruncatedGaussianOffset(" in geometry), "Slide starts must use bounded normal-distribution sampling")
        self.assertTrue(("GAUSSIAN_TRUNCATION_SIGMAS = 3f" in geometry), "Normal sampling must be truncated at a fixed sigma bound")
        self.assertTrue(("SWIPE_DISTANCE_VARIATION_RATIO = 0.075f" in geometry), "Base swipe distance must have bounded +/-7.5% variation")
        self.assertTrue(("SPEED_PHASE_DURATION_FRACTIONS = listOf(0.15, 0.20, 0.30, 0.20, 0.15)" in geometry), "Movement geometry must have an explicit five-phase time profile")
        self.assertTrue(("GestureGeometryPolicy.safeDisplayBounds(" in compiler), "The command compiler must apply system-edge bounds before compiling clicks")
        self.assertTrue(("movement_gesture_requires_three_to_eight_motion_segments" in validator), "Validator must require a bounded multi-segment motion profile")
        self.assertTrue(("movement_gesture_speed_profile_invalid" in validator) and ("movement_gesture_speed_exceeds_limit" in validator), "Validator must reject invalid or excessive segment speeds")
        dynamics = (ROOT / "gesture/gesture-core/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureDynamicsPolicy.kt").read_text(encoding="utf-8")
        self.assertTrue(("GestureMotionMode.KINEMATIC_LIMITED" in dynamics) and ("accelerationPxPerSecondSquared" in dynamics) and ("decelerationPxPerSecondSquared" in dynamics), "Dynamics policy must support explicit kinematic acceleration/deceleration")
        self.assertTrue(("coordinate_outside_validated_safe_region" in validator), "Validator must constrain every control point to the approved region")
        self.assertTrue(("previous.continueStroke(paths[index], 0L, stroke.durationMs, stroke.willContinue)" in dispatcher), "Android dispatcher must link the same pointer with continueStroke")
        self.assertTrue(("dispatchSegment(index + 1, androidStroke)" in dispatcher), "All continuation segments must be owned by the centralized Android dispatcher")
        self.assertTrue(("if (terminalDelivered) return" in dispatcher), "One logical continued gesture must settle the registered input action once")

    def test_android_continuation_rechecks_authorization_and_only_releases_retained_pointer(self):
        dispatcher = (ROOT / "gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/android/AndroidGestureDispatcher.kt").read_text(encoding="utf-8")
        segment = dispatcher.split("fun dispatchSegment(", 1)[1].split("\n        val firstAccepted = dispatchSegment", 1)[0]
        guard = segment.index("if (!runCatching(canDispatch).getOrDefault(false))")
        release = segment.index("releaseContinuedPointer(previousStroke, index - 1)", guard)
        reject = segment.index("return false", release)
        platform = segment.index("service.dispatchGesture(description", reject)
        self.assertLess(guard, release, "A revoked command with a retained pointer must take the stationary release path")
        self.assertLess(release, reject, "Continuation rejection must release before returning")
        self.assertLess(reject, platform, "A rejected continuation must not reach Android spatial dispatch")
        release_body = dispatcher.split("fun releaseContinuedPointer(", 1)[1].split("fun dispatchSegment(", 1)[0]
        self.assertIn("AndroidGesturePathFactory.create(listOf(GesturePathCommand.MoveTo(it)))", release_body)
        self.assertIn("previousStroke.continueStroke(releasePath, 0L, 1L, false)", release_body)
        self.assertIn("service.dispatchGesture(releaseDescription", release_body)

class HistoricalGestureAccessBoundaryTest(unittest.TestCase):
    _roots = ("app/src/main/java", "business/src/main/kotlin", "core/src/main/kotlin",
              "gesture/gesture-api/src/main/kotlin", "gesture/gesture-core/src/main/kotlin",
              "gesture/gesture-runtime/src/main/kotlin", "gesture/gesture-android/src/main/kotlin")
    _runtime = "gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/"
    _android = "gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/android/"
    _app = "app/src/main/java/com/freedom/"
    _gateway = "core/src/main/kotlin/com/freedom/core/accessibility/api/AccessibilityGateway.kt"
    _api = "gesture/gesture-api/src/main/kotlin/com/freedom/gesture/api/GestureApi.kt"
    _command = "gesture/gesture-runtime/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureCommand.kt"
    _touch = re.compile(r"(?:AccessibilityNodeInfo\.)?ACTION_(?:CLICK|LONG_CLICK|SCROLL_FORWARD|SCROLL_BACKWARD)")
    _projection = re.compile("(?m)^[ \\t]*val scrollCapabilities = runCatching \\{\\s*listNode\\.actionList\\.let \\{ actions ->\\s*Pair\\(\\s*actions\\.any \\{ it\\.id == AccessibilityNodeInfo\\.ACTION_SCROLL_FORWARD \\},\\s*actions\\.any \\{ it\\.id == AccessibilityNodeInfo\\.ACTION_SCROLL_BACKWARD \\}\\s*\\)\\s*\\}\\s*\\}\\.getOrNull\\(\\)[ \\t]*$")
    _click_projection = re.compile(r"(?m)^[ \t]*val clickCapabilities = node\.actionList\.let \{ actions ->\s*Pair\(\s*actions\.any \{ it\.id == AccessibilityNodeInfo\.ACTION_CLICK \},\s*actions\.any \{ it\.id == AccessibilityNodeInfo\.ACTION_LONG_CLICK \},\s*\)\s*\}[ \t]*$")
    _node = re.compile(r"NodeAction\.(?:CLICK|LONG_CLICK|SCROLL_FORWARD|SCROLL_BACKWARD)")
    _raw = tuple(re.compile(p) for p in (r"\bGestureCommand\b", r"\bGesturePoint\b", r"\bGesturePathCommand\b",
        r"\bGestureStrokeSpec\b", r"\bGestureSpec\b", r"\bGestureDispatchPurpose\b", r"\bGestureExecutor\b",
        r"\bInterruptibleGestureExecutor\b", r"\bGestureGeometryPolicy\b", r"\.dispatchGesture\s*\("))
    _trusted = set(["app/src/main/java/com/freedom/application/gesture/GestureExecutionCoordinator.kt","app/src/main/java/com/freedom/application/gesture/GesturePolicyPipeline.kt","app/src/main/java/com/freedom/application/gesture/GestureCommandCompiler.kt","app/src/main/java/com/freedom/application/gesture/GesturePolicyValidator.kt","app/src/main/java/com/freedom/application/gesture/GestureValidationTypes.kt","app/src/main/java/com/freedom/core/accessibility/api/AccessibilityGateway.kt","app/src/main/java/com/freedom/core/accessibility/api/GestureExecutionPort.kt","app/src/main/java/com/freedom/core/accessibility/events/InputOriginClassifier.kt","app/src/main/java/com/freedom/core/accessibility/gesture/GestureCoordinateRegion.kt","app/src/main/java/com/freedom/core/accessibility/gesture/GestureCommand.kt","app/src/main/java/com/freedom/core/accessibility/gesture/GestureGeometryPolicy.kt","app/src/main/java/com/freedom/core/accessibility/gesture/GestureDynamicsPolicy.kt","app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityGateway.kt","app/src/main/java/com/freedom/adapters/accessibility/android/AndroidGesturePathFactory.kt","app/src/main/java/com/freedom/adapters/accessibility/android/AndroidGestureVisualizer.kt","app/src/main/java/com/freedom/adapters/accessibility/android/AndroidGestureDispatcher.kt","app/src/main/java/com/freedom/adapters/accessibility/android/GestureTrailOverlay.kt","core/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureCoordinateRegion.kt","core/src/main/kotlin/com/freedom/core/accessibility/events/InputOriginClassifier.kt","core/src/main/kotlin/com/freedom/core/accessibility/api/AccessibilityGateway.kt","gesture/gesture-runtime/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureCommand.kt","gesture/gesture-core/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureCoordinateRegion.kt","gesture/gesture-core/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureCommand.kt","gesture/gesture-core/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureGeometryPolicy.kt","gesture/gesture-core/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureDynamicsPolicy.kt","gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GestureExecutionCoordinator.kt","gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GesturePolicyPipeline.kt","gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GestureCommandCompiler.kt","gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GesturePolicyValidator.kt","gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GestureValidationTypes.kt","gesture/gesture-runtime/src/main/kotlin/com/freedom/core/accessibility/api/AccessibilityGateway.kt","gesture/gesture-runtime/src/main/kotlin/com/freedom/core/accessibility/api/GestureExecutionPort.kt","gesture/gesture-runtime/src/main/kotlin/com/freedom/core/accessibility/events/InputOriginClassifier.kt","gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/android/AndroidGesturePathFactory.kt","gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/android/AndroidGestureVisualizer.kt","gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/android/AndroidGestureDispatcher.kt","gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/android/GestureTrailOverlay.kt"])

    def source(self, path):
        return (ROOT / path).read_text(encoding="utf-8")

    def files(self, relative=""):
        paths = sorted({p.relative_to(ROOT).as_posix() for base in self._roots
                        for p in (ROOT / base / "com/freedom" / relative).rglob("*.kt") if p.is_file()})
        self.assertTrue(paths, "Empty source scope: " + relative)
        return paths

    def contains_all(self, source, tokens):
        for token in tokens:
            self.assertIn(token, source)

    def contains_none(self, source, tokens):
        for token in tokens:
            self.assertNotIn(token, source)

    def has_touch_action(self, source, allow_click_capabilities=False):
        source = self._projection.sub("", source)
        if allow_click_capabilities:
            source = self._click_projection.sub("", source)
        return self._touch.search(source) is not None

    # ArchitectureBoundaryTest#touchActionGuardDistinguishesOnlyBooleanScrollCapabilityReadFromActionUse
    def test_touchActionGuardDistinguishesOnlyBooleanScrollCapabilityReadFromActionUse(self):
        projection = "\n".join((
            "val scrollCapabilities = runCatching {",
            "    listNode.actionList.let { actions ->",
            "        Pair(",
            "            actions.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD },",
            "            actions.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD }",
            "        )",
            "    }",
            "}.getOrNull()",
        ))
        self.assertFalse(self.has_touch_action(projection))
        for source in ("val id = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD",
                       "import android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD",
                       projection + "\nnode.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)",
                       projection.replace("actions.any", "actions.first"),
                       projection.replace("ACTION_SCROLL_FORWARD", "ACTION_CLICK")):
            self.assertTrue(self.has_touch_action(source))

    # Only the card selector's exact boolean projection is read-only; raw action IDs,
    # other consumers, and actual node actions remain forbidden.
    def test_touchActionGuardDistinguishesBooleanCardClickCapabilityReadFromActionUse(self):
        projection = "\n".join((
            "val clickCapabilities = node.actionList.let { actions ->",
            "    Pair(",
            "        actions.any { it.id == AccessibilityNodeInfo.ACTION_CLICK },",
            "        actions.any { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK },",
            "    )",
            "}",
        ))
        self.assertFalse(self.has_touch_action(projection, allow_click_capabilities=True))
        self.assertTrue(self.has_touch_action(projection))
        for source in ("val id = AccessibilityNodeInfo.ACTION_CLICK",
                       "import android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK",
                       projection + "\nnode.performAction(AccessibilityNodeInfo.ACTION_CLICK)",
                       projection.replace("actions.any", "actions.first"),
                       projection.replace("Pair(", "listOf("),
                       projection.replace("ACTION_LONG_CLICK", "ACTION_SCROLL_FORWARD")):
            self.assertTrue(self.has_touch_action(source, allow_click_capabilities=True))

    # ArchitectureBoundaryTest#allAutomatedScreenTapsAndScrollsUseCoordinateGesturesOnly
    def test_allAutomatedScreenTapsAndScrollsUseCoordinateGesturesOnly(self):
        files = self.files()
        violations = []
        for path in files:
            source = self.source(path)
            if self.has_touch_action(source, allow_click_capabilities=(
                path == self._app + "adapters/social/momo/MomoDynamicCardSelector.kt"
            )):
                violations.append((path, "Android touch Action"))
            if self._node.search(source):
                violations.append((path, "NodeAction touch enum"))
            if re.search(r"performAction\s*\(\s*(?:AccessibilityNodeInfo\.)?ACTION_(?:CLICK|LONG_CLICK|SCROLL_FORWARD|SCROLL_BACKWARD)", source):
                violations.append((path, "performAction touch call"))
            if "performClickAndRecycle" in source:
                violations.append((path, "legacy node click helper"))
            if ".performAction(" in source and not path.endswith("/AndroidAccessibilityGateway.kt"):
                violations.append((path, "raw AccessibilityNodeInfo.performAction bypass"))
        self.assertFalse(violations)
        contract = self.source(self._gateway)
        self.assertIn("enum class NodeAction {", contract)
        actions = contract.split("enum class NodeAction {", 1)[1].split("}", 1)[0]
        self.contains_all(actions, ("FOCUS", "SET_TEXT"))
        self.assertNotIn("DISMISS", actions)
        self.assertIsNone(self._node.search(actions))
        self.assertIsNone(re.search(r"\b(?:CLICK|LONG_CLICK|SCROLL_FORWARD|SCROLL_BACKWARD)\b", actions))
        workflow = self.source(self._app + "adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt")
        nav = self.source(self._app + "adapters/accessibility/android/AccountBrowseNavigationExecutor.kt")
        self.contains_all(workflow, ("gesturePolicy.execute(", "navigationExecutor.createCoordinateTap(",
                                     "preferredBounds = closeBounds", "clickableBounds = closeTargetBounds",
                                     "popup.matchesSafePhysicalClose(freshPopup)",
                                     "socialBrowsePort.isSafePopupCloseCurrent(popup)",
                                     "inspectBoundSafetyClose(commandId) == true"))
        self.assertNotIn("NodeAction.DISMISS", workflow)
        self.assertNotIn("performNodeAction(", workflow)
        self.assertIsNone(self._node.search(workflow))
        self.contains_all(nav, ("preferredBounds: ScreenRect?", "clickableBounds: ScreenRect?",
            "intersectScreenRects(preferred, clickable, displayBounds) == null", "preferredBounds = preferred", "targetBounds = clickable"))
        self.assertIn("GestureGeometryPolicy.createTapCommands(point, targetRegion, random)", self.source(self._runtime + "GestureCommandCompiler.kt"))
        gateway = self.source(self._app + "adapters/accessibility/android/AndroidAccessibilityGateway.kt")
        self.assertIn(
            "gestureDispatcher.dispatchGesture(spec, listener, commandId, canDispatch, onPlatformDispatch)",
            gateway,
        )
        self.assertNotIn("service.dispatchGesture(", gateway)
        self.assertEqual(1, len(re.findall(r"\.performAction\(", gateway)))
        self.assertEqual([self._android + "AndroidGestureDispatcher.kt"], [p for p in files if "service.dispatchGesture(" in self.source(p)])
        self.assertNotIn("accessibilityGateway.dispatchGesture(", workflow)
        overlay = self.source(self._android + "GestureTrailOverlay.kt")
        self.assertIn("showCommand(command, renderedStrokes)", overlay)
        self.contains_none(overlay, ("showClick(", "showLegacyNodeBounds", "fun showSwipe(", "fun finishSwipe("))

    # ArchitectureBoundaryTest#kotlinNonCodeMaskingPreservesLinesAndStillFindsExecutableForbiddenSymbols
    def test_kotlinNonCodeMaskingPreservesLinesAndStillFindsExecutableForbiddenSymbols(self):
        source = "\n".join(("// GesturePoint() is documentation, not executable code",
            "/* GestureSpec() is also documentation */", 'val ordinary = "GestureExecutor()"',
            'val raw = """ GestureGeometryPolicy """', "GestureCommand()"))
        masked = mask_kotlin_non_code(source)
        self.assertEqual(source.count("\n"), masked.count("\n"))
        self.assertIsNone(re.search(r"Gesture(Point|Spec|Executor|GeometryPolicy)\b", masked))
        self.assertIsNotNone(re.search(r"\bGestureCommand\b", masked))

    # ArchitectureBoundaryTest#businessModulesCanOnlySubmitGestureIntentThroughThePolicyPipeline
    def test_businessModulesCanOnlySubmitGestureIntentThroughThePolicyPipeline(self):
        business = self.files("features") + [self._app + p for p in (
            "adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt",
            "accessibility/gesture/GestureCalibrationController.kt", "adapters/android/gestures/AndroidGestureCalibrationHost.kt")]
        business_codes = [(path, mask_kotlin_non_code(self.source(path))) for path in business]
        self.assertFalse([(path, p.pattern) for path, code in business_codes for p in self._raw if p.search(code)])
        pipeline = self.source(self._runtime + "GesturePolicyPipeline.kt")
        compiler_path = self._runtime + "GestureCommandCompiler.kt"
        compiler = self.source(compiler_path)
        stages = ("validator.validateRequest(request)", "validateExecutionContext(validatedIntentRequest.executionContext)",
                  "policyManager.select(validatedIntentRequest)", "commandCompiler.compile(validatedRequest, policyDecision)",
                  "validator.validateAndApprove(command)", "executor.execute(approvedCommand, listener)")
        positions = [pipeline.find(stage) for stage in stages]
        self.assertTrue(all(i >= 0 for i in positions))
        self.assertTrue(all(a < b for a, b in zip(positions, positions[1:])))
        self.contains_all(compiler, ("validatedRequest: ValidatedGestureRequest", "GestureCommand("))
        self.assertNotIn("GestureSpec(", pipeline)
        self.assertIn("GestureCommandCompiler.kt", self.source("gesture/gesture-runtime/build.gradle.kts"))
        self.assertFalse(list((ROOT / "app/src/main/java").rglob("GestureCommandCompiler.kt")))
        horizontal = "gesture/gesture-core/src/main/kotlin/com/freedom/core/accessibility/gesture/HorizontalSwipePolicy.kt"
        horizontal_types = {r"\bGesturePoint\b", r"\bGesturePathCommand\b", r"\bGestureStrokeSpec\b"}
        codes = {path: mask_kotlin_non_code(self.source(path)) for path in self.files()}
        self.assertFalse([(path, p.pattern) for path, code in codes.items() if path not in self._trusted
                          for p in self._raw if p.search(code) and not (path == horizontal and p.pattern in horizontal_types)])
        self.assertFalse([p for p, c in codes.items() if p != horizontal and p not in self._trusted and re.search(r"\bHorizontalSwipePolicy\b", c)])
        self.assertFalse([p for p, c in codes.items() if p not in (compiler_path, self._command) and re.search(r"\bGestureCommand\s*\(", c)])
        self.assertFalse([p for p, c in codes.items() if p not in (compiler_path, self._gateway) and re.search(r"\bGestureSpec\s*\(", c)])
        self.assertFalse([p for p, c in codes.items() if p != self._android + "AndroidGestureDispatcher.kt" and re.search(r"service\.dispatchGesture\s*\(", c)])
        contract = self.source(self._gateway)
        self.assertIn("interface AccessibilityGateway :", contract)
        self.assertNotIn("GestureExecutionPort", contract.split("interface AccessibilityGateway :", 1)[1].split("\n}", 1)[0])

    # ArchitectureBoundaryTest#gestureExecutionRequiresRuntimeOnlyValidatedAndApprovedTypes
    def test_gestureExecutionRequiresRuntimeOnlyValidatedAndApprovedTypes(self):
        self.contains_all(self.source(self._runtime + "GestureValidationTypes.kt"),
            ("internal class ValidatedGestureRequest private constructor", "internal class ApprovedGestureCommand private constructor"))
        command = self.source(self._command)
        self.assertIn("class GestureCommand internal constructor", command)
        self.assertNotIn("data class GestureCommand", command)
        self.contains_all(self.source(self._runtime + "GesturePolicyValidator.kt"),
            ("ValidatedGestureRequest.issueAfterValidation(request)", "ApprovedGestureCommand.issueAfterValidation(command)"))
        self.assertIn("approvedCommand: ApprovedGestureCommand", self.source(self._runtime + "GestureExecutionCoordinator.kt"))
        self.assertIn("GestureValidationTypes.kt", self.source("gesture/gesture-runtime/build.gradle.kts"))
        self.assertFalse([p for p in self.files() if p != self._runtime + "GesturePolicyValidator.kt"
                          and any(x in mask_kotlin_non_code(self.source(p)) for x in ("ValidatedGestureRequest.issueAfterValidation(", "ApprovedGestureCommand.issueAfterValidation("))])
        self.assertFalse([p for p in self.files("features") + self.files("adapters")
                          if re.search(r"\b(ValidatedGestureRequest|ApprovedGestureCommand)\b", mask_kotlin_non_code(self.source(p)))])

    # ArchitectureBoundaryTest#gestureApiIsTheOnlyPublicGestureEntryPoint
    def test_gestureApiIsTheOnlyPublicGestureEntryPoint(self):
        files = self.files()
        self.assertEqual([self._api], [p for p in files if re.search(r"\binterface\s+GestureApi\b", self.source(p))])
        self.assertFalse([p for p in files if re.search(r"\binterface\s+(?:GesturePolicyPort|InterruptibleGesturePolicyPort)\b", self.source(p))])
        self.assertFalse([p for p in self.files("features") if re.search(r"\b(?:GestureCommand|GestureSpec|GestureExecutor|ValidatedGestureRequest|ApprovedGestureCommand|GestureGeometryPolicy)\b", self.source(p))])


    # ArchitectureBoundaryTest#androidPlatformGestureDispatchIsConfinedToOneAdapter
    def test_androidPlatformGestureDispatchIsConfinedToOneAdapter(self):
        files = self.files()
        self.assertEqual([self._android + "AndroidGestureDispatcher.kt"],
            [p for p in files if re.search(r"\bservice\s*\.\s*dispatchGesture\s*\(", self.source(p))])
        self.assertFalse([p for p in files if p not in (self._runtime + "GestureCommandCompiler.kt", self._command)
                          and re.search(r"\bGestureCommand\s*\(", self.source(p))])

    # ArchitectureBoundaryTest#gestureApiIsTheOnlyPublicBusinessFacingGestureContract
    def test_gestureApiIsTheOnlyPublicBusinessFacingGestureContract(self):
        self.assertTrue((ROOT / self._api).is_file())
        api = self.source(self._api)
        self.contains_all(api, ("fun execute(", "fun captureContext("))
        self.assertIsNotNone(re.search(r"fun cancelActive\s*\(\s*commandId: String", api))
        self.contains_none(api, ("GestureCommand", "GestureSpec", "GesturePathCommand", "GestureGeometryPolicy",
            "GestureExecutionPort", "GestureDescription", "AccessibilityService"))
        build = self.source("gesture/gesture-api/build.gradle.kts")
        self.assertIn("com/freedom/gesture/api/GestureApi.kt", build)
        self.assertNotIn("GesturePolicyPort.kt", build)
        legacy = self.source("core/src/main/kotlin/com/freedom/core/accessibility/gesture/GesturePolicyPort.kt")
        self.assertIsNone(re.search(r"interface\s+GesturePolicyPort\b", legacy))
        self.assertIsNone(re.search(r"interface\s+InterruptibleGesturePolicyPort\b", legacy))

    # ArchitectureBoundaryTest#businessAndGestureConsumersUseOnlyTheCanonicalGestureApi
    def test_businessAndGestureConsumersUseOnlyTheCanonicalGestureApi(self):
        build = self.source("business/build.gradle.kts")
        self.assertIn('api(project(":gesture-api"))', build)
        for module in (":gesture-core", ":gesture-runtime", ":gesture-android"):
            self.assertNotIn('project("' + module + '")', build)
        consumers = self.files("features") + self.files("adapters/social") + [self._app + p for p in (
            "adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt", "adapters/android/gestures/AndroidGestureCalibrationHost.kt")]
        violations = []
        for p in consumers:
            source = self.source(p)
            if "GesturePolicyPort" in source or "InterruptibleGesturePolicyPort" in source:
                violations.append((p, "legacy public port"))
            if re.search(r"import\s+com\.freedom\.application\.gesture\.", source):
                violations.append((p, "runtime implementation import"))
            if "GestureIntentRequest" in source and not re.search(r"import\s+com\.freedom\.gesture\.api\.GestureApi", source) and not re.search(r"import\s+com\.freedom\.features\.accountbrowse\.ports\.AccountBrowseGesturePort", source):
                violations.append((p, "gesture consumer missing GestureApi dependency"))
        self.assertFalse(violations)
        composition = self.source(self._app + "app/AppCompositionRoot.kt")
        self.contains_all(composition, ("GestureRuntimeFactory.create(", "val gesturePolicy: PublicGestureApi get() = gestureRuntime"))
        ai = self.source("business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt")
        self.assertIn("gesturePolicy.cancelActive(interruptedGestureRequestId,", ai)
        self.assertIsNone(re.search(r"gesturePolicy\s+as\s+", ai))

    def test_only_command_bound_confirmed_dynamic_detail_sets_child_readiness(self):
        adapter = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt").read_text(encoding="utf-8")
        inspector = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/MomoGesturePageReadinessInspector.kt").read_text(encoding="utf-8")
        readiness = (ROOT / "core/src/main/kotlin/com/freedom/core/runtime/TargetAppReadiness.kt").read_text(encoding="utf-8")
        route = adapter.split("val browsePage = if", 1)[1].split("// One short-lived exact-command", 1)[0]
        workflow = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt").read_text(encoding="utf-8")
        self.assertIn("browsePageOwner(browsePage, commandId)", route)
        self.assertIn("accessibilityGateway.isWindowCurrent(window)", route)
        self.assertIn("activeBrowseGestureRequestId != commandId", workflow)
        self.assertIn("accountBrowseSession.detailFingerprint == page.fingerprint", workflow)
        self.assertNotIn("ownedBrowseDetailCommandConfirmed", adapter)
        self.assertNotIn("ownedBrowseDetailCommandConfirmed", inspector)
        self.assertIn("ready && (transactionChildWindowConfirmed || confirmed)", adapter)
        detail = inspector.split("if (detail.identityConfirmed) return TargetAppPageReadiness(", 1)[1].split("if (allowLocationReturn", 1)[0]
        self.assertIn(".withConfirmedBoundChild(boundChildOwnerConfirmed)", detail)
        self.assertNotIn("currentActivity.isNotBlank()", detail)
        self.assertIn("!(evidence.businessPageReady && evidence.transactionChildWindowConfirmed)", readiness)
        self.assertIn("!evidence.blockingReason.isNullOrBlank()", readiness)
