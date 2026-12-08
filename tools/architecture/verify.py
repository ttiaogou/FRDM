#!/usr/bin/env python3
"""Main's single architecture gate and required-test evidence entry."""
import argparse
import json
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
LEDGER = "docs/audits/TEST-OWNERSHIP-LEDGER.json"


def test_source(path):
    p = Path(path)
    if p.suffix == ".py":
        return (p.name.startswith("test_") or
                (p.parent.as_posix() == "tools/architecture" and p.name != "verify.py"))
    return p.suffix in {".kt", ".java"} and any(
        part == "test" or part.startswith(("testDebug", "testRelease", "androidTest", "testFixtures"))
        for part in p.parts[:-1])


def inventory_violations(paths, registered):
    actual = {p for p in paths if test_source(p)}
    expected = set(registered)
    return ([f"Unregistered test source: {p}" for p in sorted(actual - expected)] +
            [f"Missing registered test source: {p}" for p in sorted(expected - actual)])


def registered_tests(root):
    data = json.loads((root / LEDGER).read_text(encoding="utf-8"))
    entries = data["gradle"] + data["python"]
    paths = [e["path"] for e in entries]
    if not entries or len(paths) != len(set(paths)):
        raise ValueError("Empty or duplicate test registration")
    for entry in entries:
        if not entry["cases"] or len(entry["cases"]) != len(set(entry["cases"])):
            raise ValueError("Empty or duplicate registered cases: " + entry["path"])
        owner = entry["owner"]
        if not re.fullmatch(r"B0[1-7]|A0[1-9]|A10|PENDING", owner):
            raise ValueError("Invalid test ownership: " + entry["path"])
        if owner == "PENDING" and not entry.get("reason"):
            raise ValueError("Undocumented pending ownership: " + entry["path"])
    return data


def require_inventory(root, data):
    paths = subprocess.check_output(
        ["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard"], cwd=root
    ).decode("utf-8").split("\0")
    entries = data["gradle"] + data["python"]
    expected = [e["path"] for e in entries]
    issues = inventory_violations(paths, expected)
    for entry in entries:
        if not (root / entry["path"]).is_file():
            issues.append("Missing source on disk: " + entry["path"])
    for entry in data["python"]:
        source = (root / entry["path"]).read_text(encoding="utf-8")
        actual = set(re.findall(r"^    def (test_\w+)\(", source, re.M))
        if actual != set(entry["cases"]):
            issues.append("Python test case registration mismatch: " + entry["path"])
    return issues


def report_violations(report_dir, expected):
    reports = sorted(report_dir.rglob("TEST-*.xml"))
    if not reports:
        return [f"Missing Gradle reports: {report_dir}"]
    issues, seen = [], set()
    for report in reports:
        try:
            xml = ET.parse(report).getroot()
        except (OSError, ET.ParseError) as error:
            issues.append(f"Unreadable report {report}: {error}")
            continue
        for case in xml.iter("testcase"):
            key = (case.get("classname"), case.get("name"))
            label = ".".join(str(x) for x in key)
            if key in seen:
                issues.append("Duplicate execution: " + label)
            seen.add(key)
            if key not in expected:
                issues.append("Unregistered executed case: " + label)
            if any(case.find(tag) is not None for tag in ("failure", "error", "skipped")):
                issues.append("Failed, errored or skipped case: " + label)
    for key in sorted(expected - seen):
        issues.append("Required case did not execute: " + ".".join(key))
    return issues


def require_gradle_results(root, data):
    reports = {}
    for entry in data["gradle"]:
        expected = reports.setdefault(entry["report"], set())
        keys = {(entry["suite"], case) for case in entry["cases"]}
        if expected & keys:
            raise ValueError("Duplicate Gradle case registration: " + entry["suite"])
        expected.update(keys)
    if not reports:
        return ["No registered Gradle report requirements"]
    return [issue for directory, expected in reports.items()
            for issue in report_violations(root / directory, expected)]


def gesture_sources(root):
    gesture = root / "gesture"
    sources = sorted(p for name in ("api", "algorithm", "execution", "android")
                     for p in (gesture / name).rglob("*.kt"))
    assert sources, "No production source"
    for name in ("api", "algorithm", "execution", "android"):
        assert any((gesture / name) in p.parents for p in sources), f"Missing gesture source boundary: {name}"
    return sources


def module_boundaries(root, sources):
    gesture = root / "gesture"
    allowed = ("com.freedom.core.accessibility.api.", "com.freedom.core.accessibility.gesture.",
               "com.freedom.application.gesture.", "com.freedom.gesture.api.",
               "com.freedom.adapters.accessibility.android.")
    for p in sources:
        source = p.read_text(encoding="utf-8")
        for imp in re.findall(r"^import (com\.freedom\.[^\n]+)", source, re.M):
            assert imp.startswith(allowed), f"External dependency: {p}: {imp}"
        assert not re.search(r"\b(TaskLease|TaskCoordinator|TaskScheduler|RunMode|TargetAppReadinessController|InputOriginClassifier|BusinessCycleOrigin)\b", source), p
        if (gesture / "algorithm") in p.parents:
            assert not re.search(r"^import android\.", source, re.M), p
    build = (gesture / "build.gradle.kts").read_text(encoding="utf-8")
    assert not re.search(r"\bproject\s*\(", build), "External project dependency"


def gesture_safety(root, sources):
    dispatcher = root / "gesture/android/AndroidGestureDispatcher.kt"
    assert dispatcher in sources, "Missing physical dispatch owner"
    for p in sources:
        source = p.read_text(encoding="utf-8")
        if p != dispatcher:
            assert not re.search(r"\bservice\.dispatchGesture\s*\(", source), p
        assert not re.search(r"\b(ACTION_CLICK|ACTION_LONG_CLICK|ACTION_SCROLL_FORWARD|ACTION_SCROLL_BACKWARD|GLOBAL_ACTION_BACK)\b", source), p
    assert (root / "gesture/test/GestureStandaloneTest.kt").exists(), "Missing B04 tests"


def architecture(root):
    sources = gesture_sources(root)
    module_boundaries(root, sources)
    gesture_safety(root, sources)
    accessibility = root / "accessibility"
    if not accessibility.is_dir():
        raise AssertionError("Missing accessibility module")
    build = accessibility / "build.gradle.kts"
    manifest = accessibility / "AndroidManifest.xml"
    service = accessibility / "service/FreedomAccessibilityService.kt"
    config = accessibility / "src/main/res/xml/accessibility_service_config.xml"
    query = accessibility / "query/WindowQuery.kt"
    budget = accessibility / "query/ReadBudget.kt"
    for path in (build, manifest, service, config, query, budget):
        if not path.is_file():
            raise AssertionError(f"Missing accessibility boundary: {path}")
    build_text = build.read_text(encoding="utf-8")
    if re.search(r"project\s*\(", build_text):
        raise AssertionError("Accessibility module may not depend on a project")
    service_text = service.read_text(encoding="utf-8")
    if re.search(r"dispatchGesture|performAction|performGlobalAction|GLOBAL_ACTION_BACK|ACTION_CLICK|ACTION_SCROLL", service_text):
        raise AssertionError("Accessibility foundation must not execute gestures or node actions")
    assert not re.search(r"\b(?:AccessibilityNodeInfo|AccessibilityWindowInfo|getRootInActiveWindow|service\.windows)\b", service_text), "Window/node access must stay in query"
    manifest_text = manifest.read_text(encoding="utf-8")
    if manifest_text.count("BIND_ACCESSIBILITY_SERVICE") != 1 or manifest_text.count("FreedomAccessibilityService") != 1:
        raise AssertionError("Accessibility service registration must be unique")
    for source in accessibility.rglob("*.kt"):
        text = source.read_text(encoding="utf-8")
        if re.search(r"import com\.freedom\.(app|gesture|features)\.", text):
            raise AssertionError(f"Accessibility foundation has a reverse dependency: {source}")
    observation(root)


def observation(root):
    module = root / "observation"
    assert module.is_dir(), "Missing independent observation module"
    approved = {"api", "event", "logging", "incident", "metrics", "storage", "export", "presentation", "test"}
    sources = sorted(module.rglob("*.kt"))
    assert sources, "No observation sources"
    for source in sources:
        relative = source.relative_to(module)
        assert relative.parts[0] in approved, f"Observation source outside approved ownership: {relative}"
        if relative.parts[0] != "test":
            text = source.read_text(encoding="utf-8")
            for imported in re.findall(r"^import (com\.freedom\.[^\n]+)", text, re.M):
                assert imported.startswith("com.freedom.observation."), f"Observation reverse dependency: {relative}: {imported}"
    for directory in (module / name for name in approved if (module / name).exists()):
        if directory.name != "test":
            assert any(directory.rglob("*.kt")), f"Empty observation ownership directory: {directory.name}"
    build = (module / "build.gradle.kts").read_text(encoding="utf-8")
    assert "implementation(project(" not in build and "api(project(" not in build, "Observation must not depend on host modules"
    settings = (root / "settings.gradle.kts").read_text(encoding="utf-8")
    assert '":observation"' in settings, "Observation module is not registered"
    api_sources = sorted((module / "api").rglob("*.kt"))
    api_text = "\n".join(path.read_text(encoding="utf-8") for path in api_sources)
    write_entries = re.findall(r"\bfun\s+(submit|write|log|record|emit|track|captureException|submitMetric)\s*\(", api_text)
    assert write_entries == ["submit"], f"Observation write boundary must be unique: {write_entries}"
    assert (module / "test" / "ObservationTest.kt").is_file(), "Missing B05 observation contract tests"
    manifest = module / "src/main/AndroidManifest.xml"
    if manifest.exists():
        assert not re.search(r"<uses-permission\b", manifest.read_text(encoding="utf-8"), re.I), "Observation must not add permissions"

    app_sources = list((root / "app/src/main").rglob("*.kt"))
    connected = [path.relative_to(root).as_posix() for path in app_sources
                 if "com.freedom.observation" in path.read_text(encoding="utf-8")]
    assert connected == ["app/src/main/java/com/freedom/MainActivity.kt"], f"Observation host access spread: {connected}"
    activity = (root / "app/src/main/java/com/freedom/MainActivity.kt").read_text(encoding="utf-8")
    assert "ACTION_CREATE_DOCUMENT" in activity and "Observation.forProcess(" in activity
    assert "setDefaultUncaughtExceptionHandler" in api_text and "previous.uncaughtException(" in api_text
    assert "setDefaultUncaughtExceptionHandler" not in activity and "observation.close()" not in activity, "Observation lifetime must not belong to Activity"
    assert "implementation project(':observation')" in (root / "app/build.gradle").read_text(encoding="utf-8")
    app_manifest = (root / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    assert not re.search(r"<uses-permission\b[^>]*(?:INTERNET|READ_EXTERNAL_STORAGE|WRITE_EXTERNAL_STORAGE|MANAGE_EXTERNAL_STORAGE)",
                         app_manifest, re.I), "Observation integration must not add broad storage/network permissions"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--gradle-results", action="store_true")
    args = parser.parse_args()
    data = registered_tests(ROOT)
    issues = require_inventory(ROOT, data)
    if args.gradle_results:
        issues += require_gradle_results(ROOT, data)
    else:
        architecture(ROOT)
    if issues:
        for issue in issues:
            print("BLOCKED:", issue)
        return 1
    print("Required Gradle test evidence passed" if args.gradle_results
          else "Main architecture and test source admission passed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
