package com.freedom.observation.export

import com.freedom.observation.api.ObservationExportResult
import com.freedom.observation.api.ObservationExportStatus
import com.freedom.observation.api.ObservationStats
import com.freedom.observation.api.ObservationRecovery
import java.nio.charset.StandardCharsets
import com.freedom.observation.event.AttachmentAvailability
import com.freedom.observation.event.ObservationCodec
import com.freedom.observation.event.ObservationEvent
import com.freedom.observation.event.ObservationNature
import com.freedom.observation.storage.ObservationStore
import java.io.BufferedOutputStream
import java.io.File
import java.io.FilterOutputStream
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Single bounded background ZIP exporter over a length-frozen persisted snapshot. */
internal class ObservationExporter(
    private val root: File,
    private val store: ObservationStore
) {
    @Volatile private var worker: Thread? = null
    private val closed = AtomicBoolean(false)

    data class Handle(
        val cancel: () -> Unit
    )

    fun start(
        stats: ObservationStats,
        recovery: List<ObservationRecovery>,
        onSaved: (Map<String, ObservationStore.ExportCutoff>) -> Boolean,
        callback: (ObservationExportResult) -> Unit
    ): Handle {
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
                snapshots = store.snapshotSessions()
                val exportDir = File(root.canonicalFile, "export")
                if (!exportDir.exists() && !exportDir.mkdirs()) error("EXPORT_STORAGE_UNAVAILABLE")
                require(
                    exportDir.isDirectory &&
                        exportDir.canonicalFile.parentFile == root.canonicalFile &&
                        exportDir.canonicalFile.name == "export"
                )
                exportDir.listFiles().orEmpty().filter { it.name.startsWith("export-") }.forEach { file ->
                    if (!file.name.startsWith("export-$PROCESS_ID-") || file.name.endsWith(".partial"))
                        check(file.delete() || !file.exists()) { "EXPORT_CLEANUP_FAILED" }
                }
                if (exportDir.listFiles().orEmpty().any { it.name.startsWith("export-$PROCESS_ID-") && it.name.endsWith(".zip") })
                    error("EXPORT_ARTIFACT_PENDING")
                checkActive(cancelled)
                temporary = File(exportDir, "export-$PROCESS_ID-${UUID.randomUUID()}.zip.partial")
                finished = File(exportDir, temporary!!.name.removeSuffix(".partial"))
                val exported = writeArchive(temporary!!, snapshots, stats, recovery, cancelled)
                check(!cancelled.get() && !Thread.currentThread().isInterrupted) { "CANCELLED" }
                if (temporary!!.length() > MAX_EXPORT_BYTES) error("EXPORT_TEMP_LIMIT")
                if (finished!!.exists() || !temporary!!.renameTo(finished!!)) error("EXPORT_PUBLISH_FAILED")
                val confirmed = AtomicBoolean(false)
                result = ObservationExportResult(ObservationExportStatus.SUCCESS, finished, savedAction = {
                    confirmed.compareAndSet(false, true) && exported != null &&
                        runCatching { onSaved(exported) }.getOrDefault(false)
                })
                temporary = null
            } catch (error: Exception) {
                temporary?.delete()
                finished?.delete()
                val code = when {
                    cancelled.get() || Thread.currentThread().isInterrupted || error.message == "CANCELLED" -> "CANCELLED"
                    error.message in setOf("EXPORT_TEMP_LIMIT", "EXPORT_ARTIFACT_PENDING", "EXPORT_CLEANUP_FAILED",
                        "UNSUPPORTED_ARCHIVE_FORMAT") -> error.message!!
                    else -> "EXPORT_FAILED"
                }
                result = ObservationExportResult(
                    when (code) {
                        "CANCELLED" -> ObservationExportStatus.CANCELLED
                        "EXPORT_ARTIFACT_PENDING" -> ObservationExportStatus.BUSY
                        else -> ObservationExportStatus.FAILED
                    },
                    reason = code
                )
            } finally {
                snapshots.forEach { runCatching { it.close() } }
                worker = null
                PROCESS_ACTIVE.set(false)
            }
            safeCallback(callback, result)
        }, "Freedom-Observation-Export").apply { isDaemon = true }
        worker = thread
        try {
            thread.start()
        } catch (_: Exception) {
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

    fun cancel() {
        closed.set(true);
        worker?.let(::stop)
    }

    private fun stop(thread: Thread) {
        thread.interrupt()
    }

    private data class FileDigest(
        val path: String,
        val bytes: Long,
        val sha256: String
    )

    private data class AttachmentRef(
        val event: ObservationEvent,
        val id: String,
        val path: String,
        val size: Long
    )

    private data class SessionRange(
        val sessionId: String,
        var first: Long? = null,
        var last: Long? = null,
        var firstWall: Long? = null,
        var lastWall: Long? = null,
        var count: Int = 0,
        var occurrenceCount: Long = 0L
    )

    private fun writeArchive(
        output: File,
        snapshots: List<ObservationStore.SnapshotFile>,
        stats: ObservationStats,
        recovery: List<ObservationRecovery>,
        cancelled: AtomicBoolean
    ): Map<String, ObservationStore.ExportCutoff>? {
        val digests = ArrayList<FileDigest>()
        val ranges = snapshots.associate { it.sessionId to SessionRange(it.sessionId) }
        val eventGroups = HashMap<String, MutableMap<String, String>>()
        val emitted = HashMap<String, MutableSet<String>>()
        var indexedCount = 0
        var indexLimited = false
        val attachmentRefs = LinkedHashMap<String, AttachmentRef>()
        var attachmentBytes = 0L
        var corruptCount = 0
        var attachmentsMissing = 0
        var payloadOmitted = false
        var evidenceReferencesMissing = 0
        val crossArchiveReferences = LinkedHashMap<String, MutableSet<String>>()
        var referenceIndexLimited = 0
        // Export-local projection of actual evidence, including sealed sessions.
        val missingSceneResults = LinkedHashMap<String, Int>()
        val openFaultGroups = HashSet<String>()
        val missingSceneParentIds = LinkedHashSet<String>()
        for (snapshot in snapshots) {
            val ids = eventGroups.getOrPut(snapshot.sessionId) { HashMap() }
            for (line in snapshot.records(check = { checkActive(cancelled) }, corrupt = { corruptCount++ })) {
                if (indexedCount >= MAX_EXPORTED_EVENTS) { indexLimited = true; continue }
                val event = line.event
                if (ids.putIfAbsent(event.eventId, line.archiveGroup) != null) {
                    corruptCount++
                    continue
                }
                indexedCount++
                if (event.nature == ObservationNature.FAULT) {
                    if (snapshot.sessionId == stats.processSessionId && !snapshot.sealed)
                        openFaultGroups.add(line.archiveGroup)
                    val expected = when (event.attributes["scene_state"]) {
                        "REQUESTED" -> 3
                        "CAPTURE_BUSY_SCREENSHOT" -> 2
                        "CAPTURE_BUSY_NODES" -> 1
                        else -> 0
                    }
                    if (expected != 0) missingSceneResults[line.archiveGroup] = expected
                } else if (event.eventType == "PAGE_FAULT_SCENE" &&
                    line.archiveGroup == "faults/${event.correlation.parentEventId}" &&
                    event.attributes["scene_state"] == "FINISHED") {
                    val bit = when (event.attributes["scene_part"]) {
                        "SCREENSHOT" -> 1
                        "NODES" -> 2
                        else -> 0
                    }
                    missingSceneResults[line.archiveGroup]?.let { expected ->
                        val remaining = expected and bit.inv()
                        if (remaining == 0) missingSceneResults.remove(line.archiveGroup)
                        else missingSceneResults[line.archiveGroup] = remaining
                    }
                }
            }
            snapshot.rewind()
        }
        val totalBytes = CountingOutputStream(BufferedOutputStream(output.outputStream()))
        val groups = (setOf("normal") + snapshots.flatMap { it.archiveGroups }).sortedWith(compareBy<String> { it != "normal" }.thenBy { it })
        val retainedGroups = LinkedHashSet<String>()
        ZipOutputStream(totalBytes).use { zip ->
            for (group in groups) {
                digests += writeEntry(zip, "$group/events.jsonl") { entry ->
                    snapshots.filter { group in it.archiveGroups }.forEach { snapshot ->
                        checkActive(cancelled)
                        val ids = eventGroups.getValue(snapshot.sessionId)
                        val seen = emitted.getOrPut(snapshot.sessionId) { HashSet() }
                        for (line in snapshot.records(check = { checkActive(cancelled) }, archiveGroup = group)) {
                            val decoded = line.event
                            if (decoded.eventId in ids && !seen.add(decoded.eventId)) {
                                corruptCount++
                                continue
                            }
                            // Resolve actual parent and process START references against this snapshot.
                            val evidenceReference = when {
                                decoded.eventType == "PAGE_FAULT_SCENE" -> decoded.correlation.parentEventId
                                decoded.nature == ObservationNature.FAULT -> decoded.attributes["obs_fault_process"]
                                else -> null
                            }
                            evidenceReference?.let { id ->
                                val owner = ids[id]
                                if (owner == null) {
                                    if (id != "NOT_AVAILABLE" && indexLimited) referenceIndexLimited++
                                    else {
                                        evidenceReferencesMissing++
                                        if (decoded.eventType == "PAGE_FAULT_SCENE")
                                            missingSceneParentIds.add(id)
                                    }
                                } else if (owner != group) {
                                    crossArchiveReferences.getOrPut(group) { LinkedHashSet() }.add(owner)
                                }
                            }
                            val event = decoded.copy(
                                attachments = decoded.attachments.map { item ->
                                    if (item.availability != AttachmentAvailability.AVAILABLE) item
                                    else {
                                        checkActive(cancelled)
                                        val bytes = store.readAttachment(decoded, item.attachmentId)
                                        if (bytes == null) {
                                            payloadOmitted = true
                                            item.copy(availability = AttachmentAvailability.CORRUPT,
                                                missingReason = "ATTACHMENT_MISSING_OR_HASH_MISMATCH")
                                        } else {
                                            val identity = item.attachmentId
                                            val key = MessageDigest.getInstance("SHA-256").digest(
                                                "${decoded.processSessionId}:$identity:${item.sha256!!.lowercase(java.util.Locale.ROOT)}"
                                                    .toByteArray(Charsets.UTF_8)
                                            ).toHex()
                                            val name = when {
                                                item.attachmentId == "node-tree" && item.mediaType == "application/json" -> "node-tree-$key.json"
                                                item.attachmentId == "screenshot" && item.mediaType == "image/jpeg" -> "screenshot-$key.jpg"
                                                else -> "$key.bin"
                                            }
                                            val path = "$group/attachments/$name"
                                            if (path in attachmentRefs) item.copy(path = path)
                                            else if (attachmentRefs.size >= MAX_ATTACHMENT_ENTRIES ||
                                                attachmentBytes + bytes.size > MAX_EXPORT_BYTES
                                            ) {
                                                payloadOmitted = true
                                                item.copy(availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = "EXPORT_ATTACHMENT_LIMIT")
                                            } else {
                                                attachmentRefs[path] = AttachmentRef(decoded, item.attachmentId, path, bytes.size.toLong())
                                                attachmentBytes += bytes.size
                                                item.copy(path = path)
                                            }
                                        }
                                    }
                                }
                            )
                            if (event == decoded) {
                                entry.write(line.bytes);
                                entry.write('\n'.code)
                            } else entry.write(ObservationCodec.encodeLine(event))
                            ranges.getValue(snapshot.sessionId).apply {
                                val firstOccurrence = event.repeat?.firstSequence ?: event.sequence
                                if (first == null || firstOccurrence < first!!) {
                                    first = firstOccurrence
                                    firstWall = event.repeat?.firstWallTimeMillis ?: event.wallTimeMillis
                                }
                                if (last == null || event.sequence > last!!) {
                                    last = event.sequence
                                    lastWall = event.wallTimeMillis
                                }
                                count++
                                occurrenceCount += event.repeat?.count?.toLong() ?: 1L
                            }
                            attachmentsMissing += event.attachments.count { it.availability.name != "AVAILABLE" }
                        }
                    }
                }
            }
            for (ref in attachmentRefs.values) {
                checkActive(cancelled)
                val bytes = store.readAttachment(ref.event, ref.id)
                    ?: error("ATTACHMENT_CHANGED_DURING_EXPORT")
                require(bytes.size.toLong() == ref.size)
                digests += writeEntry(zip, ref.path) { it.write(bytes) }
            }
            missingSceneResults.keys.filterTo(retainedGroups) { it in openFaultGroups }
            // A retained fault can reference an already stored process in another group.
            // Keep actual fault owners in this cleanup only; never pin the entire normal archive.
            val remaining = java.util.ArrayDeque(retainedGroups)
            while (remaining.isNotEmpty()) {
                crossArchiveReferences[remaining.removeFirst()].orEmpty().forEach { owner ->
                    if (owner.startsWith("faults/") && retainedGroups.add(owner)) remaining.addLast(owner)
                }
            }
            val manifest = manifestJson(
                snapshots, ranges.values.toList(), digests, corruptCount,
                evidenceReferencesMissing, referenceIndexLimited, attachmentsMissing, crossArchiveReferences, stats, recovery,
                missingSceneResults, missingSceneParentIds, retainedGroups
            )
            digests += writeEntry(zip, "manifest.json") { it.write(manifest.toByteArray(StandardCharsets.UTF_8)) }
            checkActive(cancelled)
        }
        check(totalBytes.count <= MAX_EXPORT_BYTES) { "EXPORT_TEMP_LIMIT" }
        verifyArchive(output, digests, cancelled)
        // A successful archive may explicitly report missing evidence. Do not purge data
        // whose originally available bytes or event records were not actually exported.
        if (corruptCount > 0 || payloadOmitted || indexLimited) return null
        val cutoffs = ranges.values.filter { it.last != null }.associate {
            it.sessionId to ObservationStore.ExportCutoff(requireNotNull(it.last),
                eventGroups.getValue(it.sessionId).filterValues { group -> group !in retainedGroups })
        }.toMutableMap()
        recovery.filter { it.recoveredEvents == 0 && it.corruptLines == 0 &&
            it.state in setOf(com.freedom.observation.api.ObservationExitState.EMPTY,
                com.freedom.observation.api.ObservationExitState.EVENT_FILE_MISSING)
        }.forEach { cutoffs.putIfAbsent(it.sessionId, ObservationStore.ExportCutoff()) }
        return cutoffs
    }

    private fun writeEntry(
        zip: ZipOutputStream,
        name: String,
        write: (OutputStream) -> Unit
    ): FileDigest {
        require(!name.startsWith('/') && !name.split('/').any { it == ".." })
        val digest = MessageDigest.getInstance("SHA-256")
        var bytes = 0L
        zip.putNextEntry(ZipEntry(name))
        val output = object : FilterOutputStream(DigestOutputStream(zip, digest)) {
            override fun write(b: Int) {
                out.write(b);
                bytes++
            }

            override fun write(
                b: ByteArray,
                off: Int,
                len: Int
            ) {
                out.write(b, off, len);
                bytes += len
            }

            override fun close() {
                flush()
            }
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
        crossArchiveReferences: Map<String, Set<String>>,
        stats: ObservationStats,
        recovery: List<ObservationRecovery>,
        missingSceneResults: Map<String, Int>,
        missingSceneParentIds: Set<String>,
        retainedGroups: Set<String>
    ): String =
        ObservationCodec.encodeJson(
            linkedMapOf(
                "formatVersion" to 4,
                "exportedAtMillis" to System.currentTimeMillis(),
                "exportTimeZone" to java.util.TimeZone.getDefault().id,
                "files" to files.map { mapOf("path" to it.path, "bytes" to it.bytes, "sha256" to it.sha256) },
                "sessions" to snapshots.map { snapshot ->
                    val range = ranges.first { it.sessionId == snapshot.sessionId }
                    mapOf(
                        "sessionId" to snapshot.sessionId, "sealed" to snapshot.sealed, "snapshotBytes" to snapshot.byteLimit,
                        "firstSequence" to range.first, "lastSequence" to range.last, "firstWallTimeMillis" to range.firstWall,
                        "lastWallTimeMillis" to range.lastWall, "eventCount" to range.count,
                        "occurrenceCount" to range.occurrenceCount, "lossCheckpoint" to snapshot.losses,
                        "lossCheckpointScope" to "SESSION_CUMULATIVE_AT_LAST_CHECKPOINT",
                        "lossCheckpointVersion" to snapshot.losses?.let { 3 }
                    )
                },
                "startupRecovery" to recovery.map { report ->
                    mapOf("sessionId" to report.sessionId, "state" to report.state.name,
                        "recoveredEvents" to report.recoveredEvents, "corruptLines" to report.corruptLines,
                        "missingReason" to report.missingReason)
                },
                "corruptLines" to corrupt, "missingEvidenceReferences" to missingEvidenceReferences,
                "referenceIndexLimitedParents" to referenceIndexLimited,
                // One event remains authoritative in one group; follow its real parent or process START ID.
                "crossArchiveEvidenceGroups" to crossArchiveReferences.mapValues { it.value.sorted() },
                "missingSceneResults" to missingSceneResults.mapValues { (_, bits) ->
                    listOfNotNull("SCREENSHOT".takeIf { bits and 1 != 0 }, "NODES".takeIf { bits and 2 != 0 })
                },
                "missingSceneParentIds" to missingSceneParentIds.sorted(),
                "retainedFaultGroupsWithMissingSceneResults" to retainedGroups.filter { it in missingSceneResults }.sorted(),
                "retainedArchiveGroupsForCleanup" to retainedGroups.sorted(),
                // The live counters describe only the process which requested
                // this export, not a sum over historical sessions in the ZIP.
                "lostScope" to "CURRENT_PROCESS_AT_EXPORT_REQUEST",
                "lostProcessSessionId" to stats.processSessionId,
                "lost" to mapOf(
                    "queueDrops" to stats.queueDrops, "storageDrops" to stats.storageDrops,
                    "persistenceFailures" to stats.persistenceFailures, "internalFailures" to stats.internalFailures,
                    "invalidInputs" to stats.invalidInputs, "historyEvictions" to stats.historyEvictions,
                    "attachmentFailures" to stats.attachmentFailures,
                    "sceneProcessingDrops" to stats.sceneProcessingDrops
                ),
                "retired" to mapOf(
                    "normalLogRetired" to stats.normalLogRetired, "normalHistoryRetired" to stats.normalHistoryRetired,
                    "normalCycleRetired" to stats.normalCycleRetired
                ),
                "performanceScope" to "CURRENT_PROCESS_AT_EXPORT_REQUEST",
                "performanceProcessSessionId" to stats.processSessionId,
                "performance" to mapOf(
                    "eventQueueDepth" to stats.queueDepth, "eventQueueHighWater" to stats.queueHighWater,
                    "eventQueueCapacity" to stats.eventQueueCapacity,
                    "queuedAndInFlightAttachmentBytes" to stats.queuedAttachmentBytes,
                    "recentEventBytes" to stats.recentBytes,
                    "managedHeapUsedBytes" to stats.managedHeapUsedBytes,
                    "managedHeapCommittedBytes" to stats.managedHeapCommittedBytes,
                    "managedHeapMaxBytes" to stats.managedHeapMaxBytes
                ),
                "storageUsageScope" to "ARCHIVE_CAPACITY_ACCOUNTING_AT_MANIFEST_CREATION",
                "storageUsage" to store.storageUsage(),
                "unavailableAttachments" to attachmentsMissing,
                "lossCheckpointColumns" to listOf(
                    "queueDrops", "invalidInputs", "internalFailures", "persistenceFailures",
                    "storageDrops", "historyEvictions", "normalCycleRetired", "attachmentFailures", "sceneProcessingDrops",
                    "normalLogRetired", "normalHistoryRetired"
                ),
                "lossCheckpointSemantics" to mapOf(
                    "3" to "LOSS_AND_RETENTION_SEPARATED",
                    "historyEvictions" to "FAULT_AND_RECOVERY_ARCHIVE_EVICTION_LOSS",
                    "normalLogRetired" to "ROLLING_LOG_OCCURRENCES",
                    "normalHistoryRetired" to "ROLLING_PHYSICAL_PARTS",
                    "normalCycleRetired" to "NORMAL_SAMPLE_OCCURRENCES"
                ),
                "missing" to if (attachmentsMissing > 0) listOf("unavailable_attachment_references") else emptyList<String>()
            )
        ) + "\n"

    private fun verifyArchive(
        file: File,
        expected: List<FileDigest>,
        cancelled: AtomicBoolean
    ) {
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
                        digest.update(buffer, 0, read);
                        count += read
                    }
                }
                require(count == item.bytes && digest.digest().toHex() == item.sha256)
            }
        }
    }

    private class CountingOutputStream(
        output: OutputStream
    ) : FilterOutputStream(output) {
        var count = 0L
            private set

        override fun write(b: Int) {
            out.write(b);
            count++;
            check(count <= MAX_EXPORT_BYTES) { "EXPORT_TEMP_LIMIT" }
        }

        override fun write(
            b: ByteArray,
            off: Int,
            len: Int
        ) {
            out.write(b, off, len);
            count += len;
            check(count <= MAX_EXPORT_BYTES) { "EXPORT_TEMP_LIMIT" }
        }
    }

    private fun checkActive(cancelled: AtomicBoolean) {
        check(!cancelled.get() && !Thread.currentThread().isInterrupted) { "CANCELLED" }
    }

    private fun safeCallback(
        callback: (ObservationExportResult) -> Unit,
        result: ObservationExportResult
    ) {
        try {
            callback(result)
        } catch (_: Exception) {
            result.file?.delete()
        }
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    companion object {
        private val PROCESS_ACTIVE = AtomicBoolean(false)
        private val PROCESS_ID = UUID.randomUUID().toString()
        private const val MAX_EXPORT_BYTES = 64L * 1024 * 1024
        private const val MAX_ATTACHMENT_ENTRIES = 1024
        private const val MAX_EXPORTED_EVENTS = 100_000
    }
}
