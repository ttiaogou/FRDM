"""Require the gesture geometry and dynamics behavior cases to execute in this Gradle run."""
import argparse
from pathlib import Path
import xml.etree.ElementTree as ET


REQUIRED_CASES = {
    "GestureGeometryPolicyTest": {
        "safeTapSamplingStaysInsideTheVerifiedIntersection",
        "verticalSwipeStaysBoundedAndKeepsOneContinuousFivePhaseStroke",
        "safeDisplayBoundsReserveConservativeSystemEdgeBands",
        "tapStrokeRejectsPointsOutsideTheInwardSafeRegion",
    },
    "GestureDynamicsPolicyTest": {
        "trajectoryFamiliesProduceBoundedContinuousPlans",
        "infeasibleKinematicConstraintsAreRejected",
        "axisConstraintRejectsIncompatibleDirection",
        "kinematicModeHonorsStartPeakReleaseAndAccelerationConstraints",
        "failedPauseDistributionRejectsTheSwipeInsteadOfFallingBackToFixedDuration",
        "touchProfileIsValidatedButAccessibilityCapabilityRemainsExplicitlyUnsupported",
    },
    "HorizontalSwipePolicyTest": {
        "bothDirectionsStayBoundedAndMeetMinimumDistance",
        "invalidConfigurationIsRejectedWithoutFallbackGeometry",
        "seededHorizontalGeometryIsRepeatable",
    },
}

RUNTIME_REQUIRED_CASES = {
    "GestureRuntimeProtectionTest": {
        "invalidIntentIsRejectedWithoutCallingExecutor",
        "validatorRejectsBezierControlPointOutsideCompiledSafeRegion",
        "requestIsRejectedWhenDisplayRotationChangesAfterCoordinateCapture",
        "capturedGestureContextRetainsTheCurrentTaskLeaseAndRejectsAfterTransfer",
        "rejectsWhenDisplayCoordinateSnapshotChangedAfterRequestValidation",
        "rejectsWhenLiveDisplayMetricsCannotBeRead",
        "visualizationMustBeReadyBeforeDispatch",
        "exactCommandIsShownBeforeDispatchAndCompletionIsReported",
        "concurrentGesturesAreDispatchedInFifoOrder",
        "queuedGestureIsRejectedWhenItsTaskLeaseIsTransferredBeforeDispatch",
        "queuedGestureCanBeCancelledWithoutAffectingActiveGesture",
        "drainWatchdogDoesNotReleaseSerialSlotUntilLatePlatformCallbackArrives",
    },
}


def violations(report_root: Path, required_cases=REQUIRED_CASES, label="Gesture Core") -> list[str]:
    issues = []
    reports = sorted(report_root.rglob("TEST-*.xml")) if report_root.exists() else []
    if not reports:
        return [f"{label} test reports are missing; Gradle may have reported NO-SOURCE"]

    observed = {suite: set() for suite in required_cases}
    for report in reports:
        try:
            root = ET.parse(report).getroot()
        except (OSError, ET.ParseError) as error:
            issues.append(f"Unreadable {label} test report {report}: {error}")
            continue
        for case in root.iter("testcase"):
            suite = case.get("classname", "").rsplit(".", 1)[-1]
            method = case.get("name", "")
            if suite not in required_cases or method not in required_cases[suite]:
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

    for suite, methods in required_cases.items():
        for method in sorted(methods - observed[suite]):
            issues.append("Required gesture behavior case did not execute: " + suite + "." + method)
    return issues


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[2])
    args = parser.parse_args()
    issues = violations(args.root / "gesture/gesture-core/build/test-results/test")
    issues += violations(args.root / "gesture/gesture-runtime/build/test-results/test",
                         RUNTIME_REQUIRED_CASES, "Gesture Runtime")
    if issues:
        for issue in issues:
            print("GESTURE_BEHAVIOR_BLOCKED:", issue)
        return 1
    print("GESTURE_BEHAVIOR_PASSED: 25 required geometry, dynamics and runtime behavior cases executed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
