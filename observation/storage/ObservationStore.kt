package com.freedom.observation.storage

import com.freedom.observation.api.Observation
import com.freedom.observation.api.ObservationExitState
import com.freedom.observation.api.ObservationRecovery
import com.freedom.observation.api.ObservationStats
import com.freedom.observation.event.*
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.PriorityQueue
import java.util.concurrent.atomic.AtomicBoolean

/** One writer; files are retention units, never rewritten to reclaim space. */
internal class ObservationStore(
    private val rootPath: File
) {
    data class Line(
        val event: ObservationEvent,
        val bytes: ByteArray
    )

    class Part(
        file: File,
        val limit: Long
    ) : java.io.Closeable {
        private val input = BufferedInputStream(FileInputStream(file))
        private var remaining = limit
        private var previous = 0L

        fun next(
            sessionId: String,
            prefixOnly: Boolean,
            check: () -> Unit,
            corrupt: () -> Unit
        ): Line? {
            while (remaining > 0) {
                check()
                val bytes = ByteArrayOutputStream()
                var oversized = false
                while (remaining > 0) {
                    if (remaining % 4096L == 0L) check()
                    val value = input.read()
                    if (value < 0) {
                        remaining = 0;
                        corrupt();
                        return null
                    }
                    remaining--
                    if (value == '\n'.code) break
                    if (bytes.size() < ObservationCodec.MAX_EVENT_BYTES) bytes.write(value) else oversized = true
                }
                val raw = bytes.toByteArray()
                val event = if (oversized) null else runCatching {
                    ObservationCodec.decode(String(raw, Charsets.UTF_8))
                }.getOrNull()
                if (event != null && event.processSessionId == sessionId && event.sequence > previous) {
                    previous = event.sequence
                    return Line(event, raw)
                }
                corrupt()
                if (prefixOnly) return null
            }
            return null
        }

        override fun close() = input.close()
    }

    class SnapshotFile(
        val sessionId: String,
        private val parts: List<Part>,
        val sealed: Boolean,
        val losses: List<Long>?,
        private val release: () -> Unit
    ) : java.io.Closeable {
        private val closed = AtomicBoolean(false)
        val byteLimit = parts.sumOf { it.limit }

        /** Merge one head per ordered file, not all events in memory. No JSON parsing on the eviction path. */
        fun records(
            prefixOnly: Boolean = false,
            check: () -> Unit = {},
            corrupt: () -> Unit = {}
        ): Sequence<Line> =
            sequence {
                val heads = PriorityQueue<Pair<Line, Part>>(compareBy { it.first.event.sequence })
                for (part in parts) part.next(sessionId, prefixOnly, check, corrupt)?.let { heads.add(it to part) }
                var previous = 0L
                while (heads.isNotEmpty()) {
                    check()
                    val (line, part) = heads.remove()
                    if (line.event.sequence > previous) {
                        previous = line.event.sequence
                        yield(line)
                    } else corrupt()
                    part.next(sessionId, prefixOnly, check, corrupt)?.let { heads.add(it to part) }
                }
            }

        override fun close() {
            if (closed.compareAndSet(false, true)) try {
                parts.forEach { runCatching { it.close() } }
            } finally {
                release()
            }
        }
    }

    sealed class AppendResult {
        object Written : AppendResult()

        object BudgetReached : AppendResult()

        object Failed : AppendResult()

        data class Rolled(
            val droppedNormalEvents: Int
        ) : AppendResult()

        data class FailedAfterRoll(
            val droppedNormalEvents: Int
        ) : AppendResult()
    }

    private data class Segment(
        var file: File,
        var count: Int = 0,
        var bytes: Long = 0,
        var lastSequence: Long = 0
    )

    private data class ActiveCycle(
        val loss: String,
        val segment: Segment,
        var valid: Boolean = true
    )

    private val root by lazy { rootPath.canonicalFile }
    private val sessionsRoot by lazy { File(root, "sessions") }
    private var current: File? = null
    private var writable = true
    private var normalBytes = 0L
    private var importantBytes = 0L
    private var attachmentBytes = 0L
    private var historyBytes = 0L
    private var partCount = 0
    private val ordinary = ArrayDeque<Segment>()
    private var importantTail: Segment? = null
    private val recentFiles = LinkedHashMap<String, Segment>()
    private val activeCycles = LinkedHashMap<Pair<String, String>, ActiveCycle>()
    private val completedCycles = HashMap<String, MutableSet<File>>()
    private val snapshotPins = HashMap<String, Int>()
    private val retired = LinkedHashSet<File>()

    @Volatile private var historyEvictions = 0L

    @Volatile private var cycleDrops = 0L

    @Volatile private var attachmentFailures = 0L
    private var lastLossCheckpoint: String? = null

    fun retentionLosses(): Triple<Long, Long, Long> = Triple(historyEvictions, cycleDrops, attachmentFailures)

    @Synchronized fun openSession(sessionId: String): List<ObservationRecovery> {
        require(SESSION_ID.matches(sessionId))
        check(current == null)
        if (!sessionsRoot.exists()) check(sessionsRoot.mkdirs())
        require(
            sessionsRoot.isDirectory &&
                sessionsRoot.canonicalFile.parentFile == root &&
                sessionsRoot.canonicalFile.name == "sessions"
        )
        historyBytes = sessions().sumOf(::directoryBytes)
        partCount = sessions().sumOf { eventFiles(it).size }
        check(makeRoom(0, reserveSession = true))
        val reports = ArrayList<ObservationRecovery>()
        for (directory in sessions().sortedBy { it.lastModified() }) {
            val files = eventFiles(directory)
            var valid = 0
            var corrupt = 0
            var crash = false
            var unreadable = false
            try {
                snapshot(directory).use { snap ->
                    for (line in snap.records(prefixOnly = true, corrupt = { corrupt++ })) {
                        val event = line.event
                        if (event.component == "app.uncaught" &&
                            event.eventType == "thread.uncaught" &&
                            event.exception?.failureClass == ObservationFailureClass.CRASH
                        ) crash = true
                        valid++
                    }
                }
            } catch (_: Exception) {
                unreadable = true
            }
            val state = when {
                unreadable -> ObservationExitState.UNREADABLE
                corrupt > 0 -> ObservationExitState.CORRUPT_TAIL
                files.isEmpty() && !File(directory, FORMAT).isFile -> ObservationExitState.EVENT_FILE_MISSING
                valid == 0 -> ObservationExitState.EMPTY
                crash -> ObservationExitState.CRASH
                !File(directory, SEALED).isFile -> ObservationExitState.UNKNOWN_EXIT
                else -> ObservationExitState.NORMAL
            }
            reports += ObservationRecovery(
                directory.name, state, valid, corrupt,
                when (state) {
                    ObservationExitState.UNREADABLE -> "EVENT_FILE_UNREADABLE"
                    ObservationExitState.EVENT_FILE_MISSING -> "EVENT_FILE_MISSING"
                    ObservationExitState.EMPTY -> "EMPTY_EVENT_FILE"
                    ObservationExitState.CORRUPT_TAIL -> "CORRUPT_JSONL_TAIL"
                    else -> null
                }
            )
            // Only published, complete cycle files are candidates. No history event scan is needed for replacement.
            files.filter { it.name.startsWith("done-") && it.isFile }.sortedBy { it.lastModified() }.forEach { file ->
                completedCycles.getOrPut(file.name.split('-')[2]) { LinkedHashSet() }.add(file)
            }
        }
        val directory = checkedFile(sessionsRoot, File(sessionsRoot, sessionId))
        check(!directory.exists() && directory.mkdirs()) { "SESSION_ALREADY_EXISTS" }
        current = directory
        ordinary.clear();
        importantTail = null
        recentFiles.clear();
        activeCycles.clear()
        normalBytes = 0;
        importantBytes = 0;
        attachmentBytes = 0
        writable = true;
        lastLossCheckpoint = null
        writeMarker(File(directory, FORMAT), "segments-v1\n")
        writeMarker(File(directory, OPEN), "open\n")
        historyBytes = sessions().sumOf(::directoryBytes)
        return reports
    }

    /** Normal segments are promoted in place when referenced, with their original IDs and sequence. */
    @Synchronized fun prepareCycle(
        input: ObservationEvent,
        normal: Boolean = true
    ): ObservationEvent {
        var event = input
        val incident = event.incident
        val round = cycleKey(event)?.let(activeCycles::get)
        if (incident != null || (!normal && round != null)) {
            val refs = incident?.evidenceEventIds.orEmpty().filter { it != event.eventId }
            var unavailable = refs.any { recentFiles[it] == null }
            val segments = (refs.mapNotNull(recentFiles::get) + listOfNotNull(round?.segment)).distinct()
            for (segment in segments) {
                if (!segment.file.isFile) {
                    unavailable = true;
                    continue
                }
                if (segment.file.name.startsWith("frozen-") || segment.file.name.startsWith("important-")) continue
                if (!makeImportantRoom(segment.bytes + ObservationCodec.MAX_EVENT_BYTES + 1, protected = segments.map { it.file }.toSet())) {
                    unavailable = true
                    continue
                }
                val priorFile = segment.file
                if (!runCatching { rename(segment, "frozen-" + priorFile.name.substringAfterLast('-')) }.getOrDefault(false)) {
                    unavailable = true
                    continue
                }
                ordinary.remove(segment)
                activeCycles.values.filter { it.segment === segment }.forEach { it.valid = false }
                retired.remove(priorFile)
                completedCycles.values.forEach { it.remove(priorFile) }
                completedCycles.entries.removeAll { it.value.isEmpty() }
                normalBytes -= segment.bytes
                importantBytes += segment.bytes
            }
            if (unavailable && incident == null) event = event.copy(attributes = event.attributes + ("obs_cycle_commit" to "FREEZE_INCOMPLETE"))
            if (unavailable && incident != null) event = event.copy(
                incident = incident.copy(
                    captureState = ObservationCaptureState.PARTIAL,
                    missingReason = "EVIDENCE_FREEZE_LIMIT"
                )
            )
        }
        val key = cycleKey(event) ?: return event
        if (event.attributes["obs_cycle_phase"] != "COMPLETE") return event
        val track = activeCycles[key]
        val valid = track != null &&
            track.valid &&
            track.loss == event.attributes["obs_cycle_loss"] &&
            normal &&
            event.result == ObservationResult.SUCCESS &&
            isNormal(event)
        return event.copy(attributes = event.attributes + ("obs_cycle_commit" to if (valid) "VALID" else "INCOMPLETE"))
    }

    @Synchronized fun append(
        event: ObservationEvent,
        normal: Boolean,
        bytes: ByteArray = ObservationCodec.encodeLine(event)
    ): AppendResult {
        val directory = current ?: return AppendResult.Failed
        if (!writable || bytes.size - 1 > ObservationCodec.MAX_EVENT_BYTES) return AppendResult.Failed
        var dropped = 0

        fun rejected() = if (dropped > 0) AppendResult.FailedAfterRoll(dropped) else AppendResult.BudgetReached
        return try {
            val key = cycleKey(event)
            val phase = event.attributes["obs_cycle_phase"]
            val tracked = key?.let(activeCycles::get)
            val frozenRound = tracked?.segment?.file?.name?.startsWith("frozen-") == true
            val ordinaryEvent = normal && isNormal(event) && !frozenRound
            val cycle = if (ordinaryEvent) tracked?.takeIf {
                it.valid &&
                    it.segment.file.name
                        .startsWith("cycle-")
            } else null
            val start = ordinaryEvent && phase == "START" && key != null && tracked == null && activeCycles.size < MAX_CYCLE_KINDS
            val segment = when {
                !ordinaryEvent -> importantTail?.takeIf {
                    event.attachments.isEmpty() && it.file.isFile && it.bytes + bytes.size <= SEGMENT_BYTES &&
                        importantBytes + attachmentBytes + bytes.size <= IMPORTANT_BUDGET
                } ?: Segment(checkedFile(directory, File(directory, "important-${number(event.sequence)}.jsonl")))
                cycle != null -> cycle.segment
                start -> Segment(checkedFile(directory, File(directory, "cycle-${kindHash(key!!.first)}-${number(event.sequence)}.jsonl")))
                else -> ordinary.peekLast()?.takeIf { it.bytes + bytes.size <= SEGMENT_BYTES }
                    ?: Segment(checkedFile(directory, File(directory, "normal-${number(event.sequence)}.jsonl")))
            }
            val newPart = !segment.file.exists()
            if (ordinaryEvent) {
                while (normalBytes + bytes.size > NORMAL_BUDGET ||
                    (newPart && eventFiles(directory).size >= MAX_PARTS_PER_SESSION - 1)
                ) {
                    val victim =
                        ordinary.filter { it !== segment }.minByOrNull { it.file.name.substringAfterLast('-') } ?: return rejected()
                    if (pinned(directory) || !deletePart(victim.file)) return rejected()
                    ordinary.remove(victim)
                    normalBytes -= victim.bytes
                    dropped += victim.count
                }
            } else if (!makeImportantRoom(bytes.size.toLong(), newPart, protected = incidentFiles(event) + listOfNotNull(tracked?.segment?.file) + segment.file)) return rejected()
            if (!makeRoom(bytes.size.toLong(), newPart = newPart)) return rejected()
            if (newPart && eventFiles(directory).size >= MAX_PARTS_PER_SESSION) return rejected()
            FileOutputStream(segment.file, true).use { output ->
                output.write(bytes)
                // Per-record sync for important/cycle completion, otherwise each segment every 32 records.
                if (!ordinaryEvent || phase == "COMPLETE" || (segment.count + 1) % 32 == 0) output.fd.sync()
            }
            if (newPart) partCount++
            segment.count++
            segment.lastSequence = event.sequence
            segment.bytes += bytes.size
            historyBytes += bytes.size
            if (ordinaryEvent) {
                normalBytes += bytes.size
                if (start) activeCycles[key!!] = ActiveCycle(event.attributes["obs_cycle_loss"].orEmpty(), segment)
                else if (cycle == null && segment !in ordinary) ordinary.addLast(segment)
            } else {
                importantBytes += bytes.size
                importantTail = if (event.attachments.isEmpty()) segment else null
            }
            recentFiles[event.eventId] = segment
            while (recentFiles.size > 4096) recentFiles.remove(recentFiles.keys.first())
            if (dropped > 0) AppendResult.Rolled(dropped) else AppendResult.Written
        } catch (_: Exception) {
            writable = false
            if (dropped > 0) AppendResult.FailedAfterRoll(dropped) else AppendResult.Failed
        }
    }

    @Synchronized fun noteCycle(
        event: ObservationEvent,
        written: Boolean
    ) {
        val key = cycleKey(event) ?: return
        val track = activeCycles[key] ?: return
        val phase = event.attributes["obs_cycle_phase"]
        track.valid = track.valid &&
            written &&
            isNormal(event) &&
            (phase == "STEP" || event.result == ObservationResult.SUCCESS) &&
            track.loss == event.attributes["obs_cycle_loss"] &&
            track.segment.lastSequence == event.sequence &&
            (phase != "START" || track.segment.count == 1)
        if (phase != "COMPLETE" && phase != "ABORT" && phase != "DEFERRED") return
        activeCycles.remove(key)
        val segment = track.segment
        if (!segment.file.name.startsWith("cycle-")) return // already frozen as evidence
        if (phase == "COMPLETE" && track.valid && event.attributes["obs_cycle_commit"] == "VALID") {
            // The complete file is synced before atomic publication and before the old sample is retired.
            if (!rename(segment, segment.file.name.replaceFirst("cycle-", "done-${segment.count}-"))) return
            val published = completedCycles.getOrPut(kindHash(key.first)) { LinkedHashSet() }
            for (prior in published.toList()) {
                if (pinned(prior.parentFile!!)) retired.add(prior)
                else if (retireCycle(prior)) published.remove(prior)
            }
            published.add(segment.file)
        } else if (rename(segment, "normal-" + segment.file.name.substringAfterLast('-'))) {
            ordinary.addLast(segment)
        }
    }

    private fun cycleKey(event: ObservationEvent): Pair<String, String>? {
        val kind = event.attributes["obs_cycle_kind"] ?: return null
        return kind to (event.attributes["obs_cycle_id"] ?: return null)
    }

    private fun kindHash(kind: String) = sha256(kind.toByteArray(Charsets.UTF_8))

    private fun number(value: Long) = value.toString().padStart(20, '0')

    private fun rename(
        segment: Segment,
        name: String
    ): Boolean {
        val target = checkedFile(segment.file.parentFile!!, File(segment.file.parentFile, name))
        if (target.exists()) return false
        // Sync the complete prefix before publishing a new retention class.
        FileOutputStream(segment.file, true).use { it.fd.sync() }
        if (!segment.file.renameTo(target)) return false
        segment.file = target
        return true
    }

    private fun retireCycle(file: File): Boolean {
        if (!file.exists()) return true
        val size = file.length()
        val count = file.name.split('-')[1].toLong()
        if (!deletePart(file)) return false
        if (file.parentFile == current) normalBytes -= size
        cycleDrops += count
        return true
    }

    private fun pinned(directory: File) = (snapshotPins[directory.name] ?: 0) > 0

    private fun deletePart(file: File): Boolean {
        if (!file.isFile ||
            !runCatching {
                checkedFile(file.parentFile!!, file);
                true
            }.getOrDefault(false)
        ) return false
        val size = file.length()
        if (!file.delete()) return false
        historyBytes -= size
        partCount--
        return true
    }

    private fun incidentFiles(event: ObservationEvent): Set<File> =
        event.incident?.evidenceEventIds.orEmpty().mapNotNull(recentFiles::get).map { it.file }.toSet()

    /** Under actual capacity pressure, retire the oldest unpinned fault segment and its payloads.
     * Preserve the incoming incident's referenced evidence when possible. No normal cycle can overwrite it. */
    private fun makeImportantRoom(incoming: Long, newPart: Boolean = false, protected: Set<File> = emptySet()): Boolean {
        val directory = current ?: return false
        fun fits() = importantBytes + attachmentBytes + incoming <= IMPORTANT_BUDGET &&
            (!newPart || eventFiles(directory).size < MAX_PARTS_PER_SESSION)
        while (!fits()) {
            if (pinned(directory)) return false
            val victim = eventFiles(directory).filter {
                it.isFile && it !in protected && (it.name.startsWith("important-") || it.name.startsWith("frozen-"))
            }.minByOrNull { it.name.substringAfterLast('-') } ?: return false
            val size = victim.length()
            val payloads = ArrayList<File>()
            try {
                Part(checkedFile(directory, victim), size).use { part ->
                    while (true) {
                        val line = part.next(directory.name, false, {}, { attachmentFailures++ }) ?: break
                        line.event.attachments.filter { it.availability == AttachmentAvailability.AVAILABLE }.forEach {
                            payloads += attachmentFile(directory, line.event.eventId, it.attachmentId)
                        }
                    }
                }
            } catch (_: Exception) {
                // Do not silently retire evidence if its owned attachments cannot be identified.
                attachmentFailures++
                return false
            }
            if (!deletePart(victim)) return false
            importantBytes -= size
            historyEvictions++
            if (importantTail?.file == victim) importantTail = null
            recentFiles.entries.removeAll { it.value.file == victim }
            payloads.distinct().forEach { file ->
                val bytes = file.length()
                if (file.delete()) {
                    attachmentBytes -= bytes
                    historyBytes -= bytes
                } else if (file.exists()) attachmentFailures++
            }
        }
        return true
    }

    /** One capacity gate for session count, bytes and snapshot descriptor bound. */
    private fun makeRoom(
        incoming: Long,
        reserveSession: Boolean = false,
        newPart: Boolean = false,
        refresh: Boolean = false
    ): Boolean {
        val limit = MAX_SESSIONS - if (reserveSession) 1 else 0
        val maxParts = MAX_PARTS - if (newPart) 1 else 0
        if (!reserveSession && !refresh && historyBytes + incoming <= HISTORY_BUDGET - MARKER_RESERVE && partCount <= maxParts) return true
        val directories = sessions().sortedBy { it.lastModified() }
        var count = directories.size
        historyBytes = directories.sumOf(::directoryBytes)
        partCount = directories.sumOf { eventFiles(it).size }

        fun fitsBytes() = historyBytes + incoming <= HISTORY_BUDGET - MARKER_RESERVE && partCount <= maxParts

        fun fits() = count <= limit && fitsBytes()
        if (fits()) return true
        val candidates = directories.filter { it != current && !pinned(it) }
        // Discard ordinary historical segments first; keep fault and last-completed samples preferentially.
        if (!fitsBytes()) {
            for (directory in candidates) for (file in eventFiles(directory).filter {
                it.name.startsWith("normal-") ||
                    it.name.startsWith("cycle-")
            }) {
                if (fitsBytes()) break
                if (deletePart(file)) historyEvictions++
            }
        }
        for (directory in candidates.sortedBy { d ->
            eventFiles(d).any { !it.name.startsWith("normal-") && !it.name.startsWith("cycle-") }
        }) {
            if (fits()) return true
            val size = directoryBytes(directory)
            val parts = eventFiles(directory).size
            val children = directory.listFiles() ?: continue
            // Flat owned storage only; never traverse an unexpected directory or symlink.
            if (children.any { child ->
                    child.isDirectory ||
                        runCatching {
                            checkedFile(directory, child);
                            false
                        }.getOrDefault(true)
                }
            ) continue
            if (children.all { it.delete() } && directory.delete()) {
                count--
                historyBytes -= size
                partCount -= parts
                historyEvictions++
                completedCycles.values.forEach { files -> files.removeAll { it.parentFile == directory } }
                completedCycles.entries.removeAll { it.value.isEmpty() }
                retired.removeAll { it.parentFile == directory }
            }
        }
        return fits()
    }

    @Synchronized fun checkpointLosses(stats: ObservationStats) {
        val directory = current ?: return
        val payload = listOf(
            stats.queueDrops, stats.invalidInputs, stats.internalFailures, stats.persistenceFailures,
            stats.storageDrops, stats.historyEvictions, stats.normalCycleRetired, stats.attachmentFailures
        ).joinToString(",") + "\n"
        if (lastLossCheckpoint == payload) return
        val file = checkedFile(directory, File(directory, "losses.csv"))
        val size = file.length()
        if (!makeRoom(payload.toByteArray(Charsets.UTF_8).size.toLong())) return
        writeMarker(file, payload)
        historyBytes += file.length() - size
        lastLossCheckpoint = payload
    }

    // Attachment paths derive only from generated event IDs and hashes, not caller filenames.
    private fun attachmentFile(
        directory: File,
        eventId: String,
        attachmentId: String
    ): File = checkedFile(directory, File(directory, "attachment-" + sha256("$eventId:$attachmentId".toByteArray(Charsets.UTF_8)) + ".bin"))

    private fun sha256(bytes: ByteArray): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    @Synchronized fun persistAttachments(
        event: ObservationEvent,
        contents: Map<String, ByteArray>
    ): ObservationEvent {
        val directory = current
        val attachments = event.attachments.map { item ->
            val bytes = contents[item.attachmentId] ?: return@map item

            fun missing(reason: String) = item.copy(availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = reason)
            if (directory == null || !writable) return@map missing("STORAGE_UNAVAILABLE")
            if (bytes.size.toLong() != item.sizeBytes || !sha256(bytes).equals(item.sha256, ignoreCase = true))
                return@map item.copy(availability = AttachmentAvailability.CORRUPT, missingReason = "ATTACHMENT_HASH_MISMATCH")
            if (!makeImportantRoom(bytes.size.toLong() + ObservationCodec.MAX_EVENT_BYTES + 1, protected = incidentFiles(event)) ||
                !makeRoom(bytes.size.toLong() + ObservationCodec.MAX_EVENT_BYTES + 1)
            ) return@map missing("ATTACHMENT_BUDGET")
            var temporary: File? = null
            try {
                val target = attachmentFile(directory, event.eventId, item.attachmentId)
                temporary = checkedFile(directory, File(directory, target.name + ".tmp"))
                FileOutputStream(temporary).use { output ->
                    output.write(bytes);
                    output.fd.sync()
                }
                check(!target.exists() && temporary.renameTo(target))
                attachmentBytes += bytes.size
                historyBytes += bytes.size
                item.copy(availability = AttachmentAvailability.AVAILABLE, missingReason = null)
            } catch (_: Exception) {
                temporary?.delete()
                missing("ATTACHMENT_WRITE_FAILED")
            }
        }
        attachmentFailures += attachments.count { it.attachmentId in contents && it.availability != AttachmentAvailability.AVAILABLE }
        return event.copy(attachments = attachments)
    }

    @Synchronized fun discardAttachments(event: ObservationEvent) {
        val directory = current ?: return
        event.attachments.filter { it.availability == AttachmentAvailability.AVAILABLE }.forEach { item ->
            runCatching {
                val file = attachmentFile(directory, event.eventId, item.attachmentId)
                val size = file.length()
                if (file.delete()) {
                    attachmentBytes -= size;
                    historyBytes -= size
                }
            }
        }
    }

    /** Only the existing exporter may resolve actual attachment bytes. */
    fun readAttachment(
        event: ObservationEvent,
        id: String
    ): ByteArray? =
        runCatching {
            val item = event.attachments.single { it.attachmentId == id && it.availability == AttachmentAvailability.AVAILABLE }
            val stream = synchronized(this) {
                val directory = sessions().single { it.name == event.processSessionId }
                val file = attachmentFile(directory, event.eventId, id)
                if (file.length() != item.sizeBytes || item.sizeBytes !in 0..Observation.MAX_ATTACHMENT_BYTES) return@runCatching null
                file.inputStream()
            }
            val bytes = stream.use { stream ->
                val buffer = ByteArray(item.sizeBytes.toInt())
                var offset = 0
                while (offset < buffer.size) {
                    val count = stream.read(buffer, offset, buffer.size - offset)
                    if (count < 0) return@runCatching null
                    offset += count
                }
                if (stream.read() != -1) return@runCatching null
                buffer
            }
            if (sha256(bytes).equals(item.sha256, ignoreCase = true)) bytes else null
        }.getOrNull()

    private fun isNormal(event: ObservationEvent) =
        event.level.ordinal < ObservationLevel.ERROR.ordinal &&
            event.result != ObservationResult.FAILURE &&
            event.exception == null &&
            event.incident == null &&
            event.attachments.none { it.requiresEvidenceRetention() } &&
            event.eventType != "PAGE_FAULT_SCENE"

    @Synchronized fun purgeExported(cutoffs: Map<String, Long>): Boolean {
        var complete = true
        for (directory in sessions().filter { it.name in cutoffs }) {
            if (pinned(directory)) {
                complete = false
                continue
            }
            val cutoff = cutoffs.getValue(directory.name)
            for (file in eventFiles(directory)) {
                val cleaned = runCatching { purgePart(directory, file, cutoff) }.getOrDefault(false)
                if (!cleaned) complete = false
            }
            // A historical directory with no remaining events owns no new records.
            if (directory != current && eventFiles(directory).isEmpty()) {
                val children = directory.listFiles().orEmpty()
                if (children.any {
                        it.name !in setOf(FORMAT, OPEN, SEALED, "losses.csv") || !it.isFile ||
                            runCatching { checkedFile(directory, it); false }.getOrDefault(true)
                    } || !children.all { it.delete() } || !directory.delete()
                ) complete = false
            }
        }
        historyBytes = sessions().sumOf(::directoryBytes)
        partCount = sessions().sumOf { eventFiles(it).size }
        current?.let { directory ->
            val files = eventFiles(directory)
            normalBytes = files.filter { it.name.startsWith("normal-") || it.name.startsWith("cycle-") || it.name.startsWith("done-") }.sumOf { it.length() }
            importantBytes = files.filter { it.name.startsWith("important-") || it.name.startsWith("frozen-") }.sumOf { it.length() }
            attachmentBytes = directory.listFiles().orEmpty().filter { it.name.startsWith("attachment-") && it.name.endsWith(".bin") }.sumOf { it.length() }
        }
        return complete
    }

    private fun purgePart(directory: File, input: File, cutoff: Long): Boolean {
        val file = checkedFile(directory, input)
        if (file.name.substringAfterLast('-').removeSuffix(".jsonl").toLong() > cutoff) return true
        val temporary = checkedFile(directory, File(directory, file.name + ".export-clean.tmp"))
        val removed = ArrayList<String>()
        val payloads = LinkedHashSet<File>()
        var retained = 0
        var last = 0L
        var corrupt = false
        try {
            Part(file, file.length()).use { part ->
                FileOutputStream(temporary).use { output ->
                    while (true) {
                        val line = part.next(directory.name, false, {}, { corrupt = true }) ?: break
                        val event = line.event
                        if (event.sequence <= cutoff) {
                            removed += event.eventId
                            event.attachments.filter { it.availability == AttachmentAvailability.AVAILABLE }.forEach {
                                payloads += attachmentFile(directory, event.eventId, it.attachmentId)
                            }
                        } else {
                            output.write(line.bytes)
                            output.write('\n'.code)
                            retained++
                            last = event.sequence
                        }
                    }
                    output.fd.sync()
                }
            }
            if (corrupt) return false
            if (removed.isEmpty()) return true
            val segments = (ordinary.toList() + listOfNotNull(importantTail) +
                activeCycles.values.map { it.segment } + recentFiles.values).filter { it.file == file }.distinct()
            // A cycle with its exported beginning removed is no longer a complete local
            // sample. Demote before rewriting; a crash during cleanup cannot certify it.
            var target = file
            if (retained > 0 && (file.name.startsWith("cycle-") || file.name.startsWith("done-"))) {
                target = checkedFile(directory, File(directory, "normal-" + file.name.substringAfterLast('-')))
                if (target.exists() || !file.renameTo(target)) return false
                segments.forEach { it.file = target }
                activeCycles.entries.removeAll { it.value.segment in segments }
                completedCycles.values.forEach { it.remove(file) }
                retired.remove(file)
                if (directory == current) segments.forEach { if (it !in ordinary) ordinary.addLast(it) }
            }
            val committed = if (retained == 0) target.delete() else temporary.renameTo(target)
            if (!committed) return false
            removed.forEach(recentFiles::remove)
            if (retained == 0) {
                ordinary.removeAll { it in segments }
                if (segments.any { it === importantTail }) importantTail = null
                activeCycles.entries.removeAll { it.value.segment in segments }
                recentFiles.entries.removeAll { it.value in segments }
                completedCycles.values.forEach { it.remove(file) }
                retired.remove(file)
            } else segments.forEach {
                it.bytes = target.length()
                it.count = retained
                it.lastSequence = last
            }
            completedCycles.entries.removeAll { it.value.isEmpty() }
            var allDeleted = true
            for (payload in payloads) if (payload.exists() && !payload.delete()) allDeleted = false
            return allDeleted
        } finally {
            temporary.delete()
        }
    }

    @Synchronized fun sealSession() {
        val directory = current ?: return
        eventFiles(directory).forEach { FileOutputStream(checkedFile(directory, it), true).use { output -> output.fd.sync() } }
        writeMarker(File(directory, SEALED), "sealed\n")
        File(directory, OPEN).delete()
        current = null
        // Refresh disk usage/count at lifecycle boundary.
        makeRoom(0, refresh = true)
    }

    @Synchronized fun snapshotSessions(): List<SnapshotFile> {
        val snapshots = ArrayList<SnapshotFile>()
        try {
            for (directory in sessions().sortedBy { it.lastModified() }) {
                if (eventFiles(directory).isNotEmpty()) snapshots += snapshot(directory)
            }
            return snapshots
        } catch (error: Exception) {
            snapshots.forEach { it.close() }
            throw error
        }
    }

    private fun snapshot(directory: File): SnapshotFile {
        val parts = ArrayList<Part>()
        val id = directory.name
        try {
            val files = eventFiles(directory)
            require(files.size <= MAX_PARTS)
            for (file in files) {
                val safe = checkedFile(directory, file)
                require(safe.isFile)
                parts += Part(safe, safe.length())
            }
            val loss = checkedFile(directory, File(directory, "losses.csv"))
            val losses = if (loss.isFile && loss.length() <= 512) runCatching {
                loss
                    .readText()
                    .trim()
                    .split(',')
                    .map { it.toLong() }
                    .takeIf { it.size == 8 && it.all { n -> n >= 0 } }
            }.getOrNull() else null
            snapshotPins[id] = (snapshotPins[id] ?: 0) + 1
            return SnapshotFile(id, parts, File(directory, SEALED).isFile, losses) {
                synchronized(this) {
                    val count = (snapshotPins[id] ?: 1) - 1
                    if (count > 0) snapshotPins[id] = count else {
                        snapshotPins.remove(id)
                        retired.filter { it.parentFile == directory }.forEach { old ->
                            if (runCatching { retireCycle(old) }.getOrDefault(false)) {
                                retired.remove(old)
                                completedCycles.values.forEach { it.remove(old) }
                                completedCycles.entries.removeAll { it.value.isEmpty() }
                            }
                        }
                    }
                }
            }
        } catch (error: Exception) {
            parts.forEach { runCatching { it.close() } }
            throw error
        }
    }

    private fun writeMarker(
        target: File,
        contents: String
    ) {
        val temp = checkedFile(target.parentFile!!, File(target.parentFile, target.name + ".tmp"))
        FileOutputStream(temp, false).use {
            it.write(contents.toByteArray(Charsets.UTF_8));
            it.fd.sync()
        }
        check(temp.renameTo(target))
    }

    private fun sessions(): List<File> =
        sessionsRoot.listFiles().orEmpty().filter {
            it.isDirectory &&
                SESSION_ID.matches(it.name) &&
                runCatching {
                    checkedFile(sessionsRoot, it);
                    true
                }.getOrDefault(false)
        }

    private fun eventFiles(directory: File) = directory.listFiles().orEmpty().filter { FILE_NAME.matches(it.name) }

    private fun directoryBytes(directory: File) =
        directory
            .listFiles()
            .orEmpty()
            .filter {
                it.isFile &&
                    runCatching {
                        checkedFile(directory, it);
                        true
                    }.getOrDefault(false)
            }.sumOf { it.length() }

    private fun checkedFile(
        directory: File,
        file: File
    ): File {
        val canonical = file.canonicalFile
        require(canonical.parentFile == directory.canonicalFile && canonical.name == file.name)
        return canonical
    }

    companion object {
        private const val FORMAT = "segments.format"
        private const val OPEN = "session.open"
        private const val SEALED = "session.sealed"
        private const val SEGMENT_BYTES = 128L * 1024
        private const val NORMAL_BUDGET = 8L * 1024 * 1024
        private const val IMPORTANT_BUDGET = 16L * 1024 * 1024
        private const val HISTORY_BUDGET = 64L * 1024 * 1024
        private const val MARKER_RESERVE = 64L * 1024
        private const val MAX_SESSIONS = 20
        private const val MAX_CYCLE_KINDS = 64
        private const val MAX_PARTS_PER_SESSION = 192
        private const val MAX_PARTS = 384
        private val SESSION_ID = Regex("[a-f0-9-]{36}")
        private val FILE_NAME =
            Regex("(?:normal|frozen|important)-[0-9]{20}\\.jsonl|cycle-[a-f0-9]{64}-[0-9]{20}\\.jsonl|done-[0-9]{1,7}-[a-f0-9]{64}-[0-9]{20}\\.jsonl")
    }
}
