#!/usr/bin/env python3
"""Main's single architecture gate and required-test evidence entry."""
import argparse
import json
from pathlib import Path
import re
import os
import shutil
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
        suites = entry.get("suites") or [{"suite": entry.get("suite", ""), "cases": entry.get("cases", [])}]
        if not suites:
            raise ValueError("Empty registered suites: " + entry["path"])
        for suite in suites:
            cases = suite.get("cases", [])
            if not cases or len(cases) != len(set(cases)):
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
        suites = entry.get("suites") or [{"suite": entry["suite"], "cases": entry["cases"]}]
        for suite in suites:
            keys = {(suite["suite"], case) for case in suite["cases"]}
            if expected & keys:
                raise ValueError("Duplicate Gradle case registration: " + suite["suite"])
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


def execution_public_symbols(path, source):
    """Only the current cross-module contracts may be exported; implementations stay internal."""
    allowed = {
        "accessibility/api/AccessibilityTypes.kt": {"AccessibilityTarget", "AccessibilityAuthorization", "AccessibilityStatus",
            "NormalizedAccessibilityEvent", "ScreenBounds", "WindowSnapshot", "NodeSnapshot", "EventDeliveryStats",
            "AccessibilityReadResult", "CapturePurpose", "CaptureStage", "WindowObstruction", "ReadRejection",
            "AccessibilityObserver", "EditorTarget", "EditorOperation", "EditorOutcome", "EditorDispatchGuard",
            "WindowImage", "AccessibilityControl", "AccessibilityClient", "AccessibilityDiagnosticKind",
            "AccessibilityDiagnostic", "AccessibilityAccess", "AccessibilityFaultContext", "AccessibilityFaultScreenshot", "AccessibilityFaultNodes"},
        "accessibility/service/FreedomAccessibilityService.kt": {"FreedomAccessibilityService"},
        "runtime/api/RuntimeTypes.kt": {"RuntimeGeneration", "PageSnapshot", "RuntimeTransaction", "RuntimeBusiness",
            "Admission", "OperationAuthorization", "OperationLease", "ChildAuthorization", "ChildResult",
            "RuntimeActionReceipt", "ActionResult", "RuntimeEvent", "RuntimeFactKind", "RuntimeFactOutcome",
            "RuntimeRoundOutcome", "RuntimeFactNature", "RuntimeFact", "RuntimeControl", "PageEvidence",
            "PageAccess", "EditorRuntime", "CaptureRuntime", "PublicRuntime", "PageDemand", "pageOrNull"},
        "runtime/control/PublicRuntimeImpl.kt": {"PublicRuntimeImpl"},
        "ai/api/AiModelSystem.kt": {"AiReplyGenerator", "AiConfiguration", "AiModelSystem"},
        "ai/api/AiModels.kt": {"AiProvider", "ModelPreset", "AiCatalog", "Personalization", "ModelSettings", "KeyChange",
            "AiSettings", "AiRole", "AiMessage", "AiRequest", "AiError", "ContentState", "AiUsage", "AiMetadata",
            "AiResult", "AiFact"},
        "conversation/api/ConversationData.kt": {"ConversationVisits", "VisitRounds", "ConversationReplies", "PrivateReplyFollowUps", "ConversationData"},
        "conversation/api/ConversationModels.kt": {"ConversationScope", "VisitCheckpoint", "VisitRoundCheckpoint", "Unread", "Badge", "Direction", "Kind", "Quality",
            "ProjectionCoverage", "MessageEvidence", "LatestObservation", "ContextMessage", "TaskState", "SegmentState",
            "DataError", "ConversationDataException", "ReplyRequest", "BaselineRow", "SendBaseline", "ReplySegment",
            "ReplyTask", "ClaimResult", "DispatchTicket", "SendReceipt", "DataFactKind", "DataFact"},
        "observation/api/Observation.kt": {"ObservationRejectReason", "ObservationSubmission", "ObservationExportStatus",
            "ObservationExportResult", "ObservationExportHandle", "Observation", "ObservationFaultBounds",
            "ObservationFaultNode", "ObservationFaultImage", "ObservationFaultScene", "ObservationFaultRequest"},
        "observation/event/ObservationEvent.kt": {"ObservationLevel", "ObservationResult", "ObservationFailureClass", "ObservationNature",
            "AttachmentAvailability", "ObservationCorrelation", "ObservationException", "ObservationIncidentState",
            "ObservationCaptureState", "ObservationIncident", "ObservationMetric", "ObservationAttachment",
            "ObservationCyclePhase", "ObservationCycle", "ObservationRecord"},
        "ocr/src/main/java/com/freedom/ocr/OcrManager.kt": {"OcrLineResult", "OcrDiagnosticEvent", "OcrRequestCancellation",
            "OcrRecognition", "OcrManagement", "OcrManager"},
        "ocr/src/main/java/com/freedom/ocr/ContentSemantics.kt": {"ContentSemantics"},
        "ocr/src/main/java/com/freedom/ocr/OcrRuntimeFacts.kt": {"OcrConnectionStatus", "OcrPluginFailureKind"},
        "ocr/src/main/java/com/freedom/ocr/OcrPluginHost.kt": {"InstalledOcrPlugin",
            "OcrPluginException", "OcrPluginUnavailableException"},
        "ocr/src/main/java/com/freedom/ocr/OcrPluginInstaller.kt": {"OcrPluginInstallAction", "DownloadedOcrPluginApk",
            "OcrPluginReleaseMetadata", "OcrPluginInstaller"},
        "ocr-plugin-api/src/main/java/com/freedom/ocr/api/OcrPerformanceDiagnostics.kt": {"OcrPerformanceDiagnostics", "OcrSlowCallObservation"},
        "ocr-plugin-api/src/main/java/com/freedom/ocr/api/OcrPluginContract.kt": {"OcrPluginContract"},
        "ocr-plugin-api/src/main/java/com/freedom/ocr/api/OcrPluginDiagnosticWire.kt": {"OcrPluginDiagnosticWire"},
        "ocr-plugin-api/src/main/java/com/freedom/ocr/api/PaddleOcrOptionExtraKeys.kt": {"PaddleOcrOptionExtraKeys"},
        "ocr-plugin-api/src/main/java/com/freedom/ocr/api/PaddleOcrPluginCapabilityKeys.kt": {"PaddleOcrPluginCapabilityKeys"},
        "ocr-plugin-api/src/main/java/com/freedom/ocr/api/common/PluginInfo.kt": {"PluginInfo"},
        "ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt": {"OcrPluginService", "OcrPluginRequestSlot"},
        "ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginWakeActivity.kt": {"OcrPluginWakeActivity"},
        "ocr-plugin/src/main/java/com/paddle/ocr/PaddleOCR.kt": {"PaddleOCR"},
        "ocr-plugin/src/main/java/com/paddle/ocr/engine/DetectionEngine.kt": {"DetectionEngine"},
        "ocr-plugin/src/main/java/com/paddle/ocr/engine/OCREngine.kt": {"OCREngine"},
        "ocr-plugin/src/main/java/com/paddle/ocr/engine/ORTSessionManager.kt": {"ORTSessionManager"},
        "ocr-plugin/src/main/java/com/paddle/ocr/model/ModelConfig.kt": {"ModelConfig"},
        "ocr-plugin/src/main/java/com/paddle/ocr/util/OpenCVUtils.kt": {"OpenCVUtils"},
        "reading/algorithm/ReadingPolicy.kt": {"ReadingContent", "Richness", "ContentRichness", "TimedSwipe", "ReadingPlan",
            "ImagePosition", "ImageDirection", "ImageTurn", "ImageReadingPlan", "ReadingPolicy", "ListReadingAction", "TimedListAction", "ListReadingPlan"},
        "transactions/dynamic/DynamicContent.kt": {"ScreenBounds", "dynamicContentRegions", "dynamicObstacles"},
        "transactions/dynamic/DynamicReadingTransaction.kt": {"DynamicDetailTransaction", "createDynamicDetailTransaction"},
        "gesture/android/AndroidGestureSystem.kt": {"AndroidGestureSystem"},
        "gesture/api/GestureApi.kt": {"GestureStatus", "GestureResult", "GestureSegmentFact", "GestureListener", "GestureRequestGuard", "GestureApi"},
        "gesture/api/GestureIntent.kt": {"GestureIntent", "GestureIntentAxis", "HorizontalPagingDirection",
                                        "VerticalSwipeDirection", "GestureCoordinateContext", "GestureExecutionContext", "GestureIntentRequest"},
        "gesture/api/GesturePhysicalTypes.kt": {"ScreenRect"},
        "input/api/TextInput.kt": {"TextInput", "InputStatus", "InputResult"},
        "business/received-greetings/main/GreetingConfiguration.kt": {"GreetingSetting", "GreetingSettings", "GreetingConfiguration"},
        "business/received-greetings/main/ReceivedGreetingsBusiness.kt": {"createReceivedGreetingsBusiness"},
        "transactions/page/MessageInbox.kt": {"messageInboxWorkspace"},
        "business/private-messages/main/PrivateMessagesBusiness.kt": {"createPrivateMessagesBusiness"},
        "business/dynamic-browsing/main/DynamicBrowsingBusiness.kt": {"createDynamicBrowsingBusiness"},
        "business/nearby-browse/main/NearbyBrowseBusiness.kt": {"createNearbyBrowseBusiness"},
        "transactions/navigation/Navigation.kt": {"ComponentReturn", "createComponentReturn"},
        "transactions/profile/ProfileTransaction.kt": {"ProfileVisitTransaction", "createProfileVisitTransaction"},
        "transactions/conversation/ConversationTransaction.kt": {"ConversationEntry", "ConversationOutcome", "ConversationResult",
                                                                  "ConversationTransaction", "createConversationTransaction"},
        "transactions/message/MessageTransaction.kt": {"ConversationProof", "MessageTarget", "MessageMode", "MessageRequest",
                                                        "MessageOutcome", "MessageResult", "MessageFact",
                                                        "MessageTransaction", "createMessageTransaction"},
        "message/api/MessageParser.kt": {"MessageParser", "MessageDirection", "DirectionEvidence", "MessageKind",
                                        "ContentQuality", "TokenKind", "TokenSource", "ProjectionStatus", "OcrBatchStatus",
                                        "OcrFailure", "RowStatus", "ObservationStatus", "MessageObservationId",
                                        "MessageToken", "OcrRegionRead", "OcrLineEvidence", "MessageOcrEvidence",
                                        "MessageRow", "MessageObservation", "ChatPageStructure"},
    }.get(path, set())
    exported = set(re.findall(
        r"^(?:(?:public|open|abstract|sealed|data|enum|annotation|value|final|suspend|inline|tailrec|operator|infix|lateinit|const|expect|actual)\s+)*"
        r"(?:fun\s+interface|class|object|interface|typealias|fun|val|var)\s+(\w+)",
        code_without_comments(source), re.M))
    assert exported <= allowed, f"Unexpected public execution implementation: {path}: {sorted(exported - allowed)}"


def module_boundaries(root, sources):
    gesture = root / "gesture"
    allowed = ("com.freedom.core.accessibility.api.", "com.freedom.core.accessibility.gesture.",
               "com.freedom.application.gesture.", "com.freedom.gesture.api.",
               "com.freedom.adapters.accessibility.android.")
    for p in sources:
        source = p.read_text(encoding="utf-8")
        execution_public_symbols(p.relative_to(root).as_posix(), source)
        for imp in re.findall(r"^import (com\.freedom\.[^\n]+)", source, re.M):
            assert imp.startswith(allowed), f"External dependency: {p}: {imp}"
        assert not re.search(r"\b(TaskLease|TaskCoordinator|TaskScheduler|RunMode|TargetAppReadinessController|InputOriginClassifier|BusinessCycleOrigin)\b", source), p
        if (gesture / "algorithm") in p.parents:
            assert not re.search(r"^import android\.", source, re.M), p
    build = (gesture / "build.gradle.kts").read_text(encoding="utf-8")
    assert not re.search(r"\bproject\s*\(", build), "External project dependency"



def ocr_module_boundaries(root):
    """Enforce OCR's one-way app -> host -> API and plugin -> API module graph."""
    api = root / "ocr-plugin-api"
    plugin = root / "ocr-plugin"
    host = root / "ocr"
    present = [path for path in (api, plugin, host) if path.exists()]
    if not present:
        return
    assert api.is_dir() and plugin.is_dir(), "OCR API and standalone plugin must be introduced together"
    assert not (api / "src/main/java/com/freedom/ocr/api/common/PluginCapabilityKeys.kt").exists(), \
        "Retired generic AutoJs6 capability keys have no fixed OCR consumer"
    plugin_service_path = plugin / "src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt"
    if plugin_service_path.is_file():
        plugin_service = plugin_service_path.read_text(encoding="utf-8")
        assert "AutoJs6 plugin API" not in plugin_service, "Upstream provenance is not product collaborator metadata"
    # Permit only one signature-protected, foreground startup activation; the
    # retired retry, management and business activation contracts remain forbidden.
    retired = re.compile(r"\b(?:ACTION_WAKE|allowActivityWake|allowOcrActivityWake|allowWake|wakePlugin|ocrProbeMayWake|ocrActivityWakeRejection|canWakeFromFocusedWindow|WAKE_RESULT|OCR_WAKE)\b")
    activation = re.compile(r"\b(?:OcrPluginWakeActivity|activateStartupPlugin|prepareOcrAtStartup)\b|com\.freedom\.ocr\.plugin\.action\.WAKE")
    approved = {
        "ocr-plugin/src/main/AndroidManifest.xml",
        "ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginWakeActivity.kt",
        "ocr/src/main/java/com/freedom/ocr/OcrPluginHost.kt",
        "ocr/src/main/java/com/freedom/ocr/OcrManager.kt",
        RUNTIME_HOST,
        "app/src/main/java/com/freedom/MainActivity.kt",
    }
    seen = set()
    for module in (api, plugin, host, root / "app"):
        for path in (module / "src/main").rglob("*"):
            if not path.is_file() or path.suffix not in {".kt", ".java", ".xml", ".aidl"}:
                continue
            source = code_without_comments(path.read_text(encoding="utf-8"))
            relative = path.relative_to(root).as_posix()
            assert not retired.search(source), f"Retired OCR Activity activation: {path}"
            assert not re.search(r"\b(?:OcrPluginSettingsStore|setPluginEnabled|shouldRetireOcrBindingOnDisable|ocr_plugin_manager)\b", source), \
                f"Retired FRDM OCR enablement switch: {path}"
            if activation.search(source):
                assert relative in approved, f"Retired OCR Activity activation: {path}"
                seen.add(relative)
                if relative == "ocr-plugin/src/main/AndroidManifest.xml":
                    try:
                        manifest = ET.fromstring(source)
                    except ET.ParseError as error:
                        raise AssertionError("OCR activation manifest must be valid") from error
                    android = "{http://schemas.android.com/apk/res/android}"
                    activities = manifest.findall("./application/activity")
                    assert len(activities) == 1, "OCR activation must have exactly one Activity"
                    entry = activities[0]
                    assert entry.attrib == {
                        android + "name": ".OcrPluginWakeActivity",
                        android + "exported": "true",
                        android + "excludeFromRecents": "true",
                        android + "finishOnTaskLaunch": "true",
                        android + "permission": "com.freedom.permission.BIND_OCR_PLUGIN",
                        android + "theme": "@android:style/Theme.NoDisplay",
                    }, "OCR activation must preserve signature permission and no-display entry"
                    assert [item.get(android + "name") for item in entry.findall("./intent-filter/action")] == ["com.freedom.ocr.plugin.action.WAKE"], "OCR activation action mismatch"
                    assert [item.get(android + "name") for item in entry.findall("./intent-filter/category")] == ["android.intent.category.DEFAULT"], "OCR activation category mismatch"
                    assert source.count("OcrPluginWakeActivity") == source.count("com.freedom.ocr.plugin.action.WAKE") == 1, "Duplicate OCR activation declaration"
                elif relative.endswith("/OcrPluginWakeActivity.kt"):
                    assert re.search(r"class OcrPluginWakeActivity : Activity\(\)\s*\{\s*override fun onCreate\(savedInstanceState: Bundle\?\)\s*\{\s*super\.onCreate\(savedInstanceState\)\s*finish\(\)\s*\}\s*\}\s*$", source), "OCR activation Activity must only finish its own empty screen"
                    assert len(activation.findall(source)) == 1, "Duplicate OCR activation entry"
                elif relative.endswith("/OcrPluginHost.kt"):
                    method = re.search(r"(?ms)^    internal fun activateStartupPlugin\(activity: Activity\) \{.*?^    \}", source)
                    assert method is not None, "OCR activation must belong to connection owner"
                    body = method.group()
                    markers = ("installedVersionCode(FREEDOM_OCR_PACKAGE)", "serviceIneligibility(service)",
                               "info.permission != OcrPluginContract.HOST_PERMISSION", "activity.startActivity(intent)")
                    assert all(body.count(marker) == 1 for marker in markers), "OCR activation must preserve service admission and launch once"
                    assert [body.index(marker) for marker in markers] == sorted(body.index(marker) for marker in markers), "OCR activation admission order changed"
                    assert 'ComponentName(FREEDOM_OCR_PACKAGE, "$FREEDOM_OCR_PACKAGE.OcrPluginWakeActivity")' in body, "OCR activation target must be fixed"
                    assert 'Intent("com.freedom.ocr.plugin.action.WAKE")' in body and '.setComponent(component)' in body, "OCR activation intent must be explicit"
                    assert len(re.findall(r"\bstartActivity\s*\(", body)) == 1, "OCR activation must request exactly one Activity launch"
                    source = source[:method.start()] + source[method.end():]
                    assert not activation.search(source), "OCR activation outside startup host entry"
                elif relative.endswith("/OcrManager.kt"):
                    method = re.search(r"(?ms)^    fun startBackgroundPreflight\(activity: Activity\) \{.*?^    \}", source)
                    assert method is not None, "OCR activation must remain within startup preparation"
                    body = method.group()
                    markers = ("if (backgroundPreflightStarted) return", "backgroundPreflightStarted = true",
                               "host.activateStartupPlugin(activity)", "runCatching { preflight(correlationId = requestId) }")
                    assert all(body.count(marker) == 1 for marker in markers), "OCR startup activation must be once before binding"
                    assert [body.index(marker) for marker in markers] == sorted(body.index(marker) for marker in markers), "OCR startup activation order changed"
                    assert len(re.findall(r"\b(?:preflight|getOrBindPlugin|bindPlugin)\s*\(", body)) == 1, "OCR startup must not bind before activation"
                    source = source[:method.start()] + source[method.end():]
                    assert not activation.search(source), "OCR activation outside process-start preparation"
                elif relative == RUNTIME_HOST:
                    entry = "internal fun prepareOcrAtStartup(activity: Activity) = ocrOwner.startBackgroundPreflight(activity)"
                    assert source.count(entry) == 1 and len(activation.findall(source)) == 1, "Process host may only forward OCR startup"
                else:
                    call = "(application as FreedomApplication).prepareOcrAtStartup(this)"
                    resumed = re.search(r"(?ms)^    override fun onResume\(\) \{.*?^    \}", source)
                    assert resumed is not None and resumed.group().count(call) == 1 and len(activation.findall(source)) == 1, "OCR activation must be triggered only at foreground startup"
            if path.name in {"OcrPluginHost.kt", "OcrManager.kt"}:
                assert not re.search(r"\bstartActivity\s*\(", source), f"OCR service owner must not launch an Activity outside startup: {path}"
    if seen:
        assert seen == approved, f"Incomplete OCR startup activation path: {sorted(approved - seen)}"
    ocr_ui_boundary(root)
    settings = (root / "settings.gradle.kts").read_text(encoding="utf-8")
    for module in (api.name, plugin.name):
        assert f'":{module}"' in settings, f"OCR module is not registered: {module}"

    def dependencies(module):
        build = module / "build.gradle.kts"
        assert build.is_file(), f"Missing OCR build contract: {build}"
        return build.read_text(encoding="utf-8")

    api_build = dependencies(api)
    assert re.search(r"minSdk\s*=\s*23\b", api_build), "OCR API must support Main's API 23 minimum"
    assert not re.search(r"project\s*\(", api_build), "OCR API may not depend on project modules"
    assert not re.search(r"onnxruntime|opencv|paddleocr|com\.freedom\.ocr\.plugin", api_build, re.I), \
        "OCR API must remain a lightweight protocol module"
    api_sources = sorted(p for p in api.rglob("*.kt") if "/src/main/" in p.as_posix())
    aidl_sources = sorted(api.rglob("*.aidl"))
    assert api_sources and aidl_sources, "OCR API must contain its protocol sources"
    for path in api_sources + aidl_sources:
        source = path.read_text(encoding="utf-8")
        assert "org.autojs." not in source, f"Legacy OCR protocol package remains: {path}"
        for imported in re.findall(r"^import (com\.freedom\.[^\n]+)", source, re.M):
            assert imported.startswith("com.freedom.ocr.api"), f"OCR API reverse dependency: {path}: {imported}"

    plugin_build = dependencies(plugin)
    assert re.search(r"applicationId\s*=\s*\"com\.freedom\.ocr\.plugin\"", plugin_build), \
        "OCR plugin must retain its independent package identity"
    assert re.search(r"minSdk\s*=\s*26\b", plugin_build) and re.search(r"targetSdk\s*=\s*35\b", plugin_build), \
        "OCR plugin Android SDK contract changed"
    assert 'project(":ocr-plugin-api")' in plugin_build or "project(\":ocr-plugin-api\")" in plugin_build, \
        "OCR plugin must depend on the shared API"
    assert not re.search(r'project\s*\(\s*":(?:app|ocr|gesture|accessibility|observation)"', plugin_build), \
        "OCR plugin must not depend on host or business modules"
    # Approved exception: a single self-PID exit in the existing service, only
    # after a delayed, identity-bound fault claim and durable one-shot budget.
    for path in (plugin / "src/main").rglob("*"):
        if path.is_file() and path.suffix in {".kt", ".java"}:
            source = code_without_comments(path.read_text(encoding="utf-8"))
            if path == plugin_service_path and "exitQuarantinedProcess(" in source:
                method = re.search(r"(?ms)^    private fun exitQuarantinedProcess\([^\n]*\) \{.*?^    \}", source)
                assert method is not None, "OCR process exit must belong to its private fault owner"
                body = method.group()
                markers = ("OcrEngineRecoveryGuard.claimProcessExit(ENGINE_FAILURE, fault, releaseUnusedExit = {",
                           "processExitMarker().delete()", "processExitMarker().createNewFile()", "if (!claimed)", "return",
                           "android.os.Process.killProcess(android.os.Process.myPid())")
                assert all(body.count(marker) == 1 for marker in markers), "OCR process exit must preserve fault identity, durable budget and self PID"
                assert [body.index(marker) for marker in markers] == sorted(body.index(marker) for marker in markers), "OCR process exit admission order changed"
                assert source.count("exitQuarantinedProcess(") == 2, "OCR process exit must have one scheduled caller"
                schedule = re.search(r"(?ms)^    private fun scheduleQuarantinedProcessExit\([^\n]*\) \{.*?^    \}", source)
                assert schedule is not None and "RECOVERY_WATCHDOG.schedule(" in schedule.group() and "{ exitQuarantinedProcess(requestId, fault) }" in schedule.group() and "OcrEngineRecoveryGuard.PROCESS_EXIT_GRACE_MS, TimeUnit.MILLISECONDS" in schedule.group(), "OCR process exit must use its delayed fault owner"
                assert source.count("scheduleQuarantinedProcessExit(") == 2 and "onQuarantined = { fault ->" in source and "scheduleQuarantinedProcessExit(requestId, fault)" in source, "OCR process exit must originate in the quarantine callback"
                source = source.replace("android.os.Process.killProcess(android.os.Process.myPid())", "", 1)
            assert not re.search(r"\b(?:killProcess|exitProcess|stopSelf|stopSelfResult|stopService|forceStopPackage|restartOcrPluginProcess)\s*\(|\bSystem\s*\.\s*exit\s*\(|\bRuntime\s*\.\s*getRuntime\s*\(\s*\)\s*\.\s*(?:exit|halt)\s*\(", source), \
                f"OCR plugin must not terminate its service or process outside approved fault exit: {path}"
    plugin_sources = sorted(p for p in plugin.rglob("*.kt") if "/src/main/" in p.as_posix())
    for path in plugin_sources:
        source = path.read_text(encoding="utf-8")
        assert "org.autojs." not in source, f"Legacy OCR protocol reference remains: {path}"
        assert not re.search(r"com\.freedom\.(?:ui|observation|business|gesture|accessibility)", source), \
            f"OCR plugin has a host/business dependency: {path}"
    for item in plugin.rglob("*.onnx"):
        assert item.is_file(), f"Invalid OCR model asset: {item}"
    runtime_test = plugin / "src/test/java/com/freedom/ocr/plugin/runtime/OcrPluginRuntimeProtectionTest.kt"
    assert runtime_test.is_file(), "Missing OCR runtime protection tests"
    test_annotations = len(re.findall(r"@Test\b", runtime_test.read_text(encoding="utf-8")))
    assert test_annotations >= 34, f"OCR runtime protection test coverage was removed: {test_annotations}"

    if (host / "build.gradle.kts").is_file():
        assert '":ocr"' in settings, "OCR host module is not registered"
        host_build = dependencies(host)
        assert re.search(r"minSdk\s*=\s*23\b", host_build), "OCR host must support Main's API 23 minimum"
        assert 'project(":ocr-plugin-api")' in host_build, "OCR host must depend on OCR API"
        assert not re.search(r'project\s*\(\s*":(?:app|gesture|accessibility|observation|ocr-plugin)"', host_build), \
            "OCR host must not depend on app, execution or plugin APK modules"
        host_sources = sorted(p for p in host.rglob("*.kt") if "/src/main/" in p.as_posix())
        assert host_sources, "Missing OCR host production source"
        for path in host_sources:
            source = path.read_text(encoding="utf-8")
            assert "com.freedom.BuildConfig" not in source, f"OCR host may not depend on app BuildConfig: {path}"
            assert not re.search(r"RunDiagnosticsManager|BusinessCycleOrigin|OcrObservationContext|RunLogLevel", source), \
                f"OCR host retains old business diagnostics ownership: {path}"
            assert not re.search(r"\bisRequestCurrent\b|\b(?:PageSnapshot|OperationAuthorization|CaptureRuntime)\b", code_without_comments(source)), \
                f"OCR recognition must not depend on business page state: {path}"
        host_test = host / "src/test/java/com/freedom/ocr/OcrHostContractTest.kt"
        assert host_test.is_file(), "Missing OCR host security/contract tests"
        host_test_count = len(re.findall(r"@Test\b", host_test.read_text(encoding="utf-8")))
        assert host_test_count >= 9, f"OCR host protection tests were removed: {host_test_count}"
        app_build = (root / "app/build.gradle").read_text(encoding="utf-8")
        assert "implementation project(':ocr')" in app_build, "Main app must depend on OCR host"
        assert "implementation project(':ocr-plugin')" not in app_build, "Main APK may not depend on plugin APK"
        if "implementation project(':ocr')" in app_build:
            assert "implementation project(':ocr-plugin-api')" not in app_build, \
                "App should receive OCR API transitively through its host"


def ocr_binary_notice_boundary(root):
    app_build = (root / "app/build.gradle").read_text(encoding="utf-8")
    plugin_build = (root / "ocr-plugin/build.gradle.kts").read_text(encoding="utf-8")
    assert "prepareThirdPartyNotices" in app_build and "MPL-2.0.txt" in app_build, \
        "Main APK must include the MPL notice for retained derived host/API sources"
    assert "MPL-2.0.txt" in plugin_build and "AUTOJS6-PLUGIN-PORTING-NOTICE.md" in plugin_build, \
        "OCR plugin APK must include MPL source notice and provenance"


def ocr_ui_boundary(root):
    """Keep image recognition as one picker-to-request UI flow."""
    path = root / "app/src/main/java/com/freedom/ui/ocr/OcrPreviewScreens.kt"
    if not path.is_file():
        return
    source = code_without_comments(path.read_text(encoding="utf-8"))
    assert "manager.preflight(" not in source, "OCR management UI must not run a separate connection test"
    assert "connectionButton" not in source and "recognizeButton" not in source, \
        "OCR UI must not keep separate connection or recognize buttons"
    assert 'filledAction(context, "选择图片并识别"' in source, "OCR UI needs a single image recognition entry"
    test_entry = source.split("private fun showTest()", 1)[1].split("private fun beginImageSelection()", 1)[0]
    assert re.search(r"(?m)^\s*beginImageSelection\(\)\s*$", test_entry), "The management image action must open the picker directly"
    assert not any(name in source for name in ("displayedPlugins", "visiblePackages", "selectedPackage", "updatePluginRow")), "Fixed OCR management must not retain generic multi-plugin row management"
    selected = re.search(r"(?ms)^    fun onImageSelected\(uri: Uri\?\) \{.*?^    \}", source)
    assert selected is not None and "startRecognition(bitmap, token)" in selected.group(), \
        "A successfully decoded selection must submit OCR directly"
    assert "catch (failure: Throwable)" in selected.group() and "bitmap.recycle()" in selected.group(), "Preview construction failure must release the decoded bitmap"
    assert "if (!mainHandler.post {" in selected.group() and "}) decoded.getOrNull()?.let { (bitmap, preview) -> bitmap.recycle(); preview.recycle() }" in selected.group(), "Undelivered image results must release both bitmaps"
    assert "formatOcrRecognitionResult(lines, elapsed)" in source and "识别耗时" in source, \
        "OCR UI must show actual result and elapsed time"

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
    accessibility(root)
    ocr_binary_notice_boundary(root)
    observation(root)
    runtime_page_boundary(root)
    input_boundary(root)
    message_boundary(root)
    ocr_module_boundaries(root)
    ai_boundary(root)
    conversation_boundary(root)
    transaction_boundary(root)
    private_messages_boundary(root)
    reading_boundary(root)
    dynamic_browsing_boundary(root)
    nearby_browse_boundary(root)
    paths = tracked_paths(root)
    received_greetings_boundary(root, paths)
    module_graph_boundary(root, paths)
    independent_capability_boundary(root, paths)
    business_capability_boundary(root, paths)


ANDROID = "{http://schemas.android.com/apk/res/android}"
ACC_SERVICE = "accessibility/service/FreedomAccessibilityService.kt"
ACC_MANIFEST = "accessibility/AndroidManifest.xml"
ACC_QUERY = "accessibility/query/WindowQuery.kt"
ACC_CAPTURE = "accessibility/capture/NodeCapture.kt"
ACC_SCREENSHOT = "accessibility/screenshot/ScreenshotCapture.kt"
ACC_API = "accessibility/api/AccessibilityTypes.kt"
GESTURE_DISPATCH = "gesture/android/AndroidGestureDispatcher.kt"
GESTURE_HOST = "gesture/android/AndroidGestureSystem.kt"
RUNTIME_HOST = "app/src/main/java/com/freedom/FreedomApplication.kt"
RUNTIME_IMPL = "runtime/control/PublicRuntimeImpl.kt"


def tracked_paths(root):
    return [p for p in subprocess.check_output(
        ["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard"], cwd=root
    ).decode("utf-8").split("\0") if p]


def code_without_comments(source):
    # Preserve strings (reflection names / service registration references), remove comments.
    # Quoted strings are consumed before comment alternatives to preserve URLs.
    tokens = re.compile(r'"""[\s\S]*?"""|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|/\*[\s\S]*?\*/|//[^\n]*')
    return tokens.sub(lambda m: " " if m.group().startswith(("//", "/*")) else m.group(), source)


def accessibility_entrypoints(root, paths):
    """Inspect every tracked/unignored production Java/Kotlin file, regardless of module name."""
    for path in paths:
        p = Path(path)
        if p.suffix not in {".kt", ".java"} or test_source(path):
            continue
        if not (root / p).is_file():
            continue
        source = code_without_comments((root / p).read_text(encoding="utf-8"))
        if path.startswith("accessibility/"):
            assert p.parts[1] in {"api", "service", "event", "query", "capture", "screenshot", "src"}, f"Unapproved accessibility directory: {path}"
            for imp in re.findall(r"^\s*import\s+(com\.freedom\.[\w.*]+)", source, re.M):
                assert imp.startswith("com.freedom.accessibility."), f"Accessibility reverse dependency: {path}: {imp}"
        if path not in {ACC_SERVICE, ACC_QUERY, ACC_API, ACC_SCREENSHOT, GESTURE_DISPATCH, GESTURE_HOST}:
            assert not re.search(r"\bAccessibilityService\b|android\.accessibilityservice\.\*", source), f"Platform service bypass: {path}"
        # Even the gesture host/dispatcher cannot declare another platform service or callback.
        if path != ACC_SERVICE:
            # onServiceConnected is also the ordinary ServiceConnection callback used by
            # independently bound components (including OCR). Only the zero-argument
            # AccessibilityService lifecycle callback is an accessibility entrypoint.
            assert not re.search(r"(?::\s*(?:android\.accessibilityservice\.)?AccessibilityService\s*(?:\(|\{)|\bextends\s+(?:android\.accessibilityservice\.)?AccessibilityService\b)|\bonAccessibilityEvent\s*\(|\bonServiceConnected\s*\(\s*\)", source, re.M), f"Duplicate accessibility entry: {path}"
        if path not in {ACC_SERVICE, ACC_API}:
            assert not re.search(r"\bFreedomAccessibilityService\b", source), f"Concrete service exposure: {path}"
        if path not in {ACC_SERVICE, ACC_API, RUNTIME_HOST}:
            assert not re.search(r"\b(?:installGestureHost|installDiagnosticSink)\b", source), f"Platform lifecycle host bypass: {path}"
        controls = {
            "app/src/main/java/com/freedom/ui/home/HomePage.kt",
            "app/src/main/java/com/freedom/ui/settings/SettingsMenu.kt",
        }
        if not path.startswith("accessibility/"):
            if path not in {RUNTIME_HOST, RUNTIME_IMPL}:
                assert not re.search(r"\bAccessibilityClient\b", source), f"Full platform client bypass: {path}"
            if path != RUNTIME_HOST and path not in controls:
                assert not re.search(r"\bAccessibilityAccess\b", source), f"Platform factory bypass: {path}"
            if path not in controls:
                assert not re.search(r"\bAccessibilityControl\b", source), f"Platform control bypass: {path}"
            if path in controls:
                assert not re.search(r"\b(?:client|installGestureHost|installDiagnosticSink|activeWindow|targetWindows|nodeSnapshot|validateActionWindow|eventStats)\b", source), f"UI platform-read bypass: {path}"
        if not path.startswith("gesture/") and path not in {RUNTIME_HOST, RUNTIME_IMPL}:
            assert not re.search(r"\b(?:GestureApi|GestureRequestGuard|GestureListener|GestureDispatchGuard)\b", source), f"Physical gesture capability bypass: {path}"
        if path not in {GESTURE_HOST, RUNTIME_HOST}:
            assert not re.search(r"\bAndroidGestureSystem\b", source), f"Gesture factory bypass: {path}"
        if path not in {RUNTIME_HOST, RUNTIME_IMPL}:
            assert not re.search(r"\b(?:bindGestureHost|gestureGuard|installRuntimeFactSink|observationSceneContext)\b", source), f"Runtime host boundary bypass: {path}"
        if path not in {ACC_QUERY, ACC_CAPTURE}:
            assert not re.search(r"\b(?:AccessibilityNodeInfo|AccessibilityWindowInfo|rootInActiveWindow|getRootInActiveWindow|getWindows|windowsOnAllDisplays|getWindowsOnAllDisplays|findAccessibilityNodeInfosByText|findAccessibilityNodeInfosByViewId)\b|\.\s*windows\b", source), f"Platform window/node bypass: {path}"
        if path == ACC_CAPTURE:
            assert not re.search(r"\b(?:AccessibilityWindowInfo|rootInActiveWindow|getRootInActiveWindow|getWindows|windowsOnAllDisplays|getWindowsOnAllDisplays|findAccessibilityNodeInfosByText|findAccessibilityNodeInfosByViewId|performAction|performGlobalAction|takeScreenshot|takeScreenshotOfWindow)\b|\.\s*windows\b", source), f"Node capture authority bypass: {path}"
            # Exact action-list membership only; a SET_TEXT dispatch is still forbidden above.
            source = re.sub(r"\bAccessibilityNodeInfo\.AccessibilityAction\.ACTION_SET_TEXT\.id in actionIds\b", "approvedEditorMetadata", source)
            source = re.sub(r"\bAccessibilityNodeInfo\.AccessibilityAction\.ACTION_(?:CLICK|SCROLL_FORWARD|SCROLL_BACKWARD)\.id\b", "approvedActionMetadata", source)
        if path != ACC_CAPTURE and path.startswith("accessibility/"):
            assert not re.search(r"(?<!class )\bNodeSnapshot\s*\(", source), f"Duplicate node snapshot construction: {path}"
        # The only approved node write is the exact text-only platform operation.
        if path == ACC_QUERY:
            source = re.sub(r"\bnode\.performAction\(AccessibilityNodeInfo\.ACTION_SET_TEXT, arguments\)", "approvedTextWrite()", source)
            source = re.sub(r"\bAccessibilityNodeInfo\.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE\b", "approvedTextArgument", source)
            # Exact metadata-only reads at the unique query owner; no node action is approved.
            source = re.sub(r"\bnode\.actionList\.any \{ it\.id == AccessibilityNodeInfo\.AccessibilityAction\.ACTION_CLICK\.id \}", "approvedClickAvailability()", source)
            source = re.sub(r"\bnode\.actionList\.any \{ it\.id == AccessibilityNodeInfo\.AccessibilityAction\.ACTION_SCROLL_(?:FORWARD|BACKWARD)\.id \}", "approvedScrollAvailability()", source)
        assert not re.search(r"\b(?:performAction|performGlobalAction|GLOBAL_ACTION_BACK|ACTION_CLICK|ACTION_LONG_CLICK|ACTION_SCROLL\w*|ACTION_SET_TEXT|ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE)\b", source), f"Node/global action bypass: {path}"
        if path not in {ACC_QUERY, ACC_SERVICE, ACC_API, RUNTIME_IMPL}:
            assert not re.search(r"\b(?:accessEditor|EditorDispatchGuard|captureWindow)\b", source), f"Editor/capture platform authority bypass: {path}"
        if path not in {ACC_API, RUNTIME_HOST}:
            assert not re.search(r"\b(?:readFaultScreenshot|readFaultNodes)\b", source), f"Fault read capability bypass: {path}"
        if path != ACC_SCREENSHOT:
            assert not re.search(r"\b(?:takeScreenshot|takeScreenshotOfWindow|TakeScreenshotCallback)\b", source), f"Screenshot platform bypass: {path}"
        if path not in {ACC_QUERY, ACC_SCREENSHOT}:
            assert not re.search(r"\bcaptureScreenshot\s*\(", source), f"Screenshot reader bypass: {path}"
        if path not in {RUNTIME_IMPL, "runtime/api/RuntimeTypes.kt", "message/momo/MessageVisualOcr.kt", "transactions/dynamic/DynamicText.kt"}:
            assert not re.search(r"\bcapturePage\b", source), f"Screenshot runtime authority bypass: {path}"
        if path not in {RUNTIME_IMPL, "runtime/api/RuntimeTypes.kt", "input/api/TextInput.kt"}:
            assert not re.search(r"\boperateEditor\b", source), f"Editor runtime authority bypass: {path}"
        if path == "gesture/execution/GestureExecutionPort.kt":
            source = re.sub(r"\bfun\s+dispatchGesture\s*\(", "fun approvedDispatch(", source)
        elif path == "gesture/execution/GestureEngine.kt":
            source = re.sub(r"\bplatform\s*\.\s*dispatchGesture\s*\(", "platform.approvedDispatch(", source)
        if path != GESTURE_DISPATCH:
            assert not re.search(r"\bdispatchGesture\b", source), f"Physical dispatch bypass: {path}"


def service_declarations(manifest):
    """Identify actual service registrations, not comments or class-name substring counts."""
    root = ET.fromstring(manifest)
    return [service for service in root.findall("./application/service")
            if (service.get(ANDROID + "permission") == "android.permission.BIND_ACCESSIBILITY_SERVICE"
                or any(a.get(ANDROID + "name") == "android.accessibilityservice.AccessibilityService"
                       for a in service.findall("./intent-filter/action"))
                or any(a.get(ANDROID + "name") == "android.accessibilityservice"
                       for a in service.findall("./meta-data")))]


def assert_accessibility_manifest(manifest, expected=True, merged=False):
    services = service_declarations(manifest)
    if not expected:
        assert not services, "Retired accessibility service still registered"
        return
    assert len(services) == 1, f"Expected exactly one accessibility service, found {len(services)}"
    service = services[0]
    name = service.get(ANDROID + "name")
    allowed = {"com.freedom.accessibility.service.FreedomAccessibilityService"}
    if not merged:
        allowed.add(".service.FreedomAccessibilityService")
    assert name in allowed, f"Unexpected service owner: {name}"
    assert service.get(ANDROID + "permission") == "android.permission.BIND_ACCESSIBILITY_SERVICE"
    assert service.get(ANDROID + "exported") == "true"
    assert sum(a.get(ANDROID + "name") == "android.accessibilityservice.AccessibilityService"
               for a in service.findall("./intent-filter/action")) == 1
    metadata = [a for a in service.findall("./meta-data")
                if a.get(ANDROID + "name") == "android.accessibilityservice"]
    assert len(metadata) == 1 and metadata[0].get(ANDROID + "resource"), "Missing service metadata"
    if not merged:
        assert metadata[0].get(ANDROID + "resource") == "@xml/accessibility_service_config"


def apk_manifest(apk):
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    analyzer = shutil.which("apkanalyzer")
    if not analyzer and sdk:
        candidates = sorted(Path(sdk).glob("cmdline-tools/*/bin/apkanalyzer"))
        analyzer = str(candidates[-1]) if candidates else None
    assert analyzer, "apkanalyzer unavailable; merged APK manifest is not verified"
    return subprocess.check_output([analyzer, "manifest", "print", str(apk)], text=True)


def accessibility(root):
    module = root / "accessibility"
    required = [module / name for name in ("build.gradle.kts", "AndroidManifest.xml",
                "service/FreedomAccessibilityService.kt", "service/AccessibilityConnection.kt",
                "event/AccessibilityEventDispatcher.kt", "api/AccessibilityTypes.kt",
                "query/WindowQuery.kt", "query/ReadBudget.kt", "capture/NodeCapture.kt", "screenshot/ScreenshotCapture.kt",
                "src/main/res/xml/accessibility_service_config.xml")]
    for path in required:
        assert path.is_file(), f"Missing accessibility boundary: {path}"
    assert not re.search(r"\bproject\s*\(", required[0].read_text(encoding="utf-8")), "Accessibility module may not depend on a project"
    assert re.search(r'include\s*\([^)]*":accessibility"', (root / "settings.gradle.kts").read_text(encoding="utf-8")), "Accessibility module is not registered"
    assert "implementation project(':accessibility')" in (root / "app/build.gradle").read_text(encoding="utf-8")
    paths = tracked_paths(root)
    accessibility_entrypoints(root, paths)
    api = code_without_comments((root / ACC_API).read_text(encoding="utf-8"))
    for name, allowed in {
        "AccessibilityControl": {"status", "setTarget", "accessibilitySettingsComponent", "accessibilitySettingsIntent"},
        "AccessibilityClient": {"status", "subscribe", "eventStats", "activeWindow", "nodeSnapshot",
                                "validateActionWindow", "accessEditor", "captureWindow"},
    }.items():
        match = re.search(r"\binterface\s+" + name + r"\s*\{([^{}]*)\}", api, re.S)
        assert match is not None, f"Missing isolated accessibility capability: {name}"
        assert set(re.findall(r"\bfun\s+(\w+)\s*\(", match.group(1))) == allowed, f"Accessibility capability expansion: {name}"
    node_signature = re.search(r"\bfun\s+nodeSnapshot\s*\(([^)]*)\)", api, re.S)
    assert node_signature and "CapturePurpose" in node_signature.group(1), "Missing purpose-specific bounded node admission"
    node_reader = api.split("fun AccessibilityClient.readFaultNodes(", 1)
    assert len(node_reader) == 2, "Missing unique fault node entry"
    node_reader = node_reader[1].split("fun AccessibilityClient.readFaultScreenshot(", 1)[0]
    assert node_reader.count("nodeSnapshot(null, includeText = true, purpose = CapturePurpose.FAULT_EVIDENCE") == 1, "Fault node read must use the shared traversal without a business window"
    assert not re.search(r"\b(?:activeWindow|targetWindows|captureWindow)\s*\(", node_reader), "Fault node read must not wait on a separate window lookup or screenshot"
    screenshot_entry = api.split("fun AccessibilityClient.readFaultScreenshot(", 1)
    assert len(screenshot_entry) == 2, "Missing unique fault screenshot entry"
    fault_reader = screenshot_entry[1].split("object AccessibilityAccess", 1)[0]
    assert not re.search(r"\b(?:activeWindow|nodeSnapshot|targetWindows)\s*\(", fault_reader), "Fault screenshot must not acquire a separate business query or enumerate windows"
    assert len(re.findall(r"\bcaptureWindow\s*\(", fault_reader)) == 1 and "captureWindow(null, started, null, purpose" in fault_reader, "Fault screenshot must select the current target inside the single capture request"
    query = code_without_comments((root / ACC_QUERY).read_text(encoding="utf-8"))
    capture = query.split("fun captureWindow(", 1)[1].split("fun nodeSnapshot(", 1)[0]
    assert capture.count("withWindows {") == 1 and capture.count("readFaultTarget(list, budget, allowInactive = Build.VERSION.SDK_INT >= 34") == 1 and capture.count("captureScreenshot(") == 1, "Fault screenshot selection must be single-read and restrict non-active capture to window-isolated platforms"
    nodes = query.split("fun nodeSnapshot(", 1)[1].split("fun accessEditor(", 1)[0]
    assert nodes.count("withWindows {") == 1 and nodes.count("readFaultTarget(list, budget, allowInactive = true") == 1, "Fault tree selection must stay within its independent single read"
    selector = query.split("private fun readFaultTarget(", 1)[1].split("fun captureWindow(", 1)[0]
    assert selector.count("selectFaultTarget(") == 1 and selector.count("window.root") == 1 and "root.windowId != expected.windowId" in selector and "pkg != targetPackage" in selector, "Both fault lanes must prove the actual root and reuse the selected root"
    assert "ReadRejection.AMBIGUOUS_WINDOW" in query and "windows.size > MAX_WINDOWS" in query and "budget.timeAvailable()" in query, "Fault window selection must reject ambiguity and respect existing bounds"
    assert "prefix.firstOrNull { it.isActive }" in query.split("fun activeWindow(", 1)[1].split("fun validateActionWindow(", 1)[0], "Business active window selection must remain unchanged"
    assert "activeWindow(recheck" not in query, "Retired fault bypass of business active-window recheck"
    assert "validateBefore = !faultEvidence" in capture and "checkObstructions = false" in capture, "Fresh target proof replaces redundant pre-check; action obstruction guard is not a screenshot gate"
    assert query.count("captureNodeTree(") == 1, "Duplicate node traversal entry"
    budget = code_without_comments((root / "accessibility/query/ReadBudget.kt").read_text(encoding="utf-8"))
    assert "!screenshotRequest && purpose == CapturePurpose.FAULT_EVIDENCE -> faultNodes" in budget, "Fault node read must not compete with business or screenshot admission"
    assert "context.priorWindow == window" in fault_reader and "context.pageVersion?.takeIf" in fault_reader, "Historical page identity must be proven separately"
    runtime = code_without_comments((root / RUNTIME_IMPL).read_text(encoding="utf-8"))
    assert "observationSceneContext" not in runtime, "Retired business approval for observation capture"
    assert not re.search(r"\bfun\s+targetWindows\s*\(", api), "Retired window enumeration capability"
    assert re.search(r"\bfun\s+activeWindow\s*\(\s*\)", api), "Missing shared current-window lookup"
    host = code_without_comments((root / RUNTIME_HOST).read_text(encoding="utf-8"))
    assert not re.search(r"\bnodeSnapshot\s*\(", host), "Observer host must not directly query node trees"
    if (root / "observation").is_dir():
        assert "platform.readFaultNodes()" in host, "Missing independent active fault node source"
    assert not re.search(r"\b(?:observationSceneContext|originCurrent|ORIGIN_ENDED)\b", host), "Observation capture must not require business lifecycle approval"
    owners = []
    for path in paths:
        if Path(path).name != "AndroidManifest.xml" or test_source(path) or not (root / path).is_file():
            continue
        manifest = (root / path).read_text(encoding="utf-8")
        if service_declarations(manifest):
            owners.append(path)
            assert_accessibility_manifest(manifest)
    assert owners == [ACC_MANIFEST], f"Duplicate or misplaced service registration: {owners}"
    config = ET.parse(required[-1]).getroot()
    assert config.get(ANDROID + "canRetrieveWindowContent") == "true"
    assert config.get(ANDROID + "canPerformGestures") == "true", "Approved runtime gesture host requires capability"
    assert config.get(ANDROID + "canTakeScreenshot") == "true", "Target-window capture capability missing"
    assert not config.get(ANDROID + "accessibilityEventTypes"), "Unconfigured service must not subscribe to events"
    assert "flagRetrieveInteractiveWindows" in config.get(ANDROID + "accessibilityFlags", "")
    assert "flagIncludeNotImportantViews" in config.get(ANDROID + "accessibilityFlags", ""), "Full node visibility missing from XML"
    assert "FLAG_INCLUDE_NOT_IMPORTANT_VIEWS" in (root / ACC_SERVICE).read_text(encoding="utf-8"), "Full node visibility missing from runtime configuration"
    assert "flagReportViewIds" in config.get(ANDROID + "accessibilityFlags", "")
    host = (root / "app/src/main/java/com/freedom/FreedomApplication.kt").read_text(encoding="utf-8")
    assert "AccessibilityAccess.installDiagnosticSink" in host and "Observation.forProcess(" in host
    assert re.search(r"source\.submit\(\s*ObservationRecord\.fromAccessibility\(", host), "Missing accessibility fact submission"
    app = ET.parse(root / "app/src/main/AndroidManifest.xml").getroot().find("application")
    assert app is not None and app.get(ANDROID + "name") == ".FreedomApplication", "Missing process diagnostic host"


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
    assert set(connected) == {"app/src/main/java/com/freedom/MainActivity.kt", "app/src/main/java/com/freedom/FreedomApplication.kt"}, f"Observation host access spread: {connected}"
    activity = (root / "app/src/main/java/com/freedom/MainActivity.kt").read_text(encoding="utf-8")
    assert "ACTION_CREATE_DOCUMENT" in activity and "observation = (application as FreedomApplication).observationOwner" in activity
    assert "Observation.forProcess(" not in activity, "Activity must reuse the process archive owner"
    assert "setDefaultUncaughtExceptionHandler" in api_text and "previous.uncaughtException(" in api_text
    assert "setDefaultUncaughtExceptionHandler" not in activity and "observation.close()" not in activity, "Observation lifetime must not belong to Activity"
    assert "implementation project(':observation')" in (root / "app/build.gradle").read_text(encoding="utf-8")
    host = (root / RUNTIME_HOST).read_text(encoding="utf-8")
    assert "runtimeImpl.installRuntimeFactSink" in host and '"runtime.foundation"' in host
    host_code = code_without_comments(host)
    assert host_code.count("Observation.forProcess(") == 1, "Only one optional process archive owner"
    archive_setup = host_code.split("val archiveFactSink:", 1)[1].split("runtimeImpl.installRuntimeFactSink(", 1)[0]
    runtime_install = host_code.split("runtimeImpl.installRuntimeFactSink(", 1)[1].split("AccessibilityAccess.installDiagnosticSink(", 1)[0]
    assert "observation?.let { source ->" in archive_setup, "Runtime and segment diagnostics require a real optional archive consumer"
    assert "submitRuntimeObservation(source, fact, platform)" in archive_setup, "Missing runtime and segment archive connection"
    assert "publishRuntimeVisual(" not in archive_setup, "Archive-only diagnostics must not enter the UI consumer"
    assert "segmentSink = archiveFactSink" in runtime_install and "archiveSink = archiveFactSink" in runtime_install, "Both archive connections must share the actual optional consumer"
    assert re.search(r"uiSink\s*=\s*\{\s*fact\s*->\s*publishRuntimeVisual\(fact, SourceEventNature\.valueOf\(fact\.nature\.name\)\)\s*\}", runtime_install), "Runtime presentation must not require archive availability"
    platform_callback = host_code.split("AccessibilityAccess.installDiagnosticSink(", 1)[1]
    assert re.search(r"onConnectionChanged\s*=\s*\{\s*FloatingWindowService\.feedbackChanged\(\)\s*onAccessibilityConnectionChanged\?\.invoke\(\)\s*\}", platform_callback), "Connection presentation must not require archive availability"
    assert "sink = observation?.let { source ->" in platform_callback, "Platform diagnostics require a real optional archive consumer"
    platform_archive = platform_callback.split("sink = observation?.let { source ->", 1)[1]
    assert "ConversationData.forProcess(this, observationOwner?.let" in host_code, "Storage reports must have a real archive consumer"
    visual = host_code.split("private fun publishRuntimeVisual(", 1)[1].split("internal fun isRunningFromFloating", 1)[0]
    assert "fact.faultSeries" not in visual and "fact.faultBoundary" not in visual and "ObservationRecord" not in visual, "Presentation consumes source facts, not archive lifecycle metadata"
    assert "submitRuntimeObservation(" not in runtime_install, "Runtime UI must not perform archive projection"
    runtime_projection = host_code.split("internal fun submitRuntimeObservation(", 1)[1].split("private fun NodeSnapshot.toObservationNode(", 1)[0]
    assert "val record = ObservationRecord.fromRuntime(" in runtime_projection, "Missing runtime fact mapping"
    assert "publishRuntimeVisual(fact, SourceEventNature.valueOf(fact.nature.name))" in runtime_install, "Runtime UI must use source event nature"
    assert "nature = ObservationNature.valueOf(fact.nature.name)" in runtime_projection, "Runtime archive must use the same source event nature"
    assert "runtimeNonFaultNature" not in host_code, "Retired host runtime event classifier"
    event_code = code_without_comments((module / "event/ObservationEvent.kt").read_text(encoding="utf-8"))
    runtime_factory = event_code.split("fun fromRuntime(", 1)[1].split("fun fromAccessibility(", 1)[0]
    assert "nonFaultNature = nature.takeUnless { it == ObservationNature.FAULT }" in runtime_factory, "Runtime archive must preserve source event nature"
    assert "faultClass = ObservationFailureClass.UNKNOWN.takeIf { nature == ObservationNature.FAULT }" in runtime_factory, "Only explicit runtime source faults declare archive faults"
    assert re.search(r"source\.submit\(\s*record\s*,", runtime_projection), "Missing runtime fact submission"
    assert "runtimeHandoff = true" in runtime_projection, "Runtime producer must use deferred validation"
    pipeline_code = code_without_comments((module / "logging/ObservationPipeline.kt").read_text(encoding="utf-8"))
    assert "nonBlockingRuntimeAdmission" not in host_code + api_text + pipeline_code, "Retired contention-rejection switch"
    assert "withAdmissionLock" not in pipeline_code and "tryLock(" not in pipeline_code, "Admission must not reject events for lock contention"
    assert re.search(r"source\.submit\(\s*ObservationRecord\.fromAccessibility\(", platform_archive), "Missing accessibility fact submission"
    assert "runtimeHandoff = true" in platform_archive, "Platform producer must use deferred validation"
    for before, after in (
        ("private val aiOwner", "private val conversationData"),
        ("private val ocrOwner", "private val aiOwner"),
        ("private val textInput", "private fun messageTransaction"),
        ("private fun messageTransaction", "private fun conversationTransaction"),
    ):
        consumer = host_code.split(before, 1)[1].split(after, 1)[0]
        assert "publishFloating(" in consumer and "runtimeHandoff = true" in consumer, f"Missing visual/observation fact split: {before}"
    ocr_consumer = host_code.split("private val ocrOwner", 1)[1].split("private val aiOwner", 1)[0]
    assert "uiSink = { event ->" in ocr_consumer and "diagnosticSink = observation?.let { source ->" in ocr_consumer, "OCR presentation and archive must be independently installed"
    ocr_ui, ocr_archive = ocr_consumer.split("diagnosticSink = observation?.let { source ->", 1)
    assert "publishFloating(" in ocr_ui and "ocrObservationRecords(" not in ocr_ui, "OCR presentation must not construct archive records"
    assert "ocrObservationRecords(event)" in ocr_archive and "publishFloating(" not in ocr_archive, "OCR archive transport must not control presentation"
    ocr_manager = code_without_comments((root / "ocr/src/main/java/com/freedom/ocr/OcrManager.kt").read_text(encoding="utf-8"))
    ocr_lifecycle = code_without_comments((root / "ocr/src/main/java/com/freedom/ocr/OcrRuntimeFacts.kt").read_text(encoding="utf-8"))
    ocr_plugin = code_without_comments((root / "ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt").read_text(encoding="utf-8"))
    assert "putBoolean(OcrPluginContract.EXTRA_INCLUDE_RESULT_PERFORMANCE, diagnosticSink != null)" in ocr_manager, "OCR result performance must follow its archive consumer"
    assert "val requestAttempt = 1.takeIf { uiSink != null || diagnosticSink != null }" in ocr_manager, "OCR request facts must not maintain retry-dependent attempt state"
    recognize_source = ocr_manager.split("private fun recognizeOwned(", 1)[1].split("override fun cancelRequest(", 1)[0]
    assert "for (attempt" not in recognize_source and "continue" not in recognize_source, "OCR recognition must never replay a failed request"
    assert recognize_source.count("callProxy.service.detect(") == 1, "A received OCR request must invoke detect at most once"
    assert "RETRY_CURRENT_REQUEST" not in ocr_manager and "REQUEST_RETRY_DELAY_MS" not in ocr_manager, "Retired OCR request replay path"
    assert "private fun installConnectionLossListener(" in ocr_manager and "private fun requestConnectionRecovery(" in ocr_manager, "The existing OCR connection owner must receive idle Binder loss"
    recovery_flow = ocr_manager.split("private fun recoverConnection(", 1)[1].split("private fun requireCurrentConnectionRecovery(", 1)[0]
    assert "host.awaitVerifiedReconnect(" in recovery_flow and "bindAndPublishPlugin(" in recovery_flow, "Recovery must prefer Android reconnect then use the shared bounded bind path"
    assert ocr_manager.count("host.bindPlugin(") == 1 and "private fun bindAndPublishPlugin(" in ocr_manager, "Normal and recovery connection establishment must share one bind/publish owner"
    assert "connectionOperationId != null" in ocr_manager and "BUSY_DEFERRED" in ocr_manager, "New requests must not start a parallel bind while a connection operation owns the slot"
    assert "fun currentState()" not in ocr_manager, "The unused global mixed lifecycle accessor must not remain a connection or request authority"
    request_flow = ocr_manager.split("private fun recognizeOwned(", 1)[1].split("override fun cancelRequest(", 1)[0]
    admission_flow = ocr_manager.split("private fun getOrBindPlugin(", 1)[1].split("private fun bindForRequest(", 1)[0]
    assert "OcrLifecycleStateMachine" not in ocr_manager + ocr_lifecycle and "stateMachine" not in ocr_manager, "OCR observations must not retain a mixed lifecycle authority"
    assert "ALLOWED_TRANSITIONS" not in ocr_lifecycle and "OCR_STATE_TRANSITION_REJECTED" not in ocr_manager, "Retired diagnostic transition permission must not suppress actual source facts"
    assert "activeRequestGeneration != requestGeneration" in request_flow and "SystemClock.elapsedRealtime() >= hostDeadlineElapsedMs" in request_flow and "!plugin.isProxyCurrent(callProxy)" in request_flow, "Late OCR results must still be rejected by the current request and Binder identity"
    assert "if (recoveryId != null)" in admission_flow, "A new request must defer while a connection operation owns the slot"
    preflight_flow = ocr_manager.split("override fun preflight(", 1)[1].split("override fun recognize(", 1)[0]
    assert "retireBindingLocked(" not in preflight_flow and "releaseBinding()" not in preflight_flow, "Preflight cannot retire another connection operation"
    recovery_admission = ocr_manager.split("private fun requestConnectionRecovery(", 1)[1].split("private fun isCurrentConnectionRecovery(", 1)[0]
    assert "isConnectionGenerationCurrent(previousProxyGeneration)" in recovery_admission and "bindingEpoch != expectedEpoch" in recovery_admission and "activePlugin !== plugin" in recovery_admission, "Recovery must belong to the current binding and proxy/loss generation"
    assert "recoverLostRequestProxy(requestPlugin, requestBindingEpoch, requestProxy)" in request_flow, "Request failure can only report loss of its own proxy"
    assert "OcrRecoveryAction" not in ocr_lifecycle and "requiresFreshOcrObservation" not in ocr_lifecycle and "OCR_CLIENT_ENGINE_CHANNEL_RETIRED" not in ocr_manager, "Retired request replay classification and its unused diagnostic branch"
    assert "pendingRecoveryRegistrationGeneration" not in ocr_manager and "recoveryCompleted" not in ocr_manager, "Binder recovery must not depend on a later successful OCR request"
    ocr_host = root / "ocr/src/main/java/com/freedom/ocr/OcrPluginHost.kt"
    if ocr_host.is_file():
        ocr_host_code = code_without_comments(ocr_host.read_text(encoding="utf-8"))
        assert "setConnectionLostListener" in ocr_host_code and "retireProxy(null" in ocr_host_code and "OcrPluginFailureKind.SERVICE_DISCONNECTED" in ocr_host_code, "Android disconnect callback must reach the connection owner"
        assert "retireProxy(binder" in ocr_host_code and "OcrPluginFailureKind.BINDER_DIED" in ocr_host_code, "Binder death must reach the connection owner"
        connected_callback = ocr_host_code.split("override fun onServiceConnected(", 1)[1].split("override fun onServiceDisconnected(", 1)[0]
        verified_proxy = ocr_host_code.split("internal class OcrPluginBinding(", 1)[1].split("internal fun markProxyVerified(", 1)[1].split("internal fun isConnectionCurrent()", 1)[0]
        assert "pendingConnectionLoss = null" not in connected_callback and "pendingConnectionLoss = null" in verified_proxy, "Only verified reconnection may settle the pending loss, not an unverified platform callback"
        assert "OCR_BIND_RECOVERY_MAX_ATTEMPTS = 2" in ocr_host_code and "OCR_BIND_CONNECT_TIMEOUT_SECONDS = 8L" in ocr_host_code and "OCR_BIND_RETRY_DELAY_MS = 400L" in ocr_host_code, "Keep the existing finite bind recovery contract"
        assert ocr_host_code.count("handshakeGate.awaitHandshake(") == 2 and ocr_host_code.count("proxy.service.getInfo()") == 2, "Both live PluginInfo handshakes must share the physical gate and bounded wait"
        reconnect = ocr_host_code.split("internal fun awaitVerifiedReconnect(", 1)[1].split("private fun verifyCurrentProxy(", 1)[0]
        assert "installationFailure(plugin)" in reconnect and reconnect.index("installationFailure(plugin)") < reconnect.index("plugin.awaitAutomaticReconnect("), "Invalid installation identity must be rejected before old-registration wait"
        assert "host.verifyCurrentProxy(" not in ocr_manager, "Only the connection owner may initiate verification of a new proxy"
    assert "if (diagnosticSink != null && requestGeneration < 0L)" in ocr_manager, "OCR pre-admission physical outcome is archive-only"
    assert "if (!operationGate.acquire(0L))" in ocr_manager, "Host OCR admission must reject busy calls without waiting"
    cancel_source = ocr_manager.split("override fun cancelRequest(", 1)[1].split("override fun installedPluginVersionCode(", 1)[0]
    assert "retireBindingLocked" not in cancel_source and "releaseBinding()" not in cancel_source, "Request cancellation must retain a healthy process Binder"
    assert "OcrPluginContract.REQUEST_BUSY_SIGNAL -> OcrPluginFailureKind.BUSY_DEFERRED" in ocr_manager, "Plugin busy must remain a non-fault request result"
    assert "fun connectionStatus(): OcrConnectionStatus" in ocr_manager and "override fun connectionStatus()" in ocr_manager, "The existing manager must own the live connection snapshot"
    assert "override fun hasHealthyConnection()" not in ocr_manager, "Do not keep a second boolean connection authority"
    connection_projection = ocr_lifecycle.split("internal fun ocrConnectionStatusFromFacts(", 1)[1].split("internal fun ", 1)[0]
    assert all(fact in connection_projection for fact in ("bindingHealthy", "recoveryActive", "connectionFailed")), "Connection status must include the owner's terminal failure even after the registration is retired"
    assert "connectionFailed" not in request_flow, "The connection terminal fact must not control or be written by recognition requests"
    assert "hostVersionCode" not in ocr_host_code + ocr_manager and "REQUIRES_HOST_VERSION" not in ocr_host_code + ocr_manager + ocr_plugin, "Protocol compatibility must not be gated or diagnosed by host app version"
    request_slot = ocr_plugin.split("internal class OcrPluginRequestSlot", 1)[1].split("class OcrPluginService", 1)[0]
    assert "AtomicBoolean(false)" in request_slot and "compareAndSet(false, true)" in request_slot, "Plugin OCR requests need immediate single-slot admission"
    detect_request = ocr_plugin.split("private fun detectInternal(", 1)[1].split("override fun onBind(", 1)[0]
    assert "if (epoch == null || !requestSlot.tryEnter()) {" in detect_request, "Busy or retired plugin calls must not wait or decode input"
    busy_rejection_start = detect_request.index("if (epoch == null || !requestSlot.tryEnter()) {")
    busy_rejection_end = detect_request.index("OcrImageFdDecoder.decode", busy_rejection_start)
    busy_rejection = detect_request[busy_rejection_start:busy_rejection_end]
    assert "runCatching { imageFd.close() }" in busy_rejection and "Log.closeRejectedRequest(options.extras)" in busy_rejection and "throw IllegalStateException(OcrPluginContract.REQUEST_BUSY_SIGNAL)" in busy_rejection, "Busy plugin calls must release both incoming FDs and return immediately"
    assert "requestSlot.leave()" in detect_request and "finally" in detect_request, "Plugin OCR slot must release only after physical request cleanup"
    assert "synchronized(imageRequestLock)" not in ocr_plugin, "Plugin OCR requests must not queue on a monitor"
    release_flow = ocr_plugin.split("private fun scheduleLifecycleRelease(", 1)[1].split("private fun releaseEngineWithRecovery(", 1)[0]
    assert "val token = lifecycle.retire()" in release_flow and "synchronized(engineLock)" in release_flow and "if (!lifecycle.isCurrent(token))" in release_flow and "currentCreationCount" not in release_flow, "Lifecycle release must retire the binding and release its current engine after physical exit, not skip a completed acquisition"
    recognition_flow = ocr_plugin.split("private fun recognizeBitmap(", 1)[1].split("private fun <T> withColdLoadRecovery(", 1)[0]
    assert detect_request.index("lifecycle.requestEpoch()") < detect_request.index("OcrImageFdDecoder.decode") and "recognizeBitmap(bitmap, options, requestId, epoch, timings)" in detect_request, "A request must retain its original binding epoch through decoding"
    assert "if (!lifecycle.isCurrent(epoch))" in recognition_flow and recognition_flow.index("synchronized(engineLock)") < recognition_flow.index("if (!lifecycle.isCurrent(epoch))") < recognition_flow.index("modelManager.ensureInstalled()"), "A retired request must not acquire an engine after decoding"
    process_owner = ocr_plugin.rsplit("companion object {", 1)[1]
    assert "private val requestSlot = OcrPluginRequestSlot()" in process_owner and "private val engineLock = Any()" in process_owner, "Service recreation must not create a second physical request slot or engine lock"
    assert ocr_plugin.count("private val requestSlot = OcrPluginRequestSlot()") == 1 and ocr_plugin.count("private val engineLock = Any()") == 1, "The physical plugin admission and engine lock must be unique"
    assert "manager.connectionStatus()" in (root / "app/src/main/java/com/freedom/ui/ocr/OcrPreviewScreens.kt").read_text(encoding="utf-8"), "Management UI must read the single live connection owner"
    ocr_ui = (root / "app/src/main/java/com/freedom/ui/ocr/OcrPreviewScreens.kt").read_text(encoding="utf-8")
    manager_refresh = ocr_ui.split("private fun refreshManager(", 1)[1].split("private fun publishManagerSnapshot(", 1)[0]
    local_refresh, catalog_refresh = manager_refresh.split("private fun refreshCatalog(", 1)
    assert "worker.submit" in local_refresh and "installer.loadLatestReleases()" not in local_refresh and local_refresh.index("publishManagerSnapshot(") < local_refresh.index("refreshCatalog()"), "Local state must publish before independent catalog access"
    assert "networkWorker.submit" in catalog_refresh and "managerSnapshot?.let { current ->" in catalog_refresh and "current.copy(" in catalog_refresh, "Late catalog results must merge only into the latest local snapshot"
    assert "observeConnectionChanges { refreshManager(loadCatalog = false) }" in ocr_ui and "connectionSubscription?.close()" in ocr_ui, "Visible management consumes owner invalidations without network or polling"
    assert 'val requestId = if (diagnosticSink != null) "startup-${requestSequence.incrementAndGet()}" else null' in ocr_manager, "OCR startup diagnostic identity requires an archive"
    assert "discoverInstalledPluginsWithDiagnostics" not in ocr_manager, "Management must not run a temporary Binder scan"
    assert "OCR_MANAGEMENT_SCAN_STARTED" not in ocr_manager and "OCR_MANAGEMENT_SCAN_FINISHED" not in ocr_manager, "Retired OCR management scan events"
    relay = code_without_comments((root / "ocr-plugin/src/main/java/com/freedom/ocr/plugin/runtime/OcrPluginDiagnosticRelay.kt").read_text(encoding="utf-8"))
    ort = code_without_comments((root / "ocr-plugin/src/main/java/com/paddle/ocr/engine/ORTSessionManager.kt").read_text(encoding="utf-8"))
    assert 'journals[requestId]?.append("WARN", message())' in relay, "Native termination start evidence must only build for its existing request pipe"
    assert "fun closeRejectedRequest(extras: Bundle?)" in relay and "requestDescriptor(extras)?.close()" in relay, "Rejected requests must close their received diagnostic descriptor"
    assert "Log.deadlineSignalStarting(requestId) {" in ort, "Native termination start must defer pipe-only formatting"
    assert "options.setTerminate(true)" in ort, "Preserve actual native termination"
    assert "includeResultPerformance = options.extras?.getBoolean(OcrPluginContract.EXTRA_INCLUDE_RESULT_PERFORMANCE, true) ?: true" in ocr_plugin, "Legacy OCR callers must retain the existing optional result metadata"
    assert "detectInternal(imageFd, options, includeResultPerformance = false).map { it.text.orEmpty() }" in ocr_plugin, "Text-only calls must not attach unused result performance"
    assert "if (includeResultPerformance && index == 0) extras?.putAll(performance)" in ocr_plugin, "Only requested first-row performance may be attached"
    assert 'requestId, "REQUEST_PERFORMANCE",' in ocr_plugin and "OcrPluginContract.EXTRA_QUAD," in ocr_plugin, "Preserve plugin-local performance evidence and recognition geometry"
    assert "onStarted = source?.let" in host_code, "Observation-only input start must not install an empty consumer"
    message_consumer = host_code.split("private fun messageTransaction", 1)[1].split("private fun conversationTransaction", 1)[0]
    assert "uiSink = { fact ->" in message_consumer and "observe = observationOwner?.let { source ->" in message_consumer, "Message progress and archive must be independently installed"
    message_ui, message_archive = message_consumer.split("observe = observationOwner?.let { source ->", 1)
    assert "publishFloating(" in message_ui and "ObservationRecord" not in message_ui, "Message presentation must not construct archive records"
    assert "ObservationRecord.fromMessage(" in message_archive and "publishFloating(" not in message_archive, "Message archive must preserve typed source facts"
    message_source = code_without_comments((root / "transactions/message/MessageTransaction.kt").read_text(encoding="utf-8"))
    assert "uiSink.takeIf { messageProgressEvidence(outcome, reason) }" in message_source and "if (visual == null && observe == null) return" in message_source, "Message UI must not construct non-progress archive facts"
    assert "framePhase = phase.takeIf { observe != null }" in message_source and "pageVersion = if (observe != null) page?.version else null" in message_source, "Message frame archive fields must follow the actual archive consumer"
    input_source = code_without_comments((root / "input/api/TextInput.kt").read_text(encoding="utf-8"))
    input_execution = code_without_comments((root / "input/execution/InputExecution.kt").read_text(encoding="utf-8"))
    assert "onStarted = onStarted?.let" in input_source and "onSegmentConfirmed = onSegmentConfirmed?.let" in input_source, "Text input must not install empty diagnostic callbacks"
    assert "onStarted: (() -> Unit)? = null" in input_execution and "onSegmentConfirmed: ((Int, Int) -> Unit)? = null" in input_execution, "Input execution must preserve optional callbacks"
    ai_consumer = host_code.split("private val aiOwner", 1)[1].split("private val conversationData", 1)[0]
    assert "uiSink = { fact ->" in ai_consumer and "observation = source?.let { archive ->" in ai_consumer, "AI presentation and archive must be independently installed"
    ai_ui, ai_archive = ai_consumer.split("observation = source?.let { archive ->", 1)
    assert "publishFloating(" in ai_ui and "ObservationRecord" not in ai_ui, "AI presentation must not construct archive records"
    assert "ObservationRecord.fromAi(" in ai_archive and "archive.submit(it, runtimeHandoff = true)" in ai_archive and "publishFloating(" not in ai_archive, "AI archive must preserve typed facts and stay independent of UI"
    ai_model = code_without_comments((root / "ai/api/AiModelSystem.kt").read_text(encoding="utf-8"))
    ai_http = code_without_comments((root / "ai/generation/AiHttp.kt").read_text(encoding="utf-8"))
    assert "if (observation != null) attributes() else emptyMap()" in ai_model, "AI archive attributes must be lazy"
    assert "transport.call(snapshot, payload, { validity() == null }, observation != null," in ai_model, "AI network diagnostic fields must follow the actual archive consumer"
    assert "if (observe != null && includeObservationFields) System.nanoTime()" in ai_http and "observe?.invoke(code, if (includeObservationFields)" in ai_http, "AI UI-only transport progress must not compute archive fields"
    assert "val observation = source ?: return@result" in host_code
    assert "ObservationRecord.fromLifecycle(" in activity and "ObservationRecord.fromUi(" in activity
    assert "ObservationRecord(" not in host_code and "ObservationRecord(" not in activity, "Retired host-specific record construction"
    app_manifest = (root / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    assert not re.search(r"<uses-permission\b[^>]*(?:INTERNET|READ_EXTERNAL_STORAGE|WRITE_EXTERNAL_STORAGE|MANAGE_EXTERNAL_STORAGE)",
                         app_manifest, re.I), "Observation integration must not add broad storage/network permissions"


def runtime_page_boundary(root):
    module = root / "runtime"
    assert module.is_dir(), "Missing independent runtime"
    assert '":runtime"' in (root / "settings.gradle.kts").read_text(encoding="utf-8")
    build = (module / "build.gradle.kts").read_text(encoding="utf-8")
    assert set(re.findall(r'project\s*\(\s*"([^"]+)"', build)) <= {":accessibility", ":gesture"}, "Runtime reverse or optional-observation dependency"
    for source in list((module / "api").rglob("*.kt")) + list((module / "control").rglob("*.kt")):
        for imported in re.findall(r"^import (com\.freedom\.[^\n]+)", source.read_text(encoding="utf-8"), re.M):
            assert imported.startswith(("com.freedom.runtime.", "com.freedom.accessibility.api.",
                "com.freedom.gesture.api.", "com.freedom.core.accessibility.gesture.")), f"Runtime implementation/business dependency: {source}: {imported}"
    assert (module / "test/RuntimePageObservationTest.kt").is_file(), "Missing runtime page contract protection"
    assert (module / "test/RuntimeAuthorizationTest.kt").is_file(), "Missing runtime authorization contract protection"
    host = (root / RUNTIME_HOST).read_text(encoding="utf-8")
    assert "AccessibilityAccess.installGestureHost" in host and "AndroidGestureSystem.create(" in host
    assert "runtimeImpl.gestureGuard(" in host and "runtimeImpl.bindGestureHost(" in host
    api = (module / "api/RuntimeTypes.kt").read_text(encoding="utf-8")
    assert "fun onActionResult(result: GestureResult)" not in api, "Untrusted action-result injection"
    runtime_capability_boundary(root, tracked_paths(root))


def runtime_capability_boundary(root, paths):
    """No production caller may widen its role to the host or another execution capability."""
    api_path = "runtime/api/RuntimeTypes.kt"
    api = code_without_comments((root / api_path).read_text(encoding="utf-8"))
    for contract, allowed in {
        "RuntimeControl": {"start", "stop", "isRunning"},
        "PageEvidence": {"isPageCurrent"},
        "PageAccess": {"requestPage", "isCurrent"},
        "EditorRuntime": {"operateEditor"},
        "CaptureRuntime": {"capturePage"},
        "PublicRuntime": {"authorizeChild", "completeChild", "release", "submitAction", "submitClosingNavigation", "reportPageFact", "reportWaitFact", "gestureCoordinates"},
    }.items():
        match = re.search(r"\binterface\s+" + contract + r"\b[^{}]*\{([^{}]*)\}", api, re.S)
        assert match is not None, f"Missing runtime capability: {contract}"
        assert set(re.findall(r"\bfun\s+(\w+)\s*\(", match.group(1))) == allowed, f"Runtime capability expansion: {contract}"
        # Only the named, narrow evidence parents are permitted; no aggregate host interface.
        parent = {"PageAccess": "PageEvidence", "EditorRuntime": "PageAccess",
                  "CaptureRuntime": "PageEvidence", "PublicRuntime": "PageAccess"}.get(contract)
        header = match.group(0).split("{", 1)[0].strip()
        assert header == ("interface " + contract + (" : " + parent if parent else "")), f"Runtime capability inheritance: {contract}"
    for path in paths:
        if Path(path).suffix not in {".kt", ".java"} or test_source(path) or path.startswith("runtime/"):
            continue
        file = root / path
        if not file.is_file():
            continue
        code = code_without_comments(file.read_text(encoding="utf-8"))
        assert not re.search(r"(?:\.\s*|::\s*)(?:refreshPage|currentPage|observePage|supplyPage)\b", code), f"Retired or internal page supply bypass: {path}"
        if path != RUNTIME_HOST:
            assert not re.search(r"\bPublicRuntimeImpl\b|com\.freedom\.runtime\.control\.", code), f"Runtime host bypass: {path}"
        if path != RUNTIME_HOST and not path.startswith("app/src/main/"):
            assert not re.search(r"\b(?:RuntimeControl|RunIndicator|runIndicator)\b", code), f"User run-control bypass: {path}"
        if path != RUNTIME_HOST and not path.startswith("input/"):
            assert not re.search(r"\bEditorRuntime\b", code), f"Editor capability bypass: {path}"
        if path not in {RUNTIME_HOST, "transactions/message/MessageTransaction.kt", "transactions/dynamic/DynamicText.kt", "transactions/dynamic/DynamicReadingTransaction.kt", "business/dynamic-browsing/main/DynamicBrowsingBusiness.kt"} and not path.startswith("message/"):
            assert not re.search(r"\bCaptureRuntime\b", code), f"Capture capability bypass: {path}"
        if path != RUNTIME_HOST and not path.startswith(("business/", "transactions/")):
            assert not re.search(r"\bPublicRuntime\b", code), f"Business capability bypass: {path}"
        if path.startswith("business/"):
            assert not re.search(r"\boverride\s+val\s+automatic\b", code), f"Production business cannot opt out of execution: {path}"
        if path != "business/nearby-browse/main/NearbyBrowseBusiness.kt":
            assert not re.search(r"\bsubmitClosingNavigation\b", code), f"Unapproved closing-navigation consumer: {path}"
        if path != RUNTIME_HOST:
            assert not re.search(r"\b(?:PageAccess|PageEvidence)\b", code), f"Direct shared runtime base capability bypass: {path}"


def input_boundary(root):
    module = root / "input"
    assert '\":input\"' in (root / "settings.gradle.kts").read_text(encoding="utf-8"), "Input module not registered"
    assert "implementation project(':input')" in (root / "app/build.gradle").read_text(encoding="utf-8"), "Input not packaged"
    build = (module / "build.gradle.kts").read_text(encoding="utf-8")
    assert set(re.findall(r'project\s*\(\s*"([^"]+)"', build)) == {":runtime", ":accessibility"}, "Input dependency boundary"
    required = {module / "api/TextInput.kt", module / "execution/InputExecution.kt"}
    sources = {p for p in module.rglob("*.kt") if not test_source(p.relative_to(root).as_posix()) and "build" not in p.relative_to(module).parts}
    assert required <= sources, "Missing input contract"
    for path in sources:
        assert path.relative_to(module).parts[0] in {"api", "execution"}, "Unexpected input source ownership"
        source = code_without_comments(path.read_text(encoding="utf-8"))
        execution_public_symbols(path.relative_to(root).as_posix(), source)
        for imp in re.findall(r"^\s*import\s+(com\.freedom\.[\w.*]+)", source, re.M):
            assert imp.startswith(("com.freedom.input.", "com.freedom.runtime.api.", "com.freedom.accessibility.api.")), f"Input dependency bypass: {imp}"
        assert not re.search(r"\b(?:GestureIntentRequest|dispatchGesture|AccessibilityAccess|AccessibilityClient|ClipboardManager|RuntimeBusiness)\b", source), "Input must not send or control business"
    query = code_without_comments((root / ACC_QUERY).read_text(encoding="utf-8"))
    assert query.count("node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)") == 1, "Unique authorized editor platform write missing"
    assert (module / "test/TextInputTest.kt").is_file(), "Missing input contract protection"


def message_boundary(root):
    module = root / "message"
    assert '":message"' in (root / "settings.gradle.kts").read_text(encoding="utf-8"), "Message module not registered"
    assert "implementation project(':message')" in (root / "app/build.gradle").read_text(encoding="utf-8"), "Message module not packaged"
    build = (module / "build.gradle.kts").read_text(encoding="utf-8")
    assert set(re.findall(r'project\s*\(\s*"([^"]+)"', build)) == {":runtime", ":accessibility", ":ocr"}, "Message dependency boundary"
    required = {module / "api/MessageParser.kt", module / "momo/MomoMessages.kt", module / "momo/MessageVisualOcr.kt", module / "separation/ContentSeparation.kt"}
    sources = {p for p in module.rglob("*.kt") if not test_source(p.relative_to(root).as_posix()) and "build" not in p.relative_to(module).parts}
    assert required <= sources, "Missing message parser contract"
    for path in sources:
        relative = path.relative_to(module).as_posix()
        assert path.relative_to(module).parts[0] in {"api", "momo", "separation"}, "Unexpected message source ownership"
        source = code_without_comments(path.read_text(encoding="utf-8"))
        execution_public_symbols(path.relative_to(root).as_posix(), source)
        visual = relative in {"api/MessageParser.kt", "momo/MessageVisualOcr.kt"}
        for imp in re.findall(r"^\s*import\s+(com\.freedom\.[\w.*]+)", source, re.M):
            assert imp.startswith(("com.freedom.message.", "com.freedom.runtime.api.", "com.freedom.accessibility.api.")) or (
                (visual and imp in {"com.freedom.ocr.OcrRecognition", "com.freedom.ocr.OcrLineResult"}) or
                (relative == "separation/ContentSeparation.kt" and imp in {"com.freedom.ocr.OcrLineResult", "com.freedom.ocr.ContentSemantics"})), f"Message reverse dependency: {imp}"
        if not visual:
            assert not re.search(r"\b(?:PublicRuntime|CaptureRuntime|EditorRuntime|RuntimeControl|PageAccess|PageEvidence|OperationAuthorization|OcrManager|OcrRecognition|OcrManagement)\b", source), "Native parser must remain detached"
        if relative.startswith("separation/"):
            assert not re.search(r"\b(?:Bitmap|PageSnapshot|NodeSnapshot|SystemClock|capturePage|recognize)\b", source), "Separation must consume detached evidence only"
        assert not re.search(r"\b(?:RuntimeBusiness|AccessibilityAccess|AccessibilityClient|operateEditor|submitAction|authorizeChild|completeChild|requestAdmission|GestureIntentRequest|dispatchGesture|ClipboardManager|SharedPreferences|Thread|ExecutorService|Log)\b", source), "Message parser must remain read-only"
        assert not re.search(r"\bOcrManager\s*\(", source), "Message cannot create a second OCR manager"
    assert (module / "test/MessageParserTest.kt").is_file(), "Missing message contract protection"


def ai_boundary(root):
    module = root / "ai"
    assert '":ai"' in (root / "settings.gradle.kts").read_text(encoding="utf-8"), "AI module not registered"
    assert "implementation project(':ai')" in (root / "app/build.gradle").read_text(encoding="utf-8"), "AI module not packaged"
    build = (module / "build.gradle.kts").read_text(encoding="utf-8")
    assert not re.search(r"\bproject\s*\(", build), "AI must not depend on project modules"
    required = {"api/AiModels.kt", "api/AiModelSystem.kt", "config/AiSettingsStore.kt",
                "generation/AiProtocol.kt", "generation/AiHttp.kt"}
    sources = {p for p in module.rglob("*.kt") if not test_source(p.relative_to(root).as_posix()) and "build" not in p.relative_to(module).parts}
    assert required <= {p.relative_to(module).as_posix() for p in sources}, "Missing AI boundary"
    for path in sources:
        relative = path.relative_to(module).as_posix()
        assert path.relative_to(module).parts[0] in {"api", "config", "generation"}, "Unexpected AI ownership"
        source = code_without_comments(path.read_text(encoding="utf-8"))
        for imp in re.findall(r"^\s*import\s+(com\.freedom\.[\w.*]+)", source, re.M):
            assert imp.startswith("com.freedom.ai."), f"AI reverse dependency: {imp}"
        assert not re.search(r"\b(?:AccessibilityService|AccessibilityNodeInfo|AccessibilityAccess|PublicRuntime|OperationAuthorization|GestureIntentRequest|dispatchGesture|operateEditor|MessageParser|OcrManager|OcrRecognition|OcrManagement|ClipboardManager|SharedPreferences|Log)\b", source), "AI must not read pages, control actions or own business state"
        if relative != "generation/AiHttp.kt":
            assert not re.search(r"\b(?:openConnection|HttpsURLConnection)\b", source), "AI network entry bypass"
    assert (module / "test/AiModelSystemTest.kt").is_file(), "Missing AI contract protection"
    for path in (root / "app/src/main").rglob("*.kt"):
        name = path.relative_to(root).as_posix()
        source = code_without_comments(path.read_text(encoding="utf-8"))
        assert not re.search(r"import\s+com\.freedom\.ai\.(?:config|generation)\.", source), "App bypasses AI public boundary"
        if name != RUNTIME_HOST:
            assert not re.search(r"\bAiModelSystem\s*\(", source), "Duplicate AI process owner"

def conversation_boundary(root):
    module = root / "conversation"
    assert '":conversation"' in (root / "settings.gradle.kts").read_text(encoding="utf-8"), "Conversation module not registered"
    assert "implementation project(':conversation')" in (root / "app/build.gradle").read_text(encoding="utf-8"), "Conversation module not packaged"
    build = (module / "build.gradle.kts").read_text(encoding="utf-8")
    assert not re.search(r"\bproject\s*\(", build), "Conversation reverse dependency"
    required = {"api/ConversationModels.kt", "api/ConversationData.kt",
                "storage/ConversationState.kt", "storage/EncryptedConversationStorage.kt"}
    sources = {p for p in module.rglob("*.kt") if not test_source(p.relative_to(root).as_posix()) and "build" not in p.relative_to(module).parts}
    assert required <= {p.relative_to(module).as_posix() for p in sources}, "Missing conversation contract"
    for path in sources:
        assert path.relative_to(module).parts[0] in {"api", "storage"}, "Unexpected conversation ownership"
        source = code_without_comments(path.read_text(encoding="utf-8"))
        for imp in re.findall(r"^\s*import\s+(com\.freedom\.[\w.*]+)", source, re.M):
            assert imp.startswith("com.freedom.conversation."), f"Conversation reverse dependency: {imp}"
        assert not re.search(r"\b(?:AccessibilityService|AccessibilityNodeInfo|PublicRuntime|OperationAuthorization|GestureIntentRequest|dispatchGesture|operateEditor|MessageParser|OcrManager|OcrRecognition|OcrManagement|AiModelSystem|HttpsURLConnection|openConnection|SharedPreferences|ExecutorService|Log)\b", source), "Conversation must remain a passive data owner"
        if path.relative_to(module).as_posix() != "storage/EncryptedConversationStorage.kt":
            assert not re.search(r"\b(?:AtomicFile|FileOutputStream|KeyStore|KeyGenerator)\b", source), "Conversation storage bypass"
    assert (module / "test/ConversationDataTest.kt").is_file(), "Missing conversation data protection"
    for path in (root / "app/src/main").rglob("*.kt"):
        name = path.relative_to(root).as_posix()
        source = code_without_comments(path.read_text(encoding="utf-8"))
        assert not re.search(r"import\s+com\.freedom\.conversation\.storage\.", source), "App bypasses conversation entry"
        if name != RUNTIME_HOST:
            assert not re.search(r"\bConversationData\s*\(", source), "Duplicate conversation process owner"


def transaction_boundary(root):
    module = root / "transactions"
    assert '":transactions"' in (root / "settings.gradle.kts").read_text(encoding="utf-8")
    assert "implementation project(':transactions')" in (root / "app/build.gradle").read_text(encoding="utf-8")
    build = (module / "build.gradle.kts").read_text(encoding="utf-8")
    assert set(re.findall(r'project\s*\(\s*"([^"]+)"', build)) == {
        ":runtime", ":accessibility", ":gesture", ":input", ":message", ":ai", ":conversation", ":ocr", ":reading"
    }, "Public transaction dependency boundary"
    sources = {p for p in module.rglob("*.kt") if not test_source(p.relative_to(root).as_posix()) and "build" not in p.relative_to(module).parts}
    assert {module / name for name in (
        "message/MessageTransaction.kt", "message/MomoComposer.kt", "navigation/Navigation.kt", "page/MessageInbox.kt", "page/PageTree.kt",
        "action/TransactionAction.kt",
        "profile/ProfileTransaction.kt", "conversation/ConversationTransaction.kt",
        "dynamic/DynamicContent.kt", "dynamic/DynamicReadingPage.kt", "dynamic/DynamicReadingTransaction.kt",
        "dynamic/DynamicText.kt", "dynamic/PersonalDynamicTransaction.kt"
    )} <= sources, "Missing public transaction implementation"
    assert not (module / "navigation/MessageInbox.kt").exists(), "Retired navigation inbox path"
    for path in sources:
        ownership = path.relative_to(module).parts[0]
        assert ownership in {"message", "navigation", "profile", "conversation", "dynamic", "action", "page"}, "Unexpected transaction ownership"
        if ownership == "action":
            assert path == module / "action/TransactionAction.kt", "Unapproved transaction action file"
        if ownership == "page":
            assert path in {module / "page/PageTree.kt", module / "page/MessageInbox.kt"}, "Unapproved transaction page file"
        source = code_without_comments(path.read_text(encoding="utf-8"))
        assert not re.search(r"\bReturnSource\b|\bcom\.freedom\.transactions\.navigation\.(?:PageTree|Entry|MOMO|valid|contains|isLocalTreeLimitation|messageInboxWorkspace)\b", source), "Retired navigation page API"
        if path != module / "page/PageTree.kt":
            assert not re.search(r"\bclass\s+PageTree\b", source), "Duplicate shared page tree"
        if ownership == "navigation":
            assert not re.search(r"\b(?:chatBackControl|profileBackControl)\b|\bfun\s+backControl\s*\(", source), "Navigation must not own dedicated return locators"
        if ownership == "page":
            assert all(imp.startswith("com.freedom.accessibility.api.") or imp == "com.freedom.runtime.api.PageSnapshot"
                for imp in re.findall(r"^\s*import\s+(com\.freedom\.[\w.*]+)", source, re.M)), "Shared page dependency bypass"
            assert not re.search(r"\b(?:PublicRuntime|OperationAuthorization|submitAction|refreshPage|currentPage|requestPage|PageDemand|observePage|RuntimeTransaction|GestureIntentRequest)\b", source), "Shared page must remain detached evidence"
        for imp in re.findall(r"^\s*import\s+(com\.freedom\.[\w.*]+)", source, re.M):
            assert imp.startswith(("com.freedom.transactions.", "com.freedom.runtime.api.",
                "com.freedom.accessibility.api.", "com.freedom.gesture.api.", "com.freedom.core.accessibility.api.",
                "com.freedom.core.accessibility.gesture.", "com.freedom.input.api.", "com.freedom.message.api.",
                "com.freedom.ai.api.", "com.freedom.conversation.api.")) or imp == "com.freedom.ocr.OcrRecognition" or (ownership == "dynamic" and imp.startswith("com.freedom.reading.")) or (path == module / "dynamic/DynamicText.kt" and imp in {"com.freedom.ocr.OcrPluginException", "com.freedom.ocr.ContentSemantics"}), \
                f"Transaction implementation dependency: {imp}"
        assert not re.search(r"\b(?:RuntimeBusiness|requestAdmission|AccessibilityAccess|AccessibilityClient|operateEditor|dispatchGesture|AndroidGestureSystem|GestureEngine|AtomicFile|SharedPreferences|openConnection|ExecutorService|ScheduledExecutorService)\b", source), "Public message child must not own admission, platform actions, storage or scheduling"
        if path == module / "dynamic/DynamicText.kt":
            assert not re.search(r"\b(?:PublicRuntime|EditorRuntime|RuntimeControl|submitAction|authorizeChild|OcrManagement|OcrManager)\b", source), "Dynamic OCR must remain read-only"
            assert all(imp == "android.os.SystemClock" for imp in re.findall(r"^\s*import\s+(android\.[^\n]+)", source, re.M)), "Dynamic OCR platform bypass"
        else:
            assert not re.search(r"\bcapturePage\b", source), "Only dynamic text adapter may read OCR crops"
        if path.relative_to(module).as_posix() not in {"conversation/ConversationTransaction.kt", "profile/ProfileTransaction.kt", "dynamic/PersonalDynamicTransaction.kt"}:
            assert not re.search(r"\bauthorizeChild\b", source), "Only the direct parent may authorize these children"
        if ownership in {"profile", "conversation", "message", "navigation"}:
            assert not re.search(r"\bsubmitAction\b", source), "Transaction must reuse the shared action consumer"
        if ownership in {"message", "action"}:
            assert not re.search(r"\bcom\.freedom\.transactions\.navigation\b|\bNavigation\b", source), "Non-navigation action consumer must not depend on navigation"
        if ownership == "action":
            assert all(imp.startswith(("com.freedom.accessibility.api.", "com.freedom.core.accessibility.api.",
                "com.freedom.core.accessibility.gesture.", "com.freedom.gesture.api.", "com.freedom.runtime.api."))
                for imp in re.findall(r"^\s*import\s+(com\.freedom\.[\w.*]+)", source, re.M)), "Action consumer dependency bypass"
        else:
            assert not re.search(r"\bclass\s+(?:TransactionAction|ActionStep)\b", source), "Duplicate action consumer or checkpoint"
        assert not re.search(r"\b(?:TextInput|AiModelSystem|ConversationData|OcrManager|OcrRecognition|OcrManagement)\s*\(", source), "Public child must consume existing shared owners"
    assert (module / "test/MessageTransactionTest.kt").is_file(), "Missing shared message transaction protection"
    assert (module / "test/PublicTransactionTest.kt").is_file(), "Missing public navigation/profile protection"
    assert (module / "test/DynamicReadingTest.kt").is_file(), "Missing shared dynamic reading protection"
    for name in ("feed.tsv", "detail-empty.tsv", "detail-few.tsv", "detail-many.tsv", "detail-text.tsv", "detail-scrolled.tsv", "detail-bottom.tsv", "image-empty.tsv", "image-rich.tsv", "image-comments.tsv", "video.tsv"):
        assert (module / "test/fixtures" / name).is_file(), f"Missing shared dynamic sample: {name}"


def private_messages_boundary(root):
    module = root / "business/private-messages"
    settings = (root / "settings.gradle.kts").read_text(encoding="utf-8")
    app = (root / "app/build.gradle").read_text(encoding="utf-8")
    host = root / RUNTIME_HOST
    marker = "com.freedom.business.privatemessages"
    app_sources = list((root / "app/src/main").rglob("*.kt"))
    references = [path for path in app_sources
                  if marker in code_without_comments(path.read_text(encoding="utf-8")) or
                  re.search(r"\b(?:PrivateMessagesBusiness|createPrivateMessagesBusiness)\b", code_without_comments(path.read_text(encoding="utf-8")))]
    if not module.exists():
        assert '":private-messages"' not in settings and "project(':private-messages')" not in app, "Private messages removal leaves build registration"
        assert not references, "Private messages removal leaves production references"
        return
    if host.exists():
        assert references == [host], "Private messages registration must belong to the process host alone"
        code = code_without_comments(host.read_text(encoding="utf-8"))
        assert len(re.findall(r"\bcreatePrivateMessagesBusiness\s*\(", code)) == 1, "Private messages must have one process registration"
        assert re.search(r"runtimeImpl\.register\(\s*createPrivateMessagesBusiness\s*\(", code), "Private messages not registered"
    assert '":private-messages"' in settings and 'file("business/private-messages")' in settings, "Private messages module not registered"
    assert "implementation project(':private-messages')" in app, "Private messages not packaged"
    build = (module / "build.gradle.kts").read_text(encoding="utf-8")
    assert set(re.findall(r'project\s*\(\s*"([^"]+)"', build)) == {":runtime", ":accessibility", ":gesture", ":transactions", ":conversation"}, "Private messages dependency boundary"
    required = {module / "main/Inbox.kt", module / "main/PrivateMessagesBusiness.kt"}
    sources = {p for p in module.rglob("*.kt") if not test_source(p.relative_to(root).as_posix()) and "build" not in p.relative_to(module).parts}
    assert required <= sources, "Missing private messages business"
    for path in sources:
        assert path.relative_to(module).parts[0] == "main", "Private messages source ownership"
        code = code_without_comments(path.read_text(encoding="utf-8"))
        for imp in re.findall(r"^\s*import\s+(com\.freedom\.[\w.*]+)", code, re.M):
            assert imp.startswith(("com.freedom.business.privatemessages.", "com.freedom.runtime.api.",
                "com.freedom.accessibility.api.", "com.freedom.gesture.api.",
                "com.freedom.core.accessibility.api.", "com.freedom.core.accessibility.gesture.",
                "com.freedom.conversation.api.", "com.freedom.transactions.conversation.",
                "com.freedom.transactions.message.")) or imp == "com.freedom.transactions.page.messageInboxWorkspace", f"Private messages implementation dependency: {imp}"
        assert not re.search(r"\b(?:AccessibilityAccess|AccessibilityClient|GestureEngine|AndroidGestureSystem|operateEditor|capturePage|SharedPreferences|AtomicFile|ExecutorService|ScheduledExecutorService)\b", code), "Private messages cannot own platform, storage or scheduler"
    assert (module / "test/PrivateMessagesBusinessTest.kt").is_file(), "Missing B01 list protection"
    for other in ("accessibility", "gesture", "runtime", "transactions", "message", "input", "ai", "conversation", "ocr", "observation"):
        for path in (root / other).rglob("*.kt"):
            if "build" in path.relative_to(root / other).parts or test_source(path.relative_to(root).as_posix()):
                continue
            assert "com.freedom.business.privatemessages" not in code_without_comments(path.read_text(encoding="utf-8")), f"Reverse private messages dependency: {path}"


def reading_boundary(root):
    module = root / "reading"
    assert '":reading"' in (root / "settings.gradle.kts").read_text(encoding="utf-8"), "Reading module not registered"
    build = (module / "build.gradle.kts").read_text(encoding="utf-8")
    assert 'id("org.jetbrains.kotlin.jvm")' in build, "Reading must remain a pure JVM module"
    assert not re.search(r"\bproject\s*\(", build), "Reading must not depend on project modules"
    required = module / "algorithm/ReadingPolicy.kt"
    assert required.is_file(), "Missing public reading algorithm"
    assert (module / "test/ReadingPolicyTest.kt").is_file(), "Missing B03 reading protection"
    for path in module.rglob("*.kt"):
        relative = path.relative_to(module)
        if "build" in relative.parts or test_source(path.relative_to(root).as_posix()):
            continue
        assert relative.parts[0] == "algorithm", "Reading source ownership"
        code = code_without_comments(path.read_text(encoding="utf-8"))
        for imported in re.findall(r"^\s*import\s+([^\n]+)", code, re.M):
            assert imported.startswith(("kotlin.", "com.freedom.reading.")), f"Reading external dependency: {imported}"
        assert not re.search(r"\b(?:android\.|androidx\.|java\.(?:io|net|nio|util\.concurrent)\.|com\.freedom\.(?!reading(?:\.|\b)))", code), "Reading platform or reverse dependency"


def independent_capability_boundary(root, paths):
    """Check actual cross-module consumers of process-owned capabilities."""
    message_child = "transactions/message/MessageTransaction.kt"
    ai_ui = {
        "app/src/main/java/com/freedom/ui/aimodel/AiModelPage.kt",
        "app/src/main/java/com/freedom/ui/personalization/PersonalizationPage.kt",
    }
    ocr_ui = {
        "app/src/main/java/com/freedom/ui/UiHost.kt",
        "app/src/main/java/com/freedom/ui/ocr/OcrPreviewScreens.kt",
    }
    observation_hosts = {RUNTIME_HOST, "app/src/main/java/com/freedom/MainActivity.kt"}
    for path in paths:
        file = root / path
        if Path(path).suffix not in {".kt", ".java"} or test_source(path) or not file.is_file():
            continue
        source = code_without_comments(file.read_text(encoding="utf-8"))
        contracts = {
            "ai/api/AiModelSystem.kt": {
                "AiReplyGenerator": {"generate"},
                "AiConfiguration": {"settings", "saveModel", "savePersonalization"},
            },
            "conversation/api/ConversationData.kt": {
                "ConversationVisits": {"pendingVisits", "rememberVisit", "bindVisit", "clearVisit",
                    "lookupContactId", "rememberIdentity"},
                "VisitRounds : ConversationVisits": {"roundCheckpoint", "commitRound"},
                "ConversationReplies": {"reconcileLatest", "enqueue", "hasPendingReply", "draftBasis", "task", "unknownTasks", "claim",
                    "resumeKnownFailure", "prepare", "rejectGeneration", "recordInputProgress", "reserveDispatch", "confirm",
                    "unresolvedDispatch", "confirmNotDispatched", "failBeforeDispatch"},
                "PrivateReplyFollowUps": {"privateReplyProgress", "armPrivateFollowUps", "withdrawPrivateFollowUps",
                    "reservePrivateImage", "releasePrivateImage", "completePrivateFollowUp"},
            },
            "ocr/src/main/java/com/freedom/ocr/OcrManager.kt": {
                "OcrRecognition": {"recognize"},
                "OcrManagement : OcrRecognition": {"cancelRequest", "preflight", "installedPluginVersionCode",
                    "canUninstallPlugin", "connectionStatus", "observeConnectionChanges"},
            },
        }
        for contract, methods in contracts.get(path, {}).items():
            match = re.search(r"\binterface\s+" + re.escape(contract) + r"\s*\{([\s\S]*?)^\}", source, re.M)
            assert match is not None, f"Missing independent capability: {contract}"
            actual = set(re.findall(r"\bfun\s+(?:<[^>]+>\s*)?(\w+)\s*\(", match.group(1)))
            assert actual == methods, f"Independent capability expansion: {contract}: {actual ^ methods}"
        if path.startswith(("ai/config/", "ai/generation/", "conversation/storage/", "observation/logging/",
                            "observation/storage/", "observation/incident/", "observation/export/")):
            execution_public_symbols(path, source)
        hidden = {
            "ocr/src/main/java/com/freedom/ocr/OcrPluginHost.kt": ("OcrPluginHost", "BoundOcrPlugin"),
            "observation/api/Observation.kt": ("ObservationStats", "ObservationExitState", "ObservationRecovery"),
            "observation/event/ObservationEvent.kt": ("ObservationEvent",),
        }
        for symbol in hidden.get(path, ()):
            assert re.search(r"^internal\s+(?:data\s+|enum\s+)?class\s+" + symbol + r"\b", source, re.M), f"Internal implementation exposed: {symbol}"
        constructors = {
            "ai/api/AiModelSystem.kt": "AiModelSystem",
            "conversation/api/ConversationData.kt": "ConversationData",
            "observation/api/Observation.kt": "Observation",
        }
        if path in constructors:
            assert re.search(r"\bclass\s+" + constructors[path] + r"\s+internal\s+constructor\b", source), f"Owner constructor exposed: {path}"
            assert not re.search(r"^\s*(?:(?:public|protected)\s+)?constructor\s*\(", source, re.M), f"Public alternate owner constructor: {path}"
        if not path.startswith("ai/"):
            if path != RUNTIME_HOST:
                assert not re.search(r"\bAiModelSystem\b", source), f"AI owner bypass: {path}"
            if path not in ai_ui | {RUNTIME_HOST}:
                assert not re.search(r"\bAiConfiguration\b", source), f"AI configuration bypass: {path}"
            if path not in {message_child, RUNTIME_HOST}:
                assert not re.search(r"\bAiReplyGenerator\b", source), f"AI generation bypass: {path}"
            assert not re.search(r"com\.freedom\.ai\.(?:config|generation)\.", source), f"AI internal implementation bypass: {path}"
        if not path.startswith("conversation/"):
            if path != RUNTIME_HOST:
                assert not re.search(r"\bConversationData\b", source), f"Conversation owner bypass: {path}"
            if path not in {message_child, RUNTIME_HOST}:
                assert not re.search(r"\bConversationReplies\b", source), f"Reply data capability bypass: {path}"
            if path != RUNTIME_HOST and not path.startswith("business/"):
                assert not re.search(r"\bConversationVisits\b", source), f"Visit data capability bypass: {path}"
            if path not in {RUNTIME_HOST, "transactions/conversation/ConversationTransaction.kt"}:
                assert not re.search(r"\bPrivateReplyFollowUps\b", source), f"Private follow-up data capability bypass: {path}"
            if path != "transactions/conversation/ConversationTransaction.kt":
                assert not re.search(r"\bwithdrawPrivateFollowUps\b", source), f"Private follow-up withdrawal bypass: {path}"
            if path not in {RUNTIME_HOST, "business/received-greetings/main/ReceivedGreetingsBusiness.kt"}:
                assert not re.search(r"\b(?:VisitRounds|VisitRoundCheckpoint)\b", source), f"Round data capability bypass: {path}"
            assert not re.search(r"com\.freedom\.conversation\.storage\.", source), f"Conversation storage bypass: {path}"
        if not path.startswith("ocr/"):
            if path == RUNTIME_HOST:
                # The process host may trigger preparation, not own its worker or synchronous handshake.
                remaining = re.sub(r"(?m)^\s*internal fun prepareOcrAtStartup\(activity: Activity\) = ocrOwner\.startBackgroundPreflight\(activity\)\s*$", "", source)
                assert not re.search(r"\b(?:startBackgroundPreflight|preflight)\s*\(|Freedom-OCR-Background-Preflight", remaining), "OCR preparation belongs to OCR owner"
            else:
                assert not re.search(r"\bstartBackgroundPreflight\b", source), f"OCR startup ownership bypass: {path}"
                assert not re.search(r"\bOcrManager\b", source), f"OCR owner bypass: {path}"
                if path != "app/src/main/java/com/freedom/MainActivity.kt":
                    assert not re.search(r"\b(?:activateStartupPlugin|prepareOcrAtStartup)\b", source), f"OCR startup ownership bypass: {path}"
            # Detached-image recognition is public; owner/management/internals remain isolated.
            if path not in ocr_ui | {RUNTIME_HOST}:
                assert not re.search(r"\b(?:OcrManagement|OcrPluginInstaller)\b", source), f"OCR management capability bypass: {path}"
            assert not re.search(r"\b(?:OcrPluginHost|BoundOcrPlugin)\b", source), f"OCR internal implementation bypass: {path}"
        if not path.startswith("observation/"):
            assert not re.search(r"\bObservation\s*\(", source), f"Duplicate observation owner: {path}"
            if path not in observation_hosts:
                assert not re.search(r"\bObservation\s*(?:[.(]|::)|(?:\b(?:as|is)\s+|:\s*)Observation\b|com\.freedom\.observation\.", source), f"Observation host bypass: {path}"
            if path in observation_hosts:
                assert not re.search(r"\bobservation\s*\??\.\s*close\s*\(", source), f"Observation process lifetime bypass: {path}"
            assert not re.search(r"\b(?:ObservationPipeline|ObservationStore|ObservationExporter|ObservationEvent)\b", source), f"Observation internal implementation bypass: {path}"


def dynamic_browsing_boundary(root):
    module = root / "business/dynamic-browsing"
    settings = (root / "settings.gradle.kts").read_text(encoding="utf-8")
    app_build = root / "app/build.gradle"
    app = app_build.read_text(encoding="utf-8") if app_build.is_file() else ""
    host = root / RUNTIME_HOST
    references = [p for p in (root / "app/src/main").rglob("*.kt")
                  if re.search(r"\b(?:DynamicBrowsingBusiness|createDynamicBrowsingBusiness)\b|com\.freedom\.business\.dynamicbrowsing\.",
                               code_without_comments(p.read_text(encoding="utf-8")))]
    if not module.exists():
        assert '":dynamic-browsing"' not in settings and "project(':dynamic-browsing')" not in app, "Dynamic browsing removal leaves build registration"
        assert not references, "Dynamic browsing removal leaves production references"
        return
    assert '":dynamic-browsing"' in settings and 'file("business/dynamic-browsing")' in settings, "Dynamic browsing module not registered"
    assert "implementation project(':dynamic-browsing')" in app, "Dynamic browsing not packaged"
    assert references == [host], "Dynamic browsing registration must belong to process host alone"
    host_code = code_without_comments(host.read_text(encoding="utf-8"))
    assert len(re.findall(r"\bcreateDynamicBrowsingBusiness\s*\(", host_code)) == 1, "Dynamic browsing must have one process registration"
    assert re.search(r"runtimeImpl\.register\(\s*createDynamicBrowsingBusiness\(runtimeImpl,\s*runtimeImpl,\s*ocrOwner\)\s*\)", host_code), "Dynamic browsing not registered with existing capabilities"
    build = (module / "build.gradle.kts").read_text(encoding="utf-8")
    assert set(re.findall(r'project\s*\(\s*"([^"]+)"', build)) == {":runtime", ":accessibility", ":gesture", ":transactions", ":ocr", ":reading"}, "Dynamic browsing dependency boundary"
    required = {module / "main" / name for name in ("DynamicFeed.kt", "DynamicBrowsingBusiness.kt")}
    sources = {p for p in module.rglob("*.kt") if not test_source(p.relative_to(root).as_posix()) and "build" not in p.relative_to(module).parts}
    assert required == sources, "Dynamic browsing must own only list implementation"
    for path in sources:
        assert path.relative_to(module).parts[0] == "main", "Dynamic browsing source ownership"
        code = code_without_comments(path.read_text(encoding="utf-8"))
        for imp in re.findall(r"^\s*import\s+(com\.freedom\.[\w.*]+)", code, re.M):
            assert imp.startswith(("com.freedom.business.dynamicbrowsing.", "com.freedom.runtime.api.",
                "com.freedom.accessibility.api.", "com.freedom.gesture.api.",
                "com.freedom.core.accessibility.api.", "com.freedom.core.accessibility.gesture.",
                )) or imp in {
                    "com.freedom.transactions.dynamic.dynamicContentRegions", "com.freedom.transactions.dynamic.dynamicObstacles",
                    "com.freedom.transactions.dynamic.intersect", "com.freedom.transactions.dynamic.subtract",
                    "com.freedom.transactions.dynamic.valid", "com.freedom.transactions.dynamic.DynamicDetailTransaction",
                    "com.freedom.transactions.dynamic.createDynamicDetailTransaction",
                    "com.freedom.reading.ReadingPolicy", "com.freedom.reading.ListReadingAction", "com.freedom.reading.ListReadingPlan",
                    "com.freedom.transactions.navigation.createComponentReturn"
                } or imp in {"com.freedom.ocr.OcrRecognition", "com.freedom.ocr.OcrPluginException"}, f"Dynamic browsing implementation dependency: {imp}"
        assert not re.search(r"\b(?:AccessibilityAccess|AccessibilityClient|GestureEngine|AndroidGestureSystem|operateEditor|SharedPreferences|AtomicFile|ExecutorService|ScheduledExecutorService)\b", code), "Dynamic browsing cannot own platform, storage or scheduler"
        if path.name == "DynamicBrowsingBusiness.kt":
            code = re.sub(r"^import com\.freedom\.(?:runtime\.api\.CaptureRuntime|ocr\.OcrRecognition)\s*$", "", code, flags=re.M)
            code = re.sub(r"^fun createDynamicBrowsingBusiness\(\s*runtime: PublicRuntime,\s*capture: CaptureRuntime,\s*ocr: OcrRecognition\s*\): RuntimeBusiness = DynamicBrowsingBusiness\(runtime\)\s*\{\s*source, locate ->\s*createDynamicDetailTransaction\(runtime, capture, ocr, source, locate\)\s*\}", "", code, flags=re.M)
        assert not re.search(r"^\s*import\s+android\.|\b(?:CaptureRuntime|capturePage)\b", code, re.M), "Only dynamic text adapter may capture page crops"
    assert (module / "test/DynamicFeedTest.kt").is_file(), "Missing B03 dynamic list protection"
    for name in ("mixed-ad.tsv", "mixed-room.tsv"):
        assert (module / "test/fixtures" / name).is_file(), f"Missing anonymized feed sample: {name}"
    for other in ("accessibility", "gesture", "runtime", "transactions", "message", "input", "ai", "conversation", "ocr", "observation", "reading", "business/private-messages"):
        for path in (root / other).rglob("*.kt"):
            if "build" in path.relative_to(root / other).parts or test_source(path.relative_to(root).as_posix()):
                continue
            assert "com.freedom.business.dynamicbrowsing" not in code_without_comments(path.read_text(encoding="utf-8")), f"Reverse dynamic browsing dependency: {path}"


def received_greetings_boundary(root, paths):
    directory = "business/received-greetings"
    module = root / directory
    ui = "app/src/main/java/com/freedom/ui/home/HomePage.kt"
    marker = "com.freedom.business.receivedgreetings"
    for path in paths:
        file = root / path
        if file.suffix not in {".kt", ".java"} or test_source(path) or not file.is_file():
            continue
        code = code_without_comments(file.read_text(encoding="utf-8"))
        if not path.startswith(directory + "/"):
            assert not re.search(r"\b(?:GreetingList|GreetingRow|GreetingFacts|GreetingRound|ReceivedGreetingsBusiness)\b", code), f"Greeting implementation bypass: {path}"
            if path not in {ui, RUNTIME_HOST}:
                assert marker not in code and not re.search(r"\b(?:GreetingSetting|GreetingSettings|GreetingConfiguration|createReceivedGreetingsBusiness)\b", code), f"Greeting configuration bypass: {path}"
            elif not module.exists():
                assert marker not in code and not re.search(r"\b(?:GreetingSetting|GreetingSettings|GreetingConfiguration|createReceivedGreetingsBusiness)\b", code), "Greeting removal leaves production reference"
            elif path == ui:
                assert not re.search(r"\bcreateReceivedGreetingsBusiness\b", code), "UI must not create a main business"
            else:
                assert len(re.findall(r"\bcreateReceivedGreetingsBusiness\s*\(", code)) == 1, "Greeting registration must be unique"
                assert re.search(r"runtimeImpl\.register\(\s*createReceivedGreetingsBusiness\(runtimeImpl,\s*conversationData,\s*GreetingConfiguration\(this\),\s*::conversationTransaction\)\s*\)", code), "Greeting registration must reuse process capabilities"
    if not module.exists():
        return
    required = {"main/GreetingList.kt", "main/GreetingConfiguration.kt", "main/ReceivedGreetingsBusiness.kt"}
    sources = {p.relative_to(module).as_posix() for p in module.rglob("*.kt")
               if "build" not in p.relative_to(module).parts and not test_source(p.relative_to(root).as_posix())}
    assert sources == required, "Greeting module source ownership"
    for name in sources:
        code = code_without_comments((module / name).read_text(encoding="utf-8"))
        execution_public_symbols(directory + "/" + name, code)
        assert not re.search(r"\b(?:requestAdmission|completeChild|GestureEngine|AndroidGestureSystem|AccessibilityAccess|AccessibilityClient|operateEditor|capturePage|dispatchGesture|OcrRecognition|AiReplyGenerator|ConversationReplies|ExecutorService|ScheduledExecutorService|AtomicFile)\b", code), "Greetings cannot own shared capabilities"
        imports = re.findall(r"^\s*import\s+([^\n]+)", code, re.M)
        if name == "main/GreetingConfiguration.kt":
            assert not re.search(r"\b(?:RuntimeBusiness|PublicRuntime|submitAction|authorizeChild)\b", code), "Configuration cannot execute business"
            assert all(i in {"android.content.Context", "android.content.SharedPreferences"} for i in imports), "Greeting configuration dependency"
        elif name == "main/GreetingList.kt":
            assert not re.search(r"\b(?:RuntimeBusiness|PublicRuntime|submitAction|authorizeChild|SharedPreferences)\b", code), "Greeting parser cannot execute business"
            assert all(i.startswith(("com.freedom.accessibility.api.", "com.freedom.conversation.api.", "com.freedom.runtime.api.", "kotlin.")) for i in imports), "Greeting parser dependency"
        else:
            assert all(i.startswith(("com.freedom.accessibility.api.", "com.freedom.conversation.api.", "com.freedom.runtime.api.", "com.freedom.gesture.api.", "com.freedom.core.accessibility.api.", "com.freedom.core.accessibility.gesture.", "com.freedom.transactions.conversation.", "com.freedom.transactions.message.", "kotlin."))
                       or i in {"java.util.UUID", "com.freedom.transactions.navigation.createComponentReturn", "com.freedom.transactions.page.messageInboxWorkspace"} for i in imports), "Greeting main business dependency"
            assert not re.search(r"\b(?:SharedPreferences|PrivateMessagesBusiness|createPrivateMessagesBusiness)\b|com\.freedom\.business\.privatemessages\.", code), "Greeting main business must not own configuration storage or other business"
            assert re.search(r"^internal class ReceivedGreetingsBusiness\b", code, re.M) and re.search(r"^fun createReceivedGreetingsBusiness\([\s\S]*?\): RuntimeBusiness\s*=", code, re.M), "Greeting main business capability must remain internal"
    assert (module / "test/GreetingListTest.kt").is_file(), "Missing B02 protection"
    assert (module / "test/GreetingConfigurationTest.kt").is_file(), "Missing configuration protection"
    assert (module / "test/fixtures/greeting-list.tsv").is_file(), "Missing anonymized greeting sample"
    assert (module / "test/fixtures/greeting-history.tsv").is_file(), "Missing anonymized greeting history sample"


def nearby_browse_boundary(root):
    """Nearby entry remains physically independent and is registered only by the process host."""
    module = root / "business/nearby-browse"
    settings = (root / "settings.gradle.kts").read_text(encoding="utf-8")
    app = (root / "app/build.gradle").read_text(encoding="utf-8")
    host = root / RUNTIME_HOST
    outside = [path for path in root.rglob("*.kt")
               if "build" not in path.relative_to(root).parts and not test_source(path.relative_to(root).as_posix())
               and not path.is_relative_to(module)
               and re.search(r"\b(?:NearbyBrowseBusiness|createNearbyBrowseBusiness|NearbyPage)\b|com\.freedom\.business\.nearbybrowse\.",
                             code_without_comments(path.read_text(encoding="utf-8")))]
    if not module.exists():
        assert '":nearby-browse"' not in settings and "project(':nearby-browse')" not in app, "Nearby removal leaves build registration"
        assert not outside, "Nearby removal leaves production references"
        return
    assert outside == [host], "Nearby may be referenced only by the process host"
    host_code = code_without_comments(host.read_text(encoding="utf-8"))
    assert len(re.findall(r"\bcreateNearbyBrowseBusiness\s*\(", host_code)) == 1, "Nearby must have one process registration"
    assert re.search(r"runtimeImpl\.register\(\s*createNearbyBrowseBusiness\(runtimeImpl\)\s*\{", host_code), "Nearby not registered"
    required = {module / "main/NearbyPage.kt", module / "main/NearbyBrowseBusiness.kt"}
    sources = {p for p in module.rglob("*.kt") if not test_source(p.relative_to(root).as_posix()) and "build" not in p.relative_to(module).parts}
    assert required <= sources, "Missing nearby entry"
    for path in sources:
        assert path.relative_to(module).parts[0] == "main", "Nearby source ownership"
        source = code_without_comments(path.read_text(encoding="utf-8"))
        for imported in re.findall(r"^import\s+([\w.]+)", source, re.M):
            assert imported.startswith(("com.freedom.accessibility.api.", "com.freedom.runtime.api.",
                                        "com.freedom.business.nearbybrowse.")) or (path.name == "NearbyBrowseBusiness.kt" and (imported.startswith(("com.freedom.core.accessibility.gesture.", "com.freedom.gesture.api.")) or imported in {"com.freedom.core.accessibility.api.ScreenRect", "com.freedom.transactions.profile.ProfileVisitTransaction", "java.util.UUID", "kotlin.random.Random"})), f"Nearby dependency bypass: {path}: {imported}"
        if path.name == "NearbyPage.kt":
            assert not re.search(r"\b(?:PublicRuntime|OperationLease|submitAction|authorizeChild)\b", source), "Nearby page parser must remain read-only"
    assert (module / "test/NearbyPageTest.kt").is_file(), "Missing nearby admission protection"


def business_capability_boundary(root, paths):
    """Keep the host's construction-only role and hide business/transaction implementations."""
    pm = "business/private-messages/main/PrivateMessagesBusiness.kt"
    contracts = {
        "transactions/conversation/ConversationTransaction.kt": ("ConversationTransaction", "ConversationTransactionImpl"),
        "transactions/message/MessageTransaction.kt": ("MessageTransaction", "MessageTransactionImpl"),
    }
    for path in paths:
        file = root / path
        if Path(path).suffix not in {".kt", ".java"} or test_source(path) or not file.is_file():
            continue
        source = code_without_comments(file.read_text(encoding="utf-8"))
        if path.startswith(("transactions/", "business/private-messages/", "business/dynamic-browsing/")):
            execution_public_symbols(path, source)
        if path == "business/dynamic-browsing/main/DynamicBrowsingBusiness.kt":
            assert re.search(r"^internal class DynamicBrowsingBusiness\b", source, re.M), "Dynamic browsing implementation exposed"
            assert re.search(r"^fun createDynamicBrowsingBusiness\([\s\S]*?\): RuntimeBusiness\s*=", source, re.M), "Dynamic browsing entry must return runtime contract"
        if not path.startswith("business/dynamic-browsing/"):
            assert not re.search(r"\b(?:DynamicBrowsingBusiness|DynamicFeed|DynamicCard)\b", source), f"Dynamic browsing implementation bypass: {path}"
            if path != RUNTIME_HOST:
                assert not re.search(r"\bcreateDynamicBrowsingBusiness\b|com\.freedom\.business\.dynamicbrowsing\.", source), f"Dynamic browsing entry bypass: {path}"
        if not path.startswith("transactions/"):
            assert not re.search(r"\b(?:DynamicReadingTransaction|DynamicText|DynamicReadingPage|PersonalDynamicTransaction|PersonalFeed|ListActiveTime)\b", source), f"Shared dynamic implementation bypass: {path}"
        if not path.startswith("transactions/") and path not in {RUNTIME_HOST, "business/dynamic-browsing/main/DynamicBrowsingBusiness.kt"}:
            assert not re.search(r"\b(?:DynamicDetailTransaction|createDynamicDetailTransaction)\b", source), f"Shared dynamic capability bypass: {path}"
        if path == "transactions/profile/ProfileTransaction.kt":
            match = re.search(r"^interface ProfileVisitTransaction\s*:\s*RuntimeTransaction\s*\{([\s\S]*?)^\}", source, re.M)
            assert match is not None and set(re.findall(r"\bfun\s+(\w+)\s*\(", match.group(1))) == {"advance"}, "Profile visit capability expansion"
            assert re.search(r"^internal class ProfileTransaction\b", source, re.M), "Profile implementation exposed"
        elif not path.startswith("transactions/"):
            if path != RUNTIME_HOST:
                assert not re.search(r"\bcreateProfileVisitTransaction\b", source), f"Profile factory bypass: {path}"
            if path != "business/nearby-browse/main/NearbyBrowseBusiness.kt":
                assert not re.search(r"\bProfileVisitTransaction\b", source), f"Profile visit execution bypass: {path}"
        if path == "transactions/navigation/Navigation.kt":
            match = re.search(r"^interface ComponentReturn\s*\{([\s\S]*?)^\}", source, re.M)
            assert match is not None and set(re.findall(r"\bfun\s+(\w+)\s*\(", match.group(1))) == {"onActionResult", "returnTo"}, "Component return capability expansion"
            assert re.search(r"^internal class ComponentReturnImpl\b", source, re.M), "Component return implementation exposed"
        else:
            assert not re.search(r"\bComponentReturnImpl\b", source), f"Navigation implementation bypass: {path}"
            if path not in {"business/received-greetings/main/ReceivedGreetingsBusiness.kt",
                            "business/dynamic-browsing/main/DynamicBrowsingBusiness.kt"}:
                assert not re.search(r"\b(?:ComponentReturn|createComponentReturn)\b", source), f"Component return access bypass: {path}"
        if path not in {"transactions/page/MessageInbox.kt", "business/private-messages/main/Inbox.kt", "business/received-greetings/main/ReceivedGreetingsBusiness.kt"}:
            assert not re.search(r"\bmessageInboxWorkspace\b", source), f"Message inbox recognition bypass: {path}"
        if path == pm:
            assert re.search(r"^internal class PrivateMessagesBusiness\b", source, re.M), "Private messages implementation exposed"
            assert re.search(r"^fun createPrivateMessagesBusiness\([\s\S]*?\): RuntimeBusiness\s*=", source, re.M), "Private messages entry must return runtime contract"
        if path in contracts:
            contract, implementation = contracts[path]
            match = re.search(r"^interface " + contract + r"\s*:\s*RuntimeTransaction\s*\{([\s\S]*?)^\}", source, re.M)
            assert match is not None, f"Missing transaction execution contract: {contract}"
            assert set(re.findall(r"\bfun\s+(\w+)\s*\(", match.group(1))) == {"execute", "resultFor"}, f"Transaction capability expansion: {contract}"
            assert re.search(r"^internal class " + implementation + r"\b", source, re.M), f"Transaction implementation exposed: {implementation}"
        if not path.startswith("business/private-messages/"):
            assert not re.search(r"\bPrivateMessagesBusiness\b", source), f"Private messages implementation bypass: {path}"
            if path != RUNTIME_HOST:
                assert not re.search(r"\bcreatePrivateMessagesBusiness\b|com\.freedom\.business\.privatemessages\.", source), f"Private messages entry bypass: {path}"
        if not path.startswith("transactions/"):
            assert not re.search(r"\b(?:ConversationTransactionImpl|MessageTransactionImpl|ProfileTransaction|ReturnSource|retryHandoff)\b", source), f"Transaction implementation bypass: {path}"
            if path != RUNTIME_HOST:
                assert not re.search(r"\b(?:createConversationTransaction|createMessageTransaction|MessageTransaction|MessageTarget|ConversationProof|MessageFact|MessageResult|MessageOutcome)\b", source), f"Transaction construction or nested child bypass: {path}"
                if not path.startswith("business/"):
                    assert not re.search(r"com\.freedom\.transactions\.|\b(?:ConversationTransaction|ConversationEntry|ConversationResult|ConversationOutcome|MessageRequest|MessageMode)\b", source), f"Business transaction access bypass: {path}"
        if path == RUNTIME_HOST:
            assert not re.search(r"\b(?:ConversationTransaction|MessageTransaction)\s*\(", source), "Host directly constructs transaction implementation"
            assert not re.search(r"\.\s*(?:execute|resultFor|retryHandoff)\s*\(", source), "Host must not execute transactions"
            assert not re.search(r"^\s*(?:public\s+|internal\s+)?fun\s+(?:messageTransaction|conversationTransaction)\s*\(", source, re.M), "Host exposes transaction factory to UI"
        if path.startswith("app/src/main/java/com/freedom/ui/"):
            allowed = {
                "app/src/main/java/com/freedom/ui/home/HomePage.kt": {"runtime"},
                "app/src/main/java/com/freedom/ui/UiHost.kt": {"aiModel", "ocrManager"},
                "app/src/main/java/com/freedom/ui/floating/FloatingWindowService.kt": {"reportFloating", "floatingPresentation", "isRunningFromFloating", "stopFromFloating"},
            }.get(path, set())
            actual = set(re.findall(r"\bFreedomApplication\s*\)\s*\.\s*(\w+)", source))
            assert actual <= allowed, f"UI host capability bypass: {path}: {sorted(actual - allowed)}"
            assert not re.search(r"\b(?:runtimeImpl|aiOwner|ocrOwner|conversationData|messageTransaction|conversationTransaction)\b", source), f"UI host owner bypass: {path}"


# All current projects and their approved direct dependency scopes. The two business
# directories deliberately do not live at the repository root.
MODULE_DEPENDENCIES = {
    ":accessibility": (),
    ":gesture": (),
    ":observation": (),
    ":runtime": (":accessibility", ":gesture"),
    ":input": (":runtime", ":accessibility"),
    ":message": (":runtime", ":accessibility", ":ocr"),
    ":ai": (),
    ":conversation": (),
    ":transactions": (":runtime", ":accessibility", ":gesture", ":input", ":message", ":ai", ":conversation", ":ocr", ":reading"),
    ":private-messages": (":runtime", ":accessibility", ":gesture", ":transactions", ":conversation"),
    ":received-greetings": (":runtime", ":accessibility", ":conversation", ":gesture", ":transactions"),
    ":dynamic-browsing": (":runtime", ":accessibility", ":gesture", ":transactions", ":ocr", ":reading"),
    ":nearby-browse": (":runtime", ":accessibility", ":transactions", ":gesture"),
    ":reading": (),
    ":ocr-plugin-api": (),
    ":ocr-plugin": (":ocr-plugin-api",),
    ":ocr": (":ocr-plugin-api",),
    ":app": (":accessibility", ":observation", ":runtime", ":input", ":message", ":ai", ":conversation",
             ":transactions", ":private-messages", ":dynamic-browsing", ":received-greetings", ":nearby-browse", ":gesture", ":ocr"),
}
BUSINESS_DIRECTORIES = {
    ":private-messages": "business/private-messages",
    ":received-greetings": "business/received-greetings",
    ":dynamic-browsing": "business/dynamic-browsing",
    ":nearby-browse": "business/nearby-browse",
}


def module_graph_boundary(root, paths):
    """Reject unapproved modules, dependency edges, scope changes and loose production sources."""
    settings = code_without_comments((root / "settings.gradle.kts").read_text(encoding="utf-8"))
    include = re.findall(r"^[ \t]*include\s*\(([^()]*)\)[ \t]*$", settings, re.M)
    assert len(include) == len(re.findall(r"\binclude\s*\(", settings)), "Unsupported module registration"
    assert not re.search(r"\bincludeBuild\s*\(", settings), "Unapproved composite build"
    modules = []
    for group in include:
        names = re.findall(r"""["'](:[a-z0-9-]+)["']""", group)
        residue = re.sub(r"""["']:[a-z0-9-]+["']|[\s,]""", "", group)
        assert names and not residue, "Nonliteral module registration"
        modules.extend(names)
    assert len(modules) == len(set(modules)), "Duplicate module registration"
    assert set(modules) <= MODULE_DEPENDENCIES.keys(), "Unapproved project module"
    directories = {name: BUSINESS_DIRECTORIES.get(name, name[1:]) for name in MODULE_DEPENDENCIES}
    present = {name for name, directory in directories.items() if (root / directory).is_dir()}
    assert set(modules) == present, "Module directory/registration mismatch"
    mappings = re.findall(r"""project\s*\(\s*["'](:[a-z0-9-]+)["']\s*\)\s*\.projectDir\s*=\s*file\s*\(\s*["']([^"']+)["']\s*\)""", settings)
    assert len(mappings) == len(re.findall(r"\bprojectDir\b", settings)), "Unapproved project directory expression"
    assert len(mappings) == len(dict(mappings)), "Duplicate project directory mapping"
    assert dict(mappings) == {name: directory for name, directory in BUSINESS_DIRECTORIES.items() if name in present}, "Project directory ownership mismatch"
    builds = {"build.gradle.kts"}
    for name in sorted(present):
        relative = directories[name] + ("/build.gradle" if name == ":app" else "/build.gradle.kts")
        builds.add(relative)
        build = root / relative
        assert build.is_file(), f"Missing module build: {relative}"
        code = code_without_comments(build.read_text(encoding="utf-8"))
        edges = re.findall(r"""^[ \t]*(implementation|api)[ \t]*(?:\([ \t]*)?project[ \t]*\([ \t]*["'](:[a-z0-9-]+)["'][ \t]*\)[ \t]*\)?[ \t]*$""", code, re.M)
        assert len(edges) == len(re.findall(r"\bproject\s*\(", code)), f"Unsupported project dependency: {name}"
        assert len(edges) == len(set(edges)), f"Duplicate project dependency: {name}"
        approved = {("api" if name == ":ocr" else "implementation", dependency)
                    for dependency in MODULE_DEPENDENCIES[name] if dependency in present}
        assert set(edges) == approved, f"Unapproved project dependency/scope: {name}: {set(edges) ^ approved}"
    for path in paths:
        file = root / path
        if not file.is_file():
            continue
        if file.name in {"build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts"}:
            assert path in builds | {"settings.gradle.kts"}, f"Unapproved build file: {path}"
        if file.suffix not in {".kt", ".java", ".aidl"} or test_source(path):
            continue
        owners = [name for name in present if path.startswith(directories[name] + "/")]
        assert len(owners) == 1, f"Production source outside approved module: {path}"
        if file.suffix == ".kt" and owners[0] != ":app":
            execution_public_symbols(path, file.read_text(encoding="utf-8"))


def compile_boundary_probe(root):
    """Compile real forbidden calls after a successful normal compile; reject only expected diagnostics."""
    source = root / "business/private-messages/main/ArchitectureCompileProbe.kt"
    assert not source.exists(), "Compile probe would overwrite a source file"
    command = ["gradle", "--daemon", "--console=plain", "--no-build-cache", ":private-messages:compileDebugKotlin"]
    subprocess.run(command, cwd=root, check=True)
    try:
        source.write_text(
            "package com.freedom.business.privatemessages\n"
            "import com.freedom.core.accessibility.gesture.GestureGeometryPolicy\n"
            "import com.freedom.transactions.message.MessageTransactionImpl\n"
            "import com.freedom.runtime.api.PublicRuntime\n"
            "internal fun forbidden(runtime: PublicRuntime) {\n"
            "    runtime.start()\n"
            "    runtime.operateEditor()\n"
            "}\n", encoding="utf-8")
        rejected = subprocess.run(command, cwd=root, text=True, stdout=subprocess.PIPE,
                                  stderr=subprocess.STDOUT, check=False)
        print(rejected.stdout, flush=True)
        assert rejected.returncode != 0, "Forbidden code compiled successfully"
        diagnostics = [line for line in rejected.stdout.splitlines()
                       if "ArchitectureCompileProbe.kt" in line]
        for symbol in ("GestureGeometryPolicy", "MessageTransactionImpl"):
            assert any(symbol in line and "internal" in line.lower() for line in diagnostics), f"Missing internal visibility rejection: {symbol}"
        for symbol in ("start", "operateEditor"):
            assert any(symbol in line and "unresolved reference" in line.lower() for line in diagnostics), f"Missing capability rejection: {symbol}"
    finally:
        source.unlink(missing_ok=True)
    subprocess.run(command, cwd=root, check=True)
    print("Real Kotlin compilation rejected all four forbidden accesses; normal compilation restored", flush=True)


def dynamic_retirement_probe(root):
    """Remove the registered dynamic business and its call sites in a detached worktree and prove the retained APK."""
    import sys
    import tempfile
    import zipfile

    def run(work, *args):
        print("+", " ".join(args), flush=True)
        subprocess.run(args, cwd=work, check=True)

    def retire(work):
        shutil.rmtree(work / "business/dynamic-browsing")
        settings = work / "settings.gradle.kts"
        source = settings.read_text(encoding="utf-8")
        for line in ('include(":dynamic-browsing")', 'project(":dynamic-browsing").projectDir = file("business/dynamic-browsing")'):
            assert source.splitlines().count(line) == 1, f"Missing retirement anchor: {line}"
            source = source.replace(line + "\n", "")
        settings.write_text(source, encoding="utf-8")
        for name, line in (
            ("app/build.gradle", "    implementation project(':dynamic-browsing')"),
            (RUNTIME_HOST, "import com.freedom.business.dynamicbrowsing.createDynamicBrowsingBusiness"),
            (RUNTIME_HOST, "        check(runtimeImpl.register(createDynamicBrowsingBusiness(runtimeImpl, runtimeImpl, ocrOwner)))"),
        ):
            path = work / name
            source = path.read_text(encoding="utf-8")
            assert source.splitlines().count(line) == 1, f"Missing retirement call site: {name}: {line}"
            path.write_text(source.replace(line + "\n", ""), encoding="utf-8")
        ledger = work / LEDGER
        data = json.loads(ledger.read_text(encoding="utf-8"))
        data["gradle"] = [entry for entry in data["gradle"]
                          if not entry["path"].startswith("business/dynamic-browsing/")]
        ledger.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        workflow = work / ".github/workflows/android-build.yml"
        source = workflow.read_text(encoding="utf-8")
        source = re.sub(r" :dynamic-browsing:[A-Za-z0-9_]+(?: --rerun)?", "", source)
        source = "".join(line for line in source.splitlines(keepends=True)
                         if "business/dynamic-browsing/build/" not in line)
        start = source.index("      - name: DB isolated retirement build and regression")
        end = source.index("      - name: PM isolated retirement build and regression", start)
        workflow.write_text(source[:start] + source[end:], encoding="utf-8")
        run(work, "git", "add", "-A")
        residue = re.compile(r"com[./]freedom[./]business[./]dynamicbrowsing|\b(?:DynamicBrowsingBusiness|createDynamicBrowsingBusiness)\b|:dynamic-browsing")
        for name in tracked_paths(work):
            file = work / name
            if name.startswith(("docs/", "tools/architecture/")) or test_source(name):
                continue
            if file.is_file() and file.suffix in {".kt", ".java", ".xml", ".gradle", ".kts", ".yml"}:
                assert not residue.search(file.read_text(encoding="utf-8")), f"Dynamic retirement residue: {name}"
        run(work, sys.executable, "-m", "unittest", "discover", "-s", "tools/architecture", "-p", "test_*.py", "-v")
        run(work, sys.executable, "tools/architecture/verify.py")
        tasks = sorted({f":{Path(module).name}:{report.split('/')[-1]}"
                        for entry in data["gradle"]
                        for module, report in [entry["report"].split("/build/", 1)]})
        run(work, "gradle", "--no-daemon", "--build-cache",
            f"-PfreedomOcrCacheDir={Path.home() / '.cache/freedom-ocr'}",
            *tasks, ":app:assembleDebug", ":ocr-plugin:assembleDebug")
        run(work, sys.executable, "tools/architecture/verify.py", "--gradle-results")
        apk = work / "app/build/outputs/apk/debug/app-debug.apk"
        run(work, sys.executable, "tools/architecture/verify.py", "--apk", str(apk))
        with zipfile.ZipFile(apk) as archive:
            dex = [name for name in archive.namelist() if re.fullmatch(r"classes\d*\.dex", name)]
            assert dex, "No DEX evidence"
            for name in dex:
                assert b"Lcom/freedom/business/dynamicbrowsing/" not in archive.read(name), name
        print("DB_RETIREMENT_PASS: source removal, retained regression and real APK", flush=True)

    with tempfile.TemporaryDirectory(prefix="db-retirement-") as temp:
        scratch = Path(temp) / "worktree"
        run(root, "git", "worktree", "add", "--detach", str(scratch), "HEAD")
        try:
            assert scratch.resolve() != root.resolve()
            retire(scratch)
        finally:
            run(root, "git", "worktree", "remove", "--force", str(scratch))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--gradle-results", action="store_true")
    parser.add_argument("--compile-boundary-probe", action="store_true")
    parser.add_argument("--dynamic-retirement", action="store_true")
    parser.add_argument("--apk", type=Path, help="Verify the actual merged accessibility service in a built APK")
    args = parser.parse_args()
    if args.dynamic_retirement:
        dynamic_retirement_probe(ROOT)
        return 0
    if args.compile_boundary_probe:
        compile_boundary_probe(ROOT)
        return 0
    if args.apk is not None:
        assert_accessibility_manifest(apk_manifest(args.apk), merged=True)
        print("Merged APK accessibility manifest passed")
        return 0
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
