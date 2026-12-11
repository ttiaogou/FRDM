#!/usr/bin/env python3
"""OBS T14: remove only observation and its actual integration in a detached worktree."""
from pathlib import Path
import json
import re
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[4]
sys.path.insert(0, str(ROOT / "tools/architecture"))
import verify


def run(root, *args):
    print("+", " ".join(args), flush=True)
    subprocess.run(args, cwd=root, check=True)


def edit(root, name, old, new):
    path = root / name
    source = path.read_text(encoding="utf-8")
    assert source.count(old) == 1, f"OBS retirement anchor changed: {name}: {old[:80]!r}"
    path.write_text(source.replace(old, new, 1), encoding="utf-8")


def strip_lines(root, name, predicate):
    path = root / name
    text = path.read_text(encoding="utf-8")
    path.write_text("".join(line for line in text.splitlines(keepends=True)
                            if not predicate(line)), encoding="utf-8")


def replace_span(root, name, start, end, replacement=""):
    path = root / name
    source = path.read_text(encoding="utf-8")
    assert source.count(start) == 1 and source.count(end) == 1, (name, start, end)
    a = source.index(start)
    b = source.index(end, a + len(start))
    path.write_text(source[:a] + replacement + source[b:], encoding="utf-8")


def retire_specialized_bridges(root, ledger):
    """Remove specialized evidence channels in the detached tree, not production."""
    # These are exact old/new source anchors, never a broad regex deletion.
    steps = [
        ["edit","accessibility/api/AccessibilityTypes.kt","enum class CapturePurpose { BUSINESS, FAULT_EVIDENCE }","enum class CapturePurpose { BUSINESS }"],
        ["cut","accessibility/api/AccessibilityTypes.kt","data class AccessibilityFaultScreenshot(","/** Fault reads need the actual platform permission",""],
        ["cut","accessibility/api/AccessibilityTypes.kt","/** Fault reads need the actual platform permission","/** Obtain the single platform contract","/** The remaining business capture requires the exact detached platform scope. */\ninternal fun AccessibilityStatus.sameCaptureScope(expected: AccessibilityStatus, purpose: CapturePurpose): Boolean =\n    this == expected\n\n"],
        ["edit","accessibility/api/AccessibilityTypes.kt","    /** Business reads specify a window. Fault reads select the live authorized target\n     * inside the same bounded traversal, without a preceding business query. */","    /** Business reads specify the current detached window. */"],
        ["edit","accessibility/api/AccessibilityTypes.kt","    /** One bounded platform image request. A business request supplies its exact\n     * window and region. Fault evidence selects the current configured target inside\n     * the same capture operation; the optional callback reports the selected window. */","    /** One bounded business image request with an exact window and region. */"],
        ["edit","accessibility/query/ReadBudget.kt","    private val faultScreenshot = AtomicBoolean(false)\n    private val faultNodes = AtomicBoolean(false)\n",""],
        ["cut","accessibility/query/ReadBudget.kt","        // Fault reads already run on the independent bounded evidence workers.","        if (slot != null) {","        val slot = if (screenshotRequest) screenshot else null\n"],
        ["edit","accessibility/query/ReadBudget.kt"," * business screenshots, fault screenshots and fault trees have independent single-in-flight slots."," * business screenshots have independent single-in-flight slots."],
        ["edit","accessibility/service/FreedomAccessibilityService.kt","            // Fault tree failures are reported with the actual scene part; avoid\n            // submitting a duplicate ordinary query diagnostic before evidence handoff.\n            if (screenshotRequest || purpose == CapturePurpose.FAULT_EVIDENCE) return result","            if (screenshotRequest) return result"],
        ["edit","accessibility/service/FreedomAccessibilityService.kt","                        (purpose == CapturePurpose.FAULT_EVIDENCE ||\n                            connection.snapshot().interruptCount == scope.interruptCount &&\n                                revisionSource.get() == revision)","                        connection.snapshot().interruptCount == scope.interruptCount &&\n                        revisionSource.get() == revision"],
        ["edit","accessibility/service/FreedomAccessibilityService.kt","            // A topology notification alone does not establish loss of fault target scope.\n            // Verify real target identity and geometry, not overlap. Business scope remains exact.\n",""],
        ["edit","accessibility/query/WindowQuery.kt","private fun packageOf(window: AccessibilityWindowInfo, requireWindowIdentity: Boolean = false): String?","private fun packageOf(window: AccessibilityWindowInfo): String?"],
        ["edit","accessibility/query/WindowQuery.kt","            // The fault path replaces its redundant second lookup with proof of\n            // root identity in the first lookup. Do not accept a mismatched root.\n            if (requireWindowIdentity && root.windowId != window.id) null\n            else root.packageName?.toString()","            root.packageName?.toString()"],
        ["edit","accessibility/query/WindowQuery.kt","    fun activeWindow(recheck: Boolean = true): AccessibilityReadResult<WindowSnapshot> {\n        val budget = if (recheck) ReadBudget()\n            else ReadBudget(maxNanos = 1_500_000_000L, detailed = true)","    fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {\n        val budget = ReadBudget()"],
        ["edit","accessibility/query/WindowQuery.kt","val pkg = packageOf(window, requireWindowIdentity = !recheck)","val pkg = packageOf(window)"],
        ["edit","accessibility/query/WindowQuery.kt","            // A standalone business read must verify its detached snapshot. For a\n            // current fault screenshot, selection is already the pre-capture proof.\n            if (recheck && !verifyReadWindow(value))","            if (!verifyReadWindow(value))"],
        ["edit","accessibility/query/WindowQuery.kt","        allowVisualization: Boolean,\n        faultEvidence: Boolean = false\n    ): AccessibilityReadResult<Unit> {\n        // Fault screenshot validation reads a bounded window list, not a lightweight\n        // business action query. Preserve the latter's original budget unchanged.\n        val budget = if (faultEvidence) ReadBudget(maxNanos = 1_500_000_000L, detailed = true)\n            else ReadBudget()","        allowVisualization: Boolean\n    ): AccessibilityReadResult<Unit> {\n        val budget = ReadBudget()"],
        ["cut","accessibility/query/WindowQuery.kt","            val before = if (faultEvidence) emptyList() else list.map(::stamp)","            if (!matches(current) || !contains(current.bounds, area))","            val before = list.map(::stamp)\n            val target = list.firstOrNull { it.id == expected.windowId && it.isActive }\n                ?: return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)\n            val current = stamp(target)\n            fun matches(value: WindowStamp) = snapshot(value) == expected\n            if (!isCurrent()) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)\n            val actualPackage = packageOf(target)\n            if (actualPackage != targetPackage || expected.packageName != targetPackage)\n                return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)\n"],
        ["edit","accessibility/query/WindowQuery.kt","                    return@withWindows AccessibilityReadResult.Rejected(\n                        if (faultEvidence) checkNotNull(budget.reason) else ReadRejection.STALE)","                    return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)"],
        ["edit","accessibility/query/WindowQuery.kt","            val verified = if (!faultEvidence) verify(before, list.size, listOf(expected.windowId))\n            else isCurrent()","            val verified = verify(before, list.size, listOf(expected.windowId))"],
        ["cut","accessibility/query/WindowQuery.kt","    /** Select the current fault target within the existing screenshot operation.","    fun nodeSnapshot(","    /** Business capture retains the exact detached-window and region contract. */\n    fun captureWindow(\n        expected: WindowSnapshot?,\n        region: ScreenBounds?,\n        purpose: CapturePurpose,\n        onWindowSelected: (WindowSnapshot) -> Unit,\n        stillOwned: () -> Boolean\n    ): AccessibilityReadResult<WindowImage> {\n        if (expected == null || region == null)\n            return AccessibilityReadResult.Rejected(ReadRejection.STALE, captureStage = CaptureStage.READ_ADMISSION)\n        onWindowSelected(expected)\n        return captureScreenshot(service, expected, region, { isCurrent() && stillOwned() }) {\n            validateWindow(expected, region, checkObstructions = false, allowVisualization = false)\n        }\n    }\n\n"],
        ["edit","accessibility/query/WindowQuery.kt","        val faultEvidence = purpose == CapturePurpose.FAULT_EVIDENCE\n        if (faultEvidence != (windowId == null))","        if (windowId == null)"],
        ["edit","accessibility/query/WindowQuery.kt","val window = prefix.firstOrNull { if (faultEvidence) it.isActive else it.id == windowId }","val window = prefix.firstOrNull { it.id == windowId }"],
        ["edit","accessibility/query/WindowQuery.kt","                // Do not turn a safely read subset into a complete current tree.\n                // The service still rejects loss of the actual authorized scope.\n                if (faultEvidence && isCurrent())\n                    return@withWindows AccessibilityReadResult.Partial(value, ReadRejection.STALE)\n",""],
        ["edit","accessibility/screenshot/ScreenshotCapture.kt","    validateBefore: Boolean,\n",""],
        ["edit","accessibility/screenshot/ScreenshotCapture.kt","    if (validateBefore) {\n        val validation = validate()\n        if (validation !is AccessibilityReadResult.Success)\n            return when (validation) {\n                is AccessibilityReadResult.Rejected -> validation.copy(captureStage = CaptureStage.PRE_CAPTURE)\n                is AccessibilityReadResult.Partial -> fail(validation.reason, CaptureStage.PRE_CAPTURE)\n                is AccessibilityReadResult.Success -> error(\"unreachable\")\n            }\n    }","    val preValidation = validate()\n    if (preValidation !is AccessibilityReadResult.Success)\n        return when (preValidation) {\n            is AccessibilityReadResult.Rejected -> preValidation.copy(captureStage = CaptureStage.PRE_CAPTURE)\n            is AccessibilityReadResult.Partial -> fail(preValidation.reason, CaptureStage.PRE_CAPTURE)\n            is AccessibilityReadResult.Success -> error(\"unreachable\")\n        }"],
        ["edit","runtime/test/RuntimePageObservationTest.kt","        val faultWindowSelections = AtomicInteger()\n",""],
        ["cut","runtime/test/RuntimePageObservationTest.kt","            val selected = if (purpose == CapturePurpose.FAULT_EVIDENCE) {","            onWindowSelected?.invoke(selected)","            assertNotNull(region)\n            val selected = requireNotNull(expected)\n"],
        ["cut","runtime/test/RuntimePageObservationTest.kt","            if (purpose == CapturePurpose.FAULT_EVIDENCE) {","            val node = NodeSnapshot(","            assertEquals(window.windowId, windowId)\n"],
        ["cut","runtime/test/RuntimePageObservationTest.kt","            val readsBeforeFault = source.reads.get()","    @Test fun failedReadInvalidatesOldPageAndRecoversFromEvent()","            assertTrue(source.capturePurposes.isEmpty())\n            assertTrue(facts.last { it.kind == RuntimeFactKind.PAGE_FAULT }.faultConfirmed)\n            runtime.capturePage(lease, consumer.pages.last(), source.window.bounds)\n            assertEquals(listOf(CapturePurpose.BUSINESS), source.capturePurposes)\n        }\n    }\n\n"],
        ["edit","runtime/test/RuntimeAuthorizationTest.kt","import com.freedom.accessibility.api.readFaultScreenshot\n",""],
        ["edit","runtime/test/RuntimeAuthorizationTest.kt","            assertEquals(source.window, source.readFaultScreenshot(requireNotNull(fault.faultContext)).window)\n            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)\n            val later = source.readFaultScreenshot(requireNotNull(fault.faultContext))\n            assertNotNull(later.window)\n            assertNull(later.pageVersion)","            assertNotNull(fault.faultContext)"],
        ["cut","runtime/test/RuntimeAuthorizationTest.kt","            val scene = source.readFaultScreenshot(requireNotNull(fact.faultContext))","            val count = facts.count { it.kind == RuntimeFactKind.PAGE_FAULT }","            assertNotNull(fact.faultContext)\n            assertNotNull(fact.pageSnapshot)\n            assertEquals(0, called)\n            runtime.reportPageFact(lease, \"RETURN_CONTROL_UNAVAILABLE\", faultConfirmed = true)\n            assertNotNull(facts.last { it.kind == RuntimeFactKind.PAGE_FAULT }.faultContext)\n            runtime.stop()\n            assertEquals(0, called)\n"],
        ["edit","runtime/test/RuntimeAuthorizationTest.kt","            assertEquals(source.window, source.readFaultScreenshot(requireNotNull(late.faultContext)).window)\n",""],
        ["edit","accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityQueryTest.kt","            // Business reads and business screenshots cannot block fault screenshots.\n            // Each purpose remains bounded; no second platform implementation.","            // Business queries and screenshots retain independent bounded admission."],
        ["cut","accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityQueryTest.kt","                    assertEquals(AccessibilityReadResult.Success(4),\n                        admission.run(screenshotRequest = true, purpose = CapturePurpose.FAULT_EVIDENCE)","                    AccessibilityReadResult.Success(5)\n                })",""],
        ["cut","accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityQueryTest.kt","        assertTrue(runCatching {\n            admission.run<Int>(screenshotRequest = true, purpose = CapturePurpose.FAULT_EVIDENCE)","    @Test fun foreignUnknownAndWrongWindowNodesCannotEnterTargetSnapshot()","    }\n\n"],
        ["cut","accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityQueryTest.kt","        assertTrue(later.sameCaptureScope(expected, CapturePurpose.FAULT_EVIDENCE))","    @Test fun captureRetainsPurposeSpecificTargetRevisionContract()","        assertFalse(later.sameCaptureScope(expected, CapturePurpose.BUSINESS))\n        assertFalse(expected.copy(authorization = AccessibilityAuthorization.NOT_GRANTED)\n            .sameCaptureScope(expected, CapturePurpose.BUSINESS))\n        assertFalse(expected.copy(target = AccessibilityTarget(\"com.example.other\"))\n            .sameCaptureScope(expected, CapturePurpose.BUSINESS))\n        assertFalse(expected.copy(connectionGeneration = 2)\n            .sameCaptureScope(expected, CapturePurpose.BUSINESS))\n    }\n\n"],
        ["edit","accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityQueryTest.kt","        // Fault read scope ignores topology notifications, but business scope does not.\n",""],
        ["edit","accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityQueryTest.kt","        assertTrue(expected.copy(windowTopologyRevision = 8).sameCaptureScope(expected, CapturePurpose.FAULT_EVIDENCE))\n",""],
        ["cut","accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityQueryTest.kt","            assertEquals(AccessibilityReadResult.Success(4),\n                admission.run(purpose = CapturePurpose.FAULT_EVIDENCE)","        } finally {\n            drain.countDown()",""],
        ["cut","accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityDiagnosticsTest.kt","        val noTarget = AccessibilityReadResult.Rejected(ReadRejection.NO_WINDOW, captureStage = CaptureStage.TARGET_WINDOW)","        diagnostics.install { error(\"observer unavailable\") }",""],
        ["edit","accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityDiagnosticsTest.kt","diagnostics.captureRejected(scope, CapturePurpose.FAULT_EVIDENCE, 9, rejection)","diagnostics.captureRejected(scope, CapturePurpose.BUSINESS, 9, rejection)"],
        ["cut","tools/architecture/verify.py","    node_reader = api.split(\"fun AccessibilityClient.readFaultNodes(\", 1)","    runtime = code_without_comments((root / RUNTIME_IMPL).read_text(encoding=\"utf-8\"))","    assert not re.search(r\"\\b(?:readFaultNodes|readFaultScreenshot|FAULT_EVIDENCE)\\b\", api), \"Retired capture capability survived\"\n    query = code_without_comments((root / ACC_QUERY).read_text(encoding=\"utf-8\"))\n    capture = query.split(\"fun captureWindow(\", 1)[1].split(\"fun nodeSnapshot(\", 1)[0]\n    assert capture.count(\"captureScreenshot(\") == 1 and \"checkObstructions = false\" in capture\n    assert \"validateWindow(expected, region\" in capture, \"Business screenshot target proof must remain\"\n    assert query.count(\"captureNodeTree(\") == 1, \"Duplicate node traversal entry\"\n    budget = code_without_comments((root / \"accessibility/query/ReadBudget.kt\").read_text(encoding=\"utf-8\"))\n    assert not re.search(r\"\\b(?:faultNodes|faultScreenshot|FAULT_EVIDENCE)\\b\", budget)\n"],
        ["cut","tools/architecture/test_module_boundaries.py","        api = (root / \"accessibility/api/AccessibilityTypes.kt\").read_text(encoding=\"utf-8\")\n        fault = api.split(\"fun AccessibilityClient.readFaultScreenshot(\", 1)[1]","        host = (root / \"app/src/main/java/com/freedom/FreedomApplication.kt\").read_text(encoding=\"utf-8\")","        api = (root / \"accessibility/api/AccessibilityTypes.kt\").read_text(encoding=\"utf-8\")\n        for retired in (\"readFaultScreenshot(\", \"readFaultNodes(\", \"FAULT_EVIDENCE\"):\n            self.assertNotIn(retired, api)\n        self.assertEqual(1, capture.count(\"captureScreenshot(\"))\n        self.assertIn(\"validateWindow(expected, region\", capture)\n        self.assertEqual(1, query.count(\"captureNodeTree(\"))\n        budget = (root / \"accessibility/query/ReadBudget.kt\").read_text(encoding=\"utf-8\")\n        for retired in (\"faultScreenshot\", \"faultNodes\", \"FAULT_EVIDENCE\"):\n            self.assertNotIn(retired, budget)\n"],
        ["cut","ocr/src/main/java/com/freedom/ocr/OcrManager.kt","/** The pipe is owned by the host request, not by identity strings supplied by its peer. */","/** Decode the existing bounded textual diagnostic wire/host callbacks only at their boundary. */",""],
        ["edit","ocr/src/main/java/com/freedom/ocr/OcrManager.kt","/** Decode the existing bounded textual diagnostic wire/host callbacks only at their boundary. */","/** Decode existing bounded host callbacks only at their boundary. */"],
        ["cut","ocr/src/main/java/com/freedom/ocr/OcrManager.kt","    // The stable plugin wire also carries performance for empty results, which have no extras.","    return OcrDiagnosticEvent(",""],
        ["edit","ocr/src/main/java/com/freedom/ocr/OcrManager.kt","        performanceFields = performance,\n",""],
        ["edit","ocr/src/main/java/com/freedom/ocr/OcrManager.kt","    val pluginRequestOffsetMs: Long? = null,\n",""],
        ["cut","ocr/src/main/java/com/freedom/ocr/OcrManager.kt","                        val diagnosticChannel = if (binderCallStartedAt == null) null else runCatching {","                        val result = try {",""],
        ["cut","ocr/src/main/java/com/freedom/ocr/OcrManager.kt","                            diagnosticChannel?.let {","                            // The call uses exactly the leased, verified proxy.",""],
        ["edit","ocr/src/main/java/com/freedom/ocr/OcrManager.kt","                            runCatching { options.extras?.remove(OcrPluginContract.EXTRA_DIAGNOSTIC_WRITE_FD) }\n                            runCatching { diagnosticChannel?.finishAsync(idleHandler) }\n",""],
        ["edit","ocr/src/main/java/com/freedom/ocr/OcrManager.kt","                                // Result extras and the pipe carry independent transport evidence.","                                // Preserve v1 result extras independently of the retired transport."],
        ["edit","ocr-plugin-api/src/main/java/com/freedom/ocr/api/OcrPluginContract.kt","    const val CAPABILITY_DIAGNOSTIC_PIPE = \"com.freedom.ocr.capability.DIAGNOSTIC_PIPE\"\n    const val EXTRA_DIAGNOSTIC_WRITE_FD = \"com.freedom.ocr.extra.DIAGNOSTIC_WRITE_FD\"\n",""],
        ["edit","ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt","import com.freedom.ocr.plugin.runtime.OcrPluginDiagnosticRelay as Log","import android.util.Log"],
        ["edit","ocr-plugin/src/main/java/com/freedom/ocr/plugin/model/OcrModelManager.kt","import com.freedom.ocr.plugin.runtime.OcrPluginDiagnosticRelay as Log","import android.util.Log"],
        ["edit","ocr-plugin/src/main/java/com/freedom/ocr/plugin/runtime/OcrEngineHolder.kt","import com.freedom.ocr.plugin.runtime.OcrPluginDiagnosticRelay as Log","import android.util.Log"],
        ["edit","ocr-plugin/src/main/java/com/paddle/ocr/engine/ORTSessionManager.kt","import com.freedom.ocr.plugin.runtime.OcrPluginDiagnosticRelay as Log","import android.util.Log"],
        ["edit","ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt","                putBoolean(OcrPluginContract.CAPABILITY_DIAGNOSTIC_PIPE, true)\n",""],
        ["edit","ocr/src/test/java/com/freedom/ocr/OcrHostContractTest.kt","import com.freedom.ocr.api.OcrPluginDiagnosticWire\n",""],
        ["cut","ocr/src/test/java/com/freedom/ocr/OcrHostContractTest.kt","        assertTrue(OcrPluginDiagnosticWire.encode(\"INFO\", 5, \"OCR_ENGINE_STARTED\") != null)","        val decodeKey = OcrPerformanceDiagnostics.numericFields.first",""],
        ["cut","ocr/src/test/java/com/freedom/ocr/OcrHostContractTest.kt","        // The v1 extras carrier and the optional pipe carry the same source measurements.","        val numbers = OcrPerformanceDiagnostics.numericFields.mapIndexed","        // Retain the v1 result extras contract independently of the retired pipe.\n"],
        ["cut","ocr/src/test/java/com/freedom/ocr/OcrHostContractTest.kt","        val events = mutableListOf<OcrDiagnosticEvent>()\n        val drain = OcrPluginDiagnosticDrain(100L)","        // No timer runs beside recognition;","        assertEquals(\"0\", extrasFields[\"decodeMs\"])\n        assertEquals(\"UNAVAILABLE\", extrasFields[\"recognitionMs\"])\n\n"],
        ["edit","tools/architecture/verify.py","        \"ocr-plugin-api/src/main/java/com/freedom/ocr/api/OcrPluginDiagnosticWire.kt\": {\"OcrPluginDiagnosticWire\"},\n",""],
    ]
    for operation, name, *args in steps:
        if operation == "edit":
            edit(root, name, *args)
        else:
            start, end, replacement = args
            path = root / name
            source = path.read_text(encoding="utf-8")
            assert source.count(start) == 1, (name, start)
            a = source.index(start)
            b = source.index(end, a + len(start))
            path.write_text(source[:a] + replacement + source[b:], encoding="utf-8")

    # Remove the two relay scopes while leaving their actual synchronized OCR work intact.
    name = "ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt"
    path = root / name
    source = path.read_text(encoding="utf-8")
    for start, end, close, old_return, new_return in [
        ("                Log.withRequest(requestId, options.extras) {\n",
         "                }\n            }\n    }\n\n    override fun onBind(",
         "                }\n", "return@withRequest results", "return@synchronized results"),
        ("            return Log.withEngineRequest(requestId) {\n",
         "            }\n        }\n    }\n\n    /** Called under engineLock,",
         "            }\n", "return@withEngineRequest traceStage", "return traceStage"),
    ]:
        assert source.count(start) == 1, (name, start)
        a = source.index(start)
        b = source.index(end, a + len(start))
        body = source[a + len(start):b]
        assert body.count(old_return) == 1
        body = "".join(line[4:] if line.startswith("    ") else line
                       for line in body.splitlines(keepends=True)).replace(old_return, new_return)
        source = source[:a] + body + source[b + len(close):]
    path.write_text(source, encoding="utf-8")

    # Delete only pure pipe tests; the mixed metrics test retains the actual v1 extras checks.
    name = "ocr/src/test/java/com/freedom/ocr/OcrHostContractTest.kt"
    for case in ["pluginPipeIdentityCannotOverrideOriginalHostRequestOrAttempt","emptyResultWirePreservesBoundedStageMetricsWithoutRawContent","diagnosticDrainKeepsElapsedTimeAndStopsAtTerminalFrame","diagnosticDrainReportsMissingTerminalAndRejectedFrames"]:
        path = root / name
        source = path.read_text(encoding="utf-8")
        start = "    @Test\n    fun " + case + "("
        assert source.count(start) == 1, (name, case)
        a = source.index(start)
        b = source.index("\n    }\n", a) + len("\n    }\n")
        path.write_text(source[:a] + source[b:], encoding="utf-8")

    for name in ["ocr/src/main/java/com/freedom/ocr/OcrPluginDiagnosticChannel.kt","ocr-plugin/src/main/java/com/freedom/ocr/plugin/runtime/OcrPluginDiagnosticRelay.kt","ocr-plugin-api/src/main/java/com/freedom/ocr/api/OcrPluginDiagnosticWire.kt"]:
        (root / name).unlink()
    for name, cases in {"runtime/test/RuntimePageObservationTest.kt":["faultCaptureReusesBoundaryStatusWithoutRepeatingPlatformGuard","faultScreenshotUsesCurrentAuthorizedWindowWithoutBusinessPageOrRetry","activeFaultTreeUsesLiveTargetWithoutBusinessWindowOrNodeCache"],"ocr/src/test/java/com/freedom/ocr/OcrHostContractTest.kt":["pluginPipeIdentityCannotOverrideOriginalHostRequestOrAttempt","emptyResultWirePreservesBoundedStageMetricsWithoutRawContent","diagnosticDrainKeepsElapsedTimeAndStopsAtTerminalFrame","diagnosticDrainReportsMissingTerminalAndRejectedFrames"]}.items():
        entry, = [entry for entry in ledger["gradle"] if entry["path"] == name]
        assert set(cases) <= set(entry["cases"]), (name, cases)
        entry["cases"] = [case for case in entry["cases"] if case not in cases]
        print("OBS detached-only retired bridge cases:", name, cases, flush=True)
    print("OBS detached-only mixed tests retain business, extras and safety assertions", flush=True)


def assert_specialized_bridges_absent(root):
    retired = re.compile("\\b(?:readFaultNodes|readFaultScreenshot|AccessibilityFaultScreenshot|AccessibilityFaultNodes|FAULT_EVIDENCE|faultNodes|faultScreenshot|OcrPluginDiagnosticRelay|OcrPluginDiagnosticChannel|OcrPluginDiagnosticDrain|OcrPluginDiagnosticWire|CAPABILITY_DIAGNOSTIC_PIPE|EXTRA_DIAGNOSTIC_WRITE_FD|pluginRequestOffsetMs|DIAGNOSTIC_PIPE)\\b")
    for name in verify.tracked_paths(root):
        if name.startswith(("docs/", "tools/architecture/")):
            continue
        path = root / name
        if path.is_file() and path.suffix in {".kt", ".java", ".aidl", ".xml"}:
            assert not retired.search(path.read_text(encoding="utf-8")), f"OBS specialized bridge residue: {name}"
    print("OBS specialized bridge source/test reverse scan PASS", flush=True)


def retire(root):
    # Worktree only: remove the module and real composition/diagnostic call sites.
    # Keep every non-observation owner, UI lifecycle, permission and OCR entry.
    shutil.rmtree(root / "observation")
    edit(root, "settings.gradle.kts", ', ":observation"', "")
    edit(root, "app/build.gradle", "    implementation project(':observation')\n", "")

    activity = "app/src/main/java/com/freedom/MainActivity.kt"
    replace_span(root, activity, "    private var observation:", "    @Volatile private var foregroundResumed")
    replace_span(root, activity, "        observation = (application as FreedomApplication).observationOwner",
                 '        awaitingOverlayPermission = savedInstanceState?.getBoolean("awaiting_overlay_permission") == true')
    edit(root, activity, "            onExport = ::exportObservation,\n", "")
    replace_span(root, activity, "            onUiEvent = { event, success, detail ->",
                 "            onOcrImagePicker =")
    replace_span(root, activity, "        // Activity recreation is not a process exit;",
                 "        super.onDestroy()")
    replace_span(root, activity, "    override fun onNewIntent(", "    private fun setFloatingEnabled(")
    replace_span(root, activity, "    private fun lifecycleEvent(", "    override fun onSaveInstanceState(")
    replace_span(root, activity, "    private fun uiEvent(", '    @Deprecated("Activity result is used for the existing SAF host integration")')
    replace_span(root, activity, "        if (requestCode != EXPORT_REQUEST", "    private fun launchOcrImagePicker()",
                 "    }\n\n")
    replace_span(root, activity, "    private fun copyAndVerifyExport(", "    companion object")
    strip_lines(root, activity, lambda line:
                line.startswith("import com.freedom.observation.") or
                line.startswith(("import android.provider.DocumentsContract", "import java.io.File",
                                 "import java.security.MessageDigest")) or
                line.strip().startswith(("lifecycleEvent(", "uiEvent(", "else uiEvent(",
                                         "destroyed = true", 'outState.putBoolean("choosing_export_path"',
                                         "private const val EXPORT_REQUEST", "private val EXPORT_NAME",
                                         "private var overlayAction:", "acceptOverlayAction(intent)")))

    edit(root, activity,
         "        overlayAction?.let { action ->\n            overlayAction = null\n            uiHost?.openFloatingAction(action)\n        }\n", "")
    # Remove the export-only UI and its callbacks/resources, not just its action.
    ui = "app/src/main/java/com/freedom/ui/UiHost.kt"
    replace_span(root, ui, "    fun openFloatingAction(", "    fun refreshFloatingState(")
    replace_span(root, ui, "    private fun showExport(", "    fun onOcrImageSelected(")
    strip_lines(root, ui, lambda line: line.startswith(("import com.freedom.ui.export.",
                                                        "import com.freedom.ui.floating.FloatingWindowService")) or
                line.strip().startswith(("private val onExport:", "private val onUiEvent:",
                                         "onOpenExport =", "onUiEvent =")))
    home = "app/src/main/java/com/freedom/ui/home/HomePage.kt"
    replace_span(root, home, "            val export = ImageView(context).apply {",
                 "        }\n\n    private fun targetSection()")
    strip_lines(root, home, lambda line: line.strip().startswith(
        ("private val onOpenExport:", "private val onUiEvent:", "onUiEvent(")))
    menu = "app/src/main/java/com/freedom/ui/settings/SettingsMenu.kt"
    replace_span(root, menu, "        onUiEvent(\n", "    }\n\n    private fun header(")
    strip_lines(root, menu, lambda line: line.strip().startswith(("private val onUiEvent:", "onUiEvent(")))
    shutil.rmtree(root / "app/src/main/java/com/freedom/ui/export")
    (root / "app/src/main/res/drawable/ic_floating_export.xml").unlink()
    strip_lines(root, "app/src/main/java/com/freedom/ui/theme/UiColors.kt",
                lambda line: line.strip().startswith(("val floatingExportStart", "val floatingExportEnd")))
    strip_lines(root, "app/src/main/res/values/colors.xml",
                lambda line: 'name="freedom_floating_export_' in line)

    app = "app/src/main/java/com/freedom/FreedomApplication.kt"
    replace_span(root, app, "    /** The process composition uses one actual optional observation instance. */", "    private lateinit var runtimeImpl:")
    replace_span(root, app, "    private val ocrOwner: OcrManager", "    /** One process-owned AI boundary;",
                 "    private val ocrOwner: OcrManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {\n"
                 "        OcrManager.shared(this, BuildConfig.VERSION_CODE.toLong())\n"
                 "    }\n\n")
    replace_span(root, app, "    private val aiOwner: AiModelSystem", "    /** Process-owned conversation storage.",
                 "    private val aiOwner: AiModelSystem by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {\n"
                 "        AiModelSystem.forProcess(this)\n"
                 "    }\n\n")
    replace_span(root, app, "    private val conversationData: ConversationData", "    private val textInput",
                 "    private val conversationData: ConversationData by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {\n"
                 "        ConversationData.forProcess(this)\n"
                 "    }\n\n")
    replace_span(root, app, "    private val textInput", "    /** A transaction instance per selected conversation.",
                 "    private val textInput by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { TextInput(runtimeImpl) }\n\n")
    replace_span(root, app,
                 "        createMessageTransaction(\n",
                 "    /** Called only by an admitted main business,",
                 "        createMessageTransaction(runtimeImpl, runtimeImpl, textInput, aiOwner, conversationData, ocrOwner, target)\n\n")
    app_path = root / app
    source = app_path.read_text(encoding="utf-8")
    anchor = "        val observation = observationOwner ?: return"
    assert source.count(anchor) == 1
    app_path.write_text(source[:source.index(anchor)].rstrip() + "\n    }\n}\n", encoding="utf-8")
    strip_lines(root, app, lambda line:
                line.startswith("import com.freedom.observation.") or
                line.startswith(("import java.io.File", "import com.freedom.accessibility.api.AccessibilityFaultScreenshot",
                                 "import com.freedom.accessibility.api.AccessibilityFaultContext",
                                 "import com.freedom.accessibility.api.readFaultScreenshot",
                                 "import com.freedom.accessibility.api.AccessibilityFaultNodes",
                                 "import com.freedom.accessibility.api.readFaultNodes",
                                 "import com.freedom.accessibility.api.AccessibilityDiagnosticKind",
                                 "import com.freedom.accessibility.api.AccessibilityReadResult",
                                 "import com.freedom.accessibility.api.NodeSnapshot",
                                 "import com.freedom.accessibility.api.ScreenBounds",
                                 "import com.freedom.runtime.api.PageSnapshot",
                                 "import com.freedom.runtime.api.RuntimeFactKind",
                                 "import com.freedom.ocr.OcrDiagnosticEvent",
                                 "import com.freedom.ai.api.AiFact", "import com.freedom.conversation.api.DataFact",
                                 "import com.freedom.transactions.message.MessageFact")))

    edit(root, app, "Process-owned OCR manager and one diagnostic listener", "Process-owned OCR manager")
    edit(root, app, "Process-owned conversation storage. Observation consumes facts only.", "Process-owned conversation storage.")

    floating = "app/src/main/java/com/freedom/ui/floating/FloatingWindowService.kt"
    replace_span(root, floating, "    private fun report(", "    companion object")
    strip_lines(root, floating, lambda line:
                line.strip().startswith('report("') or line == "import com.freedom.FreedomApplication\n")

    # Retain floating drag, dock, stop and permission lifecycle; retire its export menu.
    replace_span(root, floating, "    private fun openMenu(", "    private fun removeWindow(")
    edit(root, floating, "            } else if (exportAction != null) closeMenu()\n            else openMenu()",
         "            } else scheduleIdle()")
    edit(root, floating, "                image?.alpha = if (exportAction == null) RESTING_ALPHA else 1f",
         "                image?.alpha = RESTING_ALPHA")
    edit(root, floating, "        if (!pressed && exportAction == null && launcher != null) dock(true)",
         "        if (!pressed && launcher != null) dock(true)")
    edit(root, floating, "        if (!pressed && !tucked && exportAction == null && launcher != null) main.postDelayed(idle, IDLE_MS)",
         "        if (!pressed && !tucked && launcher != null) main.postDelayed(idle, IDLE_MS)")
    edit(root, floating, "                    closeMenu(false)\n", "                    image?.alpha = RESTING_ALPHA\n")
    strip_lines(root, floating, lambda line: line.strip().startswith(
        ("private var exportAction:", "private val actionSize", "private val radius", "const val ACTION_EXPORT",
         "closeMenu(false)")) or line.startswith(("import com.freedom.MainActivity", "import android.widget.Toast")))

    # In the detached copy only, remove the assertion requiring the removed module
    # and its installation. Keep all other gates, including negative observation
    # dependency fixtures, actual registered tests and module graph checks.
    gate = "tools/architecture/verify.py"
    edit(root, gate, "    observation(root)\n", "")
    edit(root, gate,
         '    assert "AccessibilityAccess.installDiagnosticSink" in host and "Observation.forProcess(" in host\n'
         '    assert re.search(r"source\\.submit\\(\\s*ObservationRecord\\.fromAccessibility\\(", host), "Missing accessibility fact submission"\n',
         '    assert "AccessibilityAccess.client(" in host and "PublicRuntimeImpl(" in host\n')
    # Only in the detached copy, remove tests of the deleted observation adapter.
    # The mixed OCR empty-result test retains its real UI assertion. Production
    # test sources and the ordinary full-CI ledger are never changed.
    ocr_test = "app/src/test/java/com/freedom/ui/ocr/OcrPreviewScreensContractTest.kt"
    observation_cases = {
        "observationKeepsFailureCancellationAndIncompleteDiagnosticsDistinct",
        "messageOcrEvidenceCorrelatesExactOriginatingPageWithoutAttributingManagementCalls",
        "completePerformanceFactsFitExistingObservationAndPreserveRequestIdentity",
        "observationReceivesOnlyStructuredOcrFactsAndNoBusinessContext",
        "structuredOcrDiagnosticIsVisibleThroughExistingObservationExport",
        "managementBindFactsAreAcceptedByExistingObservation",
        "ocrRelativeTimingAndStateSequencePassWithoutRelaxingPrivacy",
        "ocrLifecycleAndBindingReleaseDoNotAwaitObservationValidation",
    }
    # OCR-B2 introduced another observation-only case on the parallel Main.
    extra = "restoredBindingFactsSurviveExistingScopedObservationAndExport"
    source = (root / ocr_test).read_text(encoding="utf-8")
    if f"    fun {extra}(" in source:
        observation_cases.add(extra)
    for case in sorted(observation_cases):
        anchor = f"    @Test\n    fun {case}("
        assert source.count(anchor) == 1, (ocr_test, case)
        start = source.index(anchor)
        end = source.index("\n    }", start) + len("\n    }")
        source = source[:start] + source[end:].lstrip("\n")
    # Preserve the non-observation assertion in this mixed test.
    start = source.index("        val empty = ocrObservationRecord(")
    end = source.index("\n    }", start)
    source = source[:start] + source[end:]
    helper = "    private fun ocrObservationRecord(event: OcrDiagnosticEvent)"
    assert source.count(helper) == 1
    source = source[:source.index(helper)].rstrip() + "\n}\n"
    (root / ocr_test).write_text(source, encoding="utf-8")
    strip_lines(root, ocr_test, lambda line:
                line.startswith(("import com.freedom.observation.", "import com.freedom.ocrObservation",
                                 "import com.freedom.ocr.OcrDiagnosticEvent", "import com.freedom.ocr.api.OcrPerformanceDiagnostics",
                                 "import java.nio.file.Files", "import java.util.concurrent.", "import java.util.zip.ZipFile")))
    residual_test = (root / ocr_test).read_text(encoding="utf-8")
    assert not re.search(r"com\.freedom\.observation|ocrObservationRecord|isolatedObservation|exportPersistedEvents", residual_test)
    print("OBS T14 removed adapter-only test cases:", sorted(observation_cases), flush=True)
    # B05 host combination tests require the real observation writer; the
    # intact CI protects them. Ordinary module/business regression remains.
    b05 = "app/src/test/java/com/freedom/RuntimeObservationContractTest.kt"
    (root / b05).unlink()
    py_case = "test_observation_semantic_factories_preserve_host_submission_boundary"
    py_file = "tools/architecture/test_module_boundaries.py"
    replace_span(root, py_file, "    def " + py_case + "(", "    def test_independent_capability_rejects_reexposure(")
    ledger = root / "docs/audits/TEST-OWNERSHIP-LEDGER.json"
    data = json.loads(ledger.read_text(encoding="utf-8"))
    removed = [entry for entry in data["gradle"] if entry["path"].startswith("observation/") or entry["path"] == b05]
    assert any(entry["path"] == b05 and entry["owner"] == "B05" for entry in removed)
    print("OBS detached-only removed test suites:", [entry["path"] for entry in removed], flush=True)
    data["gradle"] = [entry for entry in data["gradle"] if entry not in removed]
    py_entry, = [entry for entry in data["python"] if entry["path"] == py_file]
    assert py_entry["cases"].count(py_case) == 1
    py_entry["cases"].remove(py_case)
    entries = [entry for entry in data["gradle"] if entry["path"] == ocr_test]
    assert len(entries) == 1
    registered = entries[0]["cases"]
    assert observation_cases <= set(registered), "Unregistered observation test removal"
    entries[0]["cases"] = [case for case in registered if case not in observation_cases]
    assert "successfulEmptyOcrResultRemainsDistinctFromFailure" in entries[0]["cases"]
    assert len(entries[0]["cases"]) == len(registered) - len(observation_cases)
    retire_specialized_bridges(root, data)
    ledger.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    workflow = root / ".github/workflows/android-build.yml"
    source = workflow.read_text(encoding="utf-8")
    source = re.sub(r" :observation:[A-Za-z0-9_]+(?: --rerun)?", "", source)
    source = "".join(line for line in source.splitlines(keepends=True)
                     if "observation/build/" not in line)
    workflow.write_text(source, encoding="utf-8")
    strip_lines(root, "docs/audits/RESPONSIBILITY_MAP.md", lambda line: line.startswith("| observation/"))
    strip_lines(root, "docs/audits/AUDIT_REGISTER.md", lambda line: line.startswith("| MAIN-OBS-001 |"))
    run(root, "git", "add", "-A")
    residual = re.compile(r"com\.freedom\.observation\b|Observation\.forProcess\s*\(|ObservationRecord\s*\(|"
                          r"\b(?:installObservationSink|installDiagnosticSink|readFaultScreenshot|readFaultNodes|reportFloating|ocrObservationRecords|exportObservation|onOpenExport|onUiEvent|ACTION_EXPORT|ExportPreview|ic_floating_export|floatingExportStart|floatingExportEnd)\b")
    for name in verify.tracked_paths(root):
        if name.startswith(("docs/", "tools/architecture/")) or verify.test_source(name):
            continue
        file = root / name
        if not file.is_file():
            continue
        if name.startswith("app/src/main/") and file.suffix in {".kt", ".java"}:
            assert not residual.search(file.read_text(encoding="utf-8")), f"OBS host residue: {name}"
        if file.suffix in {".kt", ".java", ".xml", ".gradle", ".kts", ".yml"}:
            assert not re.search(r"com\.freedom\.observation\b|:observation\b", file.read_text(encoding="utf-8")), \
                f"OBS dependency residue: {name}"
    print("OBS retirement integration reverse scan PASS", flush=True)
    assert_specialized_bridges_absent(root)
    # Inventory source fact/transport residues across all remaining tracked
    # production sources, including both APKs; do not equate them with module
    # dependencies or silently classify them as necessary.
    bridge_symbols = re.compile(
        r"\b(?:OcrPluginDiagnosticRelay|OcrPluginDiagnosticChannel|OcrPluginDiagnosticDrain|"
        r"OcrPluginDiagnosticWire|OcrPerformanceDiagnostics|OcrDiagnosticEvent|"
        r"CAPABILITY_DIAGNOSTIC_PIPE|EXTRA_DIAGNOSTIC_WRITE_FD|"
        r"installObservationSink|installDiagnosticSink|diagnosticScope|diagnosticWaitScope|"
        r"reportPageFact|reportWaitFact|readFaultNodes|readFaultScreenshot|RuntimeFact|MessageFact|"
        r"AiFact|DataFact|AccessibilityDiagnosticFact)\b")
    for name in verify.tracked_paths(root):
        file = root / name
        if not file.is_file() or verify.test_source(name) or file.suffix not in {".kt", ".java", ".aidl"}:
            continue
        for number, line in enumerate(file.read_text(encoding="utf-8").splitlines(), 1):
            symbols = sorted(set(bridge_symbols.findall(line)))
            if symbols:
                print(f"OBS_RESIDUE {name}:{number}: {','.join(symbols)}", flush=True)
    run(root, sys.executable, "-m", "unittest", "discover", "-s", "tools/architecture", "-p", "test_*.py", "-v")
    run(root, sys.executable, "tools/architecture/verify.py")
    tasks = sorted({f":{Path(module).name}:{report.split('/')[-1]}"
                    for entry in data["gradle"]
                    for module, report in [entry["report"].split("/build/", 1)]})
    run(root, "gradle", "--no-daemon", "--build-cache",
        f"-PfreedomOcrCacheDir={Path.home() / '.cache/freedom-ocr'}",
        *(arg for task in tasks for arg in (task, "--rerun")), ":app:assembleDebug", ":ocr-plugin:assembleDebug")
    run(root, sys.executable, "tools/architecture/verify.py", "--gradle-results")
    run(root, sys.executable, "tools/architecture/verify.py", "--compile-boundary-probe")
    apks = list((root / "app/build/outputs/apk/debug").glob("*.apk"))
    assert len(apks) == 1
    run(root, sys.executable, "tools/architecture/verify.py", "--apk", str(apks[0]))
    import zipfile
    plugin_apks = list((root / "ocr-plugin/build/outputs/apk/debug").glob("*.apk"))
    assert len(plugin_apks) == 1
    for apk in apks + plugin_apks:
        with zipfile.ZipFile(apk) as archive:
            dex = [name for name in archive.namelist() if re.fullmatch(r"classes\d*\.dex", name)]
            assert dex, f"No DEX evidence: {apk}"
            for name in dex:
                content = archive.read(name)
                for symbol in (b"Lcom/freedom/observation/", b"Lcom/freedom/ui/export/",
                               b"ocrObservationRecords", b"exportObservation", b"com.freedom.floating.EXPORT",
                               b"AccessibilityFaultScreenshot", b"AccessibilityFaultNodes",
                               b"readFaultScreenshot", b"readFaultNodes", b"FAULT_EVIDENCE",
                               b"OcrPluginDiagnosticRelay", b"OcrPluginDiagnosticChannel",
                               b"OcrPluginDiagnosticDrain", b"OcrPluginDiagnosticWire",
                               b"com.freedom.ocr.capability.DIAGNOSTIC_PIPE",
                               b"com.freedom.ocr.extra.DIAGNOSTIC_WRITE_FD"):
                    assert symbol not in content, f"Observation integration residue: {apk}: {symbol!r}"
            assert not any("ic_floating_export" in name for name in archive.namelist()), apk
        print("OBS APK integration scan PASS:", apk, flush=True)
    # The v1 result extras, Android local logs and source facts remain separate residue verdicts.
    print("OBS_T14_MODULE_REMOVAL_PASS: module/integration removal, retained regression, two APKs", flush=True)
    print("OBS_T14_SPECIALIZED_BRIDGES_REMOVAL_PASS: fault wrappers/slots and OCR diagnostic pipe; not all source residues", flush=True)


if __name__ == "__main__":
    assert (ROOT / "observation").is_dir()
    # Run the intact architecture fixtures before removing their subject.
    run(ROOT, sys.executable, "-m", "unittest", "discover", "-s", "tools/architecture", "-p", "test_*.py", "-v")
    with tempfile.TemporaryDirectory(prefix="obs-retirement-") as temp:
        scratch = Path(temp) / "worktree"
        run(ROOT, "git", "worktree", "add", "--detach", str(scratch), "HEAD")
        try:
            assert scratch.resolve() != ROOT.resolve()
            retire(scratch)
        finally:
            run(ROOT, "git", "worktree", "remove", "--force", str(scratch))
