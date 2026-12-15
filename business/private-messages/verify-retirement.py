#!/usr/bin/env python3
"""Verify removal in a detached worktree; never edit the actual checkout."""
from pathlib import Path
import json
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[2]


def run(root, *args):
    print("+", " ".join(args), flush=True)
    subprocess.run(args, cwd=root, check=True)


def remove_line(root, name, needle):
    path = root / name
    lines = path.read_text(encoding="utf-8").splitlines(keepends=True)
    assert sum(needle in line for line in lines) == 1, f"Retirement anchor: {name}: {needle}"
    path.write_text("".join(line for line in lines if needle not in line), encoding="utf-8")


def retire(root):
    shutil.rmtree(root / "business/private-messages")
    remove_line(root, "settings.gradle.kts", 'include(":private-messages")')
    remove_line(root, "settings.gradle.kts", 'project(":private-messages").projectDir')
    remove_line(root, "app/build.gradle", "implementation project(':private-messages')")
    host = "app/src/main/java/com/freedom/FreedomApplication.kt"
    remove_line(root, host, "import com.freedom.business.privatemessages.createPrivateMessagesBusiness")
    remove_line(root, host, "private var privateMessages: AutoCloseable?")
    remove_line(root, host, "privateMessages?.close()")
    remove_line(root, host, "privateMessages = null")
    path = root / host
    source = path.read_text(encoding="utf-8")
    block = """            privateMessages = createPrivateMessagesBusiness(platform, gesture, conversationData,
                { round, entry, request -> conversationTransaction(generation, gesture, "private-messages", round, entry, request, true) },
                live, observer("business.private-messages"), actions("private-messages"))
"""
    assert source.count(block) == 1, "Private messages direct host factory anchor"
    path.write_text(source.replace(block, "", 1), encoding="utf-8")

    ledger = root / "docs/audits/TEST-OWNERSHIP-LEDGER.json"
    data = json.loads(ledger.read_text(encoding="utf-8"))
    data["gradle"] = [entry for entry in data["gradle"]
                      if not entry["path"].startswith("business/private-messages/")]
    ledger.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    workflow = root / ".github/workflows/android-build.yml"
    source = workflow.read_text(encoding="utf-8")
    source = re.sub(r" :private-messages:[A-Za-z0-9_]+(?: --rerun)?", "", source)
    source = "".join(line for line in source.splitlines(keepends=True)
                     if "business/private-messages/build/" not in line)
    workflow.write_text(source, encoding="utf-8")

    run(root, "git", "add", "-A")
    paths = subprocess.check_output(["git", "ls-files", "-z"], cwd=root).decode().split("\0")
    residue = re.compile(r"com\.freedom\.business\.privatemessages|\b(?:PrivateMessagesBusiness|createPrivateMessagesBusiness|privateMessages)\b|:private-messages")
    for name in paths:
        path = root / name
        if (not name or name.startswith("docs/") or name.startswith("tools/architecture/")
                or "/test/" in name or "/src/test/" in name):
            continue
        if path.is_file() and path.suffix in {".kt", ".java", ".xml", ".gradle", ".kts", ".yml"}:
            assert not residue.search(path.read_text(encoding="utf-8")), f"PM retirement residue: {name}"
    run(root, sys.executable, "-m", "unittest", "discover", "-s", "tools/architecture", "-p", "test_*.py", "-v")
    run(root, sys.executable, "tools/architecture/verify.py")

    # All retained registered modules, plus actual host and independent OCR APK compilation.
    tasks = sorted({f":{Path(module).name}:{report.split('/')[-1]}"
                    for entry in data["gradle"]
                    for module, report in [entry["report"].split("/build/", 1)]})
    run(root, "gradle", "--no-daemon", "--build-cache",
        f"-PfreedomOcrCacheDir={Path.home() / '.cache/freedom-ocr'}",
        *tasks,
        ":app:assembleDebug", ":ocr-plugin:assembleDebug")
    run(root, sys.executable, "tools/architecture/verify.py", "--gradle-results")
    apk = root / "app/build/outputs/apk/debug/app-debug.apk"
    run(root, sys.executable, "tools/architecture/verify.py", "--apk", str(apk))
    with zipfile.ZipFile(apk) as archive:
        dex = [name for name in archive.namelist() if re.fullmatch(r"classes\d*\.dex", name)]
        assert dex, "No DEX evidence"
        for name in dex:
            assert b"Lcom/freedom/business/privatemessages/" not in archive.read(name), name
    print("PM_RETIREMENT_PASS: source removal, retained regression and real APK", flush=True)


if __name__ == "__main__":
    with tempfile.TemporaryDirectory(prefix="pm-retirement-") as temp:
        scratch = Path(temp) / "worktree"
        run(ROOT, "git", "worktree", "add", "--detach", str(scratch), "HEAD")
        try:
            assert scratch.resolve() != ROOT.resolve()
            retire(scratch)
        finally:
            run(ROOT, "git", "worktree", "remove", "--force", str(scratch))
