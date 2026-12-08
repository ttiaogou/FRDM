package com.freedom

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.JsonWriter
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.WindowImage
import com.freedom.runtime.api.RuntimeFact
import com.freedom.runtime.api.RuntimeFaultScene
import com.freedom.observation.api.ObservationSubmission
import com.freedom.observation.event.ObservationException
import com.freedom.observation.event.ObservationFailureClass
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import com.freedom.ai.api.AiModelSystem
import com.freedom.ai.api.AiConfiguration
import com.freedom.conversation.api.ConversationData
import com.freedom.conversation.api.DataFactKind
import com.freedom.input.api.TextInput
import com.freedom.transactions.message.MessageTarget
import com.freedom.transactions.message.MessageTransaction
import com.freedom.transactions.message.createMessageTransaction
import com.freedom.transactions.message.MessageOutcome
import com.freedom.transactions.message.MessageRequest
import com.freedom.transactions.conversation.ConversationEntry
import com.freedom.transactions.conversation.ConversationTransaction
import com.freedom.transactions.conversation.createConversationTransaction
import com.freedom.business.privatemessages.createPrivateMessagesBusiness
import com.freedom.business.dynamicbrowsing.createDynamicBrowsingBusiness
import com.freedom.accessibility.api.AccessibilityAccess
import com.freedom.accessibility.api.AccessibilityDiagnosticKind
import com.freedom.observation.api.Observation
import com.freedom.observation.event.ObservationCorrelation
import com.freedom.observation.event.ObservationCycle
import com.freedom.observation.event.ObservationCyclePhase
import com.freedom.runtime.api.RuntimeFactKind
import com.freedom.runtime.api.RuntimeRoundOutcome
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationResult
import com.freedom.ocr.OcrManager
import com.freedom.ocr.OcrManagement
import com.freedom.ocr.OcrDiagnosticEvent
import com.freedom.runtime.api.RuntimeControl
import com.freedom.runtime.api.RuntimeFactOutcome
import com.freedom.observation.event.ObservationAttachment
import com.freedom.observation.event.AttachmentAvailability
import com.freedom.runtime.control.PublicRuntimeImpl
import com.freedom.gesture.api.AndroidGestureSystem
import java.io.File

/** Composition only: starts before either the Activity or the system accessibility service. */
class FreedomApplication : Application() {
    internal fun reportFloating(
        event: String,
        success: Boolean,
        reason: String
    ) {
        runCatching {
            Observation.forProcess(File(filesDir, "observation"))?.submit(
                ObservationRecord(
                    if (success) ObservationLevel.INFO else ObservationLevel.WARN,
                    "app.floating", event, if (success) ObservationResult.SUCCESS else ObservationResult.FAILURE,
                    reason = reason, nonSensitiveContentConfirmed = true
                )
            )
        }
    }

    private lateinit var runtimeImpl: PublicRuntimeImpl
    internal val runtime: RuntimeControl get() = runtimeImpl

    /** Process-owned OCR manager and one diagnostic listener; no Activity lifetime coupling. */
    internal val ocrManager: OcrManagement get() = ocrOwner

    private val ocrOwner: OcrManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val observation = runCatching { Observation.forProcess(File(filesDir, "observation")) }.getOrNull()
        OcrManager.shared(this, BuildConfig.VERSION_CODE.toLong()).also { manager ->
            manager.addDiagnosticListener { event ->
                // The listener lives with the process; observation never determines recognition success.
                observation?.let { source ->
                    runCatching { ocrObservationRecords(event).forEach { source.submit(it) } }
                }
            }
        }
    }

    /** One process-owned AI boundary; neither UI nor future business constructs another store. */
    internal val aiModel: AiConfiguration get() = aiOwner

    private val aiOwner: AiModelSystem by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AiModelSystem.forProcess(this) { fact ->
            val observation = Observation.forProcess(File(filesDir, "observation"))
            val record = ObservationRecord(
                    if (fact.code in setOf("ATTEMPT", "REPLY", "LOCAL_FALLBACK")) ObservationLevel.INFO else ObservationLevel.WARN,
                    "ai.generation", "MODEL_ATTEMPT",
                    when (fact.code) {
                        "ATTEMPT" -> ObservationResult.UNKNOWN
                        "REPLY", "LOCAL_FALLBACK" -> ObservationResult.SUCCESS
                        "WAIT", "DO_NOT_REPLY" -> ObservationResult.UNKNOWN
                        "CANCELLED" -> ObservationResult.CANCELLED
                        else -> ObservationResult.FAILURE
                    },
                    reason = fact.code,
                    correlation = ObservationCorrelation(taskId = fact.taskDigest, actionId = fact.requestDigest),
                    attributes = mapOf("provider" to fact.provider.name, "attempt" to fact.attempt.toString()),
                    nonSensitiveContentConfirmed = true
                ).inRound(fact.diagnosticScope)
            if (observation != null) groupedObservationFields(record, fact.attributes.entries.map { diagnosticKey(it.key) to it.value })
                .forEach { observation.submit(it) }
        }
    }

    /** Process-owned conversation storage. Observation consumes facts only. */
    private val conversationData: ConversationData by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ConversationData.forProcess(this) { fact ->
            val observation = Observation.forProcess(File(filesDir, "observation"))
            val failure = fact.kind in setOf(DataFactKind.STORAGE_FAILED, DataFactKind.CAPACITY_REACHED, DataFactKind.TASK_FAILED)
            observation?.submit(
                ObservationRecord(
                    if (failure) ObservationLevel.WARN else ObservationLevel.INFO,
                    "conversation.storage", fact.kind.name,
                    if (failure) ObservationResult.FAILURE
                    else if (fact.kind == DataFactKind.DISPATCH_RESERVED) ObservationResult.UNKNOWN
                    else ObservationResult.SUCCESS,
                    correlation = ObservationCorrelation(taskId = fact.taskDigest),
                    nonSensitiveContentConfirmed = true
                ).inRound(fact.diagnosticScope)
            )
        }
    }

    // A single in-flight diagnostic read; no backlog of screenshots or stale page requests.
    private val faultSceneBusy = AtomicBoolean(false)

    private val textInput by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { TextInput(runtimeImpl) }

    /** A transaction instance per selected conversation. Only its direct parent authorizes it. */
    private fun messageTransaction(target: MessageTarget): MessageTransaction =
        createMessageTransaction(runtimeImpl, runtimeImpl, textInput, aiOwner, conversationData, ocrOwner, target) { fact ->
            val source = Observation.forProcess(File(filesDir, "observation"))
            val successful = fact.outcome in setOf(MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED)
            source?.submit(ObservationRecord(
                    when {
                        successful -> ObservationLevel.INFO
                        fact.outcome == MessageOutcome.SEND_UNKNOWN -> ObservationLevel.ERROR
                        else -> ObservationLevel.WARN
                    },
                    "message.transaction", fact.outcome.name,
                    when {
                        successful -> ObservationResult.SUCCESS
                        fact.outcome == MessageOutcome.CANCELLED -> ObservationResult.CANCELLED
                        fact.outcome == MessageOutcome.FAILED -> ObservationResult.FAILURE
                        else -> ObservationResult.UNKNOWN
                    },
                    reason = fact.reason,
                    correlation = ObservationCorrelation(
                        runId = "run-${fact.generation}", generation = fact.generation, taskId = fact.taskDigest,
                        transactionId = fact.transactionId
                    ),
                    nonSensitiveContentConfirmed = true
                ).inRound(fact.diagnosticScope)
            )
        }

    /** Called only by an admitted main business, never starts a task by itself. */
    private fun conversationTransaction(
        entry: ConversationEntry,
        request: MessageRequest
    ): ConversationTransaction = createConversationTransaction(runtimeImpl, entry, request, ::messageTransaction)

    override fun onCreate() {
        super.onCreate()
        runtimeImpl = PublicRuntimeImpl(AccessibilityAccess.client(this))
        check(runtimeImpl.register(createPrivateMessagesBusiness(runtimeImpl, conversationData, ::conversationTransaction)))
        check(runtimeImpl.register(createDynamicBrowsingBusiness(runtimeImpl, runtimeImpl, ocrOwner)))
        AccessibilityAccess.installGestureHost { service, connectionGeneration ->
            val engine = AndroidGestureSystem.create(service, runtimeImpl.gestureGuard(connectionGeneration))
            runtimeImpl.bindGestureHost(connectionGeneration, engine)
        }
        val observation = try {
            Observation.forProcess(File(filesDir, "observation"))
        } catch (_: Exception) {
            null
        }
        // Only the process host knows observation. The runtime remains removable/portable.
        runtimeImpl.installObservationSink { fact ->
            val source = observation ?: return@installObservationSink
            val attributes = mutableMapOf<String, String>()
            fact.connectionGeneration?.let { attributes["connection_generation"] = it.toString() }
            fact.configurationGeneration?.let { attributes["configuration_generation"] = it.toString() }
            fact.windowRevision?.let { attributes["window_revision"] = it.toString() }
            fact.obstruction?.let { blocked ->
                attributes["blocked_window_id"] = blocked.windowId.toString()
                attributes["blocked_window_type"] = blocked.windowType.toString()
                attributes["blocked_window_layer"] = blocked.layer.toString()
                attributes["blocked_window_bounds"] = with(blocked.bounds) { "$left,$top,$right,$bottom" }
                attributes["action_area_bounds"] = with(blocked.actionArea) { "$left,$top,$right,$bottom" }
                attributes["blocked_root_owner"] = blocked.rootOwner.name
                attributes["blocked_visualization"] =
                    "title=${blocked.visualizationTitle};marker=${blocked.visualizationMarker};verified=${blocked.verifiedVisualization}"
            }
            val cycle = if (fact.businessId != null && fact.taskId != null) {
                val phase = when (fact.kind) {
                    RuntimeFactKind.ADMISSION -> if (fact.outcome == RuntimeFactOutcome.SUCCESS) ObservationCyclePhase.START else ObservationCyclePhase.STEP
                    RuntimeFactKind.OWNERSHIP_RELEASED -> when (fact.roundOutcome) {
                        RuntimeRoundOutcome.COMPLETE -> ObservationCyclePhase.COMPLETE
                        RuntimeRoundOutcome.DEFERRED -> ObservationCyclePhase.DEFERRED
                        null -> ObservationCyclePhase.ABORT
                    }
                    else -> ObservationCyclePhase.STEP
                }
                ObservationCycle(requireNotNull(fact.businessId), requireNotNull(fact.taskId), phase)
            } else null
            val record = ObservationRecord(
                if (fact.outcome == RuntimeFactOutcome.FAILURE || fact.outcome == RuntimeFactOutcome.UNKNOWN)
                    ObservationLevel.WARN else ObservationLevel.INFO,
                "runtime.foundation", fact.kind.name,
                when (cycle?.phase) {
                    ObservationCyclePhase.ABORT -> ObservationResult.CANCELLED
                    ObservationCyclePhase.DEFERRED -> ObservationResult.UNKNOWN
                    else -> when (fact.outcome) {
                        RuntimeFactOutcome.SUCCESS -> ObservationResult.SUCCESS
                        RuntimeFactOutcome.FAILURE -> ObservationResult.FAILURE
                        RuntimeFactOutcome.CANCELLED -> ObservationResult.CANCELLED
                        RuntimeFactOutcome.UNKNOWN -> ObservationResult.UNKNOWN
                    }
                },
                reason = fact.reason,
                correlation = ObservationCorrelation(
                    runId = "run-${fact.generation}", generation = fact.generation,
                    taskId = fact.taskId, transactionId = fact.transactionId, actionId = fact.actionId,
                    pageIdentity = fact.pageVersion?.let { "page-$it" },
                    windowIdentity = fact.windowId?.let { "window-$it" }
                ),
                attributes = attributes,
                nonSensitiveContentConfirmed = true,
                cycle = cycle
            )
            if (fact.faultScene == null) source.submit(record)
            else observePageFault(source, fact, record)
        }
        AccessibilityAccess.installDiagnosticSink { fact ->
            val source = observation ?: return@installDiagnosticSink
            val failure = fact.kind == AccessibilityDiagnosticKind.CONFIGURATION_FAILED ||
                fact.kind == AccessibilityDiagnosticKind.QUERY_REJECTED && fact.reason?.name in setOf(
                    "PLATFORM_ERROR", "CALLER_THREAD", "SUBSCRIBER_LIMIT"
                )
            val warning = failure || fact.kind == AccessibilityDiagnosticKind.QUERY_REJECTED ||
                fact.kind == AccessibilityDiagnosticKind.QUERY_PARTIAL ||
                fact.kind == AccessibilityDiagnosticKind.EVENT_OVERFLOW
            val attributes = mutableMapOf(
                "configuration_generation" to fact.configurationGeneration.toString(),
                "count" to fact.count.toString()
            )
            fact.eventStats?.let {
                attributes["coalesced"] = it.coalesced.toString()
                attributes["overflow_content"] = it.overflowContent.toString()
                attributes["overflow_window"] = it.overflowWindow.toString()
                attributes["stale_discarded"] = it.staleDiscarded.toString()
                attributes["observer_failures"] = it.observerFailures.toString()
            }
            source.submit(ObservationRecord(
                    if (warning) ObservationLevel.WARN else ObservationLevel.INFO,
                    "accessibility.foundation", fact.kind.name,
                    if (failure) ObservationResult.FAILURE else if (warning) ObservationResult.UNKNOWN
                    else ObservationResult.SUCCESS,
                    reason = fact.reason?.name,
                    correlation = ObservationCorrelation(generation = fact.connectionGeneration),
                    attributes = attributes,
                    nonSensitiveContentConfirmed = true // only fixed diagnostic codes and numeric counters
                )
            )
        }
    }

    /** Host composition: submit the actual fault immediately, then one bounded read of its exact scope. */
    private fun observePageFault(
        source: Observation,
        fact: RuntimeFact,
        original: ObservationRecord
    ) {
        val read = fact.faultScene ?: return
        val key = sceneDigest(
            listOf(
                fact.generation, fact.taskId, fact.transactionId,
                fact.kind.name, fact.reason, fact.windowId, fact.connectionGeneration,
                fact.configurationGeneration, fact.windowRevision
            ).joinToString("|").toByteArray(Charsets.UTF_8)
        )
        val correlation = original.correlation.copy(requestId = key)
        val claimed = faultSceneBusy.compareAndSet(false, true)
        val fault = original.copy(
            correlation = correlation,
            attributes = original.attributes + ("scene_state" to if (claimed) "REQUESTED" else "CAPTURE_BUSY"),
            exception = ObservationException(
                "runtime.page_fault", original.reason ?: fact.kind.name,
                ObservationFailureClass.UNKNOWN, fact.kind.name
            )
        )
        val accepted = source.submit(fault) as? ObservationSubmission.Accepted
        if (accepted == null || !accepted.captureScene) {
            if (claimed) faultSceneBusy.set(false)
            return
        }

        fun finish(
            scene: RuntimeFaultScene?,
            missing: String
        ) {
            val contents = linkedMapOf<String, ByteArray>()
            val attachments = ArrayList<ObservationAttachment>()
            val attributes = mutableMapOf("scene_state" to "FINISHED")
            accepted.incidentId?.let { attributes["scene_incident_id"] = it }

            fun add(
                id: String,
                name: String,
                media: String,
                bytes: ByteArray?,
                reason: String
            ) {
                if (bytes != null && bytes.isNotEmpty() && contents.values.sumOf { it.size.toLong() } + bytes.size <= Observation.MAX_ATTACHMENT_BYTES) {
                    contents[id] = bytes
                    attachments +=
                        ObservationAttachment(id, name, media, bytes.size.toLong(), sceneDigest(bytes), AttachmentAvailability.AVAILABLE)
                } else attachments += ObservationAttachment(
                    id, name, media, 0,
                    availability = AttachmentAvailability.NOT_AVAILABLE,
                    missingReason = if (bytes != null) "ATTACHMENT_BUDGET" else reason
                )
            }
            val nodes = when (val value = scene?.nodes) {
                is AccessibilityReadResult.Success -> value.value
                is AccessibilityReadResult.Partial -> {
                    attributes["node_read"] = value.reason.name;
                    value.value
                }
                else -> null
            }
            val nodeBytes = nodes?.let { runCatching { sceneNodes(it) }.getOrNull() }
            add(
                "node-tree", "node-tree.json", "application/json", nodeBytes,
                (scene?.nodes as? AccessibilityReadResult.Rejected)?.reason?.name ?: if (nodes != null) "NODE_ENCODING_FAILED" else missing
            )
            val image = (scene?.screenshot as? AccessibilityReadResult.Success)?.value
            val partialImage = (scene?.screenshot as? AccessibilityReadResult.Partial)?.value
            try {
                val screenshot = if (image != null &&
                    nodes != null &&
                    scene?.nodes is AccessibilityReadResult.Success &&
                    scene?.window?.bounds == image.bounds
                ) runCatching { sceneScreenshot(image, nodes) }.getOrNull() else null
                add(
                    "screenshot", "screenshot.jpg", "image/jpeg", screenshot,
                    if (android.os.Build.VERSION.SDK_INT < 30 && scene?.window != null) "SCREENSHOT_UNSUPPORTED_API"
                    else (scene?.screenshot as? AccessibilityReadResult.Rejected)?.reason?.name
                        ?: if (image != null) "PRIVACY_OR_ENCODING_UNAVAILABLE" else missing
                )
                val rejected = scene?.screenshot as? AccessibilityReadResult.Rejected
                rejected?.captureStage?.let { attributes["screenshot_stage"] = it.name }
                rejected?.screenshotErrorCode?.let { attributes["screenshot_error_code"] = it.toString() }
                if (screenshot != null) {
                    attributes["screenshot_redacted"] = "true"
                    attributes["screenshot_stage"] = if (attachments.last().availability == AttachmentAvailability.AVAILABLE)
                        "ENCODED" else "ATTACHMENT_BUDGET"
                } else if (image != null) attributes["screenshot_stage"] = "PRIVACY_ENCODING"
            } finally {
                image?.close();
                partialImage?.close()
            }
            scene?.window?.let { attributes["captured_window"] = it.windowId.toString() }
            fact.windowRevision?.let { attributes["scene_window_revision"] = it.toString() }
            fact.connectionGeneration?.let { attributes["scene_connection_generation"] = it.toString() }
            fact.configurationGeneration?.let { attributes["scene_configuration_generation"] = it.toString() }
            source.submit(ObservationRecord(
                    if (attachments.all {
                            it.availability == AttachmentAvailability.AVAILABLE
                        }
                    ) ObservationLevel.INFO else ObservationLevel.WARN,
                    "runtime.foundation", "PAGE_FAULT_SCENE",
                    if (attachments.all {
                            it.availability == AttachmentAvailability.AVAILABLE
                        }
                    ) ObservationResult.SUCCESS else ObservationResult.UNKNOWN,
                    correlation = correlation.copy(
                        parentEventId = accepted.eventId,
                        pageIdentity = scene?.pageVersion?.let { "page-$it" },
                        windowIdentity = scene?.window?.windowId?.let { "window-$it" }
                    ),
                    attributes = attributes,
                    attachments = attachments, attachmentContents = contents, nonSensitiveContentConfirmed = true,
                    cycle = original.cycle?.copy(phase = ObservationCyclePhase.STEP)
                )
            )
        }

        if (!claimed) {
            finish(null, "CAPTURE_BUSY");
            return
        }
        try {
            Thread({
                try {
                    val scene = runCatching { read() }.getOrNull()
                    runCatching { finish(scene, "CAPTURE_FAILED") }.onFailure {
                        // A diagnostic failure must not crash the process or leave native image ownership behind.
                        (scene?.screenshot as? AccessibilityReadResult.Success)?.value?.close()
                        (scene?.screenshot as? AccessibilityReadResult.Partial)?.value?.close()
                        runCatching { finish(null, "CAPTURE_ENCODING_FAILED") }
                    }
                } finally {
                    faultSceneBusy.set(false)
                }
            }, "Freedom-Fault-Scene").apply {
                isDaemon = true;
                start()
            }
        } catch (_: Exception) {
            faultSceneBusy.set(false)
            finish(null, "CAPTURE_START_FAILED")
        }
    }

    private fun sceneDigest(bytes: ByteArray) =
        MessageDigest
            .getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /** No text, contentDescription, editable values or password values enter the attachment. */
    private fun sceneNodes(root: NodeSnapshot): ByteArray {
        val output = ByteArrayOutputStream()
        val classCode = Regex("[A-Za-z_][A-Za-z0-9_.]{0,127}")
        val resourceCode = Regex("[A-Za-z_][A-Za-z0-9_.]{0,127}:id/[A-Za-z0-9_]{1,96}")
        JsonWriter(OutputStreamWriter(output, Charsets.UTF_8)).use { writer ->
            fun node(n: NodeSnapshot) {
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
        image: WindowImage,
        root: NodeSnapshot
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

            fun redact(node: NodeSnapshot) {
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
            // Do not export a blacked-out, unknown root as if it were meaningful evidence.
            if (root.className !in containers ||
                root.children.isEmpty() ||
                root.editable ||
                root.password ||
                !root.visibleToUser ||
                root.bounds.left > bounds.left ||
                root.bounds.top > bounds.top ||
                root.bounds.right < bounds.right ||
                root.bounds.bottom < bounds.bottom
            ) return null
            redact(root)
            val output = ByteArrayOutputStream()
            if (!redacted.compress(Bitmap.CompressFormat.JPEG, 80, output)) return null
            return output.toByteArray().takeIf { it.size <= 1536 * 1024 }
        } finally {
            redacted.recycle()
        }
    }
}

/** Convert only a producer-supplied immutable root identity; no lookup of the currently running task. */
internal fun ObservationRecord.inRound(scope: String?): ObservationRecord {
    val parts = scope?.split('/') ?: return this
    if (parts.size != 3 || !parts[0].matches(Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,95}")) ||
        !parts[2].matches(Regex("[a-f0-9]{64}"))) return this
    val generation = parts[1].toLongOrNull()?.takeIf { it >= 0 } ?: return this
    if (correlation.generation != null && correlation.generation != generation) return this
    return copy(
        correlation = correlation.copy(runId = "run-$generation", generation = generation,
            taskId = parts[2], traceId = correlation.traceId ?: correlation.taskId?.takeIf { it != parts[2] }),
        cycle = ObservationCycle(parts[0], parts[2], ObservationCyclePhase.STEP)
    )
}

private fun diagnosticKey(label: String) =
    label.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase(java.util.Locale.ROOT)

/** Split only at the existing event attribute boundary; every group retains the same origin. */
private fun groupedObservationFields(record: ObservationRecord, fields: List<Pair<String, String>>): List<ObservationRecord> {
    val limit = if (record.cycle == null) 16 else 11
    if (record.attributes.size + fields.size <= limit)
        return listOf(record.copy(attributes = record.attributes + fields.toMap()))
    val base = if (record.attributes.size <= limit - 2) record.attributes else
        record.attributes.filterKeys { it in setOf("provider", "attempt", "ocr_result", "phase", "failure_kind") }
    val remaining = (record.attributes - base.keys).toList() + fields
    return remaining.chunked(minOf(8, limit - base.size - 1)).mapIndexed { index, group ->
        record.copy(attributes = base + ("metric_group" to (index + 1).toString()) + group.toMap())
    }
}

internal fun ocrObservationRecord(event: OcrDiagnosticEvent): ObservationRecord {
    val result = when (event.result) {
        "SUCCESS", "EMPTY", "EMPTY_RESULT" -> ObservationResult.SUCCESS
        "CANCELLED", "INVALIDATED", "REQUEST_CANCELLED", "REQUEST_INVALIDATED" -> ObservationResult.CANCELLED
        "FAILURE", "FAILED", "TIMEOUT" -> ObservationResult.FAILURE
        "PLUGIN_END" -> if (event.droppedRecords == 0) ObservationResult.SUCCESS else ObservationResult.UNKNOWN
        else -> if (event.failureKind != null) ObservationResult.FAILURE else ObservationResult.UNKNOWN
    }
    val level = if (event.diagnosticScope != null && (event.code == "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_DRAIN_INCOMPLETE" ||
        event.code == "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_END" && result != ObservationResult.SUCCESS)) ObservationLevel.ERROR
    else when (event.level) {
        "ERROR" -> ObservationLevel.ERROR
        "WARN" -> ObservationLevel.WARN
        "DEBUG" -> ObservationLevel.DEBUG
        else -> ObservationLevel.INFO
    }
    val attributes = buildMap {
        put("ocr_result", event.result)
        event.attempt?.let { put("attempt", it.toString()) }
        event.phase?.let { put("phase", it) }
        event.failureKind?.let { put("failure_kind", it.name) }
        event.elapsedMs?.let { put("elapsed_ms", it.toString()) }
        event.receivedRecords?.let { put("diagnostic_records_received", it.toString()) }
        event.droppedRecords?.let { put("diagnostic_records_dropped", it.toString()) }
        event.previousState?.let { put("previous_state", it.name) }
        event.stateSequence?.let { put("state_sequence", it.toString()) }
        event.pluginRequestOffsetMs?.let { put("plugin_request_offset_ms", it.toString()) }
        putAll(event.hostFacts)
    }
    // This token is emitted by MessageVisualOcr from the immutable observation ID, not a live page lookup.
    val parts = event.correlationId?.split('-')
    val generation = parts?.takeIf { it.size == 4 && it[0] == "message" && it[3].toIntOrNull()?.let { n -> n >= 0 } == true }
        ?.get(1)?.toLongOrNull()?.takeIf { it >= 0 }
    val page = if (generation != null) parts?.get(2)?.toLongOrNull()?.takeIf { it > 0 } else null
    return ObservationRecord(
        level = level,
        component = "ocr.host",
        eventType = event.code,
        result = result,
        reason = event.failureKind?.name,
        message = event.code,
        correlation = ObservationCorrelation(
            requestId = event.requestId, traceId = event.correlationId,
            generation = generation?.takeIf { page != null }, runId = generation?.takeIf { page != null }?.let { "run-$it" },
            pageIdentity = page?.let { "page-$it" }
        ),
        stage = event.phase,
        attributes = attributes,
        nonSensitiveContentConfirmed = true,
    ).inRound(event.diagnosticScope)
}

/**
 * Respect the existing Observation contract (16 attributes, 128 characters per value).
 * Keep all fixed performance fields, split only oversized series, and retain the original
 * request/attempt identity in every group. No second storage or export path is introduced.
 */
internal fun ocrObservationRecords(event: OcrDiagnosticEvent): List<ObservationRecord> {
    val record = ocrObservationRecord(event)
    val fields = event.performanceFields.flatMap { (label, value) ->
        val key = diagnosticKey(label)
        val parts = value.chunked(112)
        if (parts.size <= 1) listOf(key to value)
        else parts.mapIndexed { index, part -> "${key}_part_${index + 1}" to part }
    }
    return groupedObservationFields(record, fields)
}
