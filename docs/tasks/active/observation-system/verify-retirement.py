#!/usr/bin/env python3
"""OBS T14: remove only observation and its actual integration in a detached worktree."""
from pathlib import Path
import json
import os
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


def retire_ocr_observation_pipe(root):
    """Remove the archive-only OCR plugin diagnostics wire in the detached tree.

    Keep the host's existing typed request/result facts used by the floating UI,
    Binder/image transfer, budget, cancellation, and plugin lifecycle contracts.
    """
    manager = "ocr/src/main/java/com/freedom/ocr/OcrManager.kt"
    strip_lines(root, manager, lambda line:
                line.strip() == "import com.freedom.ocr.api.OcrPerformanceDiagnostics")
    replace_span(root, manager, "    val receivedRecords: Int? = null,", "    val hostFacts: Map<String, String> = emptyMap(),")
    edit(root, manager,
         "    droppedRecords: Int?,\n    faultConfirmed: Boolean",
         "    faultConfirmed: Boolean")
    edit(root, manager,
         '    code == "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_DRAIN_INCOMPLETE" ||\n'
         '        code == "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_END" && (droppedRecords ?: 0) > 0 -> "ANOMALY"\n'
         '    code == "OCR_CLIENT_REQUEST_FINISHED"',
         '    code == "OCR_CLIENT_REQUEST_FINISHED"')
    replace_span(root, manager, "/** The pipe is owned by the host request, not by identity strings supplied by its peer. */", "/** Decode the existing bounded textual diagnostic wire/host callbacks only at their boundary. */")
    edit(root, manager,
         "    droppedRecordsOverride: Int? = null,\n", "")
    replace_span(root, manager, "    val received = Regex(", "    return OcrDiagnosticEvent(")
    edit(root, manager, "        receivedRecords = receivedRecordsOverride ?: received,\n", "")
    edit(root, manager, "        droppedRecords = droppedRecordsOverride ?: dropped,\n", "")
    edit(root, manager, "        performanceFields = performance,\n", "")
    edit(root, manager, "        nature = ocrDiagnosticNature(code, failureKind, droppedRecordsOverride ?: dropped, false),",
         "        nature = ocrDiagnosticNature(code, failureKind, faultConfirmed = false),")
    edit(root, manager,
         "                        putString(OcrPluginContract.EXTRA_DIAGNOSTIC_REQUEST_ID, requestId)\n", "")
    replace_span(root, manager, "                        val diagnosticChannel = if (binderCallStartedAt == null) null else runCatching {", "                        val result = try {")
    edit(root, manager,
         "                            diagnosticChannel?.let {\n"
         "                                runCatching { options.extras?.putParcelable(OcrPluginContract.EXTRA_DIAGNOSTIC_WRITE_FD, it.writeEnd) }\n"
         "                            }\n", "")
    replace_span(root, manager,
                 "                                // Result extras and the pipe carry independent transport evidence.",
                 "                            }\n                        } catch (failure: Throwable) {")
    edit(root, manager, "                            runCatching { options.extras?.remove(OcrPluginContract.EXTRA_DIAGNOSTIC_WRITE_FD) }\n", "")
    edit(root, manager, "                            runCatching { diagnosticChannel?.finishAsync(idleHandler) }\n", "")
    edit(root, manager,
         "                    previousState = transition.previous, stateSequence = transition.sequence,\n", "")
    edit(root, manager,
         "        performanceFields: Map<String, String> = emptyMap(),\n        previousState: OcrLifecycleState? = null,\n        stateSequence: Long? = null,\n", "")
    edit(root, manager, "        waitLimitMs: Long? = null,\n", "")
    edit(root, manager,
         "                performanceFields = performanceFields, previousState = previousState,\n"
         "                stateSequence = stateSequence, diagnosticScope = origin?.second,\n"
         "                nature = ocrDiagnosticNature(code, failureKind, null, faultConfirmed),\n"
         "                waitLimitMs = waitLimitMs\n",
         "                diagnosticScope = origin?.second,\n"
         "                nature = ocrDiagnosticNature(code, failureKind, faultConfirmed),\n")
    # Budget facts remain enforced locally; the archive-only wait-limit attribute is not emitted.
    edit(root, manager,
         "            emitFact(origin, \"OCR_CLIENT_REQUEST_BUDGET\", requestId,\n"
         "                waitLimitMs = if (hostDeadlineElapsedMs <= requestStartedAt) 0L\n"
         "                else hostDeadlineElapsedMs - requestStartedAt)",
         "            emitFact(origin, \"OCR_CLIENT_REQUEST_BUDGET\", requestId)")

    host_test = "ocr/src/test/java/com/freedom/ocr/OcrHostContractTest.kt"
    pipe_cases = {
        "pluginPipeIdentityCannotOverrideOriginalHostRequestOrAttempt",
        "emptyResultWirePreservesBoundedStageMetricsWithoutRawContent",
        "diagnosticDrainKeepsElapsedTimeAndStopsAtTerminalFrame",
        "diagnosticDrainReportsMissingTerminalAndRejectedFrames",
        "diagnosticWireAndPerformanceFactsAreBoundedAndDoNotInventMissingMetrics",
    }
    test_source = (root / host_test).read_text(encoding="utf-8")
    for case in sorted(pipe_cases):
        anchor = f"    @Test\n    fun {case}("
        assert test_source.count(anchor) == 1, (host_test, case)
        start = test_source.index(anchor)
        end = test_source.index("\n    }", start) + len("\n    }")
        test_source = test_source[:start] + test_source[end:].lstrip("\n")
    test_source = test_source.replace(
        '        assertEquals("ANOMALY", ocrDiagnosticEventFromMessage(\n'
        '            "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_DRAIN_INCOMPLETE received=2").nature)\n'
        '        assertEquals("ANOMALY", ocrDiagnosticEventFromMessage(\n'
        '            "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_END status=PLUGIN_END;received=2;dropped=1").nature)\n'
        '        assertEquals("NORMAL", ocrDiagnosticEventFromMessage(\n'
        '            "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_END status=PLUGIN_END;received=2;dropped=0").nature)\n', "")
    edit_text = (
        'OcrPluginFailureKind.OCR_WATCHDOG_FAILED, null, faultConfirmed = true)'
    )
    assert test_source.count(edit_text) == 1
    test_source = test_source.replace(edit_text, 'OcrPluginFailureKind.OCR_WATCHDOG_FAILED, faultConfirmed = true)')
    (root / host_test).write_text(test_source, encoding="utf-8")
    strip_lines(root, host_test, lambda line:
                line.startswith(("import com.freedom.ocr.api.OcrPluginDiagnosticWire", "import com.freedom.ocr.api.OcrPerformanceDiagnostics")))

    plugin_service = "ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt"
    edit(root, plugin_service,
         "import com.freedom.ocr.plugin.runtime.OcrPluginDiagnosticRelay as Log",
         "import android.util.Log")
    edit(root, plugin_service,
         "import com.freedom.ocr.api.OcrPerformanceDiagnostics\n", "")
    edit(root, plugin_service,
         "                val requestId = options.extras\n"
         "                    ?.getString(OcrPluginContract.EXTRA_DIAGNOSTIC_REQUEST_ID)\n"
         "                    ?.takeIf { it.isNotBlank() }\n"
         "                    ?: nextRequestId(\"aidl\")\n"
         "                Log.withRequest(requestId, options.extras) {",
         "                val requestId = nextRequestId(\"aidl\")\n"
         "                run {")
    edit(root, plugin_service, "return@withRequest results", "return@run results")
    replace_span(root, plugin_service, "                        val timings = mutableMapOf(", "                        logStage(requestId, \"IMAGE_DECODED\"")
    edit(root, plugin_service,
         "                        val runResult = recognizeBitmap(bitmap, options, requestId, timings)\n"
         "                        val performance = performanceExtras(runResult, timings)\n",
         "                        val runResult = recognizeBitmap(bitmap, options, requestId)\n")
    edit(root, plugin_service,
         "                        val results = runResult.results\n"
         "                            .mapIndexed { index, item ->\n"
         "                                item.toPluginResult().apply {\n"
         "                                    // Request metrics belong to the first result only; each row retains its own quad.\n"
         "                                    if (index == 0) extras?.putAll(performance)\n"
         "                                }\n"
         "                            }.toMutableList()",
         "                        val results = runResult.results.map { it.toPluginResult() }.toMutableList()")
    replace_span(root, plugin_service,
                 "                        // Empty results have no OcrResult.extras carrier; log the same evidence locally.",
                 "                        logStage(requestId, \"REQUEST_SUCCESS\"")
    edit(root, plugin_service, "                putBoolean(OcrPluginContract.CAPABILITY_DIAGNOSTIC_PIPE, true)\n", "")
    edit(root, plugin_service,
         "        timings: MutableMap<String, Long>? = null,\n", "")
    edit(root, plugin_service, "            return Log.withEngineRequest(requestId) {", "            return run {")
    edit(root, plugin_service, "return@withEngineRequest", "return@run")
    strip_lines(root, plugin_service, lambda line: "timings?.put(" in line)
    replace_span(root, plugin_service, "    /** Copy existing SDK measurements only; never inspect recognized text for diagnostics. */", "    private fun PaddleResult.toPluginResult()")
    for source in (
        "ocr-plugin/src/main/java/com/freedom/ocr/plugin/runtime/OcrEngineHolder.kt",
        "ocr-plugin/src/main/java/com/freedom/ocr/plugin/model/OcrModelManager.kt",
        "ocr-plugin/src/main/java/com/paddle/ocr/engine/ORTSessionManager.kt",
    ):
        edit(root, source,
             "import com.freedom.ocr.plugin.runtime.OcrPluginDiagnosticRelay as Log",
             "import android.util.Log")
    for obsolete in (
        "ocr/src/main/java/com/freedom/ocr/OcrPluginDiagnosticChannel.kt",
        "ocr-plugin-api/src/main/java/com/freedom/ocr/api/OcrPluginDiagnosticWire.kt",
        "ocr-plugin-api/src/main/java/com/freedom/ocr/api/OcrPerformanceDiagnostics.kt",
        "ocr-plugin/src/main/java/com/freedom/ocr/plugin/runtime/OcrPluginDiagnosticRelay.kt",
    ):
        (root / obsolete).unlink()

    contract = "ocr-plugin-api/src/main/java/com/freedom/ocr/api/OcrPluginContract.kt"
    replace_span(root, contract, "    const val EXTRA_TOTAL_TIME_MS =", "    // Stable runtime exception signals")
    edit(root, contract, "    const val EXTRA_DIAGNOSTIC_REQUEST_ID = \"com.freedom.ocr.extra.DIAGNOSTIC_REQUEST_ID\"\n", "")
    edit(root, contract, "    const val CAPABILITY_DIAGNOSTIC_PIPE = \"com.freedom.ocr.capability.DIAGNOSTIC_PIPE\"\n", "")
    edit(root, contract, "    const val EXTRA_DIAGNOSTIC_WRITE_FD = \"com.freedom.ocr.extra.DIAGNOSTIC_WRITE_FD\"\n", "")

    ledger = root / "docs/audits/TEST-OWNERSHIP-LEDGER.json"
    data = json.loads(ledger.read_text(encoding="utf-8"))
    entry = next(item for item in data["gradle"] if item["path"] == host_test)
    assert pipe_cases <= set(entry["cases"]), "Unregistered OCR pipe tests"
    entry["cases"] = [case for case in entry["cases"] if case not in pipe_cases]
    ledger.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")



def retire_ui(root):
    """Delete the archive-only UI chain, not its public UI behavior."""
    activity = "app/src/main/java/com/freedom/MainActivity.kt"
    replace_span(root, activity, "    private var observation:", "    private var uiHost:")
    edit(root, activity, "            onExport = ::exportObservation,\n", "")
    edit(root, activity,
         "            onUiEvent = { event, success, detail ->\n"
         "                uiEvent(event, success, detail)\n"
         "            },\n", "")
    edit(root, activity,
         '            else uiEvent("floating.permission", false, "Overlay permission not granted", cancelled = true)\n', "")
    edit(root, activity,
         "    override fun onPause() {\n"
         '        lifecycleEvent("paused");\n'
         "        super.onPause()\n"
         "    }\n\n", "")
    strip_lines(root, activity, lambda line: line.strip().startswith((
        "observation =", "choosingExportPath =", "lifecycleEvent(", "destroyed = true",
        'outState.putBoolean("choosing_export_path"', "exportHandle", "exportDestination",
        'uiEvent("floating.', "// Activity recreation is not a process exit;"
    )))
    replace_span(root, activity, "    private fun lifecycleEvent(", "    override fun onSaveInstanceState(")
    replace_span(root, activity, "    private fun uiEvent(", "    private fun launchOcrImagePicker(",
                 """    @Deprecated("Activity result is used for the existing SAF host integration")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: android.content.Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == OCR_IMAGE_REQUEST) {
            uiHost?.onOcrImageSelected(if (resultCode == RESULT_OK) data?.data else null)
        }
    }

""")
    replace_span(root, activity, "    private fun copyAndVerifyExport(", "    companion object")
    replace_span(root, activity, "    companion object", "\n}\n",
                 "    companion object {\n        private const val OCR_IMAGE_REQUEST = 7302\n    }\n")
    strip_lines(root, activity, lambda line:
                line.startswith("import com.freedom.observation.") or
                line.startswith(("import android.provider.DocumentsContract", "import java.io.File",
                                 "import java.io.FileInputStream", "import java.security.MessageDigest")))

    host = "app/src/main/java/com/freedom/ui/UiHost.kt"
    for anchor in (
        "    onExport: () -> Unit,\n",
        "    private val onUiEvent: (String, Boolean, String) -> Unit,\n",
        "            onOpenExport = onExport,\n",
        "            onUiEvent = onUiEvent\n",
        "            onUiEvent = onUiEvent,\n",
    ):
        edit(root, host, anchor, "")

    home = "app/src/main/java/com/freedom/ui/home/HomePage.kt"
    edit(root, home, "    private val onOpenExport: (() -> Unit)? = null,\n", "")
    edit(root, home, "    private val onUiEvent: (String, Boolean, String) -> Unit\n", "")
    edit(root, home,
         """            val export = ImageView(context).apply {
                setImageResource(R.drawable.ic_floating_export)
                imageTintList = ColorStateList.valueOf(context.color(UiColors.forest))
                contentDescription = "综合导出 ZIP，选择保存路径"
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                val horizontalPadding = (trailingWidth - context.dp(24)) / 2
                setPadding(horizontalPadding, context.dp(12), horizontalPadding, context.dp(12))
                isClickable = onOpenExport != null
                onOpenExport?.let { setOnClickListener { it() } }
            }
            addView(export, LayoutParams(trailingWidth, context.dp(48)))""",
         "            addView(Space(context), LayoutParams(trailingWidth, context.dp(48)))")
    strip_lines(root, home, lambda line: line.strip().startswith('onUiEvent("target.launch'))
    (root / "app/src/main/res/drawable/ic_floating_export.xml").unlink()

    settings = "app/src/main/java/com/freedom/ui/settings/SettingsMenu.kt"
    edit(root, settings, "    private val onUiEvent: (String, Boolean, String) -> Unit,\n", "")
    edit(root, settings,
         '        onUiEvent(\n'
         '            "settings.accessibility.status", authorization != AccessibilityAuthorization.UNKNOWN,\n'
         '            "Accessibility state \u0024{authorization.name}"\n'
         '        )\n', "")
    edit(root, settings,
         '                    onUiEvent("settings.accessibility.open", false, "System accessibility settings unavailable")\n', "")

    floating = "app/src/main/java/com/freedom/ui/floating/FloatingWindowService.kt"
    replace_span(root, floating, "    private fun report(", "    companion object")
    strip_lines(root, floating, lambda line: line.strip().startswith('report("'))

    # Assert the actual UI source has no no-op adapter, export state, or obsolete resource.
    forbidden = re.compile(r"\b(?:onOpenExport|onExport|onUiEvent|uiEvent|lifecycleEvent|"
                           r"exportObservation|choosingExportPath|exportDestination|exportHandle|"
                           r"ic_floating_export|reportFloating|EXPORT_REQUEST)\b")
    for name in (activity, host, home, settings, floating):
        source = (root / name).read_text(encoding="utf-8")
        assert not forbidden.search(source), f"UI archive-only residue: {name}"
    assert not (root / "app/src/main/res/drawable/ic_floating_export.xml").exists()
    print("OBS strict UI deletion: removed export resource, archive callbacks and lifecycle reporting", flush=True)



def retire_fault_nodes(root):
    """Remove the independent fault-tree lane, retaining the exact normal read contract."""
    api = "accessibility/api/AccessibilityTypes.kt"
    replace_span(root, api, "    /** Business reads specify a window.", "    /** Bounded action-lane evidence.",
                 """    /** Bounded normal read for the requested window. */
    fun nodeSnapshot(
        windowId: Int,
        includeText: Boolean = false,
        onWindowSelected: ((WindowSnapshot) -> Unit)? = null
    ): AccessibilityReadResult<NodeSnapshot>

""")
    replace_span(root, api, "/** Independent current tree evidence.", "/** Capture the actual current configured target")

    query = "accessibility/query/WindowQuery.kt"
    replace_span(root, query, "    fun nodeSnapshot(", "    /** Only the explicitly selected editor",
                 """    fun nodeSnapshot(
        windowId: Int,
        includeText: Boolean,
        onWindowSelected: ((WindowSnapshot) -> Unit)?
    ): AccessibilityReadResult<NodeSnapshot> {
        val budget = ReadBudget.fullTree(maxNanos = null)
        return withWindows { list ->
            val prefix = list.take(MAX_WINDOWS)
            val window = prefix.firstOrNull { it.id == windowId }
                ?: return@withWindows AccessibilityReadResult.Rejected(
                    if (list.size > MAX_WINDOWS) ReadRejection.BUDGET_EXCEEDED else ReadRejection.NO_WINDOW,
                    queryStage = QueryStage.WINDOW_SELECTION.name
                )
            if (!isCurrent()) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE,
                queryStage = QueryStage.PRE_READ_SCOPE.name)
            val expected = snapshot(stamp(window))
            val root = window.root ?: return@withWindows AccessibilityReadResult.Rejected(
                ReadRejection.NODE_UNAVAILABLE, queryStage = QueryStage.ROOT_IDENTITY.name)
            val value = try {
                val pkg = root.packageName?.toString()
                if (pkg == null) return@withWindows AccessibilityReadResult.Rejected(
                    ReadRejection.WINDOW_PACKAGE_UNKNOWN, queryStage = QueryStage.ROOT_IDENTITY.name)
                if (pkg != targetPackage) return@withWindows AccessibilityReadResult.Rejected(
                    ReadRejection.NOT_TARGET, queryStage = QueryStage.ROOT_IDENTITY.name)
                if (!matchesTargetNode(pkg, root.windowId, targetPackage, expected.windowId))
                    return@withWindows AccessibilityReadResult.Rejected(
                        ReadRejection.STALE, queryStage = QueryStage.ROOT_IDENTITY.name)
                onWindowSelected?.invoke(expected)
                if (!isCurrent()) return@withWindows AccessibilityReadResult.Rejected(
                    ReadRejection.STALE, queryStage = QueryStage.TREE_TRAVERSAL.name)
                budget.visit(0)?.let {
                    return@withWindows AccessibilityReadResult.Rejected(it, queryStage = QueryStage.TREE_TRAVERSAL.name)
                }
                captureNodeTree(root, targetPackage, expected.windowId, includeText, budget, isCurrent)
            } finally {
                root.recycle()
            }
            if (!verifyReadWindow(expected))
                return@withWindows AccessibilityReadResult.Rejected(
                    ReadRejection.STALE, queryStage = QueryStage.WINDOW_RECHECK.name)
            budget.result(value, if (budget.reason != null) QueryStage.TREE_TRAVERSAL else QueryStage.QUERY)
        }
    }

""")
    admission = "accessibility/query/ReadBudget.kt"
    edit(root, admission, " * Business screenshots, fault screenshots and fault trees retain their own slots.\n",
         " * Business screenshots and fault screenshots retain their own slots.\n")
    edit(root, admission, "    private val faultNodes = AtomicBoolean(false)\n", "")
    edit(root, admission,
         "        // Fault reads already run on the independent bounded evidence workers.\n"
         "        // Never send them through the business deadline worker.\n"
         "        val lane = if (!screenshotRequest && purpose == CapturePurpose.BUSINESS) {",
         "        val lane = if (!screenshotRequest) {")
    edit(root, admission, "            !screenshotRequest && purpose == CapturePurpose.FAULT_EVIDENCE -> faultNodes\n", "")

    service = "accessibility/service/FreedomAccessibilityService.kt"
    edit(root, service,
         "            // Fault tree failures are reported with the actual scene part; avoid\n"
         "            // submitting a duplicate ordinary query diagnostic before evidence handoff.\n"
         "            if (screenshotRequest || purpose == CapturePurpose.FAULT_EVIDENCE) return result",
         "            if (screenshotRequest) return result")
    edit(root, service,
         "query.nodeSnapshot(expected.windowId, includeText, CapturePurpose.BUSINESS)",
         "query.nodeSnapshot(expected.windowId, includeText)")
    replace_span(root, service, "        override fun nodeSnapshot(", "        override fun captureWindow(",
                 """        override fun nodeSnapshot(
            windowId: Int,
            includeText: Boolean,
            onWindowSelected: ((WindowSnapshot) -> Unit)?
        ): AccessibilityReadResult<NodeSnapshot> =
            read(topologyOnly = true, queryOperation = QueryOperation.NODE_SNAPSHOT) {
                it.nodeSnapshot(windowId, includeText, onWindowSelected)
            }

""")
    # Only the dedicated fault-node case leaves the detached tree. The mixed
    # tests below keep their business and screenshot assertions unchanged.
    page_test = "runtime/test/RuntimePageObservationTest.kt"
    case = "activeFaultTreeUsesLiveTargetWithoutBusinessWindowOrNodeCache"
    replace_span(root, page_test, "    @Test fun " + case + "(", "    @Test fun failedReadInvalidatesOldPageAndRecoversFromEvent(")
    edit(root, page_test,
         """            if (purpose == CapturePurpose.FAULT_EVIDENCE) {
                assertNull(windowId)
                if (state.authorization != AccessibilityAuthorization.GRANTED)
                    return AccessibilityReadResult.Rejected(ReadRejection.NOT_AUTHORIZED)
                failure?.let { return AccessibilityReadResult.Rejected(it) }
                onWindowSelected?.invoke(window)
            } else assertEquals(window.windowId, windowId)""",
         "            assertEquals(window.windowId, windowId)\n            onWindowSelected?.invoke(window)")
    edit(root, page_test, "if (purpose == CapturePurpose.BUSINESS && partialRead.get())", "if (partialRead.get())")

    # Inspect all retained Kotlin implementations and calls, changing only the
    # removed parameter in the node API (not the still-retained screenshot API).
    for name in verify.tracked_paths(root):
        f = root / name
        if f.suffix != ".kt" or not f.is_file():
            continue
        source = f.read_text(encoding="utf-8")
        updated = re.sub(r"(override fun nodeSnapshot\(\s*windowId:\s*)Int\?(\s*,\s*includeText:\s*Boolean\s*,)\s*(?:purpose:\s*(?:com\.freedom\.accessibility\.api\.)?CapturePurpose\s*,)", r"\g<1>Int\2", source)
        updated = re.sub(r"(nodeSnapshot\([^()\n]*?includeText\s*,)\s*(?:(?:com\.freedom\.accessibility\.api\.)?CapturePurpose\.BUSINESS|purpose)\s*,\s*(?=onWindowSelected|null)", r"\1 ", updated)
        if updated != source:
            f.write_text(updated, encoding="utf-8")
            print("Fault node API consumer migrated:", name, flush=True)

    query_test = "accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityQueryTest.kt"
    replace_span(root, query_test,
                 "                            assertEquals(AccessibilityReadResult.Success(12),",
                 "                            AccessibilityReadResult.Success(4)")
    edit(root, query_test,
         '        assertTrue(runCatching {\n'
         '            admission.run<Int>(purpose = CapturePurpose.FAULT_EVIDENCE) { error("fault tree failure") }\n'
         '        }.isFailure)\n'
         '        assertEquals(AccessibilityReadResult.Success(13),\n'
         '            admission.run(purpose = CapturePurpose.FAULT_EVIDENCE) { AccessibilityReadResult.Success(13) })\n', "")
    edit(root, query_test,
         "            assertEquals(AccessibilityReadResult.Success(4),\n"
         "                admission.run(purpose = CapturePurpose.FAULT_EVIDENCE) { AccessibilityReadResult.Success(4) })\n", "")

    ledger = root / "docs/audits/TEST-OWNERSHIP-LEDGER.json"
    data = json.loads(ledger.read_text(encoding="utf-8"))
    entry = next(e for e in data["gradle"] if e["path"] == page_test)
    assert entry["cases"].count(case) == 1
    entry["cases"].remove(case)
    ledger.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    # The detached tree's former fault-node existence checks become negative
    # retirement checks, while all normal-read and screenshot gates remain.
    gate = "tools/architecture/verify.py"
    edit(root, gate, ', "AccessibilityFaultNodes"}', "}")
    replace_span(root, gate, "    node_signature = re.search(", "    screenshot_entry =",
                 """    node_signature = re.search(r"\\bfun\\s+nodeSnapshot\\s*\\(([^)]*)\\)", api, re.S)
    assert node_signature and "windowId: Int," in node_signature.group(1) and "CapturePurpose" not in node_signature.group(1)
    assert not re.search(r"\\b(?:AccessibilityFaultNodes|readFaultNodes)\\b", api)
""")
    edit(root, gate,
         '    assert nodes.count("withWindows {") == 1 and nodes.count("readFaultTarget(list, budget, allowInactive = true") == 1, "Fault tree selection must stay within its independent single read"',
         '    assert nodes.count("withWindows {") == 1 and "readFaultTarget(" not in nodes and "verifyReadWindow(expected)" in nodes and "matchesTargetNode(" in nodes, "Normal tree read must retain target and recheck proof without fault selection"')
    edit(root, gate,
         '    assert "!screenshotRequest && purpose == CapturePurpose.FAULT_EVIDENCE -> faultNodes" in budget, "Fault node read must not compete with business or screenshot admission"',
         '    assert "faultNodes" not in budget and "val lane = if (!screenshotRequest)" in budget, "Retired fault node admission must be absent"')
    edit(root, gate,
         '    if (root / "observation").is_dir():\n        assert "platform.readFaultNodes()" in host, "Missing independent active fault node source"\n',
         '    assert "readFaultNodes(" not in host\n')
    boundary = "tools/architecture/test_module_boundaries.py"
    edit(root, boundary, '        self.assertEqual(1, fault_tree.count("readFaultTarget(list, budget, allowInactive = true"))',
         '        self.assertNotIn("readFaultTarget(", fault_tree)\n        self.assertIn("verifyReadWindow(expected)", fault_tree)\n        self.assertIn("matchesTargetNode(", fault_tree)')
    replace_span(root, boundary,
                 '        self.assertIn("!screenshotRequest && purpose == CapturePurpose.FAULT_EVIDENCE -> faultNodes", budget)',
                 '        self.assertEqual(1, query.count("captureNodeTree("))',
                 '        self.assertNotIn("faultNodes", budget)\n'
                 '        self.assertNotIn("AccessibilityFaultNodes", api)\n'
                 '        self.assertNotIn("readFaultNodes(", api)\n')
    forbidden = re.compile(r"\b(?:AccessibilityFaultNodes|readFaultNodes|faultNodes)\b")
    for name in verify.tracked_paths(root):
        f = root / name
        if f.suffix == ".kt" and f.is_file():
            source = f.read_text(encoding="utf-8")
            assert not forbidden.search(source), f"Fault node residue: {name}"
    print("OBS strict fault node deletion: API, selected-target branch, independent slot and callers retired", flush=True)


def retire(root):
    # Worktree only: remove the module and real composition/diagnostic call sites.
    # Keep every non-observation owner, UI lifecycle, permission and OCR entry.
    shutil.rmtree(root / "observation")
    edit(root, "settings.gradle.kts", ', ":observation"', "")
    edit(root, "app/build.gradle", "    implementation project(':observation')\n", "")

    retire_ui(root)

    app = "app/src/main/java/com/freedom/FreedomApplication.kt"
    replace_span(root, app, "    /** Single optional archive owner.", "    private lateinit var runtimeImpl:")
    replace_span(root, app, "    private val ocrOwner: OcrManager", "    /** One process-owned AI boundary;",
                 "    private val ocrOwner: OcrManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {\n"
                 "        OcrManager.shared(this, BuildConfig.VERSION_CODE.toLong()) { event ->\n"
                 "            val messageGeneration = ocrMessageGeneration(event)\n"
                 "            val scope = parseFloatingScope(event.diagnosticScope, messageGeneration)\n"
                 "                ?: messageGeneration?.let { FloatingFactScope(it) }\n"
                 "            publishFloating(scope?.copy(requestId = event.requestId), \"ocr.host\", event.code,\n"
                 "                event.failureKind?.name, event.nature.toSourceEventNature(),\n"
                 "                normalEvidence = event.result in setOf(\"SUCCESS\", \"EMPTY\", \"EMPTY_RESULT\") &&\n"
                 "                    event.code.startsWith(\"OCR_CLIENT_REQUEST_\"))\n"
                 "        }\n"
                 "    }\n\n")
    replace_span(root, app, "    private val aiOwner: AiModelSystem", "    /** Process-owned conversation storage.",
                 "    private val aiOwner: AiModelSystem by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {\n"
                 "        AiModelSystem.forProcess(this) { fact ->\n"
                 "            val origin = parseFloatingScope(fact.diagnosticScope)\n"
                 "            publishFloating(origin?.copy(actionId = fact.requestDigest),\n"
                 "                \"ai.generation\", if (fact.transportStage) \"MODEL_TRANSPORT_STAGE\" else \"MODEL_ATTEMPT\",\n"
                 "                fact.code, fact.nature.toSourceEventNature(),\n"
                 "                normalEvidence = fact.normalProgressEvidence)\n"
                 "        }\n"
                 "    }\n\n")
    replace_span(root, app, "    private val conversationData: ConversationData", "    private val textInput",
                 "    private val conversationData: ConversationData by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {\n"
                 "        ConversationData.forProcess(this)\n"
                 "    }\n\n")
    replace_span(root, app, "    private val textInput", "    /** A transaction instance per selected conversation.",
                 "    private val textInput by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {\n"
                 "        TextInput(runtimeImpl, onSegmentConfirmed = { scope, requestId, _, _, _ ->\n"
                 "            val origin = parseFloatingScope(scope)\n"
                 "            publishFloating(origin?.copy(requestId = requestId), \"input.execution\",\n"
                 "                \"INPUT_SEGMENT_CONFIRMED\", null, SourceEventNature.NORMAL, normalEvidence = true)\n"
                 "        }, onResult = { scope, requestId, _, result ->\n"
                 "            val origin = parseFloatingScope(scope)\n"
                 "            publishFloating(origin?.copy(requestId = requestId), \"input.execution\",\n"
                 "                \"INPUT_RESULT\", result.status.name, result.nature.toSourceEventNature(),\n"
                 "                normalEvidence = result.status == InputStatus.COMPLETE)\n"
                 "        })\n"
                 "    }\n\n")
    replace_span(root, app,
                 "        createMessageTransaction(runtimeImpl, runtimeImpl, textInput, aiOwner, conversationData, ocrOwner, target) { fact ->",
                 "    /** Called only by an admitted main business,",
                 "        createMessageTransaction(runtimeImpl, runtimeImpl, textInput, aiOwner, conversationData, ocrOwner, target) { fact ->\n"
                 "            if (!fact.normalProgressEvidence) return@createMessageTransaction\n"
                 "            val origin = parseFloatingScope(fact.diagnosticScope, fact.generation, fact.transactionId)\n"
                 "            val scope = origin ?: FloatingFactScope(fact.generation, fact.taskDigest, fact.transactionId)\n"
                 "            publishFloating(scope, \"message.transaction\", fact.outcome?.name ?: \"FRAME_EVIDENCE\",\n"
                 "                fact.reason, SourceEventNature.NORMAL, normalEvidence = true)\n"
                 "        }\n\n")
    app_path = root / app
    source = app_path.read_text(encoding="utf-8")
    anchor = "        val observation = observationOwner"
    assert source.count(anchor) == 1
    end = "    }\n\n\n}"
    assert source.count(end) == 1
    installer = "installRuntimeFactSink" if "installRuntimeFactSink" in source else "installObservationSink"
    replacement = (
        f"        runtimeImpl.{installer} {{ fact ->\n"
        "            publishRuntimeVisual(fact, SourceEventNature.valueOf(fact.nature.name))\n"
        "        }\n"
        "        AccessibilityAccess.installDiagnosticSink { fact ->\n"
        "            if (fact.kind == AccessibilityDiagnosticKind.CONNECTED ||\n"
        "                fact.kind == AccessibilityDiagnosticKind.DISCONNECTED\n"
        "            ) {\n"
        "                FloatingWindowService.feedbackChanged()\n"
        "                onAccessibilityConnectionChanged?.invoke()\n"
        "            }\n"
        "        }\n"
    )
    end_at = source.index(end, source.index(anchor))
    app_path.write_text(source[:source.index(anchor)] + replacement + source[end_at:], encoding="utf-8")
    replace_span(root, app, "private fun ScreenBounds.toObservationBounds()", "private fun String.toSourceEventNature()")
    replace_span(root, app, "    /** Process-owned conversation storage. Observation consumes facts only. */",
                 "    private val conversationData:", "    /** Process-owned conversation storage. */\n")
    app_path = root / app
    source = app_path.read_text(encoding="utf-8")
    tail = "private fun String.toObservationNature()"
    assert source.count(tail) == 1
    source = source[:source.index(tail)] + """/** Validate the producer-provided scope without consulting current runtime state. */
private fun parseFloatingScope(
    token: String?, expectedGeneration: Long? = null, expectedTransaction: String? = null
): FloatingFactScope? {
    val parts = token?.split('/') ?: return null
    if (parts.size !in 3..4 || !parts[0].matches(Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,95}")) ||
        !parts[2].matches(Regex("[a-f0-9]{64}"))) return null
    val leaf = parts.getOrNull(3)
    if (leaf != null && (!leaf.matches(Regex("[a-f0-9]{64}")) ||
            (expectedTransaction != null && expectedTransaction != leaf))) return null
    val generation = parts[1].toLongOrNull()?.takeIf { it >= 0 } ?: return null
    if (expectedGeneration != null && expectedGeneration != generation) return null
    return FloatingFactScope(generation, parts[2], leaf ?: expectedTransaction)
}

private fun ocrMessageGeneration(event: OcrDiagnosticEvent): Long? {
    val parts = event.correlationId?.split('-')
    if (parts?.size != 4 || parts[0] != "message" || parts[3].toIntOrNull()?.let { it >= 0 } != true)
        return null
    return parts[1].toLongOrNull()?.takeIf { it >= 0 }
}
"""
    app_path.write_text(source, encoding="utf-8")
    strip_lines(root, app, lambda line:
                line.startswith("import com.freedom.observation.") or
                line.startswith(("import java.io.File", "import com.freedom.accessibility.api.AccessibilityFaultScreenshot",
                                 "import com.freedom.accessibility.api.AccessibilityFaultContext",
                                 "import com.freedom.accessibility.api.readFaultScreenshot",
                                 "import com.freedom.accessibility.api.AccessibilityFaultNodes",
                                 "import com.freedom.accessibility.api.readFaultNodes")))

    # In the detached copy only, remove the assertion requiring the removed module
    # and its installation. Keep all other gates, including negative observation
    # dependency fixtures, actual registered tests and module graph checks.
    gate = "tools/architecture/verify.py"
    edit(root, gate, "    observation(root)\n", "")
    edit(root, gate,
         '        "ocr-plugin-api/src/main/java/com/freedom/ocr/api/OcrPerformanceDiagnostics.kt": {"OcrPerformanceDiagnostics", "OcrSlowCallObservation"},\n', "")
    edit(root, gate,
         '        "ocr-plugin-api/src/main/java/com/freedom/ocr/api/OcrPluginDiagnosticWire.kt": {"OcrPluginDiagnosticWire"},\n', "")
    edit(root, gate,
         '    assert "AccessibilityAccess.installDiagnosticSink" in host and "Observation.forProcess(" in host\n'
         '    assert re.search(r"source\\.submit\\(\\s*ObservationRecord\\.fromAccessibility\\(", host), "Missing accessibility fact submission"',
         '    assert "AccessibilityAccess.installDiagnosticSink" in host\n'
         '    if (root / "observation").is_dir():\n'
         '        assert "Observation.forProcess(" in host\n'
         '        assert re.search(r"source\\.submit\\(\\s*ObservationRecord\\.fromAccessibility\\(", host), "Missing accessibility fact submission"\n'
         '    else:\n'
         '        assert "AccessibilityDiagnosticKind.CONNECTED" in host and "AccessibilityDiagnosticKind.DISCONNECTED" in host\n'
         '        assert "FloatingWindowService.feedbackChanged()" in host\n')
    boundary_tests = "tools/architecture/test_module_boundaries.py"
    replace_span(root, boundary_tests,
                 "    def test_observation_semantic_factories_preserve_host_submission_boundary(self):",
                 "    def test_independent_capability_rejects_reexposure(self):",
                 """    def test_retired_observation_keeps_only_runtime_ui_fact_consumers(self):
        source_root = Path(__file__).resolve().parents[2]
        host = (source_root / "app/src/main/java/com/freedom/FreedomApplication.kt").read_text(encoding="utf-8")
        self.assertFalse((source_root / "observation").exists())
        self.assertIn("runtimeImpl.installRuntimeFactSink", host)
        self.assertIn("publishRuntimeVisual(fact", host)
        self.assertIn("AccessibilityDiagnosticKind.CONNECTED", host)
        self.assertIn("AccessibilityDiagnosticKind.DISCONNECTED", host)
        self.assertNotRegex(host, r"com\\.freedom\\.observation|ObservationRecord|Observation\\.forProcess")

""")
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
    helper = "    /** Test-only isolation: execute the real observation implementation"
    observation_helper = "    private fun ocrObservationRecord(event: OcrDiagnosticEvent) ="
    assert source.count(observation_helper) == 1
    source = source[:source.index(observation_helper)] + source[source.index(helper):]
    assert source.count(helper) == 1
    source = source[:source.index(helper)].rstrip() + "\n}\n"
    (root / ocr_test).write_text(source, encoding="utf-8")
    strip_lines(root, ocr_test, lambda line:
                line.startswith(("import com.freedom.observation.", "import com.freedom.ocrObservation",
                                 "import com.freedom.ocr.OcrDiagnosticEvent", "import com.freedom.ocr.api.OcrPerformanceDiagnostics",
                                 "import java.nio.file.Files", "import java.util.concurrent.", "import java.util.zip.ZipFile")))
    residual_test = (root / ocr_test).read_text(encoding="utf-8")
    print("OCR observation test residue:", [line for line in residual_test.splitlines()
          if re.search(r"com\\.freedom\\.observation|ocrObservationRecord|isolatedObservation|exportPersistedEvents", line)], flush=True)
    assert not re.search(r"com\.freedom\.observation|ocrObservationRecord|isolatedObservation|exportPersistedEvents", residual_test)
    print("OBS T14 removed adapter-only test cases:", sorted(observation_cases), flush=True)
    ledger = root / "docs/audits/TEST-OWNERSHIP-LEDGER.json"
    data = json.loads(ledger.read_text(encoding="utf-8"))
    data["gradle"] = [entry for entry in data["gradle"] if not entry["path"].startswith("observation/")]
    app_test = "app/src/test/java/com/freedom/RuntimeObservationContractTest.kt"
    assert (root / app_test).is_file()
    (root / app_test).unlink()
    data["gradle"] = [entry for entry in data["gradle"] if entry["path"] != app_test]
    boundary_entry = next(entry for entry in data["python"]
                          if entry["path"] == "tools/architecture/test_module_boundaries.py")
    assert "test_observation_semantic_factories_preserve_host_submission_boundary" in boundary_entry["cases"]
    boundary_entry["cases"] = [
        "test_retired_observation_keeps_only_runtime_ui_fact_consumers"
        if case == "test_observation_semantic_factories_preserve_host_submission_boundary" else case
        for case in boundary_entry["cases"]
    ]
    entries = [entry for entry in data["gradle"] if entry["path"] == ocr_test]
    assert len(entries) == 1
    registered = entries[0]["cases"]
    assert observation_cases <= set(registered), "Unregistered observation test removal"
    entries[0]["cases"] = [case for case in registered if case not in observation_cases]
    assert "successfulEmptyOcrResultRemainsDistinctFromFailure" in entries[0]["cases"]
    assert len(entries[0]["cases"]) == len(registered) - len(observation_cases)
    ledger.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    retire_ocr_observation_pipe(root)
    retire_fault_nodes(root)
    # Reload the ledger after removing only the dedicated fault-tree test.
    data = json.loads(ledger.read_text(encoding="utf-8"))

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
                          r"\b(?:installObservationSink|readFaultScreenshot|readFaultNodes|reportFloating|"
                          r"OcrPluginDiagnosticChannel|OcrPluginDiagnosticWire|OcrPerformanceDiagnostics|"
                          r"OcrPluginDiagnosticRelay|CAPABILITY_DIAGNOSTIC_PIPE|EXTRA_DIAGNOSTIC_WRITE_FD|"
                          r"EXTRA_DIAGNOSTIC_REQUEST_ID)\b")
    for name in verify.tracked_paths(root):
        if name.startswith(("docs/", "tools/architecture/")) or verify.test_source(name):
            continue
        file = root / name
        if not file.is_file():
            continue
        if name.startswith("app/src/main/") and file.suffix in {".kt", ".java"}:
            assert not residual.search(file.read_text(encoding="utf-8")), f"OBS host residue: {name}"
        if file.suffix in {".kt", ".java", ".xml", ".gradle", ".kts", ".yml"}:
            match = re.search(r"com\.freedom\.observation\b|:observation\b|OcrPluginDiagnosticChannel|"
                                 r"OcrPluginDiagnosticWire|OcrPerformanceDiagnostics|OcrPluginDiagnosticRelay|"
                                 r"CAPABILITY_DIAGNOSTIC_PIPE|EXTRA_DIAGNOSTIC_WRITE_FD|EXTRA_DIAGNOSTIC_REQUEST_ID",
                                 file.read_text(encoding="utf-8"))
            assert not match, f"OBS dependency residue: {name}: {match.group(0)}"
    app_host = (root / "app/src/main/java/com/freedom/FreedomApplication.kt").read_text(encoding="utf-8")
    assert app_host.count("AccessibilityAccess.installDiagnosticSink") == 1
    assert "AccessibilityDiagnosticKind.CONNECTED" in app_host and "AccessibilityDiagnosticKind.DISCONNECTED" in app_host
    assert "Observation" not in app_host and "observation" not in app_host, \
        [line for line in app_host.splitlines() if "Observation" in line or "observation" in line]
    print("OBS retirement reverse scan PASS", flush=True)
    run(root, sys.executable, "-m", "unittest", "discover", "-s", "tools/architecture", "-p", "test_*.py", "-v")
    run(root, sys.executable, "tools/architecture/verify.py")
    tasks = sorted({f":{Path(module).name}:{report.split('/')[-1]}"
                    for entry in data["gradle"]
                    for module, report in [entry["report"].split("/build/", 1)]})
    ocr_cache = Path(os.environ.get("FREEDOM_OCR_CACHE_DIR", Path.home() / ".cache/freedom-ocr"))
    run(root, "gradle", "--no-daemon", "--build-cache",
        f"-PfreedomOcrCacheDir={ocr_cache}",
        *tasks, ":app:assembleDebug", ":ocr-plugin:assembleDebug")
    run(root, sys.executable, "tools/architecture/verify.py", "--gradle-results")
    app_apks = list((root / "app/build/outputs/apk/debug").glob("*.apk"))
    ocr_apks = list((root / "ocr-plugin/build/outputs/apk/debug").glob("*.apk"))
    assert len(app_apks) == 1 and len(ocr_apks) == 1
    run(root, sys.executable, "tools/architecture/verify.py", "--apk", str(app_apks[0]))
    import zipfile
    for apk in app_apks + ocr_apks:
        with zipfile.ZipFile(apk) as archive:
            dex = [name for name in archive.namelist() if re.fullmatch(r"classes\d*\.dex", name)]
            assert dex, f"No DEX evidence in {apk.name}"
            for name in dex:
                data = archive.read(name)
                assert b"Lcom/freedom/observation/" not in data, f"Observation remains in {apk.name}"
                for retired_symbol in (b"Lcom/freedom/ocr/OcrPluginDiagnosticChannel;",
                                       b"Lcom/freedom/ocr/api/OcrPluginDiagnosticWire;",
                                       b"Lcom/freedom/ocr/api/OcrPerformanceDiagnostics;",
                                       b"Lcom/freedom/ocr/plugin/runtime/OcrPluginDiagnosticRelay;"):
                    assert retired_symbol not in data, f"OCR archive diagnostics remain in {apk.name}: {retired_symbol!r}"
    print("OBS_T14_PASS: isolated retirement, retained regression, dual APK and DEX reverse scan", flush=True)


if __name__ == "__main__":
    assert (ROOT / "observation").is_dir()
    with tempfile.TemporaryDirectory(prefix="obs-retirement-") as temp:
        scratch = Path(temp) / "worktree"
        run(ROOT, "git", "worktree", "add", "--detach", str(scratch), "HEAD")
        try:
            assert scratch.resolve() != ROOT.resolve()
            retire(scratch)
        finally:
            run(ROOT, "git", "worktree", "remove", "--force", str(scratch))
