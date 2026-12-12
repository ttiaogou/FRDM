#!/usr/bin/env python3
"""T14: replay reviewed physical removal in a separate worktree, then retain independent consumers.

The input is the exact previous engineering evidence, not a production patch to
apply blindly. The old input/output trees and every intervening path are checked
before transplant. Do not run on a changed production baseline without review.
"""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[4]
OLD_BASE = "1124868a4d0a99aa08168b34ebb623f18539864d"
OLD_TREE = "2c70950269dc2d3c126721cf5046878a1aaca91c"
OLD_PATCH_SHA256 = "f071e0f0a6b5f57f215144a43a60c1523c70874c29439286951ca27d68590908"
SOURCE = "6508abcb9beec1d960e9ece8d673b06af99b207e"
PREFIX = "ocr-plugin-api/src/main/java/com/freedom/ocr/api/"
PERFORMANCE = PREFIX + "OcrPerformanceDiagnostics.kt"
CONTRACT = PREFIX + "OcrPluginContract.kt"
PLUGIN = "ocr-plugin/src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt"
MANAGER = "ocr/src/main/java/com/freedom/ocr/OcrManager.kt"
OCR_TEST = "ocr/src/test/java/com/freedom/ocr/OcrHostContractTest.kt"
RUNTIME_API = "runtime/api/RuntimeTypes.kt"
RUNTIME = "runtime/control/PublicRuntimeImpl.kt"
RUNTIME_TEST = "runtime/test/RuntimeAuthorizationTest.kt"
DYNAMIC_TEST = "transactions/test/DynamicReadingTest.kt"
MESSAGE_TEST = "transactions/test/MessageTransactionTest.kt"
FLOAT_TEST = "app/src/test/java/com/freedom/ui/floating/FloatingWindowContractTest.kt"
HOST_TEST = "app/src/test/java/com/freedom/RuntimeObservationContractTest.kt"
DYNAMIC = "transactions/dynamic/DynamicReadingTransaction.kt"
CHECKPOINT = "docs/audits/AUDIT_CHECKPOINT.md"
REGISTER = "docs/audits/AUDIT_REGISTER.md"
MAP = "docs/audits/RESPONSIBILITY_MAP.md"
LEDGER = "docs/audits/TEST-OWNERSHIP-LEDGER.json"
GATE = "tools/architecture/verify.py"
GATE_TEST = "tools/architecture/test_module_boundaries.py"
# Exact tree-to-tree differences, not merge-base statistics.
REVIEWED = {
    ".github/workflows/android-build.yml", "AGENTS.md", HOST_TEST, FLOAT_TEST,
    CHECKPOINT, REGISTER, MAP, "docs/tasks/active/observation-system/verify-retirement.py",
    "observation/test/ObservationTest.kt", RUNTIME_API, RUNTIME, RUNTIME_TEST,
    DYNAMIC, DYNAMIC_TEST, MESSAGE_TEST,
}


def git(root, *args):
    return subprocess.check_output(["git", *args], cwd=root)


def changed(root, before, after):
    return set(git(root, "diff", "--name-only", "-z", before, after).decode().split("\0")) - {""}


def source_text(name):
    return git(ROOT, "show", SOURCE + ":" + name).decode()


def put(root, name, content):
    (root / name).write_bytes(content.encode("utf-8"))


def edit(root, name, old, new):
    text = (root / name).read_text(encoding="utf-8")
    assert text.count(old) == 1, (name, "reviewed edit anchor", old[:120], text.count(old))
    put(root, name, text.replace(old, new, 1))


def source_span(name, start, end):
    text = source_text(name)
    assert text.count(start) == 1, (name, start)
    begin = text.index(start)
    return text[begin:text.index(end, begin + len(start))]


def preserve_ocr(root):
    # Keep every v1 performance key, formatter, real timing source and local log.
    # Remove only the diagnostic request identity, pipe capability and wire FD.
    put(root, PERFORMANCE, source_text(PERFORMANCE))
    contract = source_text(CONTRACT)
    retired = ("EXTRA_DIAGNOSTIC_REQUEST_ID", "CAPABILITY_DIAGNOSTIC_PIPE", "EXTRA_DIAGNOSTIC_WRITE_FD")
    for token in retired:
        assert sum(token in line for line in contract.splitlines()) == 1
    put(root, CONTRACT, "".join(line for line in contract.splitlines(keepends=True)
                               if not any(token in line for token in retired)))
    put(root, PLUGIN, source_text(PLUGIN))
    edit(root, PLUGIN, "import com.freedom.ocr.plugin.runtime.OcrPluginDiagnosticRelay as Log",
         "import android.util.Log")
    edit(root, PLUGIN, source_span(PLUGIN, "                val requestId = options.extras\n",
                                    "                    val requestStartedAt"),
         '                val requestId = nextRequestId("aidl")\n                run {\n')
    edit(root, PLUGIN, "return@withRequest results", "return@run results")
    edit(root, PLUGIN, "                putBoolean(OcrPluginContract.CAPABILITY_DIAGNOSTIC_PIPE, true)\n", "")
    edit(root, PLUGIN, "            return Log.withEngineRequest(requestId) {", "            return run {")
    edit(root, PLUGIN, "return@withEngineRequest", "return@run")
    # No host archive consumer: explicitly opt out of returned metadata.
    # Do not change the old plugin's default or its independent local log.
    edit(root, MANAGER,
         "                    putInt(PaddleOcrOptionExtraKeys.IMAGE_QUALITY, 100)\n"
         "                    putLong(OcrPluginContract.EXTRA_HOST_REQUEST_DEADLINE_ELAPSED_MS, hostDeadlineElapsedMs)",
         "                    putInt(PaddleOcrOptionExtraKeys.IMAGE_QUALITY, 100)\n"
         "                    putBoolean(OcrPluginContract.EXTRA_INCLUDE_RESULT_PERFORMANCE, false)\n"
         "                    putLong(OcrPluginContract.EXTRA_HOST_REQUEST_DEADLINE_ELAPSED_MS, hostDeadlineElapsedMs)")
    # Recover all non-wire assertions from the original mixed test.
    edit(root, OCR_TEST, "import com.freedom.ocr.api.OcrPluginContract\n",
         "import com.freedom.ocr.api.OcrPluginContract\nimport com.freedom.ocr.api.OcrPerformanceDiagnostics\n")
    start = "        val decodeKey = OcrPerformanceDiagnostics.numericFields"
    stop = "        val events = mutableListOf<OcrDiagnosticEvent>()"
    original = source_text(OCR_TEST)
    method = original.split("fun diagnosticWireAndPerformanceFactsAreBoundedAndDoNotInventMissingMetrics()", 1)[1]
    body = method[method.index(start):method.index(stop, method.index(start))]
    body = body.replace("        // The v1 extras carrier and the optional pipe carry the same source measurements.\n"
                        "        // A zero is measured, absent/invalid fields are unavailable, and an empty OCR\n"
                        "        // result has no first-row extras: its performance still survives the actual wire/drain.\n",
                        "        // A zero is measured; absent/invalid v1 fields remain unavailable.\n")
    edit(root, OCR_TEST, "    @Test\n    fun bindingAndRetryWaitsNeverExceedRemainingHostBudget()",
         "    @Test\n    fun independentPerformanceFactsAreBoundedAndDoNotInventMissingMetrics() {\n" +
         body +
         '        assertEquals("0", extrasFields["decodeMs"])\n'
         '        assertEquals("UNAVAILABLE", extrasFields["recognitionMs"])\n'
         '        assertEquals(extrasFields.entries.joinToString(";") { (label, value) -> "$label=$value" },\n'
         '            OcrPerformanceDiagnostics.formatFields(numbers::get, series::get))\n'
         "    }\n    @Test\n    fun bindingAndRetryWaitsNeverExceedRemainingHostBudget()")
    ledger = json.loads((root / LEDGER).read_text(encoding="utf-8"))
    entry = next(item for item in ledger["gradle"] if item["path"] == OCR_TEST)
    assert "diagnosticWireAndPerformanceFactsAreBoundedAndDoNotInventMissingMetrics" not in entry["cases"]
    entry["cases"].append("independentPerformanceFactsAreBoundedAndDoNotInventMissingMetrics")
    count = sum(len(suite["cases"]) for item in ledger["gradle"] for suite in item.get("suites", [item]))
    assert count == 506, count
    put(root, LEDGER, json.dumps(ledger, ensure_ascii=False, indent=2) + "\n")


def preserve_intervening_contracts(root):
    # F05 action identity is consumed by presentation too. Keep the original
    # source action, common identity projection and non-archive regressions.
    edit(root, RUNTIME_API, "        nature: RuntimeFactNature\n    )\n\n    fun gestureCoordinates(",
         "        nature: RuntimeFactNature,\n        actionId: String? = null\n    )\n\n    fun gestureCoordinates(")
    edit(root, RUNTIME, "        nature: RuntimeFactNature\n    ) {\n        if (!hasRuntimeFactConsumer()",
         "        nature: RuntimeFactNature,\n        actionId: String?\n    ) {\n        if (!hasRuntimeFactConsumer()")
    edit(root, RUNTIME, "                reason, evidence = evidence, owner = authorization,\n                nature = nature\n",
         "                reason, evidence = evidence, owner = authorization,\n                actionId = actionId, nature = nature\n")
    assert (root / DYNAMIC).read_text(encoding="utf-8") == source_text(DYNAMIC)
    assert "RuntimeFactNature.FAULT, actionId = p.id" in source_text(DYNAMIC)
    edit(root, RUNTIME_TEST, "            assertTrue(business.receipts.isEmpty())\n            val returnedPage = child.pages.last()\n",
         "            assertTrue(business.receipts.isEmpty())\n"
         '            runtime.reportPageFact(authorization, "TEST_ACTION_NO_PROGRESS", RuntimeFactNature.FAULT,\n'
         "                actionId = request.id)\n            val returnedPage = child.pages.last()\n")
    edit(root, RUNTIME_TEST,
         "            assertEquals(unknownSubmission.actionId, unknownReceipt.actionId)\n"
         "            assertEquals(unknownVersion, nextChild.receipts.single().pageVersion)",
         "            assertEquals(unknownSubmission.actionId, unknownReceipt.actionId)\n" +
         source_span(RUNTIME_TEST, '            val pageFault = facts.single { it.reason == "TEST_ACTION_NO_PROGRESS" }',
                     "            val visualFault = uiFacts.single") +
         "            assertEquals(unknownVersion, nextChild.receipts.single().pageVersion)")
    # 110ms archive segment evidence has no consumer in this physical deletion
    # tree; its original assertion remains in the formal source, never disabled.
    edit(root, DYNAMIC_TEST, "        val confirmedFaults = mutableListOf<String>()\n        val requests",
         "        val confirmedFaults = mutableListOf<String>()\n"
         "        val faultActions = mutableListOf<Pair<String, String?>>()\n        val requests")
    edit(root, DYNAMIC_TEST, "                    if (args[2] == RuntimeFactNature.FAULT) confirmedFaults += args[1] as String\n                    Unit",
         "                    if (args[2] == RuntimeFactNature.FAULT) {\n"
         "                        confirmedFaults += args[1] as String\n"
         "                        faultActions += (args[1] as String) to (args[3] as String?)\n"
         "                    }\n                    Unit")
    edit(root, DYNAMIC_TEST, '        check(h.confirmedFaults == listOf("DYNAMIC_HORIZONTAL_NO_PROGRESS"))\n        h.now += 60_000L',
         '        check(h.confirmedFaults == listOf("DYNAMIC_HORIZONTAL_NO_PROGRESS"))\n'
         '        check(h.faultActions == listOf("DYNAMIC_HORIZONTAL_NO_PROGRESS" to h.swipes().first().id))\n'
         "        check(h.faultActions.single().second != h.swipes().last().id)\n        h.now += 60_000L")
    # Keep the latest invalid-scope assertions while using the existing
    # independently retained presentation parser.
    put(root, FLOAT_TEST, source_text(FLOAT_TEST))
    edit(root, FLOAT_TEST, "import com.freedom.parseRoundScope", "import com.freedom.parseFloatingScope")
    edit(root, FLOAT_TEST, "parseRoundScope(value, generation, transaction)?.scope",
         "parseFloatingScope(value, generation, transaction)")
    # Keep the actual CI repair and the prior T14 receipt/persistence assertions.
    edit(root, MESSAGE_TEST, "                val current = (runtime.refreshPage() as AccessibilityReadResult.Success).value\n",
         source_span(MESSAGE_TEST, "                // The fixture can change content while the real passive capture is in flight.",
                     "                val auth = checkNotNull(runtime.authorizeChild"))


def preserve_ocr_gates(root):
    edit(root, GATE, '        "' + CONTRACT + '": {"OcrPluginContract"},\n',
         '        "' + PERFORMANCE + '": {"OcrPerformanceDiagnostics"},\n'
         '        "' + CONTRACT + '": {"OcrPluginContract"},\n')
    edit(root, GATE, 'r"OcrPerformanceDiagnostics|OcrSlowCallObservation|CAPABILITY_DIAGNOSTIC_PIPE|"',
         'r"OcrSlowCallObservation|CAPABILITY_DIAGNOSTIC_PIPE|"')
    edit(root, GATE, 'r"EXTRA_DIAGNOSTIC_WRITE_FD|EXTRA_DIAGNOSTIC_REQUEST_ID|EXTRA_INCLUDE_RESULT_PERFORMANCE|"',
         'r"EXTRA_DIAGNOSTIC_WRITE_FD|EXTRA_DIAGNOSTIC_REQUEST_ID|"')
    edit(root, GATE, '        assert not match, f"Retired archive residue: {name}: {match.group(0) if match else \'\'}"\n',
         '        assert not match, f"Retired archive residue: {name}: {match.group(0) if match else \'\'}"\n'
         '        content = code_without_comments(file.read_text(encoding="utf-8"))\n'
         '        if re.search(r"\\bOcrPerformanceDiagnostics\\b", content):\n'
         '            assert name in {' + repr(PERFORMANCE) + ', ' + repr(PLUGIN) + '}, f"Unexpected performance consumer: {name}"\n'
         '        if re.search(r"\\bEXTRA_INCLUDE_RESULT_PERFORMANCE\\b", content):\n'
         '            assert name in {' + repr(CONTRACT) + ', ' + repr(PLUGIN) + ', ' + repr(MANAGER) + '}, f"Unexpected IPC consumer: {name}"\n')
    marker = '    assert "OcrPluginContract.EXTRA_QUAD," in plugin, "Preserve recognition geometry"\n'
    extra = (
        '    assert "includeResultPerformance = options.extras?.getBoolean(OcrPluginContract.EXTRA_INCLUDE_RESULT_PERFORMANCE, true) ?: true" in plugin, "Preserve legacy result default"\n'
        '    assert "detectInternal(imageFd, options, includeResultPerformance = false).map { it.text.orEmpty() }" in plugin, "Text entry excludes performance extras"\n'
        '    assert "if (includeResultPerformance && index == 0) extras?.putAll(performance)" in plugin, "Preserve first-row metadata"\n'
        '    assert \'requestId, "REQUEST_PERFORMANCE",\' in plugin and "performanceExtras(runResult, timings)" in plugin, "Preserve independent local performance log"\n'
        '    manager = code_without_comments((root / "' + MANAGER + '").read_text(encoding="utf-8"))\n'
        '    assert "putBoolean(OcrPluginContract.EXTRA_INCLUDE_RESULT_PERFORMANCE, false)" in manager, "No archive consumer requests result metrics"\n'
        '    assert "OcrPerformanceDiagnostics" not in manager, "No host archive-only parsing"\n'
        '    assert (root / "' + PERFORMANCE + '").is_file(), "Keep independent formatter"\n'
        '    contract = (root / "' + CONTRACT + '").read_text(encoding="utf-8")\n'
        '    assert \'const val EXTRA_INCLUDE_RESULT_PERFORMANCE = "com.freedom.ocr.extra.INCLUDE_RESULT_PERFORMANCE"\' in contract, "Keep v1 IPC preference"\n')
    edit(root, GATE, marker, marker + extra)
    end = '                 "' + PLUGIN + '")\n        for path in paths:'
    edit(root, GATE_TEST, end, '                 "' + PLUGIN + '",\n'
         '                 "' + MANAGER + '",\n'
         '                 "' + PERFORMANCE + '",\n'
         '                 "' + CONTRACT + '")\n        for path in paths:')
    marker = '            ("' + PLUGIN + '", "OcrPluginContract.EXTRA_QUAD,", "OcrPluginContract.EXTRA_TEXT,"),\n'
    edit(root, GATE_TEST, marker, marker +
         '            ("' + PLUGIN + '", "getBoolean(OcrPluginContract.EXTRA_INCLUDE_RESULT_PERFORMANCE, true)", "getBoolean(OcrPluginContract.EXTRA_INCLUDE_RESULT_PERFORMANCE, false)"),\n'
         '            ("' + PLUGIN + '", "includeResultPerformance = false).map", "includeResultPerformance = true).map"),\n'
         '            ("' + PLUGIN + '", "if (includeResultPerformance && index == 0)", "if (index == 0)"),\n'
         '            ("' + PLUGIN + '", \'requestId, "REQUEST_PERFORMANCE",\', \'requestId, "REMOVED_PERFORMANCE",\'),\n'
         '            ("' + MANAGER + '", "putBoolean(OcrPluginContract.EXTRA_INCLUDE_RESULT_PERFORMANCE, false)", "putBoolean(OcrPluginContract.EXTRA_INCLUDE_RESULT_PERFORMANCE, true)"),\n'
         '            ("' + MANAGER + '", None, "\\nval leaked = OcrPerformanceDiagnostics.fields"),\n')


def prepare(patch, worktree, evidence):
    assert hashlib.sha256(patch.read_bytes()).hexdigest() == OLD_PATCH_SHA256, "Wrong historical evidence patch"
    assert changed(ROOT, OLD_BASE, SOURCE) == REVIEWED, "Intervening source paths changed; review required"
    assert not worktree.exists(), "Refusing to overwrite a worktree"
    evidence.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="t14-old-proof-") as temp:
        previous = Path(temp) / "old"
        git(ROOT, "worktree", "add", "--detach", str(previous), OLD_BASE)
        try:
            git(previous, "apply", "--index", str(patch))
            assert git(previous, "write-tree").decode().strip() == OLD_TREE
            git(ROOT, "worktree", "add", "--detach", str(worktree), SOURCE)
            # Current source stays authoritative. Reuse the verified old
            # retirement transformation only; historical ledgers remain current.
            skip = {CHECKPOINT, REGISTER, MAP, FLOAT_TEST, PERFORMANCE, CONTRACT, PLUGIN}
            paths = sorted(changed(previous, OLD_BASE, OLD_TREE) - skip)
            assert len(paths) == 76, len(paths)
            git(worktree, "restore", "--source=" + OLD_TREE, "--staged", "--worktree", "--", *paths)
            preserve_intervening_contracts(worktree)
            preserve_ocr(worktree)
            preserve_ocr_gates(worktree)
            # Archive-only additions to HOST_TEST and ObservationTest follow
            # their removed subject; existing mixed non-archive protection is
            # retained by the old proven independent tests and above additions.
            assert not (worktree / "observation").exists()
            assert (worktree / PERFORMANCE).read_bytes() == source_text(PERFORMANCE).encode()
            git(worktree, "add", "-A")
            git(worktree, "diff", "--cached", "--check")
            tree = git(worktree, "write-tree").decode().strip()
            (evidence / "source-evidence.txt").write_text(
                f"base={SOURCE}\nhistorical_tree={OLD_TREE}\nretired_tree={tree}\n", encoding="utf-8")
            (evidence / "deletion-paths.txt").write_bytes(git(worktree, "diff", "--cached", "--name-status"))
            (evidence / "actual-complete-retirement.patch").write_bytes(git(worktree, "diff", "--cached", "--binary"))
            print("T14_PREPARED (not acceptance):", tree, flush=True)
        finally:
            git(ROOT, "worktree", "remove", "--force", str(previous))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--patch", required=True, type=Path,
                        help="actual-complete-retirement.patch from CI 48988348227, artifact 16622413114")
    parser.add_argument("--worktree", required=True, type=Path)
    parser.add_argument("--evidence", required=True, type=Path)
    args = parser.parse_args()
    prepare(args.patch.resolve(), args.worktree.resolve(), args.evidence.resolve())
