"""A06: gesture safety result-gate verification.

Migrated active tests from the frozen PP-DEV baseline.
The original geometry checks are retained; runtime report evidence is independently required.
"""
import re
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
        workflow = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt").read_text(encoding="utf-8")
        callbacks = list(re.compile("gesturePolicy\\.execute\\((tap\\.request|gestureRequest)\\) \\{ result ->").finditer(workflow))
        self.assertEqual(6, len(callbacks))
        for match in callbacks:
            callbackStart = workflow[((match.end() - 1) + 1):].lstrip()
            self.assertTrue(callbackStart.startswith("if (!isCurrentBrowseCallback(callbackGeneration, callbackEpoch)"))
            self.assertTrue(("return@execute" in callbackStart.split("activeBrowseGestureRequestId = null", 1)[0]))
        exit = workflow.split("internal fun suspendForPageExit() {", 1)[-1].split("private fun addLog", 1)[0]
        self.assertTrue(("invalidateBrowseCallbacks()" in exit))
        self.assertTrue(("accountBrowseTask.suspendForPageExit()" in exit))
        self.assertFalse(("resetAccountBrowseSession()" in exit))
