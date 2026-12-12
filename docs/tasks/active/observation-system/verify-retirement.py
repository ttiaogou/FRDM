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



def retire_fault_capture_and_segments(root):
    """Detached worktree only: keep real platform reads, gesture receipts and UI facts."""
    api = "accessibility/api/AccessibilityTypes.kt"
    replace_span(root, api, "/** Read-only fault evidence is distinct", "enum class CaptureStage")
    edit(root, api, "    FAULT_SCOPE, TARGET_WINDOW, READ_ADMISSION, PRE_CAPTURE,", "    READ_ADMISSION, PRE_CAPTURE,")
    edit(root, api, ", AMBIGUOUS_WINDOW }", " }")
    replace_span(root, api, "    /** One bounded platform image request.", "\n}\n\n/** Platform-only diagnostic metadata.",
                 """    /** One bounded image request for the authorized exact window and region. */
    fun captureWindow(
        expected: WindowSnapshot,
        expectedStatus: AccessibilityStatus,
        region: ScreenBounds,
        isCurrent: () -> Boolean
    ): AccessibilityReadResult<WindowImage> = AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR)
""")
    edit(root, api, "    val capturePurpose: CapturePurpose? = null,\n", "")
    replace_span(root, api, "/** Trigger time and optional historical platform facts.", "/** Obtain the single platform contract")

    query = "accessibility/query/WindowQuery.kt"
    replace_span(root, query, "/** Use only this read's window list.", "private const val VISUALIZATION_MARKER")
    replace_span(root, query, "    private fun packageOf(", "    private inline fun <T> withWindows",
                 """    private fun packageOf(window: AccessibilityWindowInfo): String? {
        val root = window.root ?: return null
        return try {
            root.packageName?.toString()
        } finally {
            root.recycle()
        }
    }

""")
    edit(root, query, "        allowVisualization: Boolean,\n        faultEvidence: Boolean = false\n", "        allowVisualization: Boolean\n")
    replace_span(root, query, "        // Fault screenshot validation reads", "        fun contains(", "        val budget = ReadBudget()\n\n")
    replace_span(root, query, "            val before = if (faultEvidence)", "            if (!matches(current) || !contains",
                 """            val before = list.map(::stamp)
            val target = list.firstOrNull { it.id == expected.windowId && it.isActive }
                ?: return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)
            val current = stamp(target)
            fun matches(value: WindowStamp) = snapshot(value) == expected
            if (!isCurrent()) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)
            val actualPackage = packageOf(target)
            if (actualPackage != targetPackage || expected.packageName != targetPackage)
                return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)
""")
    edit(root, query, "            val verified = if (!faultEvidence) verify(before, list.size, listOf(expected.windowId))\n            else isCurrent()",
         "            val verified = verify(before, list.size, listOf(expected.windowId))")
    replace_span(root, query, "    /** Read root ownership only;", "    fun nodeSnapshot(",
                 """    /** Capture the exact authorized window and region through the unique platform entry. */
    fun captureWindow(
        expected: WindowSnapshot,
        region: ScreenBounds,
        stillOwned: () -> Boolean
    ): AccessibilityReadResult<WindowImage> =
        captureScreenshot(service, expected, region, { isCurrent() && stillOwned() }) {
            validateWindow(expected, region, checkObstructions = false, allowVisualization = false)
        }

""")
    screenshot = "accessibility/screenshot/ScreenshotCapture.kt"
    edit(root, screenshot, "    validateBefore: Boolean,\n", "")
    edit(root, screenshot,
         """    if (validateBefore) {
        val validation = validate()
        if (validation !is AccessibilityReadResult.Success)
            return when (validation) {
                is AccessibilityReadResult.Rejected -> validation.copy(captureStage = CaptureStage.PRE_CAPTURE)
                is AccessibilityReadResult.Partial -> fail(validation.reason, CaptureStage.PRE_CAPTURE)
                is AccessibilityReadResult.Success -> error("unreachable")
            }
    }""",
         """    val validation = validate()
    if (validation !is AccessibilityReadResult.Success)
        return when (validation) {
            is AccessibilityReadResult.Rejected -> validation.copy(captureStage = CaptureStage.PRE_CAPTURE)
            is AccessibilityReadResult.Partial -> fail(validation.reason, CaptureStage.PRE_CAPTURE)
            is AccessibilityReadResult.Success -> error("unreachable")
        }""")
    admission = "accessibility/query/ReadBudget.kt"
    edit(root, admission, "import com.freedom.accessibility.api.CapturePurpose\n", "")
    edit(root, admission, " * Business screenshots and fault screenshots retain their own slots.", " * Screenshots retain their own slot.")
    edit(root, admission, "    private val faultScreenshot = AtomicBoolean(false)\n", "")
    edit(root, admission, "        purpose: CapturePurpose = CapturePurpose.BUSINESS,\n", "")
    replace_span(root, admission, "        val lane = if (!screenshotRequest)", "        val invocation = BusinessQuery()",
                 """        if (screenshotRequest) {
            if (!screenshot.compareAndSet(false, true)) return AccessibilityReadResult.Rejected(ReadRejection.BUSY)
            return try {
                block { true }
            } finally {
                screenshot.set(false)
            }
        }
        val lane = when (operation) {
            QueryOperation.ACTION_WINDOW, QueryOperation.EDITOR -> action
            else -> observation
        }
""")
    # Preserve the detailed traversal budget and normal admission deadline.
    edit(root, admission, "        // Fault trees retain their own time budget. Business trees consume the\n"
         "        // enclosing query deadline instead of starting a later, unreachable timer.",
         "        // Normal tree reads consume the enclosing query deadline.")
    service = "accessibility/service/FreedomAccessibilityService.kt"
    edit(root, service, "            purpose: CapturePurpose = CapturePurpose.BUSINESS,\n", "")
    edit(root, service, "            purpose: CapturePurpose,\n            screenshotRequest: Boolean,", "            screenshotRequest: Boolean,")
    edit(root, service, "readCurrent(scope, topologyOnly, purpose, screenshotRequest, queryOperation, block)",
         "readCurrent(scope, topologyOnly, screenshotRequest, queryOperation, block)")
    edit(root, service, "queryAdmission.run(screenshotRequest, purpose, queryOperation)", "queryAdmission.run(screenshotRequest, queryOperation)")
    edit(root, service,
         """                        (purpose == CapturePurpose.FAULT_EVIDENCE ||
                            connection.snapshot().interruptCount == scope.interruptCount &&
                                revisionSource.get() == revision)""",
         """                        connection.snapshot().interruptCount == scope.interruptCount &&
                        revisionSource.get() == revision""")
    edit(root, service, "purpose == CapturePurpose.BUSINESS && service.windowRevision.get() != contentRevision",
         "service.windowRevision.get() != contentRevision")
    replace_span(root, service, "        override fun captureWindow(", "        override fun accessEditor(",
                 """        override fun captureWindow(
            expected: WindowSnapshot,
            expectedStatus: AccessibilityStatus,
            region: ScreenBounds,
            isCurrent: () -> Boolean
        ): AccessibilityReadResult<WindowImage> {
            val start = status()
            fun rejected(result: AccessibilityReadResult.Rejected) =
                diagnostics.captureRejected(start, expected.windowId, result)
            if (start != expectedStatus || !isCurrent())
                return rejected(AccessibilityReadResult.Rejected(ReadRejection.STALE, captureStage = CaptureStage.READ_ADMISSION))
            fun currentCaptureScope(): Boolean = status() == expectedStatus && isCurrent()
            var image: WindowImage? = null
            val result = read(screenshotRequest = true) { query ->
                val value = query.captureWindow(expected, region, ::currentCaptureScope)
                if (value is AccessibilityReadResult.Success) image = value.value
                value
            }
            if (result is AccessibilityReadResult.Success && currentCaptureScope()) return result
            image?.close()
            return rejected(if (result is AccessibilityReadResult.Rejected)
                if (result.captureStage != null) result else result.copy(captureStage = CaptureStage.READ_ADMISSION)
            else AccessibilityReadResult.Rejected(ReadRejection.STALE, captureStage = CaptureStage.POST_CAPTURE))
        }

""")
    diag = "accessibility/service/AccessibilityDiagnostics.kt"
    edit(root, diag, "import com.freedom.accessibility.api.CapturePurpose\n", "")
    edit(root, diag, "        purpose: CapturePurpose,\n", "")
    edit(root, diag, "reason = rejection.reason, capturePurpose = purpose,", "reason = rejection.reason,")

    # Runtime's common facts are still consumed by the UI. Remove only the
    # historical scene construction and the dedicated segment publisher.
    types = "runtime/api/RuntimeTypes.kt"
    strip_lines(root, types, lambda l: "import com.freedom.accessibility.api.AccessibilityFaultContext" in l or
                l.strip() in {"ACTION_SEGMENT_DISPATCHED,", "ACTION_SEGMENT_RESULT,",
                              "ACTION_POINTER_RELEASE_DISPATCHED,", "ACTION_POINTER_RELEASE_RESULT,"})
    edit(root, types, "    /** Optional historical platform facts and trigger time, never capture approval. */\n"
         "    val faultContext: AccessibilityFaultContext? = null,\n", "")
    edit(root, types, "    val pageReadBoundary: String? = null,\n    val gestureSegment: com.freedom.gesture.api.GestureSegmentFact? = null",
         "    val pageReadBoundary: String? = null")
    runtime = "runtime/control/PublicRuntimeImpl.kt"
    strip_lines(root, runtime, lambda l: l.strip().startswith(("private var gestureSegmentSink", "@Volatile private var gestureSegmentSink",
                                                                "segmentSink:", "gestureSegmentSink =", "override val onSegmentFact =")))
    replace_span(root, runtime, "            val exactPage = evidence?.takeIf", "            val intent = gestureRequest?.intent")
    edit(root, runtime, "                    context, owner?.businessId", "                    owner?.businessId")
    edit(root, runtime, "                    evidence.takeIf { kind == RuntimeFactKind.PAGE_SNAPSHOT || unknownEvent != null ||\n"
         "                        (context != null && exactPage == it?.version) },",
         "                    evidence.takeIf { kind == RuntimeFactKind.PAGE_SNAPSHOT || unknownEvent != null },")
    replace_span(root, runtime, "    private fun actionSegmentObserver(", "    private fun handleActionDrained(")

    gesture_api = "gesture/api/GestureApi.kt"
    replace_span(root, gesture_api, "/** Immutable timing facts from the physical adapter;", "fun interface GestureListener")
    replace_span(root, gesture_api, "    /** Optional actual consumer of read-only physical timing", "    /** The physical slot actually drained")
    physical = "gesture/api/GesturePhysicalTypes.kt"
    edit(root, physical, "import com.freedom.gesture.api.GestureStatus\n\n", "")
    replace_span(root, physical, "    /** Optional adapter evidence;", "\n}\n\ninternal enum class GestureSubmission")
    engine = "gesture/execution/GestureEngine.kt"
    replace_span(root, engine, "                    override val onSegment:", "                },\n                command.id, guard")
    dispatcher = "gesture/android/AndroidGestureDispatcher.kt"
    replace_span(root, dispatcher, "        val observer = listener.onSegment", "        var dispatchTimestampReported")
    edit(root, dispatcher, "import com.freedom.gesture.api.GestureStatus\n", "")
    replace_span(root, dispatcher, "                // Cannot establish a terminal platform receipt", "            val releaseDescription =",
                 "                // No terminal receipt: keep the physical slot until real drain.\n                return\n            }\n")
    edit(root, dispatcher, "                segmentFact(previousStrokeIndex, GestureStatus.NOT_DISPATCHED, \"POINTER_RELEASE_PREPARATION_FAILED\")\n", "")
    replace_span(root, dispatcher, "            when {\n                release.isFailure -> segmentFact", "            // A refused/unknown release")
    edit(root, dispatcher, "            val release = runCatching {", "            runCatching {")
    strip_lines(root, dispatcher, lambda l: l.strip().startswith(("segmentFact(", "var dispatchedAt:", "if (result && observer != null)",
                                                                 "if (accepted) dispatchedAt?.let")))
    # Removing timing reports must not remove a platform call, terminal callback,
    # retained-pointer cleanup, or the original command timeout/drain.
    d = (root / dispatcher).read_text(encoding="utf-8")
    assert "continueStroke(releasePath, 0L, 1L, false)" in d
    assert d.count("service.dispatchGesture(") == 3
    assert d.count("releaseContinuedPointer(previousStroke, index - 1)") == 3
    assert "if (terminalDelivered || receiptDelivered) return" in d
    assert "command.plannedDurationMs + 3000L" in (root / engine).read_text(encoding="utf-8")

    retire_fault_segment_tests(root)
    retire_fault_segment_gates(root)

    forbidden = re.compile(r"\b(?:AccessibilityFaultContext|AccessibilityFaultScreenshot|AccessibilityFaultNodes|"
                           r"readFaultScreenshot|readFaultNodes|readFaultTarget|selectFaultTarget|faultScreenshot|faultNodes|"
                           r"CapturePurpose|FAULT_EVIDENCE|FAULT_SCOPE|GestureSegmentFact|onSegmentFact|onSegment|"
                           r"gestureSegmentSink|gestureSegment|actionSegmentObserver|segmentSink|segmentFact|"
                           r"ACTION_SEGMENT_DISPATCHED|ACTION_SEGMENT_RESULT|ACTION_POINTER_RELEASE_DISPATCHED|"
                           r"ACTION_POINTER_RELEASE_RESULT|faultContext)\b")
    # Collect every match before failing, so no consumer is hidden behind the
    # first failure. Include test code; the forbidden set is unchanged.
    residues = []
    scanned = 0
    for name in sorted(verify.tracked_paths(root)):
        f = root / name
        if f.suffix == ".kt" and f.is_file():
            scanned += 1
            for line_no, line in enumerate(f.read_text(encoding="utf-8").splitlines(), 1):
                for match in forbidden.finditer(line):
                    residues.append(f"{name}:{line_no}: {match.group(0)}")
    print(f"First batch complete reverse scan: {scanned} Kotlin files, {len(residues)} residual references", flush=True)
    for residue in residues:
        print("First batch observation-only residue:", residue, flush=True)
    assert not residues, f"First batch has {len(residues)} observation-only residual references"
    print("OBS strict first batch: fault nodes/screenshots, historical context and segment diagnostics removed", flush=True)


def retire_fault_segment_tests(root):
    ledger = root / "docs/audits/TEST-OWNERSHIP-LEDGER.json"
    data = json.loads(ledger.read_text(encoding="utf-8"))
    def remove_case(name, case, next_case):
        replace_span(root, name, "    @Test fun " + case + "(", "    @Test fun " + next_case + "(")
        entry = next(e for e in data["gradle"] if e["path"] == name)
        assert entry["cases"].count(case) == 1
        entry["cases"].remove(case)
        print("Retired exclusive case:", name, case, flush=True)

    query_test = "accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityQueryTest.kt"
    edit(root, query_test, "import com.freedom.accessibility.query.selectFaultTarget\n", "")
    edit(root, query_test, "    private data class FaultWindow(val id: Int, val active: Boolean, val owner: ReadRejection? = null)\n\n", "")
    remove_case(query_test, "faultSelectionPreservesActiveTargetAndLegacyScreenshotRange",
                "faultSelectionRejectsAmbiguityUnknownRootAndIncompleteListWithoutLeakingRoots")
    remove_case(query_test, "faultSelectionRejectsAmbiguityUnknownRootAndIncompleteListWithoutLeakingRoots",
                "faultSelectionReleasesIdentityOnScopeLossDeadlineAndPlatformException")
    remove_case(query_test, "faultSelectionReleasesIdentityOnScopeLossDeadlineAndPlatformException",
                "singleWindowReadRequiresUnchangedTargetAndActualRoot")
    p = root / query_test
    source = p.read_text(encoding="utf-8")
    start = source.index("                    assertEquals(AccessibilityReadResult.Success(4),\n",
                         source.index("    @Test fun concurrentQueryIsRejectedWithoutWaitingAndPermitIsReleasedOnFailure("))
    end = source.index("                    AccessibilityReadResult.Success(5)", start)
    p.write_text(source[:start] + source[end:], encoding="utf-8")
    replace_span(root, query_test, "        assertTrue(runCatching {\n            admission.run<Int>(screenshotRequest = true, purpose = CapturePurpose.FAULT_EVIDENCE)",
                 "    @Test fun foreignUnknownAndWrongWindowNodesCannotEnterTargetSnapshot(", "    }\n\n")
    p = root / query_test
    source = p.read_text(encoding="utf-8")
    start = source.index("            assertEquals(AccessibilityReadResult.Success(5),\n                admission.run(screenshotRequest = true, purpose = CapturePurpose.FAULT_EVIDENCE)",
                         source.index("    @Test fun deadlineReturnsBeforePhysicalDrainAndDiscardsLateResult("))
    end = source.index("        } finally {\n            drain.countDown()", start)
    p.write_text(source[:start] + source[end:], encoding="utf-8")
    replace_span(root, query_test, "        assertTrue(later.sameCaptureScope(expected, CapturePurpose.FAULT_EVIDENCE))",
                 "    @Test fun captureRetainsPurposeSpecificTargetRevisionContract(",
                 """        assertNotEquals(expected, later)
        assertNotEquals(expected, expected.copy(authorization = AccessibilityAuthorization.NOT_GRANTED))
        assertNotEquals(expected, expected.copy(target = AccessibilityTarget("com.example.other")))
        assertNotEquals(expected, expected.copy(connectionGeneration = 2))
    }

""")
    edit(root, query_test, "        // Fault read scope ignores topology notifications, but business scope does not.\n", "")
    edit(root, query_test, "        assertTrue(expected.copy(windowTopologyRevision = 8).sameCaptureScope(expected, CapturePurpose.FAULT_EVIDENCE))\n"
         "        assertFalse(expected.copy(windowTopologyRevision = 8).sameCaptureScope(expected, CapturePurpose.BUSINESS))",
         "        assertNotEquals(expected, expected.copy(windowTopologyRevision = 8))")

    diag_test = "accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityDiagnosticsTest.kt"
    edit(root, diag_test, "diagnostics.captureRejected(scope, CapturePurpose.BUSINESS, 9, rejection)", "diagnostics.captureRejected(scope, 9, rejection)")
    edit(root, diag_test, "        assertEquals(CapturePurpose.BUSINESS, actual.capturePurpose)\n", "")
    replace_span(root, diag_test, "        val noTarget = AccessibilityReadResult.Rejected", "        diagnostics.install { error(\"observer unavailable\") }")
    edit(root, diag_test, "diagnostics.captureRejected(scope, CapturePurpose.FAULT_EVIDENCE, 9, rejection)", "diagnostics.captureRejected(scope, 9, rejection)")

    page = "runtime/test/RuntimePageObservationTest.kt"
    remove_case(page, "faultCaptureReusesBoundaryStatusWithoutRepeatingPlatformGuard",
                "faultScreenshotUsesCurrentAuthorizedWindowWithoutBusinessPageOrRetry")
    remove_case(page, "faultScreenshotUsesCurrentAuthorizedWindowWithoutBusinessPageOrRetry",
                "failedReadInvalidatesOldPageAndRecoversFromEvent")
    # This mixed case keeps its actual normal capture and failure-stage assertion.
    replace_span(root, page, "            val readsBeforeFault = source.reads.get()", "    @Test fun failedReadInvalidatesOldPageAndRecoversFromEvent(",
                 """            assertTrue(source.captureTargets.isEmpty())
            val failure = runtime.capturePage(lease, consumer.pages.last(), source.window.bounds) as AccessibilityReadResult.Rejected
            assertEquals(CaptureStage.PLATFORM_CALLBACK, failure.captureStage)
            assertEquals(6, failure.screenshotErrorCode)
            assertEquals(listOf(source.window), source.captureTargets)
        }
    }

""")
    edit(root, page, "        val capturePurposes = CopyOnWriteArrayList<CapturePurpose>()\n", "")
    replace_span(root, page, "        val faultWindowSelections = AtomicInteger()", "        val reads = AtomicInteger()",
                 """        override fun captureWindow(expected: WindowSnapshot, expectedStatus: AccessibilityStatus, region: ScreenBounds,
                                   isCurrent: () -> Boolean): AccessibilityReadResult<WindowImage> {
            captureTargets += expected
            return captureCall?.invoke(isCurrent) ?: AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR)
        }
""")
    p = root / page
    p.write_text(p.read_text(encoding="utf-8").replace("source.capturePurposes.isEmpty()", "source.captureTargets.isEmpty()"), encoding="utf-8")

    auth = "runtime/test/RuntimeAuthorizationTest.kt"
    edit(root, auth, "import com.freedom.accessibility.api.readFaultScreenshot\n", "")
    replace_span(root, auth, "            assertEquals(source.window, source.readFaultScreenshot(requireNotNull(fault.faultContext)).window)", "    @Test fun budgetWaitingBeforeAdmissionAndActualFaultEvidenceAfterAdmission(", "        }\n    }\n\n")
    # Preserve ownership, receipt, wait limit, child return, rejection, and
    # physical drain checks. Only segment publication/lock assertions retire.
    edit(root, auth, "runtime.installRuntimeFactSink(segmentSink = { facts += it }) { fact ->", "runtime.installRuntimeFactSink { fact ->")
    p = root / auth
    source = p.read_text(encoding="utf-8")
    first = source.index('            checkNotNull(listener!!.onSegmentFact)("unrelated-action"')
    end = source.index("            listener!!.onResult(GestureResult(request.id, GestureStatus.COMPLETED,", first)
    p.write_text(source[:first] + source[end:], encoding="utf-8")
    replace_span(root, auth, "            val segments = facts.filter { it.kind in setOf(\n", "            val submittedDrains = facts.filter")
    edit(root, auth, "        val segments = CopyOnWriteArrayList<RuntimeFact>()\n", "")
    edit(root, auth, "runtime.installRuntimeFactSink(segmentSink = { segments += it }) { fact ->", "runtime.installRuntimeFactSink { fact ->")
    p = root / auth
    source = p.read_text(encoding="utf-8")
    first = source.index("            val action = facts.single { it.kind == RuntimeFactKind.ACTION_REQUESTED }\n            val report = checkNotNull(listener!!.onSegmentFact)")
    end = source.index("            assertTrue(child.receipts.isEmpty())", first)
    p.write_text(source[:first] + source[end:], encoding="utf-8")
    p = root / auth
    source = p.read_text(encoding="utf-8")
    first = source.index("            // A late diagnostic retains its immutable source scope")
    end = source.index("            listener!!.onResult(GestureResult(request.id, GestureStatus.COMPLETED))", first)
    p.write_text(source[:first] + "            // A stale physical callback must not modify the new owner.\n" + source[end:], encoding="utf-8")
    # Keep authentic/forged and late source-fact protection in this mixed case.
    edit(root, auth, "            assertTrue(facts.filter { it.kind in setOf(RuntimeFactKind.STARTED, RuntimeFactKind.PAGE_AVAILABLE, RuntimeFactKind.ADMISSION) }\n                .all { it.faultContext == null })\n",
         "            assertTrue(facts.filter { it.kind in setOf(RuntimeFactKind.STARTED, RuntimeFactKind.PAGE_AVAILABLE, RuntimeFactKind.ADMISSION) }.none { it.faultConfirmed })\n")
    replace_span(root, auth, "            val scene = source.readFaultScreenshot(requireNotNull(fact.faultContext))",
                 "            val count = facts.count { it.kind == RuntimeFactKind.PAGE_FAULT }",
                 """            assertTrue(fact.faultConfirmed)
            assertEquals(0, called)
            runtime.reportPageFact(lease, "RETURN_CONTROL_UNAVAILABLE", RuntimeFactNature.FAULT)
            source.state = source.state.copy(windowRevision = source.state.windowRevision + 1)
            runtime.stop()
            assertEquals(0, called)
""")
    edit(root, auth, "            assertNull(late.faultContext?.pageVersion)\n", "            assertNull(late.pageVersion)\n")
    edit(root, auth, "            assertEquals(source.window, source.readFaultScreenshot(requireNotNull(late.faultContext)).window)\n", "")
    edit(root, auth, "            assertTrue(facts.filter { it.kind == RuntimeFactKind.STOPPED }.all { it.faultContext == null })", "            assertTrue(facts.filter { it.kind == RuntimeFactKind.STOPPED }.none { it.faultConfirmed })")
    for name in (auth, page):
        p = root / name
        source = p.read_text(encoding="utf-8")
        source = re.sub(r"\s*&& it\.faultContext (?:==|!=) null", "", source)
        source = re.sub(r"(?m)^[ \t]*assert(?:NotNull|Null)\([^\n]*\.faultContext\)\n", "", source)
        source = re.sub(r"(?m)^[ \t]*assert(?:False|Null)\([^\n]*(?:\.gestureSegment|\.onSegmentFact)[^\n]*\)\n", "", source)
        p.write_text(source, encoding="utf-8")

    # The public transaction's real fault classification, root task ownership,
    # and successful return to the parent do not require a capture payload.
    public_test = "transactions/test/PublicTransactionTest.kt"
    edit(root, public_test,
         "                assertEquals(root.rootTaskId, it.taskId)\n                assertNotNull(it.faultContext)\n",
         "                assertEquals(root.rootTaskId, it.taskId)\n")
    print("Retained public transaction fault classification, task identity and parent completion; retired only capture payload assertion", flush=True)

    gesture = "gesture/test/GestureStandaloneTest.kt"
    p = root / gesture
    source = p.read_text(encoding="utf-8")
    first = source.index("                override val onSegmentFact: (String, GestureSegmentFact) -> Unit =")
    end = source.index("            }))", first)
    p.write_text(source[:first] + source[end:], encoding="utf-8")
    p = root / gesture
    source = p.read_text(encoding="utf-8")
    first = source.index("            assertEquals(stages.size * 2, segmentFacts.size)")
    end = source.index("        } finally { engine.close() }", first)
    p.write_text(source[:first] + source[end:], encoding="utf-8")
    # Retain the actual independent receipt/drain/timeout behavior, not the
    # deleted diagnostic payload. The real timing comes from the physical spec.
    edit(root, gesture, "        val evidence = java.util.concurrent.LinkedBlockingQueue<GestureSegmentFact>()\n",
         "        val durations = java.util.concurrent.LinkedBlockingQueue<Long>()\n"
         "        val commands = java.util.concurrent.LinkedBlockingQueue<GestureSpec>()\n")
    edit(root, gesture, "                // A guard refusal is not another spatial platform dispatch.\n",
         "                durations.add(spec.durationMs + spec.additionalStrokes.sumOf { it.durationMs })\n"
         "                commands.add(spec)\n"
         "                // A guard refusal is not another spatial platform dispatch.\n")
    replace_span(root, gesture, "                override val onSegmentFact: (String, GestureSegmentFact) -> Unit =",
                 "            }\n            for (terminal in listOf(GestureStatus.COMPLETED, GestureStatus.CANCELLED))")
    replace_span(root, gesture, "                val accepted = evidence.poll(8, TimeUnit.SECONDS) ?: error(\"Missing accepted segment\")",
                 "                // Both actual release callback outcomes",
                 """                assertEquals(requireNotNull(durations.poll(8, TimeUnit.SECONDS)) + 3000L,
                    limits.poll(8, TimeUnit.SECONDS))
                assertNotNull(commands.poll(8, TimeUnit.SECONDS))
                assertTrue(results.isEmpty())
                assertTrue(drained.isEmpty())
""")
    replace_span(root, gesture, "\n            val accepted = evidence.poll(8, TimeUnit.SECONDS)",
                 "            // No terminal platform callback after a refusal:",
                 """\n            assertEquals(requireNotNull(durations.poll(8, TimeUnit.SECONDS)) + 3000L,
                limits.poll(8, TimeUnit.SECONDS))
            val spec = requireNotNull(commands.poll(8, TimeUnit.SECONDS))
            assertTrue(results.isEmpty())
            assertTrue(drained.isEmpty())
""")
    edit(root, gesture, "            assertEquals(accepted.generatedStart, unknown.generatedStart)\n            assertEquals(accepted.generatedEnd, unknown.generatedEnd)",
         """            val start = (spec.commands.first() as GesturePathCommand.MoveTo).point
            val end = (spec.additionalStrokes.last().commands.last() as GesturePathCommand.CubicTo).end
            assertEquals(start.x to start.y, unknown.generatedStart)
            assertEquals(end.x to end.y, unknown.generatedEnd)""")
    strip_lines(root, gesture, lambda l: "val segmentFacts =" in l or "checkNotNull(listener.onSegment)" in l or "assertNull(listener.onSegment)" in l)
    # All retained cases keep their original names/ledger ownership. Only
    # fault-selection/capture-exclusive cases are removed above.
    ledger.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def retire_fault_segment_gates(root):
    # Change only the detached copy's capability assertions, not the official
    # engineering gate or test ledger. Positive normal-read/gesture checks remain.
    gate = "tools/architecture/verify.py"
    edit(root, gate, '"AccessibilityReadResult", "CapturePurpose", "CaptureStage"', '"AccessibilityReadResult", "CaptureStage"')
    edit(root, gate, ', "AccessibilityFaultContext", "AccessibilityFaultScreenshot"', "")
    edit(root, gate, ', "GestureSegmentFact"', "")
    replace_span(root, gate, "    screenshot_entry = api.split(", "    runtime = code_without_comments((root / RUNTIME_IMPL)",
                 """    query = code_without_comments((root / ACC_QUERY).read_text(encoding="utf-8"))
    capture = query.split("fun captureWindow(", 1)[1].split("fun nodeSnapshot(", 1)[0]
    nodes = query.split("fun nodeSnapshot(", 1)[1].split("fun accessEditor(", 1)[0]
    assert capture.count("captureScreenshot(") == 1 and "checkObstructions = false" in capture
    assert nodes.count("withWindows {") == 1 and "matchesTargetNode(" in nodes and "verifyReadWindow(expected)" in nodes
    assert "prefix.firstOrNull { it.isActive }" in query.split("fun activeWindow(", 1)[1].split("fun validateActionWindow(", 1)[0]
    assert "activeWindow(recheck" not in query and query.count("captureNodeTree(") == 1
    assert "readFaultTarget" not in query and "selectFaultTarget" not in query
    budget = code_without_comments((root / "accessibility/query/ReadBudget.kt").read_text(encoding="utf-8"))
    assert "faultNodes" not in budget and "faultScreenshot" not in budget
    assert "QueryOperation.ACTION_WINDOW, QueryOperation.EDITOR -> action" in budget and "else -> observation" in budget
    assert "screenshot.compareAndSet(false, true)" in budget
    reader = code_without_comments((root / "accessibility/screenshot/ScreenshotCapture.kt").read_text(encoding="utf-8"))
    assert "validateBefore" not in reader and reader.count("validate()") == 2
    assert "service.takeScreenshotOfWindow" in reader and "service.takeScreenshot(" in reader
    assert "readFaultScreenshot" not in api and "AccessibilityFaultContext" not in api
""")
    boundary = "tools/architecture/test_module_boundaries.py"
    replace_span(root, boundary, '        fault = api.split("fun AccessibilityClient.readFaultScreenshot(", 1)[1]',
                 '        host = (root / "app/src/main/java/com/freedom/FreedomApplication.kt")',
                 """        self.assertNotIn("readFaultScreenshot", api)
        self.assertNotIn("readFaultNodes", api)
        self.assertNotIn("AccessibilityFaultContext", api)
        self.assertNotIn("CapturePurpose", api)
        self.assertNotIn("selectFaultTarget", query)
        self.assertNotIn("readFaultTarget", query)
        self.assertIn("prefix.firstOrNull { it.isActive }",
                      query.split("    fun activeWindow(", 1)[1].split("    fun validateActionWindow(", 1)[0])
        self.assertNotIn("activeWindow(recheck", query)
        self.assertEqual(1, capture.count("captureScreenshot("))
        nodes = query.split("    fun nodeSnapshot(", 1)[1].split("    fun accessEditor(", 1)[0]
        self.assertIn("verifyReadWindow(expected)", nodes)
        self.assertIn("matchesTargetNode(", nodes)
        self.assertEqual(1, query.count("captureNodeTree("))
        budget = (root / "accessibility/query/ReadBudget.kt").read_text(encoding="utf-8")
        self.assertNotIn("faultScreenshot", budget)
        self.assertNotIn("faultNodes", budget)
        self.assertIn("screenshot.compareAndSet(false, true)", budget)
""")
    # The retained physical gate must still require actual pre/post verification
    # and the sole stationary release and receipt path.
    print("First batch gates preserve normal target proof and physical receipt/drain", flush=True)



def retire_storage_reporting(root):
    # Conversation history and durable send ownership remain business state.
    data = "conversation/api/ConversationData.kt"
    edit(root, data, "    private val clock: () -> Long,\n    private val observation: ((DataFact) -> Unit)? = null",
         "    private val clock: () -> Long")
    edit(root, data, "private constructor(context: Context, observation: ((DataFact) -> Unit)?)", "private constructor(context: Context)")
    edit(root, data, "System::currentTimeMillis, observation)", "System::currentTimeMillis)")
    edit(root, data, "fun forProcess(context: Context, observation: ((DataFact) -> Unit)? = null)", "fun forProcess(context: Context)")
    edit(root, data, "ConversationData(context, observation).also", "ConversationData(context).also")
    replace_span(root, data, "    private fun fact(", "    private fun fail(")
    strip_lines(root, data, lambda l: l.strip().startswith(("fact(", "if (status == TaskState.COMPLETED) fact(")))
    edit(root, data, "private fun persist(next: State, taskId: String? = null)", "private fun persist(next: State)")
    for old, new in (
        ("persist(s.copy(visits = s.visits + visit), visit.taskId)", "persist(s.copy(visits = s.visits + visit))"),
        ("persist(s.copy(visits = s.visits.map { if (it === old) next else it }), visit.taskId)", "persist(s.copy(visits = s.visits.map { if (it === old) next else it }))"),
        ("persist(s.copy(visits = s.visits.filterNot { it === old }), visit.taskId)", "persist(s.copy(visits = s.visits.filterNot { it === old }))"),
        ("), completedVisit?.taskId)", "))"),
        ("), visit.taskId\n", ")\n"),
        ("persist(s.copy(tasks = s.tasks + task), request.taskId);", "persist(s.copy(tasks = s.tasks + task));"),
        ("persist(s.copy(tasks = s.tasks.map { if (it === old) next else it }), next.request.taskId)", "persist(s.copy(tasks = s.tasks.map { if (it === old) next else it }))"),
    ):
        edit(root, data, old, new)
    models = root / "conversation/api/ConversationModels.kt"
    source = models.read_text(encoding="utf-8")
    anchor = "enum class DataFactKind {"
    assert source.count(anchor) == 1 and source.rstrip().endswith("val faultConfirmed: Boolean get() = kind == DataFactKind.STORAGE_FAILED\n}")
    models.write_text(source[:source.index(anchor)].rstrip() + "\n", encoding="utf-8")
    app = "app/src/main/java/com/freedom/FreedomApplication.kt"
    edit(root, app, "import com.freedom.conversation.api.DataFact\n", "")
    gate = "tools/architecture/verify.py"
    edit(root, gate, ', "DataFactKind", "DataFact"', "")

    # Preserve storage tests using actual persistent state/writes rather than
    # the now-absent diagnostic publisher. No production test hook is added.
    test = "conversation/test/ConversationDataTest.kt"
    edit(root, test, "    private class Fixture(private val reportFacts: Boolean = true) {", "    private class Fixture {")
    edit(root, test, "        val facts = mutableListOf<DataFact>()\n"
         "        fun restart() = ConversationData(disk, { time }, if (reportFacts) ({ fact -> facts += fact }) else null)",
         "        fun restart() = ConversationData(disk, { time })")
    edit(root, test, "        var failAfterSave = false\n", "        var failAfterSave = false\n        var successfulWrites = 0\n")
    edit(root, test, "            encoded = ConversationCodec.encode(state)\n", "            encoded = ConversationCodec.encode(state)\n            successfulWrites++\n")
    replace_span(root, test, "    @Test fun storageFactsUseActualTaskAndDispatchIdentityWithoutCallerScope(",
                 "    @Test fun visitIntentSurvivesRestartBindsOnceAndClearsWithoutDeletingMessageState(",
                 """    @Test fun storageTransitionsRetainTaskAndDispatchIdentityWithoutReporter() {
        val f = Fixture()
        val task = f.prepared("scoped-task")
        val ticket = f.data.reserveDispatch(f.scope, task.request.taskId, task.claimId!!, 0, "回复", "dispatch-one")
        assertEquals("scoped-task", ticket.taskId)
        assertEquals("dispatch-one", ticket.dispatchId)
        assertEquals(ticket.dispatchId, f.restart().unresolvedDispatch(f.scope, ticket.taskId)?.dispatchId)
        assertEquals(TaskState.COMPLETED, f.data.confirm(ticket, f.receipt()).state)
        assertEquals(TaskState.COMPLETED, f.restart().task(f.scope, ticket.taskId)?.state)
        val persisted = checkNotNull(f.disk.encoded).copyOf()
        f.disk.failSave = true
        fails(DataError.STORAGE_FAILED) { f.claim("failed-task") }
        assertArrayEquals(persisted, checkNotNull(f.disk.encoded))
        f.disk.failSave = false
        assertNull(f.restart().task(f.scope, "failed-task"))
        val independent = f.claim("independent-task")
        assertEquals("independent-task", independent.request.taskId)
        assertNull(f.data.unresolvedDispatch(f.scope, independent.request.taskId))
        assertEquals(TaskState.COMPLETED, f.data.task(f.scope, ticket.taskId)?.state)
    }

""")
    edit(root, test, '        assertEquals(TaskState.COMPLETED, f.data.confirm(ticket, receipt).state)\n'
         '        assertEquals(TaskState.COMPLETED, f.data.confirm(ticket, receipt).state)\n'
         '        assertEquals(1, f.facts.count { it.kind == DataFactKind.SEND_CONFIRMED })',
         '        assertEquals(TaskState.COMPLETED, f.data.confirm(ticket, receipt).state)\n'
         '        val confirmedWrites = f.disk.successfulWrites\n'
         '        assertEquals(TaskState.COMPLETED, f.data.confirm(ticket, receipt).state)\n'
         '        assertEquals(confirmedWrites, f.disk.successfulWrites)')
    edit(root, test, '        assertEquals(hashText("task"), f.facts.single { it.kind == DataFactKind.DRAFT_PREPARED }.taskDigest)\n',
         '        assertEquals("task", prepared.request.taskId)\n        val preparedWrites = f.disk.successfulWrites\n')
    edit(root, test, '        assertEquals(draft, f.data.prepare(f.scope, "task", claim, draft, baseline, projection).segments.map { it.originalText })\n'
         '        assertEquals(1, f.facts.count { it.kind == DataFactKind.DRAFT_PREPARED })',
         '        assertEquals(draft, f.data.prepare(f.scope, "task", claim, draft, baseline, projection).segments.map { it.originalText })\n'
         '        assertEquals(preparedWrites, f.disk.successfulWrites)')
    edit(root, test, '        assertEquals(incoming.stableMessageId, same.rows.single().stableMessageId)\n'
         '        assertEquals(1, f.facts.count { it.kind == DataFactKind.OBSERVATION_SAVED })',
         '        assertEquals(incoming.stableMessageId, same.rows.single().stableMessageId)\n'
         '        assertEquals(preparedWrites, f.disk.successfulWrites)')
    edit(root, test, '        assertEquals(same.context.map { it.stableMessageId }, shifted.context.map { it.stableMessageId })\n'
         '        assertEquals(1, f.facts.count { it.kind == DataFactKind.OBSERVATION_SAVED })',
         '        assertEquals(same.context.map { it.stableMessageId }, shifted.context.map { it.stableMessageId })\n'
         '        assertEquals(preparedWrites, f.disk.successfulWrites)')
    edit(root, test, '        val repeated = MessageEvidence("batch-2", 0, "visual", hashText(raw), null, Direction.INCOMING,',
         '        val savedWrites = f.disk.successfulWrites\n        val repeated = MessageEvidence("batch-2", 0, "visual", hashText(raw), null, Direction.INCOMING,')
    edit(root, test, '        assertEquals(1, f.facts.count { it.kind == DataFactKind.OBSERVATION_SAVED })',
         '        assertEquals(savedWrites, f.disk.successfulWrites)')
    # Other removed assertions only counted emitted events. The adjacent direct
    # state, seed, rejection, and durable completion assertions remain.
    strip_lines(root, test, lambda l: "f.facts." in l)
    edit(root, test, '        assertEquals(draft, resumed.task.segments.map { it.originalText })',
         '        assertEquals(draft, resumed.task.segments.map { it.originalText })\n'
         '        assertEquals(prepared.segments.map { it.inputSeed }, resumed.task.segments.map { it.inputSeed })\n'
         '        assertTrue(resumed.task.segments.all { it.state == SegmentState.PREPARED })')

    transaction = "transactions/test/MessageTransactionTest.kt"
    edit(root, transaction, "        var disk = stateType.getDeclaredConstructor().newInstance()\n",
         """        var disk = stateType.getDeclaredConstructor().newInstance()
        val tasksField = stateType.getDeclaredField("tasks").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        fun tasks(state: Any): List<ReplyTask> = tasksField.get(state) as List<ReplyTask>
        var savedClaimCount = 0
        var savedDraftCount = 0
        var savedConfirmationCount = 0
""")
    edit(root, transaction, '                "save" -> { disk = checkNotNull(args[0]); null }',
         """                "save" -> {
                    val next = checkNotNull(args[0])
                    val oldTasks = tasks(disk)
                    for (task in tasks(next)) {
                        val old = oldTasks.singleOrNull {
                            it.request.scope == task.request.scope && it.request.taskId == task.request.taskId
                        }
                        if (task.state == TaskState.EXECUTING && task.claimId != old?.claimId)
                            savedClaimCount++
                        if (old?.segments.isNullOrEmpty() && task.segments.isNotEmpty())
                            savedDraftCount++
                        savedConfirmationCount += task.segments.count { segment ->
                            segment.state == SegmentState.CONFIRMED &&
                                old?.segments?.getOrNull(segment.index)?.state != SegmentState.CONFIRMED
                        }
                    }
                    disk = next
                    null
                }""")
    edit(root, transaction, "        val dataFacts = mutableListOf<DataFact>()\n", "")
    edit(root, transaction, "it.parameterCount == 3 && it.parameterTypes.firstOrNull() == storageType",
         "it.parameterCount == 2 && it.parameterTypes.firstOrNull() == storageType")
    edit(root, transaction, "            val observe: (DataFact) -> Unit = { dataFacts += it }\n"
         "            return constructor.newInstance(storage, clock, observe) as ConversationData",
         "            return constructor.newInstance(storage, clock) as ConversationData")
    p = root / transaction
    source = p.read_text(encoding="utf-8")
    for kind, counter, count in (("TASK_CLAIMED", "savedClaimCount", 2),
                                 ("DRAFT_PREPARED", "savedDraftCount", 3),
                                 ("SEND_CONFIRMED", "savedConfirmationCount", 2)):
        old = "dataFacts.count { it.kind == DataFactKind." + kind + " }"
        assert source.count(old) == count, (kind, source.count(old))
        source = source.replace(old, counter)
    p.write_text(source, encoding="utf-8")
    ledger = root / "docs/audits/TEST-OWNERSHIP-LEDGER.json"
    records = json.loads(ledger.read_text(encoding="utf-8"))
    entry = next(e for e in records["gradle"] if e["path"] == test)
    old = "storageFactsUseActualTaskAndDispatchIdentityWithoutCallerScope"
    assert entry["cases"].count(old) == 1
    entry["cases"] = ["storageTransitionsRetainTaskAndDispatchIdentityWithoutReporter" if c == old else c for c in entry["cases"]]
    ledger.write_text(json.dumps(records, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("Second batch: removed storage fact publisher and retained actual persistence regressions", flush=True)


def retire_ai_archive_payload(root):
    models = "ai/api/AiModels.kt"
    replace_span(root, models, "class AiFact(", "/** Classification owned by the AI operation",
                 """class AiFact(
    val requestDigest: String,
    val code: String,
    val diagnosticScope: String? = null,
    val nature: String = AiFactNature.UNKNOWN,
    val transportStage: Boolean = false,
    val normalProgressEvidence: Boolean = false
)

""")
    ai = "ai/api/AiModelSystem.kt"
    edit(root, ai, "    private val now: () -> Long,\n", "")
    edit(root, ai, "{ Thread.sleep(it) }, System::currentTimeMillis, observation)", "{ Thread.sleep(it) }, observation)")
    edit(root, ai, "observation?.invoke(AiFact(digest(request.requestId), digest(request.taskId), null, 0,",
         "observation?.invoke(AiFact(digest(request.requestId),")
    replace_span(root, ai, "        var cancellationSource: String? = null", '        error("UNREACHABLE")',
                 """        fun validity(): AiError? {
            if (!active()) return AiError.CANCELLED
            val live = try {
                synchronized(lock) { repository.load() }
            } catch (_: Exception) {
                return AiError.CONFIG_STORAGE_FAILED
            }
            if (!ready(live)) return AiError.NOT_CONFIGURED
            if (!live.model.same(snapshot.model) || live.key != snapshot.key || live.revision != snapshot.revision)
                return AiError.CANCELLED
            return null
        }
        val report = observation?.let { sink ->
            val requestDigest = digest(request.requestId)
            val diagnosticScope = runCatching { request.diagnosticScope?.invoke() }.getOrNull()
            fun emit(code: String) {
                runCatching {
                    val transportStage = code in AI_TRANSPORT_STAGES
                    val nature = when {
                        code == AiError.CONFIG_STORAGE_FAILED.name -> AiFactNature.FAULT
                        transportStage || code in AI_NORMAL_FACTS -> AiFactNature.NORMAL
                        code in AI_ANOMALY_FACTS -> AiFactNature.ANOMALY
                        else -> AiFactNature.UNKNOWN
                    }
                    sink(AiFact(requestDigest, code, diagnosticScope, nature,
                        transportStage, code in AI_NORMAL_PROGRESS_EVIDENCE))
                }
            }
            ::emit
        }
        fun fact(code: String) { report?.invoke(code) }
        val payloadFor = AiProtocol.preparePayloads(snapshot.model, snapshot.personalization, safeContext)
        for (attempt in 1..3) {
            validity()?.let {
                fact(it.name)
                return AiResult.Failure(it, attempt - 1)
            }
            val mode = if (attempt == 1) Mode.STRICT_JSON else Mode.SIMPLE_JSON
            val payload = payloadFor(mode)
            fact("ATTEMPT")
            val response = try {
                transport.call(snapshot, payload, { validity() == null }, report)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                fact(AiError.CANCELLED.name)
                return AiResult.Failure(AiError.CANCELLED, attempt)
            } catch (_: Exception) {
                WireResult.Error(AiError.TRANSPORT, true)
            }
            val invalidAfterTransport = validity()
            val metadata = when (response) {
                is WireResult.Body -> response.metadata
                is WireResult.Error -> response.metadata
            }
            if (invalidAfterTransport != null) {
                fact(invalidAfterTransport.name)
                return AiResult.Failure(invalidAfterTransport, attempt)
            }
            when (response) {
                is WireResult.Error -> {
                    fact(response.code.name)
                    if (response.code in setOf(
                            AiError.CANCELLED, AiError.SAFETY_BLOCKED, AiError.INVALID_CONTEXT,
                            AiError.CONFIG_STORAGE_FAILED, AiError.NOT_CONFIGURED
                        )
                    )
                        return AiResult.Failure(response.code, attempt, response.transient, metadata)
                }
                is WireResult.Body -> {
                    val decision = AiProtocol.parseDetailed(response.text, mode).decision
                    if (decision == null) {
                        fact(AiError.INVALID_PROTOCOL.name)
                    } else {
                        if (decision.draft != null && AiProtocol.blockedDraft(decision.draft)) {
                            fact("SAFETY_BLOCKED")
                            return AiResult.Failure(AiError.SAFETY_BLOCKED, attempt, metadata = response.metadata)
                        }
                        fact(decision.action.name)
                        if (decision.action == AiAction.REPLY && !decision.draft.isNullOrBlank())
                            return AiResult.Decision(
                                decision.reason, decision.detail,
                                decision.draft, response.metadata, attempt
                            )
                    }
                }
            }
            if (attempt == 3) {
                validity()?.let {
                    fact(it.name)
                    return AiResult.Failure(it, attempt)
                }
                fact("LOCAL_FALLBACK")
                return AiResult.Decision(
                    "LOCAL_FALLBACK", null, "？？？",
                    AiMetadata(snapshot.model.provider, snapshot.model.model), attempt, localFallback = true
                )
            }
            try {
                delay(2500L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                fact(AiError.CANCELLED.name)
                return AiResult.Failure(AiError.CANCELLED, attempt)
            }
        }
""")
    http = "ai/generation/AiHttp.kt"
    p = root / http
    source = p.read_text(encoding="utf-8")
    old = "observe: ((String, Map<String, String>) -> Unit)?"
    assert source.count(old) == 2
    p.write_text(source.replace(old, "observe: ((String) -> Unit)?"), encoding="utf-8")
    replace_span(root, http, "        val started = if (observe != null) System.nanoTime()", '        stage("HTTP_CALL_STARTED")',
                 '        fun stage(code: String) { runCatching { observe?.invoke(code) } }\n')
    replace_span(root, http, '            if (observe != null) stage("HTTP_RESPONSE_HEADERS_RECEIVED", buildMap {',
                 "            if (status !in 200..299)", '            stage("HTTP_RESPONSE_HEADERS_RECEIVED")\n')
    # Do not alter the actual timeout clock in readBounded, the provider
    # response metadata, request validity, retry policy or network boundary.
    test = "ai/test/AiModelSystemTest.kt"
    edit(root, test, "var onTransport: ((String, Map<String, String>) -> Unit) -> Unit", "var onTransport: ((String) -> Unit) -> Unit")
    edit(root, test, '}, { waits += it; onDelay() }, { 100L }, if (reportFacts)', '}, { waits += it; onDelay() }, if (reportFacts)')
    edit(root, test, '            observe("HTTP_RESPONSE_HEADERS_RECEIVED", mapOf("httpStatus" to "200", "transportElapsedMs" to "12"))',
         '            observe("HTTP_RESPONSE_HEADERS_RECEIVED")')
    edit(root, test, '        assertEquals(3, f.facts.count { it.code == "INVALID_PROTOCOL" &&\n'
         '            it.attributes["invalidReason"] == "JSON_SYNTAX_INVALID" })',
         '        assertEquals(3, f.facts.count { it.code == "INVALID_PROTOCOL" })')
    strip_lines(root, test, lambda l: ".attributes" in l or "assertNull(f.facts.single().provider)" in l)
    edit(root, test, "        val stages = mutableListOf<Pair<String, Map<String, String>>>()", "        val stages = mutableListOf<String>()")
    p = root / test
    source = p.read_text(encoding="utf-8")
    assert source.count("{ code, fields ->\n            stages += code to fields") == 2
    source = source.replace("{ code, fields ->\n            stages += code to fields", "{ code ->\n            stages += code")
    source = source.replace("stages.map { it.first }", "stages")
    source = source.replace('stages.any { it.first == ', 'stages.any { it == ')
    p.write_text(source, encoding="utf-8")
    edit(root, test, '        assertEquals("200", stages[5].second["httpStatus"])\n'
         '        assertEquals("request-123", stages[5].second["providerRequestId"])\n'
         '        assertTrue(stages.all { it.second["transportElapsedMs"]!!.toLong() >= 0L })',
         '        val body = result as WireResult.Body\n'
         '        assertEquals(200, body.metadata.httpStatus)\n'
         '        assertEquals("request-123", body.metadata.providerRequestId)')
    print("Second batch: removed AI archive attributes, task digest, and transport elapsed timing; UI stage and actual result retained", flush=True)


def retire_input_start_and_message_archive_fields(root):
    api = "input/api/TextInput.kt"
    edit(root, api, "    private val onResult: ((String, String, Int, InputResult) -> Unit)? = null,\n"
         "    private val onStarted: ((String, String, Int) -> Unit)? = null",
         "    private val onResult: ((String, String, Int, InputResult) -> Unit)? = null")
    edit(root, api, "onSegmentConfirmed == null && onResult == null && onStarted == null", "onSegmentConfirmed == null && onResult == null")
    edit(root, api, "            onStarted = { onStarted?.invoke(scope, requestId, text.length) },\n", "")
    execution = "input/execution/InputExecution.kt"
    edit(root, execution, "        onStarted: () -> Unit = {},\n", "")
    edit(root, execution, "            runCatching { onStarted() }\n", "")
    test = "input/test/TextInputTest.kt"
    edit(root, test, "        var started = 0\n", "        e.beforeWrite = { assertTrue(e.reads > e.writes.size) }\n")
    edit(root, test, "            onStarted = { assertEquals(0, e.reads); assertTrue(e.writes.isEmpty()); started++ },\n", "")
    edit(root, test, "        assertEquals(1, started)\n", "")
    # Window and recognition-row identity are used only for archive projection.
    # Keep the phase/attempt evidence until the mixed worker tests can be
    # mapped to equivalent direct assertions; do not remove actual receipt proof.
    message = "transactions/message/MessageTransaction.kt"
    edit(root, message, "    val pageVersion: Long? = null,\n    val windowId: Int? = null,\n    val rowIndex: Int? = null",
         "    val pageVersion: Long? = null")
    edit(root, message, "fun report(reason: String, attempt: Int, page: PageSnapshot?, rowIndex: Int?)",
         "fun report(reason: String, attempt: Int, page: PageSnapshot?)")
    edit(root, message, "                        page?.version, page?.window?.windowId, rowIndex))",
         "                        page?.version))")
    p = root / message
    source = p.read_text(encoding="utf-8")
    # Exact call-site transformations only, not message row identities used by parsing.
    for old, new in (
        ('fact?.invoke("FRAME_REUSED", 0, previous.page, null)', 'fact?.invoke("FRAME_REUSED", 0, previous.page)'),
        ('fact?.invoke("FRAME_AUTH_NOT_CURRENT", number, null, null)', 'fact?.invoke("FRAME_AUTH_NOT_CURRENT", number, null)'),
        ('{ row: Int, reason: String -> report(reason, number, current, row) }', '{ _: Int, reason: String -> report(reason, number, current) }'),
        ('fact?.invoke(if (evidence.reused) "FRAME_MESSAGES_REUSED" else "FRAME_MESSAGES_ALIGNED", number, current, null)', 'fact?.invoke(if (evidence.reused) "FRAME_MESSAGES_REUSED" else "FRAME_MESSAGES_ALIGNED", number, current)'),
        ('fact?.invoke("FRAME_READY", number, current, null)', 'fact?.invoke("FRAME_READY", number, current)'),
        ('fact?.invoke(rejection, number, page, null)', 'fact?.invoke(rejection, number, page)'),
    ):
        assert source.count(old) == 1, old
        source = source.replace(old, new)
    p.write_text(source, encoding="utf-8")
    print("Second batch: removed input-start callback and archive-only message window/row payload", flush=True)



def retire_remaining_ocr_archive_payload(root):
    manager = "ocr/src/main/java/com/freedom/ocr/OcrManager.kt"
    edit(root, manager, "import java.time.Instant\n", "")
    edit(root, manager, "    val elapsedMs: Long?,\n", "")
    edit(root, manager, "    val hostFacts: Map<String, String> = emptyMap(),\n", "")
    edit(root, manager, "    receivedRecordsOverride: Int? = null,\n", "")
    replace_span(root, manager, '    val elapsedMs = Regex(', '    val outcome = ocrDiagnosticOutcome(',
                 """    // Only actual bind/unbind outcomes remain relevant to presentation.
    // Do not decode installation metadata or construct archive attribute maps.
    val bindAccepted = if (trustedHostCallback && code == "OCR_BIND_RESULT")
        Regex("(?:^|[; ])accepted=(true|false)(?=$|[; ])").find(message)?.groupValues?.get(1)
    else null
    val unbindSucceeded = if (trustedHostCallback && code == "OCR_BIND_UNBIND")
        Regex("(?:^|[; ])success=(true|false)(?=$|[; ])").find(message)?.groupValues?.get(1)
    else null
""")
    p = root / manager
    source = p.read_text(encoding="utf-8")
    assert source.count('hostFacts["bind_accepted"]') == 3
    assert source.count('hostFacts["unbind_succeeded"]') == 2
    source = source.replace('hostFacts["bind_accepted"]', 'bindAccepted').replace('hostFacts["unbind_succeeded"]', 'unbindSucceeded')
    p.write_text(source, encoding="utf-8")
    edit(root, manager, "        elapsedMs = elapsedMs,\n", "")
    edit(root, manager, "        hostFacts = hostFacts,\n", "")
    replace_span(root, manager, "/** Retain only typed host-produced facts, never raw diagnostic or plugin-provided text. */",
                 "/** Single-use recognition identity.")
    # Remove only observation timing. The recognition/IPC deadlines continue
    # to use the original elapsedRealtime clock and original budget.
    edit(root, manager, "        val receivedAt = if (diagnosticSink == null) null else SystemClock.elapsedRealtime()\n", "")
    edit(root, manager, "                        val binderCallStartedAt = if (diagnosticSink == null) null else SystemClock.elapsedRealtime()\n", "")
    edit(root, manager, 'result = "SUCCESS", elapsedMs = binderCallStartedAt?.let { SystemClock.elapsedRealtime() - it }',
         'result = "SUCCESS"')
    edit(root, manager, "failureKind = kind, elapsedMs = binderCallStartedAt?.let { SystemClock.elapsedRealtime() - it }",
         "failureKind = kind")
    edit(root, manager, "                if (receivedAt != null) {\n                    val requestMs = SystemClock.elapsedRealtime() - receivedAt",
         "                if (diagnosticSink != null) {")
    edit(root, manager, "result = requestOutcome, failureKind = requestFailureKind, elapsedMs = requestMs,",
         "result = requestOutcome, failureKind = requestFailureKind,")
    edit(root, manager, "        elapsedMs: Long? = null,\n", "")
    edit(root, manager, "                failureKind, elapsedMs, origin?.first, level,",
         "                failureKind, origin?.first, level,")
    # Transition's clock and global sequence have no consumer after the pipe
    # retirement. Preserve acceptance, ordering and authoritative current state.
    machine = "ocr/src/main/java/com/freedom/ocr/OcrLifecycleStateMachine.kt"
    edit(root, machine, "    val atElapsedRealtimeMs: Long,\n    val sequence: Long,\n", "")
    edit(root, machine, "    private val nowElapsedRealtimeMs: () -> Long = System::currentTimeMillis,\n", "")
    edit(root, machine, "    private var sequence = 0L\n", "")
    edit(root, machine, "            val currentSequence = ++sequence\n", "")
    edit(root, machine, "                atElapsedRealtimeMs = nowElapsedRealtimeMs(),\n                sequence = currentSequence,\n", "")
    edit(root, machine, "状态只由 OcrManager 持有；时钟和诊断回调可注入，便于 JVM 测试。", "状态只由 OcrManager 持有；状态结果回调可注入，便于 JVM 测试。")
    edit(root, manager, "OcrLifecycleStateMachine(nowElapsedRealtimeMs = SystemClock::elapsedRealtime)", "OcrLifecycleStateMachine()")

    test = "ocr/src/test/java/com/freedom/ocr/OcrHostContractTest.kt"
    edit(root, test, "        assertEquals(11L, event.elapsedMs)\n", "")
    edit(root, test, "        var clock = 10L\n", "")
    edit(root, test, "OcrLifecycleStateMachine({ clock++ }, transitions::add)", "OcrLifecycleStateMachine(transitions::add)")
    edit(root, test, "        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), transitions.map { it.sequence })\n"
         "        assertEquals(listOf(10L, 11L, 12L, 13L, 14L), transitions.map { it.atElapsedRealtimeMs })",
         """        assertEquals(listOf(OcrLifecycleState.DISCOVERING, OcrLifecycleState.SERVICE_READY,
            OcrLifecycleState.OCR_RUNNING, OcrLifecycleState.OCR_SUCCESS, OcrLifecycleState.SERVICE_READY),
            transitions.map { it.current })
        assertEquals(listOf(OcrLifecycleState.IDLE) + transitions.dropLast(1).map { it.current },
            transitions.map { it.previous })""")
    edit(root, test, "        var silentClockReads = 0\n        val bindingTimeout = OcrLifecycleStateMachine({ silentClockReads++; 20L })",
         "        val bindingTimeout = OcrLifecycleStateMachine()")
    edit(root, test, "        assertEquals(0, silentClockReads)\n", "")
    edit(root, test, "        assertEquals(1, silentClockReads)\n        assertEquals(6L, resumedReports.single().sequence)\n",
         "        assertEquals(OcrLifecycleState.SERVICE_READY, resumedReports.single().previous)\n"
         "        assertEquals(\"r4\", resumedReports.single().requestId)\n")
    replace_span(root, test, "    @Test\n    fun managementBindFactsRetainOnlyAllowedFields()",
                 "    @Test\n    fun bindingFactsRetainExactInstallationAndRegistrationIdentityWithoutRawText()",
                 """    @Test
    fun managementBindFactsRetainOnlyAllowedFields() {
        val bind = ocrDiagnosticEventFromMessage("OCR_BIND_RESULT attempt=2;accepted=false;message=/private/user", trustedHostCallback = true)
        assertEquals(2, bind.attempt)
        assertEquals("FAILURE", bind.result)
        assertEquals(OcrPluginFailureKind.BIND_REJECTED, bind.failureKind)
        assertFalse(bind.toString().contains("/private/user"))
        assertEquals("SUCCESS", ocrDiagnosticEventFromMessage("OCR_BIND_RESULT accepted=true", trustedHostCallback = true).result)
        assertEquals("FAILURE", ocrDiagnosticEventFromMessage("OCR_BIND_UNBIND success=false", trustedHostCallback = true).result)
        assertEquals("SUCCESS", ocrDiagnosticEventFromMessage("OCR_BIND_UNBIND success=true", trustedHostCallback = true).result)
        assertEquals("INFO", ocrDiagnosticEventFromMessage("OCR_BIND_RESULT accepted=false").result)
        assertEquals("INFO", ocrDiagnosticEventFromMessage("OCR_STAGE accepted=false", trustedHostCallback = true).result)
    }

""")
    # This second case is about the removed archive projection, but preserve
    # its source identity, sanitization and untrusted-callback negative checks.
    p = root / test
    source = p.read_text(encoding="utf-8")
    start = source.index("    @Test\n    fun bindingFactsRetainExactInstallationAndRegistrationIdentityWithoutRawText()")
    end = source.index("\n    }", start) + len("\n    }")
    source = source[:start] + """    @Test
    fun bindingFactsRetainExactInstallationAndRegistrationIdentityWithoutRawText() {
        val source = ocrDiagnosticEventFromMessage(
            "OCR_BIND_ATTEMPT attempt=2;uid=10451;versionCode=987654321;registrationGeneration=29;message=/private/ocr",
            originalRequestId = "ocr-29", trustedHostCallback = true
        )
        assertEquals("ocr-29", source.requestId)
        assertEquals(2, source.attempt)
        assertFalse(source.toString().contains("/private/ocr"))
        assertFalse(source.toString().contains("10451"))
        assertFalse(source.toString().contains("987654321"))
        assertEquals("INFO", ocrDiagnosticEventFromMessage(
            "OCR_BIND_ATTEMPT versionCode=7;registrationGeneration=29").result)
    }""" + source[end:]
    p.write_text(source, encoding="utf-8")
    print("Second batch: OCR archive map, binder/request timing, transition timestamp and sequence retired", flush=True)


def retire_message_frame_payload(root):
    message = "transactions/message/MessageTransaction.kt"
    edit(root, message, "    val diagnosticScope: String,\n    val framePhase: String? = null,\n"
         "    val frameAttempt: Int? = null,\n    val receiptSample: Int? = null,\n    val pageVersion: Long? = null",
         "    val diagnosticScope: String")
    edit(root, message, "        phase: String,\n        unreadCount: Int? = null,", "        unreadCount: Int? = null,")
    edit(root, message, "        receiptSample: Int? = null\n", "        checkingReceipt: Boolean = false\n")
    edit(root, message, "fun report(reason: String, attempt: Int, page: PageSnapshot?)", "fun report(reason: String)")
    edit(root, message, "                        transactionId, diagnosticScope, phase, attempt, receiptSample,\n"
         "                        page?.version))", "                        transactionId, diagnosticScope))")
    p = root / message
    source = p.read_text(encoding="utf-8")
    for old, new in (
        ('fact?.invoke("FRAME_REUSED", 0, previous.page)', 'fact?.invoke("FRAME_REUSED")'),
        ('fact?.invoke("FRAME_AUTH_NOT_CURRENT", number, null)', 'fact?.invoke("FRAME_AUTH_NOT_CURRENT")'),
        ('{ _: Int, reason: String -> report(reason, number, current) }', '{ _: Int, reason: String -> report(reason) }'),
        ('fact?.invoke(if (evidence.reused) "FRAME_MESSAGES_REUSED" else "FRAME_MESSAGES_ALIGNED", number, current)', 'fact?.invoke(if (evidence.reused) "FRAME_MESSAGES_REUSED" else "FRAME_MESSAGES_ALIGNED")'),
        ('fact?.invoke("FRAME_READY", number, current)', 'fact?.invoke("FRAME_READY")'),
        ('fact?.invoke(rejection, number, page)', 'fact?.invoke(rejection)'),
        ('            val number = attempt + 1\n', ''),
        ('            var page: PageSnapshot? = null\n', ''),
        ('                page = current\n', ''),
        ('receiptSample == null', '!checkingReceipt'),
        ('receiptSample != null', 'checkingReceipt'),
        ('                val initial = frame(auth, taskId,\n                    if (existing?.state == TaskState.FAILED) "DRAFT_RECOVERY" else "INITIAL",\n                    unread, preview, replyRequested = generated != null)',
         '                val initial = frame(auth, taskId, unread, preview, replyRequested = generated != null)'),
        ('frame(auth, taskId, "BEFORE_INPUT", previous = expected)', 'frame(auth, taskId, previous = expected)'),
        ('frame(auth, taskId, "BEFORE_SEND", previous = before)', 'frame(auth, taskId, previous = before)'),
        ('verifySend(auth, ticket, "AFTER_SEND")', 'verifySend(auth, ticket)'),
        ('verifySend(auth, ticket, "UNKNOWN_SEND_RECOVERY")', 'verifySend(auth, ticket)'),
        ('        ticket: DispatchTicket,\n        phase: String\n', '        ticket: DispatchTicket\n'),
        ('frame(auth, ticket.taskId, phase, receiptSample = attempt + 1)', 'frame(auth, ticket.taskId, checkingReceipt = true)'),
    ):
        assert source.count(old) == 1, (message, old, source.count(old))
        source = source.replace(old, new)
    p.write_text(source, encoding="utf-8")
    # The private frame test still exercises the real bounded reads and target
    # proof. The production test no longer needs an archive phase or attempt.
    test = "transactions/test/MessageTransactionTest.kt"
    edit(root, test, 'it.name == "frame" && it.parameterCount == 8', 'it.name == "frame" && it.parameterCount == 7')
    edit(root, test, 'fun beforeInput() = frame.invoke(transaction, auth, "task", "BEFORE_INPUT",\n'
         '                null, null, false, null, null)',
         'fun beforeInput() = frame.invoke(transaction, auth, "task",\n'
         '                null, null, false, null, false)')
    edit(root, test, "            var frameTesting = false\n", "            var frameTesting = false\n            val provedVersions = mutableListOf<Long>()\n")
    edit(root, test, '                    check(frameTesting) { "generation must not read a page" }\n',
         '                    check(frameTesting) { "generation must not read a page" }\n                    provedVersions += page.version\n')
    edit(root, test, '            assertEquals(listOf(null, 10001L, 10002L), facts.map { it.pageVersion })',
         '            assertEquals(listOf(10001L, 10002L), provedVersions)')
    edit(root, test, '            assertTrue(facts.all { it.outcome == null && it.framePhase == "BEFORE_INPUT" &&',
         '            assertTrue(facts.all { it.outcome == null &&')
    # Same three failed attempts, same stale-page gate, same immediate revocation.
    strip_lines(root, test, lambda l: "facts.map { it.frameAttempt }" in l)
    # Actual data-owner reuse and independently sampled page versions replace
    # archive phase/sample assertions in the end-to-end worker tests.
    edit(root, test, "            var revisionDuringReuse = false\n",
         """            var revisionDuringReuse = false
            var preWriteReuse = 0
            var preWriteNewAlignment = 0
            var frameVersion: Long? = null
            val receiptVersions = mutableListOf<Long>()
            var recoveryFrameReady = false
""")
    edit(root, test, "            val actions = object : PublicRuntime by runtime {\n",
         """            val actions = object : PublicRuntime by runtime {
                override fun refreshPage(): AccessibilityReadResult<PageSnapshot> =
                    runtime.refreshPage().also { result ->
                        frameVersion = when (result) {
                            is AccessibilityReadResult.Success -> result.value.version
                            is AccessibilityReadResult.Partial -> result.value.version
                            else -> null
                        }
                    }
""")
    edit(root, test, "                        if (preparedThisInvocation && !revisionDuringReuse && result?.reused == true) {",
         """                        if (preparedThisInvocation && writes.isEmpty() && sends == 0 && result != null) {
                            if (result.reused) preWriteReuse++ else preWriteNewAlignment++
                        }
                        if (resumeOnly && sends == 0 && result != null) recoveryFrameReady = true
                        if (sends > 0 && result != null &&
                            evidence.any { it.direction == Direction.OUTGOING && it.rawText == "回" })
                            frameVersion?.let { receiptVersions += it }
                        if (preparedThisInvocation && !revisionDuringReuse && result?.reused == true) {""")
    edit(root, test, "                            revisionDuringReuse = true\n                            source.display(chat(!deferGenerated, decorated = true))",
         "                            revisionDuringReuse = true\n                            assertTrue(writes.isEmpty())\n"
         "                            assertEquals(0, sends)\n                            source.display(chat(!deferGenerated, decorated = true))")
    edit(root, test, '                    val preWrite = facts.filter { it.framePhase in setOf("BEFORE_INPUT", "BEFORE_SEND") }\n'
         '                    assertTrue(preWrite.any { it.reason == "FRAME_STALE_AFTER_ALIGN" })\n'
         '                    assertTrue(preWrite.count { it.reason == "FRAME_MESSAGES_REUSED" } >= 2)\n'
         '                    assertEquals(0, preWrite.count { it.reason == "FRAME_MESSAGES_ALIGNED" })\n'
         '                    assertTrue(facts.any { it.framePhase == "AFTER_SEND" && it.receiptSample == 2 && it.reason == "FRAME_READY" })',
         '                    assertTrue(revisionDuringReuse)\n'
         '                    assertTrue(preWriteReuse >= 2)\n'
         '                    assertEquals(0, preWriteNewAlignment)\n'
         '                    assertTrue(receiptVersions.distinct().size >= 2)')
    edit(root, test, '                assertTrue(facts.any { it.framePhase == "BEFORE_INPUT" && it.reason == "FRAME_STALE_AFTER_ALIGN" })\n'
         '                assertEquals(0, facts.count { it.framePhase == "BEFORE_INPUT" && it.reason == "FRAME_MESSAGES_ALIGNED" })',
         '                assertTrue(revisionDuringReuse)\n'
         '                assertTrue(preWriteReuse > 0)\n'
         '                assertEquals(0, preWriteNewAlignment)')
    edit(root, test, '            assertTrue(facts.any { it.framePhase == "DRAFT_RECOVERY" && it.reason == "FRAME_READY" })\n'
         '            assertTrue(facts.any { it.framePhase == "AFTER_SEND" && it.receiptSample == 2 && it.reason == "FRAME_READY" })',
         '            assertTrue(recoveryFrameReady)\n            assertTrue(receiptVersions.distinct().size >= 2)')
    print("Second batch: message phase, attempt, sample number and archive page identity retired; real receipt flag and two-version verification retained", flush=True)


def verify_remaining_second_batch_residue(root):
    checks = {
        "ocr/": r"\b(?:ocrHostDiagnosticFacts|hostFacts|binderCallStartedAt|receivedRecordsOverride|atElapsedRealtimeMs|silentClockReads)\b",
        "transactions/": r"\b(?:framePhase|frameAttempt|receiptSample)\b",
    }
    residues = []
    for name in sorted(verify.tracked_paths(root)):
        p = root / name
        if not p.is_file() or p.suffix != ".kt":
            continue
        for prefix, pattern in checks.items():
            if name.startswith(prefix):
                for number, line in enumerate(p.read_text(encoding="utf-8").splitlines(), 1):
                    if re.search(pattern, line):
                        residues.append(f"{name}:{number}: {line.strip()}")
    for entry in residues:
        print("Second batch remaining archive residue:", entry, flush=True)
    assert not residues, f"Second batch remaining archive residue count: {len(residues)}"
    print("Second batch remaining archive fields reverse scan PASS", flush=True)



def retire_unconsumed_accessibility_facts(root):
    """Only CONNECTED/DISCONNECTED have a retained presentation consumer."""
    api = "accessibility/api/AccessibilityTypes.kt"
    replace_span(root, api, "/** Platform-only diagnostic metadata.",
                 "/** Obtain the single platform contract",
                 """// Platform connection notifications for the retained presentation consumer.
enum class AccessibilityDiagnosticKind { CONNECTED, DISCONNECTED }

data class AccessibilityDiagnostic(val kind: AccessibilityDiagnosticKind)

""")
    edit(root, api, "    /** The process host installs the existing nonblocking observation submission adapter once. */",
         "    /** The process host installs the connection notification consumer. */")
    diagnostic = "accessibility/service/AccessibilityDiagnostics.kt"
    replace_span(root, diagnostic, "    fun captureRejected(", "    fun emit(")
    strip_lines(root, diagnostic, lambda l: l.startswith("import com.freedom.accessibility.api.") and
                l.strip() != "import com.freedom.accessibility.api.AccessibilityDiagnostic")
    edit(root, diagnostic, "/** Optional host adapter, not a log store or a second observation pipeline. */",
         "/** Optional connection-notification consumer. */")
    edit(root, diagnostic, "// Observation failure must not alter platform operation or query results.",
         "// Presentation callback failure must not alter the platform lifecycle.")
    service = "accessibility/service/FreedomAccessibilityService.kt"
    edit(root, service, "\n                report(AccessibilityDiagnosticKind.CONFIGURATION_FAILED, ReadRejection.PLATFORM_ERROR)\n", "\n")
    edit(root, service,
         "                if (connection.configured(this, scope.connectionGeneration, scope.configurationGeneration, since))\n"
         "                    report(AccessibilityDiagnosticKind.CONFIGURATION_APPLIED, stats = dispatcher::stats)",
         "                connection.configured(this, scope.connectionGeneration, scope.configurationGeneration, since)")
    edit(root, service, "\n            report(AccessibilityDiagnosticKind.CONFIGURATION_FAILED, ReadRejection.PLATFORM_ERROR)\n", "\n")
    edit(root, service,
         "        dispatcher.dispatch(normalized) { connection.isCurrent(scope, authorization(this)) }?.let {\n"
         "            report(AccessibilityDiagnosticKind.EVENT_OVERFLOW, stats = { it })\n        }",
         "        dispatcher.dispatch(normalized) { connection.isCurrent(scope, authorization(this)) }")
    edit(root, service, "        if (connection.snapshot().owner === this) report(AccessibilityDiagnosticKind.INTERRUPTED)\n", "")
    edit(root, service, "        val ending = connection.snapshot()\n", "")
    edit(root, service, "            val stats = dispatcher.stats()\n            dispatcher.close()",
         "            dispatcher.close()")
    edit(root, service,
         """            diagnostics.emit {
                AccessibilityDiagnostic(
                    AccessibilityDiagnosticKind.DISCONNECTED,
                    ending.connectionGeneration, ending.configurationGeneration, eventStats = stats
                )
            }""",
         "            report(AccessibilityDiagnosticKind.DISCONNECTED)")
    replace_span(root, service, "    private fun report(", "    private class Client(",
                 """    private fun report(kind: AccessibilityDiagnosticKind) {
        diagnostics.emit { AccessibilityDiagnostic(kind) }
    }

""")
    # The original scope acquisition, admission, deadlines, window identity,
    # revision checks and structured result are still in readCurrent.
    p = root / service
    source = p.read_text(encoding="utf-8")
    start = source.index("            val scope = connection.snapshot()", source.index("        private fun <T> read("))
    end = source.index("        private fun <T> readCurrent(", start)
    assert "AccessibilityDiagnosticKind.QUERY_REJECTED" in source[start:end]
    assert "AccessibilityDiagnosticKind.QUERY_PARTIAL" in source[start:end]
    source = source[:start] + """            return readCurrent(connection.snapshot(), topologyOnly, screenshotRequest, queryOperation, block)
        }

""" + source[end:]
    source = source.replace("            fun rejected(result: AccessibilityReadResult.Rejected) =\n"
                            "                diagnostics.captureRejected(start, expected.windowId, result)\n", "")
    assert "diagnostics.captureRejected" not in source
    old = "return rejected(AccessibilityReadResult.Rejected(ReadRejection.STALE, captureStage = CaptureStage.READ_ADMISSION))"
    assert source.count(old) == 1
    source = source.replace(old, "return AccessibilityReadResult.Rejected(ReadRejection.STALE, captureStage = CaptureStage.READ_ADMISSION)")
    old = """            return rejected(if (result is AccessibilityReadResult.Rejected)
                if (result.captureStage != null) result else result.copy(captureStage = CaptureStage.READ_ADMISSION)
            else AccessibilityReadResult.Rejected(ReadRejection.STALE, captureStage = CaptureStage.POST_CAPTURE))"""
    assert source.count(old) == 1
    source = source.replace(old, old.replace("return rejected(if", "return if").removesuffix(")"))
    p.write_text(source, encoding="utf-8")

    # The two retired test cases assert only archive submissions, not the
    # real platform result or traversal. Keep the lifecycle callback test.
    test = "accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityDiagnosticsTest.kt"
    edit(root, test,
         "    private fun fact(kind: AccessibilityDiagnosticKind, reason: ReadRejection? = null) =\n"
         "        AccessibilityDiagnostic(kind, 2L, 3L, reason)",
         "    private fun fact(kind: AccessibilityDiagnosticKind) = AccessibilityDiagnostic(kind)")
    p = root / test
    source = p.read_text(encoding="utf-8")
    start = source.index("    @Test fun screenshotRejectionKeepsPurposeStageCodeAndTargetWithoutDeclaringIncident(")
    assert "    @Test fun repeatedReadFailuresAndPartialResultsKeepEveryAuthoritativeFact(" in source[start:]
    source = source[:start].rstrip() + "\n}\n"
    # The existing callback isolation assertion remains, plus disconnect.
    source = source.replace("        assertEquals(listOf(connected), recorded)",
        """        assertEquals(listOf(connected), recorded)
        val disconnected = fact(AccessibilityDiagnosticKind.DISCONNECTED)
        diagnostics.emit { disconnected }
        assertEquals(listOf(connected, disconnected), recorded)""")
    p.write_text(source, encoding="utf-8")
    ledger = root / "docs/audits/TEST-OWNERSHIP-LEDGER.json"
    records = json.loads(ledger.read_text(encoding="utf-8"))
    entry = next(e for e in records["gradle"] if e["path"] == test)
    removed = {"screenshotRejectionKeepsPurposeStageCodeAndTargetWithoutDeclaringIncident",
               "repeatedReadFailuresAndPartialResultsKeepEveryAuthoritativeFact"}
    assert removed <= set(entry["cases"])
    entry["cases"] = [c for c in entry["cases"] if c not in removed]
    ledger.write_text(json.dumps(records, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    assert "CaptureStage.PLATFORM_CALLBACK" in (root / "runtime/test/RuntimePageObservationTest.kt").read_text(encoding="utf-8")
    assert "screenshotErrorCode" in (root / "runtime/test/RuntimePageObservationTest.kt").read_text(encoding="utf-8")
    forbidden = re.compile(r"AccessibilityDiagnosticKind\.(?:CONFIGURATION_APPLIED|CONFIGURATION_FAILED|INTERRUPTED|EVENT_OVERFLOW|QUERY_REJECTED|QUERY_PARTIAL|SCREENSHOT_REJECTED)\b|diagnostics\.captureRejected\b")
    for name in sorted(verify.tracked_paths(root)):
        p = root / name
        if p.is_file() and p.suffix == ".kt":
            assert not forbidden.search(p.read_text(encoding="utf-8")), f"Unused accessibility report remains: {name}"
    print("Third batch: only consumed accessibility connection facts retained; actual structured read results preserved", flush=True)


def preserve_host_ui_scope_protection(root):
    # The old mixed host test checked parseRoundScope in addition to archive
    # mapping. The retained UI uses parseFloatingScope. Test that actual
    # parser, not a duplicate, in the existing floating contract file.
    test = "app/src/test/java/com/freedom/ui/floating/FloatingWindowContractTest.kt"
    edit(root, test, "class FloatingWindowContractTest {\n",
         """class FloatingWindowContractTest {
    @Test fun producerScopeRejectsConflictingGenerationAndTransactionWithoutArchive() {
        val parser = Class.forName("com.freedom.FreedomApplicationKt").declaredMethods.single {
            it.name == "parseFloatingScope" && it.parameterCount == 3
        }.apply { isAccessible = true }
        val root = "a".repeat(64)
        val leaf = "b".repeat(64)
        val token = "private-messages/7/$root/$leaf"
        fun parse(value: String, generation: Long?, transaction: String?) =
            parser.invoke(null, value, generation, transaction) as FloatingFactScope?
        assertEquals(FloatingFactScope(7L, root, leaf), parse(token, 7L, leaf))
        assertEquals(null, parse(token, 8L, null))
        assertEquals(null, parse(token, 7L, "c".repeat(64)))
        assertEquals(null, parse("private-messages/7/$root/not-a-digest", null, null))
        assertEquals(null, parse("private-messages/7/invalid/$leaf", null, null))
        assertEquals(FloatingFactScope(7L, root, leaf), parse("private-messages/7/$root", 7L, leaf))
    }

""")
    ledger = root / "docs/audits/TEST-OWNERSHIP-LEDGER.json"
    records = json.loads(ledger.read_text(encoding="utf-8"))
    entry = next(e for e in records["gradle"] if e["path"] == test)
    case = "producerScopeRejectsConflictingGenerationAndTransactionWithoutArchive"
    assert case not in entry["cases"]
    entry["cases"].insert(0, case)
    ledger.write_text(json.dumps(records, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("Third batch: preserved mixed host source-scope protection through the retained actual UI parser", flush=True)



def retire_runtime_gesture_projection(root):
    # The real gesture command, safety intent, callback and receipt are not
    # retired. Only the archive projection in the common fact is removed.
    types = "runtime/api/RuntimeTypes.kt"
    replace_span(root, types,
                 "    /** Requested intent, not a claim about the actual generated trajectory. */",
                 "    val gestureStatus:")
    edit(root, types, "    val gestureReason: String? = null,\n"
         "    val generatedGestureStart: Pair<Float, Float>? = null,\n"
         "    val generatedGestureEnd: Pair<Float, Float>? = null,\n", "")
    runtime = "runtime/control/PublicRuntimeImpl.kt"
    edit(root, runtime, "        gestureRequest: GestureIntentRequest? = null,\n", "")
    replace_span(root, runtime, "            val intent = gestureRequest?.intent", "            sink(\n                RuntimeFact(")
    replace_span(root, runtime, "                    gestureKind = when (intent) {", "                    gestureStatus = gestureResult?.status,")
    replace_span(root, runtime, "                    gestureReason = gestureResult?.reason?.takeIf", "                    queryStage = queryStage, pageReadBoundary = pageReadBoundary")
    edit(root, runtime, "waitLimitMs = waitLimitMs, gestureRequest = action.request, gestureResult = gestureResult",
         "waitLimitMs = waitLimitMs, gestureResult = gestureResult")
    edit(root, runtime, "actionId = request.id, gestureRequest = request", "actionId = request.id")
    test = "runtime/test/RuntimeAuthorizationTest.kt"
    # Check exactly what the real execution port receives, not the removed
    # copy of the requested intent. Keep authority and action order assertions.
    p = root / test
    source = p.read_text(encoding="utf-8")
    case = "    @Test fun onlyCurrentAuthorizationMaySubmitAndPendingActionBlocksHandoff()"
    start = source.index(case)
    end = source.index("\n    @Test fun ", start + len(case))
    body = source[start:end]
    old = "        var listener: GestureListener? = null\n"
    assert body.count(old) == 1
    body = body.replace(old, old + "        val submittedRequests = CopyOnWriteArrayList<GestureIntentRequest>()\n")
    old = "                listener = callback\n"
    assert body.count(old) == 1
    body = body.replace(old, old + "                submittedRequests += request\n")
    old = """            for (fact in listOf(submitted, dispatched, receipt)) {
                assertEquals("TAP", fact.gestureKind)
                assertEquals(ScreenBounds(10, 10, 30, 30), fact.gestureBounds)
                assertEquals(100L, fact.gestureDurationMs)
            }"""
    assert body.count(old) == 1
    body = body.replace(old, """            assertEquals(listOf(request.id, unknownRequest.id), submittedRequests.map { it.id })
            assertEquals(request.intent, submittedRequests.first().intent)
            assertEquals(unknownRequest.intent, submittedRequests.last().intent)""")
    for old, new in (
        ("            assertNull(submitted.generatedGestureStart)\n", ""),
        ("            assertNull(dispatched.generatedGestureEnd)\n", ""),
        ("            assertEquals(17.5f to 18f, receipt.generatedGestureStart)", "            assertEquals(17.5f to 18f, child.receipts.single().result.generatedStart)"),
        ("            assertEquals(19f to 18.25f, receipt.generatedGestureEnd)", "            assertEquals(19f to 18.25f, child.receipts.single().result.generatedEnd)"),
        ('            assertEquals("platform_callback_timeout", unknownReceipt.gestureReason)', '            assertEquals("platform_callback_timeout", unknownReceipt.reason)'),
    ):
        assert body.count(old) == 1, (old, body.count(old))
        body = body.replace(old, new)
    p.write_text(source[:start] + body + source[end:], encoding="utf-8")
    forbidden = re.compile(r"\b(?:gestureKind|gestureDirection|gestureBounds|gestureDurationMs|gestureReason|generatedGestureStart|generatedGestureEnd|gestureRequest)\b")
    residues = []
    for name in sorted(verify.tracked_paths(root)):
        f = root / name
        if not f.is_file() or f.suffix != ".kt":
            continue
        # A real business request may legitimately have this local variable
        # name. Restrict the removed parameter to its former runtime owner.
        for number, line in enumerate(f.read_text(encoding="utf-8").splitlines(), 1):
            for match in forbidden.finditer(line):
                if match.group(0) == "gestureRequest" and name != runtime:
                    continue
                residues.append(f"{name}:{number}: {match.group(0)}")
    for residue in residues:
        print("Runtime archive gesture residue:", residue, flush=True)
    assert not residues, f"Runtime archive gesture projection residual references: {len(residues)}"
    print("Third batch: archive gesture projection retired; actual request and child receipt checked", flush=True)






def retire_redundant_runtime_identity_and_status(root):
    types = "runtime/api/RuntimeTypes.kt"
    edit(root, types, "    val gestureStatus: com.freedom.gesture.api.GestureStatus? = null,\n", "")
    edit(root, types, "    val businessId: String? = null,\n", "")
    runtime = "runtime/control/PublicRuntimeImpl.kt"
    edit(root, runtime, "        gestureResult: GestureResult? = null,\n", "")
    edit(root, runtime, "                    gestureStatus = gestureResult?.status,\n", "")
    edit(root, runtime, "        waitLimitMs = waitLimitMs, gestureResult = gestureResult\n",
         "        waitLimitMs = waitLimitMs\n")
    edit(root, runtime, "                    owner?.businessId ?: lease?.takeIf { it.rootTaskId == taskId }?.businessId,\n", "")
    # Keep the actual operation's result classification in actionFactLocked,
    # and the authority's real businessId on the issued capability.
    test = "runtime/test/RuntimeAuthorizationTest.kt"
    edit(root, test, "            assertNull(submitted.gestureStatus)\n", "")
    edit(root, test, "            assertEquals(GestureStatus.COMPLETED, receipt.gestureStatus)\n", "")
    edit(root, test, "            assertEquals(GestureStatus.UNKNOWN, unknownReceipt.gestureStatus)\n", "")
    edit(root, test,
         """            listener!!.onResult(GestureResult(request.id, GestureStatus.COMPLETED,
                generatedStart = 17.5f to 18f, generatedEnd = 19f to 18.25f))
""",
         """            assertTrue(child.receipts.isEmpty())
            val completedResult = GestureResult(request.id, GestureStatus.COMPLETED,
                generatedStart = 17.5f to 18f, generatedEnd = 19f to 18.25f)
            listener!!.onResult(completedResult)
""")
    edit(root, test, "            assertEquals(GestureStatus.COMPLETED, child.receipts.single().result.status)\n",
         "            assertSame(completedResult, child.receipts.single().result)\n"
         "            assertEquals(GestureStatus.COMPLETED, child.receipts.single().result.status)\n")
    edit(root, test,
         """            listener!!.onResult(GestureResult(unknownRequest.id, GestureStatus.UNKNOWN,
                "platform_callback_timeout", faultConfirmed = true))
""",
         """            val unknownResult = GestureResult(unknownRequest.id, GestureStatus.UNKNOWN,
                "platform_callback_timeout", faultConfirmed = true)
            listener!!.onResult(unknownResult)
""")
    edit(root, test, "            assertEquals(GestureStatus.UNKNOWN, nextChild.receipts.single().result.status)\n",
         "            assertSame(unknownResult, nextChild.receipts.single().result)\n"
         "            assertEquals(GestureStatus.UNKNOWN, nextChild.receipts.single().result.status)\n"
         '            assertEquals("platform_callback_timeout", nextChild.receipts.single().result.reason)\n'
         "            assertTrue(nextChild.receipts.single().result.faultConfirmed)\n")
    edit(root, test, "            assertNull(fault.businessId)\n", "")
    edit(root, test, "                        assertEquals(root.businessId, fault.businessId)\n",
         "                        assertEquals(first.id, root.businessId)\n")
    edit(root, test, "            assertEquals(business.id, end.businessId)\n",
         "            assertEquals(business.id, root.businessId)\n            assertFalse(runtime.isCurrent(root))\n")
    for name in sorted(verify.tracked_paths(root)):
        f = root / name
        if f.is_file() and f.suffix == ".kt":
            assert not re.search(r"\bgestureStatus\b", f.read_text(encoding="utf-8")), name
    assert "gestureResult?.status == GestureStatus.FAILED" in (root / runtime).read_text(encoding="utf-8")
    print("S1: duplicate gesture result status and archive business identity retired; exact actual receipts, fault status and operation owner retained", flush=True)


def strengthen_removed_host_business_contracts(root):
    # These were business portions of the removed mixed host tests, not
    # archive writer behaviour. Use the original component owner and port.
    input_test = "input/test/TextInputTest.kt"
    edit(root, input_test,
         """        val confirmed = mutableListOf<Pair<Int, Int>>()
        val r = input(e).enter("editor", "", "你好朋友",
""",
         """        val confirmed = mutableListOf<Pair<Int, Int>>()
        val waits = mutableListOf<Long>()
        val execution = input(e, 500) { waits += it }
        val r = execution.enter("editor", "", "你好朋友",
""")
    edit(root, input_test,
         """        assertEquals(InputFactNature.NORMAL, r.nature)
    }
    @Test fun invalidDwellDoesNotWriteAndConcurrentEntryIsRejected()""",
         """        assertEquals(InputFactNature.NORMAL, r.nature)
        assertTrue(e.writes.size > 1)
        assertEquals(List(e.writes.size) { 500L }, waits)
        // Same execution owner, a fresh empty editor and no fact callback.
        // A completed run (even when its consumer threw) must release its slot.
        e.content = ""
        e.writes.clear()
        e.reads = 0
        waits.clear()
        val next = execution.enter("editor", "", "你好朋友")
        status(InputStatus.COMPLETE, next)
        assertEquals("你好朋友", e.content)
        assertEquals(e.content.length, next.confirmedUtf16Length)
        assertEquals(e.writes.size, next.attemptedSegments)
        assertEquals(e.writes.size + 1, e.reads)
        assertEquals(List(e.writes.size) { 500L }, waits)
        assertFalse(next.lastWriteUnverified)
    }
    @Test fun invalidDwellDoesNotWriteAndConcurrentEntryIsRejected()""")

    data = "conversation/test/ConversationDataTest.kt"
    edit(root, data,
         """        val task = f.prepared("scoped-task")
        val ticket = f.data.reserveDispatch(f.scope, task.request.taskId, task.claimId!!, 0, "回复", "dispatch-one")
""",
         """        val claimed = f.claim("scoped-task")
        val before = f.disk.successfulWrites
        val task = f.data.prepare(f.scope, claimed.request.taskId, claimed.claimId!!, listOf("回复"))
        assertEquals(TaskState.EXECUTING, task.state)
        assertEquals(listOf("回复"), f.restart().task(f.scope, task.request.taskId)!!.segments.map { it.originalText })
        assertEquals(before + 1, f.disk.successfulWrites)
        val ticket = f.data.reserveDispatch(f.scope, task.request.taskId, task.claimId!!, 0, "回复", "dispatch-one")
        assertEquals(before + 2, f.disk.successfulWrites)
        assertEquals(TaskState.SEND_UNKNOWN, f.restart().task(f.scope, task.request.taskId)?.state)
""")
    edit(root, data,
         """        assertEquals(TaskState.COMPLETED, f.restart().task(f.scope, ticket.taskId)?.state)
        val persisted = checkNotNull(f.disk.encoded).copyOf()
""",
         """        assertEquals(TaskState.COMPLETED, f.restart().task(f.scope, ticket.taskId)?.state)
        assertEquals(before + 3, f.disk.successfulWrites)
        val persisted = checkNotNull(f.disk.encoded).copyOf()
""")
    edit(root, data,
         """        assertArrayEquals(persisted, checkNotNull(f.disk.encoded))
        f.disk.failSave = false
""",
         """        assertArrayEquals(persisted, checkNotNull(f.disk.encoded))
        assertEquals(before + 3, f.disk.successfulWrites)
        f.disk.failSave = false
""")

    ai = "ai/test/AiModelSystemTest.kt"
    # Actual model + actual HTTP protocol, retaining the original synthetic
    # HTTPS transport fixture. No new production port or reflection hook.
    edit(root, ai, "    @Test fun catalogAndPromptPreserveAllSixDimensions() {",
         '''    @Test fun actualHttpGenerationAndCancellationRetainBusinessResultsWithoutArchive() {
        val f = Fixture()
        f.configure()
        for (report in listOf(true, false)) {
            var active = true
            var cancelAtHeaders = false
            var calls = 0
            var disconnects = 0
            val facts = mutableListOf<AiFact>()
            val draft = """{"action":"REPLY","reason":"NORMAL","draft":"挺开心的"}"""
            val response = JSONObject().put("choices", org.json.JSONArray().put(
                JSONObject().put("finish_reason", "stop")
                    .put("message", JSONObject().put("content", draft))))
                .put("usage", JSONObject().put("prompt_tokens", 4).put("completion_tokens", 3)).toString()
            val http = AiHttp { url ->
                calls++
                object : javax.net.ssl.HttpsURLConnection(url) {
                    override fun connect() {}
                    override fun disconnect() { disconnects++ }
                    override fun usingProxy() = false
                    override fun getCipherSuite() = "test"
                    override fun getLocalCertificates(): Array<java.security.cert.Certificate>? = null
                    override fun getServerCertificates(): Array<java.security.cert.Certificate>? = null
                    override fun getOutputStream() = java.io.ByteArrayOutputStream()
                    override fun getResponseCode(): Int {
                        if (cancelAtHeaders) active = false
                        return 200
                    }
                    override fun getHeaderField(name: String?) = if (name == "x-request-id") "request-123" else null
                    override fun getInputStream() = response.byteInputStream()
                }
            }
            val model = AiModelSystem(f.store, http,
                { error("Successful and cancelled requests must not retry") },
                if (report) ({ fact -> facts += fact }) else null)
            val scope = "private-messages/7/" + "a".repeat(64) + "/" + "b".repeat(64)
            fun request(id: String) = AiRequest(id, "task-$id",
                listOf(AiMessage(AiRole.USER, "今天开心吗")), diagnosticScope = { scope }) { active }
            val result = model.generate(request("success")) as AiResult.Decision
            assertEquals("挺开心的", result.draft)
            assertEquals(1, result.attempts)
            assertFalse(result.localFallback)
            assertEquals("request-123", result.metadata.providerRequestId)
            assertEquals(AiUsage(4, 3), result.metadata.usage)
            assertEquals(1, calls)
            assertEquals(1, disconnects)
            if (report) {
                assertEquals(listOf("ATTEMPT", "HTTP_CALL_STARTED", "HTTP_OUTPUT_STREAM_REQUESTED",
                    "HTTP_OUTPUT_STREAM_READY", "HTTP_REQUEST_BODY_WRITTEN", "HTTP_RESPONSE_HEADERS_REQUESTED",
                    "HTTP_RESPONSE_HEADERS_RECEIVED", "HTTP_RESPONSE_BODY_READING", "HTTP_RESPONSE_BODY_READ", "REPLY"),
                    facts.map { it.code })
            } else assertTrue(facts.isEmpty())
            cancelAtHeaders = true
            val cancelled = model.generate(request("cancel")) as AiResult.Failure
            assertEquals(AiError.CANCELLED, cancelled.code)
            assertEquals(1, cancelled.attempts)
            assertEquals(2, calls)
            assertEquals(2, disconnects)
            if (report) {
                val groups = facts.groupBy { it.requestDigest }
                assertEquals(2, groups.size)
                val cancelledFacts = groups.values.single { it.last().code == "CANCELLED" }
                assertTrue(cancelledFacts.any { it.code == "HTTP_RESPONSE_HEADERS_RECEIVED" })
                assertFalse(cancelledFacts.any { it.code == "REPLY" || it.code == "HTTP_RESPONSE_BODY_READ" })
                assertTrue(facts.all { it.diagnosticScope == scope })
            } else assertTrue(facts.isEmpty())
        }
    }

    @Test fun catalogAndPromptPreserveAllSixDimensions() {''')

    # Check actual parent consumption, not merely its returned status.
    message = "transactions/test/MessageTransactionTest.kt"
    edit(root, message, "                val (_, completed) = invoke(data, visit.taskId, false)\n",
         "                val (completedAuth, completed) = invoke(data, visit.taskId, false)\n")
    edit(root, message,
         """                assertEquals(MessageOutcome.SENT, completed.outcome)
                assertTrue(completed.returnedToParent)
                assertEquals(ChildResult.Status.COMPLETED, consumed.single().first.status)
""",
         """                assertEquals(MessageOutcome.SENT, completed.outcome)
                assertEquals(1, completed.confirmedSegments)
                assertTrue(completed.returnedToParent)
                assertFalse(runtime.isCurrent(completedAuth))
                assertTrue(runtime.isCurrent(parent))
                assertEquals(ChildResult.Status.COMPLETED, consumed.single().first.status)
                assertSame(completed, consumed.single().second)
""")
    edit(root, message,
         """            assertEquals(MessageOutcome.SENT, completed.outcome)
            assertTrue(completed.returnedToParent)
            assertEquals(ChildResult.Status.COMPLETED, consumed.last().first.status)
""",
         """            assertEquals(MessageOutcome.SENT, completed.outcome)
            assertEquals(1, completed.confirmedSegments)
            assertTrue(completed.returnedToParent)
            assertFalse(runtime.isCurrent(newAuth))
            assertTrue(runtime.isCurrent(parent))
            assertEquals(ChildResult.Status.COMPLETED, consumed.last().first.status)
            assertSame(completed, consumed.last().second)
""")
    ledger = root / "docs/audits/TEST-OWNERSHIP-LEDGER.json"
    records = json.loads(ledger.read_text(encoding="utf-8"))
    entry = next(e for e in records["gradle"] if e["path"] == ai)
    case = "actualHttpGenerationAndCancellationRetainBusinessResultsWithoutArchive"
    assert case not in entry["cases"]
    entry["cases"].insert(entry["cases"].index("catalogAndPromptPreserveAllSixDimensions"), case)
    ledger.write_text(json.dumps(records, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("S3: original host input second-run/dwell, exact storage writes, actual model+HTTP success/cancel and message parent receipt assertions restored", flush=True)


def retire_message_rejection_archive_processing(root):
    message = "transactions/message/MessageTransaction.kt"
    # The detached consumer accepts only positive frame progress. Do not
    # build failure strings or call a reporter that will discard them.
    # Keep exactly the original three attempts, refreshes, gates and pauses.
    edit(root, message, """        at: Long,
    onRejection: (String) -> Unit = {}
""".replace("        at: Long,", "    at: Long,"), "    at: Long\n")
    replace_span(root, message, "    val rejection = when {\n        proof.scope != scope", "    val rows = observed.rows\n",
                 """    if (proof.scope != scope || !proof.directChat || !proof.atLatest ||
        !observed.chatCandidate || observed.listBounds == null ||
        observed.status !in setOf(ObservationStatus.COMPLETE, ObservationStatus.PARTIAL, ObservationStatus.OCR_REQUIRED) ||
        observed.ocrStatus == OcrBatchStatus.STALE
    ) return null
""")
    edit(root, message, """    if (rows.isNotEmpty() && suffix.isEmpty()) {
        onRejection("BIND_UNPROVEN_SUFFIX")
        return null
    }
""", "    if (rows.isNotEmpty() && suffix.isEmpty()) return null\n")
    edit(root, message, """            if (!active(auth)) {
                fact?.invoke("FRAME_AUTH_NOT_CURRENT")
                return null
            }
            val rejection = run attemptResult@{
""", """            if (!active(auth)) return null
            run attemptResult@{
""")
    p = root / message
    source = p.read_text(encoding="utf-8")
    start = source.index("    private fun frame(")
    end = source.index("\n        return null\n    }", start)
    body = source[start:end]
    body, count = re.subn(r'return@attemptResult "[A-Z_]+"(?: \+ read\.reason\.name)?', "return@attemptResult", body)
    assert count == 11, (message, count)
    old = '                var bindRejection = "FRAME_BIND_REJECTED"\n'
    assert body.count(old) == 1
    body = body.replace(old, "")
    old = '                ) { bindRejection = it } ?: return@attemptResult bindRejection'
    assert body.count(old) == 1
    body = body.replace(old, '                ) ?: return@attemptResult')
    old = '            fact?.invoke(rejection)\n'
    assert body.count(old) == 1
    body = body.replace(old, "")
    p.write_text(source[:start] + body + source[end:], encoding="utf-8")

    # The recognition path still reports actual successful reuse to UI.
    # Remove archive-only rejected-reuse strings and their callback chain.
    visual = "message/momo/MessageVisualOcr.kt"
    edit(root, visual, '                            fact(row.rowIndex, if (rect == full) "OCR_REQUEST_FULL" else "OCR_REQUEST_REGION")\n', "")
    edit(root, visual,
         "        val reused = reusableProjection(native, row, previous, digest, admittedPartialRows, onFact)\n",
         "        val reused = reusableProjection(native, row, previous, digest, admittedPartialRows)\n")
    replace_span(root, visual, "    internal fun reusableProjection(", "    internal fun update(",
                 """    internal fun reusableProjection(
        native: MessageObservation,
        row: MessageRow,
        previous: MessageObservation?,
        digest: String,
        admittedPartialRows: Set<Int> = emptySet()
    ): Projection? {
        if (previous == null || previous.ocrStatus == OcrBatchStatus.STALE) return null
        if (previous.id.generation != native.id.generation ||
            previous.id.connection != native.id.connection ||
            previous.id.configuration != native.id.configuration ||
            previous.id.windowId != native.id.windowId ||
            previous.id.version >= native.id.version
        ) return null
        val prior = previous.rows.singleOrNull {
            it.rowIndex == row.rowIndex &&
                it.visualIdentity == row.visualIdentity &&
                it.direction == row.direction && it.directionEvidence == row.directionEvidence &&
                it.ocrRegion == row.ocrRegion &&
                it.structureConfirmed && row.structureConfirmed &&
                (it.quality == ContentQuality.VERIFIED && it.projectionStatus == ProjectionStatus.COMPLETE ||
                    it.projectionStatus == ProjectionStatus.PARTIAL && it.rowIndex in admittedPartialRows &&
                    it.kind == MessageKind.TEXT && !it.textProjection.isNullOrBlank()) &&
                it.cropDigest != null && it.cropDigest == digest
        } ?: return null
        val evidence = prior.ocrEvidence?.takeIf {
            it.executionFailure == null &&
                (prior.projectionStatus == ProjectionStatus.PARTIAL || it.failure == null)
        } ?: return null
        return Projection(prior.rawText, prior.tokens, prior.textProjection, prior.projectionStatus,
            prior.quality, prior.kind, evidence)
    }

""")
    # Maintain direct negative tests for all actual rejected scenarios and
    # require that failed frames no longer emit false progress to UI.
    test = "transactions/test/MessageTransactionTest.kt"
    edit(root, test, """            assertEquals(listOf("FRAME_READ_NOT_TARGET", "FRAME_TARGET_UNPROVEN", "FRAME_NOT_LATEST"),
                facts.map { it.reason })
            assertEquals(listOf(10001L, 10002L), provedVersions)
            assertTrue(facts.all { it.outcome == null &&
                it.taskDigest == messageHash("task") && it.transactionId == messageHash(auth.token) })
""", """            assertEquals(listOf(10001L, 10002L), provedVersions)
            assertTrue(facts.isEmpty())
""")
    edit(root, test, """            facts.clear()
            repeat(3) { reads.add(AccessibilityReadResult.Success(before)) }
""", """            provedVersions.clear()
            repeat(3) { reads.add(AccessibilityReadResult.Success(before)) }
""")
    edit(root, test, '            assertEquals(List(3) { "FRAME_STALE_BEFORE_PARSE" }, facts.map { it.reason })\n',
         '            assertEquals(List(3) { before.version }, provedVersions)\n            assertTrue(facts.isEmpty())\n')
    edit(root, test, """            facts.clear()
            assertNull(beforeInput())
            assertTrue(reads.isEmpty())
            assertEquals(listOf("FRAME_AUTH_NOT_CURRENT"), facts.map { it.reason })
""", """            provedVersions.clear()
            assertNull(beforeInput())
            assertTrue(reads.isEmpty())
            assertTrue(provedVersions.isEmpty())
            assertTrue(facts.isEmpty())
""")
    edit(root, test, """        val rejection = mutableListOf<String>()
        assertNull(bindObservation(observe(true, false), proof, scope, "batch", 1000L) { rejection += it })
        assertEquals(listOf("BIND_UNPROVEN_SUFFIX"), rejection)
""", """        assertNull(bindObservation(observe(true, false), proof, scope, "batch", 1000L))
""")
    edit(root, test, """        val rejections = mutableListOf<String>()
        assertNull(bindObservation(observed, ConversationProof(scope, false, true), scope, "batch", 1000L) {
            rejections += it
        })
        assertNull(bindObservation(observed, ConversationProof(scope, true, false), scope, "batch", 1000L) {
            rejections += it
        })
        assertNull(bindObservation(observed, ConversationProof(
            ConversationScope("momo", "account", "wrong", "chat"), true, true), scope, "batch", 1000L) {
            rejections += it
        })
        assertEquals(listOf("BIND_NOT_DIRECT_CHAT", "BIND_NOT_LATEST", "BIND_SCOPE_MISMATCH"), rejections)
""", """        assertNull(bindObservation(observed, ConversationProof(scope, false, true), scope, "batch", 1000L))
        assertNull(bindObservation(observed, ConversationProof(scope, true, false), scope, "batch", 1000L))
        assertNull(bindObservation(observed, ConversationProof(
            ConversationScope("momo", "account", "wrong", "chat"), true, true), scope, "batch", 1000L))
""")
    parser_test = "message/test/MessageParserTest.kt"
    edit(root, parser_test,
         "            MessageVisualOcr.reusableProjection(current, current.rows.single(), old, hash) { reasons += it }\n",
         "            MessageVisualOcr.reusableProjection(current, current.rows.single(), old, hash)\n")
    strip_lines(root, parser_test, lambda line: bool(re.search(r'assertEquals\("OCR_REUSE_[A-Z_]+", reasons\.last\(\)\)', line)))
    edit(root, parser_test, "        val same = project(previous(partial), fingerprint)\n",
         "        assertTrue(reasons.isEmpty())\n        val same = project(previous(partial), fingerprint)\n")
    edit(root, parser_test, "        assertEquals(4, recognitionCalls)\n",
         '        assertEquals(4, recognitionCalls)\n        assertEquals(listOf("OCR_REUSED_PARTIAL"), reasons)\n')
    # Both successful reuse and rejection are still covered by the actual
    # recognition call count, identity, projection, fresh pixels and scope.
    for name in (message, visual):
        source = (root / name).read_text(encoding="utf-8")
        assert not re.search(r'\b(?:bindRejection|onRejection|OCR_REUSE_[A-Z_]+|OCR_REQUEST_(?:FULL|REGION)|FRAME_(?:AUTH_NOT_CURRENT|READ_|PARTIAL_|TARGET_UNPROVEN|NOT_LATEST|STALE_BEFORE_PARSE|STALE_AFTER_PARSE|STALE_BEFORE_ALIGN|STALE_AFTER_ALIGN|ALIGNMENT_REJECTED|BIND_REJECTED)|BIND_(?:SCOPE_MISMATCH|NOT_DIRECT_CHAT|NOT_LATEST|NOT_CHAT|NO_LIST|OCR_STALE|UNPROVEN_SUFFIX))\b', source), name
    print("S1/S3: retired unconsumed frame/OCR rejection processing; actual gates, call counts, reuse and positive UI evidence retained", flush=True)


def retire_child_result_archive_projection(root):
    # The real parent token and typed result remain on the issued child
    # capability and in the parent's callback. Only their archive copy is gone.
    types = "runtime/api/RuntimeTypes.kt"
    edit(root, types, "    val parentTransactionId: String? = null,\n", "")
    edit(root, types, "    val childResultStatus: ChildResult.Status? = null,\n", "")
    runtime = "runtime/control/PublicRuntimeImpl.kt"
    edit(root, runtime, "        childResultStatus: ChildResult.Status? = null,\n", "")
    edit(root, runtime,
         """                    (owner as? ChildAuthorization)?.parentToken?.takeIf {
                        kind in setOf(RuntimeFactKind.CHILD_AUTHORIZED, RuntimeFactKind.CHILD_RESULT_CONSUMED,
                            RuntimeFactKind.CHILD_RESULT_REJECTED)
                    }?.let(::diagnosticId), childResultStatus, nature,""",
         "                    nature,")
    edit(root, runtime, "                owner = child, childResultStatus = result.status,\n",
         "                owner = child,\n")
    test = "runtime/test/RuntimeAuthorizationTest.kt"
    p = root / test
    source = p.read_text(encoding="utf-8")
    case = "    @Test fun onlyCurrentAuthorizationMaySubmitAndPendingActionBlocksHandoff()"
    start = source.index(case)
    end = source.index("\n    @Test fun ", start + len(case))
    body = source[start:end]
    old = "            val authorization = runtime.authorizeChild(root, business.version(), child) { _, _ -> }!!"
    assert body.count(old) == 1
    body = body.replace(old, """            val delivered = CopyOnWriteArrayList<Pair<ChildAuthorization, ChildResult>>()
            val authorization = runtime.authorizeChild(root, business.version(), child) { owner, result ->
                delivered += owner to result
            }!!
            assertEquals(root.token, authorization.parentToken)""")
    old = "            assertEquals(granted.transactionId, childGrant.parentTransactionId)\n"
    assert body.count(old) == 1
    body = body.replace(old, "")
    old = """            assertEquals(granted.transactionId, childConsumed.parentTransactionId)
            assertEquals(ChildResult.Status.COMPLETED, childConsumed.childResultStatus)"""
    assert body.count(old) == 1
    body = body.replace(old, """            assertEquals(1, delivered.size)
            assertSame(authorization, delivered.single().first)
            assertSame(success, delivered.single().second)
            assertEquals(ChildResult.Status.COMPLETED, delivered.single().second.status)
            assertTrue(delivered.single().second.returnedToParent)""")
    old = "            assertFalse(runtime.completeChild(authorization, child.version(), success))"
    assert body.count(old) == 1
    body = body.replace(old, old + "\n            assertTrue(delivered.isEmpty())")
    p.write_text(source[:start] + body + source[end:], encoding="utf-8")
    for name in sorted(verify.tracked_paths(root)):
        f = root / name
        if f.is_file() and f.suffix == ".kt":
            assert not re.search(r"\b(?:parentTransactionId|childResultStatus)\b",
                                 f.read_text(encoding="utf-8")), name
    print("S1: retired archive-only parent digest and duplicate result status; actual issued capability and direct result callback protected", flush=True)


def strengthen_detached_message_regression(root):
    # The pre-send refresh may occur after editor writes. Count actual
    # reconciliation until the first physical send, not only before writing.
    test = "transactions/test/MessageTransactionTest.kt"
    edit(root, test, "if (preparedThisInvocation && writes.isEmpty() && sends == 0 && result != null)",
         "if (preparedThisInvocation && sends == 0 && result != null)")
    edit(root, test,
         """                if (reportFacts) {
                    assertEquals(0, facts.count { it.reason.startsWith("OCR_REQUEST_") })
                    assertTrue(revisionDuringReuse)
                    assertTrue(preWriteReuse >= 2)
                    assertEquals(0, preWriteNewAlignment)
                    assertTrue(receiptVersions.distinct().size >= 2)""",
         """                // Verify the actual data owner and independent receipt samples
                // in both the UI-fact and no-fact execution paths.
                assertTrue(preWriteReuse >= 2)
                assertEquals(0, preWriteNewAlignment)
                assertTrue(receiptVersions.distinct().size >= 2)
                if (reportFacts) {
                    assertEquals(0, facts.count { it.reason.startsWith("OCR_REQUEST_") })""")
    print("S3: actual pre-input/pre-send reuse and distinct receipt observations protected even without a fact consumer", flush=True)


def close_verified_semantic_gaps(root):
    # S1: the platform's obstruction remains an actual read rejection and
    # action safety input. Only the unused RuntimeFact copy is removed.
    types = "runtime/api/RuntimeTypes.kt"
    edit(root, types, "import com.freedom.accessibility.api.WindowObstruction\n", "")
    edit(root, types, "    val obstruction: WindowObstruction? = null,\n", "")
    runtime = "runtime/control/PublicRuntimeImpl.kt"
    p = root / runtime
    source = p.read_text(encoding="utf-8")
    anchor = "        obstruction: WindowObstruction? = null,\n"
    assert source.count(anchor) == 2
    p.write_text(source.replace(anchor, ""), encoding="utf-8")
    edit(root, runtime, "                    roundOutcome, obstruction,\n", "                    roundOutcome,\n")
    edit(root, runtime, "        obstruction = obstruction,\n", "")
    edit(root, runtime, "fun denied(action: PendingAction, reason: String, obstruction: WindowObstruction? = null,\n",
         "fun denied(action: PendingAction, reason: String,\n")
    edit(root, runtime, 'RuntimeFactOutcome.FAILURE, "${phase}_$reason", obstruction, faultConfirmed',
         'RuntimeFactOutcome.FAILURE, "${phase}_$reason", faultConfirmed')
    edit(root, runtime, "}, rejected?.obstruction, faultConfirmed = queryFault)",
         "}, faultConfirmed = queryFault)")
    # Previous strict deletion left the segment-observer comment on the
    # unrelated drain handler. Remove only that stale description.
    edit(root, runtime,
         "    /** Optional evidence of the physical adapter retains the original immutable\n"
         "     * action identity, never acquires authority, and never releases the action slot. */\n",
         "")
    api = (root / "accessibility/api/AccessibilityTypes.kt").read_text(encoding="utf-8")
    assert "val obstruction: WindowObstruction?" in api
    assert "accessibility.validateActionWindow(" in (root / runtime).read_text(encoding="utf-8")
    assert "actual path intersects obstruction" in (root / "runtime/test/RuntimeAuthorizationTest.kt").read_text(encoding="utf-8")
    for name in (types, runtime):
        assert not re.search(r"\bobstruction\b", (root / name).read_text(encoding="utf-8")), name
    print("S1: removed unused runtime obstruction projection; real platform rejection and physical guard retained", flush=True)

    # S3: restore the actual network deadline assertions lost when the
    # archive-only timeout attributes were deleted.
    ai = "ai/test/AiModelSystemTest.kt"
    edit(root, ai, "        assertTrue(result is WireResult.Body)\n        assertTrue(disconnected)\n",
         "        assertTrue(result is WireResult.Body)\n        assertTrue(disconnected)\n"
         "        assertEquals(30_000, connection.connectTimeout)\n"
         "        assertEquals(30_000, connection.readTimeout)\n")
    edit(root, ai,
         "        disconnected = false\n        val without = transport.call(f.store.stored, JSONObject(), { true }, null)\n"
         "        assertTrue(without is WireResult.Body)\n        assertTrue(disconnected)\n",
         "        disconnected = false\n        connection.connectTimeout = 0\n        connection.readTimeout = 0\n"
         "        val without = transport.call(f.store.stored, JSONObject(), { true }, null)\n"
         "        assertTrue(without is WireResult.Body)\n        assertTrue(disconnected)\n"
         "        assertEquals(30_000, connection.connectTimeout)\n"
         "        assertEquals(30_000, connection.readTimeout)\n")

    # In the original host, ocrMessageOrigin required both a valid generation
    # and a positive page version. The detached UI projection must not accept
    # a malformed page token merely because the archive no longer needs it.
    app = "app/src/main/java/com/freedom/FreedomApplication.kt"
    edit(root, app, "    return parts[1].toLongOrNull()?.takeIf { it >= 0 }\n}\n",
         "    if (parts[2].toLongOrNull()?.let { it > 0 } != true) return null\n"
         "    return parts[1].toLongOrNull()?.takeIf { it >= 0 }\n}\n")
    preview = "app/src/test/java/com/freedom/ui/ocr/OcrPreviewScreensContractTest.kt"
    edit(root, preview, "class OcrPreviewScreensContractTest {\n",
         """class OcrPreviewScreensContractTest {
    @Test
    fun messageOriginRequiresValidPageIdentityWithoutArchive() {
        val parser = Class.forName("com.freedom.FreedomApplicationKt").declaredMethods.single {
            it.name == "ocrMessageGeneration" && it.parameterCount == 1
        }.apply { isAccessible = true }
        fun generation(correlation: String?): Long? {
            val event = com.freedom.ocr.OcrDiagnosticEvent(
                code = "OCR_CLIENT_REQUEST_FINISHED", requestId = "ocr-7",
                attempt = 2, phase = "BIND", result = "SUCCESS", failureKind = null,
                correlationId = correlation, level = "INFO"
            )
            return parser.invoke(null, event) as Long?
        }
        assertEquals(7L, generation("message-7-24-2"))
        assertEquals(0L, generation("message-0-1-0"))
        for (invalid in listOf(null, "ocr-ui-run-7", "message-7-0-2",
            "message-7-invalid-2", "message-7-24-invalid", "message-7-24-2-extra",
            "message-7-9223372036854775808-2")) {
            assertNull(generation(invalid))
        }
    }

""")
    # Preserve the actual combined lifecycle/registration portion of the
    # removed OCR app-host test, in the existing real-owner contract suite.
    # The removed blocked archive writer and its export assertions are not
    # simulated by a substitute writer.
    ocr = "ocr/src/test/java/com/freedom/ocr/OcrHostContractTest.kt"
    edit(root, ocr, "class OcrHostContractTest {\n",
         """class OcrHostContractTest {
    @Test
    fun lifecycleTimeoutReleasesBindingOnceAndAllowsNextRequestWithoutArchive() {
        val transitions = mutableListOf<OcrLifecycleTransition>()
        val state = OcrLifecycleStateMachine(transitions::add)
        var unbinds = 0
        val registration = OcrBindingRegistration { unbinds++ }
        fun change(next: OcrLifecycleState, request: String = "ocr-test") =
            state.transition(next, request, reason = "TEST_TRANSITION")
        try {
            registration.initialize(registration::close) { Unit }
            assertTrue(change(OcrLifecycleState.DISCOVERING))
            assertTrue(change(OcrLifecycleState.BINDING))
            assertTrue(change(OcrLifecycleState.SERVICE_READY))
            assertTrue(change(OcrLifecycleState.OCR_RUNNING))
            assertTrue(change(OcrLifecycleState.OCR_TIMEOUT))
            assertFalse(change(OcrLifecycleState.SERVICE_READY))
            assertFalse(change(OcrLifecycleState.OCR_SUCCESS))
            assertEquals(OcrLifecycleState.OCR_TIMEOUT, state.current())
            assertTrue(change(OcrLifecycleState.IDLE))
            registration.close()
            registration.close()
            assertEquals(1, unbinds)
            assertTrue(change(OcrLifecycleState.DISCOVERING, "ocr-next"))
            assertEquals(listOf(OcrLifecycleState.DISCOVERING, OcrLifecycleState.BINDING,
                OcrLifecycleState.SERVICE_READY, OcrLifecycleState.OCR_RUNNING,
                OcrLifecycleState.OCR_TIMEOUT, OcrLifecycleState.IDLE,
                OcrLifecycleState.DISCOVERING), transitions.map { it.current })
            assertEquals("ocr-next", transitions.last().requestId)
            assertTrue(transitions.dropLast(1).all { it.requestId == "ocr-test" })
            assertEquals(OcrLifecycleState.DISCOVERING, state.current())
        } finally {
            registration.close()
        }
        assertEquals(1, unbinds)
    }

""")
    ledger = root / "docs/audits/TEST-OWNERSHIP-LEDGER.json"
    records = json.loads(ledger.read_text(encoding="utf-8"))
    for name, case in (
        (preview, "messageOriginRequiresValidPageIdentityWithoutArchive"),
        (ocr, "lifecycleTimeoutReleasesBindingOnceAndAllowsNextRequestWithoutArchive"),
    ):
        entry = next(e for e in records["gradle"] if e["path"] == name)
        assert case not in entry["cases"]
        entry["cases"].insert(0, case)
    ledger.write_text(json.dumps(records, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("S3: real AI deadlines, actual OCR UI origin validation, and combined OCR timeout/release regression restored", flush=True)
    # S2 is deliberately not faked by runCatching or a parallel logger.
    # An optional archive cannot be replaced with new user-facing behavior,
    # unsafe exception propagation, or silent resource failure. The original
    # production reporting remains; the detached HOME/removeView exception
    # policy requires a separate explicit semantic verdict.
    print("S2 OPEN: detached HOME launch and removeViewImmediate failure disposition; no new logger or fallback", flush=True)


def print_mixed_host_regression_mapping(root):
    # A case name match proves presence, not full assertion equivalence.
    # Retain the mapping as evidence to be reviewed, not a closure verdict.
    mapping = {
        "hostPreservesPointerReleaseEvidenceWithoutSynthesizingActionBoundary": {
            "gesture/test/GestureStandaloneTest.kt": ["retainedPointerReleaseEvidenceDoesNotReplaceCommandReceiptOrDrain", "unknownReceiptKeepsPhysicalSlotUntilLateTerminalDrain"]},
        "producerRoundScopeOwnsParsingAndRejectsConflictingFactIdentity": {
            "app/src/test/java/com/freedom/ui/floating/FloatingWindowContractTest.kt": ["producerScopeRejectsConflictingGenerationAndTransactionWithoutArchive"]},
        "hostPreservesReadFailureAndLocalNodeEvidence": {
            "runtime/test/RuntimePageObservationTest.kt": ["capturePreservesRejectedQueryDetailsAtEveryReadBoundary", "contentChangeAfterNodeReadPreservesDetachedEvidenceWithoutWriteAuthority"]},
        "runtimeStopRestartAndNewExecutionDoNotAwaitIncidentAssociation": {
            "runtime/test/RuntimeAuthorizationTest.kt": ["interruptedDriverCancelsOnRevocationAndNextBusinessUsesSameWorker"]},
        "runtimeHostStopRestartAndChildConsumptionRemainIndependentOfPublicationLock": {
            "runtime/test/RuntimeAuthorizationTest.kt": ["childResultConsumptionRetainsObservationDemandAndDefersNewDriverUntilParentResumes", "childResultWaitingForDriverIsConsumedOnlyWhileItsHandoffIsCurrent"]},
        "runtimeStopRestartDoesNotAwaitUnrelatedAdmissionPreparation": {
            "runtime/test/RuntimeAuthorizationTest.kt": ["interruptedDriverCancelsOnRevocationAndNextBusinessUsesSameWorker"]},
        "runtimeOwnFactPreparationMustNotHoldAuthorityThroughStopAndRestart": {
            "runtime/test/RuntimeAuthorizationTest.kt": ["stoppedOrRevokedChildrenCannotReturnOrReacquire", "interruptedDriverCancelsOnRevocationAndNextBusinessUsesSameWorker"]},
        "runtimeChildReturnAndPhysicalDrainDoNotAwaitObservationValidation": {
            "runtime/test/RuntimeAuthorizationTest.kt": ["nestedChildReturnsOnlyToItsDirectParentWithoutReadmission", "onlyCurrentAuthorizationMaySubmitAndPendingActionBlocksHandoff", "establishedChildGestureSurvivesContentButHandoffWaitsForPhysicalDrain"]},
        "storageCommitAndReceiptDoNotAwaitObservationValidation": {
            "conversation/test/ConversationDataTest.kt": ["storageTransitionsRetainTaskAndDispatchIdentityWithoutReporter", "reservationPersistsBeforeDispatchAndUnknownSurvivesRestart", "receiptIsExactIdempotentAndCannotConfirmAnotherTaskOrChangedRevision"]},
        "actualInputExecutionAndDiagnosticReadReturnWhileWriterValidationIsBlocked": {
            "input/test/TextInputTest.kt": ["observationCallbackCannotChangeVerifiedInputResult", "requiresActualReadbackEvenWhenWriteAccepted", "stopsOnRevocationBeforeOrAfterWrite"]},
        "actualAiGenerationAndCancellationDoNotAwaitObservationValidation": {
            "ai/test/AiModelSystemTest.kt": ["transportFactsAndResponseMetadataSurviveCallerCancellation", "httpTransportReportsOnlyReachedStages", "cancelledOrChangedContextStopsRetry", "actualHttpGenerationAndCancellationRetainBusinessResultsWithoutArchive"]},
        "actualMessageFrameSendAndParentConsumptionDoNotAwaitObservationValidation": {
            "transactions/test/MessageTransactionTest.kt": ["generatedDraftSurvivesDecorationChangesWithoutRepeatedModelClaimOrAlignment", "actualMessageWorkerUsesStablePartialComposerThroughInputAndIndependentReceipt", "originalDraftResumesThroughActualWorkerAndParentReceiptAfterRestart"]},
        "actualActivityReportMethodsReturnWhileObservationWriterIsBlocked": {},
    }
    ledger = json.loads((root / "docs/audits/TEST-OWNERSHIP-LEDGER.json").read_text(encoding="utf-8"))
    cases = {}
    for entry in ledger["gradle"]:
        assert ("cases" in entry) != ("suites" in entry), ("Invalid Gradle ledger entry", entry["path"])
        if "cases" in entry:
            registered = set(entry["cases"])
        else:
            registered = {case for suite in entry["suites"] for case in suite["cases"]}
        assert entry["path"] not in cases, ("Duplicate Gradle ledger path", entry["path"])
        cases[entry["path"]] = registered
    for old, targets in mapping.items():
        for file, names in targets.items():
            assert set(names) <= cases[file], (old, file, names)
            source = (root / file).read_text(encoding="utf-8")
            for case in names:
                assert re.search(r"\bfun\s+" + re.escape(case) + r"\s*\(", source), (file, case)
        print("Mixed host regression mapping (presence verified; equivalence review pending):",
              old, json.dumps(targets, ensure_ascii=False), flush=True)
    print("Activity archive-only reporting case has no surviving method; actual UI behavior review remains separate", flush=True)



def retire_runtime_archive_objects(root):
    """Retire duplicate archive objects, not authoritative source reads."""
    types = "runtime/api/RuntimeTypes.kt"
    edit(root, types,
         "    /** The detached result of a completed normal read; never a new query capability. */\n"
         "    val pageSnapshot: PageSnapshot? = null,\n", "")
    edit(root, types,
         "    /** The existing ingress explicitly reported an invalidation-only event. */\n"
         "    val unknownEvent: NormalizedAccessibilityEvent? = null,\n", "")
    runtime = "runtime/control/PublicRuntimeImpl.kt"
    edit(root, runtime,
         "                    evidence.takeIf { kind == RuntimeFactKind.PAGE_SNAPSHOT || unknownEvent != null },\n", "")
    edit(root, runtime, "                    unknownEvent = unknownEvent,\n", "")
    # Keep the original unknown-event attribution checks, generation and
    # window identity, and the real page supplied to the transaction.
    test = "runtime/test/RuntimePageObservationTest.kt"
    p = root / test
    source = p.read_text(encoding="utf-8")
    for old, new, count in (
        ("assertSame(first, facts.single { it.kind == RuntimeFactKind.PAGE_SNAPSHOT }.pageSnapshot)",
         "assertEquals(first.version, facts.single { it.kind == RuntimeFactKind.PAGE_SNAPSHOT }.pageVersion)", 1),
        ("assertSame(consumer.pages.last(), facts.last { it.kind == RuntimeFactKind.PAGE_SNAPSHOT }.pageSnapshot)",
         "assertEquals(consumer.pages.last().version, facts.last { it.kind == RuntimeFactKind.PAGE_SNAPSHOT }.pageVersion)", 2),
        ("it.pageSnapshot === partial.value", "it.pageVersion == partial.value.version", 1),
        ("it.pageSnapshot?.nodes === truncated", "it.pageVersion == partial.value.version", 2),
        ("assertEquals(event, unknown.unknownEvent)", "assertEquals(event.connectionGeneration, unknown.connectionGeneration)", 1),
        ("assertSame(original, unknown.pageSnapshot)", "assertEquals(original.window.windowId, unknown.windowId)", 1),
        ("assertEquals(stateEvent, stateFact.unknownEvent)", "assertEquals(stateEvent.connectionGeneration, stateFact.connectionGeneration)", 1),
        ("assertSame(beforeState, stateFact.pageSnapshot)", "assertEquals(beforeState.version, stateFact.pageVersion)", 1),
        ("assertEquals(other, otherFact.unknownEvent)", "assertEquals(other.connectionGeneration, otherFact.connectionGeneration)", 1),
        ("assertSame(beforeOther, otherFact.pageSnapshot)", "assertEquals(beforeOther.version, otherFact.pageVersion)", 1),
    ):
        assert source.count(old) == count, (test, old, source.count(old))
        source = source.replace(old, new)
    p.write_text(source, encoding="utf-8")
    for name in sorted(verify.tracked_paths(root)):
        f = root / name
        if f.is_file() and f.suffix == ".kt" and name.startswith("runtime/"):
            assert not re.search(r"\.(?:pageSnapshot|unknownEvent)\b", f.read_text(encoding="utf-8")), name
    print("Final batch: runtime archive object references retired; retained real page result and unknown-event source attribution", flush=True)


def final_source_and_resource_reverse_scan(root):
    # Production resources, IPC, build and workflow declarations participate
    # in the same scan as Kotlin/Java. Docs and architecture fixtures name
    # removed capabilities intentionally and are not packaged production code.
    pattern = re.compile(
        r"com[./]freedom[./]observation\b|:observation\b|"
        r"\b(?:ObservationRecord|ObservationFaultScene|ObservationFaultNode|ObservationFaultRequest|"
        r"ObservationExportResult|ObservationSubmission|AccessibilityFaultContext|AccessibilityFaultNodes|"
        r"AccessibilityFaultScreenshot|readFaultScreenshot|readFaultNodes|readFaultTarget|selectFaultTarget|"
        r"CapturePurpose|FAULT_EVIDENCE|GestureSegmentFact|onSegmentFact|gestureSegmentSink|actionSegmentObserver|"
        r"DataFact|DataFactKind|OcrPluginDiagnosticChannel|OcrPluginDiagnosticWire|OcrPerformanceDiagnostics|"
        r"OcrPluginDiagnosticRelay|CAPABILITY_DIAGNOSTIC_PIPE|EXTRA_DIAGNOSTIC_WRITE_FD|EXTRA_DIAGNOSTIC_REQUEST_ID|"
        r"ic_floating_export|onOpenExport|exportObservation|exportHandle|choosingExportPath)\b")
    extensions = {".kt", ".java", ".aidl", ".xml", ".gradle", ".kts", ".yml", ".yaml",
                  ".json", ".toml", ".properties", ".pro", ".cfg", ".txt", ".sh", ".py", ".c", ".cpp", ".h"}
    hits = []
    scanned = []
    for name in sorted(verify.tracked_paths(root)):
        f = root / name
        if not f.is_file() or name.startswith(("docs/", "tools/architecture/")):
            continue
        assert not name.startswith("observation/"), name
        assert "ic_floating_export" not in name, name
        if f.suffix.lower() not in extensions:
            continue
        scanned.append(name)
        for line_no, line in enumerate(f.read_text(encoding="utf-8").splitlines(), 1):
            for match in pattern.finditer(line):
                hits.append(f"{name}:{line_no}: {match.group(0)}")
    for hit in hits:
        print("Final reverse residue:", hit, flush=True)
    assert not hits, f"Final source/resource/dependency reverse scan has {len(hits)} hits"
    assert not (root / "observation").exists()
    print(f"Final source/resource/dependency scan: {len(scanned)} tracked textual files, 0 listed residues", flush=True)
    return scanned


def final_retirement_evidence(root, app_apks, ocr_apks, scanned):
    import hashlib
    import zipfile
    import xml.etree.ElementTree as ET
    base = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=root, text=True).strip()
    out = Path(os.environ["RUNNER_TEMP"]) / "obs-baseline" if os.environ.get("RUNNER_TEMP") else None
    if out is not None:
        out.mkdir(parents=True, exist_ok=True)
    ledger_path = "docs/audits/TEST-OWNERSHIP-LEDGER.json"
    original = json.loads(subprocess.check_output(["git", "show", f"HEAD:{ledger_path}"], cwd=root, text=True))
    current = json.loads((root / ledger_path).read_text(encoding="utf-8"))
    def all_cases(ledger):
        result = set()
        for entry in ledger["gradle"]:
            for suite in entry["suites"] if "suites" in entry else [entry]:
                result.update((entry["path"], suite["suite"], case) for case in suite["cases"])
        return result
    old_cases, new_cases = all_cases(original), all_cases(current)
    removed = sorted(old_cases - new_cases)
    added = sorted(new_cases - old_cases)
    print(f"Test ledger delta: {len(old_cases)} -> {len(new_cases)} Gradle cases; {len(removed)} removed/renamed, {len(added)} added/renamed", flush=True)
    manifest_pattern = re.compile(r"com\.freedom\.observation|ObservationExport|ic_floating_export|DIAGNOSTIC_WRITE_FD|DIAGNOSTIC_PIPE")
    apk_evidence = []
    for apk in app_apks + ocr_apks:
        manifest = verify.apk_manifest(apk)
        assert not manifest_pattern.search(manifest), f"Retired manifest capability in {apk.name}"
        parsed = ET.fromstring(manifest)
        ns = "{http://schemas.android.com/apk/res/android}"
        services = parsed.findall("./application/service")
        if apk in ocr_apks:
            plugin = [service for service in services
                      if service.get(ns + "name", "").endswith("OcrPluginService")]
            assert len(plugin) == 1
            assert plugin[0].get(ns + "permission") == "com.freedom.permission.BIND_OCR_PLUGIN"
        else:
            assert any(service.get(ns + "name", "").endswith("FloatingWindowService") for service in services)
        with zipfile.ZipFile(apk) as archive:
            names = archive.namelist()
            assert not any("ic_floating_export" in name or "/observation/" in name for name in names)
            dex = [name for name in names if re.fullmatch(r"classes\d*\.dex", name)]
        info = {"apk": str(apk.relative_to(root)), "sha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
                "dex": dex, "manifest": "PASS", "archive_resource_names": "PASS"}
        apk_evidence.append(info)
        if out is not None:
            (out / ("ocr-plugin-manifest.xml" if apk in ocr_apks else "app-manifest.xml")).write_text(manifest, encoding="utf-8")
    status = subprocess.check_output(["git", "diff", "--name-status", "HEAD"], cwd=root, text=True)
    report = {
        "validation_head": base,
        "formal_baseline": "266e24ff1b6e8d69604ad232d4caab4a2a2624de",
        "scope": "detached tree; formal production and main unchanged",
        "source_resource_scan_files": scanned,
        "actual_changed_paths": status.splitlines(),
        "gradle_case_delta": {"before": len(old_cases), "after": len(new_cases),
                              "removed_or_renamed": removed, "added_or_renamed": added},
        "apk_evidence": apk_evidence,
        "checks": {
            "1_root_cause": "Archive-only transformations removed at former owners; source/diff evidence",
            "2_responsibility": "Authoritative business/runtime/platform owners retained; boundary gate passed",
            "3_fault_isolation": "Archive module, pipe and exclusive callbacks absent; detached regressions passed",
            "4_preconditions": "Business safety gates retained; no archive approval or fault capture lane",
            "5_dependency_direction": "Module and source dependency scan passed",
            "6_side_effect_ownership": "Retained runtime/gesture/storage/input regression passed",
            "7_exception_ownership": "Structured read rejection, real receipt, timeout and cancel contracts retained",
            "8_closed_loop": "Detached compile, registered regressions and both APKs passed; final semantic review pending",
            "9_duplicate_implementation": "Named archive projections removed; unlisted semantic residue review pending",
            "10_reserved_design": "Named empty adapters/obsolete resource and diagnostic IPC removed",
            "11_defensive_programming": "No new production fallback, compensation or guard; detached diff available"
        },
        "limitations": [
            "Case presence and successful execution alone do not prove assertion-level equivalence; review original and changed mixed tests in the diff.",
            "S1 obstruction projection and three S3 regression gaps addressed. S2 detached HOME/removeView exception disposition, remaining scalar consumers and other mixed assertions remain open; do not promote engineering T14 to semantic closure.",
            "Additional S1 parent digest and child result duplicate removed; actual direct callback and actual message data/receipt assertions strengthened in both fact-consumer paths. Remaining scalar and mixed test verdicts are not closed.",
            "Message frame/recognition rejection-only strings and callbacks removed from detached source; original negative cases migrated to direct results, actual read/recognition counts and positive UI evidence. S2 remains open; full mixed assertion equivalence and remaining runtime scalars not yet closed.",
            "Duplicate gestureStatus/businessId runtime projections removed. Original host actual input, storage, HTTP generation and direct message consumption assertions restored at actual owners. S2 exception disposition and remaining mixed negative composer/read/physical boundaries and runtime scalar audit remain open.",
            "Runtime scalar source facts (round outcome, actual wait limit, parent/child identity, rejection stage and real receipt status) remain; no claim that every field is consumed by UI.",
            "Listed-symbol scan cannot prove absence of all semantically equivalent unnamed code.",
            "Real Android device behavior NOT_RUN.",
            "Not authorization to merge main or to deliver a formal APK."
        ]
    }
    if out is not None:
        (out / "final-retirement-evidence.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        # Exact before/after assertion evidence for reviewer, not an inferred
        # equivalence verdict. Includes the deletion of the original host tests.
        diff = subprocess.check_output(["git", "diff", "HEAD", "--", "*Test.kt", ledger_path], cwd=root, text=True)
        (out / "mixed-test-assertion-diff.patch").write_text(diff, encoding="utf-8")
        (out / "actual-deletion-full.patch").write_text(
            subprocess.check_output(["git", "diff", "HEAD"], cwd=root, text=True), encoding="utf-8")
    print("Final detached evidence: actual source/test delta, both manifests, APK SHA256 and listed DEX/resource checks", flush=True)


def verify_second_batch_residue(root):
    forbidden = re.compile(r"\b(?:DataFactKind|DataFact|onStarted|wireDigest|transportElapsedMs|lastTransportStage|cancellationSource)\b")
    # 'onStarted' may be a real platform lifecycle elsewhere; scope it to input.
    findings = []
    for name in sorted(verify.tracked_paths(root)):
        p = root / name
        if p.suffix != ".kt" or not p.is_file():
            continue
        for line_no, line in enumerate(p.read_text(encoding="utf-8").splitlines(), 1):
            for match in forbidden.finditer(line):
                if match.group(0) == "onStarted" and not name.startswith("input/"):
                    continue
                if match.group(0) in {"lastTransportStage", "cancellationSource", "wireDigest", "transportElapsedMs"} and not name.startswith("ai/"):
                    continue
                findings.append(f"{name}:{line_no}: {match.group(0)}")
    for finding in findings:
        print("Second batch residual reference:", finding, flush=True)
    assert not findings, f"Second batch residual references: {len(findings)}"
    print("Second batch selected archive payload reverse scan PASS", flush=True)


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
    retire_fault_capture_and_segments(root)
    retire_storage_reporting(root)
    retire_ai_archive_payload(root)
    retire_input_start_and_message_archive_fields(root)
    retire_remaining_ocr_archive_payload(root)
    retire_message_frame_payload(root)
    verify_second_batch_residue(root)
    verify_remaining_second_batch_residue(root)
    retire_unconsumed_accessibility_facts(root)
    preserve_host_ui_scope_protection(root)
    retire_runtime_gesture_projection(root)
    retire_runtime_archive_objects(root)
    close_verified_semantic_gaps(root)
    retire_child_result_archive_projection(root)
    strengthen_detached_message_regression(root)
    retire_message_rejection_archive_processing(root)
    retire_redundant_runtime_identity_and_status(root)
    strengthen_removed_host_business_contracts(root)
    print_mixed_host_regression_mapping(root)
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
    scanned = final_source_and_resource_reverse_scan(root)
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
                                       b"Lcom/freedom/ocr/plugin/runtime/OcrPluginDiagnosticRelay;",
                                       b"Lcom/freedom/accessibility/api/AccessibilityFaultContext;",
                                       b"Lcom/freedom/accessibility/api/AccessibilityFaultNodes;",
                                       b"Lcom/freedom/accessibility/api/AccessibilityFaultScreenshot;",
                                       b"Lcom/freedom/accessibility/api/CapturePurpose;",
                                       b"Lcom/freedom/gesture/api/GestureSegmentFact;",
                                       b"Lcom/freedom/conversation/api/DataFact;",
                                       b"Lcom/freedom/conversation/api/DataFactKind;"):
                    assert retired_symbol not in data, f"Retired archive type remains in {apk.name}: {retired_symbol!r}"
    final_retirement_evidence(root, app_apks, ocr_apks, scanned)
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
