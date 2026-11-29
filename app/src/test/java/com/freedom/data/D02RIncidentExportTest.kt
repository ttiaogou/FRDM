package com.freedom.data

import com.freedom.core.logging.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** D02-R3/R5/R6: bounded reconstructed evidence from actual typed producer events. */
class D02RIncidentExportTest {
    @get:Rule val folder = TemporaryFolder()

    private fun writeRun(root: File): File {
        val dir = File(root, "run-test")
        assertTrue(dir.mkdirs())
        File(dir, "diagnostic_manifest.json").writeText("""{"schemaVersion":1}""")
        val incident = File(dir, "incidents/incident-2")
        assertTrue(incident.mkdirs())
        fun typed(sequence: Long, type: String, trace: String, level: RunLogLevel,
                  origin: String? = null, details: String? = null, result: String? = null) =
            RunDiagnosticInput(type, level, RunLogCategory.TASK, "State", "safe",
                taskId = "private", traceId = trace, result = result,
                inputOrigin = origin, inputOriginEvidence = details
            ).toEvent("run-test", sequence, 1_000L + sequence * 100L, sequence * 100L)
        val before = typed(1, "DIAGNOSTIC_SCREENSHOT_OBSERVED",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", RunLogLevel.INFO,
            "OCR_BATCH_HASH", "SOURCE_CALLBACK_VERIFIED", "SAVED")
        val trigger = typed(2, "DIAGNOSTIC_OCR_OBSERVED",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", RunLogLevel.WARN,
            "OCR_BATCH_HASH", "SOURCE_CALLBACK_VERIFIED", "FAILED")
        val decision = typed(3, "EVIDENCE_STATE_DECISION", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            RunLogLevel.INFO, "STATE_MACHINE_DECISION",
            "expected=RETRY_ON_FRESH_LIST;next=RECOVER_RETRYABLE_PRIVATE_LIST",
            "RETRYABLE").copy(reason = "INCOMPLETE_UNREAD_EVIDENCE")
        val events = listOf(before, trigger, decision)
        File(dir, "events.jsonl").writeText(events.joinToString("\n") {
            RunDiagnosticEventJsonCodec.encode(it)
        } + "\n")
        File(incident, "timeline.jsonl").writeText(
            listOf("BEFORE", "TRIGGER", "AFTER").zip(events).joinToString("\n") {
                """{"phase":"${it.first}","relation":"SAME_TRACE","event":${RunDiagnosticEventJsonCodec.encode(it.second)}}"""
            } + "\n")
        File(incident, "capture.json").writeText("""{"captureStatus":"OPEN"}""")
        File(incident, "transaction.json").writeText("""{"state":"OPEN","occurrences":1}""")
        File(incident, "capture_end.json").writeText("""{"captureStatus":"RUN_ENDED"}""")
        return dir
    }

    @Test fun exportsTrueProducerReferencesAndDecisionsWithNoExtraImageCopy() {
        val dir = writeRun(folder.root)
        RunIncidentAiExport.writeSealedRun(dir, dir.name, 1_000L, 1_900L, "AI", "STOPPED")
        val evidence = JSONObject(File(dir, "incidents/incident-2/evidence.json").readText())
        val incident = JSONObject(File(dir, "incidents/incident-2/incident.json").readText())
        val index = JSONObject(File(dir, "ai_evidence/incident_index.jsonl").readLines().single())
        assertEquals("FRDM_AI_INCIDENT_EVIDENCE", incident.getString("protocol"))
        assertEquals(2, incident.getInt("protocolVersion"))
        assertTrue(incident.getBoolean("diagnosticOnly"))
        assertEquals(incident.opt("incidentSignature"), index.opt("incidentSignature"))
        assertEquals(incident.optLong("consecutiveFailures"), index.optLong("consecutiveFailures"))
        assertEquals("resource_metrics", JSONObject(
            File(dir, "ai_evidence/resource_metrics.jsonl").readText().trim()
        ).getString("recordType"))
        assertEquals(1, evidence.getJSONArray("screenshotReferences").length())
        assertEquals(1, evidence.getJSONArray("ocrReferences").length())
        val first = evidence.getJSONArray("screenshotReferences").getJSONObject(0)
        assertEquals("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", first.getString("observationId"))
        assertEquals("LAST_KNOWN", first.getString("phase"))
        assertEquals("SOURCE_CALLBACK_REFERENCED",
            evidence.getJSONObject("screenshot").getString("status"))
        val trace = File(dir, "incidents/incident-2/decision_trace.jsonl").readLines()
        assertTrue(trace.any { it.contains("INCOMPLETE_UNREAD_EVIDENCE") &&
            it.contains("RECOVER_RETRYABLE_PRIVATE_LIST") })
        assertEquals(0L, File(dir, "incidents/incident-2/decision_trace_meta.json")
            .let { JSONObject(it.readText()).getLong("omitted") })
        assertTrue(File(dir, "ai_evidence/manifest.json").readText().contains("sha256"))
    }

    @Test fun filteredIncidentIncludesExactTerminalEvidenceAfterCaptureWindow() {
        val dir = File(folder.root, "late-recovery")
        assertTrue(dir.mkdirs())
        val store = RunIncidentEvidenceStore(dir, RunDiagnosticEventJsonCodec::encode)
        fun recovery(seq: Long, type: String, result: String, level: RunLogLevel, generation: Long = 7L) =
            RunDiagnosticInput(type, level, RunLogCategory.TASK, "UnifiedRecovery", "safe",
                taskId = "private", traceId = "recovery-proof", result = result, requestGeneration = generation)
                .toEvent(dir.name, seq, seq * 40_000L, seq * 40_000L)
        val trigger = recovery(1L, "RECOVERY_TRANSACTION_OPENED", "RECOVERING", RunLogLevel.WARN)
        val wrong = recovery(2L, "RECOVERY_TRANSACTION_RESOLVED", "ACTIVE", RunLogLevel.INFO, 8L)
        val terminal = recovery(3L, "RECOVERY_TRANSACTION_RESOLVED", "ACTIVE", RunLogLevel.INFO)
        store.observe(trigger, emptyList())
        store.expireAt(80_000L)
        store.observe(wrong, emptyList())
        store.observe(terminal, emptyList())
        store.finish()
        File(dir, "events.jsonl").writeText(listOf(trigger, wrong, terminal).joinToString("\n") {
            RunDiagnosticEventJsonCodec.encode(it)
        } + "\n")
        RunIncidentAiExport.writeSealedRun(dir, dir.name, 40_000L, 120_000L, "AI", "STOPPED")
        val incident = File(dir, "incidents/incident-1")
        val recovery = JSONObject(File(incident, "recovery_result.json").readText())
        assertEquals("EXACT_TERMINAL_EVENT", recovery.getString("terminalEvidenceStatus"))
        assertEquals(3L, recovery.getLong("terminalEvidenceSequence"))
        assertEquals("latest_evidence.json", recovery.getString("terminalEvidencePath"))
        // The canonical AI index is not itself the diagnostic seal. Preserve the
        // existing selected-export guard and provide the same seal fixture as writeRun.
        File(dir, "diagnostic_manifest.json").writeText("""{"schemaVersion":1}""")
        val selected = RunIncidentAiExport.writeSelectedRun(dir, dir.name, 40_000L, 120_000L, "AI", "STOPPED",
            RunIncidentAiExport.Selection(incidentId = "incident-1"), File(folder.root, "late-selection"))
        val pointers = File(selected, "timeline.jsonl").readLines().map { JSONObject(it).getLong("sequence") }
        assertEquals(listOf(1L, 3L), pointers)
        val index = JSONObject(File(selected, "incident_index.jsonl").readLines().single())
        assertEquals(3L, index.getLong("terminalEvidenceSequence"))
        assertEquals(File(incident, "latest_evidence.json").canonicalFile,
            File(selected, index.getString("terminalEvidencePath")).canonicalFile)

        // A mismatched terminal record must not be presented as proof of recovery.
        val latest = File(incident, "latest_evidence.json")
        latest.writeText("""{"phase":"TRANSACTION","relation":"EXACT_IDENTITY","event":${RunDiagnosticEventJsonCodec.encode(wrong.copy(sequence = 3L))}}""")
        RunIncidentAiExport.writeSealedRun(dir, dir.name, 40_000L, 120_000L, "AI", "STOPPED")
        val mismatched = JSONObject(File(incident, "recovery_result.json").readText())
        assertEquals("RESOLVED", mismatched.getString("state")) // stored state, not invented proof
        assertEquals("MISSING_OR_MISMATCHED_TERMINAL", mismatched.getString("terminalEvidenceStatus"))
        assertEquals("NOT_VERIFIED_BUSINESS_RECOVERY", mismatched.getString("status"))
        assertTrue(mismatched.isNull("terminalEvidenceSequence"))
    }

    @Test fun filteredExportNeverReplacesCanonicalIncidentOrTimeline() {
        val dir = writeRun(folder.root)
        RunIncidentAiExport.writeSealedRun(dir, dir.name, 1_000L, 1_900L, "AI", "STOPPED")
        val canonical = File(dir, "incidents/incident-2/incident.json").readText()
        val originalIndex = File(dir, "ai_evidence/incident_index.jsonl").readText()
        val selection = RunIncidentAiExport.Selection(incidentId = "incident-2", taskId = "private")
        val filtered = RunIncidentAiExport.writeSelectedRun(
            dir, dir.name, 1_000L, 1_900L, "AI", "STOPPED", selection,
            File(folder.root, "selected-view"))
        assertTrue(filtered.isDirectory)
        assertFalse(filtered.canonicalPath.startsWith(dir.canonicalPath + File.separator))
        assertTrue(File(filtered, "incident_index.jsonl").readText()
            .contains("../run-test/incidents/incident-2/incident.json"))
        assertTrue(File(filtered, "manifest.json").isFile)
        assertEquals(canonical, File(dir, "incidents/incident-2/incident.json").readText())
        assertEquals(originalIndex, File(dir, "ai_evidence/incident_index.jsonl").readText())
    }

    @Test fun combinedFiltersExcludeOtherIncidentsTasksAndTimes() {
        val dir = writeRun(folder.root)
        val source = File(dir, "events.jsonl")
        val incident = File(dir, "incidents/incident-2")
        val other = File(dir, "incidents/incident-4")
        assertTrue(other.mkdirs())
        val otherEvent = RunDiagnosticInput("OTHER_FAILURE", RunLogLevel.WARN,
            RunLogCategory.TASK, "State", "safe", taskId = "greetings")
            .toEvent(dir.name, 4L, 1_200L, 400L)
        val encoded = RunDiagnosticEventJsonCodec.encode(otherEvent)
        source.appendText(encoded + "\n")
        val unrelatedEvent = otherEvent.copy(sequence = 5L, taskId = "private")
        source.appendText(RunDiagnosticEventJsonCodec.encode(unrelatedEvent) + "\n")
        File(other, "timeline.jsonl").writeText("""{"phase":"TRIGGER","event":$encoded}""" + "\n")
        File(incident, "timeline.jsonl").appendText(
            """{"phase":"AFTER","event":$encoded}""" + "\n")
        RunIncidentAiExport.writeSealedRun(dir, dir.name, 1_000L, 1_900L, "AI", "STOPPED")
        val sealedFiles = dir.walkTopDown().filter(File::isFile)
            .associate { it.relativeTo(dir).path to it.readBytes().toList() }
        val selection = RunIncidentAiExport.Selection(
            runId = dir.name, sinceEpochMs = 1_200L, untilEpochMs = 1_200L,
            taskId = "private", incidentId = incident.name
        )
        val filtered = RunIncidentAiExport.writeSelectedRun(
            dir, dir.name, 1_000L, 1_900L, "AI", "STOPPED", selection,
            File(folder.root, "combined-selection")
        )
        val selectedIncident = JSONObject(File(filtered, "incident_index.jsonl").readLines().single())
        val selectedEvent = JSONObject(File(filtered, "timeline.jsonl").readLines().single())
        assertEquals(incident.name, selectedIncident.getString("incidentId"))
        assertEquals(2L, selectedEvent.getLong("sequence"))
        assertEquals(source.canonicalFile,
            File(filtered, selectedEvent.getString("sourcePath")).canonicalFile)
        assertEquals(sealedFiles, dir.walkTopDown().filter(File::isFile)
            .associate { it.relativeTo(dir).path to it.readBytes().toList() })
    }

    @Test fun evidenceExportRejectsWrongBatchAndPreservesActionIdentity() {
        val dir = writeRun(folder.root)
        val incident = File(dir, "incidents/incident-2")
        val timeline = File(incident, "timeline.jsonl")
        val rows = timeline.readLines().map(::JSONObject)
        val decision = rows.last().getJSONObject("event")
        decision.put("actionId", "verified-action")
        val unrelated = JSONObject(rows.first().toString())
        unrelated.getJSONObject("event").put("traceId", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")
        timeline.writeText((rows + unrelated).joinToString("\n") + "\n")

        RunIncidentAiExport.writeSealedRun(dir, dir.name, 1_000L, 1_900L, "AI", "STOPPED")

        val evidence = JSONObject(File(incident, "evidence.json").readText())
        assertEquals(1, evidence.getJSONArray("screenshotReferences").length())
        val decisions = File(incident, "decision_trace.jsonl").readLines().map(::JSONObject)
        val exported = decisions.single { it.getString("eventType") == "EVIDENCE_STATE_DECISION" }
        assertEquals("verified-action", exported.getString("actionId"))
        assertEquals(decision.getString("eventId"), exported.getString("eventId"))
        assertEquals(decision.getString("traceId"), exported.getString("traceId"))
    }

    @Test fun ocrReferencesOnlyAnUnambiguousEarlierScreenshotCallback() {
        val dir = writeRun(folder.root)
        val incident = File(dir, "incidents/incident-2")
        val timeline = File(incident, "timeline.jsonl")
        val rows = timeline.readLines().map(::JSONObject)
        val screenshot = rows.first().getJSONObject("event")
        screenshot.put("message", "kind=SCREENSHOT;status=SAVED;sampleName=frame.png")
        rows[1].getJSONObject("event").put("result", "PARTIAL")
        timeline.writeText(rows.joinToString("\n") + "\n")

        fun export(): JSONObject {
            RunIncidentAiExport.writeSealedRun(dir, dir.name, 1_000L, 1_900L, "AI", "STOPPED")
            return JSONObject(File(incident, "evidence.json").readText())
        }
        fun ocr(evidence: JSONObject) = evidence.getJSONArray("ocrReferences").getJSONObject(0)
        val evidence = export()
        val reference = evidence.getJSONArray("screenshotReferences").getJSONObject(0)
        assertEquals("REFERENCE_ONLY", reference.getString("attachmentStatus"))
        assertEquals("frame.png", reference.getString("sampleArchiveFileName"))
        assertEquals("SAME_BATCH_CALLBACK", ocr(evidence).getString("screenshotLinkStatus"))
        assertEquals(1L, ocr(evidence).getLong("screenshotEventSequence"))
        assertEquals("PARTIAL", ocr(evidence).getString("status"))

        val duplicate = JSONObject(rows.first().toString())
        duplicate.getJSONObject("event").put("sequence", 0)
        timeline.writeText((listOf(duplicate) + rows).joinToString("\n") + "\n")
        assertEquals("AMBIGUOUS_CAPTURE_CALLBACK", ocr(export()).getString("screenshotLinkStatus"))

        screenshot.put("sequence", 4)
        timeline.writeText(rows.joinToString("\n") + "\n")
        assertEquals("MISSING_CAPTURE_CALLBACK", ocr(export()).getString("screenshotLinkStatus"))
    }
}
