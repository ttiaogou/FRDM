"""Require the gesture geometry and dynamics behavior cases to execute in this Gradle run."""
import argparse
from pathlib import Path
import xml.etree.ElementTree as ET


REQUIRED_CASES = {
    "GestureGeometryPolicyTest": {
        "safeTapSamplingStaysInsideTheVerifiedIntersection",
        "verticalSwipeStaysBoundedAndKeepsOneContinuousFivePhaseStroke",
    },
    "GestureDynamicsPolicyTest": {
        "trajectoryFamiliesProduceBoundedContinuousPlans",
        "infeasibleKinematicConstraintsAreRejected",
    },
    "HorizontalSwipePolicyTest": {
        "bothDirectionsStayBoundedAndMeetMinimumDistance",
        "invalidConfigurationIsRejectedWithoutFallbackGeometry",
    },
}


def violations(report_root: Path) -> list[str]:
    issues = []
    reports = sorted(report_root.rglob("TEST-*.xml")) if report_root.exists() else []
    if not reports:
        return ["Gesture Core test reports are missing; Gradle may have reported NO-SOURCE"]

    observed = {suite: set() for suite in REQUIRED_CASES}
    for report in reports:
        try:
            root = ET.parse(report).getroot()
        except (OSError, ET.ParseError) as error:
            issues.append(f"Unreadable Gesture Core test report {report}: {error}")
            continue
        for case in root.iter("testcase"):
            suite = case.get("classname", "").rsplit(".", 1)[-1]
            method = case.get("name", "")
            if suite not in REQUIRED_CASES or method not in REQUIRED_CASES[suite]:
                continue
            key = suite + "." + method
            if method in observed[suite]:
                issues.append("Required gesture behavior case ran more than once: " + key)
                continue
            observed[suite].add(method)
            if case.find("failure") is not None or case.find("error") is not None:
                issues.append("Required gesture behavior case failed: " + key)
            elif case.find("skipped") is not None:
                issues.append("Required gesture behavior case was skipped: " + key)

    for suite, methods in REQUIRED_CASES.items():
        for method in sorted(methods - observed[suite]):
            issues.append("Required gesture behavior case did not execute: " + suite + "." + method)
    return issues


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[2])
    args = parser.parse_args()
    issues = violations(args.root / "gesture/gesture-core/build/test-results/test")
    if issues:
        for issue in issues:
            print("GESTURE_BEHAVIOR_BLOCKED:", issue)
        return 1
    print("GESTURE_BEHAVIOR_PASSED: six required geometry and dynamics behavior cases executed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
