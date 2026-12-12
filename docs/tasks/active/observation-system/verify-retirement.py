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
         "                        putBoolean(OcrPluginContract.EXTRA_INCLUDE_RESULT_PERFORMANCE, diagnosticSink != null)\n", "")
    edit(root, manager,
         "                        if (diagnosticSink != null) putString(OcrPluginContract.EXTRA_DIAGNOSTIC_REQUEST_ID, requestId)\n", "")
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
    edit(root, plugin_service,
         "            detectInternal(imageFd, options, includeResultPerformance = false).map { it.text.orEmpty() }.toMutableList()", 
         "            detect(imageFd, options).map { it.text.orEmpty() }.toMutableList()")
    replace_span(root, plugin_service, "        ): MutableList<OcrResult> = detectInternal(", 
                 "            synchronized(imageRequestLock) {",
                 "        ): MutableList<OcrResult> =\n")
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
         "                                    if (includeResultPerformance && index == 0) extras?.putAll(performance)\n"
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
    edit(root, contract,
         "    // Optional v1 result metadata preference; omission retains the original reply.\n"
         "    const val EXTRA_INCLUDE_RESULT_PERFORMANCE = \"com.freedom.ocr.extra.INCLUDE_RESULT_PERFORMANCE\"\n", "")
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
    strip_lines(root, home, lambda line: line.strip().startswith('onUiEvent("target.launch') or
                line.strip() == "// Android accepted the request; actual arrival and admission are not yet proved.")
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

    # The integrated floating owner now handles platform failures locally.
    # Remove the two archive-only success arms, not the actual attempt or Toast.
    edit(root, floating,
         '        } else {\n        }\n    }\n\n    private fun clampY',
         '        }\n    }\n\n    private fun clampY')
    edit(root, floating,
         '        } else {\n        }\n    }\n\n    override fun onConfigurationChanged',
         '        }\n    }\n\n    override fun onConfigurationChanged')

    # Assert the actual UI source has no no-op adapter, export state, or obsolete resource.
    forbidden = re.compile(r"\b(?:onOpenExport|onExport|onUiEvent|uiEvent|lifecycleEvent|"
                           r"exportObservation|choosingExportPath|exportDestination|exportHandle|"
                           r"ic_floating_export|reportFloating|EXPORT_REQUEST)\b")
    for name in (activity, host, home, settings, floating):
        source = (root / name).read_text(encoding="utf-8")
        assert not forbidden.search(source), f"UI archive-only residue: {name}"
    assert not (root / "app/src/main/res/drawable/ic_floating_export.xml").exists()
    print("OBS strict UI deletion: removed export resource, archive callbacks and lifecycle reporting", flush=True)



def verify_ui_retirement_phase(root):
    """First T14 subphase only. The observation archive still exists elsewhere."""
    retire_ui(root)
    app = "app/src/main/java/com/freedom/FreedomApplication.kt"
    replace_span(root, app, "    internal fun reportFloating(", "    private lateinit var runtimeImpl:")
    # This test executes only deleted reporting methods through reflection; it
    # never exercises an Android Activity lifecycle, user launch or export UI.
    test = "app/src/test/java/com/freedom/RuntimeObservationContractTest.kt"
    p = root / test
    source = p.read_text(encoding="utf-8")
    case = "actualActivityReportMethodsReturnWhileObservationWriterIsBlocked"
    anchor = f"    @Test fun {case}()"
    assert source.count(anchor) == 1
    assert source[source.index(anchor):].rstrip().endswith("}\n}")
    assert "    @Test fun " not in source[source.index(anchor) + len(anchor):]
    p.write_text(source[:source.index(anchor)].rstrip() + "\n}\n", encoding="utf-8")
    ledger = root / "docs/audits/TEST-OWNERSHIP-LEDGER.json"
    data = json.loads(ledger.read_text(encoding="utf-8"))
    entry = next(e for e in data["gradle"] if e["path"] == test)
    assert entry["cases"].count(case) == 1
    entry["cases"].remove(case)
    ledger.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    # Verify actual surviving local behavior owners, not an empty export adapter.
    main = (root / "app/src/main/java/com/freedom/MainActivity.kt").read_text(encoding="utf-8")
    floating = (root / "app/src/main/java/com/freedom/ui/floating/FloatingWindowService.kt").read_text(encoding="utf-8")
    home = (root / "app/src/main/java/com/freedom/ui/home/HomePage.kt").read_text(encoding="utf-8")
    settings = (root / "app/src/main/java/com/freedom/ui/settings/SettingsMenu.kt").read_text(encoding="utf-8")
    for anchor in ("prepareOcrAtStartup(this)", "uiHost?.onOcrImageSelected", "Settings.canDrawOverlays(this)",
                   "startForegroundService", "uiHost?.dispose()", "onAccessibilityConnectionChanged = null"):
        assert anchor in main, anchor
    for anchor in ("stopFromFloating()", "floatingPlatformFailure", "floatingReleaseResources",
                   "windows.removeViewImmediate(view)", "Intent.CATEGORY_HOME", "悬浮窗移除未确认", "运行已停止，无法返回桌面"):
        assert anchor in floating, anchor
    for anchor in ("runtime.start()", "runtime.stop()", "context.startActivity(launch)"):
        assert anchor in home, anchor
    assert "context.startActivity(accessibility.accessibilitySettingsIntent())" in settings
    assert "reportFloating" not in (root / app).read_text(encoding="utf-8")
    run(root, "git", "diff", "--check")
    print("OBS_T14_UI_SOURCE_PASS: strict physical UI removal; archive remains outside this phase", flush=True)
    cache = Path(os.environ.get("FREEDOM_OCR_CACHE_DIR", Path.home() / ".cache/freedom-ocr"))
    run(root, "gradle", "--no-daemon", "--build-cache", f"-PfreedomOcrCacheDir={cache}",
        ":app:testDebugUnitTest", ":app:assembleDebug")
    import xml.etree.ElementTree as ET
    expected = {(entry["suite"], case) for entry in data["gradle"]
                if entry["path"].startswith("app/src/test/") for case in entry["cases"]}
    actual = set()
    for report in (root / "app/build/test-results/testDebugUnitTest").glob("TEST-*.xml"):
        for result in ET.parse(report).getroot().iter("testcase"):
            assert not any(result.find(tag) is not None for tag in ("failure", "error", "skipped")), result.attrib
            actual.add((result.attrib["classname"], result.attrib["name"]))
    assert actual == expected, (sorted(expected - actual), sorted(actual - expected))
    print(f"OBS_T14_UI_PHASE_PASS: {len(actual)} retained app cases, app APK; NOT full T14", flush=True)


# Reviewed against actual migration artifact 16615955387, not inferred from case names.
_REVIEWED_CONFLICTS = {
    "ai/api/AiModelSystem.kt":
        ("124856945182922660df4268db53d25ad0c4d39ff777bfe3c31e49efad190952", (2,) * 9, "2d438106e0aca2938c92691f2794137bc61c1b88977181b75b4eeb911db51766"),
    "ai/generation/AiHttp.kt":
        ("c21afc807d90cc172152e84fedd4635816b577fe1096d5bb9d3c54ebcb2a747f", (2,) * 3, "56c5fb6611f780e56e3ab12c6fa2352709725c5ebe337bcfa913475751ba3c57"),
    "ai/test/AiModelSystemTest.kt":
        ("b2619e600100a4a9fd2d6de7a4b2960ede979d41d57928e749265a56325f771d", (2,) * 4, "17b117dcf45ddda5aecf54d04406d1eb921ba635f4bc1a295e6ad76bb28b61b2"),
    "transactions/message/MessageTransaction.kt":
        ("005b1097ce727fb9d8c97aa8fbc43ce16c079e6d108e564499bec54618de48e1", (2,), "89161426c449408046ffa9121a25c2e521f5fce4998f01b7f0515cc32920d1ce"),
    "transactions/test/MessageTransactionTest.kt":
        ("c521590b5dda4e1198988ae3e6ad5e7692379244d8c60d81a88c5deece28dfcd", (2,), "d17e7c8fd5018665719d9cc360d23149d3f40c7b9a60b10620f817e32f0bf49e"),
    "accessibility/api/AccessibilityTypes.kt":
        ("50a296d90d582454a645f2aaa749843c8f9c3befd4d66e6bab49c668d585f02c", (1,), "58a3eeb4127c4156558ea5b4ec8536bce663ac21e7d860512ce397061fb81422"),
    "accessibility/service/AccessibilityDiagnostics.kt":
        ("38f1c0c7dc58ec9e3dac99ac253afacad9e979e879604e1d0144e59bb2dabb38", (2,), "3cf91a1b495ef08dbb7f1715e21403855c17c12237cd29002b4aa9f31c10057f"),
    "accessibility/service/FreedomAccessibilityService.kt":
        ("3534cdf98d5903bdfeebdb627bfdec41357a4174f7750ccb6e55fd35da9f3eab", (2, 2), "3e44f77c690616eab983a21660291091e368c0a42b93a4452189375f78f2abdc"),
    "accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityDiagnosticsTest.kt":
        ("fa9456c2dcb49ed738f85e04199869f51a96bdb5fad6672d0b16e18a4b13ecdd", (2,), "f3c6e3cdbfb75680d7b590f388956cef837aa41e8aa86d9cf249dea8702deef3"),
    "input/api/TextInput.kt":
        ("37b48b16872b4519c40a299311505089a8fe7f439877ea73b4fabfce9f6ef62a", (1,), "282f243315856412b2e64ce9337394215679c96cd4211cf28d20f97b6d07f6fd"),
    "input/execution/InputExecution.kt":
        ("eea596220a2cdd175f7abe6a21fc9e6631ec963abed4764be57bb5eca0088af4", (1, 2), "f7fa038c8da1af7e19cc7f766c8b53898d3b46a6745ca717d66d1f7f3cc43f5d"),
    "conversation/test/ConversationDataTest.kt":
        ("753b2bc95bddd4c50b768672db3f3dd8fef7da8bb7abeda34d937510034073fa", (2,), "9fb27ab39c3ccddd1376580f2864dbe6fac6d4c06466c5818402ecd8f675651a"),
}


def resolve_reviewed_conflict(root, name):
    import hashlib
    path = root / name
    before, choices, after = _REVIEWED_CONFLICTS[name]
    assert hashlib.sha256(path.read_bytes()).hexdigest() == before, name
    pattern = r"^<<<<<<< ours\n(.*?)^=======\n(.*?)^>>>>>>> theirs\n"
    source = path.read_text(encoding="utf-8")
    assert len(re.findall(pattern, source, re.M | re.S)) == len(choices), name
    selected = iter(choices)
    source = re.sub(pattern, lambda match: match.group(next(selected)), source, flags=re.M | re.S)
    assert not re.search(r"^<<<<<<<|^>>>>>>>", source, re.M), name
    path.write_text(source, encoding="utf-8")

    if name == "accessibility/api/AccessibilityTypes.kt":
        replace_span(root, name, "// Platform connection notifications for the retained presentation consumer.",
                     "/** Obtain the single platform contract")
        edit(root, name, """    /** Process-host connection presentation and optional nonblocking archive submission. */
    fun installDiagnosticSink(
        onConnectionChanged: (() -> Unit)? = null,
        sink: ((AccessibilityDiagnostic) -> Unit)? = null
    ) = FreedomAccessibilityService.installDiagnosticSink(onConnectionChanged, sink)""",
             """    /** Process-host connection presentation. */
    fun installDiagnosticSink(onConnectionChanged: (() -> Unit)? = null) =
        FreedomAccessibilityService.installDiagnosticSink(onConnectionChanged)""")
    elif name == "accessibility/service/AccessibilityDiagnostics.kt":
        path.write_text("""package com.freedom.accessibility.service

/** Optional connection-notification consumer. */
internal class AccessibilityDiagnostics {
    @Volatile private var connectionChanged: (() -> Unit)? = null

    fun install(onConnectionChanged: (() -> Unit)? = null) {
        connectionChanged = onConnectionChanged
    }

    fun notifyConnectionChanged() {
        try {
            connectionChanged?.invoke()
        } catch (_: Exception) {
            // Presentation callback failure must not alter the platform lifecycle.
        }
    }
}
""", encoding="utf-8")
    elif name == "accessibility/service/FreedomAccessibilityService.kt":
        edit(root, name, """        internal fun installDiagnosticSink(
            onConnectionChanged: (() -> Unit)?,
            sink: ((AccessibilityDiagnostic) -> Unit)?
        ) = diagnostics.install(onConnectionChanged, sink)""",
             """        internal fun installDiagnosticSink(onConnectionChanged: (() -> Unit)?) =
            diagnostics.install(onConnectionChanged)""")
        edit(root, name, "        report(AccessibilityDiagnosticKind.CONNECTED)", "        diagnostics.notifyConnectionChanged()")
        edit(root, name, "            report(AccessibilityDiagnosticKind.DISCONNECTED)", "            diagnostics.notifyConnectionChanged()")
        replace_span(root, name, "    private fun report(kind: AccessibilityDiagnosticKind) {", "    private class Client(")
    elif name == "accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityDiagnosticsTest.kt":
        # Two exclusive archive cases need temporary ledger retirement later.
        # Real capture rejection/stage belongs to runtime/query contracts.
        path.write_text("""package com.freedom.accessibility

import com.freedom.accessibility.service.AccessibilityDiagnostics
import org.junit.Assert.*
import org.junit.Test

class AccessibilityDiagnosticsTest {
    @Test fun missingOrFailingObservationSinkDoesNotInterruptPlatformFacts() {
        val diagnostics = AccessibilityDiagnostics()
        diagnostics.notifyConnectionChanged()
        var calls = 0
        diagnostics.install { calls++ }
        diagnostics.notifyConnectionChanged()
        diagnostics.notifyConnectionChanged()
        assertEquals(2, calls)
        diagnostics.install { calls++; error("presentation failure") }
        diagnostics.notifyConnectionChanged()
        assertEquals(3, calls)
        diagnostics.install { calls++ }
        diagnostics.notifyConnectionChanged()
        assertEquals(4, calls)
        diagnostics.install()
        diagnostics.notifyConnectionChanged()
        assertEquals(4, calls)
    }
}
""", encoding="utf-8")
    elif name == "input/api/TextInput.kt":
        edit(root, name, "            onStarted = onStarted?.let { sink -> { sink(scope, requestId, text.length) } },\n", "")
    elif name == "input/execution/InputExecution.kt":
        edit(root, name, "        onStarted: (() -> Unit)? = null,\n", "")
    elif name == "conversation/test/ConversationDataTest.kt":
        edit(root, name, "        val f = Fixture(reportFacts = false)", "        val f = Fixture()")
        edit(root, name, "        assertTrue(f.facts.isEmpty())\n", "")
    elif name == "ai/api/AiModelSystem.kt":
        edit(root, name, "private val observation: ((AiFact) -> Unit)?", "private val uiSink: ((AiFact) -> Unit)?")
        edit(root, name, "private constructor(context: Context, observation: ((AiFact) -> Unit)?)",
             "private constructor(context: Context, uiSink: ((AiFact) -> Unit)?)")
        edit(root, name, "{ Thread.sleep(it) }, observation)", "{ Thread.sleep(it) }, uiSink)")
        edit(root, name, "            uiSink: ((AiFact) -> Unit)? = null,\n            observation: ((AiFact) -> Unit)? = null",
             "            uiSink: ((AiFact) -> Unit)? = null")
        edit(root, name, "AiModelSystem(context, uiSink, observation)", "AiModelSystem(context, uiSink)")
        replace_span(root, name, "    private fun publish(fact: AiFact) {", "    override fun generate(request: AiRequest): AiResult {")
        edit(root, name, "observation?.invoke(AiFact(digest(request.requestId),", "uiSink?.invoke(AiFact(digest(request.requestId),")
        edit(root, name, "val report = if (uiSink != null || observation != null) {", "val report = uiSink?.let { sink ->")
    elif name == "ai/test/AiModelSystemTest.kt":
        edit(root, name, """    private class Fixture(
        reportFacts: Boolean = true,
        reportUi: Boolean = false,
        failUi: Boolean = false,
        failArchive: Boolean = false
    ) {
""", """    private class Fixture(
        reportUi: Boolean = true,
        failUi: Boolean = false
    ) {
""")
        edit(root, name, "        val visualFacts = mutableListOf<AiFact>()\n        val observationFields = mutableListOf<Boolean>()\n        var archiveClockReads = 0\n", "")
        edit(root, name, "            observationFields += includeObservationFields\n", "")
        edit(root, name, "        }, { waits += it; onDelay() }, if (reportFacts) ({ fact -> facts += fact }) else null)",
             """        }, { waits += it; onDelay() }, if (reportUi) ({ fact ->
            facts += fact
            if (failUi) error("presentation failure")
        }) else null)""")
        edit(root, name, "val without = Fixture(reportFacts = false)", "val without = Fixture(reportUi = false)")
        edit(root, name, "        assertEquals(0, without.archiveClockReads)\n        assertEquals(listOf(false), without.observationFields)\n", "")
        replace_span(root, name, "        val uiOnly = Fixture(reportFacts = false, reportUi = true)",
                     "    @Test fun transportFactsAndResponseMetadataSurviveCallerCancellation()",
                     """        val uiOnly = Fixture(failUi = true)
        uiOnly.configure()
        uiOnly.replies += uiOnly.reply()
        uiOnly.onTransport = { emit -> emit("HTTP_RESPONSE_BODY_READ") }
        val visualDecision = uiOnly.system.generate(request) as AiResult.Decision
        assertEquals(decision.draft, visualDecision.draft)
        assertEquals(1, visualDecision.attempts)
        assertEquals(listOf("ATTEMPT", "HTTP_RESPONSE_BODY_READ", "REPLY"), uiOnly.facts.map { it.code })
        assertTrue(uiOnly.facts.all { it.diagnosticScope == scope })
        assertTrue(uiOnly.facts[1].transportStage)
        assertTrue(uiOnly.facts[1].normalProgressEvidence)
        assertEquals(attempt.requestDigest, uiOnly.facts.first().requestDigest)
        assertEquals(2, scopeReads)
    }

""")
        edit(root, name, "val visualOnly = transport.call(f.store.stored, JSONObject(), { true }, false) { code, fields ->\n            stages += code to fields",
             "val visualOnly = transport.call(f.store.stored, JSONObject(), { true }) { code ->\n            stages += code")
        edit(root, name, "), stages.map { it.first })\n        assertTrue(stages.all { it.second.isEmpty() })", "), stages)")
        edit(root, name, "transport.call(f.store.stored, JSONObject(), { true }, false, null)", "transport.call(f.store.stored, JSONObject(), { true }, null)")
        edit(root, name, "transport.call(f.store.stored, JSONObject(), { false }, false, null)", "transport.call(f.store.stored, JSONObject(), { false }, null)")
        edit(root, name, '                { error("Archive clock must not be read") },\n                if (withUi) ({ fact -> visual += fact }) else null, null)',
             "                if (withUi) ({ fact -> visual += fact }) else null)")
        text = path.read_text(encoding="utf-8")
        assert text.count("            assertTrue(visual.all { it.attributes.isEmpty() })\n") == 2
        path.write_text(text.replace("            assertTrue(visual.all { it.attributes.isEmpty() })\n", ""), encoding="utf-8")
    elif name == "transactions/message/MessageTransaction.kt":
        edit(root, name, "    uiSink: ((MessageFact) -> Unit)? = null,\n    observe: ((MessageFact) -> Unit)? = null\n): MessageTransaction = MessageTransactionImpl(runtime, capture, input, ai, data, ocr, target, uiSink, observe)",
             "    uiSink: ((MessageFact) -> Unit)? = null\n): MessageTransaction = MessageTransactionImpl(runtime, capture, input, ai, data, ocr, target, uiSink)")
        edit(root, name, "    private val uiSink: ((MessageFact) -> Unit)? = null,\n    private val observe: ((MessageFact) -> Unit)? = null",
             "    private val uiSink: ((MessageFact) -> Unit)? = null")
        edit(root, name, "        if (visual == null && observe == null) return\n        val fact = create()\n        visual?.let { runCatching { it(fact) } }\n        observe?.let { runCatching { it(fact) } }",
             "        if (visual == null) return\n        runCatching { visual(create()) }")
        edit(root, name, "        val fact = if (uiSink != null || observe != null) {", "        val fact = if (uiSink != null) {")
        edit(root, name, "                    sink(MessageFact(null, reason, taskDigest, auth.generation.value,\n                        transactionId, diagnosticScope))",
             "                    publishFact(null, reason) { MessageFact(null, reason, taskDigest, auth.generation.value,\n                        transactionId, diagnosticScope) }")
    elif name == "transactions/test/MessageTransactionTest.kt":
        edit(root, name, "            val facts = mutableListOf<MessageFact>()\n            var frameTesting = false", "            var frameTesting = false")
        edit(root, name, "            ) { facts += it }", "            )")
        edit(root, name, """            assertEquals(listOf("FRAME_READ_NOT_TARGET", "FRAME_TARGET_UNPROVEN", "FRAME_NOT_LATEST"),
                facts.map { it.reason })
            assertEquals(listOf(10001L, 10002L), provedVersions)
            assertTrue(facts.all { it.outcome == null &&
                it.taskDigest == messageHash("task") && it.transactionId == messageHash(auth.token) })""",
             "            assertEquals(listOf(10001L, 10002L), provedVersions)")
        edit(root, name, """            facts.clear()
            repeat(3) { reads.add(AccessibilityReadResult.Success(before)) }
            assertNull(beforeInput())
            assertTrue(reads.isEmpty())
            assertEquals(List(3) { "FRAME_STALE_BEFORE_PARSE" }, facts.map { it.reason })""",
             """            repeat(3) { reads.add(AccessibilityReadResult.Success(before)) }
            assertNull(beforeInput())
            assertTrue(reads.isEmpty())
            assertEquals(listOf(10001L, 10002L) + List(3) { before.version }, provedVersions)""")
        edit(root, name, """            facts.clear()
            assertNull(beforeInput())
            assertTrue(reads.isEmpty())
            assertEquals(listOf("FRAME_AUTH_NOT_CURRENT"), facts.map { it.reason })""",
             """            val proofsBeforeStop = provedVersions.toList()
            assertNull(beforeInput())
            assertTrue(reads.isEmpty())
            assertEquals(proofsBeforeStop, provedVersions)""")
        edit(root, name, """        verifyOriginalDraftRecovery(includeHistory = true, generateFirst = true, reportFacts = false)
        verifyOriginalDraftRecovery(includeHistory = true, generateFirst = true, reportFacts = false, reportUi = true)
        verifyOriginalDraftRecovery(includeHistory = true, generateFirst = true, reportUi = true)""",
             "        verifyOriginalDraftRecovery(includeHistory = true, generateFirst = true, reportUi = true)")
        edit(root, name, "            reportFacts = false, fixedMode = true)", "            fixedMode = true)")
        edit(root, name, "        reportFacts: Boolean = true,\n        reportUi: Boolean = false,", "        reportUi: Boolean = false,")
        edit(root, name, "            val facts = mutableListOf<MessageFact>()\n            val visualFacts = mutableListOf<MessageFact>()", "            val visualFacts = mutableListOf<MessageFact>()")
        edit(root, name, "                    }) else null,\n                    observe = if (reportFacts) ({ fact -> facts += fact }) else null)", "                    }) else null)")
        edit(root, name, "                assertTrue(facts.isEmpty())\n                assertTrue(visualFacts.isEmpty())\n                assertTrue(dataFacts.isEmpty())", "                assertTrue(visualFacts.isEmpty())")
        replace_span(root, name, "\n                if (reportFacts) {", "                if (reportUi) {",
                     "\n                assertTrue(preWriteReuse >= 2)\n                assertEquals(0, preWriteNewAlignment)\n                assertTrue(receiptVersions.distinct().size >= 2)\n")
        replace_span(root, name, "\n                    if (reportFacts) {", "                } else {\n                    assertTrue(visualFacts.isEmpty())", "\n")
        edit(root, name, "            assertTrue(facts.any { it.outcome == MessageOutcome.ALREADY_COMPLETED && it.normalProgressEvidence })",
             "            assertEquals(MessageOutcome.ALREADY_COMPLETED, consumed.last().second.outcome)")
    assert hashlib.sha256(path.read_bytes()).hexdigest() == after, name
    run(root, "git", "add", "--", name)


def finish_reviewed_migrations(root):
    import hashlib
    edit(root, "input/test/TextInputTest.kt", "                onStarted = null,\n", "")
    # Keep real queue/drop statistics and worker behavior; no overflow report projection.
    dispatcher = "accessibility/event/AccessibilityEventDispatcher.kt"
    edit(root, dispatcher, "        reportOverflow: Boolean = true,\n", "")
    edit(root, dispatcher, "): EventDeliveryStats? {", ") {")
    p = root / dispatcher
    source = p.read_text(encoding="utf-8")
    assert source.count("return null") == 2
    p.write_text(source.replace("return null", "return"), encoding="utf-8")
    edit(root, dispatcher, "            val previousDrops = overflowContent + overflowWindow\n", "")
    edit(root, dispatcher, """            val drops = overflowContent + overflowWindow
            return if (reportOverflow && drops > previousDrops &&
                (previousDrops == 0L || drops / 64 != previousDrops / 64)) stats() else null
""", "")
    test = "accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityEventDispatcherTest.kt"
    p = root / test
    source = p.read_text(encoding="utf-8")
    start = source.index("        for (reportOverflow in listOf(false, true)) {")
    end = source.index("\n    @Test fun canceledRunningObserver", start)
    body = source[start:end]
    assert body.endswith("        }\n    }\n")
    body = body.split("\n", 1)[1].removesuffix("        }\n    }\n")
    body = "\n".join(line[4:] if line.startswith("    ") else line for line in body.split("\n"))
    old = """                val overflow = dispatcher.dispatch(event(i, if (i <= 3L) 2048 else 32, i.toInt()),
                    reportOverflow = reportOverflow)
                if (reportOverflow && i == 4L) {
                    assertEquals(1L, checkNotNull(overflow).overflowContent)
                } else {
                    assertNull(overflow)
                }"""
    assert body.count(old) == 1
    body = body.replace(old, """                dispatcher.dispatch(event(i, if (i <= 3L) 2048 else 32, i.toInt()))
                if (i == 4L) assertEquals(1L, dispatcher.stats().overflowContent)""")
    p.write_text(source[:start] + body + "    }\n" + source[end:], encoding="utf-8")
    for name, digest in (
        ("input/test/TextInputTest.kt", "451713ab281a6cf8fbb8b9d36c8e412becaaae6b835bacc978ce6eb708971da6"),
        (dispatcher, "99591540b91a926800d2e9ed1802a35a6195b8c7e299a1f20f15491f1216fe7d"),
        (test, "55217fed2657be00c88b03bfb0cde9699853b657b3864bede2e3fcbe7ae03b1d"),
    ):
        assert hashlib.sha256((root / name).read_bytes()).hexdigest() == digest, name
    for name in _REVIEWED_CONFLICTS:
        source = (root / name).read_text(encoding="utf-8")
        assert not re.search(r"^<<<<<<<|^>>>>>>>", source, re.M), name
        if name.startswith("accessibility/"):
            assert not re.search(r"\b(?:AccessibilityDiagnosticKind|AccessibilityDiagnostic|CapturePurpose|hasArchiveConsumer|captureRejected)\b", source), name
        if name.startswith("input/"):
            assert "onStarted" not in source, name
        if name.startswith("conversation/"):
            assert not re.search(r"\bDataFact\b|f\.facts|reportFacts", source), name
        if name.startswith("ai/"):
            assert not re.search(r"\b(?:includeObservationFields|observationFields|archiveClockReads|failArchive|reportFacts|wireDigest|transportElapsedMs|lastTransportStage|cancellationSource|observation)\b|\.attributes\b", source), name
        if name.startswith("transactions/"):
            assert not re.search(r"\b(?:DataFact|dataFacts|reportFacts|framePhase|frameAttempt|receiptSample)\b", source), name
    print("Reviewed 12 conflicts and 3 dependent files match locally applied source evidence", flush=True)


# Exact semantic deletion edits derived from the fixed current owner and locally
# applied candidate, never the historic owner for conflicting physical execution.
# All coordinates are zero-based half-open lines; both byte hashes are required.
_CURRENT_OWNER_EDITS = {
    "app/src/main/java/com/freedom/FreedomApplication.kt": (
        "7eb14dedea29e2ea93256058aa01e2d0587cc80538efa7bd8002b7ec2ca6cdcb", "e089297c04047558938a5f1066d4bde5eddcca871665526c83c9a5bd9340cd31", [
            (4, 18, ""),
            (21, 22, ""),
            (27, 28, ""),
            (40, 46, ""),
            (52, 54, ""),
            (61, 62, ""),
            (65, 86, ""),
            (155, 176, "        OcrManager.shared(this, BuildConfig.VERSION_CODE.toLong(), uiSink = { event ->\n            val generation = ocrMessageGeneration(event)\n            val scope = parseFloatingScope(event.diagnosticScope, generation)\n                ?: generation?.let { FloatingFactScope(it) }\n            publishFloating(scope?.copy(requestId = event.requestId), \"ocr.host\", event.code,\n                event.failureKind?.name, event.nature.toSourceEventNature(),\n                normalEvidence = event.result in setOf(\"SUCCESS\", \"EMPTY\", \"EMPTY_RESULT\") &&\n                    event.code.startsWith(\"OCR_CLIENT_REQUEST_\"))\n        })\n"),
            (182, 223, "        AiModelSystem.forProcess(this, uiSink = { fact ->\n            val origin = parseFloatingScope(fact.diagnosticScope)\n            publishFloating(origin?.copy(actionId = fact.requestDigest),\n                \"ai.generation\", if (fact.transportStage) \"MODEL_TRANSPORT_STAGE\" else \"MODEL_ATTEMPT\",\n                fact.code, fact.nature.toSourceEventNature(), normalEvidence = fact.normalProgressEvidence)\n"),
            (226, 226, "    /** Process-owned conversation storage. */\n    private val conversationData: ConversationData by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {\n        ConversationData.forProcess(this)\n    }\n\n"),
            (227, 270, "        TextInput(runtimeImpl, onSegmentConfirmed = { scope, requestId, _, _, _ ->\n            val origin = parseFloatingScope(scope)\n            runCatching {\n                publishFloating(origin?.copy(requestId = requestId), \"input.execution\",\n                    \"INPUT_SEGMENT_CONFIRMED\", null, SourceEventNature.NORMAL, normalEvidence = true)\n            }\n        }, onResult = { scope, requestId, _, result ->\n            val origin = parseFloatingScope(scope)\n            runCatching {\n                publishFloating(origin?.copy(requestId = requestId), \"input.execution\",\n                    \"INPUT_RESULT\", result.status.name, result.nature.toSourceEventNature(),\n                    normalEvidence = result.status == InputStatus.COMPLETE)\n            }\n        })\n"),
            (277, 280, "                val origin = parseFloatingScope(fact.diagnosticScope, fact.generation, fact.transactionId)\n                val scope = origin ?: FloatingFactScope(fact.generation, fact.taskDigest, fact.transactionId)\n"),
            (282, 301, ""),
            (328, 568, "        runtimeImpl.installRuntimeFactSink(uiSink = { fact ->\n            publishRuntimeVisual(fact, SourceEventNature.valueOf(fact.nature.name))\n        })\n        AccessibilityAccess.installDiagnosticSink(onConnectionChanged = {\n            FloatingWindowService.feedbackChanged()\n            onAccessibilityConnectionChanged?.invoke()\n        })\n"),
            (579, 604, "/** Parse the original producer identity without consulting current runtime state. */\ninternal fun parseFloatingScope(\n"),
            (605, 606, "): FloatingFactScope? {\n"),
            (614, 615, "    return FloatingFactScope(generation, parts[2], leaf ?: expectedTransaction)\n"),
            (617, 619, "private fun ocrMessageGeneration(event: OcrDiagnosticEvent): Long? {\n"),
            (620, 624, "    if (parts?.size != 4 || parts[0] != \"message\" || parts[3].toIntOrNull()?.let { it >= 0 } != true)\n        return null\n    if (parts[2].toLongOrNull()?.let { it > 0 } != true) return null\n    return parts[1].toLongOrNull()?.takeIf { it >= 0 }\n"),
            (625, 665, ""),
        ]),
    "ocr/src/main/java/com/freedom/ocr/OcrManager.kt": (
        "04ca2704d73dce5cba1fc631e470af3615899a7e295e0a945d5e010da4ab5317", "ef7145853d0b8102042753baf46e1bc2ecd7424cf73c12937e17efb393522e07", [
            (18, 19, ""),
            (23, 24, ""),
            (133, 134, "/** Caller terminal presentation fact; never a physical worker receipt. */\n"),
            (135, 139, "    val requestId: String,\n"),
            (141, 142, ""),
            (143, 155, "    val diagnosticScope: String?,\n    val nature: String,\n) {\n    val code: String get() = \"OCR_CLIENT_REQUEST_FINISHED\"\n}\n"),
            (156, 162, "internal fun ocrDiagnosticNature(failureKind: OcrPluginFailureKind?, faultConfirmed: Boolean): String = when {\n"),
            (163, 170, "    failureKind in setOf(OcrPluginFailureKind.BIND_REJECTED, OcrPluginFailureKind.OCR_CLEANUP_FAILED,\n        OcrPluginFailureKind.OCR_WATCHDOG_FAILED) -> \"ANOMALY\"\n"),
            (173, 182, "internal fun dispatchOcrSourceFact(uiSink: ((OcrDiagnosticEvent) -> Unit)?, fact: () -> OcrDiagnosticEvent) {\n    if (uiSink == null) return\n"),
            (183, 185, "    runCatching { uiSink(event) }\n"),
            (197, 456, ""),
            (575, 577, "    private val uiSink: ((OcrDiagnosticEvent) -> Unit)?\n"),
            (583, 585, ""),
            (597, 598, "    private val stateMachine = OcrLifecycleStateMachine()\n"),
            (612, 613, ""),
            (615, 622, "            } catch (_: Exception) {\n"),
            (626, 627, "                    runCatching { preflight(correlationId = null) }\n"),
            (650, 652, ""),
            (658, 664, ""),
            (673, 675, ""),
            (680, 683, "                    stateMachine.transition(OcrLifecycleState.DISCOVERING)\n"),
            (684, 685, "                val plugin = getOrBindPlugin(recoveryDeadlineElapsedMs = deadline, checkCurrent = {\n"),
            (695, 696, "                        stateMachine.transition(OcrLifecycleState.SERVICE_READY)\n"),
            (700, 701, ""),
            (713, 718, "                stateMachine.transition(state)\n"),
            (745, 746, "        val origin = safeOrigin(correlationId, if (uiSink != null) {\n"),
            (749, 750, ""),
            (753, 756, ""),
            (784, 786, "                    putBoolean(OcrPluginContract.EXTRA_INCLUDE_RESULT_PERFORMANCE, false)\n"),
            (800, 801, "                recognizeOwned(encoded, options, requestId, hostDeadlineElapsedMs, token)\n"),
            (804, 805, "            if (uiSink != null) requestOutcome = if (lines.isEmpty()) \"EMPTY\" else \"SUCCESS\"\n"),
            (807, 808, "            if (uiSink != null) {\n"),
            (824, 829, "            dispatchOcrSourceFact(uiSink) {\n                val faultConfirmed = requestFailureKind?.let { kind ->\n"),
            (835, 836, "                } == true\n                OcrDiagnosticEvent(requestId, requestOutcome, requestFailureKind, origin?.first, origin?.second,\n                    ocrDiagnosticNature(requestFailureKind, faultConfirmed))\n            }\n"),
            (842, 843, ""),
            (844, 845, ""),
            (846, 848, "        cancellation: OcrRequestCancellation\n"),
            (859, 861, ""),
            (872, 873, ""),
            (880, 886, "                        stateMachine.transition(OcrLifecycleState.DISCOVERING)\n"),
            (889, 892, "                    val plugin = getOrBindPlugin(\n"),
            (908, 922, "                        stateMachine.transition(OcrLifecycleState.SERVICE_READY)\n                        stateMachine.transition(OcrLifecycleState.OCR_RUNNING)\n"),
            (938, 939, ""),
            (952, 961, ""),
            (963, 966, ""),
            (973, 994, ""),
            (997, 1011, ""),
            (1013, 1015, ""),
            (1063, 1070, "                                stateMachine.transition(OcrLifecycleState.OCR_EMPTY_RESULT)\n"),
            (1071, 1078, "                                stateMachine.transition(OcrLifecycleState.OCR_SUCCESS)\n"),
            (1089, 1115, ""),
            (1123, 1127, ""),
            (1128, 1132, ""),
            (1140, 1142, "                                stateMachine.transition(physicalFailure.toLifecycleState())\n"),
            (1146, 1149, "                                    stateMachine.transition(if (plugin == null) OcrLifecycleState.IDLE else OcrLifecycleState.SERVICE_READY)\n"),
            (1154, 1158, ""),
            (1168, 1173, ""),
            (1175, 1184, "                        stateMachine.transition(nextState)\n"),
            (1200, 1201, ""),
            (1206, 1207, ""),
            (1213, 1217, ""),
            (1224, 1228, ""),
            (1240, 1252, ""),
            (1260, 1263, ""),
            (1275, 1278, "            if (activeRequestId != null) stateMachine.transition(OcrLifecycleState.IDLE)\n"),
            (1285, 1316, "    override fun discoverInstalledPluginsWithDiagnostics(correlationId: String?): OcrPluginDiscoveryReport =\n        host.discoverInstalledWithDiagnostics()\n"),
            (1330, 1335, "        stateMachine.transition(OcrLifecycleState.IDLE)\n"),
            (1345, 1372, "    private fun getOrBindPlugin(\n"),
            (1397, 1398, ""),
            (1404, 1405, ""),
            (1406, 1407, ""),
            (1413, 1414, "                    val verificationFailure = host.verifyCurrentProxy(cached, proxy)\n"),
            (1415, 1416, ""),
            (1432, 1435, ""),
            (1437, 1438, ""),
            (1449, 1461, "                                OcrPluginHostStage.DISCOVERY_STARTED -> stateMachine.transition(OcrLifecycleState.DISCOVERING)\n                                OcrPluginHostStage.BIND_STARTED -> stateMachine.transition(OcrLifecycleState.BINDING)\n                                OcrPluginHostStage.BIND_REJECTED -> stateMachine.transition(OcrLifecycleState.BIND_FAILED)\n"),
            (1469, 1473, ""),
            (1474, 1475, ""),
            (1511, 1513, ""),
            (1520, 1521, ""),
            (1534, 1536, ""),
            (1544, 1582, ""),
            (1583, 1584, "        if (uiSink == null) null else\n"),
            (1585, 1631, ""),
            (1754, 1756, "            uiSink: ((OcrDiagnosticEvent) -> Unit)? = null\n"),
            (1759, 1760, "                sharedInstance ?: OcrManager(context.applicationContext, hostVersionCode, uiSink)\n"),
        ]),
    "app/src/test/java/com/freedom/ui/floating/FloatingWindowContractTest.kt": (
        "cae6220b170b7cf8d3a6c33868d7fc9e94bcb14a4779053363113b618ca07d3e", "01705009c9a2d69514afb9c07da51db11294cee86bde3fb1583ca72d57849794", [
            (2, 3, "import com.freedom.parseFloatingScope\n"),
            (12, 29, ""),
            (110, 111, "            parseFloatingScope(value, generation, transaction)\n"),
        ]),
    "ocr/src/main/java/com/freedom/ocr/OcrLifecycleStateMachine.kt": (
        "be1440099a92f568740261eb6ee777e6f06ad9188de0eb43bae74f7cbcac5482", "731efe1168c7d600cb3a7ef5bf636dbec7848cd7529a827f02801bad638cfd14", [
            (52, 68, "/** OCR lifecycle authority. No archive-only transition projections. */\ninternal class OcrLifecycleStateMachine {\n"),
            (73, 98, "    fun transition(next: OcrLifecycleState): Boolean = synchronized(lock) {\n        val previous = currentState\n        if (previous == next) return@synchronized true\n        if (next !in ALLOWED_TRANSITIONS.getValue(previous)) return@synchronized false\n        currentState = next\n        true\n"),
        ]),
    "ocr/src/test/java/com/freedom/ocr/OcrHostContractTest.kt": (
        "ded8bf0b1b52392d9094940338972a57720f16a6137e2390bf3024448a9c7c2b", "df197a8173afb67be8e5ae448ba1566fa417b834aaf4bfe2d10042bcdca12839", [
            (4, 5, ""),
            (50, 97, ""),
            (105, 122, "            val caller = OcrDiagnosticEvent(\"caller-$outcome\", outcome, kind, \"original\", \"scope-original\", \"FAULT\")\n            val next = OcrDiagnosticEvent(\"next-$outcome\", \"SUCCESS\", null, \"next\", \"scope-next\", \"NORMAL\")\n            val visual = mutableListOf<OcrDiagnosticEvent>()\n            var factories = 0\n            dispatchOcrSourceFact(null) { error(\"No consumer\") }\n            dispatchOcrSourceFact({ visual += it; error(\"presentation failure\") }) { factories++; caller }\n            dispatchOcrSourceFact({ visual += it }) { factories++; next }\n            assertEquals(listOf(caller, next), visual)\n            assertSame(caller, visual.first())\n            assertEquals(\"OCR_CLIENT_REQUEST_FINISHED\", caller.code)\n            assertEquals(\"original\", visual.first().correlationId)\n            assertEquals(\"scope-original\", visual.first().diagnosticScope)\n            assertEquals(2, factories)\n"),
            (127, 238, "        assertEquals(\"ANOMALY\", ocrDiagnosticNature(OcrPluginFailureKind.BIND_REJECTED, false))\n        assertEquals(\"ANOMALY\", ocrDiagnosticNature(OcrPluginFailureKind.OCR_CLEANUP_FAILED, false))\n        assertEquals(\"ANOMALY\", ocrDiagnosticNature(OcrPluginFailureKind.OCR_WATCHDOG_FAILED, false))\n        assertEquals(\"NORMAL\", ocrDiagnosticNature(OcrPluginFailureKind.BIND_TIMEOUT, false))\n        assertEquals(\"FAULT\", ocrDiagnosticNature(OcrPluginFailureKind.OCR_WATCHDOG_FAILED, true))\n"),
            (499, 573, ""),
            (735, 736, ""),
            (737, 738, "        val state = OcrLifecycleStateMachine()\n"),
            (740, 744, "        fun change(next: OcrLifecycleState): Boolean = state.transition(next)\n        fun assertState(next: OcrLifecycleState) {\n            assertTrue(change(next))\n"),
            (759, 764, "            assertState(OcrLifecycleState.DISCOVERING)\n            assertState(OcrLifecycleState.SERVICE_READY)\n            assertState(OcrLifecycleState.OCR_RUNNING)\n            assertState(OcrLifecycleState.OCR_SUCCESS)\n"),
            (772, 786, "        val state = OcrLifecycleStateMachine()\n        val sequence = listOf(OcrLifecycleState.DISCOVERING, OcrLifecycleState.SERVICE_READY,\n            OcrLifecycleState.OCR_RUNNING, OcrLifecycleState.OCR_SUCCESS, OcrLifecycleState.SERVICE_READY)\n        for (next in sequence) {\n            assertTrue(state.transition(next))\n            assertEquals(next, state.current())\n        }\n        assertTrue(state.transition(OcrLifecycleState.OCR_RUNNING))\n        assertTrue(state.transition(OcrLifecycleState.OCR_TIMEOUT))\n        assertFalse(state.transition(OcrLifecycleState.OCR_SUCCESS))\n"),
            (787, 797, "        val bindingTimeout = OcrLifecycleStateMachine()\n        assertTrue(bindingTimeout.transition(OcrLifecycleState.DISCOVERING))\n        assertTrue(bindingTimeout.transition(OcrLifecycleState.BINDING))\n        assertTrue(bindingTimeout.transition(OcrLifecycleState.OCR_TIMEOUT))\n        assertFalse(bindingTimeout.transition(OcrLifecycleState.SERVICE_READY))\n        assertEquals(OcrLifecycleState.OCR_TIMEOUT, bindingTimeout.current())\n        assertTrue(bindingTimeout.transition(OcrLifecycleState.DISCOVERING))\n        assertTrue(bindingTimeout.transition(OcrLifecycleState.SERVICE_READY))\n"),
            (798, 804, "        assertTrue(bindingTimeout.transition(OcrLifecycleState.OCR_RUNNING))\n        assertEquals(OcrLifecycleState.OCR_RUNNING, bindingTimeout.current())\n"),
            (852, 914, ""),
            (915, 921, ""),
            (950, 953, "        // The existing v1 extras and local log retain bounded measured fields.\n"),
            (961, 990, "        assertEquals(\"0\", extrasFields[\"decodeMs\"])\n        assertEquals(\"UNAVAILABLE\", extrasFields[\"recognitionMs\"])\n        assertEquals(extrasFields.entries.joinToString(\";\") { (label, value) -> \"$label=$value\" },\n            OcrPerformanceDiagnostics.formatFields(numbers::get, series::get))\n"),
        ]),
}
_CURRENT_OWNER_CONFLICTS = ["app/src/main/java/com/freedom/FreedomApplication.kt","ocr/src/main/java/com/freedom/ocr/OcrManager.kt"]

# Runtime and real wait/receipt ownership edits. Exact input and output match the
# downloaded 16617345202 artifact and locally applied actual candidate tree.
_RUNTIME_OWNER_EDITS = {
    "runtime/control/PublicRuntimeImpl.kt": (
        "3a377381a833f06618fcaa7fdfeff5c829d26fab1572a3676de5bd86945e13d8", "be70d1a657754beb1e34db1ba6f3146cff3f874dffadddc19f318ec0e4cd55da", [
            (25, 28, "    @Volatile private var runtimeFactSink: ((RuntimeFact) -> Unit)? = null\n"),
            (162, 165, "        uiSink: (RuntimeFact) -> Unit\n"),
            (166, 171, "        check(!closed && runtimeFactSink == null && !running) { \"Runtime fact sink must be installed once before start\" }\n        runtimeFactSink = uiSink\n"),
            (173, 174, "    private fun hasRuntimeFactConsumer() = runtimeFactSink != null\n"),
            (189, 192, ""),
            (193, 194, ""),
            (198, 207, "        val sink = runtimeFactSink ?: return\n"),
            (211, 213, "            // Presentation identity is copied from already available source facts.\n"),
            (222, 273, "            sink(\n                RuntimeFact(\n                    kind, outcome, run, reason, taskId, diagnosticId(owner?.token),\n                    diagnosticId(actionId), evidence?.version, evidence?.window?.windowId,\n                    evidence?.connectionGeneration ?: scope?.connectionGeneration\n                        ?: fallback?.connectionGeneration,\n                    evidence?.configurationGeneration ?: scope?.configurationGeneration\n                        ?: fallback?.configurationGeneration,\n                    evidence?.windowRevision ?: scope?.windowRevision\n"),
            (274, 278, "                    owner?.businessId ?: lease?.takeIf { it.rootTaskId == taskId }?.businessId,\n                    roundOutcome, obstruction,\n                    (owner as? ChildAuthorization)?.parentToken?.takeIf {\n"),
            (280, 311, "                    }?.let(::diagnosticId), childResultStatus, nature,\n"),
            (312, 315, ""),
            (345, 373, ""),
            (380, 381, ""),
            (392, 393, "        gestureResult = gestureResult\n"),
            (422, 423, "                actionId = request.id\n"),
            (712, 715, "                    var interrupted = false\n"),
            (721, 727, ""),
            (732, 733, ""),
            (735, 735, "                        interrupted = true\n"),
            (738, 741, "                            if (currentRun(expected) && lease === issued) {\n"),
            (746, 747, ""),
            (760, 772, ""),
            (806, 807, "                        if (interrupted) Thread.currentThread().interrupt()\n"),
            (2236, 2248, ""),
            (2349, 2392, ""),
        ]),
    "runtime/test/RuntimeAuthorizationTest.kt": (
        "f8b2272eed711ffd42b460767118e9987ea64c814b5e5716f7e48ab715d2a719", "8fbc4378b253e05ed129b3bb82a0f7244dc1ce1e959b36340d5ac3fecc34581f", [
            (4, 5, ""),
            (117, 118, "            assertTrue(waiting.all { it.outcome == RuntimeFactOutcome.UNKNOWN &&\n"),
            (122, 123, "                it.outcome == RuntimeFactOutcome.UNKNOWN\n"),
            (142, 143, ""),
            (144, 160, ""),
            (161, 162, ""),
            (170, 175, ""),
            (194, 195, "                    it.reason == reason.name && it.outcome == RuntimeFactOutcome.UNKNOWN } }\n"),
            (201, 202, "                it.faultConfirmed } }\n"),
            (208, 209, "                it.pageVersion != null })\n"),
            (215, 216, "                    it.taskId == lease.rootTaskId && !it.faultConfirmed } }\n"),
            (249, 249, "        val leases = CopyOnWriteArrayList<OperationLease>()\n"),
            (257, 257, "                    leases += lease\n"),
            (273, 279, "                val original = leases.single()\n                assertTrue(runtime.isCurrent(original))\n"),
            (288, 290, "                assertEquals(1, leases.size)\n                assertFalse(runtime.isCurrent(original))\n"),
            (294, 303, "            await { leases.size > 1 }\n            val first = leases.first()\n            val next = leases.last()\n            assertNotSame(first, next)\n"),
            (304, 305, "            assertNotEquals(first.rootTaskId, next.rootTaskId)\n            assertFalse(runtime.isCurrent(first))\n            assertTrue(runtime.isCurrent(next))\n            assertTrue(facts.none { it.kind == RuntimeFactKind.CALLBACK_FAILED })\n"),
            (351, 352, ""),
            (363, 384, "                if (archive) assertTrue(facts.none { it.kind == RuntimeFactKind.CALLBACK_FAILED })\n                else assertTrue(facts.isEmpty())\n"),
            (423, 427, ""),
            (430, 434, "            assertEquals(leases[0].rootTaskId, failure.taskId)\n            assertEquals(RuntimeFactOutcome.FAILURE, failure.outcome)\n"),
            (435, 436, ""),
            (706, 707, ""),
            (773, 774, ""),
            (830, 831, ""),
            (980, 987, ""),
            (1049, 1050, ""),
            (1052, 1053, ""),
            (1131, 1133, "            await { childAuth.get() != null && child.pages.isNotEmpty() }\n"),
            (1153, 1154, "                assertEquals(1, calls.get())\n"),
            (1264, 1270, "                            assertEquals(1, facts.count { it.kind == RuntimeFactKind.CHILD_RESULT_CONSUMED &&\n                                it.taskId == root.rootTaskId })\n"),
            (1363, 1363, "        val submittedRequests = CopyOnWriteArrayList<GestureIntentRequest>()\n"),
            (1366, 1366, "                submittedRequests += request\n"),
            (1372, 1373, ""),
            (1374, 1378, "            runtime.installRuntimeFactSink { fact ->\n"),
            (1379, 1381, "                // Presentation must not abort valid authority transfer or receipt delivery.\n                if (fact.kind in setOf(RuntimeFactKind.CHILD_AUTHORIZED, RuntimeFactKind.ACTION_RESULT))\n                    error(\"presentation unavailable\")\n"),
            (1404, 1436, ""),
            (1438, 1439, ""),
            (1471, 1483, ""),
            (1485, 1490, "            assertEquals(listOf(request.id, unknownRequest.id), submittedRequests.map { it.id })\n            assertEquals(request.intent, submittedRequests.first().intent)\n            assertEquals(unknownRequest.intent, submittedRequests.last().intent)\n"),
            (1491, 1493, ""),
            (1494, 1496, "            assertEquals(17.5f to 18f, child.receipts.single().result.generatedStart)\n            assertEquals(19f to 18.25f, child.receipts.single().result.generatedEnd)\n"),
            (1498, 1507, "            assertEquals(\"platform_callback_timeout\", unknownReceipt.reason)\n"),
            (1532, 1533, ""),
            (1538, 1557, ""),
            (1907, 1908, ""),
            (1941, 1948, ""),
            (1954, 1955, ""),
            (1980, 1982, ""),
            (1983, 1991, ""),
            (1998, 1999, ""),
            (2002, 2003, "            runtime.installRuntimeFactSink { fact ->\n"),
            (2064, 2065, "                    it.reason == \"CONTINUATION_2_WINDOW_TOPOLOGY_CHANGED\" && !it.faultConfirmed\n"),
            (2067, 2081, ""),
            (2084, 2085, ""),
            (2100, 2110, "            // A stale physical callback must not modify the new owner.\n"),
            (2393, 2394, ""),
            (2407, 2409, "            assertTrue(facts.filter { it.kind in setOf(RuntimeFactKind.STARTED, RuntimeFactKind.PAGE_AVAILABLE, RuntimeFactKind.ADMISSION) }.none { it.faultConfirmed })\n"),
            (2422, 2428, "            assertTrue(fact.faultConfirmed)\n            assertEquals(0, called)\n"),
            (2429, 2430, ""),
            (2431, 2440, ""),
            (2441, 2445, "            assertEquals(0, called)\n"),
            (2451, 2454, "            assertNull(late.pageVersion)\n"),
            (2456, 2457, "            assertTrue(facts.filter { it.kind == RuntimeFactKind.STOPPED }.none { it.faultConfirmed })\n"),
        ]),
    "runtime/api/RuntimeTypes.kt": (
        "d691df2953ad3affa60060f8e3add0f7b7ca59eae819069df75a810fddfe8a71", "af1b6bb70e48839c6f4344528dd0d71e0d23534f7e9431da7cd073438849a974", [
            (220, 225, ""),
            (262, 265, ""),
            (366, 378, ""),
        ]),
    "transactions/navigation/Navigation.kt": (
        "459c9a45ec814f86b9c7f89083576ccfa247d2fb4be4c74ecc5140d0951ed177", "e4beea23bb06e89212ff17e92064cdb81799371869110b87473b8729099d9977", [
            (393, 399, ""),
            (400, 401, "                p.result.get(limitMs, TimeUnit.MILLISECONDS)\n"),
            (402, 403, ""),
            (405, 420, ""),
        ]),
    "transactions/message/MessageTransaction.kt": (
        "89161426c449408046ffa9121a25c2e521f5fce4998f01b7f0515cc32920d1ce", "05493ce52a79a4b727b08f049f1e438c328a8b72105165b1f581da68f7b54b12", [
            (645, 669, "                            val decision = ai.generate(aiRequest)\n"),
        ]),
    "runtime/test/RuntimePageObservationTest.kt": (
        "588d1da99adf68f98aff391f96b5af870e4e3d9c957ca8b8a66376c4e5ab6ce2", "f161c4247420ee6eaffb1745e733a25e7415f3e183887e30734c99fcbc165de0", [
            (90, 90, "    }\n\n    // In the detached test, inspect the existing driver owner, not an archive callback.\n    private fun driverIdle(runtime: PublicRuntimeImpl): Boolean {\n        val type = runtime.javaClass\n        val lock = type.getDeclaredField(\"lock\").apply { isAccessible = true }.get(runtime)\n        val executing = type.getDeclaredField(\"executing\").apply { isAccessible = true }\n        return synchronized(lock) { executing.get(runtime) == null }\n"),
            (574, 575, "            await { root.get() != null && driverIdle(runtime) }\n"),
            (959, 960, "                await { invocations.get() > 0 && driverIdle(runtime) }\n"),
        ]),
    "business/received-greetings/test/GreetingListTest.kt": (
        "799a1acc5da3f8c6920d98547e3b733ac62829a9b74d712de8a194b58c33b5d5", "c4572d236073f90f611f4acfa41237c0f2ec8b2c3ef3b9e2025fb0007d13a43b", [
            (288, 290, ""),
            (353, 353, "                    if (request.id == returnActionId) returnTimeline += \"RECEIPT\"\n"),
            (354, 367, ""),
            (426, 445, "            checkNotNull(returnActionId)\n            check(returnTimeline == listOf(\"RECEIPT\", \"RELEASE\"))\n"),
        ]),
    "business/dynamic-browsing/test/DynamicFeedTest.kt": (
        "d6916db061579b6e6e08c3b61682aa73f43fcc6a443c837759c13793ec1befa1", "3fefcc5e642ac8f0abf22a385063803255fb22d9f2c02b0d142b9ed2a4694710", [
            (308, 309, "                \"reportPageFact\" -> Unit\n"),
            (685, 686, ""),
        ]),
    "transactions/test/DynamicReadingTest.kt": (
        "69850291643b8cec566226d4e485d7d58a8f5f371ed87f09705b2b2a9e2f8559", "1458e3aa96869b589fc1fb31a6047865fe831001a1f1f1bba56371f2338869c3", [
            (334, 335, ""),
            (1216, 1217, ""),
        ]),
    "app/src/main/java/com/freedom/FreedomApplication.kt": (
        "e089297c04047558938a5f1066d4bde5eddcca871665526c83c9a5bd9340cd31", "6166ecb73499129af5d4583f2be8b7a9bea61c27906859a836f41e022b7bc884", [
            (68, 69, "                    fact.actionId, null, fact.connectionGeneration, fact.configurationGeneration),\n"),
        ]),
    "transactions/test/PublicTransactionTest.kt": (
        "665514b1be8d2105e7fe74f6cfa3e3c6090ee9d8785dc9716c42b4f2db4d73d9", "2935da2f6996bd385967a74202bbd76ec7d513cd62a66fddf3a7dda94f1b5aca", [
            (485, 485, "            val receipts = java.util.concurrent.CopyOnWriteArrayList<RuntimeActionReceipt>()\n"),
            (516, 517, "                override fun onActionResult(receipt: RuntimeActionReceipt) {\n                    receipts += receipt\n                    nav.receipt(receipt)\n                }\n"),
            (546, 562, "            assertEquals(requests.map { it.id }, receipts.map { it.result.id })\n            assertEquals(listOf(firstStatus, GestureStatus.UNKNOWN), receipts.map { it.result.status })\n            assertTrue(receipts.all { it.authorization === auth })\n            assertEquals(independentlyConfirmed.version, receipts.first().pageVersion)\n"),
        ]),
    "gesture/api/GestureApi.kt": (
        "95c81ff45e2aa99137167057af14486bdd726023164cfedb12b885ffcb33af7e", "3f2e5625693482b1f1e79216b8e02d7ba8f5d91a29340b2a057cb418f80cc4ad", [
            (21, 24, ""),
        ]),
    "gesture/execution/GestureEngine.kt": (
        "044fa13a43291d331eaaaead88cd72dbd0bdeabe547bfa4bf5f09773dcc3a5cc", "5ce7e816d24c912a738117162f02902e5f0cc363d93b30159988db1c16f7d806", [
            (184, 187, "                synchronized(lock) {\n                    if (!closed && active === entry) {\n"),
            (192, 193, ""),
            (194, 198, ""),
        ]),
    "gesture/test/GestureStandaloneTest.kt": (
        "ca61853146ae9db5ce117705719f97b731da0ba568126b6a4c590561832bdd11", "f81175f0a624aa86d4f3b123452ffcafc39eece7662162b0ee77a1514ed41210", [
            (511, 511, "    private fun assertArmedReceiptTimeout(engine: GestureApi, id: String, limitMs: Long, dispatchedAt: Long) {\n        val type = engine.javaClass\n        val lock = type.getDeclaredField(\"lock\").apply { isAccessible = true }.get(engine)\n        val active = type.getDeclaredField(\"active\").apply { isAccessible = true }\n        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)\n        var timeout: java.util.concurrent.ScheduledFuture<*>? = null\n        while (timeout == null && System.nanoTime() < deadline) {\n            synchronized(lock) {\n                val entry = active.get(engine)\n                if (entry != null) {\n                    val request = entry.javaClass.getDeclaredField(\"request\").apply { isAccessible = true }\n                        .get(entry) as GestureIntentRequest\n                    assertEquals(id, request.id)\n                    timeout = entry.javaClass.getDeclaredField(\"timeout\").apply { isAccessible = true }\n                        .get(entry) as? java.util.concurrent.ScheduledFuture<*>\n                }\n            }\n            if (timeout == null) Thread.sleep(5)\n        }\n        val armed = requireNotNull(timeout)\n        val remaining = armed.getDelay(TimeUnit.NANOSECONDS)\n        val elapsed = System.nanoTime() - dispatchedAt\n        val limit = TimeUnit.MILLISECONDS.toNanos(limitMs)\n        assertTrue(!armed.isCancelled && remaining > 0L)\n        assertTrue(\"Actual scheduled receipt deadline exceeded its plan\", remaining <= limit)\n        assertTrue(\"Actual scheduled receipt deadline is too early\", remaining >= limit - elapsed)\n    }\n\n"),
            (515, 516, "        val durations = java.util.concurrent.LinkedBlockingQueue<Pair<Long, Long>>()\n"),
            (517, 518, ""),
            (523, 524, "                durations.add((spec.durationMs + spec.additionalStrokes.sumOf { it.durationMs } + 3000L) to System.nanoTime())\n"),
            (540, 541, ""),
            (545, 547, "                val (limit, dispatchedAt) = requireNotNull(durations.poll(8, TimeUnit.SECONDS))\n                assertArmedReceiptTimeout(engine, swipe.id, limit, dispatchedAt)\n"),
            (558, 560, "            val (limit, dispatchedAt) = requireNotNull(durations.poll(8, TimeUnit.SECONDS))\n            assertArmedReceiptTimeout(engine, swipe.id, limit, dispatchedAt)\n"),
            (585, 586, "        val expected = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Long>>()\n"),
            (589, 590, ""),
            (594, 595, "                val id = checkNotNull(commandId)\n                val limit = (listOf(spec.startDelayMs + spec.durationMs) +\n                    spec.additionalStrokes.map { it.startDelayMs + it.durationMs }).max() + 3000L\n                expected[id] = limit to System.nanoTime()\n                calls.add(id to listener)\n"),
            (604, 605, ""),
            (612, 613, "            expected.getValue(\"interrupted\").let { (limit, at) ->\n                assertTrue(limit > 3000L)\n                assertArmedReceiptTimeout(engine, \"interrupted\", limit, at)\n            }\n"),
            (622, 623, "            expected.getValue(\"release-unconfirmed\").let { (limit, at) ->\n                assertTrue(limit > 3000L)\n                assertArmedReceiptTimeout(engine, \"release-unconfirmed\", limit, at)\n            }\n"),
            (634, 635, "            expected.getValue(\"successor\").let { (limit, at) ->\n                assertTrue(limit > 3000L)\n                assertArmedReceiptTimeout(engine, \"successor\", limit, at)\n            }\n"),
            (649, 651, "        val expected = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Long>>()\n"),
            (654, 655, ""),
            (663, 664, "                    val limit = (listOf(spec.startDelayMs + spec.durationMs) +\n"),
            (665, 665, "                    expected[id] = limit to System.nanoTime()\n"),
            (680, 681, "            expected.getValue(\"first\").let { (limit, at) ->\n                assertArmedReceiptTimeout(engine, \"first\", limit, at)\n            }\n"),
            (695, 697, "            expected.getValue(\"second\").let { (limit, at) ->\n                assertArmedReceiptTimeout(engine, \"second\", limit, at)\n            }\n            assertEquals(setOf(\"first\", \"second\"), expected.keys)\n"),
        ]),
}
_RUNTIME_OWNER_CONFLICTS = ["runtime/control/PublicRuntimeImpl.kt", "runtime/test/RuntimeAuthorizationTest.kt"]

# Actual post-migration source, verified against the fixed c72ebec CI artifact.
# Only archive projections are removed; direct authorization and receipt assertions remain.
_RUNTIME_SCALAR_EDITS = {
    "runtime/api/RuntimeTypes.kt": (
        "af1b6bb70e48839c6f4344528dd0d71e0d23534f7e9431da7cd073438849a974", "d3cc9c043bf8d7f79d0ebf76825ecd1f22ab15e735f583d130f1cc3c08566fff", [
            (5, 6, ""),
            (246, 247, ""),
            (249, 250, ""),
            (252, 255, ""),
            (257, 258, ""),
        ]),
    "runtime/control/PublicRuntimeImpl.kt": (
        "be70d1a657754beb1e34db1ba6f3146cff3f874dffadddc19f318ec0e4cd55da", "08cc53da0ae83824b21fe78c90b66b536ce8e6d6aeeaabe2a48ef3a1b09a7734", [
            (179, 181, ""),
            (183, 184, ""),
            (205, 206, "                    diagnosticId(actionId), evidence?.version,\n"),
            (210, 212, ""),
            (213, 219, "                    roundOutcome, nature,\n"),
            (254, 255, ""),
            (260, 261, ""),
            (266, 268, "        }\n"),
            (1488, 1489, "                owner = child,\n"),
            (1551, 1553, "            fun denied(action: PendingAction, reason: String, faultConfirmed: Boolean = false) {\n"),
            (1555, 1556, "                    RuntimeFactOutcome.FAILURE, \"${phase}_$reason\", faultConfirmed\n"),
            (1597, 1598, "                    }, faultConfirmed = queryFault)\n"),
        ]),
    "runtime/test/RuntimeAuthorizationTest.kt": (
        "8fbc4378b253e05ed129b3bb82a0f7244dc1ce1e959b36340d5ac3fecc34581f", "128b1a3bbf8a13f1511d05fbd14fd081681e8007041a1481983f2ec7f8b2f5f1", [
            (1316, 1317, "            val consumedResults = CopyOnWriteArrayList<Pair<ChildAuthorization, ChildResult>>()\n            val authorization = runtime.authorizeChild(root, business.version(), child) { owner, result ->\n                consumedResults += owner to result\n            }!!\n            assertEquals(root.token, authorization.parentToken)\n"),
            (1329, 1329, "            assertTrue(consumedResults.isEmpty())\n"),
            (1340, 1340, "            assertEquals(1, consumedResults.size)\n            assertSame(authorization, consumedResults.single().first)\n            assertEquals(success, consumedResults.single().second)\n"),
            (1370, 1372, "            assertEquals(RuntimeFactOutcome.SUCCESS, receipt.outcome)\n"),
            (1375, 1376, ""),
            (1382, 1383, ""),
            (1385, 1387, "            assertEquals(RuntimeFactOutcome.SUCCESS, childConsumed.outcome)\n"),
        ]),
}


# Final scalar projection edits anchored to the actual e4c7f5c6 CI-produced tree.
_RUNTIME_FINAL_SCALAR_EDITS = {
    "runtime/api/RuntimeTypes.kt": (
        "d3cc9c043bf8d7f79d0ebf76825ecd1f22ab15e735f583d130f1cc3c08566fff", "bf7b22797abc40d1865c9d5a439ee91b2d237523734f546a8a611fa67bc2c5e4", [
            (201, 202, "/** Non-sensitive facts for the process host's existing presentation sink.\n"),
            (244, 245, ""),
            (247, 249, ""),
            (250, 254, "    val nature: RuntimeFactNature = RuntimeFactNature.NORMAL\n"),
        ]),
    "runtime/control/PublicRuntimeImpl.kt": (
        "08cc53da0ae83824b21fe78c90b66b536ce8e6d6aeeaabe2a48ef3a1b09a7734", "7e79bd2ca31b5fa5fb4b03d89c6277801d76d5b50f22d9142b7064ccab3c76bf", [
            (155, 156, "    private var lastUnavailable: ReadRejection? = null\n"),
            (178, 179, ""),
            (180, 183, "        unknownEvent: NormalizedAccessibilityEvent? = null\n"),
            (202, 203, "                    diagnosticId(actionId),\n"),
            (207, 210, "                    nature\n"),
            (350, 351, ""),
            (356, 358, "            owner = currentAuthorizationLocked() ?: lease\n"),
            (455, 456, "            clearOwnershipLocked(\"CLOSING_NAVIGATION_EXPIRED\")\n"),
            (899, 900, "            fun reject(failure: AccessibilityReadResult.Rejected): AccessibilityReadResult.Rejected {\n"),
            (901, 903, "                    failure.queryBlockedScope?.takeIf { queryBlockedInScope(it, before) })\n"),
            (905, 909, "            fun reject(reason: ReadRejection) = reject(AccessibilityReadResult.Rejected(reason))\n            before.rejection()?.let { return reject(it) }\n            if (!capture.third) return reject(ReadRejection.BUSY)\n"),
            (913, 915, "                    AccessibilityReadResult.Rejected(read.reason, queryStage = read.queryStage))\n                is AccessibilityReadResult.Rejected -> return reject(read)\n"),
            (917, 918, "                return reject(ReadRejection.NOT_TARGET)\n"),
            (936, 937, "                is AccessibilityReadResult.Rejected -> return reject(nodeRead)\n"),
            (978, 980, ""),
            (994, 996, "                        reason = partial?.name, evidence = it)\n"),
            (1001, 1002, "                is AccessibilityReadResult.Rejected -> reject(result)\n"),
            (1015, 1017, ""),
            (1188, 1189, "                clearOwnershipLocked(\"CLOSING_NAVIGATION_COMPLETE\", evidence)\n"),
            (1200, 1201, "        if (report) {\n"),
            (1215, 1217, "            }\n        }\n"),
            (1220, 1222, "            clearOwnershipLocked(\"MAIN_PAGE_CHANGED\", evidence)\n"),
            (1259, 1261, ""),
            (1265, 1268, "            val repeated = lastUnavailable == reason\n"),
            (1299, 1301, "            if (repeated && !recordRepeated) return\n            lastUnavailable = reason\n"),
            (1305, 1307, "                evidence = null, nature = if (platformFault) RuntimeFactNature.FAULT else RuntimeFactNature.NORMAL\n"),
            (1497, 1498, "            clearOwnershipLocked(\"BUSINESS_RELEASED\")\n"),
        ]),
    "runtime/test/RuntimeAuthorizationTest.kt": (
        "128b1a3bbf8a13f1511d05fbd14fd081681e8007041a1481983f2ec7f8b2f5f1", "9b76211643a9473e3aaa8e744864c22f0add5014aaa1dc651f1eece47eac783f", [
            (183, 185, "                it.outcome == RuntimeFactOutcome.SUCCESS && !it.faultConfirmed })\n"),
            (604, 605, "                assertEquals(root.rootTaskId, release.taskId)\n"),
            (653, 654, ""),
            (710, 711, "                    assertEquals(root.rootTaskId, release.taskId)\n"),
            (718, 719, ""),
            (836, 837, "            assertEquals(root.rootTaskId, facts.single {\n"),
            (838, 839, "            }.taskId)\n"),
            (1396, 1397, "            assertEquals(before, child.receipts.single().pageVersion)\n"),
            (1420, 1421, "            assertEquals(unknownVersion, nextChild.receipts.single().pageVersion)\n"),
            (1442, 1442, "            assertTrue(runtime.isCurrent(root))\n            assertTrue(facts.none { it.kind == RuntimeFactKind.OWNERSHIP_RELEASED })\n"),
            (1443, 1443, "            assertFalse(runtime.isCurrent(root))\n"),
            (1444, 1446, "            assertEquals(\"BUSINESS_RELEASED\", end.reason)\n            assertEquals(root.rootTaskId, end.taskId)\n"),
            (1448, 1449, ""),
            (2196, 2197, ""),
            (2199, 2200, ""),
            (2242, 2243, "            assertFalse(runtime.isCurrent(lease))\n            assertEquals(lease.rootTaskId, late.transactionId)\n"),
        ]),
    "runtime/test/RuntimePageObservationTest.kt": (
        "f161c4247420ee6eaffb1745e733a25e7415f3e183887e30734c99fcbc165de0", "e92acf57640fc2b5c90ef3b36f948d2755663dd3bbf19e3a9a18a489ebdf2bbf", [
            (221, 222, "            assertEquals(RuntimeFactOutcome.SUCCESS, facts.single { it.kind == RuntimeFactKind.PAGE_SNAPSHOT }.outcome)\n"),
            (227, 228, "            assertEquals(RuntimeFactOutcome.SUCCESS, facts.last { it.kind == RuntimeFactKind.PAGE_SNAPSHOT }.outcome)\n"),
            (241, 242, "            assertEquals(RuntimeFactOutcome.SUCCESS, facts.last { it.kind == RuntimeFactKind.PAGE_SNAPSHOT }.outcome)\n"),
            (247, 248, "            val recorded = facts.single { it.kind == RuntimeFactKind.PAGE_SNAPSHOT && it.reason == ReadRejection.BUDGET_NODES.name }\n"),
            (273, 273, "            var nodeQueries = 0\n"),
            (284, 285, "                    if (Thread.currentThread() === caller && armed) {\n                        nodeQueries++\n                        if (boundary == 2) return rejection\n                    }\n"),
            (305, 305, "                assertEquals(if (boundary == 3) 2 else 1, windows)\n                assertEquals(if (boundary == 1) 0 else 1, nodeQueries)\n"),
            (315, 321, ""),
            (358, 359, "            val captured = facts.single { it.kind == RuntimeFactKind.PAGE_SNAPSHOT && it.reason == ReadRejection.EVIDENCE_UNKNOWN.name }\n"),
            (360, 362, "            assertEquals(RuntimeFactOutcome.UNKNOWN, captured.outcome)\n"),
            (363, 364, "            assertTrue(facts.none { it.kind == RuntimeFactKind.PAGE_SNAPSHOT && it.reason == ReadRejection.BUDGET_EXCEEDED.name })\n"),
            (437, 439, ""),
            (471, 473, ""),
            (499, 500, ""),
            (522, 523, ""),
            (866, 867, "                it.reason == \"BUSINESS_RELEASED\" })\n"),
            (1403, 1404, "                it.reason == ReadRejection.NOT_TARGET.name }\n"),
            (1405, 1406, "            assertEquals(\"TREE_TRAVERSAL\", read.value.queryStage)\n            assertEquals(RuntimeFactOutcome.UNKNOWN, snapshotFact.outcome)\n"),
            (1532, 1535, "                it.reason == ReadRejection.STALE.name }\n            assertEquals(result.queryStage, result.value.queryStage)\n            assertEquals(RuntimeFactOutcome.UNKNOWN, snapshotFact.outcome)\n"),
            (2049, 2051, "                assertEquals(lease.rootTaskId, release.taskId)\n                assertEquals(RuntimeFactOutcome.SUCCESS, release.outcome)\n"),
            (2151, 2152, "                    it.reason == \"MAIN_PAGE_CHANGED\" })\n"),
        ]),
}


def apply_current_owner_edits(root, name, table=_CURRENT_OWNER_EDITS):
    import hashlib
    before, after, edits = table[name]
    path = root / name
    assert hashlib.sha256(path.read_bytes()).hexdigest() == before, name
    lines = path.read_text(encoding="utf-8").splitlines(keepends=True)
    for start, end, replacement in reversed(edits):
        assert 0 <= start <= end <= len(lines), (name, start, end)
        lines[start:end] = replacement.splitlines(keepends=True)
    path.write_text("".join(lines), encoding="utf-8")
    assert hashlib.sha256(path.read_bytes()).hexdigest() == after, name


def prepare_integrated_retirement(root, historical_evidence, out):
    """Migrate previously verified actual deletions, not historic source versions."""
    import hashlib
    import zipfile
    assert root.resolve() != ROOT.resolve()
    formal = "e78da355b31326489178350cd2040ebb2b84cbe4"
    historical = "28ca827114cb532195fd3001becb87160df2d931"
    run(root, "git", "merge-base", "--is-ancestor", formal, "HEAD")
    changed = subprocess.check_output(["git", "diff", "--name-only", formal, "HEAD"], cwd=root, text=True).splitlines()
    assert set(changed) <= {".github/workflows/android-build.yml",
                            "docs/tasks/active/observation-system/verify-retirement.py",
                            "docs/audits/AUDIT_CHECKPOINT.md"}
    patch = historical_evidence / "actual-deletion-full.patch"
    evidence = historical_evidence / "final-retirement-evidence.json"
    assert hashlib.sha256(patch.read_bytes()).hexdigest() == "9100038d529d157bee466a36219df6c3d4327f4281e849e8035a93a7d4c8a85f"
    assert hashlib.sha256(evidence.read_bytes()).hexdigest() == "a9032edf7a04e422cf59328de08f6820ffc2595d075f1d283e31cfc801b93a72"
    assert json.loads(evidence.read_text(encoding="utf-8"))["validation_head"] == historical
    out.mkdir(parents=True, exist_ok=True)
    # Capture current source for local anchor verification despite Git DNS failure.
    extensions = {".kt", ".java", ".aidl", ".xml", ".gradle", ".kts", ".yml", ".yaml", ".json",
                  ".toml", ".properties", ".pro", ".cfg", ".txt", ".sh", ".py", ".c", ".cpp", ".h", ".md", ".tsv"}
    tracked = subprocess.check_output(["git", "ls-files", "-z"], cwd=root).decode().split("\0")
    with zipfile.ZipFile(out / "integrated-source-baseline.zip", "w", zipfile.ZIP_DEFLATED) as archive:
        for name in sorted(set(tracked)):
            p = root / name
            if name and p.is_file() and not p.is_symlink() and p.suffix.lower() in extensions:
                archive.write(p, name)

    # Reuse the exact UI deletion that passed on this formal source.
    retire_ui(root)
    ui_paths = {
        "app/src/main/java/com/freedom/MainActivity.kt", "app/src/main/java/com/freedom/ui/UiHost.kt",
        "app/src/main/java/com/freedom/ui/home/HomePage.kt", "app/src/main/java/com/freedom/ui/settings/SettingsMenu.kt",
        "app/src/main/java/com/freedom/ui/floating/FloatingWindowService.kt",
        "app/src/main/res/drawable/ic_floating_export.xml",
    }
    # Preserve local performance logging, old v1 metadata and its optional
    # preference. Only the observation pipe is exclusive to the removed owner.
    plugin = "ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt"
    contract = "ocr-plugin-api/src/main/java/com/freedom/ocr/api/OcrPluginContract.kt"
    relay = "ocr-plugin/src/main/java/com/freedom/ocr/plugin/runtime/OcrPluginDiagnosticRelay.kt"
    ort = "ocr-plugin/src/main/java/com/paddle/ocr/engine/ORTSessionManager.kt"
    performance = "ocr-plugin-api/src/main/java/com/freedom/ocr/api/OcrPerformanceDiagnostics.kt"
    test = "ocr-plugin/src/test/java/com/freedom/ocr/plugin/runtime/OcrPluginRuntimeProtectionTest.kt"
    holder = "ocr-plugin/src/main/java/com/freedom/ocr/plugin/runtime/OcrEngineHolder.kt"
    model = "ocr-plugin/src/main/java/com/freedom/ocr/plugin/model/OcrModelManager.kt"
    for name in (plugin, ort, holder, model):
        edit(root, name, "import com.freedom.ocr.plugin.runtime.OcrPluginDiagnosticRelay as Log", "import android.util.Log")
    edit(root, plugin,
         "                val requestId = options.extras\n"
         "                    ?.getString(OcrPluginContract.EXTRA_DIAGNOSTIC_REQUEST_ID)\n"
         "                    ?.takeIf { it.isNotBlank() }\n"
         "                    ?: nextRequestId(\"aidl\")\n"
         "                Log.withRequest(requestId, options.extras) {",
         "                val requestId = nextRequestId(\"aidl\")\n"
         "                run {")
    edit(root, plugin, "return@withRequest results", "return@run results")
    edit(root, plugin, "                putBoolean(OcrPluginContract.CAPABILITY_DIAGNOSTIC_PIPE, true)\n", "")
    edit(root, plugin, "            return Log.withEngineRequest(requestId) {", "            return run {")
    edit(root, plugin, "return@withEngineRequest", "return@run")
    replace_span(root, ort, "                // Preserve the actual start before entering a possibly blocked native signal.",
                 "                val termination = runCatching { options.setTerminate(true) }")
    for line in (
        '    const val EXTRA_DIAGNOSTIC_REQUEST_ID = "com.freedom.ocr.extra.DIAGNOSTIC_REQUEST_ID"\n',
        '    const val CAPABILITY_DIAGNOSTIC_PIPE = "com.freedom.ocr.capability.DIAGNOSTIC_PIPE"\n',
        '    const val EXTRA_DIAGNOSTIC_WRITE_FD = "com.freedom.ocr.extra.DIAGNOSTIC_WRITE_FD"\n',
    ):
        edit(root, contract, line, "")
    (root / relay).unlink()
    replace_span(root, test,
                 "    @Test\n    fun nativeTerminationStartDoesNotBuildPipeMessageWithoutRequestJournal()",
                 "    @Test\n    fun bundledModelReusesValidFilesAndRepairsSameSizeCorruption()")
    assert (root / performance).is_file()
    service = (root / plugin).read_text(encoding="utf-8")
    for anchor in ("REQUEST_PERFORMANCE", "performanceExtras(runResult, timings)", "EXTRA_INCLUDE_RESULT_PERFORMANCE, true",
                   "if (includeResultPerformance && index == 0)", "includeResultPerformance = false).map", "hostDeadlineElapsedMs"):
        assert anchor in service, anchor
    assert "options.setTerminate(true)" in (root / ort).read_text(encoding="utf-8")
    assert "EXTRA_HOST_REQUEST_DEADLINE_ELAPSED_MS" in (root / contract).read_text(encoding="utf-8")

    # Every remaining historical path is considered. Merge against exact
    # base blobs, never overwrite a conflict with the old version.
    special = ui_paths | {plugin, contract, relay, ort, performance, test, holder, model}
    review = {
        "docs/audits/TEST-OWNERSHIP-LEDGER.json", "docs/audits/AUDIT_REGISTER.md",
        "docs/audits/RESPONSIBILITY_MAP.md", ".github/workflows/android-build.yml",
        "app/src/test/java/com/freedom/RuntimeObservationContractTest.kt",
        "ocr/src/test/java/com/freedom/ocr/OcrHostContractTest.kt",
        "tools/architecture/verify.py", "tools/architecture/test_module_boundaries.py",
    }
    names = [line.split("\t", 2)[2] for line in
             subprocess.check_output(["git", "apply", "--numstat", str(patch)], cwd=root, text=True).splitlines()]
    assert len(names) == len(set(names)) and len(names) >= 60
    clean, conflicts, pending, resolved = [], [], [], []
    def git_bytes(*args):
        return subprocess.run(["git", *args], cwd=root, capture_output=True)
    for name in names:
        if name in special:
            continue
        if name in review:
            pending.append(name)
            continue
        result = git_bytes("apply", "--3way", "--index", "--include=" + name, str(patch))
        if result.returncode == 0:
            clean.append(name)
            continue
        target = out / "conflicts" / name.replace("/", "__")
        target.mkdir(parents=True, exist_ok=True)
        (target / "git-output.txt").write_bytes(result.stdout + result.stderr)
        for label, revision in (("base", ":1:"), ("current", ":2:"), ("desired", ":3:")):
            blob = git_bytes("show", revision + name)
            if blob.returncode == 0:
                (target / (label + ".txt")).write_bytes(blob.stdout)
        p = root / name
        if p.is_file():
            (target / "merge-attempt.txt").write_bytes(p.read_bytes())
        (target / "unmerged.txt").write_bytes(git_bytes("ls-files", "-u", "--", name).stdout)
        if name in _RUNTIME_OWNER_CONFLICTS:
            run(root, "git", "restore", "--source=HEAD", "--staged", "--worktree", "--", name)
            apply_current_owner_edits(root, name, _RUNTIME_OWNER_EDITS)
            run(root, "git", "add", "--", name)
            resolved.append(name)
            continue
        if name in _CURRENT_OWNER_CONFLICTS:
            run(root, "git", "restore", "--source=HEAD", "--staged", "--worktree", "--", name)
            apply_current_owner_edits(root, name)
            run(root, "git", "add", "--", name)
            resolved.append(name)
            continue
        if name in _REVIEWED_CONFLICTS:
            resolve_reviewed_conflict(root, name)
            resolved.append(name)
            continue
        run(root, "git", "restore", "--source=HEAD", "--staged", "--worktree", "--", name)
        conflicts.append(name)
    assert set(resolved) == set(_REVIEWED_CONFLICTS) | set(_CURRENT_OWNER_CONFLICTS) | set(_RUNTIME_OWNER_CONFLICTS), resolved
    assert not conflicts, conflicts
    finish_reviewed_migrations(root)
    for name in _CURRENT_OWNER_EDITS:
        if name not in _CURRENT_OWNER_CONFLICTS:
            apply_current_owner_edits(root, name)
            if name in pending:
                pending.remove(name)
    for name in _RUNTIME_OWNER_EDITS:
        if name not in _RUNTIME_OWNER_CONFLICTS:
            apply_current_owner_edits(root, name, _RUNTIME_OWNER_EDITS)
    for name in _RUNTIME_SCALAR_EDITS:
        apply_current_owner_edits(root, name, _RUNTIME_SCALAR_EDITS)
    for name in _RUNTIME_FINAL_SCALAR_EDITS:
        apply_current_owner_edits(root, name, _RUNTIME_FINAL_SCALAR_EDITS)
    # No archive wait/driver/physical segment publishing is left on the actual
    # production paths; mixed archive tests and architecture gates remain pending.
    for name in _RUNTIME_OWNER_EDITS:
        source = (root / name).read_text(encoding="utf-8")
        assert not re.search(r"\b(?:reportWaitFact|onReceiptWaitStarted|runtimeArchiveFactSink|gestureSegmentSink|onSegmentFact)\b|RuntimeFactKind\.(?:WAIT_STARTED|WAIT_ENDED|EXECUTION_STARTED|EXECUTION_ENDED|ACTION_RECEIPT_WAIT_STARTED)\b", source), name
    print("Runtime actual deletion verified: 2 conflicts, 12 related files; real authority/driver/receipt paths preserved; compile and final residual checks pending", flush=True)
    manager = (root / "ocr/src/main/java/com/freedom/ocr/OcrManager.kt").read_text(encoding="utf-8")
    for anchor in ("operationGate.acquire(0L)", "operationGate.launchOwned",
                   "awaitOcrOperation(physical, token, hostDeadlineElapsedMs", "transfer.finish()",
                   "callLease.close()", "ocrPhysicalFailureAfterCancellation(caught)",
                   "reconnectVerified = true", "activeRequestGeneration != requestGeneration"):
        assert anchor in manager, anchor
    assert not re.search(r"\b(?:diagnosticSink|emitFact|emitDiagnostic|diagnosticReporter|OcrPluginDiagnosticChannel|pendingRecoveryRegistrationGeneration|pendingRecoveryProxyGeneration|attemptsUsed)\b", manager)
    print("Reviewed current host/OCR/runtime owners; all 16 three-way conflicts resolved; final semantic and regression gates pending", flush=True)
    assert not git_bytes("ls-files", "-u").stdout
    (out / "migration-report.json").write_text(json.dumps({
        "formal_head": formal, "historical_verified_head": historical,
        "actual_historical_patch_sha256": hashlib.sha256(patch.read_bytes()).hexdigest(),
        "clean_transplants": clean, "conflicts": conflicts,
        "reviewed_conflicts_resolved": resolved,
        "current_owner_adaptations": sorted(_CURRENT_OWNER_EDITS),
        "runtime_owner_adaptations": sorted(_RUNTIME_OWNER_EDITS),
        "retired_runtime_scalar_projections": ["windowId", "windowRevision", "obstruction", "parentTransactionId", "childResultStatus", "gestureStatus", "pageVersion", "businessId", "roundOutcome", "queryStage", "pageReadBoundary"],
        "remaining_semantic_residue": ["RuntimeFact scalar projection retired; remaining release(lease, roundOutcome) argument and caller-only computation must be reviewed without deleting real business closure/checkpoint or roundOutcomeOnHandoff callback effects.",
                                        "OCR host optional diagnostic callback/string work and mixed test equivalence need final check.",
                                        "Final app mixed tests, ledger, architecture and workflow must be adapted and actually run."],
        "ocr_exclusive_cases_pending_ledger_retirement": [
            "pluginPipeIdentityCannotOverrideOriginalHostRequestOrAttempt",
            "emptyResultWirePreservesBoundedStageMetricsWithoutRawContent",
            "pluginDeadlineWirePreservesActualClocksWithoutRawContent",
            "terminationStartWireIsEvidenceEvenWithoutNativeSignalReturn",
            "diagnosticFactsKeepRequestIdentityAndDropRawFailureText",
            "lateRequestDiagnosticsCannotBorrowNewCorrelation",
            "diagnosticDrainKeepsElapsedTimeAndStopsAtTerminalFrame",
            "diagnosticDrainReportsMissingTerminalAndRejectedFrames",
            "managementBindFactsRetainOnlyAllowedFields",
            "bindingFactsRetainExactInstallationAndRegistrationIdentityWithoutRawText"],
        "reviewed_dependent_adaptations": [
            "input/test/TextInputTest.kt", "accessibility/event/AccessibilityEventDispatcher.kt",
            "accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityEventDispatcherTest.kt"],
        "explicit_semantic_adaptations": sorted(special),
        "manual_assertion_and_gate_review": pending,
        "status": "MIGRATION_REVIEW_REQUIRED",
        "limitations": ["Clean Git merge is not semantic or assertion equivalence.",
                        "No full T14 verdict, no formal branch changes, no device evidence."]
    }, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("T14 migration evidence: clean:", len(clean), "conflicts:", len(conflicts),
          "manual review:", len(pending), flush=True)
    print("Unresolved paths:", *conflicts, *pending, sep="\n", flush=True)
    (out / "migration-candidate.patch").write_bytes(
        subprocess.check_output(["git", "diff", "HEAD"], cwd=root))
    run(root, "git", "diff", "--check", "HEAD")
    print("OBS_T14_MIGRATION_EVIDENCE_READY (NOT full T14)", flush=True)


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
                 "        OcrManager.shared(this, BuildConfig.VERSION_CODE.toLong(), uiSink = { event ->\n"
                 "            val messageGeneration = ocrMessageGeneration(event)\n"
                 "            val scope = parseFloatingScope(event.diagnosticScope, messageGeneration)\n"
                 "                ?: messageGeneration?.let { FloatingFactScope(it) }\n"
                 "            publishFloating(scope?.copy(requestId = event.requestId), \"ocr.host\", event.code,\n"
                 "                event.failureKind?.name, event.nature.toSourceEventNature(),\n"
                 "                normalEvidence = event.result in setOf(\"SUCCESS\", \"EMPTY\", \"EMPTY_RESULT\") &&\n"
                 "                    event.code.startsWith(\"OCR_CLIENT_REQUEST_\"))\n"
                 "        })\n"
                 "    }\n\n")
    replace_span(root, app, "    private val aiOwner: AiModelSystem", "    /** Process-owned conversation storage.",
                 "    private val aiOwner: AiModelSystem by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {\n"
                 "        AiModelSystem.forProcess(this, uiSink = { fact ->\n"
                 "            val origin = parseFloatingScope(fact.diagnosticScope)\n"
                 "            publishFloating(origin?.copy(actionId = fact.requestDigest),\n"
                 "                \"ai.generation\", if (fact.transportStage) \"MODEL_TRANSPORT_STAGE\" else \"MODEL_ATTEMPT\",\n"
                 "                fact.code, fact.nature.toSourceEventNature(),\n"
                 "                normalEvidence = fact.normalProgressEvidence)\n"
                 "        })\n"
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
                 "        createMessageTransaction(\n            runtimeImpl, runtimeImpl, textInput, aiOwner, conversationData, ocrOwner, target,",
                 "    /** Called only by an admitted main business,",
                 "        createMessageTransaction(\n"
                 "            runtimeImpl, runtimeImpl, textInput, aiOwner, conversationData, ocrOwner, target,\n"
                 "            uiSink = { fact ->\n"
                 "                val origin = parseFloatingScope(fact.diagnosticScope, fact.generation, fact.transactionId)\n"
                 "                val scope = origin ?: FloatingFactScope(fact.generation, fact.taskDigest, fact.transactionId)\n"
                 "                publishFloating(scope, \"message.transaction\", fact.outcome?.name ?: \"FRAME_EVIDENCE\",\n"
                 "                    fact.reason, SourceEventNature.NORMAL, normalEvidence = true)\n"
                 "            }\n"
                 "        )\n\n")
    app_path = root / app
    source = app_path.read_text(encoding="utf-8")
    anchor = "        val observation = observationOwner"
    assert source.count(anchor) == 1
    end = "    }\n\n\n}"
    assert source.count(end) == 1
    replacement = (
        "        runtimeImpl.installRuntimeFactSink(uiSink = { fact ->\n"
        "            publishRuntimeVisual(fact, SourceEventNature.valueOf(fact.nature.name))\n"
        "        })\n"
        "        AccessibilityAccess.installDiagnosticSink(onConnectionChanged = {\n"
        "            FloatingWindowService.feedbackChanged()\n"
        "            onAccessibilityConnectionChanged?.invoke()\n"
        "        })\n"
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
internal fun parseFloatingScope(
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
    if (parts[2].toLongOrNull()?.let { it > 0 } != true) return null
    return parts[1].toLongOrNull()?.takeIf { it >= 0 }
}
"""
    app_path.write_text(source, encoding="utf-8")
    # Keep the independent producer-identity assertions against the retained UI parser.
    floating_test = "app/src/test/java/com/freedom/ui/floating/FloatingWindowContractTest.kt"
    edit(root, floating_test, "import com.freedom.parseRoundScope", "import com.freedom.parseFloatingScope")
    edit(root, floating_test, "parseRoundScope(value, generation, transaction)?.scope",
         "parseFloatingScope(value, generation, transaction)")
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
         '        assert "onConnectionChanged = {" in host and "onAccessibilityConnectionChanged?.invoke()" in host\n'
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
        self.assertIn("onConnectionChanged = {", host)
        self.assertIn("onAccessibilityConnectionChanged?.invoke()", host)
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
                          r"EXTRA_DIAGNOSTIC_REQUEST_ID|EXTRA_INCLUDE_RESULT_PERFORMANCE)\b")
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
                                 r"CAPABILITY_DIAGNOSTIC_PIPE|EXTRA_DIAGNOSTIC_WRITE_FD|EXTRA_DIAGNOSTIC_REQUEST_ID|EXTRA_INCLUDE_RESULT_PERFORMANCE",
                                 file.read_text(encoding="utf-8"))
            assert not match, f"OBS dependency residue: {name}: {match.group(0)}"
    app_host = (root / "app/src/main/java/com/freedom/FreedomApplication.kt").read_text(encoding="utf-8")
    assert app_host.count("AccessibilityAccess.installDiagnosticSink") == 1
    assert "onConnectionChanged = {" in app_host and "onAccessibilityConnectionChanged?.invoke()" in app_host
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
    raise AssertionError("Full strict T14 is not yet migrated: first UI subphase only; no full PASS")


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
