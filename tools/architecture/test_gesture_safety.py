"""A06: gesture safety result-gate verification.

Migrated active tests from the frozen PP-DEV baseline.
The existing architecture scanner and Kotlin gesture behavior tests remain unchanged.
"""
import tempfile
import unittest
from pathlib import Path

from tools.architecture.verify_gesture_behavior_results import REQUIRED_CASES, violations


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

