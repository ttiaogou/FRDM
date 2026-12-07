#!/usr/bin/env python3
"""Static architecture guardrails for the Freedom modular Android project.

Uses only the Python standard library so it can run before Gradle/Android SDK setup.
This is a source-level guard, not a substitute for Kotlin compilation or Gradle dependency
resolution; those are exercised by the Android build job.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
from pathlib import Path
from collections import Counter
from functools import lru_cache
from types import MappingProxyType
from typing import Iterable, Mapping
from xml.etree import ElementTree

EXPECTED_MODULES = {
    ":app",
    ":business",
    ":core",
    ":gesture-api",
    ":gesture-core",
    ":gesture-runtime",
    ":gesture-android",
    ":ocr-plugin-api",
    ":ocr-plugin",
}

# Explicitly document the allowed Gradle project-dependency direction.
ALLOWED_PROJECT_DEPENDENCIES = {
    ":app": {":business", ":core", ":gesture-api", ":gesture-runtime", ":gesture-android", ":ocr-plugin-api"},
    ":business": {":core", ":gesture-api"},
    ":core": set(),
    ":gesture-api": {":core"},
    ":gesture-core": {":core"},
    ":gesture-runtime": {":core", ":gesture-api", ":gesture-core"},
    ":gesture-android": {":core", ":gesture-runtime"},
    # The tiny AIDL/Parcelable API is shared; the OCR application itself remains separately installed.
    ":ocr-plugin-api": set(),
    ":ocr-plugin": {":ocr-plugin-api"},
}

RUNTIME_SOURCE_PREFIX = "gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/"
COMPILER_PATH = RUNTIME_SOURCE_PREFIX + "GestureCommandCompiler.kt"
VALIDATOR_PATH = RUNTIME_SOURCE_PREFIX + "GesturePolicyValidator.kt"
COMMAND_MODEL_PATH = "gesture/gesture-runtime/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureCommand.kt"
GESTURE_SPEC_PATH = "core/src/main/kotlin/com/freedom/core/accessibility/api/AccessibilityGateway.kt"
ANDROID_DISPATCHER_PATH = "gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/android/AndroidGestureDispatcher.kt"

# Kotlin comments and literals are blanked before scanning to avoid false positives from
# documentation, diagnostics, and test fixture strings while preserving line positions.
_KOTLIN_NON_CODE = re.compile(
    r'"""[\s\S]*?"""|/\*[\s\S]*?\*/|//[^\n]*|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'',
    re.MULTILINE,
)



def agents_integrity_violations(root: Path) -> list[str]:
    """Verify the indexed AGENTS archive, its manifest, and the active ordered fragments."""
    agent_dir = root / "docs/agent"
    manifest_path = agent_dir / "INTEGRITY.json"
    if not manifest_path.is_file():
        return ["AGENTS integrity: docs/agent/INTEGRITY.json is missing"]

    try:
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, UnicodeError, json.JSONDecodeError) as error:
        return [f"AGENTS integrity: invalid manifest: {error}"]
    if not isinstance(manifest, dict):
        return ["AGENTS integrity: manifest must be a JSON object"]

    originals = manifest.get("originals")
    global_constraints = manifest.get("global_constraints")
    parts = manifest.get("parts")
    active = manifest.get("active_manual")
    if (not isinstance(originals, list) or not isinstance(global_constraints, dict)
            or not isinstance(parts, list) or not isinstance(active, dict)
            or not all(isinstance(entry, dict) for entry in originals + parts)):
        return ["AGENTS integrity: manifest originals, global constraints, parts, or active_manual is invalid"]

    expected_originals = [
        "docs/agent/source/Freedom_按需执行索引.original.md",
        "docs/agent/source/Android_无障碍落地开发手册.original.md",
    ]
    expected_active = "docs/agent/source/Android_无障碍落地开发手册.current.md"
    issues: list[str] = []
    if [entry.get("path") for entry in originals] != expected_originals:
        issues.append("AGENTS integrity: expected exactly the two protected original archives")
    if active.get("path") != expected_active:
        issues.append("AGENTS integrity: active manual path differs from the approved source")
    expected_global_constraints = "docs/agent/parts/00-架构冻结与强制约束.md"
    if global_constraints.get("path") != expected_global_constraints:
        issues.append("AGENTS integrity: expected the separately protected global constraints part 00")

    part_names = [entry.get("path") for entry in parts]
    expected_prefixes = [f"{number:02d}-" for number in range(1, 16)]
    if (len(part_names) != 15 or
            any(not isinstance(name, str) or
                not name.startswith(f"docs/agent/parts/{prefix}") or
                not name.endswith(".md")
                for name, prefix in zip(part_names, expected_prefixes))):
        issues.append("AGENTS integrity: expected exactly fifteen ordered parts 01-15")

    parts_dir = agent_dir / "parts"
    actual_names = sorted(path.relative_to(root).as_posix()
                          for path in parts_dir.glob("*.md")) if parts_dir.is_dir() else []
    expected_actual_names = [expected_global_constraints] + [
        name for name in part_names if isinstance(name, str)
    ]
    if actual_names != sorted(expected_actual_names):
        issues.append("AGENTS integrity: actual parts do not match the manifest file list")

    def read_verified(entry: dict, role: str) -> bytes | None:
        name = entry.get("path")
        if (not isinstance(name, str) or not name.startswith("docs/agent/") or
                ".." in Path(name).parts or Path(name).is_absolute()):
            issues.append(f"AGENTS integrity: unsafe or missing {role} path")
            return None
        source = root / name
        if not source.is_file():
            issues.append(f"AGENTS integrity: missing {role}: {name}")
            return None
        content = source.read_bytes()
        if entry.get("bytes") != len(content):
            issues.append(f"AGENTS integrity: byte length mismatch: {name}")
        if entry.get("sha256") != hashlib.sha256(content).hexdigest():
            issues.append(f"AGENTS integrity: SHA-256 mismatch: {name}")
        return content

    originals_data = [read_verified(entry, "original") for entry in originals]
    read_verified(global_constraints, "global constraints")
    parts_data = [read_verified(entry, "part") for entry in parts]
    active_data = read_verified(active, "active manual")
    if active_data is not None and all(fragment is not None for fragment in parts_data):
        if b"".join(parts_data) != active_data:
            issues.append("AGENTS integrity: concatenated parts differ from the active manual")

    entry_path = root / "AGENTS.md"
    if not entry_path.is_file():
        issues.append("AGENTS integrity: project AGENTS.md entry is missing")
    else:
        try:
            entry_text = entry_path.read_text(encoding="utf-8")
        except (OSError, UnicodeError) as error:
            issues.append(f"AGENTS integrity: unreadable project entry: {error}")
        else:
            indexed_parts = re.findall(r"\]\((docs/agent/parts/[^)]+\.md)\)", entry_text)
            expected_indexed_parts = [expected_global_constraints] + part_names
            if indexed_parts != expected_indexed_parts:
                issues.append("AGENTS integrity: task index must link global constraints first and each ordered part exactly once")
    # The original index is a historical archive, not the current root prefix.
    if originals_data and originals_data[0] is not None:
        if manifest.get("root_index_original_prefix_sha256") != hashlib.sha256(originals_data[0]).hexdigest():
            issues.append("AGENTS integrity: index prefix SHA-256 does not match the archive")
    return issues


TEST_SOURCE_REGISTRY = {
    "A01": (
        "tools/architecture/test_module_boundaries.py",
    ),
    "A02": (
        "tools/architecture/test_responsibility_ownership.py",
    ),
    "A03": (
        "core/src/test/kotlin/com/freedom/core/accessibility/api/AccessibilityEntryAuthorityTest.kt",
        "core/src/test/kotlin/com/freedom/core/runtime/RuntimeAuthorizationProtectionTest.kt",
        "tools/architecture/test_entry_authorization.py",
        "app/src/test/java/com/freedom/application/runtime/AppEntryAuthorityProtectionTest.kt",
        "business/src/test/kotlin/com/freedom/features/aireply/BusinessTaskAuthorityProtectionTest.kt",
    ),
    "A04": (
        "core/src/test/kotlin/com/freedom/core/accessibility/event/AccessibilityEventObservationTest.kt",
        "core/src/test/kotlin/com/freedom/core/accessibility/events/InputEventObservationTest.kt",
        "core/src/test/kotlin/com/freedom/core/accessibility/inspector/NodeInspectionProtectionTest.kt",
        "core/src/test/kotlin/com/freedom/core/accessibility/overlay/OverlayGeometryProtectionTest.kt",
        "core/src/test/kotlin/com/freedom/core/accessibility/query/NodeQueryProtectionTest.kt",
        "core/src/test/kotlin/com/freedom/core/runtime/RuntimePageObservationTest.kt",
        "tools/architecture/test_page_observation.py",
        "app/src/test/java/com/freedom/adapters/accessibility/android/AndroidPageObservationProtectionTest.kt",
        "app/src/test/java/com/freedom/application/monitor/AppMonitorObservationProtectionTest.kt",
        "business/src/test/kotlin/com/freedom/features/aireply/BusinessPageObservationProtectionTest.kt",
        "app/src/test/java/com/freedom/adapters/social/momo/MomoPageObservationProtectionTest.kt",
    ),
    "A05": (
        "core/src/test/kotlin/com/freedom/core/runtime/RuntimeLifecycleProtectionTest.kt",
        "tools/architecture/test_lifecycle_recovery.py",
        "business/src/test/kotlin/com/freedom/features/recovery/BusinessRecoveryProtectionTest.kt",
        "app/src/test/java/com/freedom/adapters/accessibility/android/AndroidServiceLifecycleProtectionTest.kt",
        "app/src/test/java/com/freedom/application/runtime/RunSessionLifecycleProtectionTest.kt",
        "business/src/test/kotlin/com/freedom/features/aireply/BusinessRecoveryAdmissionProtectionTest.kt",
    ),
    "A06": (
        "tools/architecture/test_gesture_safety.py",
    ),
    "A07": (
        "tools/architecture/test_ai_boundaries.py",
    ),
    "A08": (
        "app/src/test/java/com/freedom/adapters/ai/AiTransportSecurityProtectionTest.kt",
    ),
    "A09": (
        "tools/architecture/test_observability.py",
    ),
    "A10": (
        "tools/architecture/test_engineering_delivery.py",
    ),
    "B01": (
        "business/src/test/kotlin/com/freedom/features/aireply/PrivateMessagesGoldenClosureTest.kt",
        "app/src/test/java/com/freedom/adapters/social/momo/MomoIdentityProfileRecoveryTest.kt",
        "app/src/test/java/com/freedom/adapters/social/momo/MomoPrivateFollowUpRecoveryTest.kt",
        "business/src/test/kotlin/com/freedom/features/aireply/ai/AiReplyDecisionAndDraftProtectionTest.kt",
        "business/src/test/kotlin/com/freedom/features/aireply/BusinessMessageSessionProtectionTest.kt",
        "business/src/test/kotlin/com/freedom/features/aireply/AiReplyObservationRuntimeProtectionTest.kt",
    ),
    "B02": (
        "business/src/test/kotlin/com/freedom/features/aireply/ReceivedGreetingsGoldenClosureTest.kt",
        "business/src/test/kotlin/com/freedom/features/aireply/ReceivedGreetingsTaskIntegrationTestFactory.kt",
        "business/src/test/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskFlowControllerTest.kt",
        "app/src/test/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsProtectionTest.kt",
    ),
    "B03": (
        "business/src/test/kotlin/com/freedom/features/accountbrowse/BrowseGoldenClosureTest.kt",
        "app/src/test/java/com/freedom/adapters/social/momo/MomoBrowsePageEvidenceProtectionTest.kt",
    ),
    "B04": (
        "gesture/gesture-core/src/test/kotlin/com/freedom/core/accessibility/gesture/GestureDynamicsPolicyTest.kt",
        "gesture/gesture-core/src/test/kotlin/com/freedom/core/accessibility/gesture/GestureGeometryPolicyTest.kt",
        "gesture/gesture-core/src/test/kotlin/com/freedom/core/accessibility/gesture/HorizontalSwipePolicyTest.kt",
        "gesture/gesture-runtime/src/test/kotlin/com/freedom/application/gesture/GestureRuntimeProtectionTest.kt",
        "business/src/test/kotlin/com/freedom/features/gesture/BusinessGestureChoreographyProtectionTest.kt",
    ),
    "B05": (
        "core/src/test/kotlin/com/freedom/core/accessibility/diagnostics/NodeDiagnosticProtectionTest.kt",
        "core/src/test/kotlin/com/freedom/core/logging/DiagnosticPolicyProtectionTest.kt",
        "app/src/test/java/com/freedom/data/RunDiagnosticsStabilityTest.kt",
    ),
    "B06": (
        "app/src/test/java/com/freedom/data/database/ReplyLedgerPersistenceTest.kt",
        "business/src/test/kotlin/com/freedom/features/aireply/ai/BusinessReplyLedgerProtectionTest.kt",
        "business/src/test/kotlin/com/freedom/features/aireply/domain/contact/BusinessContactLedgerProtectionTest.kt",
    ),
    "B07": (
        "app/src/test/java/com/freedom/ocr/OcrProtectionTest.kt",
        "ocr-plugin/src/test/java/com/freedom/ocr/plugin/runtime/OcrPluginRuntimeProtectionTest.kt",
        "business/src/test/kotlin/com/freedom/features/aireply/ai/BusinessOcrContextProtectionTest.kt",
    ),
    "support": (
        "app/src/test/java/com/freedom/architecture/TestSourceResolver.kt",
        "tools/architecture/__init__.py",
        "tools/architecture/normalize_agent_parts.py",
        "tools/architecture/run_live_checks.py",
        "tools/architecture/verify_boundaries.py",
        "tools/architecture/verify_business_results.py",
        "tools/architecture/verify_gesture_behavior_results.py",
    ),
}


def is_governed_test_source(path: str) -> bool:
    parts = Path(path).parts
    name = Path(path).name
    suffix = Path(path).suffix.lower()
    if suffix == ".py":
        return path.startswith("tools/architecture/") or name.startswith("test_") or name.endswith("_test.py")
    if suffix not in {".kt", ".java", ".groovy", ".scala"}:
        return False
    return (any(part == "src" and re.fullmatch(r"(?:test.*|androidtest.*|.*test)", parts[i + 1].lower())
                for i, part in enumerate(parts[:-1]))
            or name.endswith(("Test.kt", "Tests.kt", "Test.java", "Tests.java")))


def test_source_inventory_violations(paths: Iterable[str]) -> list[str]:
    """Compare actual test-source paths with approved responsibility ownership."""
    registered = [path for paths in TEST_SOURCE_REGISTRY.values() for path in paths]
    required = set(registered)
    actual = {path for path in paths if is_governed_test_source(path)}
    issues = [f"Test governance: duplicate ownership: {path}"
              for path, count in sorted(Counter(registered).items()) if count != 1]
    issues.extend(f"Test governance: required source missing: {path}" for path in sorted(required - actual))
    issues.extend(f"Test governance: unregistered source: {path}" for path in sorted(actual - required))
    return issues


def test_source_inventory(root: Path) -> list[str]:
    # Include tracked and nonignored local sources. Tracked ignored paths cannot evade the gate.
    if (root / ".git").exists():
        data = subprocess.check_output(
            ["git", "-C", str(root.resolve()), "ls-files", "-z", "--cached", "--others", "--exclude-standard"]
        )
        return [path for raw in data.split(b"\0") if raw
                for path in [os.fsdecode(raw)] if (root / path).is_file()]
    # Exported source trees have no Git index; exclude only generated/tool-cache directories.
    ignored = {".git", ".gradle", ".idea", ".kotlin", "__pycache__", "build", ".venv", "venv", "node_modules"}
    return [(Path(folder) / name).relative_to(root).as_posix()
            for folder, dirs, names in os.walk(root)
            if not (dirs.__setitem__(slice(None), [d for d in dirs if d not in ignored]))
            for name in names]


def test_execution_entry_violations(source: str) -> list[str]:
    """Require the existing unconditional test/guard steps and unfiltered discovery."""
    jobs = re.split(r"(?m)^  ([\w-]+):[ \t]*$", source.split("jobs:\n", 1)[-1])
    bodies = dict(zip(jobs[1::2], jobs[2::2]))
    issues = []
    for job, command in (
        ("arch-guard", "python3 -m unittest discover -s tools/architecture -p 'test_*.py' -v"),
        ("arch-guard", "python3 tools/architecture/verify_boundaries.py --root . --show-advisories"),
        ("test", "python3 tools/architecture/verify_gesture_behavior_results.py"),
        ("test", "python3 tools/architecture/verify_business_results.py"),
    ):
        steps = re.split(r"(?m)^      - name: ", bodies.get(job, ""))
        matches = [step for step in steps[1:] if re.search(r"(?m)^        run: " + re.escape(command) + r"$", step)]
        if len(matches) != 1 or re.search(r"(?m)^        (?:if|continue-on-error):", matches[0]):
            issues.append("Test governance: required unconditional entry: " + command)
    steps = re.split(r"(?m)^      - name: ", bodies.get("test", ""))
    gradle = [step for step in steps[1:] if "gradle --no-daemon --build-cache --stacktrace --info --continue" in step]
    if (len(gradle) != 1 or re.search(r"(?m)^        (?:if|continue-on-error):", gradle[0])
            or re.search(r"(?:^|\s)(?:--tests|--exclude-task|-x)(?:[=\s]|$)", gradle[0])):
        issues.append("Test governance: shared Gradle test entry must be unconditional and unfiltered")
    if len(gradle) == 1:
        # Gradle's task-level --rerun forces fresh test execution without
        # invalidating the compilation/build-cache dependencies.
        for task in (":business:test", ":core:test", ":gesture-core:test",
                     ":gesture-runtime:test", ":app:testDebugUnitTest",
                     ":ocr-plugin:testDebugUnitTest"):
            fresh = r"(?m)^[ \t]+" + re.escape(task) + r"[ \t]+--rerun[ \t]*(?:\\)?[ \t]*$"
            if len(re.findall(fresh, gradle[0])) != 1:
                issues.append("Test governance: required fresh Gradle test task: " + task)
    return issues


@lru_cache(maxsize=1024)
def mask_kotlin_non_code(source: str) -> str:
    def blank(match: re.Match[str]) -> str:
        return "".join("\n" if char == "\n" else " " for char in match.group(0))

    return _KOTLIN_NON_CODE.sub(blank, source)


@lru_cache(maxsize=2048)
def source_match_count(pattern: str, source: str) -> int:
    """Cache only immutable text/regex matches, never path ownership or a guard verdict."""
    return len(re.findall(pattern, source))


@lru_cache(maxsize=1024)
def _source_symbol_counts(pattern: re.Pattern[str], source: str) -> tuple[tuple[str, int], ...]:
    return tuple(sorted(Counter(pattern.findall(source)).items()))


def strip_gradle_comments(source: str) -> str:
    # Gradle dependency coordinates live inside string literals, so only remove comments.
    source = re.sub(r"/\*[\s\S]*?\*/", "", source)
    return re.sub(r"//[^\n]*", "", source)


def project_dependencies(build_file: Path) -> set[str]:
    if not build_file.is_file():
        return set()
    source = strip_gradle_comments(build_file.read_text(encoding="utf-8"))
    return set(re.findall(r'project\s*\(\s*["\'](:[A-Za-z0-9_:-]+)["\']\s*\)', source))


def kotlin_sources(root: Path) -> list[Path]:
    search_roots = [
        root / "app/src/main/java",
        root / "core/src/main/kotlin",
        root / "business/src/main/kotlin",
        root / "gesture/gesture-api/src/main/kotlin",
        root / "gesture/gesture-core/src/main/kotlin",
        root / "gesture/gesture-runtime/src/main/kotlin",
        root / "gesture/gesture-android/src/main/kotlin",
        root / "ocr-plugin/src/main/java",
        root / "ocr-plugin-api/src/main/java",
        root / "gesture",
        root / "business",
        root / "core",
    ]
    files: set[Path] = set()
    for search_root in search_roots:
        if not search_root.exists():
            continue
        for path in search_root.rglob("*.kt"):
            rel = path.relative_to(root).as_posix()
            if any(part in {"build", ".gradle", ".git", "test", "androidTest"} for part in path.parts):
                continue
            files.add(path)
    return sorted(files)


def account_browse_state_ownership_leaks(code_by_path: dict[str, str], state_code: str) -> list[str]:
    """Enforce Runtime ownership of immutable AccountBrowse snapshots and update commands."""
    state_rel = "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseSessionState.kt"
    runtime_rel = "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt"
    runtime_code = code_by_path.get(runtime_rel, "")
    offenders: set[str] = set()

    snapshot_match = re.search(
        r"data\s+class\s+AccountBrowseSessionSnapshot\s*\((.*?)\)\s*",
        state_code,
        re.DOTALL,
    )
    if snapshot_match is None or re.search(r"^\s*var\s+\w+\s*:", snapshot_match.group(1), re.MULTILINE):
        offenders.add(state_rel)
    if not re.search(r"internal\s+class\s+AccountBrowseSessionStateOwner\b", state_code):
        offenders.add(state_rel)
    if not re.search(r"private\s+val\s+sessionStateOwner\s*=\s*AccountBrowseSessionStateOwner\(\)", runtime_code):
        offenders.add(runtime_rel)
    if not re.search(r"val\s+session:\s*AccountBrowseSessionStatePort\s*=\s*sessionStateOwner\.port", runtime_code):
        offenders.add(runtime_rel)

    adapter_reference = re.compile(
        r"\b(?:AccountBrowseSessionStateOwner|AccountBrowseSessionSnapshot|AccountBrowseSessionState)\b"
    )
    owner_construction = re.compile(r"\bAccountBrowseSessionStateOwner\s*\(")
    for rel, code in code_by_path.items():
        if ("/adapters/" in rel or "/stability/" in rel) and adapter_reference.search(code):
            offenders.add(rel)
        if owner_construction.search(code) and rel != runtime_rel:
            offenders.add(rel)

    return sorted(offenders)


def core_test_application_dependencies(root: Path) -> list[str]:
    """Find :core-owned test sources that import :app implementation classes.

    :core compiles app/src/test/java/com/freedom/core/** as its own test source set.
    Such tests may depend on core contracts, but must not import :app application classes.
    """
    test_root = root / "core/src/test/kotlin/com/freedom/core"
    if not test_root.exists():
        return []
    offenders: list[str] = []
    app_import = re.compile(r"^\s*import\s+com\.freedom\.application(?:\.|$)", re.MULTILINE)
    for path in sorted(test_root.rglob("*.kt")):
        code = mask_kotlin_non_code(path.read_text(encoding="utf-8"))
        if app_import.search(code):
            offenders.append(path.relative_to(root).as_posix())
    return offenders


def relative(path: Path, root: Path) -> str:
    return path.relative_to(root).as_posix()


def load_kotlin_source_graph(root: Path) -> dict[str, str]:
    """Fresh filesystem inventory and reads, including for temporary mutation roots."""
    return {
        relative(path, root): mask_kotlin_non_code(path.read_text(encoding="utf-8"))
        for path in kotlin_sources(root)
    }


@lru_cache(maxsize=1)
def kotlin_test_baseline() -> Mapping[str, str]:
    """Read-only checkout fixture for architecture unittest classes only.

    Mutation tests operate on independent copies. The live guard never uses
    this snapshot; it always inventories and reads its supplied root again.
    """
    return MappingProxyType(load_kotlin_source_graph(Path(__file__).resolve().parents[2]))


def ocr_ipc_boundary_violations(
    code_by_path: Mapping[str, str], legacy_aidl_paths: Iterable[str], plugin_manifest: str
) -> list[str]:
    """Single OCR wire protocol; retain the real host/service path and signature permission."""
    issues: list[str] = []
    for path in legacy_aidl_paths:
        issues.append(f"Retired OCR AIDL present: {path}")
    for path, code in code_by_path.items():
        if re.search(r"\b(?:PluginManager|IOcrPluginService)\b", code):
            issues.append(f"Retired OCR IPC client or interface referenced: {path}")
    host = code_by_path.get("app/src/main/java/com/freedom/ocr/OcrPluginHost.kt", "")
    manager = code_by_path.get("app/src/main/java/com/freedom/ocr/OcrManager.kt", "")
    service = code_by_path.get("ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt", "")
    if not all(token in host for token in (
        "IOcrPlugin.Stub.asInterface(binder)",
        "Intent(OcrPluginContract.ACTION_OCR).setComponent(component)",
    )) or "OcrPluginHost(context.applicationContext)" not in manager:
        issues.append("OCR host must use the shared IOcrPlugin connection")
    bind = service.split("override fun onBind(", 1)
    if len(bind) != 2 or "override fun onRebind(" not in bind[1]:
        issues.append("OCR service bind boundary is missing")
    else:
        body = bind[1].split("override fun onRebind(", 1)[0]
        ordered = (
            "if (intent?.action != OcrPluginContract.ACTION_OCR) return null",
            "lifecycleGeneration.incrementAndGet()", "return autoJsBinder",
        )
        offset = 0
        for token in ordered:
            index = body.find(token, offset)
            if index < 0:
                issues.append("OCR bind must reject unknown actions before accepting the shared binder")
                break
            offset = index + len(token)
    if "object : IOcrPlugin.Stub()" not in service or re.search(r"\blegacyBinder\b", service):
        issues.append("OCR service must expose only the shared binder")
    try:
        manifest = ElementTree.fromstring(plugin_manifest)
        android = "{http://schemas.android.com/apk/res/android}"
        services = [element for element in manifest.findall("./application/service")
                    if element.get(android + "name") == ".OcrPluginService"]
        if len(services) != 1:
            issues.append("OCR service registration must be unique")
        else:
            registered = services[0]
            actions = [a.get(android + "name") for a in registered.findall("./intent-filter/action")]
            categories = [a.get(android + "name") for a in registered.findall("./intent-filter/category")]
            if actions != ["org.autojs.plugin.PADDLE_OCR"] or categories != ["paddle-ocr"]:
                issues.append("OCR service must register only the shared action/category")
            if registered.get(android + "permission") != "com.freedom.permission.BIND_OCR_PLUGIN":
                issues.append("OCR service must retain the signature permission")
    except ElementTree.ParseError:
        issues.append("OCR plugin manifest is invalid")
    return issues


def inspect_project(root: Path) -> list[str]:
    root = root.resolve()
    issues: list[str] = []

    # 1) Gradle modules and their dependency direction.
    settings = root / "settings.gradle.kts"
    if not settings.is_file():
        return ["Missing settings.gradle.kts"]
    settings_text = strip_gradle_comments(settings.read_text(encoding="utf-8"))
    included = set(re.findall(r'"(:[A-Za-z0-9_:-]+)"', settings_text))
    missing_modules = EXPECTED_MODULES - included
    if missing_modules:
        issues.append(f"settings.gradle.kts is missing modules: {sorted(missing_modules)}")

    module_builds = {
        ":app": root / "app/build.gradle.kts",
        ":business": root / "business/build.gradle.kts",
        ":core": root / "core/build.gradle.kts",
        ":gesture-api": root / "gesture/gesture-api/build.gradle.kts",
        ":gesture-core": root / "gesture/gesture-core/build.gradle.kts",
        ":gesture-runtime": root / "gesture/gesture-runtime/build.gradle.kts",
        ":gesture-android": root / "gesture/gesture-android/build.gradle.kts",
        ":ocr-plugin-api": root / "ocr-plugin-api/build.gradle.kts",
        ":ocr-plugin": root / "ocr-plugin/build.gradle.kts",
    }
    for module, build_file in module_builds.items():
        if not build_file.is_file():
            issues.append(f"{module} is missing its build.gradle.kts")
            continue
        actual = project_dependencies(build_file)
        allowed = ALLOWED_PROJECT_DEPENDENCIES[module]
        unexpected = actual - allowed
        missing = allowed - actual
        if unexpected:
            issues.append(f"{module} has forbidden project dependencies: {sorted(unexpected)}")
        if missing:
            issues.append(f"{module} is missing expected project dependencies: {sorted(missing)}")

    code_by_path = load_kotlin_source_graph(root)

    # 1b) The OCR runtime must stay inside the separately installed plugin APK.
    host_build_text = strip_gradle_comments((root / "app/build.gradle.kts").read_text(encoding="utf-8"))
    plugin_build_text = strip_gradle_comments((root / "ocr-plugin/build.gradle.kts").read_text(encoding="utf-8"))
    runtime_coordinates = ("onnxruntime-android", "org.opencv:opencv")
    for coordinate in runtime_coordinates:
        if coordinate in host_build_text:
            issues.append(f":app must not package OCR runtime dependency {coordinate}")
        if coordinate not in plugin_build_text:
            issues.append(f":ocr-plugin must own OCR runtime dependency {coordinate}")
    if re.search(r'project\s*\(\s*[:\"]ocr-plugin', host_build_text):
        issues.append(":app must not depend on the :ocr-plugin Gradle module; it is installed as a separate APK")
    plugin_projects = project_dependencies(module_builds[":ocr-plugin"])
    unexpected_plugin_projects = plugin_projects - {":ocr-plugin-api"}
    if unexpected_plugin_projects:
        issues.append(f":ocr-plugin must not depend on host Gradle modules: {sorted(unexpected_plugin_projects)}")
    if ":ocr-plugin-api" not in plugin_projects:
        issues.append(":ocr-plugin must use the shared AutoJs6-compatible OCR AIDL API module")
    if ":ocr-plugin-api" not in project_dependencies(module_builds[":app"]):
        issues.append(":app must use the shared AutoJs6-compatible OCR AIDL API module")

    runtime_import = re.compile(r"^\s*import\s+(?:com\.paddle\.ocr(?:\.|$)|ai\.onnxruntime(?:\.|$)|org\.opencv(?:\.|$))", re.MULTILINE)
    for path, code in code_by_path.items():
        if path.startswith("app/src/main/") and runtime_import.search(code):
            issues.append(f"OCR engine/runtime import leaked into the host APK: {path}")

    app_source_root = root / "app/src/main"
    embedded_models = [p.relative_to(root).as_posix() for p in app_source_root.rglob("*.onnx")]
    if embedded_models:
        issues.append(f"OCR ONNX model files must not be bundled in the host APK: {embedded_models}")

    retired_ocr_aidl = [
        relative(path, root)
        for module in ("app", "ocr-plugin", "ocr-plugin-api")
        for path in (root / module / "src/main").rglob("IOcrPluginService.aidl")
    ]
    plugin_manifest = root / "ocr-plugin/src/main/AndroidManifest.xml"
    issues.extend(ocr_ipc_boundary_violations(
        code_by_path, retired_ocr_aidl,
        plugin_manifest.read_text(encoding="utf-8") if plugin_manifest.is_file() else "",
    ))
    autojs_ocr_aidl = root / "ocr-plugin-api/src/main/aidl/org/autojs/plugin/paddle/ocr/api/IOcrPlugin.aidl"
    plugin_info_aidl = root / "ocr-plugin-api/src/main/aidl/org/autojs/plugin/common/api/PluginInfo.aidl"
    if not autojs_ocr_aidl.is_file() or not plugin_info_aidl.is_file():
        issues.append("The shared AutoJs6-compatible OCR AIDL and PluginInfo contracts are missing")

    required_ocr_files = (
        "app/src/main/java/com/freedom/ocr/OcrManager.kt",
        "app/src/main/java/com/freedom/ocr/OcrPluginHost.kt",
        "app/src/main/java/com/freedom/ocr/OcrPluginInstaller.kt",
        "ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt",
        "ocr-plugin/src/main/java/com/freedom/ocr/plugin/model/OcrModelManager.kt",
    )
    for rel in required_ocr_files:
        if not (root / rel).is_file():
            issues.append(f"OCR plugin architecture source is missing: {rel}")

    # 1a) :core test sources are selected by the com/freedom/core/** path under app/src/test.
    # They must not import application-layer implementation owned by :app.
    for rel in core_test_application_dependencies(root):
        issues.append(f":core test source imports :app application implementation: {rel}")

    runtime_build = module_builds[":gesture-runtime"]
    if runtime_build.is_file():
        runtime_text = strip_gradle_comments(runtime_build.read_text(encoding="utf-8"))
        if not re.search(r'implementation\s*\(\s*project\s*\(\s*":gesture-core"\s*\)\s*\)', runtime_text):
            issues.append(":gesture-runtime must keep :gesture-core as an implementation dependency")
        if re.search(r'api\s*\(\s*project\s*\(\s*":gesture-core"\s*\)\s*\)', runtime_text):
            issues.append(":gesture-runtime must not re-export :gesture-core algorithm implementation")

    # 2) One public API declaration and no resurrected legacy entry points.
    api_path = "gesture/gesture-api/src/main/kotlin/com/freedom/gesture/api/GestureApi.kt"
    api_file = root / api_path
    if not api_file.is_file():
        issues.append(f"Missing public gesture contract: {api_path}")
    declarations = [
        path for path, code in code_by_path.items()
        if re.search(r"\binterface\s+GestureApi\b", code)
    ]
    if declarations != [api_path]:
        issues.append(f"GestureApi must be declared exactly once at {api_path}; found {declarations}")

    legacy_declarations = []
    for path, code in code_by_path.items():
        if re.search(r"\binterface\s+(?:GesturePolicyPort|InterruptibleGesturePolicyPort)\b", code):
            legacy_declarations.append(path)
    if legacy_declarations:
        issues.append(f"Legacy public gesture ports must not be redeclared: {legacy_declarations}")

    if api_file.is_file():
        api_code = code_by_path.get(api_path, mask_kotlin_non_code(api_file.read_text(encoding="utf-8")))
        leaked = re.findall(r"\b(?:GestureCommand|GestureSpec|GestureExecutor|ValidatedGestureRequest|ApprovedGestureCommand|GestureGeometryPolicy)\b", api_code)
        if leaked:
            issues.append(f"GestureApi exposes Runtime implementation types: {sorted(set(leaked))}")

    # 3) Feature code can depend on the public API but not platform/adapters/Runtime internals.
    feature_root = root / "business/src/main/kotlin/com/freedom/features"
    if feature_root.exists():
        forbidden_import = re.compile(
            r"^\s*import\s+(?:androidx?\.|com\.freedom\.(?:adapters|data|application|accessibility|overlay|ui|stability)\.)",
            re.MULTILINE,
        )
        forbidden_types = re.compile(
            r"\b(?:GestureCommand|GesturePoint|GesturePathCommand|GestureStrokeSpec|GestureSpec|"
            r"GestureDispatchPurpose|GestureExecutor|InterruptibleGestureExecutor|GestureGeometryPolicy|"
            r"ValidatedGestureRequest|ApprovedGestureCommand)\b"
        )
        for path in feature_root.rglob("*.kt"):
            if "test" in path.parts or "build" in path.parts:
                continue
            code = mask_kotlin_non_code(path.read_text(encoding="utf-8"))
            rel = relative(path, root)
            if forbidden_import.search(code):
                issues.append(f"Business Feature has an outer/platform import: {rel}")
            if forbidden_types.search(code):
                issues.append(f"Business Feature references internal gesture types: {rel}")

    # The adapter consumers that express business intent must use GestureApi, not Runtime internals.
    gesture_consumers = [
        "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt",
        "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt",
        "app/src/main/java/com/freedom/adapters/android/gestures/AndroidGestureCalibrationHost.kt",
    ]
    forbidden_consumer_symbols = re.compile(
        r"\b(?:GestureCommand|GesturePoint|GesturePathCommand|GestureStrokeSpec|GestureSpec|"
        r"GestureDispatchPurpose|GestureExecutor|InterruptibleGestureExecutor|GestureGeometryPolicy|"
        r"ValidatedGestureRequest|ApprovedGestureCommand)\b|\.dispatchGesture\s*\("
    )
    for rel in gesture_consumers:
        path = root / rel
        if not path.is_file():
            issues.append(f"Required GestureApi consumer is missing: {rel}")
            continue
        code = mask_kotlin_non_code(path.read_text(encoding="utf-8"))
        if (
            "import com.freedom.gesture.api.GestureApi" not in code and
            "import com.freedom.features.accountbrowse.ports.AccountBrowseGesturePort" not in code
        ):
            issues.append(f"Gesture business adapter must depend on GestureApi: {rel}")
        if forbidden_consumer_symbols.search(code):
            issues.append(f"Gesture business adapter uses a Runtime/platform bypass: {rel}")

    # 4) Runtime validation tokens are private to Runtime; only the Validator can mint them.
    token_refs = re.compile(r"\b(?:ValidatedGestureRequest|ApprovedGestureCommand)\b")
    issuers = re.compile(r"(?:ValidatedGestureRequest|ApprovedGestureCommand)\s*\.\s*issueAfterValidation\s*\(")
    for rel, code in code_by_path.items():
        if token_refs.search(code) and not rel.startswith(RUNTIME_SOURCE_PREFIX):
            issues.append(f"Runtime validation capability leaked outside Runtime: {rel}")
        if issuers.search(code) and rel != VALIDATOR_PATH:
            issues.append(f"Only GesturePolicyValidator may issue validation capabilities: {rel}")

    # 5) Compile and dispatch internals have a single owner each.
    command_constructors = [
        rel for rel, code in code_by_path.items()
        if re.search(r"\bGestureCommand\s*\(", code)
    ]
    if any(rel != COMPILER_PATH for rel in command_constructors):
        issues.append(f"GestureCommand construction is restricted to GestureCommandCompiler: {command_constructors}")
    if COMPILER_PATH not in command_constructors:
        issues.append("GestureCommandCompiler must contain GestureCommand construction")

    spec_constructors = [
        rel for rel, code in code_by_path.items()
        if re.search(r"\bGestureSpec\s*\(", code)
    ]
    if any(rel not in {COMPILER_PATH, GESTURE_SPEC_PATH} for rel in spec_constructors):
        issues.append(f"GestureSpec construction is restricted to compiler and API model declaration: {spec_constructors}")
    if COMPILER_PATH not in spec_constructors:
        issues.append("GestureCommandCompiler must contain GestureSpec construction")

    dispatch_call = re.compile(r"\b[A-Za-z_][A-Za-z0-9_]*\s*\.\s*dispatchGesture\s*\(")
    dispatch_files = [rel for rel, code in code_by_path.items() if dispatch_call.search(code)]
    allowed_dispatch_files = {
        "gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GestureExecutionCoordinator.kt",
        "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityGateway.kt",
        ANDROID_DISPATCHER_PATH,
    }
    unexpected_dispatch = sorted(set(dispatch_files) - allowed_dispatch_files)
    if unexpected_dispatch:
        issues.append(f"dispatchGesture port calls are outside the approved coordinator/adapter path: {unexpected_dispatch}")

    platform_dispatch_files = [
        rel for rel, code in code_by_path.items()
        if re.search(r"\bservice\s*\.\s*dispatchGesture\s*\(", code)
    ]
    if platform_dispatch_files != [ANDROID_DISPATCHER_PATH]:
        issues.append(
            "AccessibilityService.dispatchGesture must be called only by AndroidGestureDispatcher; "
            f"found {platform_dispatch_files}"
        )

    # The public execution coordinator must accept the approved type, never an untrusted command.
    coordinator_path = root / (RUNTIME_SOURCE_PREFIX + "GestureExecutionCoordinator.kt")
    if not coordinator_path.is_file():
        issues.append("GestureExecutionCoordinator.kt is missing")
    else:
        coordinator_code = mask_kotlin_non_code(coordinator_path.read_text(encoding="utf-8"))
        if not re.search(r"approvedCommand\s*:\s*ApprovedGestureCommand", coordinator_code):
            issues.append("GestureExecutionCoordinator must accept ApprovedGestureCommand")

    # 6) Verify the current indexed AGENTS sources without weakening the content checks.
    # Historical AGENTS archive byte checks are not a live architecture gate.

    # 7) Clean/Hexagonal boundaries across every production Kotlin source, not just selected files.
    def imported_packages(code: str) -> list[str]:
        return re.findall(r"^\s*import\s+([A-Za-z_][A-Za-z0-9_.]*)", code, re.MULTILINE)

    for rel, code in code_by_path.items():
        if "/src/test/" in rel or "/src/androidTest/" in rel:
            continue
        imports = imported_packages(code)
        if "/features/" in rel:
            forbidden = [name for name in imports if name.startswith((
                "android.", "androidx.", "com.freedom.adapters.", "com.freedom.data.",
                "com.freedom.stability.", "com.freedom.ui.", "com.freedom.accessibility.",
            ))]
            if forbidden:
                issues.append(f"Feature outer-layer dependency: {rel}: {sorted(set(forbidden))}")
        if "/adapters/" in rel or "/stability/" in rel:
            data_imports = [name for name in imports if name.startswith("com.freedom.data.")]
            if data_imports:
                issues.append(f"Adapter/platform layer imports Data implementation: {rel}: {sorted(set(data_imports))}")
        if "/application/" in rel:
            data_imports = [name for name in imports if name.startswith("com.freedom.data.")]
            if data_imports:
                issues.append(f"Application layer imports Data implementation: {rel}: {sorted(set(data_imports))}")
        if "/ui/" in rel:
            forbidden = [name for name in imports if name.startswith((
                "com.freedom.adapters.", "com.freedom.data.", "com.freedom.accessibility.",
                "com.freedom.stability.", "android.view.accessibility.",
            ))]
            if forbidden:
                issues.append(f"UI depends on concrete outer implementation: {rel}: {sorted(set(forbidden))}")

    # 8) Platform entry points must not own application composition or data construction.
    composition_root_rel = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
    application_rel = "app/src/main/java/com/freedom/app/FreedomApplication.kt"
    manifest_rel = "app/src/main/AndroidManifest.xml"
    if not (root / composition_root_rel).is_file():
        issues.append(f"Missing application composition root: {composition_root_rel}")
    if not (root / application_rel).is_file():
        issues.append(f"Missing Application bootstrap for AppCompositionRoot: {application_rel}")
    elif "AppCompositionRoot(this)" not in (root / application_rel).read_text(encoding="utf-8"):
        issues.append("FreedomApplication must initialize AppCompositionRoot before platform entry points")
    if (root / manifest_rel).is_file():
        manifest_text = (root / manifest_rel).read_text(encoding="utf-8")
        if 'android:name=".app.FreedomApplication"' not in manifest_text:
            issues.append("AndroidManifest.xml must register .app.FreedomApplication")

    service_rel = "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt"
    service_path = root / service_rel
    if service_path.is_file():
        service_code = code_by_path.get(service_rel, mask_kotlin_non_code(service_path.read_text(encoding="utf-8")))
        if re.search(r"\bRunSessionCoordinator\s*\(", service_code):
            issues.append("FreedomAccessibilityService constructs RunSessionCoordinator; composition belongs in app/AppCompositionRoot")
        if re.search(r"^\s*import\s+com\.freedom\.data\.", service_code, re.MULTILINE):
            issues.append("FreedomAccessibilityService imports Data implementations; inject ports/dependencies from AppCompositionRoot")
        if "createAccessibilityServiceDependencies" not in service_code:
            issues.append("FreedomAccessibilityService must receive its runtime graph from AppCompositionRoot")
    activity_rel = "app/src/main/java/com/freedom/MainActivity.kt"
    activity_path = root / activity_rel
    if activity_path.is_file():
        activity_code = code_by_path.get(activity_rel, mask_kotlin_non_code(activity_path.read_text(encoding="utf-8")))
        if re.search(r"^\s*import\s+com\.freedom\.data\.", activity_code, re.MULTILINE):
            issues.append("MainActivity imports Data implementations; UI must receive application ports/use cases")
        if re.search(r"\b(?:MonitorStoreRepository|TaskLaunchParametersStore|OcrReviewStore|RunDiagnosticsManager)\s*\(", activity_code):
            issues.append("MainActivity constructs persistence implementations; move composition to AppCompositionRoot")
        if "createActivityDependencies" not in activity_code:
            issues.append("MainActivity must receive its application dependencies from AppCompositionRoot")

    # 9) Feature state must not be exposed as mutable implementation to outer layers.
    account_state_rel = "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseSessionState.kt"
    account_state_path = root / account_state_rel
    if account_state_path.is_file():
        state_code = code_by_path.get(account_state_rel, mask_kotlin_non_code(account_state_path.read_text(encoding="utf-8")))
        for rel in account_browse_state_ownership_leaks(code_by_path, state_code):
            issues.append(f"AccountBrowse state ownership leak into adapter/platform layer: {rel}")

    # 10) Shared recovery transaction is an architecture boundary, not a business-local utility.
    issues.extend(recovery_transaction_boundary_violations(code_by_path))

    # P0: freeze single authority declarations and known construction routes.
    issues.extend(architecture_authority_violations(code_by_path))
    issues.extend(runtime_architecture_reduction_violations(code_by_path))
    issues.extend(unified_page_observation_violations(code_by_path))
    issues.extend(unified_task_lifecycle_violations(code_by_path))
    issues.extend(unified_ui_write_authorization_violations(code_by_path))
    issues.extend(unified_recovery_adapter_registration_violations(code_by_path))
    issues.extend(unified_recovery_transaction_manager_violations(code_by_path))
    issues.extend(legacy_architecture_bypass_violations(code_by_path))

    # 11) Final hard boundaries for the unified accessibility/recovery architecture.
    issues.extend(final_architecture_boundary_violations(code_by_path))

    # 12) The platform callback and checkpoint restore gates are mandatory boundaries.
    issues.extend(unified_accessibility_entry_violations(code_by_path))
    issues.extend(unified_business_event_entry_violations(code_by_path))
    issues.extend(checkpoint_recovery_boundary_violations(code_by_path))

    # 13) Stage 4-C: removed manual handoff must stay removed; all three checkpoint
    # routes must keep the common verifier and a bounded, non-terminal scheduler.
    issues.extend(automatic_recovery_hard_boundary_violations(code_by_path))
    issues.extend(paired_ai_task_boundary_violations(code_by_path))
    issues.extend(ocr_recovery_boundary_violations(code_by_path))

    return issues


def final_architecture_boundary_violations(code_by_path: dict[str, str]) -> list[str]:
    """Enforce the final UNKNOWN/RETRYABLE and platform-entry boundaries."""
    issues: list[str] = []
    feature_paths = {
        rel for rel in code_by_path
        if "/features/" in rel and "/src/main/" in rel and rel.endswith(".kt")
    }
    adapter_paths = {
        rel for rel in code_by_path
        if "/adapters/" in rel and "/src/main/" in rel and rel.endswith(".kt")
    }

    direct_android_accessibility = re.compile(
        r"\bAccessibilityNodeInfo\b|\bandroid\.view\.accessibility\b|\.dispatchGesture\s*\("
    )
    for rel in sorted(feature_paths):
        if direct_android_accessibility.search(code_by_path[rel]):
            issues.append(f"Feature directly accesses Android Accessibility or dispatchGesture: {rel}")

    task_state_machine = re.compile(
        r"\b(?:AccountBrowseStateMachine|UnifiedRecoveryTransactionStateMachine|"
        r"RecoveryTransactionStateMachine)\s*\("
    )
    for rel in sorted(adapter_paths):
        if task_state_machine.search(code_by_path[rel]):
            issues.append(f"Adapter instantiates a task/recovery state machine: {rel}")

    transition_sources = {
        rel: code for rel, code in code_by_path.items()
        if rel.endswith(("ReplyTaskRepository.kt", "ReplySegmentTask.kt"))
    }
    unknown_to_final = re.compile(
        r"(?:ReplyTaskStatus|ReplySegmentTaskStatus)\.UNKNOWN\s+to\s+setOf\([^)]*"
        r"(?:ReplyTaskStatus|ReplySegmentTaskStatus)\.FAILED_FINAL",
        re.DOTALL,
    )
    for rel, code in transition_sources.items():
        if unknown_to_final.search(code):
            issues.append(f"UNKNOWN may transition directly to FAILED_FINAL: {rel}")

    retryable_cache_write = re.compile(
        r"(?:failedInboxIdentityCaptureKeys|permanentFailure|failedCache)[\s\S]{0,180}"
        r"FAILED_RETRYABLE|FAILED_RETRYABLE[\s\S]{0,180}"
        r"(?:failedInboxIdentityCaptureKeys|permanentFailure|failedCache)",
        re.IGNORECASE,
    )
    for rel, code in code_by_path.items():
        if retryable_cache_write.search(code):
            issues.append(f"RETRYABLE result is written to a permanent failure cache: {rel}")
    return issues



# P0 authority baseline retains an exact inventory of current production owners.
# P7 removes the old event and recovery-routing bypasses while retaining isolated
# per-task verification reducers; new construction counts stay exact and audited.
P0_AUTHORITY_DECLARATIONS = {
    "UnifiedAccessibilityEntry": "core/src/main/kotlin/com/freedom/core/accessibility/api/UnifiedAccessibilityEntry.kt",
    "AndroidAccessibilityEventPipeline": "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityEventPipeline.kt",
    "PageObservationCoordinator": "core/src/main/kotlin/com/freedom/core/runtime/PageObservationCoordinator.kt",
    "TaskCoordinator": "core/src/main/kotlin/com/freedom/core/runtime/TaskCoordinator.kt",
    "UiOperationOwnershipCoordinator": "core/src/main/kotlin/com/freedom/core/runtime/UiOperationOwnershipCoordinator.kt",
    "UnifiedRecoveryTransactionStateMachine": "business/src/main/kotlin/com/freedom/features/recovery/RecoveryTransactionState.kt",
    "RecoveryEventDispatcher": "business/src/main/kotlin/com/freedom/features/recovery/RecoveryEventDispatcher.kt",
    "RecoveryScheduler": "business/src/main/kotlin/com/freedom/features/recovery/RecoveryScheduler.kt",
    "RecoveryCheckpointVerificationCoordinator": "business/src/main/kotlin/com/freedom/features/recovery/RecoveryCheckpointVerificationCoordinator.kt",
}

# Exact counts prevent a new authority being silently created in an approved owner.
# The second DynamicPageRecovery reducer is the independently verified checkpoint
# lane behind the P6 process manager, not another UI-operation authorization path.
P0_AUTHORITY_CONSTRUCTIONS = {
    "AndroidAccessibilityEventPipeline": {
        "app/src/main/java/com/freedom/app/AppCompositionRoot.kt": 1,
    },
    "PageObservationCoordinator": {
        "app/src/main/java/com/freedom/app/AppCompositionRoot.kt": 1,
    },
    "TaskCoordinator": {
        "app/src/main/java/com/freedom/app/AppCompositionRoot.kt": 1,
    },
    "UiOperationOwnershipCoordinator": {
        "app/src/main/java/com/freedom/app/AppCompositionRoot.kt": 1,
    },
    "UnifiedRecoveryTransactionStateMachine": {
        "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt": 1,
        "business/src/main/kotlin/com/freedom/features/accountbrowse/DynamicPageRecovery.kt": 2,
        "business/src/main/kotlin/com/freedom/features/aireply/shared/recovery/CheckpointVerificationWiring.kt": 1,
    },
    "RecoveryEventDispatcher": {
        "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt": 1,
        "business/src/main/kotlin/com/freedom/features/accountbrowse/DynamicPageRecovery.kt": 2,
        "business/src/main/kotlin/com/freedom/features/aireply/shared/recovery/CheckpointVerificationWiring.kt": 1,
    },
    "RecoveryScheduler": {
        "business/src/main/kotlin/com/freedom/features/accountbrowse/DynamicPageRecovery.kt": 1,
        "business/src/main/kotlin/com/freedom/features/aireply/privatemessages/recovery/MessageListCheckpointVerification.kt": 1,
        "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsCheckpointVerification.kt": 1,
    },
    "RecoveryCheckpointVerificationCoordinator": {
        "business/src/main/kotlin/com/freedom/features/accountbrowse/DynamicPageRecovery.kt": 1,
        "business/src/main/kotlin/com/freedom/features/aireply/privatemessages/recovery/MessageListCheckpointVerification.kt": 1,
        "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsCheckpointVerification.kt": 1,
    },
}

# P2 removed the last legacy page-coordinator alias and local construction fallback.
P0_LEGACY_AUTHORITY_ALIASES = {}


def architecture_authority_violations(code_by_path: dict[str, str]) -> list[str]:
    """Freeze architecture ownership while later stages migrate known legacy routes.

    Source strings must already have Kotlin comments and literals masked by the caller.
    This is a lexical CI guard, not a substitute for compiled call-graph tests.
    """
    production = {
        rel: code for rel, code in code_by_path.items()
        if "/src/main/" in rel and rel.endswith(".kt")
    }
    issues: list[str] = []
    for name, expected in P0_AUTHORITY_DECLARATIONS.items():
        declared = sorted(
            rel for rel, code in production.items()
            if name in code and re.search(rf"\b(?:class|interface)\s+{re.escape(name)}\b", code)
        )
        if declared != [expected]:
            issues.append(
                f"P0 architecture authority {name} must be declared exactly once "
                f"at {expected}; found {declared}"
            )

        if name not in P0_AUTHORITY_CONSTRUCTIONS:
            continue
        constructed: dict[str, int] = {}
        for rel, code in production.items():
            # Every match requires this literal; retain the exact regex for candidates.
            if name not in code:
                continue
            # A class primary constructor declaration is not an invocation.
            body = re.sub(
                rf"\bclass\s+{re.escape(name)}\b(?=\s*\()", "", code
            )
            count = source_match_count(rf"\b{re.escape(name)}\s*\(", body)
            if count:
                constructed[rel] = count
        expected_constructions = P0_AUTHORITY_CONSTRUCTIONS[name]
        if constructed != expected_constructions:
            issues.append(
                f"P0 architecture authority {name} construction drift: "
                f"expected {expected_constructions}; found {constructed}"
            )

    aliases: dict[tuple[str, str, str], int] = {}
    for rel, code in production.items():
        for imported, alias in re.findall(
            r"^\s*import\s+([A-Za-z_][A-Za-z_0-9.]*)\s+as\s+([A-Za-z_][A-Za-z_0-9]*)",
            code,
            re.MULTILINE,
        ):
            name = imported.rsplit(".", 1)[-1]
            if name not in P0_AUTHORITY_DECLARATIONS:
                continue
            key = (rel, name, alias)
            count = len(re.findall(rf"\b{re.escape(alias)}\s*\(", code))
            aliases[key] = count
            if key not in P0_LEGACY_AUTHORITY_ALIASES:
                issues.append(f"P0 architecture authority alias bypass is forbidden: {rel}: {name} as {alias}")
        if "typealias" in code and re.search(
            r"^\s*(?:(?:public|internal|private)\s+)?typealias\s+\w+\s*=\s*"
            r"(?:[A-Za-z_][A-Za-z_0-9]*\.)*"
            r"(?:" + "|".join(map(re.escape, P0_AUTHORITY_DECLARATIONS)) + r")\b",
            code,
            re.MULTILINE,
        ):
            issues.append(f"P0 architecture authority typealias bypass is forbidden: {rel}")
        if rel.startswith("core/src/main/") and re.search(
            r"^\s*import\s+com\.freedom\.(?:features|adapters|application|data|ui)\.",
            code,
            re.MULTILINE,
        ):
            issues.append(f"P0 core cannot import an outer architecture/business layer: {rel}")
    if aliases != P0_LEGACY_AUTHORITY_ALIASES:
        issues.append(
            f"P0 architecture authority legacy alias drift: "
            f"expected {P0_LEGACY_AUTHORITY_ALIASES}; found {aliases}"
        )
    return issues




# PP reduction audit baseline: 660efd431521140fdf31b62a9a5ecc6954fc72fa.
# These are ceilings, NOT required implementations. P3-P7 must lower the relevant
# ceilings when retiring debt; do not expand them to accommodate a new coordinator.
# Keep the existing P0-P7 positive wiring and platform-safety checks independently.
_CORE_RUNTIME = "core/src/main/kotlin/com/freedom/core/runtime/"
_APP_RUNTIME = "app/src/main/java/com/freedom/application/runtime/"
_MODE_ADAPTER = "app/src/main/java/com/freedom/adapters/runtime/android/"
_ROOT = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
_BROWSE_WORKFLOW = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt"
_AI_RUNTIME = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
_MOMO_ADAPTER = "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt"

# Explicitly reviewed component inventory in the original core/application runtime
# boundaries. Also catches a renamed class/interface in an existing file or a new
# runtime source, not just another constructor with an existing class name.
RUNTIME_COMPONENT_CEILINGS = {
    _CORE_RUNTIME + "BusinessTaskSwitchEvent.kt": "BusinessTaskSwitchEvent",
    _CORE_RUNTIME + "EventAssistedDebouncer.kt": "EventAssistedDebouncer",
    _CORE_RUNTIME + "ModeRuntimePort.kt": "ModeRuntimePort",
    _CORE_RUNTIME + "PageFingerprintRouter.kt": (
        "PageFingerprint PageFingerprintRoute PageRecoveryRouteAdapter PageRecoveryAdapterRegistry "
        "PageFingerprintRouter PageRuntimeLifecycle PageRuntimeSessionState"
    ),
    _CORE_RUNTIME + "PageObservationCoordinator.kt": "PageObservationCoordinator PageObservationSubscription",
    _CORE_RUNTIME + "RunMode.kt": "RunMode",
    _CORE_RUNTIME + "RunStatePorts.kt": "RunStateRepository RuntimeLogSink",
    _CORE_RUNTIME + "TargetAppReadiness.kt": (
        "TargetAppReadinessStatus TargetAppPageReadiness TargetAppReadinessEvidence "
        # B-41: one reviewed private diagnostic enum inside the existing controller.
        "TargetAppReadinessSnapshot TargetAppReadinessController DiagnosticReason"
    ),
    _CORE_RUNTIME + "TaskCoordinator.kt": "TaskLease TaskCoordinator",
    _CORE_RUNTIME + "TaskExecutionController.kt": "TaskExecutionController",
    _CORE_RUNTIME + "TaskScheduler.kt": "ScheduledTask TaskScheduler",
    _CORE_RUNTIME + "UiOperationOwnershipCoordinator.kt": "UiOperationLease UiOperationOwnershipCoordinator",
    _CORE_RUNTIME + "UiWriteAuthorization.kt": "UiWriteScope UiWriteAuthorization",
    _APP_RUNTIME + "EntryPageObservationRetry.kt": "EntryPageObservationRetry",
    _APP_RUNTIME + "RunSessionCommandUseCase.kt": "RunSessionCommandUseCase",
    _APP_RUNTIME + "RunSessionCoordinator.kt": "RunGenerationClock RunSessionCoordinator",
    _MODE_ADAPTER + "AccountBrowseModeRuntimeAdapter.kt": "AccountBrowseModeRuntimeAdapter",
    _MODE_ADAPTER + "AiReplyModeRuntimeAdapter.kt": "AiReplyModeRuntimeAdapter",
    _MODE_ADAPTER + "NearbyBrowseModeRuntimeAdapter.kt": "NearbyBrowseModeRuntimeAdapter",
    _MODE_ADAPTER + "HandlerTaskScheduler.kt": "HandlerTaskScheduler",
}

# Bound known duplicate control surfaces by exact production source and reference
# count. Include declarations and imports: moving or adding a second consumer is
# not a silent way to expand debt. Fresh page/window evidence and feature-local
# business state are deliberately not frozen by this reference inventory.
RUNTIME_DEBT_REFERENCE_CEILINGS = {
    _CORE_RUNTIME + "PageFingerprintRouter.kt": {
        "PageRuntimeSessionState": 1, "PageRuntimeLifecycle": 2,
    },
    _CORE_RUNTIME + "ModeRuntimePort.kt": {"PageRuntimeSessionState": 1},
    _CORE_RUNTIME + "UiWriteAuthorization.kt": {"PageRuntimeSessionState": 2, "PageRuntimeLifecycle": 1},
    _CORE_RUNTIME + "PageObservationCoordinator.kt": {"registerChannel": 1},
    _APP_RUNTIME + "RunSessionCoordinator.kt": {
        # P4 moves the existing lifecycle state from the retired standalone owner.
        # P5 folds the separate UNKNOWN flag into the existing lifecycle and
        # derives the write route from its single snapshot and the current lease.
        "PageRuntimeSessionState": 19, "PageRuntimeLifecycle": 35,
        "routeIndependentPageTask": 1, "admitBusinessPageTaskOwnership": 1,
        "rollbackBusinessPageTaskOwnership": 1,
    },
    _APP_RUNTIME + "EntryPageObservationRetry.kt": {"EntryPageObservationRetry": 1},
    _ROOT: {
        "PageRuntimeLifecycle": 2, "EntryPageObservationRetry": 4,
        "registerChannel": 1, "inspectUnifiedEntryPage": 1,
        "pageSelectedStartup": 1, "onPageTaskOwnershipConfirmed": 1,
        "routeIndependentPageTask": 1, "admitBusinessPageTaskOwnership": 1,
        "rollbackBusinessPageTaskOwnership": 1,
    },
    _MODE_ADAPTER + "AiReplyModeRuntimeAdapter.kt": {
        "PageRuntimeSessionState": 2,
    },
    _MODE_ADAPTER + "NearbyBrowseModeRuntimeAdapter.kt": {"registerChannel": 1, "EntryPageObservationRetry": 2},
    _BROWSE_WORKFLOW: {"registerChannel": 1, "pageSelectedStartup": 1},
    # P3 replaces the removed publisher-presence startup test with the existing
    # pageSelectedStartup flag. One additional use of the same flag, no new state.
    _AI_RUNTIME: {"pageSelectedStartup": 4, "onPageTaskOwnershipConfirmed": 2},
    _MOMO_ADAPTER: {"inspectUnifiedEntryPage": 1},
    "business/src/main/kotlin/com/freedom/features/aireply/shared/read/MomoPageObservationCoordinator.kt": {"registerChannel": 2},
    "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt": {"pageSelectedStartup": 2},
}


# P3/P4 retired the parallel page bus, classifier path, lifecycle owner and
# startup callbacks. Keep these names in the scan with zero permitted references.
RETIRED_PAGE_CONTROL_SYMBOLS = {
    "UnifiedPageTaskRouter", "PageObservationClassifier", "PageObservationSnapshotClassifier",
    "UnifiedPageObservationMerger", "UnifiedPageObservationBus", "PageObservationSnapshotSource",
    "PageObservationSnapshot", "PageClassification", "pageObservationSnapshotSource",
    "classifyPageObservation", "classifyUnifiedPage", "hasFreshOwnedPageEvidence",
    "PageRuntimeSession", "onPageRuntimeStarted", "onPageRuntimePreparationRetry", "preparedRuntimeMode",
    "writeRoute", "publishWriteRoute", "lastBusinessAdmissionLease", "unclassifiedWriteHold",
    "onPageRuntimeWillSuspend", "onPageRuntimeSuspended", "suspendRecoveryOnServiceDisconnect",
    "confirmPageTaskOwnership",
    # P7-A: the fixed two-channel API and generic external runtime reset are retired.
    "legacyFullPage", "legacyKnownRegion", "LEGACY_FULL_PAGE_CHANNEL", "LEGACY_KNOWN_REGION_CHANNEL",
    "requestFullPageSnapshot", "requestKnownRegionSnapshot", "cancelFullPageSnapshot",
    "cancelKnownRegionSnapshot", "isFullPageSnapshotPending", "isKnownRegionSnapshotPending",
    "requireLegacyFullPage", "requireLegacyKnownRegion", "runFullPageSnapshot",
    "runKnownRegionSnapshot", "resetRuntime",
}


def runtime_architecture_reduction_violations(code_by_path: dict[str, str]) -> list[str]:
    """Non-expansion guard during PP reduction, using the existing masked Kotlin scan.

    This is a source-level review boundary, not semantic proof that arbitrary
    renamed code cannot duplicate a responsibility. Behavior tests remain necessary.
    """
    issues: list[str] = []
    protected = (_CORE_RUNTIME, _APP_RUNTIME, _MODE_ADAPTER)
    declarations = re.compile(r"\b(?:class|interface|object|typealias)\s+([A-Za-z_]\w*)\b")
    debt_names = sorted(RETIRED_PAGE_CONTROL_SYMBOLS | {
        name for limits in RUNTIME_DEBT_REFERENCE_CEILINGS.values() for name in limits
    })
    debt_pattern = re.compile(r"\b(?:" + "|".join(map(re.escape, debt_names)) + r")\b")
    for rel, code in sorted(code_by_path.items()):
        if "/src/main/" not in rel or not rel.endswith(".kt"):
            continue
        # reset is a legitimate feature-local name; retire only the shared coordinator alias.
        if rel == _CORE_RUNTIME + "PageObservationCoordinator.kt" and re.search(r"\bfun\s+reset\s*\(", code):
            issues.append(f"PP reduction: retired shared observation reset alias: {rel}")
        if rel.startswith(protected):
            allowed = RUNTIME_COMPONENT_CEILINGS.get(rel)
            if allowed is None:
                issues.append(f"PP reduction: unreviewed core/runtime source: {rel}")
            else:
                excess = Counter(declarations.findall(code)) - Counter(allowed.split())
                if excess:
                    issues.append(f"PP reduction: unreviewed core/runtime declarations: {rel}: {dict(excess)}")
        limits = RUNTIME_DEBT_REFERENCE_CEILINGS.get(rel, {})
        for name, count in _source_symbol_counts(debt_pattern, code):
            if count > limits.get(name, 0):
                issues.append(
                    f"PP reduction: control surface expanded: {rel}: {name} "
                    f"({count} > {limits.get(name, 0)})"
                )
    return issues


def unified_page_observation_violations(code_by_path: dict[str, str]) -> list[str]:
    """P2: one injected scheduler, observations as evidence, task decisions in runtimes."""
    issues: list[str] = []
    required = {
        "app/src/main/java/com/freedom/app/AppCompositionRoot.kt": (
            r"\bval\s+pageObservationCoordinator\s*:\s*PageObservationCoordinator\b",
            r"\bsharedPageObservationCoordinator\s*=\s*pageObservationCoordinator\b",
            r"\bpageObservationCoordinator\s*=\s*pageObservationCoordinator\b",
        ),
        "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt": (
            r"\bprivate\s+val\s+sharedPageObservationCoordinator\s*:\s*PageObservationCoordinator\s*,",
            r"\bsharedCoordinator\s*=\s*sharedPageObservationCoordinator\b",
            r"\bisObservationActive\s*=\s*isAiReplyActive\b",
            r"\bpageObservationCoordinator\.scheduleExplicitFullInspection\s*\(",
            r"\bval\s+arrivalStatus\s*=\s*greetingFlow\.observeTaskPageArrival\(watch\s*=\s*true\)",
            r"\barrivalStatus\.confirmed\s*->\s*\{\s*startReceivedGreetingsTaskFromConfirmedPage\s*\(\s*ConfirmedGreetingsListEvidence\.Observed\(arrivalStatus\)",
        ),
        "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskFlowController.kt": (
            r"\bval\s+observed\s*=\s*observeReceivedGreetingsPageForUnifiedValidation\(\)",
            r"\bval\s+status\s*=\s*if\s*\(watch\)\s*onReceivedGreetingsPageSnapshot\(observed\)\s*else\s+observed",
            r"\breturn\s+TaskArrivalEvidence\(\s*confirmed\s*=\s*status\s*==\s*ReceivedGreetingsPageArrivalStatus\.LIST_CONFIRMED\b",
        ),
        "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskIntegrationFactory.kt": (
            r"\bpageArrivalWatcher\s*=\s*ReceivedGreetingsPageArrivalWatcher\s*\(",
            r"\bscheduleReadOnlyObservation\s*=\s*pageObservationCoordinator::scheduleReadOnlyObservation\b",
        ),
        "business/src/main/kotlin/com/freedom/features/aireply/shared/read/MomoPageObservationCoordinator.kt": (
            r"\bsharedCoordinator\s*:\s*PageObservationCoordinator\b",
            r"\bisEnabled\s*=\s*isObservationActive\b",
            r"\bpageInspectionTask\s*=\s*observationCoordinator\.scheduleReadOnlyObservation\s*\(",
        ),
        "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/observation/ReceivedGreetingsPageArrivalWatcher.kt": (
            r"\bprivate\s+val\s+scheduleReadOnlyObservation\s*:\s*\(Long,\s*\(\)\s*->\s*Unit\)",
            r"\bretryTask\s*=\s*scheduleReadOnlyObservation\s*\(",
            r"\bfallbackTask\s*=\s*scheduleReadOnlyObservation\s*\(",
        ),
        "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt": (
            r"\bprivate\s+val\s+pageObservationCoordinator\s*:\s*PageObservationCoordinator\s*,",
            r"\bprivate\s+val\s+observationCoordinator\s*=\s*pageObservationCoordinator\b",
            r"\bisEnabled\s*=\s*\{\s*isMonitoringRunning\(\)\s*&&\s*isBrowseModeActive\(\)\s*\}",
            r"\baccountBrowseRuntime\.onCoalescedPageObservation\s*\(",
        ),
        "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt": (
            r"\bfun\s+onCoalescedPageObservation\s*\(",
            r"\bphase\s+!in\s+eligiblePhases\b",
            r"\bscheduleStep\s*\(\s*delayMs\s*\)",
        ),
        "core/src/main/kotlin/com/freedom/core/runtime/PageObservationCoordinator.kt": (
            r"\bfun\s+scheduleReadOnlyObservation\s*\(",
            r"\bisEnabled\s*:\s*\(\)\s*->\s*Boolean\b",
            r"\bisEnabled\(\)\s*&&\s*\(eventTypes\.isEmpty\(\)",
        ),
    }
    for rel, patterns in required.items():
        code = code_by_path.get(rel, "")
        for pattern in patterns:
            if not re.search(pattern, code):
                issues.append(f"P2 unified page observation missing required wiring: {rel}: {pattern}")
    forbidden = {
        "business/src/main/kotlin/com/freedom/features/aireply/shared/read/MomoPageObservationCoordinator.kt": (
            r"\b(?:Shared)?PageObservationCoordinator\s*\(\s*scheduler\b",
            r"\bonReceivedGreetingsConfirmed\b",
            r"\bpageInspectionTask\s*=\s*scheduler\.schedule\s*\(",
            r"\bstartReceivedGreetingsTaskFromConfirmedPage\s*\(",
        ),
        "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/observation/ReceivedGreetingsPageArrivalWatcher.kt": (
            r"\bonPageConfirmed\b",
            r"\bscheduler\.schedule\s*\(",
        ),
        "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt": (
            r"\bPageObservationCoordinator\s*\(\s*taskScheduler\b",
        ),
        "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt": (
            r"\bpageInspectionTask\s*=\s*scheduler\.schedule\s*\(",
        ),
    }
    for rel, patterns in forbidden.items():
        code = code_by_path.get(rel, "")
        for pattern in patterns:
            if re.search(pattern, code):
                issues.append(f"P2 page observer bypasses common scheduler or task boundary: {rel}: {pattern}")
    browse = code_by_path.get(
        "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt", ""
    )
    if re.search(
        r"private\s+fun\s+onCoalescedPageObservationRequested\s*\([^)]*\)\s*\{"
        r"[^}]*\baccountBrowseRuntime\.scheduleStep\s*\(", browse
    ):
        issues.append("P2 page observer callback directly schedules a business step")
    return issues


def unified_task_lifecycle_violations(code_by_path: dict[str, str]) -> list[str]:
    """P3: the process run clock invalidates one shared task slot before mode callbacks."""
    issues: list[str] = []
    root_rel = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
    session_rel = "app/src/main/java/com/freedom/application/runtime/RunSessionCoordinator.kt"
    task_rel = "core/src/main/kotlin/com/freedom/core/runtime/TaskCoordinator.kt"
    execution_rel = "core/src/main/kotlin/com/freedom/core/runtime/TaskExecutionController.kt"
    ai_rel = "business/src/main/kotlin/com/freedom/features/aireply/shared/task/AiReplyTaskLeaseOwner.kt"
    browse_rel = "app/src/main/java/com/freedom/adapters/runtime/android/AccountBrowseModeRuntimeAdapter.kt"

    nearby_rel = _MODE_ADAPTER + "NearbyBrowseModeRuntimeAdapter.kt"

    required = {
        root_rel: (
            r"\bgenerationClock\s*=\s*root\.runGenerationClock\b",
            r"\btaskCoordinator\s*=\s*root\.taskCoordinator\b",
            r"\bTaskCoordinator\s*\(\s*uiOperationOwnershipCoordinator\s*\)",
        ),
        session_rel: (
            r"\bprivate\s+val\s+taskCoordinator\s*:\s*TaskCoordinator\?\s*=\s*null\b",
            r"\bval\s+newGeneration\s*=\s*generationClock\.advance\(\)\s*taskCoordinator\?\.advanceRunGeneration\s*\(\s*newGeneration\s*\)",
        ),
        task_rel: (
            r"\bfun\s+advanceRunGeneration\s*\(\s*runGeneration\s*:\s*Long\s*\)",
            r"\bif\s*\(\s*runGeneration\s*<=\s*latestRunGeneration\s*\)\s*return\b",
            r"\bactiveLease\?\.let\s*\{\s*uiOperationOwnership\.release\s*\(\s*it\.uiOperationLease\s*\)\s*\}",
            r"\bactiveLease\s*=\s*null\b",
            r"\blatestRunGeneration\s*=\s*runGeneration\b",
            r"\bif\s*\(\s*runGeneration\s*>\s*latestRunGeneration\s*\)\s*advanceRunGeneration\s*\(\s*runGeneration\s*\)",
            r"\bfun\s+activeTaskId\s*\(\s*\)\s*:\s*String\?\s*=\s*currentLease\s*\(\s*\)\?\.taskId\b",
        ),
        execution_rel: (
            r"\btaskCoordinator\.isCurrent\s*\(\s*current\s*\)",
            r"\btaskCoordinator\.transfer\s*\(\s*current\s*,\s*taskId\s*\)",
            r"\btaskCoordinator\.tryAcquire\s*\(\s*taskId\s*,\s*generation\s*\)",
            r"\bgeneration\s*!=\s*currentRunGeneration\s*\(\s*\)",
        ),
        ai_rel: (
            r"\bprivate\s+val\s+delegate\s*=\s*TaskExecutionController\s*\(",
            r"\bcoordinator\s*=\s*coordinator\b",
        ),
        nearby_rel: (
            r"\bTaskExecutionController\s*\(\s*taskCoordinator\s*,\s*currentRunGeneration",
            r"\bexecution\.beginRun\s*\(\s*generation\s*\)",
            r"\bexecution\.claim\s*\(\s*taskId",
            r"\bexecution\.release\s*\(\s*NEARBY_BROWSE_TASK",
        ),
        browse_rel: (
            r"\bprivate\s+val\s+taskExecutionController\s*=\s*TaskExecutionController\s*\(",
            r"\bcoordinator\s*=\s*taskCoordinator\b",
            r"\btaskExecutionController\.beginRun\s*\(\s*currentRunGeneration\(\)\s*\)",
            r"\btaskExecutionController\.claim\s*\(\s*TASK_ID\s*,\s*reason\s*\)",
            r"\btaskExecutionController\.release\s*\(\s*TASK_ID\s*,\s*reason\s*\)",
        ),
    }
    for rel, patterns in required.items():
        code = code_by_path.get(rel, "")
        for pattern in patterns:
            if not re.search(pattern, code):
                issues.append(f"P3 task lifecycle unified wiring missing: {rel}: {pattern}")

    root = code_by_path.get(root_rel, "")
    shared_coordinator = r"\btaskCoordinator\s*=\s*root\.taskCoordinator\b"
    nearby = re.search(r"private val nearbyBrowseRuntimeAdapter[\s\S]*?(?=\n    val runSessionCoordinator)", root)
    if nearby is None or len(re.findall(shared_coordinator, nearby.group())) != 1:
        issues.append("P3/P4 nearby runtime must share root.taskCoordinator")
    original_root = root[:nearby.start()] + root[nearby.end():] if nearby else root
    if len(re.findall(shared_coordinator, original_root)) != 5:
        issues.append("P3/P4 all five production consumers (gesture, AI, Browse, session, authorization) must share root.taskCoordinator")

    production = {
        rel: code for rel, code in code_by_path.items()
        if "/src/main/" in rel and rel.endswith(".kt")
    }
    approved_execution_owners = {ai_rel: 1, browse_rel: 1, nearby_rel: 1}
    execution_owners = {}
    for rel, code in production.items():
        if "TaskExecutionController" in code:
            body = re.sub(r"\bclass\s+TaskExecutionController\b(?=\s*\()", "", code)
            count = source_match_count(r"\bTaskExecutionController\s*\(", body)
            if count:
                execution_owners[rel] = count
        if rel != session_rel and rel != task_rel and "advanceRunGeneration" in code and re.search(
            r"\.advanceRunGeneration\s*\(", code
        ):
            issues.append(f"P3 run generation must advance only in the session/task coordinators: {rel}")
    if execution_owners != approved_execution_owners:
        issues.append(
            "P3 shared task execution controller construction drift: "
            f"expected {approved_execution_owners}; found {execution_owners}"
        )
    session_creators = {
        rel: len(re.findall(r"\bRunSessionCoordinator\s*\(", re.sub(
            r"\bclass\s+RunSessionCoordinator\b(?=\s*\()", "", code
        )))
        for rel, code in production.items() if "RunSessionCoordinator" in code
    }
    session_creators = {rel: count for rel, count in session_creators.items() if count}
    if session_creators != {root_rel: 1}:
        issues.append(f"P3 session coordinator construction drift: {session_creators}")
    return issues


def unified_recovery_adapter_registration_violations(code_by_path: dict[str, str]) -> list[str]:
    """P5: one registered, task-scoped recovery route adapter contract for every feature."""
    issues: list[str] = []
    router_rel = "core/src/main/kotlin/com/freedom/core/runtime/PageFingerprintRouter.kt"
    coordinator_rel = "core/src/main/kotlin/com/freedom/core/runtime/PageObservationCoordinator.kt"
    ai_rel = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
    browse_rel = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt"
    adapter_rels = {
        "business/src/main/kotlin/com/freedom/features/aireply/privatemessages/recovery/MessageListRecoveryRouteAdapter.kt":
            (r"\btaskId\s*:\s*String\s*=\s*PrivateMessagesTaskController\.TASK_ID\b",),
        "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsRecoveryRouteAdapter.kt":
            (r"\btaskId\s*:\s*String\s*=\s*ReceivedGreetingsTaskController\.TASK_ID\b",),
        "business/src/main/kotlin/com/freedom/features/aireply/privatemessages/recovery/ChatDetailRecoveryRouteAdapter.kt":
            (r"\btaskId\s*:\s*String\s*=\s*PrivateMessagesTaskController\.TASK_ID\b",
             r"\bprimaryForTask\s*:\s*Boolean\s*=\s*false\b"),
        "business/src/main/kotlin/com/freedom/features/accountbrowse/DynamicFeedRecoveryRouteAdapter.kt":
            (r"\btaskId\s*:\s*String\s*=",),
    }
    required = {
        router_rel: (
            r"\binterface\s+PageRecoveryRouteAdapter\b",
            r"\bval\s+taskId\s*:\s*String\s+get\s*\(\s*\)\s*=\s*routeId\b",
            r"\bval\s+primaryForTask\s*:\s*Boolean\s+get\s*\(\s*\)\s*=\s*true\b",
            r"\bclass\s+PageRecoveryAdapterRegistry\b",
            r"\bfun\s+register\s*\(\s*adapter\s*:\s*PageRecoveryRouteAdapter\s*\)",
            r"\bfun\s+primaryForTask\s*\(\s*taskId\s*:\s*String\s*\)",
            r"\bfun\s+adapterForRoute\s*\(\s*routeId\s*:\s*String\s*\)",
            r"\bfun\s+match\s*\(\s*fingerprint\s*:\s*PageFingerprint\s*,\s*allowedTaskIds\s*:\s*Set<String>\s*\)",
            r"\bit\.taskId\s+in\s+allowedTaskIds\s*&&\s*it\.matches\s*\(\s*fingerprint\s*\)",
            r"\bit\.routeId\s*!=\s*adapter\.routeId\s*&&\s*it\.taskId\s*==\s*adapter\.taskId",
        ),
        coordinator_rel: (
            r"\brecoveryAdapterRegistry\s*=\s*PageRecoveryAdapterRegistry\s*\(\s*\)",
            r"\bfun\s+registerRecoveryAdapter\s*\(\s*adapter\s*:\s*PageRecoveryRouteAdapter\s*\)",
            r"\brecoveryAdapterRegistry\.register\s*\(\s*adapter\s*\)",
            r"\bcheck\s*\(\s*adapter\.routeId\s+!in\s+fingerprintRouter\.registeredRouteIds\s*\(\s*\)\s*\)",
            r"\bcheck\s*\(\s*recoveryAdapterRegistry\.adapterForRoute\s*\(\s*route\.routeId\s*\)\s*==\s*null\s*\)",
            r"\bfun\s+matchRecoveryAdapter\s*\(",
            r"\brecoveryAdapterRegistry\.match\s*\(\s*fingerprint\s*,\s*allowedTaskIds\s*\)",
            r"\bfun\s+primaryRecoveryAdapterForTask\s*\(",
            r"\bfun\s+recoveryAdapterForRoute\s*\(",
            r"\brecoveryAdapterRegistry\.unregister\s*\(\s*routeId\s*\)",
        ),
        ai_rel: (
            r"\bregisterRecoveryAdapter\s*\(\s*messageListRecoveryRoute\s*\)",
            r"\bregisterRecoveryAdapter\s*\(\s*receivedGreetingsRecoveryRoute\s*\)",
            r"\bregisterRecoveryAdapter\s*\(\s*chatDetailRecoveryRoute\s*\)",
            r"\bmatchRecoveryAdapter\s*\(\s*pageFingerprint\s*,\s*setOf\s*\(\s*PRIVATE_MESSAGES_TASK_ID\s*,\s*RECEIVED_GREETINGS_TASK_ID\s*\)",
            r"\brecoveryAdapterForRoute\s*\(\s*routeId\s*\)\?\.taskId\b",
            r"\bprimaryRecoveryAdapterForTask\b",
        ),
        browse_rel: (
            r"\bregisterRecoveryAdapter\s*\(\s*dynamicFeedRecoveryRoute\s*\)",
            r"\bmatchRecoveryAdapter\s*\(",
            r"\ballowedTaskIds\s*=\s*setOf\s*\(\s*dynamicFeedRecoveryRoute\.taskId\s*\)",
        ),
        **adapter_rels
    }
    for rel, patterns in required.items():
        code = code_by_path.get(rel, "")
        for pattern in patterns:
            if not re.search(pattern, code):
                issues.append(f"P5 shared recovery adapter registration missing: {rel}: {pattern}")

    # The typed checkpoint-to-durable-record adapters already share
    # RecoveryCheckpointAdapter<T>; keep all three existing business calls and
    # their business-owned persistence rather than weakening the resume gates.
    checkpoint_interface = (
        "business/src/main/kotlin/com/freedom/features/recovery/RecoveryCheckpointAdapter.kt"
    )
    if not re.search(r"\binterface\s+RecoveryCheckpointAdapter\s*<\s*T\s*>",
                     code_by_path.get(checkpoint_interface, "")):
        issues.append("P5 typed checkpoint mapper interface must remain shared")

    raw_fingerprint_registration = re.compile(r"\bregisterFingerprintRoute\s*\(")
    local_fallback = re.compile(r"\blistOf\s*\(\s*messageListRecoveryRoute\s*,")
    for rel in (ai_rel, browse_rel):
        code = code_by_path.get(rel, "")
        if raw_fingerprint_registration.search(code) or local_fallback.search(code):
            issues.append(f"P5 business routes must use shared recovery adapter registry: {rel}")
    if re.search(r"\bwhen\s*\(\s*routeId\s*\)", code_by_path.get(ai_rel, "")):
        issues.append("P5 AI recovery task lookup must use registered adapter ownership")
    if re.search(r"\bmatchFingerprint\s*\(", code_by_path.get(browse_rel, "")):
        issues.append("P5 browse recovery route match must be scoped by task")

    production = {
        rel: code for rel, code in code_by_path.items()
        if "/src/main/" in rel and rel.endswith(".kt")
    }
    constructs = {
        rel: source_match_count(r"\bPageRecoveryAdapterRegistry\s*\(", code)
        for rel, code in production.items() if "PageRecoveryAdapterRegistry" in code
    }
    constructs = {rel: number for rel, number in constructs.items() if number}
    if constructs != {coordinator_rel: 1}:
        issues.append(f"P5 recovery adapter registry construction drift: {constructs}")
    return issues


def unified_recovery_transaction_manager_violations(code_by_path: dict[str, str]) -> list[str]:
    """P6: identified UNKNOWN and included retryables converge before local reducers."""
    issues: list[str] = []
    manager_rel = "business/src/main/kotlin/com/freedom/features/recovery/UnifiedRecoveryTransactionManager.kt"
    dispatcher_rel = "business/src/main/kotlin/com/freedom/features/recovery/RecoveryEventDispatcher.kt"
    app_rel = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
    ai_rel = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
    browse_rel = "business/src/main/kotlin/com/freedom/features/accountbrowse/DynamicPageRecovery.kt"
    browse_runtime = "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt"
    workflow = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt"
    wiring = "business/src/main/kotlin/com/freedom/features/aireply/shared/recovery/CheckpointVerificationWiring.kt"
    list_verifier = "business/src/main/kotlin/com/freedom/features/aireply/privatemessages/recovery/MessageListCheckpointVerification.kt"
    greetings_verifier = "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsCheckpointVerification.kt"

    required = {
        manager_rel: (
            r"\bclass\s+UnifiedRecoveryTransactionManager\s*\(",
            r"\bcurrentRunGeneration\s*:\s*\(\)\s*->\s*Long",
            r"\bprivate\s+val\s+transactions\s*=\s*LinkedHashMap\s*<\s*LaneKey",
            r"\bfun\s+dispatch\s*\(",
            r"\bidentity\.runGeneration\s*!=\s*generation",
            r"\bidentity\.observationGeneration\s*<\s*old\.observationGeneration",
            r"\bfun\s+completeVerified\s*\(",
            r"\bfun\s+snapshot\s*\(",
            r"\bval\s+key\s*=\s*LaneKey\s*\(\s*identity\.taskId\s*,\s*laneId\s*\)",
            r"\bval\s+next\s*=\s*apply\s*\(\s*\)",
            r"\bevent\s*==\s*RecoveryTransactionEvent\.ResumeCompleted\s*&&\s*next\s*==\s*RecoveryTransactionState\.ACTIVE",
        ),
        dispatcher_rel: (
            r"\bprivate\s+val\s+sharedManager\s*:\s*UnifiedRecoveryTransactionManager\?",
            r"\bprivate\s+val\s+managerLaneId\s*:\s*String",
            r"\bsharedManager\?\.dispatch\s*\(",
            r"\btransaction\.dispatch\s*\(\s*envelope\s*\)",
            r"\bif\s*\(\s*accepted\s*\)\s*activeIdentity\s*=\s*eventIdentity",
        ),
        app_rel: (
            r"\bval\s+recoveryTransactionManager\s+by\s+lazy\b",
            r"\bUnifiedRecoveryTransactionManager\s*\(\s*currentRunGeneration\s*=\s*runGenerationClock::current",
            r"\brecoveryTransactionManager\s*=\s*root\.recoveryTransactionManager",
        ),
        ai_rel: (
            r"\bsharedManager\s*=\s*recoveryTransactionManager",
            r"\brecoveryTransactionManager\s*=\s*recoveryTransactionManager",
            r"\brequestUnifiedPauseAndCheckpoint\s*\(\s*activeTask\s*,",
            r"\brequestUnifiedPauseAndCheckpoint\s*\(\s*PRIVATE_MESSAGES_TASK_ID\s*,",
            r"\bprivate\s+fun\s+recoverRetryablePrivateList\s*\(",
            r"\bbusinessPageKind\s*==\s*ChatPageKind\.UNKNOWN\s*&&\s*taskLeaseOwner\.activeTaskId\s*\(\s*\)\s*==\s*PRIVATE_MESSAGES_TASK_ID",
            r"\bval\s+checkpointRequested\s*=\s*sessionRunStarted\s*&&\s*activeTask\s*!=\s*null",
            r"\brecoveryTransactionManager\?\.completeVerified\s*\(",
        ),
        workflow: (r"\brecoveryTransactionManager\s*=\s*recoveryTransactionManager",),
        browse_runtime: (r"\bsharedManager\s*=\s*recoveryTransactionManager",),
        browse_rel: (
            r"\bsharedManager\s*:\s*UnifiedRecoveryTransactionManager\?",
            r"\bsharedManager\s*=\s*sharedManager",
            r"\brecoveryScheduler\.begin\s*\(",
            r"\bRecoveryTransactionEvent\.UnknownPage\s*\(",
        ),
        wiring: (
            r"\bmanagerLaneId\s*=\s*laneId",
            r"\bsharedManager\s*=\s*manager",
        ),
        list_verifier: (
            r"\bCheckpointVerificationWiring\.newDispatcher\s*\(",
            r"\bCheckpointVerificationWiring\.newDispatcher\s*\(\s*onLog\s*,\s*recoveryTransactionManager\s*,",
        ),
        greetings_verifier: (
            r"\bCheckpointVerificationWiring\.newDispatcher\s*\(",
            r"\bCheckpointVerificationWiring\.newDispatcher\s*\(\s*onLog\s*,\s*recoveryTransactionManager\s*,",
        ),
    }
    for rel, patterns in required.items():
        code = code_by_path.get(rel, "")
        for pattern in patterns:
            if not re.search(pattern, code):
                issues.append(f"P6 unified recovery transaction manager wiring missing: {rel}: {pattern}")

    if len(re.findall(r"\brecoverRetryablePrivateList\s*\(", code_by_path.get(ai_rel, ""))) < 7:
        issues.append("P6 AI retryable unread, unexpected page and UNKNOWN must use six managed recovery call sites")

    constructed = {
        rel: source_match_count(r"\bUnifiedRecoveryTransactionManager\s*\(", code)
        for rel, code in code_by_path.items()
        if "/src/main/" in rel and rel.endswith(".kt") and "UnifiedRecoveryTransactionManager" in code
    }
    # Strip the class declaration from the one legitimate source.
    constructed[manager_rel] = len(re.findall(
        r"\bUnifiedRecoveryTransactionManager\s*\(",
        re.sub(r"\bclass\s+UnifiedRecoveryTransactionManager(?=\s*\()", "",
               code_by_path.get(manager_rel, ""))
    ))
    constructed = {rel: n for rel, n in constructed.items() if n}
    if constructed != {app_rel: 1}:
        issues.append(f"P6 manager must be constructed only by AppCompositionRoot: {constructed}")
    return issues


def legacy_architecture_bypass_violations(code_by_path: dict[str, str]) -> list[str]:
    """P7: legacy event, route, and reducer paths cannot coexist with unified owners."""
    issues: list[str] = []
    pipeline_rel = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityEventPipeline.kt"
    root_rel = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
    coordinator_rel = "core/src/main/kotlin/com/freedom/core/runtime/PageObservationCoordinator.kt"
    dispatcher_rel = "business/src/main/kotlin/com/freedom/features/recovery/RecoveryEventDispatcher.kt"
    manager_rel = "business/src/main/kotlin/com/freedom/features/recovery/UnifiedRecoveryTransactionManager.kt"
    browse_rel = "business/src/main/kotlin/com/freedom/features/accountbrowse/DynamicPageRecovery.kt"
    ai_rel = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
    pipeline = code_by_path.get(pipeline_rel, "")
    coordinator = code_by_path.get(coordinator_rel, "")
    dispatcher = code_by_path.get(dispatcher_rel, "")
    manager = code_by_path.get(manager_rel, "")
    browse = code_by_path.get(browse_rel, "")
    ai = code_by_path.get(ai_rel, "")

    required = {
        pipeline_rel: (
            r"\bprivate\s+val\s+unifiedAccessibilityEntry\s*:\s*UnifiedAccessibilityEntry\s*[,)]",
            r"\bunifiedAccessibilityEntry\.accept\s*\(\s*UnifiedAccessibilityEvent\.GlobalTouch",
            r"\bunifiedAccessibilityEntry\.accept\s*\(\s*UnifiedAccessibilityEvent\.TargetApplication",
            r"\bunifiedAccessibilityEntry\.accept\s*\(\s*UnifiedAccessibilityEvent\.ActivityTransition",
        ),
        coordinator_rel: (
            r"\brecoveryAdapterRegistry\.register\s*\(\s*adapter\s*\)",
            r"\bcheck\s*\(\s*adapter\.routeId\s+!in\s+fingerprintRouter\.registeredRouteIds\s*\(\s*\)\s*\)",
            r"\bcheck\s*\(\s*recoveryAdapterRegistry\.adapterForRoute\s*\(\s*route\.routeId\s*\)\s*==\s*null\s*\)",
            r"\bfun\s+unregisterRecoveryAdapter\s*\(",
        ),
        dispatcher_rel: (
            r"\bif\s*\(\s*sharedManager\s*!=\s*null\s*\)",
            r"\bsharedManager\b",
            r"\bmanager\.dispatch\s*\(\s*identity\s*,\s*event\s*,\s*transaction\.state\s*,\s*managerLaneId\s*\)",
            r"\bfun\s+observeFingerprint\s*\(",
        ),
        manager_rel: (
            r"\bnext\s*!=\s*RecoveryTransactionState\.ACTIVE",
            r"\bfun\s+restartVerificationLane\s*\(",
            r"\blaneId\s*==\s*PRIMARY_LANE",
        ),
        browse_rel: (
            r"\bprivate\s+val\s+checkpointDispatcher\s*=\s*RecoveryEventDispatcher\s*\(",
            r"\bmanagerLaneId\s*=\s*",
            r"\btransaction\s*=\s*checkpointDispatcher\b",
            r"\bdispatcher\.activate\s*\(\s*identity\s*\(",
            r"\brecoveryObservationGeneration\b",
            r"\brecoveryTransactionManager\?\.completeVerified\s*\(",
            r"\brecoveryTransactionManager\?\.restartVerificationLane\s*\(",
            r"\bif\s*\(\s*checkpointVerifier\s*!=\s*null\s*\)\s*checkpointDispatcher\.state",
            r"\bif\s*\(\s*checkpointVerifier\s*!=\s*null\s*\)\s*checkpointDispatcher\.stableVerificationSamples",
        ),
        ai_rel: (
            r"\bprivate\s+fun\s+activateRecoveryIdentity\s*\(",
            r"\brouteId\s*:\s*String\s*=\s*recoveryRouteIdForTask\s*\(",
            r"\brouteId\s*=\s*chatDetailRecoveryRoute\.routeId\b",
        ),
    }
    for rel, expressions in required.items():
        code = code_by_path.get(rel, "")
        for pattern in expressions:
            if not re.search(pattern, code):
                issues.append(f"P7 bypass migration missing: {rel}: {pattern}")

    # The platform pipeline must not expose its former direct business callbacks,
    # even as nullable test fixtures. Tests now inject the unified gateway as well.
    if re.search(r"\bdispatch(?:TargetApplicationEvent|GlobalTouchEvent|ActivityTransition)\b", pipeline):
        issues.append(f"P7 legacy business callback remains in event pipeline: {pipeline_rel}")
    if re.search(r"\bunifiedAccessibilityEntry\s*!=\s*null\b", pipeline):
        issues.append(f"P7 nullable unified-entry fallback remains: {pipeline_rel}")
    if re.search(r"\bdispatch(?:TargetApplicationEvent|GlobalTouchEvent|ActivityTransition)\s*=", code_by_path.get(root_rel, "")):
        issues.append(f"P7 app root still injects direct business event callbacks: {root_rel}")

    # Recovery adapters cannot be copied into the unscoped fingerprint router.
    if re.search(r"\bfingerprintRouter\.register\s*\(\s*adapter\.asRoute\s*\(", coordinator):
        issues.append(f"P7 duplicate recovery route registration remains: {coordinator_rel}")
    if re.search(r"\brecoveryAdapterRegistry\.unregister\s*\(\s*route\.routeId\s*\)", coordinator):
        issues.append(f"P7 raw route can evict a task-scoped adapter: {coordinator_rel}")

    # All production unidentified events and fingerprint samples must be rejected
    # or admitted via the process-owned transaction manager respectively.
    if not re.search(r"\bif\s*\(\s*eventIdentity\s*==\s*null\s*\)[\s\S]{0,440}"
                     r"\bif\s*\(\s*sharedManager\s*!=\s*null\s*\)[\s\S]{0,200}"
                     r"\breturn\s+transaction\.state\b", dispatcher):
        issues.append(f"P7 unbound recovery event can bypass manager: {dispatcher_rel}")
    if re.search(r"\bfun\s+observeFingerprint\s*\([^)]*\)\s*:\s*RecoveryTransactionState\s*=\s*"
                 r"transaction\.observeFingerprint\s*\(", dispatcher):
        issues.append(f"P7 fingerprint observation bypasses manager: {dispatcher_rel}")
    if re.search(r"\btransaction\s*=\s*dispatcher\b", browse):
        issues.append(f"P7 browse checkpoint and UNKNOWN reuse one reducer lane: {browse_rel}")

    send_block = re.search(
        r"\bprivate\s+fun\s+requestSendConfirmationRecovery\s*\([^)]*\)[\s\S]*?"
        # R06-B moved pageIdentityChanged; ownsTask is now the next method.
        r"(?=\bprivate\s+fun\s+ownsTask\s*\()", ai)
    if send_block is None or re.search(
        r"\bRecoveryEventIdentity\s*\(|\brecoveryContext\.request\s*\(", send_block.group(0)
    ):
        issues.append(f"P7 send confirmation still owns duplicate recovery identity logic: {ai_rel}")
    return issues


def android_ui_mutation_bypass_violations(code_by_path: dict[str, str]) -> list[str]:
    """Reject direct Android accessibility writes outside their audited platform outlets.

    Call-site ownership and exact existing counts are deliberately pinned; this is a
    Kotlin lexical guard, not a substitute for runtime authorization tests. Inputs
    are already stripped of comments and literals by inspect_project.
    """
    gateway = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityGateway.kt"
    coordinator = (
        "gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/"
        "GestureExecutionCoordinator.kt"
    )
    dispatcher = (
        "gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/"
        "android/AndroidGestureDispatcher.kt"
    )
    # Audited platform owners and call sites; do not allow another direct write
    # merely because it was added inside an otherwise approved file.
    approved_calls = {
        (gateway, "node", "performAction"): 1,
        (gateway, "service", "performGlobalAction"): 1,
        # One exact 5-argument call preserves command identity, live guard, and platform receipt.
        (gateway, "gestureDispatcher", "dispatchGesture"): 1,
        (coordinator, "dispatcher", "dispatchGesture"): 1,
        (dispatcher, "service", "dispatchGesture"): 3,
    }
    call = re.compile(
        r"\b(?P<receiver>[A-Za-z_]\w*(?:\s*\.\s*[A-Za-z_]\w*)*)"
        r"\s*(?:\?\.|!!\s*\.|\.)\s*"
        r"(?P<method>performAction|performGlobalAction|dispatchGesture)\s*\("
    )
    obscured_receiver = re.compile(
        r"\)\s*(?:\?\.|!!\s*\.|\.)\s*"
        r"(?P<method>performAction|performGlobalAction|dispatchGesture)\s*\("
    )
    callable_reference = re.compile(r"::\s*(performAction|performGlobalAction|dispatchGesture)\b")
    counts = {key: 0 for key in approved_calls}
    issues: list[str] = []

    for rel, code in sorted(code_by_path.items()):
        if "/src/main/" not in rel or not rel.endswith(".kt"):
            continue
        # BACK is retired at both the platform and gateway contracts. No new path may restore it.
        if re.search(r"\b(?:GLOBAL_ACTION_BACK|performVerifiedNavigationBack|VERIFIED_AI_BACK)\b|\bGlobalAccessibilityAction\s*\.\s*BACK\b", code):
            issues.append(f"Retired system BACK capability: {rel}")
        if re.search(r"\b(?:BROWSE_NODE_ACTION|performNodeAction|NodeActionRequest)\b|\bNodeAction\s*\.\s*DISMISS\b|\bAccessibilityNodeInfo\s*\.\s*ACTION_DISMISS\b", code):
            issues.append(f"Retired semantic popup close capability: {rel}")
        # All three original patterns require one of these method literals.
        if not any(name in code for name in ("performAction", "performGlobalAction", "dispatchGesture")):
            continue
        for match in call.finditer(code):
            receiver = re.sub(r"\s+", "", match.group("receiver"))
            method = match.group("method")
            key = (rel, receiver, method)
            if key in counts:
                counts[key] += 1
            elif method == "performGlobalAction" and receiver == "accessibilityGateway":
                # Calls through the shared gateway retain its existing runtime checks.
                continue
            else:
                issues.append(
                    f"Direct Android UI mutation bypass: {rel}: {receiver}.{method}"
                )
        # A parenthesized/cast result or a bound method reference must not evade
        # the receiver matcher by changing the shape of the same Android call.
        for match in obscured_receiver.finditer(code):
            issues.append(
                f"Direct Android UI mutation via expression receiver: {rel}: {match.group('method')}"
            )
        for match in callable_reference.finditer(code):
            issues.append(
                f"Direct Android UI mutation callable reference: {rel}: {match.group(1)}"
            )

    for (rel, receiver, method), expected in approved_calls.items():
        actual = counts[(rel, receiver, method)]
        if actual != expected:
            issues.append(
                f"Audited Android UI mutation outlet drift: {rel}: "
                f"{receiver}.{method} expected={expected} actual={actual}"
            )
    return issues


def unified_ui_write_authorization_violations(code_by_path: dict[str, str]) -> list[str]:
    """P4: every business-owned Android mutation must cross the exact lease gate."""
    issues: list[str] = []
    root_rel = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
    gateway_rel = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityGateway.kt"
    core_rel = "core/src/main/kotlin/com/freedom/core/runtime/UiWriteAuthorization.kt"
    root = code_by_path.get(root_rel, "")
    gateway = code_by_path.get(gateway_rel, "")
    core = code_by_path.get(core_rel, "")
    required = {
        root_rel: (
            r"\bval\s+uiWriteAuthorization\s*:\s*UiWriteAuthorization\s+by\s+lazy\b",
            r"\bUiWriteAuthorization\s*\(\s*taskCoordinator\s*=\s*root\.taskCoordinator\b",
            r"\buiWriteAuthorization\s*=\s*uiWriteAuthorization\b",
            r"\buiWriteAuthorization\.permits\s*\(\s*UiWriteScope\.AI_COMPOSER\s*\)",
        ),
        gateway_rel: (
            r"\bprivate\s+val\s+uiWriteAuthorization\s*:\s*UiWriteAuthorization\b",
            r"\buiWriteAuthorization\.permits\s*\(\s*UiWriteScope\.GLOBAL_NAVIGATION\s*\)",
            r"\buiWriteAuthorization\.withAuthorizedWrite\s*\(\s*UiWriteScope\.GLOBAL_NAVIGATION\s*,\s*submit\s*\)",
            r"\buiWriteAuthorization\.withAuthorizedWrite\s*\(\s*UiWriteScope\.AUTONOMOUS_GESTURE\s*,\s*submit\s*\)",
            r"\buiWriteAuthorization\.withAuthorizedWrite\s*\(\s*UiWriteScope\.AI_COMPOSER\s*\)",
            r"\bprivate\s+fun\s+authorizedGestureDispatch\s*\(",
            r"\binspectBoundSafetyClose\?\.invoke\(commandId\)",
            r"\bcurrentActiveWindowPackage\s*\(\s*\)\s*==\s*service\.packageName\b",
        ),
        core_rel: (
            r"\bclass\s+UiWriteAuthorization\s*\(",
            r"\bprivate\s+val\s+taskCoordinator\s*:\s*TaskCoordinator\b",
            r"\bprivate\s+val\s+currentRunGeneration\s*:\s*\(\)\s*->\s*Long\b",
            r"\bprivate\s+val\s+activeRunMode\s*:\s*\(\)\s*->\s*RunMode\?",
            r"\blease\.runGeneration\s*!=\s*runGeneration\b",
            r"\btaskCoordinator\.withCurrentLease\s*\(\s*lease\s*\)",
            r"\bUiWriteScope\.AI_COMPOSER\s*->\s*privateMessages\b",
        ),
    }
    for rel, patterns in required.items():
        code = code_by_path.get(rel, "")
        for pattern in patterns:
            if not re.search(pattern, code):
                issues.append(f"P4 UI mutation authorization missing: {rel}: {pattern}")
    if "isUiOperationOwned" in gateway:
        issues.append("P4 gateway still uses broad any-task authorization")
    if re.search(r"\broot\.taskCoordinator\.activeTaskId\s*\(\s*\)\s*(!=|==)", root):
        issues.append("P4 composition still authorizes UI writes by any active task ID")
    if re.search(r"\bperformCurrentInputAction\s*\([^)]*\)\s*:\s*Boolean\s*=\s*when\b", gateway):
        issues.append("P4 current input focus/set-text bypasses the exact lease gate")
    if re.search(
        r"\boverride\s+fun\s+dispatchGesture\s*\([^)]*\)[\s\S]*?"
        r"=\s*(?:gestureDispatcher\.dispatchGesture|if\s*\(\s*isUiOperationOwned\s*\()",
        gateway
    ):
        issues.append("P4 gesture dispatch bypasses the final authorization outlet")
    # Explicit user calibration and manual-review lock-screen safety are not autonomous
    # business actions. The only permitted direct Android platform mutation owners follow.
    for rel, code in code_by_path.items():
        if not rel.startswith("app/src/main/") or not rel.endswith(".kt"):
            continue
        if rel != gateway_rel and re.search(
            r"\bservice\.performGlobalAction\s*\(|\b(?:node|target)\.performAction\s*\(", code
        ):
            issues.append(f"P4 direct Android node/global mutation bypass: {rel}")
    issues.extend(android_ui_mutation_bypass_violations(code_by_path))
    return issues


def unified_business_event_entry_violations(code_by_path: dict[str, str]) -> list[str]:
    """P1 production wiring: all business notifications cross one normalized entry."""
    issues: list[str] = []
    root_rel = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
    pipeline_rel = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityEventPipeline.kt"
    service_rel = "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt"
    contract_rel = "core/src/main/kotlin/com/freedom/core/accessibility/api/UnifiedAccessibilityEntry.kt"
    root = code_by_path.get(root_rel, "")
    pipeline = code_by_path.get(pipeline_rel, "")
    service = code_by_path.get(service_rel, "")
    contract = code_by_path.get(contract_rel, "")
    required = {
        root_rel: (root, (
            r"\bval\s+unifiedAccessibilityEntry\s*:\s*UnifiedAccessibilityEntry\b",
            r"unifiedAccessibilityEntry\s*=\s*unifiedAccessibilityEntry",
            r"\bUnifiedAccessibilityEvent\.TargetApplication\b",
            r"\bUnifiedAccessibilityEvent\.GlobalTouch\b",
            r"\bUnifiedAccessibilityEvent\.ActivityTransition\b",
            r"\bUnifiedAccessibilityEvent\.NavigationObservation\b",
        )),
        pipeline_rel: (pipeline, (
            r"\bprivate\s+val\s+unifiedAccessibilityEntry\s*:\s*UnifiedAccessibilityEntry\s*[,)]",
            r"\bunifiedAccessibilityEntry\.accept\s*\(\s*UnifiedAccessibilityEvent\.TargetApplication",
            r"\bunifiedAccessibilityEntry\.accept\s*\(\s*UnifiedAccessibilityEvent\.GlobalTouch",
            r"\bunifiedAccessibilityEntry\.accept\s*\(\s*UnifiedAccessibilityEvent\.ActivityTransition",
        )),
        service_rel: (service, (
            r"\baccessibilityEventForwarder\.accept\s*\(\s*event\s*\)",
            r"\bunifiedAccessibilityEntry\.accept\s*\(\s*UnifiedAccessibilityEvent\.NavigationObservation",
        )),
        contract_rel: (contract, (
            r"\bsealed\s+interface\s+UnifiedAccessibilityEvent\b",
            r"\bfun\s+accept\s*\(\s*event\s*:\s*UnifiedAccessibilityEvent\s*\)",
        )),
    }
    for rel, (code, expressions) in required.items():
        if not code:
            issues.append(f"P1 unified entry source missing: {rel}")
        for expression in expressions:
            if not re.search(expression, code):
                issues.append(f"P1 unified business entry wiring missing: {rel}: {expression}")
    if re.search(r"\baiReplyObservationRuntime\.(?:onSelfNavigationAttached|onUnmatchedNavigationObserved)\s*\(", service):
        issues.append(f"P1 window callback directly bypasses unified business entry: {service_rel}")
    if re.search(r"\bdispatch(?:TargetApplicationEvent|GlobalTouchEvent|ActivityTransition)\s*=\s*"
                 r"runSessionCoordinator::", root):
        issues.append(f"P1 pipeline still binds direct business dispatch callbacks: {root_rel}")
    return issues


def unified_accessibility_entry_violations(code_by_path: dict[str, str]) -> list[str]:
    """Require every production AccessibilityService callback to use the one event gateway."""
    issues: list[str] = []
    production = {
        rel: code for rel, code in code_by_path.items()
        if "/src/main/" in rel and rel.endswith(".kt")
    }
    callback_declarations = sorted(
        rel for rel, code in production.items()
        if "onAccessibilityEvent" in code and re.search(r"\boverride\s+fun\s+onAccessibilityEvent\s*\(", code)
    )
    service_rel = "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt"
    if callback_declarations != [service_rel]:
        issues.append(
            "AccessibilityService callback must be declared exactly once at "
            f"{service_rel}; found {callback_declarations}"
        )

    service_code = production.get(service_rel, "")
    callback = re.search(
        r"override\s+fun\s+onAccessibilityEvent\s*\([^)]*\)\s*\{(?P<body>[\s\S]*?)\n\s*\}",
        service_code,
    )
    if callback is None:
        issues.append(f"Unified Accessibility entry is missing from {service_rel}")
    else:
        body = callback.group("body")
        if not re.search(r"\baccessibilityEventForwarder\.accept\s*\(", body):
            issues.append(
                "FreedomAccessibilityService.onAccessibilityEvent must only forward to "
                "AndroidAccessibilityEventForwarder.accept"
            )
        if re.search(r"\b(?:pipeline|pageObservationCoordinator|onTargetApplicationEvent|onGlobalTouchEvent)\b", body):
            issues.append(
                "FreedomAccessibilityService.onAccessibilityEvent must not bypass the unified forwarder"
            )
    return issues


def checkpoint_recovery_boundary_violations(code_by_path: dict[str, str]) -> list[str]:
    """Require checkpoint restoration to pass the read-only page-verification gate."""
    issues: list[str] = []
    runtime_rel = "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt"
    recovery_rel = "business/src/main/kotlin/com/freedom/features/accountbrowse/DynamicPageRecovery.kt"
    workflow_rel = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt"
    runtime = code_by_path.get(runtime_rel, "")
    recovery = code_by_path.get(recovery_rel, "")
    workflow = code_by_path.get(workflow_rel, "")

    required = {
        runtime_rel: (runtime, ("restoreFromCheckpoint", "beginCheckpointVerification", "observeDynamicFeedFingerprint")),
        recovery_rel: (recovery, ("CheckpointLoaded", "VerificationStarted", "ResumeRequested", "ResumeCompleted")),
        workflow_rel: (workflow, ("hasPendingCheckpointVerification", "beginCheckpointVerification", "observeDynamicFeedFingerprint")),
    }
    for rel, (code, tokens) in required.items():
        if not code:
            issues.append(f"Checkpoint recovery boundary source is missing: {rel}")
            continue
        missing = [token for token in tokens if token not in code]
        if missing:
            issues.append(f"Checkpoint recovery gate is incomplete in {rel}: missing {missing}")

    if runtime and re.search(r"checkpointRepository\?\.load\s*\(\)", runtime):
        if not re.search(r"stateMachine\.transitionTo\s*\(\s*AccountBrowsePhase\.PAUSED\s*\)", runtime):
            issues.append("AccountBrowse checkpoint load must enter PAUSED before verification")
        if not re.search(r"dynamicPageRecovery\.restoreFromCheckpoint\s*\(", runtime):
            issues.append("AccountBrowse checkpoint load must activate DynamicPageRecovery")
    if workflow and "startRestoredCheckpointVerification" in workflow:
        start = re.search(
            r"private\s+fun\s+startRestoredCheckpointVerification\s*\(\)\s*\{(?P<body>[\s\S]*?)\n\s*\}",
            workflow,
        )
        if start and not re.search(r"beginCheckpointVerification\s*\(\)", start.group("body")):
            issues.append("Restored checkpoint workflow must begin read-only verification before scheduling")
    return issues


def recovery_transaction_boundary_violations(code_by_path: dict[str, str]) -> list[str]:
    """Hard guardrails for the shared recovery transaction boundary."""
    issues: list[str] = []
    state_machine_paths = {
        rel for rel in code_by_path
        if rel.endswith("/UnifiedRecoveryTransactionStateMachine.kt")
        or rel.endswith("/RecoveryTransactionStateMachine.kt")
    }
    adapter_paths = {
        rel for rel in code_by_path
        if "/adapters/" in rel and "/src/main/" in rel and rel.endswith(".kt")
    }
    business_tokens = re.compile(
        r"\b(?:Momo|MomoSocialAdapter|ChatPageSnapshot|ChatListCandidateSnapshot|"
        r"userlist_item_|hilist_tv_|message_list|receivedGreetings|privateMessages)\b"
    )
    for rel in sorted(state_machine_paths):
        code = code_by_path[rel]
        imports = re.findall(r"^\s*import\s+([A-Za-z_][A-Za-z0-9_.]*)", code, re.MULTILINE)
        leaked = [name for name in imports if name.startswith((
            "com.freedom.adapters.", "com.freedom.data.", "android.", "androidx."
        ))]
        if leaked:
            issues.append(f"Unified recovery state machine imports adapter/platform/data implementation: {rel}: {sorted(set(leaked))}")
        if business_tokens.search(code):
            issues.append(f"Unified recovery state machine contains business-specific page/traversal token: {rel}")
    bypass = re.compile(
        r"\b(?:UnifiedRecoveryTransactionStateMachine|RecoveryTransactionStateMachine)\s*\(|"
        r"\.\b(?:forceResume|resumeWithoutVerification|transitionRecoveryState)\s*\("
    )
    for rel in sorted(adapter_paths):
        if bypass.search(code_by_path[rel]):
            issues.append(f"Adapter bypasses the unified recovery transaction state machine: {rel}")
    return issues


def automatic_recovery_hard_boundary_violations(code_by_path: dict[str, str]) -> list[str]:
    """Prevent legacy manual recovery and regression of the three shared checkpoint gates.

    inspect_project passes Kotlin with comments/literals masked; this is a source-level
    contract, not a substitute for the behavioral recovery/gesture tests or Kotlin CI.
    """
    issues: list[str] = []

    legacy_files = {
        "TieredManualHandoffQuietPeriod.kt",
        "AccountBrowseManualHandoffCoordinator.kt",
    }
    legacy_names = (
        "TieredManualHandoffQuietPeriod", "AccountBrowseManualHandoffCoordinator",
        "allowManualResume", "cancelManualTouchResume", "scheduleManualTouchResume",
        "manualRecoveryLock", "manualHandoffLock", "manualResumeRequired",
        "manualRecoveryRequired", "recoveryRetryExhausted",
    )
    legacy_symbols = re.compile(r"\b(?:" + "|".join(map(re.escape, legacy_names)) + r")\b")
    for rel, code in sorted(code_by_path.items()):
        if "/src/main/" not in rel or not rel.endswith(".kt"):
            continue
        if Path(rel).name in legacy_files or (
            any(name in code for name in legacy_names) and legacy_symbols.search(code)
        ):
            issues.append(f"Legacy manual recovery is forbidden in production: {rel}")

    scheduler_rel = "business/src/main/kotlin/com/freedom/features/recovery/RecoveryScheduler.kt"
    scheduler = code_by_path.get(scheduler_rel)
    if scheduler is None:
        issues.append(f"Shared recovery scheduler source is missing: {scheduler_rel}")
    else:
        backoff = re.search(r"\bBACKOFF_DELAYS_MS\s*=\s*longArrayOf\s*\(([^)]*)\)", scheduler)
        stages = ([int(number.replace("_", "")) for number in
                   re.findall(r"\b(\d[\d_]*)L?\b", backoff.group(1))]
                  if backoff else [])
        if stages != [500, 1000, 2000, 5000, 10000, 30000]:
            issues.append(f"Shared recovery scheduler lost the bounded non-terminal backoff: {scheduler_rel}")
        touch_delay = re.search(
            r"\bTOUCH_ACTIVE_OBSERVATION_DELAY_MS\s*=\s*(\d[\d_]*)L?\b", scheduler
        )
        if touch_delay is None or not 0 < int(touch_delay.group(1).replace("_", "")) <= 30000:
            issues.append(f"Shared recovery touch observation must remain bounded by 30s: {scheduler_rel}")
        scheduler_gates = {
            "read-only observation": r"\bonReadOnlyObservation\s*\(",
            "fresh recovery plan": r"\bfun\s+begin\s*\(",
            "service disconnect isolation": r"\bfun\s+suspendForServiceDisconnect\s*\(",
            "persisted plan restore": r"\bfun\s+restorePersisted\s*\(",
            "touch start cadence": r"\bfun\s+onUserInteractionStarted\s*\(",
            "automatic touch end cadence": r"\bfun\s+onUserInteractionEnded\s*\(",
            "fast retry after touch": r"scheduleNext\s*\(\s*current\s*,\s*INITIAL_BACKOFF_STAGE\s*\)",
            "stale callback token check": r"current\.callbackToken\s*!=\s*token",
            "run generation identity": r"identity\.runGeneration\s*==\s*other\.runGeneration",
            "checkpoint identity": r"identity\.checkpointId\s*==\s*other\.checkpointId",
            "stale observation acceptance": r"other\.observationGeneration\s*>=\s*identity\.observationGeneration",
            "explicit user stop": r"\bfun\s+stopByUser\s*\(",
            "verified completion": r"\bfun\s+completeRecovery\s*\(",
        }
        for label, pattern in scheduler_gates.items():
            if not re.search(pattern, scheduler):
                issues.append(f"Shared recovery scheduler lost {label}: {scheduler_rel}")

    common_verifier_rel = (
        "business/src/main/kotlin/com/freedom/features/recovery/"
        "RecoveryCheckpointVerificationCoordinator.kt"
    )
    common_verifier = code_by_path.get(common_verifier_rel)
    if common_verifier is None:
        issues.append(f"Shared checkpoint verifier source is missing: {common_verifier_rel}")
    else:
        common_requirements = {
            "two stable snapshots": r"stableVerificationSamples\s*<\s*UnifiedRecoveryTransactionStateMachine\.REQUIRED_STABLE_SAMPLES",
            "stale observation generation": r"observationGeneration\s*<=\s*lastObservationGeneration",
            "fresh evidence matching": r"\bevidenceMatches\s*\(",
            "target package evidence": r"evidence\.packageName\s*==\s*checkpoint\.targetPackage",
            "page fingerprint evidence": r"evidence\.pageFingerprint\s*==\s*checkpoint\.pageFingerprint",
            "run generation evidence": r"evidence\.runGeneration\s*==\s*checkpoint\.runGeneration",
            "resume proof": r"RecoveryCheckpointVerificationResult\.ResumeReady\s*\(",
            "explicit completed resume": r"\bfun\s+completeResume\s*\(",
            "verified scheduler completion": r"scheduler\.completeRecovery\s*\(",
        }
        for label, pattern in common_requirements.items():
            if not re.search(pattern, common_verifier):
                issues.append(f"Shared checkpoint verifier lost {label}: {common_verifier_rel}")

    # Keep the existing page fingerprints, business checkpoints and ownership checks
    # in their respective owners; require that every restored branch goes through the
    # common verifier rather than regressing to the old local-only stable-sample gate.
    routes = {
        "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt": {
            "browse checkpoint adapter": r"AccountBrowseRecoveryCheckpointAdapter\s*\(",
            "browse checkpoint mapping": r"checkpointAdapter\.adapt\s*\(",
            "browse checkpoint verification": r"dynamicPageRecovery\.observeRestoredCheckpoint\s*\(",
        },
        "business/src/main/kotlin/com/freedom/features/accountbrowse/DynamicPageRecovery.kt": {
            "shared browse verifier": r"RecoveryCheckpointVerificationCoordinator\s*\(",
            "read-only browse scheduler": r"scheduler\s*=\s*recoveryScheduler",
            "fresh browse evidence": r"requireNotNull\s*\(\s*checkpointVerifier\s*\)\.observe\s*\(",
            "browse resume proof": r"RecoveryCheckpointVerificationResult\.ResumeReady",
            "browse resume completion": r"requireNotNull\s*\(\s*checkpointVerifier\s*\)\.completeResume\s*\(",
        },
        "business/src/main/kotlin/com/freedom/features/aireply/privatemessages/recovery/MessageListCheckpointVerification.kt": {
            "message checkpoint adapter": r"PrivateMessagesRecoveryCheckpointAdapter\s*\(",
            "message checkpoint mapping": r"adapter\.adapt\s*\(",
            "shared message verifier": r"RecoveryCheckpointVerificationCoordinator\s*\(",
            "read-only message scheduler": r"RecoveryScheduler\s*\(",
            "fresh message evidence": r"requireNotNull\s*\(\s*verifier\s*\)\.observe\s*\(",
            "message resume completion": r"current\.completeResume\s*\(",
        },
        "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsCheckpointVerification.kt": {
            "greetings checkpoint adapter": r"ReceivedGreetingsRecoveryCheckpointAdapter\s*\(",
            "greetings checkpoint mapping": r"adapter\.adapt\s*\(",
            "shared greetings verifier": r"RecoveryCheckpointVerificationCoordinator\s*\(",
            "read-only greetings scheduler": r"RecoveryScheduler\s*\(",
            "fresh greetings evidence": r"requireNotNull\s*\(\s*verifier\s*\)\.observe\s*\(",
            "greetings resume completion": r"active\.completeResume\s*\(",
        },
        "app/src/main/java/com/freedom/app/AppCompositionRoot.kt": {
            "message checkpoint repository injection": r"privateMessagesCheckpointRepository\s*=\s*root\.privateMessagesCheckpointRepository",
            "greetings checkpoint repository injection (runtime)": r"\bcreateReceivedGreetingsTaskIntegration\s*\(\s*pagePort\s*=\s*receivedGreetingsWorkflow\s*,\s*checkpointRepository\s*=\s*root\.sayHiTraversalCheckpointRepository\b",
            "greetings checkpoint repository injection (platform)": r"\bcreateMomoReceivedGreetingsWorkflow\s*\(\s*platform\s*=\s*momoSocialAdapter\s*,\s*checkpointRepository\s*=\s*root\.sayHiTraversalCheckpointRepository\b",
        },
        "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt": {
            "message verifier invocation": r"messageListCheckpointVerifier\.observe\s*\(",
            "message verified completion": r"messageListCheckpointVerifier\.completeResume\s*\(",
            "greetings verifier invocation": r"receivedGreetingsCheckpointVerifier\?\.observe\s*\(",
            "greetings verified completion": r"receivedGreetingsCheckpointVerifier\?\.completeResume\s*\(",
            "greetings adapter confirmation": r"\bval\s+synchronized\s*=\s*receivedGreetingsTaskFlow\?\.synchronizeRecoveryConfirmation\s*\(",
            "task ownership gate": r"claimTaskOwnership\s*\(",
        },
    }
    for rel, requirements in routes.items():
        code = code_by_path.get(rel)
        if code is None:
            issues.append(f"Shared checkpoint route source is missing: {rel}")
            continue
        for label, pattern in requirements.items():
            if not re.search(pattern, code):
                issues.append(f"Shared checkpoint route lost {label}: {rel}")

    ai_rel = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
    ai_code = code_by_path.get(ai_rel, "")
    if ai_code and len(re.findall(r"recoveryContext\.acknowledgeVerifiedCheckpoint\s*\(", ai_code)) < 2:
        issues.append(f"AI message and greetings recovery must both acknowledge shared proof: {ai_rel}")
    if ai_code:
        greetings_confirmation = re.search(
            r"\bval\s+synchronized\s*=\s*receivedGreetingsTaskFlow\?\.synchronizeRecoveryConfirmation\s*\(",
            ai_code,
        )
        task_claim = re.search(r"\bclaimTaskOwnership\s*\(\s*targetTaskId\b", ai_code)
        if (greetings_confirmation is not None and task_claim is not None and
                greetings_confirmation.start() >= task_claim.start()):
            issues.append(f"Greetings adapter confirmation must precede UI ownership claim: {ai_rel}")

    return issues


def paired_ai_task_boundary_violations(code_by_path: dict[str, str]) -> list[str]:
    """Keep task yield independent of scan exhaustion and retain checkpoint/lease gates.

    Input is masked Kotlin. These narrow source contracts complement behavioral tests;
    they deliberately do not prescribe the traversal algorithm or physical gestures.
    """
    issues: list[str] = []
    prefix = "business/src/main/kotlin/com/freedom/features/aireply/"
    runtime = prefix + "AiReplyObservationRuntime.kt"
    flow = prefix + "receivedgreetings/ReceivedGreetingsTaskFlowController.kt"
    adapter = "app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsWorkflow.kt"
    adapter_host = "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt"
    controller = prefix + "receivedgreetings/ReceivedGreetingsTaskController.kt"

    def body(path: str, name: str) -> str:
        code = code_by_path.get(path, "")
        match = re.search(r"\bfun\s+" + re.escape(name) + r"\s*\(", code)
        start = code.find("{", match.end()) if match else -1
        if start >= 0:
            depth = 1
            for index in range(start + 1, len(code)):
                if code[index] == "{":
                    depth += 1
                elif code[index] == "}":
                    depth -= 1
                    if depth == 0:
                        return code[start + 1:index]
        issues.append(f"Paired task boundary missing {name}: {path}")
        return ""

    def require_order(path: str, name: str, *tokens: str) -> str:
        source = body(path, name)
        cursor = -1
        for token in tokens:
            cursor = source.find(token, cursor + 1)
            if cursor < 0:
                issues.append(f"Paired task boundary {name} lost ordered gate {token}: {path}")
                break
        return source

    private_return = require_order(
        runtime, "startReceivedGreetingsTask", "canPerformPrivateMessagesUiAction()",
        "ensureAndroidRecoveryReady(", "repository?.save(executor.checkpoint())",
        "claimAndBeginReceivedGreetingsTask(", "sessionActionGeneration += 1L",
        "receivedGreetingsTaskFlow?.performInitialIdleStep()",
    )
    for token in ("executor.atTop", "executor.lockedUnreadSetFinalized",
                  "executor.pendingKnownUnreadKeys()", "executor.unresolvedUnknownUnreadKeys",
                  "executor.unresolvedIncompleteUnreadKeys"):
        if token in private_return:
            issues.append(f"Paired task handoff must not require full private traversal: {token}")

    require_order(
        runtime, "verifyGreetingsToPrivateHandoff", "ownsTask(RECEIVED_GREETINGS_TASK_ID)",
        "ensureAndroidRecoveryReady(", "pageRecoveryVerificationGate.observe(",
        "ensureAndroidRecoveryReady(",
    )
    require_order(
        runtime, "observePairWake", "ownsTask(PRIVATE_MESSAGES_TASK_ID)",
        "ensureAndroidRecoveryReady(", "pageRecoveryVerificationGate.observe(",
        "ensureAndroidRecoveryReady(", "executor.renewExhaustedPrivateSelection()",
    )
    greeting_return = require_order(
        adapter, "returnFromReceivedGreetingsForPriorityCheck", "sayHiGestureInFlight",
        "hasReceivedGreetingsListFingerprint(", "receivedGreetingsSendReturnRepository.loadAll()",
        "ReceivedGreetingsSendReturnPhase.SEND_CONFIRMED", "if (!mayWrite() || !idleSource())",
        "completionBackRetryGate.mayRetry(", "persistSayHiTraversalCheckpoint()",
        "findPageReturnTarget(MomoNavigationController.ReturnSource.GREETINGS, sourceWindow)", "completionBackCommandId = id",
        "submitPageReturn(", "current() && mayWrite() && idleSource() && freshListWindow() == sourceWindow",
        "if (!current()) return@submitPageReturn", "completionBackCommandId = null",
        "NavigationTransactionPolicy.requiresDestinationVerification(", "completionBackStage = CompletionBackStage.LIST_SUBMITTED",
        "completionBackRetryGate.onSubmitted(",
    )
    for token in ("sayHiAutonomousBrowseController.isFinished()", "sayHiTraversalState.hasDeferredRows",
                  "accessibilityGateway.performGlobalAction(", "CARD_SUBMITTED"):
        if token in greeting_return:
            issues.append(f"Paired task handoff must not require full greetings traversal: {token}")
    require_order(runtime, "requestGreetingsReturn", "ownsTask(RECEIVED_GREETINGS_TASK_ID)",
                  "isSendConfirmationPending()", "isConversationDraftPending()", "sourceCurrent()",
                  "greetingFlow.requestPriorityReturn(")
    require_order(flow, "requestPriorityReturn", "returnForPriorityCheck(ownerCurrent, sourceCurrent)",
                  "if (ownerCurrent()) consume(terminal)", "consume(result)")
    confirmed = require_order(adapter, "confirmReceivedGreetingsCompletionReturn",
                              "inboxConfirmed", "sayHiTraversalState.suspendTraversal(",
                              "sayHiRunGenerationGuard.invalidatePreviousRun()")
    if "sayHiTraversalState.clear()" in confirmed:
        issues.append("Paired task handoff must preserve greetings checkpoint")
    require_order(controller, "finishVerifiedHandoff", "if (!inboxConfirmed) return false",
                  "lifecycle = Lifecycle.SUSPENDED")
    require_order(flow, "evaluatePageSnapshot", "lifecycle.awaitingNormalInboxAfterReturn",
                  "!lifecycle.isActive", "!lifecycle.ownsTask()", "executor.evaluatePageProgress(")
    # L07: protect the child lifecycle, not a second execution authority. A positive
    # adapter result must be followed by the original-chat proof and durable commit.
    traversal = prefix + "PrivateMessagesTraversalTaskExecutor.kt"
    require_order(runtime, "startPrivateFollowUp",
                  "privateFollowUpTarget(snapshot)", "checkpoint.reconciliationRequired",
                  "checkpoint.revision != 0L", "sendId == null",
                  "port.beginPrivateFollowUp(", "beforeStep =",
                  "!ownsPrivateFollowUp(child)", "!canPerformPrivateMessagesUiAction()",
                  "contactMessageLedger.updateFollowUpCheckpoint(")
    follow_up_owner = "app/src/main/java/com/freedom/adapters/social/momo/MomoPrivateFollowUpController.kt"
    require_order(follow_up_owner, "submitPrivateFollowUpStep", "!followUpCurrent(child)",
                  "!isBoundAiReplyUiOperationOwned(child.target.taskLease)",
                  "persistPrivateFollowUpStep(child, previous)", "action { status ->")
    require_order(follow_up_owner, "observe", "privateFollowUp ?: return",
                  "!followUpCurrent(child)", "child.inFlight",
                  "!reconcileInterception(child)", "observeImage(child)", "observeInterception(child)")
    # R05-H removes the redundant forwarding method. Check each actual caller
    # and the direct image-owner binding instead of the former facade.
    adapter_code = code_by_path.get(adapter_host, "")
    for token in (
        "submitPrivateFollowUpStep = privateFollowUpController::submitPrivateFollowUpStep",
        "followUpCurrent = privateFollowUpController::followUpCurrent",
        "privateFollowUpController.submitPrivateFollowUpStep(child, next)",
    ):
        if adapter_code.count(token) != 1:
            issues.append(f"Paired task boundary lost shared child submission delegation: {token}")
    if adapter_code.count("privateFollowUpController.submitPrivateFollowUpStep(child, PrivateFollowUpStage.WAIT_SEND_RESULT)") != 2:
        issues.append("Paired task boundary lost shared image retry submission delegation")
    follow_up_observation = require_order(
        runtime, "runPrivateFollowUpObservation", "!ownsPrivateFollowUp(child)",
        "port.observe()", "if (privateMessagesTraversalTaskExecutor.activePrivateFollowUp !== child) return",
        "if (!port.privateFollowUpSucceeded())",
        "val fresh = if (interception) privateFollowUpReturnedSnapshot(child) else null",
        "contactMessageLedger.followUpCheckpoint(child.contactKey) == child.checkpoint",
        "val fresh = privateFollowUpReturnedSnapshot(child)",
        "contactMessageLedger.confirmImageSent(", "if (!confirmed)",
        "privateMessagesTraversalTaskExecutor.clearPrivateFollowUpBinding()", "pendingPrivateFollowUpEnabled(child.contactKey)",
        "finishConfirmedPrivateSend(")
    exception_backoff = all(token in follow_up_observation for token in (
        "child.recordObservationFailure()",
        "RecoveryScheduler.readOnlyRetryDelayMs(retryAttempt)",
        "scheduleFullInspectionAfter(retryDelayMs)"
    ))
    healthy_observation = (
        follow_up_observation.split("child.clearObservationFailures()", 1)[1]
        if "child.clearObservationFailures()" in follow_up_observation else ""
    )
    healthy_fast_cadence = "if (port.progress() == PrivateChatFollowUpProgress.ACTIVE)" in healthy_observation and \
        "scheduleFullInspectionAfter(500L)" in healthy_observation
    if not exception_backoff:
        issues.append("Paired task boundary runPrivateFollowUpObservation lost bounded exception backoff")
    if not healthy_fast_cadence:
        issues.append("Paired task boundary runPrivateFollowUpObservation lost fast healthy confirmation polling")
    admission = require_order(
        traversal, "evaluateUnreadAdmission", "reconcileAdmittedUnread(snapshot)",
        "val cleanReadViewport =", "if (scanContinuityRecoveryPending && !cleanReadViewport)",
        "val signature = buildUnreadBoundarySignature(snapshot)",
        "unreadBoundaryStabilityCount < UNREAD_BOUNDARY_STABILITY_CONFIRMATIONS",
        "confirmPhysicalEndForReturnTraversal()", "recordVerifiedViewport(snapshot)",
    )
    prefix_before_read = admission.split("val cleanReadViewport =", 1)[0]
    if re.search(r"\bif\s*\(\s*(?:scanContinuityRecoveryPending|incompleteUnreadRelocationActive)\b",
                 prefix_before_read):
        issues.append("L07 restored positioning must not bypass fresh READ evidence")
    require_order(runtime, "continueConfirmedPrivateCompletion", "currentSessionWindowKey != windowSessionKey(snapshot)",
                  "!isExpectedPrivateSessionDetail(snapshot)", "pendingPrivateFollowUpEnabled(contactKey)",
                  "startPrivateFollowUp(", "finishConfirmedPrivateSend(")
    require_order(runtime, "finishConfirmedPrivateSend", "isPrivateFollowUpActive()",
                  "pendingPrivateFollowUpEnabled(verifiedPrivateLedgerContactKey())",
                  "privateMessagesCheckpointRepository?.save(",
                  "if (!checkpointWritten)", "taskOwnership.markPrivateQuotaReturnReady(sendConfirmationId)", "scheduleReturnToSessionList(")
    back = require_order(runtime, "scheduleReturnToSessionList",
                         "isPrivateFollowUpActive()", "pendingPrivateFollowUpEnabled(verifiedPrivateLedgerContactKey())",
                         "isPrivateFollowUpActive()", "pendingPrivateFollowUpEnabled(verifiedPrivateLedgerContactKey())",
                         "readPageSnapshot(AiReplyPageReadPurpose.RETURN_NAVIGATION_VERIFY)",
                         "submitPrivateReturn")
    require_order(runtime, "submitPrivateReturn",
                  "activeSessionGestureRequestId = id", "fun sourceCurrent()",
                  "canPerformPrivateMessagesUiAction()", "isSendConfirmationPending()",
                  "chatSessionManagementPort.navigateBackToSessionList(")
    # The second check must actually veto the delayed dispatch, rather than merely
    # logging that a child is still active. The behavioral tests cover timer races.
    if back.count("pendingPrivateFollowUpEnabled(verifiedPrivateLedgerContactKey())") < 2:
        issues.append("L07 BACK must recheck pending child immediately before dispatch")
    require_order(runtime, "handlePrivateQuotaBoundary", "isPrivateFollowUpActive()",
                  "snapshot.pageKind != ChatPageKind.CHAT_LIST",
                  "if (taskOwnership.privateQuotaReturnReady)", "ensureAndroidRecoveryReady(",
                  "taskOwnership.recordPrivateSliceReceipt(receipt, participant ?: receipt)", "startReceivedGreetingsTask(")

    # L09: one run-local position owner; task handoffs retire search progress only.
    momo = "app/src/main/java/com/freedom/adapters/social/momo/"
    memory = momo + "receivedgreetings/MomoReceivedGreetingsEntryPositionMemory.kt"
    search = momo + "receivedgreetings/MomoReceivedGreetingsEntrySearchController.kt"
    policy = prefix + "receivedgreetings/ReceivedGreetingsEntryBoundaryPolicy.kt"
    executor = prefix + "receivedgreetings/ReceivedGreetingsTaskExecutor.kt"
    memory_owners = [
        path for path, code in code_by_path.items()
        if "/src/main/" in path and "MomoReceivedGreetingsEntryPositionMemory" in code
        for _ in range(source_match_count(r"\bMomoReceivedGreetingsEntryPositionMemory\s*\(\s*\)", code))
    ]
    workflow = adapter
    adapter_host = momo + "MomoSocialAdapter.kt"
    if memory_owners != [workflow]:
        issues.append("L09 position memory must have exactly one adapter owner")
    require_order(adapter_host, "inspectChatPage", "taskPlatformHooks()?.observeChatPage(result)", "return result")
    require_order(adapter_host, "beginSessionManagement", "resetTaskPlatformRunState(",
                  "sessionComponents.sampleStore.beginRun()", "taskPlatformHooks()?.beginRunPositionMemory()")
    require_order(adapter_host, "finishSessionManagement", "resetTaskPlatformRunState(",
                  "sessionComponents.sampleStore.finishRun()")
    require_order(adapter_host, "resetTaskPlatformRunState", "val task = taskPlatformHooks()",
                  "if (task == null) resetMomoNavigationEvidence() else task.resetRunState(reason)")
    require_order(adapter, "observeChatPage", "receivedGreetingsEntryPositionMemory.observe(snapshot)")
    require_order(adapter, "beginRunPositionMemory", "receivedGreetingsEntryPositionMemory.beginRun()")
    if "override fun resetRunState(reason: String) = resetReceivedGreetingsRunState(reason)" not in code_by_path.get(adapter, ""):
        issues.append("L09 task platform reset must reach its original run owner")
    require_order(adapter, "resetReceivedGreetingsRunState", "receivedGreetingsEntryPositionMemory.endRun()")
    for name in ("beginReceivedGreetingsNavigationTask", "confirmReceivedGreetingsCompletionReturn",
                 "resetReceivedGreetingsEntrySearch"):
        handoff_body = body(adapter, name)
        if re.search(r"\breceivedGreetingsEntryPositionMemory\.(?:beginRun|endRun)\s*\(", handoff_body):
            issues.append(f"L09 task handoff must not reset run position memory: {name}")
    # The initial direction is a hint, not action authorization; retain all fresh-window,
    # readiness, physical-boundary, retry, and request-generation gates before dispatch.
    require_order(executor, "performIdleStep", "if (!ownsTask()) return false",
                  "pagePort?.performReceivedGreetingsIdleStep() == true")
    step = require_order(adapter, "performReceivedGreetingsEntrySearchStep", "inspectChatPage()",
                  "accessibilityGateway.isWindowCurrent(expectedWindow)",
                  "receivedGreetingsEntryPositionMemory.position",
                  "receivedGreetingsEntrySearchController.start(entryPosition)",
                  "readiness?.isReadyForWindow(expectedWindow, RunMode.AI_REPLY)",
                  "ReceivedGreetingsEntryBoundaryPolicy.greetingSearchBoundaryEvidence(",
                  "receivedGreetingsEntrySearchController.observeAfterGesture(",
                  "resolveSessionListSwipeViewport(fresh)", "gesturePolicy.captureContext(",
                  "receivedGreetingsEntrySearchController.mayDispatch(",
                  "receivedGreetingsEntrySearchController.tryBeginGesture(",
                  "gesturePolicy.execute(")
    if not re.search(r"Observation\.WAIT_FOR_OBSERVATION\s*->\s*\{[^{}]*\breturn false\b", step):
        issues.append("L09 observation hold must return before search dispatch")
    require_order(search, "start", "initialPosition == MomoReceivedGreetingsEntryPosition.VISIBLE",
                  "return false", "initialPosition == MomoReceivedGreetingsEntryPosition.ABOVE",
                  "VerticalSwipeDirection.DOWN", "VerticalSwipeDirection.UP")
    require_order(search, "tryBeginGesture", "expectedGeneration != searchGeneration",
                  "inFlightGesture != null", "retryAttempt > 0 && !retryAdmitted", "retryAdmitted = false",
                  "inFlightGesture = InFlightGesture(")
    require_order(search, "finishGesture", "pending.requestId != requestId",
                  "pending.generation != searchGeneration", "if (pendingBaseline == null)",
                  "holdForObservation(nowMs)")
    require_order(search, "mayDispatch", "readyViewportKey.isNullOrBlank()",
                  "nowMs < retryNotBeforeMs", "retryConfirmation.observe(readyViewportKey, nowMs)")
    require_order(search, "holdForObservation", "RecoveryScheduler.readOnlyRetryDelayMs(retryAttempt)")
    observe = require_order(search, "observeAfterGesture", "if (boundaryEvidence != true)",
                  "return Observation.CONTINUE", "edgeConfirmation.observe(currentFingerprint, nowMs)",
                  "if (!reversed)", "return Observation.REVERSED", "complete = true",
                  "return Observation.COMPLETE")
    if not re.search(r"if\s*\(!edgeConfirmation\.observe\(currentFingerprint,\s*nowMs\)\)\s*return Observation\.WAIT_FOR_OBSERVATION", observe):
        issues.append("L09 physical edge must require independent stable observations")
    boundary = require_order(policy, "greetingSearchBoundaryEvidence",
                  "snapshot.chatListExtractionTruncated", "if (canScroll == true) return false",
                  "physicalCollectionBoundaryEvidence(snapshot, toTop)")
    if re.search(r"\b(?:privateBoundaryReadStatus|ChatUnreadStatus|replyQuota|lockedUnreadSetFinalized)\b", boundary):
        issues.append("L09 greeting discovery must not use private unread or quota boundaries")
    for path in (memory, search):
        code = code_by_path.get(path, "")
        if not code or re.search(r"\b(?:AccessibilityNodeInfo|dispatchGesture|GestureApi|TaskScheduler|Handler|TaskCoordinator)\b", code):
            issues.append(f"L09 pure search evidence owner must not acquire platform/scheduler authority: {path}")
    # Existing paired return must acknowledge the adapter before transferring ownership,
    # and resume the same private traversal rather than starting a new round.
    require_order(runtime, "handleInspectionSnapshot", "verifiedGreetingsInboxReturn ->",
                  "receivedGreetingsTaskFlow?.confirmCompletionReturn()",
                  "claimTaskOwnership(PRIVATE_MESSAGES_TASK_ID",
                  "finishGreetingsToPrivateHandoff()",
                  "privateMessagesTraversalTaskExecutor.resumeAfterReturnedInbox()",
                  "schedulePairedContinuation(privateYield, greetingYield, visibleWork)")

    for path in (runtime, flow, controller):
        code = code_by_path.get(path, "")
        for token in ("privateRoundCompletedForGreetings", "pollingRoundPending",
                      "pollingRoundDue", "markTraversalCompleted", "markTraversalReturnedToInbox"):
            if re.search(r"\b" + token + r"\b", code):
                issues.append(f"Legacy paired task lifecycle symbol {token}: {path}")
    return issues


def ocr_recovery_boundary_violations(code_by_path: dict[str, str]) -> list[str]:
    """L10: keep native termination, worker ownership and read-only send proof connected.

    Masked source contracts are deliberately narrow; behavioral tests cover outcomes.
    They do not claim to prove native cancellation latency or Android process recovery.
    """
    issues: list[str] = []
    plugin = "ocr-plugin/src/main/java/"
    host = "app/src/main/java/com/freedom/"
    business = "business/src/main/kotlin/com/freedom/features/aireply/"
    ort = plugin + "com/paddle/ocr/engine/ORTSessionManager.kt"
    deadline = plugin + "com/paddle/ocr/engine/OcrInferenceDeadline.kt"
    service = plugin + "com/freedom/ocr/plugin/OcrPluginService.kt"
    holder = plugin + "com/freedom/ocr/plugin/runtime/OcrEngineHolder.kt"
    hard = plugin + "com/freedom/ocr/plugin/runtime/OcrEngineRecoveryGuard.kt"
    manager = host + "ocr/OcrManager.kt"
    processor = host + "adapters/social/momo/shared/read/MomoChatMessageOcrProcessor.kt"
    gate = host + "adapters/social/momo/shared/read/OcrBatchAdmissionGate.kt"
    message_component = host + "adapters/social/momo/shared/read/MomoMessageAdapterComponents.kt"
    adapter = host + "adapters/social/momo/MomoSocialAdapter.kt"
    runtime = business + "AiReplyObservationRuntime.kt"
    coordinator = business + "shared/read/ChatMessageReadCoordinator.kt"
    traversal = business + "PrivateMessagesTraversalTaskExecutor.kt"

    def section(path: str, start: str, end: str | None = None) -> str:
        source = code_by_path.get(path, "")
        a = source.find(start)
        b = source.find(end, a + len(start)) if end and a >= 0 else len(source)
        if a < 0 or b < 0:
            issues.append(f"L10 missing boundary {start}: {path}")
            return ""
        return source[a:b]

    def order(path: str, start: str, end: str | None, *tokens: str) -> str:
        source = section(path, start, end)
        source = re.sub(r"\s+", " ", source)
        # Pure Boolean operand reorderings do not change the guarded transition.
        for equivalent, canonical in (
            ("terminationClaimed || retired || nowMs() - startedAtMs < budgetMs",
             "retired || terminationClaimed || nowMs() - startedAtMs < budgetMs"),
            ("escalated || finished", "finished || escalated"),
            ("!escalated && !finished", "!finished && !escalated"),
        ):
            source = source.replace(equivalent, canonical)
        cursor = 0
        for token in tokens:
            index = source.find(token, cursor)
            if index < 0:
                issues.append(f"L10 {start} lost ordered gate {token}: {path}")
                break
            cursor = index + len(token)
        return source

    def callback_outside_guard_lock(start: str, end: str, callback: str) -> None:
        body = section(hard, start, end)
        source = mask_kotlin_non_code(body)
        callback_at = source.find(callback)
        if callback_at < 0:
            issues.append(f"L10 recovery callback missing from {start}")
            return
        lock_positions = [match.start() for match in re.finditer(r"synchronized\s*\(lock\)", source)]
        if not lock_positions:
            issues.append(f"L10 recovery state claim missing from {start}")
            return
        for lock_at in lock_positions:
            open_at = source.find("{", lock_at)
            if open_at < 0:
                issues.append(f"L10 malformed recovery lock in {start}")
                return
            depth = 0
            close_at = -1
            for index in range(open_at, len(source)):
                if source[index] == "{":
                    depth += 1
                elif source[index] == "}":
                    depth -= 1
                    if depth == 0:
                        close_at = index
                        break
            if close_at < 0 or open_at < callback_at < close_at:
                issues.append(f"L10 recovery callback must run outside guard lock: {start}")
                return

    order(ort, "fun <T> withInferenceDeadline(", "fun checkInferenceDeadline(",
          "check(activeRequest == null)", "val options = OrtSession.RunOptions()",
          "options.setTerminate(true)", "activeRequest = scope", "scheduleElapsedDeadlineWatchdog(",
          "DEADLINE_WATCHDOG, SystemClock::elapsedRealtime, dueAt", "deadline.requestTerminationIfDue()",
          "val result = run()", "deadline.complete()", "return result",
          "deadline.retire()", "watchdog.cancel(false)", "deadline.retire()",
          "activeRequest = null", "closeOcrNativeResource(", "options.close()")
    order(ort, "fun runSession(", "companion object",
          "scope.deadline.checkActive()", "OnnxTensor.createTensor(",
          "scope.deadline.checkActive()", "session.run(mapOf(inputName to tensor), scope.options)",
          "tensor.close()", "scope.deadline.checkActive()", "result.close()")
    order(ort, "fun runSession(", "companion object",
          "result.close()", "deadline.checkActive()", "deadline.recordCompletedProgress(progressSequence, modelName)")
    order(deadline, "fun recordCompletedProgress(", "fun requestTerminationIfDue(",
          "checkActive()", "sequence <= lastProgressSequence", "softDeadlineAtMs = min(totalDeadlineAtMs",
          "budgetMs = (softDeadlineAtMs - startedAtMs)")
    for required in ("TOTAL_BUDGET_MS = 30_000L", "HOT_INFERENCE_BUDGET_MS = 5_000L",
                     "NO_PROGRESS_BUDGET_MS = 5_000L", "EXIT_GRACE_MS = 2_000L",
                     "hostDeadlineElapsedMs?.let", "hostDeadlineElapsedMs ="):
        source = code_by_path.get(deadline, "") + code_by_path.get(service, "")
        if required not in source:
            issues.append(f"L10 OCR deadline contract missing: {required}")
    if "if (!deadline.isHardExitDue()) return null" not in code_by_path.get(hard, ""):
        issues.append("L10 recovery guard must observe the shared inference deadline")
    if "EXTRA_HOST_REQUEST_DEADLINE_ELAPSED_MS" not in code_by_path.get(manager, ""):
        issues.append("L10 OCR host request deadline must cross the plugin boundary")
    if "requestDeadlineElapsedMs = batchDeadlineElapsedAt" not in code_by_path.get(processor, ""):
        issues.append("L10 Momo OCR retries must share one absolute batch deadline")
    order(deadline, "fun requestTerminationIfDue(", "fun checkActive(",
          "val claimed = synchronized(this)", "if (retired || terminationClaimed || nowMs() - startedAtMs < budgetMs) return false",
          "if (status == Status.ACTIVE) freezeTimeoutLocked()", "terminationClaimed = true",
          "try { terminate() } finally", "terminationExited.countDown()", "return true")
    order(deadline, "fun checkActive(", "fun complete(",
          "requestTerminationIfDue()", "if (terminationClaimed) throw timeoutExceptionLocked()",
          "if (nowMs() - startedAtMs >= budgetMs) throw timeoutExceptionLocked()")
    order(deadline, "fun retire(", "companion object", "synchronized(this)", "retired = true",
          "terminationClaimed", "if (!mustAwaitTermination) return", "terminationExited.await()")
    order(deadline, "fun scheduleElapsedDeadlineWatchdog(", None,
          "(dueAtMs - nowMs()).coerceIn(0L, ELAPSED_DEADLINE_RECHECK_MS)",
          "val task = Runnable", "try {", "if (nowMs() >= dueAtMs) onDue()",
          "else if (recheckBeforeDue) onDue()", "catch (failure: Throwable)",
          "runCatching { onFailure(failure) }", "executor.scheduleWithFixedDelay(", "task,",
          "ELAPSED_DEADLINE_RECHECK_MS = 250L")
    order(deadline, "fun complete(", "fun hardDeadlineAtMs(", "checkActive()", "status = Status.COMPLETED", "retired = true")
    order(deadline, "private fun freezeTimeoutLocked()", "private fun timeoutExceptionLocked(",
          "timeoutKind = when", "hostSoftDeadlineAtMs", "OcrInferenceTimeoutKind.HOST_REQUEST",
          "localTotalDeadlineAtMs", "OcrInferenceTimeoutKind.TOTAL_BUDGET",
          "OcrInferenceTimeoutKind.NO_PROGRESS")
    order(deadline, "private fun timeoutExceptionLocked(", "companion object",
          "timeoutKind ?: OcrInferenceTimeoutKind.NO_PROGRESS")
    order(hard, "fun escalateOnce(", "fun finish()",
          "val claimed = synchronized(lock)", "if (finished || escalated) false",
          "escalated = true", "if (!claimed) return false", "escalate(reason)")
    order(hard, "fun escalateIfDue()", "fun observeInferenceDeadline(",
          "val reason = synchronized(lock)", "if (finished || escalated) return false",
          "dueReasonLocked()?.also { escalated = true; escalationReason = it }", "} ?: return false", "escalate(reason)")
    callback_outside_guard_lock("fun escalateIfDue()", "fun observeInferenceDeadline(", "escalate(reason)")
    callback_outside_guard_lock("private fun escalateOnce(", "fun finish()", "escalate(reason)")
    callback_outside_guard_lock("fun finish()", "companion object", "reason?.let(escalate)")
    order(hard, "companion object", None,
          "HARD_EXIT_BUDGET_MS = OcrInferenceDeadline.HOT_INFERENCE_BUDGET_MS + EXIT_GRACE_MS")
    order(hard, "private fun dueReasonLocked()", "private fun escalateOnce(",
          "val deadline = inferenceDeadline", "if (phase == Phase.INFERENCE && deadline != null)",
          "if (!deadline.isHardExitDue()) return null", "return", 
          "val budgetMs = if (phase == Phase.COLD_LOAD) COLD_LOAD_BUDGET_MS else HARD_EXIT_BUDGET_MS",
          "if (nowMs() - startedAtMs < budgetMs) return null",
          "return if (phase == Phase.COLD_LOAD)")
    order(hard, "fun finish()", "companion object",
          "val safeExit = synchronized(lock)", "if (!finished && !escalated)",
          "reason = dueReasonLocked()", "finished = true", "!escalated",
          "reason?.let(escalate)", "return safeExit")
    order(hard, "companion object", None, "COLD_LOAD_BUDGET_MS = 30_000L")
    order(service, "fun recognizeBitmap(", "fun <T> withColdLoadRecovery(",
          "synchronized(engineLock)", "check(!PROCESS_QUARANTINED.get())",
          "val acquisition = withColdLoadRecovery(requestId)",
          "modelManager.ensureInstalled(modelId)", "engineHolder.get(files, options)", "acquired",
          "val inferenceStartedAt = SystemClock.elapsedRealtime()", "armRecoveryWatchdog(",
          "requestId, inferenceStartedAt, OcrEngineRecoveryGuard.Phase.INFERENCE",
          "acquisition.engine.recognizeWithDeadline(bitmap, acquisition.detMaxSideLimit, requestId, inferenceDeadline)",
          "catch (cleanup: OcrNativeCleanupFailure)", "recovery.escalateReleaseFailure()",
          "throw IllegalStateException(OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL)",
          "catch (timeout: OcrInferenceTimeout)", "engineHolder.isolateAfterTimeout(acquisition)",
          "if (!released) recovery.escalateReleaseFailure()", "throw timeout",
          "recovery.finish()", "hardWatchdog.cancel(false)",
          "if (!safeExit) throw IllegalStateException(recoveryFailureSignal(recovery.failureReason()))")
    order(service, "fun <T> withColdLoadRecovery(", "fun armRecoveryWatchdog(",
          "val startedAt = SystemClock.elapsedRealtime()", "armRecoveryWatchdog(",
          "requestId, startedAt, OcrEngineRecoveryGuard.Phase.COLD_LOAD", "return acquire()",
          "recovery.finish()", "coldWatchdog.cancel(false)",
          "if (!safeExit) throw IllegalStateException(recoveryFailureSignal(recovery.failureReason()))")
    order(service, "fun armRecoveryWatchdog(", "fun restartOcrPluginProcess(",
          "if (phase == OcrEngineRecoveryGuard.Phase.COLD_LOAD)", "OcrEngineRecoveryGuard.COLD_LOAD_BUDGET_MS",
          "else OcrEngineRecoveryGuard.HARD_EXIT_BUDGET_MS", "val dueAt = inferenceDeadline?.hardDeadlineAtMs() ?: (startedAt + budgetMs)",
          "OcrEngineRecoveryGuard(startedAt, SystemClock::elapsedRealtime",
          "restartOcrPluginProcess(requestId, reason, phase, inferenceDeadline?.snapshot()?.hardDeadlineAtMs ?: dueAt, armedElapsed, armedUptime)", "}, phase, inferenceDeadline)",
          "scheduleElapsedDeadlineWatchdog(", "RECOVERY_WATCHDOG, SystemClock::elapsedRealtime, dueAt",
          "recovery.escalateIfDue()", "recovery to watchdog", "watchdog.cancel(false)", "throw failure")
    order(service, "fun restartOcrPluginProcess(", "fun <T> traceStage(",
          "PROCESS_QUARANTINED.set(true)", "android.os.Process.killProcess(android.os.Process.myPid())")
    order(service, "companion object", None, "RECOVERY_WATCHDOG = ScheduledThreadPoolExecutor(1)")
    order(ort, "companion object", None, "DEADLINE_WATCHDOG = ScheduledThreadPoolExecutor(1)")
    order(holder, "fun isolateAfterTimeout(", "fun releaseLocked(",
          "check(cachedEngine === acquisition.engine && engineCreateCount == acquisition.creationCount)", "releaseLocked(")
    order(holder, "fun releaseLocked(", "internal data class EngineKey",
          "val old = cachedEngine", "cachedEngine = null", "cachedKey = null",
          "isLoaded = false", "old.release()", "return released.isSuccess")
    for path, source in code_by_path.items():
        if "killProcess(" in source and path == service:
            if source.count("killProcess(") != 1:
                issues.append("L10 plugin recovery must have exactly one self-process exit")
    order(manager, "fun recognize(", "fun markTimedOut(",
          "operationLock.withLock", "plugin.service.detect(", "releaseBinding()",
          "typed.failureKind.requiresFreshOcrObservation()", "throw typed",
          "typed.failureKind.isRetryable()", "continue")
    order(manager, "fun Exception.asOcrPluginException(", "fun toLineResult(",
          "ocrPluginFailureKindFromSignal(this)", "OcrPluginFailureKind.OCR_INPUT_INVALID",
          "OcrPluginFailureKind.UNKNOWN")
    order(processor, "fun recognize(", "fun recognizeNext(",
          "batchAdmission.tryAcquire()", "if (batchLease == null)",
          "admissionDeferred = true", "recognitionReuse.begin()",
          "if (!validResult.invalidated", "recognitionReuse.publish(",
          "timeoutRunnable = Runnable", "ocrManager.markTimedOut(", "deliver(MomoChatOcrResult(",
          "executor.execute", "recognizeNext(", "finally", "batchLease.close()")
    timeout = section(processor, "timeoutRunnable = Runnable", "val remainingBatchMs = batchDeadlineElapsedAt - SystemClock.elapsedRealtime()")
    if "batchLease.close()" in timeout or "bitmap.recycle()" in timeout:
        issues.append("L10 caller timeout may not release a live worker or bitmap")
    order(processor, "val remainingBatchMs = batchDeadlineElapsedAt - SystemClock.elapsedRealtime()",
          "val rootBounds = batch.coordinateRootBounds", "if (remainingBatchMs <= 0L)", "timeoutRunnable.run()", "batchLease.close()")

    order(processor, "fun recognizeNext(", "fun recognizeCrop(",
          "kind?.recoveryAction()", "OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION",
          "retryableFailure = true", "crop.recycle()",
          "onComplete(MomoChatOcrResult(", "invalidated = true", "return",
          "recognizeNext(")
    order(gate, "fun tryAcquire(", "internal class Lease",
          "occupied.compareAndSet(false, true)", "return Lease", "occupied.set(false)")
    order(gate, "override fun close(", None, "released.compareAndSet(false, true)", "releaseAction()")
    order(message_component, "fun readRecentMessagesWithOcr(", None,
          "if (ocrResult.invalidated || !isCurrent())", "deliver(staleBatch())", "return@recognize",
          "if (ocrResult.admissionDeferred)", "ocrAdmissionDeferred = true", "applyOcrResults(")
    order(coordinator, "fun requestOcr(", "fun closeRead(",
          "if (!isReadRequestAllowed() || requestInFlight) return false",
          "ocrInFlight = true", "if (generation == requestGeneration && requestInFlight)",
          "closeRead()", "onResult(batch, revalidate || batch.status == MessageReadStatus.WINDOW_STALE)")
    order(coordinator, "val scheduledTimeout = try", "timeoutTask = scheduledTimeout",
          "requestGeneration += 1L", "closeRead()", "pendingSnapshot = null",
          "messagePort.invalidateOcrRecognitionReuse()", "timedOut(timeoutMs)")
    coordinator_source = code_by_path.get(coordinator, "")
    timeout_schedule = coordinator_source.split("val scheduledTimeout = try", 1)[-1].split(
        "timeoutTask = scheduledTimeout", 1)[0]
    rejected_timeout = timeout_schedule.split("} catch (_: Throwable) {", 1)[-1]
    if not all(token in rejected_timeout for token in (
            "activeReadTrace = null", "requestGeneration += 1L", "closeRead()", "pendingSnapshot = null",
            "messagePort.invalidateOcrRecognitionReuse()", "runCatching { failed() }", "return false")):
        issues.append(f"L10 rejected timeout must invalidate the read before returning false: {coordinator}")
    rejected_delivery = coordinator_source.split("scheduler.schedule(0L, deliver)", 1)[-1].split(
        "runCatching { failed() }", 1)[0]
    if not all(token in rejected_delivery for token in (
            "activeReadTrace = null", "requestGeneration += 1L", "closeRead()", "pendingSnapshot = null",
            "messagePort.invalidateOcrRecognitionReuse()")):
        issues.append(f"L10 rejected callback delivery must invalidate the read: {coordinator}")
    order(coordinator, "fun completeRequest(", None,
          "expectedGeneration != requestGeneration || !requestInFlight", "closeRead()",
          "isResultCurrent(requestedSnapshot, batch, activeSnapshot)", "onValidatedResult(",
          "else if (onRejectedResult())", "pendingSnapshot = null", "return")
    order(runtime, "fun isMessageReadResultCurrent(", "fun sendConfirmationReadDeferredReason(",
          "if (batch.status == MessageReadStatus.WINDOW_STALE) return false")
    order(runtime, "fun scheduleDeferredSendProofRecheck(", "fun requestPendingSendConfirmationOcr(",
          "isSendConfirmationPending()", "recoveryContext.pending", "if (hasProtectedSendInspection()) return",
          "++pageObservationCoordinator.deferredSendProofRetryAttempt", "RecoveryScheduler.readOnlyRetryDelayMs(attempt)",
          "scheduleFullInspectionAfter(delayMs, AiReplyPageReadPurpose.MESSAGE_READ_RETRY)")
    order(runtime, "fun requestPendingSendConfirmationOcr(", "fun followUpEnabled(",
          "sendConfirmation = true", "visit != messageReadCoordinator.draftVisitToken", "runGeneration != currentRunGeneration()",
          "readPageSnapshot(AiReplyPageReadPurpose.MESSAGE_READ_RETRY)",
          "receivedGreetingsTaskActive && greetingReadEvidence.rejectFresh(fresh) == null &&",
          "ownsTask(greetingReadEvidence.taskId)",
          "!isMessageReadResultCurrent(snapshot, ocrBatch, fresh)", "scheduleDeferredSendProofRecheck(reason)",
          "return@sendOcr", "if (deferBusyOcrResult(ocrBatch)) return@sendOcr",
          "onSendTransaction(ocrBatch, snapshot)", "handleSendConfirmationResult(transaction, ocrBatch, snapshot)")
    order(runtime, "fun handleMessageReadBatch(", None,
          "if (batch.status == MessageReadStatus.WINDOW_STALE)", "scheduleDeferredSendProofRecheck(",
          "return", "onSendTransaction(batch, snapshot)")
    greeting_flow = business + "receivedgreetings/ReceivedGreetingsTaskFlowController.kt"
    order(greeting_flow, "fun completeConfirmedGreetingSend(", "fun submitDetailReturn(",
          "val confirmed = confirmedGreetingSend",
          "greetingBindingRejectReason(snapshot, confirmed.binding, context)",
          "batch.windowSessionKey != confirmed.binding.windowSessionKey",
          "if (!confirmed.sendJournalSaved)",
          "persistConfirmedSend(confirmed.confirmationId)", "if (!recorded)",
          "return", "confirmed.sendJournalSaved = true", "if (!confirmed.finalSampleSaved)",
          "persistFinalSample(snapshot, batch, currentDisplayName(), currentContactIdentity())",
          "if (sampleIndex <= 0)", "confirmed.finalSampleSaved = true", "submitDetailReturn(",
          "completeDetailInspection(true, owner, source, result)", "if (returned)",
          "invalidateMessageRead()", "scheduleFullInspection(returnInspectionDelayMs)")
    order(greeting_flow, "fun submitDetailReturn(", None,
          "pendingDetailReturnBinding === binding", "fun deliver(",
          "pendingDetailReturnBinding !== binding", "if (ownerCurrent(binding)) onResult(result)",
          "fun settle(", "callbackReceived.compareAndSet(false, true)", "Thread.currentThread() === callingThread",
          "scheduler.schedule(0L)",
          "request({ ownerCurrent(binding) }, { sourceCurrent(binding) }, ::settle)")
    order(greeting_flow, "fun greetingBindingRejectReason(", "enum class StartResult",
          "val binding = expected ?: return",
          "!context.sessionRunStarted || !context.aiReplyActive", "!context.taskActive || !context.taskOwned",
          "context.recoveryPending", "binding !== greetingChatBinding",
          "binding.visitToken != context.visitToken", "binding.runGeneration != context.runGeneration",
          "inspectGreetingChatAdmission(", "GreetingChatAdmission.Rejected", "GreetingChatAdmission.Ready",
          "compareGreetingBindingEvidence(")
    order(greeting_flow, "fun greetingBoundReadPreparationRejectReason(", "fun isVerifiedRecoveredGreetingDetail(",
          "val binding = expected ?: return", "!context.sessionRunStarted || !context.aiReplyActive",
          "!context.taskActive || !context.taskOwned", "context.recoveryPending",
          "binding !== greetingChatBinding", "binding.visitToken != context.visitToken",
          "binding.runGeneration != context.runGeneration", "context.hasTaskCoordinator",
          "lease.taskId != ReceivedGreetingsTaskController.TASK_ID", "lease != binding.taskLease",
          "snapshot.packageName != context.targetPackage", "snapshot.pageKind != ChatPageKind.CHAT_DETAIL_CANDIDATE",
          "snapshot.messageListTarget?.window", "messageWindow.windowId < 0",
          "messageWindow.generation <= 0L", "snapshot.windowGeneration > 0L",
          "expectedWindowPrefix.isBlank() || observedWindowPrefix != expectedWindowPrefix",
          "snapshot.nodeTreeProbeWalkIncomplete || hasOffscreenGreetingChatLocators(snapshot)")
    order(greeting_flow, "fun scheduleGreetingModelFailureRecovery(", "fun clearModelFailureRetry()",
          "return scheduleModelFailureRetry(scheduler, delayMs)", "val binding = greetingChatBinding",
          "confirmedGreetingSend != null", "failure.visitToken != binding.visitToken",
          "failure.windowSessionKey != binding.windowSessionKey",
          "failure.conversationKey != binding.chatTitleKey", "failure.taskLease != binding.taskLease",
          "binding.runGeneration != initialContext.runGeneration", "val fresh = readFreshPage()",
          "greetingBindingRejectReason(fresh, binding, admissionContext(context()))", "sendConfirmationPending()",
          "sendControlRecoveryPending()", "conversationDraftPending()",
          "verifyPreSendModelFailure(failure, fresh)", "if (!failure.readyToDefer)",
          "completeModelFailureRetry(failure)", "readVisibleMessages(fresh)",
          "submitDetailReturn(", "::deferAfterModelFailure")
    order(runtime, "fun greetingDetailReturnOwnerCurrent(", "fun currentGreetingAdmissionContext(",
          "binding.runGeneration == currentRunGeneration()",
          "binding.visitToken == messageReadCoordinator.draftVisitToken",
          "receivedGreetingsTaskFlow?.ownsTask() == true", "isAiReplyActive()",
          "private fun greetingDetailReturnSourceCurrent(", "!userInteractionActive",
          "!isSendConfirmationPending()", "!isSendControlRecoveryPending()",
          "isConversationDraftPending()")
    order(runtime, "greetingFlow.completeConfirmedGreetingSend(", None,
          "persistFinalSample = {", "chatSessionManagementPort.persistChatSample(",
          "scheduleRecoveryRetry = ::scheduleReceivedGreetingsRecoveryRetry",
          "invalidateMessageRead = ::invalidatePendingMessageRead",
          "scheduleFullInspection = { delay -> scheduleFullInspectionAfter(delay) }")
    order(greeting_flow, "fun captureReadEvidence(", None,
          "val binding = greetingChatBinding ?: return null",
          "rejectFresh = { fresh -> greetingBindingRejectReason(fresh, binding, admissionContext(context())) }")
    order(greeting_flow, "fun persistConfirmedSend(", None,
          "pagePort?.persistReceivedGreetingConfirmedSend(confirmationId) == true")
    order(runtime, "fun handleSendConfirmationResult(", "fun handleMessageReadBatch(",
          "val sendConfirmationId = transaction.finalSendConfirmationId", "sendConfirmationId.isNullOrBlank()",
          "recordSuccessfulSend(sendConfirmationId)", "countUpdate.status == ContactSendRecordStatus.PERSISTENCE_FAILED",
          "return true", "privateMessagesTraversalTaskExecutor.retainPrivateCompletionReceipt(sendConfirmationId)",
          "finishConfirmedPrivateSend(sendConfirmationId, snapshot)")
    # The authorized private history contract now retains terminal visits until a
    # verified inbox return. Protect the same pre-BACK checkpoint ordering and
    # the stronger durable terminal/retirement gates, not the obsolete early deletion.
    finish = order(runtime, "fun finishConfirmedPrivateSend(", "fun handleSendConfirmationResult(",
          "prepareConfirmedSendReturnCheckpoint(", "if (!linkedReturn)",
          "if (!completePrivateBusinessObservation(", "return true",
          "rememberRecoveryAnchor(candidate)", "privateMessagesCheckpointRepository?.save(",
          "if (!checkpointWritten)", "return true",
          "taskOwnership.markPrivateQuotaReturnReady(sendConfirmationId)", "scheduleReturnToSessionList(snapshot)")
    if "completeCurrentUnfinishedSession(" in finish:
        issues.append("L10 terminal private visit must not be removed before verified inbox return")
    order(traversal,
          "fun prepareConfirmedSendReturnCheckpoint(", "fun checkpoint(",
          "checkpointRunGeneration = runGeneration", "if (sendConfirmationId != null)",
          "checkpointLastSuccessfulTaskId = sendConfirmationId", "if (!observedVisit)",
          "checkpointNextCursorKey = currentSessionKey", "checkpointTraversalDirection =")
    order(runtime, "fun completePrivateBusinessObservation(", "fun scheduleReturnToSessionList(",
          "traversal.markCurrentUnfinishedReturnPending", "privateMessagesCheckpointRepository?.save(it)",
          ".getOrDefault(false)", "return retained")
    order(traversal, "fun markCurrentUnfinishedReturnPending(", "fun retireTerminalReturns(",
          "if (entry.awaitingDetailVerification) return false",
          "UnfinishedPrivateSessionDisposition.TERMINAL_RETURN_PENDING",
          "persist(before.copy(", "unfinishedSessions[entry.sourceKey] = terminal", "return true")
    order(runtime, "fun handlePrivateQuotaBoundary(", "fun ",
          "UnfinishedPrivateSessionDisposition.TERMINAL_RETURN_PENDING",
          "if (!canPerformPrivateMessagesUiAction()", "snapshot.pageKind != ChatPageKind.CHAT_LIST",
          "snapshot.windowIdentityKey() == null", "isSemanticallyUnconfirmed(snapshot)", "return true",
          "if (!ensureAndroidRecoveryReady(", "return true",
          "traversal.retireTerminalReturns", "privateMessagesCheckpointRepository?.save(it)",
          ".getOrElse", "return true", "reconcileConfirmedPrivateReturn(snapshot)")
    order(traversal, "fun retireTerminalReturns(", "fun completeCurrentUnfinishedSession(",
          "UnfinishedPrivateSessionDisposition.TERMINAL_RETURN_PENDING",
          "persist(before.copy(", "unfinishedSessions.keys.removeAll(keys)", "attemptedSessionKeys += attempts")
    order(runtime, "fun verifyConfirmedPrivateReturn(", None,
          "canPerformPrivateMessagesUiAction()", "inspectFreshPageSnapshot()",
          "observed?.pageKind == ChatPageKind.CHAT_LIST", "handleSessionListPage(observed)")
    return issues


def architecture_advisories(root: Path) -> list[str]:
    """Report high-LOC production classes as review signals, never automatic violations."""
    root = root.resolve()
    advisories: list[str] = []
    for path in kotlin_sources(root):
        if "/src/test/" in path.as_posix() or "/src/androidTest/" in path.as_posix():
            continue
        source = path.read_text(encoding="utf-8")
        lines = len(source.splitlines())
        if lines >= 1000:
            advisories.append(f"{relative(path, root)}: {lines} lines; review responsibility cohesion before splitting")
    return advisories


def main(argv: Iterable[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[2], help="Freedom project root")
    parser.add_argument("--show-advisories", action="store_true", help="show large-source review signals")
    args = parser.parse_args(argv)

    issues = agents_integrity_violations(args.root) + inspect_project(args.root)
    issues += test_source_inventory_violations(test_source_inventory(args.root))
    workflow = args.root / ".github/workflows/android-build.yml"
    if workflow.is_file():
        issues += test_execution_entry_violations(workflow.read_text(encoding="utf-8"))
    else:
        issues.append("Test governance: missing existing CI workflow")
    if args.show_advisories:
        advisories = architecture_advisories(args.root)
        print(f"ARCHITECTURE ADVISORIES ({len(advisories)})")
        for advisory in advisories:
            print(f" - {advisory}")
    if issues:
        print(f"ARCHITECTURE CHECK FAILED ({len(issues)} issue(s))")
        for issue in issues:
            print(f" - {issue}")
        return 1

    print("ARCHITECTURE CHECK PASSED")
    print(f" - Gradle modules: {len(EXPECTED_MODULES)}; dependency directions: valid")
    print(" - GestureApi: one public declaration; Feature consumers do not access Runtime internals")
    print(" - Validation tokens: Runtime-only; issuance owned by GesturePolicyValidator")
    print(" - GestureCommand/GestureSpec construction: compiler-owned")
    print(" - Android dispatch: confined to AndroidGestureDispatcher")
    print(" - Recovery transaction: adapters cannot bypass it; state machine cannot depend on business page fields")
    print(" - P0 ownership baseline: authority declarations, construction sites, and legacy aliases pinned")
    print(" - PP reduction: reviewed runtime component inventory and duplicate control-surface ceilings")
    print(" - P1 accessibility: target/touch/Activity/navigation notifications use one business entry")
    print(" - P2 observation: one injected scheduler, mode-isolated channels, task decisions owned by runtimes")
    print(" - P3 task lifecycle: process run clock synchronously revokes shared task/UI leases")
    print(" - P4 UI authorization: exact task/generation/mode gate owns every automated write outlet")
    print(" - P5 recovery adapters: shared task-scoped registry, common interface, no local route fallback")
    print(" - P6 recovery transaction: single process admission manager with isolated route verification lanes")
    print(" - P7 bypass cleanup: mandatory event gateway, task-scoped recovery-only registry, managed fingerprint verification")
    print(" - Automatic recovery: legacy manual handoff forbidden; three checkpoint routes use shared verification")
    print(" - Recovery scheduler: bounded non-terminal backoff, touch reset, stale-callback and user-stop gates")
    print(" - Paired AI tasks: independent yield, checkpoint preservation, verified handoff and wake gates")
    print(" - OCR runtime/models: confined to the separately installed :ocr-plugin APK")
    print(" - Host/plugin AIDL contract: identical; host does not package ONNX Runtime or OpenCV")
    print(" - Feature/Adapter/Data/UI ownership boundaries: valid")
    print(" - Test governance: registered source inventory and existing execution entries valid")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
