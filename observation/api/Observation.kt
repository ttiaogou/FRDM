package com.freedom.observation.api

import com.freedom.observation.event.ObservationCodec
import com.freedom.observation.event.ObservationEvent
import com.freedom.observation.event.ObservationException
import com.freedom.observation.event.ObservationFailureClass
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationNature
import com.freedom.observation.event.ObservationResult
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationMetric
import com.freedom.observation.logging.ObservationPipeline
import java.io.Closeable
import com.freedom.observation.event.ObservationCyclePhase
import java.io.File
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.google.gson.stream.JsonWriter
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.security.MessageDigest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.RejectedExecutionException
import com.freedom.observation.event.ObservationAttachment
import com.freedom.observation.event.AttachmentAvailability

enum class ObservationRejectReason {
    CLOSED,
    INVALID_INPUT,
    SENSITIVE_INPUT,
    QUEUE_FULL,
    INTERNAL_FAILURE,
    SUPERSEDED
}

sealed class ObservationSubmission {
    /** Receipt for the source fact's actual admission position. For a runtime handoff,
     * full validation also belongs to the existing association completion; a rejected
     * handoff is never a persisted event. No producer waits for that completion. */
    class Accepted internal constructor(
        val eventId: String,
        val sequence: Long,
        internal val association: CompletableFuture<Association>
    ) : ObservationSubmission()

    /** Separate internal completion; never a result required by a business producer. */
    internal data class Association(
        val incidentId: String? = null,
        val captureScene: Boolean = false,
        val rejection: ObservationRejectReason? = null
    )

    data class Rejected(
        val reason: ObservationRejectReason
    ) : ObservationSubmission()
}

internal data class ObservationStats(
    val accepted: Long,
    val processed: Long,
    val queueDepth: Int,
    val queueHighWater: Int,
    val queueDrops: Long,
    val invalidInputs: Long,
    val internalFailures: Long,
    val persistenceFailures: Long,
    val storageDrops: Long,
    val recentEvents: Int,
    val recentBytes: Int,
    val historyEvictions: Long = 0,
    val normalCycleRetired: Long = 0,
    val attachmentFailures: Long = 0,
    val sceneProcessingDrops: Long = 0,
    val nodeProcessingDrops: Long = 0,
    val normalLogRetired: Long = 0,
    val normalHistoryRetired: Long = 0,
    val normalNodeSuperseded: Long = 0,
    val incidentSceneRetired: Long = 0,
    val processSessionId: String? = null,
    val queuedAttachmentBytes: Long = 0,
    val eventQueueCapacity: Int = 0,
    val managedHeapUsedBytes: Long? = null,
    val managedHeapCommittedBytes: Long? = null,
    val managedHeapMaxBytes: Long? = null
)

internal enum class ObservationExitState { NORMAL, CRASH, UNKNOWN_EXIT, CORRUPT_TAIL, EMPTY, EVENT_FILE_MISSING, UNREADABLE }

internal data class ObservationRecovery(
    val sessionId: String,
    val state: ObservationExitState,
    val recoveredEvents: Int,
    val corruptLines: Int,
    val missingReason: String? = null,
    val interruptedIncidentIds: List<String> = emptyList(),
    val incidentIndexLimited: Boolean = false
)

enum class ObservationExportStatus { SUCCESS, CANCELLED, FAILED, BUSY }

data class ObservationExportResult(
    val status: ObservationExportStatus,
    val file: File? = null,
    val reason: String? = null,
    private val savedAction: (() -> Boolean)? = null
) {
    /** Call off the UI thread only after the destination ZIP is written and read-back verified. */
    fun confirmSaved(): Boolean = savedAction?.invoke() ?: false
}

class ObservationExportHandle internal constructor(
    private val cancelAction: () -> Unit
) : Closeable {
    override fun close() = cancelAction()
}

/** Detached diagnostic node facts, independent of runtime and platform producer types. */
data class ObservationFaultBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

data class ObservationFaultNode(
    val className: String?, val viewId: String?, val bounds: ObservationFaultBounds,
    val visibleToUser: Boolean, val clickable: Boolean, val children: List<ObservationFaultNode>,
    val truncated: Boolean, val editable: Boolean, val enabled: Boolean, val password: Boolean,
    val longClickable: Boolean, val scrollable: Boolean, val selected: Boolean,
    val canScrollForward: Boolean?, val canScrollBackward: Boolean?,
    val focusable: Boolean?, val hasClickAction: Boolean?,
    val text: String? = null, val contentDescription: String? = null,
    val originalChildCount: Int? = null,
    val indexInParent: Int? = null,
    val depth: Int? = null,
    val boundsInParent: ObservationFaultBounds? = null,
    val focused: Boolean? = null,
    val accessibilityFocused: Boolean? = null,
    val checkable: Boolean? = null,
    val checked: Boolean? = null,
    val contextClickable: Boolean? = null,
    val dismissable: Boolean? = null,
    val drawingOrder: Int? = null,
    val importantForAccessibility: Boolean? = null,
    val rowCount: Int? = null,
    val columnCount: Int? = null,
    val rowIndex: Int? = null,
    val columnIndex: Int? = null,
    val rowSpan: Int? = null,
    val columnSpan: Int? = null,
    val actionIds: List<Int> = emptyList(),
    val classNameRead: String? = null,
    val viewIdRead: String? = null,
    val textRead: String? = null,
    val contentDescriptionRead: String? = null,
    val childGaps: List<ChildGap> = emptyList()
) {
    data class ChildGap(val firstIndex: Int, val endIndexExclusive: Int, val reason: String)
}

class ObservationFaultImage(
    val bitmap: Bitmap, val bounds: ObservationFaultBounds, private val release: () -> Unit
) : Closeable {
    override fun close() = release()
}

data class ObservationFaultScene(
    val windowId: Int? = null, val windowBounds: ObservationFaultBounds? = null,
    val pageVersion: Long? = null, val nodes: (() -> ObservationFaultNode)? = null,
    val nodeReason: String? = null, val nodePartial: Boolean = false,
    val image: ObservationFaultImage? = null, val screenshotReason: String? = null,
    val screenshotStage: String? = null, val screenshotErrorCode: Int? = null,
    val captureStartedAtNanos: Long? = null, val capturedRevision: Long? = null,
    val finishedRevision: Long? = null,
    val screenshotWindowIsolated: Boolean? = null,
    val nodeCapturedElapsedMillis: Long? = null,
    val screenshotUptimeMillis: Long? = null,
    /** Separately dated snapshot already held at unknown-event delivery; never a screenshot mask. */
    val priorNodes: (() -> ObservationFaultNode)? = null,
    val nodeCapturedLive: Boolean = false,
    val nodeStage: String? = null
) {
    /** Select historical evidence for a screenshot using only the actual platform
     * proof and the producer's immutable prior snapshot. Never query a new tree
     * or use revision agreement as a capture or persistence gate. */
    fun withPriorSnapshot(
        sourceEventType: String?,
        priorWindowId: Int?,
        priorPageVersion: Long?,
        priorRevision: Long?,
        priorCapturedAtMillis: Long?,
        priorPartialReason: String?,
        prior: (() -> ObservationFaultNode)?,
        priorQueryStage: String? = null
    ): ObservationFaultScene {
        val exact = prior != null && pageVersion == priorPageVersion &&
            windowId == priorWindowId && capturedRevision == priorRevision &&
            finishedRevision == priorRevision
        return copy(
            nodes = prior.takeIf { exact },
            nodeReason = if (exact) priorPartialReason else "NO_EXACT_PRIOR_NODE",
            nodePartial = exact && priorPartialReason != null,
            nodeStage = priorQueryStage.takeIf { exact },
            nodeCapturedElapsedMillis = priorCapturedAtMillis.takeIf { exact },
            priorNodes = prior.takeIf { !exact && sourceEventType == "UNKNOWN_EVENT" }
        )
    }
}

/** The trigger carries its actual time and, when needed, the exact screenshot context.
 * Current nodes always use the installed independent reader. */
class ObservationFaultRequest(val occurredAtNanos: Long, val readScreenshot: (() -> ObservationFaultScene)? = null)

/** The only public event-write API. Submission never waits for persistence or a consumer. */
class Observation internal constructor(
    rootDirectory: File,
    clock: ObservationPipeline.Clock,
    queueCapacity: Int = 512,
    reservedCapacity: Int = 128,
    startWorker: Boolean = true
) : Closeable {
    private constructor(rootDirectory: File) : this(rootDirectory, ObservationPipeline.SystemClock, 512, 128, true)

    @Volatile private var sceneSource: ((com.freedom.observation.event.ObservationCorrelation, Long) -> ObservationFaultScene)? = null
    @Volatile private var nodeSceneSource: ((com.freedom.observation.event.ObservationCorrelation, Long) -> ObservationFaultScene)? = null
    private val pipeline = ObservationPipeline(rootDirectory, clock, queueCapacity, reservedCapacity, startWorker)

    /** Process composition only: independent read-only screenshot and current node sources. */
    @Synchronized fun installSceneSource(
        nodeReader: (com.freedom.observation.event.ObservationCorrelation, Long) -> ObservationFaultScene,
        reader: (com.freedom.observation.event.ObservationCorrelation, Long) -> ObservationFaultScene
    ) {
        check(sceneSource == null)
        nodeSceneSource = nodeReader
        sceneSource = reader
    }

    // One isolated capture worker. If occupied, reject immediately instead of
    // taking a later screenshot. The platform reader owns its callback timeout.
    private val sceneWorker = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
        SynchronousQueue(), { task -> Thread(task, "Freedom-Fault-Scene").apply { isDaemon = true } })
    private val faultNodeWorker = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
        SynchronousQueue(), { task -> Thread(task, "Freedom-Fault-Nodes").apply { isDaemon = true } })

    // Only detached evidence is queued here, never a capture request. Retain
    // the original one pending pre-capture allowance; reserve two additional
    // pending positions for the independently captured parts of a declared fault.
    private val evidenceAdmission = Any()
    private val evidenceWorker = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(3), { task -> Thread(task, "Freedom-Fault-Evidence").apply { isDaemon = true } })

    /** Source time is an immutable fact, not an instruction to capture.
     * An explicit source screenshot context, when present, retains its own original time.
     * runtimeHandoff selects the existing minimal handoff for the host's immutable, bounded fact projections.
     * It reserves the original queue/slot immediately; the original writer validates
     * the record and exact encoded size before publishing it. General submissions retain
     * the existing immediate validation and rejection contract. */
    fun submit(
        record: ObservationRecord,
        fault: ObservationFaultRequest? = null,
        nodes: (() -> ObservationFaultNode)? = null,
        occurredAtNanos: Long? = null,
        runtimeHandoff: Boolean = false,
        nonBlockingRuntimeAdmission: Boolean = false
    ): ObservationSubmission {
        if (record.eventType == "PAGE_SNAPSHOT" && nodes == null)
            return pipeline.rejectInvalid(record, nonBlockingRuntimeAdmission = nonBlockingRuntimeAdmission)
        if (nodes != null) {
            if (record.eventType != "PAGE_SNAPSHOT" || record.faultClass != null || fault != null ||
                record.attachments.isNotEmpty() || record.attachmentContents.isNotEmpty() ||
                record.cycle != null || record.incidentEndId != null || record.attributes["fault_boundary"] != null)
                return pipeline.rejectInvalid(record, nonBlockingRuntimeAdmission = nonBlockingRuntimeAdmission)
            return pipeline.submit(record, nodeEvidence = { sceneNodes(nodes()) }, runtimeHandoff = runtimeHandoff,
                nonBlockingRuntimeAdmission = nonBlockingRuntimeAdmission)
        }
        // A request or source time alone never declares an anomaly or a fault.
        val nature = record.nature
        if (nature == ObservationNature.NORMAL) return pipeline.submit(record, runtimeHandoff = runtimeHandoff,
            nonBlockingRuntimeAdmission = nonBlockingRuntimeAdmission)
        val correlation = record.correlation
        // Preserve the original source-specific capture scope. Management OCR, ordinary
        // input progress and unrelated runtime events do not acquire page authority.
        // The source-provided exact screenshot context always takes precedence.
        val request = fault ?: occurredAtNanos?.takeIf {
            when (record.component) {
                "input.execution" -> record.eventType == "INPUT_RESULT"
                "ocr.host" -> correlation.transactionId != null
                "runtime.foundation" -> nature == ObservationNature.ANOMALY &&
                    record.eventType in setOf("PAGE_ISSUE", "ACTION_RESULT") &&
                    (correlation.transactionId != null || correlation.taskId != null || correlation.pageIdentity != null)
                else -> false
            }
        }?.let { ObservationFaultRequest(it) }
        return if (request == null) pipeline.submit(record, runtimeHandoff = runtimeHandoff,
            nonBlockingRuntimeAdmission = nonBlockingRuntimeAdmission)
        else observeScene(record, request, runtimeHandoff, nonBlockingRuntimeAdmission)
    }

    private fun observeScene(original: ObservationRecord, request: ObservationFaultRequest,
                             runtimeHandoff: Boolean,
                             nonBlockingRuntimeAdmission: Boolean): ObservationSubmission {
        // Validate the trigger's own identity and explicit declaration, not its
        // unrelated log text, attachments, cycle metadata or archive admission.
        val trigger = ObservationRecord(original.level, original.component, original.eventType,
            original.result, correlation = original.correlation, faultClass = original.faultClass,
            nonFaultNature = original.nonFaultNature,
            attributes = if (original.eventType == "UNKNOWN_EVENT")
                mapOf("event_origin" to original.attributes["event_origin"].orEmpty()) else emptyMap(),
            nonSensitiveContentConfirmed = true)
        if (original.incident != null || original.incidentEndId != null ||
            ObservationCodec.validate(trigger, submitting = true) != null || sceneWorker.isShutdown)
            return pipeline.submit(original, runtimeHandoff = runtimeHandoff,
                nonBlockingRuntimeAdmission = nonBlockingRuntimeAdmission)

        val parent = CompletableFuture<ObservationSubmission>()
        // Start the existing bounded capture path before touching the event queue.
        // The actual parent/incident is used only after the scene read completes.
        val busy = captureScene(original, request, parent, prePreserved = original.nature != ObservationNature.FAULT)
        var result: ObservationSubmission = ObservationSubmission.Rejected(ObservationRejectReason.INTERNAL_FAILURE)
        try {
            val state = busy ?: "REQUESTED"
            val record = original.copy(attributes = original.attributes + ("scene_state" to state))
            result = pipeline.submit(record, captureRequested = true, runtimeHandoff = runtimeHandoff,
                nonBlockingRuntimeAdmission = nonBlockingRuntimeAdmission)
            return result
        } finally {
            parent.complete(result)
        }
    }

    private fun captureScene(original: ObservationRecord, request: ObservationFaultRequest,
                             parent: CompletableFuture<ObservationSubmission>, prePreserved: Boolean): String? {
        val correlation = original.correlation
        fun finish(scene: ObservationFaultScene?, missing: String,
                   startedAt: Long, readMillis: Long, part: String) {
            // The actual captured content, not an occurrence counter, determines
            // evidence value. The existing bounded store owns retention and deduplication.
            val contents = linkedMapOf<String, ByteArray>()
            val attachments = ArrayList<ObservationAttachment>()
            val attributes = mutableMapOf(
                "scene_state" to "FINISHED",
                (if (prePreserved) "trigger_elapsed_ms" else "fault_elapsed_ms") to "ms${request.occurredAtNanos / 1_000_000L}"
            )
            attributes["scene_part"] = part
            val unknownEvent = original.eventType == "UNKNOWN_EVENT"
            if (prePreserved) {
                attributes["capture_trigger"] = original.eventType
                attributes["capture_nature"] = original.nature.name
            }
            if (part == "NODES") {
                scene?.nodeCapturedElapsedMillis?.let {
                    attributes["node_capture_elapsed_ms"] = "ms$it"
                    attributes["node_origin"] = if (scene.nodeCapturedLive) "ACTIVE_CAPTURE" else "PRIOR_SNAPSHOT"
                }
                scene?.nodeStage?.let { attributes["node_stage"] = it }
            }
            scene?.screenshotUptimeMillis?.let { attributes["screenshot_uptime_ms"] = "ms$it" }
            fun add(id: String, name: String, media: String, bytes: ByteArray?, reason: String) {
                if (bytes != null && bytes.isNotEmpty() &&
                    contents.values.sumOf { it.size.toLong() } + bytes.size <= MAX_ATTACHMENT_BYTES
                ) {
                    contents[id] = bytes
                    attachments += ObservationAttachment(id, name, media, bytes.size.toLong(),
                        sceneDigest(bytes), AttachmentAvailability.AVAILABLE)
                } else attachments += ObservationAttachment(id, name, media, 0,
                    availability = AttachmentAvailability.NOT_AVAILABLE,
                    missingReason = if (bytes != null) "ATTACHMENT_BUDGET" else reason)
            }
            if (part == "NODES" && scene?.nodePartial == true)
                scene.nodeReason?.let { attributes["node_read"] = it }
            var encodingFailure = "NODE_ENCODING_FAILED"
            fun encodeNodes(read: () -> ObservationFaultNode): ByteArray? = try {
                sceneNodes(read())
            } catch (_: ObservationCodec.NodeAttachmentBudgetExceeded) {
                encodingFailure = "ATTACHMENT_BUDGET"
                null
            } catch (_: Exception) {
                encodingFailure = "NODE_ENCODING_FAILED"
                null
            }
            val image = scene?.image
            try {
                val nodes = scene?.nodes?.takeIf { part == "NODES" || image != null }
                    ?.let { runCatching { it() }.getOrNull() }
                if (part == "NODES") {
                    val nodeBytes = nodes?.let { node -> encodeNodes { node } }
                    add("node-tree", "node-tree.json", "application/json", nodeBytes,
                        if (scene?.nodes != null) encodingFailure else scene?.nodeReason ?: missing)
                }
                if (part == "SCREENSHOT" && unknownEvent && (scene?.priorNodes != null || scene?.nodes == null)) {
                    val prior = scene?.priorNodes
                    val priorBytes = prior?.let { encodeNodes(it) }
                    add("prior-node-tree", "prior-node-tree.json", "application/json", priorBytes,
                        if (prior != null) encodingFailure else "NO_PRIOR_SNAPSHOT")
                }
                if (part == "SCREENSHOT") {
                    val maskNodes = nodes?.takeIf {
                        image != null && scene?.windowBounds == image.bounds &&
                            scene.capturedRevision != null && scene.capturedRevision == scene.finishedRevision
                    }
                    val screenshot = image?.let { captured ->
                        runCatching { sceneScreenshot(captured, maskNodes) }.getOrNull()
                    }
                    add("screenshot", "screenshot.jpg", "image/jpeg", screenshot,
                        if (scene?.screenshotStage == "PLATFORM_UNSUPPORTED") "SCREENSHOT_UNSUPPORTED_API"
                        else scene?.screenshotReason ?: if (image != null) {
                            "PRIVACY_OR_ENCODING_UNAVAILABLE"
                        } else missing)
                    scene?.screenshotStage?.let { attributes["screenshot_stage"] = it }
                    scene?.screenshotErrorCode?.let { attributes["screenshot_error_code"] = it.toString() }
                    if (screenshot != null) {
                        attributes["screenshot_source"] = when (scene?.screenshotWindowIsolated) {
                            true -> "TARGET_WINDOW"
                            false -> "DISPLAY_REGION"
                            null -> "UNKNOWN"
                        }
                        // Only known sensitive regions can be masked, not unknown visible content.
                        attributes["screenshot_redacted"] = when {
                            maskNodes == null -> "UNREDACTED"
                            scene?.nodePartial == true -> "KNOWN_FIELDS_PARTIAL"
                            else -> "KNOWN_FIELDS"
                        }
                        attributes["screenshot_stage"] = if (attachments.last().availability == AttachmentAvailability.AVAILABLE)
                            "ENCODED" else "ATTACHMENT_BUDGET"
                    } else if (image != null) attributes["screenshot_stage"] = "PRIVACY_ENCODING"
                    else if (missing in setOf("EVIDENCE_PROCESSING_BUSY", "EVIDENCE_PROCESSING_CLOSED") &&
                        scene?.screenshotStage == null) attributes["screenshot_stage"] = "EVIDENCE_PROCESSING"
                }
            } finally {
                image?.close()
            }
            scene?.windowId?.let { attributes["captured_window"] = it.toString() }
            scene?.capturedRevision?.let { attributes["capture_start_revision"] = it.toString() }
            scene?.finishedRevision?.let { attributes["capture_end_revision"] = it.toString() }
            val delay = (((scene?.captureStartedAtNanos ?: startedAt) - request.occurredAtNanos) / 1_000_000L).coerceAtLeast(0)
            attributes["capture_delay_ms"] = delay.toString()
            attributes["capture_read_ms"] = readMillis.toString()
            attributes["scene_relation"] = when {
                scene?.windowId == null -> "NOT_CAPTURED"
                scene.pageVersion != null && "page-${scene.pageVersion}" == correlation.pageIdentity -> "SAME_OBSERVED_REVISION"
                original.nature == ObservationNature.UNKNOWN -> "CURRENT_TARGET_AFTER_UNKNOWN_EVENT"
                prePreserved -> "CURRENT_TARGET_AFTER_ANOMALY"
                else -> "CURRENT_TARGET_AFTER_FAULT"
            }
            val complete = (part == "SCREENSHOT" || scene?.nodePartial != true) &&
                attachments.all { it.availability == AttachmentAvailability.AVAILABLE }
            // Encoding and releasing the captured resources do not need the
            // incident result. Await the actual parent only at evidence admission.
            // A rejected parent remains independent evidence; never invent a link.
            val submission = parent.join()
            val receipt = submission as? ObservationSubmission.Accepted
            val association = receipt?.association?.join()
            val accepted = receipt?.takeIf { association?.rejection == null }
            if (accepted != null) {
                attributes[if (prePreserved) "trigger_seq" else "fault_seq"] = "seq${accepted.sequence}"
            } else {
                // A rejected event has no valid parent or incident ID. The scene
                // remains independent rolling evidence with the true rejection.
                attributes["trigger_rejection"] = ((submission as? ObservationSubmission.Rejected)?.reason
                    ?: requireNotNull(association?.rejection)).name
                attributes["trigger_type"] = original.eventType
            }
            if (accepted != null) association?.incidentId?.let { attributes["scene_incident_id"] = it }
            val saved = pipeline.submit(ObservationRecord(
                if (complete) ObservationLevel.INFO else ObservationLevel.WARN,
                original.component, if (prePreserved) "PAGE_PREPRESERVED_SCENE" else "PAGE_FAULT_SCENE",
                if (complete) ObservationResult.SUCCESS else ObservationResult.UNKNOWN,
                correlation = correlation.copy(parentEventId = accepted?.eventId,
                    pageIdentity = scene?.pageVersion?.let { "page-$it" },
                    windowIdentity = scene?.windowId?.let { "window-$it" }),
                attributes = attributes, attachments = attachments, attachmentContents = contents,
                metric = ObservationMetric("capture_read_duration", readMillis.toDouble(), "ms"),
                // Ordinary evidence has its own rolling part. It is promoted only
                // by a later, explicitly confirmed and attributable incident.
                cycle = if (prePreserved || accepted == null) null else original.cycle?.copy(phase = ObservationCyclePhase.STEP)
            ), authorizedFaultEvidence = true)
            // A full/closed/invalid event admission is a genuine loss, not a
            // successful capture. The original queue and loss checkpoint own it.
            if (saved is ObservationSubmission.Rejected &&
                missing !in setOf("EVIDENCE_PROCESSING_BUSY", "EVIDENCE_PROCESSING_CLOSED"))
                pipeline.recordSceneProcessingDrop()
        }

        fun dispatch(worker: ThreadPoolExecutor, part: String, read: () -> ObservationFaultScene?): Boolean {
            try {
                worker.execute {
                    val startedAt = System.nanoTime()
                    var missing = "CAPTURE_FAILED"
                    val scene = try {
                        read() ?: ObservationFaultScene(nodeReason = "SOURCE_UNAVAILABLE", screenshotReason = "SOURCE_UNAVAILABLE")
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        missing = "CAPTURE_CANCELLED"
                        null
                    } catch (_: Exception) {
                        null
                    }
                    val readMillis = ((System.nanoTime() - startedAt) / 1_000_000L).coerceAtLeast(0)
                    // Missing evidence needs no encoding slot. Report it on this
                    // capture worker, never on the producer that completes parent.
                    if (scene?.image == null && (if (part == "NODES") scene?.nodes == null
                            else original.eventType != "UNKNOWN_EVENT" || scene?.priorNodes == null)) {
                        try {
                            finish(scene, missing, startedAt, readMillis, part)
                        } catch (_: Exception) {
                            pipeline.recordSceneProcessingDrop()
                        }
                        return@execute
                    }
                    try {
                        synchronized(evidenceAdmission) {
                            // Reserve capacity for confirmed faults without waiting
                            // or letting preliminary captures fill the entire queue.
                            if (prePreserved && evidenceWorker.queue.isNotEmpty())
                                throw RejectedExecutionException("pre-capture allowance")
                            evidenceWorker.execute {
                                // Encode the detached evidence before resolving its original parent.
                                try {
                                    finish(scene, missing, startedAt, readMillis, part)
                                } catch (_: Exception) {
                                    pipeline.recordSceneProcessingDrop()
                                }
                            }
                        }
                    } catch (_: RejectedExecutionException) {
                        try {
                            scene?.image?.close()
                        } finally {
                            pipeline.recordSceneProcessingDrop()
                        }
                        // Keep actual read identity and time, but release the detached
                        // payload. Do not replace an existing platform failure reason.
                        val reason = if (evidenceWorker.isShutdown) "EVIDENCE_PROCESSING_CLOSED"
                            else "EVIDENCE_PROCESSING_BUSY"
                        val unavailable = scene?.copy(
                            nodes = null, image = null, priorNodes = null,
                            nodeReason = if (scene.nodes != null) reason else scene.nodeReason,
                            nodeStage = if (scene.nodes != null) "EVIDENCE_PROCESSING" else scene.nodeStage,
                            screenshotReason = if (scene.image != null) reason else scene.screenshotReason,
                            screenshotStage = if (scene.image != null) "EVIDENCE_PROCESSING" else scene.screenshotStage
                        )
                        // Only this capture worker resolves the actual parent for
                        // missing-scene admission; never the event producer.
                        finish(unavailable, reason, startedAt, readMillis, part)
                    }
                }
                return true
            } catch (_: RejectedExecutionException) {
                return false
            }
        }

        val imageReader = sceneSource
        val nodeReader = nodeSceneSource
        val screenshot = dispatch(sceneWorker, "SCREENSHOT") {
            request.readScreenshot?.invoke() ?: imageReader?.invoke(correlation, request.occurredAtNanos)
        }
        val nodes = dispatch(faultNodeWorker, "NODES") { nodeReader?.invoke(correlation, request.occurredAtNanos) }
        // A busy lane did not read anything. Its missing reason belongs to the
        // trigger itself, not a second fabricated capture event or queue entry.
        return when {
            !screenshot && !nodes -> "CAPTURE_BUSY_BOTH"
            !screenshot -> "CAPTURE_BUSY_SCREENSHOT"
            !nodes -> "CAPTURE_BUSY_NODES"
            else -> null
        }
    }

    private fun sceneDigest(bytes: ByteArray) =
        MessageDigest
            .getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /** Preserve diagnostic attributes and hierarchy; never persist editable/password
     * values or explicit credential/contact identifiers in the diagnostic attachment. */
    internal fun sceneNodes(root: ObservationFaultNode): ByteArray {
        val output = ObservationCodec.NodeAttachmentBuffer()
        val classCode = Regex("[A-Za-z_][A-Za-z0-9_.]{0,127}")
        val resourceCode = Regex("[A-Za-z_][A-Za-z0-9_.]{0,127}:id/[A-Za-z0-9_]{1,96}")
        val fieldReadCodes = setOf("COMPLETE", "TRUNCATED", "NOT_REQUESTED", "SUPPRESSED", "UNKNOWN")
        val reasonCode = Regex("[A-Z][A-Z0-9_]{0,47}")
        JsonWriter(OutputStreamWriter(output, Charsets.UTF_8)).use { writer ->
            fun node(n: ObservationFaultNode, sensitiveParent: Boolean = false) {
                val sensitive = sensitiveParent || n.editable || n.password
                writer.beginObject()
                writer.name("class").value(n.className?.takeIf(classCode::matches))
                writer.name("viewId").value(n.viewId?.takeIf(resourceCode::matches))
                writer.name("text").value(if (sensitive) null else ObservationCodec.diagnosticNodeText(n.text))
                writer.name("contentDescription").value(if (sensitive) null else ObservationCodec.diagnosticNodeText(n.contentDescription))
                writer
                    .name("bounds")
                    .beginArray()
                    .value(n.bounds.left.toLong())
                    .value(n.bounds.top.toLong())
                    .value(n.bounds.right.toLong())
                    .value(n.bounds.bottom.toLong())
                    .endArray()
                writer.name("visible").value(n.visibleToUser)
                writer.name("clickable").value(n.clickable)
                writer.name("editable").value(n.editable)
                writer.name("enabled").value(n.enabled)
                writer.name("password").value(n.password)
                writer.name("scrollable").value(n.scrollable)
                writer.name("longClickable").value(n.longClickable)
                writer.name("focusable")
                n.focusable?.let { writer.value(it) } ?: writer.nullValue()
                writer.name("hasClickAction")
                n.hasClickAction?.let { writer.value(it) } ?: writer.nullValue()
                writer.name("canScrollForward")
                n.canScrollForward?.let { writer.value(it) } ?: writer.nullValue()
                writer.name("canScrollBackward")
                n.canScrollBackward?.let { writer.value(it) } ?: writer.nullValue()
                writer.name("selected").value(n.selected)
                writer.name("truncated").value(n.truncated)
                writer.name("classNameRead").value(n.classNameRead?.takeIf { it in fieldReadCodes })
                writer.name("viewIdRead").value(n.viewIdRead?.takeIf { it in fieldReadCodes })
                writer.name("textRead").value(n.textRead?.takeIf { it in fieldReadCodes })
                writer.name("contentDescriptionRead").value(n.contentDescriptionRead?.takeIf { it in fieldReadCodes })
                if (n.childGaps.isNotEmpty()) {
                    writer.name("childGaps").beginArray()
                    n.childGaps.forEach { gap ->
                        writer.beginObject()
                        writer.name("firstIndex").value(gap.firstIndex.toLong())
                        writer.name("endIndexExclusive").value(gap.endIndexExclusive.toLong())
                        writer.name("reason").value(gap.reason.takeIf(reasonCode::matches))
                        writer.endObject()
                    }
                    writer.endArray()
                }
                writer.name("originalChildCount")
                n.originalChildCount?.let { writer.value(it.toLong()) } ?: writer.nullValue()
                writer.name("indexInParent")
                n.indexInParent?.let { writer.value(it.toLong()) } ?: writer.nullValue()
                writer.name("depth")
                n.depth?.let { writer.value(it.toLong()) } ?: writer.nullValue()
                writer.name("boundsInParent")
                n.boundsInParent?.let { b ->
                    writer.beginArray().value(b.left.toLong()).value(b.top.toLong())
                        .value(b.right.toLong()).value(b.bottom.toLong()).endArray()
                } ?: writer.nullValue()
                writer.name("focused")
                n.focused?.let { writer.value(it) } ?: writer.nullValue()
                writer.name("accessibilityFocused")
                n.accessibilityFocused?.let { writer.value(it) } ?: writer.nullValue()
                writer.name("checkable")
                n.checkable?.let { writer.value(it) } ?: writer.nullValue()
                writer.name("checked")
                n.checked?.let { writer.value(it) } ?: writer.nullValue()
                writer.name("contextClickable")
                n.contextClickable?.let { writer.value(it) } ?: writer.nullValue()
                writer.name("dismissable")
                n.dismissable?.let { writer.value(it) } ?: writer.nullValue()
                writer.name("drawingOrder")
                n.drawingOrder?.let { writer.value(it.toLong()) } ?: writer.nullValue()
                writer.name("importantForAccessibility")
                n.importantForAccessibility?.let { writer.value(it) } ?: writer.nullValue()
                writer.name("rowCount")
                n.rowCount?.let { writer.value(it.toLong()) } ?: writer.nullValue()
                writer.name("columnCount")
                n.columnCount?.let { writer.value(it.toLong()) } ?: writer.nullValue()
                writer.name("rowIndex")
                n.rowIndex?.let { writer.value(it.toLong()) } ?: writer.nullValue()
                writer.name("columnIndex")
                n.columnIndex?.let { writer.value(it.toLong()) } ?: writer.nullValue()
                writer.name("rowSpan")
                n.rowSpan?.let { writer.value(it.toLong()) } ?: writer.nullValue()
                writer.name("columnSpan")
                n.columnSpan?.let { writer.value(it.toLong()) } ?: writer.nullValue()
                writer.name("actionIds").beginArray()
                n.actionIds.forEach { writer.value(it.toLong()) }
                writer.endArray()
                writer.name("children").beginArray()
                n.children.forEach { node(it, sensitive) }
                writer.endArray().endObject()
            }
            node(root)
        }
        return output.toByteArray()
    }

    /** Encode actual captured-region pixels independently of tree availability. Mask known
     * editable/password regions only when the tree and frame share the proven revision. */
    private fun sceneScreenshot(image: ObservationFaultImage, root: ObservationFaultNode?): ByteArray? {
        val raw = image.bitmap
        val bounds = image.bounds
        val width = bounds.right - bounds.left
        val height = bounds.bottom - bounds.top
        if (width <= 0 || height <= 0) return null
        val scale = minOf(1.0, 1024.0 / maxOf(raw.width, raw.height))
        val scaled = Bitmap.createScaledBitmap(raw, maxOf(1, (raw.width * scale).toInt()),
            maxOf(1, (raw.height * scale).toInt()), true)
        val frame = try {
            scaled.copy(Bitmap.Config.ARGB_8888, true)
        } finally {
            if (scaled !== raw) scaled.recycle()
        } ?: return null
        try {
            if (root != null) {
                val canvas = Canvas(frame)
                val paint = Paint().apply { color = Color.BLACK; isAntiAlias = false }
                val sx = frame.width.toFloat() / width
                val sy = frame.height.toFloat() / height
                fun redact(node: ObservationFaultNode) {
                    if (!node.visibleToUser) return
                    if (node.editable || node.password ||
                        ObservationCodec.diagnosticNodeText(node.text) != node.text ||
                        ObservationCodec.diagnosticNodeText(node.contentDescription) != node.contentDescription) {
                        val b = node.bounds
                        canvas.drawRect((b.left - bounds.left) * sx, (b.top - bounds.top) * sy,
                            (b.right - bounds.left) * sx, (b.bottom - bounds.top) * sy, paint)
                    } else node.children.forEach(::redact)
                }
                redact(root)
            }
            val output = ByteArrayOutputStream()
            if (!frame.compress(Bitmap.CompressFormat.JPEG, 80, output)) return null
            return output.toByteArray().takeIf { it.size <= 1536 * 1024 }
        } finally {
            frame.recycle()
        }
    }

    internal fun recent(
        afterSequence: Long = 0L,
        limit: Int = 256
    ): List<ObservationEvent> = pipeline.recent(afterSequence, limit)

    internal fun stats(): ObservationStats = pipeline.stats()

    internal fun recoveryReport(): List<ObservationRecovery> = pipeline.recoveryReport()

    /** Creates one verified archive asynchronously in app-private storage for a user-directed SAF save. */
    fun export(callback: (ObservationExportResult) -> Unit): ObservationExportHandle = pipeline.export(callback)

    /** Requests shutdown; the writer drains and releases its own resources off the caller thread. */
    override fun close() {
        pipeline.close()
        sceneSource = null
        nodeSceneSource = null
        sceneWorker.shutdown()
        faultNodeWorker.shutdown()
        evidenceWorker.shutdown()
    }

    internal fun awaitTermination(timeoutMillis: Long = 5_000): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis.coerceIn(1L, 5_000L))
        fun remaining() = (deadline - System.nanoTime()).coerceAtLeast(0L)
        return try {
            sceneWorker.awaitTermination(remaining(), TimeUnit.NANOSECONDS) &&
                faultNodeWorker.awaitTermination(remaining(), TimeUnit.NANOSECONDS) &&
                evidenceWorker.awaitTermination(remaining(), TimeUnit.NANOSECONDS) &&
                pipeline.awaitTermination(TimeUnit.NANOSECONDS.toMillis(remaining()))
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }

    internal fun recordUncaught(error: Throwable) {
        try {
            submit(
                ObservationRecord(
                    ObservationLevel.FATAL, "app.uncaught", "thread.uncaught",
                    ObservationResult.FAILURE, reason = "UNCAUGHT_EXCEPTION", message = "Uncaught exception captured",
                    exception = ObservationException.capture(error, "uncaught", uncaught = true),
                    attributes = mapOf("prior_context" to "PROCESS_HISTORY"),
                    faultClass = ObservationFailureClass.CRASH, nonSensitiveContentConfirmed = true
                )
            )
        } finally {
            sceneWorker.shutdown()
            faultNodeWorker.shutdown()
            evidenceWorker.shutdown()
            // A short portion of the existing fatal-path budget is available to
            // already detached evidence. Never wait for a new platform read.
            try {
                evidenceWorker.awaitTermination(50, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } finally {
                pipeline.closeAfterCrash()
            }
        }
    }

    companion object {
        const val SCHEMA_VERSION = ObservationCodec.SCHEMA_VERSION

        /** Name the user-facing export using the local time at export initiation. */
        fun exportFileName(wallTimeMillis: Long): String = "freedom-observation_" +
            java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.ROOT).format(java.util.Date(wallTimeMillis)) + ".zip"
        /** Maximum combined attachment bytes per event, also used by the producer and reader. */
        const val MAX_ATTACHMENT_BYTES = 6L * 1024 * 1024
        internal const val MAX_NODE_ATTACHMENT_BYTES = 4 * 1024 * 1024
        private var processObservation: Observation? = null

        /** One observation session per Android process, never owned by an Activity. */
        @Synchronized fun forProcess(rootDirectory: File): Observation? {
            processObservation?.let { return it }
            val observation = try {
                Observation(rootDirectory)
            } catch (_: Exception) {
                return null
            }
            processObservation = observation
            try {
                val previous = Thread.getDefaultUncaughtExceptionHandler()
                if (previous != null) Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                    try {
                        observation.recordUncaught(error)
                        // Best effort only on the fatal path, never on ordinary lifecycle callbacks.
                        observation.awaitTermination(150)
                    } catch (_: Throwable) {
                        // The original crash handler must still receive the original error.
                    } finally {
                        previous.uncaughtException(thread, error)
                    }
                }
            } catch (_: Exception) {
                /* Handler installation is optional; ordinary events remain usable. */
            }
            return observation
        }
    }
}
