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
import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.Executor
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeoutException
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
    /** Actual admission, not a disk persistence receipt. */
    class Accepted internal constructor(val eventId: String, val sequence: Long) : ObservationSubmission()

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
    val normalLogRetired: Long = 0,
    val normalHistoryRetired: Long = 0,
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
    val bitmap: Bitmap, private val release: () -> Unit
) : Closeable {
    override fun close() = release()
}

private data class ObservationFaultScene(
    val windowId: Int? = null,
    val nodes: ObservationFaultNode? = null,
    val nodeCapturedElapsedMillis: Long? = null,
    val image: ObservationFaultImage? = null,
    val screenshotWindowIsolated: Boolean? = null,
    val screenshotUptimeMillis: Long? = null,
    val missingReason: String? = null,
    val screenshotErrorCode: Int? = null
)

/** The only public event-write API. Submission never waits for persistence or a consumer. */
class Observation internal constructor(
    rootDirectory: File,
    clock: ObservationPipeline.Clock,
    queueCapacity: Int = 512,
    reservedCapacity: Int = 128,
    startWorker: Boolean = true
) : Closeable {
    private constructor(rootDirectory: File) : this(rootDirectory, ObservationPipeline.SystemClock, 512, 128, true)

    @Volatile private var nativeService: AccessibilityService? = null
    private val pipeline = ObservationPipeline(rootDirectory, clock, queueCapacity, reservedCapacity, startWorker)

    /** Composition only: pass the actual connected native service. */
    fun bindNativeService(service: AccessibilityService?) {
        nativeService = service
    }

    private val sceneWorker = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
        SynchronousQueue(), { task -> Thread(task, "Freedom-Fault-Scene").apply { isDaemon = true } })
    private val faultNodeWorker = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
        SynchronousQueue(), { task -> Thread(task, "Freedom-Fault-Nodes").apply { isDaemon = true } })
    // Only detached payloads wait for encoding, never a later scene read.
    private val evidenceWorker = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(3), { task -> Thread(task, "Freedom-Fault-Evidence").apply { isDaemon = true } })

    /** Same entry for every source; only an explicit fault starts native reads. */
    fun submit(record: ObservationRecord, occurredAtNanos: Long = System.nanoTime()): ObservationSubmission {
        if (record.faultClass == ObservationFailureClass.NONE ||
            record.eventType in setOf("PAGE_SNAPSHOT", "PAGE_PREPRESERVED_SCENE", "PAGE_FAULT_SCENE"))
            return pipeline.rejectInvalid(record)
        if (record.nature != ObservationNature.FAULT)
            return pipeline.submit(record, occurredAtNanos = occurredAtNanos)
        val parent = CompletableFuture<ObservationSubmission>()
        val captureState = captureScene(record, occurredAtNanos, nativeService, parent)
        var result: ObservationSubmission = ObservationSubmission.Rejected(ObservationRejectReason.INTERNAL_FAILURE)
        try {
            result = pipeline.submit(record, captureState = captureState, occurredAtNanos = occurredAtNanos)
            return result
        } finally { parent.complete(result) }
    }

    private fun captureScene(original: ObservationRecord, occurredAtNanos: Long, service: AccessibilityService?,
                             parent: CompletableFuture<ObservationSubmission>): String {
        fun finish(scene: ObservationFaultScene, part: String, startedAt: Long, readMillis: Long) {
            val screenshot = part == "SCREENSHOT"
            var missing = scene.missingReason ?: "CAPTURE_FAILED"
            val bytes = try {
                if (screenshot) {
                    val image = scene.image
                    if (image != null) sceneScreenshot(image)
                        .also { if (it == null) missing = "ATTACHMENT_BUDGET" }
                    else null
                } else scene.nodes?.let(::sceneNodes)
            } catch (_: ObservationCodec.NodeAttachmentBudgetExceeded) {
                missing = "ATTACHMENT_BUDGET"
                null
            } catch (_: Exception) {
                missing = "EVIDENCE_ENCODING_FAILED"
                null
            } finally { scene.image?.close() }
            val payload = bytes?.takeIf { it.isNotEmpty() && it.size <= MAX_ATTACHMENT_BYTES }
            val id = if (screenshot) "screenshot" else "node-tree"
            val attachment = ObservationAttachment(id,
                if (screenshot) "screenshot.jpg" else "node-tree.json",
                if (screenshot) "image/jpeg" else "application/json",
                payload?.size?.toLong() ?: 0L, payload?.let(::sceneDigest),
                if (payload == null) AttachmentAvailability.NOT_AVAILABLE else AttachmentAvailability.AVAILABLE,
                if (payload == null) missing else null)
            val complete = payload != null && (screenshot || scene.nodes?.truncated != true)
            val attributes = mutableMapOf(
                "scene_state" to "FINISHED", "scene_part" to part,
                "fault_elapsed_ms" to "ms${occurredAtNanos / 1_000_000L}",
                "capture_delay_ms" to ((startedAt - occurredAtNanos) / 1_000_000L).coerceAtLeast(0).toString(),
                "capture_read_ms" to readMillis.toString(),
                "scene_relation" to if (scene.windowId == null) "NOT_CAPTURED" else "CURRENT_TARGET_AFTER_FAULT"
            )
            scene.windowId?.let { attributes["captured_window"] = it.toString() }
            if (screenshot) {
                scene.screenshotUptimeMillis?.let { attributes["screenshot_uptime_ms"] = "ms$it" }
                scene.screenshotWindowIsolated?.let { attributes["screenshot_source"] = if (it) "TARGET_WINDOW" else "DISPLAY_REGION" }
                scene.screenshotErrorCode?.let { attributes["screenshot_error_code"] = it.toString() }
            } else {
                scene.nodeCapturedElapsedMillis?.let {
                    attributes["node_capture_elapsed_ms"] = "ms$it"
                    attributes["node_origin"] = "ACTIVE_CAPTURE"
                }
                if (scene.nodes?.truncated == true) attributes["node_read"] = "PARTIAL_NODE_READ"
            }
            // Only evidence workers await admission, never the source.
            val submission = parent.join()
            val accepted = submission as? ObservationSubmission.Accepted
            if (accepted != null) {
                attributes["fault_seq"] = "seq${accepted.sequence}"
            } else {
                attributes["trigger_rejection"] = (submission as ObservationSubmission.Rejected).reason.name
                attributes["trigger_type"] = original.eventType
            }
            if (pipeline.submit(ObservationRecord(
                    if (complete) ObservationLevel.INFO else ObservationLevel.WARN,
                    original.component, "PAGE_FAULT_SCENE",
                    if (complete) ObservationResult.SUCCESS else ObservationResult.UNKNOWN,
                    correlation = original.correlation.copy(parentEventId = accepted?.eventId,
                        pageIdentity = null, windowIdentity = scene.windowId?.let { "window-$it" }),
                    attributes = attributes, attachments = listOf(attachment),
                    attachmentContents = if (payload == null) emptyMap() else mapOf(id to payload),
                    metric = ObservationMetric("capture_read_duration", readMillis.toDouble(), "ms"),
                    cycle = if (accepted == null) null else original.cycle?.copy(phase = ObservationCyclePhase.STEP)
                ), authorizedFaultEvidence = true, occurredAtNanos = startedAt) is ObservationSubmission.Rejected)
                pipeline.recordSceneProcessingDrop()
        }

        fun dispatch(worker: ThreadPoolExecutor, part: String, read: () -> ObservationFaultScene): Boolean = try {
            worker.execute {
                val startedAt = System.nanoTime()
                val scene = try { read() } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    ObservationFaultScene(missingReason = "CAPTURE_CANCELLED")
                } catch (_: Exception) {
                    ObservationFaultScene(missingReason = "CAPTURE_FAILED")
                }
                val readMillis = ((System.nanoTime() - startedAt) / 1_000_000L).coerceAtLeast(0)
                fun save(value: ObservationFaultScene) {
                    try { finish(value, part, startedAt, readMillis) }
                    catch (_: Exception) { pipeline.recordSceneProcessingDrop() }
                }
                if (scene.image == null && scene.nodes == null) save(scene)
                else try {
                    evidenceWorker.execute { save(scene) }
                } catch (_: RejectedExecutionException) {
                    scene.image?.close()
                    pipeline.recordSceneProcessingDrop()
                    save(scene.copy(image = null, nodes = null, missingReason =
                        if (evidenceWorker.isShutdown) "EVIDENCE_PROCESSING_CLOSED" else "EVIDENCE_PROCESSING_BUSY"))
                }
            }
            true
        } catch (_: RejectedExecutionException) { false }

        val screenshot = dispatch(sceneWorker, "SCREENSHOT") {
            service?.let(::nativeScreenshot) ?: ObservationFaultScene(missingReason = "SERVICE_UNAVAILABLE")
        }
        val nodes = dispatch(faultNodeWorker, "NODES") {
            service?.let(::nativeNodes) ?: ObservationFaultScene(missingReason = "SERVICE_UNAVAILABLE")
        }
        return when {
            !screenshot && !nodes -> "CAPTURE_BUSY_BOTH"
            !screenshot -> "CAPTURE_BUSY_SCREENSHOT"
            !nodes -> "CAPTURE_BUSY_NODES"
            else -> "REQUESTED"
        }
    }

    private fun bounds(rect: Rect) = ObservationFaultBounds(rect.left, rect.top, rect.right, rect.bottom)

    @Suppress("DEPRECATION")
    private fun targetRoot(service: AccessibilityService): AccessibilityNodeInfo? {
        if (nativeService !== service) return null
        val root = service.rootInActiveWindow ?: return null
        var retained = false
        try {
            val packages = service.serviceInfo.packageNames
            if (root.packageName?.toString()?.let { packages?.contains(it) } != true) return null
            retained = true
            return root
        } finally { if (!retained) root.recycle() }
    }

    /** A bounded native read with actual partial gaps. Native objects never enter the archive queue. */
    @Suppress("DEPRECATION")
    private fun detachNodes(root: AccessibilityNodeInfo): ObservationFaultNode {
        var remaining = 512
        val target = root.packageName?.toString()
        fun visit(node: AccessibilityNodeInfo, depth: Int, index: Int?, sensitiveParent: Boolean): ObservationFaultNode {
            remaining--
            val sensitive = sensitiveParent || node.isEditable || node.isPassword
            val childCount = node.childCount
            val children = ArrayList<ObservationFaultNode>()
            val gaps = ArrayList<ObservationFaultNode.ChildGap>()
            for (i in 0 until childCount) {
                if (remaining <= 0 || depth >= 32 || gaps.size >= 64) {
                    gaps += ObservationFaultNode.ChildGap(i, childCount, "NODE_BUDGET")
                    break
                }
                val child = node.getChild(i)
                if (child == null) {
                    gaps += ObservationFaultNode.ChildGap(i, i + 1, "CHILD_UNAVAILABLE")
                    continue
                }
                try {
                    if (child.packageName?.toString() != target)
                        gaps += ObservationFaultNode.ChildGap(i, i + 1, "OUTSIDE_TARGET")
                    else children += visit(child, depth + 1, i, sensitive)
                } finally { child.recycle() }
            }
            val actions = node.actionList.take(64).map { it.id }
            fun text(value: CharSequence?): String? = value?.let {
                if (it.length > 4096) "[REDACTED]" else it.toString()
            }
            val collection = node.collectionInfo
            val item = node.collectionItemInfo
            return ObservationFaultNode(
                node.className?.toString(), node.viewIdResourceName, bounds(Rect().also(node::getBoundsInScreen)),
                node.isVisibleToUser, node.isClickable, children,
                gaps.isNotEmpty() || children.any { it.truncated }, node.isEditable, node.isEnabled, node.isPassword,
                node.isLongClickable, node.isScrollable, node.isSelected,
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD in actions, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD in actions,
                node.isFocusable, AccessibilityNodeInfo.ACTION_CLICK in actions,
                text = if (sensitive) null else text(node.text),
                contentDescription = if (sensitive) null else text(node.contentDescription),
                originalChildCount = childCount, indexInParent = index, depth = depth,
                boundsInParent = bounds(Rect().also(node::getBoundsInParent)),
                focused = node.isFocused, accessibilityFocused = node.isAccessibilityFocused,
                checkable = node.isCheckable, checked = node.isChecked, contextClickable = node.isContextClickable,
                dismissable = node.isDismissable, drawingOrder = if (Build.VERSION.SDK_INT >= 24) node.drawingOrder else null,
                importantForAccessibility = if (Build.VERSION.SDK_INT >= 24) node.isImportantForAccessibility else null,
                rowCount = collection?.rowCount, columnCount = collection?.columnCount,
                rowIndex = item?.rowIndex, columnIndex = item?.columnIndex, rowSpan = item?.rowSpan, columnSpan = item?.columnSpan,
                actionIds = actions, textRead = if (sensitive) "SUPPRESSED" else "COMPLETE",
                contentDescriptionRead = if (sensitive) "SUPPRESSED" else "COMPLETE", childGaps = gaps
            )
        }
        return visit(root, 0, null, false)
    }

    @Suppress("DEPRECATION")
    private fun nativeNodes(service: AccessibilityService): ObservationFaultScene {
        val root = targetRoot(service) ?: return ObservationFaultScene(missingReason = "TARGET_ROOT_UNAVAILABLE")
        try {
            val captured = SystemClock.elapsedRealtime()
            return ObservationFaultScene(windowId = root.windowId, nodes = detachNodes(root),
                nodeCapturedElapsedMillis = captured)
        } finally { root.recycle() }
    }

    private class ScreenshotFailure(val code: Int) : Exception()

    @Suppress("DEPRECATION")
    private fun nativeScreenshot(service: AccessibilityService): ObservationFaultScene {
        if (Build.VERSION.SDK_INT < 30) return ObservationFaultScene(missingReason = "SCREENSHOT_UNSUPPORTED_API")
        val root = targetRoot(service) ?: return ObservationFaultScene(missingReason = "TARGET_ROOT_UNAVAILABLE")
        try {
            val window = root.window ?: return ObservationFaultScene(missingReason = "TARGET_WINDOW_UNAVAILABLE")
            val id = root.windowId
            val rect = Rect()
            val isolated = Build.VERSION.SDK_INT >= 34
            try {
                window.getBoundsInScreen(rect)
                if (!window.isActive || window.id != id || rect.isEmpty ||
                    !isolated && window.displayId != Display.DEFAULT_DISPLAY)
                    return ObservationFaultScene(windowId = id, missingReason = "TARGET_WINDOW_UNAVAILABLE")
            } finally { window.recycle() }
            val future = CompletableFuture<AccessibilityService.ScreenshotResult>()
            val callback = object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    if (!future.complete(result)) result.hardwareBuffer.close()
                }
                override fun onFailure(errorCode: Int) {
                    future.completeExceptionally(ScreenshotFailure(errorCode))
                }
            }
            val requestedAt = SystemClock.uptimeMillis()
            val shot: AccessibilityService.ScreenshotResult
            try {
                if (isolated) service.takeScreenshotOfWindow(id, Executor { it.run() }, callback)
                else service.takeScreenshot(Display.DEFAULT_DISPLAY, Executor { it.run() }, callback)
                shot = future.get(2_000L, TimeUnit.MILLISECONDS)
            } catch (e: Exception) {
                if (!future.cancel(false)) runCatching { future.getNow(null)?.hardwareBuffer?.close() }
                if (e is InterruptedException) Thread.currentThread().interrupt()
                return ObservationFaultScene(windowId = id, missingReason = when (e) {
                    is TimeoutException -> "SCREENSHOT_TIMEOUT"
                    is InterruptedException -> "CAPTURE_CANCELLED"
                    else -> "SCREENSHOT_PLATFORM_FAILED"
                }, screenshotErrorCode = ((e as? ExecutionException)?.cause as? ScreenshotFailure)?.code)
            }
            val buffer = shot.hardwareBuffer
            try {
                if (nativeService !== service || shot.timestamp < requestedAt || shot.timestamp > SystemClock.uptimeMillis() ||
                    buffer.width !in 1..12000 || buffer.height !in 1..12000 ||
                    buffer.width.toLong() * buffer.height > 16_777_216L)
                    return ObservationFaultScene(windowId = id, missingReason = "FRAME_UNAVAILABLE")
                val current = targetRoot(service)
                val sameWindow = try { current?.windowId == id } finally { current?.recycle() }
                if (!sameWindow) return ObservationFaultScene(windowId = id, missingReason = "TARGET_WINDOW_CHANGED")
                if (!isolated && (rect.left < 0 || rect.top < 0 || rect.right > buffer.width || rect.bottom > buffer.height))
                    return ObservationFaultScene(windowId = id, missingReason = "DISPLAY_REGION_UNAVAILABLE")
                val hardware = Bitmap.wrapHardwareBuffer(buffer, shot.colorSpace)
                    ?: return ObservationFaultScene(windowId = id, missingReason = "BITMAP_UNAVAILABLE")
                val pixels = try { hardware.copy(Bitmap.Config.ARGB_8888, false) } finally { hardware.recycle() }
                    ?: return ObservationFaultScene(windowId = id, missingReason = "BITMAP_UNAVAILABLE")
                val image = if (isolated) pixels else try {
                    Bitmap.createBitmap(pixels, rect.left, rect.top, rect.width(), rect.height())
                        .also { if (it !== pixels) pixels.recycle() }
                } catch (e: Exception) {
                    pixels.recycle()
                    throw e
                }
                return ObservationFaultScene(windowId = id,
                    image = ObservationFaultImage(image) { image.recycle() },
                    screenshotWindowIsolated = isolated, screenshotUptimeMillis = shot.timestamp)
            } finally { buffer.close() }
        } finally { root.recycle() }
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

    /** Encode the actual captured image within the existing attachment budget. */
    private fun sceneScreenshot(image: ObservationFaultImage): ByteArray? {
        val raw = image.bitmap
        val scale = minOf(1.0, 1024.0 / maxOf(raw.width, raw.height))
        val scaled = Bitmap.createScaledBitmap(raw, maxOf(1, (raw.width * scale).toInt()),
            maxOf(1, (raw.height * scale).toInt()), true)
        try {
            val output = ByteArrayOutputStream()
            if (!scaled.compress(Bitmap.CompressFormat.JPEG, 80, output)) return null
            return output.toByteArray().takeIf { it.size <= 1536 * 1024 }
        } finally {
            if (scaled !== raw) scaled.recycle()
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
        nativeService = null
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
