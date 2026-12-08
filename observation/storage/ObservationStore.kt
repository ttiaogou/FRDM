package com.freedom.observation.storage

import com.freedom.observation.api.ObservationExitState
import com.freedom.observation.api.ObservationRecovery
import com.freedom.observation.api.ObservationStats
import com.freedom.observation.event.ObservationCodec
import com.freedom.observation.event.ObservationEvent
import com.freedom.observation.event.AttachmentAvailability
import java.security.MessageDigest
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean

/** One private, bounded JSONL store used only by the observation writer thread. */
internal class ObservationStore(private val rootPath: File) {
    data class Restored(val events: List<ObservationEvent>, val recovery: List<ObservationRecovery>)
    class SnapshotFile(val sessionId: String, val input: FileInputStream, val byteLimit: Long,
        val sealed: Boolean, val losses: List<Long>?, private val release: () -> Unit) : java.io.Closeable {
        private val closed = AtomicBoolean(false)
        override fun close() {
            if (closed.compareAndSet(false, true)) try { input.close() } finally { release() }
        }
    }
    sealed class AppendResult {
        object Written : AppendResult()
        object BudgetReached : AppendResult()
        object Failed : AppendResult()
        data class Rolled(val droppedNormalEvents: Int) : AppendResult()
        data class FailedAfterRoll(val droppedNormalEvents: Int) : AppendResult()
    }

    private val root by lazy { rootPath.canonicalFile }
    private val sessionsRoot by lazy { File(root, "sessions") }
    private var current: File? = null
    private val snapshotPins = HashMap<String, Int>()
    private var normalBytes = 0L
    private var importantBytes = 0L
    private var writable = true
    private var pendingSync = 0
    private var attachmentBytes = 0L
    private var historyBytes = 0L
    @Volatile private var historyEvictions = 0L
    private val frozenIds = HashSet<String>()
    private var freezeIndexFull = false
    private data class CycleKey(val kind: String, val id: String)
    private data class ActiveCycle(val loss: String, var valid: Boolean)
    private val activeCycles = LinkedHashMap<CycleKey, ActiveCycle>()
    private val latestCycles = LinkedHashMap<String, CycleKey>()
    @Volatile private var cycleDrops = 0L
    @Volatile private var attachmentFailures = 0L
    private var lastLossCheckpoint: String? = null
    fun retentionLosses(): Triple<Long, Long, Long> = Triple(historyEvictions, cycleDrops, attachmentFailures)

    @Synchronized fun checkpointLosses(stats: ObservationStats) {
        val directory = current ?: return
        val counts = listOf(stats.queueDrops, stats.invalidInputs, stats.internalFailures, stats.persistenceFailures,
            stats.storageDrops, stats.historyEvictions, stats.normalCycleRetired, stats.attachmentFailures)
        val payload = counts.joinToString(",") + "\n"
        if (lastLossCheckpoint == payload) return
        val target = checkedFile(directory, File(directory, "losses.csv"))
        val oldSize = target.length()
        if (!makeRoomForBytes(payload.toByteArray(Charsets.UTF_8).size.toLong())) return
        writeMarker(target, payload)
        historyBytes += target.length() - oldSize
        lastLossCheckpoint = payload
    }

    private fun freeze(ids: List<String>) {
        for (id in ids) {
            if (frozenIds.size >= 32_768 && id !in frozenIds) { freezeIndexFull = true; return }
            frozenIds.add(id)
        }
    }

    @Synchronized fun openSession(sessionId: String): Restored {
        requireSessionId(sessionId)
        if (!sessionsRoot.exists() && !sessionsRoot.mkdirs()) error("cannot create observation storage")
        if (!sessionsRoot.isDirectory) error("observation storage is not a directory")
        val canonicalSessionsRoot = sessionsRoot.canonicalFile
        require(canonicalSessionsRoot.parentFile == root && canonicalSessionsRoot.name == "sessions")
        pruneHistory(keepRoomForSession = true)
        val events = ArrayDeque<Pair<ObservationEvent, Int>>()
        val recovery = ArrayList<ObservationRecovery>()
        sessionDirectories().filter { it.name != sessionId }.forEach { directory ->
            var corrupt = 0
            var valid = 0
            var previousSequence = 0L
            var confirmedCrash = false
            var unreadable: String? = null
            val file = File(directory, EVENTS)
            try {
                if (file.exists()) {
                    BufferedReader(InputStreamReader(FileInputStream(checkedFile(directory, file)), StandardCharsets.UTF_8)).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            try {
                                val event = ObservationCodec.decode(line)
                                if (event.processSessionId != directory.name || event.sequence <= previousSequence) error("session or sequence mismatch")
                                previousSequence = event.sequence
                                if (event.component == "app.uncaught" && event.eventType == "thread.uncaught" &&
                                    event.exception?.failureClass == com.freedom.observation.event.ObservationFailureClass.CRASH) confirmedCrash = true
                                valid++
                                val size = line.toByteArray(StandardCharsets.UTF_8).size + 1
                                events.addLast(event to size)
                                while (events.size > RECENT_LIMIT || events.sumOf { it.second } > RECENT_BYTES) events.removeFirst()
                            } catch (_: Exception) {
                                corrupt++
                                break
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                unreadable = "EVENT_FILE_UNREADABLE"
            }
            val state = when {
                unreadable != null -> ObservationExitState.UNREADABLE
                corrupt > 0 -> ObservationExitState.CORRUPT_TAIL
                !file.exists() -> ObservationExitState.EVENT_FILE_MISSING
                valid == 0 -> ObservationExitState.EMPTY
                confirmedCrash -> ObservationExitState.CRASH
                !File(directory, SEALED).isFile -> ObservationExitState.UNKNOWN_EXIT
                else -> ObservationExitState.NORMAL
            }
            val missing = unreadable ?: when (state) {
                ObservationExitState.EVENT_FILE_MISSING -> "EVENT_FILE_MISSING"
                ObservationExitState.EMPTY -> "EMPTY_EVENT_FILE"
                ObservationExitState.CORRUPT_TAIL -> "CORRUPT_JSONL_TAIL"
                else -> null
            }
            recovery += ObservationRecovery(directory.name, state, valid, corrupt, missing)
        }

        val directory = File(sessionsRoot, sessionId).canonicalFile
        require(directory.parentFile == canonicalSessionsRoot && directory.name == sessionId)
        if (!directory.exists() && !directory.mkdirs()) error("cannot create observation session")
        val eventFile = File(directory, EVENTS)
        normalBytes = if (eventFile.isFile) eventFile.length().coerceAtMost(NORMAL_BUDGET) else 0L
        importantBytes = if (eventFile.isFile) (eventFile.length() - normalBytes).coerceAtLeast(0) else 0L
        writeMarker(File(directory, OPEN), "open\n")
        current = directory
        writable = true
        historyBytes = sessionDirectories().sumOf(::directoryBytes)
        attachmentBytes = directory.listFiles().orEmpty().filter { it.isFile && it.name.startsWith("attachment-") }.sumOf { it.length() }
        pendingSync = 0
        lastLossCheckpoint = null
        frozenIds.clear()
        freezeIndexFull = false
        activeCycles.clear()
        latestCycles.clear()
        if (eventFile.isFile) eventFile.bufferedReader().useLines { lines ->
            lines.forEach { line -> runCatching { ObservationCodec.decode(line).incident?.evidenceEventIds?.let(::freeze) } }
        }
        return Restored(events.map { it.first }, recovery)
    }

    @Synchronized fun append(event: ObservationEvent, normal: Boolean,
        bytes: ByteArray = ObservationCodec.encodeLine(event)): AppendResult {
        val directory = current ?: return AppendResult.Failed
        if (!writable) return AppendResult.Failed
        var rolled = 0
        return try {
            val file = checkedFile(directory, File(directory, EVENTS))
            if (bytes.size - 1 > ObservationCodec.MAX_EVENT_BYTES) return AppendResult.Failed
            val size = bytes.size // JSONL delimiter is already included
            val budget = if (normal) NORMAL_BUDGET else IMPORTANT_BUDGET
            val used = if (normal) normalBytes else importantBytes + attachmentBytes
            if (used + size > budget) {
                if (!normal) return AppendResult.BudgetReached
                rolled = rollOldNormalEvents(directory, file, size) ?: return AppendResult.BudgetReached
                if (normalBytes + size > NORMAL_BUDGET) return AppendResult.BudgetReached
            }
            if (!makeRoomForBytes(size.toLong())) return if (rolled > 0) AppendResult.FailedAfterRoll(rolled) else AppendResult.BudgetReached
            FileOutputStream(file, true).use { output ->
                output.write(bytes)
                pendingSync++
                // Batch ordinary durability; important evidence is synced immediately.
                if (!normal || event.attributes["obs_cycle_commit"] == "VALID" || pendingSync >= 32) { output.fd.sync(); pendingSync = 0 }
            }
            historyBytes += size
            if (normal) normalBytes += size else importantBytes += size
            event.incident?.evidenceEventIds?.let(::freeze)
            if (rolled > 0) AppendResult.Rolled(rolled) else AppendResult.Written
        } catch (_: Exception) {
            writable = false
            if (rolled > 0) AppendResult.FailedAfterRoll(rolled) else AppendResult.Failed
        }
    }

    private fun rollOldNormalEvents(directory: File, file: File, incomingBytes: Int): Int? {
        val minimum = (normalBytes + incomingBytes - NORMAL_BUDGET).coerceAtLeast(0)
        if (minimum == 0L) return 0
        // Reclaim a block at a time, not a whole-file rewrite for every ordinary event.
        val needed = maxOf(minimum, 512L * 1024)
        if (freezeIndexFull || !makeRoomForRoll(file.length())) return null
        val temporary = checkedFile(directory, File(directory, ROLL_TEMP))
        if (temporary.exists() && !temporary.delete()) return null
        var removedBytes = 0L
        var removedEvents = 0
        var throughSequence = 0L
        try {
            BufferedReader(InputStreamReader(FileInputStream(file), StandardCharsets.UTF_8)).use { reader ->
                while (removedBytes < needed) {
                    val line = reader.readLine() ?: break
                    val old = ObservationCodec.decode(line)
                    require(old.processSessionId == directory.name)
                    if (isNormal(old) && old.eventId !in frozenIds && !isProtectedCycle(old)) {
                        removedBytes += line.toByteArray(StandardCharsets.UTF_8).size + 1
                        removedEvents++
                        throughSequence = old.sequence
                    }
                }
            }
            if (removedBytes < minimum) return null
            var retainedNormal = 0L
            var retainedImportant = 0L
            FileOutputStream(temporary, false).use { output ->
                BufferedReader(InputStreamReader(FileInputStream(file), StandardCharsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        val old = ObservationCodec.decode(line)
                        require(old.processSessionId == directory.name)
                        if (isNormal(old) && old.sequence <= throughSequence && old.eventId !in frozenIds && !isProtectedCycle(old)) continue
                        val encoded = (line + "\n").toByteArray(StandardCharsets.UTF_8)
                        output.write(encoded)
                        if (isNormal(old)) retainedNormal += encoded.size else retainedImportant += encoded.size
                    }
                }
                output.fd.sync()
            }
            val oldLength = file.length()
            if (!temporary.renameTo(file)) { temporary.delete(); return null }
            historyBytes += file.length() - oldLength
            pendingSync = 0
            normalBytes = retainedNormal
            importantBytes = retainedImportant
            return removedEvents
        } catch (_: Exception) {
            temporary.delete()
            return null
        }
    }

    private fun makeRoomForRoll(temporaryBytes: Long): Boolean = makeRoomForBytes(temporaryBytes)

    private fun historyCandidates() = sessionDirectories().map { it to containsImportantEvidence(it) }
        .sortedWith(compareBy<Pair<File, Boolean>>({ it.second }, { it.first.lastModified() }, { it.first.name }))
        .map { it.first }

    private fun containsImportantEvidence(directory: File): Boolean {
        if (directory.listFiles().orEmpty().any { it.name.startsWith("attachment-") }) return true
        val file = File(directory, EVENTS)
        if (!file.isFile) return !File(directory, SEALED).isFile
        return runCatching { file.bufferedReader().useLines { lines ->
            lines.any { line -> ObservationCodec.decode(line).let { !isNormal(it) || it.attributes["obs_cycle_commit"] == "VALID" } }
        } }.getOrDefault(true) // damaged/unknown archives are not ordinary evidence
    }

    private fun evict(directory: File): Boolean {
        if ((snapshotPins[directory.name] ?: 0) > 0) return false
        val size = directoryBytes(directory)
        if (!directory.deleteRecursively() || directory.exists()) return false
        historyBytes = (historyBytes - size).coerceAtLeast(0)
        historyEvictions++
        return true
    }

    private fun makeRoomForBytes(incoming: Long): Boolean {
        if (historyBytes + incoming <= HISTORY_BUDGET) return true
        historyBytes = sessionDirectories().sumOf(::directoryBytes)
        for (victim in historyCandidates()) {
            if (historyBytes + incoming <= HISTORY_BUDGET) break
            if (victim != current) evict(victim)
        }
        return historyBytes + incoming <= HISTORY_BUDGET
    }

    private fun cycleKey(event: ObservationEvent): CycleKey? {
        val kind = event.attributes["obs_cycle_kind"] ?: return null
        val id = event.attributes["obs_cycle_id"] ?: return null
        return CycleKey(kind, id)
    }

    private fun isProtectedCycle(event: ObservationEvent): Boolean =
        cycleKey(event)?.let { it in activeCycles || latestCycles[it.kind] == it } == true

    @Synchronized fun prepareCycle(event: ObservationEvent): ObservationEvent {
        val key = cycleKey(event) ?: return event
        if (event.attributes["obs_cycle_phase"] != "COMPLETE") return event
        val track = activeCycles[key]
        val valid = track != null && track.valid && track.loss == event.attributes["obs_cycle_loss"] &&
            event.result == com.freedom.observation.event.ObservationResult.SUCCESS &&
            event.exception == null && event.incident == null &&
            (key.kind in latestCycles || latestCycles.size < MAX_CYCLE_KINDS)
        return event.copy(attributes = event.attributes + ("obs_cycle_commit" to if (valid) "VALID" else "INCOMPLETE"))
    }

    /** Only written facts change retention. An explicit successful COMPLETE can replace the prior valid cycle. */
    @Synchronized fun noteCycle(event: ObservationEvent, written: Boolean) {
        val key = cycleKey(event) ?: return
        val phase = event.attributes["obs_cycle_phase"]
        val good = written && event.exception == null && event.incident == null &&
            event.result == com.freedom.observation.event.ObservationResult.SUCCESS
        when (phase) {
            "START" -> {
                if (key in activeCycles) activeCycles[key]?.valid = false
                else if (activeCycles.size < MAX_CYCLE_KINDS) activeCycles[key] = ActiveCycle(event.attributes["obs_cycle_loss"].orEmpty(), good)
                else cycleDrops++
            }
            "STEP", "DEFERRED" -> {
                activeCycles[key]?.let { it.valid = it.valid && good && it.loss == event.attributes["obs_cycle_loss"] }
            }
            "ABORT" -> activeCycles.remove(key)
            "COMPLETE" -> {
                activeCycles.remove(key)
                if (written && event.attributes["obs_cycle_commit"] == "VALID") {
                    latestCycles[key.kind] = key
                    // New completion was fsynced before older ordinary cycles can be retired.
                    retirePreviousNormalCycles(event, key)
                }
            }
        }
    }

    private fun retirePreviousNormalCycles(completion: ObservationEvent, replacement: CycleKey) {
        for (directory in sessionDirectories()) {
            val file = File(directory, EVENTS)
            if (!file.isFile) continue
            val candidates = HashSet<CycleKey>()
            val unsafe = HashSet<CycleKey>()
            val protected = HashSet<String>()
            var limit = false
            var temporary: File? = null
            try {
                file.bufferedReader().useLines { lines -> lines.forEach { line ->
                    val event = ObservationCodec.decode(line)
                    val key = cycleKey(event)
                    if (key != null && key.kind == replacement.kind &&
                        (directory.name != completion.processSessionId || key != replacement)) {
                        if (event.attributes["obs_cycle_commit"] == "VALID") candidates.add(key)
                        if (!isNormal(event)) unsafe.add(key)
                    }
                    event.incident?.evidenceEventIds?.forEach { id ->
                        if (protected.size < 32_768) protected.add(id) else limit = true
                    }
                    if (candidates.size > 1024 || unsafe.size > 1024) throw IllegalStateException("CYCLE_INDEX_LIMIT")
                } }
                candidates.removeAll(unsafe)
                if (limit || candidates.isEmpty() || !makeRoomForRoll(file.length()) || !file.isFile) continue
                temporary = checkedFile(directory, File(directory, ROLL_TEMP))
                var removed = 0L
                var removedBytes = 0L
                val previousLength = file.length()
                FileOutputStream(temporary).use { output ->
                    file.bufferedReader().useLines { lines -> lines.forEach { line ->
                        val event = ObservationCodec.decode(line)
                        val encoded = (line + "\n").toByteArray(Charsets.UTF_8)
                        if (cycleKey(event) in candidates && isNormal(event) && event.eventId !in protected) {
                            removed++
                            removedBytes += encoded.size
                        } else output.write(encoded)
                    } }
                    output.fd.sync()
                }
                if (removed == 0L) { temporary.delete(); continue }
                check(temporary.renameTo(file))
                historyBytes += file.length() - previousLength
                if (directory == current) normalBytes = (normalBytes - removedBytes).coerceAtLeast(0L)
                // Expected normal replacement is counted separately from unexpected data loss.
                cycleDrops += removed
            } catch (_: Exception) {
                temporary?.delete()
            }
        }
    }

    // Attachment paths derive only from generated event IDs and hashes, not caller filenames.
    private fun attachmentFile(directory: File, eventId: String, attachmentId: String): File =
        checkedFile(directory, File(directory, "attachment-" + sha256("$eventId:$attachmentId".toByteArray(Charsets.UTF_8)) + ".bin"))

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }

    @Synchronized fun persistAttachments(event: ObservationEvent, contents: Map<String, ByteArray>): ObservationEvent {
        val directory = current
        val attachments = event.attachments.map { item ->
            val bytes = contents[item.attachmentId] ?: return@map item
            fun missing(reason: String) = item.copy(availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = reason)
            if (directory == null || !writable) return@map missing("STORAGE_UNAVAILABLE")
            if (bytes.size.toLong() != item.sizeBytes || !sha256(bytes).equals(item.sha256, ignoreCase = true))
                return@map item.copy(availability = AttachmentAvailability.CORRUPT, missingReason = "ATTACHMENT_HASH_MISMATCH")
            if (attachmentBytes + importantBytes + bytes.size + ObservationCodec.MAX_EVENT_BYTES > IMPORTANT_BUDGET ||
                !makeRoomForBytes(bytes.size.toLong() + ObservationCodec.MAX_EVENT_BYTES)) return@map missing("ATTACHMENT_BUDGET")
            var temporary: File? = null
            try {
                val target = attachmentFile(directory, event.eventId, item.attachmentId)
                temporary = checkedFile(directory, File(directory, target.name + ".tmp"))
                FileOutputStream(temporary).use { output -> output.write(bytes); output.fd.sync() }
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
                if (file.delete()) { attachmentBytes -= size; historyBytes -= size }
            }
        }
    }

    /** Only the existing exporter may resolve actual attachment bytes. */
    fun readAttachment(event: ObservationEvent, id: String): ByteArray? = runCatching {
        val item = event.attachments.single { it.attachmentId == id && it.availability == AttachmentAvailability.AVAILABLE }
        val stream = synchronized(this) {
            val directory = sessionDirectories().single { it.name == event.processSessionId }
            val file = attachmentFile(directory, event.eventId, id)
            if (file.length() != item.sizeBytes || item.sizeBytes !in 0..(2L * 1024 * 1024)) return@runCatching null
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

    private fun isNormal(event: ObservationEvent) = event.level.ordinal < com.freedom.observation.event.ObservationLevel.WARN.ordinal &&
        event.exception == null && event.incident == null && event.attachments.none { it.availability == AttachmentAvailability.AVAILABLE }

    @Synchronized fun sealSession() {
        val directory = current ?: return
        val file = checkedFile(directory, File(directory, EVENTS))
        if (file.isFile) FileOutputStream(file, true).use { it.fd.sync() }
        pendingSync = 0
        writeMarker(File(directory, SEALED), "sealed\n")
        File(directory, OPEN).delete()
        current = null
        pruneHistory(keepRoomForSession = false)
    }

    @Synchronized fun snapshotSessions(): List<SnapshotFile> {
        val snapshots = ArrayList<SnapshotFile>()
        try {
            sessionDirectories().sortedWith(compareBy<File>({ it.lastModified() }, { it.name })).forEach { directory ->
                val file = File(directory, EVENTS)
                if (file.isFile) {
                    val checked = checkedFile(directory, file)
                    val byteLimit = checked.length()
                    val lossesFile = checkedFile(directory, File(directory, "losses.csv"))
                    val losses = if (lossesFile.isFile && lossesFile.length() <= 512) runCatching {
                        lossesFile.readText().trim().split(',').map { it.toLong() }.takeIf { it.size == 8 && it.all { value -> value >= 0 } }
                    }.getOrNull() else null
                    val input = FileInputStream(checked)
                    val id = directory.name
                    snapshotPins[id] = (snapshotPins[id] ?: 0) + 1
                    snapshots += SnapshotFile(id, input, byteLimit, File(directory, SEALED).isFile, losses) {
                        synchronized(this) {
                            val count = (snapshotPins[id] ?: 1) - 1
                            if (count <= 0) snapshotPins.remove(id) else snapshotPins[id] = count
                        }
                    }
                }
            }
            return snapshots
        } catch (error: Exception) {
            snapshots.forEach { runCatching { it.close() } }
            throw error
        }
    }

    private fun writeMarker(target: File, contents: String) {
        val temporary = File(target.parentFile, target.name + ".tmp")
        FileOutputStream(temporary, false).use { output ->
            output.write(contents.toByteArray(StandardCharsets.UTF_8))
            output.fd.sync()
        }
        if (target.exists() && !target.delete()) error("cannot replace observation marker")
        if (!temporary.renameTo(target)) error("cannot publish observation marker")
    }

    private fun pruneHistory(keepRoomForSession: Boolean) {
        val directories = sessionDirectories()
        val allowedCount = if (keepRoomForSession) MAX_SESSIONS - 1 else MAX_SESSIONS
        historyBytes = directories.sumOf(::directoryBytes)
        var count = directories.size
        if (count <= allowedCount && historyBytes <= HISTORY_BUDGET) return
        for (victim in historyCandidates()) {
            if (count <= allowedCount && historyBytes <= HISTORY_BUDGET) break
            if (victim != current && evict(victim)) count--
        }
    }

    private fun sessionDirectories(): List<File> = if (!sessionsRoot.isDirectory) emptyList() else
        sessionsRoot.listFiles()?.filter {
            it.isDirectory && SESSION_ID.matches(it.name) &&
                runCatching { it.canonicalFile.parentFile == sessionsRoot.canonicalFile && it.canonicalFile.name == it.name }.getOrDefault(false)
        }.orEmpty()

    private fun directoryBytes(directory: File): Long = directory.listFiles()?.filter { file ->
        file.isFile && runCatching { file.canonicalFile.parentFile == directory.canonicalFile && file.canonicalFile.name == file.name }.getOrDefault(false)
    }?.sumOf { it.length() } ?: 0L

    private fun checkedFile(directory: File, file: File): File {
        val canonical = file.canonicalFile
        require(canonical.parentFile == directory.canonicalFile && canonical.name == file.name)
        return canonical
    }

    private fun requireSessionId(value: String) { require(SESSION_ID.matches(value)) }

    companion object {
        private const val EVENTS = "events.jsonl"
        private const val ROLL_TEMP = "events.roll"
        private const val OPEN = "session.open"
        private const val SEALED = "session.sealed"
        private const val RECENT_LIMIT = 256
        private const val RECENT_BYTES = 2 * 1024 * 1024
        private const val NORMAL_BUDGET = 8L * 1024 * 1024
        private const val IMPORTANT_BUDGET = 16L * 1024 * 1024
        private const val HISTORY_BUDGET = 64L * 1024 * 1024
        private const val MAX_SESSIONS = 20
        private const val MAX_CYCLE_KINDS = 64
        private val SESSION_ID = Regex("[a-f0-9-]{36}")
    }
}
