"""A09: unified observability, incident evidence and export boundaries.

Migrated active tests from the frozen PP-DEV baseline.
Original tests remain active until the verified cutover.
"""
import re
import subprocess
import unittest
from functools import lru_cache
from pathlib import Path, PurePosixPath

from tools.architecture.verify_boundaries import mask_kotlin_non_code

ROOT = Path(__file__).resolve().parents[2]

MODEL = "core/src/main/kotlin/com/freedom/core/logging/RunDiagnosticsModels.kt"
CODEC = "app/src/main/java/com/freedom/data/RunDiagnosticEventJsonCodec.kt"
FIELD_NAMES = ["schemaVersion","sequence","eventId","runId","taskId","traceId","processSessionId","observationId","captureId","requestId","parentEventId","incidentId","evidencePhase","capturedAtEpochMs","captureDelayMs","windowGeneration","evidenceTruncated","evidenceMissingReason","timestampEpochMs","elapsedRealtimeMs","level","category","component","eventType","message","actionId","windowId","packageName","activityClass","pageGeneration","inputOrigin","inputOriginEvidence","viewId","previousState","currentState","result","reason","errorType","severitySource","requestGeneration"]

MANAGER = "app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt"


ARCHIVE_MANAGER = "app/src/main/java/com/freedom/ui/logs/SessionSampleArchiveManager.kt"

RETIRED_INSPECTOR_FILES = {"app/src/main/java/com/freedom/application/ports/NodeCapturePresentationPort.kt":"dcea2c8aefabbd712435273a9262fcd51ec75f2d","app/src/main/java/com/freedom/ui/logs/NodeInspectorBoundsMap.kt":"ab0dff47ab04ea956eede8d2ba9345177f577629","app/src/main/java/com/freedom/ui/logs/NodeInspectorDialog.kt":"4ed1964e5f932df8ce3a02c72821e7e801f0d648","app/src/main/java/com/freedom/ui/logs/NodeInspectorTextFormatter.kt":"a6c7dbb92e20257fc41ad774ea6a4519a8d7b631"}

SERVICE = "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt"
COMPOSITION = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
ADAPTER = "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt"
PREVIEW = "app/src/main/java/com/freedom/application/monitor/AccessibilityTreePreviewUseCase.kt"

APP = "app/src/main/java/com/freedom/"
RETIRED = re.compile(
    r"\b(?:launchNodeDumpExport|exportNodeDumpArchive|pendingNodeDumpExportFile|"
    r"REQUEST_EXPORT_NODE_DUMP|createBatchArchive|NodeInspectorDialog|"
    r"NodeCapturePresentationPort|NodeInspectorBoundsMap|NodeInspectorTextFormatter|"
    r"LatestAccessibilityNodeDump|ACTION_MANUAL_NODE_CAPTURE|ACTION_HIGHLIGHT_NODE_BOUNDS|"
    r"ACTION_SHOW_NODE_LAYOUT_BOUNDS|ACTION_CLEAR_NODE_BOUNDS_HIGHLIGHT|"
    r"EXTRA_NODE_CAPTURE_SOURCE|EXTRA_NODE_PATH|EXTRA_NODE_WINDOW_ID|"
    r"captureManual|onNodeTreeSnapshot|onSnapshotCaptured|onSnapshotsCaptured|"
    r"handleNodeBoundsHighlightRequest|handleNodeLayoutBoundsRequest|manualNodeCaptureReceiver)\b"
    r"|com\.freedom\.extra\.(?:NODE_CAPTURE_SOURCE|NODE_PATH|NODE_WINDOW_ID)\b"
    r"|Freedom-Node-Dump-|导出最近节点预览 ZIP"
)
TEXT_SUFFIXES = {".kt", ".java", ".xml", ".aidl", ".json", ".properties",
                 ".kts", ".gradle", ".pro", ".toml", ".yml", ".yaml", ".sh", ".py",
                 ".txt", ".cfg", ".ini", ".js", ".html"}
TEST_SOURCE = re.compile(r"(?:^|/)(?:test|androidTest|testFixtures|testDebug|testRelease)(?:/|$)")
RETIRED_IMPORT = re.compile(r"(?m)^\s*import\s+[^\n;]*\b(?:NodeInspectorDialog|NodeCapturePresentationPort|"
                            r"NodeInspectorBoundsMap|NodeInspectorTextFormatter|LatestAccessibilityNodeDump)\b")


def tracked_paths():
    raw = subprocess.check_output(["git", "ls-files", "-z"], cwd=ROOT)
    return [path for path in raw.decode("utf-8").split("\0") if path]


def scope(path):
    p = PurePosixPath(path)
    if path in {"gradlew", "gradlew.bat"}:
        return "runtime"
    if p.suffix not in TEXT_SUFFIXES:
        return None
    if "src" in p.parts:
        return "test" if TEST_SOURCE.search(path) else "runtime"
    if path.startswith(".github/") or p.suffix in {".gradle", ".kts", ".pro", ".properties", ".toml"}:
        return "runtime"
    return None


def retired_violations(sources):
    result = []
    for path, source in sources.items():
        category = scope(path)
        if category is None:
            continue
        # Assertion strings about retired symbols are valid historical/negative test evidence.
        matcher = RETIRED if category == "runtime" else RETIRED_IMPORT
        for index, line in enumerate(source.splitlines(), 1):
            match = matcher.search(line)
            if match:
                result.append((path, index, match.group(0)))
    return result


def read(path):
    return (ROOT / path).read_text(encoding="utf-8")



ACTIVITY = "app/src/main/java/com/freedom/MainActivity.kt"
RETIRED_EXPORT_ENTRY = re.compile(r"\b(?:launchLogExport|showArchiveExportActions|showSessionSampleArchiveExportPicker|confirmSessionSampleExport)\b|导出运行诊断 ZIP|导出完整采集归档 ZIP")

STORE = "app/src/main/java/com/freedom/data/RunIncidentEvidenceStore.kt"
CLASSIFIER = "core/src/main/kotlin/com/freedom/core/logging/RunIncidentClassificationPolicy.kt"
EXPORT = "app/src/main/java/com/freedom/data/RunIncidentAiExport.kt"


ANOMALY_SOURCE_PATHS = (
    "app/src/main/java/com/freedom/application/ports/RunDiagnosticsPort.kt",
    "app/src/main/java/com/freedom/adapters/social/momo/MomoPrivateFollowUpController.kt",
    "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt",
    "app/src/main/java/com/freedom/app/AppCompositionRoot.kt",
    "app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt",
    "app/src/main/java/com/freedom/data/RunIncidentEvidenceStore.kt",
    "app/src/main/java/com/freedom/data/RunIncidentHistoryStore.kt",
    "app/src/main/java/com/freedom/application/runtime/RunSessionCoordinator.kt",
    "app/src/test/java/com/freedom/application/runtime/RunSessionCoordinatorTest.kt",
)

SCREENSHOT_STORE = ROOT / "app/src/main/java/com/freedom/data/RunIncidentEvidenceStore.kt"
SCREENSHOT_MANAGER = ROOT / "app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt"
SCREENSHOT_COMPOSITION = ROOT / "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
SCREENSHOT_EXPORT = ROOT / "app/src/main/java/com/freedom/data/RunIncidentAiExport.kt"

class DiagnosticEventSchemaTest(unittest.TestCase):
    def test_names_version_and_full_nullable_coverage(self):
        model = (ROOT / MODEL).read_text(encoding="utf-8")
        codec = (ROOT / CODEC).read_text(encoding="utf-8")
        self.assertIn("const val CURRENT_VERSION = 2", model)
        self.assertIn("const val LEGACY_VERSION = 1", model)
        names = re.findall(r'const val ([A-Z_]+) = "([^"]+)"', model)
        self.assertEqual(FIELD_NAMES, [name for _, name in names])
        self.assertEqual(len(names), len(set(name for _, name in names)))
        self.assertEqual(1, codec.count(
            ".put(RunDiagnosticEventSchema.SCHEMA_VERSION, RunDiagnosticEventSchema.CURRENT_VERSION)"))
        for key, _ in names[1:]:
            self.assertIn(f".put(RunDiagnosticEventSchema.{key}, event.", codec)
        self.assertIn("val FIELD_NAMES: List<String> = listOf(", model)
        self.assertIn("LEGACY_INFERRED", model)
        self.assertIn("PRODUCER_DECLARED", model)

class TypedDiagnosticIngressTest(unittest.TestCase):
    def setUp(self):
        self.manager = (ROOT / MANAGER).read_text(encoding="utf-8")

    def test_one_typed_conversion_path_and_original_dedup_severity_contract(self):
        text = self.manager
        self.assertEqual(1, text.count("input.toEvent("))
        self.assertIn("private fun recordTypedInput(input: RunDiagnosticInput, allowDedup: Boolean)", text)
        self.assertIn("recordTypedInput(input,\n            allowDedup = input.level != RunLogLevel.ERROR && input.level != RunLogLevel.FATAL)", text)
        self.assertIn('allowDedup = result == "DEDUPLICATED"', text)
        self.assertIn("recordInternal(current, event, allowDedup = allowDedup)", text)
        self.assertIn("recordStructured(\n            eventType = eventType,\n            category = RunLogCategory.ERROR,\n            level = RunLogLevel.ERROR", text)
        self.assertIn("val event = RunLogBudgetPolicy.toEvent(", text)
        self.assertIn("event.errorDetail?.let { rawDetail ->", text)
        self.assertIn("event.errorDetail?.let { appendErrorDetailLine(state, event, it) }", text)
        self.assertIn("if (event.level == RunLogLevel.ERROR || event.level == RunLogLevel.FATAL)", text)
        self.assertIn("event.level == RunLogLevel.WARN -> RunEventRollingStore.Lane.WARNING", text)
        # Verify the structured API retains every named field and the old dedup admission.
        for field in ("eventType", "level", "category", "component", "message",
                      "actionId", "windowId", "previousState", "currentState", "result",
                      "reason", "errorType", "errorDetail", "packageName", "activityClass",
                      "pageGeneration", "inputOrigin", "inputOriginEvidence", "viewId"):
            self.assertIn(field + " = " + field, text)

    def test_exception_and_late_transport_logs_use_one_fact_ingress(self):
        base = ROOT / "app/src/main/java/com/freedom"
        repo = (base / "data/MonitorStoreRepository.kt").read_text(encoding="utf-8")
        exception = repo.split("override fun recordException(", 1)[1].split("override fun finishRun(", 1)[0]
        self.assertEqual(1, exception.count(".recordException("))
        self.assertEqual(1, exception.count("addDisplayLog("))
        self.assertNotIn("addLog(", exception)
        self.assertNotIn("error.message", exception)
        display = (base / "data/MonitorStore.kt").read_text(encoding="utf-8")
        self.assertIn("RunLogBudgetPolicy.redactSensitivePayload(line).take(MAX_LOG_CHARS_PER_ENTRY)", display)
        scoped = self.manager.split("override fun recordLogForRun(", 1)[1].split("override fun recordInput(", 1)[0]
        self.assertIn("if (activeRun?.takeIf { !it.finishRequested }?.runId != runId) return false", scoped)
        self.assertEqual(1, scoped.count("recordLog(message)"))
        self.assertIn("@Synchronized\n    override fun recordLogForRun(", self.manager)
        composition = (base / "app/AppCompositionRoot.kt").read_text(encoding="utf-8")
        typed = self.manager.split("override fun recordInputForRun(runId: String, input: RunDiagnosticInput): Boolean", 1)[1].split("override fun recordInputForRun(", 1)[0]
        self.assertIn("activeRun?.takeIf { !it.finishRequested }?.runId != runId", typed)
        self.assertIn("input.cycleOrigin?.let { it.runId != runId } == true", typed)
        self.assertIn("return false", typed)
        self.assertLess(typed.index("return false"), typed.index("recordInput(input)"))
        self.assertEqual(1, typed.count("recordInput(input)"))
        self.assertIn("diagnostics.recordInputForRun(contextRunId,", composition)
        self.assertIn("input.copy(taskId = origin?.taskId, requestGeneration = origin?.runGeneration, cycleOrigin = origin)", composition)
        self.assertIn("it.diagnosticLog = contextLog", composition)
        self.assertIn("it.wireDiagnosticLog = contextLog", composition)
        self.assertNotIn("it.diagnosticLog = addLog", composition)
        self.assertNotIn("diagnostics.recordLogForRun(contextRunId, display)", composition)
        self.assertIn("val contextLog: (RunDiagnosticInput) -> Unit", composition)
        self.assertIn("onCycleDiagnostic = ::recordCycleDiagnostic", composition)
        scoped_cycle = composition.split("private fun recordCycleDiagnostic(", 1)[1].split("val appLabelResolver", 1)[0]
        self.assertIn("input.cycleOrigin?.runId", scoped_cycle)
        self.assertIn("!diagnostics.recordInputForRun(originRunId, input)) return", scoped_cycle)
        self.assertNotIn("recordLogForCycle", scoped_cycle)
        draft = (ROOT / "business/src/main/kotlin/com/freedom/features/aireply/shared/reply/AiReplyDraftCoordinator.kt").read_text(encoding="utf-8")
        self.assertNotIn("onCycleLog", draft)
        browse = (base / "adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt").read_text(encoding="utf-8")
        self.assertNotIn("onCycleLog", browse)
        self.assertIn("onCycleDiagnostic(RunDiagnosticInput(", browse)
        self.assertIn("requestGeneration = origin?.runGeneration", browse)
        self.assertIn("windowGeneration = window?.generation, cycleOrigin = origin", browse)
        self.assertIn("onCycleDiagnostic(RunDiagnosticInput(", draft)
        self.assertIn("requestGeneration = requestGeneration, result = result, reason = reason", draft)
        self.assertIn("errorType = errorType, observationId = observationId, cycleOrigin = origin", draft)
        ocr = (base / "ocr/OcrManager.kt").read_text(encoding="utf-8")
        self.assertNotIn("currentDiagnosticRequestId", ocr)
        self.assertIn("originalRequestId ?: explicitRequestId", ocr)
        self.assertIn("onDiagnostic = { message -> emitDiagnostic(message, requestId) }", ocr)


class AsynchronousSampleArchiveBoundaryTest(unittest.TestCase):
    def test_greeting_identity_capture_state_is_owned_by_its_business_workflow(self):
        shared_identity = read("app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoInboxIdentityCaptureState.kt")
        workflow = read("app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsWorkflow.kt")
        adapter = read("app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt")
        self.assertNotIn("greetingProfile", shared_identity)
        self.assertIn("internal val greetingProfile = synchronized(host.identityCaptureLock())", workflow)
        self.assertIn("taskPlatformHooks()?.resetProfileCapture()", adapter)
        self.assertIn("override fun resetProfileCapture() = resetReceivedGreetingsProfileCapture()", workflow)
        self.assertIn("host.identityCaptureLock()", workflow)

    def test_received_greetings_samples_are_registered_by_the_isolated_owner(self):
        store = read("app/src/main/java/com/freedom/adapters/social/momo/MomoChatSessionSampleStore.kt")
        shared_metadata = read("app/src/main/java/com/freedom/adapters/social/momo/MomoChatSampleMetadataStore.kt")
        shared_mapper = read("app/src/main/java/com/freedom/adapters/social/momo/MomoChatSampleDataMapper.kt")
        recorder = read("app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/sample/MomoReceivedGreetingsSampleRecorder.kt")
        workflow = read("app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsWorkflow.kt")
        self.assertIn("sampleStore.registerRunScopedRecorder(::resetForNewRun, ::sampleCountForArchive)", recorder)
        self.assertIn("private val sampleRecorder = MomoReceivedGreetingsSampleRecorder", workflow)
        self.assertIn("@Synchronized\n    override fun <T> withActiveRun", store)
        self.assertIn("@Synchronized\n    fun finishRun()", store)
        self.assertIn("runScopedRecorderSampleCount?.invoke() ?: 0", store)
        self.assertIn('"sayHiPageSampleCount", receivedGreetingsSamples', store)
        self.assertIn('"sayHiTextFieldsIncluded", receivedGreetingsSamples > 0', store)
        self.assertIn('"sayHiTextFile", if (receivedGreetingsSamples > 0) "sayhi_pages.jsonl" else JSONObject.NULL', store)
        self.assertNotIn("persistSayHiIdentityResult", store)
        self.assertNotIn("persistSayHiInspection", store)
        self.assertNotIn("sayHiSampleCount", shared_metadata)
        self.assertNotIn("persistSayHi", shared_metadata)
        self.assertNotIn("sayHiInspectionJson", shared_mapper)
        self.assertIn('File(directory, "sayhi_pages.jsonl")', recorder)
        self.assertIn("MAX_SAMPLES = 100", recorder)
        self.assertIn("output.fd.sync()", recorder)
        self.assertIn("setLength(originalLength)", recorder)

    def test_node_tree_queue_is_bounded_detached_run_scoped_and_sealed_after_admitted_writes(self):
        store = read("app/src/main/java/com/freedom/adapters/social/momo/MomoChatSessionSampleStore.kt")
        adapter = read("app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsWorkflow.kt")
        node_store = read("app/src/main/java/com/freedom/adapters/social/momo/MomoChatSampleNodeTreeStore.kt")
        self.assertIn("ArrayBlockingQueue(65)", store)
        self.assertIn("Thread(runnable, \"Freedom-MomoSampleWriter\")", store)
        self.assertIn("MAX_SAMPLE_NODE_TREE_SAMPLES", store)
        self.assertIn("snapshot.detachedForSampleWrite()", store)
        self.assertIn("sampleRunGeneration == generationAtAdmission", store)
        self.assertIn("admittedRunDirectory = runDirectoryAtAdmission", store)
        self.assertIn("NODE_TREE_ASYNC_ADMISSION_REJECTED", store)
        self.assertIn("NODE_TREE_ASYNC_WRITE_FAILED", store)
        self.assertIn("NODE_TREE_STALE_RUN_CALLBACK", store)
        self.assertIn("NODE_TREE_QUEUE_REJECTED", store)
        enqueue = store.split("fun recordNodeTree(\n", 1)[1].split("@Synchronized\n    fun blockSessionIdentityKey", 1)[0]
        self.assertIn("archiveWriter.execute", enqueue)
        self.assertNotIn("已写入本次采集归档", adapter)
        self.assertIn("队列受理不代表文件已提交", adapter)
        finish = store.split("fun finishRunAsync(", 1)[1].split("private fun appendEventTimelineRecord", 1)[0]
        self.assertLess(finish.index("runAcceptingRecords = false"), finish.index("archiveWriter.execute"))
        self.assertIn("generationAtClose", finish)
        self.assertIn("admissionAlreadyChecked = true", store)
        self.assertIn("snapshot", node_store)

    def test_ai_runtime_keeps_sample_archive_success_as_business_start_gate(self):
        runtime = read("business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt")
        adapter = read("app/src/main/java/com/freedom/adapters/runtime/android/AiReplyModeRuntimeAdapter.kt")
        prepare = runtime.split("fun preparePageSelectedStartup(taskId: String, resumeInterruptedRun: Boolean = false)", 1)[1].split("private fun startSelectedTaskObservation", 1)[0]
        self.assertIn("return sessionRunStarted || sampleStartPending", prepare)
        self.assertIn("startSelectedTaskObservation(taskId, resumeInterruptedRun)", prepare)
        self.assertIn("completeInitialObservation(selectedTaskId, directory, resumeInterruptedRun)", runtime)
        self.assertIn("sessionRunStarted = sampleCaptureActive", runtime)
        self.assertIn("if (!runtime().preparePageSelectedStartup(taskId, resumeInterruptedRun)) return false", adapter)
        self.assertIn("保持运行授权并等待新鲜入口复查", runtime)


class RetiredNodeZipEntryTest(unittest.TestCase):
    def test_retired_zip_has_no_production_reference(self):
        retired = re.compile(r"\b(?:launchNodeDumpExport|exportNodeDumpArchive|pendingNodeDumpExportFile|REQUEST_EXPORT_NODE_DUMP)\b|LatestAccessibilityNodeDump\s*\.\s*createArchive\s*\(|Freedom-Node-Dump-|导出最近节点预览 ZIP")
        issues = []
        for path in (ROOT / "app" / "src" / "main").rglob("*"):
            if path.is_file() and path.suffix in {".kt", ".java", ".xml", ".json", ".properties"}:
                if retired.search(path.read_text(encoding="utf-8")):
                    issues.append(str(path.relative_to(ROOT)))
        self.assertEqual([], issues)


@lru_cache(maxsize=1)
def _repository_source_snapshot():
    """One immutable checkout read for the three retired-source reference scans."""
    entries = []
    for path in ROOT.rglob("*"):
        if not path.is_file() or path.suffix not in {".kt", ".java", ".xml", ".aidl", ".json", ".properties", ".kts"}:
            continue
        rel = path.relative_to(ROOT)
        parts = rel.parts
        if "src" not in parts or "build" in parts or ".git" in parts or ".gradle" in parts:
            continue
        entries.append((rel, path.read_text(encoding="utf-8")))
    return tuple(entries)


class RetiredBatchPackagerTest(unittest.TestCase):
    def test_no_retired_packager_reference_in_any_module(self):
        issues = []
        for rel, source in _repository_source_snapshot():
            if re.search(r"\bcreateBatchArchive\b", source):
                issues.append(str(rel))
        self.assertEqual([], issues)
        manager = (ROOT / ARCHIVE_MANAGER).read_text(encoding="utf-8")
        self.assertEqual(1, manager.count("fun createExportBundle("))
        self.assertIn("fun cleanupAfterVerifiedExport(", manager)

class RetiredNodeInspectorTest(unittest.TestCase):
    def test_retired_files_and_production_references_absent(self):
        for path in RETIRED_INSPECTOR_FILES:
            self.assertFalse((ROOT / path).exists(), path)
            self.assertFalse((ROOT / path).is_symlink(), path)
        retired = re.compile(r"\b(?:NodeInspectorDialog|NodeCapturePresentationPort|NodeInspectorBoundsMap|NodeInspectorTextFormatter)\b")
        issues = []
        for rel, source in _repository_source_snapshot():
            if "main" in rel.parts and retired.search(source):
                issues.append(str(rel))
        self.assertEqual([], issues)

class NodeCaptureOwnershipTest(unittest.TestCase):
    def test_retired_broadcasts_callbacks_and_cache_absent_from_production(self):
        retired = re.compile(r"\b(?:LatestAccessibilityNodeDump|ACTION_MANUAL_NODE_CAPTURE|ACTION_HIGHLIGHT_NODE_BOUNDS|ACTION_SHOW_NODE_LAYOUT_BOUNDS|ACTION_CLEAR_NODE_BOUNDS_HIGHLIGHT|EXTRA_NODE_CAPTURE_SOURCE|EXTRA_NODE_PATH|EXTRA_NODE_WINDOW_ID|captureManual|onNodeTreeSnapshot|onSnapshotCaptured|onSnapshotsCaptured)\b")
        issues = []
        for rel, source in _repository_source_snapshot():
            if "main" in rel.parts and retired.search(source):
                issues.append(str(rel))
        self.assertEqual([], issues)

    def test_live_capture_monitor_and_archive_remain_separate(self):
        service = (ROOT / SERVICE).read_text(encoding="utf-8")
        for action in ("ACTION_SHOW_GLOBAL_NODE_LAYOUT_BOUNDS", "ACTION_SHOW_GLOBAL_NODE_HIERARCHY", "ACTION_CLEAR_GLOBAL_NODE_LAYOUT_BOUNDS"):
            self.assertEqual(2, service.count("MonitorActions." + action), action)
        self.assertIn("globalNodeLayoutVisualizationUseCase.show()", service)
        self.assertIn("globalNodeLayoutVisualizationUseCase.snapshots()", service)
        self.assertIn("accessibilityEventForwarder.accept(event)", service)
        preview = (ROOT / PREVIEW).read_text(encoding="utf-8")
        self.assertIn("if (!isRunning()) return", preview)
        self.assertIn("gateway.inspectActiveWindow(request)", preview)
        self.assertIn("textCapture = NodeTextCapture.NONE", preview)
        self.assertIn("snapshotRepository.save(", preview)
        self.assertNotIn("inspectTargetWindows(", preview)
        adapter = (ROOT / ADAPTER).read_text(encoding="utf-8")
        self.assertIn("sessionComponents.sampleStore.recordNodeTree(", adapter)
        composition = (ROOT / COMPOSITION).read_text(encoding="utf-8")
        self.assertIn("onBrowseEventLogged = { monitorPreviewScheduler.scheduleBrowseScan() }", composition)
        self.assertIn("scanActiveWindow = { accessibilityTreePreviewUseCase.scanActiveWindow() }", composition)

class NodeExportReferenceTest(unittest.TestCase):
    def test_tracked_runtime_build_and_test_import_references(self):
        paths = tracked_paths()
        sources = {p: read(p) for p in paths if scope(p)}
        runtime = [p for p in sources if scope(p) == "runtime"]
        test = [p for p in sources if scope(p) == "test"]
        for module in ("app", "business", "core", "gesture", "ocr-plugin", "ocr-plugin-api"):
            self.assertTrue(any(p.startswith(module + "/") and "/src/" in p for p in runtime), module)
        self.assertIn(".github/workflows/android-build.yml", runtime)
        self.assertIn("app/build.gradle.kts", runtime)
        self.assertEqual([], retired_violations(sources))
        print("D01-D4 reference inventory: runtime/config=%d test-source=%d tracked=%d" %
              (len(runtime), len(test), len(paths)))
        # Shared types are candidates only; report rather than prohibit future legitimate callers.
        for symbol in ("NodeCaptureSource", "NodeBoundsHighlightPlanner", "NodeTargetResolver", "NodeTreeIndex"):
            matches = [p for p, s in sources.items() if re.search(r"\b" + symbol + r"\b", s)]
            print("D01-D4 shared candidate %s: %s" % (symbol, ", ".join(matches) or "(none)"))

    def test_reference_gate_detects_wire_literals_config_and_test_imports(self):
        cases = {
            "app/src/main/assets/legacy.json": '{"extra":"com.freedom.extra.NODE_WINDOW_ID"}',
            "business/src/main/kotlin/Legacy.kt": 'val action = "com.freedom.ACTION_MANUAL_NODE_CAPTURE"',
            "app/debug-shrink-rules.pro": "-keep class com.freedom.ui.logs.NodeInspectorDialog",
            "core/src/test/kotlin/Legacy.kt": "import com.freedom.adapters.accessibility.diagnostics.LatestAccessibilityNodeDump",
            "app/src/debug/java/Legacy.kt": "fun call() = createBatchArchive()",
        }
        self.assertEqual(set(cases), {p for p, _, _ in retired_violations(cases)})
        self.assertEqual([], retired_violations({
            "app/src/test/java/Negative.kt": 'assertFalse(source.contains("LatestAccessibilityNodeDump"))',
            "docs/audits/Historical.md": "LatestAccessibilityNodeDump",
            "app/src/main/java/Current.kt": 'val action = "com.freedom.ACTION_SHOW_GLOBAL_NODE_LAYOUT_BOUNDS"',
        }))

    def test_current_verified_export_transaction(self):
        activity = read(APP + "MainActivity.kt")
        manager = read(APP + "ui/logs/SessionSampleArchiveManager.kt")
        diag = read(APP + "data/RunDiagnosticsManager.kt")
        self.assertEqual(1, activity.count("SessionSampleArchiveManager.createExportBundle("))
        self.assertEqual(1, activity.count("SessionSampleArchiveManager.cleanupAfterVerifiedExport("))
        self.assertEqual(1, manager.count("fun createExportBundle("))
        self.assertIn("beginSessionSampleExport(archives, includeAllDiagnostics = true, displayLogs = snapshot)", activity)
        self.assertEqual(2, activity.count("beginSessionSampleExport("))
        transaction = activity.split("private fun exportSessionSampleArchive(", 1)[1]
        order = [transaction.index(token) for token in (
            "SessionSampleArchiveManager.loadPendingExport(exportTransactionDirectory(), exportName)",
            "SessionSampleArchiveManager.writePendingExport(export,",
            "contentResolver.openOutputStream(destinationUri,",
            "written = true", "contentResolver.openInputStream(destinationUri)",
            "SessionSampleArchiveManager.cleanupAfterVerifiedExport(",
            "expectedBytes = export.sizeBytes,", "onVerified = {", "verified = true",
            "clearExportedDisplayLogs(", "SessionSampleArchiveManager.discardPendingExport(")]
        self.assertEqual(sorted(order), order)
        self.assertIn("原始数据保留", transaction)
        self.assertIn("if (exportName == null || activePickerExportName != exportName)", transaction)
        self.assertIn("exportDisplayWatermark?.takeIf { it.first == export.archive.name }", transaction)
        writer = manager.split("fun writePendingExport(", 1)[1].split("fun discardPendingExport(", 1)[0]
        write_order = [writer.index(token) for token in (
            "verifyPendingArchive(pending)", "return openOutput().use { output ->",
            "pending.archive.inputStream().use { it.copyTo(output) }",
            "check(copied == pending.sizeBytes && copied > 0L)", "output.flush()")]
        self.assertEqual(sorted(write_order), write_order)
        verification = manager.split("private fun verifyPendingArchive(", 1)[1].split("fun writePendingExport(", 1)[0]
        for token in ("directChild(", "archive.isFile", "pending.sizeBytes > 0L",
                      "archive.length() == pending.sizeBytes",
                      "archive.inputStream().use(::sha256) == pending.receipt.zipSha256"):
            self.assertIn(token, verification)
        cleanup = manager.split("fun cleanupAfterVerifiedExport(", 1)[1].split("fun createExportBundle(", 1)[0]
        cleanup_order = [cleanup.index(token) for token in (
            "savedZip.use(::digestAndSize)", "onReadback(size, hash)",
            "if (size <= 0L || (expectedBytes != null && size != expectedBytes) || hash != receipt.zipSha256)",
            "throw ExportReadbackMismatch()", "onVerified()", "source.file.delete()", "withSealedHistory { excluded ->")]
        self.assertEqual(sorted(cleanup_order), cleanup_order)
        # Preserve PP's typed export evidence and Activity recreation contracts.
        verified_callback = transaction.split("onVerified = {", 1)[1].split("withSealedHistory", 1)[0]
        callback_order = [verified_callback.index(token) for token in (
            "verified = true", "ExportStage.READBACK_VERIFIED", "phase = ExportPhase.CLEANUP")]
        self.assertEqual(sorted(callback_order), callback_order)
        copied_order = [writer.index(token) for token in (
            "val copied = pending.archive.inputStream().use { it.copyTo(output) }",
            "onCopied(copied)", "output.flush()")]
        self.assertEqual(sorted(copied_order), copied_order)
        observation = activity.split("private fun recordExportStage(", 1)[1].split(
            "private fun beginSessionSampleExport(", 1)[0]
        observation_order = [observation.index(token) for token in (
            "SessionSampleArchiveManager.exportObservation(", "monitorRepository.addDisplayLog",
            "exportObservationOrigin?.takeIf { it.first == name }", "diagnostics.recordInputForRun(runId, input)")]
        self.assertEqual(sorted(observation_order), observation_order)
        self.assertIn("savedInstanceState?.getString(EXPORT_PICKER_NAME)", activity)
        self.assertIn("outState.putString(EXPORT_PICKER_NAME, it)", activity)
        for token in ("NON_PAGE_EXPORT_TRANSACTION", "name != expectedName", "StandardCopyOption.ATOMIC_MOVE"):
            self.assertIn(token, manager)
        for token in ("fingerprint(source.file) != source.fingerprint", "sampleIsSealed(sampleRoot, source)",
                      "!unknownReference && source.runId !in excluded && source.runId !in referenced"):
            self.assertIn(token, cleanup)
        self.assertIn("copy(setOfNotNull(activeRun?.runId, finalizingRun?.runId))", diag)

    def test_seal_hash_validation_precedes_zip_copy_and_receipt(self):
        manager = read(APP + "ui/logs/SessionSampleArchiveManager.kt")
        diag = read(APP + "data/RunDiagnosticsManager.kt")
        copy = manager.split("fun copyAndRecord(", 1)[1].split("for (id in allIds)", 1)[0]
        self.assertLess(copy.index("verifyDiagnosticSeal(directory, id)"), copy.index("copyDiagnosticDirectory("))
        self.assertLess(copy.index("copyDiagnosticDirectory("), copy.index("exportedSources += snapshot"))
        self.assertIn("verifyListedFiles(aiDirectory, ai,", manager)
        self.assertIn("file.inputStream().use(::sha256) == expected", manager)
        seal = diag.split("private fun writeDiagnosticManifest(", 1)[1].split("private fun sha256(", 1)[0]
        self.assertIn("diagnostic_manifest.json.tmp", seal)
        self.assertIn("StandardCopyOption.ATOMIC_MOVE", seal)

    def test_retained_node_paths_have_distinct_owners_and_lifecycle(self):
        live = read(APP + "application/monitor/GlobalNodeLayoutVisualizationUseCase.kt")
        preview = read(APP + "application/monitor/AccessibilityTreePreviewUseCase.kt")
        scheduler = read(APP + "adapters/accessibility/android/AndroidMonitorPreviewScheduler.kt")
        service = read(APP + "accessibility/FreedomAccessibilityService.kt")
        history = read(APP + "adapters/social/momo/MomoChatSampleNodeTreeStore.kt")
        exporter = read(APP + "adapters/accessibility/android/NodeLayoutSnapshotExporter.kt")
        for token in ("gateway.inspectTargetWindows(", "textCapture = NodeTextCapture.EPHEMERAL",
                      "snapshot.window.packageName == expectedPackage",
                      "fun snapshots(): List<AccessibilityTreeSnapshot> = latestSnapshots"):
            self.assertIn(token, live)
        for token in ("if (!isRunning()) return", "gateway.inspectActiveWindow(request)",
                      "textCapture = NodeTextCapture.NONE", "snapshotRepository.save("):
            self.assertIn(token, preview)
        self.assertNotIn("inspectTargetWindows(", preview)
        self.assertIn("const val DEFAULT_DEBOUNCE_MS = 350L", scheduler)
        self.assertIn("if (isBrowseRunActive()) scanActiveWindow()", scheduler)
        for start, end in (("private val targetChangedReceiver", "private val refreshReceiver"),
                           ("private fun handleAccessibilityWindowTransition(", "private fun dp("),
                           ("override fun onInterrupt()", "override fun onDestroy()"),
                           ("override fun onDestroy()", None)):
            section = service.split(start, 1)[1]
            if end is not None:
                self.assertIn(end, section)
                section = section.split(end, 1)[0]
            self.assertIn("globalNodeLayoutVisualizationUseCase.clear()", section, start)
            self.assertIn("NodeHierarchyOverlay.clear()", section, start)
        destroy = service.split("override fun onDestroy()", 1)[1]
        self.assertIn("monitorPreviewScheduler.cancel()", destroy)
        self.assertIn("serviceReceiverRegistry.unregisterAll()", destroy)
        self.assertEqual(3, history.count("includeText = false"))
        self.assertIn('put("textCapture", "NONE")', exporter)

class UnifiedExportEntryTest(unittest.TestCase):
    def test_one_top_level_export_action_and_no_legacy_runtime_reference(self):
        activity = (ROOT / ACTIVITY).read_text(encoding="utf-8")
        entry = activity.split("private fun showCollectionExportActions()", 1)[1].split("private fun showCombinedExportActions()", 1)[0]
        self.assertEqual(1, entry.count("CollectionExportDialog.Action("))
        self.assertIn('label = "综合导出 ZIP"', entry)
        self.assertIn("primary = true", entry)
        self.assertIn(") { showCombinedExportActions() }", entry)
        self.assertIn("MonitorActions.ACTION_OPEN_CAPTURE_EXPORT -> showCollectionExportActions()", activity)
        self.assertIn("onCollectionExport = ::showCollectionExportActions", activity)
        paths = subprocess.check_output(["git", "ls-files", "-z"], cwd=ROOT).decode("utf-8").split("\0")
        issues = []
        for path in paths:
            if not path or "/src/" not in path or re.search(r"/(?:test|androidTest|testFixtures|testDebug|testRelease)/", path):
                continue
            if Path(path).suffix not in {".kt", ".java", ".xml", ".aidl", ".json", ".properties", ".kts"}:
                continue
            if RETIRED_EXPORT_ENTRY.search((ROOT / path).read_text(encoding="utf-8")):
                issues.append(path)
        self.assertEqual([], issues)

    def test_comprehensive_scope_and_confirmed_seal_preserved(self):
        activity = (ROOT / ACTIVITY).read_text(encoding="utf-8")
        flow = activity.split("private fun showCombinedExportActions()", 1)[1].split("private fun beginSessionSampleExport(", 1)[0]
        for token in ("val archives = listSessionSampleArchives()", "if (activeRunIds.isEmpty())",
                      "confirmCombinedExport(archives)", "confirmStopCurrentRunAndExport(activeRunIds)",
                      "confirmCombinedExport(listSessionSampleArchives())", "onSealed = onSealed",
                      "runSessionCommands.requestStop()", "archive.runId !in activeRunIds",
                      "targetRunIds.all", "archiveSealHandler.postDelayed(poll, ARCHIVE_SEAL_POLL_INTERVAL_MS)",
                      "monitorRepository.snapshotDisplayLogsForExport()", 'setNegativeButton("取消", null)',
                      "beginSessionSampleExport(archives, includeAllDiagnostics = true, displayLogs = snapshot)"):
            self.assertIn(token, flow)
        self.assertEqual(2, activity.count("beginSessionSampleExport("))  # declaration + sole caller
        self.assertEqual(1, activity.count("SessionSampleArchiveManager.createExportBundle("))
        self.assertEqual(1, activity.count("SessionSampleArchiveManager.cleanupAfterVerifiedExport("))

class IncidentEvidenceContractTest(unittest.TestCase):
    def test_diagnostic_only_budgets_privacy_provenance_and_ai_manifest(self):
        manager = (ROOT / MANAGER).read_text(encoding="utf-8")
        store = (ROOT / STORE).read_text(encoding="utf-8")
        cls = (ROOT / CLASSIFIER).read_text(encoding="utf-8")
        export = (ROOT / EXPORT).read_text(encoding="utf-8")
        self.assertIn("DIAGNOSTIC_ONLY", cls)
        for kind in ("NORMAL", "RETRYABLE", "CONTINUOUS_FAILURE", "UNKNOWN", "SEVERE", "CRASH"):
            self.assertIn(kind, cls)
        for code in ("incidentId", "observationId", "captureDelayMs", "compactTree",
                     "windowChanged", "capturedAtEpochMs", "screenshotStatus", "ocrStatus"):
            # Kotlin encodes double quotes in the source; check the exact JSON
            # append-key construction rather than an unescaped source token.
            wire_key = '.append(",' + chr(92) + '"' + code + chr(92) + '":'
            self.assertIn(wire_key, store)
        self.assertIn("includeText = false", store)
        self.assertIn("MAX_PAGE_EVIDENCE_BYTES", store)
        self.assertIn("WINDOW_MS = 30_000L", store)
        self.assertIn('MAX_RUN_PAGE_EVIDENCE_BYTES = 128L * 1024L * 1024L', store)
        self.assertIn('MAX_CONTEXT_PAGE_EVIDENCE = 12', store)
        self.assertNotIn('pageEvidenceCount + recentNodeFiles < MAX_PAGE_EVIDENCE', store)
        self.assertIn('RunIncidentAiExport.writeSealedRun(', manager)
        self.assertIn('MAX_INDEX_ROWS = 2_048', export)
        self.assertIn('MAX_INDEX_BYTES = 256 * 1024', export)
        for name in ("README_AI.md", "manifest.json", "environment.json",
                     "configuration.json", "run_summary.json", "incident_index.jsonl",
                     "timeline.jsonl", "resource_metrics.jsonl", "incident.json",
                     "decision_trace.jsonl", "recovery_result.json", "evidence.json"):
            self.assertIn(name, export)
        self.assertIn("MISSING_NO_VERIFIED_LINK", store)
        for missing in ("NOT_EMITTED_BY_PRODUCER",
                        "LINKED_NODE_SNAPSHOT_DERIVED", "MISSING_CAPTURE_CALLBACK"):
            self.assertIn(missing, export)

class ObservabilityProducerLinkageTest(unittest.TestCase):
    def test_diagnostic_only_and_real_producer_linkage(self):
        def read(path):
            return (ROOT / path).read_text(encoding="utf-8")
        policy = read("core/src/main/kotlin/com/freedom/core/logging/RunIncidentClassificationPolicy.kt")
        store = read("app/src/main/java/com/freedom/data/RunIncidentEvidenceStore.kt")
        manager = read("app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt")
        ocr = read("app/src/main/java/com/freedom/adapters/social/momo/shared/read/MomoChatMessageOcrProcessor.kt")
        export = read("app/src/main/java/com/freedom/data/RunIncidentAiExport.kt")
        business = read("business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt")
        self.assertIn("DIAGNOSTIC_ONLY", policy)
        self.assertIn("consecutiveFailures", store)
        self.assertIn("LEVEL_OR_STREAK_CHANGE", store)
        self.assertIn("MAX_PAGE_EVIDENCE_BYTES", store)
        self.assertIn("WINDOW_ELAPSED_TIMER", store)
        self.assertIn("scheduleIncidentExpiry", manager)
        self.assertIn("recordInput(RunDiagnosticInput(", read("app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt"))
        self.assertIn("batch.effectiveObservationBatchId", ocr)
        self.assertIn("onEvidence(evidenceId, kind, status", ocr)
        self.assertIn("SOURCE_CALLBACK_REFERENCED", export)
        self.assertIn("EVIDENCE_STATE_DECISION", business)
        self.assertIn("fun writeSealedRun(", export)
        self.assertNotIn("fun writeSelectedRun(", export)
        self.assertIn("val canonical = selection == Selection()", export)
        self.assertIn('require(selection != Selection())', export)
        self.assertIn('Only a sealed run can be selectively indexed', export)
        self.assertIn("Selection output must stay outside the sealed source", export)
        self.assertIn("Selection output already exists", export)
        self.assertIn('sha256File(file)', export)
        self.assertIn('decision_trace_meta.json', export)
        self.assertIn('output.toPath().toAbsolutePath().normalize()', export)
        self.assertNotIn('dispatchGesture(', business)

    def test_run_marker_failures_remain_visible_and_preserve_previous_marker(self):
        manager = (ROOT / MANAGER).read_text(encoding="utf-8")
        begin = manager.split("fun beginRun(", 1)[1].split("fun recordStructured(", 1)[0]
        recovery = manager.split("fun recoverPreviousRunIfNeeded(", 1)[1].split(
            "private fun loadHistoricalIssueCodes(", 1)[0]
        writer = manager.split("private fun writeMarker(", 1)[1].split("private fun pruneHistory(", 1)[0]
        self.assertIn("check(writeMarker(", begin)
        self.assertIn("Files.move(temporary.toPath(), markerFile.toPath(), StandardCopyOption.ATOMIC_MOVE", writer)
        self.assertNotIn("markerFile.writeText", writer)
        self.assertIn("Log.e(\"RunDiagnosticsManager\", \"运行诊断标记原子写入失败", writer)
        self.assertIn("if (!markerFile.exists()) return false", recovery)
        self.assertIn("运行诊断标记读取失败", recovery)
        self.assertIn("运行诊断标记格式无效", recovery)
        self.assertIn("活动运行标记缺少 runId", recovery)
        self.assertIn("check(sealed)", recovery)
        self.assertIn("恢复报告写入失败", recovery)
        self.assertIn("恢复计数或清单写入失败", recovery)
        self.assertIn("check(writeMarker(", recovery)

class BusinessCycleBoundaryLinkageTest(unittest.TestCase):
    def test_observation_boundaries_follow_existing_owner_decisions(self):
        def read(path):
            return (ROOT / path).read_text(encoding="utf-8")
        manager = read(MANAGER)
        ai = read("business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt")
        browse = read("app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt")
        coordinator = read("app/src/main/java/com/freedom/application/runtime/RunSessionCoordinator.kt")
        ingress = manager.split("private fun recordTypedInput(", 1)[1].split("private fun scheduleScreenshotCommit(", 1)[0]
        self.assertLess(ingress.index("current.businessCycleEvidence.observe(scopedInput)"),
                        ingress.index("input.toEvent("))
        self.assertLess(ingress.index("input.toEvent("), ingress.index("recordInternal(current, event"))
        returned = ai.split("verifiedGreetingsInboxReturn -> {", 1)[1].split("sessionRunStarted -> {", 1)[0]
        self.assertLess(returned.index("claimTaskOwnership(PRIVATE_MESSAGES_TASK_ID"),
                        returned.index("privateMessagesTraversalTaskExecutor.resumeAfterReturnedInbox()"))
        self.assertLess(returned.index("privateMessagesTraversalTaskExecutor.resumeAfterReturnedInbox()"),
                        returned.index("BusinessCycleBoundary.PRIVATE_RETURN_CONFIRMED"))
        self.assertIn("BusinessCycleBoundary.PRIVATE_RETURN_DEFERRED", returned)
        self.assertIn("BusinessCycleBoundary.PRIVATE_RECOVERY_REARMED", ai)
        restored = browse.split("private fun checkFeedListReturned()", 1)[1]
        self.assertLess(restored.index("FeedReturnVerificationPolicy.Decision.RESTORED ->"),
                        restored.index("BusinessCycleBoundary.BROWSE_RETURN_CONFIRMED"))
        self.assertIn("if (fact == ActionDispatchFact.COMPLETED) accountBrowseRuntime.recordBusinessBoundary(", browse)
        self.assertIn("BusinessCycleBoundary.BROWSE_RETURN_RECONCILED", browse)
        ready = coordinator.split("private fun tryCompletePageStart(", 1)[1].split("private fun schedulePageRecoveryHandoff(", 1)[0]
        self.assertLess(ready.index("tasks.withCurrentLease(lease)"), ready.index("BusinessCycleBoundary.MAIN_READY"))


class AnomalyNodeEvidenceTest(unittest.TestCase):
    def test_live_read_only_shared_path_and_sealed_evidence(self):
        def read(name):
            return (ROOT / next(path for path in ANOMALY_SOURCE_PATHS if path.endswith("/" + name))).read_text(encoding="utf-8")
        root = read("AppCompositionRoot.kt")
        adapter = read("MomoSocialAdapter.kt")
        child = read("MomoPrivateFollowUpController.kt")
        manager = read("RunDiagnosticsManager.kt")
        store = read("RunIncidentEvidenceStore.kt")
        history = read("RunIncidentHistoryStore.kt")
        self.assertIn('channelId = "UNIFIED_ENTRY_PAGE"', root)
        self.assertIn('momoSocialAdapter.captureAnomalyPage(session.taskId, generation, reason)', root)
        self.assertIn('val stillUnclassified = if (!recognized && session != null &&', root)
        self.assertIn('runSessionCoordinator.reconcileUnclassifiedPage(', root)
        self.assertIn('stillUnclassified && !ownedNestedPage &&', root)
        self.assertIn('session == runSessionCoordinator.currentPageRuntimeSession()', root)
        self.assertEqual(2, root.count("PageRuntimeLifecycle"))
        self.assertNotIn("PageRuntimeLifecycle.UNCLASSIFIED", root)
        route_owner = read("RunSessionCoordinator.kt")
        self.assertIn('fun reconcileUnclassifiedPage(observedGeneration: Long, ownedPageVerified: Boolean): Boolean', route_owner)
        self.assertIn('} else {\n            return true\n        }\n        return false', route_owner)
        self.assertIn('runCatching { onPageAnomaly(child, reason) }', child)
        self.assertIn('followUpCurrent(child) && (reason.startsWith("UNKNOWN_")', child)
        capture = adapter.split("internal fun captureAnomalyPage(", 1)[1].split("private fun confirmedImageBrowserIdentity(", 1)[0]
        for token in ("diagnostics.claimPageAnomaly(runId)", "NodeTextCapture.NONE",
                      "snapshot.window != window", "snapshot.windowId != window.windowId",
                      "accessibilityGateway.isWindowCurrent(window)", "diagnostics.activeRunId() != runId"):
            self.assertIn(token, capture)
        self.assertNotIn("gesturePolicy", capture)
        for token in ("event.pageGeneration != window.generation", "event.windowId != window.windowId",
                      "state.pageAnomalyWritePending", "hasQueueRoom(RunEventRollingStore.Lane.WARNING)",
                      "state.incidentStore.recordPageEvidence", "RunIncidentEvidenceStore.files(directory)"):
            self.assertIn(token, manager)
        for token in ("MAX_RUN_PAGE_EVIDENCE_BYTES = 128L * 1024L * 1024L",
                      "MAX_CONTEXT_PAGE_EVIDENCE = 12", "MAX_PAGE_EVIDENCE_BYTES = 8L * 1024L * 1024L",
                      "includeText = false", "signature in pageSignatures", "writeAtomic(file, payload)",
                      "+ pageEvidenceFiles(runDirectory)"):
            self.assertIn(token, store)
        self.assertNotIn("limit = (limit / 2)", store)
        self.assertEqual(2, store.count("maxNodes = snapshot.nodes.size"))
        self.assertIn("NODE_FULL_PAYLOAD_BYTE_BUDGET", store)
        self.assertIn("RunIncidentEvidenceStore.pageEvidenceFiles(run).isEmpty()", history)
        self.assertIn("sourceFiles = RunIncidentEvidenceStore.files(run)", history)

class IncidentScreenshotCoverageTest(unittest.TestCase):
    def test_incident_creation_has_one_central_screenshot_attempt(self):
        source = SCREENSHOT_STORE.read_text(encoding="utf-8")
        self.assertIn("private val captureScreenshot: ((RunDiagnosticEvent) -> ByteArray?)?", source)
        self.assertIn("writeIncidentScreenshot(directory, event)", source)
        self.assertIn('private const val SCREENSHOT = "screenshot.png"', source)
        self.assertIn('private const val SCREENSHOT_STATUS = "screenshot_status.json"', source)
        self.assertIn('"CAPTURE_NOT_REGISTERED"', source)
        self.assertIn('"CAPTURE_FAILED"', source)
        self.assertIn('"WRITE_FAILED"', source)
        self.assertIn('"INCIDENT_TRIGGER_CAPTURED"', source)
        self.assertLess(
            source.index("writeIncidentScreenshot(directory, event)"),
            source.index("stats = stats.copy(captured = stats.captured + 1"),
        )

    def test_android_capture_is_registered_once_at_composition_root(self):
        manager = SCREENSHOT_MANAGER.read_text(encoding="utf-8")
        composition = SCREENSHOT_COMPOSITION.read_text(encoding="utf-8")
        self.assertIn("registerIncidentScreenshotCapture", manager)
        self.assertIn("RunIncidentEvidenceStore(", manager)
        self.assertIn("incidentScreenshotCapture?.invoke(event)", manager)
        self.assertEqual(1, composition.count("RunDiagnosticsManager.get(root.appContext).registerIncidentScreenshotCapture"))
        self.assertIn("captureActiveDisplay(expectedPackage, expectedActivity)", composition)
        self.assertIn("Bitmap.CompressFormat.PNG", composition)
        self.assertIn("CountDownLatch(1)", composition)
        self.assertIn("latch.await(25_000L, TimeUnit.MILLISECONDS)", composition)
        # Preserve the bounded platform wait but require isolation from the writer.
        self.assertIn("submitScreenshot(Runnable {", SCREENSHOT_STORE.read_text(encoding="utf-8"))
        self.assertIn("screenshotWorker.execute(task)", manager)
        self.assertIn("SynchronousQueue<Runnable>()", manager)
        self.assertIn("drainScreenshot(sealing = true)", SCREENSHOT_STORE.read_text(encoding="utf-8"))
        self.assertIn("scheduleScreenshotCommit(runId)", manager)

    def test_fault_page_candidate_and_source_missing_share_existing_admission(self):
        manager = SCREENSHOT_MANAGER.read_text(encoding="utf-8")
        composition = SCREENSHOT_COMPOSITION.read_text(encoding="utf-8")
        record = manager.split("private fun recordInternal(", 1)[1].split("private fun registerPendingPageTrigger(", 1)[0]
        self.assertLess(record.index("state.deduplicatedEvents++"), record.index("registerPendingPageTrigger(state, boundedEvent)"))
        self.assertIn("RunIncidentEvidencePolicy.hasPhysicalTriggerWindow(event)", manager)
        self.assertIn("RunIncidentEvidencePolicy.hasPhysicalTriggerWindow(event)", composition)
        self.assertIn("currentWindow,\n                    event.sequence) == event.sequence", composition)
        self.assertIn("OCR_SOURCE_SCREENSHOT_EVIDENCE", manager)
        self.assertIn("SOURCE_FRAME_QUEUE_ADMISSION_REJECTED", manager)
        expiry = manager.split("private fun scheduleIncidentExpiry(", 1)[1].split("private fun sealEvents(", 1)[0]
        self.assertIn("if (activeRun !== state || state.finishRequested) return@schedule", expiry)
        self.assertIn("hasQueueRoom(RunEventRollingStore.Lane.WARNING)", expiry)
        self.assertIn('RunIncidentEvidencePolicy.Lifecycle.isTerminal(RunIncidentEvidencePolicy.outcome(event, key))', manager)

    def test_ai_export_references_canonical_incident_screenshot(self):
        source = SCREENSHOT_EXPORT.read_text(encoding="utf-8")
        self.assertIn('File(incident, "screenshot.png")', source)
        self.assertIn('File(incident, "screenshot_status.json")', source)
        self.assertIn('"INCIDENT_TRIGGER"', source)
        self.assertIn('"INCIDENT_DIRECTORY"', source)
        self.assertIn('"INCIDENT_TRIGGER_CAPTURE"', source)


class InspectorLayoutEvidenceBoundaryTest(unittest.TestCase):
    """Historical inspector contracts, migrated from the fixed 19ab986 source."""
    # NodeBoundsContextMenuBoundaryTest#layoutExportUsesTheAutoJs6LayoutEnvelopeAndTextFreeNodeSnapshot
    def test_layoutExportUsesTheAutoJs6LayoutEnvelopeAndTextFreeNodeSnapshot(self):
        exporter = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/NodeLayoutSnapshotExporter.kt").read_text(encoding="utf-8")
        self.assertTrue((".layout.json" in exporter))
        for key in ["version", "generator", "capturedAt", "root", "children", "bounds", "fullId", "textCapture"]:
            self.assertTrue(("\"" + str(key) + "\"" in exporter), "Missing layout export field: " + str(key))
        self.assertTrue(("put(\"text\", \"\")" in exporter))
        self.assertTrue(("getExternalFilesDir(\"layouts\")" in exporter))

    # InspectorSearchBoundaryTest#textIsEphemeralForSearchAndStrippedFromSavedLayout
    def test_textIsEphemeralForSearchAndStrippedFromSavedLayout(self):
        useCase = (ROOT / "app/src/main/java/com/freedom/application/monitor/GlobalNodeLayoutVisualizationUseCase.kt").read_text(encoding="utf-8")
        exporter = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/NodeLayoutSnapshotExporter.kt").read_text(encoding="utf-8")
        self.assertTrue(("textCapture = NodeTextCapture.EPHEMERAL" in useCase))
        self.assertTrue(("put(\"textCapture\", \"NONE\")" in exporter))
        self.assertTrue(("put(\"text\", \"\")" in exporter))
        self.assertTrue(("put(\"desc\", JSONObject.NULL)" in exporter))


class FloatingWindowExportBoundaryTest(unittest.TestCase):
    """Preserve historical floating window contracts from 19ab986."""
    # FloatingWindowLifecycleBoundaryTest#runRecordsZipExportRemainsIndependentOfTheFloatingWindow
    def test_runRecordsZipExportRemainsIndependentOfTheFloatingWindow(self):
        records = (ROOT / "app/src/main/java/com/freedom/ui/logs/LogRecordsDialog.kt").read_text(encoding="utf-8")
        activity = (ROOT / "app/src/main/java/com/freedom/MainActivity.kt").read_text(encoding="utf-8")
        recordsEntry = activity.split("private fun showCollectionExportActions()", 1)[-1].split("private fun showCombinedExportActions()", 1)[0]
        logExport = activity.split("private fun confirmCombinedExport(", 1)[-1].split("private fun confirmStopCurrentRunAndExport(", 1)[0]
        bundleExport = activity.split("private fun beginSessionSampleExport(", 1)[-1].split("private fun launchSessionSampleSavePicker(", 1)[0]
        picker = activity.split("private fun launchSessionSampleSavePicker(", 1)[-1].split("private fun exportSessionSampleArchive(", 1)[0]
        self.assertTrue(("fun stylePrimaryExportButton(" in records))
        self.assertTrue(("intArrayOf(FreedomUi.LIME_DARK, FreedomUi.FOREST)" in records))
        self.assertTrue(("cornerRadius = dp(11).toFloat()" in records))
        self.assertTrue(("view.typeface = Typeface.DEFAULT_BOLD" in records))
        self.assertTrue(("view.setTextColor(Color.WHITE)" in records))
        self.assertTrue(("primary = true" in recordsEntry))
        self.assertFalse(("launchLogExport()" in activity))
        self.assertTrue(("monitorRepository.snapshotDisplayLogsForExport()" in logExport))
        self.assertTrue(("beginSessionSampleExport(archives, includeAllDiagnostics = true, displayLogs = snapshot)" in logExport))
        self.assertTrue(("recentLogText = displayLogs?.let { LogTextFormatter.buildOptionalLogExportContent(it.records) }" in bundleExport))
        formatter = (ROOT / "app/src/main/java/com/freedom/ui/logs/LogTextFormatter.kt").read_text(encoding="utf-8")
        self.assertIn("records.takeIf { it.isNotEmpty() }?.let(::buildLogExportContent)", formatter)
        self.assertIn("RunLogBudgetPolicy::redactSensitivePayload", formatter)
        self.assertTrue(("SessionSampleArchiveManager.createExportBundle(" in bundleExport))
        self.assertTrue(("withSealedHistory = diagnostics::withSealedHistoryForExport" in bundleExport))
        fresh = bundleExport.split("private fun retryPendingSessionSampleExport()", 1)[0]
        retry = bundleExport.split("private fun retryPendingSessionSampleExport()", 1)[1]
        fresh_order = [fresh.index(token) for token in (
            "SessionSampleArchiveManager.createExportBundle(",
            "SessionSampleArchiveManager.savePendingExport(combinedArchive, receipt)",
            "exportDisplayWatermark = displayLogs?.let { combinedArchive.name to it.copy(records = emptyList()) }",
            "result.onSuccess {", "launchSessionSampleSavePicker(it)")]
        self.assertEqual(sorted(fresh_order), fresh_order)
        self.assertLess(retry.index("SessionSampleArchiveManager.loadPendingExport(exportTransactionDirectory())"),
                        retry.index("result.onSuccess(::launchSessionSampleSavePicker)"))
        self.assertNotIn("createExportBundle(", retry)
        self.assertNotIn("prepareFreshExport(", retry)
        self.assertIn("export: SessionSampleArchiveManager.PendingExport", picker)
        self.assertIn("pendingSessionSampleExportName = export.archive.name", picker)
        self.assertIn("activePickerExportName = export.archive.name", picker)
        self.assertTrue(("Intent.ACTION_CREATE_DOCUMENT" in picker))
        self.assertTrue(("type = \"application/zip\"" in picker))
        self.assertTrue(("startActivityForResult(intent, REQUEST_EXPORT_SESSION_SAMPLES)" in picker))
        self.assertFalse(("导出运行诊断 ZIP" in recordsEntry))
        self.assertFalse(("导出完整采集归档 ZIP" in recordsEntry))
        self.assertTrue(("综合导出 ZIP" in recordsEntry))
        combinedEntry = recordsEntry
        self.assertTrue(("primary = true\n                ) { showCombinedExportActions() }" in combinedEntry))
        self.assertTrue(((len(recordsEntry.split("CollectionExportDialog.Action(")) - 1) == 1))
        self.assertFalse(("showArchiveExportActions()" in activity))
        self.assertFalse(("launchNodeDumpExport()" in recordsEntry))
        self.assertFalse(("private fun launchNodeDumpExport(" in activity))
        self.assertFalse(("LogRecordsDialog.show(" in activity))
        self.assertFalse(("diagnostics.latestReportText()" in activity))
        self.assertFalse(("MonitorOverlay" in logExport))
        self.assertFalse(("MonitorOverlay" in bundleExport))
        self.assertFalse(("MonitorOverlay" in picker))
        self.assertFalse(("导出 TXT" in records))
        self.assertFalse(("导出运行日志 TXT" in activity))
        self.assertFalse(("REQUEST_EXPORT_LOGS" in activity))
        self.assertFalse(("pendingLogExportContent" in activity))
        _, export_start, export_tail = activity.partition("private fun exportSessionSampleArchive(")
        self.assertTrue(export_start, "The live archive export callback must exist")
        result_callback = '\n    @Deprecated("Use the document picker result to write the selected URI")\n    override fun onActivityResult('
        saveResult, export_end, _ = export_tail.partition(result_callback)
        self.assertTrue(export_end, "The activity result callback must follow archive export")
        save_code = mask_kotlin_non_code(saveResult)
        self.assertTrue(0 <= save_code.find("SessionSampleArchiveManager.loadPendingExport(")
                        < save_code.find("SessionSampleArchiveManager.writePendingExport(")
                        < save_code.find("contentResolver.openOutputStream(destinationUri,")
                        < save_code.find("written = true")
                        < save_code.find("contentResolver.openInputStream(destinationUri)")
                        < save_code.find("cleanupAfterVerifiedExport(")
                        < save_code.find("verified = true")
                        < save_code.find("clearExportedDisplayLogs(")
                        < save_code.find("SessionSampleArchiveManager.discardPendingExport("),
                        "Restore, write, readback, verified cleanup, log clearing and retry-slot release must all exist in order")


class FloatingCollectionExportBoundaryTest(unittest.TestCase):
    """Floating entry protection preserved from 19ab986."""
    # FloatingActionEntryPointBoundaryTest#collectionExportWaitsForActiveRunSealingBeforeOfferingSafExport
    def test_collectionExportWaitsForActiveRunSealingBeforeOfferingSafExport(self):
        main = (ROOT / "app/src/main/java/com/freedom/MainActivity.kt").read_text(encoding="utf-8")
        archiveManager = (ROOT / "app/src/main/java/com/freedom/ui/logs/SessionSampleArchiveManager.kt").read_text(encoding="utf-8")
        self.assertTrue(("停止当前采集、封存后综合导出" in main))
        self.assertTrue(("等待当前采集封存后综合导出" in main))
        self.assertTrue(("confirmStopCurrentRunAndExport(activeRunIds)" in main))
        self.assertTrue(("targetRunIds = activeRunIds" in main))
        self.assertTrue(("onSealed = onSealed" in main))
        self.assertTrue(("confirmCombinedExport(listSessionSampleArchives())" in main))
        self.assertTrue(("SessionSampleArchiveManager.listSealedArchives(runsDirectory)" in main))
        self.assertTrue(("SessionSampleArchiveManager.listActiveRunIds(runsDirectory)" in main))
        self.assertTrue(("Intent.ACTION_CREATE_DOCUMENT" in main))
        self.assertTrue(("fun listSealedArchives(" in archiveManager))
        self.assertTrue(("File(runsDirectory, runId).isDirectory" in archiveManager))

    # FloatingActionEntryPointBoundaryTest#collectionExportUsesTheExistingRuntimeLogRepositoryWithoutLiveLogWindows
    def test_collectionExportUsesTheExistingRuntimeLogRepositoryWithoutLiveLogWindows(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt").read_text(encoding="utf-8")
        main = (ROOT / "app/src/main/java/com/freedom/MainActivity.kt").read_text(encoding="utf-8")
        dialog = (ROOT / "app/src/main/java/com/freedom/ui/logs/LogRecordsDialog.kt").read_text(encoding="utf-8")
        home = (ROOT / "app/src/main/java/com/freedom/ui/config/ConfigurationHome.kt").read_text(encoding="utf-8")
        self.assertFalse(("FloatingRunLogWindow" in overlay))
        self.assertFalse(("LogRecordsDialog.show(" in main))
        self.assertFalse(("diagnostics.latestReportText()" in main))
        self.assertFalse(("onShowDiagnosticReport" in dialog))
        self.assertFalse(("onCleared" in dialog))
        self.assertFalse(("launchLogExport()" in main))
        self.assertTrue(("beginSessionSampleExport(archives, includeAllDiagnostics = true, displayLogs = snapshot)" in main))
        self.assertTrue(("monitorRepository.snapshotDisplayLogsForExport()" in main))
        self.assertTrue(("onCollectionExport = ::showCollectionExportActions" in main))
        self.assertTrue(("callbacks.onCollectionExport()" in home))
        self.assertTrue(("stylePrimaryExportButton" in dialog))


class FloatingCollectionIntentBoundaryTest(unittest.TestCase):
    # FloatingActionEntryPointBoundaryTest#floatingCollectionExportActionTargetsMainActivityThroughItsExistingIntentContract
    def test_floatingCollectionExportActionTargetsMainActivityThroughItsExistingIntentContract(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt").read_text(encoding="utf-8")
        menuFactory = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlayMenuViewFactory.kt").read_text(encoding="utf-8")
        main = (ROOT / "app/src/main/java/com/freedom/MainActivity.kt").read_text(encoding="utf-8")
        actions = (ROOT / "app/src/main/java/com/freedom/adapters/android/MonitorActions.kt").read_text(encoding="utf-8")
        menu = menuFactory.split("fun create(context: Context): FrameLayout", 1)[-1].split("/** Places the two icon-only actions", 1)[0]
        self.assertTrue("R.drawable.ic_floating_visualizer" in menu)
        self.assertTrue("R.drawable.ic_floating_export" in menu)
        self.assertTrue("openCollectionExport(context)" in menu)
        self.assertFalse("R.drawable.ic_floating_logs" in menu)
        self.assertFalse("requestGlobalNodeLayoutBounds(context)" in menu.split("ic_floating_export", 1)[-1].split("menu.addView(", 1)[0])
        self.assertTrue("Intent(MonitorActions.ACTION_OPEN_CAPTURE_EXPORT)" in overlay)
        self.assertTrue("setClassName(app.packageName, \"${app.packageName}.MainActivity\")" in overlay)
        self.assertTrue("Intent.FLAG_ACTIVITY_NEW_TASK" in overlay)
        self.assertTrue("Intent.FLAG_ACTIVITY_CLEAR_TOP" in overlay)
        self.assertTrue("Intent.FLAG_ACTIVITY_SINGLE_TOP" in overlay)
        self.assertTrue("enqueueFloatingAction(intent)" in main)
        self.assertTrue("MonitorActions.ACTION_OPEN_CAPTURE_EXPORT -> showCollectionExportActions()" in main)
        self.assertTrue("const val ACTION_OPEN_CAPTURE_EXPORT" in actions)


class HistoricalAdapterA09BoundaryTest(unittest.TestCase):
    # ArchitectureBoundaryTest#avatarScreenshotDiagnosticsCannotWriteIdentityBlockCache
    def test_avatarScreenshotDiagnosticsCannotWriteIdentityBlockCache(self):
        imageStore = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/MomoChatSampleImageStore.kt").read_text(encoding="utf-8")
        self.assertTrue(("visualConflictCandidate" in imageStore), "Avatar difference evidence must remain observable")
        self.assertFalse(("blockSessionIdentityKey" in imageStore), "Screenshot diagnostics cannot quarantine a business identity")
        self.assertFalse(("BLOCKED_NAME_ONLY_IDENTITY" in imageStore), "A visual warning is not a confirmed identity conflict")

    # ArchitectureBoundaryTest#serviceDelegatesWindowPreviewAndLogResponsibilitiesToAndroidAdapters
    def test_serviceDelegatesWindowPreviewAndLogResponsibilitiesToAndroidAdapters(self):
        service = (ROOT / "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt")
        source = service.read_text(encoding="utf-8")
        compositionRootSource = (ROOT / "app/src/main/java/com/freedom/app/AppCompositionRoot.kt").read_text(encoding="utf-8")
        formatter = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AccessibilityEventFormatter.kt")
        formatterSource = formatter.read_text(encoding="utf-8")
        workflow = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt")
        workflowSource = workflow.read_text(encoding="utf-8")
        runtimeAdapter = (ROOT / "app/src/main/java/com/freedom/adapters/runtime/android/AccountBrowseModeRuntimeAdapter.kt")
        runtimeAdapterSource = runtimeAdapter.read_text(encoding="utf-8")
        previewScheduler = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidMonitorPreviewScheduler.kt")
        previewSchedulerSource = previewScheduler.read_text(encoding="utf-8")
        logPresenter = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidMonitorLogPresenter.kt")
        logPresenterSource = logPresenter.read_text(encoding="utf-8")
        self.assertFalse(("currentTargetActivityClass" in source), "Service must not own current target Activity state")
        self.assertFalse(("scanQueued" in source) or ("scanRunnable" in source), "Service must not own the scan Runnable or queue state")
        self.assertFalse(("private fun scheduleBrowseScan" in source), "Service must not own the scan scheduling implementation")
        self.assertFalse(("packageManager.getApplicationInfo" in source), "Service must not duplicate PackageManager app-label resolution")
        self.assertTrue(("AndroidWindowContextTracker()" in compositionRootSource), "Accessibility composition root must create the shared Activity context tracker")
        self.assertTrue(len(re.findall("windowContextTracker\\.clearActivityClass\\(\\)", source + compositionRootSource)) == 3, "Activity context must be cleared at the same three established lifecycle boundaries across service and composition adapters")
        self.assertTrue(("AndroidMonitorPreviewScheduler(" in compositionRootSource), "Composition root must create the monitor preview scheduler")
        self.assertTrue(("AndroidMonitorLogPresenter(" in compositionRootSource), "Composition root must create the log/presentation bridge")
        self.assertTrue(("resolveAppLabel = appLabelResolver::resolve" in compositionRootSource) and ("appLabelResolver = appLabelResolver" in compositionRootSource), "Event pipeline and tree preview must share one app-label resolver")
        self.assertTrue(("DEFAULT_DEBOUNCE_MS = 350L" in previewSchedulerSource), "Preview scheduler must retain the 350ms debounce")
        self.assertTrue(("if (isBrowseRunActive()) scanActiveWindow()" in previewSchedulerSource), "Preview scheduler must recheck the browse-run gate at execution time")
        presenter_code = mask_kotlin_non_code(logPresenterSource)
        self.assertTrue(0 <= presenter_code.find("persistLog(") < presenter_code.find("refreshPresentation()"),
                        "Log presenter must refresh after persisting a log; both calls must exist")
        self.assertTrue(("HH:mm:ss.SSS" in logPresenterSource), "Log presenter must preserve the existing millisecond timestamp format")
        self.assertTrue(("fun sourceDetails(source: AccessibilitySourceSnapshot?)" in formatterSource), "Central formatter must own immutable source details")
        self.assertFalse(("private fun accessibilitySourceDetails" in (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityEventPipeline.kt").read_text(encoding="utf-8")), "Pipeline must not contain a second source-details formatter")
        self.assertFalse(("accessibilitySourceDetails(" in workflowSource), "AccountBrowse workflow must not contain a second source-details formatter")
        self.assertTrue(("AccessibilityEventFormatter.sourceDetails(event.source)" in workflowSource), "Workflow must use the shared source-details formatter")
        self.assertTrue(("AccessibilityEventFormatter.sourceDetails(event.source)" in runtimeAdapterSource), "Runtime adapter must use the shared source-details formatter")
