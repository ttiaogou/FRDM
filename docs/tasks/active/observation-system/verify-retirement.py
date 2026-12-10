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
    replace_span(root, activity, "    private var observation:", "    @Volatile private var foregroundResumed")
    replace_span(root, activity, "        observation = try",
                 '        awaitingOverlayPermission = savedInstanceState?.getBoolean("awaiting_overlay_permission") == true')
    edit(root, activity, "            onExport = ::exportObservation,", "            onExport = {},")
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
    replace_span(root, app, "    internal fun reportFloating(", "    private lateinit var runtimeImpl:")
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
                 "        createMessageTransaction(runtimeImpl, runtimeImpl, textInput, aiOwner, conversationData, ocrOwner, target) { fact ->",
                 "    /** Called only by an admitted main business,",
                 "        createMessageTransaction(runtimeImpl, runtimeImpl, textInput, aiOwner, conversationData, ocrOwner, target)\n\n")
    app_path = root / app
    source = app_path.read_text(encoding="utf-8")
    anchor = "        val observation = try"
    assert source.count(anchor) == 1
    app_path.write_text(source[:source.index(anchor)].rstrip() + "\n    }\n}\n", encoding="utf-8")
    strip_lines(root, app, lambda line:
                line.startswith("import com.freedom.observation.") or
                line.startswith(("import java.io.File", "import com.freedom.accessibility.api.AccessibilityFaultScreenshot",
                                 "import com.freedom.accessibility.api.AccessibilityFaultContext",
                                 "import com.freedom.accessibility.api.readFaultScreenshot",
                                 "import com.freedom.accessibility.api.AccessibilityFaultNodes",
                                 "import com.freedom.accessibility.api.readFaultNodes",
                                 "import com.freedom.accessibility.api.AccessibilityDiagnosticKind")))

    floating = "app/src/main/java/com/freedom/ui/floating/FloatingWindowService.kt"
    replace_span(root, floating, "    private fun report(", "    companion object")
    strip_lines(root, floating, lambda line:
                line.strip().startswith('report("') or line == "import com.freedom.FreedomApplication\n")

    # In the detached copy only, remove the assertion requiring the removed module
    # and its installation. Keep all other gates, including negative observation
    # dependency fixtures, actual registered tests and module graph checks.
    gate = "tools/architecture/verify.py"
    edit(root, gate, "    observation(root)\n", "")
    edit(root, gate,
         'assert "AccessibilityAccess.installDiagnosticSink" in host and "Observation.forProcess(" in host and ".submit(ObservationRecord(" in host',
         'assert "AccessibilityAccess.client(" in host and "PublicRuntimeImpl(" in host')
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
    data["gradle"] = [entry for entry in data["gradle"] if not entry["path"].startswith("observation/")]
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
                          r"\b(?:installObservationSink|installDiagnosticSink|readFaultScreenshot|readFaultNodes|reportFloating)\s*\(")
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
    print("OBS retirement reverse scan PASS", flush=True)
    run(root, sys.executable, "-m", "unittest", "discover", "-s", "tools/architecture", "-p", "test_*.py", "-v")
    run(root, sys.executable, "tools/architecture/verify.py")
    tasks = sorted({f":{Path(module).name}:{report.split('/')[-1]}"
                    for entry in data["gradle"]
                    for module, report in [entry["report"].split("/build/", 1)]})
    run(root, "gradle", "--no-daemon", "--build-cache",
        f"-PfreedomOcrCacheDir={Path.home() / '.cache/freedom-ocr'}",
        *tasks, ":app:assembleDebug", ":ocr-plugin:assembleDebug")
    run(root, sys.executable, "tools/architecture/verify.py", "--gradle-results")
    apks = list((root / "app/build/outputs/apk/debug").glob("*.apk"))
    assert len(apks) == 1
    run(root, sys.executable, "tools/architecture/verify.py", "--apk", str(apks[0]))
    import zipfile
    with zipfile.ZipFile(apks[0]) as archive:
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
