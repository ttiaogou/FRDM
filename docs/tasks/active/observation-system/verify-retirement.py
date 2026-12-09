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


def cut(root, name, start, end):
    path = root / name
    source = path.read_text(encoding="utf-8")
    a = source.index(start)
    b = source.index(end, a + len(start))
    path.write_text(source[:a] + source[b:], encoding="utf-8")


def retire(root):
    # All edits below are confined to the detached deletion simulation.
    shutil.rmtree(root / "observation")
    edit(root, "settings.gradle.kts", ', ":observation"', "")
    edit(root, "app/build.gradle", "    implementation project(':observation')\n", "")

    activity = "app/src/main/java/com/freedom/MainActivity.kt"
    strip_lines(root, activity, lambda line: line.startswith("import com.freedom.observation.") or
                line.startswith(("import android.provider.DocumentsContract", "import java.io.File",
                                 "import java.security.MessageDigest")))
    cut(root, activity, "    private var observation:", "    @Volatile private var foregroundResumed")
    cut(root, activity, "        observation = try", "        awaitingOverlayPermission = savedInstanceState")
    cut(root, activity, "        // Activity recreation is not a process exit;", "        super.onDestroy()")
    cut(root, activity, "    private fun lifecycleEvent(", "    override fun onSaveInstanceState(")
    cut(root, activity, "    private fun uiEvent(", "    override fun onActivityResult(")
    cut(root, activity, "        if (requestCode != EXPORT_REQUEST", "    private fun launchOcrImagePicker(")
    edit(root, activity, "    private fun launchOcrImagePicker()", "    }\n\n    private fun launchOcrImagePicker()")
    cut(root, activity, "    private fun copyAndVerifyExport(", "    companion object {")
    cut(root, activity, "            onUiEvent = { event, success, detail ->", "            onOcrImagePicker = ")
    edit(root, activity, "            onOcrImagePicker = ", "            onUiEvent = { _, _, _ -> },\n            onOcrImagePicker = ")
    edit(root, activity, "if (action == FloatingWindowService.ACTION_EXPORT || action == FloatingWindowService.ACTION_INSPECT)",
         "if (action == FloatingWindowService.ACTION_INSPECT)")
    strip_lines(root, activity, lambda line: line.strip().startswith((
        "lifecycleEvent(", "else uiEvent(", "uiEvent(", "destroyed = true",
        "outState.putBoolean(\"choosing_export_path\"", "onExport = ::exportObservation",
        "private const val EXPORT_REQUEST", "private val EXPORT_NAME")))

    host = "app/src/main/java/com/freedom/FreedomApplication.kt"
    strip_lines(root, host, lambda line: line.startswith("import com.freedom.observation.") or
                line.startswith(("import com.freedom.accessibility.api.AccessibilityReadResult",
                                 "import com.freedom.accessibility.api.AccessibilityFaultScene",
                                 "import com.freedom.accessibility.api.readFaultScene",
                                 "import com.freedom.accessibility.api.NodeSnapshot",
                                 "import com.freedom.accessibility.api.ScreenBounds",
                                 "import com.freedom.accessibility.api.AccessibilityDiagnosticKind",
                                 "import com.freedom.conversation.api.DataFactKind",
                                 "import com.freedom.transactions.message.MessageOutcome",
                                 "import com.freedom.runtime.api.RuntimeFact",
                                 "import com.freedom.runtime.api.RuntimeRoundOutcome",
                                 "import com.freedom.ocr.OcrDiagnosticEvent",
                                 "import java.io.File")))
    cut(root, host, "    internal fun reportFloating(", "    private lateinit var runtimeImpl")
    cut(root, host, "        val observation = runCatching { Observation.forProcess(", "    /** One process-owned AI boundary")
    edit(root, host, "    /** One process-owned AI boundary",
         "        OcrManager.shared(this, BuildConfig.VERSION_CODE.toLong())\n    }\n\n    /** One process-owned AI boundary")
    cut(root, host, "        AiModelSystem.forProcess(this) { fact ->", "    /** Process-owned conversation storage.")
    edit(root, host, "    /** Process-owned conversation storage.",
         "        AiModelSystem.forProcess(this)\n    }\n\n    /** Process-owned conversation storage.")
    cut(root, host, "        ConversationData.forProcess(this) { fact ->", "    private val textInput")
    edit(root, host, "    private val textInput", "        ConversationData.forProcess(this)\n    }\n\n    private val textInput")
    cut(root, host, "        createMessageTransaction(runtimeImpl, runtimeImpl, textInput, aiOwner, conversationData, ocrOwner, target) { fact ->",
        "    /** Called only by an admitted main business")
    edit(root, host, "    /** Called only by an admitted main business",
         "        createMessageTransaction(runtimeImpl, runtimeImpl, textInput, aiOwner, conversationData, ocrOwner, target)\n\n    /** Called only by an admitted main business")
    file = root / host
    source = file.read_text(encoding="utf-8")
    anchor = "        val observation = try"
    assert source.count(anchor) == 1, "OBS retirement host sink anchor changed"
    file.write_text(source[:source.index(anchor)].rstrip() + "\n    }\n}\n", encoding="utf-8")

    ui = "app/src/main/java/com/freedom/ui/UiHost.kt"
    strip_lines(root, ui, lambda line: line.strip() in {
        "import com.freedom.ui.export.ExportPreview", "private val onExport: () -> Unit,",
        "onOpenExport = { showExport() },", "FloatingWindowService.ACTION_EXPORT -> showExport()"})
    cut(root, ui, "    private fun showExport()", "    fun onOcrImageSelected(")

    floating = "app/src/main/java/com/freedom/ui/floating/FloatingWindowService.kt"
    edit(root, floating,
         '            addAction(\n                R.drawable.ic_floating_export, "采集与导出", UiColors.floatingExportStart,\n'
         '                UiColors.floatingExportEnd, 1, ACTION_EXPORT\n            )\n', "")
    cut(root, floating, "    private fun report(", "    companion object {")
    strip_lines(root, floating, lambda line: line.strip().startswith((
        "import com.freedom.FreedomApplication", 'report("', "const val ACTION_EXPORT =")))

    # Keep every standalone OCR test, including the independent assertion in the mixed test.
    # Only assertions on the physically removed observation integration leave the scratch ledger.
    test = "app/src/test/java/com/freedom/ui/ocr/OcrPreviewScreensContractTest.kt"
    removed_cases = {
        "observationKeepsFailureCancellationAndIncompleteDiagnosticsDistinct",
        "messageOcrEvidenceCorrelatesExactOriginatingPageWithoutAttributingManagementCalls",
        "completePerformanceFactsFitExistingObservationAndPreserveRequestIdentity",
        "observationReceivesOnlyStructuredOcrFactsAndNoBusinessContext",
        "structuredOcrDiagnosticIsVisibleThroughExistingObservationExport",
        "managementBindFactsAreAcceptedByExistingObservation",
        "ocrRelativeTimingAndStateSequencePassWithoutRelaxingPrivacy",
    }
    file = root / test
    source = file.read_text(encoding="utf-8")
    for case in sorted(removed_cases):
        pattern = r"^    @Test\n    fun " + re.escape(case) + r"\(\) \{\n[\s\S]*?^    \}\n\n"
        source, count = re.subn(pattern, "", source, flags=re.M)
        assert count == 1, f"OBS retirement test anchor changed: {case}"
    start = "        val empty = ocrObservationRecord("
    end = "    }\n\n    @Test\n    fun renderedResultsIncludeTextConfidenceAndCoordinates"
    assert source.count(start) == 1 and source.count(end) == 1, "OBS mixed OCR test anchor changed"
    a = source.index(start)
    b = source.index(end, a)
    source = source[:a] + source[b:]
    anchor = "    /** Test-only isolation:"
    assert source.count(anchor) == 1, "OBS test helper anchor changed"
    source = source[:source.index(anchor)].rstrip() + "\n}\n"
    source = "".join(line for line in source.splitlines(keepends=True)
                     if not line.startswith(("import com.freedom.observation.", "import com.freedom.ocrObservation",
                                             "import com.freedom.ocr.OcrDiagnosticEvent",
                                             "import com.freedom.ocr.api.OcrPerformanceDiagnostics",
                                             "import java.nio.file.Files", "import java.util.concurrent.",
                                             "import java.util.zip.ZipFile")))
    file.write_text(source, encoding="utf-8")

    gate = "tools/architecture/verify.py"
    edit(root, gate, "    observation(root)\n", "")
    # ACC service/gesture, runtime and all remaining guards still run.
    edit(root, gate, 'assert "AccessibilityAccess.installDiagnosticSink" in host and "Observation.forProcess(" in host and ".submit(ObservationRecord(" in host',
         'assert "AccessibilityAccess.client(" in host and "PublicRuntimeImpl(" in host')
    ledger = root / "docs/audits/TEST-OWNERSHIP-LEDGER.json"
    data = json.loads(ledger.read_text(encoding="utf-8"))
    data["gradle"] = [entry for entry in data["gradle"] if not entry["path"].startswith("observation/")]
    entry, = [item for item in data["gradle"] if item["path"] == test]
    assert removed_cases <= set(entry["cases"]), "OBS test ledger anchor changed"
    entry["cases"] = [case for case in entry["cases"] if case not in removed_cases]
    ledger.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    workflow = root / ".github/workflows/android-build.yml"
    source = workflow.read_text(encoding="utf-8")
    source = re.sub(r" :observation:[A-Za-z0-9_]+(?: --rerun)?", "", source)
    source = "".join(line for line in source.splitlines(keepends=True) if "observation/build/" not in line)
    start = source.index("      - name: OBS isolated retirement build and regression")
    end = source.index("      - name: DB isolated retirement build and regression", start)
    workflow.write_text(source[:start] + source[end:], encoding="utf-8")
    strip_lines(root, "docs/audits/RESPONSIBILITY_MAP.md", lambda line: line.startswith("| observation/"))
    strip_lines(root, "docs/audits/AUDIT_REGISTER.md", lambda line: line.startswith("| MAIN-OBS-001 |"))

    run(root, "git", "add", "-A")
    residual = re.compile(r"com[./]freedom[./]observation\b|\bObservation\.forProcess\s*\(|\bObservationRecord\s*\(|:observation:|['\"]:observation['\"]")
    for name in verify.tracked_paths(root):
        # The retained architecture fixtures deliberately contain negative OBS examples.
        # All actual Kotlin/Java sources (including tests), resources and build wiring are scanned.
        if name.startswith(("docs/", "tools/architecture/")) or not name.endswith(
                (".kt", ".java", ".xml", ".gradle", ".kts", ".yml", ".json")):
            continue
        file = root / name
        if file.is_file():
            assert not residual.search(file.read_text(encoding="utf-8")), f"OBS retirement residue: {name}"
    print("OBS retirement reverse scan PASS", flush=True)
    run(root, sys.executable, "-m", "unittest", "discover", "-s", "tools/architecture", "-p", "test_*.py", "-v")
    run(root, sys.executable, "tools/architecture/verify.py")
    tasks = sorted({f":{Path(module).name}:{report.split('/')[-1]}"
                    for item in data["gradle"]
                    for module, report in [item["report"].split("/build/", 1)]})
    run(root, "gradle", "--no-daemon", "--rerun-tasks",
        f"-PfreedomOcrCacheDir={Path.home() / '.cache/freedom-ocr'}",
        *tasks, ":app:assembleDebug", ":ocr-plugin:assembleDebug")
    run(root, sys.executable, "tools/architecture/verify.py", "--gradle-results")
    apk = root / "app/build/outputs/apk/debug/app-debug.apk"
    run(root, sys.executable, "tools/architecture/verify.py", "--apk", str(apk))
    import zipfile
    with zipfile.ZipFile(apk) as archive:
        dex = [name for name in archive.namelist() if re.fullmatch(r"classes\d*\.dex", name)]
        assert dex, "No DEX evidence"
        for name in dex:
            assert b"Lcom/freedom/observation/" not in archive.read(name), "Observation remains in APK"
    print("OBS_T14_PASS: isolated retirement, retained regression, APK and reverse scan", flush=True)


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
