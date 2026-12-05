package com.freedom.data

import com.freedom.core.logging.RunIncidentClassificationPolicy
import com.freedom.core.logging.RunDiagnosticEvent
import com.freedom.core.logging.RunIncidentKind
import com.freedom.core.logging.RunIncidentCaptureTier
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
        mode: String, result: String, selection: Selection = Selection(),
        outputDirectory: File = File(directory, "ai_evidence")
    ) {
        require(directory.isDirectory && directory.name == runId)
        val output = outputDirectory
        val canonical = selection == Selection() && output == File(directory, "ai_evidence")
        // Relative paths always point at the same immutable source run, including
        // independently exported filtered views outside the sealed source tree.
        val sourcePrefix = output.toPath().toAbsolutePath().normalize()
            .relativize(directory.toPath().toAbsolutePath().normalize())
            .toString().replace(File.separatorChar, '/')
        if (!output.isDirectory) check(output.mkdirs())
        val selected = JSONArrayLines()
        val index = JSONArrayLines()
        var rejectedIncidentRows = 0L
        var parseFailures = 0L
        var totalIncidentCount = 0
        val selectedIncidentSequences = mutableSetOf<Long>()
        var decisionOmittedCount = 0L
        var decisionParseFailureCount = 0L
        val incidents = RunIncidentEvidenceStore.directories(directory)
        val pages = RunIncidentEvidenceStore.pageEvidenceFiles(directory)
        for (incident in incidents) {
            totalIncidentCount++
            val capture = jsonFile(File(incident, "capture.json"))
            val transaction = jsonFile(File(incident, "transaction.json"))
            val end = jsonFile(File(incident, "capture_end.json"))
            val trigger = triggerFromTimeline(File(incident, "timeline.jsonl"))
            val event = trigger?.let { runCatching { RunDiagnosticEventJsonCodec.decode(it) }.getOrNull() }
            if (trigger == null || event == null) parseFailures++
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
            val variants = transaction?.optJSONArray("failureVariants")
            val omittedVariants = transaction?.optLong("variantOmittedOccurrences", -1L) ?: -1L
            val variantCountsVerified = variants != null && variants.length() in 1..8 &&
                omittedVariants >= 0L && runCatching {
                    (0 until variants.length()).sumOf { index ->
                        variants.getJSONObject(index).getLong("occurrences").also { check(it > 0L) }
                    } + omittedVariants == occurrenceCount
                }.getOrDefault(false)
            val status = end?.optString("captureStatus") ?: "MISSING_END"
            val outcome = transaction?.optString("state") ?: "NOT_EVALUATED"
            // A terminal proof may arrive after the bounded timeline has closed.
            // Only the exact producer transaction key and recorded terminal sequence
            // can associate it; never infer recovery from another task or proximity.
            val transactionKey = event?.let(RunIncidentEvidencePolicy::transactionKey)
            val latestDocument = jsonFile(File(incident, "latest_evidence.json"))
            val latest = latestDocument?.optJSONObject("event")
                ?.let { runCatching { RunDiagnosticEventJsonCodec.decode(it) }.getOrNull() }
            val terminalEvidence = listOfNotNull(latest, event).firstOrNull { proof ->
                transactionKey != null && proof.sequence >= (event?.sequence ?: Long.MAX_VALUE) &&
                    proof.sequence == transaction?.optLong("lastEvidenceSequence", -1L) &&
                    RunIncidentEvidencePolicy.outcome(proof, transactionKey)?.let {
                        RunIncidentEvidencePolicy.Lifecycle.isTerminal(it) && it.name == outcome
                    } == true
            }
            val latestTrigger = listOfNotNull(event, latest,
                latestDocument?.optJSONObject("latestTrigger")?.let {
                    runCatching { RunDiagnosticEventJsonCodec.decode(it) }.getOrNull()
                }).firstOrNull { candidate ->
                    event != null && candidate.sequence == transaction?.optLong("lastTriggerSequence", -1L) &&
                        candidate.sequence >= event.sequence &&
                        candidate.runId == event.runId && candidate.taskId == event.taskId &&
                        candidate.parentEventId == event.parentEventId &&
                        RunIncidentEvidencePolicy.triggerLevel(candidate) != null &&
                        (candidate.eventId == event.eventId || (transactionKey != null &&
                            RunIncidentEvidencePolicy.transactionKey(candidate) == transactionKey))
                }
            val latestTriggerStatus = when {
                latestTrigger == null -> if (variantCountsVerified) "SUMMARY_ONLY" else "NOT_VERIFIED"
                latestTrigger.eventId == event?.eventId -> "FIRST_TRIGGER_TIMELINE"
                else -> "LATEST_ENVELOPE"
            }
            val terminalPath = terminalEvidence?.let {
                if (it === latest) "latest_evidence.json" else "timeline.jsonl"
            }
            val terminalStatus = when {
                terminalEvidence != null -> "EXACT_TERMINAL_EVENT"
                transactionKey == null -> "NO_CORRELATABLE_IDENTITY"
                outcome in setOf("RESOLVED", "INTERRUPTED") -> "MISSING_OR_MISMATCHED_TERMINAL"
                else -> "NO_EXACT_TERMINAL_EVENT"
            }
            if (selection.incidentId != null) terminalEvidence?.let {
                selectedIncidentSequences.add(it.sequence)
            }
            val continuation = latestDocument?.optJSONObject("firstEffectiveCycle")
            val continuationRows = continuation?.optJSONArray("rows")?.let { array ->
                runCatching {
                    check(array.length() <= RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES)
                    (0 until array.length()).map { RunDiagnosticEventJsonCodec.decode(array.getJSONObject(it)) }
                }.getOrNull()
            }
            val continuationOpening = continuationRows?.firstOrNull()
            val continuationEnd = continuationRows?.lastOrNull()
            val continuationStatus = continuation?.optString("status")
            val originalCycleRoot = if (continuationRows != null && event != null &&
                !event.parentEventId.isNullOrBlank()) runCatching {
                File(incident, "timeline.jsonl").bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.mapNotNull { raw ->
                        val row = JSONObject(raw)
                        if (row.optString("phase") != "BEFORE") null
                        else row.optJSONObject("event")?.let { RunDiagnosticEventJsonCodec.decode(it) }
                    }.firstOrNull { it.eventId == event.parentEventId }
                }
            }.getOrNull() else null
            val continuationVerified = transactionKey?.family == "RECOVERY" && outcome == "RESOLVED" &&
                terminalEvidence != null && event != null && continuation != null &&
                continuationRows != null && continuationOpening != null && continuationEnd != null &&
                continuationStatus in setOf("FIRST_CONFIRMED_CYCLE_FROZEN", "FIRST_CONFIRMED_CYCLE_BOUNDARIES_FROZEN") &&
                continuation.optLong("recoverySequence") == terminalEvidence.sequence &&
                !event.parentEventId.isNullOrBlank() &&
                continuation.optString("originalRootEventId") == event.parentEventId &&
                capture?.optString("cycleBeforeRootEventId") == event.parentEventId &&
                originalCycleRoot != null && originalCycleRoot.runId == runId &&
                originalCycleRoot.sequence < event.sequence &&
                originalCycleRoot.eventType == "BUSINESS_CYCLE_BOUNDARY" &&
                originalCycleRoot.currentState == "IN_PROGRESS" &&
                originalCycleRoot.result in setOf("PRIVATE_STARTED", "BROWSE_STARTED", "NEARBY_STARTED") &&
                originalCycleRoot.requestId == continuationOpening.requestId &&
                originalCycleRoot.requestGeneration == event.requestGeneration &&
                continuationOpening.eventId != event.parentEventId &&
                continuationOpening.sequence > terminalEvidence.sequence &&
                continuationOpening.runId == runId &&
                continuationOpening.requestGeneration == event.requestGeneration &&
                continuationOpening.inputOriginEvidence == when (event.taskId) {
                    "ACCOUNT_BROWSE", "NEARBY_BROWSE" -> event.taskId
                    "AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS" -> "AI_REPLY"
                    else -> null
                } &&
                continuation.optLong("frozenRecords") == continuationRows.size.toLong() &&
                (if (continuationStatus == "FIRST_CONFIRMED_CYCLE_FROZEN")
                    continuation.optLong("availableRecords") == continuationRows.size.toLong()
                else continuation.optLong("availableRecords") > continuationRows.size.toLong()) &&
                RunEventRollingStore.confirmedCycleRows(continuationRows)
            val resumedStatus = when {
                continuationVerified -> continuationStatus
                continuationRows != null -> "MISMATCHED_CONTINUATION_PROOF"
                continuationStatus != null && continuationStatus in setOf(
                    "QUEUE_LOSS_AFTER_RECOVERY_OPEN", "AUTHORITY_STAGE_CHANGED", "SUPERSEDED_BY_RECOVERY",
                    "FIRST_CONFIRMED_CYCLE_NOT_PUBLISHED", "FIRST_CONFIRMED_CYCLE_SOURCE_UNPROVEN",
                    "FIRST_CONFIRMED_CYCLE_BOUNDARY_BUDGET", "NO_CONFIRMED_CYCLE_BEFORE_RUN_END") -> continuationStatus
                else -> "NOT_RETAINED_OR_UNPROVEN"
            }
            if (selection.incidentId != null && continuationVerified)
                continuationRows.orEmpty().forEach { selectedIncidentSequences.add(it.sequence) }
            val linkedPages = pages.mapNotNull { file ->
                val doc = jsonFile(file, RunIncidentEvidenceStore.MAX_PAGE_EVIDENCE_BYTES) ?: return@mapNotNull null
                val node = doc.optJSONObject("evidence") ?: return@mapNotNull null
                if (node.optString("incidentId") != incident.name) return@mapNotNull null
                // The directory name alone is not a proof of attachment identity.
                // Revalidate the same exact trigger fields used by the node writer.
                val originalEvent = event ?: return@mapNotNull null
                if (transactionKey?.family != "OCR") {
                    val manifest = doc.optJSONObject("manifest") ?: return@mapNotNull null
                    val terminalSequence = node.optLong("recoveryTerminalSequence", -1L)
                    val targetEvent = if (terminalSequence >= 0L) {
                        terminalEvidence?.takeIf {
                            it.sequence == terminalSequence && RunIncidentEvidencePolicy.isExactRecoveryCaptureTarget(it) &&
                                node.optString("phase") == "POST_RECOVERY" &&
                                node.optString("observationId") == it.observationId
                        } ?: return@mapNotNull null
                    } else originalEvent
                    val windowOnly = RunIncidentEvidencePolicy.hasWindowOnlyTriggerEvidence(targetEvent)
                    val at = node.optLong("capturedAtEpochMs", -1L)
                    if (originalEvent.runId != runId ||
                        doc.optString("taskId") != originalEvent.taskId ||
                        node.optLong("triggerSequence", -1L) != originalEvent.sequence ||
                        (targetEvent.windowId ?: -1) < 0 ||
                        node.optInt("windowId", -1) != targetEvent.windowId ||
                        targetEvent.pageGeneration == null ||
                        node.optLong("pageGeneration", Long.MIN_VALUE) != targetEvent.pageGeneration ||
                        node.optLong("windowGeneration", Long.MIN_VALUE) != targetEvent.pageGeneration ||
                        (targetEvent.windowGeneration != null &&
                            targetEvent.windowGeneration != targetEvent.pageGeneration) ||
                        targetEvent.packageName.isNullOrBlank() ||
                        manifest.optString("packageName") != targetEvent.packageName ||
                        (!windowOnly && (targetEvent.activityClass.isNullOrBlank() ||
                            manifest.optString("activityClass") != targetEvent.activityClass)) ||
                        (transactionKey?.family == "RECOVERY" &&
                            doc.optLong("runGeneration", Long.MIN_VALUE) != originalEvent.requestGeneration) ||
                        node.optString("incidentLinkStatus") != (if (windowOnly)
                            "EXACT_TASK_WINDOW_GENERATION_ACTIVITY_UNAVAILABLE" else "EXACT_TASK_WINDOW_GENERATION") ||
                        node.optString("phase") !in setOf("AT_TRIGGER", "POST_TRIGGER", "POST_RECOVERY") ||
                        at < targetEvent.timestampEpochMs || at - targetEvent.timestampEpochMs > 30_000L ||
                        targetEvent.timestampEpochMs <= 0L
                    ) return@mapNotNull null
                }
                if (transactionKey?.family == "OCR") {
                    val original = event ?: return@mapNotNull null
                    val at = node.optLong("capturedAtEpochMs", -1L)
                    val phase = node.optString("phase")
                    val source = node.optString("observationIdSource") == "OCR_SOURCE_PAGE_OBSERVATION"
                    val timeMatches = if (source) phase == "LAST_KNOWN" && at in 1L..timestamp &&
                        node.optString("incidentLinkStatus") == "EXACT_OCR_SOURCE_PAGE"
                    else phase in setOf("AT_TRIGGER", "POST_TRIGGER", "POST_RECOVERY") && at >= timestamp
                    if (!timeMatches || doc.optString("taskId") != original.taskId ||
                        doc.optLong("runGeneration", Long.MIN_VALUE) != original.requestGeneration ||
                        node.optLong("triggerSequence", -1L) != original.sequence ||
                        node.optString("observationId") != original.observationId ||
                        node.optString("captureId") != original.captureId ||
                        node.optInt("windowId", -1) != original.windowId ||
                        node.optLong("pageGeneration", Long.MIN_VALUE) != original.pageGeneration ||
                        node.optLong("windowGeneration", Long.MIN_VALUE) != original.windowGeneration ||
                        doc.optJSONObject("manifest")?.optString("packageName") != original.packageName ||
                        doc.optJSONObject("manifest")?.optString("activityClass") != original.activityClass
                    ) return@mapNotNull null
                }
                run {
                    JSONObject()
                        .put("path", "../page_nodes/" + file.name)
                        .put("phase", doc.optJSONObject("evidence")?.optString("phase") ?: "UNKNOWN")
                        .put("capturedAtEpochMs", doc.optJSONObject("evidence")?.optLong("capturedAtEpochMs"))
                        .put("captureDelayMs", doc.optJSONObject("evidence")?.opt("captureDelayMs") ?: JSONObject.NULL)
                        .put("nodeEvidenceLevels", doc.optJSONObject("evidence")?.optJSONArray("levels") ?: JSONObject().put("status", "LEGACY"))
                        .put("truncated", doc.optJSONObject("manifest")?.opt("dumpTruncated") ?: JSONObject.NULL)
                        .put("exportedNodeCount", doc.optJSONObject("manifest")?.opt("exportedNodeCount") ?: JSONObject.NULL)
                        .put("observationId", doc.optJSONObject("evidence")?.opt("observationId") ?: JSONObject.NULL)
                        .put("observationIdSource", doc.optJSONObject("evidence")?.optString("observationIdSource") ?: "MISSING")
                }
            }
            val sourceNodePages = if (transactionKey?.family == "OCR") linkedPages.filter {
                it.optString("phase") == "LAST_KNOWN" &&
                    it.optString("observationIdSource") == "OCR_SOURCE_PAGE_OBSERVATION"
            } else emptyList()
            // Post-recovery observations must not satisfy a missing fault-time
            // node attachment. Recheck the persisted exact recovery terminal.
            val postRecoveryNodePages = linkedPages.filter {
                it.optString("phase") == "POST_RECOVERY" &&
                    transactionKey?.family == "RECOVERY" && outcome == "RESOLVED" &&
                    terminalEvidence?.let { proof ->
                        it.optLong("capturedAtEpochMs", -1L) > proof.timestampEpochMs
                    } == true
            }
            val liveNodePages = linkedPages.filter {
                it.optString("phase") in setOf("AT_TRIGGER", "POST_TRIGGER")
            }
            val multimodal = collectMultimodalReferences(File(incident, "timeline.jsonl"),
                timestamp, event?.traceId, event?.runId, event?.taskId)
            val screenshotRefs = multimodal.first
            val ocrRefs = multimodal.second
            val incidentScreenshot = File(incident, "screenshot.png")
            val incidentScreenshotStatus = jsonFile(File(incident, "screenshot_status.json"))
            val screenshotFilePresent = incidentScreenshot.isFile && incidentScreenshot.length() > 0L
            val windowOnlyScreenshot = incidentScreenshotStatus?.optString("contextStatus") ==
                "TRIGGER_WINDOW_MATCHED_ACTIVITY_UNAVAILABLE" &&
                event?.let(RunIncidentEvidencePolicy::hasWindowOnlyTriggerEvidence) == true
            val screenshotVerified = screenshotFilePresent &&
                incidentScreenshotStatus?.optString("status") == "CAPTURED" &&
                (incidentScreenshotStatus.optString("contextStatus") == "TRIGGER_WINDOW_MATCHED" ||
                    windowOnlyScreenshot)
            if (screenshotFilePresent) {
                screenshotRefs.put(JSONObject()
                    .put("kind", "INCIDENT_TRIGGER")
                    .put("phase", incidentScreenshotStatus?.optString("phase", "UNVERIFIED") ?: "UNVERIFIED")
                    .put("contextStatus", incidentScreenshotStatus?.optString("contextStatus", "UNKNOWN") ?: "UNKNOWN")
                    .put("recordedAtEpochMs", incidentScreenshotStatus?.optLong("recordedAtEpochMs", 0L)?.takeIf { it > 0L } ?: JSONObject.NULL)
                    .put("timestampSource", incidentScreenshotStatus?.optString("timestampSource")?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
                    .put("providerStartedAtEpochMs", incidentScreenshotStatus?.opt("providerStartedAtEpochMs") ?: JSONObject.NULL)
                    .put("persistedAtEpochMs", incidentScreenshotStatus?.opt("persistedAtEpochMs") ?: JSONObject.NULL)
                    .put("path", "screenshot.png")
                    .put("artifactStorage", "INCIDENT_DIRECTORY")
                    .put("attachmentStatus", if (screenshotVerified) "CAPTURED" else "CAPTURED_UNVERIFIED"))
            }
            val recoveryScreenshot = File(incident, "post_recovery_screenshot.png")
            val recoveryScreenshotStatus = jsonFile(File(incident, "post_recovery_screenshot_status.json"))
            val recoveryScreenshotVerified = terminalEvidence != null &&
                RunIncidentEvidencePolicy.isExactRecoveryCaptureTarget(terminalEvidence) &&
                recoveryScreenshot.isFile && recoveryScreenshot.length() > 0L &&
                recoveryScreenshotStatus?.optString("status") == "CAPTURED" &&
                recoveryScreenshotStatus.optString("contextStatus") == "TRIGGER_WINDOW_MATCHED" &&
                recoveryScreenshotStatus.optString("runId") == runId &&
                recoveryScreenshotStatus.optLong("terminalSequence", -1L) == terminalEvidence.sequence &&
                recoveryScreenshotStatus.optInt("windowId", -1) == terminalEvidence.windowId &&
                recoveryScreenshotStatus.optLong("pageGeneration", -1L) == terminalEvidence.pageGeneration &&
                recoveryScreenshotStatus.optLong("requestGeneration", -1L) == terminalEvidence.requestGeneration &&
                recoveryScreenshotStatus.optString("observationId") == terminalEvidence.observationId &&
                runCatching { sha256File(recoveryScreenshot) }.getOrNull() ==
                    recoveryScreenshotStatus.optString("contentSha256")
            if (recoveryScreenshotVerified) screenshotRefs.put(JSONObject()
                .put("kind", "RECOVERY_TARGET").put("phase", "POST_RECOVERY")
                .put("triggerSequence", recoveryScreenshotStatus?.optLong("terminalSequence"))
                .put("observationId", recoveryScreenshotStatus?.optString("observationId"))
                .put("providerStartedAtEpochMs", recoveryScreenshotStatus?.optLong("providerStartedAtEpochMs"))
                .put("recordedAtEpochMs", recoveryScreenshotStatus?.optLong("recordedAtEpochMs"))
                .put("timestampSource", recoveryScreenshotStatus?.optString("timestampSource"))
                .put("path", "post_recovery_screenshot.png").put("artifactStorage", "INCIDENT_DIRECTORY")
                .put("attachmentStatus", "CAPTURED"))
            val sourceScreenshot = File(incident, "last_known_screenshot.png")
            val sourceStatus = jsonFile(File(incident, "last_known_screenshot_status.json"))
            val sourceAt = sourceStatus?.optLong("capturedAtEpochMs", 0L) ?: 0L
            val sourceVerified = sourceScreenshot.isFile && sourceScreenshot.length() > 0L &&
                transactionKey?.family == "OCR" && sourceStatus?.optString("status") == "CAPTURED" &&
                sourceStatus.optString("phase") == "LAST_KNOWN" &&
                sourceStatus.optString("contextStatus") == "EXACT_OCR_SOURCE_BATCH" &&
                sourceStatus.optString("observationId") == event?.observationId &&
                sourceAt in 1L..timestamp
            if (sourceVerified) screenshotRefs.put(JSONObject()
                .put("kind", "OCR_SOURCE_FRAME").put("phase", "LAST_KNOWN")
                .put("observationId", event?.observationId)
                .put("capturedAtEpochMs", sourceAt).put("captureDelayMs", sourceAt - timestamp)
                .put("timestampSource", sourceStatus?.optString("timestampSource")?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
                .put("path", "last_known_screenshot.png").put("artifactStorage", "INCIDENT_DIRECTORY")
                .put("attachmentStatus", "CAPTURED"))
            val screenshotStatus = when {
                screenshotVerified -> "CAPTURED"
                screenshotFilePresent -> "CAPTURED_UNVERIFIED"
                incidentScreenshotStatus?.optString("status") == "CAPTURED" -> "MISSING"
                incidentScreenshotStatus != null -> incidentScreenshotStatus.optString("status", "MISSING")
                else -> "MISSING"
            }
            val firstNodeId = linkedPages.firstOrNull()?.optString("observationId")?.takeIf { it.isNotBlank() }
            val observedId = firstNodeId ?:
                event?.takeIf { it.inputOrigin == "OCR_BATCH_HASH" }?.traceId
            val nodeStatus = jsonFile(File(incident, "node_tree_status.json"))
            val recentScreenshot = recentSceneEvidence(incident, "screenshot", event, transaction,
                screenshotVerified, emptySet())
            val recentNode = recentSceneEvidence(incident, "node", event, transaction, false,
                liveNodePages.map { it.optString("path") }.toSet())
            val contextReferences = aiContextReferences(directory, event, transactionKey)
            val evidence = JSONObject()
                .put("recentScreenshot", recentScreenshot)
                .put("recentNodeTree", recentNode)
                .put("aiContextReferences", contextReferences)
                .put("sampleArchiveAssociation", JSONObject()
                    .put("status", if ((0 until screenshotRefs.length()).any {
                        screenshotRefs.optJSONObject(it)?.optString("artifactStorage") ==
                            "SESSION_SAMPLE_ARCHIVE_REFERENCE_UNVERIFIED"
                    }) "EXACT_SOURCE_CALLBACK_ARCHIVE_ENTRY_UNVERIFIED" else "RUN_PAIRING_ONLY")
                    .put("diagnosticRunId", runId)
                    .put("reason", "SAMPLE_ARCHIVE_MANIFEST_PAIRING_IS_NOT_INCIDENT_ATTACHMENT_PROOF"))
                .put("nodeTrees", org.json.JSONArray(linkedPages))
                .put("nodeTree", JSONObject()
                    .put("status", if (liveNodePages.isNotEmpty()) "CAPTURED" else "MISSING")
                    .put("reason", when {
                        liveNodePages.isNotEmpty() -> "EXACT_INCIDENT_NODE_LINK"
                        postRecoveryNodePages.isNotEmpty() -> "ONLY_POST_RECOVERY_NODE_AVAILABLE"
                        nodeStatus?.optString("status") == "CAPTURED" -> "NODE_ATTACHMENT_MISSING_OR_UNLINKED"
                        nodeStatus != null -> nodeStatus.optString("reason", "NO_VERIFIED_MATCHING_NODE_TREE")
                        else -> "NO_VERIFIED_NODE_LINK_OR_STATUS"
                    }))
                .put("postRecoveryScreenshot", JSONObject()
                    .put("status", if (recoveryScreenshotVerified) "CAPTURED" else "MISSING")
                    .put("reason", if (recoveryScreenshotVerified) "EXACT_RECOVERY_TERMINAL_WINDOW"
                        else recoveryScreenshotStatus?.optString("reason") ?: "NO_VERIFIED_POST_RECOVERY_FRAME"))
                .put("postRecoveryNodeTree", JSONObject()
                    .put("status", if (postRecoveryNodePages.isNotEmpty()) "CAPTURED" else "MISSING")
                    .put("reason", if (postRecoveryNodePages.isNotEmpty()) "EXACT_RECOVERY_TERMINAL_NODE"
                        else "NO_VERIFIED_POST_RECOVERY_NODE"))
                .put("lastKnownNodeTree", JSONObject()
                    .put("status", if (sourceNodePages.isNotEmpty()) "CAPTURED" else "MISSING")
                    .put("reason", if (sourceNodePages.isNotEmpty()) "EXACT_OCR_SOURCE_PAGE"
                        else if (nodeStatus?.optString("lastKnownStatus") == "CAPTURED") "SOURCE_NODE_ATTACHMENT_UNVERIFIED"
                        else nodeStatus?.optString("lastKnownReason")?.takeIf { it.isNotBlank() }
                            ?: "NO_VERIFIED_SOURCE_NODE_TREE"))
                .put("screenshotReferences", screenshotRefs)
                .put("ocrReferences", ocrRefs)
                .put("screenshot", JSONObject().put("status",
                    screenshotStatus)
                    .put("reason", when {
                        screenshotVerified && windowOnlyScreenshot -> "INCIDENT_TRIGGER_CAPTURE_ACTIVITY_UNAVAILABLE"
                        screenshotVerified -> "INCIDENT_TRIGGER_CAPTURE"
                        screenshotFilePresent && incidentScreenshotStatus?.optString("status") == "CAPTURED" ->
                            incidentScreenshotStatus.optString("contextStatus", "TRIGGER_CONTEXT_UNVERIFIED")
                        screenshotFilePresent -> "SCREENSHOT_METADATA_MISSING_OR_INCONSISTENT"
                        incidentScreenshotStatus?.optString("status") == "CAPTURED" -> "SCREENSHOT_FILE_MISSING"
                        else -> incidentScreenshotStatus?.optString("reason", "NO_VERIFIED_INCIDENT_LINK")
                            ?: "NO_SCREENSHOT_STATUS"
                    }))
                .put("lastKnownScreenshot", JSONObject()
                    .put("status", if (sourceVerified) "CAPTURED" else "MISSING")
                    .put("reason", if (sourceVerified) "EXACT_OCR_SOURCE_FRAME"
                        else if (sourceStatus?.optString("status") == "CAPTURED") "SOURCE_ATTACHMENT_UNVERIFIED"
                        else sourceStatus?.optString("reason") ?: "NO_VERIFIED_SOURCE_FRAME"))
                .put("ocr", JSONObject().put("status",
                    if (ocrRefs.length() > 0) "SOURCE_CALLBACK_REFERENCED" else "MISSING")
                    .put("reason", if (ocrRefs.length() > 0) "SOURCE_EVENT_LINKED"
                        else "NO_VERIFIED_INCIDENT_LINK"))
                .put("unlinkedEvidenceMayExist", pages.isNotEmpty())
                .put("unverifiedAttachmentCount", (if (!screenshotVerified) 1 else 0) +
                    (if (ocrRefs.length() == 0) 1 else 0) +
                    (if (liveNodePages.isEmpty()) 1 else 0))
                .put("timestampStatus", if (timestamp > 0) "EVENT_TIMESTAMP" else "MISSING_TRIGGER")
            val incidentSignature = transaction?.optString("incidentSignature")
                ?.takeIf { it.isNotBlank() }
                ?: capture?.optString("incidentSignature")?.takeIf { it.isNotBlank() }
            val consecutiveFailures = transaction?.optLong("consecutiveFailures")
                ?: capture?.optLong("consecutiveFailures") ?: 1L
            // The incident writer owns classification. Do not mix the original trigger
            // with the latest streak or overwrite a sealed classification during export.
            val currentKind = transaction?.optString("currentKind")
                ?.takeIf { value -> RunIncidentKind.entries.any { it.name == value } }
            val currentTier = transaction?.optString("currentCaptureTier")
                ?.takeIf { value -> RunIncidentCaptureTier.entries.any { it.name == value } }
            val storedSequence = transaction?.optLong("lastTriggerSequence", -1L) ?: -1L
            val sealedClassification = currentKind != null && currentTier != null &&
                event != null && transaction?.optLong("firstTriggerSequence", -1L) == event.sequence &&
                storedSequence in event.sequence..(transaction?.optLong("lastEvidenceSequence", -1L) ?: -1L)
            val firstKind = capture?.optString("diagnosticKind")
                ?.takeIf { value -> RunIncidentKind.entries.any { it.name == value } }
            val firstTier = capture?.optString("captureTier")
                ?.takeIf { value -> RunIncidentCaptureTier.entries.any { it.name == value } }
            // Old directories may lack the writer's latest classification. Preserve their
            // original capture classification (or derive solely from the first event).
            val legacyCapture = firstKind != null && firstTier != null
            val legacyInitial = if (!legacyCapture) event?.let { RunIncidentClassificationPolicy.classify(it) } else null
            val initialKind = if (legacyCapture) firstKind else legacyInitial?.kind?.name
            val initialTier = if (legacyCapture) firstTier else legacyInitial?.captureTier?.name
            val classificationSource = when {
                sealedClassification -> "SEALED_TRANSACTION"
                legacyCapture -> "LEGACY_INITIAL_CAPTURE"
                event != null -> "LEGACY_INITIAL_TRIGGER_DERIVED"
                else -> "MISSING"
            }
            val peakKind = transaction?.optString("highestKind")
                ?.takeIf { value -> RunIncidentKind.entries.any { it.name == value } }
            val peakTier = transaction?.optString("highestCaptureTier")
                ?.takeIf { value -> RunIncidentCaptureTier.entries.any { it.name == value } }
            val peakSequence = transaction?.optLong("highestClassificationSequence", -1L) ?: -1L
            val sealedPeak = sealedClassification && peakKind != null && peakTier != null &&
                event != null && peakSequence in event.sequence..storedSequence
            val summary = protocol(JSONObject()
                .put("schemaVersion", 1)
                .put("incidentId", incident.name)
                .put("runId", runId)
                .put("taskId", event?.taskId ?: JSONObject.NULL)
                .put("traceId", event?.traceId ?: JSONObject.NULL)
                .put("observationId", observedId ?: JSONObject.NULL)
                .put("observationIdSource", when {
                    firstNodeId != null -> "LINKED_NODE_SNAPSHOT_DERIVED"
                    event?.inputOrigin == "OCR_BATCH_HASH" -> "OCR_BATCH_HASH"
                    else -> "MISSING"
                })
                .put("triggerEventSequence", event?.sequence ?: JSONObject.NULL)
                .put("triggerAtEpochMs", if (timestamp > 0) timestamp else JSONObject.NULL)
                .put("kind", (if (sealedClassification) currentKind else initialKind) ?: "UNKNOWN")
                .put("captureTier", (if (sealedClassification) currentTier else initialTier) ?: "SUMMARY")
                .put("classificationSource", classificationSource)
                .put("classificationSequence", if (sealedClassification) storedSequence else event?.sequence ?: JSONObject.NULL)
                .put("classificationConsecutiveFailures", if (sealedClassification) consecutiveFailures
                    else if (legacyCapture) capture?.optLong("consecutiveFailures", 1L) ?: 1L else 1L)
                .put("firstKind", initialKind ?: JSONObject.NULL)
                .put("firstCaptureTier", initialTier ?: JSONObject.NULL)
                .put("highestKind", if (sealedPeak) peakKind else JSONObject.NULL)
                .put("highestCaptureTier", if (sealedPeak) peakTier else JSONObject.NULL)
                .put("highestClassificationSequence", if (sealedPeak) peakSequence else JSONObject.NULL)
                .put("captureReason", "DIAGNOSTIC_ONLY")
                .put("severity", event?.level?.name ?: "UNKNOWN")
                .put("highestAdmittedLevel", transaction?.optString("highestLevel")?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
                .put("occurrences", occurrenceCount)
                .put("failureVariantStatus", if (variantCountsVerified) "BOUNDED_WRITER_SUMMARY" else "NOT_VERIFIED")
                .put("failureVariantCount", if (variantCountsVerified) variants?.length() else JSONObject.NULL)
                .put("variantOmittedOccurrences", if (variantCountsVerified) omittedVariants else JSONObject.NULL)
                .put("detailAggregationEligibleOccurrences", transaction?.opt("aggregatedDetailOccurrences") ?: JSONObject.NULL)
                .put("recentScreenshotStatus", recentScreenshot.optString("status"))
                .put("recentNodeTreeStatus", recentNode.optString("status"))
                .put("aiContextReferenceStatus", contextReferences.optString("status"))
                .put("latestTriggerStatus", latestTriggerStatus)
                .put("latestTriggerSequence", latestTrigger?.sequence ?: JSONObject.NULL)
                .put("latestTriggerPath", when (latestTriggerStatus) {
                    "FIRST_TRIGGER_TIMELINE" -> "timeline.jsonl"
                    "LATEST_ENVELOPE" -> "latest_evidence.json"
                    else -> JSONObject.NULL
                })
                .put("captureStatus", status)
                .put("recoveryOutcome", outcome)
                .put("incidentSignature", incidentSignature ?: JSONObject.NULL)
                .put("consecutiveFailures", consecutiveFailures)
                .put("recoveryOutcomeSource", "TRANSACTION_STATE_NOT_BUSINESS_PROOF")
                .put("firstEffectiveCycleStatus", resumedStatus)
                .put("firstEffectiveCyclePath", if (continuationVerified) "latest_evidence.json" else JSONObject.NULL)
                .put("terminalEvidenceStatus", terminalStatus)
                .put("terminalEvidenceSequence", terminalEvidence?.sequence ?: JSONObject.NULL)
                .put("terminalEvidencePath", terminalPath ?: JSONObject.NULL)
                .put("capture", capture ?: JSONObject.NULL)
                .put("transaction", transaction ?: JSONObject.NULL)
                .put("end", end ?: JSONObject.NULL)
                .put("timelinePath", "timeline.jsonl")
                .put("decisionTracePath", "decision_trace.jsonl")
                .put("evidencePath", "evidence.json")
                .put("recoveryPath", "recovery_result.json"), "incident_summary", runId)
            if (canonical) writeAtomic(File(incident, "recovery_result.json"), JSONObject()
                .put("schemaVersion", 1)
                .put("incidentId", incident.name)
                .put("state", outcome)
                .put("sourcePath", "transaction.json")
                .put("status", if (outcome == "RESOLVED" && terminalEvidence != null)
                    "EXPLICIT_TRANSACTION_TERMINAL" else "NOT_VERIFIED_BUSINESS_RECOVERY")
                .put("terminalEvidenceStatus", terminalStatus)
                .put("terminalEvidenceSequence", terminalEvidence?.sequence ?: JSONObject.NULL)
                .put("terminalEvidencePath", terminalPath ?: JSONObject.NULL)
                .put("firstEffectiveCycleStatus", resumedStatus)
                .put("firstEffectiveCyclePath", if (continuationVerified) "latest_evidence.json" else JSONObject.NULL)
                .put("firstEffectiveCycleOpeningSequence", if (continuationVerified) continuationOpening?.sequence else JSONObject.NULL)
                .put("firstEffectiveCycleClosingSequence", if (continuationVerified) continuationEnd?.sequence else JSONObject.NULL)
                .put("firstEffectiveCycleFrozenRecords", if (continuationVerified) continuationRows?.size else JSONObject.NULL)
                .put("firstEffectiveCycleAvailableRecords", if (continuationVerified) continuation?.optLong("availableRecords") else JSONObject.NULL)
                .toString())
            if (canonical) {
                writeAtomic(File(incident, "incident.json"), summary.toString())
                writeAtomic(File(incident, "evidence.json"), evidence.toString())
                writeDecisionReferences(incident)
            }
            val decisionMeta = jsonFile(File(incident, "decision_trace_meta.json"))
            decisionOmittedCount += decisionMeta?.optLong("omitted", 0L) ?: 0L
            decisionParseFailureCount += decisionMeta?.optLong("unparseableSourceLines", 0L) ?: 0L
            if (!index.add(protocol(JSONObject()
                .put("incidentId", incident.name)
                .put("runId", runId)
                .put("taskId", event?.taskId ?: JSONObject.NULL)
                .put("triggerAtEpochMs", if (timestamp > 0) timestamp else JSONObject.NULL)
                .put("kind", summary.getString("kind"))
                .put("captureTier", summary.getString("captureTier"))
                .put("classificationSource", classificationSource)
                .put("classificationSequence", summary.opt("classificationSequence"))
                .put("classificationConsecutiveFailures", summary.opt("classificationConsecutiveFailures"))
                .put("firstKind", summary.opt("firstKind"))
                .put("firstCaptureTier", summary.opt("firstCaptureTier"))
                .put("highestKind", summary.opt("highestKind"))
                .put("highestCaptureTier", summary.opt("highestCaptureTier"))
                .put("highestClassificationSequence", summary.opt("highestClassificationSequence"))
                .put("highestAdmittedLevel", summary.opt("highestAdmittedLevel"))
                .put("occurrences", occurrenceCount)
                .put("failureVariantStatus", summary.opt("failureVariantStatus"))
                .put("failureVariantCount", summary.opt("failureVariantCount"))
                .put("variantOmittedOccurrences", summary.opt("variantOmittedOccurrences"))
                .put("detailAggregationEligibleOccurrences", summary.opt("detailAggregationEligibleOccurrences"))
                .put("recentScreenshotStatus", recentScreenshot.optString("status"))
                .put("recentNodeTreeStatus", recentNode.optString("status"))
                .put("aiContextReferenceStatus", contextReferences.optString("status"))
                .put("latestTriggerStatus", latestTriggerStatus)
                .put("latestTriggerSequence", latestTrigger?.sequence ?: JSONObject.NULL)
                .put("incidentSignature", incidentSignature ?: JSONObject.NULL)
                .put("consecutiveFailures", consecutiveFailures)
                .put("recoveryOutcome", outcome)
                .put("terminalEvidenceStatus", terminalStatus)
                .put("terminalEvidenceSequence", terminalEvidence?.sequence ?: JSONObject.NULL)
                .put("terminalEvidencePath", terminalPath?.let { sourcePrefix + "/incidents/" + incident.name + "/" + it } ?: JSONObject.NULL)
                .put("firstEffectiveCycleStatus", resumedStatus)
                .put("firstEffectiveCyclePath", if (continuationVerified)
                    sourcePrefix + "/incidents/" + incident.name + "/latest_evidence.json" else JSONObject.NULL)
                .put("recoveryPath", sourcePrefix + "/incidents/" + incident.name + "/recovery_result.json")
                .put("incidentPath", sourcePrefix + "/incidents/" + incident.name + "/incident.json")
                .put("timelinePath", sourcePrefix + "/incidents/" + incident.name + "/timeline.jsonl")
                .put("evidencePath", sourcePrefix + "/incidents/" + incident.name + "/evidence.json"),
                "incident_index_row", runId))) {
                rejectedIncidentRows++
            }
        }
        writeAtomic(File(output, "incident_index.jsonl"), index.content())
        val events = File(directory, "events.jsonl")
        var retained = 0L
        var omitted = 0L
        if (events.isFile) {
            events.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    val json = runCatching { JSONObject(line) }.getOrNull()
                    if (json == null) { parseFailures++; continue }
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
                        .put("sourcePath", sourcePrefix + "/events.jsonl")
                        .put("eventId", json.optString("eventId"))
                    if (selected.add(pointer)) retained++ else omitted++
                }
            }
        }
        writeAtomic(File(output, "timeline.jsonl"), selected.content())
        val countersFile = File(directory, "diagnostic_counters.json")
        val counters = jsonFile(countersFile)
        // An absent field is unknown, not a measured zero.
        fun measured(name: String): Any =
            (counters?.opt(name) as? Number)?.toLong()?.takeIf { it >= 0L } ?: JSONObject.NULL
        val resourceFile = File(directory, "resource_usage.json")
        val resource = jsonFile(resourceFile)
        val latestResource = resource?.optJSONObject("latest")
        val validResource = resource != null && resource.optInt("schemaVersion") == 1 &&
            resource.optString("runId") == runId && latestResource != null &&
            (latestResource.opt("elapsedMs") as? Number)?.toLong()?.let { it >= 0L } == true &&
            (latestResource.opt("knownDiskBytes") as? Number)?.toLong()?.let { it >= 0L } == true &&
            latestResource.opt("allKnownRootsRead") is Boolean
        val resourceStatus = when {
            !resourceFile.exists() -> "NOT_COLLECTED"
            !validResource -> "INVALID_OR_UNREADABLE_CHECKPOINT"
            result == "ABORTED_UNCLEANLY" -> "RECOVERED_CHECKPOINT_MAY_BE_INCOMPLETE"
            latestResource?.optBoolean("allKnownRootsRead") != true -> "PARTIAL_CHECKPOINT_FILE_AVAILABLE"
            else -> "CHECKPOINT_FILE_AVAILABLE"
        }
        val metrics = protocol(JSONObject()
            .put("runId", runId)
            .put("incidentCount", totalIncidentCount)
            .put("selectedIncidentCount", index.count)
            .put("selectedTimelinePointers", retained)
            .put("omittedTimelinePointers", omitted)
            .put("omittedDecisionTraceRows", decisionOmittedCount)
            .put("unparseableDecisionTraceRows", decisionParseFailureCount)
            .put("rejectedIncidentIndexRows", rejectedIncidentRows)
            .put("unparseableTimelineRows", parseFailures)
            .put("sourceEventsStatus", if (events.isFile) "SEALED_SOURCE" else "MISSING")
            .put("countersPath", sourcePrefix + "/diagnostic_counters.json")
            .put("countersStatus", if (counters != null) "AVAILABLE_FIELDS_ONLY" else if (countersFile.exists())
                "UNREADABLE" else "MISSING")
            .put("eventQueueDropped", measured("queueDroppedEvents"))
            .put("eventBudgetDropped", measured("budgetDroppedEvents"))
            .put("normalEvictedEvents", measured("normalEvictedEvents"))
            .put("aiReplyBoundaryCyclesPublished", measured("aiReplyBoundaryCyclesPublished"))
            .put("browseBoundaryCyclesPublished", measured("browseBoundaryCyclesPublished"))
            .put("nearbyBoundaryCyclesPublished", measured("nearbyBoundaryCyclesPublished"))
            .put("cycleBoundaryReplacedEvents", measured("cycleBoundaryReplacedEvents"))
            .put("cycleBoundaryReplacedBytes", measured("cycleBoundaryReplacedBytes"))
            .put("cycleBoundaryPublishFailures", measured("cycleBoundaryPublishFailures"))
            .put("cycleProcessPublishedEvents", measured("cycleProcessPublishedEvents"))
            .put("cycleProcessPublishedBytes", measured("cycleProcessPublishedBytes"))
            .put("cycleProcessReplacedEvents", measured("cycleProcessReplacedEvents"))
            .put("cycleProcessReplacedBytes", measured("cycleProcessReplacedBytes"))
            .put("privateConfirmedSendObservations", measured("privateConfirmedSendObservations"))
            .put("greetingsConfirmedSendObservations", measured("greetingsConfirmedSendObservations"))
            .put("privateCompletedSendObservations", measured("privateCompletedSendObservations"))
            .put("greetingsCompletedSendObservations", measured("greetingsCompletedSendObservations"))
            .put("publishedHandoffCycles", measured("publishedHandoffCycles"))
            .put("publishedImageVerifiedCycles", measured("publishedImageVerifiedCycles"))
            .put("publishedAiCycleElapsedMs", measured("publishedAiCycleElapsedMs"))
            .put("publishedBrowseCycleElapsedMs", measured("publishedBrowseCycleElapsedMs"))
            .put("incidentAggregatedDetailEvents", measured("incidentAggregatedDetailEvents"))
            .put("businessObservationStatisticsScope", "PUBLISHED_CAUSALLY_ADMITTED_FACTS_NOT_BUSINESS_QUOTA")
            .put("cycleRetentionScope", when {
                counters?.opt("cycleProcessPublishedEvents") is Number -> "EXACT_BOUNDARY_AND_ADMITTED_PROCESS_ROWS"
                counters?.opt("aiReplyBoundaryCyclesPublished") is Number -> "EXACT_BOUNDARY_ROWS_ONLY"
                else -> "NOT_COLLECTED"
            })
            .put("cycleRetentionCountStatus", when {
                counters?.opt("aiReplyBoundaryCyclesPublished") !is Number -> "NOT_COLLECTED"
                result == "ABORTED_UNCLEANLY" -> "RECOVERED_CHECKPOINT_MAY_BE_INCOMPLETE"
                else -> "COUNTER_SNAPSHOT"
            })
            .put("eventWriteFailures", measured("writeFailures"))
            .put("eventBytes", measured("eventBytes"))
            .put("incidentRejected", measured("incidentRejected"))
            .put("incidentPostLimited", measured("incidentPostLimited"))
            .put("incidentWriteFailures", measured("incidentWriteFailures"))
            .put("incidentResolved", measured("incidentResolved"))
            .put("incidentUnresolved", measured("incidentUnresolved"))
            .put("incidentInterrupted", measured("incidentInterrupted"))
            .put("resourceUsagePath", if (validResource)
                sourcePrefix + "/resource_usage.json" else JSONObject.NULL)
            .put("resourceUsageStatus", resourceStatus)
            .put("deviceResourceMeasurementStatus", "NOT_COLLECTED_NO_SYNTHESIS"),
            "resource_metrics", runId)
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
            .put("nodeCaptureLimit", JSONObject.NULL)
            .put("nodeEvidenceMaxBytes", RunIncidentEvidenceStore.MAX_PAGE_EVIDENCE_BYTES)
            .put("nodeRunEvidenceMaxBytes", RunIncidentEvidenceStore.MAX_RUN_PAGE_EVIDENCE_BYTES)
            .put("nodeContextEvidenceMaxBytes", RunIncidentEvidenceStore.MAX_CONTEXT_PAGE_EVIDENCE_BYTES)
            .put("nodeContextCaptureLimit", RunIncidentEvidenceStore.MAX_CONTEXT_PAGE_EVIDENCE)
            .put("recoveryPolicy", "UNCHANGED_NO_BUSINESS_DECISION").toString())
        writeAtomic(File(output, "run_summary.json"), protocol(JSONObject()
            .put("schemaVersion", 1).put("runId", runId)
            .put("startedAtEpochMs", startedAt)
            .put("finishedAtEpochMs", finishedAt)
            .put("result", result)
            .put("diagnosticReportPath", sourcePrefix + "/diagnostic_report.json")
            .put("selectedIncidentCount", index.count)
            .put("selection", selectionJson(selection))
            .put("sourceEventsStatus", if (events.isFile) "SEALED_SOURCE" else "MISSING")
            .put("completeness", if (events.isFile && omitted == 0L && rejectedIncidentRows == 0L &&
                parseFailures == 0L && decisionOmittedCount == 0L && decisionParseFailureCount == 0L)
                "INDEX_BOUNDED_SOURCE_CHECK_REQUIRED" else "INDEX_PARTIAL")
            .put("missingOrOmittedCount", omitted + rejectedIncidentRows + parseFailures +
                decisionOmittedCount + decisionParseFailureCount), "run_summary", runId).toString())
        writeAtomic(File(output, "README_AI.md"), """
# Freedom AI incident evidence

This is a diagnostic-only, privacy-conscious index, not a verified business outcome.
Use incident_index.jsonl -> incidentPath -> incident timeline/decision trace.
Original event payloads remain at sourceRunPath/events.jsonl; pointers avoid duplicates.
BEFORE is LAST_KNOWN, TRIGGER is AT_TRIGGER, AFTER is POST_TRIGGER.
POST_RECOVERY requires a verified terminal event; otherwise recovery remains unknown.
Node, OCR and screenshot evidence may be absent or unlinked; never infer an image.
Timestamps are producer/event timestamps; clock delay is unknown unless recorded.
Do not treat UNKNOWN or RETRYABLE diagnostic labels as business recovery decisions.
Read resource_metrics.jsonl for missing, omitted, rejected and bounded evidence.
Null metrics mean unavailable, not zero; byte checksums verify listed files only,
not capture completeness. A reference-only callback is not an attached image.
""".trimIndent() + "\n")
        val names = listOf("README_AI.md", "environment.json", "configuration.json",
            "run_summary.json", "incident_index.jsonl", "timeline.jsonl", "resource_metrics.jsonl")
        val files = org.json.JSONArray()
        names.forEach { name -> val file = File(output, name)
            files.put(JSONObject().put("path", name).put("sizeBytes", file.length())
                .put("sha256", sha256File(file))) }
        writeAtomic(File(output, "manifest.json"), protocol(JSONObject()
            .put("schemaVersion", 1)
            .put("format", "JSONL_TIMELINE_JSON_EVIDENCE")
            .put("completeOriginalEventBytesDuplicated", false)
            .put("sourceRunPath", sourcePrefix)
            .put("incidentCount", index.count)
            .put("originalIncidentCount", totalIncidentCount)
            .put("omittedIncidentIndexRows", rejectedIncidentRows)
            .put("unparseableTimelineRows", parseFailures)
            .put("selection", selectionJson(selection))
            .put("files", files), "manifest", runId).toString())
    }

    /**
     * The original sealed AI index is immutable to any selection request.
     * A bounded sibling view retains relative references to the one source run.
     */
    fun writeSelectedRun(
        directory: File, runId: String, startedAt: Long, finishedAt: Long,
        mode: String, result: String, selection: Selection, destination: File
    ): File {
        require(selection != Selection()) { "A filtered export must specify at least one filter" }
        require(selection.runId == null || selection.runId == runId) {
            "Selection cannot leave the source run"
        }
        check(File(directory, "diagnostic_manifest.json").isFile) {
            "Only a sealed run can be selectively indexed"
        }
        // A filtered view must never modify an already sealed run (including
        // its manifest hashes). The caller owns an external temporary directory.
        val source = directory.canonicalFile
        val output = destination.canonicalFile
        require(output != source && !output.path.startsWith(source.path + File.separator)) {
            "Selection output must stay outside the sealed source"
        }
        require(!output.exists()) { "Selection output already exists" }
        writeSealedRun(directory, runId, startedAt, finishedAt, mode, result,
            selection = selection, outputDirectory = output)
        return output
    }

    /** Only attach actual OCR/screenshot producer callbacks, never proximity guesses. */
    /** Recent scenes carry a separate capture proof, never replace first-fault,
     * source OCR or post-recovery evidence. Validate both the source identity
     * and the physical content before describing a reference as captured. */
    private fun recentSceneEvidence(incident: File, kind: String, first: RunDiagnosticEvent?,
                                    transaction: JSONObject?, firstScreenshotVerified: Boolean,
                                    firstNodePaths: Set<String>): JSONObject {
        val file = File(incident, RunIncidentEvidenceStore.recentMetadataName(kind))
        val expected = transaction?.optLong("lastTriggerSequence", -1L) ?: -1L
        val result = JSONObject().put("expectedTriggerSequence", expected.takeIf { it >= 0L } ?: JSONObject.NULL)
        val metadata = file.takeIf { it.isFile && it.length() <= RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES }
            ?.let(::jsonFile)
        if (first == null || expected <= first.sequence)
            return result.put("status", "NO_REPEATED_TRIGGER").put("reason", "FIRST_TRIGGER_ONLY")
        if (metadata == null)
            return result.put("status", "MISSING").put("reason", "NO_VERIFIED_RECENT_SCENE_METADATA")
        val key = RunIncidentEvidencePolicy.transactionKey(first)
        fun verify(entry: JSONObject?): JSONObject? = runCatching {
            if (entry == null || key == null ||
                transaction?.optLong("firstTriggerSequence", -1L) != first.sequence ||
                (transaction?.optLong("occurrences", 0L) ?: 0L) < 2L) return@runCatching null
            val proof = RunDiagnosticEventJsonCodec.decode(entry.getJSONObject("trigger"))
            val at = entry.optLong("capturedAtEpochMs", -1L)
            val context = entry.optString("contextStatus")
            val path = entry.optString("path")
            if (proof.sequence <= first.sequence || proof.sequence > expected ||
                proof.runId != first.runId || proof.taskId != first.taskId ||
                proof.parentEventId != first.parentEventId ||
                RunIncidentEvidencePolicy.transactionKey(proof) != key ||
                RunIncidentEvidencePolicy.triggerLevel(proof) == null ||
                !RunIncidentEvidencePolicy.hasPhysicalTriggerWindow(proof) ||
                at - proof.timestampEpochMs !in 0L..30_000L ||
                entry.optString("phase") != (if (at == proof.timestampEpochMs) "AT_TRIGGER" else "POST_TRIGGER") ||
                context != (if (RunIncidentEvidencePolicy.hasWindowOnlyTriggerEvidence(proof))
                    "TRIGGER_WINDOW_MATCHED_ACTIVITY_UNAVAILABLE" else "TRIGGER_WINDOW_MATCHED")) return@runCatching null
            val firstPath = if (kind == "screenshot") path == "screenshot.png" && firstScreenshotVerified
                else path in firstNodePaths
            val target = if (firstPath) File(incident, path) else
                RunIncidentEvidenceStore.recentBlobs(incident, kind).singleOrNull { it.name == path }
                    ?: return@runCatching null
            val maxBytes = if (kind == "screenshot") RunIncidentEvidenceStore.MAX_SCREENSHOT_BYTES.toLong()
                else RunIncidentEvidenceStore.MAX_PAGE_EVIDENCE_BYTES
            if (!target.isFile || target.length() !in 1L..maxBytes ||
                RunIncidentEvidenceStore.digestFile(target) != entry.optString("sha256")) return@runCatching null
            val content = entry.optString("contentSha256")
            if (!content.matches(Regex("[0-9a-f]{64}"))) return@runCatching null
            if (kind == "screenshot") {
                val started = entry.optLong("providerStartedAtEpochMs", -1L)
                if (started < proof.timestampEpochMs || started > at ||
                    entry.optString("sha256") != content) return@runCatching null
            } else {
                if (key.family in setOf("OCR", "RECOVERY") &&
                    entry.optLong("runGeneration", Long.MIN_VALUE) != proof.requestGeneration) return@runCatching null
                val doc = JSONObject(target.readText(Charsets.UTF_8))
                val tree = doc.getJSONObject("tree")
                val manifest = doc.getJSONObject("manifest")
                val window = tree.getJSONObject("window")
                if (manifest.optBoolean("includeText", true) || tree.getJSONObject("capture").optBoolean("includeText", true) ||
                    manifest.optString("packageName") != proof.packageName ||
                    window.optString("packageName") != proof.packageName ||
                    manifest.optInt("windowId", -1) != proof.windowId ||
                    window.optInt("windowId", -1) != proof.windowId ||
                    manifest.optLong("windowGeneration", Long.MIN_VALUE) != proof.pageGeneration ||
                    window.optLong("generation", Long.MIN_VALUE) != proof.pageGeneration ||
                    (!RunIncidentEvidencePolicy.hasWindowOnlyTriggerEvidence(proof) &&
                        (manifest.optString("activityClass") != proof.activityClass ||
                            window.optString("activityClass") != proof.activityClass)) ||
                    RunIncidentEvidenceStore.digestBytes(RunIncidentEvidenceStore.normalizedNodePayload(tree, manifest)) != content ||
                    (!firstPath && (manifest.optLong("capturedAtEpochMs", -1L) != 0L ||
                        tree.getJSONObject("capture").optLong("capturedAtEpochMs", -1L) != 0L)))
                    return@runCatching null
            }
            JSONObject().put("path", path).put("triggerSequence", proof.sequence)
                .put("triggerAtEpochMs", proof.timestampEpochMs).put("capturedAtEpochMs", at)
                .put("captureDelayMs", at - proof.timestampEpochMs)
                .put("phase", entry.optString("phase")).put("contextStatus", context)
                .put("providerStartedAtEpochMs", entry.opt("providerStartedAtEpochMs") ?: JSONObject.NULL)
                .put("timestampSource", if (kind == "screenshot") "PROVIDER_COMPLETION_NOT_PLATFORM_CAPTURE" else "NODE_SNAPSHOT")
                .put("observationId", proof.observationId).put("runGeneration", entry.opt("runGeneration") ?: JSONObject.NULL)
                .put("sha256", entry.optString("sha256"))
                .put("contentSha256", content).put("contentStorage", if (firstPath) "REUSED_FIRST_CONTENT" else "RECENT_CONTENT")
        }.getOrNull()
        val latest = verify(metadata.optJSONObject("latest"))
        val representative = verify(metadata.optJSONObject("representative"))?.takeUnless {
            it.optString("contentSha256") == latest?.optString("contentSha256")
        }
        val verified = latest?.optLong("triggerSequence", -1L) == expected &&
            metadata.optLong("attemptSequence", -1L) == expected && metadata.optString("attemptStatus") == "CAPTURED"
        return result
            .put("status", if (verified) "CAPTURED" else "MISSING")
            .put("reason", when {
                verified -> "EXACT_RECENT_TRIGGER"
                metadata.optLong("attemptSequence", -1L) != expected -> "LATEST_TRIGGER_NOT_CAPTURED"
                metadata.optString("attemptStatus") == "CAPTURED" -> "RECENT_ATTACHMENT_MISSING_OR_UNVERIFIED"
                else -> metadata.optString("attemptReason", "NO_VERIFIED_RECENT_ATTACHMENT")
            })
            .put("lastVerifiedCapture", latest ?: JSONObject.NULL)
            .put("representative", representative ?: JSONObject.NULL)
            .put("representativeStatus", when {
                representative != null -> "VERIFIED_DISTINCT_CONTENT"
                metadata.has("representative") -> "UNVERIFIED"
                else -> metadata.optString("representativeStatus", "NONE")
            })
    }

    /** The wire producer already supplies a request ID. The bound sink adds
     * immutable run/task/cycle source. Keep only pointers and hashes here;
     * never place the redacted conversation into incident JSON a second time. */
    private fun aiContextReferences(directory: File, event: RunDiagnosticEvent?,
                                    key: RunIncidentEvidencePolicy.TransactionKey?): JSONObject {
        val refs = org.json.JSONArray()
        val result = JSONObject().put("references", refs)
        if (event == null || key == null || key.family !in setOf("MODEL", "SEND"))
            return result.put("status", "NO_MODEL_REQUEST_IDENTITY")
        val file = File(directory, "ai_context_diagnostics.jsonl")
        if (!file.isFile) return result.put("status", "SOURCE_MISSING")
        if (file.length() > RunDiagnosticsManager.AI_CONTEXT_RUN_LIMIT)
            return result.put("status", "SOURCE_OVER_BUDGET")
        var legacy = 0L
        var omitted = 0L
        val scanned = runCatching {
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEachIndexed { index, line ->
                    if (line.toByteArray(Charsets.UTF_8).size > RunDiagnosticsManager.AI_CONTEXT_RECORD_LIMIT)
                        return@forEachIndexed
                    val row = runCatching { JSONObject(line) }.getOrNull() ?: return@forEachIndexed
                    if (row.optString("requestId") != key.traceId) return@forEachIndexed
                    if (row.optString("diagnosticRunId") != event.runId || row.optString("taskId") != event.taskId ||
                        (event.parentEventId != null && row.optString("cycleStartEventId") != event.parentEventId)) {
                        legacy++
                        return@forEachIndexed
                    }
                    val stage = row.optString("stage")
                    val attempt = row.optInt("attemptIndex", -1)
                    if (!stage.matches(Regex("[A-Z_]{1,80}")) || attempt < 0 ||
                        row.optLong("capturedAtEpochMs", 0L) <= 0L) return@forEachIndexed
                    if (refs.length() >= MAX_DECISION_ROWS) { omitted++; return@forEachIndexed }
                    refs.put(JSONObject().put("path", "../../ai_context_diagnostics.jsonl")
                        .put("lineHint", index + 1).put("recordSha256", RunIncidentEvidenceStore.digestBytes(line.toByteArray(Charsets.UTF_8)))
                        .put("requestId", key.traceId).put("attemptIndex", attempt).put("stage", stage)
                        .put("capturedAtEpochMs", row.optLong("capturedAtEpochMs"))
                        .put("runGeneration", row.opt("runGeneration") ?: JSONObject.NULL)
                        .put("cycleStartEventId", row.opt("cycleStartEventId") ?: JSONObject.NULL)
                        .put("association", "EXACT_RUN_TASK_REQUEST_SOURCE_NOT_REQUEST_GENERATION"))
                }
            }
        }.isSuccess
        return result.put("status", when {
            !scanned -> "SOURCE_READ_FAILED"
            refs.length() > 0 && omitted > 0 -> "VERIFIED_BOUNDED_REFERENCES"
            refs.length() > 0 -> "VERIFIED_REFERENCES"
            legacy > 0 -> "REQUEST_ONLY_OR_CONFLICT_UNVERIFIED"
            else -> "NO_MATCHING_SOURCE"
        }).put("unverifiedRequestRows", legacy).put("omittedReferences", omitted)
    }

    private fun collectMultimodalReferences(
        timeline: File, triggerAtEpochMs: Long, triggerTraceId: String?,
        triggerRunId: String?, triggerTaskId: String?
    ): Pair<org.json.JSONArray, org.json.JSONArray> {
        val screenshots = org.json.JSONArray()
        val ocr = org.json.JSONArray()
        if (!timeline.isFile) return screenshots to ocr
        timeline.bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.forEach { raw ->
                val envelope = runCatching { JSONObject(raw) }.getOrNull() ?: return@forEach
                val event = envelope.optJSONObject("event") ?: return@forEach
                if (event.optString("inputOrigin") != "OCR_BATCH_HASH") return@forEach
                val observationId = event.optString("traceId")
                if (!observationId.matches(Regex("[0-9a-f]{32}"))) return@forEach
                val type = event.optString("eventType")
                val target = when (type) {
                    "DIAGNOSTIC_SCREENSHOT_OBSERVED" -> screenshots
                    "DIAGNOSTIC_OCR_OBSERVED" -> ocr
                    else -> return@forEach
                }
                if (target.length() >= 32) return@forEach
                // Exact source identity is required. No same-window guessing.
                val relation = envelope.optString("relation")
                if (relation !in setOf("SAME_TRACE", "TRIGGER") ||
                    observationId != triggerTraceId || triggerRunId == null || triggerTaskId == null ||
                    event.optString("runId") != triggerRunId ||
                    event.optString("taskId") != triggerTaskId) return@forEach
                val phase = when (envelope.optString("phase")) {
                    "BEFORE" -> "LAST_KNOWN"
                    "TRIGGER" -> "AT_TRIGGER"
                    "AFTER" -> "POST_TRIGGER"
                    else -> "UNVERIFIED_PHASE"
                }
                val saved = Regex("""(?:^|;)sampleName=([A-Za-z0-9_.-]{1,100})""")
                    .find(event.optString("message"))?.groupValues?.get(1)
                    ?.takeUnless { it == "NONE" }
                val record = JSONObject()
                    .put("observationId", observationId)
                    .put("observationIdSource", "OCR_BATCH_HASH")
                    .put("kind", if (target === screenshots) "SCREENSHOT" else "OCR")
                    .put("phase", phase)
                    .put("status", event.optString("result", "UNKNOWN"))
                    .put("capturedAtEpochMs", event.optLong("capturedAtEpochMs", event.optLong("timestampEpochMs")))
                    .put("captureDelayMs", event.optLong("capturedAtEpochMs", event.optLong("timestampEpochMs")) - triggerAtEpochMs)
                    .put("sampleArchiveFileName", saved ?: JSONObject.NULL)
                    .put("artifactStorage", if (saved != null) "SESSION_SAMPLE_ARCHIVE_REFERENCE_UNVERIFIED"
                        else "NOT_STORED_IN_DIAGNOSTIC_RUN")
                    .put("attachmentStatus", when {
                        saved != null -> "REFERENCE_ONLY"
                        event.optString("result") == "MISSING" -> "CAPTURE_MISSING"
                        else -> "CALLBACK_ONLY"
                    })
                    .put("eventId", event.optString("eventId"))
                    .put("eventSequence", event.optLong("sequence"))
                target.put(record)
            }
        }
        for (index in 0 until ocr.length()) {
            val result = ocr.getJSONObject(index)
            val observation = result.getString("observationId")
            val candidates = (0 until screenshots.length()).map(screenshots::getJSONObject).filter {
                it.getString("observationId") == observation &&
                    it.getString("status") in setOf("SAVED", "PRESENT_NOT_STORED") &&
                    it.getLong("eventSequence") < result.getLong("eventSequence")
            }
            val screenshot = candidates.singleOrNull()
            result.put("screenshotLinkStatus", when {
                screenshot != null -> "SAME_BATCH_CALLBACK"
                candidates.isEmpty() -> "MISSING_CAPTURE_CALLBACK"
                else -> "AMBIGUOUS_CAPTURE_CALLBACK"
            })
            result.put("screenshotEventSequence", screenshot?.getLong("eventSequence") ?: JSONObject.NULL)
        }
        return screenshots to ocr
    }

    private fun sha256File(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val bytes = ByteArray(8192)
            while (true) {
                val n = stream.read(bytes)
                if (n < 0) break
                digest.update(bytes, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun selectionJson(s: Selection): JSONObject = JSONObject()
        .put("runId", s.runId ?: JSONObject.NULL)
        .put("sinceEpochMs", s.sinceEpochMs ?: JSONObject.NULL)
        .put("untilEpochMs", s.untilEpochMs ?: JSONObject.NULL)
        .put("taskId", s.taskId ?: JSONObject.NULL)
        .put("incidentId", s.incidentId ?: JSONObject.NULL)

    /** Shared AI-facing contract; values are diagnostic metadata, never business authority. */
    private fun protocol(doc: JSONObject, recordType: String, runId: String): JSONObject = doc
        .put("protocol", "FRDM_AI_INCIDENT_EVIDENCE")
        .put("protocolVersion", 2)
        .put("recordType", recordType)
        .put("runId", runId)
        .put("diagnosticOnly", true)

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
        var omitted = 0L
        var invalid = 0L
        val source = File(incident, "timeline.jsonl")
        if (source.isFile) {
            source.bufferedReader(Charsets.UTF_8).useLines { rows ->
                rows.forEach { raw ->
                    val envelope = runCatching { JSONObject(raw) }.getOrNull()
                    if (envelope == null) { invalid++; return@forEach }
                    val event = envelope.optJSONObject("event") ?: return@forEach
                    val decision = event.has("previousState") && !event.isNull("previousState") ||
                        event.has("currentState") && !event.isNull("currentState") ||
                        event.has("reason") && !event.isNull("reason") ||
                        event.has("result") && !event.isNull("result")
                    if (!decision) return@forEach
                    val producer = event.optString("eventType") == "EVIDENCE_STATE_DECISION" &&
                        event.optString("inputOrigin") == "STATE_MACHINE_DECISION"
                    val details = event.optString("inputOriginEvidence")
                    fun token(name: String): String? {
                        if (!producer) return null
                        val item = details.split(';').firstOrNull { it.startsWith(name + "=") }
                            ?.substringAfter('=')
                        return item?.takeIf { it.matches(Regex("[A-Z0-9_]{1,100}")) }
                    }
                    val record = JSONObject()
                        .put("eventSequence", event.optLong("sequence"))
                        .put("eventId", event.opt("eventId") ?: JSONObject.NULL)
                        .put("eventType", event.opt("eventType") ?: JSONObject.NULL)
                        .put("traceId", event.opt("traceId") ?: JSONObject.NULL)
                        .put("actionId", event.opt("actionId") ?: JSONObject.NULL)
                        .put("phase", if (event.optString("eventType") == "RECOVERY_TRANSACTION_RESOLVED" &&
                            event.optString("result") == "ACTIVE") "POST_RECOVERY"
                            else envelope.optString("phase"))
                        .put("rule", token("rule") ?:
                            (if (producer) event.optString("reason").takeIf {
                                it.matches(Regex("[A-Z0-9_]{1,100}"))
                            } else null) ?: "NOT_EMITTED_BY_PRODUCER")
                        .put("decisionSource", if (producer) "PRODUCER_BRANCH" else "LEGACY_EVENT_SUMMARY")
                        .put("decisionInput", JSONObject()
                            .put("previousState", event.opt("previousState") ?: JSONObject.NULL)
                            .put("windowId", event.opt("windowId") ?: JSONObject.NULL)
                            .put("pageGeneration", event.opt("pageGeneration") ?: JSONObject.NULL)
                            .put("inputOrigin", event.opt("inputOrigin") ?: JSONObject.NULL))
                        .put("reason", event.opt("reason") ?: JSONObject.NULL)
                        .put("expectedResult", token("expected") ?: "NOT_EMITTED_BY_PRODUCER")
                        .put("actualResult", event.opt("result") ?: JSONObject.NULL)
                        .put("currentState", event.opt("currentState") ?: JSONObject.NULL)
                        .put("nextAction", token("next") ?: "NOT_EMITTED_BY_PRODUCER")
                        .put("sourcePath", "timeline.jsonl")
                    if (!lines.add(record)) omitted++
                }
            }
        }
        writeAtomic(File(incident, "decision_trace.jsonl"), lines.content())
        writeAtomic(File(incident, "decision_trace_meta.json"), JSONObject()
            .put("schemaVersion", 1)
            .put("retained", lines.count)
            .put("omitted", omitted)
            .put("unparseableSourceLines", invalid)
            .put("complete", omitted == 0L && invalid == 0L)
            .toString())
    }

    private fun jsonFile(file: File): JSONObject? = jsonFile(file, 512L * 1024L)

    private fun jsonFile(file: File, maxBytes: Long): JSONObject? =
        if (file.isFile && file.length() in 1L..maxBytes)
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
