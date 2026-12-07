package com.freedom.data

import com.freedom.features.shared.personalvisit.NearbyPage

import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.NodeTextCapture
import com.freedom.core.accessibility.diagnostics.NodeDumpFormatter
import com.freedom.core.accessibility.diagnostics.NodeDumpFormat
import com.freedom.core.accessibility.diagnostics.NodeDumpOptions
import java.security.MessageDigest
import com.freedom.core.logging.RunDiagnosticEvent
import com.freedom.core.logging.BusinessCycleBoundary
import com.freedom.core.logging.RunLogSeveritySource
import com.freedom.core.logging.RunIncidentClassificationPolicy
import com.freedom.core.logging.RunIncidentClassification
import com.freedom.core.logging.RunIncidentEvidencePolicy
import com.freedom.core.logging.RunIncidentEvidencePolicy.Relation
import com.freedom.core.logging.RunIncidentEvidencePolicy.Outcome
import com.freedom.core.logging.RunIncidentEvidencePolicy.TransactionKey
import com.freedom.core.logging.RunIncidentEvidencePolicy.Lifecycle
import com.freedom.core.logging.RunLogBudgetPolicy
import com.freedom.core.logging.RunLogLevel
import com.freedom.core.logging.EvidencePhase
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.json.JSONObject

/**
 * Bounded incident evidence capture, owned by the existing diagnostic writer.
 * No second recent-event buffer, scheduler, business state machine or UI access.
 * A capture window is not a recovery transaction or a verified business outcome.
 */
internal class RunIncidentEvidenceStore(
    private val runDirectory: File,
    private val encode: (RunDiagnosticEvent) -> String,
    private val captureScreenshot: ((RunDiagnosticEvent) -> ByteArray?)? = null,
    private val submitScreenshot: (Runnable) -> Boolean = { false },
    private val onScreenshotReady: () -> Unit = {}
) {
    internal class ScreenshotUnavailable(val reasonCode: String) : IllegalStateException(reasonCode)

    data class Stats(
        val captured: Long = 0,
        val rejected: Long = 0,
        val writeFailures: Long = 0,
        val postLimited: Long = 0,
        val merged: Long = 0,
        val resolved: Long = 0,
        val unresolved: Long = 0,
        val interrupted: Long = 0,
        val triggerBytes: Long = 0,
        val beforeBytes: Long = 0,
        val afterBytes: Long = 0,
        val pageEvidenceBytes: Long = 0,
        val pageEvidenceCount: Long = 0,
        val activeCaptures: Long = 0,
        val budgetRejected: Long = 0,
        val aggregatedDetail: Long = 0
    )

    /** Fixed-size diagnostic summaries, not another incident lifecycle. */
    private data class FailureVariant(
        val identity: String, val signature: String, val reason: String,
        val firstSequence: Long, val firstAt: Long, val lastSequence: Long,
        val lastAt: Long, val occurrences: Long = 1L
    )

    private data class Transaction(
        val state: Outcome = Outcome.OPEN,
        val occurrences: Long = 1,
        val lastTriggerSequence: Long,
        val lastTriggerAt: Long,
        val highestLevel: RunLogLevel,
        val lastEvidenceSequence: Long,
        val progressEvents: Long = 0,
        val lastProgressSequence: Long? = null,
        val lastProgressCode: String = "NONE",
        val endReason: String = "NONE",
        val recoveryConfirmedAt: Long? = null,
        val currentClassification: RunIncidentClassification,
        val highestClassification: RunIncidentClassification,
        val highestClassificationSequence: Long,
        val variants: List<FailureVariant> = emptyList(),
        val variantOmittedOccurrences: Long = 0L,
        val aggregatedDetailOccurrences: Long = 0L
    )

    private data class OpenCapture(
        val directory: File,
        val trigger: RunDiagnosticEvent,
        val level: RunLogLevel,
        val key: TransactionKey?,
        var transaction: Transaction,
        var afterRecords: Int = 0,
        var nearbyRecords: Int = 0,
        var nearbyBytes: Long = 0,
        var afterBytes: Long = 0,
        var sourceNodeReason: String = "NO_VERIFIED_SOURCE_NODE_TREE",
        val cycleRoot: RunDiagnosticEvent? = null,
        // Only identities of rows already frozen in the existing timeline.
        val frozenParents: MutableMap<String, Pair<String, Long>> = linkedMapOf(),
        var closeReason: String? = null,
        var relatedAfterLimited: Boolean = false,
        var lastAfterSequence: Long = trigger.sequence,
        var continuationEpoch: Long? = null,
        var continuationBlocked: String? = null,
        var continuationFinished: Boolean = false,
        var latestTrigger: RunDiagnosticEvent = trigger,
        var recoveryTerminal: RunDiagnosticEvent? = null,
        // Only first-trigger evidence; repeated trigger proof has its own bounded content references.
        val firstNodeCompleteness: MutableMap<Triple<String, Long, Boolean>, Boolean> = mutableMapOf()
    )

    // Only the FIFO writer owns the pending slot and all evidence-file writes.
    // The capture worker may complete the ticket, but never touch run files.
    private class ScreenshotTicket(
        val directory: File, val event: RunDiagnosticEvent, val recent: Boolean = false,
        val postRecovery: Boolean = false
    ) {
        val priority: Int
            get() = if (postRecovery) 0 else 1 + RunIncidentEvidencePolicy.capturePriority(event)

        data class Completion(val result: Result<ByteArray?>, val completedAt: Long,
                              val providerStartedAt: Long)
        private var closed = false
        private var completion: Completion? = null

        @Synchronized fun complete(result: Result<ByteArray?>, providerStartedAt: Long): Boolean {
            if (closed || completion != null) return false
            completion = Completion(result, System.currentTimeMillis(), providerStartedAt)
            return true
        }

        @Synchronized fun retainedPayloadBytes(): Long = completion?.result?.getOrNull()?.size?.toLong() ?: 0L

        @Synchronized fun take(sealing: Boolean): Completion? {
            val value = completion
            if (value != null || sealing) {
                closed = true
                completion = null
            }
            return value
        }
    }

    private var pendingScreenshot: ScreenshotTicket? = null
    // One priority metadata ticket may wait for the current capture to settle.
    // An exact owned page fault at equal priority may use a vacant slot.
    // No screenshot bytes, platform work or unbounded backlog are queued here.
    private var priorityScreenshot: ScreenshotTicket? = null
    private var screenshotBytes = 0L
    // One writer-owned, bounded source frame. It is not a new screenshot capture or event buffer.
    private data class OcrSourceFrame(
        val context: com.freedom.core.logging.OcrObservationContext,
        val png: ByteArray,
        val capturedAtEpochMs: Long,
    )
    private var ocrSourceFrame: OcrSourceFrame? = null
    // Bounded metadata, analogous to the existing source-node missing slot.
    private var ocrSourceFrameMissing: RunDiagnosticEvent? = null

    private data class OcrSourceTree(
        val context: com.freedom.core.logging.OcrObservationContext,
        val snapshot: AccessibilityTreeSnapshot
    )
    private var ocrSourceTree: OcrSourceTree? = null
    // Only the most recent explicit missing record; never a source tree fallback.
    private var ocrSourceNodeMissing: RunDiagnosticEvent? = null

    /** Writer-owned counts and payload lengths; not JVM/Android heap measurement. */
    fun resourceBufferUsage(): JSONObject = JSONObject()
        .put("ocrSourceFrameBytes", ocrSourceFrame?.png?.size ?: 0)
        .put("ocrSourceTreeNodes", ocrSourceTree?.snapshot?.nodes?.size ?: 0)
        .put("completedScreenshotPayloadBytes", pendingScreenshot?.retainedPayloadBytes() ?: 0L)
        .put("pendingScreenshotTickets", (if (pendingScreenshot != null) 1 else 0) + (if (priorityScreenshot != null) 1 else 0))
        .put("providerInFlightHeapBytes", JSONObject.NULL)

    private fun sameOcrSourceContext(candidate: RunDiagnosticEvent, trigger: RunDiagnosticEvent): Boolean =
        candidate.runId == trigger.runId && candidate.taskId == trigger.taskId &&
            candidate.inputOrigin == "OCR_BATCH_HASH" && trigger.inputOrigin == "OCR_BATCH_HASH" &&
            candidate.traceId == trigger.traceId && candidate.observationId == trigger.observationId &&
            candidate.captureId == trigger.captureId && candidate.requestGeneration == trigger.requestGeneration &&
            candidate.windowId == trigger.windowId && candidate.packageName == trigger.packageName &&
            candidate.activityClass == trigger.activityClass && candidate.pageGeneration == trigger.pageGeneration &&
            candidate.windowGeneration == trigger.windowGeneration

    fun rememberOcrSourceTree(context: com.freedom.core.logging.OcrObservationContext,
                              snapshot: AccessibilityTreeSnapshot) {
        if (!RunIncidentEvidencePolicy.isValidOcrSourceTree(context, snapshot) || snapshot.windowId < 0) return
        ocrSourceTree = OcrSourceTree(context, snapshot)
    }

    private fun writeOcrSourceTree(capture: OpenCapture) {
        if (capture.key?.family != "OCR") return
        val source = ocrSourceTree?.takeIf {
            it.context.matches(capture.trigger) &&
                it.snapshot.capturedAtEpochMs <= capture.trigger.timestampEpochMs
        }
        if (source == null) {
            val missing = ocrSourceNodeMissing?.takeIf { sameOcrSourceContext(it, capture.trigger) }
            if (missing != null) {
                capture.sourceNodeReason = missing.evidenceMissingReason ?: "NO_VERIFIED_SOURCE_NODE_TREE"
                ocrSourceNodeMissing = null
            }
            return
        }
        // Consume once; share the existing page evidence count/byte limits and writer.
        ocrSourceTree = null
        // Source context must not consume the byte reserve for actual fault-time capture.
        capture.sourceNodeReason = if (!hasPageEvidenceCapacityFor(null)) "NODE_EVIDENCE_CAPACITY_REJECTED"
        else if (recordPageEvidence(source.context.taskId, source.context.runGeneration,
                "OCR_SOURCE_PAGE", source.snapshot, capture.trigger.sequence, source.context))
            "EXACT_OCR_SOURCE_PAGE"
        else "SOURCE_NODE_WRITE_REJECTED"
    }

    fun rememberOcrSourceScreenshot(context: com.freedom.core.logging.OcrObservationContext,
                                    png: ByteArray, capturedAtEpochMs: Long) {
        if (png.isEmpty() || png.size > MAX_SCREENSHOT_BYTES || capturedAtEpochMs <= 0L ||
            !context.observationId.matches(Regex("[0-9a-f]{32}"))) return
        // Caller transfers a read-only PNG. The single slot is replaced, never accumulated.
        ocrSourceFrame = OcrSourceFrame(context, png, capturedAtEpochMs)
    }

    private fun writeOcrSourceScreenshot(capture: OpenCapture) {
        if (capture.key?.family != "OCR") return
        val frame = ocrSourceFrame?.takeIf {
            it.context.matches(capture.trigger) && it.capturedAtEpochMs <= capture.trigger.timestampEpochMs
        }
        val metadata = org.json.JSONObject()
            .put("schemaVersion", 1).put("phase", "LAST_KNOWN")
            .put("observationId", capture.trigger.observationId)
        val reason = when {
            frame == null -> ocrSourceFrameMissing?.takeIf {
                sameOcrSourceContext(it, capture.trigger)
            }?.evidenceMissingReason ?: "NO_VERIFIED_SOURCE_FRAME"
            // Share the existing run byte budget; preserve one maximum-sized live capture.
            frame.png.size.toLong() > MAX_RUN_SCREENSHOT_BYTES - MAX_SCREENSHOT_BYTES - screenshotBytes ->
                "SCREENSHOT_RUN_BYTE_BUDGET"
            else -> {
                val written = runCatching { writeAtomicBytes(File(capture.directory, SOURCE_SCREENSHOT), frame.png) }
                if (written.isSuccess) {
                    screenshotBytes += frame.png.size
                    metadata.put("capturedAtEpochMs", frame.capturedAtEpochMs)
                        .put("timestampSource", "SOURCE_CALLBACK_OBSERVED")
                        .put("contextStatus", "EXACT_OCR_SOURCE_BATCH")
                    "EXACT_OCR_SOURCE_FRAME"
                } else {
                    stats = stats.copy(writeFailures = stats.writeFailures + 1)
                    "SOURCE_SCREENSHOT_WRITE_FAILED"
                }
            }
        }
        if (frame != null) ocrSourceFrame = null
        if (ocrSourceFrameMissing?.let { sameOcrSourceContext(it, capture.trigger) } == true)
            ocrSourceFrameMissing = null
        runCatching {
            writeAtomic(File(capture.directory, SOURCE_SCREENSHOT_STATUS), metadata
                .put("status", if (reason == "EXACT_OCR_SOURCE_FRAME") "CAPTURED" else "MISSING")
                .put("reason", reason).toString())
        }.onFailure { stats = stats.copy(writeFailures = stats.writeFailures + 1) }
    }
    // Bounded by admitted incident count; distinguish rejected whole payloads from capture failures.
    private val nodeByteBudgetRejectedIncidents = mutableSetOf<String>()
    private val nodeRunBudgetRejectedIncidents = mutableSetOf<String>()
    private val linkedNodeIncidents = mutableSetOf<String>()
    private val postRecoveryNodeIncidents = mutableSetOf<String>()
    private val open = mutableListOf<OpenCapture>()
    // Capture windows and transaction lifetimes are independent. Bounded by claimed slots.
    private val transactions = mutableListOf<OpenCapture>()
    private val byKey = mutableMapOf<TransactionKey, MutableList<OpenCapture>>()
    // Writer-owned, bounded streaks. Only explicitly identified transactions can
    // accumulate failures or clear their own streak on authoritative terminal proof.
    private data class FailureStreak(val signature: String, val count: Long, val elapsedMs: Long)
    private val failureStreaks = linkedMapOf<Pair<TransactionKey, String?>, FailureStreak>()
    private var claimed = 0
    private var warningClaims = 0
    private var contextWarningClaims = 0
    private var uncorrelatedWarningClaims = 0
    private var nonFatalClaims = 0

    // Separate bounded node-evidence reserve: ordinary samples and event captures cannot consume it.
    private val pageSignatures = mutableSetOf<String>()
    private val promotedPageSignatures = mutableSetOf<String>()
    @Volatile private var pageEvidenceCount = 0
    @Volatile private var contextPageEvidenceCount = 0
    @Volatile private var recentNodeFiles = 0
    @Volatile private var contextRecentNodeFiles = 0
    // Immutable bounded writer publication: callers may attempt a replacement
    // even when the new-content byte budget is exhausted. The writer decides admission.
    @Volatile private var recentNodeTriggers: Set<Long> = emptySet()
    private val hasNewPageEvidenceCapacity: Boolean get() =
        stats.pageEvidenceBytes < MAX_RUN_PAGE_EVIDENCE_BYTES
    val hasPageEvidenceCapacity: Boolean get() =
        hasNewPageEvidenceCapacity || recentNodeTriggers.isNotEmpty()

    private fun highPriority(event: RunDiagnosticEvent?): Boolean =
        event != null && !RunIncidentEvidencePolicy.isExactRecoveryCaptureTarget(event) &&
            RunIncidentEvidencePolicy.capturePriority(event) >
            com.freedom.core.logging.RunIncidentCaptureTier.CONTEXT.ordinal

    /** Preserve a byte reserve for exact UNKNOWN/severe evidence; context retains its own count ceiling.
     * An independent incident does not compete for a fixed shared node-file slot. */
    private fun nodeByteLimit(event: RunDiagnosticEvent?): Long =
        if (highPriority(event)) MAX_RUN_PAGE_EVIDENCE_BYTES else MAX_CONTEXT_PAGE_EVIDENCE_BYTES

    private fun admitsNewNode(event: RunDiagnosticEvent?, payloadBytes: Long = 1L): Boolean =
        payloadBytes in 1L..(nodeByteLimit(event) - stats.pageEvidenceBytes) &&
            (highPriority(event) || contextPageEvidenceCount + contextRecentNodeFiles < MAX_CONTEXT_PAGE_EVIDENCE)

    fun hasPageEvidenceCapacityFor(event: RunDiagnosticEvent?): Boolean =
        event?.sequence in recentNodeTriggers || admitsNewNode(event)

    /** Same diagnostic writer; store structural JSON only, with the actual page and reason.
     * A repeated reason/structure is not a new capture, even if its timestamp changes.
     * A partial bounded snapshot is useful evidence but never a business-success proof. */
    fun recordPageEvidence(taskId: String, runGeneration: Long, reason: String,
                           snapshot: AccessibilityTreeSnapshot, triggerSequence: Long? = null,
                           source: com.freedom.core.logging.OcrObservationContext? = null): Boolean {
        drainScreenshot()
        if (snapshot.textCapture != NodeTextCapture.NONE ||
            snapshot.nodes.isEmpty() || snapshot.windowId < 0 || snapshot.window.windowId != snapshot.windowId ||
            !Regex("[A-Za-z0-9_.:-]{1,320}").matches(reason) ||
            !Regex("[A-Za-z0-9_.:-]{1,100}").matches(taskId)) return false
        if (source != null && (source.taskId != taskId || source.runGeneration != runGeneration ||
                source.window != snapshot.window || source.window.windowId != snapshot.windowId)) return false
        if (source == null && triggerSequence != null) {
            val recentCapture = transactions.singleOrNull {
                it.trigger.sequence != triggerSequence && it.latestTrigger.sequence == triggerSequence
            }
            if (recentCapture != null) return recordRecentNode(recentCapture, taskId, runGeneration, snapshot)
        }
        if (!hasNewPageEvidenceCapacity) return false
        return runCatching {
            val full = NodeDumpFormatter.dump(snapshot, NodeDumpOptions(
                format = NodeDumpFormat.JSON, maxNodes = snapshot.nodes.size, includeText = false, indent = ""))
            val stopReason = snapshot.stopReason?.takeIf { Regex("[A-Za-z0-9_.:-]{1,100}").matches(it) }
                ?: "UNKNOWN"
            // The formatter is deterministic; remove only its top-level capture timestamp.
            val structure = full.content.replaceFirst(
                "\"capturedAtEpochMs\": ${snapshot.capturedAtEpochMs}", "\"capturedAtEpochMs\": 0")
            val recoveryMatch = if (source == null && triggerSequence != null) transactions.singleOrNull { capture ->
                val terminal = capture.recoveryTerminal
                terminal != null && terminal.sequence == triggerSequence &&
                    terminal.taskId == taskId && terminal.requestGeneration == runGeneration &&
                    terminal.packageName == snapshot.window.packageName && terminal.activityClass == snapshot.window.activityClass &&
                    terminal.windowId == snapshot.windowId && terminal.pageGeneration == snapshot.window.generation &&
                    snapshot.capturedAtEpochMs - terminal.timestampEpochMs in 0L..WINDOW_MS
            } else null
            val matched = recoveryMatch ?: transactions.asReversed().firstOrNull { previous ->
                triggerSequence != null && (previous.trigger.sequence == triggerSequence ||
                    (previous.key?.family == "OCR" && previous.transaction.lastTriggerSequence == triggerSequence &&
                        snapshot.capturedAtEpochMs >= previous.transaction.lastTriggerAt)) &&
                    previous.trigger.taskId == taskId &&
                    ((previous.key?.family !in setOf("OCR", "RECOVERY", "MESSAGE_READ", "TEXT_SEND_ADMISSION", "BROWSE_CARD_ADMISSION") &&
                        !RunIncidentEvidencePolicy.hasOwnedPageFaultIngressEvidence(previous.trigger)) ||
                        previous.trigger.requestGeneration == runGeneration) &&
                    (!RunIncidentEvidencePolicy.isTextSendDispatchBlocked(previous.trigger) ||
                        RunIncidentEvidencePolicy.hasTextSendTriggerWindowEvidence(previous.trigger)) &&
                    (!RunIncidentEvidencePolicy.isBrowseAdmissionTrigger(previous.trigger) ||
                        RunIncidentEvidencePolicy.hasOwnedBrowseAdmissionEvidence(previous.trigger)) &&
                    (!RunIncidentEvidencePolicy.isNearbyPageFaultTrigger(previous.trigger) ||
                        RunIncidentEvidencePolicy.hasOwnedPageFaultIngressEvidence(previous.trigger)) &&
                    previous.trigger.packageName == snapshot.window.packageName &&
                    ((!previous.trigger.activityClass.isNullOrBlank() &&
                        previous.trigger.activityClass == snapshot.window.activityClass) ||
                        RunIncidentEvidencePolicy.hasWindowOnlyTriggerEvidence(previous.trigger)) &&
                    previous.trigger.windowId == snapshot.windowId &&
                    previous.trigger.pageGeneration == snapshot.window.generation &&
                    (if (source != null) previous.key?.family == "OCR" &&
                        source.matches(previous.trigger) &&
                        snapshot.capturedAtEpochMs in 1L..previous.trigger.timestampEpochMs
                    else snapshot.capturedAtEpochMs - previous.trigger.timestampEpochMs in 0L..WINDOW_MS)
            }
            if (source != null && matched == null) return false
            val evidenceEvent = recoveryMatch?.recoveryTerminal ?: matched?.trigger
            val priorityEvent = evidenceEvent?.takeIf { source == null }
            if (!admitsNewNode(priorityEvent)) {
                if (source == null) matched?.let { nodeRunBudgetRejectedIncidents.add(it.directory.name) }
                return false
            }
            val recoveryConfirmedAt = matched?.transaction?.recoveryConfirmedAt
                ?.takeIf { recoveryMatch != null || snapshot.capturedAtEpochMs > it }
            // A second read for the same original trigger/reason is not a second fault.
            // Retain a partial original and allow one complete supplement, never downgrade it.
            val retentionKey = if (source == null && matched != null)
                Triple(reason, runGeneration, recoveryConfirmedAt != null) else null
            val priorComplete = retentionKey?.let { matched?.firstNodeCompleteness?.get(it) }
            if (priorComplete == true || (priorComplete == false && full.truncated)) return false
            val signatureMaterial = listOf(taskId, runGeneration.toString(), reason,
                stopReason, snapshot.truncated.toString(), structure).joinToString("|") +
                (matched?.let { "|TRIGGER|${it.trigger.sequence}" } ?: "") +
                (if (recoveryConfirmedAt != null) "|POST_RECOVERY|${matched?.trigger?.sequence}" else "")
            val signature = MessageDigest.getInstance("SHA-256")
                .digest(signatureMaterial.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            val promoted = transactions.asReversed().any { prior ->
                prior.trigger.taskId == taskId &&
                    prior.trigger.windowId == snapshot.windowId &&
                    prior.trigger.pageGeneration == snapshot.window.generation &&
                    File(prior.directory, "change_evidence.json").isFile
            }
            val admittedPromotion = signature in pageSignatures && promoted &&
                signature !in promotedPageSignatures
            if (signature in pageSignatures && !admittedPromotion) return false

            val dump = full
            var payload: String
            run {
                // task/reason/signature are bounded code strings; both nested objects come
                // from the existing escaping formatter, never raw chat text.
                payload = """{"schemaVersion":1,"capturePriority":"ANOMALY","taskId":"$taskId","runGeneration":$runGeneration,"reason":"$reason","signature":"$signature","snapshotTruncated":${snapshot.truncated},"snapshotStopReason":"$stopReason","manifest":${dump.manifestJson},"tree":${dump.content}}"""
                // Add a bounded, explicitly qualified evidence association without
                // altering the existing v1 tree, manifest, signature or field ordering.
                val latestSameTask = transactions.asReversed().firstOrNull { it.trigger.taskId == taskId }
                val compact = NodeDumpFormatter.dump(snapshot, NodeDumpOptions(
                    format = NodeDumpFormat.JSON, maxNodes = 32,
                    maxDepth = 6, includeText = false, indent = ""))
                // Code-only values are validated above; keep JSON construction
                // platform-neutral so the existing local JVM evidence tests work.
                val incidentJson = matched?.let { "\"" + it.directory.name + "\"" } ?: "null"
                val delayJson = evidenceEvent?.let {
                    (snapshot.capturedAtEpochMs - it.timestampEpochMs).toString()
                } ?: "null"
                val windowChangedJson = latestSameTask?.let {
                    (it.trigger.windowId != snapshot.windowId ||
                        it.trigger.pageGeneration != snapshot.window.generation).toString()
                } ?: "null"
                val phase = when {
                    source != null -> EvidencePhase.LAST_KNOWN
                    recoveryConfirmedAt != null -> EvidencePhase.POST_RECOVERY
                    matched == null -> EvidencePhase.LAST_KNOWN
                    snapshot.capturedAtEpochMs == matched.trigger.timestampEpochMs -> EvidencePhase.AT_TRIGGER
                    snapshot.capturedAtEpochMs > matched.trigger.timestampEpochMs -> EvidencePhase.POST_TRIGGER
                    else -> EvidencePhase.LAST_KNOWN
                }
                val observationId = evidenceEvent?.observationId
                val captureId = evidenceEvent?.captureId
                val missingReason = when {
                    matched == null && triggerSequence != null -> "TRIGGER_SEQUENCE_NOT_RETAINED_OR_CONTEXT_MISMATCH"
                    matched == null -> "NO_MATCHING_TRIGGER"
                    observationId.isNullOrBlank() -> "TRIGGER_OBSERVATION_ID_MISSING"
                    else -> null
                }
                val correlation = StringBuilder()
                    .append("{\"phase\":\"").append(phase.name).append("\"")
                    .append(",\"capturedAtEpochMs\":").append(snapshot.capturedAtEpochMs)
                    .append(",\"windowId\":").append(snapshot.windowId)
                    .append(",\"pageGeneration\":").append(snapshot.window.generation)
                    .append(",\"windowGeneration\":").append(snapshot.window.generation)
                    .append(",\"observationId\":").append(observationId?.let { "\"$it\"" } ?: "null")
                    .append(",\"captureId\":").append(captureId?.let { "\"$it\"" } ?: "null")
                    .append(",\"observationIdSource\":\"")
                    .append(if (source != null) "OCR_SOURCE_PAGE_OBSERVATION"
                        else if (observationId != null) "TRIGGER_EVENT_CONTEXT" else "MISSING")
                    .append("\"")
                    .append(",\"incidentId\":").append(incidentJson)
                    .append(",\"requestedTriggerSequence\":").append(triggerSequence?.toString() ?: "null")
                    .append(",\"recoveryTerminalSequence\":")
                    .append(recoveryMatch?.recoveryTerminal?.sequence?.toString() ?: "null")
                    .append(",\"triggerSequence\":").append(matched?.trigger?.sequence?.toString() ?: "null")
                    .append(",\"incidentLinkStatus\":\"")
                    .append(if (source != null) "EXACT_OCR_SOURCE_PAGE"
                        else if (matched != null &&
                            RunIncidentEvidencePolicy.hasWindowOnlyTriggerEvidence(matched.trigger))
                            "EXACT_TASK_WINDOW_GENERATION_ACTIVITY_UNAVAILABLE"
                        else if (matched != null) "EXACT_TASK_WINDOW_GENERATION"
                        else "MISSING_MATCHING_TRIGGER").append("\"")
                    .append(",\"captureDelayMs\":").append(delayJson)
                    .append(",\"windowChanged\":").append(windowChangedJson)
                    .append(",\"truncated\":").append(dump.truncated)
                    .append(",\"missingReason\":").append(missingReason?.let { "\"$it\"" } ?: "null")
                    .append(",\"levels\":[\"SUMMARY\",\"COMPACT_TREE\",\"BOUNDED_FULL_TREE\"]")
                    .append(",\"summary\":{\"nodeCount\":").append(snapshot.nodes.size)
                    .append(",\"truncated\":").append(dump.truncated)
                    .append(",\"stopReason\":\"").append(stopReason).append("\"}")
                    .append(",\"compactTree\":").append(compact.content)
                    .append(",\"screenshotStatus\":\"")
                    .append(when {
                        matched != null && (pendingScreenshot?.directory == matched.directory ||
                            priorityScreenshot?.directory == matched.directory) ->
                            "PENDING_INCIDENT_CAPTURE"
                        matched?.let { capture ->
                            File(capture.directory, SCREENSHOT).isFile &&
                                runCatching { org.json.JSONObject(File(capture.directory, SCREENSHOT_STATUS).readText())
                                    .optString("contextStatus") == "TRIGGER_WINDOW_MATCHED" }.getOrDefault(false)
                        } == true -> "INCIDENT_TRIGGER_CAPTURED"
                        else -> "MISSING_NO_VERIFIED_LINK"
                    })
                    .append("\"")
                    .append(",\"ocrStatus\":\"MISSING_NO_VERIFIED_LINK\"}")
                // Retain original v1 tree field bytes for backward compatibility.
                payload = payload.dropLast(1) + ",\"evidence\":" + correlation + "}"
                // Do not manufacture a smaller, misleading fault tree to fit a file budget.
                if (bytes(payload) > MAX_PAGE_EVIDENCE_BYTES) {
                    if (source == null) matched?.let { nodeByteBudgetRejectedIncidents.add(it.directory.name) }
                    return false
                }
                if (!admitsNewNode(priorityEvent, bytes(payload))) {
                    if (source == null) matched?.let { nodeRunBudgetRejectedIncidents.add(it.directory.name) }
                    return false
                }
            }
            val directory = File(File(runDirectory, ROOT), PAGE_NODES)
            check(directory.isDirectory || directory.mkdirs())
            val file = File(directory, "page-${pageEvidenceCount + 1}.json")
            check(!file.exists()) { "page evidence already exists" }
            writeAtomic(file, payload)
            if (retentionKey != null) matched?.firstNodeCompleteness?.put(retentionKey, !dump.truncated)
            pageSignatures.add(signature)
            if (admittedPromotion) promotedPageSignatures.add(signature)
            pageEvidenceCount++
            if (!highPriority(priorityEvent)) contextPageEvidenceCount++
            if (source == null) matched?.let {
                if (recoveryConfirmedAt != null) postRecoveryNodeIncidents.add(it.directory.name)
                else linkedNodeIncidents.add(it.directory.name)
            }
            stats = stats.copy(
                pageEvidenceBytes = stats.pageEvidenceBytes + bytes(payload),
                pageEvidenceCount = (pageEvidenceCount + recentNodeFiles).toLong()
            )
            true
        }.getOrElse {
            stats = stats.copy(writeFailures = stats.writeFailures + 1)
            false
        }
    }

    @Volatile var stats: Stats = Stats()
        private set

    /** An old unresolved transaction is not a global normal-cycle veto. */
    fun hasIncidentForCycle(rootEventId: String?): Boolean =
        rootEventId != null && transactions.any { it.cycleRoot?.eventId == rootEventId }

    private fun sameFrozenCycle(capture: OpenCapture, event: RunDiagnosticEvent): Boolean {
        val root = capture.cycleRoot ?: return false
        if (event.runId != root.runId || event.sequence <= capture.trigger.sequence) return false
        val sameMain = when (root.taskId) {
            "ACCOUNT_BROWSE", "NEARBY_BROWSE" -> event.taskId == root.taskId
            else -> event.taskId in setOf("AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS")
        }
        if (!sameMain || (event.component == "UnifiedRecovery" &&
                (event.requestGeneration != root.requestGeneration || event.result == "STALE_DISCARDED"))) return false
        if (event.eventType == BusinessCycleBoundary.EVENT_TYPE) {
            return event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED &&
                event.inputOrigin == BusinessCycleBoundary.ORIGIN &&
                event.traceId == root.traceId && event.requestId == root.requestId &&
                event.requestGeneration == root.requestGeneration &&
                event.currentState != "UNBOUND"
        }
        if (event.parentEventId == root.eventId) return true
        val parent = event.parentEventId?.let { capture.frozenParents[it] } ?: return false
        return parent.first == event.taskId && parent.second < event.sequence
    }

    private fun rememberFrozenParent(capture: OpenCapture, event: RunDiagnosticEvent) {
        // The BEFORE and AFTER row limits bound this index; no arbitrary history.
        if (event.eventId.isNotBlank() && capture.frozenParents.size < MAX_CONTEXT_RECORDS * 2 + 1)
            capture.frozenParents.putIfAbsent(event.eventId, event.taskId to event.sequence)
    }

    /**
     * Called after the sole rolling writer has attempted persistence. A recovery
     * terminal is not a business closure. Only the first subsequent complete
     * published cycle of the same uninterrupted authority stage is eligible.
     */
    fun observeContinuation(event: RunDiagnosticEvent, lossEpoch: Long,
                            outcome: RunEventRollingStore.AppendResult,
                            published: () -> RunEventRollingStore.PublishedCycleEvidence?) {
        for (capture in transactions) {
            if (capture.key?.family != "RECOVERY" || capture.continuationFinished ||
                capture.trigger.runId != event.runId) continue
            val root = capture.cycleRoot
            if (root == null || capture.trigger.parentEventId != root.eventId) continue
            if (event.sequence == capture.trigger.sequence) {
                capture.continuationEpoch = lossEpoch
                continue
            }
            val epoch = capture.continuationEpoch ?: continue
            if (event.sequence <= capture.trigger.sequence) continue
            val main = root.inputOriginEvidence
            val sameMain = if (main == "AI_REPLY")
                event.taskId in setOf("AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS")
            else main in setOf("ACCOUNT_BROWSE", "NEARBY_BROWSE") && event.taskId == main
            val sameGeneration = event.requestGeneration == root.requestGeneration
            if (capture.continuationBlocked == null) {
                val boundary = event.eventType == BusinessCycleBoundary.EVENT_TYPE &&
                    event.inputOrigin == BusinessCycleBoundary.ORIGIN &&
                    event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED
                capture.continuationBlocked = when {
                    lossEpoch != epoch -> "QUEUE_LOSS_AFTER_RECOVERY_OPEN"
                    boundary && event.component == "RunSessionCoordinator" &&
                        ((sameMain && sameGeneration && event.result in setOf("MAIN_SWITCHED",
                            "MAIN_STOPPED", "MAIN_INTERRUPTED", "MAIN_UNCONFIRMED")) ||
                            (event.result == "MAIN_READY" && event.currentState == "STAGE_READY" &&
                                (event.requestGeneration ?: -1L) > (root.requestGeneration ?: -1L))) ->
                        "AUTHORITY_STAGE_CHANGED"
                    sameMain && sameGeneration && event.component == "UnifiedRecovery" &&
                        event.eventType == "RECOVERY_TRANSACTION_OPENED" &&
                        event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED &&
                        RunIncidentEvidencePolicy.transactionKey(event) != capture.key -> "SUPERSEDED_BY_RECOVERY"
                    else -> null
                }
            }
            val recovery = capture.transaction
            if (recovery.state != Outcome.RESOLVED || recovery.recoveryConfirmedAt == null) continue
            val blocked = capture.continuationBlocked
            if (blocked != null) {
                persistContinuation(capture, blocked)
                continue
            }
            val owner = when (main) {
                "AI_REPLY" -> "AiReplyObservationRuntime"
                "ACCOUNT_BROWSE" -> "AccountBrowseRuntime"
                "NEARBY_BROWSE" -> "NearbyBrowseRuntime"
                else -> continue
            }
            if (event.sequence <= recovery.lastEvidenceSequence || !sameMain || !sameGeneration ||
                event.component != owner ||
                event.eventType != BusinessCycleBoundary.EVENT_TYPE ||
                event.inputOrigin != BusinessCycleBoundary.ORIGIN ||
                event.severitySource != RunLogSeveritySource.PRODUCER_DECLARED ||
                event.requestId != root.requestId || event.currentState != "BOUNDARY_CONFIRMED") continue
            // A first claimed closure with a missing/failed spool must not be
            // silently replaced by a later convenient cycle.
            if (outcome.status != RunEventRollingStore.Status.WRITTEN || outcome.publishedMainTask != main) {
                persistContinuation(capture, "FIRST_CONFIRMED_CYCLE_NOT_PUBLISHED")
                continue
            }
            val source = published()
            val opening = source?.rows?.firstOrNull()
            if (source == null || opening == null || opening.sequence <= recovery.lastEvidenceSequence ||
                opening.eventId == root.eventId || opening.requestId != root.requestId ||
                source.rows.lastOrNull()?.eventId != event.eventId ||
                !RunEventRollingStore.confirmedCycleRows(source.rows)) {
                persistContinuation(capture, "FIRST_CONFIRMED_CYCLE_SOURCE_UNPROVEN")
                continue
            }
            persistContinuation(capture, "FIRST_CONFIRMED_CYCLE", source)
        }
    }

    /** Extend the existing terminal envelope once, without replacing its event or cap. */
    private fun persistContinuation(capture: OpenCapture, status: String,
                                    source: RunEventRollingStore.PublishedCycleEvidence? = null) {
        if (capture.continuationFinished) return
        capture.continuationFinished = true
        try {
            val file = File(capture.directory, LATEST)
            check(file.isFile && file.length() <= RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES)
            val document = org.json.JSONObject(file.readText(Charsets.UTF_8))
            val terminal = RunDiagnosticEventJsonCodec.decode(document.getJSONObject("event"))
            val key = requireNotNull(capture.key)
            check(terminal.sequence == capture.transaction.lastEvidenceSequence &&
                RunIncidentEvidencePolicy.outcome(terminal, key) == Outcome.RESOLVED &&
                !document.has("firstEffectiveCycle"))
            val proof = org.json.JSONObject()
                .put("status", status)
                .put("recoverySequence", terminal.sequence)
                .put("originalRootEventId", capture.cycleRoot?.eventId ?: org.json.JSONObject.NULL)
            document.put("firstEffectiveCycle", proof)
            if (source != null) {
                val retained = source.rows.filter { it.eventType == BusinessCycleBoundary.EVENT_TYPE }.toMutableList()
                fun update() {
                    val rows = org.json.JSONArray()
                    retained.sortedBy { it.sequence }.forEach { rows.put(org.json.JSONObject(encode(it))) }
                    proof.put("rows", rows)
                        .put("availableRecords", source.availableRecords)
                        .put("frozenRecords", retained.size)
                        .put("status", if (retained.size.toLong() == source.availableRecords)
                            "FIRST_CONFIRMED_CYCLE_FROZEN" else "FIRST_CONFIRMED_CYCLE_BOUNDARIES_FROZEN")
                }
                update()
                if (bytes(document.toString() + "\n") > RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES) {
                    proof.remove("rows")
                    proof.put("frozenRecords", 0).put("status", "FIRST_CONFIRMED_CYCLE_BOUNDARY_BUDGET")
                } else {
                    for (row in source.rows.asReversed()) {
                        if (row.eventType == BusinessCycleBoundary.EVENT_TYPE) continue
                        retained.add(row)
                        update()
                        if (bytes(document.toString() + "\n") > RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES) {
                            retained.removeAt(retained.lastIndex)
                            update()
                        }
                    }
                }
            }
            val payload = document.toString() + "\n"
            check(bytes(payload) <= RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES)
            writeAtomic(file, payload)
        } catch (_: Exception) {
            stats = stats.copy(writeFailures = stats.writeFailures + 1)
        }
    }

    /** Preserve cause, window, phase and decision variations independently of
     * the transaction lifecycle. Hash content, never store another raw payload. */
    private fun failureVariant(event: RunDiagnosticEvent, classification: RunIncidentClassification): FailureVariant {
        val fields = listOf(classification.signature, event.packageName, event.activityClass,
            event.windowId?.toString(), event.pageGeneration?.toString(), event.windowGeneration?.toString(),
            event.parentEventId, event.previousState, event.currentState, event.evidencePhase?.name,
            event.evidenceMissingReason, event.evidenceTruncated?.toString(), event.errorType,
            event.errorDetail, event.inputOrigin, event.inputOriginEvidence)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(fields.joinToString("") { if (it == null) "-1:" else "${it.length}:$it" }
                .toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return FailureVariant(digest, classification.signature, safeCode(event.reason ?: event.eventType),
            event.sequence, event.timestampEpochMs, event.sequence, event.timestampEpochMs)
    }

    private fun withFailureVariant(prior: Transaction, event: RunDiagnosticEvent,
                                   classification: RunIncidentClassification): Transaction {
        val observed = failureVariant(event, classification)
        val variants = prior.variants.toMutableList()
        val match = variants.indexOfFirst { it.identity == observed.identity }
        var omitted = prior.variantOmittedOccurrences
        if (match >= 0) {
            val old = variants[match]
            variants[match] = old.copy(lastSequence = observed.lastSequence, lastAt = observed.lastAt,
                occurrences = old.occurrences + 1L)
        } else {
            if (variants.size == MAX_FAILURE_VARIANTS) {
                // Preserve first and a bounded recent set. Report occurrences no
                // longer represented, rather than pretending identical causes.
                val oldest = (1 until variants.size).minByOrNull { variants[it].lastSequence } ?: 1
                omitted += variants.removeAt(oldest).occurrences
            }
            variants.add(observed)
        }
        return prior.copy(variants = variants, variantOmittedOccurrences = omitted)
    }

    // Ignore only envelope-generated identities and clocks. Explicit observation,
    // capture, parent, action, payload and all producer semantics must agree.
    private fun sameRepeatedDetail(capture: OpenCapture, event: RunDiagnosticEvent): Boolean {
        val previous = capture.latestTrigger
        val observation = if (event.observationId == event.eventId && previous.observationId == previous.eventId)
            previous.observationId else event.observationId
        val frame = if (event.captureId == event.eventId && previous.captureId == previous.eventId)
            previous.captureId else event.captureId
        if (event.copy(sequence = previous.sequence, eventId = previous.eventId,
                observationId = observation, captureId = frame,
                timestampEpochMs = previous.timestampEpochMs, elapsedRealtimeMs = previous.elapsedRealtimeMs) != previous)
            return false
        // The codec keeps stack details out of event envelopes. Suppress them only
        // when an exact independently frozen original already exists.
        val detail = event.errorDetail ?: return true
        return runCatching {
            File(capture.directory, "error_detail.txt").readText(Charsets.UTF_8) == detail
        }.getOrDefault(false)
    }

    /** Called in FIFO writer order, before adding this event to the existing recent buffer. */
    fun observe(event: RunDiagnosticEvent, recent: Collection<RunDiagnosticEvent>,
                cycleBefore: (() -> RunEventRollingStore.CycleBeforeEvidence)? = null) {
        drainScreenshot()
        if (event.eventType == "OCR_SOURCE_SCREENSHOT_EVIDENCE" && event.result == "MISSING" &&
            event.inputOrigin == "OCR_BATCH_HASH" && event.evidenceMissingReason?.let {
                Regex("[A-Za-z0-9_.:-]{1,100}").matches(it)
            } == true
        ) {
            ocrSourceFrameMissing = event
            // Late metadata may explain an existing missing source, never replace
            // an attachment or attribute another observation's frame.
            transactions.filter {
                it.key?.family == "OCR" && sameOcrSourceContext(event, it.trigger)
            }.forEach { capture ->
                runCatching {
                    val file = File(capture.directory, SOURCE_SCREENSHOT_STATUS)
                    if (file.isFile) {
                        val status = org.json.JSONObject(file.readText(Charsets.UTF_8))
                        if (status.optString("status") == "MISSING" &&
                            status.optString("reason") == "NO_VERIFIED_SOURCE_FRAME") {
                            status.put("reason", event.evidenceMissingReason)
                            writeAtomic(file, status.toString())
                        }
                    }
                }.onFailure { stats = stats.copy(writeFailures = stats.writeFailures + 1) }
            }
        }
        if (event.eventType == "OCR_SOURCE_NODE_EVIDENCE" && event.result == "MISSING" &&
            event.inputOrigin == "OCR_BATCH_HASH" && event.evidenceMissingReason?.let {
                Regex("[A-Za-z0-9_.:-]{1,100}").matches(it)
            } == true
        ) {
            ocrSourceNodeMissing = event
            // A late admission failure may annotate only its exact already-open incident.
            for (capture in transactions) {
                if (capture.key?.family == "OCR" && sameOcrSourceContext(event, capture.trigger) &&
                    capture.sourceNodeReason == "NO_VERIFIED_SOURCE_NODE_TREE"
                ) capture.sourceNodeReason = event.evidenceMissingReason ?: "NO_VERIFIED_SOURCE_NODE_TREE"
            }
        }
        val key = RunIncidentEvidencePolicy.transactionKey(event)
        val level = RunIncidentEvidencePolicy.triggerLevel(event)
        val candidates = key?.let(byKey::get).orEmpty().filter { Lifecycle.canMerge(it.transaction.state) }
        // A producer key is necessary, but conflicting explicit causal roots
        // must not merge. An unscoped progress/terminal may settle only one
        // unambiguous existing transaction, never choose among competing roots.
        val matching = if (level != null || event.parentEventId != null)
            candidates.singleOrNull { it.trigger.parentEventId == event.parentEventId }
        else candidates.singleOrNull()
        val streakKey = key?.let { it to (matching?.trigger?.parentEventId ?: event.parentEventId) }
        failureStreaks.entries.removeAll { (scope, streak) ->
            event.elapsedRealtimeMs - streak.elapsedMs > WINDOW_MS &&
                // Keep only an open read transaction with the same explicit causal root.
                !(scope.first.family == "MESSAGE_READ" && byKey[scope.first].orEmpty().any {
                    Lifecycle.canMerge(it.transaction.state) && it.trigger.parentEventId == scope.second
                })
        }
        val terminal = key?.let { RunIncidentEvidencePolicy.outcome(event, it) }
        if (Lifecycle.isTerminal(terminal) && matching != null && streakKey != null)
            failureStreaks.remove(streakKey)
        val consecutiveFailures = if (level != null && streakKey != null &&
            !Lifecycle.isTerminal(terminal)) {
            val signature = RunIncidentClassificationPolicy.signature(event).value
            val previous = failureStreaks.remove(streakKey)
            val count = if (previous != null && previous.signature == signature &&
                (event.elapsedRealtimeMs - previous.elapsedMs in 0L..WINDOW_MS ||
                    (streakKey.first.family == "MESSAGE_READ" && matching != null &&
                        event.elapsedRealtimeMs >= previous.elapsedMs)))
                (previous.count + 1L).coerceAtMost(999L) else 1L
            if (failureStreaks.size >= MAX_FAILURE_STREAKS) {
                failureStreaks.remove(failureStreaks.keys.first())
            }
            failureStreaks[streakKey] = FailureStreak(signature, count, event.elapsedRealtimeMs)
            count
        } else 1L
        val classification = RunIncidentClassificationPolicy.classify(event, consecutiveFailures.coerceAtLeast(1L))
        var mergedTrigger = false
        if (matching != null && event.sequence > matching.transaction.lastEvidenceSequence) {
            val outcome = RunIncidentEvidencePolicy.outcome(event, requireNotNull(key))
            if (level != null || outcome != null) {
                val prior = matching.transaction
                val aggregateDetail = level != null && level != RunLogLevel.FATAL &&
                    !Lifecycle.isTerminal(outcome) && sameRepeatedDetail(matching, event) &&
                    classification.kind == prior.currentClassification.kind &&
                    classification.captureTier == prior.currentClassification.captureTier &&
                    consecutiveFailures != 3L
                val updated = (if (level != null) withFailureVariant(prior, event, classification) else prior).copy(
                    aggregatedDetailOccurrences = prior.aggregatedDetailOccurrences + if (aggregateDetail) 1L else 0L,
                    state = Lifecycle.advance(prior.state, outcome),
                    occurrences = prior.occurrences + if (level != null) 1L else 0L,
                    lastTriggerSequence = if (level != null) event.sequence else prior.lastTriggerSequence,
                    lastTriggerAt = if (level != null) event.timestampEpochMs else prior.lastTriggerAt,
                    highestLevel = if (level != null && level.ordinal > prior.highestLevel.ordinal) level else prior.highestLevel,
                    lastEvidenceSequence = event.sequence,
                    progressEvents = prior.progressEvents + if (outcome == Outcome.RECOVERING) 1L else 0L,
                    lastProgressSequence = if (outcome == Outcome.RECOVERING) event.sequence else prior.lastProgressSequence,
                    lastProgressCode = if (outcome == Outcome.RECOVERING) safeCode(event.reason ?: event.eventType)
                        else prior.lastProgressCode,
                    currentClassification = if (level != null) classification else prior.currentClassification,
                    highestClassification = if (level != null &&
                        classification.kind.ordinal > prior.highestClassification.kind.ordinal)
                        classification else prior.highestClassification,
                    highestClassificationSequence = if (level != null &&
                        classification.kind.ordinal > prior.highestClassification.kind.ordinal)
                        event.sequence else prior.highestClassificationSequence,
                    recoveryConfirmedAt = if (outcome == Outcome.RESOLVED &&
                        key.family == "RECOVERY" && event.timestampEpochMs >= matching.trigger.timestampEpochMs
                    ) event.timestampEpochMs else prior.recoveryConfirmedAt,
                    endReason = when {
                        Lifecycle.isTerminal(outcome) -> "EXPLICIT_EVENT"
                        outcome == Outcome.RECOVERING -> "NONE"
                        else -> prior.endReason
                    }
                )
                if (persistTransaction(matching, updated, event)) {
                    if (updated.recoveryConfirmedAt != null && prior.recoveryConfirmedAt == null &&
                        RunIncidentEvidencePolicy.isExactRecoveryCaptureTarget(event) &&
                        event.requestGeneration == matching.trigger.requestGeneration
                    ) {
                        matching.recoveryTerminal = event
                        writeIncidentScreenshot(matching.directory, event, postRecovery = true)
                    }
                    if (level != null && (level.ordinal > prior.highestLevel.ordinal ||
                        classification.kind.ordinal > prior.highestClassification.kind.ordinal ||
                        (consecutiveFailures == 3L &&
                            classification.kind.ordinal >= prior.highestClassification.kind.ordinal))) {
                        // Preserve bounded escalation evidence; a later weaker trigger
                        // updates current classification but must not erase the peak proof.
                        // No new recovery action or incident directory is authorized.
                        runCatching { writeAtomic(File(matching.directory, "change_evidence.json"),
                            """{"schemaVersion":1,"eventSequence":${event.sequence},"kind":"${classification.kind}","captureTier":"${classification.captureTier}","incidentSignature":"${classification.signature}","consecutiveFailures":${classification.consecutiveFailures},"trigger":"LEVEL_OR_STREAK_CHANGE"}""") }
                            .onFailure { stats = stats.copy(writeFailures = stats.writeFailures + 1) }
                    }
                    if (level != null) {
                        stats = stats.copy(merged = stats.merged + 1,
                            aggregatedDetail = stats.aggregatedDetail + if (aggregateDetail) 1L else 0L)
                        recentNodeTriggers = transactions.asSequence()
                            .filter { it.latestTrigger.sequence != it.trigger.sequence }
                            .map { it.latestTrigger.sequence }.toSet()
                        if (RunIncidentEvidencePolicy.hasPhysicalTriggerWindow(event)) {
                            writeRecentStatus(matching.directory, "node", event, "MISSING", "NO_VERIFIED_LATEST_NODE_TREE")
                            writeIncidentScreenshot(matching.directory, event, recent = true)
                        }
                    }
                    if (Lifecycle.isTerminal(updated.state)) {
                        byKey[key]?.remove(matching)
                        if (byKey[key].isNullOrEmpty()) byKey.remove(key)
                    }
                    refreshOutcomes()
                }
                // A failed summary update is an evidence failure, not permission to fabricate
                // another incident identity. Original trigger and previous summary survive.
                mergedTrigger = level != null
            }
        }
        // Closing the short contextual window does not end exact transaction
        // evidence. Continue only verified cycle or recovery identity, using the
        // same AFTER byte/row budget (not another buffer, file or capture slot).
        for (capture in transactions.toList()) {
            if (event.sequence <= capture.lastAfterSequence ||
                event.elapsedRealtimeMs < capture.trigger.elapsedRealtimeMs ||
                capture.closeReason == "WRITE_FAILED") continue
            if (mergedTrigger && capture === matching) continue
            // Same producer key with conflicting or ambiguous roots cannot
            // enter another incident as exact trace/recovery evidence.
            if (key != null && capture.key == key && capture !== matching &&
                (level != null || candidates.size > 1 || event.parentEventId != null)) continue
            if (capture in open && event.elapsedRealtimeMs - capture.trigger.elapsedRealtimeMs > WINDOW_MS)
                close(capture, "WINDOW_ELAPSED")
            val withinWindow = capture in open
            val cycleRelated = sameFrozenCycle(capture, event)
            val recoveryRelated = capture === matching && key?.family == "RECOVERY" &&
                event.result != "STALE_DISCARDED"
            if (!withinWindow && !cycleRelated && !recoveryRelated) continue
            val originalRelation = RunIncidentEvidencePolicy.relation(capture.trigger, event)
            val relation = when {
                recoveryRelated -> "EXACT_IDENTITY"
                originalRelation == Relation.SAME_TRACE || originalRelation == Relation.SAME_ACTION ->
                    originalRelation.name
                cycleRelated -> "SAME_BUSINESS_CYCLE"
                withinWindow -> originalRelation?.name ?: continue
                else -> continue
            }
            val nearby = relation == Relation.NEARBY_UNCORRELATED.name
            if (nearby && capture.nearbyRecords >= MAX_NEARBY) continue
            val line = envelope("AFTER", relation, event)
            val size = bytes(line)
            if (nearby && (capture.nearbyBytes + size > MAX_NEARBY_AFTER_BYTES ||
                    capture.afterBytes + size > RunLogBudgetPolicy.MAX_INCIDENT_AFTER_BYTES)) continue
            if (capture.afterRecords >= MAX_CONTEXT_RECORDS ||
                capture.afterBytes + size > RunLogBudgetPolicy.MAX_INCIDENT_AFTER_BYTES) {
                if (withinWindow) close(capture, if (capture.afterRecords >= MAX_CONTEXT_RECORDS)
                    "POST_RECORD_LIMIT" else "POST_BYTE_LIMIT")
                // A closed context window may also exhaust its remaining budget.
                // Record the first such omission without growing the timeline.
                if ((cycleRelated || recoveryRelated) && !capture.relatedAfterLimited) {
                    capture.relatedAfterLimited = true
                    if (capture.closeReason !in setOf("POST_WINDOW_LIMIT", "POST_BYTE_LIMIT"))
                        stats = stats.copy(postLimited = stats.postLimited + 1)
                    persistAfterEnd(capture)
                }
                continue
            }
            try {
                appendLine(File(capture.directory, TIMELINE), line)
                capture.afterBytes += size
                capture.afterRecords++
                capture.lastAfterSequence = event.sequence
                stats = stats.copy(afterBytes = stats.afterBytes + size)
                if (cycleRelated) rememberFrozenParent(capture, event)
                if (nearby) {
                    capture.nearbyRecords++
                    capture.nearbyBytes += size
                }
                if (withinWindow && capture.afterRecords >= MAX_CONTEXT_RECORDS)
                    close(capture, "POST_RECORD_LIMIT")
                else if (!withinWindow) persistAfterEnd(capture)
            } catch (_: Exception) {
                stats = stats.copy(writeFailures = stats.writeFailures + 1)
                if (withinWindow) close(capture, "WRITE_FAILED")
                else {
                    capture.relatedAfterLimited = true
                    capture.closeReason = "WRITE_FAILED"
                    persistAfterEnd(capture)
                }
            }
        }

        if (level == null || mergedTrigger) return
        if (key?.family == "OCR" && transactions.any { it.key == key &&
                it.trigger.parentEventId == event.parentEventId &&
                Lifecycle.isTerminal(it.transaction.state) }) return
        // Preserve the existing total/WARN/error/fatal ceilings. Unattributed
        // context warnings cannot consume the last four WARN slots reserved for
        // explicitly keyed producer incidents. No signature-only merge is allowed.
        val uncorrelatedWarning = level == RunLogLevel.WARN && key == null
        val contextWarning = level == RunLogLevel.WARN && !highPriority(event)
        if (claimed >= RunLogBudgetPolicy.MAX_INCIDENT_CAPTURES ||
            (level == RunLogLevel.WARN && warningClaims >= MAX_WARNING_CAPTURES) ||
            (contextWarning && contextWarningClaims >= MAX_CONTEXT_WARNING_CAPTURES) ||
            (uncorrelatedWarning && uncorrelatedWarningClaims >= MAX_UNCORRELATED_WARNINGS) ||
            (level != RunLogLevel.FATAL && nonFatalClaims >= MAX_NON_FATAL_CAPTURES)
        ) {
            stats = stats.copy(rejected = stats.rejected + 1, budgetRejected = stats.budgetRejected + 1)
            return
        }
        claimed++
        if (level == RunLogLevel.WARN) warningClaims++
        if (contextWarning) contextWarningClaims++
        if (uncorrelatedWarning) uncorrelatedWarningClaims++
        if (level != RunLogLevel.FATAL) nonFatalClaims++

        val directory = File(File(runDirectory, ROOT), "incident-${event.sequence}")
        try {
            check(directory.mkdirs()) { "cannot create unique incident directory" }
            val triggerLine = envelope("TRIGGER", "TRIGGER", event)
            check(bytes(triggerLine) <= RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES)
            // Fetch only after existing incident capacity admission. Keep the same
            // BEFORE budget and timeline; failure to read cannot suppress the trigger.
            val cycle = runCatching { cycleBefore?.invoke() }
                .getOrElse { RunEventRollingStore.CycleBeforeEvidence("SOURCE_READ_FAILED") }
            val before = selectBefore(event, recent, cycle)
            val frozenCycleSequences = cycle?.rows?.map { it.sequence }?.toSet().orEmpty()
            val frozenCycleRecords = before.count { it.first in frozenCycleSequences }
            val cycleStatus = when {
                cycle == null -> "NOT_REQUESTED"
                cycle.status != "VERIFIED_SOURCE" -> cycle.status
                frozenCycleRecords.toLong() == cycle.availableRecords -> "ALL_AVAILABLE_ROWS_FROZEN"
                else -> "PARTIAL_EXISTING_BEFORE_BUDGET"
            }
            val triggerBytes = bytes(triggerLine)
            val beforeBytes = before.sumOf { bytes(it.second) }
            val initial = (before.map { it.second } + triggerLine).joinToString("")
            writeAtomic(File(directory, TIMELINE), initial)
            event.errorDetail?.let { detail ->
                // Reuse only the already bounded/redacted exception evidence.
                val safe = RunLogBudgetPolicy.truncateUtf8(
                    RunLogBudgetPolicy.redactSensitivePayload(detail), RunLogBudgetPolicy.MAX_ERROR_DETAIL_BYTES
                )
                writeAtomic(File(directory, "error_detail.txt"), safe)
            }
            writeAtomic(File(directory, CAPTURE),
                org.json.JSONObject("""{"schemaVersion":1,"triggerSequence":${event.sequence},"level":"${level.name}","severitySource":"${event.severitySource.name}","beforeRecords":${before.size},"beforeRelated":${before.count { it.third != Relation.NEARBY_UNCORRELATED.name }},"windowMs":$WINDOW_MS,"maxAfterRecords":$MAX_CONTEXT_RECORDS,"captureStatus":"OPEN","diagnosticKind":"${classification.kind}","captureTier":"${classification.captureTier}","incidentSignature":"${classification.signature}","consecutiveFailures":${classification.consecutiveFailures}}""")
                    .put("cycleBeforeStatus", cycleStatus)
                    .put("cycleBeforeRootEventId", cycle?.rootEventId ?: org.json.JSONObject.NULL)
                    .put("cycleBeforeAvailableRecords", cycle?.availableRecords ?: org.json.JSONObject.NULL)
                    .put("cycleBeforeFrozenRecords", frozenCycleRecords)
                    .toString())
            val root = cycle?.let { source ->
                source.rows.firstOrNull()?.takeIf { row ->
                    row.eventId == source.rootEventId && before.any { it.first == row.sequence }
                }
            }
            val capture = OpenCapture(directory, event, level, key,
                Transaction(state = key?.let { RunIncidentEvidencePolicy.outcome(event, it) } ?: Outcome.OPEN,
                    lastTriggerSequence = event.sequence, lastTriggerAt = event.timestampEpochMs,
                    highestLevel = level, lastEvidenceSequence = event.sequence,
                    currentClassification = classification,
                    highestClassification = classification,
                    highestClassificationSequence = event.sequence,
                    variants = listOf(failureVariant(event, classification)),
                    endReason = if (key?.let { RunIncidentEvidencePolicy.outcome(event, it) } == Outcome.UNRESOLVED)
                        "EXPLICIT_EVENT" else "NONE"), cycleRoot = root)
            if (root != null) {
                val written = before.map { it.first }.toSet()
                cycle?.rows.orEmpty().filter { it.sequence in written }.forEach {
                    rememberFrozenParent(capture, it)
                }
                rememberFrozenParent(capture, event)
            }
            check(persistTransaction(capture, capture.transaction, null)) { "initial transaction persistence failed" }
            transactions.add(capture)
            if (key != null && Lifecycle.canMerge(capture.transaction.state))
                byKey.getOrPut(key) { mutableListOf() }.add(capture)
            writeIncidentScreenshot(directory, event)
            writeOcrSourceScreenshot(capture)
            writeOcrSourceTree(capture)
            stats = stats.copy(captured = stats.captured + 1,
                triggerBytes = stats.triggerBytes + triggerBytes,
                beforeBytes = stats.beforeBytes + beforeBytes)
            refreshOutcomes()
            val slotAvailable = open.size < MAX_OPEN &&
                (level != RunLogLevel.WARN || open.count { it.level == RunLogLevel.WARN } < MAX_OPEN_WARNINGS) &&
                (!uncorrelatedWarning || open.count { it.level == RunLogLevel.WARN && it.key == null } < MAX_OPEN_UNCORRELATED_WARNINGS) &&
                (level == RunLogLevel.FATAL || open.count { it.level != RunLogLevel.FATAL } < MAX_OPEN - 1)
            if (slotAvailable) open.add(capture)
            else close(capture, "POST_WINDOW_LIMIT")
            refreshOutcomes()
        } catch (_: Exception) {
            // Leave any successfully frozen files intact. Do not fail the ordinary event write.
            stats = stats.copy(writeFailures = stats.writeFailures + 1)
        }
    }

    private fun selectBefore(
        trigger: RunDiagnosticEvent, recent: Collection<RunDiagnosticEvent>,
        cycle: RunEventRollingStore.CycleBeforeEvidence? = null
    ): List<Triple<Long, String, String>> {
        val candidates = recent.asSequence()
            .filter { it.sequence < trigger.sequence &&
                trigger.elapsedRealtimeMs - it.elapsedRealtimeMs in 0..WINDOW_MS }
            .mapNotNull { event ->
                RunIncidentEvidencePolicy.relation(trigger, event)?.let { event to it }
            }.sortedByDescending { it.first.sequence }.toList()
        val selected = mutableListOf<Triple<Long, String, String>>()
        val seen = mutableSetOf<Long>()
        var used = 0L
        fun take(event: RunDiagnosticEvent, relation: String): Boolean {
            if (event.sequence in seen) return false
            val line = envelope("BEFORE", relation, event)
            val size = bytes(line)
            if (used + size > RunLogBudgetPolicy.MAX_INCIDENT_BEFORE_BYTES) return false
            selected.add(Triple(event.sequence, line, relation))
            seen.add(event.sequence)
            used += size
            return true
        }
        // Preserve the opening before the short-window buffer can erase it.
        // A cycle association is explicitly weaker than an exact fault transaction.
        val relatedLimit = MAX_CONTEXT_RECORDS - MAX_NEARBY
        val root = cycle?.let { evidence -> evidence.rows.firstOrNull()?.takeIf { it.eventId == evidence.rootEventId } }
        if (root != null) take(root, "SAME_BUSINESS_CYCLE")
        for ((event, relation) in candidates) {
            if (selected.size >= relatedLimit) break
            if (relation != Relation.NEARBY_UNCORRELATED) take(event, relation.name)
        }
        for (event in cycle?.rows.orEmpty().asReversed()) {
            if (selected.size >= relatedLimit) break
            val relation = RunIncidentEvidencePolicy.relation(trigger, event)
            take(event, if (relation == Relation.SAME_TRACE || relation == Relation.SAME_ACTION)
                relation.name else "SAME_BUSINESS_CYCLE")
        }
        var nearbyCount = 0
        for ((event, relation) in candidates) {
            if (nearbyCount >= MAX_NEARBY || selected.size >= MAX_CONTEXT_RECORDS) break
            if (relation == Relation.NEARBY_UNCORRELATED && take(event, relation.name)) nearbyCount++
        }
        return selected.sortedBy { it.first }
    }

    private fun envelope(phase: String, relation: String, event: RunDiagnosticEvent): String =
        """{"phase":"$phase","relation":"$relation","event":${encode(event)}}""" + "\n"

    /** Every admitted incident gets one bounded admission attempt, never a writer wait. */
    private fun writeIncidentScreenshot(
        directory: File, event: RunDiagnosticEvent, recent: Boolean = false, postRecovery: Boolean = false
    ) {
        drainScreenshot()
        val ticket = ScreenshotTicket(directory, event, recent, postRecovery)
        // A delivery failure has no page trigger; never borrow a foreground business frame.
        if (RunIncidentEvidencePolicy.isNonPageExport(event)) {
            writeTicketStatus(ticket, "CAPTURE_NOT_APPLICABLE", "NON_PAGE_EXPORT_TRANSACTION")
            return
        }
        if ((RunIncidentEvidencePolicy.isTextSendDispatchBlocked(event) &&
                !RunIncidentEvidencePolicy.hasTextSendTriggerWindowEvidence(event)) ||
            (RunIncidentEvidencePolicy.isBrowseAdmissionTrigger(event) &&
                !RunIncidentEvidencePolicy.hasOwnedBrowseAdmissionEvidence(event)) ||
            (RunIncidentEvidencePolicy.isNearbyPageFaultTrigger(event) &&
                !RunIncidentEvidencePolicy.hasOwnedPageFaultIngressEvidence(event))) {
            writeTicketStatus(ticket, "CAPTURE_FAILED", "TRIGGER_WINDOW_NOT_CURRENT")
            return
        }
        if (captureScreenshot == null) {
            writeTicketStatus(ticket, "CAPTURE_NOT_REGISTERED", "NO_ANDROID_CAPTURE_PROVIDER")
            return
        }
        val current = pendingScreenshot
        if (current != null) {
            val waiting = priorityScreenshot
            val priority = ticket.priority
            val currentPriority = current.priority
            val exactOwnedFault = RunIncidentEvidencePolicy.hasOwnedPageFaultIngressEvidence(event) ||
                RunIncidentEvidencePolicy.hasTextSendTriggerWindowEvidence(event) ||
                (RunIncidentEvidencePolicy.isRecoveryOpening(event) &&
                    event.requestGeneration != null && (event.windowId ?: -1) >= 0 &&
                    event.pageGeneration != null && !event.packageName.isNullOrBlank())
            val exactRepeat = recent && RunIncidentEvidencePolicy.hasPhysicalTriggerWindow(event)
            val sameRepeatSlot = waiting?.recent == true && exactRepeat &&
                waiting.directory == directory && waiting.event.sequence < event.sequence
            val canWait = postRecovery || exactRepeat || priority > currentPriority ||
                (priority == currentPriority && highPriority(event) && exactOwnedFault)
            if (canWait && (waiting == null || priority > waiting.priority || sameRepeatSlot)) {
                waiting?.let {
                    it.take(sealing = true)
                    writeTicketStatus(it, "CAPTURE_FAILED", "CAPTURE_PRIORITY_SUPERSEDED")
                }
                priorityScreenshot = ticket
                writeTicketStatus(ticket, "CAPTURE_PENDING", "PRIORITY_CAPTURE_WAITING")
            } else writeTicketStatus(ticket, "CAPTURE_FAILED", "CAPTURE_WORKER_BUSY")
            return
        }
        startScreenshot(ticket)
    }

    private fun screenshotByteLimit(event: RunDiagnosticEvent, postRecovery: Boolean = false): Long =
        if (postRecovery || RunIncidentEvidencePolicy.capturePriority(event) <= 1)
            MAX_RUN_SCREENSHOT_BYTES - MAX_SCREENSHOT_BYTES else MAX_RUN_SCREENSHOT_BYTES

    private fun startScreenshot(ticket: ScreenshotTicket) {
        val directory = ticket.directory
        val event = ticket.event
        if (!ticket.recent && screenshotBytes >= screenshotByteLimit(event, ticket.postRecovery)) {
            writeTicketStatus(ticket, "CAPTURE_FAILED", "SCREENSHOT_RUN_BYTE_BUDGET")
            return
        }
        pendingScreenshot = ticket
        writeTicketStatus(ticket, "CAPTURE_PENDING", "CAPTURE_REQUEST_ADMITTED")
        val submitted = runCatching {
            submitScreenshot(Runnable {
                val providerStartedAt = System.currentTimeMillis()
                val result = runCatching { captureScreenshot?.invoke(event) }
                if (ticket.complete(result, providerStartedAt)) onScreenshotReady()
            })
        }.getOrDefault(false)
        if (!submitted) {
            ticket.take(sealing = true)
            pendingScreenshot = null
            writeTicketStatus(ticket, "CAPTURE_FAILED", "CAPTURE_WORKER_REJECTED")
        }
    }

    /** Called only by the existing writer. A sealed ticket rejects every late result. */
    fun drainScreenshot(sealing: Boolean = false) {
        if (sealing) {
            priorityScreenshot?.let {
                it.take(sealing = true)
                writeTicketStatus(it, "CAPTURE_FAILED", "CAPTURE_PENDING_AT_SEAL")
            }
            priorityScreenshot = null
        }
        val ticket = pendingScreenshot ?: return
        val completion = ticket.take(sealing)
        if (completion == null && !sealing) return
        pendingScreenshot = null
        try {
            commitScreenshot(ticket, completion)
        } finally {
            if (!sealing) {
                val next = priorityScreenshot
                priorityScreenshot = null
                // The existing registered provider checks the original trigger's time,
                // run and live window again. Waiting never extends that deadline.
                if (next != null) startScreenshot(next)
            }
        }
    }

    private fun commitScreenshot(ticket: ScreenshotTicket, completion: ScreenshotTicket.Completion?) {
        val directory = ticket.directory
        val event = ticket.event
        if (completion == null) {
            writeTicketStatus(ticket, "CAPTURE_FAILED", "CAPTURE_PENDING_AT_SEAL")
            return
        }
        val result = completion.result
        val png = result.getOrNull()
        val screenshot = File(directory, if (ticket.postRecovery) RECOVERY_SCREENSHOT else SCREENSHOT)
        if (ticket.postRecovery && png != null && (completion.providerStartedAt - event.timestampEpochMs !in 0L..WINDOW_MS ||
                completion.completedAt < completion.providerStartedAt)) {
            writeTicketStatus(ticket, "CAPTURE_FAILED", "RECOVERY_TARGET_CAPTURE_EXPIRED")
            return
        }
        if (ticket.recent && png != null && png.isNotEmpty()) {
            if (!RunIncidentEvidencePolicy.hasPhysicalTriggerWindow(event) ||
                completion.providerStartedAt - event.timestampEpochMs !in 0L..WINDOW_MS ||
                completion.completedAt < completion.providerStartedAt) {
                writeTicketStatus(ticket, "CAPTURE_FAILED", "LATEST_TRIGGER_CONTEXT_OR_TIME_UNVERIFIED")
                return
            }
            if (png.size > MAX_SCREENSHOT_BYTES) {
                writeTicketStatus(ticket, "CAPTURE_FAILED", "SCREENSHOT_BYTE_BUDGET")
                return
            }
            val first = screenshot.takeIf {
                it.isFile && runCatching {
                    val status = JSONObject(File(directory, SCREENSHOT_STATUS).readText())
                    status.optString("status") == "CAPTURED" &&
                        status.optString("contextStatus") == "TRIGGER_WINDOW_MATCHED"
                }.getOrDefault(false)
            }?.takeIf { runCatching { digestFile(it) == digestBytes(png) }.getOrDefault(false) }
            retainRecentScene(directory, "screenshot", event, png, first?.let { SCREENSHOT },
                completion.completedAt, completion.providerStartedAt)
            return
        }
        if (png != null && png.isNotEmpty()) {
            if (png.size > MAX_SCREENSHOT_BYTES || png.size.toLong() > screenshotByteLimit(event, ticket.postRecovery) - screenshotBytes) {
                writeTicketStatus(ticket, "CAPTURE_FAILED", "SCREENSHOT_BYTE_BUDGET")
                return
            }
            val written = runCatching { writeAtomicBytes(screenshot, png) }
            if (written.isFailure) {
                writeTicketStatus(ticket, "WRITE_FAILED",
                    safeCode(written.exceptionOrNull()?.javaClass?.simpleName ?: "UNKNOWN"))
                return
            }
            if (screenshot.isFile) {
                screenshotBytes += png.size
                val completeContext = (event.windowId ?: -1) >= 0 &&
                    (event.pageGeneration != null || event.windowGeneration != null) &&
                    !event.packageName.isNullOrBlank() && event.packageName != "UNKNOWN" &&
                    !event.activityClass.isNullOrBlank() && event.activityClass != "UNKNOWN"
                writeTicketStatus(ticket, "CAPTURED", "INCIDENT_TRIGGER",
                    phase = if (ticket.postRecovery) "POST_RECOVERY" else "POST_TRIGGER",
                    contextStatus = when {
                        completeContext -> "TRIGGER_WINDOW_MATCHED"
                        RunIncidentEvidencePolicy.hasWindowOnlyTriggerEvidence(event) ->
                            "TRIGGER_WINDOW_MATCHED_ACTIVITY_UNAVAILABLE"
                        else -> "TRIGGER_CONTEXT_INCOMPLETE"
                    },
                    recordedAtEpochMs = completion.completedAt,
                    providerStartedAtEpochMs = completion.providerStartedAt,
                    persistedAtEpochMs = System.currentTimeMillis())
                return
            }
            writeTicketStatus(ticket, "WRITE_FAILED", "SCREENSHOT_FILE_MISSING")
            return
        }
        val failure = result.exceptionOrNull()
        val reason = when {
            failure is ScreenshotUnavailable -> safeCode(failure.reasonCode)
            failure != null -> safeCode("CAPTURE_EXCEPTION:" + failure.javaClass.simpleName)
            else -> "CAPTURE_CALLBACK_EMPTY"
        }
        writeTicketStatus(ticket,
            if (reason == "NO_ANDROID_CAPTURE_PROVIDER") "CAPTURE_NOT_REGISTERED" else "CAPTURE_FAILED",
            reason)
    }

    private fun writeTicketStatus(ticket: ScreenshotTicket, status: String, reason: String,
                                  phase: String? = null, contextStatus: String? = null,
                                  recordedAtEpochMs: Long? = null,
                                  providerStartedAtEpochMs: Long? = null,
                                  persistedAtEpochMs: Long? = null) {
        if (ticket.recent) writeRecentStatus(ticket.directory, "screenshot", ticket.event, status, reason)
        else writeScreenshotStatus(ticket.directory, status, reason, phase, contextStatus,
            recordedAtEpochMs, providerStartedAtEpochMs, persistedAtEpochMs,
            recoveryTarget = ticket.event.takeIf { ticket.postRecovery })
    }

    // Recent scenes reuse the existing writer, incident directory, node count
    // and screenshot byte budget. The original trigger/source/recovery files
    // are immutable. Metadata and content are separate so identical bytes
    // can prove a new observation without being copied.
    private fun readRecent(directory: File, kind: String): JSONObject {
        val file = File(directory, recentMetadataName(kind))
        if (!file.exists()) return JSONObject().put("schemaVersion", 1)
        check(file.isFile && file.length() <= RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES)
        return JSONObject(file.readText(Charsets.UTF_8))
    }

    private fun writeRecentStatus(directory: File, kind: String, event: RunDiagnosticEvent,
                                  status: String, reason: String) {
        runCatching {
            val doc = readRecent(directory, kind)
            if (event.sequence < doc.optLong("attemptSequence", -1L)) return
            doc.put("attemptSequence", event.sequence).put("attemptAtEpochMs", event.timestampEpochMs)
                .put("attemptStatus", status).put("attemptReason", safeCode(reason))
            persistRecentMetadata(directory, kind, doc)
        }.onFailure { stats = stats.copy(writeFailures = stats.writeFailures + 1) }
    }

    private fun persistRecentMetadata(directory: File, kind: String, doc: JSONObject) {
        if (bytes(doc.toString()) > RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES) {
            doc.remove("representative")
            doc.put("representativeStatus", "METADATA_BYTE_BUDGET")
        }
        check(bytes(doc.toString()) <= RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES)
        writeAtomic(File(directory, recentMetadataName(kind)), doc.toString())
    }

    private fun updateRecentUsage(kind: String, file: File, length: Long, added: Boolean) {
        val sign = if (added) 1 else -1
        if (kind == "screenshot") screenshotBytes += sign * length
        else {
            recentNodeFiles += sign
            if (file.name.startsWith("recent-node-context-")) contextRecentNodeFiles += sign
            stats = stats.copy(pageEvidenceBytes = stats.pageEvidenceBytes + sign * length,
                pageEvidenceCount = (pageEvidenceCount + recentNodeFiles).toLong())
        }
    }

    private fun cleanupRecentBlobs(directory: File, kind: String, doc: JSONObject): Boolean {
        val keep = listOfNotNull(doc.optJSONObject("latest"), doc.optJSONObject("representative"))
            .map { it.optString("path") }.toSet()
        var complete = true
        for (file in recentBlobs(directory, kind)) {
            if (file.name in keep) continue
            val length = file.length()
            if (file.delete()) updateRecentUsage(kind, file, length, false)
            else {
                complete = false
                stats = stats.copy(writeFailures = stats.writeFailures + 1)
            }
        }
        return complete
    }

    private fun retainRecentScene(directory: File, kind: String, event: RunDiagnosticEvent,
                                  payload: ByteArray, firstPath: String?,
                                  capturedAt: Long, providerStartedAt: Long? = null,
                                  runGeneration: Long? = null): Boolean {
        var created: File? = null
        return try {
            val doc = readRecent(directory, kind)
            val prior = doc.optJSONObject("latest")
            if ((prior?.optJSONObject("trigger")?.optLong("sequence", -1L) ?: -1L) > event.sequence) return false
            val contentHash = digestBytes(payload)
            // An orphan caused by failed cleanup is not permission to grow another slot.
            if (!cleanupRecentBlobs(directory, kind, doc)) {
                writeRecentStatus(directory, kind, event, "MISSING", "RECENT_BLOB_CLEANUP_FAILED")
                return false
            }
            val matchingBlob = recentBlobs(directory, kind).firstOrNull {
                it.name.contains(contentHash) && digestFile(it) == contentHash
            }
            val file = if (firstPath != null) File(directory, firstPath)
                else matchingBlob ?: File(directory, if (kind == "screenshot")
                    "recent-screenshot-" + contentHash + ".png"
                else "recent-node-" + (if (highPriority(event)) "priority-" else "context-") + contentHash + ".json")
            if (firstPath == null && matchingBlob == null) {
                val admitted = if (kind == "screenshot") payload.size.toLong() <= screenshotByteLimit(event) - screenshotBytes
                else admitsNewNode(event, payload.size.toLong())
                if (!admitted || recentBlobs(directory, kind).size > 2) {
                    writeRecentStatus(directory, kind, event, "MISSING", "RECENT_SCENE_CAPACITY_REJECTED")
                    return false
                }
                check(!file.exists())
                writeAtomicBytes(file, payload)
                created = file
                updateRecentUsage(kind, file, file.length(), true)
            }
            check(file.isFile && file.length() > 0L)
            val entry = JSONObject().put("trigger", JSONObject(encode(event)))
                .put("path", firstPath ?: file.name).put("sha256", digestFile(file))
                .put("contentSha256", contentHash).put("capturedAtEpochMs", capturedAt)
                .put("phase", if (capturedAt == event.timestampEpochMs) "AT_TRIGGER" else "POST_TRIGGER")
                .put("providerStartedAtEpochMs", providerStartedAt ?: JSONObject.NULL)
                .put("runGeneration", runGeneration ?: JSONObject.NULL)
                .put("contextStatus", if (RunIncidentEvidencePolicy.hasWindowOnlyTriggerEvidence(event))
                    "TRIGGER_WINDOW_MATCHED_ACTIVITY_UNAVAILABLE" else "TRIGGER_WINDOW_MATCHED")
            val representative = if (prior?.optString("contentSha256") != contentHash)
                prior else doc.optJSONObject("representative")
            if (representative != null && representative.optString("contentSha256") != contentHash)
                doc.put("representative", representative).put("representativeStatus", "RETAINED")
            else doc.remove("representative")
            doc.put("latest", entry)
            if (event.sequence >= doc.optLong("attemptSequence", -1L)) {
                doc.put("attemptSequence", event.sequence).put("attemptAtEpochMs", event.timestampEpochMs)
                    .put("attemptStatus", "CAPTURED").put("attemptReason", "EXACT_RECENT_TRIGGER")
            }
            persistRecentMetadata(directory, kind, doc)
            // Metadata is authoritative before releasing superseded content.
            created = null
            cleanupRecentBlobs(directory, kind, doc)
            true
        } catch (_: Exception) {
            created?.let { file ->
                val length = file.length()
                if (file.delete()) updateRecentUsage(kind, file, length, false)
            }
            stats = stats.copy(writeFailures = stats.writeFailures + 1)
            writeRecentStatus(directory, kind, event, "WRITE_FAILED", "RECENT_SCENE_WRITE_FAILED")
            false
        }
    }

    private fun recordRecentNode(capture: OpenCapture, taskId: String, runGeneration: Long,
                                 snapshot: AccessibilityTreeSnapshot): Boolean {
        val trigger = capture.latestTrigger
        val window = snapshot.window
        if (!RunIncidentEvidencePolicy.hasPhysicalTriggerWindow(trigger) ||
            trigger.taskId != taskId || trigger.windowId != snapshot.windowId ||
            trigger.pageGeneration != window.generation || trigger.packageName != window.packageName ||
            (trigger.activityClass != window.activityClass &&
                !RunIncidentEvidencePolicy.hasWindowOnlyTriggerEvidence(trigger)) ||
            (capture.key?.family in setOf("OCR", "RECOVERY", "MESSAGE_READ", "TEXT_SEND_ADMISSION", "BROWSE_CARD_ADMISSION") &&
                trigger.requestGeneration != runGeneration) ||
            (RunIncidentEvidencePolicy.isTextSendDispatchBlocked(trigger) &&
                !RunIncidentEvidencePolicy.hasTextSendTriggerWindowEvidence(trigger)) ||
            snapshot.capturedAtEpochMs - trigger.timestampEpochMs !in 0L..WINDOW_MS ||
            capture.transaction.recoveryConfirmedAt?.let { snapshot.capturedAtEpochMs > it } == true) {
            writeRecentStatus(capture.directory, "node", trigger, "MISSING", "LATEST_NODE_CONTEXT_MISMATCH")
            return false
        }
        return runCatching {
            val dump = NodeDumpFormatter.dump(snapshot, NodeDumpOptions(
                format = NodeDumpFormat.JSON, maxNodes = snapshot.nodes.size, includeText = false, indent = ""))
            val payload = normalizedNodePayload(JSONObject(dump.content), JSONObject(dump.manifestJson))
            if (payload.size.toLong() > MAX_PAGE_EVIDENCE_BYTES) {
                writeRecentStatus(capture.directory, "node", trigger, "MISSING", "NODE_FULL_PAYLOAD_BYTE_BUDGET")
                return false
            }
            val first = pageEvidenceFiles(runDirectory).firstOrNull { file ->
                runCatching {
                    val doc = JSONObject(file.readText(Charsets.UTF_8))
                    val evidence = doc.getJSONObject("evidence")
                    evidence.optString("incidentId") == capture.directory.name &&
                        evidence.optLong("triggerSequence") == capture.trigger.sequence &&
                        evidence.optString("phase") in setOf("AT_TRIGGER", "POST_TRIGGER") &&
                        normalizedNodePayload(doc.getJSONObject("tree"), doc.getJSONObject("manifest")).contentEquals(payload)
                }.getOrDefault(false)
            }
            retainRecentScene(capture.directory, "node", trigger, payload,
                first?.let { "../page_nodes/" + it.name }, snapshot.capturedAtEpochMs, runGeneration = runGeneration)
        }.getOrElse {
            stats = stats.copy(writeFailures = stats.writeFailures + 1)
            writeRecentStatus(capture.directory, "node", trigger, "WRITE_FAILED", "RECENT_NODE_WRITE_FAILED")
            false
        }
    }

    private fun writeScreenshotStatus(
        directory: File,
        status: String,
        reason: String,
        phase: String? = null,
        contextStatus: String? = null,
        recordedAtEpochMs: Long? = null,
        providerStartedAtEpochMs: Long? = null,
        persistedAtEpochMs: Long? = null,
        recoveryTarget: RunDiagnosticEvent? = null
    ) {
        runCatching {
            val metadata = org.json.JSONObject()
                .put("schemaVersion", 1).put("status", status).put("reason", safeCode(reason))
            phase?.let { metadata.put("phase", it) }
            contextStatus?.let { metadata.put("contextStatus", it) }
            recordedAtEpochMs?.let {
                metadata.put("recordedAtEpochMs", it)
                    .put("timestampSource", "PROVIDER_COMPLETION_NOT_PLATFORM_CAPTURE")
            }
            providerStartedAtEpochMs?.let { metadata.put("providerStartedAtEpochMs", it) }
            persistedAtEpochMs?.let { metadata.put("persistedAtEpochMs", it) }
            recoveryTarget?.let {
                metadata.put("phase", "POST_RECOVERY").put("terminalSequence", it.sequence)
                    .put("terminalAtEpochMs", it.timestampEpochMs).put("observationId", it.observationId)
                    .put("runId", it.runId).put("requestGeneration", it.requestGeneration)
                    .put("windowId", it.windowId).put("pageGeneration", it.pageGeneration)
                if (status == "CAPTURED") metadata.put("contentSha256", digestFile(File(directory, RECOVERY_SCREENSHOT)))
            }
            writeAtomic(File(directory, if (recoveryTarget == null) SCREENSHOT_STATUS else RECOVERY_SCREENSHOT_STATUS),
                metadata.toString())
        }.onFailure { stats = stats.copy(writeFailures = stats.writeFailures + 1) }
    }

    private fun writeAtomicBytes(target: File, bytes: ByteArray) {
        val temporary = File(target.parentFile, target.name + ".tmp")
        try {
            temporary.writeBytes(bytes)
            Files.move(
                temporary.toPath(), target.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
            )
        } finally {
            temporary.delete()
        }
    }

    private fun close(capture: OpenCapture, status: String) {
        open.remove(capture)
        capture.closeReason = status
        refreshOutcomes()
        if (status == "POST_WINDOW_LIMIT" || status == "POST_BYTE_LIMIT") {
            stats = stats.copy(postLimited = stats.postLimited + 1)
        }
        persistAfterEnd(capture)
    }

    private fun persistAfterEnd(capture: OpenCapture) {
        val status = capture.closeReason ?: return
        try {
            writeEnd(capture.directory, status, capture.afterRecords, capture.relatedAfterLimited)
        } catch (_: Exception) {
            stats = stats.copy(writeFailures = stats.writeFailures + 1)
        }
    }

    private fun safeCode(value: String): String =
        value.takeIf { it.length in 1..100 && it.matches(Regex("[A-Za-z0-9_.:-]+")) } ?: "UNKNOWN"

    private fun persistTransaction(capture: OpenCapture, updated: Transaction, evidence: RunDiagnosticEvent?): Boolean {
        return try {
            if (evidence != null) {
                val line = envelope("TRANSACTION", "EXACT_IDENTITY", evidence)
                check(bytes(line) <= RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES)
                val document = org.json.JSONObject(line)
                val latestTrigger = if (updated.lastTriggerSequence == evidence.sequence) evidence else capture.latestTrigger
                if (latestTrigger.sequence != evidence.sequence && latestTrigger.sequence != capture.trigger.sequence) {
                    document.put("latestTrigger", org.json.JSONObject(encode(latestTrigger)))
                    if (bytes(document.toString() + "\n") > RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES)
                        document.remove("latestTrigger")
                }
                val extended = document.toString() + "\n"
                // Preserve original terminal event even if a second event cannot fit.
                writeAtomic(File(capture.directory, LATEST),
                    if (bytes(extended) <= RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES) extended else line)
            }
            val variants = org.json.JSONArray()
            updated.variants.forEach { variant ->
                variants.put(org.json.JSONObject()
                    .put("identity", variant.identity).put("incidentSignature", variant.signature)
                    .put("reason", variant.reason)
                    .put("firstSequence", variant.firstSequence).put("firstAt", variant.firstAt)
                    .put("lastSequence", variant.lastSequence).put("lastAt", variant.lastAt)
                    .put("occurrences", variant.occurrences))
            }
            val transaction = org.json.JSONObject("""{"schemaVersion":1,"state":"${updated.state.name}","occurrences":${updated.occurrences},"firstTriggerSequence":${capture.trigger.sequence},"firstTriggerAt":${capture.trigger.timestampEpochMs},"lastTriggerSequence":${updated.lastTriggerSequence},"lastTriggerAt":${updated.lastTriggerAt},"highestLevel":"${updated.highestLevel.name}","lastEvidenceSequence":${updated.lastEvidenceSequence},"progressEvents":${updated.progressEvents},"lastProgressSequence":${updated.lastProgressSequence ?: "null"},"lastProgressCode":"${updated.lastProgressCode}","endReason":"${updated.endReason}","incidentSignature":"${updated.currentClassification.signature}","consecutiveFailures":${updated.currentClassification.consecutiveFailures},"currentKind":"${updated.currentClassification.kind}","currentCaptureTier":"${updated.currentClassification.captureTier}","highestKind":"${updated.highestClassification.kind}","highestCaptureTier":"${updated.highestClassification.captureTier}","highestClassificationSequence":${updated.highestClassificationSequence}}""")
                .put("failureVariants", variants)
                .put("variantOmittedOccurrences", updated.variantOmittedOccurrences)
                .put("aggregatedDetailOccurrences", updated.aggregatedDetailOccurrences)
                .put("latestTriggerEvidenceStatus", when {
                    updated.lastTriggerSequence == capture.trigger.sequence -> "FIRST_TRIGGER_TIMELINE"
                    evidence?.sequence == updated.lastTriggerSequence -> "LATEST_ENVELOPE_EVENT"
                    else -> runCatching {
                        val document = org.json.JSONObject(File(capture.directory, LATEST).readText())
                        when {
                            document.optJSONObject("event")?.optLong("sequence", -1L) ==
                                updated.lastTriggerSequence -> "LATEST_ENVELOPE_EVENT"
                            document.optJSONObject("latestTrigger")?.optLong("sequence", -1L) ==
                                updated.lastTriggerSequence -> "LATEST_ENVELOPE_TRIGGER"
                            else -> "SUMMARY_ONLY"
                        }
                    }.getOrDefault("SUMMARY_ONLY")
                })
            check(bytes(transaction.toString()) <= RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES)
            writeAtomic(File(capture.directory, TRANSACTION), transaction.toString())
            if (evidence != null && evidence.sequence == updated.lastTriggerSequence)
                capture.latestTrigger = evidence
            capture.transaction = updated
            true
        } catch (_: Exception) {
            stats = stats.copy(writeFailures = stats.writeFailures + 1)
            false
        }
    }

    private fun refreshOutcomes() {
        stats = stats.copy(
            resolved = transactions.count { it.transaction.state == Outcome.RESOLVED }.toLong(),
            interrupted = transactions.count { it.transaction.state == Outcome.INTERRUPTED }.toLong(),
            unresolved = transactions.count {
                it.transaction.state in Lifecycle.active || it.transaction.state == Outcome.UNRESOLVED
            }.toLong(),
            activeCaptures = open.size.toLong()
        )
    }

    /** Diagnostic timeout advances without a new business event or UI observation. */
    fun expireAt(nowElapsedMs: Long) {
        open.toList().forEach { capture ->
            if (nowElapsedMs - capture.trigger.elapsedRealtimeMs > WINDOW_MS)
                close(capture, "WINDOW_ELAPSED_TIMER")
        }
    }

    fun nextExpiryDelayMillis(nowElapsedMs: Long): Long? =
        open.minOfOrNull { capture ->
            (WINDOW_MS + 1L - (nowElapsedMs - capture.trigger.elapsedRealtimeMs))
                .coerceAtLeast(1L)
        }

    fun finish() {
        drainScreenshot(sealing = true)
        open.toList().forEach { close(it, "RUN_ENDED") }
        for (capture in transactions) {
            if (capture.key?.family == "RECOVERY" && capture.transaction.state == Outcome.RESOLVED &&
                capture.cycleRoot != null && capture.trigger.parentEventId == capture.cycleRoot.eventId &&
                !capture.continuationFinished)
                persistContinuation(capture, capture.continuationBlocked ?: "NO_CONFIRMED_CYCLE_BEFORE_RUN_END")
            if (capture.transaction.state in Lifecycle.active) {
                persistTransaction(capture, capture.transaction.copy(state = Outcome.UNRESOLVED,
                    endReason = "RUN_ENDED_WITHOUT_PROOF"), null)
            }
        }
        refreshOutcomes()
        byKey.clear()
        failureStreaks.clear()
        recentNodeTriggers = emptySet()
        ocrSourceFrame = null
        ocrSourceFrameMissing = null
        ocrSourceTree = null
        ocrSourceNodeMissing = null
    }

    /** Status is written after all admitted node writes, with exact incident identity. */
    fun writeNodeEvidenceStatuses(missingReasons: Map<Long, String>) {
        for (capture in transactions) {
            val trigger = capture.trigger
            if (capture.latestTrigger.sequence != trigger.sequence) {
                val latest = capture.latestTrigger
                val missing = missingReasons[latest.sequence]
                if (missing != null && runCatching {
                        readRecent(capture.directory, "node").optString("attemptStatus") != "CAPTURED"
                    }.getOrDefault(true))
                    writeRecentStatus(capture.directory, "node", latest, "MISSING", missing)
            }
            val linked = capture.directory.name in linkedNodeIncidents
            val postRecoveryLinked = capture.directory.name in postRecoveryNodeIncidents
            val reason = when {
                RunIncidentEvidencePolicy.isNonPageExport(trigger) -> "NON_PAGE_EXPORT_TRANSACTION"
                linked -> "EXACT_INCIDENT_NODE_LINK"
                postRecoveryLinked -> "ONLY_POST_RECOVERY_NODE_AVAILABLE"
                capture.directory.name in nodeByteBudgetRejectedIncidents -> "NODE_FULL_PAYLOAD_BYTE_BUDGET"
                capture.directory.name in nodeRunBudgetRejectedIncidents -> "NODE_RUN_BYTE_OR_CONTEXT_BUDGET"
                missingReasons.containsKey(trigger.sequence) -> safeCode(missingReasons.getValue(trigger.sequence))
                (RunIncidentEvidencePolicy.isTextSendDispatchBlocked(trigger) &&
                    !RunIncidentEvidencePolicy.hasTextSendTriggerWindowEvidence(trigger)) ||
                    (RunIncidentEvidencePolicy.isBrowseAdmissionTrigger(trigger) &&
                        !RunIncidentEvidencePolicy.hasOwnedBrowseAdmissionEvidence(trigger)) ||
                    (RunIncidentEvidencePolicy.isNearbyPageFaultTrigger(trigger) &&
                        !RunIncidentEvidencePolicy.hasOwnedPageFaultIngressEvidence(trigger)) ->
                    "TRIGGER_WINDOW_NOT_CURRENT"
                capture.key?.family == "OCR" && missingReasons.containsKey(capture.transaction.lastTriggerSequence) ->
                    safeCode(missingReasons.getValue(capture.transaction.lastTriggerSequence))
                (trigger.windowId ?: -1) < 0 || trigger.pageGeneration == null ||
                    trigger.packageName.isNullOrBlank() || (trigger.activityClass.isNullOrBlank() &&
                        !RunIncidentEvidencePolicy.hasWindowOnlyTriggerEvidence(trigger)) ->
                    "TRIGGER_CONTEXT_INCOMPLETE"
                else -> "NO_VERIFIED_MATCHING_NODE_TREE"
            }
            runCatching {
                val status = org.json.JSONObject()
                    .put("schemaVersion", 1)
                    .put("triggerSequence", trigger.sequence)
                    .put("status", if (linked) "CAPTURED" else "MISSING")
                    .put("reason", reason)
                    .put("postRecoveryStatus", if (postRecoveryLinked) "CAPTURED" else "MISSING")
                    .put("postRecoveryReason", if (postRecoveryLinked) "EXACT_RECOVERY_TERMINAL_NODE"
                        else "NO_VERIFIED_POST_RECOVERY_NODE")
                if (capture.key?.family == "OCR") status
                    .put("lastKnownStatus", if (capture.sourceNodeReason == "EXACT_OCR_SOURCE_PAGE") "CAPTURED" else "MISSING")
                    .put("lastKnownReason", capture.sourceNodeReason)
                writeAtomic(File(capture.directory, NODE_STATUS), status.toString())
            }.onFailure { stats = stats.copy(writeFailures = stats.writeFailures + 1) }
        }
    }

    companion object {
        internal const val MAX_SCREENSHOT_BYTES = 8 * 1024 * 1024
        private const val MAX_RUN_SCREENSHOT_BYTES = 32L * 1024 * 1024
        private const val NODE_STATUS = "node_tree_status.json"
        private const val ROOT = "incidents"
        private const val PAGE_NODES = "page_nodes"
        internal const val MAX_CONTEXT_PAGE_EVIDENCE = 12
        // Whole-file admission; preserve the previous theoretical 16 * 8 MiB ceiling,
        // but let small independent fault trees use the available bytes instead of slots.
        internal const val MAX_PAGE_EVIDENCE_BYTES = 8L * 1024L * 1024L
        internal const val MAX_RUN_PAGE_EVIDENCE_BYTES = 128L * 1024L * 1024L
        // Reserve at least 96 MiB of the run's node budget from context-only evidence.
        internal const val MAX_CONTEXT_PAGE_EVIDENCE_BYTES = 32L * 1024L * 1024L
        private const val TIMELINE = "timeline.jsonl"
        private const val CAPTURE = "capture.json"
        private const val END = "capture_end.json"
        private const val TRANSACTION = "transaction.json"
        private const val LATEST = "latest_evidence.json"
        private const val WINDOW_MS = 30_000L
        private const val MAX_FAILURE_STREAKS = 64
        private const val MAX_FAILURE_VARIANTS = 8
        private const val MAX_CONTEXT_RECORDS = 32
        private const val MAX_NEARBY = 8
        private const val MAX_NEARBY_AFTER_BYTES = 8 * 1024
        private const val MAX_OPEN = 8
        private const val MAX_OPEN_WARNINGS = 4
        // Keep low-value warning admission unchanged; reserve capacity for independent exact faults.
        private const val MAX_WARNING_CAPTURES = RunLogBudgetPolicy.MAX_INCIDENT_CAPTURES - 16
        private const val MAX_CONTEXT_WARNING_CAPTURES = 12
        private const val MAX_UNCORRELATED_WARNINGS = 12
        private const val MAX_OPEN_UNCORRELATED_WARNINGS = MAX_OPEN_WARNINGS - 1
        private const val MAX_NON_FATAL_CAPTURES = RunLogBudgetPolicy.MAX_INCIDENT_CAPTURES - 4
        private const val SCREENSHOT = "screenshot.png"
        private const val RECOVERY_SCREENSHOT = "post_recovery_screenshot.png"
        private const val RECOVERY_SCREENSHOT_STATUS = "post_recovery_screenshot_status.json"
        private const val SCREENSHOT_STATUS = "screenshot_status.json"
        private const val SOURCE_SCREENSHOT = "last_known_screenshot.png"
        private const val SOURCE_SCREENSHOT_STATUS = "last_known_screenshot_status.json"

        internal fun recentMetadataName(kind: String): String {
            require(kind == "screenshot" || kind == "node")
            return "recent_" + kind + "_evidence.json"
        }

        internal fun recentBlobs(directory: File, kind: String): List<File> {
            val pattern = if (kind == "screenshot") Regex("recent-screenshot-[0-9a-f]{64}[.]png")
                else Regex("recent-node-(priority|context)-[0-9a-f]{64}[.]json")
            return directory.listFiles().orEmpty().filter { it.isFile && pattern.matches(it.name) }.sortedBy { it.name }
        }

        internal fun digestBytes(payload: ByteArray): String = MessageDigest.getInstance("SHA-256")
            .digest(payload).joinToString("") { "%02x".format(it) }

        internal fun digestFile(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        // Time is a property of each capture reference, not its structural
        // content. Preserve real capture time in the reference, never in a
        // reused tree blob. All other dump metadata remains part of identity.
        internal fun normalizedNodePayload(tree: JSONObject, manifest: JSONObject): ByteArray {
            val normalizedTree = JSONObject(tree.toString())
            normalizedTree.getJSONObject("capture").put("capturedAtEpochMs", 0L)
            val normalizedManifest = JSONObject(manifest.toString()).put("capturedAtEpochMs", 0L)
            return JSONObject().put("tree", normalizedTree).put("manifest", normalizedManifest)
                .toString().toByteArray(Charsets.UTF_8)
        }

        private fun bytes(value: String): Long = value.toByteArray(Charsets.UTF_8).size.toLong()

        fun directories(runDirectory: File): List<File> =
            File(runDirectory, ROOT).listFiles().orEmpty().filter {
                it.isDirectory && it.name.matches(Regex("incident-[0-9]+"))
            }.sortedBy { it.name.substringAfter("incident-").toLongOrNull() ?: Long.MAX_VALUE }

        fun pageEvidenceFiles(runDirectory: File): List<File> =
            File(File(runDirectory, ROOT), PAGE_NODES).listFiles().orEmpty()
                .filter { it.isFile && it.name.matches(Regex("page-[0-9]+[.]json")) }
                .sortedBy { it.name.substringAfter("page-").substringBefore(".").toIntOrNull() ?: Int.MAX_VALUE }

        fun files(runDirectory: File): List<File> =
            directories(runDirectory).flatMap { dir ->
                listOf(CAPTURE, TIMELINE, END, TRANSACTION, LATEST, SCREENSHOT, SCREENSHOT_STATUS,
                    SOURCE_SCREENSHOT, SOURCE_SCREENSHOT_STATUS, RECOVERY_SCREENSHOT, RECOVERY_SCREENSHOT_STATUS, NODE_STATUS, "error_detail.txt",
                    "incident.json", "decision_trace.jsonl", "evidence.json", "recovery_result.json",
                    "change_evidence.json", "decision_trace_meta.json", recentMetadataName("screenshot"),
                    recentMetadataName("node"))
                    .map { File(dir, it) }.filter(File::isFile) +
                    recentBlobs(dir, "screenshot") + recentBlobs(dir, "node")
            } + pageEvidenceFiles(runDirectory)

        fun transactionState(directory: File): Outcome? = runCatching {
            val value = Regex(""""state":"([A-Z_]+)"""").find(File(directory, TRANSACTION).readText())
                ?.groupValues?.get(1) ?: return@runCatching null
            Outcome.valueOf(value)
        }.getOrNull()

        fun mergedOccurrences(directory: File): Long = runCatching {
            val count = Regex(""""occurrences":([0-9]+)""").find(File(directory, TRANSACTION).readText())
                ?.groupValues?.get(1)?.toLongOrNull() ?: 1L
            (count - 1L).coerceAtLeast(0L)
        }.getOrDefault(0L)

        /** Never resume a capture window or transaction in a different process or run. */
        fun recoverInterrupted(runDirectory: File): Long {
            var failures = 0L
            for (directory in directories(runDirectory)) {
                try {
                    val transaction = File(directory, TRANSACTION)
                    if (transactionState(directory) in Lifecycle.active) {
                        val original = transaction.readText()
                        val changed = original.replace("\"state\":\"${transactionState(directory)?.name}\"", "\"state\":\"INTERRUPTED\"")
                            .replace(Regex(""""endReason":"[A-Z_]+""""), "\"endReason\":\"PROCESS_INTERRUPTED\"")
                        writeAtomic(transaction, changed)
                    }
                    for (statusName in listOf(SCREENSHOT_STATUS, RECOVERY_SCREENSHOT_STATUS)) {
                        val screenshotStatus = File(directory, statusName)
                        val metadata = screenshotStatus.takeIf(File::isFile)?.let {
                            runCatching { JSONObject(it.readText()) }.getOrNull()
                        } ?: continue
                        if (metadata.optString("status") == "CAPTURE_PENDING") {
                            metadata.put("status", "CAPTURE_FAILED")
                                .put("reason", "PROCESS_INTERRUPTED_BEFORE_CAPTURE_COMMIT")
                            writeAtomic(screenshotStatus, metadata.toString())
                        }
                    }
                    for (kind in listOf("screenshot", "node")) {
                        val meta = File(directory, recentMetadataName(kind))
                        if (meta.isFile && meta.length() <= RunLogBudgetPolicy.MAX_INCIDENT_TRIGGER_BYTES) {
                            val doc = JSONObject(meta.readText(Charsets.UTF_8))
                            if (doc.optString("attemptStatus") == "CAPTURE_PENDING") {
                                doc.put("attemptStatus", "CAPTURE_FAILED")
                                    .put("attemptReason", "PROCESS_INTERRUPTED_BEFORE_CAPTURE_COMMIT")
                                writeAtomic(meta, doc.toString())
                            }
                        }
                    }
                    // No new page read is possible after process death. Export still
                    // independently validates any node attachment already on disk.
                    val nodeStatus = File(directory, NODE_STATUS)
                    if (!nodeStatus.isFile && File(directory, CAPTURE).isFile) {
                        writeAtomic(nodeStatus, """{"schemaVersion":1,"status":"MISSING","reason":"PROCESS_INTERRUPTED_BEFORE_NODE_STATUS_SEAL"}""")
                    }
                    if (File(directory, END).isFile) continue
                    val after = File(directory, TIMELINE).takeIf(File::isFile)?.useLines { lines ->
                        lines.count { it.startsWith("{\"phase\":\"AFTER\"") }
                    } ?: 0
                    val status = if (File(directory, CAPTURE).isFile && File(directory, TIMELINE).isFile)
                        "PROCESS_INTERRUPTED" else "INCOMPLETE_START"
                    writeEnd(directory, status, after)
                } catch (_: Exception) {
                    failures++
                }
            }
            return failures
        }

        private fun writeEnd(directory: File, status: String, after: Int, relatedAfterLimited: Boolean = false) {
            writeAtomic(File(directory, END),
                """{"schemaVersion":1,"captureStatus":"$status","afterRecords":$after,"relatedAfterLimited":$relatedAfterLimited,"businessRecoveryOutcome":"NOT_EVALUATED"}""")
        }

        private fun writeAtomic(file: File, text: String) {
            val temp = File(file.parentFile, "${file.name}.tmp")
            try {
                temp.writeText(text, Charsets.UTF_8)
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING)
            } finally {
                temp.delete()
            }
        }

        private fun appendLine(file: File, line: String) {
            RandomAccessFile(file, "rw").use { output ->
                val before = output.length()
                try {
                    output.seek(before)
                    output.write(line.toByteArray(Charsets.UTF_8))
                } catch (failure: Exception) {
                    runCatching { output.setLength(before) }
                    throw failure
                }
            }
        }
    }
}
