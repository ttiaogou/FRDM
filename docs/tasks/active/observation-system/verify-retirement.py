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


def retire(root):
    # Worktree only: remove the module and real composition/diagnostic call sites.
    # Keep every non-observation owner, UI lifecycle, permission and OCR entry.
    shutil.rmtree(root / "observation")
    edit(root, "settings.gradle.kts", ', ":observation"', "")
    edit(root, "app/build.gradle", "    implementation project(':observation')\n", "")

    activity = "app/src/main/java/com/freedom/MainActivity.kt"
    replace_span(root, activity, "    private var observation:", "    private var uiHost:")
    replace_span(root, activity, "        observation = try",
                 '        awaitingOverlayPermission = savedInstanceState?.getBoolean("awaiting_overlay_permission") == true')
    edit(root, activity, "            onExport = ::exportObservation,\n", "")
    host = "app/src/main/java/com/freedom/ui/UiHost.kt"
    edit(root, host, "    onExport: () -> Unit,\n", "")
    edit(root, host, "            onOpenExport = onExport,\n", "")
    home = "app/src/main/java/com/freedom/ui/home/HomePage.kt"
    edit(root, home, "    private val onOpenExport: (() -> Unit)? = null,\n", "")
    replace_span(root, home, "            val export = ImageView(context).apply {",
                 "    private fun targetSection(): View =", "        }\n\n")
    replace_span(root, activity, "            onUiEvent = { event, success, detail ->",
                 "            onOcrImagePicker =", "            onUiEvent = { _, _, _ -> },\n")
    replace_span(root, activity, "        // Activity recreation is not a process exit;",
                 "        super.onDestroy()")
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
                                         "private const val EXPORT_REQUEST", "private val EXPORT_NAME")))

    app = "app/src/main/java/com/freedom/FreedomApplication.kt"
    app_path = root / app
    original_app = app_path.read_text(encoding="utf-8")
    # These exact source callbacks now have a non-observation consumer. Delete only
    # recording/encoding/scene setup after their existing UI projection.
    replace_span(root, app, "    internal fun reportFloating(", "    private lateinit var runtimeImpl:")
    edit(root, app, '        val observation = runCatching { Observation.forProcess(File(filesDir, "observation")) }.getOrNull()\n', "")
    edit(root, app, "                val occurredAt = System.nanoTime()\n                val nonFaultNature = ocrNonFaultNature(event)",
         "                val nonFaultNature = ocrNonFaultNature(event)")
    replace_span(root, app, "                if (observation != null) {\n                    ocrObservationRecords(event)",
                 "            }\n            Unit\n        }\n    }\n\n    /** One process-owned AI boundary;")
    replace_span(root, app, '            val observation = Observation.forProcess(File(filesDir, "observation"))\n            val record = ObservationRecord(',
                 "\n        }\n    }\n\n    /** Process-owned conversation storage.")
    replace_span(root, app, "    private val conversationData: ConversationData", "    private val textInput",
                 "    private val conversationData: ConversationData by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {\n"
                 "        ConversationData.forProcess(this)\n    }\n\n")
    replace_span(root, app, "            onStarted = { scope, requestId, expectedLength ->",
                 "            onSegmentConfirmed = {")
    edit(root, app, '                Observation.forProcess(File(filesDir, "observation"))?.submit(\n'
         '                    inputObservationRecord(scope, requestId, expectedLength, confirmedLength, attempted, false)\n                )\n', "")
    edit(root, app, "                val occurredAt = System.nanoTime()\n                publishFloating(parseRoundScope(scope)",
         "                publishFloating(parseRoundScope(scope)")
    replace_span(root, app, "                val record = inputObservationRecord(scope, requestId, expectedLength, result.confirmedUtf16Length,",
                 "            })\n    }")
    replace_span(root, app, '            val source = Observation.forProcess(File(filesDir, "observation"))\n            if (outcome == null)',
                 "    /** Called only by an admitted main business,", "        }\n\n")
    replace_span(root, app, "        val observation = try", "        runtimeImpl.installObservationSink { fact ->")
    replace_span(root, app, "            val source = observation ?: return@installObservationSink",
                 "        AccessibilityAccess.installDiagnosticSink { fact ->", "        }\n")
    replace_span(root, app, "            val source = observation ?: return@installDiagnosticSink",
                 "private fun ScreenBounds.toObservationBounds()", "        }\n    }\n}\n\n")
    replace_span(root, app, "private fun ScreenBounds.toObservationBounds()", "private fun sourceNature(")
    replace_span(root, app, "internal fun ObservationRecord.inRound(", "private fun ocrNonFaultNature(")
    source = app_path.read_text(encoding="utf-8")
    anchor = "internal fun ocrObservationRecord(event:"
    assert source.count(anchor) == 1
    app_path.write_text(source[:source.index(anchor)].rstrip() + "\n", encoding="utf-8")
    strip_lines(root, app, lambda line:
                line.startswith("import com.freedom.observation.") or
                line.startswith(("import java.io.File", "import com.freedom.accessibility.api.AccessibilityFaultScreenshot",
                                 "import com.freedom.accessibility.api.AccessibilityFaultContext",
                                 "import com.freedom.accessibility.api.readFaultScreenshot",
                                 "import com.freedom.accessibility.api.AccessibilityFaultNodes",
                                 "import com.freedom.accessibility.api.readFaultNodes",
                                 "import com.freedom.accessibility.api.AccessibilityReadResult",
                                 "import com.freedom.accessibility.api.NodeSnapshot",
                                 "import com.freedom.accessibility.api.ScreenBounds",
                                 "import com.freedom.runtime.api.PageSnapshot",
                                 "import com.freedom.runtime.api.RuntimeRoundOutcome",
                                 "import com.freedom.conversation.api.DataFactKind")))
    detached_app = app_path.read_text(encoding="utf-8")
    # All original visual dispatches and runtime lifecycle wiring survive verbatim.
    # Do not invent an alternative producer, observation shim, or test-only UI.
    for start, end in (
        ("    private val floatingFeedback = FloatingRunFeedback()", "    internal fun isRunningFromFloating()"),
        ("private fun sourceNature(", "internal fun ObservationRecord.inRound("),
    ):
        original = original_app[original_app.index(start):original_app.index(end)]
        assert original in detached_app, f"Visual projection changed during removal: {start}"
    for line in original_app.splitlines():
        if any(marker in line for marker in (
            "publishFloating(", "publishRuntimeVisual(", "FloatingWindowService.feedbackChanged()",
            "onAccessibilityConnectionChanged?.invoke()", "runtimeImpl.installObservationSink { fact ->",
            "AccessibilityAccess.installDiagnosticSink { fact ->",
        )):
            assert original_app.count(line) == detached_app.count(line), f"Lost source fact route: {line}"
    assert "runtimeImpl.installObservationSink { fact ->" in detached_app
    assert "AccessibilityAccess.installDiagnosticSink { fact ->" in detached_app

    floating = "app/src/main/java/com/freedom/ui/floating/FloatingWindowService.kt"
    floating_path = root / floating
    original_floating = floating_path.read_text(encoding="utf-8")
    replace_span(root, floating, "    private fun report(", "    companion object")
    strip_lines(root, floating, lambda line: line.strip().startswith('report("'))
    retained_floating = floating_path.read_text(encoding="utf-8")
    projection_anchor = "internal class FloatingRunFeedback {"
    assert original_floating.split(projection_anchor)[1] == retained_floating.split(projection_anchor)[1]
    assert "REFRESH_MS" not in retained_floating
    assert "FloatingWindowService.feedbackChanged()" in detached_app
    assert "floatingPresentation()" in retained_floating and "stopFromFloating()" in retained_floating
    assert "import com.freedom.FreedomApplication" in retained_floating
    print("OBS T14 original UI source-fact dispatch and presentation retained", flush=True)

    # In the detached copy only, remove the assertion requiring the removed module
    # and its installation. Keep all other gates, including negative observation
    # dependency fixtures, actual registered tests and module graph checks.
    gate = "tools/architecture/verify.py"
    edit(root, gate, "    observation(root)\n", "")
    edit(root, gate,
         'assert "AccessibilityAccess.installDiagnosticSink" in host and "Observation.forProcess(" in host and ".submit(ObservationRecord(" in host',
         'assert "AccessibilityAccess.installDiagnosticSink" in host and "runtimeImpl.installObservationSink" in host and "publishRuntimeVisual(" in host')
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
    ledger = root / "docs/audits/TEST-OWNERSHIP-LEDGER.json"
    data = json.loads(ledger.read_text(encoding="utf-8"))
    # The real Incident-lock integration case requires the physically deleted
    # Observation implementation. It already passed in the full baseline CI.
    # Do not substitute a fake Incident, or remove unrelated runtime tests.
    incident_test = "app/src/test/java/com/freedom/RuntimeObservationContractTest.kt"
    incident_case = "runtimeStopRestartAndNewExecutionDoNotAwaitIncidentAssociation"
    incident_entries = [entry for entry in data["gradle"] if entry["path"] == incident_test]
    assert len(incident_entries) == 1
    assert incident_entries[0]["owner"] == "B05" and incident_entries[0]["cases"] == [incident_case]
    incident_source = (root / incident_test).read_text(encoding="utf-8")
    assert re.findall(r"@Test\s+fun\s+(\w+)\s*\(", incident_source) == [incident_case]
    assert "import com.freedom.observation.api.Observation" in incident_source
    (root / incident_test).unlink()
    print("OBS T14 removed Incident integration case requiring deleted implementation:", incident_case, flush=True)
    data["gradle"] = [entry for entry in data["gradle"]
                      if not entry["path"].startswith("observation/") and entry["path"] != incident_test]
    entries = [entry for entry in data["gradle"] if entry["path"] == ocr_test]
    assert len(entries) == 1
    registered = entries[0]["cases"]
    assert observation_cases <= set(registered), "Unregistered observation test removal"
    entries[0]["cases"] = [case for case in registered if case not in observation_cases]
    assert "successfulEmptyOcrResultRemainsDistinctFromFailure" in entries[0]["cases"]
    assert len(entries[0]["cases"]) == len(registered) - len(observation_cases)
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
                          r"\b(?:readFaultScreenshot|readFaultNodes|reportFloating)\s*\(")
    for name in verify.tracked_paths(root):
        if name.startswith(("docs/", "tools/architecture/")):
            continue
        file = root / name
        if not file.is_file():
            continue
        if verify.test_source(name):
            if file.suffix in {".kt", ".java"}:
                assert not re.search(r"com\.freedom\.observation\b|\b(?:ocrObservationRecord|ocrObservationRecords)\s*\(", file.read_text(encoding="utf-8")), \
                    f"OBS retained test dependency residue: {name}"
            continue
        if name.startswith("app/src/main/") and file.suffix in {".kt", ".java"}:
            assert not residual.search(file.read_text(encoding="utf-8")), f"OBS host residue: {name}"
        if file.suffix in {".kt", ".java", ".xml", ".gradle", ".kts", ".yml"}:
            assert not re.search(r"com\.freedom\.observation\b|:observation\b", file.read_text(encoding="utf-8")), \
                f"OBS dependency residue: {name}"
    print("OBS retirement reverse scan PASS", flush=True)
    run(root, sys.executable, "-m", "unittest", "discover", "-s", "tools/architecture", "-p", "test_*.py", "-v")
    run(root, sys.executable, "tools/architecture/verify.py")
    # Validate the exact retained UI suite before starting the expensive build.
    # Other files may register multiple suites instead of a top-level "suite".
    floating_test_path = "app/src/test/java/com/freedom/ui/floating/FloatingWindowContractTest.kt"
    suite = "com.freedom.ui.floating.FloatingWindowContractTest"
    floating_tests = [entry for entry in data["gradle"] if entry["path"] == floating_test_path]
    assert len(floating_tests) == 1
    assert floating_tests[0]["suite"] == suite
    registered_visual = set(floating_tests[0]["cases"])
    expected_visual = {
        "presentationUsesBindingAndOnlyCurrentRunNormalEvidence",
        "allNonNormalNaturesHoldAttentionUntilTheirOwnScopeEnds",
        "seriesAndActionClosuresRequireExactSourceAndScope",
        "unscopedAndOverflowAttentionAreRetainedUntilStop",
    }
    assert expected_visual <= registered_visual
    assert len(registered_visual) == len(floating_tests[0]["cases"])
    print("OBS T14 retained floating visual registration:", sorted(registered_visual), flush=True)
    tasks = sorted({f":{Path(module).name}:{report.split('/')[-1]}"
                    for entry in data["gradle"]
                    for module, report in [entry["report"].split("/build/", 1)]})
    run(root, "gradle", "--no-daemon", "--build-cache",
        f"-PfreedomOcrCacheDir={Path.home() / '.cache/freedom-ocr'}",
        *tasks, ":app:assembleDebug", ":ocr-plugin:assembleDebug")
    run(root, sys.executable, "tools/architecture/verify.py", "--gradle-results")
    run(root, sys.executable, "tools/architecture/verify.py", "--compile-boundary-probe")
    # The unified evidence gate above checks all registered cases, including
    # this entire suite: actual execution, exact identity, no duplicates,
    # failures, errors, skips, or missing cases. Do not parse it a second time.
    print("OBS T14 floating visual cases PASS:", sorted(registered_visual), flush=True)
    apks = list((root / "app/build/outputs/apk/debug").glob("*.apk"))
    assert len(apks) == 1
    run(root, sys.executable, "tools/architecture/verify.py", "--apk", str(apks[0]))
    import zipfile
    with zipfile.ZipFile(apks[0]) as archive:
        dex = [name for name in archive.namelist() if re.fullmatch(r"classes\d*\.dex", name)]
        assert dex, "No DEX evidence"
        for name in dex:
            assert b"Lcom/freedom/observation/" not in archive.read(name), "Observation remains in APK"
    print("OBS_T14_VISUAL_PASS: physical deletion, unchanged source dispatch, retained UI regressions, APK DEX and reverse scan", flush=True)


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
