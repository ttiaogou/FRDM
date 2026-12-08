"""A10: independent failure boundaries of the test infrastructure."""
from pathlib import Path
import tempfile
import unittest
import xml.etree.ElementTree as ET

import verify


class EngineeringDeliveryTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.expected = {("Suite", "first"), ("Suite", "second")}

    def report(self, cases):
        suite = ET.Element("testsuite")
        for name, outcome in cases:
            case = ET.SubElement(suite, "testcase", classname="Suite", name=name)
            if outcome:
                ET.SubElement(case, outcome)
        ET.ElementTree(suite).write(self.root / "TEST-Suite.xml")

    def test_inventory_rejects_missing_and_unregistered_sources(self):
        expected = ["gesture/test/Required.kt"]
        self.assertEqual([], verify.inventory_violations(expected, expected))
        issues = verify.inventory_violations(
            ["app/src/test/java/Unexpected.kt", "gesture/api/Production.kt"], expected)
        self.assertEqual(2, len(issues))
        self.assertTrue(any("Unregistered" in issue for issue in issues))
        self.assertTrue(any("Missing" in issue for issue in issues))

    def test_required_results_pass(self):
        self.report([("first", None), ("second", None)])
        self.assertEqual([], verify.report_violations(self.root, self.expected))

    def test_missing_report_or_case_fails(self):
        self.assertTrue(verify.report_violations(self.root, self.expected))
        self.report([("first", None)])
        self.assertIn("Required case did not execute: Suite.second",
                      verify.report_violations(self.root, self.expected))

    def test_failure_error_skip_duplicate_and_unknown_fail(self):
        for outcome in ("failure", "error", "skipped"):
            with self.subTest(outcome=outcome):
                self.report([("first", outcome), ("second", None)])
                self.assertTrue(verify.report_violations(self.root, self.expected))
        self.report([("first", None), ("first", None), ("second", None)])
        self.assertIn("Duplicate execution: Suite.first",
                      verify.report_violations(self.root, self.expected))
        self.report([("first", None), ("second", None), ("unexpected", None)])
        self.assertIn("Unregistered executed case: Suite.unexpected",
                      verify.report_violations(self.root, self.expected))

    def test_malformed_report_fails(self):
        (self.root / "TEST-Suite.xml").write_text("<invalid", encoding="utf-8")
        self.assertTrue(any("Unreadable" in issue for issue in
                            verify.report_violations(self.root, self.expected)))

    def test_one_source_can_register_multiple_gradle_suites(self):
        report_dir = self.root / "reports"
        report_dir.mkdir()
        for suite_name, case_name in (("FirstSuite", "alpha"), ("SecondSuite", "beta")):
            suite = ET.Element("testsuite")
            ET.SubElement(suite, "testcase", classname=suite_name, name=case_name)
            ET.ElementTree(suite).write(report_dir / f"TEST-{suite_name}.xml")
        data = {"gradle": [{
            "path": "ocr-plugin/src/test/java/Protection.kt",
            "owner": "A08",
            "report": "reports",
            "suites": [
                {"suite": "FirstSuite", "cases": ["alpha"]},
                {"suite": "SecondSuite", "cases": ["beta"]},
            ],
        }]}
        self.assertEqual([], verify.require_gradle_results(self.root, data))
