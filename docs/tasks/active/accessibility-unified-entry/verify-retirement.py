#!/usr/bin/env python3
"""ACC-01 T11: destructive edits ONLY inside a detached disposable worktree.

The production gate is not relaxed to tolerate a missing module. This probe removes
its ACC-specific registration and tests along with the feature, then runs every
remaining module's actual tests, architecture checks and APK build.
"""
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
    assert source.count(old) == 1, f"Retirement anchor changed: {name}: {old[:80]!r}"
    path.write_text(source.replace(old, new, 1), encoding="utf-8")


def remove_section(root, name, start, end):
    path = root / name
    source = path.read_text(encoding="utf-8")
    a = source.index(start)
    b = source.index(end, a + len(start))
    path.write_text(source[:a] + source[b:], encoding="utf-8")


def remove_lines(root, name, predicate):
    path = root / name
    source = path.read_text(encoding="utf-8")
    path.write_text("".join(line for line in source.splitlines(keepends=True)
                            if not predicate(line)), encoding="utf-8")


def require_independent_retirement(root):
    """Reject physical removal when retained modules still compile against ACC."""
    consumers = []
    dependency = re.compile(r"""project\s*\(\s*["']:accessibility["']\s*\)""")
    for name in sorted(verify.tracked_paths(root)):
        path = root / name
        if path.name not in {"build.gradle", "build.gradle.kts"} or not path.is_file():
            continue
        if name == "app/build.gradle":
            # The disposable probe already owns removal of the direct App integration.
            continue
        if dependency.search(verify.code_without_comments(path.read_text(encoding="utf-8"))):
            consumers.append(name)
    if consumers:
        raise AssertionError(
            "ACC_RETIREMENT_BLOCKED: retained production modules directly depend on :accessibility:\n"
            + "\n".join(f"  {name}" for name in consumers)
            + "\nIndependent physical retirement requires an authorized architecture change; "
              "do not remove dependent modules or weaken their tests to make this probe pass."
        )


def retire(root):
    require_independent_retirement(root)
    # All external runtime/build connections; preserve the remaining UI and observation.
    shutil.rmtree(root / "accessibility")
    edit(root, "settings.gradle.kts", ', ":accessibility"', "")
    edit(root, "app/build.gradle", "    implementation project(':accessibility')\n", "")
    edit(root, "app/src/main/AndroidManifest.xml", '        android:name=".FreedomApplication"\n', "")
    (root / "app/src/main/java/com/freedom/FreedomApplication.kt").unlink()

    home = "app/src/main/java/com/freedom/ui/home/HomePage.kt"
    remove_lines(root, home, lambda line: line.startswith("import com.freedom.accessibility."))
    edit(root, home, '    private val accessibility = AccessibilityAccess.client(context)\n'
         '    private var customPackage = accessibility.status().target?.packageName.orEmpty()\n'
         '    private var targetName = customPackage.ifEmpty { "陌陌" }\n',
         '    private var targetName = "陌陌"\n    private var customPackage = ""\n')
    edit(root, home, "                        accessibility.setTarget(null)\n", "")
    edit(root, home, "                accessibility.setTarget(AccessibilityTarget(candidate))\n", "")
    edit(root, home, "已设置本次进程的监控目标，没有启动应用", "目标仅在本次界面中显示，没有启动应用")

    menu = "app/src/main/java/com/freedom/ui/settings/SettingsMenu.kt"
    remove_lines(root, menu, lambda line: line.startswith("import com.freedom.accessibility."))
    edit(root, menu, "body.addView(accessibilityPermissionRow(context))",
         'body.addView(permissionRow(context, "无障碍服务"))')
    remove_section(root, menu, "    private fun accessibilityPermissionRow(", "    private fun permissionRow(")

    # Remove only ACC-specific gate/registration in this detached copy.
    gate = "tools/architecture/verify.py"
    edit(root, gate, "    accessibility(root)\n", "")
    remove_section(root, gate, 'ANDROID = "{http://schemas.android.com/apk/res/android}"', "def observation(root):")
    edit(root, gate, 'assert set(connected) == {"app/src/main/java/com/freedom/MainActivity.kt", "app/src/main/java/com/freedom/FreedomApplication.kt"}',
         'assert connected == ["app/src/main/java/com/freedom/MainActivity.kt"]')
    remove_lines(root, gate, lambda line: line.strip().startswith('parser.add_argument("--apk"'))
    remove_section(root, gate, "    if args.apk is not None:", "    data = registered_tests(ROOT)")
    test_path = "tools/architecture/test_module_boundaries.py"
    test_file = root / test_path
    test_source = test_file.read_text(encoding="utf-8")
    # All ACC-only tests are at the end of the existing A01 file.
    test_file.write_text(test_source[:test_source.index("    def test_accessibility_service_contract_is_registered_once(")].rstrip() + "\n",
                         encoding="utf-8")
    ledger_path = root / "docs/audits/TEST-OWNERSHIP-LEDGER.json"
    original = json.loads(ledger_path.read_text(encoding="utf-8"))
    original["gradle"] = [entry for entry in original["gradle"] if not entry["path"].startswith("accessibility/")]
    for entry in original["python"]:
        if entry["path"] == test_path:
            entry["cases"] = [case for case in entry["cases"] if not case.startswith("test_accessibility_")]
    ledger_path.write_text(json.dumps(original, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    workflow = root / ".github/workflows/android-build.yml"
    source = workflow.read_text(encoding="utf-8")
    source = re.sub(r" :accessibility:[A-Za-z0-9_]+(?: --rerun)?", "", source)
    source = "".join(line for line in source.splitlines(keepends=True) if "accessibility/build/" not in line)
    a = source.index("      - name: Verify merged accessibility registration")
    b = source.index("      - name: Verify paired APK signatures and record delivery evidence", a)
    workflow.write_text(source[:a] + source[b:], encoding="utf-8")

    # Current governance rows, not historical Git or the original task documents.
    remove_lines(root, "docs/audits/RESPONSIBILITY_MAP.md",
                 lambda line: line.startswith("| accessibility/") or line.startswith("| app/FreedomApplication"))
    remove_lines(root, "docs/audits/AUDIT_REGISTER.md", lambda line: line.startswith("| ACC-01 |"))
    remove_section(root, "docs/audits/AUDIT_CHECKPOINT.md", "## ACC-01 / ACC-R3", "## OBS-01 A 批次")
    run(root, "git", "add", "-A")

    # The historical gesture package com.freedom.core.accessibility is NOT this module.
    residual = re.compile(r"com\.freedom\.accessibility\b|FreedomAccessibilityService|FreedomApplication|AccessibilityAccess\b|AccessibilityTarget\b|AccessibilityDiagnostic\b|:accessibility:|['\"]:accessibility['\"]|accessibility_service_config")
    for name in verify.tracked_paths(root):
        if name.startswith("docs/") or not name.endswith((".kt", ".java", ".xml", ".py", ".gradle", ".kts", ".yml", ".json")):
            continue
        path = root / name
        if path.is_file():
            assert not residual.search(path.read_text(encoding="utf-8")), f"Retirement residue: {name}"
    print("ACC retirement reverse scan PASS", flush=True)

    run(root, sys.executable, "-m", "unittest", "discover", "-s", "tools/architecture", "-p", "test_*.py", "-v")
    run(root, sys.executable, "tools/architecture/verify.py")
    run(root, "gradle", "--no-daemon", "--rerun-tasks",
        ":gesture:assembleDebug", ":gesture:testDebugUnitTest",
        ":observation:assembleDebug", ":observation:testDebugUnitTest",
        ":app:testDebugUnitTest", ":app:assembleDebug")
    run(root, sys.executable, "tools/architecture/verify.py", "--gradle-results")
    apks = list((root / "app/build/outputs/apk/debug").glob("*.apk"))
    assert len(apks) == 1, f"Expected one retired APK, found {apks}"
    verify.assert_accessibility_manifest(verify.apk_manifest(apks[0]), expected=False, merged=True)
    print("ACC_T11_PASS: isolated retirement, remaining tests, APK and merged service absence", flush=True)


if __name__ == "__main__":
    assert (ROOT / "accessibility").is_dir(), "Run from the full checked-out repository"
    require_independent_retirement(ROOT)
    with tempfile.TemporaryDirectory(prefix="acc-retirement-") as temp:
        scratch = Path(temp) / "worktree"
        run(ROOT, "git", "worktree", "add", "--detach", str(scratch), "HEAD")
        try:
            assert scratch.resolve() != ROOT.resolve()
            retire(scratch)
        finally:
            run(ROOT, "git", "worktree", "remove", "--force", str(scratch))
