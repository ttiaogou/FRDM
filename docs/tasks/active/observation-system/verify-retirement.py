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
    shutil.rmtree(root / "observation")
    edit(root, "settings.gradle.kts", ', ":observation"', "")
    edit(root, "app/build.gradle", "    implementation project(':observation')\n", "")
    activity = "app/src/main/java/com/freedom/MainActivity.kt"
    strip_lines(root, activity, lambda l: l.startswith("import com.freedom.observation.") or
                l.startswith(("import android.content.Intent", "import android.net.Uri",
                              "import android.provider.DocumentsContract", "import android.widget.Toast",
                              "import java.io.File", "import java.security.MessageDigest")))
    cut(root, activity, "    private var observation:", "    override fun onCreate(")
    cut(root, activity, "        observation = try", "        window.statusBarColor")
    edit(root, activity, "UiHost(this, onExport = ::exportObservation)", "UiHost(this)")
    path = root / activity
    source = path.read_text(encoding="utf-8")
    path.write_text(source[:source.index("    override fun onStart()")].rstrip() + "\n}\n", encoding="utf-8")

    app = "app/src/main/java/com/freedom/FreedomApplication.kt"
    strip_lines(root, app, lambda l: l.startswith("import com.freedom.observation.") or
                l.startswith("import java.io.File") or l.startswith("import com.freedom.accessibility.api.AccessibilityDiagnosticKind"))
    path = root / app
    source = path.read_text(encoding="utf-8")
    # Keep the process host and runtime initialization; detach only observation diagnostics.
    path.write_text(source[:source.index("        val observation = try")].rstrip() + "\n    }\n}\n", encoding="utf-8")
    ui = "app/src/main/java/com/freedom/ui/UiHost.kt"
    edit(root, ui, "class UiHost(context: Context, private val onExport: () -> Unit)", "class UiHost(context: Context)")
    edit(root, ui, "ExportPreview(context, onExport = onExport).show()", "ExportPreview(context).show()")

    gate = "tools/architecture/verify.py"
    edit(root, gate, "    observation(root)\n", "")
    cut(root, gate, "def observation(root):", "def runtime_page_boundary(root):")
    # Only in the removed-module copy, remove ACC's observation coupling check;
    # keep all other ACC tests/guards, including runtime's real host.
    edit(root, gate, 'assert "AccessibilityAccess.installDiagnosticSink" in host and "Observation.forProcess(" in host and ".submit(ObservationRecord(" in host',
         'assert "AccessibilityAccess.client(" in host and "PublicRuntimeImpl(" in host')
    ledger = root / "docs/audits/TEST-OWNERSHIP-LEDGER.json"
    data = json.loads(ledger.read_text(encoding="utf-8"))
    data["gradle"] = [entry for entry in data["gradle"] if not entry["path"].startswith("observation/")]
    ledger.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    workflow = root / ".github/workflows/android-build.yml"
    source = workflow.read_text(encoding="utf-8")
    source = re.sub(r" :observation:[A-Za-z0-9_]+(?: --rerun)?", "", source)
    source = "".join(l for l in source.splitlines(keepends=True) if "observation/build/" not in l)
    a = source.index("      - name: OBS isolated retirement build and regression")
    b = source.index("      - name: Verify paired APK signatures and record delivery evidence", a)
    workflow.write_text(source[:a] + source[b:], encoding="utf-8")
    strip_lines(root, "docs/audits/RESPONSIBILITY_MAP.md", lambda l: l.startswith("| observation/"))
    strip_lines(root, "docs/audits/AUDIT_REGISTER.md", lambda l: l.startswith("| MAIN-OBS-001 |"))
    run(root, "git", "add", "-A")
    residual = re.compile(r"com\.freedom\.observation\b|Observation\.forProcess\s*\(|ObservationRecord\s*\(|:observation:|['\"]:observation['\"]")
    for name in verify.tracked_paths(root):
        if name.startswith("docs/") or not name.endswith((".kt", ".java", ".xml", ".py", ".gradle", ".kts", ".yml", ".json")):
            continue
        path = root / name
        if path.is_file():
            assert not residual.search(path.read_text(encoding="utf-8")), f"OBS retirement residue: {name}"
    print("OBS retirement reverse scan PASS", flush=True)
    run(root, sys.executable, "-m", "unittest", "discover", "-s", "tools/architecture", "-p", "test_*.py", "-v")
    run(root, sys.executable, "tools/architecture/verify.py")
    run(root, "gradle", "--no-daemon", "--rerun-tasks",
        ":accessibility:assembleDebug", ":accessibility:testDebugUnitTest",
        ":gesture:assembleDebug", ":gesture:testDebugUnitTest",
        ":runtime:assembleDebug", ":runtime:testDebugUnitTest",
        ":input:assembleDebug", ":input:testDebugUnitTest",
        ":message:assembleDebug", ":message:testDebugUnitTest",
        ":ai:assembleDebug", ":ai:testDebugUnitTest",
        ":conversation:assembleDebug", ":conversation:testDebugUnitTest",
        ":transactions:assembleDebug", ":transactions:testDebugUnitTest",
        ":app:testDebugUnitTest", ":app:assembleDebug")
    run(root, sys.executable, "tools/architecture/verify.py", "--gradle-results")
    apks = list((root / "app/build/outputs/apk/debug").glob("*.apk"))
    assert len(apks) == 1
    verify.assert_accessibility_manifest(verify.apk_manifest(apks[0]), merged=True)
    import zipfile
    with zipfile.ZipFile(apks[0]) as archive:
        for name in archive.namelist():
            if re.fullmatch(r"classes\d*\.dex", name):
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
