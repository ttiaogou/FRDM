import tempfile
import unittest
from pathlib import Path

from tools.architecture.verify_business_results import CONTRACT_IDS, violations


class BusinessResultsTest(unittest.TestCase):
    def setUp(self):
        self.manifest = {
            "schema": 1,
            "capabilities": {key: ["Trace"] for key in CONTRACT_IDS},
            "trace_suites": ["Trace"],
            "accepted_cases": {"Trace": ["normal", "recovery"]},
            "golden_closures": {
                "private": {"suite": "Trace", "case": "normal"},
                "greetings": {"suite": "Trace", "case": "normal"},
                "browse": {"suite": "Trace", "case": "normal"},
            },
        }

    def check(self, xml):
        with tempfile.TemporaryDirectory() as directory:
            report = Path(directory) / "TEST-Trace.xml"
            report.write_text(xml, encoding="utf-8")
            return violations(self.manifest, [report])

    def test_passed_scenarios_not_file_contents_are_required(self):
        self.assertEqual([], self.check(
            '<testsuite><testcase classname="new.package.Trace" name="normal"/>'
            '<testcase classname="new.package.Trace" name="recovery"/></testsuite>'))

    def test_missing_skipped_and_failed_scenarios_block(self):
        for body in ("", '<testcase classname="Trace" name="recovery"><skipped/></testcase>',
                     '<testcase classname="Trace" name="recovery"><failure/></testcase>'):
            with self.subTest(body=body):
                self.assertTrue(self.check(
                    '<testsuite><testcase classname="Trace" name="normal"/>' + body + '</testsuite>'))

    def test_missing_contract_and_reports_block(self):
        del self.manifest["capabilities"]["media"]
        issues = violations(self.manifest, [])
        self.assertIn("Missing or unexpected capability IDs", issues)
        self.assertIn("Required business suite not executed: Trace", issues)
