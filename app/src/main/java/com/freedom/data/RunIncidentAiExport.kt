package com.freedom.data

import com.freedom.core.logging.RunIncidentClassificationPolicy
import com.freedom.core.logging.RunIncidentEvidencePolicy
import com.freedom.core.logging.RunLogBudgetPolicy
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Sealed-run AI view over the EXISTING evidence files. Never creates an incident, takes a
 * screenshot, reads an Android node, or changes task/recovery state. Indexes refer to
 * canonical JSONL/JSON evidence instead of copying the original attachments.
 */
internal object RunIncidentAiExport {
    private const val MAX_INDEX_BYTES = 256 * 1024
    private const val MAX_INDEX_ROWS = 2_048
    private const val MAX_DECISION_ROWS = 32

    /** An application/export caller can request a run, time, task or incident subset. */
    data class Selection(
        val runId: String? = null,
        val sinceEpochMs: Long? = null,
        val untilEpochMs: Long? = null,
        val taskId: String? = null,
        val incidentId: String? = null
    ) {
        fun matches(run: String, timestamp: Long, task: String?, incident: String? = null): Boolean =
            (runId == null || runId == run) &&
                (sinceEpochMs == null || timestamp >= sinceEpochMs) &&
                (untilEpochMs == null || timestamp <= untilEpochMs) &&
                (taskId == null || taskId == task) &&
                (incidentId == null || incidentId == incident)
    }

    /** The default invocation produces a view for this sealed run only. */
    fun writeSealedRun(
        directory: File, runId: String, startedAt: Long, finishedAt: Long,
        mode: String, result: String, selection: Selection = Selection()
    ) {
        require(directory.isDirectory && directory.name == runId)
        val output = File(directory, "ai_evidence")
        if (!output.isDirectory) check(output.mkdirs())
        val selected = JSONArrayLines()
        val index = JSONArrayLines()
        var totalIncidentCount = 0
        val selectedIncidentSequences = mutableSetOf<Long>()
        val incidents = RunIncidentEvidenceStore.directories(directory)
        val pages = RunIncidentEvidenceStore.pageEvidenceFiles(directory)
        for (incident in incidents) {
            totalIncidentCount++
            val capture = jsonFile(File(incident, "capture.json"))
            val transaction = jsonFile(File(incident, "transaction.json"))
            val end = jsonFile(File(incident, "capture_end.json"))
            val trigger = triggerFromTimeline(File(incident, "timeline.jsonl"))
            val event = trigger?.let { runCatching { RunDiagnosticEventJsonCodec.decode(it) }.getOrNull() }
            val timestamp = event?.timestampEpochMs ?: 0L
            if (!selection.matches(runId, timestamp, event?.taskId, incident.name)) continue
            if (selection.incidentId != null) {
                File(incident, "timeline.jsonl").takeIf(File::isFile)?.bufferedReader(Charsets.UTF_8)?.useLines { lines ->
                    lines.forEach { raw ->
                        runCatching { JSONObject(raw).optJSONObject("event")?.optLong("sequence") }
                            .getOrNull()?.let(selectedIncidentSequences::add)
                    }
                }
            }
            val occurrenceCount = transaction?.optLong("occurrences", 1L) ?: 1L
            val classified = event?.let { RunIncidentClassificationPolicy.classify(it, occurrenceCount) }
            val status = end?.optString("captureStatus") ?: "MISSING_END"
            val outcome = transaction?.optString("state") ?: "NOT_EVALUATED"
            val linkedPages = pages.mapNotNull { file ->
                val doc = jsonFile(file) ?: return@mapNotNull null
                if (doc.optJSONObject("evidence")?.optString("incidentId") == incident.name) {
                    JSONObject()
                        .put("path", "../incidents/page_nodes/" + file.name)
                        .put("phase", doc.optJSONObject("evidence")?.optString("phase") ?: "UNKNOWN")
                        .put("capturedAtEpochMs", doc.optJSONObject("evidence")?.optLong("capturedAtEpochMs"))
                        .put("captureDelayMs", doc.optJSONObject("evidence")?.opt("captureDelayMs") ?: JSONObject.NULL)
                        .put("nodeEvidenceLevels", doc.optJSONObject("evidence")?.optJSONArray("levels") ?: JSONObject().put("status", "LEGACY"))
                } else null
            }
            val evidence = JSONObject()
                .put("nodeTrees", org.json.JSONArray(linkedPages))
                .put("screenshot", JSONObject().put("status", "MISSING")
                    .put("reason", "NO_VERIFIED_INCIDENT_LINK"))
                .put("ocr", JSONObject().put("status", "MISSING")
                    .put("reason", "NO_VERIFIED_INCIDENT_LINK"))
                .put("unlinkedEvidenceMayExist", pages.isNotEmpty())
                .put("timestampStatus", if (timestamp > 0) "EVENT_TIMESTAMP" else "MISSING_TRIGGER")
            val summary = JSONObject()
                .put("schemaVersion", 1)
                .put("incidentId", incident.name)
                .put("runId", runId)
                .put("taskId", event?.taskId ?: JSONObject.NULL)
                .put("traceId", event?.traceId ?: JSONObject.NULL)
                .put("observationId", linkedObservationId(event))
                .put("observationIdSource", if (event?.windowId != null && event.pageGeneration != null)
                    "DERIVED_WINDOW_GENERATION_NOT_PRODUCER_ID" else "MISSING")
                .put("triggerEventSequence", event?.sequence ?: JSONObject.NULL)
                .put("triggerAtEpochMs", if (timestamp > 0) timestamp else JSONObject.NULL)
                .put("kind", classified?.kind?.name ?: "UNKNOWN")
                .put("captureTier", classified?.captureTier?.name ?: "SUMMARY")
                .put("captureReason", "DIAGNOSTIC_ONLY")
                .put("severity", event?.level?.name ?: "UNKNOWN")
                .put("occurrences", occurrenceCount)
                .put("captureStatus", status)
                .put("recoveryOutcome", outcome)
                .put("recoveryOutcomeSource", "TRANSACTION_STATE_NOT_BUSINESS_PROOF")
                .put("capture", capture ?: JSONObject.NULL)
                .put("transaction", transaction ?: JSONObject.NULL)
                .put("end", end ?: JSONObject.NULL)
                .put("timelinePath", "timeline.jsonl")
                .put("decisionTracePath", "decision_trace.jsonl")
                .put("evidencePath", "evidence.json")
                .put("recoveryPath", "recovery_result.json")
            writeAtomic(File(incident, "recovery_result.json"), JSONObject()
                .put("schemaVersion", 1)
                .put("incidentId", incident.name)
                .put("state", outcome)
                .put("sourcePath", "transaction.json")
                .put("status", if (outcome == "RESOLVED") "EXPLICIT_TRANSACTION_TERMINAL"
                    else "NOT_VERIFIED_BUSINESS_RECOVERY")
                .toString())
            writeAtomic(File(incident, "incident.json"), summary.toString())
            writeAtomic(File(incident, "evidence.json"), evidence.toString())
            writeDecisionReferences(incident)
            index.add(JSONObject()
                .put("incidentId", incident.name)
                .put("runId", runId)
                .put("taskId", event?.taskId ?: JSONObject.NULL)
                .put("triggerAtEpochMs", if (timestamp > 0) timestamp else JSONObject.NULL)
                .put("kind", summary.getString("kind"))
                .put("captureTier", summary.getString("captureTier"))
                .put("occurrences", occurrenceCount)
                .put("recoveryOutcome", outcome)
                .put("incidentPath", "../incidents/" + incident.name + "/incident.json")
                .put("timelinePath", "../incidents/" + incident.name + "/timeline.jsonl")
                .put("evidencePath", "../incidents/" + incident.name + "/evidence.json"))
        }
        writeAtomic(File(output, "incident_index.jsonl"), index.content())
        val events = File(directory, "events.jsonl")
        var retained = 0L
        var omitted = 0L
        if (events.isFile) {
            events.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    val json = runCatching { JSONObject(line) }.getOrNull() ?: continue
                    if (selection.incidentId != null &&
                        json.optLong("sequence") !in selectedIncidentSequences) continue
                    if (!selection.matches(runId, json.optLong("timestampEpochMs"),
                            json.optString("taskId"), selection.incidentId)) continue
                    val pointer = JSONObject()
                        .put("sequence", json.optLong("sequence"))
                        .put("timestampEpochMs", json.optLong("timestampEpochMs"))
                        .put("taskId", json.optString("taskId"))
                        .put("eventType", json.optString("eventType"))
                        .put("level", json.optString("level"))
                        .put("sourcePath", "../events.jsonl")
                        .put("eventId", json.optString("eventId"))
                    if (selected.add(pointer)) retained++ else omitted++
                }
            }
        }
        writeAtomic(File(output, "timeline.jsonl"), selected.content())
        val counters = jsonFile(File(directory, "diagnostic_counters.json"))
        val metrics = JSONObject()
            .put("runId", runId)
            .put("incidentCount", totalIncidentCount)
            .put("selectedIncidentCount", index.count)
            .put("selectedTimelinePointers", retained)
            .put("omittedTimelinePointers", omitted)
            .put("sourceEventsStatus", if (events.isFile) "SEALED_SOURCE" else "MISSING")
            .put("countersPath", "../diagnostic_counters.json")
            .put("eventQueueDropped", counters?.optLong("queueDroppedEvents") ?: JSONObject.NULL)
            .put("incidentRejected", counters?.optLong("incidentRejected") ?: JSONObject.NULL)
        writeAtomic(File(output, "resource_metrics.jsonl"), metrics.toString() + "\n")
        writeAtomic(File(output, "environment.json"), JSONObject()
            .put("schemaVersion", 1).put("runId", runId)
            .put("androidVersion", JSONObject.NULL)
            .put("deviceMetadataStatus", "NOT_COLLECTED_NO_SYNTHESIS").toString())
        writeAtomic(File(output, "configuration.json"), JSONObject()
            .put("schemaVersion", 1)
            .put("runMode", mode)
            .put("privateSettings", "NOT_EXPORTED")
            .put("incidentCaptureLimit", RunLogBudgetPolicy.MAX_INCIDENT_CAPTURES)
            .put("nodeCaptureLimit", RunIncidentEvidenceStore.MAX_PAGE_EVIDENCE)
            .put("recoveryPolicy", "UNCHANGED_NO_BUSINESS_DECISION").toString())
        writeAtomic(File(output, "run_summary.json"), JSONObject()
            .put("schemaVersion", 1).put("runId", runId)
            .put("startedAtEpochMs", startedAt)
            .put("finishedAtEpochMs", finishedAt)
            .put("result", result)
            .put("diagnosticReportPath", "../diagnostic_report.json")
            .put("selectedIncidentCount", index.count)
            .put("selection", selectionJson(selection))
            .put("completeness", if (omitted == 0L) "INDEX_BOUNDED_SOURCE_CHECK_REQUIRED" else "INDEX_TRUNCATED")
            .toString())
        writeAtomic(File(output, "README_AI.md"), """
# Freedom AI incident evidence

This is a diagnostic-only, privacy-conscious index, not a verified business outcome.
Use incident_index.jsonl -> incidentPath -> incident timeline/decision trace.
Original event payloads remain in ../events.jsonl; pointers avoid duplicates.
BEFORE is LAST_KNOWN, TRIGGER is AT_TRIGGER, AFTER is POST_TRIGGER.
POST_RECOVERY requires a verified terminal event; otherwise recovery remains unknown.
Node, OCR and screenshot evidence may be absent or unlinked; never infer an image.
Timestamps are producer/event timestamps; clock delay is unknown unless recorded.
Do not treat UNKNOWN or RETRYABLE diagnostic labels as business recovery decisions.
Read resource_metrics.jsonl for missing, omitted, rejected and bounded evidence.
""".trimIndent() + "\n")
        val names = listOf("README_AI.md", "environment.json", "configuration.json",
            "run_summary.json", "incident_index.jsonl", "timeline.jsonl", "resource_metrics.jsonl")
        val files = org.json.JSONArray()
        names.forEach { name -> val file = File(output, name)
            files.put(JSONObject().put("path", name).put("sizeBytes", file.length())) }
        writeAtomic(File(output, "manifest.json"), JSONObject()
            .put("schemaVersion", 1)
            .put("runId", runId)
            .put("format", "JSONL_TIMELINE_JSON_EVIDENCE")
            .put("completeOriginalEventBytesDuplicated", false)
            .put("sourceRunPath", "..")
            .put("incidentCount", index.count)
            .put("originalIncidentCount", totalIncidentCount)
            .put("selection", selectionJson(selection))
            .put("files", files).toString())
    }

    private fun linkedObservationId(event: com.freedom.core.logging.RunDiagnosticEvent?): Any =
        if (event?.windowId != null && event.pageGeneration != null)
            event.runId + ":window:" + event.windowId + ":generation:" + event.pageGeneration
        else JSONObject.NULL

    private fun selectionJson(s: Selection): JSONObject = JSONObject()
        .put("runId", s.runId ?: JSONObject.NULL)
        .put("sinceEpochMs", s.sinceEpochMs ?: JSONObject.NULL)
        .put("untilEpochMs", s.untilEpochMs ?: JSONObject.NULL)
        .put("taskId", s.taskId ?: JSONObject.NULL)
        .put("incidentId", s.incidentId ?: JSONObject.NULL)

    private fun triggerFromTimeline(file: File): JSONObject? {
        if (!file.isFile) return null
        file.bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.forEach { line ->
                val json = runCatching { JSONObject(line) }.getOrNull() ?: return@forEach
                if (json.optString("phase") == "TRIGGER") return json.optJSONObject("event")
            }
        }
        return null
    }

    private fun writeDecisionReferences(incident: File) {
        val lines = JSONArrayLines(maxRows = MAX_DECISION_ROWS, maxBytes = 32 * 1024)
        val source = File(incident, "timeline.jsonl")
        if (source.isFile) {
            source.bufferedReader(Charsets.UTF_8).useLines { rows ->
                rows.forEach { raw ->
                    val envelope = runCatching { JSONObject(raw) }.getOrNull() ?: return@forEach
                    val event = envelope.optJSONObject("event") ?: return@forEach
                    val decision = event.has("previousState") && !event.isNull("previousState") ||
                        event.has("currentState") && !event.isNull("currentState") ||
                        event.has("reason") && !event.isNull("reason") ||
                        event.has("result") && !event.isNull("result")
                    if (!decision) return@forEach
                    lines.add(JSONObject()
                        .put("eventSequence", event.optLong("sequence"))
                        .put("phase", if (event.optString("eventType") == "RECOVERY_TRANSACTION_RESOLVED" &&
                            event.optString("result") == "ACTIVE") "POST_RECOVERY"
                            else envelope.optString("phase"))
                        .put("rule", "NOT_EMITTED_BY_PRODUCER")
                        .put("decisionInput", JSONObject()
                            .put("previousState", event.opt("previousState") ?: JSONObject.NULL)
                            .put("windowId", event.opt("windowId") ?: JSONObject.NULL)
                            .put("pageGeneration", event.opt("pageGeneration") ?: JSONObject.NULL)
                            .put("inputOrigin", event.opt("inputOrigin") ?: JSONObject.NULL))
                        .put("reason", event.opt("reason") ?: JSONObject.NULL)
                        .put("expectedResult", "NOT_EMITTED_BY_PRODUCER")
                        .put("actualResult", event.opt("result") ?: JSONObject.NULL)
                        .put("currentState", event.opt("currentState") ?: JSONObject.NULL)
                        .put("nextAction", "NOT_EMITTED_BY_PRODUCER")
                        .put("sourcePath", "timeline.jsonl"))
                }
            }
        }
        writeAtomic(File(incident, "decision_trace.jsonl"), lines.content())
    }

    private fun jsonFile(file: File): JSONObject? =
        if (file.isFile && file.length() <= 512 * 1024)
            runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrNull() else null

    private class JSONArrayLines(
        private val maxRows: Int = MAX_INDEX_ROWS,
        private val maxBytes: Int = MAX_INDEX_BYTES
    ) {
        private val builder = StringBuilder()
        private var bytes = 0
        var count = 0
            private set
        fun add(doc: JSONObject): Boolean {
            val line = doc.toString() + "\n"
            val lineBytes = line.toByteArray(Charsets.UTF_8).size
            if (count >= maxRows || bytes + lineBytes > maxBytes) return false
            builder.append(line)
            bytes += lineBytes
            count++
            return true
        }
        fun content(): String = builder.toString()
    }

    private fun writeAtomic(file: File, text: String) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        try {
            tmp.writeText(text, Charsets.UTF_8)
            Files.move(tmp.toPath(), file.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
    }
}
