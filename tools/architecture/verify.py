#!/usr/bin/env python3
"""Main's single architecture gate: physical gesture module boundary and unique dispatch."""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[2]
gesture = root / "gesture"
sources = sorted(p for name in ("api", "algorithm", "execution", "android")
                 for p in (gesture / name).rglob("*.kt"))
assert sources, "No production source"
allowed = ("com.freedom.core.accessibility.api.", "com.freedom.core.accessibility.gesture.",
           "com.freedom.application.gesture.", "com.freedom.gesture.api.",
           "com.freedom.adapters.accessibility.android.")
for p in sources:
    source = p.read_text(encoding="utf-8")
    for imp in re.findall(r"^import (com\.freedom\.[^\n]+)", source, re.M):
        assert imp.startswith(allowed), f"External dependency: {p}: {imp}"
    assert not re.search(r"\b(TaskLease|TaskCoordinator|TaskScheduler|RunMode|TargetAppReadinessController|InputOriginClassifier|BusinessCycleOrigin)\b", source), p
    if p.parent.name == "algorithm":
        assert not re.search(r"^import android\.", source, re.M), p
    if p.name != "AndroidGestureDispatcher.kt":
        assert not re.search(r"\bservice\.dispatchGesture\s*\(", source), p
    assert not re.search(r"\b(ACTION_CLICK|ACTION_LONG_CLICK|ACTION_SCROLL_FORWARD|ACTION_SCROLL_BACKWARD|GLOBAL_ACTION_BACK)\b", source), p
assert (gesture / "test" / "GestureStandaloneTest.kt").exists(), "Missing B04 tests"
assert "implementation(project(" not in (gesture / "build.gradle.kts").read_text(), "External project dependency"
print("Gesture architecture gate passed")
