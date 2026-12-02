"""Require executed successful business regression evidence, not source hashes."""
import argparse
import json
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
MANIFEST = Path(__file__).with_name("business_capability_evidence.json")
CONTRACT_IDS = frozenset(("entry", "gesture", "ownership", "private", "greetings",
                         "browse", "identity", "ocr", "reply", "media", "recovery", "storage", "diagnostics"))
GOLDEN_CLOSURE_IDS = frozenset(("private", "greetings", "browse"))
REPORT_ROOTS = ("core", "business", "gesture/gesture-core", "gesture/gesture-runtime", "app", "ocr-plugin")


def violations(manifest, reports):
    issues = []
    capabilities = manifest.get("capabilities", {})
    if manifest.get("schema") != 1 or set(capabilities) != CONTRACT_IDS:
        issues.append("Missing or unexpected capability IDs")
    required = set(manifest.get("trace_suites", []))
    if not required:
        issues.append("No behavior trace suites mapped")
    accepted = manifest.get("accepted_cases", {})
    if not accepted:
        issues.append("No device-accepted scenarios mapped")
    required.update(accepted)
    # Component evidence supplements the three golden closures; it is not device acceptance.
    component_cases = manifest.get("component_cases", {})
    if not isinstance(component_cases, dict) or not component_cases:
        issues.append("No component behavior scenarios mapped")
        component_cases = {}
    required.update(component_cases)
    golden = manifest.get("golden_closures", {})
    if set(golden) != GOLDEN_CLOSURE_IDS:
        issues.append("Golden closure mapping must contain exactly private, greetings and browse")
    golden_entries = set()
    for closure, mapping in golden.items():
        if not isinstance(mapping, dict) or not mapping.get("suite") or not mapping.get("case"):
            issues.append("Invalid golden closure mapping: " + closure)
            continue
        golden_entries.add((mapping["suite"], mapping["case"]))
        required.add(mapping["suite"])
    if len(golden_entries) != len(GOLDEN_CLOSURE_IDS):
        issues.append("Golden closures must have one distinct suite/case entry per closure")
    for capability, suites in capabilities.items():
        if not suites or len(set(suites)) != len(suites):
            issues.append("Empty or duplicate capability mapping: " + capability)
        required.update(suites)
    executed = {}
    for report in reports:
        try:
            root = ET.parse(report).getroot()
        except (OSError, ET.ParseError) as error:
            issues.append(f"Unreadable test report {report}: {error}")
            continue
        for suite in root.iter("testsuite"):
            if any(int(suite.get(key, "0")) for key in ("failures", "errors")):
                issues.append("Failed suite: " + suite.get("name", str(report)))
        for case in root.iter("testcase"):
            name = case.get("classname", "").rsplit(".", 1)[-1]
            method = case.get("name", "")
            if not name or not method:
                issues.append("Test report missing case identity: " + str(report))
                continue
            if any(case.find(tag) is not None for tag in ("failure", "error")):
                issues.append(f"Failed case: {name}.{method}")
                continue
            if case.find("skipped") is not None:
                if name in required:
                    issues.append(f"Required suite contains skipped case: {name}.{method}")
                continue
            executed.setdefault(name, set()).add(method)
    for name in sorted(required):
        if not executed.get(name):
            issues.append("Required business suite not executed: " + name)
    for name, methods in accepted.items():
        if not methods or len(set(methods)) != len(methods):
            issues.append("Empty or duplicate accepted scenario mapping: " + name)
        for method in methods:
            if method not in executed.get(name, set()):
                issues.append(f"Required accepted scenario not passed: {name}.{method}")
    for name, methods in component_cases.items():
        if not isinstance(methods, list) or not methods or len(set(methods)) != len(methods):
            issues.append("Empty or duplicate component scenario mapping: " + name)
            continue
        for method in methods:
            if method not in executed.get(name, set()):
                issues.append(f"Required component scenario not passed: {name}.{method}")
    for closure, mapping in golden.items():
        if not isinstance(mapping, dict):
            continue
        suite = mapping.get("suite")
        case = mapping.get("case")
        if suite and case and case not in executed.get(suite, set()):
            issues.append(f"Required golden closure not passed: {closure}={suite}.{case}")
    return issues


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=Path, default=ROOT)
    args = parser.parse_args()
    reports = sorted({p for module in REPORT_ROOTS
                      for p in (args.root / module / "build/test-results").rglob("TEST-*.xml")})
    manifest = json.loads(MANIFEST.read_text(encoding="utf-8"))
    issues = violations(manifest, reports)
    if issues:
        for issue in issues:
            print("BUSINESS_REGRESSION_BLOCKED:", issue)
        return 1
    print(f"BUSINESS_CAPABILITY_EVIDENCE_PASSED: {len(reports)} current-run reports, "
          f"{len(manifest['capabilities'])} capability groups")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
