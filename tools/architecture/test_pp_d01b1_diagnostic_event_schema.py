"""AI-OBS D01-B1: additive, exact diagnostic event-schema compatibility gate."""
import re
import unittest
from pathlib import Path
from tools.architecture.test_pp_r00_freeze import git_blob

ROOT = Path(__file__).resolve().parents[2]
MODEL = "core/src/main/kotlin/com/freedom/core/logging/RunDiagnosticsModels.kt"
CODEC = "app/src/main/java/com/freedom/data/RunDiagnosticEventJsonCodec.kt"
BEFORE_MODEL = "6834ad927bea816fdadcf8db684af2e25f463b85"
AFTER_MODEL = "9594561053c79f362fbb1911592ee0c084eb0b32"
BEFORE_CODEC = "62c4d85a7afc2a4e818cd6477ba4405c76315d88"
AFTER_CODEC = "9e4d4c49d47295442956b206010327c3d5db234c"
FIELD_NAMES = ["schemaVersion","sequence","eventId","runId","taskId","traceId","processSessionId","observationId","captureId","requestId","parentEventId","incidentId","evidencePhase","capturedAtEpochMs","captureDelayMs","windowGeneration","evidenceTruncated","evidenceMissingReason","timestampEpochMs","elapsedRealtimeMs","level","category","component","eventType","message","actionId","windowId","packageName","activityClass","pageGeneration","inputOrigin","inputOriginEvidence","viewId","previousState","currentState","result","reason","errorType","severitySource","requestGeneration"]

def restore_codec_v2(source):
    """Restore only B1 substitutions; old R08-E inverse then proves historical SHA."""
    source = source.replace("import com.freedom.core.logging.RunDiagnosticEventSchema\n", "", 1)
    source = source.replace(
        ".put(RunDiagnosticEventSchema.SCHEMA_VERSION, RunDiagnosticEventSchema.CURRENT_VERSION)",
        '.put("schemaVersion", 2)', 1)
    for name in FIELD_NAMES[1:]:
        key = "RunDiagnosticEventSchema." + re.sub(r"([a-z])([A-Z])", r"\1_\2", name).upper()
        source = source.replace(f".put({key}, event.", f'.put("{name}", event.', 1)
        for operation in ("optString", "optLong", "optInt", "has", "isNull"):
            source = source.replace(f"json.{operation}({key})", f'json.{operation}("{name}")')
    return source

class PpD01B1DiagnosticEventSchemaTest(unittest.TestCase):
    def historical_exact_sources_and_historical_v2_inverse(self):
        model = (ROOT / MODEL).read_text(encoding="utf-8")
        codec = (ROOT / CODEC).read_text(encoding="utf-8")
        self.assertEqual(AFTER_MODEL, git_blob(model.encode("utf-8")))
        self.assertEqual(AFTER_CODEC, git_blob(codec.encode("utf-8")))
        self.assertEqual(BEFORE_CODEC, git_blob(restore_codec_v2(codec).encode("utf-8")))
        marker = "/** Severity levels are stable machine-readable values used by reports and UI filters. */"
        self.assertIn(marker, model)
        prefix = 'package com.freedom.core.logging\n\n'
        self.assertTrue(model.startswith(prefix))
        self.assertEqual(BEFORE_MODEL, git_blob((prefix + model[model.index(marker):]).encode("utf-8")))

    def test_names_version_and_full_nullable_coverage(self):
        model = (ROOT / MODEL).read_text(encoding="utf-8")
        codec = (ROOT / CODEC).read_text(encoding="utf-8")
        self.assertIn("const val CURRENT_VERSION = 2", model)
        self.assertIn("const val LEGACY_VERSION = 1", model)
        names = re.findall(r'const val ([A-Z_]+) = "([^"]+)"', model)
        self.assertEqual(FIELD_NAMES, [name for _, name in names])
        self.assertEqual(len(names), len(set(name for _, name in names)))
        self.assertEqual(1, codec.count(
            ".put(RunDiagnosticEventSchema.SCHEMA_VERSION, RunDiagnosticEventSchema.CURRENT_VERSION)"))
        for key, _ in names[1:]:
            self.assertIn(f".put(RunDiagnosticEventSchema.{key}, event.", codec)
        self.assertIn("val FIELD_NAMES: List<String> = listOf(", model)
        self.assertIn("LEGACY_INFERRED", model)
        self.assertIn("PRODUCER_DECLARED", model)

    def historical_mutations_cannot_silently_change_contract(self):
        codec = (ROOT / CODEC).read_text(encoding="utf-8")
        model = (ROOT / MODEL).read_text(encoding="utf-8")
        for old, new in (
            ("const val CURRENT_VERSION = 2", "const val CURRENT_VERSION = 3"),
            ('const val EVENT_ID = "eventId"', 'const val EVENT_ID = "traceId"'),
        ):
            self.assertIn(old, model)
            self.assertNotEqual(AFTER_MODEL, git_blob(model.replace(old, new, 1).encode("utf-8")))
        for old, new in (
            ("RunDiagnosticEventSchema.EVENT_TYPE", '"type"'),
            ("RunDiagnosticEventSchema.CURRENT_VERSION", "3"),
        ):
            self.assertIn(old, codec)
            self.assertNotEqual(BEFORE_CODEC, git_blob(
                restore_codec_v2(codec.replace(old, new, 1)).encode("utf-8")))
