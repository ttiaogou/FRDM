package com.freedom.observation.export

import com.freedom.observation.api.ObservationExportResult
import com.freedom.observation.api.ObservationExportStatus
import com.freedom.observation.api.ObservationStats
import com.freedom.observation.event.AttachmentAvailability
import com.freedom.observation.event.ObservationCodec
import com.freedom.observation.event.ObservationEvent
import com.freedom.observation.storage.ObservationStore
import java.io.BufferedOutputStream
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Single bounded background ZIP exporter over a length-frozen persisted snapshot. */
internal class ObservationExporter(private val root: File, private val store: ObservationStore) {
    @Volatile private var worker: Thread? = null
    private val closed = AtomicBoolean(false)

    data class Handle(val cancel: () -> Unit)

    fun start(stats: ObservationStats, callback: (ObservationExportResult) -> Unit): Handle {
        if (closed.get()) {
            safeCallback(callback, ObservationExportResult(ObservationExportStatus.CANCELLED, reason = "OBSERVATION_CLOSED"))
            return Handle {}
        }
        if (!PROCESS_ACTIVE.compareAndSet(false, true)) {
            safeCallback(callback, ObservationExportResult(ObservationExportStatus.BUSY, reason = "EXPORT_ALREADY_RUNNING"))
            return Handle {}
        }
        val cancelled = AtomicBoolean(false)
        val thread = Thread({
            var result: ObservationExportResult
            var temporary: File? = null
            var finished: File? = null
            var snapshots: List<ObservationStore.SnapshotFile> = emptyList()
            try {
                if (closed.get()) cancelled.set(true)
                checkActive(cancelled)
                val exportDir = File(root.canonicalFile, "export")
                if (!exportDir.exists() && !exportDir.mkdirs()) error("EXPORT_STORAGE_UNAVAILABLE")
                require(exportDir.isDirectory && exportDir.canonicalFile.parentFile == root.canonicalFile && exportDir.canonicalFile.name == "export")
                exportDir.listFiles().orEmpty().filter { it.name.startsWith("export-") }.forEach { file ->
                    if (!file.name.startsWith("export-$PROCESS_ID-") || file.name.endsWith(".partial"))
                        check(file.delete() || !file.exists()) { "EXPORT_CLEANUP_FAILED" }
                }
                if (exportDir.listFiles().orEmpty().any { it.name.startsWith("export-$PROCESS_ID-") && it.name.endsWith(".zip") })
                    error("EXPORT_ARTIFACT_PENDING")
                checkActive(cancelled)
                snapshots = store.snapshotSessions()
                temporary = File(exportDir, "export-$PROCESS_ID-${UUID.randomUUID()}.zip.partial")
                finished = File(exportDir, temporary!!.name.removeSuffix(".partial"))
                writeArchive(temporary!!, snapshots, stats, cancelled)
                check(!cancelled.get() && !Thread.currentThread().isInterrupted) { "CANCELLED" }
                if (temporary!!.length() > MAX_EXPORT_BYTES) error("EXPORT_TEMP_LIMIT")
                if (finished!!.exists() || !temporary!!.renameTo(finished!!)) error("EXPORT_PUBLISH_FAILED")
                result = ObservationExportResult(ObservationExportStatus.SUCCESS, finished)
                temporary = null
            } catch (error: Exception) {
                temporary?.delete()
                finished?.delete()
                val code = when {
                    cancelled.get() || Thread.currentThread().isInterrupted || error.message == "CANCELLED" -> "CANCELLED"
                    error.message in setOf("EXPORT_TEMP_LIMIT", "EXPORT_ARTIFACT_PENDING", "EXPORT_CLEANUP_FAILED") -> error.message!!
                    else -> "EXPORT_FAILED"
                }
                result = ObservationExportResult(when (code) {
                    "CANCELLED" -> ObservationExportStatus.CANCELLED
                    "EXPORT_ARTIFACT_PENDING" -> ObservationExportStatus.BUSY
                    else -> ObservationExportStatus.FAILED
                },
                    reason = code)
            } finally {
                snapshots.forEach { runCatching { it.close() } }
                worker = null
                PROCESS_ACTIVE.set(false)
            }
            safeCallback(callback, result)
        }, "Freedom-Observation-Export").apply { isDaemon = true }
        worker = thread
        try { thread.start() } catch (_: Exception) {
            worker = null
            PROCESS_ACTIVE.set(false)
            safeCallback(callback, ObservationExportResult(ObservationExportStatus.FAILED, reason = "EXPORT_START_FAILED"))
            return Handle {}
        }
        return Handle {
            cancelled.set(true)
            stop(thread)
        }
    }

    fun cancel() { closed.set(true); worker?.let(::stop) }

    private fun stop(thread: Thread) { thread.interrupt() }

    private data class FileDigest(val path: String, val bytes: Long, val sha256: String)
    private data class AttachmentRef(val event: ObservationEvent, val id: String, val path: String, val size: Long)
    private data class SessionRange(
        val sessionId: String,
        var first: Long? = null,
        var last: Long? = null,
        var firstWall: Long? = null,
        var lastWall: Long? = null,
        var count: Int = 0
    )

    private fun writeArchive(
        output: File,
        snapshots: List<ObservationStore.SnapshotFile>,
        stats: ObservationStats,
        cancelled: AtomicBoolean
    ) {
        val digests = ArrayList<FileDigest>()
        val ranges = snapshots.associate { it.sessionId to SessionRange(it.sessionId) }
        val metrics = ArrayList<String>()
        val incidents = ArrayList<String>()
        val eventIds = HashSet<String>()
        val attachmentRefs = ArrayList<AttachmentRef>()
        var attachmentBytes = 0L
        var eventCount = 0
        var corruptCount = 0
        var attachmentsMissing = 0
        var metricIndexOmitted = 0
        var incidentIndexOmitted = 0
        var evidenceReferencesMissing = 0
        var referenceIndexLimited = 0
        val totalBytes = CountingOutputStream(BufferedOutputStream(output.outputStream()))
        ZipOutputStream(totalBytes).use { zip ->
            val eventsDigest = writeEntry(zip, "events.jsonl") { entry ->
                snapshots.forEach { snapshot ->
                    checkActive(cancelled)
                    eventIds.clear() // evidence references are session-local
                    var previousSequence = 0L
                    var remaining = snapshot.byteLimit
                    LimitedInputStream(BufferedInputStream(snapshot.input), snapshot.byteLimit).use { input ->
                            while (remaining > 0) {
                                checkActive(cancelled)
                                val line = readBoundedLine(input, remaining, MAX_EVENT_LINE_BYTES, cancelled)
                                if (line == null) break
                                remaining = input.remaining
                                if (line.oversized) { corruptCount++; continue }
                                val decoded = try {
                                    ObservationCodec.decode(String(line.bytes, StandardCharsets.UTF_8))
                                } catch (_: Exception) { corruptCount++; continue }
                                if (decoded.processSessionId != snapshot.sessionId || decoded.sequence <= previousSequence || decoded.eventId in eventIds) {
                                    corruptCount++; continue
                                }
                                previousSequence = decoded.sequence
                                run {
                                    val incident = decoded.incident?.let { item ->
                                        val indexLimited = eventIds.size >= MAX_EXPORTED_EVENTS
                                        val missing = item.evidenceEventIds.filterNot { it == decoded.eventId || it in eventIds }
                                        when {
                                            indexLimited -> {
                                                referenceIndexLimited++
                                                item.copy(captureState = com.freedom.observation.event.ObservationCaptureState.PARTIAL,
                                                    missingReason = "EXPORT_REFERENCE_INDEX_LIMIT")
                                            }
                                            missing.isNotEmpty() -> {
                                                evidenceReferencesMissing += missing.size
                                                item.copy(captureState = com.freedom.observation.event.ObservationCaptureState.PARTIAL,
                                                    missingReason = "EVIDENCE_EVENT_NOT_PERSISTED")
                                            }
                                            item.evidenceEventIds.size <= 1 -> item.copy(
                                                captureState = com.freedom.observation.event.ObservationCaptureState.NOT_AVAILABLE,
                                                missingReason = "NO_PRIOR_EVENTS")
                                            else -> item
                                        }
                                    }
                                    val event = decoded.copy(incident = incident, attachments = decoded.attachments.map { item ->
                                        if (item.availability != AttachmentAvailability.AVAILABLE) item
                                        else {
                                            checkActive(cancelled)
                                            if (attachmentRefs.size >= MAX_ATTACHMENT_ENTRIES || attachmentBytes + item.sizeBytes > MAX_EXPORT_BYTES) {
                                                item.copy(availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = "EXPORT_ATTACHMENT_LIMIT")
                                            } else {
                                                val bytes = store.readAttachment(decoded, item.attachmentId)
                                                if (bytes == null) item.copy(availability = AttachmentAvailability.CORRUPT,
                                                    missingReason = "ATTACHMENT_MISSING_OR_HASH_MISMATCH")
                                                else {
                                                    val key = MessageDigest.getInstance("SHA-256")
                                                        .digest("${decoded.processSessionId}:${decoded.eventId}:${item.attachmentId}".toByteArray(Charsets.UTF_8)).toHex()
                                                    attachmentRefs += AttachmentRef(decoded, item.attachmentId, "attachments/$key.bin", bytes.size.toLong())
                                                    attachmentBytes += bytes.size
                                                    item
                                                }
                                            }
                                        }
                                    })
                                    val encoded = (ObservationCodec.encode(event) + "\n").toByteArray(StandardCharsets.UTF_8)
                                    entry.write(encoded)
                                    eventCount++
                                    if (eventIds.size < MAX_EXPORTED_EVENTS) eventIds.add(event.eventId)
                                    ranges.getValue(snapshot.sessionId).apply {
                                        if (first == null) first = event.sequence
                                        last = event.sequence
                                        if (firstWall == null) firstWall = event.wallTimeMillis
                                        lastWall = event.wallTimeMillis
                                        count++
                                    }
                                    event.metric?.let {
                                        if (metrics.size < MAX_INDEX_RECORDS) metrics +=
                                            "{\"eventId\":\"${event.eventId}\",\"sessionId\":\"${event.processSessionId}\",\"sequence\":${event.sequence},\"name\":\"${it.name}\",\"value\":${it.value},\"unit\":\"${it.unit}\"}"
                                        else metricIndexOmitted++
                                    }
                                    event.incident?.let {
                                        if (incidents.size < MAX_INDEX_RECORDS) incidents += incidentIndex(event) else incidentIndexOmitted++
                                    }
                                    attachmentsMissing += event.attachments.count { it.availability.name != "AVAILABLE" }
                                }
                            }
                    }
                }
            }
            digests += eventsDigest
            for (ref in attachmentRefs) {
                checkActive(cancelled)
                val bytes = store.readAttachment(ref.event, ref.id) ?: error("ATTACHMENT_CHANGED_DURING_EXPORT")
                require(bytes.size.toLong() == ref.size)
                digests += writeEntry(zip, ref.path) { it.write(bytes) }
            }
            if (attachmentRefs.isNotEmpty()) {
                digests += writeEntry(zip, "attachments/index.jsonl") { entry ->
                    attachmentRefs.forEach { ref ->
                        checkActive(cancelled)
                        entry.write(("{\"sessionId\":\"${ref.event.processSessionId}\",\"eventId\":\"${ref.event.eventId}\",\"attachmentId\":\"${ref.id}\",\"path\":\"${ref.path}\"}\n").toByteArray(Charsets.UTF_8))
                    }
                }
            }
            if (incidents.isNotEmpty()) {
                digests += writeEntry(zip, "incidents/incidents.jsonl") { entry ->
                    incidents.forEach { entry.write((it + "\n").toByteArray(StandardCharsets.UTF_8)) }
                }
            }
            digests += writeEntry(zip, "metrics.json") { entry ->
                val json = metrics.joinToString(prefix = "[\n", postfix = "\n]\n", separator = ",\n")
                entry.write(json.toByteArray(StandardCharsets.UTF_8))
            }
            val summary = buildString {
                append("Observation export (bounded retained data; not complete lifetime history)\n")
                append("Sessions in snapshot: ${snapshots.size}\nEvents exported: $eventCount\n")
                append("Incidents exported: ${incidents.size}\nMetrics exported: ${metrics.size}\n")
                append("Corrupt or rejected lines: $corruptCount\nUnavailable attachment references: $attachmentsMissing\n")
                append("Bounded index omissions: metrics=$metricIndexOmitted; incidents=$incidentIndexOmitted\n")
                snapshots.forEach { snapshot -> append("Session ${snapshot.sessionId} loss checkpoint: ${snapshot.losses?.joinToString(",") ?: "UNKNOWN"}\n") }
                append("Loss checkpoint columns: queueDrops,invalidInputs,internalFailures,persistenceFailures,storageDrops,historyEvictions,normalCycleRetired,attachmentFailures\n")
                append("Missing evidence references: $evidenceReferencesMissing; reference index limited incidents: $referenceIndexLimited\n")
                append("Runtime accepted=${stats.accepted}; processed=${stats.processed}; queueDrops=${stats.queueDrops}; ")
                append("storageDrops=${stats.storageDrops}; persistenceFailures=${stats.persistenceFailures}; internalFailures=${stats.internalFailures}; historyEvictions=${stats.historyEvictions}; normalCycleRetired=${stats.normalCycleRetired}; attachmentFailures=${stats.attachmentFailures}\n")
                append("Verified attachments exported: ${attachmentRefs.size}; bytes: $attachmentBytes\n")
                append("Missing or unauthorized payloads are explicitly marked. Observation does not capture screenshots, OCR or node trees itself.\n")
            }
            digests += writeEntry(zip, "summary.txt") { it.write(summary.toByteArray(StandardCharsets.UTF_8)) }
            val manifest = manifestJson(snapshots, ranges.values.toList(), digests, corruptCount,
                evidenceReferencesMissing, referenceIndexLimited, attachmentsMissing, metricIndexOmitted, incidentIndexOmitted, stats)
            digests += writeEntry(zip, "manifest.json") { it.write(manifest.toByteArray(StandardCharsets.UTF_8)) }
            checkActive(cancelled)
        }
        check(totalBytes.count <= MAX_EXPORT_BYTES) { "EXPORT_TEMP_LIMIT" }
        verifyArchive(output, digests, cancelled)
    }

    private fun writeEntry(zip: ZipOutputStream, name: String, write: (OutputStream) -> Unit): FileDigest {
        require(!name.startsWith('/') && !name.split('/').any { it == ".." })
        val digest = MessageDigest.getInstance("SHA-256")
        var bytes = 0L
        zip.putNextEntry(ZipEntry(name))
        val output = object : FilterOutputStream(DigestOutputStream(zip, digest)) {
            override fun write(b: Int) { out.write(b); bytes++ }
            override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); bytes += len }
            override fun close() { flush() }
        }
        write(output)
        output.flush()
        zip.closeEntry()
        return FileDigest(name, bytes, digest.digest().toHex())
    }

    private fun manifestJson(
        snapshots: List<ObservationStore.SnapshotFile>,
        ranges: List<SessionRange>,
        files: List<FileDigest>,
        corrupt: Int,
        missingEvidenceReferences: Int,
        referenceIndexLimited: Int,
        attachmentsMissing: Int,
        metricIndexOmitted: Int,
        incidentIndexOmitted: Int,
        stats: ObservationStats
    ): String = buildString {
        append("{\"formatVersion\":1,\"files\":[")
        append(files.joinToString(",") { "{\"path\":\"${it.path}\",\"bytes\":${it.bytes},\"sha256\":\"${it.sha256}\"}" })
        append("],\"sessions\":[")
        append(snapshots.joinToString(",") { snapshot ->
            val range = ranges.first { it.sessionId == snapshot.sessionId }
            "{\"sessionId\":\"${snapshot.sessionId}\",\"sealed\":${snapshot.sealed},\"snapshotBytes\":${snapshot.byteLimit}," +
                "\"firstSequence\":${range.first ?: "null"}," +
                "\"lastSequence\":${range.last ?: "null"},\"firstWallTimeMillis\":${range.firstWall ?: "null"}," +
                "\"lastWallTimeMillis\":${range.lastWall ?: "null"},\"eventCount\":${range.count}," +
                "\"lossCheckpoint\":${snapshot.losses?.joinToString(prefix = "[", postfix = "]") ?: "null"}}"
        })
        append("],\"corruptLines\":$corrupt,\"missingEvidenceReferences\":$missingEvidenceReferences,")
        append("\"referenceIndexLimitedIncidents\":$referenceIndexLimited,\"lost\":{\"queueDrops\":${stats.queueDrops},\"storageDrops\":${stats.storageDrops},")
        append("\"persistenceFailures\":${stats.persistenceFailures},\"internalFailures\":${stats.internalFailures},\"invalidInputs\":${stats.invalidInputs},\"historyEvictions\":${stats.historyEvictions},\"normalCycleRetired\":${stats.normalCycleRetired},\"attachmentFailures\":${stats.attachmentFailures}},")
        append("\"unavailableAttachments\":$attachmentsMissing,\"metricIndexOmitted\":$metricIndexOmitted,\"incidentIndexOmitted\":$incidentIndexOmitted,")
        append("\"lossCheckpointColumns\":[\"queueDrops\",\"invalidInputs\",\"internalFailures\",\"persistenceFailures\",\"storageDrops\",\"historyEvictions\",\"normalCycleRetired\",\"attachmentFailures\"],")
        append("\"missing\":[\"screenshots_not_captured_by_observation\",\"node_trees_not_captured_by_observation\"]}\n")
    }

    private fun incidentIndex(event: ObservationEvent): String {
        val incident = event.incident ?: return "{}"
        val references = incident.evidenceEventIds.joinToString(",") { "\"$it\"" }
        val missing = incident.missingReason?.let { "\"$it\"" } ?: "null"
        return "{\"eventId\":\"${event.eventId}\",\"sessionId\":\"${event.processSessionId}\"," +
            "\"sequence\":${event.sequence},\"incidentId\":\"${incident.incidentId}\",\"signature\":\"${incident.signature}\"," +
            "\"stage\":\"${incident.stage}\",\"state\":\"${incident.state.name}\",\"occurrences\":${incident.occurrenceCount}," +
            "\"captureState\":\"${incident.captureState.name}\",\"missingReason\":$missing,\"evidenceEventIds\":[$references]}"
    }

    private fun verifyArchive(file: File, expected: List<FileDigest>, cancelled: AtomicBoolean) {
        java.util.zip.ZipFile(file).use { zip ->
            val names = zip.entries().toList().map { it.name }
            require(names.size == expected.size && names.toSet() == expected.map { it.path }.toSet())
            expected.forEach { item ->
                checkActive(cancelled)
                val entry = zip.getEntry(item.path) ?: error("EXPORT_ENTRY_MISSING")
                require(entry.size == item.bytes)
                val digest = MessageDigest.getInstance("SHA-256")
                var count = 0L
                zip.getInputStream(entry).use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        checkActive(cancelled)
                        val read = input.read(buffer)
                        if (read < 0) break
                        digest.update(buffer, 0, read); count += read
                    }
                }
                require(count == item.bytes && digest.digest().toHex() == item.sha256)
            }
        }
    }

    private data class ReadLine(val bytes: ByteArray, val oversized: Boolean)

    private fun readBoundedLine(input: LimitedInputStream, maximumRemaining: Long, limit: Int, cancelled: AtomicBoolean): ReadLine? {
        if (maximumRemaining <= 0) return null
        val bytes = ByteArrayOutputStream()
        var oversized = false
        var consumed = 0L
        while (consumed < maximumRemaining) {
            if (consumed % 4096L == 0L) checkActive(cancelled)
            val next = input.read()
            if (next < 0) break
            consumed++
            if (next == '\n'.code) return ReadLine(bytes.toByteArray(), oversized)
            if (bytes.size() < limit) bytes.write(next) else oversized = true
        }
        return if (consumed == 0L) null else ReadLine(bytes.toByteArray(), oversized)
    }

    private class LimitedInputStream(input: InputStream, limit: Long) : FilterInputStream(input) {
        var remaining = limit
            private set
        override fun read(): Int {
            if (remaining <= 0) return -1
            val value = `in`.read()
            if (value >= 0) remaining--
            return value
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (remaining <= 0) return -1
            val count = `in`.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
            if (count > 0) remaining -= count
            return count
        }
    }

    private class CountingOutputStream(output: OutputStream) : FilterOutputStream(output) {
        var count = 0L
            private set
        override fun write(b: Int) { out.write(b); count++; check(count <= MAX_EXPORT_BYTES) { "EXPORT_TEMP_LIMIT" } }
        override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); count += len; check(count <= MAX_EXPORT_BYTES) { "EXPORT_TEMP_LIMIT" } }
    }

    private fun checkActive(cancelled: AtomicBoolean) { check(!cancelled.get() && !Thread.currentThread().isInterrupted) { "CANCELLED" } }
    private fun safeCallback(callback: (ObservationExportResult) -> Unit, result: ObservationExportResult) {
        try { callback(result) } catch (_: Exception) { result.file?.delete() }
    }
    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    companion object {
        private val PROCESS_ACTIVE = AtomicBoolean(false)
        private val PROCESS_ID = UUID.randomUUID().toString()
        private const val MAX_EXPORT_BYTES = 64L * 1024 * 1024
        private const val MAX_EVENT_LINE_BYTES = ObservationCodec.MAX_EVENT_BYTES
        private const val MAX_ATTACHMENT_ENTRIES = 1024
        private const val MAX_INDEX_RECORDS = 10_000
        private const val MAX_EXPORTED_EVENTS = 100_000
    }
}
