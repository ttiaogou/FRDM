#!/usr/bin/env python3
"""Run nearby removal only in a detached worktree. Never change the actual checkout."""
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[4]


def run(root, *args):
    print("+", " ".join(args), flush=True)
    subprocess.run(args, cwd=root, check=True)


def remove_line(root, name, needle):
    path = root / name
    lines = path.read_text(encoding="utf-8").splitlines(keepends=True)
    assert sum(needle in line for line in lines) == 1, f"Removal anchor: {name}: {needle}"
    path.write_text("".join(line for line in lines if needle not in line), encoding="utf-8")


def retire(root):
    shutil.rmtree(root / "business/nearby-browse")
    remove_line(root, "settings.gradle.kts", 'include(":nearby-browse")')
    remove_line(root, "settings.gradle.kts", 'project(":nearby-browse").projectDir')
    remove_line(root, "app/build.gradle", "implementation project(':nearby-browse')")
    host = "app/src/main/java/com/freedom/FreedomApplication.kt"
    remove_line(root, host, "import com.freedom.business.nearbybrowse.createNearbyBrowseBusiness")
    remove_line(root, host, "import com.freedom.transactions.profile.createProfileVisitTransaction")
    path = root / host
    source = path.read_text(encoding="utf-8")
    block = """            nearbyBrowse = createNearbyBrowseBusiness(platform, gesture,
                { round, source, locate ->
                    createProfileVisitTransaction(platform, gesture, source, locate,
                        createDetail = { from, regions -> detailTransaction(generation, gesture, "nearby-browse", round, from, regions) },
                        observe = { fact -> sourceFact(generation, "transactions.profile", fact.reason,
                            fact.nature, round, fact.transactionId, business = "nearby-browse") },
                        observeAction = { fact -> actionFact(generation, "nearby-browse", round, fact) })
                }, live, observer("business.nearby-browse"), actions("nearby-browse"))
"""
    assert source.count(block) == 1, "Nearby direct host factory anchor"
    path.write_text(source.replace(block, "", 1), encoding="utf-8")
    remove_line(root, host, "private var nearbyBrowse: AutoCloseable?")
    remove_line(root, host, "nearbyBrowse?.close()")
    remove_line(root, host, "nearbyBrowse = null")

    ledger = root / "docs/audits/TEST-OWNERSHIP-LEDGER.json"
    data = json.loads(ledger.read_text(encoding="utf-8"))
    removed = [entry for entry in data["gradle"] if entry["path"].startswith("business/nearby-browse/")]
    assert len(removed) == 1, "Nearby test registration anchor"
    data["gradle"] = [entry for entry in data["gradle"] if entry not in removed]
    ledger.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    workflow = root / ".github/workflows/android-build.yml"
    source = workflow.read_text(encoding="utf-8")
    source = re.sub(r" :nearby-browse:[A-Za-z0-9_]+(?: --rerun)?", "", source)
    source = "".join(line for line in source.splitlines(keepends=True)
                     if "business/nearby-browse/build/" not in line)
    workflow.write_text(source, encoding="utf-8")
    run(root, "git", "add", "-A")

    # Other main businesses may legitimately navigate to the nearby screen, but
    # no retained production code may import, instantiate or depend on its module.
    paths = subprocess.check_output(["git", "ls-files", "-z"], cwd=root).decode().split("\0")
    residue = re.compile(r"com\.freedom\.business\.nearbybrowse|\b(?:NearbyBrowseBusiness|createNearbyBrowseBusiness|NearbyPage|nearbyBrowse)\b|:nearby-browse")
    for name in paths:
        path = root / name
        if (not name or name.startswith(("docs/", "tools/architecture/"))
                or "/test/" in name or "/src/test/" in name):
            continue
        if path.is_file() and path.suffix in {".kt", ".java", ".xml", ".gradle", ".kts", ".yml"}:
            assert not residue.search(path.read_text(encoding="utf-8")), f"Nearby removal residue: {name}"

    run(root, sys.executable, "-m", "unittest", "discover", "-s", "tools/architecture", "-p", "test_*.py", "-v")
    run(root, sys.executable, "tools/architecture/verify.py")
    tasks = sorted({f":{Path(module).name}:{report.split('/')[-1]}"
                    for entry in data["gradle"]
                    for module, report in [entry["report"].split("/build/", 1)]})
    run(root, "gradle", "--no-daemon", "--build-cache",
        f"-PfreedomOcrCacheDir={Path.home() / '.cache/freedom-ocr'}",
        *tasks, ":app:assembleDebug", ":ocr-plugin:assembleDebug")
    run(root, sys.executable, "tools/architecture/verify.py", "--gradle-results")
    apk = root / "app/build/outputs/apk/debug/app-debug.apk"
    run(root, sys.executable, "tools/architecture/verify.py", "--apk", str(apk))
    with zipfile.ZipFile(apk) as archive:
        dex = [name for name in archive.namelist() if re.fullmatch(r"classes\d*\.dex", name)]
        assert dex, "No DEX evidence"
        for name in dex:
            assert b"Lcom/freedom/business/nearbybrowse/" not in archive.read(name), name
    print("NB_RETIREMENT_PASS: source removal, retained regression and actual APK/DEX", flush=True)


if __name__ == "__main__":
    with tempfile.TemporaryDirectory(prefix="nb-retirement-") as temp:
        scratch = Path(temp) / "worktree"
        run(ROOT, "git", "worktree", "add", "--detach", str(scratch), "HEAD")
        try:
            assert scratch.resolve() != ROOT.resolve()
            retire(scratch)
        finally:
            run(ROOT, "git", "worktree", "remove", "--force", str(scratch))
