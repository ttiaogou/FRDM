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
                "private": {"suite": "PrivateTrace", "case": "private"},
                "greetings": {"suite": "GreetingsTrace", "case": "greetings"},
                "browse": {"suite": "BrowseTrace", "case": "browse"},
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
            '<testcase classname="new.package.Trace" name="recovery"/>'
            '<testcase classname="new.package.PrivateTrace" name="private"/>'
            '<testcase classname="new.package.GreetingsTrace" name="greetings"/>'
            '<testcase classname="new.package.BrowseTrace" name="browse"/></testsuite>'))

    def test_missing_skipped_and_failed_scenarios_block(self):
        for body in ("", '<testcase classname="Trace" name="recovery"><skipped/></testcase>',
                     '<testcase classname="Trace" name="recovery"><failure/></testcase>'):
            with self.subTest(body=body):
                self.assertTrue(self.check(
                    '<testsuite><testcase classname="Trace" name="normal"/>'
                    '<testcase classname="PrivateTrace" name="private"/>'
                    '<testcase classname="GreetingsTrace" name="greetings"/>'
                    '<testcase classname="BrowseTrace" name="browse"/>' + body + '</testsuite>'))

    def test_missing_contract_and_reports_block(self):
        del self.manifest["capabilities"]["media"]
        issues = violations(self.manifest, [])
        self.assertIn("Missing or unexpected capability IDs", issues)
        self.assertIn("Required business suite not executed: Trace", issues)

    def test_fault_injection_each_golden_closure_blocks_delivery(self):
        base = (
            '<testcase classname="Trace" name="normal"/>'
            '<testcase classname="Trace" name="recovery"/>'
            '<testcase classname="PrivateTrace" name="private"/>'
            '<testcase classname="GreetingsTrace" name="greetings"/>'
            '<testcase classname="BrowseTrace" name="browse"/>'
        )
        for suite, method in (("PrivateTrace", "private"),
                              ("GreetingsTrace", "greetings"),
                              ("BrowseTrace", "browse")):
            with self.subTest(suite=suite):
                mutated = base.replace(
                    f'<testcase classname="{suite}" name="{method}"/>',
                    f'<testcase classname="{suite}" name="{method}"><failure/></testcase>',
                )
                self.assertTrue(self.check(f"<testsuite>{mutated}</testsuite>"))

    def test_fault_injection_cannot_alias_three_closures_to_one_test(self):
        self.manifest["golden_closures"]["greetings"] = self.manifest["golden_closures"]["private"]
        self.assertIn(
            "Golden closures must have one distinct suite/case entry per closure",
            self.check('<testsuite><testcase classname="Trace" name="normal"/></testsuite>'),
        )
