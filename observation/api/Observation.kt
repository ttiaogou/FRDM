package com.freedom.observation.api

import com.freedom.observation.event.ObservationCodec
import com.freedom.observation.event.ObservationEvent
import com.freedom.observation.event.ObservationException
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationResult
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.logging.ObservationPipeline
import java.io.Closeable
import com.freedom.observation.event.ObservationCyclePhase
import java.io.File
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.JsonWriter
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.security.MessageDigest
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.RejectedExecutionException
import com.freedom.observation.event.ObservationAttachment
import com.freedom.observation.event.AttachmentAvailability
import com.freedom.observation.event.ObservationFailureClass

enum class ObservationRejectReason {
    CLOSED,
    INVALID_INPUT,
    SENSITIVE_INPUT,
    QUEUE_FULL,
    INTERNAL_FAILURE
}

sealed class ObservationSubmission {
    data class Accepted(
        val eventId: String,
        val sequence: Long,
        val incidentId: String? = null,
        val captureScene: Boolean = false
    ) : ObservationSubmission()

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
    val attachmentFailures: Long = 0
)

internal enum class ObservationExitState { NORMAL, CRASH, UNKNOWN_EXIT, CORRUPT_TAIL, EMPTY, EVENT_FILE_MISSING, UNREADABLE }

internal data class ObservationRecovery(
    val sessionId: String,
    val state: ObservationExitState,
    val recoveredEvents: Int,
    val corruptLines: Int,
    val missingReason: String? = null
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

/** Detached, text-free layout facts, independent of runtime and platform producer types. */
data class ObservationFaultBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

data class ObservationFaultNode(
    val className: String?, val viewId: String?, val bounds: ObservationFaultBounds,
    val visibleToUser: Boolean, val clickable: Boolean, val children: List<ObservationFaultNode>,
    val truncated: Boolean, val editable: Boolean, val enabled: Boolean, val password: Boolean,
    val longClickable: Boolean, val scrollable: Boolean, val selected: Boolean,
    val canScrollForward: Boolean?, val canScrollBackward: Boolean?,
    val focusable: Boolean?, val hasClickAction: Boolean?
)

class ObservationFaultImage(
    val bitmap: Bitmap, val bounds: ObservationFaultBounds, private val release: () -> Unit
) : Closeable {
    override fun close() = release()
}

data class ObservationFaultScene(
    val windowId: Int? = null, val windowBounds: ObservationFaultBounds? = null,
    val pageVersion: Long? = null, val nodes: ObservationFaultNode? = null,
    val nodeReason: String? = null, val nodePartial: Boolean = false,
    val image: ObservationFaultImage? = null, val screenshotReason: String? = null,
    val screenshotStage: String? = null, val screenshotErrorCode: Int? = null
)

class ObservationFaultRequest(val occurredAtNanos: Long, val read: () -> ObservationFaultScene)

/** The only public event-write API. Submission never waits for persistence or a consumer. */
class Observation internal constructor(
    rootDirectory: File,
    clock: ObservationPipeline.Clock,
    queueCapacity: Int = 512,
    reservedCapacity: Int = 128,
    startWorker: Boolean = true
) : Closeable {
    private constructor(rootDirectory: File) : this(rootDirectory, ObservationPipeline.SystemClock, 512, 128, true)

    private val pipeline = ObservationPipeline(rootDirectory, clock, queueCapacity, reservedCapacity, startWorker)

    // Capture does not occupy the persistence or business threads. No unbounded screenshot queue.
    private val sceneWorker = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(1), { task -> Thread(task, "Freedom-Fault-Scene").apply { isDaemon = true } })
    private data class AdmissionEvidence(val key: String, val since: Long, val last: Long)
    private val admissionLock = Any()
    private var admissionEvidence: AdmissionEvidence? = null

    fun submit(record: ObservationRecord, fault: ObservationFaultRequest? = null): ObservationSubmission {
        if (record.component == "runtime.foundation" &&
            (record.eventType in setOf("STARTED", "STOPPED", "OWNERSHIP_RELEASED") ||
                record.eventType == "ADMISSION" && record.result == ObservationResult.SUCCESS)
        ) synchronized(admissionLock) { admissionEvidence = null }
        if (fault == null || record.result !in setOf(ObservationResult.FAILURE, ObservationResult.UNKNOWN) ||
            record.eventType !in setOf("PAGE_UNAVAILABLE", "PAGE_FAULT", "ADMISSION", "ACTION_GUARD_DENIED",
                "ACTION_RESULT", "ACTION_SUBMISSION")
        ) return pipeline.submit(record)
        val original = if (record.eventType == "ADMISSION" && record.result == ObservationResult.UNKNOWN) {
            // A transient mismatch is recorded as a fact. Persistence of that mismatch is
            // judged only by the observer, not by the business admission or retry schedule.
            val key = listOf(record.correlation.generation, record.correlation.windowIdentity,
                record.attributes["connection_generation"], record.attributes["configuration_generation"],
                record.reason).joinToString("|")
            val persistent = synchronized(admissionLock) {
                val now = fault.occurredAtNanos
                val previous = admissionEvidence
                val since = if (previous == null || previous.key != key || now < previous.last ||
                    now - previous.last > 35_000_000_000L) now else previous.since
                admissionEvidence = AdmissionEvidence(key, since, now)
                now - since >= 2_000_000_000L
            }
            if (!persistent) return pipeline.submit(record)
            record.copy(result = ObservationResult.FAILURE)
        } else record
        return observePageFault(original, fault)
    }

    private fun observePageFault(original: ObservationRecord, request: ObservationFaultRequest): ObservationSubmission {
        val key = sceneDigest(listOf(original.correlation.generation, original.correlation.taskId,
            original.correlation.transactionId, original.eventType, original.reason,
            original.correlation.windowIdentity, original.attributes["connection_generation"],
            original.attributes["configuration_generation"], original.attributes["window_revision"]
        ).joinToString("|").toByteArray(Charsets.UTF_8))
        val correlation = original.correlation.copy(requestId = key)
        val fault = original.copy(
            correlation = correlation,
            attributes = original.attributes + ("scene_state" to "REQUESTED"),
            exception = ObservationException("runtime.page_fault", original.reason ?: original.eventType,
                ObservationFailureClass.UNKNOWN, original.eventType)
        )
        val result = pipeline.submit(fault)
        val accepted = result as? ObservationSubmission.Accepted ?: return result
        if (!accepted.captureScene) return result

        fun finish(scene: ObservationFaultScene?, missing: String) {
            val contents = linkedMapOf<String, ByteArray>()
            val attachments = ArrayList<ObservationAttachment>()
            val attributes = mutableMapOf("scene_state" to "FINISHED")
            accepted.incidentId?.let { attributes["scene_incident_id"] = it }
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
            val nodes = scene?.nodes
            if (scene?.nodePartial == true) scene.nodeReason?.let { attributes["node_read"] = it }
            val image = scene?.image
            try {
                val nodeBytes = nodes?.let { runCatching { sceneNodes(it) }.getOrNull() }
                add("node-tree", "node-tree.json", "application/json", nodeBytes,
                    if (nodes != null) "NODE_ENCODING_FAILED" else scene?.nodeReason ?: missing)
                val screenshot = if (image != null && nodes != null && scene != null &&
                    !scene.nodePartial && scene.windowBounds == image.bounds
                ) runCatching { sceneScreenshot(image, nodes) }.getOrNull() else null
                add("screenshot", "screenshot.jpg", "image/jpeg", screenshot,
                    if (scene?.screenshotStage == "PLATFORM_UNSUPPORTED") "SCREENSHOT_UNSUPPORTED_API"
                    else scene?.screenshotReason ?: if (image != null) "PRIVACY_OR_ENCODING_UNAVAILABLE" else missing)
                scene?.screenshotStage?.let { attributes["screenshot_stage"] = it }
                scene?.screenshotErrorCode?.let { attributes["screenshot_error_code"] = it.toString() }
                if (screenshot != null) {
                    attributes["screenshot_redacted"] = "true"
                    attributes["screenshot_stage"] = if (attachments.last().availability == AttachmentAvailability.AVAILABLE)
                        "ENCODED" else "ATTACHMENT_BUDGET"
                } else if (image != null) attributes["screenshot_stage"] = "PRIVACY_ENCODING"
            } finally {
                image?.close()
            }
            scene?.windowId?.let { attributes["captured_window"] = it.toString() }
            original.attributes["window_revision"]?.let { attributes["scene_window_revision"] = it }
            original.attributes["connection_generation"]?.let { attributes["scene_connection_generation"] = it }
            original.attributes["configuration_generation"]?.let { attributes["scene_configuration_generation"] = it }
            val complete = attachments.all { it.availability == AttachmentAvailability.AVAILABLE }
            pipeline.submit(ObservationRecord(
                if (complete) ObservationLevel.INFO else ObservationLevel.WARN,
                original.component, "PAGE_FAULT_SCENE",
                if (complete) ObservationResult.SUCCESS else ObservationResult.UNKNOWN,
                correlation = correlation.copy(parentEventId = accepted.eventId,
                    pageIdentity = scene?.pageVersion?.let { "page-$it" },
                    windowIdentity = scene?.windowId?.let { "window-$it" }),
                attributes = attributes, attachments = attachments, attachmentContents = contents,
                nonSensitiveContentConfirmed = true, cycle = original.cycle?.copy(phase = ObservationCyclePhase.STEP)
            ))
        }

        try {
            sceneWorker.execute {
                var scene: ObservationFaultScene? = null
                try {
                    // This bounds the age when a read starts, not a verified frame's completion time.
                    // Retry contention in the observer, not in the runtime or business scheduler.
                    val deadline = request.occurredAtNanos + 5_000_000_000L
                    while (System.nanoTime() - deadline <= 0L) {
                        val next = request.read()
                        if (scene?.nodes == null || next.nodes != null || next.image != null) {
                            scene?.image?.close()
                            scene = next
                        } else {
                            next.image?.close()
                            scene = scene?.copy(screenshotReason = next.screenshotReason,
                                screenshotStage = next.screenshotStage, screenshotErrorCode = next.screenshotErrorCode)
                        }
                        val busy = next.nodeReason == "BUSY" || next.screenshotReason == "BUSY"
                        if (!busy || next.image != null) break
                        Thread.sleep(50)
                    }
                    val captured = scene
                    scene = null
                    finish(captured, if (captured == null) "CAPTURE_EXPIRED" else "CAPTURE_FAILED")
                } catch (_: InterruptedException) {
                    scene?.image?.close()
                    Thread.currentThread().interrupt()
                    runCatching { finish(null, "CAPTURE_CANCELLED") }
                } catch (_: Throwable) {
                    scene?.image?.close()
                    runCatching { finish(null, "CAPTURE_FAILED") }
                }
            }
        } catch (_: RejectedExecutionException) {
            finish(null, "CAPTURE_BUSY")
        }
        return result
    }

    private fun sceneDigest(bytes: ByteArray) =
        MessageDigest
            .getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /** No text, contentDescription, editable values or password values enter the attachment. */
    private fun sceneNodes(root: ObservationFaultNode): ByteArray {
        val output = ByteArrayOutputStream()
        val classCode = Regex("[A-Za-z_][A-Za-z0-9_.]{0,127}")
        val resourceCode = Regex("[A-Za-z_][A-Za-z0-9_.]{0,127}:id/[A-Za-z0-9_]{1,96}")
        JsonWriter(OutputStreamWriter(output, Charsets.UTF_8)).use { writer ->
            fun node(n: ObservationFaultNode) {
                writer.beginObject()
                writer.name("class").value(n.className?.takeIf(classCode::matches))
                writer.name("viewId").value(n.viewId?.takeIf(resourceCode::matches))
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
                writer.name("children").beginArray()
                n.children.forEach(::node)
                writer.endArray().endObject()
            }
            node(root)
        }
        return output.toByteArray().also { require(it.size <= 4 * 1024 * 1024) }
    }

    /** Actual window pixels, with content-bearing/unknown node rectangles masked before persistence.
     * A complete tree is mandatory. This is layout evidence, not a copy of private messages. */
    private fun sceneScreenshot(
        image: ObservationFaultImage,
        root: ObservationFaultNode
    ): ByteArray? {
        val bounds = image.bounds
        val width = bounds.right - bounds.left
        val height = bounds.bottom - bounds.top
        if (width <= 0 || height <= 0 || root.truncated) return null
        val raw = image.bitmap
        val scale = minOf(1.0, 1024.0 / maxOf(raw.width, raw.height))
        val scaled = Bitmap.createScaledBitmap(
            raw, maxOf(1, (raw.width * scale).toInt()),
            maxOf(1, (raw.height * scale).toInt()), true
        )
        val redacted = try {
            scaled.copy(Bitmap.Config.ARGB_8888, true)
        } finally {
            if (scaled !== raw) scaled.recycle()
        }
            ?: return null
        try {
            val canvas = Canvas(redacted)
            val paint = Paint().apply {
                color = Color.BLACK;
                isAntiAlias = false
            }
            val sx = redacted.width.toFloat() / width
            val sy = redacted.height.toFloat() / height
            // Only known platform containers may expose their layout background; every leaf, custom
            // renderer and editable/password container is covered, even if text was not read.
            val containers = setOf(
                "android.widget.FrameLayout", "android.widget.LinearLayout",
                "android.widget.RelativeLayout", "android.widget.ScrollView", "android.widget.HorizontalScrollView"
            )

            fun redact(node: ObservationFaultNode) {
                if (node.truncated) error("partial privacy scope")
                if (!node.visibleToUser) return
                if (node.editable || node.password || node.children.isEmpty() || node.className !in containers) {
                    val b = node.bounds
                    if (b.left >= b.right || b.top >= b.bottom) error("unknown privacy bounds")
                    canvas.drawRect(
                        (b.left - bounds.left) * sx - 2, (b.top - bounds.top) * sy - 2,
                        (b.right - bounds.left) * sx + 2, (b.bottom - bounds.top) * sy + 2, paint
                    )
                } else node.children.forEach(::redact)
            }
            // Never expose unknown-root pixels. For a smaller verified container, mask all
            // pixels outside its bounds before applying the original content redaction.
            if (root.className !in containers || root.children.isEmpty() ||
                root.editable || root.password || !root.visibleToUser
            ) return null
            val left = ((root.bounds.left - bounds.left) * sx).coerceIn(0f, redacted.width.toFloat())
            val top = ((root.bounds.top - bounds.top) * sy).coerceIn(0f, redacted.height.toFloat())
            val right = ((root.bounds.right - bounds.left) * sx).coerceIn(0f, redacted.width.toFloat())
            val bottom = ((root.bounds.bottom - bounds.top) * sy).coerceIn(0f, redacted.height.toFloat())
            if (left >= right || top >= bottom) return null
            val w = redacted.width.toFloat()
            val h = redacted.height.toFloat()
            canvas.drawRect(0f, 0f, w, (top + 2).coerceAtMost(h), paint)
            canvas.drawRect(0f, (bottom - 2).coerceAtLeast(0f), w, h, paint)
            canvas.drawRect(0f, top, (left + 2).coerceAtMost(w), bottom, paint)
            canvas.drawRect((right - 2).coerceAtLeast(0f), top, w, bottom, paint)
            redact(root)
            val output = ByteArrayOutputStream()
            if (!redacted.compress(Bitmap.CompressFormat.JPEG, 80, output)) return null
            return output.toByteArray().takeIf { it.size <= 1536 * 1024 }
        } finally {
            redacted.recycle()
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
        sceneWorker.shutdown()
        pipeline.close()
    }

    internal fun awaitTermination(timeoutMillis: Long = 5_000): Boolean = pipeline.awaitTermination(timeoutMillis)

    internal fun recordUncaught(error: Throwable) {
        try {
            submit(
                ObservationRecord(
                    ObservationLevel.FATAL, "app.uncaught", "thread.uncaught",
                    ObservationResult.FAILURE, reason = "UNCAUGHT_EXCEPTION", message = "Uncaught exception captured",
                    exception = ObservationException.capture(error, "uncaught", uncaught = true), nonSensitiveContentConfirmed = true
                )
            )
        } finally {
            pipeline.closeAfterCrash()
        }
    }

    companion object {
        const val SCHEMA_VERSION = ObservationCodec.SCHEMA_VERSION

        /** Name the user-facing export using the local time at export initiation. */
        fun exportFileName(wallTimeMillis: Long): String = "freedom-observation_" +
            java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.ROOT).format(java.util.Date(wallTimeMillis)) + ".zip"
        /** Maximum combined attachment bytes per event, also used by the producer and reader. */
        const val MAX_ATTACHMENT_BYTES = 6L * 1024 * 1024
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
                        observation.awaitTermination(200)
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
