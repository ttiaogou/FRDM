"""AI-OBS D01-B2/B5 exact typed ingress migration and compatibility regression."""
import unittest
from pathlib import Path
from tools.architecture.test_pp_r00_freeze import git_blob

ROOT = Path(__file__).resolve().parents[2]
MANAGER = "app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt"
CODEC = "app/src/main/java/com/freedom/data/RunDiagnosticEventJsonCodec.kt"
POLICY = "core/src/main/kotlin/com/freedom/core/logging/RunLogBudgetPolicy.kt"
BEFORE = "02fd54b52c18a9b0aae0cb0b4f31b6bdd6f65ba4"
AFTER = "f9d77c248ba6b47a66c4d4214e333fe2108cf959"

OLD_RECORD_INPUT = "    /** Typed producers share the same sequence, storage and lifecycle as legacy logs. */\n    @Synchronized\n    override fun recordInput(input: RunDiagnosticInput) {\n        val current = activeRun ?: return\n        val event = input.toEvent(\n            current.runId, current.nextSequence++, System.currentTimeMillis(), SystemClock.elapsedRealtime()\n        )\n        recordInternal(current, event,\n            allowDedup = input.level != RunLogLevel.ERROR && input.level != RunLogLevel.FATAL)\n    }\n\n"
NEW_RECORD_INPUT = "    /** Typed producers share the same sequence, storage and lifecycle as legacy logs. */\n    @Synchronized\n    override fun recordInput(input: RunDiagnosticInput) {\n        recordTypedInput(input,\n            allowDedup = input.level != RunLogLevel.ERROR && input.level != RunLogLevel.FATAL)\n    }\n\n    /** Single typed event conversion, identity allocation, and submission owner.\n     *  Each public entry retains its original deduplication admission policy.\n     */\n    @Synchronized\n    private fun recordTypedInput(input: RunDiagnosticInput, allowDedup: Boolean) {\n        val current = activeRun ?: return\n        val event = input.toEvent(\n            current.runId, current.nextSequence++, System.currentTimeMillis(), SystemClock.elapsedRealtime()\n        )\n        recordInternal(current, event, allowDedup = allowDedup)\n    }\n\n"
OLD_RECORD_STRUCTURED = "        val state = activeRun ?: return\n        val event = synchronized(this) {\n            if (activeRun !== state) return\n            RunDiagnosticInput(\n                eventType = eventType, level = level, category = category,\n                component = component, message = message, actionId = actionId,\n                windowId = windowId, previousState = previousState, currentState = currentState,\n                result = result, reason = reason, errorType = errorType, errorDetail = errorDetail,\n                packageName = packageName, activityClass = activityClass, pageGeneration = pageGeneration,\n                inputOrigin = inputOrigin, inputOriginEvidence = inputOriginEvidence, viewId = viewId\n            ).toEvent(state.runId, state.nextSequence++, System.currentTimeMillis(), SystemClock.elapsedRealtime())\n        }\n        recordInternal(state, event, allowDedup = result == \"DEDUPLICATED\")"
NEW_RECORD_STRUCTURED = "        recordTypedInput(\n            RunDiagnosticInput(\n                eventType = eventType, level = level, category = category,\n                component = component, message = message, actionId = actionId,\n                windowId = windowId, previousState = previousState, currentState = currentState,\n                result = result, reason = reason, errorType = errorType, errorDetail = errorDetail,\n                packageName = packageName, activityClass = activityClass, pageGeneration = pageGeneration,\n                inputOrigin = inputOrigin, inputOriginEvidence = inputOriginEvidence, viewId = viewId\n            ),\n            allowDedup = result == \"DEDUPLICATED\"\n        )"

def restore_manager_pre_b2(source):
    """Exact B2 inverse used ahead of the historical R10-B/R08-E inverses."""
    if git_blob(source.encode("utf-8")) != AFTER:
        raise AssertionError("D01-B2 current manager source changed")
    for new, old in ((NEW_RECORD_INPUT, OLD_RECORD_INPUT),
                     (NEW_RECORD_STRUCTURED, OLD_RECORD_STRUCTURED)):
        if source.count(new) != 1:
            raise AssertionError("D01-B2 ingress inverse anchor changed")
        source = source.replace(new, old, 1)
    if git_blob(source.encode("utf-8")) != BEFORE:
        raise AssertionError("D01-B2 original manager not reconstructed")
    return source

class PpD01B2TypedIngressMigrationTest(unittest.TestCase):
    def setUp(self):
        from tools.architecture.test_pp_d02_incident_evidence_migration import restore_d02_source
        from tools.architecture.test_pp_d02r_full_contract_migration import restore_d02r_source
        self.manager = restore_d02_source(MANAGER,
            restore_d02r_source(MANAGER, (ROOT / MANAGER).read_text(encoding="utf-8")))

    def test_exact_two_hunk_replacement_and_preserved_legacy_codec(self):
        self.assertEqual(AFTER, git_blob(self.manager.encode("utf-8")))
        self.assertEqual(BEFORE, git_blob(restore_manager_pre_b2(self.manager).encode("utf-8")))
        self.assertEqual("9e4d4c49d47295442956b206010327c3d5db234c",
                         git_blob((ROOT / CODEC).read_bytes()))
        self.assertEqual("fad6c0787d96293c5792583766d03402fbcf4dd3",
                         git_blob((ROOT / POLICY).read_bytes()))

    def test_one_typed_conversion_path_and_original_dedup_severity_contract(self):
        text = self.manager
        self.assertEqual(1, text.count("input.toEvent("))
        self.assertIn("private fun recordTypedInput(input: RunDiagnosticInput, allowDedup: Boolean)", text)
        self.assertIn("recordTypedInput(input,\n            allowDedup = input.level != RunLogLevel.ERROR && input.level != RunLogLevel.FATAL)", text)
        self.assertIn('allowDedup = result == "DEDUPLICATED"', text)
        self.assertIn("recordInternal(current, event, allowDedup = allowDedup)", text)
        self.assertIn("recordStructured(\n            eventType = eventType,\n            category = RunLogCategory.ERROR,\n            level = RunLogLevel.ERROR", text)
        self.assertIn("val event = RunLogBudgetPolicy.toEvent(", text)
        self.assertIn("event.errorDetail?.let { rawDetail ->", text)
        self.assertIn("event.errorDetail?.let { appendErrorDetailLine(state, event, it) }", text)
        self.assertIn("if (event.level == RunLogLevel.ERROR || event.level == RunLogLevel.FATAL)", text)
        self.assertIn("event.level == RunLogLevel.WARN -> RunEventRollingStore.Lane.WARNING", text)
        # Verify the structured API retains every named field and the old dedup admission.
        for field in ("eventType", "level", "category", "component", "message",
                      "actionId", "windowId", "previousState", "currentState", "result",
                      "reason", "errorType", "errorDetail", "packageName", "activityClass",
                      "pageGeneration", "inputOrigin", "inputOriginEvidence", "viewId"):
            self.assertIn(field + " = " + field, NEW_RECORD_STRUCTURED)

    def test_mutations_rejected_without_relaxing_historical_guards(self):
        for old, new in (
            ("input.toEvent(", "RunLogBudgetPolicy.toEvent("),
            ("input.level != RunLogLevel.ERROR", "input.level == RunLogLevel.ERROR"),
            ('allowDedup = result == "DEDUPLICATED"', "allowDedup = true"),
            ("recordInternal(current, event, allowDedup = allowDedup)",
             "recordInternal(current, event, allowDedup = true)"),
        ):
            self.assertIn(old, self.manager)
            with self.subTest(old=old), self.assertRaises(AssertionError):
                restore_manager_pre_b2(self.manager.replace(old, new, 1))
