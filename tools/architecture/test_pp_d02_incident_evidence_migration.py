"""D02-A/F: exact diagnostic-only evidence migration and frozen historical inverses."""
import unittest
from pathlib import Path
from tools.architecture.test_pp_r00_freeze import git_blob

ROOT = Path(__file__).resolve().parents[2]
MANAGER = "app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt"
STORE = "app/src/main/java/com/freedom/data/RunIncidentEvidenceStore.kt"
CLASSIFIER = "core/src/main/kotlin/com/freedom/core/logging/RunIncidentClassificationPolicy.kt"
EXPORT = "app/src/main/java/com/freedom/data/RunIncidentAiExport.kt"
SOURCE = {
    MANAGER: ("f9d77c248ba6b47a66c4d4214e333fe2108cf959", "f8376eef53603ac9e817ebdc4d4dd1b2ed23e323"),
    STORE: ("ac00434a0e5c7aef4cad64ea35af2d41074248a1", "e8eb9c3348e7d534e42c562d3c0edb7e9ea60941"),
    CLASSIFIER: (None, "2f1c2a655119fb74e652f2e489db23651e2a3d79"),
    EXPORT: (None, "e35674d9a5cc1fae0cdcf1c1799677c32c36b6b1")
}
EDITS = {
    MANAGER: [["                writeReport(state.directory, report)\n                if (state.aiContextWrittenRecords > 0L","                writeReport(state.directory, report)\n                // The run is already detached; export indexes only surviving sealed\n                // evidence on the writer. Never stall or change a business recovery.\n                runCatching {\n                    RunIncidentAiExport.writeSealedRun(\n                        state.directory, state.runId, state.startedAt, finishedAt, state.mode, result)\n                }.onFailure { synchronized(this) { state.incidentUnexpectedFailures++ } }\n                if (state.aiContextWrittenRecords > 0L"],["        writeReport(safeDirectory, report)\n        writeCounterSnapshot(safeDirectory","        writeReport(safeDirectory, report)\n        // A recovered process cannot recreate missing observations or late\n        // callbacks. Mark those gaps in a bounded, read-only AI export.\n        runCatching {\n            RunIncidentAiExport.writeSealedRun(\n                safeDirectory, runId, startedAt, finishedAt,\n                marker.optString(\"mode\", \"UNKNOWN\"), \"ABORTED_UNCLEANLY\")\n        }\n        writeCounterSnapshot(safeDirectory"],["            \"incidents/index.json\",\n            RunIncidentHistoryStore.RETENTION_MARKER","            \"incidents/index.json\",\n            \"ai_evidence/README_AI.md\",\n            \"ai_evidence/manifest.json\",\n            \"ai_evidence/environment.json\",\n            \"ai_evidence/configuration.json\",\n            \"ai_evidence/run_summary.json\",\n            \"ai_evidence/incident_index.jsonl\",\n            \"ai_evidence/timeline.jsonl\",\n            \"ai_evidence/resource_metrics.jsonl\",\n            RunIncidentHistoryStore.RETENTION_MARKER"]],
    STORE: [["                if (bytes(payload) <= MAX_PAGE_EVIDENCE_BYTES) break","                // Add a bounded, explicitly qualified evidence association without\n                // altering the existing v1 tree, manifest, signature or field ordering.\n                val matched = transactions.asReversed().firstOrNull { previous ->\n                    previous.trigger.taskId == taskId &&\n                        previous.trigger.windowId == snapshot.windowId &&\n                        previous.trigger.pageGeneration == snapshot.window.generation &&\n                        snapshot.capturedAtEpochMs - previous.trigger.timestampEpochMs in 0L..WINDOW_MS\n                }\n                val latestSameTask = transactions.asReversed().firstOrNull { it.trigger.taskId == taskId }\n                val compact = NodeDumpFormatter.dump(snapshot, NodeDumpOptions(\n                    format = NodeDumpFormat.JSON, maxNodes = 32,\n                    maxDepth = 6, includeText = false, indent = \"\"))\n                // Code-only values are validated above; keep JSON construction\n                // platform-neutral so the existing local JVM evidence tests work.\n                val incidentJson = matched?.let { \"\\\"incident-\" + it.trigger.sequence + \"\\\"\" } ?: \"null\"\n                val delayJson = matched?.let {\n                    (snapshot.capturedAtEpochMs - it.trigger.timestampEpochMs).coerceAtLeast(0L).toString()\n                } ?: \"null\"\n                val windowChangedJson = latestSameTask?.let {\n                    (it.trigger.windowId != snapshot.windowId ||\n                        it.trigger.pageGeneration != snapshot.window.generation).toString()\n                } ?: \"null\"\n                val observationId = taskId + \":w\" + snapshot.windowId +\n                    \":g\" + snapshot.window.generation + \":t\" + snapshot.capturedAtEpochMs\n                val correlation = StringBuilder()\n                    .append(\"{\\\"phase\\\":\\\"AT_TRIGGER\\\"\")\n                    .append(\",\\\"capturedAtEpochMs\\\":\").append(snapshot.capturedAtEpochMs)\n                    .append(\",\\\"windowId\\\":\").append(snapshot.windowId)\n                    .append(\",\\\"pageGeneration\\\":\").append(snapshot.window.generation)\n                    .append(\",\\\"observationId\\\":\\\"\").append(observationId).append(\"\\\"\")\n                    .append(\",\\\"observationIdSource\\\":\\\"DERIVED_LOCAL_NOT_PRODUCER_DECLARED\\\"\")\n                    .append(\",\\\"incidentId\\\":\").append(incidentJson)\n                    .append(\",\\\"incidentLinkStatus\\\":\\\"\")\n                    .append(if (matched != null) \"EXACT_TASK_WINDOW_GENERATION\"\n                        else \"MISSING_MATCHING_TRIGGER\").append(\"\\\"\")\n                    .append(\",\\\"captureDelayMs\\\":\").append(delayJson)\n                    .append(\",\\\"windowChanged\\\":\").append(windowChangedJson)\n                    .append(\",\\\"levels\\\":[\\\"SUMMARY\\\",\\\"COMPACT_TREE\\\",\\\"BOUNDED_FULL_TREE\\\"]\")\n                    .append(\",\\\"summary\\\":{\\\"nodeCount\\\":\").append(snapshot.nodes.size)\n                    .append(\",\\\"truncated\\\":\").append(dump.truncated)\n                    .append(\",\\\"stopReason\\\":\\\"\").append(stopReason).append(\"\\\"}\")\n                    .append(\",\\\"compactTree\\\":\").append(compact.content)\n                    .append(\",\\\"screenshotStatus\\\":\\\"MISSING_NO_VERIFIED_LINK\\\"\")\n                    .append(\",\\\"ocrStatus\\\":\\\"MISSING_NO_VERIFIED_LINK\\\"}\")\n                // Retain original v1 tree field bytes for backward compatibility.\n                payload = payload.dropLast(1) + \",\\\"evidence\\\":\" + correlation + \"}\"\n                if (bytes(payload) <= MAX_PAGE_EVIDENCE_BYTES) break\n"],["listOf(CAPTURE, TIMELINE, END, TRANSACTION, LATEST, \"error_detail.txt\").map { File(dir, it) }.filter(File::isFile)","listOf(CAPTURE, TIMELINE, END, TRANSACTION, LATEST, \"error_detail.txt\",\n                    \"incident.json\", \"decision_trace.jsonl\", \"evidence.json\", \"recovery_result.json\")\n                    .map { File(dir, it) }.filter(File::isFile)"]]
}

def restore_d02_source(path, source):
    """Remove only reviewed D02 hunks, then compare exact pre-D02 Git blob."""
    if path not in EDITS:
        return source
    old, current = SOURCE[path]
    if git_blob(source.encode("utf-8")) != current:
        raise AssertionError("D02 source pin changed: " + path)
    for previous, changed in EDITS[path]:
        if source.count(changed) != 1:
            raise AssertionError("D02 inverse anchor changed: " + path)
        source = source.replace(changed, previous, 1)
    if git_blob(source.encode("utf-8")) != old:
        raise AssertionError("D02 original source not reconstructed: " + path)
    return source

class PpD02IncidentEvidenceMigrationTest(unittest.TestCase):
    def test_exact_reviewed_source_and_prior_inverse(self):
        for path, (previous, current) in SOURCE.items():
            with self.subTest(path=path):
                from tools.architecture.test_pp_d02r_full_contract_migration import restore_d02r_source
                source = restore_d02r_source(path, (ROOT / path).read_text(encoding="utf-8"))
                self.assertEqual(current, git_blob(source.encode("utf-8")))
                if previous:
                    self.assertEqual(previous, git_blob(restore_d02_source(path, source).encode("utf-8")))

    def test_diagnostic_only_budgets_privacy_provenance_and_ai_manifest(self):
        manager = (ROOT / MANAGER).read_text(encoding="utf-8")
        store = (ROOT / STORE).read_text(encoding="utf-8")
        cls = (ROOT / CLASSIFIER).read_text(encoding="utf-8")
        from tools.architecture.test_pp_d02r_full_contract_migration import restore_d02r_source
        export = restore_d02r_source(EXPORT, (ROOT / EXPORT).read_text(encoding="utf-8"))
        self.assertIn("DIAGNOSTIC_ONLY", cls)
        for kind in ("NORMAL", "RETRYABLE", "CONTINUOUS_FAILURE", "UNKNOWN", "SEVERE", "CRASH"):
            self.assertIn(kind, cls)
        for code in ("incidentId", "observationId", "captureDelayMs", "compactTree",
                     "windowChanged", "capturedAtEpochMs", "screenshotStatus", "ocrStatus"):
            # Kotlin encodes double quotes in the source; check the exact JSON
            # append-key construction rather than an unescaped source token.
            wire_key = '.append(",' + chr(92) + '"' + code + chr(92) + '":'
            self.assertIn(wire_key, store)
        self.assertIn("includeText = false", store)
        self.assertIn("MAX_PAGE_EVIDENCE_BYTES", store)
        self.assertIn("WINDOW_MS = 30_000L", store)
        self.assertIn('MAX_PAGE_EVIDENCE = 16', store)
        self.assertIn('RunIncidentAiExport.writeSealedRun(', manager)
        self.assertIn('MAX_INDEX_ROWS = 2_048', export)
        self.assertIn('MAX_INDEX_BYTES = 256 * 1024', export)
        for name in ("README_AI.md", "manifest.json", "environment.json",
                     "configuration.json", "run_summary.json", "incident_index.jsonl",
                     "timeline.jsonl", "resource_metrics.jsonl", "incident.json",
                     "decision_trace.jsonl", "recovery_result.json", "evidence.json"):
            self.assertIn(name, export)
        self.assertIn("MISSING_NO_VERIFIED_LINK", store)
        for missing in ("NOT_EMITTED_BY_PRODUCER",
                        "DERIVED_WINDOW_GENERATION_NOT_PRODUCER_ID"):
            self.assertIn(missing, export)

    def test_mutations_are_rejected_by_exact_history(self):
        for path, previous, altered in (
            (MANAGER, "RunIncidentAiExport.writeSealedRun(", "RunIncidentAiExport.NOOP("),
            (STORE, "MAX_PAGE_EVIDENCE_BYTES", "MAX_PAGE_EVIDENCE_BYTES * 100"),
            (STORE, 'MISSING_NO_VERIFIED_LINK', 'PRESENT_UNVERIFIED'),
        ):
            text = (ROOT / path).read_text(encoding="utf-8")
            self.assertIn(previous, text)
            with self.subTest(path=path), self.assertRaises(AssertionError):
                restore_d02_source(path, text.replace(previous, altered, 1))
